package com.kennyb1201.kbstream.data.debrid

import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C5: every POST retry rechecks identity before each attempt, so a 429 retry
 * after a profile/key/kids switch cannot send a second write.
 */
class TorBoxPostRetryTest {

    private fun response(code: Int, retryAfter: String? = null): Response {
        val request = Request.Builder().url("https://api.torbox.app/v1/api/test").build()
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
        if (retryAfter != null) builder.header("Retry-After", retryAfter)
        return builder.build()
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Test
    fun `a switch after a 429 stops before a second POST and before sleeping`() = runBlocking {
        var sends = 0
        var pauses = 0
        var refusal: String? = null
        val thrown = runCatching {
            TorBoxPostRetry.await(
                maxAttempts = 3,
                interactive = true,
                guard = { refusal },
                send = {
                    sends += 1
                    if (sends == 1) {
                        refusal = "KIDS_PROFILE"
                        response(429, "0")
                    } else {
                        response(200)
                    }
                },
                pause = { pauses += 1 }
            )
        }.exceptionOrNull()
        assertTrue("switched attempt is refused", thrown is TorBoxPostRefused)
        assertEquals("KIDS_PROFILE", (thrown as TorBoxPostRefused).code)
        assertEquals("only the first POST was sent", 1, sends)
        assertEquals("no wait after the switch was observed", 0, pauses)
    }

    @Test
    fun `a switch during the retry wait stops before the next POST`() = runBlocking {
        var sends = 0
        var pauses = 0
        var refusal: String? = null
        val thrown = runCatching {
            TorBoxPostRetry.await(
                maxAttempts = 3,
                interactive = false,
                guard = { refusal },
                send = {
                    sends += 1
                    response(429, "0")
                },
                pause = {
                    pauses += 1
                    refusal = "PROFILE_CHANGED"
                }
            )
        }.exceptionOrNull()
        assertTrue(thrown is TorBoxPostRefused)
        assertEquals("PROFILE_CHANGED", (thrown as TorBoxPostRefused).code)
        assertEquals(1, sends)
        assertEquals(1, pauses)
    }

    @Test
    fun `a guarded retry still succeeds when identity stays matched`() = runBlocking {
        var sends = 0
        var pauses = 0
        var guards = 0
        val result = TorBoxPostRetry.await(
            maxAttempts = 3,
            interactive = true,
            guard = { guards += 1; null },
            send = {
                sends += 1
                if (sends == 1) response(429, "0") else response(200)
            },
            pause = { pauses += 1 }
        )
        assertEquals(200, result.code)
        assertEquals(2, sends)
        assertEquals(1, pauses)
        assertTrue("guard ran for every attempt", guards >= 2)
    }

    @Test
    fun `the first POST is refused without sending when identity already changed`() = runBlocking {
        var sends = 0
        val thrown = runCatching {
            TorBoxPostRetry.await(
                maxAttempts = 3,
                interactive = true,
                guard = { "KEY_CHANGED" },
                send = { sends += 1; response(200) },
                pause = { }
            )
        }.exceptionOrNull()
        assertEquals("KEY_CHANGED", (thrown as TorBoxPostRefused).code)
        assertEquals(0, sends)
    }

    @Test
    fun `the last 429 is returned after the bounded attempts`() = runBlocking {
        var sends = 0
        var pauses = 0
        val result = TorBoxPostRetry.await(
            maxAttempts = 3,
            interactive = true,
            guard = { null },
            send = { sends += 1; response(429, "1") },
            pause = { pauses += 1 }
        )
        assertEquals(429, result.code)
        assertEquals(3, sends)
        assertEquals(2, pauses)
    }

    @Test
    fun `every POST path passes an identity guard into the retry loop`() {
        val client = source("com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt")
        val resolve = source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt")
        val delete = client.substringAfter("suspend fun deleteAccountItem(")
            .substringBefore("suspend fun verifyKey(")
        assertTrue("delete POST uses guarded retry", delete.contains("awaitPostRetry(") && delete.contains("postIdentityRefusal(context, identity)"))
        val createWeb = client.substringAfter("suspend fun createWebDownload(")
            .substringBefore("suspend fun recheckWebPresence(")
        assertTrue("web create POST carries the create identity guard", createWeb.contains("awaitPostRetry(") && createWeb.contains("guard = { identity.createRefusal(context) }"))
        assertEquals("web create POST is not on an unguarded retry", 0, Regex("awaitWithRetry\\(request\\)").findAll(createWeb).count())
        val createTorrent = client.substringAfter("private suspend fun createTorrent(")
            .substringBefore("suspend fun recheckTorrentPresence(")
        assertTrue("torrent create POST carries the create identity guard", createTorrent.contains("awaitPostRetry(") && createTorrent.contains("guard = { identity.createRefusal(context) }"))
        assertTrue("create refusals are caught as Refused, not Unknown", createTorrent.contains("if (error is TorBoxPostRefused)") && createTorrent.contains("TorBoxWriteResult.Refused(error.code)"))
        val createCached = resolve.substringAfter("private suspend fun createCachedOnly(")
            .substringBefore("private suspend fun fetchAndRememberCreated(")
        assertTrue("resolve create POST uses the guarded retry", createCached.contains("TorBoxPostRetry.await(") && createCached.contains("guard = { identity.createRefusal(context) }"))
        assertTrue("resolve create refusal maps to CreateFirst.Refused", createCached.contains("catch (refused: TorBoxPostRefused)") && createCached.contains("CreateFirst.Refused(refused.code)"))
        val retry = source("com/kennyb1201/kbstream/data/debrid/TorBoxPostRetry.kt")
        assertEquals("every attempt checks the guard before send and after 429", 2, Regex("guard\\(\\)\\?\\.let \\{ throw TorBoxPostRefused\\(it\\) \\}").findAll(retry).count())
    }
}
