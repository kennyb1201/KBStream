package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate
import com.kennyb1201.kbstream.data.iptv.claimPreview
import com.kennyb1201.kbstream.data.iptv.claimTune
import com.kennyb1201.kbstream.data.iptv.tunePrepareAllowedForCapturedLease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class B6LiveTuneRemainderTest {

    @Test
    fun `superseded captured lease cannot prepare or load while cap1 keeps one socket`() {
        val gate = LiveStreamConnectionGate(maxConnectionsPerHost = 1)
        val url = "https://cap1-one-socket.test/live/a.m3u8"

        var previewCancelled = 0
        val preview = gate.claimPreview(url) { previewCancelled++ }
        assertTrue(preview != null)
        assertEquals(1, gate.activeConnectionCount(url))
        assertNull("prefetch cannot take the only provider slot", gate.tryClaimPrefetch(url))

        val oldTune = gate.claimTune(url)
        assertTrue("tune always wins the slot", oldTune != null)
        assertEquals("preview socket is cancelled on tune", 1, previewCancelled)
        assertEquals("cap1 keeps one active tune socket", 1, gate.activeConnectionCount(url))

        var oldTuneStopped = 0
        gate.armSupersede(oldTune!!) { oldTuneStopped++ }
        val newTune = gate.claimTune(url)
        assertTrue(newTune != null)
        assertEquals("superseded tune callback stops the old player", 1, oldTuneStopped)
        assertEquals("new tune is still the only active socket", 1, gate.activeConnectionCount(url))

        // A posted prepare captured oldTune before newTune claimed. It must not
        // be authorized by the active newTune lease.
        assertFalse(tunePrepareAllowedForCapturedLease(oldTune, gate))
        assertTrue(tunePrepareAllowedForCapturedLease(newTune, gate))

        // MPV load doors apply the same captured-lease rule, plus lifecycle.
        assertFalse(mpvLoadDoorAllowed(false, false, true, oldTune, gate))
        assertTrue(mpvLoadDoorAllowed(false, false, true, newTune, gate))
        assertFalse("live without a lease cannot load", mpvLoadDoorAllowed(false, false, true, null, gate))
        assertTrue("VOD is not lease gated", mpvLoadDoorAllowed(false, false, false, null, gate))
        assertFalse("finishing activity cannot load", mpvLoadDoorAllowed(true, false, false, null, gate))
        assertFalse("destroyed activity cannot load", mpvLoadDoorAllowed(false, true, false, null, gate))
    }
}
