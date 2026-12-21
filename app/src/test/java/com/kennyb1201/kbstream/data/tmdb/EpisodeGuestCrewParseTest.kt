package com.kennyb1201.kbstream.data.tmdb

import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A of the cast and episode panel: the TMDB season payload's
 * guest_stars[] and crew[] parse defensively into the episode model, keep
 * payload order, merge a person's Director and Writer credits once, and an old
 * cached ResolvedEpisode without the new fields still decodes empty.
 */
class EpisodeGuestCrewParseTest {

    private val moshi = Moshi.Builder().build()
    private val seasonAdapter = moshi.adapter(TmdbSeasonDetail::class.java)
    private val cachedEpisodeAdapter = moshi.adapter(ResolvedEpisode::class.java)

    private val fixture = """
        {
          "episodes": [
            {
              "episode_number": 5,
              "name": "The Guest",
              "overview": "A visitor arrives.",
              "still_path": "/still.jpg",
              "runtime": 47,
              "air_date": "2024-02-01",
              "vote_average": 8.2,
              "episode_type": "mid_season",
              "guest_stars": [
                {"id": 101, "name": "Guest One", "character": "The Visitor", "profile_path": "/one.jpg", "order": 2},
                {"id": 102, "name": "Guest Two", "character": "The Friend", "profile_path": null, "order": 0},
                {"name": "No Id", "character": "Should Drop", "order": 1}
              ],
              "crew": [
                {"id": 201, "name": "Alex Director", "job": "Director", "profile_path": "/dir.jpg"},
                {"id": 202, "name": "Sam Writer", "job": "Writer"},
                {"id": 203, "name": "Pat Editor", "job": "Editor"},
                {"id": 201, "name": "Alex Director", "job": "Writer"},
                {"job": "Director", "name": "Missing Id"},
                {"id": 204, "name": "Dana Director", "job": "Director"},
                {"id": 205, "name": "Lee Writer", "job": "Writer"},
                {"id": 205, "name": "Lee Writer", "job": "Writer"}
              ]
            },
            {
              "episode_number": 6,
              "name": "No Extra Arrays",
              "guest_stars": null,
              "crew": null
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `season payload guests and crew parse in the intended order`() {
        val season = seasonAdapter.fromJson(fixture)!!

        val first = season.episodes[0]
        assertEquals("mid_season", first.episodeType)
        val guests = first.normalizedEpisodeGuestStars()
        assertEquals(listOf(101, 102), guests.map { it.id })
        assertEquals("Guest One", guests[0].name)
        assertEquals("The Visitor", guests[0].character)
        assertEquals("/one.jpg", guests[0].profilePath)
        assertEquals(2, guests[0].order)
        assertEquals(0, guests[1].order)

        val crew = first.normalizedEpisodeCrew()
        assertEquals("directors come before writer-only credits", listOf(201, 204, 202, 205), crew.map { it.id })
        assertEquals(listOf("Director", "Writer"), crew.first { it.id == 201 }.jobs)
        assertEquals(listOf("Writer"), crew.first { it.id == 202 }.jobs)
        assertEquals("/dir.jpg", crew.first { it.id == 201 }.profilePath)
        assertTrue("other jobs are filtered out", crew.none { it.id == 203 })
    }

    @Test
    fun `missing or null arrays parse as empty without throwing`() {
        val season = seasonAdapter.fromJson(fixture)!!
        val second = season.episodes[1]

        assertNull(second.guestStars)
        assertNull(second.crew)
        assertEquals(emptyList<TmdbCastMember>(), second.normalizedEpisodeGuestStars())
        assertEquals(emptyList<EpisodeCrewCredit>(), second.normalizedEpisodeCrew())
        assertNull(second.episodeType)
    }

    @Test
    fun `a malformed entry is dropped while its siblings survive`() {
        val season = seasonAdapter.fromJson(fixture)!!
        val first = season.episodes[0]

        assertEquals(2, first.normalizedEpisodeGuestStars().size)
        assertEquals(4, first.normalizedEpisodeCrew().size)
    }

    @Test
    fun `old cached episode JSON without the new fields decodes empty`() {
        val oldJson = """
            {
              "streamId": "tt1:1:1",
              "episodeNumber": 1,
              "name": "Pilot",
              "overview": "Start.",
              "thumbnail": null,
              "runtimeMinutes": 42,
              "airDate": "2020-01-01",
              "voteAverage": 7.5,
              "displaySeason": null,
              "displayEpisode": null,
              "finaleMarker": null,
              "guestStars": [],
              "directors": []
            }
        """.trimIndent()

        val decoded = cachedEpisodeAdapter.fromJson(oldJson)!!

        assertEquals(emptyList<TmdbCastMember>(), decoded.guestCast)
        assertEquals(emptyList<EpisodeCrewCredit>(), decoded.episodeCrew)
        assertNull(decoded.episodeType)
    }
}
