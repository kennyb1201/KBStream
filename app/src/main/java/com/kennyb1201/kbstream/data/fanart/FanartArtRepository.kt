package com.kennyb1201.kbstream.data.fanart

import android.content.Context
import com.kennyb1201.kbstream.data.art.ArtSourceAnswer
import com.kennyb1201.kbstream.data.art.SeasonPosterAnswer
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheDao
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * The one place the app asks fanart.tv for anything.
 *
 * Every surface goes through here - the season posters, the clearlogo fallback,
 * the backdrop fallback - so one title costs at most one call however many
 * screens want its art, and the cache rules live in exactly one file (see
 * [FanartRules] for the keying and the TTLs, and `EntityLogoCache` for the shape
 * this copies).
 *
 * ## The contract, which is the whole spec
 *
 * - **Lazy.** Nothing calls this ahead of a surface that is about to draw the
 *   art: no prefetch sweep, no rail-wide walk. A card that needs a logo asks for
 *   a logo; a season header that needs a poster asks for that season's poster.
 * - **TMDB first, always.** Callers reach here only after TMDB answered nothing.
 *   This object never decides to override TMDB art; it answers "what does fanart
 *   have", and the caller has already established that it needs it.
 * - **Fail soft.** No key, offline, a 429, a body that is not art: the answer is
 *   `null`, which every caller already treats as "draw whatever you drew before".
 *   Nothing here throws to a screen and nothing retries in a loop.
 * - **Cached.** Found art: 12h memory / 30 days disk. A proven miss: 24h. A
 *   failure: 1h, and it can never be mistaken for a miss. A title never resolved
 *   still costs one call - that is the price of a first answer.
 */
/**
 * Public so the graph can name it: it was `internal` while its only way in was
 * this companion, but a Hilt provider's return type - and a `@HiltViewModel`'s
 * parameter, which is what Home takes - is part of a public signature. Nothing
 * about the class's own construction changed; `getInstance` still owns it.
 */
class FanartArtRepository private constructor(context: Context) {

    private val appContext = context.applicationContext

    private val dao: TmdbJsonCacheDao by lazy {
        WatchHistoryDatabase.getInstance(appContext).tmdbJsonCacheDao()
    }

    private val tmdb by lazy { TmdbRepository.getInstance(appContext) }

    /** Guards the maps; never held across the network call. */
    private val mutex = Mutex()

    /** `(fetchedAt, art)` - art itself, or the JSON row's parsed bundle. */
    private val memory = ConcurrentHashMap<String, Pair<Long, FanartArt>>()

    /** When this title was proven to have no art (24h, see [FANART_MISS_TTL_MS]). */
    private val misses = ConcurrentHashMap<String, Long>()

    /** When a call for this title failed (1h). */
    private val failures = ConcurrentHashMap<String, Long>()

    /** Concurrent lookups of one title share one request (and its answer). */
    private val inFlight = HashMap<String, CompletableDeferred<Lookup>>()

    /**
     * One lookup's outcome: the art (or null), and whether fanart actually
     * ANSWERED.
     *
     * The second half is for callers that FILE the result: a null with
     * `answered = true` is "fanart holds nothing", and may be cached as such,
     * while a null with `answered = false` is "the call failed" and must not be
     * written down as an answer (see GlobalLandscapeArtCache's write-through).
     * A build with no fanart key answers too: nothing will ever come, so filing
     * "none" is the truth rather than a lost retry.
     */
    internal data class Lookup(val art: FanartArt?, val answered: Boolean)

    private val personalKey: String
        get() = AppPreferences.getFanartClientKey(appContext)

    /**
     * One title's bundle, or null.
     *
     * Null means "no art to draw" for every reason at once: no key in this build,
     * the service holds nothing, the call failed, or a previous call said one of
     * those recently. Callers treat them all the same, which is exactly what
     * fail-soft asks for.
     */
    suspend fun art(kind: FanartKind, id: Int?): FanartArt? = lookup(kind, id).art

