package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.util.Log
import android.util.TypedValue
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.player.AspectRatioRules
import com.kennyb1201.kbstream.data.player.AudioLanguageGuard
import com.kennyb1201.kbstream.data.player.HearingPreferenceRules
import com.kennyb1201.kbstream.data.player.LanguageMatch
import com.kennyb1201.kbstream.data.player.StreamUserAgent
import com.kennyb1201.kbstream.data.player.SystemCaptionRules
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.io.File

/**
 * The backup engine's picture: a SurfaceView that libmpv renders into.
 *
 * This is a driver, not a player UI — [MpvPlayerActivity] owns the controls,
 * the watch history and the scrobbling, exactly like the main player. What
 * lives here is mpv's own lifecycle, which is order-sensitive:
 *
 *  - options are set BEFORE init() (mpv_set_option_string only accepts them
 *    pre-initialize; afterwards the same call is a runtime property change),
 *    except the pair the reference player sets AFTER it — `force-window=no`
 *    and `idle=once` — which land between init() and the holder callback so
 *    that nothing can force a window before a surface exists and mpv cannot
 *    quit before the first loadfile arrives;
 *  - property observers are registered before init() too, matching the
 *    reference mpv-android player;
 *  - the video surface is attached from the SurfaceHolder callback — and, when
 *    the holder already has a live surface by the time [initialize] registers
 *    it, from [ensureSurfaceAttachedIfAlreadyAvailable], because a holder does
 *    not replay a create that already happened (NuvioTV's engine covers the
 *    same case the same way) — and every attach publishes the window's size as
 *    mpv's `android-surface-size` before `force-window=yes` can create the
 *    output, because the size update the holder would otherwise send never
 *    arrives on that path either (see [publishAttachedSurfaceSize]) — and the
 *    view's own layout publishes the same property for the one attach that can
 *    reach the output with no size at all ([onSizeChanged]) — and the
 *    video output is cycled with it in the reference player's order
 *    (`BaseMPVView` in mpv-android, the view Nuvio's working engine is built
 *    on): attach the surface, publish the size and `force-window=yes`, then
 *    either load the pending file (a FIRST creation, which is what
 *    [surfaceCreatedOnce] says — not whether a load is waiting, because the
 *    surface arrives before [load] does here — and the output is already
 *    configured as the option, so it is left alone) or `vo=<resolved output>`
 *    (recreation) — and on teardown `vo=null`, `force-window=no`,
 *    detachSurface, in that order. `vo=null` tears the output down while its
 *    surface still exists, and the property set on the next attach is what
 *    re-initializes the output against the new one; with neither, mpv keeps
 *    decoding while every frame goes to a surface that is gone — audio over a
 *    black screen, the frame count still climbing (see [surfaceCreated] and
 *    [surfaceDestroyed]). The `vo` OPTION in [applyOptions] is still what
 *    chooses the output, once, before init();
 *  - loadfile() is deferred until the surface is ATTACHED ([surfaceAttached]),
 *    not merely until the holder has one: a load that runs while mpv has no
 *    `wid` leaves mpv with a video track it never gets an output for, which on
 *    this stack is audio over a black screen with the decoder still running
 *    (`Both surface and native_window are NULL` — see [load]).
 *
 * mpv's callbacks arrive on its own event thread. Everything this class
 * forwards is posted to the main thread, because every listener updates views.
 */
class MpvPlayerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SurfaceView(context, attrs, defStyleAttr), SurfaceHolder.Callback,
    MpvEventObserver, MpvLogObserver {

    /*
     * The surface's place in the window's composition, raised at construction.
     *
     * It has to be HERE, not in [initialize]: `setZOrderMediaOverlay` is read
     * when the Surface is created, and this view is inflated with the Activity
     * - its surface can be up before [initialize] is even called, which is the
     * case that method covers with [ensureSurfaceAttachedIfAlreadyAvailable].
     * A call made after the create is a no-op.
     *
     * Why the flag at all. The Fire TV report is a picture the engine fully
     * believes it is showing - mpv holds the window (`wid` non-zero), the
     * GPU-backed output is open, frames are decoded and reported "shown" - with
     * nothing on the panel, and it is black with software decoding too, so
     * neither the decoder nor hwdec is the variable. What is left is where the
     * surface lands: at the DEFAULT z-order this view's surface goes in the
     * window's behind-the-window `MEDIA` layer, under a window that paints
     * opaque black edge to edge here (`mpv_root`, the load splash and the chrome
     * all do). `setZOrderMediaOverlay(true)` moves it to the `MEDIA_OVERLAY`
     * layer - above the window's own media surfaces, still BEHIND the window
     * itself - so the splash and the chrome keep painting over the picture.
     * That is the point of this one and not `setZOrderOnTop`, which would put
     * the video above this app's own controls instead.
     */
    init {
        setZOrderMediaOverlay(true)
    }

    /** A stream to play, with everything mpv needs to open it. */
    data class LoadRequest(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        /** Separate audio track URL (adaptive split streams), if any. */
        val audioUrl: String? = null,
        val startPositionMs: Long = 0L,
        /** B7: true when this load is a live tune gated by [tuneLease]. */
        val liveContent: Boolean = false,
        /** B7: captured tune lease, rechecked when a deferred load starts. */
        val tuneLease: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Lease? = null,
        /** B7: lifecycle/lease recheck evaluated again in [startPendingLoad]. */
        val startGuard: () -> Boolean = { true }
    )

    /**
     * One audio or subtitle track as mpv reports it.
     *
     * [position] and [trackCount] are set for AUDIO tracks only: the position
     * among the file's audio tracks and how many there are. They are what makes
     * an audio signature the same five-field shape the main player writes, so a
     * pick made here resolves there and vice versa (see [signature]).
     */
    data class Track(
        val id: Int,
        val type: String,
        val language: String?,
        val title: String?,
        val codec: String?,
        val channels: Int?,
        val selected: Boolean,
        val position: Int? = null,
        val trackCount: Int? = null,
        /** True for a track mpv added from outside the file (sub-add/audio-add). */
        val external: Boolean = false,
        /** G2: mpv's track-list/N/forced flag, or a title heuristic fallback. */
        val forced: Boolean = false
    ) {
        /**
         * The same four fields the main player's picker lists and stores
         * ("ENG • EAC3 • 6ch"), so a track remembered in one engine reads the
         * same in the other.
         */
        val label: String
            get() = listOfNotNull(
                language?.takeIf { LanguageMatch.canonical(it) != null }
                    ?.uppercase()?.takeIf { it.isNotBlank() },
                // E6: an audio track's own title names its role ("Commentary",
                // "Audio Description") so two same-language same-layout tracks
                // differ. Subtitle rows add their kind separately below, so
                // they keep the old shape.
                if (type == "audio") title?.trim()?.takeIf { it.isNotBlank() } else null,
                codec?.uppercase()?.takeIf { it.isNotBlank() },
                channels?.takeIf { it > 0 }?.let { "${it}ch" }
            ).joinToString(" • ").ifBlank { title ?: "Track #$id" }

        /**
         * The SUBTITLE picker row: [label] plus the KIND the track names.
         *
         * The track's own title is the only place an SDH, forced, commentary or
         * machine-translated track says so - the language tag never does - and
         * the main player's rows have carried these tags since the "which of
         * these English tracks is the right one" report (see
         * SubtitleTrackRules.pickerLabel). This engine listed them all as a bare
         * "ENG • SUBRIP", so the viewer had no way to tell them apart. Audio and
         * source rows are unchanged; only subtitle rows use this.
         */
        val subtitleLabel: String
            get() = listOfNotNull(label, SubtitleKindRules.tagText(title))
                .joinToString(" \u00b7 ")

        /**
         * The shape stored per title, built by the SAME rule the main player
         * uses ([PlayerTrackBridge.signatureOf]) so a pick is one memory rather
         * than two.
         *
         * Audio: `language|codec|channels|index|trackCount` — the full five
         * fields, exactly what Exo writes on a manual pick. This view used to
         * write three, which is why an MPV pick could not be position-matched by
         * the other engine and why a twin of the same codec and layout resolved
         * to whichever one came first (see the spec's "reported" case).
         *
         * Subtitles carry a fourth field, the KIND token ([subtitleKindKey]):
         * two same-language tracks (an SDH track and its regular twin) must
         * not collapse onto one signature, or the next episode reverts to
         * whichever comes first. The first three fields stay the shared
         * `language|codec|0` shape.
         */
        val subtitleKindKey: String
            get() = SubtitleKindRules.of(title)
                .joinToString("+") { it.lowercase() }
                .ifBlank { "regular" }

        val signature: String
            get() = if (type == "audio") {
                PlayerTrackBridge.signatureOf(
                    language = language,
                    codecs = codec,
                    channelCount = channels ?: 0,
                    index = position,
                    trackCount = trackCount
                )
            } else {
                // Subtitles carry their kind as a fourth field. The first three
                // fields stay the shared language|codec|0 shape.
                PlayerTrackBridge.signatureOf(
                    language = language,
                    codecs = codec,
                    channelCount = channels ?: 0
                ) + "|" + subtitleKindKey
            }
    }

    /** libmpv could not be loaded/created — the engine is unusable here. */
    var onEngineFailed: ((String) -> Unit)? = null

    /** Demuxer opened the file; [mediaTitle] is mpv's idea of its name. */
    var onFileLoaded: ((mediaTitle: String?) -> Unit)? = null

    /**
     * mpv's track list changed: the file's first list, or one that grew after
     * the open (a split stream's `audio-add`, a container index still being
     * built).
     *
     * The notification is bare ([MpvFormat.MPV_FORMAT_NONE]) - the list itself
     * is read through its property paths when it is needed - and it fires again
     * whenever a track is selected, because `selected` is part of the list.
     */
    var onTrackListChanged: (() -> Unit)? = null

    /** (positionMs, durationMs) — durationMs is 0 while still unknown. */
    var onProgress: ((Long, Long) -> Unit)? = null

    var onPausedChanged: ((Boolean) -> Unit)? = null

    var onBufferingChanged: ((Boolean) -> Unit)? = null

    /** Playback reached the end of the file (keep-open holds the last frame). */
    var onEnded: (() -> Unit)? = null

    /** The file never opened, or mpv gave up on it. */
    var onPlaybackError: ((String) -> Unit)? = null

    /**
     * A stream that HAD loaded ended well short of its end (see
     * [StreamEndRules.Verdict.DIED_MID_STREAM]).
     *
     * Deliberately separate from [onPlaybackError], which is the OPEN-failure
     * path: that one means this source's link is what failed, so the Activity
     * demotes the add-on and walks to the next source. A stream that played and
     * then died says nothing about the link - it is a dropped segment or an
     * exhausted reconnect - and must not cost a working add-on its place in the
     * ranked list.
     */
    var onStreamDied: ((String) -> Unit)? = null

    /**
     * The video track's frame rate, once mpv knows one.
     *
     * Offered to whatever matches the panel to the content (see
     * [FrameRateMatcher]). Fires at most twice per file — once when it loads,
     * and again if the video output is reconfigured — because the rate is a
     * property of the file, not of playback.
     */
    var onVideoFrameRateChanged: ((Double) -> Unit)? = null

    /**
     * The video output has been configured — mpv has a frame to draw.
     *
     * The mirror of the main player's `firstFrameRendered`, and the moment the
     * stall watchdog is allowed to start judging the session (see
     * [MpvPlayerActivity.armStallWatchdog]): before it, a slow first byte is a
     * legitimate wait, not a stall. May fire more than once for one file (a
     * resolution change reconfigure), which is harmless — each arming only
     * restarts the quiet window.
     */
    var onPictureReady: (() -> Unit)? = null

    private var initialized = false

    /**
     * Volatile because [event] runs on mpv's event thread while [release] runs
     * on the main thread: a stale read there is the END_FILE handler running
     * against a view that is already gone.
     */
    @Volatile
    private var released = false

    /** Set by [load] before the surface exists; consumed by [surfaceCreated]. */
    private var pendingLoad: LoadRequest? = null

    /**
     * True after the FIRST [surfaceCreated], which is what separates the first
     * attach from a recreation.
     *
     * Deliberately not `pendingLoad != null`. This view is created with the
     * Activity, so its surface arrives during startup and `load()` — the only
     * writer of [pendingLoad] — runs after it; on a first creation the pending
     * load is therefore still null, and a test on it reads first creation as
     * recreation. That is the `Set property: vo="gpu"` before `start-file` in
     * the field log of build 0.6.71 (sha c350dced).
     *
     * Not reset by [release()]: release is one-way — the Activity never
     * re-initializes a released view — and a NEW MpvPlayerView starts with this
     * flag false.
     */
    private var surfaceCreatedOnce = false

    /**
     * True while mpv holds this view's surface: [attachSurface] has run and no
     * [surfaceDestroyed] (or [release]) has taken it back.
     *
     * This, not `holder.surface.isValid`, is what [load] waits on. `isValid`
     * describes the Surface; it says nothing about whether mpv was ever handed
     * it, and the two come apart exactly when the attach is skipped — which is
     * what a holder that does not replay `surfaceCreated` produces. A load that
     * runs then opens the file against an mpv with `wid` still 0, and on the
     * `vo=mediacodec_embed` path mpv passes FFmpeg a null surface (`Both
     * surface and native_window are NULL`): frames decode (`Got First Frame
     * Ready`), nothing reaches the screen.
     */
    private var surfaceAttached = false

    /**
     * Resume position still to be applied after the file opens.
     *
     * The `start` option below is the fast path (the demuxer opens at that
     * position, with no flash of the opening frames), but it is a per-file
     * option that some network streams ignore. This is the fallback: a plain
     * seek once mpv reports the file loaded, issued only when the playhead did
     * not already land there.
     */
    private var pendingSeekMs = 0L

    // Volatile: set on the main thread by [startPendingLoad]/[load], read on
    // mpv's event thread by [event] to classify END_FILE.
    @Volatile
    private var fileLoaded = false

    /**
     * Whether this file's own end has already been reported.
     *
     * m17: `@Volatile` like the rest of the verdict's flags. It is written on
     * the main thread ([startPendingLoad], [load]) and on mpv's event thread
     * (the END_FILE handler), and read on the event thread to classify that same
     * event - the one flag in the set that was a plain `var`, so a stale read
     * could answer ENDED_NORMALLY for a stream that died mid-playback (no error
     * card, no retry) or the reverse.
     */
    @Volatile
    private var endNotified = false

    /**
     * True when the load now in flight is REPLACING a file that had loaded.
     *
     * Set by [startPendingLoad] from [fileLoaded] before it clears it, and
     * cleared when the replacement loads. It is what separates "the file we
     * asked to unload ended" (our own `loadfile replace`, no failure) from "the
     * file we asked for never opened" (a real open failure) - both arrive as
     * END_FILE with `fileLoaded` false, which is why the old handler read a
     * source switch as an unplayable source.
     */
    // Volatile: written on the main thread, read on mpv's event thread.
    @Volatile
    private var replacingPreviousFile = false

    /**
     * Whether the load in flight has been answered yet (FILE_LOADED, or an
     * END_FILE that was NOT one of ours). Set by [startPendingLoad], cleared by
     * both answers.
     */
    // Volatile: written on the main thread, read on mpv's event thread.
    @Volatile
    private var loadInFlight = false

    /**
     * How many END_FILE events still belong to loads a LATER load superseded.
     *
     * The gap this closes: two source pushes in a row issue two `loadfile`s
     * before either file can load, so mpv ends the first (never-opened) attempt
     * with a plain END_FILE - and [replacingPreviousFile], which only knew about
     * a file that had actually LOADED, no longer excused it. The verdict read
     * that as [StreamEndRules.Verdict.OPEN_FAILED], so the open-failure ladder
     * demoted the add-on of the source that was still opening and walked past
     * it. A counter, not a flag: three rapid loads owe two such events, and the
     * LAST load's own failure still has to reach the viewer.
     */
    // Volatile: written on the main thread, read on mpv's event thread.
    @Volatile
    private var supersededLoads = 0

    /**
     * True once [stopPlayback] has issued mpv's own `stop`, for an engine
     * handoff. Ends a LOADED file, so it is the second thing that has to read as
     * "we asked for this" rather than "the stream died".
     */
    // Volatile: written on the main thread, read on mpv's event thread.
    @Volatile
    private var stoppingDeliberately = false

    /**
     * mpv's own last error-level line, if it has said anything.
     *
     * A failed load reports as "this stream could not be played" and nothing
     * else: mpv knows whether that was a 403, an unsupported protocol or a
     * refused connection, and the only place it says so is its log. Kept so the
     * notice a viewer sees can name the actual reason instead of guessing.
     */
    // Volatile: written from the mpv event thread (logMessage) and the main
    // thread (startPendingLoad), read on the main thread when a failure notice
    // is built.
    @Volatile
    private var lastErrorLine: String? = null

    /**
     * The host of the stream the current load was for. Read only when the load
     * failed without mpv naming a reason, so the diagnostics tell WHICH stream
     * failed silently - the one fact a bare "no reason reported" throws away.
     */
    private var lastLoadHost: String? = null

    /**
     * mpv's recent error lines, newest last.
     *
     * The line that names why a stream will not open is logged just BEFORE the
     * generic "Failed to open <url>" that follows it, so keeping only the last
     * line kept the least informative line in the burst. Bounded, because only
     * the tail is ever read.
     */
    private val recentErrorLines = ArrayDeque<String>()

    /**
     * Serialises [recentErrorLines]: mpv's log callback APPENDS on the event
     * thread while [startPendingLoad] CLEARS on the main thread, and a
     * concurrent head/tail mutation corrupts the deque — an
     * ArrayIndexOutOfBoundsException on mpv's event thread kills the process.
     */
    private val recentErrorLinesLock = Any()

    private var durationSec: Double? = null

    /**
     * The height of the SURFACE mpv draws into, in pixels: 0 until it has been
     * measured.
     *
     * The subtitle size is computed against it (see
     * [SubtitleOverlayStyle.mpvFontSize]) because that is the height mpv scales
     * its cues with - the window, not the file. Sizing against the video's
     * height made a 2160p title's subtitles half size on a 1080-tall surface,
     * which is the "tiny subtitles in mpv" report.
     *
     * Kept in step with the one writer of `android-surface-size`
     * ([publishAndroidSurfaceSize]), so the number the size is computed from is
     * always the surface mpv was told about, including PiP and a mid-session
     * resize.
     */
    private var windowHeightPx = 0

    /**
     * The size index last applied, so a height arriving (or changing) can
     * re-apply the size alone - background and position do not depend on it.
     */
    private var subtitleSize = SubtitleOverlayStyle.SIZE_NEUTRAL

    /** True only while no viewer size override is stored (clean default look). */
    private var subtitleSizeIsDefault = false

    /**
     * Whether playback is paused, as mpv last reported it.
     *
     * Volatile: written on mpv's event thread (the `pause` property observer),
     * reset on main in [startPendingLoad]/[stopPlayback], read on main by
     * [isPaused] - the pause guard for the Up Next countdown. A stale read let
     * the countdown tick while paused (auto-advancing past the hold) or hold
     * while playing.
     */
    @Volatile
    private var pauseState = false

    /**
     * Whether mpv reported a cache stall it has not cleared.
     *
     * Volatile: written on mpv's event thread (the `paused-for-cache`
     * observer), read in that same callback - the only reader. Annotated with the
     * rest of the m17 set rather than for a second reader.
     */
    @Volatile
    private var cacheStall = false

    /**
     * The last playback position mpv reported, in ms.
     *
     * Volatile: written on mpv's event thread (`time-pos` observer), reset on
     * main in [startPendingLoad]/[stopPlayback], read on main by [positionMs] -
     * the resume position, the scrub target and the player position provider. A
     * stale read misplaces a resume or a scrub.
     */
    @Volatile
    private var lastPositionMs = 0L

    /**
     * The last duration mpv reported, in ms.
     *
     * Volatile: written on mpv's event thread (`duration` observer), reset on
     * main in [startPendingLoad]/[stopPlayback], read on main by [durationMs]
     * and by the file-loaded/ended diagnostics.
     */
    @Volatile
    private var lastDurationMs = 0L

    /** The hwdec chain applied at init (see [MpvHwdecRules]). */
    private var hwdecValue = MpvHwdecRules.HW

    /** Stored per-profile-device hardware decode choice (Batch E5). */
    private var hardwareDecodingEnabled = true

    // --- Audio tuning, mirroring the main player's AUDIO panel section ------
    //
    // The main player runs these three through its own PCM path
    // ([AudioDownmixProcessor]); here they are mpv's own properties and one
    // mpv audio filter. Same values, same option lists (they come from
    // [PlayerAudioTuning]), so the two panels cannot drift.

    /** Layout the output should carry: Auto / Stereo / 5.1. */
    private var downmixTarget = PlayerAudioTuning.DOWNMIX_AUTO

    /** Center (or phantom-center) lift: 0 off, 1 low, 2 high. */
    private var dialogueBoost = 0

    /** Extra output gain in dB, 0-15, applied in the `af` chain (see [applyAudioFilters]). */
    private var volumeBoostDb = 0

    /**
     * Night Mode: FFmpeg's Dynamic Audio Normalizer in the same `af` chain, or
     * absent. Global rather than per-title, so the panel's toggle and Settings'
     * row write the one pref.
     */
    private var nightMode = false

    /** C5: Night Mode strength, kept in step with the shared live tuning. */
    private var nightStrength = NightStrength.DEFAULT

    /**
     * The resolved `audio-channels` value for [downmixTarget], kept so the
     * open-time option ([applyOptions]) and any later change write the same
     * layout rather than re-deriving "Auto" against a different device answer.
     */
    private var audioChannelsOption = "stereo"

    /** Decode-vs-passthrough for this session (see [setAudioOutput]). */
    private var audioOutputMode = PlayerAudioTuning.AUDIO_OUTPUT_AUTO

    /** Whether the downmix / dialogue / volume chain is at its defaults here. */
    private var audioTuningNeutral = true

    /**
     * Multiplier over the boost, 0-1: the sleep timer's fade.
     *
     * Kept as its own factor because the two answer different questions - the
     * boost is how this *title* is mixed, the fade is how long is left tonight -
     * and because only one of them persists: the boost is remembered per show
     * (see PlayerTitlePrefs) while a fade left applied would open the next title
     * silent.
     */
    private var outputGain = 1f

    /**
     * Buffering profile: 0 balanced, 1 low latency.
     *
     * `cache` / `demuxer-max-bytes` are per-file mpv options, so a change made
     * while a film plays is honored by the next load rather than by this one -
     * which is what the panel row says.
     */
    private var bufferMode = 0


    /**
     * Languages this session wants, resolved by the activity (a title's
     * remembered choice, else the global Settings preference) and applied at
     * open time through `alang`/`slang`.
     */
    private var audioLanguage = ""
    private var subtitleLanguage = ""

    /**
     * Off / forced only / on, from Settings (see [SubtitleModeRules]). Applied
     * at open time: Off opens with subtitles disabled, Forced asks mpv for
     * forced (signs / foreign-dialogue) cues only, and On follows
     * [subtitleLanguage] through `slang`.
     */
    private var subtitleMode = SubtitleModeRules.DEFAULT

    /*
     * Every call below goes through [MpvBackend], the one file that names the
     * MPV library this app links - see `MpvEngineApi.kt`. There is deliberately
     * no handle field and no accessor in this class: the library's `create()`
     * returns Unit against a singleton, and the seam keeps exactly that shape.
     * Lifetime is the same either way - [initialize] creates and [release]
     * destroys, and the `initialized`/`released` guards keep a call off an
     * engine that is not up.
     */

    /**
     * Creates the mpv instance. Returns false when the engine is unavailable
     * here (native libraries missing, or a device below the library's floor —
     * [com.kennyb1201.kbstream.data.player.PlayerEngine] checks the API level
     * before we get called).
     */
    fun initialize(): Boolean {
        if (initialized) return true
        try {
            MpvBackend.create(context.applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "libmpv could not be loaded", t)
            com.kennyb1201.kbstream.data.player.MpvAvailability.recordUnavailable(context)
            onEngineFailed?.invoke(context.getString(R.string.player_mpv_engine_start_failed))
            return false
        }

        // applyOptions(), init() and the post-init pair run together: create()
        // above has already stood up the native instance, and if ANY of them
        // throws we must free it - otherwise every retry leaks another native
        // instance, and the box runs out of them.
        try {
            applyOptions()
            MpvBackend.init()
            // The reference player's post-init pair, in its order and its
            // place (`BaseMPVView.initialize`: init(), postInitOptions(), then
            // these two, then the holder callback). `force-window=no` because
            // forcing a window before a surface exists would mess up the video
            // output's own init, and `idle=once` so mpv stays up with nothing
            // to play until the first loadfile arrives. After init() so nothing
            // above can override them, and before the holder callback below,
            // which is the first moment a surface can appear.
            MpvBackend.setOptionString("force-window", "no")
            MpvBackend.setOptionString("idle", "once")
        } catch (t: Throwable) {
            Log.e(TAG, "libmpv could not initialize", t)
            runCatching { MpvBackend.destroy() }
            com.kennyb1201.kbstream.data.player.MpvAvailability.recordUnavailable(context)
            onEngineFailed?.invoke(context.getString(R.string.player_mpv_engine_start_failed))
            return false
        }

        MpvBackend.addObserver(this)
        // mpv's own account of a failed open (an HTTP status, a refused
        // connection) is only ever delivered here - see [logMessage].
        MpvBackend.addLogObserver(this)
        observeProperties()
        // `initialized` FIRST, and the holder callback LAST.
        //
        // The order is load-bearing. `holder.addCallback` can deliver a
        // `surfaceCreated` synchronously when the holder already has a surface,
        // and [surfaceCreated] opens with an `initialized` guard (it has to:
        // MpvBackend would throw against an instance that is not up). Setting
        // the flag after the registration drops exactly that callback, and a
        // dropped create is a surface mpv is never handed.
        initialized = true
        // LAST, deliberately: a surface can arrive the moment this is
        // registered, and [surfaceCreated] attaches it from there (and, on a
        // recreation, re-opens the video output) - everything above has to be
        // in place by then.
        holder.addCallback(this)
        // ...and the case the callback cannot cover: a surface that is ALREADY
        // up when this runs, for which the holder delivers no create at all
        // (see the helper). NuvioTV's engine calls the same thing in the same
        // place.
        ensureSurfaceAttachedIfAlreadyAvailable()

        // Which MPV library this build linked, once per session (see the MPV
        // library note in app/build.gradle.kts), named here so a field log says
        // which binary produced it. The `vo` is on the line beside it because
        // the two go together: this library's whole point is `gpu-next` +
        // libplacebo with `-Ddovi`, so a capture has to show that the resolved
        // output is the one it was built for.
        val startupVo = videoOutput()
        com.kennyb1201.kbstream.data.player.MpvAvailability.recordAvailable(context)
        Log.i(
            TAG,
            "MPV engine up · library=$MPV_LIBRARY vo=${startupVo.vo} " +
                "gpuContext=${startupVo.gpuContext ?: "none"} gpuApi=${startupVo.gpuApi ?: "none"}"
        )
        return true
    }

    /**
     * Plays [request]. Safe to call before the surface exists — the load is
     * held back until the surface is ATTACHED ([surfaceAttached]), which happens
     * in [surfaceCreated] or, for a surface the holder already had, at
     * [initialize] (see the class comment).
     */
    fun load(request: LoadRequest) {
        if (!initialized || released) return
        pendingLoad = request
        // The ATTACH, not the holder's own view of the Surface. `isValid`
        // describes the Surface and says nothing about mpv having been handed
        // it (see [surfaceAttached]); waiting on it here is what let the file
        // open against an mpv with `wid` still 0. This is the one condition
        // that makes "mpv has the surface whenever a file opens" hold on every
        // path.
        if (surfaceAttached) startPendingLoad()
    }

    /**
     * Ends the current file and gives its decoder back, WITHOUT tearing this
     * view down: the engine handoff's half of the switch (see
     * `MpvPlayerActivity.switchToExoPlayer`).
     *
     * Why it exists: mpv holds a real MediaCodec on the field boxes (the GPU
     * path is `vo=mediacodec_embed` with `--hwdec=mediacodec`, see
     * [MpvVideoOutput]), the decoder pool is one deep there, and this activity is
     * not stopped until the successor is fully up — so mpv kept decoding over
     * the successor's startup, playing two streams at once for a moment and, the
     * part that actually breaks playback, still holding the one decoder the
     * successor had to allocate. The opposite direction already releases its
     * engine first (see `NativePlayerActivity.handOffToMpv`).
     *
     * Deliberately not [release]: the Activity finishes the handoff whatever the
     * successor returns, but a released view cannot be re-initialized, and this
     * one may still be handed another file (a picker choice, a source retry) if
     * it does not.
     */
    fun stopPlayback() {
        if (!initialized) return
        // B5: a load that was waiting for a surface must not start afterwards
        // against the stopped/handed-off engine.
        pendingLoad = null
        stoppingDeliberately = true
        runCatching { MpvBackend.command("stop") }
            .onFailure {
                // No stop reached mpv, so no END_FILE is owed this flag: left
                // set, it would excuse the NEXT file's end as our own doing and
                // swallow a real failure.
                stoppingDeliberately = false
                Log.w(TAG, "stop for the engine handoff failed", it)
            }
        fileLoaded = false
        endNotified = false
        cacheStall = false
        pauseState = false
        lastPositionMs = 0L
        lastDurationMs = 0L
    }

    fun release() {
        if (released) return
        released = true
        pendingLoad = null
        // The reference player's destroy() order: stop the surface callbacks
        // FIRST, so no attach can arrive against an mpv instance that is about
        // to be destroyed.
        holder.removeCallback(this)
        if (initialized) {
            // destroy() clears the library's own observer lists too, but these
            // explicit removals stay: harmless, and they keep this class's
            // teardown legible next to the create side above.
            runCatching { MpvBackend.removeObserver(this) }
            runCatching { MpvBackend.removeLogObserver(this) }
            // Detach the surface before destroying the instance: mpv's
            // renderer must stop using the window first.
            runCatching {
                MpvBackend.setPropertyString("vo", "null")
                MpvBackend.detachSurface()
            }
            // mpv holds no surface from here on, so a load cannot be started
            // against this instance without one.
            surfaceAttached = false
            runCatching { MpvBackend.destroy() }
        }
        initialized = false
    }

    // --- Playback control ---------------------------------------------------

    fun togglePause() {
        if (!initialized) return
        runCatching { MpvBackend.command("cycle", "pause") }
    }

    fun setPaused(paused: Boolean) {
        if (!initialized) return
        runCatching { MpvBackend.setPropertyBoolean("pause", paused) }
    }

    fun seekTo(positionMs: Long) {
        if (!initialized) return
        val seconds = (positionMs.coerceAtLeast(0L) / 1000.0)
        // keyframes, not exact: these sources are mostly remote files whose
        // index mpv has only partially built, and an exact seek on those makes
        // the demuxer decode forward from the file start (or from nothing at
        // all). Landing on the preceding keyframe of a 10s GOP is invisible.
        runCatching { MpvBackend.command("seek", seconds.toString(), "absolute+keyframes") }
        endNotified = false
    }

    fun seekBy(deltaMs: Long) {
        if (!initialized) return
        runCatching { MpvBackend.command("seek", "${deltaMs / 1000.0}", "relative+keyframes") }
        endNotified = false
    }

    /** Current playhead in ms, from the last observed value. */
    fun positionMs(): Long = lastPositionMs

    fun durationMs(): Long = lastDurationMs

    /**
     * How much media mpv has cached AHEAD of the playhead, in ms.
     *
     * What the stall watchdog needs to tell a starved source from a slow one:
     * with a runway of cached media the picture can stop while the download is
     * still catching up, and re-opening the file then would throw that runway
     * away and ask a struggling host for more (see
     * [MpvPlayerActivity.tickStallWatchdog]).
     *
     * Read from mpv's demuxer cache: `demuxer-cache-time` is the timestamp of
     * the end of the cache, so ahead is that minus the playhead;
     * `demuxer-cache-duration` is mpv's own answer for the same question and is
     * the fallback for a build that does not expose the first. 0 when mpv
     * reports neither — an unknown cache must never read as "plenty buffered".
     */
    fun cacheAheadMs(): Long {
        if (!initialized || released) return 0L
        val cacheEnd = getPropertyDoubleOrNull("demuxer-cache-time")
        if (cacheEnd != null) {
            val ahead = (cacheEnd * 1000.0).toLong() - lastPositionMs
            if (ahead >= 0L) return ahead
        }
        val duration = getPropertyDoubleOrNull("demuxer-cache-duration") ?: return 0L
        return (duration * 1000.0).toLong().coerceAtLeast(0L)
    }

    fun isPaused(): Boolean = pauseState

    /**
     * Turns hardware decoding off (or back on) mid-file. This is the escape
     * hatch for the exact case that sends a stream here: a box that hands out
     * no more decoders only starts playing again once nothing is asking
     * MediaCodec for one.
     */
    fun setHardwareDecoding(enabled: Boolean) {
        hardwareDecodingEnabled = enabled
        hwdecValue = MpvHwdecRules.resolve(enabled, videoOutput().vo)
        // Batch E5: the Activity calls this BEFORE initialize(), so the choice
        // is stored and applyOptions() installs it as an option; a wedged box's
        // Software selection survives into the next session.
        if (!initialized) return
        runCatching { MpvBackend.setPropertyString("hwdec", hwdecValue) }
        Log.i(TAG, "hwdec set to $hwdecValue (hardware=$enabled preference=$hardwareDecodingEnabled)")
    }

    fun isHardwareDecoding(): Boolean = MpvHwdecRules.isHardware(hwdecValue)

    /**
     * Output layout: Auto / Stereo / 5.1, the main player's own three options.
     *
     * The value comes from [MpvAudioChains.downmixLayout], and Auto's answer is
     * the DEVICE's (see there): the two engines fold a film to the same layout
     * on the same box rather than one of them leaving 5.1 on a stereo TV.
     */
    fun setDownmix(target: Int) {
        downmixTarget = target
        audioChannelsOption = MpvAudioChains.downmixLayout(target, resolveDeviceMaxChannels(context))
        updateAudioTuningNeutral()
        refreshAudioSpdif()
        if (!initialized) return
        runCatching { MpvBackend.setPropertyString("audio-channels", audioChannelsOption) }
            .onFailure { Log.w(TAG, "audio-channels=$audioChannelsOption rejected", it) }
    }

    /**
     * Decode-vs-passthrough, the same [PlayerAudioTuning] preference the main
     * player honors, resolved for this session by the Activity and applied as an
     * open-time option (mpv fixes its decoders when the file opens).
     *
     * Before this, MPV always decoded to PCM, so the receiver users who asked
     * for the bitstream lost the option entirely on this engine - and, worse, the
     * two engines could disagree about what a title sounded like.
     *
     * [tuningNeutral] is the Activity's answer to "is the downmix / dialogue /
     * volume chain doing anything for this session": Auto passes the bitstream
     * through only while it is not, because passthrough never reaches the app's
     * PCM chain and would silently discard a change the viewer asked for. That is
     * exactly the rule [PlayerAudioTuning.requiresDecode] applies on the other
     * engine.
     */
    fun setAudioOutput(outputMode: Int, tuningNeutral: Boolean) {
        audioOutputMode = outputMode
        audioTuningNeutral = tuningNeutral
        refreshAudioSpdif()
    }

    /**
     * The `audio-spdif` value for this session: the encoded formats mpv may
     * hand to the output untouched, or an empty string to keep everything
     * decoded.
     */
    private fun audioSpdifSpec(): String =
        MpvAudioChains.audioSpdifSpec(audioOutputMode, audioTuningNeutral, nightMode)

    /**
     * Batch B5: the INFO panel reads the same spdif answer the session uses,
     * rather than reconstructing it from prefs.
     */
    fun audioSpdifSpecForInfo(): String = audioSpdifSpec()

    fun isNightModeEnabled(): Boolean = nightMode

    private fun updateAudioTuningNeutral() {
        audioTuningNeutral = downmixTarget == PlayerAudioTuning.DOWNMIX_AUTO &&
            dialogueBoost == 0 &&
            volumeBoostDb == 0 &&
            !nightMode
    }

    /**
     * Batch B1/B3: after init an option change is written as a property so the
     * next open (a restate reload) picks up the new spdif list.
     */
    private fun refreshAudioSpdif() {
        if (!initialized) return
        val spec = audioSpdifSpec()
        runCatching { MpvBackend.setPropertyString("audio-spdif", spec) }
            .onFailure { first ->
                runCatching { MpvBackend.setPropertyString("options/audio-spdif", spec) }
                    .onFailure { Log.w(TAG, "audio-spdif=$spec rejected", first) }
            }
    }

    /**
     * Dialogue lift, matching what the main player's chain does: a center
     * boost on a multichannel mix, and a mid (phantom-center) boost on a
     * stereo one - the only place dialogue can live in a 2.0 track.
     *
     * Applied through mpv's `pan` filter, built from the channel count mpv
     * reports for what is playing now, because the filter has to name the
     * channels it touches. A layout this does not have a spec for (mono, quad,
     * anything unusual) gets no filter at all rather than a spec mpv could
     * reject - silence would be a far worse answer than a gentle mix.
     */
    fun setDialogueBoost(level: Int) {
        dialogueBoost = level.coerceIn(0, PlayerAudioTuning.DIALOGUE_MAX)
        updateAudioTuningNeutral()
        refreshAudioSpdif()
        if (initialized) applyAudioFilters()
    }

    /**
     * Overall output gain, the counterpart of the main player's `linearGain`.
     *
     * Applied in the `af` chain ahead of a limiter (see [audioFilterSpec]) 
     * rather than on mpv's `volume` property, which has no limiter after it - 
     * that was the parity gap this closes: a boost on an already-hot stream
     * clipped here while the main player's chain rode it out.
     */
    fun setVolumeBoostDb(db: Int) {
        volumeBoostDb = db.coerceIn(0, 15)
        updateAudioTuningNeutral()
        refreshAudioSpdif()
        if (initialized) applyAudioFilters()
    }

    /**
     * Night Mode on/off, re-issuing the `af` chain like the other two knobs.
     *
     * mpv applies a filter chain by decoding, so turning it on also takes this
     * session out of passthrough; turning it off hands the chain back empty and
     * the next open passes the bitstream again. Heard within the buffer - this
     * engine has no tunnel to work around.
     */
    fun setNightMode(enabled: Boolean) {
        nightMode = enabled
        PlayerAudioTuning.nightMode = enabled
        updateAudioTuningNeutral()
        refreshAudioSpdif()
        if (initialized) applyAudioFilters()
    }

    /**
     * C4/C5: live strength change re-issues BOTH the `af` filter string and the
     * `audio-spdif` decode state it depends on (the same pair as the toggle).
     */
    fun setNightStrength(strength: NightStrength) {
        nightStrength = strength
        PlayerAudioTuning.nightStrength = strength
        refreshAudioSpdif()
        if (initialized) applyAudioFilters()
    }

    internal fun nightStrengthForInfo(): NightStrength = nightStrength

    /**
     * The sleep timer's fade, as a multiplier over the boost: 1 is "no fade",
     * and the timer walks it down to 0 over its last twenty seconds.
     */
    fun setOutputGain(fraction: Float) {
        outputGain = fraction.coerceIn(0f, 1f)
        applyVolume()
    }

    /**
     * Writes the one property mpv plays at: `volume`, boost and fade together.
     * `volume-max` is raised with the boost because mpv clips at it, and its
     * default 130 sits below every step above +2dB.
     */
    private fun applyVolume() {
        if (!initialized) return
        // The boost is NOT here any more: it rides the `af` chain ahead of its
        // limiter (see [applyAudioFilters]), which is the only order in which
        // the limiter can see the boosted samples. What is left is mpv's own
        // gain - the sleep timer's fade over unity - and that only ever goes
        // down, so nothing needs `volume-max` raised for it.
        val percent = VOLUME_NORMAL * outputGain
        runCatching {
            MpvBackend.setPropertyDouble("volume", percent)
        }.onFailure { Log.w(TAG, "volume=$percent rejected", it) }
    }

    /**
     * Buffering profile, from Settings' own value. Balanced keeps the 64 MB
     * cache this engine has always used; Low Latency drops the cache and the
     * read-ahead so a live channel is not sitting a buffer behind.
     */
    fun setBufferMode(mode: Int) {
        bufferMode = mode
        // Before init the value is picked up by applyOptions(); after it, mpv
        // takes the properties and honors them on the next file it opens.
        if (initialized) applyCacheOptions(mode)
    }

    /**
     * Adds a subtitle file mpv did not find in the container - the same
     * "open a file / search online" path the main player has. `select` makes it
     * the track in use, since picking one by hand means "show me this".
     */
    fun addExternalSubtitle(uri: String) {
        if (!initialized) return
        runCatching { MpvBackend.command("sub-add", uri, "select") }
            .onFailure { Log.w(TAG, "sub-add failed for $uri", it) }
    }

    /** Audio tracks mpv found in the file. */
    fun audioTracks(): List<Track> = tracksOfType("audio")

    /** Subtitle tracks mpv found in the file (embedded ASS/SSA included). */
    fun subtitleTracks(): List<Track> = tracksOfType("sub")

    /**
     * mpv's own name for what it is decoding, for the diagnostics log.
     *
     * Carries the resolved `vo` and the stream's colour matrix as well
     * (spec 2026-11-28, F1): the reconfigure line is the one the field paste
     * quotes to show WHICH output rendered the frame, and "the DV reshape never
     * ran because this session is not on `gpu-next`" is a branch the log has to
     * be able to prove or rule out. `vo` is read back as a property here - the
     * app only ever set it as an option, so nothing else confirms what mpv
     * resolved.
     */
    fun loadedFileDiagnostics(): String {
        val video = getPropertyStringOrNull("video-format") ?: "audio-only"
        val hwdec = getPropertyStringOrNull("hwdec-current") ?: "none"
        val vo = getPropertyStringOrNull("vo") ?: "none"
        val colorMatrix = getPropertyStringOrNull("video-params/colormatrix")
            ?.takeIf { it.isNotBlank() }
        return buildString {
            append("video=$video hwdec=$hwdec vo=$vo")
            if (colorMatrix != null) append(" cm=$colorMatrix")
        }
    }

    // --- Settings the panel drives ------------------------------------------

    /**
     * The languages this session wants, in the app's own tag form ("en").
     *
     * Called before [initialize] so they land as the `alang`/`slang` options
     * the demuxer honors at open time, and again later when the panel changes
     * them, as runtime properties (which act on the next file).
     */
    fun setLanguagePreferences(audio: String?, subtitle: String?) {
        audioLanguage = preferredLanguage(audio).orEmpty()
        subtitleLanguage = preferredLanguage(subtitle).orEmpty()
        if (!initialized) return
        runCatching {
            MpvBackend.setPropertyString("alang", audioLanguage)
            MpvBackend.setPropertyString("slang", subtitleLanguage)
        }
    }

    /**
     * The subtitle mode for the next load (see [SubtitleModeRules]). Set before
     * [initialize] so it lands in the open-time options; applied as a runtime
     * property too, so a later change acts on the next file the way `slang`
     * does.
     */
    fun setSubtitleMode(mode: Int) {
        subtitleMode = SubtitleModeRules.normalized(mode)
        if (!initialized) return
        runCatching {
            when (subtitleMode) {
                SubtitleModeRules.OFF -> MpvBackend.setPropertyString("sid", "no")
                SubtitleModeRules.FORCED -> {
                    // Both of the other modes have something to undo: OFF left
                    // `sid` deselected, and a FORCED mode with no track selected
                    // shows nothing. "auto" is mpv's own default selection.
                    MpvBackend.setPropertyString("sid", "auto")
                    MpvBackend.setPropertyString("sub-forced-only", "yes")
                }
                else -> {
                    // ON has to undo BOTH: the forced-only flag AND OFF's
                    // `sid=no`. Restoring only the flag left subtitles
                    // deselected, so a runtime OFF -> ON came back silent while
                    // the open-time option path looked identical - the same
                    // mode, two behaviours. "auto" is mpv's default selection.
                    MpvBackend.setPropertyString("sub-forced-only", "no")
                    MpvBackend.setPropertyString("sid", "auto")
                }
            }
        }
    }

    /** Playback speed; 1.0 is normal. */
    fun setSpeed(speed: Double) {
        if (!initialized) return
        runCatching { MpvBackend.setPropertyDouble("speed", speed) }
    }

    /** Audio delay in ms (`audio-delay` is kept in seconds). */
    fun setAudioDelayMs(ms: Int) {
        if (!initialized) return
        runCatching { MpvBackend.setPropertyDouble("audio-delay", ms / 1000.0) }
    }

    /** Subtitle delay in ms (`sub-delay`). */
    fun setSubtitleDelayMs(ms: Int) {
        if (!initialized) return
        runCatching { MpvBackend.setPropertyDouble("sub-delay", ms / 1000.0) }
    }

    /**
     * Selects the first audio track in [language]; blank hands the choice back
     * to mpv's `alang`.
     *
     * When the file carries no such track, the first track not KNOWN to be the
     * wrong language is taken instead, and only a file whose every track names
     * another language leaves mpv's own choice standing (false, as before).
     * This is the same rule the ExoPlayer engine applies
     * ([LanguageMatch.fallbackTrackIndex]): an untagged track might be the one
     * asked for, while a `rus` track certainly is not.
     *
     * It matters here because mpv's own `alang` match has the identical hole -
     * a track with no language tag never matches — so on a dual-audio EN/RU
     * release the open-time pass leaves whichever track the muxer flagged
     * DEFAULT (the Russian one) playing, and the preference looks ignored. The
     * open-time fast path is deliberately untouched; this runs once the track
     * list exists, from the activity's applyRememberedTracks.
     */
    /** Last remembered signature, for the audio-lang trace line. */
    var audioSignatureForTrace: String = ""

    fun selectAudioLanguage(language: String, storedSignature: String = ""): Boolean {
        if (!initialized) return false
        if (language.isBlank()) {
            runCatching { MpvBackend.setPropertyString("aid", "auto") }
            return true
        }
        val allTracks = audioTracks()
        // G4: only main audio can auto-arm; commentary and AD tracks are never
        // chosen by the language/fallback pass.
        val tracks = allTracks.filter { SystemCaptionRules.isMainAudioLabel(it.title) }
        val traceTracks = allTracks.joinToString(",") { t ->
            val lang = LanguageMatch.canonical(t.language) ?: "untagged"
            "$lang|${t.codec ?: "unknown"}|${t.channels ?: 0}"
        }
        val storedForTrace = storedSignature.ifBlank { audioSignatureForTrace }
        val match = tracks.firstOrNull { LanguageMatch.matches(language, it.language) }
        if (match != null) {
            runCatching { MpvBackend.setPropertyInt("aid", match.id) }
            PlaybackSessionTrace.note(
                AudioLanguageGuard.tracksTrace(
                    tracks = traceTracks,
                    chosen = LanguageMatch.canonical(match.language) ?: language,
                    seat = allTracks.indexOf(match),
                    reason = "language-tier",
                    stored = storedForTrace
                )
            )
            return true
        }
        val fallback = LanguageMatch.fallbackTrackIndex(tracks.map { it.language }, language)
        if (fallback == null) {
            // Every main track names a language, so nothing is knowable and
            // mpv's own choice is as good as any. (Commentary/AD-only files
            // land here too: nothing auto-arms.)
            Log.i(
                TAG,
                "no '$language' audio track in [" +
                    allTracks.joinToString(", ") { it.language ?: "untagged" } +
                    "]; keeping mpv's choice"
            )
            return false
        }
        val chosen = tracks[fallback]
        runCatching { MpvBackend.setPropertyInt("aid", chosen.id) }
        Log.i(
            TAG,
            "no '$language' audio track; picked track ${chosen.id} (" +
                (chosen.language ?: "untagged") + ")"
        )
        PlaybackSessionTrace.note(
            AudioLanguageGuard.tracksTrace(
                tracks = traceTracks,
                chosen = LanguageMatch.canonical(chosen.language) ?: "untagged",
                seat = allTracks.indexOf(chosen),
                reason = "avoid-known-wrong",
                stored = storedForTrace
            )
        )
        return true
    }

    /**
     * Selects the subtitle track in [language], or turns subtitles OFF when
     * the file carries none: a language preference must never silently show
     * the wrong track, which is what the main player does as well. Blank hands
     * the choice back to mpv's `slang`.
     *
     * Among the language matches the kind is ranked before first-wins - SDH,
     * then a regular translation, then a forced / signs track - so a file
     * whose first English track is forced no longer gets forced subtitles when
     * an SDH or regular track sits later in the list. It is the same order
     * [SubtitleTrackRules.choose] applies on the ExoPlayer engine, read here
     * from the title because MPV's [Track] has no forced flag; the last
     * `firstOrNull()` preserves the old first-match behavior when no title
     * names a kind. Explicit picks ([selectSubtitleTrack]) and the blank-
     * language `auto` path are untouched.
     */
    fun selectSubtitleLanguage(language: String): Boolean {
        if (!initialized) return false
        if (language.isBlank()) {
            runCatching { MpvBackend.setPropertyString("sid", "auto") }
            return true
        }
        val matches = subtitleTracks().filter { LanguageMatch.matches(language, it.language) }
        // No tagged match: an UNTAGGED track is the common case in rips, and it
        // is the viewer's own language far more often than not - so it is tried
        // before giving up, ranked by the shared table exactly as the language
        // bucket is. This is step 3 of the other engine's rule
        // ([SubtitleTrackRules.choose]): without it a rip whose subs carry no
        // language tag played with subtitles on ExoPlayer and with none here,
        // silently - the strict language filter matched nothing and subtitles
        // were simply switched off. G1: a foreign-only file reaches neither list
        // and turns subtitles off, matching Exo/bridge.
        val untagged = subtitleTracks().filter { LanguageMatch.canonical(it.language) == null }
        // rankedSubtitleMatch(matches) / untagged now go through one table so
        // a preferred forced track cannot beat an untagged honest one (G5).
        val match = rankedSubtitleMatch(
            matches + untagged,
            language,
            AppPreferences.getHearingPreference(context)
        )
        if (match == null) {
            // Nothing to show and nothing untagged to fall back on: turning
            // subtitles off here is the same "a preference must never silently
            // show the wrong track" rule as before, now only reached when there
            // really is no candidate.
            clearSubtitles()
            Log.i(TAG, "no '$language' subtitle track" + trackListText(subtitleTracks()) + "; subtitles off")
            return false
        }
        runCatching { MpvBackend.setPropertyInt("sid", match.id) }
        // The auto-pick is logged for the field: the main player has logged its
        // own selection since the "it keeps picking the wrong subtitle" reports,
        // and without this line the same report is undebuggable on this engine.
        Log.i(
            TAG,
            "Auto-selected subtitle: '$language' track=${match.id} " +
                "kind=${SubtitleKindRules.tagText(match.title) ?: "regular"} " +
                // The codec is the field check for the bitmap split (spec
                // 2026-11-29, F2): a picked track reading `codec=hdmv_pgs_subtitle`
                // on a file that also carries text means the split did not take
                // effect, and a codec not in [isBitmapCodec]'s set means the set
                // needs that variant.
                "codec=${match.codec ?: "unknown"} " +
                "title=${match.title ?: "untagged"} lang=${match.language ?: "untagged"}" +
                " match=${if (matches.isEmpty()) "untagged-bucket" else "language"}"
        )
        return true
    }

    /** The file's subtitle tracks as a log line: what was there to choose from. */
    private fun trackListText(tracks: List<Track>): String =
        if (tracks.isEmpty()) {
            " in this file"
        } else {
            " in [" + tracks.joinToString(", ") { track ->
                "${track.language ?: "untagged"}#${track.id}" +
                    (track.title?.let { " ($it)" } ?: "")
            } + "]"
        }

    /** Picks one specific audio track, for the panel's "this file" list. */
    fun selectAudioTrack(id: Int) {
        if (!initialized) return
        runCatching { MpvBackend.setPropertyInt("aid", id) }
    }

    fun selectSubtitleTrack(id: Int) {
        if (!initialized) return
        runCatching { MpvBackend.setPropertyInt("sid", id) }
    }

    fun clearSubtitles() {
        if (!initialized) return
        runCatching { MpvBackend.setPropertyString("sid", "no") }
    }

    /** True while a subtitle track is selected, for the panel's state. */
    fun subtitlesOn(): Boolean = subtitleTracks().any { it.selected }

    /**
     * Applies a track signature remembered for this title, through the SAME
     * tiered resolver the main player uses ([PlayerTrackBridge.resolveSignature]).
     * False when no tier matches: the stored track may simply not be in this
     * episode's file.
     *
     * The pair this replaced — exact string, then language + channel count — is
     * the defect the spec fixes: it never looked at the codec, so an untagged
     * dual-audio pick (Russian AC-3, English MP3) could only ever "match" by
     * chance of first-position, and a pick made here was invisible to the
     * position tier the other engine relies on. It also had no notion of a
     * seat, where the other engine treats one as the last resort.
     *
     * The false is a signal, not a verdict on what to play: the caller takes
     * over the choice with the language preference (see the activity's
     * applyRememberedTracks), because leaving mpv's own choice here is the
     * muxer's DEFAULT - the Russian track on a dual-audio EN/RU release.
     */
    fun applyRememberedAudioTrack(signature: String): Boolean {
        if (!initialized || signature.isBlank()) return false
        val tracks = audioTracks()
        // The resolver works on plain identities so both engines share one
        // implementation; the position it answers is an index into THIS list,
        // which is mpv's own track order.
        val identities = tracks.map { track ->
            PlayerTrackBridge.TrackIdentity(
                language = track.language,
                codecs = track.codec.orEmpty().lowercase(),
                channels = track.channels ?: 0,
                forced = track.forced
            )
        }
        val position = PlayerTrackBridge.resolveSignature(signature, identities)
        if (position == null) {
            PlayerTrackBridge.noteAudioMemoryMiss(signature, identities)
            return false
        }
        runCatching { MpvBackend.setPropertyInt("aid", tracks[position].id) }
        val traceTracks = tracks.joinToString(",") { t ->
            val lang = LanguageMatch.canonical(t.language) ?: "untagged"
            "$lang|${t.codec ?: "unknown"}|${t.channels ?: 0}"
        }
        val chosen = LanguageMatch.canonical(tracks[position].language) ?: "untagged"
        PlaybackSessionTrace.note(
            AudioLanguageGuard.tracksTrace(
                tracks = traceTracks,
                chosen = chosen,
                seat = position,
                reason = PlayerTrackBridge.rememberedReason(signature, identities[position]),
                stored = signature
            )
        )
        return true
    }

    /**
     * Applies a subtitle signature remembered for this title
     * ("language|codec|0"). Falls back to the signature's language when the
     * exact track is not in this episode's file, so a pick survives an encode
     * change. False when neither matches, and the caller then falls through to
     * the auto-pick rather than leaving mpv's own choice alone
     * (MpvPlayerActivity's [fallThroughToSubtitleAutoPick]).
     *
     * The language fallback is KIND-RANKED, not first-wins: the picker writes
     * the track the viewer actually chose, and the next episode of the same
     * show routinely carries several tracks in that language (SDH, forced,
     * signs, a commentary). Taking the first one could hand a viewer who chose
     * SDH a signs-only track while the button still read as their pick; the
     * same [rankedSubtitleMatch] the automatic pass uses keeps the kind.
     */
    fun applyRememberedSubtitleTrack(signature: String): Boolean {
        if (!initialized || signature.isBlank()) return false
        val tracks = subtitleTracks()
        val language = signature.split('|').getOrNull(0).orEmpty()
        val storedKind = signature.split('|').getOrNull(3)?.takeIf { it.isNotBlank() }
        val sameLanguage = tracks.filter { LanguageMatch.matches(language, it.language) }
        val match = tracks.firstOrNull { it.signature == signature }
            ?: storedKind?.let { kind -> sameLanguage.firstOrNull { it.subtitleKindKey == kind } }
            ?: rankedSubtitleMatch(sameLanguage, AppPreferences.getHearingPreference(context))
            ?: return false
        runCatching { MpvBackend.setPropertyInt("sid", match.id) }
        return true
    }

    /**
     * Aspect ratio, by the main player's own mode list (Fit / Zoom / Fill /
     * 16:9 / 4:3), so the button and the panel read the same in both engines.
     */
    fun setAspectMode(index: Int) {
        if (!initialized) return
        val settings = AspectRatioRules.mpvSettings(index)
        runCatching {
            MpvBackend.setPropertyString("video-aspect-override", settings.videoAspectOverride)
            MpvBackend.setPropertyBoolean("keepaspect", settings.keepAspect)
            MpvBackend.setPropertyDouble("panscan", settings.panscan)
        }
    }

    /**
     * What mpv is playing and how, for the info button. Empty before the
     * instance exists: reading a property off a handle that is not there yet is
     * a native call, not a Kotlin one, and runCatching cannot catch that.
     */
    /** The decoded video's pixel size, or 0 while nothing is open. */
    fun videoWidth(): Int = if (!initialized) 0 else getPropertyIntOrNull("video-params/w") ?: 0

    fun videoHeight(): Int = if (!initialized) 0 else getPropertyIntOrNull("video-params/h") ?: 0

    fun diagnostics(): String {
        if (!initialized) return ""
        val width = getPropertyIntOrNull("video-params/w") ?: 0
        val height = getPropertyIntOrNull("video-params/h") ?: 0
        val video = getPropertyStringOrNull("video-format")?.uppercase() ?: "AUDIO ONLY"
        val hwdec = getPropertyStringOrNull("hwdec-current") ?: "none"
        // The RESOLVED output and the stream's colour matrix (spec 2026-11-28,
        // F1). `vo` is set as an option, never read back anywhere else, so a
        // paste could not tell `gpu-next` from a fallback output - which is the
        // branch this diagnostic exists to name. The colour matrix is the other
        // half: it says whether the frame mpv handed over is still the profile-5
        // ICtCp one.
        val vo = getPropertyStringOrNull("vo")
        val colorMatrix = getPropertyStringOrNull("video-params/colormatrix")
        val audio = getPropertyStringOrNull("audio-codec")?.uppercase() ?: "—"
        // mpv's own video-bitrate, in bits per second (mpv's manual). It
        // updates per keyframe and can read as 0 until the first one arrives,
        // so it is appended only once it means something. The info readout
        // named the resolution and the codec but not the rate, which is the
        // number a viewer comparing two sources for the same film is looking
        // for.
        val bitrate = getPropertyIntOrNull("video-bitrate") ?: 0
        return buildString {
            if (width > 0 && height > 0) append("${width}×$height  •  ")
            append(video)
            if (bitrate > 0) append("  •  ${bitrate / 1_000} kbps")
            append("  •  decode: $hwdec")
            if (!vo.isNullOrBlank()) append("  •  output: $vo")
            if (!colorMatrix.isNullOrBlank()) append("  •  matrix: $colorMatrix")
            append("  •  audio: $audio")
        }
    }

    /**
     * One file's technical readout, as mpv reports it: the raw material for the
     * INFO panel's VIDEO and AUDIO rows (see [fileReport] and [MpvInfoLines]).
     *
     * Every field is nullable on purpose. mpv answers "no" to a property of a
     * component the file does not have at all — an audio-only stream has no
     * `video-format`, a stream with no audio has no channel count — and the
     * panel has to tell "this file has no video" apart from "this build could
     * not ask", which is exactly the difference between the value being null
     * and the read failing. [MpvInfoLines] renders either as a dash rather than
     * as the word "null".
     */
    data class FileReport(
        /** `video-format`: mpv's own name for the codec ("h264", "hevc"). */
        val videoFormat: String?,
        /** `video-params/w`, in pixels; 0 while mpv has not decoded a frame. */
        val width: Int,
        /** `video-params/h`, in pixels; 0 while mpv has not decoded a frame. */
        val height: Int,
        /** `hwdec-current`: the decoder actually in use ("mediacodec"). */
        val hwdec: String?,
        /**
         * `vo`: the video output mpv RESOLVED ("gpu-next", "mediacodec_embed"),
         * not the one the app asked for. Null before there is a frame.
         *
         * Read back rather than assumed: `applyOptions` sets it as an option,
         * so a build where the resolved output is a fallback looks identical in
         * every other field of this report (spec 2026-11-28, F1).
         */
        val vo: String? = null,
        /**
         * `video-params/colormatrix` ("bt.2020nc", "bt.709"). The Dolby Vision
         * half of the same question: a profile-5 frame mpv is passing through
         * still carries ICtCp in its parameters, and a green picture with a
         * correct matrix and a `gpu-next` output is a different branch from the
         * same picture with the right output missing entirely.
         */
        val colorMatrix: String? = null,
        /** `video-params/pixelformat` ("yuv420p10"). */
        val pixelFormat: String?,
        /** `video-params/primaries`: the colour space, HDR's `bt.2020`. */
        val primaries: String?,
        /** `video-params/gamma`: the transfer function, `pq` for HDR10. */
        val gamma: String?,
        /** `video-params/sig-peak`: the HDR peak, in nits. */
        val sigPeak: Double?,
        /** `video-bitrate`, bits per second; 0 until mpv has a keyframe to read. */
        val videoBitrate: Int,
        /**
         * `current-tracks/video/decoder`: the decoder mpv resolved for the
         * selected video track ("hevc", "h264"), or null on a build that does
         * not expose the field. Named beside [hwdec] because the two answer
         * different halves of "what is decoding this": which codec, and
         * whether it is on the hardware.
         */
        val videoDecoder: String? = null,
        /**
         * `current-tracks/video/dolby-vision-profile`, or null for a file that
         * is not Dolby Vision (or a container that does not say). The panel
         * needs it to tell DV content from plain HDR10 before it claims which
         * one the display engaged.
         */
        val dolbyVisionProfile: Int? = null,
        /**
         * `demuxer-cache-state/fw-bytes`: forward-buffered bytes, when mpv has
         * a cache. Null on a low-latency or uncached session - the panel omits
         * the byte row rather than printing 0.
         */
        val cacheBytes: Long? = null,
        /** `demuxer-max-bytes`: the cache target this session opened with. */
        val cacheTargetBytes: Int? = null,
        /**
         * `demuxer-cache-state/raw-input-rate`: the measured input rate in
         * bytes per second. This is mpv's own throughput number, distinct from
         * the file's `video-bitrate`.
         */
        val inputRateBps: Double? = null,
        /** `avsync`: audio-vs-video drift in seconds, mpv's own measurement. */
        val avsyncSec: Double? = null,
        /**
         * `demuxer-cache-duration`: seconds buffered ahead of the playhead.
         *
         * Null when mpv reports none (it has no cache, or the property is not
         * available on this build) - the panel says a dash rather than 0, which
         * would read as "buffered nothing" (2026-12-06, the live playback rows).
         */
        val cacheDurationSec: Double? = null,
        /** `estimated-vf-fps`: the rate mpv is actually releasing frames at. */
        val estimatedFps: Double? = null,
        /** `frame-drop-count`: mpv's own session total of dropped frames. */
        val frameDropCount: Int? = null,
        /** `speed`: the playback rate in force, 1.0 at normal speed. */
        val speed: Double? = null,
        /** `audio-codec`: what mpv is decoding the audio with ("eac3"). */
        val audioCodec: String?,
        /** `audio-params/channel-count`. */
        val audioChannels: Int?,
        /** `audio-params/samplerate`, in Hz. */
        val audioSampleRate: Int?,
        /** `audio-bitrate`, bits per second; null when mpv reports none. */
        val audioBitrate: Int?,
        /**
         * The selected subtitle track's label as mpv lists it, or null when
         * nothing is selected. Read from the track list rather than from `sid`:
         * the id names the track, and the panel has to name it to the viewer.
         */
        val subtitle: String?
    )

    /**
     * Reads this file's technical properties off mpv, or null before the
     * instance exists — reading a property off a handle that is not there yet
     * is a native call, not a Kotlin one, and `runCatching` cannot catch that
     * (the same reason [diagnostics] returns empty rather than a report).
     */
    fun fileReport(): FileReport? {
        if (!initialized) return null
        val selectedSubtitle = subtitleTracks().firstOrNull { it.selected }
        return FileReport(
            videoFormat = getPropertyStringOrNull("video-format"),
            width = getPropertyIntOrNull("video-params/w") ?: 0,
            height = getPropertyIntOrNull("video-params/h") ?: 0,
            hwdec = getPropertyStringOrNull("hwdec-current"),
            vo = getPropertyStringOrNull("vo"),
            colorMatrix = getPropertyStringOrNull("video-params/colormatrix"),
            pixelFormat = getPropertyStringOrNull("video-params/pixelformat"),
            primaries = getPropertyStringOrNull("video-params/primaries"),
            gamma = getPropertyStringOrNull("video-params/gamma"),
            sigPeak = getPropertyDoubleOrNull("video-params/sig-peak"),
            videoBitrate = getPropertyIntOrNull("video-bitrate") ?: 0,
            videoDecoder = getPropertyStringOrNull("current-tracks/video/decoder"),
            dolbyVisionProfile = getPropertyIntOrNull("current-tracks/video/dolby-vision-profile"),
            cacheBytes = getPropertyDoubleOrNull("demuxer-cache-state/fw-bytes")
                ?.takeIf { it.isFinite() && it >= 0.0 }
                ?.toLong(),
            cacheTargetBytes = getPropertyIntOrNull("demuxer-max-bytes"),
            inputRateBps = getPropertyDoubleOrNull("demuxer-cache-state/raw-input-rate"),
            avsyncSec = getPropertyDoubleOrNull("avsync"),
            cacheDurationSec = getPropertyDoubleOrNull("demuxer-cache-duration"),
            estimatedFps = getPropertyDoubleOrNull("estimated-vf-fps"),
            frameDropCount = getPropertyIntOrNull("frame-drop-count"),
            speed = getPropertyDoubleOrNull("speed"),
            // The field-proven property first: `audio-codec` is what this
            // engine's own field logs have reported since the first MPV build,
            // with mpv's documented `audio-codec-name` as the fallback for a
            // build where the deprecated alias has been dropped.
            audioCodec = getPropertyStringOrNull("audio-codec")
                ?: getPropertyStringOrNull("audio-codec-name"),
            audioChannels = getPropertyIntOrNull("audio-params/channel-count"),
            audioSampleRate = getPropertyIntOrNull("audio-params/samplerate"),
            audioBitrate = getPropertyIntOrNull("audio-bitrate"),
            subtitle = selectedSubtitle?.label
        )
    }

    /**
     * Subtitle size / background / position, the app's three-step controls.
     * Text tracks only: an ASS track keeps the styling its author shipped (see
     * [applyOptions]), and nothing here picks an ASS option - mpv does not let
     * `sub-font-size` restyle a script's own typesetting.
     */
    fun applySubtitleAppearance(
        size: Int,
        background: Int,
        position: Int,
        color: Int = SubtitleOverlayStyle.DEFAULT_COLOR,
        edge: Int = SubtitleOverlayStyle.DEFAULT_EDGE,
        opacity: Int = SubtitleOverlayStyle.DEFAULT_OPACITY,
        typeface: Int = SubtitleOverlayStyle.DEFAULT_TYPEFACE,
        sizeIsDefault: Boolean = false
    ) {
        // The size is COMPUTED, not a fixed table: mpv draws its own cues at a
        // scale sized against the WINDOW it renders into (720-reference), while
        // the main player paints text cues at 11 / 14 / 18 / 22sp against the
        // display's density, so the same setting came out a different size here
        // - and a different one again per video resolution. Remembered so a
        // surface size that arrives later can re-apply this index (see
        // applySubtitleFontSize).
        subtitleSize = size
        subtitleSizeIsDefault = sizeIsDefault
        applySubtitleFontSize()
        // Colour, edge and opacity are shared with Exo's text renderer.
        styleOption("sub-color", SubtitleOverlayStyle.argbHex(color, opacity))
        styleOption("sub-border-color", SubtitleOverlayStyle.OUTLINE_COLOR_MPV)
        styleOption("sub-shadow-color", SubtitleOverlayStyle.SOFT_SHADOW_COLOR_MPV)
        styleOption("sub-border-style", "outline-and-shadow")
        styleOption("sub-align-x", "center")
        styleOption("sub-align-y", "bottom")
        when (edge) {
            SubtitleOverlayStyle.EDGE_OUTLINE -> {
                // Thin ~2px black-alpha outline; only a minimal soft shadow.
                styleOption("sub-border-size", "2")
                styleOption("sub-shadow-offset", "1")
            }
            SubtitleOverlayStyle.EDGE_SHADOW -> {
                styleOption("sub-border-size", "0")
                styleOption("sub-shadow-offset", "1")
            }
            else -> {
                styleOption("sub-border-size", "0")
                styleOption("sub-shadow-offset", "0")
            }
        }
        when (typeface) {
            1 -> {
                styleOption("sub-font", "serif")
                styleOption("sub-bold", "no")
            }
            2 -> {
                styleOption("sub-font", "monospace")
                styleOption("sub-bold", "no")
            }
            else -> {
                styleOption("sub-font", "sans-serif")
                styleOption("sub-bold", "yes")
            }
        }
        // The three fills are the main player's three, to the byte
        // (NativePlayerActivity.renderText paints 0x80000000, 0xE5000000 and
        // 0xB3000000). None is a transparent window, never a box: the outline
        // supplies readability on bright scenes.
        when (background) {
            1 -> styleOption("sub-back-color", "#80000000")
            2 -> styleOption("sub-back-color", "#E5000000")
            3 -> styleOption("sub-back-color", "#B3000000")
            else -> styleOption("sub-back-color", "#00000000")
        }
        // MPV bitmap scale: same shrink-only fraction rule as Exo, and the
        // untouched clean default keeps authored bitmap pixels (scale 1).
        val bitmapSelected = subtitleTracks().firstOrNull { it.selected }
            ?.let { track -> isBitmapCodec(track) } == true
        val surfaceHeight = windowHeightPx.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels
        styleOption(
            "sub-scale",
            if (bitmapSelected) {
                SubtitleOverlayStyle.mpvBitmapScaleForSize(
                    size,
                    surfaceHeight,
                    resources.displayMetrics.scaledDensity,
                    sizeIsDefault
                ).toString()
            } else {
                "1"
            }
        )
        // Position bands use the Exo heights, so Mid/High land in the same
        // band on both engines instead of sitting far higher here.
        styleOption(
            "sub-pos",
            SubtitleOverlayStyle.mpvSubPosForPosition(position).toString()
        )
    }

    /**
     * Batch I2: dims text/ASS subtitles under the same HDR overlay setting,
     * off by default. mpv's sub-opacity is a percentage; 100 is unchanged.
     */
    fun setSubtitleHdrDim(
        dimmed: Boolean,
        level: PlayerHdrDim.Level = PlayerHdrDim.Level.STANDARD
    ) {
        val opacity = (PlayerHdrDim.subtitleAlpha(dimmed, level) * 100f).toInt().coerceIn(0, 100)
        styleOption("sub-opacity", opacity.toString())
    }

    /**
     * Writes `sub-font-size` for [subtitleSize] and the height in hand.
     *
     * Kept apart from [applySubtitleAppearance] because a height that arrives
     * (the first frame, or a resolution switch mid-stream) changes ONLY the
     * size: background and position were already applied and re-writing them
     * would be a second, pointless style change.
     *
     * `COMPLEX_UNIT_SP` resolves through the display's scaled density, so that
     * is what the sp step is converted with - the same conversion the main
     * player's `renderText` gets from `setTextSize(COMPLEX_UNIT_SP, ...)`.
     */
    private fun applySubtitleFontSize() {
        val pixelsPerSp = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            1f,
            resources.displayMetrics
        )
        // The measured surface when there is one; before layout the display's
        // height is the closest honest stand-in for the window this will get -
        // a fixed step table would be wrong by the panel's own ratio.
        val windowHeight = windowHeightPx.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels
        val font = if (subtitleSizeIsDefault) {
            // Clean photo-relative default (5.33% frame height), only while no
            // explicit viewer size is stored.
            SubtitleOverlayStyle.mpvDefaultFontSize()
        } else {
            SubtitleOverlayStyle.mpvFontSize(subtitleSize, pixelsPerSp, windowHeight)
        }
        styleOption("sub-font-size", font.toString())
        val bitmapSelected = subtitleTracks().firstOrNull { it.selected }
            ?.let { track -> isBitmapCodec(track) } == true
        if (bitmapSelected) {
            styleOption(
                "sub-scale",
                SubtitleOverlayStyle.mpvBitmapScaleForSize(
                    subtitleSize,
                    windowHeight,
                    pixelsPerSp,
                    subtitleSizeIsDefault
                ).toString()
            )
        }
    }

    /**
     * Sets a per-load mpv option, falling back to a runtime property when the
     * option form is refused.
     *
     * `setOptionString` reports an mpv error code instead of throwing, so a
     * refusal used to be entirely silent - headers that never reached mpv
     * looked exactly like headers the host rejected, and both look like "this
     * stream could not be played". A refusal is at least named in the log; the
     * VALUE is not, because a header field can carry a Cookie or a token.
     */
    private fun setStreamOption(name: String, value: String) {
        val code = runCatching { MpvBackend.setOptionString(name, value) }.getOrDefault(-1)
        if (code == 0) return
        runCatching { MpvBackend.command("set", name, value) }
        Log.w(TAG, "mpv refused the $name option (code $code); set it as a property instead")
    }

    /** A subtitle style option before init, the same thing as a property after. */
    private fun styleOption(name: String, value: String) {
        if (initialized) {
            runCatching { MpvBackend.setPropertyString(name, value) }
        } else {
            runCatching { MpvBackend.setOptionString(name, value) }
        }
    }

    // --- mpv configuration --------------------------------------------------

    /**
     * Stages the bundled Mozilla CA roots for mpv and returns their file path,
     * or null when they cannot be staged.
     *
     * libmpv on Android has no access to the system trust store, so with
     * `tls-verify=yes` and ZERO trust roots EVERY https handshake fails with
     * "unable to get local issuer certificate" - and every source this app
     * plays is an https debrid link, so switching verification on without a CA
     * bundle broke all playback. mpv's own default (no `tls-verify`) is to not
     * check, which is why the explicit option was the whole cause.
     *
     * The roots ship in assets (see `app/src/main/assets/cacert.pem`) and are
     * copied to a real file because mpv's `tls-ca-file` needs a filesystem
     * path. The copy is refreshed when the asset's size differs, so a newer
     * build's bundle replaces a stale copy on disk.
     */
    private fun prepareTlsCaFile(): String? {
        // Already staged this process: reuse it rather than re-reading the
        // asset on the main thread for every view that initializes.
        stagedCaPath?.let { path -> if (File(path).isFile) return path }
        return runCatching {
            val dest = File(context.filesDir, CA_FILE_NAME)
            val assetBytes = context.assets.open(CA_ASSET_NAME).use { it.readBytes() }
            if (!dest.isFile || dest.length() != assetBytes.size.toLong()) {
                dest.writeBytes(assetBytes)
            }
            dest.absolutePath.takeIf { dest.isFile && dest.length() > 0L }
        }.onFailure {
            Log.w(TAG, "CA roots could not be staged from assets", it)
        }.getOrNull()?.also { stagedCaPath = it }
    }

    /**
     * The video output this session opens with — the stored mode resolved
     * against this device (see [MpvVideoOutput]).
     *
     * Two readers, one value. [applyOptions] sets it as the OPTION before init()
     * — the session's configuration — and [surfaceCreated] re-opens it as a
     * PROPERTY when it is re-creating (no pending load), because
     * [surfaceDestroyed] nulls the output on the way out. Both are the same
     * resolution on purpose: a cycle that re-opened a different output than the
     * session configured would be a second, silent mode change.
     */
    private fun videoOutput(): MpvVideoOutput.Settings = MpvVideoOutput.resolve(
        AppPreferences.getMpvVoMode(context),
        Build.MANUFACTURER,
        Build.MODEL,
        Build.DEVICE
    )

    private fun applyOptions() {
        // No user config: this is a fallback engine, and an mpv.conf picked up
        // from the device would change behavior between boxes.
        MpvBackend.setOptionString("config", "no")
        MpvBackend.setOptionString("terminal", "no")
        MpvBackend.setOptionString("ytdl", "no")
        // mpv's own UI is off: these controls are the app's.
        MpvBackend.setOptionString("osc", "no")
        MpvBackend.setOptionString("osd-level", "0")
        MpvBackend.setOptionString("input-default-bindings", "no")
        MpvBackend.setOptionString("input-vo-keyboard", "no")

        // Playback speed over scaler quality, from mpv's own built-in profile -
        // bilinear scaling, no dithering, no downscaling correction, no sigmoid
        // upscaling, no HDR peak computation: all of it GPU work this class of
        // box cannot spare on a 4K release (the profile the reference Android
        // player ships with). It names no `vo`, no GPU context and no decoder,
        // so the device-resolved output below still decides those. Set before
        // them because a profile applies the options it names at the moment it
        // is set, and this one only ever fills in knobs nothing here sets.
        MpvBackend.setOptionString("profile", "fast")

        // Android video output, resolved for THIS device and the stored
        // override rather than pinned (see [MpvVideoOutput]): the 6.51
        // library swap fixed black screen on one box and introduced it on
        // another, so which `vo` and which GPU settings work is a property of
        // the box. The GPU path is `gpu-next` - the output the AAR this build
        // links is built for, whose libplacebo carries `-Ddovi=enabled` and
        // therefore performs the Dolby Vision reshape `vo=gpu` does not. The
        // MediaCodec path deliberately sets no `gpu-*` option at all - there is
        // no GPU context to name when the decoder writes to the Surface
        // directly, and naming one is the mismatch the stalled boxes choke on.
        val vo = videoOutput()
        MpvBackend.setOptionString("vo", vo.vo)
        vo.gpuContext?.let { MpvBackend.setOptionString("gpu-context", it) }
        // Only name the API when the resolver resolved one. When null the GPU
        // path's gpuApi is left unset, so mpv resolves gpu-api on its own from
        // the context — leave it on the default rather than handing mpv a value
        // it could override away from what the driver picks. The guard already
        // makes this correct: the new OPENGL settings surface no gpuApi, so
        // neither applyOptions nor attachSurface sets gpu-api.
        vo.gpuApi?.let { MpvBackend.setOptionString("gpu-api", it) }
        if (vo.openglEs) MpvBackend.setOptionString("opengl-es", "yes")
        // HDR pass-through on the GPU path, which is the whole difference between
        // "the file's grade reaches the TV" and "mpv tone-mapped it to SDR":
        // gpu-next's `target-colorspace-hint` hands the frame's colour space to
        // the display instead of always converting to sRGB. It is the option
        // that decides DV/HDR output, and it is a no-op wherever the backend
        // cannot signal (libmpv's Android EGL context does not set a data space
        // at all, so an EGL session stays tone-mapped SDR; the Vulkan output
        // mode in Settings is the one this can take effect on). Set only for
        // gpu-next - it is a gpu-next option, and the MediaCodec path has no GPU
        // output to hint to.
        if (vo.vo == AppPreferences.MPV_VO_GPU_NEXT) {
            MpvBackend.setOptionString("target-colorspace-hint", "yes")
        }
        // The field test's line: which mode was stored, which device it was
        // resolved on, and what that came out as.
        Log.i(
            TAG,
            "MPV vo mode=${AppPreferences.getMpvVoMode(context)} device=${Build.MODEL} " +
                "vo=${vo.vo} gpuApi=${vo.gpuApi ?: "none"} openglEs=${vo.openglEs}"
        )

        // Decoding: the stored hardware choice, resolved against this session's
        // output. mediacodec_embed pins zero-copy mediacodec so software can
        // never leave audio over a black screen (Batch E5).
        hwdecValue = MpvHwdecRules.resolve(hardwareDecodingEnabled, vo.vo)
        MpvBackend.setOptionString("hwdec", hwdecValue)
        // `all`, not an allowlist. An allowlist only ever narrows the ATTEMPT
        // set: a codec the box's MediaCodec exposes but the list omits (VP9
        // Profile 2 10-bit, AV1 film grain, VC-1, extra DV profiles, codecs
        // added later) never got a hardware attempt at all. The `hwdec` chain
        // above is unchanged, so `all` widens only what is TRIED — a codec the
        // box cannot do in hardware still falls through mediacodec →
        // mediacodec-copy → software → `no`, which is the same failure mode
        // every codec had before. Mpv∞ sets this too.
        MpvBackend.setOptionString("hwdec-codecs", "all")

        // Audio: MediaPlayer-style role so a TV or receiver treats this like
        // any other media session.
        MpvBackend.setOptionString("ao", "audiotrack,opensles")
        MpvBackend.setOptionString("audio-set-media-role", "yes")
        // Output layout and decode-vs-passthrough, both from the same
        // preferences the main player reads (see [setDownmix] and
        // [setAudioOutput]). Open-time here on purpose: the layout is what mpv
        // builds its conversion chain around, and `audio-spdif` decides which
        // decoders exist for the file at all. The Activity sets both before
        // [initialize], so the very first file already opens with the viewer's
        // choice rather than mpv's default.
        MpvBackend.setOptionString("audio-channels", audioChannelsOption)
        MpvBackend.setOptionString("audio-spdif", audioSpdifSpec())

        // Networking. A dead host should fail in half a minute instead of
        // sitting on a spinner, and TLS is verified against the BUNDLED Mozilla
        // roots: libmpv cannot read Android's trust store, so `tls-verify=yes`
        // with no `tls-ca-file` makes every https handshake fail with
        // "unable to get local issuer certificate" (see [prepareTlsCaFile]).
        // When the roots cannot be staged, verification is turned OFF instead -
        // unverified playback beats no playback.
        val caFile = prepareTlsCaFile()
        if (caFile != null) {
            MpvBackend.setOptionString("tls-ca-file", caFile)
            MpvBackend.setOptionString("tls-verify", "yes")
        } else {
            Log.w(TAG, "no CA bundle available; disabling mpv TLS verification")
            MpvBackend.setOptionString("tls-verify", "no")
        }
        MpvBackend.setOptionString("network-timeout", "30")

        // The identity the app plays as. mpv asks as `mpv/<version>` by
        // default, which the hosts this app streams from routinely refuse -
        // and because the ExoPlayer path sends the browser agent below, the
        // same stream played in the main player and failed here, presenting as
        // "this stream could not be played" on every press of Switch Player.
        // A source that names its own agent overrides this per load.
        MpvBackend.setOptionString("user-agent", StreamUserAgent.DEFAULT)

        // Caching: mpv's defaults are sized for a desktop; 64 MB matches what
        // the reference Android player uses. Low Latency (the panel's own
        // Network buffer row) trades that for a small read-ahead instead.
        applyCacheOptions(bufferMode)

        // Buffering resilience (Mpv∞'s proven recipe). Without these, a single
        // dropped connection or a failed seek-reopen stalls network playback
        // permanently - the spinner that never ends - and a marginal network
        // stutters instead of riding through. None of it makes a source faster
        // than the bitrate it needs; it is the TRANSIENT stalls it changes.
        //
        // When the cache runs thin, pause briefly and refill instead of
        // stuttering through it. In low-latency mode above `cache=no`, so there
        // is nothing to pause on and live behavior is as it was.
        //
        // The wait is 8s - not mpv's 1s default, and not the 2s this used to
        // be. That resume threshold WAS the field bug (Onn 4K Plus, 2026-10-15):
        // the log showed 7 buffering events, every post-stall refill lasting
        // ~2s before playback resumed and re-entered buffering, and 2 was
        // exactly `cache-pause-wait`. Each resume now starts with 8s of
        // cushion, so one real pause replaces several pause/stall cycles. The
        // byte budget still binds first - 64 MB is ~40s at 1080p - so this
        // changes how often a stall happens, not how much memory the engine
        // may use.
        MpvBackend.setOptionString("cache-pause", "yes")
        MpvBackend.setOptionString("cache-pause-wait", "8")
        // Prefill those same 8s before the first frame and after every seek,
        // instead of starting (or restarting) on a thin cache; mpv fires this
        // on a seek-restart too, and the field run did two startup seeks
        // (resume, then the subtitle refresh). The manual recommends
        // `cache-secs` around `cache-pause-wait` when this is on; `cache-secs`
        // is effectively unbounded by default here and the byte cap binds
        // first, so it needs no value of its own.
        MpvBackend.setOptionString("cache-pause-initial", "yes")
        // One second of audio-device buffer. The same field log carried "Audio
        // device underrun detected", which is exactly what mpv #13189 reports
        // and what `--audio-buffer=1` resolves. Audio only: the video output
        // and the cache are untouched by it.
        MpvBackend.setOptionString("audio-buffer", "1")
        // Deliberately NOT set here: `demuxer-hysteresis-secs`. It was the
        // lowest-confidence knob of the 2026-10-15 spec and was dropped - it
        // cannot turn a stall into a failure (`cache-pause` remains the underrun
        // safety net), so it could only be neutral or helpful, and the field
        // evidence does not establish that the readahead burst pattern - rather
        // than the resume threshold above - is the limiter. Revisit it only
        // with evidence, on its own change.
        // HLS: adapt the variant to the network instead of pinning the heaviest
        // and stalling when it cannot keep up.
        MpvBackend.setOptionString("hls-bitrate", "no")
        // Recover boundedly from transient HTTP/TLS disconnects.
        // demuxer-lavf-o covers demuxer-internal opens (HLS/DASH segments) ...
        MpvBackend.setOptionString(
            "demuxer-lavf-o",
            "http_persistent=0,reconnect=1,reconnect_on_network_error=1," +
                "reconnect_streamed=1,reconnect_delay_max=5,reconnect_max_retries=5," +
                "reconnect_delay_total_max=20"
        )
        // ... and stream-lavf-o covers the primary http(s) open, without which
        // one dropped connection or failed seek-reopen stalls network playback
        // forever. `reconnect_max_retries` with the delay caps is what keeps
        // recovery BOUNDED: a truly dead source still fails - and still reports
        // why through the mpv log observer - instead of retrying forever, and a
        // legitimate VOD EOF is untouched (this is reconnect-on-error, not
        // reconnect-at-eof).
        MpvBackend.setOptionString(
            "stream-lavf-o",
            "reconnect=1,reconnect_on_network_error=1,reconnect_on_http_error=5xx," +
                "reconnect_streamed=1,reconnect_delay_max=5,reconnect_max_retries=5," +
                "reconnect_delay_total_max=20"
        )
        // FFmpeg's AVIO read buffer on the demuxer path: 2 MB instead of
        // FFmpeg's small default, so a bursty CDN refills the cache in fewer,
        // larger reads on a high-bitrate stream. Deliberately the lavf-scoped
        // knob and not mpv's generic `stream-buffer-size`: the primary http(s)
        // open goes through lavf (see the stream-lavf-o note above), so
        // `stream-buffer-size` would not touch this path at all.
        MpvBackend.setOptionString("demuxer-lavf-buffersize", "2097152")
        // When the renderer cannot keep up, drop the late frames instead of
        // building up long-term jitter. `vo` only drops frames the video output
        // was already going to miss - it is never pre-emptive.
        MpvBackend.setOptionString("framedrop", "vo")

        // Playback shape. keep-open holds the last frame at EOF so the
        // activity can offer the next episode; save-position-on-quit is off
        // because watch history is the app's job, not mpv's watch_later files.
        //
        // `idle` and `force-window` are deliberately NOT here: they are the
        // pair the reference player sets after init() and before the holder
        // callback (see [initialize]), so neither is in force while the engine
        // is still coming up.
        MpvBackend.setOptionString("keep-open", "yes")
        MpvBackend.setOptionString("save-position-on-quit", "no")

        // Preferred languages, so a multi-audio/multi-subtitle file opens on
        // the right tracks without a press: what the session asked for (a
        // title's remembered choice, which [setLanguagePreferences] resolves),
        // else the global Settings preference.
        val wantedAudio = audioLanguage.ifBlank {
            preferredLanguage(AppPreferences.getPreferredAudioLanguage(context)).orEmpty()
        }
        if (wantedAudio.isNotBlank()) MpvBackend.setOptionString("alang", wantedAudio)
        val wantedSubtitles = subtitleLanguage.ifBlank {
            preferredLanguage(AppPreferences.getPreferredSubtitleLanguage(context)).orEmpty()
        }
        when (SubtitleModeRules.normalized(subtitleMode)) {
            // Off: mpv opens with the subtitle track deselected. Left to its
            // own selection it would arm a default track - the same "cannot
            // actually turn subtitles off" the main player had.
            SubtitleModeRules.OFF -> MpvBackend.setOptionString("sid", "no")

            // Forced: only the signs / foreign-dialogue cues, whichever track
            // carries them. runCatching guards an mpv build without the option
            // (it is ignored rather than failing the file).
            SubtitleModeRules.FORCED -> {
                runCatching { MpvBackend.setOptionString("sub-forced-only", "yes") }
                if (wantedSubtitles.isNotBlank()) MpvBackend.setOptionString("slang", wantedSubtitles)
            }

            else -> if (wantedSubtitles.isNotBlank()) MpvBackend.setOptionString("slang", wantedSubtitles)
        }

        // Subtitle look, from the same global defaults the main player's
        // settings pane edits.
        applySubtitleAppearance(
            size = AppPreferences.getDefaultSubtitleSize(context),
            background = AppPreferences.getDefaultSubtitleBackground(context),
            position = AppPreferences.getDefaultSubtitlePosition(context),
            color = AppPreferences.getDefaultSubtitleColor(context),
            edge = AppPreferences.getDefaultSubtitleEdge(context),
            opacity = AppPreferences.getDefaultSubtitleOpacity(context),
            typeface = AppPreferences.getDefaultSubtitleTypeface(context),
            sizeIsDefault = !AppPreferences.hasExplicitSubtitleSize(context)
        )

        // Clean SDH: mpv's own equivalent of the main player's caption filter,
        // and the only way this engine gets one - libmpv draws its own cues, so
        // the app has no text to filter on this side. It drops the speaker
        // labels and the bracketed sound descriptions, which is exactly what
        // the setting says. An OPTION, set before init(), because a subtitle
        // filter is applied as a track is loaded: turning it on afterwards
        // would leave the track already on screen unfiltered. runCatching
        // guards an mpv build without the filter (it is ignored rather than
        // failing the file), the same way sub-forced-only is guarded above.
        if (AppPreferences.getCleanSdhCaptions(context)) {
            runCatching { MpvBackend.setOptionString("sub-filter-sdh", "yes") }
        }

        // ASS/SSA typesetting stays authored-exact on both engines: no forced
        // override and no flattened script rewrite. Viewer controls style
        // regular text and bitmap subtitles only.
        MpvBackend.setOptionString("sub-ass-override", "no")
        // Complex text shaping (HarfBuzz) for Arabic, Indic, and other complex
        // scripts — the default when libass is built with HarfBuzz, pinned so a
        // build without it fails loudly at the option check instead of silently
        // shaping wrong.
        MpvBackend.setOptionString("ass-shaper", "complex")
    }

    /**
     * The cache sizing for [bufferMode]. `cache` is a per-file option, so this
     * is what the panel's Network buffer row changes for the next title.
     *
     * Before initialize() these have to go in as OPTIONS (a property write on a
     * handle mpv has not created yet is a native call, not a Kotlin one);
     * afterwards the same values are properties.
     */
    private fun applyCacheOptions(mode: Int) {
        val lowLatency = mode == 1
        val maxBytes = if (lowLatency) LOW_LATENCY_MAX_BYTES else CACHE_MB * 1024 * 1024
        val backBytes = if (lowLatency) 0 else CACHE_MB * 1024 * 1024
        runCatching {
            // Restored in BOTH directions, because it is a per-file option:
            // leaving Low Latency on "0" meant every later file on the default
            // profile opened with ZERO read-ahead, which is a stall on the first
            // segment of a network stream - the option is what the low-latency
            // path deliberately gave up, and the default profile has to get
            // mpv's own default (1.0s) back.
            val readahead = if (lowLatency) "0" else DEFAULT_READAHEAD_SECS
            if (initialized) {
                MpvBackend.setPropertyBoolean("cache", !lowLatency)
                MpvBackend.setPropertyInt("demuxer-max-bytes", maxBytes)
                MpvBackend.setPropertyInt("demuxer-max-back-bytes", backBytes)
                MpvBackend.setPropertyString("demuxer-readahead-secs", readahead)
            } else {
                MpvBackend.setOptionString("cache", if (lowLatency) "no" else "yes")
                MpvBackend.setOptionString("demuxer-max-bytes", maxBytes.toString())
                MpvBackend.setOptionString("demuxer-max-back-bytes", backBytes.toString())
                MpvBackend.setOptionString("demuxer-readahead-secs", readahead)
            }
        }.onFailure { Log.w(TAG, "cache profile $mode rejected", it) }
    }

    /**
     * Channel count of the audio mpv is decoding right now, which is what the
     * dialogue filter's spec has to be built for.
     */
    private fun audioChannelCount(): Int =
        getPropertyIntOrNull("audio-params/channel-count") ?: 0

    /**
     * Pushes the dialogue spec for the current layout, or clears it when the
     * boost is off / the layout is one we have no spec for. Reads the property
     * back afterwards: a spec mpv will not accept is worth a log line, and the
     * value it settled on is the honest one to report.
     */
    private fun applyAudioFilters() {
        val spec = MpvAudioChains.audioFilterSpec(
            dialogueBoost,
            audioChannelCount(),
            volumeBoostDb,
            nightMode
        )
        runCatching { MpvBackend.setPropertyString("af", spec.orEmpty()) }
            .onFailure { Log.w(TAG, "af rejected: $spec", it) }
        if (spec != null) {
            val applied = getPropertyStringOrNull("af").orEmpty()
            if (applied.isBlank()) {
                Log.w(TAG, "mpv did not take the audio filter chain: $spec")
            } else {
                Log.i(TAG, "audio filter chain = $applied ($spec)")
            }
        }
    }

    private fun observeProperties() {
        MpvBackend.observeProperty("time-pos", MpvFormat.MPV_FORMAT_DOUBLE)
        MpvBackend.observeProperty("duration", MpvFormat.MPV_FORMAT_DOUBLE)
        MpvBackend.observeProperty("duration/full", MpvFormat.MPV_FORMAT_DOUBLE)
        MpvBackend.observeProperty("pause", MpvFormat.MPV_FORMAT_FLAG)
        MpvBackend.observeProperty("paused-for-cache", MpvFormat.MPV_FORMAT_FLAG)
        MpvBackend.observeProperty("eof-reached", MpvFormat.MPV_FORMAT_FLAG)
        MpvBackend.observeProperty("media-title", MpvFormat.MPV_FORMAT_STRING)
        // Bare observation (no format): we only need to know it changed, then
        // read the parts we care about through mpv's property paths.
        MpvBackend.observeProperty("track-list", MpvFormat.MPV_FORMAT_NONE)
        // The dialogue filter is built for the channel count, so it has to be
        // rebuilt whenever a new file (or another track) brings a different
        // one.
        MpvBackend.observeProperty("audio-params/channel-count", MpvFormat.MPV_FORMAT_INT64)
        // NOT `video-params/h`: the subtitle size is computed against the
        // SURFACE height (mpv scales cues with the window, see
        // [SubtitleOverlayStyle.mpvFontSize]), and that is driven by the one
        // `android-surface-size` writer instead - so a 2160p title on a
        // 1080-tall surface no longer halves the text.
    }

    // --- Surface lifecycle --------------------------------------------------

    /**
     * Attaches the surface the holder ALREADY has — the create the callback
     * cannot cover.
     *
     * This view is created with the Activity, so on a box whose surface is up
     * before [initialize] runs, `SurfaceHolder` delivers no `surfaceCreated`
     * for it: a holder does not replay a create that already happened. Without
     * this, mpv is never handed that surface at all — `wid` stays 0 — and the
     * file opens against it: on the `vo=mediacodec_embed` path FFmpeg is given
     * a null surface (`Both surface and native_window are NULL`), the decoder
     * still runs (`Got First Frame Ready`) and every frame goes nowhere.
     * NuvioTV's engine covers the same case with the same call in the same
     * place (`NuvioMpvSurfaceView.ensureSurfaceAttachedIfAlreadyAvailable`),
     * behind the same `isValid` test.
     *
     * The `isValid` test is the only evidence available here that the surface
     * is backed, and it is NOT what made an attach from here look wrong before:
     * the line that reasoning rested on ("Could not find corresponding native
     * window for surface") is not mpv's. It is absent from the shipped
     * `mpvlib-1.1.2.aar`'s libmpv and its FFmpeg, and it appears in the logcat
     * of Fire OS apps that use neither — it is the platform's, and it says
     * nothing about this attach. What mpv itself logs when it cannot resolve a
     * window is "Failed to create ANativeWindow", from `vo_android_init`.
     *
     * Re-uses the callback's own attach path rather than attaching here, so
     * there is exactly one sequence: attach, publish `android-surface-size`,
     * `force-window=yes`, then the first-creation branch. This IS the first
     * creation, so that branch is the right one — and any file already waiting
     * goes out with it. The size in that sequence is the one thing this helper
     * adds beyond the callback's own case: the holder will not send the
     * `surfaceChanged` the reference player publishes it from either, and a GPU
     * output with no size queues frames that never reach the display (see
     * [publishAttachedSurfaceSize]).
     */
    private fun ensureSurfaceAttachedIfAlreadyAvailable() {
        if (!initialized || released || surfaceAttached) return
        val liveHolder = holder
        if (liveHolder.surface?.isValid != true) return
        runCatching { surfaceCreated(liveHolder) }
            .onFailure { Log.w(TAG, "could not attach the surface the holder already had", it) }
    }

    /**
     * Publishes the size of the surface mpv was just handed, as
     * `android-surface-size`.
     *
     * mpv's Android GPU contexts (`gpu-context=android`, in both the OpenGL
     * and the Vulkan implementation the bundled libmpv carries) size their
     * EGL / Vulkan window surface from this property. They cannot read it off
     * the window: `ANativeWindow_getWidth/Height` is not answered for a
     * `SurfaceView`'s window until a buffer has been queued, so the embedding
     * app is the only thing that knows the size. The reference player
     * publishes it from `surfaceChanged` alone (`BaseMPVView.surfaceChanged`),
     * which is enough there because `surfaceChanged` follows every
     * `surfaceCreated` — but NOT for a surface the holder already had:
     * [ensureSurfaceAttachedIfAlreadyAvailable] attaches one whose
     * `surfaceChanged` will never arrive, because a `SurfaceHolder` replays no
     * callback at all for a surface that came up before the callback was
     * registered. That path hands the GPU output a window with no size, and the
     * picture never reaches the display while `hwdec` keeps decoding — a
     * `vo=gpu` failure on a box whose MediaCodec-direct output
     * (`mediacodec_embed`) works, because that one renders no window of its own
     * and so never asks for a size. That asymmetry is this fix's whole shape.
     *
     * Called from [attachSurface], so every attach path publishes it — and
     * BEFORE the `force-window=yes` that can create the video output, so the
     * output reads the size at its own init instead of after a first frame.
     * [surfaceChanged] keeps updating it for sizes that change later.
     *
     * The surface's own frame is preferred to the view's measured size (they
     * agree for this full-bleed SurfaceView, and the frame is the one actually
     * attached). When neither is known yet — a frame that is not laid out and a
     * view that has not been measured — nothing is published here, because a
     * wrong size would be worse than none: the layout that follows publishes it
     * instead, through [onSizeChanged]. That second publisher is what makes the
     * already-attached case whole, because `surfaceChanged` is not one this
     * surface can ever produce (see [publishAndroidSurfaceSize]).
     *
     * A note on the log line this file's field reports keep quoting:
     * `updateAcquireFence: Did not find frame` is the platform's — not mpv's,
     * and not SurfaceFlinger's. It is `libgui`'s
     * `ProducerFrameEventHistory::updateAcquireFence`
     * (`frameworks/native/libs/gui/FrameTimestamps.cpp`), which runs in this
     * process because the app is the producer of this view's buffer queue, and
     * it fires when the producer queues a frame its own frame-time history has
     * no record for. It is absent from every native library in
     * `mpvlib-1.1.2.aar` (libmpv, libplayer, libavcodec), exactly as "Could not
     * find corresponding native window for surface" is — and it says frames
     * ARE being queued, not that the window was lost, which is why no fix can
     * be read off it.
     */
    private fun publishAttachedSurfaceSize() {
        val frame = holder.surfaceFrame
        val fromFrame = frame.width() > 0 && frame.height() > 0
        val w = if (fromFrame) frame.width() else width
        val h = if (fromFrame) frame.height() else height
        if (w <= 0 || h <= 0) {
            Log.i(
                TAG,
                "android-surface-size unknown at attach " +
                    "(frame=${frame.width()}x${frame.height()} view=${width}x$height) — leaving it " +
                    "to the view's own size change"
            )
            return
        }
        publishAndroidSurfaceSize(w, h, if (fromFrame) "attach/frame" else "attach/view")
    }

    /**
     * [publishAttachedSurfaceSize] with the size already known — one writer for
     * the property, so the attach, the holder's own size change and the view's
     * layout cannot drift, and neither callback has anything of its own to
     * spell.
     */
    private fun publishAndroidSurfaceSize(w: Int, h: Int, source: String) {
        if (!initialized || released) return
        runCatching { MpvBackend.setPropertyString("android-surface-size", "${w}x$h") }
            .onSuccess { Log.i(TAG, "android-surface-size=${w}x$h ($source)") }
            .onFailure { Log.w(TAG, "android-surface-size=${w}x$h rejected", it) }
        // The same size is what mpv scales subtitles with, so the size has to
        // be recomputed here: the first real measurement after open, a resize,
        // and PiP all arrive as this call, and any of them changes the rendered
        // height of a cue. Size only - background and position do not depend on
        // the window (see [applySubtitleFontSize]).
        if (h > 0 && h != windowHeightPx) {
            windowHeightPx = h
            applySubtitleFontSize()
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (!initialized || released) return
        attachSurface()
        // Nothing may load without a surface, and this path used to be the one
        // way around that rule: [load] gates on [surfaceAttached], but
        // [attachSurface] swallows its own failure, so a surface whose attach
        // threw fell straight through to [startPendingLoad] and opened the file
        // against a window mpv does not hold. The result is the failure the gate
        // exists to prevent - audio playing over a black screen, with no error
        // card, and a stall watchdog that never fires because the audio is still
        // advancing `time-pos` (audit M-F2, 2026-10-27). A failed attach surfaces
        // the engine card instead.
        if (!surfaceAttached) {
            Log.e(
                TAG,
                "surface created but the MPV surface could not be attached; not loading the file"
            )
            onEngineFailed?.invoke(context.getString(R.string.player_mpv_surface_attach_failed))
            return
        }
        // The two halves of the reference player's branch. Which one runs is
        // decided by whether this is the FIRST create ([surfaceCreatedOnce]),
        // not by whether a load is waiting: the surface is created during
        // activity startup, before [load] runs, so on a first creation there is
        // no pending load to read. That test read a first creation as a
        // recreation and re-set the output on it — the `vo="gpu"` line ahead
        // of `start-file` in the field log — which is exactly the re-init this
        // branch exists to avoid.
        //
        // A first creation attaches, forces rendering and starts the load if
        // one is waiting — and does NOT re-set the output, because
        // [applyOptions] already configured it as the OPTION before init().
        // Setting the same output again is not a no-op: it tears the video
        // output down and re-initializes it, and on the first attach that
        // re-initialization races the surface mpv has only just been handed,
        // which is the black screen this branch exists to remove.
        //
        // Every later creation follows [surfaceDestroyed], which nulled the
        // output on the way out. This set is then what re-initializes it against
        // the new surface — without it the output still points at the surface
        // that was destroyed (or at nothing), and mpv decodes with nowhere to
        // present: the track list and `video-format` populate, the decoder
        // renders, and every frame is thrown away, which reads as "audio plays
        // over a black screen" rather than "playback failed".
        if (!surfaceCreatedOnce) {
            // First creation: attach, force-window, load. Do NOT re-set VO —
            // it was already configured via options.
            surfaceCreatedOnce = true
            if (pendingLoad != null) startPendingLoad()
        } else {
            // Recreation (surface destroyed/recreated): re-enable the VO.
            runCatching { MpvBackend.setPropertyString("vo", videoOutput().vo) }
            if (pendingLoad != null) startPendingLoad()
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (!initialized || released) return
        // mpv sizes its output from this, not from the Surface itself — and the
        // attach publishes the same property for the surface the holder already
        // had, for which this callback never arrives (see
        // [publishAttachedSurfaceSize]).
        publishAndroidSurfaceSize(width, height, "surfaceChanged")
    }

    /**
     * The size update that a surface the holder ALREADY had can still get.
     *
     * [publishAttachedSurfaceSize] can only publish a size it knows, and the one
     * case it cannot is the attach [ensureSurfaceAttachedIfAlreadyAvailable]
     * makes during [initialize]: the view is registered with the holder before
     * the Activity has laid it out, so its frame is empty and its measured size
     * is zero, and there is nothing to publish. The `surfaceChanged` the
     * reference player relies on will not rescue that either — a SurfaceHolder
     * replays no callback at all for a surface that came up before the callback
     * was registered, so no `surfaceChanged` is ever delivered for this surface
     * and the GPU context would keep a window it was never told the size of.
     * That is the same `vo=gpu` black screen (decoder rendering, every frame
     * going nowhere) on the one path that reaches it without a size.
     *
     * The layout that follows is the one event left, and this is where it
     * arrives: the view's own size change. It is published through the same
     * single writer as the attach and the holder callback, so the three cannot
     * describe different sizes, and it is skipped while mpv holds no surface —
     * before the attach there is no window for the size to describe, and the
     * attach publishes it from the frame once there is one.
     */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialized || released || !surfaceAttached) return
        if (w <= 0 || h <= 0) return
        publishAndroidSurfaceSize(w, h, "onSizeChanged")
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (!initialized || released) return
        // Order matters, and it is the reference player's: null the VO first —
        // which tears the video output down while its surface still exists —
        // then drop forced rendering, then let the surface go. Detaching with
        // the output still open is what leaves the next attach with nothing to
        // re-initialize against, and the surface it would have used is already
        // dead by then.
        runCatching {
            MpvBackend.setPropertyString("vo", "null")
            MpvBackend.setPropertyString("force-window", "no")
            MpvBackend.detachSurface()
        }
        // mpv holds no surface from here on, so nothing may load until the next
        // create attaches one (see [surfaceAttached]).
        surfaceAttached = false
    }

    private fun attachSurface() {
        val surface = holder.surface ?: return
        runCatching {
            MpvBackend.attachSurface(surface)
            // mpv holds this surface from the call above (it is `wid` on the
            // native side), and that is what [load] gates on. Marked in the
            // same guarded block as the call it describes: an attach that threw
            // must not leave mpv recorded as holding a surface it never got.
            surfaceAttached = true
            // The `vo` reset deliberately does NOT live here: this helper only
            // attaches the surface and asks for forced rendering, so the order
            // stays legible as the reference player's — attach and
            // force-window here, then whatever [surfaceCreated] branches to
            // once this returns (the pending load on a first creation, the
            // output property on a recreation). Tearing the output down and
            // re-opening it are the two halves of the same cycle and are pinned
            // together in MpvSurfaceCycleContractTest.
            //
            // The window's size, BEFORE force-window can create the video
            // output: the GPU contexts size their EGL / Vulkan surface from
            // this property and have no other way to learn it, and on the path
            // where the holder already had the surface no `surfaceChanged`
            // will ever deliver it (see [publishAttachedSurfaceSize]).
            publishAttachedSurfaceSize()
            // Forces mpv to render video/subtitles into our surface even when
            // it would otherwise decide it has no window to draw into.
            MpvBackend.setOptionString("force-window", "yes")
            // The diagnostic that splits the remaining failure in two, read
            // back from mpv itself rather than assumed from the call above:
            //
            //  - `wid=0`: the attach did not stick. mpv holds no native
            //    window, so nothing can render and the fault is in the
            //    library's attach, not in any option this app sets.
            //  - `wid!=0`: mpv has the window, so the window is there and the
            //    video output is what is failing to put frames into it - which
            //    is a `vo`/`gpu-*` question, not an attach one.
            //
            // Those two readings need opposite next steps, and before this line
            // the field log could not tell them apart: an attach that silently
            // did nothing and an attach that worked into a video output that
            // renders nothing look identical from the app side (decoder
            // running, audio playing, no picture). Diagnostic only - nothing
            // here changes what the attach does.
            logWidAfterAttach()
        }.onFailure { Log.e(TAG, "could not attach the MPV surface", it) }
    }

    /**
     * Logs mpv's own `wid` - the native window handle it holds - after an
     * attach.
     *
     * Read as a STRING (see [MpvBackend.getWid]): `wid` is a pointer, and the
     * library's int getter returns a Java `Integer`, so a handle that truncated
     * to 0 would report a broken attach about a working one. `null` is a third
     * answer, distinct from 0 - it means mpv would not answer for the property
     * at all - so the line says which of the three it is instead of collapsing
     * them into a falsy value.
     */
    private fun logWidAfterAttach() {
        val wid = runCatching { MpvBackend.getWid() }
            .onFailure { Log.w(TAG, "could not read mpv wid after attach", it) }
            .getOrNull()
        when {
            wid == null -> Log.i(TAG, "MPV wid after attach: unavailable (mpv did not answer)")
            wid == "0" || wid.isBlank() ->
                Log.w(
                    TAG,
                    "MPV wid after attach: $wid (0 = the attach did not stick; mpv holds no " +
                        "window, so this is the library's attach, not the video output)"
                )
            else ->
                Log.i(
                    TAG,
                    "MPV wid after attach: $wid (mpv holds the window; the video output is " +
                        "what renders into it)"
                )
        }
    }

    private fun startPendingLoad() {
        val request = pendingLoad ?: return
        // B7: a deferred load may start after the surface attaches. Recheck
        // the captured lease and lifecycle BEFORE mutating load state or
        // starting the stream, so a superseded/finishing load opens no socket.
        if (!mpvPendingLoadAllowed(request, released)) {
            pendingLoad = null
            Log.w(TAG, "pending load refused: superseded lease or lifecycle changed")
            return
        }
        pendingLoad = null
        // Read BEFORE the flag is cleared, and ORed rather than assigned: a
        // second load issued before the first one's END_FILE arrived must not
        // clear the "the file ending now was ours to end" the first one set (see
        // [replacingPreviousFile]).
        replacingPreviousFile = replacingPreviousFile || fileLoaded
        // And a load that is still in flight when this one goes out can never
        // reach the screen: mpv ends it, and that END_FILE has to be excused too
        // (see [supersededLoads]).
        if (loadInFlight) supersededLoads++
        loadInFlight = true
        fileLoaded = false
        endNotified = false
        durationSec = null
        cacheStall = false
        // The previous load's mpv errors say nothing about this one, and
        // leaving one behind would name the wrong reason for a later failure.
        lastErrorLine = null
        synchronized(recentErrorLinesLock) { recentErrorLines.clear() }
        // The playhead is published from mpv itself from here on.
        lastPositionMs = 0L
        lastDurationMs = 0L
        pendingSeekMs = request.startPositionMs.coerceAtLeast(0L)
        lastLoadHost = runCatching {
            android.net.Uri.parse(request.url).host
        }.getOrNull()

        // The source's own User-Agent if it named one, else the app's - never
        // mpv's default. Set through the option AND as a header field, because
        // a CDN may read whichever of the two it was written against.
        val userAgent = StreamUserAgent.resolve(request.headers)
        setStreamOption("user-agent", userAgent)
        val fields = buildList {
            add("User-Agent" to userAgent)
            request.headers.forEach { (key, value) ->
                if (!key.equals("User-Agent", ignoreCase = true)) add(key to value)
            }
        }.joinToString(",") { (key, value) ->
            // mpv reads a comma-separated field list here; commas inside a
            // value are what would split one field into two, so they are
            // replaced rather than allowed to corrupt the rest of the list.
            "$key: ${value.replace(',', ';')}"
        }
        setStreamOption("http-header-fields", fields)
        // Resume position: applied by the demuxer at open time, so playback
        // starts there instead of seeking after a flash of the opening frames.
        MpvBackend.setOptionString("start", "${request.startPositionMs.coerceAtLeast(0L) / 1000.0}")

        runCatching { MpvBackend.command("loadfile", request.url, "replace") }
            .onFailure {
                // The command never reached mpv, so NO END_FILE is coming: without
                // this the screen sat on "Switching source..." forever, because
                // every verdict this class makes is made from that event. The
                // failure goes down the same path an END_FILE open failure takes.
                Log.e(TAG, "loadfile failed", it)
                loadInFlight = false
                reportOpenFailure(null)
            }

        // Adaptive split stream: the video URL carries no audio, so the
        // separate track is added as an additional audio file.
        request.audioUrl?.takeIf { it.isNotBlank() }?.let { audioUrl ->
            runCatching { MpvBackend.command("audio-add", audioUrl) }
                .onFailure { Log.w(TAG, "audio-add failed", it) }
        }
    }

    // --- mpv events ---------------------------------------------------------

    override fun event(eventId: Int) {
        // Released is one-way and destroys the instance, so nothing this event
        // would do is still meaningful (the Exo path's equivalent guard is what
        // keeps a late callback off a dead player).
        if (released) return
        // The event id is the whole signal here: the property values this class
        // acts on arrive through the typed `eventProperty` overloads below, and
        // the node the library also hands `event` was never read. [MpvBackend]
        // drops it at the seam, so this override names only what it uses.
        when (eventId) {
            MpvEvent.MPV_EVENT_FILE_LOADED -> {
                fileLoaded = true
                // The replacement is the file now: the previous one's END_FILE
                // has already arrived (mpv unloads before it opens the next).
                replacingPreviousFile = false
                loadInFlight = false
                applyPendingSeek()
                // The container's rate is known from here, so a panel switch
                // happens before the first frame rather than over it.
                publishVideoFrameRate()
                val title = getPropertyStringOrNull("media-title")
                Log.i(
                    TAG,
                    "MPV file loaded at ${lastPositionMs}ms: ${loadedFileDiagnostics()}"
                )
                post { onFileLoaded?.invoke(title) }
            }

            MpvEvent.MPV_EVENT_END_FILE -> {
                // Four different facts arrive as this one event (see
                // [StreamEndRules] for why mpv's own end-file reason cannot be
                // read here, and what each verdict means). Before this, only
                // the "never opened" case was handled: a stream that loaded and
                // then died mid-playback fell out of the bottom of the branch,
                // leaving the last frame frozen on screen with keep-open and no
                // callback, no log line and no card.
                // A load a LATER load superseded is excused once, exactly like
                // the replaced file: this event is that load ending, not the
                // load on screen failing (see [supersededLoads]).
                val superseded = supersededLoads > 0
                if (superseded) supersededLoads--
                val ourOwnStop = superseded || replacingPreviousFile || stoppingDeliberately
                val verdict = StreamEndRules.verdict(
                    fileLoaded = fileLoaded,
                    ourOwnStop = ourOwnStop,
                    released = released,
                    eofReached = endNotified,
                    positionMs = lastPositionMs,
                    durationMs = lastDurationMs
                )
                // Whatever the verdict, the replacement/stop decision is spent
                // by now: the outgoing file has ended.
                replacingPreviousFile = false
                stoppingDeliberately = false
                // Only an END_FILE that was NOT excused ends the load in flight:
                // an excused one is an earlier load ending under the current
                // one, which is still opening.
                if (!ourOwnStop) loadInFlight = false
                when (verdict) {
                    StreamEndRules.Verdict.IGNORE -> Unit

                    StreamEndRules.Verdict.ENDED_NORMALLY -> Log.i(
                        TAG,
                        "MPV file ended at ${lastPositionMs}ms of ${lastDurationMs}ms: " +
                            loadedFileDiagnostics()
                    )

                    StreamEndRules.Verdict.DIED_MID_STREAM -> {
                        // mpv's own words when it has any - a segment that
                        // started answering 403 and a reconnect that ran out of
                        // attempts are the same event on screen and want
                        // different fixes. Same reader the open-failure path
                        // uses.
                        val reason = lastErrorLine?.takeIf { it.isNotBlank() }
                        val where = "${lastPositionMs / 1000}s of ${lastDurationMs / 1000}s"
                        Log.w(
                            TAG,
                            "MPV stream ended mid-playback at $where: " +
                                MpvErrorReason.failureDetail(reason, lastLoadHost)
                        )
                        // The report ring the ExoPlayer ladder and the open
                        // failure both write to: a session that froze with no
                        // card leaves nothing else behind (see
                        // PlaybackEngineTrace).
                        com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
                            com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                                cause = "MPV stream ended mid-playback",
                                detail = "at $where: " +
                                    MpvErrorReason.failureDetail(reason, lastLoadHost)
                            )
                        )
                        // The viewer gets the same treatment the open failure
                        // does - a card, not a frozen frame - but through
                        // [onStreamDied], which does NOT demote this add-on or
                        // walk to the next source: the link was fine.
                        post {
                            onStreamDied?.invoke(
                                when (reason) {
                                    null -> "Playback stopped unexpectedly."
                                    else -> "Playback stopped unexpectedly. $reason"
                                }
                            )
                        }
                    }

                    StreamEndRules.Verdict.OPEN_FAILED ->
                        // mpv's own words, when it had any: "HTTP error 403",
                        // "Protocol not found" and a refused connection are the
                        // same sentence on screen and want different fixes.
                        reportOpenFailure(lastErrorLine?.takeIf { it.isNotBlank() })
                }
            }

            MpvEvent.MPV_EVENT_VIDEO_RECONFIG -> {
                Log.i(TAG, "MPV video reconfigured: ${loadedFileDiagnostics()}")
                // Second chance: a stream whose headers carried no rate reports
                // one once the first frames have been decoded.
                publishVideoFrameRate()
                // There is picture to draw: the session is playing for real, so
                // the stall watchdog may start judging it (see onPictureReady).
                post { onPictureReady?.invoke() }
            }
        }
    }

    /**
     * Reports a stream that could not be opened, in one place: mpv's own log
     * line when it has one, the diagnostics ring every engine writes to, and the
     * card the open-failure ladder turns into "demote this add-on, try the next
     * source". Used by the END_FILE verdict and by a `loadfile` that never
     * reached mpv at all - the one failure where no END_FILE is coming.
     */
    private fun reportOpenFailure(reason: String?) {
        val failureDetail = MpvErrorReason.failureDetail(reason, lastLoadHost)
        Log.w(TAG, "MPV could not open the stream: $failureDetail")
        // Same report line the ExoPlayer ladder writes to: an MPV open that
        // fails on a 403 or a refused connection is a playback failure the
        // diagnostics dump has to carry, and this is the one place that knows
        // mpv's own reason (see PlaybackEngineTrace).
        com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
            com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                cause = "MPV could not open the stream",
                detail = failureDetail
            )
        )
        post {
            onPlaybackError?.invoke(
                when (reason) {
                    null -> "This stream could not be played."
                    else -> "This stream could not be played. $reason"
                }
            )
        }
    }

    override fun eventProperty(property: String) {
        if (released) return
        // Bare observations deliver the name only (see [observeProperties]), and
        // `track-list` is the one the activity acts on: it applies this title's
        // audio pick from the file-loaded callback, and a list that is still
        // empty there leaves mpv's own default track playing for the whole
        // episode unless the pass is told the list has arrived.
        if (property == "track-list") post { onTrackListChanged?.invoke() }
    }

    /**
     * mpv's log, kept at error and warning level.
     *
     * The one channel that says WHY a stream would not open. The library
     * requests log messages for its clients; anything below a warning is noise
     * here (and, on a stream host that dislikes the agent, an unreadable
     * flood). Warnings are kept too, because FFmpeg does not always put the
     * cause of a failed open on an error line - and the ring is read only when
     * the load failed, so a successful session's warnings are never consumed.
     */
    override fun logMessage(prefix: String, level: Int, text: String) {
        // WARN as well as ERROR: FFmpeg does not always put the cause of a
        // failed open on an ERROR line (a refused connection, an unreadable
        // header). The ring is cleared at each load and read only when that
        // load FAILED, so a successful session's warnings never reach the
        // notice; and MpvErrorReason.pick still prefers a named cause over a
        // later warning.
        if (level > MpvLogLevel.MPV_LOG_LEVEL_WARN) return

        val line = MpvErrorReason.format(prefix, text)
        if (line.isEmpty()) return

        // The deque is shared with the main thread (a load clears it in
        // [startPendingLoad]), so append + trim + read happen under the lock.
        lastErrorLine = synchronized(recentErrorLinesLock) {
            recentErrorLines.addLast(line)
            while (recentErrorLines.size > MpvErrorReason.MAX_KEPT) {
                recentErrorLines.removeFirst()
            }
            // Resolved across the whole burst, not from this line: FFmpeg logs
            // the cause first and its generic "Failed to open" second (see
            // MpvErrorReason), so the last line on its own is the useless one.
            MpvErrorReason.pick(recentErrorLines)
        }

        // Scrubbed on the way to logcat, not only on the way to Sentry: mpv
        // logs the URL it could not open, and a debrid/stream URL carries its
        // signature in the query string (and sometimes its credentials in the
        // user-info). [Redaction] masks the shapes a credential takes - the
        // sensitive field names, URL user-info, bare bearer tokens - and leaves
        // the rest of the line readable, which is what makes this channel worth
        // keeping at all. Best effort by construction: a signature carried in a
        // path segment, with no field name to key on, is not something a
        // pattern can find.
        Log.w(TAG, "mpv: ${Redaction.text(line)}")
    }

    override fun eventProperty(property: String, value: Long) {
        if (released) return
        when (property) {
            // The file's layout is known from here on: build the audio filter
            // chain against the track actually playing (the dialogue pan needs
            // the channel count; Night Mode and the boost's limiter ride the
            // same chain).
            "audio-params/channel-count" ->
                if (dialogueBoost > 0 || volumeBoostDb > 0 || nightMode) applyAudioFilters()
        }
    }

    override fun eventProperty(property: String, value: Double) {
        if (released) return
        when (property) {
            "time-pos" -> {
                lastPositionMs = (value * 1000.0).toLong().coerceAtLeast(0L)
                publishProgress()
            }

            "duration", "duration/full" -> {
                durationSec = value
                lastDurationMs = if (value > 0.0) (value * 1000.0).toLong() else 0L
                publishProgress()
            }
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        if (released) return
        when (property) {
            "pause" -> {
                pauseState = value
                post { onPausedChanged?.invoke(value) }
            }

            "paused-for-cache" -> {
                // A pause for cache is not buffering if it is the end-of-file
                // pause, and the spinner must not come back over a held frame.
                val buffering = value && !endNotified
                if (buffering != cacheStall) {
                    cacheStall = buffering
                    post { onBufferingChanged?.invoke(buffering) }
                }
            }

            "eof-reached" -> {
                if (value && !endNotified) {
                    endNotified = true
                    post { onEnded?.invoke() }
                } else if (!value) {
                    // A seek back into the file re-arms the end-of-file offer.
                    endNotified = false
                }
            }
        }
    }

    override fun eventProperty(property: String, value: String) {
        if (released) return
        if (property == "media-title") {
            Log.i(TAG, "MPV media-title: $value")
        }
    }

    // --- Helpers ------------------------------------------------------------

    /**
     * Lands the playhead on the resume position when the `start` option did not
     * (see [pendingSeekMs]). The tolerance keeps a correct `start` from paying
     * for a redundant seek — and, on a stream whose index is still being built,
     * from paying for a slow one.
     */
    private fun applyPendingSeek() {
        val resume = pendingSeekMs
        pendingSeekMs = 0L
        if (resume <= 0L) return
        if (kotlin.math.abs(lastPositionMs - resume) <= RESUME_TOLERANCE_MS) return
        Log.i(TAG, "applying resume position ${resume}ms after load")
        runCatching {
            MpvBackend.command("seek", (resume / 1000.0).toString(), "absolute+keyframes")
        }.onFailure { Log.w(TAG, "resume seek failed", it) }
    }

    /**
     * How often a `time-pos` event may reach the chrome, at most.
     *
     * mpv reports `time-pos` on its own schedule, and the activity's tick does
     * real work (a chrome repaint, a chapter strip, the end-panel and skip-prompt
     * checks). The comment that calls that schedule "roughly once a second" is
     * mpv's, not this app's - nothing here enforced it, so an engine that emits
     * per frame would have repainted the (possibly hidden) chrome per frame.
     * Four ticks a second is more than a clock or a seekbar needs, and it is a
     * floor the widget itself owns, whatever mpv sends.
     */
    private var lastProgressPostAtMs = 0L

    private fun publishProgress() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastProgressPostAtMs != 0L && now - lastProgressPostAtMs < PROGRESS_POST_MIN_INTERVAL_MS) {
            return
        }
        lastProgressPostAtMs = now
        val position = lastPositionMs
        val duration = lastDurationMs
        post { onProgress?.invoke(position, duration) }
    }

    /**
     * Reads mpv's track list through property paths (`track-list/count`,
     * `track-list/<i>/<field>`). track-list itself is a NODE and cannot be
     * read through this binding, but its indexed paths can.
     */
    private fun tracksOfType(type: String): List<Track> {
        if (!initialized || released) return emptyList()
        val count = getPropertyIntOrNull("track-list/count") ?: return emptyList()
        val tracks = ArrayList<Track>(count)
        for (index in 0 until count) {
            val trackType = getPropertyStringOrNull("track-list/$index/type") ?: continue
            if (trackType != type) continue
            tracks += Track(
                id = getPropertyIntOrNull("track-list/$index/id") ?: continue,
                type = trackType,
                language = getPropertyStringOrNull("track-list/$index/lang"),
                title = getPropertyStringOrNull("track-list/$index/title"),
                codec = getPropertyStringOrNull("track-list/$index/codec"),
                channels = getPropertyIntOrNull("track-list/$index/audio-channels"),
                selected = getPropertyBooleanOrNull("track-list/$index/selected") == true,
                external = getPropertyBooleanOrNull("track-list/$index/external") == true,
                forced = getPropertyBooleanOrNull("track-list/$index/forced") == true
            )
        }
        // Audio rows carry their seat and the file's audio count, which is the
        // tail of the five-field signature the memory stores. Subtitles keep
        // the three-field shape, so their tracks are returned as read.
        if (type != "audio") return tracks
        return tracks.mapIndexed { position, track ->
            track.copy(position = position, trackCount = tracks.size)
        }
    }

    private fun getPropertyIntOrNull(name: String): Int? =
        runCatching { MpvBackend.getPropertyInt(name) }.getOrNull()

    private fun getPropertyStringOrNull(name: String): String? =
        runCatching { MpvBackend.getPropertyString(name) }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun getPropertyBooleanOrNull(name: String): Boolean? =
        runCatching { MpvBackend.getPropertyBoolean(name) }.getOrNull()

    private fun getPropertyDoubleOrNull(name: String): Double? =
        runCatching { MpvBackend.getPropertyDouble(name) }.getOrNull()

    /**
     * The video track's frame rate in fps, or null when mpv has reported none
     * (an audio-only file, or headers that have not been parsed yet).
     *
     * Three names are tried because they answer slightly different questions
     * and not every build exposes all of them: `container-fps` is what the
     * container declares, `video-params/container-fps` is the same figure read
     * off the video parameter tree, and `estimated-vf-fps` is what mpv has
     * measured while decoding. For ordinary content all three agree, which is
     * all a display match needs.
     */
    fun videoFrameRate(): Double? =
        getPropertyDoubleOrNull("container-fps")
            ?: getPropertyDoubleOrNull("video-params/container-fps")
            ?: getPropertyDoubleOrNull("estimated-vf-fps")

    /** Offers [videoFrameRate] to the observer, when it has a value yet. */
    private fun publishVideoFrameRate() {
        videoFrameRate()?.let { fps -> post { onVideoFrameRateChanged?.invoke(fps) } }
    }

    /**
     * The chapters mpv found in the open file, via its own indexed property
     * paths - the same shape the track list is read in (`chapters` for the
     * count, `chapter-list/<i>/time` in seconds, `chapter-list/<i>/title`).
     *
     * Empty for a file with no chapters, for a file that has not opened, and
     * for a build that does not expose the properties: `chapters` missing or 0
     * both read as "no markers" rather than as an error.
     *
     * Called by the player when the file loads, and again from the track-list
     * callback while the app still has no marks (spec 2026-11-30, F2.2.1) - the
     * chapter list can land after file-loaded. MpvPlayerView keeps no chapter
     * state of its own, so there is nothing to clear when the file unloads.
     */
    fun readChapters(): List<ChapterMark> {
        if (!initialized || released) {
            Log.i(CHAPTERS_TAG, "read: player not ready (initialized=$initialized released=$released)")
            return emptyList()
        }
        val count = getPropertyIntOrNull("chapters")
        if (count == null) {
            // The property is simply absent before the file is parsed, which is
            // the late-list case the track-list callback re-runs (spec
            // 2026-11-30, F2.2.4): name it, so an empty strip is diagnosable.
            Log.i(CHAPTERS_TAG, "read: `chapters` property missing")
            return emptyList()
        }
        if (count <= 0) {
            Log.i(CHAPTERS_TAG, "read: mpv reports 0 chapters")
            return emptyList()
        }
        val marks = (0 until count).mapNotNull { index ->
            val time = getPropertyDoubleOrNull("chapter-list/$index/time")
            if (time == null) Log.i(CHAPTERS_TAG, "read: chapter-list/$index/time missing")
            time ?: return@mapNotNull null
            ChapterMark(
                timeMs = (time * 1000.0).toLong(),
                title = getPropertyStringOrNull("chapter-list/$index/title")
            )
        }
        Log.i(CHAPTERS_TAG, "read: ${marks.size} of $count chapter(s)")
        return marks
    }

    /**
     * How many chapters mpv itself reports, 0 when it reports none yet.
     *
     * Separate from [readChapters] on purpose (spec 2026-11-30, F2.2.2): the
     * count can be known while the per-index reads still fail, and that half is
     * enough to show the strip and step mpv's own chapter.
     */
    fun readChapterCount(): Int {
        if (!initialized || released) return 0
        return (getPropertyIntOrNull("chapters") ?: 0).coerceAtLeast(0)
    }

    /**
     * Steps mpv's current chapter by [delta] (-1 previous, +1 next), the same
     * mpv command path the rest of the view drives. A file with no chapters
     * simply does nothing.
     */
    fun addChapter(delta: Int) {
        if (!initialized || released) return
        runCatching { MpvBackend.command("add", "chapter", delta.toString()) }
            .onFailure { Log.w(TAG, "chapter step failed", it) }
    }

    /**
     * mpv wants a language list ("en,eng"), the app stores a BCP-47 tag
     * ("en-US"). Only the primary subtag is passed: a region match is mpv's
     * fallback anyway, and passing "en-US" makes mpv look for the literal
     * tag in the track's metadata, which almost never matches.
     */
    private fun preferredLanguage(tag: String?): String? =
        tag?.substringBefore('-')?.substringBefore('_')?.trim()?.takeIf { it.isNotBlank() }

    /**
     * The kind ranking the automatic subtitle pick applies, as pure functions
     * so [MpvSubtitleKindRankingTest] can pin it without a player (this engine
     * has no unit harness - see the repo's other MPV contracts).
     */
    internal companion object {
        const val TAG = "PLAYER_MPV"

        /**
         * The log tag the chapter read shares with the Exo engine's
         * (spec 2026-11-30, F2.2.4), so one grep covers both players - MPV used
         * to say nothing at all about chapters.
         */
        private const val CHAPTERS_TAG = "PLAYER_CHAPTERS"

        /**
         * Whether this subtitle track's own TITLE names it SDH - the same
         * detection the ExoPlayer path uses for its SDH bucket
         * ([SubtitleKindRules], whose SDH tags are the literal "SDH" plus
         * "hi", "cc", "deaf", "captions" and "hearing impaired"). MPV's
         * `Track` carries no forced flag, so the title is the only kind
         * evidence there is.
         */
        fun isSdhTitle(track: Track): Boolean =
            SubtitleKindRules.of(track.title).contains(SubtitleKindRules.SDH)

        /** G2: forced evidence is the container flag OR the title heuristics. */
        fun isForcedTrack(track: Track): Boolean =
            track.forced || SubtitleKindRules.of(track.title).contains(SubtitleKindRules.FORCED)

        /**
         * A full, non-forced translation: its title names neither SDH, the
         * forced / signs kind, a commentary, nor a machine translation. An
         * untitled track counts as regular, exactly as the ExoPlayer untagged
         * bucket ranks an unnamed track.
         *
         * Commentary and MT are excluded because neither is the film's own
         * dialogue as translated: a commentary track and a machine-translated
         * one both read as "regular" and could out-rank a plain full track in
         * the same language. When they are the only match they still win via
         * the caller's final `?:` fallback, so nothing is dropped - only the
         * ordering between an honest track and these changes.
         */
        fun isRegularTitle(track: Track): Boolean {
            val kinds = SubtitleKindRules.of(track.title)
            return !track.forced &&
                !kinds.contains(SubtitleKindRules.SDH) &&
                !kinds.contains(SubtitleKindRules.FORCED) &&
                !kinds.contains(SubtitleKindRules.COMMENTARY) &&
                !kinds.contains(SubtitleKindRules.MT) &&
                !kinds.contains(SubtitleKindRules.AI)
        }

        /**
         * Whether this subtitle track is an authored IMAGE, not text.
         *
         * mpv reports each track's FFmpeg codec name (`track-list/N/codec`),
         * which is the direct equivalent of the mime ExoPlayer answers with - a
         * first-play signal with no cue to wait for and nothing to record. The
         * three names below are the bitmap subtitle codecs: PGS, VobSub and DVB.
         *
         * Two rules, both load-bearing and both mirroring the ExoPlayer ranking:
         *
         *  - an unknown or null codec reads as TEXT. A track mpv does not name is
         *    indistinguishable from text - the same fail-open Exo applies where a
         *    mime proves nothing and a name names nothing. Demoting an unknown
         *    codec into the bitmap half could hide the file's only subtitle;
         *    demoting a known bitmap is the only direction this moves a track.
         *  - it only ever DEMOTES: a bitmap track loses to a text track of the
         *    same kind, and still wins the bucket when no text track is in it (see
         *    [rankedSubtitleMatch]).
         *
         * The title is deliberately not consulted for a second bitmap signal: the
         * codec answers the question directly here, so Exo's name-read fallback
         * has no equivalent to build. A PGS track titled bare `English` is caught
         * by its codec, not its label.
         */
        fun isBitmapCodec(track: Track): Boolean =
            when (track.codec?.trim()?.lowercase()) {
                "hdmv_pgs_subtitle", // PGS
                "dvd_subtitle", // VobSub
                "dvb_subtitle" -> true
                else -> false
            }

        /**
         * The most complete of [matches] (the tracks already known to match
         * the language): TEXT SDH, text regular, bitmap SDH, bitmap regular, then
         * whatever came first - the same four scans ExoPlayer's step 1 runs, so
         * the two engines agree on a file that carries several tracks in one
         * language.
         *
         * The codec split is what stops a bitmap taking the pick on kind alone: an
         * SDH-titled PGS track is "SDH" and an untitled PGS track is "regular",
         * so without it either one outranked every text track beside it
         * (spec 2026-11-29). The bitmap still wins a bucket with no text track in
         * it, and the final fallback is the old behaviour verbatim - a forced, a
         * commentary or an MT track wins when nothing honest matches, and a file
         * with no kind evidence at all still keeps first-wins.
         */
        fun rankedSubtitleMatch(matches: List<Track>): Track? =
            rankedSubtitleMatch(matches, HearingPreferenceRules.DEFAULT)

        /** G3: same table under an explicit hearing-impaired preference. */
        fun rankedSubtitleMatch(matches: List<Track>, hearingPreference: String): Track? =
            rankedSubtitleMatch(matches, "", hearingPreference)

        /** Full parity table: eligible tracks from one preferred/untagged bucket. */
        fun rankedSubtitleMatch(
            matches: List<Track>,
            preferredLanguage: String,
            hearingPreference: String
        ): Track? = matches.withIndex().mapNotNull { (index, track) ->
            val key = SubtitleRankingTable.rankKey(
                language = track.language,
                preferredLanguage = preferredLanguage,
                forced = track.forced,
                kinds = SubtitleKindRules.of(track.title).toSet(),
                bitmap = isBitmapCodec(track),
                preference = hearingPreference
            ) ?: return@mapNotNull null
            Triple(key, index, track)
        }.minWithOrNull(compareBy({ it.first }, { it.second }))?.third

        /**
         * The MPV library this build links, for the once-per-session start
         * line. There is exactly one (see the MPV library note in
         * app/build.gradle.kts); it is named so a field log still says which
         * binary produced it.
         */
        const val MPV_LIBRARY = "fortunasxp/mpv-android-libdovi mpv-android-lib-libdovi.aar"

        /** How close to the resume point counts as "already there". */
        const val RESUME_TOLERANCE_MS = 5_000L

        /**
         * Mozilla's CA roots, shipped in assets and handed to mpv as a file.
         * See [prepareTlsCaFile] for why. Refresh the bundle from
         * https://curl.se/ca/cacert.pem every few months, as CAs rotate.
         */
        const val CA_ASSET_NAME = "cacert.pem"
        const val CA_FILE_NAME = "cacert.pem"

        /**
         * The staged path once the roots have been written, so a later view in
         * the same process reuses the file instead of re-reading the ~190 KB
         * asset off the main thread on every init.
         */
        @Volatile
        private var stagedCaPath: String? = null

        /**
         * MediaCodec first, copy-back second, then software decoding.
         *
         * Paired with `hwdec-codecs=all` in [applyOptions]: the chain is what
         * decides the FALLBACK order, and the codec allowlist constant this
         * used to sit beside has been retired so the two cannot drift.
         */
        const val CACHE_MB = 64

        /** Read-ahead cap in Low Latency mode: enough to bridge a hiccup. */
        const val LOW_LATENCY_MAX_BYTES = 8 * 1024 * 1024

        /**
         * mpv's own `demuxer-readahead-secs` default, restored by
         * [applyCacheOptions] whenever the profile is NOT Low Latency: the
         * option is per-file, so the 0 the low-latency path sets has to be
         * undone for the next title (see there).
         */
        const val DEFAULT_READAHEAD_SECS = "1.0"

        /** mpv's own 100 = unity gain. */
        const val VOLUME_NORMAL = 100.0



    }
}

/**
 * B7 pure recheck used by [MpvPlayerView.startPendingLoad]. A deferred load
 * must still be allowed by the activity's captured lifecycle guard and by the
 * captured tune lease on the shared gate before any mpv state changes.
 */
internal fun mpvPendingLoadAllowed(
    request: MpvPlayerView.LoadRequest,
    released: Boolean = false,
    gate: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate =
        com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.shared
): Boolean {
    if (released) return false
    if (!request.startGuard()) return false
    if (request.liveContent) {
        // B8: host-matched own-reclaim stays allowed; a pending request for a
        // different host (or with no parseable host) is refused even if the
        // captured token still belongs to some active lease on the gate.
        val lease = request.tuneLease ?: return false
        val requestHost = gate.hostKey(request.url)
        if (requestHost == null || requestHost != lease.host) return false
    }
    return mpvLoadDoorAllowed(
        isFinishing = false,
        isDestroyed = false,
        isLiveContent = request.liveContent,
        tuneLease = request.tuneLease,
        gate = gate
    )
}

/** The floor between two `time-pos`-driven progress posts; see [publishProgress]. */
private const val PROGRESS_POST_MIN_INTERVAL_MS = 250L
