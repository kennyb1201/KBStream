package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wiring behind MPV's regular-subtitle size: when it is computed, and what
 * it must not touch.
 *
 * [MpvSubtitleFontSizeTest] pins the number. This pins the three things that
 * make the number reach the screen, read out of the source because a libmpv
 * `SurfaceView` cannot be driven in a JVM test (the same reason this tree's
 * other player contracts read the source):
 *
 *  - **the measured surface**: the size is computed against the height of the
 *    SURFACE mpv draws into, because that is what mpv scales cues with - so the
 *    one writer of `android-surface-size` has to update it and re-apply the
 *    size. Sizing against `video-params/h` was the bug (a 2160p title on a
 *    1080-tall surface came out half size), and nothing may observe it;
 *  - **a size change mid-playback**: the surface height is remembered, so the
 *    setting computes against the window already in hand rather than waiting
 *    for another measurement or dropping to the fallback;
 *  - **viewer style controls reach ASS and bitmaps too** (Batch I1): the old
 *    authored-exact fence forbidding `sub-scale` was revisited, so an
 *    appearance apply writes size/colour/edge/position plus `sub-scale`, and
 *    `sub-ass-override=force` lets the viewer's style controls style ASS.
 *
 * It also pins the shared step list: the main player's `renderText` sizes its
 * text from `SubtitleOverlayStyle.exoTextSp`, not from a second copy of
 * 11 / 14 / 18, because the bug was two independent lists answering one
 * setting.
 */
class MpvSubtitleSizeContractTest {

    private val view: String by lazy { read(MPV_VIEW) }
    private val activity: String by lazy { read(MPV_ACTIVITY) }
    private val nativePlayer: String by lazy { read(NATIVE_PLAYER) }
    private val style: String by lazy { read(SUBTITLE_OVERLAY_STYLE) }

    /** `applySubtitleAppearance`'s own body, from its signature to the size writer. */
    private val appearance: String by lazy {
        view.slice("fun applySubtitleAppearance(", "private fun applySubtitleFontSize()")
    }

    /** The size writer itself. */
    private val sizeWriter: String by lazy {
        view.slice("private fun applySubtitleFontSize()", "private fun setStreamOption(")
    }

    /** Both size/background/position writers, which is the whole option set. */
    private val appearanceFamily: String by lazy {
        view.slice("fun applySubtitleAppearance(", "private fun setStreamOption(")
    }

    /** The int64 property handler. */
    private val intEvent: String by lazy {
        view.slice("override fun eventProperty(property: String, value: Long)", "override fun eventProperty(property: String, value: Double)")
    }

    /** The one writer of the surface size, where the window height arrives. */
    private val surfaceSize: String by lazy {
        view.slice("private fun publishAndroidSurfaceSize(", "override fun surfaceCreated(")
    }

    /** The observation block set up at init. */
    private val observations: String by lazy {
        view.slice("private fun observeProperties()", "// --- Surface lifecycle")
    }

    @Test
    fun `the size is computed, not a second fixed table in the view`() {
        assertTrue(
            "applySubtitleAppearance must size through the one shared mapping",
            appearance.contains("applySubtitleFontSize()") &&
                sizeWriter.contains("SubtitleOverlayStyle.mpvFontSize(")
        )
        assertFalse(
            "and must no longer carry mpv's old 44 / 55 / 66 of its own - that table grows with " +
                "the video's height while Exo's steps grow with the display's density, which is " +
                "the whole mismatch",
            appearance.contains("44.0") || appearance.contains("66.0")
        )
        assertTrue(
            "the fallback steps live beside the rule, so they cannot drift from it",
            style.contains("fun mpvFallbackFontSize(")
        )
    }

    @Test
    fun `the size is expressed in the same pixels as Exo's, through the display's scaled density`() {
        assertTrue(
            "the sp-to-pixel step has to be the one COMPLEX_UNIT_SP resolves through (user " +
                "font scale included), which is what setTextSize applies on the other engine",
            sizeWriter.contains("TypedValue.applyDimension(") &&
                sizeWriter.contains("TypedValue.COMPLEX_UNIT_SP")
        )
    }

