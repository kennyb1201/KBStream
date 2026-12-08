package com.kennyb1201.kbstream.ui.player

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The live playback rows of the INFO panel (2026-12-06, borrowed from SmartTube's
 * "Video stats" readout; extended 2026-12-08 into the full stats-for-nerds
 * surface Kenny asked to keep behind the INFO button).
 *
 * The panel already described the FILE - resolution, codec, bitrate, tracks. What
 * it could not say was how the session was actually going: how far ahead the
 * buffer is, whether frames are being dropped, what speed is in force. Those are
 * the four questions a "it stutters" report needs answered on the spot, and they
 * are all cheap reads off the running player.
 *
 * Pure, so every row's shape is unit-tested without a player: the two activities
 * only supply the numbers ([PlayerInfoStatsTest]). Deliberate choices:
 *
 *  - A value that means nothing yet (no buffer, no frame rate reported) reads as
 *    a dash, never as `0`, so "the player has not said" cannot be mistaken for a
 *    measurement.
 *  - Dropped frames are a COUNT and a RATE. A bare count says nothing without
 *    knowing how long the session has run - 40 frames over ten seconds is a
 *    broken source, 40 over two hours is a healthy one.
 *  - Speed is only a row when it is not 1x: at normal speed the row would be
 *    noise on every session.
 *  - A row the engine cannot measure is ABSENT, not invented (spec 2026-12-08):
 *    ExoPlayer has no buffered-byte count, so its panel simply has no
 *    `Buffered:` row rather than a byte figure guessed from the bitrate.
 *
 * [PlaybackFacts] is the one composition point for the block, used by BOTH
 * engines. The MPV panel maps mpv's own properties into it
 * ([MpvInfoLines.playbackBlock]) and the main player maps ExoPlayer's reads into
 * it, so the shared rows cannot drift in label or order between the two screens
 * - which is the whole reason the panel exists on both.
 */
internal object PlayerInfoStats {

    /** What a row reads when the player has nothing to report for it. */
    const val NONE = "—"

    // ── AFR reasons, shared so the two panels name the same states ─────────

    /** Matching is switched off (setting off, or nothing to match on this box). */
    const val AFR_OFF = "off"

    /** Matching had no frame rate to work with - the stream never offered one. */
    const val AFR_NO_RATE = "no usable fps"

    /** A mode was asked for and the panel did not take it. */
    const val AFR_REFUSED = "display refused"

    /** A rate exists but this session has not engaged a mode (yet). */
    const val AFR_NOT_ENGAGED = "not engaged"

    /**
     * `Display.HdrCapabilities` type ids, duplicated as plain ints so this file
     * stays Android-free (the same choice [PlayerHdrDim] makes): DV = 1,
     * HDR10 = 2, HLG = 3.
     */
    private const val HDR_TYPE_DOLBY_VISION = 1
    private const val HDR_TYPE_HDR10 = 2
    private const val HDR_TYPE_HLG = 3

    // ── the shared block ──────────────────────────────────────────────────

