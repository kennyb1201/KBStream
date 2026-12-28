package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MPV's automatic subtitle pick ranks the language matches by KIND before
 * first-wins, mirroring the ExoPlayer engine.
 *
 * Reported (field, 2026-10-15): forced subtitles auto-selected over
 * SDH/regular "sometimes" on MPV. The "sometimes" was the file's track order -
 * the old pick was a bare `firstOrNull { LanguageMatch.matches(...) }`, so a
 * forced-first English list got forced subtitles even when an SDH or regular
 * track sat later. MPV's `Track` carries no forced flag, so kind is read from
 * the title through [SubtitleKindRules], the same detection the ExoPlayer SDH
 * bucket uses.
 *
 * The ranking lives in [MpvPlayerView]'s companion as pure functions, so the
 * behavior is pinned directly rather than by reading the source (this engine
 * has no unit harness); the wiring into [MpvPlayerView.selectSubtitleLanguage]
 * is pinned by source, as the repo's other MPV contracts do.
 *
 * Spec 2026-11-29 added the codec split: kind alone let a PGS bitmap win its
 * bucket (an SDH-titled PGS read as SDH, an untitled one as regular), so a fresh
 * title armed the bitmap over the text track beside it. The rank is now the same
 * four scans ExoPlayer's step 1 runs - text SDH, text regular, bitmap SDH,
 * bitmap regular - with `Track.codec` as the classifier and the old first-wins
 * fallback untouched.
 */
class MpvSubtitleKindRankingTest {

    // ── the scenarios from the report ──────────────────────────────────────

    @Test
    fun `a forced-first file lands on regular by default and SDH under prefer-SDH`() {
        val matches = listOf(
            track(title = "English (Forced)"),
            track(title = "English SDH"),
            track(title = "English")
        )
        assertEquals(
            "default ruling 1: prefer regular",
            matches[2],
            MpvPlayerView.rankedSubtitleMatch(matches)
        )
        assertEquals(
            "prefer-SDH opts the SDH track in",
            matches[1],
            MpvPlayerView.rankedSubtitleMatch(
                matches,
                com.kennyb1201.kbstream.data.player.HearingPreferenceRules.PREFER_SDH
            )
        )
    }

    @Test
    fun `a forced track loses to a plain regular track`() {
        val matches = listOf(track(title = "English (Forced)"), track(title = "English"))
        assertEquals(matches[1], MpvPlayerView.rankedSubtitleMatch(matches))
    }

    @Test
    fun `a forced track alone is still chosen, so the fallback survives`() {
        val matches = listOf(track(title = "English (Forced)"))
        assertEquals(matches[0], MpvPlayerView.rankedSubtitleMatch(matches))
    }

    @Test
    fun `an untitled track outranks a forced one, since it reads as regular`() {
        val matches = listOf(track(title = null), track(title = "Forced"))
        assertEquals(matches[0], MpvPlayerView.rankedSubtitleMatch(matches))
    }

    @Test
    fun `a title with no kind keeps first-wins, as before`() {
        val matches = listOf(track(title = "English"), track(title = "English 2"))
        assertEquals(
            "no SDH and no forced evidence, so the first match is kept",
            matches[0],
            MpvPlayerView.rankedSubtitleMatch(matches)
        )
    }

    // ── the classifiers ────────────────────────────────────────────────────

    @Test
    fun `SDH is read off the track's own title`() {
        listOf("SDH", "English SDH", "English (HI)", "English CC", "Hearing Impaired").forEach {
            assertTrue(
                "a track titled \"$it\" is SDH",
                MpvPlayerView.isSdhTitle(track(title = it))
            )
        }
        assertFalse(MpvPlayerView.isSdhTitle(track(title = "English")))
        assertFalse(MpvPlayerView.isSdhTitle(track(title = null)))
    }

    @Test
    fun `a forced or signs title is not regular, and neither is SDH`() {
        listOf("Forced", "English (Forced)", "Signs", "Signs & Songs", "Foreign Parts").forEach {
            assertFalse(
                "a track titled \"$it\" is forced, not regular",
                MpvPlayerView.isRegularTitle(track(title = it))
            )
        }
        assertFalse(MpvPlayerView.isRegularTitle(track(title = "English SDH")))
        assertTrue(
            "a plain title is regular",
            MpvPlayerView.isRegularTitle(track(title = "English"))
        )
        assertTrue(
            "an untitled track reads as regular, like the Exo untagged bucket",
            MpvPlayerView.isRegularTitle(track(title = null))
        )
    }

