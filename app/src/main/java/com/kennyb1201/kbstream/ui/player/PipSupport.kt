package com.kennyb1201.kbstream.ui.player

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import android.util.Rational
import androidx.core.content.ContextCompat
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.player.AspectRatioRules
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * Picture-in-picture, the way both player engines enter it.
 *
 * Shared because the guards are the feature — every one of them is a bug that
 * was reported and fixed once already:
 *
 *  - **Never while the activity is finishing or destroyed.** This is called
 *    from `onPause`, which also runs on the way out of a Back press or a
 *    teardown; on a TV, entering PiP there dumps the viewer to the launcher
 *    instead of back to the screen they came from.
 *  - **Never on Amazon devices.** Fire TV OS does not display PiP windows for
 *    third-party apps at all, so the entry is not a smaller window — it is the
 *    same launcher dump, on the platform most of this app's users run.
 *  - **Never against the setting.** Settings → Playback owns the switch; a
 *    viewer who turned PiP off wants a Home press to leave playback alone.
 *  - **Never during an engine handoff.** Starting the successor activity runs
 *    this activity's `onPause` while the old engine is still tearing down, so a
 *    Home-shaped pause at that instant put a PiP window around a player that was
 *    already stopped. Worse, PiP means `onStop` never runs, and the handoff's
 *    own teardown lives there (the MPV surface is released in `onStop` because
 *    libmpv holds the one-deep decoder the successor engine has to allocate),
 *    so the hand-back was skipped and the dead window floated over the new
 *    session. Callers pass their own latch: this helper has no way to read them.
 *    [handingOver] is that latch.
 *  - **Enter-only-when-playing.** A paused, buffering, ended or errored
 *    session stays on the screen it was on; the viewer's Home press leaves it
 *    alone (or follows the normal background rules) instead of trapping a
 *    frozen picture in the corner. Both engines pass their own playback state.
 *
 * What is deliberately *not* consulted is `FEATURE_PICTURE_IN_PICTURE`. A box
 * that lacks it returns false from the call below and nothing happens, so the
 * flag would only ever be able to take PiP away - from the cheap Android TV
 * boxes that do not declare it while still honoring a PiP window. Whether the
 * platform really shrinks the window is answered by `enterPictureInPictureMode`
 * itself, not by a manifest flag.
 */
internal fun enterPipMode(
    activity: Activity,
    handingOver: Boolean = false,
    /**
     * The playing video's own size in pixels, or zeros for an engine that does
     * not report one (MPV hands nothing over here). See [pipAspectRatio].
     */
    videoWidth: Int = 0,
    videoHeight: Int = 0,
    /** Enter only while playback is actually running (not paused/loading/ended/error). */
    playing: Boolean = false,
    /** Transport actions shown on the PiP window. */
    actions: List<RemoteAction> = emptyList(),
    /** The playing title shown on the PiP window. */
    title: String? = null,
    /** Current aspect mode index (Batch A); PiP honors forced ratios. */
    aspectIndex: Int = AspectRatioRules.MODE_FOLLOW_GLOBAL,
    /** Device-store default aspect, used when [aspectIndex] follows global. */
    defaultAspectIndex: Int = AspectRatioRules.MODE_FIT
): Boolean {
    if (activity.isFinishing || activity.isDestroyed) return false
    if (!playing) return false
    // See the class kdoc: an in-flight handoff gives the successor engine the
    // screen, and a PiP window here defeats the hand-back its `onStop` owes.
    if (handingOver) return false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    if (Build.MANUFACTURER.equals("Amazon", ignoreCase = true)) return false
    if (!AppPreferences.getEnablePip(activity)) return false
    return runCatching {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(
                pipAspectRatio(
                    videoWidth,
                    videoHeight,
                    aspectIndex,
                    defaultAspectIndex
                )
            )
        if (actions.isNotEmpty()) builder.setActions(actions)
        if (!title.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            builder.setTitle(title)
        }
        activity.enterPictureInPictureMode(builder.build())
    }.onFailure { error ->
        // A convenience surface, never a reason for playback to fail: the
        // picture stays on screen and the press is simply a no-op.
        Log.w(PIP_TAG, "PiP failed", error)
    }.isSuccess
}

/** The log tag every engine's PiP failures land under. */
internal const val PIP_TAG = "PLAYER_PIP"

/** Broadcast actions the PiP transport buttons send back to the player. */
internal const val PIP_ACTION_PLAY_PAUSE = "com.kennyb1201.kbstream.pip.PLAY_PAUSE"
internal const val PIP_ACTION_NEXT = "com.kennyb1201.kbstream.pip.NEXT"
internal const val PIP_ACTION_SKIP_INTRO = "com.kennyb1201.kbstream.pip.SKIP_INTRO"
internal const val PIP_ACTION_SEEK_BACK = "com.kennyb1201.kbstream.pip.SEEK_BACK"
internal const val PIP_ACTION_SEEK_FORWARD = "com.kennyb1201.kbstream.pip.SEEK_FORWARD"
internal const val PIP_SEEK_STEP_MS = 10_000L