    /** [art], plus whether the answer above is fanart's own (see [Lookup]). */
    internal suspend fun lookup(kind: FanartKind, id: Int?): Lookup {
        // No project key: fanart is silently off, and no request is made at all.
        // Answered, though: this build will never have a logo for anything, so
        // "none" is final and callers may file it.
        if (!FanartTv.isConfigured) return Lookup(art = null, answered = true)
        val resolvedId = id?.takeIf { it > 0 }
            ?: return Lookup(art = null, answered = true)
        val key = fanartCacheKey(kind, resolvedId)
        val now = System.currentTimeMillis()

        var shared: CompletableDeferred<Lookup>? = null
        var own: CompletableDeferred<Lookup>? = null

        // F1.4 (smoothness round 2): the mutex guards only the in-memory map
        // swap. The disk read and its JSON parse run off Main, outside the
        // mutex, so lookups for different titles proceed in parallel; the
        // in-flight slot still gives same-title single-flight.
        mutex.withLock {
            memory[key]?.let { (fetchedAt, cached) ->
                if (now - fetchedAt < FANART_MEMORY_TTL_MS) {
                    FanartArtTelemetry.noteArt(cached)
                    return Lookup(cached, answered = true)
                }
                memory.remove(key)
            }

            misses[key]?.let { missAt ->
                if (now - missAt < FANART_MISS_TTL_MS) {
                    return Lookup(null, answered = true)
                }
                misses.remove(key)
            }

            failures[key]?.let { failedAt ->
                if (now - failedAt < FANART_FAILURE_TTL_MS) {
                    return Lookup(null, answered = false)
                }
                failures.remove(key)
            }

            inFlight[key]?.let { pending ->
                shared = pending
                return@withLock
            }

            val registered = CompletableDeferred<Lookup>()
            inFlight[key] = registered
            own = registered
        }

        shared?.let { return it.await() }
        val deferred = own ?: return Lookup(null, answered = false)

        // Disk layer, read and parsed off Main and outside the mutex.
        val diskAnswer: Lookup? = try {
            withContext(Dispatchers.IO) {
                val disk = runCatching { dao.getByKey(key) }.getOrNull()
                if (disk == null) {
                    null
                } else {
                    val parsed = fanartArtFromJson(disk.json)
                    val at = System.currentTimeMillis()
                    when {
                        parsed != null && !parsed.isEmpty &&
                            at - disk.updatedAt < fanartDiskTtlMs(
                            parsed,
                            TmdbLanguage.explicitAppLanguage()
                        ) -> {
                            mutex.withLock { memory[key] = disk.updatedAt to parsed }
                            FanartArtTelemetry.noteArt(parsed)
                            Lookup(parsed, answered = true)
                        }
                        disk.json == FANART_DISK_MISS_JSON &&
                            at - disk.updatedAt < FANART_MISS_TTL_MS -> {
                            mutex.withLock { misses[key] = disk.updatedAt }
                            Lookup(null, answered = true)
                        }
                        else -> null
                    }
                }
            }
        } catch (failure: Throwable) {
            releaseLookup(key, deferred, answer = null)
            throw failure
        }
        if (diskAnswer != null) {
            releaseLookup(key, deferred, diskAnswer)
            return diskAnswer
        }

        // The fetch is the ONE cancellable step, and the release below has to
        // survive a cancellation of it (spec 2026-11-30, season posters). It
        // used to be a bare remove/complete pair after the `when`, which a
        // cancelled lookup skipped: the title's slot stayed in [inFlight] with
        // a deferred nobody would ever complete, and EVERY later lookup for
        // that show - every season, its clearlogo, its backdrop - awaited it
        // forever. Process-wide, so re-entering Detail changed nothing and only
        // a force-stop cleared it. Same shape as
        // `TmdbHeroArtworkRepository.abandonFetch`.
        val result = try {
            withContext(Dispatchers.IO) {
                FanartTv.fetch(kind, resolvedId, personalKey.ifBlank { null })
            }
        } catch (failure: Throwable) {
            // Cancellation included: anyone sharing this fetch is told "nothing
            // came back" and the slot is freed for the next lookup to retry,
            // instead of both being orphaned.
            releaseLookup(key, deferred, answer = null)
            throw failure
        }
        val answer: Lookup = when (result) {
            is FanartResult.Found -> {
                FanartArtTelemetry.noteArt(result.art)
                val at = System.currentTimeMillis()
                memory[key] = at to result.art
                trimOldest(memory, FANART_MEMORY_MAX_ENTRIES) { it.first }
                failures.remove(key)
                misses.remove(key)
                runCatching {
                    dao.upsert(
                        TmdbJsonCacheEntity(
                            key = key,
                            json = fanartArtToJson(result.art),
                            updatedAt = at
                        )
                    )
                }
                Lookup(result.art, answered = true)
            }
            FanartResult.NotFound -> {
                FanartArtTelemetry.noteArt(null)
                // A real answer, kept for a day: fanart has nothing for this
                // title, and re-asking on every screen load is the cost this row
                // exists to avoid.
                val at = System.currentTimeMillis()
                misses[key] = at
                trimOldest(misses, FANART_MEMORY_MAX_ENTRIES * 4) { it }
                runCatching {
                    dao.upsert(
                        TmdbJsonCacheEntity(
                            key = key,
                            json = FANART_DISK_MISS_JSON,
                            updatedAt = at
                        )
                    )
                }
                Lookup(art = null, answered = true)
            }
            FanartResult.Failed -> {
                // Never recorded as an answer - only as a reason not to hammer
                // the service again for an hour.
                failures[key] = System.currentTimeMillis()
                trimOldest(failures, FANART_MEMORY_MAX_ENTRIES * 4) { it }
                Lookup(art = null, answered = false)
            }
        }

        releaseLookup(key, deferred, answer)
        return answer
    }

