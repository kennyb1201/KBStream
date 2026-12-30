package com.kennyb1201.kbstream.ui.player

import android.content.Context
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AudioDefaults
import kotlin.math.pow

/**
 * Live audio tuning shared by the settings screen, the in-player panel and the
 * processor that runs inside the audio sink.
 *
 * The values are plain `@Volatile` fields, read per sample by
 * [AudioDownmixProcessor] on the audio thread: changing a knob takes effect on
 * the next buffer — no player rebuild, no gap in playback. That is the whole
 * reason the state lives here instead of being baked into the processor when the
 * sink is built (a processor that is constructed with fixed settings cannot be
 * re-tuned without tearing the player down, which a TV app must never do while
 * a viewer is dragging a pill).
 *
 * Two sources write here:
 *  - the global settings (**Settings → Video & Audio**), and
 *  - the per-file override in the player's own panel, which the activity resolves
 *    against the global value when a session starts (see [PlayerTrackBridge]).
 */
internal object PlayerAudioTuning {

    // The stored encodings live in the data layer (data.settings.AudioDefaults)
    // so the settings store can read them without importing this UI package.
    // Aliased here rather than redeclared: one definition, and every call site
    // on both sides of the app keeps reading `PlayerAudioTuning.X`.

    /** 0 = leave the layout alone, 2 = stereo, 6 = 5.1. */
    const val DOWNMIX_AUTO = AudioDefaults.DOWNMIX_AUTO
    const val DOWNMIX_STEREO = AudioDefaults.DOWNMIX_STEREO
    const val DOWNMIX_SURROUND = AudioDefaults.DOWNMIX_SURROUND

    /**
     * Every option list the UI shows lives here, so the settings screen and the
     * player panel cannot drift apart.
     *
     * "Auto" folds down only as far as this device's output needs (see
     * [deviceMaxChannels]): stereo on a TV's own speakers, 5.1 kept on an AVR,
     * and 7.1 trimmed to 5.1 either way — always with the center lift, which is
     * the part leaving the layout to the device could never give us.
     */
    val DOWNMIX_OPTIONS: List<Pair<String, Int>> =
        listOf(
            "Auto" to DOWNMIX_AUTO,
            "Stereo" to DOWNMIX_STEREO,
            "5.1" to DOWNMIX_SURROUND
        )

    /**
     * Decode-vs-passthrough: whose decoder runs the original audio.
     *
     * The sink hands a surround bitstream straight to a receiver when the
     * output advertises it (HDMI/ARC), which is the right thing for someone
     * whose AVR wants to decode AC-3/DTS itself - but it is also a bypass:
     * passthrough never reaches the app's own PCM chain, so [downmixTarget],
     * [dialogueBoost] and [volumeBoostDb] are silently ignored for that track.
     * This preference decides which of the two the viewer wants.
     */
    const val AUDIO_OUTPUT_AUTO = AudioDefaults.AUDIO_OUTPUT_AUTO

    /** Always bitstream the original format; the receiver decodes it. */
    const val AUDIO_OUTPUT_PASSTHROUGH = AudioDefaults.AUDIO_OUTPUT_PASSTHROUGH

    /** Always decode to PCM, so the app's processing always applies. */
    const val AUDIO_OUTPUT_DECODE = AudioDefaults.AUDIO_OUTPUT_DECODE

    /** Every option the UI shows, in one place so screens cannot drift. */
    val AUDIO_OUTPUT_OPTIONS: List<Pair<String, Int>> =
        listOf(
            "Auto" to AUDIO_OUTPUT_AUTO,
            "Passthrough" to AUDIO_OUTPUT_PASSTHROUGH,
            "Decode" to AUDIO_OUTPUT_DECODE
        )

    /**
     * Whether [AudioDownmixProcessor]'s input must be PCM for this output mode.
     *
     * Explicit Decode always, and Auto exactly when the tuning is doing
     * something ([isNeutral] false) - because that is the only case where
     * bitstreaming would silently discard a change the viewer asked for. With
     * the tuning at its defaults, Auto leaves the device to passthrough as it
     * always did, so nothing changes for the common case.
     *
     * Explicit Passthrough still wins over the ordinary knobs (a viewer who
     * said "bitstream everything" keeps it when they lift dialogue), but NOT
     * over [nightMode]: the compressor cannot ride a bitstream at all, so
     * Night Mode decoding is the one thing that mode cannot be combined with -
     * which is exactly what its Settings description says, and the alternative
     * (a toggle that changes a number and nothing audible) is the silent no-op
     * this app refuses to ship.
     */
    fun requiresDecode(outputMode: Int): Boolean = when {
        nightMode -> true
        outputMode == AUDIO_OUTPUT_DECODE -> true
        outputMode == AUDIO_OUTPUT_PASSTHROUGH -> false
        else -> !isNeutral
    }

