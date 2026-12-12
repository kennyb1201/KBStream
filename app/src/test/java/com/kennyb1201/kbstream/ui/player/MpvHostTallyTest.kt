package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 6918 MPV walk: three open failures on `*.tb-cdn.io`, all on the same CDN
 * family, and the AIOStreams row that played was never reached.
 *
 * The tally ends a domain after two failures, so the rest of that family is
 * skipped instead of spending the source budget on it.
 */
class MpvHostTallyTest {

    @Test
    fun `the edge name is not the unit a CDN fails in`() {
        assertEquals(
            "tb-cdn.io",
            MpvHostTally.registrableDomain("nexus-302.snam.tb-cdn.io")
        )
        assertEquals(
            "the same domain is the same key for the second edge",
            MpvHostTally.registrableDomain("nexus-302.snam.tb-cdn.io"),
            MpvHostTally.registrableDomain("nexus-296.snam.tb-cdn.io")
        )
        assertEquals("example.com", MpvHostTally.registrableDomain("EXAMPLE.com:8443"))
        assertEquals("a plain IP is its own service", "10.0.0.4", MpvHostTally.registrableDomain("10.0.0.4"))
    }

    @Test
    fun `two failures on one family end it, and a different host still tries`() {
        val fails = mutableMapOf<String, Int>()
        assertEquals(
            1,
            MpvHostTally.noteFailure(fails, "nexus-302.snam.tb-cdn.io")
        )
        assertFalse(
            "one failure is not enough to end the family",
            MpvHostTally.isEnded(fails, "nexus-296.snam.tb-cdn.io")
        )
        assertEquals(
            2,
            MpvHostTally.noteFailure(fails, "nexus-296.snam.tb-cdn.io")
        )
        assertTrue(
            "the family is ended for the rest of the session",
            MpvHostTally.isEnded(fails, "nexus-999.snam.tb-cdn.io")
        )
        assertFalse(
            "a different service still gets its turn",
            MpvHostTally.isEnded(fails, "cdn.example.net")
        )
    }

    @Test
    fun `an unknown host is not evidence`() {
        val fails = mutableMapOf<String, Int>()
        assertEquals(0, MpvHostTally.noteFailure(fails, null))
        assertEquals(0, MpvHostTally.noteFailure(fails, "  "))
        assertTrue("nothing was recorded", fails.isEmpty())
        assertFalse(MpvHostTally.isEnded(fails, null))
    }
}
