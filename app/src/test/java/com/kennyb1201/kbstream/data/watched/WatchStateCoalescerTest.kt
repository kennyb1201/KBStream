package com.kennyb1201.kbstream.data.watched

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F14b: watch-state bursts coalesce to one copy/publish, last-write-wins. */
class WatchStateCoalescerTest {

    private fun update(key: String, watched: Boolean, partial: Boolean) =
        WatchStateUpdate(key = key, isWatched = watched, isPartiallyWatched = partial)

    @Test
    fun `a burst drains once per window and keeps the last write per key`() {
        var now = 1_000L
        val window = WatchStateCoalescerWindow(windowMs = 50L, clockMs = { now })
        window.offer(update("a", true, false))
        window.offer(update("b", true, false))
        window.offer(update("a", false, true))
        assertEquals(50L, window.delayUntilReadyMs())

        assertTrue("not before the window closes", window.drainIfReady().isEmpty())
        now = 1_049L
        assertTrue(window.drainIfReady().isEmpty())
        now = 1_050L
        val batch = window.drainIfReady()
        assertEquals(2, batch.size)
        assertEquals("a", batch[0].key)
        assertEquals("last write wins", false, batch[0].isWatched)
        assertEquals(true, batch[0].isPartiallyWatched)
        assertEquals("b", batch[1].key)
        assertTrue("drained once", window.drainIfReady().isEmpty())
        assertEquals("no open window", 0L, window.delayUntilReadyMs())
    }

    @Test
    fun `one batch applies in one pass and an unchanged batch skips publishing`() {
        val noOp = applyWatchStateBatch(
            watched = setOf("a"),
            partial = emptySet(),
            updates = listOf(update("a", true, false))
        )
        assertNull("publishing an identical state is skipped", noOp)

        val applied = applyWatchStateBatch(
            watched = setOf("a"),
            partial = emptySet(),
            updates = listOf(
                update("a", false, false),
                update("b", true, false),
                update("c", false, true)
            )
        )
        assertEquals(setOf("b"), applied?.first)
        assertEquals(setOf("c"), applied?.second)
    }

    @Test
    fun `a profile switch clears the pending old-profile batch`() {
        var now = 1_000L
        val window = WatchStateCoalescerWindow(windowMs = 50L, clockMs = { now })
        window.offer(update("old", true, false))
        window.clear()
        now = 2_000L
        assertTrue(window.drainIfReady().isEmpty())
    }

    @Test
    fun `home and search both use the shared coalescer with profile-switch clearing`() {
        val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val search = source("com/kennyb1201/kbstream/ui/search/SearchViewModel.kt")
        listOf(home, search).forEach { viewModel ->
            assertTrue(viewModel.contains("launchWatchStateUpdates("))
            assertTrue(viewModel.contains("applyWatchStateBatch("))
            assertTrue(viewModel.contains("ProfileManager.activeProfile"))
            assertFalse(
                "no view model keeps its own per-event copy/publish collector",
                viewModel.contains("WatchStateBus.updates.collect { update ->") ||
                    viewModel.contains("WatchStateBus.updates\n            .onEach")
            )
            assertFalse(viewModel.contains("val current = _watchedKeys.value.toMutableSet()"))
        }
        val coalescer =
            source("com/kennyb1201/kbstream/data/watched/WatchStateCoalescer.kt")
        assertTrue(coalescer.contains("const val DEFAULT_WINDOW_MS = 50L"))
        assertTrue(coalescer.contains("profileChanges?.let"))
        assertTrue(coalescer.contains("coalescer.clear()"))
        assertTrue(coalescer.contains("if (nextWatched == watched && nextPartial == partial) return null"))
    }

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("source root missing for $path")
    }
}
