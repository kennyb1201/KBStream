package com.kennyb1201.kbstream.ui.player

import android.view.KeyEvent
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The INFO readout scrolls (2026-12-10).
 *
 * A readout longer than the screen used to be unreadable past the bottom edge on
 * both engines: the panel is a ScrollView with no focusable child, and the main
 * player's own key listener answered every D-pad press with `true`, so no press
 * ever scrolled. This file proves the arithmetic that replaced that, and pins
 * each engine to it - the two panels must scroll alike, because they are the
 * same readout to a viewer.
 */
class InfoPanelScrollContractTest {

    private val native by lazy { read(NATIVE_ACTIVITY) }
    private val mpv by lazy { read(MPV_ACTIVITY) }

    // ── the arithmetic ────────────────────────────────────────────────────

    @Test
    fun `down moves a couple of rows, up moves back the same distance`() {
        val line = 30
        val down = InfoPanelScroll.deltaPx(InfoPanelScroll.Step.LINE_DOWN, line, 900)
        val up = InfoPanelScroll.deltaPx(InfoPanelScroll.Step.LINE_UP, line, 900)
        assertEquals("one press is a few rows, not a page", line * 2, down)
        assertEquals("and up is exactly the way back", -down, up)
    }

    @Test
    fun `a page keeps one row of overlap and stays inside the screen`() {
        val line = 30
        val page = 900
        val down = InfoPanelScroll.deltaPx(InfoPanelScroll.Step.PAGE_DOWN, line, page)
        assertEquals("a page is the screen less one row", page - line, down)
        assertTrue("and never a whole readout at once", down < page)
        assertEquals(
            "up is the way back",
            -down,
            InfoPanelScroll.deltaPx(InfoPanelScroll.Step.PAGE_UP, line, page)
        )
    }

    @Test
    fun `an unmeasured panel still moves by a row instead of nothing`() {
        // A hint press can land before layout; a zero-height panel must not turn
        // the press into a no-op that looks like "this panel does not scroll".
        assertEquals(
            "a zero-height panel still steps one row",
            InfoPanelScroll.LINES_PER_PRESS,
            InfoPanelScroll.deltaPx(InfoPanelScroll.Step.LINE_DOWN, 1, 0)
        )
        assertTrue(
            "and a page on that panel is at least a row",
            InfoPanelScroll.deltaPx(InfoPanelScroll.Step.PAGE_DOWN, 0, 0) >= 1
        )
        assertTrue(
            "a negative line height cannot reverse the press",
            InfoPanelScroll.deltaPx(InfoPanelScroll.Step.LINE_DOWN, -40, 900) > 0
        )
    }

    @Test
    fun `only the four scrolling keys are named`() {
        assertEquals(
            InfoPanelScroll.Step.LINE_DOWN,
            InfoPanelScroll.stepFor(KeyEvent.KEYCODE_DPAD_DOWN)
        )
        assertEquals(
            InfoPanelScroll.Step.LINE_UP,
            InfoPanelScroll.stepFor(KeyEvent.KEYCODE_DPAD_UP)
        )
        assertEquals(
            InfoPanelScroll.Step.PAGE_DOWN,
            InfoPanelScroll.stepFor(KeyEvent.KEYCODE_PAGE_DOWN)
        )
        assertEquals(
            InfoPanelScroll.Step.PAGE_UP,
            InfoPanelScroll.stepFor(KeyEvent.KEYCODE_PAGE_UP)
        )
        // The keys with their own meaning on this panel stay unclaimed: OK and
        // Back close it, LEFT/RIGHT are not the readout's business.
        assertNull("OK", InfoPanelScroll.stepFor(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull("ENTER", InfoPanelScroll.stepFor(KeyEvent.KEYCODE_ENTER))
        assertNull("BACK", InfoPanelScroll.stepFor(KeyEvent.KEYCODE_BACK))
        assertNull("LEFT", InfoPanelScroll.stepFor(KeyEvent.KEYCODE_DPAD_LEFT))
        assertNull("RIGHT", InfoPanelScroll.stepFor(KeyEvent.KEYCODE_DPAD_RIGHT))
    }

    // ── both engines take the keys ────────────────────────────────────────

    @Test
    fun `the main player's readout scrolls instead of swallowing the D-pad`() {
        val listener = native.substringAfter("infoPanel.setOnKeyListener { _, keyCode, event ->")
            .substringBefore("\n        }")
        assertTrue(
            "the panel still closes on OK",
            listener.contains("hideInfoPanel(); showControls(); true")
        )
        listOf(
            "KeyEvent.KEYCODE_DPAD_UP",
            "KeyEvent.KEYCODE_DPAD_DOWN",
            "KeyEvent.KEYCODE_PAGE_UP",
            "KeyEvent.KEYCODE_PAGE_DOWN"
        ).forEach { key ->
            assertTrue("$key still falls into the swallow-only branch", listener.contains(key))
        }
        assertTrue(
            "and the press scrolls the panel",
            listener.contains("InfoPanelScroll.stepFor(keyCode)?.let { scrollInfoPanel(it) }")
        )
    }

    @Test
    fun `the MPV readout scrolls from its own key gate`() {
        val gate = mpv.substringAfter("if (infoPanelVisible) {")
            .substringBefore("return super.dispatchKeyEvent(event)")
        assertTrue(
            "the gate asks the shared arithmetic which key this is",
            gate.contains("InfoPanelScroll.stepFor(event.keyCode)")
        )
        assertTrue("and scrolls the panel", gate.contains("scrollInfoPanel(step)"))
        assertTrue(
            "only on the press, so a held key scrolls on its repeats",
            gate.contains("event.action == KeyEvent.ACTION_DOWN")
        )
    }

    @Test
    fun `both engines scroll the same view through the same arithmetic`() {
        listOf("main player" to native, "MPV" to mpv).forEach { (engine, source) ->
            val body = source.substringAfter("private fun scrollInfoPanel(step: InfoPanelScroll.Step) {")
                .substringBefore("\n    }")
            assertTrue(
                "$engine does not use the shared arithmetic",
                body.contains("InfoPanelScroll.deltaPx(step, linePx, pagePx)")
            )
            assertTrue("$engine never moves the panel", body.contains(".scrollBy(0,"))
            assertTrue(
                "$engine measures its rows from the panel's own text",
                body.contains("fontMetricsInt")
            )
            assertTrue(
                "$engine scrolls a page the size of the box on screen",
                body.contains("paddingTop")
            )
        }
    }

    private fun read(relative: String): String {
        val file = File(findMainSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainSourceRoot(): File {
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
        const val NATIVE_ACTIVITY = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV_ACTIVITY = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
    }
}
