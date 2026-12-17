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
        maxAt: Long? = null
    ) = cwMergeFingerprint(profileId, trigger, rows, CompletedStamp(count, maxAt))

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
        assertTrue(pass.contains("walkQuiet.awaitQuiet()"))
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
