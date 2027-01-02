package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate
import com.kennyb1201.kbstream.data.iptv.claimPreview
import com.kennyb1201.kbstream.data.iptv.claimTune
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class B8LiveLeaseRemainderTest {

    @Test
    fun `own-reclaim allows host-matched pending load and refuses superseded or other host`() {
        val gate = LiveStreamConnectionGate(maxConnectionsPerHost = 1)
        val urlA = "https://provider-b8.test/live/a.m3u8"
        val urlB = "https://provider-b8.test/live/b.m3u8"
        val other = "https://other-b8.test/live/a.m3u8"

        val first = gate.claimTune(urlA)
        assertNotNull(first)
        assertSame(
            "same-host own reclaim reuses the active lease",
            first,
            mpvOwnReclaimLease(urlB, first, isLiveContent = true, gate = gate)
        )
        val sameHostPending = MpvPlayerView.LoadRequest(
            url = urlB,
            liveContent = true,
            tuneLease = first
        )
        assertTrue(
            "pending load from the same host stays allowed on own reclaim",
            mpvPendingLoadAllowed(sameHostPending, released = false, gate = gate)
        )
        assertFalse(
            "pending load for another host is refused with a host-matched lease",
            mpvPendingLoadAllowed(
                sameHostPending.copy(url = other),
                released = false,
                gate = gate
            )
        )

        val superseding = gate.claimTune(urlB)
        assertNotNull(superseding)
        assertNull(
            "superseded lease is never reused",
            mpvOwnReclaimLease(urlB, first, isLiveContent = true, gate = gate)
        )
        assertFalse(
            "pending load captured against the superseded lease is refused",
            mpvPendingLoadAllowed(sameHostPending, released = false, gate = gate)
        )
        assertTrue(
            "pending load captured against the newer lease is allowed",
            mpvPendingLoadAllowed(
                sameHostPending.copy(tuneLease = superseding),
                released = false,
                gate = gate
            )
        )
        first?.release()
        assertTrue(
            "old release leaves the newer lease active",
            gate.isLeaseActive(superseding!!)
        )
        superseding.release()
        assertNull(
            "non-live content has no tune lease to reclaim",
            mpvOwnReclaimLease(urlA, null, isLiveContent = false, gate = gate)
        )
    }

    @Test
    fun `guide preview lease supersedes own preview keeps stale release harmless and refuses beside tune`() {
        val gate = LiveStreamConnectionGate(maxConnectionsPerHost = 1)
        val urlA = "https://guide-b8.test/live/a.m3u8"
        val urlB = "https://guide-b8.test/live/b.m3u8"
        val other = "https://guide-other-b8.test/live/a.m3u8"

        var previewAStopped = 0
        val previewA = gate.claimPreview(urlA) { previewAStopped += 1 }
        assertNotNull(previewA)
        assertTrue(gate.isLeaseActive(previewA!!))

        val previewB = gate.claimPreview(urlB)
        assertNotNull("guide preview own same-host reclaim is allowed", previewB)
        assertEquals("old preview is stopped when superseded", 1, previewAStopped)
        assertFalse(gate.isLeaseActive(previewA))
        assertTrue(gate.isLeaseActive(previewB!!))

        previewA.release()
        assertTrue("stale preview release cannot clear the new preview", gate.isLeaseActive(previewB))

        var previewBStopped = 0
        gate.armSupersede(previewB) { previewBStopped += 1 }
        val tune = gate.claimTune(urlA)
        assertNotNull(tune)
        assertEquals("tune supersedes the live preview", 1, previewBStopped)
        assertNull("preview is refused beside an active tune", gate.claimPreview(urlB))
        previewB.release()
        assertTrue("stale preview release leaves the tune active", gate.isLeaseActive(tune!!))

        val otherPreview = gate.claimPreview(other)
        assertNotNull("different host preview is allowed beside the tune", otherPreview)
        assertTrue(gate.isLeaseActive(otherPreview!!))
        otherPreview.release()
        assertTrue("other-host preview release leaves the tune active", gate.isLeaseActive(tune))
        tune.release()
        assertNull("no lease remains after tune release", gate.activeRole(urlA))
    }

    @Test
    fun `mpv own-reclaim and host-matched pending wiring is present`() {
        val activity = source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        val claim = activity.substringAfter("private fun claimTuneLease(url: String) {")
            .substringBefore("private fun armTuneLeaseFor(")
        assertTrue(
            "claimTuneLease uses the own-reclaim helper",
            claim.contains("mpvOwnReclaimLease(url, existing, isLiveContent, gate)")
        )
        assertTrue("non-reclaim path still releases old lease", claim.contains("tuneLease?.release()"))
        assertTrue(
            "own-reclaim helper requires an active lease and matching host",
            activity.contains("if (!gate.isLeaseActive(existing)) return null") &&
                activity.contains("if (gate.hostKey(url) != existing.host) return null")
        )
        val view = source("com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt")
        val pending = view.substringAfter("internal fun mpvPendingLoadAllowed(")
            .substringBefore("private const val PROGRESS_POST_MIN_INTERVAL_MS")
        assertTrue(
            "pending load checks request host matches the captured lease host",
            pending.contains("val requestHost = gate.hostKey(request.url)") &&
                pending.contains("if (requestHost == null || requestHost != lease.host) return false")
        )
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
