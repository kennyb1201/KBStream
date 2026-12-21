package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A paste line must say what its numbers are, and it must still say it after a
 * restart (2026-12-13).
 *
 * Four reports from the 14:34 paste on 0.9.897 were read as faults and were not:
 *
 *  - `library spent=500/400 BLOCKED` looked like the library leg spending 500 of
 *    its 400. The 500 is the ACCOUNT's total and the 400 is the leg's stop; the
 *    leg's own share was never printed.
 *  - `sync secrets: ... pushed=0` looked like a device that had never published.
 *    Every number on that line is this process's.
 *  - `lastPush=never` is this process's timestamp, so it said "never" about a
 *    device that pushes every minute.
 *  - `trakt=7` is a count of watched episodes for the title on screen. It was
 *    read as a fault too, so the shape it comes from is pinned here.
 *
 * And one that WAS a fault: a `cwload` row's 8-second budget started before it
 * queued for a permit, so `permitWaitP95=5138ms` was time the row spent doing
 * nothing out of its own allowance.
 */
class PasteLineHonestyContractTest {

    private val sourceRoot: File by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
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

    private val budget =
        source("com/kennyb1201/kbstream/data/simkl/SimklDailyBudget.kt")
    private val secrets =
        source("com/kennyb1201/kbstream/data/sync/secret/SyncSecretTrace.kt")
    private val sync = source("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
    private val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
    private val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    private val watched = source("com/kennyb1201/kbstream/data/reporting/WatchedKeysTrace.kt")
    private val bingecat = source("com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt")

    @Test
    fun `the library line names three different numbers`() {
        val line = budget.substringAfter("fun libraryCeilingLine(")
            .substringBefore("private fun readLimitForLocked(")
        assertTrue(
            "this leg's own requests: $line",
            line.contains("\"library req=\$legSpend stop=\$limit total=\$spent\"")
        )
        assertTrue(
            "and the BLOCKED verdict still compares the account total with the stop",
            line.contains("if (spent >= limit) \" BLOCKED\" else \"\"")
        )
        assertFalse(
            "one number under two names is what misled the reader",
            line.contains("library spent=")
        )
    }

    @Test
    fun `the secret counters say they are this run`() {
        assertTrue(
            "the four counters are in memory, so the line has to say so",
            secrets.contains("skipped=\$skippedLocked (this run)")
        )
    }

    @Test
    fun `a push that landed is remembered across processes`() {
        assertTrue(
            "the durable key",
            source("com/kennyb1201/kbstream/data/sync/SyncPushDiagnostics.kt")
                .contains("const val PREFS_LAST_PUSH_AT = \"pushdiag:last_push_at\"")
        )
        assertTrue(
            "every path that sets the in-memory stamp also writes the pref",
            sync.contains("recordPushAt(flushedAt)") &&
                sync.contains("recordPushAt(pushedAt)") &&
                sync.contains(".putLong(SyncPushDiagnostics.PREFS_LAST_PUSH_AT, atMs)")
        )
        assertTrue(
            "and no path may set the flow alone any more: one writer, the helper",
            sync.split("_lastPushAtMs.value = ").size - 1 == 1
        )
        assertTrue(
            "the line reads the newer of the two",
            diagnostics.contains("SupabaseSync.lastPushLandedAtMs(context)")
        )
    }

    @Test
    fun `trakt equals a count, which is what the line says`() {
        assertTrue(
            "an answered leg prints its episode count",
            watched.contains("episodes != null -> episodes.size.toString()")
        )
        assertTrue(
            "and an unanswered one says so instead of printing zero",
            watched.contains("else -> \"no-answer\"")
        )
    }

    @Test
    fun `a dropped upcoming line never prints a null episode`() {
        val drop = home.substringAfter("dropped: no next air for")
            .substringBefore("continue")
        assertFalse(
            "SnullEnull on the 17:28 paste: nineteen lines said nothing: $drop",
            drop.contains("S\${item.season}E\${item.episode}")
        )
        assertTrue(
            "the pair is printed only when both halves are known",
            home.contains("item.season?.let { season ->") &&
                home.contains("item.episode?.let { episode -> \" S\${season}E\$episode\" }")
        )
    }

    @Test
    fun `a rail the viewer is not looking at is not a slow span`() {
        assertTrue(
            "a below-fold compose measures when the viewer scrolled",
            home.contains("if (facts.visible) PerfTrace.record(\"home.cwComposed\", atMs)")
        )
        assertTrue(
            "and a below-fold repaint the same",
            home.contains("if (facts.visible) PerfTrace.record(\"home.cwRepaint\", atMs)")
        )
    }

    @Test
    fun `every bingecat read leg can adopt the accounts newer pair`() {
        val rows = bingecat.substringAfter("suspend fun listRows(")
            .substringBefore("fun cachedSnapshot(")
        assertTrue(
            "listRows asked the refusal-blind gate: two pinned rails stayed empty: $rows",
            !rows.contains("if (!isReady()) return done(\"notReady\", null)")
        )
        assertTrue(
            "it recovers the pair first, like snapshot and the probes",
            rows.contains("tokenOrRecoverRefusal()") &&
                (rows.contains("mappedProfileId() == null") ||
                    rows.contains("mappedProfileId() != null"))
        )
    }

    @Test
    fun `a rows budget starts after its permit, not before the queue`() {
        val pass = home.substringAfter("var zombieRow = false")
            .substringBefore("if (zombieRow) return@cwLocalItemsIncrementally null")
        val permit = pass.indexOf("lookupSemaphore.withPermit {")
        val budgetClock = pass.indexOf("withTimeoutOrNull(UP_NEXT_ROW_ENRICH_TIMEOUT_MS)")
        val notePermit = pass.indexOf("localProgress.notePermit(rowClock, cwClockMs())")
        assertTrue("the permit must be taken", permit >= 0)
        assertTrue("and the row's timeout must follow it: $pass", budgetClock > permit)
        assertTrue(
            "the wait is still timed, and now it is outside the budget it used to eat",
            notePermit in permit..budgetClock
        )
    }
}
