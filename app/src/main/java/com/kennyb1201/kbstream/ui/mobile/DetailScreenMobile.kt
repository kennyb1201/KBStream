package com.kennyb1201.kbstream.ui.mobile

import com.kennyb1201.kbstream.ui.actor.ActorEntryRole
import com.kennyb1201.kbstream.ui.actor.actorTitleEntryKey

import com.kennyb1201.kbstream.ui.theme.KBHairline
import androidx.compose.foundation.border
import com.kennyb1201.kbstream.ui.components.HalfStarRatingDialog
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.kennyb1201.kbstream.ui.components.showPillToast
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.EpisodeRatingStore
import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.download.DownloadIdentity
import com.kennyb1201.kbstream.data.image.allowBackdropHardware
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.remote.RemoteClientProvider
import com.kennyb1201.kbstream.data.remote.RemotePhase
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.simkl.getKnownSimklStatus
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.trakt.TraktCommentOutcome
import com.kennyb1201.kbstream.data.tvdb.shownEpisode
import com.kennyb1201.kbstream.data.tvdb.shownSeason
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionPart
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbRecommendationItem
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.director
import com.kennyb1201.kbstream.data.tmdb.writers
import com.kennyb1201.kbstream.data.tmdb.TmdbReview
import com.kennyb1201.kbstream.data.tmdb.TrailerPick
import com.kennyb1201.kbstream.data.tmdb.bestLogoPath
import com.kennyb1201.kbstream.data.tmdb.list
import com.kennyb1201.kbstream.data.tmdb.WATCH_PROVIDERS_PHONE_MAX_LOGOS
import com.kennyb1201.kbstream.data.tmdb.WatchProviders
import com.kennyb1201.kbstream.data.tmdb.forKids
import com.kennyb1201.kbstream.data.tmdb.tmdbImage
import com.kennyb1201.kbstream.data.watched.WatchedEpisodeState
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.ui.components.BrandMarkImage
import com.kennyb1201.kbstream.ui.components.heroSharedElement
import com.kennyb1201.kbstream.ui.components.LibraryAdds
import com.kennyb1201.kbstream.ui.components.HideTarget
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.LocalPosterMenuHost
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PlayFromBeginningSelection
import com.kennyb1201.kbstream.ui.components.RatingChipSource
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.WatchedCheckBadge
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.imageOverrideLogoUrl
import com.kennyb1201.kbstream.ui.components.mdbListRatingSources
import com.kennyb1201.kbstream.ui.components.posterBorderModifier
import com.kennyb1201.kbstream.ui.components.mobileRatingSources
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.rememberTasteRating
import com.kennyb1201.kbstream.ui.components.TasteAdds
import com.kennyb1201.kbstream.ui.components.rememberTasteSignal
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchLandscape
import com.kennyb1201.kbstream.ui.components.touch.EpisodeScorePlate
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.MobileDivider
import com.kennyb1201.kbstream.ui.components.touch.KBEpisodeRailCardTouch
import com.kennyb1201.kbstream.ui.components.touch.KBEpisodeRailTouch
import com.kennyb1201.kbstream.ui.components.touch.MobileSectionHeader
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.MobileStatus
import com.kennyb1201.kbstream.ui.components.touch.episodeRuntimeLabel
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.isSeriesType
import com.kennyb1201.kbstream.ui.components.touch.TouchGlobalPosterCard
import com.kennyb1201.kbstream.ui.components.touch.TouchStudioChip
import com.kennyb1201.kbstream.ui.components.touch.TouchPosterCaptions
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.toMenuSemanticsActions
import com.kennyb1201.kbstream.data.history.realResumeSeekMs
import com.kennyb1201.kbstream.ui.detail.mediaOverrideMenuActions
import com.kennyb1201.kbstream.ui.detail.seasonMenuActions
import com.kennyb1201.kbstream.ui.components.KBSkeletonRail
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.touch.rememberTouchPosterSize
import com.kennyb1201.kbstream.ui.components.touch.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyListState
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.components.touch.TouchLinkChip
import com.kennyb1201.kbstream.ui.components.WarmRowAhead
import com.kennyb1201.kbstream.ui.detail.DetailMediaArt
import com.kennyb1201.kbstream.ui.detail.DetailMediaRow
import com.kennyb1201.kbstream.ui.detail.DetailRatingEnrichment
import com.kennyb1201.kbstream.data.reporting.DetailPresenceTrace
import com.kennyb1201.kbstream.data.reporting.ReviewsTrace
import com.kennyb1201.kbstream.ui.detail.DetailHistoryPresence
import com.kennyb1201.kbstream.ui.detail.DetailTabEntryKind
import com.kennyb1201.kbstream.ui.detail.DetailRatingsPhone
import com.kennyb1201.kbstream.ui.detail.DetailTabChain
import com.kennyb1201.kbstream.ui.detail.DetailTabMemory
import com.kennyb1201.kbstream.ui.detail.DetailTab
import com.kennyb1201.kbstream.ui.detail.ratingSeasonColumns
import com.kennyb1201.kbstream.ui.detail.recordDetailRatingsDiagnostics
import com.kennyb1201.kbstream.ui.detail.RatingsSource
import com.kennyb1201.kbstream.ui.detail.ratingsSource
import com.kennyb1201.kbstream.ui.detail.EpisodeOrderSection
import com.kennyb1201.kbstream.ui.detail.TvdbAttributionLine
import com.kennyb1201.kbstream.ui.detail.ReviewDraftMemory
import com.kennyb1201.kbstream.ui.detail.ReviewLanguageRules
import com.kennyb1201.kbstream.ui.detail.ReviewRailRules
import com.kennyb1201.kbstream.ui.detail.ReviewSort
import com.kennyb1201.kbstream.ui.detail.reviewForeignLanguageLabel
import com.kennyb1201.kbstream.ui.detail.cleanReviewText
import com.kennyb1201.kbstream.ui.detail.reviewLanguageIsEnglishFallback
import com.kennyb1201.kbstream.ui.detail.TraktReviewCompose
import com.kennyb1201.kbstream.ui.detail.TraktReviewTile
import com.kennyb1201.kbstream.ui.detail.SeasonPosterArt
import com.kennyb1201.kbstream.ui.detail.rememberSeasonPoster
import com.kennyb1201.kbstream.ui.detail.rememberSeasonPosterResolver
import com.kennyb1201.kbstream.data.youtube.HeroTrailerResumeVerdict
import com.kennyb1201.kbstream.data.youtube.InnerTubeExtractor
import com.kennyb1201.kbstream.data.youtube.PlayableSource
import com.kennyb1201.kbstream.data.youtube.PoTokenTrace
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerLauncher
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerPool
import com.kennyb1201.kbstream.data.youtube.deathKind
import com.kennyb1201.kbstream.data.youtube.googlevideoBytes
import com.kennyb1201.kbstream.data.youtube.googlevideoItag
import com.kennyb1201.kbstream.data.youtube.heroTrailerIdentityRefusal
import com.kennyb1201.kbstream.data.youtube.heroTrailerRetryPlan
import com.kennyb1201.kbstream.data.youtube.signedUrl
import com.kennyb1201.kbstream.ui.detail.DetailTrailerLaunch
import com.kennyb1201.kbstream.ui.detail.formatDisplayDate
import com.kennyb1201.kbstream.ui.detail.WatchProvidersCluster
import com.kennyb1201.kbstream.ui.detail.WatchProvidersPhoneClusterMaxWidth
import com.kennyb1201.kbstream.ui.home.HeroInlineTrailerPlayer
import com.kennyb1201.kbstream.ui.home.HeroTrailerPlayback
import com.kennyb1201.kbstream.ui.home.UNKNOWN_SHOW_NAME
import com.kennyb1201.kbstream.ui.home.upNextDisplayTitleOrNull
import com.kennyb1201.kbstream.ui.detail.DetailViewModel
import com.kennyb1201.kbstream.ui.detail.episodeListingMessageRes
import com.kennyb1201.kbstream.ui.detail.MediaCardItem
import com.kennyb1201.kbstream.ui.detail.MediaTab
import com.kennyb1201.kbstream.ui.detail.StreamsTarget
import com.kennyb1201.kbstream.ui.player.randomAiredEpisode
import com.kennyb1201.kbstream.ui.detail.formatEpisodeAirDate
import com.kennyb1201.kbstream.ui.detail.episodeRowKey
import com.kennyb1201.kbstream.ui.detail.isEpisodeUnavailable
import com.kennyb1201.kbstream.ui.theme.ArtworkTintGradient
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.rememberArtworkTintState
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBLogoPlate
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** This page's log tag (see .editorconfig: no inline literals in Log calls). */
private const val TAG = "DETAIL_HERO"

/**
 * The hero chrome's fade while a trailer plays, in ms.
 *
 * The billboard's content entrance is 450 ms (`BILLBOARD_CONTENT_REVEAL_MS`),
 * and this fade is the same move on a surface that has no entrance to share it
 * with. Kept as this file's own number rather than importing the Home hero's
 * constant, so a change to the billboard's entrance cannot silently retime the
 * Detail page's fade.
 */
private const val HERO_CHROME_FADE_MS = 450

