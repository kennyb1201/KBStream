package com.kennyb1201.kbstream.data.download

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C (Downloads failure truth): real exception reason codes and
 * ENOSPC-only purge, persisted stop reasons with budget auto-resume, last-known
 * progress with indeterminate unknown-length paint, and reachable/double-tap
 * safe failure actions.
 */
class DownloadsBatchCContractTest {

    private val now = 2_000L

    private fun record(
        id: String = "id",
        state: DownloadState = DownloadState.DOWNLOADING,
        totalBytes: Long = 1_000L,
        bytesDownloaded: Long = 600L,
        percent: Float? = 60f,
        reason: String? = null,
        stopReason: Int = DownloadStopReason.NONE
    ) = DownloadRecord(
        id = id,
        key = "profile|tt1|movie|row-$id",
        profileId = "profile",
        mediaKey = "tt1",
        title = "Title $id",
        qualityLabel = "1080p",
        sourceUrl = "https://host.test/$id.mp4",
        state = state,
        percent = percent,
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        reason = reason,
        stopReason = stopReason,
        addedAt = 1L,
        updatedAt = 1L
    )

    // ── C1: real exception drives reconcile; ENOSPC-only purge ────────

    @Test
    fun `real exception classifies network, ENOSPC and generic without guessing from free space`() {
        assertEquals(
            DownloadFailureCode.NETWORK,
            DownloadFailureClassifier.codeFor(IOException("network unreachable"))
        )
        assertEquals(
            DownloadFailureCode.OUT_OF_SPACE,
            DownloadFailureClassifier.codeFor(IOException("ENOSPC (No space left on device)"))
        )
        assertEquals(
            DownloadFailureCode.FAILED,
            DownloadFailureClassifier.codeFor(IllegalStateException("unexpected decoder state"))
        )
    }

    @Test
    fun `network failure on a low-space device keeps network reason and partial progress`() {
        val out = reconcile(
            record(),
            LiveDownload(
                state = LiveDownloadState.FAILED,
                percent = 60f,
                bytesDownloaded = 600L,
                totalBytes = 1_000L,
                failureCode = DownloadFailureClassifier.codeFor(IOException("network down"))
            ),
            indexReady = true,
            lowOnSpace = true,
            now = now
        )
        assertEquals(DownloadState.FAILED, out?.state)
        assertEquals(DownloadFailureCode.NETWORK, out?.reason)
        assertEquals(600L, out?.bytesDownloaded)
        assertEquals(60f, out?.percent)
        assertEquals(0.6f, out?.progressFraction())

        // The reason does not silently rewrite on the next refresh/restart.
        val afterRefresh = reconcile(
            out!!,
            LiveDownload(state = LiveDownloadState.FAILED),
            indexReady = true,
            lowOnSpace = true,
            now = now + 1
        )
        assertEquals(DownloadFailureCode.NETWORK, afterRefresh?.reason)
    }

    @Test
    fun `proven ENOSPC persists the space reason code`() {
        val out = reconcile(
            record(),
            LiveDownload(
                state = LiveDownloadState.FAILED,
                bytesDownloaded = 600L,
                totalBytes = 1_000L,
                failureCode = DownloadFailureClassifier.codeFor(
                    IOException("ENOSPC (No space left on device)")
                )
            ),
            indexReady = false,
            lowOnSpace = true,
            now = now
        )
        // indexReady false leaves the stored record alone; with a ready index
        // the real ENOSPC code paints the row.
        assertEquals(DownloadState.DOWNLOADING, out?.state)
        val withIndex = reconcile(
            record(),
            LiveDownload(
                state = LiveDownloadState.FAILED,
                bytesDownloaded = 600L,
                totalBytes = 1_000L,
                failureCode = DownloadFailureCode.OUT_OF_SPACE
            ),
            indexReady = true,
            lowOnSpace = true,
            now = now
        )
        assertEquals(DownloadFailureCode.OUT_OF_SPACE, withIndex?.reason)
        assertEquals("Failed (Out of space)", withIndex?.stateLabel())
    }

    @Test
    fun `listener carries the real exception code and only proven ENOSPC purges partials`() {
        val manager = flat("com/kennyb1201/kbstream/data/download/DownloadsManager.kt")
        assertTrue(
            "the listener classifies finalException into a persisted code",
            manager.contains("DownloadFailureClassifier.codeFor(it)") &&
                manager.contains("reportedFailureCodes[downloadId] = code") &&
                manager.contains("reason = code")
        )
        assertTrue(
            "the live row carries failureCode and stopReason into reconcile",
            manager.contains("failureCode = if (download.state == Download.STATE_FAILED)") &&
                manager.contains("stopReason = download.stopReason")
        )
        assertTrue(
            "refresh never guesses from current free space",
            !manager.contains("isLowOnSpace") &&
                manager.contains("lowOnSpace = false")
        )
        assertTrue(
            "partial purge is keyed to the proven ENOSPC code, not legacy English",
            manager.contains("it.reason == DownloadFailureCode.OUT_OF_SPACE") &&
                !manager.contains("it.reason == DownloadSpace.OUT_OF_SPACE_REASON")
        )
    }

