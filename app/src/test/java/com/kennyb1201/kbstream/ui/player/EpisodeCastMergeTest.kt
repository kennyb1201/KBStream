package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.EpisodePanelStore
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B: guests come first, deduped by person id, and only regulars are capped. */
class EpisodeCastMergeTest {

    private fun member(
        id: Int,
        name: String,
        character: String? = null,
        isGuest: Boolean = false
    ) = PlayerCastMember(
        id = id,
        name = name,
        character = character,
        profilePath = null,
        isGuest = isGuest
    )

    @Test
    fun `a guest who is also a regular appears once in the guest position with the guest role`() {
        val guests = listOf(
            member(10, "Guest One", "The Visitor", isGuest = true),
            member(1, "Regular One", "Guest Role", isGuest = true)
        )
        val regulars = listOf(
            member(1, "Regular One", "Series Role"),
            member(2, "Regular Two", "Second"),
            member(3, "Regular Three", null)
        )

        val merged = mergeEpisodeCast(guests, regulars, cap = 20)

        assertEquals(listOf(10, 1, 2, 3), merged.map { it.id })
        assertEquals("Guest Role", merged.first { it.id == 1 }.character)
        assertEquals(listOf(true, true, false, false), merged.map { it.isGuest })
        assertTrue("the guest-crediting regular carries the guest flag", merged.first { it.id == 1 }.isGuest)
        assertFalse("series regulars keep isGuest false", merged.first { it.id == 2 }.isGuest)
    }

    @Test
    fun `the cap truncates regulars from the tail and never drops a guest`() {
        val guests = listOf(
            member(10, "Guest One", isGuest = true),
            member(11, "Guest Two", isGuest = true)
        )
        val regulars = (1..25).map { member(it, "Regular $it") }

        val merged = mergeEpisodeCast(guests, regulars, cap = 5)

        assertEquals(listOf(10, 11, 1, 2, 3), merged.map { it.id })
        assertEquals(5, merged.size)
        assertEquals(listOf(true, true, false, false, false), merged.map { it.isGuest })
    }

    @Test
    fun `a guest list longer than the cap keeps every guest and adds no regular`() {
        val guests = (10..14).map { member(it, "Guest $it", isGuest = true) }
        val regulars = (1..25).map { member(it, "Regular $it") }

        val merged = mergeEpisodeCast(guests, regulars, cap = 3)

        assertEquals(guests.map { it.id }, merged.map { it.id })
        assertTrue(merged.all { it.isGuest })
    }

    @Test
    fun `a cold launch with no guest data keeps the regulars untouched`() {
        val regulars = (1..25).map { member(it, "Regular $it") }

        val merged = mergeEpisodeCast(emptyList(), regulars)

        assertSame(regulars, merged)
        assertEquals(25, merged.size)
        assertTrue("regulars stay unlabelled when there is no guest data", merged.none { it.isGuest })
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
        assertEquals(listOf(true, false, false), band.map { it.isGuest })
    }

    @Test
    fun `episodeGuestCast marks every guest row`() {
        val episode = ResolvedEpisode(
            streamId = "tt-guest-flag:1:1",
            episodeNumber = 1,
            name = "Pilot",
            overview = null,
            thumbnail = null,
            runtimeMinutes = null,
            airDate = null,
            voteAverage = null,
            guestCast = listOf(
                TmdbCastMember(id = 10, name = "Guest One", character = "The Visitor"),
                TmdbCastMember(id = 11, name = "Guest Two")
            )
        )

        val guests = episodeGuestCast(episode)

        assertEquals(listOf(true, true), guests.map { it.isGuest })
        assertTrue(episodeGuestCast(null).isEmpty())
    }

    @Test
    fun `cast_json round-trips isGuest and an old payload without the key reads false`() {
        val written = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("id", 10)
                    put("name", "Guest One")
                    put("character", "The Visitor")
                    put("profilePath", "/guest.jpg")
                    put("isGuest", true)
                }
            )
            put(
                JSONObject().apply {
                    put("id", 2)
                    put("name", "Regular Two")
                    put("character", "Series Role")
                    put("profilePath", "/regular.jpg")
                    put("isGuest", false)
                }
            )
        }.toString()

        val parsed = parseCastJson(written)

        assertEquals(listOf(10, 2), parsed.map { it.id })
        assertEquals(listOf(true, false), parsed.map { it.isGuest })
        val legacy = parseCastJson(
            """[{"id":10,"name":"Guest One","character":"The Visitor","profilePath":"/guest.jpg"}]"""
        ).single()
        assertFalse("an old launch payload without isGuest must read as a regular", legacy.isGuest)
    }

    @Test
    fun `cast json writer and both parsers carry isGuest`() {
        val main = mainSource("com/kennyb1201/kbstream/MainActivity.kt")
        val writer = main.substringAfter("val castArray = JSONArray()")
            .substringBefore("launchPayloads[\"cast_json\"]")
        assertTrue(
            "MainActivity's cast_json writer must emit isGuest\n$writer",
            writer.contains("put(\"isGuest\", member.isGuest)")
        )
        val shared = mainSource("com/kennyb1201/kbstream/ui/player/PlayerSourceExtras.kt")
        assertTrue(
            "parseCastJson must read isGuest",
            shared.contains("isGuest = obj.optBoolean(\"isGuest\", false)")
        )
        val native = mainSource("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val nativeParse = native
            .substringAfter("val castJson = intent.playerPayload(this, \"cast_json\")")
            .substringBefore("panelData = PlayerPanelData.parse")
        assertTrue(
            "Native's inline parse must read isGuest in lockstep\n$nativeParse",
            nativeParse.contains("isGuest = obj.optBoolean(\"isGuest\", false)")
        )
    }

    private fun mainSource(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source missing: $path")
    }
}
