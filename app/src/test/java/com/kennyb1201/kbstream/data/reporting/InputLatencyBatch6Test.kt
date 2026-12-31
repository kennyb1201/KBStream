package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 6 input-lag instruments (2026-12-30): repeats, touch, keydown to focus
 * and scroll settle are sampled beside the original press-to-frame number.
 */
class InputLatencyBatch6Test {

    private fun ms(n: Long) = n * 1_000_000L

    @Test
    fun `a repeat is sampled separately from the first press`() {
        InputLatency.reset()
        InputLatency.press(ms(1_000))
        InputLatency.frame(ms(1_012))
        InputLatency.repeat(ms(1_100))
        InputLatency.frame(ms(1_135))
        assertEquals(
            "input: presses=1 n=1 p50=12ms p95=12ms max=12ms over33=0 stale=0 " +
                "repeats=1 repeatN=1 repeatP95=35ms",
            InputLatency.line()
        )
    }

    @Test
    fun `a touch down is sampled with the same frame pairing`() {
        InputLatency.reset()
        InputLatency.touch(ms(2_000))
        InputLatency.frame(ms(2_028))
        val line = InputLatency.line()
        assertTrue(line, line != null && line.contains("n=1 p50=28ms"))
        assertTrue(line, line!!.contains("touches=1"))
    }

    @Test
    fun `key down to focus gain prints its own sample`() {
        InputLatency.reset()
        InputLatency.keyDown(ms(3_000))
        InputLatency.focusGain(ms(3_042))
        assertEquals(
            "input: presses=0 n=0 p50=0ms p95=0ms max=0ms over33=0 stale=0 " +
                "keyFocusN=1 keyFocusP95=42ms",
            InputLatency.line()
        )
    }

    @Test
    fun `scroll start to settle prints its own sample`() {
        InputLatency.reset()
        InputLatency.scrollNote(scrolling = true, nowNs = ms(4_000))
        InputLatency.scrollNote(scrolling = false, nowNs = ms(4_130))
        assertEquals(
            "input: presses=0 n=0 p50=0ms p95=0ms max=0ms over33=0 stale=0 " +
                "scrollSettleN=1 scrollSettleP95=130ms",
            InputLatency.line()
        )
    }

    @Test
    fun `the instruments are wired into the app`() {
        val root = generateSequence(File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
            .flatMap { dir ->
                sequenceOf(File(dir, "app/src/main/java"), File(dir, "src/main/java"))
            }
            .first { it.isDirectory }
        fun source(path: String): String = File(root, path).readText()
        val activity = source("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(activity.contains("override fun dispatchTouchEvent"))
        assertTrue(activity.contains("InputLatency.touch(System.nanoTime())"))
        assertTrue(activity.contains("InputLatency.repeat(System.nanoTime())"))
        assertTrue(activity.contains("InputLatency.focusGain(System.nanoTime())"))
        val meter = source("com/kennyb1201/kbstream/ui/components/ScrollFrameMeter.kt")
        assertTrue(meter.contains("InputLatency.scrollNote(scrolling, System.nanoTime())"))
        val trace = source("com/kennyb1201/kbstream/data/reporting/RecompositionTrace.kt")
        assertTrue(trace.contains("const val SURFACE_GUIDE_ROOT"))
        assertTrue(trace.contains("const val SURFACE_CW"))
        assertTrue(trace.contains("const val SURFACE_UPCOMING"))
        val home = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        assertTrue(home.contains("RecompositionTrace.SURFACE_CW"))
        assertTrue(home.contains("RecompositionTrace.SURFACE_UPCOMING"))
        val guide = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
        assertTrue(guide.contains("RecompositionTrace.SURFACE_GUIDE_ROOT"))
        val catalog = source("com/kennyb1201/kbstream/ui/home/CatalogGridScreen.kt")
        assertTrue(catalog.contains("RecompositionTrace.SURFACE_CATALOG"))
    }
}
