package com.kennyb1201.kbstream

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Build
import android.util.Log
import com.kennyb1201.kbstream.ui.components.showPillToast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
// Compose's KeyEvent under an alias: this file imports android.view.KeyEvent
// for the platform handlers, and the two cannot share a name. `key`/`type` are
// the compose extension properties on it, and extensions have to be imported.
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.kennyb1201.kbstream.ui.detail.DetailViewModelRetention
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.addon.AutoplayAddonPool
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.anime.AniListAuth
import com.kennyb1201.kbstream.data.anime.AniListLinks
import com.kennyb1201.kbstream.data.reporting.CrashReporter
import com.kennyb1201.kbstream.data.reporting.OAuthTrace
import com.kennyb1201.kbstream.data.reporting.PlaybackDeathMarker
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker
import com.kennyb1201.kbstream.data.mal.MalAuth
import com.kennyb1201.kbstream.data.mal.MalLinks
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.debrid.CloudMatch
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker
import com.kennyb1201.kbstream.data.debrid.TorBoxInstantRules
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.domain.streamengine.AutoPlayQuality
import com.kennyb1201.kbstream.domain.streamengine.AutoplayPick
import com.kennyb1201.kbstream.domain.streamengine.AutoplayWalk
import com.kennyb1201.kbstream.domain.streamengine.CachedInstantPromotion
import com.kennyb1201.kbstream.data.player.BingeGroupMemory
import com.kennyb1201.kbstream.data.player.EpisodePanelStore
import com.kennyb1201.kbstream.data.player.buildLaunchPanelJson
import com.kennyb1201.kbstream.domain.streamengine.BingeGroupResolver
import com.kennyb1201.kbstream.domain.streamengine.DebridAddons
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.domain.streamengine.PlayedLinkDebridRules
import com.kennyb1201.kbstream.domain.streamengine.SourceAddonPreference
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import com.kennyb1201.kbstream.data.history.PlaybackHistoryWriter
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import com.kennyb1201.kbstream.data.update.AppUpdater
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.bestLogoPath
import com.kennyb1201.kbstream.data.tmdb.canonicalGenreId
import com.kennyb1201.kbstream.data.tmdb.tmdbImageOriginal
import com.kennyb1201.kbstream.ui.actor.ActorScreen
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.addons.AddonsScreen
import com.kennyb1201.kbstream.ui.collection.CollectionScreen
import com.kennyb1201.kbstream.ui.components.AutoPlayLoadSplash
import com.kennyb1201.kbstream.ui.components.splashBackConsumes
import com.kennyb1201.kbstream.ui.components.TopBarDestination
import com.kennyb1201.kbstream.ui.components.TvTopBarOverlay
import com.kennyb1201.kbstream.ui.components.tvTopBarDestination
import com.kennyb1201.kbstream.ui.screensaver.ScreensaverShellHold
import com.kennyb1201.kbstream.ui.screensaver.screensaverShellActivity
import com.kennyb1201.kbstream.ui.components.KBFeedbackHost
import com.kennyb1201.kbstream.ui.components.KBHeroTransition
import com.kennyb1201.kbstream.ui.components.LocalKBHeroTransition
import com.kennyb1201.kbstream.ui.components.LocalKBFeedback
import com.kennyb1201.kbstream.ui.components.LocalTopBarSummon
import com.kennyb1201.kbstream.ui.components.PosterMenuModal
import com.kennyb1201.kbstream.ui.components.PosterTileHost
import com.kennyb1201.kbstream.ui.components.rememberKBFeedbackState
import com.kennyb1201.kbstream.ui.components.KBBadgePill
import com.kennyb1201.kbstream.ui.components.KBCard
// The touch twin, for the one dialog a phone draws with buttons: the TV card's
// clicks are focus/D-pad driven, so a finger cannot press it at all.
import com.kennyb1201.kbstream.ui.components.touch.KBCard as TouchKBCard
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.LAUNCH_SPLASH_COLD_FLOOR_MS
import com.kennyb1201.kbstream.ui.LAUNCH_SPLASH_HOME_CAP_MS
import com.kennyb1201.kbstream.ui.LAUNCH_SPLASH_PUBLISH_QUIET_MS
import com.kennyb1201.kbstream.ui.LAUNCH_SPLASH_TIMEOUT_MS
import com.kennyb1201.kbstream.ui.LAUNCH_SPLASH_WARM_FLOOR_MS
import com.kennyb1201.kbstream.ui.LaunchSplashHeroLeg
import com.kennyb1201.kbstream.ui.LaunchSplashMode
import com.kennyb1201.kbstream.ui.LaunchSplashTarget
import com.kennyb1201.kbstream.ui.components.LaunchSplash
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.detail.DetailScreen
import com.kennyb1201.kbstream.ui.detail.DetailTabMemory
import com.kennyb1201.kbstream.ui.detail.StreamsTarget
import com.kennyb1201.kbstream.ui.home.CatalogGridScreen
import com.kennyb1201.kbstream.ui.mobile.CatalogGridScreenMobile
import com.kennyb1201.kbstream.ui.mobile.MobileAdaptiveRules
import com.kennyb1201.kbstream.ui.mobile.MobileBottomNav
import com.kennyb1201.kbstream.ui.mobile.MobileNavRail
import com.kennyb1201.kbstream.ui.mobile.rememberMobileWindowWidthClass
import com.kennyb1201.kbstream.ui.navigation.DrilldownPressGuard
import com.kennyb1201.kbstream.ui.navigation.NavSeam
import com.kennyb1201.kbstream.ui.mobile.MobileHomeTopRequest
import com.kennyb1201.kbstream.ui.mobile.MobileNavDestination
import com.kennyb1201.kbstream.ui.mobile.PhonePredictiveBack
import com.kennyb1201.kbstream.ui.mobile.mobileNavSelection
import com.kennyb1201.kbstream.ui.mobile.OnboardingScreenMobile
import com.kennyb1201.kbstream.ui.profiles.ProfileEditScreen
import com.kennyb1201.kbstream.ui.profiles.ProfilePickerScreen
import com.kennyb1201.kbstream.ui.home.HomeLayout
import com.kennyb1201.kbstream.ui.home.HomeScreen
import com.kennyb1201.kbstream.ui.home.HomeViewModel
import com.kennyb1201.kbstream.ui.home.cachedHealedShowName
import com.kennyb1201.kbstream.ui.home.healShowName
import com.kennyb1201.kbstream.ui.home.showNameDisplayClass
import com.kennyb1201.kbstream.ui.home.upNextPlayerNameOrUnknown
import com.kennyb1201.kbstream.widget.CwWidgetTap
import com.kennyb1201.kbstream.widget.cwWidgetDetailScreen
import com.kennyb1201.kbstream.ui.isPlainLauncherIntent
import com.kennyb1201.kbstream.ui.launchSplashDecision
import com.kennyb1201.kbstream.ui.launchSplashHeroLeg
import com.kennyb1201.kbstream.ui.launchSplashHeroSettled
import com.kennyb1201.kbstream.ui.launchSplashReady
import com.kennyb1201.kbstream.ui.launchSplashRevealStage
import com.kennyb1201.kbstream.ui.launchSplashShouldArmProfileCover
import com.kennyb1201.kbstream.ui.launchSplashWarmEligible
import com.kennyb1201.kbstream.data.reporting.LaunchSplashTrace
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter
import com.kennyb1201.kbstream.data.iptv.PendingChannelTune
import com.kennyb1201.kbstream.data.notifications.NotificationCenter
import com.kennyb1201.kbstream.ui.iptv.GuideScreen
import com.kennyb1201.kbstream.ui.iptv.IptvViewModel
import com.kennyb1201.kbstream.ui.sports.SportsHubScreen
import com.kennyb1201.kbstream.ui.onboarding.OnboardingPrefs
import com.kennyb1201.kbstream.ui.onboarding.OnboardingScreen
import com.kennyb1201.kbstream.data.player.PlayedLinkCache
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.ui.player.ActorHandoff
import com.kennyb1201.kbstream.ui.player.BywHandoff
import com.kennyb1201.kbstream.data.cast.CastLauncher
import com.kennyb1201.kbstream.data.cast.CastWatchSession
import com.kennyb1201.kbstream.ui.player.ExternalPlayerActivity
import com.kennyb1201.kbstream.ui.player.MpvPlayerActivity
import com.kennyb1201.kbstream.ui.player.NativePlayerActivity
import com.kennyb1201.kbstream.ui.player.NextEpisodeHandoffRules
import com.kennyb1201.kbstream.ui.player.NextEpisodeHandoffStageTracker
import com.kennyb1201.kbstream.ui.player.NextEpisodeResult
import com.kennyb1201.kbstream.ui.playback.splashArtNeed
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.update.PlaybackPresence
import com.kennyb1201.kbstream.ui.player.PlayerCastMember
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import com.kennyb1201.kbstream.ui.kb.KBFolderScreen
import com.kennyb1201.kbstream.ui.library.LibraryScreen
import com.kennyb1201.kbstream.data.backup.setup.SetupTransfer
import com.kennyb1201.kbstream.ui.settings.SetupApprovalDialog
import com.kennyb1201.kbstream.ui.settings.SettingsScreen
import com.kennyb1201.kbstream.ui.search.SearchScreen
import com.kennyb1201.kbstream.ui.search.SearchSeed
import com.kennyb1201.kbstream.ui.search.SearchViewModel
import com.kennyb1201.kbstream.ui.search.StudioSearchHit
import com.kennyb1201.kbstream.ui.simkl.SimklConnectScreen
import com.kennyb1201.kbstream.ui.trakt.TraktConnectScreen
import com.kennyb1201.kbstream.ui.player.addonLookup
import com.kennyb1201.kbstream.ui.player.addonsFor
import com.kennyb1201.kbstream.ui.player.episodeBandCast
import com.kennyb1201.kbstream.ui.player.putPlayerPayloads
import com.kennyb1201.kbstream.ui.player.sourceAddonsJson
import com.kennyb1201.kbstream.ui.player.toPlayer
import com.kennyb1201.kbstream.ui.streams.StreamsScreen
import com.kennyb1201.kbstream.ui.streams.TorBoxCloudConfirmDialog
import com.kennyb1201.kbstream.ui.streams.StreamsViewModel
import com.kennyb1201.kbstream.ui.decade.DecadeScreen
import com.kennyb1201.kbstream.ui.studio.StudioScreen
import com.kennyb1201.kbstream.ui.tag.TagScreen
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBStreamTheme
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import com.kennyb1201.kbstream.ui.components.KB_SCREEN_TRANSITION_MS
import com.kennyb1201.kbstream.ui.components.rememberMotionMs
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.components.screenTransitionMs
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import com.kennyb1201.kbstream.data.sports.SportsPrewarm
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How long after the first frame the app-start PO-token pre-warm waits.
 *
 * Long enough for the launch's own work (Home's rail loaders, the splash hand-off)
 * to be past the point where a WebView's process start and a page load would
 * compete for it; short enough that a viewer who goes straight to a trailer still
 * finds the minter warming.
 */

/** Screen-level log tag for this activity (startup lines use TAG_STARTUP). */
private const val TAG = "MAIN"

/**
 * Upper bound on the cached-check warm before the autoplay walk. The HTTP
 * client has its own call timeout per batch, but a large candidate list can
 * still stack batches; this keeps the wait bounded and lets a missed warm
 * degrade to the walk's own per-row checks.
 */
private const val HANDOFF_PREFETCH_TIMEOUT_MS = 15_000L

/** Grace for the player-result callback before ON_RESUME recovery takes over. */
private const val NEXT_EPISODE_CALLBACK_GRACE_MS = 750L

/** Cold recovery bound: wait for the restored graph entry before snapshotting. */
private const val NEXT_EPISODE_COLD_GRAPH_WAIT_MS = 1_500L

/** Cold callback grace after graph attach, matching the resume deferral. */
private const val NEXT_EPISODE_COLD_GRACE_MS = NEXT_EPISODE_CALLBACK_GRACE_MS

sealed class Screen {

    object Home : Screen()

    /**
     * Add-on management. [returnTo] is where Back lands, because this screen
     * is reached from three places: Settings (the app's normal route in),
     * onboarding's setup cards, and Settings' "Home / Collections" row, which
     * leaves [com.kennyb1201.kbstream.ui.home.HomeRailManagerRequest] behind so
     * the rail manager opens on arrival. The header's own BACK button is gone:
     * it used to send everyone Home while the hardware BACK sent everyone to
     * Settings — the same gesture landing on two different screens depending
     * on which BACK was pressed — so the remote's Back is now the only one, and
     * it follows where the user actually came from.
     */
    data class Addons(val returnTo: Screen = Home) : Screen()

    /**
     * The Catalog Builder: compose a rule-based catalog (media type, sort and
     * the full filter set) that Home then draws as its own rail. Reached from
     * Settings' "Collections & Catalogs" pane, which carries its own return
     * path, so Back lands on whichever screen opened it.
     */
    data class CatalogBuilder(val returnTo: Screen = Home) : Screen()

    object Search : Screen()

    /**
     * The Simkl connect page. Reached from Settings' tracker row AND from
     * onboarding's setup card, which are two different "back" destinations —
     * so it carries its own, exactly like [Addons].
     *
     * The header button used to be hardwired to Settings while the hardware
     * Back key went Home (the `else` arm of the back stack). On the onboarding
     * path that meant a button labelled "BACK TO HOME" dropping the user into
     * Settings, skipping the guide they were in the middle of. The two exits
     * now agree, and both follow where the page was opened from.
     */
    data class Simkl(val returnTo: Screen = Home) : Screen()

    /**
     * The Trakt connect page: a third tracker beside Simkl, reached from
     * Settings' tracker row. It carries its own return destination for the same
     * reason [Simkl] does - the page has more than one way in, and each one's
     * Back must land where the viewer came from.
     */
    data class Trakt(val returnTo: Screen = Home) : Screen()

    /**
     * The BingeCat connect page: a read-only integration beside the trackers,
     * reached from its own Settings row. It carries its own return destination
     * for the same reason [Simkl] and [Trakt] do - the page has more than one
     * way in, and each one's Back must land where the viewer came from.
     */
    data class BingeCat(val returnTo: Screen = Home) : Screen()

    /**
     * The public-lists browser: Settings' "Trakt public lists" and "MDBList
     * public lists" rows both land here, with [vendor] naming which one.
     *
     * One screen rather than two because the surface is identical and only the
     * data leg differs (see PublicListsScreen). It carries its own return
     * destination for the same reason [Simkl] does: Back must land on the
     * Settings row that opened it.
     */
    data class PublicLists(
        val vendor: String = "trakt",
        val returnTo: Screen = Settings
    ) : Screen()

    /**
     * Live TV guide. Carries its own return destination so onboarding and
     * Settings hand-offs return focus to the row they left, like every other
     * setup row.
     */
    data class Guide(val returnTo: Screen = Home) : Screen()

    /**
     * The sports hub: league tabs of live/upcoming/final games, reached from a
     * button in the guide's header. Back returns to Live TV, which is where it
     * is opened from - and the only place the playlist it resolves against is
     * configured.
     *
     * [detailGameId] / [detailTournamentId] name the detail sheet the hub reopens
     * on entry, and are set by the player launched FROM that sheet and nowhere
     * else (see the hub branch below). Back from a game therefore returns to the
     * sheet it was played from, rather than dropping the viewer on the bare
     * slate. At most one is ever non-null, a hub opened from the guide carries
     * neither, and neither survives process death - a restore opens the plain
     * hub (see decodeScreen in NavStateSerialization.kt).
     */
    data class Sports(
        val detailGameId: String? = null,
        val detailTournamentId: String? = null,
    ) : Screen()

    object Library : Screen()

    object Settings : Screen()

    /**
     * The phone's remote control (spec 2026-11-13, F2).
     *
     * Reached from the phone's Settings row and nowhere else: not Home, not the
     * bottom bar. It has no state of its own - which TV is connected, whether a
     * PIN is wanted and whether the socket is up all live in the client the
     * screen owns - so a navigation away and back starts from discovery again
     * rather than restoring a stale connection.
     */
    object Remote : Screen()

    /**
     * The viewing-stats page, opened from Settings' Data pane. A screen of its
     * own rather than a pane: its numbers are read from the profile's own
     * history and its list can be long, so it scrolls independently and Back
     * returns to Settings the same way Catalog Builder does.
     */
    object Stats : Screen()

    /**
     * Batch H: chronological per-profile History. Opened from Settings (and
     * other doors); Back lands on its [returnTo].
     */
    data class History(val returnTo: Screen = Settings) : Screen()

    /**
     * The year in review: one profile's own year, counted from its history.
     *
     * Reached from Home's seasonal card (December and January), from the row
     * under Library and from Settings, which is why it carries its own return
     * destination. [year] is null for "this year" - the screen resolves it, so a
     * route left behind in December does not pin December's year in June.
     */
    data class YearReview(
        val year: Int? = null,
        val returnTo: Screen = Home
    ) : Screen()

    data class Detail(
        val type: String,
        val id: String,
        val pendingTarget: StreamsTarget? = null,
        /**
         * "Press Play once this page is ready" (spec 2026-11-17, F1).
         *
         * The billboard's Play is Detail's own Play press, so it carries the
         * INTENT with the navigation instead of leaving a global request behind
         * for the page to find. It is deliberately not a [StreamsTarget]: the
         * billboard must not name a stream or an episode - Detail already
         * resolves the movie's resume and the series' resume/next-up.
         *
         * False everywhere else, so the Details button and every ordinary visit
         * never autoplay.
         */
        val autoPlay: Boolean = false,
        val itemPoster: String? = null,
        val returnTo: Screen = Home,
        val itemBackdrop: String? = null,
        val itemClearLogo: String? = null,
        val itemOverview: String? = null
    ) : Screen()

    data class Actor(
        val personId: Int,
        val returnTo: Screen = Home,
        val entryRole: com.kennyb1201.kbstream.ui.actor.ActorEntryRole =
            com.kennyb1201.kbstream.ui.actor.ActorEntryRole.CAST,
        val entryCreditKey: String? = null
    ) : Screen()

    data class Studio(
        val id: Int,
        val name: String,
        val isNetwork: Boolean,
        // Watch-provider id when this page is a streaming SERVICE (movies +
        // series rails via provider discover); null for plain network/company
        // pages.
        val providerId: Int? = null,
        // ORIGINALS rails: the brand's network/company id (what it made) and
        // whether that id is a company (company discover also covers movies).
        val networkOrCompanyId: Int? = null,
        val networkIsCompany: Boolean = false,
        // Optional extra originals rail from the brand's production company
        // (company discover: movies + TV) — catches titles that left the
        // service or were never tagged with the provider.
        val originalsCompanyId: Int? = null,
        val returnTo: Screen = Home
    ) : Screen()

    /** One decade's discover page (genre-style rails, no RECENT rails). */
    data class Decade(
        val decadeStart: Int,
        val name: String,
        val returnTo: Screen = Home
    ) : Screen()

    /**
     * A genre or keyword page. It lists BOTH media types (see `TagViewModel`),
     * so it carries no media type of its own (audit 2026-11-30, B4).
     */
    data class Tag(
        val id: Int,
        val name: String,
        val isKeyword: Boolean,
        val returnTo: Screen = Home
    ) : Screen()

    data class Collection(
        val id: Int,
        val name: String,
        val returnTo: Screen = Home
    ) : Screen()

    /**
     * Profile picker. [returnTo] == null means the cold-launch entry picker
     * (Back must exit the app); a non-null returnTo means it was opened from
     * inside the app (Settings / the top bar), so Back returns there.
     */
    data class ProfilePicker(val returnTo: Screen? = null) : Screen()

    data class ProfileEdit(
        val editingProfileId: String? = null,
        val returnTo: Screen? = null
    ) : Screen()

    /** Whole addon catalog browsed as a poster grid (from Home long-press). */
    data class CatalogGrid(
        val title: String,
        val addonName: String,
        /**
         * The rail's own catalog id and type, so the grid re-finds THAT rail
         * instead of the first one whose catalog name matches. A rail's real
         * identity is (addonName, catalogId, type) - see HomeViewModel's
         * railKeyOf - while the name pair the route used to carry is not
         * unique (a duplicated rail, or a built catalog named like an add-on
         * one), and every re-open, restore and Detail round trip looks the
         * rail up again (grid S2). Null on state restored from a build that
         * predates these, and on a rail whose add-on never named its catalog.
         */
        val catalogId: String? = null,
        val type: String? = null,
        /**
         * The pinned Library list this grid shows, when it is not a catalog:
         * [pinSource] and [pinId] rebuild the pin on restore and the grid
         * re-reads the list through the pinned loader (filters included). Null
         * for a normal catalog grid.
         */
        val pinSource: String? = null,
        val pinId: String? = null,
        val returnTo: Screen = Home
    ) : Screen()

    /** One imported KB collection folder (its own layout mode). */
    data class KBFolder(
        val folderId: String,
        val returnTo: Screen = Home
    ) : Screen()

    data class Streams(
        val target: StreamsTarget,
        val parentId: String,
        val returnTo: Screen = Home,
        val parentType: String,
        val itemPoster: String?,
        val backdropUrl: String? = null,
        val clearLogoUrl: String? = null,
        val overview: String? = null,
        val cast: List<TmdbCastMember> = emptyList()
    ) : Screen()

    data class Player(
        val url: String,
        val audioUrl: String? = null,
        val parentId: String,
        val parentType: String,
        val season: Int?,
        val episode: Int?,
        val episodeStreamId: String?,
        val episodeTitle: String? = null,
        val itemName: String,
        val itemPoster: String?,
        val clearLogoUrl: String? = null,
        val backdropUrl: String? = null,
        val overview: String? = null,
        val cast: List<PlayerCastMember> = emptyList(),
        val startPositionMs: Long,
        /**
         * B1: guide catch-up recording. Carries a VOD identity while the
         * channel parent route is retained for artwork/history lookup.
         */
        val catchUp: Boolean = false,
        /**
         * The launch explicitly asked for the beginning (Home's long-press
         * "Play from Beginning"). [startPositionMs] is 0 either way, so this
         * is what stops the player falling back to the saved history
         * position.
         */
        val startFromBeginning: Boolean = false,
        /**
         * Opened by the Random button: the player chains into random aired
         * episodes instead of the arithmetic next one.
         */
        val randomEpisodes: Boolean = false,
        val fromActorReturn: Boolean = false,
        /**
         * True when this player was launched by tapping a source in the streams
         * picker (manual pick), as opposed to auto-play. Back from such a
         * playback returns to the picker so the user can try another source.
         */
        val pickedFromStreams: Boolean = false,
        /**
         * Manual engine switch carried from the previous episode in the same
         * session. Null for a fresh launch, where stored prefs and toggles rule.
         */
        val carriedEngine: String? = null,
        val returnTo: Screen = Home,
        val sources: List<Stream> = emptyList(),
        /**
         * The add-on behind each entry of [sources], in the same order - the
         * session-scoped demotion's map of whose link each row is (see
         * [com.kennyb1201.kbstream.ui.player.SourceAddonSession]). Empty, or
         * shorter than [sources], reads as "unknown add-on" for the missing
         * entries.
         */
        val sourceAddons: List<String?> = emptyList(),
        /**
         * The add-on tab the streams picker had selected when this source was
         * pressed, or null when the launch had no tab at all (All, Continue
         * Watching, a next-episode advance, a direct link). It reaches the
         * player so a MANUAL "next source" stays inside that tab; every
         * automatic recovery ignores it (see SourceAddonSession).
         */
        val selectedAddon: String? = null,
        val streamHeaders: Map<String, String> = emptyMap(),
        val totalEpisodesInSeason: Int? = null,
        val runtimeMinutes: Int? = null,
        val drmLicenseUrl: String? = null,
        val drmHeaders: Map<String, String> = emptyMap(),
        /**
         * Non-null when this launch reused a cached debrid link; the key doubles
         * as the invalidation handle if the link turns out to be dead.
         */
        val linkCacheKey: String? = null,
        /** Restored playing-row index on an actor return, or -1 to derive it. */
        val currentSourceIndex: Int = -1,
        /** Restored session bitrate for actor return lanes, or 0 when unknown. */
        val streamBitrate: Int = 0,
        /** True when [sources] came from the persisted window, not the full list. */
        val sourcesWindowed: Boolean = false
    ) : Screen()
}

/**
 * Whether the app shell hosts the top bar over this screen (see
 * [com.kennyb1201.kbstream.ui.components.TvTopBarOverlay]).
 *
 * Not Home: it has its own bar, summoned from its rails and wired into its
 * focus graph. Not the profile screens either (choosing an identity is the one
 * job on screen, and Home's bar already carries the profile chip that opens
 * them). Not the player (a separate Activity) and not the streams picker, which
 * is a transient step that may hand straight off to playback.
 *
 * Everything else gets it, including the connect pages and the browse
 * drill-downs: the bar is how a viewer gets to SEARCH / TV GUIDE / LIBRARY /
 * SETTINGS / HOME from a stack that would otherwise need one Back per step.
 */
private fun Screen.hostsAppTopBar(): Boolean = when (this) {
    is Screen.Home,
    is Screen.ProfilePicker,
    is Screen.ProfileEdit,
    is Screen.Streams,
    is Screen.Player -> false

    else -> true
}

/** The current destination the shell's bar marks, or null off the five. */
private fun Screen.appTopBarDestination(): TopBarDestination? = tvTopBarDestination()

// Screen persistence (rememberSaveable) — the saver, the JSON screen codec,
// and the stream navigation keys all live in NavStateSerialization.kt.


/**
 * The hand-off a configuration change must not eat.
 *
 * A press that is already on its splash lives in composition state alone: the
 * resolve is `remember`ed, and the deep link's `pendingTarget` is deliberately
 * absent from the shell's saved screen (a persisted one re-fires the play on a
 * process-death restore). So an activity re-created mid-hand-off - a theme or
 * profile `recreate()`, a density change; orientation is in the manifest's
 * `configChanges` and does not re-create it - came back with nothing to play:
 * the splash went away, no player opened, and nothing was reported, because
 * nothing had failed. A dead press that looks like a dead app is the worst shape
 * a bug can have (audit 2026-12-07).
 *
 * A process-scoped store rather than a ViewModel, because the only two
 * properties that matter are "outlives the activity being re-created" and "does
 * not outlive the process", and a plain object is both without lifecycle
 * plumbing. [MainActivity.onDestroy] throws it away when the shell is torn down
 * for good, so a re-launch in the same process cannot inherit an old press.
 *
 * Two fields, one per phase of the attempt: [arrival] is the Detail deep link
 * that has not handed its target over yet, and [pending] is the resolve that
 * follows it. [AppRoot]'s hand-off death marker holds and forgets them, because
 * arming that marker is the one place that already knows an attempt exists.
 */
private object HandoffMemory {

    /** The resolve phase: the sources are being found for this launch. */
    var pending by mutableStateOf<PendingPlay?>(null)

    /** The deep-link phase: a Detail page that has not delivered its target. */
    var arrival by mutableStateOf<Screen.Detail?>(null)

    /** Phase one is remembered as it is taken, so a re-create can take it again. */
    fun hold(arrival: Screen.Detail) {
        this.arrival = arrival
    }

    /** Phase two replaces it: the target is handed over and the resolve begins. */
    fun hold(pending: PendingPlay) {
        this.pending = pending
        arrival = null
    }

    /** Phase one is retired or handed over without touching phase two. */
    fun forgetArrival() {
        arrival = null
    }

    /** Nothing is waiting for a player any more: played, cancelled or failed. */
    fun forget() {
        pending = null
        arrival = null
    }
}

/** Whether a shell-owned Detail pre-phase attempt is on the matching Detail page. */
internal fun detailAttemptMatches(attempt: Screen.Detail, current: Screen): Boolean {
    val detail = current as? Screen.Detail ?: return false
    return detail.type == attempt.type && detail.id == attempt.id
}

/** Whether the shown destination says the shell-owned attempt has left its Detail. */
internal fun shouldRetireDetailAttempt(
    attempt: Screen.Detail?,
    destination: Screen
): Boolean = attempt != null && !detailAttemptMatches(attempt, destination)

/** Whether retiring an arrival for [reason] must suppress its delivery forever. */
internal fun retireSuppressesDelivery(reason: String): Boolean = reason != "navigate"

/**
 * Names where a one-shot Detail arrival got its play intent (CW empty-listing
 * fix, Batch B2), so `autoPlay=false` in a paste is explained by the source
 * instead of reading as a bug.
 */
internal fun detailArrivalSource(attempt: Screen.Detail): String = when {
    attempt.autoPlay -> "billboard"
    ManualSourceSelection.isPending() -> "manual"
    attempt.pendingTarget != null -> "cw"
    else -> "detail"
}

/** The cover predicate for one taken Detail arrival, independent of the current screen. */
internal fun detailPrephaseCoverWanted(
    attempt: Screen.Detail,
    autoSelect: Boolean
): Boolean {
    if (!autoSelect) return false
    if (attempt.autoPlay) return true
    val pending = attempt.pendingTarget ?: return false
    return attempt.type == "series" ||
        pending.startFromBeginning ||
        pending.resumePositionMs > 0L
}

/** The Detail arrival whose pre-phase cover is live right now, or null. */
internal fun detailPrephaseCover(
    attempt: Screen.Detail?,
    current: Screen,
    autoSelect: Boolean
): Screen.Detail? {
    val detail = attempt ?: return null
    if (!detailAttemptMatches(detail, current)) return null
    return detail.takeIf { detailPrephaseCoverWanted(it, autoSelect) }
}

// A playback request whose sources are resolved in the background when
// autoselect is on: the current screen stays visible (with a brief "Finding
// sources" overlay) and playback starts straight from the player. The streams
// picker is only reached as a fallback when nothing playable resolves.
private data class CloudTapPending(
    val fileName: String,
    val run: () -> Unit
)

private data class PendingPlay(
    val target: StreamsTarget,
    val parentId: String,
    val parentType: String,
    val itemPoster: String?,
    val backdropUrl: String?,
    val clearLogoUrl: String?,
    val overview: String?,
    val cast: List<TmdbCastMember>,
    val returnTo: Screen,
    val totalEpisodesInSeason: Int? = null,
    /** bingeGroup of the stream that just ended — empty for fresh starts. */
    val bingeGroup: String? = null,
    /** Best-effort addon identity of the stream that just ended. */
    val addonName: String? = null,
    /**
     * The exact cloud file the viewer tapped in Settings → TorBox cloud files,
     * when this launch came from that list (null for every other launch).
     *
     * It is what lets the walk attempt the tapped file first: the resolve only
     * ever asks the add-ons (the cloud question is the picker's - see
     * StreamsViewModel.requestCloudRows), so without this the file the viewer
     * pressed would not be in the candidate set at all. The (torrent, file)
     * pair travels from the dialog row, which is exact; nothing re-derives it
     * from a release name on this path.
     */
    val cloudMatch: CloudMatch? = null
) {
    val streamKey: String
        get() = streamNavigationKey(target.contentType, target.streamId)

    /**
     * True when this launch is the NEXT episode of what just finished, rather
     * than a fresh start. The two binge fields are set only by the handoff
     * paths (see launchNextEpisode in the players), so their presence is the
     * distinction the played-link cache uses to stay out of a binge's way.
     */
    val isNextEpisodeAdvance: Boolean
        get() = !bingeGroup.isNullOrBlank() || !addonName.isNullOrBlank()

    fun toPlayerScreen(
        stream: Stream,
        allSources: List<Stream>,
        sourceAddons: List<String?> = emptyList(),
        /**
         * The picker's tab, for the manual-press path only; null - the default,
         * and what Continue Watching and every next-episode advance pass -
         * means the merged walk.
         */
        selectedAddon: String? = null,
        /**
         * The clearlogo the caller resolved (see `resolvedLogoFor`): blank when
         * the hand-off's own value is what this launch carries. A parameter
         * rather than a lookup because this builder is outside the composable
         * that owns Detail's resolved-art map.
         */
        clearLogo: String? = null
    ): Screen.Player {
        // A DRM stream cannot play on MPV (the engine's own handoff excludes
        // those too), so it must not inherit the anime route's engine choice.
        // Only this title's verdict is dropped: the DRM pick says nothing about
        // whatever else this session resolved.
        if (stream.drm?.licenseUrl != null) {
            PlayerEngine.clearLaunchAnime(parentId)
        }

        return Screen.Player(
            url = stream.url.orEmpty(),
            audioUrl = stream.audioUrl,
            parentId = parentId,
            parentType = parentType,
            season = target.season,
            episode = target.episode,
            episodeStreamId = target.streamId,
            episodeTitle = target.title
                .substringAfterLast("•", "")
                .trim()
                .takeIf { it.isNotBlank() && it != target.title },
            itemName = target.displayName,
            itemPoster = itemPoster,
            clearLogoUrl = clearLogo ?: clearLogoUrl,
            backdropUrl = backdropUrl,
            overview = overview,
            cast = cast.map { member ->
                PlayerCastMember(
                    id = member.id,
                    name = member.name,
                    character = member.character,
                    profilePath = member.profilePath?.let {
                        TmdbRepository.PROFILE_BASE + it
                    }
                )
            },
            startPositionMs = target.resumePositionMs,
            startFromBeginning = target.startFromBeginning,
            randomEpisodes = target.randomEpisodes,
            carriedEngine = if (isNextEpisodeAdvance) {
                PlayerEngine.peekManualEngineSwitch()
            } else {
                null
            },
            returnTo = returnTo,
            sources = allSources,
            sourceAddons = sourceAddons,
            selectedAddon = selectedAddon,
            totalEpisodesInSeason = totalEpisodesInSeason,
            runtimeMinutes = target.runtimeMinutes,
            // The addon's own HTTP headers for this link (Referer / Origin /
            // Cookie / User-Agent). They were modeled nowhere and passed
            // nowhere, so a gated direct source was fetched with a bare
            // Chrome UA and no Referer - the shape that makes a host answer
            // with a throttled variant. See Stream.requestHeaders.
            streamHeaders = stream.requestHeaders,
            drmLicenseUrl = stream.drm?.licenseUrl,
            drmHeaders = stream.drm?.headers.orEmpty()
        )
    }

    /**
     * The picker fallback for a launch that resolved nothing playable.
     *
     * The binge identity rides the FALLBACK too (spec C19): a picker opened
     * from a next-episode advance must order its rows by the same provider the
     * binge has been continuing with, exactly as the background resolve would
     * have. Dropping it here was the one autoplay-adjacent path that lost the
     * context - the viewer got rank order for the episode that had just
     * handed off a provider.
     */
    fun toStreamsScreen(): Screen.Streams {
        return Screen.Streams(
            target = target.copy(
                bingeGroup = target.bingeGroup ?: bingeGroup,
                bingeAddonName = target.bingeAddonName ?: addonName
            ),
            parentId = parentId,
            returnTo = returnTo,
            parentType = parentType,
            itemPoster = itemPoster,
            backdropUrl = backdropUrl,
            clearLogoUrl = clearLogoUrl,
            overview = overview,
            cast = cast
        )
    }
}

/** The paste-visible identity line for one pending autoplay launch. */
private fun handoffPendingSetLine(pending: PendingPlay): String =
    "handoff: pending set s=${pending.target.season} e=${pending.target.episode} " +
        "id=${pending.target.streamId} advance=${pending.isNextEpisodeAdvance} " +
        "displayName=${pending.target.displayName} " +
        "displayNameClass=${showNameDisplayClass(pending.target.displayName)}"

/**
 * The art a guide channel launch hands its load splashes: the channel's own
 * icon.
 *
 * A channel is the one launch shape with no widescreen backdrop and no TMDB
 * clearlogo, so both splashes - the pre-player cover in MainActivity, and the
 * player's own first load - had nothing to draw but the channel NAME as plain
 * text. The channel icon IS this launch's title graphic, so it is carried as
 * the clearlogo.
 *
 * Handing it over matters twice: the cover paints it pulsing (see
 * PulsingClearLogo), and the player keys its title-graphic policy off the same
 * extra - with no clearlogo it deletes the icon from the splash and prints the
 * name instead (see NativePlayerActivity.enforceTitleGraphicPolicy), so the
 * icon may not simply ride the poster it also fills.
 *
 * Blank counts as absent, so a playlist row whose logo is "" falls through to
 * the guide's icon rather than handing the image loader an empty URL.
 */
internal fun channelTitleGraphic(channelLogoUrl: String?, epgIconUrl: String?): String? =
    channelLogoUrl?.takeIf { it.isNotBlank() }
        ?: epgIconUrl?.takeIf { it.isNotBlank() }

/**
 * The TMDB id the player splash looks a chosen still up by, or null when this
 * launch has no TMDB title behind it.
 *
 * The splash is shared by on-demand playback and live channels, and this is the
 * one place that difference is answered: a channel launch carries its own id
 * namespace ("channel") whose id can be numeric, so it must never reach a TMDB
 * title's choice (see [ImageOverrides]). An add-on id TMDB does not know is
 * already rejected by [ImageOverrides.tmdbIdOf].
 */
private fun splashTmdbId(parentType: String, parentId: String): Int? =
    if (parentType == "channel") null else ImageOverrides.tmdbIdOf(parentId)

/** The two images a splash can want, as one answer. */
internal data class SplashArt(
    val clearLogoUrl: String?,
    val backdropUrl: String?
)

/**
 * The title a splash is up for, and the art it was handed.
 *
 * One shape for the three splash branches, so the fetch below is one effect
 * rather than three copies (spec 2026-12-14, F1). [key] is the map key the
 * splash reads - `type:id`, exactly as Detail reports its own art.
 */
internal data class SplashArtTarget(
    val key: String,
    val type: String,
    val id: String,
    val carriedLogo: String?,
    val carriedBackdrop: String?
)

/**
 * One art read for a splash, from the same cached TMDB record the title's own
 * page would read (spec 2026-12-14, F1).
 *
 * `fetchEnrichedMetaCached`, never the network door: a splash is the wrong
 * place to spend a TMDB request, and Detail's own resolution reads the same
 * cache entry. Null means the title has no TMDB record to draw from (an add-on
 * -only id, a channel), which every caller treats as "keep the plain title".
 *
 * Fail-soft and cancellable: it is called from a LaunchedEffect keyed on the
 * splash, so dismissing the splash cancels the read, and a failure leaves the
 * splash exactly as it is.
 */
internal suspend fun fetchSplashArt(
    context: Context,
    parentId: String,
    parentType: String
): SplashArt? {
    if (parentId.isBlank()) return null
    // No TMDB title behind this launch (a channel, an add-on-only id): nothing
    // to ask for, and the splash keeps the graphic it was handed.
    if (splashTmdbId(parentType, parentId) == null) return null
    val detail = runCatchingCancellable {
        TmdbRepository.getInstance(context)
            .fetchEnrichedMetaCached(
                imdbId = parentId,
                type = parentType.ifBlank { "movie" }
            )
    }.getOrNull() ?: return null
    return SplashArt(
        clearLogoUrl = detail.bestLogoPath()?.let(::tmdbImageOriginal),
        backdropUrl = detail.backdropPath
            ?.let { TmdbRepository.fullResBackdropUrl(TmdbRepository.BACKDROP_BASE + it) }
    )
}

/**
 * The Player screen a live channel click produces, whichever screen asked.
 *
 * One function rather than two call sites because the guide and the sports hub
 * must launch a channel IDENTICALLY - same parent type, same stream id, same
 * title graphic, same direct source - and the zap registry the player reads
 * (CH+/CH−) keys off exactly those fields. Two copies of this list would
 * drift on the first edit to either, and the failure mode is a hub launch that
 * cannot zap.
 *
 * [backups] is the one thing the two callers do NOT share, and it is the only
 * reason this takes more than one channel: a game the playlist carries on two
 * feeds hands the player both, in the matcher's own order (the chosen feed
 * first), and the player's existing source ladder walks to the next one when a
 * feed will not open. A guide click has no such list and passes none - its
 * channel is the viewer's own choice, not a match to be second-guessed.
 */
internal fun liveChannelScreen(
    channel: IptvChannel,
    backups: List<IptvChannel> = emptyList(),
    epgIconUrl: String?,
    returnTo: Screen
): Screen.Player {
    val channelName = channel.displayName.ifBlank { "Live Channel" }
    // The channel icon is the only art a channel launch has, so it is also this
    // launch's title graphic. See channelTitleGraphic.
    val poster = channelTitleGraphic(channel.logoUrl, epgIconUrl)
    val directSource = Stream(name = channelName, title = channelName, url = channel.streamUrl)

    // Each backup carries its OWN name and headers: a second feed is often a
    // different URL on a different host, and a switch that dropped the provider's
    // headers would fail exactly like the feed it is replacing.
    val backupSources = backups.map { backup ->
        Stream(
            name = backup.displayName.ifBlank { backup.name },
            title = backup.displayName.ifBlank { backup.name },
            url = backup.streamUrl,
            headers = backup.headers.takeIf { it.isNotEmpty() }
        )
    }

    return Screen.Player(
        url = channel.streamUrl,
        audioUrl = directSource.audioUrl,
        parentId = channel.id.ifBlank { channel.streamUrl },
        parentType = "channel",
        season = null,
        episode = null,
        // The channel's own id travels here too: it is what the in-player guide
        // and the zap registry know the live channel by.
        episodeStreamId = channel.id,
        itemName = channelName,
        itemPoster = poster,
        // Also the splash's title graphic, which is what makes the loading
        // screen pulse the channel logo instead of printing the channel name.
        clearLogoUrl = poster,
        startPositionMs = 0L,
        sources = listOf(directSource) + backupSources,
        streamHeaders = channel.headers,
        returnTo = returnTo
    )
}

/**
 * True when a recovered next-episode handoff names an episode this profile has
 * ALREADY finished.
 *
 * A recovered handoff exists to resume the binge on the episode that had not
 * been watched yet. One that names a finished episode is stale - the pending
 * handoff is cleared with a write that can be lost to a process kill, so an
 * old one can survive - and auto-playing it is exactly the "it started the
 * first episode I began on" report. Everything here is best-effort: any doubt
 * answers false, which keeps the recovery doing what it did before.
 */
private suspend fun recoveredEpisodeAlreadyWatched(
    context: Context,
    showId: String,
    pending: NextEpisodeResult.PendingNext
): Boolean {
    val id = showId.trim()
    if (id.isBlank()) return false
    // The handoff's stream id carries the add-on's own show id; watch-history
    // rows are canonicalized to "tt..."/"tmdb:<n>", so both flavors are tried.
    val forms = linkedSetOf(id)
    id.removePrefix("tmdb:").toIntOrNull()?.let { forms += "tmdb:$it" }
    val handoffAt = NextEpisodeResult.handoffAt(context)
    val verdict = try {
        val rows = WatchHistoryDatabase.getInstanceScoped(context)
            .watchHistoryDao()
            .getCompletedForParents(forms.toList())
            .map { row ->
                NextEpisodeHandoffRules.WatchedEvidenceRow(
                    parentId = row.parentId,
                    season = row.season,
                    episode = row.episode,
                    completedAt = row.completedAt
                )
            }
        NextEpisodeHandoffRules.watchedRecoveryVerdict(
            pendingStreamId = pending.streamId,
            pendingSeason = pending.season,
            pendingEpisode = pending.episode,
            handoffAt = handoffAt,
            rows = rows
        )
    } catch (_: Exception) {
        NextEpisodeHandoffRules.WatchedRecoveryVerdict(
            retire = false,
            row = null,
            sameShowSpace = false,
            targetEpisode = false,
            postdatesHandoff = false
        )
    }
    val evidence = verdict.row
    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
        "handoff: recovery watched retire=${verdict.retire} " +
            "pending=${com.kennyb1201.kbstream.data.player.AnimeDetect.titleIdOf(pending.streamId)} " +
            "target=${pending.season}x${pending.episode} handoffAt=$handoffAt " +
            "row=${evidence?.parentId ?: "none"} " +
            "rowEpisode=${evidence?.let { "${it.season}x${it.episode}" } ?: "none"} " +
            "rowAt=${evidence?.completedAt ?: 0L} " +
            "sameSpace=${verdict.sameShowSpace} targetMatch=${verdict.targetEpisode} " +
            "postdates=${verdict.postdatesHandoff}"
    )
    return verdict.retire
}

/**
 * B1: cold recovery waits a bounded time for the restored graph entry, then a
 * short callback grace, before it snapshots the destination or consumes. This
 * is the cold twin of the resume DEFER_PLAYER_CALLBACK grace: a recreated
 * shell's mirror-follow/restore-settle is not a newer user navigation.
 */
private suspend fun awaitColdNextEpisodeSettle(
    navController: androidx.navigation.NavHostController
): Boolean {
    val deadline = android.os.SystemClock.uptimeMillis() + NEXT_EPISODE_COLD_GRAPH_WAIT_MS
    while (navController.currentBackStackEntry == null &&
        android.os.SystemClock.uptimeMillis() < deadline
    ) {
        androidx.compose.runtime.withFrameNanos { }
    }
    if (navController.currentBackStackEntry == null) return false
    delay(NEXT_EPISODE_COLD_GRACE_MS)
    return navController.currentBackStackEntry != null
}

/**
 * The process's one activity, and the entry point the first migrated ViewModel
 * is built from (spec 2026-11-22, item 3, F1).
 *
 * The annotation changes nothing the activity itself does: it is what makes
 * `hiltViewModel()` able to resolve a `@HiltViewModel` here, so a screen can stop
 * naming a ViewModel's constructor in its default argument. Everything this
 * activity builds by hand keeps working exactly as before - the ViewModels that
 * have not moved yet still come from `viewModel()` and its default factory.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(
            com.kennyb1201.kbstream.data.settings.AppLanguage.localizedContext(newBase)
        )
    }

    // A Hilt field, not an accessor: the activity is an injection point already
    // (spec 2026-11-22, item 3), so the foreground refresh trigger reaches the
    // same AddonManager the screens are handed. Filled in before onCreate, and
    // read in onStart.
    @Inject
    lateinit var addonManager: com.kennyb1201.kbstream.data.addon.AddonManager

    @Inject
    lateinit var sportsPrewarm: SportsPrewarm


    // Kids-time accumulation is driven by KidsTimeGuard's own application-level
    // ActivityLifecycleCallbacks, NOT by this Activity's onStart/onStop. The
    // player is a separate Activity, so stopping here is what happens on every
    // playback start - reporting that as "backgrounded" froze the daily-limit
    // clock for the whole of playback. Do not reintroduce the calls.

    /// Latched by the exit dialog: while true, every key event is consumed
    /// here at the Activity level for a short settle window before
    /// finishAndRemoveTask() runs. Without this, stray key events from the
    /// EXIT press (IR remotes double-fire, held-key autorepeat) leak to the
    /// TV launcher after finish() and activate whatever icon is focused
    /// there — the "random app opens" bug. Activity-level dispatch covers
    /// all windows (including dialogs), unlike Compose modifier guards.
    @Volatile
    private var exitGuardLatched = false

    /** SourcePicker Batch I5: Back from the Settings door opened by the picker. */
    private var settingsReturnTo: Screen? = null

    fun latchExitGuard() {
        exitGuardLatched = true
    }

    /** Latched by [observeFirstFrame]: the draw listener records once. */
    private var firstFrameRecorded = false

    /**
     * A launch intent that arrived while this Activity was already running.
     *
     * `android:launchMode="singleTop"` (AndroidManifest) keeps the running
     * instance and delivers the new intent to [onNewIntent] instead of
     * re-creating the activity — and the platform's [android.app.Activity.onNewIntent]
     * does nothing at all by default. Deep-link routing lives in the compose
     * tree, which reads `activity.intent` once, when it first composes, so every
     * WARM deep link (a TV-launcher Watch Next card, an OS global-search
     * suggestion, a spoken query, a live-TV reminder tap, a new-episode alert)
     * brought the app forward and then did nothing. [onNewIntent] publishes the
     * intent here, and the tree consumes it and routes it through the same
     * function as the cold launch (see [resolveLaunchIntentRoute]).
     */
    private var incomingIntent by mutableStateOf<Intent?>(null)

    /**
     * The one-shot runtime notification prompt (see
     * [com.kennyb1201.kbstream.data.notifications.NotificationPromptRules]).
     *
     * Registered as a field because an ActivityResult launcher has to exist
     * before the activity reaches STARTED, and the answer needs no handling:
     * both alert features already re-check `canPost()` themselves, and Android
     * 13 stops re-showing the dialog after two denials anyway.
     */
    private val notificationPermissionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }

    /** One-time pill rationale shown before the system permission prompt on phone. */
    private var notificationRationale by mutableStateOf(false)

    /**
     * Asks for `POST_NOTIFICATIONS` once, when there is something to ask about.
     *
     * Both alert features are on by default, so before this a fresh install on
     * Android 13+ had them enabled, ran its checks, and had every notification
     * dropped by the system with nothing on screen to explain it. The ask is
     * spent (flag set) before the dialog opens, so a denial does not re-ask on
     * every launch; the Settings toggles remain the place to grant it later.
     */
    private fun maybeAskForNotificationPermission() {
        val granted = Build.VERSION.SDK_INT <
            com.kennyb1201.kbstream.data.notifications.NotificationPromptRules
                .POST_NOTIFICATIONS_SDK ||
            androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val anyAlertEnabled =
            com.kennyb1201.kbstream.data.settings.AppPreferences
                .getNewEpisodeNotifications(this) ||
                com.kennyb1201.kbstream.data.settings.AppPreferences
                    .getLiveReminderNotifications(this)
        val ask = com.kennyb1201.kbstream.data.notifications.NotificationPromptRules
            .shouldAsk(
                sdkInt = Build.VERSION.SDK_INT,
                granted = granted,
                alreadyAsked = com.kennyb1201.kbstream.data.settings.AppPreferences
                    .getNotificationPermissionAsked(this),
                anyAlertEnabled = anyAlertEnabled
            )
        if (!ask) return
        if (com.kennyb1201.kbstream.FormFactor.isTv) {
            // The system prompt is shown immediately on TV, so that spends the ask.
            com.kennyb1201.kbstream.data.settings.AppPreferences
                .setNotificationPermissionAsked(this, true)
            runCatching {
                notificationPermissionLauncher.launch(
                    android.Manifest.permission.POST_NOTIFICATIONS
                )
            }
        } else {
            // Dismissing this rationale must NOT spend the one ask.
            notificationRationale = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Keep `intent` current too: the cold-launch path reads it, and the
        // activity is re-created (configuration change, the theme/profile
        // `recreate()`) after a warm launch — the extras have to survive that.
        setIntent(intent)
        incomingIntent = intent
        // Recorded HERE, before the compose routers see it (spec 2026-11-14, F1).
        // Kenny's 0.9.310 attempts left no line anywhere and the paste said "recent
        // errors: none this session": an arrival the tree never routes still has to
        // leave a shape, because that is what separates a redirect the browser
        // never delivered from one this app refused.
        recordOAuthArrival(warm = true, link = intent.data?.toString())
    }

    /**
     * One shape-only arrival record (see [OAuthTrace] - never a value).
     *
     * Non-OAuth deep links (a title, a launcher suggestion) are skipped: they are
     * ordinary use, and S6 asks that ordinary use adds no `oauth` lines. A null
     * link IS recorded, because "something opened the app with no data" is exactly
     * the line that names a vanished redirect.
     */
    private fun recordOAuthArrival(warm: Boolean, link: String?) {
        if (link != null && !OAuthTrace.isOAuthLink(link)) return
        CrashReporter.recordEvent("oauth", OAuthTrace.arrivalLine(warm, link))
    }

    /**
     * Hands the pending warm-launch intent to the compose tree, exactly once.
     *
     * Cleared on read rather than kept: a deep link is a handoff, not state, so
     * nothing lingers to re-fire if [AppRoot] re-enters composition (the
     * cold-launch effect runs once per activity; this one is keyed on the intent
     * it carries).
     */
    fun consumeIncomingIntent(): Intent? = incomingIntent.also { incomingIntent = null }

    // androidx.core marks ComponentActivity.dispatchKeyEvent @RestrictedApi
    // ("same library group"), which an app cannot satisfy however it calls it.
    // The call is `super`, from an override of the same method: the ordinary
    // way to see a key before the view tree does, and deliberate here (the
    // exit guard above has to catch keys aimed at a dialog's window too).
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (exitGuardLatched) {
            // Consume everything: both DOWN and UP of any in-flight press.
            return true
        }
        // Press-to-picture (see InputLatency). Taken here because this is the one
        // place every press passes through, on every screen, before any node can
        // consume it - so a press that never moves focus is still measured, and
        // one number compares Home with the screens that feel fine. The frame
        // behind the press is posted now and read by the next Choreographer
        // callback, which is the first frame that press could have produced.
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            com.kennyb1201.kbstream.data.reporting.InputLatency.keyDown(
                System.nanoTime(),
                event.keyCode
            )
            // Round 2 D1: only D-pad navigation keys are input samples; volume,
            // power and menu keys must not appear in the press ring.
            if (com.kennyb1201.kbstream.data.reporting.InputLatency.isDpadKey(event.keyCode)) {
                if (event.repeatCount == 0) {
                    com.kennyb1201.kbstream.data.reporting.InputLatency.press(System.nanoTime())
                } else {
                    com.kennyb1201.kbstream.data.reporting.InputLatency.repeat(System.nanoTime())
                }
                android.view.Choreographer.getInstance().postFrameCallback(inputLatencyFrame)
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val nowNs = System.nanoTime()
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                com.kennyb1201.kbstream.data.reporting.InputLatency.touch(System.nanoTime())
                com.kennyb1201.kbstream.data.reporting.InputLatency.touchMotion(nowNs)
                android.view.Choreographer.getInstance().postFrameCallback(inputLatencyFrame)
            }
            android.view.MotionEvent.ACTION_MOVE ->
                com.kennyb1201.kbstream.data.reporting.InputLatency.touchMotion(nowNs)
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL ->
                com.kennyb1201.kbstream.data.reporting.InputLatency.touchEnd(nowNs)
        }
        return super.dispatchTouchEvent(ev)
    }

    /** One reusable callback: a press posts it, the next frame consumes it. */
    private val inputLatencyFrame = android.view.Choreographer.FrameCallback {
        com.kennyb1201.kbstream.data.reporting.InputLatency.frame(System.nanoTime())
    }

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        com.kennyb1201.kbstream.data.reporting.ProcessStartTrace.markReason("activity")
        // The manifest's theme is the launch splash (@style/Theme.KBStream.Splash),
        // which is what the system paints between the launcher and this app's
        // first composed pixel: the void with the brass mark centred on it.
        // It is ONLY that frame - the window the activity actually runs in is
        // the ordinary theme, and everything from the first composition is the
        // Compose splash (LaunchSplash), which paints the same mark at the same
        // size on the same background. Swapped back here, before the
        // superclass builds the window, so the splash theme is never inherited
        // by a dialog, a popup or a screen.
        // The launchGap's own split (2026-12-03), stamped before anything of
        // ours runs: the 19:26 paste read `launchGap=3642ms` with
        // `appCreate=594ms` (3.5x its usual 168ms) and a RUNNING_CRITICAL trim
        // in the same session, so the next capture has to say how much of that
        // gap is the platform launching this activity and how much is the work
        // at the top of this method. Entry gap first, then the same window
        // measured again after super.onCreate - the difference is ours.
        com.kennyb1201.kbstream.data.reporting.PerfTrace
            .sinceAppCreateDoneMs()
            .takeIf { gap -> gap >= 0L }
            ?.let { gap ->
                com.kennyb1201.kbstream.data.reporting.PerfTrace
                    .recordLaunch("startup.activityEntry", gap)
            }
        setTheme(R.style.Theme_KBStream)
        // A phone clears the manifest's landscape lock before the window exists;
        // on TV this returns without touching the activity. See FormFactor.
        FormFactor.applyOrientation(this)
        super.onCreate(savedInstanceState)
        // Keydown -> focus-gain sampling for the input-lag audit. View focus
        // changes are disregarded (B5): Compose focus nodes report their own
        // steps through TrackFocusSteps, so a raw View focus is not a viewer
        // focus move and must not close the sample.
        com.kennyb1201.kbstream.data.reporting.InputLatency.requireTouchForScroll()
        runCatching {
            window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
                if (newFocus != null && newFocus !is android.view.View) {
                    com.kennyb1201.kbstream.data.reporting.InputLatency.focusGain(System.nanoTime())
                }
            }
        }
        // Application.onCreate → this activity's create: the part of the
        // launch the user actually waits on before the first frame. A
        // cumulative figure rather than a phase delta, so it is recorded here
        // instead of through recordStartupPhase — but it is still LOGGED, or
        // `adb logcat -s STARTUP` would show only three of the four phases.
        //
        // FIRST create only (recordLaunch), because the figure is cumulative:
        // this activity is re-created on a configuration change, on the
        // theme/profile `recreate()`, and whenever the user comes back to Home
        // from the player, and on every one of those a plain record() would
        // write the session's whole elapsed time down as a startup cost.
        val sinceAppStartMs =
            com.kennyb1201.kbstream.data.reporting.PerfTrace.sinceAppStartMs()
        if (
            sinceAppStartMs >= 0 &&
            com.kennyb1201.kbstream.data.reporting.PerfTrace
                .recordLaunch("startup.mainCreate", sinceAppStartMs)
        ) {
            Log.w(
                TAG_STARTUP,
                "startup.mainCreate=${sinceAppStartMs}ms " +
                    "sinceAppStart=${sinceAppStartMs}ms"
            )
        }

        // The other half of the launch window (spec 2026-12-02).
        //
        // `startup.mainCreate` is Application.onCreate to here; `startup.appCreate`
        // is the Application's own synchronous body; this is what is left - the
        // platform's work between the two, which is where the ContentProvider
        // initialisers run (WorkManager's is no longer one of them, see the
        // manifest). The 13:10 paste read 42525ms for the whole window with every
        // Application step under 6s, so the next paste has to say which of the
        // two halves those seconds are in rather than assume it.
        //
        // recordLaunch, never record: this runs on EVERY MainActivity create, and
        // the figure is elapsed-PROCESS time. Recorded plainly it lands from a
        // return-from-player or a recreate too, where it is the whole session - the
        // 15:41 paste read `startup.launchGap=162753ms` beside `mainCreate=3764ms`
        // for exactly that reason, and put the artifact at the head of the slowest
        // list. Same guard as mainCreate above, which is why the two can be read
        // against each other.
        com.kennyb1201.kbstream.data.reporting.PerfTrace
            .sinceAppCreateDoneMs()
            .takeIf { gap -> gap >= 0L }
            ?.let { gap ->
                com.kennyb1201.kbstream.data.reporting.PerfTrace
                    .recordLaunch("startup.launchGap", gap)
            }

        WindowCompat.setDecorFitsSystemWindows(
            window,
            false
        )

        // Launch, rebuild - or a RETURN from another app? Read before anything
        // composes, because the app shell's saveable state has to know which
        // one it is restoring into (see AppRoot's `coldLaunch`, and
        // [isColdLaunch] for the decision itself).
        //
        // `savedInstanceState` is the phone's half: a create handed the kept
        // task's state is the system having killed this process while the app
        // was backgrounded, not the viewer starting it. Gating that restore to
        // Who's Watching is what made every app switch reopen the picker. A
        // television ignores the argument (see isColdLaunch), so its launch
        // gate is unchanged.
        val coldLaunch = isColdLaunch(
            shellStarted = shellStarted,
            isTv = FormFactor.isTv,
            hasSavedState = savedInstanceState != null
        )
        // A launcher relaunch that re-creates this activity in a resident
        // process is a warm entry, not a launch and not a configuration
        // rebuild. The saved-state check keeps rotation/density/theme rebuilds
        // out; the plain-intent check keeps deep links, cards, widgets, OAuth
        // returns and search routes out (they route immediately, no cover).
        val launcherRelaunch = shellStarted &&
            savedInstanceState == null &&
            isPlainLauncherIntent(
                action = intent.action,
                categories = intent.categories,
                hasData = intent.data != null,
                hasExtras = intent.extras?.isEmpty() == false
            )
        shellStarted = true

        // Establish the active profile BEFORE the first composition. The
        // theme seed inside setContent reads PROFILE-SCOPED prefs (AMOLED /
        // pure-black live under "<profileId>.kbstream_player_prefs"); with
        // init still pending, that read resolved the legacy global store
        // (toggle=false) and the app launched with the regular palette —
        // AMOLED only "kicked in" after visiting Settings, whose own read
        // then mirrored the correct scoped value into the live theme state.
        // Isolated: a corrupt prefs blob or unexpected throw here used to be
        // a guaranteed no-launch (black screen → launcher). With the guard
        // the app still starts (profiles may be empty → runs unsigned-in as
        // the legacy global store) instead of dying.
        val preCompositionStartedMs = android.os.SystemClock.elapsedRealtime()
        // Batch A: join onboarding/profiles/active/sync keyring BEFORE the
        // first composition. The window splash covers this window; the main
        // thread never serves an empty identity default while the real value
        // is still decoding.
        runCatching {
            com.kennyb1201.kbstream.data.sync.IdentityPreload.join(applicationContext)
        }.onFailure {
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                it, mapOf("source" to "activity_create_identity_preload")
            )
        }
        runCatching {
            com.kennyb1201.kbstream.data.sync.ProfileManager.init(applicationContext)
        }.onFailure {
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                it, mapOf("source" to "activity_create_profile_init")
            )
        }
        // A8: recover a pre-restore snapshot retained by a restore that failed
        // after commit. The identity stores are loaded now; run off the main
        // thread so a large restore rollback never blocks first composition.
        runCatching {
            Thread({
                runCatching {
                    kotlinx.coroutines.runBlocking {
                        com.kennyb1201.kbstream.data.backup.BackupManager
                            .recoverInterruptedRestore(applicationContext)
                    }
                }
            }, "backup-restore-recovery").apply { isDaemon = true }.start()
        }

        // Kids Mode time guard: owns daily-limit/bedtime tracking and the
        // lock overlay state. It registers its own application-level lifecycle
        // callbacks, so accumulation follows the PROCESS being foregrounded
        // (playback included) instead of this Activity alone.
        runCatching {
            com.kennyb1201.kbstream.data.sync.KidsTimeGuard.start(applicationContext)
        }.onFailure {
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                it, mapOf("source" to "activity_create_kids_guard")
            )
        }

        // The synchronous disk work that has to finish before anything can be
        // composed: the profile store plus the kids-time guard. Timed as one
        // phase because both sit between this activity's create and the first
        // composition, which is exactly the window a "the app is slow to come
        // back from the player" report cannot attribute.
        recordStartupPhase("startup.preComposition", preCompositionStartedMs)

        // The launch window's own background, before anything is composed.
        // The theme's static `colorBackground` cannot follow the AMOLED toggle,
        // so the window used to disagree with the first frame in BOTH
        // directions - pure black under an ordinary launch (a black window on
        // every screen, not just Home) and the ordinary void under an AMOLED
        // one. Match the window to the token the app shell paints.
        window.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(
                com.kennyb1201.kbstream.ui.theme.themeVoidWindowColor(this)
            )
        )

        // Notification permission is asked AFTER onboarding completes (see the
        // composed trigger below), never over the splash or first-run screen.

        val composeStartedMs = android.os.SystemClock.elapsedRealtime()
        setContent {
            // E5: a language/region synced from another device repaints this
            // device without a manual restart.
            androidx.compose.runtime.LaunchedEffect(Unit) {
                var seenInitial = false
                com.kennyb1201.kbstream.data.settings.AppLanguage.localeArrivals.collect {
                    if (seenInitial) recreate() else seenInitial = true
                }
            }
            // Sync the AMOLED toggle into the theme's live state BEFORE the
            // first composition so launch already paints the right palette.
            com.kennyb1201.kbstream.ui.theme.refreshThemeMirrors(this)
            KBStreamTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { testTagsAsResourceId = true }
                ) {
                    // Safe area for a FINGER, not for a TV: the window is
                    // edge-to-edge (setDecorFitsSystemWindows(false)) because
                    // the TV shell wants the full panel, and a television has
                    // no status or navigation bar for content to slide under.
                    // A phone does: without this every phone screen drew its
                    // first row under the clock and its last row under the
                    // gesture bar. The padding is applied here, once, rather
                    // than in twenty screen files - and only on the phone, so
                    // the TV layout is byte-for-byte what it was.
                    //
                    // displayCutout is unioned in because systemBars does not
                    // reserve the notch area in landscape.
                    val mobileSafeArea = if (
                        com.kennyb1201.kbstream.FormFactor.isTv
                    ) {
                        Modifier
                    } else {
                        Modifier.windowInsetsPadding(
                            WindowInsets.systemBars.union(WindowInsets.displayCutout)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(mobileSafeArea)
                            // Insets-based IME handling app-wide: with
                            // adjustResize, every screen's fields (sign-in,
                            // API keys, addon URLs, profile names) stay above
                            // the keyboard via insets — no legacy window pan,
                            // which landed the scroll at the column bottom when
                            // the keyboard dismissed.
                            .imePadding()
                    ) {
                        // One transient-feedback channel for the whole shell.
                        // The host is the Box's LAST child so a message draws
                        // above whatever screen is showing — including
                        // onboarding, which AppRoot returns early for and which
                        // would otherwise skip a host placed inside AppRoot.
                        val kbFeedback = rememberKBFeedbackState()
                        CompositionLocalProvider(LocalKBFeedback provides kbFeedback) {
                            // The shell's ONE read of the synced-pref revision and
                            // of the image-override mirror. Both used to be
                            // collected by every poster tile - a 24-card rail
                            // opened 24 subscriptions on the same StateFlows and
                            // opened the mirror's load per tile.
                            val appPosterMenuHost =
                                com.kennyb1201.kbstream.ui.components.rememberPosterMenuHostState()
                            androidx.compose.runtime.LaunchedEffect(Unit) {
                                com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.collect {
                                    appPosterMenuHost.clearForShellReset()
                                }
                            }
                            androidx.compose.runtime.CompositionLocalProvider(
                                com.kennyb1201.kbstream.ui.components.LocalPosterMenuHost
                                    provides appPosterMenuHost
                            ) {
                                PosterTileHost {
                                    AppRoot(
                                        incomingIntent = incomingIntent,
                                        onIncomingIntentConsumed = { consumeIncomingIntent() },
                                        coldLaunch = coldLaunch,
                                        launcherRelaunch = launcherRelaunch
                                    )
                                }
                                com.kennyb1201.kbstream.ui.components.PosterMenuHost(
                                    state = appPosterMenuHost,
                                    tv = com.kennyb1201.kbstream.FormFactor.isTv
                                )
                            }
                        }
                        com.kennyb1201.kbstream.ui.settings.TrackerBackfillAskHost()
                        KBFeedbackHost(state = kbFeedback)
                        if (notificationRationale) {
                            NotificationRationaleDialog(
                                onAllow = {
                                    notificationRationale = false
                                    com.kennyb1201.kbstream.data.settings.AppPreferences
                                        .setNotificationPermissionAsked(this@MainActivity, true)
                                    runCatching {
                                        notificationPermissionLauncher.launch(
                                            android.Manifest.permission.POST_NOTIFICATIONS
                                        )
                                    }
                                },
                                onDismiss = { notificationRationale = false }
                            )
                        }
                    }
                }
            }
        }
        recordStartupPhase("startup.setContent", composeStartedMs)
        observeFirstFrame()
        // The frame meter's third half (2026-11-21): where a metered gesture's
        // frames spent their time. Installed here because a Window is the only
        // thing FrameMetrics can be read from, and this is the window every
        // scroll and walk is measured in - the player is a separate Activity and
        // has its own frame-rate work. See FrameMetricsMeter.
        com.kennyb1201.kbstream.data.reporting.FrameMetricsMeter.install(window)
    }

    /**
     * Foreground trigger for the add-on manifest auto-update.
     *
     * The automatic path used to have exactly two drivers: the launch hook in
     * Application.onCreate and a daily WorkManager job. On a TV box neither is
     * dependable on its own - the process is NOT recreated between sessions
     * (the launcher can sit in front of a warm process for weeks, so the launch
     * hook never fires again), and periodic work is subject to Doze / App
     * Standby, which on Fire OS can stretch a 24 h request into days. The
     * result was the report this fixes: "my addons never update automatically,
     * but pressing Refresh addons finds the new catalogs straight away".
     *
     * Returning to the app is the reliable cadence, because it is the one event
     * that happens exactly when a user is about to look at those catalogs. The
     * pass is throttled inside the manager (6 h, shared with the launch hook and
     * the worker), so a viewer flipping in and out of the app pays one prefs
     * read rather than a manifest fetch.
     */
    override fun onStart() {
        super.onStart()
        runCatching {
            com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.retryPersist(this)
        }
        runCatching {
            addonManager
                .refreshInstalledAddonsSoon()
        }.onFailure { error ->
            // Never let a refresh trigger take the Activity down: this runs on
            // every return from the launcher.
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                error,
                mapOf("source" to "activity_start_addon_refresh")
            )
        }
    }

    /**
     * The hand-off outlives a configuration change, never the activity it was
     * pressed in: a shell torn down for good must not leave a press waiting for
     * a composition that will not come (see [HandoffMemory]). Re-creation is the
     * one destroy that is not an end, and the platform says so - which is also
     * why the store is not cleared from composition teardown, where a re-create
     * is indistinguishable from a finish.
     */
    override fun onDestroy() {
        if (!isChangingConfigurations) HandoffMemory.forget()
        super.onDestroy()
    }

    /**
     * The first frame is when the launch is over for the user — and it is the
     * one number the frame-timing warnings in logcat ("Skipped 39 frames!",
     * "Davey! duration=923ms") cannot attribute to anything. Recorded once,
     * from the decor view's first draw, so a single capture reads:
     *
     *   STARTUP preComposition=… setContent=… firstFrame=… sinceAppStart=…
     *
     * A slow preComposition means prefs/store work (make it lazy), a slow
     * setContent means the tree being built on the main thread, and a slow
     * firstFrame with a fast setContent means layout/draw.
     */
    private fun observeFirstFrame() {
        val decor = window.decorView
        val startedMs = android.os.SystemClock.elapsedRealtime()
        val observer = decor.viewTreeObserver
        observer.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                if (firstFrameRecorded) return
                firstFrameRecorded = true
                // Detach from the next message: removing a listener from
                // inside its own callback mutates the list being dispatched.
                //
                // Guarded because the captured observer can DIE before this
                // posted runnable runs: detaching/re-attaching the decor view
                // (a configuration change, a window re-add) swaps in a fresh
                // ViewTreeObserver, and calling removeOnDrawListener on the
                // old, dead one throws
                // IllegalStateException("This ViewTreeObserver is not alive,
                // call getViewTreeObserver() again"). That is fatal and took
                // the process down on the first frame of launch (Sentry
                // ANDROID-B, release 0.2.4257). A dead observer's listener
                // list is gone with it, so there is nothing left to remove
                // when it is not alive.
                decor.post {
                    runCatching {
                        if (observer.isAlive) {
                            observer.removeOnDrawListener(this)
                        }
                    }
                }
                recordStartupPhase("startup.firstFrame", startedMs)
            }
        })
    }

    /**
     * One startup phase, into both the diagnostics perf ring and a logcat
     * line, so a plain `adb logcat --pid=$(pidof …)` capture is enough to see
     * where a launch spends its time.
     */
    private fun recordStartupPhase(label: String, startedMs: Long) {
        val tookMs = android.os.SystemClock.elapsedRealtime() - startedMs
        com.kennyb1201.kbstream.data.reporting.PerfTrace.record(label, tookMs)
        Log.w(
            TAG_STARTUP,
            "$label=${tookMs}ms sinceAppStart=" +
                "${com.kennyb1201.kbstream.data.reporting.PerfTrace.sinceAppStartMs()}ms"
        )
    }

    /** Startup phase lines, deliberately separate from the screen tags. */
    private companion object {
        const val TAG_STARTUP = "STARTUP"

        /**
         * Whether an activity in THIS process has already built the app shell.
         *
         * The launch gate opens on Who's Watching whenever the device holds
         * profiles, and it does that from the screen state's own restore path —
         * which cannot tell a launch from a rebuild. A configuration change
         * (a phone rotating, a TV switching display mode, the theme/profile
         * `recreate()`) re-creates this activity in the same process and
         * restores that state, so every rotation reopened the picker over
         * whatever the viewer was doing. The first create of the process is the
         * launch; later ones keep the screen they saved. Process death clears
         * this with the rest of the process, so a restored app still starts
         * under a chosen identity.
         */
        @Volatile
        private var shellStarted = false
    }

@OptIn(ExperimentalSharedTransitionApi::class)
/**
 * Mounts the shared-element registry only while the hero flight can run.
 *
 * `SharedTransitionLayout` installs a lookahead scope, which costs an extra
 * measure pass over everything inside it — here the whole app shell, because
 * the layout has to enclose the screen switch for a rail poster and the Detail
 * hero to share one registry. Under reduced motion the flight is already inert
 * (the composition local below is null, so every hero modifier is a no-op), and
 * paying for a lookahead scope while nothing can fly is pure cost on these
 * low-memory boxes. So that path skips the layout outright and hands its
 * content a null scope.
 *
 * A wrapper rather than an inline `if` in AppRoot: the content it wraps is the
 * entire screen switch, and taking the scope as a parameter keeps that block
 * where it was instead of re-indenting it.
 */
@Composable
private fun HeroTransitionHost(
    enabled: Boolean,
    content: @Composable (SharedTransitionScope?) -> Unit
) {
    if (enabled) {
        SharedTransitionLayout {
            content(this)
        }
    } else {
        content(null)
    }
}

@Composable
fun AppRoot(
    /**
     * A deep link delivered while this activity was already running (see
     * [MainActivity.onNewIntent]); null on a cold launch, where the same extras
     * come off `activity.intent` below.
     */
    incomingIntent: Intent?,
    /** Called once [incomingIntent] has been routed, so it cannot re-fire. */
    onIncomingIntentConsumed: () -> Unit,
    /**
     * True only for the first activity create in this process (see
     * `MainActivity.shellStarted`). A re-create that keeps the same session -
     * a density or uiMode change, a theme/profile `recreate()` - restores the
     * shell's screen, and that restore is not a launch: gating it back to
     * Who's Watching is what made a phone rotation leave the screen the viewer
     * was on. (A rotation no longer re-creates this activity - orientation is in
     * its manifest `configChanges`, so the splash can be held sideways without
     * losing its in-flight autoplay.)
     */
    coldLaunch: Boolean = true,
    /**
     * True when this create was a plain launcher relaunch into the resident
     * process (see MainActivity.onCreate). The warm beat is gated on the pure
     * eligibility rule plus reduced motion below.
     */
    launcherRelaunch: Boolean = false
) {

    // Persisted across process death: Android can kill a backgrounded TV app,
    // and without a Saver the app would come back on Home instead of the
    // detail/streams screen the user was on. The Saver encodes the current
    // Screen as JSON; anything unparseable falls back to Home.
    //
    // Profile gating rides in that same saver, so the entry screen is decided
    // BEFORE anything composes: with profiles on the device the launch opens on
    // Who's Watching (each session starts under a chosen identity), and only a
    // profile-less install opens on Home. A rebuild inside the same process (a
    // phone rotating, a theme/profile recreate) restores the saved screen
    // instead - see `coldLaunch`. init() already ran in onCreate; this
    // is just the "which screen do we open on" read. It used to be a
    // LaunchedEffect beside this state, which runs a frame AFTER the first
    // composition — so Home composed, its rail loaders started, and its empty
    // placeholder rails flashed underneath the picker that then replaced it.
    val liveProfiles by com.kennyb1201.kbstream.data.sync.ProfileManager.profiles
        .collectAsStateWithLifecycle()
    val profilesUnreadable by com.kennyb1201.kbstream.data.sync.ProfileManager.profilesUnreadable
        .collectAsStateWithLifecycle()
    val identityState by com.kennyb1201.kbstream.data.sync.IdentityPreload.state
        .collectAsStateWithLifecycle()
    val profileLoadState by com.kennyb1201.kbstream.data.sync.ProfileManager.loadState
        .collectAsStateWithLifecycle()
    val activeProfileLive by com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
        .collectAsStateWithLifecycle()
    val identityView = identityGateView(identityState, profileLoadState)
    val identityReady = identityView == IdentityGateView.READY
    val profilesExist = liveProfiles.isNotEmpty() || profilesUnreadable || remember {
        com.kennyb1201.kbstream.data.sync.ProfileManager.hasProfiles(applicationContext)
    }
    // Whether a launch opens on Who's Watching, or goes straight into the last
    // used profile (Settings → Profiles → "Who's Watching on launch").
    // Device-local, read once: this is a launch-time decision, and flipping the
    // row from Settings re-creates nothing by itself.
    //
    // A PIN still forces the picker: the code is entered THERE (see
    // ProfilePickerScreen), so skipping it would silently unlock a protected
    // profile. The toggle only decides the no-PIN case.
    // Reactive (A2): a late profile/vault decode that reveals a PIN must
    // re-open the picker gate, never leave Home running ungated.
    val launchProfileHasPin = activeProfileLive
        ?.let { com.kennyb1201.kbstream.data.sync.ProfileManager.hasPin(it) } == true
    val identityFailed = identityView == IdentityGateView.FAILED
    val pickerSettingEnabled = remember {
        com.kennyb1201.kbstream.data.settings.AppPreferences
            .getShowProfilePicker(applicationContext)
    }
    val showProfilePicker = launchProfileHasPin || profilesUnreadable ||
        identityFailed || pickerSettingEnabled
    // ── The one owner of navigation (spec: navcompose, F5) ────────────────
    //
    // The graph owns the destination. The shell no longer keeps a Screen to
    // restore - the controller restores its own stack - and [NavSeam] is the
    // translation: `screen = …` navigates, `screen` mirrors the graph back for
    // the shell-level readers (the bar, the exit gate, the splash).
    //
    // The launch gate is applied to the STACK now instead of to a saved value.
    // A cold launch with profiles on the device must open on Who's Watching and
    // discard whatever the graph restored - that is what `launchScreenSaver` did
    // to the saved Screen, and it is the same predicate, with the TV/phone split
    // already inside `isColdLaunch`. The discard itself is beside the host.
    val pickerOnLaunch = profilesExist && coldLaunch && showProfilePicker
    // UI consumes Loading/Ready/Failed: until the identity gate is READY the
    // shell opens on the picker gate, including the reachable FAILED state.
    val launchEntry: Screen =
        if (identityGateNeedsPicker(identityView, pickerOnLaunch)) {
            Screen.ProfilePicker()
        } else {
            Screen.Home
        }
    val navController = androidx.navigation.compose.rememberNavController()
    val navSeam = remember(navController) { NavSeam(navController, launchEntry) }
    var screen by navSeam

    // Which profile this run of the app may attribute a BACKGROUND write to
    // (see ProfileSession). The picker means "not chosen yet" - a cold launch
    // left sitting there has no session - while a launch that skips it means
    // the active profile IS the session, because that is the door the app was
    // configured to open. The persisted active id is never enough on its own:
    // it survives a cold launch, and it is what a headless worker reads.
    val profilePickerOnScreen = screen is Screen.ProfilePicker
    var identityGateSettled by rememberSaveable { mutableStateOf(false) }
    val pickerRequired = launchProfileHasPin || profilesUnreadable || identityFailed
    LaunchedEffect(identityView, pickerRequired, pickerOnLaunch) {
        val move = identityGateMove(
            view = identityView,
            pickerRequired = pickerRequired,
            onPicker = screen is Screen.ProfilePicker,
            gateSettled = identityGateSettled,
            pickerOnLaunch = pickerOnLaunch
        )
        when (move) {
            IdentityGateMove.TO_PICKER -> screen = Screen.ProfilePicker()
            IdentityGateMove.TO_HOME -> screen = Screen.Home
            IdentityGateMove.NONE -> Unit
        }
        if (identityView == IdentityGateView.READY && !pickerRequired) {
            identityGateSettled = true
        }
    }
    LaunchedEffect(profilePickerOnScreen, profilesExist, showProfilePicker) {
        com.kennyb1201.kbstream.data.sync.ProfileSession.enter(
            when {
                !profilesExist -> null
                profilePickerOnScreen -> null
                else -> com.kennyb1201.kbstream.data.sync.ProfileManager
                    .activeProfile.value?.id
            }
        )
    }

    // Re-mirror the theme toggles on every active-profile change: AMOLED /
    // pure-black are profile-scoped prefs backing live theme state, and the
    // switch path (picker / profile editor) never touched the mirrors — the
    // new profile's palette only appeared after opening Settings.
    val themeMirrorContext = LocalContext.current
    LaunchedEffect(Unit) {
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.collect {
            com.kennyb1201.kbstream.ui.theme.refreshThemeMirrors(themeMirrorContext)
            // A3: never leave the outgoing profile's zap lineup armed after a switch.
            com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry.clear()
        }
    }

    // PO-token warming is trigger-driven only (Batch H, fifth sweep): the hero
    // and Detail call prewarmPoTokens when a trailer-capable surface is shown.
    // A cold launch no longer pays for an embed page before the viewer asks
    // for a trailer.

    // Guard against the autoplay loop: StreamsScreen auto-selects the top
    // stream once, which navigates to the player. When the user backs OUT of
    // the player, the return-to-streams navigation re-runs the streams loader,
    // whose autoplay would otherwise relaunch the player immediately — trapping
    // the user in player -> back -> loading -> player. Remember the target that
    // has already auto-played and skip autoplay for it from then on (a manual
    // source pick still works; a fresh target still autoplays).
    var autoPlayedStreamKeys by rememberSaveable {
        mutableStateOf(listOf<String>())
    }

    // Collapses the screen transitions below to an instant cut when the user
    // has asked the platform to reduce motion.
    val transitionMs = screenTransitionMs(rememberReducedMotion())

    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    // The activity this composition is hosted in. Asked for through
    // LocalActivity rather than by casting the Context: a Context is not
    // guaranteed to BE an Activity (ContextCastToActivity), and a themed
    // context wrapper is exactly the case where the cast quietly returns null.
    // Both users of it - the launch-intent read below and the pre-playback
    // orientation hold - want the real window.
    val hostActivity = LocalActivity.current

    // First-run onboarding: shown over the app until the user taps
    // "Start Browsing". The flag lives in SharedPreferences so it survives
    // restarts and process death (and restoring a saved screen can't skip it).
    // B1: no rememberSaveable pin. The identity gate has already joined the
    // store before composition; if a cold fallback is still decoding, re-read
    // on load complete rather than freezing the first default for the session.
    val onboardingLoadedAtStart = remember { OnboardingPrefs.isLoaded(context) }
    var onboardingComplete by remember {
        mutableStateOf(
            if (onboardingLoadedAtStart) OnboardingPrefs.isComplete(context) else false
        )
    }
    LaunchedEffect(onboardingLoadedAtStart) {
        if (!onboardingLoadedAtStart) {
            OnboardingPrefs.awaitLoaded(context)
            onboardingComplete = OnboardingPrefs.reRead(context)
        }
    }
    var onboardingCommitFailed by remember { mutableStateOf(false) }
    var onboardingReplay by rememberSaveable { mutableStateOf(false) }
    val replayOnboarding by com.kennyb1201.kbstream.ui.onboarding.OnboardingReplayTrigger.requested
        .collectAsStateWithLifecycle()
    LaunchedEffect(replayOnboarding) {
        if (replayOnboarding) {
            com.kennyb1201.kbstream.ui.onboarding.OnboardingReplayTrigger.clear()
            onboardingReplay = true
            screen = Screen.Home
        }
    }
    // Ask for notification permission once onboarding is done and Home is on
    // screen; never on the launch path over splash/onboarding. A dismissed
    // phone rationale leaves the flag unspent, so the next launch can ask again.
    var notificationPromptTriggered by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(onboardingComplete, screen, notificationPromptTriggered) {
        if (onboardingComplete && screen is Screen.Home && !notificationPromptTriggered) {
            notificationPromptTriggered = true
            maybeAskForNotificationPermission()
        }
    }

    // What the viewer has typed into the onboarding account form but not yet
    // sent. Hoisted ABOVE the onboarding branch below for one reason: that
    // branch composes the welcome screen only while Home is the current screen,
    // so tapping any setup hand-off (Add-ons, Live TV, Simkl) disposed the
    // panel - and, with it, the fields the panel itself `remember`ed. Typing a
    // password, tapping "Add Add-ons" to check something first and coming back
    // meant retyping both (onboarding C1). Both form factors read and write
    // these two.
    //
    // Plain `remember`, deliberately not `rememberSaveable`: that would write a
    // typed password into the activity's saved state, which the system persists
    // to disk when a backgrounded process is killed - the one place this app
    // keeps no secret. Nothing is lost by it: MainActivity declares orientation
    // in its manifest configChanges, so a rotation does not re-create it, and
    // the hand-off round trip this state exists for never leaves this
    // composition.
    var onboardingEmail by remember { mutableStateOf("") }
    var onboardingPassword by remember { mutableStateOf("") }

    // Leaving first-run onboarding for any setup screen drops the typed
    // password, so it cannot survive an Add-ons/Simkl/Trakt/Guide round trip.
    LaunchedEffect(onboardingComplete, screen) {
        if (!onboardingComplete && screen !is Screen.Home && onboardingPassword.isNotEmpty()) {
            onboardingPassword = ""
        }
    }

    // ----------------------------------------------------------------- launch
    // splash (see LaunchSplash / launchSplashDecision)
    //
    // The branded frame that covers the two beats that used to show raw
    // loading: the void window before the first composition (the launch theme
    // paints that one) and the placeholder rails while Home's catalogs load.
    //
    // Armed for the launch and LATCHED off the moment the content it stands in
    // front of is ready. Readiness is the normal exit; the one deliberate timer
    // exception is the cold-open brand floor (2.65s, animation enabled), so the
    // entrance is actually seen; a plain launcher re-entry into the resident
    // process gets the shorter warm greeting floor (1.35s, one compressed
    // 1.25s reveal plus a brief hold). A profile pick re-arms it, since
    // choosing an identity is an entry into Home.
    val splashReducedMotion = rememberReducedMotion()
    val warmLauncherOnCreate = launcherRelaunch &&
        launchSplashWarmEligible(
            plainLauncherIntent = true,
            residentProcess = true,
            reducedMotion = splashReducedMotion
        )
    var splashArmed by rememberSaveable { mutableStateOf(true) }
    // How the beat paints, chosen at arm time and never changed mid-beat.
    var splashMode by rememberSaveable {
        mutableStateOf(
            if (warmLauncherOnCreate) {
                LaunchSplashMode.ANIMATED_WARM
            } else {
                LaunchSplashMode.ANIMATED_COLD
            }
        )
    }
    // Deliberately NOT saveable: `splashArmed` is the latch, and it is restored
    // across a re-create, so a restored target could never show anything. It is
    // re-derived from the launch gate below and set outright by a profile pick.
    var splashTarget by remember(coldLaunch, showProfilePicker) {
        mutableStateOf(
            if (profilesExist && coldLaunch && showProfilePicker) {
                LaunchSplashTarget.PROFILE_PICKER
            } else {
                LaunchSplashTarget.HOME
            }
        )
    }

    // Bumped by every re-arm, so the failsafe below starts over with the
    // splash instead of inheriting the launch's remaining budget.
    var splashArmKey by rememberSaveable { mutableStateOf(0) }

    // One skip press ends the cold floor (or dismisses a profile cover in
    // Batch B). Reset with each arm; the key-up flag consumes the matching up
    // event even after the cover has already disappeared.
    var splashSkipPressed by remember(splashArmKey) { mutableStateOf(false) }
    var splashSkipKeyHeld by remember(splashArmKey) { mutableStateOf(false) }
    var splashShown by remember(splashArmKey) { mutableStateOf(false) }
    val splashArmedAtMs = remember(splashArmKey) {
        android.os.SystemClock.elapsedRealtime()
    }

    fun armWarmSplash() {
        splashMode = LaunchSplashMode.ANIMATED_WARM
        splashTarget = LaunchSplashTarget.HOME
        splashSkipPressed = false
        splashSkipKeyHeld = false
        splashArmKey += 1
        splashArmed = true
    }

    val shellActiveProfileId =
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
            .collectAsStateWithLifecycle().value?.id
    // Whether Home draws a hero/billboard at all, from the same layout prefs
    // Home reads: TV Modern always has the focus hero; Spotlight and phone only
    // when the billboard pref is on. Never guessed from form factor alone.
    val splashHeroApplicable = remember(splashArmKey, shellActiveProfileId) {
        val billboard = AppPreferences.getHomeBillboardEnabled(context)
        if (!FormFactor.isTv) {
            billboard
        } else {
            val layout = HomeLayout.fromStored(AppPreferences.getHomeLayout(context))
            layout == HomeLayout.MODERN || billboard
        }
    }

    // The two deadlines. Elapsed time is the one input that changes with no
    // state to observe - a load that never lands is exactly the case that never
    // recomposes - so arm-keyed timers mark the floor and cap rather than a
    // ticker recomposing the shell every frame. HOME caps at 3.4s; the picker
    // keeps the 8s failsafe.
    val splashCapMs = if (splashTarget == LaunchSplashTarget.HOME) {
        LAUNCH_SPLASH_HOME_CAP_MS
    } else {
        LAUNCH_SPLASH_TIMEOUT_MS
    }
    val splashFloorMs = if (splashMode == LaunchSplashMode.ANIMATED_WARM) {
        LAUNCH_SPLASH_WARM_FLOOR_MS
    } else {
        LAUNCH_SPLASH_COLD_FLOOR_MS
    }
    var splashDeadlinePassed by remember(splashArmKey) { mutableStateOf(false) }
    var splashFloorPassed by remember(splashArmKey) { mutableStateOf(false) }
    LaunchedEffect(splashArmKey, splashTarget) {
        delay(splashCapMs)
        splashDeadlinePassed = true
    }
    LaunchedEffect(splashArmKey) {
        delay(splashFloorMs)
        splashFloorPassed = true
    }
    val splashElapsedMs = when {
        splashDeadlinePassed -> splashCapMs
        splashFloorPassed -> splashFloorMs
        else -> 0L
    }

    // Collected, not read once from `profiles.value`: the store is populated
    // synchronously in onCreate, so this beat is the handoff alone in practice,
    // but a late emission must still dismiss the splash rather than sit it out
    // until the failsafe. Only while the picker is the beat it is covering.
    val profilesEmitted =
        if (splashArmed && splashTarget == LaunchSplashTarget.PROFILE_PICKER) {
            com.kennyb1201.kbstream.data.sync.ProfileManager.profiles
                .collectAsStateWithLifecycle().value.isNotEmpty()
        } else {
            true
        }

    // Home's readiness, read from the SAME instance HomeScreen composes: both
    // resolve `viewModel()` against this activity's ViewModelStore, and
    // HomeScreen's own parameter defaults to the same call (nothing
    // nav-scoped or factory-bound is involved). Kept in a plain holder too so
    // the profile pick handler can tell a same-profile re-pick with current
    // rails without constructing Home's ViewModel during a cold picker beat.
    val shellHomeVmRef = remember { arrayOfNulls<HomeViewModel>(1) }
    val shellHomeViewModel =
        if (onboardingComplete && screen is Screen.Home) {
            hiltViewModel<HomeViewModel>()
        } else {
            null
        }
    if (shellHomeViewModel != null) shellHomeVmRef[0] = shellHomeViewModel
    val splashHomeViewModel =
        if (splashArmed && splashTarget == LaunchSplashTarget.HOME) {
            shellHomeViewModel
        } else {
            null
        }
    val splashHomeLoading: Boolean
    val splashRailsPresent: Boolean
    val splashRailsStale: Boolean
    var splashRailsForActiveProfile = false
    // Not waiting on Home means nothing to wait for - Home is not on screen or
    // onboarding covers it - so the wait-free defaults stay ready.
    var splashLoadFinished = true
    var splashHeroLeg = LaunchSplashHeroLeg.NOT_APPLICABLE
    var splashRailsSnapshot = ""
    if (splashHomeViewModel != null) {
        splashHomeLoading =
            splashHomeViewModel.isLoading.collectAsStateWithLifecycle().value
        val splashRailsList =
            splashHomeViewModel.rails.collectAsStateWithLifecycle().value
        splashRailsPresent = splashRailsList.isNotEmpty()
        splashRailsSnapshot = if (splashRailsList.isEmpty()) {
            ""
        } else {
            val first = splashRailsList.first()
            val last = splashRailsList.last()
            "${System.identityHashCode(splashRailsList)}:${splashRailsList.size}:" +
                "${first.addonName}:${first.catalogName}:" +
                "${last.addonName}:${last.catalogName}"
        }
        // Which profile the on-screen rails were BUILT for, against the one
        // that is active now. A pick re-arms this splash while the old
        // profile's rails are still composed (HomeViewModel clears them from
        // its own collector, a beat later), so for that first frame nothing is
        // loading and rails are present - the shape the rule reads as "ready".
        // Those rows are not content the viewer asked to see; they belong to
        // the identity just left, so they keep the splash up until the new
        // profile's rails land.
        //
        // Ordering: `railsProfileId` only moves when a build PUBLISHES (see
        // HomeViewModel.loadRailsInternal), so it holds the old id for the
        // whole switch, and `ProfileManager.setActive` runs before the pick
        // handler navigates - there is no frame between the two where this is
        // false while Home is also settled. Null means no profile yet (legacy
        // scope) and is deliberately never stale.
        val railsProfileId =
            splashHomeViewModel.railsProfileId.collectAsStateWithLifecycle().value
        val activeProfileId = shellActiveProfileId
        splashRailsStale = railsProfileId != null && railsProfileId != activeProfileId
        splashRailsForActiveProfile = (
            railsProfileId == activeProfileId || railsProfileId == null
            ) && splashRailsPresent
        splashLoadFinished = !splashHomeLoading
        val heroSettledKey =
            splashHomeViewModel.heroSettledKey.collectAsStateWithLifecycle().value
        splashHeroLeg = launchSplashHeroLeg(
            heroApplicable = splashHeroApplicable,
            heroSettled = launchSplashHeroSettled(
                heroSettledKey = heroSettledKey,
                railsProfileId = railsProfileId,
                activeProfileId = activeProfileId
            ),
            loadFinished = splashLoadFinished
        )
    } else {
        // Not waiting on Home: none of these signals are what the splash
        // needs, and a ViewModel that does not exist cannot be loading
        // anything.
        splashHomeLoading = false
        splashRailsPresent = false
        splashRailsStale = false
    }

    // 350ms publish-quiet keyed on a cheap rails snapshot identity: a quiet
    // window only starts once rails belong to the active profile, and every
    // insert/replace restarts it. No deep compare, no per-frame work.
    var splashPublishQuiet by remember(splashArmKey) {
        mutableStateOf(splashHomeViewModel == null)
    }
    LaunchedEffect(
        splashArmKey,
        splashArmed,
        splashTarget,
        splashRailsForActiveProfile,
        splashRailsSnapshot
    ) {
        if (!splashArmed || splashTarget != LaunchSplashTarget.HOME) {
            return@LaunchedEffect
        }
        if (!splashRailsForActiveProfile) return@LaunchedEffect
        splashPublishQuiet = false
        delay(LAUNCH_SPLASH_PUBLISH_QUIET_MS)
        splashPublishQuiet = true
    }

    val splashHeroLegSettled = splashHeroLeg != LaunchSplashHeroLeg.PENDING
    val splashReady = launchSplashReady(
        target = splashTarget,
        profilesEmitted = profilesEmitted,
        homeLoading = splashHomeLoading,
        railsPresent = splashRailsPresent,
        railsStale = splashRailsStale,
        railsForActiveProfile = splashRailsForActiveProfile,
        loadFinished = splashLoadFinished,
        heroLegSettled = splashHeroLegSettled,
        publishQuiet = splashPublishQuiet
    )
    // Remember whether readiness arrived while the floor was still holding, so
    // a dismiss at the floor edge is reported as `floor`, not `ready`.
    var splashReadyBeforeFloor by remember(splashArmKey) { mutableStateOf(false) }
    LaunchedEffect(splashReady, splashElapsedMs, splashArmKey) {
        if (splashReady && splashElapsedMs < splashFloorMs) {
            splashReadyBeforeFloor = true
        }
    }
    val splashColdFloor = coldLaunch &&
        splashArmKey == 0 &&
        splashMode == LaunchSplashMode.ANIMATED_COLD
    val splashDecision = launchSplashDecision(
        target = splashTarget,
        profilesEmitted = profilesEmitted,
        homeLoading = splashHomeLoading,
        railsPresent = splashRailsPresent,
        elapsedMs = splashElapsedMs,
        railsStale = splashRailsStale,
        railsForActiveProfile = splashRailsForActiveProfile,
        loadFinished = splashLoadFinished,
        heroLegSettled = splashHeroLegSettled,
        publishQuiet = splashPublishQuiet,
        mode = splashMode,
        coldFloor = splashColdFloor,
        reducedMotion = splashReducedMotion,
        skipPressed = splashSkipPressed,
        readyBeforeFloor = splashReadyBeforeFloor
    )
    val splashVisible = splashArmed && splashDecision.visible
    // Input consumption is scoped to the beat it may skip: the whole static
    // profile cover, or only the cold floor - never the ordinary loading wait.
    val splashSkipInputActive = splashVisible && (
        splashMode == LaunchSplashMode.STATIC_PROFILE ||
            splashMode == LaunchSplashMode.ANIMATED_WARM ||
            (
                splashColdFloor &&
                    !splashReducedMotion &&
                    !splashSkipPressed &&
                    splashElapsedMs < LAUNCH_SPLASH_COLD_FLOOR_MS
                )
        )

    // Latched, not derived: once it has handed over, coming back to Home from
    // the player, a setting or a deep link must not replay it. Only a profile
    // pick re-arms it, which is why the flag is separate from the rule.
    //
    // Keyed on the arm as well as the verdict: a re-arm whose Home is ready
    // instantly leaves `splashVisible` false throughout, so a key of just the
    // verdict would never run again - and the splash would still be armed when
    // some later rail refresh emptied Home.
    LaunchedEffect(splashVisible, splashArmKey) {
        if (splashVisible) {
            splashShown = true
        } else {
            if (splashArmed && splashShown) {
                val splashDurationMs =
                    android.os.SystemClock.elapsedRealtime() - splashArmedAtMs
                LaunchSplashTrace.record(
                    mode = splashMode.wire,
                    durationMs = splashDurationMs,
                    reason = (splashDecision.dismissReason?.wire ?: "ready"),
                    heroLeg = if (splashTarget == LaunchSplashTarget.HOME) {
                        splashHeroLeg.wire
                    } else {
                        null
                    },
                    stage = launchSplashRevealStage(
                        mode = splashMode,
                        elapsedMs = splashDurationMs,
                        reducedMotion = splashReducedMotion
                    )
                )
            }
            splashArmed = false
        }
    }

    // Deliberately NOT constructing TmdbRepository here. This composable used to
    // call getInstance during the first composition — building Retrofit and
    // Moshi on the main thread — for a value nothing in this file ever read.
    // Every consumer calls getInstance itself, and the repository now builds its
    // reflection-heavy half on IO (see TmdbRepository.warmUpReflectionStack).
    val streamsViewModel: StreamsViewModel = hiltViewModel()

    // ── Detail pre-phase attempt (CW splash fix, Batch A) ──────────────────
    // The route deliberately drops Detail's one-shot arrival, so the shell owns
    // the taken attempt beside HandoffMemory. Cover lookup, watchdog expiry,
    // delivery suppression and re-create all read this one state.
    var detailArrivalAttempt by remember { mutableStateOf<Screen.Detail?>(null) }
    var cancelledDetailAttempt by remember { mutableStateOf<Screen.Detail?>(null) }
    var detailAttemptStartedAtMs by remember { mutableStateOf(0L) }
    var lastDetailPrephaseGate by remember { mutableStateOf<String?>(null) }

    fun publishDetailAttempt(arrival: Screen.Detail, recreated: Boolean) {
        detailArrivalAttempt = arrival
        cancelledDetailAttempt = null
        lastDetailPrephaseGate = null
        detailAttemptStartedAtMs = System.currentTimeMillis()
        HandoffMemory.hold(arrival)
        val target = arrival.pendingTarget
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "prephase: arrival type=${arrival.type} id=${arrival.id} " +
                "source=${detailArrivalSource(arrival)} " +
                "s=${target?.season ?: "-"} e=${target?.episode ?: "-"} " +
                "autoPlay=${arrival.autoPlay}" +
                if (recreated) " recreate=true" else ""
        )
    }

    fun retireDetailAttempt(reason: String) {
        val attempt = detailArrivalAttempt ?: return
        // Suppression is reserved for the user/time verdicts (Back, profile
        // switch). A navigate-retire is bookkeeping: if it ever races entry
        // again, the worst case must be a re-deliverable press, never a
        // silently eaten one.
        if (retireSuppressesDelivery(reason)) cancelledDetailAttempt = attempt
        detailArrivalAttempt = null
        HandoffMemory.forgetArrival()
        lastDetailPrephaseGate = null
        detailAttemptStartedAtMs = 0L
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "prephase: retired reason=$reason"
        )
    }

    fun clearDetailAttemptDelivered() {
        if (detailArrivalAttempt == null) return
        val ms = (System.currentTimeMillis() - detailAttemptStartedAtMs).coerceAtLeast(0L)
        detailArrivalAttempt = null
        HandoffMemory.forgetArrival()
        lastDetailPrephaseGate = null
        detailAttemptStartedAtMs = 0L
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "prephase: delivered ms=$ms"
        )
    }

    // The picker's state must not survive a profile switch. The ViewModel is
    // activity-scoped and shared by both pickers, so profile 1's target, sources
    // and remembered request were still there for profile 2 - which is how a
    // REFRESH on one profile's title answered with another profile's streams.
    //
    // Keyed on the ID, not the profile object: sync re-emits the active profile
    // with the same id on every remote update, and that must not wipe a picker
    // the viewer is looking at. The first emission is the session's own profile,
    // not a switch, so it is dropped - otherwise a configuration change (this
    // activity recomposed, the ViewModel surviving) would refetch for nothing.
    LaunchedEffect(streamsViewModel) {
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
            .map { it?.id }
            .distinctUntilChanged()
            .drop(1)
            .collect {
                retireDetailAttempt("profile")
                streamsViewModel.resetForProfileChange()
            }
    }

    // Activity-scoped search state, referenced by the BackHandler so exiting
    // Search commits the query to history and clears the session.
    val searchViewModel: SearchViewModel = hiltViewModel()

    // Hoisted here (not inside SearchScreen) so the scroll position survives
    // Search -> Detail -> Back: the when-branch swap decomposes SearchScreen,
    // which would otherwise discard a locally-remembered LazyListState. Back
    // from a drill-down lands on the same title; exiting Search itself resets
    // it (in the BackHandler below) so a fresh entry starts at the top.
    val searchListState = rememberLazyListState()
    val searchListScope = rememberCoroutineScope()

    // When autoselect is on, sources resolve here in the background while the
    // current screen stays visible (a brief "Finding sources" overlay), then
    // playback starts straight from the player — the streams picker never
    // flashes before playback. The picker is only shown as a fallback when
    // nothing playable resolves.
    //
    // Held in [HandoffMemory], not `remember`: a re-created activity (a theme or
    // profile `recreate()`, a density change) used to drop the press mid-splash -
    // the splash vanished and no player opened, with nothing to report. The store
    // is process-scoped, so a cold launch still starts with none of it.
    var pendingAutoPlay by HandoffMemory::pending

    // Clearlogos DetailScreen has resolved, keyed by "type:id".
    //
    // The pre-playback cover splash is painted BEFORE Detail has its art (a
    // Continue Watching / Up Next deep link carries only the history row's meta,
    // whose logo is usually absent), so it fell back to the plain title while the
    // NEXT splash - fed the logo Detail had resolved - showed the pulsing
    // clearlogo. This lets the cover splash show the same art the moment it
    // lands, so the first splash is never the logoless one.
    val resolvedDetailClearLogos = remember { mutableStateMapOf<String, String>() }
    // The backdrop half of the same hand-off: DetailScreen reports the still it
    // resolved (onBackdropResolved), and every surface that covers or replaces
    // the screen reads it before the navigation meta's own.
    //
    // Reported: a Continue Watching resume showed the "Finding sources" splash
    // with no picture while the player's own splash - fed the backdrop by the
    // time Screen.Player existed - had one. The cover is painted from the deep
    // link's meta the moment the screen appears, and a CW / Up Next history row
    // carries a poster, not a backdrop, so that value was empty and stayed
    // empty: the resolved still had nowhere to go. Same map shape as the logos
    // above, and read by the same three surfaces (cover splash, cover splash's
    // pending branch, picker header).
    val resolvedDetailBackdrops = remember { mutableStateMapOf<String, String>() }

    /**
     * A launch's clearlogo, with Detail's resolved art behind it (spec
     * 2026-11-22, F3).
     *
     * The hand-off that becomes a player can be BUILT before Detail's TMDB /
     * fanart resolution lands - a Play pressed on open, or a Continue Watching
     * deep link - so its carried logo is blank on a title whose header already
     * shows one, and nothing downstream healed it: the splash and the player
     * read only what the hand-off carried.
     *
     * Every player construction asks here instead of each doing its own map
     * lookup. The carried value still wins when it exists: the map is the
     * fallback, not a replacement, so a title whose own meta names a logo keeps
     * exactly that one.
     */
    fun resolvedLogoFor(parentType: String, parentId: String, carried: String?): String? =
        carried?.takeIf { it.isNotBlank() }
            ?: resolvedDetailClearLogos["$parentType:$parentId"]

    val handoffStages = remember { NextEpisodeHandoffStageTracker() }

    // Shared destination builder for an explicit Because-You-Watched press,
    // whether its identity came from the result extras or the persisted
    // [BywHandoff] ticket after a recreated shell lost the callback. One copy,
    // so the fast path and the recovery path cannot drift.
    fun routeBywPending(pending: BywHandoff.PendingByw, returnTo: Screen) {
        val bywType = pending.type.ifBlank { "movie" }
        val bywId = pending.id
        val bywName = pending.name
        val bywPoster = pending.posterUrl
        val bywBackdrop = pending.backdropUrl
        val bywClearLogo = pending.clearLogoUrl
        if (pending.action == "play_now") {
                // A recommendation card names a SHOW, never one of its
                // episodes, so a series pick carries no season/episode.
                // Building a season-less stream target here asked the resolver
                // to play an unspecified episode. A series has no single
                // playable target: open its Detail page, which is exactly
                // where PLAY resolves the next-unwatched or resume episode.
                // Movies are self-contained and still follow the auto-select
                // rule below.
                val bywIsSeries =
                    bywType.equals("series", ignoreCase = true) ||
                        bywType.equals("show", ignoreCase = true) ||
                        bywType.equals("tv", ignoreCase = true)
                if (bywIsSeries) {
                    screen = Screen.Detail(
                        bywType,
                        bywId,
                        itemPoster = bywPoster,
                        itemBackdrop = bywBackdrop,
                        itemOverview = null,
                        returnTo = returnTo
                    )
                } else {
                    val bywTarget = StreamsTarget(
                        contentType = bywType,
                        streamId = bywId,
                        title = bywName,
                        displayName = bywName.ifBlank { bywId },
                        season = null,
                        episode = null,
                        resumePositionMs = 0L
                    )
                    if (AppPreferences.getAutoSelectStream(context)) {
                        val handoffPending = PendingPlay(
                            target = bywTarget,
                            parentId = bywId,
                            parentType = bywType,
                            itemPoster = bywPoster,
                            backdropUrl = bywBackdrop,
                            // Was hardcoded null, so a pick whose strip showed
                            // a clearlogo still reached the player with none.
                            clearLogoUrl = bywClearLogo,
                            overview = null,
                            cast = emptyList(),
                            returnTo = returnTo
                        )
                        pendingAutoPlay = handoffPending
                        handoffStages.begin(handoffPending, handoffPendingSetLine(handoffPending))
                    } else {
                        // With auto-select off the pick goes on to the source
                        // list, so the clearlogo rides along and both the list's
                        // header and the player the list launches show what the
                        // strip showed - the same way the picker is opened from
                        // every other screen.
                        screen = Screen.Streams(
                            target = bywTarget,
                            parentId = bywId,
                            returnTo = returnTo,
                            parentType = bywType,
                            itemPoster = bywPoster,
                            backdropUrl = bywBackdrop,
                            clearLogoUrl = bywClearLogo
                        )
                    }
                }
        } else if (pending.action == "go_details") {
            screen = Screen.Detail(
                bywType,
                bywId,
                itemPoster = bywPoster,
                itemBackdrop = bywBackdrop,
                itemOverview = null,
                returnTo = returnTo
            )
        }
    }

    // Shared drop navigation for both handoff callback branches (persisted
    // ticket and external-engine extras), so the twins cannot drift. A mismatch
    // while the shell is still on the finished session lands in the picker
    // with a named reason; only a provably live other-title session stays
    // silent behind the hijack fence.
    fun routeDroppedNextEpisodeHandoff(
        pendingStreamId: String,
        current: Screen.Player,
        pendingSeason: Int? = null,
        pendingEpisode: Int? = null,
        pendingTitle: String? = null
    ) {
        val pendingShow = com.kennyb1201.kbstream.data.player.AnimeDetect
            .titleIdOf(pendingStreamId)
        val destination = NextEpisodeHandoffRules.dropDestination(
            livePlayerSessionActive = PlaybackPresence.isActive,
            pendingStreamId = pendingStreamId,
            liveParentId = current.parentId
        )
        if (destination == NextEpisodeHandoffRules.DropDestination.STAY_SILENT) {
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "handoff: drop action=stay pending=$pendingShow live=${current.parentId}"
            )
            return
        }
        val safeShowId = pendingShow.takeIf {
            it.startsWith("tt", ignoreCase = true) || it.contains(':')
        } ?: current.parentId
        // B2: a dropped handoff never turns its raw id into a display name.
        // Use the session's real name (or a cached TMDB heal) and fall back to
        // the placeholder when nothing names the show.
        val droppedShowName = cachedHealedShowName(
            context = context,
            parentId = safeShowId.ifBlank { current.parentId },
            preferred = current.itemName,
            hasArtwork = !(current.backdropUrl ?: current.itemPoster).isNullOrBlank()
        )
        val target = StreamsTarget(
            contentType = current.parentType,
            streamId = pendingStreamId,
            title = pendingTitle.orEmpty(),
            displayName = droppedShowName,
            season = pendingSeason ?: current.season,
            episode = pendingEpisode ?: current.episode,
            resumePositionMs = 0L,
            randomEpisodes = current.randomEpisodes
        )
        val pickerCast = current.cast.map { member ->
            TmdbCastMember(
                id = member.id,
                name = member.name,
                character = member.character,
                profilePath = member.profilePath?.removePrefix(TmdbRepository.PROFILE_BASE)
            )
        }
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: drop action=picker reason=identity-mismatch " +
                "pending=$pendingShow live=${current.parentId} id=$pendingStreamId"
        )
        screen = Screen.Streams(
            target = target,
            parentId = safeShowId.ifBlank { current.parentId },
            returnTo = stableBackDestination(current.returnTo),
            parentType = current.parentType,
            itemPoster = current.itemPoster,
            backdropUrl = current.backdropUrl,
            clearLogoUrl = current.clearLogoUrl,
            overview = current.overview,
            cast = pickerCast
        )
    }

    // Shared recovery path for a persisted handoff, used by cold launch
    // (source=cold) and the ON_RESUME watchdog (source=resume). Callers PEEK
    // and do not consume; this function claims the ticket only after its route
    // decision passes, so an aborted attempt never loses the advance.
    suspend fun routeRecoveredNextEpisodeHandoff(
        pending: NextEpisodeResult.PendingNext,
        source: String
    ): Boolean {
        // PendingNext carries the Stremio stream id ("tt123:S:E" or a bare
        // show id); use the same numeric-tail rule as the engines so a bare
        // prefixed show id is not truncated to its prefix.
        val showId = com.kennyb1201.kbstream.data.player.AnimeDetect
            .titleIdOf(pending.streamId)
        // Capture the destination identity, nav generation and handoff time
        // before the already-watched lookup can yield. A callback or newer
        // explicit press that lands meanwhile owns the screen; this recovery
        // must not write over it.
        val handoffAt = NextEpisodeResult.handoffAt(context)
        val startScreen = screen
        val startGeneration = navSeam.generation
        val alreadyWatched = recoveredEpisodeAlreadyWatched(context, showId, pending)
        val bywPending = BywHandoff.peekPersisted(context) != null
        val actorPending = ActorHandoff.peekPersisted(context) != null
        val bywAt = if (bywPending) BywHandoff.pendingAt(context) else null
        val actorAt = if (actorPending) ActorHandoff.pendingAt(context) else null
        val currentScreen = screen
        val currentGeneration = navSeam.generation
        val autoPlayTarget = pendingAutoPlay?.target
        val autoPlayMatches = autoPlayTarget != null &&
            NextEpisodeHandoffRules.autoPlayTargetMatchesAdvance(
                pendingStreamId = pending.streamId,
                pendingSeason = pending.season,
                pendingEpisode = pending.episode,
                targetStreamId = autoPlayTarget.streamId,
                targetSeason = autoPlayTarget.season,
                targetEpisode = autoPlayTarget.episode
            )
        val firedBy = NextEpisodeHandoffRules.recoverySupersedeReason(
            startScreen = startScreen,
            currentScreen = currentScreen,
            startGeneration = startGeneration,
            currentGeneration = currentGeneration,
            handoffAt = handoffAt,
            pendingBywAt = bywAt,
            pendingActorAt = actorAt,
            pendingAutoPlaySet = autoPlayTarget != null,
            pendingAutoPlayMatches = autoPlayMatches,
            pendingShowId = showId
        )
        val diagnosticTail = " start=${NextEpisodeHandoffRules.screenDiagnostic(startScreen)}" +
            " current=${NextEpisodeHandoffRules.screenDiagnostic(currentScreen)}" +
            " genStart=$startGeneration genNow=$currentGeneration"
        if (firedBy != null) {
            // A newer real intent owns the screen now. Retire the next-episode
            // ticket instead of leaving it to hijack a later resume.
            NextEpisodeResult.clear(context)
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "handoff: recovery aborted-superseded source=$source id=${pending.streamId}" +
                    " firing=$firedBy$diagnosticTail"
            )
            return true
        }
        // Stale BYW/actor tickets older than this handoff must not hijack it;
        // retire them when this newer advance routes.
        if (bywAt != null && bywAt <= handoffAt) BywHandoff.clear(context)
        if (actorAt != null && actorAt <= handoffAt) ActorHandoff.clear(context)
        if (!NextEpisodeResult.consumeIfStillPending(context, pending)) {
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "handoff: recovery aborted-already-consumed source=$source id=${pending.streamId}" +
                    diagnosticTail
            )
            return true
        }
        NextEpisodeResult.markRecoveryRouted(pending.streamId)
        if (alreadyWatched) {
            // A stale handoff naming an already-watched episode: open the
            // show instead of replaying it.
            val retiredLine = if (source == "resume") {
                "handoff: recovery retired-already-watched source=resume " +
                    "s=${pending.season} e=${pending.episode} id=${pending.streamId}"
            } else {
                "handoff: recovery retired-already-watched source=cold " +
                    "s=${pending.season} e=${pending.episode} id=${pending.streamId}"
            }
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(retiredLine)
            screen = Screen.Detail(
                type = "series",
                id = showId,
                returnTo = Screen.Home
            )
            return true
        }
        val routedLine = if (source == "resume") {
            "handoff: recovery routed source=resume " +
                "s=${pending.season} e=${pending.episode} id=${pending.streamId} " +
                "firing=none$diagnosticTail"
        } else {
            "handoff: recovery routed source=cold " +
                "s=${pending.season} e=${pending.episode} id=${pending.streamId} " +
                "firing=none$diagnosticTail"
        }
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(routedLine)
        // B2: heal the recovered handoff's name by parentId before building
        // either target - recovery must never print or carry the raw show id.
        val recoveredShowName = healShowName(
            context = context,
            parentId = showId,
            preferred = pending.showName,
            hasArtwork = false
        )
        val recoveredTarget = StreamsTarget(
            contentType = "series",
            streamId = pending.streamId,
            title = pending.title,
            displayName = recoveredShowName,
            season = pending.season,
            episode = pending.episode,
            resumePositionMs = 0L,
            randomEpisodes = pending.randomEpisodes
        )
        // With auto-select ON, skip Detail + pendingTarget gate roulette and
        // start the same shell-owned pending resolve a callback advance uses.
        if (AppPreferences.getAutoSelectStream(context)) {
            val handoffPending = PendingPlay(
                target = recoveredTarget,
                parentId = showId,
                parentType = "series",
                itemPoster = null,
                backdropUrl = null,
                clearLogoUrl = null,
                overview = pending.overview,
                cast = emptyList(),
                returnTo = Screen.Home,
                bingeGroup = pending.bingeGroup,
                addonName = pending.addonName
            )
            pendingAutoPlay = handoffPending
            handoffStages.begin(handoffPending, handoffPendingSetLine(handoffPending))
        } else {
            screen = Screen.Detail(
                type = "series",
                id = showId,
                pendingTarget = StreamsTarget(
                    contentType = "series",
                    streamId = pending.streamId,
                    title = pending.title,
                    displayName = recoveredShowName,
                    season = pending.season,
                    episode = pending.episode,
                    resumePositionMs = 0L,
                    randomEpisodes = pending.randomEpisodes
                ),
                returnTo = Screen.Home
            )
        }
        return true
    }

    // Resume watchdog for a handoff whose result callback was lost (for
    // example, MainActivity was background-killed while the player was up).
    // The first ON_RESUME belongs to the launch and is handled by the cold
    // launch effect; later resumes route a persisted handoff exactly once when
    // no player session is live and no autoplay is already pending.
    val nextEpisodeResumeScope = rememberCoroutineScope()
    var firstResumeSeen by remember { mutableStateOf(false) }
    val nextEpisodeLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(nextEpisodeLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (!firstResumeSeen) {
                    firstResumeSeen = true
                } else {
                    val nextPeek = NextEpisodeResult.peekPersisted(context)
                    val bywPeek = BywHandoff.peekPersisted(context)
                    val decision = NextEpisodeHandoffRules.resumeRouteDecision(
                        persistedHandoff = nextPeek != null,
                        profilePickerOnScreen = screen is Screen.ProfilePicker,
                        pendingAutoPlaySet = pendingAutoPlay != null,
                        livePlayerSession = PlaybackPresence.isActive,
                        deliberateDestination =
                            screen !is Screen.Player &&
                                screen !is Screen.Home &&
                                screen !is Screen.ProfilePicker,
                        pendingByw = bywPeek != null,
                        callbackExpected = screen is Screen.Player
                    )
                    when (decision) {
                        NextEpisodeHandoffRules.ResumeRouteDecision.ROUTE -> {
                            if (bywPeek != null) {
                                // A BYW press owns this exit; retire the
                                // next-episode ticket instead of routing it.
                                val byw = BywHandoff.restoreIfDropped(context)
                                ActorHandoff.clear(context)
                                NextEpisodeResult.clear(context)
                                if (byw != null) {
                                    routeBywPending(byw, stableBackDestination(screen))
                                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                        "handoff: byw routed source=resume " +
                                            "action=${byw.action} byw_id=${byw.id}"
                                    )
                                }
                            } else {
                                // A1: peek only. The route claims the ticket at
                                // its decision, so an aborted attempt leaves it
                                // for retry and a callback/recovery race still
                                // advances exactly once.
                                val pending = NextEpisodeResult.peekPersisted(context)
                                if (pending != null) {
                                    nextEpisodeResumeScope.launch {
                                        routeRecoveredNextEpisodeHandoff(pending, "resume")
                                    }
                                }
                            }
                        }
                        NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_PICKER -> {
                            BywHandoff.clear(context)
                            NextEpisodeResult.clear(context)
                            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                "handoff: recovery retired-picker source=resume"
                            )
                            if (bywPeek != null) {
                                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                    "handoff: byw retired-picker source=resume"
                                )
                            }
                        }
                        NextEpisodeHandoffRules.ResumeRouteDecision.SKIP_LIVE_PLAYER -> Unit
                        NextEpisodeHandoffRules.ResumeRouteDecision.SKIP_PENDING_AUTOPLAY -> Unit
                        NextEpisodeHandoffRules.ResumeRouteDecision.DEFER_PLAYER_CALLBACK -> {
                            // The result callback may still be in flight while the
                            // shell is on Screen.Player. Give it a short grace
                            // window; only route if it never arrived.
                            nextEpisodeResumeScope.launch {
                                delay(NEXT_EPISODE_CALLBACK_GRACE_MS)
                                if (
                                    screen is Screen.Player &&
                                    pendingAutoPlay == null &&
                                    !PlaybackPresence.isActive
                                ) {
                                    val pending = NextEpisodeResult.peekPersisted(context)
                                    if (pending != null) {
                                        routeRecoveredNextEpisodeHandoff(pending, "resume")
                                    }
                                }
                            }
                        }
                        NextEpisodeHandoffRules.ResumeRouteDecision.RETIRE_DELIBERATE_NAV -> {
                            BywHandoff.clear(context)
                            NextEpisodeResult.clear(context)
                            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                "handoff: recovery retired-deliberate-nav source=resume"
                            )
                            if (bywPeek != null) {
                                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                    "handoff: byw retired-deliberate-nav source=resume"
                                )
                            }
                        }
                        NextEpisodeHandoffRules.ResumeRouteDecision.NONE -> Unit
                    }
                }
            }
        }
        nextEpisodeLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { nextEpisodeLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(pendingAutoPlay) {
        val requestedPending = pendingAutoPlay ?: return@LaunchedEffect
        val guardedId = com.kennyb1201.kbstream.data.player.guardedHandoffStreamId(
            context = context,
            streamId = requestedPending.target.streamId,
            parentId = requestedPending.parentId,
            tmdbId = ImageOverrides.tmdbIdOf(requestedPending.parentId),
            season = requestedPending.target.season,
            episode = requestedPending.target.episode,
            seasonCount = requestedPending.totalEpisodesInSeason
                ?: requestedPending.target.totalEpisodesInSeason
        )
        val pending = if (
            guardedId != null && guardedId != requestedPending.target.streamId
        ) {
            requestedPending.copy(
                target = requestedPending.target.copy(streamId = guardedId)
            )
        } else {
            requestedPending
        }
        handoffStages.begin(pending, handoffPendingSetLine(pending))
        try {
        // This effect IS the wait that follows the Play press (spec 2026-11-15,
        // Play-to-first-frame F1): the add-on probes, the TorBox mint and the
        // "Finding sources" splash all run below, and none of it was inside any
        // playback figure - those start when the player is created, which is
        // after this. Stamped here and closed in the player (see
        // PlaybackSessionTrace), so the report can add the two halves up.
        com.kennyb1201.kbstream.data.player.PlaybackSessionTrace.markPressed()
        // Mark the target as auto-played up front so the picker can never
        // auto-select it again if we fall through to it (no playable source).
        autoPlayedStreamKeys =
            (autoPlayedStreamKeys + pending.streamKey).distinct()
        // Replay inside the link's lifetime: hand the player the link that
        // played last time instead of paying the addon round-trip again. A miss
        // (nothing cached, expired, or a different episode) falls straight
        // through to the resolve below, unchanged.
        //
        // A NEXT-EPISODE advance is deliberately excluded (see
        // PendingPlay.isNextEpisodeAdvance): re-binging an episode inside the
        // link's lifetime would otherwise replay the PREVIOUS episode's
        // ordering and skip BingeGroupResolver.orderedForNextEpisode entirely,
        // which is the continuity a binge is supposed to inherit.
        // A tapped cloud file is the cache's other exclusion (spec F3.1): a
        // replay would hand the player the ADD-ON link that played last time,
        // and the file the viewer actually pressed would never be attempted at
        // all. One resolve round-trip is the price, and it is the request that
        // was made.
        val cacheGuardContext = com.kennyb1201.kbstream.data.player.episodeMatchContext(
            context = context,
            streamId = pending.target.streamId,
            parentId = pending.parentId,
            tmdbId = ImageOverrides.tmdbIdOf(pending.parentId),
            runtimeMinutes = pending.target.runtimeMinutes,
            season = pending.target.season,
            seasonCount = pending.totalEpisodesInSeason ?: pending.target.totalEpisodesInSeason,
            showTitle = EpisodeMatch.matchableShowTitle(pending.target.displayName),
            showYear = pending.target.year,
            episode = pending.target.episode
        )
        val cachedRaw =
            if (pending.isNextEpisodeAdvance) null
            else if (pending.cloudMatch != null) null
            else PlayedLinkCache.get(
                context = context,
                key = pending.streamKey,
                season = pending.target.season,
                episode = pending.target.episode,
                runtimeMinutes = pending.target.runtimeMinutes,
                matchContext = cacheGuardContext
            )
        // Spec 2026-12-11, F5: an HTTP-only remembered set does not replay while
        // a debrid-capable add-on is installed. One HTTP play used to replay
        // HTTP for three hours with AIOStreams never asked - and no
        // `autoplay.start` line at all, so the paste could not name it. A
        // remembered set that holds a debrid row replays as before, and an
        // install with no debrid add-on keeps its replay exactly as it was.
        // Pre-resolve add-on reads are synchronous local cache reads, wrapped
        // fail-soft: they cannot await a network response.
        val debridInstalled = runCatching {
            addonManager.getEnabledAddons().any { addon ->
                DebridAddons.isDebridAddon(addon)
            }
        }.getOrDefault(false)
        // F2 (spec 2026-12-14): a replay asks no add-on, so it is the one launch
        // the pool filter cannot see. A link remembered from an add-on the viewer
        // has since left out of autoplay would start anyway - "PenguPlay never
        // auto-picked" would be false for up to three hours - so it resolves
        // fresh instead. Under All this answers true and nothing changes.
        val autoplaySelection = AppPreferences.autoplayAddonSelection(context)
        // The selected installs' own names. A remembered row carries a NAME, not
        // a key, so this is the only question the cache can answer.
        val autoplaySelectedNames: List<String> =
            if (autoplaySelection.isCustom) {
                runCatching {
                    AutoplayAddonPool
                        .pool(
                            addons = addonManager.getEnabledAddons(),
                            selection = autoplaySelection,
                            keyOf = { addon -> AutoplayAddonPool.keyOf(addon.manifestUrl) }
                        )
                        .flatMap { addon -> listOfNotNull(addon.name, addon.customName) }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        // The add-on the remembered row came from: the names array is parallel to
        // the sources array, so the row's own URL finds its index.
        fun cachedPlayedAddon(cachedPlay: PlayedLinkCache.CachedPlay): String? {
            val index = cachedPlay.sources.indexOfFirst { it.url == cachedPlay.played.url }
            return if (index >= 0) cachedPlay.addons.getOrNull(index) else null
        }
        val cached = cachedRaw?.takeUnless { cachedPlay ->
            PlayedLinkDebridRules.shouldResolveFresh(
                cachedPlay.sources,
                cachedPlay.addons,
                debridInstalled
            ) || !AutoplayAddonPool.replayAllowed(
                playedAddonLabel = cachedPlayedAddon(cachedPlay),
                selection = autoplaySelection,
                selectedNames = autoplaySelectedNames
            )
        }
        if (cachedRaw != null && cached == null) {
            // Which of the two refusals fired, so a paste can say why a replay
            // turned into a resolve.
            val outsidePool = !AutoplayAddonPool.replayAllowed(
                playedAddonLabel = cachedPlayedAddon(cachedRaw),
                selection = autoplaySelection,
                selectedNames = autoplaySelectedNames
            )
            Log.i(
                TAG,
                if (outsidePool) {
                    "played-link cache came from an add-on outside the autoplay " +
                        "selection; resolving"
                } else {
                    "played-link cache is HTTP-only and a debrid add-on is installed; resolving"
                }
            )
        }
        if (cached != null) {
            // The replay answers to the viewer's ceiling too. A link remembered
            // before the ceiling was set (or before it was lowered) would
            // otherwise be the one way a 4K starts under a 1080p cap: this
            // branch never reaches the capped pick below, because it never
            // resolves anything.
            val replay = AutoPlayQuality.cappedPick(
                pick = cached.played,
                candidates = cached.sources,
                season = pending.target.season,
                episode = pending.target.episode,
                runtimeMinutes = pending.target.runtimeMinutes,
                cap = AppPreferences.getEffectiveAutoPlayQuality(context),
                preferredLanguage = AppLanguage.preferredContentLanguage(context),
                context = com.kennyb1201.kbstream.data.player.episodeMatchContext(
                    context = context,
                    streamId = pending.target.streamId,
                    parentId = pending.parentId,
                    tmdbId = ImageOverrides.tmdbIdOf(pending.parentId),
                    runtimeMinutes = pending.target.runtimeMinutes,
                    season = pending.target.season,
                    seasonCount = pending.totalEpisodesInSeason ?: pending.target.totalEpisodesInSeason,
                    streams = cached.sources,
                    showTitle = EpisodeMatch.matchableShowTitle(pending.target.displayName),
                    showYear = pending.target.year,
                    episode = pending.target.episode
                )
            )
            if (replay != null) {
                Log.i(TAG, "played-link cache hit for ${pending.streamKey}; skipping resolve")
                // The report's own line for a replay: `reason=replay` names the
                // path, so a paste after a press that never collected anything
                // can say why (spec 2026-12-11, F7).
                com.kennyb1201.kbstream.data.reporting.AutoplayGraceTrace.note(
                    AutoPlayQuality.graceLine(
                        reason = "replay",
                        waitedMs = 0L,
                        answered = 0,
                        addons = 0,
                        // A replay has no collection hand: the row it plays IS
                        // the head of the link it is handing over (spec
                        // 2026-12-11, F2 - the fields are `head*` now, so a
                        // paste cannot read them as the walk's pick).
                        head = replay,
                        headAddon = if (cached.sources.any { row ->
                                val key = row.addonKey
                                !key.isNullOrBlank() && key in DebridAddons.forDevice(context)
                            }
                        ) {
                            "debrid-family"
                        } else {
                            "http"
                        },
                        headClass = if (StreamRanker.isDebridServed(replay)) {
                            AutoPlayQuality.CLASS_DEBRID
                        } else {
                            AutoPlayQuality.CLASS_HTTP
                        },
                        ranker = AppPreferences.getUseStreamRanker(context),
                        torboxKey = if (AppPreferences.getTorboxApiKey(context).isNotBlank()) {
                            "profile"
                        } else {
                            "none"
                        }
                    )
                )
                // The cache is not the resolve FOR THE BINGE MEMORY either: a
                // replayed session used to leave `currentBingeGroup` null,
                // because the only remember() call sat on the resolve branch -
                // so the episode after a replay lost the binge identity the
                // resolve would have stored (spec C9b).
                val replayedAddon = cached.addons
                    .getOrNull(cached.sources.indexOfFirst { it === replay })
                    ?: cached.addons.firstOrNull()
                BingeGroupMemory.remember(
                    context,
                    pending.parentId,
                    replay.bingeGroup,
                    replayedAddon
                )
                handoffStages.noteStage(pending, "player-launched")
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "handoff: player launched"
                )
                pendingAutoPlay = null
                // The names the resolve recorded travel with the cached rows,
                // so a replay hands the player the same picture rather than an
                // all-unknown list (see PlayedLinkCache.CachedPlay.addons). An
                // entry stored before they were kept answers an empty list,
                // which is the old, safe default (see SourceAddonSession).
                screen = pending.toPlayerScreen(
                    replay,
                    cached.sources,
                    cached.addons,
                    clearLogo = resolvedLogoFor(
                        pending.parentType,
                        pending.parentId,
                        pending.clearLogoUrl
                    )
                ).copy(linkCacheKey = pending.streamKey)
                handoffStages.forget(pending)
                return@LaunchedEffect
            }
            // Every cached source is taller than the ceiling: resolve afresh,
            // where the whole ranked list - beyond the ten the cache keeps - is
            // in front of the cap.
            Log.i(TAG, "played-link replay is above the auto-play ceiling; resolving")
        }
        val torBoxRequest = TorBoxResolve.TorBoxRequest(
            season = pending.target.season,
            episode = pending.target.episode,
            runtimeMinutes = pending.target.runtimeMinutes,
            parentId = pending.parentId
        )
        handoffStages.noteStage(pending, "resolve")
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: resolve start"
        )
        val resolveStartedAt = System.currentTimeMillis()
        val resolved = streamsViewModel.resolve(
            pending.target.contentType,
            pending.target.streamId,
            // The episode's own length goes with the request: it is what lets
            // the ranker score a file's size as a density rather than as bulk
            // (see StreamRanker), which is the difference between a healthy
            // 45-minute encode and a bloated one.
            pending.target.runtimeMinutes,
            // Spec round 2, F1: the fast-good head's resolve starts inside the
            // collection grace, on THIS press's scope. The walk below joins it
            // (one resolve per hash), and the splash's Back press cancels the
            // effect this launch belongs to, so it stops with the screen.
            onPremintHead = { row -> launch { TorBoxResolve.premint(context, row, torBoxRequest) } },
            tmdbId = ImageOverrides.tmdbIdOf(pending.parentId),
            seasonCount = pending.totalEpisodesInSeason ?: pending.target.totalEpisodesInSeason,
            showTitle = EpisodeMatch.matchableShowTitle(pending.target.displayName),
            showYear = pending.target.year
        )
        val resolveMs = System.currentTimeMillis() - resolveStartedAt
        handoffStages.noteStage(pending, "resolve-done")
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: resolve done rows=${resolved.streams.size} " +
                "complete=${resolved.complete && resolved.failedAddons.isEmpty()} ms=$resolveMs"
        )
        // A Back press cancels this effect - the splash's own BackHandler clears
        // `pendingAutoPlay`, which is this LaunchedEffect's key - but the
        // fail-soft catches below and inside the resolve can swallow the
        // CancellationException and let this body run on. Re-check here, before
        // the walk spends its budget, and again before anything is handed over
        // (spec 2026-12-01, V4: a cancelled resolve must not launch a player).
        currentCoroutineContext().ensureActive()
        // The local ordering leg between resolve-done and the prefetch: if the
        // pending watchdog expires here, the timeout names `order`.
        handoffStages.noteStage(pending, "order")
        // Binge continuation: when this auto-play is the next episode of a
        // show whose previous stream carried a Stremio bingeGroup, reorder
        // the sources so group/addon matches win (see BingeGroupResolver).
        // Fallback OFF additionally collapses the list to nothing so the
        // picker is shown instead of silently playing a different provider.
        // Either half of the handoff is context enough: the group is what a
        // tagging provider continues with, and the addon is the fallback for
        // one that stopped tagging consecutive files - the case where the
        // viewer sees a different, working addon being forgotten every
        // episode. Requiring a group skipped the resolver entirely there.
        val streams = resolved.streams
        // The binge identity this launch continues from: handed over when the
        // player launched the next episode, and RECALLED from what this show was
        // last played with when it is a cold start (audit S-F5 - every other
        // path had it, so a binge kept one provider for ten episodes and then
        // jumped on the first Play pressed from Detail after a restart).
        val continuedFrom = if (pending.bingeGroup.isNullOrBlank() &&
            pending.addonName.isNullOrBlank()
        ) {
            BingeGroupMemory.recall(context, pending.parentId)
        } else {
            null
        }
        // Whether every stream add-on was collected for this answer. Auto-play
        // stops collecting a grace after its first STRONG head (see
        // AppPreferences.getAutoPlayWaitMs - the viewer's Auto-play Wait), so
        // this path is the
        // one caller that routinely acts on a truncated list. Acting on it is
        // the point - the viewer pressed play - but the truncation has to be
        // read here rather than discovered later: a truncated list must not be
        // remembered as this target's played links (see the cache write below),
        // or a replay would keep replaying one add-on's rows.
        // A failed add-on is a HOLE in the answer even when every add-on that
        // did answer has spoken: the picker says so above the rows, so the cache
        // must agree (spec C18). `complete` alone is the collection loop's own
        // word for "nobody was still fetching", not for "everybody answered".
        val completeAnswer = resolved.complete && resolved.failedAddons.isEmpty()
        // BingeGroupResolver.orderedForNextEpisode is synchronous local list +
        // preference filtering; it performs no suspending work and cannot hang.
        val bingeGroupWanted = pending.bingeGroup ?: continuedFrom?.bingeGroup
        val addonWanted = pending.addonName ?: continuedFrom?.addonName
        val addonOf = addonLookup(resolved.streams)
        val preferredLanguage = AppLanguage.preferredContentLanguage(context)
        val debridForBinge = DebridAddons.forDevice(context)
        val cachedForBinge = com.kennyb1201.kbstream.data.debrid.TorBoxClient
            .knownCached(streams.map { it.infoHash })
        val episodeForBinge = pending.target.season?.let { season ->
            pending.target.episode?.let { ep -> season to ep }
        }
        val bingeEpisodeContext = EpisodeMatch.Context(
            runtimeMinutes = pending.target.runtimeMinutes,
            preferredLanguage = preferredLanguage,
            showTitle = EpisodeMatch.matchableShowTitle(pending.target.displayName),
            showYear = pending.target.year
        )
        val hasBingeContext = !(bingeGroupWanted.isNullOrBlank() && addonWanted.isNullOrBlank())
        val bingeOrdered = if (!hasBingeContext) {
            streams
        } else {
            BingeGroupResolver.orderedForNextEpisode(
                context = context,
                streams = streams,
                previousBingeGroup = bingeGroupWanted,
                previousAddonName = addonWanted,
                addonOf = addonOf,
                episode = episodeForBinge,
                episodeContext = bingeEpisodeContext,
                debridAddons = debridForBinge,
                cachedHashes = cachedForBinge
            )
        }
        // Batch A5: fallback OFF stops autoplay but the picker keeps its rows.
        val bingeAllowsAutoplay = if (!hasBingeContext) {
            true
        } else {
            BingeGroupResolver.autoplayMayStart(
                context = context,
                streams = streams,
                previousBingeGroup = bingeGroupWanted,
                previousAddonName = addonWanted,
                addonOf = addonOf,
                episode = episodeForBinge,
                episodeContext = bingeEpisodeContext,
                debridAddons = debridForBinge,
                cachedHashes = cachedForBinge
            )
        }
        val orderedRaw = bingeOrdered
        // The tapped cloud file, at the HEAD of the walk's candidates: the
        // resolve above only ever answers add-on rows (the cloud question is
        // the picker's - StreamsViewModel.requestCloudRows), so the file the
        // viewer pressed would otherwise not be in the set at all. Seeded AFTER
        // the resolve and BEFORE the walk, which leaves the resolve untouched
        // and lets the walk's existing cloud branch prepare it: one
        // `requestdl`, inside the same budget. No new resolve path.
        // The add-on for each source, in the same order the advance will walk:
        // the binge resolver above may have re-ordered the list, so the names
        // are resolved by stream identity rather than by their old position.
        // Auto-play takes the episode this request is for, then a source that
        // says nothing about the episode - and never one whose own name
        // declares another episode (see EpisodeMatch). Where that leaves no
        // source at all, the picker below opens with each file's own
        // declaration on its card, instead of the wrong episode starting by
        // itself: "Paw Patrol is playing the wrong episodes" was a head of the
        // list the app could see was not the episode and started anyway.
        //
        // The pick is then WALKED (see AutoplayWalk): a hash row that cannot be
        // prepared hands over to the next candidate instead of launching a dead
        // link. This path is Continue Watching and the next-episode advance, and
        // it used to launch its pick straight to the player with no resolve step
        // at all - an unresolved head there was a launch that showed nothing.
        // The identity this launch is continuing with, read the same way the
        // ordering above reads it, and handed to the pick as a tie-break INSIDE
        // an episode tier (audit S-F4): the reorder alone could put the same
        // provider first and still be passed over, because the tier scan takes
        // a declared episode ahead of a silent file from that provider. A
        // declared match still wins outright - the identity never crosses a
        // tier (see EpisodeMatch.autoplayPick).
        // F3: binge promotion is re-fenced after it runs here too. The promotion
        // may only move a row inside its language/debrid cell; otherwise a silent
        // binge row could head English rows on the next-episode path.
        val languageDemotedAddons = orderedRaw.mapNotNull { addonOf(it) }.filter { addon ->
            com.kennyb1201.kbstream.data.player.AudioLanguageMismatchMemory.isDemoted(
                context,
                pending.parentId,
                addon
            )
        }.toSet()
        val languageAdjusted = SourceAddonPreference.demoteLanguageMismatch(
            streams = orderedRaw,
            addonOf = addonOf,
            demotedAddons = languageDemotedAddons,
            preferredLanguage = preferredLanguage
        )
        val ordered = if (languageAdjusted.size > 1) {
            SourceAddonPreference.fenceByDebridClass(
                streams = languageAdjusted,
                addonOf = addonOf,
                debridAddons = debridForBinge,
                cachedHashes = com.kennyb1201.kbstream.data.debrid.TorBoxClient
                    .knownCached(languageAdjusted.map { it.infoHash }),
                preferredLanguage = preferredLanguage
            )
        } else {
            languageAdjusted
        }
        val tappedRow = pending.cloudMatch?.let { TorBoxCloudPicker.rowStream(it) }
        val walkCandidates = tappedRow?.let { listOf(it) + ordered } ?: ordered
        // ONE pick constructor for every surface (spec C19): the episode rules,
        // the binge tie-break and the ceiling are built here the same way the
        // pickers build them, so auto-play cannot decide differently depending
        // on which screen opened the episode.
        val bingeWanted = AutoplayPick.Binge(bingeGroupWanted, addonWanted)
        // Recorded, not inferred: the walk answers with the PREPARED stream (a
        // copy), so identity afterwards cannot say whether the tapped row is
        // what started. Both are set by the resolve wrapper below.
        var tappedTried = false
        var tappedStarted = false
        val pendingTmdbId = ImageOverrides.tmdbIdOf(pending.parentId)
        val pendingSeasonCount = pending.totalEpisodesInSeason ?: pending.target.totalEpisodesInSeason
        // episodeMatchContext reads only local scheme/order stores and parses
        // stream names synchronously; it cannot await a network response.
        val pendingMatchContext = com.kennyb1201.kbstream.data.player.episodeMatchContext(
            context = context,
            streamId = pending.target.streamId,
            parentId = pending.parentId,
            tmdbId = pendingTmdbId,
            runtimeMinutes = pending.target.runtimeMinutes,
            season = pending.target.season,
            seasonCount = pendingSeasonCount,
            streams = walkCandidates,
            showTitle = EpisodeMatch.matchableShowTitle(pending.target.displayName),
            showYear = pending.target.year,
            episode = pending.target.episode
        )
        // C1: what the walk's pick calls saw, so a no-start line can name the
        // cause instead of the generic reason=no-start alone.
        var walkPickCalls = 0
        var walkPickedAny = false
        var walkPickNullTitleDemoted = false
        val autoplayPick: (List<Stream>) -> Stream? = { remaining ->
            walkPickCalls++
            // A tapped file is a press on ONE file, so it is picked ahead of
            // every rule - the episode tiers, the binge tie-break, the ceiling
            // - the same latitude a manual press on a picker row has. The
            // file's own name declares the episode this target is for (the
            // dialog's season/episode came from the same fileSpan parse), so
            // there is nothing here for the wrong-episode guard to catch.
            val tapped = remaining.firstOrNull { row -> row === tappedRow }
            val picked = tapped ?: AutoplayPick.pick(
                context = context,
                remaining = remaining,
                season = pending.target.season,
                episode = pending.target.episode,
                runtimeMinutes = pending.target.runtimeMinutes,
                binge = bingeWanted,
                addonOf = addonOf,
                // The same set the resolve's ranker speaks for (see
                // DebridAddons): a debrid pick is never gated by the learned
                // bitrate ceiling.
                debridAddons = DebridAddons.forDevice(context),
                // The show, so a source the viewer picked by hand for this
                // episode is the one this launch starts (spec 2026-11-15).
                parentId = pending.parentId,
                tmdbId = pendingTmdbId,
                seasonCount = pendingSeasonCount,
                episodeContext = pendingMatchContext
            )
            if (picked == null) {
                walkPickNullTitleDemoted = remaining.isNotEmpty() && remaining.all { row ->
                    EpisodeMatch.titleVerdict(row, pendingMatchContext) == EpisodeMatch.Verdict.DIFFERENT
                }
            } else {
                walkPickedAny = true
            }
            picked
        }
        // Warm the cached-answer memo for the WHOLE candidate set in one request
        // (m19): the badge pass is fire-and-forget, so an autoplay launched from
        // Detail or Continue Watching on a fresh process reached this walk with
        // a cold memo - and the walk then paid one live cached-check per hash
        // row, serially, out of its own budget. Afterwards every row's own
        // check in `playableStream` is a memo hit. Best-effort inside (see
        // TorBoxResolve.prefetchCached), so a failed prefetch degrades to
        // exactly the per-row behaviour this had, rather than failing the walk;
        // the prefetch runs BEFORE the budget starts, so its own request is not
        // charged to the walk.
        // Bounded: the warm is one concurrent wave (see
        // TorBoxResolve.PREFETCH_WAVE_HASHES), and this wrapper is the true
        // ceiling around it so a large list cannot hold the splash forever.
        handoffStages.noteStage(pending, "prefetch")
        val prefetchWave = TorBoxResolve.prefetchWave(walkCandidates)
        val prefetchStartedAt = System.currentTimeMillis()
        withTimeoutOrNull(HANDOFF_PREFETCH_TIMEOUT_MS) {
            TorBoxResolve.prefetchCached(context, walkCandidates)
        }
        val prefetchMs = System.currentTimeMillis() - prefetchStartedAt
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: prefetch hashes=${prefetchWave.hashes.size} capped=${prefetchWave.capped} ms=$prefetchMs"
        )
        // Cached Instant wins ties in the WALK (spec F5): the batch above has
        // just told the memo which hashes this account holds, and a held hash is
        // a link away while an equal neighbour is a torrent hunt. Promotion is
        // within a tier (same declared resolution, language class and known-bad
        // verdict), so it never passes a better row and never reorders the
        // picker on screen - only the candidate list this walk reads.
        //
        // Not when the viewer pressed ONE cloud file: that press names the row it
        // wants first, and a promotion in front of it would override the press.
        val walkCached = TorBoxClient.knownCached(walkCandidates.map { it.infoHash })
        val walkOrdered =
            if (tappedRow != null) {
                walkCandidates
            } else {
                CachedInstantPromotion.promote(
                    walkCandidates,
                    walkCached,
                    com.kennyb1201.kbstream.data.settings.AppLanguage
                        .preferredContentLanguage(context)
                )
            }
        // One TOTAL budget for the walk (spec C20): the per-call timeouts stay
        // as they are on each request, and this bounds their sum, so the worst
        // case is a picker rather than minutes of "Finding sources…".
        val walkStartedAt = System.currentTimeMillis()
        handoffStages.noteStage(pending, "walk")
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: walk start candidates=${walkOrdered.size}"
        )
        // Each playableStream call here is inside AutoplayWalk's per-attempt
        // withTimeoutOrNull(leftMs) (and its race runs under the same slice),
        // with TorBoxResolve's HTTP call timeouts inside that; the total budget
        // is AutoplayWalk.DEFAULT_BUDGET_MS.
        var noStartReason: String? = null
        val start = if (!bingeAllowsAutoplay) {
            noStartReason = "binge-fallback-off"
            null
        } else {
            AutoplayWalk.start(
                candidates = walkOrdered,
                pick = autoplayPick,
                resolve = { row ->
                    val prepared = TorBoxResolve.playableStream(context, row, torBoxRequest)
                    // The tapped file gets a cloud row's preparation, not a hash
                    // one: the walk mints its link through the same `requestdl`
                    // call and counts the attempt against the budget.
                    if (row === tappedRow) {
                        tappedTried = true
                        tappedStarted = prepared != null
                    }
                    prepared
                },
                // Spec round 2, F2: two hash rows the account already holds, in
                // the same tier, resolve at the same time and the first link wins.
                // A press that named a row (a tapped cloud file) never races;
                // cached-only create-first is allowed on either leg (Batch C).
                canRace = { first, second ->
                    tappedRow == null &&
                        TorBoxInstantRules.canRace(first, second, walkCached, preferredLanguage) {
                            TorBoxResolve.mayCreate(context, it)
                        }
                },
                onRace = TorBoxResolve::noteRace
            )
        }
        if (start == null && noStartReason == null) {
            noStartReason = when {
                walkPickedAny -> "walk-exhausted"
                walkPickNullTitleDemoted -> "titleDemoted"
                else -> "pick-null"
            }
        }
        val walkSpentMs = System.currentTimeMillis() - walkStartedAt
        // The walk's own attempt boundary is `withTimeoutOrNull`, and a preparer
        // that caught a cancellation answers null - which reads exactly like an
        // unplayable source. So the walk can finish AFTER the viewer backed out;
        // acting on it would pull a player over the screen they went back to.
        // Nothing below this line runs for a cancelled press.
        currentCoroutineContext().ensureActive()
        handoffStages.noteStage(pending, "walk-done")
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: walk done started=${start != null} ms=$walkSpentMs"
        )
        // Spec F3.6: what became of the tapped file, in the words the rank
        // block and the session ring both use.
        val tappedNote = if (tappedRow == null) "" else when {
            tappedStarted -> " · tapped"
            tappedTried -> " · tapped file unpreparable, " +
                if (start != null) "walked" else "picker"
            else -> " · tapped file not attempted, " +
                if (start != null) "walked" else "picker"
        }
        // Recorded, not inferred from the head of the list: this is the
        // episode-handoff path a wrong episode is reported from, and the rank
        // block cannot say whether auto-play started anything at all (see
        // StreamRankReport.noteAutoPlay).
        com.kennyb1201.kbstream.data.reporting.StreamRankReport.noteAutoPlay(
            (start?.let { picked ->
                "started · ${StreamRanker.labelOf(picked.stream)}" +
                    if (picked.resolved) {
                        if (tappedStarted) " (prepared from your TorBox file)"
                        else " (prepared from its hash)"
                    } else "" +
                        if (completeAnswer) "" else " · from a TRUNCATED answer"
            } ?: "none - the picker is showing instead " +
                "(episode length ${
                    pending.target.runtimeMinutes?.let { "$it min" } ?: "unknown"
                })") +
                tappedNote +
                // The four facts a "wrong pick on a slow evening" report needs
                // (spec I19): the ceiling that applied, how long the walk had,
                // how long it spent, whether the add-ons all answered, and which
                // ones did not.
                " · cap=${
                    AppPreferences.getEffectiveAutoPlayQuality(context).takeIf { it > 0 }
                        ?.let { "${it}p" } ?: "none"
                }" +
                " · walk=${walkSpentMs}ms/${AutoplayWalk.DEFAULT_BUDGET_MS}ms" +
                " · complete=$completeAnswer" +
                (if (resolved.failedAddons.isEmpty()) ""
                else " · failed=${resolved.failedAddons.joinToString(",")}")
        )
        // ...and in the session ring, which is what COPY DIAGNOSTICS reads
        // first: the rank block describes the LIST, this says what was actually
        // started from it (spec I15).
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "autoplay: " +
                (start?.let { picked ->
                    "started ${StreamRanker.labelOf(picked.stream)}" +
                        if (picked.resolved) " (prepared)" else ""
                } ?: "none - picker") +
                tappedNote
        )
        // A truncated answer is a PARTIAL sources list, and the viewer is about
        // to see it in the player (spec C27). One marker, here, rather than a
        // second one in the picker: this is the path that skips the picker.
        if (start != null && !completeAnswer) {
            showPillToast(
                context,
                if (resolved.failedAddons.isEmpty()) {
                    "Some sources did not answer - this list is partial"
                } else {
                    "Some sources did not answer (${resolved.failedAddons.joinToString(", ")})"
                }
            )
        }
        if (start != null) {
            handoffStages.noteStage(pending, "player-launched")
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "handoff: player launched"
            )
        } else {
            handoffStages.noteStage(pending, "picker")
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "handoff: picker reason=no-start"
            )
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "handoff: picker no-start cause=${noStartReason ?: "pick-null"}"
            )
        }
        pendingAutoPlay = null
        screen = if (start != null) {
            // The list handed to the player is the walked one: the prepared
            // stream is IN it where its hash row was, so "next source" continues
            // from the right place, and the rows the walk refused are NOT (a
            // dead hash that stayed in the list was the next-source press after
            // a walk that had already given up on it). The names are resolved
            // against THAT list, by stream identity, so a removal cannot shift
            // them; the prepared row answers null because the payload never
            // described it, which is "unknown add-on" rather than a wrong one.
            val startedSources = start.sources
            val startedAddons = addonsFor(startedSources)
            // The identity this session is now continuing with, stored against
            // the show so a cold Play press starts from the same provider
            // (see BingeGroupMemory and the cold recall above).
            BingeGroupMemory.remember(
                context,
                pending.parentId,
                start.stream.bingeGroup,
                startedAddons.getOrNull(startedSources.indexOf(start.stream))
            )
            if (pending.isNextEpisodeAdvance) {
                // Not remembered either: caching the advance's ordering would
                // hand the NEXT replay of this episode the same stale ordering
                // the get above just refused. A fresh start (no binge identity)
                // is the case the cache is for.
                pending.toPlayerScreen(
                    start.stream,
                    startedSources,
                    startedAddons,
                    clearLogo = resolvedLogoFor(
                        pending.parentType,
                        pending.parentId,
                        pending.clearLogoUrl
                    )
                )
            } else {
                // Remember what actually started - the RESOLVED stream, so a
                // replay within the link's lifetime replays the CDN link rather
                // than the hash it had to prepare first. Only a COMPLETE answer
                // is remembered: the cache's real job is the "next source" list
                // handed to the player, and caching one add-on's rows as if they
                // were the target's would put the truncated set back in front of
                // the viewer on every replay.
                if (completeAnswer) {
                    PlayedLinkCache.remember(
                        context,
                        pending.streamKey,
                        start.stream,
                        startedSources,
                        startedAddons
                    )
                }
                // ...and stamp the key on the player screen as well, exactly as
                // the cache-hit path above does: the key is the invalidation
                // handle the player uses when this freshly-resolved link turns
                // out to be dead before its first frame. Without it only a
                // REPLAY (a cache hit) could heal the entry, so one more launch
                // replayed the corpse. Only when there IS an entry to heal -
                // a truncated answer was not cached (above), so there is no
                // entry for this key and nothing to stamp.
                pending.toPlayerScreen(
                    start.stream,
                    startedSources,
                    startedAddons,
                    clearLogo = resolvedLogoFor(
                        pending.parentType,
                        pending.parentId,
                        pending.clearLogoUrl
                    )
                ).let { player ->
                        if (completeAnswer) player.copy(linkCacheKey = pending.streamKey) else player
                    }
            }
        } else {
            pending.toStreamsScreen()
        }
        handoffStages.forget(pending)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val last = handoffStages.lastStage(pending)
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "handoff: resolve failed stage=$last error=${error.javaClass.simpleName}"
            )
            if (pendingAutoPlay === pending) {
                pendingAutoPlay = null
                screen = pending.toStreamsScreen()
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "handoff: picker reason=resolve-failed"
                )
                handoffStages.forget(pending)
            }
        }
    }

    // Sibling shell-owned watchdog for the splash: the cover must have a
    // bounded lifetime even if the resolve leg never settles. Keyed on the same
    // pending instance; Back clears pending, which disarms this effect too.
    LaunchedEffect(pendingAutoPlay) {
        val pending = pendingAutoPlay ?: return@LaunchedEffect
        val capMs = NextEpisodeHandoffRules.splashCapMs(
            AppPreferences.getAutoPlayWaitMs(context)
        )
        delay(capMs)
        if (!NextEpisodeHandoffRules.watchdogOwnsPending(pending, pendingAutoPlay)) {
            return@LaunchedEffect
        }
        val last = handoffStages.lastStage(pending)
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: timeout stage=$last capMs=$capMs"
        )
        handoffStages.noteStage(pending, "picker")
        pendingAutoPlay = null
        screen = pending.toStreamsScreen()
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "handoff: picker reason=timeout"
        )
        handoffStages.forget(pending)
    }

    // One judge for the shell-owned pre-phase attempt: the seam's graph
    // destination, without the player overlay, decides whether the attempt is
    // still on screen. This lives at shell level, not inside renderScreen: the
    // exiting destination during a transition would otherwise judge the fresh
    // attempt against its own `current` and retire it.
    val mirrorDestination = navSeam.mirrorDestination
    val detailAttemptForRetire = detailArrivalAttempt
    LaunchedEffect(mirrorDestination, detailAttemptForRetire) {
        if (shouldRetireDetailAttempt(detailAttemptForRetire, mirrorDestination)) {
            retireDetailAttempt("navigate")
        }
    }

    // The pre-phase cover has the same cap and the same instance-identity rule,
    // armed only while the cover predicate holds (auto-select OFF never yanks a
    // viewer reading Detail). Expiry cancels delivery for this arrival forever
    // and lands on the exact target's picker (auto-select suppressed), or on
    // the billboard's Detail with its one-shot cancelled.
    LaunchedEffect(detailArrivalAttempt) {
        val attempt = detailArrivalAttempt ?: return@LaunchedEffect
        if (!detailPrephaseCoverWanted(attempt, AppPreferences.getAutoSelectStream(context))) {
            return@LaunchedEffect
        }
        val capMs = NextEpisodeHandoffRules.splashCapMs(
            AppPreferences.getAutoPlayWaitMs(context)
        )
        delay(capMs)
        if (!NextEpisodeHandoffRules.watchdogOwnsPending(attempt, detailArrivalAttempt)) {
            return@LaunchedEffect
        }
        if (pendingAutoPlay != null) return@LaunchedEffect
        val onDetail = screen as? Screen.Detail ?: return@LaunchedEffect
        if (!detailAttemptMatches(attempt, onDetail)) return@LaunchedEffect
        if (!detailPrephaseCoverWanted(attempt, AppPreferences.getAutoSelectStream(context))) {
            return@LaunchedEffect
        }
        val lastGate = lastDetailPrephaseGate ?: "none"
        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
            "prephase: timeout gate=$lastGate capMs=$capMs timeoutSuppress=none"
        )
        cancelledDetailAttempt = attempt
        detailArrivalAttempt = null
        HandoffMemory.forgetArrival()
        lastDetailPrephaseGate = null
        detailAttemptStartedAtMs = 0L
        val target = attempt.pendingTarget
        if (target != null) {
            // A3: timeout landing does not suppress auto-select for a CW play
            // intent. Loop safety is the cancelled-arrival identity above:
            // returning to Detail sees arrivalSuppressed and never re-delivers.
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "prephase: picker reason=timeout autoSelectSuppress=none"
            )
            screen = Screen.Streams(
                target = target,
                parentId = attempt.id,
                returnTo = attempt.copy(pendingTarget = null, autoPlay = false),
                parentType = attempt.type,
                itemPoster = attempt.itemPoster,
                backdropUrl = attempt.itemBackdrop,
                clearLogoUrl = attempt.itemClearLogo,
                overview = attempt.itemOverview
            )
        }
    }

    // One routing table for launch-intent extras, shared by the cold launch
    // below and by a warm one ([incomingIntent], see MainActivity.onNewIntent).
    // Living in one place is the fix: the extras used to be read inline in a
    // one-shot effect, so an intent delivered to an already-running activity was
    // dropped on the floor.
    //
    // Returns true when the intent named a launcher card or a reminder - a
    // destination the user just asked for, which is what makes the startup-only
    // dropped-handoff recovery below stand down. A spoken query deliberately
    // does not (it never did: the recovery could override it).
    fun applyLaunchIntentExtras(intent: Intent?): Boolean {
        // Batch Q share target: shared text/URL lands in Search pre-filled.
        if (intent?.action == Intent.ACTION_SEND) {
            // Batch G4: a shared playlist link offers add-source in Live TV,
            // never a Search seed. Ordinary shared text keeps the old route.
            val sharedPlaylist = com.kennyb1201.kbstream.ui.search.ShareTargetRules
                .playlistShareUrl(
                    intent.getCharSequenceExtra(Intent.EXTRA_TEXT),
                    intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)
                )
            if (!sharedPlaylist.isNullOrBlank()) {
                com.kennyb1201.kbstream.ui.iptv.GuideSetupRequest
                    .offerSharedPlaylist(sharedPlaylist)
                screen = Screen.Guide()
                return true
            }
            val shared = com.kennyb1201.kbstream.ui.search.ShareTargetRules.extractQuery(
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT),
                intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)
            )
            if (!shared.isNullOrBlank()) {
                SearchSeed.set(shared)
                screen = Screen.Search
                return true
            }
        }
        // A Continue Watching widget row tap (spec 2026-11-13, F1): the widget
        // carries the same facts a rail card press carries, and this resolves
        // them into the same auto-playing Detail destination (see
        // [cwWidgetDetailScreen]). It must be read before the launcher route
        // below, which would otherwise open Detail WITHOUT resuming - the
        // widget's single tap has to reach the player.
        val widgetParentId = intent?.getStringExtra(CwWidgetTap.EXTRA_PARENT_ID)
        if (intent != null && !widgetParentId.isNullOrBlank()) {
            screen = cwWidgetDetailScreen(
                parentType = intent.getStringExtra(CwWidgetTap.EXTRA_PARENT_TYPE),
                parentId = widgetParentId,
                streamId = intent.getStringExtra(CwWidgetTap.EXTRA_STREAM_ID),
                showTitle = EpisodeMatch.matchableShowTitle(intent.getStringExtra(CwWidgetTap.EXTRA_TITLE)),
                episodeTitle = intent.getStringExtra(CwWidgetTap.EXTRA_EPISODE_TITLE),
                season = if (intent.hasExtra(CwWidgetTap.EXTRA_SEASON)) {
                    intent.getIntExtra(CwWidgetTap.EXTRA_SEASON, 0)
                } else {
                    null
                },
                episode = if (intent.hasExtra(CwWidgetTap.EXTRA_EPISODE)) {
                    intent.getIntExtra(CwWidgetTap.EXTRA_EPISODE, 0)
                } else {
                    null
                },
                positionMs = intent.getLongExtra(CwWidgetTap.EXTRA_POSITION_MS, 0L),
                poster = intent.getStringExtra(CwWidgetTap.EXTRA_POSTER),
                // A card the viewer has not started opens its Detail instead of
                // resuming a playhead it does not have (spec 2026-11-16, F4).
                // Absent means resume, which is what a pre-fix row meant.
                isResume = intent.getBooleanExtra(CwWidgetTap.EXTRA_IS_RESUME, true)
            )
            return true
        }

        // Google Assistant / launcher shortcut destination (spec 2026-11-13, F1
        // and F3). One vocabulary, two carriers - the matched inline-inventory
        // shortcut id arrives as an extra from `OPEN_APP_FEATURE`, and a
        // long-press shortcut arrives as a `kbstream://assistant/...` link - so
        // both are read through the same parser. Read before the launcher route
        // below: a "play <title>" hand-off from VoiceSearchActivity carries
        // launcher extras too, and this arm never names them.
        when (
            com.kennyb1201.kbstream.ui.assistant.AssistantLaunch.destination(
                feature = intent?.getStringExtra(
                    com.kennyb1201.kbstream.ui.assistant.AssistantLaunch.EXTRA_FEATURE
                ),
                link = intent?.dataString
            )
        ) {
            com.kennyb1201.kbstream.ui.assistant.AssistantLaunch.CONTINUE_WATCHING -> {
                // Home's own rail, with the landing the card menus use: the
                // request survives `singleTop` because Home reads its signal as
                // Compose state (see HomeContinueWatchingRequest).
                com.kennyb1201.kbstream.ui.home.HomeContinueWatchingRequest.request()
                screen = Screen.Home
                return true
            }

            com.kennyb1201.kbstream.ui.assistant.AssistantLaunch.SEARCH -> {
                screen = Screen.Search
                return true
            }

            com.kennyb1201.kbstream.ui.assistant.AssistantLaunch.LIBRARY -> {
                screen = Screen.Library
                return true
            }

            null -> Unit
        }

        val launcherType = intent?.getStringExtra(TvLauncherPublisher.EXTRA_TYPE)
        val launcherId = intent?.getStringExtra(TvLauncherPublisher.EXTRA_ID)
        val reminderChannelId =
            intent?.getStringExtra(NotificationCenter.EXTRA_REMINDER_CHANNEL_ID)
        val reminderProfileId =
            intent?.getStringExtra(NotificationCenter.EXTRA_REMINDER_PROFILE_ID)
        val spokenQuery = intent?.getStringExtra(SearchSeed.EXTRA_QUERY)
        // A followed-team game reminder: open the hub. The hub is its own
        // Screen, reached from the guide's header, and this is the same
        // destination - the reminder deep link adds no new entry point.
        if (intent?.getBooleanExtra(NotificationCenter.EXTRA_OPEN_SPORTS, false) == true) {
            screen = Screen.Sports()
            return true
        }
        when (
            val route = resolveLaunchIntentRoute(
                launcherType = launcherType,
                launcherId = launcherId,
                reminderChannelId = reminderChannelId,
                spokenQuery = spokenQuery
            )
        ) {
            is LaunchIntentRoute.Channel -> {
                // H1: a reminder belongs to its owning profile. Switch to it
                // before the guide resolves the channel, so the tap never
                // tunes under whichever profile happened to be active.
                if (!reminderProfileId.isNullOrBlank()) {
                    val owner = com.kennyb1201.kbstream.data.sync.ProfileManager
                        .profiles.value.firstOrNull { it.id == reminderProfileId }
                    if (owner != null &&
                        owner.id != com.kennyb1201.kbstream.data.sync.ProfileManager
                            .activeProfile.value?.id
                    ) {
                        com.kennyb1201.kbstream.data.sync.ProfileManager
                            .setActive(context, owner)
                    }
                }
                // A live-TV reminder tap: the reminder stores the channel but
                // not its stream URL, so hand the id to the guide, which
                // resolves it against the playlist it loads and plays it (see
                // PendingChannelTune).
                PendingChannelTune.set(route.channelId)
                screen = Screen.Guide()
            }

            is LaunchIntentRoute.Title -> {
                // A launcher Watch Next card, or one of the suggestions our own
                // global-search provider contributes.
                screen = Screen.Detail(route.type, route.id, returnTo = Screen.Home)
            }

            is LaunchIntentRoute.Query -> {
                // Voice / system search (see VoiceSearchActivity): land on
                // Search with the spoken query already submitted instead of an
                // empty field. The seed is also read by the Search screen
                // itself, which covers the warm case where the view model
                // already exists.
                SearchSeed.set(route.query)
                screen = Screen.Search
            }

            null -> Unit
        }
        return !reminderChannelId.isNullOrBlank() ||
            !launcherType.isNullOrBlank() ||
            !launcherId.isNullOrBlank()
    }

    // MyAnimeList's OAuth links (spec 2026-11-13, F1; 2026-11-14, F2). Two
    // shapes, both on kbstream://oauth/mal: the CALLBACK from the browser after
    // the viewer approves, and ?connect=1 - what a TV shows as a QR code, because
    // MAL has no device flow and a TV has no usable browser for this one.
    //
    // ONE ROUTER, TWO ARRIVALS (F2b). A link reaches this activity in exactly two
    // shapes - the cold launch's own intent, and `onNewIntent` into the running
    // singleTop activity - and each shape used to carry its own copy of this
    // when. A copy is how one of them goes quiet: the cold one never logged a
    // failed exchange, and neither said anything when the start link could not
    // open MAL's page. Both arrivals now call the same function, so a shape can
    // only lose the link if it stops calling it, which the contract test pins.
    //
    // The failure is VISIBLE (F2a): a scanned QR in a build with no MAL app id
    // used to open the app and stop, silently. It now says so through the app's
    // one feedback channel, which is drawn above whatever screen is showing.
    val malFeedback = LocalKBFeedback.current

    // The exchange is NOT run in the effect that noticed the link (F2b). The
    // warm consumer right below clears `incomingIntent`, which restarts every
    // effect keyed on it - and a coroutine cancelled at that point is a network
    // exchange stopped mid-flight: the app comes back, nothing connects, and
    // nothing is logged that says why. This scope is not keyed, so it survives
    // the clear and finishes what the viewer already approved in the browser.
    val malRouteScope = rememberCoroutineScope()

    // One callback link, one exchange. MAL's code is single-use, and the same
    // intent can be seen twice (a restart of the effect that read it, or the
    // activity re-reading its own launch intent) - the second exchange would
    // fail and report a failure for a connect that already worked.
    //
    // Start links are deliberately NOT deduped: the QR's link is a constant, so
    // scanning it again has to open the browser again.
    var handledMalCallback by remember { mutableStateOf<String?>(null) }

    // ONE failure path for both MAL branches (spec 2026-11-14, F1/F2).
    //
    // The callback branch used to log and nothing else: by the time the browser
    // returns, the dialog the viewer left is gone, so a failed connect landed them
    // back in the app with no sentence anywhere - and logcat is not a surface
    // Kenny can reach. The start branch already showed its sentence, so the two
    // lived in different code and could drift back to silence one at a time. Both
    // now come through here.
    //
    // The RECORD is the other half: COPY DIAGNOSTICS prints CrashReporter's recent
    // events, so the same sentence that was on screen is in the next paste. Only
    // the reason travels - a link, its code, its state and the verifier are never
    // part of it.
    fun showMalFailure(reason: String) {
        val message = com.kennyb1201.kbstream.data.mal.malFailureMessage(reason)
        android.util.Log.w("MalLinks", message)
        CrashReporter.recordEvent("mal", message)
        val host = malFeedback
        if (host != null) {
            // App-wide: the return from the browser can land on Settings, Home or
            // the player, and this is drawn above whichever is showing.
            host.show(message, isError = true)
        } else {
            // No shell above this node (the player's own activities, or a
            // preview): a system toast is worse on a TV but it is still not
            // silence.
            showPillToast(context, message, long = true)
        }
    }

    fun routeMalLink(link: String?) {
        if (link == null) return
        if (MalLinks.isCallback(link)) {
            if (handledMalCallback == link) {
                // A repeat is a suspect in its own right (spec 2026-11-14, F2):
                // recorded rather than swallowed, because "the same link arrived
                // twice" and "the link never arrived" are different bugs.
                CrashReporter.recordEvent(
                    "oauth",
                    OAuthTrace.routeLine("mal", "duplicate callback ignored")
                )
                return
            }
            handledMalCallback = link
            CrashReporter.recordEvent(
                "oauth",
                OAuthTrace.routeLine("mal", "callback, exchange started")
            )
            malRouteScope.launch {
                val result = MalAuth.completeConnect(context, link)
                // Inside the dedupe guard, so a warm+cold double routing shows
                // this once per attempt; success shows nothing.
                if (result is MalAuth.ConnectResult.Failed) {
                    showMalFailure(result.reason)
                } else {
                    // A connect re-opens the rating leg, so anything queued while
                    // the session was dead is due now (spec 2026-11-29, F4) -
                    // the same call the AniList and Kitsu dialogs make.
                    TasteRatingSubmission.onTrackerConnected(
                        context,
                        TasteRatingTracker.MAL
                    )
                }
            }
            return
        }
        if (!MalLinks.isStart(link)) {
            // Only OUR path is worth a line: this router is also handed the
            // AniList link, and its own router speaks for that one.
            if (OAuthTrace.isFor(link, "mal")) {
                CrashReporter.recordEvent(
                    "oauth",
                    OAuthTrace.routeLine("mal", OAuthTrace.notARouteVerdict(link))
                )
            }
            return
        }
        val reason = com.kennyb1201.kbstream.data.mal.malStartFailureMessage(
            MalLinks.openAuthorize(context)
        )
        if (reason == null) {
            CrashReporter.recordEvent(
                "oauth",
                OAuthTrace.routeLine("mal", "start, browser opened")
            )
            return
        }
        CrashReporter.recordEvent(
            "oauth",
            OAuthTrace.routeLine("mal", "start failed: $reason")
        )
        showMalFailure(reason)
    }

    // AniList's code-grant callback (spec 2026-11-14, F3). The same two shapes
    // MAL's router was fixed for, and the same two traps: ONE router for the cold
    // launch's intent and the running activity's `incomingIntent`, and the
    // exchange launched in a scope the warm intent-consumer cannot cancel - that
    // clear restarts every effect keyed on `incomingIntent`, and a coroutine
    // cancelled there is an exchange stopped mid-flight (the MAL race, b8bd7d39a).
    //
    // Deduped by CODE: AniList's codes are single-use, so a second exchange of the
    // same one fails and would report a failure for a connect that already worked.
    // The code is also what identifies the exchange, so the rest of the link does
    // not matter to the guard.
    val anilistRouteScope = rememberCoroutineScope()
    var handledAniListCode by remember { mutableStateOf<String?>(null) }

    // AniList's failure surface (spec 2026-11-14, F3), MAL's twin: the callback
    // branch used to log and nothing else, so a link that ARRIVED and failed at
    // the exchange was still invisible on screen and in the paste.
    fun showAniListFailure(reason: String) {
        val message = com.kennyb1201.kbstream.data.anime.AniListConnectRules
            .anilistFailureMessage(reason)
        android.util.Log.w("AniListLinks", message)
        CrashReporter.recordEvent("anilist", message)
        val host = malFeedback
        if (host != null) {
            host.show(message, isError = true)
        } else {
            showPillToast(context, message, long = true)
        }
    }

    fun routeAniListLink(link: String?) {
        if (link == null) return
        if (!AniListLinks.isCallback(link)) {
            if (OAuthTrace.isFor(link, "anilist")) {
                CrashReporter.recordEvent(
                    "oauth",
                    OAuthTrace.routeLine("anilist", OAuthTrace.notARouteVerdict(link))
                )
            }
            return
        }
        val code = runCatching {
            android.net.Uri.parse(link).getQueryParameter("code")
        }.getOrNull()
        val identity = code ?: link
        if (handledAniListCode == identity) {
            CrashReporter.recordEvent(
                "oauth",
                OAuthTrace.routeLine("anilist", "duplicate callback ignored")
            )
            return
        }
        handledAniListCode = identity
        CrashReporter.recordEvent(
            "oauth",
            OAuthTrace.routeLine("anilist", "callback, exchange started")
        )
        anilistRouteScope.launch {
            val result = AniListAuth.completeConnect(context, link)
            if (result is AniListAuth.ConnectResult.Failed) {
                showAniListFailure(result.reason)
            }
        }
    }

    // Warm arrival: the running activity was handed the link by onNewIntent.
    // Both OAuth schemes arrive the same way, so this one effect routes for both.
    LaunchedEffect(incomingIntent) {
        // A scanned setup QR (spec 2026-12-08): `kbstream://setup?code=…&device=…`
        // opens this app to the approval screen. Its own router, beside the two
        // OAuth ones, and it answers false for any other link - so the order
        // here cannot swallow a callback meant for them.
        SetupTransfer.offerLink(context, incomingIntent?.data?.toString())
        com.kennyb1201.kbstream.ui.sync.PasswordRecovery.offerLink(
            incomingIntent?.data?.toString()
        )
        com.kennyb1201.kbstream.ui.sync.TvPairingApproval.offerLink(
            incomingIntent?.data?.toString()
        )
        // AniList first: the MAL router returns early when there is no link, and
        // a link that is not MAL's must still reach the AniList router.
        routeAniListLink(incomingIntent?.data?.toString())
        routeMalLink(incomingIntent?.data?.toString() ?: return@LaunchedEffect)
    }

    // Warm deep links: an intent delivered to the already-running activity.
    // `singleTop` means the user never sees a re-created activity here, and the
    // compose tree never re-reads `activity.intent`, so without this the
    // launcher card / suggestion / voice query / reminder tap only brought the
    // app forward.
    LaunchedEffect(incomingIntent) {
        val intent = incomingIntent ?: return@LaunchedEffect
        val plainLauncher = isPlainLauncherIntent(
            action = intent.action,
            categories = intent.categories,
            hasData = intent.data != null,
            hasExtras = intent.extras?.isEmpty() == false
        )
        if (
            launchSplashWarmEligible(
                plainLauncherIntent = plainLauncher,
                residentProcess = true,
                reducedMotion = splashReducedMotion
            )
        ) {
            armWarmSplash()
        }
        applyLaunchIntentExtras(intent)
        // Cleared through the activity, so the same intent cannot be routed
        // again if this shell re-enters composition.
        onIncomingIntentConsumed()
    }

    // Cold launch: the same extras off the activity's own intent, plus the
    // startup-only work - recovering a handoff dropped to process death, and
    // reconciling the TV launcher's Continue Watching rail with the in-app
    // watch history (self-healing, cheap).
    LaunchedEffect(Unit) {
        // An OAuth link that arrived with the cold launch (the browser, or a QR
        // scan, started us). The same routers the warm arrival calls: one place
        // decides what a link means, so the two shapes cannot disagree. The
        // arrival is recorded first (spec 2026-11-14, F1) - including the
        // no-data one, which is what a launcher start looks like.
        recordOAuthArrival(warm = false, link = hostActivity?.intent?.data?.toString())
        // A setup QR can start the app cold just as easily as a tracker's
        // callback (the camera hands it to VIEW), so the cold door routes it too.
        SetupTransfer.offerLink(context, hostActivity?.intent?.data?.toString())
        com.kennyb1201.kbstream.ui.sync.PasswordRecovery.offerLink(
            hostActivity?.intent?.data?.toString()
        )
        com.kennyb1201.kbstream.ui.sync.TvPairingApproval.offerLink(
            hostActivity?.intent?.data?.toString()
        )
        routeMalLink(hostActivity?.intent?.data?.toString())
        routeAniListLink(hostActivity?.intent?.data?.toString())

        val handledByExtras =
            applyLaunchIntentExtras(hostActivity?.intent)

        // Safety net: if the app was killed while a next-episode handoff was
        // pending (process death between the player finishing and this
        // activity's result callback ever running), resurface the next episode
        // instead of silently landing on Home. The pending Detail.target routes
        // through the same one-shot Continue Watching autoplay path. Skipped
        // when a launcher deep link is present - that launch intent wins.
        if (handledByExtras) {
            // A launcher deep link wins this launch; retire a BYW ticket from
            // the player exit it superseded so it cannot replay on resume.
            BywHandoff.clear(context)
        } else {
            val pickerOnColdLaunch = profilesExist && coldLaunch && showProfilePicker
            // The BYW ticket is the viewer's explicit last press, so it is
            // checked before actor and next-episode recovery. Never route one
            // profile's press past Who's Watching.
            if (pickerOnColdLaunch) {
                BywHandoff.clear(context)
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "handoff: byw retired-picker source=cold"
                )
            } else {
                BywHandoff.restoreIfDropped(context)?.let { pending ->
                    ActorHandoff.clear(context)
                    NextEpisodeResult.clear(context)
                    routeBywPending(pending, stableBackDestination(screen))
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "handoff: byw routed source=cold " +
                            "action=${pending.action} byw_id=${pending.id}"
                    )
                    return@LaunchedEffect
                }
            }
            // The actor ticket's own safety net, beside the next-episode one
            // below. A cast tap finishes the player with a result whose
            // callback lives in the composition that is being torn down with
            // this activity: a shell recreated while playback was up never runs
            // it, and the ticket would sit unread while the viewer landed on
            // the restored screen mid-film. Resurfacing it here puts them on
            // the person page they tapped, with the paused playback behind it -
            // the same destination the callback builds from the same ticket.
            if (pickerOnColdLaunch) {
                // ...but NOT past Who's Watching. This launch opens on the
                // identity picker, so the playback the ticket names belonged to
                // the profile that was active when the player was up - and the
                // viewer is about to choose one. Retire it instead of opening
                // another profile's session.
                ActorHandoff.clear(context)
            } else {
                ActorHandoff.restoreIfDropped(context)?.let { pending ->
                    screen = Screen.Actor(
                        personId = pending.personId,
                        returnTo = pending.toPlayer(returnTo = stableBackDestination(screen)),
                        entryRole = pending.entryRole,
                        entryCreditKey = pending.entryCreditKey
                    )
                    return@LaunchedEffect
                }
            }
            if (pickerOnColdLaunch) {
                // ...nor past Who's Watching for a next-episode handoff: the
                // profile about to be chosen may not be the one that played,
                // so retire it exactly like the actor ticket above.
                NextEpisodeResult.clear(context)
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "handoff: recovery retired-picker source=cold"
                )
            } else if (NextEpisodeResult.peekPersisted(context) != null) {
                // B1: only a pending ticket pays the bounded graph-attach and
                // callback grace. Peek again after the wait, then let the route
                // claim the ticket at its decision; a late callback that spent
                // it wins and we leave everything alone.
                if (awaitColdNextEpisodeSettle(navController)) {
                    val pending = NextEpisodeResult.peekPersisted(context)
                    if (pending != null && routeRecoveredNextEpisodeHandoff(pending, "cold")) {
                        return@LaunchedEffect
                    }
                }
            }
        }

        val dao = WatchHistoryDatabase.getInstanceScoped(context).watchHistoryDao()
        val entries = runCatchingCancellable { dao.getResumeRowsForLauncher() }.getOrDefault(emptyList())
        TvLauncherPublisher.sync(context, entries)
        // The app's own launcher channel (spec 2026-11-16): created here so it
        // exists after the first launch for the viewer to enable in the
        // launcher's channel list (Projectivy: Edit channels), and republished
        // from the snapshot the Continue Watching rail last wrote. A no-op off a
        // television, and it never forces the channel visible.
        com.kennyb1201.kbstream.data.tv.TvPreviewChannelPublisher.refresh(context)
    }

    // A "Play on TV" from the phone (spec 2026-11-13, F3). The TV is handed a
    // title id, looks up its own resume row, and routes through the same
    // Detail + pendingTarget path a Continue Watching card press uses - so the
    // add-on resolution, source pick and resume point are the TV's own, not a
    // second playback path. A title with no progress opens its Detail page.
    LaunchedEffect(Unit) {
        com.kennyb1201.kbstream.data.remote.RemotePlayBus.plans.collect { plan ->
            if (plan == null) return@collect
            com.kennyb1201.kbstream.data.remote.RemotePlayBus.consume(plan)
            val resume = plan.resume
            screen = if (resume != null) {
                cwWidgetDetailScreen(
                    parentType = plan.mediaType,
                    parentId = plan.id,
                    streamId = resume.streamId,
                    showTitle = EpisodeMatch.matchableShowTitle(resume.title),
                    episodeTitle = resume.episodeTitle,
                    season = resume.season,
                    episode = resume.episode,
                    positionMs = resume.positionMs,
                    poster = resume.poster
                )
            } else {
                Screen.Detail(
                    type = plan.mediaType,
                    id = plan.id,
                    returnTo = Screen.Home
                )
            }
        }
    }

    // "Back to exit" confirmation: on Home, Back opens an exit prompt instead
    // of finishing the Activity immediately, so an accidental press can't drop
    // the user out of the app. The profile picker gets the same treatment —
    // it is the app's entry screen, so Back there must EXIT, not push the
    // user into a profile. Canceling an in-flight auto-play keeps priority
    // over the prompt.
    var confirmExit by remember { mutableStateOf(false) }
    // E6: fuzzy cloud file tap waits for filename confirmation before playing.
    var cloudTapConfirm by remember { mutableStateOf<CloudTapPending?>(null) }
    // Only the ENTRY picker (no returnTo) treats Back as exit; a picker opened
    // from inside the app belongs to its returnTo screen.
    // `screen` is a delegated property, so it cannot be smart-cast: read the
    // picker into a local once and test that. The previous form ANDed a
    // safe-cast against a second `is` check, which read as if one of them were
    // redundant when neither could be dropped.
    val profilePicker = screen as? Screen.ProfilePicker
    val interceptBack =
        (screen == Screen.Home ||
            (profilePicker != null && profilePicker.returnTo == null)) &&
            pendingAutoPlay == null

    // ── The exit gates, and only them (spec: navcompose, F5) ─────────────
    //
    // This used to be the app's Back TABLE: one `when` over the shell's screen
    // that landed every destination. Those landings now live where the
    // destinations do - inside the host, one handler per destination, each
    // composed after the controller and therefore ahead of its pop callback in
    // the dispatcher's LIFO order (see NavShell; the Streams/Actor field report
    // is why the stack is one entry and cannot pop at all).
    //
    // What is left is the press that is not a destination's business:
    //
    //  - Home's exit prompt, and the entry picker's. A picker opened from
    //    inside the app belongs to its returnTo instead, and answers for itself
    //    in its own destination;
    //  - the onboarding stand-in, which stands in for Home without being a
    //    destination, so nothing inside the host can answer that Back. Its
    //    `screen` IS Home, which is what `interceptBack` reads.
    //
    // Cancelling an in-flight resolve keeps its own arm: on Home the press
    // reaches the destination's handler instead (`interceptBack` is false while
    // `pendingAutoPlay` is set), which is the same order it had before.
    if (com.kennyb1201.kbstream.FormFactor.isTv) {
        BackHandler(enabled = interceptBack) {
            confirmExit = true
        }
    } else {
        PhonePredictiveBack(enabled = interceptBack) {
            confirmExit = true
        }
    }

    // Kids Mode time lock: a full-screen overlay that covers every screen
    // (home, player, settings) while the active kids profile's daily limit
    // is spent or the bedtime window is active. A parent can enter the
    // profile's PIN to unlock for this session.
    KidsTimeLockOverlay()

    // m5 (audit): nothing else may be composable as its own WINDOW while the
    // time lock is up. A `Dialog` is a separate window from the veil's, so the
    // update offer and the exit prompt sat freely above a locked screen -
    // touchable and D-pad-drivable, with their own buttons, over a veil that had
    // just swallowed every press aimed at the app behind it. The veil wins.
    val timeLocked by com.kennyb1201.kbstream.data.sync.KidsTimeGuard.state
        .collectAsStateWithLifecycle()

    if (!timeLocked.locked) {
        // Priority 2: the dialogs a signed-in device with no data key needs
        // (2026-12-13, F1/F2). They live HERE, at the shell, so a transition
        // cannot compose two instances. The time lock outranks them (m5).
        com.kennyb1201.kbstream.ui.sync.SyncRingUnlockPrompt()
        com.kennyb1201.kbstream.ui.sync.SyncRingReconnectNotice()
        com.kennyb1201.kbstream.ui.sync.PasswordRecoveryHost()
        com.kennyb1201.kbstream.ui.sync.SyncPasswordGateHost()
        com.kennyb1201.kbstream.ui.sync.EmptyAccountNoticeHost()
        com.kennyb1201.kbstream.ui.sync.TvPairingApprovalHost()

        // Priority 3: a scanned setup code waiting for Approve/Deny. Drawn at
        // the shell because the link can arrive over any screen, and the
        // payload is built only after APPROVE.
        val setupApproval by SetupTransfer.approval.collectAsStateWithLifecycle()
        if (setupApproval != null) {
            if (com.kennyb1201.kbstream.ui.sync.LaunchDialogAdmission(
                    com.kennyb1201.kbstream.ui.sync.LaunchDialogGate.Request.SETUP_APPROVAL
                )
            ) {
                SetupApprovalDialog(onDismiss = { SetupTransfer.dismissApproval() })
            }
        }

        // Out of scope for this spec: Play's pre-install restart prompt stays
        // where it was.
        PlayUpdatePrompt()

        // Priority 4: the Update Offer popup keeps its Settings exclusion
        // (Settings has the full updater row) and waits behind the sync dialogs
        // and setup approval.
        if (screen !is Screen.Settings) {
            UpdateAvailablePopup(isPlaying = screen is Screen.Player)
        }
    }

    cloudTapConfirm?.let { pending ->
        TorBoxCloudConfirmDialog(
            fileName = pending.fileName,
            onDismiss = { cloudTapConfirm = null },
            onConfirm = {
                cloudTapConfirm = null
                pending.run()
            }
        )
    }

    // The exit prompt sits before the onboarding early-return so Back is also
    // confirmed while the onboarding guide stands in for Home - but not over a
    // lock (m5): the veil already swallows Back.
    if (confirmExit && !timeLocked.locked) {
        ExitConfirmDialog(
            onDismiss = { confirmExit = false },
            onConfirm = {
                confirmExit = false
                // Latch the key guard, then finish after a settle window so
                // any in-flight/duplicate key events die inside our window
                // instead of reaching the launcher.
                val activity = context as? MainActivity
                activity?.latchExitGuard()
                searchListScope.launch {
                    delay(350)
                    activity?.finishAndRemoveTask()
                }
            }
        )
    }

    // Onboarding stands in for Home until the user finishes it — other
    // screens (Add-ons, Live TV, Simkl) render normally so the setup cards
    // genuinely hand off, and backing out to Home brings the guide back
    // until "Start Browsing" is tapped.
    if ((!onboardingComplete || onboardingReplay) && screen is Screen.Home) {
        // The phone gets its own onboarding. The TV page is a two-column Row
        // whose fixed 392dp account pane takes a phone's whole width (the
        // source rows were laid out past the edge with nothing to scroll to
        // them), and its fields are the D-pad KBTextField, which a tap cannot
        // get a soft keyboard out of - so onboarding was a dead end on touch.
        // The branch is here rather than inside OnboardingScreen so that file
        // stays untouched; both halves hand their completion to the same
        // OnboardingPrefs, so finishing on either form factor satisfies the
        // other.
        val finishOnboarding = {
            // Completion is device-wide; a failed durable write must surface
            // instead of silently showing onboarding again on next launch.
            val saved = OnboardingPrefs.setComplete(context, true)
            onboardingCommitFailed = !saved
            if (saved) {
                onboardingPassword = ""
                onboardingReplay = false
                onboardingComplete = true
                screen = Screen.Home
            }
        }
        if (!FormFactor.isTv) {
            OnboardingScreenMobile(
                email = onboardingEmail,
                onEmailChange = { onboardingEmail = it },
                password = onboardingPassword,
                onPasswordChange = { onboardingPassword = it },
                onOpenAddons = { screen = Screen.Addons(returnTo = Screen.Home) },
                onOpenSimkl = { screen = Screen.Simkl(returnTo = Screen.Home) },
                // m8: the tracker the first run never offered, beside the one it
                // did - the same page Settings → Trackers opens.
                onOpenTrakt = { screen = Screen.Trakt(returnTo = Screen.Home) },
                // The two connectors a first run never offered (spec audit
                // 2026-11-18, Onboarding L2). BingeCat has its own page, exactly
                // as Settings opens it; the anime trackers are one dialog on the
                // page itself.
                onOpenBingeCat = { screen = Screen.BingeCat(returnTo = Screen.Home) },
                onOpenGuide = { screen = Screen.Guide(returnTo = Screen.Home) },
                onFinish = finishOnboarding,
                commitFailed = onboardingCommitFailed
            )
            return
        }
        OnboardingScreen(
            email = onboardingEmail,
            onEmailChange = { onboardingEmail = it },
            password = onboardingPassword,
            onPasswordChange = { onboardingPassword = it },
            onOpenAddons = { screen = Screen.Addons(returnTo = Screen.Home) },
            onOpenSimkl = { screen = Screen.Simkl(returnTo = Screen.Home) },
            onOpenTrakt = { screen = Screen.Trakt(returnTo = Screen.Home) },
            onOpenBingeCat = { screen = Screen.BingeCat(returnTo = Screen.Home) },
            onOpenGuide = { screen = Screen.Guide(returnTo = Screen.Home) },
            onFinish = finishOnboarding,
            commitFailed = onboardingCommitFailed
        )
        return
    }

    // ------------------------------------------------------------------ phone nav
    //
    // The phone's five top-level destinations live in ONE persistent bottom bar,
    // hosted here rather than by any single screen. That is the whole point: a
    // bar owned by Home disappears the moment it is used, which is what the four
    // header icons did before it. The actions are the same callbacks those icons
    // called - the destinations themselves are untouched, only the way in moved.
    val navToSearch: () -> Unit = { screen = Screen.Search }
    val navToGuide: () -> Unit = { screen = Screen.Guide() }
    val navToLibrary: () -> Unit = { screen = Screen.Library }
    val navToSettings: () -> Unit = { screen = Screen.Settings }
    val onMobileNavSelect: (MobileNavDestination) -> Unit = { destination ->
        when (destination) {
            // Re-tapping the destination you are already on is the standard
            // "take me back to the top", not a no-op navigation.
            MobileNavDestination.Home ->
                if (screen is Screen.Home) {
                    MobileHomeTopRequest.request()
                } else {
                    screen = Screen.Home
                }

            MobileNavDestination.Search -> navToSearch()
            MobileNavDestination.LiveTv -> navToGuide()
            MobileNavDestination.Library -> navToLibrary()
            MobileNavDestination.Settings -> navToSettings()
        }
    }
    // The bar's profile door. Same picker Home's top-bar chip opened and the
    // same PIN/exit gates; only the button moved. `returnTo` is where BACK goes
    // (the bar only draws on the five top-level screens, so it is always one of
    // them), while CHOOSING a profile always lands on Home - see the picker's
    // onSelect below, which is the single place that rule lives for every door.
    val onMobileSwitchProfile: () -> Unit = {
        screen = Screen.ProfilePicker(returnTo = screen)
    }
    // Which item is lit - and whether the bar exists at all. Derived from the
    // screen being drawn, so it cannot disagree with what is on screen (Back
    // from Search lands on Home with Home lit), and it is null on a television
    // and on every pushed screen, which is how the bar stays out of Detail, the
    // browse drill-downs, the player and the connect pages.
    val mobileNavDestination = if (FormFactor.isTv) null else mobileNavSelection(screen)

    // ------------------------------------------------------------------ tv top bar
    //
    // The bar is Home's, but Home is not the only place a viewer wants it: every
    // other TV screen had no route to SEARCH / TV GUIDE / LIBRARY / SETTINGS /
    // HOME at all except one Back per step.
    //
    // A dead press is the summon, on every screen: Left with nothing to its left
    // (the start of a row, which Home's rail heads already answer) or Up with
    // nothing above it (the first row of the screen). Neither press has a step
    // to take there, so there is nothing to preserve and no hold to learn: the
    // key either moves focus or, when the search finds no target, opens the bar.
    //
    // The pair matters on a rail-heavy screen because Left and Up are the two
    // directions a viewer tries to get back to the top: from the head of a rail
    // Left is dead, and from the top rail Up is dead. Both now go where the
    // viewer meant, and a press that DOES have a target still just moves.
    var appTopBarVisible by remember { mutableStateOf(false) }
    // Running the search is how you ask whether the press has anywhere to go:
    // it either moves focus or answers that it cannot.
    val appTopBarFocus = LocalFocusManager.current

    // Not over the kids-time lock: the veil swallows every press, and a bar
    // summoned before the lock engaged has nothing it should still be offering.
    val appTopBarArmed =
        FormFactor.isTv &&
            !timeLocked.locked &&
            !PosterMenuModal.isOpen &&
            screen.hostsAppTopBar()

    // A bar that was up when the screen underneath changed has nothing left to
    // belong to. Only the bar's own chips navigate, and they close it first -
    // this is the guard for every other way a screen can change.
    LaunchedEffect(appTopBarArmed) {
        if (!appTopBarArmed) {
            appTopBarVisible = false
        }
    }

    if (appTopBarArmed && appTopBarVisible) {
        TvTopBarOverlay(
            currentDestination = screen.appTopBarDestination(),
            onDismiss = { appTopBarVisible = false },
            onOpenHome = {
                appTopBarVisible = false
                screen = Screen.Home
            },
            onSearch = {
                appTopBarVisible = false
                navToSearch()
            },
            onOpenGuide = {
                appTopBarVisible = false
                navToGuide()
            },
            onOpenLibrary = {
                appTopBarVisible = false
                navToLibrary()
            },
            onOpenSettings = {
                appTopBarVisible = false
                navToSettings()
            },
            onSwitchProfile = {
                appTopBarVisible = false
                screen = Screen.ProfilePicker(returnTo = screen)
            }
        )
    }

    // Screen transitions. Every navigation used to be an instant cut, which is
    // the one thing that most reliably reads as "not a finished app" on a TV —
    // the user triggers it constantly.
    //
    // Keying on the screen KIND rather than its value means navigating between
    // two Detail pages, or re-targeting one, does not replay a full-screen
    // transition; only an actual screen change does.
    // HeroTransitionHost owns the shared-element registry the poster -> Detail
    // hero flight is built on; the AnimatedContent below supplies the
    // per-screen visibility scope. Both are needed, which is why the hero
    // transition can only be constructed inside the content lambda. The host
    // skips the registry entirely under reduced motion — the flight is inert
    // there, and a lookahead scope is not free on these boxes.
    HeroTransitionHost(
        enabled = transitionMs != 0
    ) { heroScope ->
    // The phone's screens sit ABOVE the bottom bar rather than behind it: the bar
    // measures itself and the screen switch is handed the space that is left, so
    // the last rail of every top-level screen ends where the bar begins and no
    // screen needed a bottom inset of its own. (A bar drawn as an overlay is the
    // arrangement that would have needed every screen edited.) On a television
    // the bar is null and this column holds the one child it always had.
    // F2 of the adaptive-layout spec: an expanded window hosts those same five
    // destinations as a left rail and the screen takes the width the bottom bar
    // was not using. The destination is the bar's own (`mobileNavDestination`),
    // so the rail inherits its policy for free: null on a television and null on
    // every pushed screen, which is where the rail must not appear either.
    val navigationRail = mobileNavDestination != null &&
        MobileAdaptiveRules.navigationRailApplies(rememberMobileWindowWidthClass())
    Column(modifier = Modifier.fillMaxSize()) {
    // The rail and the screen share a row; on a compact window the row holds the
    // one child it always had, so nothing about the phone's layout moves.
    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
    if (navigationRail) {
        MobileNavRail(
            selected = mobileNavDestination ?: MobileNavDestination.Home,
            onSelect = onMobileNavSelect,
            onSwitchProfile = onMobileSwitchProfile
        )
    }
    Box(modifier = Modifier.weight(1f).fillMaxHeight()
            // A skip press on the cold floor is consumed in preview, down and
            // up, so it cannot reach the screen underneath. Directions and all
            // other keys pass straight through.
            .onPreviewKeyEvent { event: ComposeKeyEvent ->
                val skipKey = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter ||
                    event.key == Key.NumPadEnter ||
                    event.key == Key.Back
                if (!skipKey) return@onPreviewKeyEvent false
                if (splashSkipKeyHeld && event.type == KeyEventType.KeyUp) {
                    splashSkipKeyHeld = false
                    return@onPreviewKeyEvent true
                }
                if (splashSkipInputActive) {
                    if (event.type == KeyEventType.KeyDown) {
                        if (!splashSkipKeyHeld) {
                            splashSkipKeyHeld = true
                            splashSkipPressed = true
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (event.type == KeyEventType.KeyUp) {
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }
            // Bubble phase, not preview: the screen gets the press first. A
            // screen that gives Left or Up a job of its own (TV Guide's channel
            // column switches groups, Library's calendar pages months, Spotlight
            // returns Up to its pills, each in its own handler) consumes it and
            // this never runs - what reaches here is a press nobody wanted.
            .onKeyEvent { event ->
                // Remote SEARCH key summons global search from any screen;
                // from the Search screen it stays put (summon-fix behavior).
                if (event.type == KeyEventType.KeyDown &&
                    event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_SEARCH
                ) {
                    if (screen !is Screen.Search) {
                        screen = Screen.Search
                    }
                    return@onKeyEvent true
                }
                if (!appTopBarArmed || event.type != KeyEventType.KeyDown) {
                    return@onKeyEvent false
                }
                val direction = when (event.key) {
                    Key.DirectionLeft -> FocusDirection.Left
                    Key.DirectionUp -> FocusDirection.Up
                    else -> return@onKeyEvent false
                }
                // The press is answered here rather than left to the focus
                // system: running the search the press would have run both
                // takes the ordinary step (along the row, or up to the row
                // above) and tells apart the dead press - nothing that way -
                // that opens the bar.
                if (!appTopBarFocus.moveFocus(direction)) {
                    appTopBarVisible = true
                }
                true
            }
    ) {
    // ── The renderer ────────────────────────────────────────────────────────
    //
    // The host owns the shell (spec: navcompose, F3+F4+F5). `renderScreen` is the
    // arm table, unchanged and unmoved: a lambda rather than a `when` inside an
    // AnimatedContent, so that one NavHost can render every destination from its
    // own back-stack entry.
    //
    // Its receiver is AnimatedContentScope on purpose. A NavHost destination
    // provides one (AnimatedContentScope IS an AnimatedVisibilityScope), and the
    // hero flight below binds `visibilityScope = this` - the scope of the screen
    // being drawn, which is exactly what sharedElement expects per destination.
    val renderScreen: @Composable AnimatedContentScope.(Screen) -> Unit = { current ->
    // See KBHeroTransition: this lambda is the only place where the shared
    // registry and the animated-visibility scope are both in hand — and it is
    // also the per-screen boundary, so the scope is published here as an
    // ambient value. A card that can open a Detail page opts in with a single
    // Modifier.heroSourceElement(type, id), the Detail hero with
    // Modifier.heroSharedElement(type, id); no screen has to grow a parameter
    // to join the flight.
    // A migrated destination renders through the NavHost emitted below this
    // tree, inside the shell's own transition slot; everything else is the
    // `when` it has always been. The splash picker further down stays outside
    // both, above either.
    CompositionLocalProvider(
        // Null under reduced motion: HeroTransitionHost skipped the registry
        // above, so there is nothing for a call site to join.
        LocalKBHeroTransition provides heroScope?.let { scope ->
            KBHeroTransition(
                sharedScope = scope,
                visibilityScope = this,
                durationMs = transitionMs
            )
        },
        // The shell's dead-press summon, lent only while the bar is armed.
        LocalTopBarSummon provides if (appTopBarArmed) {
            { appTopBarVisible = true }
        } else {
            null
        }
    ) {
    // A migrated destination's arm renders nothing: the NavHost below IS that
    // destination, and drawing the arm under it too would compose the screen
    // twice - two focus claimants and two BackHandlers for one screen. Each
    // migrated arm keeps its body behind that one guard, so `migratedKinds`
    // remains the whole revert (and MigrationBackParityContractTest holds every
    // arm to having it).
    when (current) {

        is Screen.ProfilePicker -> {
            ProfilePickerScreen(
                onSelect = {
                    // The choice this session runs under, recorded the moment
                    // it is made: a sync round may write to a profile only
                    // when one is LIVE (see ProfileSession).
                    val pickedProfileId =
                        com.kennyb1201.kbstream.data.sync.ProfileManager
                            .activeProfile.value?.id
                    com.kennyb1201.kbstream.data.sync.ProfileSession.enter(
                        pickedProfileId
                    )
                    // Choosing a profile ALWAYS starts it on Home, whichever
                    // door the picker was opened from - the bottom bar's
                    // avatar, Home's top-bar chip, Settings' Profiles row or
                    // the cold-launch picker. It used to hand back the screen
                    // the picker was opened on, so a switch made from Search
                    // (or Library, Live TV or Settings) dropped the viewer into
                    // the PREVIOUS profile's screen with the new profile's
                    // rails still loading under it. `returnTo` is still what
                    // Back leaves for - not choosing a profile is not a
                    // switch. HomeViewModel's observeProfileSwitches reloads
                    // all rails for the new identity.
                    screen = Screen.Home
                    // Entering Home is the same loading beat as a cold
                    // launch's - every rail is being reloaded for the new
                    // identity - so put the static cover back until Home is
                    // settled rather than showing a profile the viewer just
                    // chose the skeleton stack. Re-choosing the already-active
                    // profile with its current rails is not an entry.
                    val pickHomeVm = shellHomeVmRef[0]
                    val armCover = launchSplashShouldArmProfileCover(
                        pickedProfileId = pickedProfileId,
                        activeProfileBeforePickId = shellActiveProfileId,
                        railsProfileId = pickHomeVm?.railsProfileId?.value,
                        railsPresent = pickHomeVm?.rails?.value?.isNotEmpty() == true
                    )
                    if (armCover) {
                        splashTarget = LaunchSplashTarget.HOME
                        splashMode = LaunchSplashMode.STATIC_PROFILE
                        splashArmed = true
                        splashArmKey += 1
                    }
                },
                onManage = {
                    screen = Screen.ProfileEdit(
                        returnTo = current.returnTo ?: Screen.ProfilePicker()
                    )
                }
            )
        }

        is Screen.ProfileEdit -> {
            ProfileEditScreen(
                editingProfileId = current.editingProfileId,
                // The phone's header arrow is a CANCEL, so it runs the same
                // branch the system back button does: back to whatever opened
                // this editor, else (the picker's Manage tile) the picker.
                onBack = {
                    screen = if (current.returnTo != null) {
                        stableBackDestination(current.returnTo)
                    } else {
                        Screen.ProfilePicker()
                    }
                },
                onDone = {
                    // D2: deleting the active profile forces the picker rather
                    // than landing on Settings with no profile active.
                    screen = if (
                        com.kennyb1201.kbstream.data.sync.ProfileManager
                            .activeProfile.value == null
                    ) {
                        Screen.ProfilePicker()
                    } else if (current.returnTo != null) {
                        current.returnTo
                    } else {
                        Screen.ProfilePicker()
                    }
                }
            )
        }

        is Screen.Home -> {

            HomeScreen(
                // The Upcoming rail's header: Library, on the Calendar pane,
                // with the pane (not the chip) taking the D-pad. The request
                // is a one-shot hand-off, so a later ordinary visit to
                // Library still lands on its own selected chip.
                onOpenCalendar = {
                    com.kennyb1201.kbstream.ui.library.LibraryCalendarEntry.request()
                    screen = Screen.Library
                },
                onItemClick = { meta: MetaPreview ->
                    screen = Screen.Detail(
                        meta.type,
                        meta.id,
                        returnTo = Screen.Home
                    )
                },

                // The billboard's Play (spec 2026-11-17, F1): the same route as
                // Details, plus the flag that makes Detail press its own Play on
                // arrival. Nothing here chooses a stream, an episode or a source.
                onBillboardPlay = { meta: MetaPreview ->
                    screen = Screen.Detail(
                        meta.type,
                        meta.id,
                        autoPlay = true,
                        returnTo = Screen.Home
                    )
                },

                onOpenDetailTarget = {
                        meta,
                        target,
                        poster ->

                    // Continue Watching / Up Next items open the detail
                    // screen with a deep-linked target; DetailScreen
                    // auto-plays it once metadata is ready so the stream
                    // screen still gets the rich backdrop/overview/cast.
                    screen = Screen.Detail(
                        type = meta.type,
                        id = meta.id,
                        pendingTarget = target,
                        itemPoster = poster ?: meta.poster,
                        returnTo = Screen.Home,
                        itemBackdrop = meta.background,
                        itemClearLogo = meta.logo,
                        itemOverview = meta.description
                    )
                },

                // Long-press "Play Manually" / "Play from Beginning" from
                // Continue Watching: skip the detail screen and go straight
                // to the streams picker for the same target. The target keeps
                // its resumePositionMs (or 0 for "from Beginning"), so
                // playback still resumes saved progress unless a fresh start
                // was requested.
                onOpenStreams = {
                        meta,
                        target,
                        poster ->

                    // Home's "Play Manually" / "Play from Beginning" always mean
                    // a manual source pick — remember the target so the streams
                    // picker never auto-selects it, even with auto-select on.
                    // The key has to be the same normalized one StreamsScreen
                    // builds, or the suppression silently misses for a
                    // "tv"/"show" type and the picker auto-selects anyway.
                    val manualKey = streamNavigationKey(meta.type, target.streamId)
                    autoPlayedStreamKeys =
                        (autoPlayedStreamKeys + manualKey).distinct()

                    // Home's manual action already opens the picker directly;
                    // consume any shared marker so it cannot affect a later
                    // detail-screen Play request.
                    ManualSourceSelection.consume()

                    screen = Screen.Streams(
                        target = target,
                        parentId = meta.id,
                        returnTo = Screen.Home,
                        parentType = meta.type,
                        itemPoster = poster ?: meta.poster,
                        backdropUrl = meta.background,
                        clearLogoUrl = meta.logo,
                        overview = meta.description
                    )
                },

                // The same four actions the bottom bar's items call: a TV still
                // reaches them through its top bar, and the phone through the
                // bar, but there is one definition of where each one lands.
                onSearch = navToSearch,

                onOpenGuide = navToGuide,

                onOpenLibrary = navToLibrary,

                onOpenSettings = navToSettings,
                onSwitchProfile = {
                    // Quick switch: top-bar profile button -> picker, then
                    // back to Home with the new profile's rails loaded.
                    screen = Screen.ProfilePicker(returnTo = Screen.Home)
                },

                onOpenKBFolder = { folderId ->
                    screen = Screen.KBFolder(
                        folderId = folderId,
                        returnTo = Screen.Home
                    )
                },

                // A Browse tile on Home opens exactly what its chip opens in
                // Search, so the mirrored chip and the chip cannot drift.
                onOpenBrowseShortcut = { shortcut ->
                    browseShortcutScreen(shortcut)?.let { destination ->
                        screen = destination
                    }
                },

                onOpenCatalogGrid = { rail ->
                    screen = Screen.CatalogGrid(
                        title = rail.catalogName,
                        addonName = rail.addonName,
                        // The rail's real identity travels with the route (see
                        // Screen.CatalogGrid): two rails sharing a catalog name
                        // under one add-on cannot be told apart by the name
                        // pair, and the grid re-finds its rail on every
                        // re-open, restore and profile switch.
                        catalogId = rail.catalogId,
                        type = rail.type,
                        returnTo = Screen.Home
                    )
                },

                onOpenPinnedListGrid = { rail ->
                    // Seed from the rail before routing: the items are already
                    // filtered for this profile, and the route's reopen arm
                    // keeps the seeded grid because its identity is pin.key.
                    shellHomeVmRef[0]?.openPinnedListInGrid(rail)
                    screen = Screen.CatalogGrid(
                        title = rail.pin.name,
                        addonName = "",
                        pinSource = rail.pin.source,
                        pinId = rail.pin.id,
                        returnTo = Screen.Home
                    )
                },

                // "Manage rails" on Home's all-hidden card (HD-P2-5): the
                // manager is the Add-ons screen's dialog, so navigate there and
                // leave the one-shot request for it to pick up on arrival.
                //
                // Kids Mode "Lock add-ons" applies here too: this was the third
                // door to add-on management and the only one that did not check
                // it (`onOpenAddons` and `onOpenCatalogManager` both do). The
                // reachable path is narrow - an all-hidden Home needs rails
                // hidden, and hiding needs the manager the lock blocks - so this
                // closes a gap in the gate rather than a demonstrated bypass. No
                // request is left behind on the blocked press: a one-shot that
                // fired later would open the manager on the next visit.
                onManageRails = {
                    val active =
                        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
                    if (active?.kidsMaxAge != null && active.kidsHideAddons) {
                        screen = Screen.Home
                    } else {
                        com.kennyb1201.kbstream.ui.home.HomeRailManagerRequest.request()
                        screen = Screen.Addons(returnTo = Screen.Home)
                    }
                }
            )
        }

        is Screen.Remote -> {
            if (navSeam.isMigrated(current)) Unit
            else {
                com.kennyb1201.kbstream.ui.remote.RemoteScreen(
                    onBack = { screen = Screen.Settings }
                )
            }
        }

        is Screen.Settings -> {
            // The Public lists section's BingeCat row opens the SAME browser
            // the connect page's BROWSE PUBLIC LISTS button opens. That
            // browser lives inside the BingeCat route, driven by this
            // activity-scoped view model, so the row opens it directly instead
            // of dropping the viewer on the connect page ("one destination,
            // two doors"). Same instance the route below resolves: same class,
            // same default key, same owner.
            val bingecatPublicListsVm: com.kennyb1201.kbstream.ui.bingecat.BingeCatPublicListsViewModel =
                hiltViewModel()
            SettingsScreen(
                onBack = {
                    val back = this@MainActivity.settingsReturnTo
                    this@MainActivity.settingsReturnTo = null
                    screen = back ?: Screen.Home
                },
                onOpenAddons = {
                    // Kids Mode "Lock add-ons": a kids profile with the
                    // lock on cannot reach addon management (defense in
                    // depth alongside the hidden Settings row).
                    val active =
                        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
                    if (active?.kidsMaxAge != null && active.kidsHideAddons) {
                        screen = Screen.Home
                    } else {
                        screen = Screen.Addons(returnTo = Screen.Settings)
                    }
                },
                onOpenSimkl = { screen = Screen.Simkl(returnTo = Screen.Settings) },
                onOpenTrakt = { screen = Screen.Trakt(returnTo = Screen.Settings) },
                onOpenBingeCat = { screen = Screen.BingeCat(returnTo = Screen.Settings) },
                onOpenBingeCatPublicLists = {
                    bingecatPublicListsVm.open()
                    screen = Screen.BingeCat(returnTo = Screen.Settings)
                },
                // One browser, two vendors: the row names which account the
                // surface reads with, and the screen takes it from the route.
                onOpenPublicLists = { vendor ->
                    screen = Screen.PublicLists(
                        vendor = vendor,
                        returnTo = Screen.Settings
                    )
                },
                onOpenProfiles = {
                    // Real picker so the profile can be SWITCHED here — the
                    // old wiring jumped straight into the editor, which can
                    // only rename/create profiles, never switch.
                    screen = Screen.ProfilePicker(returnTo = Screen.Settings)
                },
                onOpenGuideSetup = {
                    val active =
                        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
                    if (active?.kidsMaxAge != null) {
                        // H3: on a kids lock, route to the profile/PIN lock.
                        com.kennyb1201.kbstream.ui.iptv.GuideSetupRequest.clear()
                        screen = Screen.ProfilePicker(returnTo = Screen.Settings)
                    } else {
                        com.kennyb1201.kbstream.ui.iptv.GuideSetupRequest.request()
                        screen = Screen.Guide()
                    }
                },
                // Both rail doors moved off the Add-ons header into Settings'
                // own "Collections & Catalogs" pane. The manager is still
                // Add-ons' dialog (it is wired to that screen's view model), so
                // this leaves the same one-shot request Home's "Manage rails"
                // card does and navigates to the screen that hosts it; the
                // builder is a screen of its own and opens directly.
                // M5 (audit): both of these are doors to add-on management -
                // the Collections pane handed them their own entries when the
                // rail doors moved here, and they were the two that forgot the
                // gate `onOpenAddons` enforces. On a profile with "Lock
                // add-ons" on, the Add-ons screen (and the catalogs builder
                // beside it) is exactly what must not open, or the lock is a
                // label rather than a lock. Same check, one place, both doors.
                onOpenCatalogManager = {
                    val active =
                        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
                    if (active?.kidsMaxAge != null && active.kidsHideAddons) {
                        screen = Screen.Home
                    } else {
                        com.kennyb1201.kbstream.ui.home.HomeRailManagerRequest.request()
                        screen = Screen.Addons(returnTo = Screen.Settings)
                    }
                },
                onOpenCatalogBuilder = {
                    val active =
                        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
                    if (active?.kidsMaxAge != null && active.kidsHideAddons) {
                        screen = Screen.Home
                    } else {
                        screen = Screen.CatalogBuilder(returnTo = Screen.Settings)
                    }
                },
                onOpenStats = { screen = Screen.Stats },
                onOpenHistory = {
                    com.kennyb1201.kbstream.ui.history.HistoryNavigation.pendingReturnFocus = "settings"
                    screen = Screen.History(returnTo = Screen.Settings)
                },
                // The phone's remote screen (spec 2026-11-13, F2). Present on the
                // TV call too and harmless there: the TV never draws the row.
                onOpenRemote = { screen = Screen.Remote },
                onOpenYearReview = { year ->
                    screen = Screen.YearReview(year = year, returnTo = Screen.Settings)
                },
                // A file in the viewer's TorBox cloud, tapped in Settings →
                // TorBox. A file that named an episode (or is a film) PLAYS,
                // through the same autoplay branch as a Play press: with
                // auto-select on, the splash and then the player, the picker
                // only when nothing playable resolves; off, today's picker.
                // The tapped file rides along ([PendingPlay.cloudMatch]) so the
                // walk tries that file first - a tap names one file, not a
                // request for the ranked list. A file that named only a title
                // still opens the title: there is no episode to play.
                onOpenTorBoxFile = { type, id, title, season, episode, file ->
                    // The playable target, or null for the title-only file.
                    val playTarget = when {
                        type == "series" && season != null && episode != null ->
                            StreamsTarget(
                                contentType = "series",
                                streamId = "$id:$season:$episode",
                                title = kbResources.getString(
                                    R.string.app_series_episode_title,
                                    title,
                                    season,
                                    episode
                                ),
                                displayName = title,
                                season = season,
                                episode = episode,
                                resumePositionMs = 0L,
                                year = file.year
                            )

                        type == "series" -> null

                        else -> StreamsTarget(
                            contentType = "movie",
                            streamId = id,
                            title = title,
                            displayName = title,
                            season = null,
                            episode = null,
                            resumePositionMs = 0L,
                            year = file.year
                        )
                    }
                    if (playTarget == null) {
                        screen = Screen.Detail(
                            type = "series",
                            id = id,
                            returnTo = Screen.Settings
                        )
                    } else {
                        val beginPlay: () -> Unit = {
                            // A pending "Play Manually" is consumed so it cannot
                            // leak into a later Play, but it does NOT divert this
                            // tap: the tap is itself a manual choice - of one
                            // specific file - and a newer, more specific one.
                            // consume() deliberately leaves the picked key in
                            // place, so a fall through to the picker still finds
                            // it and suppresses that picker's own auto-select,
                            // which is exactly where the manual intent can still
                            // be honoured.
                            ManualSourceSelection.consume()
                            val parentType =
                                if (playTarget.contentType == "series") "series" else "movie"
                            if (AppPreferences.getAutoSelectStream(context)) {
                                // Fresh user-initiated play: the binge watchdog's
                                // consecutive-autoplay count restarts here, as it
                                // does for a Play press.
                                AppPreferences.resetConsecutiveAutoplays(context)
                                pendingAutoPlay = PendingPlay(
                                    target = playTarget,
                                    parentId = id,
                                    parentType = parentType,
                                    itemPoster = null,
                                    backdropUrl = null,
                                    clearLogoUrl = null,
                                    overview = null,
                                    cast = emptyList(),
                                    returnTo = Screen.Settings,
                                    cloudMatch = file
                                )
                            } else {
                                screen = Screen.Streams(
                                    target = playTarget,
                                    parentId = id,
                                    parentType = parentType,
                                    itemPoster = null,
                                    returnTo = Screen.Settings
                                )
                            }
                        }
                        // E6: confirm a title-only/low-confidence cloud match
                        // with the matched filename; cancel writes and plays
                        // nothing. Exact identity matches play direct.
                        if (TorBoxCloudPicker.needsConfirm(file)) {
                            cloudTapConfirm = CloudTapPending(file.fileName, beginPlay)
                        } else {
                            beginPlay()
                        }
                    }
                }
            )
        }

        is Screen.Stats -> {
            if (navSeam.isMigrated(current)) Unit
            else {
                com.kennyb1201.kbstream.ui.settings.StatsScreen(
                    onBack = { screen = Screen.Settings }
                )
            }
        }

        is Screen.History -> {
            if (navSeam.isMigrated(current)) Unit
            else {
                com.kennyb1201.kbstream.ui.history.HistoryScreen(
                    onBack = { screen = current.returnTo },
                    onOpenDetail = { type, id ->
                        screen = Screen.Detail(
                            type = type,
                            id = id,
                            returnTo = current
                        )
                    }
                )
            }
        }

        is Screen.YearReview -> {
            if (navSeam.isMigrated(current)) Unit
            else {
            com.kennyb1201.kbstream.ui.settings.YearReviewScreen(
                onBack = { screen = current.returnTo },
                year = current.year
            )
            }
        }

        is Screen.CatalogGrid -> {
            if (navSeam.isMigrated(current)) Unit
            else {
            // The TV grid is a D-pad grid of focusable cards with no touch
            // scrolling; the phone gets the same pager, ViewModel and menu over
            // a finger-scrolled touch grid. Same branch rule as onboarding:
            // here, not inside CatalogGridScreen, so the TV file is untouched.
            val openGridItem: (MetaPreview) -> Unit = { meta ->
                if (DrilldownPressGuard.allow("${meta.type}:${meta.id}")) {
                    screen = Screen.Detail(
                        meta.type,
                        meta.id,
                        returnTo = current
                    )
                }
            }
            val closeGrid = {
                screen = stableBackDestination(current.returnTo)
            }
            if (!FormFactor.isTv) {
                CatalogGridScreenMobile(
                    title = current.title,
                    addonName = current.addonName,
                    catalogId = current.catalogId,
                    type = current.type,
                    pinSource = current.pinSource,
                    pinId = current.pinId,
                    onItemClick = openGridItem,
                    onBack = closeGrid
                )
            } else {
                CatalogGridScreen(
                    title = current.title,
                    addonName = current.addonName,
                    catalogId = current.catalogId,
                    type = current.type,
                    pinSource = current.pinSource,
                    pinId = current.pinId,
                    onItemClick = openGridItem,
                    onBack = closeGrid
                )
            }
            }
        }

        is Screen.KBFolder -> {
            if (navSeam.isMigrated(current)) Unit
            else {
            KBFolderScreen(
                folderId = current.folderId,
                onBack = { screen = stableBackDestination(current.returnTo) },
                onItemClick = { type, imdbId, poster, backdrop, title ->
                    if (DrilldownPressGuard.allow("$type:$imdbId")) {
                        screen = Screen.Detail(
                            type = type,
                            id = imdbId,
                            itemPoster = poster,
                            itemBackdrop = backdrop,
                            itemOverview = null,
                            returnTo = current
                        )
                    }
                }
            )
            }
        }

        is Screen.Addons -> {
            if (navSeam.isMigrated(current)) Unit
            else {

            // Add-on management only: the TV header draws no back control (the
            // remote's Back is the single way out, and it follows returnTo; the
            // phone draws the shared header arrow instead), and HOME /
            // COLLECTIONS + CATALOGS are rows in Settings now.
            AddonsScreen(
                // Same pop as system back on this screen (see the BackHandler's
                // Screen.Addons branch): the add-ons page's own returnTo.
                onBack = { screen = stableBackDestination(current.returnTo) }
            )
            }
        }

        is Screen.CatalogBuilder -> {
            if (navSeam.isMigrated(current)) Unit
            else {
                com.kennyb1201.kbstream.ui.addons.CatalogBuilderScreen(
                    // Opened from Settings' "Collections & Catalogs" pane, whose
                    // returnTo this carries, so Back lands on whatever opened it.
                    onBack = { screen = stableBackDestination(current.returnTo) }
                )
            }
        }

        is Screen.Search -> {

            SearchScreen(
                // Share the activity-scoped ViewModel the BackHandler uses,
                // so exit-commit and state clearing operate on one instance.
                viewModel = searchViewModel,
                // Hoisted list state: Back from Detail/Actor/... restores the
                // scroll position at the same title.
                listState = searchListState,
                onItemClick = {
                        meta: MetaPreview ->

                    screen = Screen.Detail(
                        meta.type,
                        meta.id,
                        returnTo = Screen.Search
                    )
                },

                onPersonClick = { person ->
                    screen = Screen.Actor(
                        person.id,
                        Screen.Search
                    )
                },

                onStudioClick = { studio ->
                    // Two kinds on one rail (see StudioSearchHit): a TMDB
                    // company opens the company page exactly as it always has,
                    // and a catalog network/service opens the page the browse
                    // chip opens - provider rails for a service, the network's
                    // series rails (plus its company's MOVIES) for a network.
                    screen = when (studio) {
                        is StudioSearchHit.Company -> Screen.Studio(
                            studio.result.id,
                            studio.result.name,
                            false,
                            null,
                            returnTo = Screen.Search
                        )
                        is StudioSearchHit.Network -> Screen.Studio(
                            studio.entry.id,
                            studio.entry.name,
                            !studio.entry.networkIsCompany,
                            studio.entry.providerId,
                            studio.entry.networkOrCompanyId,
                            studio.entry.networkIsCompany,
                            studio.entry.originalsCompanyId,
                            returnTo = Screen.Search
                        )
                    }
                },

                onCollectionClick = { collection ->
                    screen = Screen.Collection(
                        collection.id,
                        collection.name,
                        Screen.Search
                    )
                },

                onOpenTagScreen = { id, name, isKeyword ->
                    screen = Screen.Tag(
                        if (isKeyword) id else canonicalGenreId(id),
                        name,
                        isKeyword,
                        Screen.Search
                    )
                },
                onOpenStudioScreen = { id, name, isNetwork, providerId, networkOrCompanyId, networkIsCompany, originalsCompanyId ->
                    screen = Screen.Studio(
                        id,
                        name,
                        isNetwork,
                        providerId,
                        networkOrCompanyId,
                        networkIsCompany,
                        originalsCompanyId,
                        Screen.Search
                    )
                },
                onOpenCollectionScreen = { id, name ->
                    screen = Screen.Collection(id, name, Screen.Search)
                },
                onOpenDecadeScreen = { decadeStart, name ->
                    screen = Screen.Decade(decadeStart, name, Screen.Search)
                }
            )
        }

        is Screen.Trakt -> {
            if (navSeam.isMigrated(current)) Unit
            else {
                TraktConnectScreen(
                    onBack = { screen = stableBackDestination(current.returnTo) }
                )
            }
        }

        is Screen.PublicLists -> {
            if (navSeam.isMigrated(current)) Unit
            else {
            // The activity-scoped ViewModel, for the same reason the BingeCat
            // browser's is: opening a title's Detail and coming back must
            // return to the level the viewer left, and a save already reported
            // must not be restarted by the trip.
            com.kennyb1201.kbstream.ui.publiclists.PublicListsScreen(
                vendor = com.kennyb1201.kbstream.data.publiclists.PublicListVendor
                    .fromWire(current.vendor)
                    ?: com.kennyb1201.kbstream.data.publiclists.PublicListVendor.TRAKT,
                onBack = { screen = stableBackDestination(current.returnTo) },
                onOpenTitle = { mediaType, id ->
                    // The same Detail any Library or rail row opens, and Back
                    // returns here (see Screen.Detail.returnTo).
                    screen = Screen.Detail(
                        type = mediaType,
                        id = id,
                        returnTo = current
                    )
                },
                vm = hiltViewModel()
            )
            }
        }

        is Screen.BingeCat -> {
            if (navSeam.isMigrated(current)) Unit
            else {
            // The public-lists browser lives INSIDE Settings → BingeCat: its own
            // level stack and its own Back, with the connect page one press away.
            // The ViewModel is activity-scoped so that opening a title's Detail
            // and coming back returns to the level the viewer left - and so an
            // import already following its job is not restarted by the trip.
            val publicListsVm: com.kennyb1201.kbstream.ui.bingecat.BingeCatPublicListsViewModel =
                hiltViewModel()
            val publicListsState by publicListsVm.uiState.collectAsStateWithLifecycle()
            if (publicListsState.browsing) {
                com.kennyb1201.kbstream.ui.bingecat.BingeCatPublicListsScreen(
                    // Leaving the BingeCat page from the browser's root closes
                    // the browser, so the next visit to the BingeCat row lands on
                    // the connect page rather than resuming a browse.
                    onBack = {
                        publicListsVm.close()
                        screen = stableBackDestination(current.returnTo)
                    },
                    onOpenTitle = { mediaType, id ->
                        // The same Detail any Library or rail row opens, and Back
                        // returns here (see [Screen.Detail.returnTo]).
                        screen = Screen.Detail(
                            type = mediaType,
                            id = id,
                            returnTo = current
                        )
                    },
                    vm = publicListsVm
                )
            } else {
                com.kennyb1201.kbstream.ui.bingecat.BingeCatConnectScreen(
                    onBack = { screen = stableBackDestination(current.returnTo) },
                    onBrowsePublicLists = { publicListsVm.open() }
                )
            }
            }
        }

        is Screen.Simkl -> {
            if (navSeam.isMigrated(current)) Unit
            else {
                SimklConnectScreen(
                    // Same rule as the Add-ons page: the remote's Back already
                    // lands on [Screen.Simkl.returnTo], and the header button now
                    // lands there too instead of always jumping to Settings.
                    onBack = {
                        screen = stableBackDestination(current.returnTo)
                    }
                )
            }
        }

        is Screen.Library -> {
            LibraryScreen(
                onItemClick = { mediaType, id ->
                    screen = Screen.Detail(
                        mediaType,
                        id,
                        returnTo = Screen.Library
                    )
                }
            )
        }

        is Screen.Guide -> {
            val currentGuide = current
            // Batch E: warm the hub's local data after the guide has painted.
            LaunchedEffect(Unit) {
                delay(1_200L)
                sportsPrewarm.warmInBackground()
            }

            // Created on demand, like the streams picker below: the IPTV
            // ViewModel's init resolves the cached playlist (a paged read of
            // every cached channel, then fingerprint passes over the whole
            // list) and starts the guide clock. Constructing it at the app
            // root paid all of that on every launch — including every return
            // from the player — for a screen most sessions never open. The
            // activity-scoped store still hands back the same instance once
            // it exists, so Guide -> Player -> Guide keeps its state.
            val iptvViewModel: IptvViewModel = hiltViewModel()

            GuideScreen(
                viewModel = iptvViewModel,
                // Back on the guide (including its playlist-setup form, which
                // is the whole screen before a playlist exists) returns Home.
                // The guide handles its own Back so this is reached even while
                // a field's IME has been open.
                onBack = { screen = currentGuide.returnTo },
                defaultPlaylistUrl = "",
                defaultEpgUrl = "",
                defaultPlaylistName = "Live TV",

                // The live launch itself lives in liveChannelScreen(), shared
                // with the sports hub. The guide's job here is only to hand it
                // the channel and where Back should land. (The zap lineup the
                // player reads for CH+/CH− is published by the guide itself,
                // from the group being browsed — see GuideScreen — because
                // publishing the whole visible list here is what used to make
                // UP/DOWN jump out of the group you were in.)
                onPlayChannel = { channelWithEpg ->
                    screen = liveChannelScreen(
                        channel = channelWithEpg.channel,
                        epgIconUrl = channelWithEpg.epgChannel?.iconUrl,
                        returnTo = currentGuide
                    )
                },

                // The player is an overlay ABOVE this screen, so the guide is
                // not disposed when it starts - the corner preview would keep
                // playing under it (double audio, 2026-11-26). The launch is
                // the shell's, so it is the shell that says a player is up.
                playerActive = navSeam.playerLaunch != null,

                // The sports hub: a row of leagues over the same playlist the
                // guide is showing. Back returns here, which is why the hub is
                // a sibling of the guide rather than a pane inside it.
                onOpenSports = {
                    screen = Screen.Sports()
                },

                // Catch-up (DVR): launch the recorded broadcast URL directly.
                // Not registered in the zap registry — CH+/CH− flips live
                // channels, and a DVR recording is not one of them. Back
                // returns to the guide like a live session.
                onPlayCatchup = { channelWithEpg, program ->
                    val channel = channelWithEpg.channel
                    val channelName = channel.displayName.ifBlank { "Live Channel" }
                    val programName = program.title.ifBlank { "Catch-up" }
                    // The channel icon, exactly as the live launch carries it:
                    // a DVR recording is the same channel, and the same splash
                    // loads it. See channelTitleGraphic.
                    val poster =
                        channelTitleGraphic(
                            channel.logoUrl,
                            channelWithEpg.epgChannel?.iconUrl
                        )

                    screen = Screen.Player(
                        url = program.url,
                        audioUrl = null,
                        parentId = channel.id.ifBlank { channel.streamUrl },
                        parentType = "channel",
                        season = null,
                        episode = null,
                        episodeStreamId = channel.id,
                        itemName = "$channelName — $programName",
                        itemPoster = poster,
                        clearLogoUrl = poster,
                        startPositionMs = 0L,
                        sources = listOf(
                            Stream(
                                name = programName,
                                title = programName,
                                url = program.url
                            )
                        ),
                        streamHeaders = channel.headers,
                        returnTo = currentGuide,
                        catchUp = true
                    )
                }
            )
        }

        is Screen.Sports -> {

            // The hub's own ViewModel: it owns the ESPN fetch, the 30-second
            // live tick and the playlist match, none of which the guide needs.
            // Created on demand for the same reason the guide's is - most
            // sessions never open it, and the hub's first act is a scoreboard
            // fetch plus a paged read of the cached lineup.
            SportsHubScreen(
                // The phone's header arrow lands where system back does for the
                // hub: the guide it was opened from.
                onBack = { screen = Screen.Guide() },
                // Playing a game is the guide's own launch, with the hub as the
                // Back destination. There is no second player and no second
                // channel route - a card that matched a channel hands it to the
                // SAME liveChannelScreen the guide uses.
                onPlayChannels = { gameId, tournamentId, channels ->
                    // Defense in depth for kids-proof C7: the hub already matches
                    // games against the profile's VISIBLE channels, but a launch
                    // is the moment that matters, so the filter is re-applied at
                    // the one place the sports hub can start a live channel
                    // rather than trusted from the caller. A channel the guide
                    // hides cannot be started from here at all.
                    val playable = KidsLiveTvFilter.visible(channels)
                    // The head is the feed the hub's matcher chose and the rest
                    // are the backups the sheet listed; the player walks them in
                    // this order if one will not open.
                    playable.firstOrNull()?.let { primary ->
                        screen = liveChannelScreen(
                            channel = primary,
                            backups = playable.drop(1),
                            epgIconUrl = null,
                            // One of these two is the id of the sheet WATCH was
                            // pressed in; Back from the game returns here and
                            // the hub raises that sheet again.
                            returnTo = Screen.Sports(
                                detailGameId = gameId,
                                detailTournamentId = tournamentId
                            )
                        )
                    }
                },

                // The same two ids, read back on entry: a hub reached by a
                // player's Back opens on the sheet it came from. Null for every
                // other way in, which is every other hub.
                initialDetailGameId = current.detailGameId,
                initialDetailTournamentId = current.detailTournamentId,
            )
        }

        is Screen.Detail -> {

            // A pending target and a billboard Play flag are one-shot requests,
            // so neither may be stored as a Back destination:
            // returning to that Detail screen fires its LaunchedEffect again,
            // which reopens the player and makes Back look like it did
            // nothing. Every drill-down opened from this page (actor, studio,
            // genre, streams) returns here, and keeping the poster / backdrop
            // / logo / overview is what lets it repaint instantly instead of
            // re-resolving meta.
            val stableReturnTo = current.copy(pendingTarget = null, autoPlay = false)

            // The host builds this page from its ROUTE, and the route
            // deliberately drops both one-shots (see DetailRoute: a persisted
            // argument would re-fire the play on a process-death restore). The
            // seam's transient slot is the only carrier left, and it has to be
            // READ: without this take a Continue Watching tap opened Detail and
            // stopped - `initialTarget` was null, so the auto-play effect's gate
            // returned every frame and nothing downstream (episode list, resume
            // lookup, playTargetFor) was ever reached (field report 2026-11-25,
            // build 6368).
            //
            // Taken ONCE per (type, id) and held across recompositions: the slot
            // nulls itself on take, so a take per composition would lose the
            // instruction on the page's first recomposition, and a take keyed
            // more widely would let More Like This press Play on the page that
            // replaced this one. This arm is the single entry point for both
            // surfaces - DetailScreen branches to DetailScreenMobile itself -
            // so the phone gets the same one-shot from here.
            val arrival = remember(current.type, current.id) {
                navSeam.takeDetailArrival(current.type, current.id)
                    // A re-create takes the seam's slot with it (it lives beside
                    // the controller, and the controller is new). What the slot
                    // held is in [HandoffMemory], so a deep link that had not
                    // delivered yet delivers now, instead of leaving this page
                    // open with the press dropped.
                    ?: HandoffMemory.arrival?.takeIf {
                        it.type == current.type && it.id == current.id
                    }
            }
            var publishedArrival by remember(current.type, current.id) {
                mutableStateOf<Screen.Detail?>(null)
            }
            val recreatedArrival = arrival != null && HandoffMemory.arrival === arrival
            if (
                arrival != null &&
                (arrival.pendingTarget != null || arrival.autoPlay) &&
                publishedArrival !== arrival
            ) {
                publishedArrival = arrival
                publishDetailAttempt(arrival, recreatedArrival)
            }
            val arrivalSuppressed =
                arrival != null && cancelledDetailAttempt === arrival

            // Keep only a few recent Detail view models (spec 2026-12-23, G1).
            val detailVmKey = "detail_${current.type}_${current.id}"
            val application = context.applicationContext as? android.app.Application
            val detailVmOwner = remember(detailVmKey) {
                DetailViewModelRetention.ownerFor(detailVmKey, application)
            }
            CompositionLocalProvider(LocalViewModelStoreOwner provides detailVmOwner) {
            DetailScreen(
                type = current.type,
                id = current.id,
                initialTarget = if (arrivalSuppressed) {
                    null
                } else {
                    arrival?.pendingTarget ?: current.pendingTarget
                },
                // F1/F3: the billboard's Play press rides the route, so Return
                // from the player lands on this same Detail without re-firing
                // it (see stableReturnTo above).
                autoPlay = if (arrivalSuppressed) {
                    false
                } else {
                    arrival?.autoPlay ?: current.autoPlay
                },
                onPrephaseWaitingGate = { gate ->
                    lastDetailPrephaseGate = gate
                },
                initialPoster = current.itemPoster,
                initialBackdrop = current.itemBackdrop,
                initialClearLogo = current.itemClearLogo,
                initialOverview = current.itemOverview,

                onClearLogoResolved = { logo ->
                    resolvedDetailClearLogos["${current.type}:${current.id}"] = logo
                },

                onBackdropResolved = { backdrop ->
                    resolvedDetailBackdrops["${current.type}:${current.id}"] = backdrop
                },

                // The review tile's disconnected press (spec 2026-11-29,
                // E2/F5): the connect page, carrying this Detail as the return
                // destination - so Back from it lands on the title the reviewer
                // was reading, and the tile repaints connected.
                onOpenTrakt = {
                    DetailTabMemory.markReturn("${current.type}:${current.id}")
                    retireDetailAttempt("navigate")
                    screen = Screen.Trakt(returnTo = current)
                },

                onNavigateDetail = {
                        type,
                        id ->
                    DetailTabMemory.markReturn("${current.type}:${current.id}")
                    retireDetailAttempt("navigate")
                    screen = Screen.Detail(
                        type,
                        id,
                        returnTo = current
                    )
                },

                onNavigateActor = { personId, entryRole, entryCreditKey ->
                    DetailTabMemory.markReturn("${current.type}:${current.id}")
                    retireDetailAttempt("navigate")
                    screen = Screen.Actor(personId, stableReturnTo, entryRole, entryCreditKey)
                },

                onNavigateStudio = {
                        id,
                        name,
                        isNetwork ->
                    DetailTabMemory.markReturn("${current.type}:${current.id}")
                    retireDetailAttempt("navigate")
                    screen = Screen.Studio(
                        id,
                        name,
                        isNetwork,
                        null,
                        returnTo = stableReturnTo
                    )
                },

                onNavigateTag = {
                        id,
                        name,
                        isKeyword ->
                    DetailTabMemory.markReturn("${current.type}:${current.id}")
                    retireDetailAttempt("navigate")
                    screen = Screen.Tag(
                        if (isKeyword) id else canonicalGenreId(id),
                        name,
                        isKeyword,
                        stableReturnTo
                    )
                },

                onNavigateStreams = {
                        target,
                        parentId,
                        parentType,
                        poster,
                        backdropUrl,
                        clearLogoUrl,
                        overview,
                        cast ->
                    val guardedTarget = target.copy(
                        streamId = com.kennyb1201.kbstream.data.player.guardedHandoffStreamId(
                            context = context,
                            streamId = target.streamId,
                            parentId = parentId,
                            tmdbId = ImageOverrides.tmdbIdOf(parentId),
                            season = target.season,
                            episode = target.episode,
                            seasonCount = target.totalEpisodesInSeason
                        ) ?: target.streamId
                    )

                    // Batch A: returning from the player or picker is a RETURN
                    // entry, so the Detail tab last shown is honoured.
                    DetailTabMemory.markReturn("${current.type}:${current.id}")

                    // Delivery clears the pre-phase attempt BEFORE pending is set,
                    // so the two splash/Back arms never coexist.
                    clearDetailAttemptDelivered()
                    val manualSourceSelection =
                        ManualSourceSelection.consume()

                    // A manual pick must never auto-play, no matter how long
                    // the source fetch takes: the picker's own suppression
                    // (ManualSourceSelection.isPendingPickFor) is time-based
                    // (12s) while addon fetches are unbounded, so a slow
                    // addon's late result used to flip the picker into
                    // auto-play after it had already opened. Marking the key
                    // here gives this route the same permanent, key-based
                    // suppression the Home manual route already has (see the
                    // manualKey block above); the picker reads it as
                    // suppressAutoSelect.
                    if (manualSourceSelection) {
                        autoPlayedStreamKeys =
                            (autoPlayedStreamKeys + streamNavigationKey(
                                guardedTarget.contentType,
                                guardedTarget.streamId
                            )).distinct()
                    }

                    if (
                        !manualSourceSelection &&
                        AppPreferences.getAutoSelectStream(context)
                    ) {
                        // Autoselect is on: resolve sources in the background
                        // (this screen stays visible under a brief "Finding
                        // sources" overlay) and jump straight into the player —
                        // the streams picker only appears if nothing playable
                        // resolves.
                        // Fresh user-initiated play: the still-there binge
                        // watchdog tracks consecutive AUTO-advanced episodes,
                        // so a manual play restarts the count.
                        AppPreferences.resetConsecutiveAutoplays(context)
                        pendingAutoPlay = PendingPlay(
                            target = guardedTarget,
                            parentId = parentId,
                            parentType = parentType,
                            itemPoster = poster,
                            backdropUrl = backdropUrl,
                            clearLogoUrl = clearLogoUrl,
                            overview = overview,
                            cast = cast,
                            // The detail route carries the season's episode
                            // count on its target; forward it so the player's
                            // own season-boundary arithmetic (and the TMDB
                            // tail clamp) works here too, not just on the
                            // routes that already set it.
                            totalEpisodesInSeason = target.totalEpisodesInSeason,
                            returnTo = stableReturnTo
                        )
                    } else {
                        screen = Screen.Streams(
                            target = guardedTarget,
                            parentId = parentId,
                            returnTo = stableReturnTo,
                            parentType = parentType,
                            itemPoster = poster,
                            backdropUrl = backdropUrl,
                            clearLogoUrl = clearLogoUrl,
                            overview = overview,
                            cast = cast
                        )
                    }
                }
            )
            }
        }

        is Screen.Actor -> {
            if (navSeam.isMigrated(current)) Unit
            else {

            ActorScreen(
                actorId = current.personId,
                entryRole = current.entryRole,
                entryCreditKey = current.entryCreditKey,
                // The header arrow performs the BackHandler's own pop for this
                // screen, so the browse return record behaves identically.
                onBack = { screen = stableBackDestination(current.returnTo) },

                onNavigateDetail = {
                        type,
                        id ->
                    if (DrilldownPressGuard.allow("$type:$id")) {
                        screen = Screen.Detail(
                            type,
                            id,
                            returnTo = current
                        )
                    }
                }
            )
            }
        }

        is Screen.Studio -> {
            if (navSeam.isMigrated(current)) Unit
            else {

            StudioScreen(
                current.id,
                current.name,
                current.isNetwork,
                current.providerId,
                current.networkOrCompanyId,
                current.networkIsCompany,
                current.originalsCompanyId,

                onBack = { screen = stableBackDestination(current.returnTo) },

                onNavigateDetail = {
                        type,
                        id ->
                    if (DrilldownPressGuard.allow("$type:$id")) {
                        screen = Screen.Detail(
                            type,
                            id,
                            returnTo = current
                        )
                    }
                }
            )
            }
        }

        is Screen.Decade -> {
            if (navSeam.isMigrated(current)) Unit
            else {

            DecadeScreen(
                current.decadeStart,
                current.name,

                onBack = { screen = stableBackDestination(current.returnTo) },

                onNavigateDetail = {
                        type,
                        id ->
                    if (DrilldownPressGuard.allow("$type:$id")) {
                        screen = Screen.Detail(
                            type,
                            id,
                            returnTo = current
                        )
                    }
                }
            )
            }
        }

        is Screen.Tag -> {
            if (navSeam.isMigrated(current)) Unit
            else {

            TagScreen(
                current.id,
                current.name,
                current.isKeyword,

                onBack = { screen = stableBackDestination(current.returnTo) },

                onNavigateDetail = {
                        type,
                        id ->
                    if (DrilldownPressGuard.allow("$type:$id")) {
                        screen = Screen.Detail(
                            type,
                            id,
                            returnTo = current
                        )
                    }
                }
            )
            }
        }

        is Screen.Collection -> {
            if (navSeam.isMigrated(current)) Unit
            else {

            CollectionScreen(
                current.id,
                current.name,

                onBack = { screen = stableBackDestination(current.returnTo) },

                onNavigateDetail = {
                        type,
                        id ->
                    if (DrilldownPressGuard.allow("$type:$id")) {
                        screen = Screen.Detail(
                            type,
                            id,
                            returnTo = current
                        )
                    }
                }
            )
            }
        }

        is Screen.Streams -> {

            val streamsViewModel: StreamsViewModel =
                hiltViewModel()

            // SourcePicker Batch C1/C2: every paint input plus the named
            // link-freshness bound (StreamsLoadStamp.MAX_AGE_MS) decides
            // whether the retained list may still be painted as current. The
            // active profile is read as state so a profile switch mid-picker
            // restarts this effect with the new profile's stamp.
            val activeProfileNow by com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
                .collectAsStateWithLifecycle()
            val loadStampNow = streamsViewModel.currentLoadStamp()

            LaunchedEffect(
                current.target.contentType,
                current.target.streamId,
                loadStampNow,
                activeProfileNow?.id
            ) {
                val targetKey = "${current.target.contentType}:${current.target.streamId}"
                // Skip a redundant re-fetch when this target was just resolved
                // in the background (autoselect path) — its result is already
                // in the ViewModel, so the picker appears instantly without a
                // loading flash. A changed input or an expired retain reloads.
                val reusable = if (streamsViewModel.loadedKey.value != targetKey) {
                    false
                } else {
                    streamsViewModel.canReuseLoaded(
                        targetKey,
                        loadStampNow,
                        System.currentTimeMillis()
                    )
                }
                if (!reusable) {
                    streamsViewModel.load(
                        current.target.contentType,
                        current.target.streamId,
                        current.target.runtimeMinutes,
                        // The continued binge identity, when this picker was
                        // opened by an advance rather than by a Play press:
                        // the list orders by it exactly as auto-play does
                        // (audit S-F5).
                        bingeGroup = current.target.bingeGroup,
                        bingeAddonName = current.target.bingeAddonName,
                        // The heading, so the TorBox cloud match compares a
                        // release name with the title this picker is actually
                        // showing (see StreamsViewModel.requestCloudRows).
                        displayTitle = current.target.title,
                        displayYear = current.target.year,
                        tmdbId = ImageOverrides.tmdbIdOf(current.parentId),
                        seasonCount = current.target.totalEpisodesInSeason,
                        showTitle = EpisodeMatch.matchableShowTitle(current.target.displayName),
                        showYear = current.target.year
                    )
                }
                // Also on the path that SKIPPED the load: a picker opened on a
                // list a background resolve had already fetched never runs
                // load, and this is where its cloud question is still asked
                // (a no-op when the load above already asked it).
                streamsViewModel.ensureCloudRows(
                    title = current.target.title,
                    contentType = current.target.contentType,
                    streamId = current.target.streamId,
                    year = current.target.year
                )
            }

            val streamKey = streamNavigationKey(
                current.target.contentType,
                current.target.streamId
            )

            // The phone picker's Download action needs this route's title
            // identity - the id the player below carries as `parent_id` - and
            // the picker composable cannot be handed it as a parameter (its call
            // site is the shared TV/phone dispatch file this feature leaves
            // byte-identical, spec §8). So the route publishes it here, on a
            // PHONE ONLY: on a television this line never runs, which is what
            // keeps the TV path historically identical rather than merely
            // unread. See CurrentStreamsRoute.
            if (!FormFactor.isTv) {
                com.kennyb1201.kbstream.ui.mobile.CurrentStreamsRoute.remember(
                    com.kennyb1201.kbstream.ui.mobile.CurrentStreamsRoute.Route(
                        key = streamKey,
                        parentId = current.parentId,
                        parentType = current.parentType,
                        posterUrl = current.itemPoster,
                        backdropUrl = current.backdropUrl,
                        clearLogoUrl = current.clearLogoUrl,
                        overview = current.overview
                    )
                )
            }

            StreamsScreen(
                title = current.target.title,
                displayName = current.target.displayName,
                // REFRESH re-asks for the title on screen from these, rather
                // than replaying a target the ViewModel remembered.
                contentType = current.target.contentType,
                streamId = current.target.streamId,
                season = current.target.season,
                episode = current.target.episode,
                runtimeMinutes = current.target.runtimeMinutes,
                backdropUrl = resolvedDetailBackdrops["${current.parentType}:${current.parentId}"]
                    ?: current.backdropUrl,
                // The title's TMDB id, so the picker can draw the still the
                // viewer chose for it on the Media row (see ImageOverrides).
                // The route's parent id is one of the app's own spellings
                // ("tmdb:603", a bare number), and the choices are filed under
                // the number.
                tmdbId = ImageOverrides.tmdbIdOf(current.parentId),
                // The clearlogo resolved for this title, so the picker header
                // shows the art even when the Continue Watching row had none.
                clearLogoUrl = resolvedDetailClearLogos["${current.parentType}:${current.parentId}"]
                    ?: current.clearLogoUrl,
                suppressAutoSelect =
                    streamKey in autoPlayedStreamKeys,
                // The binge identity this picker continues, and the show it can
                // recall one for: the picker's own auto-select has to order by
                // the same provider the background resolve would have (C19).
                bingeGroup = current.target.bingeGroup,
                bingeAddonName = current.target.bingeAddonName,
                parentId = current.parentId,
                seasonCount = current.target.totalEpisodesInSeason,
                // SourcePicker Batch I5: empty-state doors return to this picker.
                onOpenSettings = {
                    this@MainActivity.settingsReturnTo = screen
                    screen = Screen.Settings
                },
                onOpenAddons = {
                    val active =
                        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value
                    if (active?.kidsMaxAge == null || !active.kidsHideAddons) {
                        screen = Screen.Addons(returnTo = screen)
                    }
                },
                onOpenTorBoxKey = {
                    this@MainActivity.settingsReturnTo = screen
                    com.kennyb1201.kbstream.data.settings.AppPreferences.setLastSettingsPane(
                        context,
                        "INTEGRATIONS"
                    )
                    screen = Screen.Settings
                },

                onStreamSelected = streamPick@{
                        stream,
                        allSources,
                        sourceAddons,
                        selectedAddon ->

                    // A row that is a LINK, not a file (2026-12-06): Stremio's
                    // `externalUrl` / `ytId`. The player's launch reads
                    // `stream.url`, so before this branch such a row was drawn
                    // in the picker and then did nothing at all when pressed.
                    // The file still wins when a row has both (see
                    // [Stream.externalTargetUrl]), so this only runs for rows
                    // the player could never have started.
                    val externalTarget = stream.externalTargetUrl
                    if (externalTarget != null) {
                        // Batch B: kids never open another app from a link row;
                        // adult profiles only hand http/https (or the encoded
                        // YouTube arm) to the OS. Both refusals say so.
                        val kidsMaxAge = com.kennyb1201.kbstream.data.sync.ProfileManager
                            .activeProfile.value?.kidsMaxAge
                        val allowedTarget = if (kidsMaxAge == null) {
                            com.kennyb1201.kbstream.data.addon.allowedExternalTargetUrl(externalTarget)
                        } else {
                            null
                        }
                        if (allowedTarget == null) {
                            showPillToast(
                                context,
                                if (kidsMaxAge != null) {
                                    kbResources.getString(R.string.streams_kids_link_blocked)
                                } else {
                                    kbResources.getString(R.string.streams_no_app_can_open)
                                }
                            )
                            return@streamPick
                        }
                        val opened = runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(externalTarget))
                            )
                        }.isSuccess
                        if (!opened) {
                            // Nothing on the box can open it: say so rather than
                            // swallow the press, the same rule the picker's own
                            // no-source answers follow.
                            showPillToast(context, kbResources.getString(R.string.streams_no_app_can_open))
                        }
                        return@streamPick
                    }
                    if (
                        com.kennyb1201.kbstream.data.addon.externalTargetRefusedOf(
                            stream.url,
                            stream.infoHash,
                            stream.externalUrl,
                            stream.ytId
                        )
                    ) {
                        val kidsMaxAge = com.kennyb1201.kbstream.data.sync.ProfileManager
                            .activeProfile.value?.kidsMaxAge
                        showPillToast(
                            context,
                            if (kidsMaxAge != null) {
                                kbResources.getString(R.string.streams_kids_link_blocked)
                            } else {
                                kbResources.getString(R.string.streams_no_app_can_open)
                            }
                        )
                        return@streamPick
                    }

                    val streamUrl =
                        stream.url.orEmpty()

                    if (streamUrl.isNotBlank()) {

                        screen = Screen.Player(
                            url = streamUrl,
                            audioUrl = stream.audioUrl,
                            parentId = current.parentId,
                            parentType = current.parentType,
                            season = current.target.season,
                            episode = current.target.episode,
                            episodeStreamId =
                                current.target.streamId,
                            episodeTitle = current.target.title
                                .substringAfterLast("•", "")
                                .trim()
                                .takeIf { it.isNotBlank() && it != current.target.title },
                            itemName =
                                current.target.displayName,
                            itemPoster = current.itemPoster,
                            clearLogoUrl = resolvedLogoFor(
                                current.parentType,
                                current.parentId,
                                current.clearLogoUrl
                            ),
                            backdropUrl = current.backdropUrl,
                            overview = current.overview,
                            cast = current.cast.map { member ->
                                PlayerCastMember(
                                    id = member.id,
                                    name = member.name,
                                    character = member.character,
                                    profilePath =
                                        member.profilePath?.let {
                                            TmdbRepository.PROFILE_BASE + it
                                        }
                                )
                            },
                            startPositionMs =
                                current.target.resumePositionMs,
                            startFromBeginning = current.target.startFromBeginning,
                            randomEpisodes = current.target.randomEpisodes,
                            // A tap in this picker is a manual pick, whatever
                            // the auto-select setting says: backing out of the
                            // playback has to bring the picker back so another
                            // source can be tried. Without the flag the
                            // auto-select rule below claims the back and drops
                            // the user on the screen behind the picker.
                            pickedFromStreams = true,
                            // A picker reached from a next-episode handoff keeps
                            // the session's manual engine carry.
                            carriedEngine = if (
                                !current.target.bingeGroup.isNullOrBlank() ||
                                !current.target.bingeAddonName.isNullOrBlank()
                            ) {
                                PlayerEngine.peekManualEngineSwitch()
                            } else {
                                null
                            },
                            returnTo = stableBackDestination(current.returnTo),
                            sources = allSources,
                            sourceAddons = sourceAddons,
                            // The picker's tab rides this manual press and
                            // nothing else: the auto-play path builds its
                            // Screen.Player through toPlayerScreen with no
                            // tab (see PendingPlay).
                            selectedAddon = selectedAddon,
                            totalEpisodesInSeason =
                                current.target.totalEpisodesInSeason,
                            runtimeMinutes =
                                current.target.runtimeMinutes,
                            streamHeaders = stream.requestHeaders,
                            drmLicenseUrl = stream.drm?.licenseUrl,
                            drmHeaders = stream.drm?.headers.orEmpty()
                        )
                            // The manual pick is cached too, so carry the same
                            // invalidation handle the auto-play paths set: a
                            // hand-picked link that dies before its first frame
                            // must be able to heal itself rather than be served
                            // once more from the cache.
                            .copy(linkCacheKey = streamKey)
                        // Remember the manual pick too, so a replay of this
                        // episode within the link's lifetime skips the resolve.
                        // B3: a confirmed wrong-episode press never poisons the
                        // played-link cache for the requested episode.
                        val manualMismatch = EpisodeMatch.manualPickMismatch(
                            stream = stream,
                            season = current.target.season,
                            episode = current.target.episode,
                            context = com.kennyb1201.kbstream.data.player.episodeMatchContext(
                                context = context,
                                streamId = current.target.streamId,
                                parentId = current.parentId,
                                tmdbId = ImageOverrides.tmdbIdOf(current.parentId),
                                runtimeMinutes = current.target.runtimeMinutes,
                                season = current.target.season,
                                seasonCount = current.target.totalEpisodesInSeason,
                                streams = allSources,
                                showTitle = EpisodeMatch.matchableShowTitle(current.target.displayName),
                                showYear = current.target.year,
                                episode = current.target.episode
                            )
                        )
                        if (!manualMismatch) {
                            PlayedLinkCache.remember(
                                context,
                                streamKey,
                                stream,
                                allSources,
                                sourceAddons
                            )
                        }
                        // ...and remember the binge identity this source
                        // started with, against the SHOW. A hand-picked source
                        // is exactly the case a cold Play press used to forget:
                        // the viewer chose this provider for this show, and the
                        // next cold start should still start with it (audit
                        // S-F5, see BingeGroupMemory).
                        // SourcePicker Batch F2: an All-tab pick keeps its
                        // own add-on for binge identity even though the launch
                        // tab scope stays cleared (manual next-source walks All).
                        val bingeAddon = selectedAddon?.takeIf { it.isNotBlank() }
                            ?: stream.addonName?.takeIf { it.isNotBlank() }
                            ?: sourceAddons.getOrNull(
                                allSources.indexOfFirst { it === stream }
                            )?.takeIf { it.isNotBlank() }
                        BingeGroupMemory.remember(
                            context,
                            current.parentId,
                            stream.bingeGroup,
                            bingeAddon
                        )
                    } else {
                        // SourcePicker Batch C6: a blank row answers its press
                        // with a named message instead of doing nothing.
                        showPillToast(
                            context,
                            kbResources.getString(R.string.download_reason_no_source)
                        )
                    }
                },

                viewModel = streamsViewModel
            )
        }

        is Screen.Player -> {
            val context = LocalContext.current
            val handoffResultScope = rememberCoroutineScope()
            val playerResultLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
            ) { result ->
                val resultAction = result.data?.getStringExtra("player_result_action")
                val recoveredNextId = result.data?.getStringExtra("next_stream_id")
                // Callback and cold/resume recovery racing: whichever claimed
                // the ticket first owns the single advance. A late callback
                // carrying the same next_episode extras must not advance twice.
                if (resultAction == "next_episode" &&
                    NextEpisodeResult.wasRecoveryRouted(recoveredNextId)
                ) {
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "handoff: callback duplicate-recovery suppressed " +
                            "id=${recoveredNextId.orEmpty()}"
                    )
                    return@rememberLauncherForActivityResult
                }
                val bywId = result.data?.getStringExtra("byw_id")
                // Capture countdown ownership before any ticket is cleared: a
                // countdown-fired ticket always owns this exit.
                val pendingNextBefore = NextEpisodeResult.peekPersisted(context)
                // The countdown metadata survives a ticket consumption so a
                // missing ticket after a countdown still convicts the bug.
                val countdownFired = NextEpisodeResult.lastHandoffWasCountdown(context) &&
                    (pendingNextBefore != null || resultAction == "next_episode")
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "handoff: callback entered resultCode=${result.resultCode} " +
                        "action=${resultAction ?: "none"}" +
                        (bywId?.let { " byw_id=$it" } ?: "")
                )
                // Check shared state first (more reliable than activity results).
                // consumePersisted falls back to the SharedPreferences copy the
                // player wrote before finishing, so the handoff also survives the
                // OS recreating this activity (and even process death) while the
                // player was up. Previously a recreate lost the in-memory handoff,
                // the callback fell through to the normal-exit branch, and the
                // user was dumped on the restored screen - which felt like
                // "Next Episode sends me Home". The stale Screen.Player in `screen`
                // here is scratch data the new navigation overwrites wholesale.
                //
                // The actor ticket is read first for the same reason, and its
                // own store is cleared on any other result: a cast tap is the
                // one player result whose destination the shell may not still
                // hold, and a ticket that outlived its exit must never be
                // replayed by a later one. See ActorHandoff.
                val actorTap = result.data
                    ?.getStringExtra("player_result_action") == "navigate_actor"
                val actorReturn = if (actorTap) {
                    ActorHandoff.consumePersisted(context)
                } else {
                    ActorHandoff.clear(context)
                    null
                }
                // A BYW press is an explicit destination too, and its ticket is
                // the copy that survives a recreated shell that never runs this
                // callback. Consume it on a BYW action (the ticket identity wins
                // over extras) or when extras were lost; clear it on any other
                // result so it can never replay on a later exit.
                val bywResultAction = resultAction == "go_details" || resultAction == "play_now"
                val bywPending = if (!countdownFired && (bywResultAction || resultAction == null)) {
                    BywHandoff.consumePersisted(context)
                } else {
                    BywHandoff.clear(context)
                    null
                }
                if (bywPending != null) {
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "handoff: byw consumed source=callback " +
                            "action=${bywPending.action} byw_id=${bywPending.id}"
                    )
                }
                val explicitExit =
                    !countdownFired &&
                        (NextEpisodeHandoffRules.explicitActionOwnsExit(resultAction) ||
                            bywPending != null)
                val nextConsumed = if (explicitExit) {
                    // An explicit press owns the exit: retire any stale
                    // next-episode ticket instead of letting it preempt the
                    // destination the viewer chose. Mirrors ActorHandoff's
                    // clear-on-other-result contract above.
                    NextEpisodeResult.clear(context)
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "handoff: ticket retired-explicit-action " +
                            "action=${resultAction ?: "none"}"
                    )
                    null
                } else {
                    NextEpisodeResult.consumePersisted(context)
                }
                val next = nextConsumed?.pending
                val consumedSource = when {
                    explicitExit -> "retired-explicit"
                    nextConsumed != null -> nextConsumed.source
                    resultAction == "next_episode" -> "extras"
                    else -> "none"
                }
                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                    "handoff: consumed source=$consumedSource"
                )
                if (
                    countdownFired &&
                    (consumedSource == "none" || consumedSource == "retired-explicit")
                ) {
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "handoff: BUG countdown-fired handoff consumed source=$consumedSource " +
                            "action=${resultAction ?: "none"} id=${pendingNextBefore?.streamId.orEmpty()}"
                    )
                }
                if (actorReturn != null) {
                    // Rebuilt from the ticket rather than `current.copy`, so
                    // the return does not depend on this shell still holding
                    // the session. Its own returnTo is the screen that launched
                    // playback, so a second Back lands exactly where the first
                    // one would have.
                    screen = Screen.Actor(
                        personId = actorReturn.personId,
                        returnTo = actorReturn.toPlayer(
                            returnTo = stableBackDestination(current.returnTo)
                        )
                    ).copy(
                        entryRole = actorReturn.entryRole,
                        entryCreditKey = actorReturn.entryCreditKey
                    )
                } else if (next != null) {
                    // A handoff that is no longer this session's show is DROPPED
                    // (spec 2026-11-24, F2). The callback can run long after the
                    // player finished - the viewer left the end card, browsed and
                    // started something else - and then `current` is that other
                    // title: building the launch from it adopted its id, poster,
                    // logo and cast while playing the handed-off episode (Holy
                    // Marvels E5 with Man on the Inside's identity). A live
                    // session of another title stays silent (the hijack fence);
                    // when the shell is on the finished session with no live
                    // player behind it, the shared drop route opens the pending
                    // show's Detail so the viewer never rests on a stale Player
                    // screen. See routeDroppedNextEpisodeHandoff.
                    val nextMatches = PlayerEngine.nextEpisodeHandoffMatches(
                        pendingStreamId = next.streamId,
                        liveParentId = current.parentId
                    )
                    val pendingShow = com.kennyb1201.kbstream.data.player.AnimeDetect
                        .titleIdOf(next.streamId)
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "handoff: match pending=$pendingShow live=${current.parentId} " +
                            "verdict=${if (nextMatches) "match" else "drop"}"
                    )
                    val persistedDropDestination = if (nextMatches) {
                        null
                    } else {
                        NextEpisodeHandoffRules.dropDestination(
                            livePlayerSessionActive = PlaybackPresence.isActive,
                            pendingStreamId = next.streamId,
                            liveParentId = current.parentId
                        )
                    }
                    val persistedRoute = when {
                        persistedDropDestination ==
                            NextEpisodeHandoffRules.DropDestination.STAY_SILENT -> "stay-silent"
                        persistedDropDestination ==
                            NextEpisodeHandoffRules.DropDestination.OPEN_PICKER ->
                            "picker-identity-mismatch"
                        AppPreferences.getAutoSelectStream(context) -> "pending-autoplay"
                        else -> "picker-auto-select-off"
                    }
                    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                        "handoff: advance episodeStreamId=${current.episodeStreamId.orEmpty()} " +
                            "parentId=${current.parentId} nextId=${next.streamId} " +
                            "ticketSource=$consumedSource " +
                            "match=${if (nextMatches) "match" else "drop"} route=$persistedRoute"
                    )
                    if (!nextMatches) {
                        Log.i(
                            "PlayerEngine",
                            "next-episode handoff dropped: pending show=" +
                                com.kennyb1201.kbstream.data.player.AnimeDetect
                                    .titleIdOf(next.streamId) +
                                " current show=${current.parentId}"
                        )
                        routeDroppedNextEpisodeHandoff(
                            next.streamId,
                            current,
                            pendingSeason = next.season,
                            pendingEpisode = next.episode,
                            pendingTitle = next.title
                        )
                        return@rememberLauncherForActivityResult
                    }
                    handoffResultScope.launch {
                            // B1: prefer the handler's showName; a placeholder
                            // or raw id is healed by parentId (history/TMDB)
                            // before the target is built.
                            val nextShowName = healShowName(
                                context = context,
                                parentId = current.parentId,
                                preferred = next.showName ?: current.itemName,
                                hasArtwork = !(current.backdropUrl ?: current.itemPoster).isNullOrBlank()
                            )
                            val nextTarget = StreamsTarget(
                        contentType = current.parentType,
                        streamId = next.streamId,
                        title = next.title,
                        displayName = upNextPlayerNameOrUnknown(
                            nextShowName,
                            !(current.backdropUrl ?: current.itemPoster).isNullOrBlank()
                        ),
                        season = next.season,
                        episode = next.episode,
                        resumePositionMs = 0L,
                        totalEpisodesInSeason = current.totalEpisodesInSeason,
                        runtimeMinutes = next.runtimeMinutes,
                        randomEpisodes = next.randomEpisodes,
                        // Carried on the target so the PICKER has it too: with
                        // source auto-select OFF this hand-back opens the list,
                        // and the list used to lose the binge identity entirely
                        // (audit S-F5).
                        bingeGroup = next.bingeGroup,
                        bingeAddonName = next.addonName
                    )
                    val nextCast = current.cast.map { member ->
                        TmdbCastMember(
                            id = member.id,
                            name = member.name,
                            character = member.character,
                            profilePath = member.profilePath?.removePrefix(TmdbRepository.PROFILE_BASE)
                        )
                    }
                    if (AppPreferences.getAutoSelectStream(context)) {
                        val handoffPending = PendingPlay(
                            target = nextTarget,
                            parentId = current.parentId,
                            parentType = current.parentType,
                            itemPoster = current.itemPoster,
                            backdropUrl = current.backdropUrl,
                            clearLogoUrl = current.clearLogoUrl,
                            // The episode being handed TO, not the finished
                            // one: never fall back to the finished episode's
                            // overview, or the new session shows the previous
                            // episode's synopsis when the next lookup missed
                            // (field 2026-12-29). A missing overview stays
                            // null and the chrome hides the description.
                            overview = next.overview,
                            cast = nextCast,
                            returnTo = current.returnTo,
                            totalEpisodesInSeason = current.totalEpisodesInSeason,
                            bingeGroup = next.bingeGroup,
                            addonName = next.addonName
                        )
                        pendingAutoPlay = handoffPending
                        handoffStages.begin(handoffPending, handoffPendingSetLine(handoffPending))
                    } else {
                        screen = Screen.Streams(
                            target = nextTarget,
                            parentId = current.parentId,
                            returnTo = stableBackDestination(current.returnTo),
                            parentType = current.parentType,
                            itemPoster = current.itemPoster,
                            backdropUrl = current.backdropUrl,
                            clearLogoUrl = current.clearLogoUrl,
                            overview = next.overview,
                            cast = nextCast
                        )
                        com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                            "handoff: picker opened reason=auto-select-off id=${next.streamId}"
                        )
                    }
                    }
                } else {
                    // Feed the same branches from the persisted ticket when one
                    // exists: its identity is the press's truth, while result
                    // extras remain the fast path for a shell that survived.
                    val data: Intent = if (bywPending != null) {
                        Intent().apply {
                            putExtra("player_result_action", bywPending.action)
                            putExtra("byw_type", bywPending.type)
                            putExtra("byw_id", bywPending.id)
                            putExtra("byw_name", bywPending.name)
                            putExtra("byw_poster", bywPending.posterUrl)
                            putExtra("byw_backdrop", bywPending.backdropUrl)
                            putExtra("byw_clearlogo", bywPending.clearLogoUrl)
                        }
                    } else {
                        result.data ?: Intent()
                    }
                    val action = data.getStringExtra("player_result_action")
                    when (action) {
                        "next_episode" -> {
                            val nextEpisode = data.getIntExtra("next_episode", -1).takeIf { it >= 0 }
                            val nextSeason = data.getIntExtra("next_season", -1).takeIf { it >= 0 }
                            val nextTitle = data.getStringExtra("next_title")
                            val nextStreamId = data.getStringExtra("next_stream_id")
                            val nextBingeGroup = data.getStringExtra("next_binge_group")
                            val nextAddonName = data.getStringExtra("next_addon_name")
                            val nextOverview = data.getStringExtra("next_overview")
                            val nextShowNameExtra = data.getStringExtra("next_show_name")
                            // Same drop rule as the persisted branch above: this
                            // result-extras shape is the external engine's
                            // handoff, and it carries the same "built from the
                            // live session" identity.
                            val extrasMatches = PlayerEngine.nextEpisodeHandoffMatches(
                                pendingStreamId = nextStreamId.orEmpty(),
                                liveParentId = current.parentId
                            )
                            val extrasPendingShow = com.kennyb1201.kbstream.data.player.AnimeDetect
                                .titleIdOf(nextStreamId.orEmpty())
                            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                "handoff: match pending=$extrasPendingShow live=${current.parentId} " +
                                    "verdict=${if (extrasMatches) "match" else "drop"}"
                            )
                            val extrasDropDestination = if (extrasMatches) {
                                null
                            } else {
                                NextEpisodeHandoffRules.dropDestination(
                                    livePlayerSessionActive = PlaybackPresence.isActive,
                                    pendingStreamId = nextStreamId.orEmpty(),
                                    liveParentId = current.parentId
                                )
                            }
                            val extrasRoute = when {
                                extrasDropDestination ==
                                    NextEpisodeHandoffRules.DropDestination.STAY_SILENT ->
                                    "stay-silent"
                                extrasDropDestination ==
                                    NextEpisodeHandoffRules.DropDestination.OPEN_PICKER ->
                                    "picker-identity-mismatch"
                                AppPreferences.getAutoSelectStream(context) -> "pending-autoplay"
                                else -> "picker-auto-select-off"
                            }
                            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                "handoff: advance episodeStreamId=${current.episodeStreamId.orEmpty()} " +
                                    "parentId=${current.parentId} nextId=${nextStreamId.orEmpty()} " +
                                    "ticketSource=$consumedSource " +
                                    "match=${if (extrasMatches) "match" else "drop"} route=$extrasRoute"
                            )
                            if (!extrasMatches) {
                                Log.i(
                                    "PlayerEngine",
                                    "next-episode handoff dropped: pending show=" +
                                        com.kennyb1201.kbstream.data.player.AnimeDetect
                                            .titleIdOf(nextStreamId.orEmpty()) +
                                        " current show=${current.parentId}"
                                )
                                routeDroppedNextEpisodeHandoff(
                                    nextStreamId.orEmpty(),
                                    current,
                                    pendingSeason = nextSeason,
                                    pendingEpisode = nextEpisode,
                                    pendingTitle = nextTitle
                                )
                                return@rememberLauncherForActivityResult
                            }
                            handoffResultScope.launch {
                            // B1: prefer the handler's showName extra; heal a
                            // placeholder/raw id by parentId before the target.
                            val extrasShowName = healShowName(
                                context = context,
                                parentId = current.parentId,
                                preferred = nextShowNameExtra ?: current.itemName,
                                hasArtwork = !(current.backdropUrl ?: current.itemPoster).isNullOrBlank()
                            )
                            val nextTarget = StreamsTarget(
                                contentType = current.parentType,
                                streamId = nextStreamId.orEmpty(),
                                title = nextTitle.orEmpty(),
                                displayName = upNextPlayerNameOrUnknown(
                                    extrasShowName,
                                    !(current.backdropUrl ?: current.itemPoster).isNullOrBlank()
                                ),
                                season = nextSeason,
                                episode = nextEpisode,
                                resumePositionMs = 0L,
                                totalEpisodesInSeason = current.totalEpisodesInSeason,
                                randomEpisodes = data.getBooleanExtra("next_random", false),
                                // Same reason as the persisted branch above:
                                // the picker needs the identity too.
                                bingeGroup = nextBingeGroup,
                                bingeAddonName = nextAddonName
                            )
                            val nextCast = current.cast.map { member ->
                                TmdbCastMember(
                                    id = member.id,
                                    name = member.name,
                                    character = member.character,
                                    profilePath = member.profilePath?.removePrefix(TmdbRepository.PROFILE_BASE)
                                )
                            }
                            if (AppPreferences.getAutoSelectStream(context)) {
                                val handoffPending = PendingPlay(
                                    target = nextTarget,
                                    parentId = current.parentId,
                                    parentType = current.parentType,
                                    itemPoster = current.itemPoster,
                                    backdropUrl = current.backdropUrl,
                                    clearLogoUrl = current.clearLogoUrl,
                                    // See the persisted branch above: use only
                                    // the handed-off episode's overview, never
                                    // the finished episode's.
                                    overview = nextOverview,
                                    cast = nextCast,
                                    returnTo = current.returnTo,
                                    totalEpisodesInSeason = current.totalEpisodesInSeason,
                                    bingeGroup = nextBingeGroup,
                                    addonName = nextAddonName
                                )
                                pendingAutoPlay = handoffPending
                                handoffStages.begin(handoffPending, handoffPendingSetLine(handoffPending))
                            } else {
                                screen = Screen.Streams(
                                    target = nextTarget,
                                    parentId = current.parentId,
                                    returnTo = stableBackDestination(current.returnTo),
                                    parentType = current.parentType,
                                    itemPoster = current.itemPoster,
                                    backdropUrl = current.backdropUrl,
                                    clearLogoUrl = current.clearLogoUrl,
                                    overview = nextOverview,
                                    cast = nextCast
                                )
                                com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                                    "handoff: picker opened reason=auto-select-off " +
                                        "id=${nextStreamId.orEmpty()}"
                                )
                            }
                            }
                        }
                        "play_now" -> {
                            // PLAY on a recommendation follows the same rule as
                            // PLAY anywhere else (the detail page, the Up Next
                            // card): auto-select on resolves and plays the best
                            // source, off opens the source list.
                            val bywType = data.getStringExtra("byw_type") ?: "movie"
                            val bywId = data.getStringExtra("byw_id").orEmpty()
                            val bywName = data.getStringExtra("byw_name").orEmpty()
                            val bywPoster = data.getStringExtra("byw_poster")
                            val bywBackdrop = data.getStringExtra("byw_backdrop")
                            // The wordmark the popup's featured strip showed for
                            // this pick. Null when the pick had no TMDB logo,
                            // which the launch below already treats as "no logo".
                            val bywClearLogo = data.getStringExtra("byw_clearlogo")
                            routeBywPending(
                                BywHandoff.PendingByw(
                                    action = "play_now",
                                    type = bywType,
                                    id = bywId,
                                    name = bywName,
                                    posterUrl = bywPoster,
                                    backdropUrl = bywBackdrop,
                                    clearLogoUrl = bywClearLogo
                                ),
                                returnTo = stableBackDestination(current.returnTo)
                            )
                        }

                        "go_details" -> {
                            val bywType = data.getStringExtra("byw_type") ?: "movie"
                            val bywId = data.getStringExtra("byw_id").orEmpty()
                            val bywName = data.getStringExtra("byw_name").orEmpty()
                            val bywPoster = data.getStringExtra("byw_poster")
                            val bywBackdrop = data.getStringExtra("byw_backdrop")
                            routeBywPending(
                                BywHandoff.PendingByw(
                                    action = "go_details",
                                    type = bywType,
                                    id = bywId,
                                    name = bywName,
                                    posterUrl = bywPoster,
                                    backdropUrl = bywBackdrop
                                ),
                                returnTo = stableBackDestination(current.returnTo)
                            )
                        }

"navigate_actor" -> {
                        val personId = data.getIntExtra("actor_person_id", -1)
                        val resumePos = data.getLongExtra("actor_resume_position_ms", 0L)
                        if (personId > 0) {
                            screen = Screen.Actor(
                                personId = personId,
                                returnTo = current.copy(
                                    startPositionMs = resumePos,
                                    fromActorReturn = true
                                )
                            ).copy(
                                entryRole = com.kennyb1201.kbstream.ui.actor.ActorEntryRole.entries
                                    .firstOrNull {
                                        it.name == data.getStringExtra("actor_entry_role")
                                    }
                                    ?: com.kennyb1201.kbstream.ui.actor.ActorEntryRole.CAST,
                                entryCreditKey = data.getStringExtra(
                                    "actor_entry_credit_key"
                                )
                            )
                        }
                    }
                    else -> {
                        // Normal BACK exit from player. Mark this target so the
                        // streams screen never re-auto-selects it.
                        val exitedKey = streamNavigationKey(
                            current.parentType,
                            current.episodeStreamId.orEmpty()
                        )
                        autoPlayedStreamKeys =
                            (autoPlayedStreamKeys + exitedKey).distinct()
                        // A channel always backs out to its launch's own
                        // destination, because every channel launch states one:
                        // the guide's sets Screen.Guide, the hub's sets
                        // Screen.Sports with the sheet that raised it. Assuming
                        // the guide for anything typed "channel" is what used to
                        // drop a game's sheet on the way back; see
                        // liveChannelScreen's callers. Everything else keeps the
                        // auto-select rule below it.
                        // Auto-select only claims the back for a playback this
                        // app started on its own. A pick made by hand in the
                        // streams picker (pickedFromStreams) keeps the picker in
                        // the chain even with auto-select on, so the next source
                        // is one tap away instead of a re-navigation from Home.
                        // The picker's own onStreamSelected is the only launch
                        // that sets the flag.
                        if (
                            current.parentType == "channel" ||
                            (AppPreferences.getAutoSelectStream(context) &&
                                !current.pickedFromStreams)
                        ) {
                            screen = stableBackDestination(current.returnTo)
                        } else {
                            // Auto-select is off, or the source was picked by
                            // hand in the picker: the user is choosing sources,
                            // so return to the picker for that target.
                            screen = Screen.Streams(
                                target = StreamsTarget(
                                    contentType = current.parentType,
                                    streamId = current.episodeStreamId.orEmpty(),
                                    title = restoredStreamTitle(
                                        displayName = current.itemName,
                                        season = current.season,
                                        episode = current.episode,
                                        episodeTitle = current.episodeTitle
                                    ),
                                    // The picker restore carries the session's
                                    // name back, so it needs the same guard: a
                                    // name that arrived here as an id must not
                                    // ride out again.
                                    displayName = upNextPlayerNameOrUnknown(
                                        current.itemName,
                                        !(current.backdropUrl ?: current.itemPoster).isNullOrBlank()
                                    ),
                                    season = current.season,
                                    episode = current.episode,
                                    // Deliberately NOT current.startPositionMs:
                                    // that is where this session STARTED, and the
                                    // session never updates it (audit S-F6,
                                    // 2026-10-27). Carrying it back meant the
                                    // next source picked from this very list
                                    // resumed at the launch point - resume at
                                    // 10:00, watch to 30:00, Back, pick another
                                    // source, and it played from 10:00 again.
                                    // Zero hands the choice to PlaybackResume,
                                    // which reads the history row the exit has
                                    // just saved (the player saves before this
                                    // result is delivered), and an episode that
                                    // COMPLETED has no resume row at all - which
                                    // is also the right answer here.
                                    resumePositionMs = 0L,
                                    totalEpisodesInSeason = current.totalEpisodesInSeason,
                                    runtimeMinutes = current.runtimeMinutes
                                ),
                            parentId = current.parentId,
                            returnTo = stableBackDestination(current.returnTo),
                            parentType = current.parentType,
                            itemPoster = current.itemPoster,
                            backdropUrl = current.backdropUrl,
                                clearLogoUrl = current.clearLogoUrl,
                                overview = current.overview,
                                cast = current.cast.map { member ->
                                    TmdbCastMember(
                                        id = member.id,
                                        name = member.name,
                                        character = member.character,
                                        profilePath = member.profilePath?.removePrefix(TmdbRepository.PROFILE_BASE)
                                    )
                                }
                            )
                        }
                    }
                }
            }

            }

            LaunchedEffect(current.url) {
                // A3 boundary flush: land queued TMDB cache writes before
                // playback starts (process death must not lose them).
                TmdbRepository.getInstance(context).flushJsonCacheWrites()
                // Settings → Playback engine. "MPV" opens the backup player
                // directly; the default keeps ExoPlayer here and lets it fall
                // over to MPV by itself when a stream is unplayable (see
                // NativePlayerActivity.handOffToMpv). Both take the same
                // extras, so nothing below has to know which one it got.
                // "External player" hands the stream to an installed video app
                // while THIS app keeps the session (see ExternalPlayerActivity).
                // DRM stays in-app whatever the setting says: the license is
                // ours to request, so another app handed the URL alone could
                // not play it. The external wrapper says the same thing on a
                // card; deciding it here just skips the detour.
                // Cast routes AHEAD of the engine `when` (spec: cast-sender v1).
                // With a receiver connected the launch loads onto the television
                // and NO local player opens; with nothing connected, or a source
                // the default receiver cannot fetch (see CastRules), this is
                // false and every engine below behaves exactly as before.
                val castTookTheLaunch = CastLauncher.castIfCasting(
                    context = context,
                    url = current.url,
                    headers = current.streamHeaders,
                    drmProtected = current.drmLicenseUrl != null,
                    title = current.itemName,
                    subtitle = current.episodeTitle,
                    posterUrl = current.itemPoster,
                    startPositionMs = current.startPositionMs,
                    phone = !FormFactor.isTv,
                    kidsProfile =
                        com.kennyb1201.kbstream.data.sync.ProfileManager
                            .activeProfile.value?.kidsMaxAge != null,
                    seed = CastWatchSession.Seed(
                        parentId = current.parentId,
                        type = current.parentType,
                        name = current.itemName,
                        poster = current.itemPoster,
                        season = current.season,
                        episode = current.episode,
                        episodeStreamId = current.episodeStreamId,
                        streamUrl = current.url,
                        startPositionMs = current.startPositionMs
                    )
                )
                if (castTookTheLaunch) return@LaunchedEffect

                // B1: live TV always uses ExoPlayer. Stored MPV/external
                // preferences stay untouched and apply to VOD only.
                val liveSession = com.kennyb1201.kbstream.ui.player.PlaybackContentKind
                    .isLive(current.parentType, current.catchUp)
                val carriedEngine = current.carriedEngine
                val mpvPreferredForLaunch = current.drmLicenseUrl == null &&
                    PlayerEngine.prefersMpvForLaunch(
                        context = context,
                        parentId = current.parentId,
                        parentType = current.parentType,
                        streamUrl = current.url,
                        streamHeaders = current.streamHeaders,
                        carriedEngine = carriedEngine
                    )
                // B2: one non-blocking notice when live TV overrides the
                // stored/remembered non-Exo engine.
                val liveOverridesEngine = liveSession &&
                    (PlayerEngine.prefersExternal(context) || mpvPreferredForLaunch)
                val playerActivity = when {
                    !liveSession &&
                        carriedEngine == null &&
                        PlayerEngine.prefersExternal(context) &&
                        current.drmLicenseUrl == null ->
                        ExternalPlayerActivity::class.java

                    // The launch's own title is handed over so the anime verdict
                    // is the one for THIS title: the engine decision resolves it
                    // when this session has not already filed one (see
                    // PlayerEngine.prefersMpvForLaunch), which is what makes the
                    // setting hold on a source picked from a picker that has
                    // been open a while.
                    //
                    // The URL and its headers go with it for the "Play 24 fps
                    // titles in MPV" setting: that rule is a property of the
                    // FILE, which the engine reads from its own head. The same
                    // pair the intent below carries, so the probe asks for the
                    // bytes this launch is about to play. A DRM stream never
                    // goes to MPV, so it never asks.
                    !liveSession && mpvPreferredForLaunch ->
                        MpvPlayerActivity::class.java

                    else -> NativePlayerActivity::class.java
                }
                // The launch decision has consumed any pending manual carry.
                PlayerEngine.clearManualEngineSwitch()
                // The three payloads that grow with the add-ons' answer set - the
                // source list, the add-on beside each row, and the cast band - are
                // collected here rather than put on the intent one at a time, so
                // the launch can keep them out of the binder transaction when they
                // would not fit in it (ANDROID-12: 1.5 MB of extras made every
                // Play from a busy title a `TransactionTooLargeException`). See
                // PlayerLaunchPayload.
                // SourcePicker Batch I2: the source-list JSON is the large
                // per-launch payload; serialize it off Main before building
                // the intent so a busy title does not freeze the frame.
                val sourcesJsonPayload = withContext(Dispatchers.Default) {
                    com.kennyb1201.kbstream.ui.player.sourcesJsonForLaunch(
                        current.sources,
                        current.sourceAddons
                    )
                }
                val launchPayloads = mutableMapOf<String, String>()
                val intent = Intent(context, playerActivity).apply {
                    putExtra("stream_url", current.url)
                    // Provenance for the ready-time wrong-language verdict: a
                    // manual picker press warns and never advances; autoplay may.
                    putExtra(
                        "source_origin",
                        if (current.pickedFromStreams) "manual" else "autoplay"
                    )
                    current.audioUrl?.let { putExtra("audio_url", it) }
                    putExtra("parent_id", current.parentId)
                    putExtra("parent_type", current.parentType)
                    if (current.catchUp) {
                        putExtra(
                            com.kennyb1201.kbstream.ui.player.PlaybackContentKind.EXTRA_CATCH_UP,
                            true
                        )
                    }
                    // The profile this session belongs to, pinned at launch: a
                    // profile switch during playback (PiP makes that routine)
                    // must not re-file this session's progress under the new
                    // profile's Continue Watching. See PlaybackHistoryWriter.
                    PlaybackHistoryWriter.profileIdForNewSession(context)?.let {
                        putExtra(PlaybackHistoryWriter.EXTRA_SESSION_PROFILE_ID, it)
                    }
                    putExtra("season", current.season ?: -1)
                    putExtra("episode", current.episode ?: -1)
                    current.episodeStreamId?.let { putExtra("episode_stream_id", it) }
                    current.episodeTitle?.let { putExtra("episode_title", it) }
                    putExtra("item_name", current.itemName)
                    putExtra("display_name", current.itemName)
                    current.itemPoster?.let { putExtra("item_poster", it) }
                    current.clearLogoUrl?.let { putExtra("clear_logo_url", it) }
                    current.backdropUrl?.let { putExtra("backdrop_url", it) }
                    current.overview?.let { putExtra("item_overview", it) }
                    putExtra("start_position_ms", current.startPositionMs)
                    putExtra("from_beginning", current.startFromBeginning)
                    current.linkCacheKey?.let { putExtra("played_link_key", it) }
                    // Session state carried across an actor return: the playing
                    // row's index and known bitrate keep the return session's
                    // fetch lanes and recovery ladder identical to the original.
                    putExtra("current_source_index", current.currentSourceIndex)
                    putExtra("stream_bitrate", current.streamBitrate)
                    putExtra("sources_windowed", current.sourcesWindowed)
                    putExtra("random_episodes", current.randomEpisodes)
                    putExtra("from_actor_return", current.fromActorReturn)
                    if (current.streamHeaders.isNotEmpty()) {
                        putExtra("stream_headers", current.streamHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" })
                    }
                    current.drmLicenseUrl?.let { putExtra("drm_license_url", it) }
                    if (current.drmHeaders.isNotEmpty()) {
                        putExtra("drm_headers", current.drmHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" })
                    }
                    // Batch I2: serialized above off Main; still assigned on
                    // the collected payload map, never directly on the intent.
                    launchPayloads["sources_json"] = sourcesJsonPayload
                    // The add-on behind each source, parallel to sources_json:
                    // the players skip an add-on whose links are dead for the
                    // session when the viewer (or the open-failure ladder) asks
                    // for the next source (see SourceAddonSession).
                    launchPayloads["source_addons"] = sourceAddonsJson(current.sourceAddons)
                    // The tab the picker had selected, when the viewer pressed
                    // a row from one: the scope the player's MANUAL
                    // next-source advance stays inside (see
                    // MpvPlayerActivity.tryNextSource). Absent for every
                    // launch with no picker, which reads as the merged walk.
                    current.selectedAddon?.takeIf { it.isNotBlank() }?.let {
                        putExtra("selected_addon", it)
                    }
                    // Pass cast as JSON array. Episode guest stars (already in
                    // hand from the Detail season load) go ahead of the series
                    // regulars, deduped by person id; a cold launch with no
                    // stored episode keeps the regulars exactly as before.
                    val storedEpisode = EpisodePanelStore.episode(
                        current.parentId,
                        current.season,
                        current.episode
                    )
                    val bandCast = episodeBandCast(storedEpisode, current.cast)
                    launchPayloads["panel_json"] = buildLaunchPanelJson(
                        current.parentId, current.parentType, current.season, current.episode,
                        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.kidsMaxAge != null,
                        hideUnreleased = com.kennyb1201.kbstream.data.settings.AppPreferences
                            .getHomeRailHideUpcoming(context),
                        profileLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage
                            .metadataLanguageTag(context),
                        onlyShowLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage
                            .browseFilter(context),
                        hiddenTitleKeys = com.kennyb1201.kbstream.data.library.HiddenTitles.keys(context)
                    )
                    val castArray = JSONArray()
                    bandCast.forEach { member ->
                        val obj = JSONObject().apply {
                            put("id", member.id)
                            put("name", member.name)
                            put("character", member.character)
                            put("profilePath", member.profilePath)
                            put("isGuest", member.isGuest)
                        }
                        castArray.put(obj)
                    }
                    launchPayloads["cast_json"] = castArray.toString()
                    putExtra("season_episode_label", listOfNotNull(current.season?.let { "Season $it" }, current.episode?.let { "Episode $it" }).joinToString(" • "))
                    // Pass total episodes
                    current.totalEpisodesInSeason?.let { putExtra("total_episodes_in_season", it) }
                    // The runtime, for the external engine: it cannot see a
                    // playhead it does not own, so the TMDB runtime is the only
                    // duration it has when the other app reports none - and a
                    // duration is what makes a saved position mean anything to
                    // Continue Watching. Ignored by the two in-app engines.
                    current.runtimeMinutes?.let { putExtra("runtime_minutes", it) }
                }
                // After the intent is whole: the payload rides it while it fits,
                // and is spooled beside it once it does not.
                intent.putPlayerPayloads(context, launchPayloads)
                // A LaunchedEffect is not a place to assume the platform will
                // start an activity. `ActivityResultLauncher.launch` ends in
                // Instrumentation.execStartActivity, which throws a bare
                // `RuntimeException: Failure from system` when the task manager
                // REFUSES the launch - the app is already finishing, the target
                // was disabled, or the system was unreachable during a restart.
                // There is no stream to fall back from here, so the refusal used
                // to propagate out of composition and take the whole app down
                // (ANDROID-12, onn. 4K Plus): the worst possible answer to "the
                // system would not open the player". Catch it, report it, and
                // leave the viewer on the stream list to pick another source.
                if (liveOverridesEngine) {
                    com.kennyb1201.kbstream.ui.components.showPillToast(
                        context,
                        kbResources.getString(R.string.guide_live_forces_exoplayer)
                    )
                }
                runCatching { playerResultLauncher.launch(intent) }
                    // One refusal IS the payload's doing, and it is the common
                    // one: a spill that could not be written (a full cache, a
                    // read-only volume) deliberately falls back to carrying the
                    // extras on the intent, and past the binder buffer that is
                    // the `TransactionTooLargeException` above - see
                    // PlayerLaunchPayload. Retrying once without the payload
                    // still opens a playable session (the source that is
                    // playing, minus the picker's list); not retrying means the
                    // press is dropped on the floor. A system refusal - the app
                    // already finishing, a disabled target - fails the retry
                    // just as fast and is reported once below.
                    .recoverCatching { launchError ->
                        if (launchPayloads.isEmpty()) throw launchError
                        Log.w(
                            TAG,
                            "PLAYER LAUNCH REFUSED WITH PAYLOAD; retrying without it engine=" +
                                playerActivity.simpleName,
                            launchError
                        )
                        playerResultLauncher.launch(
                            Intent(intent).apply {
                                launchPayloads.keys.forEach { key -> removeExtra(key) }
                            }
                        )
                    }
                    .onFailure { launchError ->
                        Log.e(
                            TAG,
                            "PLAYER LAUNCH FAILED engine=${playerActivity.simpleName}",
                            launchError
                        )
                        com.kennyb1201.kbstream.data.reporting.CrashReporter
                            .recordNonFatal(launchError, mapOf("source" to "player.launch"))
                        // Nothing was started, so the shell is still painting
                        // this launch's splash - the cover over a player that
                        // will never arrive, and it would sit there for ever.
                        // Put the viewer back where the play was pressed (the
                        // stream list, the detail page), which is what the note
                        // above always claimed happened.
                        screen = stableBackDestination(current.returnTo)
                    }
            }
        }
    }
    } // closes CompositionLocalProvider( LocalKBHeroTransition provides … )

    // The host that owns the shell is emitted below, once, over the whole window:
    // a second NavHost on one NavController throws, which is what the old
    // per-entry host existed to avoid.

    // Resolve a clearlogo AND the still for the title on screen when the
    // navigation meta carried neither. DetailScreen reports its own resolved art
    // (onClearLogoResolved / onBackdropResolved above); this covers the route
    // that never opens Detail - the Continue Watching picker (autoplay OFF /
    // "Play Manually") - whose history row usually has no logo and no backdrop,
    // so its header showed the plain name and the player it launched showed a
    // bare splash while every other surface had the art. One fetch answers
    // both: the same TMDB record carries the wordmark and the still. Stored in
    // the same maps the cover splash reads.
    LaunchedEffect(current) {
        val streamsScreen = current as? Screen.Streams ?: return@LaunchedEffect
        val key = "${streamsScreen.parentType}:${streamsScreen.parentId}"
        if (streamsScreen.parentId.isBlank()) return@LaunchedEffect
        // Each half is asked for separately, so a route that has one already
        // still gets the other - and so this never re-fetches a title that has
        // both.
        val need = splashArtNeed(
            key = key,
            clearLogos = resolvedDetailClearLogos,
            backdrops = resolvedDetailBackdrops,
            carriedLogo = null,
            carriedBackdrop = null
        )
        if (!need.any) return@LaunchedEffect
        val art = fetchSplashArt(
            context = context,
            parentId = streamsScreen.parentId,
            parentType = streamsScreen.parentType
        ) ?: return@LaunchedEffect
        if (need.clearLogo) {
            art.clearLogoUrl?.let { resolvedDetailClearLogos[key] = it }
        }
        if (need.backdrop) {
            art.backdropUrl?.let { resolvedDetailBackdrops[key] = it }
        }
    }

    // Loading splash while a pre-playback hand-off is in flight.
    //
    // Two shapes, ONE screen:
    //  - a Continue Watching / Up Next Detail deep link, which exists only to
    //    hand the player its art. It is covered from the moment the screen
    //    appears, not just while its metadata loads, so the resolved detail
    //    page never paints for a frame between the splash and playback — that
    //    frame is exactly the flash this removes.
    //  - the autoselect resolution over whatever screen is already showing
    //    (the detail page's own Play press, an autoplay next episode).
    //
    // Both render the same AutoPlayLoadSplash, so the tap reads as one
    // unbroken tap -> splash -> playback.
    val detailAutoPlay = detailPrephaseCover(
        attempt = detailArrivalAttempt,
        current = current,
        autoSelect = AppPreferences.getAutoSelectStream(context)
    )
    val pending = pendingAutoPlay
    val playerSplash = current as? Screen.Player

    // F1 (spec 2026-12-14): the splash's art, on its own fast path.
    //
    // The field report: a Continue Watching press painted the plain title for
    // 82-158 s. The cover reads the resolved-art maps, and those were filled
    // only by DetailScreen - whose load sat behind BingeCat's watched leg. This
    // asks the same cached TMDB record the page would read, straight from the
    // splash, so the wordmark and the still land in a second or two whatever
    // the tracker legs are doing.
    //
    // Three properties the spec asks for, and where they come from:
    //  - no request when the launch carried the art or the maps already answer
    //    ([splashArtNeed], pure and pinned);
    //  - one request per splash: the key is the title, so a recomposition does
    //    not re-run it, and both halves come from that one read;
    //  - dismissal cancels it: the effect is keyed on the splash's own identity,
    //    so Back (or the resolve finishing) disposes the coroutine, and the
    //    read is [runCatchingCancellable].
    //
    // Detail's own resolution is not replaced or delayed: the carried value
    // still wins, and a map entry Detail lands later overwrites this one.
    val splashArtTarget = when {
        detailAutoPlay != null -> SplashArtTarget(
            key = "${detailAutoPlay.type}:${detailAutoPlay.id}",
            type = detailAutoPlay.type,
            id = detailAutoPlay.id,
            carriedLogo = detailAutoPlay.itemClearLogo,
            carriedBackdrop = detailAutoPlay.itemBackdrop
        )
        pending != null -> SplashArtTarget(
            key = "${pending.parentType}:${pending.parentId}",
            type = pending.parentType,
            id = pending.parentId,
            carriedLogo = pending.clearLogoUrl,
            carriedBackdrop = pending.backdropUrl
        )
        playerSplash != null -> SplashArtTarget(
            key = "${playerSplash.parentType}:${playerSplash.parentId}",
            type = playerSplash.parentType,
            id = playerSplash.parentId,
            carriedLogo = playerSplash.clearLogoUrl,
            carriedBackdrop = playerSplash.backdropUrl
        )
        else -> null
    }
    LaunchedEffect(splashArtTarget?.key) {
        val target = splashArtTarget ?: return@LaunchedEffect
        val need = splashArtNeed(
            key = target.key,
            clearLogos = resolvedDetailClearLogos,
            backdrops = resolvedDetailBackdrops,
            carriedLogo = target.carriedLogo,
            carriedBackdrop = target.carriedBackdrop
        )
        if (!need.any) return@LaunchedEffect
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val art = fetchSplashArt(context, target.id, target.type)
        if (art == null) {
            // Nothing to draw from: the splash keeps the plain title, and the
            // paste can say the read found no record instead of failing.
            Log.d(
                "KBStream",
                "splash art: key=${target.key} need=${need.label()} result=none"
            )
            return@LaunchedEffect
        }
        if (need.clearLogo) art.clearLogoUrl?.let { resolvedDetailClearLogos[target.key] = it }
        if (need.backdrop) art.backdropUrl?.let { resolvedDetailBackdrops[target.key] = it }
        Log.d(
            "KBStream",
            "splash art: key=${target.key} need=${need.label()} " +
                "logo=${art.clearLogoUrl != null} backdrop=${art.backdropUrl != null} " +
                "ms=${android.os.SystemClock.elapsedRealtime() - startedAt}"
        )
    }

    // The pre-playback splash above is a screen of THIS window, so it keeps the
    // browsing orientation: on a phone held upright that is portrait, and it is
    // only sideways when the phone itself is (or when the app was opened in
    // landscape).
    //
    // It used to hold SENSOR_LANDSCAPE for its lifetime so the splash matched
    // the player about to cover it - and that is exactly what was reported from
    // the field: a Play press on a phone threw the splash up sideways, art
    // cropped for a landscape frame, only for it to come back upright when the
    // hold was released. The player activity still asks for landscape before
    // its own window exists, so the picture arrives sideways either way; the
    // one rotation belongs at that hand-off, not over a loading screen.
    //
    // MainActivity declares orientation in its `configChanges`, so turning the
    // phone while the splash is up (or while its resolve is in flight) follows
    // the device without re-creating the activity and dropping the pending
    // autoplay. On TV every one of these paths is the manifest's landscape lock
    // and none of this runs.
    when {
        detailAutoPlay != null -> AutoPlayLoadSplash(
            // Detail's own resolved still first, the deep link's own (usually
            // absent) one second. This is the branch a Continue Watching resume
            // paints, and the one that used to come up empty: its backdrop came
            // only from the history row's meta, which carries a poster.
            backdropUrl = resolvedDetailBackdrops["${detailAutoPlay.type}:${detailAutoPlay.id}"]
                ?: detailAutoPlay.itemBackdrop,
            // The logo Detail has resolved for this title, so the cover splash
            // shows the pulsing clearlogo too - not just the plain name it had
            // when the deep link carried no logo of its own.
            clearLogoUrl = resolvedDetailClearLogos["${detailAutoPlay.type}:${detailAutoPlay.id}"]
                ?: detailAutoPlay.itemClearLogo,
            title = detailAutoPlay.pendingTarget?.displayName.orEmpty()
                .ifBlank { detailAutoPlay.id },
            subtitle = stringResource(R.string.app_finding_sources),
            tmdbId = splashTmdbId(detailAutoPlay.type, detailAutoPlay.id)
        )

        pending != null -> AutoPlayLoadSplash(
            // The hand-off's own still, else the one Detail resolved for this
            // title - the same map the cover above reads, so a launch that
            // reached here without Detail's art still shows it.
            backdropUrl = pending.backdropUrl
                ?: resolvedDetailBackdrops["${pending.parentType}:${pending.parentId}"],
            // The logo's half of the same fallback (spec 2026-11-22, F2):
            // Detail's resolution can land while this splash is up, and the
            // map is a snapshot map, so the splash recomposes with it.
            clearLogoUrl = resolvedLogoFor(
                pending.parentType,
                pending.parentId,
                pending.clearLogoUrl
            ),
            title = pending.target.displayName,
            subtitle = stringResource(R.string.app_finding_sources),
            tmdbId = splashTmdbId(pending.parentType, pending.parentId)
        )

        // The PLAYER screen composes nothing visible of its own (it only
        // starts the player Activity). Left bare, the cover dropped here and
        // the window showed its own background for a frame - the black flash
        // between the "Finding sources" overlay and the player's own first
        // load, which is what made it read as two splashes. Painting the SAME
        // cover from the player screen's own art/logo keeps it continuous
        // until the player Activity is on top. No "Finding sources..." line:
        // the sources ARE found by the time we hand off, and this matches the
        // player's own splash, which never carries one.
        playerSplash != null -> AutoPlayLoadSplash(
            // The same fallback the two branches above read, for the same
            // reason: Screen.Player freezes its art at construction, and a
            // title whose logo Detail resolved afterwards never reached it.
            // This is the SECOND splash, and it was the one still printing the
            // plain name after the first had healed (reported 2026-11-23): the
            // cover re-reads the snapshot map every frame, this branch read a
            // field once.
            backdropUrl = playerSplash.backdropUrl
                ?: resolvedDetailBackdrops["${playerSplash.parentType}:${playerSplash.parentId}"],
            // Carried first, map second - resolvedLogoFor's rule everywhere, so
            // a launch that named its own logo keeps exactly that one.
            clearLogoUrl = resolvedLogoFor(
                playerSplash.parentType,
                playerSplash.parentId,
                playerSplash.clearLogoUrl
            ),
            title = playerSplash.itemName,
            subtitle = null,
            tmdbId = splashTmdbId(playerSplash.parentType, playerSplash.parentId)
        )
    } // closes the splash picker's `when`
    } // closes renderScreen( current ) - the arm table

    // Shell-level handoff bookkeeping: exactly one instance holds the attempt
    // for re-create and arms the death marker, keyed on the graph mirror plus
    // the attempt/pending/player state. Splash paint and art prefetch stay
    // per-destination above.
    val shellMirror = navSeam.mirrorDestination
    val shellDetailAutoPlay = detailPrephaseCover(
        attempt = detailArrivalAttempt,
        current = shellMirror,
        autoSelect = AppPreferences.getAutoSelectStream(context)
    )
    val shellPending = pendingAutoPlay
    val shellPlayerSplash = navSeam.playerLaunch
    // Which pre-playback attempt is in flight, if any - the identity the death
    // marker is armed for.
    //
    // Field 2026-12-07: a Fire TV was sent back to the launcher twice on these
    // splashes, and neither death left a record. The marker was armed only by
    // the engines' own onCreate, so the whole wait before a player exists was
    // invisible: no marker, no stack (a kill runs no code of ours) and
    // therefore no event. That wait is TWO phases, and the first one is the
    // longer of the two on a Continue Watching press: the Detail deep link
    // resolves the title's metadata, its season listing, the resume row and the
    // add-on root id before it hands over a target, and only then does
    // `pendingAutoPlay` exist to resolve sources against.
    //
    // One attempt, three keys: the key changes between the phases, so the marker
    // is re-armed for whichever is on screen. The third is the launch itself -
    // the picker's own pick and a DVR catch-up reach the player with no resolve
    // at all, and the player activity's window does not exist when it is asked
    // for. Every arm is synchronous and the engine's own arm takes the token over
    // as soon as its activity exists, so a re-arm cannot invent a death; a Back
    // press, a failed resolve and the player launch all dispose this effect,
    // which clears it.
    val handoffAttemptKey = when {
        shellDetailAutoPlay != null -> "detail:${shellDetailAutoPlay.type}:${shellDetailAutoPlay.id}"
        shellPending != null -> "resolve:${shellPending.target.streamId}"
        shellPlayerSplash != null ->
            "player:${shellPlayerSplash.parentType}:${shellPlayerSplash.parentId}:" +
                "${shellPlayerSplash.season}:${shellPlayerSplash.episode}"
        else -> null
    }
    DisposableEffect(shellMirror, handoffAttemptKey) {
        // The attempt, held for the activity re-create that would otherwise end
        // it silently (see [HandoffMemory]). Held by the phase on screen and
        // dropped the moment no phase is - which includes the player's own
        // launch, so a restored hand-off can never re-fire behind a session that
        // is already up.
        when {
            shellDetailAutoPlay != null -> HandoffMemory.hold(shellDetailAutoPlay)
            shellPending != null -> HandoffMemory.hold(shellPending)
            // Auto-select OFF still keeps the taken arrival across a re-create
            // even though no cover paints.
            detailArrivalAttempt != null -> HandoffMemory.hold(detailArrivalAttempt!!)
            else -> HandoffMemory.forget()
        }
        val token = when {
            shellDetailAutoPlay != null -> PlaybackDeathMarker.arm(
                context = context,
                engine = PlaybackDeathMarker.ENGINE_SPLASH,
                title = shellDetailAutoPlay.pendingTarget?.displayName.orEmpty()
                    .ifBlank { shellDetailAutoPlay.id },
                season = shellDetailAutoPlay.pendingTarget?.season,
                episode = shellDetailAutoPlay.pendingTarget?.episode,
                // No source yet: this phase IS the search for one.
                sourceUrl = null,
                phase = PlaybackDeathMarker.PHASE_TITLE
            )
            shellPending != null -> PlaybackDeathMarker.arm(
                context = context,
                engine = PlaybackDeathMarker.ENGINE_SPLASH,
                title = shellPending.target.displayName,
                season = shellPending.target.season,
                episode = shellPending.target.episode,
                sourceUrl = null,
                phase = PlaybackDeathMarker.PHASE_SOURCES
            )
            shellPlayerSplash != null -> PlaybackDeathMarker.arm(
                context = context,
                engine = PlaybackDeathMarker.ENGINE_SPLASH,
                title = shellPlayerSplash.itemName,
                season = shellPlayerSplash.season,
                episode = shellPlayerSplash.episode,
                // This phase has the source: the marker keeps only its host, so
                // a death here says which add-on's link the launch was on.
                sourceUrl = shellPlayerSplash.url,
                phase = PlaybackDeathMarker.PHASE_PLAYER_LAUNCH
            )
            else -> null
        }
        onDispose { if (token != null) PlaybackDeathMarker.clear(context, token) }
    }

    // The one host in the window, above the arms' tree. Every destination renders
    // through `renderScreen`, so what the viewer sees is still the arm table -
    // what changed is who owns the stack, the transitions and the landings.
    com.kennyb1201.kbstream.ui.navigation.NavShell(
        navController = navController,
        startDestination = com.kennyb1201.kbstream.ui.navigation.NavRoutes.of(launchEntry)!!,
        transitionMs = transitionMs,
        renderScreen = renderScreen,
        onNavigate = { destination ->
            val attempt = detailArrivalAttempt
            if (
                attempt != null &&
                (destination as? Screen.Detail)?.let {
                    detailAttemptMatches(attempt, it)
                } != true
            ) {
                retireDetailAttempt("back")
            }
            navSeam.navigateTo(destination)
        },
        viewModelOwner = this@MainActivity,
        onHomeBack = {
            // An overlay's autoplay is cancelled first; only then is Home's own
            // Back the exit prompt (interceptBack already excludes the case).
            if (pendingAutoPlay != null) {
                pendingAutoPlay = null
            } else if (interceptBack) {
                confirmExit = true
            }
        },
        onSearchBack = {
            // Leaving Search itself commits the query to recent-search history
            // and clears the session, so re-entering starts fresh with the query
            // one chip away. Drill-downs are different entries and skip this.
            searchViewModel.exitSearch()
            searchListScope.launch { searchListState.scrollToItem(0) }
            screen = Screen.Home
        },
        onPickerBack = { returnTo ->
            // The entry picker's Back is the app's exit prompt, never Home; a
            // picker opened from Settings or the top bar belongs to that screen.
            if (returnTo == null) {
                if (interceptBack) confirmExit = true
            } else {
                screen = stableBackDestination(returnTo)
            }
        },
        onProfileEditBack = { returnTo ->
            // The Manage tile opens this page with no returnTo: Back is the picker.
            screen = if (returnTo != null) stableBackDestination(returnTo) else Screen.ProfilePicker()
        },
        modifier = Modifier.fillMaxSize()
    )

    // One shell-level splash BackHandler, composed after the host so LIFO
    // dispatch gives it the press first. Clearing the state is the whole action:
    // it is both the splash's dismissal and the resolve's cancellation (the
    // effect that does the work is keyed on `pendingAutoPlay`), and it does NOT
    // navigate - the screen underneath is where the viewer already was.
    //
    // The deep-link arm (`shellDetailAutoPlay`) is deliberately excluded:
    // popping Detail already clears it, and its press must keep falling through
    // to Detail's handler, which exits splash and screen in one press (V3). See
    // [splashBackConsumes] for both halves.
    BackHandler(
        enabled = splashBackConsumes(shellPending != null, shellDetailAutoPlay != null)
    ) {
        pendingAutoPlay = null
    }

    // The cold floor's Back skip, composed after every screen handler so it
    // takes the press first. It consumes only this one press and does not
    // navigate.
    BackHandler(enabled = splashSkipInputActive) {
        splashSkipPressed = true
    }

    // ── The graph is the owner; the mirror follows it (spec: F5) ──────────
    //
    // One direction now. Every `screen = …` is a route write through the seam,
    // and this is the way back: the destination the controller comes to rest on
    // is mirrored into the shell's `screen`, for the readers that are not a
    // destination's own - the bottom bar, the exit gate, the splash.
    //
    // The same pass flushes a write that arrived before the host attached its
    // graph: deep links and the remote's "play on TV" bus run in effects
    // registered above the host, so on the first frame they have nowhere to
    // navigate yet (the seam queues them).
    //
    // And it is where the LAUNCH GATE lands. A cold launch with profiles on the
    // device must open on Who's Watching and discard whatever the graph
    // restored - the rule `launchScreenSaver` used to apply to the saved
    // Screen, with the TV/phone split inside `isColdLaunch`. The launch splash
    // is still up at this point, so nothing of the discarded destination is
    // seen.
    //
    // The launch gate is a ONE-SHOT (spec 2026-11-25, the picker loop): it
    // discards a restored non-picker stack at launch, and it must never
    // re-fire - leaving the picker by picking a profile is the gate's END, not
    // a reason to return to it.
    //
    // On 6376 the gate ran on every `navEntry` change and its condition never
    // cleared: `profilesExist`, `coldLaunch` and `showProfilePicker` are all
    // launch-time values that a pick does not change, so the pick - a
    // navigation to something that is not the picker - matched the condition
    // and was sent straight back. Every pick looped.
    //
    // Plain `remember`, not `rememberSaveable`: a fresh process gets a fresh
    // gate (correct - a fresh process may have a restored stack to discard),
    // and within one process run the gate looks at most once.
    var launchGateApplied by remember { mutableStateOf(false) }
    val navEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(navEntry) {
        // The mirror is NOT gated: it has to run on every entry change, which is
        // the whole way `screen` follows the graph.
        navSeam.follow(navEntry)
        // A delegated property cannot be smart-cast, so the entry is read into a
        // local once (the same reason `screen` is read into `profilePicker`
        // below).
        val entry = navEntry
        // Only a real destination counts. A null entry is the host not attached
        // yet, so a restored stack that lands a frame later still gets its one
        // discard.
        if (entry != null) {
            val gateStep = launchGateStep(
                pickerOnLaunch = pickerOnLaunch,
                gateApplied = launchGateApplied,
                entryIsPicker = com.kennyb1201.kbstream.ui.navigation.NavRoutes
                    .screenOfEntry(entry) is Screen.ProfilePicker
            )
            // Marked applied BEFORE the navigate, so a re-entrant effect run
            // cannot fire it twice. It is set whether the gate fired or not:
            // that first real destination was the gate's one look.
            launchGateApplied = true
            if (gateStep == LaunchGateStep.SHOW_PICKER) {
                navController.navigate(
                    com.kennyb1201.kbstream.ui.navigation.NavRoutes
                        .of(Screen.ProfilePicker())!!
                ) {
                    launchSingleTop = true
                    popUpTo(navController.graph.id) { inclusive = true }
                }
            }
        }
    }

    // ── The player overlay (spec: navcompose, F0) ─────────────────────────
    //
    // `Screen.Player` is a launch spec, not a destination: it owns its own
    // Activity, the screen it was opened from keeps its place underneath, and
    // the host deliberately has no Player destination. So the arm is composed
    // HERE, above the host, and this is the only place it can run - which is
    // what makes pressing a source actually launch the player.
    //
    // The `AnimatedContent` is there only to hand the arm the
    // `AnimatedContentScope` it is written against (the hero registry takes one
    // visibility scope per screen). Its transitions are None: the player's own
    // window covers this one, and the only thing drawn here is the pre-playback
    // splash, which must not animate in.
    val playerOverlay = navSeam.playerLaunch
    if (playerOverlay != null) {
        BackHandler {
            // The player's own exit writes a destination; this is the shell's
            // way out when a session ended without one (a dropped next-episode
            // hand-off), and it lands where the Back table's Player arm always
            // did.
            navSeam.navigateTo(stableBackDestination(playerOverlay.returnTo))
        }
        AnimatedContent(
            targetState = playerOverlay,
            transitionSpec = {
                EnterTransition.None togetherWith ExitTransition.None
            },
            label = stringResource(R.string.app_player_overlay)
        ) { player ->
            renderScreen(player)
        }
    }

    // The phone's floating pill is an OVERLAY in this screen Box, not a layout
    // sibling of the screen. It is aligned bottom-center above the screen and
    // emitted before the splash so the splash and kids lock stay on top of it.
    // It lives inside the shell's already-padded safe-area box, so the pill's
    // bottom margin is 12dp only and no second nav-inset padding is applied.
    // The destination is remembered because during the exit the bar is no
    // longer `visible` and `mobileNavDestination` is already null then; drawn
    // from that value the bar would blink out and animate an empty box.
    val barDestination = remember { mutableStateOf<MobileNavDestination?>(null) }
    if (mobileNavDestination != null) barDestination.value = mobileNavDestination
    val barMotionMs = rememberMotionMs(KB_SCREEN_TRANSITION_MS)
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // The block form, not the ColumnScope/RowScope extension: this sits in the
    // shell's stacking Box inside the content Row, where the scope-specific
    // overload does not apply (same rule as the splash below).
    androidx.compose.animation.AnimatedVisibility(
        // The rail is the same navigation on a wide window, so the bar withdraws
        // there rather than stacking a second copy of the five items. While the
        // IME is up the pill hides too: navigation is not the task while typing,
        // and a pill riding the keyboard top collides with suggestion strips.
        visible = mobileNavDestination != null && !navigationRail && !imeVisible,
        modifier = Modifier.align(Alignment.BottomCenter),
        // Fade and slide only: nothing resizes now that the pill is an overlay.
        // It slides by its own height plus bottom margin (64.dp + 12.dp = 76.dp),
        // fully off screen.
        enter = fadeIn(tween(barMotionMs)) +
            slideInVertically(tween(barMotionMs)) { it },
        exit = fadeOut(tween(barMotionMs)) +
            slideOutVertically(tween(barMotionMs)) { it }
    ) {
        barDestination.value?.let { destination ->
            MobileBottomNav(
                selected = destination,
                onSelect = onMobileNavSelect,
                onSwitchProfile = onMobileSwitchProfile
            )
        }
    }

    val splashExitMs = rememberMotionMs(250)

    // Emitted LAST - after the screen-transition container, so it is the
    // topmost child of the shell's Box and a screen can never be seen
    // composing underneath it. The cover itself takes no focus and does not
    // move focus; only the one skip press on the cold floor (consumed by the
    // shell handlers above) is intercepted. Everything else passes through.
    //
    // The splash fades OUT rather than being cut.
    //
    // The handover is the one moment the app has a captive, attentive viewer; a
    // 200ms fade is the difference between "this app is finished" and "a
    // rectangle was removed". The lockup and its capsule progress track stay
    // non-focusable the whole time, so the screen beneath remains live.
    // The block form, not the ColumnScope/RowScope extension: this sits in the
    // shell's stacking Box, where a scope-specific overload does not apply.
    androidx.compose.animation.AnimatedVisibility(
        visible = splashVisible,
        modifier = Modifier.fillMaxSize(),
        // No entrance: the splash is the first thing painted, by the platform
        // splash theme, and fading it IN would be a flash of what is already
        // on screen.
        enter = EnterTransition.None,
        exit = fadeOut(tween(splashExitMs))
    ) {
        LaunchSplash(
            mode = splashMode,
            showCapsule = !splashReady,
            onSkip = if (splashSkipInputActive) {
                {
                    splashSkipPressed = true
                }
            } else {
                null
            }
        )
    }
    // The Box closes AFTER the splash, because the splash is its last child.
    // Closing it a line early - which is what this used to do - left the
    // splash and the bottom bar as children of the column's PARENT instead:
    // the shell is a stacking host there, so the bar drew across the top of
    // the window rather than at the bottom of it, and the launch splash took
    // a layout slot instead of covering the screen.
    } // closes the screen Box after the splash (and the bar overlay)
    } // closes the content row the rail shares with the screen
    } // closes the shell Column
    } // closes HeroTransitionHost
    } // closes AppRoot
}

/**
 * The bottom-bar tab a screen belongs to, or null for anything reached from a
 * tab (Detail, a catalog grid, a folder, the guide's channel view).
 *
 * The shell's transition spec uses it to tell a lateral tab move from a push:
 * both directions between two of these are siblings, and a crossfade is what
 * says so. Television returns null throughout - it has no bar, and its moves
 * between these same screens arrive from a rail, which is a real push.
 */
private fun Screen.topLevelTab(): MobileNavDestination? =
    if (FormFactor.isTv) null else mobileNavSelection(this)

@Composable
private fun KidsTimeLockOverlay() {
    val guard = com.kennyb1201.kbstream.data.sync.KidsTimeGuard
    val lockState by guard.state.collectAsStateWithLifecycle()

    val profile = com.kennyb1201.kbstream.data.sync.ProfileManager.profiles
        .collectAsStateWithLifecycle().value
        .firstOrNull { it.id == lockState.profileId }

    var pin by remember(lockState.profileId) { mutableStateOf("") }
    var pinError by remember(lockState.profileId) { mutableStateOf(false) }

    if (!lockState.locked) return
    ScreensaverShellHold()

    LaunchedEffect(pin, profile) {
        if (pin.length == 4 && profile != null) {
            if (guard.overrideForSession(profile, pin)) {
                pin = ""
                pinError = false
            } else {
                pinError = true
                pin = ""
            }
        }
    }

    // The lock has to TAKE the input, not just paint over it. It used to be a
    // plain `Box` with a background and nothing else, so when the lock engaged
    // the previously focused control UNDERNEATH kept focus: D-pad presses went
    // on driving the covered screen (blind navigation, opening screens and
    // settings) and taps passed straight through. The only focusable node the
    // overlay had was the parent-PIN field, which nothing ever requested — so a
    // parent picking up the remote had to D-pad-hunt from a hidden node to
    // reach it. Playback itself is still ended by `KidsTimeGuard.enforceLock`
    // in the player Activities; this is the shell's half.
    // A field whenever ANY credential can answer it: the locked profile's own
    // PIN, or the app-level parent PIN (see KidsTimeGuard.setParentPin). The
    // copy below is the same for both on purpose - which one answers is the
    // parent's business, not something the veil should announce to the child
    // holding the remote.
    val hasPinField = profile != null &&
        (
            com.kennyb1201.kbstream.data.sync.ProfileManager.hasPin(profile) ||
                guard.hasParentPin()
            )
    val lockRoot = remember { FocusRequester() }
    val pinField = remember { FocusRequester() }
    // Whether the OVERLAY ITSELF holds focus (the no-PIN case), which is what
    // decides if the key handler below swallows the press. It must not swallow
    // while the PIN field has focus, or the digits would never reach it.
    var lockRootFocused by remember { mutableStateOf(false) }

    // The four D-pad directions are swallowed in the PREVIEW phase, before the
    // focused node can act on them.
    //
    // Consuming them in the bubble phase (below) was not enough: Compose's
    // default directional navigation runs on KeyDown as the key travels to the
    // focused node, and a focus move CONSUMES the event - so the bubble-phase
    // handler never saw the press it was meant to stop. Same story with a PIN
    // on screen: KBTextField moves focus Down/Up in ITS preview handler, which
    // is inner to this one, so it ran first too. Nothing scopes this overlay
    // (no focusGroup, no trap) and focus search is purely geometric - it knows
    // nothing about the veil - so the press landed on a Home or Settings tile
    // composed UNDERNEATH, and the kid could then drive the covered screen
    // blind to the profile picker, switch profiles, and so unlock the very
    // profile the veil exists to hold. The preview handler runs before every
    // other node on the path, including the field's own, so the move can no
    // longer happen at all. Focus stays where the overlay put it (the field, or
    // the lock root) until the lock ends.
    val isVeilDirectionKey: (Key) -> Boolean = { key ->
        key == Key.DirectionUp || key == Key.DirectionDown ||
            key == Key.DirectionLeft || key == Key.DirectionRight
    }
    // The parameter type is named in full: this file also imports
    // android.view.KeyEvent for the platform handlers, and an inferred
    // parameter binds to that one.
    val veilKeys = Modifier.onPreviewKeyEvent { event: ComposeKeyEvent ->
        event.type == KeyEventType.KeyDown && isVeilDirectionKey(event.key)
    }
    LaunchedEffect(lockState.locked, hasPinField) {
        // Verified retry: `requestFocus()` returns false for a node that has not
        // been laid out yet, and this effect can run before the overlay's first
        // layout pass.
        landFocusOn(if (hasPinField) pinField else lockRoot)
    }

    // Back must not walk out from under the veil either (the screen underneath
    // would pop to Home). The only ways out are the PIN or the lock expiring.
    BackHandler(enabled = true) { }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .screensaverShellActivity()
            .background(KBVoid.copy(alpha = 0.97f))
            // The trap: see [veilKeys]. Outer-most on the chain, so its preview
            // pass is the first thing a D-pad press meets.
            .then(veilKeys)
            // Focus lands here when the profile has no PIN (nothing else in the
            // overlay can take it), and the key handler swallows whatever the
            // focused child did not consume, so nothing behind the veil can be
            // driven. The tap handler does the same for touch, which used to
            // pass through the non-consuming Box. Directional keys never reach
            // here: they are swallowed in the preview phase above, which is what
            // actually keeps focus inside the veil.
            //
            // M11 (audit): a locked kids profile with NO pin used to have no way
            // out at all - Back is swallowed, everything is covered, and the
            // only exits were the PIN override or the window expiring. Kenny's
            // call (2026-10-18) was one app-level PARENT PIN, set once and asked
            // only here, so a lock on a PIN-less profile now has a door a kid
            // cannot open (see KidsTimeGuard.setParentPin and overrideForSession)
            // while profile switching stays PIN-free for daily use. A profile
            // with neither credential is still deliberately without an exit -
            // any escape hatch for a profile with no credential is a bypass a kid
            // can use - and the editor now refuses to create that state (see the
            // save gate in ProfileEditScreen).
            .focusRequester(lockRoot)
            .focusable()
            .onFocusChanged { state ->
                lockRootFocused = state.isFocused
                // With a PIN on screen the field is the only place input can
                // go; the root must not become a dead end a D-pad press can
                // fall into (it would then swallow the digits).
                if (state.isFocused && hasPinField) {
                    runCatching { pinField.requestFocus() }
                }
            }
            .onKeyEvent { lockRootFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { }
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .kbPillPanel(
                    com.kennyb1201.kbstream.ui.theme.KBShapeDialog
                )
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = when (lockState.reason) {
                    com.kennyb1201.kbstream.data.sync.KidsTimeGuard.LockState.Reason.BEDTIME ->
                        stringResource(R.string.app_time_for_bed)
                    com.kennyb1201.kbstream.data.sync.KidsTimeGuard.LockState.Reason.CLOCK ->
                        stringResource(R.string.app_clock_changed)
                    com.kennyb1201.kbstream.data.sync.KidsTimeGuard.LockState.Reason.UNKNOWN ->
                        "LOCKED"
                    else -> "WATCH TIME IS DONE"
                },
                color = KBAccentText,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = when (lockState.reason) {
                    com.kennyb1201.kbstream.data.sync.KidsTimeGuard.LockState.Reason.BEDTIME ->
                        stringResource(
                            R.string.app_is_resting_until_4_00_am,
                            lockState.profileName ?: stringResource(R.string.app_this_profile)
                        )
                    // M3: the device clock moved without time passing, so the
                    // limits cannot be trusted; the lock holds until it is put
                    // back (and lifts with the next day).
                    com.kennyb1201.kbstream.data.sync.KidsTimeGuard.LockState.Reason.CLOCK ->
                        "${lockState.profileName ?: "This profile"} is locked while " +
                            "this device's clock has been changed. Put the time back " +
                            "to use it."
                    // m13: the guard failed closed rather than leaving the
                    // profile open, so the copy must not claim a limit was hit.
                    com.kennyb1201.kbstream.data.sync.KidsTimeGuard.LockState.Reason.UNKNOWN ->
                        "${lockState.profileName ?: "This profile"} is locked while " +
                            "its time limit is checked. Ask a parent to open Settings."
                    else ->
                        "${lockState.profileName ?: "This profile"} used its " +
                            "${lockState.dailyLimitMinutes} min today. Come back tomorrow!"
                },
                color = KBTextLo,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 10.dp)
            )

            if (profile != null && hasPinField) {
                Text(
                    text = stringResource(R.string.app_parent_pin_to_unlock),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 26.dp)
                )
                KBTextField(
                    value = pin,
                    onValueChange = {
                        pin = it.filter(Char::isDigit).take(4)
                        pinError = false
                    },
                    placeholder = "••••",
                    focusRequester = pinField,
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                    visualTransformation =
                        androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keepFocusOnDone = true,
                    // The time-lock veil focuses this field by itself. Opening
                    // the Fire TV leanback keyboard on that focus blocked Main
                    // in InputMethodManager and ANR'd the app (ANDROID-3B); OK
                    // starts editing instead.
                    openKeyboardOnFocus = false
                )
                if (pinError) {
                    Text(
                        text = stringResource(R.string.trakt_wrong_pin),
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.app_a_parent_can_remove_the_limit_in),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 26.dp)
                )
            }
        }
    }
}

@Composable
private fun UpdateAvailablePopup(isPlaying: Boolean) {
    val context = LocalContext.current
    val updateState by AppUpdater.state.collectAsStateWithLifecycle()

    // Never interrupt playback (movies, series, IPTV catch-up all run through
    // the fullscreen player activity). While something plays the popup stays
    // down - and for 10s after playback ends, so backing out of a video
    // doesn't land you face-first in an update dialog either.
    var everPlayed by remember { mutableStateOf(false) }
    var suppressForPlayback by remember { mutableStateOf(false) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            everPlayed = true
            suppressForPlayback = true
        } else if (everPlayed) {
            @Suppress("OPT_IN_USAGE")
            delay(10_000)
            suppressForPlayback = false
        }
    }

    // Fire the launch check once per composition entry (state stays Idle when
    // Application.onCreate's 12h throttle skipped - a new process still gets
    // one check, so reopening the app surfaces fresh releases).
    LaunchedEffect(Unit) {
        AppUpdater.checkOnLaunch(context)
    }

    // "Later" hides the dialog immediately and (via prefs) for this specific
    // version, so it doesn't re-nag on every launch. A NEW versionCode (a
    // release published while the app is open, or a late-landing check)
    // re-arms the popup.
    val available = updateState as? AppUpdater.UpdateState.Available
    var hidden by remember { mutableStateOf(false) }
    LaunchedEffect(available?.versionCode) {
        if (available != null) {
            hidden = !AppUpdater.isPopupEligible(context)
        }
    }

    // Once the user has said yes, every later phase has to keep reporting: the
    // download percentage and the installer handoff are the only answer to
    // "is it doing anything?", and an install that lands is announced on the
    // launch AFTER it (AppUpdater.confirmInstallOnLaunch), so this dialog is
    // often the first thing the relaunched app draws. The dismiss gate and the
    // playback guard exist to soften an *uninvited* offer, so neither applies
    // past the tap.
    var installStarted by remember { mutableStateOf(false) }
    LaunchedEffect(updateState) {
        when (updateState) {
            is AppUpdater.UpdateState.Downloading,
            is AppUpdater.UpdateState.ReadyToInstall -> installStarted = true
            else -> Unit
        }
    }

    val downloading = updateState as? AppUpdater.UpdateState.Downloading
    val installing = updateState as? AppUpdater.UpdateState.ReadyToInstall
    val failed = updateState as? AppUpdater.UpdateState.Failed
    // A failure only reaches the viewer when it is one they caused: a
    // launch-time check that cannot reach GitHub is reported in Settings, in
    // the row it belongs to. Throwing a dialog at someone who pressed nothing
    // is what this filter is for. The old Installed phase is gone: Settings
    // still reads UpdateState.Updated for its "Updated to …" copy; the system
    // installer screen is the announcement and the pending-install marker
    // (confirmInstallOnLaunch) is the record.
    val phase = when {
        downloading != null -> UpdatePhase.Downloading
        installing != null -> UpdatePhase.Installing
        installStarted && failed != null -> UpdatePhase.Failed
        available != null && !hidden && !suppressForPlayback -> UpdatePhase.Offer
        else -> null
    } ?: return

    // Priority 4: this dialog waits behind the sync dialogs and setup approval.
    // While queued it draws nothing and consumes nothing; dismissal of a higher
    // dialog frees the slot in the same launch.
    if (!com.kennyb1201.kbstream.ui.sync.LaunchDialogAdmission(
            com.kennyb1201.kbstream.ui.sync.LaunchDialogGate.Request.UPDATE_OFFER
        )
    ) return
    // A phone draws this dialog with a finger, a television with a D-pad. The
    // report this branch answers: INSTALL/LATER could not be TAPPED (they were
    // built from the TV card, whose clicks are focus-driven) and Back did
    // nothing (`onDismissRequest = { }` swallowed it), so the popup was a dead
    // end that also re-armed on the next launch. TV keeps every bit of the old
    // behaviour, including the barrier.
    val mobile = !FormFactor.isTv

    // Back and a scrim tap mean "not now", never "abandon a download". Each
    // phase answers with the button it already has, so a dismissal can never
    // do something the UI does not offer:
    //  - Offer: exactly LATER, i.e. a per-version dismissal that survives a
    //    relaunch (the reason force-stopping did not help before was that the
    //    offer was never dismissed, only escaped from).
    //  - Failed: acknowledge(), the CLOSE action.
    //  - Downloading / Installing: a no-op - the download must not be
    //    orphaned, and Installing still has its HIDE button.
    // On TV the dialog stays a barrier: its buttons work and Back does nothing.
    val onDismiss: () -> Unit = if (mobile) {
        {
            when (phase) {
                UpdatePhase.Offer -> available?.let { offer ->
                    hidden = true
                    AppUpdater.dismissPopup(context, offer)
                }
                UpdatePhase.Failed -> AppUpdater.acknowledge()
                UpdatePhase.Downloading, UpdatePhase.Installing -> Unit
            }
        }
    } else {
        {}
    }

    Dialog(onDismissRequest = onDismiss) {
        ScreensaverShellHold()
        Column(
            modifier = Modifier
                .screensaverShellActivity()
                // A portrait phone is narrower than the television panel, so the
                // 560dp is a CAP here rather than a width. `widthIn` comes first
                // on purpose: `fillMaxWidth` would otherwise claim the screen's
                // full width and the cap could never bite. The 16dp is the outer
                // gutter, so it sits before the background.
                .then(
                    if (mobile) {
                        Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    } else {
                        Modifier.width(560.dp)
                    }
                )
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            when (phase) {
                UpdatePhase.Offer -> available?.let { offer ->
                    UpdateDialogTitle(stringResource(R.string.update_title_available))
                    KBBadgePill(
                        text = stringResource(
                            R.string.app_version_build,
                            offer.versionName,
                            offer.versionCode
                        ),
                        dotColor = KBAccent,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    UpdateDialogBody(
                        stringResource(
                            R.string.update_body_offer,
                            offer.versionName,
                            offer.versionCode
                        )
                    )
                    // Audit F6: the release notes are already downloaded with
                    // the offer and shown in Settings/About - this is the
                    // moment the viewer decides, and it was the one place they
                    // were missing. Three lines, the same clamp the update row
                    // uses, so a long changelog cannot push the buttons off a
                    // phone screen.
                    UpdateDialogNotes(offer.notes)
                    // F2a: the two plates split the dialog width evenly rather
                    // than each sizing to its own label. Sizing to content made
                    // the row ask for more width than a narrow phone dialog has,
                    // and the surplus came out of the labels - LATER broke after
                    // "Late". Equal weights mean neither button can squeeze the
                    // other.
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp)
                    ) {
                        DialogPlate(
                            mobile = mobile,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                // No dismissPopup here: if the download/install
                                // fails the popup must re-offer this version on
                                // the next launch.
                                //
                                // And no `hidden = true` either (spec
                                // 2026-12-08, the launch popup): hiding before
                                // the outcome is known is how a first press that
                                // resolved instantly - the data saver refusing, a
                                // staged file being handed over, a commit that
                                // threw - made the dialog vanish with nothing
                                // shown, which is the field report's "nothing
                                // happens, select update again". The phase takes
                                // over from here: Downloading, Installing, or
                                // Failed with TRY AGAIN. installStarted is set
                                // synchronously (not by the LaunchedEffect) so a
                                // failure in the same frame is still drawn.
                                installStarted = true
                                AppUpdater.downloadAndInstall(context, offer)
                            }
                        ) {
                            UpdateDialogButton(stringResource(R.string.update_button_install_now), KBAccentText, bold = true)
                        }
                        DialogPlate(
                            mobile = mobile,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                hidden = true
                                AppUpdater.dismissPopup(context, offer)
                            }
                        ) {
                            UpdateDialogButton(stringResource(R.string.update_button_later), KBTextHi)
                        }
                    }
                    UpdateDialogFootnote(
                        stringResource(R.string.update_footnote_offer)
                    )
                }

                UpdatePhase.Downloading -> downloading?.let { s ->
                    UpdateDialogTitle(stringResource(R.string.update_title_downloading))
                    UpdateDialogBody(
                        stringResource(
                            R.string.update_body_downloading,
                            s.versionName,
                            s.versionCode,
                            s.percent
                        )
                    )
                    UpdateProgressBar(s.percent / 100f)
                    Text(
                        text = updateBytesLabel(s),
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    UpdateDialogFootnote(
                        stringResource(R.string.update_footnote_downloading)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                    ) {
                        DialogPlate(
                            mobile = mobile,
                            modifier = Modifier.weight(1f),
                            onClick = { AppUpdater.cancelDownload(context) }
                        ) {
                            UpdateDialogButton(stringResource(R.string.action_cancel), KBTextHi)
                        }
                    }
                }

                UpdatePhase.Installing -> installing?.let { s ->
                    // A file the background fetched and left for the viewer is
                    // NOT installing. The 2026-12-08 field report is exactly
                    // this screen: it announced "INSTALLING UPDATE" for a
                    // staged APK that was waiting out the idle gate, its only
                    // action was HIDE, and the prompt the viewer was waiting
                    // for could not arrive until they selected update again.
                    // The waiting state therefore says so and offers the press
                    // that installs it.
                    if (s.waitingForIdle) {
                        UpdateDialogTitle(stringResource(R.string.update_title_ready))
                        UpdateDialogBody(
                            stringResource(
                                R.string.update_body_ready,
                                s.versionName,
                                s.versionCode
                            )
                        )
                    } else {
                        UpdateDialogTitle(stringResource(R.string.update_title_installing))
                        UpdateDialogBody(
                            stringResource(
                                R.string.update_body_installing,
                                s.versionName,
                                s.versionCode
                            )
                        )
                        UpdateProgressBar(1f)
                    }
                    UpdateDialogFootnote(
                        stringResource(R.string.update_footnote_installing)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 18.dp)
                    ) {
                        if (s.waitingForIdle) {
                            DialogPlate(mobile = mobile, onClick = {
                                // The manual press: installs now, cancels the
                                // queued idle attempt, and leaves the dialog on
                                // INSTALLING until Android's prompt opens.
                                if (!AppUpdater.installStagedNow(context)) {
                                    AppUpdater.installApk(context, s.apkFile)
                                }
                            }) {
                                UpdateDialogButton(stringResource(R.string.update_button_install_now), KBAccentText, bold = true)
                            }
                        }
                        DialogPlate(mobile = mobile, onClick = { AppUpdater.acknowledge() }) {
                            UpdateDialogButton(stringResource(R.string.update_button_hide), KBTextHi)
                        }
                    }
                }

                UpdatePhase.Failed -> failed?.let { s ->
                    UpdateDialogTitle(stringResource(R.string.update_title_failed))
                    UpdateDialogBody(s.message)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 18.dp)
                    ) {
                        DialogPlate(mobile = mobile, onClick = {
                            // Un-hide first: the dismissed flag is keyed to a
                            // versionCode that has not changed, so the retry's
                            // fresh offer would otherwise stay hidden.
                            hidden = false
                            AppUpdater.acknowledge()
                            AppUpdater.checkForUpdate(context)
                        }) {
                            UpdateDialogButton(stringResource(R.string.action_try_again), KBAccentText, bold = true)
                        }
                        DialogPlate(mobile = mobile, onClick = { AppUpdater.acknowledge() }) {
                            UpdateDialogButton(stringResource(R.string.action_close), KBTextHi)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The Play build's "update ready" prompt (spec 2026-11-25).
 *
 * Play's flexible flow downloads in the background while the viewer keeps using
 * the app. When the download finishes, the update is theirs to install - and
 * until this prompt existed, the app handed it straight to Play from inside the
 * install callback, so the restart happened without being asked for and, in the
 * field, without bringing the app back: the viewer was left on the launcher.
 *
 * So this is the one door to
 * [com.kennyb1201.kbstream.data.update.PlayUpdater.completeUpdate], drawn by the shell
 * rather than by a Settings row (the row is only reached by someone who was
 * already in Settings). Open installs and restarts; Close, Back and a scrim tap
 * all just hide it, because the download must never be thrown away - the state
 * stays ready, the next launch re-adopts it, and the About row reopens it.
 *
 * Phone-only, like the updater:
 * [com.kennyb1201.kbstream.data.update.PlayUpdater.isEnabled] is false on TV and in a
 * debug build, so a build that cannot complete an update never shows it.
 */
@Composable
private fun PlayUpdatePrompt() {
    if (!com.kennyb1201.kbstream.data.update.PlayUpdater.isEnabled()) return

    val state by
        com.kennyb1201.kbstream.data.update.PlayUpdater.state.collectAsStateWithLifecycle()
    val promptOpen by
        com.kennyb1201.kbstream.data.update.PlayUpdater.promptOpen.collectAsStateWithLifecycle()
    val ready = state as? com.kennyb1201.kbstream.data.update.PlayUpdater.UpdateState.ReadyToInstall

    // A prompt with nothing downloaded behind it has no Open to offer: the state
    // can move on (a failure, a retry) while it is up. Close it instead of
    // drawing it empty.
    if (promptOpen && ready == null) {
        LaunchedEffect(Unit) {
            com.kennyb1201.kbstream.data.update.PlayUpdater.dismissPrompt()
        }
        return
    }
    if (!promptOpen || ready == null) return

    Dialog(
        onDismissRequest = {
            // Close, Back and the scrim are the same act: hide the prompt, keep
            // the downloaded build.
            com.kennyb1201.kbstream.data.update.PlayUpdater.dismissPrompt()
        }
    ) {
        ScreensaverShellHold()
        Column(
            modifier = Modifier
                .screensaverShellActivity()
                // Same 560dp cap and 16dp outer gutter as the sideloaded update
                // dialog, so the two prompts are one shape on a phone.
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            UpdateDialogTitle(
                if (ready.versionCode > 0) {
                    stringResource(R.string.update_play_title_build, ready.versionCode)
                } else {
                    stringResource(R.string.update_title_ready)
                }
            )
            if (ready.versionCode > 0) {
                KBBadgePill(
                    text = stringResource(
                        R.string.app_build_number,
                        ready.versionCode
                    ),
                    dotColor = KBAccent,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            UpdateDialogBody(stringResource(R.string.update_play_body))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp)
            ) {
                DialogPlate(
                    mobile = true,
                    modifier = Modifier.weight(1f),
                    onClick = { com.kennyb1201.kbstream.data.update.PlayUpdater.completeUpdate() }
                ) {
                    UpdateDialogButton(stringResource(R.string.update_button_open), KBAccentText, bold = true)
                }
                DialogPlate(
                    mobile = true,
                    modifier = Modifier.weight(1f),
                    onClick = { com.kennyb1201.kbstream.data.update.PlayUpdater.dismissPrompt() }
                ) {
                    UpdateDialogButton(stringResource(R.string.action_close), KBTextHi)
                }
            }
            UpdateDialogFootnote(stringResource(R.string.update_play_footnote))
        }
    }
}

/**
 * The destination a Home Browse tile opens.
 *
 * Deliberately one function for both callers: the Search screen's browse
 * browser routes its own chips through the equivalent `when` (see
 * SearchViewModel.onBrowseEntryClicked), and a mirrored chip has to land on
 * the same screen or the whole point of the shelf - reaching the browser's
 * doors without walking the browser - is lost to a copy that drifts.
 *
 * Return is Home, since that is where the tile was pressed. A category with no
 * screen of its own yields null and the press does nothing, rather than
 * navigating somewhere arbitrary.
 */
private fun browseShortcutScreen(
    shortcut: com.kennyb1201.kbstream.data.kb.BrowseHomeShortcut
): Screen? = when (shortcut.categoryKey) {
    "genres" -> Screen.Tag(
        canonicalGenreId(shortcut.id),
        shortcut.name,
        false,
        Screen.Home
    )
    "keywords" -> Screen.Tag(shortcut.id, shortcut.name, true, Screen.Home)
    // Services carry their watch-provider id so their screen runs movies +
    // series rails; a plain network entry has none, so it runs the network
    // page. isNetwork follows the id space, as it does in Browse.
    "services" -> Screen.Studio(
        shortcut.id,
        shortcut.name,
        !shortcut.networkIsCompany,
        shortcut.providerId,
        shortcut.networkOrCompanyId,
        shortcut.networkIsCompany,
        shortcut.originalsCompanyId,
        Screen.Home
    )
    "studios" -> Screen.Studio(
        shortcut.id,
        shortcut.name,
        false,
        null,
        null,
        false,
        null,
        Screen.Home
    )
    "collections" -> Screen.Collection(shortcut.id, shortcut.name, Screen.Home)
    "decades" -> Screen.Decade(shortcut.id, shortcut.name, Screen.Home)
    else -> null
}

/** One-time pill rationale before the phone's system notification prompt. */
@Composable
private fun NotificationRationaleDialog(
    onAllow: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            KBBadgePill(text = stringResource(R.string.app_notifications), dotColor = KBAccent)
            Text(
                text = stringResource(R.string.app_new_episodes_and_reminders),
                color = KBTextHi,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 10.dp)
            )
            Text(
                text = stringResource(R.string.app_kbstream_can_tell_you_when_a_new),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp)
            ) {
                KBCard(
                    onClick = onDismiss,
                    shape = KBShapePill,
                    modifier = Modifier.weight(1f)
                ) {
                    UpdateDialogButton("NOT NOW", KBTextHi)
                }
                KBCard(
                    onClick = onAllow,
                    shape = KBShapePill,
                    modifier = Modifier.weight(1f)
                ) {
                    UpdateDialogButton("ALLOW", KBAccentText, bold = true)
                }
            }
        }
    }
}

/** Which face the update dialog is showing. */
private enum class UpdatePhase { Offer, Downloading, Installing, Failed }

@Composable
private fun UpdateDialogTitle(text: String) {
    Text(
        text = text,
        color = KBAccentText,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun UpdateDialogBody(text: String) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun UpdateDialogFootnote(text: String) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(top = 14.dp)
    )
}

/**
 * The release notes, cut down to what fits above a pair of buttons (audit F6).
 *
 * Empty notes render nothing at all rather than an empty box: a release with
 * no body is a normal release, and the dialog keeps its old shape for one.
 */
@Composable
private fun UpdateDialogNotes(notes: String) {
    val preview = notes.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(3)
        .joinToString("\n")
    if (preview.isBlank()) return
    Text(
        text = preview,
        // Full-strength KBTextLo (6.1:1) rather than an alpha-dimmed one: these
        // are actual sentences to read on a 10-foot screen, not a fill or a
        // border (audit F9).
        color = KBTextLo,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .background(KBSurfaceRaised.copy(alpha = 0.82f), KBShapeRow)
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    )
}

/**
 * One button plate in the app's two shared dialogs (the update prompt and the
 * exit prompt).
 *
 * Both dialogs are shared code, so their buttons used to be the TV [KBCard] on
 * every device: a focus surface that takes Select/Enter from a remote and
 * nothing at all from a finger, which is why INSTALL, LATER, STAY and EXIT could
 * not be tapped on a phone. Mobile gets [TouchKBCard] - same plate, same labels,
 * same clicks - and a television keeps exactly what it had.
 */
@Composable
private fun DialogPlate(
    mobile: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    if (mobile) {
        TouchKBCard(onClick = onClick, modifier = modifier, shape = KBShapePill) { content() }
    } else {
        KBCard(onClick = onClick, modifier = modifier, shape = KBShapePill) { content() }
    }
}

@Composable
private fun UpdateDialogButton(text: String, color: Color, bold: Boolean = false) {
    // F1a: one line, always. Both plates' labels come through here, so this is
    // the single guard for INSTALL NOW and LATER alike. No ellipsis (F1b): the
    // labels are short and the plates are weighted (F2a), so the wrap this
    // fixes was the row sizing to content, not a label too long to fit.
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (bold) FontWeight.Bold else null,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

/**
 * Download progress bar. Hand-rolled rather than Material's: a download is the
 * only countable operation the app shows, and the bar has to take the TV
 * theme's own accent and surface instead of a phone-shaped component's.
 */
@Composable
private fun UpdateProgressBar(fraction: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .height(6.dp)
            .background(KBSurfaceRaised, KBShapePill)
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceAtMost(1f))
                    .fillMaxHeight()
                    .background(KBAccent, KBShapePill)
            )
        }
    }
}

/**
 * "53.2 MB of 126.4 MB", or just the running total when the server sent no
 * Content-Length and there is no denominator to quote.
 */
private fun updateBytesLabel(s: AppUpdater.UpdateState.Downloading): String =
    if (s.totalBytes > 0) {
        "${updateMb(s.downloadedBytes)} of ${updateMb(s.totalBytes)}"
    } else {
        updateMb(s.downloadedBytes)
    }

private fun updateMb(bytes: Long): String =
    if (bytes >= 1_048_576) "%.1f MB".format(bytes / 1_048_576.0)
    else "${bytes / 1024} KB"

@Composable
private fun ExitConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    // The second shared dialog with the same problem the update prompt had: a
    // TV card is a focus surface, so STAY and EXIT could not be TAPPED on a
    // phone. Back already works here (onDismissRequest is wired), which is why
    // this one was annoying rather than a trap - the fix still belongs with the
    // other one. The panel width gets the same phone treatment: 620dp is a cap
    // on a phone and a fixed width on a television.
    val mobile = !FormFactor.isTv

    Dialog(onDismissRequest = onDismiss) {
        ScreensaverShellHold()
        Column(
            modifier = Modifier
                .screensaverShellActivity()
                .then(
                    if (mobile) {
                        Modifier
                            .widthIn(max = 620.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    } else {
                        Modifier.width(620.dp)
                    }
                )
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            Text(
                text = stringResource(R.string.app_exit_kbstream),
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.app_are_you_sure_you_want_to_exit),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 18.dp)
            ) {
                ExitDialogButton(label = stringResource(R.string.app_stay), mobile = mobile, onClick = onDismiss)
                ExitDialogButton(label = stringResource(R.string.app_exit), mobile = mobile, onClick = onConfirm)
            }
        }
    }
}

@Composable
private fun ExitDialogButton(
    label: String,
    mobile: Boolean,
    onClick: () -> Unit
) {
    DialogPlate(mobile = mobile, onClick = onClick) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
