package com.kennyb1201.kbstream.ui.player

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import coil3.load
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.addon.AddonUrlPolicy
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.data.addon.SubtitleEntry
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.ui.components.clipToPosterEdge
import com.kennyb1201.kbstream.ui.components.showPillToast
import com.kennyb1201.kbstream.ui.home.looksLikeRawMediaId
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import com.kennyb1201.kbstream.data.history.PlaybackHistoryWriter
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.reporting.PlaybackDeathMarker
import com.kennyb1201.kbstream.data.mal.MalWrites
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.player.EpisodeScheme
import com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
import com.kennyb1201.kbstream.data.player.LanguageMatch
import com.kennyb1201.kbstream.data.player.ExternalPlayer
import com.kennyb1201.kbstream.data.player.PlayedLinkCache
import com.kennyb1201.kbstream.data.player.PlayerPanelData
import com.kennyb1201.kbstream.data.player.PlayerTitlePrefs
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.tmdb.BYW_PICK_COUNT
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.displayRuntimeMinutes
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import dagger.hilt.android.AndroidEntryPoint
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The "External player" engine: the title plays in an installed video app, but
 * the session stays ours.
 *
 * WHY A WRAPPER AND NOT JUST AN INTENT
 *
 * Handing a URL to VLC or MX Player is one `startActivity`. Everything this app
 * does around playback is what makes that a feature rather than a regression:
 * the playhead has to reach Continue Watching, both trackers have to be
 * scrobbled, and the end of an episode has to raise the same Up Next card and
 * "Because you watched" row the other two engines raise. None of that can be
 * drawn over another app, so it happens here, on the way back.
 *
 * MEASURED, NOT OBSERVED
 *
 * We cannot see another process's playhead, so the position is estimated from
 * the wall clock (the time between handing the stream over and coming back),
 * seeded by the resume point the session started at. That estimate is refined
 * when the player reports one: MX Player and VLC both answer a
 * `startActivityForResult` with `position` / `duration` extras, which is what
 * the `return_result` extra asks for. The estimate is a floor either way - a
 * viewer who paused for ten minutes gets a position that is too far ahead -
 * which is the honest cost of playing outside the app.
 *
 * WHAT STILL WORKS
 *
 *  - Continue Watching / watch history, written with the SAME history id and
 *    canonical parent id the other engines use, so one title has one card.
 *  - Simkl + MDBList scrobbling (start on hand-off, stop on return).
 *  - The Up Next card and the because-you-watched row, raised on return.
 *  - The next-episode handoff, over the same [NextEpisodeResult] contract the
 *    other two engines use - so autoplay keeps working and keeps using
 *    whichever engine is configured.
 *
 * WHAT DOES NOT
 *
 *  - The in-player panel (sources, tracks, subtitle styling, DV layers) belongs
 *    to the engine that owns the video, and that engine is no longer ours.
 *  - The in-player rate door is excluded by name: this activity builds no
 *    PlayerChrome and cannot inject a panel into the third-party player.
 *    Local ratings stay available on the title's Detail/Home surfaces.
 *  - Custom request headers travel as a best-effort extra that many players
 *    ignore, and DRM streams cannot be handed to another app at all. Both are
 *    reported rather than silently failed.
 */