    @Test
    fun `the measured surface re-applies the size, and the video's height never does`() {
        assertFalse(
            "video-params/h must NOT be observed: it is the FILE's height, and mpv scales cues " +
                "with the WINDOW - observing it is what made a 2160p title's subtitles half size",
            observations.contains("observeProperty(\"video-params/h\"")
        )
        assertFalse(
            "and nothing may branch on it in the event handler either",
            intEvent.contains("\"video-params/h\" ->")
        )
        assertTrue(
            "the surface height the size is computed from is the one the surface-size writer " +
                "publishes - one number, one writer",
            surfaceSize.contains("windowHeightPx = h") &&
                surfaceSize.contains("applySubtitleFontSize()")
        )
        assertTrue(
            "and the writer is still the one that tells mpv the size it draws into",
            surfaceSize.contains("setPropertyString(\"android-surface-size\"")
        )
        assertFalse(
            "a re-apply of the size must not rewrite the background or the position - they do " +
                "not depend on the height, and a redundant write is a visible restyle",
            surfaceSize.contains("sub-back-color") || surfaceSize.contains("sub-pos")
        )
    }

    @Test
    fun `a size change mid-playback computes against the height already in hand`() {
        assertTrue(
            "the writer must read the remembered SURFACE height, not re-read mpv's property",
            sizeWriter.contains("windowHeightPx") &&
                !sizeWriter.contains("getPropertyIntOrNull")
        )
        assertFalse(
            "and must not take the file's height, which is the resolution bug this removed",
            sizeWriter.contains("video-params/h")
        )
        assertTrue(
            "choosing a size re-applies the appearance with all three values, which is the " +
                "path the remembered height feeds",
            activity.contains("internal fun chooseSubtitleSize(size: Int) {") &&
                activity.contains("applySubtitleAppearanceNow()") &&
                    activity.contains("surface?.applySubtitleAppearance(")
        )
        assertTrue(
            "and the index it applied is remembered, so a later height change keeps the choice",
            appearance.contains("subtitleSize = size")
        )
    }

    @Test
    fun `an appearance apply writes the shared style options and bitmap scale`() {
        val options = Regex("styleOption\\(\\s*\"([^\"]+)\"").findAll(appearanceFamily)
            .map { it.groupValues[1] }
            .toSet()
        assertEquals(
            "size, colour, edge, iface/background, bitmap scale and position are all applied",
            setOf(
                "sub-font-size", "sub-color", "sub-border-color", "sub-border-size",
                "sub-shadow-offset", "sub-shadow-color", "sub-border-style",
                "sub-align-x", "sub-align-y", "sub-font", "sub-bold",
                "sub-back-color", "sub-scale", "sub-pos", "sub-opacity"
            ),
            options
        )
        assertTrue(
            "the size option is written by the size writer, not smuggled in beside the fills",
            sizeWriter.contains("styleOption(\"sub-font-size\"")
        )
        assertTrue(
            "bitmap size reaches mpv now (the old sub-scale fence is revisited)",
            appearanceFamily.contains("sub-scale")
        )
        assertTrue(
            "ASS stays authored-exact on MPV (no forced override)",
            view.contains("MpvBackend.setOptionString(\"sub-ass-override\", \"no\")")
        )
        assertFalse(
            "no forced ASS override",
            view.contains("MpvBackend.setOptionString(\"sub-ass-override\", \"force\")")
        )
    }

    @Test
    fun `both engines answer the one setting from the one step list`() {
        assertTrue(
            "renderText must size text from the shared steps",
            nativePlayer.contains("SubtitleOverlayStyle.exoTextSp(style.size)")
        )
        assertFalse(
            "and must not keep a second copy of them, which is how the two engines diverged",
            nativePlayer.contains("val sizes = listOf(11f, 14f, 18f)")
        )
        assertTrue(
            "the list itself is one table, with an out-of-range index read as neutral",
            style.contains("private val EXO_TEXT_SP = floatArrayOf(11f, 14f, 18f, 22f)") &&
                style.contains("EXO_TEXT_SP.getOrElse(sizeIndex)")
        )
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
    }

    private fun findSourceRoot(): File {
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
        const val MPV_ACTIVITY = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val NATIVE_PLAYER = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val SUBTITLE_OVERLAY_STYLE =
            "com/kennyb1201/kbstream/ui/player/SubtitleOverlayStyle.kt"
    }
}
