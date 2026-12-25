package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.reporting.PollerRegistry
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * How long a guide source may make NO progress at all before it is treated as
 * wedged.
 *
 * Three minutes, deliberately well under both bounds that would otherwise have
 * to catch it: the background refresh's per-source budget
 * ([com.kennyb1201.kbstream.work.WorkPolicies.GUIDE_SOURCE_BUDGET_MS], 8 min)
 * and the HTTP client's whole-call timeout
 * ([IptvHttpClient.CALL_TIMEOUT_MS], 20 min). A merely-slow guide is never
 * killed by this: any byte read or any program parsed resets the clock, so a
 * several-hundred-megabyte guide arriving at a crawl keeps its connection.
 *
 * What it does catch is the field failure behind this watchdog: the setup screen
 * sat on "IMPORTING..." with "0.0 MB · 0 programs" for twenty minutes, because
 * the provider had stopped sending while the connection stayed open.
 */
const val EPG_STALL_TIMEOUT_MS = 3L * 60L * 1000L

/**
 * How long the guide's automatic entry import stays quiet after the watchdog
 * failed a source loudly.
 *
 * The wedged run never writes the freshness marker (`KEY_EPG_UPDATED_AT`), so
 * without this every later entry to the guide saw a stale guide and started
 * ANOTHER import, which wedged again — the "it reimports a lot" loop reported
 * alongside the stall itself. Half an hour bounds the attempts while still
 * giving a provider that has recovered a fresh try without the viewer pressing
 * anything.
 */
const val EPG_ENTRY_RETRY_COOLDOWN_MS = 30L * 60L * 1000L

/**
 * A guide download that stopped sending data and did not recover on a fresh
 * connection.
 *
 * Thrown instead of leaving the import sitting silently at zero: it reaches the
 * screen's `_guideError` banner, which is the only thing the viewer can act on.
 */
class EpgStalledException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * True while the automatic entry import must NOT re-attempt a source the
 * watchdog just failed.
 *
 * `lastStallAtMs` of 0 means no stall was ever recorded. A timestamp in the
 * future is a clock that has been put back (a box syncing its clock), and it is
 * treated as "just now" rather than disabling the cooldown for however long the
 * clock is behind.
 */
fun epgEntryImportCoolingDown(
    lastStallAtMs: Long,
    nowMs: Long
): Boolean {
    if (lastStallAtMs <= 0L) return false
    return nowMs - lastStallAtMs < EPG_ENTRY_RETRY_COOLDOWN_MS
}

/**
 * Watches one guide source being imported, and aborts it when it stops moving.
 *
 * A wedged guide source is indistinguishable from a slow one from the outside —
 * [GuideImportProgress] exists precisely because of that — so the decision is
 * made on the numbers the importer already publishes: if neither `bytesRead` nor
 * `rowsParsed` has advanced for [EPG_STALL_TIMEOUT_MS], the fetch is abandoned
 * and re-opened ONCE on a fresh connection. A second stall is a real failure and
 * is thrown as [EpgStalledException] rather than swallowed: the alternative is
 * the field report's twenty minutes at "0 programs".
 *
 * The watchdog only applies to the READING phase. The save that promotes what
 * was parsed into the live guide is one transaction which reports nothing from
 * inside by design (a minute or more on a large guide), so the clock is
 * suspended for it rather than being given a second budget.
 */