@AndroidEntryPoint
class ExternalPlayerActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(
            com.kennyb1201.kbstream.data.settings.AppLanguage.localizedContext(newBase)
        )
    }

    // ── The graph's singletons ───────────────────────────────────────────────
    //
    // Spec 2026-11-22, item 3. An activity has no view model to hoist these
    // into, so it is an injection point of its own: the fields below are the
    // same instances every other screen is handed, and no call site here
    // constructs a repository any more. Hilt fills them in before onCreate's
    // body runs, so nothing reads one before it is set.
    @Inject lateinit var tmdbRepository: TmdbRepository
    @Inject lateinit var traktRepository: TraktRepository
    @Inject lateinit var simklRepository: SimklRepository
    @Inject lateinit var bingecatRepository: BingeCatRepository

    // The subtitle graph (spec 2026-11-29): the same singletons the in-app
    // engines read addon offers from, so this engine resolves the track the
    // viewer would have been watching in-app - not a second copy of the rules.
    @Inject lateinit var addonManager: AddonManager
    @Inject lateinit var addonRepository: AddonRepository

    // ── Session: the same fields every engine carries ────────────────────────

    private var currentUrl = ""
    /** Non-null when this session is a DOWNLOAD; External cannot read its cache. */
    private var downloadId: String? = null
    private var sourceOrigin = com.kennyb1201.kbstream.data.player.AudioLanguageGuard.MANUAL
    private var parentId = ""
    private var parentType = ""
    private var panelData: PlayerPanelData = PlayerPanelData()
    private var currentSourceLabel: String? = null

    /**
     * The profile this playback session belongs to, pinned at launch and
     * carried in the launch intent (see [PlaybackHistoryWriter]). Read from
     * the launch intent rather than the active profile so that switching
     * profiles during playback cannot make this session file its progress
     * into the other profile's Continue Watching.
     */
    private var sessionProfileId: String? = null
    private var season: Int? = null
    private var episode: Int? = null
    private var episodeStreamId: String? = null
    private var itemName = ""
    private var episodeTitle: String? = null
    private var itemPoster: String? = null
    private var backdropUrl: String? = null
    private var overview: String? = null
    private var totalEpisodesInSeason: Int? = null
    private var runtimeMinutes: Int? = null

    /**
     * The whole ranked source list this session was launched with, and the
     * add-on behind each row (see the `sources_json` / `source_addons` extras).
     *
     * External used to read neither: a session that fell back into the app lost
     * its source list and its session context entirely (spec C26), and this
     * engine could not name the provider it was continuing a binge with.
     */
    private var sources: List<Stream> = emptyList()
    private var sourceAddons: List<String?> = emptyList()

    /** The raw payloads, forwarded verbatim by [playInApp]. */
    private var sourcesJsonRaw: String? = null
    private var sourceAddonsJsonRaw: String? = null

    /** The binge identity of the row that is playing: what an advance continues. */
    private var currentBingeGroup: String? = null
    private var currentAddonName: String? = null

    /** The next episode's synopsis, when its TMDB row answered (handoff context). */
    private var pendingNextOverview: String? = null

    /** Random mode: the player chains into random aired episodes, not the next one. */
    private var randomEpisodes = false

    /*
     * One file is not one TMDB episode (see EpisodeScheme).
     *
     * This engine has a persisted scheme and nothing more: the stream plays in
     * another app, so there is no duration to DETECT from - the runtime this
     * session knows is the episode's own TMDB runtime, not the file's, and
     * comparing one against itself would answer 1:1 every time. The scheme the
     * in-app engines detected for this show still applies, which is what keeps a
     * binge that reaches this engine stepping the file cursor correctly; a show
     * only ever played here keeps today's one-file-one-episode behavior.
     */
    private var bingeScheme: EpisodeScheme = EpisodeScheme.ONE_TO_ONE
    private var schemeStoreKey: String? = null
    private var historyParentIdOverride: String? = null
    private var streamHeaders: Map<String, String> = emptyMap()
    private var drmLicenseUrl: String? = null
    private var startPositionMs = 0L

    /**
     * The launch asked for the beginning (Home's long-press "Play from
     * Beginning"). The flag travels with the position it zeroes, because it is
     * the one thing that must also stop the watch-history resume (see
     * PlaybackResume).
     */
    private var startFromBeginning = false
    private var historyId = ""

    /**
     * The played-link cache key this session's URL came from, or null when the
     * source was resolved fresh. Only a cached link is worth forgetting.
     */
    private var playedLinkKey: String? = null

    /**
     * Set once this session has retired its cached link, so a retry loop
     * forgets at most once. See [invalidateCachedLink].
     */
    private var linkCacheInvalidated = false

    private var canonicalParent: String? = null
    private var resolvedTmdbId: Int? = null

    /** True for a live channel: no runtime, no progress, no end to chain from. */
    private var isLiveChannel = false

    // ── Progress: measured, then refined by whatever the player reports ──────

    private var positionMs = 0L

    /**
     * This hand-off's durable death marker (see [PlaybackDeathMarker]).
     *
     * Recorded even though this engine spends the film backgrounded: the marker
     * that survives to the next launch is the only way to tell a session the
     * system killed from one that simply ended, and the stage it carries is what
     * keeps the background reclaim out of the crash feed.
     */
    private var playbackDeathToken: String? = null
    private var durationMs = 0L

    /** When the stream was handed over, or 0 before the hand-off. */
    private var handoffAtMs = 0L

    /**
     * The subtitle URI this hand-off granted another app, and to which package
     * (spec 2026-11-29). Revoked when the viewer comes back, and on destroy as
     * a backstop: a grant left behind is a standing read on the subtitle cache
     * for an app the viewer may have opened once.
     */
    private var grantedSubtitleUri: Uri? = null
    private var grantedSubtitlePackage: String? = null

    /**
     * True once the external app has actually taken the foreground from us,
     * which is what tells a RETURN apart from the resume that happens a moment
     * after the launch - see [onResume].
     */
    private var leftForHandoff = false

    /**
     * True while the refused-stream card is up. That card is an answer the
     * viewer is looking at, not a session to conclude, so a resume must leave
     * it alone.
     */
    private var refused = false

    /** True once the viewer has seen the end-of-episode panels for this session. */
    private var endPanelsShown = false

    /** True once this session has concluded (panels up, or on its way out). */
    private var concluded = false

    private var scrobbleStarted = false

    /**
     * True once a COMPLETED row for this session has been written to watch
     * history, and never cleared again for the life of the activity.
     *
     * The measured clock can conclude an episode without the external player
     * ever reporting its end, and the saves that follow ([exitPlayer], the
     * destroy-time save) would otherwise re-decide the verdict from the
     * measured position and put a resume point back over the completion. Once
     * a completion is filed the episode is done for this session, whatever the
     * measured position says afterwards - the same sticky fact the other two
     * engines keep (see [MpvPlayerActivity.completionFiled]).
     */
    private var completionFiled = false
    private var trackersMarkedWatched = false
    private var switchStarted = false

    /** A5: next-episode chaining keeps the sleep timer; leaving clears it. */
    private var nextEpisodeHandoffStarted = false

    // ── Views ───────────────────────────────────────────────────────────────

    private var handoffCard: LinearLayout? = null
    private var handoffPlayer: TextView? = null
    private var handoffTitle: TextView? = null
    private var handoffHint: TextView? = null

    private var errorCard: LinearLayout? = null
    private var errorText: TextView? = null
    private var errorHint: TextView? = null
    private var errorRetry: TextView? = null
    private var errorSwitch: TextView? = null

    private var scrim: View? = null

    private var nextUpPanel: LinearLayout? = null
    private var nextUpThumb: ImageView? = null
    private var nextUpShowTitle: TextView? = null
    private var nextUpEpisodeLabel: TextView? = null
    private var nextUpEpisodeTitle: TextView? = null
    private var nextUpCountdown: TextView? = null
    private var btnNextPlay: TextView? = null
    private var btnNextDismiss: TextView? = null

    private var bywPanel: LinearLayout? = null
    private var bywTitle: TextView? = null
    private var bywRow: LinearLayout? = null
    private var bywUi: BecauseYouWatchedUi? = null
    private var bywDismissed = false

    private var pendingNextSeason: Int? = null
    private var pendingNextEpisode: Int? = null
    private var pendingNextEpisodeName: String? = null
    private var nextUpCountdownRemaining = 0
    private var nextUpCountdownHeld = false

    private val nextUpCountdownHandler = Handler(Looper.getMainLooper())
    private val nextUpCountdownRunnable = object : Runnable {
        override fun run() {
            // The sleep timer is honored HERE too (spec 2026-11-29, F1): this
            // countdown is the external engine's one automatic handoff, so it is
            // where an "end of episode" timer has to stop the chain. Re-read on
            // every tick, so a timer armed after the card appeared is honored
            // right up to the last second - the same block, in the same words,
            // as the two in-app engines. Both returns come BEFORE the
            // still-there count below: a held or fired countdown is not an
            // unattended advance, and counting it as one would drift the binge
            // watchdog up overnight.
            if (sleepTimerBlocksAutoAdvance(SleepTimer.state.value)) {
                nextUpCountdownHeld = false
                nextUpCountdownRemaining = 0
                nextUpCountdown?.text = getString(R.string.player_stopping_here_sleep_timer)
                return
            }
            // A MINUTES deadline (or an end-of-program one) deliberately does not
            // block a handoff - it is enforced by its own wall clock instead, and
            // this tick is the only place inside the five-second window that can
            // see it fire.
            val sleepState = SleepTimer.state.value
            if (sleepState.isArmed && !sleepState.stopsAtEndOfItem) {
                val remaining = (sleepState.deadlineMs ?: Long.MAX_VALUE) -
                    System.currentTimeMillis()
                if (remaining <= 0L) {
                    exitForSleepTimer()
                    return
                }
            }
            nextUpCountdownRemaining--
            if (nextUpCountdownRemaining <= 0) {
                // Unattended advance: count it for the "Are you still there?"
                // binge watchdog, exactly like the other two engines.
                if (AppPreferences.getStillTherePrompt(this@ExternalPlayerActivity)) {
                    val count =
                        AppPreferences.getConsecutiveAutoplays(this@ExternalPlayerActivity) + 1
                    AppPreferences.setConsecutiveAutoplays(this@ExternalPlayerActivity, count)
                }
                advanceToPendingNext(fromCountdown = true)
                return
            }
            nextUpCountdown?.text = getString(R.string.player_playing_next_in_1_value, nextUpCountdownRemaining.toString())
            nextUpCountdownHandler.postDelayed(this, 1_000L)
        }
    }

    /**
     * Result of the hand-off. Started FOR RESULT so the viewer coming back from
     * the external app lands here - the whole point of the wrapper - and so a
     * player that reports its playhead can have that answer taken seriously.
     */
    private val handoffLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        onHandoffReturned(result.resultCode, result.data)
    }

    /**
     * Result of a manual fall-out back to the in-app player (the refused-stream
     * card). Mirrors MpvPlayerActivity's switch launcher: whatever the in-app
     * engine decides is forwarded to whoever started us, so "next episode" and
     * the watch-history handoff behind it keep working across the switch.
     */
    private val inAppLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (!isFinishing && !isDestroyed) {
            setResult(result.resultCode, result.data)
            finish()
        }
    }

    // ── Lifecycle ───────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        // A phone asks for landscape before the window exists - a title plays
        // sideways even though browsing follows the device; on TV this returns
        // without touching the activity (see FormFactor). The request is
        // released in onDestroy, so Home comes back in the viewer's hand.
        com.kennyb1201.kbstream.FormFactor.applyPlaybackOrientation(this)
        super.onCreate(savedInstanceState)
        PlayerEdgeToEdge.apply(this)

        // The window behind this hand-off card: the theme's static
        // colorBackground cannot follow the AMOLED toggle, so an AMOLED install
        // showed the ordinary #0A0E14 void behind it.
        applyPlayerWindowTone(this)

        // .... and a kids profile does not get this engine at all (audit C8):
        // the locks are enforced from the app's own player Activities, so a
        // title handed to another app plays on with bedtime and the daily
        // budget suspended. [PlayerEngine.selected] coerces the stored pref, so
        // reaching here with a kids profile active means a stale hand-off; end
        // it here rather than let it through.
        if (!com.kennyb1201.kbstream.data.player.PlayerEngine.externalAllowedForProfile()) {
            finish()
            return
        }

        // Kids Mode: end the hand-off the moment a daily limit or bedtime
        // lands rather than leaving this picker up behind it. Once the chosen
        // app is on top this Activity stops too, so - like watching in any
        // other app - the time is not counted while it plays.
        com.kennyb1201.kbstream.data.sync.KidsTimeGuard.enforceLock(this)

        setContentView(R.layout.activity_external_player)

        readIntent()
        bindViews()
        // This engine's panels, buttons and pills are the same XML chrome the
        // other two engines wear, and it resolved @color/kb_accent,
        // @color/kb_surface and @color/kb_surface_raised at inflation - so a
        // custom global accent and the AMOLED / pure-black toggles both have to
        // be re-applied over the whole tree.
        retintPlayerChrome(findViewById(android.R.id.content), this)
        // A downloaded session cannot be handed to another app: the bytes live
        // in Media3's download cache. Refuse BEFORE scheme/history/network setup,
        // offering the in-app Exo playback from the download instead.
        if (downloadId != null) {
            refuseDownloadedSession()
            return
        }
        // The scheme a previous session detected for this show, if any. The
        // session's own episode id answers it here, since the season listing
        // files every episode id - and the scheme it reads - under that root
        // (see PlaybackHistoryIds.schemeStoreKey); a session with no episode id
        // and a tmdb-only parent is re-keyed from tmdbId() on the first suspend
        // path that needs the scheme (see loadBingeScheme).
        schemeStoreKey = PlaybackHistoryIds.schemeStoreKey(parentId, episodeStreamId)
        bingeScheme = EpisodeSchemeStore.get(this, schemeStoreKey)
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
        // The session-identity line the two in-app engines write (spec C12/D6).
        // It matters MORE here: this engine's fields are the only description of
        // an episode another app is playing, and the id it files under is the
        // only comparison a "wrong episode was marked" report can be checked
        // against. Same line, same inputs, including the corrected episode.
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
        // C2: an external player bypasses both Night Mode and visual night.
        com.kennyb1201.kbstream.data.reporting.NightModeTrace.note(
            NightModeRules.audioProofLine(
                engine = NightModeRules.Engine.EXTERNAL,
                enabled = AppPreferences.getAudioNightMode(this),
                strength = NightStrength.fromStored(AppPreferences.getAudioNightStrength(this)),
                external = true
            )
        )
        // Armed before the hand-off is attempted, so a death while another app
        // starts is still attributable to this episode. See PlaybackDeathMarker.
        playbackDeathToken = PlaybackDeathMarker.arm(
            this,
            PlaybackDeathMarker.ENGINE_EXTERNAL,
            itemName,
            season,
            episode,
            currentUrl
        )
        setupBecauseYouWatched()
        setupEndOfEpisodeHandlers()

        // Live TV has no runtime and nothing to chain into, so it is played and
        // left at that: no history row, no scrobbble, no panels.
        val catchUpSession = intent?.getBooleanExtra(PlaybackContentKind.EXTRA_CATCH_UP, false) == true
        isLiveChannel = PlaybackContentKind.isLive(parentType, catchUpSession)

        if (currentUrl.isBlank()) {
            showRefused(
                getString(R.string.player_nothing_to_play),
                getString(R.string.player_nothing_to_play_body)
            )
            return
        }

        if (drmLicenseUrl != null) {
            // A DRM session's keys are ours; another app cannot be handed them.
            showRefused(
                getString(R.string.player_drm_blocked_title),
                getString(R.string.player_drm_blocked_body)
            )
            return
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                // BACK is always "I am done with this title": it saves the
                // measured position, stops the scrobble and leaves. The two
                // end-of-episode panels have their own buttons, so there is no
                // card for a press here to dismiss.
                override fun handleOnBackPressed() = exitPlayer()
            }
        )

        startHandoff()
    }

    /**
     * Records that the hand-off really left: from here the external app is in
     * front of us, so the next resume is a return.
     */
    override fun onPause() {
        super.onPause()
        if (handoffAtMs > 0L && !concluded && !refused) leftForHandoff = true
    }

    /**
     * Safety net for the case the result callback never runs: the viewer left
     * our app entirely while the external player was up (Recents, HOME, our
     * process trimmed). Returning then still lands here, so the session is
     * concluded from the measured position instead of leaving the hand-off card
     * on screen.
     *
     * Only a return counts. The resume that follows the launch itself is not
     * one - the other app has not been up yet - and concluding there would end
     * the session before anything had played.
     */
    override fun onStart() {
        super.onStart()
        // F2 parity: external sessions still claim PlaybackPresence so resume
        // recovery does not see a finished session while this engine is alive.
        com.kennyb1201.kbstream.data.update.PlaybackPresence.enter()
        // A5: a sleep timer belongs to the session/profile that armed it.
        SleepTimer.clearIfProfileChanged(
            com.kennyb1201.kbstream.data.sync.ProfileStorage
                .activeProfileId(applicationContext).orEmpty()
        )
    }

    override fun onResume() {
        super.onResume()
        if (!leftForHandoff) return
        if (handoffAtMs == 0L || concluded || refused) return
        // A return that arrives with no result at all (back from the external
        // app after it was killed, say): conclude from the clock.
        lifecycleScope.launch {
            concludeFromMeasurement(reportedPosition = null, reportedDuration = null)
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        noteStillThereInteraction(this)
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        noteStillThereInteraction(this)
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        com.kennyb1201.kbstream.data.update.PlaybackPresence.exit()
        // This engine is backgrounded for the whole of the film (another app is
        // in front), so the stage is what keeps an ordinary reclaim out of the
        // crash feed. See PlaybackDeathMarker.
        playbackDeathToken?.let {
            PlaybackDeathMarker.noteStage(
                this,
                it,
                PlaybackDeathMarker.STAGE_BACKGROUND,
                positionMs
            )
        }
        if (concluded) return
        // Leaving for any other reason (the external app coming to the front,
        // mostly) must not throw the measured position away - it is the only
        // record of where the viewer is.
        rememberMeasuredPosition()
    }

    override fun onDestroy() {
        // Back to browsing, in whatever orientation the phone is now held.
        // Released before the superclass tears the window down, while the
        // activity can still take the request.
        com.kennyb1201.kbstream.FormFactor.releasePlaybackOrientation(this)
        // Backstop: a hand-off that never returned (the viewer went elsewhere
        // from the external app) must not leave its read grant behind.
        revokeSubtitleGrant()
        super.onDestroy()
        // A destroyed activity is a finished session, so the marker goes with it
        // (token-guarded: a successor that already armed is left alone).
        playbackDeathToken?.let { PlaybackDeathMarker.clear(this, it) }
        nextUpCountdownHandler.removeCallbacksAndMessages(null)
        // A5: leaving the player clears its sleep timer; engine switches and
        // the next-episode chain are the same session and keep it.
        if (!switchStarted && !nextEpisodeHandoffStarted) {
            SleepTimer.cancel()
        }
        if (!concluded && !isLiveChannel && positionMs > 0L) {
            saveProgress(forceCompleted = false)
        }
    }

    // ── Intent ──────────────────────────────────────────────────────────────

    /**
     * Reads the same extras the other two engines read, so a handoff between
     * engines carries the whole session rather than just a URL.
     */
    private fun readIntent() {
        val intent = intent ?: return
        currentUrl = intent.getStringExtra("stream_url").orEmpty()
        downloadId = intent.getStringExtra(DownloadsManager.EXTRA_DOWNLOAD_ID)
            ?.takeIf { it.isNotBlank() }
        sourceOrigin = com.kennyb1201.kbstream.data.player.AudioLanguageGuard.originOf(
            intent.getStringExtra("source_origin")
        )
        parentId = intent.getStringExtra("parent_id").orEmpty()
        parentType = intent.getStringExtra("parent_type").orEmpty()
        panelData = PlayerPanelData.parse(intent.playerPayload(this, "panel_json")) ?: PlayerPanelData()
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
        backdropUrl = intent.getStringExtra("backdrop_url")
        overview = intent.getStringExtra("item_overview")
        totalEpisodesInSeason =
            intent.getIntExtra("total_episodes_in_season", -1).takeIf { it > 0 }
        runtimeMinutes = intent.getIntExtra("runtime_minutes", -1).takeIf { it > 0 }
        historyParentIdOverride = intent.getStringExtra("history_parent_id")
        drmLicenseUrl = intent.getStringExtra("drm_license_url")
        // Only non-null when MainActivity reused a cached debrid link, which is
        // exactly the case a failed hand-off has to retire.
        playedLinkKey = intent.getStringExtra("played_link_key")
        streamHeaders = parseHeaderExtras(intent.getStringExtra("stream_headers").orEmpty())
        // Kept beside the position it zeroes: the flag is also what stops the
        // watch-history resume (see PlaybackResume), because a title asked for
        // from the beginning has no saved position to fall back to.
        startFromBeginning = intent.getBooleanExtra("from_beginning", false)
        startPositionMs = if (startFromBeginning) {
            0L
        } else {
            intent.getLongExtra("start_position_ms", 0L).coerceAtLeast(0L)
        }
        positionMs = startPositionMs
        // The source list and its session context (spec C26/C6): a hand-off
        // clones the original launch, so these arrive here exactly as they would
        // have at the in-app engines. Reading them is what lets an advance name
        // the provider this binge is continuing with, and what keeps
        // [playInApp]'s fallback session whole.
        // Through playerPayload: an oversized payload arrives spooled beside
        // the intent rather than on it (ANDROID-12).
        sourcesJsonRaw = intent.playerPayload(this, "sources_json")
        sourceAddonsJsonRaw = intent.playerPayload(this, "source_addons")
        val parsedSources = parseSourcesJson(sourcesJsonRaw, sourceAddonsJsonRaw)
        sources = parsedSources.withCurrentSource(Stream(url = currentUrl))
        sourceAddons = addonsFor(sources)
        val playingIndex = sources.indexOfFirst { it.url == currentUrl }
        currentBingeGroup = sources.getOrNull(playingIndex)?.bingeGroup
        currentSourceLabel = sources.getOrNull(playingIndex)?.sourceLabel()
        currentAddonName = sourceAddons.getOrNull(playingIndex)?.takeIf { it.isNotBlank() }
        randomEpisodes = intent.getBooleanExtra("random_episodes", false)
    }

    private fun bindViews() {
        handoffCard = findViewById(R.id.ext_handoff)
        handoffPlayer = findViewById(R.id.ext_handoff_player)
        handoffTitle = findViewById(R.id.ext_handoff_title)
        handoffHint = findViewById(R.id.ext_handoff_hint)

        errorCard = findViewById(R.id.ext_error)
        errorText = findViewById(R.id.ext_error_text)
        errorHint = findViewById(R.id.ext_error_hint)
        errorRetry = findViewById(R.id.ext_error_retry)
        errorSwitch = findViewById(R.id.ext_error_switch)

        scrim = findViewById(R.id.ext_scrim)

        nextUpPanel = findViewById(R.id.ext_next_up_panel)
        nextUpThumb = findViewById(R.id.ext_next_up_thumb)
        nextUpShowTitle = findViewById(R.id.ext_next_up_show_title)
        nextUpEpisodeLabel = findViewById(R.id.ext_next_up_episode_label)
        nextUpEpisodeTitle = findViewById(R.id.ext_next_up_episode_title)
        nextUpCountdown = findViewById(R.id.ext_next_up_countdown)
        btnNextPlay = findViewById(R.id.ext_btn_next_play)
        btnNextDismiss = findViewById(R.id.ext_btn_next_dismiss)
        // G2: phone touch targets reach 48dp; TV keeps its compact geometry.
        listOfNotNull(errorRetry, errorSwitch, btnNextPlay, btnNextDismiss)
            .forEach { ensurePhoneTouchTarget(it) }

        bywPanel = findViewById(R.id.ext_byw_panel)
        bywTitle = findViewById(R.id.ext_byw_title)
        bywRow = findViewById(R.id.ext_byw_row)
    }

    // ── Hand-off ────────────────────────────────────────────────────────────

    /**
     * Brings the external app to the front with the stream.
     *
     * The target is the remembered app when it is still installed, else the
     * only installed one. With several installed and nothing chosen, the system
     * chooser picks - and because the position is measured from the clock, the
     * session still tracks correctly even though the chooser hands back an
     * opaque result.
     *
     * This is also where an intro is skipped, because it is the only place one
     * can be: once the stream is handed over, another app owns the playhead and
     * we cannot raise the SKIP button the in-app engines draw. With auto-skip on
     * (Settings > Interface) the resume point is moved past a segment the
     * session is about to run into.
     */
    private fun startHandoff() {
        if (!ExternalPlayer.isAvailable(this)) {
            showRefused(
                getString(R.string.player_no_external_player_title),
                getString(R.string.player_no_external_player_body)
            )
            return
        }

        // The remembered app, unless the viewer asked to be prompted (Settings
        // > Playback engine > Ask every time): the intent then carries no
        // package at all and the system's own chooser makes the choice.
        val prompt = ExternalPlayer.shouldPrompt(this)
        val target = if (prompt) null else ExternalPlayer.target(this)
        val playerName = target?.label
            ?: ExternalPlayer.rememberedLabel(this)
            ?: getString(R.string.player_external_generic_name)

        val skipSettings = AutoSkipRules.Settings(
            skipIntros = AppPreferences.getAutoSkipIntro(this),
            skipCredits = AppPreferences.getAutoSkipCredits(this),
            skipRecaps = AppPreferences.getAutoSkipRecap(this),
            skipOutros = AppPreferences.getAutoSkipOutro(this)
        )

        lifecycleScope.launch {
            // Nothing in this launch asked to resume, so ask the watch history
            // before the hand-off: this is the LAST place a resume can be
            // decided, because the position is handed to another app that
            // never asks us again (see PlaybackResume). A source picked from
            // the picker arrives with no position of its own, so without this
            // a manual pick on a title Continue Watching has progress on was
            // handed over from the beginning. A failed or empty read leaves
            // the launch as it was.
            if (
                PlaybackResume.mayResumeFromHistory(
                    startPositionMs = startPositionMs,
                    startFromBeginning = startFromBeginning,
                    historyId = historyId
                )
            ) {
                PlaybackResume.savedPositionMs(
                    context = this@ExternalPlayerActivity,
                    historyId = historyId,
                    parentId = parentId,
                    parentType = parentType,
                    season = season,
                    episode = episode,
                    episodeStreamId = episodeStreamId
                )?.let { saved ->
                    startPositionMs = saved
                    positionMs = saved
                }
            }
            if (isFinishing || isDestroyed) return@launch

            // The subtitle the in-app engine would have armed, resolved for the
            // hand-off (spec 2026-11-29, F1/F2/F5). Concurrent with the segment
            // lookup, so with auto-skip on it adds no serial latency; bounded, so
            // a slow subtitle can never hold the hand-off - timeout, a failed
            // discovery, a failed download and no match all hand over as they do
            // today, without a subtitle.
            val subtitle = async {
                withTimeoutOrNull(SUBTITLE_RESOLVE_TIMEOUT_MS) {
                    runCatchingCancellable { resolveHandoffSubtitle() }.getOrElse {
                        HandoffSubtitle.None("error")
                    }
                } ?: HandoffSubtitle.None("timeout")
            }

            // With both prefs off there is nothing a segment lookup could be used
            // for, so the stream is handed over at once and a box that never turned
            // auto-skip on never waits for it. The subtitle resolve still gets to
            // finish first - bounded by the same timeout - because the hand-off
            // card is already up and the wait reads as part of opening.
            if (isLiveChannel || parentId.isBlank() ||
                (!skipSettings.skipIntros && !skipSettings.skipCredits)
            ) {
                handOff(
                    prompt,
                    target,
                    playerName,
                    startPositionMs,
                    skipped = null,
                    subtitle = subtitle.await()
                )
                return@launch
            }

            showHandoffCard(prompt, playerName, skipped = null)
            // Bounded, and bounded generously enough for the chain: a lookup
            // that does not answer in time simply means the segment is not
            // skipped rather than the hand-off never happening.
            //
            // The duration and the title go with it (spec 2026-11-13): the
            // duration is what lets SkipDB shift a row onto this release instead
            // of reporting a timestamp from another one, and the title is the
            // only way to resolve an anime's MyAnimeList id. This engine is the
            // one that needs them most - it gets no second chance at a segment
            // once the other app owns the screen.
            //
            // The Anime Skip client id goes too: that leg cannot ask anything
            // without it, and a blank one simply stops the chain after AniSkip.
            val animeSkipClientId = AppPreferences.getAnimeSkipClientId(this@ExternalPlayerActivity)
            // G4: first pass uses the duration whenever it can be resolved
            // (launch runtime minutes first, TMDB fallback), so SkipDB is not
            // asked blind and a known intro is offered before hand-off.
            val lookupDurationMs = withTimeoutOrNull(SEGMENT_LOOKUP_TIMEOUT_MS) {
                ensureDurationMs()
            }?.takeIf { it > 0L } ?: durationMs.takeIf { it > 0L }
            val showTitle = itemName.takeIf { it.isNotBlank() }
            val identity = IntroDbIdentityResolver.resolve(
                context = this@ExternalPlayerActivity,
                parentId = parentId,
                season = season,
                episode = episode,
                durationMs = lookupDurationMs,
                episodeStreamId = episodeStreamId,
                resolvedTmdbId = resolvedTmdbId
            )
            val fetched = withTimeoutOrNull(SEGMENT_LOOKUP_TIMEOUT_MS) {
                runCatchingCancellable {
                    IntroDbLookup.load(
                        this@ExternalPlayerActivity,
                        identity,
                        showTitle,
                        animeSkipClientId
                    )
                }.getOrElse { emptyList() }
            }.orEmpty()
            if (isFinishing || isDestroyed) return@launch
            val hiddenSkipSegments = AppPreferences.getHiddenSkipSegments(this@ExternalPlayerActivity)
            val stamps = filterSuppressedIntroDbStamps(
                fetched, hiddenSkipSegments, parentId, season, episode
            )

            val skipped = AutoSkipRules.handoffSkipTarget(
                stamps,
                startPositionMs,
                skipSettings,
                durationMs
            )
            val seekTo = skipped?.let { AutoSkipRules.targetMs(it, stamps, durationMs) }
            if (skipped != null && seekTo != null) {
                // The measurement has to start from the skip, or the intro would
                // be reported as watched and the resume point written back
                // inside the segment that was just skipped.
                startPositionMs = seekTo
                positionMs = seekTo
            }
            handOff(
                prompt,
                target,
                playerName,
                startPositionMs,
                skipped?.type,
                subtitle.await()
            )
        }
    }

    /**
     * The hand-off card: which app is about to play what, and what BACK means.
     * [skipped] is the segment this hand-off is already starting past, if any.
     */
    private fun showHandoffCard(
        prompt: Boolean,
        playerName: String,
        skipped: IntroDbMarkerType?,
        subtitleDropped: Boolean = false
    ) {
        handoffPlayer?.text = playerName
        handoffTitle?.text = itemTitle()
        val base = if (prompt) {
            getString(R.string.player_external_pick_hint)
        } else {
            getString(R.string.player_external_back_hint, playerName)
        }
        val audioNote = getString(R.string.player_external_audio_note)
        val notes = buildList {
            add(audioNote)
            if (subtitleDropped) add(getString(R.string.player_external_scheme_note))
        }
        val withAudio = (listOf(base) + notes).joinToString(" \u2022 ")
        handoffHint?.text = skipped?.let {
            getString(R.string.player_external_skipped, it.skippedLabel(), withAudio)
        } ?: withAudio
        handoffCard?.visibility = View.VISIBLE
    }

    /**
     * Hands [seekMs] of the stream to [target] and starts the session.
     *
     * [subtitle] is what [resolveHandoffSubtitle] decided for this title (spec
     * 2026-11-29): the track the in-app engine would have armed, or the reason
     * there is none. A resolved track crosses as a FileProvider `content://`
     * URI with a read grant - never as the `file://` cache path, which the
     * recipient cannot read and which throws on the sender from API 24.
     */
    private fun handOff(
        prompt: Boolean,
        target: ExternalPlayer.Installed?,
        playerName: String,
        seekMs: Long,
        skipped: IntroDbMarkerType?,
        subtitle: HandoffSubtitle
    ) {
        val forwardsSubtitle = target?.scheme == null
        showHandoffCard(
            prompt,
            playerName,
            skipped,
            subtitleDropped = subtitle is HandoffSubtitle.Resolved && !forwardsSubtitle
        )
        // A fresh hand-off: nothing has left yet, and no card is up.
        leftForHandoff = false
        refused = false

        // Revoke whatever the previous hand-off granted before granting again.
        revokeSubtitleGrant()
        // A scheme-only hand-off (VidHub) has no subtitle field, so nothing is
        // shared and no read grant is handed out for a URI it will never get.
        val forwarded =
            if (forwardsSubtitle) {
                (subtitle as? HandoffSubtitle.Resolved)?.let { resolved ->
                    shareSubtitle(resolved, target)
                }
            } else {
                null
            }
        val outcome =
            when {
                !forwardsSubtitle -> HandoffSubtitle.None("scheme-player")
                // The file resolved but could not be published: report the honest
                // reason rather than claiming a track the player never got.
                subtitle is HandoffSubtitle.Resolved && forwarded == null ->
                    HandoffSubtitle.None("download-failed")
                else -> subtitle
            }

        val launch = ExternalPlayer.launchIntent(
            url = currentUrl,
            title = itemTitle(),
            positionMs = seekMs,
            target = target,
            headers = streamHeaders,
            subtitleUri = forwarded?.uri,
            subtitleLabel = forwarded?.label,
            subtitleFileName = forwarded?.fileName
        ).apply {
            // CATEGORY_DEFAULT is what startActivity resolves an implicit intent
            // against, and the EXTERNAL engine writes it explicitly so a player
            // registered without it is still reachable - but only for a plain
            // VIEW hand-off. A scheme-only player (VidHub) was discovered by a
            // category-free query and is launched the same way; adding a
            // category here could turn a resolvable request into an
            // ActivityNotFoundException.
            if (target?.scheme == null) addCategory(Intent.CATEGORY_DEFAULT)
            // "Ask every time": there is no package to grant to yet, so the
            // subtitle rides the intent's ClipData and the grant follows
            // whichever app the system's chooser resolves to.
            if (forwarded != null && target == null) {
                clipData = ClipData.newRawUri("subtitle", forwarded.uri)
            }
        }

        // The hand-off used to be silent, which left the refused-stream card as
        // the only evidence that anything went wrong - and no way to tell a
        // player that refused a header-gated URL from one that could not take
        // the mime at all. Header VALUES are never logged (they carry the
        // addon's tokens); the key names are, because "was a Referer attached"
        // is the fact that decides whether an external player could ever have
        // loaded this source.
        // The subtitle outcome is on this line for one reason: a report of "no
        // subtitles in VLC" cannot otherwise tell "nothing was resolved" from
        // "resolved but the extras/grant did not take" (spec 2026-11-29, F6).
        Log.i(
            TAG,
            "handoff -> ${target?.label ?: "chooser"} " +
                "pkg=${target?.packageName ?: "-"} scheme=${target?.scheme ?: "-"} " +
                "mime=${launch.type ?: "-"} " +
                "headers=[${streamHeaders.keys.joinToString(",")}] seek=${seekMs}ms " +
                outcome.describe()
        )
        PlaybackSessionTrace.note("handoff subs: ${outcome.describe()}")

        handoffAtMs = SystemClock.elapsedRealtime()
        var launched = ErrorLog.runCatching {
            handoffLauncher.launch(launch)
        }
        if (launched.isFailure) {
            // For a hand-picked app this refusal is the expected case rather
            // than a failure: an app whose manifest declares no video request
            // at all is exactly the app the custom pick exists for (a TV build
            // that only its launcher entry opens), so there is no VIEW to
            // resolve. Opening the app itself is then the only hand-off there
            // is - the stream is not attached, the card names the app and says
            // BACK ends the session, and the playhead is still measured while it
            // is in front. The label comes from the target, so the card and the
            // log name what was actually launched. Null (an app with no launcher
            // entry, or the uninstalled-between-query-and-launch case) leaves
            // the original failure to be reported.
            ExternalPlayer.appLaunchIntent(this, target?.packageName)?.let { fallback ->
                Log.i(TAG, "handoff -> launcher entry of ${target?.packageName}")
                launched = ErrorLog.runCatching {
                    handoffLauncher.launch(fallback)
                }
            }
        }
        if (launched.isSuccess) {
            // The other app has the stream now, so both trackers are told the
            // title has started - the same thing the in-app engines report once
            // their file opens. What we cannot see is whether the app then
            // refused the source; the refused-stream card says so on screen,
            // and the "stop" on the way out is what closes the scrobble.
            scrobbleStart()
        } else {
            // No activity answered after all (the app was uninstalled between
            // the query and the launch). Report it instead of dying silently.
            showRefused(
                getString(R.string.player_external_could_not_open, playerName),
                launched.exceptionOrNull()?.message
                    ?: getString(R.string.player_external_refused_body)
            )
        }
    }

    // ── The fetched subtitle (spec 2026-11-29) ──────────────────────────────

    /**
     * One subtitle resolve's answer for the hand-off.
     *
     * [Resolved.uri] is the FILE the engines' own downloaders wrote (a
     * `file://` cache path); [handOff] turns it into the FileProvider URI it is
     * actually shared as. [None.reason] is what the `handoff ->` line reports, so
     * a field paste can tell "nothing was resolved" from "resolved but not
     * visible".
     */
    private sealed interface HandoffSubtitle {
        data class Resolved(
            val uri: Uri,
            val language: String,
            val label: String?,
            val fileName: String,
            val leg: String
        ) : HandoffSubtitle

        data class None(val reason: String) : HandoffSubtitle
    }

    private fun HandoffSubtitle.describe(): String = when (this) {
        is HandoffSubtitle.Resolved -> "subtitle=$language $fileName via $leg"
        is HandoffSubtitle.None -> "subtitle=none: $reason"
    }

    /**
     * The subtitle the in-app engine would have armed for this title, resolved
     * for the hand-off.
     *
     * In-app, two rules decide what the viewer sees, and both are reused here
     * rather than restated: the preferred language arms one addon offer
     * ([addonSubtitleMatchesLanguage], the same expression `attachTracks`
     * uses), and OpenSubtitles is only a fallback for a title with no usable
     * track ([AutoSubtitleRules.pick] under the same gates as
     * `maybeAutoFetchSubtitle`). Which language is "preferred" is the in-app
     * bridge's own read: the title's remembered choice, else the global setting.
     *
     * Deliberately gated OFF for Forced mode: an addon offer is a full
     * translation, not a forced track, and forwarding one would draw full
     * subtitles over a viewer who asked for forced-only. Off asked for nothing,
     * and a blank preference auto-arms nothing in-app either.
     */
    private suspend fun resolveHandoffSubtitle(): HandoffSubtitle {
        if (isLiveChannel) return HandoffSubtitle.None("live")
        if (parentId.isBlank()) return HandoffSubtitle.None("no-title")
        if (SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(this)) !=
            SubtitleModeRules.ON
        ) {
            return HandoffSubtitle.None("mode-off")
        }
        val preferred = preferredSubtitleLanguage()
        if (preferred.isBlank()) return HandoffSubtitle.None("no-preference")

        // G5: rank every matching addon offer best-first and try each until one
        // downloads. A failed first offer no longer drops straight to the
        // OpenSubtitles leg while another same-language offer was available.
        var reason = "no-offer"
        val offers = addonHandoffOffers()
        val hearingPreference = AppPreferences.getHearingPreference(this)
        val candidates = if (hearingPreference == "prefer_regular") {
            AutoSubtitleRules.rankAddonOffers(offers, preferred)
        } else {
            AutoSubtitleRules.rankAddonOffers(offers, preferred, hearingPreference)
        }
        if (offers.isNotEmpty() && candidates.isEmpty()) {
            reason = "no-language-match"
        }
        for (offer in candidates) {
            // E6: a cleartext/LAN/private offer is never silently eager-fetched.
            if (AddonUrlPolicy.requiresWarning(offer.url)) {
                reason = "insecure-offer"
                continue
            }
            val file = downloadAddonSubtitle(offer.url)
            if (file != null) {
                return HandoffSubtitle.Resolved(
                    uri = file,
                    language = offer.lang?.trim()?.takeIf { it.isNotBlank() } ?: preferred,
                    label = addonSubtitleRowLabel(offer),
                    fileName = file.lastPathSegment ?: "subtitle",
                    leg = "addon"
                )
            }
            reason = "download-failed"
        }

        // F2: OpenSubtitles only when the addon leg left no track, and only
        // under the auto-fetch gates. Never in parallel with F1: a slow search
        // must not beat a good offer.
        return resolveOpenSubtitlesHandoffSubtitle(preferred, fallbackReason = reason)
    }

    /**
     * The preferred subtitle language, read exactly as the in-app bridge reads
     * it: this title's remembered choice canonicalized ("eng" -> "en"), else
     * the global Language setting as stored.
     */
    private fun preferredSubtitleLanguage(): String =
        run {
            val legacyKey = PlayerTitlePrefs.titleKeyFor(parentId, historyId)
            val typedKey = PlayerTitlePrefs.titleKeyFor(parentId, historyId, parentType)
            PlayerTitlePrefs.migrateLegacyTitleKey(this, legacyKey, typedKey)
            LanguageMatch.canonical(
                PlayerTitlePrefs.get(this, typedKey)?.subtitleLang
            ).orEmpty()
                .ifBlank { AppPreferences.getPreferredSubtitleLanguage(this) }
        }

    /** This session's addon subtitle offers, or none when nothing answers. */
    private suspend fun addonHandoffOffers(): List<SubtitleEntry> {
        if (isLiveChannel) return emptyList()
        // E6: subtitle mode OFF issues zero subtitle-addon requests.
        if (SubtitleModeRules.normalized(AppPreferences.getSubtitleMode(this)) ==
            SubtitleModeRules.OFF
        ) {
            return emptyList()
        }
        val contentType = if (parentType == "series") "series" else "movie"
        val videoId =
            addonSubtitleVideoId(
                context = this,
                parentId = parentId,
                parentType = parentType,
                sessionStreamId = episodeStreamId,
                season = season,
                episode = episode
            ) ?: return emptyList()
        val preferredForOrder = preferredSubtitleLanguage()
        return runCatchingCancellable {
            withContext(Dispatchers.IO) {
                AddonSubtitleSource.discover(
                    videoId = videoId,
                    contentType = contentType,
                    addonManager = addonManager,
                    repository = addonRepository,
                    context = this@ExternalPlayerActivity,
                    preferredLanguage = preferredForOrder
                )
            }
        }.getOrElse { emptyList() }
    }

    /**
     * Downloads one offer into the shared subtitle cache, or null.
     *
     * Batch is null: a one-off, like a picker's tap. The download is
     * cache-aware, so a title the in-app engine already fetched re-resolves with
     * no network.
     */
    private suspend fun downloadAddonSubtitle(url: String): Uri? =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                AddonSubtitleSource.download(this@ExternalPlayerActivity, url)
            }.getOrNull()
        }

    /**
     * The OpenSubtitles fallback - the same sequence `maybeAutoFetchSubtitle`
     * runs, under the same gates: mode ON (checked by the caller), auto-fetch
     * on, a key, and a title to search. A prefetch the in-app engine already
     * made answers first, so a next-episode binge costs no second search.
     */
    private suspend fun resolveOpenSubtitlesHandoffSubtitle(
        preferred: String,
        fallbackReason: String
    ): HandoffSubtitle {
        if (!AppPreferences.getAutoFetchSubtitles(this)) {
            return HandoffSubtitle.None(fallbackReason)
        }
        if (AppPreferences.getOpensubtitlesApiKey(this).isBlank()) {
            return HandoffSubtitle.None(fallbackReason)
        }
        val queryTitle = itemName
        if (queryTitle.isBlank()) return HandoffSubtitle.None(fallbackReason)
        val searchIdentity = subtitleSearchIdentity(
            title = queryTitle,
            season = season,
            episode = episode,
            parentId = parentId,
            parentType = parentType,
            panel = panelData
        )

        SubtitlePrefetch.get(this, searchIdentity, preferred)?.let { hit ->
            return HandoffSubtitle.Resolved(
                uri = hit.uri,
                language = preferred,
                label = hit.fileName,
                fileName = hit.fileName,
                leg = "opensubtitles"
            )
        }

        val outcome =
            runCatchingCancellable {
                SubtitleSearchHelper.search(
                    this@ExternalPlayerActivity,
                    searchIdentity,
                    preferred,
                    withOutcome = true
                )
            }.getOrElse {
                SubtitleSearchOutcome.Failed(
                    SubtitleSearchFailureKind.SERVER,
                    "could not reach OpenSubtitles"
                )
            }
        val results = when (outcome) {
            is SubtitleSearchOutcome.Results -> outcome.results
            SubtitleSearchOutcome.Empty -> return HandoffSubtitle.None(fallbackReason)
            is SubtitleSearchOutcome.Failed -> return HandoffSubtitle.None(
                when (outcome.kind) {
                    SubtitleSearchFailureKind.API_KEY -> "search-api-key"
                    SubtitleSearchFailureKind.QUOTA -> "search-quota"
                    SubtitleSearchFailureKind.SERVER -> "search-server"
                }
            )
        }
        val pick =
            AutoSubtitleRules.pick(
                results,
                preferred,
                expectedRelease = currentSourceLabel,
                hearingPreference = AppPreferences.getHearingPreference(this)
            )
                ?: return HandoffSubtitle.None("no-language-match")

        val download = SubtitleSearchHelper.download(this, pick)
        if (download !is SubtitleDownload.Ready) return HandoffSubtitle.None("download-failed")
        // The same usability rule the in-app path applies before attaching: a
        // 200 with an empty or unparsable body must not be handed over.
        if (!SubtitleSearchHelper.isUsableSubtitleBody(
                download.body,
                AssSubtitleRenderer.available
            )
        ) {
            return HandoffSubtitle.None("download-failed")
        }
        val uri =
            runCatchingCancellable {
                SubtitleSearchHelper.toCacheUri(this@ExternalPlayerActivity, pick, download.body)
            }.getOrNull() ?: return HandoffSubtitle.None("download-failed")
        return HandoffSubtitle.Resolved(
            uri = uri,
            language = preferred,
            label = pick.fileName,
            fileName = pick.fileName,
            leg = "opensubtitles"
        )
    }

    /**
     * Publishes [resolved]'s cache file as the URI the hand-off passes on, and
     * grants [target] read access to it.
     *
     * The file becomes a FileProvider `content://` URI here: a `file://` path
     * into this app's cache is unreadable by the recipient, and handing one out
     * throws `FileUriExposedException` from API 24. Null when the file cannot be
     * published (the provider's paths do not cover it, or the file is gone).
     */
    private fun shareSubtitle(
        resolved: HandoffSubtitle.Resolved,
        target: ExternalPlayer.Installed?
    ): HandoffSubtitle.Resolved? {
        val file = resolved.uri.path?.let(::File) ?: return null
        val shared =
            runCatching {
                FileProvider.getUriForFile(this, "$packageName.updateprovider", file)
            }.getOrElse { error ->
                Log.w(TAG, "Fetched subtitle could not be shared: ${error.message}")
                return null
            }

        // The intent flag covers the intent's own data URI and its ClipData,
        // not a URI sitting in an extra like MX's `subs` - so a concrete target
        // is granted explicitly.
        target?.packageName?.takeIf { it.isNotBlank() }?.let { pkg ->
            runCatching {
                grantUriPermission(pkg, shared, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.onSuccess {
                grantedSubtitleUri = shared
                grantedSubtitlePackage = pkg
            }.onFailure { error ->
                Log.w(TAG, "Subtitle read grant to $pkg failed: ${error.message}")
            }
        }

        return resolved.copy(uri = shared)
    }

    /** Drops the read grant this hand-off handed out, if any. */
    private fun revokeSubtitleGrant() {
        val uri = grantedSubtitleUri ?: return
        val pkg = grantedSubtitlePackage ?: return
        grantedSubtitleUri = null
        grantedSubtitlePackage = null
        runCatching { revokeUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** "the intro", "the credits" - the segment as the card names it. */
    private fun IntroDbMarkerType.skippedLabel(): String = getString(
        when (this) {
            IntroDbMarkerType.Intro -> R.string.player_external_skip_intro_the_intro
            IntroDbMarkerType.Recap -> R.string.player_external_skip_intro_the_recap
            IntroDbMarkerType.Outro -> R.string.player_external_skip_intro_the_outro
            IntroDbMarkerType.Credits -> R.string.player_external_skip_intro_the_credits
            else -> R.string.player_external_skip_intro_the_segment
        }
    )

    /**
     * The viewer is back. Works out where they got to, records it, and either
     * raises the end-of-episode panels or leaves the session.
     */
    private fun onHandoffReturned(resultCode: Int, data: Intent?) {
        if (concluded) return
        // The session is over as far as the subtitle is concerned: the grant was
        // for the app that played this title, not a standing read on the cache.
        revokeSubtitleGrant()
        val reportedPosition = ExternalPlayer.reportedPositionMs(data)
        val reportedDuration = ExternalPlayer.reportedDurationMs(data)

        // A player that bounced straight back without reporting anything has
        // almost certainly refused the stream - a bad MIME type, a URL it will
        // not follow, a codec it cannot decode. That is a different thing from
        // "the viewer watched for a while and left", and it deserves a card
        // rather than a silent return to the catalog.
        val elapsedMs = if (handoffAtMs > 0L) {
            SystemClock.elapsedRealtime() - handoffAtMs
        } else {
            0L
        }
        // The Activity Result callback is delivered once we are STARTED again,
        // so elapsedMs is how long the other app actually stayed up in front of
        // the viewer - not a measurement taken while it was still launching.
        Log.i(
            TAG,
            "handoff returned resultCode=$resultCode elapsed=${elapsedMs}ms " +
                "position=${reportedPosition ?: "-"} duration=${reportedDuration ?: "-"} " +
                "headers=[${streamHeaders.keys.joinToString(",")}]"
        )
        if (resultCode != RESULT_OK &&
            reportedPosition == null &&
            elapsedMs < BOUNCE_THRESHOLD_MS
        ) {
            // The app took the stream and closed straight back: the link itself
            // is the suspect, so retire the cached entry (PB-P2-3). This is the
            // external engine's version of the in-app "failed before the first
            // frame" rule - there is no frame to watch for here, so an
            // immediate bounce with no playhead reported is the equivalent
            // evidence. A viewer who watched and then left keeps the entry.
            invalidateCachedLink()
            val label = ExternalPlayer.target(this)?.label
                ?: getString(R.string.player_external_fallback_name_title)
            // Name the most likely cause instead of leaving the viewer to guess.
            // A source that carries request headers is the case the External
            // engine cannot fix: the extras we send are the MX Player / VLC
            // convention, and a player that ignores them makes its own bare
            // request, gets a 403 and bounces. That is worth saying outright.
            val hint = if (streamHeaders.isNotEmpty()) {
                getString(
                    R.string.player_external_needs_headers_body,
                    streamHeaders.keys.joinToString(", ")
                )
            } else {
                getString(R.string.player_external_refused_default)
            }
            showRefused(
                getString(R.string.player_external_closed_immediately, label),
                hint
            )
            return
        }

        lifecycleScope.launch {
            concludeFromMeasurement(reportedPosition, reportedDuration)
        }
    }

    /**
     * Turns the measured position into a result: completed sessions raise the
     * panels, anything else is saved and exits.
     *
     * The sleep timer is answered here as well (spec 2026-11-29): a deadline that
     * passed while the external app was in front, or an armed "stop when this
     * episode ends", ends the session through [exitForSleepTimer] instead of
     * raising the panels - and a fired deadline is cancelled on every branch, so
     * it cannot fire again on the next session.
     *
     * Suspends once, on [ensureDurationMs]: a session neither the launch extras
     * nor the external player gave a runtime still gets one from TMDB, because
     * "finished" - which decides the end panels AND the history row - is a
     * comparison against it.
     */
    private suspend fun concludeFromMeasurement(
        reportedPosition: Long?,
        reportedDuration: Long?
    ) {
        if (concluded) return
        // Claimed BEFORE the first suspension point: the Activity Result
        // callback and the onResume safety net can both land here, and the
        // duration lookup must not let the second one raise the panels too.
        concluded = true

        if (reportedDuration != null && reportedDuration > 0L) durationMs = reportedDuration
        if (ensureDurationMs() <= 0L) {
            Log.i(TAG, "no duration for this session; nothing to conclude against")
        }

        positionMs = when {
            reportedPosition != null -> reportedPosition
            else -> startPositionMs + measuredElapsedMs()
        }.coerceAtLeast(0L)

        // A sleep timer that FIRED while the external app was in front (spec
        // 2026-11-29, F2): no KBStream code runs against the deadline while
        // another app owns the screen, so the return is the first moment this
        // app can notice it. Read once here - the branches below all answer it -
        // and a deadline mode only (END_OF_EPISODE is the blocks-auto-advance
        // case, judged below and by showEndPanels). END_OF_PROGRAM needs no
        // separate case: it is a deadline like MINUTES.
        val sleepState = SleepTimer.state.value
        val sleepDeadlineFired =
            sleepState.isArmed &&
                !sleepState.stopsAtEndOfItem &&
                (sleepState.deadlineMs ?: Long.MAX_VALUE) <= System.currentTimeMillis()

        if (isLiveChannel) {
            // A live return raises no panels, so there is nothing to gate - but a
            // fired deadline must not survive it either: left in the singleton
            // it would stop the next session the moment that one started
            // (the same trap the mid-title branch below names). The exit saves
            // nothing, so this is the plain return plus the toast.
            if (sleepDeadlineFired) exitForSleepTimer() else finish()
            return
        }

        val measuredFinished = durationMs > 0L &&
            positionMs >= (durationMs * COMPLETION_THRESHOLD_RATIO).toLong()
        // A playhead the player reported itself is evidence, and it wins. When
        // it reported nothing the position above is only the wall clock, so a
        // viewer who paused or scrubbed for the credits comes back short of the
        // threshold on a title they did finish - nothing was marked watched and
        // neither end card came up. With the setting on, the return itself is
        // the answer. (A reported 0 is the same no-answer as no report at all:
        // players that do not track a playhead send a default.)
        val reportedEvidence =
            reportedPosition != null && reportedPosition > MIN_RESUME_POSITION_MS
        val trustReturn =
            !reportedEvidence && AppPreferences.getExternalTrustReturn(this)
        val finished = measuredFinished || trustReturn

        Log.i(
            TAG,
            "conclude: pos=${positionMs}ms dur=${durationMs}ms finished=$finished " +
                "(reported=$reportedPosition measured=$measuredFinished trust=$trustReturn)"
        )

        if (finished) {
            saveProgress(forceCompleted = true)
            scrobble("stop", progressOverride = 100.0)
            scrobbleKitsu()
            scrobbleAniList()
            scrobbleMal()
            // The completion is filed FIRST, then the timer decides whether this
            // session gets an end panel at all: no Up Next card, no
            // recommendations row, no chain - see exitForSleepTimer.
            if (
                sleepDeadlineFired ||
                sleepTimerBlocksAutoAdvance(SleepTimer.state.value)
            ) {
                exitForSleepTimer()
            } else {
                showEndPanels()
            }
        } else {
            // A mid-title return: record the position and hand the viewer back
            // to wherever they came from. The resume point is what Continue
            // Watching and the Detail screen read next time.
            saveProgress(forceCompleted = false)
            scrobble("stop")
            // A fired timer is CANCELLED even though this session was already
            // ending: a dead deadline left in the singleton would fire the next
            // in-app session's tick the moment it started.
            if (sleepDeadlineFired) exitForSleepTimer() else finish()
        }
    }

    /** Milliseconds the external app was in front of us, minus the launch gap. */
    private fun measuredElapsedMs(): Long {
        if (handoffAtMs <= 0L) return 0L
        return (SystemClock.elapsedRealtime() - handoffAtMs).coerceAtLeast(0L)
    }

    private fun rememberMeasuredPosition() {
        if (durationMs <= 0L) durationMs = (runtimeMinutes ?: 0) * 60_000L
        positionMs = (startPositionMs + measuredElapsedMs()).coerceAtLeast(0L)
    }

    // ── Refused-stream card ─────────────────────────────────────────────────

    /**
     * The card shown when the hand-off cannot happen or the player refused it.
     * Both buttons are real answers: try the external app again, or fall back
     * to the in-app engine for this session.
     */
    private fun showRefused(message: String, hint: String) {
        // A hand-off that already told the trackers the title was playing - the
        // app launched and closed straight away, or the stream arrived
        // unplayable - must not leave an open "now watching" session behind.
        // A refusal that never reached a hand-off has no session to close.
        if (scrobbleStarted) scrobble("stop")
        refused = true
        handoffCard?.visibility = View.GONE
        errorCard?.visibility = View.VISIBLE
        errorText?.text = message
        errorHint?.text = hint
        errorRetry?.setOnClickListener { retryHandoff() }
        errorSwitch?.setOnClickListener { playInApp() }
        errorSwitch?.requestFocus()
    }

    /** Honest early refusal for a download, offering Exo-from-download only. */
    private fun refuseDownloadedSession() {
        showRefused(
            getString(R.string.player_error_playback_failed),
            getString(R.string.player_external_hint_switch_back)
        )
        errorRetry?.visibility = View.GONE
        errorSwitch?.visibility = View.VISIBLE
        errorSwitch?.text = getString(R.string.player_play_in_kbstream)
        errorSwitch?.requestFocus()
    }

    private fun retryHandoff() {
        errorCard?.visibility = View.GONE
        concluded = false
        scrobbleStarted = false
        handoffAtMs = 0L
        startHandoff()
    }

    /**
     * Leaves the external engine for this session only - the mirror of the
     * in-app players' SWITCH button, and deliberately NOT written to Settings:
     * which engine a title needs is a fact about the source, not a preference.
     */
    private fun playInApp() {
        if (switchStarted) return
        switchStarted = true
        val launch = Intent(this, NativePlayerActivity::class.java).apply {
            if (downloadId == null) {
                putExtra("stream_url", currentUrl)
            } else {
                // Native resolves the URL from the owning record and reads only
                // the download cache; never hand it a source URL to replay.
                removeExtra("stream_url")
                putExtra(DownloadsManager.EXTRA_DOWNLOAD_ID, downloadId)
            }
            putExtra("source_origin", sourceOrigin)
            putExtra("parent_id", parentId)
            putExtra("parent_type", parentType)
            // The in-app engine takes over THIS session, so it inherits the
            // profile the session started on rather than re-reading whichever
            // profile is active by the time the hand-off happens.
            sessionProfileId?.let {
                putExtra(PlaybackHistoryWriter.EXTRA_SESSION_PROFILE_ID, it)
            }
            putExtra("season", season ?: -1)
            putExtra("episode", episode ?: -1)
            episodeStreamId?.let { putExtra("episode_stream_id", it) }
            episodeTitle?.let { putExtra("episode_title", it) }
            putExtra("item_name", itemName)
            putExtra("display_name", itemName)
            itemPoster?.let { putExtra("item_poster", it) }
            backdropUrl?.let { putExtra("backdrop_url", it) }
            overview?.let { putExtra("item_overview", it) }
            totalEpisodesInSeason?.let { putExtra("total_episodes_in_season", it) }
            runtimeMinutes?.let { putExtra("runtime_minutes", it) }
            putExtra("start_position_ms", positionMs)
            putExtra("from_beginning", positionMs < MIN_RESUME_POSITION_MS)
            historyParentIdOverride?.let { putExtra("history_parent_id", it) }
            // Session settings the in-app engine reads from its own extras: a
            // random-mode binge that fell back in kept chaining in order.
            putExtra("random_episodes", randomEpisodes)
            if (downloadId == null && streamHeaders.isNotEmpty()) {
                putExtra(
                    "stream_headers",
                    streamHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" }
                )
            }
        }
        // The session CONTEXT, not just the one URL (spec C26): without the
        // source list the in-app fallback could not offer "next source", and a
        // further hand-off out of it had nothing to carry. Put through the
        // payload helper rather than copied back as raw extras, so a hand-off
        // of a 1.5 MB list cannot blow the binder transaction either
        // (ANDROID-12).
        if (downloadId == null) {
            launch.putPlayerPayloads(
                this,
                listOfNotNull(
                    sourcesJsonRaw?.let { "sources_json" to it },
                    sourceAddonsJsonRaw?.let { "source_addons" to it }
                ).toMap()
            )
        }
        inAppLauncher.launch(launch)
    }

    private fun exitPlayer() {
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        if (!concluded) {
            concluded = true
            saveProgress(forceCompleted = false)
            scrobble("stop")
        }
        finish()
    }

    /**
     * Leaves the session because the sleep timer said so (spec 2026-11-29).
     *
     * The in-app engines' exit minus every engine part: this activity has no
     * player to pause, no surface to hold, no volume to fade and no media
     * session - the external app owns its own playback, and an ACTION_VIEW
     * hand-off has no control API, so the timer stops KBStream's chaining rather
     * than VLC. What it does stop is everything this app would have done next:
     * the NextUp countdown, the end panels and the next episode.
     *
     * Deliberately takes no save flag (Native's `savePartialProgress`): both call
     * sites run after [concludeFromMeasurement] has already saved, so a save here
     * could only overwrite a just-filed completion with a resume point.
     */
    private fun exitForSleepTimer() {
        SleepTimer.cancel()
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        // The same sentence the in-app engines show, and the only visible timer
        // signal here: this activity builds no PlayerChrome, so there is no
        // clock line for the countdown to ride on.
        showPillToast(this, getString(R.string.player_toast_sleep_stopped))
        finish()
    }

    // ── End of episode ──────────────────────────────────────────────────────

    /**
     * Raises the panel this session is entitled to, decided exactly as the
     * other two engines decide it: an aired next episode raises the Up Next
     * card, and nothing to chain into raises the recommendations row.
     */
    private fun showEndPanels() {
        if (endPanelsShown) return
        // Re-read here rather than trusting the caller (spec 2026-11-29, F2):
        // concludeFromMeasurement is the only caller today, and the duplicate is
        // the point - the in-app engines gate at the trigger site, the route
        // site and the tick for the same reason. This is also what suppresses
        // the Because-You-Watched row: it has no auto-advance, but offering
        // recommendations after the viewer said stop is the same broken promise.
        if (sleepTimerBlocksAutoAdvance(SleepTimer.state.value)) {
            exitForSleepTimer()
            return
        }
        endPanelsShown = true
        lifecycleScope.launch {
            loadBingeScheme()
            val target = airedNextEpisodeTarget(
                context = this@ExternalPlayerActivity,
                target = nextEpisodeTarget(),
                tmdbId = runCatchingCancellable { tmdbId() }.getOrNull(),
                showId = parentId,
                sessionSeason = season
            )
            when {
                target != null && AppPreferences.getNextEpisodePopup(this@ExternalPlayerActivity) ->
                    showNextUpPanel(target.first, target.second)

                target == null && AppPreferences.getBecauseYouWatched(this@ExternalPlayerActivity) ->
                    showBecauseYouWatchedPanel()

                else -> finish()
            }
        }
    }

    /**
     * The scheme for this show, resolved through tmdbId() when the parent id
     * alone could not key it. Called from the coroutine that raises the end
     * panels, so the store is read at most once.
     */
    private suspend fun loadBingeScheme() {
        if (schemeStoreKey == null) {
            schemeStoreKey = PlaybackHistoryIds.schemeStoreKey(
                parentId,
                episodeStreamId,
                tmdbId()
            )
            bingeScheme = EpisodeSchemeStore.get(this, schemeStoreKey)
        }
    }

    /**
     * The FILE episode the session is on now: the trailing number of
     * [episodeStreamId], which the id invariant keeps in file numbering. Mirrors
     * the in-app engines' own reader.
     */
    private fun currentFileEpisode(): Int? {
        val showEpisode = episode ?: return null
        val idEpisode = episodeStreamId
            ?.substringAfterLast(':')
            ?.trim()
            ?.toIntOrNull()
            ?.takeIf { it >= 1 }
        val scheme = sessionScheme()
        if (idEpisode != null) {
            // Mirrors the in-app engines: if the scheme holds the declared
            // bundle file for this episode, that declared file is the cursor
            // instead of the untranslated TMDB number in the id.
            val declaredFile = declaredFileEpisode()
            if (declaredFile != null && declaredFile != idEpisode &&
                !scheme.fileHolds(idEpisode, showEpisode) &&
                scheme.fileHolds(declaredFile, showEpisode)
            ) {
                return declaredFile
            }
            return idEpisode
        }
        return scheme.fileForTmdbEpisode(showEpisode)
    }

    /**
     * The scheme this session is entitled to use. External playback has no in-app
     * duration detector, so an unlearned equivalent-declared file falls back to
     * the matcher's corroborated factor-2 answer for this session's marking and
     * next-up; in-app engines persist the scheme as usual.
     */
    private fun sessionScheme(): EpisodeScheme {
        if (bingeScheme != EpisodeScheme.ONE_TO_ONE) return bingeScheme
        val showSeason = season ?: return bingeScheme
        val showEpisode = episode ?: return bingeScheme
        val source = sources.firstOrNull { it.url == currentUrl } ?: return bingeScheme
        val equivalence = EpisodeMatch.equivalence(
            stream = source,
            season = showSeason,
            episode = showEpisode,
            context = com.kennyb1201.kbstream.data.player.episodeMatchContext(
                context = this,
                streamId = episodeStreamId,
                parentId = parentId,
                tmdbId = null,
                runtimeMinutes = runtimeMinutes,
                season = showSeason,
                seasonCount = totalEpisodesInSeason,
                streams = sources
            )
        ) ?: return bingeScheme
        bingeScheme = EpisodeScheme(equivalence.kind, equivalence.factor)
        return bingeScheme
    }

    /** The stream id the history row should carry once the scheme is known. */
    private fun watchHistoryStreamId(): String? {
        val current = episodeStreamId ?: return null
        val e = episode ?: return current
        if (sessionScheme() == EpisodeScheme.ONE_TO_ONE) return current
        val idEpisode = current.substringAfterLast(':').trim().toIntOrNull() ?: return current
        if (idEpisode != e) return current
        val file = currentFileEpisode() ?: return current
        if (file == idEpisode) return current
        return current.substringBeforeLast(':') + ":" + file
    }

    /** The file number the playing row's own name declares, if any. */
    private fun declaredFileEpisode(): Int? {
        val source = sources.firstOrNull { it.url == currentUrl } ?: return null
        val declared = EpisodeMatch.declaredIn(source.detectionFileName())
            ?: EpisodeMatch.declared(source)
            ?: return null
        if (declared.season != null && season != null && declared.season != season) return null
        return declared.episode.takeIf { it >= 1 }
    }

    /**
     * The TMDB episodes the file that played covered: one for every scheme but
     * SEGMENTS_PER_FILE, which holds its own factor. Anchored on the FILE cursor,
     * not the session's TMDB label, for the same reason as the in-app engines -
     * a session entered at a non-first segment would otherwise mark the wrong
     * episodes (see NativePlayerActivity.coveredTmdbEpisodes).
     */
    private fun coveredTmdbEpisodes(tmdbEpisode: Int): List<Int> {
        val fileEpisode = currentFileEpisode() ?: tmdbEpisode
        return bingeScheme.episodesOfFileClamped(fileEpisode, totalEpisodesInSeason)
    }

    /**
     * The next episode to chain into, or null for a film / a finished series.
     *
     * The file cursor is advanced through the detected scheme, exactly as the
     * two in-app engines do, so a binge that reaches this engine keeps stepping
     * by files rather than by TMDB episodes.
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
     * The FILE number for a target the labels call [targetEpisode]: the file
     * cursor's own next when the target is the arithmetic one, and the file that
     * HOLDS that TMDB episode otherwise. Mirrors the in-app engines.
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

    private fun showNextUpPanel(targetSeason: Int, targetEpisode: Int) {
        val panel = nextUpPanel ?: return
        pendingNextSeason = targetSeason
        pendingNextEpisode = targetEpisode
        pendingNextEpisodeName = null

        // The session's name can be an internal id when the card that launched
        // it had no name of its own and enrichment failed (see
        // upNextPlayerDisplayName, which stops that at the sending end - this is
        // the receiving belt-and-braces, for a name that arrived by another
        // route: a persisted NextEpisodeResult, a deep link, the picker). An id
        // printed as the show title is worse than saying nothing, because the
        // "Season 4 • Episode 41" line below still says what is coming.
        if (looksLikeRawMediaId(itemName, hasArtwork = !(backdropUrl ?: itemPoster).isNullOrBlank())) {
            nextUpShowTitle?.visibility = View.GONE
        } else {
            nextUpShowTitle?.visibility = View.VISIBLE
            nextUpShowTitle?.text = itemName
        }
        nextUpEpisodeLabel?.text = getString(R.string.player_season_1_value_episode_2_value, targetSeason.toString(), targetEpisode.toString())
        // The Up Next card's title is the same label the chrome prints (audit
        // 2026-11-30, P2).
        nextUpEpisodeTitle?.text = PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode)
        nextUpCountdown?.text = ""

        // The thumbnail is poster-shaped artwork, so it wears the viewer's
        // Poster Edges setting like every poster in the app.
        nextUpThumb?.let { clipToPosterEdge(it) }
        val initialThumb = backdropUrl ?: itemPoster
        if (!initialThumb.isNullOrBlank()) {
            runCatching { nextUpThumb?.load(initialThumb) }
        } else {
            nextUpThumb?.setImageDrawable(null)
        }

        // Raising the panel takes ownership away from any older BYW/actor exit.
        BywHandoff.clear(this)
        ActorHandoff.clear(this)
        scrim?.visibility = View.VISIBLE
        panel.visibility = View.VISIBLE
        btnNextPlay?.requestFocus()

        if (AppPreferences.getAutoPlayNext(this)) {
            val threshold = AppPreferences.getStillThereEpisodes(this).toInt()
            val autoAdvanced = AppPreferences.getConsecutiveAutoplays(this)
            if (AppPreferences.getStillTherePrompt(this) && autoAdvanced >= threshold) {
                nextUpCountdownHeld = false
                nextUpCountdownRemaining = 0
                nextUpCountdown?.text = getString(R.string.player_are_you_still_there_press_play_next)
                nextUpCountdown?.setTextColor(themeAccentColor(this))
                nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
                return
            }
            // The title is already over by the time this engine can raise the
            // card - there is no credits period to hold the countdown for.
            armNextUpAutoAdvance(remainingMs = 0L)
        } else {
            nextUpCountdownHeld = false
            nextUpCountdownRemaining = 0
            nextUpCountdown?.text = getString(R.string.player_play_next_to_continue_or_press_back)
        }

        fetchNextEpisodeDetails(targetSeason, targetEpisode)
    }

    private fun armNextUpAutoAdvance(remainingMs: Long) {
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        if (remainingMs > NEXT_UP_HOLD_THRESHOLD_MS) {
            nextUpCountdownHeld = true
            nextUpCountdown?.text = getString(R.string.player_playing_next_when_this_episode_ends)
            nextUpCountdown?.setTextColor(getColor(R.color.kb_text_lo))
            return
        }
        nextUpCountdownHeld = false
        nextUpCountdownRemaining = NEXT_UP_COUNTDOWN_SECONDS
        nextUpCountdown?.text = getString(R.string.player_playing_next_in_1_value, nextUpCountdownRemaining.toString())
        nextUpCountdown?.setTextColor(getColor(R.color.kb_text_lo))
        nextUpCountdownHandler.postDelayed(nextUpCountdownRunnable, 1_000L)
    }

    /** Best effort: the next episode's real name and still, from TMDB. */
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
            // The synopsis the next session opens with: the in-app engines hand
            // this over, and external left it null so the player fell back to
            // the CURRENT episode's text (spec C6, full parity).
            pendingNextOverview = nextEp.overview
            // Spoiler-free mode, the same rule and the same reasoning as the
            // other two engines (see NativePlayerActivity.showNextUpPanel).
            // This panel offers the episode the viewer has NOT reached, so the
            // name just resolved and a frame from that episode are exactly what
            // the mode hides. The S#E# line set when the panel was raised and
            // the show's own artwork stay, so it still says which episode is
            // coming without saying which one it is - and the handoff value
            // above stays whole, since it is what that episode's own session
            // opens with rather than what is drawn here.
            val hideNextEpisode = SpoilerFree.hidesIdentity(
                enabled = AppPreferences.getSpoilerFree(this@ExternalPlayerActivity),
                // The viewer is at the end of the episode before it: not
                // watched and not started. A rewatch is the only case where
                // they have seen it, and there the cost is a number.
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

    private fun setupEndOfEpisodeHandlers() {
        btnNextPlay?.setOnClickListener {
            // A manual press means a human is there: restart the binge
            // watchdog, exactly as both in-app engines do. Without this the
            // count only ever climbed, so "Are you still there?" arrived early
            // - even on a binge the viewer kept answering.
            AppPreferences.resetConsecutiveAutoplays(this)
            advanceToPendingNext()
        }
        btnNextDismiss?.setOnClickListener { exitPlayer() }
    }

    private fun advanceToPendingNext(fromCountdown: Boolean = false) {
        val showSeason = pendingNextSeason ?: return
        val showEpisode = pendingNextEpisode ?: return
        launchNextEpisode(showSeason, showEpisode, fromCountdown = fromCountdown)
    }

    /**
     * Hands the episode to MainActivity, over the same two channels the other
     * engines use: the persisted [NextEpisodeResult] (which survives our
     * process being killed) and the classic result extras for the live
     * callback. MainActivity then resolves the source and relaunches the
     * configured engine - which is this one again, so a binge stays external.
     */
    private fun launchNextEpisode(
        targetSeason: Int,
        targetEpisode: Int,
        fromCountdown: Boolean = false
    ) {
        nextEpisodeHandoffStarted = true
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        val label = buildString {
            // Same segment as the in-app engines (audit 2026-11-30, P2).
            append(PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode))
            if (!pendingNextEpisodeName.isNullOrBlank()) append(" \u2022 $pendingNextEpisodeName")
        }
        // FULL PARITY (spec C6/D3): external is not a terminal engine, so the
        // advance carries everything the in-app engines' handoff carries. These
        // used to be nulled/false here, which is exactly what made a binge stop
        // continuing: `PendingPlay.isNextEpisodeAdvance` is derived from the
        // binge identity, so with both blank MainActivity took the CACHE-REPLAY
        // branch instead of the resolver branch - the next episode replayed the
        // previous one's ordering (and lost the group for the one after it).
        val pending = NextEpisodeResult.PendingNext(
            season = targetSeason,
            episode = targetEpisode,
            title = label,
            streamId = com.kennyb1201.kbstream.data.player.PlayerEngine.nextStreamId(episodeStreamId, parentId, targetSeason, nextFileEpisodeFor(targetSeason, targetEpisode)),
            // The next episode's own length, when this session knows it: it is
            // what lets the ranker score a file's size as a density.
            runtimeMinutes = runtimeMinutes,
            bingeGroup = currentBingeGroup,
            addonName = currentAddonName,
            overview = pendingNextOverview,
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
                // The context extras the in-app engines put here too: without
                // them the result callback rebuilt the advance from the five
                // classic fields and dropped the identity it was handed.
                putExtra("next_binge_group", pending.bingeGroup)
                putExtra("next_addon_name", pending.addonName)
                putExtra("next_overview", pending.overview)
                putExtra("next_random", pending.randomEpisodes)
                putExtra("next_show_name", pending.showName)
            }
        )
        finish()
    }

    // ── Because you watched ─────────────────────────────────────────────────

    /**
     * The credits row, from the same shared panel UI and the same pick engine
     * the other two players use, so a recommendation looks and behaves the
     * same whichever engine raised it.
     */
    private fun setupBecauseYouWatched() {
        val panel = bywPanel ?: return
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
            onDetails = { pick, imdbId -> bywOpenDetails(pick, imdbId) }
        )
    }

    private fun showBecauseYouWatchedPanel() {
        val ui = bywUi
        if (ui == null || bywDismissed) {
            finish()
            return
        }
        // The picks are fetched BEFORE the panel is raised.
        //
        // It used to open on the spot and fill in a few seconds later, because
        // the TMDB round-trip behind build() ran after show(): the field report
        // of a BYW panel that "pops up blank for 3 to 7 seconds and then fills
        // in". Nothing is raised now when there is nothing to suggest: the
        // session simply ends, where the old code raised a panel and took it
        // straight back down.
        lifecycleScope.launch {
            val plan: BywPanelPlan = withContext(Dispatchers.IO) {
                val tmdb = runCatchingCancellable { tmdbId() }.getOrNull()
                // The panel used to vanish without a trace in this case (an
                // addon-only title TMDB cannot map). Say so, so a missing row
                // is a line in the log rather than a mystery.
                if (tmdb == null) {
                    Log.w(
                        TAG,
                        "byw: no TMDB id for parent=$parentId type=$parentType - no row"
                    )
                    return@withContext BywPanelPlan(null, emptyList())
                }
                val all = buildBecauseYouWatchedPicks(
                    this@ExternalPlayerActivity,
                    tmdb,
                    bywMediaType(parentType),
                    // The profile's own ceiling (null on an ordinary profile):
                    // a kids profile's credits row is held to it, exactly like
                    // every rail behind the player.
                    activeKidsMaxAge(),
                    episodePeople = episodePeopleFor(parentId, season, episode),
                    takeAll = true
                )
                BywPanelPlan(
                    // The finished title's identity, resolved with the picks: the
                    // panel's thumbs write for it, and its IMDB flavor is the one
                    // lookup this adds (bounded - see finishedTitleFor).
                    finished = finishedTitleFor(
                        this@ExternalPlayerActivity,
                        tmdb,
                        bywMediaType(parentType),
                        itemName
                    ),
                    picks = all.take(BYW_PICK_COUNT),
                    pool = all.drop(BYW_PICK_COUNT)
                )
            }
            val picks = plan.picks

            if (picks.isEmpty() || bywDismissed) {
                withContext(Dispatchers.Main) { finish() }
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
                ui.show(itemName, plan.finished)
                scrim?.visibility = View.VISIBLE
                // Built in the same turn as the raise, so the panel is never on
                // screen without its row; focus lands on the first pick.
                ui.setPool(plan.pool)
                ui.build(picks)
                ui.focusFirst()
            }
        }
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

    private fun bywOpenDetails(pick: BywPick, imdbId: String) {
        bywDismissed = true
        finishWithBywResult(action = "go_details", pick = pick, imdbId = imdbId)
    }

    /**
     * The result contract MainActivity already understands from the other two
     * players: "play_now" applies the autoplay rule for the pick (the best
     * source when auto-select is on, the source list when it is off), and
     * "go_details" opens the detail screen.
     */
    private fun finishWithBywResult(
        action: String,
        pick: BywPick,
        imdbId: String
    ) {
        nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)
        if (!concluded) concluded = true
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

    /** The pick pills' look, matching both in-app engines' - literally: they all
     * call the one shared look (see [applyPillLook]), so the end-credits picker
     * cannot drift from the two in-app players' pills. */
    private fun applyPillBackground(view: TextView, selected: Boolean, focused: Boolean) {
        applyPillLook(this, view, selected, focused)
    }

    // ── Watch history ───────────────────────────────────────────────────────

    /**
     * Forgets the cached debrid link this session was opened from, so the next
     * replay resolves fresh instead of handing the same dead URL to the
     * external app again (PB-P2-3).
     *
     * The in-app engines have always done this the moment their launch fails
     * before a first frame; the external engine did not, so a dead link stayed
     * cached for its full TTL and every replay of that title bounced off it.
     * Deliberately not called on a launch that never happened (the app was
     * uninstalled between the query and the start): no player ever saw the URL,
     * so nothing was learned about the link.
     */
    private fun invalidateCachedLink() {
        if (linkCacheInvalidated) return
        val cacheKey = playedLinkKey ?: return
        linkCacheInvalidated = true
        // Pinned to the LAUNCH profile, exactly like the in-app engines (SD-2):
        // a mid-session switch must not spare the launching profile's dead
        // entry.
        PlayedLinkCache.forgetForProfile(this, cacheKey, sessionProfileId)
    }

    /**
     * The duration a session is measured against, from whichever source knows
     * it: the external player's own report, the TMDB runtime the launch
     * carried, and finally TMDB itself, looked up from the parent id.
     *
     * That last one is the fallback that makes an end decision possible at all
     * for a hand-off carrying no `runtime_minutes` extra (a deep link, a source
     * picked on the Streams screen). Without it the session had NO duration,
     * which meant no because-you-watched row - the title could never compare as
     * finished - and no watch-history row either, so it never even reached
     * Continue Watching.
     *
     * Cached in [durationMs] once resolved, so its two callers (the end
     * decision and the history write) pay for the lookup at most once.
     */
    private suspend fun ensureDurationMs(): Long {
        if (durationMs > 0L) return durationMs

        durationMs = (runtimeMinutes ?: 0) * 60_000L
        if (durationMs > 0L) return durationMs

        val tmdb = runCatchingCancellable { tmdbId() }.getOrNull() ?: return 0L
        val showSeason = season
        val showEpisode = episode

        val minutes = withContext(Dispatchers.IO) {
            val repo = tmdbRepository
            if (showSeason != null && showEpisode != null) {
                // An episode is measured against ITS runtime, not the show's.
                runCatchingCancellable {
                    repo.getSeasonEpisodes(tmdb, showSeason, parentId)
                        .firstOrNull { it.episodeNumber == showEpisode }
                        ?.runtimeMinutes
                        ?.takeIf { it > 0 }
                }.getOrNull()
            } else {
                null
            } ?: runCatchingCancellable {
                repo.getDetailByTmdbId(tmdb, parentType)
                    ?.displayRuntimeMinutes()
            }.getOrNull()
        }

        durationMs = (minutes ?: 0) * 60_000L
        if (durationMs > 0L) {
            Log.i(TAG, "duration resolved from TMDB: ${minutes}min")
        }
        return durationMs
    }

    /**
     * Writes the same row the other engines write - same id, same fields, same
     * canonical parent id - so a title played externally updates the ONE
     * Continue Watching card it already has rather than starting a second.
     *
     * The position is the measured estimate; the duration is the external
     * player's report, else the runtime the session carried, else TMDB's own
     * for the parent id ([ensureDurationMs]) - a duration is what makes a
     * position mean "44% through", so a session without one wrote no row at
     * all.
     */
    private fun saveProgress(forceCompleted: Boolean) {
        if (isLiveChannel || parentId.isBlank() || historyId.isBlank()) return
        val measuredPosition = positionMs
        lifecycleScope.launch(Dispatchers.IO + NonCancellable) {
            if (ensureDurationMs() <= 0L) {
                Log.i(TAG, "no duration for this session; skipping the history row")
                return@launch
            }
            val rawPosition = if (forceCompleted) durationMs else measuredPosition
            if (!forceCompleted && rawPosition < MIN_RESUME_POSITION_MS) return@launch

            val completed = forceCompleted || completionFiled ||
                rawPosition >= (durationMs * COMPLETION_THRESHOLD_RATIO).toLong()
            val safePosition = if (completed) 0L else rawPosition.coerceAtMost(durationMs)
            val now = System.currentTimeMillis()
            // Filed BEFORE the write is launched, so a later save reads the
            // fact rather than re-deciding from the measured position.
            if (completed) completionFiled = true

            Log.i(
                TAG,
                "save progress: ${safePosition}ms / ${durationMs}ms completed=$completed"
            )

            // The write goes through PlaybackHistoryWriter, which REDIRECTS to
            // the profile this SESSION started on: a switch mid-playback does
            // not refuse the row, it files it where the session came from
            // (spec C33). The only refusal is a session whose profile no longer
            // exists, which is logged loudly.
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
                    backdropUrl = backdropUrl,
                    totalEpisodesInSeason = totalEpisodesInSeason,
                    poster = itemPoster,
                    streamUrl = currentUrl,
                    season = season,
                    episode = episode,
                    episodeStreamId = rowStreamId,
                    positionMs = safePosition,
                    durationMs = durationMs,
                    updatedAt = now,
                    isCompleted = completed,
                    // Completed rows keep the stamp of the first completion;
                    // the writer reads it back from the row it replaces.
                    completedAt = null
                )
            val written =
                PlaybackHistoryWriter.write(
                    this@ExternalPlayerActivity,
                    sessionProfileId,
                    entry,
                    coveredEpisodes = if (completed) {
                        episode?.let { coveredTmdbEpisodes(it) }.orEmpty()
                    } else {
                        emptyList()
                    }
                )
            // The handoff/exit `filed` note both in-app engines write (spec
            // C12): "was this row stored, and under which profile". A capture
            // without it could not tell a refused write (a profile switch) from
            // a save that never ran.
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "filed s=${season ?: "-"} e=${episode ?: "-"} row=$historyId " +
                    "completed=$completed written=$written " +
                    "profile=${sessionProfileId ?: "-"} pos=${safePosition}ms"
            )
            if (completed) pushCompletion()
        }
    }

    private suspend fun canonicalParentId(): String {
        canonicalParent?.let { return it }
        val resolved = PlaybackHistoryIds.canonicalParentId(
            context = this,
            rawParentId = parentId,
            parentType = parentType,
            resolvedTmdbId = resolvedTmdbId,
            episodeStreamId = episodeStreamId,
            // Same identity check the in-app engines make, with the same session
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
            // null` short-circuit used to stand in for that, and it left the
            // because-you-watched panel with no seed: it built an empty lineup,
            // hid itself, and finished the session, so the row never appeared
            // for a film played in the external engine.
            else -> PlaybackHistoryIds.resolveTmdbId(this, raw, parentType)
        }
        resolvedTmdbId = resolved
        return resolved
    }

    // ── Scrobbling ──────────────────────────────────────────────────────────

    /**
     * Reports the start of the session, once per hand-off.
     *
     * The in-app engines scrobble "start" when their file actually opens; this
     * engine cannot see that, so the hand-off is the closest honest equivalent:
     * the other app has been given the stream and the title is playing
     * somewhere. Without it a title watched externally would only ever appear on
     * Simkl and MDBList as "stopped", which is the difference between "I am
     * watching this" and "I watched this" on the other device.
     */
    private fun scrobbleStart() {
        if (scrobbleStarted || isLiveChannel || parentId.isBlank()) return
        scrobbleStarted = true
        scrobble("start")
    }

    /**
     * Scrobbles the session from the measured position. Independent scope, so a
     * final "stop" outlives this activity - the same rule both in-app engines
     * follow.
     */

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
        if (isLiveChannel || parentId.isBlank()) return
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
     * The external player returns only a position, so "finished" is the same
     * evidence the other legs use; the write itself is gated on the connection
     * inside [AniListWrites], so nothing here decides whether AniList is
     * configured. It ENQUEUES (spec 2026-11-28, F2): the queue's drain sends it,
     * so a blip here is retried instead of lost.
     */
    private fun scrobbleAniList() {
        if (isLiveChannel || parentId.isBlank()) return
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
     * The external player returns only a position, so "finished" is the same
     * evidence the other legs use; the write itself is gated on the connection
     * inside [MalWrites]. It ENQUEUES (as the other anime legs do): the queue's
     * drain sends it, so a blip here is retried instead of lost.
     */
    private fun scrobbleMal() {
        if (isLiveChannel || parentId.isBlank()) return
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

    private fun scrobble(action: String, progressOverride: Double? = null) {
        if (isLiveChannel || parentId.isBlank()) return
        // A tracker call resolves the ACTIVE profile's token/key at fire time,
        // so a session that outlived a profile switch must not scrobble the
        // departing episode to the profile the viewer moved TO.
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) {
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "tracker $action skipped: session profile departed"
            )
            return
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // The percentage IS the report, and a session that never carried a
            // runtime has to resolve one before it can be computed: telling the
            // trackers 0% for a film watched to the end is worse than telling
            // them nothing, because both of them act on it.
            val progress = progressOverride ?: run {
                if (durationMs <= 0L) ensureDurationMs()
                if (durationMs > 0L) {
                    ((positionMs.toDouble() / durationMs.toDouble()) * 100.0)
                        .coerceIn(0.0, 100.0)
                } else {
                    0.0
                }
            }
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
     * The Trakt leg of a completion. False only when an attempted push FAILED,
     * so the caller can release its latch and retry in-session (spec C13);
     * "nothing to do" answers true.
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
            else -> true
        }
    }

    private suspend fun scrobbleMdbList(action: String, progress: Double) {
        if (MdbListClient.apiKey(this).isBlank() || parentId.isBlank()) return
        // The session-profile guard the other two trackers already had, at fire
        // time and again after the suspend (spec C2). Without it a profile
        // switch mid-session posted this session to the NEW profile's MDBList
        // account.
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return
        val imdbId = parentId.takeIf { it.startsWith("tt") }
        val tmdb = tmdbId()
        if (!PlaybackHistoryWriter.sessionStillActive(this, sessionProfileId)) return
        val isMovie = parentType.lowercase() == "movie"
        when (action) {
            "start" -> MdbListClient.scrobbleStart(
                this, isMovie, imdbId, tmdb, season, episode, progress
            )

            "pause" -> MdbListClient.scrobblePause(
                this, isMovie, imdbId, tmdb, season, episode, progress
            )

            "stop" -> MdbListClient.scrobbleStop(
                this, isMovie, imdbId, tmdb, season, episode, progress
            )
        }
    }

    /**
     * Marks the title watched on both trackers, once per session.
     *
     * The latch is set before the legs run (no double-post from a second
     * completion tick) and RELEASED when an attempted leg failed, so the next
     * tick retries in-session instead of the completion being lost (spec C13).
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
            // A departed session is not a failure: nothing to retry against.
            var departed = false
            val simklOk = runCatchingCancellable {
                // TOCTOU: the guard above ran before this coroutine's first
                // suspension, and Simkl resolves the ACTIVE profile's token at
                // CALL time - so re-check here, as Native does.
                if (!PlaybackHistoryWriter.sessionStillActive(
                        this@ExternalPlayerActivity, sessionProfileId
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
            val mdbListOk = runCatchingCancellable {
                val key = MdbListClient.apiKey(this@ExternalPlayerActivity)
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
                            this@ExternalPlayerActivity,
                            mediaType = if (isMovie) "movie" else "episode",
                            imdbId = imdb,
                            tmdbId = tmdb,
                            season = showSeason,
                            episode = showEpisode
                        )
                    } else {
                        // Covered-episode fan-out, matching Simkl and Trakt
                        // (spec C15).
                        MdbListClient.pushWatchedEpisodes(
                            this@ExternalPlayerActivity,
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
                        this@ExternalPlayerActivity, sessionProfileId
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
                com.kennyb1201.kbstream.data.reporting.CrashReporter.recordEvent(
                    "tracker",
                    "completion leg failed (simkl=$simklOk mdblist=$mdbListOk " +
                        "trakt=$traktOk bingecat=$bingecatOk)"
                )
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
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    /** One "Show — S02 · E07 · Episode" line, the shape both other engines use. */
    private fun itemTitle(): String {
        // The handoff chrome and its notification quote the same episode segment
        // the two engines do, from the one shared formatter (audit 2026-11-30,
        // P2).
        val episodeSegment = season?.let { s ->
            episode?.let { e -> PlayerEpisodePicker.episodeLabel(s, e) }
        }
        return when {
            itemName.isBlank() -> getString(R.string.player_external_playback_title)
            episodeSegment != null && !episodeTitle.isNullOrBlank() ->
                "$itemName \u2014 $episodeSegment \u00b7 $episodeTitle"

            episodeSegment != null -> "$itemName \u2014 $episodeSegment"
            else -> itemName
        }
    }

    /**
     * The request headers the addon asked for, as the two engines' shared
     * "Key: Value" lines.
     */
    private fun parseHeaderExtras(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf(':')
                if (separator <= 0) return@mapNotNull null
                val name = line.substring(0, separator).trim()
                val value = line.substring(separator + 1).trim()
                if (name.isEmpty() || value.isEmpty()) null else name to value
            }
            .toMap()
    }

    /** Wraps a failed hand-off launch so the error card can report it. */
    private object ErrorLog {
        fun runCatching(block: () -> Unit): Result<Unit> =
            kotlin.runCatching { block() }
    }

    companion object {
        private const val TAG = "PLAYER_EXTERNAL"

        /** Fraction of the runtime that counts as "finished". */
        private const val COMPLETION_THRESHOLD_RATIO = 0.95f

        /** Below this a "resume" is really a restart. */
        private const val MIN_RESUME_POSITION_MS = 10_000L

        /**
         * How long the hand-off waits for intro/credits stamps before giving up
         * and handing over anyway. The lookup is two 5s-timeout HTTP requests in
         * the worst case, and a viewer waiting on a black card is worse than an
         * intro they have to sit through.
         */
        private const val SEGMENT_LOOKUP_TIMEOUT_MS = 1_500L

        /**
         * How long the hand-off waits for a subtitle before opening without one
         * (spec 2026-11-29, F5). It runs concurrently with the segment lookup, so
         * with auto-skip on this is not serial time; with auto-skip off it is the
         * bound on the only wait before the other app opens. A missing subtitle
         * is today's behavior - the title must always play.
         */
        private const val SUBTITLE_RESOLVE_TIMEOUT_MS = 3_000L

        /**
         * Next Up's unattended-advance countdown. It is the package-level
         * [NEXT_UP_COUNTDOWN_SECONDS] both engines share, not a private copy:
         * the hand-off used to count ten seconds where the native and MPV
         * players counted five, so the same end-of-episode card sat for twice
         * as long on the one engine that raised it.
         */
        private const val NEXT_UP_HOLD_THRESHOLD_MS = 60_000L

        /**
         * A return this soon, with no reported playhead, means the external app
         * never really played anything - which is what the refused-stream card
         * is for.
         */
        private const val BOUNCE_THRESHOLD_MS = 4_000L
    }
}
