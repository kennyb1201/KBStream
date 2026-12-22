package com.kennyb1201.kbstream.data.player

import com.kennyb1201.kbstream.data.tmdb.EpisodeCrewCredit
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionRef
import com.kennyb1201.kbstream.data.tmdb.TmdbCredits
import com.kennyb1201.kbstream.data.tmdb.TmdbCrewMember
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbKeyword
import com.kennyb1201.kbstream.data.tmdb.TmdbKeywords
import com.kennyb1201.kbstream.data.tmdb.TmdbNetwork
import com.kennyb1201.kbstream.data.tmdb.TmdbProductionCompany
import com.kennyb1201.kbstream.data.tmdb.TmdbReview
import com.kennyb1201.kbstream.data.tmdb.TmdbReviews
import com.kennyb1201.kbstream.data.tmdb.TmdbVideo
import com.kennyb1201.kbstream.data.tmdb.TmdbVideos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPanelBuilderTest {

    private fun episode(
        number: Int,
        name: String? = "Episode $number",
        overview: String? = "Overview $number",
        guests: List<TmdbCastMember> = emptyList(),
        crew: List<EpisodeCrewCredit> = emptyList(),
        type: String? = null
    ) = ResolvedEpisode(
        streamId = "tt1:$number",
        episodeNumber = number,
        name = name,
        overview = overview,
        thumbnail = "https://img/$number.jpg",
        runtimeMinutes = 45,
        airDate = "2025-01-0$number",
        voteAverage = 8.2,
        episodeType = type,
        guestCast = guests,
        episodeCrew = crew
    )

    private fun detail(
        isMovie: Boolean = false
    ) = TmdbDetail(
        id = 77,
        title = if (isMovie) "Film" else null,
        name = if (isMovie) null else "Show",
        overview = "Title overview",
        voteAverage = 7.5,
        voteCount = 120,
        runtime = 102,
        originalLanguage = "fr",
        originCountries = listOf("FR", "US", "FR"),
        budget = 12_000_000L,
        revenue = 60_000_000L,
        releaseDate = "2024-05-01",
        productionCompanies = listOf(
            TmdbProductionCompany(1, "Studio A"),
            TmdbProductionCompany(2, "Studio B")
        ),
        networks = listOf(TmdbNetwork(3, "Network A")),
        credits = TmdbCredits(
            crew = listOf(
                TmdbCrewMember(1, "Writer Person", job = "Writer"),
                TmdbCrewMember(2, "Director Person", job = "Director"),
                TmdbCrewMember(2, "Director Person", job = "Writer"),
                TmdbCrewMember(3, "Other Person", job = "Editor"),
                TmdbCrewMember(4, "Extra Director", job = "Director")
            )
        ),
        videos = TmdbVideos(
            results = listOf(
                TmdbVideo("dup", "YouTube", "Trailer", "Duplicate trailer"),
                TmdbVideo("t1", "YouTube", "Trailer", "Trailer one"),
                TmdbVideo("f1", "YouTube", "Featurette", "Feature one"),
                TmdbVideo("b1", "YouTube", "Behind the Scenes", "BTS"),
                TmdbVideo("v1", "Vimeo", "Trailer", "Not YouTube"),
                TmdbVideo("dup", "YouTube", "Teaser", "Duplicate key")
            )
        ),
        reviews = TmdbReviews(
            results = listOf(
                TmdbReview("r1", "Spoiler", content = "Secret", spoiler = true),
                TmdbReview("r2", "Critic", content = "  Great   film \n indeed  ")
            )
        ),
        keywords = TmdbKeywords(keywords = listOf(TmdbKeyword(1, "heist"), TmdbKeyword(2, "heist"), TmdbKeyword(3, "crew"))),
        awards = "  Won one award  ",
        tagline = "  Tag line  ",
        belongsToCollection = TmdbCollectionRef(id = 9, name = "Series A")
    )

    @Test
    fun `episode panel merges facts, crew, recurrence and previous overview`() {
        val guest = TmdbCastMember(10, "Guest One", "Host", "/g1.jpg")
        val guestAgain = TmdbCastMember(10, "Guest One", "Host", "/g1.jpg")
        val oneOff = TmdbCastMember(11, "Guest Two", "Voice", null)
        val episodes = listOf(
            episode(1, guests = listOf(guest)),
            episode(
                2,
                guests = listOf(guestAgain, oneOff),
                crew = listOf(EpisodeCrewCredit(20, "Director A", listOf("Director"), "/d.jpg"))
            ),
            episode(3, guests = emptyList())
        )
        val panel = buildPlayerPanel(
            routeId = "tt123",
            season = 1,
            episode = 2,
            isMovie = false,
            episodes = episodes,
            detail = detail(isMovie = false),
            kids = false
        )
        assertFalse(panel.isMovie)
        assertEquals("Show title comes from the episode, not TMDB", "Episode 2", panel.title)
        assertEquals("Overview 2", panel.overview)
        assertEquals("https://img/2.jpg", panel.stillUrl)
        assertEquals(45, panel.runtimeMinutes)
        assertEquals("2025-01-02", panel.airDate)
        assertEquals(8.2, panel.voteAverage!!, 0.001)
        assertEquals("Overview 1", panel.previousOverview)
        assertEquals(listOf(10, 11), panel.guests.map { it.id })
        assertEquals("https://image.tmdb.org/t/p/w185/g1.jpg", panel.guests.first().profilePath)
        assertNull(panel.guests.last().profilePath)
        assertEquals(mapOf(10 to 2), panel.guestSeasonCounts)
        assertEquals(listOf("Director A"), panel.crew.map { it.name })
        assertEquals(listOf("Director"), panel.crew.first().jobs)
        assertEquals("https://image.tmdb.org/t/p/w185/d.jpg", panel.crew.first().profilePath)
        assertEquals(listOf("heist", "crew"), panel.keywords)
        assertEquals("Won one award", panel.awards)
        assertEquals("Critic", panel.reviewAuthor)
        assertEquals("Great film indeed", panel.reviewContent)
        assertEquals(2, panel.originCountries.size)
        assertEquals(listOf("Network A"), panel.networks)
        assertEquals(listOf("Studio A", "Studio B"), panel.productionCompanies)
        // Featurette/behind-the-scenes ahead of trailers; duplicate key once; Vimeo dropped.
        assertEquals(listOf("b1", "f1", "dup", "t1"), panel.videos.map { it.key })
    }

    @Test
    fun `kids profile hides keywords but keeps the rest`() {
        val panel = buildPlayerPanel(
            routeId = "tt1",
            season = 1,
            episode = 1,
            isMovie = false,
            episodes = listOf(episode(1)),
            detail = detail(),
            kids = true
        )
        assertTrue(panel.keywords.isEmpty())
        assertEquals("Won one award", panel.awards)
    }

    @Test
    fun `missing episode and missing previous episode omit their sections`() {
        val first = buildPlayerPanel(
            routeId = "tt1",
            season = 1,
            episode = 1,
            isMovie = false,
            episodes = listOf(episode(1)),
            detail = null,
            kids = false
        )
        assertNull(first.previousOverview)
        assertTrue(first.crew.isEmpty())
        assertTrue(first.keywords.isEmpty())
        assertNull(first.reviewContent)
        val missing = buildPlayerPanel(
            routeId = "tt1",
            season = 1,
            episode = 99,
            isMovie = false,
            episodes = listOf(episode(1)),
            detail = null,
            kids = false
        )
        assertNull(missing.title)
        assertNull(missing.overview)
        assertTrue(missing.guests.isEmpty())
    }

    @Test
    fun `movie panel carries facts, certification, collection and merged director-writer crew`() {
        val panel = buildPlayerPanel(
            routeId = "tt999",
            season = null,
            episode = null,
            isMovie = true,
            episodes = emptyList(),
            detail = detail(isMovie = true),
            kids = false
        )
        assertTrue(panel.isMovie)
        assertEquals("Film", panel.title)
        assertEquals("movie", panel.type)
        assertEquals("tt999", panel.imdbId)
        assertEquals(77, panel.tmdbId)
        assertEquals(102, panel.runtimeMinutes)
        assertEquals(7.5, panel.voteAverage!!, 0.001)
        assertEquals(12_000_000L, panel.budget)
        assertEquals(60_000_000L, panel.revenue)
        assertEquals("Tag line", panel.tagline)
        assertEquals("Series A", panel.collectionName)
        assertEquals("fr", panel.originalLanguage)
        assertEquals("2024-05-01", panel.airDate)
        assertEquals(
            listOf(
                "Director Person" to listOf("Director", "Writer"),
                "Extra Director" to listOf("Director"),
                "Writer Person" to listOf("Writer")
            ),
            panel.crew.map { it.name to it.jobs }
        )
        // The helper only returns a certification when TMDB has one; with none
        // here the panel must omit it rather than invent a placeholder.
        assertNull(panel.certification)
        assertTrue(panel.episodeName == null && panel.season == null && panel.episode == null)
    }

    @Test
    fun `finale episode type passes through verbatim and unknown stays visible to the UI`() {
        val standard = buildPlayerPanel(
            routeId = "tt1",
            season = 1,
            episode = 1,
            isMovie = false,
            episodes = listOf(episode(1)),
            detail = null,
            kids = false
        )
        assertNull(standard.episodeType)
        val finale = buildPlayerPanel(
            routeId = "tt1",
            season = 1,
            episode = 2,
            isMovie = false,
            episodes = listOf(episode(2, type = "mid_season")),
            detail = null,
            kids = false
        )
        assertEquals("mid_season", finale.episodeType)
    }

    @Test
    fun `episode crew puts directors first and caps writers before directors`() {
        val writers = (0 until 6).map { EpisodeCrewCredit(100 + it, "Writer $it", listOf("Writer")) }
        val directors = (0 until 6).map { EpisodeCrewCredit(200 + it, "Director $it", listOf("Director")) }
        val panel = buildPlayerPanel(
            routeId = "tt1",
            season = 1,
            episode = 1,
            isMovie = false,
            episodes = listOf(episode(1, crew = writers + directors)),
            detail = null,
            kids = false
        )
        assertEquals(8, panel.crew.size)
        assertEquals((0 until 6).map { "Director $it" }, panel.crew.take(6).map { it.name })
        assertEquals(listOf("Writer 0", "Writer 1"), panel.crew.drop(6).map { it.name })
        assertTrue(panel.crew.all { it.jobs == listOf("Director") || it.jobs == listOf("Writer") })
    }
}
