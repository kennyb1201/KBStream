package com.kennyb1201.kbstream.data.simkl

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Both Simkl parks, printed (spec 2026-12-01).
 *
 * Only the playback park had a line. The read park's deadline was persisted and
 * trusted by `restoreReadParkOnce`, but nothing rendered it - so the 23:59
 * expiry given for the counts on 2026-11-30 was the wrong clock, and the paste
 * could not show it. This file pins: the read line exists and always prints, the
 * class travels with the persisted deadline, and the playback line finally gets
 * the class its callers know.
 *
 * `SimklReadParkLineTest` pins the rendering itself; the prefs-backed reads need
 * a `Context`, so the wiring is pinned here.
 */
class SimklReadParkDiagnosticsContractTest {

    private fun source(path: String): String =
        File(findMainSourceRoot(), "com/kennyb1201/kbstream/$path").readText()

    /**
     * The main source root, walked up to from the test's working directory: the
     * Gradle test task runs with the MODULE directory as `user.dir`, a bare
     * JUnit run at the repo root. Same walker as `SimklRequestVolumeContractTest`.
     */
    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun repo() = source("data/simkl/SimklRepository.kt")

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    // ── F1: the line ──────────────────────────────────────────────────

    @Test
    fun `diagnostics prints the read park right after the playback park`() {
        val diagnostics = source("data/reporting/Diagnostics.kt")
        val playbackAt = diagnostics.indexOf("SimklCompletionSubmission.statusLine(app)")
        val readsAt = diagnostics.indexOf("SimklReadParkLine.format(")
        assertTrue("the read-park line must exist", readsAt >= 0)
        assertTrue(
            "it sits immediately next to the playback line, so the two cannot be " +
                "mistaken for each other again",
            playbackAt >= 0 && readsAt > playbackAt && readsAt - playbackAt < 1_400
        )
        assertTrue(
            "and it renders the persisted deadline, not the in-memory var",
            diagnostics.contains("SimklRepository.readParkStatus(")
        )
    }

    @Test
    fun `the status accessor reads the prefs file, not the live field`() {
        val companion = repo().substringAfter("internal fun readParkStatus(context: Context)")
        assertTrue(
            "the same prefs file and the same keys restoreReadParkOnce uses",
            companion.contains("Prefs.file(context.applicationContext, READ_PARK_PREFS)") &&
                companion.contains("KEY_READ_PARK_UNTIL_MS") &&
                companion.contains("KEY_READ_PARK_LIMIT")
        )
    }

    // ── F2: the persisted class ───────────────────────────────────────

    @Test
    fun `the class is persisted with the deadline in one write`() {
        val parkReads = repo().substringAfter("internal fun parkReads(")
            .substringBefore("suspend fun getContinueWatching(")
        assertTrue(
            "the key lives beside the deadline it describes",
            repo().contains("private const val KEY_READ_PARK_LIMIT = \"read_park_limit\"")
        )
        assertTrue(
            "one edit() block: the class and the deadline cannot disagree, both under " +
                "this account's key (2026-12-03)",
            parkReads.contains("?.putLong(readParkKey(KEY_READ_PARK_UNTIL_MS), until)") &&
                parkReads.contains("?.putString(readParkKey(KEY_READ_PARK_LIMIT), quota.name)")
        )
        assertTrue(
            "the stored value is the classifier's own name (F2.2), the same word the " +
                "log line carries",
            parkReads.contains("readsParkedLimit = quota.name")
        )
    }

    @Test
    fun `a restart restores the class with the deadline and never backfills one`() {
        val restore = repo().substringAfter("private fun restoreReadParkOnce()")
            .take(1_200)
        assertTrue(
            "the class is restored from the same prefs, for the same account",
            restore.contains("readsParkedLimit =") &&
                restore.contains("prefs.getString(readParkKey(KEY_READ_PARK_LIMIT, account), null)")
        )
        assertFalse(
            "an install that parked before this shipped has no class - one must not be " +
                "invented for a 429 nobody recorded",
            restore.contains("?: \"BURST\"") || restore.contains("?: \"USER_DAILY\"")
        )
    }

