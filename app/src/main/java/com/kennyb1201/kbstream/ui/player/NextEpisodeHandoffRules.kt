package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.AnimeDetect
import com.kennyb1201.kbstream.data.player.PlayerEngine

/**
 * Pure rules for the next-episode handoff's splash lifetime and drop handling.
 *
 * They live outside MainActivity so the identity/branching behaviour is pinned
 * by unit tests rather than only by reading the composable.
 */
internal object NextEpisodeHandoffRules {

    /** The splash's minimum ceiling, independent of the Auto-play Wait setting. */
    const val SPLASH_CAP_FLOOR_MS = 60_000L

    /**
     * Headroom above the viewer's Auto-play Wait: collection grace plus the
     * walk's 20s budget plus premint/prefetch headroom.
     */
    const val SPLASH_CAP_HEADROOM_MS = 45_000L

    /**
     * How long the "Finding sources…" cover may stay up for one pending
     * launch: 60s, or Auto-play Wait + 45s when the viewer chose a longer wait.
     */
    fun splashCapMs(autoPlayWaitMs: Long): Long = maxOf(
        SPLASH_CAP_FLOOR_MS,
        autoPlayWaitMs.coerceAtLeast(0L) + SPLASH_CAP_HEADROOM_MS
    )

    /**
     * A watchdog may finish only the exact pending instance it was armed for:
     * a newer press must not be killed by the older launch's timer.
     */
    fun watchdogOwnsPending(watchedPending: Any?, currentPending: Any?): Boolean =
        watchedPending != null && currentPending != null && watchedPending === currentPending

    enum class DropDestination { STAY_SILENT, OPEN_PICKER }

    /**
     * What a dropped handoff should do. A live, playing session of PROVABLY
     * another title keeps the 2026-11-23 silent hijack fence; every other
     * mismatch falls to the picker with a named reason instead of silently
     * landing on Detail. Blank or incomparable ids are not proof of another
     * title, so they take the honest picker route too.
     */
    fun dropDestination(
        livePlayerSessionActive: Boolean,
        pendingStreamId: String,
        liveParentId: String?
    ): DropDestination {
        val liveOther = livePlayerSessionActive &&
            PlayerEngine.nextEpisodeHandoffIsProvablyOtherTitle(
                pendingStreamId,
                liveParentId
            )
        return if (liveOther) DropDestination.STAY_SILENT else DropDestination.OPEN_PICKER
    }

    /**
     * Whether a player-result action is an explicit press that owns the exit.
     *
     * These results carry the viewer's own destination, so a next-episode
     * ticket left over from an earlier press must be retired rather than
     * consulted. Anything absent, unknown or `next_episode` keeps the
     * persisted-ticket path it has always had.
     */
    fun explicitActionOwnsExit(action: String?): Boolean = when (action) {
        "go_details", "play_now", "navigate_actor" -> true
        else -> false
    }

    enum class ResumeRouteDecision {
        NONE,
        ROUTE,
        RETIRE_PICKER,
        SKIP_LIVE_PLAYER,
        SKIP_PENDING_AUTOPLAY,
        DEFER_PLAYER_CALLBACK,
        RETIRE_DELIBERATE_NAV
    }

    /**
     * The ON_RESUME guard matrix for a persisted handoff with no live player.
     * Picker entry retires it (never route past Who's Watching); a live player
     * or an already-pending resolve leaves it for its own path. [pendingByw]
     * feeds the same matrix: a BYW ticket's own resurrection path must obey the
     * same picker/live-player/pending/deliberate guards as the next-episode
     * ticket.
     */
    fun resumeRouteDecision(
        persistedHandoff: Boolean,
        profilePickerOnScreen: Boolean,
        pendingAutoPlaySet: Boolean,
        livePlayerSession: Boolean,
        deliberateDestination: Boolean,
        pendingByw: Boolean = false,
        callbackExpected: Boolean = false
    ): ResumeRouteDecision = when {
        !persistedHandoff && !pendingByw -> ResumeRouteDecision.NONE
        profilePickerOnScreen -> ResumeRouteDecision.RETIRE_PICKER
        livePlayerSession -> ResumeRouteDecision.SKIP_LIVE_PLAYER
        pendingAutoPlaySet -> ResumeRouteDecision.SKIP_PENDING_AUTOPLAY
        callbackExpected -> ResumeRouteDecision.DEFER_PLAYER_CALLBACK
        deliberateDestination -> ResumeRouteDecision.RETIRE_DELIBERATE_NAV
        else -> ResumeRouteDecision.ROUTE
    }

    /** One completed-history row the recovery looked at. */
    data class WatchedEvidenceRow(
        val parentId: String,
        val season: Int?,
        val episode: Int?,
        val completedAt: Long?
    )

    /** The watched-retirement verdict plus the paste-visible evidence. */
    data class WatchedRecoveryVerdict(
        val retire: Boolean,
        val row: WatchedEvidenceRow?,
        val sameShowSpace: Boolean,
        val targetEpisode: Boolean,
        val postdatesHandoff: Boolean
    )

    private data class WatchedCandidate(
        val row: WatchedEvidenceRow,
        val sameShowSpace: Boolean,
        val targetEpisode: Boolean,
        val postdatesHandoff: Boolean
    ) {
        val retire: Boolean
            get() = sameShowSpace && targetEpisode && postdatesHandoff
    }

    /**
     * B2: a recovery may retire an already-watched handoff only when one
     * completion row proves all three facts: it names the same show in the
     * ticket's own id space, it names the target season/episode, and it was
     * completed AFTER the handoff was written. Identity-split watched keys and
     * older completions must route the pending target instead.
     */
    fun watchedRecoveryVerdict(
        pendingStreamId: String,
        pendingSeason: Int,
        pendingEpisode: Int,
        handoffAt: Long,
        rows: List<WatchedEvidenceRow>
    ): WatchedRecoveryVerdict {
        val pendingShow = AnimeDetect.titleIdOf(pendingStreamId)
        val candidates = rows.map { row ->
            val rowShow = AnimeDetect.titleIdOf(row.parentId)
            val sameShow = pendingShow.isNotBlank() &&
                rowShow.isNotBlank() &&
                rowShow.equals(pendingShow, ignoreCase = true)
            val target = row.season == pendingSeason && row.episode == pendingEpisode
            val postdates = handoffAt > 0L &&
                row.completedAt != null &&
                row.completedAt > handoffAt
            WatchedCandidate(row, sameShow, target, postdates)
        }
        val chosen = candidates.firstOrNull { it.retire }
            ?: candidates.maxByOrNull { it.row.completedAt ?: Long.MIN_VALUE }
        return WatchedRecoveryVerdict(
            retire = chosen?.retire == true,
            row = chosen?.row,
            sameShowSpace = chosen?.sameShowSpace == true,
            targetEpisode = chosen?.targetEpisode == true,
            postdatesHandoff = chosen?.postdatesHandoff == true
        )
    }

    /**
     * Whether a suspended next-episode recovery has been superseded by a newer
     * destination or a fresh explicit intent while it yielded. Screen identity
     * is reference identity: a recreated shell or callback destination is a new
     * instance, while the generation catches any write even to an equal value.
     */
    fun recoverySuperseded(
        startScreen: Any?,
        currentScreen: Any?,
        startGeneration: Long,
        currentGeneration: Long,
        pendingByw: Boolean,
        pendingActor: Boolean,
        pendingAutoPlaySet: Boolean
    ): Boolean = currentScreen !== startScreen ||
        currentGeneration != startGeneration ||
        pendingByw ||
        pendingActor ||
        pendingAutoPlaySet
}
