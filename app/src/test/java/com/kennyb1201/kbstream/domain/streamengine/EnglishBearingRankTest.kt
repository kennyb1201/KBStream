package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * English-bearing copies rank above foreign-only ones (spec 2026-12-08).
 *
 * Field report: PAW Patrol's source list led with `WEB-DL MKV DUBBED`
 * (`DUBBED/PL`, TorBox) above a row reading
 * `[Hindi (DD5.1) & English] Dual Audio`. Both were sunk as foreign dubs, and
 * inside the sunk class a Polish-only copy can win on debrid/instant/score - so
 * the list's head carried no English while its second row did.
 *
 * The rule: the foreign-dub sink exempts a copy that DECLARES English, and that
 * exemption lives in [StreamRanker.isKnownBadStream], the one predicate the
 * picker, autoplay, binge promotion and add-on reorder all read. The hardsub,
 * CAM, 3D and nuked sinks keep every row, English declaration or not.
 *
 * The photo's own rows are pinned here verbatim.
 */
class EnglishBearingRankTest {

    private fun stream(
        title: String,
        url: String? = null,
        name: String? = null,
        infoHash: String? = null,
        bingeGroup: String? = null
    ) = Stream(
        name = name,
        title = title,
        url = url,
        infoHash = infoHash,
        behaviorHints = bingeGroup?.let { StreamBehaviorHints(bingeGroup = it) }
    )

    private fun order(vararg rows: Stream): List<Stream> = StreamRanker.rank(rows.toList(), preferredLanguage = "en")

    /** The photo's two rows, as the add-on sent them. */
    private val polishOnly = stream(
        "NaN WEB-DL MKV DUBBED 482.42 MB",
        url = "https://store-1.torbox.app/download/pl.mkv",
        name = "TorBox"
    )
    private val hindiEnglishDual = stream(
        "PAW Patrol: The Dino Movie (2026) WEB-DL " +
            "[Hindi (DD5.1) & English] Dual Audio 1080p 3.1 GB",
        url = "https://hubdrive.example/paw.mkv",
        name = "HDHub4u HubDrive"
    )

    // ── 1. the reported pair ───────────────────────────────────────────────

    @Test
    fun `the Hindi-and-English dual leads the Polish-only dub`() {
        val polishLine = StreamRanker.explain(polishOnly, preferredLanguage = "en")
        val dualLine = StreamRanker.explain(hindiEnglishDual, preferredLanguage = "en")
        assertTrue("the Polish-only dub is still sunk: $polishLine", polishLine.contains("known-bad"))
        assertFalse("the dual declares English, so it is honest: $dualLine", dualLine.contains("known-bad"))
        assertTrue("and the exemption is named: $dualLine", dualLine.contains("english-bearing"))
        assertEquals(
            "the class decides, whatever the debrid/instant bonuses say",
            listOf(hindiEnglishDual, polishOnly),
            order(polishOnly, hindiEnglishDual)
        )
    }

    // ── 2. a language tag versus a dual-audio declaration ──────────────────

    @Test
    fun `a dual-audio row with no language names still leads a POL row`() {
        val pol = stream(
            "Some Film 2024 1080p WEB-DL POL 4 GB",
            url = "https://host/pl.mkv"
        )
        val dual = stream(
            "Some Film 2024 720p WEB-DL Dual Audio 4 GB",
            url = "https://host/dual.mkv"
        )
        assertTrue(StreamRanker.explain(pol, preferredLanguage = "en").contains("known-bad"))
        assertFalse(StreamRanker.explain(dual, preferredLanguage = "en").contains("known-bad"))
        assertEquals(
            "a 720p honest copy beats a 1080p foreign-only one",
            listOf(dual, pol),
            order(pol, dual)
        )
    }

    // ── 3. a bare `en` in prose is not a declaration ───────────────────────

    @Test
    fun `a foreign row with en in its prose is still sunk`() {
        val prose = stream(
            "Some Film 2024 1080p WEB-DL POL en el camino 4 GB",
            url = "https://host/pl.mkv"
        )
        val line = StreamRanker.explain(prose, preferredLanguage = "en")
        assertTrue("a preposition is not an audio declaration: $line", line.contains("known-bad"))
        assertFalse(line.contains("english-bearing"))
        // A preposition declares nothing, in either case, with no language list
        // around it: it is only ever worth the loose +10 nudge.
        assertFalse(
            StreamRanker.declaresEnglishAudio("Some Film 2024 POL en el camino")
        )
        assertFalse(
            StreamRanker.declaresEnglishAudio("Some Film 2024 POL En el camino")
        )
    }

    @Test
    fun `en inside a language list does declare English`() {
        listOf(
            "[Hindi & EN]",
            "EN/PL",
            "PL+EN",
            "EN,PL",
            "[EN]"
        ).forEach { tag ->
            assertTrue(
                "$tag is a language list, so it declares English",
                StreamRanker.declaresEnglishAudio("Some Film 2024 1080p $tag")
            )
        }
    }

    // ── 4. the other sinks are untouched ───────────────────────────────────

    @Test
    fun `an English-declaring CAM or hardsub is still sunk`() {
        val cam = stream("Some Film 2024 1080p CAM english 1 GB", url = "https://host/cam.mkv")
        val burned = stream(
            "Some Film 2024 1080p WEB-DL HARDCODED english 2 GB",
            url = "https://host/hc.mkv"
        )
        listOf("CAM" to cam, "HARDCODED" to burned).forEach { (what, row) ->
            val line = StreamRanker.explain(row, preferredLanguage = "en")
            assertTrue("$what is not a dub, and English does not save it: $line", line.contains("known-bad"))
        }
        val honest = stream("Some Film 2024 480p WEB-DL", url = "https://host/ok.mkv")
        assertEquals(listOf(honest, cam), order(cam, honest))
        assertEquals(listOf(honest, burned), order(burned, honest))
    }

