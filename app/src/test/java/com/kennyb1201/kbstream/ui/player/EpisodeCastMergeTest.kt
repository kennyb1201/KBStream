package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.EpisodePanelStore
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Batch B: guests come first, deduped by person id, and only regulars are capped. */
class EpisodeCastMergeTest {

    private fun member(id: Int, name: String, character: String? = null) =
        PlayerCastMember(id = id, name = name, character = character, profilePath = null)

    @Test
    fun `a guest who is also a regular appears once in the guest position with the guest role`() {
        val guests = listOf(
            member(10, "Guest One", "The Visitor"),
            member(1, "Regular One", "Guest Role")
        )
        val regulars = listOf(
            member(1, "Regular One", "Series Role"),
            member(2, "Regular Two", "Second"),
            member(3, "Regular Three", null)
        )

        val merged = mergeEpisodeCast(guests, regulars, cap = 20)

        assertEquals(listOf(10, 1, 2, 3), merged.map { it.id })
        assertEquals("Guest Role", merged.first { it.id == 1 }.character)
    }

    @Test
    fun `the cap truncates regulars from the tail and never drops a guest`() {
        val guests = listOf(member(10, "Guest One"), member(11, "Guest Two"))
        val regulars = (1..25).map { member(it, "Regular $it") }

        val merged = mergeEpisodeCast(guests, regulars, cap = 5)

        assertEquals(listOf(10, 11, 1, 2, 3), merged.map { it.id })
        assertEquals(5, merged.size)
    }

    @Test
    fun `a guest list longer than the cap keeps every guest and adds no regular`() {
        val guests = (10..14).map { member(it, "Guest $it") }
        val regulars = (1..25).map { member(it, "Regular $it") }

        val merged = mergeEpisodeCast(guests, regulars, cap = 3)

        assertEquals(guests.map { it.id }, merged.map { it.id })
    }

    @Test
    fun `a cold launch with no guest data keeps the regulars untouched`() {
        val regulars = (1..25).map { member(it, "Regular $it") }

        val merged = mergeEpisodeCast(emptyList(), regulars)

        assertSame(regulars, merged)
        assertEquals(25, merged.size)
    }

    @Test
    fun `the next episode in the stored season brings its own guests ahead of the regulars`() {
        val route = "tt-panel-${System.nanoTime()}"
        EpisodePanelStore.publishSeason(
            route,
            1,
            listOf(
                ResolvedEpisode(
                    streamId = "$route:1:1",
                    episodeNumber = 1,
                    name = "First",
                    overview = null,
                    thumbnail = null,
                    runtimeMinutes = null,
                    airDate = null,
                    voteAverage = null,
                    guestCast = listOf(
                        TmdbCastMember(id = 10, name = "Guest One", character = "First Guest")
                    )
                ),
                ResolvedEpisode(
                    streamId = "$route:1:2",
                    episodeNumber = 2,
                    name = "Second",
                    overview = null,
                    thumbnail = null,
                    runtimeMinutes = null,
                    airDate = null,
                    voteAverage = null,
                    guestCast = listOf(
                        TmdbCastMember(
                            id = 11,
                            name = "Guest Two",
                            character = "Second Guest",
                            profilePath = "/two.jpg"
                        )
                    )
                )
            )
        )
        val regulars = listOf(member(1, "Regular One"), member(2, "Regular Two"))

        val band = episodeBandCast(EpisodePanelStore.episode(route, 1, 2), regulars)

        assertEquals(listOf(11, 1, 2), band.map { it.id })
        assertEquals("https://image.tmdb.org/t/p/w185/two.jpg", band.first().profilePath)
        assertEquals("Second Guest", band.first().character)
    }
}
