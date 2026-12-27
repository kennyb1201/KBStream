package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D1: shared URL policy for streams, logos, catch-up and auto-fetch. */
class IptvUrlPolicyTest {

    @Test
    fun `stream schemes are allowlisted and browser local schemes are refused`() {
        listOf(
            "http://host/live.ts",
            "https://host/live.m3u8",
            "rtmp://host/live",
            "rtsp://host/stream",
            "udp://@239.0.0.1:1234"
        ).forEach { assertTrue(it, IptvUrlPolicy.allowsStreamUrl(it)) }

        listOf(
            "file:///sdcard/secret.m3u8",
            "content://com.android.providers/tv/1",
            "intent://scan/#Intent;scheme=zxing;end",
            "data:text/html,hi",
            "javascript:alert(1)",
            "ftp://host/file.ts",
            "",
            "not a url"
        ).forEach { assertFalse(it, IptvUrlPolicy.allowsStreamUrl(it)) }
    }

    @Test
    fun `assets allow only http and https`() {
        assertTrue(IptvUrlPolicy.allowsAssetUrl("http://img/logo.png"))
        assertTrue(IptvUrlPolicy.allowsAssetUrl("https://img/logo.png"))
        assertFalse(IptvUrlPolicy.allowsAssetUrl("file:///logo.png"))
        assertFalse(IptvUrlPolicy.allowsAssetUrl("content://logo"))
        assertFalse(IptvUrlPolicy.allowsAssetUrl("rtmp://host/logo.png"))
        assertTrue(IptvUrlPolicy.allowsCatchupTemplate("https://host/dvr/{start}.ts"))
        assertFalse(IptvUrlPolicy.allowsCatchupUrl("intent://host/dvr"))
    }

    @Test
    fun `private and LAN hosts are recognised`() {
        listOf(
            "http://localhost:8080/x",
            "http://127.0.0.1/x",
            "http://10.1.2.3/x",
            "http://172.16.0.9/x",
            "http://172.31.255.1/x",
            "http://192.168.1.50/x",
            "http://169.254.1.2/x",
            "http://100.64.0.1/x",
            "https://box.local/x",
            "https://router.lan/x",
            "https://nas.home.arpa/x",
            "http://[::1]:8080/x",
            "http://[fd00::1]/x",
            "http://[fe80::1]/x"
        ).forEach { assertTrue(it, IptvUrlPolicy.isPrivateOrLan(it)) }

        listOf(
            "https://8.8.8.8/x",
            "https://172.32.0.1/x",
            "https://172.15.0.1/x",
            "https://example.com/x",
            "https://example.localhost.example/x"
        ).forEach { assertFalse(it, IptvUrlPolicy.isPrivateOrLan(it)) }
    }

    @Test
    fun `https to http redirect is a downgrade, http to https is not`() {
        assertTrue(IptvUrlPolicy.isDowngrade("https://a/x", "http://a/x"))
        assertTrue(IptvUrlPolicy.isDowngrade("https://a/x", "HTTP://b/y"))
        assertFalse(IptvUrlPolicy.isDowngrade("http://a/x", "https://a/x"))
        assertFalse(IptvUrlPolicy.isDowngrade("https://a/x", "https://a/x"))
        assertFalse(IptvUrlPolicy.isDowngrade("http://a/x", "http://a/x"))
    }

    @Test
    fun `auto fetch blocks private and bad schemes while explicit stream stays allowed`() {
        assertEquals(
            "https://cdn.example/logo.png",
            IptvUrlPolicy.autoFetchUrl("https://cdn.example/logo.png")
        )
        assertNull(IptvUrlPolicy.autoFetchUrl("http://192.168.1.2/logo.png"))
        assertNull(IptvUrlPolicy.autoFetchUrl("https://localhost/logo.png"))
        assertNull(IptvUrlPolicy.autoFetchUrl("file:///logo.png"))
        assertNull(IptvUrlPolicy.autoFetchUrl("content://logo"))
        assertNull(IptvUrlPolicy.autoFetchUrl("http://10.0.0.2/live.ts", IptvUrlPolicy.Kind.STREAM))
        assertEquals(
            "https://example.com/live.ts",
            IptvUrlPolicy.autoFetchUrl("https://example.com/live.ts", IptvUrlPolicy.Kind.STREAM)
        )
        assertTrue(IptvUrlPolicy.allowsAutoFetch("https://example.com/live.ts", IptvUrlPolicy.Kind.STREAM))

        // An explicit tune/load is gated by scheme only; private hosts were
        // warned at add time and remain reachable on purpose (decision 4).
        assertTrue(IptvUrlPolicy.allowsStreamUrl("http://192.168.1.2/live.ts"))
    }
}
