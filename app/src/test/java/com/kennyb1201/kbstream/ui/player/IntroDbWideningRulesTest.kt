package com.kennyb1201.kbstream.ui.player

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure rules for the IntroDB widening spec (2026-12-16, F1-F4). */
class IntroDbWideningRulesTest {

    private fun url(identity: IntroDbIdentity): String =
        introDbMediaUrl(identity) ?: error("expected a queryable identity")

    @Test
    fun `mapping spellings map only known TVDB order types`() {
        assertEquals("dvd", resolveIntroDbMapping("dvd").apiValue)
        assertEquals("alternate", resolveIntroDbMapping("alternate").apiValue)
        assertEquals("absolute", resolveIntroDbMapping("absolute").apiValue)
        assertEquals("regional", resolveIntroDbMapping("regional").apiValue)
        assertEquals("official", resolveIntroDbMapping("official").apiValue)
        assertEquals("dvd", resolveIntroDbMapping("Jellyfin-DVD").apiValue)
        assertTrue(resolveIntroDbMapping("weird-order").unmappedType)
        assertNull(resolveIntroDbMapping("weird-order").apiValue)
        assertFalse(resolveIntroDbMapping(null).unmappedType)
    }

    @Test
    fun `TheIntroDB prefers tvdb_id, then IMDb, then TMDB`() {
        val base = IntroDbIdentity(parentId = "tt0903747", tmdbSeason = 1, tmdbEpisode = 1)
        assertTrue(url(base.copy(tvdbId = 81189)).contains("tvdb_id=81189"))
        assertFalse(url(base.copy(tvdbId = 81189)).contains("imdb_id="))
        assertTrue(url(base).contains("imdb_id=tt0903747"))
        assertTrue(url(IntroDbIdentity(parentId = "1396", tmdbSeason = 1, tmdbEpisode = 1))
            .contains("tmdb_id=1396"))
        assertTrue(url(IntroDbIdentity(parentId = "tmdb:1396", tmdbSeason = 1, tmdbEpisode = 1))
            .contains("tmdb_id=1396"))
    }

    @Test
    fun `duration_ms is sent only when known and positive`() {
        val identity = IntroDbIdentity(
            parentId = "tt0903747", tmdbSeason = 1, tmdbEpisode = 1, durationMs = 2_730_000L
        )
        assertTrue(url(identity).contains("duration_ms=2730000"))
        assertFalse(url(identity.copy(durationMs = 0L)).contains("duration_ms="))
        assertFalse(url(identity.copy(durationMs = null)).contains("duration_ms="))
    }

    @Test
    fun `mapping is sent only for a known non-official order with order numbers`() {
        val dvd = IntroDbIdentity(
            parentId = "tt0903747", tmdbSeason = 1, tmdbEpisode = 2,
            orderType = "dvd", orderSeason = 1, orderEpisode = 3
        )
        val dvdUrl = url(dvd)
        assertTrue(dvdUrl.contains("season=1&episode=3&mapping=dvd"))
        assertFalse(dvdUrl.contains("season=1&episode=2"))
        assertEquals("dvd", introDbMappingDiagnostic(dvd))

        val noOrderRow = dvd.copy(orderSeason = null, orderEpisode = null)
        val fallback = url(noOrderRow)
        assertFalse(fallback.contains("mapping="))
        assertTrue(fallback.contains("season=1&episode=2"))
        assertEquals("none", introDbMappingDiagnostic(noOrderRow))

        val unknown = dvd.copy(orderType = "mystery")
        val unknownUrl = url(unknown)
        assertFalse(unknownUrl.contains("mapping="))
        assertTrue(unknownUrl.contains("season=1&episode=2"))
        assertEquals("unmapped-type", introDbMappingDiagnostic(unknown))

        val official = dvd.copy(orderType = "official")
        assertFalse(url(official).contains("mapping="))
        assertTrue(url(official).contains("season=1&episode=2"))
        assertEquals("none", introDbMappingDiagnostic(official))
    }

