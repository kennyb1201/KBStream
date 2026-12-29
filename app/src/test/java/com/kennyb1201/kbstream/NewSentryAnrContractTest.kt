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
    private val sports by lazy { source("ui/sports/SportsHubViewModel.kt") }
    private val activity by lazy { source("MainActivity.kt") }
    private val application by lazy { source("MainApplication.kt") }
    private val updater by lazy { source("data/update/AppUpdater.kt") }
    private val crash by lazy { source("data/reporting/CrashReporter.kt") }
    private val store by lazy { source("data/security/SecureTokenStore.kt") }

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

    @Test
    fun `sports live poll day arithmetic runs off the main thread`() {
        assertTrue(
            sports.contains(
                "val armedDay = withContext(Dispatchers.IO) { " +
                    "SportsDayRules.localDay(System.currentTimeMillis()) }"
            )
        )
        assertTrue(
            sports.contains(
                "val currentDay = withContext(Dispatchers.IO) { " +
                    "SportsDayRules.localDay(System.currentTimeMillis()) }"
            )
        )
        assertTrue(
            sports.contains(
                "val untilMidnight = withContext(Dispatchers.IO) { " +
                    "SportsDayRules.msUntilMidnight(System.currentTimeMillis()) }"
            )
        )
    }

    @Test
    fun `kids time lock pin does not open the tv keyboard on focus`() {
        assertTrue(activity.contains("The time-lock veil focuses this field by itself"))
        assertTrue(activity.contains("openKeyboardOnFocus = false"))
    }

    @Test
    fun `background update network failures stay diagnostic only`() {
        assertTrue(updater.contains("if (t is java.io.IOException) {"))
        assertTrue(updater.contains("\"app_updater_background_download_failed\""))
    }

    @Test
    fun `token store fallback and playback deaths carry stable sentry fingerprints`() {
        assertTrue(crash.contains("fingerprint: List<String>? = null"))
        assertTrue(crash.contains("scope.fingerprint = fingerprint"))
        assertTrue(store.contains("fingerprint = listOf(\"token-store-fallback\", keyFailureWord())"))
        assertTrue(application.contains("fingerprint = listOf("))
        assertTrue(application.contains("\"playback-death\""))
    }
}
