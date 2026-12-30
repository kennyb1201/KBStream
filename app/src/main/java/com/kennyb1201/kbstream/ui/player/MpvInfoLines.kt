package com.kennyb1201.kbstream.ui.player

import java.net.URLDecoder
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The MPV engine's INFO panel, as text: every row the main player's panel
 * carries, built from one [MpvPlayerView.FileReport] instead of an ExoPlayer
 * track list.
 *
 * Why this is a separate, pure object rather than a build method on the
 * activity: the panel's whole value is that a viewer can put the two engines'
 * readouts side by side for the same file, and the numbers in it come from two
 * completely different sources (ExoPlayer's `Format`s versus mpv's own
 * properties). Keeping the mapping from "what mpv says" to "what the row reads"
 * here means that mapping is unit-tested - a `null` width, an audio-only
 * stream, a 6-channel track, an HDR10 file - on a plain JVM, without a device,
 * a socket or an mpv instance. The activity is then only wiring.
 *
 * Two conventions are deliberate and are pinned by [MpvInfoLinesTest]:
 *
 *  - No row is ever blank. mpv reports nothing at all for the properties of a
 *    stream that does not have that component (an audio-only file has no
 *    `video-format`), and a readout that says "Codec: null" or "Resolution: "
 *    is worse than one that says "—": the first is a crash report, the second
 *    is an answer ("this file has none").
 *  - Where the main player has a wording for a number, this uses it: the codec
 *    names come from the shared [normalizeCodec], the resolution suffix from
 *    [normalizeResolution], and the bitrate line from [bitrateLabel]. A file
 *    that reads "H.265 / 1080p / 8163 kbps" on one engine has to read the same
 *    on the other, or the side-by-side comparison this panel exists for is
 *    comparing two different vocabularies.
 */
internal object MpvInfoLines {

    /** The engine row: this is the one panel that has to say which engine it is. */
    const val ENGINE_LABEL = "MPV (libmpv)"

    /** What a row reads when mpv has nothing to report for it. */
    private const val NONE = "—"

    /** mpv's own values for "no hardware decoding in use" (see [decodeLine]). */
    private val SOFTWARE_HWDEC = setOf("no", "none")

    // ── the file row ──────────────────────────────────────────────────────

