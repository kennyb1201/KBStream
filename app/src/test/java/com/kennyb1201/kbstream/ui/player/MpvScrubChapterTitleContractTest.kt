package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chapter strip's label follows the scrub target on MPV (spec 2026-11-30,
 * audit P5).
 *
 * The strip's readout names the chapter the playhead is inside. While the bar is
 * being dragged the progress tick deliberately leaves it alone (`!scrubbing`),
 * which was harmless as long as the engine's own scrub callback moved the title
 * - and this engine's did not, so a drag across a chapter boundary left the
 * label on the chapter the drag began in while the thumb, the times and the
 * picture all moved, until the drag ended. The main player has always refreshed
 * from its drag callback before its throttle; these pins hold MPV to that shape,
 * and hold the release to one refresh at the landed position.
 *
 * Source-reading, like the rest of this module's contracts: the callbacks are
 * Android activity methods and the readout is a TextView.
 */
class MpvScrubChapterTitleContractTest {

    // ── F1: the label moves on every drag frame, the seek stays throttled ──

    @Test
    fun `the drag moves the title on every frame, before the throttle`() {
        val body = functionBody(MPV, "override fun onChromeScrubProgress(positionMs: Long) {")
        val refresh = body.indexOf("refreshChapterTitle(positionMs)")
        val throttle = body.indexOf(
            "if (now - lastChromeFollowSeekMs < TOUCH_FOLLOW_SEEK_MS) return"
        )

        assertTrue("the drag must refresh the strip's label", refresh >= 0)
        assertTrue("the follow-seek keeps its throttle", throttle > 0)
        assertTrue(
            "the label moves BEFORE the throttle decides whether this frame " +
                "seeks - it is the scrub's own readout and costs nothing",
            refresh < throttle
        )
        assertTrue(
            "and the seek is still the throttled one, not a seek per frame",
            body.contains("seekTo(positionMs)")
        )
        assertTrue(
            "the refresh is a repaint, not a second seek: exactly one follow-seek",
            body.split("seekTo(").size - 1 == 1
        )
    }

    // ── F2: one refresh, at the landed position, after the landing seek ────

    @Test
    fun `the release refreshes once, at the landed position`() {
        val body = functionBody(MPV, "override fun onChromeSeekTo(positionMs: Long) {")
        assertTrue(
            "the release is still the landing seek",
            body.contains("seekTo(positionMs)")
        )
        assertTrue(
            "the refresh belongs to the drag's landing only, so an ordinary " +
                "seek does not pick up a redundant repaint",
            body.contains("if (chromeScrubInFlight) refreshChapterTitle(positionMs)")
        )
        assertTrue(
            "and it names the position that was seeked to, after that seek",
            body.indexOf("refreshChapterTitle(positionMs)") >
                body.indexOf("seekTo(positionMs)")
        )
    }

    @Test
    fun `the chrome's release seeks before it ends the drag`() {
        // F2's ordering fact: the landing seek reaches the engine through
        // onChromeSeekTo, and the drag is ended after it - which is what makes
        // the in-flight guard above true for every release, and false for any
        // other seek.
        val chrome = readSource(CHROME)
        val release = chrome.substringAfter("override fun onStopTrackingTouch(bar: SeekBar?) {")
            .substringBefore("keepVisible()")
        assertTrue(
            "the landing seek comes first",
            release.contains("host.onChromeSeekTo(")
        )
        assertTrue(
            "and the drag's end comes after it",
            release.indexOf("host.onChromeSeekTo(") in
                0 until release.indexOf("host.onChromeScrubEnd()")
        )
    }

    // ── regression: the tick and the other engine are unchanged ────────────

    @Test
    fun `the tick still paints the playhead once the drag is over`() {
        val mpv = readSource(MPV)
        assertTrue(
            "while the bar is not being dragged the strip follows the playhead, " +
                "which is what catches the label up after a release",
            mpv.contains("if (!scrubbing && chapterMarks.isNotEmpty()) {") &&
                mpv.contains("refreshChapterTitle(positionMs)")
        )
    }

    @Test
    fun `Exo keeps refreshing before its own throttle`() {
        val body = functionBody(
            EXO,
            "override fun onChromeScrubProgress(positionMs: Long) {"
        )
        assertTrue(
            "the model this engine copies: the label first, then the throttle",
            body.indexOf("refreshChapterTitle(positionMs)") in
                0 until body.indexOf(
                    "if (now - lastFollowSeekMs < TOUCH_FOLLOW_SEEK_MS) return"
                )
        )
    }

    // ── the readout's own rule and guards ──────────────────────────────────

    @Test
    fun `the label is the chapter at the position, blank before the first mark`() {
        val mpv = readSource(MPV)
        assertTrue(
            "the chapter at a position is the last mark at or before it - null " +
                "before the first mark, which paints the strip blank",
            mpv.contains("chapterMarks.lastOrNull { it.timeMs <= position }?.title")
        )
        val refresh = functionBody(MPV, "private fun refreshChapterTitle(position: Long) {")
        assertTrue(
            "a session with no strip takes no refresh",
            refresh.contains("chapterNow ?: return")
        )
        assertTrue(
            "an empty mark list or a position before the first mark paints " +
                "blank, never crashes",
            refresh.contains("currentChapterTitle(position).orEmpty()")
        )
    }

    // ── source plumbing ────────────────────────────────────────────────────

    private fun readSource(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /**
     * The text of the member starting at [signature] up to the next member: a
     * line indented by exactly four spaces, which the body's deeper indents do
     * not match.
     */
    private fun functionBody(path: String, signature: String): String {
        val src = readSource(path)
        val start = src.indexOf(signature)
        assertTrue("source missing member: $signature", start >= 0)
        val rest = src.substring(start + signature.length)
        val end = Regex("\\n {4}\\S").find(rest)?.range?.first ?: rest.length
        return rest.substring(0, end)
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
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
        private const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        private const val EXO = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        private const val CHROME = "com/kennyb1201/kbstream/ui/player/PlayerChrome.kt"
    }
}
