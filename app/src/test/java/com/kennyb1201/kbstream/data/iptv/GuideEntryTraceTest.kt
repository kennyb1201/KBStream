package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guide entry measurement (spec 2026-11-15, guide grid entry F1).
 *
 * The entry was UNMEASURED - no `guide.*` label existed anywhere - so "the guide
 * is slow to open" had no answer at all, and the 102-120 MB database size was
 * the only thing anyone could point at. This pins what the number means: the
 * screen composing to the first window answer that carries PROGRAMS (an empty
 * answer is a channel with no EPG here, not a drawn row), once per entry, with
 * the counts and the two facts the spec asks the report to state - the entry
 * query's scope and where the guide match runs.
 *
 * [GuideEntryTrace] takes its clock as a parameter, so every branch is reachable
 * without a device.
 */
class GuideEntryTraceTest {

    @Test
    fun `the entry leg is measured to the first row with programs in it`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)

        GuideEntryTrace.onFirstRows(channels = 12, programs = 37, atMs = 2_450L)

        assertEquals(
            "screen composed to first drawn row",
            1_450L,
            PerfTrace.latestByPrefix("guide.entry").firstOrNull()?.second
        )
        val line = GuideTrace.lines().single()
        assertTrue("named for the spec's label", line.startsWith("guide.entry first-row=1450ms"))
        assertTrue("with what it built", line.contains("channels=12") && line.contains("programs=37"))
        assertTrue(
            "and the entry query's scope, so the next paste cannot be read as " +
                "'it loads the whole database' by assumption",
            line.contains("scope=window")
        )
        assertTrue(
            "and where the match ran: on entry, from the cached table first",
            line.contains("match=entry-cached")
        )
    }

    @Test
    fun `an empty answer does not close the leg`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)

        // A channel with no EPG in this window answers successfully and empty.
        // Counting it would report a fast entry for a grid that is still blank.
        GuideEntryTrace.onFirstRows(channels = 12, programs = 0, atMs = 1_200L)
        assertTrue(PerfTrace.latestByPrefix("guide.entry").isEmpty())
        assertTrue(GuideTrace.lines().isEmpty())

        GuideEntryTrace.onFirstRows(channels = 12, programs = 9, atMs = 4_000L)
        assertEquals(
            "the leg ends at the answer that actually draws rows",
            3_000L,
            PerfTrace.latestByPrefix("guide.entry").firstOrNull()?.second
        )
    }

    @Test
    fun `one entry is measured once`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.onFirstRows(channels = 12, programs = 5, atMs = 2_000L)
        // A scroll later answers more windows; those are not the entry.
        GuideEntryTrace.onFirstRows(channels = 12, programs = 40, atMs = 60_000L)

        assertEquals(
            "the scroll must not overwrite the entry figure",
            1_000L,
            PerfTrace.latestByPrefix("guide.entry").firstOrNull()?.second
        )
        assertEquals(1, GuideTrace.lines().size)
    }

    @Test
    fun `a second open is measured again`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 0L + 10L)
        GuideEntryTrace.onFirstRows(channels = 3, programs = 4, atMs = 310L)
        GuideEntryTrace.markEntry(atMs = 5_000L)
        GuideEntryTrace.onFirstRows(channels = 3, programs = 4, atMs = 5_600L)

        assertEquals(
            "re-arming is what makes S1 comparable across opens",
            600L,
            PerfTrace.latestByPrefix("guide.entry").firstOrNull()?.second
        )
    }

    // ── interactive: rows AND focus (spec 2026-12-10, F7) ──────────────────

    @Test
    fun `interactive needs both the rows and the focus, and is written once`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)

        // Rows first: the window read answers before the grid's grab lands.
        GuideEntryTrace.onFirstRows(channels = 8, programs = 70, atMs = 2_400L)
        assertTrue(
            "rows alone are not an interactive entry",
            GuideTrace.lines().none { it.startsWith("guide.entry interactive=") }
        )

        GuideEntryTrace.markFocusLanded("channel", atMs = 3_100L)
        val line = GuideTrace.lines().single { it.startsWith("guide.entry interactive=") }
        assertTrue(
            "the leg ends at the LATER half - a fast row with slow focus is still slow",
            line.startsWith("guide.entry interactive=2100ms")
        )
        assertTrue("and it says where focus landed", line.contains("focus=channel"))

        GuideEntryTrace.markFocusLanded("cell", atMs = 9_000L)
        assertEquals(
            "one interactive line per entry",
            1,
            GuideTrace.lines().count { it.startsWith("guide.entry interactive=") }
        )
    }

    @Test
    fun `focus before the rows still closes the line when the rows land`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.markFocusLanded("channel", atMs = 1_200L)
        GuideEntryTrace.onFirstRows(channels = 8, programs = 70, atMs = 1_900L)

        val line = GuideTrace.lines().single { it.startsWith("guide.entry interactive=") }
        assertTrue(line.startsWith("guide.entry interactive=900ms"))
    }

    @Test
    fun `a stage from another chunk cannot write the entry line`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)

        GuideEntryTrace.markStage("query", 900L, chunk = "tail")
        GuideEntryTrace.markFlag("warm=hit", chunk = "fill")

        GuideEntryTrace.onFirstRows(channels = 8, programs = 5, atMs = 2_000L)
        val line = GuideTrace.lines().single()
        assertTrue(
            "the entry owns its head read's stages and nobody else's (fact 7)",
            !line.contains("query=900ms") && !line.contains("warm=hit")
        )
    }

    @Test
    fun `D4 an explicit foreign entry identity cannot close the open line`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.attachRequest("entry-a")
        GuideEntryTrace.onFirstRows(
            channels = 8,
            programs = 20,
            atMs = 1_500L,
            chunk = "fill",
            entryRequestId = "entry-b"
        )
        assertTrue("a foreign request cannot close this entry", GuideTrace.lines().isEmpty())

        GuideEntryTrace.onFirstRows(
            channels = 8,
            programs = 20,
            atMs = 1_600L,
            chunk = "fill",
            entryRequestId = "entry-a"
        )
        val line = GuideTrace.lines().single()
        assertTrue("the identity read names its closer", line.contains("closedBy=fill"))
        assertTrue(line.contains("first-row=600ms"))
        GuideEntryTrace.markEntry(atMs = 0L)
    }

    @Test
    fun `D4 a non-entry read that paints first names itself as grid`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.attachRequest("entry-a")
        GuideEntryTrace.onFirstRows(
            channels = 8,
            programs = 12,
            atMs = 1_700L,
            chunk = "head",
            entryRequestId = null
        )
        val line = GuideTrace.lines().single()
        assertTrue("a non-entry read is named rather than silently closing as head", line.contains("closedBy=grid"))
        GuideEntryTrace.markEntry(atMs = 0L)
    }

    @Test
    fun `D1 fill stage names are renamed and resolve boundaries cover the leg`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.attachRequest("entry-1")
        GuideEntryTrace.clockMs = { 1_500L }
        GuideEntryTrace.markHeadAnswered(0, 8)
        GuideEntryTrace.clockMs = { 1_700L }
        GuideEntryTrace.markStage("matchCache", 100L, "fill", "entry-1")
        GuideEntryTrace.markFlag("snapshot=deferred", "fill", "entry-1")
        GuideEntryTrace.clockMs = { 2_000L }
        GuideEntryTrace.markStage("deferredSnapshot", 300L, "fill", "entry-1")
        GuideEntryTrace.markResolveStart("fill", "entry-1")
        GuideEntryTrace.clockMs = { 2_500L }
        GuideEntryTrace.markStage("fillByNameIndex", 100L, "fill", "entry-1")
        GuideEntryTrace.clockMs = { 2_600L }
        GuideEntryTrace.markStage("resolve", 600L, "fill", "entry-1")
        GuideEntryTrace.markStage("deferredResolve", 600L, "fill", "entry-1")
        GuideEntryTrace.clockMs = { 2_650L }
        GuideEntryTrace.markStage("fillWriteGate", 0L, "fill", "entry-1")
        GuideEntryTrace.markStage("fillMatchInsert", 5L, "fill", "entry-1")
        GuideEntryTrace.markStage("query", 50L, "fill", "entry-1")
        GuideEntryTrace.clockMs = { 2_700L }
        GuideEntryTrace.markStage("publish", 10L, "fill", "entry-1")
        GuideEntryTrace.onFirstRows(
            channels = 8,
            programs = 70,
            atMs = 2_700L,
            chunk = "fill",
            entryRequestId = "entry-1"
        )

        val line = GuideTrace.lines().single()
        assertTrue("fill matchCache is renamed so it cannot dedupe against head", line.contains("fillMatchCache="))
        assertFalse("the bare head stage name is not used by fill", line.contains(" matchCache="))
        assertTrue(line.contains("fillByNameIndex="))
        assertTrue(line.contains("fillWriteGate="))
        assertTrue(line.contains("fillMatchInsert="))
        assertTrue(line.contains("accounts[") && line.contains("fillResolveStart@t=1000ms"))
        assertTrue(line.contains("fillResolve@t=1600ms"))
        assertTrue(line.contains("fillPublish@t=1700ms"))
        assertTrue("boundaries cover the leg: publish closes it at 1700ms", line.contains("unaccounted=0ms"))
        assertTrue(line.contains("closedBy=fill"))
        GuideEntryTrace.clockMs = { android.os.SystemClock.elapsedRealtime() }
        GuideEntryTrace.markEntry(atMs = 0L)
    }

    @Test
    fun `nothing is recorded before the guide is opened`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.onFirstRows(channels = 4, programs = 4, atMs = 900L)
        assertTrue(PerfTrace.latestByPrefix("guide.entry").isEmpty())
        assertFalse(GuideTrace.lines().any { it.startsWith("guide.entry") })
    }

    // ── The verified entry shape, pinned so it cannot drift silently ──────

    @Test
    fun `the entry query is window-scoped and the grid asks only for what it draws`() {
        val repository = read("data/iptv/IptvRepository.kt")
        val grid = read("ui/iptv/GuideGridView.kt")
        assertTrue(
            "programs are read for the channels asked and the window drawn - " +
                "not the whole database",
            repository.contains("getProgramsForChannelsInWindowLite(") &&
                repository.contains("windowStart = windowStart") &&
                repository.contains("windowEnd = windowEnd")
        )
        assertTrue(
            "the grid requests the visible rows plus a page of lookahead",
            grid.contains("GuideGrid.LOOKAHEAD_ROWS") &&
                read("ui/iptv/GuideGridRules.kt").contains("const val LOOKAHEAD_ROWS = 12")
        )
        assertTrue(
            "and one request is bounded in channels and chunked in queries",
            read("ui/iptv/IptvViewModel.kt").contains("MAX_GUIDE_CHANNELS_PER_REQUEST = 80") &&
                repository.contains("PROGRAM_QUERY_BATCH_SIZE = 200") &&
                repository.contains(
                    "MAX_PROGRAM_ROWS_PER_BATCH =\n" +
                        "            PROGRAM_QUERY_BATCH_SIZE * PROGRAMS_PER_CHANNEL_TARGET"
                )
        )
    }

    @Test
    fun `both screens mark the entry and only a successful window answer closes it`() {
        assertTrue(
            "the television guide",
            read("ui/iptv/GuideScreen.kt").contains("GuideEntryTrace.markEntry()")
        )
        assertTrue(
            "and the phone's",
            read("ui/mobile/GuideScreenMobile.kt").contains("GuideEntryTrace.markEntry()")
        )
        val viewModel = read("ui/iptv/IptvViewModel.kt")
        val success = viewModel.substringAfter("result.onSuccess { loaded ->")
        assertTrue(
            "the leg is closed on SUCCESS: a failed read is a blank row, not an " +
                "entry that finished",
            success.substringBefore("result.onFailure").contains("GuideEntryTrace.onFirstRows(")
        )
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
