package com.kennyb1201.kbstream.data.tvdb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The episode-order picker's diagnostics line (spec 2026-12-14, F0).
 *
 * The field report was a picker that never appeared and a paste with no TVDB
 * line in it: fail-soft made "no key", "no tvdb id", "login refused", "parked",
 * "parked by a recent failure" and "this show has one order" one indistinguishable
 * nothing. These pins hold the four things F0 asks for: one line per Detail open
 * that names the leg, a failure park short enough to retry, a credential change
 * that clears it, and a row that does not wait on the slow Detail legs.
 */
class TvdbOrdersDiagnosticsContractTest {

    private val client by lazy { source(TVDB_API_CLIENT) }
    private val repository by lazy { source(TVDB_ORDER_REPOSITORY) }
    private val store by lazy { source(TVDB_ORDER_STORE) }
    private val detailVm by lazy { source(DETAIL_VIEW_MODEL) }

    @Test
    fun `one line per Detail open names the leg and never a value`() {
        assertTrue(
            "the repository builds the line for a series and writes it to both logcat " +
                "and the diagnostics ring the paste reads",
            repository.contains("val line = \"tvdb.orders configured=") &&
                repository.contains("\"key=\$leg tvdbId=\${id ?: \"none\"} options=") &&
                repository.contains("\"reason=\${result.reason}\"") &&
                repository.contains("Log.i(TAG, line)") &&
                repository.contains("TvdbTrace.note(line)")
        )
        assertTrue(
            "and the ViewModel writes it for the opens that never reach the " +
                "repository (a movie, a synthetic detail)",
            detailVm.contains("private fun logOrders(") &&
                detailVm.contains("\"tvdbId=\${tvdbId ?: \"none\"} options=\$options reason=\$reason\"") &&
                detailVm.contains("logOrders(configured, leg, null, 0, \"not-series\")") &&
                detailVm.contains("Log.i(\"TvdbOrders\", line)") &&
                detailVm.contains("TvdbTrace.note(line)")
        )

        // The line is a diagnostics line, not a leak: no key, no PIN, no URL.
        val seriesLine = repository.substringAfter("tvdb.orders configured=")
            .substringBefore("reason=\${result.reason}")
        listOf("apiKey", "pin", "credentials", "http").forEach { forbidden ->
            assertFalse(
                "the line must not carry '$forbidden'",
                seriesLine.contains(forbidden)
            )
        }
        val openLine = detailVm.substringAfter("tvdb.orders configured=")
            .substringBefore("reason=\$reason")
        listOf("apiKey", "pin", "credentials").forEach { forbidden ->
            assertFalse("the open line must not carry '$forbidden'", openLine.contains(forbidden))
        }
    }

    @Test
    fun `every failure leg has its own reason word`() {
        listOf(
            "\"no-key\"",
            "\"no-id\"",
            "\"login-failed-http-",
            "\"parked\"",
            "\"recently-failed\"",
            "\"single-order\"",
            "\"ok\""
        ).forEach { reason ->
            assertTrue("the repository names $reason", repository.contains(reason))
        }
        assertTrue(
            "an HTTP answer keeps its code",
            repository.contains("\"http-\${answer.code}\"")
        )
        assertTrue(
            "a failed login names its HTTP code in tvdb.orders too",
            repository.contains("\"login-failed-http-\${answer.code}\"") &&
                client.contains("data class LoginFailed(val code: Int) : SeasonTypesRead") &&
                client.contains("is Get.LoginFailed -> SeasonTypesRead.LoginFailed(got.code)") &&
                client.contains("?: return Get.LoginFailed(loginOutcome.code)")
        )
        assertTrue(
            "and the client keeps the code and the refusal apart",
            client.contains("internal sealed interface SeasonTypesRead") &&
                client.contains("data object Parked : SeasonTypesRead") &&
                client.contains("data class Http(val code: Int) : SeasonTypesRead") &&
                client.contains("suspend fun seasonTypesRead(context: Context, tvdbId: Int?): SeasonTypesRead")
        )
        assertTrue(
            "the old body-only read still answers the same question",
            client.contains("(seasonTypesRead(context, tvdbId) as? SeasonTypesRead.Ok)?.types")
        )
    }

