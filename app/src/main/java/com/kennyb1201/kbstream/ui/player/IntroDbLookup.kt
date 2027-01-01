package com.kennyb1201.kbstream.ui.player

import android.content.Context
import com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
import com.kennyb1201.kbstream.data.reporting.IntroDbLookupDiagnostics
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tvdb.TvdbOrderStore
import com.kennyb1201.kbstream.data.tvdb.TvdbOrders
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Builds the F1 identity bundle from LOCAL stores only (no network): the
 * chosen TVDB order, its catalogue row for this TMDB episode, the stored TVDB
 * id, and any cached TVDB aired-order episode records joined by air date.
 */
internal object IntroDbIdentityResolver {

    fun stableShowId(
        parentId: String,
        episodeStreamId: String? = null,
        resolvedTmdbId: Int? = null
    ): String? {
        val root = EpisodeMatch.seriesRootFrom(episodeStreamId) ?: parentId.trim()
        val tmdb = resolvedTmdbId?.takeIf { it > 0 }
            ?: tmdbIdFromParentId(root)
            ?: tmdbIdFromParentId(parentId)
        return EpisodeSchemeStore.stableShowId(root, tmdb)
    }

    fun resolve(
        context: Context,
        parentId: String,
        season: Int?,
        episode: Int?,
        durationMs: Long?,
        episodeStreamId: String? = null,
        resolvedTmdbId: Int? = null
    ): IntroDbIdentity {
        val stable = stableShowId(parentId, episodeStreamId, resolvedTmdbId)
        val chosen = if (stable != null) TvdbOrderStore.chosen(context, stable) else null
        val catalogue = if (stable != null) TvdbOrderStore.catalogue(context, stable) else null
        val orderRow = if (season != null && episode != null) {
            catalogue?.orderFor(season, episode)
        } else {
            null
        }
        var airedSeason: Int? = null
        var airedEpisode: Int? = null
        if (season != null && episode != null) {
            // An official catalogue row already carries TVDB aired numbers.
            if (catalogue != null && TvdbOrders.isOfficial(catalogue.seasonType)) {
                catalogue.orderFor(season, episode)?.let { row ->
                    airedSeason = row.orderSeason
                    airedEpisode = row.orderEpisode
                }
            }
            // Otherwise join the cached TVDB default-order records to this
            // episode by the chosen order row's air date (same broadcast), or
            // by identity when the show is on the official order. Local only.
            if (airedSeason == null && stable != null) {
                val defaults = TvdbOrderStore.episodes(context, stable, "default")
                if (!defaults.isNullOrEmpty()) {
                    // Join on the broadcast air date only: matching by
                    // number would assume TMDB and TVDB aired numbers agree,
                    // which is the numbering bug F1 exists to remove.
                    val match = uniqueAirDateIndex(defaults.map { it.airDate }, orderRow?.airDate)
                        ?.let { defaults[it] }
                    if (match != null) {
                        airedSeason = match.season
                        airedEpisode = match.number
                    }
                }
            }
        }
        return IntroDbIdentity(
            parentId = parentId.trim(),
            tmdbSeason = season,
            tmdbEpisode = episode,
            tvdbId = if (stable != null) TvdbOrderStore.tvdbId(context, stable) else null,
            orderType = chosen,
            orderSeason = orderRow?.orderSeason,
            orderEpisode = orderRow?.orderEpisode,
            airedSeason = airedSeason,
            airedEpisode = airedEpisode,
            durationMs = durationMs?.takeIf { it > 0L },
            language = runCatching { AppPreferences.getPreferredAudioLanguage(context) }
                .getOrNull()?.trim()?.takeIf { it.isNotEmpty() },
            profileKey = runCatching {
                val active = ProfileManager.activeProfile.value
                val id = active?.id ?: ProfileStorage.activeProfileId(context) ?: "global"
                val kids = active?.let { !it.guest && it.kidsMaxAge != null } ?: false
                "$id:${if (kids) "kids" else "adult"}"
            }.getOrNull()
        )
    }
}

/**
 * The cached entry point every playback lookup uses (F2).
 *
 * Cache reads happen before any network work. Playback never waits on a cache
 * write or on prefetch; the players call this on their IO scope. Diagnostics
 * carry counts and reason words only - never ids, titles or keys.
 */
internal object IntroDbLookup {

    /** One prefetch chain at a time across the process (F2.4). */
    private val prefetchGate = Mutex()

    /** Concurrent load/prefetch for one cache key coalesces to one chain walk. */
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<IntroDbChainResult>>()