    /**
     * Frees this lookup's slot and hands its answer to everyone sharing it.
     *
     * Un-cancellable on purpose: the release itself suspends on [mutex], and it
     * runs on the cancellation path too, where a plain `withLock` would throw
     * at once and leave the map entry and its deferred exactly as they were -
     * the orphaned-deferred hang this exists to prevent (see [lookup], and
     * `TmdbHeroArtworkRepository.abandonFetch` for the same fix in the hero
     * cache).
     *
     * A null [answer] is an owner that never got one: the waiters are completed
     * with a fail-soft "did not answer" rather than being cancelled with it (a
     * cancellation in this scope must not cancel theirs), and nothing is filed
     * - so the next lookup for the title is free to ask fanart again.
     */
    private suspend fun releaseLookup(
        key: String,
        deferred: CompletableDeferred<Lookup>,
        answer: Lookup?
    ) {
        withContext(NonCancellable) {
            mutex.withLock { inFlight.remove(key) }
            deferred.complete(answer ?: Lookup(art = null, answered = false))
        }
    }

    /**
     * Drops the oldest entries when a cache grows past [max].
     *
     * The maps used to be bounded only by how many titles the viewer opened,
     * which never falls - a browsing session could retain every fanart bundle it
     * had ever seen. The drain is deliberately chunked (a quarter of the cap at
     * a time, not one row) so the next check does not run immediately.
     */
    private fun <T> trimOldest(
        map: ConcurrentHashMap<String, T>,
        max: Int,
        ageOf: (T) -> Long
    ) {
        val size = map.size
        if (size <= max) return
        val drop = (size - max).coerceAtLeast(max / 4)
        map.entries
            .sortedBy { ageOf(it.value) }
            .take(drop)
            .forEach { map.remove(it.key) }
    }

    /**
     * The poster for exactly [season] on a show, or null.
     *
     * fanart's `seasonposter` first, then TMDB's season poster, then nothing.
     * Both legs draw only allowed art: profile language, then English, then
     * textless; a foreign-only answer counts as none and falls through.
     * It never answers with the show's own poster or another season's - a season
     * request returns season art or nothing (see [fanartSeasonPoster]).
     *
     * [tvdbId] is the fanart key for a show; [tmdbTvId] is the TMDB season
     * fallback's key. Either may be null; both null answers null.
     */
    suspend fun seasonPoster(
        tvdbId: Int?,
        tmdbTvId: Int?,
        season: Int?,
        wantFullSize: Boolean = false
    ): String? = seasonPosterAnswer(tvdbId, tmdbTvId, season, wantFullSize).url

