package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch E1: the chrome fits a narrow 360dp portrait window.
 *
 * The panels keep their designed widths on a wide screen and clamp to the
 * window minus the margins when the window is smaller. The shared control bar
 * scrolls sideways in the layout because twelve 48dp touch targets cannot fit
 * in 360dp.
 */
class PlayerFitTest {

    @Test
    fun `wide windows keep the designed panel widths`() {
        // 800dp wide at density 2.
        assertEquals(1040, PlayerFit.clampedWidthPx(520, 1600, 16, 2f))
        assertEquals(720, PlayerFit.clampedWidthPx(360, 1600, 24, 2f))
        assertEquals(840, PlayerFit.clampedWidthPx(420, 1600, 16, 2f))
    }

    @Test
    fun `a 360dp window clamps every panel inside its margins`() {
        // 360dp wide at density 3 = 1080px.
        // Settings keeps its designed 360dp? No: 24dp margin each side leaves 312dp.
        assertEquals(936, PlayerFit.clampedWidthPx(360, 1080, 24, 3f))
        // INFO and picker leave 16dp each side = 328dp.
        assertEquals(984, PlayerFit.clampedWidthPx(520, 1080, 16, 3f))
        assertEquals(984, PlayerFit.clampedWidthPx(420, 1080, 16, 3f))
    }

    @Test
    fun `an unknown zero window does not shrink anything`() {
        assertEquals(1040, PlayerFit.clampedWidthPx(520, 0, 16, 2f))
        assertEquals(720, PlayerFit.clampedWidthPx(360, 0, 24, 2f))
    }

    @Test
    fun `the shared control bar scrolls sideways on a narrow window`() {
        val chrome = read("res/layout/player_chrome.xml")
        val cluster = chrome.substringAfter("<!-- Control bar:")
        assertTrue(
            "the control bar sits in a HorizontalScrollView",
            cluster.substringBefore("<LinearLayout")
                .contains("<HorizontalScrollView")
        )
        val scroller = cluster.substringAfter("<HorizontalScrollView")
            .substringBefore(">")
        assertTrue("it fills the viewport on a wide screen", scroller.contains("android:fillViewport=\"true\""))
        assertTrue("and draws no scrollbar", scroller.contains("android:scrollbars=\"none\""))
        assertTrue(
            "the buttons stay in one row inside the scroller",
            cluster.contains("android:orientation=\"horizontal\"")
        )
        assertTrue(
            "the cluster background and 10dp gap stay on the bar itself",
            cluster.contains("android:background=\"@drawable/player_cluster_bg\"") &&
                cluster.contains("android:layout_marginTop=\"10dp\"")
        )
    }

    @Test
    fun `both engines clamp the panels at bind and on rotation`() {
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt").forEach { engine ->
            val source = read("java/com/kennyb1201/kbstream/ui/player/$engine")
            val calls = source.split("PlayerFit.fitPanels(").size - 1
            assertTrue("$engine clamps the panels at bind and on rotation", calls >= 2)
            val config = source.substringAfter("override fun onConfigurationChanged(")
                .substringBefore("\n    }\n")
            assertTrue(
                "$engine re-clamps after a rotation",
                config.contains("PlayerFit.fitPanels(")
            )
        }
    }

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source root not found for $relative")
    }
}
