package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A (Intro/outro/recap skip correctness) wheelhouse contract pins. */
class IntroSkipBatchAContractTest {

    private val mpv = source("ui/player/MpvPlayerActivity.kt")
    private val native = source("ui/player/NativePlayerActivity.kt")
    private val chrome = source("ui/player/PlayerChrome.kt")

    @Test
    fun `A1 panels suppress the button but never the auto-skip`() {
        val update = mpv.substringAfter("private fun updateSkipPrompt(")
            .substringBefore("private fun autoSkipSegment(")
        assertTrue(update.contains("AutoSkipRules.activeSegment(effectiveIntroStamps(), positionMs, durationMs)"))
        assertTrue(update.contains("val covered = skipPromptCoveredByPanel()"))
        assertTrue(update.contains("if (autoSkipSegment(matching, durationMs)) return"))
        assertTrue(update.contains("if (covered) hideSkipPrompt() else bar.setSkipIntro("))
        assertTrue(mpv.contains("private fun skipPromptCoveredByPanel(): Boolean ="))
        val nativePoller = native.substringAfter("private val introStampRunnable = object : Runnable {")
            .substringBefore("private fun startIntroStampPolling()")
        assertTrue(nativePoller.contains("val covered = skipPromptCoveredByPanel()"))
        assertTrue(nativePoller.contains("AutoSkipRules.activeSegment(effectiveIntroStamps(), posMs, durationMs)"))
    }

    @Test
    fun `A2 both manual skip paths use targetMs`() {
        val nativeSkip = native.substringAfter("override fun onChromeSkipIntro()")
            .substringBefore("override fun chromeTitleInfo(")
        assertTrue(nativeSkip.contains("AutoSkipRules.targetMs(stamp, effectiveIntroStamps(), durationMs)"))
        val mpvSkip = mpv.substringAfter("private fun seekPastSegment(")
            .substringBefore("private fun seekTo(")
        assertTrue(mpvSkip.contains("AutoSkipRules.targetMs(stamp, effectiveIntroStamps(), durationMs)"))
    }

    @Test
    fun `A3 both pollers share activeSegment priority`() {
        assertTrue(mpv.contains("AutoSkipRules.activeSegment("))
        assertTrue(native.contains("AutoSkipRules.activeSegment("))
    }

    @Test
    fun `A4 already auto-skipped segment is re-offered instead of hidden`() {
        val offered = native.substringAfter("private fun onIntroStampOffered(")
            .substringBefore("private fun skipPromptCoveredByPanel(")
        assertTrue(offered.contains("if (!autoSkippedSegments.add(AutoSkipRules.key(stamp))) return"))
        assertTrue(offered.contains("activeIntroStampBacking = null"))
    }

    @Test
    fun `A5 auto-skip clears active row and source switch re-derives prompt`() {
        val auto = mpv.substringAfter("private fun autoSkipSegment(")
            .substringBefore("private fun performSkip(")
        assertTrue(auto.contains("activeSkipStamp = null"))
        val perform = mpv.substringAfter("private fun performSkip(")
            .substringBefore("private fun showWrongTimingConfirm(")
        assertTrue(perform.contains("activeSkipStamp = null"))
        val switched = native.substringAfter("autoSkippedSegments.clear()")
            .substringBefore("fromActorReturn = false")
        assertTrue(switched.contains("activeIntroStamp = null"))
        assertTrue(switched.contains("btnSkipIntro.visibility = View.GONE"))
    }

    @Test
    fun `A6 chapter guesses never time the panel`() {
        val helper = source("ui/player/ChapterSkipStamps.kt")
        assertTrue(helper.contains("plausiblePosition"))
        val rule = source("ui/player/AutoSkipRules.kt")
        assertTrue(rule.contains("if (stamp.source == IntroDbSource.ChapterTitles) return false"))
    }

    @Test
    fun `A7 prompt appearance keeps focus and hide restores it`() {
        assertTrue(chrome.contains("private var skipFocusReturn: View? = null"))
        assertTrue(chrome.contains("private fun restoreSkipPromptFocus()"))
        assertTrue(chrome.contains("if (wasFocused && isVisible) restoreSkipPromptFocus()"))
        assertTrue(native.contains("private var skipPromptFocusReturn: View? = null"))
        assertTrue(native.contains("addOnGlobalFocusChangeListener"))
        assertTrue(native.contains("private fun restoreFocusAfterSkipPromptHide()"))
        assertFalse(native.contains("btnSkipIntro.addOnLayoutChangeListener"))
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "app/src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
                val plain = File(dir, "$prefix" + "src/main/java/com/kennyb1201/kbstream/$relative")
                if (plain.isFile) return plain.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("missing source $relative")
    }
}
