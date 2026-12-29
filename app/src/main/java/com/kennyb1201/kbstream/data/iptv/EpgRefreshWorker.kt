package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.work.WorkPolicies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

class EpgRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    /**
     * What this pass was doing when WorkManager stopped it (spec 2026-11-14,
     * F1c). A stopped job used to leave nothing behind - it died between the
     * attempt stamp and every outcome branch - so a field paste could show 22
     * hours without an import and every flag reading clean.
     */
    @Volatile
    private var stoppedDecision: EpgRefreshDiagnostics.Decision? = null

    @Volatile
    private var stoppedSources: List<EpgRefreshDiagnostics.SourceResult> = emptyList()

    @Volatile
    private var stoppedImported: Int = 0

    /**
     * The 1-based source this pass was importing when it was stopped, or 0.
     *
     * [stoppedSources] only holds the sources that FINISHED, so a stop used to
     * name where it had got to without naming the source that was cut - the one
     * fact a `stopped` token is missing. Filled in before each import and
     * cleared after it, and turned into a `STOPPED` result by [recordStoppedPass]
     * with the same cut detail a `TIMEOUT` carries.
     */
    @Volatile
    private var inFlightIndex: Int = 0

    /**
     * The source [inFlightIndex] is importing.
     *
     * Needed beside the index because the progress question is about ONE
     * source's checkpoint, and the checkpoint store is keyed by URL. Cleared
     * with [inFlightIndex].
     */
    @Volatile
    private var inFlightUrl: String? = null

    /**
     * What [inFlightUrl]'s checkpoint held when this attempt's import began.
     *
     * The baseline a stop compares against (see [recordStoppedPass] and
     * [stagedProgress]): rows staged past it, or a checkpoint stamped by THIS
     * attempt where the start had an older one, means the import advanced - which
     * is what tells a guide too big for one window apart from a source that is
     * simply not landing. Without it, every stop read as "imported nothing", and
     * the continuation chain was bounded by the stop count rather than by
     * progress (field 2026-12-01: `aborts=8`, guide 19h stale).
     */
    @Volatile
    private var inFlightCheckpoint: GuideImportCheckpoint? = null

    /** Whether the pass WorkManager just stopped advanced its import (see [recordStoppedPass]). */
    @Volatile
    private var stoppedWithProgress: Boolean = false

    /**
     * When this run began, so a stopped verdict can say how long it lived.
     *
     * The phone's 2026-12-13 paste read `1:stopped` with no detail at all:
     * neither where the cut landed nor how long the attempt had been running,
     * which are the two facts that separate "killed at the window" from "killed
     * in its first seconds by something else".
     */
    @Volatile
    private var runStartedAtMs: Long = 0L

    /** Whether any source of this pass continued a stopped import (see `Imported.resumed`). */
    @Volatile
    private var resumedThisPass: Boolean = false

    /**
     * Whether this run is the playback-end catch-up rather than a 6h tick (spec
     * 2026-11-16, F4).
     *
     * It changes nothing about what the pass does - the gates, the budgets and
     * the stamping are identical - only what its recorded verdict says it was, so
     * a paste can tell the two apart and the field test can prove the trigger
     * fired.
     */
    private val catchUp: Boolean =
        inputData.getBoolean(EpgRefreshScheduler.INPUT_CATCH_UP, false)

    /**
     * Whether this run continues a pass WorkManager stopped (2026-11-27).
     *
     * The gates, budgets and stamping are identical; what it changes is that
     * sources whose own stamp is fresh are SKIPPED (the stopped pass already
     * landed them, and re-downloading a multi-minute guide to store what is
     * stored is the cost the 6h wait was made of), and that the verdict says
     * `stop-retry`.
     */
    private val stopRetry: Boolean =
        inputData.getBoolean(EpgRefreshScheduler.INPUT_STOP_RETRY, false)

    /**
     * Records a pass WorkManager stopped mid-import.
     *
     * This cannot be an `onStopped()` override: WorkManager 2.12 makes it final,
     * and the build rejected the override outright. A stop reaches a
     * [CoroutineWorker] as a cancellation of its coroutine, so the record is
     * taken where that cancellation passes through [doWork]. Everything the run
     * had decided by then is in the fields above.
     */
    private fun recordStoppedPass() {
        val decision = stoppedDecision ?: return
        // Rows this attempt stored, read from the checkpoint the importer writes
        // AFTER each flush returns. An import that re-walked the document and
        // continued past the previous attempt's rows shows a bigger count here;
        // one that spent the window downloading or waiting shows the same one.
        // [enqueueStopRetryIfBounded] uses exactly this to tell a long import
        // from a wedged one.
        stoppedWithProgress = inFlightUrl?.let { url ->
            val staged = stagedProgress(inFlightCheckpoint, checkpointFor(url))
            val live = XmltvImporter.liveCut(url)?.let {
                it.rowsParsed > 0 || it.bytesRead > 0L
            } == true
            staged || live
        } == true
        // The source that was mid-import when the job died, named with where its
        // cut landed (`reading,41200 rows,63MB`) - the detail a TIMEOUT already
        // carries. It is not in [stoppedSources] because that list only grows
        // after a source RETURNS.
        val inFlight = inFlightIndex.takeIf { it > 0 }?.let { index ->
            EpgRefreshDiagnostics.SourceResult(
                index,
                EpgRefreshDiagnostics.SourceOutcome.STOPPED,
                detail = stoppedDetail()
            )
        }
        recordPass(
            EpgRefreshDiagnostics.PassVerdict(
                decision = decision,
                sources = if (inFlight != null) stoppedSources + inFlight else stoppedSources,
                imported = stoppedImported,
                stopped = true,
                catchUp = catchUp,
                stopRetry = stopRetry,
                resumed = resumedThisPass
            )
        )
    }

    /** The ACTIVE profile's scoped store, as the run reads it. */
    private fun iptvPrefs(): SharedPreferences = Prefs.file(applicationContext, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(applicationContext, PREFS_NAME))

    /**
     * Records one pass: the durable verdict line the paste and Playlist Setup
     * read, the no-import streak, and the `failing` state that streak drives.
     *
     * Every exit calls this - a declined pass, a deferred one, a pass whose
     * sources timed out or threw, and a pass WorkManager stopped - because the
     * field bug was an exit that recorded nothing.
     */
    private fun recordPass(verdict: EpgRefreshDiagnostics.PassVerdict) {
        val line = EpgRefreshDiagnostics.verdictLine(verdict)
        runCatching {
            val prefs = iptvPrefs()
            val (streak, failing) = EpgRefreshDiagnostics.failingAfter(
                verdict,
                prefs.getInt(EpgRefreshDiagnostics.KEY_ABORT_STREAK, 0)
            )
            prefs.edit()
                .putString(EpgRefreshDiagnostics.KEY_LAST_OUTCOME, line)
                .putLong(EpgRefreshDiagnostics.KEY_LAST_OUTCOME_AT, System.currentTimeMillis())
                .putInt(EpgRefreshDiagnostics.KEY_ABORT_STREAK, streak)
                .putBoolean(KEY_EPG_REFRESH_FAILING, failing)
                .apply()
        }
        com.kennyb1201.kbstream.data.reporting.CrashReporter.recordEvent("guide", "refresh: $line")
    }

    override suspend fun doWork(): Result = try {
        com.kennyb1201.kbstream.data.reporting.ProcessStartTrace.markReason("worker")
        com.kennyb1201.kbstream.data.reporting.ProcessStartTrace.noteWorkerWake(applicationContext, "EpgRefreshWorker")
        runStartedAtMs = System.currentTimeMillis()
        runPass()
    } catch (cancelled: CancellationException) {
        // A timeout is a cut budget, not a stop: it has its own verdict (see
        // importWithinBudget) and must not be reported as WorkManager stopping
        // the pass.
        if (cancelled !is TimeoutCancellationException) recordStoppedPass()
        // The pass ended where WorkManager cut it, not where its sources did.
        // Without this the next chance is the 6h tick (or a playback catch-up,
        // or a manual press), and every one of those used to restart the same
        // multi-minute import from byte 0 - the loop the field paste
        // `outcome=stopped mid-import aborts=2` is made of. A timeout is exempt
        // for the same reason it is not a stop: the pass carries on to its next
        // source, so there is nothing to continue.
        if (cancelled !is TimeoutCancellationException) enqueueStopRetryIfBounded()
        throw cancelled
    }

    /**
     * Asks for the one-time run that continues this pass, unless the abort
     * streak has reached the manual-recovery bound and the stopped attempt
     * staged nothing new.
     *
     * `Result.retry()` is NOT the mechanism: WorkManager discards the result of
     * a worker it has already stopped, so a stop can only be answered by
     * enqueueing work. The bound is [MAX_EMPTY_RUNS] consecutive no-import
     * passes - the same rule that ends the empty-run case at "schedule kept,
     * manual IMPORT GUIDE is the recovery" - so a source that can never land is
     * not retried forever.
     *
     * Progress is the exception (see [EpgRefreshDiagnostics.stopContinuationAllowed]):
     * a stop that staged new rows is a guide too big for one window, not a
     * wedged source, and the continuation is the only way that import ever
     * lands. Counting it against the bound is how a 19-hour-stale guide with
     * `aborts=8` became permanent.
     */
    private fun enqueueStopRetryIfBounded() {
        runCatching {
            val prefs = iptvPrefs()
            val streak = prefs.getInt(EpgRefreshDiagnostics.KEY_ABORT_STREAK, 0)
            // The chain is capped on its own LENGTH as well. A guide that stages
            // a few new rows in every window keeps `stagedProgress` true forever,
            // and every continuation re-downloads the whole document: the phone's
            // 2026-12-13 paste showed eleven stops and no landing, with the guide
            // 8h26m old. Twelve windows is two hours of imports; past that the
            // manual IMPORT GUIDE (which has no window at all) is the recovery,
            // and the chain stays cut until a pass lands something.
            val chain = prefs.getInt(KEY_STOP_RETRY_CHAIN, 0)
            if (chain >= MAX_STOP_CHAIN) {
                Log.w(
                    TAG,
                    "GUIDE REFRESH STOPPED $chain time(s) since the last landing; " +
                        "chain cut, manual IMPORT GUIDE is the recovery"
                )
                return
            }
            if (
                !EpgRefreshDiagnostics.stopContinuationAllowed(
                    streak = streak,
                    bound = MAX_EMPTY_RUNS,
                    stagedProgress = stoppedWithProgress
                )
            ) {
                Log.w(
                    TAG,
                    "GUIDE REFRESH STOPPED repeatedly ($streak passes, nothing new staged); " +
                        "no retry queued, manual IMPORT GUIDE is the recovery"
                )
                return
            }
            prefs.edit().putInt(KEY_STOP_RETRY_CHAIN, chain + 1).apply()
            EpgRefreshScheduler.enqueueStopRetry(applicationContext)
            Log.i(
                TAG,
                "GUIDE REFRESH STOPPED; retry queued " +
                    "(abortStreak=$streak, chain=${chain + 1}/$MAX_STOP_CHAIN, " +
                    "stagedProgress=$stoppedWithProgress)"
            )
        }
    }

    /**
     * [url]'s checkpoint, or null when it has none this build can read.
     *
     * The store publishes after each flush RETURNS (see [GuideImportCheckpoint]),
     * so at a stop this describes rows that are actually in the staging table. A
     * read failure is "nothing staged": it can only make the worker more
     * conservative about continuing, never less.
     */
    private fun checkpointFor(url: String): GuideImportCheckpoint? =
        runCatching { GuideImportCheckpointStore.get(applicationContext, url) }.getOrNull()

    /**
     * Where a stopped attempt had got to, in the `stopped` token's detail.
     *
     * [guideCutDetail] is the importer's own live state, and it is ABSENT when
     * the attempt died before the importer published anything - the phone's
     * `1:stopped` with no detail named neither the work done nor how long the
     * attempt had lived. The checkpoint is the durable record of what the
     * attempt staged, so it answers "did it move at all" in that case; the
     * elapsed time tells a window-sized attempt apart from one killed seconds
     * after it started, which are different bugs with different fixes.
     */
    private fun stoppedDetail(): String {
        val parts = ArrayList<String>(3)
        val cut = guideCutDetail()
        if (cut != null) {
            parts += cut
        } else {
            val checkpoint = inFlightUrl?.let(::checkpointFor)
            parts += if (checkpoint != null) {
                "checkpoint,${checkpoint.stagedRows} rows," +
                    "${checkpoint.bytesRead / (1024 * 1024)}MB"
            } else {
                "no staged rows"
            }
        }
        val ranMs = runStartedAtMs.takeIf { it > 0L }
            ?.let { System.currentTimeMillis() - it }
        parts += "ran " + ((ranMs ?: 0L) / 1000L).coerceAtLeast(0L) + "s"
        parts += "progress=" + if (stoppedWithProgress) "yes" else "no"
        return parts.joinToString(",")
    }

    /** One guide-refresh pass; [doWork] is its cancellation-safe shell. */
    private suspend fun runPass(): Result {
        // WorkManager fires outside any profile context, so resolve the
        // ACTIVE profile's scoped store at run time - otherwise the worker
        // would always read the legacy/global config even after profiles
        // exist (and could import the wrong account's EPG into a scoped DB).
        val prefs = iptvPrefs()

        // EVERY configured source, not just the primary. A second guide URL
        // (the extras textarea) is a first-class source in the lineup - it has
        // its own rows keyed by its own URL - so refreshing only the primary
        // left the extras to age in the database indefinitely: their channels
        // kept showing the last window that happened to be imported in-app.
        val epgUrls = guideUrls(prefs)
        if (epgUrls.isEmpty()) {
            recordPass(
                EpgRefreshDiagnostics.PassVerdict(
                    EpgRefreshDiagnostics.Decision.NO_SOURCES,
                    catchUp = catchUp,
                    stopRetry = stopRetry
                )
            )
            return Result.success()
        }

        // Two gates before the download, both reading state that already
        // exists rather than keeping a second copy of it:
        //
        //  - Freshness. The guide lives in the database, and a re-import is a
        //    multi-minute download plus a few hundred thousand inserts, so a
        //    run landing an hour or less after the last successful one can only
        //    re-store what is already there. `epg_updated_at` is exactly that
        //    marker: the same key the guide screen's own staleness check reads
        //    and that the in-app "IMPORT EPG" action writes, so a manual import
        //    and this worker agree on what "fresh" means instead of each
        //    holding its own idea of it.
        //  - Playback. The import competes with the decoder and the UI for CPU
        //    and heap - the field log had a guide rebuild finishing underneath
        //    a starting player, with 750 ms GC pauses and a 6.9 s rebuffer. A
        //    viewer is the one thing that must not be interrupted, and the
        //    signal for it already exists: EpgWriteGate is set by both player
        //    activities (and the hero trailer), so the gate is read here rather
        //    than tracked again. It defers the whole run, where EpgWriteGate's
        //    own hold inside the importer only paces the writes.
        //
        // A deferral is Result.retry() and never Result.failure(): failure
        // cancels the periodic work outright, so a long film would cost the
        // install its guide refreshes rather than merely postponing one.
        val now = System.currentTimeMillis()
        val lastImport = prefs.getLong(KEY_EPG_UPDATED_AT, 0L)
        // Whether the guide holds ANYTHING to draw, read before the gate: the
        // freshness marker is about a pass landing, and a pass that landed a
        // window which has since aged out leaves a marker that is still young.
        // Asking the guide itself is what turns "FRESH" into an import for the
        // field state (channels, zero programs, no newest end).
        //
        // The shared instance, so a refresh that lands while the guide screen (or
        // the player) is holding the snapshot updates the caches that are
        // actually being read instead of a private copy of them.
        val repository = IptvRepository.shared(applicationContext)
        val guideHasPrograms = runCatchingCancellable { repository.newestGuideProgramEndMs() }
            .getOrNull()
            ?.let { endsAt -> endsAt > 0L }
        val decision = WorkPolicies.epgRefreshDecision(
            lastImport,
            now,
            EpgWriteGate.isPlayerActive,
            guideHasPrograms
        )
        when (decision) {
            WorkPolicies.EpgRefreshDecision.FRESH -> {
                // Recorded, not merely logged: "the worker declines every six
                // hours because the marker is young" and "the worker is dead"
                // were the same paste (spec 2026-11-14, F1c).
                recordPass(
                    EpgRefreshDiagnostics.PassVerdict(
                        EpgRefreshDiagnostics.Decision.FRESH,
                        catchUp = catchUp,
                        stopRetry = stopRetry
                    )
                )
                Log.i(TAG, "EPG refresh skipped: data fresh (age=${(now - lastImport) / 60_000}min)")
                return Result.success()
            }

            WorkPolicies.EpgRefreshDecision.DEFER -> {
                // The quiet one that explains a 22-hour gap with clean flags: a
                // process whose playback gate never clears defers forever, and
                // nothing said so.
                recordPass(
                    EpgRefreshDiagnostics.PassVerdict(
                        EpgRefreshDiagnostics.Decision.DEFER,
                        catchUp = catchUp,
                        stopRetry = stopRetry
                    )
                )
                Log.i(TAG, "EPG refresh deferred: playback active")
                return Result.retry()
            }

            WorkPolicies.EpgRefreshDecision.IMPORT -> Unit
        }
        stoppedDecision = EpgRefreshDiagnostics.Decision.IMPORT

        // Recorded when the pass STARTS, before any source is fetched: the entry
        // check spaces its own empty-guide retries off this stamp
        // (GuideRefreshPolicy.EMPTY_GUIDE_RETRY_MS), and a pass that then fails
        // every source must still count as "we tried", or the two paths would
        // each retry on their own clock. Written by the in-app import too, with
        // the same key.
        prefs.edit().putLong(KEY_EPG_ATTEMPT_AT, now).apply()

        val importedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val stateLock = Any()
        // What each source did, for the pass's own verdict (spec 2026-11-14,
        // F1c). Collected as the sources finish, so a pass WorkManager stops
        // still reports how far it got (onStopped reads the copy below).
        val results = mutableListOf<EpgRefreshDiagnostics.SourceResult>()
        // What one source may spend. A single configured source gets the job's
        // own window rather than the eight minutes that exist to share it (see
        // WorkPolicies.guideSourceBudgetMs): this feed was cut at 8:00 on every
        // attempt for seventeen hours with nothing else in the pass to protect.
        val perSourceBudgetMs = WorkPolicies.guideSourceBudgetMs(epgUrls.size)
        // What this pass does NOT need to redo. Read once: the loop's own
        // stamping writes the live map, and the skip decision is about the map
        // as the stopped pass left it.
        val stampsAtStart = GuideSourceStamps.read(prefs)
        // I4: sources run in parallel with a bounded budget each. One dead
        // source cannot delay a healthy sibling; its own result records the
        // timeout/failure, and the rest still land.
        kotlinx.coroutines.coroutineScope {
            epgUrls.mapIndexed { index, url ->
                async {
                    val sourceIndex = index + 1
                    // A stop-retry only re-attempts what did not land. The stopped pass
                    // stamped every source it stored, so a fresh stamp is proof this
                    // run has nothing to gain from downloading it again.
                    if (
                        stopRetry && WorkPolicies.epgSourceAlreadyLanded(
                            stampMs = stampsAtStart[url] ?: 0L,
                            nowMs = now
                        )
                    ) {
                        synchronized(stateLock) {
                            results += EpgRefreshDiagnostics.SourceResult(
                                sourceIndex,
                                EpgRefreshDiagnostics.SourceOutcome.SKIPPED
                            )
                            stoppedSources = results.sortedBy { it.index }
                        }
                        Log.i(
                            TAG,
                            "GUIDE REFRESH SKIPPED source=${Redaction.url(url)} (landed in the stopped pass)"
                        )
                        return@async
                    }
                    inFlightIndex = sourceIndex
                    inFlightUrl = url
                    inFlightCheckpoint = checkpointFor(url)
                    // Bounded per source, so one wedged source cannot spend the pass's
                    // whole window on its own (see
                    // WorkPolicies.GUIDE_SOURCE_BUDGET_MS). A source that runs out of
                    // budget is not a success - it must not write the freshness marker
                    // for a guide it never stored - but it is not the run's failure
                    // either: the sources after it still import.
                    runCatchingCancellable { importWithinBudget(repository, url, perSourceBudgetMs) }
                        .onSuccess { outcome ->
                            synchronized(stateLock) {
                                if (outcome is GuideImportOutcome.Imported && outcome.resumed) {
                                    resumedThisPass = true
                                }
                                // LANDED only: a `304`, a refused empty feed and a
                                // zero-program promote all complete without throwing, and
                                // treating them as an import is what stamped the guide
                                // fresh on a pass that stored nothing - the suppression that
                                // kept a blank guide blank until a manual reimport. See
                                // GuideImportOutcome.landed.
                                if (outcome != null && outcome.landed) {
                                    importedCount.incrementAndGet()
                                    // Recorded PER SOURCE, and the global marker is then
                                    // re-derived as the OLDEST source stamp (see
                                    // [stampImportedSource]). Per source, because a worker
                                    // killed mid-pass must keep the credit for a source it
                                    // really stored - each has its own 8-minute budget and
                                    // two slow ones exceed the job's window. Oldest, because
                                    // stamping the SHARED key per source made "source B
                                    // failed" invisible: A's stamp marked the whole set
                                    // fresh for the full 12 h window, so B's channels had no
                                    // programs until the day's next pass.
                                    stampImportedSource(prefs, url, epgUrls)
                                    results += EpgRefreshDiagnostics.SourceResult(
                                        sourceIndex,
                                        EpgRefreshDiagnostics.SourceOutcome.LANDED
                                    )
                                } else if (outcome != null) {
                                    results += EpgRefreshDiagnostics.SourceResult(
                                        sourceIndex,
                                        EpgRefreshDiagnostics.SourceOutcome.NOT_LANDED
                                    )
                                    // Not an error - the source answered and had nothing to
                                    // store (or honoured a 304 over an empty guide). Named
                                    // so an empty run is not a silent zero: the importer's
                                    // own refusal line explains the cause.
                                    Log.i(
                                        TAG,
                                        "GUIDE REFRESH NOT LANDED source=${Redaction.url(url)} " +
                                            "outcome=${outcome.javaClass.simpleName}"
                                    )
                                } else {
                                    // null is the per-source budget expiring: the import was
                                    // abandoned mid-parse. It used to be a log line and
                                    // nothing else, which is the candidate this spec asks
                                    // the paste to expose.
                                    results += EpgRefreshDiagnostics.SourceResult(
                                        sourceIndex,
                                        EpgRefreshDiagnostics.SourceOutcome.TIMEOUT,
                                        // Where the cut landed. `saving` is the single
                                        // re-key transaction (a minute or more on a guide
                                        // this size) and `reading` is the download plus
                                        // parse - the difference between "one minute
                                        // short" and "needs a window no worker has".
                                        detail = guideCutDetail()
                                    )
                                }
                            }
                        }
                        .onFailure { error ->
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            synchronized(stateLock) {
                                val storageFailure = generateSequence(error as Throwable?) { it.cause }
                                    .filterIsInstance<GuideStorageException>()
                                    .firstOrNull()
                                results += EpgRefreshDiagnostics.SourceResult(
                                    sourceIndex,
                                    EpgRefreshDiagnostics.SourceOutcome.FAILED,
                                    // Never the obfuscated class name (release
                                    // R8 prints `t25`): a storage failure names
                                    // its typed reason instead.
                                    storageFailure?.let { "failed-storage:${it.reasonToken}" }
                                        ?: error::class.java.simpleName
                                )
                                stoppedSources = results.sortedBy { it.index }
                                stoppedImported = importedCount.get()
                            }
                            Log.w(
                                TAG,
                                "GUIDE REFRESH FAILED source=${Redaction.url(url)}",
                                Redaction.throwable(error)
                            )
                        }
                }
            }.awaitAll()
        }
        val imported = importedCount.get()
        val sortedResults = results.sortedBy { it.index }
        stoppedSources = sortedResults
        stoppedImported = imported
        inFlightIndex = 0
        inFlightUrl = null
        inFlightCheckpoint = null

        recordPass(
            EpgRefreshDiagnostics.PassVerdict(
                decision = EpgRefreshDiagnostics.Decision.IMPORT,
                sources = sortedResults,
                imported = imported,
                catchUp = catchUp,
                stopRetry = stopRetry,
                resumed = resumedThisPass
            )
        )

        // One dead source must not fail the whole refresh: the sources that
        // did import are stored, and retrying would re-download every one of
        // them (a multi-minute import) to re-attempt the broken one, which the
        // next periodic run covers anyway.
        if (imported == 0 && sortedResults.isNotEmpty() && sortedResults.all {
                it.outcome == EpgRefreshDiagnostics.SourceOutcome.SKIPPED
            }
        ) {
            // Every source this retry was handed had already landed in the
            // stopped pass: there was nothing left to import, and asking
            // WorkManager to try again would only repeat that answer.
            Log.i(TAG, "GUIDE REFRESH STOP-RETRY: every source already fresh")
            return Result.success()
        }

        if (imported == 0) {
            // A source list that is entirely dead (an expired playlist host, a
            // box that lost the network) must not hammer: the bound below is
            // what stops a permanently dead set from re-downloading itself
            // forever on every backoff.
            //
            // It must NOT stop the SCHEDULE though. This used to return
            // Result.failure() at the bound, and failure cancels periodic work
            // outright - so a bad week quietly ended the install's guide
            // refreshes, and the only thing that ever brought them back was the
            // next app launch re-enqueueing (UPDATE). A guide could then go
            // blank with nothing anywhere saying why, which is the field report
            // this whole change answers. Retry keeps WorkManager's backoff and
            // the schedule alive; the run of empty passes is recorded instead,
            // and Playlist Setup shows it (§3.6).
            val consecutive = prefs.getInt(KEY_EPG_EMPTY_RUNS, 0) + 1
            // The `failing` state itself is now owned by [recordPass], which
            // counts every no-import pass - timeouts, throws and stops included
            // - rather than only the all-sources-answered-but-empty case. This
            // counter stays as the empty-run streak Playlist Setup quotes.
            prefs.edit()
                .putInt(KEY_EPG_EMPTY_RUNS, consecutive)
                .apply()
            if (consecutive >= MAX_EMPTY_RUNS) {
                Log.w(
                    TAG,
                    "GUIDE REFRESH FAILING after $consecutive empty runs; " +
                        "schedule kept, manual IMPORT GUIDE is the recovery"
                )
            }
            return Result.retry()
        }

        // The marker itself was written by the loop, per imported source (see
        // the comment there): a run that imported nothing left the guide marked
        // stale, so the next chance retries it.
        return Result.success()
    }

    /**
     * Records [url] as imported now and republishes the global freshness
     * marker as the oldest stamp among [urls].
     *
     * A source with no stamp counts as 0, i.e. never imported, which is what
     * keeps a failed or newly added source from being served "fresh" because a
     * sibling imported successfully. The per-source stamps are deliberately
     * durable (plain prefs, written as soon as a source lands) so a job that is
     * killed partway through does not lose the credit for what it stored.
     */
    private fun stampImportedSource(
        prefs: SharedPreferences,
        url: String,
        urls: List<String>
    ) {
        val stamps = GuideSourceStamps.recordSuccess(prefs, url)
        val oldest = GuideSourceStamps.oldest(stamps, urls)
        prefs.edit()
            .putLong(KEY_EPG_UPDATED_AT, oldest)
            .putString(KEY_EPG_DB_NAME, activeGuideName())
            .putInt(KEY_EPG_EMPTY_RUNS, 0)
            // A landing is what the continuation chain was for: the next stop
            // starts a new chain (see [enqueueStopRetryIfBounded]).
            .putInt(KEY_STOP_RETRY_CHAIN, 0)
            // The "refresh failing" flag is NOT written here: [recordPass] owns
            // it, and a pass that lands anything resets the streak there. Keeping
            // a second writer here is how the old flag could read `no` on a pass
            // that imported nothing.
            .apply()
    }

    /**
     * Imports one guide source, giving it the per-source time budget.
     *
     * Returns the source's [GuideImportOutcome], or null when the budget ran out
     * - the outcome used to be discarded here, which is how a pass that stored
     * nothing still counted as a success and wrote the freshness marker. The
     * caller decides what to make of it through [GuideImportOutcome.landed].
     * Only [TimeoutCancellationException] is absorbed (a timeout is not a landed
     * guide, and the caller has always treated it as "did not import"): a
     * cancellation from WorkManager stopping the job is a different exception and
     * still propagates, which is what lets the worker shut the import down
     * cleanly.
     */
    private suspend fun importWithinBudget(
        repository: IptvRepository,
        url: String,
        budgetMs: Long
    ): GuideImportOutcome? = try {
        withTimeout(budgetMs) {
            repository.importGuide(url)
        }
    } catch (timeout: TimeoutCancellationException) {
        Log.w(
            TAG,
            "GUIDE REFRESH ABANDONED source=${Redaction.url(url)} after " +
                "${budgetMs / 60_000}min (${guideCutDetail(url) ?: "no progress"})"
        )
        null
    }

    /**
     * Where the budget cut landed, as one short token: `saving,103622 rows,48MB`.
     *
     * The counters are the importer's own published progress (the ones the
     * watchdog already reads as a heartbeat), so this costs nothing to collect
     * and answers the only question a timeout leaves: did the time go into the
     * download and parse, or into the one re-key that promotes what was parsed.
     */
    private fun guideCutDetail(sourceUrl: String? = inFlightUrl): String? {
        // C2: the importer's own raw counters, independent of whether a
        // ViewModel pass happens to be open; fall back to the durable
        // checkpoint only when the importer never started for this source.
        val live = XmltvImporter.liveCut(sourceUrl)
        if (live != null) {
            val phase = when (live.phase) {
                com.kennyb1201.kbstream.data.iptv.GuideImportPhase.SAVING -> "saving"
                com.kennyb1201.kbstream.data.iptv.GuideImportPhase.READING -> "reading"
            }
            return "$phase,${live.rowsParsed} rows,${live.bytesRead / (1024 * 1024)}MB"
        }
        val checkpoint = sourceUrl?.let(::checkpointFor) ?: return null
        return "checkpoint,${checkpoint.stagedRows} rows," +
            "${checkpoint.bytesRead / (1024 * 1024)}MB"
    }

    /**
     * The guide file this run imported into.
     *
     * Recorded beside the freshness marker, because the marker is only about a
     * file: a profile whose playlist is shared reads a guide named after the
     * playlist rather than the profile (see [GuideFiles]), and a marker that did
     * not say which file it was about would leave the in-app staleness check
     * unable to tell a freshly imported guide from an empty one under a new name
     * (see IptvViewModel.guideFileMoved).
     */
    private fun activeGuideName(): String =
        com.kennyb1201.kbstream.data.iptv.db.IptvDatabase.activeFileName(applicationContext)

    /**
     * The configured guide sources, assembled exactly as
     * `IptvViewModel.allEpgUrls()` assembles them: the primary URL first, then
     * the extras textarea (one per line, or `;`-separated), trimmed, blanks
     * dropped, duplicates collapsed.
     */
    private fun guideUrls(prefs: SharedPreferences): List<String> = buildList {
        prefs.getString(KEY_EPG_URL, "")
            .orEmpty()
            .trim()
            .takeIf(String::isNotEmpty)
            ?.let(::add)

        addAll(
            prefs.getString(KEY_EXTRA_EPG_URLS, "")
                .orEmpty()
                .split('\n', ';')
                .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        )
    }.distinct()

    /**
     * Internal rather than private: [EpgRefreshCatchUp] reads the same two stamps
     * (the freshness marker and the attempt stamp) to make the same staleness
     * decision, and a fourth spelling of `"epg_updated_at"` is how the extras
     * guide URL came to be read differently in two places once already.
     */
    internal companion object {
        const val TAG = "EpgRefreshWorker"

        // Keys of the profile-scoped "iptv_prefs" store; must stay in step
        // with IptvViewModel's KEY_EPG_URL / KEY_EXTRA_EPG_URLS /
        // KEY_EPG_UPDATED_AT / KEY_EPG_DB_NAME.
        const val PREFS_NAME = "iptv_prefs"
        const val KEY_EPG_URL = "epg_url"
        const val KEY_EXTRA_EPG_URLS = "extra_epg_urls"
        const val KEY_EPG_UPDATED_AT = "epg_updated_at"
        const val KEY_EPG_DB_NAME = "epg_db_name"

        /** Consecutive all-sources-failed runs before the failing state is shown. */
        const val KEY_EPG_EMPTY_RUNS = "epg_empty_runs"
        const val MAX_EMPTY_RUNS = 5

        /**
         * How many stop-retries may follow one landing (2026-12-13).
         *
         * The staged-progress exemption keeps a guide too big for one window
         * alive, but it cannot tell a chain that is converging from one that
         * stages a trickle per window and re-downloads the document each time.
         * This is the stop for that shape.
         */
        const val KEY_STOP_RETRY_CHAIN = "epg_stop_retry_chain"
        const val MAX_STOP_CHAIN = 12

        /**
         * The durable "guide refresh failing" state (§3.6).
         *
         * Shared with `IptvViewModel`, which shows it in Playlist Setup beside
         * the button that retries. Spelled out here as well as there because the
         * worker runs outside any screen - the two keys must stay identical.
         */
        const val KEY_EPG_REFRESH_FAILING = "epg_refresh_failing"

        /**
         * When a guide pass last STARTED, whichever path ran it.
         *
         * Shared with `IptvViewModel`, which spaces its empty-guide entry retries
         * off it. Not a success marker - [KEY_EPG_UPDATED_AT] is that - so a
         * failing pass stamps this and nothing else, and the guide stays stale
         * for every decision that is about what the guide HOLDS.
         */
        const val KEY_EPG_ATTEMPT_AT = "epg_attempt_at"
    }
}