    @Test
    fun `400 retry query strips mapping and returns to TMDB numbers`() {
        val dvd = IntroDbIdentity(
            parentId = "tt0903747", tmdbSeason = 1, tmdbEpisode = 2,
            orderType = "dvd", orderSeason = 1, orderEpisode = 3, durationMs = 1_000L
        )
        val retry = introDbMediaQuery(dvd, ignoreMapping = true)
        assertTrue(retry != null && !retry.contains("mapping="))
        assertTrue(retry!!.contains("season=1&episode=2"))
        assertTrue(retry.contains("duration_ms=1000"))
    }

    @Test
    fun `IntroDB app uses aired numbers, never alternate order numbers`() {
        val identity = IntroDbIdentity(
            parentId = "tt0903747", tmdbSeason = 1, tmdbEpisode = 2,
            orderType = "dvd", orderSeason = 1, orderEpisode = 3,
            airedSeason = 1, airedEpisode = 2
        )
        val appUrl = introDbAppSegmentsUrl(identity)!!
        assertTrue(appUrl.contains("imdb_id=tt0903747&season=1&episode=2"))

        val airedDifferent = identity.copy(airedSeason = 2, airedEpisode = 5)
        assertTrue(introDbAppSegmentsUrl(airedDifferent)!!.contains("season=2&episode=5"))

        val alternateOnly = identity.copy(airedSeason = null, airedEpisode = null)
        val fallback = introDbAppSegmentsUrl(alternateOnly)!!
        assertTrue(fallback.contains("season=1&episode=2"))
        assertFalse(fallback.contains("episode=3"))

        val movie = IntroDbIdentity(parentId = "tt0111161")
        assertTrue(introDbAppSegmentsUrl(movie)!!.contains("is_movie=true"))
        assertNull(introDbAppSegmentsUrl(IntroDbIdentity(parentId = "tmdb:1396", tmdbSeason = 1, tmdbEpisode = 1)))
    }

    @Test
    fun `cache key rounds duration to 60s and separates orders, cuts and client presence`() {
        val a = IntroDbIdentity("tt0903747", 1, 1, durationMs = 1_420_000L)
        val padded = a.copy(durationMs = 1_441_000L)
        val otherCut = a.copy(durationMs = 1_300_000L)
        assertEquals(
            introDbCacheKey(a, animeSkipClientPresent = false),
            introDbCacheKey(padded, animeSkipClientPresent = false)
        )
        assertNotEquals(
            introDbCacheKey(a, animeSkipClientPresent = false),
            introDbCacheKey(otherCut, animeSkipClientPresent = false)
        )
        assertNotEquals(
            introDbCacheKey(a, animeSkipClientPresent = false),
            introDbCacheKey(a.copy(orderType = "dvd"), animeSkipClientPresent = false)
        )
        assertNotEquals(
            introDbCacheKey(a, animeSkipClientPresent = false),
            introDbCacheKey(a, animeSkipClientPresent = true)
        )
        val movie = IntroDbIdentity("tt0111161", durationMs = 7_000_000L)
        assertFalse(introDbCacheKey(movie, false).contains("|1|"))
    }

    @Test
    fun `cache TTL is 7 days for stamps and 24 hours for empty answers`() {
        assertEquals(7L * 24L * 60L * 60L * 1000L, introDbCacheTtlMs(true))
        assertEquals(24L * 60L * 60L * 1000L, introDbCacheTtlMs(false))
        val positive = IntroDbCacheEntry(
            createdAtMs = 1_000L,
            ttlMs = introDbCacheTtlMs(true),
            stamps = listOf(IntroDbStamp(0L, 30_000L, IntroDbMarkerType.Intro))
        )
        assertFalse(positive.isExpired(1_000L + 6L * 24L * 60L * 60L * 1000L))
        assertTrue(positive.isExpired(1_000L + 7L * 24L * 60L * 60L * 1000L))
        val negative = IntroDbCacheEntry(1_000L, introDbCacheTtlMs(false), emptyList())
        assertFalse(negative.isExpired(1_000L + 23L * 60L * 60L * 1000L))
        assertTrue(negative.isExpired(1_000L + 24L * 60L * 60L * 1000L))
    }

