package com.kennyb1201.kbstream.ui.player

/**
 * Batch B: the one owner of the audio-path truth both engines report and act on.
 *
 * Kept pure so the decision table - Auto neutral passthrough, Auto tuning decode,
 * explicit Passthrough bypass, Night forcing decode, and AAC never being called
 * passthrough - is pinned by JVM tests without a player or a TV.
 */
internal object AudioOutputRules {

    enum class Path { DECODE, PASSTHROUGH }

    fun outputModeLabel(mode: Int): String = when (mode) {
        PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH -> "Passthrough"
        PlayerAudioTuning.AUDIO_OUTPUT_DECODE -> "Decode (PCM)"
        else -> "Auto"
    }

    fun requiresDecode(outputMode: Int, tuningNeutral: Boolean, nightMode: Boolean): Boolean = when {
        nightMode -> true
        outputMode == PlayerAudioTuning.AUDIO_OUTPUT_DECODE -> true
        outputMode == PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH -> false
        else -> !tuningNeutral
    }

    /**
     * Whether the current audio codec/mime can actually be bitstreamed. AAC,
     * PCM, FLAC, Opus and MP2 are always decoded, so they must never be
     * described as passthrough material.
     */
    fun isBitstreamCapable(codecOrMime: String?): Boolean {
        val value = codecOrMime?.trim()?.lowercase().orEmpty()
        if (value.isEmpty()) return false
        val bare = value.substringAfter('/')
        return bare == "ac3" ||
            bare == "ac-3" ||
            bare == "eac3" ||
            bare == "e-ac3" ||
            bare.startsWith("eac3") ||
            bare == "dts" ||
            bare == "dts-hd" ||
            bare.startsWith("dts-hd") ||
            bare == "truehd" ||
            bare.startsWith("truehd")
    }

    /**
     * The path this SESSION is on, from the session's own facts: whether the
     * build decoded to PCM, whether hardware tunneling took it, and whether the
     * track can be bitstreamed at all. Never inferred from the stored pref.
     */
    fun path(
        outputMode: Int,
        decodedToPcm: Boolean,
        bitstreamCapable: Boolean,
        tunneled: Boolean = false
    ): Path = when {
        !bitstreamCapable -> Path.DECODE
        decodedToPcm -> Path.DECODE
        outputMode == PlayerAudioTuning.AUDIO_OUTPUT_DECODE -> Path.DECODE
        tunneled -> Path.PASSTHROUGH
        else -> Path.PASSTHROUGH
    }

    fun pathText(path: Path, liveDeferred: Boolean = false): String = when {
        liveDeferred -> "decode pending next channel"
        path == Path.DECODE -> "decode engaged"
        else -> "passthrough engaged"
    }

    /**
     * Explicit Passthrough is a disclosed policy bypass of the ordinary tuning
     * knobs; a passthrough path (Auto neutral or tunneling) bypasses them for
     * the same audible reason. Night Mode is never bypassed: it forces PCM.
     */
    fun tuningBypassReason(
        outputMode: Int,
        nightMode: Boolean,
        path: Path
    ): String? = when {
        outputMode == PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH && !nightMode ->
            "explicit Passthrough"
        path == Path.PASSTHROUGH -> "passthrough path"
        else -> null
    }

    fun tuningBypassed(outputMode: Int, nightMode: Boolean, path: Path): Boolean =
        tuningBypassReason(outputMode, nightMode, path) != null

    fun tuningStateText(outputMode: Int, nightMode: Boolean, path: Path): String =
        tuningBypassReason(outputMode, nightMode, path)
            ?.let { "bypassed ($it)" }
            ?: "engaged (PCM path)"

    fun downmixLabel(target: Int): String = when (target) {
        PlayerAudioTuning.DOWNMIX_STEREO -> "stereo"
        PlayerAudioTuning.DOWNMIX_SURROUND -> "5.1"
        else -> "auto"
    }

    fun tuningValues(
        downmixTarget: Int,
        dialogueBoost: Int,
        volumeBoostDb: Int,
        nightMode: Boolean
    ): String = buildString {
        append("downmix=").append(downmixLabel(downmixTarget))
        append(" · dialogue=").append(if (dialogueBoost == 0) "off" else dialogueBoost.toString())
        append(" · volume=").append(if (volumeBoostDb > 0) "+${volumeBoostDb}dB" else "off")
        append(" · night=").append(if (nightMode) "on" else "off")
    }

    fun tuningLine(
        outputMode: Int,
        nightMode: Boolean,
        path: Path,
        downmixTarget: Int,
        dialogueBoost: Int,
        volumeBoostDb: Int,
        liveDeferred: Boolean = false
    ): String {
        val state = if (liveDeferred) {
            "bypassed (decode pending next channel)"
        } else {
            tuningStateText(outputMode, nightMode, path)
        }
        return "Tuning: $state · " +
            tuningValues(downmixTarget, dialogueBoost, volumeBoostDb, nightMode)
    }

    /**
     * Restate at a decode-requirement edge, not on every knob press. A
     * tunneled session has to rebuild either way; a bitstream-capable track owes
     * a rebuild in both directions (decode needs PCM, neutral return hands the
     * bitstream back). A known decoded-format track (AAC) already reaches the
     * processors, so only restoring an eligible tunnel owes a rebuild.
     */
    fun shouldRestateAudioChain(
        decoding: Boolean,
        tunneled: Boolean,
        bitstreamCapable: Boolean,
        tunnelEligible: Boolean
    ): Boolean = tunneled ||
        bitstreamCapable ||
        (!decoding && tunnelEligible)
}
