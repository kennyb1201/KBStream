package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chapter marker wiring, which the screen itself cannot assert without a
 * device.
 *
 * Both engines feed the shared bar now (spec 2026-11-29): libmpv reports a
 * file's chapters through its property interface, and the Exo engine reads them
 * from the container itself (`ContainerChapters` + `ChapterReader`), because
 * media3 still exposes no chapter list. Everything here is something that fails
 * SILENTLY on a TV - a stack that reads no chapters, a strip that shows itself
 * on a file with none, a button that seeks nothing, marks that land before the
 * duration and never paint - which is why it is pinned by reading the source,
 * the same approach the repo's other player contracts take.
 *
 * The parsers themselves are tested against hand-built containers
 * (`ChapterReaderTest`); this file pins the wiring around them.
 */
class ChapterSeekBarWiringContractTest {

    private fun read(relative: String): String {
        val file = File(sourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun layout(relative: String): String {
        val file = File(resRoot(), relative)
        assertTrue("layout missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `a file with no chapters reads as an empty list, not a crash`() {
        val view = read(MPV_VIEW)
        // The absent and zero cases are separate branches since spec 2026-11-30
        // (F2.2.4): each says WHY it is empty, because an undiagnosable empty
        // strip is what the field report could not explain. Both still answer an
        // empty list rather than an error.
        assertTrue(
            "a missing `chapters` property must mean no markers, and say so",
            view.contains("val count = getPropertyIntOrNull(\"chapters\")") &&
                view.contains("`chapters` property missing")
        )
        assertTrue(
            "and a zero count must too",
            view.contains("if (count <= 0) {") && view.contains("mpv reports 0 chapters")
        )
        assertTrue(
            "each chapter's time is read through mpv's indexed path, in seconds",
            view.contains("getPropertyDoubleOrNull(\"chapter-list/\$index/time\")")
        )
    }

    @Test
    fun `the chapter strip is hidden whenever the file has no chapters`() {
        val activity = read(MPV_ACTIVITY)
        assertTrue(
            "the strip must be driven by what the file reports, not by a manual flag - " +
                "and since spec 2026-11-30 (F2.2.2) mpv's own chapter count counts too, " +
                "because the mark list can be empty while the count is already known",
            activity.contains("val hasChapters = chapterMarks.isNotEmpty() || nativeChapterCount > 0") &&
                activity.contains("chapterRow?.visibility = if (hasChapters) View.VISIBLE else View.GONE")
        )
        assertTrue(
            "chapters arrive with the file, so they are read on file-loaded",
            activity.contains("syncChapters()")
        )
    }

    @Test
    fun `prev and next resolve through the shared mark rule, on both engines`() {
        // spec 2026-11-29 (MPV PREV parity): `add chapter -1` jumps to the
        // previous chapter's start however deep the playhead is, so a press 20
        // minutes into a chapter skipped the rest of it. The strip now resolves
        // the press through the same rule Exo uses instead of stepping mpv's
        // chapter - the view's own chapter-step API is left in place, uncalled
        // from here.
        val view = read(MPV_VIEW)
        assertTrue(
            "the view's chapter step is mpv's own `add chapter` command, and it stays",
            view.contains("MpvBackend.command(\"add\", \"chapter\", delta.toString())")
        )
        val activity = read(MPV_ACTIVITY)
        assertTrue(
            "PREV takes the shared path",
            activity.contains("prev.setOnClickListener { stepToChapter(-1) }")
        )
        assertTrue(
            "and so does NEXT",
            activity.contains("next.setOnClickListener { stepToChapter(1) }")
        )
        // Spec 2026-11-30 (F2.2.2) keeps that fallback for ONE case: mpv knows
        // chapters the app's mark list cannot see. A visible strip must never be
        // a dead one, so the empty-marks press steps mpv's own chapter...
        assertTrue(
            "with no marks but a known count, the press steps mpv's own chapter",
            activity.contains("surface?.addChapter(direction)")
        )
        val emptyMarksBranch = activity.substringAfter("private fun stepToChapter(direction: Int) {")
            .substringAfter("if (chapterMarks.isEmpty()) {")
            .substringBefore("val position = (surface?.positionMs()")
        assertTrue(
            "...and only there: the fallback is the empty-marks branch's own",
            emptyMarksBranch.contains("surface?.addChapter(direction)")
        )
        val marksPath = activity.substringAfter("val position = (surface?.positionMs()")
            .substringBefore("/** Updates the strip's readout to the chapter")
        assertFalse(
            "with marks present the shared rule is the only path, so a press can still " +
                "restart a chapter",
            marksPath.contains("addChapter")
        )

        val step = activity.substringAfter("private fun stepToChapter(direction: Int) {")
            .substringBefore("\n    /** Updates the strip's readout")
        assertTrue(
            "the slice is the step alone, not the rest of the file",
            step.length in 1 until 2_000
        )
        assertTrue(
            "the step reads the live playhead, not the 1 Hz field, so the grace is judged on now",
            step.contains("(surface?.positionMs() ?: positionMs).coerceAtLeast(0L)")
        )
        assertTrue(
            "PREV is the shared rule: the last mark starting over a second before the playhead",
            step.contains("prevChapterMark(position, chapterMarks)")
        )
        assertTrue(
            "NEXT is the first mark still ahead",
            step.contains("nextChapterMark(position, chapterMarks)")
        )
        assertTrue(
            "and the step is the seek the viewer asked for, through the one seek entry point",
            step.contains("seekTo(target.timeMs)")
        )
        assertTrue(
            "with no mark in that direction the button does nothing (no wrap, no jump to an end)",
            step.contains("} ?: return") &&
                step.indexOf("} ?: return") < step.indexOf("seekTo(target.timeMs)")
        )
    }

    @Test
    fun `the strip paints the chapter the press lands in`() {
        val activity = read(MPV_ACTIVITY)
        val step = activity.substringAfter("private fun stepToChapter(direction: Int) {")
            .substringBefore("\n    /** Updates the strip's readout")
        assertTrue(
            "the step paints the landing mark, as Exo does, not the pre-seek playhead",
            step.contains("refreshChapterTitle(target.timeMs)")
        )

        // The two listeners are all the strip's press wiring: the pre-seek
        // refresh that used to sit there named the chapter the viewer just left
        // until the next 1 Hz tick corrected it. Since spec 2026-11-30 (F2.1.3)
        // they live in `wireChapterButtons`, which the visibility gate re-runs.
        val wiring = activity.substringAfter("val chapterStrip = layoutInflater.inflate(")
            .substringBefore("// The one shared overlay")
        assertTrue(
            "the inflation-time wiring goes through the one helper",
            wiring.contains("wireChapterButtons()")
        )
        val helper = activity.substringAfter("private fun wireChapterButtons() {")
            .substringBefore("private fun stepToChapter(")
        assertTrue("and the helper carries both presses", helper.contains("stepToChapter(-1)") && helper.contains("stepToChapter(1)"))
        assertFalse(
            "no listener may repaint from the stale field straight after a chapter step",
            helper.contains("refreshChapterTitle(")
        )
    }

    @Test
    fun `both bars are the chapter-capable view, under the same ids`() {
        // There is one bar now, in the shared player_chrome.xml both activities
        // include: MPV draws its marks on it, and the Exo engine keeps the same
        // view (and no chapter reader) so a file with no marks draws identically.
        val shared = layout("layout/player_chrome.xml")
        val exo = layout("layout/activity_player.xml")
        assertTrue(
            "the shared bar is the chapter-capable view and MPV draws its marks on it",
            shared.contains("com.kennyb1201.kbstream.ui.player.ChapterSeekBar") &&
                shared.contains("android:id=\"@+id/chrome_seekbar\"")
        )
        assertTrue(
            "and the Exo engine draws the very same bar, so it draws identically " +
                "with no marks",
            exo.contains("@layout/player_chrome") &&
                !exo.contains("com.kennyb1201.kbstream.ui.player.ChapterSeekBar")
        )
    }

    @Test
    fun `the Exo engine reads the file's chapters from the container, once per source`() {
        val activity = read(NATIVE_ACTIVITY)
        assertTrue(
            "the read has to be launched when the source becomes playable, not before",
            activity.contains("startChapterRead()")
        )
        assertTrue(
            "and go through the container reader with the stream's own headers",
            // The call carries the read's budget now (spec 2026-12-08, F3): the
            // first read competes with playback start, the retry asks for more.
            activity.replace(Regex("\\s+"), " ").contains(
                "ContainerChapters.read( readUrl, readHeaders, cacheDir, duration, " +
                    "budgetOverrideMs = retryBudgetMs )"
            )
        )
        assertTrue(
            "and a failed read schedules exactly one timed retry, with the larger budget",
            activity.contains("scheduleChapterRetry(readUrl)") &&
                activity.contains("startChapterRead(ContainerChapters.RETRY_BUDGET_MS)")
        )
        assertTrue(
            "one read per source: a repeat READY for the same URL must not re-fetch, " +
                "and a read already in flight is not started twice",
            activity.contains(
                "if (url.isEmpty() || chaptersReadFor == url || chapterReadInFlightFor == url) return"
            )
        )
        assertTrue(
            "live channels and unsupported URLs are refused before any bytes are asked for",
            activity.contains("isLiveChannel || (localRecord == null &&") &&
                activity.contains("!ContainerChapters.isReadable(url) && !ContainerChapters.isManifestUrl(url)")
        )
        assertTrue(
            "a result that lands after a source switch is discarded (and releases its " +
                "in-flight marker on the way out)",
            activity.contains("if (readUrl != currentUrl) {") &&
                activity.contains("return@launch")
        )
        assertTrue(
            "and the URL is remembered only once a read ANSWERED, so one flaky ranged " +
                "request cannot hide the strip for the whole session (F2.2.3)",
            activity.contains("if (marks != null) chaptersReadFor = readUrl")
        )
        assertFalse(
            "mpv's own chapter list stays mpv's: the Exo engine never calls it",
            activity.contains("readChapters(")
        )
    }

    @Test
    fun `the marks are handed to the shared bar, and cleared when the source changes`() {
        val activity = read(NATIVE_ACTIVITY)
        assertTrue(
            "the strip shows only when the file has chapters",
            activity.contains("val visible = chapterMarks.isNotEmpty()") &&
                activity.contains("chapterRow?.visibility = if (visible) View.VISIBLE else View.GONE")
        )
        assertTrue(
            "and the marks go to the same bar MPV paints on",
            activity.contains("chrome?.setChapters(chapterMarks, chromeDurationMs())")
        )
        assertTrue(
            "a new source starts with no marks, before its own read lands",
            activity.contains("chapterMarks = emptyList()\n        applyChapterStrip()")
        )
    }

    @Test
    fun `the marks are re-offered once the duration is known`() {
        // ChapterSeekBar draws nothing while durationMs <= 0, so a read that
        // beats the duration has to be handed over again - the same corner MPV
        // closes on its own progress tick.
        val activity = read(NATIVE_ACTIVITY)
        assertTrue(
            "the progress tick re-offers the marks whenever the duration is real",
            activity.contains("if (chapterDuration > 0L) chrome?.setChapters(chapterMarks, chapterDuration)")
        )
        assertTrue(
            "and does nothing at all for a chapterless file",
            activity.contains("if (chapterMarks.isNotEmpty() && controlsVisible) {")
        )
        assertTrue(
            "the marks themselves are never re-fetched for this",
            !activity.substringAfter("if (chapterMarks.isNotEmpty() && controlsVisible) {")
                .substringBefore("maybeDetectScheme()")
                .contains("ContainerChapters.read")
        )
    }

    @Test
    fun `PREV and NEXT seek to the neighbouring mark, and stop at the ends`() {
        val activity = read(NATIVE_ACTIVITY)
        assertTrue(
            "PREV resolves through the shared rule, with its one-second grace",
            activity.contains("prevChapterMark(position, chapterMarks)")
        )
        assertTrue(
            "NEXT is the first mark still ahead",
            activity.contains("nextChapterMark(position, chapterMarks)")
        )
        assertTrue(
            "and the step is the seek the viewer asked for",
            activity.contains("player.seekTo(target.timeMs)")
        )
        assertTrue(
            "with no mark in that direction the button does nothing (no wrap, no jump to an end)",
            activity.contains("} ?: return\n        if (scrubInFlight) scrubLandingTargetMs = target.timeMs")
        )
    }

    @Test
    fun `the strip's label follows the playhead, and the scrub target while scrubbing`() {
        val activity = read(NATIVE_ACTIVITY)
        assertTrue(
            "the reading is the shared current-chapter rule",
            activity.contains("currentChapter(positionMs, chapterMarks)?.title.orEmpty()")
        )
        assertTrue(
            "the progress tick prefers the scrub target while a scrub is in flight",
            activity.contains("refreshChapterTitle(if (scrubbingNow) scrubTargetPosMs else pos)")
        )
        assertTrue(
            "and the drag reports its own target, before its throttle decides whether to seek",
            activity.indexOf("refreshChapterTitle(positionMs)") in
                0 until activity.indexOf("if (now - lastFollowSeekMs < TOUCH_FOLLOW_SEEK_MS) return")
        )
    }

    @Test
    fun `both engines share one strip, and its label names no engine`() {
        val row = layout("layout/player_chapter_row.xml")
        assertTrue("the strip is one row, shared", row.contains("@+id/chapter_now"))
        assertTrue("its label is the plain word", row.contains("android:text=\"@string/panel_chapters\""))
        assertFalse(
            "and no engine's name is on screen (the header comment may still say which engine reads what)",
            Regex("android:text=\"[^\"]*MPV").containsMatchIn(row)
        )
        assertTrue(
            "MPV inflates it",
            read(MPV_ACTIVITY).contains("R.layout.player_chapter_row")
        )
        assertTrue(
            "and so does the Exo engine",
            read(NATIVE_ACTIVITY).contains("R.layout.player_chapter_row")
        )
    }

    @Test
    fun `the container reader keeps the probe's own limits`() {
        val reader = read(CONTAINER_CHAPTERS)
        assertTrue(
            "manifests are refused by reusing the AFR probe's rule, not by restating it",
            reader.contains("fun isReadable(url: String): Boolean = FrameRateProbe.isProbeable(url)")
        )
        assertTrue("a slice first, then one extension", reader.contains("FIRST_STAGE_BYTES"))
        assertTrue("bounded by a ceiling", reader.contains("HEAD_BYTES"))
        assertTrue("and a whole-call budget", reader.contains("budgetMs: Long = 6_000L"))
        assertTrue(
            "an origin that ignores Range is parsed as it arrives and not downloaded whole",
            reader.contains("MAX_BODY_BYTES")
        )
        assertTrue(
            "a failing read is not cached, and is recorded as NETWORK or UNUSABLE",
            reader.contains("ChapterFailure.NETWORK") && reader.contains("ChapterFailure.UNUSABLE")
        )
        assertFalse(
            "nothing is written to disk: Phase 1 is the in-memory tier only",
            reader.contains("cacheDir.writeText") || reader.contains(".writeBytes(")
        )
    }

    private fun sourceRoot(): File = findRoot("src/main/java")

    private fun resRoot(): File = findRoot("src/main/res")

    private fun findRoot(relative: String): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "$prefix$relative")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "root for $relative not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val MPV_VIEW = "com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt"
        const val MPV_ACTIVITY = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val NATIVE_ACTIVITY = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val CONTAINER_CHAPTERS =
            "com/kennyb1201/kbstream/ui/player/ContainerChapters.kt"
    }
}
