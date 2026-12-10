package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Press-to-picture arithmetic (2026-12-10).
 *
 * The meter exists to settle one disagreement: the viewer says every press waits,
 * and the frame lines say Home's frames carry 5 ms of app work. Both can be true
 * (a slow box drawing a large screen), so the sample has to be taken at the door
 * and the numbers have to be right. Pinned here so a change to the pairing cannot
 * quietly turn a wait into a cost.
 */
class InputLatencyTest {

    private fun ms(n: Long) = n * 1_000_000L

    @Test
    fun `no press means no line`() {
        InputLatency.reset()
        assertNull(InputLatency.line())
    }

    @Test
    fun `one press is measured from the key to the next frame`() {
        InputLatency.reset()
        InputLatency.press(ms(1_000))
        InputLatency.frame(ms(1_032))
        assertEquals(
            "input: presses=1 n=1 p50=32ms p95=32ms max=32ms over33=0 stale=0",
            InputLatency.line()
        )
    }

    @Test
    fun `percentiles and the over-budget count`() {
        InputLatency.reset()
        for (delta in 1..20) {
            InputLatency.press(ms(1_000))
            InputLatency.frame(ms(1_000L + delta))
        }
        // 1ms..20ms, no sample at or over one dropped-and-a-bit frame.
        assertEquals(
            "input: presses=20 n=20 p50=10ms p95=19ms max=20ms over33=0 stale=0",
            InputLatency.line()
        )
        InputLatency.press(ms(2_000))
        InputLatency.frame(ms(2_140))
        assertTrue(InputLatency.line()!!.contains("max=140ms over33=1"))
    }

    @Test
    fun `a frame with no press open is ignored`() {
        InputLatency.reset()
        InputLatency.frame(ms(5_000))
        assertNull(InputLatency.line())
    }

    @Test
    fun `a press never granted a frame cannot poison the next one`() {
        InputLatency.reset()
        // Held down and the window closed: no frame ever consumed this press.
        InputLatency.press(ms(1_000))
        InputLatency.press(ms(90_000))
        InputLatency.frame(ms(90_020))
        // The second press is the one measured - 20ms, not 89000ms.
        assertEquals(
            "input: presses=2 n=1 p50=20ms p95=20ms max=20ms over33=0 stale=1",
            InputLatency.line()
        )
    }

    @Test
    fun `a press still open keeps its first timestamp`() {
        InputLatency.reset()
        // Two frames of the same press: the wait runs from the key, not the frame.
        InputLatency.press(ms(1_000))
        InputLatency.press(ms(1_010))
        InputLatency.frame(ms(1_024))
        assertEquals(24, InputLatency.line()!!.substringAfter("max=").substringBefore("ms").toInt())
    }

    @Test
    fun `the ring keeps the newest samples`() {
        InputLatency.reset()
        repeat(70) { i ->
            InputLatency.press(ms(1_000L + i))
            InputLatency.frame(ms(1_001L + i))
        }
        val line = InputLatency.line()!!
        assertTrue(line.contains("presses=70 n=64"))
        assertTrue(line.contains("p50=1ms"))
    }
}