/**
 * Builds the PiP transport row: play/pause, next episode (when one is
 * available), skip intro (only while the skip prompt is up) and ±10s seek.
 * Every Action is a broadcast to this package; the player owns what it means.
 */
internal fun pipRemoteActions(
    context: Context,
    playing: Boolean,
    nextAvailable: Boolean,
    skipIntroAvailable: Boolean,
    /** D5: the active segment kind's label; never hardcoded "Skip intro". */
    skipLabel: String? = null
): List<RemoteAction> {
    val actions = mutableListOf<RemoteAction>()
    actions += pipAction(
        context,
        if (playing) PIP_ACTION_PLAY_PAUSE else PIP_ACTION_PLAY_PAUSE,
        context.getString(
            if (playing) R.string.player_pip_action_pause else R.string.player_pip_action_play
        ),
        if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
        1
    )
    if (nextAvailable) {
        actions += pipAction(
            context,
            PIP_ACTION_NEXT,
            context.getString(R.string.player_pip_action_next_episode),
            android.R.drawable.ic_media_next,
            2
        )
    }
    if (skipIntroAvailable) {
        val label = skipLabel?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.player_pip_action_skip)
        actions += pipAction(
            context,
            PIP_ACTION_SKIP_INTRO,
            label,
            android.R.drawable.ic_media_ff,
            3
        )
    }
    actions += pipAction(
        context,
        PIP_ACTION_SEEK_BACK,
        context.getString(R.string.player_pip_action_rewind_10),
        android.R.drawable.ic_media_rew,
        4
    )
    actions += pipAction(
        context,
        PIP_ACTION_SEEK_FORWARD,
        context.getString(R.string.player_pip_action_forward_10),
        android.R.drawable.ic_media_ff,
        5
    )
    return actions
}

private fun pipAction(
    context: Context,
    action: String,
    label: String,
    iconRes: Int,
    requestCode: Int
): RemoteAction {
    val intent = Intent(action).setPackage(context.packageName)
    val pending = PendingIntent.getBroadcast(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    return RemoteAction(
        Icon.createWithResource(context, iconRes),
        label,
        label,
        pending
    )
}

/** Registers the in-process receiver for the PiP transport broadcasts. */
internal fun registerPipActionReceiver(
    context: Context,
    onAction: (String) -> Unit
): BroadcastReceiver {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.action?.let(onAction)
        }
    }
    val filter = IntentFilter().apply {
        addAction(PIP_ACTION_PLAY_PAUSE)
        addAction(PIP_ACTION_NEXT)
        addAction(PIP_ACTION_SKIP_INTRO)
        addAction(PIP_ACTION_SEEK_BACK)
        addAction(PIP_ACTION_SEEK_FORWARD)
    }
    ContextCompat.registerReceiver(
        context,
        receiver,
        filter,
        ContextCompat.RECEIVER_NOT_EXPORTED
    )
    return receiver
}

/** Android rejects a PiP window wider than 2.39:1 or taller than 1:2.39. */
private const val PIP_MAX_RATIO = 2.39
private const val PIP_MIN_RATIO = 1.0 / PIP_MAX_RATIO

/**
 * The PiP window's shape: the video's own (m7).
 *
 * It was hardcoded 16:9, so a 4:3 title got a wide window with pillarboxing
 * inside it and a 21:9 title got a short one - the window never matched the
 * picture it was showing. The platform's own limits are applied here rather than
 * left to `setAspectRatio`, which THROWS outside them: an ultra-wide letterboxed
 * film is clamped to 2.39:1, which is the widest window Android will draw
 * anyway. Zeros - an engine with no reported size, or audio-only - keep 16:9,
 * exactly the behavior every call had before.
 */
internal fun pipAspectRatio(
    videoWidth: Int,
    videoHeight: Int,
    aspectIndex: Int = AspectRatioRules.MODE_FOLLOW_GLOBAL,
    defaultAspectIndex: Int = AspectRatioRules.MODE_FIT
): Rational {
    val resolved = if (aspectIndex == AspectRatioRules.MODE_FOLLOW_GLOBAL) {
        defaultAspectIndex
    } else {
        aspectIndex
    }
    val forced = AspectRatioRules.forcedAspect(resolved)
    if (forced != null) {
        return when (resolved) {
            AspectRatioRules.MODE_FORCE_16_9 -> Rational(16, 9)
            else -> Rational(4, 3)
        }
    }
    if (videoWidth <= 0 || videoHeight <= 0) return Rational(16, 9)
    val ratio = videoWidth.toDouble() / videoHeight.toDouble()
    return when {
        ratio <= PIP_MIN_RATIO -> Rational(100, 239)
        ratio >= PIP_MAX_RATIO -> Rational(239, 100)
        else -> Rational(videoWidth, videoHeight)
    }
}
