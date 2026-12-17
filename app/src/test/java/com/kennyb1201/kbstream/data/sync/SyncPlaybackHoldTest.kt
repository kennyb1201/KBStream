package com.kennyb1201.kbstream.data.sync

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F10: sync hold policy and realtime queue are pure and pinned. */
class SyncPlaybackHoldTest {

    private fun record(marker: String): kotlinx.serialization.json.JsonObject =
        Json.parseToJsonElement("{\"marker\":\"$marker\"}").jsonObject

    @Test
    fun `flush is held only while playing and lifts for urgency and the cap`() {
        assertEquals(
            SyncPlaybackHold.FlushDecision.ALLOW,
            SyncPlaybackHold.flushDecision(playbackActive = false, heldForMs = 0L, urgent = false)
        )
        assertEquals(
            SyncPlaybackHold.FlushDecision.HOLD,
            SyncPlaybackHold.flushDecision(
                playbackActive = true,
                heldForMs = 1_000L,
                urgent = false
            )
        )
        assertEquals(
            "completion flushes promptly during playback",
            SyncPlaybackHold.FlushDecision.ALLOW,
            SyncPlaybackHold.flushDecision(
                playbackActive = true,
                heldForMs = 1_000L,
                urgent = true
            )
        )
        assertEquals(
            "the cap ends the hold",
            SyncPlaybackHold.FlushDecision.ALLOW,
            SyncPlaybackHold.flushDecision(
                playbackActive = true,
                heldForMs = SyncPlaybackHold.FLUSH_HOLD_CAP_MS,
                urgent = false
            )
        )
        assertEquals(2_000L, SyncPlaybackHold.foregroundPullDelayMs())
        assertTrue(SyncPlaybackHold.shouldHoldRemoteApply(true))
        assertFalse(SyncPlaybackHold.shouldHoldRemoteApply(false))
    }

    @Test
    fun `remote queue coalesces by table and key newest wins`() {
        val queue = RemoteChangeQueue(limit = 4)
        assertTrue(queue.offer(RemoteChangeQueue.Entry("h", "k1", record("old"))))
        assertTrue(queue.offer(RemoteChangeQueue.Entry("h", "k2", record("other"))))
        assertTrue(queue.offer(RemoteChangeQueue.Entry("h", "k1", record("new"))))
        assertEquals(2, queue.size)
        val drained = queue.drain()
        assertEquals(2, drained.size)
        assertEquals("other", drained[0].record["marker"].toString().trim('"'))
        assertEquals("new", drained[1].record["marker"].toString().trim('"'))
        assertEquals(0, queue.size)
    }

    @Test
    fun `remote queue overflow clears and asks for a pull on exit`() {
        val queue = RemoteChangeQueue(limit = 2)
        assertTrue(queue.offer(RemoteChangeQueue.Entry("h", "k1", record("a"))))
        assertTrue(queue.offer(RemoteChangeQueue.Entry("h", "k2", record("b"))))
        assertFalse(
            "a third distinct key overflows, drops the window and leaves an empty queue",
            queue.offer(RemoteChangeQueue.Entry("w", "k3", record("c")))
        )
        assertEquals(0, queue.size)
    }

    @Test
    fun `sign-out drops queued rows`() {
        val queue = RemoteChangeQueue(limit = 4)
        queue.offer(RemoteChangeQueue.Entry("h", "k1", record("a")))
        queue.clear()
        assertEquals(0, queue.size)
        assertTrue(queue.drain().isEmpty())
    }

    @Test
    fun `wiring holds flush and realtime applies and lands them on exit`() {
        val src = source("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        assertTrue(src.contains("observePlaybackForSync()"))
        assertTrue(src.contains("SyncPlaybackHold.flushDecision("))
        assertTrue(src.contains("SyncPlaybackHold.shouldHoldRemoteApply(PlaybackPresence.isActive)"))
        assertTrue(src.contains("SyncPlaybackHold.foregroundPullDelayMs()"))
        assertTrue(src.contains("pendingPullOnExit.set(true)"))
        assertTrue(src.contains("applyQueuedRemoteChanges(ctx)"))
        assertTrue("completion is urgent", src.contains("if (entity.isCompleted || entity.completedAt != null) urgentFlushRequested = true"))
        assertTrue("sign-out clears the queue", src.contains("remoteChangeQueue.clear()\n        pendingPullOnExit.set(false)"))
        assertTrue(
            "foreground pull waits past first frame",
            src.indexOf("delay(SyncPlaybackHold.foregroundPullDelayMs())") <
                src.indexOf("if (missedWindow) pullAllNow(context) else pullPrefs(context)")
        )
        val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("SupabaseSync.playbackHoldDiagnosticsLine()"))
    }

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }
}
