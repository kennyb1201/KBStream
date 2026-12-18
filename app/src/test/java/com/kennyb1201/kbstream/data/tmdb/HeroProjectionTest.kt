package com.kennyb1201.kbstream.data.tmdb

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hero row-lag fix Batch A: cache-first projection order and parked safety. */
class HeroProjectionTest {

    private fun completeDetail(
        id: Int = 1396,
        name: String? = "Breaking Bad",
        firstAirDate: String? = "2008-01-20",
        status: String? = "Ended",
        runtime: Int? = 49,
        overview: String? = "A chemistry teacher.",
        backdrop: String? = "/backdrop.jpg",
        withLogo: Boolean = true
    ) = TmdbDetail(
        id = id,
        name = name,
        title = null,
        posterPath = "/poster.jpg",
        backdropPath = backdrop,
        overview = overview,
        voteAverage = 8.9,
        runtime = runtime,
        firstAirDate = firstAirDate,
        genres = listOf(TmdbGenre(id = 18, name = "Drama")),
        status = status,
        credits = TmdbCredits(),
        videos = TmdbVideos(),
        recommendations = TmdbRecommendations(),
        reviews = TmdbReviews(),
        keywords = TmdbKeywords(),
        images = TmdbImagesResponse(
            logos = if (withLogo) {
                listOf(TmdbImageAsset(filePath = "/logo.png", iso6391 = "en"))
            } else {
                emptyList()
            }
        )
    )

    private suspend fun resolve(
        full: TmdbDetail? = null,
        slim: TmdbDetail? = null,
        projection: TmdbDetail? = null,
        diskDetail: TmdbDetail? = null,
        diskProjection: TmdbDetail? = null,
        fullInFlight: TmdbDetail? = null,
        slimInFlight: TmdbDetail? = null,
        parked: Boolean = false,
        network: TmdbDetail? = completeDetail(id = 99),
        events: MutableList<String> = mutableListOf()
    ): HeroProjectionAnswer = resolveHeroProjection(
        fullMemory = { events += "full"; full },
        slimSeed = { events += "slim"; slim },
        projectionMemory = { events += "projection"; projection },
        diskDetail = { events += "diskDetail"; diskDetail },
        diskProjection = { events += "diskProjection"; diskProjection },
        joinFullInFlight = { events += "joinFull"; fullInFlight },
        joinSlimInFlight = { events += "joinSlim"; slimInFlight },
        parked = parked,
        network = { events += "network"; network }
    )

    @Test
    fun `full memory cache wins and stops before other layers`() = runBlocking {
        val events = mutableListOf<String>()
        val answer = resolve(full = completeDetail(id = 1), events = events)
        assertEquals("full", answer.source)
        assertEquals(1, answer.detail?.id)
        assertEquals(listOf("full"), events)
    }

    @Test
    fun `layers run in order and stop at the first hit`() = runBlocking {
        val events = mutableListOf<String>()
        val answer = resolve(
            diskProjection = completeDetail(id = 7),
            events = events
        )
        assertEquals("projection", answer.source)
        assertEquals(7, answer.detail?.id)
        assertEquals(
            listOf("full", "slim", "projection", "diskDetail", "diskProjection"),
            events
        )
    }

    @Test
    fun `a slim seed missing a hero field falls through`() = runBlocking {
        val events = mutableListOf<String>()
        val incomplete = completeDetail(id = 2, overview = null)
        val answer = resolve(
            slim = incomplete,
            projection = completeDetail(id = 3),
            events = events
        )
        assertEquals("projection", answer.source)
        assertEquals(3, answer.detail?.id)
        assertEquals(listOf("full", "slim", "projection"), events)
    }

    @Test
    fun `a complete slim seed answers without a network call`() = runBlocking {
        val events = mutableListOf<String>()
        val answer = resolve(slim = completeDetail(id = 4), events = events)
        assertEquals("slim", answer.source)
        assertEquals(4, answer.detail?.id)
        assertFalse(events.contains("network"))
    }

    @Test
    fun `every painted hero field is required for slim completeness`() {
        assertTrue(completeDetail().hasCompleteHeroFields())
        assertFalse(completeDetail(name = null).hasCompleteHeroFields())
        assertFalse(completeDetail(firstAirDate = null).hasCompleteHeroFields())
        assertFalse(completeDetail(status = null).hasCompleteHeroFields())
        assertFalse(completeDetail(runtime = null).hasCompleteHeroFields())
        assertFalse(completeDetail(overview = null).hasCompleteHeroFields())
        assertFalse(completeDetail(backdrop = null).hasCompleteHeroFields())
        assertFalse(completeDetail(withLogo = false).hasCompleteHeroFields())
    }

    @Test
    fun `parked reads never join in-flight work or call the network`() = runBlocking {
        val events = mutableListOf<String>()
        val answer = resolve(parked = true, events = events)
        assertNull(answer.detail)
        assertEquals("parked-cache", answer.source)
        assertEquals(listOf("full", "slim", "projection", "diskDetail", "diskProjection"), events)
    }

    @Test
    fun `parked reads still answer from a cache layer`() = runBlocking {
        val events = mutableListOf<String>()
        val answer = resolve(full = completeDetail(id = 5), parked = true, events = events)
        assertEquals("full", answer.source)
        assertEquals(5, answer.detail?.id)
        assertFalse(events.contains("network"))
    }

    @Test
    fun `a slim in-flight answer lacking hero fields does not satisfy the hero`() = runBlocking {
        val events = mutableListOf<String>()
        val answer = resolve(
            slimInFlight = completeDetail(id = 6, overview = null),
            network = completeDetail(id = 8),
            events = events
        )
        assertEquals("network", answer.source)
        assertEquals(8, answer.detail?.id)
        assertEquals("network", events.last())
    }

    @Test
    fun `a complete slim in-flight answer satisfies the hero`() = runBlocking {
        val events = mutableListOf<String>()
        val answer = resolve(
            slimInFlight = completeDetail(id = 6),
            events = events
        )
        assertEquals("slim", answer.source)
        assertEquals(6, answer.detail?.id)
        assertFalse(events.contains("network"))
    }

    @Test
    fun `hero projection drops bulk blocks but keeps hero fields`() {
        val full = completeDetail().copy(
            credits = TmdbCredits(),
            videos = TmdbVideos(),
            recommendations = TmdbRecommendations(),
            reviews = TmdbReviews(),
            keywords = TmdbKeywords(),
            awards = "Awards"
        )
        val projection = full.heroProjection()
        assertNull(projection.recommendations)
        assertNull(projection.reviews)
        assertNull(projection.keywords)
        assertNull(projection.awards)
        assertTrue(projection.images != null)
        assertTrue(projection.credits != null)
        assertTrue(projection.videos != null)
        assertEquals(full.name, projection.name)
        assertEquals(full.overview, projection.overview)
    }
}