    @Test
    fun `the park is keyed by the account that earned it`() {
        // 2026-12-03. The park used to be one process-wide deadline, so the first
        // profile's 429 silenced every profile on the box - the paste read
        // `parked 273min` on an account that had spent 2 requests.
        val repository = repo()
        assertTrue(
            "one key per account, from the account the app is bound to now - not " +
                "the ledger's loaded one, which still names the previous profile " +
                "until something spends",
            repository.contains("account: String = SimklDailyBudget.activeAccountTag()") &&
                repository.contains("private fun readParkAccount(): String = SimklDailyBudget.activeAccountTag()") &&
                repository.contains("): String = \"\${base}_\$account\"")
        )
        assertTrue(
            "a profile switch re-reads the deadline, zeroed first so the previous " +
                "account's park cannot leak into this one",
            repository.contains("private var readParkRestoredFor: String?") &&
                repository.substringAfter("private fun restoreReadParkOnce()").take(900)
                    .let {
                        it.contains("if (readParkRestoredFor != account) {") &&
                            it.contains("readsParkedUntilMs = 0L")
                    }
        )
        assertTrue(
            "and both the writer and the reader use the qualified key",
            repository.contains("readParkKey(KEY_READ_PARK_UNTIL_MS, account)") &&
                repository.contains("putLong(readParkKey(KEY_READ_PARK_UNTIL_MS), until)")
        )
    }

    @Test
    fun `one activities answer serves every leg inside the window`() {
        // 2026-12-03: `act=17` of 48 requests in six minutes were the same
        // question asked by four legs.
        val repository = repo()
        val shared = repository.substringAfter("internal suspend fun activitiesShared(")
            .take(1_600)

        assertTrue(
            "a successful answer is cached per account, for a bounded window",
            repository.contains("private const val ACTIVITIES_SHARE_TTL_MS") &&
                shared.contains("sharedActivitiesAccount == account") &&
                shared.contains("now - sharedActivitiesAtMs < ACTIVITIES_SHARE_TTL_MS")
        )
        assertTrue(
            "and a cache hit returns before the network call",
            shared.indexOf("?.let { return it }") in 0 until shared.indexOf("getActivities(")
        )
        assertTrue(
            "every leg goes through it, not the raw call: four call sites plus the " +
                "declaration for the shared one, and only the declaration, the retrofit " +
                "call inside it and its own fetch left for getActivities",
            occurrences(repository, "activitiesShared(") == 5 &&
                occurrences(repository, "getActivities(") == 3
        )
    }

    // ── F3: the playback class ────────────────────────────────────────

    @Test
    fun `the playback park classifies the body its callers read`() {
        val notes = source("data/simkl/SimklRatingWrites.kt")
            .substringAfter("internal fun noteSimklPlaybackRateLimit(")
            .substringBefore("/**\n * One title's rating")
        assertTrue(
            "the callers hand it the body error (F3.1)",
            notes.contains("bodyError: String? = null")
        )
        assertTrue(
            "same classifier and same words as the ratings leg",
            notes.contains("SimklAuthV2Rules.rateLimit(code, bodyError)") &&
                notes.contains("parkLabel(limit, it)")
        )
        assertTrue(
            "and the label travels on the guard's own store",
            notes.contains("noteRetryAfter(seconds, limitLabel = label)")
        )
        assertTrue(
            "no body -> no label: the guard's KDoc forbids inventing a name",
            notes.contains("?.takeIf { it.isNotBlank() }")
        )
    }

    @Test
    fun `all eight playback park sites pass the error body`() {
        val history = source("data/simkl/SimklHistoryWrites.kt")
        assertEquals(
            "seven history writes: each passes the errorText it already read",
            7,
            occurrences(history, "errorFieldOf(errorText)")
        )
        val tracking = source("data/simkl/SimklPlaybackTracking.kt")
        assertEquals(
            "and the scrobble site, which reads the body first now",
            1,
            occurrences(tracking, "errorFieldOf(errorText)")
        )
        val scrobble = tracking.substringAfter("if (!response.isSuccessful) {")
            .substringBefore("Log.e(")
        assertTrue(
            "the body read must precede the park call there - the body is consumed once",
            scrobble.indexOf("errorBody()") in 0 until scrobble.indexOf("noteSimklPlaybackRateLimit(")
        )
    }

    @Test
    fun `the body-error parser is reachable from the write-leg extensions`() {
        assertTrue(
            "errorFieldOf is the one parse of the field, and the extensions call it",
            repo().contains("internal fun errorFieldOf(body: String?)")
        )
    }

    // ── Deliberately unchanged ────────────────────────────────────────

    @Test
    fun `no park arithmetic changes`() {
        val repository = repo()
        assertTrue(
            "the read-park duration still comes from SimklReadPark",
            repository.contains("SimklReadPark.durationMs(code, retryAfter, quota)")
        )
        assertTrue(
            "and the playback guard's defaults are untouched",
            source("data/simkl/SimklRatingWrites.kt")
                .contains("SimklRatingGuard.DEFAULT_RETRY_AFTER_SECONDS")
        )
    }
}
