package com.kennyb1201.kbstream.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class AvatarUrlSanitizerTest {

    @Test
    fun `signed URLs with query credentials and charset paths are preserved exactly`() {
        val signed = "https://cdn.example.com/a/b/c.png?X-Amz-Algorithm=AWS4-HMAC-SHA256" +
            "&X-Amz-Credential=AKIA%2F20270102%2Fus-east-1%2Fs3%2Faws4_request" +
            "&X-Amz-Signature=deadbeef%2F1234&x=1"
        assertEquals(signed, AvatarRules.safeRemoteUrl(signed))

        val charset = "https://media.example.org/ünïcode/日本語/アバター.png?v=2&name=Zoë"
        assertEquals(charset, AvatarRules.safeRemoteUrl(charset))

        val upperScheme = "HTTPS://CDN.EXAMPLE.COM/Avatar.PNG?Token=AbC-123_456"
        assertEquals(upperScheme, AvatarRules.safeRemoteUrl(upperScheme))
    }

    @Test
    fun `public IPv6 literal and public IPv4 URLs survive`() {
        val ipv6 = "https://[2606:4700:4700::1111]/avatar.png?size=2"
        assertEquals(ipv6, AvatarRules.safeRemoteUrl(ipv6))
        val mappedPublic = "https://[::ffff:8.8.8.8]/avatar.png"
        assertEquals(mappedPublic, AvatarRules.safeRemoteUrl(mappedPublic))
        val ipv4 = "https://8.8.8.8:8443/avatar.png"
        assertEquals(ipv4, AvatarRules.safeRemoteUrl(ipv4))
        val idn = "https://bücher.example/avatar.png"
        assertNotNull(AvatarRules.safeRemoteUrl(idn))
    }

    @Test
    fun `LAN localhost and private address literals are blocked`() {
        listOf(
            "https://localhost/avatar.png",
            "https://foo.localhost/avatar.png",
            "https://router.local/avatar.png",
            "https://printer.lan/avatar.png",
            "https://box.internal/avatar.png",
            "https://nas.home/avatar.png",
            "https://intranet/avatar.png",
            "https://127.0.0.1/avatar.png",
            "https://127.1/avatar.png",
            "https://10.0.0.5/avatar.png",
            "https://172.16.4.9/avatar.png",
            "https://192.168.1.2/avatar.png",
            "https://169.254.1.2/avatar.png",
            "https://100.64.0.1/avatar.png",
            "https://0.0.0.0/avatar.png",
            "https://224.0.0.1/avatar.png",
            "https://[::1]/avatar.png",
            "https://[::]/avatar.png",
            "https://[fe80::1]/avatar.png",
            "https://[fc00::1]/avatar.png",
            "https://[fd12:3456::1]/avatar.png",
            "https://[ff02::1]/avatar.png",
            "https://[::ffff:192.168.1.2]/avatar.png",
            "https://[::ffff:127.0.0.1]/avatar.png"
        ).forEach { url ->
            assertNull("$url must be blocked", AvatarRules.safeRemoteUrl(url))
        }
    }

    @Test
    fun `invalid schemes credentials ports and malformed IPv6 are blocked`() {
        listOf(
            "http://cdn.example.com/a.png",
            "javascript:alert(1)",
            "https://user@cdn.example.com/a.png",
            "https://user:pass@cdn.example.com/a.png",
            "https://cdn.example.com:0/a.png",
            "https://cdn.example.com:65536/a.png",
            "https://cdn.example.com:/a.png",
            "https://cdn.example.com/a b.png",
            "https://cdn.example.com\\@evil.example/a.png",
            "https://[2606:4700:4700::1111/a.png",
            "https://[2606:4700:4700::1111]x/a.png",
            "https://[fe80::1%25eth0]/a.png",
            "https://2606:4700:4700::1111/a.png",
            "https://example..com/a.png"
        ).forEach { url ->
            assertNull("$url must be blocked", AvatarRules.safeRemoteUrl(url))
        }
    }
}
