package com.kennyb1201.kbstream.data.network

import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Warming is allowed to cost nothing (spec 2026-12-08, F2).
 *
 * The rule: DNS + TCP + TLS, then stop - no HTTP request, no API call, nothing
 * a server can bill or rate-limit. That is a property of the bytes on the wire,
 * so the interesting test here is not a mock: it is a real listening socket
 * that counts what it reads, with the warmer pointed at it, asserting zero.
 *
 * The selection tests pin the bounds that make the feature safe to leave on:
 * a handful of hosts, deduplicated, http(s) only, playable hosts only.
 */
class ConnectionWarmerTest {

    @Test
    fun `warming sends no request bytes at all`() = runBlocking {
        val received = AtomicInteger(0)
        val accepted = CountDownLatch(1)
        ServerSocket(0).use { server ->
            server.soTimeout = 5_000
            val reader = Thread {
                runCatching {
                    server.accept().use { client ->
                        accepted.countDown()
                        // Nothing may arrive. A request would show up here as a
                        // method line; the warmer's own close is a -1.
                        client.soTimeout = 1_500
                        val buffer = ByteArray(256)
                        while (true) {
                            val read = client.getInputStream().read(buffer)
                            if (read <= 0) break
                            received.addAndGet(read)
                        }
                    }
                }
            }.apply { isDaemon = true; start() }

            val notes = mutableListOf<String>()
            val warmed = ConnectionWarmer.warm(
                listOf(ConnectionWarmer.WarmTarget("127.0.0.1", server.localPort, tls = false)),
                note = { notes += it }
            )

            assertEquals("the connect completes", 1, warmed)
            assertTrue("the server saw the connection", accepted.await(3, TimeUnit.SECONDS))
            // The socket is closed by the warmer; if it sent anything, the
            // counter above is non-zero. Give the reader its timeout to see EOF.
            reader.join(3_000)
            assertEquals("a warm sends zero application bytes", 0, received.get())
            assertEquals(1, notes.size)
            assertTrue("one line per warm, host only", notes.single().startsWith("WARM 127.0.0.1 ok"))
        }
    }

    @Test
    fun `a handshake that cannot connect is free and silent`() = runBlocking {
        val notes = mutableListOf<String>()
        val warmed = ConnectionWarmer.warm(
            // Port 1 on loopback: refused immediately on every platform this runs on.
            listOf(ConnectionWarmer.WarmTarget("127.0.0.1", 1, tls = false)),
            note = { notes += it }
        )
        assertEquals(0, warmed)
        assertTrue(notes.single().contains("failed"))
    }

    @Test
    fun `targets collapse duplicates, keep addon hosts first, and read the scheme`() {
        val targets = ConnectionWarmer.targets(
            addonUrls = listOf("https://addon.example/manifest.json"),
            streamUrls = listOf(
                "https://cdn.example:8443/abc?token=secret",
                "https://CDN.example/other",
                "http://plain.example/x",
                "http://addon.example/again"
            )
        )
        assertEquals(
            listOf(
                // The addon hosts come first, and a host that also appears over
                // http is still ONE warm - the first sighting decides.
                ConnectionWarmer.WarmTarget("addon.example", 443, true),
                ConnectionWarmer.WarmTarget("cdn.example", 8443, true),
                ConnectionWarmer.WarmTarget("plain.example", 80, false)
            ),
            targets
        )
    }

    @Test
    fun `targets are bounded, and only http(s) with a host qualifies`() {
        val many = (1..20).map { "https://h$it.example/s" }
        assertEquals(ConnectionWarmer.MAX_HOSTS, ConnectionWarmer.targets(emptyList(), many).size)

        val junk = listOf(
            "magnet:?xt=urn:btih:abc",
            "local:/storage/emulated/0/movie.mkv",
            "ftp://ftp.example/file",
            "not a url",
            "https://",
            "http://localhost:8080/api",
            "http://127.0.0.1:9000/x",
            "http://tv.local:8080/x"
        )
        assertEquals("nothing here is worth a warm", emptyList<ConnectionWarmer.WarmTarget>(), ConnectionWarmer.targets(emptyList(), junk))
    }

    @Test
    fun `zero hosts is not an error`() = runBlocking {
        assertEquals(0, ConnectionWarmer.warm(emptyList()))
        assertEquals(emptyList<ConnectionWarmer.WarmTarget>(), ConnectionWarmer.targets(emptyList(), emptyList()))
    }
}
