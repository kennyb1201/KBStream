package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kenny photo 2027-01-01 — Subtitle look like Nuvio.
 *
 * Batch A: both engines default to white bold sans, a thin semi-transparent
 * black outline, no window/background box, a minimal soft shadow, low-centre
 * placement and a default size relative to the video height. Explicit viewer
 * size/offset/colour settings still override the default, ASS keeps the
 * existing override switch and authored bitmap cues stay untouched.
 *
 * Batch B: the settings preview shows two dash-dialogue lines on a bright
 * scene, adds the "Clean outline" preset on TV and phone, keeps the existing
 * presets and stays focusable/touchable for long text.
 */
class SubtitleCleanOutlineContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `Batch A default look is white bold sans with a thin dark outline and no box`() {
        assertEquals(SubtitleOverlayStyle.COLOR_WHITE, SubtitleOverlayStyle.DEFAULT_COLOR)
        assertEquals(SubtitleOverlayStyle.EDGE_OUTLINE, SubtitleOverlayStyle.DEFAULT_EDGE)
        assertEquals(0, SubtitleOverlayStyle.DEFAULT_BACKGROUND)
        assertEquals(SubtitleOverlayStyle.POSITION_LOW, SubtitleOverlayStyle.DEFAULT_POSITION)
        assertEquals(100, SubtitleOverlayStyle.DEFAULT_OPACITY)
        assertEquals(0, SubtitleOverlayStyle.DEFAULT_TYPEFACE)
        assertEquals(2f, SubtitleOverlayStyle.OUTLINE_SIZE_PX, 0f)
        assertEquals(0xCC000000.toInt(), SubtitleOverlayStyle.OUTLINE_COLOR)
        assertEquals("#CC000000", SubtitleOverlayStyle.OUTLINE_COLOR_MPV)
        assertEquals(1f, SubtitleOverlayStyle.SOFT_SHADOW_OFFSET_PX, 0f)
        assertEquals(0x66000000.toInt(), SubtitleOverlayStyle.SOFT_SHADOW_COLOR)
        assertEquals("#66000000", SubtitleOverlayStyle.SOFT_SHADOW_COLOR_MPV)

