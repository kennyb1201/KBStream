package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import coil3.load
import com.kennyb1201.kbstream.data.library.EpisodeRatingStore
import com.kennyb1201.kbstream.data.player.PlayerPanelData
import com.kennyb1201.kbstream.data.player.PlayerPanelNextEpisode
import com.kennyb1201.kbstream.data.player.PlayerPanelPersonCard
import com.kennyb1201.kbstream.data.player.PlayerPanelRecommendation
import com.kennyb1201.kbstream.data.player.PlayerPanelReview
import com.kennyb1201.kbstream.data.player.PlayerPanelVideo
import com.kennyb1201.kbstream.ui.actor.ActorEntryRole
import com.kennyb1201.kbstream.ui.actor.actorTitleEntryKey
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import com.kennyb1201.kbstream.ui.detail.formatUsd
import java.time.LocalDate
import java.util.Locale
import com.kennyb1201.kbstream.ui.components.loadLogo
import com.kennyb1201.kbstream.ui.components.showPillToast
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.FormFactor

/**
 * Everything the overlay's title block draws, gathered once by the host.
 *
 * The two activities already hold these facts; this is the shape they hand over
 * so the shared chrome never reaches back into the activity per field. Each is
 * optional and the overlay hides what is blank, exactly as both players did.
 */
data class ChromeTitleInfo(
    val clearLogoUrl: String? = null,
    val itemName: String? = null,
    val episodeLabel: String? = null,
    val episodeTitle: String? = null,
    val overview: String? = null,
    val badges: List<StreamBadge> = emptyList(),
    val cast: List<PlayerCastMember> = emptyList(),
    val panel: PlayerPanelData = PlayerPanelData()
)

/** The IntroDB segment the context line may name at the playhead. */
enum class PanelSegment { Intro, Recap, Credits, PostCredits }

/**
 * The activity side of the shared overlay.
 *
 * One method per thing the overlay can ask of its player. This is a rename of
 * the calls the two activities already make, not new logic: `onChromePlayPause`
 * is the play/pause press that both already handle, `chromePositionMs` is the
 * playhead both already expose, and so on. Implementing it lets either engine
 * drive the same chrome with no overlay code of its own.
 */
interface PlayerChromeHost {
    // Transport
    fun chromeIsPlaying(): Boolean
    fun chromePositionMs(): Long
    fun chromeDurationMs(): Long
    /** G1: the current speed, so the ends-at estimate accounts for it. */
    fun chromePlaybackSpeed(): Float = 1f
    fun onChromePlayPause()
    fun onChromeSeekTo(positionMs: Long)

    /**
     * A touch drag on the seek bar has begun. The Exo engine pauses for the drag
     * so the follow-seeks it makes have no playback deadline to miss; the default
     * does nothing, which leaves the MPV engine's own seek handling alone.
     */
    fun onChromeScrubStart() {}

    /**
     * The drag moved the thumb to [positionMs]. Called on every user progress
     * change, so an engine that wants the picture to follow must throttle this
     * itself; the default does nothing.
     */
    fun onChromeScrubProgress(positionMs: Long) {}

    /**
     * The drag ended (after [onChromeSeekTo], the exact landing). An engine that
     * paused in [onChromeScrubStart] restores its play state here; the default
     * does nothing.
     */
    fun onChromeScrubEnd() {}

    fun onChromeNext()

    // Pickers & panels
    fun onChromeOpenSourcePicker()

    /**
     * The Episodes button. Only ever called for a series, because the button is
     * hidden everywhere else (see [PlayerChrome.setEpisodesAvailable]) - the
     * default keeps a test double compiling.
     */
    fun onChromeOpenEpisodes() {}
    fun onChromeOpenAudioPicker()
    fun onChromeOpenSubtitlePicker()
    fun onChromeOpenSpeedPicker()
    fun onChromeOpenAspectPicker()
    fun onChromeOpenSettings()
    fun onChromeOpenInfo()
    fun onChromeSwitchPlayer()
    fun onChromeOpenExternal()
    fun onChromeSkipIntro()

    /** Long-press the skip button: offer to hide this wrong-timing segment (F4). */
    fun onChromeSkipIntroLongPress() {}

    /** D2 phone swipe-away dismiss of the skip prompt; Back is the TV equivalent. */
    fun onChromeSkipDismiss() {}

    /**
     * Batch D: asked lazily after focus settles on a cast/crew tile. The
     * default answers null so test doubles keep compiling; both engines wire
     * the shared loader. Results must be delivered on the main thread.
     */
    fun onChromePanelPersonRequested(personId: Int, onResult: (PlayerPanelPersonCard?) -> Unit) {
        onResult(null)
    }

    /** Batch G: a More Like This / collection tile was pressed. Default no-op. */
    fun onChromePanelRecommendationPressed(rec: PlayerPanelRecommendation) {}

    // Info the overlay draws
    fun chromeTitleInfo(): ChromeTitleInfo

    /**
     * IntroDB segment under the playhead, for the panel's first line. The
     * default names none, which keeps test doubles and cold runs unchanged;
     * the panel then shows the chapter alone, or nothing.
     */
    fun chromeSegment(positionMs: Long): PanelSegment? = null

    /** A bonus video row was pressed; the host launches it in the trailer player. */
    fun onChromeBonusVideoPressed(video: PlayerPanelVideo) {}

    /**
     * A cast tile was pressed: open that actor's page (spec 2026-11-30, F1.4).
     *
     * Required, deliberately. This used to be an optional companion interface
     * ([PlayerChromeCastHost]) that the MPV engine implemented and the Exo one
     * did not - and because the band's listener was attached only for a host
     * that had it, the Exo engine's tiles were rebuilt listener-less by the
     * first-frame repaint and looked identical while doing nothing. With the
     * callback on the required interface, a host that cannot route a cast tap
     * cannot compile. A host with no cast to draw never reaches this: [bindCast]
     * hides the band for an empty list.
     */
    fun onChromeCastPressed(member: PlayerCastMember)

    /** A4: profile is a kids profile (reviews and bonus videos stay hidden). */
    fun chromeKidsProfile(): Boolean = false

    /** A4: spoiler-free masking for panel Next Episode and the episode picker. */
    fun chromeSpoilerFree(): Boolean = false

    // Auto-hide, focus and scrub policy. Every one of these has a default that
    // reproduces the MPV engine's behaviour exactly, so only an engine that
    // needs to differ (the Exo engine, whose overlay answers to live TV and to
    // panels that can own the screen while the bar is up) overrides them.

    /**
     * Whether the bar may drop itself right now. The default is "yes"; an engine
     * whose panel owns the screen while the bar is up - or whose paused/live
     * session must keep it up - answers no here rather than running a second
     * auto-hide timer of its own.
     */
    fun chromeMayAutoHide(): Boolean = true

    /**
     * The auto-hide countdown fired. Returns true when the engine has taken the
     * bar down itself: the Exo engine's hideControls() ends a scrub and dismisses
     * panels as well, so it owns the whole response. The default (false) makes
     * the chrome hide itself, which is the MPV engine's whole answer.
     */
    fun onChromeAutoHide(): Boolean = false

    /**
     * Whether the bar may take the D-pad as it comes up. An engine with a panel
     * that was raised first returns false, so raising the overlay never steals
     * that panel's focus.
     */
    fun chromeMayTakeFocus(): Boolean = true

    /**
     * Whether the seek bar may become the bar's first stop. Live television has
     * no duration to scrub, so the Exo engine answers false there and lands on
     * its primary button instead.
     */
    fun chromeSeekBarScrubbable(): Boolean = true

    /**
     * Where UP goes from the control bar.
     *
     * The layout names the scrub bar, which is right for a session with a
     * timeline. A session that hides that row (live television) has to name
     * another stop, because focusing a GONE view is how a press gets lost:
     * the Exo engine answers with a control in the same row, since the live
     * program block above the bar is display-only and cannot take focus.
     */
    fun chromeFocusUpTargetId(): Int = R.id.chrome_seekbar

    /**
     * Parks the D-pad on the engine's primary control, for an engine whose first
     * stop is not play/pause (the Exo engine raises a live channel's CH up, or
     * the skip prompt while it is up). Returns true when it took focus; the
     * default returns false and leaves play/pause to the chrome.
     */
    fun chromeFocusPrimary(): Boolean = false
}

/**
 * Why a title slot is being repainted (spec 2026-11-24, F2/F4).
 *
 * The repaint is only allowed to re-issue a request that has NOT landed, and
 * only in the situations where a re-issue is a repair rather than a duplicate:
 *
 *  - [SETUP] is the setup paint, which runs twice back to back on both engines.
 *    It never re-issues a URL it already requested - that second cancel was the
 *    bug round 2 fixed.
 *  - [SWITCH] is a source switch. The splash goes back up and the title block
 *    is painted from the new source's facts, so an unlanded logo is re-fetched
 *    unconditionally: the second splash is exactly where the 2026-11-24 report
 *    saw no logo.
 *  - [FIRST_FRAME] means the callback arrived, so a load issued before it has
 *    had its chance.
 *
 * Both retrying repaints are also what bounds an unlanded request's life: see
 * [PlayerChrome.MAX_LOGO_ATTEMPTS].
 */
enum class LogoRepaint {
    SETUP,
    SWITCH,
    FIRST_FRAME
}

/**
 * When an unlanded logo request may be issued again (spec 2026-11-24, F2).
 *
 * Pure, so the matrix is pinned by a test rather than by reading three call
 * sites: the setup paint never retries (it runs back to back, and re-issuing
 * there is the cancel round 2 fixed), a source switch always does (the splash
 * is back up and the wordmark must be re-fetched), and anything else waits until
 * the first frame has arrived or the grace has passed since the request - the
 * two moments that say the in-flight load has had its chance.
 *
 * [MAX_ATTEMPTS] is the stop: three issues of one URL, then the trace says the
 * retries gave up. Silent death is what made the field report unreadable, not a
 * missing retry, so the cap is part of the answer, not a limitation of it.
 */
internal object LogoRetryPolicy {

    /** How long an unanswered request is given before a plain repaint may retry. */
    const val GRACE_MS = 10_000L

    /** Issues of one URL per surface, the first included. */
    const val MAX_ATTEMPTS = 3

    fun shouldRetry(
        repaint: LogoRepaint,
        attempts: Int,
        requestedAtMs: Long,
        nowMs: Long,
        firstFrameSeen: Boolean
    ): Boolean {
        if (repaint == LogoRepaint.SETUP) return false
        if (attempts >= MAX_ATTEMPTS) return false
        if (repaint == LogoRepaint.SWITCH) return true
        return firstFrameSeen || nowMs - requestedAtMs >= GRACE_MS
    }
}

/**
 * The player overlay, once, for every engine.
 *
 * Both activities used to inflate their own copy of this chrome and wire it
 * themselves - the same views, the same order, wired twice and drifting apart.
 * This class owns the one layout ([R.layout.player_chrome], included by both
 * activities) and drives it entirely through a [PlayerChromeHost]: every button
 * calls the matching host method, [refreshProgress] paints the transport from the
 * host's playhead, [refreshTitle] paints everything [ChromeTitleInfo] carries,
 * and [setChapters] hands the marks to the shared chapter bar.
 *
 * Auto-hide timing and D-pad focus order live here too, unchanged from the two
 * activities' own: the bar comes up on [show] (focusing the bar unless a skip
 * prompt is up, exactly as both did), holds itself open while one of its controls
 * has focus, and drops again after [AUTO_HIDE_MS] without input.
 *
 * `root` is the included layer ([R.id.chrome_layer]): the overlay container is
 * found inside it, so an activity that includes the layout passes the layer and
 * nothing else. The engine-specific views (the Exo-only live block and channel
 * buttons, and the chapter strip both engines inflate into `chrome_extra_seek`)
 * stay in the activity as siblings of the include and are not touched here.
 */