    /**
     * The same lookup as [seasonPoster], saying what each source ANSWERED rather
     * than only what URL came out of it (spec 2026-11-14, F2).
     *
     * [art] is fail-soft by design, so its null is three answers at once: no key,
     * a proven miss, or a call that failed. Only the middle one means "fanart has
     * no poster for this season", and the Detail page may only clear its poster
     * on that - a failed lookup has to leave the poster it had. Here the bundle
     * itself separates them: a bundle that arrived without an allowed season
     * poster is a NONE, while no bundle at all (when this build has a key) is
     * UNANSWERED.
     */
    suspend fun seasonPosterAnswer(
        tvdbId: Int?,
        tmdbTvId: Int?,
        season: Int?,
        wantFullSize: Boolean = false
    ): SeasonPosterAnswer {
        val number = season?.takeIf { it >= 0 }
            ?: return SeasonPosterAnswer(null, tvdbId, ArtSourceAnswer.NO_KEY, ArtSourceAnswer.NO_KEY)

        val bundle = tvdbId?.takeIf { it > 0 }?.let { art(FanartKind.Tv, it) }
        val preferredLanguage = runCatching {
            AppPreferences.getPreferredAudioLanguage(appContext)
        }.getOrNull()
        val fanartUrl = bundle
            ?.let { fanartSeasonPoster(it.seasonPosters, number, preferredLanguage) }
            ?.url
            ?.let { if (wantFullSize) it else fanartBigPreviewUrl(it) }
        if (!fanartUrl.isNullOrBlank()) {
            return SeasonPosterAnswer(
                url = fanartUrl,
                tvdbId = tvdbId,
                fanart = ArtSourceAnswer.FOUND,
                // Never asked: fanart answered first.
                tmdb = ArtSourceAnswer.UNANSWERED
            )
        }

        val fanartAnswer = when {
            tvdbId == null || tvdbId <= 0 -> ArtSourceAnswer.NO_KEY
            bundle == null -> ArtSourceAnswer.UNANSWERED
            else -> ArtSourceAnswer.NONE
        }
        val tmdbAnswer = tmdb.seasonPosterAnswer(tmdbTvId, number)
        return SeasonPosterAnswer(
            url = tmdbAnswer.url,
            tvdbId = tvdbId,
            fanart = fanartAnswer,
            tmdb = tmdbAnswer.answer
        )
    }

    /**
     * A wordmark for a title TMDB had none for, or null.
     *
     * Movies go by TMDB id; shows go by TVDB id, because that is the id space
     * fanart's TV endpoint reads (see [resolveClearlogo]). The caller is the one
     * that established TMDB's logo is missing - this never competes with it.
     */
    suspend fun clearlogo(kind: FanartKind, id: Int?): String? =
        art(kind, id)?.let { bundle ->
            pickFanartLandscapeImage(
                bundle.logos,
                FanartLandscapeSlot.Logo,
                TmdbLanguage.explicitAppLanguage()
            )?.url
        }

    /**
     * A clearlogo for a surface that FILES the answer, and whether it is one.
     *
     * [clearlogo] answers `null` for "fanart has no logo" and "the call failed"
     * alike, which is right for a caller drawing whatever it has, and wrong for
     * one writing a disk row: the collection tiles cache backdrop-plus-logo for
     * a month, so a single failed call filed as "no logo" would leave a
     * franchise wordmark missing for a month. [LogoAnswer.answered] is false in
     * exactly the case that must not be filed.
     */
    internal suspend fun clearlogoAnswer(kind: FanartKind, id: Int?): LogoAnswer {
        val lookup = lookup(kind, id)
        return LogoAnswer(
            url = lookup.art?.let { bundle ->
                pickFanartLandscapeImage(
                    bundle.logos,
                    FanartLandscapeSlot.Logo,
                    TmdbLanguage.explicitAppLanguage()
                )?.url
            },
            answered = lookup.answered
        )
    }

    /** One clearlogo request's outcome: the URL (or none), and whether fanart answered. */
    internal data class LogoAnswer(val url: String?, val answered: Boolean)

    /**
     * A backdrop for a title TMDB had none for, or null.
     *
     * [want4k] asks for the 3840x2160 set first (a hero that draws large), and
     * still answers a 1080p one when the 4K set is empty - a slightly softer
     * backdrop beats none.
     */
    suspend fun backdrop(kind: FanartKind, id: Int?, want4k: Boolean = false): String? {
        val bundle = art(kind, id) ?: return null
        val preferred = if (want4k) {
            pickFanartImage(bundle.backgrounds4k) ?: pickFanartImage(bundle.backgrounds)
        } else {
            pickFanartImage(bundle.backgrounds) ?: pickFanartImage(bundle.backgrounds4k)
        }
        return preferred?.url
    }

    /**
     * The best thumb and the best banner for a landscape card, from the one
     * bundle fetch (`art` already loads both lists). Returned at card size
     * (`bigpreview`).
     *
     * Both candidates are exposed separately so the card-art merge can rank a
     * 16:9 thumb above TMDB and keep the wide banner as a last resort (spec
     * 2026-12-17, Batch A).
     */
    suspend fun landscapeArtCandidates(
        kind: FanartKind,
        id: Int?
    ): FanartLandscapeCandidates? {
        val answer = landscapeArtCandidatesAnswer(kind, id)
        if (
            answer.thumb == null && answer.banner == null &&
            answer.background == null && answer.logo.isNullOrBlank()
        ) {
            return null
        }
        return FanartLandscapeCandidates(
            thumb = answer.thumb,
            banner = answer.banner,
            background = answer.background,
            logo = answer.logo
        )
    }

