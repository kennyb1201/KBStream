package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry.ZapChannel
import com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate
import com.kennyb1201.kbstream.data.iptv.claimTune
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B2 pure behavior: reason counts and provider max_connections gating. */
class LiveChannelPrefetchReasonTest {

    private class Harness {
        var now = 1_000L
        var canFire = true
        var body: String? = "#EXTM3U\n"
        val scheduled = mutableListOf<Runnable>()
        val prefetch = LiveChannelPrefetch(
            transport = object : PrefetchTransport {
                override fun get(
                    url: String,
                    headers: Map<String, String>,
                    onBody: (String?) -> Unit
                ) {
                    onBody(body)
                }
            },
            resolveHeaders = { mapOf("User-Agent" to "ua") },
            currentChannelId = { null },
            canFire = { canFire },
            nowMs = { now },
            schedule = { _, block -> scheduled += block },
            cancelScheduled = { }
        )
    }

    private fun channel(id: String) = ZapChannel(
        channelId = id,
        name = id,
        streamUrl = "https://prefetch-reason.test/live/$id.m3u8",
        logoUrl = null
    )

    @After
    fun tearDown() {
        LiveChannelPrefetchDiagnostics.resetForTest()
    }

    @Test
    fun `a successful focus counts focus and warm once`() {
        LiveChannelPrefetchDiagnostics.resetForTest()
        val h = Harness()
        h.prefetch.onChannelFocused(channel("c1"))
        assertEquals(1L, LiveChannelPrefetchDiagnostics.count("focus"))
        h.scheduled.single().run()
        assertEquals(1L, LiveChannelPrefetchDiagnostics.count("warm"))
        assertEquals(1L, h.prefetch.outcomeCounts()["warm"])
    }

    @Test
    fun `a failed connect counts miss and leaves the row retryable`() {
        LiveChannelPrefetchDiagnostics.resetForTest()
        val h = Harness()
        h.body = null
        h.prefetch.onChannelFocused(channel("c2"))
        h.scheduled.single().run()
        assertEquals(1L, LiveChannelPrefetchDiagnostics.count("miss"))
        assertEquals(1L, LiveChannelPrefetchDiagnostics.count("focus"))
    }

    @Test
    fun `closed guide counts skip-closed`() {
        LiveChannelPrefetchDiagnostics.resetForTest()
        val h = Harness()
        h.canFire = false
        h.prefetch.onChannelFocused(channel("c3"))
        h.scheduled.single().run()
        assertEquals(1L, LiveChannelPrefetchDiagnostics.count("skip-closed"))
    }

    @Test
    fun `gate respects a configured provider connection cap and exclusive tune`() {
        val gate = LiveStreamConnectionGate(maxConnectionsPerHost = 2)
        val url = "https://prefetch-cap.test/live/a.m3u8"
        val one = gate.tryClaimPrefetch(url)
        val two = gate.tryClaimPrefetch(url)
        assertNotNull(one)
        assertNotNull(two)
        assertNull("third connection over max_connections=2 is refused", gate.tryClaimPrefetch(url))
        assertEquals(2, gate.activeConnectionCount(url))
        val tune = gate.claimTune(url)
        assertNotNull(tune)
        assertEquals(LiveStreamConnectionGate.Role.TUNE, gate.activeRole(url))
        // Tune supersedes the two prefetches (one connection count).
        assertEquals(1, gate.activeConnectionCount(url))
        // With max_connections=2, one prefetch may share beside the tune.
        assertFalse(gate.shouldSkipPrefetch(url))
        val besideTune = gate.tryClaimPrefetch(url)
        assertNotNull(besideTune)
        assertEquals(2, gate.activeConnectionCount(url))
        assertTrue(gate.shouldSkipPrefetch(url))
        assertNull(gate.tryClaimPrefetch(url))
        besideTune?.release()
        tune?.release()
        assertNotNull(gate.tryClaimPrefetch(url))
        one?.release()
        two?.release()
    }
}