class EpgImportWatchdog(
    private val progress: StateFlow<GuideImportState?> = GuideImportProgress.state,
    private val stallTimeoutMs: Long = EPG_STALL_TIMEOUT_MS,
    private val pollMs: Long = STALL_POLL_MS
) {

    /**
     * Runs [importSource] under the watchdog. It receives the attempt number,
     * 0 for the first run and 1 for the retry after a stall, because the retry
     * has to open a connection of its own: joining the attempt that was just
     * aborted would wait for the corpse.
     */
    suspend fun <T> runWithStallRetry(
        /**
         * The EPG source URL this run imports, or null when unknown.
         *
         * Used ONLY to tell "this source is queued behind another import"
         * (publish nothing, so pause the clock) from "this source is the one
         * reading" (the clock runs). A global "something is queued" flag would
         * pause the reader's watchdog too, hiding a real wedge.
         */
        waitingFor: String? = null,
        importSource: suspend (attempt: Int) -> T
    ): T {
        var lastStall: EpgStallAbort? = null
        for (attempt in 0 until ATTEMPTS) {
            try {
                return supervise(waitingFor) { importSource(attempt) }
            } catch (stall: EpgStallAbort) {
                lastStall = stall
            }
        }
        throw EpgStalledException(
            String.format(
                Locale.US,
                "EPG download stalled: no data for %d minutes",
                stallTimeoutMs / 60_000L
            ),
            lastStall
        )
    }

    /**
     * One attempt, with the importer's own counters as the heartbeat.
     *
     * The abort is a cancellation of the work's own job, and it is deliberately
     * not allowed to surface as the caller's cancellation: a `CancellationException`
     * that reaches the import pass is read as "the screen went away", and the
     * viewer would get the silence this whole fix is about. The caller's own
     * cancellation is still rethrown as itself, via `ensureActive()`.
     */
    private suspend fun <T> supervise(
        waitingFor: String?,
        workBlock: suspend () -> T
    ): T = coroutineScope {
        val aborted = AtomicBoolean(false)
        val work = async { workBlock() }

        // The watchdog exists only for the length of an import (spec 2026-12-08):
        // an idle guide must not wake a five-second loop, and a paste has to say
        // whether this one is running. The completion handler below stops it on
        // every way out - a stall abort, a finished import, the caller leaving.
        PollerRegistry.start(POLLER)
        val watcher = launch {
            var lastBytes: Long? = null
            var lastRows: Int? = null
            var lastSource: Int? = null
            var lastAdvanceAtMs = 0L
            var elapsedMs = 0L
            while (isActive) {
                delay(pollMs)
                PollerRegistry.fire(POLLER)
                elapsedMs += pollMs
                // A queued import (blocked on the process-wide import mutex)
                // reads the OTHER import's counters, which are legitimately
                // static while it waits. Don't start this attempt's stall clock
                // until it has read something of its own.
                if (lastBytes == null &&
                    waitingFor != null &&
                    waitingFor.trim() in GuideImportProgress.waiting.value
                ) {
                    lastAdvanceAtMs = elapsedMs
                    continue
                }
                // B2: the importer's own raw heartbeat moves on every read /
                // every parsed row and exists even for a worker import that
                // opens no ViewModel pass. Fall back to the shared progress
                // state only when no live importer exists (unit fixtures).
                val live = waitingFor?.let { XmltvImporter.liveCut(it) }
                if (live != null) {
                    if (live.phase == GuideImportPhase.SAVING) {
                        lastAdvanceAtMs = elapsedMs
                        continue
                    }
                    val advanced = live.bytesRead != lastBytes || live.rowsParsed != lastRows
                    lastBytes = live.bytesRead
                    lastRows = live.rowsParsed
                    if (advanced) {
                        lastAdvanceAtMs = elapsedMs
                        continue
                    }
                    if (elapsedMs - lastAdvanceAtMs >= stallTimeoutMs) {
                        aborted.set(true)
                        work.cancel()
                        return@launch
                    }
                    continue
                }
                val state = progress.value
                if (state == null || state.phase == GuideImportPhase.SAVING) {
                    // No pass open (a joined worker import publishes nothing),
                    // or the one-transaction save: neither counter is expected
                    // to move, so this is not a stall.
                    lastAdvanceAtMs = elapsedMs
                    continue
                }
                val advanced = state.bytesRead != lastBytes ||
                    state.rowsParsed != lastRows ||
                    state.sourceIndex != lastSource
                lastBytes = state.bytesRead
                lastRows = state.rowsParsed
                lastSource = state.sourceIndex
                if (advanced) {
                    lastAdvanceAtMs = elapsedMs
                    continue
                }
                if (elapsedMs - lastAdvanceAtMs >= stallTimeoutMs) {
                    aborted.set(true)
                    work.cancel()
                    return@launch
                }
            }
        }
        watcher.invokeOnCompletion { PollerRegistry.stop(POLLER) }

        try {
            work.await()
        } catch (error: Throwable) {
            // The caller's cancellation always wins: it is not a stall, and it
            // must reach the import pass as the cancellation it is.
            currentCoroutineContext().ensureActive()
            if (!aborted.get()) throw error
            throw EpgStallAbort()
        } finally {
            watcher.cancel()
        }
    }

    /** The watchdog's own signal: an attempt it gave up on. */
    private class EpgStallAbort : Exception("guide import stalled")

    private companion object {
        /** This watchdog's name in the diagnostics paste (see [PollerRegistry]). */
        const val POLLER = "epg-watchdog"

        /** First run plus one retry on a fresh connection. */
        const val ATTEMPTS = 2

        /**
         * How often the counters are read. A fifth of the timeout, so the
         * abort lands within a poll interval of the deadline and a pass that
         * advances counters costs five prefs reads a second at worst.
         */
        const val STALL_POLL_MS = 5_000L
    }
}
