package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C: the BYW panel must own the D-pad from the first frame it is up, and
 * OK on the focused DETAILS pill must fire it on the first press.
 */
class BywRaiseFocusContractTest {

    private val native: String by lazy { normalized(NATIVE) }
    private val mpv: String by lazy { normalized(MPV) }
    private val external: String by lazy { normalized(EXTERNAL) }
    private val chrome: String by lazy { normalized(CHROME) }

    @Test
    fun `all three engines park focus in the panel at raise after build`() {
        assertTrue(
            "Native must call focusFirst() right after build()",
            native.contains("bywUi.build(picks) bywUi.focusFirst()")
        )
        assertTrue(
            "MPV must call focusFirst() right after build()",
            mpv.contains("ui.build(picks) ui.focusFirst()")
        )
        assertTrue(
            "External already had the raise-time park; it must stay identical",
            external.contains("ui.build(picks) ui.focusFirst()")
        )
    }

    @Test
    fun `the Native skip prompt no longer owns OK over the credits panel`() {
        assertTrue(
            "the skip-prompt ownership clause excludes the credits panel",
            native.contains(
                "val skipPromptOwnsConfirm = btnSkipIntro.visibility == View.VISIBLE && " +
                    "!controlsVisible && !creditsPanelForeground()"
            )
        )
        // The focus-outside-panel swallow remains as the safety net.
        assertTrue(
            "Native keeps its park-and-swallow when focus is outside the panel",
            native.contains("if (!bywUi.hasFocus()) {") &&
                native.contains("bywUi.focusFirst() return true")
        )
        assertTrue(
            "MPV keeps its park-and-swallow when focus is outside the panel",
            mpv.contains("if (bywUi?.hasFocus() == false) {") &&
                mpv.contains("bywUi?.focusFirst() return true")
        )
    }

    @Test
    fun `controls overlay and playback-end cannot pull focus out of the panel`() {
        assertTrue(
            "Native's chrome focus gate excludes the credits panel",
            native.contains(
                "override fun chromeMayTakeFocus(): Boolean = " +
                    "infoPanel.visibility != View.VISIBLE && !showSettingsPanel && " +
                    "!isPickerShowing && !isGuideOverlayShowing && !creditsPanelForeground()"
            )
        )
        assertTrue(
            "Native's focusControlsPrimary is a no-op while the panel is foreground",
            native.contains("private fun focusControlsPrimary() { if (creditsPanelForeground()) return")
        )
        assertTrue(
            "Native's restoreControlsFocus also refuses while the panel is foreground",
            native.contains(
                "private fun restoreControlsFocus() { if (!controlsVisible || showSettingsPanel || " +
                    "isPickerShowing) return if (infoPanel.visibility == View.VISIBLE) return " +
                    "if (creditsPanelForeground()) return focusControlsPrimary() }"
            )
        )
        assertTrue(
            "Native's surface focus hand-back repark focus in the panel",
            native.contains(
                "if (hasFocus && creditsPanelForeground()) { if (::bywUi.isInitialized) " +
                    "bywUi.focusFirst() }"
            )
        )
        assertTrue(
            "Native's direct UP/DOWN and LEFT/RIGHT focus moves skip when the panel is up",
            Regex(
                Regex.escape("if (!creditsPanelForeground()) {") +
                    "\\s*(?:" +
                    Regex.escape("if (btnSkipIntro.visibility == View.VISIBLE) { btnSkipIntro.requestFocus() }") +
                    "|" +
                    Regex.escape(
                        "if (btnSkipIntro.visibility == View.VISIBLE) { btnSkipIntro.requestFocus() } " +
                            "else { controlsOverlay.requestFocus() }"
                    ) +
                    ")"
            ).containsMatchIn(native)
        )
        assertTrue(
            "MPV's chrome focus gate excludes the credits panel",
            mpv.contains("override fun chromeMayTakeFocus(): Boolean = bywUi?.isVisible != true")
        )
        assertTrue(
            "MPV's panel-close focus hand-backs return to the BYW panel instead of play/pause",
            Regex(
                Regex.escape("if (bywUi?.isVisible == true) bywUi?.focusFirst() else playPauseButton?.requestFocus()")
            ).findAll(mpv).count() >= 2
        )
        assertTrue(
            "the shared chrome still asks its host before taking focus on show",
            chrome.contains("private fun focusControls() { if (!host.chromeMayTakeFocus()) return")
        )
    }

    @Test
    fun `MPV has no skip-prompt confirm leg to gate over the panel`() {
        val dispatch = mpv.substringAfter("override fun dispatchKeyEvent(event: KeyEvent): Boolean {")
        val branch = dispatch
            .substringAfter("if (bywUi?.isVisible == true) {")
            .substringBefore("if (mpvScrubDirection != 0) {")
        assertFalse(
            "the MPV BYW dispatch branch has no skip-prompt ownership to exclude",
            branch.contains("skipPromptOwnsConfirm") || branch.contains("btnSkipIntro")
        )
        assertTrue(
            "MPV suppresses the skip prompt itself while the panel is visible",
            mpv.contains("bywUi?.isVisible != true")
        )
    }

    private fun normalized(relative: String): String =
        source(relative).replace(Regex("\\s+"), " ")

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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
        const val ROOT = "com/kennyb1201/kbstream/ui/player/"
        const val NATIVE = ROOT + "NativePlayerActivity.kt"
        const val MPV = ROOT + "MpvPlayerActivity.kt"
        const val EXTERNAL = ROOT + "ExternalPlayerActivity.kt"
        const val CHROME = ROOT + "PlayerChrome.kt"
    }
}
