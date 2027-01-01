package com.kennyb1201.kbstream.data.reporting

/**
 * Counts-only diagnostics for the live TV black/freeze path.
 *
 * The paste that drove the Live TV fix could not tell whether the grid preview
 * still held its player/lease when the full-screen tune started, where a live
 * channel stood when its watchdogs fired, or how many of its stalls were short
 * micro-stalls versus real freezes. This holds those facts without channel
 * names, URLs or titles.
 */
internal object LivePlaybackDiagnostics {

    private val lock = Any()

    private var previewHeld = 0
    private var previewReleased = 0
    private var previewAtTune = "none"
    private var tuneCount = 0

    private var liveActive = false
    private var firstFrame = false
    private var positionMs = 0L
    private var bufferedMs = 0L
    private var quietMs = 0L
    private var watchdog = "none"
    private var zapNeverReadyMs = -1L

    private var microStalls = 0
    private var realStalls = 0
    private var trimsDuringPlayback = 0
    private var lastTrim = "none"

    fun notePreviewLeaseClaimed() {
        synchronized(lock) { previewHeld++ }
    }

    fun notePreviewLeaseReleased() {
        synchronized(lock) { previewReleased++ }
    }

    /** Recorded at live tune time: was the preview host lease still held? */
    fun notePreviewAtTune(held: Boolean) {
        synchronized(lock) {
            tuneCount++
            previewAtTune = if (held) "held" else "released"
        }
    }

    /** A new channel change starts; the previous zap's never-ready span is stale. */
    fun noteTuneStarted() {
        synchronized(lock) {
            liveActive = true
            firstFrame = false
            positionMs = 0L
            bufferedMs = 0L
            quietMs = 0L
            watchdog = "startup"
            zapNeverReadyMs = -1L
        }
    }

    fun noteLiveSession(live: Boolean) {
        synchronized(lock) {
            liveActive = live
            if (live) {
                firstFrame = false
                positionMs = 0L
                bufferedMs = 0L
                quietMs = 0L
                watchdog = "startup"
            } else {
                watchdog = "none"
            }
        }
    }

    fun noteLiveState(
        firstFrame: Boolean,
        positionMs: Long,
        bufferedMs: Long,
        quietMs: Long,
        watchdog: String
    ) {
        synchronized(lock) {
            this.firstFrame = firstFrame
            this.positionMs = positionMs.coerceAtLeast(0L)
            this.bufferedMs = bufferedMs.coerceAtLeast(0L)
            this.quietMs = quietMs.coerceAtLeast(0L)
            this.watchdog = watchdog
        }
    }

    fun noteZapNeverReady(spanMs: Long) {
        synchronized(lock) {
            zapNeverReadyMs = spanMs.coerceAtLeast(0L)
        }
    }

    fun noteStallMicro(stalledMs: Long) {
        synchronized(lock) { microStalls++ }
        PerfTrace.record("playback.stall_micro", stalledMs.coerceAtLeast(0L))
    }

    fun noteStallReal(stalledMs: Long) {
        synchronized(lock) { realStalls++ }
        PerfTrace.record("playback.stall_real", stalledMs.coerceAtLeast(0L))
    }

    fun noteTrim(levelName: String, duringPlayback: Boolean) {
        synchronized(lock) {
            lastTrim = levelName
            if (duringPlayback) {
                trimsDuringPlayback++
                PerfTrace.recordCount("playback.trim_playing", 1L)
            }
        }
    }

    fun line(): String = synchronized(lock) {
        val neverReady = if (zapNeverReadyMs >= 0L) "${zapNeverReadyMs}ms" else "—"
        "live: active=$liveActive firstFrame=$firstFrame pos=${positionMs}ms " +
            "buf=${bufferedMs}ms quiet=${quietMs}ms watchdog=$watchdog " +
            "zap-never-ready=$neverReady stalls micro=$microStalls real=$realStalls " +
            "trim-playing=$trimsDuringPlayback trim-last=$lastTrim " +
            "preview-lease held=$previewHeld released=$previewReleased " +
            "at-tune=$previewAtTune tunes=$tuneCount"
    }

    fun resetForTest() {
        synchronized(lock) {
            previewHeld = 0
            previewReleased = 0
            previewAtTune = "none"
            tuneCount = 0
            liveActive = false
            firstFrame = false
            positionMs = 0L
            bufferedMs = 0L
            quietMs = 0L
            watchdog = "none"
            zapNeverReadyMs = -1L
            microStalls = 0
            realStalls = 0
            trimsDuringPlayback = 0
            lastTrim = "none"
        }
    }
}
