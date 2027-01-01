package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.history.CompletedStamp
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F4: the Continue Watching merge gate's fingerprint and hold-bypass rules. */
class CwMergeGateTest {

    private fun row(
        id: String = "ep1",
        positionMs: Long = 1_000L,
        completed: Boolean = false,
        completedAt: Long? = null
    ) = WatchHistoryEntity(
        id = id,
        parentId = "show1",
        type = "series",
        name = "Show",
        poster = null,
        streamUrl = null,
        positionMs = positionMs,
        durationMs = 60_000L,
        updatedAt = 10L,
        isCompleted = completed,
        completedAt = completedAt
    )

    private fun fp(
        profileId: String? = "p1",
        trigger: Long = 0L,
        rows: List<WatchHistoryEntity> = listOf(row()),
        count: Int = 0,
        maxAt: Long? = null,
        playerExit: Boolean = false
    ) = cwMergeFingerprint(profileId, trigger, rows, CompletedStamp(count, maxAt))
        .copy(playerExit = playerExit)

    @Test
    fun `identical inputs produce the same fingerprint and skip the merge`() {
        val a = fp()
        val b = fp()
        assertEquals(a, b)
        assertFalse(cwHoldBypass(a, b))
    }

    @Test
    fun `a progress write is excluded from the fingerprint and does not bypass the hold`() {
        val a = fp(rows = listOf(row(positionMs = 1_000L)))
        val b = fp(rows = listOf(row(positionMs = 2_000L)))
        assertEquals("F7.2: position-only writes must not trigger a merge", a, b)
        assertFalse(cwHoldBypass(a, b))
    }

    @Test
    fun `a completed-set stamp change bypasses the hold even with identical parents`() {
        val a = fp(count = 1, maxAt = 100L)
        val b = fp(count = 2, maxAt = 200L)
        assertNotEquals(a, b)
        assertTrue("Myths suppression reads completed rows outside the parents flow", cwHoldBypass(a, b))
    }

    @Test
    fun `a refresh trigger or profile change bypasses the hold`() {
        val a = fp()
        assertTrue(cwHoldBypass(a, fp(trigger = 1L)))
        assertTrue(cwHoldBypass(a, fp(profileId = "p2")))
    }

    @Test
    fun `an exit-triggered fingerprint bypasses the hold while progress-only stays held`() {
        val a = fp()
        assertTrue(
            "the player is gone; holding for it is waiting on nobody",
            cwHoldBypass(a, fp(playerExit = true))
        )
        val progressA = fp(rows = listOf(row(positionMs = 1_000L)))
        val progressB = fp(rows = listOf(row(positionMs = 2_000L)))
        assertFalse("mid-playback progress writes must not bypass", cwHoldBypass(progressA, progressB))
    }

    @Test
    fun `exit delta picks new and changed local cards with current progress`() {
        val entry = WatchHistoryEntity(
            id = "ep1",
            parentId = "tt1",
            type = "series",
            name = "Show",
            poster = "https://img.example.test/p.jpg",
            streamUrl = "https://cdn.example.test/a.mkv",
            season = 1,
            episode = 1,
            positionMs = 10_000L,
            durationMs = 100_000L,
            updatedAt = 1L,
            isCompleted = false
        )
        val card = instantContinueWatchingItem(entry) ?: throw AssertionError("card")
        val updated = instantContinueWatchingItem(
            entry.copy(positionMs = 50_000L, updatedAt = 3L)
        ) ?: throw AssertionError("updated card")
        val newShow = instantContinueWatchingItem(
            entry.copy(
                id = "ep2",
                parentId = "tt2",
                name = "Other Show",
                positionMs = 30_000L,
                updatedAt = 4L
            )
        ) ?: throw AssertionError("new show card")

        assertTrue(
            "unchanged rows do not repaint the populated rail",
            localHistoryDelta(listOf(card), listOf(card)).isEmpty()
        )
        val delta = localHistoryDelta(listOf(card), listOf(updated, newShow))
        assertEquals(setOf("ep1", "ep2"), delta.map { it.historyRowId }.toSet())
        val changed = delta.first { it.historyRowId == "ep1" }
        assertEquals(updated.progressPercent, changed.progressPercent)
        assertEquals(50_000L, changed.startPositionMs)
    }

