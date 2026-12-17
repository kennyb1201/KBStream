package com.kennyb1201.kbstream.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.kennyb1201.kbstream.data.fanart.FanartArtRepository
import com.kennyb1201.kbstream.data.fanart.FanartKind
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The backdrop + clearlogo resolver behind the global "Landscape Posters"
 * setting.
 *
 * The Home rails and the KB folders resolve their landscape artwork through the
 * vocabulary in `LandscapeArt.kt`, with a view model to cache it. Every OTHER
 * poster surface the setting reaches - Library, Collection, Actor credits, the
 * Detail rails, Search, the catalog grid - carries its data in a different shape
 * and has no view model of its own for this, so they all run the same
 * vocabulary through here instead: the same key ([landscapeArtKey]), the same
 * merge rule ([landscapeArtEntry]), the same TMDB lookup the rails use
 * ([TmdbRepository.fetchEnrichedMetaCached]), and one app-wide memo in front of
 * it.
 *
 * This is what turns "the setting reshapes the card" into "the card actually
 * has landscape art": a Library row that ships only a poster gets a real
 * backdrop and a corner clearlogo, exactly as if it had come off a Home rail.
 *
 * The memo is session-only by construction, so a cold start used to resolve
 * every card again. [resolve] therefore consults a disk layer in front of the
 * lookup (rules and codec in `LandscapeArtDiskCache.kt`): the PRE-MERGE TMDB
 * pair is written through on every answered resolve and merged with the
 * CURRENT request on the way back, so a changed add-on backdrop or `tmdbOnly`
 * flag can never be served stale.
 *
 * A caller only reaches this in landscape mode - [GlobalPosterCard] gates it -
 * so the lookups never run for a portrait grid.
 */
/** One resolve's answer, with the pre-merge pair and diagnostics kept. */
internal data class LandscapeArtResolution(
    val art: Pair<String?, String?>,
    val raw: Pair<String?, String?>,
    val answered: Boolean,
    val source: String,
    val waitMs: Long
)

internal object GlobalLandscapeArtCache {

    /**
     * Same order of magnitude as Home's own memo. A memo that fills drops its
     * OLDEST entry, one out per one in (spec 2026-11-30, screensaver rotation
     * F4): clearing it whole used to collapse the screensaver's warmed set
     * mid-evening, and this memo is shared by every landscape card in the app.
     * A dropped entry costs one repeated lookup, which the repository's own
     * caches absorb.
     */
    private const val MAX_KEYS = 512

    // Insertion-ordered so eviction can name the oldest (see
    // putLandscapeArtMemo); synchronized because the grid and the screensaver's
    // idle pass write it from different threads.
    private val memo =
        java.util.Collections.synchronizedMap(
            LinkedHashMap<String, Pair<String?, String?>>()
        )

    /**
     * Six at a time, like the rails. A grid can compose a screenful of cards in
     * one frame; without a ceiling that is a screenful of simultaneous TMDB
     * requests.
     */
    private val semaphore = Semaphore(permits = 6)

    /** The answer already filed for [key], so a recomposition never flashes the fallback. */
    fun peek(key: String): Pair<String?, String?>? = memo[key]

    /**
     * Resolves [request]'s landscape art: the memo, then the disk row, then one
     * TMDB lookup through the semaphore. Every answer - including "TMDB had
     * nothing" - is filed, so the same title is resolved once however many
     * cards and scrolls it appears under, and once per month across cold starts.
     *
     * [peek] deliberately does NOT read the disk layer: first composition has to
     * answer synchronously, and a suspend read cannot serve it.
     */
    /**
     * Files the answers for [requests] ahead of the cards that will ask for them
     * (round four F5, the landscape half).
     *
     * In landscape mode a card's art is not a url it already holds - it is a
     * resolve: memo, then the disk row, then one TMDB lookup. Composing a
     * screenful of cards is therefore a screenful of lookups, each about a frame
     * late. Warming the next window here means [peek] answers synchronously when
     * those cards compose.
     *
     * Bounded by the same six permits [resolve] uses, and free when the answer is
     * already filed: resolve checks the memo first.
     */
    suspend fun prefetch(
        context: Context,
        requests: List<LandscapeArtRequest>
    ) {
        requests.forEach { request ->
            if (memo.containsKey(request.key)) return@forEach
            runCatchingCancellable { resolve(context, request) }
        }
    }

    suspend fun resolve(
        context: Context,
        request: LandscapeArtRequest
    ): Pair<String?, String?> = resolveDetailed(context, request).art