    // ── 5. all-foreign is still a ranking ──────────────────────────────────

    @Test
    fun `when every row is foreign the best one still heads the list`() {
        val pol = stream("Some Film 2024 720p WEB-DL POL 3 GB", url = "https://host/pl.mkv")
        val rus = stream("Some Film 2024 1080p WEB-DL RUS 3 GB", url = "https://host/ru.mkv")
        val rows = order(pol, rus)
        assertEquals("nothing is dropped", 2, rows.size)
        assertEquals("the better foreign copy still heads it", listOf(rus, pol), rows)
    }

    // ── 6. no new tier between two honest rows ─────────────────────────────

    @Test
    fun `an unlabeled honest row and an English-bearing dual share the honest tier`() {
        val plain = stream("Some Film 2024 1080p WEB-DL", url = "https://host/a.mkv")
        val dual = stream("Some Film 2024 1080p WEB-DL Dual Audio", url = "https://host/b.mkv")
        assertFalse(StreamRanker.explain(plain, preferredLanguage = "en").contains("known-bad"))
        assertFalse(StreamRanker.explain(dual, preferredLanguage = "en").contains("known-bad"))
        // Both are still honest (neither is known-bad). Since 6918 F3 they are
        // not the same language tier: a dual-audio row counts as English-bearing
        // (dub) and a row that says nothing counts as silent, so the dub heads
        // the list. The score rules decide only inside a tier.
        assertEquals(
            "the English-bearing dual is the better tier, not a tie",
            listOf(dual, plain),
            order(plain, dual)
        )
    }

    // ── 7. the promotions cannot lift a foreign row over an English one ────

    @Test
    fun `binge identity cannot promote a foreign-only row over an English one`() {
        val foreign = stream(
            "Paw Patrol S03E15 1080p WEB-DL POL 3 GB",
            url = "https://host/pl.mkv",
            bingeGroup = "mybingegroup"
        )
        val english = stream(
            "Paw Patrol S03E15 720p WEB-DL Dual Audio 3 GB",
            url = "https://host/en.mkv"
        )
        val picked = EpisodeMatch.autoplayPick(
            streams = listOf(foreign, english),
            season = 3,
            episode = 15,
            preferBinge = { it === foreign }
        )
        assertEquals("the identity cannot cross the class", english, picked)
    }

    @Test
    fun `addon preference cannot lift a foreign-only row over an English one`() {
        val foreign = stream("Some Film 2024 1080p WEB-DL POL", url = "https://host/pl.mkv")
        val english = stream("Some Film 2024 1080p WEB-DL Dual Audio", url = "https://host/en.mkv")
        val reordered = SourceAddonPreference.ordered(
            streams = listOf(foreign, english),
            addonOf = { row -> if (row === foreign) "PolAddon" else "EnAddon" },
            // The foreign row's add-on has worked before, the English one's has
            // failed: exactly the record that used to reorder a dub to the top.
            outcomes = SourceAddonPreference.Outcomes(
                worked = setOf("PolAddon"),
                failed = setOf("EnAddon")
            ),
            preferredLanguage = "en"
        )
        assertEquals(listOf(english, foreign), reordered)
    }

    // ── The movie path: an unranked list still cannot lead with a dub ──────

    @Test
    fun `a movie with no episode still prefers the honest row`() {
        val foreign = stream("PAW Patrol The Dino Movie DUBBED", url = "https://host/pl.mkv")
        val english = stream(
            "PAW Patrol The Dino Movie [Hindi & English] Dual Audio",
            url = "https://host/en.mkv"
        )
        val picked = EpisodeMatch.autoplayPick(
            streams = listOf(foreign, english),
            season = null,
            episode = null
        )
        assertNotNull("the picker's movie path must pick", picked)
        assertEquals(english, picked)
    }

    // ── The ceiling cannot cross into the sink ─────────────────────────────

    @Test
    fun `the autoplay ceiling does not drop to a foreign row under it`() {
        val tallEnglish = stream("Some Film 2024 2160p WEB-DL Dual Audio", url = "https://host/4k.mkv")
        val shortForeign = stream("Some Film 2024 1080p WEB-DL POL", url = "https://host/pl.mkv")
        val cap = AutoPlayQuality.CAP_1080
        val pick = EpisodeMatch.autoplayPick(
            listOf(tallEnglish, shortForeign),
            season = null,
            episode = null
        )
        assertEquals("the ceiling check runs on the tall honest head", tallEnglish, pick)
        assertEquals(
            "no honest copy fits the cap, so autoplay starts nothing and the picker opens",
            null,
            AutoPlayQuality.cappedPick(
                pick = pick,
                candidates = listOf(tallEnglish, shortForeign),
                season = null,
                episode = null,
                runtimeMinutes = null,
                cap = cap
            )
        )
    }

    @Test
    fun `an all-foreign set still starts the best of them under a ceiling`() {
        val foreign = stream("Some Film 2024 480p WEB-DL POL", url = "https://host/pl.mkv")
        val pick = EpisodeMatch.autoplayPick(listOf(foreign), season = null, episode = null)
        assertEquals(foreign, pick)
        assertEquals(
            "a title with only foreign sources still plays",
            foreign,
            AutoPlayQuality.cappedPick(
                pick = pick,
                candidates = listOf(foreign),
                season = null,
                episode = null,
                runtimeMinutes = null,
                cap = AutoPlayQuality.CAP_1080
            )
        )
    }
}