    private suspend fun coalescedChain(
        key: String,
        identity: IntroDbIdentity,
        showTitle: String?,
        animeSkipClientId: String?
    ): IntroDbChainResult {
        while (true) {
            inFlight[key]?.let { return it.await() }
            val mine = CompletableDeferred<IntroDbChainResult>()
            if (inFlight.putIfAbsent(key, mine) != null) continue
            try {
                val result = fetchIntroDbChain(identity, showTitle, animeSkipClientId)
                mine.complete(result)
                return result
            } catch (t: Throwable) {
                mine.completeExceptionally(t)
                throw t
            } finally {
                inFlight.remove(key, mine)
            }
        }
    }

    suspend fun load(
        context: Context,
        identity: IntroDbIdentity,
        showTitle: String?,
        animeSkipClientId: String?
    ): List<IntroDbStamp> = withContext(Dispatchers.IO) {
        val key = introDbCacheKey(identity, !animeSkipClientId.isNullOrBlank())
        val now = System.currentTimeMillis()
        val hit = IntroDbCache.get(context, key, now)
        if (hit != null) {
            if (hit.outcome == "prefetch") {
                IntroDbCache.markPrefetchConsumed(context, key, now)
            }
            record(
                cache = hit.outcome,
                legsAnswered = 0,
                legsAsked = 0,
                stamps = hit.entry.stamps,
                mapping = introDbMappingDiagnostic(identity),
                ms = 0L,
                write = "none"
            )
            return@withContext hit.entry.stamps
        }

        val result = coalescedChain(key, identity, showTitle, animeSkipClientId)
        val writable = introDbCacheWritable(identity, result.fullAnswer, result.stamps.isNotEmpty())
        val writeWord = when {
            !result.fullAnswer && result.legsAsked > 0 -> "partial-never-cached"
            writable -> if (result.stamps.isNotEmpty()) "positive" else "negative"
            else -> "none"
        }
        if (writable) {
            val entry = IntroDbCacheEntry(
                createdAtMs = System.currentTimeMillis(),
                ttlMs = introDbCacheTtlMs(result.stamps.isNotEmpty()),
                stamps = result.stamps,
                prefetched = false
            )
            IntroDbCache.put(context, key, entry)
        }
        record(
            cache = "miss",
            legsAnswered = result.legsAnswered,
            legsAsked = result.legsAsked,
            stamps = result.stamps,
            mapping = result.mappingDiagnostic,
            ms = result.elapsedMs,
            legOutcomes = result.legOutcomes,
            write = writeWord
        )
        result.stamps
    }

    /**
     * Background warm for the next episode (F2.4): no UI, no diagnostics line
     * of its own, skipped when a fresh cache entry already exists, and skipped
     * entirely when every leg failed (failures are never cached). Callers keep
     * at most one prefetch job in flight and cancel it when the session ends.
     */
    suspend fun prefetch(
        context: Context,
        identity: IntroDbIdentity,
        showTitle: String?,
        animeSkipClientId: String?
    ) = withContext(Dispatchers.IO) {
        prefetchGate.withLock {
            val key = introDbCacheKey(identity, !animeSkipClientId.isNullOrBlank())
            // Duration-blind prefetch would land under the wrong bucket: defer it.
            if (introDbDurationBucketMs(identity.durationMs) == null) return@withLock
            if (IntroDbCache.get(context, key, System.currentTimeMillis()) != null) return@withLock
            val result = coalescedChain(key, identity, showTitle, animeSkipClientId)
            if (!introDbCacheWritable(identity, result.fullAnswer, result.stamps.isNotEmpty())) {
                return@withLock
            }
            val entry = IntroDbCacheEntry(
                createdAtMs = System.currentTimeMillis(),
                ttlMs = introDbCacheTtlMs(result.stamps.isNotEmpty()),
                stamps = result.stamps,
                prefetched = true
            )
            IntroDbCache.put(context, key, entry)
        }
    }

    private fun record(
        cache: String,
        legsAnswered: Int,
        legsAsked: Int,
        stamps: List<IntroDbStamp>,
        mapping: String,
        ms: Long,
        legOutcomes: List<IntroDbLegRecord> = emptyList(),
        write: String = ""
    ) {
        IntroDbLookupDiagnostics.record(
            formatIntroDbLookupDiagnostic(
                cache = cache,
                legsAnswered = legsAnswered,
                legsAsked = legsAsked,
                stamps = stamps,
                mapping = mapping,
                ms = ms,
                legOutcomes = legOutcomes,
                write = write
            )
        )
    }
}
