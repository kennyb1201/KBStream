package com.kennyb1201.kbstream.data.player

import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.tmdb.TmdbCombinedCredits
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonDetail
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPanelMoreFromTest {

    private fun credit(
        id: Int,
        title: String? = "Title $id",
        mediaType: String = "movie",
        job: String? = null,
        department: String? = null,
        character: String? = null,
        posterPath: String? = "/poster$id.jpg",
        releaseDate: String? = "2020-01-01",
        firstAirDate: String? = "2020-01-01",
        popularity: Double = 10.0,
        voteAverage: Double = 7.5,
        voteCount: Int = 50,
        genreIds: List<Int>? = null
    ) = TmdbPersonCredit(
        id = id,
        title = if (mediaType == "tv") null else title,
        name = if (mediaType == "tv") title else null,
        posterPath = posterPath,
        mediaType = mediaType,
        character = character,
        job = job,
        department = department,
        releaseDate = if (mediaType == "movie") releaseDate else null,
        firstAirDate = if (mediaType == "tv") firstAirDate else null,
        popularity = popularity,
        voteAverage = voteAverage,
        voteCount = voteCount,
        genreIds = genreIds
    )

    private fun person(
        id: Int,
        name: String,
        crew: List<TmdbPersonCredit>
    ) = TmdbPersonDetail(
        id = id,
        name = name,
        combinedCredits = TmdbCombinedCredits(cast = emptyList(), crew = crew)
    )

    private fun crewPerson(id: Int, name: String, vararg jobs: String) =
        PlayerPanelCrew(id = id, name = name, jobs = jobs.toList())

    private val currentMovie = MoreFromTitleIdentity("movie", tmdbId = 999, titleName = "Current Movie")

    @Test
    fun `director only current title gets other directing titles and skips cast assistant and writing`() {
        val director = crewPerson(1, "Jane Doe", "Director")
        val people = mapOf(
            1 to person(
                1,
                "Jane Doe",
                listOf(
                    credit(10, "Other Film", job = "Director", department = "Directing", posterPath = "/a.jpg", releaseDate = "2021-07-04", popularity = 60.0),
                    credit(11, "Assistant Film", job = "Assistant Director", department = "Directing"),
                    credit(12, "Writing Only", job = "Screenplay", department = "Writing"),
                    credit(13, "Acting Only", department = "Acting", character = "Self"),
                    credit(14, "Producer Film", job = "Producer", department = "Production")
                )
            )
        )

        val row = selectMoreFromCrew(listOf(director), people, currentMovie)

        assertEquals(listOf("Other Film"), row.map { it.title })
        val tile = row.single()
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg", tile.posterUrl)
        assertEquals(2021, tile.year)
        val creditLine = tile.credits.single()
        assertEquals("Jane Doe", creditLine.personName)
        assertTrue(creditLine.isDirector)
        assertFalse(creditLine.isWriter)
    }

    @Test
    fun `writer family jobs all map to writer role and directing credits are excluded`() {
        val writer = crewPerson(2, "John Roe", "Writer")
        val jobs = listOf("Writer", "Screenplay", "Story", "Screenstory", "Teleplay")
        val crewCredits = jobs.mapIndexed { index, job ->
            credit(20 + index, "Written $job", job = job, department = "Writing")
        } + credit(30, "Directed By Writer", job = "Director", department = "Directing")
        val row = selectMoreFromCrew(
            listOf(writer),
            mapOf(2 to person(2, "John Roe", crewCredits)),
            currentMovie
        )

        assertEquals(jobs.map { "Written $it" }.toSet(), row.map { it.title }.toSet())
        row.forEach { tile ->
            val creditLine = tile.credits.single()
            assertTrue("${tile.title} is writer work", creditLine.isWriter)
            assertFalse("${tile.title} is not director work", creditLine.isDirector)
            assertEquals("John Roe", creditLine.personName)
        }
        assertFalse(row.any { it.title == "Directed By Writer" })
    }

    @Test
    fun `person with both jobs contributes under both roles and title with two people merges credit lines`() {
        val both = crewPerson(1, "Jane Doe", "Director", "Writer")
        val writer = crewPerson(2, "John Roe", "Writer")
        val people = mapOf(
            1 to person(
                1,
                "Jane Doe",
                listOf(
                    credit(40, "Shared Film", job = "Director", department = "Directing"),
                    credit(40, "Shared Film", job = "Writer", department = "Writing"),
                    credit(41, "Solo Directed", job = "Director", department = "Directing")
                )
            ),
            2 to person(
                2,
                "John Roe",
                listOf(
                    credit(40, "Shared Film", job = "Screenplay", department = "Writing"),
                    credit(42, "Solo Written", job = "Writer", department = "Writing")
                )
            )
        )

        val row = selectMoreFromCrew(listOf(both, writer), people, currentMovie)

        assertEquals(3, row.size)
        val shared = row.single { it.title == "Shared Film" }
        assertEquals(1, shared.credits.count { it.personId == 1 && it.isDirector })
        assertEquals(1, shared.credits.count { it.personId == 1 && it.isWriter })
        assertEquals(1, shared.credits.count { it.personId == 2 && it.isWriter })
        assertTrue(shared.credits.none { it.personId == 2 && it.isDirector })
        assertEquals(
            listOf("Jane Doe", "Jane Doe", "John Roe"),
            shared.credits.map { it.personName }
        )
        assertEquals(
            listOf(true, false, false),
            shared.credits.map { it.isDirector }
        )
        assertEquals(
            listOf(false, true, true),
            shared.credits.map { it.isWriter }
        )
    }

    @Test
    fun `current title is excluded by media type plus id and same id other media type is kept`() {
        val director = crewPerson(1, "Jane Doe", "Director")
        val people = mapOf(
            1 to person(
                1,
                "Jane Doe",
                listOf(
                    credit(100, "Current Movie", mediaType = "movie", job = "Director", department = "Directing"),
                    credit(100, "Same Number Series", mediaType = "tv", job = "Director", department = "Directing"),
                    credit(101, "Different Film", mediaType = "movie", job = "Director", department = "Directing")
                )
            )
        )

        val row = selectMoreFromCrew(
            listOf(director),
            people,
            MoreFromTitleIdentity("movie", tmdbId = 100, titleName = "Current Movie")
        )

        assertEquals(
            setOf("Same Number Series" to "series", "Different Film" to "movie"),
            row.map { it.title to it.mediaType }.toSet()
        )
        assertFalse(row.any { it.title == "Current Movie" })
    }

    @Test
    fun `unknown current id falls back to exact title name within the same media type only`() {
        val director = crewPerson(1, "Jane Doe", "Director")
        val people = mapOf(
            1 to person(
                1,
                "Jane Doe",
                listOf(
                    credit(200, "Dune", mediaType = "movie", job = "Director", department = "Directing"),
                    credit(201, "Dune", mediaType = "tv", job = "Director", department = "Directing"),
                    credit(202, "Dune Part Two", mediaType = "movie", job = "Director", department = "Directing")
                )
            )
        )

        val row = selectMoreFromCrew(
            listOf(director),
            people,
            MoreFromTitleIdentity("movie", tmdbId = null, titleName = "Dune")
        )

        assertEquals(
            setOf("Dune" to "series", "Dune Part Two" to "movie"),
            row.map { it.title to it.mediaType }.toSet()
        )
    }

    @Test
    fun `six person cap drops whole people deterministically and twelve tile cap is ranked`() {
        val crew = (1..7).map { crewPerson(it, "Person $it", "Director") }
        val people = crew.associate { member ->
            member.id to person(
                member.id,
                member.name,
                listOf(
                    credit(
                        1000 + member.id,
                        "Title From ${member.id}",
                        job = "Director",
                        department = "Directing",
                        popularity = 100.0 - member.id
                    )
                )
            )
        }

        val sixCapped = selectMoreFromCrew(crew, people, currentMovie)
        assertEquals(6, sixCapped.size)
        assertEquals((1..6).map { "Title From $it" }.toSet(), sixCapped.map { it.title }.toSet())
        assertFalse(sixCapped.any { it.title == "Title From 7" })

        val oneProlific = crewPerson(9, "Prolific", "Director")
        val manyCredits = (1..15).map { index ->
            credit(
                2000 + index,
                "Ranked $index",
                job = "Director",
                department = "Directing",
                popularity = index.toDouble()
            )
        }
        val first = selectMoreFromCrew(
            listOf(oneProlific),
            mapOf(9 to person(9, "Prolific", manyCredits)),
            currentMovie
        )
        val second = selectMoreFromCrew(
            listOf(oneProlific),
            mapOf(9 to person(9, "Prolific", manyCredits)),
            currentMovie
        )
        assertEquals(12, first.size)
        assertEquals(first, second)
        assertEquals((15 downTo 4).map { "Ranked $it" }, first.map { it.title })
    }

    @Test
    fun `empty crew and failed fetches return an empty silent row`() = runBlocking {
        assertTrue(
            selectMoreFromCrew(
                listOf(crewPerson(1, "Producer Only", "Producer")),
                emptyMap(),
                currentMovie
            ).isEmpty()
        )

        val panel = PlayerPanelData(
            isMovie = true,
            tmdbId = 999,
            title = "Current Movie",
            crew = listOf(crewPerson(1, "Jane Doe", "Director"))
        )
        val failed = loadMoreFromCrew(
            fetchPerson = { throw IllegalStateException("offline") },
            panelData = panel
        )
        assertTrue(failed.isEmpty())
        assertTrue(
            PlaybackSessionTrace.lines().any {
                it == "PANEL_MORE_FROM: people=1 titles=0 outcome=failed"
            }
        )

        val noCrew = PlayerPanelData(isMovie = true, tmdbId = 999, title = "Current Movie")
        var fetched = 0
        val none = loadMoreFromCrew(
            fetchPerson = {
                fetched += 1
                null
            },
            panelData = noCrew
        )
        assertTrue(none.isEmpty())
        assertEquals("no crew must not fetch anyone", 0, fetched)
    }

    @Test
    fun `one failed person drops only that person and kids filtered payload stays filtered`() = runBlocking {
        val good = crewPerson(1, "Good Director", "Director")
        val bad = crewPerson(2, "Failed Director", "Director")
        val panel = PlayerPanelData(
            isMovie = true,
            tmdbId = 999,
            title = "Current Movie",
            crew = listOf(good, bad)
        )
        val fakeRepository: suspend (Int) -> TmdbPersonDetail? = { personId ->
            when (personId) {
                1 -> person(
                    1,
                    "Good Director",
                    listOf(
                        credit(50, "Allowed Kid Film", job = "Director", department = "Directing", releaseDate = "2015-03-01")
                    )
                )
                2 -> throw IllegalStateException("404")
                else -> null
            }
        }

        val row = loadMoreFromCrew(fetchPerson = fakeRepository, panelData = panel)

        assertEquals(listOf("Allowed Kid Film"), row.map { it.title })
        assertEquals(listOf("Good Director"), row.single().credits.map { it.personName })
    }

    @Test
    fun `more from row and credit lines never enter the launch json`() {
        val panel = PlayerPanelData(
            isMovie = true,
            tmdbId = 999,
            title = "Current Movie",
            crew = listOf(crewPerson(1, "Jane Doe", "Director")),
            moreFrom = listOf(
                PlayerPanelRecommendation(
                    id = 501,
                    title = "Other Film",
                    credits = listOf(
                        PlayerPanelMoreFromCredit(1, "Jane Doe", isDirector = true)
                    )
                )
            )
        )
        val raw = panel.toJson()
        assertFalse(raw.contains("moreFrom"))
        assertFalse(raw.contains("credits"))
        val parsed = PlayerPanelData.parse(raw)!!
        assertTrue(parsed.moreFrom.isEmpty())
    }
}
