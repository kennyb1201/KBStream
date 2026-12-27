package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.EpgCatchUpRules
import com.kennyb1201.kbstream.data.iptv.EpgWindow
import com.kennyb1201.kbstream.data.iptv.GuideRefreshPolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch D (guide instant-load spec 2026-12-19): paint the stored guide first,
 * refresh behind it.
 *
 * Pins the entry-import first-paint deferral, the in-place grid promotion
 * refresh (no clearing of painted rows, focus or axis), the shared-repository
 * promotion callback that covers background-worker imports, and the cheap
 * timestamp-only foreground staleness kick that enqueues the same constrained
 * background worker.
 */
class GuidePaintCachedRefreshContractTest {

    private val repository by lazy { source("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt") }
    private val viewModel by lazy { source("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt") }
    private val catchUp by lazy { source("com/kennyb1201/kbstream/data/iptv/EpgRefreshCatchUp.kt") }
    private val scheduler by lazy { source("com/kennyb1201/kbstream/data/iptv/EpgRefreshScheduler.kt") }
    private val app by lazy { source("com/kennyb1201/kbstream/MainApplication.kt") }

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

    @Test
    fun `the timestamp-only foreground check uses the same staleness policy`() {
        val now = 1_800_000_000_000L
        val hour = 60L * 60L * 1000L
        // FUTURE_MS stores two refresh intervals beyond the read window, so the
        // estimate turns DUE one refresh interval after the import.
        assertEquals(
            EpgWindow.REFRESH_INTERVAL_MS,
            EpgWindow.FUTURE_MS - GuideRefreshPolicy.LEAD_MS
        )
        assertEquals(
            "a guide imported inside the current cadence is fresh",
            GuideRefreshPolicy.Urgency.NONE,
            GuideRefreshPolicy.timestampOnlyUrgency(
                lastImportMs = now - 1 * hour,
                lastAttemptMs = 0L,
                nowMs = now
            )
        )
        assertEquals(
            "one refresh interval after the import is due",
            GuideRefreshPolicy.Urgency.DUE,
            GuideRefreshPolicy.timestampOnlyUrgency(
                lastImportMs = now - EpgWindow.REFRESH_INTERVAL_MS - 1L,
                lastAttemptMs = 0L,
                nowMs = now
            )
        )
        assertEquals(
            "a guide older than the stored window is urgent",
            GuideRefreshPolicy.Urgency.URGENT,
            GuideRefreshPolicy.timestampOnlyUrgency(
                lastImportMs = now - EpgWindow.FUTURE_MS + 1L,
                lastAttemptMs = 0L,
                nowMs = now
            )
        )
        assertEquals(
            "never imported is urgent, with no database read",
            GuideRefreshPolicy.Urgency.URGENT,
            GuideRefreshPolicy.timestampOnlyUrgency(
                lastImportMs = 0L,
                lastAttemptMs = 0L,
                nowMs = now
            )
        )
        assertFalse(
            "the cooldown still spaces a failed/attempted pass",
            EpgCatchUpRules.shouldRun(
                GuideRefreshPolicy.Urgency.URGENT,
                now,
                lastAttemptMs = now - EpgCatchUpRules.COOLDOWN_MS + 1L
            )
        )
    }

    @Test
    fun `an entry-triggered import waits for guide first paint`() {
        val entry = viewModel.substringAfter("private suspend fun refreshIfNeeded(")
            .substringBefore("private fun guideStalledRecently()")
        assertTrue(
            "the entry refresh defers its import behind first paint",
            entry.contains("awaitGuideFirstPaintBeforeImport()")
        )
        val helper = viewModel.substringAfter("private suspend fun awaitGuideFirstPaintBeforeImport()")
            .substringBefore("private fun gridWindowKey(")
        assertTrue(
            "the wait is keyed on the guide entry being in flight",
            helper.contains("GuideEntryTrace.isEntryInFlight()")
        )
        assertTrue(
            "and bounded so a blank guide or a viewer who never opens Guide still refreshes",
            helper.contains("GUIDE_IMPORT_FIRST_PAINT_GRACE_MS") &&
                helper.contains("GUIDE_IMPORT_FIRST_PAINT_MAX_WAIT_MS") &&
                helper.contains("GUIDE_IMPORT_FIRST_PAINT_POLL_MS") &&
                helper.contains("GUIDE_IMPORT_FIRST_PAINT_SETTLE_MS")
        )
    }

