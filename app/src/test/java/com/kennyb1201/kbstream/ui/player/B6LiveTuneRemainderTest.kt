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

    @Test
    fun `deferred pending load rechecks captured lease and lifecycle before starting`() {
        val gate = LiveStreamConnectionGate(maxConnectionsPerHost = 1)
        val url = "https://cap1-pending-load.test/live/a.m3u8"
        val oldLease = gate.claimTune(url)
        assertTrue(oldLease != null)
        var stopped = 0
        gate.armSupersede(oldLease!!) { stopped++ }
        val newLease = gate.claimTune(url)
        assertTrue(newLease != null)
        assertEquals(1, stopped)

        val oldRequest = MpvPlayerView.LoadRequest(
            url = url,
            liveContent = true,
            tuneLease = oldLease
        )
        val newRequest = oldRequest.copy(tuneLease = newLease)
        assertFalse(
            "a deferred load whose captured lease was superseded cannot start",
            mpvPendingLoadAllowed(oldRequest, released = false, gate = gate)
        )
        assertTrue(mpvPendingLoadAllowed(newRequest, released = false, gate = gate))
        assertFalse(
            "released view refuses even with a live lease",
            mpvPendingLoadAllowed(newRequest, released = true, gate = gate)
        )
        assertFalse(
            "a lifecycle guard that turns false refuses the deferred load",
            mpvPendingLoadAllowed(newRequest.copy(startGuard = { false }), released = false, gate = gate)
        )
        assertFalse(
            "live load without a lease cannot start later",
            mpvPendingLoadAllowed(
                MpvPlayerView.LoadRequest(url = url, liveContent = true),
                released = false,
                gate = gate
            )
        )
        assertTrue(
            "VOD pending load is not lease gated",
            mpvPendingLoadAllowed(MpvPlayerView.LoadRequest(url = "https://cdn.test/a.mkv"), false, gate)
        )
    }

    @Test
    fun `startPendingLoad and loadMpv carry the captured recheck wiring`() {
        val view = source("com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt")
        assertTrue(view.contains("val liveContent: Boolean = false"))
        assertTrue(view.contains("val tuneLease: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Lease? = null"))
        assertTrue(view.contains("val startGuard: () -> Boolean = { true }"))
        val start = view.substringAfter("private fun startPendingLoad()")
        assertTrue(view.contains("internal fun mpvPendingLoadAllowed("))
        assertTrue(start.contains("if (!mpvPendingLoadAllowed(request, released))"))
        assertTrue(
            "recheck runs before load state mutation and loadfile",
            start.indexOf("mpvPendingLoadAllowed(request, released)") < start.indexOf("replacingPreviousFile") &&
                start.indexOf("mpvPendingLoadAllowed(request, released)") < start.indexOf("loadfile")
        )
        val activity = source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        val loadMpv = activity.substringAfter("private fun loadMpv(view: MpvPlayerView, request: MpvPlayerView.LoadRequest) {")
            .substringBefore("private fun loadMpvSurface")
        assertTrue(loadMpv.contains("val capturedLease = tuneLease"))
        assertTrue(loadMpv.contains("view.load(guarded)"))
        assertTrue(loadMpv.contains("startGuard = {"))
        assertTrue(loadMpv.contains("isFinishing = isFinishing"))
        assertTrue(loadMpv.contains("isDestroyed = isDestroyed"))
        assertTrue(loadMpv.contains("tuneLease = capturedLease"))
        listOf(
            "loadMpv(\n                view,\n                MpvPlayerView.LoadRequest(",
            "loadMpvSurface(\n            MpvPlayerView.LoadRequest(",
            "loadMpv(\n            view,\n            MpvPlayerView.LoadRequest("
        ).forEach { call ->
            assertTrue("load site uses centralized loadMpv: $call", activity.contains(call))
        }
        assertTrue(
            "reconnect load site uses loadMpvSurface",
            activity.contains("loadMpvSurface(\n            MpvPlayerView.LoadRequest(\n                url = url,")
        )
    }

    private fun source(relative: String): String {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = java.io.File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