    @Test
    fun `a commentary or machine-translated track is not a regular pick`() {
        // Neither is the film's own dialogue as translated, and both used to
        // read as "regular" - so a commentary or MT track listed first beat the
        // plain full translation beside it in the same language.
        listOf(
            "English Commentary",
            "Commentary with the director",
            "English (Machine Translated)",
            "English MT"
        ).forEach {
            assertFalse(
                "a track titled \"$it\" is not the film's own translation",
                MpvPlayerView.isRegularTitle(track(title = it))
            )
        }
        assertTrue(
            "the plain translation beside them is still the regular pick",
            MpvPlayerView.isRegularTitle(track(title = "English"))
        )
    }

    @Test
    fun `a commentary track loses to the plain translation beside it`() {
        val matches = listOf(track(title = "English Commentary"), track(title = "English"))
        assertEquals(matches[1], MpvPlayerView.rankedSubtitleMatch(matches))
    }

    @Test
    fun `a commentary track alone still falls back to the first match`() {
        // The ranking reorders, it never drops: a file whose only English track
        // is a commentary still gets it.
        val matches = listOf(track(title = "English Commentary"))
        assertEquals(matches[0], MpvPlayerView.rankedSubtitleMatch(matches))
    }

    @Test
    fun `no matches means no pick`() {
        assertNull(MpvPlayerView.rankedSubtitleMatch(emptyList()))
    }

    // ── the wiring into the automatic pick ─────────────────────────────────

    @Test
    fun `the automatic pick ranks the language matches instead of taking the first`() {
        val body = functionBody(source(), "fun selectSubtitleLanguage(language: String): Boolean {")
        assertTrue(
            "language is still the gate before kind",
            body.contains("subtitleTracks().filter { LanguageMatch.matches(language, it.language) }")
        )
        assertTrue(
            "and the gated matches are ranked by kind before one is picked",
            body.contains("rankedSubtitleMatch(") &&
                body.contains("AppPreferences.getHearingPreference(context)")
        )
        assertFalse(
            "the old bare first-wins must be gone",
            body.contains("firstOrNull { LanguageMatch.matches(language, it.language) }")
        )
    }

    @Test
    fun `the ranked order comes from the shared parity table (G5)`() {
        val companion = source()
            .substringAfter(
                "fun rankedSubtitleMatch(\n            matches: List<Track>,\n            preferredLanguage: String,"
            )
            .substringBefore("const val MPV_LIBRARY")
        assertTrue(companion.contains("SubtitleRankingTable.rankKey("))
        assertTrue(companion.contains("forced = track.forced"))
        assertTrue(companion.contains("bitmap = isBitmapCodec(track)"))
        assertTrue(companion.contains("preference = hearingPreference"))
        assertTrue(companion.contains("minWithOrNull"))
        assertFalse(companion.contains("firstOrNull { isSdhTitle"))
    }

    @Test
    fun `the auto-pick log carries the codec, so the field can check the set`() {
        val body = functionBody(source(), "fun selectSubtitleLanguage(language: String): Boolean {")
        assertTrue(
            "a picked bitmap is only debuggable from the paste if the line says " +
                "which codec it was",
            body.contains("\"codec=\${match.codec ?: \"unknown\"} \"")
        )
    }

    // ── the codec split (spec 2026-11-29) ─────────────────────────────────

    @Test
    fun `a PGS track does not outrank the text track beside it`() {
        // The reported bug, fresh title: one EN PGS early in the list and the EN
        // text tracks later. Kind-only rank picked the bitmap.
        val matches = listOf(
            track(title = "English", codec = "hdmv_pgs_subtitle"),
            track(title = "English", codec = "subrip")
        )
        assertEquals(
            "the text track must win even though the bitmap came first",
            matches[1],
            MpvPlayerView.rankedSubtitleMatch(matches)
        )
    }

    @Test
    fun `an SDH bitmap loses to a regular text track`() {
        // Kind alone reads the PGS as SDH and gives it the first scan; the codec
        // split must beat that.
        val matches = listOf(
            track(title = "English SDH", codec = "hdmv_pgs_subtitle"),
            track(title = "English", codec = "subrip")
        )
        assertEquals(matches[1], MpvPlayerView.rankedSubtitleMatch(matches))
    }

