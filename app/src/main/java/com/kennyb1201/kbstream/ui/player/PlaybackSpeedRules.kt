package com.kennyb1201.kbstream.ui.player

import android.content.Context
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppLanguage

/**
 * Batch F3: one speed door shape for both engines, with a live-edge label.
 *
 * ExoPlayer and MPV read the same option list. On live content changing speed
 * moves the live edge (the player drifts behind or catches up to the stream),
 * so that consequence is named on both the pills and the picker instead of
 * letting playback speed silently separate from the edge.
 */
internal object PlaybackSpeedRules {

    val OPTIONS: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    /** Plain speed label, e.g. "1.5x". */
    fun speedText(speed: Float): String = "${trim(speed)}x"

    /** Label shown in a picker or pill; on live content it names the edge effect. */
    fun optionLabel(context: Context, speed: Float, live: Boolean): String {
        val base = speedText(speed)
        if (!live) return base
        return AppLanguage.localizedContext(context).getString(
            R.string.player_speed_live_label,
            base
        )
    }

    /** Caption under the speed row when live playback is active. */
    fun liveNote(context: Context): String =
        AppLanguage.localizedContext(context).getString(R.string.player_speed_live_note)

    private fun trim(speed: Float): String =
        if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()
}