    // ── C2: stop reason persists; budget auto-resumes; user pause never ─

    @Test
    fun `stop reasons are distinct and STOPPED carries why the row stopped`() {
        assertEquals(DownloadBudget.STOP_REASON, DownloadStopReason.BUDGET)
        assertEquals(DownloadOwnership.STOP_REASON_CELLULAR, DownloadStopReason.NETWORK)
        assertFalse(DownloadStopReason.USER == DownloadStopReason.BUDGET)

        val budget = reconcile(
            record(),
            LiveDownload(
                state = LiveDownloadState.STOPPED,
                bytesDownloaded = 600L,
                totalBytes = 1_000L,
                stopReason = DownloadStopReason.BUDGET
            ),
            indexReady = true,
            lowOnSpace = false,
            now = now
        )
        assertEquals(DownloadState.PAUSED, budget?.state)
        assertEquals(DownloadStopReason.BUDGET, budget?.stopReason)
        assertEquals(DownloadFailureCode.BUDGET, budget?.reason)
        assertEquals(0.6f, budget?.progressFraction())
        assertEquals(
            "Paused · ${DownloadBudget.REASON}",
            budget?.stateLabel()
        )

        val user = reconcile(
            record(),
            LiveDownload(
                state = LiveDownloadState.STOPPED,
                bytesDownloaded = 600L,
                totalBytes = 1_000L,
                stopReason = DownloadStopReason.USER
            ),
            indexReady = true,
            lowOnSpace = false,
            now = now
        )
        assertEquals(DownloadState.PAUSED, user?.state)
        assertEquals(DownloadStopReason.USER, user?.stopReason)
        assertNull(user?.reason)
        assertEquals(0.6f, user?.progressFraction())

        val network = reconcile(
            record(),
            LiveDownload(
                state = LiveDownloadState.STOPPED,
                bytesDownloaded = 600L,
                totalBytes = 1_000L,
                stopReason = DownloadStopReason.NETWORK
            ),
            indexReady = true,
            lowOnSpace = false,
            now = now
        )
        assertEquals(DownloadState.PAUSED, network?.state)
        assertEquals(DownloadStopReason.NETWORK, network?.stopReason)
        assertTrue(network?.waitingForNetwork == true)
        assertNull(network?.reason)
    }

    @Test
    fun `a user-paused row is never overwritten by budget or cellular holds`() {
        val paused = record(
            state = DownloadState.PAUSED,
            stopReason = DownloadStopReason.USER,
            percent = 60f,
            reason = null
        )
        assertEquals(
            DownloadHold.NONE,
            DownloadOwnership.holdFor(
                paused,
                metered = true,
                ownerBudgetExhaustedAt = 1L,
                nowMs = 2L
            )
        )
        assertEquals(paused, DownloadOwnership.paint(paused, DownloadHold.BUDGET))
        assertEquals(paused, DownloadOwnership.paint(paused, DownloadHold.CELLULAR))
    }

    @Test
    fun `budget pause persists stop reason and auto-resumes when the window clears`() {
        val manager = flat("com/kennyb1201/kbstream/data/download/DownloadsManager.kt")
        assertTrue(
            "the timeout handler stamps the budget stop reason on the row",
            manager.contains("stopReason = DownloadStopReason.BUDGET") &&
                manager.contains("reason = DownloadFailureCode.BUDGET")
        )
        assertTrue(
            "the viewer pause stamps the user stop reason and keeps progress",
            manager.contains("stopReason = DownloadStopReason.USER") &&
                !manager.contains("state = DownloadState.PAUSED, percent = null")
        )
        assertTrue(
            "a timer resumes once the quiet window clears",
            manager.contains("scheduleBudgetAutoResume(app, now)") &&
                manager.contains("scheduleBudgetAutoResume(app, exhaustedAt)") &&
                manager.contains("autoResumeBudgetPausedDownloads(app)") &&
                manager.contains("DownloadBudget.mayAutoResume(stamp, now)")
        )
        assertTrue(
            "auto-resume only releases BUDGET rows and clears the spent stamps",
            manager.contains("if (located.record.stopReason != DownloadStopReason.BUDGET) return@forEach") &&
                manager.contains("DownloadsStore.clearBudgetExhaustedForProfile(app, owner)") &&
                manager.contains("if (current.stopReason == DownloadStopReason.BUDGET)")
        )
        val access = flat("com/kennyb1201/kbstream/data/download/DownloadAccess.kt")
        assertTrue(
            "holdFor and paint both respect the user stop reason",
            access.contains("record.stopReason == DownloadStopReason.USER -> DownloadHold.NONE") &&
                access.contains("record.state.isPartial && record.stopReason != DownloadStopReason.USER")
        )
    }