    /**
     * Everything the PLAYBACK block can show, each value allowed to be unknown.
     *
     * One data class rather than a builder per engine: both activities fill in
     * what their engine can report and leave the rest at the defaults, and the
     * block's order is fixed here so the two panels read side by side.
     *
     * Engine-specific facts: [fetchLanes] and the receive-window pair are
     * ExoPlayer's (the fetch pool and TCP tuning exist only on that stack), and
     * [avSyncSec] is mpv's measured A/V drift versus Exo's user-set offset
     * ([audioOffsetMs]). Everything else is shared.
     */
    data class PlaybackFacts(
        val throughputNowBps: Long? = null,
        val throughputAvgBps: Long? = null,
        val bufferAheadMs: Long = 0L,
        val bufferedBytes: Long? = null,
        val bufferTargetBytes: Long? = null,
        val rebufferCount: Int = 0,
        val rebufferTotalMs: Long = 0L,
        val frameRate: Double? = null,
        val audioOffsetMs: Int? = null,
        val avSyncSec: Double? = null,
        val droppedFrames: Long = 0L,
        val positionMs: Long = 0L,
        val speed: Float? = null,
        val displayWidth: Int = 0,
        val displayHeight: Int = 0,
        val displayRefreshHz: Double? = null,
        val afrMatchedHz: Double? = null,
        val afrWhy: String? = null,
        /** Null when the engine cannot say whether the content is HDR yet. */
        val contentHdr: Boolean? = null,
        val contentDv: Boolean = false,
        /** Whether this engine actually passes DV to the sink (see [displayHdrLine]). */
        val dvPassthrough: Boolean = false,
        val displayHdrTypes: IntArray? = null,
        val sourceUrl: String? = null,
        val fetchLanes: Int = 0,
        val receiveWindowUsed: Boolean? = null,
        val receiveWindowGrantedBytes: Int = 0,
        val freeRamBytes: Long? = null,
        val heapUsedBytes: Long? = null,
        val thermalStatus: Int? = null
    ) {
        /**
         * The block's rows, in the one order both panels show them. Lines that
         * are absent for this session (a clean dropped count, no measured
         * A/V drift) are simply not there.
         */
        fun lines(): List<String> = listOfNotNull(
            throughputLine(throughputNowBps, throughputAvgBps),
            bufferLine(bufferAheadMs),
            bufferBytesLine(bufferedBytes, bufferTargetBytes),
            rebufferLine(rebufferCount, rebufferTotalMs),
            frameRateLine(frameRate),
            audioSyncLine(audioOffsetMs, avSyncSec),
            droppedLine(droppedFrames, positionMs),
            speedLine(speed),
            displayLine(displayWidth, displayHeight, displayRefreshHz),
            afrLine(afrMatchedHz, afrWhy),
            displayHdrLine(contentHdr, contentDv, dvPassthrough, displayHdrTypes),
            hostLine(sourceUrl),
            lanesLine(fetchLanes),
            receiveWindowLine(receiveWindowUsed, receiveWindowGrantedBytes),
            deviceLine(freeRamBytes, heapUsedBytes, thermalStatus)
        )
    }

    /** The whole PLAYBACK block, composed once so both engines agree on it. */
    fun playbackBlock(facts: PlaybackFacts): String = facts.lines().joinToString("\n")

    // ── network throughput ────────────────────────────────────────────────

    /**
     * A bit rate as the panel writes it: kbps below 1 Mbps, Mbps above.
     *
     * The block already says kbps for the file's declared rate, but throughput
     * is the number a viewer compares against that rate at a glance, and a 4K
     * remux reads far better as "48 Mbps" than "48000 kbps".
     */
    fun rateText(bitsPerSecond: Long): String {
        if (bitsPerSecond < 1_000_000L) {
            return "${(bitsPerSecond / 1_000.0).roundToLong()} kbps"
        }
        return "${oneDecimal(bitsPerSecond / 1_000_000.0)} Mbps"
    }

    /**
     * `Throughput: 48.3 Mbps now • 42.1 Mbps avg`, or `Throughput: —`.
     *
     * MEASURED bytes over time, deliberately distinct from the VIDEO block's
     * declared bitrate: on a source that stutters, the gap between what is
     * coming down and what the file needs is the whole story. The average is
     * over the session (bytes fetched per second of playback); the "now" figure
     * is over the panel's last window. Either half may be missing.
     */
    fun throughputLine(nowBps: Long?, avgBps: Long?): String {
        val parts = listOfNotNull(
            nowBps?.takeIf { it > 0L }?.let { "${rateText(it)} now" },
            avgBps?.takeIf { it > 0L }?.let { "${rateText(it)} avg" }
        )
        return "Throughput: " + if (parts.isEmpty()) NONE else parts.joinToString(" • ")
    }

    // ── buffer ────────────────────────────────────────────────────────────

    /**
     * How far ahead of the playhead the buffer runs.
     *
     * Clamped at zero: `bufferedPosition` can sit behind the position for an
     * instant after a seek, and a negative "ahead" is not a thing a viewer can
     * act on.
     */
    fun bufferAheadMs(bufferedPositionMs: Long, positionMs: Long): Long =
        (bufferedPositionMs - positionMs).coerceAtLeast(0L)