    @Test
    fun `a 401 retry mints a new token instead of resending the refused one`() {
        assertTrue(
            "the retry asks for a forced login",
            client.contains("execute(context, url, forceLogin = true, allowPark = allowPark)")
        )
        assertTrue(
            "and the forced login reaches the login itself",
            client.contains("val loginOutcome = login(context, forceLogin)") &&
                client.contains("private suspend fun login(") &&
                client.contains("forceLogin: Boolean = false")
        )
        assertTrue(
            "which bypasses both caches and drops the stored copy",
            client.contains("val stored = if (forceLogin) null else store.token()") &&
                client.contains("when (val step = tvdbTokenStep(forceLogin, memoryUsable, stored)) {") &&
                client.contains("runCatching { store.clear() }")
        )
        assertTrue(
            "so TvdbTokenStore.clear() has a caller on both paths",
            client.contains("runCatching { store.clear() }") &&
                client.contains("TvdbTokenStore(context.applicationContext).clear()")
        )
    }

    @Test
    fun `a rate-limit park is not remembered as a dead show`() {
        assertTrue(
            "the parked leg returns without marking a failure",
            repository.contains(
                "TvdbApiClient.SeasonTypesRead.Parked ->\n" +
                    "                    return OrdersLookup(emptyList(), true, \"parked\")"
            )
        )
        assertEquals(
            "only the two real failures are parked",
            2,
            repository.split("TvdbOrderStore.markFailed(context, key)").size - 1
        )
    }

    @Test
    fun `a transient failure is retried in minutes, not hours`() {
        assertTrue(
            "the window is five minutes",
            store.contains("const val FAILURE_TTL_MS = 5L * 60L * 1000L")
        )
        assertTrue(
            "and the gate still asks before the read",
            repository.contains("if (TvdbOrderStore.recentlyFailed(context, key)) {") &&
                repository.contains("return OrdersLookup(emptyList(), true, \"recently-failed\")")
        )
    }

    @Test
    fun `a credential change clears every failure park`() {
        assertTrue(
            "the store can drop them all",
            store.contains("fun clearAllFailures(context: Context?)") &&
                store.contains("it.startsWith(KEY_FAILURE_PREFIX)")
        )
        assertTrue(
            "and a key or PIN change does it with the session flush",
            client.contains("fun forgetSession(context: Context)") &&
                client.contains("TvdbOrderStore.clearAllFailures(context.applicationContext)")
        )
    }

    @Test
    fun `the row does not wait on the slow Detail legs`() {
        val tvdbIdAt = detailVm.indexOf("val tvdbId = resolveTvdbIdOnce(tmdbId)")
        val awaitAt = detailVm.indexOf("val rootId = rootDeferred.await()")
        assertTrue(
            "the root-id wait and the TVDB id resolve run together",
            detailVm.contains("val rootDeferred = async {") && tvdbIdAt > 0 && awaitAt > tvdbIdAt
        )

        val lookupAt = detailVm.indexOf("val lookup = TvdbOrderRepository.lookup(getApplication(), stable, tvdbId)")
        val publishAt = detailVm.indexOf("_episodeOrders.value = lookup.options")
        val joinAt = detailVm.indexOf("TvdbOrderRepository.ensureCatalogue(", startIndex = lookupAt + 1)
        assertTrue(
            "the options are published before the join is built",
            lookupAt > 0 && publishAt > lookupAt && joinAt > publishAt
        )
        assertTrue(
            "and the lookup is the reason-carrying one",
            detailVm.contains("val lookup = TvdbOrderRepository.lookup(getApplication(), stable, tvdbId)")
        )
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    if (file.isFile) return file.readText()
                    throw AssertionError("source missing: ${file.absolutePath}")
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val TVDB = "com/kennyb1201/kbstream/data/tvdb/"
        const val TVDB_API_CLIENT = "${TVDB}TvdbApiClient.kt"
        const val TVDB_ORDER_REPOSITORY = "${TVDB}TvdbOrderRepository.kt"
        const val TVDB_ORDER_STORE = "${TVDB}TvdbOrderStore.kt"
        const val DETAIL_VIEW_MODEL = "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
    }
}
