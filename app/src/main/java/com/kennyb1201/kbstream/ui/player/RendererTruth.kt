package com.kennyb1201.kbstream.ui.player

/**
 * Batch E2: what the INFO panel reports about the ACTUAL renderers, never the
 * stored preference.
 *
 * Pure so the decision table (hardware MediaCodec, FFmpeg software, P5 raw-plane
 * and tunnel engaged/skipped with its reason) can be pinned by JVM tests; the
 * activity supplies the renderer facts read off the live ExoPlayer.
 */
internal object RendererTruth {

    enum class VideoKind {
        P5_PLANE,
        MEDIACODEC_HARDWARE,
        MEDIACODEC_SOFTWARE,
        FFMPEG_SOFTWARE,
        UNKNOWN
    }

    enum class AudioKind {
        MEDIACODEC_HARDWARE,
        FFMPEG_SOFTWARE,
        UNKNOWN
    }

    enum class TunnelSkipReason {
        AFR,
        FFMPEG,
        LIVE,
        TUNING
    }

    data class RendererFacts(
        val p5PlanePresent: Boolean = false,
        val ffmpegVideoPresent: Boolean = false,
        val ffmpegAudioPresent: Boolean = false,
        val platformVideoDecoderPresent: Boolean? = null,
        val platformVideoDecoderHardware: Boolean? = null,
        val platformVideoDecoderName: String? = null,
        val audioMime: String? = null,
        val platformAudioDecoderPresent: Boolean? = null
    )

    /**
     * The video renderer actually handling the selected track. P5 raw-plane
     * wins when its renderer is in the list for this session; otherwise
     * MediaCodec handles every format the platform has a decoder for and the
     * FFmpeg video renderer catches the rest.
     */
    fun videoKind(facts: RendererFacts): VideoKind = when {
        facts.p5PlanePresent -> VideoKind.P5_PLANE
        facts.platformVideoDecoderPresent == true ->
            if (facts.platformVideoDecoderHardware == true) {
                VideoKind.MEDIACODEC_HARDWARE
            } else {
                VideoKind.MEDIACODEC_SOFTWARE
            }
        facts.platformVideoDecoderPresent == false && facts.ffmpegVideoPresent ->
            VideoKind.FFMPEG_SOFTWARE
        else -> VideoKind.UNKNOWN
    }

    /**
     * The audio renderer actually handling the selected track. Device-first is
     * the shipped policy: a platform decoder takes every format it claims, and
     * only the formats it does not claim reach the bundled FFmpeg renderer.
     */
    fun audioKind(facts: RendererFacts): AudioKind = when {
        facts.audioMime.isNullOrBlank() -> AudioKind.UNKNOWN
        facts.platformAudioDecoderPresent == true -> AudioKind.MEDIACODEC_HARDWARE
        facts.ffmpegAudioPresent && facts.platformAudioDecoderPresent == false ->
            AudioKind.FFMPEG_SOFTWARE
        else -> AudioKind.UNKNOWN
    }

    /**
     * Why this session's tunnel was skipped, or null when it can engage. Live
     * channels, FFmpeg-preferred audio, AFR and active audio tuning each close
     * the tunnel for their own documented reason.
     */
    fun tunnelSkipReason(
        enabled: Boolean,
        live: Boolean,
        tuningActive: Boolean,
        frameRateMatchActive: Boolean,
        ffmpegAudioPreferred: Boolean
    ): TunnelSkipReason? {
        if (!enabled) return null
        return when {
            live -> TunnelSkipReason.LIVE
            ffmpegAudioPreferred -> TunnelSkipReason.FFMPEG
            frameRateMatchActive -> TunnelSkipReason.AFR
            tuningActive -> TunnelSkipReason.TUNING
            else -> null
        }
    }

    fun tunneledEngaged(enabled: Boolean, skipReason: TunnelSkipReason?): Boolean =
        enabled && skipReason == null

    /** The actual decoder row: the renderer that is drawing the selected video track. */
    fun decoderLine(kind: VideoKind, platformDecoderName: String?): String? = when (kind) {
        VideoKind.P5_PLANE -> "Decoder: P5 raw-plane decoder (hardware)"
        VideoKind.MEDIACODEC_HARDWARE,
        VideoKind.MEDIACODEC_SOFTWARE -> {
            val name = platformDecoderName?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val tag = if (kind == VideoKind.MEDIACODEC_HARDWARE) "hardware" else "software"
            "Decoder: $name ($tag)"
        }
        VideoKind.FFMPEG_SOFTWARE -> "Decoder: FFmpeg software (libavcodec)"
        VideoKind.UNKNOWN -> null
    }
}