    @Test
    fun `a bitmap-only language still plays the bitmap`() {
        // Fail-soft: demotion never drops the file's only subtitle, and the SDH
        // bitmap still outranks the regular one in its own half.
        val only = listOf(track(title = "English", codec = "hdmv_pgs_subtitle"))
        assertEquals(only[0], MpvPlayerView.rankedSubtitleMatch(only))

        val both = listOf(
            track(title = "English", codec = "hdmv_pgs_subtitle"),
            track(title = "English SDH", codec = "hdmv_pgs_subtitle")
        )
        assertEquals(
            "default prefer regular keeps the regular bitmap ahead of the SDH one",
            both[0],
            MpvPlayerView.rankedSubtitleMatch(both)
        )
        assertEquals(
            "prefer-SDH picks the SDH bitmap",
            both[1],
            MpvPlayerView.rankedSubtitleMatch(
                both,
                com.kennyb1201.kbstream.data.player.HearingPreferenceRules.PREFER_SDH
            )
        )
    }

    @Test
    fun `VobSub and DVB are bitmaps the same way`() {
        listOf("dvd_subtitle", "dvb_subtitle").forEach { codec ->
            val matches = listOf(
                track(title = "English", codec = codec),
                track(title = "English", codec = "subrip")
            )
            assertEquals(
                "$codec is an image, so the text track beside it wins",
                matches[1],
                MpvPlayerView.rankedSubtitleMatch(matches)
            )
        }
    }

    @Test
    fun `an unnamed codec reads as text, never as a bitmap`() {
        val matches = listOf(
            track(title = "English", codec = null),
            track(title = "English", codec = "hdmv_pgs_subtitle")
        )
        assertEquals(
            "a track mpv does not name is indistinguishable from text - demoting " +
                "it could hide the file's only subtitle",
            matches[0],
            MpvPlayerView.rankedSubtitleMatch(matches)
        )
    }

    @Test
    fun `the classifier names the three bitmap codecs and nothing else`() {
        listOf("hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle", "HDMV_PGS_SUBTITLE")
            .forEach { codec ->
                assertTrue(
                    "$codec is a bitmap subtitle codec",
                    MpvPlayerView.isBitmapCodec(track(codec = codec))
                )
            }
        listOf("subrip", "ass", "ssa", "mov_text", "webvtt", null, "").forEach { codec ->
            assertFalse(
                "${codec ?: "null"} is not a bitmap codec, so it competes as text",
                MpvPlayerView.isBitmapCodec(track(codec = codec))
            )
        }
    }

    @Test
    fun `the blank-language and explicit-pick paths are untouched`() {
        val body = functionBody(source(), "fun selectSubtitleLanguage(language: String): Boolean {")
        assertTrue(
            "blank hands the choice back to mpv",
            body.contains("MpvBackend.setPropertyString(\"sid\", \"auto\")")
        )
        assertTrue(
            "and no match still turns subtitles off",
            body.contains("clearSubtitles()")
        )
        val explicit = functionBody(source(), "fun selectSubtitleTrack(id: Int) {")
        assertTrue(
            "an explicit pick is direct, with no ranking",
            explicit.contains("MpvBackend.setPropertyInt(\"sid\", id)") &&
                !explicit.contains("rankedSubtitleMatch")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun track(
        language: String? = "en",
        title: String? = null,
        id: Int = 0,
        codec: String? = "subrip"
    ) = MpvPlayerView.Track(
        id = id,
        type = "sub",
        language = language,
        title = title,
        codec = codec,
        channels = null,
        selected = false
    )

    private val cachedSource: String by lazy { read(MPV_VIEW) }

    private fun source(): String = cachedSource

    private fun read(relative: String): String {
        val file = File(sourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /**
     * The text of the declaration whose signature contains [signature], from
     * that name to the next line indented no deeper - which is the declaration
     * after it, whether the body is a block or an expression.
     */
    private fun functionBody(src: String, signature: String): String {
        val start = src.indexOf(signature)
        assertTrue("source missing: $signature", start >= 0)
        val indent = start - (src.lastIndexOf('\n', start) + 1)
        val rest = src.substring(start)
        val end = Regex("\n {0,$indent}\\S").find(rest)?.range?.first ?: rest.length
        return rest.substring(0, end)
    }

    private fun sourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val MPV_VIEW = "com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt"
    }
}