    /**
     * [resolve] with the pre-merge answer, the source and the permit wait kept
     * for Home's diagnostics (smoothness round 2, F1.1/F1.3).
     *
     * The memo and disk layers are consulted before any permit; the six-permit
     * semaphore wraps only the network leg, so a cached answer never queues
     * behind a screenful of fetches.
     */
    internal suspend fun resolveDetailed(
        context: Context,
        request: LandscapeArtRequest,
        onSource: ((String) -> Unit)? = null
    ): LandscapeArtResolution {
        memo[request.key]?.let {
            return LandscapeArtResolution(it, it, true, "mem", 0L)
        }

        val repository = TmdbRepository.getInstance(context.applicationContext)

        // The disk layer, consulted before the lookup so a title resolved in
        // an earlier session costs no TMDB call at all. It is merged with the
        // CURRENT request because only the pre-merge pair is stored.
        readDiskArt(repository, request)?.let { cached ->
            val art = landscapeArtEntry(tmdbArt = cached, request = request)
            synchronized(memo) {
                putLandscapeArtMemo(memo, request.key, art, MAX_KEYS)
            }
            onSource?.invoke("disk")
            return LandscapeArtResolution(art, cached, true, "disk", 0L)
        }

        var waitMs = 0L
        var source = "unknown"
        var answered = false
        var tmdbArt: Pair<String?, String?> = null to null

        suspend fun <T> gated(fetch: suspend () -> T): T {
            val before = android.os.SystemClock.elapsedRealtime()
            return semaphore.withPermit {
                waitMs += android.os.SystemClock.elapsedRealtime() - before
                fetch()
            }
        }

        if (isCollectionArtType(request.type)) {
            // A collection's art comes from its own endpoint: there is no
            // detail response to append `images` to (see
            // TmdbApiService.getCollectionImages), so the title lookup
            // below could only answer for whatever TITLE happens to
            // share the collection's number.
            //
            // TMDB publishes no logos for a collection, so its half is
            // the ranked text-free backdrop alone; the wordmark comes
            // from fanart, which does carry collection clearlogos
            // (spec 2026-11-23, collection tiles). The fanart id is the
            // COLLECTION id and the request declares that id space (see
            // fanartCollectionUrl): a bare numeric id there would answer
            // for the film that shares the number.
            val collectionId = request.id.trim().toIntOrNull()
            if (collectionId != null) {
                val backdrop = runCatchingCancellable {
                    gated {
                        repository.fetchCollectionBackdropCached(
                            collectionId = collectionId,
                            primaryBackdropPath =
                                TmdbRepository.tmdbImagePath(request.addonBackdrop)
                        )
                    }
                }
                val logo = runCatchingCancellable {
                    gated {
                        FanartArtRepository.getInstance(context.applicationContext)
                            .clearlogoAnswer(FanartKind.Collection, collectionId)
                    }
                }
                // File only a complete answer: the disk row keeps a
                // backdrop-without-logo for a MONTH, so a fanart call
                // that failed must not be written down as "fanart has
                // no wordmark for this collection". `answered` here is
                // the pair's - a failed backdrop also leaves the row
                // unwritten, exactly as before.
                answered = backdrop.isSuccess &&
                    logo.isSuccess &&
                    logo.getOrNull()?.answered == true
                tmdbArt = backdrop.getOrNull() to logo.getOrNull()?.url
                source = if (answered) "net" else "unknown"
            }
        } else {
            // The row's id is the address, and a "tmdb:<n>" one is a
            // TMDB id already: it takes the numeric-id detail call, not
            // the IMDb /find lookup that a BingeCat row (TMDB identity,
            // no IMDb id) can never satisfy. Both calls file their
            // answer under the same cache key, so the two doors share
            // every entry. A row with an IMDb id resolves as before.
            val tmdbId = ImageOverrides.tmdbIdOf(request.id)
            val resolvedDetail: TmdbDetail? =
                if (tmdbId != null) {
                    val detail = runCatchingCancellable {
                        repository.lookupDetailByTmdbId(
                            tmdbId = tmdbId,
                            type = request.type,
                            onSource = { value ->
                                source = value
                                onSource?.invoke(value)
                            },
                            networkGate = { fetch -> gated(fetch) }
                        )
                    }
                    answered = detail.isSuccess
                    (detail.getOrNull() as? com.kennyb1201.kbstream.data.tmdb.TmdbDetailLookup.Found)
                        ?.detail
                } else {
                    val detail = runCatchingCancellable {
                        repository.fetchEnrichedMetaCached(
                            imdbId = request.id,
                            type = request.type,
                            onSource = { value ->
                                source = value
                                onSource?.invoke(value)
                            },
                            networkGate = { fetch -> gated(fetch) }
                        )
                    }
                    answered = detail.isSuccess
                    detail.getOrNull()
                }
            // Resolve the AUTOMATIC chain only; the live user override
            // is applied by the card helper on top, so Reset restores
            // this fallback instead of a stale memoized override.
            val tmdbUrls = resolvedDetail.landscapeArtUrls(overrides = emptyMap())
            // Batch A (spec 2026-12-17): thumb -> TMDB backdrop -> banner.
            // A pinned `tmdbOnly` rail never consults Fanart at all.
            val candidates = if (request.tmdbOnly) {
                null
            } else {
                runCatchingCancellable {
                    val movie = TmdbRepository.normalizeMediaType(request.type) == "movie"
                    // Movies use their TMDB id; TV uses the TVDB id already
                    // carried by the detail response. No tvdb id = skip the
                    // Fanart leg silently, never a separate guess lookup.
                    val fanartId = when {
                        movie -> tmdbId ?: resolvedDetail?.id
                        else -> resolvedDetail?.externalIds?.tvdbId?.takeIf { it > 0 }
                    }
                    if (fanartId != null && fanartId > 0) {
                        gated {
                            FanartArtRepository.getInstance(context.applicationContext)
                                .landscapeArtCandidates(
                                    kind = if (movie) FanartKind.Movie else FanartKind.Tv,
                                    id = fanartId
                                )
                        }
                    } else {
                        null
                    }
                }.getOrNull()
            }
            val thumbUrl = candidates?.thumb?.url
            val bannerUrl = candidates?.banner?.url
            tmdbArt = mergeFanartLandscapeArt(
                tmdbArt = tmdbUrls,
                fanartThumb = thumbUrl,
                fanartBanner = bannerUrl,
                request = request
            )
            com.kennyb1201.kbstream.data.fanart.FanartArtTelemetry.noteLandscape(
                landscapeArtWinningSource(tmdbUrls, thumbUrl, bannerUrl, request)
            )
        }

        // Write-through, and only for an answer the lookup actually
        // produced: a failed or cancelled fetch must never be filed as
        // "TMDB has nothing" (that is the MobLand trap, a day long).
        if (answered) writeDiskArt(repository, request, tmdbArt)

        val art = landscapeArtEntry(
            tmdbArt = tmdbArt,
            request = request
        )
        synchronized(memo) {
            putLandscapeArtMemo(memo, request.key, art, MAX_KEYS)
        }
        return LandscapeArtResolution(art, tmdbArt, answered, source, waitMs)
    }