    /** `Buffer: 12.4s ahead`, or `Buffer: —` before the player reports one. */
    fun bufferLine(aheadMs: Long): String =
        if (aheadMs <= 0L) {
            "Buffer: $NONE"
        } else {
            "Buffer: ${oneDecimal(aheadMs / 1000.0)}s ahead"
        }

    /**
     * `Buffered: 412 MB / 64 MB target`, or null when the engine has no byte
     * count for what is buffered.
     *
     * MPV's demuxer cache knows both numbers; ExoPlayer exposes only a time,
     * and a byte figure derived from time multiplied by a declared bitrate is a
     * guess this panel does not print.
     */
    fun bufferBytesLine(bytes: Long?, targetBytes: Long?): String? {
        val buffered = bytes?.takeIf { it > 0L } ?: return null
        val target = targetBytes?.takeIf { it > 0L }
        val targetPart = target?.let { " / ${sizeText(it)} target" }.orEmpty()
        return "Buffered: ${sizeText(buffered)}$targetPart"
    }

    /**
     * `Rebuffers: 3 (8.4s total)`, or null when the session has not stalled.
     *
     * Null rather than a zero row for the same reason as dropped frames: a
     * permanent `Rebuffers: 0` teaches the viewer to ignore the row that
     * matters when the source starts stalling.
     */
    fun rebufferLine(count: Int, totalMs: Long): String? {
        if (count <= 0) return null
        return "Rebuffers: $count (${oneDecimal(totalMs / 1000.0)}s total)"
    }

    // ── frame health ──────────────────────────────────────────────────────

    /**
     * `Dropped frames: 14 (0.3/min)`, or null when nothing has been dropped.
     *
     * Null rather than a zero row: a clean session has nothing to say here, and
     * a permanent `Dropped frames: 0` line teaches the viewer to ignore the row
     * that matters when it is not zero. The rate is measured against the play
     * position, which is the only duration a player always has.
     */
    fun droppedLine(droppedFrames: Long, positionMs: Long): String? {
        if (droppedFrames <= 0L) return null
        val minutes = positionMs / 60_000.0
        if (minutes <= 0.0) return "Dropped frames: $droppedFrames"
        return "Dropped frames: $droppedFrames (${oneDecimal(droppedFrames / minutes)}/min)"
    }

    /** `Speed: 1.25×`, or null at 1x (the row would be noise every session). */
    fun speedLine(speed: Float?): String? {
        val value = speed?.takeIf { it.isFinite() && it > 0f } ?: return null
        if (kotlin.math.abs(value - 1f) < 0.005f) return null
        return "Speed: ${twoDecimalsTrimmed(value)}×"
    }

    /**
     * `Frame rate: 23.976 fps` for the rate the player reports, or null when
     * the container states none - a rate the file does not declare is not a
     * measurement, and inventing one from the display would be wrong.
     */
    fun frameRateLine(frameRate: Double?): String? {
        val value = frameRate?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        return "Frame rate: ${twoDecimalsTrimmed(value.toFloat())} fps"
    }

    /**
     * `A/V offset: +250 ms` for Exo's user-set delay, or `A/V sync: -40 ms`
     * for mpv's measured drift, or null when there is nothing to say.
     *
     * Two labels on purpose: the offset is what the VIEWER set, the sync figure
     * is what the ENGINE measured, and printing one as the other would turn a
     * setting into a verdict. A measured drift under a millisecond is in sync
     * and gets no row.
     */
    private fun audioSyncLine(offsetMs: Int?, avSyncSec: Double?): String? {
        if (offsetMs != null && offsetMs != 0) {
            return "A/V offset: ${if (offsetMs > 0) "+" else ""}$offsetMs ms"
        }
        val measured = avSyncSec?.takeIf { it.isFinite() }
            ?: return null
        val millis = (measured * 1000.0).roundToLong()
        if (millis == 0L) return null
        return "A/V sync: ${if (millis > 0) "+" else ""}$millis ms"
    }