    @Test
    fun `candidate collapse prefers confidence then submissions then earliest`() {
        val low = IntroDbCandidate(IntroDbStamp(20_000L, 30_000L, IntroDbMarkerType.Intro, 0.2))
        val high = IntroDbCandidate(IntroDbStamp(90_000L, 100_000L, IntroDbMarkerType.Intro, 0.9))
        assertEquals(90_000L, chooseIntroDbCandidate(listOf(low, high))!!.startMs)

        val few = IntroDbCandidate(IntroDbStamp(20_000L, 30_000L, IntroDbMarkerType.Intro, 0.8), 2)
        val many = IntroDbCandidate(IntroDbStamp(90_000L, 100_000L, IntroDbMarkerType.Intro, 0.8), 9)
        assertEquals(90_000L, chooseIntroDbCandidate(listOf(few, many))!!.startMs)

        val early = IntroDbCandidate(IntroDbStamp(20_000L, 30_000L, IntroDbMarkerType.Intro, null), 2)
        val late = IntroDbCandidate(IntroDbStamp(90_000L, 100_000L, IntroDbMarkerType.Intro, null), 2)
        assertEquals(20_000L, chooseIntroDbCandidate(listOf(late, early))!!.startMs)

        val belowFloorOnly = IntroDbCandidate(
            IntroDbStamp(20_000L, 30_000L, IntroDbMarkerType.Intro, 0.1)
        )
        assertEquals(20_000L, chooseIntroDbCandidate(listOf(belowFloorOnly))!!.startMs)
    }

    @Test
    fun `v4 arrays collapse to one row per kind and keep confidence`() {
        val body = JSONObject(
            """
            {"intro":[
              {"start_ms":10000,"end_ms":20000,"confidence":0.4,"submission_count":50},
              {"start_ms":15000,"end_ms":25000,"confidence":0.9,"submission_count":2}
            ],
             "credits":[{"start_ms":800000,"end_ms":null,"confidence":0.7}]}
            """.trimIndent()
        )
        val stamps = readIntroDbMedia(body)
        assertEquals(2, stamps.size)
        val intro = stamps.first { it.type == IntroDbMarkerType.Intro }
        assertEquals(15_000L, intro.startMs)
        assertEquals(0.9, intro.confidence!!, 0.0001)
    }

    @Test
    fun `AniSkip mixed rows are parsed, collapsed per kind and keep their skipId`() {
        val body = JSONObject(
            """
            {"results":[
              {"skipType":"mixed-op","skipId":"mixed-id","interval":{"startTime":5.0,"endTime":15.0}},
              {"skipType":"op","skipId":"plain-id","interval":{"startTime":30.0,"endTime":90.0}},
              {"skipType":"ed","skipId":"ed-id","interval":{"startTime":1200.0,"endTime":1260.0}}
            ]}
            """.trimIndent()
        )
        val stamps = readAniSkipResults(body)
        assertEquals(2, stamps.size)
        val intro = stamps.first { it.type == IntroDbMarkerType.Intro }
        assertEquals(30_000L, intro.startMs)
        assertEquals("plain-id", intro.skipId)
        val credits = stamps.first { it.type == IntroDbMarkerType.Credits }
        assertEquals("ed-id", credits.skipId)
    }