        val snapshot = SubtitleStyleSnapshot()
        assertEquals(SubtitleOverlayStyle.DEFAULT_EDGE, snapshot.edge)
        assertEquals(0, snapshot.background)
        assertTrue("an untouched size uses the relative default", snapshot.sizeIsDefault)
        assertTrue(source(APP_PREFS).contains("SubtitleOverlayStyle.EDGE_OUTLINE"))
        assertTrue(source(SNAPSHOT).contains("val sizeIsDefault: Boolean = true"))
    }

    @Test
    fun `Batch A default size matches the photo relative height on both engines`() {
        assertTrue(SubtitleOverlayStyle.DEFAULT_TEXT_SIZE_FRACTION in 0.05f..0.06f)
        val px720 = SubtitleOverlayStyle.defaultTextSizePx(720)
        assertEquals(720f * SubtitleOverlayStyle.DEFAULT_TEXT_SIZE_FRACTION, px720, 0.001f)
        val px1080 = SubtitleOverlayStyle.defaultTextSizePx(1080)
        assertEquals(px720 * 1.5f, px1080, 0.01f)
        val sp = SubtitleOverlayStyle.defaultTextSizeSp(1080, 2f)
        assertEquals(px1080, sp * 2f, 0.001f)
        assertEquals(
            720.0 * SubtitleOverlayStyle.DEFAULT_TEXT_SIZE_FRACTION,
            SubtitleOverlayStyle.mpvDefaultFontSize(),
            0.001
        )

        val native = source(NATIVE)
        assertTrue(native.contains("SubtitleOverlayStyle.defaultTextSizeSp("))
        assertTrue(native.contains("SubtitleOverlayStyle.exoTextSp(style.size)"))
        assertTrue(native.contains("style.sizeIsDefault"))
        assertFalse(native.contains("SubtitleOverlayStyle.mpvDefaultFontSize()"))

        val mpv = source(MPV_VIEW)
        assertTrue(mpv.contains("SubtitleOverlayStyle.mpvDefaultFontSize()"))
        assertTrue(mpv.contains("sizeIsDefault = !AppPreferences.hasExplicitSubtitleSize(context)"))
        assertTrue(source(MPV_ACTIVITY).contains("sizeIsDefault = !AppPreferences.hasExplicitSubtitleSize(this)"))
    }

    @Test
    fun `Batch A Exo CaptionStyle and MPV libass options match the clean look`() {
        val native = source(NATIVE)
        assertTrue(native.contains("import androidx.media3.ui.CaptionStyleCompat"))
        assertTrue(native.contains("CaptionStyleCompat("))
        assertTrue(native.contains("android.graphics.Color.TRANSPARENT"))
        assertTrue(native.contains("CaptionStyleCompat.EDGE_TYPE_OUTLINE"))
        assertTrue(native.contains("SubtitleOverlayStyle.OUTLINE_COLOR"))
        assertTrue(native.contains("android.graphics.Typeface.DEFAULT_BOLD"))
        assertTrue(native.contains("SubtitleOverlayStyle.OUTLINE_SIZE_PX * density"))
        assertTrue(native.contains("SubtitleOverlayStyle.SOFT_SHADOW_OFFSET_PX * density"))
        assertFalse("default edge must not be a plain blurred drop shadow", native.contains("3f * density, 0f, 0f, 0xFF000000.toInt()"))

        val mpv = source(MPV_VIEW)
        assertTrue(mpv.contains("styleOption(\"sub-bold\", \"yes\")"))
        assertTrue(mpv.contains("styleOption(\"sub-border-size\", \"2\")"))
        assertTrue(mpv.contains("styleOption(\"sub-shadow-offset\", \"1\")"))
        assertTrue(mpv.contains("SubtitleOverlayStyle.OUTLINE_COLOR_MPV"))
        assertTrue(mpv.contains("SubtitleOverlayStyle.SOFT_SHADOW_COLOR_MPV"))
        assertTrue(mpv.contains("styleOption(\"sub-border-style\", \"outline-and-shadow\")"))
        assertTrue(mpv.contains("styleOption(\"sub-align-x\", \"center\")"))
        assertTrue(mpv.contains("styleOption(\"sub-align-y\", \"bottom\")"))
        assertTrue(mpv.contains("\"sub-back-color\", \"#00000000\""))
        assertTrue("ASS stays authored-exact on MPV", mpv.contains("MpvBackend.setOptionString(\"sub-ass-override\", \"no\")"))
        assertFalse("MPV must not force subtitle style over ASS", mpv.contains("setOptionString(\"sub-ass-override\", \"force\")"))
        assertFalse("the old thick outline must be gone", mpv.contains("styleOption(\"sub-border-size\", \"3\")"))
    }

    @Test
    fun `Batch A bitmap cues keep their authored pixels`() {
        val native = source(NATIVE)
        val bitmap = native.substringAfter("private fun showBitmapCues(")
            .substringBefore("private fun clearBitmapCues(")
        assertFalse(bitmap.contains("DEFAULT_BOLD"))
        assertFalse(bitmap.contains("OUTLINE_SIZE_PX"))
        assertFalse(bitmap.contains("setShadowLayer"))
        assertTrue(bitmap.contains("applyBitmapCueGeometry(view)"))
    }

    @Test
    fun `Batch B preview is two dash dialogue lines on a bright scene with Clean outline preset`() {
        val preview = source(PREVIEW)
        assertTrue(preview.contains("Color(0xFFBFD9EA)"))
        assertTrue(preview.contains("Color(0xFFF6E7C8)"))
        assertTrue(preview.contains("SubtitleOverlayStyle.DEFAULT_TEXT_SIZE_FRACTION"))
        assertTrue(preview.contains("FontWeight.Bold"))
        assertTrue(preview.contains("SubtitleOverlayStyle.OUTLINE_COLOR"))
        assertTrue(preview.contains("SubtitleOverlayStyle.SOFT_SHADOW_COLOR"))
        assertTrue(preview.contains("LocalDensity"))
        assertTrue(preview.contains("PreviewFrameLabel(label, Color(0xFF26384A))"))

        val values = File(sourceRoot.parentFile, "res/values/strings.xml").readText()
        val sample = Regex("name=\"settings_subtitle_preview_sample\">([^<]+)<")
            .find(values)?.groupValues?.getOrNull(1).orEmpty()
        assertTrue("sample must carry a dash dialogue", sample.contains("—"))
        assertTrue("sample must be two lines", sample.contains("\\n"))
        assertTrue(values.contains("name=\"settings_subtitle_preset_clean_outline\">Clean outline<"))

        val tv = source(TV_SETTINGS)
        val phone = source(PHONE_SETTINGS)
        listOf("TV" to tv, "phone" to phone).forEach { (name, src) ->
            assertTrue("$name must offer Clean outline", src.contains("R.string.settings_subtitle_preset_clean_outline"))
            assertTrue("$name must set the clean outline edge", src.contains("SubtitleOverlayStyle.DEFAULT_EDGE"))
            assertTrue("$name keeps the existing size presets", src.contains("player_sub_small") && src.contains("player_sub_xl"))
            assertTrue("$name keeps the existing background presets", src.contains("player_sub_bg_semi") && src.contains("player_sub_bg_solid"))
        }
        assertTrue(tv.contains("focusable = true"))
        assertTrue(phone.contains("focusable = true"))
        assertTrue(preview.contains("TextOverflow") || preview.contains("textAlign = TextAlign.Center"))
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
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val APP_PREFS = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val SNAPSHOT = "com/kennyb1201/kbstream/ui/player/SubtitleStyleSnapshot.kt"
        const val NATIVE = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV_VIEW = "com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt"
        const val MPV_ACTIVITY = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val PREVIEW = "com/kennyb1201/kbstream/ui/settings/SubtitleStylePreview.kt"
        const val TV_SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val PHONE_SETTINGS = "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
    }
}
