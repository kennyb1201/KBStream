package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.R

/**
 * The Detail page's episode listing has ONE owner.
 *
 * A load is keyed by the detail identity and the season, and every accepted
 * request takes a new generation. Only the current generation may publish, so
 * a slow answer for a season the viewer already left can never paint under the
 * season now on screen, and a duplicate request for the same key while one is
 * in flight is coalesced instead of starting a second read.
 *
 * Pure and separate from the ViewModel so the state combinations (deep-link
 * race, fallback entry, duplicate slow failure, typed empties, same-season
 * retry) can be tested without an Android context. The screen only reports
 * intents; it does not decide whether a load may run.
 */
internal data class EpisodeLoadKey(
    val detailId: String,
    val season: Int
)

internal enum class EpisodeLoadTrigger(val traceName: String) {
    DETAIL_ARRIVAL("detail-arrival"),
    EPISODES_TAB("episodes-tab"),
    SEASON_CHANGE("season-change"),
    AUTO("auto"),
    RETRY("retry"),
    ORDER_ARRIVAL("order-arrival"),
    TIMER("timer"),
    FOCUS_RETRY("focus-retry")
}

internal enum class EpisodeLoadStart {
    /** Start the read for [EpisodeRequestDecision.key] at [EpisodeRequestDecision.generation]. */
    STARTED,

    /** The same key is already in flight; do not start another read. */
    DEDUPED_IN_FLIGHT,

    /** The same key already answered with episodes; a passive repeat is a no-op. */
    ALREADY_ANSWERED,

    /** The detail is not in hand yet. Keep the request pending; never publish an error. */
    AWAITING_DETAIL
}

internal data class EpisodeRequestDecision(
    val start: EpisodeLoadStart,
    val key: EpisodeLoadKey?,
    val generation: Long,
    /** True when a previously running read must be cancelled. */
    val cancelInFlight: Boolean,
    /** True when a failed/empty season is being retried, so the repository must bypass its negative window. */
    val forceRepository: Boolean
)

internal class EpisodeLoadOwner {

    private var generation: Long = 0L
    private var inFlight: EpisodeLoadKey? = null
    private var waitingForDetail: Boolean = false
    private var pendingSeason: Int? = null
    private var pendingTrigger: EpisodeLoadTrigger? = null
    private var requestedSeason: Int? = null
    private var requestedTrigger: EpisodeLoadTrigger? = null
    private var settledKey: EpisodeLoadKey? = null
    private var settledState: EpisodeListingState? = null
    private var settledHasEpisodes: Boolean = false

    val currentGeneration: Long get() = generation
    val currentRequestedSeason: Int? get() = requestedSeason
    val currentTrigger: EpisodeLoadTrigger? get() = requestedTrigger
    val currentPendingSeason: Int? get() = pendingSeason
    val currentPendingTrigger: EpisodeLoadTrigger? get() = pendingTrigger
    val isWaitingForDetail: Boolean get() = waitingForDetail

    /** Requests a season listing. A null [detailId] parks the request until the detail arrives. */
    fun request(
        detailId: String?,
        season: Int,
        trigger: EpisodeLoadTrigger,
        force: Boolean = false
    ): EpisodeRequestDecision {
        requestedSeason = season
        requestedTrigger = trigger

        if (detailId == null) {
            pendingSeason = season
            pendingTrigger = trigger
            waitingForDetail = true
            val hadInFlight = inFlight != null
            if (hadInFlight) {
                generation += 1
                inFlight = null
            }
            return EpisodeRequestDecision(
                start = EpisodeLoadStart.AWAITING_DETAIL,
                key = null,
                generation = generation,
                cancelInFlight = hadInFlight,
                forceRepository = false
            )
        }

        val key = EpisodeLoadKey(detailId, season)
        val sameSettledKey = settledKey == key
        val sameSettledUnanswered = sameSettledKey && settledState != EpisodeListingState.ANSWERED

        if (!force) {
            if (inFlight == key) {
                return EpisodeRequestDecision(
                    start = EpisodeLoadStart.DEDUPED_IN_FLIGHT,
                    key = key,
                    generation = generation,
                    cancelInFlight = false,
                    forceRepository = false
                )
            }
            if (sameSettledKey && settledState == EpisodeListingState.ANSWERED && settledHasEpisodes) {
                return EpisodeRequestDecision(
                    start = EpisodeLoadStart.ALREADY_ANSWERED,
                    key = key,
                    generation = generation,
                    cancelInFlight = false,
                    forceRepository = false
                )
            }
            // The automatic/arrival path must not re-ask an answer it already
            // settled (including a typed empty). An explicit retry or tab
            // entry still starts a new read for an unanswered season.
            val passive = trigger == EpisodeLoadTrigger.AUTO ||
                trigger == EpisodeLoadTrigger.DETAIL_ARRIVAL
            if (sameSettledKey && passive) {
                return EpisodeRequestDecision(
                    start = EpisodeLoadStart.ALREADY_ANSWERED,
                    key = key,
                    generation = generation,
                    cancelInFlight = false,
                    forceRepository = false
                )
            }
        }

        val hadInFlight = inFlight != null
        generation += 1
        inFlight = key
        waitingForDetail = false
        pendingSeason = null
        pendingTrigger = null

        return EpisodeRequestDecision(
            start = EpisodeLoadStart.STARTED,
            key = key,
            generation = generation,
            cancelInFlight = hadInFlight,
            forceRepository = force || sameSettledUnanswered
        )
    }

