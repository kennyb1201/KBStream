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
import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The backdrop + clearlogo resolver behind the global "Landscape Posters"
 * setting, Home rails, the KB folders and the screensaver.
 *
 * It resolves raw candidate facts (TMDB clean/fallback/logo and Fanart
 * background/logo/thumb/banner), caches them by versioned language-partitioned
 * key, and returns the one atomic [LandscapeArt] verdict for the request.
 */

/** One resolve's answer, with the verdict, raw facts and diagnostics kept. */
internal data class LandscapeArtResolution(
    val art: LandscapeArt,
    val raw: Pair<String?, String?>,
    val answered: Boolean,
    val source: String,
    val waitMs: Long,
    val sources: LandscapeArtSources = LandscapeArtSources()
)

internal object GlobalLandscapeArtCache {

    private const val MAX_KEYS = 512

    // Insertion-ordered so eviction can name the oldest. Holds raw candidate
    // facts, not the request-specific verdict, so add-on/Top-10 merges are
    // always current and a language switch lands on a different memo key.
    private val memo =
        java.util.Collections.synchronizedMap(
            LinkedHashMap<String, LandscapeArtSources>()
        )

    private val semaphore = Semaphore(permits = 6)

    /** Legacy synchronous memo peek; defaults to the standard house style. */
    fun peek(key: String): LandscapeArt? =
        peek(key, tmdbOnly = false)

    /** Synchronous peek for the screensaver's Top 10 (tmdbOnly) requests. */
    fun peek(key: String, tmdbOnly: Boolean): LandscapeArt? {
        val language = TmdbLanguage.imageLanguage()
        val sources = memo[landscapeArtMemoKey(key, language, tmdbOnly)] ?: return null
        return decideLandscapeArt(
            sources = sources,
            request = LandscapeArtRequest(id = "", type = "", tmdbOnly = tmdbOnly)
        )
    }

    /** Synchronous peek that applies the exact request's merge rule. */
    fun peek(request: LandscapeArtRequest): LandscapeArt? {
        val language = TmdbLanguage.imageLanguage()
        val sources = memo[landscapeArtMemoKey(request.key, language, request.tmdbOnly)] ?: return null
        return decideLandscapeArt(sources, request)
    }

    /** Files raw candidate facts before the cards that will ask for them. */
    suspend fun prefetch(
        context: Context,
        requests: List<LandscapeArtRequest>
    ) {
        val language = TmdbLanguage.imageLanguage()
        requests.forEach { request ->
            if (memo.containsKey(landscapeArtMemoKey(request.key, language, request.tmdbOnly))) {
                return@forEach
            }
            // B1: a prefetch is background work and stands aside for a walk.
            walkQuiet.awaitQuiet()
            runCatchingCancellable { resolve(context, request) }
        }
    }

    suspend fun resolve(
        context: Context,
        request: LandscapeArtRequest
    ): LandscapeArt = resolveDetailed(context, request).art

