package com.kennyb1201.kbstream.ui.library

import com.kennyb1201.kbstream.ui.home.untilNextLocalMidnightMs
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B (spec 2026-12-22): paint honesty, failure states, keep-last-good, midnight rollover. */
class CalendarUpcomingBatchBContractTest {

    @Test
    fun `midnight helper lands on the next local day boundary`() {
        val zone = ZoneId.of("America/New_York")
        val now = ZonedDateTime.of(2026, 12, 22, 23, 59, 30, 0, zone).toInstant().toEpochMilli()
        assertEquals(30_000L, untilNextLocalMidnightMs(now, zone))
        assertEquals(1_000L, untilNextLocalMidnightMs(now + 30_000L, zone))
    }

    @Test
    fun `empty month waits for completed resolution and partial failures are retryable`() {
        val pane = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarPane.kt")
        assertTrue(pane.contains("state.monthIsEmpty && !state.resolved"))
        assertTrue(pane.contains("CalendarPartialNotice("))
        assertTrue(pane.contains("onRetryMonth = viewModel::retryMonth"))
        assertTrue(pane.contains("landFocusOn(retryRequester)"))

        val ledger = source("com/kennyb1201/kbstream/ui/library/CalendarLegLedger.kt")
        assertTrue(ledger.contains("fun someAttemptedFailed()"))
        assertTrue(ledger.contains("val failedCount: Int"))
    }

    @Test
    fun `failed season is not cached and air-date and midnight invalidate cached months`() {
        val vm = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt")
        assertTrue(vm.contains("fetchedSeasons.firstOrNull { (_, result) -> result.isFailure }"))
        assertTrue(vm.contains("airDateRepository.updates.collect"))
        assertTrue(vm.contains("delay(untilNextLocalMidnightMs())"))
        assertTrue(vm.contains("retryMonth()"))
    }

    @Test
    fun `failed local leg keeps last good and legitimately empty clears snapshot`() {
        val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        assertTrue(home.contains("if (localLoad.failed)"))
        assertTrue(home.contains("LocalNextUpSnapshot.save("))
        assertTrue(home.contains("!localUpcomingLegFailed"))
        assertTrue(home.contains("delay(untilNextLocalMidnightMs())"))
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
        throw AssertionError("main source root not found")
    }
}