    /** `A/V offset: +250 ms`, or null when the two tracks are in sync. */
    fun audioOffsetLine(offsetMs: Int): String? =
        if (offsetMs == 0) null else "A/V offset: ${if (offsetMs > 0) "+" else ""}$offsetMs ms"

    // ── display ───────────────────────────────────────────────────────────

    /**
     * `Display: 3840×2160 • 59.94 Hz` - the mode the panel is in NOW.
     *
     * Read after AFR has had its say, so this is the rate actually in force
     * rather than the one the file asked for. A display that reports nothing
     * (a non-visual context) reads as a dash instead of a made-up mode.
     */
    fun displayLine(width: Int, height: Int, refreshHz: Double?): String? {
        val mode = if (width > 0 && height > 0) "${width}×$height" else null
        val rate = refreshHz?.takeIf { it.isFinite() && it > 0.0 }?.let { "${hzText(it)} Hz" }
        val parts = listOfNotNull(mode, rate)
        if (parts.isEmpty()) return null
        return "Display: " + parts.joinToString(" • ")
    }

    /**
     * `AFR: 23.98 Hz matched`, or `AFR: off` / `no usable fps` /
     * `display refused` / `not engaged`.
     *
     * [matchedHz] is the rate the session is actually HOLDING (the display's
     * current mode once a match landed), not the rate it asked for: a mode
     * request is not a fact, and the panel's job is to say which one the
     * picture is running at.
     */
    fun afrLine(matchedHz: Double?, why: String?): String? {
        val matched = matchedHz?.takeIf { it.isFinite() && it > 0.0 }
        if (matched != null) return "AFR: ${hzText(matched)} Hz matched"
        val reason = why?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return "AFR: $reason"
    }

    /**
     * `Display HDR: Dolby Vision engaged`, or `SDR`, or a tone-mapped verdict.
     * Null when the engine has not said whether the content is HDR yet.
     *
     * Both halves are measured: [contentHdr] comes from the DECODER's transfer
     * function (not a filename or a codec label), and [displayHdrTypes] from the
     * display's own `hdrCapabilities`. That pair is exactly what the app's own
     * chrome dim uses for "HDR is actually engaged" (see [PlayerHdrDim]), so the
     * panel cannot claim more than the picture is doing.
     *
     * [dvPassthrough] is the engine's own fact about whether DV reaches the sink
     * at all. Without it, DV content on a DV-capable panel would read as
     * "Dolby Vision engaged" on the MPV engine, which reshapes DV to HDR10 with
     * libplacebo instead of passing it through - the one claim this row exists
     * not to make. DV content that is not passed through reads as the
     * conversion it is, on any panel.
     */
    fun displayHdrLine(
        contentHdr: Boolean?,
        contentDv: Boolean,
        dvPassthrough: Boolean,
        displayHdrTypes: IntArray?
    ): String? {
        if (contentHdr == null) return null
        val types = displayHdrTypes ?: IntArray(0)
        if (!contentHdr) return "Display HDR: SDR"
        if (types.isEmpty()) {
            val label = if (contentDv) "Dolby Vision" else "HDR"
            return "Display HDR: $label tone-mapped to SDR"
        }
        return when {
            contentDv && dvPassthrough && types.contains(HDR_TYPE_DOLBY_VISION) ->
                "Display HDR: Dolby Vision engaged"
            contentDv -> "Display HDR: Dolby Vision → HDR10"
            types.contains(HDR_TYPE_HDR10) -> "Display HDR: HDR10 engaged"
            types.contains(HDR_TYPE_HLG) -> "Display HDR: HLG engaged"
            else -> "Display HDR: HDR engaged"
        }
    }

    // ── session ───────────────────────────────────────────────────────────