    @Test
    fun `a promotion updates the open grid in place without clearing rows`() {
        assertTrue(
            "the repository notifies live screens when a fresh guide promotes",
            repository.contains("fun addGuidePromotionListener(") &&
                repository.contains("notifyGuidePromoted()")
        )
        val invalidate = repository.substringAfter("invalidateGuideSnapshot(normalizedUrl)")
            .substringBefore("scheduleCachedPrimaryMatchWarmup()")
        assertTrue(
            "the notification lands after the import's invalidation",
            invalidate.contains("notifyGuidePromoted()")
        )
        assertTrue(
            "the ViewModel subscribes and unsubscribes with its lifetime",
            viewModel.contains("repository.addGuidePromotionListener(guidePromotionListener)") &&
                viewModel.contains("repository.removeGuidePromotionListener(guidePromotionListener)")
        )
        val clear = viewModel.substringAfter("private fun clearGuideMemory(")
            .substringBefore("private fun removeMissingHiddenChannelIds(")
        assertTrue(
            "promotion keeps the grid's painted rows and only drops read keys",
            clear.contains("if (keepGrid) gridWindowReads.clear() else clearGuideGrid()")
        )
        val promotion = viewModel.substringAfter("private fun refreshGuideGridAfterPromotion()")
            .substringBefore("private suspend fun awaitGuideFirstPaintBeforeImport()")
        assertTrue(
            "the in-place re-read requests the remembered grid window",
            promotion.contains("lastGuideGridRequest") &&
                promotion.contains("requestGuideGridWindow(")
        )
        assertFalse(
            "the promotion path must not blank the grid map",
            promotion.contains("publishGridPrograms(emptyMap())") ||
                promotion.contains("clearGuideGrid()")
        )
        val pass = viewModel.substringAfter("private suspend fun importGuideInternal(")
            .substringBefore("private suspend fun guideDataEndsAt()")
        assertTrue(
            "the in-app import keeps grid rows and re-reads them in place",
            pass.contains("keepGrid = true") &&
                pass.contains("refreshGuideGridAfterPromotion()")
        )
        assertTrue(
            "a grid read that crossed a promotion is not remembered as current",
            viewModel.contains("val revisionAtReadStart =") &&
                viewModel.contains("val revisionChangedDuringRead =") &&
                viewModel.contains("if (staleRevisionRead) refreshGuideGridAfterPromotion()")
        )
    }

    @Test
    fun `the app-open check kicks the same constrained background refresh`() {
        assertTrue(
            "the foreground callback runs the cheap guide staleness check",
            app.contains("EpgRefreshCatchUp") &&
                app.contains("onAppForeground(this@MainApplication)")
        )
        assertTrue(
            "the check reads timestamps only and reuses the shared policy + catch-up rules",
            catchUp.contains("internal suspend fun foregroundCheckIfStale(") &&
                catchUp.contains("GuideRefreshPolicy.timestampOnlyUrgency(") &&
                catchUp.contains("EpgCatchUpRules.shouldRun(") &&
                catchUp.contains("EpgRefreshScheduler.enqueueCatchUp(context)")
        )
        val foreground = catchUp.substringAfter("internal suspend fun foregroundCheckIfStale(")
            .substringBefore("A title just ended.")
        assertFalse(
            "timestamps only - no newest-program-end database query",
            foreground.contains("newestGuideProgramEndMs")
        )
        assertTrue(
            "metered constraints stay on the worker's guideConstraints",
            scheduler.contains("AppPreferences\n                    .guideMeteredUpdatesAllowed(context)") &&
                scheduler.contains("NetworkType.UNMETERED")
        )
    }
}