    @Test
    fun `seed delta publishes exit card and collector runs the final pass serially`() {
        val root = findSourceRoot()
        fun source(path: String) = File(root, path).readText()
        val vm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val seed = vm.substringAfter("private suspend fun seedUpNextFromHistory(")
            .substringBefore("// ── The CW load's trace")
        assertTrue(seed.contains("localHistoryDelta(_upNext.value, items)"))
        assertTrue(seed.contains("noteCwPublished(merged, source = \"exit-delta\")"))
        assertTrue(
            "delta must not fire for a pass while playback is active",
            seed.contains("cwExitDeltaAllowed && !PlaybackPresence.isActive")
        )
        val pass = vm.substringAfter("private fun observeUpNext()")
            .substringBefore("private suspend fun dropSupersededResumeRows(")
        assertTrue(".conflate()", pass.contains(".conflate()"))
        assertFalse("exit-triggered pass must not be cancellable mid-flight", pass.contains(".collectLatest {"))
        assertTrue(pass.contains("cwExitDeltaAllowed = fingerprint.playerExit"))
        assertTrue(vm.contains("consumePlayerExitWrite()"))
        val bus = source("com/kennyb1201/kbstream/data/watched/ContinueWatchingRefreshBus.kt")
        assertTrue(bus.contains("fun notePlayerExitWrite("))
        assertTrue(bus.contains("fun consumePlayerExitWrite("))
    }

    @Test
    fun `a removed resume row bypasses the hold`() {
        val a = fp(rows = listOf(row(id = "ep1"), row(id = "ep2")))
        val b = fp(rows = listOf(row(id = "ep1")))
        assertTrue("removal is the Kin shape and must publish immediately", cwHoldBypass(a, b))
    }

    @Test
    fun `a completion that replaces a resume row bypasses the hold`() {
        val a = fp(rows = listOf(row(id = "ep1", positionMs = 59_000L)))
        val b = fp(
            rows = listOf(row(id = "ep2", positionMs = 1_000L)),
            count = 1,
            maxAt = 500L
        )
        assertTrue("next-episode card must land immediately", cwHoldBypass(a, b))
    }

    @Test
    fun `the wiring uses distinctUntilChanged, the completed stamp, the hold and the counters`() {
        val root = findSourceRoot()
        fun source(path: String) = File(root, path).readText()
        val vm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val dao = source("com/kennyb1201/kbstream/data/history/WatchHistoryDao.kt")
        val diag = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        val pass = vm.substringAfter("private fun observeUpNext()")
            .substringBefore("private suspend fun dropSupersededResumeRows(")

        assertTrue(pass.contains("distinctUntilChanged()"))
        assertTrue(pass.contains("completedStampFlow()"))
        assertTrue(pass.contains("cwHoldBypass(lastAppliedFingerprint, fingerprint)"))
        assertTrue(pass.contains("awaitPlaybackIdle(CW_PLAYER_HOLD_MAX_MS)"))
        assertFalse("A2: CW pass must not wait on the walk gate", pass.contains("walkQuiet.awaitQuiet()"))
        assertTrue(pass.contains("CwLoadTrace.noteHeld("))
        assertTrue(pass.contains("CwLoadTrace.noteSeen()"))
        assertTrue(pass.contains("CwLoadTrace.noteChanged()"))
        assertTrue(dao.contains("fun observeCompletedStamp(): Flow<CompletedStamp>"))
        assertTrue(diag.contains("CwLoadTrace.countersLine()"))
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
