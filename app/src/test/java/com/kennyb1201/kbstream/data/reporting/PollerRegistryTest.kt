package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Polling only while visible (spec 2026-12-08).
 *
 * The rule has two halves that fail differently: the state each loop reports
 * (this file's [PollerRegistry] cases - a line that says "stopped" for a loop
 * that is running is worse than no line at all), and the gates that decide
 * whether the loop exists or fires where it lives (the source pins below, which
 * are the only way to check a coroutine's conditions without an Android
 * runtime).
 *
 * The field report behind it: a viewer could not tell from a paste why the app
 * kept waking, so every poller looked equally guilty - including the ones that
 * were not running.
 */
class PollerRegistryTest {

    private val now = 1_000_000_000_000L

    @Before
    fun setUp() = PollerRegistry.reset()

    // ── The line ──────────────────────────────────────────────────────────

    @Test
    fun `every poller is named before anything runs`() {
        val line = PollerRegistry.line(now)
        listOf("sports-hub 30s stopped", "live-scores 30s stopped", "epg-watchdog 5s stopped")
            .forEach { part ->
                assertTrue("$part must be in: $line", line.contains(part))
            }
        assertEquals(
            "and nothing has fired yet",
            3,
            line.split("last never").size - 1
        )
    }

    @Test
    fun `start, fire and stop are what the line reads`() {
        PollerRegistry.start("epg-watchdog")
        PollerRegistry.fire("epg-watchdog", now - 2_000L)
        assertTrue(
            "an import in progress shows the watchdog awake and fresh",
            PollerRegistry.line(now).contains("epg-watchdog 5s running last 2s ago")
        )
        PollerRegistry.stop("epg-watchdog")
        val line = PollerRegistry.line(now)
        assertTrue(
            "an idle guide shows it stopped, with its last fire kept",
            line.contains("epg-watchdog 5s stopped last 2s ago")
        )
        assertFalse("and the sports hub is untouched", PollerRegistry.isRunning("sports-hub"))
    }

    @Test
    fun `a name that is not a poller cannot invent a line`() {
        PollerRegistry.start("not-a-poller")
        PollerRegistry.fire("not-a-poller", now)
        assertFalse(PollerRegistry.isRunning("not-a-poller"))
        assertFalse(
            "the catalogue is the whole list: " + PollerRegistry.line(now),
            PollerRegistry.line(now).contains("not-a-poller")
        )
    }

    @Test
    fun `the wait is readable at every scale`() {
        PollerRegistry.fire("sports-hub", now - 90_000L)
        assertTrue(
            "minutes for a long sleep",
            PollerRegistry.line(now).contains("sports-hub 30s running last 1m ago")
        )
        PollerRegistry.fire("live-scores", now - 2L * 3_600_000L)
        assertTrue(
            "hours when something has been off for a while",
            PollerRegistry.line(now).contains("live-scores 30s running last 2h ago")
        )
        PollerRegistry.fire("epg-watchdog", now + 5_000L)
        assertTrue(
            "a clock put back reads as just now, never as a negative wait",
            PollerRegistry.line(now).contains("epg-watchdog 5s running last 0s ago")
        )
    }

    // ── The gates, read from source ───────────────────────────────────────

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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun bodyOf(text: String, signature: String, until: String): String {
        val start = text.indexOf(signature)
        assertTrue("$signature must exist", start >= 0)
        val end = text.indexOf(until, start + signature.length)
        assertTrue("$until must bound $signature", end > start)
        return text.substring(start, end)
    }

    private val feed by lazy {
        source("com/kennyb1201/kbstream/data/sports/LiveScoreFeed.kt")
    }
    private val hub by lazy {
        source("com/kennyb1201/kbstream/ui/sports/SportsHubViewModel.kt")
    }
    private val watchdog by lazy {
        source("com/kennyb1201/kbstream/data/iptv/EpgImportWatchdog.kt")
    }
    private val diagnostics by lazy {
        source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
    }
    private val report by lazy {
        bodyOf(diagnostics, "internal suspend fun build(", "private fun deviceLine(")
    }

    @Test
    fun `the guide's score poll parks when nobody can see it`() {
        val loop = bodyOf(feed, "fun attach(context: Context)", "fun detach()")
        assertTrue(
            "a backgrounded app costs no score request",
            loop.contains("AppPresence.isForeground")
        )
        assertTrue(
            "and neither does a film: a score poll is not playback's machinery",
            loop.contains("PlaybackPresence.isActive")
        )
        assertTrue(
            "the parked loop says so, and the working one says it fired",
            loop.contains("PollerRegistry.stop(POLLER)") &&
                loop.contains("PollerRegistry.fire(POLLER)")
        )
        assertTrue(
            "an idle slate sets the next beat instead of the flat 30s one",
            loop.contains("LiveScorePollWindow.nextDelayMs(")
        )
        assertTrue(
            "the caller that leaves releases the poller with its loop",
            bodyOf(feed, "fun detach()", "private suspend fun pollOnce(")
                .contains("PollerRegistry.stop(POLLER)")
        )
    }

    @Test
    fun `the sports hub's tick parks on background and playback, and fires when it polls`() {
        val sync = bodyOf(hub, "private fun syncLivePoll()", "private suspend fun refreshLeagues(")
        assertTrue(
            "nothing is reported running until a loop is armed",
            sync.contains("PollerRegistry.stop(POLLER)") &&
                sync.contains("PollerRegistry.start(POLLER)")
        )
        assertTrue(
            "and a beat with the app away or a film playing is skipped",
            sync.contains("AppPresence.isForeground") &&
                sync.contains("PlaybackPresence.isActive")
        )
        assertTrue(
            "the fetch itself is what marks a fire",
            bodyOf(hub, "private suspend fun refreshLeagues(", "if (fresh.isEmpty()) return false")
                .contains("PollerRegistry.fire(POLLER)")
        )
        assertTrue(
            "leaving the hub stops it at once, not one beat later",
            bodyOf(hub, "fun pauseLivePoll()", "fun resumeLivePoll()")
                .contains("PollerRegistry.stop(POLLER)")
        )
    }

    @Test
    fun `the guide watchdog polls only while an import runs`() {
        assertTrue(
            "the watcher starts with its import",
            watchdog.contains("PollerRegistry.start(POLLER)")
        )
        assertTrue(
            "counts each tick",
            watchdog.contains("PollerRegistry.fire(POLLER)")
        )
        assertTrue(
            "and stops on every way out, including a stall abort",
            watchdog.contains("watcher.invokeOnCompletion { PollerRegistry.stop(POLLER) }")
        )
        val pollBlock = bodyOf(watchdog, "val watcher = launch {", "watcher.invokeOnCompletion")
        assertFalse(
            "no start of its own outside the import's lifetime",
            pollBlock.contains("PollerRegistry.start(")
        )
    }

    @Test
    fun `the diagnostics report carries the pollers line`() {
        assertTrue(
            "one line, every poller, in the header the paste is read for",
            report.contains("report.appendLine(PollerRegistry.line())")
        )
    }
}
