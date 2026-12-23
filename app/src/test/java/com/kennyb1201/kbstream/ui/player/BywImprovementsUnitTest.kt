package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.tmdb.BlendCandidate
import com.kennyb1201.kbstream.data.tmdb.BlendCreditRole
import com.kennyb1201.kbstream.data.tmdb.BlendPerson
import com.kennyb1201.kbstream.data.tmdb.BlendPick
import com.kennyb1201.kbstream.data.tmdb.BlendReason
import com.kennyb1201.kbstream.data.tmdb.BlendReasonKind
import com.kennyb1201.kbstream.data.tmdb.BlendTier
import com.kennyb1201.kbstream.data.tmdb.assembleBlendSeedPeople
import com.kennyb1201.kbstream.data.tmdb.blendLanguageAllowed
import com.kennyb1201.kbstream.data.tmdb.blendReason
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure unit and source-contract checks for the eight BYW improvements (spec 2026-12-22). */
class BywImprovementsUnitTest {

    // ── Batch A: language, structured reasons ───────────────────────────

    @Test
    fun `only-show-language drops known foreign and keeps unknown and matching`() {
        assertTrue(blendLanguageAllowed("en", null))
        assertTrue("matching language passes", blendLanguageAllowed("es", "es"))
        assertTrue("switch off is byte-identical", blendLanguageAllowed("ja", null))
        assertTrue("unknown language passes", blendLanguageAllowed(null, "es"))
        assertTrue(blendLanguageAllowed("  ", "es"))
        assertTrue("matching is case-insensitive", blendLanguageAllowed("ES", "es"))
        assertFalse("known foreign language is dropped", blendLanguageAllowed("en", "es"))
    }

    @Test
    fun `structured reasons keep precedence and guest starring`() {
        val guest = BlendPerson(3, "Guest Star", BlendCreditRole.GUEST)
        val titleCast = BlendPerson(2, "Title Star", BlendCreditRole.CAST)
        val candidate = BlendCandidate(
            pick = blendPick(10),
            score = 0,
            order = 1,
            tiers = setOf(BlendTier.CREATIVES, BlendTier.KEYWORDS),
            people = listOf(guest),
            keywordNames = listOf("heist")
        )
        assertEquals(
            BlendReason(BlendReasonKind.GUEST_STARRING, "Guest Star"),
            blendReason(candidate, listOf(titleCast, guest), "Seed")
        )
        assertEquals(
            BlendReason(BlendReasonKind.STARRING, "Title Star"),
            blendReason(
                candidate.copy(people = listOf(titleCast, guest)),
                listOf(titleCast, guest),
                "Seed"
            )
        )
        assertEquals(
            BlendReason(BlendReasonKind.SIMILAR_THEME, "heist"),
            blendReason(candidate.copy(people = emptyList()), listOf(guest), "Seed")
        )
        assertEquals(
            BlendReason(BlendReasonKind.SAME_SERIES),
            blendReason(
                candidate.copy(tiers = setOf(BlendTier.FRANCHISE), people = listOf(guest)),
                listOf(guest),
                "Seed"
            )
        )
    }

    @Test
    fun `episode seed people come first, cap four plus four, and dedupe strongest role`() {
        val episodeDirector = BlendPerson(1, "Ep Director", BlendCreditRole.DIRECTOR)
        val episodeWriter = BlendPerson(2, "Ep Writer", BlendCreditRole.WRITER)
        val episodeGuest = BlendPerson(3, "Ep Guest", BlendCreditRole.GUEST)
        val titleCast = BlendPerson(1, "Ep Director", BlendCreditRole.CAST)
        val titlePeople = (10..14).map { BlendPerson(it, "Title $it", BlendCreditRole.CAST) }
        val episodePeople = listOf(episodeGuest, episodeDirector, episodeWriter)

        val assembled = assembleBlendSeedPeople(
            titlePeople = titlePeople + titleCast,
            episodePeople = episodePeople
        )
        assertEquals(
            listOf(episodeDirector.id, episodeWriter.id) + titlePeople.take(4).map { it.id } + episodeGuest.id,
            assembled.map { it.id }
        )
        assertEquals(
            "episode director who is also title cast counts once as director",
            BlendCreditRole.DIRECTOR,
            assembled.first { it.id == episodeDirector.id }.role
        )
        assertTrue("total seed people never exceeds eight", assembled.size <= 8)
        assertTrue(
            "title people never exceed four",
            assembled.count { it.id in titlePeople.map { p -> p.id } } <= 4
        )
    }

    // ── Batch B: warm point, stale identity, paging ─────────────────────

    @Test
    fun `warm point is trigger minus 120s and at least half the file`() {
        val dur = 2_000_000L
        val trigger = 1_800_000L
        assertFalse(bywWarmDue(pos = 1_600_000L, dur = dur, triggerAt = trigger))
        assertTrue(bywWarmDue(pos = trigger - BYW_PREFETCH_LEAD_MS, dur = dur, triggerAt = trigger))
        assertTrue("resume past the warm point warms on the next tick", bywWarmDue(pos = 1_790_000L, dur = dur, triggerAt = trigger))
        assertFalse(
            "short file does not warm before half its duration",
            bywWarmDue(pos = 40_000L, dur = 100_000L, triggerAt = 95_000L)
        )
        assertTrue(
            "short file warms at half duration",
            bywWarmDue(pos = 50_000L, dur = 100_000L, triggerAt = 95_000L)
        )
    }

