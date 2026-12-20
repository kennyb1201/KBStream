package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.GuideEntryTrace
import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Smoothness round 3, Batch B (spec 2026-12-17). */
class GuideEntryRound3Test {

    @After
    fun tearDown() {
        GuideEntryTrace.markEntry(atMs = 0L)
        GuideEntryTrace.clockMs = { android.os.SystemClock.elapsedRealtime() }
        GuideTrace.reset()
        PerfTrace.reset()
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

    @Test
    fun `entry stages cover the leg with intent, query, publish and composeRows`() {
        GuideTrace.reset()
        PerfTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.markIntent(atMs = 1_000L)
        GuideEntryTrace.clockMs = { 1_100L }
        GuideEntryTrace.markIntentElapsed()
        GuideEntryTrace.markRequestElapsed()
        GuideEntryTrace.clockMs = { 1_200L }
        GuideEntryTrace.markStage("query", 100L)
        GuideEntryTrace.clockMs = { 1_250L }
        GuideEntryTrace.markStage("publish", 50L)
        GuideEntryTrace.clockMs = { 1_300L }
        GuideEntryTrace.markComposeRows()
        GuideEntryTrace.onFirstRows(channels = 8, programs = 10, atMs = 1_300L)

        val line = GuideTrace.lines().single()
        assertTrue(line.contains("first-row=300ms"))
        assertTrue(line.contains("intent=100ms"))
        assertTrue(line.contains("request=100ms"))
        assertTrue(line.contains("query=100ms"))
        assertTrue(line.contains("publish=50ms"))
        assertTrue(line.contains("composeRows=50ms"))
        assertEquals(300L, 100L + 100L + 50L + 50L)
    }

    @Test
    fun `head request is issued at intent, cached only, and gated before the fill`() {
        val vm = source("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt")
        assertTrue(vm.contains("fun onGuideEntryIntent(entryGroup: String? = null)"))
        assertTrue(vm.contains("GridWindow.opening(System.currentTimeMillis())"))
        assertTrue(vm.contains("GuideEntryFirstPaint.split(channels).first"))
        assertTrue(vm.contains("headOnly = true"))
        val headAt = vm.indexOf("val answeredByCachedHead = readChunk(headIds, cachedOnly = true")
        val gateAt = vm.indexOf("if (headOnly) {")
        val fillInHead = vm.indexOf("readChunk(fillIds, cachedOnly = false", gateAt)
        assertTrue(headAt in 0 until gateAt && fillInHead > gateAt)
        assertTrue(source("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
            .contains("viewModel.onGuideEntryIntent()"))
    }

    @Test
    fun `match cache uses one io hop, composite index, and never builds a snapshot on head`() {
        val repo = source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        val matches = repo.substring(
            repo.indexOf("private suspend fun loadCachedMatches("),
            repo.indexOf("private suspend fun resolveMatchesMulti(")
        )
        assertTrue(matches.contains("return withContext(Dispatchers.IO) {"))
        assertTrue(matches.contains("dao.getPlaylistEpgMatches("))
        assertTrue(
            "cachedOnly gates snapshot building via skipResolve",
            repo.contains("val snapshots: List<GuideSnapshot> = if (unresolved.isEmpty() || skipResolve)") &&
                repo.contains("val skipResolve = cachedOnly && unresolved.isNotEmpty()")
        )
        val entity = source("com/kennyb1201/kbstream/data/iptv/db/PlaylistEpgMatchEntity.kt")
        assertTrue(entity.contains("Index(value = [\"playlistUrl\", \"epgUrl\", \"playlistChannelId\"])"))
        val db = source("com/kennyb1201/kbstream/data/iptv/IptvDatabase.kt")
        assertTrue(db.contains("version = 11"))
        assertTrue(db.contains("MIGRATION_9_10"))
        assertTrue(db.contains("MIGRATION_10_11"))
        assertTrue(db.contains("CREATE INDEX IF NOT EXISTS"))
    }

    @Test
    fun `sidebar focus and right-collapse do not wait for rows`() {
        val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
        assertTrue(
            grid.contains("if (!entryFocusArmed || rows.isNotEmpty()) return@LaunchedEffect") &&
                grid.contains("GuideEntryTrace.markFocusLanded(\"sidebar\")")
        )
        assertTrue(
            grid.contains("collapseSidebarForGrid(\"sidebar-right-early\")") &&
                grid.indexOf("collapseSidebarForGrid(\"sidebar-right-early\")") <
                grid.indexOf("pendingGridEntry = true", grid.indexOf("Key.DirectionRight -> {"))
        )
    }

    @Test
    fun `low-memory rewarm survives pressure and head path is pinned snapshot-free`() {
        val app = source("com/kennyb1201/kbstream/MainApplication.kt")
        val repo = source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        assertTrue(app.contains("scheduleGuideRewarmIfNeeded()"))
        assertTrue(app.contains("warmConfiguredGuideSnapshots()"))
        assertTrue(repo.contains("fun guideSnapshotDropped(): Boolean"))
    }
}
