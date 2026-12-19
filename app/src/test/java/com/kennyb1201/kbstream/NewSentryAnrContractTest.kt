package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins for the two new ANRs in Sentry build 0.9.990 (ANDROID-2N and
 * ANDROID-2P): Home and Trakt must do their prefs/disk work off Main.
 */
class NewSentryAnrContractTest {

    private fun source(relative: String): String {
        val roots = listOf(
            "src/main/java/com/kennyb1201/kbstream/$relative",
            "app/src/main/java/com/kennyb1201/kbstream/$relative"
        )
        val file = roots.map { File(it) }.firstOrNull { it.isFile }
            ?: error("source missing: $relative")
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private val home by lazy { source("ui/home/HomeViewModel.kt") }
    private val trakt by lazy { source("data/trakt/TraktRepository.kt") }

    @Test
    fun `title ownership recording runs off the main thread`() {
        assertTrue(
            home.contains(
                "val profileSafe = withContext(Dispatchers.IO) { " +
                    "applyTrackerTitleOwnership(kidsSafe) }"
            )
        )
    }

    @Test
    fun `local caught up candidates load off the main thread`() {
        assertTrue(
            home.contains(
                "withContext(Dispatchers.IO) { loadLocalCaughtUpCandidates() }"
            )
        )
    }

    @Test
    fun `trakt snapshot disk reads and writes run off the main thread`() {
        assertTrue(trakt.contains("withContext(Dispatchers.IO) { validAccessToken() }"))
        assertTrue(trakt.contains("withContext(Dispatchers.IO) { snapshotCache.read(token) }"))
        assertTrue(trakt.contains("withContext(Dispatchers.IO) { snapshotCache.write("))
    }
}