class PlayerChrome(
    private val root: View,
    private val host: PlayerChromeHost,
    private val autoHideMs: Long = AUTO_HIDE_MS
) {

    private val overlay: View? = root.findViewById(R.id.chrome_root)
    private val clearLogo: ImageView? = root.findViewById(R.id.chrome_clear_logo)
    private val itemName: TextView? = root.findViewById(R.id.chrome_item_name)

    /**
     * The logo URLs this slot has painted and is still waiting on.
     *
     * A repaint is only cheap if it does not re-issue the load: Coil cancels the
     * request already on its way to an ImageView when a new `load` lands on it,
     * so three setup paints and a first-frame repaint used to throw away every
     * fetch but the last - which is how a carried logo vanished while the paste
     * showed no failure (spec 2026-11-24, F1/F3). A new URL simply supersedes
     * both, because issuing it cancels the old request; the old success can no
     * longer mark the new URL.
     */
    private var loadedLogoUrl: String? = null
    private var requestedLogoUrl: String? = null

    /**
     * When [requestedLogoUrl] was issued, and how many times this session has
     * tried it (spec 2026-11-24, F1/F2).
     *
     * The 2026-11-24 paste is a load that was issued and never called back: no
     * `loaded`, no `load-failed`, no `cancelled`. The dedup above made that one
     * silent death permanent for the whole session, because it skipped on
     * REQUESTED rather than on LANDED. The attempt count is what bounds the
     * retries instead of looping them.
     */
    private var requestedAtMs = 0L
    private var logoAttempts = 0
    private var retryExhaustedNoted = false
    private val episodeLabel: TextView? = root.findViewById(R.id.chrome_episode_label)
    private val episodeTitle: TextView? = root.findViewById(R.id.chrome_episode_title)
    private val overview: TextView? = root.findViewById(R.id.chrome_overview)
    private val infoBlock: View? = root.findViewById(R.id.chrome_info)
    private val clock: TextView? = root.findViewById(R.id.chrome_clock)
    private val endsAt: TextView? = root.findViewById(R.id.chrome_ends_at)
    private val seekRow: View? = root.findViewById(R.id.chrome_seekbar_row)

    /**
     * Whether this session has a timeline to scrub. Live television does not:
     * the row is GONE there (see [setSeekAvailable]) and the bar is not one of
     * the controls that hold the overlay open.
     */
    private var seekAvailable = true
    private val seekBar: ChapterSeekBar? = root.findViewById(R.id.chrome_seekbar)
    private val positionView: TextView? = root.findViewById(R.id.chrome_position)
    private val durationView: TextView? = root.findViewById(R.id.chrome_duration)
    private val badgeRow: LinearLayout? = root.findViewById(R.id.chrome_badge_row)
    private val castSection: View? = root.findViewById(R.id.chrome_cast_section)
    private val castRow: LinearLayout? = root.findViewById(R.id.chrome_cast_row)
    private val skipButton: TextView? = root.findViewById(R.id.chrome_skip_intro)
    private val skipNotice: TextView? = root.findViewById(R.id.chrome_skip_notice)
    private var skipNoticeHideRunnable: Runnable? = null
    private var skipNoticeUndo: (() -> Unit)? = null
    private var skipHoldRunnable: Runnable? = null
    private var skipLongFired = false
    private var skipFocusReturn: View? = null
    private val playPauseButton: ImageView? = root.findViewById(R.id.chrome_btn_play_pause)
    private val nextButton: ImageView? = root.findViewById(R.id.chrome_btn_next)
    private val sourceButton: View? = root.findViewById(R.id.chrome_btn_source)
    private val episodesButton: View? = root.findViewById(R.id.chrome_btn_episodes)
    private val audioButton: View? = root.findViewById(R.id.chrome_btn_audio)
    private val subtitleButton: View? = root.findViewById(R.id.chrome_btn_subtitle)
    private val speedButton: TextView? = root.findViewById(R.id.chrome_btn_speed)
    private val aspectButton: TextView? = root.findViewById(R.id.chrome_btn_aspect)
    private val playerSwitchButton: View? = root.findViewById(R.id.chrome_btn_player_switch)
    private val externalButton: View? = root.findViewById(R.id.chrome_btn_player_external)
    private val infoButton: View? = root.findViewById(R.id.chrome_btn_info)
    private val settingsButton: View? = root.findViewById(R.id.chrome_btn_settings)

    // ── below-cast panel extension ───────────────────────────────────────
    private val panelExtension: FrameLayout? = root.findViewById(R.id.chrome_panel_extension)
    private var panelScroll: ScrollView? = null
    private var panelContent: LinearLayout? = null
    private var panelContextView: TextView? = null
    private var panelContextSlot: LinearLayout? = null
    private val panelInteractive: MutableList<View> = mutableListOf()
    private val panelGroups: MutableList<MutableList<View>> = mutableListOf()
    private val panelChapterRows: MutableList<Pair<View, Long>> = mutableListOf()
    private var panelShown = false
    private var panelStillViewer: FrameLayout? = null
    private var panelStillReturnFocus: View? = null
    private var rateDoorView: TextView? = null
    private var rateDoorBackWhenExpanded: (() -> Boolean)? = null

    /** A1: chapter data changed while the panel was not bound; bind on summon. */
    private var panelChaptersDirty = false

    /** A10: cast band data changed while the panel was open; refresh on next summon/close. */
    private var castRefreshDeferred = false
    private var panelPersonSlot: LinearLayout? = null
    private var panelPersonCardView: LinearLayout? = null
    private var panelPersonOverlay: LinearLayout? = null
    private var panelPersonFocusedView: View? = null
    private var panelPersonRequestToken = 0
    private var panelRefreshDeferred = false
    private var panelPersonRunnable: Runnable? = null
    private val panelPersonRoles: MutableMap<View, String?> = mutableMapOf()
    private val panelPersonIds: MutableMap<View, Int> = mutableMapOf()
    private val panelPersonCache = HashMap<Int, PlayerPanelPersonCard>()
    private var lastCastTile: View? = null
    private var lastPanelFocused: View? = null
    private var chapterMarks: List<ChapterMark> = emptyList()
    private var chapterDurationMs: Long = 0L

    /**
     * The D-pad's label, in the bar's own spacer (spec 2026-11-17, F3).
     *
     * A television has no hover, so the platform tooltip the phone gets (F2) is
     * unreachable there. On focus the focused button's own contentDescription is
     * shown here - the same words TalkBack reads (F7) - and empty text is the
     * hidden state, so nothing changes visibility and the bar never re-lays-out.
     */
    private val focusLabel: TextView? = root.findViewById(R.id.chrome_focus_label)

    /** The button whose label is showing, so a late blur cannot clear another's. */
    private var labelledButton: View? = null

    private val handler = Handler(Looper.getMainLooper())

    /**
     * The overlay's wall clock with the day and the date in front of it.
     *
     * Both engines draw this row (this is the shared chrome), so the dated
     * shape is decided in one place; the NativePlayerActivity's own writer keeps
     * the same two pairs. A bare `2:05 PM` was the one clock in the app that did
     * not say which evening it belonged to.
     */
    private val dayClock12Format by lazy { DateFormats.dayClock12h() }
    private val dayClock24Format by lazy { DateFormats.dayClock24h() }

    /** The bare-time pair, for the "Ends at" estimate. */
    private val clock12Format by lazy { DateFormats.clock12h() }
    private val clock24Format by lazy { DateFormats.clock24h() }

    /** Whether scrubbing is in progress, so a tick does not fight the drag. */
    private var scrubbing = false

    /**
     * The controls that already carry the hold listener.
     *
     * Identity, not equality: two buttons are never interchangeable, and the set
     * exists so re-running [wireFocusHold] (which happens every time the chapter
     * strip appears) cannot stack wrappers on a control that already has one.
     */
    private val holdWired: MutableSet<View> =
        java.util.Collections.newSetFromMap(java.util.IdentityHashMap<View, Boolean>())

    /**
     * The auto-hide countdown.
     *
     * An object expression, not a SAM lambda: the countdown REPOSTS ITSELF while
     * a panel holds the bar up (below), and inside a lambda `this` is the chrome,
     * not the runnable - so the repost would hand the handler the wrong object
     * (and does not compile). Here `this` IS the runnable being posted.
     */
    private val hideRunnable = object : Runnable {
        override fun run() {
            // A panel that owns the screen answers no here, and the bar stays up
            // until whatever raised the panel lowers it again - see
            // PlayerChromeHost.chromeMayAutoHide. The countdown REPOSTS rather than
            // dying: it used to run once, so a panel that outlived it (Settings
            // open for more than the auto-hide delay, which is ordinary) left the
            // overlay sitting over the picture until the next button press,
            // because nothing re-armed the timer when the panel closed - the panel
            // dismissals only hand focus back (audit U-F1, 2026-10-27). Reposted,
            // the bar drops on the first beat after whatever is holding it down
            // lets go.
            if (!host.chromeMayAutoHide()) {
                handler.postDelayed(this, autoHideMs)
                return
            }
            if (panelShown) {
                handler.postDelayed(this, autoHideMs)
                return
            }
            // An engine with its own teardown takes the bar down itself.
            if (!host.onChromeAutoHide()) hide()
        }
    }

    init {
        // A phone is the one window too short to hold the fixed title block: its
        // player runs landscape (see FormFactor.applyPlaybackOrientation), which
        // leaves ~390dp where the television has 540, and the cast band, the
        // badges and the controls alone take most of that. There the block keeps
        // the scroll it always had, so the episode line and the synopsis stay
        // reachable instead of being clipped. The television - the screen this
        // chrome is really for - gets the fixed layout, straight from the XML.
        if (!com.kennyb1201.kbstream.FormFactor.isTv) makeInfoBlockScrollable()
        buildPanelExtension()
        wirePanelGesture()
        wireButtons()
        wireLabels()
        wireSeekBar()
        wireEmptyCastPanelEntry()
        wireFocusHold()
        seekBar?.max = SEEKBAR_MAX
        listOfNotNull(chapterPrev() as? TextView, chapterNext() as? TextView)
            .forEach { ensurePhoneTouchTarget(it) }
    }

    /**
     * True while the bar is up.
     *
     * A bar that is fading out is NOT up: the fade changes only what is drawn,
     * and every press during it must behave exactly as it did when the bar left
     * in one frame (the caller has already moved focus off it). Without this
     * flag the 160ms of [hide] would report `true` and swallow the presses that
     * hide the bar.
     */
    private var hiding = false

    /** G1: freezes the ends-at estimate while paused. */
    private val endsAtEstimator = EndsAtEstimator()

    /** True while the overlay is on screen. */
    val isVisible: Boolean
        get() = !hiding && overlay?.visibility == View.VISIBLE

    /** True while the skip prompt is on screen. */
    val isSkipIntroVisible: Boolean
        get() = skipButton?.visibility == View.VISIBLE

    /** True while the seek bar is being dragged, so a tick leaves it alone. */
    val isScrubbing: Boolean
        get() = scrubbing

    /**
     * Brings the bar up, focuses it, and starts its auto-hide countdown.
     *
     * The views become visible in the same frame they always did - every
     * caller's `isVisible` and every focus request sees the old contract - and
     * then fade in over [com.kennyb1201.kbstream.ui.components.KB_CHROME_FADE_MS].
     * This is the app's most frequent transition: the bar rises and falls on
     * every D-pad press, on both engines, and it used to arrive as a cut.
     */
    fun show() {
        hiding = false
        // HDR dim (Appearance B1): the ONE alpha lives on the chrome_layer root
        // (see setHdrDim); leaves fade to opaque so the root never multiplies a
        // second alpha into the seek row / clock / ends-at (0.72*0.72 was 0.52,
        // under the 0.66 floor). SDR/off is the identity.
        KbViewMotion.fadeIn(overlay)
        // The seek row rides the overlay: it carries the bar both engines land
        // the D-pad on, so it is up exactly while the bar is.
        // ...unless the session has nothing to scrub: live television keeps the
        // row GONE, and a fade-in would bring it back (see setSeekAvailable).
        if (seekAvailable) KbViewMotion.fadeIn(seekRow)
        else seekRow?.visibility = View.GONE
        // The clock rides the overlay's visibility, the way both activities kept
        // it: shown and ticking exactly while the bar is, gone otherwise.
        KbViewMotion.fadeIn(clock)
        // The "Ends at" estimate is hidden by [refreshClock] when there is no
        // duration to count from (a live channel, a VOD that has not loaded).
        // Fading it in unconditionally would bring a stale line back for the
        // frame before the next tick hides it again.
        if (endsAt?.visibility != View.GONE) KbViewMotion.fadeIn(endsAt)
        // Which stop is above the bar can change between one raise and the next
        // (the live program block appears only once the channel has a lineup),
        // so the targets are re-applied on every show.
        applyFocusUpTarget()
        // The chapter strip's own links are re-asserted on the same pass, so the
        // UP-target re-pointing above can never orphan them (F2.1.2).
        applyChapterFocusLinks()
        refreshPanelContext()
        focusControls()
        keepVisible()
    }

    /**
     * Takes the bar down and stops the countdown.
     *
     * Focus has already been handed back by the callers (that is what
     * [focusControls]' inverse does in both activities), so the fade cannot
     * swallow a press: [isVisible] reads false from this line on, and the bar is
     * GONE at the end of it.
     */
    fun hide() {
        handler.removeCallbacks(hideRunnable)
        hiding = true
        // The label belongs to the bar, so it goes with it (F3/S4) - not with
        // the overlay's fade, which would leave a word floating over the video.
        hideFocusLabel()
        hidePanel(returnFocus = false)
        KbViewMotion.fadeOut(overlay) { hiding = false }
        KbViewMotion.fadeOut(seekRow)
        KbViewMotion.fadeOut(clock)
        KbViewMotion.fadeOut(endsAt)
    }

    /**
     * Whether the chrome is dimmed because HDR is engaged (spec 2026-12-08, F7).
     *
     * True only while the viewer's "Dim controls on HDR" setting is ON, the
     * decoder says the picture is HDR, *and* the display reports HDR support -
     * see [PlayerHdrDim]. The switch is OFF by default (F7 follow-up: the field
     * did not want a player overlay that dims itself), so the chrome here is
     * bright on HDR exactly as it is on SDR unless the viewer asked otherwise.
     */
    private var hdrDim = false
    private var hdrDimLevel = PlayerHdrDim.Level.STANDARD

    /**
     * Applies (or lifts) the HDR dim to the chrome that is already on screen.
     *
     * The alpha is set ONCE on the chrome_layer root, which covers the overlay,
     * seek row, clock, ends-at, skip prompt and panel extension together. The
     * leaves stay at 1f so no element can ever render `alpha * alpha`.
     */
    fun setHdrDim(dimmed: Boolean, level: PlayerHdrDim.Level = PlayerHdrDim.Level.STANDARD) {
        if (hdrDim == dimmed && hdrDimLevel == level) return
        hdrDim = dimmed
        hdrDimLevel = level
        val alpha = PlayerHdrDim.chromeAlpha(dimmed, level)
        root.alpha = alpha
        listOfNotNull(overlay, seekRow, clock, endsAt).forEach { view ->
            view.animate().cancel()
            if (view.visibility == View.VISIBLE) view.alpha = 1f
        }
    }

    /** Restarts the auto-hide countdown (a press that expects the bar to linger). */
    fun restartAutoHide() = keepVisible()

    /** Cancels the pending auto-hide; the bar stays up until [restartAutoHide]. */
    fun cancelAutoHide() {
        handler.removeCallbacks(hideRunnable)
    }

    /**
     * Parks the D-pad on the skip prompt, for an engine whose first stop is the
     * prompt rather than the bar (spec 2026-11-30, audit P4).
     *
     * True only when the prompt is up and actually took focus - a hidden button
     * is GONE, and asking it for focus would hand the press to nothing. The
     * button belongs to this chrome on both engines, so the focus method does
     * too; neither engine needs its own `findViewById` for it.
     */
    fun focusSkipIntro(): Boolean {
        val button = skipButton ?: return false
        if (button.visibility != View.VISIBLE) return false
        val previous = root.findFocus()
        if (previous != null && previous !== button) skipFocusReturn = previous
        return button.requestFocus()
    }

    /** Restores focus to the element the prompt took it from, then the bar. */
    private fun restoreSkipPromptFocus() {
        val target = skipFocusReturn
        skipFocusReturn = null
        if (target != null && target !== skipButton && target.isAttachedToWindow &&
            target.visibility == View.VISIBLE && target.requestFocus()
        ) {
            return
        }
        playPauseButton?.requestFocus()
    }

    /**
     * Tears the chrome's own timer down (spec 2026-11-30, audit P3).
     *
     * The auto-hide countdown is a main-looper [Handler] post, so it holds this
     * chrome and, through the chrome's host, the activity that owns it. While a
     * panel holds the bar up the runnable REPOSTS itself every [AUTO_HIDE_MS]
     * (see [hideRunnable]), and nothing used to stop that: a paused Exo session
     * backgrounded with Settings open kept posting every six seconds after its
     * activity was destroyed, pinning the dead activity for the life of the
     * process. The chrome owns the timer, so its owner tears it down here.
     *
     * Touches no views on purpose - it must NOT call [hide], because the window
     * may already be gone and fading views there is the same hazard this closes.
     * Idempotent (an unposted runnable is a no-op) and safe before any [show].
     */
    fun release() {
        handler.removeCallbacks(hideRunnable)
    }

    /**
     * One progress tick: the position, the duration, the bar's own value, the
     * play/pause glyph, and the two clock readouts. Called from the activities'
     * existing tick, so the playhead stays the host's one source of truth.
     */
    fun refreshProgress() {
        val positionMs = host.chromePositionMs()
        val durationMs = host.chromeDurationMs()
        positionView?.text = formatMillis(positionMs)
        durationView?.text = formatDurationMillis(durationMs)
        syncSeekAccessibility(positionMs, durationMs)
        if (!scrubbing) {
            seekBar?.progress = if (durationMs > 0L) {
                (positionMs * SEEKBAR_MAX / durationMs).toInt().coerceIn(0, SEEKBAR_MAX)
            } else {
                0
            }
        }
        playPauseButton?.setImageResource(
            if (host.chromeIsPlaying()) R.drawable.ic_player_pause else R.drawable.ic_player_play
        )
        // The glyph and the label are the same fact (F1/S3): "Pause" while
        // playing, "Play" while paused.
        syncPlayPauseLabel()
        refreshClock(positionMs, durationMs)
    }

    /**
     * TalkBack reads the bar as a position out of the duration, not a bare 0..10000
     * progress value (Batch F). Runs on the same ticks that paint the two clocks.
     */
    private fun syncSeekAccessibility(positionMs: Long, durationMs: Long) {
        val bar = seekBar ?: return
        bar.contentDescription = bar.context.getString(
            R.string.player_seek_position,
            formatMillis(positionMs),
            formatDurationMillis(durationMs)
        )
    }

    /**
     * Paints the playhead and the duration for a position the engine has scrubbed
     * to, without touching the clock or the play/pause glyph.
     *
     * The Exo engine's D-pad scrub owns a target that is AHEAD of the player - it
     * seeks opportunistically and only lands on release - so it draws the bar and
     * the readout itself through this, the same paint [refreshProgress] does minus
     * the parts that must follow the player's own position.
     */
    fun setScrubPosition(positionMs: Long, durationMs: Long) {
        positionView?.text = formatMillis(positionMs)
        syncSeekAccessibility(positionMs, durationMs)
        if (durationMs <= 0L) return
        durationView?.text = formatDurationMillis(durationMs)
        if (!scrubbing) {
            seekBar?.progress =
                (positionMs * SEEKBAR_MAX / durationMs).toInt().coerceIn(0, SEEKBAR_MAX)
        }
    }

    /**
     * Puts [url] into the chrome's wordmark slot, or its name text when the
     * launch carries no logo.
     *
     * The one place the slot is loaded from - setup on both engines, a
     * first-frame repaint and a source switch all come through here - so the
     * chrome can tell a fresh URL from one it already painted or is already
     * fetching. The load is traced, and [onFailure] restores the name text
     * instead of leaving an empty slot over a hidden title (spec 2026-11-23,
     * F3).
     */
    internal fun showTitleLogo(
        url: String?,
        repaint: LogoRepaint = LogoRepaint.SETUP,
        onFailure: (() -> Unit)? = null
    ) {
        val logo = clearLogo
        if (logo == null || url.isNullOrBlank()) {
            // No art is the slot's reset: forget the URL so the same logo
            // returning later is loaded again instead of being "already
            // painted" into a slot this branch just emptied.
            loadedLogoUrl = null
            requestedLogoUrl = null
            requestedAtMs = 0L
            logoAttempts = 0
            retryExhaustedNoted = false
            logo?.setImageDrawable(null)
            logo?.visibility = View.GONE
            itemName?.visibility = View.VISIBLE
            return
        }
        if (url != loadedLogoUrl) {
            if (url != requestedLogoUrl) {
                issue(logo, url, onFailure)
            } else if (repaint != LogoRepaint.SETUP) {
                // Requested but not landed: the request may be silent (the
                // 2026-11-24 paste) or may still be on its way. Re-issuing
                // cancels it, and that cancellation is traced, so a retry can
                // never be invisible either. Capped so a load that never
                // answers cannot fetch forever.
                if (
                    LogoRetryPolicy.shouldRetry(
                        repaint = repaint,
                        attempts = logoAttempts,
                        requestedAtMs = requestedAtMs,
                        nowMs = SystemClock.elapsedRealtime(),
                        firstFrameSeen = repaint == LogoRepaint.FIRST_FRAME
                    )
                ) {
                    issue(logo, url, onFailure)
                } else if (logoAttempts >= LogoRetryPolicy.MAX_ATTEMPTS && !retryExhaustedNoted) {
                    retryExhaustedNoted = true
                    PlaybackSessionTrace.note("LOGO: retry-exhausted chrome")
                }
            }
        }
        logo.visibility = View.VISIBLE
        itemName?.visibility = View.GONE
    }

    /**
     * The one load call.
     *
     * It goes through [loadLogo], Coil's builder-block overload, rather than a
     * pre-built request (spec 2026-11-24, F2): the pre-built form is what went
     * silent on the player's setup load, and this call site runs during setup.
     * The `issued` line and the traced callbacks live in the block; `LOGO:
     * start` plus `issued` is what separates a call-site failure from Coil-level
     * silence.
     *
     * The issue is no longer wrapped in a swallowed `runCatching` (F4): a throw
     * is traced by name and clears the request, so a throwing load cannot leave
     * the dedup poisoned for the rest of the session.
     */
    private fun issue(logo: android.widget.ImageView, url: String, onFailure: (() -> Unit)?) {
        requestedLogoUrl = url
        requestedAtMs = SystemClock.elapsedRealtime()
        logoAttempts++
        try {
            logo.loadLogo(
                url = url,
                surface = "chrome",
                onLoaded = { loadedLogoUrl = url },
                onFailure = {
                    requestedLogoUrl = null
                    onFailure?.invoke()
                }
            )
        } catch (error: Exception) {
            // Not swallowed: named, and the dedup is cleared so the next
            // repaint is a fresh attempt instead of a permanent skip.
            requestedLogoUrl = null
            logoAttempts = 0
            PlaybackSessionTrace.note(
                "LOGO: issue-threw chrome ${error.javaClass.simpleName.ifBlank { "unknown" }}"
            )
        }
    }

    /**
     * Re-paints the title block from the host's current facts.
     *
     * The paint is [showTitleLogo], so a repaint whose logo already landed - or
     * is still on its way - issues no request at all (spec 2026-11-24, F3). That
     * is what makes the first-frame, source-switch and overlay-raise repaints
     * safe instead of each one cancelling the previous load.
     */
    fun refreshTitle(repaint: LogoRepaint = LogoRepaint.SETUP) {
        val info = host.chromeTitleInfo()

        showTitleLogo(info.clearLogoUrl, repaint = repaint) {
            // A failed load restores the text: the same fallback the no-logo
            // case gets, so the header still names the title.
            clearLogo?.setImageDrawable(null)
            clearLogo?.visibility = View.GONE
            itemName?.text = info.itemName
            itemName?.visibility = View.VISIBLE
        }
        itemName?.text = info.itemName

        episodeLabel?.text = info.episodeLabel
        episodeLabel?.visibility =
            if (!info.episodeLabel.isNullOrBlank()) View.VISIBLE else View.GONE
        episodeTitle?.text = info.episodeTitle
        episodeTitle?.visibility =
            if (!info.episodeTitle.isNullOrBlank()) View.VISIBLE else View.GONE
        overview?.text = info.overview
        overview?.visibility =
            if (!info.overview.isNullOrBlank()) View.VISIBLE else View.GONE
        // NEXT is an episode step, so it only appears for a session that knows
        // its episode - both activities showed it on the same fact.
        nextButton?.visibility =
            if (!info.episodeLabel.isNullOrBlank()) View.VISIBLE else View.GONE

        badgeRow?.let { PickerAdapter.bindBadgeRow(it, info.badges) }
        bindCast(info.cast)
        bindPanel(info)
    }

    /**
     * Re-binds ONLY the badge row from the host's current facts (spec
     * 2026-12-11, overlay badges, F2).
     *
     * The overlay's catch-up lands after the source was adopted, so the row can
     * be up already. Re-painting through [refreshTitle] would re-issue a logo
     * request as a side effect; this touches the chips alone, in place, with no
     * animation and no focus change.
     */
    fun refreshBadges() {
        badgeRow?.let { PickerAdapter.bindBadgeRow(it, host.chromeTitleInfo().badges) }
    }

    /**
     * Re-binds the cast band from the host's current facts, and NOTHING else
     * (spec 2026-11-30, F1.3).
     *
     * The setup paint may not call [refreshTitle]: that is a second request into
     * the same logo slot, and it cancels the load [showTitleLogo] already has on
     * its way (see the call site's own note). But the band must still be
     * populated from setup - the Exo engine's tiles used to come from its own
     * legacy `onCreate` block, and with that gone this is what replaces it. So
     * the setup paint binds the cast only, through the one population path.
     */
    fun refreshCastBand() {
        bindCast(host.chromeTitleInfo().cast)
    }

    /**
     * A10: cold-fill landed cast/guest data. Refresh the band in place when no
     * panel is open; under an open panel defer the band refresh so focus and
     * scroll under the viewer are never touched.
     */
    fun notifyCastDataUpdated() {
        if (panelShown) {
            castRefreshDeferred = true
        } else {
            refreshCastBand()
        }
    }

    /**
     * Re-binds ONLY the panel extension from the host's current facts. The setup
     * paint uses this after the launch payload is parsed so the extension is
     * populated without issuing a second logo request.
     */
    fun refreshPanel() {
        bindPanel(host.chromeTitleInfo())
    }

    /** D4: whether the below-cast panel owns the lower part of the chrome. */
    val isPanelOpen: Boolean
        get() = panelShown

    /** D3: whether the auto-skip notice (and its Undo) is up. */
    val isSkipNoticeVisible: Boolean
        get() = skipNotice?.visibility == View.VISIBLE

    /**
     * D3: brief non-focusable notice after an auto-skip. Tapping it (phone) or
     * OK while it is up (TV) calls [onUndo]; it expires on its own and never
     * touches playback, focus or the transport row.
     */
    fun showSkipNotice(label: String, onUndo: () -> Unit) {
        val notice = skipNotice ?: return
        skipNoticeHideRunnable?.let(handler::removeCallbacks)
        skipNoticeUndo = onUndo
        notice.text = label
        notice.contentDescription = label
        notice.visibility = View.VISIBLE
        val hide = Runnable {
            if (skipNoticeUndo != null) {
                skipNoticeUndo = null
                hideSkipNotice()
            }
        }
        skipNoticeHideRunnable = hide
        handler.postDelayed(hide, SKIP_NOTICE_MS)
    }

    fun hideSkipNotice() {
        skipNoticeHideRunnable?.let(handler::removeCallbacks)
        skipNoticeHideRunnable = null
        skipNoticeUndo = null
        skipNotice?.visibility = View.GONE
    }

    /** TV OK while the notice is up: undo and report that the press was taken. */
    fun triggerSkipNoticeUndo(): Boolean {
        if (!isSkipNoticeVisible) return false
        val action = skipNoticeUndo ?: return false
        skipNoticeUndo = null
        hideSkipNotice()
        action()
        return true
    }

    /** The skip prompt, driven by the activity's own segment logic. */
    fun setSkipIntro(label: String?, announcement: String? = null) {
        val button = skipButton ?: return
        if (label.isNullOrBlank()) {
            skipHoldRunnable?.let(button::removeCallbacks)
            skipHoldRunnable = null
            skipLongFired = false
            // A hidden view cannot keep focus: without a new target the next
            // D-pad press would go nowhere, so hand it back to the bar.
            // The hand-back stays synchronous; only the disappearance fades.
            val wasFocused = button.isFocused
            // GONE in this frame, not faded: `isSkipIntroVisible` and both
            // activities' key rules read `visibility`, and a prompt that is
            // still VISIBLE for the length of a fade would keep taking presses
            // for a segment that has ended. The entrance is the animation;
            // the exit is the contract.
            button.visibility = View.GONE
            // Nothing translates this pill any more (see the entrance below),
            // but a build that did could park it mid-slide if its animation was
            // cancelled by this hide - and the NEXT show would inherit the
            // offset. Clearing it here makes the plate's box its own.
            button.translationX = 0f
            if (wasFocused && isVisible) restoreSkipPromptFocus()
            // The bar's UP target goes back to the host's other answer (the
            // scrub bar on both engines) - a link aimed at the prompt that just
            // went would drop the press (audit P4).
            applyFocusUpTarget()
        } else {
            button.text = label
            // E6: TalkBack hears the kind and the target time ("Skip intro,
            // 1:24"), while the pill itself keeps its short painted label.
            button.contentDescription = announcement ?: label
            // A plain fade, in place - deliberately NOT the slide the panels
            // use. The prompt appears on nearly every television episode, and
            // it used to pop into a focused-looking button mid-frame; the slide
            // that replaced the pop put a sliver of the plate's left corner on
            // the wrong side of the view's own bounds (field, 2026-10-24: the
            // left corner drawn square, the right one round, only sometimes). A
            // translated view is composited from a render node whose bounds are
            // captured while the offset is still on it, so the left of the fill
            // is clipped by a couple of dp for a frame - never on the trailing
            // side, which is why the damage was one-sided. In place, the plate
            // and its node always agree, and the entrance still matches the
            // bar's own fade.
            KbViewMotion.fadeIn(button)
            // The host may now name this button as the bar's UP target, so the
            // links are re-applied the moment it appears - not only on the next
            // bar raise, which could be after the viewer already aimed UP
            // (audit P4). Visible by now: fadeIn sets the visibility before it
            // animates.
            applyFocusUpTarget()
        }
    }

    /**
     * Hands the chapter marks to the shared bar. An empty list draws no ticks -
     * the bar then looks exactly like the stock SeekBar it replaces.
     */
    fun setChapters(marks: List<ChapterMark>, durationMs: Long) {
        val changed = chapterMarks != marks || chapterDurationMs != durationMs
        chapterMarks = marks
        chapterDurationMs = durationMs
        seekBar?.setChapters(marks, durationMs)
        if (!changed) return
        // A1: never rebuild the panel on the 1Hz tick. While hidden the
        // chapter state is kept here and bound on summon; while open the
        // context line and highlight update in place, and a structural row
        // change is deferred to the next open so focus is never stolen.
        panelChaptersDirty = true
        if (panelShown) {
            refreshPanelContext()
        }
    }

    // ── wiring ───────────────────────────────────────────────────────────

    /**
     * Wraps the info block in a [ScrollView], for the phone only.
     *
     * The block is fixed in the layout because a television must never scroll
     * its chrome (see [R.layout.player_chrome]). A phone's player is landscape
     * on a window barely 390dp tall, and this chrome is not the phone's own - it
     * is the television's, shared whole. There the fixed block is taller than
     * the room the controls leave, so it would be clipped; the scroll that was
     * removed for the television is put back here, around the block only, so the
     * clock, the badges, the cast band and the buttons stay where they are and
     * just the title and synopsis scroll.
     *
     * The block is moved with explicit layout params: its XML height is
     * `0dp`/`weight 1`, which only means "the leftover of a column" and would
     * collapse inside a ScrollView.
     */
    private fun makeInfoBlockScrollable() {
        val parent = overlay as? ViewGroup ?: return
        val block = infoBlock ?: return
        val index = parent.indexOfChild(block)
        if (index < 0) return
        parent.removeViewAt(index)
        val scroller = ScrollView(parent.context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(
                block,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        parent.addView(
            scroller,
            index,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )
    }

    private fun wireButtons() {
        playPauseButton?.setOnClickListener {
            host.onChromePlayPause()
            refreshPanelContext()
            keepVisible()
        }
        nextButton?.setOnClickListener {
            host.onChromeNext()
            keepVisible()
        }
        sourceButton?.setOnClickListener {
            host.onChromeOpenSourcePicker()
            keepVisible()
        }
        episodesButton?.setOnClickListener {
            host.onChromeOpenEpisodes()
            keepVisible()
        }
        audioButton?.setOnClickListener {
            host.onChromeOpenAudioPicker()
            keepVisible()
        }
        subtitleButton?.setOnClickListener {
            host.onChromeOpenSubtitlePicker()
            keepVisible()
        }
        speedButton?.setOnClickListener {
            host.onChromeOpenSpeedPicker()
            keepVisible()
        }
        aspectButton?.setOnClickListener {
            host.onChromeOpenAspectPicker()
            keepVisible()
        }
        playerSwitchButton?.setOnClickListener {
            host.onChromeSwitchPlayer()
            keepVisible()
        }
        externalButton?.setOnClickListener {
            host.onChromeOpenExternal()
            keepVisible()
        }
        infoButton?.setOnClickListener {
            host.onChromeOpenInfo()
            keepVisible()
        }
        settingsButton?.setOnClickListener {
            host.onChromeOpenSettings()
        }
        skipButton?.setOnClickListener { host.onChromeSkipIntro() }
        // D6: the prompt follows the theme accent and paints a visible focus
        // ring on MPV as well as Native (Native's own listener still applies).
        skipButton?.background = accentButtonBackground(root.context, false)
        skipButton?.setOnFocusChangeListener { view, focused ->
            (view as? TextView)?.background = accentButtonBackground(root.context, focused)
            view.scaleX = if (focused) 1.04f else 1f
            view.scaleY = if (focused) 1.04f else 1f
        }
        // D2: phone swipe-away dismisses the prompt (48dp travel).
        skipButton?.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    skipTouchDownX = event.rawX
                    skipTouchDownY = event.rawY
                    skipTouchSwiped = false
                    false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - skipTouchDownX
                    val dy = event.rawY - skipTouchDownY
                    val threshold = 48f * root.resources.displayMetrics.density
                    if (kotlin.math.abs(dx) >= threshold &&
                        kotlin.math.abs(dx) > kotlin.math.abs(dy)
                    ) {
                        skipTouchSwiped = true
                        host.onChromeSkipDismiss()
                        true
                    } else false
                }
                android.view.MotionEvent.ACTION_UP -> skipTouchSwiped
                else -> false
            }
        }
        skipNotice?.setOnClickListener { triggerSkipNoticeUndo() }
        // Touch long-press (and a focused TV button when the overlay is up).
        // A long hold opens the wrong-timing confirm; a short press keeps the
        // existing skip action, once per press.
        skipButton?.setOnLongClickListener {
            host.onChromeSkipIntroLongPress()
            true
        }
        // TalkBack has no long-press gesture: expose the same Wrong timing
        // action as a named accessibility action on the skip prompt.
        skipButton?.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View,
                info: android.view.accessibility.AccessibilityNodeInfo
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(
                    android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK,
                        root.context.getString(R.string.player_wrong_timing_hide_for_this_episode)
                    )
                )
                // E4/E6: the swipe-away dismiss has a named TalkBack action too.
                info.addAction(
                    android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_DISMISS,
                        root.context.getString(R.string.player_skip_prompt_dismiss)
                    )
                )
            }

            override fun performAccessibilityAction(
                host: View,
                action: Int,
                args: android.os.Bundle?
            ): Boolean {
                if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK) {
                    return host.performLongClick()
                }
                if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_DISMISS) {
                    this@PlayerChrome.host.onChromeSkipDismiss()
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
        skipButton?.setOnKeyListener { view, keyCode, event ->
            val confirm = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == KeyEvent.KEYCODE_ENTER ||
                keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                keyCode == KeyEvent.KEYCODE_BUTTON_SELECT
            if (!confirm) return@setOnKeyListener false
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) {
                        skipLongFired = false
                        skipHoldRunnable?.let(view::removeCallbacks)
                        val runnable = Runnable {
                            skipLongFired = true
                            host.onChromeSkipIntroLongPress()
                        }
                        skipHoldRunnable = runnable
                        view.postDelayed(runnable, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                    true
                }
                KeyEvent.ACTION_UP -> {
                    skipHoldRunnable?.let(view::removeCallbacks)
                    skipHoldRunnable = null
                    if (!skipLongFired) view.performClick()
                    skipLongFired = false
                    true
                }
                else -> true
            }
        }
    }

    /**
     * The seekbar scrubs, it is not a readout. The bar paints the thumb's own
     * position for the whole drag, and the exact seek still happens on release -
     * but the engine is told about the drag so it can pause for it and follow the
     * thumb (see the scrub host hooks), which is how the picture comes with the
     * bar instead of waiting for the release.
     */
    private fun wireSeekBar() {
        seekBar?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val durationMs = host.chromeDurationMs()
                if (durationMs <= 0L) return
                val positionMs = durationMs * progress / SEEKBAR_MAX
                positionView?.text = formatMillis(positionMs)
                syncSeekAccessibility(positionMs, durationMs)
                // The engine owns whether the picture follows and how often.
                host.onChromeScrubProgress(positionMs)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {
                scrubbing = true
                handler.removeCallbacks(hideRunnable)
                host.onChromeScrubStart()
            }

            override fun onStopTrackingTouch(bar: SeekBar?) {
                scrubbing = false
                val durationMs = host.chromeDurationMs()
                if (durationMs > 0L) {
                    // F6: the release lands on the nearby chapter mark when the
                    // setting is on; the engines keep their exact landing seek.
                    val released = durationMs * (bar?.progress ?: 0) / SEEKBAR_MAX
                    val landed = if (AppPreferences.getChapterScrubSnap(root.context)) {
                        snapToChapter(released, chapterMarks)
                    } else {
                        released
                    }
                    positionView?.text = formatMillis(landed)
                    syncSeekAccessibility(landed, durationMs)
                    host.onChromeSeekTo(landed)
                }
                host.onChromeScrubEnd()
                refreshPanelContext()
                keepVisible()
            }
        })
    }

    /**
     * The same rule both activities used: a focused control holds the bar open,
     * and losing focus starts the countdown again.
     *
     * It also carries the focus label (spec 2026-11-17, F3): ONE focus listener
     * per control, so the hold's behaviour and the label cannot be wired twice
     * and drift - and so replacing a listener can never silently drop the hold.
     */
    private fun wireFocusHold() {
        controls().forEach(::wireHold)
    }

    /**
     * Gives [control] the hold-and-label focus listener, COMPOSED with whatever
     * listener the engine already installed on it.
     *
     * The composition matters for the chapter buttons (spec 2026-11-30, F2.1.2):
     * each activity paints their pill background from its own
     * `OnFocusChangeListener` at inflation, and replacing that listener to take
     * the hold would silently drop the focus accent. Wrapping keeps both, and the
     * identity set makes re-running [wireFocusHold] (which happens when the
     * chapter strip appears) idempotent instead of stacking wrappers.
     */
    private fun wireHold(control: View) {
        if (!holdWired.add(control)) return
        val existing = control.onFocusChangeListener
        control.setOnFocusChangeListener { _, focused ->
            existing?.onFocusChange(control, focused)
            if (focused) {
                handler.removeCallbacks(hideRunnable)
                showFocusLabel(control)
            } else {
                keepVisible()
                clearFocusLabel(control)
            }
        }
    }

    // ── labels (spec 2026-11-17) ─────────────────────────────────────────

    /**
     * The icon-only buttons that carry a label, in bar order (F1).
     *
     * The label IS the button's contentDescription: it is never written twice,
     * so the tooltip, the focus label and TalkBack cannot drift (F7). Speed and
     * Aspect gained theirs in player_chrome.xml. Skip Intro is deliberately
     * absent - it already draws its own text (F5).
     */
    private fun labelledButtons(): List<View> = listOfNotNull(
        playPauseButton,
        nextButton,
        sourceButton,
        episodesButton,
        audioButton,
        subtitleButton,
        speedButton,
        aspectButton,
        playerSwitchButton,
        externalButton,
        infoButton,
        settingsButton
    )

    /**
     * The platform tooltip, on hover and on long press (F2).
     *
     * `setTooltipText` is the whole mechanism: no custom popup, no new view and
     * no new timing. It is the string the button already announces, which is
     * also what the focus label shows (F7).
     */
    private fun wireLabels() {
        labelledButtons().forEach { button ->
            button.setTooltipText(button.contentDescription)
        }
        syncPlayPauseLabel()
    }

    /**
     * Play/Pause names the action its press performs (F1/S3): "Pause" while
     * playing, "Play" while paused - matching the glyph it is drawing.
     */
    private fun syncPlayPauseLabel() {
        val button = playPauseButton ?: return
        val ctx = button.context
        val label = ctx.getString(
            if (host.chromeIsPlaying()) R.string.player_pause else R.string.player_play
        )
        if (button.contentDescription?.toString() == label) return
        button.contentDescription = label
        button.setTooltipText(label)
        if (labelledButton === button) focusLabel?.text = label
    }

    /** Shows [button]'s label; a control with no label shows nothing. */
    private fun showFocusLabel(button: View) {
        val label = button.contentDescription?.toString().orEmpty()
        if (label.isBlank()) return
        focusLabel?.text = label
        labelledButton = button
    }

    /**
     * Hides the label IF it is [button]'s.
     *
     * Identity-checked because focus moves old -> new in one dispatch: a late
     * blur from the control being left must not wipe the label the new one has
     * just put up.
     */
    private fun clearFocusLabel(button: View) {
        if (labelledButton !== button) return
        hideFocusLabel()
    }

    /** Hides the label whatever it was showing: focus left the bar, or the bar did. */
    private fun hideFocusLabel() {
        focusLabel?.text = ""
        labelledButton = null
    }

    /**
     * The controls that hold the overlay open while focused.
     *
     * m9: the seek bar is one of them. It is what [focusControls] lands on
     * FIRST, so without it the bar hid underneath the control the D-pad had just
     * selected: sit idle for the auto-hide and the next Left/Right was spent
     * re-showing the chrome instead of scrubbing. The list carried every button
     * and this one surface, which is the one the rule was written for.
     */
    private fun controls(): List<View> = listOfNotNull(
        if (seekAvailable) seekBar else null,
        playPauseButton,
        nextButton,
        sourceButton,
        episodesButton,
        audioButton,
        subtitleButton,
        speedButton,
        aspectButton,
        playerSwitchButton,
        externalButton,
        infoButton,
        settingsButton,
        // While the strip is up its two buttons are controls too (spec
        // 2026-11-30, F2.1.2): a focused PREV holds the bar open exactly as a
        // focused SEARCH does, and the focus-hold/reclaim paths that walk this
        // list must be able to land on them.
        if (chapterStripVisible) chapterPrev() else null,
        if (chapterStripVisible) chapterNext() else null
    )

    /**
     * Where the D-pad lands when the bar comes up: the scrub bar, unless a skip
     * prompt is up (it is the primary target then) or a session with no duration
     * has nothing on the bar to scrub - in which case play/pause. This is the
     * order both activities focused by.
     */
    private fun focusControls() {
        if (!host.chromeMayTakeFocus()) return
        val scrubbable = skipButton?.visibility != View.VISIBLE &&
            host.chromeSeekBarScrubbable() &&
            host.chromeDurationMs() > 0L
        if (scrubbable && seekBar?.requestFocus() == true) return
        if (host.chromeFocusPrimary()) return
        playPauseButton?.requestFocus()
    }

    /**
     * Shows or hides the Episodes button.
     *
     * A series gets it; a movie has no seasons and a live channel has no
     * episodes at all, so both keep the button out of the bar rather than
     * offering a panel that could only say "nothing here". The bar's focus
     * walk skips a GONE control on its own, so hiding it needs nothing else.
     */
    fun setEpisodesAvailable(available: Boolean) {
        val button = episodesButton ?: return
        val target = if (available) View.VISIBLE else View.GONE
        if (button.visibility != target) button.visibility = target
    }

    /**
     * Shows or hides the Subtitles button.
     *
     * A trailer has no subtitles to pick and no picker to open, so the button
     * leaves the bar rather than opening a panel that could only say "nothing
     * here" (2026-12-07). The focus walk skips a GONE control on its own, so
     * hiding it needs nothing else - the same rule as [setEpisodesAvailable].
     * Ordinary playback keeps it visible.
     */
    fun setSubtitlesAvailable(available: Boolean) {
        val button = subtitleButton ?: return
        val target = if (available) View.VISIBLE else View.GONE
        if (button.visibility != target) button.visibility = target
    }

    /**
     * Shows or hides the scrub row - the bar and its elapsed / total readouts.
     *
     * Live television has no timeline to scrub: the bar was drawn but could not
     * be dragged (the Exo engine answers false to
     * [PlayerChromeHost.chromeSeekBarScrubbable] on a live channel), its
     * "elapsed" readout was only time since tune-in and its "total" was blank -
     * and it took the D-pad's first stop away from the control the viewer
     * wanted (field report 2026-11-12). The live program block's own thin bar
     * stays: that one is a read-only "how far into this show" indicator, not a
     * scrub control.
     *
     * GONE rather than transparent, so it can neither take focus nor leave a
     * gap. The layout names this row as every control's UP target, so the
     * targets are re-pointed here ([applyFocusUpTarget]) - aiming UP at a GONE
     * view is how a press end up lost.
     */
    fun setSeekAvailable(available: Boolean) {
        seekAvailable = available
        val row = seekRow
        if (row != null) {
            if (available) {
                row.alpha = 1f
                if (row.visibility != View.VISIBLE) row.visibility = View.VISIBLE
            } else if (row.visibility != View.GONE) {
                row.visibility = View.GONE
            }
        }
        applyFocusUpTarget()
    }

    /**
     * Points every control-bar button's UP at the bar's own top stop, as the
     * host names it ([PlayerChromeHost.chromeFocusUpTargetId]), and gives the
     * skip prompt its DOWN link back into the bar.
     *
     * The UP target is re-read on every [show] and whenever the prompt appears
     * or goes (see [setSkipIntro]): a host whose answer depends on the prompt's
     * visibility - which is how an engine points UP at the prompt while it is
     * up - has to be asked again when that answer changes, not only when the bar
     * is raised (spec 2026-11-30, audit P4).
     */
    private fun applyFocusUpTarget() {
        val target = host.chromeFocusUpTargetId()
        labelledButtons().forEach { button ->
            if (button.nextFocusUpId != target) button.nextFocusUpId = target
        }
        // The scrub bar is not in [labelledButtons], so it needs the same answer
        // spelled out while the host names something else (the prompt): without
        // it UP from the bar fell to the focus search. Clearing back to NO_ID
        // restores the automatic search once the host names the bar again.
        if (target != R.id.chrome_seekbar) {
            seekBar?.nextFocusUpId = target
        } else if (seekBar?.nextFocusUpId != View.NO_ID) {
            seekBar?.nextFocusUpId = View.NO_ID
        }
        // The prompt has never had a link of its own, so DOWN from it was pure
        // geometric search - and once UP can land on it, the way back has to be
        // the bar too. A GONE view cannot receive focus, so this stays set
        // harmlessly between prompts.
        skipButton?.nextFocusDownId = R.id.chrome_btn_play_pause
    }

    // ── the chapter strip (spec 2026-11-30, F2.1) ─────────────────────────

    /**
     * Whether the engine's chapter strip is on screen.
     *
     * The strip itself is the engine's (both activities inflate
     * `player_chapter_row` into this chrome's `chrome_extra_seek` slot), but the
     * D-pad graph it has to join is this chrome's - so the engine reports the
     * row's visibility here and the links are set from one place.
     */
    private var chapterStripVisible = false

    /**
     * The strip's two buttons, resolved on demand.
     *
     * On demand because the Exo engine inflates the strip AFTER it constructs
     * this chrome, so a field bound in the constructor would be null forever.
     */
    private fun chapterPrev(): View? = root.findViewById(R.id.chapter_prev)

    private fun chapterNext(): View? = root.findViewById(R.id.chapter_next)

    /**
     * Reports that the chapter strip is up or down, and keeps the D-pad graph in
     * step with it (spec 2026-11-30, F2.1.1).
     *
     * With the strip visible: DOWN from the seek bar lands on PREV, DOWN from
     * either button lands on play/pause, and UP from either returns to the seek
     * bar. With it hidden: the seek bar points back at play/pause, the XML
     * default. The buttons are appended to [controls] while visible and get the
     * hold listener the first time the row is shown, so a focused PREV can hold
     * the bar open. Nothing here moves focus onto the row - the row appears under
     * the seek bar, it does not take the D-pad.
     */
    fun setChapterStripVisible(visible: Boolean) {
        chapterStripVisible = visible
        applyChapterFocusLinks()
        if (visible) {
            wireFocusHold()
        } else if (chapterPrev()?.isFocused == true || chapterNext()?.isFocused == true) {
            // A view that is about to be GONE cannot keep the D-pad (the same
            // rule `setSkipIntro` follows): a source switch that empties the
            // strip while PREV holds focus would otherwise spend the next press
            // on a hidden view. Only when the bar itself is still up - a bar
            // that is coming down hands focus back through its own path.
            if (isVisible) {
                val moved = seekBar?.requestFocus() == true
                if (!moved) playPauseButton?.requestFocus()
            }
        }
    }

    /**
     * Writes the strip's focus links, and restores the seek bar's when it goes.
     *
     * Re-run on every [show], because [applyFocusUpTarget] re-points the bar's
     * own buttons each time and the strip's links must not be the one set of
     * targets that a later raise can leave aimless.
     */
    private fun applyChapterFocusLinks() {
        val prev = chapterPrev()
        val next = chapterNext()
        if (chapterStripVisible && prev != null && next != null) {
            seekBar?.nextFocusDownId = R.id.chapter_prev
            prev.nextFocusUpId = R.id.chrome_seekbar
            next.nextFocusUpId = R.id.chrome_seekbar
            prev.nextFocusDownId = R.id.chrome_btn_play_pause
            next.nextFocusDownId = R.id.chrome_btn_play_pause
            // C5: the reverse link from the control row back into the strip,
            // so walking down and up again paints the same order both ways.
            playPauseButton?.nextFocusUpId = R.id.chapter_next
        } else {
            seekBar?.nextFocusDownId = R.id.chrome_btn_play_pause
            playPauseButton?.nextFocusUpId = host.chromeFocusUpTargetId()
        }
    }

    private var skipTouchDownX = 0f
    private var skipTouchDownY = 0f
    private var skipTouchSwiped = false

    /** Restarts the auto-hide countdown. */
    private fun keepVisible() {
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, autoHideMs)
    }

    // ── below-cast panel extension ───────────────────────────────────────

    private fun panelDp(value: Int): Int =
        (value * root.resources.displayMetrics.density).toInt()

    private fun buildPanelExtension() {
        val container = panelExtension ?: return
        if (panelScroll != null) return
        val ctx = root.context
        val scroller = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            isFocusable = true
            isFocusableInTouchMode = true
            clipToPadding = false
            defaultFocusHighlightEnabled = false
            background = ctx.getDrawable(R.drawable.panel_bg)
            setPadding(panelDp(16), panelDp(12), panelDp(16), panelDp(12))
            setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_BACK -> {
                        hidePanel(returnFocus = true)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (hasFocus()) {
                            val first = panelGroups.firstOrNull()?.firstOrNull()
                                ?: panelInteractive.firstOrNull()
                            if (first != null) {
                                first.requestFocus()
                                return@setOnKeyListener true
                            }
                        }
                        if (panelInteractive.isNotEmpty()) return@setOnKeyListener false
                        if (canScrollVertically(1)) {
                            smoothScrollBy(0, panelDp(110))
                            true
                        } else {
                            hidePanel(returnFocus = true)
                            true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (hasFocus()) {
                            if (canScrollVertically(-1)) {
                                smoothScrollBy(0, -panelDp(110))
                            } else {
                                hidePanel(returnFocus = true)
                            }
                            return@setOnKeyListener true
                        }
                        if (panelInteractive.isNotEmpty()) return@setOnKeyListener false
                        if (canScrollVertically(-1)) {
                            smoothScrollBy(0, -panelDp(110))
                            true
                        } else {
                            hidePanel(returnFocus = true)
                            true
                        }
                    }
                    else -> false
                }
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) {
                    root.post {
                        if (panelShown && panelStillViewer == null && panelScroll?.findFocus() == null) {
                            hidePanel(returnFocus = false)
                        }
                    }
                }
            }
        }
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, 0, 0, panelDp(16))
        }
        scroller.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        container.addView(
            scroller,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                panelDp(198)
            )
        )
        panelScroll = scroller
        panelContent = content
        // Batch D: fixed closed-panel person card slot in the extension area.
        (root as? FrameLayout)?.let { layer ->
            if (panelPersonOverlay == null) {
                val card = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    visibility = View.GONE
                    isFocusable = false
                    isClickable = false
                    background = panelRowBackground()
                    setPadding(panelDp(14), panelDp(8), panelDp(14), panelDp(8))
                }
                layer.addView(
                    card,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        gravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
                        setMargins(panelDp(48), 0, panelDp(48), panelDp(24))
                    }
                )
                panelPersonOverlay = card
            }
        }
    }

    /** Vertical swipe up/down on the chrome background opens/closes the panel (phone). */
    private fun wirePanelGesture() {
        val ctx = root.context
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 3
        fun install(view: View?) {
            view ?: return
            var startX = 0f
            var startY = 0f
            var startAt = 0L
            view.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.x
                        startY = event.y
                        startAt = SystemClock.uptimeMillis()
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = event.x - startX
                        val dy = event.y - startY
                        val elapsed = SystemClock.uptimeMillis() - startAt
                        if (elapsed < 600 && kotlin.math.abs(dy) > slop &&
                            kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.5f
                        ) {
                            if (dy < 0f) showPanelFromSwipe() else if (panelShown) hidePanel(true)
                        }
                    }
                }
                false
            }
        }
        install(overlay)
        install(castSection)
        install(castRow)
        install(infoBlock)
        install(panelExtension)
    }

    private fun panelFont(resId: Int): Typeface? =
        runCatching { ResourcesCompat.getFont(root.context, resId) }.getOrNull()

    private fun panelText(
        textRes: Int,
        sizeSp: Float,
        colorRes: Int,
        fontRes: Int = R.font.inter_regular,
        heading: Boolean = false
    ): TextView = TextView(root.context).apply {
        text = root.context.getString(textRes)
        textSize = sizeSp
        setTextColor(root.context.getColor(colorRes))
        panelFont(fontRes)?.let { typeface = it }
        if (heading) letterSpacing = 0.16f
    }

    private fun panelBody(
        value: String,
        sizeSp: Float = 12f,
        colorRes: Int = R.color.kb_text_lo,
        maxLines: Int = 4,
        fontRes: Int = R.font.inter_regular
    ): TextView = TextView(root.context).apply {
        text = value
        textSize = sizeSp
        setTextColor(root.context.getColor(colorRes))
        panelFont(fontRes)?.let { typeface = it }
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
        setLineSpacing(0f, 1.15f)
    }

    private fun addPanelSectionHeading(content: LinearLayout, resId: Int): TextView {
        val heading = panelText(resId, 10f, R.color.kb_text_lo, R.font.inter_medium, heading = true)
        heading.setTextColor(themeAccentColor(root.context))
        heading.defaultFocusHighlightEnabled = false
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = panelDp(12)
        content.addView(heading, lp)
        return heading
    }

    /** Batch A2.2: the app's raised plate + 2dp themed ring is the only row paint. */
    private fun panelRowBackground() =
        themedGuideRowBackground(root.context, themeAccentColor(root.context))

    private fun panelPillBackground(focused: Boolean = false) =
        pillChipBackground(root.context, selected = false, focused = focused)

    /**
     * Batch A2.1: the one shared focus-gain visibility helper every panel
     * interactive uses. Scrolls vertically (and the nearest horizontal band, if
     * any) only as far as needed so the whole focused view, focus ring and
     * title sit inside the viewport with bottom/end margin >= panel padding +
     * ring. A row already fully visible does not move; the entry landing at
     * scrollY == 0 stays at the top.
     */
    private fun ensurePanelViewVisible(view: View) {
        val scroller = panelScroll ?: return
        if (!panelShown) return
        val margin = panelDp(14)
        val rect = Rect()
        runCatching {
            view.getDrawingRect(rect)
            scroller.offsetDescendantRectToMyCoords(view, rect)
        }.onFailure { return }
        if (rect.height() <= 0 && rect.width() <= 0) return
        val topLimit = scroller.scrollY + scroller.paddingTop + margin
        val bottomLimit = scroller.scrollY + scroller.height - scroller.paddingBottom - margin
        when {
            rect.top < topLimit -> scroller.scrollBy(0, rect.top - topLimit)
            rect.bottom > bottomLimit -> scroller.scrollBy(0, rect.bottom - bottomLimit)
        }
        // Horizontal bands: same guarantee sideways, edges consumed by key
        // handlers as before.
        var parent = view.parent
        while (parent is View && parent !== scroller) {
            if (parent is HorizontalScrollView) {
                val bandRect = Rect()
                runCatching {
                    view.getDrawingRect(bandRect)
                    parent.offsetDescendantRectToMyCoords(view, bandRect)
                }.onFailure { return }
                val leftLimit = parent.scrollX + parent.paddingLeft + margin
                val rightLimit = parent.scrollX + parent.width - parent.paddingRight - margin
                when {
                    bandRect.left < leftLimit -> parent.scrollBy(bandRect.left - leftLimit, 0)
                    bandRect.right > rightLimit -> parent.scrollBy(bandRect.right - rightLimit, 0)
                }
                break
            }
            parent = parent.parent
        }
    }

    private fun scheduleFocusedPanelViewVisibility(view: View) {
        handler.post { if (panelShown) ensurePanelViewVisible(view) }
    }

    private fun addPanelBandRow(
        content: LinearLayout,
        row: LinearLayout,
        hsv: HorizontalScrollView
    ) {
        hsv.isHorizontalScrollBarEnabled = false
        hsv.isFocusable = false
        hsv.clipToPadding = false
        hsv.clipChildren = false
        hsv.setPadding(0, 0, panelDp(4), 0)
        row.clipChildren = false
        row.clipToPadding = false
        row.setPadding(0, 0, panelDp(4), 0)
        runCatching {
            if (hsv.getChildCount() == 0) {
                hsv.addView(
                    row,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    )
                )
            }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = panelDp(6)
        content.addView(hsv, lp)
    }

    private fun panelStillTile(ctx: android.content.Context, url: String, label: String): FrameLayout {
        val image = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            runCatching { load(url) }
        }
        return FrameLayout(ctx).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            defaultFocusHighlightEnabled = false
            background = panelRowBackground()
            setPadding(panelDp(2), panelDp(2), panelDp(2), panelDp(2))
            contentDescription = label
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(image, FrameLayout.LayoutParams(panelDp(144), panelDp(81)))
            setOnClickListener { showPanelStillViewer(url, label, this) }
        }
    }

    private fun showPanelStillViewer(url: String, label: String, anchor: View?) {
        dismissPanelStillViewer(restoreFocus = false)
        val container = root as? ViewGroup ?: return
        val ctx = root.context
        val viewer = FrameLayout(ctx).apply {
            tag = PANEL_STILL_VIEWER_TAG
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            defaultFocusHighlightEnabled = false
            setBackgroundColor(0xF2000000.toInt())
            setPadding(panelDp(16), panelDp(16), panelDp(16), panelDp(16))
            clipToPadding = false
            elevation = panelDp(24).toFloat()
            contentDescription = label
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setOnClickListener { dismissPanelStillViewer(restoreFocus = true) }
            setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_BACK,
                    KeyEvent.KEYCODE_ESCAPE,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_SPACE -> {
                        dismissPanelStillViewer(restoreFocus = true)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                    else -> false
                }
            }
        }
        val image = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = label
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            runCatching { load(url) }
        }
        viewer.addView(
            image,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        panelStillReturnFocus = anchor
        panelStillViewer = viewer
        container.addView(
            viewer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        viewer.requestFocus()
    }

    private fun dismissPanelStillViewer(restoreFocus: Boolean) {
        val viewer = panelStillViewer ?: return
        panelStillViewer = null
        (viewer.parent as? ViewGroup)?.removeView(viewer)
        val anchor = panelStillReturnFocus
        panelStillReturnFocus = null
        if (restoreFocus && anchor != null) {
            runCatching { anchor.requestFocus() }
        }
    }

    private fun addPanelText(
        content: LinearLayout,
        view: TextView,
        topMarginDp: Int = 4
    ) {
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = panelDp(topMarginDp)
        content.addView(view, lp)
    }

    private fun panelSeparator(): String = root.context.getString(R.string.panel_separator)

    private fun panelChapterClock(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun episodeTypeBadge(type: String?): Int? {
        val key = type?.trim()?.lowercase(Locale.US) ?: return null
        return when {
            key.contains("mid") && key.contains("season") -> R.string.panel_badge_mid_season
            key.contains("series") -> R.string.panel_badge_series
            key.contains("season") && key.contains("final") -> R.string.panel_badge_season
            key == "finale" -> R.string.panel_badge_season
            else -> null
        }
    }

    private fun bindPanel(info: ChromeTitleInfo) {
        val content = panelContent ?: return
        // Batch A/A2.1: hide first, reset scroll while GONE (cannot paint an
        // old offset), then rebuild from scratch.
        hidePanel(returnFocus = false)
        panelScroll?.scrollTo(0, 0)
        panelPersonRunnable?.let { handler.removeCallbacks(it) }
        panelPersonRunnable = null
        panelPersonRequestToken += 1
        panelPersonFocusedView = null
        panelPersonSlot = null
        panelPersonCardView = null
        rateDoorView = null
        rateDoorBackWhenExpanded = null
        panelPersonRoles.clear()
        panelPersonIds.clear()
        content.removeAllViews()
        panelChaptersDirty = false
        panelInteractive.clear()
        panelGroups.clear()
        panelChapterRows.clear()
        panelContextView = null
        panelContextSlot = null
        val ctx = root.context
        val data = info.panel
        val sep = panelSeparator()

        val contextText = TextView(ctx).apply {
            textSize = 11f
            setTextColor(ctx.getColor(R.color.kb_text_lo))
            panelFont(R.font.inter_medium)?.let { typeface = it }
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        val contextSlot = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        contextSlot.addView(
            contextText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        content.addView(
            contextSlot,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        panelContextSlot = contextSlot
        panelContextView = contextText

        // About (episode or title), Batch C deduped against the overlay copy.
        val badgeRes = episodeTypeBadge(data.episodeType)
        if (data.title != null || data.overview != null || data.stillUrl != null || badgeRes != null) {
            addPanelSectionHeading(
                content,
                if (data.isMovie) R.string.panel_about_title else R.string.panel_about
            )
            if (data.stillUrl != null) {
                val still = panelStillTile(
                    ctx,
                    data.stillUrl,
                    data.title?.trim()?.takeIf { it.isNotBlank() }
                        ?: ctx.getString(R.string.panel_stills)
                )
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.topMargin = panelDp(6)
                content.addView(still, lp)
                panelInteractive += still
                panelGroups += mutableListOf(still)
            }
            val overlayTitle = info.episodeTitle?.trim().orEmpty()
            val overlayLabel = info.episodeLabel?.trim().orEmpty()
            val titleParts = ArrayList<String>()
            if (!data.isMovie) {
                val season = data.season
                val episode = data.episode
                val epName = data.episodeName?.trim().orEmpty()
                if (season != null && episode != null) {
                    val label = ctx.getString(
                        R.string.detail_season_episode_padded,
                        season.toString().padStart(2, '0'),
                        episode.toString().padStart(2, '0')
                    )
                    if (label != overlayLabel) titleParts += label
                }
                if (epName.isNotBlank() && epName != overlayTitle && epName != overlayLabel) {
                    titleParts += epName
                }
            } else {
                val movieTitle = data.title?.trim().orEmpty()
                if (movieTitle.isNotBlank() && movieTitle != overlayTitle && movieTitle != info.itemName?.trim()) {
                    titleParts += movieTitle
                }
            }
            badgeRes?.let { titleParts += ctx.getString(it) }
            if (titleParts.isNotEmpty()) {
                val title = panelBody(
                    titleParts.joinToString(sep),
                    sizeSp = 13f,
                    colorRes = R.color.kb_text_hi,
                    maxLines = 2,
                    fontRes = R.font.inter_medium
                )
                addPanelText(content, title, topMarginDp = 6)
            }
            val metaParts = ArrayList<String>()
            data.airDate?.let { raw ->
                metaParts += runCatching {
                    LocalDate.parse(raw).format(DateFormats.DISPLAY_DATE)
                }.getOrDefault(raw)
            }
            data.runtimeMinutes?.let { mins ->
                metaParts += ctx.getString(R.string.panel_runtime, mins)
            }
            val rating = data.voteAverage
            val ratingCount = data.voteCount
            if (rating != null && rating > 0.0 && (ratingCount == null || ratingCount > 0)) {
                metaParts += ctx.getString(R.string.panel_rating, rating)
            }
            if (metaParts.isNotEmpty()) {
                val meta = panelBody(
                    metaParts.joinToString(sep),
                    sizeSp = 11f,
                    colorRes = R.color.kb_text_lo,
                    maxLines = 2,
                    fontRes = R.font.inter_medium
                )
                addPanelText(content, meta, topMarginDp = 3)
            }
            val overlayOverview = info.overview?.trim().orEmpty()
            val panelOverview = data.overview?.trim().orEmpty()
            if (panelOverview.isNotBlank() && overlayOverview.isBlank()) {
                addPanelText(content, panelBody(panelOverview, maxLines = 4), topMarginDp = 5)
            }
            // Guest recurrence: bounded note per recurring guest, from the
            // season payload already in hand.
            data.guests.forEach { guest ->
                val count = data.guestSeasonCounts[guest.id] ?: 0
                if (count > 1) {
                    val line = ctx.getString(
                        R.string.panel_label_value,
                        guest.name,
                        ctx.getString(R.string.panel_guest_also, count)
                    )
                    addPanelText(content, panelBody(line, sizeSp = 11f, maxLines = 2), topMarginDp = 2)
                }
            }
        }

        // A1: the rate door sits directly under the title/meta block so the
        // first screen carries it before cast, recommendations, ratings, facts
        // and keywords; scroll depth never decides discoverability.
        val hasRateIdentity =
            !data.title.isNullOrBlank() || data.tmdbId != null || !data.imdbId.isNullOrBlank()
        if (hasRateIdentity) renderPlayerRateDoor(content, data)

        // Batch D: focused-person slot (not a chain stop). It sits below About,
        // never above it, and never changes the fixed chrome bounds.
        panelPersonSlot = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            isFocusable = false
            isClickable = false
        }
        content.addView(
            panelPersonSlot,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // Next episode (Batch C, series only; absent collapses cleanly).
        data.nextEpisode?.let { next -> renderNextEpisode(content, next, sep) }

        // Crew (Batch E widened jobs; movie or episode rows).
        if (data.crew.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_crew)
            val crewRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            val crewTiles = mutableListOf<View>()
            data.crew.forEach { member ->
                val itemView = crewRow.inflateCastTile()
                itemView.id = View.generateViewId()
                itemView.defaultFocusHighlightEnabled = false
                itemView.findViewById<TextView>(R.id.cast_member_name).text = member.name
                val jobs = member.jobs.map { job ->
                    when (job.trim().lowercase(Locale.US)) {
                        "director" -> ctx.getString(R.string.panel_director)
                        "writer" -> ctx.getString(R.string.panel_writer)
                        "creator" -> ctx.getString(R.string.panel_creator)
                        "producer" -> ctx.getString(R.string.panel_producer)
                        "executive producer" -> ctx.getString(R.string.panel_executive_producer)
                        "composer" -> ctx.getString(R.string.panel_composer)
                        else -> job
                    }
                }.filter { it.isNotBlank() }.joinToString(sep)
                itemView.findViewById<TextView>(R.id.cast_member_character).apply {
                    text = jobs
                    visibility = if (jobs.isBlank()) View.GONE else View.VISIBLE
                }
                itemView.findViewById<ImageView>(R.id.cast_member_image).apply {
                    val url = member.profilePath
                    if (url.isNullOrBlank()) {
                        setImageResource(R.drawable.ic_cast_placeholder)
                    } else {
                        runCatching { load(url) }
                            .onFailure { setImageResource(R.drawable.ic_cast_placeholder) }
                    }
                }
                itemView.contentDescription = listOf(member.name, jobs.takeIf { it.isNotBlank() })
                    .filterNotNull().joinToString(sep)
                itemView.setOnClickListener {
                    hidePanel(returnFocus = false)
                    host.onChromeCastPressed(
                        PlayerCastMember(
                            id = member.id,
                            name = member.name,
                            character = jobs.takeIf { it.isNotBlank() },
                            profilePath = member.profilePath,
                            entryRole = ActorEntryRole.CREW,
                            entryCreditKey = actorTitleEntryKey(
                                data.type ?: if (data.isMovie) "movie" else "series",
                                data.tmdbId
                            )
                        )
                    )
                }
                panelPersonIds[itemView] = member.id
                panelPersonRoles[itemView] = jobs.takeIf { it.isNotBlank() }
                crewRow.addView(itemView)
                panelInteractive += itemView
                crewTiles += itemView
            }
            if (crewTiles.isNotEmpty()) panelGroups += crewTiles
            retintPlayerChrome(crewRow, ctx)
            val hsv = HorizontalScrollView(ctx)
            addPanelBandRow(content, crewRow, hsv)
        }

        // More from the current title's director/writer (runtime prefetch).
        if (data.moreFrom.isNotEmpty()) {
            val hasDirector = data.moreFrom.any { rec -> rec.credits.any { it.isDirector } }
            val hasWriter = data.moreFrom.any { rec -> rec.credits.any { it.isWriter } }
            val heading = when {
                hasDirector && hasWriter -> R.string.panel_more_from_director_writer
                hasDirector -> R.string.panel_more_from_director
                hasWriter -> R.string.panel_more_from_writer
                else -> null
            }
            if (heading != null) {
                addPanelSectionHeading(content, heading)
                renderRecommendationBand(content, data.moreFrom, sep)
            }
        }

        // Full cast with this-season appearance counts (Batch E).
        if (data.fullCast.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_full_cast)
            val castBandRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            val castBandTiles = mutableListOf<View>()
            data.fullCast.forEach { member ->
                val itemView = castBandRow.inflateCastTile()
                itemView.id = View.generateViewId()
                itemView.defaultFocusHighlightEnabled = false
                itemView.findViewById<TextView>(R.id.cast_member_name).text = member.name
                val roleParts = ArrayList<String>()
                member.character?.trim()?.takeIf { it.isNotBlank() }?.let { roleParts += it }
                member.count?.takeIf { it > 1 }?.let { count ->
                    roleParts += ctx.getString(R.string.panel_guest_also, count)
                }
                val role = roleParts.joinToString(sep)
                itemView.findViewById<TextView>(R.id.cast_member_character).apply {
                    text = role
                    visibility = if (role.isBlank()) View.GONE else View.VISIBLE
                }
                itemView.findViewById<ImageView>(R.id.cast_member_image).apply {
                    val url = member.profilePath
                    if (url.isNullOrBlank()) {
                        setImageResource(R.drawable.ic_cast_placeholder)
                    } else {
                        runCatching { load(url) }
                            .onFailure { setImageResource(R.drawable.ic_cast_placeholder) }
                    }
                }
                itemView.contentDescription = listOf(member.name, role.takeIf { it.isNotBlank() })
                    .filterNotNull().joinToString(sep)
                itemView.setOnClickListener {
                    hidePanel(returnFocus = false)
                    host.onChromeCastPressed(
                        PlayerCastMember(
                            id = member.id,
                            name = member.name,
                            character = role.takeIf { it.isNotBlank() },
                            profilePath = member.profilePath
                        )
                    )
                }
                panelPersonIds[itemView] = member.id
                panelPersonRoles[itemView] = role.takeIf { it.isNotBlank() }
                castBandRow.addView(itemView)
                panelInteractive += itemView
                castBandTiles += itemView
            }
            if (castBandTiles.isNotEmpty()) panelGroups += castBandTiles
            retintPlayerChrome(castBandRow, ctx)
            val hsv = HorizontalScrollView(ctx)
            addPanelBandRow(content, castBandRow, hsv)
        }

        // Ratings row (Batch F: TMDB episode/series + cached third-party only).
        data.ratings?.let { renderRatingsRow(content, it, sep) }

        // Series/movie facts (Batch F).
        data.facts?.let { renderFacts(content, data, it, sep) }

        val kidsProfile = host.chromeKidsProfile()

        // Keywords (hidden for kids profiles).
        if (!kidsProfile && data.keywords.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_keywords)
            val chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            data.keywords.forEach { keyword ->
                val chip = TextView(ctx).apply {
                    text = keyword
                    textSize = 10f
                    setTextColor(ctx.getColor(R.color.kb_text_hi))
                    panelFont(R.font.inter_medium)?.let { typeface = it }
                    background = panelPillBackground(focused = false)
                    setPadding(panelDp(10), panelDp(5), panelDp(10), panelDp(5))
                }
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.marginEnd = panelDp(6)
                chips.addView(chip, lp)
            }
            val hsv = HorizontalScrollView(ctx)
            addPanelBandRow(content, chips, hsv)
        }

        // Awards.
        data.awards?.let { awards ->
            addPanelSectionHeading(content, R.string.panel_awards)
            addPanelText(content, panelBody(awards, maxLines = 3), topMarginDp = 5)
        }

        // Reviews (Batch G: up to three non-spoiler reviews; A4 kids gate).
        val reviewRows = if (kidsProfile) {
            emptyList()
        } else if (data.reviews.isNotEmpty()) {
            data.reviews
        } else if (!data.reviewContent.isNullOrBlank()) {
            listOf(PlayerPanelReview(author = data.reviewAuthor, content = data.reviewContent))
        } else {
            emptyList()
        }
        if (reviewRows.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_review)
            reviewRows.forEach { review ->
                val headerParts = ArrayList<String>()
                review.author?.trim()?.takeIf { it.isNotBlank() }?.let { headerParts += it }
                review.rating?.let { rating ->
                    headerParts += ctx.getString(R.string.panel_review_rating, rating)
                }
                if (headerParts.isNotEmpty()) {
                    addPanelText(
                        content,
                        panelBody(
                            headerParts.joinToString(sep),
                            sizeSp = 11f,
                            colorRes = R.color.kb_text_hi,
                            maxLines = 1,
                            fontRes = R.font.inter_medium
                        ),
                        topMarginDp = 5
                    )
                }
                addPanelText(content, panelBody(review.content, maxLines = 4), topMarginDp = 2)
            }
        }

        // Origin.
        if (data.originCountries.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_origin)
            addPanelText(
                content,
                panelBody(data.originCountries.joinToString(sep), maxLines = 2),
                topMarginDp = 5
            )
        }

        // Production (networks and production companies).
        if (data.networks.isNotEmpty() || data.productionCompanies.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_production)
            if (data.networks.isNotEmpty()) {
                val line = ctx.getString(
                    R.string.panel_label_value,
                    ctx.getString(R.string.detail_network),
                    data.networks.joinToString(sep)
                )
                addPanelText(content, panelBody(line, maxLines = 2), topMarginDp = 5)
            }
            if (data.productionCompanies.isNotEmpty()) {
                val line = ctx.getString(
                    R.string.panel_label_value,
                    ctx.getString(R.string.detail_production),
                    data.productionCompanies.joinToString(sep)
                )
                addPanelText(content, panelBody(line, maxLines = 2), topMarginDp = 2)
            }
        }

        // Movie facts (budget/revenue/tagline/collection/language). The heading
        // is shared with the Batch F facts block when that block already ran.
        if (data.isMovie && (
                data.tagline != null || data.certification != null || data.budget != null ||
                    data.revenue != null || data.collectionName != null || data.originalLanguage != null
                )
        ) {
            if (data.facts == null) addPanelSectionHeading(content, R.string.panel_facts)
            data.tagline?.let { tagline ->
                addPanelText(
                    content,
                    panelBody(tagline, sizeSp = 12f, colorRes = R.color.kb_text_hi, maxLines = 2, fontRes = R.font.inter_medium),
                    topMarginDp = 5
                )
            }
            data.certification?.let { cert ->
                addPanelText(content, panelBody(cert, sizeSp = 11f, maxLines = 1), topMarginDp = 2)
            }
            data.budget?.let { budget ->
                addPanelText(
                    content,
                    panelBody(ctx.getString(R.string.panel_budget, formatUsd(budget)), sizeSp = 11f, maxLines = 1),
                    topMarginDp = 2
                )
            }
            data.revenue?.let { revenue ->
                addPanelText(
                    content,
                    panelBody(ctx.getString(R.string.panel_revenue, formatUsd(revenue)), sizeSp = 11f, maxLines = 1),
                    topMarginDp = 2
                )
            }
            data.collectionName?.let { collection ->
                addPanelText(
                    content,
                    panelBody(ctx.getString(R.string.panel_collection, collection), sizeSp = 11f, maxLines = 2),
                    topMarginDp = 2
                )
            }
            data.originalLanguage?.let { code ->
                val language = runCatching {
                    Locale(code).getDisplayLanguage(Locale.getDefault())
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: code
                addPanelText(
                    content,
                    panelBody(ctx.getString(R.string.panel_original_language, language), sizeSp = 11f, maxLines = 2),
                    topMarginDp = 2
                )
            }
        }

        // Previously on (previous episode in the stored season order).
        data.previousOverview?.let { previous ->
            addPanelSectionHeading(content, R.string.panel_previously_on)
            addPanelText(content, panelBody(previous, maxLines = 4), topMarginDp = 5)
        }

        // More Like This / collection parts (Batch G).
        if (data.recommendations.isNotEmpty() || data.collectionParts.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_more_like_this)
            if (data.recommendations.isNotEmpty()) {
                renderRecommendationBand(content, data.recommendations, sep)
            }
            if (data.collectionParts.isNotEmpty()) {
                if (data.recommendations.isNotEmpty()) {
                    val label = panelBody(
                        ctx.getString(R.string.panel_collection_parts),
                        sizeSp = 11f,
                        colorRes = R.color.kb_text_lo,
                        maxLines = 1,
                        fontRes = R.font.inter_medium
                    )
                    addPanelText(content, label, topMarginDp = 5)
                }
                renderRecommendationBand(content, data.collectionParts, sep)
            }
        }

        // Stills (Batch G: language-filtered backdrops, focusable tile band).
        if (data.stills.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_stills)
            val stillRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            val stillTiles = mutableListOf<View>()
            data.stills.forEachIndexed { index, url ->
                val image = panelStillTile(
                    ctx,
                    url,
                    "${ctx.getString(R.string.panel_stills)} ${index + 1}"
                )
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.marginEnd = panelDp(6)
                stillRow.addView(image, lp)
                stillTiles += image
            }
            if (stillTiles.isNotEmpty()) {
                panelInteractive += stillTiles
                panelGroups += stillTiles
            }
            val hsv = HorizontalScrollView(ctx)
            addPanelBandRow(content, stillRow, hsv)
        }

        // Chapter jump list: every chapter, including untitled ones, which
        // paint "Chapter N" instead of leaving a ticks-only blank (C3).
        if (chapterMarks.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_chapters)
            val chapterKids = host.chromeKidsProfile()
            val chapterSpoilerFree = host.chromeSpoilerFree()
            chapterMarks.forEachIndexed { index, mark ->
                val title = displayChapterTitle(
                    ctx,
                    mark.title,
                    index,
                    chapterKids,
                    chapterSpoilerFree
                )
                val rowText = title + sep + panelChapterClock(mark.timeMs)
                val announcement = chapterRowAnnouncement(
                    ctx,
                    mark.title,
                    index,
                    chapterKids,
                    chapterSpoilerFree,
                    panelChapterClock(mark.timeMs)
                )
                val row = panelBody(
                    rowText,
                    sizeSp = 12f,
                    colorRes = R.color.kb_text_hi,
                    maxLines = 2,
                    fontRes = R.font.inter_medium
                ).apply {
                    id = View.generateViewId()
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    defaultFocusHighlightEnabled = false
                    background = panelRowBackground()
                    setPadding(panelDp(10), panelDp(7), panelDp(10), panelDp(7))
                    ensurePhoneTouchTarget(this)
                    contentDescription = announcement
                    setOnClickListener {
                        hidePanel(returnFocus = true)
                        host.onChromeSeekTo(mark.timeMs)
                        refreshPanelContext(mark.timeMs)
                    }
                }
                addPanelText(content, row, topMarginDp = 4)
                panelInteractive += row
                panelGroups += mutableListOf(row)
                panelChapterRows += row to mark.timeMs
            }
        }

        // Bonus videos (A4 kids gate).
        if (!kidsProfile && data.videos.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_bonus_videos)
            data.videos.forEach { video ->
                val label = video.name.ifBlank { video.type }.ifBlank { video.key }
                val row = panelBody(
                    label,
                    sizeSp = 12f,
                    colorRes = R.color.kb_text_hi,
                    maxLines = 2,
                    fontRes = R.font.inter_medium
                ).apply {
                    id = View.generateViewId()
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    defaultFocusHighlightEnabled = false
                    background = panelRowBackground()
                    setPadding(panelDp(10), panelDp(7), panelDp(10), panelDp(7))
                    ensurePhoneTouchTarget(this)
                    contentDescription = label
                    setOnClickListener {
                        hidePanel(returnFocus = false)
                        host.onChromeBonusVideoPressed(video)
                    }
                }
                addPanelText(content, row, topMarginDp = 4)
                panelInteractive += row
                panelGroups += mutableListOf(row)
            }
        }

        // Empty data leaves no focus stop and no chain: the extension stays
        // hidden and Down behaves exactly as before.
        if (panelInteractive.isEmpty() && content.childCount <= 2) {
            refreshPanelContext()
            return
        }
        // The TV focus chain matches painted order: each interactive band/row ->
        // seek bar. A horizontal band is one vertical stop, walked Left/Right
        // inside with edges consumed. Up reverses. The panel itself starts
        // focused on the ScrollView at scrollY 0, so no heading is a focus stop.
        panelInteractive.forEach { row ->
            row.id = View.generateViewId()
            row.defaultFocusHighlightEnabled = false
        }
        val groups = panelGroups.filter { it.isNotEmpty() }
        val castUpTarget = lastCastTile?.id ?: R.id.chrome_seekbar
        groups.forEachIndexed { groupIndex, group ->
            val upTarget = if (groupIndex == 0) {
                castUpTarget
            } else {
                groups[groupIndex - 1].first().id
            }
            val downTarget = if (groupIndex == groups.lastIndex) {
                R.id.chrome_seekbar
            } else {
                groups[groupIndex + 1].first().id
            }
            val lastGroup = groupIndex == groups.lastIndex
            group.forEachIndexed { tileIndex, row ->
                row.nextFocusUpId = upTarget
                row.nextFocusDownId = downTarget
                if (group.size > 1) {
                    row.nextFocusLeftId = if (tileIndex == 0) View.NO_ID else group[tileIndex - 1].id
                    row.nextFocusRightId =
                        if (tileIndex == group.lastIndex) View.NO_ID else group[tileIndex + 1].id
                }
                row.setOnFocusChangeListener { _, hasFocus ->
                    if (hasFocus) {
                        lastPanelFocused = row
                        scheduleFocusedPanelViewVisibility(row)
                        schedulePanelPerson(row)
                    } else {
                        onPanelPersonFocusLost(row)
                        root.post {
                            if (panelShown && panelStillViewer == null && panelScroll?.findFocus() == null) {
                                hidePanel(returnFocus = false)
                            }
                        }
                    }
                }
                row.setOnKeyListener { _, keyCode, event ->
                    if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    when {
                        keyCode == KeyEvent.KEYCODE_BACK -> {
                            if (row === rateDoorView &&
                                rateDoorBackWhenExpanded?.invoke() == true
                            ) {
                                true
                            } else {
                                hidePanel(returnFocus = true)
                                true
                            }
                        }
                        // Stay inside a horizontal tile band at its edges
                        // instead of letting geometric search wander into the
                        // rest of the chrome.
                        keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && group.size > 1 &&
                            tileIndex == group.lastIndex -> true
                        keyCode == KeyEvent.KEYCODE_DPAD_LEFT && group.size > 1 &&
                            tileIndex == 0 -> true
                        // Last interactive stop: reveal any non-interactive
                        // sections painted beneath it before leaving for the
                        // control bar. Not load-bearing for visibility: the
                        // focused row is already fully visible on landing.
                        keyCode == KeyEvent.KEYCODE_DPAD_DOWN && lastGroup &&
                            panelScroll?.canScrollVertically(1) == true -> {
                            panelScroll?.smoothScrollBy(0, panelDp(110))
                            true
                        }
                        else -> false
                    }
                }
            }
        }
        // Batch A2.2: retint the whole panel at the end of bind (fresh
        // background first so a theme change while the player is up repaints).
        panelScroll?.background = ctx.getDrawable(R.drawable.panel_bg)
        panelScroll?.let { retintPlayerChrome(it, ctx) }
        refreshPanelContext()
    }

    private fun renderNextEpisode(
        content: LinearLayout,
        next: PlayerPanelNextEpisode,
        sep: String
    ) {
        val ctx = root.context
        addPanelSectionHeading(content, R.string.panel_next_episode)
        val titleParts = ArrayList<String>()
        val season = next.season
        val episode = next.episode
        val spoilerFree = host.chromeSpoilerFree()
        if (season != null && episode != null) {
            titleParts += ctx.getString(
                R.string.detail_season_episode_padded,
                season.toString().padStart(2, '0'),
                episode.toString().padStart(2, '0')
            )
        }
        if (!spoilerFree) {
            next.name?.trim()?.takeIf { it.isNotBlank() }?.let { titleParts += it }
            episodeTypeBadge(next.episodeType)?.let { titleParts += ctx.getString(it) }
        }
        if (titleParts.isNotEmpty()) {
            addPanelText(
                content,
                panelBody(
                    titleParts.joinToString(sep),
                    sizeSp = 12f,
                    colorRes = R.color.kb_text_hi,
                    maxLines = 2,
                    fontRes = R.font.inter_medium
                ),
                topMarginDp = 5
            )
        }
        val metaParts = ArrayList<String>()
        val airDateRaw = next.airDate
        if (!airDateRaw.isNullOrBlank()) {
            val parsed = runCatching { LocalDate.parse(airDateRaw.take(10)) }.getOrNull()
            metaParts += parsed?.format(DateFormats.DISPLAY_DATE) ?: airDateRaw
            if (next.unaired && parsed != null) {
                val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), parsed)
                when {
                    days > 1L -> metaParts += ctx.getString(R.string.panel_next_in_days, days.toInt())
                    days == 1L -> metaParts += ctx.getString(R.string.panel_next_tomorrow)
                    days == 0L -> metaParts += ctx.getString(R.string.panel_next_today)
                }
            }
        }
        next.runtimeMinutes?.takeIf { it > 0 }?.let { mins ->
            metaParts += ctx.getString(R.string.panel_runtime, mins)
        }
        if (next.unaired) {
            metaParts += ctx.getString(R.string.panel_next_unaired)
        }
        if (metaParts.isNotEmpty()) {
            addPanelText(
                content,
                panelBody(metaParts.joinToString(sep), sizeSp = 11f, maxLines = 2),
                topMarginDp = 3
            )
        }
        if (!next.unaired) {
            if (spoilerFree) {
                addPanelText(
                    content,
                    panelBody(com.kennyb1201.kbstream.data.spoiler.SpoilerFree.HIDDEN_SYNOPSIS, maxLines = 4),
                    topMarginDp = 4
                )
            } else {
                next.overview?.let { overview ->
                    addPanelText(content, panelBody(overview, maxLines = 4), topMarginDp = 4)
                }
                if (next.guests.isNotEmpty()) {
                    next.guests.take(6).forEach { guest ->
                        val line = guest.character?.trim()?.takeIf { it.isNotBlank() }
                            ?.let { ctx.getString(R.string.panel_label_value, guest.name, it) }
                            ?: guest.name
                        addPanelText(content, panelBody(line, sizeSp = 11f, maxLines = 1), topMarginDp = 2)
                    }
                }
            }
        }
    }

    /**
     * H5: local half-star rating door inside the player panel. It never pauses
     * playback, never touches the title's own rating (separate store), keeps
     * focus on the invoking control, and kids profiles stay local-only.
     */
    private fun renderPlayerRateDoor(content: LinearLayout, data: PlayerPanelData) {
        val ctx = root.context
        val isEpisode = !data.isMovie && data.season != null && data.episode != null
        val mediaType = data.type ?: if (data.isMovie) "movie" else "series"
        val ids = listOfNotNull(
            data.tmdbId?.let { "tmdb:$it" },
            data.imdbId?.takeIf { it.isNotBlank() }
        )
        val year = data.airDate?.take(4)?.toIntOrNull()
        val season = if (isEpisode) data.season ?: 0 else 0
        val episode = if (isEpisode) data.episode else null
        val spoilerFree = host.chromeSpoilerFree()
        val kids = host.chromeKidsProfile()
        val heading = addPanelSectionHeading(content, R.string.player_rate_section)
        heading.contentDescription = ctx.getString(R.string.player_rate_section)

        val door = TextView(ctx).apply {
            text = ctx.getString(
                if (isEpisode && !spoilerFree) R.string.player_rate_episode
                else R.string.player_rate_title
            )
            textSize = 12f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ctx.getColor(R.color.kb_text_hi))
            panelFont(R.font.inter_medium)?.let { typeface = it }
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            defaultFocusHighlightEnabled = false
            background = panelRowBackground()
            setPadding(panelDp(12), panelDp(8), panelDp(12), panelDp(8))
            ensurePhoneTouchTarget(this)
            contentDescription = text
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val doorLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = panelDp(6) }
        content.addView(door, doorLp)
        panelInteractive += door
        panelGroups += mutableListOf(door)
        rateDoorView = door

        if (kids) {
            val note = panelText(
                R.string.rating_dialog_kids_local_only,
                10f,
                R.color.kb_text_lo,
                R.font.inter_regular
            ).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            val noteLp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = panelDp(3) }
            content.addView(note, noteLp)
        }

        val options = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        var expanded = false
        var savedDoorDownId = View.NO_ID
        val optionViews = ArrayList<View>()
        val optionRows = ArrayList<MutableList<View>>()
        val remove = TextView(ctx).apply {
            id = View.generateViewId()
            text = ctx.getString(R.string.rating_remove)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(ctx.getColor(R.color.kb_text_hi))
            panelFont(R.font.inter_medium)?.let { typeface = it }
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = false
            defaultFocusHighlightEnabled = false
            background = panelPillBackground(focused = false)
            setPadding(panelDp(8), panelDp(6), panelDp(8), panelDp(6))
            ensurePhoneTouchTarget(this)
            contentDescription = ctx.getString(R.string.rating_remove)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        fun current(): Double? = EpisodeRatingStore.ratingFor(
            context = ctx,
            mediaType = mediaType,
            ids = ids,
            title = data.title,
            year = year,
            season = season,
            episode = episode
        )
        fun refreshDoor() {
            val current = current()
            val label = ctx.getString(
                if (isEpisode && !spoilerFree) R.string.player_rate_episode
                else R.string.player_rate_title
            )
            door.text = if (current != null) {
                ctx.getString(R.string.player_rate_saved, EpisodeRatingStore.formatRating(current))
            } else {
                label
            }
            door.contentDescription = if (current != null) {
                label + " · " + door.text
            } else {
                label
            }
        }
        fun setOptionsInteractive(enabled: Boolean) {
            optionViews.forEach { option ->
                option.isFocusable = enabled
                option.isFocusableInTouchMode = enabled
                option.isClickable = enabled
            }
        }
        fun openOptions() {
            savedDoorDownId = door.nextFocusDownId
            optionRows.firstOrNull()?.forEach { it.nextFocusUpId = door.id }
            val first = optionViews.firstOrNull()
            if (first != null) {
                door.nextFocusDownId = first.id
                remove.nextFocusDownId = if (savedDoorDownId == View.NO_ID) {
                    R.id.chrome_seekbar
                } else {
                    savedDoorDownId
                }
            }
            expanded = true
            options.visibility = View.VISIBLE
            setOptionsInteractive(true)
            refreshDoor()
            if (first != null) {
                first.requestFocus()
                root.post { if (expanded) first.requestFocus() }
            }
        }
        fun closeOptions(returnFocus: Boolean) {
            if (expanded && savedDoorDownId != View.NO_ID) {
                door.nextFocusDownId = savedDoorDownId
            }
            expanded = false
            options.visibility = View.GONE
            setOptionsInteractive(false)
            if (returnFocus) door.requestFocus()
        }
        fun applyRating(value: Double?) {
            val stored = EpisodeRatingStore.setRating(
                context = ctx,
                mediaType = mediaType,
                ids = ids,
                title = data.title,
                year = year,
                season = season,
                episode = episode,
                rating = value
            )
            if (stored) {
                val msg = if (value == null) {
                    ctx.getString(R.string.detail_rating_removed)
                } else {
                    ctx.getString(
                        R.string.player_rate_saved,
                        EpisodeRatingStore.formatRating(value)
                    )
                }
                showPillToast(ctx, msg)
            } else {
                showPillToast(ctx, ctx.getString(R.string.detail_rating_save_failed))
            }
            refreshDoor()
            closeOptions(returnFocus = true)
        }

        remove.setOnClickListener { applyRating(null) }

        // 20 half-star stops on the 1-10 scale, laid out 5 per row.
        val values = (1..20).map { it * 0.5 }
        values.chunked(5).forEach { rowValues ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            val rowChips = ArrayList<View>()
            rowValues.forEach { value ->
                val chip = TextView(ctx).apply {
                    id = View.generateViewId()
                    text = EpisodeRatingStore.formatRating(value)
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setTextColor(ctx.getColor(R.color.kb_text_hi))
                    panelFont(R.font.inter_medium)?.let { typeface = it }
                    isFocusable = false
                    isFocusableInTouchMode = false
                    isClickable = false
                    defaultFocusHighlightEnabled = false
                    background = panelPillBackground(focused = false)
                    setPadding(panelDp(8), panelDp(6), panelDp(8), panelDp(6))
                    ensurePhoneTouchTarget(this)
                    contentDescription = ctx.getString(
                        R.string.episode_rate_half_star_desc,
                        EpisodeRatingStore.formatRating(value)
                    )
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    setOnClickListener { applyRating(value) }
                }
                val chipLp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = panelDp(4); topMargin = panelDp(4) }
                row.addView(chip, chipLp)
                rowChips += chip
                optionViews += chip
            }
            options.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            optionRows += rowChips
        }
        val removeLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = panelDp(4) }
        options.addView(remove, removeLp)
        optionViews += remove
        val optionsLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = panelDp(2) }
        content.addView(options, optionsLp)

        // A2: explicit D-pad links in every direction. Row 0 Up is wired to
        // the door at expand time because the panel chain assigns final IDs
        // after rendering; edges stay inside the chip grid.
        optionRows.forEachIndexed { rowIndex, rowChips ->
            rowChips.forEachIndexed { colIndex, chipView ->
                chipView.nextFocusUpId = if (rowIndex == 0) {
                    View.NO_ID
                } else {
                    optionRows[rowIndex - 1][colIndex].id
                }
                chipView.nextFocusDownId = if (rowIndex == optionRows.lastIndex) {
                    remove.id
                } else {
                    optionRows[rowIndex + 1][colIndex].id
                }
                chipView.nextFocusLeftId =
                    if (colIndex == 0) View.NO_ID else rowChips[colIndex - 1].id
                chipView.nextFocusRightId =
                    if (colIndex == rowChips.lastIndex) View.NO_ID else rowChips[colIndex + 1].id
            }
        }
        remove.nextFocusLeftId = View.NO_ID
        remove.nextFocusRightId = View.NO_ID
        remove.nextFocusUpId = optionRows.lastOrNull()?.getOrNull(2)?.id ?: View.NO_ID

        door.setOnClickListener {
            if (expanded) closeOptions(returnFocus = true) else openOptions()
        }
        rateDoorBackWhenExpanded = {
            if (expanded) {
                closeOptions(returnFocus = true)
                true
            } else {
                false
            }
        }
        optionViews.forEach { option ->
            option.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    lastPanelFocused = option
                    scheduleFocusedPanelViewVisibility(option)
                }
            }
            option.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when {
                    keyCode == KeyEvent.KEYCODE_BACK -> {
                        closeOptions(returnFocus = true)
                        true
                    }
                    keyCode == KeyEvent.KEYCODE_DPAD_LEFT &&
                        option.nextFocusLeftId == View.NO_ID -> true
                    keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
                        option.nextFocusRightId == View.NO_ID -> true
                    // Down on the Remove row is NOT consumed: the explicit
                    // remove.nextFocusDownId (or geometric search) moves to the
                    // next panel row instead of trapping focus in the grid.
                    else -> false
                }
            }
        }
        refreshDoor()
    }

    private fun renderRatingsRow(content: LinearLayout, ratings: com.kennyb1201.kbstream.data.player.PlayerPanelRatings, sep: String) {
        val ctx = root.context
        addPanelSectionHeading(content, R.string.panel_ratings)
        val parts = ArrayList<String>()
        ratings.episodeScore?.let { score ->
            val votes = ratings.episodeVotes
            parts += if (votes != null && votes > 0) {
                ctx.getString(R.string.panel_rating_episode_votes, score, votes)
            } else {
                ctx.getString(R.string.panel_rating_episode, score)
            }
        }
        ratings.seriesScore?.let { score ->
            val votes = ratings.seriesVotes
            parts += if (votes != null && votes > 0) {
                ctx.getString(R.string.panel_rating_series_votes, score, votes)
            } else {
                ctx.getString(R.string.panel_rating_series, score)
            }
        }
        ratings.imdb?.let { parts += ctx.getString(R.string.panel_rating_imdb, it) }
        ratings.rottenTomatoes?.let { parts += ctx.getString(R.string.panel_rating_rotten, it) }
        ratings.metacritic?.let { parts += ctx.getString(R.string.panel_rating_metacritic, it) }
        ratings.trakt?.let { parts += ctx.getString(R.string.panel_rating_trakt, it) }
        ratings.tmdb?.let { parts += ctx.getString(R.string.panel_rating_tmdb, it) }
        if (parts.isNotEmpty()) {
            addPanelText(content, panelBody(parts.joinToString(sep), sizeSp = 11f, maxLines = 3), topMarginDp = 5)
        }
    }

    private fun statusLabel(raw: String): String? =
        when (raw.trim().lowercase(Locale.US)) {
            "returning series" -> root.context.getString(R.string.panel_status_returning)
            "ended" -> root.context.getString(R.string.panel_status_ended)
            "canceled", "cancelled" -> root.context.getString(R.string.panel_status_canceled)
            "in production" -> root.context.getString(R.string.panel_status_in_production)
            "planned" -> root.context.getString(R.string.panel_status_planned)
            "pilot" -> root.context.getString(R.string.panel_status_pilot)
            "released" -> root.context.getString(R.string.panel_status_released)
            "post production" -> root.context.getString(R.string.panel_status_post_production)
            "rumored" -> root.context.getString(R.string.panel_status_rumored)
            else -> null
        }

    private fun renderFacts(
        content: LinearLayout,
        data: PlayerPanelData,
        facts: com.kennyb1201.kbstream.data.player.PlayerPanelFacts,
        sep: String
    ) {
        val ctx = root.context
        val lines = ArrayList<String>()
        if (facts.genres.isNotEmpty()) {
            lines += ctx.getString(R.string.panel_label_value, ctx.getString(R.string.panel_fact_genres), facts.genres.joinToString(sep))
        }
        facts.status?.let { raw ->
            statusLabel(raw)?.let { label ->
                lines += ctx.getString(R.string.panel_label_value, ctx.getString(R.string.panel_fact_status), label)
            }
        }
        facts.years?.let { years ->
            lines += ctx.getString(R.string.panel_label_value, ctx.getString(R.string.panel_fact_years), years)
        }
        if (facts.seasonCount != null || facts.episodeCount != null) {
            val counts = ArrayList<String>()
            facts.seasonCount?.let { counts += ctx.getString(R.string.panel_fact_season_count, it) }
            facts.episodeCount?.let { counts += ctx.getString(R.string.panel_fact_episode_count, it) }
            lines += ctx.getString(R.string.panel_label_value, ctx.getString(R.string.panel_fact_run), counts.joinToString(sep))
        }
        data.certification?.takeIf { data.facts != null && !data.isMovie }?.let { cert ->
            lines += ctx.getString(R.string.panel_label_value, ctx.getString(R.string.panel_fact_certification), cert)
        }
        if (data.certification != null && data.isMovie && data.facts == null) {
            // handled by the classic movie facts block when no Batch F facts exist
        } else if (data.certification != null && data.isMovie) {
            lines += ctx.getString(R.string.panel_label_value, ctx.getString(R.string.panel_fact_certification), data.certification)
        }
        if (facts.spokenLanguages.isNotEmpty()) {
            lines += ctx.getString(R.string.panel_label_value, ctx.getString(R.string.panel_fact_spoken_languages), facts.spokenLanguages.joinToString(sep))
        }
        data.originalLanguage?.let { code ->
            if (!data.isMovie) {
                val language = runCatching {
                    Locale(code).getDisplayLanguage(Locale.getDefault())
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: code
                lines += ctx.getString(R.string.panel_original_language, language)
            }
        }
        if (lines.isNotEmpty()) {
            addPanelSectionHeading(content, R.string.panel_facts)
            lines.forEachIndexed { index, line ->
                addPanelText(content, panelBody(line, sizeSp = 11f, maxLines = 2), topMarginDp = if (index == 0) 5 else 2)
            }
        }
    }

    private fun renderRecommendationBand(
        content: LinearLayout,
        recs: List<PlayerPanelRecommendation>,
        sep: String
    ) {
        val ctx = root.context
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val tiles = mutableListOf<View>()
        recs.forEach { rec ->
            val creditLine = recommendationCreditLine(rec, ctx, sep)
            val tile = CastTileLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                defaultFocusHighlightEnabled = false
                background = panelRowBackground()
                setPadding(panelDp(5), panelDp(5), panelDp(5), panelDp(5))
                contentDescription = listOfNotNull(
                    rec.title,
                    rec.year?.toString(),
                    creditLine
                ).joinToString(sep)
                setOnClickListener {
                    hidePanel(returnFocus = false)
                    host.onChromePanelRecommendationPressed(rec)
                }
            }
            val poster = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                runCatching {
                    if (rec.posterUrl.isNullOrBlank()) setImageResource(R.drawable.ic_cast_placeholder)
                    else load(rec.posterUrl)
                }
            }
            tile.addView(poster, LinearLayout.LayoutParams(panelDp(86), panelDp(129)))
            val title = panelBody(
                rec.title,
                sizeSp = 10f,
                colorRes = R.color.kb_text_hi,
                maxLines = 2,
                fontRes = R.font.inter_medium
            )
            tile.addView(
                title,
                LinearLayout.LayoutParams(panelDp(86), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = panelDp(3)
                }
            )
            if (creditLine != null) {
                val credit = panelBody(
                    creditLine,
                    sizeSp = 10f,
                    colorRes = R.color.kb_text_lo,
                    maxLines = 2
                )
                tile.addView(
                    credit,
                    LinearLayout.LayoutParams(panelDp(86), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = panelDp(2)
                    }
                )
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = panelDp(6)
            row.addView(tile, lp)
            panelInteractive += tile
            tiles += tile
        }
        if (tiles.isNotEmpty()) panelGroups += tiles
        val hsv = HorizontalScrollView(ctx)
        addPanelBandRow(content, row, hsv)
    }

    private fun recommendationCreditLine(
        rec: PlayerPanelRecommendation,
        ctx: android.content.Context,
        sep: String
    ): String? {
        if (rec.credits.isEmpty()) return null
        val director = ctx.getString(R.string.panel_director)
        val writer = ctx.getString(R.string.panel_writer)
        val parts = ArrayList<String>()
        rec.credits.forEach { credit ->
            val name = credit.personName.trim()
            if (name.isBlank()) return@forEach
            if (credit.isDirector) parts += director + sep + name
            if (credit.isWriter) parts += writer + sep + name
        }
        return parts.joinToString(sep).takeIf { it.isNotBlank() }
    }

    private fun schedulePanelPerson(view: View) {
        val personId = panelPersonIds[view] ?: return
        panelPersonFocusedView = view
        panelPersonRunnable?.let { handler.removeCallbacks(it) }
        val token = ++panelPersonRequestToken
        panelPersonCache[personId]?.let { cached ->
            deliverPersonCard(cached.copy(role = cached.role ?: panelPersonRoles[view]))
            return
        }
        val runnable = Runnable {
            if (token != panelPersonRequestToken || panelPersonFocusedView !== view || !view.hasFocus()) {
                return@Runnable
            }
            host.onChromePanelPersonRequested(personId) { card ->
                if (token != panelPersonRequestToken || panelPersonFocusedView !== view || !view.hasFocus()) {
                    return@onChromePanelPersonRequested
                }
                if (card != null) {
                    val resolved = card.copy(role = card.role ?: panelPersonRoles[view])
                    panelPersonCache[personId] = resolved
                    deliverPersonCard(resolved)
                } else {
                    clearPanelPersonCard()
                }
            }
        }
        panelPersonRunnable = runnable
        handler.postDelayed(runnable, PANEL_PERSON_DEBOUNCE_MS)
    }

    private fun onPanelPersonFocusLost(view: View) {
        if (panelPersonFocusedView !== view) return
        panelPersonRunnable?.let { handler.removeCallbacks(it) }
        panelPersonRunnable = null
        panelPersonRequestToken += 1
        panelPersonFocusedView = null
        clearPanelPersonCard()
    }

    private fun clearPanelPersonCard() {
        panelPersonSlot?.let { slot ->
            slot.removeAllViews()
            slot.visibility = View.GONE
            slot.contentDescription = null
        }
        panelPersonOverlay?.let { overlay ->
            overlay.removeAllViews()
            overlay.visibility = View.GONE
            overlay.contentDescription = null
        }
    }

    private fun deliverPersonCard(card: PlayerPanelPersonCard) {
        val ctx = root.context
        val parts = ArrayList<String>()
        parts += card.name
        card.role?.takeIf { it.isNotBlank() }?.let { parts += it }
        card.knownFor.takeIf { it.isNotEmpty() }?.let { known ->
            parts += ctx.getString(R.string.panel_person_known_for, known.joinToString(panelSeparator()))
        }
        card.bio?.takeIf { it.isNotBlank() }?.let { parts += it }
        card.meta?.takeIf { it.isNotBlank() }?.let { parts += it }
        val summary = parts.joinToString(panelSeparator())
        fun populate(container: LinearLayout) {
            container.removeAllViews()
            container.contentDescription = summary
            container.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            container.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            container.addView(
                panelBody(
                    card.name,
                    sizeSp = 12f,
                    colorRes = R.color.kb_text_hi,
                    maxLines = 1,
                    fontRes = R.font.inter_medium
                )
            )
            card.role?.takeIf { it.isNotBlank() }?.let { role ->
                val roleView = panelBody(role, sizeSp = 11f, maxLines = 1)
                roleView.setTextColor(themeAccentColor(ctx))
                container.addView(roleView)
            }
            card.meta?.takeIf { it.isNotBlank() }?.let { meta ->
                container.addView(panelBody(meta, sizeSp = 10f, maxLines = 2))
            }
            card.knownFor.takeIf { it.isNotEmpty() }?.let { known ->
                container.addView(
                    panelBody(
                        ctx.getString(R.string.panel_person_known_for, known.joinToString(panelSeparator())),
                        sizeSp = 10f,
                        maxLines = 2
                    )
                )
            }
            card.bio?.takeIf { it.isNotBlank() }?.let { bio ->
                container.addView(panelBody(bio, sizeSp = 10f, maxLines = 3))
            }
            container.visibility = View.VISIBLE
        }
        panelPersonSlot?.let { slot ->
            populate(slot)
            if (!panelShown) slot.visibility = View.GONE
        }
        panelPersonOverlay?.let { overlay ->
            if (panelShown) {
                overlay.visibility = View.GONE
            } else {
                populate(overlay)
            }
        }
        if (panelShown) {
            panelPersonSlot?.post {
                lastPanelFocused?.let { focused ->
                    if (panelShown && focused.hasFocus()) ensurePanelViewVisible(focused)
                }
            }
        }
    }

    private fun panelSegmentLabel(segment: PanelSegment?): String? = when (segment) {
        PanelSegment.Intro -> root.context.getString(R.string.panel_segment_intro)
        PanelSegment.Recap -> root.context.getString(R.string.panel_segment_recap)
        PanelSegment.Credits -> root.context.getString(R.string.panel_segment_credits)
        PanelSegment.PostCredits -> root.context.getString(R.string.panel_segment_post_credits)
        null -> null
    }

    private fun panelContextText(positionMs: Long = host.chromePositionMs()): String {
        val sep = panelSeparator()
        val parts = ArrayList<String>()
        currentChapter(positionMs, chapterMarks)?.let { mark ->
            if (chapterMarks.size >= 2) {
                val index = chapterMarks.indexOf(mark).coerceAtLeast(0)
                parts += displayChapterTitle(
                    root.context,
                    mark.title,
                    index,
                    host.chromeKidsProfile(),
                    host.chromeSpoilerFree()
                )
            }
        }
        panelSegmentLabel(host.chromeSegment(positionMs))?.let { parts += it }
        return parts.joinToString(sep)
    }

    /** Recomputes the context line on show, pause, seek-paused and chapter changes. */
    fun refreshPanelContext(positionMs: Long? = null) {
        val position = positionMs ?: host.chromePositionMs()
        val contextText = panelContextText(position)
        panelContextView?.let { view ->
            view.text = contextText
            view.visibility = if (contextText.isBlank()) View.GONE else View.VISIBLE
        }
        panelContextSlot?.visibility = if (contextText.isBlank()) View.GONE else View.VISIBLE
        val current = currentChapter(position, chapterMarks)
        val accent = themeAccentColor(root.context)
        panelChapterRows.forEach { (row, timeMs) ->
            val selected = current != null && current.timeMs == timeMs
            (row as? TextView)?.let { textView ->
                textView.setTextColor(
                    if (selected) accent else root.context.getColor(R.color.kb_text_hi)
                )
                // C5: the current row is bold and selected, not colour alone.
                textView.isSelected = selected
                textView.setTypeface(
                    textView.typeface,
                    if (selected) Typeface.BOLD else Typeface.NORMAL
                )
            }
        }
        if (!panelShown) {
            val hasSections = (panelContent?.childCount ?: 0) > 0 &&
                (contextText.isNotBlank() || panelInteractive.isNotEmpty() ||
                    (panelContent?.childCount ?: 0) > 2)
            if (!hasSections) panelExtension?.visibility = View.GONE
        }
    }

    private fun panelHasContent(): Boolean {
        if (panelContextText().isNotBlank()) return true
        return panelInteractive.isNotEmpty() || (panelContent?.childCount ?: 0) > 2
    }

    private fun applyPanelFirstUpTarget() {
        val target = lastCastTile?.id ?: R.id.chrome_seekbar
        panelGroups.firstOrNull()?.forEach { it.nextFocusUpId = target }
    }

    /**
     * A cast band with no tiles cannot hand the D-pad Down into the below-cast
     * panel. When the band is hidden, Up from the seek bar is the press that
     * would have reached it, so that opens the panel instead. With a cast band
     * visible the key is left alone, keeping the existing cast band chain.
     */
    private fun wireEmptyCastPanelEntry() {
        seekBar?.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                event.action == KeyEvent.ACTION_DOWN &&
                castSection?.visibility != View.VISIBLE &&
                panelHasContent()
            ) {
                showPanelWithoutCast()
            } else {
                false
            }
        }
    }

    private fun showPanelWithoutCast(): Boolean {
        lastCastTile = null
        applyPanelFirstUpTarget()
        if (!panelHasContent()) return false
        return showPanel(returnFocus = true)
    }

    private fun showPanelFromCast(castTile: View): Boolean {
        lastCastTile = castTile
        applyPanelFirstUpTarget()
        if (!panelHasContent()) return false
        return showPanel(returnFocus = true)
    }

    private fun showPanelFromSwipe(): Boolean {
        if (!panelHasContent()) return false
        return showPanel(returnFocus = false)
    }

    private fun showPanel(returnFocus: Boolean): Boolean {
        val container = panelExtension ?: return false
        val scroller = panelScroll ?: return false
        if (castRefreshDeferred) {
            castRefreshDeferred = false
            refreshCastBand()
        }
        // A1: a panel that was not bound while hidden binds on summon, before
        // the first visible paint, so the current chapter is always correct.
        if (panelRefreshDeferred || panelChaptersDirty) {
            panelRefreshDeferred = false
            panelChaptersDirty = false
            bindPanel(host.chromeTitleInfo())
        }
        if (!panelHasContent()) return false
        refreshPanelContext()
        // Batch A: reset to the top while still GONE so no frame can paint the
        // old offset; every entry path (cast, cast-empty, swipe) opens at top.
        scroller.scrollTo(0, 0)
        // Open almost the whole screen height so the panel does not stop around
        // the middle of the display. Keep a 16dp gutter at top and bottom.
        val rootHeight = if (root.height > 0) {
            root.height
        } else {
            root.resources.displayMetrics.heightPixels
        }
        val height = (rootHeight - panelDp(32)).coerceAtLeast(panelDp(140))
        scroller.layoutParams = (scroller.layoutParams as? FrameLayout.LayoutParams
            ?: FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, height)).apply {
            this.height = height
        }
        panelPersonOverlay?.visibility = View.GONE
        container.visibility = View.VISIBLE
        panelShown = true
        // D4/C5: the prompt never paints over the panel. A rate door always
        // sits under the top title/meta block, so when a current chapter would
        // otherwise auto-scroll it off the first screen, entry lands on the
        // door instead. Panels without rate identity keep chapter entry, and
        // chapter-less panels keep the scroller entry.
        skipButton?.visibility = View.GONE
        hideSkipNotice()
        val current = currentChapter(host.chromePositionMs(), chapterMarks)
        val chapterEntry = current?.let { mark ->
            panelChapterRows.firstOrNull { it.second == mark.timeMs }?.first
        }
        val rateEntry = rateDoorView
        if (chapterEntry != null && rateEntry != null) {
            scroller.scrollTo(0, 0)
            rateEntry.requestFocus()
        } else if (chapterEntry != null) {
            chapterEntry.requestFocus()
            scroller.post { scroller.smoothScrollTo(0, chapterEntry.top) }
        } else {
            scroller.requestFocus()
        }
        if (returnFocus) keepVisible()
        return true
    }

    private fun hidePanel(returnFocus: Boolean) {
        dismissPanelStillViewer(restoreFocus = false)
        val container = panelExtension ?: return
        if (container.visibility == View.GONE && !panelShown) return
        val hadFocus = panelShown && (panelScroll?.findFocus() != null || container.findFocus() != null)
        panelShown = false
        container.visibility = View.GONE
        if (castRefreshDeferred) {
            castRefreshDeferred = false
            refreshCastBand()
        }
        if (returnFocus && hadFocus) {
            val target = lastCastTile?.takeIf { it.visibility == View.VISIBLE }
                ?: castRow?.getChildAt(0)?.takeIf { it.visibility == View.VISIBLE }
                ?: seekBar
            target?.requestFocus()
        }
        if (panelRefreshDeferred) {
            panelRefreshDeferred = false
            root.post {
                if (!panelShown) bindPanel(host.chromeTitleInfo())
            }
        }
    }

    /**
     * Batch B: a background fill landed. Closed panel rebinds now; an open
     * panel defers the visible rebind to the next open so focus, scroll and
     * order under the viewer are never touched.
     */
    fun notifyPanelDataUpdated() {
        if (panelShown) {
            panelRefreshDeferred = true
        } else {
            refreshPanel()
        }
    }

    private fun bindCast(cast: List<PlayerCastMember>) {
        val section = castSection ?: return
        val row = castRow ?: return
        if (cast.isEmpty()) {
            lastCastTile = null
            section.visibility = View.GONE
            return
        }
        section.visibility = View.VISIBLE
        val focused = row.findFocus()
        val focusedMemberId = focused?.let { panelPersonIds[it] }
        val hadRowFocus = focused != null
        row.removeAllViews()
        var focusTarget: View? = null
        val ctx = row.context
        val sep = ctx.getString(R.string.panel_separator)
        val guestLabel = ctx.getString(R.string.player_cast_guest)
        val guestStarLabel = ctx.getString(R.string.player_cast_guest_star)
        cast.forEach { member ->
            val itemView = row.inflateCastTile()
            itemView.nextFocusDownId = R.id.chrome_seekbar
            itemView.id = View.generateViewId()
            itemView.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    lastCastTile = v
                    panelPersonIds[v] = member.id
                    panelPersonRoles[v] = member.character
                    schedulePanelPerson(v)
                } else {
                    onPanelPersonFocusLost(v)
                }
            }
            itemView.setOnKeyListener { v, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                    showPanelFromCast(v)
                } else {
                    false
                }
            }
            itemView.findViewById<TextView>(R.id.cast_member_name).text = member.name
            val characterText = member.character?.takeIf { it.isNotBlank() }
            itemView.findViewById<TextView>(R.id.cast_member_character).apply {
                if (member.isGuest) {
                    val label = if (characterText != null) guestLabel else guestStarLabel
                    val line = SpannableStringBuilder(label)
                    line.setSpan(
                        ForegroundColorSpan(themeAccentColor(ctx)),
                        0,
                        line.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    if (characterText != null) {
                        line.append(sep)
                        line.append(characterText)
                    }
                    text = line
                    visibility = View.VISIBLE
                } else if (characterText != null) {
                    text = characterText
                    visibility = View.VISIBLE
                } else {
                    visibility = View.GONE
                }
            }
            itemView.contentDescription = if (member.isGuest) {
                if (characterText != null) {
                    listOf(member.name, guestLabel, characterText).joinToString(sep)
                } else {
                    listOf(member.name, guestStarLabel).joinToString(sep)
                }
            } else if (characterText != null) {
                listOf(member.name, characterText).joinToString(sep)
            } else {
                member.name
            }
            itemView.findViewById<ImageView>(R.id.cast_member_image).apply {
                val url = member.profileImageUrl()
                if (url.isNullOrBlank()) {
                    setImageResource(R.drawable.ic_cast_placeholder)
                } else {
                    runCatching { this.load(url) }
                        .onFailure { setImageResource(R.drawable.ic_cast_placeholder) }
                }
            }
            // Unconditional (spec 2026-11-30, F1.4): every tile this band draws
            // is pressable, because the callback is on the required host
            // interface. The old `if (castHost != null)` is what let a repaint
            // rebuild the Exo band as dead chips that looked exactly right.
            itemView.setOnClickListener { host.onChromeCastPressed(member) }
            row.addView(itemView)
            if (focusedMemberId != null && member.id == focusedMemberId) {
                focusTarget = itemView
            }
        }
        // Preserve focus position when a cold-fill refresh rebuilds the band
        // under a focused tile (A10): no focus theft, no jump to the first tile.
        if (hadRowFocus) {
            focusTarget?.let { lastCastTile = it }
            focusTarget?.requestFocus()
        }
        // The tiles are inflated HERE, long after the activity has themed its own
        // tree, so each one comes up on @drawable/picker_item_bg as the XML
        // resolved it: #141A24 / #1D2530 with the brass focus ring. The MPV
        // player runs its chrome pass in onCreate, before this chrome even
        // exists, and nothing re-walked the band afterwards - so a pure-black
        // theme left the actor chips navy (field, 2026-11-24). Re-walk the band
        // as it is built, which is the call pattern the walk's own docstring
        // prescribes for late-inflated content; a source switch or a Next Up
        // repaint rebuilds the band through here and stays themed with it.
        //
        // Scoped to the row (a handful of tiles) rather than the whole overlay,
        // and a no-op on the default palette, where nothing has moved to re-tint.
        // The Exo engine's chrome pass happens after its first bind, so its
        // result is unchanged; this is the same themed tile, reached here.
        retintPlayerChrome(row, row.context)
    }

    private fun LinearLayout.inflateCastTile(): View =
        android.view.LayoutInflater.from(context)
            .inflate(R.layout.cast_member_item, this, false)

    /**
     * The wall clock + "Ends at" estimate, from the playhead and the device clock.
     *
     * The estimate needs a DURATION to exist, and live TV has none:
     * [PlayerChromeHost.chromeDurationMs] answers 0 when the engine's duration is
     * unset. The math below then worked out to zero remaining and printed the
     * current clock time back - "Ends at 9:41 PM" at 9:41 PM, as if the
     * channel's programme ended that instant. The seek bar already reads
     * `durationMs <= 0` as "no duration", and this is that same rule: the line
     * is hidden instead of being filled with a guess. It also covers a VOD whose
     * duration has not loaded yet; a VOD with a known duration is unchanged.
     *
     * The sleep suffix stays VISIBLE either way - it moves onto the clock line,
     * where it already reads beside the estimate. Otherwise the timer would
     * vanish exactly on the channels where the estimate is hidden, and the live
     * programme block already carries the programme's own end, so nothing is
     * lost by dropping the estimate there.
     */
    private fun refreshClock(positionMs: Long, durationMs: Long) {
        val clockView = clock ?: return
        val endsView = endsAt ?: return
        val use24Hour = AppPreferences.getUse24HourClock(root.context)
        val formatter = if (use24Hour) dayClock24Format else dayClock12Format
        val endsFormatter = if (use24Hour) clock24Format else clock12Format
        val suffix = playerSleepSuffix(root.context)
        if (durationMs <= 0L) {
            clockView.text = DateFormats.now(formatter) + suffix
            endsView.visibility = View.GONE
            return
        }
        clockView.text = DateFormats.now(formatter)
        endsView.visibility = View.VISIBLE
        val endsAtWallMs = endsAtEstimator.estimate(
            nowMs = System.currentTimeMillis(),
            positionMs = positionMs,
            durationMs = durationMs,
            playing = host.chromeIsPlaying(),
            speed = host.chromePlaybackSpeed()
        ) ?: return
        val endsAtTime = DateFormats.time(endsAtWallMs, endsFormatter)
        endsView.text = endsView.context.getString(
            R.string.player_ends_at_clock,
            endsAtTime,
            suffix
        )
    }

    companion object {
        /**
         * How long the bar stays up without input before it hides itself. Both
         * activities used the same six seconds; this is the one place it is
         * written now.
         */
        const val AUTO_HIDE_MS = 6_000L

        /** D3: how long the auto-skip notice with Undo stays up. */
        const val SKIP_NOTICE_MS = 5_000L
        internal const val PANEL_STILL_VIEWER_TAG = "kbstream.panelStillViewer"

        /** The bar's own resolution; the existing bars used the same 1000. */
        private const val SEEKBAR_MAX = 1000

        /** Batch D: focused-person fetch settles after this much stable focus. */
        private const val PANEL_PERSON_DEBOUNCE_MS = 350L


    }
}