    /** Explicit Passthrough with Night off is a disclosed bypass of ordinary tuning. */
    fun isPassthroughBypassed(outputMode: Int, nightMode: Boolean = this.nightMode): Boolean =
        outputMode == AUDIO_OUTPUT_PASSTHROUGH && !nightMode

    /**
     * The top of the dialogue-boost scale. Every step is the same gain the
     * three-step scale always used ([centerGain], [midGain]), so a level a
     * viewer is already on still sounds exactly as it did - the extra steps are
     * only more room above it.
     *
     * 4 is where the scale stops on purpose: the lift is not a limiter, and
     * [AudioDownmixProcessor] trims the surrounds by 0.2 per level to pay for
     * it, which would reach zero (surrounds gone rather than lowered) at 5.
     */
    const val DIALOGUE_MAX = AudioDefaults.DIALOGUE_MAX

    /**
     * What a dialogue-boost level reads as, everywhere it is shown: the global
     * row, both players' panels and the INFO screen. -1 is the players' "follow
     * the global setting" override, which the panels offer as the bottom step.
     */
    fun dialogueLevelText(level: Int): String = when {
        level < 0 -> "Global"
        level == 0 -> "Off"
        else -> "$level of $DIALOGUE_MAX"
    }

    /** Localized form of [dialogueLevelText] for the player panels. */
    fun dialogueLevelText(context: Context, level: Int): String = when {
        level < 0 -> context.getString(R.string.player_global)
        level == 0 -> context.getString(R.string.player_toggle_off)
        else -> context.getString(R.string.player_dialogue_level_of, level, DIALOGUE_MAX)
    }

    /** Localized audio-output pills for the player panels and Settings. */
    fun audioOutputOptions(context: Context): List<Pair<String, Int>> =
        listOf(
            context.getString(R.string.player_audio_output_auto) to AUDIO_OUTPUT_AUTO,
            context.getString(R.string.player_audio_output_passthrough) to AUDIO_OUTPUT_PASSTHROUGH,
            context.getString(R.string.player_audio_output_decode) to AUDIO_OUTPUT_DECODE
        )

    /** Localized downmix pills for the player panels. */
    fun downmixOptions(context: Context): List<Pair<String, Int>> =
        listOf(
            context.getString(R.string.player_buffer_auto) to DOWNMIX_AUTO,
            context.getString(R.string.player_downmix_stereo) to DOWNMIX_STEREO,
            "5.1" to DOWNMIX_SURROUND
        )

    /** Localized volume-boost pills for the player panels. */
    fun volumeOptions(context: Context): List<Pair<String, Int>> =
        VOLUME_OPTIONS.map { (label, db) ->
            (if (db == 0) context.getString(R.string.player_toggle_off) else label) to db
        }

    /**
     * The level one press of a stepper's pad lands on.
     *
     * While the title is still on "Global" (-1) the step starts from the level
     * the global setting is actually on, so + is louder and - is quieter than
     * what is playing now instead of dropping the viewer to Off on the first
     * press - the thing a stepper whose bottom step is Global would otherwise
     * do. Stepping down past Off (0) lands back on Global, so the override can
     * always be handed back to Settings.
     */
    fun stepDialogueLevel(current: Int, globalLevel: Int, delta: Int): Int {
        val from = if (current >= 0) current else globalLevel
        return (from + delta).coerceIn(-1, DIALOGUE_MAX)
    }

    /** Extra output gain in dB, applied ahead of the limiter. */
    val VOLUME_OPTIONS: List<Pair<String, Int>> =
        listOf(
            "Off" to 0,
            "+3" to 3,
            "+6" to 6,
            "+9" to 9,
            "+12" to 12,
            "+15" to 15
        )

    /** Output layout the sink should carry. */
    @Volatile
    var downmixTarget: Int = DOWNMIX_AUTO