    // ── C3: paused/failed progress paint; indeterminate unknown length ─

    @Test
    fun `paused and failed rows keep 60 percent and unknown length stays indeterminate`() {
        val paused = record(state = DownloadState.PAUSED, percent = 60f)
        val failed = record(state = DownloadState.FAILED, percent = 60f)
        assertEquals(0.6f, paused.progressFraction())
        assertEquals(0.6f, failed.progressFraction())

        val unknown = record(
            state = DownloadState.DOWNLOADING,
            totalBytes = DownloadSpace.UNKNOWN_LENGTH,
            bytesDownloaded = 500L,
            percent = 0f
        )
        assertNull(
            "an unknown-length transfer with bytes arriving is not a flat 0%",
            unknown.progressFraction()
        )
    }

    @Test
    fun `queued rows can pause and the screen draws indeterminate progress for unknown length`() {
        val screen = flat("com/kennyb1201/kbstream/ui/mobile/DownloadsScreenMobile.kt")
        assertTrue(
            "the queued/downloading branch offers Pause for both states",
            screen.contains("DownloadState.DOWNLOADING, DownloadState.QUEUED ->") &&
                !screen.contains("if (record.state == DownloadState.DOWNLOADING) {")
        )
        assertTrue(
            "failed rows draw their last-known progress too",
            screen.contains("record.state == DownloadState.DOWNLOADING ||") &&
                screen.contains("record.bytesDownloaded > 0L")
        )
        assertTrue(
            "unknown length uses an animated indeterminate bar, distinct from 0%",
            screen.contains("IndeterminateDownloadProgressBar()") &&
                screen.contains("rememberInfiniteTransition") &&
                screen.contains("progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate")
        )
    }

    // ── C4: reachable honest failure actions; double-tap safe ─────────

    @Test
    fun `single-flight gate rejects a duplicate until the action ends`() {
        val gate = DownloadActionGate()
        assertTrue(gate.tryBegin("retry:id"))
        assertFalse("a double tap is refused", gate.tryBegin("retry:id"))
        assertTrue("a different row is not blocked", gate.tryBegin("retry:other"))
        gate.end("retry:id")
        assertTrue("a new action after completion is allowed", gate.tryBegin("retry:id"))
    }

    @Test
    fun `failed card opens explicit actions and enqueue retry delete are guarded`() {
        val screen = flat("com/kennyb1201/kbstream/ui/mobile/DownloadsScreenMobile.kt")
        assertTrue(
            "the failed card tap opens actions instead of calling Retry",
            screen.contains("DownloadState.FAILED -> onOpenActions()") &&
                screen.contains("onOpenActions = { failedActions = record }") &&
                !screen.contains("DownloadState.FAILED -> onRetry()")
        )
        assertTrue(
            "the failed action dialog offers Retry and Delete as explicit buttons",
            screen.contains("failedActions?.let { record ->") &&
                screen.contains("R.string.action_retry") &&
                screen.contains("R.string.action_delete") &&
                screen.contains("pendingDelete = record")
        )
        val actions = flat("com/kennyb1201/kbstream/ui/mobile/DownloadActions.kt")
        assertTrue(
            "retry and enqueue are single-flight safe in the UI",
            actions.contains("val key = \"retry:\${record.id}\"") &&
                actions.contains("downloadActionGate.tryBegin(key)") &&
                actions.contains("enqueueGateKey(context, stream, target)")
        )
        val manager = flat("com/kennyb1201/kbstream/data/download/DownloadsManager.kt")
        assertTrue(
            "the manager also gates enqueue, retry and delete",
            manager.contains("val gateKey = \"enqueue:\$identityKey\"") &&
                manager.contains("val gateKey = \"retry:\$id\"") &&
                manager.contains("val gateKey = \"delete:\$id\"") &&
                manager.contains("actionGate.tryBegin(gateKey)")
        )
        assertTrue(
            "a repeated delete on a missing record is a no-op",
            manager.contains("val located = DownloadsStore.locate(app, id) ?: return")
        )
    }

    private fun flat(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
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
}