/**
 * An armed sleep timer, on the bar beside the clock and the "Ends at" estimate.
 *
 * The countdown used to exist only inside the Settings panel's Sleep row, so a
 * viewer who armed "20 minutes" had no way to see it running - and no way to
 * tell a timer that was about to stop playback from one that had never been
 * armed. It rides the bar's own per-second clock but has no clock of its own:
 * it reads the shared [SleepTimer] state.
 *
 * Top level rather than a member because BOTH writers of the bar's clock text
 * need it: [PlayerChrome.refreshClock] and `NativePlayerActivity.updateClock`
 * paint the same two views, and whichever runs last must not drop the suffix.
 * It also has to survive the estimate being hidden (no duration to count from),
 * which is why the clock line carries it too.
 */
/**
 * G6: any pause, seek, panel or remote/touch interaction resets the binge
 * still-there watchdog, so the prompt only fires after genuinely idle
 * auto-advances and never over a viewer who is actively using the player.
 */
/**
 * G2: phone touch targets reach 48dp without moving the TV geometry gate.
 * TV keeps its compact layout, since its remote uses the focus chain.
 */
/**
 * G1: the one calculation for the "Ends at" clock.
 *
 * It accounts for playback speed (remaining time / speed) and freezes while
 * paused: the estimate is anchored at pause time and only re-anchored when the
 * position, duration, speed or play state changes. While playing it advances
 * from the current tick, as before.
 */
