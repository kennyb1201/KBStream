package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D (skip prompt parity and UX) contract pins. */
class IntroSkipBatchDContractTest {

    private val mpv = source("ui/player/MpvPlayerActivity.kt")
    private val native = source("ui/player/NativePlayerActivity.kt")
    private val chrome = source("ui/player/PlayerChrome.kt")
    private val rules = source("ui/player/AutoSkipRules.kt")
    private val model = source("ui/player/IntroDbModel.kt")
    private val pip = source("ui/player/PipSupport.kt")
    private val xml = resource("layout/player_chrome.xml")

    @Test
    fun `D1 Native no longer swallows UP while a prompt is up`() {
        assertFalse(
            native.contains(
                "if (isOverlayRaisingKey(event.keyCode)) return true"
            )
        )
        assertTrue(native.contains("// D1: UP raises the chrome with the prompt up, matching MPV."))
    }

    @Test
    fun `D2 Back swipe and tap-away dismiss before exiting and stay silent until seek out`() {
        assertTrue(mpv.contains("dismissedSkipKey"))
        assertTrue(native.contains("dismissedSkipKey"))
        assertTrue(mpv.contains("activeSkipStamp != null || chrome?.isSkipIntroVisible == true -> {"))
        assertTrue(native.contains("dismissSkipPrompt()\n                        return"))
        assertTrue(chrome.contains("fun onChromeSkipDismiss() {}"))
        assertTrue(chrome.contains("host.onChromeSkipDismiss()"))
        assertTrue(mpv.contains("if (!controlsVisible && dismissSkipPrompt()) return"))
        assertTrue(native.contains("if (!controlsVisible && dismissSkipPrompt()) return"))
    }

    @Test
    fun `D3 auto-skip notice uses Undo and never pauses`() {
        assertTrue(mpv.contains("chrome?.showSkipNotice(skipNoticeLabel(this, stamp.type)) { undoAutoSkip(key) }"))
        assertTrue(native.contains("chrome?.showSkipNotice(skipNoticeLabel(this, stamp.type)) { undoAutoSkip(key) }"))
        assertTrue(chrome.contains("fun showSkipNotice(label: String, onUndo: () -> Unit)"))
        assertTrue(chrome.contains("fun triggerSkipNoticeUndo(): Boolean"))
        assertTrue(chrome.contains("SKIP_NOTICE_MS = 5_000L"))
        assertTrue(chrome.contains("internal fun skipNoticeLabel(context: Context, type: IntroDbMarkerType): String"))
        assertTrue(chrome.contains("R.string.player_external_skipped"))
        assertTrue(chrome.contains("R.string.app_undo"))
        assertTrue(xml.contains("android:id=\"@+id/chrome_skip_notice\""))
        assertTrue(xml.contains("android:focusable=\"false\""))
        assertTrue(mpv.contains("chrome?.isSkipNoticeVisible == true && !controlsVisible"))
        assertTrue(native.contains("chrome?.isSkipNoticeVisible == true"))
    }

    @Test
    fun `D4 prompt and panel pause layering match on both engines`() {
        assertTrue(mpv.contains("private fun skipPromptCoveredByPanel(): Boolean ="))
        assertTrue(native.contains("private fun skipPromptCoveredByPanel(): Boolean ="))
        assertTrue(mpv.contains("chrome?.isPanelOpen == true"))
        assertTrue(native.contains("chrome?.isPanelOpen == true"))
        assertTrue(chrome.contains("val isPanelOpen: Boolean"))
        assertTrue(chrome.contains("skipButton?.visibility = View.GONE\n        hideSkipNotice()"))
        assertTrue(mpv.contains("// D4: the prompt never paints over raised pause chrome."))
        assertTrue(native.contains("// D4: the prompt never paints over raised pause chrome."))
        val skipIndex = xml.indexOf("@+id/chrome_skip_intro")
        val panelIndex = xml.indexOf("@+id/chrome_panel_extension")
        assertTrue("skip prompt is declared before the panel extension", skipIndex in 0 until panelIndex)
    }

    @Test
    fun `D5 PiP action carries the active segment label`() {
        assertTrue(pip.contains("skipLabel: String? = null"))
        assertTrue(pip.contains("skipLabel"))
        assertFalse(pip.contains("?: \"Skip intro\""))
        assertTrue(model.contains("internal fun IntroDbMarkerType.buttonLabel(context: Context)"))
        assertTrue(mpv.contains("val skipLabel = skipStamp?.type?.buttonLabel(this)"))
        assertTrue(native.contains("val skipLabel = skipStamp?.type?.buttonLabel(this)"))
    }

    @Test
    fun `D6 prompt is a 48dp accented pill with ellipsis and a focus ring`() {
        val skipBlock = xml.substringAfter("@+id/chrome_skip_intro")
            .substringBefore("/>")
        assertTrue(skipBlock.contains("android:minHeight=\"48dp\""))
        assertTrue(skipBlock.contains("android:minWidth=\"48dp\""))
        assertTrue(skipBlock.contains("android:maxWidth=\"360dp\""))
        assertTrue(skipBlock.contains("android:maxLines=\"1\""))
        assertTrue(skipBlock.contains("android:ellipsize=\"end\""))
        assertTrue(chrome.contains("skipButton?.background = accentButtonBackground(root.context, false)"))
        assertTrue(native.contains("accentButtonBackground(this, focused)"))
        assertTrue(xml.contains("@+id/chrome_skip_notice"))
        assertTrue(xml.contains("android:paddingVertical=\"10dp\""))
    }

    @Test
    fun `D7 active segment is single-pass and stamp caches are memoised`() {
        assertTrue(rules.contains("private fun betterStamp("))
        assertTrue(rules.contains("fun activeSegment("))
        assertTrue(mpv.contains("effectiveStampsCache"))
        assertTrue(native.contains("effectiveStampsCache"))
        assertTrue(mpv.contains("if (introDbStamps === effectiveStampsStampsRef"))
        assertTrue(native.contains("if (introDbStamps === effectiveStampsStampsRef"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val root = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (root.isDirectory) {
                    val file = File(root, relative)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun resource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val file = File(dir, "${prefix}src/main/res/$relative")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("resource missing: $relative")
    }
}
