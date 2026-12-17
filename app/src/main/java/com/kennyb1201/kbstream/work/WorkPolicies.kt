package com.kennyb1201.kbstream.work

import com.kennyb1201.kbstream.data.iptv.EpgWindow
import com.kennyb1201.kbstream.data.notifications.ReminderRules
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository

/**
 * The decisions the background workers make, pulled out of the workers.
 *
 * Every worker in this package is a `CoroutineWorker`: running one at all needs
 * WorkManager and therefore a device, which is why this package had no tests.
 * What each worker decides *about a finished attempt* — retry, give up, or
 * leave the reminder alone — is a pure function of that attempt's result,
 * though, so those live here and are unit tested. Same split as
 * [ReminderRules] carrying the reminder arithmetic out of [ReminderWorker].
 */
internal object WorkPolicies {

    /**
     * Bounded wakeups before the cloud outbox flush stops retrying.
     *
     * Giving up loses nothing: the rows stay in `sync_outbox`, so the next app
     * launch — or the next write that strands — picks them up. Retrying past
     * this only keeps waking a device that is still signed out, or still has
     * no connectivity to offer.
     */
    const val OUTBOX_MAX_ATTEMPTS = 3

    /** Worker backoff for a periodic round deferred by fullscreen playback. */
    const val PLAYER_DEFER_BACKOFF_MINUTES = 30L

    /** 12 × 30m: after ~6h of deferral, skip this round rather than wake forever. */
    const val PLAYER_DEFER_MAX_ATTEMPTS = 12

    /** What a periodic worker does when fullscreen playback is active. */
    enum class PlaybackDeferDecision {
        RUN,
        DEFER,
        SKIP
    }

    /**
     * Whether a periodic worker may run now, retry after a LINEAR 30-minute
     * backoff, or skip this round after ~6h of playback deferral (spec 2026-12-16,
     * F8). Uses the fullscreen [com.kennyb1201.kbstream.data.update.PlaybackPresence],
     * never EpgWriteGate (which also sees the Home inline trailer).
     */
    fun playbackDeferDecision(
        playbackActive: Boolean,
        runAttemptCount: Int
    ): PlaybackDeferDecision = when {
        !playbackActive -> PlaybackDeferDecision.RUN
        runAttemptCount >= PLAYER_DEFER_MAX_ATTEMPTS -> PlaybackDeferDecision.SKIP
        else -> PlaybackDeferDecision.DEFER
    }

    /** What a worker should hand back to WorkManager after one attempt. */
    enum class Outcome {
        /** Finished — including the case where there was nothing to do. */
        Done,

        /** Unfinished and worth another attempt, on WorkManager's backoff. */
        Retry,

        /**
         * Unfinished, and another attempt would not change that. Maps to the
         * same `Result.success()` as [Done], but for the opposite reason: the
         * work is being abandoned rather than completed. The two are kept apart
         * because a policy that collapsed this into [Retry] would spend exactly
         * the battery it exists to protect.
         */
        GiveUp
    }

    /**
     * The cloud outbox flush. `flushed` is false while the session is still
     * restoring or the device is still offline — neither is a failure, and
     * neither is improved by an immediate retry.
     */
    fun outboxFlushOutcome(flushed: Boolean, runAttemptCount: Int): Outcome = when {
        flushed -> Outcome.Done
        runAttemptCount >= OUTBOX_MAX_ATTEMPTS -> Outcome.GiveUp
        else -> Outcome.Retry
    }

    /**
     * The periodic watched-state refresh.
     *
     * `attempted` is false when there was nothing to refresh — no followed
     * titles, or no Simkl account. That is a finished round, not a failure:
     * retrying it would ask Simkl the same nothing again on the next backoff.
     */
    fun simklSyncOutcome(
        result: WatchedStatusRepository.BackgroundRefreshResult
    ): Outcome = when {
        !result.attempted -> Outcome.Done
        result.success -> Outcome.Done
        else -> Outcome.Retry
    }

    /**
     * Whether a stored live-TV reminder should be armed for its start time.
     *
     * A program that has already started is the guide banner's job — arming it
     * would announce something the user is already late for — and one whose
     * program has ended past [ReminderRules.STALE_GRACE_MS] is only wasted
     * work. Encoding both here keeps that ordering out of the worker's loop
     * over the store.
     */
    fun shouldArmReminder(startUtcMillis: Long, endUtcMillis: Long, nowMs: Long): Boolean =
        startUtcMillis > nowMs && !ReminderRules.isStale(endUtcMillis, nowMs)

    /**
     * What the periodic guide refresh should do with an attempt, decided
     * before it opens a socket.
     *
     * Three answers, because the two gates it runs are different in kind: a
     * fresh guide is finished, a playing device is merely not-now, and only
     * the third case is the multi-minute import the worker exists for.
     */
    enum class EpgRefreshDecision {
        /** The guide was imported recently enough; re-storing it buys nothing. */
        FRESH,

        /** Something is playing; try again on WorkManager's backoff. */
        DEFER,

        /** Nothing in the way — go and import. */
        IMPORT
    }

    /**
     * How much fresher than the refresh cadence a guide may be and still be
     * worth skipping.
     *
     * One hour under [EpgWindow.REFRESH_INTERVAL_MS], so a run on the plain
     * periodic tick — which lands a whole interval after the last import — is
     * never counted as fresh, while a run that lands early (a retry, a manual
     * trigger, an enqueue from the cloud-sync applier) is. Without the slack
     * the guard would be a coin flip on WorkManager's own scheduling jitter.
     */
    const val EPG_FRESH_SLACK_MS = 60L * 60L * 1000L

    /** The age below which an import is redundant. See [EPG_FRESH_SLACK_MS]. */
    const val EPG_MIN_AGE_MS = EpgWindow.REFRESH_INTERVAL_MS - EPG_FRESH_SLACK_MS

