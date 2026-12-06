package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The live playback rows of the INFO panel (2026-12-06).
 *
 * Pinned here because the two activities cannot be driven from a JVM test: what
 * is worth holding still is the shape of each row - a dash instead of a fake
 * zero, a rate beside the dropped count, no rows that would be noise on a
 * healthy session.
 */
class PlayerInfoStatsTest {

    @Test
    fun `buffer is the distance ahead of the playhead`() {
        assertEquals(12_400L, PlayerInfoStats.bufferAheadMs(20_000L, 7_600L))
        assertEquals("Buffer: 12.4s ahead", PlayerInfoStats.bufferLine(12_400L))
    }

    @Test
    fun `a momentary negative buffer reads as a dash, not as a negative number`() {
        assertEquals(0L, PlayerInfoStats.bufferAheadMs(9_000L, 10_000L))
        assertEquals("Buffer: —", PlayerInfoStats.bufferLine(0L))
    }

    @Test
    fun `a clean session has no dropped-frames row`() {
        assertNull(PlayerInfoStats.droppedLine(droppedFrames = 0, positionMs = 600_000L))
    }

    @Test
    fun `dropped frames come with a per-minute rate`() {
        assertEquals(
            "Dropped frames: 30 (15/min)",
            PlayerInfoStats.droppedLine(droppedFrames = 30, positionMs = 120_000L)
        )
    }

    @Test
    fun `dropped frames before any playback report only the count`() {
        assertEquals(
            "Dropped frames: 4",
            PlayerInfoStats.droppedLine(droppedFrames = 4, positionMs = 0L)
        )
    }

    @Test
    fun `speed only appears when it is not normal`() {
        assertNull(PlayerInfoStats.speedLine(1f))
        assertEquals("Speed: 1.25×", PlayerInfoStats.speedLine(1.25f))
        assertEquals("Speed: 2×", PlayerInfoStats.speedLine(2f))
    }

    @Test
    fun `a frame rate the file does not declare is not invented`() {
        assertNull(PlayerInfoStats.frameRateLine(0f))
        assertNull(PlayerInfoStats.frameRateLine(Float.NaN))
        assertEquals("Frame rate: 23.98 fps", PlayerInfoStats.frameRateLine(23.976f))
        assertEquals("Frame rate: 25 fps", PlayerInfoStats.frameRateLine(25f))
    }

    @Test
    fun `the audio offset row only appears when there is an offset`() {
        assertNull(PlayerInfoStats.audioOffsetLine(0))
        assertEquals("A/V offset: +250 ms", PlayerInfoStats.audioOffsetLine(250))
        assertEquals("A/V offset: -400 ms", PlayerInfoStats.audioOffsetLine(-400))
    }
}
