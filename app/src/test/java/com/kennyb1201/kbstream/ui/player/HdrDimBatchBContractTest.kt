package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Appearance Batch B wiring contracts: single alpha, all-chrome scope, current
 * mode match, level choice and floor. The pure arithmetic lives in
 * [PlayerHdrDimTest]; this reads the sources for the wires that cannot fail at
 * compile time (a second alpha on leaves, a panel left full-bright, a capability
 * read where current-mode types belong, or a level pref that never syncs).
 */
class HdrDimBatchBContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun block(source: String, start: String, end: String): String {
        val from = source.indexOf(start)
        assertTrue("missing anchor: $start", from >= 0)
        val to = source.indexOf(end, from + start.length)
        assertTrue("missing end anchor: $end", to > from)
        return source.substring(from, to)
    }

    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing function: $signature", start >= 0)
        val open = source.indexOf('{', start + signature.length)
        assertTrue("missing body for $signature", open >= 0)
        var depth = 0
        for (i in open until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(start, i + 1)
                }
            }
        }
        throw AssertionError("unbalanced function body: $signature")
    }

    private val prefs by lazy { source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt") }
    private val sync by lazy { source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt") }
    private val backup by lazy { source("com/kennyb1201/kbstream/data/backup/BackupDocument.kt") }
    private val hdrRule by lazy { source("com/kennyb1201/kbstream/ui/player/PlayerHdrDim.kt") }
    private val chrome by lazy { source("com/kennyb1201/kbstream/ui/player/PlayerChrome.kt") }
    private val chromeTheme by lazy { source("com/kennyb1201/kbstream/ui/player/PlayerChromeTheme.kt") }
    private val native by lazy { source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt") }
    private val mpv by lazy { source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt") }
    private val mpvView by lazy { source("com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt") }
    private val frameRate by lazy { source("com/kennyb1201/kbstream/ui/player/FrameRateMatch.kt") }
    private val tv by lazy { source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt") }
    private val phone by lazy { source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt") }
    private val toast by lazy { source("com/kennyb1201/kbstream/ui/components/KBToast.kt") }
    private val confirm by lazy { source("com/kennyb1201/kbstream/ui/player/PlayerConfirmDialog.kt") }

    // ── B1: single alpha, never double ────────────────────────────────────

    @Test
    fun `B1 the HDR alpha is applied once on the chrome layer root`() {
        val show = functionBody(chrome, "fun show()")
        assertFalse("show() must not fade leaves to the HDR alpha", show.contains("targetAlpha = alpha"))
        val set = functionBody(chrome, "fun setHdrDim(")
        assertTrue("the one alpha lands on the chrome layer root", set.contains("root.alpha = alpha"))
        assertTrue(
            "leaves are reset to 1f so they cannot multiply the root",
            set.contains("view.alpha = 1f")
        )
        assertFalse("no leaf may carry the dim alpha itself", set.contains("view.alpha = alpha"))

        listOf("Native" to native, "MPV" to mpv).forEach { (engine, text) ->
            val apply = functionBody(text, "private fun applyHdrDim(")
            assertTrue(
                "$engine passes the level with dimmed",
                apply.contains("chrome?.setHdrDim(dimmed, level)")
            )
            assertTrue(
                "$engine computes one alpha from the pure rule",
                apply.contains("val alpha = PlayerHdrDim.chromeAlpha(dimmed, level)")
            )
        }
        assertTrue(
            "Native text subtitles use the view alpha once, not view * colour alpha twice",
            !functionBody(native, "private fun renderText(").contains("dimSubtitleColor")
        )
        assertTrue(
            "MPV sets subtitle opacity from the same level",
            mpvView.contains("PlayerHdrDim.subtitleAlpha(dimmed, level)")
        )
    }

    // ── B2: scope = all chrome ────────────────────────────────────────────

    @Test
    fun `B2 every named chrome surface dims with the same alpha`() {
        val nativeApply = functionBody(native, "private fun applyHdrChromeAlpha(")
        listOf(
            "R.id.picker_container",
            "R.id.settings_container",
            "R.id.info_panel",
            "R.id.next_up_panel",
            "R.id.because_you_watched_panel"
        ).forEach { id ->
            assertTrue("Native scope missing $id", nativeApply.contains(id))
        }
        val mpvApply = functionBody(mpv, "private fun applyHdrChromeAlpha(")
        listOf(
            "R.id.mpv_picker_container",
            "R.id.mpv_settings_container",
            "R.id.info_panel",
            "R.id.mpv_next_up_panel",
            "R.id.mpv_byw_panel"
        ).forEach { id ->
            assertTrue("MPV scope missing $id", mpvApply.contains(id))
        }
        assertTrue(native.contains("applyHdrChromeAlpha(alpha)"))
        assertTrue(mpv.contains("applyHdrChromeAlpha(alpha)"))
        assertTrue(
            "Native panel entrances target the current HDR alpha",
            native.contains("targetAlpha = hdrDimAlpha") &&
                native.contains("KbViewMotion.fadeIn(nextUpPanel, targetAlpha = hdrDimAlpha)")
        )
        assertTrue(
            "MPV panel entrances target the current HDR alpha",
            mpv.contains("targetAlpha = hdrDimAlpha") &&
                mpv.contains("panel.alpha = hdrDimAlpha")
        )

        // chrome_layer carries panel extension + skip prompt together.
        assertTrue(
            "chrome_layer root alpha covers skip prompt and panel extension too",
            functionBody(chrome, "fun setHdrDim(").contains("root.alpha = alpha") &&
                chrome.contains("R.id.chrome_skip_intro") &&
                chrome.contains("R.id.chrome_panel_extension")
        )

        // Dialogs and toasts receive the same session alpha.
        assertTrue(confirm.contains("alpha: Float = 1f"))
        assertTrue(confirm.contains(".alpha(alpha)"))
        assertTrue(native.contains("toastAlpha = { hdrDimAlpha }"))
        assertTrue(mpv.contains("toastAlpha = { hdrDimAlpha }"))
        assertTrue(toast.contains("alpha: Float = 1f"))
        assertTrue(toast.contains("val viewAlpha = alpha.coerceIn(0f, 1f)"))
        assertTrue(toast.contains("this.alpha = viewAlpha"))
        assertTrue(native.contains("alpha = hdrDimAlpha"))
        assertTrue(mpv.contains("alpha = hdrDimAlpha"))

        // Subtitles dim too, Native via the view alpha and MPV via sub-opacity.
        val nativeSubtitleApply = functionBody(native, "private fun applyHdrDim(")
        assertTrue(nativeSubtitleApply.contains("subtitleText.alpha = alpha"))
        assertTrue(nativeSubtitleApply.contains("subtitleAssImage.alpha = alpha"))
        val mpvSubtitleApply = functionBody(mpv, "private fun applyHdrDim(")
        assertTrue(mpvSubtitleApply.contains("surface?.setSubtitleHdrDim(dimmed, level)"))
    }

    // ── B3: engaged = current mode/type match ─────────────────────────────

    @Test
    fun `B3 dim matches content type against the current display mode`() {
        assertTrue(
            "current-mode helper must be SDK-guarded and read the active mode",
            frameRate.contains("internal fun currentDisplayModeHdrTypes(context: Context): IntArray?") &&
                frameRate.contains("Build.VERSION_CODES.UPSIDE_DOWN_CAKE") &&
                frameRate.contains("display.mode?.supportedHdrTypes")
        )
        listOf("Native" to native, "MPV" to mpv).forEach { (engine, text) ->
            val apply = functionBody(text, "private fun applyHdrDim(")
            assertTrue("$engine must read current-mode types", apply.contains("currentDisplayModeHdrTypes(this)"))
            assertTrue("$engine passes contentHdrType", apply.contains("contentHdrType = "))
            assertTrue("$engine passes current-mode types", apply.contains("displayCurrentHdrTypes = "))
            assertFalse(
                "$engine must not use capability hdrCapabilities for the dim rule",
                apply.contains("hdrCapabilities")
            )
        }
        assertTrue(
            "Native DV passthrough is represented as DV content type",
            functionBody(native, "private fun applyHdrDim(").contains("dolbyVision = dvPassthroughActive")
        )
        assertTrue(
            "MPV derives content type from decoded gamma",
            functionBody(mpv, "private fun applyHdrDim(").contains("contentHdrTypeFromGamma(gamma)")
        )
        assertTrue(
            "pure rule requires the current mode to contain the content type",
            hdrRule.contains("displayCurrentHdrTypes.contains(contentHdrType)")
        )
    }

    // ── B4: level choice, synced, Standard default ────────────────────────

    @Test
    fun `B4 level pref defaults Standard and syncs with the toggle`() {
        assertTrue(
            "getter defaults to standard",
            prefs.contains("getString(KEY_HDR_DIM_LEVEL, \"standard\")")
        )
        val setter = functionBody(prefs, "fun setHdrChromeDimLevel(")
        assertTrue(setter.contains("putString(KEY_HDR_DIM_LEVEL, level)"))
        assertTrue(setter.contains("syncDisplayPrefsBlob(context)"))
        assertTrue(
            "level key is in the display sync allowlist",
            block(sync, "internal val SYNCED_PREF_KEYS = setOf(", "internal val TV_SCOPED_SYNC_KEYS")
                .contains("\"hdr_chrome_dim_level\"")
        )
        assertTrue("level key rides backup too", backup.contains("\"hdr_chrome_dim_level\""))
        assertTrue(
            "Standard is today's 0.72",
            hdrRule.contains("STANDARD(\"standard\", CHROME_ALPHA)") &&
                hdrRule.contains("const val CHROME_ALPHA = 0.72f")
        )
        assertTrue(
            "Deep is bounded by the 0.66 floor",
            hdrRule.contains("const val MIN_ALPHA = 0.66f") &&
                hdrRule.contains("const val DEEP_ALPHA = MIN_ALPHA")
        )
        listOf("TV" to tv, "phone" to phone).forEach { (surface, text) ->
            assertTrue("$surface reads the level pref", text.contains("AppPreferences.getHdrChromeDimLevel(context)"))
            assertTrue("$surface writes the level pref", text.contains("AppPreferences.setHdrChromeDimLevel(context,"))
            assertTrue("$surface draws Light", text.contains("PlayerHdrDim.Level.LIGHT"))
            assertTrue("$surface draws Standard", text.contains("PlayerHdrDim.Level.STANDARD"))
            assertTrue("$surface draws Deep", text.contains("PlayerHdrDim.Level.DEEP"))
        }
    }

    // ── B5: no double-alpha shape anywhere ────────────────────────────────

    @Test
    fun `B5 levels are clamped and no level or surface goes below the floor`() {
        assertTrue(
            "the pure rule clamps every level to MIN_ALPHA",
            hdrRule.contains("level.alpha.coerceIn(MIN_ALPHA, 1f)")
        )
        // The old double-alpha shape would have multiplied a leaf alpha by the
        // root alpha; the source must not reintroduce it.
        assertFalse(chrome.contains("targetAlpha = alpha"))
        assertFalse(chrome.contains("view.alpha = alpha"))
    }
}