    @Test
    fun `suppression keys round-trip and filter only the matching kind and source`() {
        val a = IntroDbSuppression("tt0903747", 1, 2, IntroDbMarkerType.Intro, IntroDbSource.AniSkip)
        val b = IntroDbSuppression("tt0903747", 1, 2, IntroDbMarkerType.Credits, IntroDbSource.TheIntroDb)
        val raw = encodeIntroDbSuppressions(listOf(a, b))
        val decoded = decodeIntroDbSuppressions(raw)
        assertEquals(setOf(a, b), decoded)

        val stamps = listOf(
            IntroDbStamp(0L, 30_000L, IntroDbMarkerType.Intro, source = IntroDbSource.AniSkip),
            IntroDbStamp(0L, 30_000L, IntroDbMarkerType.Intro, source = IntroDbSource.TheIntroDb),
            IntroDbStamp(60_000L, 90_000L, IntroDbMarkerType.Credits, source = IntroDbSource.TheIntroDb)
        )
        val filtered = filterSuppressedIntroDbStamps(stamps, decoded, "tt0903747", 1, 2)
        assertEquals(1, filtered.size)
        assertEquals(IntroDbSource.TheIntroDb, filtered.single().source)
        assertEquals(IntroDbMarkerType.Intro, filtered.single().type)

        val otherEpisode = filterSuppressedIntroDbStamps(stamps, decoded, "tt0903747", 1, 3)
        assertEquals(stamps, otherEpisode)
        val movie = IntroDbSuppression("tt0111161", null, null, IntroDbMarkerType.Credits, IntroDbSource.TheIntroDb)
        assertEquals(setOf(movie), decodeIntroDbSuppressions(encodeIntroDbSuppressions(listOf(movie))))
    }

    @Test
    fun `AniSkip vote request has the exact URL, body and header UUID`() {
        val request = aniSkipVoteRequest("abc-123", "install-uuid")
        assertEquals("https://api.aniskip.com/v2/skip-times/vote/abc-123", request.url.toString())
        assertEquals("POST", request.method)
        assertEquals("{\"voteType\":\"downvote\"}", aniSkipDownvoteBody())
        assertEquals("install-uuid", request.header("X-Install-ID"))
        assertFalse(request.url.toString().contains("install-uuid"))
    }

    private fun resultOf(asked: Int, answered: Int, stamps: List<IntroDbStamp>) =
        IntroDbChainResult(
            stamps = stamps,
            legsAnswered = answered,
            legsAsked = asked,
            mappingDiagnostic = "none",
            allLegsFailed = asked > 0 && answered == 0
        )

    @Test
    fun `B1 leg outcome matrix drives cache writes`() {
        assertTrue(classifyIntroDbHttp(200, true).answered)
        assertTrue("404 is an answered-empty", classifyIntroDbHttp(404, false).answered)
        assertFalse("429 is unanswered", classifyIntroDbHttp(429, false).answered)
        assertFalse("5xx is unanswered", classifyIntroDbHttp(503, false).answered)
        assertFalse("timeout is unanswered", classifyIntroDbHttp(null, false).answered)

        val identity = IntroDbIdentity("tt0903747", 1, 1, durationMs = 1_400_000L)
        val one = listOf(IntroDbStamp(0L, 30_000L, IntroDbMarkerType.Intro, confidence = 0.9))
        assertTrue(introDbCacheWritable(identity, resultOf(2, 2, one).fullAnswer, true))
        assertTrue(
            "full-answer empty negative-caches",
            introDbCacheWritable(identity, resultOf(2, 2, emptyList()).fullAnswer, false)
        )
        assertFalse(
            "partial result is never cached",
            introDbCacheWritable(identity, resultOf(2, 1, one).fullAnswer, true)
        )
        assertFalse(
            "partial empty is never cached",
            introDbCacheWritable(identity, resultOf(2, 1, emptyList()).fullAnswer, false)
        )
        val durationBlind = identity.copy(durationMs = null)
        assertFalse(
            "duration-blind positive never caches under none",
            introDbCacheWritable(durationBlind, resultOf(2, 2, one).fullAnswer, true)
        )
        assertTrue(
            "duration-blind full empty may negative-cache",
            introDbCacheWritable(durationBlind, resultOf(2, 2, emptyList()).fullAnswer, false)
        )
    }

