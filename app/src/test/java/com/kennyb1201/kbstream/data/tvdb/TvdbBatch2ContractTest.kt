package com.kennyb1201.kbstream.data.tvdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch-2 wiring contract (spec 2026-12-14, F2-F6): gap-fill only, existing
 * sources win, lazy/cached, and the built-in key stays conservative.
 */
class TvdbBatch2ContractTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    if (file.isFile) return file.readText()
                    throw AssertionError("source missing: ${file.absolutePath}")
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private val tvdb = "com/kennyb1201/kbstream/data/tvdb/"
    private val client by lazy { source("${tvdb}TvdbApiClient.kt") }
    private val store by lazy { source("${tvdb}TvdbOrderStore.kt") }
    private val ordersRepo by lazy { source("${tvdb}TvdbOrderRepository.kt") }
    private val gapRepo by lazy { source("${tvdb}TvdbEpisodeGapRepository.kt") }
    private val gapRules by lazy { source("${tvdb}TvdbGapFill.kt") }
    private val artRepo by lazy { source("${tvdb}TvdbArtworkRepository.kt") }
    private val artRules by lazy { source("${tvdb}TvdbArtwork.kt") }
    private val idResolver by lazy { source("${tvdb}TvdbIdResolver.kt") }
    private val updates by lazy { source("${tvdb}TvdbUpdatesRepository.kt") }
    private val prefetch by lazy { source("${tvdb}TvdbPrefetchRepository.kt") }
    private val gate by lazy { source("${tvdb}TvdbForegroundGate.kt") }
    private val tmdb by lazy { source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt") }
    private val detailVm by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt") }
    private val detailScreen by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt") }
    private val phoneScreen by lazy { source("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt") }
    private val mediaArt by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailMediaArt.kt") }
    private val episodeOrderSection by lazy { source("com/kennyb1201/kbstream/ui/detail/EpisodeOrderSection.kt") }
    private val homeVm by lazy { source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt") }
    private val mainApp by lazy { source("com/kennyb1201/kbstream/MainApplication.kt") }
    private val updatesWorker by lazy { source("com/kennyb1201/kbstream/work/TvdbUpdatesWorker.kt") }
    private val prefetchWorker by lazy { source("com/kennyb1201/kbstream/work/TvdbPrefetchWorker.kt") }

    // ── F2: episode gap-fill ──────────────────────────────────────────────

    @Test
    fun `F2 TVDB gap-fill is lazy on Detail open, cached with catalogue TTL, and never blocks the row`() {
        assertTrue(
            "the client reads TVDB's episode overview and image",
            client.contains("overview = node.optString(\"overview\")") &&
                client.contains("image = node.optString(\"image\")")
        )
        assertTrue(
            "the gap cache uses the same 24h memory / 7d disk TTLs as the order catalogue",
            store.contains("fun episodes(") && store.contains("fun putEpisodes(") &&
                store.contains("KEY_EPISODES_PREFIX") &&
                store.contains("const val MEMORY_TTL_MS = 24L * 60L * 60L * 1000L") &&
                store.contains("const val DISK_TTL_MS = 7L * 24L * 60L * 60L * 1000L")
        )
        assertTrue(
            "a gap fetch is one lazy read for the opened show and never a bulk walk",
            gapRepo.contains("TvdbOrderStore.episodes(context, key, type)") &&
                gapRepo.contains("TvdbApiClient.seriesEpisodes(context, id, type, background)") &&
                gapRepo.contains("TvdbOrderStore.putEpisodes(context, key, type, read.episodes)") &&
                gapRepo.contains("if (episodes.isEmpty()) return episodes")
        )
        val publishAt = detailVm.indexOf("val seasonEpisodes = applyAirDateCorrections(answer.episodes, season)")
        val fillAt = detailVm.indexOf("TvdbEpisodeGapRepository.fillSeason(")
        assertTrue(
            "the TMDB row is published before the TVDB gap-fill runs",
            publishAt > 0 && fillAt > publishAt
        )
        assertTrue(
            "the fill re-publishes only when the season on screen is still the same",
            detailVm.contains("if (latestEpisodeSeasonRequest == season)") &&
                detailVm.contains("if (filled != publishedEpisodes)")
        )
    }

    @Test
    fun `F2 TMDB wins where present and fills only unknown fields`() {
        assertTrue(
            "the pure rule fills only blank TMDB fields",
            gapRules.contains("if (tmdbName.isNullOrBlank()) fill.name else null") &&
                gapRules.contains("if (tmdbOverview.isNullOrBlank()) fill.overview else null") &&
                gapRules.contains("if (tmdbAirDate.isNullOrBlank()) fill.airDate else null") &&
                gapRules.contains("if (tmdbImage.isNullOrBlank()) fill.image else null")
        )
        assertTrue(
            "a chosen alternate order's catalogue drives the matching first",
            gapRules.contains("if (catalogue != null && catalogue.seasonType.isNotBlank())") &&
                gapRules.contains("it.tmdbSeason == season && it.tmdbEpisode != null")
        )
        assertTrue(
            "cached TVDB dates reach CW/Upcoming season reads without a network call",
            tmdb.contains("named = withCachedTvdbFill(named, season, streamRootId, tvId)") &&
                tmdb.contains("episodes = withCachedTvdbFill(episodes, season, streamRootId, tvId)") &&
                gapRepo.contains("fun fillFromCache(") &&
                gapRepo.contains("TvdbOrderStore.episodes(context, key, chosen)")
        )
        assertTrue(
            "specials presence is exposed to both Detail screens and S0 is added only when TMDB lacks it",
            detailVm.contains("internal val tvdbSpecials: StateFlow<Boolean>") &&
                detailScreen.contains("if (tvdbSpecials && 0 !in base) base + 0 else base") &&
                phoneScreen.contains("tvdbSpecials && base.none { it.seasonNumber == 0 }") &&
                gapRepo.contains("tvdbSpecials(records)")
        )
        assertTrue(
            "TVDB never invents an episode list on an empty season-type answer",
            gapRepo.contains("TvdbEpisodesRead.Empty ->") &&
                gapRepo.contains("not caching or filling")
        )
    }

    // ── F3: id resolution ────────────────────────────────────────────────

    @Test
    fun `F3 tvdb rows resolve through TVDB remote ids and the existing external-id bridge`() {
        assertTrue(
            "the client reads /series/{id}/extended remoteIds",
            client.contains("\"\${TvdbConfig.API_BASE}/series/\$id/extended\"") &&
                client.contains("parseRemoteIds") &&
                client.contains("optJSONArray(\"remoteIds\")")
        )
        assertTrue(
            "the resolver caches positive answers long and negative answers short",
            idResolver.contains("POSITIVE_TTL_MS = 30L * 24L * 60L * 60L * 1000L") &&
                idResolver.contains("NEGATIVE_TTL_MS = 6L * 60L * 60L * 1000L") &&
                idResolver.contains("rememberPositive") && idResolver.contains("rememberNegative")
        )
        assertTrue(
            "single-flight per id: concurrent lookups share one request",
            idResolver.contains("flights.getOrPut(key) { Mutex() }") &&
                idResolver.contains("mutex.withLock")
        )
        assertTrue(
            "TVDB's IMDb id bridges through the existing TMDB /find path (series and movie)",
            idResolver.contains("TmdbRepository.getInstance(context).resolveTmdbId(imdbId, normalizedType)") &&
                idResolver.contains("if (normalizedType != \"series\" && normalizedType != \"movie\") return null")
        )
        assertTrue(
            "Detail, enriched meta and badge resolution all fall back to it",
            tmdb.contains("TvdbIdResolver.resolveTvdbIdToTmdb(appContext, trimmedId, normalizedType)") &&
                tmdb.contains("TvdbIdResolver.resolveTvdbIdToTmdb(appContext, tvdbId, normalizedType)") &&
                tmdb.contains("TvdbIdResolver.resolveTvdbIdToTmdb(appContext, tvdbId, type)")
        )
        assertTrue(
            "a failed lookup degrades to today's null",
            idResolver.contains("getOrNull()") && idResolver.contains("return null")
        )
    }

    // ── F4: artwork fallback ──────────────────────────────────────────────

    @Test
    fun `F4 TVDB artwork is the last rung after TMDB and Fanart, cached URLs only`() {
        assertTrue(
            "the client calls /series/{id}/artworks and parses rows",
            client.contains("\"\${TvdbConfig.API_BASE}/series/\$id/artworks\"") &&
                source("${tvdb}TvdbArtworkJson.kt").contains("parseTvdbArtworks")
        )
        assertTrue(
            "artwork types are series banner 1, poster 2, background 3",
            artRules.contains("TVDB_ART_BANNER = 1") &&
                artRules.contains("TVDB_ART_POSTER = 2") &&
                artRules.contains("TVDB_ART_BACKGROUND = 3")
        )
        assertTrue(
            "artwork URLs are cached with the existing URL cache, not a new image pipeline",
            artRepo.contains("TvdbOrderStore.artworks(context, id)") &&
                artRepo.contains("TvdbOrderStore.putArtworks(context, id, fetched)") &&
                store.contains("fun artworks(") && store.contains("fun putArtworks(")
        )
        assertTrue(
            "both Detail heroes put TVDB after TMDB and Fanart, before the poster fallback",
            detailScreen.contains("backdropArtUrl\n                    ?: fanartBackdropUrl\n") &&
                detailScreen.contains("?: tvdbArt?.background") &&
                phoneScreen.contains("?: fanartBackdropUrl") &&
                phoneScreen.contains("?: tvdbArt?.background")
        )
        assertTrue(
            "the media rail appends TVDB art only when TMDB and Fanart are both empty",
            mediaArt.contains("val tvdbUrls = if (tmdb.isEmpty() && fanartUrls.isEmpty())") &&
                mediaArt.contains("remoteUrls = fanartUrls + tvdbUrls")
        )
        assertTrue(
            "the Home Simkl card backdrop uses TVDB only after Fanart misses",
            homeVm.contains("TvdbArtworkRepository.backdrop(getApplication(), id)")
        )
        assertTrue(
            "kids profiles drop foreign-language art and prefer textless art; language preference ranks first",
            artRules.contains("fun tvdbArtworkAllowed(") &&
                artRules.contains("tvdbArtLanguageRank(artwork.language, preferred) <= 2") &&
                artRules.contains("if (kidsProfile && it.includesText == true) 1 else 0") &&
                artRules.contains("compareBy<TvdbArtwork> { tvdbArtLanguageRank(it.language, preferred) }")
        )
    }

    // ── F5: updates refresh ───────────────────────────────────────────────

    @Test
    fun `F5 updates refresh is bounded, tracked-only, and invalidates only the changed series caches`() {
        assertTrue(
            "the client reads /updates?since=...&type=series&page=N",
            client.contains("\"\${TvdbConfig.API_BASE}/updates?since=\$sinceSeconds&type=series&page=\$page\"") &&
                client.contains("recordType") && client.contains("recordId")
        )
        assertTrue(
            "tracked shows are remembered by TVDB id",
            store.contains("fun putTvdbId(") && store.contains("fun trackedShows(") &&
                ordersRepo.contains("TvdbOrderStore.putTvdbId(context, key, id)")
        )
        assertTrue(
            "invalidation drops catalogue, seasonTypes and episode gap cache but keeps the chosen order",
            store.contains("fun invalidateShow(") &&
                store.contains(".remove(KEY_CATALOGUE_PREFIX + key)") &&
                store.contains(".remove(KEY_TYPES_PREFIX + key)") &&
                !store.substringAfter("fun invalidateShow(").substringBefore("\n    }\n")
                    .contains(".remove(KEY_ORDER_PREFIX")
        )
        assertTrue(
            "the round is bounded by a page cap and runs at most daily for a user key",
            updates.contains("UPDATES_MAX_PAGES = TvdbRefreshRules.UPDATES_MAX_PAGES") &&
                updates.contains("while (page < UPDATES_MAX_PAGES)") &&
                updates.contains("if (!tvdbUpdatesDue(last, now, creds.leg, fromAppStart)) return Summary()")
        )
        assertTrue(
            "only tracked shows whose TVDB id changed are invalidated",
            updates.contains("tracked.forEach { (showKey, tvdbId) ->") &&
                updates.contains("if (tvdbId in changedIds)") &&
                updates.contains("TvdbOrderStore.invalidateShow(app, showKey)") &&
                updates.contains("TvdbOrderStore.setLastUpdatesCheckMs(app, now)")
        )
        assertTrue(
            "the daily worker is scheduled, and only a verified user key may start it on app start",
            mainApp.contains("TvdbUpdatesWorker.schedule(applicationContext)") &&
                mainApp.contains("TvdbUpdatesWorker.enqueueOnStartIfUserKey(applicationContext)") &&
                updatesWorker.contains("refreshIfDue(") &&
                updatesWorker.contains("TvdbPrefetchRepository.prefetchEligible(context)") &&
                updatesWorker.contains("creds.leg != com.kennyb1201.kbstream.data.tvdb.TvdbKeyLeg.USER") &&
                updatesWorker.contains("OneTimeWorkRequestBuilder<TvdbUpdatesWorker>()")
        )
        assertFalse(
            "the built-in key's round is never enqueued by the app-start helper for non-user creds",
            updatesWorker.substringAfter("fun enqueueOnStartIfUserKey(context: Context) {")
                .substringBefore("        }")
                .contains("TvdbKeyLeg.BUILTIN")
        )
    }

    // ── F6: user-key prefetch ─────────────────────────────────────────────

    @Test
    fun `F6 prefetch runs only for a verified user key, is bounded, and yields to foreground calls`() {
        assertTrue(
            "eligibility requires a user leg and a WORKING verify status",
            prefetch.contains("prefetchAllowed(creds.isUser, status)") &&
                prefetch.contains("tvdbVerifyStatus(context, creds.fingerprint)") &&
                prefetch.contains("TvdbConfig.credentials(app).leg != TvdbKeyLeg.USER")
        )
        assertTrue(
            "the worker is enqueued only when prefetch is eligible",
            prefetchWorker.contains("if (!TvdbPrefetchRepository.prefetchEligible(context)) return") &&
                mainApp.contains("TvdbPrefetchWorker.enqueueForUserKey(applicationContext)")
        )
        assertTrue(
            "prefetch walks a bounded set of Continue Watching shows",
            prefetch.contains("WatchHistoryDatabase.getInstanceScoped(app)") &&
                prefetch.contains("getContinueWatchingParentsSnapshot()") &&
                prefetch.contains(".take(maxShows.coerceAtLeast(0))") &&
                prefetch.contains("MAX_SHOWS = TvdbRefreshRules.PREFETCH_MAX_SHOWS")
        )
        assertTrue(
            "prefetch uses the background path and the repository refuses a non-user leg",
            prefetch.contains("TvdbOrderRepository.prefetch(") &&
                prefetch.contains("background = true") &&
                ordersRepo.contains("suspend fun prefetch(") &&
                ordersRepo.contains("TvdbConfig.credentials(context).leg != TvdbKeyLeg.USER")
        )
        assertTrue(
            "background calls yield to any foreground TVDB call",
            gate.contains("fun busy(): Boolean") &&
                client.contains("if (background && TvdbForegroundGate.busy()) return@withContext Get.Yielded") &&
                client.contains("if (inBackgroundCall() && TvdbForegroundGate.busy()) return Get.Yielded") &&
                client.contains("if (background && TvdbForegroundGate.busy()) return@withLock LoginOutcome.Failed(0)") &&
                prefetch.contains("if (TvdbForegroundGate.busy()) break") &&
                updates.contains("if (TvdbForegroundGate.busy()) break")
        )
        assertTrue(
            "the 429 park is still the client's single shared rule",
            client.contains("isParked()") &&
                client.contains("parkedByOwner[ownerKey(context)] =") &&
                client.contains("System.currentTimeMillis() + parkMs")
        )
    }

    // ── Shared invariants ────────────────────────────────────────────────

    @Test
    fun `batch 2 attributes TVDB where its metadata shows and never logs a key or PIN`() {
        assertTrue(
            "Detail shows the TVDB attribution when gap-fill or artwork is present without a picker",
            episodeOrderSection.contains("internal fun TvdbAttributionLine(") &&
                detailScreen.contains("else if (tvdbAttribution)") &&
                phoneScreen.contains("else if (tvdbAttribution)") &&
                detailVm.contains("_tvdbAttribution.value = true")
        )
        listOf(
            "TvdbUpdatesRepository.kt" to updates,
            "TvdbPrefetchRepository.kt" to prefetch,
            "TvdbArtworkRepository.kt" to artRepo,
            "TvdbIdResolver.kt" to idResolver,
            "TvdbEpisodeGapRepository.kt" to gapRepo
        ).forEach { (name, text) ->
            text.lines().filter { it.contains("Log.") || it.contains("TvdbTrace.note(") }
                .forEach { line ->
                    assertFalse("$name logs a key value: $line", line.contains("apiKey"))
                    assertFalse("$name logs a PIN value: $line", line.contains("pin"))
                }
        }
    }
}