    /**
     * The house-style landscape candidates plus whether fanart answered at all.
     *
     * Clean backgrounds and the English logo feed the clean+corner treatment;
     * thumb and banner are baked and only used as the last-resort suppress
     * treatment. [FanartLandscapeAnswer.answered] is false for a failed call so
     * a partial failure pair can never be written down as a month-long answer.
     */
    internal suspend fun landscapeArtCandidatesAnswer(
        kind: FanartKind,
        id: Int?
    ): FanartLandscapeAnswer {
        val lookup = lookup(kind, id)
        val bundle = lookup.art
        fun landscape(image: FanartImage?, source: FanartLandscapeArt.Source): FanartLandscapeArt? =
            image?.let {
                FanartLandscapeArt(
                    url = fanartBigPreviewUrl(it.url),
                    originalUrl = it.url,
                    source = source
                )
            }
        val appLanguage = TmdbLanguage.explicitAppLanguage()
        return FanartLandscapeAnswer(
            thumb = landscape(
                bundle?.let {
                    pickFanartLandscapeImage(it.thumbs, FanartLandscapeSlot.Thumb, appLanguage)
                },
                FanartLandscapeArt.Source.Thumb
            ),
            banner = landscape(
                bundle?.let {
                    pickFanartLandscapeImage(it.banners, FanartLandscapeSlot.Banner, appLanguage)
                },
                FanartLandscapeArt.Source.Banner
            ),
            background = landscape(
                bundle?.let {
                    pickFanartLandscapeImage(it.backgrounds, FanartLandscapeSlot.Background, appLanguage)
                },
                FanartLandscapeArt.Source.Background
            ),
            logo = bundle?.let {
                pickFanartLandscapeImage(it.logos, FanartLandscapeSlot.Logo, appLanguage)?.url
            },
            answered = lookup.answered
        )
    }

    /**
     * The best thumb, or the best banner when the title has no thumb. Kept for
     * callers that only want one URL; the landscape-card chain uses
     * [landscapeArtCandidates] so it can place TMDB between thumb and banner.
     */
    suspend fun landscapeArt(kind: FanartKind, id: Int?): FanartLandscapeArt? {
        val candidates = landscapeArtCandidates(kind, id) ?: return null
        val chosen = candidates.thumb ?: candidates.banner ?: return null
        FanartArtTelemetry.noteLandscape(
            if (chosen.source == FanartLandscapeArt.Source.Thumb) "thumb" else "banner"
        )
        return chosen
    }

    /** Drops the session memo (memory pressure, same as the other caches). */
    fun releaseMemory() {
        memory.clear()
    }

    /** The Fanart landscape-card answer: a card-sized URL and which source it is. */
    data class FanartLandscapeArt(
        val url: String,
        val originalUrl: String,
        val source: Source
    ) {
        enum class Source { Banner, Thumb, Background }
    }

    /** Both landscape candidates from one bundle: 16:9 thumb and wide banner. */
    data class FanartLandscapeCandidates(
        val thumb: FanartLandscapeArt?,
        val banner: FanartLandscapeArt?,
        val background: FanartLandscapeArt? = null,
        val logo: String? = null
    )

    /** All house-style landscape candidates plus fanart's answered provenance. */
    internal data class FanartLandscapeAnswer(
        val thumb: FanartLandscapeArt? = null,
        val banner: FanartLandscapeArt? = null,
        val background: FanartLandscapeArt? = null,
        val logo: String? = null,
        val answered: Boolean = false
    )

    companion object {
        /**
         * The disk row that records a proven miss. Not JSON at all: a row with
         * this marker can only ever mean "fanart answered nothing", so it can
         * never be parsed as art and can never be confused with an empty bundle
         * written for another reason.
         */
        internal const val FANART_DISK_MISS_JSON = "{\"__fanart_miss\":true}"

        @Volatile
        private var instance: FanartArtRepository? = null

        /**
         * Process-wide instance; context is retained as the application one.
         *
         * Still the single owner: [com.kennyb1201.kbstream.di.LegacySingletonsModule]
         * delegates to this accessor, exactly as it does for the other
         * singletons, so a composable that asks here and a ViewModel that is
         * injected with it hold the same object and the same caches.
         */
        fun getInstance(context: Context): FanartArtRepository =
            instance ?: synchronized(this) {
                instance ?: FanartArtRepository(context).also { instance = it }
            }
    }
}
