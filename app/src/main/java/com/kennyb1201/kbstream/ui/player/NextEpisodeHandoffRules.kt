package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.Screen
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
     * A ticket only supersedes a handoff when it was written AFTER the handoff.
     * A stale BYW/actor ticket left over from an earlier exit is older intent
     * and must not hijack the newer next-episode advance.
     */
    fun pendingTicketSupersedes(handoffAt: Long, ticketAt: Long?): Boolean =
        ticketAt != null && ticketAt > handoffAt

    /** Whether an already-pending autoplay is this same advance. */
    fun autoPlayTargetMatchesAdvance(
        pendingStreamId: String,
        pendingSeason: Int,
        pendingEpisode: Int,
        targetStreamId: String?,
        targetSeason: Int?,
        targetEpisode: Int?
    ): Boolean = !targetStreamId.isNullOrBlank() &&
        targetStreamId == pendingStreamId &&
        targetSeason == pendingSeason &&
        targetEpisode == pendingEpisode

    /** True when a screen is the same show's Detail page underneath the handoff. */
    private fun sameShowDetailUnderneath(screen: Any?, pendingShowId: String?): Boolean {
        if (screen !is Screen.Detail || pendingShowId.isNullOrBlank()) return false
        val pendingKey = AnimeDetect.titleIdOf(pendingShowId)
        val screenKey = AnimeDetect.titleIdOf(screen.id)
        return screen.id.equals(pendingShowId, ignoreCase = true) ||
            (screenKey.isNotBlank() && screenKey.equals(pendingKey, ignoreCase = true))
    }

    /**
     * A2: recovery compares destinations by value/route, never by instance.
     * A mirror-follow or restore-settle into the same show's Detail page is the
     * page underneath the handoff, not a newer navigation that supersedes it.
     */
    private fun recoverySameScreen(
        startScreen: Any?,
        currentScreen: Any?,
        pendingShowId: String?
    ): Boolean {
        if (startScreen === currentScreen) return true
        if (startScreen is Screen.Detail && currentScreen is Screen.Detail &&
            startScreen.type.equals(currentScreen.type, ignoreCase = true) &&
            startScreen.id.equals(currentScreen.id, ignoreCase = true)
        ) {
            return true
        }
        if (sameShowDetailUnderneath(currentScreen, pendingShowId)) return true
        return startScreen == currentScreen
    }

    /**
     * B2 diagnostic: screen kind and safe identity only, never a URL or token.
     */
    fun screenDiagnostic(screen: Any?): String = when (screen) {
        null -> "none"
        is Screen.Detail -> "detail:${screen.type}:${screen.id}"
        is Screen.Player -> "player:${screen.parentId}"
        is Screen.Streams -> "streams:${screen.parentId}"
        is Screen.Actor -> "actor:${screen.personId}"
        is Screen.Home -> "home"
        is Screen.Search -> "search"
        is Screen.ProfilePicker -> "profile-picker"
        else -> screen::class.simpleName?.lowercase() ?: "screen"
    }

    /**
     * A1/A2/A3/A4 fence. Returns the firing input name when a suspended
     * recovery has been superseded, or null when it may route.
     */
    fun recoverySupersedeReason(
        startScreen: Any?,
        currentScreen: Any?,
        startGeneration: Long,
        currentGeneration: Long,
        handoffAt: Long = 0L,
        pendingBywAt: Long? = null,
        pendingActorAt: Long? = null,
        pendingAutoPlaySet: Boolean = false,
        pendingAutoPlayMatches: Boolean = true,
        pendingShowId: String? = null
    ): String? {
        val sameShowDetail = sameShowDetailUnderneath(currentScreen, pendingShowId)
        if (!recoverySameScreen(startScreen, currentScreen, pendingShowId)) return "screen"
        if (currentGeneration != startGeneration && !sameShowDetail) return "generation"
        if (pendingTicketSupersedes(handoffAt, pendingBywAt)) return "byw"
        if (pendingTicketSupersedes(handoffAt, pendingActorAt)) return "actor"
        if (pendingAutoPlaySet && !pendingAutoPlayMatches) return "pending"
        return null
    }

    /**
     * Backwards-compatible boolean wrapper. Timestamped callers use
     * [recoverySupersedeReason] so they also get the B2 firing-input name.
     */
    fun recoverySuperseded(
        startScreen: Any?,
        currentScreen: Any?,
        startGeneration: Long,
        currentGeneration: Long,
        pendingByw: Boolean,
        pendingActor: Boolean,
        pendingAutoPlaySet: Boolean,
        handoffAt: Long = 0L,
        pendingBywAt: Long? = null,
        pendingActorAt: Long? = null,
        pendingAutoPlayMatches: Boolean = false,
        pendingShowId: String? = null
    ): Boolean = recoverySupersedeReason(
        startScreen = startScreen,
        currentScreen = currentScreen,
        startGeneration = startGeneration,
        currentGeneration = currentGeneration,
        handoffAt = handoffAt,
        pendingBywAt = pendingBywAt ?: if (pendingByw) Long.MAX_VALUE else null,
        pendingActorAt = pendingActorAt ?: if (pendingActor) Long.MAX_VALUE else null,
        pendingAutoPlaySet = pendingAutoPlaySet,
        pendingAutoPlayMatches = pendingAutoPlayMatches,
        pendingShowId = pendingShowId
    ) != null
}