internal class EndsAtEstimator {
    private var frozenWallMs: Long? = null
    private var lastPositionMs = -1L
    private var lastDurationMs = -1L
    private var lastSpeed = 0f
    private var lastPlaying = true

    fun estimate(
        nowMs: Long,
        positionMs: Long,
        durationMs: Long,
        playing: Boolean,
        speed: Float
    ): Long? {
        if (durationMs <= 0L) {
            frozenWallMs = null
            lastPositionMs = -1L
            lastDurationMs = -1L
            lastSpeed = 0f
            lastPlaying = playing
            return null
        }
        val effectiveSpeed = if (speed > 0f) speed else 1f
        val remainingWallMs =
            ((durationMs - positionMs).coerceAtLeast(0L) / effectiveSpeed).toLong()
        val changed = positionMs != lastPositionMs ||
            durationMs != lastDurationMs ||
            kotlin.math.abs(effectiveSpeed - lastSpeed) > 0.001f
        val wallMs = if (!playing && !lastPlaying && !changed) {
            frozenWallMs ?: (nowMs + remainingWallMs)
        } else {
            nowMs + remainingWallMs
        }
        frozenWallMs = if (playing) null else wallMs
        lastPositionMs = positionMs
        lastDurationMs = durationMs
        lastSpeed = effectiveSpeed
        lastPlaying = playing
        return wallMs
    }
}

