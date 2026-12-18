package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Smoothness round 3 follow-up, Batch B (spec 2026-12-17). */
class GuideDeferredLegsTest {

    @After
    fun tearDown() {
        GuideEntryTrace.markEntry(atMs = 0L)
        GuideEntryTrace.clockMs = { android.os.SystemClock.elapsedRealtime() }
        GuideTrace.reset()
        PerfTrace.reset()
    }

    @Test
    fun `head answers 0 of 8 then fill closes the line with deferred spans and no gap`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.attachRequest("entry-1")
        GuideEntryTrace.clockMs = { 1_100L }
        GuideEntryTrace.markHeadAnswered(0, 8)
        GuideEntryTrace.markFlag("snapshot=deferred")
        GuideEntryTrace.markFlag("resolve=deferred")
        GuideEntryTrace.clockMs = { 1_400L }
        GuideEntryTrace.markStage("snapshot", 300L, "fill", "entry-1")
        GuideEntryTrace.markStage("deferredSnapshot", 300L, "fill", "entry-1")
        GuideEntryTrace.clockMs = { 1_700L }
        GuideEntryTrace.markStage("resolve", 300L, "fill", "entry-1")
        GuideEntryTrace.markStage("deferredResolve", 300L, "fill", "entry-1")
        GuideEntryTrace.clockMs = { 1_800L }
        GuideEntryTrace.markStage("query", 100L, "fill", "entry-1")
        GuideEntryTrace.markStage("publish", 10L, "fill", "entry-1")
        GuideEntryTrace.onFirstRows(channels = 8, programs = 70, atMs = 1_800L)

        val line = GuideTrace.lines().single()
        assertTrue(line.contains("headAnswered=0/8"))
        assertTrue(line.contains("fillSnapshot=300ms"))
        assertTrue(line.contains("fillResolve=300ms"))
        assertTrue(line.contains("fillQuery=100ms"))
        assertTrue(line.contains("fillPublish=10ms"))
        assertTrue(line.contains("deferredSnapshot=300ms"))
        assertTrue(line.contains("deferredResolve=300ms"))
        assertTrue(line.contains("accounts["))
        assertTrue(line.contains("@t="))
        assertTrue(line.contains("unaccounted=0ms"))
    }

    @Test
    fun `head answers 8 of 8 closes on the head with no fill spans`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.attachRequest("entry-2")
        GuideEntryTrace.clockMs = { 1_500L }
        GuideEntryTrace.markHeadAnswered(8, 8)
        GuideEntryTrace.markStage("query", 20L)
        GuideEntryTrace.markStage("publish", 5L)
        GuideEntryTrace.onFirstRows(channels = 8, programs = 70, atMs = 1_500L)

        val line = GuideTrace.lines().single()
        assertTrue(line.contains("headAnswered=8/8"))
        assertFalse(line.contains("fillSnapshot="))
        assertFalse(line.contains("fillResolve="))
        assertTrue(line.contains("unaccounted=0ms"))
    }

    @Test
    fun `a read for another entry or a tail read cannot write the open line`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.attachRequest("entry-3")
        GuideEntryTrace.clockMs = { 1_200L }
        GuideEntryTrace.markStage("snapshot", 100L, "fill", "other-entry")
        GuideEntryTrace.markStage("query", 100L, "tail")
        GuideEntryTrace.onFirstRows(channels = 8, programs = 10, atMs = 1_200L)

        val line = GuideTrace.lines().single()
        assertFalse(line.contains("fillSnapshot="))
        assertFalse(line.contains("query=100ms"))
    }

    @Test
    fun `the intent path runs its own fill and later grid reads dedupe`() {
        val vm = source("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt")
        val repo = source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        assertTrue(vm.contains("entryRequestId = entryRequestId"))
        assertTrue(vm.contains("if (headOnly) {"))
        val gateAt = vm.indexOf("if (headOnly) {")
        val fillAt = vm.indexOf("readChunk(fillIds, cachedOnly = false", gateAt)
        assertTrue(fillAt > gateAt)
        assertTrue(vm.contains("gridWindowInFlight"))
        assertTrue(vm.contains("markHeadAnswered("))
        assertTrue(vm.contains("markElapsed(\"playlistWait\")"))
        assertTrue(vm.contains("markElapsed(\"channelFilter\")"))
        assertTrue(vm.contains("markElapsed(\"indexBuild\")"))
        assertTrue(repo.contains("\"deferredSnapshot\""))
        assertTrue(repo.contains("\"deferredResolve\""))
        assertTrue(repo.contains("snapshotLockWait"))
        assertTrue(
            source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
                .contains("markElapsed(\"sidebarCompose\")")
        )
    }

    @Test
    fun `D1 and D2 stamp resolve sub-stages and publish before the match write`() {
        val trace = source("com/kennyb1201/kbstream/data/iptv/GuideEntryTrace.kt")
        val repo = source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        val vm = source("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt")
        val home = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        assertTrue(
            "fill matchCache is renamed in the stage map",
            trace.contains("chunk == \"fill\" && name == \"matchCache\" -> \"fillMatchCache\"")
        )
        assertTrue(
            "resolve start boundary exists",
            trace.contains("fun markResolveStart(") && trace.contains("fillResolveStart")
        )
        assertTrue(
            "resolve sub-stages are named",
            repo.contains("fillByNameIndex") &&
                repo.contains("\"\${prefix}WriteGate\"") &&
                repo.contains("\"\${prefix}MatchInsert\"") &&
                repo.contains("writeSynchronously")
        )
        assertTrue(
            "the match write runs off the publish path",
            repo.contains("matchWriteScope.launch {") &&
                repo.contains("EpgWriteGate.holdWhilePlaying()") &&
                repo.indexOf("matchWriteScope.launch {") < repo.indexOf("return resolved", repo.indexOf("matchWriteScope.launch {"))
        )
        assertTrue(
            "D3: warm begins at app start, head channels pre-resolve, and Home creates the VM before guide intent",
            vm.contains("const val GUIDE_SNAPSHOT_WARM_DELAY_MS = 0L") &&
                vm.contains("scheduleEntryHeadPrewarm()") &&
                vm.contains("prewarmGuideEntryMatches(") &&
                repo.contains("suspend fun prewarmGuideEntryMatches(") &&
                repo.contains("getOrCreateGuideSnapshot(normalizedGuideUrl).guideByDisplayName") &&
                home.contains("hiltViewModel<IptvViewModel>()")
        )
        assertTrue(
            "D4: onFirstRows receives chunk + entry identity and names closedBy",
            trace.contains("chunk: String? = null") &&
                trace.contains("entryRequestId: String? = null") &&
                trace.contains("closedBy=\$closedBy") &&
                vm.contains("chunk = chunkName,") &&
                vm.contains("entryRequestId = if (chunkName == \"tail\") null else entryRequestId")
        )
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