    /** True only while [generation] is still the owner's current generation. */
    fun isCurrentGeneration(generation: Long): Boolean = generation == this.generation

    /** True only for the active read of [key] at [generation]. */
    fun isCurrent(generation: Long, key: EpisodeLoadKey): Boolean =
        generation == this.generation && inFlight == key

    /**
     * Publishes a completion for [generation]/[key].
     *
     * Returns false for a stale or cancelled completion: it must not touch the
     * visible list, error, loaded season or listing state.
     */
    fun complete(
        generation: Long,
        key: EpisodeLoadKey,
        state: EpisodeListingState,
        hasEpisodes: Boolean
    ): Boolean {
        if (generation != this.generation || inFlight != key) return false
        inFlight = null
        settledKey = key
        settledState = state
        settledHasEpisodes = hasEpisodes
        return true
    }

    /** Resets the owner for a new detail load and cancels ownership of any read. */
    fun reset() {
        generation += 1
        inFlight = null
        waitingForDetail = false
        pendingSeason = null
        pendingTrigger = null
        requestedSeason = null
        requestedTrigger = null
        settledKey = null
        settledState = null
        settledHasEpisodes = false
    }

    /** Detail arrived with no seasons: stop waiting without publishing an error. */
    fun settleAwaitingDetailWithoutSeasons() {
        if (!waitingForDetail) return
        waitingForDetail = false
        pendingSeason = null
        pendingTrigger = null
        generation += 1
    }
}

/**
 * The one message for a season listing state. TV and phone both read this so
 * the empty copy cannot drift between the two surfaces.
 */
internal fun episodeListingMessageRes(state: EpisodeListingState?): Int = when (state) {
    EpisodeListingState.READ_PARKED -> R.string.detail_episodes_read_paused
    EpisodeListingState.NEGATIVE_CACHE -> R.string.detail_episodes_try_again_shortly
    EpisodeListingState.ZERO_NAMED,
    EpisodeListingState.SYNTHETIC_EMPTY,
    EpisodeListingState.ANSWERED -> R.string.detail_no_episodes_found_for_this_season
    EpisodeListingState.MISSING_TMDB_DETAIL,
    EpisodeListingState.FAILED -> R.string.detail_couldnt_load_episodes
    EpisodeListingState.REQUESTED,
    null -> R.string.detail_loading_episodes
}

/**
 * The single error-string producer for TV and phone.
 *
 * The screen prints this string alone. It never prepends "Couldn't load
 * episodes" to an error that already says it, which is what produced the
 * duplicated toast/title text.
 */
internal fun episodeErrorText(base: String, reason: String?): String {
    val cleaned = reason?.trim()?.takeIf { it.isNotBlank() && it != base }
    return if (cleaned == null) base else "$base: $cleaned"
}

/** One paste line naming everything needed to diagnose an empty episode row. */
internal fun episodeListingDiagnosticLine(
    state: EpisodeListingState?,
    season: Int?,
    trigger: EpisodeLoadTrigger?,
    loadedSeason: Int?,
    effectiveSeason: Int?,
    count: Int
): String {
    fun part(value: Any?): String = value?.toString()?.takeIf { it.isNotBlank() } ?: "-"
    return "episodes shape=${state?.traceName ?: "none"} " +
        "season=${part(season)} " +
        "trigger=${trigger?.traceName ?: "none"} " +
        "loadedSeason=${part(loadedSeason)} " +
        "effective=${part(effectiveSeason)} " +
        "count=$count"
}
