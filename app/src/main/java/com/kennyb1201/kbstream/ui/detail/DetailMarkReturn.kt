package com.kennyb1201.kbstream.ui.detail

import androidx.compose.ui.input.key.Key

/**
 * How long a mark-return suppression may stay armed while watched/resume state
 * keeps republishing. The release is bounded so a missed collector or a tracker
 * answer that never lands cannot leave episode steering muted forever.
 */
internal const val DETAIL_MARK_RETURN_TIMEOUT_MS = 2_500L

/** Quiet time after the last watched/resume emission before a mark return settles. */
internal const val DETAIL_MARK_SETTLE_QUIET_MS = 350L

internal enum class DetailMarkReturnKind { EPISODE, SEASON_CHIP }

internal enum class DetailMarkReturnReleaseReason(val trace: String) {
    SETTLED("settled"),
    TIMEOUT("timeout"),
    USER_INPUT("user-input")
}

/**
 * The pressed identity a mark action must return to after watched/resume
 * state settles. [noSteer] is the TalkBack semantics path: it suppresses
 * steering while it is pending but never scrolls, changes season or moves
 * accessibility focus when it is released.
 */
internal data class DetailMarkReturn(
    val kind: DetailMarkReturnKind,
    val season: Int,
    val episode: Int? = null,
    val streamId: String? = null,
    val noSteer: Boolean = false,
    val startedAtMs: Long = System.currentTimeMillis()
) {
    fun pinnedTrace(): String =
        "season=$season episode=${episode ?: -1}" +
            if (noSteer) " no-steer=true" else ""
}

internal fun detailMarkReturnReleaseReason(
    elapsedMs: Long,
    quietWaitMs: Long
): DetailMarkReturnReleaseReason =
    if (elapsedMs + quietWaitMs >= DETAIL_MARK_RETURN_TIMEOUT_MS) {
        DetailMarkReturnReleaseReason.TIMEOUT
    } else {
        DetailMarkReturnReleaseReason.SETTLED
    }

/** D-pad/select input during a pending mark return cancels the return immediately. */
internal fun isDetailMarkCancelKey(key: Key): Boolean =
    key == Key.DirectionUp ||
        key == Key.DirectionDown ||
        key == Key.DirectionLeft ||
        key == Key.DirectionRight ||
        key == Key.DirectionCenter ||
        key == Key.Enter ||
        key == Key.NumPadEnter
