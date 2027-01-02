package com.kennyb1201.kbstream.ui.player

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.AnimationUtils
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.kennyb1201.kbstream.ui.components.showPillToast
import coil3.load
import com.kennyb1201.kbstream.ui.components.loadLogo
import com.kennyb1201.kbstream.ui.components.logoRequest
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.kennyb1201.kbstream.data.debrid.TorBoxPreparer
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.clipToPosterEdge
import com.kennyb1201.kbstream.ui.detail.isEpisodeUnavailable
import com.kennyb1201.kbstream.ui.home.looksLikeRawMediaId
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.kennyb1201.kbstream.data.addon.KidsStreamSanitizer
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.data.addon.SubtitleEntry
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.badges.StreamBadgeEngine
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.cache.DiskSweep
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.reporting.PlaybackDeathMarker
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.player.AspectRatioRules
import com.kennyb1201.kbstream.data.player.EpisodeScheme
import com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
import com.kennyb1201.kbstream.data.player.SchemeKind
import com.kennyb1201.kbstream.data.player.PlayerPanelData
import com.kennyb1201.kbstream.data.player.PlayerPanelPersonCard
import com.kennyb1201.kbstream.data.player.PlayerPanelRecommendation
import com.kennyb1201.kbstream.data.player.PlayerPanelVideo
import com.kennyb1201.kbstream.data.player.loadMoreFromCrew
import com.kennyb1201.kbstream.data.player.loadPlayerPanelPersonCard
import com.kennyb1201.kbstream.data.player.resolveColdPanelFill
import com.kennyb1201.kbstream.data.player.bundledEpisodeCount
import com.kennyb1201.kbstream.data.player.bundledEpisodeNumbers
import com.kennyb1201.kbstream.data.player.AudioLanguageGuard
import com.kennyb1201.kbstream.data.player.AudioLanguageMismatchMemory
import com.kennyb1201.kbstream.data.player.AudioLanguageVerdictCache
import com.kennyb1201.kbstream.data.player.ExternalPlayer
import com.kennyb1201.kbstream.data.player.HostFailureMemory
import com.kennyb1201.kbstream.data.player.LanguageMatch
import com.kennyb1201.kbstream.data.player.NextEpisodeHeadStart
import com.kennyb1201.kbstream.data.player.PlayedLinkCache
import com.kennyb1201.kbstream.data.fanart.FanartArtRepository
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.player.PlayerTitlePrefs
import com.kennyb1201.kbstream.data.player.PlayerTrackMemory
import com.kennyb1201.kbstream.data.player.SourcePickMemory
import com.kennyb1201.kbstream.data.history.PlaybackHistoryWriter
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.iptv.EpgWriteGate
import com.kennyb1201.kbstream.data.iptv.claimTune
import com.kennyb1201.kbstream.data.mal.MalWrites
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.tmdb.BYW_PICK_COUNT
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tvdb.shownEpisode
import com.kennyb1201.kbstream.data.tvdb.shownSeason
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.domain.streamengine.AutoplayBitrate
import com.kennyb1201.kbstream.domain.streamengine.DebridAddons
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.domain.streamengine.RowMediaType
import com.kennyb1201.kbstream.domain.streamengine.SourceAddonPreference
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.kennyb1201.kbstream.data.watched.ContinueWatchingRefreshBus
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerLauncher
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerPool
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.ui.streams.SourcePickerFilterState
import com.kennyb1201.kbstream.ui.streams.SourceRowMenuRules
import com.kennyb1201.kbstream.data.settings.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import com.kennyb1201.kbstream.data.runCatchingCancellable

/**
 * Ceiling on an addon subtitle read back for validation. A subtitle is
 * kilobytes, so a download past this is mislabeled content and is refused
 * rather than pulled into memory (the main player's own file read cap).
 */
private const val MAX_ADDON_SUBTITLE_BYTES = 8 * 1024 * 1024

/**
 * The MPV backup engine, as a playable activity.
 *
 * It takes the same launch extras as [NativePlayerActivity] on purpose: an
 * ExoPlayer session that hits a wall it cannot come back from (no decoder
 * resources left on the box, a codec MediaCodec has no decoder for) hands its
 * own intent here with the playhead moved into "start_position_ms", so the
 * title continues instead of erroring out. The Settings "Player engine" choice
 * can also open this directly, which is why the resume/watch-history/scrobble
 * half of the player is implemented here and not skipped.
 *
 * What is deliberately NOT here, because it belongs to ExoPlayer or to the
 * box: the Dolby Vision compat layer and the P5 GPU correction (mpv has no DV
 * path), and the live-TV chrome (mpv has no IPTV path). Live channels route
 * through [NativePlayerActivity], which hosts the full guide overlay; this
 * activity never hosts that overlay. Everything else is
 * mirrored rather than approximated: the overlaid chrome is the main player's
 * (clear logo or name, episode row, synopsis, the source badge chips, the cast
 * band, the seekbar with position/duration, play/pause, next episode, SOURCES,
 * switch player, audio, subtitles, speed, aspect, stream info, skip-intro, and
 * the settings side panel), the source list is ordered by the same StreamRanker
 * under the same Settings switch, the audio tuning chain and a now-playing
 * media session are built here too, and the focus / auto-hide rules are the
 * same, so a session that lands here does not feel like a different app. ±10s
 * seeking is the D-pad while the overlay is down, and the hardware/software
 * decoding switch lives in that settings panel.
 *
 * The picker is the main player's picker: the ranked list of sources arrives
 * with the launch extras ([parseSourcesJson]), so SOURCES re-opens mpv on the
 * chosen URL at the playhead instead of throwing the title back, and AUDIO /
 * SUBTITLES name every track mpv found rather than stepping through them
 * blind. Same panel, same rows, same labels and badge chips.
 *
 * Two things the engines genuinely share rather than mirror: the per-title
 * memory (languages, A/V offsets, chosen track - kept under the main player's
 * own key, so a title remembers itself whichever engine played it last) and the
 * end-of-playback panels, which are the same Up Next card and the same
 * Because-you-watched row, built by the same shared code.
 */
/**
 * B6 pure door guard used by every MPV load path. A live load needs a still
 * active captured tune lease; a finished/destroyed activity can never load.
 */
internal fun mpvLoadDoorAllowed(
    isFinishing: Boolean,
    isDestroyed: Boolean,
    isLiveContent: Boolean,
    tuneLease: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Lease?,
    gate: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate =
        com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.shared
): Boolean {
    if (isFinishing || isDestroyed) return false
    if (!isLiveContent) return true
    val lease = tuneLease ?: return false
    return gate.isLeaseActive(lease)
}

/**
 * B8 own-reclaim rule: re-reading the same host for this activity's live tune
 * reuses the still-active lease instead of releasing and reclaiming it. That
 * keeps a pending LoadRequest whose captured lease came from the same host
 * valid. A superseded lease (including an external newer tune) or a different
 * host returns null so the caller releases/claims normally.
 */
internal fun mpvOwnReclaimLease(
    url: String,
    existing: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Lease?,
    isLiveContent: Boolean,
    gate: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate =
        com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.shared
): com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Lease? {
    if (!isLiveContent || url.isBlank() || existing == null) return null
    if (!gate.isLeaseActive(existing)) return null
    if (gate.hostKey(url) != existing.host) return null
    return existing
}

@AndroidEntryPoint
class MpvPlayerActivity : ComponentActivity(), PlayerChromeHost {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(
            com.kennyb1201.kbstream.data.settings.AppLanguage.localizedContext(newBase)
        )
    }

    // ── The graph's singletons ───────────────────────────────────────────────
    // Spec 2026-11-22, item 3: the activity is its own injection point, so the
    // trackers and the addon list it reaches for are the same instances every
    // screen is handed. Filled in before onCreate's body runs.
    @Inject lateinit var tmdbRepository: TmdbRepository
    @Inject lateinit var traktRepository: TraktRepository
    @Inject lateinit var simklRepository: SimklRepository
    @Inject lateinit var bingecatRepository: BingeCatRepository
    @Inject lateinit var addonManager: AddonManager
    @Inject lateinit var addonRepository: AddonRepository
    @Inject lateinit var fanartArtRepository: FanartArtRepository
    @Inject lateinit var playerEpisodes: PlayerEpisodes

    /**
     * The switch-back's launch intent: this session replayed at the MAIN engine.
     *
     * [switchToExoPlayer] builds the switch-back out of THIS activity's own
     * intent, so the base still names MpvPlayerActivity as its component. This
     * is the one place that component is corrected; launched unchanged it
     * opened a second MPV session instead of ExoPlayer, which made the control
     * bar's SWITCH look dead from this side too.
     *
     * The rewrite used to happen in a `startActivityForResult` override. Doing
     * it here makes it explicit at the one call site, and clears the deprecated
     * override. The external-player handoff shares [exoSwitchLauncher] but sets
     * its own component, so it is deliberately not routed through here.
     */
    internal fun exoSwitchIntent(base: Intent): Intent =
        Intent(base).apply {
            setClass(this@MpvPlayerActivity, NativePlayerActivity::class.java)
            // Spec 2026-12-14, F1: the successor is being given the SAME link
            // this engine could not open, so it must know that - otherwise its
            // own failure would hand the row straight back here and the two
            // engines would bounce a dead link between them.
            putExtra(CrossEngineRetry.EXTRA_ENGINE_ALREADY_TRIED, PlaybackEngineKind.MPV.id)
            // The speed this session is playing at travels with the switch
            // (see EXTRA_PLAYBACK_SPEED).
            putExtra(EXTRA_PLAYBACK_SPEED, playbackSpeed)
            // Disarm this session's own Up Next countdown as playback leaves: it
            // is a Handler tick, so it fires whether or not this surface is the
            // one on screen. Left armed behind ExoPlayer it would chain an
            // episode out from under it and replace ExoPlayer's result with its
            // own, which reads exactly like the switch did nothing.
            cancelNextUpAutoAdvance()
        }

    /**
     * Answers this engine's two SWITCH buttons when a press cannot land.
     *
     * The mirror of the main player's guard (see
     * NativePlayerActivity.switchEngineFromButton): [switchToExoPlayer] returns
     * without a word when the session cannot move, and the two moments that
     * happens - a stream still opening, a switch already in flight - are
     * exactly the ones a viewer presses through. Both the failure card's button
     * and the control bar's come through here, so the press is never silent.
     */
    private fun switchToExoPlayerFromButton() {
        val blocked = when {
            playerSwitchStarted -> getString(R.string.player_switch_exo_pending)

            currentUrl.isBlank() && downloadId == null ->
                getString(R.string.player_switch_nothing_playing)

            intent == null || isFinishing || isDestroyed ->
                getString(R.string.player_switch_cant_now)

            else -> null
        }
        if (blocked != null) {
            showToast(blocked, 4_000L)
            return
        }
        switchToExoPlayer(manual = true)
    }

    /**
     * One press of the settings panel's dialogue-boost pads - the only stepper
     * this control has now that the bar's own pair is gone.
     *
     * The mirror of the main player's step (see
     * NativePlayerActivity.stepDialogueBoost): the same scale, the same
     * "Global"-aware step, and the level named on screen rather than left for
     * the viewer to guess at. mpv applies the lift through its own audio filter,
     * so [chooseDialogueBoost] re-issues it and the change is heard within the
     * buffer - this engine has no tunnel to work around, and nothing here has to
     * rebuild the player.
     */
    internal fun stepDialogueBoost(delta: Int) {
        if (rejectIfAudioTuningBypassed()) return
        val next = PlayerAudioTuning.stepDialogueLevel(
            current = dialogueBoostOverride(),
            globalLevel = AppPreferences.getAudioDialogueBoost(this),
            delta = delta
        )
        chooseDialogueBoost(next)
        showToast(getString(R.string.player_toast_dialogue_boost, PlayerAudioTuning.dialogueLevelText(next)), 2_500L)
    }

    private var surface: MpvPlayerView? = null

    // Batch B1/B3/B6: whether the file currently open was restated onto decode.
    private var sessionAudioDecodeRequired = false
    private var observedSyncedNightMode: Boolean? = null

    // --- Touch layer (phones only; the TV path never reaches any of it) ------
    private var mpvTouchGestures: PlayerTouchGestures? = null

    /** The drag-feedback bubble, created on first use and reused after that. */
    private var touchHint: TextView? = null
    private val touchHintHandler = Handler(Looper.getMainLooper())
    private val touchHintHider = Runnable { touchHint?.visibility = View.GONE }
    // Panel refresh-rate matching (Settings → Playback → Match Content Frame
    // Rate), created the first time mpv reports a rate and null when the
    // setting is off — which is what makes the call sites no-ops.
    private var frameRateMatcher: FrameRateMatcher? = null
    // The content rate this session was last told, so a return to the player can
    // re-arm the panel from it (see [rearmFrameRateMatch]). mpv reports its rate
    // when the file loads and the probe reads the stream's head once at session
    // start, so a resumed session has neither - and the stream this engine
    // mostly plays is exactly the one that reports nothing (see [FrameRateProbe]).
    private var lastContentFps: Double? = null
    private var loadingContainer: View? = null
    private var loadingTitle: TextView? = null
    private var loadingSubtitle: TextView? = null
    private var errorContainer: View? = null
    private var errorText: TextView? = null
    private var errorHint: TextView? = null
    private var errorSwitchButton: TextView? = null
    private var errorNextSourceButton: TextView? = null

    /**
     * The failure card's retry on THIS source (see [retryCurrentSource]). The
     * one action that fits a stream that played and then died mid-playback:
     * the link is fine, a segment or a reconnect was not.
     */
    private var errorRetryButton: TextView? = null
    private var bufferingView: View? = null
    private val showMpvBufferingRunnable =
        Runnable { bufferingView?.visibility = View.VISIBLE }

    /**
     * Takes the spinner down and drops any pending show with it: a blip that
     * ended inside the delay must not paint over the loading card, the error
     * card, or the end of the file.
     */
    private fun hideMpvBuffering() {
        handler.removeCallbacks(showMpvBufferingRunnable)
        bufferingView?.visibility = View.GONE
    }
    private var loadingBackdropView: ImageView? = null
    private var loadingLogoView: ImageView? = null

    /**
     * The load splash's backdrop url, kept so the picture can be dropped once the
     * file has a picture and re-loaded for the next source load.
     *
     * Same reason as the main player's splash backdrop: a full-screen backdrop
     * is ~8 MB that used to be held for the life of the session, on top of a
     * demuxer cache this engine fills from the first second. This engine is
     * opened precisely when the box is already struggling, so the block is worth
     * releasing here even more than there.
     */
    private var loadingBackdropArtUrl: String? = null
    // The one shared overlay (player_chrome.xml).
    private var chrome: PlayerChrome? = null
    // The overlay clock's own 1 Hz tick: the shared chrome paints the clock and
    // the readouts, so this just nudges it while the bar is up (mpv's progress
    // callback is roughly once a second, but a paused session reports nothing
    // and the clock still has to move).
    private val clockHandler = Handler(Looper.getMainLooper())
    // E3: when mpv's progress callback already painted this tick, the 1 Hz
    // clock tick must not paint the same chrome a second time. Paused sessions
    // report no progress, so the clock tick still advances the wall clock then.
    private var lastProgressUiElapsedMs = 0L
    private val clockRunnable = object : Runnable {
        override fun run() {
            if (chrome?.isVisible != true) return
            if (SystemClock.elapsedRealtime() - lastProgressUiElapsedMs >= 900L) {
                chrome?.refreshProgress()
            }
            clockHandler.postDelayed(this, 1000L)
        }
    }
    // The shared bar, kept only so this engine's own KEY handling can seek it;
    // the chrome owns its value and its tap/scrub listener. The chapter strip is
    // shared now (spec 2026-11-29): this engine feeds it from libmpv's own
    // chapter list, and the Exo activity feeds the same row from the container
    // reader, so one strip serves both.
    private var seekBar: SeekBar? = null
    private var chapterRow: View? = null
    private var chapterNow: TextView? = null
    private var chapterMarks: List<ChapterMark> = emptyList()

    /**
     * How many chapters mpv itself reports (spec 2026-11-30, F2.2.2).
     *
     * The app's mark list can be empty while mpv already knows the count - the
     * per-index property reads fail before the list is complete - and the strip
     * must still be usable then. Kept beside the marks rather than inside them
     * because the two answer different questions: "which marks can we seek to"
     * and "does this file have chapters at all".
     */
    private var nativeChapterCount = 0

    /**
     * How many times the 1 Hz tick has re-read the chapter list for THIS file.
     *
     * A list that lands without a track-list change still has to complete: mpv
     * reports the count first and the per-index times after, so the first read
     * can catch one mark of twelve (the 2026-11-30 "only 1 chapter, NEXT dead"
     * report). Bounded so a file whose per-index reads never land does not cost
     * a property read every second for the whole session (spec 2026-12-08, F6).
     */
    private var chapterResyncs = 0

    /** C1: libmpv property reads run off the UI thread; only the last sync applies. */
    private val chapterReadExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var chapterSyncGeneration = 0
    private var playPauseButton: ImageView? = null
    // Icon buttons, like the main player's bar (see NativePlayerActivity): this
    // one used to draw "⏭" and "⇄" as font glyphs while SOURCE beside them was a
    // vector, so the two players' bars did not even match each other. SPEED and
    // ASPECT keep their words - a rate and a mode name ARE their state.
    private var playerSwitchButton: ImageView? = null
    private var externalButton: ImageView? = null
    private var speedButton: TextView? = null
    private var aspectButton: TextView? = null
    private var settingsContainer: View? = null
    private var settingsSection: MpvSettingsSection? = null

    // The sleep timer's rows, appended to the same panel column after the
    // engine's own sections; null until the panel is built.
    private var sleepTimerSection: SleepTimerSection? = null

    // The sleep timer's current fade, a multiplier over the volume boost: 1
    // while no fade is running, so the ordinary case writes nothing to mpv.
    private var sleepFadeGain = 1f

    // True between PiP entry and exit: the window is in the corner and playback
    // is deliberately still running (see the PiP block near onDestroy).
    private var isInPiPMode = false
    private var pipActionReceiver: BroadcastReceiver? = null

    // --- Picker: the same side panel the main player opens -------------------
    private var pickerContainer: View? = null
    private var pickerTitle: TextView? = null
    private var pickerList: RecyclerView? = null
    /** SourcePicker Batch I3/I4: in-flight mint cancel guard and row menu. */
    private var pendingSourceSwitchJob: Job? = null
    private var pendingSourceSwitchKey: String? = null
    private var pendingSourceSwitchToken = 0
    private var sourceRowMenu: PickerEpisodeMenu? = null
    // SourcePicker Batch F4: in-player compact filter / sort / search bar.
    private var sourceFilterBar: PlayerSourceFilterBar? = null
    private var sourceFilterState = SourcePickerFilterState()

    /** The episode picker's pinned season strip (see [bindEpisodeSeasonStrip]). */
    private var pickerSeasons: RecyclerView? = null

    /**
     * The strip's one adapter, for the panel's lifetime (spec 2026-11-14,
     * F1(d)). Rebuilding it per bind is what destroyed chip focus: a season
     * switch or a menu refresh replaced the adapter under the D-pad. The main
     * player carries the same field for the same reason.
     */
    private var seasonStripAdapter: SeasonStripAdapter? = null

    /**
     * The selected season's own poster in the episode panel (spec 2026-11-13,
     * F3), and what it is currently showing. The URL is only replaced when a
     * lookup ANSWERS, which is what keeps the previous season's poster up while
     * the next one loads (see [bindEpisodeSeasonPoster]).
     */
    private var pickerSeasonPoster: ImageView? = null
    private var episodePickerPosterUrl: String? = null

    // --- INFO: the main player's readout screen, on this engine -------------
    //
    // The same panel the main player's INFO button raises, with the same ids and
    // filled from mpv's own properties instead of an ExoPlayer track list: what
    // the file actually is (codec, resolution, decoder, HDR, audio layout) and
    // which engine is playing it. This engine used to answer the button with a
    // four-second toast built from [diagnosticsText], which could not be read at
    // TV distance, could not be compared with the other engine's panel, and was
    // gone before a viewer had finished reading the first line.
    private var infoPanel: View? = null
    private var scrim: View? = null

    /** The one HDR-dim alpha for this session, 1f when off (Appearance B1/B2). */
    private var hdrDimAlpha = 1f
    private var infoAddonIcon: ImageView? = null
    private var infoSource: TextView? = null
    private var infoEngine: TextView? = null
    private var infoFile: TextView? = null
    private var infoChapter: TextView? = null
    private var infoVideo: TextView? = null
    /**
     * The panel's live half: buffer, frame rate, dropped frames, speed
     * (2026-12-06, the rows the main player's panel gained at the same time).
     */
    private var infoPlayback: TextView? = null

    /** The add-on logo the panel last asked Glide for (see buildInfoPanel). */
    private var infoLogoShown: String? = null
    private var infoAudio: TextView? = null
    private var infoSubtitle: TextView? = null

    /**
     * The INFO panel's one-second refresh (2026-12-06).
     *
     * The panel was a snapshot taken when it was raised - right for the file's
     * properties, wrong for the live half it now carries: the buffer refills,
     * frames drop, speed changes. Rebuilding it once a second is a handful of
     * mpv property reads, and it stops the moment the panel hides.
     */
    private val infoRefreshHandler = Handler(Looper.getMainLooper())
    private val infoRefreshRunnable = object : Runnable {
        override fun run() {
            if (!infoPanelVisible) return
            buildInfoPanel()
            infoRefreshHandler.postDelayed(this, 1_000L)
        }
    }


    /**
     * The list the picker shows, mirroring the main player's [PickerMode].
     * Each one is a list here rather than a cycle: AUDIO and SUBTITLES name
     * every track mpv found instead of stepping through them blind, which is
     * what the same two buttons do in the main player.
     */
    private enum class PickerMode { SOURCE, AUDIO, SUBTITLE, SPEED }

    private var pickerOpen = false

    /**
     * The row that last held the D-pad inside the picker, so a focus that
     * escapes the panel is handed back to where the viewer was rather than to
     * the top (see [reassertPickerFocus]). Cleared on dismiss: a recycled row
     * must not be focused after the panel is gone.
     */
    private var pickerLastFocus: View? = null

    /** The ranked source list this session was launched with. */
    private var sources: List<Stream> = emptyList()

    /** Index of the playing row in [sources], or -1 when unknown. */
    private var currentSourceIndex = -1

    /** Session bitrate carried from the launch, for the return ticket. */
    private var streamBitrate = 0

    /** True when the carried source list is the persisted actor-ticket window. */
    private var sourcesWindowed = false

    /**
     * The add-on behind each entry of [sources], same order and same length
     * (null when unknown). It rides the launch extras beside `sources_json`
     * (`source_addons`), and it is what lets [nextSourceOrNull] skip the rest
     * of an add-on whose links are dead for this session
     * (see [SourceAddonSession]).
     */
    private var sourceAddons: List<String?> = emptyList()

    /**
     * The add-on TAB the streams picker had selected when this source was
     * pressed, or null when the launch had none (All, or no picker at all -
     * Continue Watching, a next-episode advance, a direct link). Read from the
     * `selected_addon` launch extra, which arrives beside `sources_json`.
     *
     * It is the scope a MANUAL advance is confined to: the error card's TRY
     * NEXT SOURCE walks only this add-on's rows and opens the SOURCES picker
     * when they run out, while every automatic recovery ignores it and walks
     * the merged list (see [tryNextSource]). Session state, never persisted and
     * never applied to the picker's own list.
     */
    private var selectedAddon: String? = null

    /**
     * Addons whose links failed to OPEN in this session (normalized names).
     *
     * Session-scoped: a new playback session starts empty. Deliberately NOT
     * persisted - [com.kennyb1201.kbstream.data.player.SourceAddonMemory] owns
     * the cross-session record; this owns the next ten seconds. Filled by the
     * pre-playback probe before the first load, and by the open-failure path
     * during playback.
     */
    private val sessionDeadAddons = mutableSetOf<String>()

    /**
     * The HTTP client the pre-playback probe uses.
     *
     * libmpv does its own networking, so this Activity has no client for
     * playback - this one exists only for the cheap ranged GET that checks the
     * head of the source list before the engine is asked to open it (see
     * [SourcePlaybackProbe]). Built lazily, so a session with nothing to
     * choose between never pays for it.
     */
    private val probeHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30L, TimeUnit.SECONDS)
            .readTimeout(60L, TimeUnit.SECONDS)
            .build()
    }

    /** Label of the source playing now, for the SOURCES picker's selected row. */
    private var currentSourceLabel: String? = null

    /** Adaptive source downshift on repeated stalls (see RebufferDownshift.kt). */
    private val rebufferDownshift = RebufferDownshiftTracker()

    /** Set once the ranked list is spent: stop re-counting stalls this session. */
    private var rebufferDownshiftGivenUp = false

    /** When the current mid-playback buffer began, or 0 while not buffering. */
    private var bufferingStartedAtMs = 0L

    /**
     * Completed rebuffers this session, and how long they held the picture.
     *
     * The INFO panel's `Rebuffers:` row (spec 2026-12-08). Counted here rather
     * than read from mpv because mpv has no session rebuffer tally, and kept
     * separately from [rebufferDownshift] because that tracker only counts the
     * stalls that are evidence about the SOURCE (short blips and a seek's own
     * refill are deliberately excluded); the panel reports every stall the
     * viewer sat through.
     */
    private var sessionRebufferCount = 0
    private var sessionRebufferTotalMs = 0L

    /** End of the last user seek, so its own buffering is not counted as a stall. */
    private var lastSeekAtMs = 0L

    // --- Stall watchdog (see [armStallWatchdog]) ---------------------------
    //
    // The MPV engine's copy of the main player's VOD watchdog. Same ladder,
    // same thresholds and same cap - mpv's own signals substituted for
    // ExoPlayer's: this engine's playhead ([positionMs], the same figure the 1 Hz
    // clock rides), mpv's demuxer cache for "what is buffered ahead", and
    // [retryCurrentSource] in place of Exo's seek past the buffered edge.
    //
    // Bumped on every arm and every disarm: a tick chain from a previous arming
    // can never fire against a session it no longer owns.
    private var stallWatchdogToken = 0

    /** Recoveries spent on the current quiet spell; cleared by real progress. */
    private var stallRecoveries = 0

    // The learned bitrate ceiling's half of this session (see AutoplayBitrate):
    // the watchdog giving up is this engine's one qualified stall, and a clean
    // play at the end raises an existing ceiling. Once per session - the first
    // qualified stall wins - exactly as the main player's fields of the same
    // name do.
    private var ceilingStallSeen = false
    private var ceilingWritten = false

    /**
     * The engine's mirror of the main player's `firstFrameRendered`: set from
     * [MpvPlayerView.onPictureReady], the moment mpv has a frame to draw.
     *
     * Read by the learned ceiling's clean-play test, which counts a minute PAST
     * THE FIRST FRAME rather than a minute of file loaded - the open of a slow
     * source is not minutes of sustained read (see [noteCleanPlaybackForCeiling]).
     */
    private var firstFrameRendered = false
    private var stallLastProgressAtMs = 0L
    private var stallLastPositionMs = 0L
    private var stallLastBufferedMs = 0L

    /** The playing source's badge chips, for the row the main player shows. */
    private var currentBadges: List<StreamBadge> = emptyList()

    /**
     * The overlay's badge catch-up (spec 2026-12-11, overlay badges, F2) - the
     * same helper the Exo engine uses, so the two overlays cannot drift. Lazy
     * because it reads `lifecycleScope`.
     */
    private val overlayBadges by lazy {
        PlayerBadgeCatchUp(
            scope = lifecycleScope,
            resolve = { stream -> StreamBadgeEngine.badgesFor(applicationContext, stream) },
            currentUrl = { currentUrl }
        )
    }

    /**
     * Stremio bingeGroup of the active stream (behaviorHints.bingeGroup).
     *
     * Persisted into the next-episode handoff so the next episode's resolver
     * can prefer/reuse the same group - exactly as the main player does (see
     * BingeGroupResolver). Without it a binge that passed through this engine
     * lost its provider continuity and re-picked from the raw rank.
     */
    private var currentBingeGroup: String? = null

    /**
     * Best-effort addon display name of the active source, the reuse tier of
     * [BingeGroupResolver.orderedForNextEpisode]. Resolved from the installed
     * addons registry by matching the source label, as the main player does.
     */
    private var currentAddonName: String? = null

    /**
     * The same addon's manifest logo, for the INFO panel's icon - the row the
     * main player's panel carries beside the source line. Null whenever the
     * addon has no logo, or the source is not an addon's at all (a torrent, a
     * live channel): the panel hides the icon rather than showing a blank box.
     */
    private var currentAddonLogoUrl: String? = null

    /** The cast band's members, from the cast_json extra. */
    private var castMembers: List<PlayerCastMember> = emptyList()
    private var panelData: PlayerPanelData = PlayerPanelData()
    private var panelColdFillStarted = false
    private var panelMoreFromKey: String? = null
    private var panelMoreFromJob: Job? = null

    /**
     * Result of a manual handoff back to ExoPlayer (see [switchToExoPlayer]).
     *
     * Started FOR RESULT rather than with startActivity so this activity stays
     * in the chain and forwards whatever the other engine decides: whoever
     * started the player then gets its result exactly as if this session had
     * been that engine all along, which is what keeps "next episode" (and the
     * watch-history handoff behind it) working across the switch.
     */
    private val exoSwitchLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (!isFinishing && !isDestroyed) {
            setResult(result.resultCode, result.data)
            finish()
        }
    }

    /** One handoff at a time: a second press must not stack a second ExoPlayer. */
    private var playerSwitchStarted = false

    /**
     * Set when this session leaves for a person page. Navigation is a pause,
     * not an exit: the navigate path files its own save and pause scrobble, and
     * onStop must not follow with a stop that would mark the episode watched.
     */
    private var actorHandoffStarted = false

    /**
     * True while a side panel is up - the settings box or the picker (see
     * [showPicker]) - so BACK closes it first, the chrome stops auto-hiding,
     * and the focus system owns the D-pad. [pickerOpen] says which one it is.
     */
    private var settingsOpen = false

    /** True while the seekbar is being dragged, so progress cannot fight it. */
    // Scrubbing lives with the shared bar now; this reads it so the skip
    // prompt and the progress tick still leave a drag alone.
    private val scrubbing: Boolean
        get() = chrome?.isScrubbing == true

    // --- Overlay-less hold-to-scrub ---------------------------------------
    //
    // LEFT/RIGHT with the overlay down seeks this engine's video, and holding it
    // keeps seeking faster (see [ScrubAcceleration]). A quick tap keeps the
    // shape it always had - one ten-second step, and the overlay comes up so the
    // bar can be used for the rest - but a press held past
    // [ScrubAcceleration.HOLD_START_MS] walks the playhead at the shared ramp's
    // rate and leaves the overlay down: raising it mid-hold would hand the D-pad
    // to the seek bar in the middle of the scrub the viewer is asking for.
    //
    // [mpvScrubTargetMs] is the position the viewer has scrubbed TO, owned here
    // rather than read back from mpv: every tick asks for a seek, and mpv's own
    // reported position lags them by the time the seeks take to land.
    private var mpvScrubDirection = 0  // -1 = back, 1 = forward, 0 = idle
    private var mpvScrubTargetMs = 0L
    /**
     * Where the current run of quick presses stands (see [SeekStepLadder]).
     *
     * One press is the ten-second step this engine always had; a second press
     * before the burst window closes walks 30 s, 1 min, 3 min, 10 min. The bar's
     * keys and the surface's share the ladder, because the viewer repeats one
     * gesture rather than two. Held keys do not climb it: their repeats belong
     * to the ramp, not to the ladder.
     */
    private var mpvSeekLadder: SeekStepLadder.State? = null
    private var mpvScrubHeldMs = 0L
    private var mpvScrubExtended = false
    private val mpvScrubHandler = Handler(Looper.getMainLooper())
    private val mpvScrubRunnable = object : Runnable {
        override fun run() {
            if (mpvScrubDirection == 0) return
            val view = surface ?: return
            val duration = view.durationMs().takeIf { it > 0 } ?: return
            mpvScrubHeldMs += ScrubAcceleration.TICK_MS
            mpvScrubTargetMs =
                (mpvScrubTargetMs + ScrubAcceleration.stepFor(mpvScrubHeldMs) * mpvScrubDirection)
                    .coerceIn(0L, duration)
            view.seekTo(mpvScrubTargetMs)
            showScrubReadout()
            mpvScrubHandler.postDelayed(this, ScrubAcceleration.TICK_MS)
        }
    }
    private val mpvScrubHoldStarter = Runnable {
        if (mpvScrubDirection == 0) return@Runnable
        mpvScrubExtended = true
        mpvScrubHeldMs = 0L  // The ramp starts here
        mpvScrubHandler.post(mpvScrubRunnable)
    }

    // --- Audio tuning: the main player's AUDIO section, on this engine -----
    //
    // Same three knobs, same option lists ([PlayerAudioTuning]), same storage:
    // -1 means "follow the global Settings value", anything else is remembered
    // for this title alone under the main player's own key.
    private var audioDownmix = -1
    private var audioDialogueBoost = -1
    private var audioVolumeBoostDb = -1

    // --- Session media: the system's own now-playing surface ---------------
    //
    // The main player builds a media3 `MediaSession` over its ExoPlayer; mpv is
    // not a media3 `Player`, so the same feature is built here on the platform
    // session API instead - which is what media3's own session is a wrapper for
    // anyway. What the viewer gets is the part that matters and the reason the
    // main player has one at all: a now-playing card other apps and the system
    // can see, working transport buttons outside this app, and a tap on that
    // card that comes back to the player it was raised for.
    private var mediaSession: MpvMediaSession? = null

    /** Request code for the session's tap-to-open pending intent. */
    private val mediaSessionRequestCode = 1002

    /**
     * What the device's subtitle picker may return. The two named types are
     * SubRip and WebVTT (what OpenSubtitles and most exporters produce); the
     * trailing wildcard is the escape hatch for a box that reports a subtitle
     * as plain text or with no type at all, which is why the main player's
     * picker has the same fallback.
     */
    private val subtitleMimeTypes = arrayOf(
        "application/x-subrip",
        "application/x-subtitle-vtt",
        "text/vtt",
        "text/plain",
        "*/*"
    )

    // --- External subtitles: the other half of the main player's SUBTITLES
    // picker ---------------------------------------------------------------
    private var externalSubtitleUri: Uri? = null
    private var externalSubtitleName: String? = null
    // Picker row identity of the sidecar the viewer picked (addon or online
    // search result), so reopening selects that row instead of OPEN FILE.
    private var activeSubtitleRowKey: String? = null

    /** Addon-pick metadata handed to the next attachExternalSubtitle call. */
    private var pendingSubtitleDisplayName: String? = null
    private var pendingSubtitleRowKey: String? = null

    /**
     * True once the per-video remembered subtitle has been consulted. One
     * restore per session, so a source switch that follows a deliberate clear
     * does not put the file back.
     */
    private var subtitleMemoryRestored = false

    /** Addon-published subtitle offers for this video, shown in the picker. */
    private var addonSubtitleOffers: List<SubtitleEntry> = emptyList()
    private var addonSubtitleFailures: List<AddonDiscoveryFailure> = emptyList()
    private var addonSubtitleFetchJob: Job? = null
    private val addonSubtitleDownloads = mutableMapOf<String, Uri>()

    /** The picker mode on screen, so late addon offers can repaint it. */
    private var currentPickerMode: PickerMode? = null

    /** Results of the last online search, rendered as rows while they stand. */
    private var onlineSubResults: List<SubtitleSearchResult> = emptyList()
    private var onlineSubLoading = false
    private var onlineSearchSerial = 0

    /**
     * Set once an automatic OpenSubtitles fetch has been attempted this
     * session, so the file-loaded callback cannot start a second one. The
     * main player has the same pair for the same reason (see
     * [NativePlayerActivity.maybeAutoFetchSubtitle]).
     */
    private var autoSubtitleFetchTried = false
    private var autoSubtitleFetchInFlight = false

    /** F6: true only when this episode's auto-fetch actually attached a subtitle. */
    private var autoSubtitleFetchAttached = false

    /**
     * Incremented on every viewer subtitle choice (manual track, OFF, file,
     * online/addon pick, panel language). An auto-fetch captures it at launch
     * and drops its stale result if the viewer decided while it was in flight.
     */
    private var subtitleChoiceSerial = 0

    /**
     * Set once the NEXT episode's subtitle has been asked for. The end panels
     * are raised from more than one place (the credits trigger and the real end
     * of file), so without this each of them would start its own fetch.
     */
    private var subtitlePrefetchStarted = false

    /**
     * The device's own file picker, for a subtitle mpv has no way to know
     * about. The picked document is copied into the app cache before mpv sees
     * it, so what mpv is handed is always a plain file path rather than a
     * content:// URI it may have no protocol for.
     */
    private val externalSubtitlePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) attachExternalSubtitle(uri)
    }

    // --- Playback shape, and what this title remembers ----------------------
    private var playbackSpeed = 1f
    private var resizeModeIndex = 0
    private var subtitleSize = 1
    private var subtitleBackground = 0
    private var subtitlePosition = 0

    /** The main player's per-title key, so both engines recall the same thing. */
    private var titleKey: String? = null
    private var audioLanguage = ""
    private var subtitleLanguage = ""
    private var audioDelayMs = 0
    private var subtitleOffsetMs = 0
    private var audioTrackSignature = ""
    private var sourceOrigin = AudioLanguageGuard.MANUAL
    private var languageAdvanceCount = 0
    private val languageDeadUrls = mutableSetOf<String>()
    private val wrongLanguageWarnedUrls = mutableSetOf<String>()
    private var lastAudioVerdictKey = ""
    private var audioWorkedRememberedFor = ""
    /**
     * True while the file-open pass had NO audio track list to work from (see
     * [applyRememberedTracks]), so the pick it was asked to apply never landed
     * and mpv's own default track is playing instead.
     *
     * The pass runs from mpv's file-loaded callback, and mpv's track list is
     * not final at that moment for every stream: a split stream's audio arrives
     * afterwards through `audio-add`, and a container index that is still being
     * built reports its tracks in a later `track-list` change. [onTrackListChanged]
     * is what re-runs the pass once there is a list to choose from.
     */
    private var audioSelectionWaitingForTracks = false
    /** Fingerprint of the audio list the last selection pass saw, so a growing
     *  list (partial `[fr]`, later `[fr, en]`) re-runs the pick without chasing
     *  our own selected-flag change. */
    private var appliedAudioTrackFingerprint = ""
    /**
     * Explicit per-show "no subtitles" (the picker's OFF), remembered like the
     * main player's bridge does: a blank subtitle language means "Auto, follow
     * the global MODE", so the refusal has to be its own fact or the next file
     * open re-arms a track the viewer turned off.
     */
    private var subtitlesOff = false
    /** One specific subtitle track in this show's files ("language|codec|0"). */
    private var subtitleTrackSignature = ""

    // --- End of episode, mirroring the main player ---------------------------
    private var nextUpPanel: LinearLayout? = null
    private var nextUpThumb: ImageView? = null
    private var nextUpShowTitle: TextView? = null
    private var nextUpEpisodeLabel: TextView? = null
    private var nextUpEpisodeTitle: TextView? = null
    private var nextUpCountdown: TextView? = null

    /** The countdown's progress bar, driven by [nextUpCountdownRunnable]. */
    private var nextUpCountdownBar: ProgressBar? = null
    private var btnNextPlay: TextView? = null
    private var btnNextDismiss: TextView? = null

    /** True once the end-of-episode card has been raised (once per session). */
    private var endPanelsShown = false
    private var pendingNextSeason: Int? = null
    private var pendingNextEpisode: Int? = null
    private var overlayNextPrefetchKey: String? = null
    private var pendingNextEpisodeName: String? = null
    // The next episode's synopsis, from the same TMDB lookup as the name and
    // still. Carried into the handoff so the next session's overlay does not
    // open on the FINISHED episode's text.
    private var pendingNextEpisodeOverview: String? = null
    private var nextUpCountdownRemaining = 0
    private var nextUpCountdownHeld = false

    /**
     * This session's one attempt at warming the next episode's sources (see
     * [prewarmNextSources]). The card can be raised again after a seek back
     * into the credits; a second warm would be a second round of requests.
     */
    private var nextSourcesPrewarmed = false

    /**
     * True once the END OF THIS FILE has been declared, by either end path (see
     * [routeAfterCompletedEnd]).
     *
     * Why the countdown needs it (2026-11-20, tt7678620 S01E28 on mpv):
     * `keep-open=yes` makes mpv hold the last frame with a pause of its OWN, the
     * view mirrors that into `pauseState`, and [nextUpCountdownRunnable]'s
     * viewer-pause protection read that as the viewer having paused - so after a
     * decoder handoff the card sat on "Paused - playing next when you resume"
     * forever. At end-of-file there is nothing to resume: the file is over, and
     * the pause belongs to the engine, not to a person. Declared, the EOF pause
     * stops holding the countdown and the handoff happens.
     *
     * Declared, not inferred from `pauseState`: that flag also drives the
     * play/pause icon and the pause-save, so the distinction between "the viewer
     * paused" and "mpv paused at EOF" is made here, at the one consumer that
     * needs it, rather than by changing what `pauseState` means everywhere.
     */
    private var endDeclared = false

    /**
     * Latched the first time this session hands playback to the next episode,
     * so the card's PLAY NEXT and the auto-advance countdown - both of which
     * run through [launchNextEpisode] - cannot chain out twice and start the
     * same next episode a second time.
     */
    private var nextEpisodeHandoffStarted = false

    private val nextUpCountdownHandler = Handler(Looper.getMainLooper())
    private val nextUpCountdownRunnable = object : Runnable {
        override fun run() {
            // A sleep timer armed while this countdown was already running (the
            // card opens during the credits, so that is the ordinary way the two
            // meet) wins: the countdown stops here instead of handing off seconds
            // before the end the timer is waiting for. Re-checked every tick, so
            // the timer is honored whenever it is armed - up to the last second.
            if (sleepTimerBlocksAutoAdvance(SleepTimer.state.value)) {
                nextUpCountdownHeld = false
                nextUpCountdownRemaining = 0
                nextUpCountdown?.text = getString(R.string.player_stopping_here_sleep_timer)
                return
            }
            // A paused session must not advance (see the Exo engine's twin - its
            // own comment already conceded this Handler fires whether or not the
            // surface is playing). Holding, not disarming: no decrement, the tick
            // re-posts, and a resume continues from the remaining count. The
            // surface's paused flag is this engine's playWhenReady equivalent
            // (the same one isPlaybackActive reads).
            //
            // ...unless the end has been declared. mpv pauses ITSELF at EOF
            // (keep-open holds the last frame), and that pause is not a viewer's:
            // there is no remaining playback for a resume to return to, so
            // holding on it deadlocks the handoff (2026-11-20 field report). Mid-
            // episode `endDeclared` is false and the protection is exactly what
            // it always was.
            if (surface?.isPaused() != false && !endDeclared) {
                if (nextUpCountdownRemaining > 0) {
                    nextUpCountdown?.text = getString(R.string.player_paused_playing_next_when_you_resume)
                    nextUpCountdownBar?.progress = nextUpCountdownRemaining
                }
                nextUpCountdownHandler.postDelayed(this, 1_000L)
                return
            }
            nextUpCountdownRemaining--
            if (nextUpCountdownRemaining <= 0) {
                // The countdown fired unattended: count this as an auto-advanced
                // episode for the "Are you still there?" binge watchdog.
                if (AppPreferences.getStillTherePrompt(this@MpvPlayerActivity)) {
                    val count = AppPreferences.getConsecutiveAutoplays(this@MpvPlayerActivity) + 1
                    AppPreferences.setConsecutiveAutoplays(this@MpvPlayerActivity, count)
                }
                advanceToPendingNext(fromCountdown = true)
                return
            }
            nextUpCountdown?.text = getString(R.string.player_playing_next_in_1_value, nextUpCountdownRemaining.toString())
            // Drains with the number above it (see the Exo engine's twin).
            nextUpCountdownBar?.progress = nextUpCountdownRemaining
            nextUpCountdownHandler.postDelayed(this, 1_000L)
        }
    }

    /**
     * Disarms the Up Next countdown.
     *
     * A session that has handed playback over (see [switchToExoPlayer]) or is
     * being torn down must not chain out from behind the player that is
     * actually on screen: this countdown is a Handler tick, so it fires
     * whether or not the surface is playing, and a backgrounded session doing
     * that starts the next episode a second time.
     *
     * Called from four places, and the first two are the session ending:
     *  - [onStop], the ordinary way a session leaves the screen;
     *  - [onDestroy], the safety net for a session destroyed without a stop;
     *  - the switch handoff, where another engine takes the same title over;
     *  - the panel dismiss and the sleep-timer exit, which hide the card it
     *    belongs to ([hideEndPanels], [exitForSleepTimer]).
     *
     * Deliberately NOT in [onPause]: Picture-in-Picture calls it without a stop,
     * and playback continues in the corner - the countdown has to survive that,
     * exactly as the main player's does.
     */
    private fun cancelNextUpAutoAdvance() {
        nextUpCountdownHeld = false
        nextUpCountdownRemaining = 0
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
    }

    /**
     * Takes the end-of-episode cards down, with their countdown and their
     * credits-mode geometry.
     *
     * They belong to the source and the episode that just ended, and the
     * countdown is the dangerous half: it is a Handler tick, so it fires whether
     * or not the surface is playing. Switching sources during the credits - the
     * ordinary case, since that is when the cards are up - used to leave the card
     * over the new file and let the countdown chain to the next episode a moment
     * later, mid-new-source. The main player now resets the same state on a
     * source switch (see NativePlayerActivity.switchToSource), which is the
     * direction the parity actually runs: this engine reset the panels per
     * source first, and the comment here used to claim ExoPlayer did too, when
     * it did not (spec C5/D2).
     */
    private fun hideEndPanels() {
        cancelNextUpAutoAdvance()
        nextUpPanel?.visibility = View.GONE
        becauseYouWatchedPanel?.visibility = View.GONE
        // The credits panel shrinks the video into a corner while it is up, and
        // the next source loads into that same surface.
        exitCreditsMode()
        endPanelsShown = false
    }

    /**
     * Closes the end-of-episode "Up next" card without ending the session.
     *
     * Back on this card used to reach exitPlayer(), so the press a viewer makes
     * to wave it away left the title instead. Dismissing hides the card with its
     * countdown (see [hideEndPanels]) and lands the D-pad back on the controls, so
     * the session stays open and Next or a second Back remain available.
     */
    private fun dismissNextUpPanel() {
        if (nextUpPanel?.visibility != View.VISIBLE) return
        hideEndPanels()
        if (controlsVisible) {
            playPauseButton?.requestFocus()
            keepControlsVisible()
        } else {
            showControls()
        }
    }

    // --- Because you watched (end-credits recommendations) ------------------
    //
    // The row itself is the shared [BecauseYouWatchedUi], the same one the main
    // player raises: the picks, the featured strip and the pill focus rules can
    // not drift between the engines. Only the handoff differs - this engine
    // hands the pick back to MainActivity with the same result extras the main
    // player uses, so the navigation side needs no engine-specific branch.
    private var becauseYouWatchedPanel: LinearLayout? = null
    private var bywTitle: TextView? = null
    private var bywRow: LinearLayout? = null
    private var bywUi: BecauseYouWatchedUi? = null
    private var bywDismissed = false
    private var bywWarmPlan: BywPanelPlan? = null
    private var bywWarmIdentity: String? = null
    private var bywWarmStarted = false

    /** True while the panel is up over a shrunk (corner) video. */
    private var creditsModeActive = false

    /** The panel's XML layout params, restored when credits mode ends. */
    private var creditsModePanelParams: FrameLayout.LayoutParams? = null

    // --- IntroDB: the skip prompt, and the credits marker the end-of-episode
    // panel times itself against -------------------------------------------------
    //
    // The rows themselves and the rules for using them are shared with the main
    // player ([fetchIntroDbStamps], [AutoSkipRules]); what lives here is only
    // this engine's side of it - following mpv's playhead and seeking with mpv.
    // Having the rows at all is what lets the panel open as the credits start
    // here just as it does in the main player.
    private var introDbStamps = emptyList<IntroDbStamp>()
    private var introDbEpisodeSets: List<List<IntroDbStamp>>? = null
    private var hiddenSkipSegments: Set<IntroDbSuppression> = emptySet()
    private var introDbPrefetchJob: Job? = null
    private var introDbLookupRequest = 0
    private var introDbDurationRetryDone = false

    /**
     * The rows the prompt reads: the network chain's, plus one derived from any
     * chapter title that names a kind the chain left empty (spec 2026-12-08,
     * F4). Computed at read time because the chapter list and the chain answer
     * in either order; chapter rows are button-only and never override a real
     * source's kind. Wrong-timing suppressions filter before any offer (F4).
     */
    // D7: effective stamps are rebuilt only when an input changes, never on the
    // progress tick. References are compared; every writer replaces its list.
    private var effectiveStampsCache: List<IntroDbStamp> = emptyList()
    private var effectiveStampsRuntimeMs = -1L
    private var effectiveStampsStampsRef: List<IntroDbStamp>? = null
    private var effectiveStampsSetsRef: List<List<IntroDbStamp>>? = null
    private var effectiveStampsChaptersRef: List<ChapterMark>? = null
    private var effectiveStampsHiddenRef: Set<IntroDbSuppression>? = null
    private var effectiveStampsParent: String? = null
    private var effectiveStampsSeason: Int? = null
    private var effectiveStampsEpisode: Int? = null
    private var effectiveStampsKids = false
    private var effectiveStampsSpoilerFree = false

    private fun effectiveIntroStamps(): List<IntroDbStamp> {
        if (isLiveContent) return emptyList()
        val runtimeMs = durationMs.takeIf { it > 0L } ?: 0L
        val kids = activeKidsMaxAge() != null
        val spoilerFree = AppPreferences.getSpoilerFree(this)
        if (runtimeMs == effectiveStampsRuntimeMs &&
            introDbStamps === effectiveStampsStampsRef &&
            introDbEpisodeSets === effectiveStampsSetsRef &&
            chapterMarks === effectiveStampsChaptersRef &&
            hiddenSkipSegments === effectiveStampsHiddenRef &&
            parentId == effectiveStampsParent &&
            season == effectiveStampsSeason &&
            episode == effectiveStampsEpisode &&
            kids == effectiveStampsKids &&
            spoilerFree == effectiveStampsSpoilerFree
        ) {
            return effectiveStampsCache
        }
        val baseStamps = introDbEpisodeSets?.let { sets ->
            composeMultiEpisodeStamps(sets, runtimeMs)
        } ?: introDbStamps
        val merged = if (chapterMarks.isEmpty()) {
            baseStamps
        } else {
            baseStamps.withChapterStamps(
                chapterMarks.mapIndexed { index, mark ->
                    val title = displayChapterTitle(this@MpvPlayerActivity, mark.title, index, kids, spoilerFree)
                    ChapterTitleSpan(
                        mark.timeMs,
                        title.takeIf { !kids && !spoilerFree && !mark.title.isNullOrBlank() }
                    )
                },
                runtimeMs
            )
        }
        val result = if (hiddenSkipSegments.isEmpty()) merged else filterSuppressedIntroDbStamps(
            merged, hiddenSkipSegments, parentId, season, episode
        )
        effectiveStampsRuntimeMs = runtimeMs
        effectiveStampsStampsRef = introDbStamps
        effectiveStampsSetsRef = introDbEpisodeSets
        effectiveStampsChaptersRef = chapterMarks
        effectiveStampsHiddenRef = hiddenSkipSegments
        effectiveStampsParent = parentId
        effectiveStampsSeason = season
        effectiveStampsEpisode = episode
        effectiveStampsKids = kids
        effectiveStampsSpoilerFree = spoilerFree
        effectiveStampsCache = result
        return result
    }

    /**
     * Dims the chrome while HDR is actually engaged (spec 2026-12-08, F7).
     *
     * mpv reports the DECODED picture's gamma - `pq` or `hlg` - which is what
     * the panel is really showing, and the display's CURRENT mode must report
     * the same HDR type. Both are needed: an SDR TV tone-mapping HDR content has
     * no bloom for a bright bar to fight, and the spec is explicit that a
     * claimed HDR file is not an engaged one. The viewer's setting gates the
     * pair (F7 follow-up, off by default), so OFF leaves this chrome exactly as
     * bright as it is on SDR.
     */
    private fun applyHdrDim() {
        val gamma = runCatching { MpvBackend.getPropertyString("video-params/gamma") }
            .getOrNull()
            ?.lowercase(java.util.Locale.ROOT)
        val contentType = PlayerHdrDim.contentHdrTypeFromGamma(gamma)
        // Appearance B3: match against the display's CURRENT mode HDR types,
        // not its broader capability list.
        val types = currentDisplayModeHdrTypes(this)
        val level = PlayerHdrDim.Level.fromStored(AppPreferences.getHdrChromeDimLevel(this))
        val dimmed = PlayerHdrDim.shouldDim(
            contentHdrType = contentType,
            displayCurrentHdrTypes = types,
            dimEnabled = AppPreferences.getHdrChromeDim(this)
        )
        val alpha = PlayerHdrDim.chromeAlpha(dimmed, level)
        hdrDimAlpha = alpha
        chrome?.setHdrDim(dimmed, level)
        applyHdrChromeAlpha(alpha)
        // B2: subtitles dim with the rest at the same single alpha (libass opacity).
        surface?.setSubtitleHdrDim(dimmed, level)
    }

    /**
     * Applies the single HDR alpha to the chrome outside chrome_layer: the
     * picker/settings panels, INFO, Up Next, the BYW panel and the error plate.
     * The chrome layer itself is dimmed once by PlayerChrome.setHdrDim; the
     * scrim stays untouched by design.
     */
    private fun applyHdrChromeAlpha(alpha: Float) {
        listOf(
            R.id.mpv_picker_container,
            R.id.mpv_settings_container,
            R.id.info_panel,
            R.id.mpv_next_up_panel,
            R.id.mpv_byw_panel,
            R.id.mpv_error
        ).forEach { id ->
            findViewById<View>(id)?.let { it.alpha = alpha }
        }
    }

    /**
     * The `vid` this session had before it went off screen (spec 2026-12-08,
     * F7). Null when nothing was released.
     *
     * Decoder-pool exhaustion is a known failure class on these boxes, and a
     * backgrounded session that keeps its hardware decoder starves the next one
     * - the reason the Exo engine already tears its player down in onStop. mpv
     * is not torn down here (its position/tracks are the session), so the video
     * decode itself is what is handed back: `vid=no` closes the decoder and
     * leaves demux/audio/position exactly where they were, and the explicit id
     * is put back on return.
     */
    private var backgroundVidRestore: String? = null

    /** Releases mpv's video decoder while the session is off screen, paused. */
    private fun releaseMpvVideoDecoderForBackground() {
        // Picture-in-Picture is still drawing: there is nothing to give back.
        if (isInPictureInPictureMode) return
        if (surface == null) return
        if (backgroundVidRestore != null) return
        val vid = runCatching { MpvBackend.getPropertyString("vid") }.getOrNull()
        if (vid.isNullOrBlank() || vid == "no") return
        backgroundVidRestore = vid
        runCatching { MpvBackend.setPropertyString("vid", "no") }
            .onSuccess {
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "background: released the mpv video decoder (vid=$vid)"
                )
            }
            .onFailure {
                // Nothing was released, so nothing must be restored.
                backgroundVidRestore = null
                android.util.Log.w("PLAYER_BG", "could not release the mpv decoder", it)
            }
    }

    /**
     * Puts the video track back after a background release.
     *
     * `auto` is the fallback and not the first choice: the viewer may have
     * picked a track by hand, and the id restores exactly that one. If mpv will
     * not take the id (the source was replaced while away), `auto` is the
     * engine's own choice and is always a picture rather than a black screen
     * with audio - the failure the spec names.
     */
    private fun restoreMpvVideoDecoderAfterBackground() {
        val vid = backgroundVidRestore ?: return
        backgroundVidRestore = null
        if (surface == null) return
        val restored = runCatching { MpvBackend.setPropertyString("vid", vid) }.isSuccess
        if (!restored) runCatching { MpvBackend.command("set", "vid", "auto") }
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "foreground: resumed the mpv video decoder (vid=$vid restored=$restored)"
        )
    }

    /** The segment the playhead is inside, as last offered by [updateSkipPrompt]. */
    private var activeSkipStamp: IntroDbStamp? = null

    /** D2: a dismissed segment stays silent until seek out-and-back. */
    private var dismissedSkipKey: String? = null

    /** D3: the last auto-skipped segment, for the notice's Undo. */
    private var lastAutoSkippedStamp: IntroDbStamp? = null
    private var lastAutoSkippedKey: String? = null
    private val undoSuppressedAutoSkip = mutableSetOf<String>()
    private var skipLongPressRunnable: Runnable? = null
    private var skipLongPressFired = false

    /**
     * Segments already skipped with no press, so an automatic skip happens at
     * most once per session - seeking back into an intro on purpose must not be
     * fought. Keys come from [AutoSkipRules.key].
     */
    private val autoSkippedSegments = mutableSetOf<String>()

    /** True once the file is open: the prompt must never appear over the splash. */
    private var fileLoaded = false

    /**
     * Until this **elapsed-realtime** instant a MEDIA_PAUSE is treated as the
     * spurious Fire OS kind, or 0 when no window is open (spec 2026-11-17, F1).
     *
     * Armed per file load in [onFileLoaded] - once per file, which is what
     * `FILE_LOADED` is - so a resolution change (`VIDEO_RECONFIG`) or a
     * re-applied track cannot reopen it mid-episode.
     */
    private var spuriousPauseGuardUntilMs = 0L

    /**
     * Whether this file's spurious-pause window has been opened yet (spec audit
     * 2026-11-18, Player M1). File-loaded closes it; the first PICTURE opens it.
     */
    private var spuriousPauseGuardArmedForFile = false

    /** Whether a MEDIA_PAUSE arriving right now is the spurious kind (F1). */
    private fun spuriousPauseGuardActive(): Boolean =
        spuriousPauseGuardUntilMs > 0L &&
            SystemClock.elapsedRealtime() < spuriousPauseGuardUntilMs

    /** One line per swallowed external pause, naming the path and its half of the guard. */
    private fun noteSpuriousPauseSwallowed(path: String) {
        val state = if (!sessionHasPlayed()) "pre-frame" else "load-window"
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "spurious pause swallowed: $path $state"
        )
    }

    /**
     * True when THIS listener paused the session on an audio-focus loss, so a
     * gain may undo it (spec 2026-11-17, F2).
     *
     * Set only when the loss actually stopped a PLAYING session, so a viewer who
     * had already paused keeps their pause - and cleared by every viewer pause /
     * play, so a manual pause after the interruption is never resumed.
     */
    private var pausedByFocusLoss = false

    /** A6: throttled periodic progress save state (same 5s cadence as Exo). */
    private var lastPeriodicSaveElapsedMs = 0L
    private var lastPeriodicSavePositionMs = 0L

    /**
     * Ranked sources this session has already failed to OPEN, for the
     * open-failure ladder (see [PlaybackRecoveryRules.shouldAdvancePastOpenFailure]).
     *
     * A session counter, not per-source state: [switchToSource] resets the
     * state belonging to the source being left and must NOT reset this one, or
     * the ladder would walk the whole list forever. It is cleared where a file
     * actually opens - see [onFileLoaded].
     */
    private var openFailureSourcesTried = 0

    /** When the source on screen started opening (spec 2026-12-14, F3a). */
    private var sourceAttemptStartedAtMs = 0L

    /**
     * How the last source ended, for the NEXT switch's trace line: `host=…
     * result=open|fail ms=…`.
     *
     * The 11:08 paste listed a source switch per recovery but said nothing
     * about the source being left - not which host refused it, and not how long
     * it burned - so "dead TLS host" and "slow host" read the same. This is the
     * field the switch line prints.
     */
    private var lastAttemptOutcome = "-"

    /**
     * The engine that has ALREADY refused the link this session is on, when this
     * session arrived from one (spec 2026-12-14, F1).
     *
     * Null means nobody has tried it: this engine's own open failure may hand the
     * row to the other engine instead of walking past it. Cleared whenever the
     * source changes, because the marker belongs to one link, not the session.
     */
    private var crossEngineTried: PlaybackEngineKind? = null

    /**
     * Sources this session has walked past because their DECODER would not
     * start (see [PlaybackRecoveryRules.shouldAdvancePastDecoderFailure]).
     *
     * A third budget, beside the open-failure and no-video ones, and for the
     * same reason: a decoder refusal is evidence about this box and this
     * encode, not about the link, so it must not spend the attempts that exist
     * for a dead link - nor be spent by them (audit S-F13).
     */
    private var decoderFailureSourcesTried = 0

    /**
     * Sources this session has walked past for producing no video frame (see
     * [noVideoCheck]). Its own budget, because "no picture" and "will not open"
     * are different failures and one must not spend the other's attempts.
     */
    private var noVideoSourcesTried = 0

    /**
     * Set once a launch that reused a cached debrid link has had that link
     * forgotten, so a session that walks several errors forgets at most once.
     * See [invalidateCachedLinkBeforeFirstFrame].
     */
    private var linkCacheInvalidated = false

    /** Batch E: one CDN re-mint probe per TorBox source, never a loop. */
    private var torBoxOpenRemintTried = false

    // --- Session state, read from the launch intent -------------------------
    private var currentUrl = ""
    /** Non-null when this session was launched for a DOWNLOAD (cache-only Exo). */
    private var downloadId: String? = null
    private var currentAudioUrl: String? = null
    private var parentId = ""
    private var parentType = ""

    /** B1: guide catch-up recording — VOD semantics with the channel parent route. */
    private var catchUpSession = false
    private val isLiveContent: Boolean
        get() = PlaybackContentKind.isLive(parentType, catchUpSession)

    /** B2: host lease held by an MPV live tune so preview/prefetch coalesce. */
    private var tuneLease: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Lease? = null

    private fun claimTuneLease(url: String) {
        val gate = com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.shared
        val existing = tuneLease
        // B8: own-reclaim for the same host reuses the live lease so a pending
        // load captured against it remains valid. Superseded/different-host
        // leases still release and claim a fresh token below.
        val own = mpvOwnReclaimLease(url, existing, isLiveContent, gate)
        if (own != null) {
            tuneLease = own
            armTuneLeaseFor(own, surface)
            return
        }
        tuneLease?.release()
        val lease = if (isLiveContent && url.isNotBlank()) {
            val previewHeld = gate.activeRole(url) ==
                com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Role.PREVIEW
            com.kennyb1201.kbstream.data.reporting.LivePlaybackDiagnostics
                .notePreviewAtTune(previewHeld)
            gate.claimTune(url)
        } else {
            null
        }
        tuneLease = lease
        // B5: arm only against the built surface/view. onCreate claims before
        // bindViews creates the view, so binding re-arms the lease below.
        if (lease != null) armTuneLeaseFor(lease, surface)
    }

    private fun armTuneLeaseFor(
        lease: com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Lease,
        view: MpvPlayerView?
    ) {
        if (view == null) return
        val gate = com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.shared
        gate.armSupersede(lease) {
            val stop = Runnable { runCatching { view.stopPlayback() } }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                stop.run()
            } else {
                handler.post(stop)
            }
        }
    }

    private fun releaseTuneLease() {
        tuneLease?.release()
        tuneLease = null
    }

    /**
     * B6: every MPV load door (launch, source switch, watchdog reconnect, and
     * audio-restate reload) passes this guard. A finished/destroyed activity or
     * a live tune whose captured lease was superseded cannot start a socket.
     */
    private fun mpvLoadAllowed(): Boolean = mpvLoadDoorAllowed(
        isFinishing = isFinishing,
        isDestroyed = isDestroyed,
        isLiveContent = isLiveContent,
        tuneLease = tuneLease
    )

    private fun loadMpv(view: MpvPlayerView, request: MpvPlayerView.LoadRequest) {
        if (!mpvLoadAllowed()) return
        // B7: capture the lease and lifecycle now; the request carries them
        // into startPendingLoad so a deferred load cannot open a socket after
        // the tune was superseded or the activity started finishing.
        val live = isLiveContent
        val capturedLease = tuneLease
        val guarded = request.copy(
            liveContent = live,
            tuneLease = capturedLease,
            startGuard = {
                mpvLoadDoorAllowed(
                    isFinishing = isFinishing,
                    isDestroyed = isDestroyed,
                    isLiveContent = live,
                    tuneLease = capturedLease
                )
            }
        )
        view.load(guarded)
    }

    private fun loadMpvSurface(request: MpvPlayerView.LoadRequest) {
        val view = surface ?: return
        loadMpv(view, request)
    }

    /**
     * True when this session is a TRAILER (2026-12-07), read from the extra the
     * handoff forwards unchanged (see [readIntent]).
     *
     * A trailer plays no subtitles at all: `sid=no` on every file load, no
     * auto-fetch (whose query used to be the literal word "Trailer"), no addon
     * download, no online search or external attach, and no subtitle control in
     * the bar.
     */
    internal var isTrailerSession = false

    /**
     * The profile this playback session belongs to, pinned at launch and
     * carried in the launch intent (see [PlaybackHistoryWriter]). Read from
     * the launch intent rather than the active profile so that switching
     * profiles during playback - PiP makes that routine - cannot make this
     * session file its progress into the other profile's Continue Watching.
     */
    private var sessionProfileId: String? = null
    private var season: Int? = null
    private var episode: Int? = null
    private var episodeStreamId: String? = null
    private var itemName = ""
    private var episodeTitle: String? = null
    private var itemPoster: String? = null
    private var clearLogoUrl: String? = null
    /** See noteLogoLaunchOnce: the `LOGO: start` line is written once per launch. */
    private var logoLaunchTraced = false
    /**
     * See [resolveClearLogoFromTmdb]: one lookup per player session.
     *
     * Never reset: a source switch plays the same title, so the logo resolved
     * for the first source is the logo the next one wants too.
     */
    private var clearLogoLookupStarted = false
    /** Set while a splash pulse is waiting for the image loader to deliver the
     *  logo art, so repeated passes do not stack layout listeners on it. */
    private var splashLogoPulseWaitAttached = false
    private var backdropUrl: String? = null
    private var overview: String? = null
    private var totalEpisodesInSeason: Int? = null

    /*
     * One file is not one TMDB episode (see EpisodeScheme).
     *
     * The main player's field comment carries the long version; what matters
     * here is that this engine WALKS THE SAME MAPPING, because a binge that
     * starts in ExoPlayer and finishes here would otherwise renumber the show
     * halfway through. `season`/`episode` stay TMDB numbering, and the file the
     * viewer is on is the trailing number of [episodeStreamId] (see
     * currentFileEpisode).
     */
    private var bingeScheme: EpisodeScheme = EpisodeScheme.ONE_TO_ONE

    /** The file detection already ran against, so it runs once per file. */
    private var schemeDetectedForFileId: String? = null

    /** The scheme store's key for this show, resolved once per session. */
    private var schemeStoreKey: String? = null

    /** The launch's own TMDB runtime for this episode, in minutes. */
    private var launchRuntimeMinutes: Int? = null

    /** TMDB's runtime for THIS episode, resolved when the launch carried none. */
    private var currentEpisodeRuntimeMinutes: Int? = null
    private var currentEpisodeRuntimePrefetched = false
    private var streamHeaders: Map<String, String> = emptyMap()
    private var historyParentIdOverride: String? = null
    private var startPositionMs = 0L

    /**
     * The launch asked for the beginning (Home's long-press "Play from
     * Beginning"). Kept beside the position it zeroed, because it is the one
     * flag that must also stop the watch-history resume (see PlaybackResume).
     */
    private var startFromBeginning = false

    /**
     * True when the actor page was opened from THIS session and Back is
     * returning to it (spec 2026-11-30, F3).
     *
     * The reopened session must come up PAUSED at the position the cast tap
     * saved, over its controls - never auto-play - exactly as the Exo engine's
     * actor return does (`playWhenReady = !fromActorReturn`). MainActivity
     * already sends `from_actor_return` on every player launch; this engine
     * simply never read it until now.
     */
    private var fromActorReturn = false

    /**
     * True once the actor-return overlay arm has run for this session.
     *
     * One-shot per SESSION, not per file: the arm fires at the first picture and
     * source switches / reconnects are later loads that must never pause.
     */
    private var actorReturnOverlayShown = false
    private var historyId = ""

    /** The speed a handoff launched this session at, or null for a fresh start. */
    private var handoffPlaybackSpeed: Float? = null

    /** True when ExoPlayer handed this session over (see [EXTRA_MPV_FALLBACK]). */
    private var isFallbackSession = false
    private var fallbackReason: String? = null

    /** Random-episode mode, carried from the launch intent into the handoff. */
    private var randomEpisodes = false

    private var canonicalParent: String? = null
    private var resolvedTmdbId: Int? = null

    private val handler = Handler(Looper.getMainLooper())
    private var audioFocusRequest: AudioFocusRequest? = null
    private var scrobbleStarted = false

    /**
     * True while the tracker has been told this session is PAUSED, so a resume
     * re-sends "start" (spec C30). It is the latch the main player's
     * onIsPlayingChanged(true) arm keeps: without it a pause/resume left the
     * tracker's session paused forever, because "pause" was the last event sent.
     */
    private var scrobblePaused = false

    /**
     * True once a COMPLETED row for this session has been written to watch
     * history, and never cleared again for the life of the activity.
     *
     * [endedHandled] says the FILE ended. That is not the same fact as "the
     * completion was filed": the 90% threshold in [saveProgress] completes an
     * episode whose end the file never announced - a source that stops short, a
     * frozen tail, a viewer who crossed the threshold and then left - and the
     * pause/exit saves that followed re-decided the verdict from the playhead
     * alone. A viewer who paused ten minutes from the end, resumed, watched
     * past the threshold and then parked on a rewind filed a RESUME row over
     * the completion: the episode lost its watched marker and Continue Watching
     * offered to resume the ten minutes it had already finished. Once a
     * completion is filed the episode is done for this session, whatever
     * happens to the playhead - so every later save in the session is judged as
     * completed too and can never write a resume row back over it (see
     * [shouldRecordCompletion]'s `completionFiled` arm, which the handoff and
     * exit paths pass), and the threshold check below never re-fires.
     */
    private var completionFiled = false
    private var trackersMarkedWatched = false
    private var endedHandled = false
    private var positionMs = 0L
    private var durationMs = 0L

    /**
     * This session's durable death marker (see [PlaybackDeathMarker]).
     *
     * The backup engine is opened exactly when the box is already struggling
     * (decoder exhaustion, a handoff), which makes it the likeliest of the three
     * to be killed outright - and a kill runs no handler, so the next launch is
     * the only place the death can be reported from.
     */
    private var playbackDeathToken: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // A phone asks for landscape before the window exists - a title plays
        // sideways even though browsing follows the device; on TV this returns
        // without touching the activity (see FormFactor). The request is
        // released in onDestroy, so Home comes back in the viewer's hand.
        com.kennyb1201.kbstream.FormFactor.applyPlaybackOrientation(this)
        super.onCreate(savedInstanceState)
        PlayerEdgeToEdge.apply(this)

        // The window behind and around the picture. The theme's static
        // colorBackground cannot follow the AMOLED toggle, so an AMOLED install
        // showed the ordinary #0A0E14 void wherever the video surface does not
        // reach - the same mismatch MainActivity fixes for its launch window,
        // and a player is the screen where a navy edge is most obvious.
        applyPlayerWindowTone(this)

        // The play-to-player leg (spec 2026-11-15, Play-to-first-frame F1).
        // This engine has no `playback.source_ready` / `playback.first_frame`
        // split - it has no equivalent hooks wired yet - so the report marks the
        // session `engine=mpv` and says the split is Exo-only rather than
        // printing a dash with no explanation. The resolve leg it CAN measure is
        // the same on both engines, and it is the half that was invisible.
        com.kennyb1201.kbstream.data.player.PlaybackSessionTrace.beginSession(
            engine = "mpv",
            kind = launchSourceKind()
        )

        // Kids Mode: a daily limit or bedtime that lands mid-film has to end
        // the playback it is counting. The lock overlay lives in MainActivity,
        // behind this Activity, so without this the film simply ran to the end.
        com.kennyb1201.kbstream.data.sync.KidsTimeGuard.enforceLock(this)

        // Same guide-write gate the ExoPlayer path holds: libmpv decodes in
        // this process, and a 500/1000-row EPG batch landing on the shared
        // SQLite pool mid-film is the stall the gate exists to prevent.
        // Released in onStop - the surface is paused there, so there is no
        // playback left to protect.
        EpgWriteGate.setPlayerActive(true)

        // Same decoder accounting as the ExoPlayer path (see
        // NativePlayerActivity.onCreate): libmpv decodes in this process, and
        // the Home hero's paused trailer player would otherwise still be
        // holding one of the decoders it needs.
        TrailerPlayerPool.releaseForReuse()

        // Playback is the memory peak whichever engine runs it, and this one is
        // opened precisely when the box is already struggling. Release the
        // browsing caches on fullscreen entry for the same headroom as the
        // ExoPlayer path; Home re-warms its art on resume and the guide is
        // re-warmed when this activity is destroyed.
        com.kennyb1201.kbstream.data.memory.releaseImageMemoryCache(this)
        com.kennyb1201.kbstream.data.memory.MemoryPressure.releaseBrowsingCaches(
            com.kennyb1201.kbstream.data.memory.ReleaseTier.LOW_MEMORY
        )

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_mpv_player)

        readIntent(savedInstanceState)
        claimTuneLease(currentUrl)
        bindViews()
        installVisualNightOverlay()
        // MPV cannot read the Media3 download cache. Refuse BEFORE scheme,
        // title prefs, artwork lookup or any player load/network use, and offer
        // the Exo-from-download route instead of replaying the source URL.
        if (downloadId != null) {
            refuseDownloadedSession()
            return
        }
        initBingeScheme()
        // The stream id names the FILE; the scheme maps the file to its TMDB
        // episode(s). When the intent's s/e disagree with that mapping, the file
        // is ground truth - it is what is actually playing. Correct the fields
        // so filing, scrobbling, and next-episode all use the file's episode
        // (see PlaybackHistoryIds.correctedSessionEpisode).
        PlaybackHistoryIds.correctedSessionEpisode(
            season,
            episode,
            episodeStreamId,
            bingeScheme
        )?.let { (correctedSeason, correctedEpisode) ->
            season = correctedSeason
            episode = correctedEpisode
        }
        historyId = PlaybackHistoryIds.historyId(parentId, season, episode, episodeStreamId)
        // Armed once the session is identifiable, and before libmpv is asked to
        // open anything: a death during the open is the one with no trace. See
        // PlaybackDeathMarker.
        playbackDeathToken = PlaybackDeathMarker.arm(
            this,
            PlaybackDeathMarker.ENGINE_MPV,
            itemName,
            season,
            episode,
            currentUrl
        )
        // The same line the main player writes: what this session files itself
        // under, next to what the id it plays says (see PlaybackSessionTrace).
        // The stored scheme goes with it, so the comparison reads the id as the
        // FILE it is instead of against the TMDB episode (see
        // PlaybackHistoryIds.playbackSessionLine).
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            PlaybackHistoryIds.playbackSessionLine(
                season,
                episode,
                episodeStreamId,
                historyId,
                bingeScheme,
                source = sources.firstOrNull { it.url == currentUrl },
                showTitle = itemName.takeIf { it.isNotBlank() }
            )
        )

        // The same per-title memory the main player keeps, under the same key,
        // so a title remembers its languages, A/V offsets and audio track
        // whichever engine played it last.
        val legacyTitleKey = PlayerTitlePrefs.titleKeyFor(parentId, historyId)
        titleKey = PlayerTitlePrefs.titleKeyFor(parentId, historyId, parentType)
        PlayerTitlePrefs.migrateLegacyTitleKey(this, legacyTitleKey, titleKey)
        loadTitlePreferences()

        // Splash art, the same shape as the main player's: backdrop with the
        // clear logo over it, or the name when there is no logo art.
        (backdropUrl ?: itemPoster)?.takeIf { it.isNotBlank() }?.let { art ->
            loadingBackdropArtUrl = art
            runCatching { loadingBackdropView?.load(art) }
        }
        clearLogoUrl?.takeIf { it.isNotBlank() }?.let { logo ->
            runCatching { applyClearLogo(logo) }
        }
        // Nothing arrived with the launch: the launch extras are not the only
        // source of the art. MainActivity forwards a logo only when the payload
        // carries one, and the picker's add-on meta often carries none, so the
        // engine used to fall back to the text title card for nearly every MPV
        // launch - the same title showed its clearlogo under ExoPlayer, whose
        // splash resolves it from TMDB when the extra is blank. Resolve it here
        // too, so the two engines cannot disagree about what the title looks
        // like. The intent-extra path keeps precedence (see the guard inside).
        // The launch line comes first, whether the extra carried a logo or not
        // (spec 2026-11-23).
        noteLogoLaunchOnce()
        resolveClearLogoFromTmdb()

        // The settings panel is built in code from the same helpers the main
        // player's panel section uses.
        settingsContainer = findViewById(R.id.mpv_settings_container)
        PlayerFit.fitPanels(
            infoPanel,
            settingsContainer,
            pickerContainer,
            resources.displayMetrics.widthPixels,
            resources.displayMetrics.density
        )
        settingsSection = settingsContainer?.let { container ->
            MpvSettingsSection(this, container).also { section -> section.attach() }
        }

        // The sleep-timer rows go into the same column, as their own section.
        // This engine has no live-TV path, so its choices are the minute steps
        // and the end of whatever is playing - the row list is still read
        // through the activity, exactly as the main player's is, so the two
        // engines cannot offer different timers.
        settingsContainer?.let { container ->
            sleepTimerSection = SleepTimerSection(
                activity = this,
                optionsProvider = { sleepTimerChoices() },
                onSelect = { option -> chooseSleepTimer(option) }
            ).also { section -> section.attach(container) }
        }
        // The MPV chrome is plain XML with fixed surface fills, so the AMOLED /
        // pure-black toggles never reached it. Run the same re-tint pass the
        // main player runs, now that the settings panel has been built.
        applyPlayerChromeTheme()

        val view = findViewById<MpvPlayerView>(R.id.mpv_surface)
        surface = view
        tuneLease?.let { armTuneLeaseFor(it, view) }
        observeSyncedAudioNightMode()
        observeSyncedAudioNightStrength()
        observeSyncedVisualNight()
        if (!com.kennyb1201.kbstream.FormFactor.isTv) {
            attachPhoneTouchGestures(view)
            view.post { applyPlayerPortraitStage() }
        }
        view.onEngineFailed = { message ->
            Log.e(TAG, "MPV engine unavailable: $message")
            // Batch E4 / default ruling 7: broken libmpv auto-crosses to
            // ExoPlayer once with an honest notice. crossEngineAllowed() + the
            // intent's already-tried marker keep this to one crossing; a
            // surface-attach failure is not a native load failure and keeps the
            // card instead of marking the engine dead.
            if (!com.kennyb1201.kbstream.data.player.MpvAvailability.isAvailable(this) &&
                crossEngineAllowed()
            ) {
                switchToExoPlayer(
                    toastMessage = getString(R.string.player_toast_mpv_unavailable_exo)
                )
            } else {
                showError(
                    if (!com.kennyb1201.kbstream.data.player.MpvAvailability.isAvailable(this)) {
                        getString(R.string.settings_mpv_engine_unavailable)
                    } else {
                        message
                    },
                    getString(R.string.player_external_hint_switch_back)
                )
            }
        }
        view.onFileLoaded = { title ->
            // rememberWorked waits for the audio verdict in applyRememberedTracks:
            // a wrong-language file that opened is not a working source for this title.
            onFileLoaded(title)
        }
        // mpv's track list is not final at file-loaded for every stream: the
        // audio pick is applied from that callback, so a list that arrives after
        // it has to re-run the pass (see onTrackListChanged).
        view.onTrackListChanged = { onTrackListChanged() }
        view.onProgress = { position, duration -> onProgress(position, duration) }
        view.onPausedChanged = { paused -> onPausedChanged(paused) }
        view.onPictureReady = {
            // THE WINDOW OPENS WITH THE PICTURE, NOT THE FILE (spec audit
            // 2026-11-18, Player M1). It used to be armed in onFileLoaded, so a
            // slow open consumed it while buffering: a spurious pause landing 11 s
            // after FILE_LOADED but 2 s after the first frame then parked the
            // session with nothing to resume it - the main player has always
            // armed at its first rendered frame (markFirstFrameRendered).
            if (!spuriousPauseGuardArmedForFile) {
                spuriousPauseGuardArmedForFile = true
                spuriousPauseGuardUntilMs =
                    SystemClock.elapsedRealtime() + SPURIOUS_PAUSE_GUARD_MS
            }
            firstFrameRendered = true
            handler.removeCallbacks(noVideoCheck)
            noVideoSourcesTried = 0
            // Worked-engine memory is for real streamed playback only: live,
            // download and trailer sessions must not teach the host-family
            // routing a verdict about a different kind of session.
            if (!isLiveContent && !isTrailerSession && downloadId == null) {
                com.kennyb1201.kbstream.data.player.HostFailureMemory.noteSuccess(
                    com.kennyb1201.kbstream.data.addon.hostOfUrl(currentUrl),
                    "mpv",
                    android.os.SystemClock.elapsedRealtime()
                )
            }
            applyHdrDim()
            // First checkpoint for the death marker: a picture exists, so a
            // death from here is a running session (see PlaybackDeathMarker).
            playbackDeathToken?.let {
                PlaybackDeathMarker.noteStage(
                    this@MpvPlayerActivity,
                    it,
                    PlaybackDeathMarker.STAGE_PLAYING,
                    positionMs
                )
            }
            armStallWatchdog()
            // The actor page's return comes up paused over its controls (spec
            // 2026-11-30, F3), the same two halves the Exo engine's arm does:
            // the pause was already set for the session's first load (see
            // loadStream), and this raises the chrome so the session looks like
            // one the viewer had just paused. The arm is what guarantees the
            // overlay; the load-time pause is what guarantees the pause itself.
            // One-shot per session: a source switch or reconnect is a later
            // load, and re-arming here would pause it.
            if (fromActorReturn && !actorReturnOverlayShown) {
                actorReturnOverlayShown = true
                surface?.setPaused(true)
                showControls()
            }
            // The splash follows the PICTURE, not the file open (spec C21).
            // "Ready" in the engine's own terms (FILE_LOADED, or even a playing
            // clock) is not "visible pixels": on a slow Dolby Vision open mpv
            // reported the file loaded while the decoder was still
            // configuring, so the splash came down on a black screen - the
            // "ready ≠ visible pixels" lesson the main player already encodes
            // (see NativePlayerActivity.markFirstFrameRendered). The 8 s
            // noVideoCheck grace is unchanged and still the escape hatch.
            runOnUiThread {
                loadingContainer?.visibility = View.GONE
                // The backdrop goes with the splash: the picture owns the screen
                // now, and that bitmap is freed for the demuxer cache that fills
                // behind it (see [loadingBackdropArtUrl]).
                loadingBackdropView?.setImageDrawable(null)
                // The pulse dies with the splash: it must never keep running
                // over the picture (see [startSplashLogoPulse]).
                loadingLogoView?.clearAnimation()
                // FIRST_FRAME, not the default SETUP paint (spec 2026-11-28,
                // F3): this is the moment a silent logo request is allowed to be
                // re-issued, which is what the ExoPlayer session's repaint here
                // already does. A SETUP paint would paint the name and never
                // retry.
                updateNowPlayingText(LogoRepaint.FIRST_FRAME)
                updateControlsInfo()
            }
        }
        view.onBufferingChanged = { buffering ->
            // Posted, not assigned, for the reason the main player's spinner is
            // (see NativePlayerActivity.bufferingSpinnerDelayMs): a sub-second
            // blip - a seek, a track re-selection, one starved frame - would
            // otherwise flash a spinner over a picture that is about to come
            // back (audit U-F8, 2026-10-27). Hiding is immediate and cancels the
            // pending show, so a blip that ends first paints nothing.
            handler.removeCallbacks(showMpvBufferingRunnable)
            if (buffering) {
                handler.postDelayed(showMpvBufferingRunnable, MPV_BUFFERING_SPINNER_DELAY_MS)
            } else {
                bufferingView?.visibility = View.GONE
            }
            onMpvBufferingChanged(buffering)
        }
        view.onEnded = { onPlaybackEnded() }
        view.onStreamDied = { message ->
            // A stream that PLAYED and then died mid-file (see
            // StreamEndRules.Verdict.DIED_MID_STREAM): a segment that started
            // answering 403, a reconnect that ran out of attempts. This used to
            // be nothing at all - keep-open held the last frame and the viewer
            // was left looking at it - so the card and the report line are the
            // whole point.
            //
            // Deliberately NOT the ladder below: nothing here says the source's
            // link is bad, so no add-on is demoted and no source is skipped.
            // The card offers RETRY (this source, from where it stopped) and
            // the same TRY NEXT SOURCE / SWITCH PLAYER the open failure does.
            //
            // One exception, and it is decided before the card: a death in the
            // last 5% is the episode's end, not a source to recover from, and
            // it files the completion instead (see
            // [fileErrorTailCompletion]). This is the only error entry a file
            // that actually PLAYED can arrive through - onPlaybackError is the
            // never-opened path, where the playhead is still zero.
            if (!fileErrorTailCompletion()) {
                showError(
                    message,
                    getString(R.string.player_stream_stopped_body)
                )
            }
        }
        view.onPlaybackError = playbackError@{ message ->
            // A decoder that will not start is this BOX's limit, not the link's
            // problem, and the same list almost always holds a smaller encode
            // that does decode. mpv ends the file with the reason on its log
            // line, so that line is what decides: walk to the next source, on
            // its own bounded budget, before the open-failure ladder spends the
            // dead-link attempts on it (audit S-F13). Checked first because the
            // two failures arrive through the same callback and the decoder is
            // the more specific answer.
            if (PlaybackRecoveryRules.isMpvDecoderFailure(message)) {
                decoderFailureSourcesTried += 1
                val canAdvance = PlaybackRecoveryRules.shouldAdvancePastDecoderFailure(
                    sourcesTried = decoderFailureSourcesTried,
                    hasAnotherSource = nextSourceOrNull(tab = null) != null
                )
                com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
                    com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                        cause = "MPV decoder refused the file",
                        detail = "${message.take(120)} " +
                            "($decoderFailureSourcesTried of " +
                            "${PlaybackRecoveryRules.MAX_MPV_DECODER_FAILURE_SOURCES})" +
                            " advance=$canAdvance"
                    )
                )
                // A7: a decoder refusal is not a dead link. Do not retire the
                // cached link, demote the add-on, or spend open-failure budget;
                // the decoder ladder is its own and ends on the card.
                handler.removeCallbacks(openBudgetCheck)
                if (canAdvance) {
                    Log.w(
                        TAG,
                        "Decoder could not start (${decoderFailureSourcesTried}/" +
                            "${PlaybackRecoveryRules.MAX_MPV_DECODER_FAILURE_SOURCES})" +
                            " \u2014 trying the next source"
                    )
                    showToast(getString(R.string.player_toast_decode_failed_next))
                    tryNextSource(tab = null)
                } else {
                    showError(
                        message,
                        getString(R.string.player_stream_offline_hint)
                    )
                }
                return@playbackError
            }
            // Batch E: TorBox CDN open failure gets ONE probe re-mint of a
            // fresh link before the dead-link ladder spends the row.
            if (this@MpvPlayerActivity.tryTorBoxRemintOnOpenFailure {
                    view.onPlaybackError?.invoke(message)
                }
            ) return@playbackError
            // A cached link that never opened is dead: forget it now, so the
            // next replay resolves fresh instead of looping back into this card.
            invalidateCachedLinkBeforeFirstFrame()
            // This callback fires only when the file never opened, so this
            // addon's link is the thing that failed: remember it against this
            // TITLE, so the next episode's list - and the picker's own order -
            // stop heading with it (see SourceAddonMemory). A decoder or
            // container failure cannot land here, so a good link is never
            // demoted for this box's limits.
            com.kennyb1201.kbstream.data.player.SourceAddonMemory.rememberFailed(
                this@MpvPlayerActivity,
                parentId,
                currentAddonName
            )
            // ...and mark it dead for the REST of this session too, so the
            // advance below lands on the next source from a DIFFERENT addon
            // instead of walking the same addon's remaining links
            // (see SourceAddonSession). The persistent record above and this
            // set are independent: this one dies with the session.
            SourceAddonSession.markDead(sessionDeadAddons, currentAddonName)
            // This callback fires only when the file never opened (see
            // MpvPlayerView's END_FILE handling), which makes the ranked list
            // the first answer rather than the card: a source that will not
            // open is exactly what the main player walks past on its own, and
            // this engine is where a session lands when its FIRST source was
            // already trouble. Bounded, so a title whose whole list is dead
            // still ends on the card (see shouldAdvancePastOpenFailure).
            // 6918 F3: the domain this row came from has now refused once more.
            // Two refusals end it for the rest of the session, so the next walk
            // does not spend an attempt on the same CDN family.
            walkPastOpenFailure(
                failedHost = com.kennyb1201.kbstream.data.addon.hostOfUrl(currentUrl),
                detail = "open failed",
                cardMessage = message
            )
        }
        view.onVideoFrameRateChanged = { fps ->
            // The same setting the main player reads, applied from the rate mpv
            // reports (see FrameRateMatcher). Created through the one factory,
            // which is also where the TV gate and the hold tick live, so this
            // path cannot build a matcher with different rules.
            val matcher = ensureFrameRateMatcher()
            if (FrameRateMatch.normalise(fps) != null) lastContentFps = fps
            matcher?.onContentFrameRate(fps)
            // mpv usually reports its own rate, so this is the backup leg of the
            // retry (the native player's trigger is its arriving video track): it
            // fires only when mpv reported nothing usable at all AND the earlier
            // probe lost to a slow host. One attempt per URL per process -
            // consumeNetworkFailure spends it - and nothing at all when the URL
            // was never probed or its head was readable but empty of a rate.
            if (FrameRateMatch.normalise(fps) == null &&
                lastContentFps == null &&
                FrameRateProbe.consumeNetworkFailure(currentUrl)
            ) {
                Log.i("PLAYER_AFR", "retrying frame-rate probe after network failure")
                // Captured at trigger time, like the first attempt, so a source
                // switch while the retry is in flight cannot redirect it.
                val retryUrl = currentUrl
                val retryHeaders = streamHeaders
                lifecycleScope.launch {
                    FrameRateProbe.probe(retryUrl, retryHeaders, cacheDir, budgetMs = 12_000L)
                        ?.let { retriedFps ->
                            // Remembered as well as offered: this is what a resume
                            // re-arms from (see rearmFrameRateMatch).
                            lastContentFps = retriedFps
                            frameRateMatcher?.onContentFrameRate(
                                retriedFps,
                                FrameRateSource.PROBE_RETRY
                            )
                        }
                }
            }
        }

        setupControls()
        setupMediaSession()
        // IntroDB rows for this session: the skip prompt and the end-of-episode
        // panel's credits marker both come from them.
        setupIntroDb()
        // Addon-published subtitles for this video, fetched in the background:
        // the same offers the main player merges, so the SUBTITLE picker reads
        // the same on both engines (see loadAddonSubtitleOffers).
        loadAddonSubtitleOffers()
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    // BACK closes the panels first, exactly like the main player.
                    // The end-of-episode card is a question, not the session:
                    // Back waves it away and leaves playback alone, where it used
                    // to exit the player instead.
                    when {
                        // The readout is the newest takeover and the one the
                        // viewer is reading: Back drops it before anything else.
                        infoPanelVisible -> hideInfoPanel()
                        nextUpPanel?.visibility == View.VISIBLE -> dismissNextUpPanel()
                        pickerOpen -> dismissPicker()
                        settingsOpen -> hideSettingsPanel()
                        // D2: Back dismisses the prompt before it can exit.
                        activeSkipStamp != null || chrome?.isSkipIntroVisible == true -> {
                            dismissSkipPrompt()
                        }
                        // The controls overlay is the LAST thing Back takes on
                        // its way out, exactly as on the ExoPlayer engine
                        // (NativePlayerActivity's controlsVisible arm): with the
                        // bar up, the press puts it down and playback carries
                        // on. Without this arm the press fell straight to
                        // exitPlayer and ended the session from a screen whose
                        // only other content was the bar itself.
                        controlsVisible -> setControlsVisible(View.GONE)
                        else -> exitPlayer()
                    }
                }
            }
        )

        // Languages for this session: what the title remembers, else the global
        // Settings preference. Set BEFORE initialize(), because `alang`/`slang`
        // are options the demuxer honors at open time - the fast path, with no
        // flicker of the wrong track.
        //
        // The subtitle look is deliberately not set from here: it is a global
        // display preference rather than a per-title one, and MpvPlayerView
        // applies it inside applyOptions() from those same preferences. Setting
        // it here would also be a call against an mpv instance that mpv does not
        // create until initialize().
        view.setLanguagePreferences(
            effectiveAudioLanguage(),
            // No `slang` for a trailer (2026-12-07): the demuxer honors it at
            // open time, before any `sid=no` pass could undo it.
            if (isTrailerSession) "" else effectiveSubtitleLanguage()
        )
        // Off / forced only / on, the global subtitle mode: also an open-time
        // choice, so it is set before initialize() beside the languages above.
        // A trailer is OFF regardless of the preference, so the open-time
        // options carry it too and not only the file-load pass.
        view.setSubtitleMode(
            if (isTrailerSession) {
                SubtitleModeRules.OFF
            } else {
                AppPreferences.getSubtitleMode(this)
            }
        )
        // Batch E5: stored hardware/software decode choice is open-time too, so
        // it is set BEFORE initialize() and applied by applyOptions().
        view.setHardwareDecoding(AppPreferences.getMpvHardwareDecoding(this))
        // Output layout and decode-vs-passthrough: both are open-time options on
        // this engine (mpv fixes its conversion chain and its decoders when the
        // file opens), so like the languages above they are handed over before
        // initialize(). [PlayerAudioTuning.requiresDecode]'s rule - bitstreaming
        // would silently discard a tuning change the viewer asked for - is what
        // "neutral" carries here.
        view.setDownmix(effectiveAudioDownmix())
        view.setAudioOutput(
            outputMode = AppPreferences.getAudioOutput(this),
            tuningNeutral = effectiveAudioDownmix() == PlayerAudioTuning.DOWNMIX_AUTO &&
                effectiveAudioDialogueBoost() == 0 &&
                effectiveAudioVolumeBoost() == 0 &&
                // Night Mode is not neutral either: it cannot ride a bitstream,
                // so Auto must decode while it is on (F4).
                !AppPreferences.getAudioNightMode(this)
        )

        if (!view.initialize()) return

        // These are runtime properties, so they only take effect after
        // initialize(): the A/V offsets this title remembers, the speed and the
        // aspect ratio.
        view.setAudioDelayMs(audioDelayMs)
        view.setSubtitleDelayMs(subtitleOffsetMs)
        view.setSpeed(playbackSpeed.toDouble())
        view.setAspectMode(resizeModeIndex)

        // Audio tuning, resolved the way the main player resolves it: this
        // title's own choice, else the global Settings value. Set here rather
        // than in applyOptions() because these are runtime properties - and the
        // buffer profile, which is not, is read by the view itself.
        view.setBufferMode(AppPreferences.getDefaultBufferMode(this))
        view.setDialogueBoost(effectiveAudioDialogueBoost())
        view.setVolumeBoostDb(effectiveAudioVolumeBoost())
        // Global, not per-title (v1): the pref the Settings row and both panels
        // write. The `af` chain picks it up now, and re-issues on a toggle.
        view.setNightMode(AppPreferences.getAudioNightMode(this))
        view.setNightStrength(
            NightStrength.fromStored(AppPreferences.getAudioNightStrength(this))
        )
        sessionAudioDecodeRequired = MpvAudioChains.requiresDecode(
            AppPreferences.getAudioOutput(this),
            effectiveAudioTuningNeutral(),
            AppPreferences.getAudioNightMode(this)
        )

        fun loadStream() {
            startFrameRateProbe()
            // An actor-return session must OPEN paused at the position the cast
            // tap saved (spec 2026-11-30, F3): mpv auto-plays on `loadfile`, so
            // the pause is set before the file is opened. This is the session's
            // FIRST load only - a source switch or reconnect loads through its
            // own path and plays as it always has.
            if (fromActorReturn) view.setPaused(true)
            // This source's open clock, and the budget that stops a host which
            // never answers from owning the splash (F3a).
            armOpenBudget()
            loadMpv(
                view,
                MpvPlayerView.LoadRequest(
                    url = currentUrl,
                    headers = streamHeaders,
                    audioUrl = currentAudioUrl,
                    startPositionMs = startPositionMs
                )
            )
        }

        showLoading(
            when {
                fallbackReason == FALLBACK_REASON_MANUAL -> "Switching to the MPV engine"
                isFallbackSession ->
                    "ExoPlayer could not play this stream \u2014 continuing in MPV"
                else -> "MPV engine"
            }
        )
        // Nothing in this launch asked to resume, so ask the watch history: a
        // source picked from the picker arrives with no position of its own
        // (see PlaybackResume), and this engine gets one chance at the file -
        // it is opened once, with the position it is handed, and there is no
        // seek to a saved point afterwards. Without this, picking a source for
        // a title Continue Watching has progress on restarted it from the
        // beginning in MPV while the same press resumed in ExoPlayer. The
        // splash is already up, so the read happens behind it and the file is
        // only opened once the position is known - nothing starts at 0 and
        // jumps. A failed or empty read leaves the launch as it was.
        //
        // NOT for an actor return (spec 2026-11-30, F3): that launch carries the
        // position the cast tap saved, and it is authoritative - including when
        // it is 0 (the tap landed in the opening seconds), where the history
        // read would otherwise substitute the last save and return the viewer
        // somewhere they were not.
        if (
            !fromActorReturn &&
            PlaybackResume.mayResumeFromHistory(
                startPositionMs = startPositionMs,
                startFromBeginning = startFromBeginning,
                historyId = historyId
            )
        ) {
            lifecycleScope.launch {
                PlaybackResume.savedPositionMs(
                    context = this@MpvPlayerActivity,
                    historyId = historyId,
                    parentId = parentId,
                    parentType = parentType,
                    season = season,
                    episode = episode,
                    episodeStreamId = episodeStreamId
                )?.let { saved ->
                    startPositionMs = saved
                }
                if (isFinishing || isDestroyed) return@launch
                probeThenLoad { loadStream() }
            }
        } else {
            probeThenLoad { loadStream() }
        }
    }

    /**
     * Starts the panel-matching chain with a probe of the stream's head, once
     * per session, just before the file loads.
     *
     * mpv reports `videoFrameRate` only once it has decoded something, and an
     * addon stream frequently carries no rate at all — so the matcher would
     * never be told and the panel would never switch. The probe reads the
     * declared rate off the file's own header instead, and this creates the
     * matcher up front so its original mode is captured before any switch. The
     * `onVideoFrameRateChanged` handler stays as the confirmation/fallback, and
     * the matcher dedupes repeat rates.
     *
     * Non-blocking on purpose: the file is already loading, and the probe lands
     * either under the loading overlay or mid-opening. A probe that says nothing
     * (or is too slow) leaves every path exactly as it was.
     */
    private fun startFrameRateProbe() {
        val matcher = ensureFrameRateMatcher() ?: return
        if (!FrameRateProbe.isProbeable(currentUrl)) return
        val probeUrl = currentUrl
        val probeHeaders = streamHeaders
        lifecycleScope.launch {
            // Let the first picture win the opening buffer (perf audit,
            // players #3): the probe reads the stream head itself, so running it
            // at the same time made the start gate pay twice. The cap is the
            // no-video fallback so the probe still eventually runs.
            var waitedMs = 0L
            while (!firstFrameRendered && waitedMs < 3_000L && !isFinishing) {
                delay(50L)
                waitedMs += 50L
            }
            // A source switch during the wait owns the session now; probing
            // the old head would label THIS source with the previous one's rate.
            if (isFinishing || currentUrl != probeUrl) return@launch
            FrameRateProbe.probe(probeUrl, probeHeaders, cacheDir)
                ?.let { fps ->
                    // Remembered as well as offered: on this engine the probe's
                    // rate is often the ONLY one there is, and it is what a
                    // resume re-arms from (see rearmFrameRateMatch).
                    lastContentFps = fps
                    matcher.onContentFrameRate(fps, FrameRateSource.PROBE)
                }
        }
    }

    /**
     * The activity's one [FrameRateMatcher], created on first use.
     *
     * One per activity because the mode it restores has to be the one from
     * before any switch, and TV-only (audit AFR S4 / I7) because the toggle is
     * deliberately absent from the mobile Settings screen: a phone panel lists
     * 60/90/120 Hz, so a preference that arrived true by backup restore would
     * otherwise have had the app switching a phone's display for film. The
     * preference itself is left untouched; only the matcher is withheld.
     *
     * The hold tick is started with it: unlike the Media3 player, this engine has
     * no one-second position tick of its own - its clock only runs while the
     * control bar is up - so the panel hold needed a tick of its own (audit AFR
     * C4).
     */
    private fun ensureFrameRateMatcher(): FrameRateMatcher? {
        frameRateMatcher?.let { return it }
        if (!AppPreferences.getMatchFrameRate(this)) return null
        if (!com.kennyb1201.kbstream.FormFactor.isTv) return null
        val matcher = FrameRateMatcher(
            this@MpvPlayerActivity,
            videoSurface = { surface?.holder?.surface },
            isPlaybackActive = { surface?.isPaused() == false },
            // Whether this panel's whole-number rate beats a closer fractional
            // one (audit AFR S1): a device-local answer, read when the matcher is
            // built rather than mid-film. This engine has no live path, so the
            // matched-source restore has no caller here.
            preferWholeRate = AppPreferences.getPreferWholeFrameRate(this)
        )
        frameRateMatcher = matcher
        startFrameRateHold()
        return matcher
    }

    /**
     * The AFR hold's own tick (audit AFR C4).
     *
     * [FrameRateMatcher.verifyEngagedMode] throttles to one panel read per 20 s
     * and repairs once per session, so this only has to be frequent enough for
     * a panel that left the mode to be noticed; it is cheap and does nothing at
     * all while paused or after a release.
     */
    private val afrHoldHandler = Handler(Looper.getMainLooper())
    private val afrHoldRunnable = object : Runnable {
        override fun run() {
            frameRateMatcher?.verifyEngagedMode()
            afrHoldHandler.postDelayed(this, AFR_HOLD_TICK_MS)
        }
    }

    private fun startFrameRateHold() {
        afrHoldHandler.removeCallbacks(afrHoldRunnable)
        afrHoldHandler.postDelayed(afrHoldRunnable, AFR_HOLD_TICK_MS)
    }

    /**
     * Mechanism A on this engine: probe the head of the ranked list before the
     * player's first load, so the session never spends a full open timeout on a
     * link the probe already knows is dead.
     *
     * The pick's add-on is marked dead for the session, which is exactly what
     * the advance after it needs (see [SourceAddonSession]); the chosen source
     * then loads normally through [load]. `load` is passed in because the load
     * path also carries the playhead the launch resolved, and it is a local of
     * [onCreate].
     *
     * On any probe infrastructure failure the top-ranked source loads as today.
     */
    private fun probeThenLoad(load: () -> Unit) {
        // With fewer than two sources there is nothing to choose between, and
        // the probe only ever decides WHICH source to open.
        if (sources.size < 2) {
            load()
            return
        }
        // START ON THE HEAD NOW (perf audit, players #1). The probe used to gate
        // the first load, so every multi-source launch waited out the slowest
        // probe before mpv opened the file. Load the head immediately and let
        // the probe race it; the switch below only runs when the head is proved
        // dead before its first picture. A working head is never interrupted.
        load()
        val probe = SourcePlaybackProbe(sessionDeadAddons, probeHttpClient)
        lifecycleScope.launch {
            val (candidates, addons) = probeOrder()
            // Cancellable: the probe SUSPENDS, and this launch is the
            // activity's own scope. Swallowed, a cancellation arriving
            // mid-probe was read as a probe INFRASTRUCTURE failure - `pick`
            // null - and the launch carried on down the head-source path; the
            // guard below only stands in for that when the activity happens to
            // be finishing. Rethrown, the launch dies with the scope, which is
            // what a canceled session means.
            val pick = runCatchingCancellable {
                probe.pickLiveSource(candidates, addons) { stream -> stream.requestHeaders }
            }.getOrNull()
            if (isFinishing || isDestroyed) return@launch
            // Only a source the probe actually proved live moves the session;
            // a null pick (a probe infrastructure failure) loads the head of
            // the list exactly as before. The chosen initial source is pinned
            // to the head of [probeOrder], so the pick staying on it means the
            // viewer's explicit choice was seen live; the override below now
            // only fires when that pick itself was dead.
            if (pick != null && !pick.url.isNullOrBlank() && pick.url != currentUrl) {
                Log.w(TAG, "probe picked a different head source: ${pick.sourceLabel()}")
                // A live picture beats a probe's opinion; only a head that
                // never produced one is replaced. The old path replaced before
                // loading, so every launch paid for the choice.
                if (firstFrameRendered) {
                    Log.i(TAG, "probe: head already rendered, keeping it")
                } else {
                    // Cancellable and REPORTED, for the same reason as the Exo
                    // engine's identical branch: the rebuild runs on the
                    // launch's own main-thread stack, so a throw here - a
                    // refused surface, an allocator that will not give mpv a
                    // buffer - killed the process mid-load instead of costing
                    // the probe's opinion. The optimistic head plays on and
                    // the throw goes to the diagnostics export.
                    runCatchingCancellable {
                        switchToSource(pick, isAutoRecovery = true)
                    }.onFailure { error ->
                        com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                            error,
                            mapOf("source" to "player.start.probe_switch")
                        )
                    }
                }
            } else if (pick != null && pick.url == currentUrl) {
                Log.i(TAG, "probe: initial source live, keeping: ${pick.sourceLabel()}")
            }
        }
    }

    /**
     * The order this launch's probe tests sources in: the session's initial
     * source first, then the rest in rank order (see [probeCandidates]). A
     * "Play manually" tap or a played-link cache hit hands the player an
     * explicit [currentUrl] plus the full ranked list; without the pin the
     * probe could override the choice with a higher-ranked source.
     */
    private fun probeOrder(): Pair<List<Stream>, List<String?>> =
        probeCandidates(sources, sourceAddons, currentUrl, currentAudioUrl, streamHeaders)

    /**
     * Makes [stream] the source this session is about to open, before any
     * player exists: the same fields [switchToSource] moves across a mid-playback
     * switch, minus everything that belongs to a player being torn down.
     */
    private fun adoptInitialSource(stream: Stream) {
        val url = stream.url ?: return
        currentUrl = url
        claimTuneLease(url)
        currentAudioUrl = stream.audioUrl
        streamHeaders = stream.requestHeaders
        currentSourceLabel = stream.sourceLabel()
        currentBadges = stream.badges
        currentBingeGroup = stream.bingeGroup
        // The adoption before any player exists: the session's first source (or
        // the pinned candidate it opens instead) gets the same catch-up.
        overlayBadges.sourceChanged(stream) { resolved ->
            currentBadges = resolved
            chrome?.refreshBadges()
        }
        resolveAddonIdentity(currentSourceLabel)
    }

    // --- Intent ------------------------------------------------------------

    private fun readIntent(savedInstanceState: Bundle?) {
        val intent = intent ?: return
        currentUrl = intent.getStringExtra(EXTRA_STREAM_URL).orEmpty()
        downloadId = intent.getStringExtra(DownloadsManager.EXTRA_DOWNLOAD_ID)
            ?.takeIf { it.isNotBlank() }
        sourceOrigin = AudioLanguageGuard.originOf(intent.getStringExtra("source_origin"))
        currentAudioUrl = intent.getStringExtra("audio_url")
        parentId = intent.getStringExtra("parent_id").orEmpty()
        parentType = intent.getStringExtra("parent_type").orEmpty()
        catchUpSession = intent.getBooleanExtra(PlaybackContentKind.EXTRA_CATCH_UP, false)
        // A trailer handed over by the engine switch or the Exo fallback carries
        // the same extra the main player reads (2026-12-07). Derived once, from
        // the extra - never from the item's name, which is the trailer's real
        // title now, nor from a blank parent, which a theme video shares.
        isTrailerSession = intent
            .getStringExtra(TrailerPlayerLauncher.EXTRA_TRAILER_VIDEO_ID)
            ?.isNotBlank() == true
        sessionProfileId = PlaybackHistoryWriter.sessionProfileId(this, intent)
        season = intent.getIntExtra("season", -1).takeIf { it >= 0 }
        // A launch carrying 0 as its episode is carrying "no episode": see
        // EpisodeNumbering. Read as one, the up-next line said "Season 2
        // Episode 00".
        episode = namedEpisodeNumber(intent.getIntExtra("episode", -1))
        episodeStreamId = intent.getStringExtra("episode_stream_id")
        itemName = intent.getStringExtra("item_name")
            ?: intent.getStringExtra("display_name").orEmpty()
        episodeTitle = intent.getStringExtra("episode_title")
        itemPoster = intent.getStringExtra("item_poster")
        clearLogoUrl = intent.getStringExtra("clear_logo_url")
        backdropUrl = intent.getStringExtra("backdrop_url")
        overview = intent.getStringExtra("item_overview")
        totalEpisodesInSeason =
            intent.getIntExtra("total_episodes_in_season", -1).takeIf { it > 0 }
        // The launch's TMDB runtime for the episode being played: the scheme
        // detector's reference, so it needs no lookup of its own.
        launchRuntimeMinutes = intent.getIntExtra("runtime_minutes", -1).takeIf { it > 0 }
        historyParentIdOverride = intent.getStringExtra(EXTRA_HISTORY_PARENT_ID)
        isFallbackSession = intent.getBooleanExtra(EXTRA_MPV_FALLBACK, false)
        // The speed ExoPlayer was playing at, when this session is its handoff
        // (see EXTRA_PLAYBACK_SPEED). Null falls back to the profile speed.
        handoffPlaybackSpeed = intent.getFloatExtra(EXTRA_PLAYBACK_SPEED, -1f)
            .takeIf { it > 0f }
        fallbackReason = intent.getStringExtra(EXTRA_MPV_FALLBACK_REASON)
        // Random-episode mode rides the session: the handoff starts a NEW
        // player, which would otherwise read its intent as a normal
        // (arithmetic) chain. The main player carries it the same way.
        randomEpisodes = intent.getBooleanExtra("random_episodes", false)
        streamHeaders = parseHeaders(intent.getStringExtra("stream_headers").orEmpty())

        // The ranked source list the caller shipped, read with the same helper
        // the main player uses, with this session's stream guaranteed to be on
        // it: the SOURCES picker must be able to mark what is playing even when
        // the session was handed over with only a stream_url.
        // Ranked here as well as upstream when Settings -> Stream ranking is on:
        // the payload usually arrives already ordered by the resolver, but a
        // direct launch (Settings -> Player engine = MPV) can carry an unruly
        // list, and both engines must offer the same order. StreamRanker.rank is
        // a stable sort, so re-ranking an already-ranked list changes nothing.
        // The session's own episode goes with it, so the in-player SOURCES
        // picker keeps a file that declares another episode of this season out
        // of its head exactly as the resolver's picker does (see EpisodeMatch).
        val requestedEpisode = season?.let { requestedSeason ->
            episode?.let { requestedEpisode -> requestedSeason to requestedEpisode }
        }
        // Read through playerPayload: an oversized list arrives spooled beside
        // the intent rather than on it (ANDROID-12).
        // A downloaded session has no streaming source list to replay.
        val parsedSources = if (downloadId != null) {
            emptyList()
        } else {
            parseSourcesJson(
                intent.playerPayload(this, "sources_json"),
                intent.playerPayload(this, "source_addons")
            )
        }
        // The picker's tab, when the viewer pressed a row from one: the scope a
        // MANUAL advance stays inside. Absent (All, or a launch with no picker
        // at all) reads as null, which is the merged walk.
        selectedAddon = intent.getStringExtra("selected_addon")?.takeIf { it.isNotBlank() }
        // F1: whether the other engine has already had this link. Nothing on the
        // launch means nothing has, which is every ordinary launch.
        crossEngineTried = PlaybackEngineKind.parse(
            intent.getStringExtra(CrossEngineRetry.EXTRA_ENGINE_ALREADY_TRIED)
        )
        // Whether a Dolby Vision label is worth anything on this box, read the
        // same way the resolver reads it (see StreamsViewModel, Batch D4): the
        // device has to advertise a DV decoder, the display has to report DV
        // support, Strip All must be off, and a learned DV passthrough failure
        // must not still be inside its TTL. Otherwise the ranker must not put a
        // DV copy ahead of its HDR10 fallback over here either, or this
        // re-rank would undo the one the picker was built from.
        val dolbyVisionUseful =
            com.kennyb1201.kbstream.data.player.DolbyVisionCapability.supportsNativeDolbyVision &&
                DolbyVisionCompat.displaySupportsDolbyVision(this) &&
                AppPreferences.getDvCompatMode(this) != AppPreferences.DV_COMPAT_ALL &&
                !dvPassthroughSuppressed(
                    failedAtMillis = AppPreferences.getDvPassthroughFailedAt(this),
                    nowMillis = System.currentTimeMillis()
                )
        // Which add-on each parsed row came from, by the same identity the
        // parallel array is resolved with below (addonsFor). The ranker's
        // debrid-backed tier and the add-on memory reorder both read it.
        val parsedAddonOf = addonLookup(parsedSources)
        val orderedSources = if (AppPreferences.getUseStreamRanker(this)) {
            val ranked = StreamRanker.rank(
                parsedSources,
                requestedEpisode,
                dolbyVisionUseful = dolbyVisionUseful,
                // The same facts the resolver ranked with (see
                // StreamsViewModel.fetch): the title's runtime, the add-on
                // behind each row, and whether this install holds the debrid
                // account those add-ons resolve through. Without them this
                // re-rank built a second, different order - no debrid tier,
                // size scored as raw bulk instead of density, and no memory
                // reorder at all.
                runtimeMinutes = launchRuntimeMinutes,
                addonOf = parsedAddonOf,
                // Spec 2026-12-11, F2/F4: the same two facts the resolver now
                // ranks with. The family set no longer waits for THIS profile's
                // TorBox key (an account inside AIOStreams is invisible here),
                // and a hash the memo proves cached ranks beside a debrid link
                // instead of under every hoster row - so the in-player SOURCES
                // list cannot disagree with the picker's order.
                debridAddons = DebridAddons.forDevice(this),
                cachedHashes = com.kennyb1201.kbstream.data.debrid.TorBoxClient
                    .knownCached(parsedSources.map { it.infoHash }),
                preferredLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage
                    .preferredContentLanguage(this)
            )
            // What this title's add-ons last did, in the tier order the picker
            // applied (see SourceAddonPreference): an add-on that opened a file
            // here leads, a stalling or dead one is demoted, and a copy the
            // ranker sank is never promoted by the memory. Recorded under
            // parentId here and under the stream id by the resolver; both
            // resolve to one show key.
            val reordered = SourceAddonPreference.ordered(
                streams = ranked,
                addonOf = parsedAddonOf,
                outcomes = com.kennyb1201.kbstream.data.player.SourceAddonMemory
                    .outcomes(this, parentId),
                preferredLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage
                    .preferredContentLanguage(this)
            )
            // The same fence the resolver applies (spec F5): the memory may
            // reorder inside a class, never lift an HTTP row over a debrid one.
            SourceAddonPreference.fenceByDebridClass(
                streams = reordered,
                addonOf = parsedAddonOf,
                debridAddons = DebridAddons.forDevice(this),
                cachedHashes = com.kennyb1201.kbstream.data.debrid.TorBoxClient
                    .knownCached(reordered.map { it.infoHash }),
                preferredLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage
                    .preferredContentLanguage(this)
            )
        } else {
            parsedSources
        }
        sources = orderedSources.withCurrentSource(currentSourceStream(currentUrl, currentAudioUrl))
        currentSourceIndex = restoredSourceIndex(
            sources = sources,
            restoredIndex = intent.getIntExtra("current_source_index", -1),
            currentUrl = currentUrl,
            currentAudioUrl = currentAudioUrl
        )
        streamBitrate = intent.getIntExtra("stream_bitrate", 0).coerceAtLeast(0)
        sourcesWindowed = intent.getBooleanExtra("sources_windowed", false)
        // Resolved by stream identity, so the re-rank above and a prepended
        // current source both keep every name with its own row.
        sourceAddons = addonsFor(sources)
        val playingSource = sources.firstOrNull { it.url == currentUrl }
        currentSourceLabel = playingSource?.sourceLabel()
        currentBadges = playingSource?.badges.orEmpty()
        currentBingeGroup = playingSource?.bingeGroup
        // The launch's own row: an autoplay pick can arrive with only Cached,
        // so the overlay catches up after the source is on screen (spec
        // 2026-12-11, overlay badges, F2). The chrome may not be inflated yet;
        // [PlayerChrome.refreshBadges] is null-safe and its setup paint binds
        // the row again either way.
        playingSource?.let { source ->
            overlayBadges.sourceChanged(source) { resolved ->
                currentBadges = resolved
                chrome?.refreshBadges()
            }
        }
        resolveAddonIdentity(currentSourceLabel)

        // The cast band's members, the same payload the main player renders.
        castMembers = parseCastJson(intent.playerPayload(this, "cast_json"))
        panelData = PlayerPanelData.parse(intent.playerPayload(this, "panel_json")) ?: PlayerPanelData()

        // A title started "from the beginning" must not become a resume.
        startFromBeginning = intent.getBooleanExtra("from_beginning", false)
        startPositionMs = if (startFromBeginning) {
            0L
        } else {
            intent.getLongExtra("start_position_ms", 0L)
        }
        // The actor page's Back relaunches this session paused (spec 2026-11-30,
        // F3). The same extra the Exo engine reads, sent by MainActivity on
        // every launch.
        fromActorReturn = intent.getBooleanExtra("from_actor_return", false)
        if (fromActorReturn) {
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "actor return: engine=mpv sources=${sources.size} " +
                    "windowed=$sourcesWindowed index=$currentSourceIndex " +
                    "lanes=n/a bitrate=$streamBitrate " +
                    "uhd=${sources.getOrNull(currentSourceIndex)?.let {
                        com.kennyb1201.kbstream.domain.streamengine.StreamRanker
                            .resolutionRank(it) >= 5
                    } == true}"
            )
        }
        val restored = savedInstanceState?.getLong(STATE_POSITION_MS, 0L) ?: 0L
        if (restored > startPositionMs) startPositionMs = restored
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // The launch intent only says where playback STARTED; after a system
        // recreate this is what keeps the title from restarting.
        val position = surface?.positionMs()?.coerceAtLeast(0L) ?: startPositionMs
        if (position > 0L) outState.putLong(STATE_POSITION_MS, position)
    }

    private fun bindViews() {
        loadingContainer = findViewById(R.id.mpv_loading)
        loadingTitle = findViewById(R.id.mpv_loading_title)
        loadingSubtitle = findViewById(R.id.mpv_loading_subtitle)
        errorContainer = findViewById(R.id.mpv_error)
        errorText = findViewById(R.id.mpv_error_text)
        errorHint = findViewById(R.id.mpv_error_hint)
        // The failure card's own SWITCH PLAYER: the press the control bar's
        // SWITCH makes (see switchToExoPlayer), on the one surface where the bar
        // is behind the card. Wired here because it belongs to that card alone.
        errorSwitchButton = findViewById(R.id.mpv_error_switch)
        errorSwitchButton?.setOnClickListener { switchToExoPlayerFromButton() }
        // The card's one-tap retry on a DIFFERENT source (see tryNextSource):
        // the same switch the SOURCES picker makes, without the dig.
        errorNextSourceButton = findViewById(R.id.mpv_error_next)
        errorNextSourceButton?.setOnClickListener { tryNextSource(tab = selectedAddon) }
        // ...and its retry on the SAME source, which needs no ranked-list
        // check to be offered (see retryCurrentSource).
        errorRetryButton = findViewById(R.id.mpv_error_retry)
        errorRetryButton?.setOnClickListener { retryCurrentSource() }
        errorRetryButton?.let { ensurePhoneTouchTarget(it) }
        errorSwitchButton?.let { ensurePhoneTouchTarget(it) }
        errorNextSourceButton?.let { ensurePhoneTouchTarget(it) }
        bufferingView = findViewById(R.id.mpv_buffering)
        loadingBackdropView = findViewById(R.id.mpv_loading_backdrop)
        loadingLogoView = findViewById(R.id.mpv_loading_logo)
        // Engine-only views inflated into the shared chrome's slots, so they keep
        // the exact place they had in this layout before it was unified. The
        // chapter strip is shared now (spec 2026-11-29): the Exo activity
        // inflates the same row into the same slot, so a viewer sees one strip
        // whichever engine plays the file.
        val chapterSlot = findViewById<LinearLayout>(R.id.chrome_extra_seek)
        val chapterStrip = layoutInflater.inflate(
            R.layout.player_chapter_row,
            chapterSlot,
            false
        )
        chapterSlot.addView(chapterStrip)
        chapterSlot.visibility = View.VISIBLE
        chapterRow = chapterStrip
        chapterNow = chapterStrip.findViewById(R.id.chapter_now)
        wireChapterButtons()
        // The one shared overlay, driven by this engine through PlayerChromeHost.
        // The auto-hide timeout is [PlayerChrome.AUTO_HIDE_MS]'s own default:
        // this engine used to pass eight seconds where the main player used six,
        // which left the bar up over the picture for two seconds longer on one
        // engine than the other for no reason a viewer could see.
        chrome = PlayerChrome(
            findViewById(R.id.chrome_layer),
            this
        )
        // Episodes is a series-only entry (spec: in-player season + episode
        // picker): a movie has no seasons and a channel has no episodes, so
        // neither shows a button that could only open an empty panel. Safe here
        // because [readIntent] runs before bindViews - this engine's type is
        // known by the time its chrome is built.
        chrome?.setEpisodesAvailable(
            !isLiveContent && parentType.equals("series", ignoreCase = true)
        )
        // A trailer has no subtitles to pick, so the control leaves the bar with
        // them (2026-12-07) - the same availability fact the Exo engine uses.
        if (isTrailerSession) chrome?.setSubtitlesAvailable(false)
        // The shared bar, kept only for this engine's own key handling.
        seekBar = findViewById(R.id.chrome_seekbar)
        playPauseButton = findViewById(R.id.chrome_btn_play_pause)
        playerSwitchButton = findViewById(R.id.chrome_btn_player_switch)
        // MPV is always a valid handoff partner (ExoPlayer is always there), so
        // its SWITCH is never hidden - the shared layout defaults it gone for the
        // engine that does hide it.
        playerSwitchButton?.visibility = View.VISIBLE
        externalButton = findViewById(R.id.chrome_btn_player_external)
        speedButton = findViewById(R.id.chrome_btn_speed)
        aspectButton = findViewById(R.id.chrome_btn_aspect)
        pickerContainer = findViewById(R.id.mpv_picker_container)
        scrim = findViewById(R.id.mpv_scrim)
        scrim?.setOnClickListener { dismissAllPanels() }
        pickerTitle = findViewById(R.id.mpv_picker_title)
        pickerList = findViewById(R.id.mpv_picker_list)
        pickerSeasons = findViewById(R.id.mpv_picker_seasons)
        pickerSeasonPoster = findViewById(R.id.mpv_picker_season_poster)
        // The INFO panel: the same views the main player's panel has, plus its
        // own SUBTITLE row (see the layout). Its background is the shared
        // infoPanelDrawable - the XML fill is only the pre-theme fallback, and
        // this is the one surface that is meant to be READ, so it has to be
        // opaque and follow the AMOLED toggles exactly as the main player's
        // does.
        infoPanel = findViewById(R.id.info_panel)
        infoAddonIcon = findViewById(R.id.info_addon_icon)
        infoSource = findViewById(R.id.info_source)
        infoEngine = findViewById(R.id.info_engine)
        infoFile = findViewById(R.id.info_file)
        infoChapter = findViewById(R.id.info_chapter)
        infoVideo = findViewById(R.id.info_video)
        infoPlayback = findViewById(R.id.info_playback)
        infoAudio = findViewById(R.id.info_audio)
        infoSubtitle = findViewById(R.id.info_subtitle)
        infoPanel?.background = infoPanelDrawable(this)
        // OK closes the panel from the activity's own key path (see the
        // infoPanelVisible gate in dispatchKeyEvent), and Back through the
        // registered Back callback (the first arm of the chain below).
        // Deliberately NOT an OnKeyListener on the panel: it would have to name
        // KEYCODE_BACK to let Back through - swallowing it in a view is what
        // android's GestureBackNavigation check flags - and a listener that
        // swallows the D-pad would swallow Back with it, leaving the press with
        // nothing but this activity's callback to reach anyway.
        // A RecyclerView lays out NOTHING without a layout manager, and this
        // layout declares none - the main player's picker sets one in code for
        // exactly that reason (see NativePlayerActivity). Without this the
        // SOURCES / AUDIO / SUBTITLES panels opened with their title and an
        // empty box under it, which is what "the lists are empty on the MPV
        // player" was: the rows were handed to the adapter and never placed.
        pickerList?.layoutManager = LinearLayoutManager(this)
        // The season strip above the episode list (spec 2026-11-12): one chip per
        // season, LEFT/RIGHT across them, DOWN into the list. A RecyclerView
        // again, and horizontal - the chips are built by the same shared
        // builder the rows are, so this engine and the main player's strip
        // cannot drift.
        pickerSeasons?.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        pickerSeasons?.isFocusable = true
        pickerSeasons?.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        pickerSeasons?.nextFocusDownId = R.id.mpv_picker_list
        // A chip holds the D-pad, never the strip's RecyclerView (spec
        // 2026-11-14, F1(a)): a press that lands on the strip itself - UP out of
        // the first row is the common one - draws no ring where it lands, so it
        // is forwarded to the loaded season's chip at once.
        //
        // UNCONDITIONALLY, like the main player (spec audit 2026-11-18, Player
        // M2): the touch-mode guard here was the surviving gate of the shape the
        // chip style no longer has, so a strip focus in touch mode drew nothing
        // and never forwarded to the selected chip.
        pickerSeasons?.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus && view is RecyclerView) {
                seasonStripAdapter?.focusSelected(view)
            }
        }
        // The mirror of it: DOWN out of the strip lands on the list's holder,
        // which highlights nothing, so the first row takes the focus instead -
        // on the same unconditional rule.
        pickerList?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) pickerList?.post { parkPickerFocus() }
        }
        pickerSeasons?.addOnChildAttachStateChangeListener(
            object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) {
                    if (chromeThemeMoved(this@MpvPlayerActivity)) {
                        refillPlayerChrome(view)
                    }
                }

                override fun onChildViewDetachedFromWindow(view: View) = Unit
            }
        )
        // Picker rows are inflated on demand, long after the chrome above was
        // themed, so each one is retinted as it attaches (a recycled row keeps
        // whatever background it was themed with).
        pickerList?.addOnChildAttachStateChangeListener(
            object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) {
                    if (chromeThemeMoved(this@MpvPlayerActivity)) {
                        refillPlayerChrome(view)
                    }
                }

                override fun onChildViewDetachedFromWindow(view: View) = Unit
            }
        )
        // The picker owns the remote while it is up (see showPicker), so a focus
        // that leaves it - the framework's own hand-off when a row is recycled,
        // or a press whose focus search walked out of the panel onto the bar
        // still drawn behind it - is put back on the row the viewer was on. The
        // same guard the main player's settings panel has always had, and the
        // one the picker there carries too (see NativePlayerActivity).
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            if (!pickerOpen || newFocus == null) return@addOnGlobalFocusChangeListener
            val container = pickerContainer ?: return@addOnGlobalFocusChangeListener
            // The episode menu outranks the picker while it is up: it owns the
            // D-pad, so a hand-off that would put control back on the list
            // underneath is refused, and a press that escapes the menu goes to
            // its first row instead.
            val menu = pickerEpisodeMenu
            if (menu?.isShowing == true) {
                if (!menu.contains(newFocus)) menu.focusFirst()
                return@addOnGlobalFocusChangeListener
            }
            val strip = pickerSeasons
            if (isDescendantOf(newFocus, container)) {
                // THE MARKS FOLLOW THE REAL FOCUS OWNER (spec 2026-11-30,
                // F1.3). This listener already runs on every focus change inside
                // the panel, so it is the second writer of the strip's focus
                // state - the one that still fires when focus lands on the
                // strip's own RecyclerView or on a chip's root, where the chip's
                // listener never hears anything and all four marks went missing
                // at once. Null everywhere else inside the container, so a focus
                // that leaves the strip takes the marks with it.
                if (strip != null) {
                    seasonStripAdapter?.setFocusedPosition(
                        seasonStripFocusPosition(strip, newFocus)
                    )
                }
                // The row only: the list, the container and the strip are not
                // rows, and remembering any of them would send the D-pad back
                // to a holder with nothing highlighted in it. The strip is the
                // newest of the three (spec 2026-11-30, F2.2): it is focusable
                // and draws no ring, so remembering it parked the ring on
                // nothing.
                if (
                    newFocus !== container &&
                    newFocus !== pickerList &&
                    newFocus !== strip
                ) {
                    pickerLastFocus = newFocus
                }
            } else {
                reassertPickerFocus()
            }
        }
        nextUpPanel = findViewById(R.id.mpv_next_up_panel)
        nextUpThumb = findViewById(R.id.mpv_next_up_thumb)
        nextUpShowTitle = findViewById(R.id.mpv_next_up_show_title)
        nextUpEpisodeLabel = findViewById(R.id.mpv_next_up_episode_label)
        nextUpEpisodeTitle = findViewById(R.id.mpv_next_up_episode_title)
        nextUpCountdown = findViewById(R.id.mpv_next_up_countdown)
        nextUpCountdownBar = findViewById(R.id.mpv_next_up_countdown_bar)
        btnNextPlay = findViewById(R.id.mpv_next_play)
        btnNextDismiss = findViewById(R.id.mpv_next_dismiss)

        // Same pill treatment the main player's card buttons get: PLAY NEXT is
        // the accent-filled one, EXIT the neutral one.
        btnNextPlay?.let { pillBackground(it, selected = true) }
        btnNextDismiss?.let { pillBackground(it, selected = false) }
        btnNextPlay?.let { ensurePhoneTouchTarget(it) }
        btnNextDismiss?.let { ensurePhoneTouchTarget(it) }

        becauseYouWatchedPanel = findViewById(R.id.mpv_byw_panel)
        bywTitle = findViewById(R.id.mpv_byw_title)
        bywRow = findViewById(R.id.mpv_byw_row)
        setupBecauseYouWatched()

    }

    /** Same focus / selection look the main player's pills use. */
    private fun pillBackground(view: TextView, selected: Boolean) {
        applyPillBackground(view, selected, view.isFocused)
    }

    /**
     * The same pill treatment with focus passed in explicitly: the shared
     * end-credits row re-tints its pills from its own focus listeners, so it
     * cannot wait for the view's own flag to be current.
     */
    private fun applyPillBackground(view: TextView, selected: Boolean, focused: Boolean) {
        // Built from the current theme, not the fixed XML pill drawables: those
        // hard-code @color/kb_accent, and their focused variants are
        // layer-lists the accent re-tint walk cannot rebuild, so a selected or
        // focused pill (the Up Next card focuses PLAY NEXT) stayed the default
        // brass on a chosen accent. The neutral fill stays the theme's own
        // surface, so a pure-black theme cannot repaint #141A24 over a pill a
        // selection moves off. See [applyPillLook].
        applyPillLook(this, view, selected, focused)
    }

    /**
     * The MPV chrome is plain XML with fixed @color/kb_surface /
     * @color/kb_surface_raised fills and @color/kb_accent strokes, so the AMOLED
     * / pure-black toggles and the global accent never reached it: a pure-black
     * theme still painted #141A24 buttons and #1D2530 panels, and a chosen
     * accent still ringed the focused button in brass. The main player
     * re-resolves the same fills at runtime through the shared walk
     * ([retintPlayerChrome]); this is that pass, so all three engines' chrome -
     * buttons, panels and their focus rings included - follows the theme
     * together.
     */
    private fun applyPlayerChromeTheme() {
        // The XML chrome is already right only while NEITHER the surface toggles
        // nor the global accent have moved: AMOLED repaints the surface fills
        // and popups, a non-default accent repaints the accent fills, text and
        // tints.
        if (!chromeThemeMoved(this)) return
        val amoled = AppPreferences.getAmoledBlack(this)
        if (amoled) {
            // The end-of-episode popups carry their own fills on top of the
            // chrome walk below.
            applyPlayerPanelTheme()
        }
        // The fatal-error card's @color/kb_void fill is a plain ColorDrawable,
        // which the walk reaches like any other chrome tone - so it no longer
        // needs its own setBackgroundColor(hard-coded black) call here.
        refillPlayerChrome(findViewById(android.R.id.content))
    }

    /**
     * The end-of-episode popups - the Up Next card and the credits
     * recommendations - carry their own fills on top of the chrome walk. This
     * is the MPV engine's copy of the main player's pass of the same name, so
     * both engines' popups follow the AMOLED / pure-black toggles together, and
     * it re-runs when a popup is about to be shown (the theme can move between
     * the session's start and its credits).
     */
    private fun applyPlayerPanelTheme() {
        val raised = playerPanelRaisedColor(this)
        val surface = playerPanelSurfaceColor(this)
        listOf(becauseYouWatchedPanel, nextUpPanel).forEach { panel ->
            panel?.background = roundedPanelDrawable(this, raised, 24f)
        }
        // The next episode's still sits in its own frame, left alone it keeps
        // the XML's fixed @color/kb_surface.
        nextUpThumb?.setBackgroundColor(surface)
        btnNextDismiss?.let { pillBackground(it, selected = false) }
        // The credits panel re-tints its own artwork and pills through the
        // shared panel UI.
        bywUi?.applyTheme()
    }

    /**
     * [applyPlayerChromeTheme]'s walk. Also called for picker rows as they
     * attach: those are inflated on demand, long after the activity's own view
     * tree was themed. The walk itself is shared with the other two engines -
     * see [retintPlayerChrome] - because it is the same chrome and it had
     * already drifted twice as a private copy.
     */
    private fun refillPlayerChrome(root: View) = retintPlayerChrome(root, this)

    /**
     * The main player's control bar, driven by mpv instead: play / pause with
     * the same two icons, next episode when this session knows its episode, then
     * audio / subtitles / speed / aspect / info / settings on the right. LEFT and
     * RIGHT reach the same places they do there, and the overlay hides itself
     * after the same six seconds without input.
     */
    /**
     * Raises the system's now-playing session for this title.
     *
     * Everything the session publishes is read here, on demand, so there is one
     * source of truth for both engines: mpv's own playhead and the same title
     * facts this activity already holds. The transport rules are the main
     * player's, so a handoff does not change what PREVIOUS means - NEXT is the
     * next episode, and PREVIOUS rewinds to the start of this one unless the
     * playhead is already near it, in which case it is the previous episode.
     */
    private fun setupMediaSession() {
        val playHandler = {
            // A finished session stays finished: an external transport play
            // (Bluetooth remote, headset, assistant, remote app) must not
            // unpause a file mpv has already run to its end, which replays
            // it from the top behind the end panel. Replay is an explicit
            // seek or a fresh session, not a toggle.
            if (!endedHandled) {
                pausedByFocusLoss = false
                surface?.setPaused(false)
                keepControlsVisible()
            }
        }
        val pauseHandler = {
            // Same guard as the KEYCODE_MEDIA_PAUSE arm above: an external
            // transport pause landing before the first frame must not park the
            // session on frame 1. F1: and the same ten-second window after load.
            if (sessionHasPlayed() && !spuriousPauseGuardActive()) {
                pausedByFocusLoss = false
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "pause landed: session"
                )
                surface?.setPaused(true)
                keepControlsVisible()
            } else {
                noteSpuriousPauseSwallowed("session")
            }
        }
        val seekHandler: (Long) -> Unit = { position -> seekTo(position) }
        val stopHandler = {
            pausedByFocusLoss = false
            surface?.setPaused(true)
            keepControlsVisible()
        }
        PlaybackEngineBridge.attachMpv(
            title = episodeTitle.orEmpty(),
            subtitle = itemName,
            playing = surface?.isPaused() == false,
            positionMs = positionMs,
            onPlay = playHandler,
            onPause = pauseHandler,
            onSeek = seekHandler,
            onStop = stopHandler
        )
        mediaSession = MpvMediaSession(
            context = this,
            owner = this,
            now = {
                val playing = surface?.isPaused() == false
                PlaybackEngineBridge.updateMpv(
                    episodeTitle.orEmpty(),
                    itemName,
                    playing,
                    positionMs
                )
                MpvMediaSession.Now(
                    title = episodeTitle.orEmpty(),
                    showName = itemName,
                    // The same call Exo's MediaSession title makes (audit
                    // 2026-11-30, P2): a lock-screen label cannot change with
                    // the engine underneath it.
                    episodeLabel = season?.let { s ->
                        episode?.let { e -> PlayerEpisodePicker.episodeLabel(s, e) }
                    },
                    posterUrl = itemPoster,
                    durationMs = durationMs,
                    positionMs = positionMs,
                    buffering = bufferingView?.visibility == View.VISIBLE,
                    playing = playing,
                    speed = playbackSpeed
                )
            },
            pendingIntent = { pendingIntentForSession() },
            onPlay = { PlaybackEngineBridge.play() },
            onPause = { PlaybackEngineBridge.pause() },
            onSkipNext = { skipToNextEpisode() },
            onSkipPrevious = {
                if (positionMs > 5_000L) seekTo(0L) else skipToNextEpisode(-1)
            },
            onSeek = { position -> PlaybackEngineBridge.seekTo(position) }
        ).also { it.start() }
    }

    /** The same episode step the control bar's NEXT button takes, either way. */
    private fun skipToNextEpisode(offset: Int = 1) {
        val showSeason = season ?: return
        val showEpisode = episode ?: return
        val target = showEpisode + offset
        if (target < 1) return
        // A negative offset is the PREVIOUS control asking for the episode
        // before this one on purpose. It travels the same result extras the
        // forward step does, which is also how the main player's restartEpisode
        // steps back a title.
        val overview = if (offset > 0 && nextEpisodeTarget() == (showSeason to target)) {
            pendingNextEpisodeOverview
        } else {
            null
        }
        launchNextEpisode(showSeason, target, episodeOverview = overview)
    }

    /** Opens this player when a remote app taps the now-playing card. */
    private fun pendingIntentForSession(): android.app.PendingIntent {
        val intent = Intent(this, MpvPlayerActivity::class.java).apply {
            putExtras(this@MpvPlayerActivity.intent)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = android.app.PendingIntent.FLAG_IMMUTABLE or
            android.app.PendingIntent.FLAG_UPDATE_CURRENT
        // A fixed request code: this is the one pending intent for this
        // activity, and re-issuing it updates the existing one.
        return android.app.PendingIntent.getActivity(this, mediaSessionRequestCode, intent, flags)
    }

    /**
     * The on-screen play/pause: the button and the seek bar's OK.
     *
     * A finished session stays finished here too. mpv's toggle is `cycle pause`,
     * so at the end of the file it replays from the top behind the end card -
     * exactly what the media-key guard in dispatchKeyEvent and the MediaSession's
     * play override already refuse. These are the same press by other names, and
     * OK is the most common one on a TV remote, so they refuse it the same way.
     * Replay stays an explicit seek. Returns true when swallowed.
     *
     * OK with the controls DOWN is deliberately not one of these (spec: mpv
     * center button, 2026-11-21). That press only raises the chrome, exactly as
     * the native player's does; the toggle is the press after it, which lands on
     * the seek bar. Toggling here is what made the first press pause.
     */
    private fun togglePlayPauseFromControls(): Boolean {
        if (endedHandled) return true
        // The viewer's own press outranks a pending focus resume: whatever the
        // toggle does, the session is theirs again from here.
        pausedByFocusLoss = false
        surface?.togglePause()
        chrome?.refreshPanelContext()
        return false
    }

    private fun setupControls() {
        updateNowPlayingText()
        updateControlsInfo()

        // The shared buttons (play/pause, next, source, audio, subtitles,
        // speed, aspect, switch, external, info, settings) are wired once by
        // PlayerChrome and reach this engine through the PlayerChromeHost
        // methods below. Only what is this engine's own is bound here.
        // Play in another app: offered only where this box has an app to hand
        // the stream to, so the press never dead-ends on a box without one.
        externalButton?.visibility =
            if (PlayerEngine.externalAvailable(this)) View.VISIBLE else View.GONE

        // The end-of-episode card's own buttons, guarded exactly like the main
        // player's: PLAY NEXT restarts the binge watchdog (a manual press means
        // a human is there), EXIT leaves the player.
        btnNextPlay?.setOnClickListener {
            AppPreferences.resetConsecutiveAutoplays(this)
            advanceToPendingNext()
        }
        btnNextDismiss?.setOnClickListener { exitPlayer() }
        listOf(btnNextPlay to true, btnNextDismiss to false).forEach { (button, selected) ->
            button?.setOnFocusChangeListener { view, _ ->
                pillBackground(view as TextView, selected)
            }
        }

        // Focus-hold and the bar's scrub listener are the shared chrome's now;
        // what stays here is this engine's own key handling on the bar.

        // The bar's keys are its own, and they have to be: a bare SeekBar answers
        // LEFT/RIGHT by moving its own thumb, which on this engine slid the bar -
        // and asked for preview frames - without ever asking mpv to seek, so the
        // picture carried on playing under a bar that said otherwise. Walking the
        // bar seeks the video, and OK plays and pauses, because the bar is where
        // the controls land when they come up (see focusControls) - so those are
        // the two presses a viewer makes with the overlay open.
        seekBar?.setOnKeyListener { _, keyCode, event ->
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    // Repeats seek again, which is this engine's hold-to-scrub:
                    // mpv seeks by keyframe, so a long press walks in steps.
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        // A new press climbs the ladder; a repeat is a hold on
                        // the bar, which stays the fixed step the ramp was
                        // built around - climbing there would turn one held key
                        // into a ten-minute jump within a few repeats.
                        val step = if (event.repeatCount == 0) {
                            nextMpvSeekStepMs()
                        } else {
                            SEEK_STEP_MS
                        }
                        seekStepBy(if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -step else step)
                        keepControlsVisible()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    // One press, one toggle: a held OK would otherwise walk the
                    // pause state back and forth. Swallowed at the end of
                    // playback (see togglePlayPauseFromControls).
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        togglePlayPauseFromControls()
                    }
                    true
                }
                else -> false
            }
        }
    }

    // --- Scrub previews -------------------------------------------------------

    /**
     * The distance the quick-seek press being handled should move.
     *
     * Read at the press, not at each call site, so the bar's keys and the
     * surface's share one burst (see [mpvSeekLadder]). The monotonic clock, so
     * a wall-clock change cannot read as a burst hours long.
     */
    private fun nextMpvSeekStepMs(): Long {
        val state = SeekStepLadder.next(mpvSeekLadder, SystemClock.elapsedRealtime())
        mpvSeekLadder = state
        return SeekStepLadder.stepMs(state)
    }

    /** One seek press - from the D-pad with the overlay down, or the seek bar with it up. */
    private fun seekStepBy(deltaMs: Long) {
        surface?.seekBy(deltaMs)
    }

    /**
     * The press half of the overlay-less hold-to-scrub: one ten-second step
     * now, and the accelerated ramp if the press is still down after
     * [ScrubAcceleration.HOLD_START_MS].
     *
     * A stream with no duration to scrub against (a live channel, or a file
     * that has not reported one yet) keeps the old behavior instead: mpv is
     * asked for one step and the overlay comes up, which is the only feedback
     * such a stream can give.
     */
    private fun beginMpvHoldScrub(direction: Int) {
        // The step this press lands, before anything is moved: a burst's later
        // press is a longer jump, and the owned target below has to be advanced
        // by the same distance the seek was given.
        val stepMs = nextMpvSeekStepMs()
        val view = surface
        val duration = view?.durationMs()?.takeIf { it > 0 }
        if (view == null || duration == null) {
            seekStepBy(if (direction > 0) stepMs else -stepMs)
            showControls()
            return
        }
        mpvScrubDirection = direction
        mpvScrubTargetMs = view.positionMs().coerceIn(0L, duration)
        mpvScrubHeldMs = 0L
        mpvScrubExtended = false
        seekStepBy(stepMs * direction)
        mpvScrubTargetMs = (mpvScrubTargetMs + stepMs * direction).coerceIn(0L, duration)
        mpvScrubHandler.removeCallbacks(mpvScrubHoldStarter)
        mpvScrubHandler.postDelayed(mpvScrubHoldStarter, ScrubAcceleration.HOLD_START_MS)
    }

    /**
     * The release half: stop the ramp, land exactly where the viewer scrubbed
     * to, and - for a press that was a tap rather than a hold - bring the
     * overlay up as the old single step did.
     */
    private fun endMpvHoldScrub() {
        val direction = mpvScrubDirection
        val extended = mpvScrubExtended
        mpvScrubDirection = 0
        mpvScrubExtended = false
        mpvScrubHeldMs = 0L
        mpvScrubHandler.removeCallbacks(mpvScrubHoldStarter)
        mpvScrubHandler.removeCallbacks(mpvScrubRunnable)
        if (direction == 0) return
        // The ticks seek opportunistically, and the last of a hold may not have
        // landed; this is the one seek that makes the release exact.
        if (extended) {
            surface?.seekTo(mpvScrubTargetMs)
            // ...and the readout is left up for a moment past the release: the
            // landing position is the thing a hold is trying to find, and the
            // overlay stays down (audit U-F2, 2026-10-27).
            showScrubReadout()
        } else {
            // A tap keeps its old shape: it reveals the controls.
            showControls()
        }
    }

    /**
     * The time readout an overlay-less hold-scrub draws, in the same bubble the
     * touch drags use.
     *
     * The overlay deliberately stays down for the whole hold (see above), which
     * left this the one scrub in the app with no feedback at all: no readout
     * while holding, and nothing on release either, so the viewer could not tell
     * where the ramp had landed until they pressed something (audit U-F2,
     * 2026-10-27). ExoPlayer's hold keeps its seek bar's clock live; this draws
     * the same fact where an overlay-less scrub can - re-labelled on every tick,
     * so it tracks the ramp, and left up for [SCRUB_READOUT_HOLD_MS] after the
     * release, which is the "where did I land" half of the same complaint.
     */
    private fun showScrubReadout() {
        // A stream with no duration to scrub against never gets here (see
        // beginMpvHoldScrub), so the denominator is real whenever this runs.
        val duration = surface?.durationMs()?.takeIf { it > 0 } ?: return
        val hint = ensureTouchHint()
        hint.text = getString(R.string.player_1_value_2_value, formatMillis(mpvScrubTargetMs), formatMillis(duration))
        hint.visibility = View.VISIBLE
        touchHintHandler.removeCallbacks(touchHintHider)
        touchHintHandler.postDelayed(touchHintHider, SCRUB_READOUT_HOLD_MS)
    }

    // --- Chrome, matched to the main player's -----------------------------

    /**
     * Fills the top block: clear logo or name, episode row, synopsis, and the
     * next-episode button when this session knows which episode it is on.
     */
    private fun updateNowPlayingText(repaint: LogoRepaint = LogoRepaint.SETUP) {
        // The title block (logo / name / episode row / overview / NEXT) is drawn
        // by the shared chrome from chromeTitleInfo().
        //
        // [repaint] is which moment this is, and the first frame names itself
        // (spec 2026-11-28, F3): the shared chrome only re-issues a request that
        // was issued but never answered when the repaint is not SETUP, so a
        // SETUP paint at the first frame could never retry a silent load - the
        // exact hole the ExoPlayer session closed by passing FIRST_FRAME there.
        chrome?.refreshTitle(repaint)
    }

    /**
     * The two buttons that read state out in place (aspect, and the speed label
     * the picker leaves behind).
     *
     * The overlay is the badges, exactly like the main player's badge row: this
     * engine's own note - which source file is playing, that mpv is the engine,
     * and why the handoff happened - used to be pinned under them, and it read
     * as a file name plus a line of diagnostics left on screen for the whole
     * session. Which FILE is playing is the badges' job, and how it is being
     * played belongs to the INFO readout (see [diagnosticsText]).
     */
    private fun updateControlsInfo() {
        speedButton?.text = getString(R.string.player_1_value, playbackSpeed.toString())
        aspectButton?.text = aspectModeLabel(this, resizeModeIndex)
        // This runs as the file opens and whenever a title fact changes, which
        // is exactly when the now-playing card needs to be told: the tick in
        // [MpvMediaSession] covers the playhead between those moments.
        mediaSession?.refresh()
    }

    /**
     * Fills the cast band, the same one the main player shows: one focusable
     * tile per member with their TMDB photo, name and character. A press hands
     * the person id back to the catalog (the main player's own navigate_actor
     * contract), so the actor screen opens and this session resumes on return.
     */
    /**
     * Leaves the player for the actor screen: the main player's navigate_actor
     * result, so MainActivity opens the person page and keeps this session's
     * playhead - coming back resumes where it was. The playhead is saved first
     * (as any other exit does), so watch history is right either way.
     */
    private fun navigateToActor(member: PlayerCastMember) {
        val resumeAt = positionMs.coerceAtLeast(0L)
        actorHandoffStarted = true
        surface?.setPaused(true)
        saveProgress(
            reason = "actor",
            fallbackPositionMs = resumeAt,
            fallbackDurationMs = launchRuntimeMinutes?.let { it * 60_000L }
        )
        scrobble("pause")
        BywHandoff.clear(this)
        // The actor ticket, on disk before this activity finishes - the same
        // handoff the main player writes on its cast tap, and persisted first
        // for the same reason (see ActorHandoff and NextEpisodeResult).
        ActorHandoff.persist(
            this,
            ActorHandoff.PendingActor(
                personId = member.id,
                resumePositionMs = resumeAt,
                url = currentUrl,
                audioUrl = currentAudioUrl,
                parentId = parentId,
                parentType = parentType,
                season = season,
                episode = episode,
                episodeStreamId = episodeStreamId,
                episodeTitle = episodeTitle,
                itemName = itemName,
                itemPoster = itemPoster,
                clearLogoUrl = clearLogoUrl,
                backdropUrl = backdropUrl,
                overview = overview,
                totalEpisodesInSeason = totalEpisodesInSeason,
                runtimeMinutes = launchRuntimeMinutes,
                randomEpisodes = randomEpisodes,
                streamHeaders = streamHeaders,
                // No DRM fields: this engine is never the one a protected
                // stream is handed to (the license is the app's to request),
                // so it holds none to carry.
                cast = castMembers,
                sources = sources,
                sourceAddons = sourceAddons,
                selectedAddon = selectedAddon,
                pickedFromStreams = sourceOrigin == AudioLanguageGuard.MANUAL,
                linkCacheKey = intent.getStringExtra("played_link_key"),
                currentSourceIndex = currentSourceIndex.takeIf { it in sources.indices }
                    ?: sources.indexOfFirst { it.url == currentUrl },
                streamBitrate = streamBitrate,
                sourcesWindowed = sourcesWindowed,
                entryRole = member.entryRole,
                entryCreditKey = member.entryCreditKey
            )
        )
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra("player_result_action", "navigate_actor")
                putExtra("actor_person_id", member.id)
                putExtra("actor_resume_position_ms", resumeAt)
                putExtra("actor_entry_role", member.entryRole.name)
                putExtra("actor_entry_credit_key", member.entryCreditKey)
            }
        )
        finish()
    }

    /**
     * The phone touch layer for this engine: tap for the chrome, drag for a seek
     * or for the brightness/volume halves, pinch for the aspect modes, hold for
     * fullscreen. Attached only off TV, and never replacing a key path - this
     * engine's whole D-pad handling stays exactly as it was (see the
     * `dispatchKeyEvent` block).
     *
     * Committing a seek here does not pause or play: mpv keeps whatever state it
     * was in, which is the same promise the Exo player's gesture layer makes
     * (see [PlayerTouchRules.playAfterSeek]).
     */
    /**
     * The drag-feedback bubble: a single label over the bottom of the video.
     *
     * Built in code rather than in `activity_mpv_player.xml` for the same reason
     * the gesture layer itself is phone-only - the TV layout file must not grow
     * a view it never shows - and reused, so showing a new drag label allocates
     * nothing. Matches the native player's scrub hint (see
     * NativePlayerActivity.ensureScrubHint).
     */
    private fun ensureTouchHint(): TextView {
        touchHint?.let { return it }
        val density = resources.displayMetrics.density
        val hint = TextView(this).apply {
            textSize = 15f
            setTextColor(android.graphics.Color.WHITE)
            background = themedScrubHintBackground(this@MpvPlayerActivity)
            setPadding(
                (18f * density).toInt(),
                (8f * density).toInt(),
                (18f * density).toInt(),
                (8f * density).toInt()
            )
            visibility = View.GONE
            elevation = 12f * density
            tag = SCRUB_HINT_PLATE_TAG
        }
        val content = findViewById<ViewGroup>(android.R.id.content)
        content.addView(
            hint,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = (56f * density).toInt() }
        )
        touchHint = hint
        refillPlayerChrome(hint)
        return hint
    }

    private fun attachPhoneTouchGestures(target: View) {
        val gestures = PlayerTouchGestures(
            this,
            target,
            object : PlayerTouchGestures.Callbacks {
                // Every panel that owns the screen answers no, as the main
                // player's version of this has always done (audit U-F9,
                // 2026-10-27). This used to name the settings panel alone, so a
                // double-tap or a drag on the exposed video area still seeked
                // and still set brightness under an open picker, an open INFO
                // readout or the error card - panels the viewer is reading, not
                // watching through.
                override fun gesturesAllowed(): Boolean =
                    settingsContainer?.visibility != View.VISIBLE &&
                        pickerContainer?.visibility != View.VISIBLE &&
                        !infoPanelVisible &&
                        errorContainer?.visibility != View.VISIBLE &&
                        nextUpPanel?.visibility != View.VISIBLE &&
                        bywUi?.isVisible != true

                override fun toggleChrome() {
                    if (!controlsVisible && dismissSkipPrompt()) return
                    if (controlsVisible) setControlsVisible(View.GONE) else showControls()
                }

                override fun toggleFullscreen() {
                    PlayerTouchDevice.toggleFullscreen(this@MpvPlayerActivity)
                }

                override fun cycleAspect() = this@MpvPlayerActivity.cycleAspect()

                override fun positionMs(): Long =
                    runCatching { surface?.positionMs() ?: 0L }
                        .getOrDefault(0L)
                        .coerceAtLeast(0L)

                override fun durationMs(): Long {
                    val duration = runCatching { surface?.durationMs() ?: 0L }
                        .getOrDefault(0L)
                    return if (duration > 0L) duration else 0L
                }

                override fun showSeekHint(text: String) {
                    // The same in-layout bubble the native player draws, not a
                    // Toast: a Toast per 350 ms QUEUES them, so a long drag left
                    // a train of popups trailing the finger after release.
                    // A single reused TextView just re-labels itself.
                    val hint = ensureTouchHint()
                    hint.text = text
                    hint.visibility = View.VISIBLE
                    touchHintHandler.removeCallbacks(touchHintHider)
                    touchHintHandler.postDelayed(touchHintHider, 700L)
                }

                override fun hideSeekHint() {
                    touchHintHandler.removeCallbacks(touchHintHider)
                    touchHint?.visibility = View.GONE
                }

                override fun commitSeek(targetMs: Long) = seekTo(targetMs)

                override fun stepSeek(deltaMs: Long) {
                    // The seek BUTTON's own step, so mpv applies whatever guard
                    // it applies there and a live stream behaves as it does for
                    // that button.
                    seekStepBy(deltaMs)
                }

                override fun brightnessFraction(): Float =
                    PlayerTouchDevice.brightnessFraction(this@MpvPlayerActivity)

                override fun setBrightnessFraction(fraction: Float) {
                    PlayerTouchDevice.setBrightness(this@MpvPlayerActivity, fraction)
                }

                override fun volumeFraction(): Float =
                    PlayerTouchDevice.volumeFraction(this@MpvPlayerActivity)

                override fun setVolumeFraction(fraction: Float) {
                    PlayerTouchDevice.setVolume(this@MpvPlayerActivity, fraction)
                }
            }
        )
        mpvTouchGestures = gestures
        gestures.attach()
    }

    /**
     * The portrait stage: the picture keeps its 16:9 shape at the top of the
     * screen and the chrome sits below it (see [PlayerPortraitStage]).
     *
     * Re-applied on every rotation, because orientation is declared in this
     * activity's configChanges and a rotation therefore recreates nothing.
     */
    private fun applyPlayerPortraitStage() {
        val root = findViewById<View>(R.id.mpv_root) ?: return
        if (root.width == 0) {
            root.post { applyPlayerPortraitStage() }
            return
        }
        PlayerPortraitStage.apply(
            this,
            root,
            listOf(surface),
            findViewById(R.id.chrome_layer)
        )
        // The wide-window sibling (spec 2026-11-22, F9): same seam, same
        // restore-exactly contract, layout params only.
        PlayerWideStage.apply(this, root, findViewById(R.id.chrome_bottom_cluster))
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Follow-system captions are read continuously; a configuration change
        // (locale, caption size, display scale) re-applies live.
        if (surface != null) applySubtitleAppearanceNow()
        applyPlayerPortraitStage()
        PlayerFit.fitPanels(
            infoPanel,
            settingsContainer,
            pickerContainer,
            resources.displayMetrics.widthPixels,
            resources.displayMetrics.density
        )
    }

    /** Cycles the aspect modes and remembers the choice, like the main player. */
    private fun cycleAspect() {
        val next = (resizeModeIndex + 1) % ASPECT_MODES.size
        chooseAspect(next)
        showToast(getString(R.string.player_toast_aspect, aspectModeLabel(this, next)))
    }

    /**
     * What an empty picker says, per mode.
     *
     * The empty guard keeps the panel shut (see [showPicker]), but staying
     * silent made every one of these a press that did nothing - the same fault
     * the main player fixed (audit U-F12, 2026-10-27). Copy is per mode because
     * "no sources" and "no audio tracks" are different facts about the title:
     * one the viewer can act on, one they cannot. Word for word the main
     * player's, so the two engines read the same way.
     */
    private fun emptyPickerMessage(mode: PickerMode): String = getString(
        when (mode) {
            PickerMode.SOURCE -> R.string.player_picker_empty_source
            PickerMode.AUDIO -> R.string.player_picker_empty_audio
            PickerMode.SUBTITLE -> R.string.player_picker_empty_subtitle
            PickerMode.SPEED -> R.string.player_picker_empty_speed
        }
    )

    // --- Picker: the main player's panel, driven by mpv ---------------------

    /**
     * Switches to a hash-only source by first asking TorBox for its link.
     *
     * The in-player picker lists the same rows the streams screen does, and a
     * row with no URL is a torrent this app cannot open by itself (audit S-F2).
     * The picker stays up until the resolve answers: a success switches and
     * dismisses, a failure says so and leaves the list where it was.
     */
    private fun resolveAndSwitch(stream: Stream) {
        // SourcePicker Batch I3: double-OK is one resolve; a Back during the
        // resolve cancels it so the source never changes after backing out.
        if (pendingSourceSwitchKey != null) return
        val key = SourceRowMenuRules.rowKeyOf(stream)
        val token = ++pendingSourceSwitchToken
        pendingSourceSwitchKey = key
        pendingSourceSwitchJob = lifecycleScope.launch {
            try {
                if (pickerOpen) showPicker(PickerMode.SOURCE)
                val torBoxRequest = TorBoxResolve.TorBoxRequest(
                    season = season,
                    episode = episode,
                    runtimeMinutes = currentEpisodeRuntimeMinutes ?: launchRuntimeMinutes,
                    parentId = parentId.takeIf { it.isNotBlank() }
                )
                var timedOut = false
                val result = try {
                    withTimeoutOrNull(TorBoxResolve.PRESS_DEADLINE_MS) {
                        TorBoxResolve.playableResult(this@MpvPlayerActivity, stream, torBoxRequest)
                    }.also { if (it == null) timedOut = true }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    return@launch
                } catch (_: Exception) {
                    null
                }
                if (token != pendingSourceSwitchToken || pendingSourceSwitchKey != key) {
                    return@launch
                }
                val resolved = result?.stream
                if (resolved == null || resolved.url.isNullOrBlank()) {
                    if (timedOut) {
                        TorBoxResolve.notePressTimeout(stream)
                        showToast(getString(R.string.torbox_stream_prepare_timed_out))
                        return@launch
                    }
                    val message = when {
                        result?.outcome?.contains("timeout") == true ->
                            getString(R.string.torbox_stream_prepare_timed_out)
                        result?.noFileMatch == true && torBoxRequest.isEpisode ->
                            "That source's pack doesn't contain ${torBoxRequest.seasonEpisodeLabel}"
                        else ->
                            "This source needs TorBox — it could not be prepared from its hash"
                    }
                    showToast(message)
                    return@launch
                }
                val index = sources.indexOfFirst { TorBoxResolve.isUnresolved(it) && it == stream }
                if (index >= 0) {
                    sources = sources.toMutableList().also { it[index] = resolved }
                }
                pendingSourceSwitchKey = null
                pendingSourceSwitchJob = null
                pendingSourceSwitchToken++
                dismissPicker()
                switchToSource(resolved)
            } finally {
                if (pendingSourceSwitchKey == key) pendingSourceSwitchKey = null
                if (token == pendingSourceSwitchToken) {
                    pendingSourceSwitchJob = null
                    if (pickerOpen) showPicker(PickerMode.SOURCE)
                }
            }
        }
    }

    /**
     * Writes down a source the viewer picked from this player's SOURCES list,
     * and drops the played-link replay entry for this episode (spec 2026-11-15).
     *
     * The player's own picker is the second half of the report: the link was
     * switched here, the viewer backed out to Detail and pressed Play, and the
     * old source started again. Without this, an in-player switch would still
     * not survive the trip back.
     *
     * The forget mirrors [invalidateCachedLinkBeforeFirstFrame]: the replay
     * cache would otherwise start the link that last STARTED, without resolving,
     * so the pick would never even be consulted.
     */
    /**
     * "debrid" or "http" for the link this session was launched with, by the
     * ranker's own rule - the same reading the ExoPlayer engine reports, so the
     * two engines' lines can be compared.
     */
    private fun launchSourceKind(): String =
        if (
            com.kennyb1201.kbstream.domain.streamengine.StreamRanker.isDebridServed(
                com.kennyb1201.kbstream.data.addon.Stream(
                    url = intent.getStringExtra("stream_url")
                )
            )
        ) {
            "debrid"
        } else {
            "http"
        }

    private fun rememberManualSourcePick(stream: Stream) {
        if (parentId.isNotBlank()) {
            SourcePickMemory.remember(this, parentId, season, episode, stream)
        }
        intent.getStringExtra("played_link_key")?.let { key ->
            PlayedLinkCache.forgetForProfile(this, key, sessionProfileId)
        }
    }

    /**
     * True only while an external subtitle file is actually drawing: mpv's
     * selected subtitle track is an external track (added by `sub-add`). A
     * remembered URI with an embedded track selected, or with no selected
     * external track, is not proof of drawing.
     */
    private fun externalSubtitleActive(tracks: List<MpvPlayerView.Track>): Boolean =
        mpvExternalSubtitleActive(tracks)

    /**
     * Opens the picker on [mode], filled from mpv's own state.
     *
     * The rows come from the same two places the main player's do: the ranked
     * source list this session was launched with, and the tracks mpv found in
     * the file it opened. That is why a SOURCES row and an AUDIO row read the
     * same here as they do there, down to the selection mark.
     */
    /** Batch H2/H7: language name + distinguishing audio facts. */
    private fun mpvAudioPickerBaseLabel(track: MpvPlayerView.Track): String {
        val language = trackLanguageName(this, track.language)
        val title = pickerTitleExtra(track.title, language, null, null)
        val codec = track.codec?.uppercase()?.takeIf { it.isNotBlank() }
        val channels = track.channels?.takeIf { it > 0 }?.let { "${it}ch" }
        return listOfNotNull(language, title, codec, channels).joinToString(" \u00b7 ")
    }

    /** Batch H2/H7: language name, kind, title and format. */
    private fun mpvSubtitlePickerBaseLabel(track: MpvPlayerView.Track): String {
        val language = trackLanguageName(this, track.language)
        val namedKind = SubtitleKindRules.tagText(track.title)
        val kinds = when {
            track.forced && namedKind?.contains(SubtitleKindRules.FORCED) != true ->
                listOfNotNull(namedKind, SubtitleKindRules.FORCED).joinToString(" \u00b7 ")
            else -> namedKind
        }
        val format = track.codec?.uppercase()?.takeIf { it.isNotBlank() }
        val title = pickerTitleExtra(track.title, language, kinds, format)
        return listOfNotNull(language, kinds, title, format).joinToString(" \u00b7 ")
    }

    private fun showPicker(mode: PickerMode) {
        // A trailer has no subtitle picker (2026-12-07): the button is hidden,
        // and every programmatic route lands here too.
        if (mode == PickerMode.SUBTITLE && isTrailerSession) return
        val refreshInPlace = pickerOpen && currentPickerMode == mode && mode != PickerMode.SOURCE
        currentPickerMode = mode
        if (mode == PickerMode.SOURCE) {
            lifecycleScope.launch {
                val req = TorBoxResolve.TorBoxRequest(
                    season = season,
                    episode = episode,
                    runtimeMinutes = currentEpisodeRuntimeMinutes ?: launchRuntimeMinutes,
                    parentId = parentId.takeIf { it.isNotBlank() }
                )
                TorBoxPreparer.prepareTop(this@MpvPlayerActivity, sources, req)
            }
        }
        if (mode != PickerMode.SOURCE) sourceFilterBar?.hide()
        val items = when (mode) {
            PickerMode.SOURCE -> {
                val preferredLanguage = AppLanguage.preferredContentLanguage(this)
                val sourceIndexByStream = java.util.IdentityHashMap<Stream, Int>()
                sources.forEachIndexed { index, row ->
                    if (!sourceIndexByStream.containsKey(row)) sourceIndexByStream[row] = index
                }
                val addonOfSource: (Stream) -> String? = { row ->
                    row.addonName ?: sourceAddons.getOrNull(sourceIndexByStream[row] ?: -1)
                }
                val isKids = activeKidsMaxAge() != null
                val downloadRecords = DownloadsManager.currentRecords()
                val lastPicked = PlayerSourcePicker.lastPickedIdentity(
                    this, parentId, season, episode
                )
                val autoplayPick = PlayerSourcePicker.autoplayPickIdentity(
                    context = this,
                    sources = sources,
                    season = season,
                    episode = episode,
                    runtimeMinutes = launchRuntimeMinutes,
                    parentId = parentId,
                    preferredLanguage = preferredLanguage,
                    addonOf = addonOfSource,
                    showTitle = itemName.takeIf { it.isNotBlank() }
                )
                fun buildSourceItems(state: SourcePickerFilterState): List<PickerItem> {
                    val orderedIndices = PlayerSourcePicker.orderedIndices(
                        sources = sources,
                        state = state,
                        preferredLanguage = preferredLanguage,
                        addonOf = addonOfSource
                    )
                    pickerTitle?.text = PlayerSourcePicker.header(
                        context = this,
                        base = getString(R.string.search_sources),
                        shown = orderedIndices.size,
                        total = sources.size,
                        state = state,
                        cachedOnlySetting = PlayerSourcePicker.cachedOnlySetting(this),
                        preferredLanguage = preferredLanguage
                    )
                    return orderedIndices.map { index ->
                    val stream = sources[index]
                    val painted = KidsStreamSanitizer.sanitizeForPaint(stream, isKids)
                    PickerItem(
                        label = if (isKids) KidsStreamSanitizer.rowLabel(stream, true, context = this@MpvPlayerActivity)
                        else stream.sourceLabel(),
                        description = PlayerSourcePicker.addonLabel(stream, addonOfSource(stream), isKids),
                        busy = pendingSourceSwitchKey == SourceRowMenuRules.rowKeyOf(stream),
                        downloadState = PlayerSourceRowMenu.downloadStateFor(
                            stream = stream,
                            records = downloadRecords,
                            parentId = parentId,
                            title = itemName,
                            season = season,
                            episode = episode
                        ),
                        menuAffordance = true,
                        // E4: index, not URL, so duplicate URLs select one row.
                        isSelected = index == currentSourceIndex,
                        badges = PlayerSourcePicker.badgesFor(
                            stream = stream,
                            base = if (HostFailureMemory.recentlyFailedUrl(stream.url)) {
                                painted.badges + StreamBadge(
                                    name = getString(R.string.menu_action_unavailable_suffix)
                                )
                            } else {
                                painted.badges
                            },
                            autoplayPick = autoplayPick != null &&
                                SourcePickMemory.identityOf(stream) == autoplayPick,
                            lastPicked = lastPicked != null &&
                                SourcePickMemory.identityOf(stream) == lastPicked,
                            context = this@MpvPlayerActivity
                        ),
                        allowBadgeImages = !isKids,
                        onLongClick = {
                            val menu = sourceRowMenu ?: PickerEpisodeMenu(this@MpvPlayerActivity) {
                                if (pickerOpen) pickerList?.requestFocus()
                            }.also { sourceRowMenu = it }
                            PlayerSourceRowMenu.show(
                                activity = this@MpvPlayerActivity,
                                scope = lifecycleScope,
                                menu = menu,
                                stream = stream,
                                addonLabel = addonOfSource(stream),
                                isLiveChannel = isLiveContent,
                                isKids = isKids,
                                season = season,
                                episode = episode,
                                runtimeMinutes = currentEpisodeRuntimeMinutes ?: launchRuntimeMinutes,
                                parentId = parentId,
                                parentType = parentType,
                                title = itemName,
                                posterUrl = itemPoster,
                                episodeStreamId = episodeStreamId,
                                preferredLanguage = preferredLanguage,
                                onRepaint = {
                                    if (pickerOpen) showPicker(PickerMode.SOURCE)
                                }
                            )
                        },
                        onClick = {
                            val externalTarget = stream.externalTargetUrl
                            val externalRefused =
                                com.kennyb1201.kbstream.data.addon.externalTargetRefusedOf(
                                    stream.url,
                                    stream.infoHash,
                                    stream.externalUrl,
                                    stream.ytId
                                )
                            if (externalTarget != null || externalRefused) {
                                val kidsMaxAge = activeKidsMaxAge()
                                val allowedTarget = if (kidsMaxAge == null && externalTarget != null) {
                                    com.kennyb1201.kbstream.data.addon.allowedExternalTargetUrl(externalTarget)
                                } else {
                                    null
                                }
                                if (allowedTarget == null) {
                                    showPlayerToast(
                                        this@MpvPlayerActivity,
                                        if (kidsMaxAge != null) getString(R.string.streams_kids_link_blocked)
                                        else getString(R.string.streams_no_app_can_open)
                                    )
                                } else {
                                    val opened = runCatching {
                                        startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(allowedTarget))
                                        )
                                    }.isSuccess
                                    if (opened) dismissPicker()
                                    else showPlayerToast(
                                        this@MpvPlayerActivity,
                                        getString(R.string.streams_no_app_can_open)
                                    )
                                }
                            } else {
                                // A hash row has no direct URL, so switchToSource
                                // answers `url ?: return` and the picker used to
                                // close over a player that had not changed - a press
                                // with no effect and no word about it (audit S-F2,
                                // 2026-10-27). It now asks TorBox for the link and
                                // switches to that, the same call the streams screen
                                // makes for the same row (see resolveAndSwitch).
                                // A press here is the viewer's own choice, exactly
                                // as a press on the streams picker's row is - so it
                                // is written down (spec 2026-11-15), and the
                                // three-hour replay entry for this episode goes with
                                // it. Everything else that reaches switchToSource
                                // (the error walk, auto recovery) is not a choice
                                // and writes nothing.
                                rememberManualSourcePick(stream)
                                if (stream.url.isNullOrBlank()) {
                                    resolveAndSwitch(stream)
                                } else {
                                    switchToSource(stream)
                                    dismissPicker()
                                }
                            }
                        }
                    )
                    }
                }
                val list = pickerList
                val container = (pickerContainer as? ViewGroup) ?: (list?.parent as? ViewGroup)
                if (list != null && container != null) {
                    val filterBar = sourceFilterBar ?: PlayerSourceFilterBar(
                        context = this,
                        container = container,
                        before = list,
                        initial = sourceFilterState,
                        preferredLanguage = preferredLanguage,
                        onChange = { next ->
                            sourceFilterState = next
                            val rebuilt = buildSourceItems(next)
                            val adapter = list.adapter as? PickerAdapter
                            if (adapter != null) adapter.submit(rebuilt)
                            else list.adapter = PickerAdapter(rebuilt)
                        }
                    ).also { sourceFilterBar = it }
                    filterBar.show(sourceFilterState)
                }
                buildSourceItems(sourceFilterState)
            }

            PickerMode.AUDIO -> {
                pickerTitle?.text = getString(R.string.search_audio)
                val audioTracks = surface?.audioTracks().orEmpty()
                val audioLabels = distinctTrackRowLabels(
                    audioTracks.map { track -> mpvAudioPickerBaseLabel(track) }
                ) { pickerTrackOrdinal(this, it) }
                val autoLabel = pickerAutoLabel(this, audio = true)
                listOf(
                    PickerItem(
                        label = autoLabel,
                        key = "audio:auto",
                        isSelected = audioTrackSignature.isBlank(),
                        onClick = {
                            val hadSurface = surface != null
                            chooseAudioTrack("")
                            val message = trackSwitchMessage(this, hadSurface, autoLabel, audio = true)
                            showToast(message)
                            window.decorView.announceForAccessibility(message)
                            if (hadSurface) dismissPicker()
                        }
                    )
                ) + audioTracks.mapIndexed { index, track ->
                    val rowLabel = audioLabels[index]
                    PickerItem(
                        label = rowLabel,
                        key = "audio:${track.id}",
                        isSelected = track.selected,
                        onClick = {
                            val hadSurface = surface != null
                            chooseAudioTrackById(track)
                            val message = trackSwitchMessage(this, hadSurface, rowLabel, audio = true)
                            showToast(message)
                            window.decorView.announceForAccessibility(message)
                            if (hadSurface) dismissPicker()
                        }
                    )
                }
            }

            PickerMode.SUBTITLE -> {
                pickerTitle?.text = getString(R.string.search_subtitles)
                val tracks = surface?.subtitleTracks().orEmpty()
                // External tracks (device file, OpenSubtitles, addon download,
                // auto-fetch, remembered restore) are represented by the OPEN
                // SUBTITLE FILE row, never by a duplicate selected track row.
                val embeddedTracks = mpvSubtitleTrackRows(tracks)
                val externalActive = externalSubtitleActive(tracks)
                val anyTrackSelected = embeddedTracks.any { it.selected }
                val selection = subtitlePickerSelection(anyTrackSelected, externalActive)
                // A picked addon/online row owns the single selected mark on
                // reopen; OPEN FILE only owns an external sidecar with no row
                // identity.
                val pickedKey = activeSubtitleRowKey
                val pickedAddonPresent = pickedKey != null &&
                    addonSubtitleOffers.any { addonSubtitleRowKey(it.url) == pickedKey }
                val pickedOnlinePresent = pickedKey != null &&
                    onlineSubResults.any {
                        onlineSubtitleRowKey(it.fileId, it.fileName) == pickedKey
                    }
                // The two ways to bring in a subtitle mpv did not find in the
                // container, in the same place the main player's picker puts
                // them: a file off the device, and a search on OpenSubtitles.
                // Kids and live channels hide both doors: no household-quota
                // burn, no arbitrary text file, and no sidecar by channel name.
                val kidsProfile = activeKidsMaxAge() != null
                val allowOnlineOrFile = !isLiveContent && !kidsProfile
                val openFileItem = if (allowOnlineOrFile) PickerItem(
                    label = getString(R.string.search_open_subtitle_file),
                    key = "subtitle:open",
                    isSelected = selection.openFileSelected &&
                        !pickedAddonPresent && !pickedOnlinePresent,
                    onClick = {
                        dismissPicker()
                        launchExternalSubtitlePicker()
                    }
                ) else null
                val searchItem = if (allowOnlineOrFile &&
                    AppPreferences.getOpensubtitlesApiKey(this).isNotBlank()
                ) {
                    PickerItem(
                        label = getString(R.string.search_search_subtitles_online),
                        key = "subtitle:search",
                        onClick = {
                            dismissPicker()
                            startOnlineSubtitleSearch()
                        }
                    )
                } else {
                    null
                }
                // Results of the last search, above the embedded tracks;
                // picking one downloads it and hands the file to mpv.
                val onlineLabels = distinctTrackRowLabels(
                    onlineSubResults.map { hit ->
                        listOfNotNull(
                            SubtitleKindRules.tagText(hit),
                            getString(
                                R.string.search_1_value_2_value_3_value,
                                trackLanguageName(this@MpvPlayerActivity, hit.language),
                                hit.fileName,
                                hit.downloads.toString()
                            )
                        ).joinToString(" \u00b7 ")
                    }
                ) { pickerTrackOrdinal(this, it) }
                val onlineRows = onlineSubResults.mapIndexed { index, hit ->
                    PickerItem(
                        label = onlineLabels[index],
                        key = "online:${onlineSubtitleRowKey(hit.fileId, hit.fileName)}",
                        isSelected = pickedKey != null &&
                            pickedKey == onlineSubtitleRowKey(hit.fileId, hit.fileName),
                        onClick = {
                            dismissPicker()
                            downloadOnlineSubtitle(hit)
                        }
                    )
                }
                val offItem = PickerItem(
                    label = getString(R.string.addons_off_pill),
                    key = "subtitle:off",
                    // OFF is selected only when nothing is drawing: an
                    // embedded track or an active external sidecar wins.
                    isSelected = selection.offSelected,
                    onClick = {
                        chooseSubtitlesOff()
                        val offLabel = getString(R.string.addons_off_pill)
                        val message = trackSwitchMessage(
                            this@MpvPlayerActivity,
                            true,
                            offLabel,
                            audio = false
                        )
                        showToast(message)
                        window.decorView.announceForAccessibility(message)
                        dismissPicker()
                    }
                )
                val autoItem = PickerItem(
                    label = pickerAutoLabel(this, audio = false),
                    key = "subtitle:auto",
                    isSelected = subtitleTrackSignature.isBlank() &&
                        !subtitlesOff && !externalActive,
                    onClick = {
                        activeSubtitleRowKey = null
                        val applied = chooseSubtitleAuto()
                        val message = trackSwitchMessage(
                            this@MpvPlayerActivity,
                            applied,
                            pickerAutoLabel(this@MpvPlayerActivity, audio = false),
                            audio = false
                        )
                        showToast(message)
                        window.decorView.announceForAccessibility(message)
                        if (applied) dismissPicker()
                    }
                )
                // Subtitles the installed addons publish for this video (the
                // Stremio "subtitles" resource): the same offers the main
                // player merges, so the picker reads the same on both engines.
                // Tapping one downloads it and hands the file to libmpv.
                val addonLabels = distinctTrackRowLabels(
                    addonSubtitleOffers.map { offer -> addonSubtitleLabel(offer) }
                ) { pickerTrackOrdinal(this, it) }
                val addonRows = addonSubtitleOffers.mapIndexed { index, offer ->
                    PickerItem(
                        label = addonLabels[index],
                        key = "addon:${addonSubtitleRowKey(offer.url)}",
                        isSelected = pickedKey != null &&
                            pickedKey == addonSubtitleRowKey(offer.url),
                        onClick = {
                            dismissPicker()
                            downloadAddonSubtitle(offer)
                        }
                    )
                }
                val addonFailureNote = addonDiscoveryFailureNote(addonSubtitleFailures)
                val addonFailureRows = listOfNotNull(
                    addonFailureNote?.let { note ->
                        PickerItem(
                            label = getString(R.string.player_toast_subtitles_unavailable) +
                                ": " + note,
                            onClick = {}
                        )
                    }
                )
                val embeddedLabels = distinctTrackRowLabels(
                    embeddedTracks.map { track -> mpvSubtitlePickerBaseLabel(track) }
                ) { pickerTrackOrdinal(this, it) }
                val priorityRows = listOfNotNull(openFileItem, offItem, autoItem, searchItem)
                val textRows = embeddedTracks.mapIndexed { index, track ->
                    val rowLabel = embeddedLabels[index]
                    PickerItem(
                        label = rowLabel,
                        key = "text:${track.id}",
                        isSelected = subtitleTrackRowSelected(
                            track.selected,
                            externalActive
                        ),
                        onClick = {
                            // A hand-picked row (an SDH or forced track) is
                            // not the first track in its language, so it is
                            // remembered by signature or the next file open
                            // replaces it. The track's language follows the
                            // pick exactly as an audio pick's does.
                            val hadSurface = surface != null
                            LanguageMatch.canonical(track.language)
                                ?.let { subtitleLanguage = it }
                            subtitleChoiceSerial++
                                subtitlesOff = false
                                subtitleTrackSignature = track.signature
                                persistTitlePreferences()
                            surface?.selectSubtitleTrack(track.id)
                            clearExternalSubtitle()
                            refreshSettings()
                            val message = trackSwitchMessage(
                                this@MpvPlayerActivity,
                                hadSurface,
                                rowLabel,
                                audio = false
                            )
                            showToast(message)
                            window.decorView.announceForAccessibility(message)
                            if (hadSurface) dismissPicker()
                        }
                    )
                }
                priorityRows + textRows + addonRows + onlineRows + addonFailureRows
            }

            PickerMode.SPEED -> {
                pickerTitle?.text = getString(R.string.search_speed)
                SPEED_OPTIONS.map { speed ->
                    PickerItem(
                        label = PlaybackSpeedRules.optionLabel(this, speed, isLiveContent),
                        isSelected = speed == playbackSpeed,
                        onClick = {
                            chooseSpeed(speed)
                            dismissPicker()
                        }
                    )
                }
            }
        }

        // An empty list is a dead end, not a panel: nothing to pick means the
        // picker stays shut rather than opening on a blank box. It SAYS so,
        // though - the button that asked for it is visible and live, and a
        // silent return read as a button that ignored the press (audit U-F12,
        // 2026-10-27, the same fix the main player took).
        if (items.isEmpty()) {
            showToast(emptyPickerMessage(mode))
            return
        }

        when (mode) {
            PickerMode.AUDIO -> pickerTitle?.let {
                pickerHeadingNumber(it, items.size, getString(R.string.search_audio))
            }
            PickerMode.SUBTITLE -> pickerTitle?.let {
                pickerHeadingNumber(it, items.size, getString(R.string.search_subtitles))
            }
            PickerMode.SPEED -> pickerTitle?.let {
                pickerHeadingNumber(it, items.size, getString(R.string.search_speed))
            }
            else -> Unit
        }
        // Batch H3: late offers/tracks refresh in place while the same picker
        // stays up; PickerAdapter diffs by identity so focus/scroll do not jump.
        if (refreshInPlace) {
            pickerList?.adapter?.let { adapter ->
                (adapter as? PickerAdapter)?.submit(items)
                    ?: run { pickerList?.adapter = PickerAdapter(items) }
            }
            announcePickerHeading(pickerTitle)
            return
        }

        openPickerPanel(items)
    }

    /**
     * Raises the picker with [items] already built, and hands it the D-pad.
     *
     * Split out of [showPicker] for the episode picker (spec: in-player season +
     * episode picker), which fills the same panel from a different source. The
     * ordering is unchanged: the rows exist before the panel is up.
     */
    private fun openPickerPanel(items: List<PickerItem>) {
        // A side panel is up from here on, so `settingsOpen` carries that fact
        // (it is what the auto-hide and key rules already read - see the field)
        // and `pickerOpen` says the picker is the one showing, since the
        // settings box must not be.
        //
        // INFO is the third takeover and they share the screen: the picker
        // replaces the readout rather than opening under it (see
        // [showInfoPanel], which does the same the other way round).
        hideInfoPanel()
        settingsOpen = true
        pickerOpen = true
        KbViewMotion.slideFadeOut(settingsContainer)
        setControlsVisible(View.VISIBLE)
        // The panel owns the remote while it is up: no auto-hide, and the
        // D-pad goes to the rows.
        removeAutoHide()
        // The same entrance the Exo player's picker takes: the panel rises and
        // fades where it is docked, and the rows' focusable bounds never move.
        KbViewMotion.slideFadeIn(
            pickerContainer,
            24f * resources.displayMetrics.density,
            targetAlpha = hdrDimAlpha
        )
        showScrim()
        // Sources / audio / subtitles / speed are not episodes: the season strip
        // belongs to the episode picker alone (F1), so those panels keep the box
        // they always had.
        pickerSeasons?.visibility = View.GONE
        pickerTitle?.let { title ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                title.isAccessibilityHeading = true
            }
            announcePickerHeading(title)
        }
        pickerList?.adapter = PickerAdapter(items)
        pickerLastFocus = null
        pickerList?.post {
            // The panel can be gone again by the time this runs (a fast Back
            // runs dismissPicker, which GONEs the container): a request against
            // a hidden list re-parks the D-pad where nothing is drawn, so the
            // press that follows goes nowhere.
            if (!pickerOpen) return@post
            parkPickerFocus()
        }
    }

    /**
     * Hands the D-pad to the picker's first row, once that row exists.
     *
     * The rows are created in the adapter's first layout pass, which runs AFTER
     * this call (a post() lands before the next traversal), and this list is not
     * focusable itself - so the `list.requestFocus()` this replaced found an
     * empty list, failed, and left focus where it was: on the SOURCES / AUDIO /
     * SUBTITLES button of the bar behind the panel. The panel was then open with
     * the D-pad still on the chrome, which is the "the picker loses focus to the
     * overlay" report. So: focus the row when it is there, otherwise wait for
     * the layout that places one.
     */
    private fun parkPickerFocus() {
        val container = pickerContainer ?: return
        if (!pickerOpen) return
        if (focusFirstPill(container)) return
        container.viewTreeObserver.addOnGlobalLayoutListener(
            object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    // No row in this pass. Stop waiting if the panel closed
                    // underneath us; otherwise the next layout tries again.
                    if (!pickerOpen) {
                        container.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        return
                    }
                    // The D-pad is already inside the panel (the viewer moved
                    // before the first row was placed): leave it alone.
                    if (container.findFocus() != null) {
                        container.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        return
                    }
                    if (focusFirstPill(container)) {
                        container.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    }
                }
            }
        )
    }

    /**
     * Takes the remote away from every side panel before an end-of-episode
     * panel is raised.
     *
     * The picker holds the D-pad with the window-level guard in bindViews: while
     * it is open, any focus that leaves it is pulled straight back to its
     * remembered row. The end-of-episode card is raised from the progress tick, so a
     * subtitle picker the viewer happened to have open was still up - and still
     * armed - the moment the card appeared. Its own `PLAY NEXT` request was
     * answered by the guard on the spot, so the card sat on screen with no way
     * to reach it (the field report: "the next up popup popped up and it
     * wouldn't let me gain focus on the popup because it was in the subtitle
     * picker"), and its countdown could run out while they were still reading
     * the picker.
     *
     * The card is the decision now, so the side panels close with it. INFO is
     * the third takeover and goes too. The chrome is left as it was - the card
     * parks focus on PLAY NEXT itself once it is visible.
     */
    private fun closePanelsForEndCard() {
        hideInfoPanel()
        if (pickerOpen) {
            pickerOpen = false
            currentPickerMode = null
            pickerLastFocus = null
            pickerEpisodeMenu?.dismiss(restoreFocus = false)
            pickerContainer?.visibility = View.GONE
        }
        // showPicker raises settingsOpen for itself, so this clears whether the
        // picker or the settings panel was the one showing.
        settingsOpen = false
        settingsContainer?.visibility = View.GONE
        hideScrim()
    }

    /** SourcePicker Batch G5: outside-tap scrim parity with the Exo player. */
    private fun showScrim() {
        KbViewMotion.fadeIn(scrim)
    }

    private fun hideScrim() {
        KbViewMotion.fadeOut(scrim)
    }

    private fun hideScrimIfNoPanel() {
        if (!pickerOpen && !settingsOpen && !infoPanelVisible) hideScrim()
    }

    /** One outside tap dismisses whichever side panel / readout is showing. */
    private fun dismissAllPanels() {
        when {
            pickerOpen -> dismissPicker()
            settingsOpen -> hideSettingsPanel()
            infoPanelVisible -> hideInfoPanel()
            else -> hideScrim()
        }
    }

    /**
     * Gives the D-pad back to the picker after it has escaped the panel.
     *
     * Called from the window's global focus-change listener (see bindViews), so
     * it runs synchronously inside the focus change and wins the race against a
     * posted requestFocus() from the chrome. The row the viewer was on is the
     * target; with nothing remembered yet - the first frames after the panel
     * opened, before a row has held focus - it is the first row, and when no row
     * has been placed yet the park that showPicker left attached still does it.
     */
    private fun reassertPickerFocus() {
        if (!pickerOpen) return
        val remembered = pickerLastFocus
        // A rebind detaches the view focus was on, and asking that stale view
        // for focus answers false - so the reference is dropped and re-resolved
        // instead of being the reason this guard does nothing (spec 2026-11-14,
        // F2; the main player's copy carries the same note).
        if (
            remembered != null &&
            remembered.isAttachedToWindow &&
            remembered.isShown &&
            remembered.requestFocus()
        ) {
            return
        }
        pickerLastFocus = null
        val list = pickerList
        if (list != null && list.visibility == View.VISIBLE && list.getChildAt(0)?.requestFocus() == true) {
            return
        }
        // The loaded season's chip draws the ring; the strip's own holder does
        // not, so it is asked only once the chip could not take it - and the
        // strip ITSELF is never asked (spec 2026-11-30, F2.1). The bare focus
        // request on the strip that used to be the last resort here put the
        // D-pad on a RecyclerView that draws no ring at all, which is
        // indistinguishable in the field from a chip whose listener never
        // fired; a panel with no chips falls through to the first pill instead,
        // so the fallback's purpose (focus never escapes the panel) survives and
        // only its destination changed.
        val strip = pickerSeasons
        if (strip != null && strip.visibility == View.VISIBLE) {
            if (seasonStripAdapter?.focusSelected(strip) == true && strip.findFocus() != null) {
                return
            }
        }
        // Never null on this engine either: the container always holds the list
        // or the strip, so a press that walked out still lands inside the panel.
        pickerContainer?.let { focusFirstPill(it) }
    }

    /** True when [view] is [parent] itself or sits inside it. */
    private fun isDescendantOf(view: View, parent: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === parent) return true
            current = current.parent as? View
        }
        return false
    }

    /**
     * Closes the picker and hands the D-pad back to the control bar.
     *
     * Clears `settingsOpen` with it: that flag means "a side panel is up",
     * which is what the auto-hide and key rules test, and [pickerOpen] is what
     * says the picker was the panel showing.
     */
    private fun dismissPicker() {
        if (!pickerOpen) return
        pickerOpen = false
        currentPickerMode = null
        // The menu is an overlay on this panel and goes with it, with no focus
        // hand-back (there is no row left to hand it to).
        pickerEpisodeMenu?.dismiss(restoreFocus = false)
        sourceRowMenu?.dismiss(restoreFocus = false)
        pendingSourceSwitchJob?.cancel()
        pendingSourceSwitchJob = null
        pendingSourceSwitchKey = null
        pendingSourceSwitchToken++
        settingsOpen = false
        pickerLastFocus = null
        // The marks belong to a panel that is up: a hidden container delivers no
        // blur to its chips, so the state is cleared here or a re-open would
        // draw a ring on a season nothing is focused on (spec 2026-11-30, F1.1).
        seasonStripAdapter?.setFocusedPosition(null)
        KbViewMotion.slideFadeOut(pickerContainer)
        hideScrimIfNoPanel()
        if (controlsVisible) {
            playPauseButton?.requestFocus()
            keepControlsVisible()
        } else {
            showControls()
        }
        episodePickerRequest++ // nothing in flight may re-render a closed panel
    }

    // --- Episode picker (series only) --------------------------------------
    //
    // The main player's panel on this engine: same container, same list, same
    // focus handling, and the same shared data and row builder (see
    // PlayerEpisodes / PlayerEpisodePicker), so the two engines cannot list a
    // show differently.

    /** The season chip the viewer is on. */
    private var episodePickerSeason: Int? = null

    /** The season [episodePickerEpisodes] belongs to (see PlayerEpisodePicker.rows). */
    private var episodePickerListedSeason: Int? = null

    private var episodePickerSeasons: List<Int> = emptyList()
    private var episodePickerEpisodes: List<ResolvedEpisode> = emptyList()
    private var episodePickerWatched: Set<Int> = emptySet()
    private var episodePickerLoading = false

    /** The episode picker's long-press menu (spec 2026-11-13, F2). */
    private var pickerEpisodeMenu: PickerEpisodeMenu? = null

    /** The row the menu was opened on: where a dismissal hands the D-pad back. */
    private var episodeMenuReturnRow: Int = -1

    /** Every season's aired numbers, for the menu's whole-series label and row. */
    private var episodePickerSeriesNumbers: List<Pair<Int, List<Int>>> = emptyList()

    /** The show's completed (season, episode) pairs, for the same label. */
    private var episodePickerWatchedPairs: Set<Pair<Int, Int>> = emptySet()

    /** Dropped results: a season switch supersedes the fetch it interrupts. */
    private var episodePickerRequest = 0

    /**
     * Opens the season/episode list, on the season playing now, with a loading
     * row so the panel is never empty while the list is fetched.
     */
    private fun showEpisodePicker() {
        if (isLiveContent || !parentType.equals("series", ignoreCase = true)) return
        if (parentId.isBlank()) return
        if (pickerOpen) dismissPicker()
        episodePickerSeason = episodePickerSeason ?: season
        episodePickerLoading = true
        pickerTitle?.text = getString(R.string.search_episodes)
        openPickerPanel(episodePickerItems())
        requestEpisodeSeasons()
    }

    /** Fetches the show's seasons when this session has not seen them yet. */
    private fun requestEpisodeSeasons() {
        if (episodePickerSeasons.isNotEmpty()) {
            loadEpisodeSeason(episodePickerSeason)
            return
        }
        val request = ++episodePickerRequest
        lifecycleScope.launch {
            val seasons = playerEpisodes.seasons(this@MpvPlayerActivity, parentId, parentType, season)
            if (request != episodePickerRequest || !pickerOpen) return@launch
            if (seasons.isEmpty()) {
                episodePickerLoading = false
                dismissPicker()
                showToast(getString(R.string.player_toast_no_episodes))
                return@launch
            }
            episodePickerSeasons = seasons
            val target = episodePickerSeason?.takeIf { it in seasons }
                ?: season?.takeIf { it in seasons }
                ?: seasons.first()
            episodePickerSeason = target
            loadEpisodeSeason(target)
        }
    }

    /** Loads one season's episodes and watched marks, keeping the old rows up meanwhile. */
    private fun loadEpisodeSeason(target: Int?) {
        val wanted = target ?: return
        episodePickerSeason = wanted
        episodePickerLoading = true
        bindEpisodePicker()
        val request = ++episodePickerRequest
        lifecycleScope.launch {
            // The season's own poster rides the same request: superseded by a
            // chip press exactly as the episode list is, and applied only when
            // it answers (see [bindEpisodeSeasonPoster]).
            val poster = PlayerEpisodePicker.seasonPoster(
                this@MpvPlayerActivity,
                parentId,
                parentType,
                wanted
            )
            if (request != episodePickerRequest || !pickerOpen) return@launch
            episodePickerPosterUrl = poster
            bindEpisodeSeasonPoster()
        }
        lifecycleScope.launch {
            val episodes = playerEpisodes.season(this@MpvPlayerActivity, parentId, parentType, wanted)
            // The picker's watched union (spec 2026-11-13): local rows plus
            // the tracker legs, read once per show and reused - never fetched
            // on a press.
            val watched = playerEpisodes.watchedEpisodes(
                this@MpvPlayerActivity,
                parentId,
                parentType,
                wanted
            )
            // The menu's whole-series labels, read beside the season - the same
            // two cached reads the other engine makes, so a show labelled
            // watched on one engine is labelled watched on both.
            val seriesNumbers = playerEpisodes.seriesEpisodeNumbers(
                this@MpvPlayerActivity,
                parentId,
                parentType,
                wanted,
                episodes
            )
            val watchedPairs = playerEpisodes.watchedEpisodePairs(
                this@MpvPlayerActivity,
                parentId,
                parentType
            )
            if (request != episodePickerRequest || !pickerOpen) return@launch
            episodePickerEpisodes = episodes
            episodePickerListedSeason = wanted
            episodePickerWatched = watched
            episodePickerSeriesNumbers = seriesNumbers
            episodePickerWatchedPairs = watchedPairs
            episodePickerLoading = false
            bindEpisodePicker()
            // What is painted right now. A menu press repaints the rows while
            // these legs are in flight, and its answer is newer than this read -
            // the guard below hands that press the last word instead of
            // flashing its ✓ off again.
            val paintedWatched = episodePickerWatched
            val paintedPairs = episodePickerWatchedPairs
            // The tracker legs, once per show (F1) - and read AFTER the rows are
            // up, so a slow tracker (or an offline box) never holds the panel
            // behind its timeout. Painted in place when they land; a cold show
            // therefore ticks its tracker-only episodes a beat after the rows,
            // never on a second season switch.
            val unionWatched = playerEpisodes.watchedEpisodes(
                this@MpvPlayerActivity,
                parentId,
                parentType,
                wanted,
                waitForTrackerLegs = true
            )
            val unionPairs = playerEpisodes.watchedEpisodePairs(
                this@MpvPlayerActivity,
                parentId,
                parentType,
                waitForTrackerLegs = true
            )
            if (request != episodePickerRequest || !pickerOpen) return@launch
            if (episodePickerWatched !== paintedWatched || episodePickerWatchedPairs !== paintedPairs) {
                return@launch
            }
            if (unionWatched == episodePickerWatched && unionPairs == episodePickerWatchedPairs) {
                return@launch
            }
            episodePickerWatched = unionWatched
            episodePickerWatchedPairs = unionPairs
            repaintEpisodePickerRows()
        }
    }

    /** A season chip: switch the list, leaving the previous rows up until it lands. */
    private fun selectEpisodeSeason(target: Int) {
        if (target == episodePickerSeason && !episodePickerLoading) return
        loadEpisodeSeason(target)
    }

    /**
     * Plays [episode] through the handoff an Up Next advance uses, with the
     * episode's OWN (season, episode) pair - the picker must speak Detail's
     * numbering, or a split show's scheme gets remembered wrongly. The countdown
     * is disarmed first so no stale tick chains another launch behind it.
     */
    private fun pickEpisode(episode: ResolvedEpisode) {
        val targetSeason = episodePickerSeason ?: return
        nextUpCountdownHeld = false
        nextUpCountdownRemaining = 0
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        episodePickerRequest++
        dismissPicker()
        launchNextEpisode(
            targetSeason,
            episode.episodeNumber,
            episodeOverview = episode.overview
        )
    }

    /** The current rows, built by the shared builder both engines call. */
    private fun episodePickerItems(): List<PickerItem> = PlayerEpisodePicker.rows(
        selectedSeason = episodePickerSeason,
        listedSeason = episodePickerListedSeason,
        episodes = episodePickerEpisodes,
        watched = episodePickerWatched,
        playingSeason = season,
        playingEpisode = episode,
        loading = episodePickerLoading,
        spoilerFree = AppPreferences.getSpoilerFree(this),
        fallbackImageUrl = itemPoster?.takeIf { it.isNotBlank() } ?: backdropUrl,
        onPick = { picked -> pickEpisode(picked) },
        onEpisodeMenu = { pressed -> openEpisodeMenu(pressed) }
    )

    /**
     * Fills the pinned season strip above the list (F1).
     *
     * The chips come from the shared builder, so the season a chip names is the
     * season [selectEpisodeSeason] loads - and the previous season's rows stay on
     * screen while that load runs, exactly as before.
     */
    private fun bindEpisodeSeasonStrip() {
        val items = PlayerEpisodePicker.seasonStrip(
            seasons = episodePickerSeasons,
            selectedSeason = episodePickerSeason,
            onSeason = { picked -> selectEpisodeSeason(picked) }
        )
        // ONE adapter, updated in place (spec 2026-11-14, F1(d)): see
        // [seasonStripAdapter]. Replacing it here is what erased the D-pad's
        // position in the strip on every rebind.
        val strip = pickerSeasons ?: return
        // The season the D-pad is on, not a yes/no (spec 2026-11-30, F2.4): a
        // rebind has to hand focus back to the chip the viewer was BROWSING,
        // and the old boolean answer always returned the loaded season instead.
        val focusedSeason = seasonStripAdapter?.focusedSeason(strip)
        val existing = seasonStripAdapter
        if (existing == null) {
            seasonStripAdapter = SeasonStripAdapter(items)
            strip.adapter = seasonStripAdapter
        } else {
            existing.submit(items)
        }
        pickerSeasons?.visibility = View.VISIBLE
        // A rebind while the D-pad is in the strip keeps it there, on the chip of
        // the season it was on (spec 2026-11-14 F1(d), corrected 2026-11-30
        // F2.4): [SeasonStripAdapter.submit] detaches every chip, so the D-pad
        // has to be asked for again - and it is the browsed season that gets it.
        if (focusedSeason != null) {
            pickerSeasons?.post { seasonStripAdapter?.focusSeason(focusedSeason, strip) }
        }
        bindEpisodeSeasonPoster()
    }

    /**
     * Draws the selected season's poster at the head of the panel (F3).
     *
     * A blank URL is a season with no poster of its own - fanart has none and
     * TMDB has none - and the slot then disappears rather than borrowing the
     * show's poster. While a NEW season is loading its art, the URL still holds
     * the previous season's, so the panel never flashes empty.
     */
    private fun bindEpisodeSeasonPoster() {
        val view = pickerSeasonPoster ?: return
        // THE DETAIL SEASON POSTER'S SIZE (spec 2026-11-17, F1). The layout's
        // 84dp is the television's; a phone narrows it to 72dp, which XML
        // cannot ask because the form factor is a runtime answer. Applied here
        // rather than at findViewById so the poster cannot be bound at one size
        // and measured at another.
        val posterWidth = PlayerEpisodePicker.seasonPosterWidthPx(this)
        if (view.layoutParams.width != posterWidth) {
            view.layoutParams = view.layoutParams.apply { width = posterWidth }
        }
        val url = episodePickerPosterUrl
        if (url.isNullOrBlank()) {
            view.visibility = View.GONE
            view.setImageDrawable(null)
        } else {
            view.visibility = View.VISIBLE
            view.load(url)
        }
    }

    /** Re-paints the open episode panel, parked on the playing episode. */
    private fun bindEpisodePicker() {
        if (!pickerOpen) return
        // A rebind replaces the rows the menu was opened on: an open menu
        // belongs to the rows it was drawn over, so it closes with them.
        pickerEpisodeMenu?.dismiss(restoreFocus = false)
        val items = episodePickerItems()
        pickerTitle?.text = getString(R.string.search_episodes)
        bindEpisodeSeasonStrip()
        pickerList?.adapter = PickerAdapter(items)
        pickerLastFocus = null
        val currentAt = episodeCurrentRowIndex()
        if (currentAt >= 0) pickerList?.scrollToPosition(currentAt)
        // Park on the panel, not on the list (spec 2026-11-30, F2.4): a rebind
        // while the D-pad is on a season chip left the list unfocused and this
        // posted a park that could yank focus out of the strip.
        if (pickerContainer?.findFocus() == null) pickerList?.post { parkPickerFocus() }
    }

    /**
     * Repaints the rows in place, for a change to a row's own marks.
     *
     * The watched union can land after the panel has painted, and a menu press
     * repaints the row it touched. Neither is a new list, so neither goes
     * through [bindEpisodePicker]: replacing the adapter would reset the scroll
     * to the playing episode and drop the D-pad focus the menu just handed back.
     */
    private fun repaintEpisodePickerRows() {
        if (!pickerOpen) return
        (pickerList?.adapter as? PickerAdapter)?.submit(episodePickerItems())
    }

    /** The row index of the playing episode in the current list, or -1. */
    private fun episodeCurrentRowIndex(): Int {
        val listed = episodePickerListedSeason ?: return -1
        val playing = episode ?: return -1
        if (season != listed) return -1
        val at = episodePickerEpisodes.indexOfFirst { it.episodeNumber == playing }
        // No offset: the season rows left the list (F1), so the playing episode's
        // row IS its index in this season.
        return at
    }

    /**
     * The episode menu, on the row that was long-pressed (spec 2026-11-13, F2).
     *
     * The other engine's menu: same rules object, same labels, same shared
     * writer. Opening it never pauses, stops or restarts playback - it is an
     * overlay on the open panel.
     */
    private fun openEpisodeMenu(pressed: ResolvedEpisode) {
        if (!pickerOpen) return
        val listed = episodePickerListedSeason ?: return
        val airedNumbers = listedAiredEpisodeNumbers()
        val isPlaying = listed == season && pressed.episodeNumber == episode
        val rows = PickerEpisodeMenuRules.rows(
            episode = pressed.episodeNumber,
            isEpisodeWatched = pressed.episodeNumber in episodePickerWatched,
            isSeasonWatched =
                airedNumbers.isNotEmpty() &&
                    airedNumbers.all { number -> number in episodePickerWatched },
            isWholeSeriesWatched =
                episodePickerSeriesNumbers.isNotEmpty() &&
                    episodePickerSeriesNumbers.all { (seriesSeason, numbers) ->
                        numbers.all { seriesEpisode ->
                            (seriesSeason to seriesEpisode) in episodePickerWatchedPairs
                        }
                    },
            isPlaying = isPlaying,
            labels = com.kennyb1201.kbstream.ui.components.PosterMenuText.pickerEpisodeLabels()
        )
        // The chosen order's numbers on the title, the numbers the row prints:
        // the ACTIONS stay on TMDB's (pressed.episodeNumber), because that is
        // what a watched mark is keyed on.
        val label = PlayerEpisodePicker.episodeLabel(
            pressed.shownSeason(listed),
            pressed.shownEpisode(listed)
        )
        val title = pressed.name
            ?.takeIf { it.isNotBlank() }
            ?.let { name -> "$label \u00b7 $name" }
            ?: label
        episodeMenuReturnRow =
            episodePickerEpisodes.indexOfFirst { it.episodeNumber == pressed.episodeNumber }
        val menu = pickerEpisodeMenu
            ?: PickerEpisodeMenu(this) { restoreEpisodePickerFocus() }
                .also { pickerEpisodeMenu = it }
        menu.show(
            title = title,
            subtitle = null,
            actions = rows.map { row ->
                PosterContextAction(
                    label = row.label,
                    description = row.description
                ) {
                    applyEpisodeMenuRow(row, pressed)
                }
            }
        )
    }

    /** The listed season's aired numbers - the scope the season row acts on. */
    private fun listedAiredEpisodeNumbers(): List<Int> =
        episodePickerEpisodes
            .filterNot { candidate -> isEpisodeUnavailable(candidate.airDate) }
            .map { candidate -> candidate.episodeNumber }

    /** Runs one menu row through the shared watch writer, then repaints the rows. */
    private fun applyEpisodeMenuRow(row: PickerEpisodeMenuRow, pressed: ResolvedEpisode) {
        val listed = episodePickerListedSeason ?: return
        val target = PickerEpisodeMenuTarget(
            parentId = parentId,
            parentType = parentType,
            showName = itemName,
            posterUrl = itemPoster?.takeIf { it.isNotBlank() } ?: backdropUrl,
            tmdbId = null,
            season = listed,
            pressedEpisode = pressed.episodeNumber,
            seasonEpisodeNumbers = listedAiredEpisodeNumbers(),
            seriesEpisodeNumbers = episodePickerSeriesNumbers,
            playingSeason = season,
            playingEpisode = episode,
            seasonStreamIds = episodePickerEpisodes.associate { candidate ->
                candidate.episodeNumber to candidate.streamId
            }
        )
        // Repaint NOW: the writer's return waits for the four trackers, and the
        // checkmark belongs on the press. The same rule decides this paint and
        // the write (see PickerEpisodeMarks.preview).
        val preview = PickerEpisodeMenuRules.preview(
            row,
            target,
            episodePickerWatched,
            episodePickerWatchedPairs
        )
        episodePickerWatched = preview.seasonWatched
        episodePickerWatchedPairs = preview.watchedPairs
        repaintEpisodePickerRows()
        restoreEpisodePickerFocus()
        lifecycleScope.launch {
            // This engine has no session-level TMDB id of its own; the shared
            // resolver is the one every other mpv path uses.
            val tmdbId = runCatching {
                PlaybackHistoryIds.resolveTmdbId(
                    this@MpvPlayerActivity,
                    parentId,
                    parentType
                )
            }.getOrNull()
            PickerEpisodeMarks.apply(
                this@MpvPlayerActivity,
                playerEpisodes,
                row,
                target.copy(tmdbId = tmdbId)
            )
            refreshEpisodePickerWatched(restoreToEpisode = pressed.episodeNumber)
        }
    }

    /**
     * Re-reads the season's checkmarks after a menu press and parks the D-pad
     * back on the row the menu came from. Playback is untouched throughout.
     */
    private fun refreshEpisodePickerWatched(restoreToEpisode: Int) {
        if (!pickerOpen) return
        val listed = episodePickerListedSeason ?: return
        val request = ++episodePickerRequest
        lifecycleScope.launch {
            val watched = playerEpisodes.watchedEpisodes(
                this@MpvPlayerActivity,
                parentId,
                parentType,
                listed
            )
            val pairs = playerEpisodes.watchedEpisodePairs(
                this@MpvPlayerActivity,
                parentId,
                parentType
            )
            if (request != episodePickerRequest || !pickerOpen) return@launch
            episodePickerWatched = watched
            episodePickerWatchedPairs = pairs
            episodeMenuReturnRow =
                episodePickerEpisodes.indexOfFirst { it.episodeNumber == restoreToEpisode }
            // In place: the rows are the ones the press was made on, and only
            // their ✓ changed - a fresh adapter would drop the hand-back.
            repaintEpisodePickerRows()
            restoreEpisodePickerFocus()
        }
    }

    /**
     * Puts the D-pad back on the row the menu was opened on - Detail's
     * hand-back, on the RecyclerView row instead of a Compose focus requester.
     */
    private fun restoreEpisodePickerFocus() {
        if (!pickerOpen) return
        val position = episodeMenuReturnRow
        if (position < 0) return
        val list = pickerList ?: return
        val row = list.layoutManager?.findViewByPosition(position)
        if (row != null) {
            row.requestFocus()
            return
        }
        list.scrollToPosition(position)
        list.post {
            if (!pickerOpen) return@post
            list.layoutManager?.findViewByPosition(position)?.requestFocus()
                ?: pickerContainer?.let { container -> focusFirstPill(container) }
        }
    }

    /**
     * Re-opens mpv on another stream from the same list, at the playhead.
     *
     * This is the main player's source switch done with mpv's own load: the
     * activity, the history row and the scrobble stream are the ones already
     * open, so nothing downstream notices the picture came from somewhere else.
     * The end-of-episode latches are reset because this is a fresh load -
     * whatever plays next gets its own Up Next card and its own credits panel,
     * and the position travels with the switch instead of restarting the file.
     */
    // --- External subtitles, the other half of the SUBTITLES picker -------
    //
    // The same two entry points the main player's picker has, driving mpv's
    // `sub-add` instead of a sidecar renderer. Everything mpv is handed is a
    // file path in the app cache, so neither the device picker's content:// URI
    // nor a downloaded subtitle depends on a protocol libmpv may not ship.

    /** Opens the device's file picker on the subtitle types it can deliver. */
    private fun launchExternalSubtitlePicker() {
        if (isTrailerSession) return
        if (isLiveContent || activeKidsMaxAge() != null) return
        runCatching {
            externalSubtitlePicker.launch(subtitleMimeTypes)
        }.onFailure {
            Log.w(TAG, "no document picker for subtitles here", it)
            showToast(getString(R.string.player_toast_no_file_picker_short))
        }
    }

    /** There is only ever one external subtitle at a time, as in ExoPlayer. */
    private fun clearExternalSubtitle() {
        externalSubtitleUri = null
        externalSubtitleName = null
        activeSubtitleRowKey = null
    }

    /**
     * Identity of the video the remembered subtitle belongs to. Shows key on
     * show + season + episode (a sidecar file is authored for one episode);
     * everything else falls back to the history item id. The same shape the
     * main player uses, so a subtitle attached there is restored here too.
     */
    private fun subtitleMemoryKey(): String? =
        PlayerTrackMemory.keyFor(
            parentId = parentId,
            mediaId = historyId,
            season = season,
            episode = episode,
            isSeries = parentType.equals("series", ignoreCase = true)
        )

    /**
     * Brings back the subtitle attached to THIS video last time - the main
     * player does the same on open, and without it a sidecar attached under
     * ExoPlayer vanished the moment the session fell over to this engine.
     * Called once the file is open ([onFileLoaded]), the first moment mpv can
     * accept a `sub-add`.
     *
     * OFF wins over the memory, and this is the only place that can enforce it:
     * [applyRememberedTracks] runs first and clears subtitles, then this runs
     * and re-selects the remembered sidecar, so a viewer who picked OFF for the
     * show and had a sidecar attached earlier got the subtitle back on every
     * reopen. The check runs before the restored latch, so turning subtitles
     * back on in the same session still restores it. [chooseSubtitlesOff] is the
     * second half: the OFF pick also erases the sidecar memory it would come
     * back from, so a later session that clears OFF does not resurrect it.
     */
    private fun restoreRememberedSubtitle() {
        if (subtitleMemoryRestored) return
        if (isLiveContent) return
        if (subtitlesOff) return
        subtitleMemoryRestored = true
        if (externalSubtitleUri != null) return
        val remembered = PlayerTrackMemory.rememberedSubtitle(this, subtitleMemoryKey())
            ?: return
        runCatching { Uri.parse(remembered.uri) }.getOrNull()?.let { uri ->
            attachExternalSubtitle(uri, announce = false)
        }
    }

    /**
     * Copies the picked document into the cache and hands it to mpv.
     *
     * A copy rather than the URI itself: mpv resolves plain paths, and a URI
     * whose permission grant dies with this activity would leave the subtitle
     * unreadable part-way through an episode.
     */
    private fun attachExternalSubtitle(
        uri: Uri,
        announce: Boolean = true,
        displayName: String? = null,
        rowKey: String? = null
    ) {
        // No sidecar attaches to a trailer, from any route (2026-12-07).
        if (isTrailerSession) return
        if (isLiveContent) return
        val resolvedDisplayName = displayName ?: pendingSubtitleDisplayName
        val resolvedRowKey = rowKey ?: pendingSubtitleRowKey
        pendingSubtitleDisplayName = null
        pendingSubtitleRowKey = null
        if (announce) {
            subtitleChoiceSerial++
            showToast(getString(R.string.player_toast_loading_subtitle))
        }
        val launchSerial = subtitleChoiceSerial
        val startedOff = subtitlesOff
        lifecycleScope.launch {
            val copied = runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    // Keyed by the document URI, not the clock: picking the same
                    // sidecar twice must reuse one file rather than leave the
                    // first behind (see DiskSweep). The extension comes from the
                    // display name so mpv still sniffs the right format.
                    val extension = displayNameFor(uri)
                        .substringAfterLast('.', missingDelimiterValue = "")
                        .lowercase()
                        .let { if (it in DiskSweep.SUBTITLE_EXTENSIONS) it else "srt" }
                    val cached = DiskSweep.existingSubtitleFile(
                        this@MpvPlayerActivity,
                        uri.toString(),
                        extension
                    )
                    cached ?: run {
                        val stream = contentResolver.openInputStream(uri)
                            ?: return@withContext null
                        val bytes = stream.use { input ->
                            SubtitlePayload.readBounded(input, MAX_ADDON_SUBTITLE_BYTES)
                        } ?: return@withContext null
                        val text = SubtitlePayload.decodeText(bytes)
                        DiskSweep.writeSubtitleBytesAtomically(
                            this@MpvPlayerActivity,
                            uri.toString(),
                            extension,
                            text.toByteArray(Charsets.UTF_8)
                        ) ?: return@withContext null
                    }
                }
            }.getOrNull()
            if (copied == null) {
                if (announce) showToast(getString(R.string.player_toast_subtitle_read_failed), 4_000L)
                return@launch
            }
            // OFF (or another pick) while the copy was in flight wins: never
            // attach the old file after the viewer refused subtitles.
            if (launchSerial != subtitleChoiceSerial || (!startedOff && subtitlesOff)) {
                return@launch
            }
            if (subtitlesOff) {
                subtitlesOff = false
                persistTitlePreferences()
            }
            externalSubtitleUri = uri
            activeSubtitleRowKey = resolvedRowKey
            // The user's own file name, not the cache file's: the panel note
            // is the only place this is shown, and the cache name is a hash now.
            externalSubtitleName = resolvedDisplayName ?: displayNameFor(uri)
            surface?.addExternalSubtitle(Uri.fromFile(copied).toString())
            // Remembered per video, so reopening this episode re-attaches it
            // without a second pick. Profile-scoped and device-local, exactly
            // as the main player records it.
            PlayerTrackMemory.rememberSubtitle(
                context = this@MpvPlayerActivity,
                key = subtitleMemoryKey(),
                uri = uri.toString()
            )
            if (announce) showToast(getString(R.string.player_toast_subtitle_loaded, displayNameFor(uri)), 4_000L)
            refreshSettings()
        }
    }

    /**
     * One addon subtitle row: the language first, then the addon's own label.
     * Mirrors how the main player names the track it merges in.
     */
    private fun addonSubtitleLabel(offer: SubtitleEntry): String {
        val lang = trackLanguageName(this, offer.lang)
        // The label already carries the kind the offer's URL names, when the
        // offer's own label named none (see [addonSubtitleRowLabel]) - so a row
        // here reads "English \u00b7 English \u00b7 SDH" rather than three rows
        // that all read "English".
        val label = addonSubtitleRowLabel(offer)
        return listOfNotNull(lang, label).distinct().joinToString(" \u00b7 ")
            .ifBlank { getString(R.string.player_addon_subtitle) }
    }

    /**
     * Downloads an addon subtitle offer and attaches it, through the same path
     * a picked file takes (cache copy, mpv `sub-add`, remembered per video).
     *
     * A download that is not actually a subtitle - a truncated file, a
     * plain-text limit notice, binary junk - used to be handed to mpv anyway
     * and to draw nothing, exactly the silent no-cues failure the online pick
     * and the auto-fetch already refuse (see
     * [SubtitleSearchHelper.isUsableSubtitleBody]). mpv renders ASS itself, so
     * an ASS body always counts here.
     */
    private fun downloadAddonSubtitle(offer: SubtitleEntry) {
        if (isTrailerSession) return
        if (isLiveContent) return
        subtitleChoiceSerial++
        val launchSerial = subtitleChoiceSerial
        val url = offer.url
        if (url.isBlank()) return
        lifecycleScope.launch {
            val cached = addonSubtitleDownloads[url] ?: withContext(Dispatchers.IO) {
                AddonSubtitleSource.download(this@MpvPlayerActivity, url)
            }?.also { addonSubtitleDownloads[url] = it }
            if (cached == null) {
                showToast(getString(R.string.player_toast_subtitle_download_failed), 4_000L)
                return@launch
            }
            val body = readAddonSubtitleBody(cached)
            if (body == null ||
                !SubtitleSearchHelper.isUsableSubtitleBody(body, assRenderable = true)
            ) {
                showToast(
                    getString(R.string.player_toast_subtitle_unusable),
                    4_000L
                )
                return@launch
            }
            if (launchSerial != subtitleChoiceSerial) return@launch
            pendingSubtitleDisplayName = addonSubtitleLabel(offer)
            pendingSubtitleRowKey = addonSubtitleRowKey(offer.url)
            attachExternalSubtitle(cached)
        }
    }

    /**
     * Reads the whole downloaded addon subtitle back as text for validation,
     * bounded by [MAX_ADDON_SUBTITLE_BYTES]. Null when it cannot be read.
     */
    private suspend fun readAddonSubtitleBody(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val stream = contentResolver.openInputStream(uri)
                ?: return@runCatchingCancellable null
            stream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_ADDON_SUBTITLE_BYTES) return@runCatchingCancellable null
                    out.write(buffer, 0, read)
                }
                SubtitlePayload.decodeText(out.toByteArray())
            }
        }.getOrNull()
    }

    /**
     * Fetches the addon-published subtitles for this video in the background,
     * so the SUBTITLE picker can offer them next to the embedded tracks and
     * the file/online paths. The main player merges the same offers as sidecar
     * tracks; here each is downloaded on tap (see [downloadAddonSubtitle]).
     *
     * The id asked about is the session's own episode id - the video the stream
     * was resolved with - through the shared [addonSubtitleVideoId], so this
     * engine and the native one cannot end up asking about different files.
     */
    private fun loadAddonSubtitleOffers() {
        if (isLiveContent) return
        // A trailer has no addon subtitles either (2026-12-07): no offers, no
        // download, no row.
        if (isTrailerSession) return
        // E6: subtitle mode OFF issues zero subtitle-addon requests.
        if (SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(this)) ==
            SubtitleModeRules.OFF
        ) {
            return
        }
        val contentType = if (parentType == "series") "series" else "movie"
        addonSubtitleFetchJob = lifecycleScope.launch {
            // A session with no episode id of its own - a deep link, an older
            // handoff - has to name the show the way the listing names it: by
            // the root TMDB verified, not the flavor its route was opened with
            // (see addonSubtitleRootId). Only that case pays the resolve; a
            // session carrying its own id is the video, and a film answers by
            // its own id.
            val rootId = if (parentType == "series" && episodeStreamId?.trim().isNullOrEmpty()) {
                addonSubtitleRootId(
                    context = this@MpvPlayerActivity,
                    parentId = parentId,
                    parentType = parentType,
                    tmdbId = tmdbId(),
                    repository = tmdbRepository
                )
            } else {
                null
            }
            val videoId = addonSubtitleVideoId(
                context = this@MpvPlayerActivity,
                parentId = parentId,
                parentType = parentType,
                sessionStreamId = episodeStreamId,
                season = season,
                episode = episode,
                rootId = rootId
            ) ?: return@launch
            val lang = LanguageMatch.canonical(
                PlayerTitlePrefs.get(this@MpvPlayerActivity, titleKey)?.subtitleLang
            ).orEmpty().ifBlank { AppPreferences.getPreferredSubtitleLanguage(this@MpvPlayerActivity) }
            val discovered = withContext(Dispatchers.IO) {
                AddonSubtitleSource.discoverDetailed(
                    videoId = videoId,
                    contentType = contentType,
                    addonManager = addonManager,
                    repository = addonRepository,
                    context = this@MpvPlayerActivity,
                    preferredLanguage = lang
                )
            }
            addonSubtitleOffers = discovered.offers
            addonSubtitleFailures = discovered.failures
            if (discovered.allFailed) {
                val note = addonDiscoveryFailureNote(discovered.failures)
                if (note != null) {
                    showToast(
                        getString(R.string.player_toast_subtitles_unavailable) + ": " + note,
                        4_000L
                    )
                }
            }
            // Offers/failures that land while the picker is open repaint its rows.
            if (pickerOpen && currentPickerMode == PickerMode.SUBTITLE &&
                (discovered.offers.isNotEmpty() || discovered.failures.isNotEmpty())
            ) {
                showPicker(PickerMode.SUBTITLE)
            }
        }
    }

    /** F1: four distinct painted states for key/quota/server/empty. */
    private fun subtitleSearchFailureMessage(outcome: SubtitleSearchOutcome.Failed): String {
        val base = when (outcome.kind) {
            SubtitleSearchFailureKind.API_KEY ->
                getString(R.string.player_toast_need_opensubtitles_key)
            SubtitleSearchFailureKind.QUOTA ->
                getString(R.string.player_toast_subtitles_unavailable)
            SubtitleSearchFailureKind.SERVER ->
                getString(R.string.player_toast_subtitle_download_failed)
        }
        return if (outcome.kind == SubtitleSearchFailureKind.API_KEY) base
        else "$base: ${outcome.reason}"
    }

    /**
     * Queries OpenSubtitles for the playing item, then re-opens the subtitle
     * picker with the hits as rows - the main player's own search, over mpv.
     */
    private fun startOnlineSubtitleSearch() {
        if (isTrailerSession) return
        if (isLiveContent || activeKidsMaxAge() != null) return
        if (onlineSubLoading) return
        if (AppPreferences.getOpensubtitlesApiKey(this).isBlank()) {
            showToast(getString(R.string.player_toast_need_opensubtitles_key), 4_000L)
            return
        }
        if (itemName.isBlank()) {
            showToast(getString(R.string.player_toast_no_title_to_search))
            return
        }
        onlineSubLoading = true
        val searchSerial = ++onlineSearchSerial
        showToast(getString(R.string.player_toast_searching_subtitles))
        val searchIdentity = subtitleSearchIdentity(
            title = itemName,
            season = season,
            episode = episode,
            parentId = parentId,
            parentType = parentType,
            panel = panelData
        )
        // Per-title remembered subtitle language wins over the global setting.
        val lang = LanguageMatch.canonical(
            PlayerTitlePrefs.get(this, titleKey)?.subtitleLang
        ).orEmpty().ifBlank { AppPreferences.getPreferredSubtitleLanguage(this) }
        lifecycleScope.launch {
            val outcome = SubtitleSearchHelper.search(
                this@MpvPlayerActivity,
                searchIdentity,
                lang,
                withOutcome = true
            )
            if (searchSerial != onlineSearchSerial) return@launch
            onlineSubLoading = false
            when (outcome) {
                is SubtitleSearchOutcome.Results -> {
                    onlineSubResults = outcome.results
                    showPicker(PickerMode.SUBTITLE)
                }

                SubtitleSearchOutcome.Empty -> {
                    onlineSubResults = emptyList()
                    showToast(getString(R.string.player_toast_no_subtitles))
                }

                is SubtitleSearchOutcome.Failed -> {
                    onlineSubResults = emptyList()
                    showToast(subtitleSearchFailureMessage(outcome), 4_000L)
                }
            }
        }
    }

    /**
     * Downloads the picked hit into cache and hands it to mpv.
     *
     * The failure sentence comes ready-made from the helper: an exhausted daily
     * quota, a rejected API key and an unreachable server need different
     * answers, and this used to say "Subtitle download failed" for all three.
     */
    private fun downloadOnlineSubtitle(hit: SubtitleSearchResult) {
        if (isTrailerSession) return
        if (isLiveContent || activeKidsMaxAge() != null) return
        subtitleChoiceSerial++
        val launchSerial = subtitleChoiceSerial
        showToast(getString(R.string.player_toast_loading_subtitle))
        lifecycleScope.launch {
            when (val result = SubtitleSearchHelper.download(this@MpvPlayerActivity, hit)) {
                is SubtitleDownload.Failed -> showToast(result.reason, 4_000L)

                is SubtitleDownload.Ready -> {
                    // A 200 that is not a subtitle used to reach mpv anyway and
                    // then announce "Subtitle loaded" - a success message for a
                    // track that never drew. Refuse it out loud instead. mpv
                    // renders ASS itself, so an ASS body is always usable here.
                    if (!SubtitleSearchHelper.isUsableSubtitleBody(
                            result.body,
                            assRenderable = true
                        )
                    ) {
                        showToast(
                            getString(R.string.player_toast_subtitle_unusable),
                            4_000L
                        )
                        return@launch
                    }
                    if (launchSerial != subtitleChoiceSerial) return@launch
                    val uri = SubtitleSearchHelper.toCacheUri(this@MpvPlayerActivity, hit, result.body)
                    applyDownloadedSubtitle(hit, uri)
                    showToast(getString(R.string.player_toast_subtitle_loaded, hit.fileName), 4_000L)
                }
            }
        }
    }

    /** Hands a hand-picked online result to mpv and remembers it for this video. */
    private fun applyDownloadedSubtitle(hit: SubtitleSearchResult, uri: Uri) {
        applyDownloadedSubtitle(
            hit.fileName,
            uri,
            rowKey = onlineSubtitleRowKey(hit.fileId, hit.fileName)
        )
    }

    /**
     * The same attach, for a track whose pick is no longer in hand - a
     * prefetched file, which the PREVIOUS episode's session chose (see
     * [SubtitlePrefetch]). The name is all the pick was used for.
     */
    private fun applyDownloadedSubtitle(fileName: String, uri: Uri, rowKey: String? = null) {
        if (subtitlesOff) {
            subtitlesOff = false
            persistTitlePreferences()
        }
        externalSubtitleUri = uri
        activeSubtitleRowKey = rowKey
        externalSubtitleName = fileName
        surface?.addExternalSubtitle(uri.toString())
        PlayerTrackMemory.rememberSubtitle(
            context = this@MpvPlayerActivity,
            key = subtitleMemoryKey(),
            uri = uri.toString()
        )
        refreshSettings()
    }

    /**
     * Pulls a subtitle from OpenSubtitles when the file carries none the
     * preferred language can use - the MPV half of the main player's
     * auto-fetch (see [NativePlayerActivity.maybeAutoFetchSubtitle]).
     *
     * Runs once per session, off the file-loaded callback, and only when the
     * viewer asked for a subtitle language, set an OpenSubtitles key, left
     * auto-fetch on, and mpv selected no track in that language. The downloaded
     * file is handed to mpv the same way a hand-picked hit is (see
     * [applyDownloadedSubtitle]), so it renders and is remembered identically.
     */
    /**
     * Asks for the next episode's subtitle now, so its own session's auto-fetch
     * starts with the file on disk instead of paying for the search and the
     * download at playback start (see [SubtitlePrefetch]).
     *
     * Gated on this session's auto-fetch having RUN at all, which is what
     * establishes that the viewer wants fetched subtitles for this show
     * (auto-fetch on, a preferred language, an OpenSubtitles key) and that this
     * episode carried no usable track of its own. Without that gate every
     * series with embedded subtitles would have a subtitle downloaded and cached
     * for every episode that nobody is ever going to attach. Best-effort: a
     * failure just leaves the auto-fetch to do exactly what it did before.
     */
    private fun prefetchNextEpisodeSubtitle(nextSeason: Int, nextEpisode: Int) {
        if (subtitlePrefetchStarted || !autoSubtitleFetchTried || !autoSubtitleFetchAttached) return
        if (isLiveContent) return
        val queryTitle = itemName
        if (queryTitle.isBlank()) return
        // Per-title remembered subtitle language wins over the global setting.
        val lang = LanguageMatch.canonical(
            PlayerTitlePrefs.get(this, titleKey)?.subtitleLang
        ).orEmpty().ifBlank { AppPreferences.getPreferredSubtitleLanguage(this) }
        if (lang.isBlank()) return
        val searchIdentity = subtitleSearchIdentity(
            title = queryTitle,
            season = nextSeason,
            episode = nextEpisode,
            parentId = parentId,
            parentType = parentType,
            panel = panelData
        )
        val expectedFps = lastContentFps
        val expectedRelease = currentSourceLabel
        subtitlePrefetchStarted = true
        lifecycleScope.launch {
            SubtitlePrefetch.prefetchFor(
                this@MpvPlayerActivity,
                searchIdentity,
                lang,
                expectedFps = expectedFps,
                expectedRelease = expectedRelease
            )
        }
    }

    private fun maybeAutoFetchSubtitle() {
        // A trailer fetches nothing (2026-12-07): the query used to be the
        // literal word "Trailer", which is where the wrong subtitles came from.
        if (isTrailerSession) return
        if (isLiveContent) return
        if (autoSubtitleFetchTried || autoSubtitleFetchInFlight) return
        if (subtitlesOff) return
        // Only the language mode fetches: Forced wants foreign-dialogue cues,
        // not a full translation, and Off wants nothing.
        if (SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(this)) !=
            SubtitleModeRules.ON
        ) {
            return
        }
        if (!AppPreferences.getAutoFetchSubtitles(this)) return
        if (AppPreferences.getOpensubtitlesApiKey(this).isBlank()) return
        val queryTitle = itemName
        if (queryTitle.isBlank()) return
        if (externalSubtitleUri != null) return
        // A remembered sidecar for this video is still being restored when this
        // runs (its copy is in flight), so fetching over it would replace the
        // viewer's own earlier choice.
        if (PlayerTrackMemory.rememberedSubtitle(this, subtitleMemoryKey()) != null) return
        // Per-title remembered subtitle language wins over the global setting (B2).
        val lang = LanguageMatch.canonical(
            PlayerTitlePrefs.get(this, titleKey)?.subtitleLang
        ).orEmpty().ifBlank { AppPreferences.getPreferredSubtitleLanguage(this) }
        if (lang.isBlank()) return
        // mpv already selected a preferred-language track (its `slang` option),
        // so there is nothing to fetch.
        if (surface?.subtitlesOn() == true) return
        autoSubtitleFetchTried = true
        autoSubtitleFetchInFlight = true
        val launchSubtitleChoice = subtitleChoiceSerial
        val searchIdentity = subtitleSearchIdentity(
            title = queryTitle,
            season = season,
            episode = episode,
            parentId = parentId,
            parentType = parentType,
            panel = panelData
        )
        val expectedFps = lastContentFps
        val expectedRelease = currentSourceLabel
        lifecycleScope.launch {
            try {
                // B4: let addon subtitle discovery answer (offers or honest
                // none) before spending an OpenSubtitles search. A matching
                // addon offer attaches with zero OpenSubtitles requests; a
                // timeout proceeds after the stated bound instead of waiting
                // forever.
                withTimeoutOrNull(AddonSubtitleSource.DISCOVERY_WAIT_BOUND_MS) {
                    addonSubtitleFetchJob?.join()
                }
                if (attachBestAddonOffer(lang, launchSubtitleChoice)) {
                    autoSubtitleFetchAttached = true
                    return@launch
                }
                // Fetched while the PREVIOUS episode's credits rolled: the
                // search and the download are already done, so attach what is
                // on disk and never touch the network.
                SubtitlePrefetch.get(
                    this@MpvPlayerActivity,
                    searchIdentity,
                    lang
                )?.let { hit ->
                    if (!autoFetchIntentStillWanted(launchSubtitleChoice, lang)) return@launch
                    Log.i(TAG, "auto subtitle fetch: using prefetched ${hit.fileName}")
                    applyDownloadedSubtitle(hit.fileName, hit.uri)
                    autoSubtitleFetchAttached = true
                    showToast(getString(R.string.player_toast_subtitles_named, hit.fileName.take(48)))
                    return@launch
                }
                val outcome = SubtitleSearchHelper.search(
                    this@MpvPlayerActivity,
                    searchIdentity,
                    lang,
                    withOutcome = true
                )
                val results = when (outcome) {
                    is SubtitleSearchOutcome.Results -> outcome.results
                    SubtitleSearchOutcome.Empty -> return@launch
                    is SubtitleSearchOutcome.Failed -> {
                        Log.w(TAG, "auto subtitle fetch failed: ${outcome.reason}")
                        showToast(subtitleSearchFailureMessage(outcome), 4_000L)
                        return@launch
                    }
                }
                val pick = AutoSubtitleRules.pick(
                    results,
                    lang,
                    expectedFps = expectedFps,
                    expectedRelease = expectedRelease,
                    hearingPreference = AppPreferences.getHearingPreference(
                        this@MpvPlayerActivity
                    )
                ) ?: run {
                    showToast(
                        getString(R.string.player_toast_subtitles_unavailable),
                        4_000L
                    )
                    return@launch
                }
                when (val result = SubtitleSearchHelper.download(this@MpvPlayerActivity, pick)) {
                    is SubtitleDownload.Failed -> {
                        Log.w(
                            TAG,
                            "auto subtitle fetch came up empty: ${result.reason}"
                        )
                        showToast(result.reason, 4_000L)
                    }

                    is SubtitleDownload.Ready -> {
                        // Same rule as the manual picker: a 200 that parses to
                        // nothing is not a subtitle, so it must neither be
                        // attached nor announced as one.
                        if (!SubtitleSearchHelper.isUsableSubtitleBody(
                                result.body,
                                assRenderable = true
                            )
                        ) {
                            Log.w(
                                TAG,
                                "auto subtitle fetch: download parsed to 0 cues, ignoring"
                            )
                            return@launch
                        }
                        // B3: a manual pick, OFF, or an addon track that
                        // arrived during the search wins; drop the stale
                        // OpenSubtitles result before attaching or remembering.
                        if (!autoFetchIntentStillWanted(launchSubtitleChoice, lang)) return@launch
                        val uri = SubtitleSearchHelper.toCacheUri(
                            this@MpvPlayerActivity,
                            pick,
                            result.body
                        )
                        applyDownloadedSubtitle(pick.fileName, uri)
                        autoSubtitleFetchAttached = true
                        showToast(getString(R.string.player_toast_subtitles_named, pick.fileName.take(48)))
                    }
                }
            } finally {
                autoSubtitleFetchInFlight = false
            }
        }
    }

    /**
     * Re-checks viewer intent at auto-fetch completion: a manual pick, OFF,
     * external file, or addon track that arrived while the search ran wins; the
     * stale fetched result is dropped before it can attach or be remembered.
     */
    private fun autoFetchIntentStillWanted(launchSerial: Int, lang: String?): Boolean {
        if (launchSerial != subtitleChoiceSerial) return false
        if (subtitlesOff) return false
        if (externalSubtitleUri != null) return false
        if (SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(this)) !=
            SubtitleModeRules.ON
        ) {
            return false
        }
        // An addon track that arrived while the search was running wins.
        if (lang != null && addonSubtitleOffers.any {
                addonSubtitleMatchesLanguage(it.lang, lang)
            }
        ) {
            return false
        }
        if (surface?.subtitlesOn() == true) return false
        return true
    }

    /**
     * Downloads and applies the best preferred-language addon offer before
     * OpenSubtitles is ever asked. Returns true when an addon track attached.
     */
    private suspend fun attachBestAddonOffer(lang: String, launchSerial: Int): Boolean {
        val hearingPreference = AppPreferences.getHearingPreference(this)
        val candidates = if (hearingPreference == "prefer_regular") {
            AutoSubtitleRules.rankAddonOffers(addonSubtitleOffers, lang)
        } else {
            AutoSubtitleRules.rankAddonOffers(addonSubtitleOffers, lang, hearingPreference)
        }
        for (offer in candidates) {
            val url = offer.url
            if (url.isBlank()) continue
            // E6: a cleartext/LAN/private offer is never silently eager-fetched;
            // the viewer's explicit picker tap is the allow.
            if (com.kennyb1201.kbstream.data.addon.AddonUrlPolicy.requiresWarning(url)) continue
            val cached = addonSubtitleDownloads[url] ?: withContext(Dispatchers.IO) {
                AddonSubtitleSource.download(this@MpvPlayerActivity, url)
            }?.also { addonSubtitleDownloads[url] = it }
            if (cached == null) continue
            val body = readAddonSubtitleBody(cached)
            if (body == null ||
                !SubtitleSearchHelper.isUsableSubtitleBody(body, assRenderable = true)
            ) {
                continue
            }
            if (!autoFetchIntentStillWanted(launchSerial, null)) return false
            applyDownloadedSubtitle(
                addonSubtitleRowLabel(offer) ?: getString(R.string.player_addon_subtitle),
                cached,
                rowKey = addonSubtitleRowKey(url)
            )
            return true
        }
        return false
    }

    /** The picked document's own name, for the cache file and the panel note. */
    private fun displayNameFor(uri: Uri): String {
        val fromProvider = runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        }.getOrNull()
        return fromProvider
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.takeIf { it.isNotBlank() }
            ?: "subtitle-${System.nanoTime()}.srt"
    }

    /**
     * Resolves the active source's addon display name by matching [label]
     * against the installed addons. Torrent/metadata-only streams and live
     * channels leave it at the raw label, exactly as the main player does.
     */
    private fun resolveAddonIdentity(label: String?) {
        val name = label?.trim().orEmpty()
        if (name.isEmpty()) {
            currentAddonName = null
            currentAddonLogoUrl = null
            return
        }
        val addon = try {
            addonManager
                .getEnabledAddons()
                .firstOrNull { it.displayName.equals(name, ignoreCase = true) }
        } catch (_: Exception) {
            null
        }
        currentAddonName = addon?.displayName ?: name
        currentAddonLogoUrl = addon?.logo
    }

    /** Batch E: re-mint one fresh CDN link for a TorBox source that failed to open. */
    private fun tryTorBoxRemintOnOpenFailure(resumeNormal: () -> Unit): Boolean {
        if (torBoxOpenRemintTried) return false
        val current = sources.firstOrNull { it.url == currentUrl } ?: return false
        if (current.torBoxHash.isNullOrBlank()) return false
        torBoxOpenRemintTried = true
        invalidateCachedLinkBeforeFirstFrame()
        val request = TorBoxResolve.TorBoxRequest(
            season = season,
            episode = episode,
            runtimeMinutes = currentEpisodeRuntimeMinutes ?: launchRuntimeMinutes,
            parentId = parentId.takeIf { it.isNotBlank() }
        )
        lifecycleScope.launch {
            val fresh = runCatchingCancellable {
                TorBoxResolve.remintAfterOpenFailure(
                    this@MpvPlayerActivity, current, request
                )
            }.getOrNull()
            if (fresh != null) {
                switchToSource(fresh, isAutoRecovery = true)
            } else {
                resumeNormal()
            }
        }
        return true
    }

    private fun switchToSource(stream: Stream, isAutoRecovery: Boolean = false) {
        val newUrl = stream.url ?: return
        claimTuneLease(newUrl)
        if (newUrl == currentUrl) return
        if (!isAutoRecovery) torBoxOpenRemintTried = false
        // H1: online results belong to one title/session and never follow a
        // new source; invalidate any in-flight search as well.
        onlineSearchSerial++
        onlineSubResults = emptyList()
        onlineSubLoading = false
        if (!isAutoRecovery) sourceOrigin = AudioLanguageGuard.MANUAL
        lastAudioVerdictKey = ""
        audioWorkedRememberedFor = ""

        // The no-video watch belongs to the file being replaced: leaving it
        // armed would fire it against the NEXT file's first seconds.
        handler.removeCallbacks(noVideoCheck)

        // A fresh source starts with an empty stall window: the source just
        // left cannot condemn its replacement, and its seek clock is gone too.
        rebufferDownshift.reset()
        rebufferDownshiftGivenUp = false
        bufferingStartedAtMs = 0L
        // A different file's stalls are not this one's (same split as the
        // downshift window above).
        sessionRebufferCount = 0
        sessionRebufferTotalMs = 0L
        lastSeekAtMs = 0L
        // A different file is about to be read, so the stalled one's watchdog
        // state goes with it: the tick chain is disarmed here and the recovery
        // budget starts over (the next file load arms it again).
        stallWatchdogToken++
        stallRecoveries = 0

        val resumeAt = (if (positionMs > 0L) positionMs else startPositionMs).coerceAtLeast(0L)
        currentUrl = newUrl
        currentSourceIndex = sources.indexOfFirst { it === stream }
            .takeIf { it >= 0 }
            ?: sources.indexOfFirst {
                it.url == newUrl && it.audioUrl == stream.audioUrl
            }
        // F1: the marker belongs to ONE link. A different row has not been tried
        // by the other engine, so this session may cross on it.
        crossEngineTried = null
        // A new stream's rate is unknown until something reports one, so the
        // previous stream's is forgotten rather than left to be re-offered on a
        // resume: a 24 fps film's rate applied to the 60 fps channel the viewer
        // switched to is worse than no request at all (nothing re-reads the head
        // here - the probe is a session-start step, see startFrameRateProbe).
        lastContentFps = null
        // A new source restarts the engage window and drops the held mode (audit
        // AFR C1). It does NOT release the restore debt: the pre-title mode is
        // still what leaving owes, and a mode taken over now would be the film
        // rate this session itself set. The probe re-runs below, because the
        // rate an addon stream never declares can only come from reading the new
        // head.
        frameRateMatcher?.beginSource()
        currentAudioUrl = stream.audioUrl
        // The switched source brings its OWN request headers. These used to
        // stay at whatever this activity launched with, so a host gated on a
        // Referer / User-Agent answered the new request with the previous
        // source's headers and the source failed - while the same source
        // played fine started fresh from the streams picker. Read them off
        // this stream, exactly as the launch path does.
        streamHeaders = stream.requestHeaders
        currentSourceLabel = stream.sourceLabel()
        // The picker's own index for this source, for the trace line below. The
        // MPV engine keeps no running index of its own (the Media3 ladder does,
        // and its trace reads that field), so it is derived here from the list
        // the picker actually showed - -1 when the stream is not in it, which is
        // the honest answer for a source handed in from outside the list.
        val sourceIndex = sources.indexOfFirst { it.url == newUrl }
        // Into the session trace: a source switch is one of the events a binge
        // report has to explain ("the same episode played from a different
        // provider"), and only this engine's own ring had it - the session ring
        // carried the session line and the handoff's `filed` line and nothing
        // between (audit S-I11, 2026-10-27).
        //
        // F3a (spec 2026-12-14): the line now names how the source being LEFT
        // ended - its host, its outcome and how many ms it took - because the
        // 11:08 paste could not tell a refused host from a slow one, and that is
        // the difference between a link that is dead and a box that is waiting.
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "source switch: s=${season?.toString() ?: "-"} e=${episode?.toString() ?: "-"} " +
                "index=$sourceIndex/${sources.size} auto=$isAutoRecovery " +
                "label=$currentSourceLabel prev=$lastAttemptOutcome"
        )
        currentBadges = stream.badges
        // A switch or auto-recovery is the same catch-up as a launch: the new
        // source's chips replace the old, Cached follows that row (spec
        // 2026-12-11, overlay badges, F2).
        overlayBadges.sourceChanged(stream) { resolved ->
            currentBadges = resolved
            chrome?.refreshBadges()
        }
        // The switched source brings its OWN binge identity: left behind, the
        // next-episode handoff would carry the previous provider's group and
        // chase a continuity the viewer had just abandoned.
        currentBingeGroup = stream.bingeGroup
        resolveAddonIdentity(currentSourceLabel)
        startPositionMs = resumeAt
        // The stall exclusion in onMpvBufferingChanged tests positionMs <= 0 to
        // skip a source's INITIAL buffering, but the playhead kept its old value
        // across a switch, so a just-switched source's normal load counted as a
        // stall and quietly lowered the downshift threshold by one (PB-P2-6).
        // The resume point lives in startPositionMs, so clearing the live clock
        // is safe; onProgress repopulates it with the new source's position.
        positionMs = 0L
        endedHandled = false
        // The replacement file has not ended, so the countdown's EOF exemption
        // dies with the source that earned it: inherited, it would stop a real
        // viewer pause on the NEW file from holding the countdown, which is the
        // protection the hold exists for.
        endDeclared = false
        // [completionFiled] deliberately SURVIVES a source switch, unlike
        // [endedHandled] beside it. The switch replaces the FILE being read, not
        // the episode: the session's history id, parent id and episode identity
        // are untouched. `endedHandled` is therefore false again - this file has
        // not ended - while "the episode was marked watched" is still true, and
        // clearing it here re-opened exactly the race the flag exists to close:
        // a switch taken after the threshold completion (the automatic rebuffer
        // downshift is one, and it fires on a source this viewer may then back
        // out of while it is still low), followed by any save below 90%,
        // re-decided the episode from the playhead and filed a resume row over
        // the watched marker. A viewer who wants to watch a finished episode
        // again replays it, which starts a new activity (and a fresh flag).
        //
        // The end-of-episode cards and their countdown go with the source being
        // replaced: see hideEndPanels. endPanelsShown is reset there, and so is
        // bywDismissed - the replacement file reaches its own end, and the
        // credits panel belongs to THAT one (leaving the flag set would keep it
        // down for the rest of the session).
        hideEndPanels()
        bywDismissed = false
        if (bywWarmPlan != null) {
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "byw warm discarded s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
            )
        }
        bywWarmPlan = null
        bywWarmIdentity = null
        bywWarmStarted = false
        fileLoaded = false
        autoSkippedSegments.clear()
        // The segment the old file's playhead was inside belongs to that file:
        // the prompt goes with it instead of hanging over the new load.
        activeSkipStamp = null
        hideSkipPrompt()

        Log.w(TAG, "source switch -> ${stream.sourceLabel()} at ${resumeAt}ms")
        // The note reads out which source is playing, so it has to follow.
        updateControlsInfo()
        // A MANUAL source switch is a fresh load: raise the full load splash
        // (backdrop + clear logo) so the viewer sees the new source coming up.
        // An AUTOMATIC switch mid-show (the rebuffer downshift, see
        // [onMpvBufferingChanged]) is not a fresh load - the viewer is already
        // watching, so keep the small buffering spinner and never cover the
        // picture with the splash until the new file reports ready.
        if (isAutoRecovery && firstFrameRendered) {
            // The viewer is watching: keep the picture, and let the small
            // spinner carry the wait.
            loadingContainer?.visibility = View.GONE
            loadingLogoView?.clearAnimation()
            bufferingView?.visibility = View.VISIBLE
        } else if (isAutoRecovery) {
            // NOTHING has played yet (F3c): the launch splash is the whole
            // screen, so hiding it here left a bare backdrop that read as a
            // hang. It stays up, and says what it is doing.
            showLoading(SOURCE_RETRY_SUBTITLE)
        } else {
            showLoading("Switching source…")
        }
        armOpenBudget()
        loadMpvSurface(
            MpvPlayerView.LoadRequest(
                url = newUrl,
                headers = stream.requestHeaders,
                audioUrl = currentAudioUrl,
                startPositionMs = resumeAt
            )
        )
        // The new file's head, for the same reason the session-start probe reads
        // the first one (audit AFR C1): mpv reports nothing for an addon stream,
        // so a source switched to would otherwise have had no rate at all.
        startFrameRateProbe()
    }

    /** Opens the settings side panel and puts focus inside it. */
    private fun showSettingsPanel() {
        val container = settingsContainer ?: return
        // The picker is the other side panel: opening this one closes it. The
        // INFO readout is the third takeover and goes with them - it covers the
        // same screen and would sit on top of the rows this panel is about to
        // draw.
        hideInfoPanel()
        pickerOpen = false
        pickerLastFocus = null
        pickerContainer?.visibility = View.GONE
        settingsOpen = true
        removeAutoHide()
        settingsSection?.refresh()
        // ...and the sleep timer's own rows, so the armed pill and its countdown
        // are right the moment the panel appears instead of on the next tick.
        sleepTimerSection?.refresh()
        container.visibility = View.VISIBLE
        // The same entrance the Exo engine's panels use (see KbViewMotion):
        // visible in this frame, so every `settingsOpen`/visibility rule and
        // the focus grab below are unchanged, with the rise drawn on top.
        KbViewMotion.slideFadeIn(
            container,
            24f * resources.displayMetrics.density,
            targetAlpha = hdrDimAlpha
        )
        showScrim()
        focusFirstPill(container)
    }

    /**
     * Closes whichever side panel is up and hands focus back to the control
     * bar: BACK reaches this from either one (see the back callback).
     */
    private fun hideSettingsPanel() {
        settingsOpen = false
        pickerOpen = false
        pickerLastFocus = null
        KbViewMotion.slideFadeOut(settingsContainer)
        KbViewMotion.slideFadeOut(pickerContainer)
        hideScrimIfNoPanel()
        setControlsVisible(View.VISIBLE)
        if (bywUi?.isVisible == true) bywUi?.focusFirst() else playPauseButton?.requestFocus()
        keepControlsVisible()
    }

    // --- INFO: the main player's readout screen, on this engine -------------

    /** True while the INFO panel is the screen: it owns the remote then. */
    private val infoPanelVisible: Boolean
        get() = infoPanel?.visibility == View.VISIBLE

    /**
     * The INFO button. The panel is the same toggle the main player's is: press
     * it again (or OK, or Back) and the readout goes away and the bar comes
     * back. See [showInfoPanel] for what it replaces.
     */
    private fun toggleInfoPanel() {
        if (infoPanelVisible) hideInfoPanel() else showInfoPanel()
    }

    /**
     * Raises the INFO panel: the file's own technical readout, mpv's account of
     * it, filled by [buildInfoPanel].
     *
     * It is a takeover, not a side panel: the overlay would be drawn over the
     * rows it is made of, so the bar goes down and the panel takes the focus -
     * which is also what makes OK close it. Whichever other takeover is up (a
     * side panel) is closed first rather than stacked under it, exactly as the
     * main player's INFO does: they occupy the same screen space and the same
     * press of Back leaves both.
     */
    private fun showInfoPanel() {
        val panel = infoPanel ?: return
        // Only when one is open: both dismiss calls restore the bar and the
        // focus on their way out, which is pointless work on the path to
        // hiding it again a line later.
        if (pickerOpen) dismissPicker()
        if (settingsOpen) hideSettingsPanel()
        buildInfoPanel()
        panel.visibility = View.VISIBLE
        KbViewMotion.slideFadeIn(
            panel,
            24f * resources.displayMetrics.density,
            targetAlpha = hdrDimAlpha
        )
        showScrim()
        setControlsVisible(View.GONE)
        removeAutoHide()
        panel.requestFocus()
        // The live half starts moving (see [infoRefreshRunnable]).
        infoRefreshHandler.removeCallbacks(infoRefreshRunnable)
        infoRefreshHandler.postDelayed(infoRefreshRunnable, 1_000L)
    }

    /**
     * Drops the INFO panel and hands the remote back to the bar - the same
     * hand-off the side panels make (see [hideSettingsPanel]), so Back out of
     * any of the three lands the viewer in the same place.
     */
    private fun hideInfoPanel() {
        if (!infoPanelVisible) return
        infoRefreshHandler.removeCallbacks(infoRefreshRunnable)
        KbViewMotion.slideFadeOut(infoPanel)
        if (!pickerOpen && !settingsOpen) hideScrim()
        setControlsVisible(View.VISIBLE)
        if (bywUi?.isVisible == true) bywUi?.focusFirst() else playPauseButton?.requestFocus()
        keepControlsVisible()
    }

    /**
     * Scrolls the readout by one press (see [InfoPanelScroll]).
     *
     * The row height comes from the VIDEO row, which is the panel's body text,
     * and the page height from the panel's own inner height - so the step fits
     * the box the viewer is looking at at any screen size and font scale.
     */
    private fun scrollInfoPanel(step: InfoPanelScroll.Step) {
        val panel = infoPanel as? ScrollView ?: return
        val row = infoVideo ?: return
        val metrics = row.paint.fontMetricsInt
        val linePx = ((metrics.descent - metrics.ascent) + row.lineSpacingExtra)
            .toInt().coerceAtLeast(1)
        val pagePx = (panel.height - panel.paddingTop - panel.paddingBottom)
            .coerceAtLeast(linePx)
        panel.scrollBy(0, InfoPanelScroll.deltaPx(step, linePx, pagePx))
    }

    /**
     * Fills every INFO row: this session's source state and mpv's own account
     * of the file (see [MpvPlayerView.fileReport]).
     *
     * Rows are built rather than interpolated inline so that no row can come out
     * empty or say "null": every one of them goes through [MpvInfoLines], which
     * owns the fallbacks and is unit-tested for exactly that (a file with no
     * video, a stream with no audio, a resolution mpv has not reported yet).
     */
    private fun buildInfoPanel() {
        // Source row + addon icon, the same pair the main player's panel leads
        // with, from the same resolution (see [resolveAddonIdentity]).
        infoSource?.text = getString(R.string.player_source) + (
            (currentAddonName ?: currentSourceLabel)?.trim()?.takeIf { it.isNotBlank() } ?: "—"
            )
        val logo = currentAddonLogoUrl
        if (!logo.isNullOrBlank()) {
            infoAddonIcon?.visibility = View.VISIBLE
            // Only on a change: the readout is rebuilt once a second while it
            // is open (see [infoRefreshRunnable]), so an unconditional load
            // here would restart the artwork request on every tick.
            if (logo != infoLogoShown) {
                runCatching {
                    infoAddonIcon?.let { it.load(logoRequest(it.context, logo)) }
                }
                infoLogoShown = logo
            }
        } else {
            infoAddonIcon?.visibility = View.GONE
            infoAddonIcon?.setImageDrawable(null)
            infoLogoShown = null
        }
        // This is the only place on screen that says which engine is drawing the
        // picture, and on this box the picture is sometimes here because the
        // ExoPlayer engine handed the file over - so the row says so plainly.
        infoEngine?.text = getString(R.string.player_engine_1_value, MpvInfoLines.ENGINE_LABEL)
        infoFile?.text = PlayerInfoUi.localizeBlock(
            this,
            MpvInfoLines.fileRow(currentUrl, currentSourceLabel)
        )
        val chapterLine = if (isLiveContent) {
            null
        } else {
            infoChapterLine(
                this,
                (surface?.positionMs() ?: positionMs).coerceAtLeast(0L),
                chapterMarks,
                activeKidsMaxAge() != null,
                AppPreferences.getSpoilerFree(this)
            )
        }
        infoChapter?.text = chapterLine.orEmpty()
        infoChapter?.visibility = if (chapterLine != null) View.VISIBLE else View.GONE

        val report = surface?.fileReport()
        // Null means the instance itself is not up yet (see [fileReport]); once
        // it is, an unknown value is a dash per row rather than a missing block.
        infoVideo?.text = PlayerInfoUi.localizeBlock(
            this,
            report?.let { MpvInfoLines.videoBlock(it) } ?: WAITING_FOR_FILE
        )
        // The live half now carries the whole stats-for-nerds block (spec
        // 2026-12-08): mpv's measured throughput, cache bytes and A/V drift,
        // plus the session's own display mode, AFR outcome, rebuffer tally and
        // device reads. It is the SAME composer the main player uses, so the
        // shared rows read identically on both engines.
        val session = panelSession()
        infoPlayback?.text = PlayerInfoUi.localizeBlock(
            this,
            report?.let { MpvInfoLines.playbackBlock(it, session) } ?: WAITING_FOR_FILE
        )
        val audioCodecBlock = report?.let { MpvInfoLines.audioBlock(it) } ?: WAITING_FOR_FILE
        infoAudio?.text = PlayerInfoUi.localizeBlock(
            this,
            if (report != null) {
                audioCodecBlock + "\n" + MpvInfoLines.audioSessionBlock(session)
            } else {
                audioCodecBlock
            }
        )
        infoSubtitle?.text = PlayerInfoUi.localizeBlock(
            this,
            MpvInfoLines.subtitleLine(
                embedded = report?.subtitle,
                sidecar = externalSubtitleNote()
            )
        )
    }

    /**
     * The INFO panel's session half (spec 2026-12-08): the display's current
     * mode, whether AFR is holding a rate, this session's rebuffer tally and
     * one line of device memory/thermal reads.
     *
     * Kept out of [MpvInfoLines] because none of it is an mpv property - the
     * formatter still writes every row; this only gathers the numbers.
     */
    private fun panelSession(): MpvInfoLines.PlaybackSession {
        val mode = runCatching { displayFor(this)?.mode }.getOrNull()
        val matcher = frameRateMatcher
        // The rate this session actually holds once a match landed - the film's
        // own rate, whether it was taken by a display mode or by the surface
        // hint - not the rate that was merely asked for (a request is not a
        // fact, see FrameRateMatcher). Normalised like any offered rate.
        val matchedHz = if (matcher?.hasEngaged == true) {
            FrameRateMatch.resumeRate(lastContentFps)
        } else {
            null
        }
        val why = when {
            // Same split as the main player's row: no matcher is "off" only
            // when matching could not be on at all; otherwise there was simply
            // no rate to offer.
            matcher == null -> {
                if (
                    AppPreferences.getMatchFrameRate(this) &&
                    com.kennyb1201.kbstream.FormFactor.isTv
                ) {
                    PlayerInfoStats.AFR_NO_RATE
                } else {
                    PlayerInfoStats.AFR_OFF
                }
            }
            lastContentFps == null -> PlayerInfoStats.AFR_NO_RATE
            FrameRateDiagnostics.report.value.outcome
                ?.contains("refus", ignoreCase = true) == true -> PlayerInfoStats.AFR_REFUSED
            else -> PlayerInfoStats.AFR_NOT_ENGAGED
        }
        val (freeRam, heapUsed, thermal) = deviceReads()
        val report = surface?.fileReport()
        val audioOutputMode = AppPreferences.getAudioOutput(this)
        val audioNightMode = AppPreferences.getAudioNightMode(this)
        val audioNightStrength = AppPreferences.getAudioNightStrength(this)
        val audioNeutral = effectiveAudioTuningNeutral()
        val audioSpdif = surface?.audioSpdifSpecForInfo()
            ?: MpvAudioChains.audioSpdifSpec(audioOutputMode, audioNeutral, audioNightMode)
        com.kennyb1201.kbstream.data.reporting.NightModeTrace.note(
            NightModeRules.audioProofLine(
                engine = NightModeRules.Engine.MPV,
                enabled = audioNightMode,
                strength = NightStrength.fromStored(audioNightStrength),
                passthrough = audioSpdif.trim().isNotEmpty(),
                bypassReason = if (audioOutputMode == PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH) {
                    "explicit Passthrough"
                } else {
                    "passthrough path"
                }
            )
        )
        return MpvInfoLines.PlaybackSession(
            sourceUrl = currentUrl,
            displayWidth = mode?.physicalWidth ?: 0,
            displayHeight = mode?.physicalHeight ?: 0,
            displayRefreshHz = mode?.refreshRate?.toDouble(),
            afrMatchedHz = matchedHz,
            afrWhy = why,
            displayHdrTypes = runCatching {
                displayFor(this)?.hdrCapabilities?.supportedHdrTypes
            }.getOrNull(),
            rebufferCount = sessionRebufferCount,
            rebufferTotalMs = sessionRebufferTotalMs,
            freeRamBytes = freeRam,
            heapUsedBytes = heapUsed,
            thermalStatus = thermal,
            audioOutputMode = audioOutputMode,
            audioSpdifSpec = audioSpdif,
            audioNightMode = audioNightMode,
            audioNightStrength = audioNightStrength,
            audioDecodeToPcm = MpvAudioChains.requiresDecode(
                audioOutputMode,
                audioNeutral,
                audioNightMode
            ),
            audioBitstreamCapable = AudioOutputRules.isBitstreamCapable(report?.audioCodec),
            audioDownmixTarget = effectiveAudioDownmix(),
            audioDialogueBoost = effectiveAudioDialogueBoost(),
            audioVolumeBoostDb = effectiveAudioVolumeBoost()
        )
    }

    /**
     * The three device numbers the INFO panel shows: free system RAM, this
     * process's used heap, and the platform's thermal verdict where it has one
     * (API 29+; older boxes simply get no thermal part).
     *
     * Cheap property reads, and only while the panel is open - the 1 s tick
     * that calls this does not run on a closed panel.
     */
    private fun deviceReads(): Triple<Long?, Long?, Int?> {
        val runtime = Runtime.getRuntime()
        val heapUsed = (runtime.totalMemory() - runtime.freeMemory()).takeIf { it > 0L }
        val freeRam = runCatching {
            val manager = getSystemService(android.app.ActivityManager::class.java)
            val info = android.app.ActivityManager.MemoryInfo()
            manager?.getMemoryInfo(info)
            info.availMem.takeIf { it > 0L }
        }.getOrNull()
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus
            }.getOrNull()
        } else {
            null
        }
        return Triple(freeRam, heapUsed, thermal)
    }

    private fun refreshSettings() {
        settingsSection?.refresh()
    }

    /**
     * First focusable descendant, so a D-pad press lands inside the panel.
     *
     * A FOCUSABLE CONTAINER IS NOT A LANDING SPOT (spec 2026-11-30, F2.3). This
     * is a breadth-first walk, and a focusable `ViewGroup` used to be returned
     * before its children were descended into - so once the season strip was
     * visible the park could land on its RecyclerView, which is focusable and
     * draws no ring: the field's "no mark on any season" with the D-pad on the
     * strip. A group that has a focusable descendant is now descended into
     * instead, and the group itself is only taken when it has nowhere else to
     * hand the focus.
     */
    private fun focusFirstPill(container: View): Boolean {
        val queue = ArrayDeque<View>()
        queue.add(container)
        while (queue.isNotEmpty()) {
            val view = queue.removeFirst()
            val group = view as? ViewGroup
            if (
                view !== container &&
                view.isFocusable &&
                view.visibility == View.VISIBLE &&
                (group == null || !hasFocusableDescendant(group))
            ) {
                return view.requestFocus()
            }
            if (group != null) {
                for (index in 0 until group.childCount) queue.add(group.getChildAt(index))
            }
        }
        return false
    }

    /** True when [group] has a visible focusable view under it. */
    private fun hasFocusableDescendant(group: ViewGroup): Boolean {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (child.visibility != View.VISIBLE) continue
            if (child.isFocusable) return true
            if (child is ViewGroup && hasFocusableDescendant(child)) return true
        }
        return false
    }

    // --- What this title remembers ------------------------------------------

    /**
     * The language in force: the remembered track's own language first, then
     * this title's choice, then the global preference.
     */
    private fun effectiveAudioLanguage(): String = LanguageMatch.playbackLanguage(
        audioTrackSignature,
        audioLanguage,
        AppPreferences.getPreferredAudioLanguage(this)
    )

    private fun effectiveSubtitleLanguage(): String =
        subtitleLanguage.ifBlank { AppPreferences.getPreferredSubtitleLanguage(this) }

    /**
     * Restores this title's remembered choices, plus the global display and
     * playback preferences - the same split the main player makes: languages,
     * A/V offsets and the specific track are per title, the subtitle look, the
     * aspect and the speed are global.
     */
    private fun loadTitlePreferences() {
        val remembered = PlayerTitlePrefs.get(this, titleKey)
        // Canonicalized on the way in, exactly as in the main player: a language
        // remembered from a track tag ("eng") has to come back as the code the
        // pills and the global setting use ("en").
        audioLanguage = PlayerTrackBridge.canonicalLanguageCode(remembered?.audioLang)
        subtitleLanguage = PlayerTrackBridge.canonicalLanguageCode(remembered?.subtitleLang)
        audioDelayMs = remembered?.audioDelayMs ?: 0
        subtitleOffsetMs = (remembered?.subtitleOffsetMs ?: 0).coerceIn(-10_000, 10_000)
        audioTrackSignature = remembered?.audioTrackSignature.orEmpty()
        subtitlesOff = remembered?.subtitleOff == true
        subtitleTrackSignature = remembered?.subtitleTrackSignature.orEmpty()
        audioDownmix = remembered?.audioDownmix ?: -1
        audioDialogueBoost = remembered?.audioDialogueBoost ?: -1
        audioVolumeBoostDb = remembered?.audioVolumeBoostDb ?: -1

        // A handoff keeps the session's speed; a fresh launch restores this
        // profile's speed, or 1x when it has none (G1).
        playbackSpeed = handoffPlaybackSpeed
            ?: AppPreferences.getPlaybackSpeed(this)
        // Aspect is per-title now: this show's own override wins, and every
        // title without one keeps following Settings' default.
        resizeModeIndex = AspectRatioRules.clamp(
            remembered?.aspectRatio?.takeIf { it >= 0 }
                ?: AppPreferences.getDefaultAspectRatio(this)
        )
        subtitleSize = AppPreferences.getDefaultSubtitleSize(this)
        subtitleBackground = AppPreferences.getDefaultSubtitleBackground(this)
        subtitlePosition = AppPreferences.getDefaultSubtitlePosition(this)
    }

    private fun persistTitlePreferences() {
        val key = titleKey ?: return
        // The aspect override is written by chooseAspect (it is not part of the
        // panel state this method carries), so preserve whatever is stored
        // instead of resetting it to "follow global" on the next track change.
        val storedAspect = PlayerTitlePrefs.get(this, key)?.aspectRatio ?: -1
        PlayerTitlePrefs.remember(
            context = this,
            key = key,
            prefs = PlayerTitlePrefs.Prefs(
                audioLang = audioLanguage,
                subtitleLang = subtitleLanguage,
                subtitleOffsetMs = subtitleOffsetMs,
                audioDelayMs = audioDelayMs,
                audioTrackSignature = audioTrackSignature,
                subtitleOff = subtitlesOff,
                subtitleTrackSignature = subtitleTrackSignature,
                audioDownmix = audioDownmix,
                audioDialogueBoost = audioDialogueBoost,
                audioVolumeBoostDb = audioVolumeBoostDb,
                aspectRatio = storedAspect
            )
        )
    }

    /**
     * mpv's track list arrived (or grew) after the file-open pass already ran.
     *
     * The open pass ([applyRememberedTracks], from `onFileLoaded`) states this
     * title's audio pick once, and mpv's own `alang` covers the ordinary case at
     * open time. A stream whose audio lands later had NOTHING to choose from
     * there: the remembered pick missed, the language found no track to select,
     * and mpv's own choice - the muxer's first or DEFAULT-flagged track, on a
     * dual-audio release often another language - played for the whole episode
     * with nothing left to correct it.
     *
     * Only a pass that really had no list re-runs, so a hand pick made later in
     * the session is never second-guessed, and the wait is consumed BEFORE that
     * re-run: selecting a track rewrites `track-list/<n>/selected`, which is
     * another change of this same property, and re-entering on it would chase
     * its own tail.
     */
    private fun onTrackListChanged() {
        val view = surface ?: return
        // A list that lands between loadfile and file-loaded belongs to the file
        // being opened; that open's own pass runs in onFileLoaded.
        if (!fileLoaded) return
        // Batch I1: bitmap `sub-scale` depends on WHICH subtitle track is
        // selected, so re-apply appearance once the track list settles.
        applySubtitleAppearanceNow()
        // H3: a track-list arrival/late offers refresh an open picker in place.
        if (pickerOpen) {
            when (currentPickerMode) {
                PickerMode.AUDIO -> showPicker(PickerMode.AUDIO)
                PickerMode.SUBTITLE -> showPicker(PickerMode.SUBTITLE)
                else -> Unit
            }
        }
        // The chapter list can arrive with (or after) the track list: mpv only
        // exposes `chapters` once it has parsed the container, and the one read
        // at file-loaded can find it missing (spec 2026-11-30, F2.2.1). Re-run
        // while this session has no marks; once it has some, this is a no-op.
        // Re-run while the marks are INCOMPLETE, not only while there are none
        // (spec 2026-12-08, F6): a first read that caught the list mid-arrival
        // left one mark of twelve and made that final for the session.
        if (chapterMarks.size < nativeChapterCount || chapterMarks.isEmpty()) syncChapters()
        val tracks = view.audioTracks()
        if (tracks.isEmpty()) return
        val fingerprint = audioTrackFingerprint(tracks)
        if (!audioSelectionWaitingForTracks && fingerprint == appliedAudioTrackFingerprint) return
        audioSelectionWaitingForTracks = false
        Log.i(TAG, "track list changed after the file open; re-applying this title's audio")
        applyRememberedTracks()
    }

    private fun audioTrackFingerprint(tracks: List<com.kennyb1201.kbstream.ui.player.MpvPlayerView.Track>): String =
        tracks.joinToString(",") { "${it.id}:${it.language ?: "untagged"}" }

    private fun currentSourceRow(): Stream? =
        sources.firstOrNull { it.url == currentUrl }

    private fun nextHonestSourceAfterCurrent(currentIndex: Int): Int? {
        if (currentIndex < 0) return null
        for (i in currentIndex + 1 until sources.size) {
            val row = sources[i]
            if (row.url.isNullOrBlank()) continue
            if (row.url in languageDeadUrls) continue
            if (StreamRanker.isKnownBadStream(row, AppLanguage.preferredContentLanguage(this))) continue
            return i
        }
        return null
    }

    private fun rememberWorkedIfAudioPasses(view: MpvPlayerView) {
        if (audioWorkedRememberedFor == currentUrl) return
        val languages = view.audioTracks().map { it.language }
        if (!AudioLanguageGuard.verdictPasses(languages, effectiveAudioLanguage())) return
        audioWorkedRememberedFor = currentUrl
        com.kennyb1201.kbstream.data.player.SourceAddonMemory.rememberWorked(
            this,
            parentId,
            currentAddonName
        )
    }

    /** Ready-time wrong-language verdict on the MPV engine (F2). */
    private fun auditAudioLanguageAtReady(view: MpvPlayerView) {
        if (isTrailerSession) return
        val tracks = view.audioTracks()
        if (tracks.isEmpty()) return
        val languages = tracks.map { it.language }
        val wanted = effectiveAudioLanguage()
        val knownWrong = LanguageMatch.knownWrongOnly(languages, wanted)
        val actual = AudioLanguageGuard.actualTags(languages)
        val key = "$currentUrl|$actual|$wanted"
        if (key == lastAudioVerdictKey) return
        lastAudioVerdictKey = key
        val row = currentSourceRow()
        val preferred = com.kennyb1201.kbstream.data.settings.AppLanguage
            .preferredContentLanguage(this)
        val evidence = row?.let { StreamRanker.languageEvidence(it, preferred) } ?: "none"
        if (!knownWrong) {
            PlaybackSessionTrace.note(
                AudioLanguageGuard.verdictTrace(
                    origin = sourceOrigin,
                    declaredEvidence = evidence,
                    actual = languages,
                    preferred = wanted,
                    knownWrong = false,
                    probe = "ready",
                    action = "play"
                )
            )
            rememberWorkedIfAudioPasses(view)
            return
        }
        val warning = AudioLanguageGuard.noEnglishMessage(languages, this)
        AudioLanguageVerdictCache.remember(currentUrl, warning)
        val currentIndex = sources.indexOfFirst { it.url == currentUrl }
        val nextIndex = nextHonestSourceAfterCurrent(currentIndex)
        val atStart = !firstFrameRendered || positionMs < 3_000L
        val rememberedManualMatches = audioTrackSignature.isNotBlank() &&
            languages.any { tag ->
                LanguageMatch.matches(audioTrackSignature.substringBefore('|'), tag)
            }
        val advance = AudioLanguageGuard.shouldAdvance(
            origin = sourceOrigin,
            preferred = wanted,
            knownWrong = knownWrong,
            rowLanguageClass = row?.let {
                StreamRanker.languageClass(
                    it,
                    com.kennyb1201.kbstream.data.settings.AppLanguage
                        .preferredContentLanguage(this)
                )
            } ?: StreamRanker.LANG_SILENT,
            hasLaterHonestCandidate = nextIndex != null,
            languageAdvancesUsed = languageAdvanceCount,
            atStartOfPlayback = atStart,
            excluded = currentAudioUrl != null,
            rememberedManualTrackMatchesActual = rememberedManualMatches
        )
        if (advance && nextIndex != null) {
            val from = currentIndex + 1
            val to = nextIndex + 1
            PlaybackSessionTrace.note(
                AudioLanguageGuard.verdictTrace(
                    origin = sourceOrigin,
                    declaredEvidence = evidence,
                    actual = languages,
                    preferred = wanted,
                    knownWrong = true,
                    probe = "ready",
                    action = "advance",
                    detail = "#$from/${sources.size}->#$to/${sources.size}"
                )
            )
            AudioLanguageMismatchMemory.remember(this, parentId, currentAddonName)
            languageDeadUrls += currentUrl
            languageAdvanceCount++
            val nextStream = sources[nextIndex]
            handler.post { switchToSource(nextStream, isAutoRecovery = true) }
            return
        }
        PlaybackSessionTrace.note(
            AudioLanguageGuard.verdictTrace(
                origin = sourceOrigin,
                declaredEvidence = evidence,
                actual = languages,
                preferred = wanted,
                knownWrong = true,
                probe = "ready",
                action = "warn"
            )
        )
        if (sourceOrigin == AudioLanguageGuard.AUTOPLAY) {
            AudioLanguageMismatchMemory.remember(this, parentId, currentAddonName)
        }
        if (wrongLanguageWarnedUrls.add(currentUrl)) {
            showToast(warning, 4_000L)
        }
    }

    /** Re-states the remembered track and languages once the file is open. */
    private fun applyRememberedTracks() {
        val view = surface ?: return
        // A hand-picked track beats the language while this file still carries
        // it: re-stating the language instead would replace it with the FIRST
        // track in that language ("ENG stereo" for a picked "ENG DD+ 5.1").
        //
        // A signature that no longer resolves is the other half of that, and
        // it has to fall THROUGH to the language rather than stop there. The
        // next episode's copy is usually another release, so its codec or
        // channel count differs from the one the pick was stored against; both
        // arms then did nothing and mpv stayed on its own choice - the
        // muxer's DEFAULT flag, which on a dual-audio EN/RU release is the
        // Russian track. The stored pick is deliberately KEPT (the next source
        // may carry it again, and it is re-tried on every open) and the
        // language preference stands until it resolves.
        //
        // The ExoPlayer engine reaches the same end state through its OWN
        // fall-through (PlayerTrackBridge.applyAudioFallThrough) - not through
        // an automatic pass that ran earlier, which is what this comment used
        // to claim and what PAW Patrol in French disproved: the bridge SKIPS
        // its language pass whenever a signature exists. Both halves, and the
        // rest of the audio-memory table, are pinned together by
        // AudioMemoryParityContractTest; the table lives on
        // PlayerTrackBridge.resolveSignature.
        // Reported: "mpv player keeps playing foreign language over english".
        if (audioTrackSignature.isBlank() || !view.applyRememberedAudioTrack(audioTrackSignature)) {
            view.audioSignatureForTrace = audioTrackSignature
            view.selectAudioLanguage(effectiveAudioLanguage())
        }
        // Whether that decision had anything to work from. False on every
        // ordinary file, and it is what [onTrackListChanged] waits on: a list
        // that arrives late re-runs this pass instead of leaving mpv's default
        // track playing (see the field note there).
        val audioTracksNow = view.audioTracks()
        appliedAudioTrackFingerprint = audioTrackFingerprint(audioTracksNow)
        audioSelectionWaitingForTracks = audioTracksNow.isEmpty()
        auditAudioLanguageAtReady(view)
        // Subtitle priority, the same order the main player's bridge uses. An
        // explicit per-show OFF wins over everything, so the next episode of a
        // show whose subtitles were turned off opens with sid=no even when the
        // global mode is On. Then the specific track the viewer picked (an SDH
        // or forced row is not the first track in its language, so a
        // language-only pass would replace it - the "my subtitle pick reverted"
        // report). Only then does the global On mode re-assert a language. OFF
        // wins over a remembered sidecar too: the external subtitle is attached
        // before this runs, and clearSubtitles (sid=no) deselects it.
        if (isTrailerSession) {
            // A trailer plays NO subtitles, whatever the global mode, the
            // language or a remembered pick says (2026-12-07): sid=no on every
            // file load, so no `slang`/`sub-auto` selection can arm one.
            view.clearSubtitles()
        } else if (subtitlesOff) {
            view.clearSubtitles()
        } else if (subtitleTrackSignature.isNotBlank()) {
            // A remembered pick this file does not carry falls THROUGH to the
            // auto-pick instead of leaving mpv's own choice in place - the same
            // miss, on the same kind of stale signature, as the audio note
            // above. The stored signature is kept, not cleared (see
            // [fallThroughToSubtitleAutoPick]).
            if (!view.applyRememberedSubtitleTrack(subtitleTrackSignature)) {
                fallThroughToSubtitleAutoPick(view)
            }
        } else if (SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(this)) ==
            SubtitleModeRules.ON
        ) {
            view.selectSubtitleLanguage(effectiveSubtitleLanguage())
        }
        refreshSettings()
    }

    /**
     * The automatic subtitle pick taken when a remembered subtitle pick does not
     * resolve in the file that just opened.
     *
     * The stored signature is a positional fingerprint of the track in the file
     * it was made on, and the episodes of one show do not all lay their
     * subtitles out the same way; when it misses, mpv's own default is the
     * muxer's DEFAULT track rather than a decision. This runs the same pick the
     * no-signature path takes, so the two engines answer a stale signature the
     * same way - a fresh decision from this file's own tracks.
     *
     * Only reaches here with a non-blank signature (the caller's branch), and
     * arms nothing unless the mode is On and a preferred language is set: a
     * blank preference is "Auto" and leaves the file's default in place. Runs
     * once per file load ([applyRememberedTracks] is called from onFileLoaded),
     * so a later track change cannot re-arm it. The signature is deliberately
     * kept: a miss here does not prove it wrong for the next episode.
     */
    private fun fallThroughToSubtitleAutoPick(view: MpvPlayerView) {
        if (SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(this)) !=
            SubtitleModeRules.ON
        ) return
        val language = effectiveSubtitleLanguage()
        if (language.isBlank()) return
        val layout = view.subtitleTracks()
            .joinToString(", ") { "${it.language ?: "untagged"}#${it.id}" }
            .ifBlank { "none" }
        Log.i(
            TAG,
            "remembered subtitle track '$subtitleTrackSignature' did not match this file's " +
                "subtitles [$layout]; fell through to auto-pick"
        )
        view.selectSubtitleLanguage(language)
    }

    // --- State the settings panel reads and writes --------------------------
    //
    // Same shape as PlayerTrackBridge, which is what the main player's panel
    // talks to, so the two panels read the same way even though one drives
    // mpv and the other drives ExoPlayer.

    internal fun audioLanguage(): String = audioLanguage
    internal fun subtitleLanguage(): String = subtitleLanguage

    /** D1: playing-state truth for the panel, never the stored signature. */
    internal fun playingAudioLanguage(): String = LanguageMatch.canonical(
        surface?.audioTracks()?.firstOrNull { it.selected }?.language
    ).orEmpty()

    internal fun subtitlesOffSelected(): Boolean = subtitlesOff

    internal fun externalSubtitleActiveNow(): Boolean =
        externalSubtitleActive(surface?.subtitleTracks().orEmpty())
    internal fun audioDelayMs(): Int = audioDelayMs
    internal fun subtitleOffsetMs(): Int = subtitleOffsetMs
    internal fun audioTrackSignature(): String = audioTrackSignature
    internal fun playbackSpeed(): Float = playbackSpeed

    internal fun isLiveSession(): Boolean = isLiveContent
    internal fun aspectModeIndex(): Int = resizeModeIndex
    internal fun subtitleSize(): Int = subtitleSize
    internal fun subtitleBackground(): Int = subtitleBackground
    internal fun subtitlePosition(): Int = subtitlePosition
    internal fun hardwareDecoding(): Boolean = surface?.isHardwareDecoding() != false

    /**
     * Whether this session's video output is the MediaCodec embed one — the
     * workaround [MpvVideoOutput] sends the Fire TV Stick 4K Plus and the Onn 4K
     * Plus to.
     *
     * It matters to the settings panel, twice over, because that output renders
     * `IMGFMT_MEDIACODEC` frames straight to the Surface: it only accepts frames
     * from the zero-copy `--hwdec=mediacodec` path (so a software fallback shows
     * nothing at all) and it cannot draw subtitles. Both facts are properties of
     * the RESOLVED output, hence this reader rather than a stored preference.
     */
    /**
     * Set once the "this output draws no subtitles" line has been shown.
     *
     * The workaround output is a per-box default (see [MpvVideoOutput]), and
     * the one thing it costs the viewer is every subtitle setting on this
     * engine - silently, because the panel that explains it is two presses
     * away. A session shows the line once, on the first file that actually
     * carries a subtitle track, and never again.
     */
    private var subtitleRenderWarningShown = false

    /**
     * Says, on screen, that this output cannot draw subtitles (audit M-F4).
     *
     * The disclosure used to live in the settings panel only, so the viewer who
     * needed it - one watching a film with a subtitle track selected and
     * nothing on screen - was the one least likely to find it. Only when the
     * file HAS a subtitle track: a box on this output playing a film with no
     * subs has nothing missing, and a warning there would be noise.
     */
    private fun maybeWarnNoSubtitleRendering() {
        if (subtitleRenderWarningShown) return
        if (!videoOutputIsMediaCodecEmbed()) return
        val hasSubtitleTrack = runCatching {
            surface?.subtitleTracks()?.isNotEmpty() == true
        }.getOrDefault(false)
        if (!hasSubtitleTrack) return
        subtitleRenderWarningShown = true
        com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
            com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                cause = "MPV output draws no subtitles",
                detail = "vo=mediacodec_embed with a subtitle track present"
            )
        )
        showToast(getString(R.string.player_subtitle_output_warning))
    }

    internal fun videoOutputIsMediaCodecEmbed(): Boolean =
        MpvVideoOutput.resolve(
            AppPreferences.getMpvVoMode(this),
            android.os.Build.MANUFACTURER,
            android.os.Build.MODEL,
            android.os.Build.DEVICE
        ).vo == AppPreferences.MPV_VO_MEDIACODEC_EMBED
    internal fun hasTitleMemory(): Boolean = titleKey != null

    // Audio tuning. The panel marks its pills with the OVERRIDE (-1 = follow the
    // global Settings value) and reads the resolved one out in the notes, which
    // is exactly how the main player's AUDIO section reads.
    internal fun audioDownmixOverride(): Int = audioDownmix
    internal fun dialogueBoostOverride(): Int = audioDialogueBoost
    internal fun volumeBoostOverride(): Int = audioVolumeBoostDb
    internal fun effectiveAudioDownmix(): Int =
        audioDownmix.takeIf { it >= 0 } ?: AppPreferences.getAudioDownmix(this)

    internal fun effectiveAudioDialogueBoost(): Int =
        audioDialogueBoost.takeIf { it >= 0 } ?: AppPreferences.getAudioDialogueBoost(this)

    internal fun effectiveAudioVolumeBoost(): Int =
        audioVolumeBoostDb.takeIf { it >= 0 } ?: AppPreferences.getAudioVolumeBoostDb(this)

    internal fun effectiveAudioTuningNeutral(): Boolean =
        effectiveAudioDownmix() == PlayerAudioTuning.DOWNMIX_AUTO &&
            effectiveAudioDialogueBoost() == 0 &&
            effectiveAudioVolumeBoost() == 0 &&
            !AppPreferences.getAudioNightMode(this)

    internal fun audioOutput(): Int = AppPreferences.getAudioOutput(this)

    internal fun audioTuningBypassed(): Boolean =
        PlayerAudioTuning.isPassthroughBypassed(
            AppPreferences.getAudioOutput(this),
            AppPreferences.getAudioNightMode(this)
        )

    private fun rejectIfAudioTuningBypassed(): Boolean {
        if (!audioTuningBypassed()) return false
        showToast(getString(R.string.settings_send_the_original_format_dolby_dts_to), 4_000L)
        return true
    }

    internal fun bufferMode(): Int = AppPreferences.getDefaultBufferMode(this)

    /** The loaded sidecar's name, or null; the panel shows it under SUBTITLES. */
    internal fun externalSubtitleNote(): String? = externalSubtitleName

    internal fun diagnosticsText(): String =
        surface?.diagnostics().orEmpty().ifBlank { "Waiting for the file to open" }

    internal fun languageMemoryNote(): String = PlayerTrackBridge.languageSummary(
        context = this,
        audioLanguage = audioLanguage,
        subtitleLanguage = subtitleLanguage,
        globalAudioLanguage = AppPreferences.getPreferredAudioLanguage(this),
        globalSubtitleLanguage = AppPreferences.getPreferredSubtitleLanguage(this)
    )

    /** The file's audio tracks, with the playing track's selected state. */
    internal fun audioTrackOptions(): List<PlayerTrackBridge.AudioTrackOption> =
        surface?.audioTracks().orEmpty().map { track ->
            PlayerTrackBridge.AudioTrackOption(
                signature = track.signature,
                label = track.label,
                selected = track.selected,
                language = LanguageMatch.canonical(track.language).orEmpty()
            )
        }

    internal fun chooseAudioLanguage(code: String) {
        audioLanguage = code
        // A language choice means "any track in this language": drop the more
        // specific track choice so the two cannot disagree.
        audioTrackSignature = ""
        persistTitlePreferences()
        val effective = effectiveAudioLanguage()
        surface?.selectAudioLanguage(effective)
        surface?.setLanguagePreferences(effective, effectiveSubtitleLanguage())
        refreshSettings()
    }

    internal fun chooseSubtitleLanguage(code: String) {
        if (PlayerTrackBridge.isKidsProfile()) return
        // A trailer plays no subtitles (F2/B6): a panel press cannot arm one.
        if (isTrailerSession) return
        subtitleChoiceSerial++
        subtitleLanguage = code
        // A language choice means "any track in this language": drop the more
        // specific OFF and track pick so the two cannot disagree, exactly like
        // the main player's bridge.
        subtitlesOff = false
        subtitleTrackSignature = ""
        persistTitlePreferences()
        val effective = effectiveSubtitleLanguage()
        surface?.setLanguagePreferences(effectiveAudioLanguage(), effective)
        surface?.selectSubtitleLanguage(effective)
        refreshSettings()
    }

    /** The picker's OFF row: explicit per-show "no subtitles", remembered. */
    internal fun chooseSubtitlesOff() {
        subtitleChoiceSerial++
        subtitlesOff = true
        // ...and the per-episode sidecar memory goes with the pick, so OFF is
        // not undone by the restore on the next open of this episode (see
        // restoreRememberedSubtitle for the ordering that used to defeat it).
        PlayerTrackMemory.forget(this, subtitleMemoryKey())
        subtitleTrackSignature = ""
        persistTitlePreferences()
        surface?.clearSubtitles()
        clearExternalSubtitle()
        refreshSettings()
    }

    /** Batch H6: picker Auto row returns to ranked subtitle selection. */
    private fun chooseSubtitleAuto(): Boolean {
        subtitleChoiceSerial++
        subtitlesOff = false
        subtitleTrackSignature = ""
        persistTitlePreferences()
        val view = surface ?: run {
            refreshSettings()
            return false
        }
        val effective = effectiveSubtitleLanguage()
        view.setLanguagePreferences(effectiveAudioLanguage(), effective)
        val applied = view.selectSubtitleLanguage(effective)
        refreshSettings()
        return applied
    }

    internal fun chooseAudioTrack(signature: String) {
        audioTrackSignature = signature
        // The chosen language follows the track here too - this is the settings
        // panel's row, which hands back a signature, so the file's own list is
        // what names the language. Left out, the show kept the language it had
        // before the pick and every later episode's fall-through asked for that
        // one (see [chooseAudioTrackById] and the parity table's row 4).
        surface?.audioTracks()
            ?.firstOrNull { track -> track.signature == signature }
            ?.let { track -> LanguageMatch.canonical(track.language)?.let { audioLanguage = it } }
        persistTitlePreferences()
        if (signature.isBlank()) {
            surface?.selectAudioLanguage(effectiveAudioLanguage())
        } else {
            surface?.applyRememberedAudioTrack(signature)
        }
        refreshSettings()
    }

    /**
     * An audio track picked by hand in the picker.
     *
     * mpv gets the exact track id, not the signature: one file often lists the
     * same language and codec twice (5.1 and stereo, say), and the id is what
     * tells those rows apart. The per-title memory still keeps the signature,
     * so the next session can look the choice up again.
     */
    private fun chooseAudioTrackById(track: MpvPlayerView.Track) {
        audioTrackSignature = track.signature
        // The chosen language follows the track, exactly as on the main player
        // ([com.kennyb1201.kbstream.ui.player.PlayerTrackBridge.chooseAudioTrack]):
        // a show whose remembered language was still another one kept asking for
        // it on every later episode, and as soon as this signature missed (the
        // next release of the same episode) the file-open fall-through armed
        // that old language instead of the English track just picked. Written
        // before the persist below, which carries [audioLanguage].
        LanguageMatch.canonical(track.language)?.let { audioLanguage = it }
        persistTitlePreferences()
        surface?.selectAudioTrack(track.id)
        refreshSettings()
    }

    internal fun chooseAudioDelay(ms: Int) {
        audioDelayMs = ms.coerceIn(-5_000, 5_000)
        persistTitlePreferences()
        surface?.setAudioDelayMs(audioDelayMs)
        refreshSettings()
    }

    internal fun chooseSubtitleOffset(ms: Int) {
        subtitleOffsetMs = ms.coerceIn(-10_000, 10_000)
        persistTitlePreferences()
        surface?.setSubtitleDelayMs(subtitleOffsetMs)
        refreshSettings()
    }

    internal fun chooseSubtitleSize(size: Int) {
        subtitleSize = size
        AppPreferences.setDefaultSubtitleSize(this, size)
        applySubtitleAppearanceNow()
        refreshSettings()
    }

    internal fun chooseSubtitleBackground(background: Int) {
        subtitleBackground = background
        AppPreferences.setDefaultSubtitleBackground(this, background)
        applySubtitleAppearanceNow()
        refreshSettings()
    }

    internal fun chooseSubtitleColor(color: Int) {
        AppPreferences.setDefaultSubtitleColor(this, color)
        applySubtitleAppearanceNow()
        refreshSettings()
    }

    internal fun chooseSubtitleEdge(edge: Int) {
        AppPreferences.setDefaultSubtitleEdge(this, edge)
        applySubtitleAppearanceNow()
        refreshSettings()
    }

    internal fun chooseSubtitleOpacity(opacity: Int) {
        AppPreferences.setDefaultSubtitleOpacity(this, opacity)
        applySubtitleAppearanceNow()
        refreshSettings()
    }

    internal fun chooseSubtitleTypeface(typeface: Int) {
        AppPreferences.setDefaultSubtitleTypeface(this, typeface)
        applySubtitleAppearanceNow()
        refreshSettings()
    }

    private fun applySubtitleAppearanceNow() {
        subtitleSize = AppPreferences.getDefaultSubtitleSize(this)
        subtitleBackground = AppPreferences.getDefaultSubtitleBackground(this)
        subtitlePosition = AppPreferences.getDefaultSubtitlePosition(this)
        surface?.applySubtitleAppearance(
            subtitleSize,
            subtitleBackground,
            subtitlePosition,
            AppPreferences.getDefaultSubtitleColor(this),
            AppPreferences.getDefaultSubtitleEdge(this),
            AppPreferences.getDefaultSubtitleOpacity(this),
            AppPreferences.getDefaultSubtitleTypeface(this),
            sizeIsDefault = !AppPreferences.hasExplicitSubtitleSize(this)
        )
    }

    /** [target] -1 = follow the global downmix setting, exactly as ExoPlayer does. */
    internal fun chooseAudioDownmix(target: Int) {
        if (rejectIfAudioTuningBypassed()) return
        audioDownmix = target
        persistTitlePreferences()
        surface?.setDownmix(effectiveAudioDownmix())
        restateAudioChainForAudioChange()
        refreshSettings()
    }

    internal fun chooseDialogueBoost(level: Int) {
        if (rejectIfAudioTuningBypassed()) return
        audioDialogueBoost = level
        persistTitlePreferences()
        surface?.setDialogueBoost(effectiveAudioDialogueBoost())
        restateAudioChainForAudioChange()
        refreshSettings()
    }

    internal fun chooseAudioVolumeBoost(db: Int) {
        if (rejectIfAudioTuningBypassed()) return
        audioVolumeBoostDb = db
        persistTitlePreferences()
        surface?.setVolumeBoostDb(effectiveAudioVolumeBoost())
        restateAudioChainForAudioChange()
        refreshSettings()
    }

    private val playerKidsGate = PlayerKidsGateState()

    /** F5: the segment kind the in-player settings panel configures. */
    internal fun panelSkipType(): IntroDbMarkerType? =
        activeSkipStamp?.type ?: lastAutoSkippedStamp?.type

    internal fun panelSkipSource(): IntroDbSource? =
        activeSkipStamp?.source ?: lastAutoSkippedStamp?.source

    internal fun autoSkipForKind(type: IntroDbMarkerType): Boolean = when (type) {
        IntroDbMarkerType.Intro -> AppPreferences.getAutoSkipIntro(this)
        IntroDbMarkerType.Recap -> AppPreferences.getAutoSkipRecap(this)
        IntroDbMarkerType.Credits -> AppPreferences.getAutoSkipCredits(this)
        IntroDbMarkerType.Outro -> AppPreferences.getAutoSkipOutro(this)
        else -> false
    }

    /**
     * F5: flips auto-skip for the current kind without leaving playback and
     * without touching the play/pause state. Kids profiles sit behind the
     * parent PIN; Guest passes through like any other non-kids profile.
     */
    internal fun setAutoSkipForKind(
        type: IntroDbMarkerType,
        enabled: Boolean,
        onChanged: () -> Unit = {}
    ) {
        if (type != IntroDbMarkerType.Intro && type != IntroDbMarkerType.Recap &&
            type != IntroDbMarkerType.Credits && type != IntroDbMarkerType.Outro
        ) {
            return
        }
        playerKidsGate.gate(this, PlayerKidsGateRules.skipKeyFor(type)) {
            when (type) {
                IntroDbMarkerType.Intro -> AppPreferences.setAutoSkipIntro(this, enabled)
                IntroDbMarkerType.Recap -> AppPreferences.setAutoSkipRecap(this, enabled)
                IntroDbMarkerType.Credits -> AppPreferences.setAutoSkipCredits(this, enabled)
                IntroDbMarkerType.Outro -> AppPreferences.setAutoSkipOutro(this, enabled)
                else -> Unit
            }
            onChanged()
        }
    }

    internal fun chooseAudioOutput(mode: Int) {
        playerKidsGate.gate(this, PlayerKidsGateRules.KEY_AUDIO_OUTPUT) {
            AppPreferences.setAudioOutput(this@MpvPlayerActivity, mode)
            surface?.setAudioOutput(mode, effectiveAudioTuningNeutral())
            restateAudioChainForAudioChange()
            refreshSettings()
        }
    }

    /**
     * Night Mode from the settings panel: the one global audio toggle, so it
     * writes the shared pref (nothing per-title) and re-issues `af` live - the
     * change is heard within the buffer, no rebuild, no rebuffer.
     */
    internal fun chooseNightMode(enabled: Boolean) {
        playerKidsGate.gate(this, PlayerKidsGateRules.KEY_NIGHT_MODE) {
            // Our own toggle is not a sync arrival; keep the observer from echoing it.
            observedSyncedNightMode = enabled
            AppPreferences.setAudioNightMode(this@MpvPlayerActivity, enabled)
            surface?.setNightMode(enabled)
            restateAudioChainForAudioChange()
            showNightModeToast(enabled)
            refreshSettings()
        }
    }

    /**
     * Batch B1/B6: Night arriving from sync mid-session goes through the same
     * neutral-edge restate as a manual toggle; it is never silently ignored.
     */
    private fun observeSyncedAudioNightMode() {
        observedSyncedNightMode = AppPreferences.getAudioNightMode(this)
        lifecycleScope.launch {
            AppPreferences.observeAudioNightMode(this@MpvPlayerActivity).collect { enabled ->
                val previous = observedSyncedNightMode
                observedSyncedNightMode = enabled
                if (previous == null || previous == enabled) return@collect
                val view = surface ?: return@collect
                if (view.isNightModeEnabled() == enabled) return@collect
                view.setNightMode(enabled)
                restateAudioChainForAudioChange()
                showNightModeToast(enabled)
                refreshSettings()
            }
        }
    }

    /**
     * Batch B1/B2/B3: the one shared neutral-edge restate for MPV. A decode
     * edge re-opens the same source at the playhead with the new audio-spdif
     * state, so Auto knobs really decode and explicit Passthrough never does.
     */
    private fun showNightModeToast(enabled: Boolean) {
        val base = getString(
            R.string.player_toast_night_mode,
            getString(if (enabled) R.string.player_on else R.string.player_off)
        )
        val returning = !enabled && NightModeRules.passthroughReturning(
            outputMode = AppPreferences.getAudioOutput(this),
            tuningNeutral = effectiveAudioTuningNeutral()
        )
        val text = if (returning) {
            getString(R.string.player_toast_passthrough_returning, base)
        } else {
            base
        }
        showToast(text, 2_500L)
    }

    /** C5: live strength change, re-issuing af + audio-spdif together. */
    internal fun chooseNightStrength(strength: String) {
        val normalized = NightStrength.fromStored(strength)
        AppPreferences.setAudioNightStrength(this@MpvPlayerActivity, normalized.stored)
        PlayerAudioTuning.nightStrength = normalized
        surface?.setNightStrength(normalized)
        refreshSettings()
    }

    private fun observeSyncedAudioNightStrength() {
        lifecycleScope.launch {
            AppPreferences.observeAudioNightStrength(this@MpvPlayerActivity).collect {
                val strength = NightStrength.fromStored(it)
                PlayerAudioTuning.nightStrength = strength
                surface?.setNightStrength(strength)
                refreshSettings()
            }
        }
    }

    private fun observeSyncedVisualNight() {
        lifecycleScope.launch {
            AppPreferences.observeVisualNight(this@MpvPlayerActivity).collect {
                applyVisualNightOverlay()
            }
        }
        // C6: the schedule window can open or close while playback stays open.
        lifecycleScope.launch {
            while (true) {
                delay(60_000L)
                applyVisualNightOverlay()
            }
        }
    }

    private var visualNightOverlay: View? = null

    private fun installVisualNightOverlay() {
        if (visualNightOverlay != null) return
        val root = findViewById<FrameLayout>(R.id.mpv_root)
        val overlay = View(this).apply {
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
        }
        root.addView(overlay, 1)
        visualNightOverlay = overlay
        applyVisualNightOverlay()
    }

    private fun applyVisualNightOverlay() {
        val overlay = visualNightOverlay ?: return
        val now = java.util.Calendar.getInstance()
        val nowMinutes = NightModeRules.minutesOfDay(
            now.get(java.util.Calendar.HOUR_OF_DAY),
            now.get(java.util.Calendar.MINUTE)
        )
        val active = NightModeRules.visualNightActive(
            enabled = AppPreferences.getVisualNightEnabled(this),
            nowMinutes = nowMinutes,
            startMinutes = AppPreferences.getVisualNightScheduleStart(this),
            endMinutes = AppPreferences.getVisualNightScheduleEnd(this)
        )
        if (!active) {
            overlay.visibility = View.GONE
            return
        }
        overlay.visibility = View.VISIBLE
        overlay.setBackgroundColor(
            NightModeRules.visualNightOverlayColor(
                active = true,
                dimPercent = AppPreferences.getVisualNightDim(this),
                warmthPercent = AppPreferences.getVisualNightWarmth(this)
            )
        )
    }

    private fun restateAudioChainForAudioChange() {
        val outputMode = AppPreferences.getAudioOutput(this)
        val neutral = effectiveAudioTuningNeutral()
        val night = AppPreferences.getAudioNightMode(this)
        surface?.setAudioOutput(outputMode, neutral)
        val nowDecoding = MpvAudioChains.requiresDecode(outputMode, neutral, night)
        if (nowDecoding == sessionAudioDecodeRequired) return
        val codec = runCatching { surface?.fileReport()?.audioCodec }.getOrNull()
        val bitstreamCapable = codec == null || AudioOutputRules.isBitstreamCapable(codec)
        val shouldReload = AudioOutputRules.shouldRestateAudioChain(
            decoding = nowDecoding,
            tunneled = false,
            bitstreamCapable = bitstreamCapable,
            tunnelEligible = false
        )
        sessionAudioDecodeRequired = nowDecoding
        if (!shouldReload) return
        reloadCurrentSourceForAudioRestate()
    }

    private fun reloadCurrentSourceForAudioRestate() {
        val url = currentUrl
        val view = surface ?: return
        if (url.isBlank() || !fileLoaded) return
        val resumeAt = runCatching { view.positionMs() }
            .getOrDefault(positionMs)
            .coerceAtLeast(0L)
        val wasPaused = view.isPaused()
        hideEndPanels()
        positionMs = 0L
        startPositionMs = resumeAt
        endedHandled = false
        endDeclared = false
        hideMpvBuffering()
        if (wasPaused) view.setPaused(true)
        armOpenBudget()
        loadMpv(
            view,
            MpvPlayerView.LoadRequest(
                url = url,
                headers = streamHeaders,
                audioUrl = currentAudioUrl,
                startPositionMs = resumeAt
            )
        )
    }

    /**
     * The buffering profile is a global choice, not a per-title one: it is about
     * what the box and the connection can do, which does not change with the
     * show. mpv takes it from the next file it opens (see
     * [MpvPlayerView.setBufferMode]), so the note under the row says so.
     */
    internal fun chooseBufferMode(mode: Int) {
        playerKidsGate.gate(this, PlayerKidsGateRules.KEY_BUFFER) {
            AppPreferences.setDefaultBufferMode(this@MpvPlayerActivity, mode)
            surface?.setBufferMode(mode)
            refreshSettings()
        }
    }

    internal fun chooseSubtitlePosition(position: Int) {
        subtitlePosition = position
        AppPreferences.setDefaultSubtitlePosition(this, position)
        applySubtitleAppearanceNow()
        refreshSettings()
    }

    internal fun chooseAspect(index: Int) {
        resizeModeIndex = AspectRatioRules.clamp(index)
        com.kennyb1201.kbstream.data.player.PlaybackDecisionDiagnostics.recordAspect(resizeModeIndex)
        surface?.setAspectMode(resizeModeIndex)
        // Per title, like the languages: Settings' aspect row stays the global
        // default for shows without an override.
        PlayerTitlePrefs.remember(
            this,
            titleKey,
            (PlayerTitlePrefs.get(this, titleKey) ?: PlayerTitlePrefs.Prefs())
                .copy(aspectRatio = index)
        )
        updateControlsInfo()
        refreshSettings()
    }

    internal fun chooseSpeed(speed: Float) {
        playbackSpeed = speed
        surface?.setSpeed(speed.toDouble())
        // G1: profile-scoped, so the next episode/title keeps this speed.
        AppPreferences.setPlaybackSpeed(this, speed)
        updateControlsInfo()
        refreshSettings()
    }

    internal fun chooseHardwareDecoding(enabled: Boolean) {
        AppPreferences.setMpvHardwareDecoding(this, enabled)
        surface?.setHardwareDecoding(enabled)
        refreshSettings()
    }

    /** Drops this title's remembered choices and goes back to the defaults. */
    internal fun forgetThisTitle() {
        PlayerTitlePrefs.forget(this, titleKey)
        audioLanguage = ""
        subtitleLanguage = ""
        subtitlesOff = false
        subtitleTrackSignature = ""
        audioTrackSignature = ""
        audioDelayMs = 0
        subtitleOffsetMs = 0
        // The aspect override is dropped with the rest, so the picture goes
        // back to the global default.
        resizeModeIndex = AppPreferences.getDefaultAspectRatio(this)
        surface?.setAspectMode(resizeModeIndex)
        // Audio tuning goes back to the global defaults with the rest: the
        // three knobs belong to this title and nothing else here.
        audioDownmix = -1
        audioDialogueBoost = -1
        audioVolumeBoostDb = -1
        surface?.setAudioDelayMs(0)
        surface?.setSubtitleDelayMs(0)
        surface?.setDownmix(effectiveAudioDownmix())
        surface?.setDialogueBoost(effectiveAudioDialogueBoost())
        surface?.setVolumeBoostDb(effectiveAudioVolumeBoost())
        restateAudioChainForAudioChange()
        surface?.setLanguagePreferences(
            AppPreferences.getPreferredAudioLanguage(this),
            AppPreferences.getPreferredSubtitleLanguage(this)
        )
        surface?.selectAudioLanguage(effectiveAudioLanguage())
        surface?.selectSubtitleLanguage(effectiveSubtitleLanguage())
        refreshSettings()
    }

    // --- End of episode: the Up Next card ----------------------------------

    /**
     * Raises the end-of-episode panel as the credits roll rather than waiting
     * for the file to end, at the point the user set for the panel this session
     * will raise - the Up Next card for a series episode, the credits
     * recommendations for anything else - or at the title's own credits marker
     * when IntroDB has one, exactly as the main player times it.
     */
    private fun maybeTriggerEndPanels(position: Long, duration: Long) {
        if (endPanelsShown || endedHandled || duration <= 0L) return
        // A sleep timer armed to stop at the end of this episode suppresses the
        // card entirely, exactly as it does in the main player: offering PLAY
        // NEXT while the timer is about to end the session is a promise this
        // player cannot keep.
        if (sleepTimerBlocksAutoAdvance(SleepTimer.state.value)) return
        // Both panels switched off: nothing to raise, so the file runs to its
        // own end instead - but the PRELOAD is not a panel, so with it on the
        // point below still fires and the next episode is ready even for a
        // viewer who never sees a card (see [showEndPanels]).
        if (!AppPreferences.getNextEpisodePopup(this) &&
            !AppPreferences.getBecauseYouWatched(this) &&
            !AppPreferences.getPrewarmNextEpisode(this)
        ) return
        val triggerAt = endPanelTriggerMs(duration)
        // A clip shorter than the point would otherwise pop the panel the moment
        // playback starts: onPlaybackEnded covers that case instead.
        if (triggerAt <= 0L) return
        maybeWarmBecauseYouWatched(position, duration, triggerAt)
        if (position < triggerAt) return
        showEndPanels()
    }

    /** Once-per-session BYW prefetch, enabled only, in-app engines only. */
    private fun maybeWarmBecauseYouWatched(pos: Long, dur: Long, triggerAt: Long) {
        if (bywWarmStarted || bywDismissed) return
        if (!AppPreferences.getBecauseYouWatched(this)) return
        if (!bywWarmDue(pos, dur, triggerAt)) return
        bywWarmStarted = true
        val identity = bywIdentityToken(parentId, parentType, season, episode)
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "byw warm started s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
        )
        lifecycleScope.launch {
            val plan = withContext(Dispatchers.IO) {
                val tmdb = runCatchingCancellable { tmdbId() }.getOrNull()
                    ?: return@withContext null
                buildBywPanelPlan(
                    ctx = this@MpvPlayerActivity,
                    tmdbId = tmdb,
                    mediaType = bywMediaType(parentType),
                    title = itemName,
                    parentId = parentId,
                    season = season,
                    episode = episode,
                    kidsMaxAge = activeKidsMaxAge()
                )
            }
            val current = bywIdentityToken(parentId, parentType, season, episode)
            if (plan == null || plan.picks.isEmpty() || bywDismissed || endPanelsShown || current != identity) {
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "byw warm discarded s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
                )
                return@launch
            }
            bywWarmPlan = plan
            bywWarmIdentity = identity
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "byw warm ready s=${season ?: "-"} e=${episode ?: "-"} " +
                    "picks=${plan.picks.size} pool=${plan.pool.size}"
            )
        }
    }

    /**
     * When the end-of-episode panel opens, in milliseconds into the file.
     *
     * The percentage is picked for the panel this session will actually raise,
     * so setting one panel's point earlier cannot drag the other's earlier too.
     *
     * A title's own credits marker beats that percentage: it is a fact about the
     * file, and it is what makes the panel land as the credits start rather than
     * at a percentage that happens to fall mid-scene. Same two constants the
     * main player uses, so the engines cannot disagree about where the credits
     * begin.
     */
    private fun endPanelTriggerMs(durationMs: Long): Long {
        val isEpisode = season != null && episode != null
        val point = if (isEpisode && AppPreferences.getNextEpisodePopup(this)) {
            AppPreferences.getNextEpisodePopupPointTenths(this)
        } else {
            AppPreferences.getBecauseYouWatchedPointTenths(this)
        }
        val percentTrigger =
            (durationMs - durationMs * (1_000 - point) / 1_000L).coerceAtLeast(0L)
        // The panel's own eligibility, the same one the main player uses: a
        // movie's credits roll runs past the 10-minute length cap the skip
        // button needs, and that cap is what pushed long-credits titles to the
        // BYW point (spec 2026-11-29). The panel only needs a start.
        val creditsStart = effectiveIntroStamps()
            .filter {
                (it.type == IntroDbMarkerType.Credits ||
                    it.type == IntroDbMarkerType.Outro) &&
                    AutoSkipRules.isPanelCreditsMarker(it, durationMs)
            }
            .minByOrNull { it.startMs }
            ?.startMs
            ?: return percentTrigger
        val markerTrigger = (creditsStart - END_PANEL_CREDITS_LEAD_MS)
            .coerceAtMost(durationMs - END_PANEL_MIN_REMAINING_MS)
        return markerTrigger.coerceAtLeast(0L)
    }

    /**
     * The same decision the main player makes when an episode ends: a next
     * episode that has actually aired raises the Up Next card, and anything else
     * - a movie, a finished finale, an episode that is not out yet - gets the
     * because-you-watched credits recommendations instead. Raised once per
     * session; the air-date gate is the shared helper, so both engines chain to
     * the same place.
     *
     * Either panel can be switched off in Settings, and then it is simply not
     * raised: the session runs out instead.
     */
    private fun showEndPanels(prewarm: Boolean = true) {
        if (endPanelsShown) return
        endPanelsShown = true
        lifecycleScope.launch {
            val target = airedNextEpisodeTarget(
                context = this@MpvPlayerActivity,
                target = nextEpisodeTarget(),
                tmdbId = runCatchingCancellable { tmdbId() }.getOrNull(),
                showId = parentId,
                sessionSeason = season
            )
            if ((target != null || !AppPreferences.getBecauseYouWatched(this@MpvPlayerActivity)) &&
                bywWarmPlan != null
            ) {
                bywWarmPlan = null
                bywWarmIdentity = null
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "byw warm discarded s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
                )
            }
            // The warm belongs to the END OF THE EPISODE, not to the card: it
            // runs whether or not the popup is on, so a viewer who turned the
            // card off still gets the next episode ready (and one pressed
            // earlier than this point cannot be served: the eight-minute add-on
            // window would have expired anyway). Only the playback-end path
            // passes `prewarm = false`.
            if (target != null && prewarm) {
                prewarmNextSources(target.first, target.second)
                prefetchIntroDbNextEpisode(target.first, target.second)
            }
            when {
                target != null && AppPreferences.getNextEpisodePopup(this@MpvPlayerActivity) ->
                    showNextUpPanel(target.first, target.second)

                target == null && AppPreferences.getBecauseYouWatched(this@MpvPlayerActivity) ->
                    showBecauseYouWatchedPanel()

                // Otherwise that panel is switched off, or there is nothing to
                // suggest: nothing is raised, and the credits play out.
            }

            // The next episode's subtitle, fetched while the viewer is still on
            // this one, so that episode's auto-fetch starts with the file
            // already on disk instead of paying for the search and the download
            // at playback start.
            if (target != null) prefetchNextEpisodeSubtitle(target.first, target.second)
        }
    }

    /**
     * The FILE episode the session is on now: the trailing number of
     * [episodeStreamId], which the id invariant keeps in file numbering. A
     * session with no stream id falls back to the TMDB episode mapped through
     * the detected scheme - exact for every kind but a split episode's second
     * file, where the id is the only thing that knows both halves are one
     * episode. Mirrors NativePlayerActivity.currentFileEpisode().
     */
    private fun currentFileEpisode(): Int? {
        val showEpisode = episode ?: return null
        val idEpisode = episodeStreamId
            ?.substringAfterLast(':')
            ?.trim()
            ?.toIntOrNull()
            ?.takeIf { it >= 1 }
        if (idEpisode != null) {
            // Mirrors NativePlayerActivity: an unlearned equivalent-declared
            // file carries the TMDB ask in the id until detection learns the
            // bundle scheme, so the declared file is the cursor then.
            val declaredFile = declaredFileEpisode()
            if (declaredFile != null && declaredFile != idEpisode &&
                !bingeScheme.fileHolds(idEpisode, showEpisode) &&
                bingeScheme.fileHolds(declaredFile, showEpisode)
            ) {
                return declaredFile
            }
            return idEpisode
        }
        return bingeScheme.fileForTmdbEpisode(showEpisode)
    }

    /** The stream id the history row should carry once the scheme is known. */
    private fun watchHistoryStreamId(): String? {
        val current = episodeStreamId ?: return null
        val e = episode ?: return current
        if (bingeScheme == EpisodeScheme.ONE_TO_ONE) return current
        val idEpisode = current.substringAfterLast(':').trim().toIntOrNull() ?: return current
        if (idEpisode != e) return current
        val file = currentFileEpisode() ?: return current
        if (file == idEpisode) return current
        return current.substringBeforeLast(':') + ":" + file
    }

    /** The file number the playing row's own name declares, if any. */
    private fun declaredFileEpisode(): Int? {
        val source = sources.firstOrNull { it.url == currentUrl } ?: return null
        val declared = EpisodeMatch.declaredIn(detectionFileName())
            ?: EpisodeMatch.declared(source)
            ?: return null
        if (declared.season != null && season != null && declared.season != season) return null
        return declared.episode.takeIf { it >= 1 }
    }

    /**
     * Reads the show's detected scheme (see NativePlayerActivity.initBingeScheme):
     * a show this device has played before starts on the right file instead of
     * re-learning the mapping from whichever file it happens to open.
     */
    private fun initBingeScheme() {
        schemeStoreKey = PlaybackHistoryIds.schemeStoreKey(
            parentId,
            episodeStreamId,
            resolvedTmdbId
        )
        bingeScheme = EpisodeSchemeStore.get(this, schemeStoreKey)
    }

    /**
     * The TMDB runtime of the episode playing now, in milliseconds, or null when
     * nothing trustworthy says: the launch's own runtime, TMDB's `runtime` for
     * this episode, or the show's average `episode_run_time`. Resolved at most
     * once per session - this is reached from the progress tick, and a runtime
     * that is unknown now is unknown a second later too.
     */
    /**
     * The length to hand the NEXT episode's resolve.
     *
     * This engine has no next-episode object to read a runtime from (the main
     * player's advance does), and the handoff is built synchronously, so the
     * value carried here was simply null - which turns off the ranker's density
     * scoring for every auto-advance this engine makes. The episode playing now
     * is the same show's own number, and that is what the ranker divides a
     * file's size by; null only when the session knows nothing at all.
     */
    private fun nextEpisodeRuntimeProxy(): Int? =
        currentEpisodeRuntimeMinutes?.takeIf { it > 0 } ?: launchRuntimeMinutes

    private suspend fun currentEpisodeTmdbRuntimeMs(): Long? {
        launchRuntimeMinutes?.let { return it * 60_000L }
        val showSeason = season ?: return null
        val showEpisode = episode ?: return null
        if (currentEpisodeRuntimePrefetched) {
            return currentEpisodeRuntimeMinutes?.takeIf { it > 0 }?.let { it * 60_000L }
        }
        currentEpisodeRuntimePrefetched = true
        val minutes = withContext(Dispatchers.IO) {
            val repo = tmdbRepository
            val tmdb = tmdbId()
            val fromSeason = tmdb?.let { id ->
                runCatchingCancellable {
                    repo.getSeasonEpisodes(id, showSeason, parentId)
                }.getOrNull()
                    ?.firstOrNull { it.episodeNumber == showEpisode }
                    ?.runtimeMinutes
                    ?.takeIf { it > 0 }
            }
            fromSeason ?: runCatchingCancellable {
                repo.fetchEnrichedMetaCached(parentId, parentType, full = false)
                    ?.episodeRunTime
                    ?.firstOrNull { it > 0 }
            }.getOrNull()
        }
        currentEpisodeRuntimeMinutes = minutes
        return minutes?.takeIf { it > 0 }?.let { it * 60_000L }
    }

    /**
     * The file name of the source playing now, for the scheme detector: the
     * launch's own row for [currentUrl], read through
     * [Stream.detectionFileName]. Null when the row named nothing (a bare
     * `stream_url`), which the detector reads as "no filename signal".
     */
    private fun detectionFileName(): String? =
        sources.firstOrNull { it.url == currentUrl }?.detectionFileName()

    /**
     * Reads the file that is playing against the episode TMDB says it is, and
     * remembers what that says about the show (see EpisodeScheme.detect). Runs
     * from the progress tick, so it does nothing until a signal exists, and at
     * most once per file. Mirrors NativePlayerActivity.maybeDetectScheme().
     *
     * Two signals, and only one of them needs a duration. A name that says the
     * file holds `E01E02` is a statement about the file, so it is read as soon
     * as the session has one - and it skips the TMDB runtime lookup entirely,
     * since the name outranks it. Without such a name this is the old wait: a
     * duration and a runtime both have to exist before anything is committed,
     * so a tick that knows neither leaves the file undetected rather than
     * pinning it to 1:1.
     */
    private fun maybeDetectScheme() {
        val sid = episodeStreamId ?: return
        if (schemeDetectedForFileId == sid) return
        val fileMs = durationMs
        val fileName = detectionFileName()
        val fromName = bundledEpisodeCount(fileName)
        if (fileMs <= 0L && fromName == null) return
        // Without a filename-bundle signal, a duration is only evidence about
        // the FILE once the file has actually opened and played ([fileLoaded] -
        // the flag this activity already keeps for "the file ever opened").
        // A duration read before that describes the open attempt, not the
        // media, and committing a scheme from it is one of the ways this show's
        // numbering got poisoned. An early return, not a skip: the progress tick
        // re-reads this, so the commit waits until there is a file to trust.
        if (fromName == null && !fileLoaded) return
        lifecycleScope.launch {
            if (schemeStoreKey == null) {
                schemeStoreKey = PlaybackHistoryIds.schemeStoreKey(
                    parentId,
                    episodeStreamId,
                    tmdbId()
                )
                bingeScheme = EpisodeSchemeStore.get(this@MpvPlayerActivity, schemeStoreKey)
            }
            val tmdbMs = if (fromName != null) {
                0L
            } else {
                currentEpisodeTmdbRuntimeMs() ?: return@launch
            }
            // The tick that started this coroutine may have been for a file the
            // session has already left, so the guard is re-read inside.
            if (schemeDetectedForFileId == sid) return@launch
            // Same rule as the main player (RowMediaType.schemeCommitRefusal): a
            // row proved to be a film, or a bundle that starts at another
            // episode, is not evidence about this session's episode. The guard
            // SKIPS the commit and leaves the stored scheme alone.
            val detected = EpisodeScheme.detect(fileMs, tmdbMs, fileName)
            // A3: a full-length play that detects 1:1 clears a stored split
            // scheme before the next source query can use it.
            if (detected.kind == SchemeKind.ONE_TO_ONE) {
                val stored = EpisodeSchemeStore.get(this@MpvPlayerActivity, schemeStoreKey)
                if (stored.kind != SchemeKind.ONE_TO_ONE) {
                    EpisodeSchemeStore.clear(this@MpvPlayerActivity, schemeStoreKey)
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "scheme cleared for $sid: full-length play detected 1:1"
                    )
                }
            }
            val refusal = RowMediaType.schemeCommitRefusal(
                stream = sources.firstOrNull { it.url == currentUrl },
                contentType = parentType,
                streamId = sid,
                runtimeMinutes = tmdbMs.takeIf { it > 0L }?.let { (it / 60_000L).toInt() },
                sessionEpisode = episode,
                fileName = fileName,
                sessionSeason = season,
                detectedScheme = detected,
                fileDurationMs = fileMs,
                tmdbRuntimeMs = tmdbMs,
                showTitle = itemName.takeIf { it.isNotBlank() }
            )
            // Marked detected either way: the answer cannot change while this
            // file plays, so the tick must not re-run the TMDB lookup every
            // second in the hope of a different verdict.
            schemeDetectedForFileId = sid
            if (refusal != null) {
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "scheme not stored for $sid: $refusal"
                )
                return@launch
            }
            bingeScheme = detected
            EpisodeSchemeStore.put(this@MpvPlayerActivity, schemeStoreKey, detected)
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "scheme ${detected.encode() ?: "1:1"} for $sid " +
                    "(file=${fileMs}ms tmdb=${tmdbMs}ms " +
                    "name=${fileName?.take(80) ?: "-"})"
            )
        }
    }

    /**
     * The TMDB episodes the file that just finished covered: one for every
     * scheme but SEGMENTS_PER_FILE, which holds its own factor. Without this the
     * second segment of a doubled file is never marked and the tracker keeps
     * offering it. Anchored on the FILE cursor, not the session's TMDB label,
     * for the same reason as the main player: a session entered at a non-first
     * segment would otherwise mark the wrong episodes. Mirrors
     * NativePlayerActivity.coveredTmdbEpisodes().
     */
    private fun coveredTmdbEpisodes(tmdbEpisode: Int): List<Int> {
        val fileEpisode = currentFileEpisode() ?: tmdbEpisode
        return bingeScheme.episodesOfFileClamped(fileEpisode, totalEpisodesInSeason)
    }

    /**
     * The episode the end of a session should chain into: the next one, or the
     * first of the next season when this was the season's last. Mirrors
     * NativePlayerActivity.nextEpisodeTarget() so both engines chain alike,
     * including the detected episode scheme's own arithmetic.
     */
    private fun nextEpisodeTarget(): Pair<Int, Int>? {
        val showSeason = season ?: return null
        val showEpisode = episode ?: return null
        val fileEpisode = currentFileEpisode() ?: showEpisode
        // The label of the next FILE, not the session's label plus the factor:
        // the two differ for a session entered at a non-first segment. See
        // NativePlayerActivity.nextEpisodeTarget().
        val nextEpisode = bingeScheme.labelForFile(fileEpisode + 1)
        val maxEpisodes = totalEpisodesInSeason
        return if (maxEpisodes != null && nextEpisode > maxEpisodes) {
            (showSeason + 1) to 1
        } else {
            showSeason to nextEpisode
        }
    }

    /**
     * The FILE number for a target the labels call [targetEpisode]. The
     * arithmetic next episode is wherever the file cursor goes (the second half
     * of the episode already playing, when two files share one); any other
     * target is the file that HOLDS that TMDB episode. Mirrors
     * NativePlayerActivity.nextFileEpisodeFor().
     */
    private fun nextFileEpisodeFor(targetSeason: Int, targetEpisode: Int): Int {
        val showSeason = season
        val showEpisode = episode
        if (showSeason != null && showEpisode != null && targetSeason == showSeason) {
            val fileEpisode = currentFileEpisode() ?: showEpisode
            val (nextFile, nextEpisode) = bingeScheme.advance(fileEpisode, showEpisode)
            if (nextEpisode == targetEpisode) return nextFile
        }
        return bingeScheme.fileForTmdbEpisode(targetEpisode)
    }

    /** Fills and shows the card, then arms its countdown. */
    private fun showNextUpPanel(targetSeason: Int, targetEpisode: Int) {
        // Raising Next Up takes ownership away from any older BYW/actor exit.
        BywHandoff.clear(this)
        ActorHandoff.clear(this)
        // No warm here any more (2026-12-06): [showEndPanels] runs it before the
        // card is drawn, so switching the popup off cannot switch the preload
        // off with it (see the main player's identical move). The handoff itself
        // is MainActivity's, whatever engine drew this episode.
        val panel = nextUpPanel ?: return
        // A side panel left up would keep the D-pad (see closePanelsForEndCard).
        closePanelsForEndCard()
        pendingNextSeason = targetSeason
        pendingNextEpisode = targetEpisode
        pendingNextEpisodeName = null
        pendingNextEpisodeOverview = null

        // The session's name can be an internal id when the card that launched
        // it had no name of its own and enrichment failed (see
        // upNextPlayerDisplayName, which stops that at the sending end - this is
        // the receiving belt-and-braces, for a name that arrived by another
        // route: a persisted NextEpisodeResult, a deep link, the picker). An id
        // printed as the show title is worse than saying nothing, because the
        // "Season 4 • Episode 41" line below still says what is coming.
        if (looksLikeRawMediaId(itemName, hasArtwork = !(backdropUrl ?: itemPoster).isNullOrBlank())) {
            nextUpShowTitle?.visibility = android.view.View.GONE
        } else {
            nextUpShowTitle?.visibility = android.view.View.VISIBLE
            nextUpShowTitle?.text = itemName
        }
        nextUpEpisodeLabel?.text = getString(R.string.player_season_1_value_episode_2_value, targetSeason.toString(), targetEpisode.toString())
        // The Up Next card's title is the same label the chrome prints (audit
        // 2026-11-30, P2).
        nextUpEpisodeTitle?.text = PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode)
        nextUpCountdown?.text = ""

        // The show's art first, swapped for the episode's own still when TMDB
        // answers - the same order the main player's card uses. Clipped at the
        // viewer's Poster Edges setting, like every poster in the app.
        nextUpThumb?.let { clipToPosterEdge(it) }
        val initialThumb = backdropUrl ?: itemPoster
        if (!initialThumb.isNullOrBlank()) {
            runCatching { nextUpThumb?.load(initialThumb) }
        } else {
            nextUpThumb?.setImageDrawable(null)
        }

        panel.alpha = hdrDimAlpha
        panel.visibility = View.VISIBLE
        btnNextPlay?.requestFocus()

        if (AppPreferences.getAutoPlayNext(this)) {
            val threshold = AppPreferences.getStillThereEpisodes(this).toInt()
            val autoAdvanced = AppPreferences.getConsecutiveAutoplays(this)
            if (AppPreferences.getStillTherePrompt(this) && autoAdvanced >= threshold) {
                // Binge watchdog: this many unattended episodes in a row, so hold
                // here and make the viewer confirm they are awake.
                nextUpCountdownHeld = false
                nextUpCountdownRemaining = 0
                nextUpCountdown?.text = getString(R.string.player_are_you_still_there_press_play_next)
                nextUpCountdown?.setTextColor(themeAccentColor(this))
                nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
                return
            }
            armNextUpAutoAdvance(remainingMs = (durationMs - positionMs).coerceAtLeast(0L))
        } else {
            nextUpCountdownHeld = false
            nextUpCountdownRemaining = 0
            nextUpCountdown?.text = getString(R.string.player_play_next_to_continue_or_press_back)
        }

        fetchNextEpisodeDetails(targetSeason, targetEpisode)
    }

    /**
     * Arms the auto-advance. Held while the episode still has more than
     * [NEXT_UP_HOLD_THRESHOLD_MS] to run, so the countdown cannot cut the last
     * minute off it - the card is already up during the credits.
     */
    private fun armNextUpAutoAdvance(remainingMs: Long) {
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        if (remainingMs > NEXT_UP_HOLD_THRESHOLD_MS) {
            nextUpCountdownHeld = true
            nextUpCountdown?.text = getString(R.string.player_playing_next_when_this_episode_ends)
            nextUpCountdown?.setTextColor(getColor(R.color.kb_text_lo))
            nextUpCountdownBar?.progress = 0
            return
        }
        nextUpCountdownHeld = false
        nextUpCountdownRemaining = NEXT_UP_COUNTDOWN_SECONDS
        nextUpCountdown?.text = getString(R.string.player_playing_next_in_1_value, nextUpCountdownRemaining.toString())
        nextUpCountdown?.setTextColor(getColor(R.color.kb_text_lo))
        nextUpCountdownBar?.max = NEXT_UP_COUNTDOWN_SECONDS
        nextUpCountdownBar?.progress = NEXT_UP_COUNTDOWN_SECONDS
        nextUpCountdownHandler.postDelayed(nextUpCountdownRunnable, 1_000L)
    }

    /** Hands the pending episode to MainActivity, the way the main player does. */
    private fun advanceToPendingNext(fromCountdown: Boolean = false) {
        val showSeason = pendingNextSeason ?: return
        val showEpisode = pendingNextEpisode ?: return
        launchNextEpisode(
            showSeason,
            showEpisode,
            pendingNextEpisodeOverview,
            fromCountdown = fromCountdown
        )
    }

    /**
     * Best effort: the next episode's real name and still from TMDB, so the card
     * offers something concrete instead of just S#E#. Same source and same
     * fields the main player's card uses; a miss leaves the episode code in
     * place, which is what that card shows while it is still fetching.
     */
    private fun fetchNextEpisodeDetails(targetSeason: Int, targetEpisode: Int) {
        lifecycleScope.launch {
            val tmdb = withContext(Dispatchers.IO) {
                runCatchingCancellable { tmdbId() }.getOrNull()
            } ?: return@launch
            val nextEp = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    tmdbRepository
                        .getSeasonEpisodes(tmdb, targetSeason, parentId)
                }.getOrNull()?.firstOrNull { it.episodeNumber == targetEpisode }
            } ?: return@launch
            if (nextUpPanel?.visibility != View.VISIBLE) return@launch
            pendingNextEpisodeName = nextEp.name
            pendingNextEpisodeOverview = nextEp.overview?.takeIf { it.isNotBlank() }
            // Spoiler-free mode. The panel offers the episode the viewer has NOT
            // reached, so the name just resolved and a frame from it are what
            // the mode hides; the panel keeps the show's artwork (loaded when it
            // was raised) and the S#E# line, so it still says which episode is
            // coming without saying which one it is. The handoff values above
            // stay whole - they are what that episode's own session opens with,
            // not what is drawn here.
            val hideNextEpisode = com.kennyb1201.kbstream.data.spoiler.SpoilerFree
                .hidesIdentity(
                    enabled = AppPreferences.getSpoilerFree(this@MpvPlayerActivity),
                    // Not watched, not started: the viewer is at the end of the
                    // episode before it. A rewatch is the only case where they
                    // have seen it, and there the cost is a number.
                    watched = false,
                    started = false
                )
            nextUpEpisodeTitle?.text =
                if (hideNextEpisode) {
                    PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode)
                } else {
                    nextEp.name ?: PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode)
                }
            if (!hideNextEpisode) {
                nextEp.thumbnail?.takeIf { it.isNotBlank() }?.let { still ->
                    runCatching { nextUpThumb?.load(still) }
                }
            }
        }
    }

    // --- Because you watched (end credits) ---

    /**
     * Raises the credits recommendations: TMDB picks for the title that just
     * finished, each with PLAY (resolve the top stream, straight into the next
     * playback) and DETAILS (deep-link into the catalog detail screen). Runs
     * only when there is no aired episode to chain, so the Up Next card keeps
     * owning the series flow, and the row comes from the shared
     * [BecauseYouWatchedUi] so it looks and drives like the main player's.
     */
    private fun showBecauseYouWatchedPanel() {
        val ui = bywUi
        // Never bound, or already answered: nothing to raise. Deliberately not
        // an exit - the panel opens while the credits are still rolling, and
        // closing the session there would cut them short.
        if (ui == null || bywDismissed) return
        // A side panel left up would keep the D-pad (see closePanelsForEndCard).
        closePanelsForEndCard()
        val warmIdentity = bywIdentityToken(parentId, parentType, season, episode)
        val warmPlan = bywWarmPlan
        val warmMatches = warmPlan != null && bywWarmIdentity == warmIdentity
        if (warmPlan != null && !warmMatches) {
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "byw warm discarded s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
            )
        }
        bywWarmPlan = null
        bywWarmIdentity = null
        // The picks are fetched BEFORE the panel is raised.
        //
        // It used to open on the spot and fill in a few seconds later, because
        // the TMDB round-trip behind build() ran after show(): the field report
        // of a BYW panel that "pops up blank for 3 to 7 seconds and then fills
        // in". Nothing is raised now when there is nothing to suggest - the
        // credits simply keep playing full screen - so the panel can never be
        // seen as an empty box.
        lifecycleScope.launch {
            val plan: BywPanelPlan = withContext(Dispatchers.IO) {
                val tmdb = runCatchingCancellable { tmdbId() }.getOrNull()
                    ?: return@withContext BywPanelPlan(null, emptyList())
                if (warmMatches && warmPlan != null) {
                    BywPanelPlan(
                        finished = finishedTitleFor(
                            this@MpvPlayerActivity,
                            tmdb,
                            bywMediaType(parentType),
                            itemName
                        ),
                        picks = warmPlan.picks,
                        pool = warmPlan.pool
                    )
                } else {
                    val all = buildBecauseYouWatchedPicks(
                        this@MpvPlayerActivity,
                        tmdb,
                        bywMediaType(parentType),
                        activeKidsMaxAge(),
                        episodePeople = episodePeopleFor(parentId, season, episode),
                        takeAll = true
                    )
                    BywPanelPlan(
                        // The finished title's identity, resolved with the picks: the
                        // panel's thumbs write for it, and its IMDB flavor is the one
                        // lookup this adds (bounded - see finishedTitleFor).
                        finished = finishedTitleFor(
                            this@MpvPlayerActivity,
                            tmdb,
                            bywMediaType(parentType),
                            itemName
                        ),
                        picks = all.take(BYW_PICK_COUNT),
                        pool = all.drop(BYW_PICK_COUNT)
                    )
                }
            }
            val picks = plan.picks

            if (picks.isEmpty() || bywDismissed) {
                if (warmMatches) {
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "byw warm discarded s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
                    )
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                // The panel is only ever raised for a title the session has
                // finished with, so the episode MUST already be filed as
                // watched: the two systems that stand behind "watched" - the
                // local history row and the tracker push - were told by the
                // completion this session wrote. This line is the assertion the
                // field report asked for ("BYW appeared but the episode is not
                // marked watched"): a capture showing `byw shown` with
                // `filed=false` is that inconsistency, caught the moment it
                // happens rather than weeks later on Continue Watching.
                if (!completionFiled) {
                    Log.w(
                        TAG,
                        "BYW raised without a filed completion for ${historyId} " +
                            "(s=${season ?: "-"} e=${episode ?: "-"}); the episode is " +
                            "not marked watched"
                    )
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "byw shown filed=false s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
                    )
                } else {
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "byw shown filed=true s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
                    )
                }
                if (warmMatches) {
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "byw warm consumed s=${season ?: "-"} e=${episode ?: "-"} id=$historyId"
                    )
                }
                ui.show(itemName, plan.finished)
                // The credits themselves are still rolling: shrink the video
                // into the corner so the picks get the screen, and take the
                // chrome down with it - the panel owns the remote while it is
                // up.
                removeAutoHide()
                setControlsVisible(View.GONE)
                enterCreditsMode()
                // Filled in the same turn as the raise, so there is no frame in
                // which the panel is up with an empty row. Park focus inside the
                // panel immediately, like the External engine: build()'s posted
                // first-card focus can lose the race to overlay/skip-prompt focus
                // moves, and this is what makes the first OK hit the focused pill.
                ui.setPool(plan.pool)
                ui.build(picks)
                ui.focusFirst()
            }
        }
    }

    /**
     * Builds the row once the panel views exist. The cards, the featured strip
     * and the focus rules are the shared panel UI's; this supplies only what is
     * this engine's own - its theme colors, its pill styling, and where PLAY /
     * DETAILS go.
     */
    private fun setupBecauseYouWatched() {
        val panel = becauseYouWatchedPanel ?: return
        val title = bywTitle ?: return
        val row = bywRow ?: return
        bywUi = BecauseYouWatchedUi(
            host = this,
            panel = panel,
            title = title,
            row = row,
            surfaceColor = { playerPanelSurfaceColor(this) },
            raisedColor = { playerPanelRaisedColor(this) },
            applyPill = { pill, selected, focused ->
                applyPillBackground(pill, selected, focused)
            },
            scope = { lifecycleScope },
            onPlay = { pick, imdbId -> bywPlayPick(pick, imdbId) },
            onDetails = { pick, imdbId -> bywOpenDetails(pick, imdbId) },
            toastAlpha = { hdrDimAlpha }
        )
    }

    /**
     * PLAY: hand the pick back unresolved.
     *
     * Which of the two things happens next is the rule PLAY follows everywhere
     * else - auto-select on resolves and plays the best source, off opens the
     * source list - and MainActivity owns that setting. This used to resolve the
     * sources here and hand over the single top stream whatever the setting
     * said, so with auto-select off there was no way to reach the other sources.
     */
    private fun bywPlayPick(pick: BywPick, imdbId: String) {
        bywDismissed = true
        finishWithBywResult(action = "play_now", pick = pick, imdbId = imdbId)
    }

    /** DETAILS: hand the pick back for the catalog's detail screen. */
    private fun bywOpenDetails(pick: BywPick, imdbId: String) {
        bywDismissed = true
        finishWithBywResult(action = "go_details", pick = pick, imdbId = imdbId)
    }

    /**
     * The result contract MainActivity already understands from the main
     * player: "play_now" applies the autoplay rule for the pick (the best
     * source when auto-select is on, the source list when it is off), and
     * "go_details" opens the detail screen.
     */
    private fun finishWithBywResult(
        action: String,
        pick: BywPick,
        imdbId: String
    ) {
        surface?.setPaused(true)
        NextEpisodeResult.clear(this)
        ActorHandoff.clear(this)
        BywHandoff.persist(
            this,
            BywHandoff.PendingByw(
                action = action,
                type = pick.type,
                id = imdbId,
                name = pick.name,
                posterUrl = pick.posterUrl,
                backdropUrl = bywUi?.backdropFor(pick) ?: pick.backdropUrl,
                clearLogoUrl = bywUi?.clearLogoFor(pick)
            )
        )
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: byw persisted action=$action byw_id=$imdbId"
        )
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra("player_result_action", action)
                putExtra("byw_type", pick.type)
                putExtra("byw_id", imdbId)
                putExtra("byw_name", pick.name)
                putExtra("byw_poster", pick.posterUrl)
                // The strip's backdrop / clearlogo, not the pick's own: see
                // BecauseYouWatchedUi.backdropFor / clearLogoFor.
                putExtra("byw_backdrop", bywUi?.backdropFor(pick) ?: pick.backdropUrl)
                putExtra("byw_clearlogo", bywUi?.clearLogoFor(pick))
            }
        )
        finish()
    }

    /**
     * The credits-recommendations arrangement, the same as the main player's:
     * shrink the video (the credits themselves) into the TOP-RIGHT corner so the
     * picks get the screen, and spread the panel across it.
     *
     * The video takes a notch out of the panel's own fill rather than sitting on
     * top of it - it is a SurfaceView, so a panel painted over that corner would
     * hide the credits. The header stops short of the notch (which keeps the
     * header the width it had when the panel sat to the left of a bottom-right
     * video), while the pick row below it gets the full width, so more of the
     * posters fit before the row has to scroll.
     */
    private fun enterCreditsMode() {
        if (creditsModeActive) return
        val panel = becauseYouWatchedPanel ?: return
        val view = surface ?: return
        creditsModeActive = true
        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels
        val pipW = (screenW * 0.32f).toInt()
        val pipH = pipW * 9 / 16
        val margin = (24 * density).toInt()
        (view.layoutParams as? FrameLayout.LayoutParams)?.apply {
            width = pipW
            height = pipH
            gravity = Gravity.TOP or Gravity.END
            setMargins(margin, margin, margin, margin)
        }
        view.requestLayout()

        // The notch is the video plus the gap the panel used to leave between
        // itself and the video: exactly the width the header gives up.
        val inset = pipW + margin
        creditsModePanelParams = panel.layoutParams as? FrameLayout.LayoutParams
        panel.layoutParams = FrameLayout.LayoutParams(
            screenW - margin * 2,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            setMargins(margin, margin, margin, margin)
        }
        bywUi?.setCreditsLayout(inset, pipH)
        panel.requestLayout()
    }

    /** Restores the video to full screen and the panel to its XML box. */
    private fun exitCreditsMode() {
        if (!creditsModeActive) return
        creditsModeActive = false
        bywUi?.setCreditsLayout(0, 0)
        (surface?.layoutParams as? FrameLayout.LayoutParams)?.apply {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.TOP or Gravity.START
            setMargins(0, 0, 0, 0)
        }
        surface?.requestLayout()
        creditsModePanelParams?.let { saved ->
            becauseYouWatchedPanel?.layoutParams = saved
            creditsModePanelParams = null
            becauseYouWatchedPanel?.requestLayout()
        }
    }

    // --- IntroDB: the skip prompt ---

    /**
     * Starts the segment lookup for this session. Called once from onCreate,
     * where the ids and the episode numbers are already known; the rows only
     * matter once the file is open, so there is nothing to wait for.
     *
     * The fetcher handles both id shapes itself - an IMDb id directly, a numeric
     * TMDB id through the secondary source - so this engine hands it what the
     * intent carried and nothing more.
     */
    private fun setupIntroDb() {
        if (isLiveContent) {
            introDbStamps = emptyList()
            introDbEpisodeSets = null
            return
        }
        hiddenSkipSegments = AppPreferences.getHiddenSkipSegments(this)
        introDbPrefetchJob?.cancel()
        introDbPrefetchJob = null
        val request = ++introDbLookupRequest
        val bundleEpisodes = bundledEpisodeNumbers(detectionFileName())?.takeIf { it.size > 1 }
        lifecycleScope.launch {
            // Duration and title are handed to the chain (spec 2026-11-13):
            // SkipDB only shifts a row onto this release when it knows the
            // stream's length, and AniSkip can only be found through the title.
            // G4: mpv reports its duration on file open, so a first lookup
            // before that is retried once with the real length.
            // The Anime Skip client id is read here, off the Activity, because
            // the body below runs on IO.
            val animeSkipClientId =
                AppPreferences.getAnimeSkipClientId(this@MpvPlayerActivity)
            val lookupDurationMs = durationMs.takeIf { it > 0L }
            if (lookupDurationMs != null) introDbDurationRetryDone = true
            val showTitle = itemName.takeIf { it.isNotBlank() }
            val streamId = episodeStreamId
            val resolvedTmdb = resolvedTmdbId
            var loadedSets: List<List<IntroDbStamp>>? = null
            val stamps = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val multi = bundleEpisodes != null && season != null
                    val episodeNumbers: List<Int?> = if (multi) {
                        bundleEpisodes!!
                    } else {
                        listOf(episode)
                    }
                    val perDuration = if (multi) {
                        lookupDurationMs?.let { it / episodeNumbers.size }
                    } else {
                        lookupDurationMs
                    }
                    val loaded = episodeNumbers.map { epNum ->
                        val identity = IntroDbIdentityResolver.resolve(
                            context = this@MpvPlayerActivity,
                            parentId = parentId,
                            season = season,
                            episode = epNum,
                            durationMs = perDuration,
                            episodeStreamId = streamId,
                            resolvedTmdbId = resolvedTmdb
                        )
                        IntroDbLookup.load(
                            this@MpvPlayerActivity,
                            identity,
                            showTitle,
                            animeSkipClientId
                        )
                    }
                    if (multi) {
                        loadedSets = loaded
                        emptyList()
                    } else {
                        loaded.firstOrNull().orEmpty()
                    }
                }
                    .getOrElse { error ->
                        Log.w(TAG, "IntroDB lookup failed", error)
                        emptyList()
                    }
            }
            if (request != introDbLookupRequest) return@launch
            introDbStamps = stamps
            introDbEpisodeSets = loadedSets
            if (stamps.isNotEmpty()) {
                Log.i(TAG, "IntroDB: ${stamps.size} segments for ${itemTitle()}")
            }
        }
    }

    /**
     * G4: mpv's duration arrives on file open. Retry the one duration-blind
     * lookup so SkipDB gets the real stream length instead of a miss.
     */
    private fun maybeLookupIntroDbWithDuration() {
        if (isLiveContent) return
        if (introDbDurationRetryDone) return
        if (durationMs <= 0L) return
        runOnUiThread {
            if (introDbDurationRetryDone) return@runOnUiThread
            introDbDurationRetryDone = true
            setupIntroDb()
        }
    }

    private suspend fun episodeTmdbRuntimeMs(targetSeason: Int, targetEpisode: Int): Long? =
        withContext(Dispatchers.IO) {
            val repo = tmdbRepository
            val tmdb = tmdbId()
            val fromSeason = tmdb?.let { id ->
                runCatchingCancellable {
                    repo.getSeasonEpisodes(id, targetSeason, parentId)
                }.getOrNull()
                    ?.firstOrNull { it.episodeNumber == targetEpisode }
                    ?.runtimeMinutes
                    ?.takeIf { it > 0 }
                    ?.toLong()
            }
            (fromSeason ?: runCatchingCancellable {
                repo.fetchEnrichedMetaCached(parentId, parentType, full = false)
                    ?.episodeRunTime
                    ?.filter { it > 0 }
                    ?.takeIf { it.isNotEmpty() }
                    ?.average()
                    ?.toLong()
            }.getOrNull())?.let { it * 60_000L }
        }

    /** Fires one cancellable next-episode prefetch when the end panel arms (F2.4). */
    private fun prefetchIntroDbNextEpisode(targetSeason: Int, targetEpisode: Int) {
        if (isLiveContent) return
        val showTitle = itemName.takeIf { it.isNotBlank() }
        val animeSkipClientId = AppPreferences.getAnimeSkipClientId(this)
        val streamId = episodeStreamId
        val resolvedTmdb = resolvedTmdbId
        introDbPrefetchJob?.cancel()
        introDbPrefetchJob = lifecycleScope.launch {
            val identity = withContext(Dispatchers.IO) {
                val runtimeMs = episodeTmdbRuntimeMs(targetSeason, targetEpisode)
                    ?: return@withContext null
                IntroDbIdentityResolver.resolve(
                    context = this@MpvPlayerActivity,
                    parentId = parentId,
                    season = targetSeason,
                    episode = targetEpisode,
                    durationMs = runtimeMs,
                    episodeStreamId = streamId,
                    resolvedTmdbId = resolvedTmdb
                )
            } ?: return@launch
            runCatchingCancellable {
                IntroDbLookup.prefetch(
                    this@MpvPlayerActivity,
                    identity,
                    showTitle,
                    animeSkipClientId
                )
            }
        }
    }

    /**
     * Offers the skip prompt for whatever segment the playhead is inside, and
     * skips it outright when the Settings prefs ask for that. Driven from the
     * progress callback rather than a timer of its own: mpv reports the playhead
     * continuously while the file is open, which is exactly the input this needs.
     *
     * Nothing is offered while a panel owns the screen or the seekbar is being
     * dragged: a raised panel already has the credits in hand (it is showing
     * what comes next), it draws over the prompt, and it owns OK - so the prompt
     * there would be a button with no way to press it.
     */
    private fun skipPromptCoveredByPanel(): Boolean =
        nextUpPanel?.visibility == View.VISIBLE || bywUi?.isVisible == true ||
            chrome?.isPanelOpen == true

    private fun updateSkipPrompt(positionMs: Long, durationMs: Long) {
        val bar = chrome ?: return
        if (isLiveContent) {
            if (activeSkipStamp != null) {
                activeSkipStamp = null
                hideSkipPrompt()
            }
            return
        }
        // Only while the file is actually playing. A segment starting at 0 (a
        // recap, usually) would otherwise match during the load splash, when the
        // playhead is still 0 - the prompt must never appear before the first
        // frame. Staying up while paused would fight the pause.
        val offers = fileLoaded &&
            surface?.isPaused() != true &&
            !scrubbing &&
            !settingsOpen
        val active = if (offers) {
            AutoSkipRules.activeSegment(effectiveIntroStamps(), positionMs, durationMs)
        } else {
            null
        }
        if (active == null) {
            dismissedSkipKey = null
        } else if (dismissedSkipKey != null &&
            AutoSkipRules.key(active) != dismissedSkipKey
        ) {
            dismissedSkipKey = null
        }
        val matching = active?.takeIf { AutoSkipRules.key(it) != dismissedSkipKey }
        // Panels suppress the button only; auto-skip still runs under them (A1).
        val covered = skipPromptCoveredByPanel()
        if (matching == activeSkipStamp) {
            if (matching == null || (covered && bar.isSkipIntroVisible)) hideSkipPrompt()
            return
        }
        activeSkipStamp = matching
        if (matching == null) {
            hideSkipPrompt()
            return
        }
        // Auto-skip before showing anything, so a skipped segment never flashes
        // its prompt up: the playhead is past it by the next tick.
        if (autoSkipSegment(matching, durationMs)) return
        if (covered) hideSkipPrompt() else bar.setSkipIntro(
            matching.type.buttonLabel(this),
            skipPromptAnnouncement(this, matching.type, matching.endMs)
        )
    }

    /**
     * The one place the playhead moves with no press. The rules are the shared
     * [AutoSkipRules], so this engine skips exactly what the main player skips -
     * including its refusal to skip a low-confidence crowd-sourced row, and its
     * never-touch list (post-credits scenes and next-episode previews are
     * content the viewer is waiting for, not filler).
     */
    private fun autoSkipSegment(stamp: IntroDbStamp, durationMs: Long): Boolean {
        val settings = AutoSkipRules.Settings(
            skipIntros = AppPreferences.getAutoSkipIntro(this),
            skipCredits = AppPreferences.getAutoSkipCredits(this),
            skipRecaps = AppPreferences.getAutoSkipRecap(this),
            skipOutros = AppPreferences.getAutoSkipOutro(this)
        )
        if (!AutoSkipRules.shouldAutoSkip(stamp, settings, durationMs)) return false
        val key = AutoSkipRules.key(stamp)
        // D3: after Undo the segment is offered as a button, not auto-skipped
        // again on the very next tick.
        if (undoSuppressedAutoSkip.remove(key)) return false
        if (!autoSkippedSegments.add(key)) return false
        seekPastSegment(stamp, durationMs)
        Log.i("INTRO_DB", "auto-skipped ${stamp.type.name} ${stamp.startMs}..${stamp.endMs ?: "eof"}")
        lastAutoSkippedStamp = stamp
        lastAutoSkippedKey = key
        // Clear the active row: if a keyframe lands near the segment end the
        // next tick re-derives it instead of stranding a prompt-less segment.
        activeSkipStamp = null
        // Take the prompt down with it: the segment is behind the playhead now,
        // and the button would otherwise linger over the scene after it.
        hideSkipPrompt()
        // D3: a brief non-focusable notice with Undo; never pauses playback.
        chrome?.showSkipNotice(skipNoticeLabel(this, stamp.type)) { undoAutoSkip(key) }
        return true
    }

    /** D3: Undo seeks back to the segment start and re-offers the button. */
    private fun undoAutoSkip(key: String) {
        val stamp = lastAutoSkippedStamp?.takeIf { lastAutoSkippedKey == key } ?: return
        autoSkippedSegments.remove(key)
        undoSuppressedAutoSkip.add(key)
        dismissedSkipKey = null
        activeSkipStamp = null
        lastAutoSkippedStamp = null
        lastAutoSkippedKey = null
        seekTo(stamp.startMs)
        refreshChapterTitle(stamp.startMs)
    }

    /** D2: Back / swipe dismisses the prompt; the segment stays silent until seek out.
     */
    private fun dismissSkipPrompt(): Boolean {
        val stamp = activeSkipStamp
        if (stamp == null && chrome?.isSkipIntroVisible != true) return false
        if (stamp != null) dismissedSkipKey = AutoSkipRules.key(stamp)
        activeSkipStamp = null
        hideSkipPrompt()
        return true
    }

    /** The prompt's own press: skip the segment the playhead is inside. */
    private fun performSkip() {
        val stamp = activeSkipStamp ?: return
        seekPastSegment(stamp, durationMs)
        activeSkipStamp = null
        hideSkipPrompt()
    }

    /** Long-press on the skip prompt: confirm hiding this wrong-timing segment (F4). */
    private fun showWrongTimingConfirm() {
        val stamp = activeSkipStamp ?: return
        val capturedParent = parentId
        val capturedSeason = season
        val capturedEpisode = episode
        showPlayerConfirmDialog(
            activity = this,
            title = getString(R.string.player_wrong_timing_hide_for_this_episode),
            message = wrongTimingConfirmMessage(this, stamp),
            confirmLabel = getString(R.string.player_wrong_timing_hide_confirm),
            alpha = hdrDimAlpha
        ) {
            playerKidsGate.gate(this, PlayerKidsGateRules.KEY_SKIP_SEGMENTS) {
                hideWrongTimingSegment(stamp, capturedParent, capturedSeason, capturedEpisode)
            }
        }
    }

    private fun hideWrongTimingSegment(
        stamp: IntroDbStamp,
        parent: String,
        stampSeason: Int?,
        stampEpisode: Int?
    ) {
        val suppression = IntroDbSuppression(
            parent,
            stampSeason,
            stampEpisode,
            stamp.type,
            stamp.source,
            System.currentTimeMillis()
        )
        hiddenSkipSegments = hiddenSkipSegments + suppression
        AppPreferences.hideSkipSegment(this, suppression)
        if (activeSkipStamp?.type == stamp.type && activeSkipStamp?.source == stamp.source) {
            dismissedSkipKey = activeSkipStamp?.let { AutoSkipRules.key(it) }
            activeSkipStamp = null
            hideSkipPrompt()
        }
        if (stamp.source == IntroDbSource.AniSkip && !stamp.skipId.isNullOrBlank()) {
            val skipId = stamp.skipId
            lifecycleScope.launch { AniSkipVote.sendDownvote(this@MpvPlayerActivity, skipId) }
        }
    }

    /**
     * Where a skip lands. The shared rule stops *at* a post-credits scene rather
     * than at the end of the file, so skipping the credits never eats the scene
     * the viewer is waiting for.
     */
    private fun seekPastSegment(stamp: IntroDbStamp, durationMs: Long) {
        val target = AutoSkipRules.targetMs(stamp, effectiveIntroStamps(), durationMs)
        seekTo(target)
    }

    /**
     * The one seek entry point: stamps the time so a buffering that follows a
     * jump is not read as the source starving (see [rebufferFollowsSeek]).
     */
    private fun seekTo(position: Long) {
        lastSeekAtMs = System.currentTimeMillis()
        surface?.seekTo(position)
        // C6: every MPV seek repaints the chapter label at its landing position.
        refreshChapterTitle(position)
    }

    /** Follow-seek throttle for a bar drag, the main player's own value. */
    private val TOUCH_FOLLOW_SEEK_MS = 150L

    /**
     * Adaptive source downshift for the MPV engine (see [RebufferDownshift.kt]).
     *
     * The main player reacts to a source that opens and simply cannot keep up;
     * this engine only ever offered the error card's manual "next source"
     * button, so a viewer who fell through to mpv - or picked it deliberately -
     * watched a spinner in slices with no recovery. Same tracker and thresholds,
     * and the switch reuses the ranked list's own [nextSourceOrNull] ladder.
     */
    private fun onMpvBufferingChanged(buffering: Boolean) {
        if (buffering) {
            bufferingStartedAtMs = System.currentTimeMillis()
            return
        }
        val startedAt = bufferingStartedAtMs
        bufferingStartedAtMs = 0L
        if (startedAt == 0L) return
        val stalledMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
        // The session tally comes FIRST, before the downshift's own guards: the
        // INFO panel reports every stall the viewer sat through, including a
        // short blip and a seek's own refill, while the downshift below wants
        // only the stalls that are evidence about the source.
        if (stalledMs > 0L && positionMs > 0L && !endedHandled &&
            errorContainer?.visibility != View.VISIBLE && surface?.isPaused() != true
        ) {
            sessionRebufferCount++
            sessionRebufferTotalMs += stalledMs
        }
        // G3: a live channel has no ranked VOD ladder to step down and must not
        // feed its stalls into the learned bitrate ceiling.
        if (isLiveContent) return
        if (rebufferDownshiftGivenUp) return
        if (rebufferFollowsSeek(startedAt, lastSeekAtMs)) return
        // Only a mid-playback stall counts: the buffer that covers the initial
        // load fires the same callback, and the playhead is still at zero for it.
        if (positionMs <= 0L) return
        if (endedHandled || errorContainer?.visibility == View.VISIBLE) return
        if (surface?.isPaused() == true) return
        if (stalledMs < REBUFFER_DOWNSHIFT_MIN_STALL_MS) return
        val now = System.currentTimeMillis()
        // The duration goes in with the timestamp: one stall this long is
        // conclusive on its own (see REBUFFER_DOWNSHIFT_LONG_STALL_MS), so the
        // MPV engine gets the same fast trigger as the main one.
        rebufferDownshift.record(now, stalledMs)
        if (!rebufferDownshift.due(now)) return
        val stalledCount = rebufferDownshift.count(now)
        val singleLongStall = rebufferDownshift.longStall(now)
        Log.w(
            TAG,
            if (singleLongStall) {
                "Source stalled ${stalledMs}ms in one rebuffer " +
                    "(>= ${REBUFFER_DOWNSHIFT_LONG_STALL_MS}ms) — downshifting to the next source"
            } else {
                "Source rebuffered $stalledCount times in " +
                    "${REBUFFER_DOWNSHIFT_WINDOW_MS / 60_000}min — downshifting to the next source"
            }
        )
        val downshiftFrom = sources.getOrNull(currentSourceIndex)
            ?: sources.firstOrNull { it.url == currentUrl }
        val next = nextSourceOrNull(tab = null, downshiftFrom = downshiftFrom)
        rebufferDownshift.reset()
        if (next == null) {
            rebufferDownshiftGivenUp = true
            return
        }
        // A switch is about to start, so this addon has opened the file and
        // failed to keep up for this title: record the downshift against the
        // TITLE, so the next episode's list (and the picker's order) does not
        // start from the same source again (see SourceAddonMemory). Read before
        // the switch, which re-resolves the on-screen addon identity to the
        // next source's. The in-session behavior is untouched.
        com.kennyb1201.kbstream.data.player.SourceAddonMemory.rememberStalled(
            this,
            parentId,
            currentAddonName
        )
        // ...and dead for the REST of this session too, exactly as the
        // open-failure path marks it: a source that opened and stalled is no
        // more usable than one that never opened, and without this the ladder
        // walks the same addon's OTHER links, each burning a whole three-stall
        // window before the next one is reached.
        SourceAddonSession.markDead(sessionDeadAddons, currentAddonName)
        switchToSource(next, isAutoRecovery = true)
    }

    /**
     * Runs once per file load, MPV_NO_VIDEO_GRACE_MS after it opened.
     *
     * If mpv still reports no video size while the playhead is moving, the file
     * is playing without a picture: a video track this build cannot start, or a
     * container whose video stream mpv skipped. That is a dead source, and the
     * walk to the next one is the same ladder the open-failure and
     * rebuffer-downshift paths use - bounded, so a title whose whole list is
     * like this still lands on the card.
     */
    private val noVideoCheck: Runnable = Runnable {
        if (!fileLoaded) {
            if (!isFinishing && !isDestroyed) {
                handler.postDelayed(noVideoCheck, PlaybackRecoveryRules.MPV_NO_VIDEO_GRACE_MS)
            }
            return@Runnable
        }
        val report = surface?.fileReport()
        val hasVideo = report != null && report.width > 0 && report.height > 0
        if (hasVideo || firstFrameRendered) {
            // A7: actual frames proved this source — the no-video budget resets.
            noVideoSourcesTried = 0
            return@Runnable
        }
        val progressed = (surface?.positionMs() ?: 0L) > 0L
        if (!progressed) {
            // Slow start / paused start: re-arm instead of a one-shot verdict.
            handler.postDelayed(noVideoCheck, PlaybackRecoveryRules.MPV_NO_VIDEO_GRACE_MS)
            return@Runnable
        }
        noVideoSourcesTried += 1
        val advance = PlaybackRecoveryRules.shouldAdvancePastMissingVideo(
            noVideoForMs = PlaybackRecoveryRules.MPV_NO_VIDEO_GRACE_MS,
            sourcesTried = noVideoSourcesTried,
            hasAnotherSource = nextSourceOrNull(tab = null) != null
        )
        Log.w(
            TAG,
            "Source played ${PlaybackRecoveryRules.MPV_NO_VIDEO_GRACE_MS / 1000}s with no video " +
                "frame (${noVideoSourcesTried}/" +
                "${PlaybackRecoveryRules.MAX_MPV_NO_VIDEO_SOURCES}) " +
                "— advance=$advance"
        )
        com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
            com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                cause = "MPV no video after open",
                detail = "video=${report?.videoFormat ?: "none"} " +
                    "audio=${report?.audioCodec ?: "none"} advance=$advance"
            )
        )
        if (!advance) {
            showToast(getString(R.string.player_toast_source_no_picture))
            handler.postDelayed(noVideoCheck, PlaybackRecoveryRules.MPV_NO_VIDEO_GRACE_MS)
            return@Runnable
        }
        SourceAddonSession.markDead(sessionDeadAddons, currentAddonName)
        com.kennyb1201.kbstream.data.player.SourceAddonMemory.rememberFailed(
            this@MpvPlayerActivity,
            parentId,
            currentAddonName
        )
        showToast(getString(R.string.player_toast_source_no_picture_next))
        tryNextSource(tab = null)
    }

    /**
     * Takes the prompt down, handing focus back to the control bar when it held
     * it: a hidden view cannot keep focus, and without a new target the next
     * D-pad press would go nowhere at all.
     */
    private fun hideSkipPrompt() {
        // The shared chrome owns the prompt: it takes the button down and hands
        // focus back to the bar if the prompt held it.
        chrome?.setSkipIntro(null)
    }

    // --- Playback callbacks ------------------------------------------------

    private fun onFileLoaded(mediaTitle: String?) {
        fileLoaded = true
        startPanelColdFillIfNeeded()
        startPanelMoreFromIfNeeded()
        // G4: the file is open and mpv can now report the real length.
        // The file opened inside its budget, so the open clock and the walk's
        // patience with this source both end here (F3a).
        handler.removeCallbacks(openBudgetCheck)
        lastAttemptOutcome =
            attemptOutcome(com.kennyb1201.kbstream.data.addon.hostOfUrl(currentUrl), opened = true)
        // F1: a new file CLOSES the previous file's spurious-pause window; the
        // first PICTURE opens this one's (see onPictureReady - arming here ate
        // the window while a slow source was still buffering, spec audit
        // 2026-11-18, Player M1). Fire OS emits MEDIA_PAUSE around HDMI-CEC and
        // voice-remote activity after the first frame as well as during the
        // load, and the old guard (the playhead had not moved) stopped covering
        // them the moment the file played.
        spuriousPauseGuardUntilMs = 0L
        spuriousPauseGuardArmedForFile = false
        // A file that opens and never produces a video frame is the third way a
        // source is dead here (audit S-F13): audio plays, the screen stays
        // black, and nothing errors, so nothing walked. Armed per file load and
        // cancelled with every switch, so this bounds ONE source's silence
        // rather than the session's.
        handler.removeCallbacks(noVideoCheck)
        handler.postDelayed(noVideoCheck, PlaybackRecoveryRules.MPV_NO_VIDEO_GRACE_MS)
        // The file is open, so mpv can report its chapters; resync (and hide
        // the strip for a file that has none) before the first frame. A new
        // source clears the old file's marks and label first (C6).
        clearChapters()
        chapterResyncs = 0
        syncChapters()
        // HDR-dim (spec 2026-12-08, F7): mpv knows the picture's transfer once
        // the decoder is configured; tried here and again at the first frame,
        // because a slow open can answer nothing at file-loaded.
        applyHdrDim()
        // ...and now that its tracks exist, say so if this box's video output
        // cannot draw them (audit M-F4).
        runOnUiThread { maybeWarnNoSubtitleRendering() }
        // Something opened, so the open-failure budget starts over: a source
        // that fails later in the session gets the same tolerance as the first
        // one, and the ladder only ever bounds a RUN of dead sources.
        openFailureSourcesTried = 0
        // ...and a decoder that DID start proves the box can decode this list,
        // so the decoder walk's budget starts over with it.
        decoderFailureSourcesTried = 0
        runOnUiThread {
            // NOT the splash: see the onPictureReady handler above - the splash
            // stays until mpv has a frame to draw (spec C21).
            updateNowPlayingText()
            updateControlsInfo()
            updatePlayPauseLabel(surface?.isPaused() == true)
        }
        // The tracks exist now, so the remembered ones can actually be selected:
        // the option pass at open time picked a language, this picks the exact
        // track this title was left on.
        applyRememberedTracks()
        // ...and the external subtitle this video was last opened with (see
        // restoreRememberedSubtitle); mpv only accepts a sub-add once the file
        // is open, which is exactly this callback.
        runOnUiThread { restoreRememberedSubtitle() }
        // ...and, when the file carries no subtitle in the preferred language,
        // one pulled from OpenSubtitles (see maybeAutoFetchSubtitle) - the same
        // missing press the main player now fills.
        runOnUiThread { maybeAutoFetchSubtitle() }
        // Scrobble once the file is really open — a stream that never loads
        // must not appear on a tracker as started.
        if (!scrobbleStarted) {
            scrobbleStarted = true
            scrobblePaused = false
            scrobble("start")
        }
        // A timer armed before this file opened (a hand-off mid-session) needs
        // its own tick running now that there is a session to end.
        armSleepTimerTick()
        // Every handoff announces itself. A manual switch used to be the
        // exception because the engine note above the control bar said
        // "switched from ExoPlayer" for it - that note is gone now (the overlay
        // is the badges, see [updateControlsInfo]), so the press is the one
        // thing left to say which engine this is.
        if (isFallbackSession) {
            val hint = when (fallbackReason) {
                FALLBACK_REASON_MANUAL ->
                    getString(R.string.player_backup_hint_manual)
                FALLBACK_REASON_DECODER ->
                    getString(R.string.player_backup_hint_decoder)
                FALLBACK_REASON_SUBTITLE ->
                    getString(R.string.player_backup_hint_subtitle)
                else -> ""
            }
            val suffix = if (hint.isBlank()) "" else " $hint"
            runOnUiThread {
                showToast(
                    getString(R.string.player_toast_continuing_backup, suffix).trim(),
                    5000L
                )
            }
        }
        Log.i(TAG, "playing ${itemTitle()} via MPV (fallback=$isFallbackSession)")
        mediaTitle?.let { Log.i(TAG, "MPV media-title: $it") }
        // The file is open and playing, so the stall watchdog may start judging
        // it (see armStallWatchdog). This is the load-complete arm; the video
        // output's first configuration and a resume arm it too.
        armStallWatchdog()
    }

    private fun onProgress(position: Long, duration: Long) {
        positionMs = position
        durationMs = duration
        maybeLookupIntroDbWithDuration()
        // Keep the death marker's own position current while the session runs:
        // the marker throttles to one write per half-minute, so this costs a
        // field read on the ticks it decides not to write (Sentry ANDROID-1F).
        playbackDeathToken?.let {
            PlaybackDeathMarker.noteProgress(this, it, position)
        }
        // A6: periodic progress save, same cadence as Native, throttled and
        // coalesced into the same off-main writer. "periodic" never announces
        // to CW (isAnnouncedSave excludes it).
        val elapsed = SystemClock.elapsedRealtime()
        if (!isLiveContent && surface?.isPaused() == false &&
            position >= MIN_RESUME_POSITION_MS &&
            elapsed - lastPeriodicSaveElapsedMs >= PERIODIC_SAVE_INTERVAL_MS &&
            kotlin.math.abs(position - lastPeriodicSavePositionMs) >= 1_000L
        ) {
            lastPeriodicSaveElapsedMs = elapsed
            lastPeriodicSavePositionMs = position
            saveProgress(
                reason = "periodic",
                fallbackPositionMs = position,
                fallbackDurationMs = duration
            )
        }
        // The file the viewer is watching may hold two TMDB episodes, or be half
        // of one: read that from the file's own duration against the episode's
        // TMDB runtime, once per file. Cheap and non-blocking - it does nothing
        // until both numbers exist.
        maybeDetectScheme()
        runOnUiThread {
            // The bar, the clock and the chapter strip are VIEWS the viewer may
            // not be looking at: the chrome hides itself after six seconds of
            // playback. Writing them while it is hidden bought a repaint of a
            // gone surface on every tick - the sibling clock runnable has always
            // returned early for exactly this reason (see clockRunnable), and
            // this path simply never did. Everything below the gate is playhead
            // bookkeeping that must run whether or not the chrome is up.
            if (chrome?.isVisible == true) {
                // E3: stamp the paint so clockRunnable does not paint it again.
                lastProgressUiElapsedMs = SystemClock.elapsedRealtime()
                // The position / duration / bar / play-pause glyph are painted
                // by the shared chrome from this engine's playhead.
                chrome?.refreshProgress()
                // While the seekbar is being dragged it owns the readout, and
                // the chrome leaves the thumb and the times alone then - so the
                // chapter strip follows the same rule. It also keeps the chapter
                // ticks in step with a duration that arrives after the first
                // file-loaded tick, and moves the readout to the chapter the
                // playhead is inside.
                if (!scrubbing && chapterMarks.isNotEmpty()) {
                    chrome?.setChapters(chapterMarks, durationMs)
                    refreshChapterTitle(positionMs)
                }
                // A chapter list that is still short of mpv's own count gets a
                // few more reads from this tick, so a list that lands without a
                // track-list change completes too (spec 2026-12-08, F6). Bounded:
                // after [CHAPTER_RESYNCS] the strip keeps what it has.
                if (chapterMarks.size < nativeChapterCount && chapterResyncs < CHAPTER_RESYNCS) {
                    chapterResyncs++
                    syncChapters()
                }
            }

            // The card opens as the credits roll, exactly as it does in the main
            // player, instead of waiting for the file to end.
            maybeTriggerEndPanels(positionMs, durationMs)

            // ...and the skip prompt follows the playhead through whatever
            // IntroDB segment it is inside.
            updateSkipPrompt(positionMs, durationMs)

            // The sleep timer rides this tick: it is already mpv's own
            // once-a-second progress report, so the fade cannot drift away from
            // the playhead it is stopping.
            enforceSleepTimer()

            // Completion is a watch-history fact, not an end-of-file event: a
            // title watched to 96% and then backed out of counts as watched,
            // exactly as it does in the main player. Filed once and never
            // re-decided - see [completionFiled].
            if (!completionFiled &&
                durationMs > 0L &&
                positionMs >= (durationMs * COMPLETION_THRESHOLD_RATIO).toLong()
            ) {
                saveProgress(reason = "completed", forceCompleted = true)
            }
        }
    }

    private fun onPausedChanged(paused: Boolean) {
        runOnUiThread {
            updatePlayPauseLabel(paused)
            // C6: a paused seek / pause still lands the chapter readout.
            val at = runCatching { surface?.positionMs() ?: positionMs }.getOrDefault(positionMs)
            refreshChapterTitle(at)
            if (paused) {
                // D4: the prompt never paints over raised pause chrome.
                if (activeSkipStamp != null || chrome?.isSkipIntroVisible == true) {
                    activeSkipStamp = null
                    hideSkipPrompt()
                }
                chrome?.refreshPanelContext(at)
            }
        }
        if (paused) {
            if (scrobbleStarted) scrobble("pause")
            // The tracker was told to pause, so the next resume has to tell it
            // playback continues: without this the session sat in "paused"
            // until the stop, however long the viewer watched on (spec C30).
            // Latched like the main player's onIsPlayingChanged(true) path -
            // it only fires when a start was already sent, and a pause/resume
            // pair sends start once per resume rather than once per tick.
            scrobblePaused = true
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "pause save s=${season ?: "-"} e=${episode ?: "-"} pos=${positionMs}ms"
            )
            saveProgress(reason = "pause")
        } else {
            if (scrobblePaused) {
                scrobblePaused = false
                if (scrobbleStarted) scrobble("start")
            }
            // A resume is one of the three moments a session proves it is
            // playing, so the quiet window starts again from here: a stall is
            // never declared against time spent deliberately paused (see
            // armStallWatchdog, whose pause guard is the other half).
            armStallWatchdog()
        }
    }

    /** The same two icons the main player's play/pause button swaps between. */
    private fun updatePlayPauseLabel(paused: Boolean) {
        playPauseButton?.setImageResource(
            if (paused) R.drawable.ic_player_play else R.drawable.ic_player_pause
        )
        playPauseButton?.let { tintPlayPauseIcon(it, this) }
    }

    /**
     * End of file. keep-open holds the last frame, so this is reached with the
     * player still alive: the completion write happens first, then the next
     * episode is handed to MainActivity the same way the main player does it.
     */
    private fun onPlaybackEnded() {
        if (endedHandled) return
        // Nothing was watched, so nothing is completed and no end-of-episode
        // card is raised: a source that never came up can still reach here as
        // "end of file". Filing that as finished is how a run of failed
        // sources marked itself watched and auto-advanced with the error card
        // still up (see PlayerCompletionRules.shouldRecordCompletion).
        if (!sessionHasPlayed()) {
            Log.w(TAG, "ignoring end-of-playback: this session never played")
            return
        }
        endedHandled = true
        runOnUiThread {
            hideMpvBuffering()
            saveProgress(reason = "ended", forceCompleted = true)
            scrobble("stop", progressOverride = 100.0)
        }
        routeAfterCompletedEnd()
    }

    /**
     * Files the completion when a source error lands in the tail of a file the
     * viewer has effectively finished.
     *
     * The mirror of the main player's path (see
     * [NativePlayerActivity.fileErrorTailCompletion], which carries the field
     * report): an error inside the last 5% is the episode's end, so the
     * completion is filed through the ordinary [saveProgress] - completed row,
     * `completionFiled`, the tracker push, and [PlaybackHistoryWriter]'s
     * delete-and-tombstone of the superseded resume rows - and the error card
     * is not raised at all.
     *
     * This engine's retry resumes at the LIVE playhead rather than at the
     * stored resume point, so it never resurrects stale history the way the
     * main player's rebuild did - but retrying at 99.28% just re-hits the same
     * corrupt tail, so filing the completion is still the honest outcome.
     *
     * The playhead and length are read SYNCHRONOUSLY, in the error handler
     * (mpv's own last reported position and duration), and the guards are
     * [saveProgress]'s own. (There is no live-TV guard: this engine has no
     * live path.) Returns true when the completion was filed.
     */
    private fun fileErrorTailCompletion(): Boolean {
        if (parentId.isBlank() || historyId.isBlank()) return false
        val view = surface ?: return false
        val pos = runCatching { view.positionMs() }.getOrDefault(0L).coerceAtLeast(0L)
        val dur = runCatching { view.durationMs() }.getOrDefault(0L)
        // The same ratio the save below judges with, not a threshold of its own.
        if (!errorAtCompletionThreshold(pos, dur, COMPLETION_THRESHOLD_RATIO)) return false
        Log.w(
            TAG,
            "playback error at the tail ($pos of ${dur}ms) \u2014 filing the completion " +
                "instead of retrying"
        )
        com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
            com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                cause = "MPV stream error inside the completion threshold",
                detail = "at $pos of ${dur}ms \u2014 completion filed, no retry"
            )
        )
        // The card belongs to a failure that is about to be recovered from;
        // this one is the episode's end, so it comes down before the end state
        // goes up.
        errorContainer?.visibility = View.GONE
        saveProgress(reason = "error-tail-completion", forceCompleted = true)
        routeAfterCompletedEnd()
        return true
    }

    /**
     * The end-of-episode state, reached after the completion has been written:
     * the sleep timer's own ending, the up-next countdown let go, the panel
     * raised.
     *
     * Shared by the natural end ([onPlaybackEnded]) and a source error that
     * landed in the tail ([fileErrorTailCompletion]) so the two cannot drift.
     * A panel that is already up (the credits trigger fired before the error)
     * simply stays: [showEndPanels] raises it once per session.
     */
    private fun routeAfterCompletedEnd() {
        runOnUiThread {
            hideMpvBuffering()
            // The end of this FILE is declared here, at the chokepoint both end
            // paths pass through, and deliberately not off `endedHandled`: the
            // error-tail path files a completion without ever setting that latch,
            // so a flag keyed to it would miss exactly the case this exists for.
            // Set before the sleep-timer return below - the end is a fact either
            // way, and that path leaves the session anyway.
            endDeclared = true
            // A sleep timer armed to stop at the end of this episode is honored
            // here, where the episode really is over: no card, no auto-advance,
            // just out. The completion write already made is what the history
            // keeps.
            if (sleepTimerBlocksAutoAdvance(SleepTimer.state.value)) {
                exitForSleepTimer(savePartialProgress = false)
                return@runOnUiThread
            }

            // The card is normally already up from the credits trigger, with its
            // countdown held because the episode had not ended yet. Playback is
            // over now, so let the countdown run.
            if (nextUpCountdownHeld) armNextUpAutoAdvance(remainingMs = 0L)

            // Either the Up Next card or the credits recommendations, decided
            // exactly as the main player decides it. Nothing left to warm: the
            // episode is over.
            showEndPanels(prewarm = false)
        }
    }

    /**
     * Whether this session ever actually played something: a playhead past the
     * start. A source that never came up leaves it at zero, and must not be
     * treated as a finished episode.
     */
    private fun sessionHasPlayed(): Boolean =
        runCatching { surface?.positionMs() ?: 0L }.getOrDefault(0L) > 0L

    /**
     * Records the episode this session is handing off FROM, before the next
     * one opens - the same row and the same scrobble the exit path writes, at
     * the moment the end-of-episode card hands playback over. Mirrors
     * NativePlayerActivity.fileEpisodeForHandoff().
     *
     * [shouldRecordCompletion] is the exit path's own "is it finished?" rule,
     * so an episode the viewer skipped out of early stays a resume point
     * instead of being marked watched.
     */
    private fun fileEpisodeForHandoff() {
        // Backstop for a file a viewer sat through without the progress tick
        // ever seeing a duration: the scheme has to be known BEFORE the handoff
        // decides what to chain into.
        maybeDetectScheme()
        val pos = runCatching { surface?.positionMs() ?: 0L }.getOrDefault(0L)
        val dur = runCatching { surface?.durationMs() ?: 0L }.getOrDefault(0L)
        // Reached only from launchNextEpisode, which IS an advance of the
        // session - so the rule is told so, exactly as the main player does.
        // Pressing Next in the credits, before the end-of-episode countdown
        // has raised the card, used to file a RESUME row with a minute or two
        // left while the "stop" scrobble told the tracker the episode was
        // watched. The rule keeps its tail gate, so a Next pressed in the
        // middle of an episode still files a resumable position.
        val completed = shouldRecordCompletion(
            playbackEnded = endedHandled,
            endPanelsShown = endPanelsShown,
            positionMs = pos,
            durationMs = dur,
            played = sessionHasPlayed(),
            explicitAdvance = true,
            completionFiled = completionFiled
        )
        // The verdict is reported AFTER the write commits (onWritten), so the
        // trace can no longer claim "filed" for a row that was never stored.
        saveProgress(reason = "handoff", forceCompleted = completed) { ok, profile ->
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "filed s=${season ?: "-"} e=${episode ?: "-"} " +
                    "row=$historyId completed=$completed written=$ok profile=${profile ?: "-"}"
            )
        }
        scrobble("stop", progressOverride = if (completed) 100.0 else null)
    }

    /**
     * Next-episode handoff. Same two channels as the main player: the persisted
     * [NextEpisodeResult] (survives MainActivity being killed while the player
     * was up) and the classic result extras for the live callback.
     */
    private fun launchNextEpisode(
        targetSeason: Int,
        targetEpisode: Int,
        episodeOverview: String? = null,
        fromCountdown: Boolean = false
    ) {
        // One handoff per session: whichever trigger gets here first wins.
        if (nextEpisodeHandoffStarted) return
        nextEpisodeHandoffStarted = true
        // Reaching here while a timer is armed to stop at the end of this
        // episode means the viewer pressed PLAY NEXT: an explicit press beats
        // the timer, so the timer goes with the episode it was waiting for. A
        // minutes timer is left alone - that intent is about the clock, not
        // about this episode.
        if (SleepTimer.state.value.stopsAtEndOfItem) SleepTimer.cancel()
        // File THIS episode before the handoff, exactly as the main player
        // does: a binge leaves every episode but the last through here, and
        // the row plus the tracker "stop" cannot wait on onStop, which the OS
        // can hold back behind the next player. Without it the finished
        // episodes kept no watch marker and their late stop ended the Simkl
        // session the next episode had just opened.
        fileEpisodeForHandoff()
        nextUpCountdownHeld = false
        nextUpCountdownRemaining = 0
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        val pending = NextEpisodeResult.PendingNext(
            season = targetSeason,
            episode = targetEpisode,
            // The Up Next handoff's title quotes the one formatter's segment
            // (audit 2026-11-30, P2), so the card that follows an episode reads
            // the same «S02 · E07» the chrome did.
            title = PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode),
            streamId = PlayerEngine.nextStreamId(episodeStreamId, parentId, targetSeason, nextFileEpisodeFor(targetSeason, targetEpisode)),
            runtimeMinutes = nextEpisodeRuntimeProxy(),
            bingeGroup = currentBingeGroup,
            addonName = currentAddonName,
            overview = episodeOverview,
            randomEpisodes = randomEpisodes,
            // B1: carry the session's own show name; the shell prefers it and
            // heals a placeholder/raw id by parentId before the next target.
            showName = itemName.takeIf { it.isNotBlank() }
        )
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "next: s=$targetSeason e=$targetEpisode from s=${season ?: "-"} e=${episode ?: "-"} id=${pending.streamId} " +
                "episodeStreamId=${episodeStreamId.orEmpty()} parentId=$parentId countdown=$fromCountdown"
        )
        NextEpisodeResult.persist(this, pending, countdownFired = fromCountdown)
        // A countdown or panel-driven advance owns the exit: stale BYW and
        // actor tickets must not preempt it in the result callback.
        BywHandoff.clear(this)
        ActorHandoff.clear(this)
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra("player_result_action", "next_episode")
                putExtra("next_episode", pending.episode)
                putExtra("next_season", pending.season)
                putExtra("next_title", pending.title)
                putExtra("next_stream_id", pending.streamId)
                putExtra("next_binge_group", pending.bingeGroup)
                putExtra("next_addon_name", pending.addonName)
                putExtra("next_overview", pending.overview)
                putExtra("next_random", pending.randomEpisodes)
                putExtra("next_show_name", pending.showName)
            }
        )
        finish()
    }

    /**
     * Warms the add-on cache for the episode the Up Next card is offering
     * (2026-12-06, the optional preload; see [NextSourcePrewarm]).
     *
     * Same rule and same id as the main player's: the handoff resolves that id
     * in MainActivity, so the warm has to name the episode the card will chain
     * into. Skipped when the setting is off, on live channels, and after this
     * session's one attempt - [NextSourcePrewarm.shouldWarm] decides all three.
     */
    private fun prewarmNextSources(targetSeason: Int, targetEpisode: Int) {
        val streamId = PlayerEngine.nextStreamId(episodeStreamId, parentId, targetSeason, nextFileEpisodeFor(targetSeason, targetEpisode))
        if (
            !NextSourcePrewarm.shouldWarm(
                enabled = AppPreferences.getPrewarmNextEpisode(this),
                alreadyWarmed = nextSourcesPrewarmed,
                contentType = parentType,
                streamId = streamId
            )
        ) {
            return
        }
        nextSourcesPrewarmed = true
        lifecycleScope.launch {
            val landings = NextSourcePrewarm.warm(
                addonManager = addonManager,
                repository = addonRepository,
                contentType = parentType,
                streamId = streamId
            )
            // The disk read-ahead this fills belongs to the ExoPlayer engine,
            // so a session on this engine posts the warm and stops there - the
            // start() call itself stands down for MPV.
            NextEpisodeHeadStart.start(
                context = this@MpvPlayerActivity,
                landings = landings,
                episode = targetSeason to nextFileEpisodeFor(targetSeason, targetEpisode),
                contentType = parentType,
                streamId = streamId,
                repository = addonRepository,
                request = TorBoxResolve.TorBoxRequest(
                    season = targetSeason,
                    episode = targetEpisode,
                    runtimeMinutes = currentEpisodeRuntimeMinutes ?: launchRuntimeMinutes,
                    parentId = parentId.takeIf { it.isNotBlank() }
                )
            )
        }
    }

    // --- Watch history -----------------------------------------------------

    /**
     * Writes the same row the main player writes — same id, same fields, same
     * canonical parentId — so a session that started in ExoPlayer and finished
     * here updates ONE Continue Watching card.
     */
    private fun saveProgress(
        reason: String,
        forceCompleted: Boolean = false,
        fallbackPositionMs: Long? = null,
        fallbackDurationMs: Long? = null,
        onWritten: ((Boolean, String?) -> Unit)? = null
    ) {
        val view = surface
        if (parentId.isBlank() || historyId.isBlank()) {
            traceSaveBailed(reason, "invalid-session")
            return
        }
        if (view == null && fallbackPositionMs == null) {
            traceSaveBailed(reason, "no-player")
            return
        }

        val position = (
            view?.let { runCatching { it.positionMs() }.getOrNull() }?.takeIf { it > 0L }
                ?: fallbackPositionMs
                ?: 0L
            ).coerceAtLeast(0L)
        val rawDuration = view?.let { runCatching { it.durationMs() }.getOrNull() } ?: 0L
        val duration = if (rawDuration > 0L) {
            rawDuration
        } else {
            fallbackDurationMs?.takeIf { it > 0L } ?: 0L
        }
        val allowFallback = fallbackPositionMs != null
        // "This episode reached its end" is sticky for the session (see
        // [endedHandled], set by onPlaybackEnded), so EVERY save in a finished
        // session is judged by the same fact as the end itself - a pause taken
        // after a rewind, the onStop save, an actor-return, a sleep-timer save.
        // Judged from the playhead alone, a seek back past the credits filed a
        // RESUME row over the completion: the episode lost its watched marker
        // and returned to Continue Watching. [completionFiled] is the same fact
        // arrived at the other way - the file never ended, but the 90%
        // threshold below completed the episode and that completion was
        // written - so the pause/exit save that follows can no longer race it
        // and put a resume point back over the watched marker. Mirrors
        // NativePlayerActivity.saveProgress's sessionCompleted, early returns
        // included.
        val sessionCompleted = forceCompleted || endedHandled || completionFiled
        // A missing duration used to abandon the write entirely - including
        // the completion write at end of file, which is the one fact the
        // player can state without knowing how long the file was. A finished
        // episode then kept no watch marker and its old resume bar.
        if (duration <= 0L && !sessionCompleted && !allowFallback) {
            traceSaveBailed(reason, "no-duration")
            return
        }
        if (position < MIN_RESUME_POSITION_MS && !sessionCompleted && !allowFallback) {
            traceSaveBailed(reason, "under-floor")
            return
        }

        // With no length the played position is the best duration we have.
        val effectiveDuration = if (duration > 0L) duration else position.coerceAtLeast(1L)
        val completed =
            sessionCompleted ||
                (duration > 0L &&
                    position >= (effectiveDuration * COMPLETION_THRESHOLD_RATIO).toLong())
        val safePosition = if (completed) 0L else position.coerceAtMost(effectiveDuration)
        val now = System.currentTimeMillis()
        // Filed BEFORE the write is launched, so a second save racing this one
        // reads the fact rather than re-deciding from the playhead.
        if (completed) completionFiled = true

        // A row filed from the credits tail is a "leaving" row even when the
        // local rule above did not call it completed: the tracker's own stop
        // can still mark the episode watched, and without a re-merge the
        // finished episode holds its Continue Watching card until a restart.
        // Ask Home to re-read the feeds exactly as a completion does. (A
        // completed row's push asks again once it resolves; duplicate requests
        // only restart the same bounded retry window.) The tail needs a REAL
        // duration, so the effective (position-as-duration) fallback is not
        // used here - an unknown length is not a tail.
        if (reason != "periodic" && duration > 0L && isCreditsTail(position, duration)) {
            ContinueWatchingRefreshBus.requestRefresh()
        }

        Log.i(
            TAG,
            "save progress ($reason): ${safePosition}ms / ${effectiveDuration}ms completed=$completed"
        )

        // NonCancellable: this write must land even while the activity is being
        // torn down, exactly like the main player's exit save.
        lifecycleScope.launch(Dispatchers.IO + NonCancellable) {
            // The write goes through PlaybackHistoryWriter, which REDIRECTS to
            // the profile this SESSION started on: a switch mid-playback files
            // the row where the session came from rather than refusing it (spec
            // C33). Only a session whose profile no longer exists is dropped.
            val rowStreamId = watchHistoryStreamId()
            val rowId = if (rowStreamId != null) {
                PlaybackHistoryIds.historyId(parentId, season, episode, rowStreamId)
            } else {
                historyId
            }
            val entry =
                WatchHistoryEntity(
                    id = rowId,
                    parentId = canonicalParentId(),
                    type = parentType,
                    name = itemName,
                    episodeTitle = episodeTitle,
                    overview = overview,
                    clearLogo = clearLogoUrl,
                    backdropUrl = backdropUrl,
                    totalEpisodesInSeason = totalEpisodesInSeason,
                    poster = itemPoster,
                    streamUrl = currentUrl,
                    season = season,
                    episode = episode,
                    episodeStreamId = rowStreamId,
                    positionMs = safePosition,
                    durationMs = effectiveDuration,
                    updatedAt = now,
                    isCompleted = completed,
                    // Completed rows keep the stamp of the first completion;
                    // the writer reads it back from the row it replaces.
                    completedAt = null
                )
            val result = PlaybackHistoryWriter.write(
                this@MpvPlayerActivity,
                sessionProfileId,
                entry,
                coveredEpisodes = if (completed) {
                    episode?.let { coveredTmdbEpisodes(it) }.orEmpty()
                } else {
                    emptyList()
                },
                // Mid-playback progress is local-only; exit/completion writes
                // coalesce the cloud outbox and launcher republish.
                localOnly = !completed && !isAnnouncedSave(reason)
            )
            if (completed) pushCompletion()
            // Announce the write AFTER it lands: actor and ordinary exit saves
            // ask Home to re-read so the Continue Watching card appears on first
            // paint instead of waiting for a restart.
            val writtenAtMs = android.os.SystemClock.elapsedRealtime()
            val announce = result.ok && isAnnouncedSave(reason)
            if (announce) {
                ContinueWatchingRefreshBus.notePlayerExitWrite(writtenAtMs)
                ContinueWatchingRefreshBus.requestRefresh()
            }
            val refreshRequestedAtMs = android.os.SystemClock.elapsedRealtime()
            if (isAnnouncedSave(reason)) {
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "save $reason verdict=${if (result.ok) "written" else "write-failed"} " +
                        "profile=${result.profileId ?: "-"} writtenAtMs=$writtenAtMs " +
                        "refresh=${if (announce) "requestedAtMs=$refreshRequestedAtMs " +
                            "deltaMs=${(refreshRequestedAtMs - writtenAtMs).coerceAtLeast(0L)}" else "none"} " +
                        "s=${season ?: "-"} e=${episode ?: "-"}"
                )
            }
            onWritten?.invoke(result.ok, result.profileId)
        }
    }

    private fun isAnnouncedSave(reason: String): Boolean =
        reason == "actor" || reason == "stop" || reason == "exit" ||
            reason == "recommendation"

    private fun traceSaveBailed(reason: String, bail: String) {
        if (!isAnnouncedSave(reason)) return
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "save $reason verdict=bailed bail=$bail s=${season ?: "-"} e=${episode ?: "-"}"
        )
    }

    /**
     * The parent id the history row is stored under. Passed in by the handoff
     * when ExoPlayer already resolved it (so both engines agree), otherwise
     * resolved here with the same rules the main player uses.
     */
    /**
     * The control bar's SWITCH button in this engine: hand the session back to
     * ExoPlayer and carry on from where it is.
     *
     * The mirror of the main player's button - same glyph, same place in the
     * bar, same resumed position - and deliberately NOT remembered: switching
     * is a decision about this session, not a change to Settings. A file that
     * only libmpv can play therefore just comes back here through the automatic
     * fallback, which is the honest answer to "does ExoPlayer handle this?".
     */
    /**
     * Where this session continues from when the engine changes.
     *
     * mpv's own playhead is the right answer once it has opened something, and
     * [startPositionMs] - what THIS session was handed - is the right answer
     * when it has not. The distinction matters because "nothing loaded" reads as
     * 0, not as null: a switch pressed after mpv failed to open the file used to
     * carry that 0, so the title restarted from the beginning even though the
     * viewer had watched twenty minutes of it in the other engine. The elvis
     * being replaced only covered a null surface.
     *
     * This is the same rule the end-of-episode resume already uses (see the
     * `if (positionMs > 0L) positionMs else startPositionMs` at the EOF panel),
     * so a hand switch and a finished episode agree about where playback is.
     */
    private fun carriedPositionMs(): Long {
        val own =
            runCatching {
                surface?.positionMs()?.coerceAtLeast(0L) ?: positionMs
            }.getOrDefault(positionMs)

        return (if (own > 0L) own else startPositionMs).coerceAtLeast(0L)
    }

    private fun switchToExoPlayer(manual: Boolean = false, toastMessage: String? = null) {
        if (playerSwitchStarted) return
        if (isFinishing || isDestroyed) return
        if (currentUrl.isBlank() && downloadId == null) return
        val baseIntent = intent ?: return
        playerSwitchStarted = true
        // The other half of the handoff note (spec I15): NSPlayer writes the
        // "exoPlayer -> mpv" line, this one closes the loop.
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: mpv -> exoPlayer s=${season ?: "-"} e=${episode ?: "-"}"
        )

        val position = carriedPositionMs()

        val launch = Intent(baseIntent).apply {
            // Extras that describe THIS engine, not the session: ExoPlayer has
            // no use for them, and a leftover "this is a fallback" flag would
            // only mislabel the new session's notices.
            removeExtra(EXTRA_MPV_FALLBACK)
            removeExtra(EXTRA_MPV_FALLBACK_REASON)
            if (downloadId == null) {
                putExtra("stream_url", currentUrl)
                putExtra("audio_url", currentAudioUrl)
            } else {
                // Exo resolves the URL from the owning record; keep identity
                // only, never a source URL to replay.
                removeExtra("stream_url")
                removeExtra("audio_url")
                putExtra(DownloadsManager.EXTRA_DOWNLOAD_ID, downloadId)
            }
            putExtra("start_position_ms", position)
            // Resume, never restart: the file is already part-way through -
            // except for a from-the-beginning launch that never played a frame,
            // where there is no playhead to carry and dropping the flag would
            // let the successor's own watch-history resume start the title the
            // viewer asked to start over. See PlaybackResume.
            putExtra("from_beginning", position <= 0L && startFromBeginning)
            if (downloadId == null) {
                putExtra(
                    "stream_headers",
                    streamHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" }
                )
            }
            // m9: pin the successor to THIS session's profile, exactly as the
            // Native -> MPV handoff does. Without it the new session re-resolves
            // whichever profile is active when it starts, so a switch made
            // mid-session filed history and scrobbles under the wrong profile.
            sessionProfileId?.let {
                putExtra(PlaybackHistoryWriter.EXTRA_SESSION_PROFILE_ID, it)
            }
            // Only when it is already resolved; otherwise the ExoPlayer session
            // canonicalizes it with the same rules (PlaybackHistoryIds).
            historyParentIdOverride?.let {
                putExtra(EXTRA_HISTORY_PARENT_ID, it)
            }
        }

        Log.i(TAG, "switching playback to the ExoPlayer engine from ${position}ms")
        // Hand the decoder back BEFORE the successor starts: on the field boxes
        // mpv decodes through a real MediaCodec from a one-deep pool, and this
        // activity is not stopped until the new one is up - so mpv used to keep
        // decoding over the successor's startup, holding the very decoder it
        // needed to allocate (and briefly playing over it). See
        // [MpvPlayerView.stopPlayback].
        surface?.stopPlayback()
        showToast(toastMessage ?: getString(R.string.player_toast_switching_to_exo))
        if (manual) PlayerEngine.rememberManualEngineSwitch(toMpv = false)
        exoSwitchLauncher.launch(exoSwitchIntent(launch))
    }

    /**
     * The control bar's "play in another app" button: hand this session to an
     * installed external player (see [ExternalPlayerActivity]).
     *
     * Deliberately the same handoff as [switchToExoPlayer] with a different
     * target, because it has to satisfy the same two constraints: this activity
     * stays in the chain (the result is forwarded to whoever started the
     * player, so "next episode" and the watch-history handoff behind it keep
     * working), and the position carries over, so a viewer who opened a file in
     * MPV and then wants their own player does not restart the title. What mpv
     * was handed - the stream URL, the request headers, the canonical parent id
     * - travels with it.
     */
    private fun switchToExternal() {
        val blocked = when {
            playerSwitchStarted -> "Already switching engines\u2026"

            currentUrl.isBlank() ->
                "Nothing is playing yet \u2014 try this again once it starts"

            intent == null || isFinishing || isDestroyed ->
                "Can't switch engines right now"

            !PlayerEngine.externalAvailable(this) ->
                "No external player is installed on this device"

            else -> null
        }
        if (blocked != null) {
            showToast(blocked)
            return
        }
        val baseIntent = intent ?: return
        playerSwitchStarted = true
        com.kennyb1201.kbstream.data.reporting.NightModeTrace.note(
            NightModeRules.audioProofLine(
                engine = NightModeRules.Engine.EXTERNAL,
                enabled = AppPreferences.getAudioNightMode(this),
                strength = NightStrength.fromStored(AppPreferences.getAudioNightStrength(this)),
                external = true
            )
        )

        val position = carriedPositionMs()

        val launch = Intent(baseIntent).apply {
            setClass(this@MpvPlayerActivity, ExternalPlayerActivity::class.java)
            // Extras that describe THIS engine, not the session.
            removeExtra(EXTRA_MPV_FALLBACK)
            removeExtra(EXTRA_MPV_FALLBACK_REASON)
            putExtra("stream_url", currentUrl)
            putExtra("start_position_ms", position)
            // Resume, never restart - except for a from-the-beginning launch
            // with no playhead yet, which keeps the flag so the wrapper does not
            // resume the title the viewer asked to start over. See
            // PlaybackResume.
            putExtra("from_beginning", position <= 0L && startFromBeginning)
            putExtra(
                "stream_headers",
                streamHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" }
            )
            historyParentIdOverride?.let {
                putExtra(EXTRA_HISTORY_PARENT_ID, it)
            }
            // m9: same profile pin as the ExoPlayer switch above - the wrapper
            // is the session's third engine and must file where the first one
            // did, not where the active profile happens to point by then.
            sessionProfileId?.let {
                putExtra(PlaybackHistoryWriter.EXTRA_SESSION_PROFILE_ID, it)
            }
        }

        Log.i(TAG, "handing playback to the external player from ${position}ms")
        // Same decoder hand-back as the engine switch above, and for the same
        // reason: the external player is another app asking this device's
        // MediaCodec for a decoder while mpv still holds one (see
        // [MpvPlayerView.stopPlayback]).
        surface?.stopPlayback()
        val label = ExternalPlayer.target(this)?.label
            ?: getString(R.string.player_external_fallback_name)
        showToast(getString(R.string.player_toast_opening_in, label))
        exoSwitchLauncher.launch(launch)
    }

    private suspend fun canonicalParentId(): String {
        canonicalParent?.let { return it }
        val resolved = PlaybackHistoryIds.canonicalParentId(
            context = this,
            rawParentId = parentId,
            parentType = parentType,
            resolvedTmdbId = resolvedTmdbId,
            episodeStreamId = episodeStreamId,
            // Same identity check the Exo engine makes, with the same session
            // mapping: the file's number is not the episode on a split show.
            scheme = bingeScheme
        )
        canonicalParent = resolved
        return resolved
    }

    private suspend fun tmdbId(): Int? {
        resolvedTmdbId?.let { return it }
        val raw = parentId.trim()
        val resolved = when {
            raw.startsWith("tmdb:") || raw.all(Char::isDigit) ->
                raw.removePrefix("tmdb:").toIntOrNull()

            // Everything else - which in practice means the imdb id every addon
            // catalog hands out, and the form the history parent is
            // canonicalized to - resolves through the shared helper (addon meta
            // -> TMDB, cached in memory and on disk). A `startsWith("tt") ->
            // null` short-circuit used to stand in for that, and it left this
            // engine's because-you-watched row with no seed: it built an empty
            // lineup and hid itself again.
            else -> PlaybackHistoryIds.resolveTmdbId(this, raw, parentType)
        }
        resolvedTmdbId = resolved
        // With the resolved pair in hand the two id flavours are provably one
        // title: merge their typed memories onto the canonical TMDB key (D5).
        if (resolved != null && raw.startsWith("tt", ignoreCase = true)) {
            PlayerTitlePrefs.migrateTwinTitleKeys(this, parentType, raw, resolved)
        }
        if (!isLiveContent) {
            titleKey = PlayerTitlePrefs.titleKeyFor(parentId, historyId, parentType, resolved)
        }
        return resolved
    }

    // --- Scrobbling --------------------------------------------------------

    private fun scrobble(action: String, progressOverride: Double? = null) {
        if (parentId.isBlank()) return
        // A tracker call resolves the ACTIVE profile's token/key at fire time,
        // so a session that outlived a profile switch must not scrobble the
        // departing episode to the profile the viewer moved TO.
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) {
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "tracker $action skipped: session profile departed"
            )
            return
        }
        val progress = progressOverride ?: if (durationMs > 0L) {
            ((positionMs.toDouble() / durationMs.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else {
            0.0
        }
        // Independent scope: a stop scrobble has to outlive this activity.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatchingCancellable {
                simklRepository.scrobble(
                    action = action,
                    parentId = parentId,
                    parentType = parentType,
                    season = season,
                    episode = episode,
                    title = itemName,
                    progress = progress,
                    tmdbId = tmdbId()
                )
            }.onFailure { Log.w(TAG, "Simkl scrobble/$action failed", it) }
            runCatchingCancellable { scrobbleMdbList(action, progress) }
                .onFailure { Log.w(TAG, "MDBList scrobble/$action failed", it) }
            runCatchingCancellable { scrobbleTrakt(action, progress) }
                .onFailure { Log.w(TAG, "Trakt scrobble/$action failed", it) }
            // Kitsu (spec 2026-11-13 phase 2): a stop at the end is the only
            // event that carries a watched episode count. Its own leg, so a
            // failure here cannot affect the other three.
            if (action == "stop" && progress >= 99.0) {
                runCatchingCancellable { scrobbleKitsu() }
                    .onFailure { Log.w(TAG, "Kitsu scrobble/$action failed", it) }
                runCatchingCancellable { scrobbleAniList() }
                    .onFailure { Log.w(TAG, "AniList scrobble/$action failed", it) }
                runCatchingCancellable { scrobbleMal() }
                    .onFailure { Log.w(TAG, "MAL scrobble/$action failed", it) }
            }
        }
    }


    /**
     * The Kitsu leg of a completion (spec 2026-11-13 phase 2, F4).
     *
     * Enqueues beside Simkl/Trakt/MDBList, gated on the connection inside
     * [KitsuWrites] rather than here, and only for a series episode: Kitsu's
     * progress is "episodes watched", which a film has nothing to send for. Its
     * own scope, so a stop scrobble outlives this activity exactly as the other
     * legs' do.
     */
    private fun scrobbleKitsu() {
        // This engine has no isLiveChannel: a live channel IS a parentType
        // "channel" here, which is how its other write guards answer the same
        // question.
        if (isLiveContent || parentId.isBlank()) return
        if (!parentType.equals("series", ignoreCase = true)) return
        val episodeNumber = episode?.takeIf { it > 0 } ?: return
        val title = itemName.takeIf { it.isNotBlank() } ?: return
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return
        val total = totalEpisodesInSeason
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                if (!com.kennyb1201.kbstream.data.player.AnimeDetect.isAnimeForLaunch(
                        tmdbRepository,
                        parentId,
                        parentType
                    )
                ) return@launch
                com.kennyb1201.kbstream.data.kitsu.KitsuWrites.markEpisodeWatched(
                    context = applicationContext,
                    showTitle = title,
                    episode = episodeNumber,
                    totalEpisodes = total,
                    sessionProfileId = sessionProfileId,
                    season = season ?: 1
                )
            }
        }
    }

    /**
     * The AniList leg of a completion (spec 2026-11-13 phase 2, F3).
     *
     * Enqueues beside Simkl/Trakt/MDBList/Kitsu, gated on the connection
     * inside [AniListWrites], and only for a series episode - AniList's progress
     * is "episodes watched". Its own scope, so a stop scrobble outlives this
     * activity.
     */
    private fun scrobbleAniList() {
        if (isLiveContent || parentId.isBlank()) return
        if (!parentType.equals("series", ignoreCase = true)) return
        val episodeNumber = episode?.takeIf { it > 0 } ?: return
        val title = itemName.takeIf { it.isNotBlank() } ?: return
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return
        val total = totalEpisodesInSeason
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                if (!com.kennyb1201.kbstream.data.player.AnimeDetect.isAnimeForLaunch(
                        tmdbRepository,
                        parentId,
                        parentType
                    )
                ) return@launch
                com.kennyb1201.kbstream.data.anime.AniListWrites.markEpisodeWatched(
                    context = applicationContext,
                    showTitle = title,
                    episode = episodeNumber,
                    totalEpisodes = total,
                    sessionProfileId = sessionProfileId,
                    season = season ?: 1
                )
            }
        }
    }

    /**
     * The MAL leg of a completion (spec 2026-11-29, F2).
     *
     * Enqueues beside Simkl/Trakt/MDBList/Kitsu/AniList, gated on the connection
     * inside [MalWrites], and only for a series episode - MAL's progress is
     * "episodes watched". Its own scope, so a stop scrobble outlives this
     * activity.
     */
    private fun scrobbleMal() {
        if (isLiveContent || parentId.isBlank()) return
        if (!parentType.equals("series", ignoreCase = true)) return
        val episodeNumber = episode?.takeIf { it > 0 } ?: return
        val title = itemName.takeIf { it.isNotBlank() } ?: return
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return
        val total = totalEpisodesInSeason
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                if (!com.kennyb1201.kbstream.data.player.AnimeDetect.isAnimeForLaunch(
                        tmdbRepository,
                        parentId,
                        parentType
                    )
                ) return@launch
                MalWrites.markEpisodeWatched(
                    context = applicationContext,
                    showTitle = title,
                    episode = episodeNumber,
                    totalEpisodes = total,
                    sessionProfileId = sessionProfileId,
                    season = season ?: 1
                )
            }
        }
    }

    /** The third tracker, silent on every failure (see Simkl/MDBList above). */
    private suspend fun scrobbleTrakt(action: String, progress: Double) {
        // The token is the ACTIVE profile's, resolved at fire time (see the
        // Simkl path's guard above).
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return
        val trakt = traktRepository
        if (!trakt.isConfigured() || !trakt.hasToken() || parentId.isBlank()) return
        trakt.scrobble(
            action = action,
            parentId = parentId,
            parentType = parentType,
            season = season,
            episode = episode,
            progress = progress,
            tmdbId = tmdbId()
        )
    }

    /** Records a finished title on Trakt, once per session. */
    /**
     * The Trakt leg of a completion. Returns false only when a push that was
     * attempted FAILED, so the caller can reset its once-per-session latch and
     * retry the completion (spec C13). "Nothing to do" - not configured, no
     * token, a dying session - answers true: there is nothing to retry.
     */
    private suspend fun syncCompletionToTrakt(): Boolean {
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return true
        val trakt = traktRepository
        if (!trakt.isConfigured() || !trakt.hasToken() || parentId.isBlank()) return true
        val tmdb = tmdbId()
        return when (parentType.lowercase()) {
            "movie" -> trakt.pushWatchedMovie(parentId = parentId, tmdbId = tmdb)
            "series", "show", "tv" -> {
                val s = season
                val e = episode
                if (s != null && e != null) {
                    var pushed = true
                    coveredTmdbEpisodes(e).forEach { coveredEpisode ->
                        val ok = trakt.pushWatchedEpisode(
                            showId = parentId,
                            season = s,
                            episode = coveredEpisode,
                            tmdbId = tmdb
                        )
                        if (!ok) pushed = false
                    }
                    pushed
                } else {
                    true
                }
            }
            // An unknown parent type has nothing to push.
            else -> true
        }
    }

    private suspend fun scrobbleMdbList(action: String, progress: Double) {
        if (MdbListClient.apiKey(this).isBlank() || parentId.isBlank()) return
        // Same guard as the Simkl and Trakt legs, at fire time and again after
        // the suspend: MDBList's key is resolved from the ACTIVE profile per
        // call, so a session that outlived a profile switch must not post the
        // departing episode to the incoming profile's account (spec C2).
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return
        val imdbId = parentId.takeIf { it.startsWith("tt") }
        val tmdb = tmdbId()
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return
        val isMovie = parentType.lowercase() == "movie"
        when (action) {
            "start" -> MdbListClient.scrobbleStart(this, isMovie, imdbId, tmdb, season, episode, progress)
            "pause" -> MdbListClient.scrobblePause(this, isMovie, imdbId, tmdb, season, episode, progress)
            "stop" -> MdbListClient.scrobbleStop(this, isMovie, imdbId, tmdb, season, episode, progress)
        }
    }

    /**
     * Marks the title watched on both trackers, once per session.
     *
     * The latch is set BEFORE the legs run, so a second completion tick cannot
     * double-post, and it is RELEASED when a leg that actually tried to write
     * failed - the completion is then retried by the next tick instead of
     * being lost for the session (spec C13). Releasing it is why the "once per
     * session" claim above is about attempts, not outcomes.
     */
    private fun pushCompletion() {
        if (trackersMarkedWatched || parentId.isBlank()) return
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) {
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "tracker completion skipped: session profile departed"
            )
            return
        }
        trackersMarkedWatched = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // A departed session is NOT a failure: the profile that owns this
            // completion is gone, so there is nothing to retry against.
            var departed = false
            val simklOk = runCatchingCancellable {
                // TOCTOU: the guard above ran before this coroutine's first
                // suspension, and Simkl resolves the ACTIVE profile's token at
                // CALL time. The other engines re-check here; this one did not,
                // so a switch during tmdbId()/covered-episode work still posted
                // this session's completion to the incoming profile.
                if (!PlaybackHistoryWriter.sessionStillActive(
                        this@MpvPlayerActivity, sessionProfileId
                    )
                ) {
                    departed = true
                    false
                } else {
                    val simkl = simklRepository
                    val tmdb = tmdbId()
                    when (parentType.lowercase()) {
                        "movie" -> simkl.pushWatchedMovie(
                            imdbId = parentId,
                            title = itemName,
                            tmdbId = tmdb
                        )

                        "series", "show", "tv" -> {
                            val showSeason = season
                            val showEpisode = episode
                            if (showSeason != null && showEpisode != null) {
                                // One file can cover several TMDB episodes (see
                                // coveredTmdbEpisodes): every one of them is
                                // marked, or the second segment of a doubled
                                // file stays unwatched on the tracker.
                                var pushed = true
                                coveredTmdbEpisodes(showEpisode).forEach { coveredEpisode ->
                                    val ok = simkl.pushWatchedEpisode(
                                        showImdbId = parentId,
                                        season = showSeason,
                                        episode = coveredEpisode,
                                        title = itemName,
                                        tmdbId = tmdb
                                    )
                                    if (!ok) pushed = false
                                }
                                pushed
                            } else {
                                false
                            }
                        }

                        else -> false
                    }
                }
            }.onFailure { Log.w(TAG, "Simkl completion sync failed", it) }
                .getOrDefault(false)
            if (departed) {
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "tracker completion skipped after suspend: session profile departed"
                )
                return@launch
            }
            // "Nothing to do" (no key pasted) is not a failure; a push that
            // was attempted and failed is.
            val mdbListOk = runCatchingCancellable {
                val key = MdbListClient.apiKey(this@MpvPlayerActivity)
                if (key.isBlank()) {
                    true
                } else {
                    val isMovie = parentType.lowercase() == "movie"
                    val imdb = parentId.takeIf { it.startsWith("tt") }
                    val tmdb = tmdbId()
                    val showSeason = season
                    val showEpisode = episode
                    if (isMovie || showSeason == null || showEpisode == null) {
                        MdbListClient.pushWatched(
                            this@MpvPlayerActivity,
                            mediaType = if (isMovie) "movie" else "episode",
                            imdbId = imdb,
                            tmdbId = tmdb,
                            season = showSeason,
                            episode = showEpisode
                        )
                    } else {
                        // The covered-episode fan-out Simkl and Trakt already
                        // run: one multi-episode file marks every episode it
                        // held, or the second segment of a doubled file stays
                        // unwatched on MDBList (spec C15) while the other two
                        // trackers have it.
                        MdbListClient.pushWatchedEpisodes(
                            this@MpvPlayerActivity,
                            imdbId = imdb,
                            tmdbId = tmdb,
                            season = showSeason,
                            episodes = coveredTmdbEpisodes(showEpisode)
                        )
                    }
                }
            }.onFailure { Log.w(TAG, "MDBList completion sync failed", it) }
                .getOrDefault(false)
            val traktOk = runCatchingCancellable { syncCompletionToTrakt() }
                .onFailure { Log.w(TAG, "Trakt completion sync failed", it) }
                .getOrDefault(false)
            // BingeCat, the fourth leg (step 2): the same identity the legs
            // above were given, written once as a completed play. "Nothing
            // attempted" answers true, so a grant without history:write never
            // resets the latch over a state a retry cannot change.
            val bingecatOk = runCatchingCancellable {
                if (!PlaybackHistoryWriter.sessionStillActive(
                        this@MpvPlayerActivity, sessionProfileId
                    )
                ) {
                    true
                } else {
                    val bingecat = bingecatRepository
                    val tmdb = tmdbId()
                    when (parentType.lowercase()) {
                        "movie" -> bingecat.pushWatchedMovie(
                            imdbId = parentId,
                            title = itemName,
                            tmdbId = tmdb
                        )

                        "series", "show", "tv" -> {
                            val showSeason = season
                            val showEpisode = episode
                            if (showSeason != null && showEpisode != null) {
                                bingecat.pushWatchedEpisodes(
                                    showImdbId = parentId,
                                    season = showSeason,
                                    episodes = coveredTmdbEpisodes(showEpisode),
                                    title = itemName,
                                    tmdbId = tmdb
                                )
                            } else {
                                true
                            }
                        }

                        else -> true
                    }
                }
            }.onFailure { Log.w(TAG, "BingeCat completion sync failed", it) }
                .getOrDefault(false)
            // Each leg's outcome, for COPY DIAGNOSTICS (spec C11).
            com.kennyb1201.kbstream.data.reporting.TrackerHealth.note(
                "completion", "simkl", simklOk
            )
            com.kennyb1201.kbstream.data.reporting.TrackerHealth.note(
                "completion", "mdblist", mdbListOk
            )
            // The clause the report never had (2026-12-02): a false here can be
            // no session, a refused grant, unusable ids, a spent budget or an
            // HTTP status, and "FAILED" alone named none of them.
            com.kennyb1201.kbstream.data.reporting.TrackerHealth.note(
                "completion",
                "trakt",
                traktOk,
                detail = if (traktOk) null else traktRepository.completionFailureDetail()
            )
            com.kennyb1201.kbstream.data.reporting.TrackerHealth.note(
                "completion", "bingecat", bingecatOk
            )
            if (!simklOk || !mdbListOk || !traktOk || !bingecatOk) {
                // A failed tracker WRITE is a reportable event, not just a log
                // line: `recentErrors()` is the only channel the report shares,
                // and before this only sync/startup/addon/player-aspect problems
                // reached it (spec C11).
                com.kennyb1201.kbstream.data.reporting.CrashReporter.recordEvent(
                    "tracker",
                    "completion leg failed (simkl=$simklOk mdblist=$mdbListOk " +
                        "trakt=$traktOk bingecat=$bingecatOk)"
                )
                // Retry in-session: the next completion tick re-posts every
                // leg. No cross-launch queue (spec C13 scope).
                trackersMarkedWatched = false
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "tracker completion incomplete (simkl=$simklOk mdblist=$mdbListOk " +
                        "trakt=$traktOk bingecat=$bingecatOk); latch reset for an " +
                        "in-session retry"
                )
                Log.w(
                    TAG,
                    "completion legs simkl=$simklOk mdblist=$mdbListOk trakt=$traktOk " +
                        "bingecat=$bingecatOk; retrying"
                )
            }
            // The completion is on the tracker now, so the Continue Watching
            // feeds are stale. Home's ON_RESUME refresh races this write and
            // can read the pre-completion feed; ask for one more merge so a
            // finished title leaves the rail without waiting for a resume.
            ContinueWatchingRefreshBus.requestRefresh()
        }
    }

    // --- Controls ----------------------------------------------------------

    private fun showLoading(subtitle: String) {
        loadingContainer?.visibility = View.VISIBLE
        // Re-raised after the picture-ready hide dropped the backdrop; the image
        // is in the loader's memory cache, so this is a decode reuse.
        loadingBackdropArtUrl?.let { url ->
            if (loadingBackdropView?.drawable == null) loadingBackdropView?.load(url)
        }
        loadingTitle?.text = itemTitle()
        loadingSubtitle?.text = subtitle
        hideMpvBuffering()
        // A manual source switch raises this splash again over the logo the
        // view still holds; re-showing the container has to re-start the pulse
        // with it (the picture-ready hide cleared it).
        startSplashLogoPulse()
    }

    /**
     * The system asking for memory back while this session is open.
     *
     * MainApplication already answers a trim by dropping the app's caches, and
     * that covers everything a cache owns. What it cannot reach is this engine's
     * load splash: a hardware bitmap is held by the ImageView, not by the
     * loader's cache, so clearing the drawable is the only handle on those ~8 MB
     * - and if the splash is down, nothing is displaying it.
     *
     * The demuxer cache is native and sized once at open (see applyCacheOptions
     * in MpvPlayerView); mpv exposes no runtime setter for it here, so it is
     * left alone rather than rebuilt mid-session.
     */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Same threshold as MainApplication and the main player. API 34+ delivers
        // only UI_HIDDEN (20) and BACKGROUND (40), so there this fires on
        // BACKGROUNDING; API 33 and older also deliver the RUNNING_* levels
        // during playback. MODERATE / COMPLETE are never delivered on API 34+
        // (all five were deprecated in API 35).
        if (level < android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return
        runCatching {
            if (loadingContainer?.visibility != View.VISIBLE) {
                loadingBackdropView?.setImageDrawable(null)
                Log.i(TAG, "memory trim (level $level): load splash art dropped")
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "mpv memory trim level $level: load splash art dropped"
                )
            }
        }
    }

    /**
     * Puts a clearlogo on the splash AND in the chrome's wordmark slot, in place
     * of the name-text fallback.
     *
     * The image loader delivers asynchronously, which is why the pulse waits
     * for the drawable rather than assuming it (see [startSplashLogoPulse]).
     *
     * THE CHROME SLOT TOO (spec 2026-11-28, F2). This used to paint the splash
     * only, and nothing repainted the chrome title after the first frame - so on
     * the manual Exo -> MPV switch the viewer could land in a player whose
     * overlay said plaintext for the rest of the session. The resolve races the
     * first frame: when the first frame won, [updateNowPlayingText] painted the
     * name and the URL landed into a splash that was already gone. Exo has
     * always pushed its resolve into both slots, which is why the same title
     * showed a logo there and not here. The chrome dedups by URL (it knows what
     * it painted or is already fetching), so pushing it twice costs nothing.
     */
    private fun applyClearLogo(url: String) {
        // The chrome first: it is the surface the viewer keeps looking at once
        // the splash is down. Its own failure fallback restores the name text.
        chrome?.showTitleLogo(url) { restoreChromeTitleText() }

        // Coil's builder-block overload, not a pre-built request (spec
        // 2026-11-24, F2): this load is issued from setup, into a view that is
        // inflated but not yet attached, which is exactly the shape that went
        // silent on the main player. The block carries the 8888 opt-out (the
        // splash wordmark is transparent art - see [logoArt]) and the `LOGO:`
        // lines, so this engine's splash answers a field paste the same way.
        loadingLogoView?.loadLogo(url, surface = "mpv-splash")
        loadingLogoView?.visibility = View.VISIBLE
        loadingTitle?.visibility = View.GONE
        startSplashLogoPulse()
    }

    /**
     * A failed chrome logo load restores the name text, the fallback the shared
     * chrome's own [refreshTitle] paints (spec 2026-11-28, F2).
     *
     * This engine draws the title block entirely through the chrome, so the
     * activity has no wordmark views of its own to clear - the reset is the
     * chrome's no-logo paint, which is exactly "drawable cleared, hidden, name
     * shown" (see [PlayerChrome.showTitleLogo]). Leaving the slot on a failed
     * load would hide the title behind an empty box until the next repaint.
     */
    private fun restoreChromeTitleText() {
        chrome?.showTitleLogo(null)
    }

    /**
     * Fetches the title's logo art when the launch handed the player none.
     *
     * The same lookup the ExoPlayer engine's splash does, for the same reason:
     * which logo a playback gets used to depend on WHERE it was started, so the
     * same show showed its clearlogo from the detail page and a text title card
     * from a stream pick (whose add-on meta carries no `logo`). An MPV launch
     * almost never carries the extra, so without this the splash was text on
     * every title while the ExoPlayer splash pulsed the logo.
     *
     * One lookup per session, silent on any outcome: a title with no logo art
     * is ordinary, and its text title is the designed no-logo state.
     */
    /**
     * The launch half of the `LOGO:` trace, the same line the main player
     * writes: engine, whether the intent carried a logo, and the id flavor the
     * splash is resolving. Guarded, because this engine asks for the logo from
     * a setup path that a rebuilt player runs again.
     */
    private fun noteLogoLaunchOnce() {
        if (logoLaunchTraced) return
        logoLaunchTraced = true
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            logoLaunchLine(
                engine = "mpv",
                carriedLogo = !clearLogoUrl.isNullOrBlank(),
                parentId = parentId,
                parentType = parentType,
                // The host and path shape, so both engines' lines answer the
                // same field question (spec 2026-11-23, F2).
                carriedUrl = clearLogoUrl
            )
        )
    }

    private fun resolveClearLogoFromTmdb() {
        if (!clearLogoUrl.isNullOrBlank() || clearLogoLookupStarted) return
        if (parentId.isBlank()) return
        val type = parentType.lowercase()
        if (type != "movie" && type != "series") return
        clearLogoLookupStarted = true
        lifecycleScope.launch {
            // The same shared chain the ExoPlayer session uses: TMDB's wordmark
            // first, fanart's behind it (spec 2026-11-22, F4).
            val url = runCatchingCancellable {
                resolveClearLogoUrl(
                    tmdbRepository,
                    fanartArtRepository,
                    parentId,
                    type
                )
            }.getOrNull() ?: return@launch
            // Recorded first: the guard above reads it.
            clearLogoUrl = url
            applyClearLogo(url)
        }
    }

    /**
     * Starts the splash logo's pulse - the same 1.0 -> 1.08 scale / alpha
     * breathe the ExoPlayer splash runs, so the two engines' load screens are
     * indistinguishable.
     *
     * The art may not have arrived yet: the image loader is asynchronous and
     * the callers run before its delivery, so with no drawable this waits for
     * one (a layout pass that finds art, plus the short fallback, exactly as
     * the ExoPlayer splash does) instead of pulsing nothing. Starting with no
     * art is harmless either way - the slot is empty and the animation is set
     * on the view - so the fallback starts it unconditionally.
     */
    private fun startSplashLogoPulse() {
        val logo = loadingLogoView ?: return
        pulseSplashLogo(logo)
        if (logo.drawable != null) {
            // Art is here: it stands in for the name from now on.
            loadingTitle?.visibility = View.GONE
            return
        }
        if (splashLogoPulseWaitAttached) return
        splashLogoPulseWaitAttached = true
        logo.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    if (logo.drawable != null) {
                        logo.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        splashLogoPulseWaitAttached = false
                        startSplashLogoPulse()
                    }
                }
            }
        )
        // Fallback for the delivery that changes no layout, which the listener
        // above would never see.
        logo.postDelayed({ pulseSplashLogo(loadingLogoView) }, 500L)
    }

    /** The animation itself, and nothing else: see [startSplashLogoPulse]. */
    private fun pulseSplashLogo(logo: ImageView?) {
        if (logo == null || logo.animation != null) return
        logo.startAnimation(AnimationUtils.loadAnimation(this, R.anim.clearlogo_pulse))
    }

    /**
     * Forgets a cached debrid link whose launch failed before the file ever
     * opened - the signature of a link that expired or was pulled. Called from
     * the playback-error path only, which (see MpvPlayerView's END_FILE
     * handling) fires precisely when nothing was ever loaded.
     */
    private fun invalidateCachedLinkBeforeFirstFrame() {
        if (fileLoaded || linkCacheInvalidated) return
        val cacheKey = intent.getStringExtra("played_link_key") ?: return
        linkCacheInvalidated = true
        // Pinned to the LAUNCH profile: a mid-playback switch must not spare
        // the launching profile's dead entry (SD-2).
        PlayedLinkCache.forgetForProfile(this, cacheKey, sessionProfileId)
    }

    /**
     * The host of the source that failed, for the diagnostics lines below.
     *
     * Host only, never the URL: a debrid link carries its token in the query
     * string. The same rule the main player's recordShownFailure follows.
     */
    private fun errorHost(): String? = runCatching {
        java.net.URI(currentUrl).host?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** Honest early refusal for a download, offering Exo-from-download only. */
    private fun refuseDownloadedSession() {
        showError(
            getString(R.string.player_error_playback_failed),
            getString(R.string.player_external_hint_switch_back)
        )
        errorRetryButton?.visibility = View.GONE
        errorNextSourceButton?.visibility = View.GONE
        errorSwitchButton?.visibility = View.VISIBLE
        errorSwitchButton?.text = getString(R.string.player_play_in_kbstream)
    }

    private fun showError(message: String, hint: String) {
        // The card is the moment the viewer SAW the failure, so this is where it
        // enters the diagnostics export - the same rule the main player's
        // recordShownFailure follows (spec C24). The host is the one fact the
        // card cannot show (an expired debrid link and an indexer refusal read
        // identically), and the URL is deliberately never included: a debrid link
        // carries its token in the query string.
        runCatching {
            val summary = buildString {
                append(message.take(120))
                errorHost()?.let { append(" host=").append(it) }
            }
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordEvent(
                source = "playback-mpv",
                summary = summary
            )
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "mpv error card: ${message.take(120)}" +
                    (errorHost()?.let { " host=$it" } ?: "")
            )
        }
        loadingContainer?.visibility = View.GONE
        // The load splash is not coming back over THIS file, so its backdrop goes
        // with it instead of waiting behind the error card: the card is exactly
        // the state a box short of memory sits in, and the next source load
        // re-loads the art (see [loadingBackdropArtUrl]).
        loadingBackdropView?.setImageDrawable(null)
        loadingLogoView?.clearAnimation()
        hideMpvBuffering()
        setControlsVisible(View.GONE)
        errorContainer?.visibility = View.VISIBLE
        errorText?.text = message
        errorHint?.text = hint
        // The card's own SWITCH PLAYER, the same press the control bar's SWITCH
        // makes (see switchToExoPlayer). It is here because a viewer looking at a
        // failure is exactly who wants to try the other engine, and finding the
        // control bar behind a full-screen card is a gesture worth saving them.
        // ExoPlayer is always available where this engine is, so unlike the main
        // player's copy of this button there is no case where a press could not
        // land - and it takes focus, since the card is the only thing on screen.
        errorSwitchButton?.visibility = View.VISIBLE
        if (downloadId != null) {
            // Downloaded session: no retry against a URL MPV cannot play, no
            // next-source list (none exists), only Exo-from-download.
            errorRetryButton?.visibility = View.GONE
            errorNextSourceButton?.visibility = View.GONE
            errorSwitchButton?.text = getString(R.string.player_play_in_kbstream)
        }
        // "TRY NEXT SOURCE" only where the ranked list actually has one left:
        // a dead-end button is worse than none. Kept the secondary action -
        // SWITCH PLAYER stays the card's default focus.
        //
        // The VISIBILITY check stays MERGED (tab = null) even when the session
        // came from a tab: the button must be offered whenever ANY recovery
        // exists, or a tab-exhausted viewer would be left on a card that hides
        // their only way forward. Only the PRESS is tab-scoped (see
        // tryNextSource), and a press with nothing left in the tab opens the
        // SOURCES picker rather than switching.
        val nextSourceVisibility =
            if (nextSourceOrNull(tab = null) != null) View.VISIBLE else View.GONE
        errorNextSourceButton?.visibility =
            if (downloadId == null) nextSourceVisibility else View.GONE
        errorSwitchButton?.post {
            // The card may have gone (a retry took, the source switched) and
            // focus moved on: requesting on a hidden button only takes the
            // D-pad off whatever the viewer is now looking at.
            if (errorContainer?.visibility != View.VISIBLE) return@post
            errorSwitchButton?.requestFocus()
        }
    }

    /**
     * The next source after the one playing now, or null when nothing else is
     * loaded. The list is the same ranked order the SOURCES picker shows, so
     * "next" means what the viewer sees: the row under the current one.
     *
     * [tab] is the SCOPE, and every call site passes it rather than leaning on a
     * default:
     *
     *  - null walks the MERGED list and crosses add-ons - every automatic
     *    recovery, and a manual press made from All;
     *  - an add-on NAME confines the walk to that add-on's rows (see
     *    [SourceAddonSession.tabbedNextIndex]), which is what keeps a manual
     *    press from jumping into another add-on behind the viewer's back. An
     *    exhausted tab answers null and the caller surfaces the picker (see
     *    [tryNextSource]).
     */
    /**
     * Open failures per CDN domain this session has seen (6918, F3).
     *
     * The paste spent all three attempts on one tb-cdn family. A domain that
     * refused twice ends for the session, and its remaining rows are skipped
     * without spending the budget.
     */
    private val mpvHostFails = HashMap<String, Int>()

    /** Rows skipped because their domain had already ended (diagnostics only). */
    private var mpvHostSkipped = 0

    private fun nextSourceOrNull(tab: String?, downshiftFrom: Stream? = null): Stream? {
        val current = currentUrl
        val index = sources.indexOfFirst { it.url == current }
        val start = if (index >= 0) index + 1 else 0
        if (tab != null) {
            val candidate = SourceAddonSession.tabbedNextIndex(
                addons = sourceAddons,
                fromIndex = start,
                dead = sessionDeadAddons,
                tab = tab
            ) { i ->
                val url = sources.getOrNull(i)?.url
                !url.isNullOrBlank() && url != current
            } ?: return null
            return sources.getOrNull(candidate)
        }
        var from = start
        while (true) {
            // The walk's first pass skips every add-on this session has marked
            // dead, its second offers an honest row even from one of them (a
            // dead mark names the add-on, not the row), and the ranker's sunk
            // class answers only when no honest row is left
            // (SourceAddonSession.nextIndex). The blank-URL / same-URL guard
            // below is the pre-existing rule and applies to whichever index the
            // walk lands on.
            val downshiftReference = downshiftFrom
            val prefer: (Int) -> Boolean = if (downshiftReference == null) {
                { true }
            } else {
                { i ->
                    sources.getOrNull(i)?.let {
                        SourceAddonSession.isGenuineStepDown(it, downshiftReference)
                    } ?: true
                }
            }
            val candidateIndex = SourceAddonSession.nextIndex(
                addons = sourceAddons,
                fromIndex = from,
                dead = sessionDeadAddons,
                // Honest/English rows first, the ranker's sunk class only after
                // every one of them has been tried (spec 2026-12-08 addendum).
                sunk = { i ->
                    sources.getOrNull(i)?.let {
                        StreamRanker.isKnownBadStream(it, AppLanguage.preferredContentLanguage(this))
                    } ?: false
                },
                prefer = prefer
            ) ?: return null
            val stream = sources.getOrNull(candidateIndex) ?: return null
            val url = stream.url
            if (!url.isNullOrBlank() && url != current) {
                // 6918 F3: a host family that already refused twice is not
                // worth another attempt, and skipping it here means it does not
                // spend the open-failure budget either.
                if (MpvHostTally.isEnded(mpvHostFails, com.kennyb1201.kbstream.data.addon.hostOfUrl(url))) {
                    mpvHostSkipped += 1
                    from = candidateIndex + 1
                    continue
                }
                return stream
            }
            from = candidateIndex + 1
        }
    }

    /**
     * Runs once per source, [PlaybackRecoveryRules.MPV_OPEN_BUDGET_MS] after its
     * open started (spec 2026-12-14, F3a).
     *
     * The engine's own network timeout is 30 s. A host that refuses, or one
     * whose TLS handshake never completes, spends all of it before the open
     * failure callback fires - and three of those is a minute and a half of
     * splash. This bounds ONE source: twelve seconds after the load starts, a
     * file that has not opened is walked past by the same ladder the callback
     * uses.
     *
     * A budget expiry is about the NETWORK, so it spends an open-failure attempt
     * and nothing else - no add-on is demoted for a host that would not answer,
     * and no cached link is invalidated on a timeout that may be the way.
     */
    private val openBudgetCheck = Runnable {
        if (fileLoaded) return@Runnable
        val host = com.kennyb1201.kbstream.data.addon.hostOfUrl(currentUrl)
        Log.w(
            TAG,
            "Source not open after ${PlaybackRecoveryRules.MPV_OPEN_BUDGET_MS}ms " +
                "(host=${host ?: "-"}) \u2014 trying the next one"
        )
        walkPastOpenFailure(
            failedHost = host,
            detail = "open budget ${PlaybackRecoveryRules.MPV_OPEN_BUDGET_MS}ms expired",
            cardMessage = getString(R.string.player_stream_did_not_open_title)
        )
    }

    /**
     * Starts one source's open clock and its budget (F3a).
     *
     * Called where a file is handed to the engine - the launch and every source
     * switch - so the figure the next trace line prints is THIS file's, and the
     * budget always covers the file currently being opened.
     */
    private fun armOpenBudget() {
        sourceAttemptStartedAtMs = android.os.SystemClock.elapsedRealtime()
        handler.removeCallbacks(openBudgetCheck)
        handler.postDelayed(openBudgetCheck, PlaybackRecoveryRules.MPV_OPEN_BUDGET_MS)
    }

    /** This attempt's host, outcome and duration, in the paste's spelling (F3a). */
    private fun attemptOutcome(host: String?, opened: Boolean): String {
        val ms = (android.os.SystemClock.elapsedRealtime() - sourceAttemptStartedAtMs)
            .coerceAtLeast(0L)
        return "host=${host ?: "-"} result=${if (opened) "open" else "fail"} ms=$ms"
    }

    /**
     * Whether this engine's failure may be answered by the OTHER engine instead
     * of by the walk (spec 2026-12-14, F1).
     *
     * False when a handoff is already under way (the switch's own guard would
     * return silently and the session would sit on a splash), when there is no
     * URL to hand over, and when the arriving extra says the other engine has
     * already refused this very link.
     */
    private fun crossEngineAllowed(): Boolean =
        currentUrl.isNotBlank() && !playerSwitchStarted && intent != null &&
            !isFinishing && !isDestroyed &&
            CrossEngineRetry.mayCross(PlaybackEngineKind.MPV, crossEngineTried)

    /**
     * The open-failure ladder, shared by the engine's own callback and the
     * per-source open budget (spec 2026-12-14, F3).
     *
     * One copy for both: the callback knows the engine's message and the budget
     * knows only that time ran out, but "count it, name the host, end the domain,
     * or park on the card" is the same decision either way, and two copies would
     * drift on the first change to the bound.
     *
     * [detail] is the cause the report ring records; [cardMessage] is what the
     * engine said, shown only when there is nowhere left to walk.
     */
    private fun walkPastOpenFailure(
        failedHost: String?,
        detail: String,
        cardMessage: String
    ) {
        openFailureSourcesTried += 1
        lastAttemptOutcome = attemptOutcome(failedHost, opened = false)
        val hostFails = MpvHostTally.noteFailure(mpvHostFails, failedHost)
        // F5 (spec 2026-12-14): the family is remembered past this session, so
        // the next press can probe its rows first and lead with the other engine.
        if (!isLiveContent && !isTrailerSession && downloadId == null) {
            HostFailureMemory.noteFailure(failedHost, "mpv", android.os.SystemClock.elapsedRealtime())
        }
        // F1: the same link, in the other engine, before this one is written off.
        // An MPV open refusal on a tb-cdn edge is the field's own case: Exo
        // played that kind of row fine. Both engines carry the whole ranked list
        // and the playhead through the handoff, so the successor resumes here and
        // walks on itself if the link really is dead.
        if (crossEngineAllowed()) {
            com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
                com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                    cause = "MPV open failed, crossing engines on the same link",
                    detail = "${CrossEngineRetry.attempt(PlaybackEngineKind.MPV, false, 0L)} " +
                        "attempt=$lastAttemptOutcome -> engine=exo same link " +
                        "hostHints=$hostFails skipped=$mpvHostSkipped"
                )
            )
            // The splash says the neutral thing, never a verdict: the other
            // engine has not had its turn yet (spec F2).
            if (!firstFrameRendered) showLoading(SOURCE_RETRY_SUBTITLE)
            switchToExoPlayer()
            return
        }
        val advance =
            PlaybackRecoveryRules.shouldAdvancePastOpenFailure(
                sourcesTried = openFailureSourcesTried,
                hasAnotherSource = nextSourceOrNull(tab = null) != null
            )
        if (advance) {
            Log.w(
                TAG,
                "Source would not open (${openFailureSourcesTried}/" +
                    "${PlaybackRecoveryRules.MAX_MPV_OPEN_FAILURE_SOURCES})" +
                    " \u2014 trying the next one"
            )
            // Into the same report ring the failed open itself wrote to: without
            // this the card's absence is unexplainable from a dump (see
            // PlaybackEngineTrace).
            com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
                com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                    cause = "MPV open failed",
                    detail = "$detail $lastAttemptOutcome " +
                        "hostFails=$hostFails skipped=$mpvHostSkipped " +
                        "trying the next source " +
                        "($openFailureSourcesTried of " +
                        "${PlaybackRecoveryRules.MAX_MPV_OPEN_FAILURE_SOURCES})"
                )
            )
            showSourceRetryProgress()
            tryNextSource(tab = null)
        } else {
            // Nothing left to walk: the watch ends on the card. The open clock
            // goes with it, so a stale budget cannot fire at a source already
            // left.
            handler.removeCallbacks(openBudgetCheck)
            showError(
                cardMessage,
                getString(R.string.player_stream_offline_hint)
            )
        }
    }

    /**
     * What the viewer sees while a dead source is being replaced (F3c).
     *
     * The 11:08 paste read as a hang: a plain splash, no progress signal, while
     * MPV open failures cycled 1/3..3/3. Two surfaces answer that, and which one
     * depends on whether a picture ever arrived:
     *
     *  - nothing has played, so the LOAD SPLASH is the whole screen: it stays up
     *    and its subtitle says what is happening. The toast alone was easy to
     *    miss over a bare backdrop and it died after a couple of seconds, which
     *    left the rest of the cycle silent;
     *  - the viewer was already watching (a mid-show recovery), so the splash
     *    must not cover the picture: the toast is the whole signal there.
     */
    private fun showSourceRetryProgress() {
        if (firstFrameRendered) {
            showToast(SOURCE_RETRY_TOAST)
            return
        }
        showLoading(SOURCE_RETRY_SUBTITLE)
    }

    /**
     * The error card's retry on ANOTHER source: it replaces the failed file
     * with the next one in the ranked list, saving the viewer a trip through
     * the SOURCES picker. Driven by the card's button, and by two automatic
     * recoveries that mirror the main player's: a source that never OPENED
     * (see the onPlaybackError handler and
     * [PlaybackRecoveryRules.shouldAdvancePastOpenFailure]) and the
     * repeated-rebuffer downshift (see [onMpvBufferingChanged]), so a source
     * that is dead, or one that opens but cannot keep up, is not left to fail
     * on this engine when the list has another one to try.
     *
     * [tab] is the scope, and each caller passes it explicitly (see
     * [nextSourceOrNull]) because the two callers ARE the manual/automatic
     * split:
     *
     *  - the card's own button is the ONE manual advance, so it passes the
     *    picker's tab: the walk stays inside that add-on, and when its rows run
     *    out the card comes down and the SOURCES picker opens - the viewer
     *    chooses there, from the full list, across add-ons if they wish (only
     *    the ADVANCE is ever scoped);
     *  - the open-failure advance passes null, so recovery crosses add-ons
     *    exactly as it always has.
     */
    private fun tryNextSource(tab: String?) {
        val next = nextSourceOrNull(tab)
        if (next == null) {
            // A tab-scoped press has run out of ITS add-on's rows. It must not
            // advance into another add-on behind the viewer's back, and it must
            // not do nothing with no word either. The merged walk keeps its old
            // terminal behaviour: nothing left to try, so the card stays.
            if (tab != null) {
                errorContainer?.visibility = View.GONE
                showPicker(PickerMode.SOURCE)
            }
            return
        }
        // Recovery crosses into the sunk class only after every honest row above
        // it has been tried and failed - the walk is the list's own order, so the
        // only way to reach a foreign-only row is to have run out of the others.
        // It is still said out loud (spec 2026-12-08): a session that ended up on
        // a Polish-only copy has to show it was the last thing left, not a
        // ranking mistake.
        if (StreamRanker.isKnownBadStream(next, AppLanguage.preferredContentLanguage(this))) {
            val pickedIndex = sources.indexOfFirst { it === next }
            val currentIndex = sources.indexOfFirst { it.url == currentUrl }
            // The rows above the pick, described by the walk itself, so a paste
            // can say whether they were sunk, dead-marked or hash rows - the
            // 13:09 paste on 2026-12-09 read `above: 17-21 dead-addon` and could
            // not show that those rows still worked.
            val above = SourceAddonSession.passedAbove(
                sources = sources,
                addons = sourceAddons,
                dead = sessionDeadAddons,
                fromIndex = if (currentIndex >= 0) currentIndex + 1 else 0,
                landed = pickedIndex,
                preferredLanguage = AppLanguage.preferredContentLanguage(this)
            )
            val line = buildString {
                append("source recovery: no honest source left, crossing to ")
                append('#').append(pickedIndex + 1).append('/').append(sources.size)
                append(" · ").append(
                    StreamRanker.explain(
                        next,
                        preferredLanguage = AppLanguage.preferredContentLanguage(this@MpvPlayerActivity)
                    )
                )
                if (above.isNotEmpty()) {
                    append(" · above: ").append(above.joinToString(", "))
                }
            }
            android.util.Log.i("PLAYER", line)
            // A television has no logcat; the session trace is what the
            // diagnostics paste prints (spec 2026-12-08 addendum).
            PlaybackSessionTrace.note(line)
        }
        // The card is otherwise terminal for this engine; the new load replaces
        // it, and a failure of the new source raises the card again with fresh
        // state (see showError).
        errorContainer?.visibility = View.GONE
        switchToSource(next, isAutoRecovery = true)
    }

    /**
     * Re-opens the source that is ALREADY selected, from where it stopped.
     *
     * The card's RETRY, and the action that fits the failure it was raised for:
     * a stream that played for minutes and then ended (see
     * [MpvPlayerView.onStreamDied]) is a dropped segment or an exhausted
     * reconnect, and re-opening the same link is the cheap first answer — where
     * TRY NEXT SOURCE abandons a source that is probably fine.
     *
     * Not a call to [switchToSource]: that refuses a URL that is already
     * current, which is exactly this case. It restates the same reset instead,
     * because a retry IS a fresh read of the file — the stall window that
     * condemned it, the seek clock and the end-of-file bookkeeping all belong
     * to the file being replaced. `completionFiled` deliberately survives, for
     * the same reason it survives a source switch: the episode's own verdict is
     * not something a reload can unsay. The position is carried over, so the
     * viewer resumes where the picture froze rather than at the opening frames.
     */
    private fun retryCurrentSource() {
        val url = currentUrl
        if (url.isBlank()) return
        errorContainer?.visibility = View.GONE
        rebufferDownshift.reset()
        rebufferDownshiftGivenUp = false
        bufferingStartedAtMs = 0L
        sessionRebufferCount = 0
        sessionRebufferTotalMs = 0L
        lastSeekAtMs = 0L
        hideEndPanels()
        val resumeAt = positionMs.coerceAtLeast(0L)
        positionMs = 0L
        startPositionMs = resumeAt
        endedHandled = false
        // Same as a source switch: this file starts again, and the previous
        // end no longer exempts the countdown from a viewer pause.
        endDeclared = false
        showLoading("Reconnecting to this source")
        // A reconnect opens the file again, so it is one more attempt on the
        // same budget (F3a): a source that will not come back inside the window
        // is walked past like any other, and the clock the next trace line
        // prints is this attempt's rather than the session's.
        armOpenBudget()
        loadMpvSurface(
            MpvPlayerView.LoadRequest(
                url = url,
                headers = streamHeaders,
                audioUrl = currentAudioUrl,
                startPositionMs = resumeAt
            )
        )
    }

    // --- Stall watchdog ------------------------------------------------------

    /**
     * Arms the VOD stall watchdog, and is the only thing that starts its tick.
     *
     * The engine's copy of the main player's watchdog: ExoPlayer recovers from
     * a hung stream on its own, and mpv - until this - sat on a frozen frame
     * until the viewer pressed something. Ported rather than reinvented, so the
     * thresholds and the ladder are the main player's own (see
     * NativePlayerActivity.armStallWatchdog and its constants); only the signals
     * differ, because mpv reports a playhead and a demuxer cache instead of a
     * media3 position and buffer.
     *
     * Called from the three moments a session proves it has picture and is
     * playing: the video output's first configuration, the file loading, and a
     * resume. Each call restarts the quiet window, so a session that has just
     * shown it is playing is never judged on progress from before it stopped.
     * It does NOT reset [stallRecoveries]: an arm after a recovery's reload
     * would otherwise hand the session an unlimited budget of reloads.
     */
    private fun armStallWatchdog() {
        if (errorContainer?.visibility == View.VISIBLE) return
        if (endedHandled) return
        if (!fileLoaded) return
        if (surface?.isPaused() == true) return
        val token = ++stallWatchdogToken
        restartStallWindow()
        handler.postDelayed({ tickStallWatchdog(token) }, STALL_TICK_MS)
    }

    /** Restarts the quiet window: the session is considered progressing now. */
    private fun restartStallWindow() {
        stallLastProgressAtMs = System.currentTimeMillis()
        stallLastPositionMs = positionMs
        stallLastBufferedMs = bufferedAheadMs()
    }

    /** mpv's demuxer cache ahead of the playhead, 0 when it reports none. */
    private fun bufferedAheadMs(): Long =
        runCatching { surface?.cacheAheadMs() ?: 0L }.getOrDefault(0L)

    /**
     * One watchdog tick, every [STALL_TICK_MS] while the session is live.
     *
     * A stall is a full [STALL_NO_PROGRESS_MS] with neither the playhead nor
     * mpv's buffered end moving more than [STALL_PROGRESS_MS]. Everything that
     * makes stopping "the viewer's intent, not a stall" - a pause, a seek, a
     * load in flight, the error card, the end of the file - leaves the window
     * alone rather than counting against it.
     */
    private fun tickStallWatchdog(token: Int) {
        if (token != stallWatchdogToken) return
        if (errorContainer?.visibility == View.VISIBLE) return
        if (endedHandled) return
        if (!fileLoaded) return
        val view = surface ?: return
        // Pause is intent. Disarmed by returning, re-armed on the resume.
        if (view.isPaused()) return
        // A load is bringing a file up (the initial one, a source switch, or this
        // watchdog's own reload): what the quiet window measured belongs to a
        // file that is not on screen yet, and a slow first byte is not a stall.
        if (loadingContainer?.visibility == View.VISIBLE) {
            restartStallWindow()
            handler.postDelayed({ tickStallWatchdog(token) }, STALL_TICK_MS)
            return
        }
        // A scrub is in flight, or a seek just landed: the window restarts after
        // it, so a scrub is never interrupted by a recovery of our own.
        if (scrubbing || lastSeekAtMs > stallLastProgressAtMs) {
            restartStallWindow()
            handler.postDelayed({ tickStallWatchdog(token) }, STALL_TICK_MS)
            return
        }

        val position = positionMs
        val buffered = bufferedAheadMs()
        val now = System.currentTimeMillis()

        // Any forward motion - playhead OR downloaded runway - means data is
        // flowing. Real progress also clears the recovery count: the cap bounds
        // a RUN of failures, not a long session's total.
        if (position > stallLastPositionMs + STALL_PROGRESS_MS ||
            buffered > stallLastBufferedMs + STALL_PROGRESS_MS
        ) {
            stallRecoveries = 0
            restartStallWindow()
            handler.postDelayed({ tickStallWatchdog(token) }, STALL_TICK_MS)
            return
        }

        if (now - stallLastProgressAtMs < STALL_NO_PROGRESS_MS) {
            handler.postDelayed({ tickStallWatchdog(token) }, STALL_TICK_MS)
            return
        }

        // Read BEFORE the window resets: the log used to print this after the
        // reset and always claimed a zero-second quiet spell.
        val quietMs = now - stallLastProgressAtMs
        val where = "pos=${position}ms ahead=${buffered}ms quiet=${quietMs}ms"

        if (stallRecoveries >= STALL_MAX_RECOVERIES) {
            // The manual recovery that already exists is now the only sensible
            // next step, so the session lands on the card that offers it - and
            // the watchdog stops, so this cannot become an hour-long loop.
            stallWatchdogToken++
            Log.w(
                "MPV_STALL",
                "No data for ${quietMs}ms ($where) \u2014 giving up after " +
                    "$stallRecoveries recoveries"
            )
            noteStall(
                "MPV stall gave up",
                "$where after $stallRecoveries recoveries"
            )
            // This engine's qualified stall: the source could not keep up after
            // every recovery it was given, so the learned ceiling learns not to
            // reach for that bitrate again (see AutoplayBitrate).
            noteQualifiedStallForCeiling()
            showError(
                getString(R.string.player_stream_stalled_title, quietMs / 1000L),
                getString(R.string.player_stream_stalled_body, STALL_MAX_RECOVERIES)
            )
            return
        }

        stallRecoveries++
        stallLastProgressAtMs = now
        stallLastPositionMs = position
        stallLastBufferedMs = buffered

        // A runway still ahead of the playhead means the picture stopping is not
        // the download stopping. Re-opening the file here would discard exactly
        // that runway and ask a struggling host for it again, turning a slow
        // source into a dead one - so keep the buffer, count the recovery (so
        // this still terminates) and wait another full window.
        if (buffered > STALL_BUFFER_KEEP_MS) {
            Log.w(
                "MPV_STALL",
                "No playhead progress ($where) \u2014 keeping the buffer " +
                    "(recovery $stallRecoveries/$STALL_MAX_RECOVERIES)"
            )
            noteStall(
                "MPV stall, buffer kept",
                "$where (recovery $stallRecoveries/$STALL_MAX_RECOVERIES)"
            )
            handler.postDelayed({ tickStallWatchdog(token) }, STALL_TICK_MS)
            return
        }

        Log.w(
            "MPV_STALL",
            "No data ($where) \u2014 reloading the source at ${position}ms " +
                "(recovery $stallRecoveries/$STALL_MAX_RECOVERIES)"
        )
        noteStall(
            "MPV stall, reloading the source",
            "$where (recovery $stallRecoveries/$STALL_MAX_RECOVERIES)"
        )
        // The manual retry's own path, not a second mechanism: same reload, same
        // position, same "Reconnecting to this source" state, and the same
        // rebuffer-downshift reset it carries. The counter above is why the
        // reload cannot loop forever.
        retryCurrentSource()
        handler.postDelayed({ tickStallWatchdog(token) }, STALL_TICK_MS)
    }

    /**
     * The average bitrate of the row this session is PLAYING, or null when this
     * session may teach the learned ceiling nothing.
     *
     * Read through [AutoplayBitrate.sessionEstimateMbps], the one rule both
     * engines use: the row is matched by the URL actually playing, and a debrid
     * row, a resolved hash link, or a row with no size/runtime answers null. A
     * TorBox CDN resolve says nothing about what a file host will sustain, which
     * is why the debrid set here is the same one the ranker and the pick got.
     */
    private fun ceilingEstimateForThisSession(): Double? =
        AutoplayBitrate.sessionEstimateMbps(
            playedUrl = currentUrl,
            sources = sources,
            sourceAddons = sourceAddons,
            runtimeMinutes = launchRuntimeMinutes,
            debridAddons = DebridAddons.forDevice(this)
        )

    /**
     * The session's qualified-stall half of the learned ceiling - here, the
     * watchdog giving up after every recovery it had.
     *
     * Once per session: a film that stalls repeatedly must not ratchet the
     * ceiling down once per stall.
     */
    private fun noteQualifiedStallForCeiling() {
        if (isLiveContent) return
        if (ceilingStallSeen) return
        ceilingStallSeen = true
        if (ceilingWritten) return
        val estimate = ceilingEstimateForThisSession() ?: return
        ceilingWritten = AppPreferences.noteQualifiedStall(this, estimate)
    }

    /**
     * The session's clean-play half of the learned ceiling: a minute in with no
     * qualified stall raises an EXISTING ceiling to this row's bitrate (see
     * AutoplayBitrate.afterCleanPlay). Read at session end, and only there.
     */
    private fun noteCleanPlaybackForCeiling() {
        if (isLiveContent || ceilingStallSeen || ceilingWritten) return
        if (errorContainer?.visibility == View.VISIBLE) return
        if (!firstFrameRendered) return
        if (positionMs < AutoplayBitrate.CLEAN_PLAY_MS) return
        val estimate = ceilingEstimateForThisSession() ?: return
        ceilingWritten = AppPreferences.noteCleanPlayback(this, estimate)
    }

    /** Writes a stall line into the diagnostics ring the MPV errors also use. */
    private fun noteStall(cause: String, detail: String) {
        com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.note(
            com.kennyb1201.kbstream.data.reporting.PlaybackEngineTrace.describe(
                cause = cause,
                detail = detail
            )
        )
    }

    /**
     * The overlay's visibility, its wall clock, its auto-hide timer and its
     * D-pad focus order all live in the shared [PlayerChrome] now. These are thin
     * delegations, so every existing call site keeps working and the two engines
     * cannot drift apart again. The clock's own 1 Hz tick stays here (see
     * [clockRunnable]) because it rides mpv's progress reporting.
     */
    private fun showControls() {
        chrome?.show()
        startClock()
        // Resolve the next episode's name and overview while the viewer is on
        // this one, so the overlay's Next button hands off its own synopsis
        // rather than the previous episode's (field 2026-12-29).
        prefetchNextEpisodeMeta()
    }

    /** Best-effort next-episode name/overview lookup, once per target. */
    private fun prefetchNextEpisodeMeta() {
        val target = nextEpisodeTarget() ?: return
        val key = "${target.first}:${target.second}"
        if (overlayNextPrefetchKey == key) return
        overlayNextPrefetchKey = key
        lifecycleScope.launch {
            val tmdb = withContext(Dispatchers.IO) {
                runCatchingCancellable { tmdbId() }.getOrNull()
            } ?: return@launch
            val nextEp = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    tmdbRepository.getSeasonEpisodes(tmdb, target.first, parentId)
                }.getOrNull()?.firstOrNull { it.episodeNumber == target.second }
            }
            if (nextEp != null && !isUnaired(nextEp.airDate) &&
                overlayNextPrefetchKey == key
            ) {
                nextEp.name?.takeIf { it.isNotBlank() }?.let { pendingNextEpisodeName = it }
                pendingNextEpisodeOverview = nextEp.overview?.takeIf { it.isNotBlank() }
            }
        }
    }

    private fun setControlsVisible(visibility: Int) {
        if (visibility == View.VISIBLE) {
            chrome?.show()
            startClock()
        } else {
            chrome?.hide()
            clockHandler.removeCallbacks(clockRunnable)
        }
    }

    private fun keepControlsVisible() {
        chrome?.restartAutoHide()
    }

    /** Restarts the 1 Hz clock tick; it stops itself once the bar is down. */
    private fun startClock() {
        clockHandler.removeCallbacks(clockRunnable)
        clockHandler.postDelayed(clockRunnable, 1000L)
    }

    /** Holds the overlay open while one of its buttons has focus. */
    private fun removeAutoHide() {
        chrome?.cancelAutoHide()
    }

    private val controlsVisible: Boolean
        get() = chrome?.isVisible == true

    /**
     * Transient feedback for this engine's buttons and subtitle flow: the
     * platform Toast, the same one the native player raises (see
     * NativePlayerActivity), rather than a TextView in the layout that this
     * activity had to show and time out itself. The hand-rolled version had a
     * race - two lines in quick succession left the first one's GONE runnable
     * armed, and it blanked the second message the moment it fired - and it
     * had to be re-styled off the theme by hand every time the theme grew a
     * variant. [durationMs] is kept as the call sites' way of asking for a
     * long read; it picks the longer platform duration above the short one's
     * own lifetime.
     */
    private fun showToast(message: String, durationMs: Long = 2_500L) {
        showPlayerToast(this, message, long = durationMs > TOAST_SHORT_MAX_MS)
    }

    /** One HDR-dim alpha for every player toast (Appearance B2). */
    private fun showPlayerToast(context: Context, text: String, long: Boolean = false) {
        showPillToast(context, text, long = long, alpha = hdrDimAlpha)
    }

    /**
     * D-pad first. While the overlay is hidden, OK plays/pauses and left/right
     * seek (the press that reveals the controls also does what was asked of
     * it); once it is up, the buttons take focus and OK activates them, which
     * is what a TV remote expects.
     */
    // androidx.core marks ComponentActivity.dispatchKeyEvent @RestrictedApi
    // ("same library group"), which an app cannot satisfy however it calls it.
    // The calls below are `super`, from an override of the same method: the
    // ordinary way to see a key before the view tree does, and the D-pad rules
    // in the doc above depend on being ahead of it.
    //
    // GestureBackNavigation: the KEYCODE_BACK arm below belongs to the player's
    // overlay - it decides whether Back exits playback or only closes what is
    // open - and it is deliberately handled here, ahead of the view tree, so a
    // Back press cannot fall through to the seek bar underneath. The activity
    // also registers an OnBackPressedCallback (the API-36 registration lint
    // asks for) that makes the same decision when the press reaches the
    // dispatcher; this override only pre-empts it for the live player chrome.
    // Migrating the chrome's Back handling onto the dispatcher is a
    // device-tested change, tracked with the API-36 behavior pass.
    @SuppressLint("RestrictedApi", "GestureBackNavigation")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        noteStillThereInteraction(this)
        // MENU opens/closes the player menu (the settings side panel), the same
        // key meaning it has in the main player.
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_MENU) {
            if (settingsOpen) hideSettingsPanel() else showSettingsPanel()
            return true
        }
        // H4: dedicated captions/audio keys stay live while the picker is up;
        // the picker owns the remote, so the key must be handled ahead of the
        // settingsOpen gate (openPickerPanel sets settingsOpen=true).
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && pickerOpen) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_CAPTIONS -> {
                    if (currentPickerMode == PickerMode.SUBTITLE) dismissPicker()
                    else showPicker(PickerMode.SUBTITLE)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> {
                    if (currentPickerMode == PickerMode.AUDIO) dismissPicker()
                    else showPicker(PickerMode.AUDIO)
                    return true
                }
            }
        }
        // The settings panel is a side panel, not a takeover: while it is up the
        // focus system owns the D-pad (BACK still reaches the activity, which
        // closes the panel), exactly as it does in the main player.
        if (settingsOpen) return super.dispatchKeyEvent(event)
        // D3: OK while the brief auto-skip notice is up (and chrome is down)
        // undoes the skip; transport raised on top keeps its own OK.
        if (chrome?.isSkipNoticeVisible == true && !controlsVisible) {
            val confirmKey = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT
            if (confirmKey) {
                if (event.action == KeyEvent.ACTION_UP) chrome?.triggerSkipNoticeUndo()
                return true
            }
        }
        // The INFO panel is the same kind of takeover as a side panel: while it
        // is up nothing below here may act on a press - an OK that fell through
        // would toggle playback behind the readout. OK/ENTER close it, and every
        // other key goes to the view tree: Back in particular is NOT consumed
        // here, so it reaches the activity's registered Back callback, whose
        // first arm is the readout (see the callback's own chain). Handling it
        // as a key is what android's GestureBackNavigation check flags, and the
        // callback is where that press belongs.
        if (infoPanelVisible) {
            val confirm = event.action == KeyEvent.ACTION_DOWN &&
                (
                    event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                        event.keyCode == KeyEvent.KEYCODE_ENTER ||
                        event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                    )
            if (confirm) {
                hideInfoPanel()
                return true
            }
            // UP/DOWN and the page keys scroll the readout instead of falling
            // through to the view tree (see [InfoPanelScroll]): the panel has
            // nothing focusable inside it, so the focus system has no row of its
            // own to move and the bottom of a long readout was unreachable.
            // Held keys keep scrolling - a repeat is the same press again.
            val step = if (event.action == KeyEvent.ACTION_DOWN) {
                InfoPanelScroll.stepFor(event.keyCode)
            } else {
                null
            }
            if (step != null) {
                scrollInfoPanel(step)
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        // F6: dedicated chapter keys step the strip where the device exposes
        // them; with no chapter strip the press is a harmless no-op.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> {
                    if (chapterStripEligible(chapterMarks)) stepToChapter(1)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> {
                    if (chapterStripEligible(chapterMarks)) stepToChapter(-1)
                    return true
                }
            }
        }
        // A visible skip prompt owns OK while the chrome is down: pressing OK
        // during an intro should skip it, not pause underneath the prompt (the
        // same rule the main player uses). With the overlay up the prompt is an
        // ordinary focusable, so OK reaches it through the focus system instead.
        if (chrome?.isSkipIntroVisible == true && !controlsVisible) {
            val confirmKey = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT
            if (confirmKey) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        // Hold OK for the wrong-timing confirm; a short press
                        // still skips once on release.
                        if (event.repeatCount == 0) {
                            skipLongPressFired = false
                            skipLongPressRunnable?.let(handler::removeCallbacks)
                            val runnable = Runnable {
                                skipLongPressFired = true
                                onChromeSkipIntroLongPress()
                            }
                            skipLongPressRunnable = runnable
                            handler.postDelayed(
                                runnable,
                                android.view.ViewConfiguration.getLongPressTimeout().toLong()
                            )
                        }
                    }
                    KeyEvent.ACTION_UP -> {
                        skipLongPressRunnable?.let(handler::removeCallbacks)
                        skipLongPressRunnable = null
                        if (!skipLongPressFired) performSkip()
                        skipLongPressFired = false
                    }
                }
                return true
            }
        }
        // The end-of-episode card owns the remote while it is up: OK is its
        // buttons, not play/pause - the same as in the main player.
        if (nextUpPanel?.visibility == View.VISIBLE) return super.dispatchKeyEvent(event)
        // Same rule for the credits recommendations: LEFT/RIGHT step the picks
        // (parking focus on the first one if it is not inside the panel yet) and
        // every other key goes to the focused pill, so OK activates PLAY /
        // DETAILS instead of toggling playback underneath them.
        if (bywUi?.isVisible == true) {
            val horizontal = event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            // UP/DOWN used to be swallowed because focus search walked out of
            // the row onto the controls overlay - the panel then sat there
            // without the D-pad, so OK on a pick did nothing. What prevents that
            // now is the panel's own vertical chain: the thumbs row for the
            // finished title sits above the pick row, UP from a thumb and DOWN
            // from a pill are self-pinned no-ops, so the press stays inside. With
            // that in place a vertical press is let through to the view tree when
            // the panel has the thumbs to reach (the reported "thumbs visible but
            // unreachable", field 2026-10-28), and a raise without them keeps the
            // old swallow. Any press arriving before the row has focus still
            // parks it on the first pick first, and is swallowed.
            val vertical = event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
            val confirm = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT
            if (event.action == KeyEvent.ACTION_DOWN && vertical) {
                if (bywUi?.hasFocus() == false) {
                    bywUi?.focusFirst()
                    return true
                }
                if (bywUi?.hasTasteRow == true) return super.dispatchKeyEvent(event)
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN && confirm && bywUi?.hasFocus() == false) {
                bywUi?.focusFirst()
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN && horizontal &&
                bywUi?.hasFocus() == false
            ) {
                // Park focus on the first pick, and swallow the press whether or
                // not there was one to park on: the row fills in a beat after
                // the panel opens, and a press that falls through reaches the
                // seek bar underneath, which steps the finished episode. The
                // main player's credits panel already swallows this way.
                bywUi?.focusFirst()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        // An overlay-less hold-to-scrub owns the remote from the moment it
        // starts: its release lands the scrub, and the repeats in between belong
        // to its own timer rather than to the remote's repeat rate. Handled ahead
        // of the ACTION_DOWN gate below because a release is not a press. Any
        // other key ends the scrub (landing it) and is then handled normally.
        if (mpvScrubDirection != 0) {
            val horizontal = event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            if (event.action != KeyEvent.ACTION_DOWN) {
                endMpvHoldScrub()
                return true
            }
            if (horizontal) return true
            endMpvHoldScrub()
        }
        if (event.action == KeyEvent.ACTION_DOWN && errorContainer?.visibility != View.VISIBLE) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_INFO -> {
                    toggleInfoPanel()
                    return true
                }

                KeyEvent.KEYCODE_GUIDE -> {
                    if (parentType.equals("series", ignoreCase = true)) {
                        showEpisodePicker()
                    } else {
                        showControls()
                    }
                    return true
                }

                KeyEvent.KEYCODE_CHANNEL_UP -> {
                    onChromeNext()
                    return true
                }

                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    previousEpisodeOrRestart()
                    return true
                }

                KeyEvent.KEYCODE_CAPTIONS -> {
                    showPicker(PickerMode.SUBTITLE)
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> {
                    showPicker(PickerMode.AUDIO)
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    seekStepBy(-SEEK_STEP_MS)
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    seekStepBy(SEEK_STEP_MS)
                    return true
                }

                // The combined key toggles; the DEDICATED keys are
                // idempotent, exactly as the main player's dispatch treats
                // them. Routing all three through togglePause() meant a plain
                // Play from a CEC remote or a one-button media keyboard PAUSED
                // a playing file, and a Pause while paused resumed it.
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    // A finished session stays finished: a play press after the
                    // end (stray remote button, Bluetooth remote, assistant)
                    // must not restart the episode from the top. Replay is an
                    // explicit seek or a fresh session, not a toggle.
                    if (endedHandled) return true
                    val pauses = surface?.isPaused() == false
                    if (pauses && (!sessionHasPlayed() || spuriousPauseGuardActive())) {
                        noteSpuriousPauseSwallowed("play-pause-key")
                        return true
                    }
                    pausedByFocusLoss = false
                    if (pauses) {
                        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                            "pause landed: play-pause-key"
                        )
                    }
                    surface?.togglePause()
                    showControls()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (endedHandled) return true
                    // Idempotent, and harmless before the first frame (there is
                    // nothing to resume; mpv is already headed for play).
                    pausedByFocusLoss = false
                    surface?.setPaused(false)
                    showControls()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (endedHandled) return true
                    // Before the first frame: the same startup guard the main
                    // player's two PAUSE arms carry. Fire OS emits spurious
                    // MEDIA_PAUSE events around HDMI-CEC and voice-remote
                    // activity, including while the load splash is still up, and
                    // pausing then parked the session on frame 1 with nothing to
                    // resume it. Nothing is on screen to pause until the
                    // playhead has moved, so the press is swallowed.
                    //
                    // F1: those events keep coming AFTER the first frame too, so
                    // the guard is the load's own ten-second window (armed in
                    // onFileLoaded), not the playhead alone.
                    if (!sessionHasPlayed() || spuriousPauseGuardActive()) {
                        noteSpuriousPauseSwallowed("media-pause-key")
                        return true
                    }
                    pausedByFocusLoss = false
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "pause landed: media-pause-key"
                    )
                    surface?.setPaused(true)
                    showControls()
                    return true
                }

                // Headset / Bluetooth remote transport keys - the same three
                // targets the main player's dispatch has (see its MEDIA_NEXT /
                // MEDIA_PREVIOUS / MEDIA_STOP arms). This engine handled only
                // REWIND, FAST_FORWARD and PLAY/PAUSE, so every Next, Previous
                // and Stop from a paired remote did nothing at all.
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    onChromeNext()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    previousEpisodeOrRestart()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    exitPlayer()
                    return true
                }

                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                // Gamepad/remote select: the native player's center arm has it
                // too, so a controller's OK behaves like the D-pad's.
                KeyEvent.KEYCODE_BUTTON_SELECT -> {
                    if (!controlsVisible) {
                        // OK with the chrome down raises the overlay and does
                        // NOTHING else - the native player's first press
                        // (spec: mpv center button, 2026-11-21). It used to
                        // pause here as well: `togglePlayPauseFromControls()`
                        // fired before the chrome came up, so the first OK
                        // paused and the second one (on the seek bar) resumed,
                        // which read as "MPV pauses when I open the controls".
                        //
                        // The toggle is the press AFTER this one: with the
                        // chrome up, focusControls() has landed the D-pad on
                        // the seek bar, whose own OK toggles (see
                        // setupControls). The end-of-playback swallow that
                        // used to live on this press is not needed any more -
                        // the press no longer toggles at all, so it cannot
                        // restart a finished episode either. The end card's own
                        // OK is above this arm and is untouched.
                        showControls()
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!controlsVisible) {
                        // One ten-second step now; if the press is still down
                        // past the hold window it becomes an accelerated scrub
                        // and the overlay stays down until the release (see
                        // beginMpvHoldScrub).
                        beginMpvHoldScrub(
                            if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                        )
                        return true
                    }
                }

                // Back, volume and power belong to the system: showing the
                // overlay for them would swallow the one key that exits.
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE,
                KeyEvent.KEYCODE_POWER -> Unit

                else -> if (!controlsVisible) showControls()
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // --- Audio focus -------------------------------------------------------

    @RequiresApi(Build.VERSION_CODES.O)
    private fun requestAudioFocus() {
        val manager = getSystemService(AudioManager::class.java) ?: return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                // mpv's own audio output does not follow focus, so losing focus
                // has to stop playback explicitly - and gaining it has to start
                // playback again, because nothing else here watches focus (F2,
                // spec 2026-11-17). Without the gain branch a notification or a
                // system sound mid-episode parked the session paused until the
                // viewer pressed play, which reads as "it pauses by itself" and
                // is what the Next Up card then reported as "Paused - playing
                // next when you resume".
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        // Only a loss that stopped a PLAYING session is ours to
                        // undo: a session the viewer had already paused keeps
                        // its pause through the interruption.
                        if (surface?.isPaused() == false) {
                            if (!sessionHasPlayed() || spuriousPauseGuardActive()) {
                                noteSpuriousPauseSwallowed("focus-loss")
                            } else {
                                pausedByFocusLoss = true
                                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                    "pause landed: focus-loss"
                                )
                                surface?.setPaused(true)
                            }
                        }
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        // Resume only our own pause, and only while this screen
                        // is still the one on display: a call ending while the
                        // app is backgrounded must not start audio behind it.
                        val foreground =
                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        if (pausedByFocusLoss && foreground) {
                            pausedByFocusLoss = false
                            surface?.setPaused(false)
                        }
                    }
                }
            }
            .build()
        audioFocusRequest = request
        manager.requestAudioFocus(request)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun abandonAudioFocus() {
        val request = audioFocusRequest ?: return
        getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(request)
        audioFocusRequest = null
    }

    // --- Lifecycle ---------------------------------------------------------

    override fun onStart() {
        super.onStart()
        if (isLiveContent && currentUrl.isNotBlank()) claimTuneLease(currentUrl)
        // A5: a sleep timer belongs to the session/profile that armed it.
        SleepTimer.clearIfProfileChanged(
            com.kennyb1201.kbstream.data.sync.ProfileStorage
                .activeProfileId(applicationContext).orEmpty()
        )
        // A playback session is alive: the idle update install must not fire
        // underneath it (spec 2026-12-08, F2).
        com.kennyb1201.kbstream.data.update.PlaybackPresence.enter()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) requestAudioFocus()
        // Hand the video track back before anything draws (spec 2026-12-08, F7):
        // the decoder was released on the way out, and the session's own
        // position, source and track selections are untouched.
        restoreMpvVideoDecoderAfterBackground()
        // Coming back to a session whose panel was left at the film rate (see
        // onStop): mpv reported its rate when the file loaded, which has already
        // happened, so it is re-offered here rather than waited for. The engage
        // now recognises a panel it is already in the best mode of (or a rate it
        // already put on the surface) and asks for nothing.
        //
        // Offered as RESUME rather than as a fresh PLAYER report (audit AFR C11):
        // the ladder runs the whole engage sequence for a PLAYER offer, so a
        // return that is more than 90 s into the session had its offer refused as
        // late, and on a panel with no better mode it fell through to the surface
        // vote - a request against a live surface mid-playback, which is the one
        // the 2026-10-18 capture links to choppy playback. RESUME is exempt from
        // the window, mode-only, and idempotent against a mode this session
        // already engaged.
        surface?.videoFrameRate()?.let { fps ->
            if (FrameRateMatch.normalise(fps) != null) lastContentFps = fps
            ensureFrameRateMatcher()?.onContentFrameRate(fps, FrameRateSource.RESUME)
        }
    }

    override fun onResume() {
        super.onResume()
        applyVisualNightOverlay()
        rearmFrameRateMatch()
        // Follow-system captions are read continuously; re-apply on return.
        if (surface != null) applySubtitleAppearanceNow()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        noteStillThereInteraction(this)
    }

    /**
     * Re-offers the remembered content rate when the viewer comes back to a
     * session that will not measure it again.
     *
     * [FrameRateMatcher.release] puts the panel back to the mode the rest of the
     * TV interface expects when the player is left ([onStop]), and on this
     * engine the rate is measured exactly once: the probe reads the stream's
     * head at session start, and mpv's own `videoFrameRate` report is the
     * fallback - which for an addon stream is usually nothing at all (see
     * [FrameRateProbe]). A 24 fps film therefore came back from a Back press on
     * a 60 Hz panel, with nothing left alive to re-ask.
     *
     * [onStart]'s own re-offer above is not enough on its own: it can only offer
     * what mpv reports, and mpv reports nothing for the streams this probe
     * exists for. The remembered rate covers those.
     *
     * Three things have to hold, and each is a real reason to do nothing: a rate
     * was actually measured ([FrameRateMatch.resumeRate] refuses a stored
     * `NO_VALUE` exactly as it did on arrival), the setting is still on (it can
     * be switched off while the player is away — and with a transient stop no
     * longer restoring the panel, that is the case that puts the panel back here
     * before returning), and the matcher exists at all. Re-offering a rate the
     * panel is already in is a no-op by
     * [FrameRateMatcher.onContentFrameRate]'s own contract, including the surface
     * hint the mode-first ladder used to fall through to.
     */
    private fun rearmFrameRateMatch() {
        if (!AppPreferences.getMatchFrameRate(this)) {
            // Switched off while we were away: the panel is still at the film
            // rate because a transient stop leaves it alone, so put it back.
            // release() is a no-op when this session never engaged.
            if (frameRateMatcher?.hasEngaged == true) frameRateMatcher?.release()
            return
        }
        // A look at the panel that a pause swallowed belongs to the request that
        // is already out, not to the re-offer below, so it is replayed first
        // (audit AFR S6).
        frameRateMatcher?.resumeDeferredConfirm()
        val fps = FrameRateMatch.resumeRate(lastContentFps) ?: return
        // Created here when it does not exist yet: the matcher used to be built
        // only at session start, so switching the setting ON in Settings and
        // coming back to the SAME player session left matching dead until the
        // title was relaunched (audit AFR C13).
        ensureFrameRateMatcher()
        // Same tag the probe and the matcher log under, so a field capture of
        // "AFR did not re-arm" reads as one sequence.
        Log.i("PLAYER_AFR", "re-arming frame-rate match with $fps fps")
        frameRateMatcher?.onContentFrameRate(fps, FrameRateSource.RESUME)
    }

    override fun onStop() {
        super.onStop()
        releaseTuneLease()
        com.kennyb1201.kbstream.data.update.PlaybackPresence.exit()
        // Second checkpoint for the death marker: from here the ordinary outcome
        // is the system reclaiming a paused player, which the stage records (see
        // PlaybackDeathMarker).
        playbackDeathToken?.let {
            PlaybackDeathMarker.noteStage(
                this,
                it,
                PlaybackDeathMarker.STAGE_BACKGROUND,
                positionMs
            )
        }
        // A hold-to-scrub has no release once the screen is left, so land it
        // here rather than leaving its timer ticking against a paused surface.
        endMpvHoldScrub()
        // The Up Next countdown belongs to the session that just left the
        // screen (mirror of NativePlayerActivity.onStop, whose runnables are
        // also outside the handler that teardown clears). It is a Handler tick,
        // so it fires whether or not the surface is playing - and this one
        // HANDS OFF when it reaches zero: armed at the end of an episode and
        // left running after a Back, it persisted the next episode's handoff and
        // finished an activity that was already gone. The persisted handoff was
        // then delivered to whichever session ran next, which is the 2026-11-23
        // field report (Holy Marvels E4 -> Man on the Inside E1 became E5).
        // A returning session re-arms the countdown from its own end panels, and
        // the HELD state needs no handling here: it was never posted.
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        // mpv is paused just below, so guide writes may proceed again - except on
        // a handoff: Android starts the successor activity before this one's
        // onStop, so the successor has already set the gate active, and clearing
        // it here ran EPG writes un-gated mid-playback (the stall the gate
        // exists to stop).
        if (!playerSwitchStarted && !nextEpisodeHandoffStarted) {
            EpgWriteGate.setPlayerActive(false)
        }
        // Paused and off screen, so the panel goes back to the mode the rest of
        // the TV interface expects — but only when this session is ending. A
        // stop is not always an exit: a pause that turns the screen off, a brief
        // trip away, or the native → MPV switch (which stops this activity
        // without finishing it) all come back to the same playback. Restoring on
        // those made the return re-switch the panel (a full 60 → 24 Hz switch
        // racing the resume), where the open-time switch happens before decode
        // and is smooth; leaving it alone lets the engage find the best mode
        // already current, which is a true no-op. A confirm still waiting is
        // dropped on the transient path: a backstop posted at open must not fire
        // while the player is away. Deliberately not in onPause: Picture-in-
        // Picture keeps the video running, and the matched rate is still the
        // right one there.
        if (isFinishing) frameRateMatcher?.release() else frameRateMatcher?.cancelPending()
        chrome?.cancelAutoHide()
        if (playerSwitchStarted) {
            // Another engine has been launched and this Activity stays in the
            // chain for its result, so it is not destroyed until that session
            // ENDS - and until then libmpv would still be holding its own
            // hardware decoder. On a box that hands out one 4K decode per
            // process, that is the decoder the session now playing is refused
            // when it rebuilds: a source switch there comes back "out of video
            // decoder resources" while starting the same source fresh, with no
            // engine switch behind it, plays immediately. Hand the native
            // instance back here instead - onDestroy then has nothing to
            // release.
            //
            // release() is one-way (the view is never re-initialized), so this
            // is only safe because no path brings playback back to it: both
            // handoffs (ExoPlayer and the external player) finish this session
            // from their launcher's callback the moment the successor returns
            // (see exoSwitchLauncher), so onStart can only run with [surface]
            // already null, and nothing can resume against the released view.
            surface?.release()
            surface = null
            // The file is gone with the surface, so the chapter strip goes too.
            clearChapters()
        } else {
            // Pause rather than tear down: the native instance is released in
            // onDestroy, and a backgrounded player that kept playing would be a
            // bug report of its own.
            //
            // Not a focus pause, so a later GAIN must not undo it (F2): the
            // background is where a call ending would otherwise start audio.
            pausedByFocusLoss = false
            surface?.setPaused(true)
            // Off screen and paused: the hardware decoder goes back to the
            // pool so the next session can have it (spec 2026-12-08, F7). The
            // session itself stays - position, source and tracks are the
            // reason this is a `vid` release rather than a teardown.
            releaseMpvVideoDecoderForBackground()
        }
        // Not when this session is being continued in another engine (the
        // ExoPlayer switch or an installed external player). That engine
        // scrobbles its own "start" and its own "stop"; ours raced the start
        // and ended the Simkl session immediately, so the real stop came back
        // 409 "already ended" and the title was never marked watched.
        // Not when the end-of-episode card already filed this episode and
        // closed its tracker session ([fileEpisodeForHandoff]).
        if (!playerSwitchStarted && !nextEpisodeHandoffStarted && !actorHandoffStarted) {
            // The same verdict the Back path computes ([exitPlayer]): ending the
            // session from the SYSTEM - Home, a call, the task switcher - while
            // the end card is up at 90-95% must file a completion, not a resume
            // point. Exo's onStop has armed this since the credits-tail rule was
            // introduced; MPV's had only the 95% threshold inside saveProgress,
            // so backgrounding there left the episode part-watched and a
            // Continue Watching card with the last few percent on it (audit
            // S-F7, 2026-10-27).
            val pos = runCatching { surface?.positionMs() ?: 0L }.getOrDefault(0L)
            val dur = runCatching { surface?.durationMs() ?: 0L }.getOrDefault(0L)
            val completedOnExit = shouldRecordCompletion(
                playbackEnded = endedHandled,
                endPanelsShown = endPanelsShown,
                positionMs = pos,
                durationMs = dur,
                played = sessionHasPlayed(),
                completionFiled = completionFiled
            )
            // Into the session trace: the exit save is the row Continue
            // Watching reads next, and it was the one write the ring never
            // recorded (audit S-I11, 2026-10-27).
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "exit save: s=${season?.toString() ?: "-"} e=${episode?.toString() ?: "-"} " +
                    "completed=$completedOnExit reason=stop"
            )
            if (fromActorReturn) {
                saveProgress(
                    reason = "stop",
                    forceCompleted = completedOnExit,
                    fallbackPositionMs = startPositionMs,
                    fallbackDurationMs = launchRuntimeMinutes?.let { it * 60_000L }
                )
            } else {
                saveProgress(reason = "stop", forceCompleted = completedOnExit)
            }
            scrobble("stop")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) abandonAudioFocus()
    }

    // --- Chapters -------------------------------------------------------------
    //
    // mpv reports the file's chapters natively (see MpvPlayerView.readChapters),
    // and that stays this engine's source: libmpv is the reference for what a
    // file's chapters are. The strip itself is shared (spec 2026-11-29) - the
    // Exo activity feeds the same row from the container reader
    // (ContainerChapters), so the row no longer says "MPV". The marks are
    // paint-only - they never change what the bar seeks to - so a file without
    // chapters looks exactly as it did before.

    /**
     * Reads the open file's chapters and shows or hides the strip.
     *
     * Run at file-loaded AND from [onTrackListChanged] while the list is still
     * empty (spec 2026-11-30, F2.2.1), because mpv's chapter list is not always
     * there at file-loaded. The visibility gate is "app marks non-empty OR mpv
     * reports a chapter count" (F2.2.2): a file whose per-index reads have not
     * landed yet still has chapters, and the strip must not present a row the
     * engine would refuse to step.
     */
    private fun syncChapters() {
        if (isLiveContent || surface == null) {
            applySyncedChapters(emptyList(), 0)
            return
        }
        val view = surface ?: return
        val generation = ++chapterSyncGeneration
        val manifestUrl = currentUrl.takeIf { ContainerChapters.isManifestUrl(it) }
        val manifestHeaders = streamHeaders
        chapterReadExecutor.execute {
            if (manifestUrl != null) {
                // F7: MPV has no container chapter index for HLS/DASH; read
                // the manifest's own chapter list and apply it through the
                // same normalised path.
                val marks = runBlocking {
                    ContainerChapters.read(manifestUrl, manifestHeaders, cacheDir, durationMs)
                }.orEmpty()
                runOnUiThread {
                    if (generation == chapterSyncGeneration) {
                        applySyncedChapters(marks, marks.size)
                    }
                }
                return@execute
            }
            val rawMarks = runCatching { view.readChapters() }.getOrDefault(emptyList())
            val rawCount = runCatching { view.readChapterCount() }.getOrDefault(0)
            runOnUiThread {
                if (generation == chapterSyncGeneration) {
                    applySyncedChapters(rawMarks, rawCount)
                }
            }
        }
    }

    /** Applies the mpv reads on the UI thread, normalising before paint (C1/C3). */
    private fun applySyncedChapters(rawMarks: List<ChapterMark>, rawCount: Int) {
        chapterMarks = if (isLiveContent) emptyList() else normaliseChapters(rawMarks, durationMs)
        nativeChapterCount = if (isLiveContent) 0 else rawCount.coerceAtMost(MAX_CHAPTER_COUNT)
        val hasChapters = chapterMarks.isNotEmpty() || nativeChapterCount > 0
        // A partial read is never a final answer (F6), and the paste has to see
        // it: mark count vs mpv's own count, host-free (spec 2026-12-08, F5).
        if (nativeChapterCount > 0 && chapterMarks.size != nativeChapterCount) {
            PlaybackSessionTrace.note(
                "CHAPTERS: mpv marks=${chapterMarks.size} chapters=$nativeChapterCount"
            )
        }
        chapterRow?.visibility = if (hasChapters) View.VISIBLE else View.GONE
        if (hasChapters) wireChapterButtons()
        // C3: a single chapter is not a strip, and its PREV/NEXT would be dead.
        val stripReady = chapterStripEligible(chapterMarks) ||
            (chapterMarks.isEmpty() && nativeChapterCount >= 2)
        if (!stripReady) chapterRow?.visibility = View.GONE
        chrome?.setChapters(chapterMarks, durationMs)
        chrome?.setChapterStripVisible(hasChapters)
        if (!stripReady) chrome?.setChapterStripVisible(false)
        Log.i(
            "PLAYER_CHAPTERS",
            "sync: ${chapterMarks.size} mark(s), mpv chapters=$nativeChapterCount " +
                "fileLoaded=$fileLoaded"
        )
        // The readout only follows marks the app can name. With the native
        // fallback alone there is no title to show, and the last known one must
        // not be replaced by a blank or by a guessed name - but a file with no
        // chapters at all takes the stale title with it.
        if (chapterMarks.isNotEmpty()) {
            refreshChapterTitle(positionMs)
        } else if (!hasChapters) {
            chapterNow?.text = ""
        }
    }

    /**
     * Attaches the strip's two taps. Called at inflation AND from every
     * [syncChapters] that shows the row (spec 2026-11-30, F2.1.3):
     * `setOnClickListener` is idempotent, so the row cannot be visible with no
     * listener attached.
     */
    private fun wireChapterButtons() {
        chapterRow?.findViewById<TextView>(R.id.chapter_prev)?.let { prev ->
            prev.setOnClickListener { stepToChapter(-1) }
            // The focus listener is the ACTIVITY's, installed once: the chrome
            // wraps whatever listener it finds to add the focus hold, and a
            // second install here would replace that wrapper (and the hold with
            // it). The click above is the one that must be re-asserted.
            if (prev.onFocusChangeListener == null) {
                prev.setOnFocusChangeListener { view, focused ->
                    applyPillBackground(view as TextView, selected = false, focused = focused)
                }
                applyPillBackground(prev, selected = false, focused = false)
            }
        }
        chapterRow?.findViewById<TextView>(R.id.chapter_next)?.let { next ->
            next.setOnClickListener { stepToChapter(1) }
            if (next.onFocusChangeListener == null) {
                next.setOnFocusChangeListener { view, focused ->
                    applyPillBackground(view as TextView, selected = false, focused = focused)
                }
                applyPillBackground(next, selected = false, focused = false)
            }
        }
        updateChapterStepDescriptions()
    }

    /** C5: PREV/NEXT announce where they land, e.g. "PREV 2/10". */
    private fun updateChapterStepDescriptions() {
        val count = chapterMarks.size
        if (count == 0) return
        val current = chapterMarks.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
        chapterRow?.findViewById<TextView>(R.id.chapter_prev)?.contentDescription =
            chapterStepDescription(this, getString(R.string.player_chapter_prev), current + 1, count)
        chapterRow?.findViewById<TextView>(R.id.chapter_next)?.contentDescription =
            chapterStepDescription(
                this,
                getString(R.string.player_chapter_next),
                (current + 2).coerceAtMost(count),
                count
            )
    }

    /**
     * A press on the strip's PREV / NEXT.
     *
     * Both engines resolve the press through the same mark rule (spec
     * 2026-11-29, F1): PREV is the last mark starting more than a second before
     * the playhead (`prevChapterMark`), so a press well inside a chapter
     * restarts that chapter and a press inside its first second goes to the
     * chapter before it. libmpv's own `add chapter -1` had no restart at all -
     * it jumped to the previous chapter's start however deep the playhead was -
     * which is why the strip no longer steps the player's chapter and seeks to
     * the mark instead. NEXT lands in the same place either way
     * (`nextChapterMark` is the first mark ahead), but it takes the same path so
     * both buttons share one rule and one label fix.
     *
     * With no mark in that direction the press does nothing - no wrap, no jump
     * to the file's start or end - exactly as Exo's `?: return`.
     *
     * One case does not go through the mark rule (spec 2026-11-30, F2.2.2): the
     * app has no marks but mpv reports a chapter count, which is how a
     * late-arriving chapter list looks. There the press steps mpv's own chapter,
     * the pre-unification behaviour - a visible strip is never a dead one.
     */
    private fun stepToChapter(direction: Int) {
        if (chapterMarks.isEmpty()) {
            // mpv knows chapters the app's list cannot see yet (F2.2.2): step
            // mpv's own chapter, which is what these buttons did before the
            // shared mark rule landed - and never leave a visible strip dead.
            if (nativeChapterCount > 0) {
                surface?.addChapter(direction)
                Log.i(
                    "PLAYER_CHAPTERS",
                    "step $direction through mpv: marks=0 chapters=$nativeChapterCount"
                )
            }
            return
        }
        // The view's own last observed time-pos, with the 1 Hz field as the
        // fallback: this is the closest MPV equivalent of Exo's live
        // player.currentPosition, and a read a second stale is what would put a
        // PREV press on the wrong side of the grace.
        val position = (surface?.positionMs() ?: positionMs).coerceAtLeast(0L)
        val target = if (direction < 0) {
            prevChapterMark(position, chapterMarks)
        } else {
            nextChapterMark(position, chapterMarks)
        } ?: return
        // The one seek entry point, so the step gets the same seek stamping as
        // every other MPV seek (see rebufferFollowsSeek).
        seekTo(target.timeMs)
        // Paint the landing rather than where the press came from (F2): the
        // label would otherwise name the chapter just left until the next tick.
        refreshChapterTitle(target.timeMs)
    }

    /** Updates the strip's readout to the chapter the playhead is inside. */
    private fun refreshChapterTitle(position: Long) {
        val label = chapterNow ?: return
        label.text = currentChapterTitle(position).orEmpty()
    }

    /**
     * The title of the chapter containing [position], or null when the file has
     * no chapters (or none has started yet - the strip stays blank until the
     * first mark). Kids/spoiler profiles get the numbered placeholder (C3/C4).
     */
    private fun currentChapterTitle(position: Long): String? {
        val rawTitle = chapterMarks.lastOrNull { it.timeMs <= position }?.title
        val index = chapterMarks.indexOfLast { it.timeMs <= position }
        if (index < 0) return null
        return displayChapterTitle(
            this,
            rawTitle,
            index,
            kids = activeKidsMaxAge() != null,
            spoilerFree = AppPreferences.getSpoilerFree(this)
        )
    }

    /** Drops the chapter strip; the file that carried it is gone. */
    private fun clearChapters() {
        chapterSyncGeneration++
        chapterMarks = emptyList()
        nativeChapterCount = 0
        chapterResyncs = 0
        chapterNow?.text = ""
        chapterRow?.visibility = View.GONE
        chrome?.setChapters(emptyList(), 0L)
        chrome?.setChapterStripVisible(false)
    }

    override fun onDestroy() {
        releaseTuneLease()
        PlaybackEngineBridge.stop()
        PlaybackEngineBridge.clear(PlaybackEngineBridge.Engine.MPV)
        pipActionReceiver?.let { runCatching { unregisterReceiver(it) } }
        pipActionReceiver = null
        // Back to browsing, in whatever orientation the phone is now held.
        // Released before the superclass tears the window down, while the
        // activity can still take the request.
        com.kennyb1201.kbstream.FormFactor.releasePlaybackOrientation(this)
        super.onDestroy()
        // A destroyed activity is a finished session, so the marker goes with
        // it - before the teardown below, any part of which can throw, and
        // token-guarded so a successor that already armed is left alone.
        playbackDeathToken?.let { PlaybackDeathMarker.clear(this, it) }
        // The INFO panel's own tick (2026-12-06): a destroy with the readout up
        // must not leave it reposting against a dead window.
        infoRefreshHandler.removeCallbacks(infoRefreshRunnable)
        // Safety net for a player that never reached onStop: leaving this
        // set would hold guide writes back for the life of the process.
        EpgWriteGate.setPlayerActive(false)
        // Fullscreen exit: restore the background browsing warm-ups after a
        // hand-off chain has really ended.
        (application as? com.kennyb1201.kbstream.MainApplication)
            ?.restoreBrowsingAfterPlayback()
        // Safety net for a session destroyed without a stop of its own;
        // release() is a no-op once onStop has already restored the panel.
        frameRateMatcher?.release()
        frameRateMatcher = null
        afrHoldHandler.removeCallbacksAndMessages(null)
        sleepTimerSection?.release()
        // A5: exiting the player clears its sleep timer; engine switches and
        // the next-episode chain are the same session and keep it.
        if (!playerSwitchStarted && !nextEpisodeHandoffStarted && !actorHandoffStarted) {
            SleepTimer.cancel()
        }
        // The one teardown MPV's chrome needs even though onStop already
        // cancels its countdown (spec 2026-11-30, audit P3): a destroy that
        // somehow skipped onStop must not leave the runnable holding this
        // activity. The chrome owns the timer, so its owner releases it.
        chrome?.release()
        addonSubtitleFetchJob?.cancel()
        addonSubtitleFetchJob = null
        // Disarm the stall watchdog before its handler is cleared: a tick that
        // was already queued must not run against the released surface below.
        stallWatchdogToken++
        handler.removeCallbacksAndMessages(null)
        clockHandler.removeCallbacksAndMessages(null)
        // Safety net for a session destroyed without a stop of its own: the
        // countdown must not outlive the activity that armed it, because firing
        // it hands off from a dead session. The blanket clear below covers this
        // handler too; the explicit call is the one that says why.
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        nextUpCountdownHandler.removeCallbacksAndMessages(null)
        // The scrub handler needs this one more than the three above do: its
        // runnable RE-POSTS itself from inside its own callback, so a session
        // that never reached onStop (a finish() from the end card, a kill while
        // the panel was already gone) leaves a live timer that still owns this
        // Activity through [mpvScrubRunnable] and keeps seeking into a surface
        // that is released two lines below. Nothing else can stop it: the ramp
        // ends on a key-up that will never come. onStop lands the scrub on the
        // ordinary path; this is the safety net under that.
        mpvScrubHandler.removeCallbacksAndMessages(null)
        touchHintHandler.removeCallbacksAndMessages(null)
        touchHint = null
        // The learned ceiling's clean-play write, read while the playhead and
        // the error card still exist to answer with (see AutoplayBitrate).
        noteCleanPlaybackForCeiling()
        surface?.release()
        surface = null
        clearChapters()
    }

    // --- Sleep timer ---------------------------------------------------------

    /**
     * The rows this session can offer. Read through the activity rather than
     * captured once, so the panel section and the main player's are built from
     * the same rule even though this engine resolves none of the live ones.
     */
    internal fun sleepTimerChoices(): List<SleepTimerOption> = sleepTimerOptions(
        this,
        isLive = false,
        isEpisode = season != null && episode != null,
        hasProgramEnd = false
    )

    /**
     * Arms (or clears) the timer. A fade already in progress is undone here:
     * "Off" pressed during the last twenty seconds of a timer has to bring the
     * sound back rather than silence the rest of the film.
     */
    internal fun chooseSleepTimer(option: SleepTimerOption) {
        SleepTimer.select(
            option = option,
            nowMs = System.currentTimeMillis(),
            profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage
                .activeProfileId(applicationContext).orEmpty()
        )
        sleepFadeGain = 1f
        surface?.setOutputGain(1f)
        sleepTimerSection?.refresh()
        // The deadline counts whether or not anything is playing.
        armSleepTimerTick()
    }

    /**
     * The sleep timer's own once-a-second tick.
     *
     * It used to ride mpv's `time-pos` report, which STOPS while the surface is
     * paused - so a one-minute timer armed and then paused fired minutes late,
     * and only once the viewer resumed (spec C7). The deadline is wall clock, so
     * the tick that enforces it has to be too. The fade itself is unchanged: it
     * goes through [applyVolume]/setOutputGain on this same pass, so a resume
     * during the fade still climbs back to the right level.
     */
    private val sleepTimerTick = object : Runnable {
        override fun run() {
            enforceSleepTimer()
            if (SleepTimer.state.value.isArmed) handler.postDelayed(this, 1_000L)
        }
    }

    /** Starts (or restarts) the sleep timer's independent tick. */
    private fun armSleepTimerTick() {
        handler.removeCallbacks(sleepTimerTick)
        if (SleepTimer.state.value.isArmed) handler.postDelayed(sleepTimerTick, 1_000L)
    }

    /**
     * The sleep timer: the last [SLEEP_FADE_MS] fade to silence, then the session
     * stops. Called from BOTH the independent tick above and the progress tick -
     * whichever lands first, and the tick keeps it honest while paused.
     */
    private fun enforceSleepTimer() {
        val state = SleepTimer.state.value
        if (!state.isArmed) {
            restoreSleepFade()
            return
        }
        // "End of episode" has no deadline to count: it is honored where the
        // file actually ends (see onPlaybackEnded).
        if (state.stopsAtEndOfItem) return
        val remaining = (state.deadlineMs ?: return) - System.currentTimeMillis()
        val gain = sleepFadeGain(remaining)
        if (gain != sleepFadeGain) {
            sleepFadeGain = gain
            surface?.setOutputGain(gain)
        }
        if (remaining > 0L) return
        exitForSleepTimer(savePartialProgress = true)
    }

    private fun restoreSleepFade() {
        if (sleepFadeGain == 1f) return
        sleepFadeGain = 1f
        surface?.setOutputGain(1f)
    }

    /**
     * Leaves the player for a sleep timer that fired, or for one armed to stop
     * at the end of what was playing.
     *
     * The same two decisions the main player makes: it finishes rather than
     * holding a stopped frame on screen until the TV's own idle timer gives up,
     * and it disarms the binge chain first so the Up Next countdown cannot start
     * the next episode from behind a session that is already leaving.
     *
     * [savePartialProgress] is false on the end-of-episode path, where the
     * caller has already recorded the title as finished: saving again from here
     * would overwrite that completion with the resume point it was just
     * reported as.
     */
    private fun exitForSleepTimer(savePartialProgress: Boolean) {
        SleepTimer.cancel()
        cancelNextUpAutoAdvance()
        // Latch the handoff: whatever else runs as this activity goes down must
        // not start another episode.
        nextEpisodeHandoffStarted = true
        sleepFadeGain = 1f
        surface?.setOutputGain(1f)
        surface?.setPaused(true)
        if (savePartialProgress) saveProgress(reason = "sleep_timer")
        mediaSession?.release()
        mediaSession = null
        showToast(getString(R.string.player_toast_sleep_stopped), 3_000L)
        finish()
    }

    // --- PiP ----------------------------------------------------------------

    /**
     * A Home press pops the picture into the corner instead of ending playback,
     * exactly as it does in the main player. This engine used to be the one
     * exception: it is the engine for anime and Dolby Vision titles, so those
     * were precisely the sessions where HOME dropped the viewer out of what they
     * were watching. The guards are shared with the main player (see PipSupport),
     * so both engines enter PiP - and refuse to - under the same rules.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        enterPipIfEnabled()
    }

    override fun onPause() {
        super.onPause()
        // Belt and braces, as in the main player: onUserLeaveHint does not fire
        // for every way a window can lose focus, and this is skipped once the
        // corner window is already up.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isInPiPMode) {
            enterPipIfEnabled()
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPiPMode = isInPictureInPictureMode
        // The control bar is built for a full screen: in the corner it would
        // cover the picture, and the next press belongs to the system's PiP
        // chrome anyway. Playback itself is untouched - playing on in the corner
        // is the whole point.
        if (isInPictureInPictureMode) {
            removeAutoHide()
            setControlsVisible(View.GONE)
        }
        // Batch F4: Zoom/Fill/forced aspect survives the PiP round trip.
        surface?.setAspectMode(resizeModeIndex)
    }

    private fun enterPipIfEnabled() {
        // A handoff must not become a PiP window: `switchToExoPlayer` /
        // `switchToExternal` stop mpv and launch the successor while this
        // activity is still pausing, and PiP would keep `onStop` from running
        // the surface release the successor's decoder needs (see PipSupport).
        // `nextEpisodeHandoffStarted` owns the same shape: that path finishes
        // this activity after filing the episode.
        val playing = surface?.isPaused() == false &&
            !endedHandled &&
            sessionHasPlayed() &&
            errorContainer?.visibility != View.VISIBLE
        if (pipActionReceiver == null) {
            pipActionReceiver = registerPipActionReceiver(this) { action ->
                onPipAction(action)
            }
        }
        val skipStamp = activeSkipStamp
        val skipLabel = skipStamp?.type?.buttonLabel(this)
        val skipAvailable = skipStamp != null
        val actions = if (playing) {
            pipRemoteActions(
                context = this,
                playing = true,
                nextAvailable = !isLiveContent &&
                    parentType.equals("series", ignoreCase = true) &&
                    season != null && episode != null,
                skipIntroAvailable = skipAvailable,
                skipLabel = if (skipAvailable) skipLabel else null
            )
        } else {
            emptyList()
        }
        enterPipMode(
            this,
            handingOver = playerSwitchStarted || nextEpisodeHandoffStarted,
            videoWidth = surface?.videoWidth() ?: 0,
            videoHeight = surface?.videoHeight() ?: 0,
            playing = playing,
            actions = actions,
            title = itemTitle(),
            aspectIndex = resizeModeIndex,
            defaultAspectIndex = AppPreferences.getDefaultAspectRatio(this)
        )
    }

    private fun onPipAction(action: String) {
        when (action) {
            PIP_ACTION_PLAY_PAUSE -> {
                if (!endedHandled) togglePlayPauseFromControls()
            }
            PIP_ACTION_NEXT -> onChromeNext()
            PIP_ACTION_SKIP_INTRO -> {
                if (activeSkipStamp != null) performSkip()
            }
            PIP_ACTION_SEEK_BACK -> seekPipBy(-PIP_SEEK_STEP_MS)
            PIP_ACTION_SEEK_FORWARD -> seekPipBy(PIP_SEEK_STEP_MS)
        }
    }

    private fun seekPipBy(deltaMs: Long) {
        if (endedHandled) return
        surface?.seekBy(deltaMs)
    }

    private fun exitPlayer() {
        surface?.setPaused(true)
        // Leaving from the end-of-episode card means the episode is over: save
        // it as watched rather than as a resume point, so backing out of the
        // card does not leave the finished episode unmarked with its old bar.
        val pos = runCatching { surface?.positionMs() ?: 0L }.getOrDefault(0L)
        val dur = runCatching { surface?.durationMs() ?: 0L }.getOrDefault(0L)
        val completedOnExit = shouldRecordCompletion(
            playbackEnded = endedHandled,
            endPanelsShown = endPanelsShown,
            positionMs = pos,
            durationMs = dur,
            played = sessionHasPlayed(),
            completionFiled = completionFiled
        )
        val actorReturn = fromActorReturn
        saveProgress(
            reason = "exit",
            forceCompleted = completedOnExit,
            fallbackPositionMs = if (actorReturn) startPositionMs else null,
            fallbackDurationMs = if (actorReturn) {
                launchRuntimeMinutes?.let { it * 60_000L }
            } else {
                null
            }
        )
        scrobble("stop")
        finish()
    }

    // --- Helpers -----------------------------------------------------------

    private fun itemTitle(): String {
        // The episode segment comes from the one shared formatter (audit
        // 2026-11-30, P2), so the splash title, the logs and this line read the
        // same «S02 · E07» Exo's chrome does. The U+2014 / U+00B7
        // separators around it are this line's own.
        val episodeSegment = season?.let { s ->
            episode?.let { e -> PlayerEpisodePicker.episodeLabel(s, e) }
        }
        return when {
            itemName.isBlank() -> "Playback"
            episodeSegment != null && !episodeTitle.isNullOrBlank() ->
                "$itemName \u2014 $episodeSegment \u00b7 $episodeTitle"

            episodeSegment != null -> "$itemName \u2014 $episodeSegment"
            else -> itemName
        }
    }

    // --- PlayerChromeHost: the shared overlay's calls into this engine --------
    //
    // This is a rename of the calls the control bar already made by hand: play /
    // pause, next, the pickers, aspect, settings, info, the engine switch and the
    // skip prompt all reach the same methods they always did.

    /**
     * E5: pause holds the bar up, matching ExoPlayer. Live/catch-up keep their
     * own timing; a paused VOD session must not drop its controls.
     */
    override fun chromeMayAutoHide(): Boolean {
        if (!isLiveContent && surface?.isPaused() != false) return false
        return true
    }

    override fun chromeIsPlaying(): Boolean = surface?.isPaused() == false

    override fun chromePlaybackSpeed(): Float = playbackSpeed

    override fun chromePositionMs(): Long = positionMs

    override fun chromeDurationMs(): Long = durationMs

    override fun onChromePlayPause() {
        // Swallowed at the end of playback (see togglePlayPauseFromControls).
        togglePlayPauseFromControls()
        chrome?.refreshPanelContext()
    }

    override fun onChromeSeekTo(positionMs: Long) {
        seekTo(positionMs)
        // The release's exact landing (spec 2026-11-30, audit P5). The chrome's
        // release seeks first and ends the drag after it, so [chromeScrubInFlight]
        // is still true here - and the drag's last progress frame can sit short
        // of the landing, so the label has to name the chapter it actually
        // seeked to. Guarded on the drag: an ordinary seek repaints nothing.
        if (chromeScrubInFlight) refreshChapterTitle(positionMs)
        if (!chromeIsPlaying()) chrome?.refreshPanelContext(positionMs)
    }

    // ── The bar's finger drag (U-F3) ───────────────────────────────────
    // The main player answers the chrome's drag callbacks and this engine did
    // not, so a drag on the bar moved the thumb and asked mpv for preview frames
    // while the picture carried on playing underneath - the bar said one thing
    // and the video did another. The three callbacks are the whole fix: pause
    // for the drag, follow it at the same throttle the main player uses, and put
    // the play state back on release.

    /** True between a drag's start and its release, so re-entry cannot re-capture. */
    private var chromeScrubInFlight = false

    /** Whether the drag started on a playing picture, which is what it restores. */
    private var wasPlayingBeforeChromeScrub = false

    /** The last follow-seek's uptime, throttling [TOUCH_FOLLOW_SEEK_MS]. */
    private var lastChromeFollowSeekMs = 0L

    override fun onChromeScrubStart() {
        if (chromeScrubInFlight) return
        chromeScrubInFlight = true
        val playing = surface?.isPaused() != true
        wasPlayingBeforeChromeScrub = playing
        if (playing) surface?.togglePause()
    }

    override fun onChromeScrubProgress(positionMs: Long) {
        // The strip's label follows the scrub target from the very first move -
        // before the throttle below decides whether this frame seeks, because
        // the title is the scrub's own readout and costs nothing (spec
        // 2026-11-30, audit P5). Without it the label named the chapter the drag
        // STARTED in until the drag ended: the progress tick skips the title
        // while `scrubbing` (see the tick), so nothing moved it.
        refreshChapterTitle(positionMs)
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastChromeFollowSeekMs < TOUCH_FOLLOW_SEEK_MS) return
        lastChromeFollowSeekMs = now
        seekTo(positionMs)
    }

    override fun onChromeScrubEnd() {
        if (!chromeScrubInFlight) return
        chromeScrubInFlight = false
        if (wasPlayingBeforeChromeScrub && surface?.isPaused() == true) surface?.togglePause()
        wasPlayingBeforeChromeScrub = false
    }

    override fun onChromeNext() {
        // The scheme-aware target, not `episode + 1`: on a show whose files hold
        // two segments each, adding one lands on the middle of a file the viewer
        // is already inside.
        val rawTarget = nextEpisodeTarget() ?: return
        // The same air-date gate the end-of-playback panel goes through, and
        // the same one the main player's Next button has had since the unaired
        // episode report: an UNGATED press is how a show that is caught up
        // launched the invented season-end episode - S19E1 for a series whose
        // last season is S18 - straight into stream resolution, one press after
        // the panel had (correctly) offered the recommendations instead.
        lifecycleScope.launch {
            val target = airedNextEpisodeTarget(
                context = this@MpvPlayerActivity,
                target = rawTarget,
                tmdbId = runCatchingCancellable { tmdbId() }.getOrNull(),
                showId = parentId,
                sessionSeason = season
            )
            if (target == null) {
                // Out of episodes: the same words the main player uses, rather
                // than a Next button that looks broken.
                showToast(getString(R.string.player_toast_next_not_aired))
                return@launch
            }
            val overview = if (target == rawTarget) pendingNextEpisodeOverview else null
            launchNextEpisode(target.first, target.second, episodeOverview = overview)
        }
    }

    /**
     * MEDIA_PREVIOUS: the main player's rule (see its MEDIA_PREVIOUS arm) -
     * step back to the start of this episode, and hand over to the previous one
     * only once the playhead is already there, so a double press walks back
     * through a binge while a single press rewatches what is playing.
     */
    private fun previousEpisodeOrRestart() {
        val position = runCatching { surface?.positionMs() ?: 0L }.getOrDefault(0L)
        if (position > PREVIOUS_RESTART_WINDOW_MS) {
            seekTo(0L)
            return
        }
        val showSeason = season ?: return
        val showEpisode = episode ?: return
        if (showEpisode <= 1) return
        launchNextEpisode(showSeason, showEpisode - 1)
    }

    override fun onChromeOpenSourcePicker() = showPicker(PickerMode.SOURCE)

    override fun onChromeOpenEpisodes() = showEpisodePicker()

    override fun onChromeOpenAudioPicker() = showPicker(PickerMode.AUDIO)

    override fun onChromeOpenSubtitlePicker() {
        if (isTrailerSession) return
        showPicker(PickerMode.SUBTITLE)
    }

    override fun onChromeOpenSpeedPicker() = showPicker(PickerMode.SPEED)

    override fun onChromeOpenAspectPicker() = cycleAspect()

    override fun onChromeOpenSettings() = showSettingsPanel()

    override fun onChromeOpenInfo() = toggleInfoPanel()

    override fun onChromeSwitchPlayer() = switchToExoPlayerFromButton()

    override fun onChromeOpenExternal() = switchToExternal()

    override fun onChromeSkipIntro() = performSkip()

    override fun onChromeSkipIntroLongPress() = showWrongTimingConfirm()

    override fun onChromeSkipDismiss() {
        dismissSkipPrompt()
    }

    override fun chromeTitleInfo(): ChromeTitleInfo = ChromeTitleInfo(
        clearLogoUrl = clearLogoUrl,
        itemName = itemName,
        // The chrome's episode line, from the one shared formatter (audit
        // 2026-11-30, P2). A movie never carries an episode label, so the
        // shared chrome also keeps the Next button out of its D-pad walk even
        // if a launch handed a stray season/episode pair (E5).
        episodeLabel = if (parentType.equals("movie", ignoreCase = true)) {
            null
        } else {
            season?.let { s ->
                episode?.let { e -> PlayerEpisodePicker.episodeLabel(s, e) }
            }
        },
        episodeTitle = episodeTitle,
        overview = overview,
        badges = currentBadges,
        cast = castMembers,
        panel = panelData
    )

    override fun chromeSegment(positionMs: Long): PanelSegment? {
        val stamp = effectiveIntroStamps().firstOrNull { AutoSkipRules.isInside(it, positionMs) }
            ?: return null
        return when (stamp.type) {
            IntroDbMarkerType.Intro -> PanelSegment.Intro
            IntroDbMarkerType.Recap -> PanelSegment.Recap
            IntroDbMarkerType.Credits -> PanelSegment.Credits
            IntroDbMarkerType.PostCredits -> PanelSegment.PostCredits
            else -> null
        }
    }

    override fun onChromeBonusVideoPressed(video: PlayerPanelVideo) {
        com.kennyb1201.kbstream.ui.detail.DetailTrailerLaunch.play(
            context = this,
            scope = lifecycleScope,
            video = com.kennyb1201.kbstream.data.tmdb.TmdbVideo(
                key = video.key,
                site = video.site,
                type = video.type,
                name = video.name.takeIf { it.isNotBlank() }
            ),
            imdbId = panelData.imdbId,
            tmdbId = panelData.tmdbId,
            type = panelData.type,
            titleName = panelData.title
        )
    }

    override fun onChromeCastPressed(member: PlayerCastMember) = navigateToActor(member)

    override fun chromeKidsProfile(): Boolean =
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.kidsMaxAge != null

    override fun chromeSpoilerFree(): Boolean = AppPreferences.getSpoilerFree(this)

    override fun onChromePanelPersonRequested(
        personId: Int,
        onResult: (PlayerPanelPersonCard?) -> Unit
    ) {
        lifecycleScope.launch {
            val card = withContext(Dispatchers.IO) {
                loadPlayerPanelPersonCard(
                    repository = tmdbRepository,
                    personId = personId,
                    currentTitleId = panelData.tmdbId,
                    currentTitleName = panelData.title,
                    context = this@MpvPlayerActivity
                )
            }
            onResult(card)
        }
    }

    override fun onChromePanelRecommendationPressed(rec: PlayerPanelRecommendation) {
        val type = if (rec.mediaType.equals("movie", ignoreCase = true)) "movie" else "series"
        val id = "tmdb:${rec.id}"
        surface?.setPaused(true)
        saveProgress(
            reason = "recommendation",
            fallbackPositionMs = positionMs.coerceAtLeast(0L),
            fallbackDurationMs = launchRuntimeMinutes?.let { it * 60_000L }
        )
        BywHandoff.clear(this)
        BywHandoff.persist(
            this,
            BywHandoff.PendingByw(
                action = "go_details",
                type = type,
                id = id,
                name = rec.title,
                posterUrl = rec.posterUrl
            )
        )
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra("player_result_action", "go_details")
                putExtra("byw_type", type)
                putExtra("byw_id", id)
                putExtra("byw_name", rec.title)
                putExtra("byw_poster", rec.posterUrl)
            }
        )
        finish()
    }

    /** Batch B: background fill after the file opens; never before first frame. */
    private fun startPanelColdFillIfNeeded() {
        if (panelColdFillStarted) return
        panelColdFillStarted = true
        val requestPanel = panelData
        val requestUrl = currentUrl
        val requestSeason = season
        val requestEpisode = episode
        lifecycleScope.launch {
            val kids = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.kidsMaxAge != null
            val hideUnreleased = AppPreferences.getHomeRailHideUpcoming(this@MpvPlayerActivity)
            val profileLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage
                .metadataLanguageTag(this@MpvPlayerActivity)
            val onlyShowLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage
                .browseFilter(this@MpvPlayerActivity)
            val hiddenTitleKeys = com.kennyb1201.kbstream.data.library.HiddenTitles.keys(this@MpvPlayerActivity)
            val result = withContext(Dispatchers.IO) {
                resolveColdPanelFill(
                    repository = tmdbRepository,
                    current = requestPanel,
                    routeId = parentId,
                    seasonHint = requestSeason,
                    episodeHint = requestEpisode,
                    kids = kids,
                    hideUnreleased = hideUnreleased,
                    profileLanguage = profileLanguage,
                    onlyShowLanguage = onlyShowLanguage,
                    hiddenTitleKeys = hiddenTitleKeys,
                    context = this@MpvPlayerActivity
                )
            }
            if (requestPanel !== panelData || requestUrl != currentUrl ||
                requestSeason != season || requestEpisode != episode
            ) {
                return@launch
            }
            if (result.changed) {
                panelData = result.panel
                val refreshedCast = panelBandCast(result.panel, castMembers)
                if (refreshedCast != castMembers) {
                    castMembers = refreshedCast
                    chrome?.notifyCastDataUpdated()
                }
                chrome?.notifyPanelDataUpdated()
            }
            startPanelMoreFromIfNeeded()
        }
    }

    /**
     * Runtime More From prefetch after file open / changed cold fill. Identity
     * is captured and re-checked on landing (same guard as cold fill); an open
     * panel defers its rebind to the next open through notifyPanelDataUpdated.
     */
    private fun startPanelMoreFromIfNeeded() {
        val requestPanel = panelData
        val requestUrl = currentUrl
        val requestSeason = season
        val requestEpisode = episode
        if (requestPanel.crew.none { member ->
                member.jobs.any {
                    it.trim().equals("Director", ignoreCase = true) ||
                        it.trim().equals("Writer", ignoreCase = true)
                }
            }
        ) {
            return
        }
        val key = buildString {
            append(requestPanel.tmdbId ?: 0).append('|')
            append(requestPanel.type.orEmpty()).append('|')
            append(requestPanel.title.orEmpty()).append('|')
            append(requestSeason ?: -1).append('|')
            append(requestEpisode ?: -1).append('|')
            append(requestUrl).append('|')
            requestPanel.crew.forEach { member ->
                append(member.id).append(':')
                member.jobs.forEach { job ->
                    append(job.trim().lowercase()).append(',')
                }
                append(';')
            }
        }
        if (key == panelMoreFromKey) return
        panelMoreFromKey = key
        panelMoreFromJob?.cancel()
        panelMoreFromJob = lifecycleScope.launch {
            val result = loadMoreFromCrew(
                repository = tmdbRepository,
                panelData = requestPanel,
                onlyShowLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage
                    .browseFilter(this@MpvPlayerActivity),
                hiddenTitleKeys = com.kennyb1201.kbstream.data.library.HiddenTitles
                    .keys(this@MpvPlayerActivity)
            )
            if (requestPanel !== panelData || requestUrl != currentUrl ||
                requestSeason != season || requestEpisode != episode
            ) {
                if (panelMoreFromKey == key) panelMoreFromKey = null
                return@launch
            }
            if (result != panelData.moreFrom) {
                panelData = panelData.copy(moreFrom = result)
                chrome?.notifyPanelDataUpdated()
            }
        }
    }

    // ── the chrome's focus policy (spec 2026-11-30, audit P4) ────────────────

    /**
     * Parks the D-pad on the skip prompt while it is up, exactly as the native
     * engine does.
     *
     * This engine used to take the chrome's default here (false), so a raise
     * with the prompt up landed on play/pause while the same moment on the
     * native engine landed on the prompt. The button is the chrome's, so the
     * focus call is the chrome's too; false when there is no prompt lets the
     * chrome fall through to play/pause as before.
     */
    override fun chromeFocusPrimary(): Boolean = chrome?.focusSkipIntro() == true

    /**
     * The credits panel owns the D-pad while it is foreground: raising or
     * auto-hiding the controls overlay must not take focus onto the seek bar or
     * the play/pause target underneath the picks.
     */
    override fun chromeMayTakeFocus(): Boolean = bywUi?.isVisible != true

    /**
     * UP from the control row: the skip prompt while it is up, else the scrub
     * bar.
     *
     * The chrome re-points every control button's UP at this answer on every
     * raise (PlayerChrome.applyFocusUpTarget), so the default answer - the scrub
     * bar - is why UP could never reach the prompt in one press: the press was
     * aimed at the bar by name, not left to the focus search. The native engine
     * only escapes this by parking on the prompt; this names it instead.
     */
    override fun chromeFocusUpTargetId(): Int =
        if (chrome?.isSkipIntroVisible == true) {
            R.id.chrome_skip_intro
        } else {
            R.id.chrome_seekbar
        }

    companion object {
        private const val TAG = "PLAYER_MPV"
        private const val STATE_POSITION_MS = "mpv_position_ms"
        private const val COMPLETION_THRESHOLD_RATIO = 0.95f
        private const val MIN_RESUME_POSITION_MS = 10_000L
        private const val SEEK_STEP_MS = 10_000L
        private const val PERIODIC_SAVE_INTERVAL_MS = 5_000L

        /**
         * How many 1 Hz ticks may re-read an incomplete chapter list (F6).
         *
         * Enough for a list whose per-index properties arrive a beat after the
         * count, few enough that a file whose reads never land stops asking.
         */
        private const val CHAPTER_RESYNCS = 10

        /**
         * How long a hold-scrub's readout stays up after the release, and the
         * delay before a buffering blip is allowed to paint a spinner. Both are
         * the main player's numbers, so the two engines feel the same.
         */
        private const val SCRUB_READOUT_HOLD_MS = 900L
        private const val MPV_BUFFERING_SPINNER_DELAY_MS = 400L

        /**
         * What the load splash says while a dead source is being replaced, and
         * the toast that stands in for it once a picture is up (F3c, spec
         * 2026-12-14). One spelling for both surfaces: the paste reads them.
         */
        private const val SOURCE_RETRY_SUBTITLE = "Trying another source\u2026"
        private const val SOURCE_RETRY_TOAST = "That source won't open. Trying the next one\u2026"

        /**
         * How often the stall watchdog looks. Same cadence as the main player's
         * (NativePlayerActivity.stallTickMs): often enough to catch a stall
         * promptly, lazy enough to cost nothing.
         */
        private const val STALL_TICK_MS = 2_000L

        /** A full quiet window with no progress at all is a declared stall. */
        private const val STALL_NO_PROGRESS_MS = 30_000L

        /** Playhead or buffered-end motion beyond this counts as progress. */
        private const val STALL_PROGRESS_MS = 500L

        /** Recoveries per quiet spell, before the session gives up (Exo's cap). */
        private const val STALL_MAX_RECOVERIES = 4

        /** This much runway still ahead means "keep the buffer", not "reload". */
        private const val STALL_BUFFER_KEEP_MS = 1_000L

        /**
         * How far into an episode a MEDIA_PREVIOUS press still means "rewind
         * this one" rather than "go back one": the same five seconds the main
         * player's arm uses, so a remote behaves the same on either engine.
         */
        private const val PREVIOUS_RESTART_WINDOW_MS = 5_000L

        /**
         * What the INFO panel's VIDEO/AUDIO rows read while the engine is up
         * but nothing has opened yet: the same words the settings panel's
         * stream row shows in that state (see [diagnosticsText]), so the two
         * readouts cannot describe the same moment differently.
         */
        private const val WAITING_FOR_FILE = "Waiting for the file to open"

        /**
         * Above this a [showToast] call wants the platform's longer duration.
         * (LENGTH_SHORT is ~2s and LENGTH_LONG ~3.5s, hence the gap between
         * the 2.5s default and the 4s/5s reads that pass an explicit value.)
         */
        private const val TOAST_SHORT_MAX_MS = 3_000L

        /** Set when the handoff reason was the box running out of video decoders. */
        const val FALLBACK_REASON_DECODER = "decoder"

        /** Set when the handoff reason was any other unrecoverable error. */
        const val FALLBACK_REASON_ERROR = "error"

        /**
         * Set when the extractor refused the container itself — WMV/ASF and
         * anything else Media3 has no progressive extractor for (AVI is not
         * one of them: media3 ships an AviExtractor). The
         * decoder ladder cannot touch this: the failure arrives before a track
         * exists, so libmpv's own FFmpeg demuxers are the only thing that can
         * open the file.
         */
        const val FALLBACK_REASON_CONTAINER = "container"

        /**
         * Set when the viewer pressed the control bar's SWITCH button: the
         * same handoff, but nothing failed - so the notices must not call
         * this the backup engine.
         */
        const val FALLBACK_REASON_MANUAL = "manual"

        /**
         * Set when playback changed engines because the FILE's subtitles are a
         * bitmap format this app's ExoPlayer engine does not draw (VobSub and
         * DVBSubs; PGS draws there now - see SubtitleTrackRules.bitmapRenderable).
         * Nothing about the video failed: the handoff is for the subtitles, and
         * libmpv renders them with libass and its own demuxers.
         *
         * Without this the failure was silent - the track armed, matched the
         * preferred language, and drew nothing, raising no exception for the
         * decoder ladder to react to.
         */
        const val FALLBACK_REASON_SUBTITLE = "subtitle"

        private const val EXTRA_STREAM_URL = "stream_url"

        /**
         * Canonical parent id resolved by whichever engine started playback.
         * The handoff passes it so the MPV session's history row lands under
         * the same parentId the ExoPlayer session wrote — Continue Watching
         * groups by that column, and two flavors of the same title means two
         * cards.
         */
        const val EXTRA_HISTORY_PARENT_ID = "history_parent_id"

        /** True when ExoPlayer handed this session over (shows a notice). */
        const val EXTRA_MPV_FALLBACK = "mpv_fallback"

        /** Why the handoff happened, for the notice and the diagnostics log. */
        const val EXTRA_MPV_FALLBACK_REASON = "mpv_fallback_reason"

        /**
         * How often the AFR hold looks at the panel. The matcher throttles its
         * own reads to one per 20 s and repairs once per session, so this is
         * only the tick that gives it the chance (audit AFR C4).
         */
        private const val AFR_HOLD_TICK_MS = 5_000L
    }
}

/** Rough key/value reader for the "Key: Value" per-line header extra. */
private fun parseHeaders(raw: String): Map<String, String> {
    if (raw.isBlank()) return emptyMap()
    return raw.lineSequence().mapNotNull { line ->
        val trimmed = line.trim()
        if (trimmed.isBlank()) return@mapNotNull null
        val separator = trimmed.indexOf(':')
        if (separator <= 0) return@mapNotNull null
        val key = trimmed.substring(0, separator).trim()
        val value = trimmed.substring(separator + 1).trim()
        if (key.isBlank() || value.isBlank()) null else key to value
    }.toMap()
}