    /**
     * The fresh disk answer for [request], or null to fall through to a lookup.
     *
     * A stale, absent or corrupt row is a miss here and gets overwritten by the
     * write-through that follows the lookup - the same expiry-on-read the detail
     * disk rows use, with no pruning job of its own.
     */
    private suspend fun readDiskArt(
        repository: TmdbRepository,
        request: LandscapeArtRequest
    ): Pair<String?, String?>? {
        val now = System.currentTimeMillis()
        val (json, updatedAt) = repository.readJsonCacheRow(landscapeArtDiskKey(request.key))
            ?: return null
        val entry = decodeLandscapeArtDiskEntry(json) ?: return null
        if (!landscapeArtDiskEntryIsFresh(now - updatedAt, entry)) return null
        return entry.toPair()
    }

    /**
     * Files [tmdbArt] for later sessions. Best-effort: the caller already holds
     * the pair, so a failed write costs the next cold start a lookup and nothing
     * else.
     */
    private suspend fun writeDiskArt(
        repository: TmdbRepository,
        request: LandscapeArtRequest,
        tmdbArt: Pair<String?, String?>
    ) {
        val wrote = runCatchingCancellable {
            repository.writeJsonCacheRow(
                key = landscapeArtDiskKey(request.key),
                json = encodeLandscapeArtDiskEntry(LandscapeArtDiskEntry.of(tmdbArt)),
                now = System.currentTimeMillis()
            )
        }.isSuccess
        PerfTrace.recordCount(
            if (wrote) "home.artDiskWrites" else "home.artDiskWriteFail",
            1
        )
    }
}

/**
 * The landscape artwork for one card, resolved off [GlobalLandscapeArtCache].
 *
 * Returns the caller's own fallback pair immediately when [enabled] is false or
 * [addonId]/[addonType] is missing - so a portrait card, or a landscape card for
 * an item with no id to look up, costs nothing - and upgrades to the resolved
 * pair once the TMDB answer lands. The fallback's logo half is always null: a
 * card's clearlogo is TMDB's English wordmark or nothing (see
 * [LandscapeArtRequest]), never the add-on's own untestable one.
 *
 * [addonId] and [addonType] are the raw id and type the item is filed under
 * (anything [TmdbRepository.fetchEnrichedMetaCached] can resolve: "tt...",
 * "tmdb:...", a bare numeric TMDB id).
 */
@Composable
fun rememberGlobalLandscapeArt(
    enabled: Boolean,
    addonId: String?,
    addonType: String?,
    addonBackdrop: String? = null
): Pair<String?, String?> {
    val context = LocalContext.current
    val fallback = remember(addonBackdrop) {
        addonBackdrop to null
    }
    val request = remember(enabled, addonId, addonType, addonBackdrop) {
        if (enabled && !addonId.isNullOrBlank() && !addonType.isNullOrBlank()) {
            LandscapeArtRequest(
                id = addonId,
                type = addonType,
                addonBackdrop = addonBackdrop
            )
        } else {
            null
        }
    }

    val art by produceState(
        initialValue = request?.let { GlobalLandscapeArtCache.peek(it.key) } ?: fallback,
        key1 = request,
        key2 = fallback
    ) {
        value = request?.let { GlobalLandscapeArtCache.resolve(context, it) } ?: fallback
    }
    return art
}