    @Test
    fun `B5 canonical identity separates language profile and id shape`() {
        val tt = IntroDbIdentity("tt0903747", 1, 1, durationMs = 1_400_000L)
        assertEquals(
            introDbCacheKey(tt, false),
            introDbCacheKey(tt.copy(parentId = "TT0903747"), false)
        )
        val tmdb = IntroDbIdentity("1396", 1, 1, durationMs = 1_400_000L)
        assertEquals(
            introDbCacheKey(tmdb, false),
            introDbCacheKey(tmdb.copy(parentId = "tmdb:1396"), false)
        )
        assertNotEquals(
            introDbCacheKey(tt, false),
            introDbCacheKey(tt.copy(language = "ja"), false)
        )
        assertNotEquals(
            introDbCacheKey(tt, false),
            introDbCacheKey(tt.copy(profileKey = "kid:kids"), false)
        )
        assertEquals("tvdb:81189", introDbCanonicalTitleId("tt0903747", 81189))
        assertEquals("tt0903747", introDbCanonicalTitleId("TT0903747", null))
        val tvdbShapeA = IntroDbIdentity(
            "tt0903747", 1, 1, tvdbId = 81189, durationMs = 1_400_000L
        )
        val tvdbShapeB = tvdbShapeA.copy(parentId = "tvdb:81189")
        assertEquals(
            "tvdb id canonicalises tt and tvdb parent shapes to one key",
            introDbCacheKey(tvdbShapeA, false),
            introDbCacheKey(tvdbShapeB, false)
        )
    }

    @Test
    fun `B5 suppression matches across canonical id shapes`() {
        val suppression = IntroDbSuppression(
            "tmdb:1396", 1, 2, IntroDbMarkerType.Intro, IntroDbSource.TheIntroDb
        )
        val stamps = listOf(
            IntroDbStamp(0L, 30_000L, IntroDbMarkerType.Intro, 0.9, IntroDbSource.TheIntroDb)
        )
        assertTrue(filterSuppressedIntroDbStamps(stamps, setOf(suppression), "1396", 1, 2).isEmpty())
        val encoded = encodeIntroDbSuppressions(listOf(suppression))
        assertEquals(setOf(suppression), decodeIntroDbSuppressions(encoded))
    }

    @Test
    fun `B6 ambiguous air-date join returns null and partial episode never queries`() {
        assertEquals(1, uniqueAirDateIndex(listOf("2024-01-01", "2024-01-02"), "2024-01-02"))
        assertNull(uniqueAirDateIndex(listOf("2024-01-01", "2024-01-01"), "2024-01-01"))
        assertNull(uniqueAirDateIndex(emptyList(), "2024-01-01"))
        val partial = IntroDbIdentity("tt0903747", tmdbSeason = 1, tmdbEpisode = null)
        assertTrue(partial.hasPartialEpisode)
        assertNull(introDbAppSegmentsUrl(partial))
        assertNull(introDbMediaUrl(partial))
    }

    @Test
    fun `diagnostics line is counts and reason words only`() {
        val line = formatIntroDbLookupDiagnostic(
            cache = "miss",
            legsAnswered = 2,
            legsAsked = 3,
            stamps = listOf(
                IntroDbStamp(0L, 30_000L, IntroDbMarkerType.Intro, source = IntroDbSource.TheIntroDb),
                IntroDbStamp(800_000L, null, IntroDbMarkerType.Credits, source = IntroDbSource.SkipDb)
            ),
            mapping = "dvd",
            ms = 412L,
            legOutcomes = listOf(
                IntroDbLegRecord("introdb.app", IntroDbLegWord.NOT_FOUND),
                IntroDbLegRecord("theintrodb", IntroDbLegWord.ANSWERED),
                IntroDbLegRecord("skipdb", IntroDbLegWord.TIMEOUT)
            )
        )
        assertEquals(
            "intro.lookup cache=miss write=partial-never-cached legs=2/3 " +
                "kinds=intro,credits sources=theintrodb,skipdb mapping=dvd ms=412 " +
                "introdb.app=404 theintrodb=answered skipdb=timeout",
            line
        )
        assertFalse(line.contains("tt"))
        assertTrue(line.contains("write=partial-never-cached"))
    }
}