    /**
     * How many channels this device's audio output can actually carry — what
     * "Auto" folds down to (see [AudioDownmix.desiredOutputChannels]). Written
     * once per player build from the sink's own audio capabilities, and 2 until
     * then.
     *
     * 2 is the deliberate default rather than the platform's optimistic "10":
     * a TV's own speakers are this app's audience, and the mistake on the other
     * side (keeping 5.1 on a stereo output) is the one that leaves dialogue
     * under the score — the thing this feature exists to fix. Anyone with six
     * real channels says so with the 5.1 pill.
     */
    @Volatile
    var deviceMaxChannels: Int = 2

    /** Dialogue / center-channel lift. */
    @Volatile
    var dialogueBoost: Int = 0

    /** Overall gain in dB (0-15) for content that is simply mixed too quiet. */
    @Volatile
    var volumeBoostDb: Int = 0

    /**
     * Night Mode: ride the gain against the signal level (compress the dynamic
     * range), so whispers and dialogue under score come up while explosions are
     * held down at the same TV volume.
     *
     * Global rather than per-title (v1): the Settings row and both players'
     * panels write this one pref, and it syncs - see
     * [com.kennyb1201.kbstream.data.settings.AppPreferences.getAudioNightMode].
     *
     * Read by [AudioDownmixProcessor] per buffer on the Exo engine, and by
     * [MpvAudioChains.audioFilterSpec] when MPV's `af` chain is (re)issued.
     */
    @Volatile
    var nightMode: Boolean = false

    /**
     * Night Mode strength (C5): Gentle / Standard / Strong. Standard is the
     * original curve. Per-profile synced through AppPreferences.
     */
    @Volatile
    var nightStrength: NightStrength = NightStrength.DEFAULT

    /** Separate visual-night switch for diagnostics/info (never coupled to audio). */
    @Volatile
    var visualNightEnabled: Boolean = false

    /**
     * Center-channel gain for a 5.1/7.1 downmix. 0.7071 is the standard ITU
     * coefficient (center at the same perceived level as a front channel);
     * the boost multiplies on top of it, and the center channel is where
     * dialogue lives in every film/TV mix.
     *
     * Applies to a fold only: a stream that is not being folded keeps this as a
     * *balance* instead — see [inPlaceCenterGain].
     */
    val centerGain: Float
        get() = CENTER_BASE * (1f + 0.5f * dialogueBoost)

    /**
     * Center-channel gain for a stream that keeps its layout (Downmix = Auto),
     * i.e. the one the device folds itself. 1.0 at Off, so the default state is
     * the untouched mix, and the same step as [midGain] — the phantom-center lift
     * an already-stereo track gets — so the two halves of the dialogue boost feel
     * alike.
     */
    val inPlaceCenterGain: Float
        get() = 1f + 0.35f * dialogueBoost

    /**
     * Mid-channel lift for STEREO sources. A 2.0 track has no center channel:
     * dialogue sits in the phantom center, which is exactly the "mid" component
     * (L+R)/2 while music beds and wide effects sit in the "side" (L-R)/2. So
     * lifting mid raises voices without dragging up the whole mix.
     */
    val midGain: Float
        get() = 1f + 0.35f * dialogueBoost

    /** Linear gain for [volumeBoostDb]. */
    val linearGain: Float
        get() =
            if (volumeBoostDb <= 0) {
                1f
            } else {
                10f.pow(volumeBoostDb / 20f)
            }

    /** True when every knob is at its default: the processor becomes a pass-through. */
    val isNeutral: Boolean
        get() = downmixTarget == DOWNMIX_AUTO &&
            dialogueBoost == 0 &&
            volumeBoostDb == 0 &&
            !nightMode

    /** Applies values resolved from the global defaults plus any per-file override. */
    fun apply(
        downmixTarget: Int,
        dialogueBoost: Int,
        volumeBoostDb: Int,
        nightMode: Boolean = false,
        nightStrength: NightStrength = NightStrength.DEFAULT
    ) {
        this.downmixTarget = downmixTarget
        this.dialogueBoost = dialogueBoost
        this.volumeBoostDb = volumeBoostDb
        this.nightMode = nightMode
        this.nightStrength = nightStrength
    }

    /** Standard ITU-R BS.775 center coefficient (1/sqrt(2)). */
    const val CENTER_BASE = 0.7071f

    /** Surround coefficient, from the same standard. */
    const val SURROUND_BASE = 0.7071f

    /** LFE coefficient — matches the platform's own downmix so bass is unchanged. */
    const val LFE_BASE = 0.5f
}
