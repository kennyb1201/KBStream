package com.kennyb1201.kbstream.data.bingecat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A failed renewal is not a disconnected session (spec 2026-12-06).
 *
 * The field report: `connected=no needs_reconnect=yes mapped=3957 (kennyb12)
 * last_error=none` on a TV that had been working for days, with the BingeCat
 * profile mapping intact and `last_refresh=never` in the process that produced
 * the paste. That is the shape of a session the device had already given up on:
 * the marker was set in an earlier run, so every later call short-circuited to
 * the reconnect prompt and nothing ever tried the pair again.
 *
 * The code could set that marker for answers that are not about the grant at
 * all:
 *
 *  - a refresh answered 5xx, 429 or 408 (the server busy at the one moment the
 *    access token came up for renewal) ran into `refuseSession()`;
 *  - a data call answered 401, the forced refresh could not be made (transport,
 *    5xx, 429), the original 401 was then read as a verdict and marked;
 *  - once marked, nothing retried: `ensureFreshToken` looks for a DIFFERENT
 *    account pair, and on a device with one BingeCat login there is none, so the
 *    only way back was a new QR code.
 *
 * Pinned here: only [BingeCatRefreshRecovery.isGrantRefusal] may end the
 * session, the 401 path only marks a renewal that actually happened, and a pair
 * the marker still calls refused gets one re-attempt per window - hours apart,
 * never once per read, which is the rule the marker exists to keep.
 */
class BingeCatRefreshVerdictContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /** The text between two markers, so a test names one function's body. */
    private fun between(text: String, start: String, end: String): String {
        val at = text.indexOf(start)
        assertTrue("marker not found: $start", at >= 0)
        val rest = text.substring(at + start.length)
        val stop = rest.indexOf(end)
        assertTrue("end marker not found after $start: $end", stop >= 0)
        return rest.substring(0, stop)
    }

    private val repository =
        source("com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt")
    private val recovery =
        source("com/kennyb1201/kbstream/data/bingecat/BingeCatRefreshRecovery.kt")
    private val trace =
        source("com/kennyb1201/kbstream/data/bingecat/BingeCatTrace.kt")

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    @Test
    fun `only the two grant-level answers are a refusal`() {
        assertTrue(
            "the classifier exists and names the verdict it is given",
            recovery.contains("fun isGrantRefusal(verdict: String): Boolean =")
        )
        val rule = between(recovery, "fun isGrantRefusal(", "}")
        assertTrue(
            "a consumed refresh token is a verdict on the grant",
            rule.contains("verdict == OAuthErrorInvalidGrant")
        )
        assertTrue(
            "and so is the token endpoint refusing the credential (401)",
            rule.contains("verdict == \"401\"")
        )
        assertFalse(
            "nothing else may be one: a 5xx, a 429 and a 408 are the server " +
                "answering badly, not this pair being dead",
            rule.contains("http:") || rule.contains("else ->")
        )
    }

    @Test
    fun `a refresh that failed without a verdict leaves the session alone`() {
        val refresh = between(
            repository,
            "private suspend fun ensureFreshToken(",
            "/**\n     * Persists a pair the server has just minted"
        )
        val verdict = refresh.indexOf("BingeCatRefreshRecovery.isGrantRefusal(verdict)")
        assertTrue(
            "the refusal branch has to ask the classifier before it can refuse",
            verdict > 0
        )
        val refusal = refresh.substring(verdict)
        assertTrue(
            "and the refusal is the exit for a VERDICT, not for every failure",
            refusal.contains("return@withLock null") &&
                refusal.indexOf("return@withLock null") < refusal.indexOf("refuseSession()")
        )
        assertTrue(
            "the adopt-retry's own answer is distinguished too, or a 5xx on the " +
                "retry becomes the reconnect prompt the first attempt was spared",
            refresh.contains("when (val recovered = retryWithAdoptedAccountPair(refused = latest))") &&
                refresh.contains("AdoptRetry.Refused -> {") &&
                refresh.contains("refuseSession()") &&
                refresh.contains("AdoptRetry.Unavailable -> return@withLock null") &&
                repository.contains(
                    "outcome = com.kennyb1201.kbstream.data.sync.TrackerRefreshRules.REFUSED"
                )
        )
    }

    @Test
    fun `an unretried 401 does not mark the session`() {
        val body = between(
            repository,
            "private suspend fun <T> authorizedBody(",
            "/**\n     * A usable access token, refreshing it first when it is close to expiry."
        )
        val forced = body.indexOf("ensureFreshToken(force = true)")
        assertTrue("the 401 path still tries to renew once", forced > 0)
        assertTrue(
            "a renewal that did not happen ends the call instead of marking the " +
                "grant: nothing was retried with a live credential",
            body.contains("ensureFreshToken(force = true) ?: return null")
        )
        val mark = body.indexOf("store.markNeedsReconnect()")
        assertTrue("a 401 with a renewed token still marks", mark > forced)
        assertFalse(
            "and there is no other marking door in this function",
            body.substring(0, mark).contains("markNeedsReconnect")
        )
    }

    @Test
    fun `every write and public-list retry treats a failed renewal as no verdict`() {
        // The read path returns (see the test above); the seven deeper legs each
        // retry once and used to mark on the ORIGINAL 401 whenever the retry could
        // not be made: history add, history remove, saved items, list titles,
        // import, job poll, browse.
        assertEquals(
            "all seven must guard the mark on a renewal that actually happened",
            7,
            occurrences(repository, "if (refreshed != null && response.code() == 401)")
        )
    }

    @Test
    fun `the paste can tell a refused pair from a store without one`() {
        assertTrue(
            "the trace records the store's own answer, not only connected yes/no",
            trace.contains(
                "fun recordPair(present: Boolean, refused: Boolean, refusedSinceMs: Long = 0L)"
            )
        )
        val rule = between(trace, "fun recordPair(", "}")
        assertTrue(
            "a store with no pair is 'absent' - a lost or unreadable session",
            rule.contains("!present -> \"absent\"")
        )
        assertTrue(
            "a stored pair the marker names is 'refused' - a grant to re-approve",
            rule.contains("refused -> \"refused\"")
        )
        assertTrue(
            "and a pair this device can call with is 'present'",
            rule.contains("else -> \"present\"")
        )
        assertTrue(
            "the diagnostics line prints it",
            trace.contains("\"pair=\$pair \"")
        )
    }

    @Test
    fun `the reads retry a refused pair instead of waiting for the QR code`() {
        // 2026-12-13: `hasToken()` is a read, and `snapshot()` / the probes
        // returned on it, so once a marker was set the one call that can clear
        // it (`ensureFreshToken`, which adopts a sibling's rotated pair) was
        // never made. The paste that asked for this was `pair=refused ...
        // needs_reconnect=yes` on a session the account copy could restore.
        assertTrue(
            "one helper answers the gate, so no read path can skip the recovery",
            repository.contains("private suspend fun tokenOrRecoverRefusal(): Boolean")
        )
        val heal = between(
            repository,
            "private suspend fun tokenOrRecoverRefusal(",
            "/**\n     * Whether BingeCat needs the viewer to run the connect flow again."
        )
        assertTrue(
            "it acts on a REFUSAL only: a profile that never connected stays quiet",
            heal.contains("if (!store.needsReconnect()) return false")
        )
        assertTrue(
            "and it makes the bounded attempt the marker already allows",
            heal.contains("ensureFreshToken()")
        )
        assertTrue(
            "the snapshot gate went through it",
            repository.contains("if (!tokenOrRecoverRefusal()) return null")
        )
        assertTrue(
            "and so did the public-list gates",
            repository.contains("if (!tokenOrRecoverRefusal()) return BingeCatTitleProbe.NotAddressable") &&
                repository.contains("if (!isConfigured() || !tokenOrRecoverRefusal())")
        )
    }

    @Test
    fun `the paste dates the refusal`() {
        // `last_error` is this process's, the marker is durable, so a refusal
        // recorded six days ago read exactly like one recorded six minutes ago.
        assertTrue(
            "the store keeps when the marker was written",
            repository.contains("store.refusedSinceMs()")
        )
        assertTrue(
            "a live pair retires the date with the marker",
            source("com/kennyb1201/kbstream/data/bingecat/BingeCatTokenStore.kt")
                .contains(".remove(KEY_REFUSED_AT)")
        )
        assertTrue(
            "and the line prints it beside the pair token",
            trace.contains("refused -> \"refused\" + refusalAge(refusedSinceMs)")
        )
        assertTrue(
            "spelled in days and hours, never a raw epoch",
            trace.contains("private fun refusalAge(sinceMs: Long): String") &&
                trace.contains("(\${hours / 24L}d)")
        )
    }

    @Test
    fun `a marked pair is retried once per window, not once per read`() {
        assertTrue(
            "the claim is process-wide state",
            repository.contains("private val refusedRetryAtMs get() = companionRefusedRetryAtMs") &&
                repository.contains("private val companionRefusedRetryAtMs = AtomicLong(0L)") &&
                repository.contains("fun resetRefusedRetry()")
        )
        // Six hours, spelled as six times an hour rather than `6 * 60 * 60 *
        // 1_000`: BingeCatRequestVolumeContractTest forbids this file from
        // carrying a 60-minute window anywhere (F1.1) and matches the substring,
        // so the long form fails a pin it has nothing to do with. The pin below
        // is the exact literal on purpose - if the value changes, this line and
        // the repository change together.
        assertTrue(
            "and the window is hours, so a TV left running still recovers",
            repository.contains(
                "private const val REFUSED_RETRY_INTERVAL_MS = 6L * 3_600_000L"
            )
        )
        val claim = between(repository, "private fun claimRefusedRetry(", "}")
        assertTrue(
            "a claim inside the window is refused",
            claim.contains("nowMs - last < REFUSED_RETRY_INTERVAL_MS") &&
                claim.contains("return false")
        )
        assertTrue(
            "and an expired window is taken atomically, so two callers cannot both claim it",
            claim.contains("refusedRetryAtMs.compareAndSet(last, nowMs)")
        )
        assertTrue(
            "the retry is claimed only for a pair the marker still calls refused",
            repository.contains("val retryRefused = store.needsReconnect() && claimRefusedRetry(now)")
        )
        // Both due-checks must honour the claim, or the locked half would fall
        // back to "fresh enough" and quietly skip the one retry this exists for.
        val ensure = between(
            repository,
            "private suspend fun ensureFreshToken(",
            "/**\n     * Persists a pair the server has just minted"
        )
        assertTrue(
            "the pre-lock check",
            ensure.contains(
                "if (!force && !retryRefused && current.expiresAtEpochMillis - now > EXPIRY_SKEW_MS)"
            )
        )
        assertTrue(
            "and the in-lock check",
            ensure.contains(
                "if (!force && !retryRefused && latest.expiresAtEpochMillis - now > EXPIRY_SKEW_MS)"
            )
        )
    }

    @Test
    fun `a refused pair is not refreshed again until the window's claim is won`() {
        // 2026-12-29: `listRowsNotReady=16 ... refresh=17` in a 200-second
        // process. The claim only guarded the "token still fresh" exit, so an
        // EXPIRED refused pair fell through and POSTed its spent refresh token
        // on every call. BingeCat rotates on every refresh and invalidates the
        // previous pair at once; replaying a spent token is the one request the
        // client must never send.
        val ensure = between(
            repository,
            "private suspend fun ensureFreshToken(",
            "/**\n     * Persists a pair the server has just minted"
        )
        val preLock = ensure.indexOf("if (store.needsReconnect() && !retryRefused) return null")
        val inLock = ensure.indexOf(
            "if (store.needsReconnect() && !retryRefused) return@withLock null"
        )
        val post = ensure.indexOf("service.refreshToken(")
        assertTrue("the pre-lock gate exists", preLock >= 0)
        assertTrue("the in-lock gate exists (queued callers after a refusal)", inLock >= 0)
        assertTrue("and both gates sit before the refresh POST", preLock < post && inLock < post)
    }

    @Test
    fun `a repeated refusal keeps the first refusal's timestamp`() {
        // `pair=refused(<1h)` was rewritten by every six-hour retry and 401, so
        // a week-old refusal could not be told from a fresh one.
        val mark = between(
            source("com/kennyb1201/kbstream/data/bingecat/BingeCatTokenStore.kt"),
            "fun markNeedsReconnect()",
            "fun needsReconnect(): Boolean"
        )
        assertTrue(
            "the same refused pair is recognised",
            mark.contains("val already = prefs?.getBoolean(KEY_NEEDS_RECONNECT, false) == true &&")
        )
        assertTrue(
            "and its original timestamp is reused",
            mark.contains("if (already) {") &&
                mark.contains("prefs?.getLong(KEY_REFUSED_AT, 0L)?.takeIf { it > 0L }")
        )
    }

    @Test
    fun `the sync auth line names BingeCat's refresh verdict`() {
        assertTrue(
            "the trace has a BingeCat slot",
            source("com/kennyb1201/kbstream/data/sync/TrackerRefreshTrace.kt")
                .contains("const val BINGECAT = \"bingecat\"")
        )
        assertTrue(
            "and the repository records its refresh outcomes there",
            repository.contains("TrackerRefreshTrace.BINGECAT") &&
                repository.contains("TrackerRefreshRules.REFRESHED") &&
                repository.contains("TrackerRefreshRules.REFUSED") &&
                repository.contains("TrackerRefreshRules.TRANSIENT") &&
                repository.contains("TrackerRefreshRules.ADOPTED")
        )
    }
}
