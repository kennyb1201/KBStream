package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.R

/**
 * Appearance Batch C (Night Mode proof): the pure decisions behind the audio
 * Night Mode strength, the proof line both engines put in INFO and diagnostics,
 * and the separate visual-night toggle.
 *
 * Night Mode itself is audio-only dynamic-range compression. The visual half is
 * an independent, default-off setting ([visualNightActive]) and never couples to
 * the audio toggle. Keeping these rules Android-free lets the JVM contracts pin
 * the strength curves, the honest proof strings and the schedule/bypass rules.
 */
internal enum class NightStrength(
    val stored: String,
    val labelRes: Int,
    val proofLabel: String,
    val thresholdDb: Float,
    val ratio: Float,
    val kneeDb: Float,
    val attackMs: Float,
    val releaseMs: Float,
    val makeupDb: Float,
    val peakCeiling: Float,
    val mpvMaxGain: Float
) {
    GENTLE(
        stored = "gentle",
        labelRes = R.string.settings_night_strength_gentle,
        proofLabel = "Gentle",
        thresholdDb = -12f,
        ratio = 2f,
        kneeDb = 6f,
        attackMs = 10f,
        releaseMs = 250f,
        makeupDb = 3f,
        peakCeiling = 0.97f,
        mpvMaxGain = 1.4f
    ),
    STANDARD(
        stored = "standard",
        labelRes = R.string.settings_night_strength_standard,
        proofLabel = "Standard",
        thresholdDb = -18f,
        ratio = 3f,
        kneeDb = 6f,
        attackMs = 8f,
        releaseMs = 250f,
        makeupDb = 6f,
        peakCeiling = 0.97f,
        mpvMaxGain = 2f
    ),
    STRONG(
        stored = "strong",
        labelRes = R.string.settings_night_strength_strong,
        proofLabel = "Strong",
        thresholdDb = -24f,
        ratio = 6f,
        kneeDb = 4f,
        attackMs = 6f,
        releaseMs = 220f,
        makeupDb = 9f,
        peakCeiling = 0.97f,
        mpvMaxGain = 3f
    );

    companion object {
        val DEFAULT = STANDARD

        fun fromStored(raw: String?): NightStrength =
            entries.firstOrNull { it.stored == raw?.trim()?.lowercase() } ?: DEFAULT
    }
}

internal object NightModeRules {

    /** Which engine actually carries the session, for the INFO/diagnostics proof. */
    enum class Engine(val label: String) {
        EXO("Exo compressor"),
        MPV("MPV dynaudnorm"),
        EXTERNAL("external player")
    }

    /**
     * The exact filter string for one strength. Standard is byte-identical to
     * the shipped filter (and [MpvAudioChains.NIGHT_MODE_FILTER]).
     */
    fun mpvNightFilter(strength: NightStrength): String {
        val gain = if (strength.mpvMaxGain == strength.mpvMaxGain.toInt().toFloat()) {
            strength.mpvMaxGain.toInt().toString()
        } else {
            strength.mpvMaxGain.toString()
        }
        return "dynaudnorm=framelen=150:maxgain=$gain:peak=0.95"
    }

    /**
     * C2: one proof line for INFO and the diagnostics paste. It always names
     * on/off, strength and the path actually taken, so a bypassed session never
     * reads as a bare "ON".
     */
    fun audioProofLine(
        engine: Engine,
        enabled: Boolean,
        strength: NightStrength,
        passthrough: Boolean = false,
        bypassReason: String? = null,
        external: Boolean = false,
        cast: Boolean = false,
        liveDeferred: Boolean = false
    ): String {
        val prefix = "Night: ${if (enabled) "on" else "off"} · Strength ${strength.proofLabel} · "
        if (!enabled) return prefix + "off"
        if (external || engine == Engine.EXTERNAL) {
            val why = bypassReason?.takeIf { it.isNotBlank() } ?: "external player"
            return prefix + "bypassed-external ($why)"
        }
        if (cast) {
            val why = bypassReason?.takeIf { it.isNotBlank() } ?: "cast"
            return prefix + "bypassed-external ($why)"
        }
        if (liveDeferred) {
            return prefix + "bypassed-passthrough (decode pending next channel)"
        }
        if (passthrough) {
            val why = bypassReason?.takeIf { it.isNotBlank() } ?: "passthrough path"
            return prefix + "bypassed-passthrough ($why)"
        }
        return prefix + when (engine) {
            Engine.EXO -> "Exo compressor engaged"
            Engine.MPV -> "MPV dynaudnorm engaged"
            Engine.EXTERNAL -> "bypassed-external (external player)"
        }
    }

    /** C3: does turning audio Night Mode off hand passthrough back? */
    fun passthroughReturning(outputMode: Int, tuningNeutral: Boolean): Boolean = when (outputMode) {
        PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH -> true
        PlayerAudioTuning.AUDIO_OUTPUT_AUTO -> tuningNeutral
        else -> false
    }

    /** C6: the visual-night schedule test, with overnight wrap-around. */
    fun inVisualNightSchedule(
        nowMinutes: Int,
        startMinutes: Int,
        endMinutes: Int
    ): Boolean {
        val now = normalizeMinutes(nowMinutes)
        val start = normalizeMinutes(startMinutes)
        val end = normalizeMinutes(endMinutes)
        if (start == end) return true // an empty range means all day
        return if (start < end) {
            now in start until end
        } else {
            now >= start || now < end
        }
    }

    /**
     * C6: visual night is independent of audio Night Mode and is bypassed for
     * external players and cast sessions (named in the copy).
     */
    fun visualNightActive(
        enabled: Boolean,
        nowMinutes: Int,
        startMinutes: Int,
        endMinutes: Int,
        external: Boolean = false,
        cast: Boolean = false
    ): Boolean = enabled &&
        !external &&
        !cast &&
        inVisualNightSchedule(nowMinutes, startMinutes, endMinutes)

    /** Dim overlay opacity, 0 when inactive; [dimPercent] is 0..60. */
    fun visualNightAlpha(active: Boolean, dimPercent: Int): Float =
        if (active) dimPercent.coerceIn(0, 60) / 100f else 0f

    /** Warmth fraction, 0 when inactive; [warmthPercent] is 0..100. */
    fun visualNightWarmth(active: Boolean, warmthPercent: Int): Float =
        if (active) warmthPercent.coerceIn(0, 100) / 100f else 0f

    /**
     * Combined dim + warmth plate colour painted over the video surface. Alpha
     * covers the requested dim plus the warm tint, and the RGB moves toward a
     * soft amber as warmth rises. Inactive is fully transparent.
     */
    fun visualNightOverlayColor(active: Boolean, dimPercent: Int, warmthPercent: Int): Int {
        if (!active) return 0x00000000
        val dim = dimPercent.coerceIn(0, 60) / 100f
        val warmth = warmthPercent.coerceIn(0, 100) / 100f
        val alpha = (dim + warmth * 0.12f).coerceIn(0f, 0.7f)
        val r = 255
        val g = (255f - warmth * 95f).toInt().coerceIn(0, 255)
        val b = (255f - warmth * 155f).toInt().coerceIn(0, 255)
        return (alpha * 255f).toInt().coerceIn(0, 255).shl(24) or (r shl 16) or (g shl 8) or b
    }

    /** Minutes since local midnight for a wall-clock time. */
    fun minutesOfDay(hour: Int, minute: Int): Int =
        normalizeMinutes(hour * 60 + minute)

    private fun normalizeMinutes(value: Int): Int = ((value % 1440) + 1440) % 1440
}
