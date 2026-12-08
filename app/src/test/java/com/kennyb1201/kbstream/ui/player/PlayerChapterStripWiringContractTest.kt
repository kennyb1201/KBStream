package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The player overlay's chapter strip and actor band, pinned at the wiring
 * (spec 2026-11-30, Fix A and Fix B).
 *
 * The behaviour is driven in [PlayerOverlayInputContractTest]; what cannot be
 * driven from there is PLACEMENT - that both engines report the row's visibility
 * to the shared chrome, that the taps are re-attached by the same function that
 * shows the row, that the Exo read's once-per-URL guard is written only after a
 * read answered, and that MPV's late chapter list and native step are wired at
 * all. Each of those is one of the ways the two bugs lived, so each is asserted
 * here as a sequence rather than a string that merely exists.
 */
class PlayerChapterStripWiringContractTest {

    private val chrome = squashed("PlayerChrome.kt")
    private val native = squashed("NativePlayerActivity.kt")
    private val mpv = squashed("MpvPlayerActivity.kt")
    private val mpvView = squashed("MpvPlayerView.kt")
    private val rowXml = readRes("layout/player_chapter_row.xml")

    // ── Fix A: one population path, one listener ─────────────────────────

    @Test
    fun `the cast callback is required, so no host can draw a dead band`() {
        assertFalse(
            "the optional cast interface is what let the Exo engine draw chips it " +
                "could not route; it must be gone",
            chrome.contains("interface PlayerChromeCastHost")
        )
        assertTrue(
            "the callback now lives on the required host interface",
            chrome.contains("fun onChromeCastPressed(member: PlayerCastMember)")
        )
        assertTrue(
            "both engines implement that interface",
            native.contains("class NativePlayerActivity : ComponentActivity(), PlayerChromeHost") &&
                mpv.contains("class MpvPlayerActivity : ComponentActivity(), PlayerChromeHost")
        )
        assertTrue(
            "and the Exo engine answers a tap by leaving for the actor page",
            native.contains(
                "override fun onChromeCastPressed(member: PlayerCastMember) = navigateToActor(member)"
            )
        )
        assertTrue(
            "the band never draws a tile without a listener",
            chrome.contains("itemView.setOnClickListener { host.onChromeCastPressed(member) }")
        )
        assertFalse(
            "and the optional-host cast of the old code is gone with the interface",
            chrome.contains("val castHost = host as? PlayerChromeCastHost")
        )
    }

    @Test
    fun `the legacy onCreate band is gone and setup binds through the chrome`() {
        assertFalse(
            "the legacy population in onCreate is what the first-frame repaint wiped",
            native.contains("Populate cast row")
        )
        assertFalse(
            "and its listener went with it - the shared bindCast owns the tap now",
            native.contains("itemView.setOnClickListener {")
        )
        assertTrue(
            "the Exo engine binds the band from setup through the cast-only entry " +
                "point - after the cast is parsed, because the setup paint itself " +
                "runs before that parse, and a refreshTitle there would re-issue " +
                "the logo load the pass may not cancel",
            native.contains("chrome?.refreshCastBand()") &&
                native.indexOf("castMembers = (0 until arr.length())") <
                native.indexOf("chrome?.refreshCastBand()") &&
                !native.contains("updateHeaderInfo() chrome?.refreshTitle(")
        )
        assertTrue(
            "and the chrome has that entry point, binding cast and nothing else",
            chrome.contains("fun refreshCastBand() { bindCast(host.chromeTitleInfo().cast) }")
        )
        assertTrue(
            "the actor ticket is still written to disk before the activity finishes",
            native.contains("ActorHandoff.persist(") &&
                native.contains("putExtra(\"player_result_action\", \"navigate_actor\")")
        )
    }

    // ── Fix B: reachability ──────────────────────────────────────────────

    @Test
    fun `both engines report the strip's visibility to the one focus graph`() {
        assertTrue(
            "the chrome owns the strip's D-pad links",
            chrome.contains("fun setChapterStripVisible(visible: Boolean)")
        )
        assertTrue(
            "Exo reports it from the same function that shows the row",
            native.contains("chrome?.setChapterStripVisible(visible)")
        )
        assertTrue(
            "MPV reports it from its own show/hide gate",
            mpv.contains("chrome?.setChapterStripVisible(hasChapters)")
        )
        assertTrue(
            "and a cleared file takes the strip out of the graph too",
            mpv.contains("chrome?.setChapterStripVisible(false)")
        )
        assertTrue(
            "the strip's buttons join the controls that hold the bar open",
            chrome.contains("if (chapterStripVisible) chapterPrev() else null") &&
                chrome.contains("if (chapterStripVisible) chapterNext() else null")
        )
        assertTrue(
            "every show() re-asserts the strip's links after re-pointing the bar's",
            chrome.indexOf("applyFocusUpTarget()") < chrome.indexOf("applyChapterFocusLinks()") ||
                chrome.contains("applyFocusUpTarget() applyChapterFocusLinks()")
        )
    }

