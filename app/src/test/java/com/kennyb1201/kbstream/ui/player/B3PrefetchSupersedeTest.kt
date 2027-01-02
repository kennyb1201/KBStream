package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry.ZapChannel
import com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate
import com.kennyb1201.kbstream.data.iptv.claimPreview
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B3: a preview/tune superseding a live prefetch cancels its transport and frees its slot. */
class B3PrefetchSupersedeTest {

    @After
    fun tearDown() {
        LiveChannelPrefetchDiagnostics.resetForTest()
    }

    private fun channel(id: String) = ZapChannel(
        channelId = id,
        name = id,
        streamUrl = "https://supersede-live.test/live/$id.m3u8",
        logoUrl = null
    )

    @Test
    fun `preview supersede cancels in-flight transport and late callback cannot warm`() {
        LiveChannelPrefetchDiagnostics.resetForTest()
        val gate = LiveStreamConnectionGate()
        var now = 1_000L
        var cancels = 0
        val scheduled = mutableListOf<Runnable>()
        val callbacks = mutableListOf<(String?) -> Unit>()
        val prefetch = LiveChannelPrefetch(
            transport = object : PrefetchTransport {
                override fun get(url: String, headers: Map<String, String>, onBody: (String?) -> Unit) {
                    callbacks += onBody
                }

                override fun cancelInFlight() {
                    cancels++
                }
            },
            resolveHeaders = { mapOf("User-Agent" to "ua") },
            currentChannelId = { null },
            canFire = { true },
            nowMs = { now },
            schedule = { _, block -> scheduled += block },
            cancelScheduled = { scheduled.remove(it) },
            gate = gate
        )
        val ch = channel("one")
        prefetch.onChannelFocused(ch)
        scheduled.single().run()
        assertEquals(1, gate.activeConnectionCount(ch.streamUrl))
        assertEquals(0, cancels)

        val preview = gate.claimPreview(ch.streamUrl)
        assertNotNull(preview)
        assertEquals("superseded prefetch transport was cancelled", 1, cancels)
        assertEquals(1, gate.activeConnectionCount(ch.streamUrl))
        assertEquals(LiveStreamConnectionGate.Role.PREVIEW, gate.activeRole(ch.streamUrl))

        // The cancelled request's callback lands late: no warm and no lease leak.
        callbacks.single()("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n")
        assertEquals(0L, LiveChannelPrefetchDiagnostics.count("warm"))
        assertEquals(1, gate.activeConnectionCount(ch.streamUrl))
        assertTrue(!prefetch.recentlyWarmed("one"))

        preview?.release()
        assertEquals(0, gate.activeConnectionCount(ch.streamUrl))
        // Prefetcher is free again after supersede.
        prefetch.onChannelFocused(ch)
        scheduled.last().run()
        assertEquals(1, gate.activeConnectionCount(ch.streamUrl))
    }
}