internal fun ensurePhoneTouchTarget(view: TextView, center: Boolean = true) {
    if (FormFactor.isTv) return
    val px = (48f * view.resources.displayMetrics.density + 0.5f).toInt()
    if (view.minimumHeight < px) view.minimumHeight = px
    if (view.minimumWidth < px) view.minimumWidth = px
    if (center) view.gravity = Gravity.CENTER
}

internal fun noteStillThereInteraction(context: Context) {
    if (AppPreferences.getConsecutiveAutoplays(context) != 0) {
        AppPreferences.resetConsecutiveAutoplays(context)
    }
}

/** F7: INFO overlay chapter line, behind the existing INFO button. */
internal fun infoChapterLine(
    context: Context,
    positionMs: Long,
    marks: List<ChapterMark>,
    kids: Boolean,
    spoilerFree: Boolean
): String? {
    if (marks.isEmpty()) return null
    val index = marks.indexOfLast { it.timeMs <= positionMs }
    if (index < 0) return null
    val mark = marks.getOrNull(index) ?: return null
    val raw = mark.title?.trim().orEmpty()
    val title = displayChapterTitle(context, raw, index, kids, spoilerFree)
    return if (raw.isEmpty() || kids || spoilerFree) {
        title
    } else {
        context.getString(R.string.player_chapter_1_value, title)
    }
}

