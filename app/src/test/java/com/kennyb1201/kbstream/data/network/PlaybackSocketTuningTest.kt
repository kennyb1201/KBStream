package com.kennyb1201.kbstream.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The receive-window gate (F1, spec 2026-12-08).
 *
 * The decision is the entire risk of this feature: asking for a big SO_RCVBUF
 * turns off the kernel's receive-window autotuning, so a wrong "ask" makes a
 * nearby fast host slower than it was. These pin the three cases that matter -
 * the grant beats the ceiling, it does not, and the ceiling cannot be read.
 */
class PlaybackSocketTuningTest {

    @Test
    fun `ask only when the box grants more than its autotuning ceiling`() {
        assertTrue(
            "an 8 MB grant over a 6 MB ceiling is the case the fork measured",
            PlaybackSocketTuning.decide(requested = 8_388_608, granted = 8_388_608, ceiling = 6_291_456)
        )
        assertFalse(
            "granting exactly the ceiling buys nothing and costs autotuning",
            PlaybackSocketTuning.decide(requested = 8_388_608, granted = 6_291_456, ceiling = 6_291_456)
        )
        assertFalse(
            "a capped grant is the default window with extra steps",
            PlaybackSocketTuning.decide(requested = 8_388_608, granted = 2_097_152, ceiling = 6_291_456)
        )
    }

    @Test
    fun `with no readable ceiling, only a full grant is asked for`() {
        assertTrue(
            PlaybackSocketTuning.decide(requested = 8_388_608, granted = 8_388_608, ceiling = null)
        )
        assertFalse(
            PlaybackSocketTuning.decide(requested = 8_388_608, granted = 4_194_304, ceiling = null)
        )
        assertFalse(
            "a probe that could not set the option reports zero, which is never asked for",
            PlaybackSocketTuning.decide(requested = 8_388_608, granted = 0, ceiling = null)
        )
    }

    @Test
    fun `the decision line names the numbers and carries nothing else`() {
        val line = PlaybackSocketTuning.Decision(
            requested = 8_388_608,
            granted = 8_388_608,
            ceiling = null,
            used = true
        ).line
        assertEquals(
            "PLAYBACK: socket rx requested=8388608 granted=8388608 ceiling=? used=true",
            line
        )
        assertFalse("no slashes, hosts or headers in the paste", line.contains("://"))
    }

    @Test
    fun `the decision is made once per process`() {
        assertSame(PlaybackSocketTuning.decision, PlaybackSocketTuning.decision)
        assertSame(PlaybackSocketTuning.socketFactory, PlaybackSocketTuning.socketFactory)
    }

    @Test
    fun `playback sockets carry TCP_NODELAY`() {
        val socket = PlaybackSocketTuning.socketFactory.createSocket()
        try {
            assertTrue("Nagle's delay is a whole round trip on a ranged read", socket.tcpNoDelay)
        } finally {
            socket.close()
        }
    }

    @Test
    fun `the requested window is the 8 MB class`() {
        assertEquals(8 * 1024 * 1024, PlaybackSocketTuning.REQUESTED_RX_BYTES)
    }
}