    internal suspend fun resolveDetailed(
        context: Context,
        request: LandscapeArtRequest,
        onSource: ((String) -> Unit)? = null
    ): LandscapeArtResolution {
        val language = TmdbLanguage.imageLanguage()
        val memoKey = landscapeArtMemoKey(request.key, language, request.tmdbOnly)
        memo[memoKey]?.let { sources ->
            onSource?.invoke("mem")
            val art = decideLandscapeArt(sources, request)
            return LandscapeArtResolution(art, art.toPair(), true, "mem", 0L, sources)
        }

        val repository = TmdbRepository.getInstance(context.applicationContext)

        readDiskArt(repository, request, language)?.let { sources ->
            val art = decideLandscapeArt(sources, request)
            synchronized(memo) {
                putLandscapeArtMemo(memo, memoKey, sources, MAX_KEYS)
            }
            onSource?.invoke("disk")
            return LandscapeArtResolution(art, art.toPair(), true, "disk", 0L, sources)
        }

        var waitMs = 0L
        var source = "unknown"
        var answered = false
        var sources = LandscapeArtSources()

        suspend fun <T> gated(fetch: suspend () -> T): T {
            val before = android.os.SystemClock.elapsedRealtime()
            return semaphore.withPermit {
                waitMs += android.os.SystemClock.elapsedRealtime() - before
                fetch()
            }
        }

        if (isCollectionArtType(request.type)) {
            val collectionId = request.id.trim().toIntOrNull()
            if (collectionId != null) {
                val backdrop = runCatchingCancellable {
                    gated {
                        repository.fetchCollectionBackdropChoiceCached(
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
                val choice = backdrop.getOrNull()
                val choiceUrl = choice?.path?.let { TmdbRepository.BACKDROP_BASE + it }
                // File only a complete answer: a failed/empty backdrop or a
                // failed fanart logo call must not be written for a month.
                answered = backdrop.isSuccess && choice != null &&
                    logo.isSuccess && logo.getOrNull()?.answered == true
                sources = LandscapeArtSources(
                    tmdbClean = choiceUrl?.takeIf { choice?.clean == true },
                    tmdbFallback = choiceUrl?.takeIf { choice?.clean == false },
                    fanartLogo = logo.getOrNull()?.url
                )
                source = if (answered) "net" else "unknown"
            }
        } else {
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
                    // A1: only a Found detail with a non-null body is an answer.
                    // Transient, NotFound and a null success body all leave the
                    // card unanswered so the next visit re-asks.
                    val found = detail.getOrNull()
                        as? com.kennyb1201.kbstream.data.tmdb.TmdbDetailLookup.Found
                    val detailBody = found?.detail
                    answered = detail.isSuccess && detailBody != null
                    detailBody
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
                    val detailBody = detail.getOrNull()
                    answered = detail.isSuccess && detailBody != null
                    detailBody
                }

            val tmdbSources = resolvedDetail.landscapeArtSources(
                overrides = emptyMap(),
                legacyRanking = request.tmdbOnly
            )
            val fanartAnswered: Boolean
            if (request.tmdbOnly) {
                // Top 10 asks TMDB only: no Fanart service is consulted.
                fanartAnswered = true
                sources = tmdbSources
            } else if (resolvedDetail == null) {
                // A1: no detail means we could not consult Fanart for a TV id
                // either - that is not a proven "Fanart has nothing" answer.
                fanartAnswered = false
                sources = tmdbSources
            } else {
                val movie = TmdbRepository.normalizeMediaType(request.type) == "movie"
                var fanartId = when {
                    movie -> tmdbId ?: resolvedDetail.id
                    else -> resolvedDetail.externalIds?.tvdbId?.takeIf { it > 0 }
                }
                var fanartProvenInapplicable = false
                if ((fanartId == null || fanartId <= 0) && !movie) {
                    // A3: a slim `tt` detail carries no external_ids. Consult
                    // TMDB's external ids before treating Fanart as inapplicable;
                    // only a proven no-mapping answer counts as answered.
                    val resolvedTvdb = runCatchingCancellable {
                        gated { repository.resolveTvdbId(resolvedDetail.id, request.type) }
                    }.getOrNull()
                    if (resolvedTvdb != null && resolvedTvdb > 0) {
                        fanartId = resolvedTvdb
                    } else if (
                        repository.hasProvenNoTvdbMapping(resolvedDetail.id, request.type)
                    ) {
                        fanartProvenInapplicable = true
                    }
                }
                if (fanartId == null || fanartId <= 0) {
                    fanartAnswered = fanartProvenInapplicable
                    sources = tmdbSources
                } else {
                    val fanart = runCatchingCancellable {
                        gated {
                            FanartArtRepository.getInstance(context.applicationContext)
                                .landscapeArtCandidatesAnswer(
                                    kind = if (movie) FanartKind.Movie else FanartKind.Tv,
                                    id = fanartId
                                )
                        }
                    }.getOrNull()
                    fanartAnswered = fanart?.answered == true
                    sources = tmdbSources.copy(
                        fanartBackground = fanart?.background?.url,
                        fanartLogo = fanart?.logo,
                        fanartThumb = fanart?.thumb?.url,
                        fanartBanner = fanart?.banner?.url
                    )
                    com.kennyb1201.kbstream.data.fanart.FanartArtTelemetry.noteLandscape(
                        when {
                            !sources.tmdbClean.isNullOrBlank() -> "tmdb"
                            !sources.fanartBackground.isNullOrBlank() -> "background"
                            !sources.tmdbFallback.isNullOrBlank() -> "tmdb"
                            !sources.fanartThumb.isNullOrBlank() -> "thumb"
                            !sources.fanartBanner.isNullOrBlank() -> "banner"
                            else -> "addon"
                        }
                    )
                }
            }
            answered = answered && fanartAnswered
        }

        // Failure pairs are never cached: a failed TMDB or Fanart leg leaves
        // the next visit free to retry rather than parking a partial answer.
        if (answered) writeDiskArt(repository, request, sources, language)
        // A1: the session memo is gated on the same answer as the disk row.
        if (answered) {
            synchronized(memo) {
                putLandscapeArtMemo(memo, memoKey, sources, MAX_KEYS)
            }
        }

        val art = decideLandscapeArt(sources, request)
        return LandscapeArtResolution(art, art.toPair(), answered, source, waitMs, sources)
    }

    private suspend fun readDiskArt(
        repository: TmdbRepository,
        request: LandscapeArtRequest,
        language: String
    ): LandscapeArtSources? {
        val now = System.currentTimeMillis()
        val (json, updatedAt) = repository.readJsonCacheRow(
            landscapeArtDiskKey(request.key, language, request.tmdbOnly)
        ) ?: return null
        val entry = decodeLandscapeArtDiskEntry(json) ?: return null
        if (!landscapeArtDiskEntryIsFresh(now - updatedAt, entry)) return null
        return entry.toSources()
    }

    private suspend fun writeDiskArt(
        repository: TmdbRepository,
        request: LandscapeArtRequest,
        sources: LandscapeArtSources,
        language: String
    ) {
        val wrote = runCatchingCancellable {
            repository.writeJsonCacheRow(
                key = landscapeArtDiskKey(request.key, language, request.tmdbOnly),
                json = encodeLandscapeArtDiskEntry(LandscapeArtDiskEntry.ofSources(sources)),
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
 * The landscape artwork verdict for one card, resolved off
 * [GlobalLandscapeArtCache].
 *
 * With no lookup enabled or no id, the caller's add-on fallback is returned as
 * a BAKED verdict (corner suppressed) so a fallback never pairs a title/logo
 * over its own art.
 */
@Composable
fun rememberGlobalLandscapeArt(
    enabled: Boolean,
    addonId: String?,
    addonType: String?,
    addonBackdrop: String? = null
): LandscapeArt {
    val context = LocalContext.current
    val fallback = remember(addonBackdrop) {
        val url = addonBackdrop?.takeIf { it.isNotBlank() }
        LandscapeArt(
            backdropUrl = url,
            logoUrl = null,
            baked = url != null,
            source = if (url != null) LandscapeArtSource.ADDON else LandscapeArtSource.NONE,
            suppressedBy = if (url != null) "addon" else null
        )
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
        initialValue = request?.let { GlobalLandscapeArtCache.peek(it) } ?: fallback,
        key1 = request,
        key2 = fallback
    ) {
        value = request?.let { GlobalLandscapeArtCache.resolve(context, it) } ?: fallback
    }
    return art
}
