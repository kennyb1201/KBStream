package com.kennyb1201.kbstream.data.tvdb

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TVDB merged-search rules and wiring (spec 2026-12-16, F1). */
class TvdbSearchTest {

    private var now = 1_000_000L

    private fun cache(
        maxEntries: Int = TVDB_SEARCH_CACHE_MAX,
        ttlMillis: Long = TVDB_SEARCH_CACHE_TTL_MS
    ) = TvdbSearchCache(maxEntries, ttlMillis) { now }

    private fun hit(id: Int) = TvdbSearchHit(
        tvdbId = id,
        type = "series",
        name = "Show $id"
    )

    @Test
    fun `query normalization trims lowercases and collapses spaces`() {
        assertEquals("the office", normalizedTvdbSearchQuery("  The   OFFICE "))
        assertEquals("a b c", normalizedTvdbSearchQuery("a\t b   c"))
    }

    @Test
    fun `cache answers repeats inside six hours and expires at the boundary`() {
        val cache = cache()
        cache.put("Alias Show", listOf(hit(1)))
        assertEquals(listOf(hit(1)), cache.get("  alias   show "))

        now += TVDB_SEARCH_CACHE_TTL_MS - 1
        assertEquals(listOf(hit(1)), cache.get("alias show"))

        now += 1
        assertNull("at the TTL the answer is stale", cache.get("alias show"))
        assertEquals(0, cache.size)
    }

    @Test
    fun `negative answers are cached as real answers`() {
        val cache = cache()
        cache.put("nope", emptyList())
        assertEquals(emptyList<TvdbSearchHit>(), cache.get("nope"))
        assertEquals(1, cache.size)
    }

    @Test
    fun `cache is an LRU capped at fifty entries and clears on credential change`() {
        val cache = cache(maxEntries = 3)
        cache.put("one", listOf(hit(1)))
        cache.put("two", listOf(hit(2)))
        cache.put("three", listOf(hit(3)))
        cache.get("one")
        cache.put("four", listOf(hit(4)))

        assertEquals(3, cache.size)
        assertEquals("least recently used was evicted", null, cache.get("two"))
        assertEquals(listOf(hit(1)), cache.get("one"))

        cache.clear()
        assertEquals(0, cache.size)
        assertEquals(50, TVDB_SEARCH_CACHE_MAX)
        assertEquals(6L * 60L * 60L * 1000L, TVDB_SEARCH_CACHE_TTL_MS)
    }

    @Test
    fun `parser keeps title rows and reads remote id variants and fallbacks`() {
        val series = TvdbApiClient.parseSearchHit(
            JSONObject(
                """{"tvdb_id":426391,"type":"series","name":"Firefly","aliases":["Serenity"," "],
                "first_air_time":"2002-09-20","poster":"https://art/p.jpg",
                "remote_ids":[{"id":"tt0303461","sourceName":"IMDB"},
                {"id":"78874","sourceName":"TheMovieDB.com"}]}"""
            )
        )!!
        assertEquals(426391, series.tvdbId)
        assertEquals("series", series.type)
        assertEquals("Firefly", series.name)
        assertEquals(listOf("Serenity"), series.aliases)
        assertEquals(2002, series.year)
        assertEquals("https://art/p.jpg", series.posterUrl)
        assertEquals("tt0303461", series.imdbId)
        assertEquals(78874, series.tmdbId)

        val movie = TvdbApiClient.parseSearchHit(
            JSONObject(
                """{"tvdb_id":"12","type":"movie","name":"Film","year":"1999",
                "image_url":"https://art/i.jpg",
                "remote_ids":[{"id":"999","sourceName":"TMDB"},{"id":"x","sourceName":"Other"}]}"""
            )
        )!!
        assertEquals("movie", movie.type)
        assertEquals(1999, movie.year)
        assertEquals("https://art/i.jpg", movie.posterUrl)
        assertNull(movie.imdbId)
        assertEquals(999, movie.tmdbId)
    }

    @Test
    fun `parser drops person company and malformed rows`() {
        assertNull(TvdbApiClient.parseSearchHit(JSONObject("""{"tvdb_id":1,"type":"person","name":"A"}""")))
        assertNull(TvdbApiClient.parseSearchHit(JSONObject("""{"tvdb_id":1,"type":"company","name":"A"}""")))
        assertNull(TvdbApiClient.parseSearchHit(JSONObject("""{"tvdb_id":0,"type":"series","name":"A"}""")))
        assertNull(TvdbApiClient.parseSearchHit(JSONObject("""{"tvdb_id":1,"type":"series","name":" "}""")))
        assertNull(TvdbApiClient.parseSearchHit(null))
    }

    @Test
    fun `the client uses one authorized per-title search and clears the cache on forgetSession`() {
        val client = source("com/kennyb1201/kbstream/data/tvdb/TvdbApiClient.kt")
        assertTrue(client.contains("suspend fun searchTitles("))
        assertTrue(client.contains("${'$'}{TvdbConfig.API_BASE}/search?query="))
        assertTrue(client.contains("&limit=20"))
        assertTrue(client.contains("authorizedGet(context, url, allowPark = true)"))
        assertTrue(client.contains("TvdbSearchRead.Ok(hits).also { it.cached = true }"))
        assertTrue(client.contains("parseSearchHit"))
        assertTrue(client.contains("remote_ids"))
        assertTrue(client.contains("source.equals(\"imdb\", ignoreCase = true)"))
        assertTrue(client.contains("\"moviedb\" in source.lowercase"))
        val forget = client.substringAfter("fun forgetSession(context: Context)")
            .substringBefore("// ── Reads")
        assertTrue("credential change clears the search cache", forget.contains("searchCache.clear()"))
        val reset = client.substringAfter("internal fun resetForTest()")
            .substringBefore("fun forgetSession")
        assertTrue(reset.contains("searchCache.clear()"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source missing: $relative")
    }
}
