package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rail and season caches: what evicts, in which order, and what a miss
 * re-fetches (spec 2026-11-15).
 *
 * The field paste shows all three TMDB caches at their caps
 * (`detail=150/150 rail=150/150 season=200/200`), and "full" on its own decides
 * nothing: a full cache that is never re-read costs nothing, while one that
 * churns is a re-fetch factory. So what is pinned here is the evidence the next
 * paste will carry (per-cache hit/disk/network counts and the eviction counts),
 * the ORDER those entries are dropped in, and the fact that the caps did not
 * move - both of them, because `MAX_DETAIL_ENTRIES` sizes detail AND rail.
 *
 * Read from the source: [TmdbRepository] needs Android, a Room database and the
 * network, so the cashier's rules are pinned where they are written.
 */
class RailSeasonCacheContractTest {

    private val repository by lazy { read("data/tmdb/TmdbRepository.kt") }
    private val eviction by lazy { read("data/memory/CacheEviction.kt") }

    /** The season-episode lookup, where its memory hit is decided. */
    private val seasonLookup: String by lazy {
        repository.substringAfter("pruneMemoryCaches()\n        val cached = seasonEpisodesCache[key]")
            .substringBefore("val seasonDetail = api.getSeasonDetail")
    }

    @Test
    fun `concurrent season reads share one load instead of fetching twice`() {
        assertTrue(
            "the season path needs its own single-flight gate like detail and rail",
            repository.contains("private val seasonLoadLocks =") &&
                repository.contains("seasonLoadLocks.getOrPut(coalesceKey) { Mutex() }")
        )
        assertTrue(
            "the first caller loads and a concurrent caller waits for its answer",
            repository.contains("return lock.withLock {") &&
                // The load names its leg since spec 2026-12-08 (F3), so the
                // `seasonLegs=` diagnostic can attribute the volume.
                repository.contains("loadSeasonEpisodes(tvId, season, imdbId, leg)")
        )
    }

    // F1: the rate

    @Test
    fun `each in-scope cache reports where its answers came from`() {
        assertTrue(
            "a rail card's answer says whether it was a memory read or a fetch - " +
                "the rate is what decides the cap, and the size cannot",
            repository.contains("railMemoryHits") &&
                repository.contains("railDiskHits")
        )
        assertTrue(
            "the season lists are counted the same way, network included",
            repository.contains("seasonMemoryHits") &&
                repository.contains("seasonDiskHits") &&
                repository.contains("seasonFetches")
        )
        assertTrue(
            "and both counts reach the paste beside the sizes, which is where a " +
                "diagnostics reader already looks",
            repository.contains("railSrc=mem:\${railMemoryHits.get()}") &&
                repository.contains("disk:\${railDiskHits.get()}") &&
                repository.contains("seasonSrc=mem:\${seasonMemoryHits.get()}") &&
                repository.contains("net:\${seasonFetches.get()}") &&
                repository.contains(" rail:\${railEvictions.get()}") &&
                repository.contains("season:\${seasonEvictions.get()}")
        )
    }

    @Test
    fun `the eviction rate is counted, not just the size`() {
        assertTrue(
            "evictOldest reports how many it dropped, so a cache at its cap can " +
                "say whether it churned",
            eviction.contains("): Int {") && eviction.contains("return over")
        )
        assertTrue(
            "the two caches this spec owns add that up",
            repository.contains("railEvictions.addAndGet(") &&
                repository.contains("seasonEvictions.addAndGet(")
        )
    }

    // F1: the ordering

    @Test
    fun `a season hit re-stamps its entry, so eviction is by use and not by age`() {
        assertTrue(
            "evictOldest drops the LOWEST stamp, so a cache that never re-stamps " +
                "on a read evicts the show the viewer opens every evening while a " +
                "show fetched once last week stays",
            seasonLookup.contains("seasonEpisodesCache[key] = now to cached.second")
        )
        assertTrue(
            "the rail projection and the full detail entry already do this (the " +
                "detail spec's F3, landed in 2664934c)",
            repository.contains("CachedDetail(now, cached.second, cached.completeness)") &&
                repository.contains("railCached.second,\n                        railCached.completeness")
        )
        assertTrue(
            "and the re-stamp stays out of the cached-failure branch: a list that " +
                "is not an answer is skipped and re-fetched, not kept young",
            !seasonLookup.contains("seasonEpisodesCache[key] = now to cached.second\n                }\n                return") ||
                seasonLookup.indexOf("seasonEpisodesAreAnAnswer(named)") <
                seasonLookup.indexOf("seasonEpisodesCache[key] = now to cached.second")
        )
    }

    // F2: the caps, in one place

    @Test
    fun `detail keeps its cap, and the season cap is the measured one`() {
        assertTrue(
            "detail and rail still stop at 150: they hold whole enriched " +
                "responses (65-280 KB each), so the season multiplier must not " +
                "reach them",
            repository.contains("private val MAX_DETAIL_ENTRIES = 150")
        )
        assertTrue(
            "season payloads are sized to the library on a MEASURED paste, which " +
                "is the condition each raise has waited for. 200 thrashed " +
                "(evicted=season:4962, seasonSrc net:2434 in thirteen minutes, " +
                "2026-12-03 16:39); 800 then saturated mid-walk - the 2026-12-04 " +
                "09:31 report reads season=776/800 with evicted=season:606 and " +
                "seasonSrc mem:16058 disk:208 net:4455, one lookup in five " +
                "going to the network for a season it had just evicted, while " +
                "detail.episodes waited 13184ms. The library that paste walks is " +
                "3182 shows, one current season each, so the cap is 3000 rather " +
                "than another round number",
            repository.contains("private val MAX_SEASON_ENTRIES = 3000")
        )
        assertTrue(
            "the effective detail cap sizes detail AND rail - a change to it moves " +
                "both, which is why the decision lives in one spec",
            repository.contains("pruneCache(detailCache, detailCap, now) { it.first }") &&
                repository.contains(
                    "pruneCache(railDetailCache, detailCap, now) { it.first }"
                )
        )
        assertTrue(
            "and pruning leaves headroom under the cap, so a full cache does not " +
                "sort itself on every lookup",
            repository.contains("if (cache.size <= cap) return 0") &&
                repository.contains("val target = cap - cap / 8") &&
                repository.contains(".sortedBy { stamp(it.value) }")
        )
        assertTrue(
            "and there is still exactly one eviction function, shared",
            eviction.contains("internal fun <V> evictOldest(") &&
                !read("data/omdb/OmdbRepository.kt").contains("private fun evictOldest")
        )
    }

    // F3: what a miss costs

    @Test
    fun `a season miss is one fetch, and a cached failure is never an answer`() {
        assertEquals(
            "the season path fetches once per miss: one getSeasonDetail, and it is " +
                "counted",
            repository.split("seasonFetches.incrementAndGet()").size,
            2
        )
        assertTrue(
            "an empty or failed list is not stored as an answer, so a transient " +
                "failure cannot be cached into the cap",
            repository.contains("if (seasonEpisodesAreAnAnswer(episodes))") &&
                repository.contains("seasonEpisodesAreAnAnswer(named)")
        )
        assertFalse(
            "the rail projection is filled by the SAME enriched fetch as detail, so " +
                "this spec does not add a second request for rail art",
            repository.contains("railFetches")
        )
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