    /**
     * The file's name, from the URL's last path segment, falling back to the
     * source's own label.
     *
     * The same derivation the main player's panel uses, percent-decoding
     * included, because that is what a side-by-side comparison reads first: a
     * debrid link whose filename is URL-encoded must not come out looking like
     * a different file on the other engine.
     */
    fun fileLabel(url: String, fallback: String?): String {
        val path = url.substringBefore('?').substringAfterLast('/')
        val decoded = if (path.contains('%')) {
            runCatching { URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
        } else {
            path
        }
        return decoded.takeIf { it.isNotBlank() && it.contains('.') }
            ?: fallback?.trim()?.takeIf { it.isNotBlank() }
            ?: NONE
    }

    fun fileRow(url: String, fallback: String?): String = "File: ${fileLabel(url, fallback)}"

    // ── VIDEO ─────────────────────────────────────────────────────────────

    /** `Resolution: 1920×800 (1080p)`, or `Resolution: —` before mpv knows. */
    fun resolutionLine(width: Int, height: Int): String =
        if (width > 0 && height > 0) {
            "Resolution: ${width}×$height (${normalizeResolution(width, height)})"
        } else {
            "Resolution: $NONE"
        }

    /** `Codec: H.264` — mpv's `video-format` through the shared normalizer. */
    fun codecLine(videoFormat: String?): String = "Codec: ${normalizeCodec(videoFormat)}"

    /**
     * `Decoder: hevc via mediacodec (hardware)` — the decoder mpv is actually
     * using (`current-tracks/video/decoder` on `hwdec-current`).
     *
     * Named here rather than in the engine row because it is per-file, not
     * per-session: the same session can open one file on the MediaTek decoder
     * and the next in software, and "why is this one dropping frames" is
     * answered by this line. mpv reports "no" (or nothing) when hardware
     * decoding is off, which reads as the honest word for it: software. The
     * decoder name is optional (older builds do not expose it), so a build that
     * cannot name it still reports the hardware/software half.
     */
    fun decodeLine(hwdec: String?, decoder: String? = null): String {
        val value = hwdec?.trim()?.lowercase().orEmpty()
        val hardware = value.isNotEmpty() && value !in SOFTWARE_HWDEC
        val path = if (hardware) "$value (hardware)" else "software"
        val named = decoder?.trim()?.takeIf { it.isNotBlank() }
        return "Decoder: " + (named?.let { "$it via $path" } ?: path)
    }

    /** `Pixel format: yuv420p10`, or null when mpv reports none. */
    fun pixelFormatLine(pixelFormat: String?): String? =
        pixelFormat?.trim()?.takeIf { it.isNotBlank() }?.let { "Pixel format: $it" }

    /**
     * `Output: gpu-next` — the video output mpv RESOLVED, not the one the app
     * asked for (spec 2026-11-28, F1).
     *
     * Always a row, dash included: this is the field that decides whether the
     * Dolby Vision reshape had a GPU output to run on at all, so "mpv has not
     * resolved one yet" is an answer the paste needs, not a row to omit.
     */
    fun outputLine(vo: String?): String =
        "Output: " + (vo?.trim()?.takeIf { it.isNotBlank() } ?: NONE)

    /**
     * `Matrix: bt.2020nc`, or null when mpv reports none.
     *
     * `video-params/colormatrix` is where a profile-5 frame gives itself away:
     * a green picture on a `gpu-next` output with the profile-5 matrix still in
     * its params is the reshape failing, not the RPU missing.
     */
    fun colorMatrixLine(colorMatrix: String?): String? =
        colorMatrix?.trim()?.takeIf { it.isNotBlank() }?.let { "Matrix: $it" }

    /**
     * `HDR: pq • bt.2020 • peak 1000 nits`, or null for an SDR file.
     *
     * HDR is decided by the transfer function and the colour primaries, not by
     * the peak: a plain SDR file with a `sig-peak` mpv happened to have is not
     * HDR, and printing "HDR" over one would be the panel lying about the one
     * thing it is being read for. The peak is only added once the file is
     * already known to be HDR, where it is the number that says whether the
     * panel is being fed 1000-nit or 4000-nit metadata.
     */
    fun hdrLine(gamma: String?, primaries: String?, sigPeak: Double?): String? {
        val transfer = gamma?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val colour = primaries?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val isHdr = transfer == "pq" || transfer == "hlg" ||
            colour?.startsWith("bt.2020") == true
        if (!isHdr) return null
        val peak = sigPeak?.takeIf { it > 0.0 }?.let { "peak ${it.roundToInt()} nits" }
        return "HDR: " + listOfNotNull(transfer, colour, peak).joinToString(" • ")
    }

    /** The whole VIDEO block: the resolution, codec, rate, decode and HDR rows. */
    fun videoBlock(report: MpvPlayerView.FileReport): String = listOfNotNull(
        resolutionLine(report.width, report.height),
        codecLine(report.videoFormat),
        // Null (not "Bitrate: 0 kbps") until mpv has one: the shared helper's
        // own contract, and the main player's wording with it.
        bitrateLabel(report.videoBitrate, 0L),
        decodeLine(report.hwdec, report.videoDecoder),
        outputLine(report.vo),
        pixelFormatLine(report.pixelFormat),
        colorMatrixLine(report.colorMatrix),
        hdrLine(report.gamma, report.primaries, report.sigPeak)
    ).joinToString("\n")

    // ── PLAYBACK (the live half) ─────────────────────────────────────────

    /**
     * `Buffer: 8.2s ahead`, or `Buffer: —` when mpv reports no cache.
     *
     * Delegates to the shared formatter so the row is word-for-word the main
     * player's (2026-12-06, the live playback rows borrowed from SmartTube's
     * stats readout).
     */
    fun bufferLine(cacheDurationSec: Double?): String =
        PlayerInfoStats.bufferLine(
            cacheDurationSec?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { (it * 1000.0).roundToLong() } ?: 0L
        )

    /** `Frame rate: 23.98 fps` — what mpv is releasing, not what the file claims. */
    fun frameRateLine(estimatedFps: Double?): String =
        PlayerInfoStats.frameRateLine(estimatedFps) ?: "Frame rate: $NONE"

    /**
     * `Dropped frames: 14`, or null when nothing has been dropped.
     *
     * Null rather than a zero row: a clean session has nothing to say here, and
     * a permanent zero teaches the viewer to ignore the row that matters. The
     * main player's dropped row follows the same rule (see the spec note on
     * [PlayerInfoStats]).
     */
    fun droppedLine(frameDropCount: Int?): String? =
        PlayerInfoStats.droppedLine(frameDropCount?.toLong() ?: 0L, positionMs = 0L)

    /** `Speed: 1.25×`, or null at normal speed, where the row would be noise. */
    fun speedLine(speed: Double?): String? =
        PlayerInfoStats.speedLine(speed?.takeIf { it.isFinite() }?.toFloat())

    /**
     * The session facts the PLAYBACK block shows that are NOT mpv properties:
     * the display's mode, the AFR outcome, the host, and this activity's own
     * rebuffer tally and device reads.
     *
     * Defaults are the "nothing to say" values, so the block can be built from
     * a [FileReport] alone (the formatter tests do exactly that, and only mpv's
     * rows appear).
     */
    data class PlaybackSession(
        val sourceUrl: String? = null,
        val displayWidth: Int = 0,
        val displayHeight: Int = 0,
        val displayRefreshHz: Double? = null,
        val afrMatchedHz: Double? = null,
        val afrWhy: String? = null,
        val displayHdrTypes: IntArray? = null,
        val rebufferCount: Int = 0,
        val rebufferTotalMs: Long = 0L,
        val freeRamBytes: Long? = null,
        val heapUsedBytes: Long? = null,
        val thermalStatus: Int? = null,
        val audioOutputMode: Int = PlayerAudioTuning.AUDIO_OUTPUT_AUTO,
        val audioSpdifSpec: String = "",
        val audioNightMode: Boolean = false,
        val audioNightStrength: String = "standard",
        val audioNightLiveDeferred: Boolean = false,
        val audioNightExternal: Boolean = false,
        val audioNightCast: Boolean = false,
        val audioDecodeToPcm: Boolean = false,
        val audioBitstreamCapable: Boolean = false,
        val audioDownmixTarget: Int = PlayerAudioTuning.DOWNMIX_AUTO,
        val audioDialogueBoost: Int = 0,
        val audioVolumeBoostDb: Int = 0
    )

    /**
     * The whole PLAYBACK block: the live half of the readout, composed by the
     * SAME builder the main player uses ([PlayerInfoStats.playbackBlock]), so
     * the shared rows cannot drift in wording or order between the engines.
     *
     * Everything mpv can answer comes from [report]; everything that is this
     * session's own fact (display, AFR, host, rebuffers, device) comes from
     * [session]. A number mpv does not expose stays absent rather than being
     * guessed from another property.
     */
    fun playbackBlock(
        report: MpvPlayerView.FileReport,
        session: PlaybackSession = PlaybackSession()
    ): String = PlayerInfoStats.playbackBlock(
        PlayerInfoStats.PlaybackFacts(
            // mpv reports raw-input-rate in BYTES per second; the block is
            // written in bits, the same unit as the file's declared bitrate.
            throughputNowBps = report.inputRateBps
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { (it * 8.0).toLong() },
            bufferAheadMs = report.cacheDurationSec
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { (it * 1000.0).roundToLong() } ?: 0L,
            bufferedBytes = report.cacheBytes?.takeIf { it > 0L },
            bufferTargetBytes = report.cacheTargetBytes?.takeIf { it > 0 }?.toLong(),
            rebufferCount = session.rebufferCount,
            rebufferTotalMs = session.rebufferTotalMs,
            frameRate = report.estimatedFps,
            avSyncSec = report.avsyncSec,
            droppedFrames = report.frameDropCount?.toLong() ?: 0L,
            speed = report.speed?.takeIf { it.isFinite() }?.toFloat(),
            displayWidth = session.displayWidth,
            displayHeight = session.displayHeight,
            displayRefreshHz = session.displayRefreshHz,
            afrMatchedHz = session.afrMatchedHz,
            afrWhy = session.afrWhy,
            contentHdr = hdrGamma(report.gamma),
            // Content identity, not a passthrough claim: this engine reshapes DV
            // to HDR10 through libplacebo, so [dvPassthrough] stays false and
            // the row reads as the conversion it is.
            contentDv = report.dolbyVisionProfile != null,
            displayHdrTypes = session.displayHdrTypes,
            sourceUrl = session.sourceUrl,
            freeRamBytes = session.freeRamBytes,
            heapUsedBytes = session.heapUsedBytes,
            thermalStatus = session.thermalStatus
        )
    )

    /**
     * Whether mpv's transfer function is an HDR one (PQ or HLG), or null while
     * mpv has not reported one - an unknown gamma must not read as "SDR".
     */
    private fun hdrGamma(gamma: String?): Boolean? {
        val value = gamma?.trim()?.lowercase() ?: return null
        return value == "pq" || value == "hlg"
    }

    // ── AUDIO ─────────────────────────────────────────────────────────────

    /**
     * mpv's channel count as a layout: 6 → "5.1", 2 → "stereo", 1 → "mono" —
     * or null for a count with no layout of its own (3, 5), which is reported
     * by its number alone.
     */
    fun channelLayout(channels: Int?): String? = when (channels) {
        1 -> "mono"
        2 -> "stereo"
        6 -> "5.1"
        7 -> "6.1"
        8 -> "7.1"
        else -> null
    }

    /** `Channels: 6 (5.1)` when the count has a layout, `Channels: 6` when not. */
    fun channelLine(channels: Int?): String {
        if (channels == null || channels <= 0) return "Channels: $NONE"
        val layout = channelLayout(channels)
        return if (layout != null) "Channels: $channels ($layout)" else "Channels: $channels"
    }

    /** `Sample rate: 48000 Hz`. */
    fun sampleRateLine(sampleRate: Int?): String =
        if (sampleRate != null && sampleRate > 0) {
            "Sample rate: $sampleRate Hz"
        } else {
            "Sample rate: $NONE"
        }

    /** The whole AUDIO block: codec, channel layout, sample rate and rate. */
    fun audioBlock(report: MpvPlayerView.FileReport): String = listOfNotNull(
        "Codec: ${normalizeCodec(report.audioCodec)}",
        channelLine(report.audioChannels),
        sampleRateLine(report.audioSampleRate),
        report.audioBitrate?.takeIf { it > 0 }?.let { "Bitrate: ${it / 1_000} kbps" }
    ).joinToString("\n")

    /**
     * Batch B5: the session's audio path, the spdif list mpv opened with, and
     * whether the tuning is engaged or bypassed - and why. AAC/PCM never reads
     * as passthrough because [AudioOutputRules.path] checks the track codec.
     */
    fun audioSessionBlock(session: PlaybackSession): String {
        val path = AudioOutputRules.path(
            outputMode = session.audioOutputMode,
            decodedToPcm = session.audioDecodeToPcm,
            bitstreamCapable = session.audioBitstreamCapable
        )
        val spdif = session.audioSpdifSpec.trim().ifEmpty { "off" }
        val tuning = AudioOutputRules.tuningLine(
            outputMode = session.audioOutputMode,
            nightMode = session.audioNightMode,
            path = path,
            downmixTarget = session.audioDownmixTarget,
            dialogueBoost = session.audioDialogueBoost,
            volumeBoostDb = session.audioVolumeBoostDb
        )
        // C2: never a bare "on". The session's actual spdif state decides whether
        // dynaudnorm is really in the chain or the session is bypassing it.
        val nightProof = NightModeRules.audioProofLine(
            engine = NightModeRules.Engine.MPV,
            enabled = session.audioNightMode,
            strength = NightStrength.fromStored(session.audioNightStrength),
            passthrough = session.audioSpdifSpec.trim().isNotEmpty(),
            bypassReason = if (session.audioOutputMode == PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH) {
                "explicit Passthrough"
            } else {
                "passthrough path"
            },
            external = session.audioNightExternal,
            cast = session.audioNightCast,
            liveDeferred = session.audioNightLiveDeferred
        )
        return "Audio output: ${AudioOutputRules.outputModeLabel(session.audioOutputMode)} · " +
            "${AudioOutputRules.pathText(path)}\n" +
            "SPDIF: $spdif\n" +
            tuning + "\n" + nightProof
    }

    // ── SUBTITLE ──────────────────────────────────────────────────────────

    /**
     * `Subtitle: ENG • ASS`, or `Subtitle: None`.
     *
     * [embedded] is the selected track's label as mpv lists it; [sidecar] is a
     * subtitle file this app added on top of the container, which is not in
     * mpv's track list at all and therefore has to be named from the other
     * side. A sidecar wins: it is what is on screen, and it was added later
     * than the track it may have replaced.
     */
    fun subtitleLine(embedded: String?, sidecar: String?): String {
        val external = sidecar?.trim()?.takeIf { it.isNotBlank() }
        val value = external?.let { "$it (sidecar)" }
            ?: embedded?.trim()?.takeIf { it.isNotBlank() }
            ?: "None"
        return "Subtitle: $value"
    }
}
