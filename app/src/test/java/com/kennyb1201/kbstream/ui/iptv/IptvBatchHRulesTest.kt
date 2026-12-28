package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.IptvHeaderRules
import com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate
import com.kennyb1201.kbstream.data.iptv.M3uParser
import com.kennyb1201.kbstream.data.iptv.PlaylistDiagSource
import com.kennyb1201.kbstream.data.iptv.PlaylistDiagnostics
import com.kennyb1201.kbstream.data.iptv.claimPreview
import com.kennyb1201.kbstream.data.iptv.claimTune
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch H pure rules: header parsing/sanitising, redirects, coalescing, diagnostics. */
class IptvBatchHRulesTest {

    @Test
    fun `H4 cookie and exthttp headers parse, cap and sanitise at parse`() {
        val long = "v".repeat(1500)
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="News",Alpha
            #EXTVLCOPT:http-user-agent=Agent/1
            #EXTVLCOPT:http-cookie=session=abc
            #EXTHTTP:{"Cookie":"override=1","X-Token":"tok","Host":"evil.test","Bad\r\nName":"x"}
            https://prov.test/live/stream.m3u8
            #EXTINF:-1,CookieJson
            #EXTHTTP:{"Cookie":"json=2","X-Long":"$long"}
            https://prov.test/live/two.m3u8
            #EXTINF:-1,BrokenHeader
            #EXTHTTP:{"X-Token":"bad\u0000value"}
            https://prov.test/live/three.m3u8
        """.trimIndent()
        val playlist = M3uParser().parse(content = m3u, sourceUrl = "https://prov.test/list.m3u")
        assertEquals(3, playlist.channels.size)
        val first = playlist.channels[0].headers
        assertEquals("Agent/1", first["User-Agent"])
        // JSON #EXTHTTP overrides the #EXTVLCOPT cookie, Host is blocked.
        assertEquals("override=1", first["Cookie"])
        assertEquals("tok", first["X-Token"])
        assertFalse(first.containsKey("Host"))
        val second = playlist.channels[1].headers
        assertEquals("json=2", second["Cookie"])
        assertEquals(IptvHeaderRules.MAX_VALUE_LENGTH, second["X-Long"]?.length)
        assertNull(playlist.channels[2].headers["X-Token"])
    }

    @Test
    fun `H4 redundant header names are blocked and values sanitised`() {
        assertNull(IptvHeaderRules.canonicalName("Host"))
        assertNull(IptvHeaderRules.canonicalName("Content-Length"))
        assertNull(IptvHeaderRules.canonicalName("bad name"))
        assertEquals("User-Agent", IptvHeaderRules.canonicalName("http-user-agent"))
        assertEquals("Cookie", IptvHeaderRules.canonicalName("COOKIE"))
        assertNull(IptvHeaderRules.cleanValue("one\r\ntwo"))
        assertEquals("value", IptvHeaderRules.cleanValue("  value  "))
        val parsed = IptvHeaderRules.parseExthttp("Cookie=a=b&X-Test=ok")
        assertEquals("a=b", parsed["Cookie"])
        assertEquals("ok", parsed["X-Test"])
        assertTrue(IptvHeaderRules.parseExthttp("{broken").isEmpty())
    }

    @Test
    fun `H4 cross origin redirect keeps only transport baseline headers`() {
        assertTrue(IptvHeaderRules.sameOrigin("https://a.test/x", "https://A.TEST:443/y"))
        assertFalse(IptvHeaderRules.sameOrigin("https://a.test/x", "https://b.test/x"))
        assertFalse(IptvHeaderRules.sameOrigin("https://a.test/x", "http://a.test/x"))
        val headers = listOf(
            "User-Agent" to "Agent/1",
            "Accept" to "*/*",
            "Cookie" to "session=secret",
            "Referer" to "https://a.test/",
            "Origin" to "https://a.test",
            "X-Token" to "tok",
            "If-None-Match" to "etag"
        )
        val same = IptvHeaderRules.headersAfterRedirect(
            "https://a.test/list.m3u", "https://a.test/v2/list.m3u", headers
        )
        assertEquals(headers, same)
        val cross = IptvHeaderRules.headersAfterRedirect(
            "https://a.test/list.m3u", "https://cdn.test/list.m3u", headers
        )
        assertEquals(setOf("User-Agent", "Accept"), cross.map { it.first }.toSet())
        assertFalse(cross.any { it.second.contains("secret") || it.second == "tok" })
    }

    @Test
    fun `H4 connection gate coalesces prefetch preview and tune per host`() {
        val gate = LiveStreamConnectionGate()
        val url = "https://prov.test:8443/live/a.m3u8"
        val prefetch = gate.tryClaimPrefetch(url)
        assertNotNull(prefetch)
        // A second prefetch on the same provider host is refused.
        assertNull(gate.tryClaimPrefetch("https://prov.test:8443/live/b.m3u8"))
        // Preview supersedes the prefetch lease.
        val preview = gate.claimPreview(url)
        assertNotNull(preview)
        assertTrue(gate.shouldSkipPrefetch(url))
        // Releasing the old prefetch lease does not clear the preview.
        prefetch?.release()
        assertEquals(LiveStreamConnectionGate.Role.PREVIEW, gate.activeRole(url))
        assertNull(gate.tryClaimPrefetch(url))
        // Releasing the preview frees the host, but the held prefetch did not.
        preview?.release()
        assertFalse(gate.shouldSkipPrefetch(url))
        val tune = gate.claimTune(url)
        assertNotNull(tune)
        assertEquals(LiveStreamConnectionGate.Role.TUNE, gate.activeRole(url))
        tune?.release()
        assertNotNull(gate.tryClaimPrefetch(url))
        // Different host is independent.
        assertNotNull(gate.tryClaimPrefetch("https://other.test/live/a.m3u8"))
    }

    @Test
    fun `H6 diagnostics lines are counts hosts and ages only`() {
        val now = 10_000_000L
        val sources = listOf(
            PlaylistDiagSource(
                host = PlaylistDiagnostics.hostLabel(
                    "https://user:pass@provider.test/live/account/secret.m3u"
                ),
                channels = 1234,
                outcome = "not-modified",
                lineupAtMs = now - 120_000L,
                hasValidators = true
            )
        )
        val lines = PlaylistDiagnostics.lines(
            sources = sources,
            nowMs = now,
            guideUpdatedAtMs = now - 3_600_000L,
            guideAttemptAtMs = now - 3_000_000L
        )
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("playlist: sources=1 totalChannels=1234 lineupAge=2m"))
        assertTrue(lines[0].contains("guideAge=1h"))
        assertTrue(lines[1].contains("host=provider.test"))
        assertTrue(lines[1].contains("channels=1234"))
        assertTrue(lines[1].contains("status=not-modified"))
        assertTrue(lines[1].contains("validators=yes"))
        val joined = lines.joinToString("\n")
        assertFalse(joined.contains("secret"))
        assertFalse(joined.contains("account"))
        assertFalse(joined.contains("user:pass"))
        assertFalse(joined.contains("http"))
        assertEquals("never", PlaylistDiagnostics.ageLabel(now, 0L))
        assertEquals("unknown", PlaylistDiagnostics.hostLabel("not a url with /path"))
    }
}
