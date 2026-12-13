package com.kennyb1201.kbstream.data.anime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The TV's AniList connect adopts a session the phone already finished
 * (field 2026-12-13).
 *
 * The TV answered `invalid_client` on every reconnect while the phone worked, on
 * the same account. A code is single use, and the PHONE is the device that catches
 * `kbstream://oauth/anilist`, so a code the TV is handed has usually been spent
 * already — and the session itself is in the TV's prefs through the sync. The TV
 * reported a failure over a working session, and two field rounds went after the
 * client id, which the same edge function proves is equal with a 409 that names
 * both ids.
 *
 * Pinned from the source: this module has no network harness, and the failure is
 * invisible when it regresses — the screen says "not connected" over a session
 * that writes fine.
 */
class AniListTvAdoptsSyncedSessionContractTest {

    private val auth = source("com/kennyb1201/kbstream/data/anime/AniListAuth.kt")

    private val finish = auth.slice(
        "private suspend fun finishConnect(",
        "private suspend fun exchange("
    )

    @Test
    fun `a failed exchange is not a failure when this device already holds the session`() {
        assertTrue(
            "the store is read before the error is reported",
            finish.contains("val synced = runCatching { store.read() }.getOrNull()") &&
                finish.contains("synced != null && synced.accessToken.isNotBlank()")
        )
        assertTrue(
            "and a session means the connect succeeded - the phone redeemed the code",
            finish.contains("return ConnectResult.Connected")
        )
        assertTrue(
            "with no session the exchange's own reason still reaches the dialog",
            finish.contains("return ConnectResult.Failed(exchange.reason)")
        )
    }

    @Test
    fun `the build names the client id it exchanges with`() {
        assertTrue(
            "one line, and it is a public id - the authorize URL prints it too",
            auth.contains("AniList exchange client=\${AniListConfig.clientId}")
        )
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("could not find src/main/java")
    }
}