/** E2: wrong-timing confirm, with the AniSkip downvote disclosure when a vote is sent. */
internal fun wrongTimingConfirmMessage(context: Context, stamp: IntroDbStamp): String {
    val base = context.getString(
        R.string.player_wrong_timing_confirm_message,
        stamp.type.segmentNoun(context)
    )
    return if (stamp.source == IntroDbSource.AniSkip && !stamp.skipId.isNullOrBlank()) {
        base + "\n\n" + context.getString(R.string.player_wrong_timing_confirm_aniskip)
    } else {
        base
    }
}

/** E6: TalkBack announces the prompt's kind and target time. */
internal fun skipPromptAnnouncement(
    context: Context,
    type: IntroDbMarkerType,
    targetMs: Long?
): String {
    val target = formatMillis((targetMs ?: 0L).coerceAtLeast(0L))
    return context.getString(
        R.string.player_skip_prompt_announcement,
        type.segmentNoun(context),
        target
    )
}

/** E6: chapter rows announce number, title and position. */
internal fun chapterRowAnnouncement(
    context: Context,
    titleText: String?,
    index: Int,
    kids: Boolean,
    spoilerFree: Boolean,
    clock: String
): String {
    val raw = titleText?.trim().orEmpty()
    return if (raw.isEmpty() || kids || spoilerFree) {
        context.getString(R.string.player_chapter_row_untitled, index + 1, clock)
    } else {
        context.getString(
            R.string.player_chapter_row_announcement,
            index + 1,
            raw,
            clock
        )
    }
}