    /**
     * How long ONE guide source may take inside a refresh pass.
     *
     * A refresh imports every configured source in a row, and the pass runs
     * inside a job WorkManager stops at around ten minutes — a stop that lands
     * mid-import, leaves the guide's freshness marker unwritten, and (until the
     * source was imported at least once, so its validators exist) makes the next
     * run download the same guide again from the beginning. The budget is what
     * keeps a single wedged source from spending that window on its own: a
     * source still going after this long is abandoned, the sources after it
     * still get their turn, and the pass reaches the end and records the result
     * it did get.
     *
     * Eight minutes rather than ten: the thing being protected is the pass, and
     * one source that used the entire window would leave nothing for the run to
     * finish with. The in-app import is not on this clock at all — that one is
     * watched by the user, who can see its progress and wait.
     *
     * Kept below the transport's own whole-call cap
     * ([com.kennyb1201.kbstream.data.iptv.IptvHttpClient.CALL_TIMEOUT_MS]), so
     * the attempt this abandons is cancelled by policy here rather than by a
     * socket timeout deeper down.
     */
    const val GUIDE_SOURCE_BUDGET_MS = 8L * 60L * 1000L

    /**
     * The budget for a source that is the ONLY source of the pass.
     *
     * [GUIDE_SOURCE_BUDGET_MS] exists for one job: a wedged source must not spend
     * the whole pass while the sources after it wait their turn. With a single
     * configured source there is no turn to protect, and the eight minutes only
     * guaranteed the cut. The 2026-11-20 paste is exactly that: one source
     * (15359 channels, 103k programs in window, a 174MB guide database) abandoned
     * at 8:00 on every attempt for seventeen hours - `emptyRuns=8 aborts=8
     * outcome=import 1:timeout landed=0 failing=yes` - while the same import
     * landed whenever the viewer ran it by hand, because the in-app path has no
     * budget at all.
     *
     * Nine and a half minutes, not more: WorkManager stops a worker that has not
     * gone foreground at ten, so this only buys the import the room the job
     * already had. A single source that needs longer than the job window is a
     * different fix (the in-app import, or a resumable one); this one stops the
     * POLICY from cutting a pass the job would have let finish.
     */
    const val GUIDE_SINGLE_SOURCE_BUDGET_MS = 9L * 60L * 1000L + 30_000L

    /**
     * The per-source budget for a pass with [sourceCount] configured sources.
     *
     * One source gets [GUIDE_SINGLE_SOURCE_BUDGET_MS]; two or more keep
     * [GUIDE_SOURCE_BUDGET_MS] each, because there the budget is doing the job it
     * was written for - leaving the later sources their turn.
     */
    fun guideSourceBudgetMs(sourceCount: Int): Long =
        if (sourceCount <= 1) GUIDE_SINGLE_SOURCE_BUDGET_MS else GUIDE_SOURCE_BUDGET_MS

    /**
     * Whether a source has landed fresh enough that a STOP-RETRY need not
     * download it again.
     *
     * The same age rule the pass-level gate uses ([EPG_MIN_AGE_MS]), applied to
     * one source: a multi-source pass that was stopped after source A landed
     * leaves A stamped now, and re-fetching A's multi-minute guide to store
     * what is already stored is exactly the cost that made a stop wait for the
     * 6h tick worth fixing in the first place.
     *
     * Only for the stop-retry: the periodic pass keeps its single global gate,
     * and a source stamped 0 (never landed) is never skipped.
     */
    fun epgSourceAlreadyLanded(stampMs: Long, nowMs: Long): Boolean =
        stampMs > 0L && nowMs - stampMs in 0 until EPG_MIN_AGE_MS

    /**
     * The guide refresh's two pre-flight gates, in the order they matter.
     *
     * Freshness first: it is the answer that ends the attempt, and a guide
     * that does not need importing does not need the device to stop playing
     * first. Playback second, because a deferred run stays deferred only until
     * the viewer stops — WorkManager retries on its backoff, so the import
     * happens when the box is idle again.
     *
     * `lastImportMs` of 0 (never imported) is deliberately not fresh: every
     * unset marker reads as the epoch, which is older than any window.
     *
     * [EpgRefreshDecision.DEFER] maps to `Result.retry()` at the call site and
     * never to `Result.failure()` — failure cancels the periodic work outright,
     * so a film would silently cost the install its guide refreshes.
     *
     * [guideHasPrograms] is the empty-guide override: `false` (the guide holds
     * nothing to draw) answers IMPORT even inside the age floor. Playback still
     * defers, because that half of the gate is about the decoder, not the guide,
     * and WorkManager's backoff lands the run as soon as the box is idle again.
     */
    fun epgRefreshDecision(
        lastImportMs: Long,
        nowMs: Long,
        playbackActive: Boolean,
        guideHasPrograms: Boolean? = null
    ): EpgRefreshDecision = when {
        // A guide holding no programs is never fresh, however young its marker
        // is: the marker says a pass LANDED, not that the guide can draw
        // anything. Field 2026-11-12 (Fire Stick): `programsInWindow=0`,
        // `newestProgramEnd=none`, and the worker answering FRESH on the
        // marker's age until the marker too aged out - on a box whose entry path
        // rarely runs, the background pass was the only healer and it declined.
        // `null` is "not asked": the age rule alone, as before.
        guideHasPrograms == false ->
            if (playbackActive) EpgRefreshDecision.DEFER else EpgRefreshDecision.IMPORT
        nowMs - lastImportMs < EPG_MIN_AGE_MS -> EpgRefreshDecision.FRESH
        playbackActive -> EpgRefreshDecision.DEFER
        else -> EpgRefreshDecision.IMPORT
    }
}
