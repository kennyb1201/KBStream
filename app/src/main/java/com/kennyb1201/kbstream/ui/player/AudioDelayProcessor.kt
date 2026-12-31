package com.kennyb1201.kbstream.ui.player

import android.annotation.SuppressLint
import android.util.Log
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer

/**
 * Shifts audio relative to video by [setDelayMs] milliseconds.
 *
 * Media3 has no A/V sync offset: the audio sink renders the PCM it is handed,
 * in order, against the player clock. So the offset is applied in the sample
 * stream itself — a POSITIVE delay emits that much silence once (per flush)
 * before the program audio, which makes the audio happen later than the video;
 * a NEGATIVE delay drops that much audio, which makes it happen earlier. Both
 * directions are re-applied after every flush (seek / track change), so the
 * offset stays constant for the whole session instead of accumulating.
 *
 * Safety: [isActive] is deliberately always true so the processor stays in the
 * sink's chain and a change takes effect immediately (a processor that reports
 * inactive is dropped when the sink is built, and only a later rebuild would
 * re-include it). With a 0 ms delay [queueInput] is a pure pass-through, so the
 * default state is byte-identical to having no processor at all.
 *
 * Not a continuous resampler: a constant offset is inserted once at the head of
 * each flushed stream, which is what a sync correction needs and what cannot
 * cause drift.
 */
internal class AudioDelayProcessor : BaseAudioProcessor() {

    companion object {
        private const val TAG = "PLAYER_AUDIO_DELAY"

        /** Matches the subtitle offset range, so both sliders feel the same. */
        const val MAX_MS = 5_000
    }

    /**
     * The stream's byte scaling, both written on the AUDIO thread by
     * [onConfigure] and read by the main thread's [setDelayMs] (through
     * [bytesFor]) to size the delta for a slider move. They used to be plain
     * fields: the reader could keep the previous sample rate's numbers for the
     * rest of the stream, and a stale bytes-per-ms scales every offset the
     * viewer then sets. Volatile is what makes the new rate visible.
     */
    @Volatile
    private var bytesPerMs = 0

    @Volatile
    private var bytesPerFrame = 4

    private var appliedMs = 0

    /**
     * True from [beginInPlaceReconfigure] until the next buffer reaches
     * [queueInput] — the window in which the sink is being reconfigured under us
     * and its configure/flush hooks must NOT re-insert the offset.
     *
     * Reconfiguring a running sink (which is how a downmix *layout* change is
     * applied — see [LiveDownmixAudioSink]) makes Media3 replay those hooks, the
     * very hooks that put the shift into the stream. The audio already carries
     * its shift, and the media clock is re-based on the buffer being handled, so
     * inserting it a second time would move the audio later by the whole offset.
     * Closing the window on the next [queueInput] — always reached in the same
     * renderer iteration — keeps a genuine seek (its own flush, no reconfigure)
     * re-applying the offset exactly as before.
     */
    @Volatile
    private var inPlaceReconfigure = false

    /**
     * Bytes still to shift in this stream: > 0 emits silence, < 0 drops audio.
     * Only touched on the audio thread apart from the small synchronized
     * updates from [setDelayMs] on the main thread.
     */
    private var pendingBytes = 0

    private val silenceChunk = ByteArray(4 * 1024)

    @Volatile
    private var targetMs = 0

    /** Current offset in ms (0 = untouched audio). */
    val delayMs: Int
        get() = targetMs

    /**
     * Marks the start of an in-place sink reconfigure (a live audio-setting
     * change, not a new playback position): the offset already in the stream
     * must not be inserted again. Callers are the sink wrapper's
     * [LiveDownmixAudioSink.applyPendingLayoutChange]; the window closes itself
     * on the next buffer.
     */
    fun beginInPlaceReconfigure() {
        inPlaceReconfigure = true
    }