    /**
     * `Host: cdn.example`, or null when the source has no parseable host.
     *
     * The panel never prints a URL: a debrid link carries a signed token in its
     * query string, and a readout meant to be pasted into a chat must not leak
     * it. The query and any userinfo are stripped, and only the host survives.
     */
    fun hostLine(sourceUrl: String?): String? {
        val url = sourceUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val afterScheme = url.substringAfter("://", url)
        val authority = afterScheme.substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        val hostOnly = authority.substringAfterLast('@').substringBefore(':')
        return hostOnly.takeIf { it.isNotBlank() }?.let { "Host: $it" }
    }

    /** `Fetch lanes: 4`, or null on the ordinary single-connection path. */
    fun lanesLine(lanes: Int): String? =
        if (lanes <= 1) null else "Fetch lanes: $lanes"

    /**
     * `Receive window: 8 MB (tuned)`, or `Receive window: system default`.
     *
     * Null when the engine never passes through the playback HTTP stack (mpv
     * does its own networking), so the row is absent there rather than claiming
     * a default it never asked for.
     */
    fun receiveWindowLine(used: Boolean?, grantedBytes: Int): String? {
        if (used == null) return null
        if (!used) return "Receive window: system default"
        val granted = grantedBytes.takeIf { it > 0 }
        return if (granted == null) {
            "Receive window: tuned"
        } else {
            "Receive window: ${sizeText(granted.toLong())} (tuned)"
        }
    }

    /**
     * `Device: 812 MB free RAM • heap 1.2 GB • thermal none` - one line, not a
     * system monitor.
     *
     * Free RAM and heap used are cheap runtime/`ActivityManager` reads; the
     * thermal status is the platform's own `PowerManager` verdict where it
     * reports one (API 29+), and simply absent below that. Null only when
     * nothing was readable at all.
     */
    fun deviceLine(
        freeRamBytes: Long?,
        heapUsedBytes: Long?,
        thermalStatus: Int?
    ): String? {
        val parts = listOfNotNull(
            freeRamBytes?.takeIf { it > 0L }?.let { "${sizeText(it)} free RAM" },
            heapUsedBytes?.takeIf { it > 0L }?.let { "heap ${sizeText(it)}" },
            thermalStatus?.let { "thermal ${thermalName(it)}" }
        )
        if (parts.isEmpty()) return null
        return "Device: " + parts.joinToString(" • ")
    }

    /**
     * `Decoder: c2.mtk.hevc.decoder (hardware)`, or null when the engine has no
     * decoder name to report.
     *
     * The name matters because the same codec can land on a different decoder
     * on the next file, and "why is this one dropping frames" starts with which
     * decoder drew it. [hardware] is the decoder's own flag, not a guess from
     * its name; when the engine cannot say, the row names the decoder alone.
     */
    fun decoderLine(name: String?, hardware: Boolean?): String? {
        val decoder = name?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val kind = when (hardware) {
            true -> " (hardware)"
            false -> " (software)"
            null -> ""
        }
        return "Decoder: $decoder$kind"
    }

    // ── formatting helpers ────────────────────────────────────────────────

    /** Bytes as MB, or GB once they pass a gigabyte: 412 MB, 1.2 GB. */
    private fun sizeText(bytes: Long): String {
        val megabytes = bytes / (1024.0 * 1024.0)
        return if (megabytes >= 1024.0) {
            "${oneDecimal(megabytes / 1024.0)} GB"
        } else {
            "${oneDecimal(megabytes)} MB"
        }
    }

    /** A refresh rate with two decimals at most: 59.94, 23.98, 60. */
    private fun hzText(hz: Double): String {
        val rounded = (hz * 100.0).roundToLong() / 100.0
        return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
    }

    /** `ActivityManager`/`PowerManager` thermal constants, named for the row. */
    private fun thermalName(status: Int): String = when (status) {
        0 -> "none"
        1 -> "light"
        2 -> "moderate"
        3 -> "severe"
        4 -> "critical"
        5 -> "emergency"
        6 -> "shutdown"
        else -> "status $status"
    }

    private fun oneDecimal(value: Double): String {
        val rounded = (value * 10.0).roundToLong() / 10.0
        return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
    }

    private fun twoDecimalsTrimmed(value: Float): String {
        val rounded = (value * 100f).roundToInt() / 100f
        return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
    }
}
