package com.kennyb1201.kbstream.ui.player

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The live playback rows of the INFO panel (2026-12-06, borrowed from SmartTube's
 * "Video stats" readout).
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
 */
internal object PlayerInfoStats {

    /** What a row reads when the player has nothing to report for it. */
    const val NONE = "—"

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
    fun speedLine(speed: Float): String? {
        if (!speed.isFinite() || speed <= 0f) return null
        if (kotlin.math.abs(speed - 1f) < 0.005f) return null
        return "Speed: ${twoDecimalsTrimmed(speed)}×"
    }

    /**
     * `Frame rate: 23.976 fps` for the track the player reports, or null when
     * the container states none - a rate the file does not declare is not a
     * measurement, and inventing one from the display would be wrong.
     */
    fun frameRateLine(frameRate: Float): String? {
        if (!frameRate.isFinite() || frameRate <= 0f) return null
        return "Frame rate: ${twoDecimalsTrimmed(frameRate)} fps"
    }

    /** `A/V offset: +250 ms`, or null when the two tracks are in sync. */
    fun audioOffsetLine(offsetMs: Int): String? =
        if (offsetMs == 0) null else "A/V offset: ${if (offsetMs > 0) "+" else ""}$offsetMs ms"

    private fun oneDecimal(value: Double): String {
        val rounded = (value * 10.0).roundToLong() / 10.0
        return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
    }

    private fun twoDecimalsTrimmed(value: Float): String {
        val rounded = (value * 100f).roundToInt() / 100f
        return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
    }
}