    /**
     * Sets the offset. The *difference* is applied from the next buffer on, so
     * dragging the slider while playing adjusts instead of restarting the
     * offset from scratch.
     */
    fun setDelayMs(ms: Int) {
        val clamped = ms.coerceIn(-MAX_MS, MAX_MS)
        if (clamped == targetMs) return
        Log.i(TAG, "audio delay ${targetMs}ms -> ${clamped}ms")
        targetMs = clamped
        synchronized(this) {
            val delta = clamped - appliedMs
            appliedMs = clamped
            pendingBytes += bytesFor(delta)
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        bytesPerFrame = inputAudioFormat.bytesPerFrame.coerceAtLeast(1)
        bytesPerMs = (bytesPerFrame * inputAudioFormat.sampleRate / 1000).coerceAtLeast(1)
        synchronized(this) {
            if (!inPlaceReconfigure) pendingBytes = bytesFor(appliedMs)
        }
        return inputAudioFormat
    }

    @Suppress("OVERRIDE_DEPRECATION") // media3's AudioProcessor.onFlush is deprecated.
    override fun onFlush() {
        // A seek/track change starts a fresh stream: re-apply the whole offset
        // so it stays constant for the session. A reconfigure of the running
        // sink is not a fresh stream - see [inPlaceReconfigure].
        synchronized(this) {
            if (!inPlaceReconfigure) pendingBytes = bytesFor(appliedMs)
        }
    }

    override fun onReset() {
        synchronized(this) {
            inPlaceReconfigure = false
            pendingBytes = 0
        }
    }

    /**
     * Always true — see the class doc; the 0 ms path is a pass-through.
     *
     * Deliberately not `super.isActive()`, which is why lint's MissingSuperCall
     * is suppressed here: the base returns false whenever no buffer is queued,
     * and a processor that reports inactive is dropped from the sink's chain
     * (see the class doc - this one has to survive that).
     */
    @SuppressLint("MissingSuperCall")
    override fun isActive(): Boolean = true

    override fun queueInput(inputBuffer: ByteBuffer) {
        // Whatever the sink needed to reconfigure has now been replayed: the
        // window is over, so the next flush is a real one again.
        inPlaceReconfigure = false

        // The whole accounting happens in ONE lock: the old code snapshotted
        // pendingBytes, computed from that snapshot outside the lock, then wrote
        // the result back - so a setDelayMs() delta landing in between was
        // overwritten and the delay stayed off by that delta until the next
        // flush/configure. Only the buffer write stays outside the lock, since
        // it cannot touch the shared counters.
        var silenceBytes = 0
        var zeroDelayPassThrough = false
        synchronized(this) {
            if (pendingBytes == 0 && appliedMs == 0 && targetMs == 0) {
                // 0 ms is the default state for almost every session. Skip the
                // delay accounting and silence copy entirely.
                zeroDelayPassThrough = true
            } else {
                var pending = pendingBytes
                // Negative offset: swallow the start of the audio.
                if (pending < 0) {
                    val drop = minOf(-pending, inputBuffer.remaining())
                    if (drop > 0) {
                        inputBuffer.position(inputBuffer.position() + drop)
                        pending += drop
                    }
                }
                silenceBytes = if (pending > 0) pending else 0
                // The silence written below consumes exactly this many bytes of it.
                pendingBytes = (pending - silenceBytes).coerceAtLeast(0)
            }
        }
        if (zeroDelayPassThrough) {
            val remaining = inputBuffer.remaining()
            val bytes = ByteArray(remaining)
            inputBuffer.get(bytes)
            val out = replaceOutputBuffer(remaining)
            out.put(bytes)
            out.flip()
            return
        }

        val inputBytes = inputBuffer.remaining()

        if (inputBytes == 0 && silenceBytes == 0) {
            replaceOutputBuffer(0).flip()
            return
        }

        val out = replaceOutputBuffer(silenceBytes + inputBytes)
        var written = 0
        while (written < silenceBytes) {
            val chunk = minOf(silenceBytes - written, silenceChunk.size)
            out.put(silenceChunk, 0, chunk)
            written += chunk
        }
        out.put(inputBuffer)
        out.flip()
    }

    /** Frame-aligned byte count for [ms]; negative for a negative offset. */
    private fun bytesFor(ms: Int): Int {
        if (ms == 0 || bytesPerMs <= 0) return 0
        val frames = (ms.toLong() * bytesPerMs) / bytesPerFrame
        return (frames * bytesPerFrame).toInt()
    }
}
