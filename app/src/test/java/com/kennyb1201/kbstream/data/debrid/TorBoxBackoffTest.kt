package com.kennyb1201.kbstream.data.debrid

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The wait between a resolve's attempts (spec F2).
 *
 * Both tails used to sleep a flat 1.2 s, and the file list after a create slept
 * it on a thread that could not be cancelled. The first retry is 300 ms now -
 * TorBox registering a torrent is a beat, not a second - and the cap is where
 * the old flat wait was, so the worst case did not get worse. Pinned because
 * this number trades the viewer's wait against a failed play.
 */
class TorBoxBackoffTest {

    @Test
    fun `the first retry is 300 ms, then 600, then the old 1_200 cap`() {
        assertEquals(listOf(300L, 600L), TorBoxBackoff.scheduleMs())
        assertEquals(300L, TorBoxBackoff.delayMs(1))
        assertEquals(600L, TorBoxBackoff.delayMs(2))
    }

    @Test
    fun `the schedule clamps to the cap and to the first step`() {
        assertEquals("a fourth attempt waits the cap, not 2.4 s", 1_200L, TorBoxBackoff.delayMs(3))
        assertEquals(1_200L, TorBoxBackoff.delayMs(9))
        assertEquals("a zero or negative retry is the first step", 300L, TorBoxBackoff.delayMs(0))
        assertEquals(300L, TorBoxBackoff.delayMs(-3))
    }

    @Test
    fun `the worst case is no longer than the flat wait it replaced`() {
        val total = TorBoxBackoff.scheduleMs().sum()
        assertEquals("300 + 600, not 1.2 + 1.2", 900L, total)
        assertEquals(3, TorBoxBackoff.ATTEMPTS)
    }
}
