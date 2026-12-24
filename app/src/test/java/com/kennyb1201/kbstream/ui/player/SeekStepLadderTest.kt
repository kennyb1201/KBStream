package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The escalating quick-seek steps (2026-12-06).
 *
 * The rule is pinned here rather than through a player because it is the whole
 * decision: one press is short, a run of presses climbs, and a pause starts
 * over. The players only supply the clock and apply the number.
 */
class SeekStepLadderTest {

    @Test
    fun `the first press of a burst is the ten-second step`() {
        val first = SeekStepLadder.next(previous = null, nowMs = 5_000L)
        assertEquals(0, first.index)
        assertEquals(10_000L, SeekStepLadder.stepMs(first))
    }

    @Test
    fun `each press inside the window climbs one step`() {
        var state = SeekStepLadder.next(previous = null, nowMs = 0L)
        state = SeekStepLadder.next(state, nowMs = 500L)
        assertEquals(30_000L, SeekStepLadder.stepMs(state))
        state = SeekStepLadder.next(state, nowMs = 1_000L)
        assertEquals(60_000L, SeekStepLadder.stepMs(state))
        state = SeekStepLadder.next(state, nowMs = 1_500L)
        assertEquals(180_000L, SeekStepLadder.stepMs(state))
        state = SeekStepLadder.next(state, nowMs = 2_000L)
        assertEquals(600_000L, SeekStepLadder.stepMs(state))
    }

    @Test
    fun `the ladder stops at ten minutes instead of wrapping`() {
        var state: SeekStepLadder.State? = null
        repeat(12) { index ->
            state = SeekStepLadder.next(state, nowMs = index * 100L)
        }
        assertEquals(SeekStepLadder.STEPS_MS.lastIndex, state?.index)
        assertEquals(600_000L, SeekStepLadder.stepMs(state!!))
    }

    @Test
    fun `a press after the window starts a new burst`() {
        var state = SeekStepLadder.next(previous = null, nowMs = 0L)
        state = SeekStepLadder.next(state, nowMs = 400L)
        assertEquals(30_000L, SeekStepLadder.stepMs(state))
        val later = SeekStepLadder.next(
            state,
            nowMs = state.atMs + SeekStepLadder.BURST_WINDOW_MS + 1L
        )
        assertEquals(0, later.index)
        assertEquals(10_000L, SeekStepLadder.stepMs(later))
    }

    @Test
    fun `a press exactly at the edge still belongs to the burst`() {
        val first = SeekStepLadder.next(previous = null, nowMs = 1_000L)
        val edge = SeekStepLadder.next(first, nowMs = 1_000L + SeekStepLadder.BURST_WINDOW_MS)
        assertEquals(1, edge.index)
        assertEquals(30_000L, SeekStepLadder.stepMs(edge))
    }

    @Test
    fun `a clock that went backwards starts over rather than jumping`() {
        val first = SeekStepLadder.next(previous = null, nowMs = 10_000L)
        val second = SeekStepLadder.next(first, nowMs = 10_300L)
        val rewound = SeekStepLadder.next(second, nowMs = 200L)
        assertEquals(0, rewound.index)
        assertEquals(10_000L, SeekStepLadder.stepMs(rewound))
    }

    @Test
    fun `a reversal back down the ladder keeps the step it reached`() {
        // Deliberate behavior (Kenny decision 2): both directions share one
        // ladder, so walking forward to the ten-minute step and reversing does
        // not drop back to ten seconds - it jumps ten minutes back.
        var state = SeekStepLadder.next(previous = null, nowMs = 0L)
        repeat(4) { index ->
            state = SeekStepLadder.next(state, nowMs = (index + 1) * 200L)
        }
        assertEquals(600_000L, SeekStepLadder.stepMs(state))
        val reverse = SeekStepLadder.next(state, nowMs = 1_200L)
        assertEquals("the reversal keeps the last step", 600_000L, SeekStepLadder.stepMs(reverse))
        assertEquals("and the burst continues from the same rung", 4, reverse.index)
    }

    @Test
    fun `both engines apply the shared ladder with the press direction`() {
        val native = read("NativePlayerActivity.kt")
        val mpv = read("MpvPlayerActivity.kt")
        assertTrue(
            "the main player multiplies the shared step by the direction",
            native.contains("nextQuickSeekStepMs() * scrubDirection")
        )
        assertTrue(
            "MPV multiplies the shared step by the direction",
            mpv.contains("stepMs * direction")
        )
        listOf("NativePlayerActivity.kt" to native, "MpvPlayerActivity.kt" to mpv).forEach {
            (name, source) ->
            assertTrue(
                "$name reads the one shared ladder",
                source.contains("SeekStepLadder.next(")
            )
        }
    }

    private fun read(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/ui/player/$name"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source root not found for $name")
    }
}