    @Test
    fun `warm identity drops a stale plan from another source or episode`() {
        val current = bywIdentityToken("show-1", "series", 2, 4)
        assertEquals(current, bywIdentityToken("show-1", "series", 2, 4))
        assertFalse(current == bywIdentityToken("show-2", "series", 2, 4))
        assertFalse(current == bywIdentityToken("show-1", "series", 2, 5))
        assertFalse(current == bywIdentityToken("show-1", "series", 3, 4))
        assertFalse(current == bywIdentityToken("show-1", "movie", 2, 4))
    }

    @Test
    fun `pool paging is deterministic in ranked order and exhausts cleanly`() {
        val first = (1..8).map { pick(it) }
        val rest = (9..24).map { pick(it) }
        assertEquals((1..8).toList(), bywPoolPage(first, rest, 0).map { it.tmdbId })
        assertEquals((9..16).toList(), bywPoolPage(first, rest, 1).map { it.tmdbId })
        assertEquals((17..24).toList(), bywPoolPage(first, rest, 2).map { it.tmdbId })
        assertTrue("exhausted pool has no page", bywPoolPage(first, rest, 3).isEmpty())
        val shortened = rest.take(5)
        assertEquals((9..13).toList(), bywPoolPage(first, shortened, 1).map { it.tmdbId })
        assertTrue(bywPoolPage(first, shortened, 2).isEmpty())
    }

    // ── Batch D/E wiring and strings ────────────────────────────────────

    @Test
    fun `all new BYW keys exist in every full locale with placeholder parity`() {
        val keys = listOf(
            "byw_kicker", "byw_hint", "byw_this_title",
            "byw_reason_same_series", "byw_reason_directed_by", "byw_reason_written_by",
            "byw_reason_starring", "byw_reason_guest_starring",
            "byw_reason_similar_theme", "byw_reason_similar_to",
            "byw_like", "byw_liked", "byw_dislike", "byw_disliked",
            "byw_talkback_play", "byw_talkback_details", "byw_talkback_in_list",
            "byw_not_interested", "byw_more_picks", "byw_first_picks"
        )
        val res = findResRoot()
        fun read(locale: String): Map<String, String> {
            val text = File(res, "$locale/strings.xml").readText()
            val regex = Regex("<string\\s+name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            return regex.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }
        }
        val base = read("values")
        keys.forEach { key -> assertTrue("values missing $key", base.containsKey(key)) }
        fun placeholders(value: String): List<String> =
            Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()
        listOf("values-es", "values-de", "values-ja").forEach { locale ->
            val table = read(locale)
            keys.forEach { key ->
                val value = table[key]
                assertTrue("$locale missing $key", !value.isNullOrBlank())
                assertFalse("$locale must translate $key", value == base[key])
                assertEquals("$locale placeholder mismatch $key", placeholders(base.getValue(key)), placeholders(value!!))
            }
        }
    }

    @Test
    fun `BYW strings and menu wiring are localized and shared`() {
        val sourceRoot = findSourceRoot()
        fun source(path: String) = File(sourceRoot, path).readText()
        val panel = source("com/kennyb1201/kbstream/ui/player/BecauseYouWatched.kt")
        listOf(
            "\"Because You Watched\"", "\"Pick a title", "\"This title\"",
            "\"Like this title\"", "\"Dislike this title\"", "\"Same series\"", "\"Directed by"
        ).forEach { literal ->
            assertFalse("hardcoded BYW English left in panel: $literal", panel.contains(literal))
        }
        listOf(
            "showActionMenu", "byw_not_interested", "byw_more_picks", "byw_first_picks",
            "HiddenTitles.hide", "LibraryAdds", "snapshotFlow { LibraryAdds.revision }",
            "byw_talkback_play", "byw_talkback_details", "byw_talkback_in_list",
            "setOnLongClickListener"
        ).forEach { needle ->
            assertTrue("panel missing $needle", panel.contains(needle))
        }
        assertTrue(
            "structured reason renderer must localize guest starring",
            source("com/kennyb1201/kbstream/data/tmdb/RecommendationBlend.kt")
                .contains("byw_reason_guest_starring")
        )
        val layouts = listOf("activity_player.xml", "activity_mpv_player.xml", "activity_external_player.xml")
        layouts.forEach { layout ->
            val text = sourceRoot.parentFile!!.resolve("res/layout/$layout").readText()
            assertFalse("$layout still hardcodes the kicker", text.contains("BECAUSE YOU WATCHED"))
            assertFalse("$layout still hardcodes the hint", text.contains("Pick a title"))
            assertTrue("$layout must use the localized kicker", text.contains("@string/byw_kicker"))
            assertTrue("$layout must use the localized hint", text.contains("@string/byw_hint"))
        }
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt").forEach { file ->
            val text = source("com/kennyb1201/kbstream/ui/player/$file")
            listOf("byw warm started", "byw warm ready", "byw warm consumed", "byw warm discarded")
                .forEach { trace -> assertTrue("$file missing trace: $trace", text.contains(trace)) }
            assertTrue("$file must use warm plan identity", text.contains("bywIdentityToken("))
        }
        assertFalse(
            "external engine has no position tick and gets no warm",
            source("com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt").contains("byw warm started")
        )
    }

    private fun pick(id: Int) = BywPick(
        tmdbId = id,
        type = "movie",
        name = "Title $id",
        posterUrl = null,
        backdropUrl = null,
        logoUrl = null,
        overview = null
    )

    private fun blendPick(id: Int) = BlendPick(
        tmdbId = id,
        type = "movie",
        name = "Title $id",
        posterPath = null
    )

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("main source root not found")
    }

    private fun findResRoot(): File = findSourceRoot().parentFile!!.resolve("res")
}