/** D3: reuse existing strings for the auto-skip notice: "Skipped the intro • UNDO". */
internal fun skipNoticeLabel(context: Context, type: IntroDbMarkerType): String {
    val noun = context.getString(
        when (type) {
            IntroDbMarkerType.Intro -> R.string.player_external_skip_intro_the_intro
            IntroDbMarkerType.Recap -> R.string.player_external_skip_intro_the_recap
            IntroDbMarkerType.Outro -> R.string.player_external_skip_intro_the_outro
            IntroDbMarkerType.Credits -> R.string.player_external_skip_intro_the_credits
            else -> R.string.player_external_skip_intro_the_segment
        }
    )
    return context.getString(
        R.string.player_external_skipped,
        noun,
        context.getString(R.string.app_undo)
    )
}

/** Localized label for an ASPECT_MODES index. */
internal fun aspectModeLabel(context: Context, index: Int): String = context.getString(
    when (index) {
        0 -> R.string.player_aspect_fit
        1 -> R.string.player_aspect_zoom
        2 -> R.string.player_aspect_fill
        3 -> R.string.player_aspect_16_9
        else -> R.string.player_aspect_4_3
    }
)

internal fun playerSleepSuffix(context: Context): String {
    val sleep = SleepTimer.state.value
    if (!sleep.isArmed) return ""
    // An end-of-item timer has no deadline to count down: it fires when the
    // episode does, so the bar names the moment rather than a number.
    if (sleep.stopsAtEndOfItem) {
        return context.getString(R.string.player_clock_sleep_at_end)
    }
    val remaining = sleep.deadlineMs?.minus(System.currentTimeMillis())
    if (remaining != null) {
        return context.getString(
            R.string.player_clock_sleep_in,
            sleepCountdownText(context, remaining)
        )
    }
    return if (sleep.label.isNotBlank()) {
        context.getString(R.string.player_clock_sleep_label, sleep.label)
    } else {
        context.getString(R.string.player_clock_sleep_on)
    }
}

/**
 * Cast band / crew tile root. A ViewGroup normally checks its own key listener
 * only when it is focused and laid out; this tile checks it first so a direct
 * key event still reaches the panel entry and Back handling.
 */
class CastTileLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    private var keyListener: View.OnKeyListener? = null

    override fun setOnKeyListener(l: View.OnKeyListener?) {
        keyListener = l
        super.setOnKeyListener(l)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val listener = keyListener
        if (listener != null && isEnabled && listener.onKey(this, event.keyCode, event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
