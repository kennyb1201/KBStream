package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.GuideEntryTrace
import com.kennyb1201.kbstream.data.iptv.GuideRevision
import com.kennyb1201.kbstream.data.reporting.GuideTrace
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch E (guide instant-load spec 2026-12-19): persisted first-paint grid
 * window.
 *
 * The key is profile + group + hour bucket + lineup/guide revision; a mismatch
 * discards the cache rather than painting wrong or dead rows. The cache is a
 * paint accelerator only: focus, preview and play keep acting on live rows.
 */
class GuideFirstPaintCacheContractTest {

    private val viewModel by lazy { source("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt") }
    private val cache by lazy { source("com/kennyb1201/kbstream/ui/iptv/GuideGridPaintCache.kt") }
    private val trace by lazy { source("com/kennyb1201/kbstream/data/iptv/GuideEntryTrace.kt") }

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source not found: $path")
    }

    private fun key(
        profile: String = "p1",
        group: String = "News",
        hourStart: Long = 1_800_000_000_000L,
        lineup: String = "lineup-a",
        guide: String = "guide-a"
    ) = GuideGridPaintCacheRules.key(
        profileId = profile,
        group = group,
        windowStartUtcMillis = hourStart,
        lineupRevision = lineup,
        guideRevision = guide
    )

    @Test
    fun `the key matches profile, group, hour bucket and lineup or guide revision only`() {
        val start = GridWindow.opening(1_800_000_000_000L).startUtcMillis
        val end = GridWindow.opening(1_800_000_000_000L).endUtcMillis
        val base = key(hourStart = start)
        val programs = mapOf(
            "ch1" to listOf(
                GridProgram(
                    channelKey = "ch1",
                    title = "News",
                    description = "desc",
                    startUtcMillis = start,
                    endUtcMillis = start + 30 * 60_000L,
                    category = "News"
                )
            )
        )
        val snapshot = GuideGridPaintSnapshot(
            key = base,
            windowStartUtcMillis = start,
            windowEndUtcMillis = end,
            nowAnchorUtcMillis = start + 5 * 60_000L,
            programsByChannel = programs
        )
        assertTrue(
            "the exact key + window paints",
            GuideGridPaintCacheRules.usable(snapshot, base, start, end)
        )
        assertFalse(
            "a profile change discards",
            GuideGridPaintCacheRules.usable(snapshot, key(profile = "p2", hourStart = start), start, end)
        )
        assertFalse(
            "a group change discards",
            GuideGridPaintCacheRules.usable(snapshot, key(group = "Sports", hourStart = start), start, end)
        )
        assertFalse(
            "an hour rollover discards the dead window and re-anchors",
            GuideGridPaintCacheRules.usable(
                snapshot,
                key(hourStart = start + GuideGrid.HOUR_MS),
                start + GuideGrid.HOUR_MS,
                end + GuideGrid.HOUR_MS
            )
        )
        assertFalse(
            "a lineup revision change discards",
            GuideGridPaintCacheRules.usable(
                snapshot,
                key(hourStart = start, lineup = "lineup-b"),
                start,
                end
            )
        )
        assertFalse(
            "a guide revision change discards",
            GuideGridPaintCacheRules.usable(
                snapshot,
                key(hourStart = start, guide = "guide-b"),
                start,
                end
            )
        )
        assertEquals(
            "blank groups normalize to All",
            GRID_GROUP_ALL,
            GuideGridPaintCacheRules.key("p1", "  ", start, "l", "g").group
        )
    }

    @Test
    fun `the persisted snapshot round-trips rows and the now-line anchor`() {
        val file = File.createTempFile("guide-grid-paint", ".json")
        try {
            val cacheStore = GuideGridPaintCache(file)
            val start = GridWindow.opening(1_800_000_000_000L).startUtcMillis
            val end = GridWindow.opening(1_800_000_000_000L).endUtcMillis
            val snapshot = GuideGridPaintSnapshot(
                key = key(hourStart = start),
                windowStartUtcMillis = start,
                windowEndUtcMillis = end,
                nowAnchorUtcMillis = start + 12 * 60_000L,
                programsByChannel = mapOf(
                    "ch1" to listOf(
                        GridProgram(
                            channelKey = "ch1",
                            title = "News",
                            description = null,
                            startUtcMillis = start,
                            endUtcMillis = end,
                            category = "News"
                        )
                    )
                )
            )
            cacheStore.save(snapshot)
            val loaded = cacheStore.load()
            assertNotNull("a saved paint window loads", loaded)
            assertEquals(snapshot.key, loaded!!.key)
            assertEquals(snapshot.windowStartUtcMillis, loaded.windowStartUtcMillis)
            assertEquals(snapshot.windowEndUtcMillis, loaded.windowEndUtcMillis)
            assertEquals(snapshot.nowAnchorUtcMillis, loaded.nowAnchorUtcMillis)
            assertEquals(snapshot.programsByChannel, loaded.programsByChannel)
            cacheStore.clear()
            assertNull("clear removes the persisted window", cacheStore.load())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `a persisted record survives a revision-counter reset`() {
        val start = GridWindow.opening(1_800_000_000_000L).startUtcMillis
        val end = GridWindow.opening(1_800_000_000_000L).endUtcMillis
        val stamps = mapOf("https://example.test/a.xml" to "100")
        val durable = GuideGridPaintCacheRules.durableGuideRevision(42L, stamps)
        val cachedKey = key(hourStart = start, guide = durable)
        val file = File.createTempFile("guide-grid-paint-reset", ".json")
        try {
            val cacheStore = GuideGridPaintCache(file)
            cacheStore.save(
                GuideGridPaintSnapshot(
                    key = cachedKey,
                    windowStartUtcMillis = start,
                    windowEndUtcMillis = end,
                    nowAnchorUtcMillis = start + 60_000L,
                    programsByChannel = mapOf(
                        "ch1" to listOf(
                            GridProgram(
                                channelKey = "ch1",
                                title = "News",
                                description = null,
                                startUtcMillis = start,
                                endUtcMillis = end,
                                category = null
                            )
                        )
                    )
                )
            )
            val before = GuideRevision.total()
            GuideRevision.bump("https://example.test/imported.xml")
            assertTrue("the counter moved, as it would in a running process", GuideRevision.total() > before)
            val currentKey = key(
                hourStart = start,
                guide = GuideGridPaintCacheRules.durableGuideRevision(42L, stamps)
            )
            val loaded = cacheStore.load()
            assertTrue(
                "a cold process with the same durable inputs still paints the persisted window",
                GuideGridPaintCacheRules.usable(loaded, currentKey, start, end)
            )
            val paintKey = viewModel.substringAfter("private fun buildGuideGridPaintKey(")
                .substringBefore("private fun persistGridPaintSnapshot()")
            assertFalse(
                "the persisted key never embeds the in-process revision counter",
                paintKey.contains("GuideRevision.total()")
            )
            assertTrue(
                "the persisted key keys on durable guide inputs instead",
                paintKey.contains("durableGuideRevision(") &&
                    paintKey.contains("KEY_EPG_UPDATED_AT") &&
                    paintKey.contains("GuideSourceStamps.read")
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun `entry paints cached first, revalidates behind and discards on mismatch`() {
        val paint = viewModel.substringAfter("private fun paintPersistedGridForEntry(")
            .substringBefore("private fun ensurePersistedGridPaintLoaded()")
        assertTrue(
            "the persisted window is published as grid rows",
            paint.contains("publishGridPrograms(cached)")
        )
        assertTrue(
            "and the entry trace names the cached paint stage",
            paint.contains("GuideEntryTrace.markCachedPaint(")
        )
        assertTrue(
            "a key/window mismatch discards instead of painting",
            paint.contains("if (snapshot != null) discardPersistedGridPaint()")
        )
        val request = viewModel.substringAfter("private fun requestGuideEntryWindowFor(")
            .substringBefore("fun requestGuideGridWindow(")
        assertTrue(
            "cached paint runs before the head read / revalidation request",
            request.indexOf("paintPersistedGridForEntry(") in
                0 until request.indexOf("requestGuideGridWindow(")
        )
        assertTrue(
            "revalidation still requests the live head after cached paint",
            request.contains("requestGuideGridWindow(")
        )
        assertTrue(
            "the key carries profile, group, hour bucket and lineup/guide revisions",
            paint.contains("buildGuideGridPaintKey(") &&
                viewModel.contains("ProfileStorage") &&
                viewModel.contains("lineupRevision = lineupRevision") &&
                viewModel.contains("guideRevision = guideRevision") &&
                viewModel.contains("windowStartUtcMillis = windowStartUtcMillis")
        )
        assertTrue(
            "the trace method keeps the entry open for revalidation stages",
            trace.contains("fun markCachedPaint(") &&
                trace.contains("stages.append(\"paintCache=cached \")") &&
                !trace.substringAfter("fun markCachedPaint(")
                    .substringBefore("fun markFocusLanded(")
                    .contains("reported = true")
        )
    }

    @Test
    fun `cached rows are paint-only and hard resets discard the persisted file`() {
        val paint = viewModel.substringAfter("private fun paintPersistedGridForEntry(")
            .substringBefore("private fun ensurePersistedGridPaintLoaded()")
        assertFalse(
            "no focus landing is driven from cached paint",
            paint.contains("markFocusLanded") || paint.contains("pendingFocus")
        )
        assertFalse(
            "no preview or play action runs from cached paint",
            paint.contains("onPreviewChannel") || paint.contains("onPlay") ||
                paint.contains("activateCell") || paint.contains("activateChannel")
        )
        assertTrue(
            "cached rows are persisted only after a live read publishes",
            viewModel.contains("persistGridPaintSnapshot()") &&
                viewModel.substringAfter("result.onSuccess { loaded ->")
                    .substringBefore("result.onFailure { error ->")
                    .contains("persistGridPaintSnapshot()")
        )
        val clearGrid = viewModel.substringAfter("private fun clearGuideGrid()")
            .substringBefore("private fun kidsFilterChannels(")
        assertTrue(
            "a hard reset drops the persisted cache too",
            clearGrid.contains("gridPaintCache.clear()") &&
                viewModel.contains("discardPersistedGridPaint()")
        )
        assertTrue(
            "the cache file is one versioned JSON snapshot with atomic write",
            cache.contains("guide_grid_paint_cache.json") &&
                cache.contains("temp.renameTo(file)") &&
                cache.contains("GuideGridPaintCacheRules.VERSION")
        )
    }

    @Test
    fun `cached paint still requires live rows and closes interactive early`() {
        GuideTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.attachRequest("entry-e")
        GuideEntryTrace.markCachedPaint(
            channels = 8,
            programs = 30,
            entryRequestId = "entry-e",
            atMs = 1_150L
        )
        GuideEntryTrace.markFocusLanded("channel", atMs = 1_300L)
        assertTrue(
            "cached paint + focus writes the interactive line before live queries finish",
            GuideTrace.lines().any {
                it.startsWith("guide.entry interactive=") && it.contains("focus=channel")
            }
        )
        GuideEntryTrace.markHeadAnswered(8, 8)
        GuideEntryTrace.onFirstRows(
            channels = 8,
            programs = 30,
            atMs = 1_700L,
            chunk = "head",
            entryRequestId = "entry-e"
        )
        val entryLine = GuideTrace.lines().single { it.startsWith("guide.entry first-row=") }
        assertTrue("the cached paint stage is on the entry line", entryLine.contains("paintCache=cached"))
        assertTrue("revalidation still reports headAnswered", entryLine.contains("headAnswered=8/8"))
        GuideEntryTrace.markEntry(atMs = 0L)
    }
}