    @Test
    fun `the focus links are written on the strip, and restored when it goes`() {
        val links = chrome.substringAfter("private fun applyChapterFocusLinks()")
            .substringBefore("private fun keepVisible")

        assertTrue("DOWN from the bar lands on PREV", links.contains("seekBar?.nextFocusDownId = R.id.chapter_prev"))
        assertTrue("UP from either button returns to the bar", links.contains("prev.nextFocusUpId = R.id.chrome_seekbar") && links.contains("next.nextFocusUpId = R.id.chrome_seekbar"))
        assertTrue("DOWN from either button lands on play/pause", links.contains("prev.nextFocusDownId = R.id.chrome_btn_play_pause") && links.contains("next.nextFocusDownId = R.id.chrome_btn_play_pause"))
        assertTrue(
            "and with the strip hidden the bar points back at play/pause",
            links.contains("seekBar?.nextFocusDownId = R.id.chrome_btn_play_pause")
        )
        assertFalse(
            "no focus STEAL: the strip appearing must not move focus onto itself",
            chrome.contains("chapterPrev()?.requestFocus()")
        )
        assertFalse(
            "left/right stay the platform's neighbour search, not hand-written links",
            rowXml.contains("nextFocusLeft") || rowXml.contains("nextFocusRight") ||
                links.contains("nextFocusLeft") || links.contains("nextFocusRight")
        )
    }

    @Test
    fun `the taps are re-attached whenever the row is shown`() {
        assertTrue(
            "Exo re-attaches from the visibility gate",
            native.contains("if (visible) wireChapterButtons()")
        )
        assertTrue(
            "MPV re-attaches from its own gate",
            mpv.contains("if (hasChapters) wireChapterButtons()")
        )
        listOf(native, mpv).forEach { source ->
            assertTrue(
                "and both keep the inflation-time wiring through the same helper",
                source.contains("chapterNow = chapterStrip.findViewById(R.id.chapter_now) " +
                    "wireChapterButtons()")
            )
            assertTrue(
                "the helper attaches both presses",
                source.contains("prev.setOnClickListener { stepToChapter(-1) }") &&
                    source.contains("next.setOnClickListener { stepToChapter(1) }")
            )
        }
        assertTrue(
            "the hold listener composes with the engine's own focus listener rather " +
                "than replacing it - the pill's focus accent is that listener's",
            chrome.contains("val existing = control.onFocusChangeListener") &&
                chrome.contains("existing?.onFocusChange(control, focused)")
        )
    }

    // ── Fix B: population ────────────────────────────────────────────────

    @Test
    fun `the Exo read retries until it answers`() {
        val body = native.substringAfter("private fun startChapterRead()")
            .substringBefore("private fun wireChapterButtons()")

        assertFalse(
            "the once-per-URL guard must not close before the read - that ordering is " +
                "what hid the strip for a whole session after one flaky ranged request",
            body.contains(
                "chaptersReadFor = url chapterMarks = emptyList() applyChapterStrip() " +
                    "if (isLiveChannel"
            )
        )
        assertTrue(
            "a successful read is what remembers the URL",
            body.contains("if (marks != null) chaptersReadFor = readUrl")
        )
        assertTrue(
            "a refused source is still remembered, because no retry could ever help",
            body.contains("chaptersReadFor = url")
        )
        assertTrue(
            "and an in-flight read cannot be started twice",
            body.contains("chapterReadInFlightFor == url") &&
                body.contains("chapterReadInFlightFor = null")
        )
        assertTrue(
            "the outcome is logged, so an empty strip is diagnosable",
            body.contains("\"PLAYER_CHAPTERS\"")
        )
    }

    @Test
    fun `MPV re-reads a late chapter list and can still step mpv's own`() {
        val trackList = mpv.substringAfter("private fun onTrackListChanged()")
            .substringBefore("private fun applyRememberedTracks()")

        assertTrue(
            "the track-list callback re-runs the chapter sync while the marks are incomplete",
            // Not only while they are EMPTY (spec 2026-12-08, F6): a first read
            // that caught the list mid-arrival used to make one mark of twelve
            // final for the session.
            trackList.contains("if (chapterMarks.size < nativeChapterCount || chapterMarks.isEmpty()) syncChapters()")
        )
        assertTrue(
            "and that re-run happens before the audio-only early returns",
            trackList.indexOf("syncChapters()") < trackList.indexOf("audioSelectionWaitingForTracks")
        )
        assertTrue(
            "the visibility gate counts mpv's own chapter count, not only the marks",
            mpv.contains("chapterMarks.isNotEmpty() || nativeChapterCount > 0")
        )
        assertTrue(
            "and an empty mark list with a known count steps mpv instead of no-op'ing",
            mpv.contains("surface?.addChapter(direction)")
        )
        assertTrue(
            "the count is read from mpv's own property",
            mpvView.contains("fun readChapterCount(): Int") &&
                mpvView.contains("getPropertyIntOrNull(\"chapters\")")
        )
        assertTrue(
            "and the read says why it is empty, on the shared log tag",
            mpvView.contains("\"PLAYER_CHAPTERS\"") &&
                mpvView.contains("`chapters` property missing") &&
                mpvView.contains("mpv reports 0 chapters")
        )
    }

    @Test
    fun `the strip's XML is unchanged`() {
        assertTrue(
            "the row is still GONE until the engine has chapters",
            rowXml.contains("android:id=\"@+id/chapter_row\"") &&
                rowXml.contains("android:visibility=\"gone\"")
        )
        assertTrue(
            "both buttons stay focusable from the D-pad",
            "android:focusable=\"true\"".toRegex().findAll(rowXml).count() == 2 &&
                "android:focusableInTouchMode=\"true\"".toRegex().findAll(rowXml).count() == 2
        )
        assertFalse(
            "and no nextFocus* was hand-written into the row",
            rowXml.contains("nextFocus")
        )
    }

    // ── plumbing ─────────────────────────────────────────────────────────

    private fun read(fileName: String): String =
        readUnder("java/com/kennyb1201/kbstream/ui/player/$fileName")

    private fun squashed(fileName: String): String =
        read(fileName).replace(Regex("\\s+"), " ").trim()

    private fun readRes(relative: String): String = readUnder("res/$relative")

    private fun readUnder(relative: String): String {
        val file = File(findMainRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
