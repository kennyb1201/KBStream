package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry.ZapChannel
import com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate
import com.kennyb1201.kbstream.data.iptv.M3uParser
import com.kennyb1201.kbstream.data.iptv.claimPreview
import com.kennyb1201.kbstream.data.iptv.claimTune
import com.kennyb1201.kbstream.data.iptv.registerProviderLimits
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B2 pure behavior: reason counts and provider max_connections gating. */
class LiveChannelPrefetchReasonTest {

    private class Harness(
        val gate: LiveStreamConnectionGate = LiveStreamConnectionGate()
    ) {
        var now = 1_000L
        var canFire = true
        var body: String? = "#EXTM3U\n"
        var async = false
        val scheduled = mutableListOf<Runnable>()
        val urls = mutableListOf<String>()
        val callbacks = mutableListOf<(String?) -> Unit>()
        var cancelCount = 0
        val prefetch = LiveChannelPrefetch(
            transport = object : PrefetchTransport {
                override fun get(
                    url: String,
                    headers: Map<String, String>,
                    onBody: (String?) -> Unit
                ) {
                    urls += url
                    if (async) callbacks += onBody else onBody(body)
                }

                override fun cancelInFlight() {
                    cancelCount++
                }
            },
            resolveHeaders = { mapOf("User-Agent" to "ua") },
            currentChannelId = { null },
            canFire = { canFire },
            nowMs = { now },
            schedule = { _, block -> scheduled += block },
            cancelScheduled = { scheduled.remove(it) },
            gate = gate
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
    fun `B2 provider max_connections parsed and registered reaches the gate`() {
        val playlist = M3uParser().parse(
            content = """
                #EXTM3U max_connections="2"
                #EXTINF:-1 max-connections="1" group-title="News",One
                https://cap-wire.test/live/one.m3u8
                #EXTINF:-1 group-title="News",Two
                https://cap-wire.test/live/two.m3u8
                #EXTINF:-1 max_connections="3" group-title="Other",Three
                https://cap-wire-other.test/live/three.m3u8
            """.trimIndent(),
            sourceUrl = "https://cap-wire.test/list.m3u"
        )
        assertEquals(2, playlist.maxConnections)
        assertEquals(1, playlist.channels[0].maxConnections)
        assertNull(playlist.channels[1].maxConnections)
        assertEquals(3, playlist.channels[2].maxConnections)
        val gate = LiveStreamConnectionGate()
        playlist.registerProviderLimits(gate)
        assertEquals(1, gate.maxConnectionsFor("https://cap-wire.test/live/two.m3u8"))
        assertEquals(3, gate.maxConnectionsFor("https://cap-wire-other.test/live/three.m3u8"))
    }

    @Test
    fun `B2 cap one prefetch is refused while preview holds the host`() {
        LiveChannelPrefetchDiagnostics.resetForTest()
        val gate = LiveStreamConnectionGate()
        val h = Harness(gate)
        gate.registerProviderMaxConnections("https://prefetch-reason.test", 1)
        val preview = gate.claimPreview("https://prefetch-reason.test/live/a.m3u8")
        assertNotNull(preview)
        h.prefetch.onChannelFocused(channel("cap1"))
        h.scheduled.single().run()
        assertTrue("cap1 blocks the prefetch request", h.urls.isEmpty())
        assertEquals(1L, LiveChannelPrefetchDiagnostics.count("skip-lease"))
        preview?.release()
        h.prefetch.onChannelFocused(channel("cap1"))
        h.scheduled.last().run()
        assertEquals(listOf("https://prefetch-reason.test/live/cap1.m3u8"), h.urls)
        assertEquals(0, gate.activeConnectionCount("https://prefetch-reason.test"))
    }

    @Test
    fun `B2 cap two allows one prefetch beside an existing connection`() {
        val gate = LiveStreamConnectionGate()
        val h = Harness(gate)
        gate.registerProviderMaxConnections("https://prefetch-reason.test", 2)
        val existing = gate.tryClaimPrefetch("https://prefetch-reason.test/live/a.m3u8")
        assertNotNull(existing)
        h.async = true
        h.prefetch.onChannelFocused(channel("cap2"))
        h.scheduled.single().run()
        assertEquals(1, h.urls.size)
        assertEquals(2, gate.activeConnectionCount("https://prefetch-reason.test"))
        h.callbacks.single()("#EXTM3U\n")
        assertEquals(1, gate.activeConnectionCount("https://prefetch-reason.test"))
        existing?.release()
        assertEquals(0, gate.activeConnectionCount("https://prefetch-reason.test"))
    }

    @Test
    fun `B2 claim preview returns null while tune is active and tune supersedes prefetch`() {
        val gate = LiveStreamConnectionGate()
        val url = "https://claim-null.test/live/a.m3u8"
        val prefetch = gate.tryClaimPrefetch(url)
        assertNotNull(prefetch)
        val tune = gate.claimTune(url)
        assertNotNull(tune)
        assertEquals(LiveStreamConnectionGate.Role.TUNE, gate.activeRole(url))
        assertNull("preview constructs nothing beside an active tune", gate.claimPreview(url))
        prefetch?.release()
        assertEquals(LiveStreamConnectionGate.Role.TUNE, gate.activeRole(url))
        tune?.release()
        val preview = gate.claimPreview(url)
        assertNotNull(preview)
        preview?.release()
    }

    @Test
    fun `B2 release cancels transport and late response never starts nested fetch`() {
        LiveChannelPrefetchDiagnostics.resetForTest()
        val gate = LiveStreamConnectionGate()
        val h = Harness(gate)
        h.async = true
        val channel = channel("cancel")
        h.prefetch.onChannelFocused(channel)
        h.scheduled.single().run()
        assertEquals(1, h.urls.size)
        assertEquals(1, gate.activeConnectionCount(channel.streamUrl))
        h.prefetch.release()
        assertEquals(1, h.cancelCount)
        assertEquals(0, gate.activeConnectionCount(channel.streamUrl))
        // The cancelled request's callback lands late with a master playlist:
        // it must not start the nested media fetch or stamp a warm.
        h.callbacks.single()(
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n"
        )
        assertEquals(1, h.urls.size)
        assertEquals(0L, LiveChannelPrefetchDiagnostics.count("warm"))
        assertEquals(0, gate.activeConnectionCount(channel.streamUrl))
    }

    @Test
    fun `B2 stale debounce block does not fire after focus moves`() {
        val h = Harness()
        h.prefetch.onChannelFocused(channel("old"))
        val oldBlock = h.scheduled.single()
        h.prefetch.onChannelFocused(channel("new"))
        val newBlock = h.scheduled.last()
        oldBlock.run()
        assertTrue("cancelled debounce fires no request", h.urls.isEmpty())
        newBlock.run()
        assertEquals(listOf("https://prefetch-reason.test/live/new.m3u8"), h.urls)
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