/**
 * Detail, for a finger.
 *
 * The TV screen is a focus-driven page: a hero that the D-pad can reach, media
 * tabs navigated Left/Right, season and episode rows whose focus carries the
 * page. A phone gets the same information in one vertical scroll - backdrop
 * header, meta, the play/trailer calls to action, the overview, a season chip
 * row with the episode list under it, the cast, the reviews, the collection,
 * More Like This, and the Media row - with the same [DetailViewModel], so
 * watched state, resume data and the season loading are the TV screen's, not a
 * second copy.
 *
 * The page is the one the TV page is, not a subset:
 *
 *  - it LOADS the ViewModel itself (`load` with the route's `initialMeta` and
 *    `initialTarget`, which is also what arms the deep-link auto-play);
 *  - the clearlogo ladder is the TV's (TMDB's English mark, else the plain
 *    title - the add-on logo is deliberately not a fallback, see the TV
 *    screen), and the resolved logo and widescreen backdrop are handed up so
 *    the pre-playback cover splash can paint them;
 *  - the Media row offers the same pages ([DetailMediaRow.tabs]) with the same
 *    cards, the same fullscreen still viewer and the same artwork-override
 *    long-press menu;
 *  - reviews and the collection rail are drawn, with a full-screen review read
 *    and the collection part opening its own detail page by IMDb id;
 *  - the long-press menus cover the episode rows, the season chips and the
 *    More Like This / collection posters (watched toggles, previous/season/
 *    whole-series marks, play from beginning, library add, hide);
 *  - spoiler-free mode hides an unstarted episode's name on the row and in its
 *    menu, exactly as it does on TV;
 *  - the title's genres and its TMDB keywords are chips under the calls to
 *    action, and a tap opens that genre's or keyword's Tag page - the two rails
 *    the TV page draws, with the same route they push there.
 *
 * The Play button carries the TV's secondary action as a HOLD: a tap plays the
 * same episode START OVER would start over, and a hold opens the streams
 * picker for it without auto-selecting a source (see [openCurrentStreams]).
 * "Play from Beginning" stays the explicit START OVER button beside it - the
 * one half of the TV menu that a phone should not hide behind a gesture.
 *
 * Play: a movie waits for the verified stream root ([DetailViewModel.awaitStreamRootId])
 * and then opens the streams screen with the saved resume position, exactly the
 * target the TV's movie branch builds. A series plays the episode row's own
 * resolved `streamId` - the id the season listing was built under - instead of
 * re-deriving the file fallback the TV does from its season/episode pair. Taps
 * on any episode row play that episode the same way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreenMobile(
    type: String,
    id: String,
    onNavigateDetail: (String, String) -> Unit,
    onNavigateActor: (Int, ActorEntryRole, String?) -> Unit,
    // A network or production-company chip opens its Studio page: (id, name,
    // isNetwork), the same three arguments the TV page's chips hand over.
    onNavigateStudio: (Int, String, Boolean) -> Unit,
    // (id, name, isKeyword): the tag page lists both media types, so it takes
    // no media type of its own (audit 2026-11-30, B4).
    onNavigateTag: (Int, String, Boolean) -> Unit,
    onNavigateStreams: (
        StreamsTarget,
        String,
        String,
        String?,
        String?,
        String?,
        String?,
        List<TmdbCastMember>
    ) -> Unit,
    initialTarget: StreamsTarget? = null,
    /**
     * The billboard's Play travelled here on the route (spec 2026-11-17, F2):
     * press this page's own Play once it is ready. False for every other way in,
     * so the Details button and an ordinary visit never autoplay.
     */
    autoPlay: Boolean = false,
    initialPoster: String? = null,
    initialBackdrop: String? = null,
    initialClearLogo: String? = null,
    initialOverview: String? = null,
    onClearLogoResolved: (String) -> Unit = {},
    onBackdropResolved: (String) -> Unit = {},
    // The Trakt connect page (spec 2026-11-29, E2/F5): the reviews section's
    // entry point opens it instead of a composer that cannot post.
    onOpenTrakt: () -> Unit = {},
    viewModel: DetailViewModel
) {
    MobileTheme {
        val context = LocalContext.current
        val kbResources = androidx.compose.ui.platform.LocalResources.current
        val scope = rememberCoroutineScope()
        val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
        val today = remember { LocalDate.now() }

        // The page's own load. The TV body's entry effect does this; a phone
        // never composes that body, so without this the screen would sit on its
        // empty state forever. Same arguments, same freshness gate in the
        // ViewModel - and the deep-link flag is what keeps the loading splash
        // up for a Continue Watching open that is about to auto-play.
        // M4 (release-readiness audit, 2026-11-10): the retry the TV page has
        // had since its own dead-end fix, and every sibling phone screen has.
        // A failed load is never "fresh" in the ViewModel - isFreshDetailLoad
        // returns false while `error` is set - so re-running this effect is
        // exactly what closing and re-opening the page does, arguments and all.
        var detailRetryTick by remember(type, id) { mutableIntStateOf(0) }
        val localeTick by com.kennyb1201.kbstream.data.settings.AppLanguage
            .localeArrivals.collectAsStateWithLifecycle()
        LaunchedEffect(type, id, detailRetryTick, localeTick) {
            viewModel.load(
                type = type,
                id = id,
                initialSeason = initialTarget?.season,
                initialMeta = Meta(
                    id = id,
                    type = type,
                    // Never the raw id: a target that could not name itself is
                    // the zombie-card case, and [UNKNOWN_SHOW_NAME] is the
                    // screen's own word for that - not "tmdb:3634822".
                    name = upNextDisplayTitleOrNull(initialTarget?.displayName)
                        ?: UNKNOWN_SHOW_NAME,
                    poster = initialPoster,
                    background = initialBackdrop,
                    logo = initialClearLogo,
                    description = initialOverview
                ).takeIf {
                    !initialPoster.isNullOrBlank() ||
                        !initialBackdrop.isNullOrBlank() ||
                        !initialClearLogo.isNullOrBlank() ||
                        !initialOverview.isNullOrBlank()
                },
                isDeepLinkAutoPlay = initialTarget != null
            )
        }

        val meta by viewModel.meta.collectAsStateWithLifecycle()
        val tmdbDetail by viewModel.tmdbDetail.collectAsStateWithLifecycle()
        val genreChips by viewModel.genreTags.collectAsStateWithLifecycle()
        // TVDB gap-fill / artwork state (spec 2026-12-14, F2/F4). Declared at
        // the top because poster/backdrop/seasons above read them.
        val tvdbArt by viewModel.tvdbArt.collectAsStateWithLifecycle()
        val tvdbSpecials by viewModel.tvdbSpecials.collectAsStateWithLifecycle()
        val tvdbAttribution by viewModel.tvdbAttribution.collectAsStateWithLifecycle()
        // F10/F14: TVDB season posters and score (spec 2026-12-14).
        val tvdbSeasonPosters by viewModel.tvdbSeasonPosters.collectAsStateWithLifecycle()
        val tvdbScore by viewModel.tvdbScore.collectAsStateWithLifecycle()
        val tvdbBingeLabel by viewModel.tvdbBingeLabel.collectAsStateWithLifecycle()
        // Read once here so the LazyColumn's builder observes the change.
        val tvdbBingeText = tvdbBingeLabel
        // The active profile's kids ceiling, or null (spec 2026-11-18, F2): the
        // keyword chips below are dropped while it is set, exactly as on the TV
        // page.
        val kidsCeiling by viewModel.kidsCeiling.collectAsStateWithLifecycle()
        val kidsBlocked by viewModel.kidsBlocked.collectAsStateWithLifecycle()
        val activeProfileKey by viewModel.activeProfileKey.collectAsStateWithLifecycle()
        // PLAY ON TV exists only while a TV is connected (spec 2026-11-16, F2):
        // the button used to render on every title and answer a tap with "connect
        // first", which is a promise the screen had no business making. The same
        // read the Remote screen uses, behind the same client, so the two cannot
        // disagree; a paired TV keeps that socket up now (see the client's
        // keepConnected), so this is not "only while Settings is open".
        val remoteClient = remember { RemoteClientProvider.get(context) }
        val remoteState by remoteClient.stateFlow.collectAsStateWithLifecycle()
        val remoteConnected = remoteState.phase == RemotePhase.CONNECTED

        // AnimeThemes' openings and endings for the Media row's Themes page
        // (spec 2026-11-13), fetched once per Detail open behind the Animation
        // genre gate; the row grows the page when the answer lands.
        val animeThemes by viewModel.animeThemes.collectAsStateWithLifecycle()
        LaunchedEffect(tmdbDetail?.id) { viewModel.loadAnimeThemes() }
        val episodes by viewModel.episodes.collectAsStateWithLifecycle()
        // The scores the TV page draws under its cards (2026-12-06): the
        // fallback for the episodes TMDB left blank, and MyAnimeList's own
        // score where SeriesGraph has it. Both are keyed by season, so a row
        // reads only the season it is in.
        val episodeRatings by viewModel.episodeRatings.collectAsStateWithLifecycle()
        val episodeMalRatings by viewModel.episodeMalRatings.collectAsStateWithLifecycle()
        val ratingsSeasonEpisodes by
            viewModel.ratingsSeasonEpisodes.collectAsStateWithLifecycle()
        val ratingsSeasonLoading by
            viewModel.ratingsSeasonLoading.collectAsStateWithLifecycle()
        val ratingsSeasonFailed by
            viewModel.ratingsSeasonFailed.collectAsStateWithLifecycle()
        val ratingsSeasonLoaded by
            viewModel.ratingsSeasonLoaded.collectAsStateWithLifecycle()
        val historyPresence by viewModel.historyPresence.collectAsStateWithLifecycle()
        // The same episode-still warm the TV page runs (dig four §2a): the phone
        // scrolls this row with a finger, so the stills that arrive a flick early
        // are the difference between tiles appearing and tiles decoding.
        LaunchedEffect(episodes) {
            val aimedIndex = viewModel.targetEpisode.value?.let { target ->
                episodes.indexOfFirst {
                    it.episodeNumber == target.episodeNumber
                }
            } ?: -1
            viewModel.warmEpisodeStills(
                episodes.mapNotNull { episode -> episode.thumbnail },
                // The phone's still is 132x74dp, drawn by a plain AsyncImage with
                // no explicit size - so the warm must use the same drawn size to
                // write the entry that card reads.
                widthDp = 132f,
                heightDp = 74f,
                centerIndex = aimedIndex
            )
        }
        val loadedSeason by viewModel.loadedSeason.collectAsStateWithLifecycle()
        val episodesLoading by viewModel.episodesLoading.collectAsStateWithLifecycle()
        // M3: the phone page never read this flow at all, so a season whose
        // episodes failed to load painted a blank area under the "Episodes"
        // title - the same picture as a season that has none.
        val episodeError by viewModel.episodeError.collectAsStateWithLifecycle()
        val episodeListingState by viewModel.episodeListingState.collectAsStateWithLifecycle()
        val resumeInfo by viewModel.resumeInfo.collectAsStateWithLifecycle()
        val targetEpisode by viewModel.targetEpisode.collectAsStateWithLifecycle()
        val playButtonText by viewModel.playButtonText.collectAsStateWithLifecycle()
        val completedEpisodeIds by
            viewModel.completedEpisodeIds.collectAsStateWithLifecycle()
        val inProgressByStreamId by
            viewModel.inProgressByStreamId.collectAsStateWithLifecycle()
        val watchedEpisodeKeys by
            viewModel.watchedEpisodeKeys.collectAsStateWithLifecycle()
        val simklWatchedEpisodes by
            viewModel.simklWatchedEpisodes.collectAsStateWithLifecycle()
        val simklPageUrl by viewModel.simklPageUrl.collectAsStateWithLifecycle()
        val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
        val animeIdentity by viewModel.animeIdentity.collectAsStateWithLifecycle()

        // Whether this title is already on this phone, for the profile on
        // screen (spec §4.4). Declared HERE, at the top, because it is read by
        // the calls-to-action block far below a couple of early returns - and a
        // state subscription after a conditional return is a call that exists on
        // some frames and not others. Display only: the phone's download ACTION
        // lives on the streams picker's long-press menu.
        val downloads = rememberDownloadRecords()
        val partialWatchedKeys by
            viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
        val resolvedPosterIds by
            viewModel.resolvedPosterIds.collectAsStateWithLifecycle()
        val collection by viewModel.collection.collectAsStateWithLifecycle()
        val watchProviders by viewModel.watchProviders.collectAsStateWithLifecycle()
        val mdbListRatings by viewModel.mdbListRatings.collectAsStateWithLifecycle()
        // OMDB's awards text, the same flow the TV page reads. It is display-only
        // and arrives after the detail (a separate lookup), so it is a key of the
        // facts block rather than something the block waits for.
        val awards by viewModel.awards.collectAsStateWithLifecycle()
        val allReviews by viewModel.allReviews.collectAsStateWithLifecycle()
        val reviewSort by viewModel.reviewSort.collectAsStateWithLifecycle()
        val reviewVisibleLimit by viewModel.reviewVisibleLimit.collectAsStateWithLifecycle()
        val reviewTotalCount by viewModel.reviewTotalCount.collectAsStateWithLifecycle()
        val reviewFilteredCount by viewModel.reviewFilteredCount.collectAsStateWithLifecycle()
        val reviewListPublished by viewModel.reviewListPublished.collectAsStateWithLifecycle()
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            viewModel.refreshReviewLanguageFence()
        }
        LaunchedEffect(localeTick) {
            viewModel.refreshReviewLanguageFence()
        }
        val tmdbReviewLeg by viewModel.tmdbReviewLeg.collectAsStateWithLifecycle()
        val traktReviewLeg by viewModel.traktReviewLeg.collectAsStateWithLifecycle()
        // The rail, on its own flow (perf spec 2026-11-22, item 7a) - see the TV
        // screen; the fallback keeps a cached detail's own list drawable.
        val recommendationsFlow by viewModel.recommendations.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val error by viewModel.error.collectAsStateWithLifecycle()

        // Spoiler-free is a synced pref, so it is re-read on the sync revision
        // as well as the profile: a toggle made on another device lands here.
        val syncRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
        val spoilerFreeEnabled = remember(context, syncRevision) {
            AppPreferences.getSpoilerFree(context)
        }

        // The artwork the viewer chose for this title (the Media row's
        // long-press menu writes these; the detail hero reads them).
        val overridePaths = rememberImageOverridePaths()
        val overrideTmdbId = tmdbDetail?.id ?: ImageOverrides.tmdbIdOf(id)

        // The same type the TV page normalizes to before any branch reads it:
        // anime catalogs emit their own spellings, and "anime.movie" is a
        // movie, not a series.
        val normalizedType = when (type.lowercase()) {
            "tv", "show" -> "series"
            "anime", "anime.series" -> "series"
            "anime.movie" -> "movie"
            else -> type.lowercase()
        }

        // The screen's name, through the same gate the cards use: a raw
        // internal id ("tmdb:3634822", "tt1234567") is not a title, so each
        // rung is rejected if it is id-like. With every rung unusable the
        // screen says [UNKNOWN_SHOW_NAME]; it never prints the id, and it never
        // goes blank either (the blank name is what the Library row keyed on).
        val displayName = listOf(
            meta?.name,
            tmdbDetail?.title,
            tmdbDetail?.name,
            initialTarget?.displayName
        ).firstNotNullOfOrNull { upNextDisplayTitleOrNull(it) }
            ?: UNKNOWN_SHOW_NAME
        val posterUrl = meta?.poster
            ?: tmdbDetail?.posterPath?.let { TmdbRepository.POSTER_BASE + it }
            ?: initialPoster
            // F4: TVDB poster is the LAST rung only after TMDB and Fanart miss.
            ?: tvdbArt?.poster?.takeIf { it.isNotBlank() }
        // The title's own Library row. Before this the page had no way to save
        // the title it is about - the Add to Library rows lived only on OTHER
        // titles' poster menus - so saving the thing being read meant going
        // back to a poster that offered it. Same target shape those menus
        // build, so it reaches the trackers with the id pair they key on.
        val libraryTarget = remember(normalizedType, id, tmdbDetail?.id, displayName, posterUrl) {
            LibraryAddTarget(
                mediaType = normalizedType,
                imdbId = id.takeIf { it.startsWith("tt") },
                tmdbId = tmdbDetail?.id,
                title = displayName.ifBlank { "Untitled" },
                posterUrl = posterUrl
            )
        }
        // The Library toggle in the calls to action: "+" saves this title,
        // "−" takes it back off, and a long press raises the same sheet every
        // poster does (Add to Library / Add to list…).
        //
        // The mark is painted from the STORE, never from what the last press
        // asked for: [LibraryAdds.revision] ticks when an add or a removal has
        // actually finished, so an add made from that sheet - or from the
        // picker behind it - flips the button without leaving the page.
        var inLibrary by remember(type, id) { mutableStateOf(false) }
        var libraryMenu by remember { mutableStateOf(false) }
        LaunchedEffect(libraryTarget, LibraryAdds.revision) {
            inLibrary = LibraryAdds.inMyList(context, libraryTarget)
        }
        var simklKnownStatus by remember(libraryMenu, id) { mutableStateOf<String?>(null) }
        LaunchedEffect(libraryMenu, id, tmdbDetail?.id) {
            simklKnownStatus = if (
                libraryMenu &&
                com.kennyb1201.kbstream.data.library.LibraryMirror.simklConnected(context)
            ) {
                runCatchingCancellable {
                    viewModel.simklRepository.getKnownSimklStatus(
                        mediaType = normalizedType,
                        imdbId = libraryTarget.imdbId,
                        tmdbId = libraryTarget.tmdbId,
                        simklId = null
                    )
                }.getOrNull()
            } else {
                null
            }
        }

        // Taste, the pair of thumbs under this row (the row itself is full at
        // phone width). The identity is the same id pair the store keys on
        // everywhere else - the TMDB id plus the resolved IMDB one - so a thumb
        // here and a thumb on the title's poster in a rail are ONE signal. The
        // year rides along for the name fallback between the two namespaces.
        val tasteYear: Int? = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
            ?.take(4)
            ?.toIntOrNull()
        val tasteIds = remember(type, id, tmdbDetail?.id) {
            listOf(
                id.takeIf { it.startsWith("tt") },
                tmdbDetail?.id?.let { "tmdb:$it" }
            )
        }
        // Painted from the store, never from the last press (see
        // rememberTasteSignal).
        val tasteSignal = rememberTasteSignal(
            mediaType = normalizedType,
            title = libraryTarget.title,
            year = tasteYear,
            ids = tasteIds
        )
        // The number, repainted with the thumbs from the same store.
        val tasteRating = rememberTasteRating(
            mediaType = normalizedType,
            title = libraryTarget.title,
            year = tasteYear,
            ids = tasteIds
        )
        var ratingDialog by remember { mutableStateOf(false) }
        val detailResources = androidx.compose.ui.platform.LocalResources.current
        // Same action as the TV row and the poster menus' rows, on the same one
        // write path (TasteAdds: local signal first, BingeCat favorites leg
        // beside it), reported through this surface's channel: a toast, because
        // the phone has no app-wide feedback banner.
        fun pressTaste(signal: String) {
            // H1: off-main press; feedback lands when the write does.
            TasteAdds.press(
                context = context,
                mediaType = normalizedType,
                title = libraryTarget.title,
                posterUrl = posterUrl,
                year = tasteYear,
                ids = tasteIds,
                signal = signal,
                isAnime = viewModel.knownAnimeTitle()
            ) { result ->
                showPillToast(
                    context,
                    when {
                        !result.stored -> detailResources.getString(R.string.detail_rating_save_failed)
                        result.next == null -> detailResources.getString(R.string.detail_rating_removed)
                        result.next == TasteSignals.LIKE -> detailResources.getString(R.string.rating_caption_liked)
                        else -> detailResources.getString(R.string.rating_caption_disliked)
                    }
                )
            }
        }
        // The rating's writers, reported the same way (a toast, no name).
        fun pressRating(number: Int) {
            ratingDialog = false
            TasteSignals.setRatingAsync(
                context = context,
                mediaType = normalizedType,
                title = libraryTarget.title,
                posterUrl = posterUrl,
                year = tasteYear,
                ids = tasteIds,
                rating = number,
                isAnime = viewModel.knownAnimeTitle()
            ) { stored ->
                showPillToast(
                    context,
                    if (stored) {
                        detailResources.getString(
                            R.string.detail_rating_rated,
                            EpisodeRatingStore.formatRating(number.toDouble())
                        )
                    } else {
                        detailResources.getString(R.string.detail_rating_save_failed)
                    }
                )
            }
        }

        fun removeTaste() {
            ratingDialog = false
            TasteSignals.clearSignalAsync(
                context = context,
                mediaType = normalizedType,
                title = libraryTarget.title,
                year = tasteYear,
                ids = tasteIds
            ) { cleared ->
                showPillToast(
                    context,
                    if (cleared) {
                        detailResources.getString(R.string.detail_rating_removed)
                    } else {
                        detailResources.getString(R.string.detail_rating_save_failed)
                    }
                )
            }
        }
        // The TV's ladder, not "the add-on's logo, else the title": TMDB's
        // English clearlogo or nothing (the add-on `logo` is a bare URL with no
        // language, so a localized catalog's wordmark could reach this header
        // and the splash it feeds).
        // The same fanart step the TV page takes (F4): reached ONLY when TMDB
        // has no wordmark, so no logo is ever re-ranked or swapped.
        var fanartLogoUrl by remember { mutableStateOf<String?>(null) }
        val tmdbLogoUrl = remember(tmdbDetail?.id, tmdbDetail?.images, localeTick) {
            tmdbImage(tmdbDetail?.bestLogoPath(), "w500")
        }
        LaunchedEffect(tmdbLogoUrl, tmdbDetail?.id, normalizedType, localeTick) {
            val artId = tmdbDetail?.id
            if (tmdbLogoUrl != null || artId == null) {
                if (tmdbLogoUrl != null) fanartLogoUrl = null
                return@LaunchedEffect
            }
            val isMovie = normalizedType == "movie"
            val fanartTwin = if (isMovie) {
                artId
            } else {
                runCatching {
                    TmdbRepository.getInstance(context).resolveTvdbId(artId, "series")
                }.getOrNull()
            }
            fanartLogoUrl = com.kennyb1201.kbstream.data.fanart.FanartArtRepository
                .getInstance(context)
                .clearlogo(
                    kind = if (isMovie) {
                        com.kennyb1201.kbstream.data.fanart.FanartKind.Movie
                    } else {
                        com.kennyb1201.kbstream.data.fanart.FanartKind.Tv
                    },
                    id = fanartTwin
                )
        }
        // F16: TVDB clearlogo is the last rung, only when TMDB and Fanart miss.
        // F4: a user-set logo (clearart/character art) wins over every automatic rung.
        val clearLogoUrl = imageOverrideLogoUrl(
            paths = overridePaths,
            tmdbId = tmdbDetail?.id,
            fallbackUrl = tmdbLogoUrl ?: fanartLogoUrl ?: tvdbArt?.clearLogo?.takeIf { it.isNotBlank() }
        )
        LaunchedEffect(clearLogoUrl) {
            clearLogoUrl?.takeIf { it.isNotBlank() }?.let(onClearLogoResolved)
        }
        // Widescreen art only: the cover splash fills the frame, so a poster is
        // never handed up as a backdrop.
        val backdropArtUrl = remember(tmdbDetail?.backdropPath, meta?.background, initialBackdrop) {
            tmdbDetail?.backdropPath?.let {
                TmdbRepository.fullResBackdropUrl(TmdbRepository.BACKDROP_BASE + it)
            }
                ?: meta?.background
                ?: initialBackdrop
        }
        LaunchedEffect(backdropArtUrl) {
            backdropArtUrl?.takeIf { it.isNotBlank() }?.let(onBackdropResolved)
        }
        // fanart's background ONLY where nothing above answered (F5) - the
        // same TMDB-first ladder, one rung lower. Written when a lookup
        // answers; a failed one leaves the ladder falling through to the
        // poster rungs exactly as before.
        var fanartBackdropUrl by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(backdropArtUrl, tmdbDetail?.id, normalizedType) {
            val artId = tmdbDetail?.id
            if (backdropArtUrl == null && artId != null) {
                val isMovie = normalizedType == "movie"
                val fanartTwin = if (isMovie) {
                    artId
                } else {
                    runCatching {
                        TmdbRepository.getInstance(context).resolveTvdbId(artId, "series")
                    }.getOrNull()
                }
                fanartBackdropUrl = com.kennyb1201.kbstream.data.fanart.FanartArtRepository
                    .getInstance(context)
                    .backdrop(
                        kind = if (isMovie) {
                            com.kennyb1201.kbstream.data.fanart.FanartKind.Movie
                        } else {
                            com.kennyb1201.kbstream.data.fanart.FanartKind.Tv
                        },
                        id = fanartTwin
                    )
            }
        }
        val backdropUrl = backdropArtUrl
            ?: fanartBackdropUrl
            // F4/F16: TVDB background, then banner, is the LAST rung.
            ?: tvdbArt?.background?.takeIf { it.isNotBlank() }
            ?: tvdbArt?.banner?.takeIf { it.isNotBlank() }
            ?: meta?.poster
            ?: initialPoster
        val heroBackdropUrl = remember(backdropUrl, overridePaths, overrideTmdbId) {
            imageOverrideBackdropUrl(
                paths = overridePaths,
                tmdbId = overrideTmdbId,
                screen = ImageOverrides.SCREEN_DETAIL,
                fallbackUrl = backdropUrl
            )
        }
        val overview = meta?.description ?: tmdbDetail?.overview ?: initialOverview
        val cast = tmdbDetail?.credits?.cast.orEmpty()
        // The TV page's two tag rails: the title's genres, and the TMDB keywords
        // it also draws (the `#`-prefixed row). Both open the Tag screen for the
        // chip that was pressed - the same arguments the TV chips hand
        // `onNavigateTag`. No media type travels with it: the tag page lists
        // both media types, so it has none to be opened as (audit 2026-11-30,
        // B4).
        // Keywords are dropped on a kids profile (spec 2026-11-18, F2), the same
        // rule as the TV page: a keyword is a content descriptor whose name can
        // itself be adult, and this title passed the ceiling - so it is one of
        // each of its keywords' titles and vetting would clear them all. Genres
        // stay: that vocabulary is fixed and carries no such names.
        val keywords = remember(tmdbDetail?.keywords, kidsCeiling) {
            if (kidsCeiling != null) emptyList() else tmdbDetail?.keywords?.list().orEmpty()
        }
        // The trailer the button OFFERS is the trailer it PLAYS (one pick, one
        // rule - see TrailerPick): a series files its promos as Teaser/Clip.
        val trailerVideo = remember(tmdbDetail?.videos?.results) {
            TrailerPick.best(tmdbDetail?.videos?.results)
        }

        // The season on screen. Seeded from what the ViewModel loaded (which is
        // the resume season when there is one), then owned by the chip row - the
        // same `loadEpisodesForSeason` the TV chips call.
        //
        // KEYED by the title: this shell renders Detail from one unkeyed slot, so
        // navigating Detail -> Detail (More Like This, a collection part, a
        // recommendation) recomposes the same slot with a new ViewModel and
        // would otherwise keep the PREVIOUS show's season - the wrong chip, and
        // episode taps that played/marked show B's episode numbers under show
        // A's season.
        var season by remember(type, id) { mutableStateOf<Int?>(null) }
        LaunchedEffect(loadedSeason) {
            if (season == null) season = loadedSeason
        }
        // Specials (TMDB season 0) sort behind the numbered seasons: the chip
        // row is the show's run, not its promo bucket, and the default season
        // with nothing else to go on is then the first real one.
        val seasons = remember(tmdbDetail?.seasons, tvdbSpecials) {
            val base = tmdbDetail?.seasons.orEmpty()
            // F2: TVDB specials presence - an S0 chip when TVDB carries
            // specials and TMDB has no S0 row of its own.
            val withSpecials = if (tvdbSpecials && base.none { it.seasonNumber == 0 }) {
                base + com.kennyb1201.kbstream.data.tmdb.TmdbSeasonSummary(
                    seasonNumber = 0,
                    name = "Specials"
                )
            } else {
                base
            }
            MobileDetailRules.seasonsInChipOrder(withSpecials)
        }
        val seasonNumbers = seasons.map { it.seasonNumber }
        val currentSeason = season?.takeIf { it in seasonNumbers }
            ?: initialTarget?.season?.takeIf { it in seasonNumbers }
            ?: loadedSeason?.takeIf { it in seasonNumbers }
            ?: seasons.firstOrNull()?.seasonNumber
            ?: 1
        // A4: only paint episodes that belong to the season on screen.
        val seasonEpisodes = if (loadedSeason == currentSeason) episodes else emptyList()

        // Phone tab parity (Batch B): same order/labels as TV, series-only,
        // remembered per title, never defaulting to Ratings.
        val detailKey = "$activeProfileKey|$type:$id"
        val isSeriesTitle = normalizedType == "series"
        val availableTabs = remember(isSeriesTitle, kidsCeiling) {
            DetailTabChain.stableTabs(isSeriesTitle, kidsProfile = kidsCeiling != null)
        }
        // Batch A: remembered tab is a RETURN signal only; a fresh open starts
        // on Details unless the route carries explicit episode intent.
        val entryKind = remember(detailKey) { DetailTabMemory.consumeEntryKind(detailKey) }
        DetailPresenceTrace.noteEntry(entryKind.name.lowercase())
        val rememberedTab = remember(detailKey, availableTabs) {
            if (entryKind == DetailTabEntryKind.RETURN) {
                DetailTabMemory.read(detailKey)?.takeIf { it in availableTabs }
            } else null
        }
        val explicitEpisodeIntent = isSeriesTitle && (initialTarget != null || autoPlay)
        var activeTab by remember(detailKey) {
            mutableStateOf(
                DetailTabChain.entryTab(
                    isSeries = isSeriesTitle,
                    explicitEpisodeIntent = explicitEpisodeIntent,
                    entryKind = entryKind,
                    rememberedTab = rememberedTab
                )
            )
        }
        DetailPresenceTrace.noteTab(activeTab.name.lowercase())
        var tabChosenByViewer by remember(detailKey) { mutableStateOf(false) }
        var mobileJumpEpisode by remember(type, id) {
            mutableStateOf<Pair<Int, Int>?>(null)
        }

        // A2: detail arrival, Episodes-tab entry and season changes all report
        // to the one ViewModel load owner. It validates, coalesces and decides
        // whether a pending request is still waiting for the detail.
        LaunchedEffect(
            type,
            id,
            tmdbDetail?.id,
            currentSeason,
            activeTab,
            detailRetryTick
        ) {
            if (normalizedType == "series" && seasons.isNotEmpty()) {
                viewModel.loadEpisodesForSeason(currentSeason)
            }
        }
        LaunchedEffect(detailKey, historyPresence, tabChosenByViewer) {
            val derived =
                DetailTabChain.historyCorrection(
                    isSeries = isSeriesTitle,
                    presence = historyPresence,
                    entryKind = entryKind,
                    rememberedTab = rememberedTab,
                    explicitEpisodeIntent = explicitEpisodeIntent,
                    fenced = tabChosenByViewer
                ) ?: return@LaunchedEffect
            if (derived == activeTab) return@LaunchedEffect
            activeTab = derived
            DetailPresenceTrace.noteTab(derived.name.lowercase())
        }
        LaunchedEffect(type, id, activeTab, kidsCeiling) {
            DetailTabMemory.record(detailKey, activeTab)
            DetailPresenceTrace.noteTab(activeTab.name.lowercase())
            if (activeTab == DetailTab.REVIEWS) {
                viewModel.loadDeferredReviews()
            }
            viewModel.noteDetailTab(activeTab.name.lowercase())
        }
        LaunchedEffect(availableTabs) {
            if (activeTab !in availableTabs) {
                activeTab =
                    DetailTabChain.historyDefaultTab(
                        isSeries = isSeriesTitle,
                        hasHistory = historyPresence == DetailHistoryPresence.SOME
                    )
            }
        }

        fun jumpToRatingEpisode(targetSeason: Int, episode: Int) {
            activeTab = DetailTab.EPISODES
            DetailTabMemory.record(detailKey, DetailTab.EPISODES)
            tabChosenByViewer = true
            season = targetSeason
            mobileJumpEpisode = targetSeason to episode
            viewModel.loadEpisodesForSeason(targetSeason)
        }

        val ratingsEpisodesBySeason = remember(
            episodes,
            loadedSeason,
            ratingsSeasonEpisodes
        ) {
            buildMap {
                putAll(ratingsSeasonEpisodes)
                loadedSeason?.let { season -> put(season, episodes) }
            }
        }
        val ratingsIncludeSpecials = remember(tmdbDetail?.seasons) {
            tmdbDetail?.seasons.orEmpty().any {
                it.seasonNumber == 0 && (it.episodeCount ?: 0) > 0
            }
        }
        val ratingsColumnsData = remember(
            tmdbDetail?.seasons,
            episodeRatings,
            episodeMalRatings,
            ratingsEpisodesBySeason,
            ratingsIncludeSpecials
        ) {
            ratingSeasonColumns(
                summaries = tmdbDetail?.seasons.orEmpty(),
                imdbRatings = episodeRatings,
                malRatings = episodeMalRatings,
                episodesBySeason = ratingsEpisodesBySeason,
                includeSpecials = ratingsIncludeSpecials
            )
        }
        val ratingsColumns = if (kidsBlocked) emptyList() else ratingsColumnsData
        val ratingsSourceData = remember(
            episodeRatings,
            episodeMalRatings,
            ratingsColumnsData,
            ratingsEpisodesBySeason,
            today
        ) {
            ratingsSource(
                episodeRatings,
                episodeMalRatings,
                ratingsColumnsData,
                ratingsEpisodesBySeason,
                today
            )
        }
        var ratingsSourceChosen by remember(detailKey) {
            mutableStateOf<RatingsSource?>(null)
        }
        LaunchedEffect(
            detailKey,
            ratingsColumnsData,
            ratingsEpisodesBySeason,
            episodeRatings,
            episodeMalRatings,
            ratingsSeasonLoading,
            ratingsSeasonFailed,
            ratingsSeasonLoaded,
            kidsBlocked
        ) {
            if (kidsBlocked) {
                ratingsSourceChosen = RatingsSource.IMDB
            } else if (ratingsSourceChosen == null &&
                ratingsColumnsData.isNotEmpty() &&
                ratingsSeasonLoading.isEmpty() &&
                ratingsColumnsData.all {
                    it.seasonNumber in ratingsSeasonLoaded ||
                        it.seasonNumber in ratingsSeasonFailed
                }
            ) {
                // E2: decided once after every aired season answered, then held
                // stable for the rest of this title visit.
                ratingsSourceChosen = ratingsSourceData
            }
        }
        val ratingsSource = if (kidsBlocked) {
            RatingsSource.IMDB
        } else {
            ratingsSourceChosen ?: ratingsSourceData
        }
        val ratingsHasScores = !kidsBlocked && (
            episodeRatings.values.any { it.isNotEmpty() } ||
                episodeMalRatings.values.any { it.isNotEmpty() }
            )
        val startedStreamIds = remember(inProgressByStreamId, resumeInfo) {
            buildSet {
                addAll(inProgressByStreamId.keys)
                resumeInfo?.episodeStreamId
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add(it) }
            }
        }
        LaunchedEffect(activeTab, tmdbDetail?.id) {
            if (activeTab == DetailTab.RATINGS) viewModel.ensureRatingsLoaded()
        }
        LaunchedEffect(
            activeTab,
            ratingsSource,
            ratingsColumns,
            ratingsEpisodesBySeason,
            today
        ) {
            if (activeTab == DetailTab.RATINGS) {
                recordDetailRatingsDiagnostics(
                    detailKey = detailKey,
                    columns = ratingsColumns,
                    source = ratingsSource,
                    imdbRatings = episodeRatings,
                    malRatings = episodeMalRatings,
                    episodesBySeason = ratingsEpisodesBySeason,
                    today = today
                )
            }
        }

        // The season poster row's resolver (spec 2026-11-15, the poster season
        // picker): the same fanart-then-TMDB lookup this page ran for the one
        // header poster, now asked once per season as each poster composes.
        val seasonPosterResolver = rememberSeasonPosterResolver(
            showId = tmdbDetail?.id,
            isSeries = normalizedType == "series"
        )

        // The alternate episode order (spec 2026-11-13): empty until TVDB
        // confirms the show HAS more than one order.
        val episodeOrders by viewModel.episodeOrders.collectAsStateWithLifecycle()
        val episodeOrder by viewModel.episodeOrder.collectAsStateWithLifecycle()
        val episodeOrderBusy by viewModel.episodeOrderBusy.collectAsStateWithLifecycle()

        // ---- the watched-state arithmetic the menus share ----
        val staleSeasons = remember(tmdbDetail?.nextEpisodeToAir, tmdbDetail?.seasons) {
            MobileDetailRules.staleSeasonDates(tmdbDetail)
        }
        val seasonNumbersFor = remember(
            episodes,
            loadedSeason,
            tmdbDetail?.seasons,
            tmdbDetail?.nextEpisodeToAir,
            tmdbDetail?.status,
            tmdbDetail?.lastEpisodeToAir,
            staleSeasons,
            today
        ) {
            { seasonNumber: Int ->
                val summary = tmdbDetail?.seasons
                    ?.firstOrNull { it.seasonNumber == seasonNumber }
                MobileDetailRules.seasonEpisodeNumbers(
                    season = seasonNumber,
                    loadedSeason = loadedSeason,
                    episodes = episodes,
                    episodeCount = summary?.episodeCount,
                    airDatesTrusted = seasonNumber !in staleSeasons,
                    today = today,
                    // The next unaired episode and the season's own premiere:
                    // the two facts that keep an unloaded, still-airing season
                    // from being marked watched to its scheduled end. The
                    // show's finished-ness is the third: it is the only thing
                    // that may mark an unopened season outright.
                    nextEpisodeToAir = tmdbDetail?.nextEpisodeToAir,
                    seasonAirDate = summary?.airDate,
                    finished = MobileDetailRules.isShowFinished(tmdbDetail, today)
                )
            }
        }
        val wholeSeriesEpisodeNumbers = remember(seasons, seasonNumbersFor) {
            MobileDetailRules.wholeSeriesNumbers(seasons.map { it.seasonNumber }) {
                seasonNumbersFor(it)
            }
        }

        fun watchedSeasonSet(seasonNumber: Int): Set<Int> =
            WatchedEpisodeState.effectiveWatchedEpisodesForSeason(
                parentId = id,
                season = seasonNumber,
                simklWatchedEpisodes = simklWatchedEpisodes,
                watchedEpisodeKeys = watchedEpisodeKeys
            )

        val wholeSeriesWatched = remember(
            wholeSeriesEpisodeNumbers,
            watchedEpisodeKeys,
            simklWatchedEpisodes
        ) {
            MobileDetailRules.wholeSeriesWatched(wholeSeriesEpisodeNumbers) {
                watchedSeasonSet(it)
            }
        }

        // The episodes of the season on screen this profile has watched: Simkl,
        // Trakt and MDBList plus its own marks, i.e. the same set the season and
        // episode menus read before offering "Mark as Unwatched" - and the same
        // set the television's cards tick from. The cards read it (see
        // `episodeVisual`) instead of only the completed-stream ids, which is
        // why a watched episode marked from the menu (or synced from a tracker)
        // showed no checkmark until the page was reloaded: nothing had been
        // COMPLETED locally for it, only marked.
        val watchedInSeason = remember(
            id,
            currentSeason,
            simklWatchedEpisodes,
            watchedEpisodeKeys
        ) {
            WatchedEpisodeState.effectiveWatchedEpisodesForSeason(
                parentId = id,
                season = currentSeason,
                simklWatchedEpisodes = simklWatchedEpisodes,
                watchedEpisodeKeys = watchedEpisodeKeys
            )
        }

        // The aired size of the season on screen: what a history row written
        // from this page stores as its season total, and what the episode menu
        // hands the player. An unaired episode is in the listing but not in
        // this count (see [isEpisodeUnavailable]).
        val airedEpisodesInSeason = remember(seasonEpisodes, currentSeason, staleSeasons, today) {
            seasonNumbersFor(currentSeason)?.size
                ?: seasonEpisodes.size
        }

        fun openStreams(
            target: StreamsTarget,
            description: String?,
            playedCast: List<TmdbCastMember>,
            // The Play button's HOLD: the viewer asked for the source list,
            // not for a source, so the picker must not auto-select one. The
            // marker is keyed the way StreamsViewModel keys the streams it
            // loads (`type:id`), or the picker never matches it and Auto-select
            // jumps straight to the player. Same handoff the TV's "Play
            // Manually" row makes.
            manual: Boolean = false
        ) {
            if (manual) {
                ManualSourceSelection.request("${target.contentType}:${target.streamId}")
            }
            onNavigateStreams(
                target,
                id,
                type,
                posterUrl,
                backdropUrl,
                clearLogoUrl,
                description,
                playedCast
            )
        }

        fun openEpisode(
            episode: ResolvedEpisode,
            episodeSeason: Int,
            fromStart: Boolean = false,
            manual: Boolean = false
        ) {
            // The card gestures are gated, but the episode menu's "Play from
            // Beginning" / "Play Manually" rows reach this function directly.
            // An episode that has not aired has no sources to resolve, so no
            // caller gets to start one (the TV's click gate states the same
            // rule).
            if (
                episodeSeason !in staleSeasons &&
                isEpisodeUnavailable(episode.airDate, today)
            ) {
                return
            }
            val progress = inProgressByStreamId[episode.streamId]
            val resumeRow = resumeInfo?.takeIf {
                it.episodeStreamId == episode.streamId
            }
            // The show-level resume row is a real position source too: the
            // deep-link autoplay path in this file already uses
            // resumeInfo.positionMs, so an episode whose progress exists only
            // there started from 0 on a row tap while its card still showed it
            // as started.
            val resumePositionMs = if (fromStart) {
                0L
            } else {
                progress?.positionMs ?: resumeRow.realResumeSeekMs()
            }
            openStreams(
                StreamsTarget(
                    contentType = "series",
                    streamId = episode.streamId,
                    title = episodeTargetTitle(
                        showName = displayName,
                        season = episodeSeason,
                        episode = episode
                    ),
                    displayName = displayName,
                    season = episodeSeason,
                    episode = episode.episodeNumber,
                    resumePositionMs = resumePositionMs,
                    startFromBeginning = fromStart,
                    // The season total only means something for the season it
                    // was counted from; a row from another season (a deep link)
                    // gets that season's own count, or none.
                    totalEpisodesInSeason = if (episodeSeason == currentSeason) {
                        airedEpisodesInSeason
                    } else {
                        seasonNumbersFor(episodeSeason)?.size
                    },
                    runtimeMinutes = progress?.durationMs
                        ?.div(60_000L)
                        ?.toInt()
                        ?.takeIf { it > 0 }
                        ?: resumeRow?.durationMs
                            ?.div(60_000L)
                            ?.toInt()
                            ?.takeIf { it > 0 }
                        ?: episode.runtimeMinutes?.takeIf { it > 0 },
                    year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                        ?.take(4)?.toIntOrNull()
                ),
                episode.overview ?: overview,
                cast,
                manual = manual
            )
        }

        // The movie target both the Play button and START OVER build. The root
        // is the verified one: for a catalog whose id is not the IMDb id the
        // stream add-ons key on, the route id is another title's.
        fun openMovie(fromStart: Boolean, manual: Boolean = false) {
            scope.launch {
                val root = runCatching { viewModel.awaitStreamRootId(id) }
                    .getOrDefault(id)
                val recordedMinutes =
                    resumeInfo?.durationMs?.div(60_000L)?.toInt()?.takeIf { it > 0 }
                openStreams(
                    StreamsTarget(
                        contentType = "movie",
                        streamId = root,
                        title = displayName,
                        displayName = displayName,
                        season = null,
                        episode = null,
                        resumePositionMs = if (fromStart) 0L else resumeInfo.realResumeSeekMs(),
                        startFromBeginning = fromStart,
                        runtimeMinutes = recordedMinutes
                            ?: tmdbDetail?.runtime?.takeIf { it > 0 },
                        year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                            ?.take(4)?.toIntOrNull()
                    ),
                    overview,
                    cast,
                    manual = manual
                )
            }
        }

        /**
         * The Play button's press: the movie, or the episode a press on this
         * page would start - the resume episode when the season on screen owns
         * it, else the season's first. A poster menu's "Play from Beginning"
         * reaches the same target through [fromStart] rather than choosing an
         * episode of its own, so the two can never drift: [fromStart] only
         * zeroes the position and sets the begin-from flag, it never changes
         * WHICH episode plays ("from the beginning" restarts the in-progress
         * unit, it does not jump to S1E1 - the TV's `playTargetFor` states the
         * same rule).
         */
        fun playCurrent(fromStart: Boolean = false) {
            if (normalizedType == "movie") {
                openMovie(fromStart = fromStart)
                return
            }

            // A series plays the resume/next episode only when the season on
            // screen is the one that episode belongs to. The resolved target
            // carries no season of its own, so the resume row is what names it;
            // without a resume there is no "next up" to honour, and the
            // selected season's first episode is the right press.
            val resumeHere = targetEpisode != null &&
                resumeInfo?.season == currentSeason
            val episode = if (resumeHere) targetEpisode else seasonEpisodes.firstOrNull()
            episode?.let { openEpisode(it, currentSeason, fromStart = fromStart) }
        }

        // ---- Home's billboard Play, carried on the route ----
        //
        // The billboard's Play button is spec'd to behave EXACTLY like pressing
        // Play on this page, so it does not play anything itself: the route
        // carries [autoPlay] and this effect calls the SAME `playCurrent()` the
        // Play button calls. That is what keeps the two in step for free - the
        // autoplay/picker branch under Auto-select, the movie resume, and the
        // series' resume/next-up choice are resolved once, here, and the
        // billboard carries no second copy of those rules.
        //
        // Keyed on the FLAG rather than on a global one-shot (spec 2026-11-17,
        // F2/F5): the intent arrives with the navigation, so it cannot expire
        // mid-load, cannot be consumed by another page, and cannot start the
        // wrong title. Back-stack copies clear it (MainActivity's stableReturnTo),
        // so returning here and any later visit never autoplay.
        var billboardPlayDelivered by remember(type, id) { mutableStateOf(false) }
        LaunchedEffect(
            autoPlay,
            isLoading,
            meta,
            tmdbDetail,
            episodesLoading,
            episodes
        ) {
            if (!autoPlay || billboardPlayDelivered || isLoading) return@LaunchedEffect
            if (meta == null && tmdbDetail == null) return@LaunchedEffect
            // A series needs its listing before it can name an episode, the
            // same wait the Play button's own target has below.
            if (normalizedType == "series" && episodesLoading) return@LaunchedEffect
            billboardPlayDelivered = true
            playCurrent()
        }

        /**
         * The Play button's HOLD on a phone: the source picker for the very
         * episode a tap would start, and no auto-select, so it opens the list
         * instead of the player. This is the phone's answer to the TV's
         * long press on Play ("Play Manually"), which the port left out - the
         * only way to reach the picker from this page was to long-press an
         * episode row, which a movie does not have. START OVER remains the
         * from-the-beginning gesture.
         */
        fun openCurrentStreams() {
            if (normalizedType == "movie") {
                openMovie(fromStart = false, manual = true)
                return
            }
            val resumeHere = targetEpisode != null &&
                resumeInfo?.season == currentSeason
            val episode = if (resumeHere) targetEpisode else seasonEpisodes.firstOrNull()
            episode?.let { openEpisode(it, currentSeason, manual = true) }
        }

        // ---- deep-link auto-play ----
        // The Continue Watching / Up Next open already carries a target, so the
        // page plays it rather than showing itself: the cover splash is up for
        // exactly this, and the viewer asked to resume, not to browse. Fires
        // once, after the metadata lands (and, for a movie deep link, after the
        // resume row exists - the position is the point of the open).
        var autoPlayed by remember(type, id) { mutableStateOf(false) }
        LaunchedEffect(initialTarget, isLoading, meta, tmdbDetail, resumeInfo) {
            val target = initialTarget ?: return@LaunchedEffect
            if (autoPlayed || isLoading) return@LaunchedEffect
            if (meta == null && tmdbDetail == null) return@LaunchedEffect
            if (
                target.contentType == "movie" &&
                !target.startFromBeginning &&
                resumeInfo == null
            ) {
                return@LaunchedEffect
            }
            autoPlayed = true
            val root = if (target.contentType == "movie") {
                runCatching { viewModel.awaitStreamRootId(id) }
                    .getOrDefault(target.streamId.ifBlank { id })
            } else {
                target.streamId
            }
            openStreams(
                target.copy(
                    streamId = root.ifBlank { target.streamId },
                    resumePositionMs = if (target.startFromBeginning) {
                        0L
                    } else {
                        val recorded = if (target.contentType == "movie") {
                            resumeInfo.realResumeSeekMs()
                        } else {
                            resumeInfo
                                ?.takeIf { it.episodeStreamId == target.streamId }
                                .realResumeSeekMs()
                        }
                        maxOf(target.resumePositionMs, recorded ?: 0L)
                    }
                ),
                overview,
                cast
            )
        }

        // ---- a poster menu's "Play Manually" ----
        // The shared long-press sheet derives that row from the caller's own
        // "Go to Details" on every poster whose menu has none of its own (the
        // rails, Search, the browse pages, the catalog grid), so the one thing
        // it can ask for is THIS page - the TV's shape (see DetailScreen's
        // `manualPick`). The phone never read the request, so the row landed on
        // Details and stopped: the picker only opened after a second, Play
        // press, which is not what the row promised. Read once as this title's
        // page appears, then delivered once its own target exists (a series'
        // next episode is resolved here, not by the menu).
        var manualPick by remember(type, id) { mutableStateOf(false) }
        LaunchedEffect(type, id) {
            manualPick = ManualSourceSelection.consume()
        }
        var manualPickDelivered by remember(type, id) { mutableStateOf(false) }
        LaunchedEffect(manualPick, isLoading, meta, tmdbDetail, episodesLoading, episodes) {
            if (!manualPick || manualPickDelivered || isLoading) return@LaunchedEffect
            if (meta == null && tmdbDetail == null) return@LaunchedEffect
            // A series needs the listing before it can name an episode; a
            // listing that settled empty leaves the row where the Play button
            // would be too - this page's own target is its first file.
            if (normalizedType == "series" && episodesLoading) return@LaunchedEffect
            manualPickDelivered = true
            openCurrentStreams()
        }

        // ---- a poster menu's "Play from Beginning" ----
        // The same shared sheet raises this row as a one-shot request and then
        // navigates here, exactly as it does "Play Manually" above; the TV page
        // has always read it (`DetailScreen`'s `startOver`), the phone never
        // did, so the row landed on Details and stopped. Read once as this
        // title's page appears - `consume()` clears the request whether it was
        // fresh or stale, so a back-stack return can never replay it - then
        // deliver it once the page's own target exists.
        var startOver by remember(type, id) { mutableStateOf(false) }
        LaunchedEffect(type, id) {
            startOver = PlayFromBeginningSelection.consume(type, id)
        }
        var startOverDelivered by remember(type, id) { mutableStateOf(false) }
        LaunchedEffect(startOver, isLoading, meta, tmdbDetail, episodesLoading, episodes) {
            if (!startOver || startOverDelivered || isLoading) return@LaunchedEffect
            if (meta == null && tmdbDetail == null) return@LaunchedEffect
            // A series needs the listing before it can name an episode; a
            // listing that settled empty leaves the row where the Play button
            // would be too - this page's own target is its first file.
            if (normalizedType == "series" && episodesLoading) return@LaunchedEffect
            startOverDelivered = true
            playCurrent(fromStart = true)
        }

        // ---- long-press subjects ----
        var episodeMenu by remember { mutableStateOf<EpisodeMenuTarget?>(null) }
        var seasonMenu by remember { mutableStateOf<SeasonMenuTarget?>(null) }
        var episodeRateTarget by remember { mutableStateOf<EpisodeMenuTarget?>(null) }
        var seasonRateTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }
        var ratingRevision by remember { mutableStateOf(0) }
        var markAnnouncement by remember { mutableStateOf<String?>(null) }
        var markAnnouncementSerial by remember { mutableStateOf(0) }
        // A Ratings long-press in an unloaded season waits for that season's
        // listing here, then opens the menu for the exact cell pressed.
        var ratingsPendingMenu by remember(type, id) {
            mutableStateOf<Pair<Int, Int>?>(null)
        }
        fun openRatingEpisodeMenu(targetSeason: Int, episodeNumber: Int) {
            val resolved = ratingsEpisodesBySeason[targetSeason]
                ?.firstOrNull { it.episodeNumber == episodeNumber }
            if (resolved != null) {
                ratingsPendingMenu = null
                episodeMenu = EpisodeMenuTarget(
                    episode = resolved,
                    season = targetSeason,
                    fromRatingsGrid = true
                )
            } else {
                ratingsPendingMenu = targetSeason to episodeNumber
                viewModel.loadRatingsSeasonEpisodes(targetSeason)
            }
        }
        LaunchedEffect(
            ratingsPendingMenu,
            ratingsEpisodesBySeason,
            activeTab,
            today
        ) {
            val pending = ratingsPendingMenu ?: return@LaunchedEffect
            if (activeTab != DetailTab.RATINGS) {
                ratingsPendingMenu = null
                return@LaunchedEffect
            }
            val listing = ratingsEpisodesBySeason[pending.first]
                ?: return@LaunchedEffect
            ratingsPendingMenu = null
            val episode = listing.firstOrNull {
                it.episodeNumber == pending.second
            } ?: return@LaunchedEffect
            episodeMenu = EpisodeMenuTarget(
                episode = episode,
                season = pending.first,
                fromRatingsGrid = true
            )
        }
        BackHandler(enabled = ratingsPendingMenu != null) {
            ratingsPendingMenu = null
        }

        // ---- the episode area's layout ----
        // Device-local screen geometry (see AppPreferences.getDetailEpisodeRail):
        // this page's shape says nothing about the television's, so the choice
        // never syncs. The switch lives in Settings → Posters & Browsing; the
        // revision is collected so a change there repaints this page even when
        // it is still on the back stack.
        val displayRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
        val episodeRail = remember(displayRevision) {
            AppPreferences.getDetailEpisodeRail(context)
        }

        // ---- the hero trailer ----
        // The trailer plays IN this page's hero, through the same pooled
        // ExoPlayer the TV Home hero draws with (HeroInlineTrailerPlayer),
        // instead of the fullscreen player a Media-row card still opens.
        // Autoplay and delay are Detail's own prefs (spec 2026-12-17), synced
        // phone to phone; only mute is shared with the TV hero. The revision is
        // the read, so a toggle on another phone lands here, and the TRAILER
        // button works either way.
        val trailerMuted = remember(displayRevision) {
            AppPreferences.getHeroTrailerMuted(context)
        }
        val trailerAutoplay = remember(displayRevision) {
            AppPreferences.getDetailTrailerAutoplay(context)
        }
        val trailerDelayMs = remember(displayRevision) {
            AppPreferences.getDetailTrailerDelayMs(context)
        }
        val trailerKey = remember(trailerVideo) {
            trailerVideo?.key?.takeIf { it.isNotBlank() }
        }
        // The title's IMDb id, when the add-on's own id is one (Cinemeta). A
        // TMDB-id page has none here - the launcher resolves that mapping from
        // tmdbDetail. The IMDb trailer is what the resolve tries first; null
        // keeps it on YouTube.
        val trailerImdbId = com.kennyb1201.kbstream.data.imdb.ImdbTrailerData.imdbIdOf(meta?.id)
        // The IMDb pre-resolve, beside the token pre-warm and for the same
        // reason: a press or a dwell is coming, and the lookup (with its title
        // page fallback) belongs behind the hero delay, not in front of it.
        LaunchedEffect(trailerImdbId, tmdbDetail?.id) {
            if (trailerImdbId != null || tmdbDetail?.id != null) {
                runCatchingCancellable {
                    TrailerPlayerLauncher.prefetchImdbTrailer(
                        imdbId = trailerImdbId,
                        tmdbId = tmdbDetail?.id,
                        type = normalizedType
                    )
                }
            }
        }
        // PO-token pre-warm: the trailer here is a press (or a dwell) away, and
        // the cold WebView is what a resolve pays its whole mint budget for - the
        // 0.9.23 capture is exactly that (see
        // InnerTubeExtractor.prewarmPoTokens). Nothing on this screen waits for it.
        LaunchedEffect(trailerKey) {
            trailerKey?.let { key -> InnerTubeExtractor.prewarmPoTokens(key) }
        }
        // Null = the backdrop is showing. Keeping the source and its start
        // position in one value is what stops a fresh resolve inheriting a
        // dead position (see HeroTrailerPlayback).
        var heroTrailer by remember(trailerKey) { mutableStateOf<HeroTrailerPlayback?>(null) }
        // A play request from the viewer - the TRAILER button, or nothing.
        //
        // A COUNTER, not a `requested` flag the resolve clears. Clearing a
        // state that is one of the resolve's own LaunchedEffect keys recomposes
        // with a new key, and a new key CANCELS the coroutine that just started
        // - so every request (the button's, and every one the autoplay effect
        // made) was thrown away a frame into its resolve and the hero stayed on
        // the backdrop. That is the "trailers aren't autoplaying on mobile"
        // report. Bumping a counter only asks for one more resolve; nothing the
        // resolve does changes its own keys.
        var trailerRequest by remember(trailerKey) { mutableIntStateOf(0) }
        // The highest request the resolve effect has answered. Written INSIDE
        // the effect and deliberately not one of its keys: it is how a request
        // is consumed without the effect cancelling itself. Not part of the
        // gate either - a viewer who closed the trailer and then touched a
        // setting must not have it restart behind them.
        var trailerServed by remember(trailerKey) { mutableIntStateOf(0) }
        // ---- the retry ladder (HeroTrailerRetryPlan) ------------------------
        //
        // A retry has to change the REQUEST, not just re-sign it. The 2026-10-30
        // report is this page's own trailer dying at ~20 s at the same spot on
        // both attempts, then the backdrop: the old rule spent its one attempt
        // re-resolving the same class and seeking back into the exact position
        // that had just refused. So the ladder remembers the URL classes that
        // have died (a class is never offered twice), spends its budget on
        // CHANGES rather than attempts, and moves the resume point when the
        // replacement is the same class.
        var trailerExcludedClients by remember(trailerKey) {
            mutableStateOf<Set<String>>(emptySet())
        }
        var trailerIdenticalReplays by remember(trailerKey) { mutableIntStateOf(0) }
        var trailerResumeAttempts by remember(trailerKey) { mutableIntStateOf(0) }
        // The retry a death asked for, held until the resolve that answers it
        // COMPLETES: a run that is cancelled (a press during the dwell, a scope
        // cancellation) leaves the request in place instead of losing it, and
        // the record carries the exclusions and start position that belong to
        // it. Not a key of the resolve effect - it is consumed, not requested.
        var trailerPendingRetry by remember(trailerKey) {
            mutableStateOf<MobileTrailerRetry?>(null)
        }
        // The source that is mounted, kept past its own teardown: onEnded()
        // runs BEFORE onFailed()/onIdentityBlocked(), so by the time the death
        // is written the playback that died is gone from state - and its
        // format (muxed/adaptive, itag, byte length) is what the line names.
        var trailerMountedSource by remember(trailerKey) {
            mutableStateOf<PlayableSource?>(null)
        }
        // The clip's own length, from the player. The ordinary failure callback
        // reports only a position, so without this the death line says `?` for
        // the duration and an identical replay's skip cannot convert its one
        // chunk into media time - which is the whole point of that skip.
        var trailerDurationMs by remember(trailerKey) { mutableLongStateOf(0L) }

        fun stopHeroTrailer() {
            // Deliberately NOT trailerMountedSource: the failure path comes
            // through here (onEnded runs before onFailed), and the source that
            // just died is what the death line describes. A new mount
            // overwrites it.
            heroTrailer = null
            TrailerPlayerPool.releaseForReuse()
        }

        /**
         * Plans and requests the retry a death is owed, or declines it.
         *
         * Both failure shapes come through here: an ordinary mid-stream error
         * (`onFailed`, which knows only the position) and a googlevideo 403 the
         * classifier calls a refused identity (`onIdentityBlocked`, which also
         * knows the duration). Returning false is "leave the backdrop up".
         *
         * The death line is written FIRST, before anything that can fail: a
         * capture has to keep the fact even when the request it describes never
         * reaches a resolve.
         */
        fun requestTrailerRetry(
            positionMs: Long,
            durationMs: Long,
            identity: Boolean = false
        ): Boolean {
            val key = trailerKey ?: return false
            // The refusal path knows the duration; the ordinary one is told it
            // by the player's own clock (see onProgress).
            val length = if (durationMs > 0L) durationMs else trailerDurationMs
            val dead = TrailerPlayerLauncher.signingClient(key)
            // The dying mount's own facts, read BEFORE the identity ladder can
            // return: the first write below quotes them, and the retry the death
            // asks for carries them on to the overwrite that answers it (see
            // MobileTrailerRetry). Without that ride-along the overwrite quoted
            // the REPLACEMENT's shape and no chunk at all, so a capture could no
            // longer say which mount died or whether its chunk read was the
            // thing that failed.
            val chunk = PoTokenTrace.chunkDeathFor(key)
            val source = trailerMountedSource
            val signedUrl = source?.signedUrl()
            // The stream's own numbers: `clen` off the URL the resolve signed
            // (what a chunk is worth in media time), else what the chunker last
            // believed. Either may be absent, which the skip handles by falling
            // back to the constant one.
            val streamBytes = chunk?.totalBytes
                ?: signedUrl?.let { googlevideoBytes(it) }
            // The shape the death belongs to: a refusal names the resolve's own
            // kind (the same vocabulary the TV hero records), an ordinary death
            // the dead source's.
            val deadKind = if (identity) PoTokenTrace.resolveKind() else source?.deathKind()
            val deadItag = signedUrl?.let { googlevideoItag(it) }
            // The IDENTITY ladder's verdict first: a refused URL class is not an
            // ordinary death, and its exhaustion is the one case that must BLOCK
            // the video for the session (the TV hero's rule, which this owner
            // did not follow - it merely stopped retrying, so a later re-arm
            // re-signed the class that had just refused).
            if (identity) {
                val refusal = heroTrailerIdentityRefusal(
                    deadClient = TrailerPlayerLauncher.cachedSigningClient(key),
                    excludedClients = trailerExcludedClients,
                    resumeAttempts = trailerResumeAttempts
                )
                if (refusal.exhausted) {
                    trailerPendingRetry = null
                    PoTokenTrace.recordTrailerDeath(
                        videoId = key,
                        client = dead,
                        kind = deadKind,
                        positionMs = positionMs,
                        durationMs = length,
                        resume = "client " + (dead ?: "unknown") + " died",
                        // This write is terminal (the video is blocked below),
                        // and it used to be the ONE death line a capture could
                        // still read the chunk range off - except it named
                        // neither. A refusal that happened on a chunk read is
                        // exactly the case that needs both.
                        itag = deadItag,
                        chunkOffsetBytes = chunk?.offsetBytes,
                        chunkTotalBytes = streamBytes
                    )
                    TrailerPlayerLauncher.markIdentityBlocked(key)
                    Log.w(
                        TAG,
                        "Trailer key=$key: identity ladder exhausted " +
                            "(excluded=${refusal.excludedClients.sorted()} " +
                            "attempts=$trailerResumeAttempts); blocked for this session"
                    )
                    return false
                }
            }
            val plan = heroTrailerRetryPlan(
                positionMs = positionMs,
                durationMs = length,
                deadClient = TrailerPlayerLauncher.cachedSigningClient(key),
                excludedClients = trailerExcludedClients,
                identicalReplays = trailerIdenticalReplays,
                resumeAttempts = trailerResumeAttempts,
                totalBytes = streamBytes
            )
            val attempt = trailerResumeAttempts
            val change = when {
                attempt == 0 -> "first"
                plan.changedClass ->
                    "class:" + (plan.excludedClients - trailerExcludedClients).joinToString(",")

                else -> "same"
            }
            PoTokenTrace.recordTrailerDeath(
                videoId = key,
                client = dead,
                kind = deadKind,
                positionMs = positionMs,
                durationMs = length,
                resume = if (plan.verdict == HeroTrailerResumeVerdict.RESUME) {
                    "pending"
                } else {
                    "none: retries spent"
                },
                itag = deadItag,
                attempt = attempt,
                change = change,
                chunkOffsetBytes = chunk?.offsetBytes,
                chunkTotalBytes = streamBytes
            )
            if (plan.verdict != HeroTrailerResumeVerdict.RESUME) {
                trailerPendingRetry = null
                Log.w(
                    TAG,
                    "Trailer key=$key: no untried client left after ${attempt + 1} " +
                        "attempt(s) (excluded=${plan.excludedClients.sorted()}); " +
                        "leaving the backdrop up"
                )
                return false
            }
            trailerExcludedClients = plan.excludedClients
            trailerResumeAttempts = attempt + 1
            if (!plan.changedClass) trailerIdenticalReplays += 1
            trailerPendingRetry = MobileTrailerRetry(
                resumeAtMs = plan.resumeAtMs,
                excludedClients = plan.excludedClients,
                attempt = attempt + 1,
                change = change,
                deadClient = dead,
                deathPositionMs = positionMs,
                durationMs = length,
                // The facts this line opened with, so the resolve that answers
                // it closes the SAME line with them rather than with its own
                // replacement's shape and no chunk range.
                deadKind = deadKind,
                deadItag = deadItag,
                deadChunkOffsetBytes = chunk?.offsetBytes,
                deadChunkTotalBytes = streamBytes
            )
            // The cached URL is the one that just died (or, after an identical
            // replay, the one about to be replaced): drop it so the resolve
            // really re-signs. This also lifts an identity block, which the
            // ladder has just decided is worth another step.
            TrailerPlayerLauncher.invalidate(key)
            Log.w(
                TAG,
                "Trailer key=$key died at ${positionMs}ms; retry ${attempt + 1} " +
                    "($change) resuming at ${plan.resumeAtMs}ms " +
                    "excluded=${plan.excludedClients.sorted()}"
            )
            // A REQUEST, through the counter the resolve is keyed on: writing
            // any state the effect itself reads as a key would cancel it.
            trailerRequest += 1
            return true
        }

        // The dwell AND the resolve, in one effect - the shape Home's hero uses
        // and for the same reason: a second effect that only sets a "go" flag
        // is a key the resolve would then have to change.
        //
        // With autoplay on the trailer starts itself after the same dwell Home
        // waits; with it off the backdrop stays up and the TRAILER button is
        // the only way in - which still plays here, not fullscreen. A press
        // while the dwell is running skips the rest of it: the request counter
        // changed, so this effect restarted and is past the wait.
        LaunchedEffect(trailerKey, trailerAutoplay, trailerDelayMs, trailerRequest) {
            val key = trailerKey ?: return@LaunchedEffect
            // Already playing the thing this effect would resolve.
            if (heroTrailer != null) return@LaunchedEffect
            // An unanswered request is the viewer asking right now (the button,
            // or a retry); no request means autoplay decides.
            val asked = trailerRequest > trailerServed
            if (!asked) {
                if (!trailerAutoplay) return@LaunchedEffect
                delay(trailerDelayMs)
                // Re-read AFTER the dwell: a press during the wait has already
                // resolved and started the trailer, and resolving again would
                // restart it mid-scene.
                if (heroTrailer != null) return@LaunchedEffect
            }
            trailerServed = trailerRequest
            // The retry this run must answer, SNAPSHOTTED and not consumed: its
            // exclusions and its start position belong together, and a run that
            // is cancelled leaves the record for the next one rather than
            // losing the request.
            val pending = trailerPendingRetry
            val startAt = pending?.resumeAtMs ?: 0L
            // The shared launcher: its cache, its coalescing mutex, its failure
            // memory. A retry carries the exclusion set, which is also what
            // makes it bypass the cache - the cached URL may be exactly the
            // class that just died.
            val resolved = TrailerPlayerLauncher                    .resolvePlayableUrl(
                        key,
                        excludeClients = pending?.excludedClients ?: emptySet(),
                        imdbId = trailerImdbId,
                        tmdbId = tmdbDetail?.id,
                        type = normalizedType
                    )
            // Logged, not swallowed: a trailer that never mounts used to leave no
            // trace on this page at all, while the fullscreen owners log the same
            // failure (see DetailTrailerLaunch). Still logged in every case, so a
            // capture can find what the viewer only saw fail - and now also
            // reported on screen when the viewer asked for it.
            resolved.onFailure { error ->
                Log.w(TAG, "Detail hero trailer key=$key failed to resolve", error)
                // An explicit press (the TRAILER button, or a retry) is the
                // viewer asking, so this surface's channel answers it - a
                // toast, because the phone has no feedback banner. Autoplay
                // stays silent: it promised nothing, which is the behaviour
                // this line's comment used to describe for every case.
                if (asked) {
                    showPillToast(
                        context,
                        kbResources.getString(R.string.detail_couldnt_play_trailer)
                    )
                }
            }
            val source = resolved.getOrNull()
            if (source != null) {
                if (pending != null) {
                    // The retry's outcome, in the trace's closed vocabulary:
                    // the replacement resolved, signed by <client>.
                    trailerPendingRetry = null
                    PoTokenTrace.recordTrailerDeath(
                        videoId = key,
                        client = pending.deadClient,
                        // The dying mount's facts, not this replacement's: the
                        // outcome (`resume=`) is the replacement's, the failure
                        // is not.
                        kind = pending.deadKind,
                        positionMs = pending.deathPositionMs,
                        durationMs = pending.durationMs,
                        resume = "client " +
                            (TrailerPlayerLauncher.signingClient(key)
                                ?: "unknown") + " ok",
                        itag = pending.deadItag,
                        attempt = pending.attempt,
                        change = pending.change,
                        chunkOffsetBytes = pending.deadChunkOffsetBytes,
                        chunkTotalBytes = pending.deadChunkTotalBytes
                    )
                }
                trailerMountedSource = source
                heroTrailer = HeroTrailerPlayback(source, startAt)
            } else if (pending != null) {
                // Nothing could sign the replacement - not the classes the
                // ladder excluded, and not the NewPipe/Piped fallback behind
                // them - so the ladder is spent and the line says so rather than
                // leaving the request's own `pending` standing as if it were
                // still in flight.
                //
                // The one thing NOT tried here is a re-sign of the dead class:
                // that is the identical request this whole path exists to stop
                // making (see HeroTrailerRetryPlan). It is planned only when the
                // class table itself is exhausted, which this is not.
                trailerPendingRetry = null
                PoTokenTrace.recordTrailerDeath(
                    videoId = key,
                    client = pending.deadClient,
                    kind = pending.deadKind,
                    positionMs = pending.deathPositionMs,
                    durationMs = pending.durationMs,
                    resume = "none: no other client",
                    itag = pending.deadItag,
                    attempt = pending.attempt,
                    change = pending.change,
                    chunkOffsetBytes = pending.deadChunkOffsetBytes,
                    chunkTotalBytes = pending.deadChunkTotalBytes
                )
            }
        }

        // Leaving the page silences the pooled player. The composable's own
        // cleanup deliberately leaves that to its owner (during a hero
        // crossfade the outgoing instance must not stop the incoming one on the
        // shared player), so the owner is this page.
        DisposableEffect(Unit) {
            onDispose { TrailerPlayerPool.releaseForReuse() }
        }

        // One episode's state, derived once. BOTH layouts read this - the
        // vertical row and the rail card - so a watched tick, a progress
        // fraction, an unaired badge or a spoiler-free mask cannot be right in
        // one and missing from the other. These are the derivations the list
        // row already made; they moved here rather than being copied.
        fun episodeVisual(episode: ResolvedEpisode): EpisodeVisual {
            val started = inProgressByStreamId[episode.streamId] != null ||
                resumeInfo?.episodeStreamId == episode.streamId
            // Watched is the SEASON's watched set or a completed stream id:
            // the set is what the long-press menu marks into and what the
            // trackers deliver, and the id covers a row filed under another id
            // flavor of the same show (see WatchedEpisodeState).
            val isWatched =
                episode.episodeNumber in watchedInSeason ||
                    completedEpisodeIds.contains(episode.streamId)
            return EpisodeVisual(
                hiddenTitle = SpoilerFree.hidesIdentity(
                    enabled = spoilerFreeEnabled,
                    watched = isWatched,
                    started = started
                ),
                isWatched = isWatched,
                unavailable = currentSeason !in staleSeasons &&
                    isEpisodeUnavailable(episode.airDate, today),
                progress = inProgressByStreamId[episode.streamId]
                    ?.let { progressOf(it.positionMs, it.durationMs) }
            )
        }
        var posterMenu by remember { mutableStateOf<PosterMenuTarget?>(null) }
        var mediaImageMenu by remember { mutableStateOf<MediaCardItem?>(null) }
        var viewerPages by remember { mutableStateOf<List<Pair<String, Boolean>>>(emptyList()) }
        var viewerPage by remember { mutableStateOf(0) }
        var selectedReview by remember(detailKey) { mutableStateOf<TmdbReview?>(null) }
        // D4: spoiler-free profiles gate every review preview per card.
        var revealedReviewIds by remember(detailKey) { mutableStateOf(setOf<String>()) }
        val reviewRowState = rememberIdleLazyListState()
        var reviewAnchorId by remember(detailKey) { mutableStateOf<String?>(null) }
        var reviewAnchorScrollPending by remember(detailKey) { mutableStateOf(false) }
        // The review composer, exactly as the TV page keeps it: the dialog owns
        // its text, this body owns open/in-flight/outcome, so a failed post
        // leaves the text where the viewer left it (E2/F4).
        var composeReview by remember(detailKey) { mutableStateOf(false) }
        var composePending by remember(detailKey) { mutableStateOf(false) }
        var composeError by remember(detailKey) { mutableStateOf<TraktCommentOutcome?>(null) }
        var composeSession by remember(detailKey) { mutableStateOf(0) }
        // Same keying rule as `season`: the media row's selected tab belongs to
        // a title, and an unkeyed remember carried title A's tab onto title B.
        var mediaTab by remember(type, id) { mutableStateOf<MediaTab?>(null) }

        // The TV's page-1 reviews plus every extra page the ViewModel fetched
        // in the background, in the same order.
        val bundledReviews = remember(allReviews, tmdbDetail?.reviews) {
            allReviews.ifEmpty { tmdbDetail?.reviews?.results.orEmpty() }
        }
        val reviewLanguage = remember(syncRevision) {
            ReviewLanguageRules.targetLanguage(AppPreferences.getAppLanguage(context)) to
                AppPreferences.getBrowseEnglishOnly(context)
        }
        val rawReviews = remember(
            bundledReviews,
            allReviews,
            reviewListPublished,
            reviewFilteredCount,
            reviewLanguage
        ) {
            val source = if (reviewListPublished) {
                allReviews
            } else if (allReviews.isNotEmpty()) {
                allReviews
            } else {
                ReviewLanguageRules.filterReviews(
                    bundledReviews,
                    reviewLanguage.first,
                    reviewLanguage.second
                ).kept
            }
            source
                .filter { review -> review.content.isNotBlank() }
                .distinctBy { it.id }
        }
        val reviews = if (kidsCeiling != null || kidsBlocked) {
            emptyList()
        } else {
            rawReviews.take(reviewVisibleLimit)
        }
        // A4: header counts painted post-filter cards.
        val reviewPostFilterCount = rawReviews.size
        val reviewCountTotal = maxOf(reviewTotalCount, rawReviews.size)
        val anyReviewLoading = tmdbReviewLeg.loading || traktReviewLeg.loading
        val anyReviewFailed = tmdbReviewLeg.failed || traktReviewLeg.failed
        val reviewLegsPending =
            (!tmdbReviewLeg.loaded && !tmdbReviewLeg.failed) ||
                (!traktReviewLeg.loaded && !traktReviewLeg.failed)
        // B4: phone parity - anchor clears on tab/title entry and starts card 0;
        // scroll only on a user sort/load-more action, never leg publish.
        LaunchedEffect(detailKey, activeTab) {
            reviewAnchorId = null
            reviewAnchorScrollPending = false
            if (activeTab == DetailTab.REVIEWS) {
                runCatching { reviewRowState.scrollToItem(0) }
                ReviewsTrace.noteAnchor(index = 0, scroll = 0)
            }
        }
        fun captureReviewAnchorForUserAction() {
            val visibleId = reviewRowState.layoutInfo.visibleItemsInfo
                .firstOrNull()?.key as? String
            reviewAnchorId = visibleId
            reviewAnchorScrollPending = reviewAnchorId != null
        }
        LaunchedEffect(
            reviews.map { it.id },
            reviewSort,
            reviewVisibleLimit,
            reviewAnchorScrollPending
        ) {
            if (!reviewAnchorScrollPending) return@LaunchedEffect
            val anchor = reviewAnchorId
            if (anchor != null) {
                val index = reviews.indexOfFirst { it.id == anchor }
                if (index >= 0) {
                    runCatching { reviewRowState.scrollToItem(index) }
                    ReviewsTrace.noteAnchor(index = index, scroll = 0)
                }
            }
            reviewAnchorScrollPending = false
        }
        // Whether this profile can post a review (E2/F5). Read once per page
        // composition; returning from the connect page rebuilds the page, which
        // is what re-reads the token it just wrote.
        val composeConnected = remember {
            runCatching {
                viewModel.traktRepository.isConfigured() &&
                    viewModel.traktRepository.hasToken()
            }.getOrDefault(false)
        }
        // The title's other collection entries, minus itself (a part list that
        // includes the title being read draws it twice).
        val collectionParts = remember(collection, tmdbDetail?.id) {
            collection?.parts.orEmpty().filter { it.id != tmdbDetail?.id }
        }

        val mediaVideos = tmdbDetail?.videos?.results.orEmpty()
        // Media parity with TV (F8): Fanart and TVDB artwork append after
        // TMDB's, the same merged projection the TV Media row uses.
        var fanartMediaArt by remember(normalizedType, id) {
            mutableStateOf<com.kennyb1201.kbstream.data.fanart.FanartArt?>(null)
        }
        LaunchedEffect(tmdbDetail?.id, normalizedType) {
            val artId = tmdbDetail?.id ?: return@LaunchedEffect
            val isMovie = normalizedType == "movie"
            val fanartTwin = if (isMovie) {
                artId
            } else {
                runCatching {
                    TmdbRepository.getInstance(context).resolveTvdbId(artId, "series")
                }.getOrNull()
            }
            fanartMediaArt = com.kennyb1201.kbstream.data.fanart.FanartArtRepository
                .getInstance(context)
                .art(
                    kind = if (isMovie) {
                        com.kennyb1201.kbstream.data.fanart.FanartKind.Movie
                    } else {
                        com.kennyb1201.kbstream.data.fanart.FanartKind.Tv
                    },
                    id = fanartTwin
                )
        }
        val mediaResources = androidx.compose.ui.platform.LocalResources.current
        val mediaBackdrops = remember(tmdbDetail?.images, fanartMediaArt, tvdbArt) {
            DetailMediaArt.backdrops(
                tmdb = tmdbDetail?.images?.backdrops.orEmpty(),
                fanart = fanartMediaArt,
                tvdb = tvdbArt,
                title = mediaResources.getString(R.string.detail_media_backdrop)
            )
        }
        val mediaPosters = remember(tmdbDetail?.images, fanartMediaArt, tvdbArt) {
            DetailMediaArt.posters(
                tmdb = tmdbDetail?.images?.posters.orEmpty(),
                fanart = fanartMediaArt,
                tvdb = tvdbArt,
                title = mediaResources.getString(R.string.detail_media_poster)
            )
        }
        val mediaBanners = remember(fanartMediaArt) {
            DetailMediaArt.banners(
                fanartMediaArt,
                title = mediaResources.getString(R.string.detail_media_banner),
                movieArtReason = mediaResources.getString(R.string.detail_media_movie_art_unused)
            )
        }
        val mediaThumbs = remember(fanartMediaArt) {
            DetailMediaArt.thumbs(
                fanartMediaArt,
                title = mediaResources.getString(R.string.detail_media_thumb)
            )
        }
        val mediaClearart = remember(fanartMediaArt) {
            DetailMediaArt.clearart(
                fanartMediaArt,
                title = mediaResources.getString(R.string.detail_media_clearart)
            )
        }
        val mediaCharacterArt = remember(fanartMediaArt) {
            DetailMediaArt.characterArt(
                fanartMediaArt,
                title = mediaResources.getString(R.string.detail_media_character_art)
            )
        }
        val mediaDiscArt = remember(fanartMediaArt) {
            DetailMediaArt.discArt(
                fanartMediaArt,
                title = mediaResources.getString(R.string.detail_media_disc_art),
                discReason = mediaResources.getString(R.string.detail_media_disc_art_unused)
            )
        }
        // The theme video has no still of its own, so its card draws the
        // title's backdrop - the same one the hero shows.
        val mediaThemeArt = remember(tmdbDetail?.backdropPath, initialBackdrop) {
            tmdbDetail?.backdropPath?.takeIf { it.isNotBlank() }
                ?.let { path -> tmdbImage(path, "w780") }
                ?: initialBackdrop
        }
        val mediaTabs = remember(
            mediaVideos, mediaBackdrops, mediaPosters, animeThemes,
            mediaBanners, mediaThumbs, mediaClearart, mediaCharacterArt, mediaDiscArt
        ) {
            DetailMediaRow.tabs(
                mediaVideos.size,
                mediaBackdrops.size,
                mediaPosters.size,
                animeThemes.size,
                mediaBanners.size,
                mediaThumbs.size,
                mediaClearart.size,
                mediaCharacterArt.size,
                mediaDiscArt.size
            )
        }
        // The page shown survives the tab list being rebuilt (a late detail
        // response adds a page); a page that is gone falls back to the first.
        val activeMediaTab = mediaTab?.takeIf { it in mediaTabs } ?: mediaTabs.firstOrNull()
        val mediaCards = remember(
            activeMediaTab,
            mediaVideos,
            mediaBackdrops,
            mediaPosters,
            animeThemes,
            mediaThemeArt,
            mediaBanners,
            mediaThumbs,
            mediaClearart,
            mediaCharacterArt,
            mediaDiscArt
        ) {
            when (activeMediaTab) {
                MediaTab.TRAILERS -> DetailMediaRow.trailers(mediaVideos)
                MediaTab.BACKDROPS -> mediaBackdrops
                MediaTab.POSTERS -> mediaPosters
                MediaTab.BANNERS -> mediaBanners
                MediaTab.THUMBS -> mediaThumbs
                MediaTab.CLEARART -> mediaClearart
                MediaTab.CHARACTER_ART -> mediaCharacterArt
                MediaTab.DISC_ART -> mediaDiscArt
                MediaTab.THEMES -> DetailMediaRow.themes(animeThemes, mediaThemeArt)
                null -> emptyList()
            }
        }
        // The same strip the TV page draws under the overview: MDBList's
        // sources when it answered, TMDB's own score as the fallback chip.
        val ratingSourcesData = remember(mdbListRatings, tmdbDetail?.voteAverage) {
            mdbListRatingSources(
                ratings = mdbListRatings,
                tmdbFallback = tmdbDetail?.voteAverage?.takeIf { it > 0.0 },
                voteCount = tmdbDetail?.voteCount
            )
        }
        val ratingSources = if (kidsBlocked) emptyList() else ratingSourcesData
        // The TV page's NETWORK and PRODUCTION rails: the companies behind the
        // title, each chip opening that company's Studio page. The phone had
        // neither, so a show's channel and a film's studios were unreachable
        // from here.
        val networks = tmdbDetail?.networks.orEmpty()
        val productionCompanies = tmdbDetail?.productionCompanies.orEmpty()
        // ...and the Movie / Show Details block: the same facts the TV page
        // prints as one meta line, laid out as labeled rows for a phone (see
        // MobileDetailFacts.kt, which owns the rules).
        val facts = remember(normalizedType, tmdbDetail, awards) {
            detailFacts(normalizedType, tmdbDetail, awards)
        }

        fun openCollectionPart(part: TmdbCollectionPart) {
            scope.launch {
                val imdbId = viewModel.resolveImdbId(part.id, "movie")
                if (imdbId != null) {
                    onNavigateDetail("movie", imdbId)
                } else {
                    // A press that resolves no IMDb id used to do nothing at
                    // all, which reads as a broken screen rather than a title
                    // TMDB cannot map. Same message as the TV rails.
                    showPillToast(context, "Couldn't open this title")
                }
            }
        }

        fun openRecommendation(item: TmdbRecommendationItem) {
            scope.launch {
                val imdbId = viewModel.resolveImdbId(item.id, type)
                if (imdbId != null) {
                    onNavigateDetail(type, imdbId)
                } else {
                    showPillToast(context, "Couldn't open this title")
                }
            }
        }

        // The same two id flavors the TV rail badges read: the IMDb id this
        // screen resolved for the poster (the one the trackers key on), then
        // the poster's own `tmdb:<n>` one, for a title TMDB has no IMDb id for.
        fun posterIsWatched(tmdbId: Int, mediaType: String, keys: Set<String>): Boolean {
            // The badges' own spelling, not the caller's: the sets are filed
            // under "series::…" while the route says "tv", so a key built from
            // the raw type missed on every show and the rail came up bare. Same
            // mapping as the TV page's `normalizedType`, and the same one the
            // refresh keys its lookups with.
            val type = when (mediaType.lowercase()) {
                "movie", "anime.movie" -> "movie"
                "series", "tv", "show", "anime", "anime.series" -> "series"
                else -> normalizedType
            }
            val imdbId = resolvedPosterIds[viewModel.posterLookupKey(tmdbId, type)]
            return (imdbId != null && viewModel.watchedKey(imdbId, type) in keys) ||
                viewModel.watchedKey(WatchedStatusKeys.tmdbKeyId(tmdbId), type) in keys
        }

        fun isPosterWatched(tmdbId: Int, mediaType: String): Boolean =
            posterIsWatched(tmdbId, mediaType, watchedKeys)

        fun isPosterPartiallyWatched(tmdbId: Int, mediaType: String): Boolean =
            posterIsWatched(tmdbId, mediaType, partialWatchedKeys)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            // TalkBack episode mark announces the new watched state from the
            // existing watched/unwatched label without moving scroll or focus.
            markAnnouncement?.let { announcement ->
                key(markAnnouncementSerial) {
                    Box(
                        modifier = Modifier
                            .size(1.dp)
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = announcement
                            }
                    )
                }
            }
            if (meta == null && tmdbDetail == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (isLoading) {
                        // Shaped like the page that is coming - hero still, then
                        // the rails - instead of a mask-sized spinner that then
                        // jolts everything upward when the page lands
                        // (improvement F1).
                        val posterSize = rememberTouchPosterSize()
                        val skeletonLandscape = rememberTouchLandscape()
                        val skeletonTileWidth = if (skeletonLandscape) {
                            landscapeTileWidth(posterSize.width)
                        } else {
                            posterSize.width
                        }
                        val skeletonTileHeight = if (skeletonLandscape) {
                            landscapeTileHeight(posterSize.width)
                        } else {
                            posterSize.height
                        }
                        val skeletonShape = posterEdgeShape()
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .background(KBSurfaceRaised, KBShapeCard)
                            )
                            KBSkeletonRail(
                                posterWidth = skeletonTileWidth,
                                posterHeight = skeletonTileHeight,
                                horizontalPadding = 16.dp,
                                shape = skeletonShape
                            )
                            KBSkeletonRail(
                                posterWidth = skeletonTileWidth,
                                posterHeight = skeletonTileHeight,
                                horizontalPadding = 16.dp,
                                shape = skeletonShape
                            )
                        }
                    } else {
                        // M4: a bare line of text was a dead end - the viewer
                        // had to back out and re-open the title to try again.
                        // The retry re-runs the load effect above; the
                        // ViewModel decides what that means (a failed load is
                        // never fresh, so it fetches).
                        MobileStatus(
                            title = kbResources.getString(R.string.detail_this_title_could_not_be_loaded),
                            message = error ?: "The details never arrived.",
                            actionLabel = kbResources.getString(R.string.action_try_again),
                            onAction = { detailRetryTick++ }
                        )
                    }
                }
                return@Box
            }

            // ---- the DOWNLOADED badge's title identity (spec §4.4) ----
            //
            // Display only. This page has no download action any more: the
            // phone's only Download lives on the streams picker's long-press
            // menu, which resolves nothing here and needs no 30 s silent
            // window. The badge still answers "is this title already on this
            // phone?", which is worth knowing before streaming it.
            //
            // The episode is the one the Play button would start, resolved by
            // the SAME rule playCurrent uses, so the badge belongs to the
            // episode this page is about to play rather than whichever one is
            // first in the season.
            val downloadResumeHere = targetEpisode != null && resumeInfo?.season == currentSeason
            val downloadEpisode = when {
                normalizedType == "movie" -> null
                downloadResumeHere -> targetEpisode
                else -> seasonEpisodes.firstOrNull()
            }
            val downloadSeason = if (downloadEpisode != null) currentSeason else null
            val downloadEpisodeNumber = downloadEpisode?.episodeNumber
            val downloadMediaKey = DownloadIdentity.mediaKey(id, id)
            val downloadRecord = downloadFor(
                records = downloads,
                mediaKey = downloadMediaKey,
                season = downloadSeason,
                episode = downloadEpisodeNumber
            )

            // The chrome fade (commissioned 2026-10-30 19:59): a playing hero
            // trailer owns the frame, so the title block in the header and the
            // calls to action under it step aside and let the video be the hero.
            //
            // Hoisted to the page rather than animated in each of the two
            // places, so they fade on ONE clock: the buttons live in their own
            // LazyColumn item, and an animation remembered inside that item
            // would replay its 450 ms from full alpha every time the row
            // scrolled back into view mid-trailer.
            //
            // Keyed on PLAYBACK, so ended, failed and stopped all restore the
            // chrome through the same condition. The back button and the
            // trailer's own close mark do not take it - one leaves the page,
            // the other is the only way out of the trailer.
            val heroChrome by animateFloatAsState(
                targetValue = if (heroTrailer != null) 0f else 1f,
                animationSpec = tween(
                    durationMillis = HERO_CHROME_FADE_MS,
                    easing = FastOutSlowInEasing
                )
            )

            // F7a/F7b of the adaptive-layout spec.
            //
            // Medium: the single column is capped at 720dp and centred - 720dp
            // is where an overview paragraph stops being prose and starts being
            // a scan. Compact is untouched (the rule answers 0 and the column
            // fills the window), and the header art is capped with it, being
            // 16:9 of the column.
            //
            // Expanded: list-detail. The header (art, title block, and the CTA
            // row and facts that follow it) sits in a fixed left pane with its
            // own scroll, and the page's sections keep the list on the right.
            // Nothing is duplicated: the header is one lambda called by whichever
            // list is showing it, so the trailer, the hero chrome fade and the
            // season/episode selection stay in the single hoisted state they
            // already had - the panes are layout only.
            // The top-right watch-provider cluster's data: kids profiles omit
            // Rent/Buy, and the answer may arrive late without shifting the
            // list or taking focus (spec 2026-12-17, F1/F3).
            val visibleWatchProviders = remember(watchProviders, kidsCeiling) {
                watchProviders
                    ?.let { if (kidsCeiling != null) it.forKids() else it }
                    ?.takeIf { it.hasProviders() }
            }
            val widthClass = rememberMobileWindowWidthClass()
            val detailColumnCapDp = MobileAdaptiveRules.detailColumnMaxWidthDp(widthClass)
            val twoPane = MobileAdaptiveRules.detailTwoPaneApplies(widthClass)
            val detailHeader: @Composable () -> Unit = {
                MobileDetailHeader(
                    // The other end of the phone's poster -> Detail flight:
                    // the same type/id the card armed on press.
                    type = type,
                    id = id,
                    title = displayName,
                    backdropUrl = heroBackdropUrl,
                    logoUrl = clearLogoUrl,
                    metaLine = detailMetaLine(normalizedType, tmdbDetail, animeIdentity),
                    watchProviders = visibleWatchProviders,
                    trailerPlayback = heroTrailer,
                    trailerMuted = trailerMuted,
                    trailerVideoId = trailerKey,
                    onTrailerProgress = { _, durationMs ->
                        if (durationMs > 0L) trailerDurationMs = durationMs
                    },
                    onTrailerEnded = { stopHeroTrailer() },
                    // A mid-play death asks the ladder for a DIFFERENT
                    // request (see requestTrailerRetry): another client's
                    // URL class first, and an identical re-sign only once,
                    // resumed PAST the position that refused.
                    onTrailerFailed = { positionMs ->
                        // This callback carries no duration (the player
                        // only reports one on the refusal path), so the
                        // skip falls back to its constant unless the
                        // stream's own length makes the chunk span exact.
                        requestTrailerRetry(positionMs, durationMs = 0L)
                    },
                    // A googlevideo 403 that the classifier calls a
                    // refused identity is a property of the URL class that
                    // signed it, not of the video, so it walks the same
                    // ladder - and answers whether a replacement was
                    // requested, exactly as the shared player asks its
                    // owner.
                    // A refused identity walks the IDENTITY ladder, so its
                    // exhaustion blocks the video and its death line names
                    // the resolve's kind - the TV hero's rule, matched.
                    onTrailerRefused = { positionMs, durationMs ->
                        requestTrailerRetry(positionMs, durationMs, identity = true)
                    },
                    onCloseTrailer = { stopHeroTrailer() },
                    onBack = { backDispatcher?.onBackPressed() },
                    chromeAlpha = { heroChrome }
                )
            }
            // The calls to action, in a lambda for the same reason the header is:
            // one body, shown by whichever list is on screen. They read the same
            // hoisted state (heroChrome, the taste signals, the library mark), so
            // the two layouts cannot disagree about what is saved or how far the
            // chrome has faded.
            val detailCta: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            // The same fade as the header's title block, read in
                            // the layer so a frame of it is not a recomposition.
                            // Alpha only: the buttons stay reachable and
                            // announced, exactly as the spec asks.
                            .graphicsLayer { alpha = heroChrome },
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            KBButton(
                                label = playButtonText,
                                modifier = Modifier.weight(1f),
                                // Hold to play from the beginning; a tap still
                                // resumes or plays.
                                onLongClick = { playCurrent(fromStart = true) }
                            ) {
                                playCurrent()
                            }
                            if (normalizedType == "series") {
                                KBButton(
                                    label = stringResource(R.string.picker_shuffle)
                                ) {
                                    scope.launch {
                                        val pick = randomAiredEpisode(
                                            context = context,
                                            showId = id,
                                            showType = type,
                                            excludeSeason = currentSeason,
                                            excludeEpisode = targetEpisode?.episodeNumber
                                        )
                                        if (pick == null) {
                                            playCurrent()
                                            return@launch
                                        }
                                        val randomName = pick.name
                                            ?.takeIf { it.isNotBlank() }
                                        openStreams(
                                            StreamsTarget(
                                                contentType = "series",
                                                streamId = pick.streamId,
                                                title = buildString {
                                                    append("$displayName S${pick.season}")
                                                    append(" E${pick.episode}")
                                                    if (randomName != null) {
                                                        append(" • $randomName")
                                                    }
                                                },
                                                displayName = displayName,
                                                season = pick.season,
                                                episode = pick.episode,
                                                resumePositionMs = 0L,
                                                totalEpisodesInSeason = pick.episodeCount,
                                                runtimeMinutes = pick.runtimeMinutes,
                                                randomEpisodes = true,
                                                year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                                                    ?.take(4)?.toIntOrNull()
                                            ),
                                            overview,
                                            cast
                                        )
                                    }
                                }
                            }
                            // The trailer button plays in the hero above it,
                            // not in the fullscreen player: a second press (or
                            // the hero's own close mark) puts the backdrop
                            // back. Media-row cards still open the full player -
                            // they are the videos themselves, chosen one by one.
                            trailerVideo?.let {
                                KBButton(
                                    label = if (heroTrailer != null) {
                                        kbResources.getString(R.string.detail_stop_trailer)
                                    } else {
                                        kbResources.getString(R.string.detail_trailer)
                                    }
                                ) {
                                    if (heroTrailer != null) {
                                        stopHeroTrailer()
                                    } else {
                                        // A press is a request: bump the counter
                                        // the resolve is keyed on (see above -
                                        // a flag it cleared would cancel it).
                                        // It also starts the ladder over - the
                                        // exclusions belong to the attempt the
                                        // viewer just abandoned.
                                        trailerExcludedClients = emptySet()
                                        trailerIdenticalReplays = 0
                                        trailerResumeAttempts = 0
                                        trailerPendingRetry = null
                                        trailerRequest += 1
                                    }
                                }
                            }

                            // Keep this title, after the trailer exactly as on
                            // TV: the outline bookmark fills in once it is saved,
                            // and the same control takes it back off.
                            val phoneLibraryHost = com.kennyb1201.kbstream.ui.components.LocalPosterMenuHost.current
                            val phoneLibraryActions = com.kennyb1201.kbstream.ui.components
                                .simklStatusActions(
                                    context = context,
                                    target = libraryTarget,
                                    knownStatus = simklKnownStatus,
                                    onPicked = { picked ->
                                        simklKnownStatus = picked
                                        libraryMenu = false
                                    },
                                    onCompleted = {
                                        tmdbDetail?.id?.let { tmdbId ->
                                            viewModel.markPosterWatched(tmdbId, normalizedType)
                                        }
                                    }
                                )
                                .toMenuSemanticsActions() + listOf(
                                KBCustomAction(
                                    label = kbResources.getString(
                                        if (inLibrary) R.string.app_in_library else R.string.app_add_to_library
                                    )
                                ) {
                                    LibraryAdds.toggle(context, libraryTarget) {}
                                },
                                KBCustomAction(
                                    label = kbResources.getString(R.string.app_add_to_list)
                                ) {
                                    phoneLibraryHost.openListPicker(libraryTarget)
                                }
                            )
                            KBCard(
                                onClick = {
                                    val wasSaved = inLibrary
                                    LibraryAdds.toggle(context, libraryTarget) { nowSaved ->
                                        inLibrary = nowSaved
                                        val changed = nowSaved != wasSaved
                                        showPillToast(
                                            context,
                                            when {
                                                changed && nowSaved -> "Added to My List"
                                                changed -> "Removed from My List"
                                                wasSaved -> "Couldn't remove from My List"
                                                else -> "Couldn't add to My List"
                                            }
                                        )
                                    }
                                },
                                // Hold for the title's sheet, where the personal
                                // lists live ("Add to list…").
                                onLongClick = { libraryMenu = true },
                                shape = KBShapePill,
                                modifier = Modifier
                                    .kbCustomActions(phoneLibraryActions)
                                    .size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (inLibrary) {
                                                R.drawable.ic_detail_bookmark_filled
                                            } else {
                                                R.drawable.ic_detail_bookmark_outline
                                            }
                                        ),
                                        // The glyph says it; TalkBack hears it.
                                        contentDescription = if (inLibrary) {
                                            kbResources.getString(R.string.detail_remove_from_my_list)
                                        } else {
                                            kbResources.getString(R.string.detail_add_to_my_list)
                                        },
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }

                        // Taste, in its own row under the action row: PLAY and
                        // TRAILER already take the full width of the one above,
                        // so two more 48dp plates would either squeeze the
                        // primary control or wrap onto a line of their own
                        // anyway. Same plates, same 22dp glyphs, same order as
                        // the TV row: like first, dislike beside it, outline
                        // until the signal lands and filled once it has.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            KBCard(
                                onClick = { pressTaste(TasteSignals.LIKE) },
                                shape = KBShapePill,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (tasteSignal == TasteSignals.LIKE) {
                                                R.drawable.ic_detail_thumb_up_filled
                                            } else {
                                                R.drawable.ic_detail_thumb_up_outline
                                            }
                                        ),
                                        // The glyph alone never says what a
                                        // second press does; TalkBack is told.
                                        contentDescription =
                                            if (tasteSignal == TasteSignals.LIKE) {
                                                kbResources.getString(R.string.detail_liked_tap_to_remove_your_like)
                                            } else {
                                                kbResources.getString(R.string.detail_like_this_title)
                                            },
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            KBCard(
                                onClick = { pressTaste(TasteSignals.DISLIKE) },
                                shape = KBShapePill,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (tasteSignal == TasteSignals.DISLIKE) {
                                                R.drawable.ic_detail_thumb_down_filled
                                            } else {
                                                R.drawable.ic_detail_thumb_down_outline
                                            }
                                        ),
                                        contentDescription =
                                            if (tasteSignal == TasteSignals.DISLIKE) {
                                                kbResources.getString(R.string.detail_disliked_tap_to_remove_your_dislike)
                                            } else {
                                                kbResources.getString(R.string.detail_dislike_this_title)
                                            },
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            // The numeric rating: the same second row the
                            // thumbs live in, and text rather than a glyph -
                            // the plate has to carry the number it would
                            // change.
                            val ratingDesc = tasteRating?.let {
                                stringResource(R.string.detail_rating_current_desc, it)
                            } ?: stringResource(R.string.app_rate_this_title)
                            val ratingText = tasteRating?.let {
                                "$it/10"
                            } ?: stringResource(R.string.detail_rate_short)
                            KBCard(
                                onClick = { ratingDialog = true },
                                shape = KBShapePill,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 16.dp)
                                        .semantics {
                                            contentDescription = ratingDesc
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = ratingText,
                                        color = KBTextHi,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                        // Play on TV (spec 2026-11-13, F3): browse here, watch
                        // there. The phone sends the id and its type only; the TV
                        // resolves the add-on, picks the source and resumes from
                        // ITS stored playhead, through its own Continue Watching
                        // path - this is not a second playback route.
                        //
                        // Drawn only while the TV is connected (spec 2026-11-16,
                        // F2) - not greyed out, absent. The tap still gates on
                        // CONNECTED for the race where the socket drops between
                        // the render and the press.
                        if (remoteConnected) {
                            KBButton(
                                label = kbResources.getString(R.string.detail_play_on_tv),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val sent = remoteClient.playOnTv(id, normalizedType)
                                showPillToast(
                                    context,
                                    if (sent) {
                                        kbResources.getString(R.string.detail_playing_on_tv)
                                    } else {
                                        kbResources.getString(R.string.detail_connect_to_tv_first)
                                    }
                                )
                            }
                        }

                        val ratingHost = LocalPosterMenuHost.current
                        LaunchedEffect(ratingDialog) {
                            if (ratingDialog) {
                                ratingHost.openRating(
                                    target = HideTarget(
                                        title = libraryTarget.title,
                                        mediaType = libraryTarget.mediaType,
                                        posterUrl = libraryTarget.posterUrl,
                                        ids = listOf(libraryTarget.imdbId, libraryTarget.tmdbId?.toString()),
                                        year = libraryTarget.year
                                    ),
                                    invokerKey = "detail_library_button",
                                    onDismiss = { ratingDialog = false }
                                )
                            }
                        }
                        if (
                            normalizedType == "movie" &&
                            resumeInfo?.positionMs?.let { it > 0 } == true
                        ) {
                            KBButton(
                                label = kbResources.getString(R.string.detail_start_over),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                openMovie(fromStart = true)
                            }
                        }

                        // ---- offline download, display only (spec §4.4) ----
                        //
                        // The badge, when the title this page is showing is on
                        // the phone. No action: downloads are started from the
                        // streams picker's long-press menu, and managed on the
                        // Downloads screen in Settings. This page only tells
                        // the viewer the title is already here.
                        if (downloadRecord?.state?.isComplete == true) {
                            DownloadedBadge()
                        }
                    }
            }
            val detailFacts: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MobileSectionTitle(detailFactsTitle(normalizedType == "movie"))
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        facts.forEachIndexed { index, fact ->
                            DetailFactRow(fact)
                            if (index != facts.lastIndex) DetailFactDivider()
                        }
                    }
                }
            }
            // One list state per pane, hoisted ABOVE the branch: crossing 840dp
            // must not throw away where the viewer was reading. The section list
            // keeps its index across the change, and the header has left it, so
            // the same index lands one section below where it was - the spec asks
            // for an approximate position, not a jump back to the top.
            val leftPaneState = rememberIdleLazyListState()
            LaunchedEffect(detailKey) { leftPaneState.scrollToItem(0) }
            // One scroll state per tab, keyed by detail, so switching tabs and
            // returning restores each tab's own scroll position.
            val sectionListStates = remember(detailKey) {
                mutableMapOf<DetailTab, LazyListState>()
            }
            val sectionListState = sectionListStates.getOrPut(activeTab) {
                LazyListState()
            }
            LaunchedEffect(sectionListState) {
                snapshotFlow { sectionListState.isScrollInProgress }
                    .collect { scrolling ->
                        if (scrolling) tabChosenByViewer = true
                    }
            }
            BackHandler(
                enabled = sectionListState.firstVisibleItemIndex > 0 ||
                    sectionListState.firstVisibleItemScrollOffset > 0
            ) {
                scope.launch {
                    runCatching { sectionListState.scrollToItem(0) }
                }
            }
            LaunchedEffect(
                mobileJumpEpisode,
                activeTab,
                currentSeason,
                loadedSeason,
                episodesLoading,
                seasonEpisodes
            ) {
                val jump = mobileJumpEpisode ?: return@LaunchedEffect
                if (activeTab != DetailTab.EPISODES) return@LaunchedEffect
                if (currentSeason != jump.first || loadedSeason != jump.first || episodesLoading) {
                    return@LaunchedEffect
                }
                val target = seasonEpisodes.firstOrNull { it.episodeNumber == jump.second }
                if (target == null) {
                    mobileJumpEpisode = null
                    return@LaunchedEffect
                }
                if (!episodeRail) {
                    val targetKey = episodeRowKey(id, currentSeason, jump.second)
                    runCatching { sectionListState.scrollToItem(0) }
                    delay(60)
                    var attempts = 0
                    var found = false
                    while (!found && attempts < 40) {
                        val info = sectionListState.layoutInfo
                        found = info.visibleItemsInfo.any { it.key == targetKey }
                        if (found) break
                        val last = info.visibleItemsInfo.lastOrNull()?.index ?: break
                        if (last >= info.totalItemsCount - 1) break
                        runCatching { sectionListState.scrollToItem(last + 1) }
                        delay(40)
                        attempts++
                    }
                }
                mobileJumpEpisode = null
            }
            Row(
                modifier = Modifier.fillMaxSize(),
                // The capped single column is centred by the row itself, which
                // is also how the two-pane row lays its children out - one
                // arrangement, no per-branch alignment.
                horizontalArrangement = Arrangement.Center
            ) {
            if (twoPane) {
                LazyColumn(
                    modifier = Modifier
                        .width(MobileAdaptiveRules.DETAIL_LEFT_PANE_WIDTH_DP.dp)
                        .fillMaxHeight()
                        .mobileScrollbar(leftPaneState),
                    state = leftPaneState,
                    contentPadding = PaddingValues(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    item(key = "header") { detailHeader() }
                    item(key = "cta") { detailCta() }
                    // Same condition as the single-column list: with no facts
                    // the section is absent, not an empty title.
                    if (facts.isNotEmpty()) {
                        item(key = "facts") { detailFacts() }
                    }
                }
            }
            LazyColumn(
                modifier = if (twoPane) {
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .mobileScrollbar(sectionListState)
                } else {
                    Modifier
                        .fillMaxHeight()
                        .then(
                            if (detailColumnCapDp > 0) {
                                Modifier.widthIn(max = detailColumnCapDp.dp)
                            } else {
                                Modifier
                            }
                        )
                        .fillMaxWidth()
                        .mobileScrollbar(sectionListState)
                },
                // The page is the longest list on the phone and had no state at
                // all, so scrolling into its lower half paid every section's
                // first composition on the landing frame (spec 2026-11-18, F4).
                // Hoisted above the two-pane branch, so unfolding does not read
                // as a jump back to the top of the page.
                state = sectionListState,
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                if (!twoPane) {
                    item(key = "header") { detailHeader() }
                }

                if (!twoPane) {
                    item(key = "cta") { detailCta() }
                }

                // The title's tags, directly under the calls to action where
                // the meta line's genre list used to sit: a genre or a keyword
                // is a control here, not a caption, and each one opens its Tag
                // page exactly as the TV chip does.
                if (
                    activeTab == DetailTab.DETAILS &&
                    (genreChips.isNotEmpty() || keywords.isNotEmpty())
                ) {
                    item(key = "tags") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (genreChips.isNotEmpty()) {
                                LazyRow(
                                    state = rememberIdleLazyListState(),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(
                                        genreChips,
                                        key = { it.key },
                                        contentType = { "genre" }
                                    ) { genre ->
                                        TouchLinkChip(
                                            label = genre.name,
                                            semanticsLabel = if (genre.navigable) {
                                                "Browse genre ${genre.name}"
                                            } else {
                                                "Genre ${genre.name}"
                                            },
                                            onClick = if (genre.navigable) {
                                                {
                                                    if (genre.id > 0) {
                                                        onNavigateTag(genre.id, genre.name, false)
                                                    }
                                                }
                                            } else {
                                                null
                                            }
                                        )
                                    }
                                }
                            }
                            if (keywords.isNotEmpty()) {
                                LazyRow(
                                    state = rememberIdleLazyListState(),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(
                                        keywords,
                                        key = { "keyword:" + it.id },
                                        contentType = { "keyword" }
                                    ) { keyword ->
                                        TouchLinkChip(
                                            // The TV keyword chip's own mark: a
                                            // keyword is a tag, not a genre.
                                            label = stringResource(
                                                R.string.detail_hash_name,
                                                keyword.name
                                            ),
                                            emphasized = false,
                                            semanticsLabel = "Browse keyword ${keyword.name}",
                                            onClick = {
                                                if (keyword.id > 0) {
                                                    onNavigateTag(keyword.id, keyword.name, true)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Phone tab strip: same order and labels as TV, series-only.
                item(key = "detailtabs") {
                    LazyRow(
                        state = rememberIdleLazyListState(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            availableTabs,
                            key = { it },
                            contentType = { "detail-tab" }
                        ) { tab ->
                            TouchChoiceChip(
                                label = stringResource(tab.labelRes),
                                selected = tab == activeTab,
                                onClick = {
                                    activeTab = tab
                                    tabChosenByViewer = true
                                    DetailTabMemory.record(detailKey, tab)
                                }
                            )
                        }
                    }
                }

                if (activeTab == DetailTab.RATINGS) {
                    if (!ratingsHasScores) {
                        item(key = "ratings-empty-first") {
                            Text(
                                text = DetailTabChain.placeholder(
                                    DetailTab.RATINGS,
                                    isLoading || episodesLoading ||
                                        ratingsSeasonLoading.isNotEmpty()
                                ).orEmpty(),
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                    item(key = "ratings-grid") {
                        DetailRatingsPhone(
                            detailKey = detailKey,
                            columns = ratingsColumns,
                            source = ratingsSource,
                            imdbRatings = episodeRatings,
                            malRatings = episodeMalRatings,
                            today = today,
                            episodesBySeason = ratingsEpisodesBySeason,
                            onRequestSeason = { seasonNumber ->
                                viewModel.loadRatingsSeasonEpisodes(seasonNumber)
                            },
                            spoilerFree = spoilerFreeEnabled,
                            parentId = id,
                            completedEpisodeIds = completedEpisodeIds,
                            watchedEpisodeKeys = watchedEpisodeKeys,
                            simklWatchedEpisodes = simklWatchedEpisodes,
                            startedStreamIds = startedStreamIds,
                            onLongPress = { seasonNumber, episodeNumber ->
                                openRatingEpisodeMenu(seasonNumber, episodeNumber)
                            },
                            onSelectionMoved = { ratingsPendingMenu = null },
                            onPlayCell = { seasonNumber, episodeNumber ->
                                ratingsEpisodesBySeason[seasonNumber]
                                    ?.firstOrNull { it.episodeNumber == episodeNumber }
                                    ?.let { openEpisode(it, seasonNumber) }
                            },
                            onPlayCellManually = { seasonNumber, episodeNumber ->
                                ratingsEpisodesBySeason[seasonNumber]
                                    ?.firstOrNull { it.episodeNumber == episodeNumber }
                                    ?.let { openEpisode(it, seasonNumber, manual = true) }
                            },
                            onToggleCellWatched = { seasonNumber, episodeNumber, watched ->
                                val streamId = ratingsEpisodesBySeason[seasonNumber]
                                    ?.firstOrNull { it.episodeNumber == episodeNumber }
                                    ?.streamId
                                if (watched) {
                                    viewModel.markEpisodeUnwatched(
                                        seasonNumber,
                                        episodeNumber
                                    )
                                } else {
                                    viewModel.markEpisodeWatched(
                                        seasonNumber,
                                        episodeNumber,
                                        streamId
                                    )
                                }
                            },
                            onGoToEpisode = { seasonNumber, episodeNumber ->
                                jumpToRatingEpisode(seasonNumber, episodeNumber)
                            },
                            loadingSeasons = ratingsSeasonLoading
                        )
                    }
                }

                if (activeTab == DetailTab.DETAILS) {
                    overview?.takeIf { it.isNotBlank() }?.let { text ->
                        item(key = "overview") {
                            var expanded by remember(text) { mutableStateOf(false) }
                            var overflowing by remember(text) { mutableStateOf(false) }
                            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                Text(
                                    text = text,
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = if (expanded) Int.MAX_VALUE else 6,
                                    overflow = TextOverflow.Ellipsis,
                                    onTextLayout = { result ->
                                        if (!expanded && result.hasVisualOverflow) {
                                            overflowing = true
                                        }
                                    }
                                )
                                if (overflowing || expanded) {
                                    Text(
                                        text = stringResource(
                                            if (expanded) R.string.actor_view_less
                                            else R.string.actor_view_more
                                        ),
                                        color = KBAccentText,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier
                                            .clickable { expanded = !expanded }
                                            .padding(vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Critic/audience scores, right under the overview exactly as
                // on the TV page. The phone page never read this flow, so an
                // MDBList account's ratings were missing here while the TV
                // showed them.
                if (activeTab == DetailTab.DETAILS &&
                    !kidsBlocked &&
                    (ratingSources.isNotEmpty() || tvdbScore != null)
                ) {
                    item(key = "ratings") {
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            MobileRatingsStrip(
                                sources = ratingSources,
                                tvdbScore = tvdbScore,
                                preferAnime = viewModel.knownAnimeTitle(),
                                cachedAgeDays = com.kennyb1201.kbstream.data.mdblist.ratingsCacheAgeDays(mdbListRatings?.fetchedAtMs)
                            )
                        }
                    }
                }

                if (activeTab == DetailTab.EPISODES &&
                    normalizedType != "movie" &&
                    seasons.isEmpty()
                ) {
                    // B3: phone parity with TV's seasons-empty placeholder and
                    // its RETRY (a failed/empty detail reload).
                    val loadingPlaceholder = isLoading || episodesLoading
                    item(key = "seasonsempty") {
                        MobileStatus(
                            message = kbResources.getString(
                                if (loadingPlaceholder) {
                                    R.string.detail_placeholder_episodes_loading
                                } else {
                                    R.string.detail_placeholder_episodes_empty
                                }
                            ),
                            actionLabel = if (loadingPlaceholder) {
                                null
                            } else {
                                kbResources.getString(R.string.action_try_again)
                            },
                            onAction = if (loadingPlaceholder) {
                                null
                            } else {
                                {
                                    viewModel.invalidateDetailFreshnessForRetry()
                                    detailRetryTick++
                                }
                            }
                        )
                    }
                }

                if (activeTab == DetailTab.EPISODES &&
                    normalizedType != "movie" &&
                    seasons.isNotEmpty()
                ) {
                    // The season POSTERS (spec 2026-11-15, the poster season
                    // picker): the "Episodes" heading and the season chips are
                    // gone. Each season is its own poster with a caption under
                    // it - tap to select and load, long press for the season
                    // menu - the same row the TV page draws, touch-sized.
                    item(key = "seasons") {
                        LazyRow(
                            state = rememberIdleLazyListState(),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                seasons,
                                key = { it.seasonNumber },
                                contentType = { "season" }
                            ) { summary ->
                                val seasonNumber = summary.seasonNumber
                                // Announced-but-unreleased seasons (spec audit
                                // 2026-11-18, Detail M3): the TV page dims them
                                // and explains the premiere date; the phone drew
                                // them as ordinary seasons and answered a tap
                                // with "No episodes found for this season."
                                val seasonPremiere = summary.airDate
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { raw ->
                                        runCatching { LocalDate.parse(raw) }.getOrNull()
                                    }
                                val seasonUnreleased =
                                    seasonPremiere?.isAfter(today) == true
                                // ...and the caption follows the TV page's own
                                // rules (Detail L3): SPECIALS for season 0, an
                                // own name uppercased, an unreleased season
                                // naming its year.
                                val ownName = summary.name?.takeIf { it.isNotBlank() }
                                val seasonLabel = when {
                                    seasonNumber == 0 -> "SPECIALS"
                                    ownName != null -> ownName.uppercase(Locale.US)
                                    seasonUnreleased ->
                                        "SEASON $seasonNumber \u00b7 ${seasonPremiere?.year}"
                                    else -> "SEASON $seasonNumber"
                                }
                                // Resolved lazily as the item composes, so a
                                // 13-season show asks for the posters it draws
                                // and the rest as they scroll in.
                                val posterUrl = rememberSeasonPoster(
                                    season = seasonNumber,
                                    resolver = seasonPosterResolver,
                                    tvdbFallback = tvdbSeasonPosters[seasonNumber]
                                )
                                // Stable per-tile handlers (perf spec
                                // 2026-11-22, item 4 remainder): the season
                                // row used to rebuild both closures per pass,
                                // so no tile could skip.
                                val seasonClick = remember(seasonNumber) {
                                    {
                                        season = seasonNumber
                                        viewModel.loadEpisodesForSeason(
                                            seasonNumber
                                        )
                                    }
                                }
                                val seasonLongClick = remember(
                                    seasonNumber,
                                    seasonLabel
                                ) {
                                    {
                                        seasonMenu = SeasonMenuTarget(
                                            seasonNumber = seasonNumber,
                                            seasonName = seasonLabel
                                        )
                                    }
                                }
                                val seasonNumbers = seasonNumbersFor(seasonNumber).orEmpty()
                                val seasonWatched = watchedSeasonSet(seasonNumber)
                                val seasonIsWatched = MobileDetailRules.allWatched(
                                    seasonNumbers,
                                    seasonWatched
                                )
                                val seasonSemantics = seasonMenuActions(
                                    context = context,
                                    seasonName = seasonLabel,
                                    isSeasonWatched = seasonIsWatched,
                                    wholeSeriesWatched = wholeSeriesWatched,
                                    simklPageUrl = simklPageUrl,
                                    onToggleSeason = {
                                        if (seasonIsWatched) {
                                            viewModel.markSeasonUnwatched(seasonNumber, seasonNumbers)
                                        } else {
                                            viewModel.markSeasonWatched(seasonNumber, seasonNumbers)
                                        }
                                    },
                                    onToggleSeries = {
                                        if (wholeSeriesWatched) {
                                            viewModel.markSeriesUnwatched()
                                        } else {
                                            viewModel.markSeriesWatched(wholeSeriesEpisodeNumbers)
                                        }
                                    },
                                    onSimklOpened = {},
                                    onRateSeason = {
                                        seasonRateTarget = seasonNumber to seasonLabel
                                    }
                                ).toMenuSemanticsActions()
                                Box(
                                    modifier = Modifier
                                        .combinedClickable(
                                            onClick = seasonClick,
                                            onLongClick = seasonLongClick
                                        )
                                        .kbCustomActions(seasonSemantics)
                                        .padding(vertical = 4.dp)
                                ) {
                                    SeasonPosterArt(
                                        posterUrl = posterUrl,
                                        caption = seasonLabel,
                                        posterWidth = 72.dp,
                                        selected = seasonNumber == currentSeason,
                                        // Dimmed while it is still to come, exactly
                                        // as the TV row draws it (Detail M3).
                                        available = !seasonUnreleased,
                                        // A touch surface has no focus state:
                                        // the tap is the press, as it was for
                                        // the chip.
                                        focused = false,
                                        surface = "phone"
                                    )
                                }
                            }
                        }
                    }

                    // The numbering the cards below are in, beside the season
                    // posters and above the episodes - the TV page's own row.
                    // Draws nothing unless the show really has an alternate
                    // order (F2).
                    if (episodeOrders.size > 1) {
                        item(key = "episode-order") {
                            EpisodeOrderSection(
                                options = episodeOrders,
                                selected = episodeOrder,
                                busy = episodeOrderBusy,
                                onSelect = { type ->
                                    viewModel.selectEpisodeOrder(type)
                                },
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    } else if (tvdbAttribution) {
                        item(key = "tvdb-attribution") {
                            TvdbAttributionLine(Modifier.padding(top = 8.dp))
                        }
                    }
                    // F20: labelled estimate from episode runtimes.
                    if (!tvdbBingeText.isNullOrBlank()) {
                        item(key = "tvdb-binge-estimate") {
                            Text(
                                text = tvdbBingeText.orEmpty(),
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 6.dp
                                )
                            )
                        }
                    }

                    // The selected season's premiere date, when TMDB says it is
                    // still to come (Detail M3): the branch below explains it
                    // instead of claiming the season has no episodes.
                    val selectedSeasonPremiere = seasons
                        .firstOrNull { it.seasonNumber == currentSeason }
                        ?.airDate
                        ?.takeIf { it.isNotBlank() }
                        ?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
                        ?.takeIf { it.isAfter(today) }

                    // M3 (release-readiness audit, 2026-11-10): the TV page's
                    // three episode statuses, which this page never rendered.
                    // A failed season load painted NOTHING under the
                    // "Episodes" title, so "couldn't load" and "this season
                    // has no episodes" were the same blank area, and there was
                    // no way to retry either one. Same order as the TV list:
                    // loading, error, empty.
                    when {
                        episodesLoading -> item(key = "episodesloading") {
                            MobileStatus(message = kbResources.getString(R.string.detail_loading_episodes))
                        }
                        episodeError != null -> item(key = "episodeserror") {
                            // B4: one error string from the ViewModel, one text
                            // on screen; no duplicated title + message.
                            MobileStatus(
                                message = episodeError.orEmpty(),
                                actionLabel = kbResources.getString(R.string.action_try_again),
                                onAction = {
                                    viewModel.retryEpisodesForSeason(currentSeason)
                                }
                            )
                        }
                        // The TV page intercepts an unreleased season BEFORE
                        // the list and names its date (Detail M3); the phone
                        // said "no episodes found", which reads as a broken
                        // season rather than one that has not started.
                        selectedSeasonPremiere != null ->
                            item(key = "seasonunavailable") {
                                MobileStatus(
                                    title = stringResource(
                                        R.string.detail_season_airs_soon,
                                        currentSeason
                                    ),
                                    message = stringResource(
                                        R.string.detail_premieres_date_message,
                                        selectedSeasonPremiere.format(
                                            java.time.format.DateTimeFormatter.ofPattern(
                                                "MMM d, yyyy",
                                                Locale.US
                                            )
                                        )
                                    )
                                )
                            }
                        seasonEpisodes.isEmpty() -> item(key = "episodesempty") {
                            // B1: typed-empty copy and RETRY on every branch.
                            MobileStatus(
                                message = kbResources.getString(
                                    episodeListingMessageRes(episodeListingState)
                                ),
                                actionLabel = kbResources.getString(R.string.action_try_again),
                                onAction = {
                                    viewModel.retryEpisodesForSeason(currentSeason)
                                }
                            )
                        }
                    }

                    if (episodeRail) {
                        // The sideways rail: the television's episode card,
                        // the touch twin of it, filled from the same
                        // `episodeVisual` the list row below reads.
                        item(key = "episodeRail") {
                            KBEpisodeRailTouch(
                                episodes = seasonEpisodes,
                                // Keyed by the episode, not the file that holds
                                // it: streamId is file numbering, so a show
                                // whose files carry two segments gives two rows
                                // one key and Compose throws on the duplicate.
                                // Same identity as the TV rail (episodeRowKey)
                                // and the list branch below.
                                key = { episode ->
                                    episodeRowKey(id, currentSeason, episode.episodeNumber)
                                }
                            ) { episode ->
                                val visual = episodeVisual(episode)
                                // Stable per-row handlers (perf spec
                                // 2026-11-22, item 4 remainder): a season rail
                                // hands its rows fresh closures otherwise, and
                                // the callbacks are read at press time. A local
                                // function is not a value, so the trait carries
                                // the call.
                                val currentOpenEpisode =
                                    rememberUpdatedState<(ResolvedEpisode, Int) -> Unit> {
                                        ep, epSeason -> openEpisode(ep, epSeason)
                                    }
                                val episodeClick = remember(episode, currentSeason) {
                                    {
                                        currentOpenEpisode.value(
                                            episode,
                                            currentSeason
                                        )
                                    }
                                }
                                val episodeLongClick =
                                    remember(episode, currentSeason) {
                                        {
                                            episodeMenu = EpisodeMenuTarget(
                                                episode,
                                                currentSeason
                                            )
                                        }
                                    }
                                KBEpisodeRailCardTouch(
                                    episode = episode,
                                    hiddenTitle = visual.hiddenTitle,
                                    isWatched = visual.isWatched,
                                    unavailable = visual.unavailable,
                                    progress = visual.progress,
                                    // The TV card's own formatter, so the
                                    // date reads the same on both screens.
                                    airDate = episode.airDate
                                        ?.let { formatEpisodeAirDate(it) },
                                    imdbRating = episodeRatings[currentSeason]
                                        ?.get(episode.episodeNumber),
                                    malRating = episodeMalRatings[currentSeason]
                                        ?.get(episode.episodeNumber),
                                    onClick = episodeClick,
                                    onLongClick = episodeLongClick,
                                    semanticsActions = com.kennyb1201.kbstream.ui.detail.episodeRowSemanticsActions(
                                        context = context,
                                        viewModel = viewModel,
                                        season = currentSeason,
                                        episode = episode.episodeNumber,
                                        streamId = episode.streamId,
                                        isWatched = visual.isWatched,
                                        onSemanticsMark = { _, _, _, announcement ->
                                            markAnnouncementSerial += 1
                                            markAnnouncement = announcement
                                        }
                                    ) + com.kennyb1201.kbstream.ui.detail.episodePlayManuallySemantics(
                                        context = context,
                                        onClick = episodeClick
                                    )
                                )
                            }
                        }
                    } else {
                        items(
                            seasonEpisodes,
                            // NOT the stream id: it is the FILE that holds the
                            // episode and is shared by every episode of a
                            // segmented show, so two rows carried one key and
                            // LazyColumn threw "Key ... was already used" -
                            // the crash the TV rail already fixed with
                            // episodeRowKey.
                            key = { episode ->
                                episodeRowKey(id, currentSeason, episode.episodeNumber)
                            },
                            contentType = { "episode" }
                        ) { episode ->
                            val visual = episodeVisual(episode)
                            // Stable per-row handlers and modifier (perf spec
                            // 2026-11-22, item 4 remainder).
                            val currentOpenEpisode =
                                rememberUpdatedState<(ResolvedEpisode, Int) -> Unit> {
                                    ep, epSeason -> openEpisode(ep, epSeason)
                                }
                            val listEpisodeClick = remember(episode, currentSeason) {
                                {
                                    currentOpenEpisode.value(episode, currentSeason)
                                }
                            }
                            val listEpisodeLongClick =
                                remember(episode, currentSeason) {
                                    {
                                        episodeMenu = EpisodeMenuTarget(
                                            episode,
                                            currentSeason
                                        )
                                    }
                                }
                            // A season switch replaces the list; the survivor
                            // rows fade in and step where they belong instead
                            // of the page cutting.
                            val listRowModifier = kbAnimateItem()
                            EpisodeRow(
                                episode = episode,
                                listedSeason = currentSeason,
                                hiddenTitle = visual.hiddenTitle,
                                isWatched = visual.isWatched,
                                unavailable = visual.unavailable,
                                progress = visual.progress,
                                imdbRating = episodeRatings[currentSeason]
                                    ?.get(episode.episodeNumber),
                                malRating = episodeMalRatings[currentSeason]
                                    ?.get(episode.episodeNumber),
                                // Stable per-row handlers, the same rule the
                                // rail above follows.
                                onClick = listEpisodeClick,
                                onLongClick = listEpisodeLongClick,
                                semanticsActions = com.kennyb1201.kbstream.ui.detail.episodeRowSemanticsActions(
                                    context = context,
                                    viewModel = viewModel,
                                    season = currentSeason,
                                    episode = episode.episodeNumber,
                                    streamId = episode.streamId,
                                    isWatched = visual.isWatched,
                                    onSemanticsMark = { _, _, _, announcement ->
                                        markAnnouncementSerial += 1
                                        markAnnouncement = announcement
                                    }
                                ) + com.kennyb1201.kbstream.ui.detail.episodePlayManuallySemantics(
                                    context = context,
                                    onClick = listEpisodeClick
                                ),
                                modifier = listRowModifier
                            )
                        }
                    }
                }

                if (activeTab == DetailTab.CAST && cast.isNotEmpty()) {
                    item(key = "cast") {
                        // Round four F5: the cast row's next portraits, decoded
                        // before the thumb reaches them. Hoisted out of `items` so
                        // the warm and the row read the SAME deduped list - a
                        // different list would warm cards that are not there - and
                        // sized at the 64dp avatar AsyncImage actually draws, not
                        // at the 84dp column that holds the caption too.
                        val credits = tmdbDetail?.credits
                        val mainWriter = credits?.writers()
                            .orEmpty()
                            .distinctBy { it.id }
                            .firstOrNull()
                        val leadDirector = credits?.director()
                        val castRow = remember(cast, credits) {
                            buildList {
                                mainWriter?.let { writer ->
                                    add(
                                        TmdbCastMember(
                                            id = writer.id,
                                            name = writer.name,
                                            character = "Writer",
                                            profilePath = writer.profilePath
                                        )
                                    )
                                }
                                leadDirector?.takeIf { it.id != mainWriter?.id }?.let { director ->
                                    add(
                                        TmdbCastMember(
                                            id = director.id,
                                            name = director.name,
                                            character = "Director",
                                            profilePath = director.profilePath
                                        )
                                    )
                                }
                                addAll(cast.distinctBy { it.id to it.character.orEmpty() })
                            }.take(25)
                        }
                        val crewRowCount =
                            (if (mainWriter != null) 1 else 0) +
                                (if (leadDirector != null && leadDirector.id != mainWriter?.id) 1 else 0)
                        val castRowState = rememberIdleLazyListState()
                        val castDensity = LocalDensity.current
                        WarmRowAhead(
                            state = castRowState,
                            count = castRow.size,
                            sizePx = with(castDensity) {
                                val side = 80.dp.roundToPx()
                                IntSize(side, side)
                            }
                        ) { index ->
                            castRow.getOrNull(index)?.let { member ->
                                member.profilePath?.let { path ->
                                    TmdbRepository.PROFILE_BASE + path
                                } ?: member.tvdbImageUrl
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MobileSectionTitle(kbResources.getString(R.string.detail_tab_cast))
                            LazyRow(
                                state = castRowState,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                // One row per (person, character): TMDB repeats a
                                // performer who plays two roles in one title
                                // (routine for animation voice casts), and the
                                // bare id made LazyRow throw — the page was
                                // unopenable for those titles. Same composite
                                // key as the TV cast rail.
                                itemsIndexed(
                                    // The key's own identity, deduped: two
                                    // identical credit rows (TMDB does repeat
                                    // one (id, character) pair) still shared a
                                    // key and threw from LazyRow even though
                                    // two ROLES no longer did. Built above so the
                                    // warm reads the identical list.
                                    castRow,
                                    key = { _, member ->
                                        "person${member.id}${member.character.orEmpty()}"
                                    },
                                    contentType = { _, _ -> "cast" }
                                ) { index, member ->
                                    val crew = index < crewRowCount
                                    CastTile(
                                        member = member,
                                        onClick = {
                                            onNavigateActor(
                                                member.id,
                                                if (crew) ActorEntryRole.CREW
                                                else ActorEntryRole.CAST,
                                                if (crew) {
                                                    tmdbDetail?.id?.let { tmdbId ->
                                                        actorTitleEntryKey(normalizedType, tmdbId)
                                                    }
                                                } else {
                                                    null
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (activeTab == DetailTab.CAST && cast.isEmpty()) {
                    item(key = "castempty") {
                        MobileStatus(
                            message = DetailTabChain.placeholder(
                                DetailTab.CAST,
                                isLoading
                            ).orEmpty()
                        )
                    }
                }

                // A series names its network(s); every title names its
                // production companies. Both are the TV page's own rails, in
                // its own order, with the chip that opens the Studio page.
                if (activeTab == DetailTab.DETAILS &&
                    normalizedType != "movie" &&
                    networks.isNotEmpty()
                ) {
                    item(key = "networks") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MobileSectionTitle("Networks")
                            LazyRow(
                                state = rememberIdleLazyListState(),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(
                                    networks,
                                    key = { "network:" + it.id },
                                    contentType = { "network" }
                                ) { network ->
                                    TouchStudioChip(
                                        name = network.name,
                                        logoPath = network.logoPath,
                                        onClick = {
                                            if (network.id > 0) {
                                                onNavigateStudio(network.id, network.name, true)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (activeTab == DetailTab.DETAILS && productionCompanies.isNotEmpty()) {
                    item(key = "production") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MobileSectionTitle("Production")
                            LazyRow(
                                state = rememberIdleLazyListState(),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(
                                    productionCompanies,
                                    key = { "company:" + it.id },
                                    contentType = { "company" }
                                ) { company ->
                                    TouchStudioChip(
                                        name = company.name,
                                        logoPath = company.logoPath,
                                        onClick = {
                                            if (company.id > 0) {
                                                onNavigateStudio(company.id, company.name, false)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // The facts block, after the companies: Status (series only),
                // Release Info, Runtime, Certification, Origin Country.
                if (activeTab == DetailTab.DETAILS && facts.isNotEmpty()) {
                    if (!twoPane) {
                        item(key = "facts") { detailFacts() }
                    }
                }

                // The collection is derived above, with the rest of the page
                // state (a `remember` cannot live in the list DSL).
                if (activeTab == DetailTab.MORE_LIKE_THIS &&
                    collectionParts.isNotEmpty() && collection != null
                ) {
                    item(key = "collection") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MobileSectionTitle(
                                collection?.name ?: "Collection"
                            )
                            LazyRow(
                                state = rememberIdleLazyListState(),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(
                                    collectionParts,
                                    key = { "part:" + it.id },
                                    contentType = { "part" }
                                ) { part ->
                                    // Shape follows Settings' global landscape
                                    // switch, as it does on every catalog row -
                                    // and its size follows Settings' Poster Size.
                                    val partSize = rememberTouchPosterSize()
                                    val tileWidth = rememberPosterTileWidth(partSize.width)
                                    Column(
                                        modifier = Modifier.width(tileWidth),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        TouchGlobalPosterCard(
                                            posterUrl = part.posterPath
                                                ?.let { TmdbRepository.POSTER_BASE + it },
                                            contentDescription = part.title,
                                            isWatched = isPosterWatched(part.id, "movie"),
                                            isPartiallyWatched =
                                                isPosterPartiallyWatched(part.id, "movie"),
                                            onClick = { openCollectionPart(part) },
                                            onLongClick = {
                                                posterMenu = PosterMenuTarget(
                                                    tmdbId = part.id,
                                                    mediaType = "movie",
                                                    name = part.title.orEmpty(),
                                                    posterUrl = part.posterPath?.let {
                                                        TmdbRepository.POSTER_BASE + it
                                                    }
                                                )
                                            },
                                            artId = part.id.toString(),
                                            artType = "movie",
                                            posterWidth = partSize.width,
                                            posterHeight = partSize.height
                                        )
                                        // The caption block every other poster
                                        // row on the phone has always drawn;
                                        // this rail was the one that omitted
                                        // it, so its title/rating/year toggles
                                        // looked broken.
                                        TouchPosterCaptions(
                                            title = part.title ?: part.name ?: "Untitled",
                                            year = part.releaseDate?.take(4),
                                            rating = part.voteAverage,
                                            modifier = Modifier.width(tileWidth)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val recommendations =
                    (recommendationsFlow ?: tmdbDetail?.recommendations)
                        ?.results
                        .orEmpty()
                if (activeTab == DetailTab.MORE_LIKE_THIS && recommendations.isNotEmpty()) {
                    item(key = "recommendations") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MobileSectionTitle(
                                kbResources.getString(R.string.detail_tab_more_like_this)
                            )
                            LazyRow(
                                state = rememberIdleLazyListState(),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(
                                    recommendations.take(20),
                                    key = { "rec:" + it.id },
                                    contentType = { "recommendation" }
                                ) { item ->
                                    RecommendationTile(
                                        modifier = Modifier.then(kbAnimateItem()),
                                        item = item,
                                        mediaType = normalizedType,
                                        isWatched = isPosterWatched(item.id, normalizedType),
                                        isPartiallyWatched =
                                            isPosterPartiallyWatched(item.id, normalizedType),
                                        onClick = { openRecommendation(item) },
                                        onLongClick = {
                                            posterMenu = PosterMenuTarget(
                                                tmdbId = item.id,
                                                mediaType = normalizedType,
                                                name = item.title
                                                    ?: item.name
                                                    ?: "",
                                                posterUrl = item.posterPath?.let {
                                                    TmdbRepository.POSTER_BASE + it
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Reviews sit after the collection and More Like This, in the
                // order the television paints them (see DetailRow): the reviews
                // are an addendum to a title the viewer has already decided
                // about, while those two rails are how they find the next one.
                // The section is always on the page now: the "Write a review"
                // row is the phone's entry point to the composer (spec
                // 2026-11-29, E2/F5), and a title nobody has reviewed is
                // exactly when it is needed. The rail itself is unchanged.
                if (activeTab == DetailTab.REVIEWS) {
                item(key = "reviews") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        MobileSectionTitle(kbResources.getString(R.string.detail_tab_reviews))
                        TraktReviewTile(
                            phone = true,
                            connected = composeConnected,
                            modifier = Modifier.padding(horizontal = 16.dp),
                            onClick = {
                                composeError = null
                                if (composeConnected) {
                                    composeReview = true
                                } else {
                                    onOpenTrakt()
                                }
                            }
                        )
                        Text(
                            text = stringResource(
                                R.string.reviews_showing_count,
                                reviews.size,
                                reviewPostFilterCount
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        if (reviewLanguageIsEnglishFallback(reviews)) {
                            Text(
                                text = stringResource(R.string.reviews_language_english),
                                color = KBTextLo,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TouchChoiceChip(
                                label = stringResource(R.string.reviews_sort_newest),
                                selected = reviewSort == ReviewSort.NEWEST,
                                onClick = {
                                    captureReviewAnchorForUserAction()
                                    viewModel.setReviewSort(ReviewSort.NEWEST)
                                }
                            )
                            TouchChoiceChip(
                                label = stringResource(R.string.reviews_sort_oldest),
                                selected = reviewSort == ReviewSort.OLDEST,
                                onClick = {
                                    captureReviewAnchorForUserAction()
                                    viewModel.setReviewSort(ReviewSort.OLDEST)
                                }
                            )
                            TouchChoiceChip(
                                label = stringResource(R.string.reviews_sort_helpful),
                                selected = reviewSort == ReviewSort.HELPFUL,
                                onClick = {
                                    captureReviewAnchorForUserAction()
                                    viewModel.setReviewSort(ReviewSort.HELPFUL)
                                }
                            )
                            if (anyReviewFailed) {
                                TouchChoiceChip(
                                    label = stringResource(R.string.reviews_retry),
                                    selected = false,
                                    onClick = { viewModel.retryReviews() }
                                )
                            }
                            if (reviews.isNotEmpty() &&
                                reviews.size < maxOf(reviewCountTotal, rawReviews.size)
                            ) {
                                TouchChoiceChip(
                                    label = stringResource(R.string.reviews_load_more),
                                    selected = false,
                                    onClick = {
                                        captureReviewAnchorForUserAction()
                                        viewModel.loadMoreReviews()
                                    }
                                )
                            }
                        }
                        if (reviews.isEmpty()) {
                            if (anyReviewFailed) {
                                TouchChoiceChip(
                                    label = stringResource(R.string.reviews_load_failed_retry),
                                    selected = false,
                                    onClick = { viewModel.retryReviews() },
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            } else if (
                                reviewListPublished && reviewFilteredCount > 0 &&
                                !anyReviewLoading && !reviewLegsPending
                            ) {
                                Text(
                                    text = stringResource(R.string.reviews_filtered_empty),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            } else {
                                Text(
                                    text = if (anyReviewLoading || reviewLegsPending) {
                                        DetailTabChain.placeholder(DetailTab.REVIEWS, true).orEmpty()
                                    } else {
                                        DetailTabChain.placeholder(
                                            DetailTab.REVIEWS,
                                            isLoading || episodesLoading
                                        ).orEmpty()
                                    },
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        } else {
                            key(detailKey) {
                            LazyRow(
                                state = reviewRowState,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(
                                    reviews,
                                    key = { it.id },
                                    contentType = { "review" }
                                ) { review ->
                                    ReviewTile(
                                        review = review,
                                        previewGated = spoilerFreeEnabled &&
                                            review.id !in revealedReviewIds,
                                        onReveal = {
                                            revealedReviewIds = revealedReviewIds + review.id
                                        },
                                        onClick = { selectedReview = review }
                                    )
                                }
                            }
                            }
                        }
                    }
                }
                }

                if (activeTab == DetailTab.MORE_LIKE_THIS &&
                    collectionParts.isEmpty() && recommendations.isEmpty()
                ) {
                    item(key = "moreempty") {
                        MobileStatus(
                            message = DetailTabChain.placeholder(
                                DetailTab.MORE_LIKE_THIS,
                                isLoading || episodesLoading
                            ).orEmpty()
                        )
                    }
                }

                // The Media row is last, under More Like This and the reviews,
                // exactly as on TV: the title's videos, its other stills and its
                // posters.
                if (activeTab == DetailTab.MEDIA && mediaTabs.isNotEmpty()) {
                    item(key = "media") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MobileSectionTitle(kbResources.getString(R.string.detail_tab_media))
                            LazyRow(
                                state = rememberIdleLazyListState(),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    mediaTabs,
                                    key = { it.label },
                                    contentType = { "media-tab" }
                                ) { tab ->
                                    TouchChoiceChip(
                                        label = tab.label,
                                        selected = tab == activeMediaTab,
                                        onClick = { mediaTab = tab }
                                    )
                                }
                            }
                            // Round four F5 on the media strip: 240x135 is what a
                            // landscape thumb is drawn at. A PORTRAIT card in the
                            // same strip draws at 120x180 instead, so it is
                            // skipped rather than warmed at the wrong size.
                            val mediaRowState = rememberIdleLazyListState()
                            val mediaDensity = LocalDensity.current
                            WarmRowAhead(
                                state = mediaRowState,
                                count = mediaCards.size,
                                sizePx = with(mediaDensity) {
                                    IntSize(240.dp.roundToPx(), 135.dp.roundToPx())
                                }
                            ) { index ->
                                mediaCards.getOrNull(index)
                                    ?.takeIf { !it.portrait }
                                    ?.imageUrl
                            }
                            LazyRow(
                                state = mediaRowState,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(
                                    mediaCards,
                                    key = { it.id },
                                    contentType = { "media-card" }
                                ) { card ->
                                    val phoneMediaType = when (activeMediaTab) {
                                        MediaTab.POSTERS -> ImageOverrides.TYPE_POSTER
                                        MediaTab.CLEARART, MediaTab.CHARACTER_ART -> ImageOverrides.TYPE_LOGO
                                        else -> ImageOverrides.TYPE_BACKDROP
                                    }
                                    MediaThumb(
                                        card = card,
                                        semanticsActions = mediaOverrideMenuActions(
                                            context = context,
                                            card = card,
                                            tab = activeMediaTab,
                                            menuType = phoneMediaType,
                                            hasOverride = ImageOverrides.hasOverride(
                                                paths = overridePaths,
                                                tmdbId = overrideTmdbId,
                                                type = phoneMediaType
                                            ),
                                            overrideTmdbId = overrideTmdbId,
                                            onDone = {}
                                        ).toMenuSemanticsActions(),
                                        onClick = {
                                            val video = card.video
                                            when {
                                                // A theme: a direct WebM URL, no
                                                // resolve. A card with no chosen
                                                // video says so on its face and
                                                // the press does nothing.
                                                card.isThemeCard -> {
                                                    if (card.playable) {
                                                        DetailTrailerLaunch.playUrl(
                                                            context,
                                                            card.themeVideoUrl,
                                                            card.title
                                                        )
                                                    }
                                                }
                                                // A video the player cannot open
                                                // says so on its face; the press
                                                // resolves nothing rather than
                                                // building a YouTube URL out of a
                                                // Vimeo key.
                                                video != null && !card.playable -> Unit
                                                // The title goes with it so the player
                                                // names the trailer after it (2026-12-07).
                                                video != null ->
                                                    DetailTrailerLaunch.play(
                                                        context,
                                                        scope,
                                                        video,
                                                        imdbId = trailerImdbId,
                                                        tmdbId = tmdbDetail?.id,
                                                        type = normalizedType,
                                                        titleName = tmdbDetail?.title
                                                            ?: tmdbDetail?.name,
                                                        // The phone's channel (see
                                                        // pressTaste): a trailer that
                                                        // cannot resolve says so
                                                        // rather than looking like a
                                                        // dead tile.
                                                        onFailure = {
                                                                                                                         showPillToast(
                                                            context,
                                                            kbResources.getString(
                                                                R.string.detail_couldnt_play_trailer
                                                            )
                                                        )
                                                        }
                                                    )
                                                else -> {
                                                    card.fullImageUrl?.let { selectedUrl ->
                                                        val pages = mediaCards
                                                            .filter {
                                                                it.fullImageUrl != null &&
                                                                    it.video == null &&
                                                                    !it.isThemeCard
                                                            }
                                                            .map {
                                                                it.fullImageUrl!! to it.transparent
                                                            }
                                                        val start = pages.indexOfFirst {
                                                            it.first == selectedUrl &&
                                                                it.second == card.transparent
                                                        }
                                                        viewerPages = pages.ifEmpty {
                                                            listOf(
                                                                selectedUrl to card.transparent
                                                            )
                                                        }
                                                        viewerPage = start.coerceAtLeast(0)
                                                    }
                                                }
                                            }
                                        },
                                        onLongClick = {
                                            if (card.video == null && !card.isThemeCard &&
                                                (card.imagePath != null || card.remoteUrl != null)
                                            ) {
                                                mediaImageMenu = card
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                if (activeTab == DetailTab.MEDIA && mediaTabs.isEmpty()) {
                    item(key = "mediaempty") {
                        MobileStatus(
                            message = DetailTabChain.placeholder(
                                DetailTab.MEDIA,
                                isLoading || episodesLoading
                            ).orEmpty()
                        )
                    }
                }
            }
            }

            // ---- overlays ----

            // The still, fullscreen, dismissed by Back, the scrim or CLOSE.
            if (viewerPages.isNotEmpty()) {
                ImageViewerDialog(
                    pages = viewerPages,
                    initialPage = viewerPage,
                    contentDescription = displayName,
                    onDismiss = {
                        viewerPages = emptyList()
                        viewerPage = 0
                    }
                )
            }

            selectedReview?.let { review ->
                ReviewDialog(
                    review = review,
                    onDismiss = { selectedReview = null },
                    spoilerFree = spoilerFreeEnabled && review.id !in revealedReviewIds
                )
            }

            // The composer (spec 2026-11-29, E2/F4). Composed while it is open,
            // so a failed post keeps the dialog and its text; success closes it
            // and the new review at the head of the rail is the confirmation.
            if (composeReview && kidsCeiling == null) {
                val draft = ReviewDraftMemory.read(detailKey)
                TraktReviewCompose(
                    phone = true,
                    pending = composePending,
                    error = composeError,
                    draftKey = detailKey,
                    initialText = draft?.first.orEmpty(),
                    initialSpoiler = draft?.second == true,
                    onDraftChange = { text, spoiler ->
                        ReviewDraftMemory.save(detailKey, text, spoiler)
                    },
                    onDismiss = {
                        composeSession += 1
                        composePending = false
                        composeReview = false
                        composeError = null
                        ReviewDraftMemory.clear(detailKey)
                    },
                    onPost = { text, spoiler ->
                        val session = composeSession
                        val requestKey = detailKey
                        val requestProfile = activeProfileKey
                        composePending = true
                        composeError = null
                        scope.launch {
                            val outcome = DetailRatingEnrichment.postTraktReview(
                                vm = viewModel,
                                normalizedType = normalizedType,
                                text = text,
                                spoiler = spoiler
                            )
                            if (session != composeSession ||
                                requestKey != detailKey ||
                                viewModel.currentProfileKey() != requestProfile
                            ) {
                                return@launch
                            }
                            composePending = false
                            if (outcome is TraktCommentOutcome.Landed) {
                                composeSession += 1
                                composeReview = false
                                ReviewDraftMemory.clear(requestKey)
                            } else {
                                composeError = outcome
                            }
                        }
                    },
                    onReconnect = {
                        composeSession += 1
                        composePending = false
                        composeReview = false
                        composeError = null
                        onOpenTrakt()
                    }
                )
            }

            // The Library button's hold: the title's own sheet, so
            // "Add to list…" behaves here exactly as it does from a poster.
            // Its Add to Library / In Library row is this button's long form;
            // either way the mark repaints from the store (LibraryAdds.revision).
            if (libraryMenu) {
                PosterContextMenu(
                    title = displayName.ifBlank { UNKNOWN_SHOW_NAME },
                    actions = com.kennyb1201.kbstream.ui.components.simklStatusActions(
                        context = context,
                        target = libraryTarget,
                        knownStatus = simklKnownStatus,
                        onPicked = { picked ->
                            simklKnownStatus = picked
                            libraryMenu = false
                        },
                        onCompleted = {
                            tmdbDetail?.id?.let { tmdbId ->
                                viewModel.markPosterWatched(tmdbId, normalizedType)
                            }
                        }
                    ),
                    onDismiss = { libraryMenu = false },
                    libraryTarget = libraryTarget
                )
            }

            // The Media row's long press: which surface of this title the
            // pressed still becomes, one row per surface (see overrideRows).
            mediaImageMenu?.let { card ->
                val menuType = when (activeMediaTab) {
                    MediaTab.POSTERS -> ImageOverrides.TYPE_POSTER
                    MediaTab.CLEARART, MediaTab.CHARACTER_ART -> ImageOverrides.TYPE_LOGO
                    else -> ImageOverrides.TYPE_BACKDROP
                }
                PosterContextMenu(
                    title = displayName.ifBlank { UNKNOWN_SHOW_NAME },
                    subtitle = activeMediaTab?.label,
                    actions = DetailMediaRow
                        .overrideRows(
                            tab = activeMediaTab,
                            hasOverride = ImageOverrides.hasOverride(
                                paths = overridePaths,
                                tmdbId = overrideTmdbId,
                                type = menuType
                            ),
                            viewOnlyReason = card.viewOnlyReason
                        )
                        .map { row ->
                            PosterContextAction(
                                label = row.label(context),
                                description = row.description(context),
                                isDestructive = row.isDestructive,
                                isEnabled = row.isEnabled,
                                onClick = {
                                    val path = card.imagePath
                                    val targetId = overrideTmdbId
                                    if (row.isEnabled && targetId != null) {
                                        val surface = row.screen
                                        if (surface == null) {
                                            ImageOverrides.reset(
                                                context = context,
                                                tmdbId = targetId,
                                                type = menuType
                                            )
                                        } else if (card.remoteUrl != null) {
                                            ImageOverrides.choose(
                                                context = context,
                                                tmdbId = targetId,
                                                type = menuType,
                                                screen = surface,
                                                imagePath = "",
                                                source = ImageOverrides.SOURCE_FANART,
                                                remoteUrl = card.remoteUrl
                                            )
                                        } else if (path != null) {
                                            ImageOverrides.choose(
                                                context = context,
                                                tmdbId = targetId,
                                                type = menuType,
                                                screen = surface,
                                                imagePath = path
                                            )
                                        }
                                    }
                                    mediaImageMenu = null
                                }
                            )
                        },
                    onDismiss = { mediaImageMenu = null }
                )
            }

            // The season chip's long press: this season, or the whole show.
            seasonMenu?.let { target ->
                val numbers = seasonNumbersFor(target.seasonNumber).orEmpty()
                val watchedSet = watchedSeasonSet(target.seasonNumber)
                val isSeasonWatched =
                    MobileDetailRules.allWatched(numbers, watchedSet)
                PosterContextMenu(
                    title = displayName.ifBlank { "Untitled" },
                    subtitle = target.seasonName,
                    actions = seasonMenuActions(
                        context = context,
                        seasonName = target.seasonName,
                        isSeasonWatched = isSeasonWatched,
                        wholeSeriesWatched = wholeSeriesWatched,
                        simklPageUrl = simklPageUrl,
                        onToggleSeason = {
                            seasonMenu = null
                            if (isSeasonWatched) {
                                viewModel.markSeasonUnwatched(
                                    target.seasonNumber,
                                    numbers
                                )
                            } else {
                                viewModel.markSeasonWatched(
                                    target.seasonNumber,
                                    numbers
                                )
                            }
                        },
                        onToggleSeries = {
                            seasonMenu = null
                            if (wholeSeriesWatched) {
                                viewModel.markSeriesUnwatched()
                            } else {
                                viewModel.markSeriesWatched(
                                    wholeSeriesEpisodeNumbers
                                )
                            }
                        },
                        onSimklOpened = { seasonMenu = null },
                        onRateSeason = {
                            val selected = target
                            seasonMenu = null
                            seasonRateTarget = selected.seasonNumber to selected.seasonName
                        }
                    ),
                    onDismiss = { seasonMenu = null }
                )
            }

            // The episode row's long press: the TV card menu's rows, in the
            // TV order.
            episodeMenu?.let { target ->
                val episode = target.episode
                val numbers = seasonNumbersFor(target.season).orEmpty()
                val watchedSet = watchedSeasonSet(target.season)
                val isEpisodeWatched = episode.episodeNumber in watchedSet
                val isSeasonWatched = MobileDetailRules.allWatched(numbers, watchedSet)
                val hidesTitle = SpoilerFree.hidesIdentity(
                    enabled = spoilerFreeEnabled,
                    watched = isEpisodeWatched,
                    started = inProgressByStreamId[episode.streamId] != null ||
                        resumeInfo?.episodeStreamId == episode.streamId
                )

                PosterContextMenu(
                    title = if (hidesTitle) {
                        SpoilerFree.episodeLabel(
                            hidden = true,
                            episodeNumber = episode.shownEpisode(target.season),
                            realTitle = null
                        )
                    } else {
                        episode.name?.takeIf { it.isNotBlank() }
                            ?: "Episode ${episode.shownEpisode(target.season)}"
                    },
                    // The order's numbers when the show has one chosen: the
                    // menu describes the card that was long-pressed, and that
                    // card reads in the chosen order (spec 2026-11-13, F3).
                    // Everything the actions DO still speaks TMDB.
                    subtitle = stringResource(
                        R.string.detail_season_episode_padded,
                        episode.shownSeason(target.season).toString().padStart(2, '0'),
                        episode.shownEpisode(target.season).toString().padStart(2, '0')
                    ),
                    actions = buildList {
                        if (target.fromRatingsGrid) {
                            add(
                                PosterContextAction(
                                    label = kbResources.getString(R.string.detail_go_to_episode_card)
                                ) {
                                    episodeMenu = null
                                    jumpToRatingEpisode(
                                        target.season,
                                        episode.episodeNumber
                                    )
                                }
                            )
                        }
                        if (
                            !target.fromRatingsGrid ||
                            !isEpisodeUnavailable(episode.airDate, today)
                        ) {
                        if (target.fromRatingsGrid) {
                            add(
                                PosterContextAction(label = kbResources.getString(R.string.picker_play)) {
                                    val selected = episode
                                    episodeMenu = null
                                    openEpisode(selected, target.season)
                                }
                            )
                            add(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.PLAY_MANUALLY,
                                    label = kbResources.getString(R.string.detail_play_manually)
                                ) {
                                    val selected = episode
                                    episodeMenu = null
                                    openEpisode(
                                        selected,
                                        target.season,
                                        manual = true
                                    )
                                }
                            )
                            add(
                                PosterContextAction(
                                    menuId = PosterMenuActionId.PLAY_FROM_BEGINNING,
                                    label = kbResources.getString(R.string.detail_play_from_beginning),
                                    description =
                                        kbResources.getString(R.string.detail_start_this_episode_over_from_the_beginning)
                                ) {
                                    val selected = episode
                                    episodeMenu = null
                                    openEpisode(
                                        selected,
                                        target.season,
                                        fromStart = true
                                    )
                                }
                            )
                        }
                        add(
                            PosterContextAction(
                                label = if (isEpisodeWatched) {
                                    kbResources.getString(R.string.detail_mark_as_unwatched)
                                } else {
                                    kbResources.getString(R.string.detail_mark_as_watched)
                                }
                            ) {
                                episodeMenu = null
                                if (isEpisodeWatched) {
                                    viewModel.markEpisodeUnwatched(
                                        target.season,
                                        episode.episodeNumber
                                    )
                                } else {
                                    // The stream id is this episode's
                                    // progress-row identity, so the cleanup
                                    // matches even if the numbers disagree
                                    // with the source.
                                    viewModel.markEpisodeWatched(
                                        target.season,
                                        episode.episodeNumber,
                                        episode.streamId
                                    )
                                }
                            }
                        )
                        if (episode.episodeNumber > 1) {
                            add(
                                PosterContextAction(
                                    label = if (isEpisodeWatched) {
                                        kbResources.getString(R.string.detail_mark_previous_as_unwatched)
                                    } else {
                                        kbResources.getString(R.string.detail_mark_previous_as_watched)
                                    }
                                ) {
                                    episodeMenu = null
                                    if (isEpisodeWatched) {
                                        viewModel.markPreviousUnwatched(
                                            target.season,
                                            episode.episodeNumber
                                        )
                                    } else {
                                        viewModel.markPreviousWatched(
                                            target.season,
                                            episode.episodeNumber
                                        )
                                    }
                                }
                            )
                        }
                        add(
                            PosterContextAction(
                                label = if (isSeasonWatched) {
                                    kbResources.getString(R.string.detail_mark_season_as_unwatched)
                                } else {
                                    kbResources.getString(R.string.detail_mark_season_as_watched)
                                }
                            ) {
                                episodeMenu = null
                                if (isSeasonWatched) {
                                    viewModel.markSeasonUnwatched(
                                        target.season,
                                        numbers
                                    )
                                } else {
                                    viewModel.markSeasonWatched(
                                        target.season,
                                        numbers
                                    )
                                }
                            }
                        )
                        add(
                            PosterContextAction(
                                label = if (wholeSeriesWatched) {
                                    kbResources.getString(R.string.detail_mark_entire_series_as_unwatched)
                                } else {
                                    kbResources.getString(R.string.detail_mark_entire_series_as_watched)
                                },
                                description = if (wholeSeriesWatched) {
                                    kbResources.getString(R.string.detail_clear_every_season_on_this_device_and)
                                } else {
                                    kbResources.getString(R.string.detail_every_season_at_once_not_just_this)
                                }
                            ) {
                                episodeMenu = null
                                if (wholeSeriesWatched) {
                                    viewModel.markSeriesUnwatched()
                                } else {
                                    viewModel.markSeriesWatched(
                                        wholeSeriesEpisodeNumbers
                                    )
                                }
                            }
                        )
                        add(
                            PosterContextAction(
                                label = kbResources.getString(R.string.episode_rate_title),
                                description = kbResources.getString(R.string.rating_caption_none)
                            ) {
                                val selected = target
                                episodeMenu = null
                                episodeRateTarget = selected
                            }
                        )
                        add(
                            PosterContextAction(
                                label = kbResources.getString(R.string.season_rate_title),
                                description = kbResources.getString(R.string.rating_caption_none)
                            ) {
                                val selected = target
                                episodeMenu = null
                                seasonRateTarget = selected.season to ""
                            }
                        )
                        if (!target.fromRatingsGrid) {
                        add(
                            PosterContextAction(
                                menuId = PosterMenuActionId.PLAY_FROM_BEGINNING,
                                label = kbResources.getString(R.string.detail_play_from_beginning),
                                description =
                                    kbResources.getString(R.string.detail_start_this_episode_over_from_the_beginning)
                            ) {
                                val selected = episode
                                episodeMenu = null
                                openEpisode(
                                    selected,
                                    target.season,
                                    fromStart = true
                                )
                            }
                        )
                        add(
                            PosterContextAction(
                                menuId = PosterMenuActionId.PLAY_MANUALLY,
                                label = kbResources.getString(R.string.detail_play_manually)
                            ) {
                                val selected = episode
                                episodeMenu = null
                                openEpisode(selected, target.season, manual = true)
                            }
                        )
                        }
                        }
                    },
                    onDismiss = { episodeMenu = null },
                    preserveActionOrder = target.fromRatingsGrid
                )
            }

            episodeRateTarget?.let { target ->
                val rateYear = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                    ?.take(4)?.toIntOrNull()
                val current = remember(
                    ratingRevision,
                    target.season,
                    target.episode.episodeNumber
                ) {
                    EpisodeRatingStore.ratingFor(
                        context = context,
                        mediaType = normalizedType,
                        ids = listOf(id),
                        title = displayName,
                        year = rateYear,
                        season = target.season,
                        episode = target.episode.episodeNumber
                    )
                }
                val rateFeedback = rememberKBFeedback()
                val rateResources = androidx.compose.ui.platform.LocalResources.current
                val rateProfile by com.kennyb1201.kbstream.data.sync.ProfileManager
                    .activeProfile.collectAsStateWithLifecycle()
                val kidsOnly = rateProfile?.kidsMaxAge != null
                fun finishEpisodeRate(stored: Boolean, value: Double?) {
                    ratingRevision++
                    episodeRateTarget = null
                    rateFeedback.show(
                        text = if (stored) {
                            if (value == null) {
                                rateResources.getString(R.string.detail_rating_removed)
                            } else {
                                rateResources.getString(
                                    R.string.detail_rating_rated,
                                    EpisodeRatingStore.formatRating(value)
                                )
                            }
                        } else {
                            rateResources.getString(R.string.detail_rating_save_failed)
                        },
                        isError = !stored
                    )
                }
                HalfStarRatingDialog(
                    title = stringResource(R.string.episode_rate_title),
                    subtitle = stringResource(
                        R.string.detail_season_episode_padded,
                        target.season.toString().padStart(2, '0'),
                        target.episode.episodeNumber.toString().padStart(2, '0')
                    ),
                    current = current,
                    kidsLocalOnly = kidsOnly,
                    onPick = { value ->
                        val stored = EpisodeRatingStore.setRating(
                            context = context,
                            mediaType = normalizedType,
                            ids = listOf(id),
                            title = displayName,
                            year = rateYear,
                            season = target.season,
                            episode = target.episode.episodeNumber,
                            rating = value
                        )
                        finishEpisodeRate(stored, value)
                    },
                    onRemove = {
                        val stored = EpisodeRatingStore.setRating(
                            context = context,
                            mediaType = normalizedType,
                            ids = listOf(id),
                            title = displayName,
                            year = rateYear,
                            season = target.season,
                            episode = target.episode.episodeNumber,
                            rating = null
                        )
                        finishEpisodeRate(stored, null)
                    },
                    onCancel = { episodeRateTarget = null }
                )
            }

            seasonRateTarget?.let { rateTarget ->
                val (seasonNumber, seasonName) = rateTarget
                val rateYear = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                    ?.take(4)?.toIntOrNull()
                val current = remember(ratingRevision, seasonNumber) {
                    EpisodeRatingStore.ratingFor(
                        context = context,
                        mediaType = normalizedType,
                        ids = listOf(id),
                        title = displayName,
                        year = rateYear,
                        season = seasonNumber,
                        episode = null
                    )
                }
                val rateFeedback = rememberKBFeedback()
                val rateResources = androidx.compose.ui.platform.LocalResources.current
                val rateProfile by com.kennyb1201.kbstream.data.sync.ProfileManager
                    .activeProfile.collectAsStateWithLifecycle()
                val kidsOnly = rateProfile?.kidsMaxAge != null
                fun finishSeasonRate(stored: Boolean, value: Double?) {
                    ratingRevision++
                    seasonRateTarget = null
                    rateFeedback.show(
                        text = if (stored) {
                            if (value == null) {
                                rateResources.getString(R.string.detail_rating_removed)
                            } else {
                                rateResources.getString(
                                    R.string.detail_rating_rated,
                                    EpisodeRatingStore.formatRating(value)
                                )
                            }
                        } else {
                            rateResources.getString(R.string.detail_rating_save_failed)
                        },
                        isError = !stored
                    )
                }
                HalfStarRatingDialog(
                    title = stringResource(R.string.season_rate_title),
                    subtitle = stringResource(R.string.ratings_grid_season, seasonNumber),
                    current = current,
                    kidsLocalOnly = kidsOnly,
                    onPick = { value ->
                        val stored = EpisodeRatingStore.setRating(
                            context = context,
                            mediaType = normalizedType,
                            ids = listOf(id),
                            title = displayName,
                            year = rateYear,
                            season = seasonNumber,
                            episode = null,
                            rating = value
                        )
                        finishSeasonRate(stored, value)
                    },
                    onRemove = {
                        val stored = EpisodeRatingStore.setRating(
                            context = context,
                            mediaType = normalizedType,
                            ids = listOf(id),
                            title = displayName,
                            year = rateYear,
                            season = seasonNumber,
                            episode = null,
                            rating = null
                        )
                        finishSeasonRate(stored, null)
                    },
                    onCancel = { seasonRateTarget = null }
                )
            }

            // A collection part or More Like This poster: go to its page, mark
            // it, add it to the library, hide it.
            posterMenu?.let { target ->
                val mediaType = target.mediaType.lowercase()
                val isWatched = isPosterWatched(target.tmdbId, mediaType)
                val imdbId = resolvedPosterIds[
                    viewModel.posterLookupKey(target.tmdbId, mediaType)
                ]
                PosterContextMenu(
                    title = target.name.ifBlank { "Untitled" },
                    libraryTarget = LibraryAddTarget(
                        mediaType = target.mediaType,
                        imdbId = imdbId,
                        tmdbId = target.tmdbId,
                        title = target.name.ifBlank { "Untitled" },
                        posterUrl = target.posterUrl ?: viewModel.currentPosterUrl()
                    ),
                    hideTarget = hideTarget(
                        target.name.ifBlank { "Untitled" },
                        target.mediaType,
                        target.posterUrl ?: viewModel.currentPosterUrl(),
                        listOf("tmdb:${target.tmdbId}", imdbId)
                    ),
                    actions = listOf(
                        PosterContextAction(
                            menuId = PosterMenuActionId.GO_TO_DETAILS,
                            label = kbResources.getString(R.string.action_go_to_details),
                            description = kbResources.getString(R.string.action_open_detail_page)
                        ) {
                            val selected = target
                            posterMenu = null
                            scope.launch {
                                val resolved = viewModel.resolveImdbId(
                                    selected.tmdbId,
                                    selected.mediaType
                                )
                                if (resolved != null) {
                                    onNavigateDetail(selected.mediaType, resolved)
                                }
                            }
                        },
                        PosterContextAction(
                            label = if (isWatched) {
                                kbResources.getString(R.string.detail_mark_as_unwatched)
                            } else {
                                kbResources.getString(R.string.detail_mark_as_watched)
                            },
                            description = if (isWatched) {
                                kbResources.getString(R.string.detail_clear_this_titles_watched_state)
                            } else {
                                kbResources.getString(R.string.detail_mark_this_title_watched_everywhere)
                            }
                        ) {
                            val selected = target
                            posterMenu = null
                            if (isWatched) {
                                viewModel.markPosterUnwatched(
                                    selected.tmdbId,
                                    selected.mediaType
                                )
                            } else {
                                viewModel.markPosterWatched(
                                    selected.tmdbId,
                                    selected.mediaType
                                )
                            }
                        }
                    ),
                    onDismiss = { posterMenu = null }
                )
            }
        }
    }
}

/**
 * A retry the Detail hero owes: which request to make, and where to start it.
 *
 * One value, because its parts only mean anything together - the exclusions
 * describe the replacement that must start at [resumeAtMs], and an ordinary
 * re-arm has neither. [attempt], [change] and the death facts ride along so the
 * resolve that answers this can close the trace's line with the same ones the
 * death opened it with (a capture joins them by the video id).
 */
private data class MobileTrailerRetry(
    val resumeAtMs: Long,
    val excludedClients: Set<String>,
    val attempt: Int,
    val change: String,
    val deadClient: String?,
    val deathPositionMs: Long,
    val durationMs: Long,
    val deadKind: String?,
    val deadItag: String?,
    val deadChunkOffsetBytes: Long?,
    val deadChunkTotalBytes: Long?
)

/** The header: backdrop, clearlogo or title, and the meta line. */
@Composable
private fun MobileDetailHeader(
    type: String,
    id: String,
    title: String,
    backdropUrl: String?,
    logoUrl: String?,
    metaLine: String,
    /** The display-only top-right watch-provider cluster, when available. */
    watchProviders: WatchProviders? = null,
    /** The hero trailer, or null while the backdrop is what shows. */
    trailerPlayback: HeroTrailerPlayback?,
    trailerMuted: Boolean,
    /**
     * The trailer's video id, for the shared player's watchdog line only - the
     * same key the owner's `trailer.death` line records, so a capture can join
     * the two artifacts instead of reading `video=?`.
     */
    trailerVideoId: String?,
    /** The player's clock, for the duration a death line has to name. */
    onTrailerProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onTrailerEnded: () -> Unit,
    onTrailerFailed: (positionMs: Long) -> Unit,
    /**
     * The player refused this URL class (see `onIdentityBlocked` on the shared
     * player). Returns whether a replacement was requested; false - or no
     * handler at all - leaves the backdrop up.
     */
    onTrailerRefused: (positionMs: Long, durationMs: Long) -> Boolean,
    onCloseTrailer: () -> Unit,
    onBack: () -> Unit,
    /**
     * The page's chrome fade (1f = the copy is showing, 0f = a trailer has the
     * frame). Passed in rather than animated here so the header's title block
     * and the calls-to-action under it fade on one clock; read inside the
     * content column's layer, so a frame of it is not a recomposition.
     */
    chromeAlpha: () -> Float = { 1f }
) {
    var logoFailed by remember(logoUrl) { mutableStateOf(false) }
    val screenWidthDp = LocalConfiguration.current.screenWidthDp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
    ) {
        //
        // The backdrop fades in, like every other hero in the app.
        //
        // A bare `AsyncImage(model = url)` inherits the loader's global
        // `.crossfade(false)` - the rule for rail and grid TILES, which is
        // right there and wrong here. So the phone's Detail header popped in
        // while the television's Detail hero, Home's phone hero and every
        // desktop backdrop crossfaded: the worst single pop on the biggest
        // surface the phone has, and a one-line difference from parity.
        val context = LocalContext.current
        val backdropRequest = remember(context, backdropUrl) {
            ImageRequest.Builder(context)
                .data(backdropUrl)
                // Batch E (fifth sweep): cap the phone header decode at the same
                // hero ceiling the other full-screen backdrops use.
                .size(1280, 720)
                .crossfade(true)
                // Hero-class: stays 8888 (see newImageLoader).
                .allowRgb565(false)
                // The phone's hero is one of the two surfaces that may use
                // hardware bitmaps; every tile on the screen behind it is
                // software (see BackdropArt).
                .allowBackdropHardware(context)
                .build()
        }
        AsyncImage(
            model = backdropRequest,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            // The destination end of the flight. One-way by the same rule the
            // television uses (see KBHeroTransition): the hero drops out on the
            // way back rather than zooming a Crop image into a poster rect.
            modifier = Modifier
                .fillMaxSize()
                .heroSharedElement(type, id)
        )
        // Part C (spec 2026-11-16): the tint this title's own backdrop
        // contributes, bleeding UP from the header's bottom edge.
        //
        // It sits UNDER the scrim below, so the title-wide scrim still protects
        // the text and the chips (C4) - the tint is a background wash, never
        // something text is drawn on directly at full strength. Colours come from
        // the header's ALREADY-LOADED art via the image cache, so opening a title
        // fetches nothing new and waits on nothing new (C1); a title whose art has
        // not landed yet draws no tint at all rather than a placeholder colour
        // (C5). It scrolls away with this item, which is what makes it fade out
        // with the header (C3).
        val backdropTint = rememberArtworkTintState(backdropUrl)
        ArtworkTintGradient(
            tint = backdropTint.tint,
            // An unanswered tint is the "hold nothing" case; an answered null is
            // the artwork's own verdict (F3).
            resolved = backdropTint.resolved,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.6f),
            fadeUpwards = true,
            maxAlpha = 0.85f
        )
        // The shared hero player, over the still: its shutter is transparent,
        // so until the first frame lands the backdrop above is exactly what a
        // viewer sees (the same hand-off Home's hero makes).
        if (trailerPlayback != null) {
            HeroInlineTrailerPlayer(
                source = trailerPlayback.source,
                muted = trailerMuted,
                startPositionMs = trailerPlayback.startPositionMs,
                // Joins this mount's watchdog line to the death line the owner
                // writes for the same key.
                videoId = trailerVideoId,
                onProgress = onTrailerProgress,
                onEnded = onTrailerEnded,
                onFailed = onTrailerFailed,
                onIdentityBlocked = onTrailerRefused,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            KBVoid.copy(alpha = 0.35f),
                            KBVoid.copy(alpha = 0.95f)
                        )
                    )
                )
        )
        MobileBackButton(
            onBack = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
        )
        // A playing trailer needs a way out that is not "press TRAILER again":
        // the hero is a video surface, so a close mark on it is the affordance
        // a thumb looks for.
        if (trailerPlayback != null) {
            IconButton(
                onClick = onCloseTrailer,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.detail_stop_trailer_2),
                    tint = KBTextHi
                )
            }
        }
        watchProviders?.let { providers ->
            WatchProvidersCluster(
                providers = providers,
                maxLogos = WATCH_PROVIDERS_PHONE_MAX_LOGOS,
                logoSize = 32.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 16.dp)
                    .widthIn(max = WatchProvidersPhoneClusterMaxWidth)
                    .graphicsLayer { alpha = chromeAlpha().coerceIn(0f, 1f) }
            )
        }
        // Only reserve the top-right cluster's width when there is room for
        // both. On a 360dp phone the title keeps the full width and sits below
        // the provider row instead of being squeezed into a narrow column.
        val titleAreaModifier = if (watchProviders != null && screenWidthDp >= 420) {
            Modifier
                .fillMaxWidth()
                .padding(end = WatchProvidersPhoneClusterMaxWidth + 8.dp)
        } else {
            Modifier
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                // The chrome fade (commissioned 2026-10-30 19:59): alpha only,
                // so the faded copy is still there for focus order and
                // TalkBack - it is hidden from the eye, not removed.
                .graphicsLayer { alpha = chromeAlpha().coerceIn(0f, 1f) },
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(modifier = titleAreaModifier) {
                if (logoUrl != null && !logoFailed) {
                    BrandMarkImage(
                        url = logoUrl,
                        contentDescription = title,
                        onUnusable = { logoFailed = true },
                        modifier = Modifier
                            .height(38.dp)
                            .width(200.dp)
                    )
                } else {
                    Text(
                        text = title,
                        color = KBTextHi,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * One episode row: still, number and name, overview, runtime, the episode's
 * IMDb score and air date, watched state, and - when the season's dates can be
 * trusted - an UNAVAILABLE mark on an episode that has not aired yet. The
 * runtime and score come from the same helpers the sideways rail card uses, and
 * the date from the TV row's own formatter, so the layouts cannot word or
 * format the same episode differently. The name is replaced with
 * "Episode <n>" by spoiler-free mode for an unstarted episode (see
 * [SpoilerFree]), and a long press raises the episode menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeRow(
    episode: ResolvedEpisode,
    /** The season the list was loaded for - the fallback when no order renumbers this row. */
    listedSeason: Int,
    hiddenTitle: Boolean,
    isWatched: Boolean,
    unavailable: Boolean,
    progress: Float?,
    /** The fallback source's score for this episode, if TMDB has none. */
    imdbRating: Double? = null,
    /** MyAnimeList's score, where SeriesGraph has one (anime only). */
    malRating: Double? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    semanticsActions: List<KBCustomAction> = emptyList()
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            // Inset row plate + hairline: the phone row used to clip a shape
            // and draw no fill or border at all, so its ripple landed on an
            // invisible rect (W1).
            .kbPillPanel(KBShapeRow)
            .kbCustomActions(semanticsActions)
            // Same gate as the rail card and the TV episode card: an unaired
            // episode draws an UNAVAILABLE mark, and pressing it must not open
            // source resolution (which fails with a source error) nor the
            // episode menu (whose mark would reach the trackers).
            .combinedClickable(
                onClick = { if (!unavailable) onClick() },
                onLongClick = if (unavailable) null else onLongClick
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(132.dp)
                .height(74.dp)
                .clip(KBShapeCard)
                .background(KBSurface)
                // E3 deliberate exception: episode stills keep the 12dp card
                // shape (KBShapeCard); they are not poster tiles and do not
                // follow Poster Edge. The border strength still follows the
                // saved poster border setting.
                .then(posterBorderModifier(KBShapeCard))
        ) {
            if (!hiddenTitle) {
                AsyncImage(
                    model = episode.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // The same marker the poster tiles and the rail card draw
            // (`WatchedCheckBadge`), at the compact size this 132x74 still
            // leaves room for: the row and the rail must not say "watched" two
            // different ways. This used to be a tick of the row's own making.
            if (isWatched) {
                WatchedCheckBadge(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp),
                    diameter = 18.dp
                )
            }
            progress?.let { fraction ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(KBVoid.copy(alpha = 0.7f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(KBAccent)
                    )
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = buildString {
                    // The chosen order's number, else TMDB's (spec 2026-11-13,
                    // F3): the number shown is the number a source is asked for.
                    append(episode.shownEpisode(listedSeason))
                    val name = SpoilerFree.episodeLabel(
                        hidden = hiddenTitle,
                        episodeNumber = episode.shownEpisode(listedSeason),
                        realTitle = episode.name
                    )
                    if (name.isNotBlank()) append(". ").append(name)
                },
                color = KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!hiddenTitle) {
                episode.overview?.takeIf { it.isNotBlank() }?.let { text ->
                    Text(
                        text = text,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = Int.MAX_VALUE,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // F9: TVDB's finale marker, only where TVDB flags the episode
                // and TMDB did not.
                episode.finaleMarker?.takeIf { it.isNotBlank() }?.let { marker ->
                    Text(
                        text = marker,
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                episodeRuntimeLabel(episode.runtimeMinutes, progress)?.let { label ->
                    Text(
                        text = label,
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (unavailable) {
                    Text(
                        text = stringResource(R.string.episode_unavailable),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .kbPillPanel(KBShapePill)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                } else {
                    // No score on an unaired episode, exactly as the TV card:
                    // a future episode's vote average is early-vote noise. One
                    // plate, MAL first on anime, from the one composable the
                    // rail shares - so the row cannot disagree with it, and a
                    // second chip cannot push the date off the line.
                    EpisodeScorePlate(
                        tmdbVote = episode.voteAverage,
                        imdbFallback = imdbRating,
                        malScore = malRating,
                        unavailable = false
                    )
                }
                // The television row's date, sat at the end of the line: it is
                // what tells a viewer whether the next episode is out yet, and
                // the TV card's formatter keeps the two screens in step.
                episode.airDate
                    ?.takeIf { it.isNotBlank() }
                    ?.let { airDate ->
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = formatEpisodeAirDate(airDate),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
            }
        }
    }
}

/** One cast member: round portrait and name, tappable to the actor screen. */
@Composable
private fun CastTile(
    member: TmdbCastMember,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(112.dp)
            .clip(KBShapeCard)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val avatarUrl = member.profilePath?.let { TmdbRepository.PROFILE_BASE + it }
            ?: member.tvdbImageUrl
        val initials = remember(member.name) {
            member.name.split(" ")
                .mapNotNull { it.trim().firstOrNull()?.uppercaseChar() }
                .take(2)
                .joinToString("")
        }
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .background(KBSurface)
                .border(1.dp, KBHairline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (avatarUrl != null) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = initials,
                    color = KBTextLo,
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }
        Text(
            text = member.name,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        // Who they play, under the name: the TV cast card's own line, in the
        // same slot and type. A blank character is TMDB answering with an
        // empty string, which is not a name - the field report was a cast row
        // that showed only the actor, and an empty line here would be the same
        // row with a gap under it.
        member.character?.takeIf { it.isNotBlank() }?.let { character ->
            Text(
                text = character,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * One More Like This tile: the touch poster twin, with the watched badge the
 * rail draws on TV and a long press for its menu.
 */
@Composable
private fun RecommendationTile(
    item: TmdbRecommendationItem,
    /** The page's own type: recommendations carry no media type of their own. */
    mediaType: String,
    isWatched: Boolean,
    /**
     * Started and not finished - the eye (2026-12-13, F1).
     *
     * The collection rail above this one has drawn both markers since it was
     * built; this tile asked for `isWatched` only, so a half-watched show in
     * More Like This was bare on the phone and no eye was possible at all. The
     * card gives the checkmark precedence, so this flag only ever draws when
     * the title is not finished.
     */
    isPartiallyWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val posterSize = rememberTouchPosterSize()
    val tileWidth = rememberPosterTileWidth(posterSize.width)
    val menuActions = rememberPosterCardMenuActions(
        libraryTarget = LibraryAddTarget(
            mediaType = mediaType,
            imdbId = null,
            tmdbId = item.id,
            title = item.title ?: item.name ?: "Untitled",
            year = (item.releaseDate ?: item.firstAirDate)?.take(4)?.toIntOrNull(),
            posterUrl = item.posterPath?.let { TmdbRepository.POSTER_BASE + it }
        ),
        hideTarget = hideTarget(
            item.title ?: item.name ?: "Untitled",
            mediaType,
            item.posterPath?.let { TmdbRepository.POSTER_BASE + it },
            listOf(item.id.toString()),
            year = (item.releaseDate ?: item.firstAirDate)?.take(4)?.toIntOrNull()
        ),
        watched = isWatched,
        partiallyWatched = isPartiallyWatched,
        hasReminder = isSeriesType(mediaType),
        onClick = onClick
    )
    Column(
        modifier = modifier.width(tileWidth),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TouchGlobalPosterCard(
            posterUrl = item.posterPath?.let { TmdbRepository.POSTER_BASE + it },
            backdropUrl = item.backdropPath?.let { TmdbRepository.BACKDROP_BASE + it },
            contentDescription = item.title ?: item.name,
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            artId = item.id.toString(),
            artType = mediaType,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height
        )
        // More Like This was the second rail missing the shared caption block;
        // the title/rating/year toggles apply here exactly as they do on the
        // browse rows (which this tile is otherwise the twin of).
        TouchPosterCaptions(
            title = item.title ?: item.name ?: "Untitled",
            year = (item.releaseDate ?: item.firstAirDate)?.take(4),
            rating = item.voteAverage,
            modifier = Modifier.width(tileWidth)
        )
        // The blend's one-line reason ("Directed by ...", "Same series"): why
        // this title is in the rail, in the accent under the caption. Same
        // line on both surfaces.
        item.reason?.takeIf { it.isNotBlank() }?.let { reason ->
            Text(
                text = reason,
                style = MaterialTheme.typography.labelSmall,
                color = KBAccentText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(tileWidth)
            )
        }
    }
}

/**
 * One review tile: author, the author's star rating, and a preview - never the
 * text of a spoiler-flagged review, which shows the fixed gate notice instead
 * (the full text is only revealed in [ReviewDialog] after opt-in).
 */
@Composable
private fun ReviewTile(
    review: TmdbReview,
    onClick: () -> Unit,
    previewGated: Boolean = false,
    onReveal: () -> Unit = {}
) {
    Surface(
        onClick = { if (previewGated) onReveal() else onClick() },
        shape = KBShapeCard,
        color = KBSurface,
        contentColor = KBTextHi,
        modifier = Modifier.width(240.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = review.author,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                review.authorDetails?.rating?.let { rating ->
                    Text(
                        text = stringResource(R.string.detail_1f).format(rating),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            formatDisplayDate(review.createdAt?.substringBefore("T"))?.let { date ->
                Text(
                    text = date,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1
                )
            }
            reviewForeignLanguageLabel(review)?.let { languageLabel ->
                Text(
                    text = stringResource(R.string.reviews_language_foreign, languageLabel),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (previewGated || review.spoiler) {
                Text(
                    text = if (previewGated) {
                        stringResource(R.string.reviews_spoiler_free_reveal)
                    } else {
                        stringResource(R.string.detail_spoiler_tap_to_reveal)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic
                )
            } else {
                Text(
                    text = cleanReviewText(review.content),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis
                )
                val sourcesText = ReviewRailRules.sourcesOf(review).joinToString(" · ")
                val likesText = if (review.likes > 0) {
                    stringResource(R.string.reviews_likes_count, review.likes)
                } else {
                    null
                }
                val repliesText = if (review.replies > 0) {
                    stringResource(R.string.reviews_replies_count, review.replies)
                } else {
                    null
                }
                Text(
                    text = listOfNotNull(
                        sourcesText.takeIf { it.isNotEmpty() },
                        likesText,
                        repliesText
                    ).joinToString(" · "),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

/**
 * The full review, in a dialog. A spoiler-flagged review starts gated: the
 * gate is a button, and only a deliberate second tap shows the text.
 */
@Composable
private fun ReviewDialog(
    review: TmdbReview,
    onDismiss: () -> Unit,
    spoilerFree: Boolean = false
) {
    var revealed by remember(review.id) { mutableStateOf(!review.spoiler && !spoilerFree) }

    // The app's dialog plate, not a hand-built Surface: this one had grown its
    // own inset, corner and close row, which made it the only dialog on a phone
    // that did not look like a dialog. The panel owns the heading (the author,
    // in the panel's accent caps) and the spacing between children.
    Dialog(onDismissRequest = onDismiss) {
        KBDialogPanel(title = stringResource(R.string.detail_review), subtitle = review.author) {
            review.authorDetails?.rating?.let { rating ->
                Text(
                    text = stringResource(R.string.detail_1f).format(rating),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            if (revealed) {
                Text(
                    text = cleanReviewText(review.content),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            } else {
                Text(
                    text = stringResource(R.string.detail_this_review_contains_spoilers),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic
                )
                KBButton(label = stringResource(R.string.detail_reveal_spoiler)) {
                    revealed = true
                }
            }
        }
    }
}

/**
 * The fullscreen still, over the void: the one destination-less zoom on this
 * page. Back, a tap anywhere, or CLOSE dismisses it.
 */
@Composable
private fun ImageViewerDialog(
    pages: List<Pair<String, Boolean>>,
    initialPage: Int,
    contentDescription: String,
    onDismiss: () -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, pages.lastIndex.coerceAtLeast(0)),
        pageCount = { pages.size }
    )
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Neutral mid-grey for transparent art (see the TV overlay).
                .background(KBVoid.copy(alpha = 0.96f))
                .pointerInput(pages) {
                    var dragged = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dragged = 0f },
                        onVerticalDrag = { change, amount ->
                            dragged += amount
                            if (kotlin.math.abs(dragged) > 96f) {
                                change.consume()
                                onDismiss()
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val (imageUrl, transparent) = pages[page]
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (transparent) KBLogoPlate else Color.Transparent)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .kbPillPanel(KBShapePill)
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.picker_close),
                        tint = KBTextHi
                    )
                }
            }
            Text(
                text = stringResource(R.string.detail_tap_to_close),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
                    .kbPillPanel(KBShapePill)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

/**
 * One card of the Media row: a video (with its type badge, and an UNAVAILABLE
 * mark when the player cannot open it) or a still/poster.
 *
 * The portrait page draws portrait: the poster page is the one page that is
 * not a 16:9 still, and cropping it into one is what the row exists to avoid.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaThumb(
    card: MediaCardItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    semanticsActions: List<KBCustomAction> = emptyList()
) {
    val width = if (card.portrait) 120.dp else 240.dp
    val height = if (card.portrait) 180.dp else 135.dp
    // A Themes card with no chosen video is marked like a video the player
    // cannot open (see MediaCardItem.isThemeCard).
    val unplayable = if (card.isThemeCard) !card.playable else card.video != null && !card.playable
    val mediaShape = posterEdgeShape()

    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(mediaShape)
            // Neutral mid-grey for transparent PNGs (see the TV card's note).
            .background(if (card.transparent) KBLogoPlate else KBSurface)
            .kbCustomActions(semanticsActions)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        AsyncImage(
            model = card.imageUrl,
            contentDescription = card.title,
            contentScale = if (card.fitContained) ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        card.badge?.takeIf { it.isNotBlank() }?.let { label ->
            Surface(
                shape = KBShapeCard,
                color = KBVoid.copy(alpha = 0.78f),
                contentColor = KBAccentText,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        // A Themes card draws the title's backdrop, so its face has to say which
        // theme it is: the song on a scrim, the artist and range under it (see
        // MediaCardItem.isThemeCard). Every other page's image is the choice
        // itself and needs no caption.
        if (card.isThemeCard || card.video != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, KBVoid.copy(alpha = 0.92f))
                        )
                    )
                    .padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 6.dp)
            ) {
                Text(
                    text = card.title,
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                card.subtitle?.takeIf { card.isThemeCard && it.isNotBlank() }?.let { sub ->
                    Text(
                        text = sub,
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (unplayable) {
            Text(
                text = stringResource(R.string.episode_unavailable),
                color = KBAccentText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .kbPillPanel(KBShapePill)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}



/** The shared rail heading, so this page cannot drift from the others. */
@Composable
private fun MobileSectionTitle(text: String) {
    MobileSectionHeader(text)
}

/**
 * The title's critic/audience scores on ONE line - the touch twin of the TV
 * page's RATINGS row, trimmed to what a phone can read at a glance.
 *
 * The sources and their order come from the shared [mdbListRatingSources]
 * rule, so the phone and the TV cannot disagree about which score belongs to
 * which brand; the phone takes the head of that list through the shared
 * [mobileRatingSources] (IMDb, Rotten Tomatoes, TMDB, Metacritic), because
 * seven chips became two lines under a paragraph of synopsis and read as a
 * second block of body text. The marks are tinted with each source's own
 * colour and the values use the accent, as on the TV.
 *
 * The row scrolls sideways rather than wrapping: a larger font scale can widen
 * four chips past a narrow screen, and a strip that scrolls a little still
 * reads as one line where a wrapped one kicks a stray chip onto a second.
 */
@Composable
private fun MobileRatingsStrip(
    sources: List<RatingChipSource>,
    modifier: Modifier = Modifier,
    tvdbScore: Double? = null,
    preferAnime: Boolean = false,
    cachedAgeDays: Int? = null
) {
    val ordered = if (preferAnime) {
        mobileRatingSources(sources, preferAnime = true)
    } else {
        mobileRatingSources(sources)
    }
    Column(modifier = modifier.fillMaxWidth()) {
        com.kennyb1201.kbstream.ui.components.MdbListRatingChips(
            sources = ordered,
            tvdbScore = tvdbScore,
            compact = true,
            modifier = Modifier.fillMaxWidth()
        )
        cachedAgeDays?.let { days ->
            Text(
                text = stringResource(R.string.ratings_cached_age, days),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/**
 * One row of the Movie / Show Details block: the label in the muted colour on
 * the left, the value right-aligned, wrapping when it has to.
 *
 * The wrap is what the Awards row needs: OMDB answers with a whole sentence
 * ("Won 2 Oscars. 159 wins & 220 nominations total") and the television shows
 * it whole rather than truncated, so this row grows a line instead of ellipsing
 * a fact away.
 */
@Composable
private fun DetailFactRow(fact: DetailFact) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = fact.label,
            color = KBTextLo,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = fact.value,
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.4f)
        )
    }
}

/** The hairline between two facts, at the app's one divider weight. */
@Composable
private fun DetailFactDivider() {
    MobileDivider()
}

/** One season chip's long-press subject. */
private data class SeasonMenuTarget(
    val seasonNumber: Int,
    val seasonName: String
)

/** One episode row's long-press subject. */
private data class EpisodeMenuTarget(
    val episode: ResolvedEpisode,
    val season: Int,
    val fromRatingsGrid: Boolean = false
)

/**
 * What one episode's card needs from the page's state, resolved in one place
 * ([com.kennyb1201.kbstream.ui.mobile.DetailScreenMobile]'s own `episodeVisual`)
 * so the vertical list and the sideways rail cannot disagree about an episode.
 */
private data class EpisodeVisual(
    val hiddenTitle: Boolean,
    val isWatched: Boolean,
    val unavailable: Boolean,
    val progress: Float?
)

/** One collection part / More Like This poster's long-press subject. */
private data class PosterMenuTarget(
    val tmdbId: Int,
    val mediaType: String,
    val name: String,
    val posterUrl: String? = null
)

/** `★ 8.2 · 2024 · 2h 10m`, from whatever TMDB answered. */
private fun detailMetaLine(
    type: String,
    detail: TmdbDetail?,
    animeIdentity: com.kennyb1201.kbstream.data.anime.AnimeIdentity =
        com.kennyb1201.kbstream.data.anime.AnimeIdentity()
): String {
    if (detail == null) return ""
    val year = (detail.releaseDate ?: detail.firstAirDate)?.take(4)?.takeIf { it.length == 4 }
    val runtime = if (!isSeriesType(type)) {
        detail.runtime?.takeIf { it > 0 }?.let { minutes ->
            if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
        }
    } else {
        detail.episodeRunTime.firstOrNull()?.takeIf { it > 0 }?.let { "${it}m" }
    }
    // The genres used to be a comma-joined tail here. They are chips now (see
    // the page's `tags` item), so naming them twice - once as text that goes
    // nowhere and once as controls that open the Tag page - read as though the
    // plain one were the interactive one.
    return listOfNotNull(
        detail.voteAverage?.takeIf { it > 0.0 }
            // G3: app-language number format on every rating readout.
            ?.let {
                "★ " + String.format(
                    com.kennyb1201.kbstream.data.settings.AppLanguage.currentDisplayLocale(),
                    "%.1f",
                    it
                )
            },
        year,
        runtime,
        com.kennyb1201.kbstream.data.anime.aniListScoreLabel(animeIdentity.averageScore),
        com.kennyb1201.kbstream.data.anime.malScoreLabel(
            mean = animeIdentity.malScore,
            rank = animeIdentity.malRank
        )
    ).joinToString("  ·  ")
}

/** The canonical `Show S2 E5 • Name` the streams picker re-parses. */
private fun episodeTargetTitle(
    showName: String,
    season: Int,
    episode: ResolvedEpisode
): String = buildString {
    append(showName)
    append(" S").append(season)
    append(" E").append(episode.episodeNumber)
    episode.name?.takeIf { it.isNotBlank() }?.let { append(" • ").append(it) }
}

/** Resume fraction for a history row, or null when there is nothing to show. */
private fun progressOf(positionMs: Long, durationMs: Long): Float? =
    com.kennyb1201.kbstream.data.history.ProgressUnits
        .fractionFromPosition(positionMs, durationMs)
        ?.value
