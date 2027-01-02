package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.ui.actor.ActorEntryRole
import com.kennyb1201.kbstream.ui.actor.actorTitleEntryKey

import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBType
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBSelectedBorder
import com.kennyb1201.kbstream.ui.theme.KBSelectedFill
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.activity.compose.BackHandler
import com.kennyb1201.kbstream.ui.components.isSeriesType
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.data.reporting.SeasonRowRevealTrace
import com.kennyb1201.kbstream.ui.components.GlobalLandscapeArtCache
import com.kennyb1201.kbstream.ui.components.HideTarget
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.LocalPosterMenuHost
import com.kennyb1201.kbstream.ui.components.hideTarget
import com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions
import com.kennyb1201.kbstream.ui.components.LandscapeArtRequest
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyListState
import com.kennyb1201.kbstream.ui.browse.rememberFocusHandBack
import com.kennyb1201.kbstream.ui.home.GlideAxis
import com.kennyb1201.kbstream.ui.home.HomeScreensaver
import com.kennyb1201.kbstream.ui.home.glideLandingIndex
import com.kennyb1201.kbstream.ui.home.rememberHoldToGlide
import kotlinx.coroutines.android.awaitFrame
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Size
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.realResumeSeekMs
import com.kennyb1201.kbstream.data.kb.BrowseHomeShortcut
import com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts
import com.kennyb1201.kbstream.data.airdates.AirDateCorrection
import com.kennyb1201.kbstream.data.airdates.AirDateCorrections
import com.kennyb1201.kbstream.data.reporting.DetailPresenceTrace
import com.kennyb1201.kbstream.data.reporting.DetailTrace
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.reporting.ReviewsTrace
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.player.fileEpisodeStreamId
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.trakt.TraktCommentOutcome
import com.kennyb1201.kbstream.data.tvdb.shownEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import com.kennyb1201.kbstream.data.tmdb.TmdbCredits
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import com.kennyb1201.kbstream.data.tmdb.TmdbRecommendationItem
import com.kennyb1201.kbstream.data.tmdb.TmdbRecommendations
import com.kennyb1201.kbstream.data.tmdb.TmdbReview
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbSeasonSummary
import com.kennyb1201.kbstream.data.tmdb.TmdbVideo
import com.kennyb1201.kbstream.data.tmdb.TrailerPick
import com.kennyb1201.kbstream.data.tmdb.bestLogoPath
import com.kennyb1201.kbstream.data.tmdb.bestReleaseDate
import com.kennyb1201.kbstream.data.tmdb.certification
import com.kennyb1201.kbstream.data.tmdb.movieStatusTag
import com.kennyb1201.kbstream.data.tmdb.movieYear
import com.kennyb1201.kbstream.data.tmdb.seriesStatusLabel
import com.kennyb1201.kbstream.data.tmdb.seriesYearRange
import com.kennyb1201.kbstream.data.watched.WatchedEpisodeState
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import com.kennyb1201.kbstream.data.tmdb.director
import com.kennyb1201.kbstream.data.tmdb.displaySeasonName
import com.kennyb1201.kbstream.data.tmdb.list
import com.kennyb1201.kbstream.data.tmdb.releaseYear
import com.kennyb1201.kbstream.data.library.EpisodeRatingStore
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.image.allowBackdropHardware
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.tmdb.WATCH_PROVIDERS_TV_MAX_LOGOS
import com.kennyb1201.kbstream.data.tmdb.forKids
import com.kennyb1201.kbstream.data.tmdb.tmdbImage
import com.kennyb1201.kbstream.data.tmdb.writers
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.simkl.getKnownSimklStatus
import com.kennyb1201.kbstream.data.youtube.InnerTubeExtractor
import com.kennyb1201.kbstream.data.youtube.PlayableSource
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerLauncher
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.ui.browse.BROWSE_RETURN_WAIT_MS
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.home.ScreensaverWarmNegativeCache
import com.kennyb1201.kbstream.ui.home.screensaverGenre
import com.kennyb1201.kbstream.ui.screensaver.ScreensaverRelated
import com.kennyb1201.kbstream.ui.screensaver.detailScreensaverCandidates
import com.kennyb1201.kbstream.ui.screensaver.rememberScreensaver
import com.kennyb1201.kbstream.ui.components.WarmRowAhead
import com.kennyb1201.kbstream.ui.components.AutoPlayLoadSplash
import com.kennyb1201.kbstream.ui.components.KB_ALPHA_FADE_MS
import com.kennyb1201.kbstream.ui.components.EpisodeScoreSource
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.components.KBImdbTint
import com.kennyb1201.kbstream.ui.components.MyAnimeListTint
import com.kennyb1201.kbstream.ui.components.TmdbTint
import com.kennyb1201.kbstream.ui.components.episodeScorePlate
import com.kennyb1201.kbstream.ui.components.TrackFocusSteps
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.KBProgressBar
import com.kennyb1201.kbstream.ui.components.KBSectionHeader
import com.kennyb1201.kbstream.ui.components.RailCardLandingSpec
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.HalfStarRatingDialog
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.rememberLongPressModifier
import com.kennyb1201.kbstream.ui.components.KB_STATUS_LOADING
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_CALENDAR
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_ERROR
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_INBOX
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_WAITING
import com.kennyb1201.kbstream.ui.components.formatRuntimeLabel
import com.kennyb1201.kbstream.ui.components.formatRuntimeMinutes
import com.kennyb1201.kbstream.ui.components.heroSharedElement
import com.kennyb1201.kbstream.ui.player.randomAiredEpisode
import com.kennyb1201.kbstream.ui.home.UNKNOWN_SHOW_NAME
import com.kennyb1201.kbstream.ui.home.upNextDisplayTitleOrNull
import com.kennyb1201.kbstream.ui.components.LibraryAdds
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PlayFromBeginningSelection
import com.kennyb1201.kbstream.ui.components.PosterCaptions
import com.kennyb1201.kbstream.ui.components.GlobalPosterCard
import com.kennyb1201.kbstream.ui.components.PosterCard
import com.kennyb1201.kbstream.ui.components.rememberMotionMs
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.components.rememberPosterTileWidth
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.toMenuSemanticsActions
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.rememberHiddenTitleKeys
import com.kennyb1201.kbstream.ui.components.rememberTasteRating
import com.kennyb1201.kbstream.ui.components.TasteAdds
import com.kennyb1201.kbstream.ui.components.rememberTasteSignal
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths
import com.kennyb1201.kbstream.ui.components.rememberSettledGlow
import com.kennyb1201.kbstream.ui.components.imageOverrideBackdropUrl
import com.kennyb1201.kbstream.ui.components.imageOverrideLogoUrl
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBScreenEdge
import com.kennyb1201.kbstream.ui.theme.KBFocusButton
import com.kennyb1201.kbstream.ui.theme.KBFocusChip
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusNone
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapeChip
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBLogoPlate
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.ui.components.StudioChip
import com.kennyb1201.kbstream.ui.mobile.DetailScreenMobile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale

data class StreamsTarget(
    val contentType: String,
    val streamId: String,
    val title: String,
    val displayName: String,
    val season: Int?,
    val episode: Int?,
    val resumePositionMs: Long,
    val totalEpisodesInSeason: Int? = null,
    val runtimeMinutes: Int? = null,
    /** SourcePicker Batch D6: release year for cloud remake matching. */
    val year: Int? = null,
    /**
     * The user explicitly asked for the beginning (Home's long-press "Play
     * from Beginning"). [resumePositionMs] is 0 either way, so this is what
     * tells the player not to fall back to the saved watch-history position.
     */
    val startFromBeginning: Boolean = false,
    /**
     * Opened by the Random button: the player keeps chaining into random aired
     * episodes instead of the arithmetic next one.
     */
    val randomEpisodes: Boolean = false,
    /**
     * The binge identity this request continues from: the
     * `behaviorHints.bingeGroup` of the stream that had just finished, carried
     * to the PICKER as well as to auto-play (audit S-F5).
     *
     * Auto-play has always ordered its hand by this, and the picker did not:
     * with source auto-select OFF the viewer was shown a list in ranker order,
     * so the provider the binge had been continuing with was not even near the
     * top. Null means "no context", and the list keeps the ranker's order.
     */
    val bingeGroup: String? = null,
    /** The add-on the previous stream came from; the reuse tier's context. */
    val bingeAddonName: String? = null
)

/**
 * The one episode-card click target builder, shared by the episode card and the
 * Ratings grid's autoplay-on press. [season] and [totalEpisodesInSeason] are
 * the target season's own values so a grid press in another season counts that
 * season, not the selected one.
 */
internal fun episodeStreamsTarget(
    episode: ResolvedEpisode,
    season: Int,
    resume: WatchHistoryEntity?,
    totalEpisodesInSeason: Int?,
    displayName: String,
    year: Int? = null
): StreamsTarget {
    val epSuffix = episode.name?.let { " • $it" } ?: ""
    return StreamsTarget(
        contentType = "series",
        streamId = episode.streamId,
        title = "$displayName S$season E${episode.episodeNumber}$epSuffix",
        displayName = displayName,
        season = season,
        episode = episode.episodeNumber,
        resumePositionMs = resume.realResumeSeekMs(),
        totalEpisodesInSeason = totalEpisodesInSeason,
        runtimeMinutes = resume?.durationMs
            ?.div(60_000L)
            ?.toInt()
            ?.takeIf { it > 0 }
            ?: episode.runtimeMinutes?.takeIf { it > 0 },
        year = year
    )
}

private sealed interface PeopleRowItem {
    data class Person(
        val member: TmdbCastMember,
        val crew: Boolean = false
    ) : PeopleRowItem
    data object Separator : PeopleRowItem
}

/**
 * The key the people rail gives one card. Shared by the rail and the record a
 * drill-down leaves behind, because the two have to agree or Back cannot find
 * the card again.
 */
private fun detailSeasonPremiereDates(
    seasons: List<TmdbSeasonSummary>,
    nextEpisode: TmdbEpisodeAirInfo?,
    airDateCorrections: AirDateCorrections,
    today: LocalDate
): Map<Int, LocalDate> {
    val bySeason = LinkedHashMap<Int, LocalDate>()

    fun offer(seasonNumber: Int, raw: String?) {
        val date = raw
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: return
        val existing = bySeason[seasonNumber]
        if (existing == null || date.isBefore(existing)) {
            bySeason[seasonNumber] = date
        }
    }

    seasons.forEach { season ->
        offer(season.seasonNumber, season.airDate)
    }
    nextEpisode?.seasonNumber?.let { seasonNumber ->
        offer(seasonNumber, nextEpisode.airDate)
    }

    return AirDateCorrection.correctPremieres(
        primary = bySeason,
        secondary = airDateCorrections.seasonPremieres,
        today = today
    )
}

private fun detailStaleDateSeasons(
    seasons: List<TmdbSeasonSummary>,
    nextEpisode: TmdbEpisodeAirInfo?
): Set<Int> {
    val seasonNumber = nextEpisode?.seasonNumber
    val rowDate = seasons
        .firstOrNull { it.seasonNumber == seasonNumber }
        ?.airDate

    return if (
        seasonNumber != null &&
        !nextEpisode?.airDate.isNullOrBlank() &&
        rowDate != null &&
        rowDate != nextEpisode?.airDate
    ) {
        setOf(seasonNumber)
    } else {
        emptySet()
    }
}

private fun detailPeopleItems(credits: TmdbCredits?): List<PeopleRowItem> {
    val tmdbCast = credits?.cast.orEmpty()
    val tmdbDirector = credits?.director()
    val mainWriter = credits?.writers().orEmpty().distinctBy { it.id }.firstOrNull()

    return buildList<PeopleRowItem> {
        mainWriter?.let { writer ->
            add(
                PeopleRowItem.Person(
                    TmdbCastMember(writer.id, writer.name, "Writer", writer.profilePath),
                    crew = true
                )
            )
        }

        tmdbDirector?.let { director ->
            if (director.id != mainWriter?.id) {
                add(
                    PeopleRowItem.Person(
                        TmdbCastMember(
                            director.id,
                            director.name,
                            "Director",
                            director.profilePath
                        ),
                        crew = true
                    )
                )
            }
        }

        // Deduped by the CREDIT, not the person: a performer playing two
        // roles in one title (routine for animation voice casts) is two
        // rows on this rail, and the rail's own key is the composite
        // person+character. Deduping by the bare id dropped the second
        // character and left the character half of that key unable to ever
        // distinguish anything.
        val castItems = tmdbCast
            .distinctBy { it.id to it.character.orEmpty() }
            .take(25)
            .map { PeopleRowItem.Person(it) }
        if (castItems.isNotEmpty() && isNotEmpty()) {
            add(PeopleRowItem.Separator)
        }
        addAll(castItems)
    }
}

private fun detailScreensaverSimilar(
    items: List<TmdbRecommendationItem>,
    hiddenTitleKeys: Set<String>,
    normalizedType: String
): List<TmdbRecommendationItem> = items.filterNot { rec ->
    HiddenTitles.hides(
        hiddenTitleKeys,
        normalizedType,
        rec.title ?: rec.name,
        rec.releaseDate?.take(4)?.toIntOrNull()
            ?: rec.firstAirDate
                ?.take(4)?.toIntOrNull(),
        "tmdb:${rec.id}"
    )
}

private fun detailRecommendations(
    source: TmdbRecommendations?,
    hiddenTitleKeys: Set<String>,
    normalizedType: String
): List<TmdbRecommendationItem> =
    detailScreensaverSimilar(
        source?.results.orEmpty(),
        hiddenTitleKeys,
        normalizedType
    ).distinctBy { it.id }

private fun personRowKey(member: TmdbCastMember): String =
    "person${member.id}${member.character.orEmpty()}"

/**
 * Files a rail card's [requester] under [key] for the life of the card.
 *
 * The map used to be written directly during composition, so an entry outlived
 * the card that registered it - and a drill-down reuses this composition for a
 * different title while the rail keys (`genre:`, `rec:`, `network:` ...) are
 * not namespaced by title. Hand-back and return-focus reads in that window
 * found an unattached requester, spent their retry budgets and abandoned.
 * Disposing the registration removes it, which is what Home's card rail has
 * always done. The removal is conditional on the value still being THIS
 * requester: a replacement registration under the same key must survive the
 * old card's disposal.
 */
@Composable
private fun RegisterRailRequester(
    requesters: MutableMap<String, FocusRequester>,
    key: String,
    requester: FocusRequester
) {
    DisposableEffect(key, requester) {
        requesters[key] = requester
        onDispose {
            if (requesters[key] === requester) requesters.remove(key)
        }
    }
}

/**
 * The key the episodes rail gives one episode of a season.
 *
 * Deliberately NOT the episode's stream id, which is the obvious choice and was
 * the one it used: that id is FILE numbering (see
 * [com.kennyb1201.kbstream.data.player.EpisodeScheme]), so it is not unique on
 * the shows the scheme exists for. A file holding two TMDB segments gives two
 * rows the SAME id - `sp2` maps episode 1 and episode 2 of a season onto its
 * first file - and Compose refuses a repeated LazyRow key with a hard
 * IllegalArgumentException rather than rendering anything. That is the reported
 * crash: `Key "tt3121722:4:1" was already used`, thrown as the Detail page
 * recomposed on return from playback (Sentry ANDROID-T), on a release where the
 * season listing had just started naming files instead of episodes.
 *
 * Season plus episode number is the identity the row actually HAS, and it is
 * unique per row however the files behind it are numbered - so the rail survives
 * every scheme, including one detected mid-season.
 *
 * The rail is deliberately ONE ROW PER EPISODE and not one row per file. A file
 * holding two segments is one thing to play and two things to watch, so merging
 * the pair into a single "E01 / E02" row would hide the second episode's
 * artwork, title and watch state behind the first. The shared file is already
 * expressed by the stream id and the scheme mapping; the rail keeps one row for
 * each episode that is in it (see EpisodeRowKeyTest).
 */
internal fun episodeRowKey(parentId: String, season: Int?, episodeNumber: Int): String =
    "$parentId:${season ?: "-"}:$episodeNumber"

/**
 * Keys of the rails a drill-down off this page can open from. [GENRE_ROW_KEY]
 * is the one that lives in the fixed header above the detail list rather than
 * as an item of it: it needs a name for the same reason the others do, so the
 * rail's own identity - never the position it happened to have - is what the
 * reveal looks for.
 */
private const val TAG = "DETAIL"

/**
 * How long the season posters' row must hold focus before the focused season
 * becomes the selected one (dig four, 2026-11-16, §2a).
 *
 * Long enough that a deliberate D-pad walk across eight posters is one season
 * load, not eight; short enough that stopping on a poster feels immediate. The
 * hero's own resolve uses the same 150 ms shape for the same reason.
 */
private const val SEASON_FOCUS_DWELL_MS = 140L

/**
 * How long a MOVIE deep link waits for its resume row before playing from the
 * start.
 *
 * A movie's deep link - a Continue Watching card, the widget, "Play on TV" -
 * waits for [DetailViewModel.resumeInfo] because that row is what makes the
 * press a RESUME rather than a fresh start. Every other wait on this path has an
 * exit: the season listing has failed and empty answers, and the root id has
 * [DetailViewModel.STREAM_ROOT_WAIT_MS]. This one had none, so a history read
 * that never published parked the hand-off's splash for good - covered, no
 * player behind it, and nothing on screen to say why. Same 5 s shape as the root
 * id, and the same outcome: a degraded-but-playing launch with no resume point
 * beats a splash that never ends (audit 2026-12-07).
 */
private const val MOVIE_RESUME_WAIT_MS = 5_000L

private const val GENRE_ROW_KEY = "genrerow"

/**
 * The overview's line caps are [DetailHeaderBudget]'s. The block now scrolls
 * with the Details tab instead of living in the fixed header, so the caps no
 * longer protect the strip; they keep the collapsed summary and its expanded
 * form readable at this page's type scale on short screens.
 */

/**
 * The season chips' list item: the first half of the episode section.
 *
 * Named like the chain rows' keys because a vertical press now REVEALS this
 * item the way it reveals a card rail - the episode section is two list items,
 * not one, which is why [DetailFocusChain] cannot name either of them (see
 * [detailRowKey]).
 */
private const val SEASON_ROW_KEY = "seasonrow"

/** The episode cards' list item: the second half of the episode section. */
private const val EPISODES_ROW_KEY = "episodesrow"

/** The Ratings tab's grid item key; also the chain row's list anchor. */
private const val RATINGS_GRID_ROW_KEY = "ratingsgrid"

/**
 * The rows that sit either side of the season poster row, by their list keys.
 *
 * Named here because they are not only anchors for the focus chain: each one is
 * also a neighbour whose arrival asks the page to show the poster row whole (see
 * [seasonRowRevealScroll]). Above it, in painted order, the ratings strip, the
 * fact cards, the tag rail and the episode-order chips; below it, the episode
 * cards.
 */
private const val OVERVIEW_ROW_KEY = "overviewrow"
private const val RATINGS_ROW_KEY = "ratingsrow"
private const val DETAIL_FACTS_ROW_KEY = "detailfacts"
private const val EPISODE_ORDER_ROW_KEY = "episode-order"
private const val KEYWORDS_ROW_KEY = "keywordsrow"
private const val PEOPLE_ROW_KEY = "peoplerow"
private const val NETWORK_ROW_KEY = "networkrow"
private const val PRODUCTION_ROW_KEY = "productionrow"
private const val REVIEWS_ROW_KEY = "reviewsrow"

/** The rail's entry-point tile, and its focus registry key (E2). */
private const val REVIEW_COMPOSE_KEY = "review:compose"
private const val COLLECTION_ROW_KEY = "collectionrow"
private const val MEDIA_STRIP_KEY = "mediastrip"
private const val MEDIA_ROW_KEY = "mediarow"
private const val RECS_ROW_KEY = "recsrow"

/**
 * How much of the episode card's width the bottom row's LEFT and RIGHT items may
 * take: the runtime label and the airdate (spec audit 2026-11-18, Detail L1).
 *
 * The row is one fixed 260dp Box with three absolutely-aligned children - the
 * runtime at CenterStart, the rating chip at Center, the airdate at CenterEnd -
 * so any side item could grow under the centre one on a narrow trigger (a long
 * "🕒 1h 12m left" plus a rating plus a date). A third each leaves the middle
 * ~90dp, which is wider than the TMDB plate and its number, and both side texts
 * ellipsise inside their share instead of colliding.
 */
private const val EPISODE_CARD_SIDE_FRACTION = 0.32f

/**
 * The play press's own log tag.
 *
 * The field report this comes from - a poster menu's "Play Manually" leaving
 * the viewer on this page, and the same row on the Play button then doing
 * nothing at all - was invisible in a capture because the delivery and every
 * cancelled attempt were silent. One line per delivered press names the intent
 * and the target it opened, so the next capture says which press produced
 * which picker instead of leaving it to elimination.
 */
internal const val DETAIL_PLAY_TAG = "DETAIL_PLAY"

/** How many times the rail reveal and the focus request are retried. */
private const val RETURN_FOCUS_STEPS = 15

/** Delay between those retries, long enough for a frame to be laid out. */
private const val RETURN_FOCUS_DELAY_MS = 40L

/**
 * How many times a neighbour's arrival asks the poster row to be revealed.
 *
 * Two, because the focus landing is a scroll of its own and the framework's
 * request and this one can cross: the first pass lands after the focused row has
 * settled and does the work, and the second measures what the page looks like
 * afterwards and fixes the residue if the two scrolls raced. A third pass has
 * nothing left to add - the rule returns zero the moment both rows are whole.
 */
private const val SEASON_ROW_REVEAL_PASSES = 2

/**
 * How many frames a reveal pass waits for the list to stop scrolling.
 *
 * ~130ms at 60Hz: long past the focus landing's own animation, and short enough
 * that a page the viewer is still scrolling by hand is left alone rather than
 * measured mid-flight.
 */
private const val SEASON_ROW_REVEAL_SETTLE_FRAMES = 8

/**
 * The wait before [retryChipColumn] asks a present-but-unready row again: the
 * 2026-10-14 GENRE -> KEYWORDS race, where the rail is on screen but its chips
 * have not registered yet. Long enough for a frame to be laid out, short enough
 * that a row which is genuinely not there is still stepped over without a felt
 * pause.
 */
private const val RETRY_CHIP_DELAY_MS = 50L

/**
 * How many of those waits a row the page HAS gets before the walk steps over
 * it.
 *
 * One ask a frame later was not enough: a rail that is still being composed -
 * the keywords rail after a drill-down, the episode section while its season
 * listing is landing - registers its chips several frames after the row is on
 * screen, so a single retry failed and the press walked on as if the row could
 * not take the focus at all. Four frames is ~200ms: past the two or three
 * frames a rail needs to file its first chip, and short enough that the walk
 * over a page of unready rows still lands well inside the second, because this
 * budget is spent ONCE PER ROW and ONLY on a row `presence` says this page has -
 * a row that is not there is still stepped over with no wait.
 */
private const val RETRY_CHIP_STEPS = 4

/**
 * Scrolls the detail list until the item keyed [rowKey] is on screen, trying
 * [hintIndex] first and then stepping outwards from it.
 *
 * Two things have to be waited for, because the list is lazy and the page
 * composes it in pieces: the list having been measured at all - until then a
 * scroll request has nothing to apply to - and the rail being composed, since
 * a card that is not composed has no FocusRequester to take the focus. The
 * index recorded on the way out is tried first, because the sections above a
 * rail do not normally change between two visits; the steps outwards are what
 * pick the rail up when one of them gained or lost an item while the
 * drill-down was open. The rail's own key is the anchor, never the position.
 */
private suspend fun LazyListState.revealRail(rowKey: String, hintIndex: Int): Boolean {
    var waited = 0
    while (layoutInfo.totalItemsCount == 0 && waited < RETURN_FOCUS_STEPS) {
        delay(RETURN_FOCUS_DELAY_MS)
        waited++
    }

    // The row is already composed: there is nothing to reveal, and a
    // scrollToItem here would move the viewport past a row the press may be
    // standing on. This is the reveal that disposed the focused episode chip
    // and fed the 449 revocations - the landing ask only needs the row present,
    // not the hint honored.
    if (layoutInfo.visibleItemsInfo.any { it.key == rowKey }) return true

    val hint = hintIndex.coerceAtLeast(0)
    val candidates =
        buildList {
            add(hint)
            for (delta in 1..8) {
                if (hint - delta >= 0) add(hint - delta)
                add(hint + delta)
            }
        }

    for (index in candidates) {
        runCatching { scrollToItem(index) }
        delay(RETURN_FOCUS_DELAY_MS)
        if (layoutInfo.visibleItemsInfo.any { it.key == rowKey }) return true
    }

    return false
}

/**
 * The poster row's neighbour half (spec 2026-11-17, F3): whichever row beside
 * the season posters the hand is on, the poster row is kept WHOLE wherever the
 * viewport allows it to be.
 *
 * A focus landing is a minimal scroll - the framework shows the row that took
 * the focus and nothing else - so the row next in the scroll direction stays
 * with whatever sliver of the viewport was left over, and a poster row sliced
 * through the middle is what that sliver looks like. The report was exactly
 * that: whole when the posters are focused (and that must not regress), cut at
 * the bottom edge from the row above, cut at the top edge from the row below.
 *
 * So each neighbour row asks, on arrival, for one scroll that leaves both rows
 * whole; [seasonRowRevealDecision] is the arithmetic and returns zero when there
 * is nothing to fix. **When both cannot be whole, the focused row wins** - the
 * priority the reveal fix of 2026-11-17 flipped, after this page cut the episode
 * cards instead of a poster (see the rule's own KDoc; S1/S2 in the spec). Two
 * things here keep it from being a scroll of its own the viewer has to sit
 * through:
 *
 *  - each pass waits for the list to STOP scrolling before measuring, because
 *    the focus landing of the row that just arrived may still be travelling -
 *    measuring it mid-flight would land the poster row where the row was, not
 *    where it ended up, and the two animations would fight over the viewport;
 *  - passes are collapsed, so a D-pad walk across one row's cards (every card a
 *    fresh arrival) is one reveal, not one per card;
 *  - the last settled zero is remembered with the list position it was measured
 *    at, so a further chip in the SAME row does not re-run a reveal that has
 *    nothing to fix. A page that has settled stays settled under the hand.
 *
 * It only ever scrolls the OUTER list. The rows themselves are untouched, the
 * focused row is untouched - its rect is one of the two the delta keeps whole,
 * which is the conservative form of "keep the focused chip composed": a row
 * that stays composed cannot dispose the focus inside it - and a neighbour
 * whose poster row is nowhere on screen asks for nothing, since that row is not
 * in the measurables and nothing is being cut.
 */
private class SeasonRowReveal(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    // The ring and the focus scale are drawn outside a card's bounds. A row
    // flush with the viewport edge can therefore be the row the framework
    // decides is no longer composed. The reveal keeps the focused band this
    // far inside the edge, in the list's own pixels.
    private val focusGuardPx: Int = 0
) {
    private var job: Job? = null

    /**
     * The newest row that asked, while a job is running.
     *
     * A fast D-pad walk (S5) asks once per row it crosses, and the collapse
     * below drops the later asks rather than starting a second job - so without
     * this the running job would keep measuring the row the hand had already
     * left. The job re-reads the field on every pass, which is what makes the
     * last row of a walk the one the reveal serves.
     */
    private var requestedKey: String? = null

    /**
     * The last neighbour whose reveal settled at zero, plus the list position
     * that made that zero true.
     *
     * A chip-to-chip walk inside one row lands on a new focus target every
     * press, and every gain used to re-ask this reveal. With the list still at
     * the position the zero was measured at there is nothing to fix, so the
     * ask is dropped until the list actually moves (or the hand enters another
     * neighbour). This is the damping half of round four's F2: a settled poster
     * row must stay put while the hand walks its chips, not be scrolled afresh
     * per chip.
     */
    private var settledKey: String? = null
    private var settledFirstIndex: Int = -1
    private var settledFirstOffset: Int = -1

    /** [neighbourKey] is the list item key of the row that just took the focus. */
    fun ask(neighbourKey: String) {
        requestedKey = neighbourKey
        if (job?.isActive == true) return
        if (isSettledAtCurrentPosition(neighbourKey)) return
        job =
            scope.launch {
                repeat(SEASON_ROW_REVEAL_PASSES) { pass ->
                    awaitFrame()
                    var settled = 0
                    while (
                        listState.isScrollInProgress &&
                        settled < SEASON_ROW_REVEAL_SETTLE_FRAMES
                    ) {
                        awaitFrame()
                        settled++
                    }
                    val key = requestedKey ?: return@launch
                    val decision = measure(key)

                    if (decision == null) {
                        // A row is not in the list's measure - the poster row is
                        // off screen (nothing is being cut) or the neighbour has
                        // not been laid out yet. That is not a decision: the next
                        // pass measures again. Only the LAST pass may turn it into
                        // one, and that answer is "nothing to do".
                        if (pass == SEASON_ROW_REVEAL_PASSES - 1) {
                            SeasonRowRevealTrace.record(
                                neighbourKey = key,
                                branch = SEASON_ROW_REVEAL_UNMEASURED,
                                delta = 0
                            )
                        }
                        return@repeat
                    }

                    if (listState.isScrollInProgress) {
                        // The settle wait ran out while the landing was still
                        // travelling. A number read here describes where the row
                        // is mid-flight, so it is not a decision either - least of
                        // all a zero, which is what ended the whole job under the
                        // old rule (F2).
                        return@repeat
                    }

                    if (decision.delta == 0) {
                        // A measured zero on a settled list: both rows are whole.
                        // The one exception worth its own name is the don't-fit
                        // page where the focused row was already whole - the rule
                        // decided, and it decided to leave the poster cut (F1).
                        val branch =
                            if (decision.branch == SEASON_ROW_REVEAL_DONT_FIT_NEIGHBOUR) {
                                SEASON_ROW_REVEAL_DONT_FIT_NEIGHBOUR
                            } else {
                                SEASON_ROW_REVEAL_SETTLED_ZERO
                            }
                        SeasonRowRevealTrace.record(
                            neighbourKey = key,
                            branch = branch,
                            delta = 0
                        )
                        rememberSettled(key)
                        return@launch
                    }

                    // A scroll is a decision however the page looked: the trace
                    // line says which branch produced it, and the delta says how
                    // far the next pass has to re-measure from.
                    SeasonRowRevealTrace.record(
                        neighbourKey = key,
                        branch = decision.branch,
                        delta = decision.delta
                    )
                    runCatching { listState.animateScrollBy(decision.delta.toFloat()) }
                }
            }
    }

    /**
     * The focus left this neighbour before its reveal ran. Dropping the key
     * makes the running job re-read an empty request instead of scrolling for a
     * row the hand has already left - the scroll that used to dispose the next
     * focused item during the 449 episode flap.
     */
    fun release(neighbourKey: String) {
        if (requestedKey == neighbourKey) requestedKey = null
    }

    private fun isSettledAtCurrentPosition(neighbourKey: String): Boolean =
        settledKey == neighbourKey &&
            settledFirstIndex == listState.firstVisibleItemIndex &&
            settledFirstOffset == listState.firstVisibleItemScrollOffset

    private fun rememberSettled(neighbourKey: String) {
        settledKey = neighbourKey
        settledFirstIndex = listState.firstVisibleItemIndex
        settledFirstOffset = listState.firstVisibleItemScrollOffset
    }

    /** Null when either row is not laid out - see the unmeasured branch above. */
    private fun measure(neighbourKey: String): SeasonRowRevealDecision? {
        val info = listState.layoutInfo
        val season =
            info.visibleItemsInfo.firstOrNull { it.key == SEASON_ROW_KEY } ?: return null
        val neighbour =
            info.visibleItemsInfo.firstOrNull { it.key == neighbourKey } ?: return null
        val focusedStart = neighbour.offset
        val focusedEnd = neighbour.offset + neighbour.size
        return seasonRowRevealDecision(
            seasonStart = season.offset,
            seasonEnd = season.offset + season.size,
            neighbourStart = neighbour.offset,
            neighbourEnd = neighbour.offset + neighbour.size,
            viewportStart = info.viewportStartOffset,
            viewportEnd = info.viewportEndOffset,
            // Horizontal rails share the neighbour row's vertical band, which
            // is the part a vertical reveal can dispose; a vertical rail's
            // focused card is still inside it. Passing the band here means the
            // clamp covers every neighbour that asks, not only the episode row.
            focusedStart = focusedStart,
            focusedEnd = focusedEnd,
            focusGuard = focusGuardPx
        )
    }
}

/**
 * Makes the row this sits on a neighbour of the poster row for
 * [SeasonRowReveal]: whenever the focus is somewhere inside it - a chip, a fact
 * card, an episode card - the poster row is asked to show itself whole.
 *
 * `hasFocus`, not `isFocused`: the observer sits on the row's container and the
 * focus is on a card inside it, so the aggregate is the question this asks.
 */
private fun Modifier.revealSeasonRowOnFocus(
    reveal: SeasonRowReveal,
    neighbourKey: String
): Modifier = onFocusChanged { state ->
    if (state.hasFocus) reveal.ask(neighbourKey) else reveal.release(neighbourKey)
}

private enum class EpisodeFocusEdge { START, END }

private data class EpisodeTransitionState(
    val edge: EpisodeFocusEdge? = null
)

/**
 * A focus loss the chain did not ask for: the row that owned the focus, and
 * the row it was observed on when the revocation became visible (HEADER for
 * the framework's restart-to-Play), or null when focus was simply dropped.
 */
private data class DetailFocusReclaim(
    val row: DetailRow,
    val observed: DetailRow?
)

private data class PosterMenuTarget(
    val tmdbId: Int,
    val mediaType: String,
    val name: String,
    /**
     * The rail card this poster is, for the menu's "Go to Details": the record
     * is raised when the action runs rather than when the menu opens, so a
     * menu dismissed on any other action leaves nothing behind. Null for a
     * menu raised from somewhere with no rail to return to.
     */
    val returnTarget: DetailReturnTarget? = null,
    /** The rail card's own poster, so the menu files the pick under its art. */
    val posterUrl: String? = null
)

private data class SeasonMenuTarget(
    val seasonNumber: Int,
    val seasonName: String,
    val episodeNumbers: List<Int>
)

/** E2: ratings grid bindings, kept out of the giant DetailScreen method. */
private data class RatingsGridBindings(
    val episodesBySeason: Map<Int, List<ResolvedEpisode>>,
    val columns: List<RatingSeasonColumn>,
    val source: RatingsSource,
    val hasScores: Boolean
)

@Composable
private fun rememberRatingsGridBindings(
    detailKey: String,
    summaries: List<TmdbSeasonSummary>,
    episodeRatings: Map<Int, Map<Int, Double>>,
    episodeMalRatings: Map<Int, Map<Int, Double>>,
    episodes: List<ResolvedEpisode>,
    vmLoadedSeason: Int?,
    ratingsSeasonEpisodes: Map<Int, List<ResolvedEpisode>>,
    ratingsSeasonLoading: Set<Int>,
    ratingsSeasonFailed: Set<Int>,
    ratingsSeasonLoaded: Set<Int>,
    today: LocalDate,
    kidsBlocked: Boolean
): RatingsGridBindings {
    val ratingsEpisodesBySeason = remember(
        episodes,
        vmLoadedSeason,
        ratingsSeasonEpisodes
    ) {
        buildMap {
            putAll(ratingsSeasonEpisodes)
            vmLoadedSeason?.let { season -> put(season, episodes) }
        }
    }
    val ratingsIncludeSpecials = remember(summaries) {
        summaries.any {
            it.seasonNumber == 0 && (it.episodeCount ?: 0) > 0
        }
    }
    val ratingsColumnsData = remember(
        summaries,
        episodeRatings,
        episodeMalRatings,
        ratingsEpisodesBySeason,
        ratingsIncludeSpecials
    ) {
        ratingSeasonColumns(
            summaries = summaries,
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
            ratingsSourceChosen = ratingsSourceData
        }
    }
    val source = if (kidsBlocked) {
        RatingsSource.IMDB
    } else {
        ratingsSourceChosen ?: ratingsSourceData
    }
    val hasScores = !kidsBlocked && (
        episodeRatings.values.any { it.isNotEmpty() } ||
            episodeMalRatings.values.any { it.isNotEmpty() }
        )
    return RatingsGridBindings(
        episodesBySeason = ratingsEpisodesBySeason,
        columns = ratingsColumns,
        source = source,
        hasScores = hasScores
    )
}

/** H4: the TV season half-star dialog, kept out of the giant DetailScreen method. */
@Composable
private fun SeasonRateDialogHost(
    target: Pair<Int, String>?,
    mediaType: String,
    ids: List<String?>,
    title: String,
    year: Int?,
    onDismiss: () -> Unit
) {
    val active = target ?: return
    val seasonNumber = active.first
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val activeProfile by com.kennyb1201.kbstream.data.sync.ProfileManager
        .activeProfile.collectAsStateWithLifecycle()
    var revision by remember { mutableStateOf(0) }
    val current = remember(revision, seasonNumber) {
        EpisodeRatingStore.ratingFor(
            context = context,
            mediaType = mediaType,
            ids = ids,
            title = title,
            year = year,
            season = seasonNumber,
            episode = null
        )
    }
    val feedback = rememberKBFeedback()
    val kidsOnly = activeProfile?.kidsMaxAge != null
    fun finish(stored: Boolean, value: Double?) {
        revision++
        onDismiss()
        feedback.show(
            text = if (stored) {
                if (value == null) {
                    kbResources.getString(R.string.detail_rating_removed)
                } else {
                    kbResources.getString(
                        R.string.detail_rating_rated,
                        EpisodeRatingStore.formatRating(value)
                    )
                }
            } else {
                kbResources.getString(R.string.detail_rating_save_failed)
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
                mediaType = mediaType,
                ids = ids,
                title = title,
                year = year,
                season = seasonNumber,
                episode = null,
                rating = value
            )
            finish(stored, value)
        },
        onRemove = {
            val stored = EpisodeRatingStore.setRating(
                context = context,
                mediaType = mediaType,
                ids = ids,
                title = title,
                year = year,
                season = seasonNumber,
                episode = null,
                rating = null
            )
            finish(stored, null)
        },
        onCancel = onDismiss
    )
}

internal data class EpisodeMenuTarget(
    val season: Int,
    val episode: Int,
    val episodeTitle: String?,
    val seasonEpisodeNumbers: List<Int>,
    val streamId: String,
    val overview: String?,
    val runtimeMinutes: Int? = null
)

/**
 * A NETWORK or PRODUCTION chip whose long-press menu is open.
 *
 * The chip's own fields are all the Browse row needs: [categoryKey] is the
 * browse category the chip belongs to ("services" for a network, "studios"
 * for a production company), which is what decides the screen a Home tile
 * opens, and [id]/[name] are the entity the chip already links to. [onHome]
 * is read when the menu OPENS, so the action says Add or Remove for the state
 * the mirror is actually in.
 */
private data class StudioChipMenuTarget(
    val categoryKey: String,
    val id: Int,
    val name: String,
    val onHome: Boolean
)

private data class DetailFactItem(
    val label: String,
    val value: String,
    /**
     * Whether [value] may run past the two lines every other fact card is
     * capped at. Only the Awards fact sets it: OMDB answers with a whole
     * sentence ("Won 2 Oscars. 159 wins & 220 nominations total"), and
     * truncating that to "Won 2 Oscars. 159 wins & 220 nom…" would hide the
     * half of it that carries the counts. Left false elsewhere so the existing
     * facts keep the exact sizing they have today.
     */
    val wrap: Boolean = false
)

/**
 * The episodes rail's horizontal `contentPadding`, and the inset its landing
 * uses.
 *
 * One name for both, because the landing asks the row to rest exactly where its
 * own content already rests (see [RailCardLandingSpec]): if the padding and the
 * inset could drift apart, the first and last episodes would be nudged by that
 * difference on every pass. 24dp is the page's edge, the same inset every other
 * title-page rail holds.
 */
private val DetailEpisodeRailInset = 24.dp

/** Icon size for the header row's icon-only buttons (play / random / trailer). */
private val BUTTON_ICON_SIZE = 18.dp

/** Gap between an icon button's glyph and the progress row reserved under it. */
private val BUTTON_PROGRESS_GAP = 3.dp

/** Resume progress bar; its height is also the row every icon button reserves. */
private val BUTTON_PROGRESS_HEIGHT = 2.dp
private val BUTTON_PROGRESS_WIDTH = 26.dp

/**
 * Body shared by the header row's icon buttons: the glyph, then a row
 * underneath that only PLAY paints into when there is progress to resume.
 *
 * The row is reserved in EVERY button rather than only in the resume state,
 * so the three cards stay exactly the same height with their glyphs on one
 * baseline, and the row does not shift as progress appears or gets finished.
 *
 * The marks are the control bar's own geometry - ic_player_play for PLAY, and
 * ic_detail_shuffle / ic_detail_trailer for the other two - rather than
 * Material glyphs. The bar's icons were redrawn as vectors so that its buttons
 * would match each other (see ic_player_next); its play mark and Material's
 * PlayArrow happen to be the same triangle, but the shuffle and film-strip
 * glyphs are a different hand, and this row was the last place mixing them in.
 *
 * THE TINT IS THE FOCUS (spec 2026-11-28). Kenny: "can we take the accent away
 * unless its focused" - so an unfocused row carries NO accent anywhere: every
 * glyph is the card's content colour (KBTextHi, white) and the one focused
 * glyph is the theme accent. This is the opposite of [KBCard]'s general rule
 * (focus is spoken by the ring, the lift and the glow, never by the label),
 * and it is safe here for the reason that rule exists elsewhere: this row's
 * state marks - bookmark filled/outline, thumbs filled/outline - are SHAPE,
 * not colour, so an accent tint can never make a selected state unreadable.
 * The ring, scale and glow stay exactly as they are; the tint is additive.
 *
 * PLAY is not a special case any more. It used to keep the brand mark's brass
 * at the default accent (`Color.Unspecified`) and tint with the chosen accent
 * otherwise, which is why Kenny's Emerald Play mark was accent-coloured even
 * with nothing focused. The ring-and-triangle silhouette still reads as the
 * logo under a flat tint, so it follows the one rule like every other glyph.
 */
@Composable
private fun IconButtonBody(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    progress: Float? = null,
    // True while this button holds focus - including while its own menu is
    // open (`hasFocus`): see the row's `onFocusChanged` hooks.
    focused: Boolean = false
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(
            horizontal = 9.dp,
            vertical = 7.dp
        )
    ) {
        Icon(
            // painterResource + Icon tints with LocalContentColor, exactly as
            // the ImageVector form did - except while focused, when the glyph
            // takes the theme accent (see the note above). Read INSIDE the
            // composable: KBAccent is live state that an accent or profile
            // switch changes, and capturing it once is how the watch markers
            // froze on the first-loaded theme.
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (focused) KBAccentText else androidx.tv.material3.LocalContentColor.current,
            modifier = Modifier.size(BUTTON_ICON_SIZE)
        )

        Spacer(
            modifier = Modifier.height(BUTTON_PROGRESS_GAP)
        )

        Box(
            modifier = Modifier
                .width(BUTTON_PROGRESS_WIDTH)
                .height(BUTTON_PROGRESS_HEIGHT),
            contentAlignment = Alignment.CenterStart
        ) {
            if (progress != null) {
                // The bar is part of the PLAY button's accent presence, so it
                // follows the same focus rule the glyph does: leaving it
                // accent-coloured while the icon went neutral would leave the
                // button half-accented whenever nothing is focused. The fill
                // length is untouched - the bar still reads as progress, it
                // just stops announcing itself in the theme accent.
                //
                // Read HERE, inside the composable, rather than through a
                // top-level val: [KBAccent] is live state that an accent or
                // profile switch changes, and capturing it once is exactly how
                // the watch markers froze on the first-loaded theme (see
                // WatchMarkerAccentContractTest).
                val barColor = if (focused) KBAccent else KBTextHi
                val barShape = KBShapePill

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(barShape)
                        .background(barColor.copy(alpha = 0.3f))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .clip(barShape)
                        .background(barColor)
                )
            }
        }
    }
}

/**
 * The Detail screen's display name, or [UNKNOWN_SHOW_NAME] when there is no
 * real name to show.
 *
 * The screen's meta can carry the internal id as its `name` in three ways: an
 * unresolved add-on/TMDB merge (`buildMergedMeta`'s `?: id`), a TMDB record
 * whose `name` and `title` are both missing, and the cold-launch hand-off's
 * `displayName = showId` placeholder. That name is what this screen prints and
 * what every StreamsTarget on it copies into `displayName` - which the player
 * carries as `itemName` and prints as the show title in its Up Next panel. So
 * each candidate is filtered the way the Continue Watching cards already are
 * (see [upNextDisplayTitleOrNull]): an internal id is never a name.
 */
internal fun detailDisplayName(
    metaName: String?,
    tmdbName: String?,
    tmdbTitle: String?,
    hasArtwork: Boolean
): String =
    listOf(metaName, tmdbName, tmdbTitle)
        .firstNotNullOfOrNull { candidate ->
            upNextDisplayTitleOrNull(candidate, hasArtwork)
        }
        ?: UNKNOWN_SHOW_NAME

/**
 * Whether [this] key is one of the four directions a D-pad walk moves on.
 *
 * Only the directions count as a step for the page's `detail-walk` frame
 * session (see the meter in [DetailScreen]): SELECT and BACK are not walks, and
 * counting them would open a session for a press that moves nothing.
 */
private fun Key.isWalkDirectionKey(): Boolean =
    this == Key.DirectionUp ||
        this == Key.DirectionDown ||
        this == Key.DirectionLeft ||
        this == Key.DirectionRight

/**
 * [MOVIE_RESUME_WAIT_MS] as a composable, because the delivery cannot afford it
 * inline.
 *
 * `DetailScreen` is a composable whose bytecode already sits against the JVM's
 * 64 KB method limit, and a state plus an effect inside it pushed the release
 * build over with MethodTooLargeException (0.9.690). Everything a recomposition
 * or a re-create needs lives here; the page itself only reads the answer.
 */
@Composable
private fun rememberDetailPrephaseGateTrace(
    type: String,
    id: String
): DetailPrephaseGateTrace = remember(type, id) { DetailPrephaseGateTrace() }

@Composable
private fun rememberMovieResumeWaitExpired(
    type: String,
    id: String,
    initialTarget: StreamsTarget?,
    normalizedType: String
): Boolean {
    var resumeWaitExpired by remember(type, id) { mutableStateOf(false) }
    LaunchedEffect(type, id, initialTarget) {
        // A movie's history row is the only thing this waits for; a series deep
        // link has the episode list and the root id as its own exits, and
        // flipping a key on it at 5 s would restart the delivery for nothing.
        if (initialTarget == null || normalizedType == "series") return@LaunchedEffect
        delay(MOVIE_RESUME_WAIT_MS)
        resumeWaitExpired = true
    }
    return resumeWaitExpired
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DetailScreen(
    type: String,
    id: String,
    onNavigateDetail: (String, String) -> Unit,
    onNavigateActor: (Int, ActorEntryRole, String?) -> Unit,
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
     * The billboard's Play travelled here on the route (spec 2026-11-17, F1/F3):
     * press this page's own Play once it is ready.
     *
     * Not a [StreamsTarget] on purpose - the billboard must not name a stream or
     * an episode, and this page already resolves the movie's resume and the
     * series' resume/next-up. False for every other way in, so the Details
     * button never autoplays.
     */
    autoPlay: Boolean = false,
    initialPoster: String? = null,
    initialBackdrop: String? = null,
    initialClearLogo: String? = null,
    initialOverview: String? = null,
    // Reports the clearlogo this screen has resolved for the title, so a caller
    // covering the screen with the pre-playback splash can show that art the
    // moment it lands. See MainActivity's cover splash: it is painted before
    // Detail has its artwork, and without this it fell back to the plain name
    // while the NEXT splash showed the pulsing clearlogo.
    onClearLogoResolved: (String) -> Unit = {},
    // The same hand-off for the title's WIDESCREEN art, and for the same reason:
    // the Continue Watching / Up Next deep link that opens this screen carries
    // only the history row's meta, whose backdrop is usually absent, so the
    // cover splash ran artless while the player's own showed a still. Only a
    // real backdrop is reported - never [backdropUrl]'s poster fallback, which
    // is a portrait and would read as a zoomed, wrong still across the splash.
    onBackdropResolved: (String) -> Unit = {},
    // Reports the delivery effect's holding gate to the shell (CW splash fix,
    // Batch A), so the pre-phase watchdog can name the last gate it expired on.
    onPrephaseWaitingGate: (String) -> Unit = {},
    // The Trakt connect page (spec 2026-11-29, E2/F5).
    //
    // The review tile is the page's first entry point that can need an account
    // it does not have, and the honest answer to a disconnected post is the
    // connect page, not a composer that cannot send. The shell owns navigation,
    // so the press travels out exactly as a rail's does; returning repaints the
    // tile from the token the connect page just wrote.
    onOpenTrakt: () -> Unit = {},
    // Keyed per (type, id): DetailScreen is the only consumer of a shared
    // DetailViewModel, and an unscoped (Activity-wide) instance carries the
    // previous title's meta/episodes/resume state into the next one — the
    // Continue Watching auto-play effect then fired with the previous card's
    // play target (second card opened the first card's stream screen).
    // Keyed exactly as before: the key is what keeps one Detail page's state
    // from being reused by the next title.
    viewModel: DetailViewModel = hiltViewModel(key = "detail_${type}_$id")
) {
    // The phone entry: the same ViewModel and callbacks, laid out for touch.
    // One branch; the TV page below is unchanged (see DetailScreenMobile).
    if (!FormFactor.isTv) {
        DetailScreenMobile(
            type = type,
            id = id,
            onNavigateDetail = onNavigateDetail,
            onNavigateActor = onNavigateActor,
            // A network or production-company chip opens that Studio page,
            // exactly as the TV page's chips do (the same arguments).
            onNavigateStudio = onNavigateStudio,
            // The genre and keyword chips open the same Tag route the TV
            // page's rails push, with the same four arguments.
            onNavigateTag = onNavigateTag,
            onNavigateStreams = onNavigateStreams,
            // The rest of the route's own state: a Continue Watching deep link
            // carries its target, the cover splash is painted from the art it
            // arrived with, and both hand-backs below feed that same splash.
            initialTarget = initialTarget,
            autoPlay = autoPlay,
            initialPoster = initialPoster,
            initialBackdrop = initialBackdrop,
            initialClearLogo = initialClearLogo,
            initialOverview = initialOverview,
            onClearLogoResolved = onClearLogoResolved,
            onBackdropResolved = onBackdropResolved,
            // The phone's status-bar row above the reviews is the same entry
            // point, so it needs the same two answers.
            onOpenTrakt = onOpenTrakt,
            viewModel = viewModel
        )
        return
    }

    val scope = rememberCoroutineScope()

    // Compose's own focus search, used for the one press the chain has no row
    // for anymore (see [focusByGeometry]).
    val focusManager = LocalFocusManager.current

    // The vertical move in flight, if any (see [startFocusMove]), the direction
    // the press that started it asked for, and a generation so a cancelled move's
    // own cleanup cannot clear the one that replaced it.
    var focusMoveInFlight by remember { mutableStateOf<Job?>(null) }
    var focusMoveDirection by remember { mutableStateOf<DetailFocusDirection?>(null) }
    var focusMoveGeneration by remember { mutableStateOf(0) }
    // Snapshot-visible, unlike the Job above: the reclaim watcher keys on it, so
    // a revocation caused by a chain move (the old row being disposed as the
    // new one lands) is never treated as theft.
    var chainMoveActive by remember { mutableStateOf(false) }

    // The logical row the chain last owned, and the column it placed within
    // that row. `focusedRowNow` goes null on a revocation, which is why the
    // reclaim needs a separate memory of where the focus belonged.
    var lastOwnedRow by remember { mutableStateOf<DetailRow?>(null) }
    var lastOwnedColumn by remember { mutableIntStateOf(0) }

    // A focus loss the chain did not ask for, and the one row a failed reclaim
    // has already tried for. The latter stops a reclaim loop: if the reclaim is
    // itself revoked, the trace says `reclaim failed` and the watcher waits for
    // the next real press before trying again.
    var pendingFocusReclaim by remember { mutableStateOf<DetailFocusReclaim?>(null) }
    var focusReclaimSerial by remember { mutableIntStateOf(0) }
    var reclaimBlockedFor by remember { mutableStateOf<DetailRow?>(null) }
    // The screensaver is the one overlay whose return is not a chain ask: it
    // covers the page but does not remove its controls, so a dismiss can leave
    // focus where the overlay put it (or nowhere). Remember that it was up so
    // the hide can hand the page's own last row back through the reclaim path.
    var screensaverWasVisible by remember { mutableStateOf(false) }
    // The effect is keyed on the serial, never on the request it consumes:
    // clearing the request inside the effect must not cancel the reclaim.

    // EPISODES is two list items (the season chips and the episode cards), so
    // moving between them is one logical row staying focused, not a LOST/GAIN
    // pair. A loss is held for one frame and dropped only if the same row gained
    // again (the handoff); the serial makes that check independent of which
    // container reports first.
    var focusGainSerial by remember { mutableIntStateOf(0) }
    var lastGainRow by remember { mutableStateOf<DetailRow?>(null) }

    /**
     * The overview's "View more" toggle: the page's UP-only stop, and the
     * landing a DOWN press takes when the chain can place it nowhere - while the
     * DOWN out of the toggle itself is the return to the first row the page has,
     * answered with the rows it has NOW (see [overviewToggleVerticalFocus]).
     *
     * Declared at screen scope, not inside the block that draws it, because the
     * presses that target it are built at screen scope too - and because the
     * field report that created it exposed a focusable surface nothing could
     * ask for ("theres no way to click the see more"). The block is the first
     * item of the Details tab now (2026-11-22), so the landing reveals that
     * list item before asking for the toggle.
     */
    val overviewToggleRequester = remember { FocusRequester() }

    /**
     * The tab content region's own focus handle: the landing of last resort for
     * a DOWN out of the strip (see `enterTabContent`'s container arm).
     *
     * Armed only while that press is asking - a container that could always take
     * focus would win the geometric search against the cards inside it, and the
     * rows that DO land on that press would stop landing. The sink disarms
     * itself when the viewer leaves it (see the node's own `onFocusChanged`).
     */
    val tabContentFocusSink = remember { FocusRequester() }

    var tabContentSinkArmed by remember { mutableStateOf(false) }

    /**
     * Whether the content sink is the surface holding the focus right now - the
     * state the handoff below waits on (spec 2026-11-21, rule 4).
     */
    var tabContentSinkHoldsFocus by remember { mutableStateOf(false) }

    /**
     * The chain row that ACTUALLY holds the focus, as reported by the rows'
     * own `onFocusChanged` (spec 2026-11-21, rule 5: focus is verified, not
     * assumed).
     *
     * `requestFocus()` answering true only says a node accepted the ask in that
     * frame; the list's own restorer used to take it back a frame later while
     * every line still read `landed=true`. This is the observation that makes a
     * landing checkable, and the trace below records every gain and loss so a
     * paste shows where focus IS rather than where it was asked to go.
     */
    var focusedRowNow by remember { mutableStateOf<DetailRow?>(null) }

    // Batch A interaction fence: any content landing or scroll stops the
    // history correction from moving the tab under the viewer later.
    var detailTabInteractionFence by remember(type, id) { mutableStateOf(false) }

    /**
     * Traces focus gains and losses for one chain row.
     *
     * Attached to the row's CONTAINER: a `LazyRow`'s own `onFocusChanged` sees
     * its children's focus, so one modifier covers every card in the rail. The
     * notes are de-duplicated per row, so walking within a rail is one GAIN,
     * not one per card.
     */
    fun traceRowFocus(row: DetailRow): Modifier = Modifier.onFocusChanged { state ->
        if (state.hasFocus) {
            focusGainSerial++
            lastGainRow = row
            if (focusedRowNow != row) {
                // A gain the chain did not place is how the framework's restart
                // to Play becomes visible: remember where focus belonged and
                // let the watcher reclaim it after this composition applies.
                val owned = lastOwnedRow
                // The framework's restart lands on the header (Play). A gain on
                // any other row while no move is in flight is a hand-back, a
                // drill-down return or another legitimate surface taking focus,
                // so it becomes the owned row instead of a reclaim candidate -
                // and so does ANY gain while the page's own move is in flight,
                // which is what keeps a deliberate press's landing (the strip's
                // UP onto Play, spec 2026-11-27) from being read as a theft.
                // The rule is shared with the tests rather than inlined, because
                // the press that bypassed a move is exactly what broke.
                val revoked = DetailFocusMoveRules.revokedRow(row, owned, chainMoveActive)
                if (revoked != null) {
                    pendingFocusReclaim = DetailFocusReclaim(revoked, row)
                    focusReclaimSerial++
                } else {
                    lastOwnedRow = row
                    reclaimBlockedFor = null
                    pendingFocusReclaim = null
                }
                focusedRowNow = row
                if (row != DetailRow.HEADER && row != DetailRow.TABS) {
                    detailTabInteractionFence = true
                }
                DetailTrace.note("detail focus GAIN ${row.name}")
            }
        } else if (focusedRowNow == row) {
            // A loss is only real when the same logical row does not take over.
            // EPISODES is two containers, and the focus dispatcher may report
            // the old one before the new one, so the verdict waits one frame;
            // a row that is genuinely gone (or stolen) is still reported on
            // that next frame.
            val serialAtLoss = focusGainSerial
            scope.launch {
                awaitFrame()
                if (lastGainRow == row && focusGainSerial != serialAtLoss) {
                    return@launch
                }
                val stillFocused = focusedRowNow == row
                if (stillFocused) focusedRowNow = null
                // The row did lose the focus even when another row already
                // gained it; keep the LOST line honest.
                DetailTrace.note("detail focus LOST ${row.name}")
                if (stillFocused && lastOwnedRow == row && !chainMoveActive) {
                                                pendingFocusReclaim = DetailFocusReclaim(row, null)
                            focusReclaimSerial++

                }
            }
        }
    }

    // A drill-down can reuse this composition for another title. Its focus
    // ownership belongs to that title, not the one the viewer just left.
    LaunchedEffect(type, id) {
        focusGainSerial++
        lastGainRow = null
        focusedRowNow = null
        lastOwnedRow = null
        lastOwnedColumn = 0
        pendingFocusReclaim = null
        focusReclaimSerial++
        reclaimBlockedFor = null
        chainMoveActive = false
    }

    /**
     * Whether the overview currently overflows its four collapsed lines - i.e.
     * whether the "View more" toggle is on this page at all.
     *
     * Written where the overview item composes (see the Details list), read by
     * the presses that target it. Sticky across the list item's disposal on
     * purpose: the answer belongs to the OVERVIEW TEXT, which does not change
     * when the item scrolls away. DetailTabChain.rowPresence masks it outside
     * the Details tab.
     */
    var overviewToggleAvailable by remember { mutableStateOf(false) }

    /**
     * The row presence of the LATEST composition, for a press that has to wait
     * for the page to finish loading before it can be told it is at the edge.
     *
     * A key handler's own `presence` argument is the composition that created
     * the handler; a wait can outlive that composition, and the presence that
     * landed a moment later is the one that knows the rows arrived (see
     * [awaitRowsThenMove]).
     */
    val latestRowPresence = remember { mutableStateOf<DetailRowPresence?>(null) }

    // Batch 3: one same-direction repeat queued behind the in-flight move.
    var queuedFocusRepeat by remember { mutableStateOf<DetailFocusDirection?>(null) }
    var queuedFocusRepeatDirection by remember { mutableStateOf<DetailFocusDirection?>(null) }
    var queuedFocusRepeatFrom by remember { mutableStateOf<DetailRow?>(null) }
    var queuedFocusRepeatPresence by remember { mutableStateOf<DetailRowPresence?>(null) }
    var focusRepeatSerial by remember { mutableStateOf(0) }

    /**
     * Starts [move] as the page's one in-flight D-pad move, cancelling any move
     * still waiting on a frame.
     *
     * The chain's moves are asynchronous by necessity - a rail the scroll has
     * disposed has to be scrolled back in and then asked again a frame at a
     * time, up to [RETURN_FOCUS_STEPS] of them - so a press is free to arrive in
     * the middle of one. Two moves in flight then race each other: a DOWN that
     * is still retrying a rail it could not land on would finish AFTER the
     * viewer had already pressed UP, and snap them back down to where they came
     * from. A move only ever answers the press that started it, so a press in the
     * OPPOSITE direction cancels the older one and the focus ends up where the
     * last press asked for it.
     *
     * A press in the SAME direction is not a new instruction, and cancelling it is
     * what kept the episode section out of reach (spec 2026-11-15, third round):
     * the move into it has to ask its season chip a frame at a time, so a viewer
     * pressing at his normal cadence killed it and restarted it until he stopped.
     * The same direction now coalesces into the move in flight (see
     * [DetailFocusMoveRules]) and the paste says so with `via=coalesced`, which is
     * what leaves `via=cancelled` meaning "the viewer reversed".
     */
    fun startFocusMove(
        from: DetailRow,
        direction: DetailFocusDirection,
        presence: DetailRowPresence? = null,
        move: suspend () -> Unit
    ) {
        val inFlight = focusMoveInFlight
        when (DetailFocusMoveRules.decide(inFlight?.isActive == true, focusMoveDirection, direction)) {
            // THE SAME INTENT, RESTATED (spec 2026-11-15, third round). A repeat
            // press while the move is still retrying is not a new instruction -
            // it is the same one, and the move already heading there is the one
            // it wants. Cancelling here is what killed the KEYWORDS -> EPISODES
            // move five times in one paste: the section's chip takes a frame at
            // a time to answer, the next press arrives inside that window, and
            // the move restarts from nothing, forever.
            DetailFocusMoveRules.Decision.COALESCE -> {
                // Batch 3: queue ONE repeat behind the move in flight. Holding
                // Down used to have its repeats silently swallowed until the
                // first move released the key.
                queuedFocusRepeat = direction
                val target = (presence ?: latestRowPresence.value)?.let {
                    DetailFocusChain.nextRow(from, direction, latestRowPresence.value ?: it)
                }
                // Named, so the next paste can tell a repeat from a reversal: a
                // `coalesced` line means the press agreed with the move, and
                // `cancelled` now only ever follows an opposite press.
                DetailTrace.note(
                    "detail move $from $direction -> ${target ?: "none"} " +
                        "landed=pending via=coalesced"
                )
            }

            // A new intent - the first press, or a REVERSAL. The cancel is the
            // design reason this exists: a DOWN still retrying must never land
            // after the viewer pressed UP and snap them back down.
            DetailFocusMoveRules.Decision.LAUNCH,
            DetailFocusMoveRules.Decision.CANCEL_AND_LAUNCH -> {
                inFlight?.cancel()
                val generation = ++focusMoveGeneration
                chainMoveActive = true
                reclaimBlockedFor = null
                pendingFocusReclaim = null
                val job = scope.launch {
                    try {
                        move()
                    } finally {
                        // Only if nothing newer has taken over: a cancelled move
                        // finishes AFTER its replacement was handed out.
                        if (focusMoveGeneration == generation) {
                            focusMoveInFlight = null
                            focusMoveDirection = null
                            chainMoveActive = false
                            val repeatDirection = queuedFocusRepeat
                            queuedFocusRepeat = null
                            val repeatFrom = focusedRowNow
                            if (repeatDirection != null && repeatFrom != null &&
                                repeatFrom != from
                            ) {
                                val repeatPresence = latestRowPresence.value ?: presence
                                if (repeatPresence != null) {
                                    queuedFocusRepeatDirection = repeatDirection
                                    queuedFocusRepeatFrom = repeatFrom
                                    queuedFocusRepeatPresence = repeatPresence
                                    focusRepeatSerial += 1
                                }
                            }
                        }
                    }
                }
                focusMoveInFlight = job
                focusMoveDirection = direction
            }
        }
    }

    /**
     * The press's fall-through: Compose's own geometric focus search, run from
     * wherever the focus actually is, in the direction the viewer pressed.
     *
     * This is the move any surface WITHOUT a chain handler would have got
     * anyway - the overview's toggle, the fact cards and the ratings strip all
     * rely on it - so it is the honest answer for a chain press that found no
     * row it could land on. It cannot be left to the key event: the page's
     * handlers consume the key they own immediately (the move is asynchronous
     * by necessity, see [startFocusMove]), so "return false and let the default
     * search run" is no longer something the handler can still do. The search
     * is therefore STARTED here, once the chain has said it has nothing to
     * offer that way and the press is not at a real edge of the page (see
     * [DetailFocusChain.isPageEdge]).
     *
     * The field report behind this: on titles whose rows in the pressed
     * direction were still loading (or were fewer than the page assumed), every
     * row in the walk failed on the same frame, the walk ran out, and the press
     * was consumed with the focus unmoved - the "press does nothing at all" on
     * a genre, season or episode chip.
     *
     * Answers whether the search moved the focus, so "the walk found nothing and
     * so did the platform" is reported rather than assumed.
     */
    fun focusByGeometry(direction: DetailFocusDirection): Boolean =
        runCatching {
            focusManager.moveFocus(
                when (direction) {
                    DetailFocusDirection.UP -> FocusDirection.Up
                    DetailFocusDirection.DOWN -> FocusDirection.Down
                }
            )
        }.getOrDefault(false)

    /**
     * What a chain move does with a press its landing could not place.
     *
     * [from] is the row the press STARTED on, and that is the row [presence]
     * has to be asked about: a walk can end on the bottom row of the page
     * having started in the middle of it, and the rows it stepped over were
     * there all along - they were just not ready to take the focus yet. So only
     * the two real edges stay put, and every other press is handed to the
     * platform's default search ([focusByGeometry]) instead of being consumed
     * where it stands.
     *
     * Answers whether the press ended up moving anything, so a move that went
     * nowhere at all is reported rather than assumed to have worked.
     */
    fun fallThroughIfMidPage(
        from: DetailRow,
        direction: DetailFocusDirection,
        presence: DetailRowPresence
    ): Boolean {
        if (DetailFocusChain.isPageEdge(from, direction, presence)) return false
        Log.w(
            TAG,
            "$from $direction had no landing; falling through to the default search"
        )
        return focusByGeometry(direction)
    }

    /**
     * The page's one hand-back driver (see [rememberDetailHandBack]).
     *
     * A dismissal RECORDS the surface it was raised from and then closes; the
     * driver's single effect delivers the hand-back a frame later, once the
     * menu's scrim and its focused node have left the tree and the card
     * underneath has been recomposed. The ask is retried across frames and its
     * landing is the request's own answer - a request against a node that
     * cannot take focus yet answers FALSE rather than throwing, so the one-shot
     * ask missed silently and the D-pad restarted at the top of the page (the
     * episode row, which is the reported scroll-up).
     *
     * A record may carry a LIVE resolver: the rail targets are filed in the
     * maps below as their rails compose, and a card whose requester was rebuilt
     * while the overlay was up is found there again instead of being asked
     * through a dead instance. Whatever the resolver answers, the target is the
     * surface that opened the menu or overlay - only its delivery changed.
     */
    val handFocusBack = rememberDetailHandBack()

    // The requesters every rail files as it composes: what a hand-back's live
    // resolver reads (see the driver above) and what the page's own vertical
    // handoff aims at. Declared before the dismiss functions because they
    // record through them.
    val railFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val seasonFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    val episodeFocusRequesters =
        remember { mutableMapOf<Pair<Int, Int>, FocusRequester>() }
    // One ordered slot per COLUMN of the narrow chip rails whose vertical
    // neighbours are decided here (the NETWORK, PRODUCTION and PEOPLE rails),
    // the row key naming the rail and the list index being the column: what a
    // vertical press steps by. A column nothing has been laid out for is null,
    // so a press into a rail that is not composing falls through rather than
    // pulling the focus out of the page.
    val chipColumnRequesters =
        remember { mutableMapOf<String, MutableList<FocusRequester?>>() }

    // ── Hold to glide a rail (2026-12-05, the all-screens pass) ───────────
    //
    // HORIZONTAL ONLY on this page. A held Left/Right glides the rail under the
    // focus and lands on the card it stopped at; a single press still steps one
    // card, because the hook never consumes the first press. Down is left as the
    // walk it is: the page's vertical chain carries the tab strip, the season row
    // and the rails in one painted order (see DetailFocusChain), and taking Down
    // over would break the handoffs the chain exists for.
    //
    // The landing reads `chipColumnRequesters`, which every rail already fills
    // with one slot per column for the page's own vertical handoff - the map a
    // glide needs is the map the chain already keeps, so no rail grew a second
    // registry.
    // The state is built in its own method (see rememberDetailGlide) because this
    // one is at what the JVM will compile: the 12:44 run failed with `Method too
    // large: DetailScreenKt.DetailScreen` when the block below was inline here.
    val detailGlide = rememberDetailGlide()

    var selectedSeason by remember { mutableStateOf<Int?>(null) }
    // A cell press on the Ratings grid jumps to that episode's card on the
    // Episodes tab. Remembered until the card takes focus (or the season row
    // does when the card cannot be focused).
    var ratingsJumpEpisode by remember(type, id) { mutableStateOf<Pair<Int, Int>?>(null) }
    // A Ratings press with autoplay on in an unloaded season waits here for
    // that season's listing, then plays the exact cell clicked. A focus move,
    // Back, or leaving the tab clears it.
    var ratingsPendingPlay by remember(type, id) { mutableStateOf<Pair<Int, Int>?>(null) }

    // A NETWORK / PRODUCTION chip opens its screen on a press, so its
    // long-press menu is where the Search browse chips' "keep this on Home"
    // action lives. The prefs are read when the menu opens and written from
    // the action; Home re-reads them when it next composes (KBHomeViewModel).
    val chipMenuContext = androidx.compose.ui.platform.LocalContext.current
    var chipMenuRevision by remember { mutableStateOf(0) }
    // Batch 1 input fix: BrowseHomeShortcuts lives in SharedPreferences as a
    // Moshi JSON blob. Reading and parsing it once per chip per recomposition
    // (and again in the long-press lambda) was the Detail chip lag. Hoist one
    // read-once set per revision; add/remove bumps the revision.
    val browseHomeShortcutKeys = remember(chipMenuContext, chipMenuRevision) {
        com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts
            .list(chipMenuContext)
            .mapTo(HashSet()) { shortcut ->
                com.kennyb1201.kbstream.data.kb.BrowseHomeShortcuts.chipKey(
                    shortcut.categoryKey,
                    shortcut.id,
                    shortcut.name
                )
            }
    }
    var studioChipMenu by remember {
        mutableStateOf<StudioChipMenuTarget?>(null)
    }

    // The chip that raised the menu. The menu is a focus group drawn over the
    // page (see PosterContextMenu), so without an explicit hand-back closing it
    // left nothing focused and the D-pad restarted at the top of the screen.
    var lastStudioChipFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    fun dismissStudioChipMenu() {
        val chipKey = studioChipMenu?.let { menu ->
            if (menu.categoryKey == "services") {
                "network:${menu.id}"
            } else {
                "company:${menu.id}"
            }
        }
        studioChipMenu = null
        handFocusBack("network/production chip menu", lastStudioChipFocusRequester) {
            chipKey?.let { railFocusRequesters[it] }
        }
    }
    // B2: profile-scoped detail key and kids-blocked flag, declared before the
    // overlay/composer state so a profile switch closes them with fresh state.
    val activeProfileKey by viewModel.activeProfileKey.collectAsStateWithLifecycle()
    val kidsBlocked by viewModel.kidsBlocked.collectAsStateWithLifecycle()
    val profileDetailKey = "$activeProfileKey|$type:$id"
    var selectedReview by remember(profileDetailKey) { mutableStateOf<TmdbReview?>(null) }
    // D4: spoiler-free profiles gate every preview per card until explicit reveal.
    var revealedReviewIds by remember(profileDetailKey) { mutableStateOf(setOf<String>()) }

    // The review tile that raised the fullscreen ReviewOverlay. Same rule as the
    // long-press menus (see [dismissPosterMenu]): the overlay is a focus group
    // drawn OVER the page, so closing it without a hand-back left the D-pad
    // focused on a disposed node, which the framework answers by restarting at
    // the top of the screen.
    var lastReviewTileFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    fun dismissReviewOverlay() {
        val reviewId = selectedReview?.id
        selectedReview = null
        handFocusBack("review overlay", lastReviewTileFocusRequester) {
            reviewId?.let { railFocusRequesters["review:$it"] }
        }
    }

    // ── The review composer (spec 2026-11-29, E2/F4) ──────────────────────
    //
    // Three pieces of state, split by who owns them: the dialog owns its text
    // (so a failed post keeps it), and the page owns whether it is open, the
    // post in flight, and the outcome being explained inline. A successful post
    // closes the dialog - the review appearing at the head of the rail is the
    // success message.
    var composeReview by remember(profileDetailKey) { mutableStateOf(false) }
    var composePending by remember(profileDetailKey) { mutableStateOf(false) }
    var composeError by remember(profileDetailKey) { mutableStateOf<TraktCommentOutcome?>(null) }
    var composeSession by remember(profileDetailKey) { mutableStateOf(0) }

    // The "Write a review" tile that raised the composer. Same hand-back rule
    // as the review overlay above: a dialog is a focus group drawn OVER the
    // page, so dismissing it has to hand the D-pad somewhere real.
    var lastComposeTileFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    fun dismissReviewCompose() {
        composeSession += 1
        composePending = false
        composeReview = false
        composeError = null
        ReviewDraftMemory.clear(profileDetailKey)
        handFocusBack("review compose", lastComposeTileFocusRequester) {
            railFocusRequesters[REVIEW_COMPOSE_KEY]
        }
    }

    // Long-press context menu for More Like This / collection rail posters.
    var posterMenu by remember {
        mutableStateOf<PosterMenuTarget?>(
            null
        )
    }

    var lastPosterFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    fun dismissPosterMenu() {
        val railKey = posterMenu?.returnTarget?.targetKey
        posterMenu = null
        handFocusBack("poster menu", lastPosterFocusRequester) {
            railKey?.let { railFocusRequesters[it] }
        }
    }

    // Long-press context menu for the season chips (mark a whole season
    // watched / unwatched).
    var seasonMenu by remember {
        mutableStateOf<SeasonMenuTarget?>(
            null
        )
    }

    var lastSeasonFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    fun dismissSeasonMenu() {
        val seasonNumber = seasonMenu?.seasonNumber
        seasonMenu = null
        handFocusBack("season menu", lastSeasonFocusRequester) {
            seasonNumber?.let { seasonFocusRequesters[it] }
        }
    }

    // Spoiler-free mode: the episode cards already hide an episode the viewer
    // has not started, and the long-press menu they open has to agree with them
    // (see the menu's heading).
    //
    // Read through the synced revision, not once for the screen: the mode is a
    // SYNCED pref, so a change made on another device (or a pull on this one)
    // has to repaint what is already on screen. A bare `remember(context)` only
    // re-read it when this screen was left and re-entered, so the menu kept the
    // old answer (see [PrefsPayloadApplier.revision]).
    val spoilerFreeContext = LocalContext.current
    val spoilerFreeRevision by com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
        .revision.collectAsStateWithLifecycle()
    val spoilerFreeEnabled = remember(spoilerFreeContext, spoilerFreeRevision) {
        AppPreferences.getSpoilerFree(spoilerFreeContext)
    }

    // Long-press context menu for the episode cards (mark this / previous /
    // whole season, or play manually).
    var episodeMenu by remember {
        mutableStateOf<EpisodeMenuTarget?>(
            null
        )
    }
    // H4: season rating dialog (half-stars, local-only store, title untouched).
    var seasonRateTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }

    var lastEpisodeFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    fun dismissEpisodeMenu() {
        val slot = episodeMenu?.let { it.season to it.episode }
        episodeMenu = null
        handFocusBack("episode menu", lastEpisodeFocusRequester) {
            slot?.let { episodeFocusRequesters[it] }
        }
    }

    // The mark-return window (episode mark/unmark focus-return fix). While a
    // mark action's watched/resume republication is in flight, the derived
    // target steering below is muted and the pressed card's season is pinned
    // explicitly. It releases on settled state, bounded timeout, or the
    // viewer's own D-pad input.
    var markReturnPending by remember { mutableStateOf<DetailMarkReturn?>(null) }
    var markAnnouncement by remember { mutableStateOf<String?>(null) }
    var markAnnouncementSerial by remember { mutableStateOf(0) }

    fun markReturnSteeringSuppressed(): Boolean = markReturnPending != null

    fun beginEpisodeMarkReturn(target: EpisodeMenuTarget) {
        // The target was captured when the card menu opened; pin its season so
        // resume deletion or an episode reload cannot re-derive it to season 1.
        selectedSeason = target.season
        val pending = DetailMarkReturn(
            kind = DetailMarkReturnKind.EPISODE,
            season = target.season,
            episode = target.episode,
            streamId = target.streamId
        )
        markReturnPending = pending
        DetailTrace.note("detail mark-return pinned ${pending.pinnedTrace()}")
    }

    fun beginSeasonMarkReturn(target: SeasonMenuTarget) {
        selectedSeason = target.seasonNumber
        val pending = DetailMarkReturn(
            kind = DetailMarkReturnKind.SEASON_CHIP,
            season = target.seasonNumber
        )
        markReturnPending = pending
        DetailTrace.note("detail mark-return pinned ${pending.pinnedTrace()}")
    }

    fun beginSemanticsMarkNoSteer(
        season: Int,
        episode: Int,
        streamId: String,
        announcement: String
    ) {
        // TalkBack marks in place: no season write, no scroll and no focus ask.
        val pending = DetailMarkReturn(
            kind = DetailMarkReturnKind.EPISODE,
            season = season,
            episode = episode,
            streamId = streamId,
            noSteer = true
        )
        markReturnPending = pending
        markAnnouncementSerial += 1
        markAnnouncement = announcement
        DetailTrace.note("detail mark-return pinned ${pending.pinnedTrace()}")
    }

    var userManuallyChangedSeason by remember { mutableStateOf(false) }
    // The season a focus move ASKED for, applied after a dwell (dig four,
    // 2026-11-16, §2a). Focusing a season poster selects it, and a D-pad walk
    // across that row is one focus move per poster - so eight posters were eight
    // season switches, each emptying the episode row and refilling it. The dwell
    // collapses a walk onto the poster the viewer settles on, exactly as the
    // hero's own resolve does; tapping a poster still selects immediately
    // (onSeasonSelected is untouched).
    var pendingSeasonFocus by remember { mutableStateOf<Int?>(null) }
    // Every inner row takes the idle window (spec 2026-11-18, F4): the root
    // column already had it, but a step along a row still paid that card's
    // first composition on the landing frame.
    val episodesRowState = rememberIdleLazyListState()
    val seasonRowState = rememberIdleLazyListState()
    // ── Tabs (spec 2026-11-21, Detail tabbed revamp) ────────────────────────
    //
    // The page paints the same items it always did; a tab is only the name of
    // the group they live in (see [DetailTabs]). The selection is declared up
    // here, before the list it drives, so the list can have one scroll state
    // PER TAB from the first composition: switching tabs must come back to
    // where the viewer was, not to the top of the page.
    //
    // It starts on Details because nothing is known about the payload yet; the
    // effect at the row presence below moves a series onto Episodes the moment
    // its seasons land, and a remembered tab from the last visit wins over both
    // (see [DetailTabMemory]).
    // The tab the page should open on, read BEFORE the first composition of the
    // content so a return from the player or a drill-down rebuilds with the
    // right tab's rows already in place (and its rail-restoring effect then
    // finds the rail it is looking for).
    val detailKey = profileDetailKey
    // The title's own normalised type, read from the route before anything
    // loads: the strip (below) and the default tab are decided from it, so
    // neither can change when a payload arrives (spec 2026-11-21, rule 3).
    val normalizedType = when (type.lowercase()) {
        "tv", "show" -> "series"
        // Anime catalogs emit type "anime"; TMDB serves those shows under
        // series, so the season/episode UI must treat anime as series.
        "anime", "anime.series" -> "series"
        "anime.movie" -> "movie"
        else -> type.lowercase()
    }
    val isSeriesTitle = normalizedType == "series"
    // The active profile's kids ceiling, or null: kids profiles hide Reviews.
    val kidsCeiling by viewModel.kidsCeiling.collectAsStateWithLifecycle()
    // F6 (spec 2026-11-27) / Batch A (2026-12-30): the watch-history answer
    // that decides whether a series moves from the first-frame Details tab to
    // Episodes. Declared before the tab state so the repair effect can use it.
    val historyPresence by viewModel.historyPresence.collectAsStateWithLifecycle()
    // THE STRIP IS STABLE FROM THE FIRST FRAME (spec 2026-11-21, rule 3).
    // Which pills exist is the title's answer, not the payload's: a series has
    // Episodes, everything else has the tabs a title can have. A tab whose
    // section is still loading paints its loading state INSIDE the tab (see
    // DetailTabChain.placeholder), so no pill pops in or out and the focused
    // pill's node is never recreated under the viewer's press.
    val availableTabs = remember(isSeriesTitle, kidsCeiling) {
        DetailTabChain.stableTabs(isSeriesTitle, kidsProfile = kidsCeiling != null)
    }
    // The overview's line caps. The block scrolls inside the Details tab, so
    // these are no longer a header-height guarantee; they keep the collapsed
    // summary short and the expanded form bounded on a 960x540dp television.
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val overviewCollapsedLines = remember(screenHeightDp) {
        DetailHeaderBudget.collapsedLines(screenHeightDp)
    }
    val overviewExpandedLines = remember(screenHeightDp) {
        DetailHeaderBudget.expandedLines(screenHeightDp)
    }
    // Batch A: the remembered tab is a RETURN signal only. A fresh open starts
    // on Details (or an explicit episode request), and NONE history overrides
    // an old remembered Episodes record instead of reviving it.
    val entryKind = remember(detailKey) { DetailTabMemory.consumeEntryKind(detailKey) }
    DetailPresenceTrace.noteEntry(entryKind.name.lowercase())
    val rememberedTab =
        remember(detailKey, availableTabs) {
            if (entryKind == DetailTabEntryKind.RETURN) {
                DetailTabMemory.read(detailKey)?.takeIf { it in availableTabs }
            } else null
        }
    // Batch A A3: CW initialTarget and billboard autoPlay are explicit episode
    // intent and are exempt from the history correction.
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
    // True once the viewer has used the strip or its content. The history
    // correction may move the tab only before that; after it, the tab is theirs.
    var tabChosenByViewer by remember(detailKey) { mutableStateOf(false) }
    LaunchedEffect(availableTabs) {
        if (activeTab !in availableTabs) {
            activeTab =
                DetailTabChain.historyDefaultTab(
                    isSeries = isSeriesTitle,
                    hasHistory = historyPresence == DetailHistoryPresence.SOME
                )
        }
    }
    LaunchedEffect(detailKey, activeTab) {
        if (activeTab == DetailTab.REVIEWS) {
            viewModel.loadDeferredReviews()
        }
    }
    // One requester per pill: the strip is the row the chain lands on, and the
    // page asks for the SELECTED pill when a press arrives there from below.
    val tabFocusRequesters = remember {
        DetailTab.entries.associateWith { FocusRequester() }
    }
    // Where the viewer was standing inside each tab, so coming back to Cast
    // lands on the rail they left rather than its header.
    val tabLastRow = remember { mutableStateMapOf<DetailTab, DetailRow>() }
    // The page's FULL row presence, before the selected tab narrows it. Held
    // here because the strip's own handlers need to answer for the tab they
    // just switched TO, whose scoped presence has not been published yet.
    val latestPageRowPresence = remember { mutableStateOf<DetailRowPresence?>(null) }
    val episodesTabListState = rememberIdleLazyListState()
    val detailsTabListState = rememberIdleLazyListState()
    val castTabListState = rememberIdleLazyListState()
    val moreLikeThisTabListState = rememberIdleLazyListState()
    val reviewsTabListState = rememberIdleLazyListState()
    val mediaTabListState = rememberIdleLazyListState()
    val ratingsTabListState = rememberIdleLazyListState()
    // B2: a profile/title change drains the old profile's remembered tab scroll
    // and last-row focus instead of handing them to the new key.
    LaunchedEffect(detailKey) {
        tabLastRow.clear()
        episodesTabListState.scrollToItem(0)
        detailsTabListState.scrollToItem(0)
        castTabListState.scrollToItem(0)
        moreLikeThisTabListState.scrollToItem(0)
        reviewsTabListState.scrollToItem(0)
        mediaTabListState.scrollToItem(0)
        ratingsTabListState.scrollToItem(0)
    }
    val detailListState = when (activeTab) {
        DetailTab.EPISODES -> episodesTabListState
        DetailTab.DETAILS -> detailsTabListState
        DetailTab.RATINGS -> ratingsTabListState
        DetailTab.CAST -> castTabListState
        DetailTab.MORE_LIKE_THIS -> moreLikeThisTabListState
        DetailTab.REVIEWS -> reviewsTabListState
        DetailTab.MEDIA -> mediaTabListState
    }
    LaunchedEffect(detailListState) {
        snapshotFlow { detailListState.isScrollInProgress }
            .collect { scrolling ->
                if (scrolling) detailTabInteractionFence = true
            }
    }
    // Back from depth inside a tab scrolls to the top and returns focus to the
    // current tab pill (the strip); Back while the strip already has focus
    // exits the screen. Overlays registered later keep their own
    // Back-closes-first behavior.
    var tabStripFocused by remember { mutableStateOf(false) }
    BackHandler(enabled = !tabStripFocused) {
        scope.launch {
            runCatching { detailListState.scrollToItem(0) }
            runCatching { tabFocusRequesters[activeTab]?.requestFocus() }
        }
    }

    // The Detail page's frame lines (F5, 2026-12-04). Every surface the field
    // complained about had a `frame:` line except this one: Home, Library, Guide
    // and Catalog write theirs, so "opening Detail is laggy" was the one report a
    // paste could not measure at all - the walk meter sees the rail the viewer
    // LEFT, not the page arriving. Two sessions, the same shapes as Home's:
    //
    //  - the tab's list for a real scroll (`frame: detail`), and
    //  - the page's D-pad steps (`frame: detail-walk`).
    //
    // The step trigger is the PRESS, not a focus callback, and that is a
    // property of this page rather than a shortcut: Detail's focus moves are
    // commanded by the chain (`askRow`, `DetailFocusChain`) and no card publishes
    // "I took focus" to the page the way Home's rails do through
    // `focusedCardRequester`. Every move that can cost a frame still starts with
    // a direction key, which the page root already listens to for the
    // screensaver, so that is where the step is counted.
    TrackScrollFrames(label = "detail", state = detailListState)
    var detailWalkStep by remember { mutableStateOf(0) }
    TrackFocusSteps(label = "detail", step = { detailWalkStep })
    // The OPEN itself has no press on this screen - the CENTER that opened it
    // belonged to Home, whose session closed as this page composed - so without
    // this one step the frames the page's own build spends would land in no
    // session at all, which is the half of the report this change exists for.
    LaunchedEffect(Unit) { detailWalkStep++ }
    // F3 of the 2026-11-17 detail spec: the poster row is kept whole from either
    // neighbour, so it can never be seen cut mid-poster at a viewport edge (see
    // [SeasonRowReveal]). Hoisted here because the asking rows are LazyColumn
    // items of their own and the answer is one scroll of this list.
    val seasonRowFocusGuardPx = with(LocalDensity.current) { 12.dp.roundToPx() }
    val seasonRowReveal =
        remember(detailListState, scope, seasonRowFocusGuardPx) {
            SeasonRowReveal(detailListState, scope, seasonRowFocusGuardPx)
        }
    // Every rail a drill-down off this page can be opened from, each with the
    // scroll state and the per-card requesters a return needs: the rail is put
    // back on screen, scrolled to the card that was pressed, and that card
    // takes the focus by requester - a rail that is not composing it has
    // nothing for a plain requestFocus to land on. One requester map serves
    // them all: the key a card is filed under names its rail.
    val genreRowState = rememberIdleLazyListState()
    val keywordsRowState = rememberIdleLazyListState()
    val peopleRowState = rememberIdleLazyListState()
    val networkRowState = rememberIdleLazyListState()
    val productionRowState = rememberIdleLazyListState()
    val collectionRowState = rememberIdleLazyListState()
    val mediaRowState = rememberIdleLazyListState()
    val recsRowState = rememberIdleLazyListState()
    // The review rail is a chain row like every other card rail, so it needs
    // its own scroll state for the reveal's rail-scroll step (see
    // [railStateFor]): without one the rail could be entered by column only
    // while the card in that column happened to be composed already.
    val reviewsRowState = rememberIdleLazyListState()
    LaunchedEffect(detailKey) { reviewsRowState.scrollToItem(0) }
    // B1/B2/B5: the reading anchor is captured ONLY by a user sort/load-more
    // action and consumed once. Leg arrival and reordering never scroll it.
    // Tab entry and title change clear it and start at review card 0.
    var reviewAnchorId by remember(profileDetailKey) { mutableStateOf<String?>(null) }
    var reviewFocusedId by remember(profileDetailKey) { mutableStateOf<String?>(null) }
    var reviewAnchorScrollPending by remember(profileDetailKey) { mutableStateOf(false) }
    val reviewHeaderFirstFocusRequester = remember { FocusRequester() }
    LaunchedEffect(detailKey, activeTab) {
        reviewAnchorId = null
        reviewFocusedId = null
        reviewAnchorScrollPending = false
        if (activeTab == DetailTab.REVIEWS) {
            runCatching { reviewsRowState.scrollToItem(0) }
            ReviewsTrace.noteAnchor(index = 0, scroll = 0)
        }
    }
    val episodeOrderRowState = rememberIdleLazyListState()

    /**
     * Where a card of the rail keyed [rowKey] sits right now: the record a
     * return is rebuilt from, and the index of the rail itself as it stands,
     * so the rail can be put back on screen (see [DetailReturnFocus]).
     */
    fun returnTargetFor(
        rowKey: String,
        targetKey: String,
        itemIndex: Int
    ): DetailReturnTarget =
        DetailReturnTarget(
            detailKey = detailKey,
            targetKey = targetKey,
            rowKey = rowKey,
            rowIndex = detailListState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == rowKey }?.index ?: -1,
            itemIndex = itemIndex
        )

    /**
     * Remembers the rail card a drill-down is being opened from, so backing
     * out of it lands back on that card instead of the play button.
     */
    fun rememberReturnTarget(rowKey: String, targetKey: String, itemIndex: Int) {
        DetailReturnFocus.record(returnTargetFor(rowKey, targetKey, itemIndex))
    }

    /**
     * The horizontal scroll state of the rail named [rowKey], when the row is a
     * single LazyRow of chips or cards.
     *
     * A chip rail is lazy in BOTH directions: the vertical reveal puts the rail
     * item on screen, but the chip the press asks for can still be disposed
     * inside it - the rail left at the far end by a RIGHT press, or by a
     * drill-down return, whose `scrollToItem(itemIndex)` puts the returned chip
     * at the rail's LEFT edge and disposes every chip before it. A disposed
     * chip's requester answers false forever, so the column has to be scrolled
     * into composition before the ask (see [revealAndFocusChipColumn]).
     *
     * The same mapping the drill-down return uses for its own rail; kept here so
     * a rail added to one is visible to the other.
     *
     * EVERY row [focusRow] can aim at is mapped here, the review rail included:
     * the reveal's rail-scroll step reads this mapping, so a row missing from it
     * could only be entered while the card in the press's column happened to be
     * composed already. A row that is not a single list item (the header above
     * the list, the episode section that is two rails at once) has no state of
     * its own and answers null; the reveal then asks without a rail scroll.
     */
    fun railStateFor(rowKey: String): LazyListState? = when (rowKey) {
        GENRE_ROW_KEY -> genreRowState
        KEYWORDS_ROW_KEY -> keywordsRowState
        PEOPLE_ROW_KEY -> peopleRowState
        NETWORK_ROW_KEY -> networkRowState
        PRODUCTION_ROW_KEY -> productionRowState
        COLLECTION_ROW_KEY -> collectionRowState
        RECS_ROW_KEY -> recsRowState
        REVIEWS_ROW_KEY -> reviewsRowState
        EPISODE_ORDER_ROW_KEY -> episodeOrderRowState
        MEDIA_ROW_KEY -> mediaRowState
        else -> null
    }

    /**
     * Files a chip's [requester] under its COLUMN in the rail named [rowKey]
     * (see [focusChipColumn]). Called as the rail composes, so an index the
     * rail has not reached yet - or one a separator takes - stays null.
     *
     * The registry has a LIFECYCLE now. A drill-down ("More Like This") reuses
     * this composition for a narrower title while the slots filed from the wider
     * one stay behind, so a registration TRIMS the trailing slots the rail no
     * longer has and the title-change effect clears the map outright. The
     * ask-time clamp ([focusChipColumn]) is what guarantees a press can never
     * aim past the rail; this is the hygiene that keeps the two counts from
     * drifting apart in the first place.
     */
    fun registerChipColumn(rowKey: String, column: Int, requester: FocusRequester) {
        if (column < 0) {
            return
        }

        val slots = chipColumnRequesters.getOrPut(rowKey) { mutableListOf() }
        // No layoutInfo read here. Reading it during item composition made every
        // chip subscribe to its rail's layout, so a scroll or a layout pass
        // invalidated item compositions that would otherwise skip. The stale
        // trailing slots this used to trim are already clamped at ask time by
        // [focusChipColumn], which reads the rail's true count on the press -
        // not in composition - and the title-change effect clears the map.
        while (slots.size <= column) {
            slots.add(null)
        }
        slots[column] = requester
    }

    /**
     * Hands focus to the chip in the same COLUMN of [rowKey], and reports
     * whether that chip took it.
     *
     * Every one of these rails carries a focusRestorer, so a vertical press
     * that is left to the default search - or to that rail's restorer - lands
     * on the chip that rail was LAST left on. That is the reported bug: DOWN
     * from the leftmost NETWORK chip reached a PRODUCTION chip several columns
     * to its right, because the production rail still remembered one. Asking
     * for the column directly is the whole fix; the rails cannot be trusted to
     * agree on geometry, and they are measured independently.
     *
     * A rail that is not composed at all, or a column nothing has been laid out
     * for yet, answers false so the press falls through to the default search
     * rather than going nowhere. A rail SHORTER than the one the press came
     * from clamps to its last chip ([DetailChipColumns.columnFor]).
     *
     * The answer is the request's OWN report, not "the call did not throw". An
     * unattached requester - which is exactly what a disposed rail's slot holds,
     * because [registerChipColumn] files requesters as rails compose and nothing
     * unfiles them - prints the focus warning and RETURNS false rather than
     * throwing. `runCatching { ... }.isSuccess` was therefore true for every
     * call ever made, and this answered true for a rail that was not on screen
     * at all: the press was consumed with the focus left on the row it came
     * from, and [revealAndFocusChipColumn] - the arm that puts the rail back -
     * could never run. A miss is the caller's cue to retry, which is what the
     * reveal does and what the retries in [focusTopOfPage] do.
     */
    fun focusChipColumn(rowKey: String, fromColumn: Int): Boolean {
        val slots =
            chipColumnRequesters[rowKey]?.takeIf { it.isNotEmpty() } ?: return false
        // Clamped by what the RAIL has, not by the slots filed from it. The two
        // are the same number while one title is being read, and stop being the
        // same the moment a drill-down reuses this composition for a narrower
        // one: the reveal's rail scroll already clamps by the true count, so a
        // clamp here on the stale slot count was a second answer to the same
        // question - one that could stop short of a column the other had
        // already scrolled to. The rail's count wins; the slots' length is only
        // the fallback for a rail that has not measured yet.
        val railCount = railStateFor(rowKey)?.layoutInfo?.totalItemsCount ?: 0
        val count = if (railCount > 0) railCount else slots.size
        val column = DetailChipColumns.columnFor(fromColumn, count) ?: return false
        val requester = slots.getOrNull(column) ?: return false
        val landed = runCatching { requester.requestFocus() }.getOrDefault(false)
        if (landed) lastOwnedColumn = column
        return landed
    }

    /**
     * Whether the rail keyed [rowKey] has registered any chip yet.
     *
     * The slots are filed as the rail COMPOSES ([registerChipColumn]), so an
     * empty list is a rail that is not in the tree, and a list of nulls is a
     * rail whose chips have not been laid out. Either way a column ask cannot
     * land - and, crucially, cannot be read as "this row will not take the
     * focus": the question has not been answered yet, it has not been asked.
     * The 2026-11 field report (a title that stranded on a genre, season or
     * episode chip with the press doing nothing at all) is exactly that answer
     * arriving one frame too early, once per row, until the walk ran out.
     */
    fun chipColumnReady(rowKey: String): Boolean =
        chipColumnRequesters[rowKey]?.any { it != null } == true

    /**
     * [focusChipColumn], asked again across a few bounded frames while the row's
     * chips register.
     *
     * The 2026-10-14 field race: a rail this page HAS can be composed on screen
     * while its chips are still registering, so the first ask fails and the
     * press used to step straight over a row that was there - the reported
     * "GENRE -> KEYWORDS looked like a skip". The retry is gated on the row's
     * OWN readiness now: it keeps asking only while the rail has chips filed
     * ([chipColumnReady]) and the ask is still short of the column, for at most
     * [RETRY_CHIP_STEPS] frames. Only [focusRow]'s present-but-unanswered arm
     * calls it, so a row that is not on this page is still stepped over with no
     * wait at all.
     */
    suspend fun retryChipColumn(rowKey: String, fromColumn: Int): Boolean {
        var attempts = 0
        while (attempts < RETRY_CHIP_STEPS) {
            delay(RETRY_CHIP_DELAY_MS)
            if (focusChipColumn(rowKey, fromColumn)) return true
            attempts++
        }
        return false
    }

    /**
     * Puts the chip rail keyed [rowKey] back into composition and gives the chip
     * in the same COLUMN the focus: the move a vertical press makes when the
     * rail it aims at exists but the scroll has disposed it (see
     * [focusChipColumn]).
     *
     * A disposed rail answers false to [focusChipColumn] because it has no chip
     * to take the focus - the requesters it filed as it composed are unattached
     * once it is gone - and nothing on the press side can tell that from the
     * row genuinely not being there. Treating disposal as absence is what
     * skipped the NETWORK rail on the way up out of PRODUCTION, and what left
     * the press with nowhere to land on the way up out of NETWORK. [revealRail]
     * scrolls the rail back in, anchored on [fromRowKey] - the rail a vertical
     * press came from is that rail's neighbour, so its index is the closest
     * hint there is - and the focus request is then held back until the row is
     * composed again and retried while its cards register.
     *
     * [fromRowKey] is NULL for the two chain rows that are not a list item - the
     * header row above the list, and the episode section, which is a season chip
     * row and an episode row at once (see [detailRowKey]). The hint is then the
     * top of the list: a worse anchor than a neighbour's index, but a press
     * coming out of those rows has nothing better to offer, and refusing to
     * reveal at all is what made DOWN off the episode rail jump over a row that
     * was only one screen below it.
     *
     * Answers whether the focus landed, but the caller consumes the press
     * either way (see [focusTopOfPage]): a key handed to an async scroll must
     * never also be handed to the default search.
     */
    suspend fun revealAndFocusChipColumn(
        rowKey: String,
        fromRowKey: String?,
        fromColumn: Int
    ): Boolean {
        val hint = detailListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == fromRowKey }?.index ?: 0
        detailListState.revealRail(rowKey, hint)
        var attempts = 0
        var railScrolled = false
        while (attempts < RETURN_FOCUS_STEPS) {
            // The rail has to be back in composition before its card can take
            // the focus, and a lazy list composes it a frame or more after the
            // scroll that brings it back: the row's own key among the visible
            // items is the proof that asking is worth doing. Firing at a card
            // that is not composed yet fails silently, which is the stranding.
            //
            // A rail whose chips are already filed counts as composed even when
            // the row is not a list item at all: the genre chips live in the
            // fixed header above the list, so their key is never among the
            // visible items and this loop used to spend its whole budget
            // waiting for a row that could not appear - then report a failure
            // for a rail that was on screen all along.
            val composed =
                chipColumnReady(rowKey) ||
                    detailListState.layoutInfo.visibleItemsInfo.any { it.key == rowKey }
            if (composed) {
                // The chip rail is lazy a second time: the chip in the press's
                // COLUMN can be disposed inside a rail that is on screen (see
                // [railStateFor]), and then no number of vertical reveals will
                // make it answer. Scroll the rail to that column once - its own
                // item count is the clamp, so a shorter rail lands on its last
                // chip exactly as [DetailChipColumns] says it should - and only
                // then ask. This is the GENRE -> KEYWORDS skip: after a keyword
                // drill-down the rail sits at the returned chip's index, the
                // column the press asks for is off the left edge, and the press
                // fell through to the episode card below.
                if (!railScrolled) {
                    val rail = railStateFor(rowKey)
                    val columns = rail?.layoutInfo?.totalItemsCount ?: 0
                    val column =
                        if (columns > 0) {
                            DetailChipColumns.columnFor(fromColumn, columns)
                        } else {
                            null
                        }
                    if (rail != null && column != null) {
                        runCatching { rail.scrollToItem(column) }
                        delay(RETURN_FOCUS_DELAY_MS)
                        railScrolled = true
                    }
                }
                // Asked only once the rail has chips to give: a null slot is a
                // question not yet answerable, not a "no" (see
                // [chipColumnReady]) - and the loop keeps asking across its
                // frames until the column lands or the budget runs out.
                if (chipColumnReady(rowKey) && focusChipColumn(rowKey, fromColumn)) {
                    return true
                }
            }
            delay(RETURN_FOCUS_DELAY_MS)
            attempts++
        }
        return false
    }

    // The card a drill-down off this page was opened from, read once as the
    // page composes; null on an ordinary open (see [DetailReturnFocus]).
    var returnTarget by remember { mutableStateOf<DetailReturnTarget?>(null) }
    LaunchedEffect(detailKey) {
        returnTarget = DetailReturnFocus.consume(detailKey)
    }

    // Set once a return has been honored, so the page's own auto-focus (the
    // resume episode) does not pull the focus back out of the rail the viewer
    // just returned to when a slow episode list lands a moment later.
    var restoredReturnFocus by remember { mutableStateOf(false) }
    var episodeTransitionState by remember {
        mutableStateOf(EpisodeTransitionState())
    }

    // Focus sink for season changes triggered from the episode cards
    // (Left/Right past a row edge, or OK on a chip). Swapping seasons
    // replaces the whole episodes row - and while episodes reload it is
    // swapped for a placeholder item - which disposes the focused card.
    // Compose's fallback search then throws the ring at the Play button
    // until the edge-restore effect below lands it on the target card:
    // the visible up-then-back jump. This ZERO-SIZE, always-composed node
    // (attached at the meta-content root, before any state swap) is ARMED
    // before the season change is applied and parked on one frame later, so
    // the focused card's disposal never leaves focus ownerless and the
    // fallback search never runs (see armSeasonSwapSink for why the park
    // cannot share the arm's frame). It is invisible, has zero bounds, and
    // takes part in no manual navigation - it is only focusable while it is
    // armed, and focus always leaves it within milliseconds, via the
    // edge-restore effect (key presses) or focusSeasonOrEpisode (chip
    // presses).
    val seasonSwapFocusSink = remember { FocusRequester() }
    var seasonSwapSinkArmed by remember { mutableStateOf(false) }

    /**
     * The row the last chain move was AIMED at (see [moveFocusVertical]), or
     * null before the viewer has pressed anything on this title.
     *
     * It exists for one reason: the two episode effects below (the rail's
     * auto-scroll and the per-card auto-focus) pull the focus and the scroll to
     * the resume episode whenever the episode list changes, and at the end of a
     * season reload that is a YANK - the viewer has already walked DOWN to the
     * people rail, the episodes land a second later, and the focus jumps back up
     * to a card they left (the field report of the page "snapping back"). So the
     * episode effects fire only while the viewer has not steered away: before
     * any chain move (null), or after a move that landed in the episode section
     * itself. A landing anywhere else - PEOPLE, KEYWORDS, the header - means the
     * press's own intent is where the focus belongs now, and a late episode
     * delivery must not override it.
     */
    var lastChainLandingRow by remember { mutableStateOf<DetailRow?>(null) }

    /** Whether the episode effects may still pull the focus and scroll. */
    fun episodeAutoFocusAllowed(): Boolean =
        DetailFocusChain.episodeSectionAutoFocusAllowed(lastChainLandingRow)

    val meta by viewModel.meta.collectAsStateWithLifecycle()
    val mdbListRatings by viewModel.mdbListRatings.collectAsStateWithLifecycle()
    val awards by viewModel.awards.collectAsStateWithLifecycle()
    val allReviews by viewModel.allReviews.collectAsStateWithLifecycle()
    val reviewSort by viewModel.reviewSort.collectAsStateWithLifecycle()
    val reviewVisibleLimit by viewModel.reviewVisibleLimit.collectAsStateWithLifecycle()
    val reviewTotalCount by viewModel.reviewTotalCount.collectAsStateWithLifecycle()
    val reviewFilteredCount by viewModel.reviewFilteredCount.collectAsStateWithLifecycle()
    val reviewListPublished by viewModel.reviewListPublished.collectAsStateWithLifecycle()
    val localeTick by com.kennyb1201.kbstream.data.settings.AppLanguage
        .localeArrivals.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshReviewLanguageFence()
    }
    LaunchedEffect(localeTick) {
        viewModel.refreshReviewLanguageFence()
    }
    val tmdbReviewLeg by viewModel.tmdbReviewLeg.collectAsStateWithLifecycle()
    val traktReviewLeg by viewModel.traktReviewLeg.collectAsStateWithLifecycle()
    val tmdbDetail by viewModel.tmdbDetail.collectAsStateWithLifecycle()
    val genreChips by viewModel.genreTags.collectAsStateWithLifecycle()
    // TVDB artwork (F4/F16) is read before the clearlogo ladder below.
    val tvdbArt by viewModel.tvdbArt.collectAsStateWithLifecycle()
    LaunchedEffect(type, id, activeTab, kidsCeiling) {
        DetailTabMemory.record(detailKey, activeTab)
        DetailPresenceTrace.noteTab(activeTab.name.lowercase())
        viewModel.noteDetailTab(activeTab.name.lowercase())
    }
    // Watch providers (spec 2026-12-16 / 2026-12-17): lazy, separate from
    // the Detail payload.
    val watchProviders by viewModel.watchProviders.collectAsStateWithLifecycle()

    // AnimeThemes' openings and endings for the Media row's fourth page (spec
    // 2026-11-13). One lookup per Detail open, gated on TMDB's Animation genre
    // and keyed on the MAL id the intro-skip chain already resolves, so this
    // costs a non-anime title nothing and an anime two cached calls at most.
    // Nothing waits for it: the row grows a Themes page when the answer lands.
    val animeThemes by viewModel.animeThemes.collectAsStateWithLifecycle()
    // The anime ID hub's answer for this title: the Themes page's ids AND the
    // header's AniList score / next-airing line (spec 2026-11-13, F3). Filled by
    // the same one lookup the themes make, so the header costs no extra request.
    val animeIdentity by viewModel.animeIdentity.collectAsStateWithLifecycle()
    LaunchedEffect(tmdbDetail?.id) { viewModel.loadAnimeThemes() }
    // The app's transient message channel, used where a press has nowhere to
    // go (a poster TMDB cannot resolve to an IMDb id): silence there reads as a
    // broken remote, not as a title with no destination.
    val feedback = rememberKBFeedback()
    // The trailer the button offers IS the trailer the button plays: one pick,
    // one rule. Movies almost always carry a video typed exactly "Trailer", so
    // this matters for series, which TMDB frequently files as a "Teaser".
    // Keyed on the videos, not the whole payload: an appended recommendations
    // page copies [TmdbDetail] (perf audit, detail #1), and keying these
    // derivations on the parent made every page allocation rebuild all of them.
    val trailerVideo = remember(tmdbDetail?.videos?.results) {
        TrailerPick.best(tmdbDetail?.videos?.results)
    }
    // TV only warms the trailer pipeline once its button has focus: opening a
    // Detail page is not a promise the viewer will press Trailer, and the PO
    // token + IMDb fallback are network work that used to run for every title
    // with any video attached (perf audit, detail #7). Phones have no focus to
    // wait for, so they keep the open-time warm.
    var trailerActionFocused by remember { mutableStateOf(false) }
    val trailerWarmDue =
        !com.kennyb1201.kbstream.FormFactor.isTv || trailerActionFocused
    // The title's IMDb id, for the IMDb trailer leg of every resolve on this
    // page: an add-on meta whose id already is one (Cinemeta). A TMDB-id page
    // has none here - that mapping is resolved by the launcher from tmdbDetail.
    val detailImdbId = com.kennyb1201.kbstream.data.imdb.ImdbTrailerData.imdbIdOf(meta?.id)
    // PO-token pre-warm: a title that HAS a trailer means the press is seconds to
    // minutes away, and the cold WebView is what a resolve pays its whole mint
    // budget for (see InnerTubeExtractor.prewarmPoTokens). Off the main thread
    // and never on the screen's path; a pre-warm that fails changes nothing.
    LaunchedEffect(trailerVideo?.key, trailerWarmDue) {
        if (!trailerWarmDue) return@LaunchedEffect
        trailerVideo?.key?.takeIf { it.isNotBlank() }?.let { key ->
            InnerTubeExtractor.prewarmPoTokens(key)
        }
    }
    // The IMDb pre-resolve, on the same rule: the title has a trailer button, so
    // the press is seconds to minutes away and the lookup (plus its title-page
    // fallback, ~8 s) belongs here rather than in front of a black screen.
    LaunchedEffect(trailerVideo?.key, detailImdbId, tmdbDetail?.id, trailerWarmDue) {
        if (!trailerWarmDue) return@LaunchedEffect
        // The button is drawn only when [trailerVideo] exists (see the hero
        // actions), so a title with no trailer has nothing to pre-resolve. This
        // used to run for every opened title that had an IMDb or TMDB id, which
        // is effectively every title - paying the lookup (and its ~8 s title
        // page fallback) for a button that was never going to appear.
        if (trailerVideo != null &&
            (detailImdbId != null || tmdbDetail?.id != null)
        ) {
            runCatchingCancellable {
                TrailerPlayerLauncher.prefetchImdbTrailer(
                    imdbId = detailImdbId,
                    tmdbId = tmdbDetail?.id,
                    // The route's own spelling: the mapping normalizes it
                    // ("tv", "anime" and "series" all reach TMDB's series).
                    type = type
                )
            }
        }
    }
    // TMDB's English clearlogo, or nothing. The add-on's own `logo` (fanart.tv
    // etc.) used to be the fallback, but it is a bare URL with no language on
    // it, so a localized catalog's wordmark could reach this header and the
    // pre-playback splash it feeds. With no English TMDB mark the header shows
    // its plain title instead.
    //
    // fanart is the step BELOW that (F4), never beside it: a title with a TMDB
    // wordmark never reaches this call, so no logo is ever re-ranked or swapped.
    // A title with neither keeps the plain title it draws today. Collections
    // answer nothing here by construction - fanart has no collection endpoint -
    // which is the same "backdrop and nothing else" they have now.
    var fanartLogoUrl by remember { mutableStateOf<String?>(null) }
    val fanartLogoContext = androidx.compose.ui.platform.LocalContext.current
    val tmdbLogoUrl = remember(tmdbDetail?.id, tmdbDetail?.images, localeTick) {
        tmdbImage(tmdbDetail?.bestLogoPath(), "w500")
    }
    LaunchedEffect(tmdbLogoUrl, tmdbDetail?.id, type, localeTick) {
        val artId = tmdbDetail?.id
        if (tmdbLogoUrl != null || artId == null) {
            if (tmdbLogoUrl != null) fanartLogoUrl = null
            return@LaunchedEffect
        }
        val isMovie =
            com.kennyb1201.kbstream.data.tmdb.TmdbRepository.normalizeMediaType(type) != "series"
        val fanartTwin = if (isMovie) {
            artId
        } else {
            runCatching {
                com.kennyb1201.kbstream.data.tmdb.TmdbRepository
                    .getInstance(fanartLogoContext)
                    .resolveTvdbId(artId, "series")
            }.getOrNull()
        }
        fanartLogoUrl = com.kennyb1201.kbstream.data.fanart.FanartArtRepository
            .getInstance(fanartLogoContext)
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
    val logoOverridePaths = rememberImageOverridePaths()
    val clearLogoUrl = imageOverrideLogoUrl(
        paths = logoOverridePaths,
        tmdbId = tmdbDetail?.id,
        fallbackUrl = tmdbLogoUrl ?: fanartLogoUrl ?: tvdbArt?.clearLogo?.takeIf { it.isNotBlank() }
    )
    // Hand the resolved logo up as soon as it exists.
    LaunchedEffect(clearLogoUrl) {
        clearLogoUrl?.takeIf { it.isNotBlank() }?.let(onClearLogoResolved)
    }
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val episodes by viewModel.episodes.collectAsStateWithLifecycle()
    // Air dates from a second metadata source (see AirDateCorrection). TMDB's
    // own dates are volunteer-edited and lag a currently-airing season, which
    // is what dimmed a live season's chip and badged its episodes UNAVAILABLE.
    val airDateCorrections by viewModel.airDateCorrections.collectAsStateWithLifecycle()
    val episodesLoading by viewModel.episodesLoading.collectAsStateWithLifecycle()
    // OMDb's per-episode scores, by season then episode (2026-12-06). The cards'
    // fallback where TMDB has no vote_average; empty until a season answers.
    val episodeRatings by viewModel.episodeRatings.collectAsStateWithLifecycle()
    // MyAnimeList's per-episode scores (anime only, from SeriesGraph). A second
    // plate on the card, not a fallback for the score above.
    val episodeMalRatings by viewModel.episodeMalRatings.collectAsStateWithLifecycle()
    val episodeError by viewModel.episodeError.collectAsStateWithLifecycle()
    val episodeListingState by viewModel.episodeListingState.collectAsStateWithLifecycle()
    val episodeRequestedSeason by viewModel.episodeRequestedSeason.collectAsStateWithLifecycle()
    val episodeLoadTrigger by viewModel.episodeLoadTrigger.collectAsStateWithLifecycle()
    val resumeInfo by viewModel.resumeInfo.collectAsStateWithLifecycle()
    // All in-progress rows for this title, keyed by episodeStreamId: lets
    // EVERY in-progress episode card show its own progress bar / time left,
    // not just the single most recent one in resumeInfo.
    val inProgressByStreamId by viewModel.inProgressByStreamId.collectAsStateWithLifecycle()
    val collection by viewModel.collection.collectAsStateWithLifecycle()
    // Round 2 C3: root scope holds only the State objects; the reads happen
    // inside the rails/menus that paint the badges, so a watched publish no
    // longer re-executes Detail's root (45 flows used to).
    val watchedKeysState = viewModel.watchedKeys.collectAsStateWithLifecycle()
    val partialWatchedKeysState = viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    // Titles this profile hid, so the rails on this screen drop them too.
    val hiddenTitleKeys = rememberHiddenTitleKeys()
    val resolvedPosterIdsState = viewModel.resolvedPosterIds.collectAsStateWithLifecycle()
    val completedEpisodeIdsState = viewModel.completedEpisodeIds.collectAsStateWithLifecycle()
    val watchedEpisodeKeys by viewModel.watchedEpisodeKeys.collectAsStateWithLifecycle()
    val simklWatchedEpisodes by viewModel.simklWatchedEpisodes.collectAsStateWithLifecycle()
    val simklSeriesWatched by viewModel.simklSeriesWatched.collectAsStateWithLifecycle()
    // Batch A: the history correction runs while the viewer has not interacted
    // and no remembered return/explicit intent exempts it. A stale cached SOME
    // is demoted by the live complete NONE answer, so this effect can correct
    // the tab again before any content landing or scroll fences it. Focus on
    // Play (HEADER) stays there; focus on the strip follows the selected pill.
    LaunchedEffect(
        detailKey,
        historyPresence,
        tabChosenByViewer,
        detailTabInteractionFence
    ) {
        val derived =
            DetailTabChain.historyCorrection(
                isSeries = isSeriesTitle,
                presence = historyPresence,
                entryKind = entryKind,
                rememberedTab = rememberedTab,
                explicitEpisodeIntent = explicitEpisodeIntent,
                fenced = tabChosenByViewer || detailTabInteractionFence
            ) ?: return@LaunchedEffect
        if (derived == activeTab) return@LaunchedEffect
        activeTab = derived
        DetailTrace.note(
            "detail tab history presence=${historyPresence.name} " +
                "entry=${entryKind.name} tab=${derived.name}"
        )
        // The pills are stable nodes, so a selection change never recreates the
        // focused one. If the viewer is standing on the strip, though, the
        // focus belongs on the pill that is now selected - never left on the
        // one the move just deselected.
        if (focusedRowNow == DetailRow.TABS) {
            runCatching { tabFocusRequesters[derived]?.requestFocus() }
        }
    }
    // The Simkl page for this title: the watched ticks this screen draws come
    // from the account's Simkl record, and Simkl's API rules ask for a link back
    // to that exact item wherever their data shows. See the season menu below.
    val simklPageUrl by viewModel.simklPageUrl.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val vmTargetEpisode by viewModel.targetEpisode.collectAsStateWithLifecycle()
    val vmLoadedSeason by viewModel.loadedSeason.collectAsStateWithLifecycle()
    val ratingsSeasonEpisodes by viewModel.ratingsSeasonEpisodes.collectAsStateWithLifecycle()
    val ratingsSeasonLoading by viewModel.ratingsSeasonLoading.collectAsStateWithLifecycle()
    val ratingsSeasonFailed by viewModel.ratingsSeasonFailed.collectAsStateWithLifecycle()
    val ratingsSeasonLoaded by viewModel.ratingsSeasonLoaded.collectAsStateWithLifecycle()
    val vmPlayButtonText by viewModel.playButtonText.collectAsStateWithLifecycle()
    val vmPlayButtonResumes by viewModel.playButtonResumes.collectAsStateWithLifecycle()
    // The alternate episode order (spec 2026-11-13): empty until TVDB confirms
    // the show HAS one, and then one chip per order the series lists.
    val episodeOrders by viewModel.episodeOrders.collectAsStateWithLifecycle()
    val episodeOrder by viewModel.episodeOrder.collectAsStateWithLifecycle()
    val episodeOrderBusy by viewModel.episodeOrderBusy.collectAsStateWithLifecycle()
    // TVDB gap-fill / artwork state (spec 2026-12-14, F2/F4).
    val tvdbSpecials by viewModel.tvdbSpecials.collectAsStateWithLifecycle()
    val tvdbAttribution by viewModel.tvdbAttribution.collectAsStateWithLifecycle()
    // F10/F14: TVDB season posters and score (spec 2026-12-14).
    val tvdbSeasonPosters by viewModel.tvdbSeasonPosters.collectAsStateWithLifecycle()
    val tvdbScore by viewModel.tvdbScore.collectAsStateWithLifecycle()
    val tvdbBingeLabel by viewModel.tvdbBingeLabel.collectAsStateWithLifecycle()
    // Read once here so the LazyColumn's builder observes the change.
    val tvdbBingeText = tvdbBingeLabel

    // The id this title's stream requests are named by: the IMDB id TMDB's own
    // record maps to, not the catalog id this screen was opened with (see
    // TmdbRepository.streamRootIdFor). Blank until that lookup answers, and the
    // route id stands in then - which is what every request used before this
    // existed, so nothing regresses when there is no TMDB record to ask about.
    val vmStreamRootId by viewModel.streamRootId.collectAsStateWithLifecycle()
    val streamRootId = vmStreamRootId.ifBlank { id }

    /**
     * Forgets the season swap in flight - and DISARMS the sink with it.
     *
     * This is the single place an edge is cleared (a season chip taking the
     * focus or a press on one, the edge-restore effect once it has landed), so
     * it is also where the sink has to lose its arming: an armed sink left
     * behind is a focusable zero-size node in the middle of the page, and the
     * default search is free to park the D-pad on it - a remote whose every
     * press then reads as doing nothing. Before this, only the edge-restore
     * effect disarmed, and it returns early whenever the swap it was waiting for
     * never arrives (a season whose episodes fail to load, a chip pressed
     * during the swap).
     */
    fun clearEpisodeTransitionState() {
        episodeTransitionState = EpisodeTransitionState()
        seasonSwapSinkArmed = false
    }

    val hasStreamAddons by viewModel.hasStreamAddons.collectAsStateWithLifecycle()

    val seasons = remember(tmdbDetail?.seasons, tvdbSpecials) {
        val base = tmdbDetail?.seasons.orEmpty()
            .map { it.seasonNumber }
            .distinct()
        // F2: TVDB specials presence - S0 appears when TVDB carries specials
        // and TMDB has no S0 row of its own.
        val withSpecials = if (tvdbSpecials && 0 !in base) base + 0 else base
        withSpecials.sortedWith(compareBy({ it == 0 }, { it }))
    }

    // The season poster row's resolver (spec 2026-11-15, the poster season
    // picker): the same fanart-then-TMDB lookup the single header poster ran,
    // now asked once per season, lazily, as each poster composes.
    val seasonPosterResolver = rememberSeasonPosterResolver(
        showId = tmdbDetail?.id,
        isSeries = normalizedType == "series"
    )

    // Seasons TMDB lists with a future air_date are announced but not yet
    // released (e.g. Silo S4). Keep their premiere dates so the UI can dim
    // those chips and explain why the episode list is empty instead of a
    // bare "No episodes found for this season."
    //
    // A season's own air_date can be STALE, though: one that is already
    // running sometimes still carries its original announced premiere.
    // American Horror Story: 13 shipped "2026-10-01" while the show's own
    // next_episode_to_air said "2026-09-25" - the date the Home Upcoming
    // rail showed, and the right one. So fold that show-level pointer in and
    // let the EARLIER date win: it can only make a season look more
    // released, never less.
    //
    // That pointer only helps when TMDB's two answers disagree. When they
    // agree and are BOTH stale, a second metadata source supplies the date
    // (see AirDateCorrection); its answer wins only when TMDB still claims a
    // date that has already passed.
    val today = remember { LocalDate.now() }
    val seasonPremiereDates =
        remember(tmdbDetail?.seasons, tmdbDetail?.nextEpisodeToAir, airDateCorrections) {
            detailSeasonPremiereDates(
                seasons = tmdbDetail?.seasons.orEmpty(),
                nextEpisode = tmdbDetail?.nextEpisodeToAir,
                airDateCorrections = airDateCorrections,
                today = today
            )
        }

    // The seasons where the season row and the show-level pointer disagree,
    // i.e. the season rows are the stale source. Per-episode dates for those
    // seasons cannot be trusted either, so an episode card keeps its date but
    // drops the UNAVAILABLE verdict (see [EpisodeCard]).
    val seasonsWithStaleDates =
        remember(tmdbDetail?.seasons, tmdbDetail?.nextEpisodeToAir) {
            detailStaleDateSeasons(
                seasons = tmdbDetail?.seasons.orEmpty(),
                nextEpisode = tmdbDetail?.nextEpisodeToAir
            )
        }

    fun seasonUnavailable(season: Int): Boolean =
        seasonPremiereDates[season]?.isAfter(today) == true

    // The people rail's items: writer, director, then the billed cast,
    // de-duplicated and capped. Memoized because the detail list builder below
    // runs on EVERY recomposition of a screen that recomposes constantly
    // (position ticks, badge updates, focus moves), while this list depends
    // only on the credits - so building it inline re-deduplicated and
    // re-allocated the whole rail for a value that had not changed.
    val peopleItems = remember(tmdbDetail?.credits) {
        detailPeopleItems(tmdbDetail?.credits)
    }

    /**
     * Whether this page has a PEOPLE rail at all, which is what renders it (see
     * the `peoplerow` item below) and what the chip handlers
     * above and below tell apart from a rail the scroll has disposed. Hoisted
     * out of the list builder so both read the same expression.
     */
    val hasPeopleRow = peopleItems.isNotEmpty()

    // The COLUMN each people item occupies, by its index in [peopleItems]: the
    // writer, the director and the cast number 0, 1, 2, ... down the rail, and
    // the separators between the groups take none. This is what the network and
    // production chips below step by, so "the chip directly above this one" is
    // the writer/actor directly above it rather than the card the rail was last
    // left on.
    val peopleColumns = remember(peopleItems) {
        var column = -1
        peopleItems.map { item ->
            if (item is PeopleRowItem.Person) {
                column += 1
                column
            } else {
                null
            }
        }
    }

    // Same reasoning: a filter over the collection's parts, recomputed on every
    // recomposition of the list builder for a value that only changes when the
    // collection or the detail payload does.
    val collectionParts = remember(collection, tmdbDetail?.id) {
        collection?.parts
            .orEmpty()
            .filter { it.id != tmdbDetail?.id }
            .distinctBy { it.id }
    }

    /**
     * The More Like This rail, minus hidden titles.
     *
     * Recomputed on every recomposition of the content when it is inlined into
     * the list builder. The three inputs below are the only things it reads, so
     * it is remembered on them the way [collectionParts] is.
     *
     * A hidden title stays out of this rail as well - otherwise the one rail
     * that is all about the title you just hid is the first place it comes
     * back.
     */
    // "More Like This" comes from its own flow (perf spec 2026-11-22, item 7a):
    // the trim and the taste blend publish there, so this rail changing no
    // longer means the whole detail changed. A detail served from a cache that
    // never ran the flow still draws its own list through the fallback.
    val recommendationsFlow by viewModel.recommendations.collectAsStateWithLifecycle()
    val recommendationSource = recommendationsFlow ?: tmdbDetail?.recommendations
    // The screensaver's fallback rung (spec 2026-11-30, screensaver rotation F5):
    // TMDB's /similar list, already through the rail's three filters in the
    // ViewModel. Hidden titles still apply here, the same filter the rail gets.
    val screensaverSimilarFlow by viewModel.screensaverSimilar.collectAsStateWithLifecycle()
    val screensaverSimilar =
        remember(screensaverSimilarFlow, hiddenTitleKeys, normalizedType) {
            detailScreensaverSimilar(
                items = screensaverSimilarFlow,
                hiddenTitleKeys = hiddenTitleKeys,
                normalizedType = normalizedType
            )
        }
    val recommendations =
        remember(recommendationSource, hiddenTitleKeys, normalizedType) {
            detailRecommendations(
                source = recommendationSource,
                hiddenTitleKeys = hiddenTitleKeys,
                normalizedType = normalizedType
            )
        }

    // ── The Media row: one row, three pages (see DetailMediaRow) ────────

    /**
     * The videos, extra backdrops and posters the row draws, straight off the
     * detail payload.
     *
     * All three are already in hand: `videos` and `images` are two of the parts
     * this screen's single `append_to_response` asks TMDB for, so the full list
     * of any of them costs no extra call - the header's trailer button picks its
     * one entry out of the first (see [TrailerPick.best]), the hero draws one
     * entry of the second, and this is the first surface to show the rest of
     * them.
     */
    val mediaVideos = remember(tmdbDetail?.videos?.results) {
        tmdbDetail?.videos?.results.orEmpty()
    }
    // fanart.tv's own art for this title (spec 2026-11-15, fanart in the Media
    // rail F1/F2). The bundle is the one the clearlogo and season-poster
    // surfaces already fetch - one title, one fanart call however many surfaces
    // want its art - so the rail costs no extra request and never triggers a
    // sweep of its own.
    //
    // Nothing waits on it: the pages below are TMDB's exactly as they were, and
    // the fanart entries append when (and only when) the bundle answers. No key,
    // offline, a proven miss, a failure - all four leave the rail as today's
    // TMDB-only rail.
    var fanartMediaArt by remember(type, id) {
        mutableStateOf<com.kennyb1201.kbstream.data.fanart.FanartArt?>(null)
    }
    val mediaArtContext = androidx.compose.ui.platform.LocalContext.current
    val mediaResources = androidx.compose.ui.platform.LocalResources.current
    LaunchedEffect(tmdbDetail?.id, normalizedType) {
        val artId = tmdbDetail?.id ?: return@LaunchedEffect
        val isMovie = normalizedType == "movie"
        // fanart's id spaces: a movie by its TMDB id, a show by its TVDB id -
        // the same twin the clearlogo fallback resolves, through the same call.
        val fanartTwin = if (isMovie) {
            artId
        } else {
            runCatching {
                com.kennyb1201.kbstream.data.tmdb.TmdbRepository
                    .getInstance(mediaArtContext)
                    .resolveTvdbId(artId, "series")
            }.getOrNull()
        }
        fanartMediaArt = com.kennyb1201.kbstream.data.fanart.FanartArtRepository
            .getInstance(mediaArtContext)
            .art(
                kind = if (isMovie) {
                    com.kennyb1201.kbstream.data.fanart.FanartKind.Movie
                } else {
                    com.kennyb1201.kbstream.data.fanart.FanartKind.Tv
                },
                id = fanartTwin
            )
    }
    // The merged pages (F1/F3): TMDB's images in TMDB's order, then fanart's.
    // The tab strip counts THESE, so a title with no TMDB backdrops but fanart
    // backgrounds now offers the page, and a page with nothing from either
    // source still is not offered.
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

    /**
     * The row's pages, in the order its strip shows them, and the page the
     * viewer is on.
     *
     * A page with nothing on it is not offered at all (see
     * [DetailMediaRow.tabs]), which is also what keeps the strip's DOWN always
     * landing on a card: the row is only painted when one of the three lists is
     * non-empty, and each tab then has content under it.
     */
    // The themes page draws the title's own backdrop - AnimeThemes serves no
    // still for a theme - at the same size the Backdrops page draws its cards.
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
    // Remembered for the LIFE of the title, not keyed on the tab list: the list
    // instance is rebuilt whenever the detail payload re-emits (a rating or
    // runtime landing, a TMDB cache refresh), and keying the state on it snapped
    // the viewer back to the first tab mid-browse. The `getOrNull` clamp below
    // already handles a list that shrank.
    //
    // Keyed on (type, id) because this composable is one unkeyed slot that a
    // drill-down (More Like This, a collection part) reuses for a different
    // title: unkeyed, title A's tab carried onto title B's page and B opened on
    // Posters when the viewer had left A on Posters. The phone fixed this exact
    // leak by keying its tab on the title; this is the same rule.
    var mediaTabIndex by remember(type, id) { mutableIntStateOf(0) }
    val mediaTab = mediaTabs.getOrNull(mediaTabIndex) ?: mediaTabs.firstOrNull()

    // The active page's cards, projected once per payload rather than per
    // recomposition of a screen that recomposes constantly (position ticks,
    // badge updates, focus moves): which URL a card shows, what its badge says,
    // what shape it draws and which video it plays are [DetailMediaRow]'s rules.
    val mediaCards = remember(
        mediaTab, mediaVideos, mediaBackdrops, mediaPosters, animeThemes, mediaThemeArt,
        mediaBanners, mediaThumbs, mediaClearart, mediaCharacterArt, mediaDiscArt
    ) {
        when (mediaTab) {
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

    // The tab strip is ONE focus node (see mediaStripFocus): the tabs are the
    // strip's own pages, not one node each to be walked between, so a
    // LEFT/RIGHT press can never leave the row sideways.
    val mediaStripFocusRequester = remember { FocusRequester() }
    val ratingsGridFocusRequester = remember { FocusRequester() }

    // The horizontal position the viewer last held in the Media row, as a CARD
    // column. It is written as the cards take focus (walking them with
    // LEFT/RIGHT) and when a press from the row ABOVE hands over to the strip,
    // because to a viewer those are one thing - where they are in the Media
    // section - and both directions read it: DOWN back into the cards returns to
    // the card they were on (see [focusFirstMediaCard]) and UP out of the strip
    // keeps that column in the More Like This rail above (see [mediaStripFocus]).
    var lastMediaCardColumn by remember { mutableIntStateOf(0) }

    // The backdrop a press opened fullscreen, or null (see BackdropOverlay).
    var selectedBackdrop by remember { mutableStateOf<String?>(null) }
    var selectedBackdropTransparent by remember { mutableStateOf(false) }

    // The Media card that raised that fullscreen still, for the same hand-back
    // as the review overlay above - this is the page's only destination-less
    // zoom, so closing it is the only way back to the row that opened it.
    var lastBackdropCardFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    fun dismissBackdropOverlay() {
        selectedBackdrop = null
        handFocusBack("backdrop overlay", lastBackdropCardFocusRequester)
    }


    /**
     * The image choices the viewer has made, and the TMDB id they are filed
     * under for this title.
     *
     * Read once here and handed to every place that needs it, so the hero and
     * the long-press menu below cannot disagree about which title's choices
     * they are looking at: the route id is the app's own spelling (a
     * "tmdb:603" route, a bare number), while the choices are always written
     * under the NUMBER (see [ImageOverrides.tmdbIdOf]).
     */
    val overridePaths = rememberImageOverridePaths()
    val overrideTmdbId = tmdbDetail?.id ?: ImageOverrides.tmdbIdOf(id)

    // The Media card a long press opened the image menu on, or null (see
    // ImageOverrideMenu). One menu for the row: the card it was opened on is
    // what it writes (see DetailMediaRow.overrideRows for which rows it gets).
    var mediaImageMenu by remember { mutableStateOf<MediaCardItem?>(null) }

    // The Media card that long press was on, for the hand-back. The menu draws
    // in its OWN focus group (see PosterContextMenu), so it takes focus with it
    // and clearing the flag alone dropped the viewer at the top of the page -
    // the one menu on this screen that did not put focus back (the studio chip,
    // review, poster, season, episode and play-button menus all do, each
    // through its own requester).
    var mediaImageMenuCardFocusRequester by remember {
        mutableStateOf<FocusRequester?>(
            null
        )
    }

    fun dismissMediaImageMenu() {
        mediaImageMenu = null
        handFocusBack("media image menu", mediaImageMenuCardFocusRequester)
    }

    val premiereDateFormatter = remember {
        DateFormats.longDate()
    }

    val movieDetailsFocusRequester = remember { FocusRequester() }
    val playButtonFocusRequester = remember { FocusRequester() }
    // The action row's Library toggle, so its long-press menu hands focus back
    // to the button that raised it - the same return the Play button's menu
    // makes.
    val libraryButtonFocusRequester = remember { FocusRequester() }

    /**
     * The last resort of a vertical chip press whose target rail does not exist
     * at all - the other half of [revealAndFocusChipColumn], which covers the
     * rail that does exist but has been disposed. The list goes back to its
     * top and the focus goes to the page's own controls, in this order: the
     * PLAY button, which lives in the fixed header ABOVE the list and is the
     * row an UP press out of the genre chips names (see the chips' own
     * handler), then the people rail's requester, which is what the movie path
     * uses to jump into that rail.
     *
     * The order is the whole of the fix for the reported UP trap. The people
     * rail is an item INSIDE the list, below the header, so a landing there is
     * the press's own direction reversed: UP on a genre chip scrolled the page
     * to its top and then dropped the focus into the actors rail, whose own UP
     * hands it straight back to the chips - a loop with the header, the PLAY
     * button and the top bar all unreachable. Requesting that rail's focus
     * without this scroll - and with no node behind it when there is no rail -
     * is the only thing that could throw, and a request that threw left the
     * viewer trapped on the chip they pressed, which is why the header control
     * goes first and the rail is kept only as the last resort.
     *
     * Consumes the press by construction: the launched block owns the move, so
     * every caller answers true rather than letting the default search - and the
     * rail's restorer - move the focus a second time.
     *
     * Answers whether the focus landed. The chain's last arm is the one caller
     * that needs to know: a header with nothing left to hand the focus to is the
     * only way this can answer false.
     *
     * Each ask reports its own answer, for the reason [focusChipColumn] spells
     * out: the people rail's requester is unattached whenever that rail is below
     * the fold, and "the call did not throw" read that as a landing on the first
     * pass - so the loop exited before the page had composed what it was waiting
     * for. The return value is what makes the retry real, and what keeps a
     * request that took nothing from being counted as the landing.
     */
    suspend fun focusTopOfPage(caller: String = "unspecified"): Boolean {
        runCatching { detailListState.scrollToItem(0) }
        var attempts = 0
        while (attempts < RETURN_FOCUS_STEPS) {
            // Header control first, the in-list people rail only if the header
            // cannot take it: the header is the row UP points at, and it is
            // composed whatever the list has scrolled away (see the trap note
            // above).
            val landed =
                runCatching { playButtonFocusRequester.requestFocus() }.getOrDefault(false) ||
                    runCatching { movieDetailsFocusRequester.requestFocus() }.getOrDefault(false)
            if (landed) {
                DetailTrace.note("detail top focus caller=$caller landed=true")
                return true
            }
            delay(RETURN_FOCUS_DELAY_MS)
            attempts += 1
        }
        // F2a: the arm returns false with nothing said, and that silence is what
        // made the original trap hard to see - a press that asked for the
        // header and got nothing looks identical to one nobody asked for. This
        // is development evidence (logcat), not field diagnosis: the behaviour
        // is the callers' fall-through, which now runs on this false.
        Log.w(
            TAG,
            "focusTopOfPage: PLAY and details would not take the focus after " +
                "$RETURN_FOCUS_STEPS attempts"
        )
        // E2: the same exhaustion in the ring, because the log is exactly what a
        // TV cannot show. This is the line the next field paste needs: it names
        // the failed landing the move line then reports as via=geometry.
        DetailTrace.note(
            "detail top landing failed after $attempts attempts caller=$caller"
        )
        return false
    }

    /**
     * Puts the focus on the overview's "View more" toggle.
     *
     * Answers false when this page has no toggle (the overview fits its four
     * lines), so a caller can fall back to its own landing - and false when the
     * toggle exists but will not take the focus, which is a real miss rather
     * than an assumed success (see [focusChipColumn] for why the request's own
     * report is the only answer worth trusting).
     *
     * The toggle is the first item of the Details tab now (2026-11-22), so a
     * scroll can have disposed it. [OVERVIEW_ROW_KEY] is revealed before the
     * focus is asked for, exactly like the card rails, and the request is held
     * back until the row is composed again.
     */
    suspend fun focusOverviewToggle(): Boolean {
        if (!overviewToggleAvailable) return false
        val hint = detailListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == OVERVIEW_ROW_KEY }?.index
            ?: 0
        detailListState.revealRail(OVERVIEW_ROW_KEY, hint)
        var attempts = 0
        while (attempts < RETURN_FOCUS_STEPS) {
            val composed = detailListState.layoutInfo.visibleItemsInfo
                .any { it.key == OVERVIEW_ROW_KEY }
            if (
                composed &&
                runCatching { overviewToggleRequester.requestFocus() }.getOrDefault(false)
            ) {
                return true
            }
            delay(RETURN_FOCUS_DELAY_MS)
            attempts++
        }
        Log.w(TAG, "the overview toggle exists but would not take the focus")
        DetailTrace.note("detail overview toggle landing failed after $attempts attempts")
        return false
    }

    /**
     * An abandoned hand-back's landing: the page's own, not the framework's.
     *
     * [deliverDetailHandBack] gives a target [DETAIL_HAND_BACK_FRAMES] frames.
     * When it runs out, the card that raised the menu or overlay never came
     * back, and the focus is by definition nowhere the page asked for - which
     * the framework answers by restarting at the top of the screen, exactly the
     * "lost my place" the driver exists to prevent. So the page lands the focus
     * where such a restart would have: its own controls, through
     * [focusTopOfPage]. Logged, because an abandoned hand-back means one
     * surface's return is broken and the log is where that has to be visible.
     */
    LaunchedEffect(handFocusBack.abandoned) {
        val label = handFocusBack.abandoned ?: return@LaunchedEffect
        Log.w(TAG, "hand-back abandoned ($label): landing on the page's controls")
        focusTopOfPage("hand-back")
        handFocusBack.clearedAbandoned()
    }

    val effectiveSeason = remember(
        type,
        selectedSeason,
        seasons,
        initialTarget?.season,
        resumeInfo?.season,
        vmLoadedSeason,
        isLoading
    ) {
        if (normalizedType != "series") {
            null
        } else {
            selectedSeason?.takeIf { it in seasons }
                ?: initialTarget?.season?.takeIf { it in seasons }
                ?: resumeInfo?.season?.takeIf { it in seasons }
                ?: vmLoadedSeason?.takeIf { it in seasons }
                ?: seasons.firstOrNull { !seasonUnavailable(it) }.takeIf { !isLoading }
        }
    }

    // A4: the list may paint ONLY under the season it actually belongs to.
    // While a new season loads, the previous season's rows stay in the
    // ViewModel (no blank flash) but are not rendered under the pinned season.
    val seasonEpisodes = remember(episodes, vmLoadedSeason, effectiveSeason) {
        if (effectiveSeason != null && vmLoadedSeason == effectiveSeason) {
            episodes
        } else {
            emptyList()
        }
    }

    /**
     * The same season, readable from a coroutine that outlives the composition
     * that started it.
     *
     * `effectiveSeason` above is a remembered VALUE: a focus move that waits for
     * the season listing would keep seeing the null it started with. This is the
     * one handle that answers "which season is on screen NOW", and it is what
     * [focusSeasonOrEpisode] reads while it waits for the section to arrive.
     */
    val currentSeason = rememberUpdatedState(effectiveSeason)

    /**
     * The loaded season's AIRED episode count - the total every episode line on
     * this screen and every episode total this screen hands the player (and so
     * every row it writes to history) is built from.
     *
     * Kept as one value rather than calling [airedEpisodeCount] at each use so
     * the count on screen and the count stored for the same season cannot drift
     * apart; see [airedEpisodeCount] for why the list's size is not it.
     *
     * Declared here, after [effectiveSeason], because that is the first point
     * the season being shown is known: `seasons.firstOrNull { !seasonUnavailable
     * (it) }` above is what picks it when the caller names no season.
     */
    val airedEpisodesInSeason = remember(
        seasonEpisodes,
        effectiveSeason,
        seasonsWithStaleDates,
        today
    ) {
        airedEpisodeCount(
            episodes = seasonEpisodes,
            airDatesTrusted =
                effectiveSeason == null || effectiveSeason !in seasonsWithStaleDates,
            today = today
        )
    }

    // The "EPISODES" heading is gone (spec 2026-11-15, the poster season
    // picker): each season names itself under its own poster now, so a heading
    // that repeated the selected season's name above the row would be a second
    // copy of the caption the viewer is looking at.

    // Bumped by the error card's retry. Both load effects key on this next to
    // their own inputs, because re-running them is what re-opening the screen
    // does: a retry then cannot leave the page in a state a fresh open would
    // not have produced (the season's episode list included).
    var detailRetryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(
        type,
        id,
        initialTarget?.season,
        initialTarget?.episode,
        detailRetryTick,
        localeTick
    ) {
        selectedSeason = initialTarget?.season
        ratingsJumpEpisode = null
        userManuallyChangedSeason = false
        seasonFocusRequesters.clear()
        episodeFocusRequesters.clear()
        // The chip-column slots go with them: a drill-down ("More Like This")
        // reuses this composition for a new type/id, and a slot filed from the
        // previous title's rail would otherwise be aimed at by a press on this
        // one until the new rail happens to overwrite it (see
        // registerChipColumn, and the ask-time clamp in focusChipColumn that
        // makes the leftover harmless either way).
        chipColumnRequesters.clear()
        // And the landing record: a title's own first load has not been steered
        // anywhere, so the episode effects below are allowed to place the focus
        // again (see lastChainLandingRow).
        lastChainLandingRow = null
        // A drill-down ("More Like This") reuses this composition with a new
        // type/id, so the previous title's drill-down-return latch has to go
        // with the rest of its state: left set, it would suppress the play
        // button's default focus on a title that was never returned to.
        restoredReturnFocus = false
        viewModel.load(
            type = type,
            id = id,
            initialSeason = initialTarget?.season,
            initialMeta = Meta(
                id = id,
                type = type,
                // Never the raw id: a target that could not name itself is
                // the zombie-card case, and [UNKNOWN_SHOW_NAME] is this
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

    // The season-focus dwell (dig four §2a). Keyed on the REQUESTED season, so
    // each focus move restarts it and only the one the viewer stops on applies;
    // a tap, a chip or any other explicit selection wins because this re-checks
    // `selectedSeason` after the wait.
    LaunchedEffect(pendingSeasonFocus) {
        val next = pendingSeasonFocus ?: return@LaunchedEffect
        if (selectedSeason == next) {
            // A5: same-season focus retries a failed/empty listing (the owner
            // dedupes an in-flight or already-answered one) and clears dwell.
            pendingSeasonFocus = null
            viewModel.loadEpisodesForSeason(next)
            return@LaunchedEffect
        }
        delay(SEASON_FOCUS_DWELL_MS)
        if (selectedSeason != next) {
            userManuallyChangedSeason = true
            clearEpisodeTransitionState()
            selectedSeason = next
        }
        viewModel.loadEpisodesForSeason(next)
        pendingSeasonFocus = null
    }

    // A2/A5: detail arrival, Episodes-tab entry and season changes all report
    // the same intent to the ViewModel. The owner (not this screen's gate)
    // decides whether a request is needed, deduped, stale or still waiting on
    // the detail; a pending request is never turned into an error here.
    LaunchedEffect(
        type,
        id,
        tmdbDetail?.id,
        effectiveSeason,
        activeTab,
        detailRetryTick
    ) {
        if (normalizedType == "series" && effectiveSeason != null) {
            viewModel.loadEpisodesForSeason(effectiveSeason)
        }
    }

    // C1: one paste line naming the episode shape, requested season, trigger,
    // loaded season and the season currently on screen.
    LaunchedEffect(
        type,
        id,
        effectiveSeason,
        vmLoadedSeason,
        episodeListingState,
        episodeRequestedSeason,
        episodeLoadTrigger,
        episodeError,
        episodes.size,
        activeTab
    ) {
        if (normalizedType == "series") {
            DetailTrace.note(
                episodeListingDiagnosticLine(
                    state = episodeListingState,
                    season = episodeRequestedSeason ?: effectiveSeason,
                    trigger = episodeLoadTrigger,
                    loadedSeason = vmLoadedSeason,
                    effectiveSeason = effectiveSeason,
                    count = seasonEpisodes.size
                )
            )
        }
    }

    val resumeSeason = resumeInfo?.season
    val resumeEpisode = resumeInfo?.episode
    val resumeStreamId = resumeInfo?.episodeStreamId

    val hasSeriesResume =
        normalizedType == "series" &&
            (resumeInfo?.positionMs ?: 0L) > 0L &&
            resumeSeason != null &&
            resumeEpisode != null

    val simklSeasonEpisodes = remember(
        type,
        effectiveSeason,
        simklWatchedEpisodes
    ) {
        if (normalizedType != "series" || effectiveSeason == null) {
            emptySet<Int>()
        } else {
            simklWatchedEpisodes
                .filter { (season, _) -> season == effectiveSeason }
                .map { (_, episode) -> episode }
                .toSet()
        }
    }

    val locallyWatchedSeasonEpisodes = remember(
        type,
        id,
        effectiveSeason,
        watchedEpisodeKeys
    ) {
        if (normalizedType != "series" || effectiveSeason == null) {
            emptySet<Int>()
        } else {
            watchedEpisodeKeys.mapNotNull { key ->
                val parts = key.split(":")
                if (parts.size < 3) return@mapNotNull null

                val keyId = parts.dropLast(2).joinToString(":")
                val season = parts[parts.size - 2].toIntOrNull()
                val episode = parts[parts.size - 1].toIntOrNull()

                if (
                    keyId == id &&
                    season == effectiveSeason &&
                    episode != null
                ) {
                    episode
                } else {
                    null
                }
            }.toSet()
        }
    }

    val watchedEpisodesForSeason = remember(
        simklSeasonEpisodes,
        locallyWatchedSeasonEpisodes
    ) {
        if (simklSeasonEpisodes.isNotEmpty()) {
            simklSeasonEpisodes
        } else {
            locallyWatchedSeasonEpisodes
        }
    }

    // Episode numbers per season, used by the season-chip long-press menu to
    // decide watched state and to mark/unmark the whole season. The loaded
    // season uses the resolved episode list; other seasons fall back to the
    // TMDB episode_count (null when unknown).
    val seasonEpisodeNumbersFor = remember(
        tmdbDetail,
        episodes,
        effectiveSeason,
        seasonsWithStaleDates
    ) {
        fun numbersFor(seasonNum: Int): List<Int>? {
            val summary = tmdbDetail?.seasons
                ?.firstOrNull {
                    it.seasonNumber == seasonNum
                }
            // One rule for both screens and the ViewModel (see
            // [DetailSeasonEpisodes]): a season mark/unmark must not sweep up
            // UNAIRED episodes - not on the loaded season (whose listing
            // includes next week's card), and not on an unloaded one (whose
            // only number used to be the scheduled episode count).
            return DetailSeasonEpisodes.numbers(
                season = seasonNum,
                loadedSeason = effectiveSeason,
                episodes = episodes,
                episodeCount = summary?.episodeCount,
                seasonAirDate = summary?.airDate,
                nextEpisodeToAir = tmdbDetail?.nextEpisodeToAir,
                airDatesTrusted = seasonNum !in seasonsWithStaleDates,
                // A finished show may mark a season nobody has opened; a show
                // still airing may not (spec 2026-11-23, F3).
                finished = DetailSeasonEpisodes.isFinished(
                    status = tmdbDetail?.status,
                    lastEpisodeAirDate = tmdbDetail?.lastEpisodeToAir?.airDate
                )
            )
        }

        ::numbersFor
    }

    // Whole-series long-press action: every season's episode numbers in one
    // map, so a show with a lot of seasons can be marked watched or unwatched
    // in a single shot instead of season by season.
    val wholeSeriesEpisodeNumbers = remember(
        seasons,
        tmdbDetail,
        episodes,
        effectiveSeason
    ) {
        seasons.mapNotNull { seasonNum ->
            seasonEpisodeNumbersFor(seasonNum)
                ?.takeIf { it.isNotEmpty() }
                ?.let { numbers ->
                    seasonNum to numbers
                }
        }
    }

    // True when every known episode of the show is already watched, so the
    // whole-series action knows which way to toggle.
    val wholeSeriesWatched = remember(
        wholeSeriesEpisodeNumbers,
        watchedEpisodeKeys,
        simklWatchedEpisodes,
        id
    ) {
        wholeSeriesEpisodeNumbers.isNotEmpty() &&
            wholeSeriesEpisodeNumbers.all { (season, numbers) ->
                val watchedSet =
                    WatchedEpisodeState
                        .effectiveWatchedEpisodesForSeason(
                            parentId = id,
                            season = season,
                            simklWatchedEpisodes =
                                simklWatchedEpisodes,
                            watchedEpisodeKeys =
                                watchedEpisodeKeys
                        )

                numbers.all { it in watchedSet }
            }
    }

    val resolvedTargetEpisode = remember(
        type,
        episodes,
        initialTarget?.season,
        initialTarget?.episode,
        initialTarget?.streamId,
        effectiveSeason,
        vmTargetEpisode,
        ratingsJumpEpisode
    ) {
        if (normalizedType != "series") {
            null
        } else if (
            initialTarget?.season == effectiveSeason &&
            initialTarget?.episode != null
        ) {
            episodes.firstOrNull { episode ->
                if (!initialTarget?.streamId.isNullOrBlank() &&
                    episode.streamId == initialTarget?.streamId
                ) {
                    true
                } else {
                    episode.episodeNumber == initialTarget?.episode
                }
            } ?: episodes.firstOrNull {
                it.episodeNumber == initialTarget?.episode
            } ?: episodes.firstOrNull()
        } else {
            val jump = ratingsJumpEpisode
                ?.takeIf { it.first == effectiveSeason }
                ?.let { (_, episode) ->
                    episodes.firstOrNull { it.episodeNumber == episode }
                }
            jump ?: vmTargetEpisode?.takeIf { ep ->
                episodes.any { it.streamId == ep.streamId }
            } ?: episodes.firstOrNull()
        }
    }

    val targetEpisodeNumber = remember(
        type,
        resolvedTargetEpisode
    ) {
        if (normalizedType != "series") {
            null
        } else {
            resolvedTargetEpisode?.episodeNumber
        }
    }

    val targetEpisodeIndex = remember(
        episodes,
        resolvedTargetEpisode?.streamId,
        targetEpisodeNumber
    ) {
        when {
            resolvedTargetEpisode?.streamId != null ->
                episodes.indexOfFirst {
                    it.streamId == resolvedTargetEpisode.streamId
                }

            targetEpisodeNumber != null ->
                episodes.indexOfFirst {
                    it.episodeNumber == targetEpisodeNumber
                }

            else -> -1
        }
    }

    // Warm the loaded season's episode stills (dig four §2a): Detail's only
    // lookahead was the trailer's, so the episode row's 24 stills were each a
    // first-sight disk decode. Fires when the listing lands, not per focus step.
    LaunchedEffect(episodes) {
        viewModel.warmEpisodeStills(
            episodes.mapNotNull { episode -> episode.thumbnail },
            centerIndex = targetEpisodeIndex
        )
    }

    LaunchedEffect(
        type,
        effectiveSeason,
        episodesLoading,
        targetEpisodeIndex,
        userManuallyChangedSeason
    ) {
        if (
            // Only while the viewer has not steered away from the episode
            // section: this effect re-runs on every episodes load, and a rail
            // dragged back to the resume episode after the D-pad had already
            // left it is the reported scroll yank (see lastChainLandingRow).
            // A pending mark return owns the scroll until republication settles.
            !markReturnSteeringSuppressed() &&
            episodeAutoFocusAllowed() &&
            normalizedType == "series" &&
            effectiveSeason != null &&
            !episodesLoading &&
            targetEpisodeIndex >= 0 &&
            !userManuallyChangedSeason
        ) {
            episodesRowState.scrollToItem(targetEpisodeIndex)
        }
    }

    // F2: a MANUAL season change re-opens the episode row at its target.
    //
    // The row's scroll position is not recreated when the season changes - one
    // shared [episodesRowState], and while its items are re-keyed per season the
    // OFFSET survives - so a viewer who changed seasons from the chips kept the
    // old season's position. The new season's target card was then off screen
    // and uncomposed, its requester had never been filed, and the chip's DOWN had
    // nothing to land on (see [focusEpisodeCard], which now also scrolls the row
    // itself - this effect is the source-side half, so the row is already open at
    // the target before the press arrives).
    //
    // SCROLL ONLY, deliberately: focus stays on the chip the viewer is on. The
    // swap path (edge LEFT/RIGHT -> [armSeasonSwapSink] and its landing effect)
    // is the only path that moves focus across a season change. And the
    // `!userManuallyChangedSeason` gate on the auto-scroll effect ABOVE stays
    // where it is - that effect exists to pull a fresh page to the resume
    // episode, and its gate is the scroll-yank fix (a late episode delivery
    // dragging the rail back after the D-pad had already left it). This one runs
    // only for a change the viewer made from the chips, which is why it needs no
    // such gate.
    LaunchedEffect(
        type,
        effectiveSeason,
        episodesLoading,
        episodes,
        targetEpisodeIndex,
        userManuallyChangedSeason
    ) {
        if (
            normalizedType == "series" &&
            effectiveSeason != null &&
            !markReturnSteeringSuppressed() &&
            userManuallyChangedSeason &&
            !episodesLoading &&
            episodes.isNotEmpty() &&
            targetEpisodeIndex >= 0
        ) {
            episodesRowState.scrollToItem(targetEpisodeIndex)
        }
    }

    /** Index of [season] in the chip row, or -1 when the row has no such chip. */
    fun seasonChipIndex(season: Int?): Int = seasons.indexOf(season)

    /**
     * Whether the season chip at [index] is inside the row's visible window.
     * The row is lazy, so a chip that has not been laid out has no
     * FocusRequester attached yet: focusing it needs a scroll first, and a
     * scroll that is not needed must be skipped or the row jumps.
     */
    fun seasonChipIsLaidOut(index: Int): Boolean =
        index >= 0 &&
            seasonRowState.layoutInfo.visibleItemsInfo.any { it.index == index }

    /**
     * Scrolls the chip row until the chip at [index] is really on screen.
     *
     * Retried rather than fired once, because the row is a lazy row inside
     * the detail list: until it has measured, "scroll there" is a request
     * with nothing to apply to yet, and a single fire-and-forget call is
     * exactly how a viewer resuming season 13 of a 13-season show ended up
     * with a chip row still showing seasons 1-10. An already-visible chip
     * returns on the first pass, so a scroll that is not needed never
     * happens - which matters, because every D-pad step through the chips
     * moves the selection and would otherwise drag the row backwards.
     */
    suspend fun bringSeasonChipIntoView(index: Int) {
        if (index < 0) {
            return
        }

        repeat(25) {
            if (seasonChipIsLaidOut(index)) {
                return
            }
            // Wrapped because a row that has not attached yet has nothing to
            // apply the position to, which is exactly the case the retry is
            // here for.
            runCatching {
                seasonRowState.scrollToItem(index)
            }
            delay(40L)
        }
    }

    /**
     * Puts focus on one season chip, scrolling it in first and retrying until
     * the chip actually takes the focus.
     *
     * Both halves are needed:
     *
     *  - the scroll, because a lazy row only composes the chips it shows, so
     *    a chip that is off screen has no FocusRequester attached and
     *    requestFocus() silently no-ops; and
     *  - the retry, because the request can land in the same frame the chip
     *    is being composed - the first attempt is the one that races the
     *    layout it just asked for.
     *
     * Without this, UP from the episode rail fell through to the default
     * focus search, which picked whichever chip happened to sit above the
     * rail (season 2) and - since focusing a chip also SELECTS it (see
     * onSeasonFocused) - threw the viewer out of the season they were in.
     *
     * Answers whether the focus landed. The episode card's UP is consumed on
     * the answer: a press eaten by a chip that never took the focus is an UP
     * that visibly did nothing, so the card falls back to the chain's own UP
     * when this says no.
     *
     * THE VERTICAL REVEAL, and the reported skip (Kenny, 2026-11-10): UP from an
     * episode card often landed nowhere near the chips. The chip row is its own
     * item in the vertical list (`seasonrow`, composed separately from the
     * episode cards), so once the scroll has taken that item out of composition
     * every requester filed for it is detached - the horizontal scroll below
     * cannot resurrect it, and each of the ten retries fails against a node that
     * no longer exists. The handler then fell back to the chain's own UP, whose
     * next row above EPISODES is KEYWORDS, so the chips were skipped entirely.
     * That is why it read as intermittent: it worked while the season row
     * happened to still be composed.
     *
     * So the row is brought back into composition FIRST, exactly as
     * [revealAndFocusEpisodes] does for the section - the same
     * [revealRail] helper, with the episode card's own item as the scroll hint
     * (the card it was pressed from is focused, so its item is on screen), then
     * the horizontal scroll, then the retries. The reveal belongs here rather
     * than in the key handler because this is the one place that knows what "the
     * chip" means: its index, the row's state and its requester. A reveal in
     * the handler would duplicate that knowledge and rot the next time the
     * section changes shape.
     */
    // Mark return release (episode mark/unmark focus-return fix). Every
    // watched/resume/episode emission restarts this quiet window; when no
    // further emission arrives for DETAIL_MARK_SETTLE_QUIET_MS (or the named
    // timeout wins), suppression drops and the pinned identity is delivered.
    LaunchedEffect(
        markReturnPending,
        watchedEpisodesForSeason,
        watchedEpisodeKeys,
        simklWatchedEpisodes,
        resumeInfo,
        inProgressByStreamId,
        episodes,
        episodesLoading,
        vmTargetEpisode
    ) {
        val pending = markReturnPending ?: return@LaunchedEffect
        val elapsed = System.currentTimeMillis() - pending.startedAtMs
        val remaining = (DETAIL_MARK_RETURN_TIMEOUT_MS - elapsed).coerceAtLeast(0L)
        val quietWait = minOf(DETAIL_MARK_SETTLE_QUIET_MS, remaining)
        delay(quietWait)
        if (markReturnPending !== pending) return@LaunchedEffect
        val reason = detailMarkReturnReleaseReason(elapsed, quietWait)
        markReturnPending = null
        DetailTrace.note(
            "detail mark-return ${pending.pinnedTrace()} reason=${reason.trace}"
        )
        if (pending.noSteer) return@LaunchedEffect
        scope.launch {
            suspend fun scrollPinnedBack() {
                if (pending.kind == DetailMarkReturnKind.SEASON_CHIP) {
                    bringSeasonChipIntoView(seasons.indexOf(pending.season))
                } else {
                    val pinnedEpisode = pending.episode
                    val index = episodes.indexOfFirst { episode ->
                        val streamMatches = !pending.streamId.isNullOrBlank() &&
                            episode.streamId == pending.streamId
                        streamMatches ||
                            (pinnedEpisode != null &&
                                episode.episodeNumber == pinnedEpisode)
                    }
                    if (index >= 0) {
                        runCatching { episodesRowState.scrollToItem(index) }
                    }
                }
                awaitFrame()
            }

            // Scroll the pinned row back into composition FIRST, then ask the
            // pinned requester through the verified hand-back driver.
            scrollPinnedBack()
            val pinnedTrace = "pinned ${pending.pinnedTrace()} suppression=${reason.trace}"
            if (pending.kind == DetailMarkReturnKind.SEASON_CHIP) {
                handFocusBack.recordPinned(
                    "season menu",
                    captured = lastSeasonFocusRequester,
                    live = { seasonFocusRequesters[pending.season] },
                    scrollFallback = { scrollPinnedBack() },
                    pinnedTrace = pinnedTrace
                )
            } else {
                val pinnedEpisode = pending.episode
                handFocusBack.recordPinned(
                    "episode menu",
                    captured = lastEpisodeFocusRequester,
                    live = {
                        pinnedEpisode?.let {
                            episodeFocusRequesters[pending.season to it]
                        }
                    },
                    scrollFallback = { scrollPinnedBack() },
                    pinnedTrace = pinnedTrace
                )
            }
        }
    }

    suspend fun focusSeasonChip(season: Int): Boolean {
        val index = seasonChipIndex(season)
        if (index < 0) {
            // F2 branch (b): the season has no chip in the row. The caller's own
            // pre-check catches this first today; the line is here as well
            // because this function owns "which chip", and a future caller must
            // not lose the one line that tells the field log what happened.
            Log.w(
                TAG,
                "season-chip focus missed: branch=b season=$season index=-1" +
                    " requester=${seasonFocusRequesters[season] != null}"
            )
            return false
        }

        // The vertical half of the reveal - see the note above. A failed reveal
        // is not returned on: the retries below are the real answer, and the
        // caller's fallback runs when they fail too.
        val hint = detailListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == EPISODES_ROW_KEY }?.index
            ?: detailListState.layoutInfo.visibleItemsInfo.firstOrNull()?.index
            ?: 0
        val revealed = detailListState.revealRail(SEASON_ROW_KEY, hint)

        bringSeasonChipIntoView(index)

        // The landing is the request's OWN report, not "the call did not
        // throw": an unattached requester prints the focus warning and returns
        // false, so `isSuccess` was true for every call ever made and this
        // returned on the first attempt whether the chip was there or not (see
        // [focusChipColumn]).
        repeat(10) {
            val requester = seasonFocusRequesters[season]
            if (
                requester != null &&
                runCatching {
                    requester.requestFocus()
                }.getOrDefault(false)
            ) {
                return true
            }
            delay(40L)
        }

        // F2 branch (c): the requester is missing or never attached. One line
        // per press, so the next field paste says which of the three causes it
        // was instead of leaving it to elimination.
        Log.w(
            TAG,
            "season-chip focus missed: branch=c season=$season index=$index" +
                " revealed=$revealed" +
                " requester=${seasonFocusRequesters[season] != null}"
        )
        return false
    }

    /**
     * Keeps the SELECTED season chip on screen.
     *
     * The chip row is lazy and used to be left wherever it started, so a
     * viewer resuming season 13 of a 13-season show saw seasons 1-10 with no
     * sign of where they were. Skipped when the chip is already visible, so
     * walking the row never snaps it back to its start edge.
     */
    LaunchedEffect(effectiveSeason, seasons) {
        bringSeasonChipIntoView(seasonChipIndex(effectiveSeason))
    }

    /**
     * Puts focus on the episode section's SEASON CHIP - the row's entry, and the
     * one thing in the section that is always there to take a press - and, only
     * when the chip row cannot take it, on the episode card the page is aimed
     * at. Reports whether the focus actually landed.
     *
     * The order is the amendment to spec 2026-11-14 (build 322's paste). It used
     * to ask for the target CARD first, and that path scrolls the episode row
     * and then retries for the whole [RETURN_FOCUS_STEPS] budget - about 700ms
     * with the scroll's own delay - before it can answer. On the field build a
     * DOWN from the keywords row spent that long with nothing moving, so the
     * viewer pressed again, and a second press cancels the move in flight (see
     * `startFocusMove`): the walk's trace shows the move stopped with the row it
     * named and no landing, which is the "DOWN dies on keywords" report. The
     * chips answer on the first ask, so the section is reached in a frame.
     *
     * Both branches keep the same two-step shape [focusSeasonChip] was fixed
     * to use: the request is retried while the lazy rail composes the card, and
     * the answer is the request's OWN report rather than "the call did not
     * throw". The old code fired the request inside `scope.launch` and returned
     * true regardless, so an off-screen card whose requester was not attached
     * yet swallowed the press: the key was consumed with the focus still on the
     * row it came from, and the caller's `|| focusTopOfPage()` fallback could
     * never run because the left side was always true.
     */
    suspend fun focusSeasonOrEpisode(): Boolean {
        // The season list may still be landing when this press arrives: a null
        // season here is "not yet", not "nothing to land on". The reported trap
        // was a press consumed on a page whose seasons had not arrived - and the
        // answer used to be an immediate false, so the walk gave up on a section
        // that was one load away. Wait the same bounded budget every other ask
        // in this file uses, then move on as usual if it really does not come.
        //
        // [currentSeason] rather than [effectiveSeason]: the latter is a value
        // from the composition that created this call, and a wait has to see the
        // one that landed.
        var season = currentSeason.value
        var waitedForSeason = 0
        while (season == null && waitedForSeason < RETURN_FOCUS_STEPS) {
            delay(RETURN_FOCUS_DELAY_MS)
            season = currentSeason.value
            waitedForSeason += 1
        }
        // The section's entry, and the row the ring draws: the chip for the
        // season on screen. It is composed whenever the section is, so this ask
        // lands on the first frame - which is what makes a DOWN out of the rows
        // above it a move the viewer can see instead of a press that spends a
        // second failing.
        val seasonRequester = season?.let {
            seasonFocusRequesters[it]
        }

        if (seasonRequester != null) {
            var attempts = 0
            while (attempts < RETURN_FOCUS_STEPS) {
                if (
                    runCatching {
                        seasonRequester.requestFocus()
                    }.getOrDefault(false)
                ) {
                    return true
                }
                delay(RETURN_FOCUS_DELAY_MS)
                attempts++
            }
        }

        // Only then the card the page is aimed at, for a section whose chip row
        // exists but will not take the focus (a season swap mid-flight keeps the
        // old row composed for a frame). Same shape as before: the episode row is
        // lazy, so an off-screen card is not composed and requestFocus() would
        // silently no-op - scroll it in first, then retry while it composes.
        val episodeNum = targetEpisodeNumber

        val episodeRequester =
            if (season != null && episodeNum != null) {
                episodeFocusRequesters[season to episodeNum]
            } else {
                null
            }

        if (episodeRequester != null) {
            val targetIndex = targetEpisodeIndex
            if (targetIndex >= 0) {
                runCatching { episodesRowState.scrollToItem(targetIndex) }
                delay(90)
            }

            var attempts = 0
            while (attempts < RETURN_FOCUS_STEPS) {
                if (
                    runCatching {
                        episodeRequester.requestFocus()
                    }.getOrDefault(false)
                ) {
                    return true
                }
                delay(RETURN_FOCUS_DELAY_MS)
                attempts++
            }
        }

        return false
    }

    /**
     * The season chips' DOWN landing: an EPISODE CARD, or nothing.
     *
     * The reported trap (Kenny, 2026-11-11): UP to the chips, change seasons,
     * DOWN does nothing - with the new season's episodes visible on screen.
     * [focusSeasonOrEpisode] aims at the page's target episode and asks for that
     * card's requester BEFORE it scrolls, and the episode row keeps its old
     * season's scroll position across a change (one shared [episodesRowState];
     * the items are re-keyed, the offset is not - see the manual-change effect
     * below for the source-side half of this fix). So the new season's target
     * card was off screen, uncomposed, and had never filed a requester: the
     * episode branch was skipped, the function fell back to the season chip the
     * press came from - which answers true, because that chip is already
     * focused - and the handler's [fallThroughIfMidPage] therefore never ran.
     * The press was eaten, and every repeat ate it again: the row never
     * scrolled, so the card never composed, so the requester never appeared.
     *
     * Hence the order here: the scroll FIRST, because it is index-based and needs
     * no requester - that is what breaks the loop - and only then the lookup and
     * the ask. [landFocusOn] delivers it, with the two-consecutive-acceptances
     * verdict, so a card that accepts and is disposed a frame later (the season
     * swap's own shape) cannot pass for a landing.
     *
     * The season chip is NEVER a landing on this path. Answering false is the
     * caller's cue to fall through to the default search, which can only find
     * nodes BELOW the chip - an episode card - so a DOWN this cannot place still
     * gets an honest attempt behind it. [focusSeasonOrEpisode] is deliberately
     * left alone: the GENRE->EPISODES handoff legitimately lands on the chip when
     * the page has no target episode.
     */
    fun tryFocusNow(requester: FocusRequester?): Boolean =
        requester != null &&
            runCatching { requester.requestFocus() }.getOrDefault(false)

    suspend fun focusEpisodeCard(): Boolean {
        // The reclaim/derived path must not steer while a mark return is
        // pending: focus belongs to the pinned pressed card after settlement.
        if (markReturnSteeringSuppressed()) return false
        // The same bounded wait [focusSeasonOrEpisode] makes: a null season here
        // is "not yet", not "nothing to land on".
        var season = currentSeason.value
        var waitedForSeason = 0
        while (season == null && waitedForSeason < RETURN_FOCUS_STEPS) {
            delay(RETURN_FOCUS_DELAY_MS)
            season = currentSeason.value
            waitedForSeason += 1
        }

        val episodeNum = targetEpisodeNumber
        val targetIndex = targetEpisodeIndex

        // F3 branch (a): there is nothing to aim at - the season list, the
        // episode list or its target has not landed. Still not a dead press: the
        // caller falls through to the search, and the next DOWN after the load
        // finds the card.
        if (season == null || episodeNum == null || targetIndex < 0) {
            val missLine = "episode-card focus missed: branch=loading season=$season" +
                " episode=$episodeNum index=$targetIndex" +
                " loading=$episodesLoading episodes=${episodes.size}"
            Log.w(TAG, missLine)
            DetailTrace.note(missLine)
            return false
        }

        // Batch 3: synchronous fast path for a composed card. The old path
        // always scrolled and delayed 90ms before asking, even when the
        // requester was already attached.
        val composed = episodeFocusRequesters.get(season to episodeNum)
        if (tryFocusNow(composed)) {
            return true
        }

        // The scroll [focusSeasonOrEpisode] only does once it already has the
        // requester - moved before the lookup, which is the whole fix. The wait
        // is its own 90ms: the row is lazy, and the ask below has nothing to
        // land on until the card it just scrolled to has composed.
        runCatching { episodesRowState.scrollToItem(targetIndex) }
        delay(90)

        val requester = episodeFocusRequesters[season to episodeNum]
        if (requester == null) {
            // F3 branch (b): scrolled, and the card still is not there. Named
            // "loading" when the (new) season's episodes are still arriving,
            // since that is the ephemeral version of this - the next DOWN after
            // they land has a card.
            val missLine = "episode-card focus missed: branch=" +
                (if (episodesLoading) "loading" else "no-requester") +
                " season=$season episode=$episodeNum index=$targetIndex" +
                " loading=$episodesLoading episodes=${episodes.size}" +
                " visible=${episodesRowState.layoutInfo.visibleItemsInfo.size}"
            Log.w(TAG, missLine)
            DetailTrace.note(missLine)
            return false
        }

        val landed = landFocusOn(requester)
        if (!landed) {
            // F3 branch (c): the card exists and answered, but never took (or
            // never kept) the focus.
            val missLine = "episode-card focus missed: branch=exhausted season=$season" +
                " episode=$episodeNum index=$targetIndex" +
                " loading=$episodesLoading"
            Log.w(TAG, missLine)
            DetailTrace.note(missLine)
        }
        return landed
    }

    /**
     * Puts focus on the episode-order row's chip in [column], revealing the row
     * when the scroll has disposed it.
     *
     * The order row is a chip rail like any other, so it uses the page's own
     * reveal-and-ask path. The anchor is deliberately [SEASON_ROW_KEY], the row
     * painted immediately BELOW the order row (spec 2026-12-17, F1.4):
     * [revealRail] tries the anchor's index, then steps outwards in both
     * directions (±8), so when the order row above it was disposed the `hint - 1`
     * candidate finds and scrolls UP to it. Pinned by the reveal-anchor contract
     * test.
     */
    suspend fun focusEpisodeOrderChip(column: Int = 0): Boolean =
        revealAndFocusChipColumn(EPISODE_ORDER_ROW_KEY, SEASON_ROW_KEY, column)

    /**
     * Arms the season-swap focus sink and parks the focus on it ONE FRAME LATER,
     * reporting what the park answered.
     *
     * Both halves of that matter. The ARM has to be a recomposition ahead of the
     * ask, because the sink's `canFocus` is what the ask reads: it is false for
     * as long as the sink is not armed, and setting the flag does not change it
     * until the composition that reads it has been applied. Parking in the same
     * frame - which is what this did - therefore asked a node that was still
     * unfocusable, the ask answered false, and nothing said so. A frame later the
     * sink is armed (a season swap that disposes the focused card lands in that
     * same frame) and the park engages, which is what keeps Compose's fallback
     * search from throwing the ring at the header. The answer is LOGGED for the
     * same reason it was silent before: a swap that did not park left the D-pad
     * restarted at the top of the page, and nothing in the log settled whether the
     * park had engaged.
     */
    fun armSeasonSwapSink(edge: EpisodeFocusEdge, targetSeason: Int) {
        seasonSwapSinkArmed = true
        scope.launch {
            awaitFrame()
            val parked =
                runCatching { seasonSwapFocusSink.requestFocus() }.getOrDefault(false)
            Log.i(
                TAG,
                "season swap sink park: edge=$edge target=$targetSeason " +
                    "armed=$seasonSwapSinkArmed parked=$parked"
            )
        }
    }

    // A Ratings cell jump selects its season, switches to Episodes and lands on
    // that episode's card. If the card cannot take focus, the season row takes
    // it instead with the episode pending; nothing autoplays.
    LaunchedEffect(
        ratingsJumpEpisode,
        activeTab,
        effectiveSeason,
        episodesLoading,
        episodes
    ) {
        val jump = ratingsJumpEpisode ?: return@LaunchedEffect
        if (activeTab != DetailTab.EPISODES) return@LaunchedEffect
        if (effectiveSeason != jump.first || episodesLoading) return@LaunchedEffect
        val (season, episode) = jump
        val index = episodes.indexOfFirst { it.episodeNumber == episode }
        var landed = false
        if (index >= 0) {
            var attempts = 0
            while (!landed && attempts < 5) {
                runCatching { episodesRowState.scrollToItem(index) }
                delay(RETURN_FOCUS_DELAY_MS)
                landed = focusEpisodeCard()
                attempts++
            }
        }
        if (!landed) {
            focusSeasonChip(season) || focusSeasonOrEpisode()
        }
        ratingsJumpEpisode = null
    }

    LaunchedEffect(
        effectiveSeason,
        episodesLoading,
        episodes,
        episodeTransitionState.edge
    ) {
        val edge = episodeTransitionState.edge ?: return@LaunchedEffect
        // A swap whose season came back in a terminal error has nothing to land
        // on: no amount of waiting will hand it its card. The sink is disarmed
        // (a focused node that becomes unfocusable is handed back by the
        // framework's own fallback, where an armed-but-never-asked sink would
        // instead be a focusable zero-size node in the middle of the page) and
        // the edge is cleared, which leaves a later retry free to arm cleanly.
        // The error card's own retry is the retry path - this adds no
        // affordance of its own.
        if (!episodesLoading && episodes.isEmpty() && episodeError != null) {
            Log.w(
                TAG,
                "season swap abandoned: no episodes to land on (edge=$edge, error=$episodeError)"
            )
            clearEpisodeTransitionState()
            return@LaunchedEffect
        }
        if (episodesLoading || episodes.isEmpty()) return@LaunchedEffect

        val season = effectiveSeason ?: return@LaunchedEffect
        val targetIndex =
            if (edge == EpisodeFocusEdge.START) 0 else episodes.lastIndex

        val targetEpisode =
            episodes.getOrNull(targetIndex) ?: return@LaunchedEffect

        episodesRowState.scrollToItem(targetIndex)
        delay(90)

        // The landing is verified rather than assumed: the card was just
        // disposed by the season swap and is being recomposed as this runs, so
        // the one request this used to make could land on nothing - and the
        // sink was then disarmed anyway, which left the focus with nowhere to
        // be. [landFocusOn] retries across frames and reads the request's own
        // answer (see [focusChipColumn] for why that answer is the only one
        // worth trusting).
        landFocusOn(
            episodeFocusRequesters[
                season to targetEpisode.episodeNumber
            ]
        )

        // Focus is off the sink now — disarm it so it never captures
        // focus during ordinary spatial navigation.
        seasonSwapSinkArmed = false

        clearEpisodeTransitionState()
    }

    /**
     * The detail-list item key a chain row is, or null for the two rows that
     * are not a single rail: the HEADER, which lives above the list rather than
     * in it, and the EPISODES section, which is a season chip row and an episode
     * card row at once.
     *
     * The only place the chain's names ([DetailRow]) meet the list's keys: the
     * chain decides WHERE a press goes, and this decides which rail that is.
     * The overview is a list item again (the first one in Details), so it has a
     * key just like every other list row.
     */
    fun detailRowKey(row: DetailRow): String? = when (row) {
        DetailRow.HEADER -> null
        // The strip is painted outside the list, so it has no list item to
        // reveal or anchor on - it is never disposed, which is the point.
        DetailRow.TABS -> null
        DetailRow.OVERVIEW -> OVERVIEW_ROW_KEY
        DetailRow.GENRE -> GENRE_ROW_KEY
        DetailRow.KEYWORDS -> KEYWORDS_ROW_KEY
        DetailRow.EPISODES -> null
        DetailRow.EPISODE_ORDER -> EPISODE_ORDER_ROW_KEY
        DetailRow.EPISODE_CARDS -> EPISODES_ROW_KEY
        DetailRow.RATINGS_GRID -> RATINGS_GRID_ROW_KEY
        DetailRow.PEOPLE -> PEOPLE_ROW_KEY
        DetailRow.NETWORK -> NETWORK_ROW_KEY
        DetailRow.PRODUCTION -> PRODUCTION_ROW_KEY
        DetailRow.REVIEWS -> REVIEWS_ROW_KEY
        DetailRow.COLLECTION -> COLLECTION_ROW_KEY
        DetailRow.MEDIA -> MEDIA_ROW_KEY
        DetailRow.MORE_LIKE_THIS -> RECS_ROW_KEY
    }

    /**
     * The GENRE -> EPISODES handoff, with the episode section revealed when the
     * scroll has put it out of composition - the treatment every card rail
     * already gets from [revealAndFocusChipColumn].
     *
     * This is the reported trap. On a title with NO keywords the chain steps
     * straight from the genre chips to the episode section, and that section is
     * two list items (the season chips and the episode cards), not a rail with a
     * key the chain can name (see [detailRowKey]) - so when it sat below the fold
     * nothing was filed to take the focus, [focusSeasonOrEpisode] answered false,
     * and the press died on the chip while UP kept working. It read as a
     * DOWN-only bug on keyword-less titles because titles WITH keywords never
     * take this handoff: DOWN from the genres stops on the tag rail first.
     *
     * So the section is revealed like a rail: ask once (the common case, where
     * the viewer is already looking at it), then scroll the list back to it - the
     * season chips first, since they are what a press from above lands on - and
     * ask again. Answering false is the caller's cue to use its own fallback; the
     * press is never left without a landing attempt.
     */
    suspend fun revealAndFocusEpisodes(from: DetailRow): Boolean {
        if (focusSeasonOrEpisode()) return true
        // The row the press came from is the nearest scroll anchor there is; the
        // genre chips live in the fixed header, so theirs is the top of the
        // list, which is where the section starts anyway.
        val hint = detailListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == detailRowKey(from) }?.index ?: 0
        val revealed =
            detailListState.revealRail(SEASON_ROW_KEY, hint) ||
                detailListState.revealRail(EPISODES_ROW_KEY, hint)
        if (!revealed) {
            Log.w(
                TAG,
                "the episode section could not be revealed from $from:" +
                    " visibleKeys=" +
                    detailListState.layoutInfo.visibleItemsInfo.map { it.key }
            )
            return false
        }
        return focusSeasonOrEpisode()
    }

    /**
     * Hands the focus to the row [moveFocusVertical] picked, putting it back on
     * screen first when the scroll has disposed it, and never leaving the press
     * without a landing.
     *
     * [fromColumn] is the column the press came from, which every chip rail
     * keeps ([focusChipColumn]); [from] is the row it came from, which is the
     * closest scroll hint there is for a rail that is off screen
     * ([revealAndFocusChipColumn]).
     *
     * The three kinds of target, and why none of them can strand:
     *
     *  - HEADER is the fixed play row above the list, so it needs no scroll; it
     *    is the chain's own fallback ([focusTopOfPage]).
     *  - EPISODES is two rails, not one, and its own rule already knows which of
     *    them a press belongs on - the target episode, or the chip for the
     *    season on screen ([focusSeasonOrEpisode]).
     *  - a card rail - the chip rails and the poster rails alike - keeps its
     *    column, and is revealed when it exists but the scroll disposed it.
     *
     * [direction] and [presence] are the press's own, and they are what lets the
     * last arm walk on: a rail that exists but will not take the focus hands the
     * press to the NEXT row that way rather than throwing the viewer back to the
     * top of the page, which is a move nobody asked for and, from the bottom of
     * a long page, a disorienting one. The walk is bounded by the chain's own
     * row list and ends by answering FALSE: the row the press started from
     * decides whether that is a page edge or a mid-page miss (see
     * [moveFocusVertical]).
     *
     * A rail this page HAS but that did not answer is asked again across a few
     * bounded frames ([retryChipColumn]) before the walk moves on: the 2026-10-14
     * field race, where the row is on screen but its chips are still
     * registering, so the first ask fails and the press looked like it skipped
     * a row that was there. [presence] is what tells that apart from a row the
     * page does not have, which is stepped over with no wait.
     */
    /**
     * Puts the focus on the selected tab's pill.
     *
     * The strip is painted outside the list, so its pill is composed whenever
     * the page is - a landing here cannot fail for the reason the rails' can
     * (a lazy item the scroll disposed). It is retried anyway, because a press
     * can arrive on the frame the strip is being re-keyed by a tab switch, and
     * one frame's patience is cheaper than a press that goes nowhere.
     *
     * Answers whether the focus landed, so the caller can fall back to the
     * geometric search rather than leave the press consumed with nothing moved.
     */
    suspend fun focusTabStrip(): Boolean {
        var attempts = 0
        while (attempts < RETURN_FOCUS_STEPS) {
            val requester = tabFocusRequesters[activeTab]
            if (requester != null &&
                runCatching { requester.requestFocus() }.getOrDefault(false)
            ) {
                return true
            }
            delay(RETURN_FOCUS_DELAY_MS)
            attempts += 1
        }
        DetailTrace.note("detail tab strip landing failed after $attempts attempts")
        return false
    }

    /**
     * Places focus on the Ratings tab's grid container, revealing its LazyColumn
     * item first when the outer scroll disposed it. The grid owns its own 2D
     * D-pad inside; the chain only enters and leaves the row.
     */
    suspend fun focusRatingsGrid(): Boolean {
        if (
            runCatching { ratingsGridFocusRequester.requestFocus() }.getOrDefault(false)
        ) {
            return true
        }
        val hint = detailListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == RATINGS_GRID_ROW_KEY }?.index
            ?: 0
        detailListState.revealRail(RATINGS_GRID_ROW_KEY, hint)
        var attempts = 0
        while (attempts < RETURN_FOCUS_STEPS) {
            val composed = detailListState.layoutInfo.visibleItemsInfo
                .any { it.key == RATINGS_GRID_ROW_KEY }
            if (
                composed &&
                runCatching {
                    ratingsGridFocusRequester.requestFocus()
                }.getOrDefault(false)
            ) {
                return true
            }
            delay(RETURN_FOCUS_DELAY_MS)
            attempts++
        }
        return false
    }

    suspend fun focusRow(
        target: DetailRow,
        fromColumn: Int,
        from: DetailRow,
        direction: DetailFocusDirection,
        presence: DetailRowPresence,
        // The rows this walk asked for, and whether it had to place the focus
        // geometrically. [askRow] owns the path so a landing can be verified
        // against the target AND the rows the walk declared it stepped to.
        path: DetailFocusAskPath = DetailFocusAskPath()
    ): Boolean = when (target) {
        DetailRow.HEADER -> focusTopOfPage("chain")
        // The strip is a fixed row, not a list item: no reveal, no column.
        DetailRow.TABS -> {
            if (focusTabStrip()) {
                true
            } else {
                val moved = focusByGeometry(direction)
                if (moved) path.via = DetailFocusVia.GEOMETRY
                moved
            }
        }
        // The overview's toggle is the first row below it (2026-11-22).
        DetailRow.OVERVIEW -> {
            if (focusOverviewToggle()) {
                true
            } else {
                val moved = focusByGeometry(direction)
                if (moved) path.via = DetailFocusVia.GEOMETRY
                moved
            }
        }
        // F4: a section that will not take the focus is a miss, not a reason to
        // throw the viewer to the top of the page. The walk arm below already
        // states that rule - "a rail that will not take the focus must not
        // teleport the viewer to the top" - and this arm did not obey it: DOWN
        // from deep in the page ended on PLAY. Geometric search in the press's
        // own direction lands on the nearest row below/above, which is what the
        // press meant.
        //
        // UP into the season posters comes from the episode cards. It targets
        // the ON-SCREEN season's poster through focusSeasonChip (which reveals
        // the poster row too), so the landing cannot select a neighbouring
        // season; DOWN from the episode-order chips/TABS keeps the section's
        // own entry rule. F1.3 (2026-12-17): the episode-order row is painted
        // ABOVE the season posters, so it is no longer a card-UP target.
        DetailRow.EPISODES -> {
            val moved = if (direction == DetailFocusDirection.UP) {
                val chipSeason = currentSeason.value
                val landed = if (
                    chipSeason == null ||
                    seasonChipIndex(chipSeason) < 0
                ) {
                    // F2 branch (a)/(b): no season on screen, or one with no
                    // poster in the row. Keep one line per press with the
                    // same branch= token as focusSeasonChip's own branch c.
                    val chipIndex = chipSeason?.let { seasonChipIndex(it) } ?: -1
                    Log.w(
                        TAG,
                        "season-chip UP skipped: branch=a/b" +
                            " season=$chipSeason index=$chipIndex"
                    )
                    false
                } else {
                    focusSeasonChip(chipSeason)
                }
                if (landed) {
                    true
                } else {
                    val upMoved = focusByGeometry(DetailFocusDirection.UP)
                    if (upMoved) path.via = DetailFocusVia.GEOMETRY
                    upMoved
                }
            } else if (revealAndFocusEpisodes(from)) {
                true
            } else {
                val downMoved = focusByGeometry(DetailFocusDirection.DOWN)
                if (downMoved) path.via = DetailFocusVia.GEOMETRY
                downMoved
            }
            moved
        }
        // F1.4: the episode-order row is entered through the chip-column reveal
        // anchored on the season row below it, not a geometric search. The
        // generic chip rail path below would also work; naming it here keeps
        // the below-target anchor explicit (and lets its failure walk on to the
        // next row in the press's direction).
        DetailRow.EPISODE_ORDER -> {
            if (focusEpisodeOrderChip(fromColumn)) {
                true
            } else {
                val nextOrderTarget = DetailFocusChain.nextRow(target, direction, presence)
                if (nextOrderTarget == null) {
                    false
                } else {
                    focusRow(nextOrderTarget, fromColumn, target, direction, presence, path)
                }
            }
        }
        DetailRow.EPISODE_CARDS -> {
            if (focusEpisodeCard()) {
                true
            } else {
                val moved = focusByGeometry(DetailFocusDirection.DOWN)
                if (moved) path.via = DetailFocusVia.GEOMETRY
                moved
            }
        }
        DetailRow.RATINGS_GRID -> {
            if (focusRatingsGrid()) {
                true
            } else {
                val moved = focusByGeometry(direction)
                if (moved) path.via = DetailFocusVia.GEOMETRY
                moved
            }
        }
        DetailRow.GENRE,
        DetailRow.KEYWORDS,
        DetailRow.PEOPLE,
        DetailRow.NETWORK,
        DetailRow.PRODUCTION,
        DetailRow.REVIEWS,
        DetailRow.COLLECTION,
        DetailRow.MORE_LIKE_THIS,
        DetailRow.MEDIA -> {
            val targetKey = detailRowKey(target)
            val anchorKey = detailRowKey(from)
            // B3: tab/header entry into the review rail is clamped to card 0;
            // column aim from another card rail keeps its column.
            val targetColumn = if (
                target == DetailRow.REVIEWS &&
                (from == DetailRow.TABS || from == DetailRow.HEADER)
            ) {
                0
            } else {
                fromColumn
            }
            // Does this page actually have the row the press aims at? A row
            // that is not there is stepped over by the chain already, but the
            // answer also decides whether an unanswered ask is a race worth a
            // retry or a row that simply is not on this page.
            val present = DetailFocusChain.exists(target, presence)
            when {
                targetKey == null -> focusTopOfPage("chain")
                focusChipColumn(targetKey, targetColumn) -> true
                // Present but not ready: the rail is on screen but its chips
                // have not finished registering, so the first ask failed. One
                // more ask a frame later, then the reveal, then the walk - a
                // row that is there is never mistaken for one that is not.
                present && retryChipColumn(targetKey, targetColumn) -> true
                // The reveal needs no anchor to be worth trying. [from] is the
                // hint it would rather have, but the episode section and the
                // header row are not single list items and have no key to give
                // (see [detailRowKey]) - and gating the arm on one is what made
                // DOWN off an episode card skip the people rail below it
                // whenever that rail was still under the fold, which is exactly
                // the disposal the reveal exists to undo (see
                // [revealAndFocusChipColumn]). With no anchor the reveal starts
                // its search at the top of the list, as the Media row's own
                // strip already did.
                revealAndFocusChipColumn(targetKey, anchorKey, targetColumn) -> true
                else -> {
                    // The row is not there, or it is and still would not take
                    // the focus even after the retry. Field report: GENRE ->
                    // KEYWORDS looked like a skip, and static reading cannot
                    // tell a row that is not there from one that is there and
                    // cannot answer. So the state is logged here, where the
                    // failure is, naming whether a retry was spent.
                    if (target == DetailRow.KEYWORDS) {
                        Log.w(
                            TAG,
                            "focusRow(KEYWORDS) failed" +
                                (if (present) " on retry" else "") +
                                ": hasKeywordsRow=${presence.hasKeywordsRow}, " +
                                "column=$fromColumn, from=$from, direction=$direction, " +
                                "visibleKeys=" +
                                detailListState.layoutInfo.visibleItemsInfo.map { it.key }
                        )
                    }
                    // Then the NEXT row that way, before giving up on the move
                    // altogether: a rail that will not take the focus must not
                    // teleport the viewer to the top of the page. The walk can
                    // only get shorter - each step moves strictly the way the
                    // press was going - so this recursion is bounded by the
                    // page's row count and ends in the arm below.
                    val nextTarget = DetailFocusChain.nextRow(target, direction, presence)
                    if (nextTarget == null) {
                        Log.w(TAG, "focusRow: could not focus $target or any row beyond it")
                        // NOT consumed here any more. Every row this direction
                        // had was asked and none of them took the focus, which
                        // is a mid-page miss on a page whose sections were
                        // still arriving - and the old `true` turned exactly
                        // that into a dead press (a genre, season or episode
                        // chip that did nothing at all, title by title). The
                        // press goes to [moveFocusVertical], which knows the row
                        // it started on and can tell a real page edge from this
                        // (see [DetailFocusChain.isPageEdge]).
                        false
                    } else {
                        focusRow(nextTarget, fromColumn, target, direction, presence, path)
                    }
                }
            }
        }
    }.also { path.attempted += target }

    /**
     * UP out of a Media card: back to the row's tab strip, and the landing
     * [moveFocusVertical] uses when a press comes DOWN into the row from above.
     *
     * The strip and the cards are SEPARATE LazyColumn items, and scrolling the
     * card row in can push the strip off screen; a disposed strip's
     * FocusRequester is unattached, so `requestFocus()` prints the focus warning
     * and returns false rather than throwing. That false used to be swallowed,
     * which left the press consumed with the focus still on the card - the
     * "sometimes UP does nothing" the viewer saw. The report is read here
     * instead: the strip is scrolled back in, anchored on its OWN index while
     * it has one and on the row the press came from otherwise, and the focus is
     * retried while it recomposes, exactly as [revealAndFocusChipColumn] does
     * for the rails.
     *
     * Answers whether the focus landed, so the caller is never left guessing.
     *
     * [from] is the row the press came from, and it is the scroll hint when the
     * strip is not on screen at all (see the hint below).
     */
    fun jumpToRatingEpisode(season: Int, episode: Int) {
        activeTab = DetailTab.EPISODES
        DetailTabMemory.record(detailKey, DetailTab.EPISODES)
        tabChosenByViewer = true
        selectedSeason = season
        userManuallyChangedSeason = true
        ratingsJumpEpisode = season to episode
        viewModel.loadEpisodesForSeason(season)
    }

    suspend fun focusMediaStrip(from: DetailRow): Boolean {
        if (
            runCatching { mediaStripFocusRequester.requestFocus() }.getOrDefault(false)
        ) {
            return true
        }

        // The hint is, in order: the strip's OWN index while it is still among
        // the laid-out items, then the row the press came from - a rail's
        // neighbour is the closest thing to its index there is - and only then
        // the top. Anchoring on the CARDS unconditionally (as this did) sent a
        // press that came from a rail ABOVE the row past the strip it was
        // looking for; a missing anchor's 0 walked the page back to its top.
        val hint = detailListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == MEDIA_STRIP_KEY }?.index
            ?: detailListState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == detailRowKey(from) }?.index
            ?: 0
        detailListState.revealRail(MEDIA_STRIP_KEY, hint)

        var attempts = 0
        while (attempts < RETURN_FOCUS_STEPS) {
            val composed =
                detailListState.layoutInfo.visibleItemsInfo.any { it.key == MEDIA_STRIP_KEY }
            if (
                composed &&
                runCatching { mediaStripFocusRequester.requestFocus() }.getOrDefault(false)
            ) {
                return true
            }
            delay(RETURN_FOCUS_DELAY_MS)
            attempts++
        }
        return false
    }

    /**
     * Confirms the landing on the NEXT frame, by OBSERVING the rows' own focus
     * state rather than trusting the request's answer (spec 2026-11-21, rule 5;
     * tightened for the 449 revocation round).
     *
     * A landing is confirmed only on the target or on a row the walk declares
     * it stepped to; any other row is a miss. The caller re-asks immediately -
     * the old verifier spent up to 15 x 40ms watching the wrong row, which is
     * exactly the window in which the Play highlight painted.
     *
     * The returned row is what was actually observed, including a wrong row or
     * null, so the move line can keep reporting `observed=` honestly.
     */
    suspend fun verifyFocusLanded(): DetailRow? {
        awaitFrame()
        return focusedRowNow
    }

    /**
     * The chain's landing ask with rule 5's verification and ONE bounded
     * re-ask when the observed focus is not the target or a row the walk
     * declared it stepped to.
     *
     * Every chain destination in [moveFocusVertical], [enterTabContent] and the
     * content sink goes through this, so `verified=` means the focus was
     * OBSERVED on a row the press aimed at, and `observed=` names the row it
     * actually found. [focusRow] itself stays the raw ask, because it is also
     * called recursively while walking rows.
     */
    suspend fun askRow(
        target: DetailRow,
        fromColumn: Int,
        from: DetailRow,
        direction: DetailFocusDirection,
        presence: DetailRowPresence
    ): DetailFocusLanding {
        val before = focusedRowNow
        val firstPath = DetailFocusAskPath()
        if (!focusRow(target, fromColumn, from, direction, presence, firstPath)) {
            return DetailFocusLandingRules.outcome(
                target = target,
                before = before,
                via = firstPath.via,
                observed = focusedRowNow,
                attempted = firstPath.attempted
            )
        }
        val firstObserved = verifyFocusLanded()
        val first = DetailFocusLandingRules.outcome(
            target = target,
            before = before,
            via = firstPath.via,
            observed = firstObserved,
            attempted = firstPath.attempted
        )
        if (first.verified) return first
        // A geometric fallback that moved focus is a real move, honestly
        // labelled; it must not be re-asked as if the chain had landed.
        if (first.landed && first.via == DetailFocusVia.GEOMETRY) return first
        DetailTrace.note(
            "detail focus verify ${target.name} observed=${first.observed?.name ?: "none"} " +
                "lost after landing; re-asking"
        )
        val retryPath = DetailFocusAskPath()
        if (!focusRow(target, fromColumn, from, direction, presence, retryPath)) {
            return first
        }
        val retryObserved = verifyFocusLanded()
        return DetailFocusLandingRules.outcome(
            target = target,
            before = before,
            via = retryPath.via,
            observed = retryObserved,
            attempted = retryPath.attempted
        )
    }

    /**
     * The Media row's landing, held to the same rule: the strip is a real
     * focusable but not a LazyRow chip, so it is asked through
     * [focusMediaStrip] and then observed exactly as [askRow] observes a rail.
     */
    suspend fun askMediaStrip(from: DetailRow): DetailFocusLanding {
        val before = focusedRowNow
        val attempted = setOf(DetailRow.MEDIA)
        if (!focusMediaStrip(from)) {
            return DetailFocusLandingRules.outcome(
                target = DetailRow.MEDIA,
                before = before,
                via = DetailFocusVia.CHAIN,
                observed = focusedRowNow,
                attempted = attempted
            )
        }
        val firstObserved = verifyFocusLanded()
        val first = DetailFocusLandingRules.outcome(
            target = DetailRow.MEDIA,
            before = before,
            via = DetailFocusVia.CHAIN,
            observed = firstObserved,
            attempted = attempted
        )
        if (first.verified) return first
        DetailTrace.note(
            "detail focus verify MEDIA observed=${first.observed?.name ?: "none"} " +
                "lost after landing; re-asking"
        )
        if (!focusMediaStrip(from)) return first
        val retryObserved = verifyFocusLanded()
        return DetailFocusLandingRules.outcome(
            target = DetailRow.MEDIA,
            before = before,
            via = DetailFocusVia.CHAIN,
            observed = retryObserved,
            attempted = attempted
        )
    }

    /**
     * The FIRST row inside the list: the one directly under the genre chips.
     *
     * Read from the chain rather than listed here, so "first list row" cannot
     * drift from the row order: [DetailFocusChain.nextRow] already steps over
     * the rows this page does not have (keywords, then the episode section, then
     * the cast, and so on).
     */
    /**
     * DOWN out of the tab strip: into the selected tab's content.
     *
     * The landing is the row the viewer was last on inside this tab when that
     * row still exists (coming back to Cast lands on the people rail, not its
     * header), else the tab's first row - read from the chain, so the order the
     * rows are painted in and the order the presses use cannot drift.
     *
     * A tab whose content is all leaf surfaces (Details with no overview
     * toggle, keywords, networks or production companies) has no chain row to
     * ask for; the geometric search below finds the first fact or rating card,
     * which is the nearest thing below the strip. Either way the press lands
     * somewhere real, which is the property that keeps a tab from being a dead
     * end while its data is still arriving.
     */
    suspend fun enterTabContent(): Boolean {
        // Every exit from this function is traced (2026-11-21). The field paste
        // that reopened this had eight `GENRE DOWN -> TABS` lines and not one
        // `TABS DOWN ->` line: the press was reaching this function and leaving
        // it without saying where it went, which made "the landing failed" and
        // "nothing was ever asked" the same reading. It now says the target and
        // which arm placed it.
        fun trace(
            target: String,
            landed: Boolean,
            via: String,
            observed: DetailRow? = null,
            verified: Boolean = false
        ) {
            DetailTrace.note(
                "detail move TABS DOWN -> $target landed=$landed verified=$verified " +
                    "via=$via observed=${observed?.name ?: "none"}"
            )
        }

        // The last arm: the tab's content region takes the focus itself, so a
        // tab whose rows are still arriving (or a Details tab with no keywords,
        // networks or production companies below the strip) is entered rather
        // than bounced. The sink is a 1dp transparent node at the top of the
        // content region, armed only while this is asking - a permanently
        // focusable container would be a nearer geometric target than the cards
        // it holds and would take DOWN away from rows that DID land.
        suspend fun landOnContainer(): Boolean {
            tabContentSinkArmed = true
            var attempts = 0
            while (attempts < RETURN_FOCUS_STEPS) {
                awaitFrame()
                if (runCatching { tabContentFocusSink.requestFocus() }.getOrDefault(false)) {
                    return true
                }
                delay(RETURN_FOCUS_DELAY_MS)
                attempts++
            }
            tabContentSinkArmed = false
            return false
        }

        val page = latestPageRowPresence.value ?: latestRowPresence.value
        if (page == null) {
            val landed = focusByGeometry(DetailFocusDirection.DOWN)
            if (landed) awaitFrame()
            trace("geometry", landed, "geometry", observed = focusedRowNow)
            if (landed) return true
            val container = landOnContainer()
            trace("container", container, "container", observed = focusedRowNow)
            return container
        }
        val rows = DetailTabChain.rowPresence(activeTab, page)
        val remembered = tabLastRow[activeTab]
        // Only TABS/GENRE/HEADER sit above the tab content; every other remembered
        // row, including the overview, is inside the tab and may be returned to.
        val rememberedPresent = remembered != null &&
            remembered != DetailRow.TABS &&
            remembered != DetailRow.GENRE &&
            remembered != DetailRow.HEADER &&
            DetailFocusChain.exists(remembered, rows)
        val target = if (rememberedPresent) remembered
        else DetailTabChain.firstRow(activeTab, rows)
        if (target != null) {
            // The rail's first chip is registered a frame or more after the
            // tab's content composes. One verified ask can therefore land on a
            // row whose card is not registered yet and report a miss for what
            // is only composition latency. The tab-entry ask gets the same
            // bounded patience the reclaim uses, but only while the chain says
            // this tab HAS the row - a row that is genuinely absent still falls
            // through without a wait.
            suspend fun askEntry(): DetailFocusLanding =
                if (target == DetailRow.MEDIA) {
                    // The Media row is entered at its own inner strip, never at
                    // a card: the strip is the row's selector.
                    askMediaStrip(DetailRow.TABS)
                } else {
                    askRow(target, 0, DetailRow.TABS, DetailFocusDirection.DOWN, rows)
                }

            var landing = askEntry()
            var entryAttempts = 0
            while (
                entryAttempts < RETRY_CHIP_STEPS &&
                DetailFocusChain.exists(target, rows) &&
                !landing.verified &&
                !(landing.landed && landing.via == DetailFocusVia.GEOMETRY)
            ) {
                delay(RETRY_CHIP_DELAY_MS)
                landing = askEntry()
                entryAttempts++
            }
            if (entryAttempts > 0) {
                DetailTrace.note(
                    "detail tab entry retry ${target.name} attempts=$entryAttempts " +
                        "verified=${landing.verified} " +
                        "observed=${landing.observed?.name ?: "none"}"
                )
            }
            if (landing.landed) {
                trace(
                    target.name,
                    true,
                    landing.via.name.lowercase(),
                    landing.observed,
                    landing.verified
                )
                return true
            }
            trace(
                target.name,
                false,
                landing.via.name.lowercase(),
                landing.observed,
                false
            )
        } else {
            trace("none", false, "chain")
        }

        // Mid-page, so this press is never the page's key to swallow: the
        // platform's own search is what any non-chain surface would have got.
        if (focusByGeometry(DetailFocusDirection.DOWN)) {
            trace("geometry", true, "geometry", observed = focusedRowNow)
            return true
        }

        // And the last arm, the one that makes this press impossible to swallow.
        val container = landOnContainer()
        trace("container", container, "container", observed = focusedRowNow)
        return container
    }

    /**
     * Whether this page is still waiting on the data that decides which rows it
     * has.
     *
     * The two loads the row presence depends on: the title's own detail (which
     * brings the keywords, the cast, the networks and More Like This) and the
     * season's episode list (which brings the episode section). While either is
     * in flight, a row that is not in [DetailRowPresence] yet may still arrive -
     * so "no row that way" is not yet an answer (see [awaitRowsThenMove]), and a
     * row that IS in presence may still be waiting on the content a press lands
     * on (see [moveFocusVertical]'s wait).
     *
     * Declared above [moveFocusVertical] because the move's own wait reads it:
     * a local function is only visible below its declaration.
     */
    fun rowsStillArriving(): Boolean = isLoading || episodesLoading

    /**
     * Moves the focus vertically out of [from] in [direction]: the page's ONE
     * vertical handoff.
     *
     * The row it lands on comes from one list, read the same way by every rail
     * ([DetailFocusChain]), so UP and DOWN cannot disagree about what is above
     * and below. A row that exists but the scroll has disposed is revealed
     * rather than mistaken for a row that is not there, and a row that is not
     * there is stepped over. Null - nothing in that direction - is only possible
     * going DOWN out of the bottom row, and answers false without moving: the
     * handler is what turns that into a consumed press that stays where it is
     * rather than a press handed to the default search (see
     * [detailRowVerticalFocus]).
     *
     * A non-null target that turns out to be unlandable is the other case, and
     * it is NOT the end of the page even when the walk stops on the bottom row:
     * every row below the press can be there and still be composed too late to
     * take a focus. That press is mid-page, so it is handed to the platform's
     * default search rather than consumed where it stands
     * ([DetailFocusChain.isPageEdge], [focusByGeometry]).
     *
     * The one row that is not landed through [focusRow] is the Media row on the
     * way DOWN: its strip is what that press means (see below).
     */
    suspend fun moveFocusVertical(
        from: DetailRow,
        direction: DetailFocusDirection,
        fromColumn: Int,
        presence: DetailRowPresence
    ): Boolean {
        // UP out of a list row is the strip, always (2026-11-21). This used to
        // carry a special case that jumped a first-list-row UP straight onto the
        // overview's toggle, because the toggle had no chain row of its own. It
        // has one now ([DetailRow.OVERVIEW], painted directly below the strip
        // inside Details), so the chain's answer - strip first, then toggle -
        // IS the move, and a special case that skipped the strip would send UP
        // past the row the viewer can see directly above them.
        // F7: the rows the page has NOW, not the ones the pressing rail was
        // composed with - a rail composed before a higher row landed computes
        // the wrong target in that one recomposition window. This is the same
        // settled presence the toggle's own presses read ([latestRowPresence]).
        val settledRows = latestRowPresence.value ?: presence
        // E1: one line per press, whatever the outcome - a dead press is a line
        // that says so, not an absence. The `finally` runs on every exit, the
        // cancelled move included, so a press [startFocusMove] cancelled is
        // visible as one that never landed.
        var tracedTarget: DetailRow? = null
        var tracedLanded = false
        // Rule 5: whether the focus was OBSERVED on a row after the landing,
        // not merely whether the request said it landed.
        var tracedVerified = false
        // The row actually observed after the last ask, named in the trace even
        // when it is the wrong one (spec 2026-11-21 follow-up). A paste must
        // show where focus IS after every press, not only where it was asked.
        var tracedObserved: DetailRow? = null
        // NOT "edge". This default is what build 322's paste printed for a DOWN
        // the chain had named a row for - see the cancel arm below - and an
        // "edge" label on a move that never reached a verdict sent the first
        // reading of that paste after the wrong link entirely. A move that stops
        // early now says so.
        var tracedVia = "none"
        // F2 (detail-down-wait): the loading state the press ARRIVED in, taken
        // before the wait can change it - a move that started loading and ended
        // loaded is exactly the evidence the next paste needs, and reading the
        // state in the `finally` would lose it.
        val tracedLoading = rowsStillArriving()
        // Whether the wait below ran: a landing that only happened after the rows
        // arrived is a different story from one on a settled page.
        var tracedWaited = false
        try {
            // F2 (2026-11-14): the TARGET is read from the settled rows too, not
            // just the toggle stop above. The pressing rail is not always the one
            // composed last - the genre chips live in the fixed header and are
            // composed before the list has said what it holds - so a captured
            // presence can name the wrong row for this press, and the chain then
            // walks to a row the page does not have (or steps over one it does).
            // The same F7 staleness the toggle's own DOWN already guards.
            val target = DetailFocusChain.nextRow(from, direction, settledRows) ?: return false
            tracedTarget = target
            // The press's own intent, recorded where every chain move passes:
            // the episode effects stop placing the focus once the viewer has
            // steered to another row (see lastChainLandingRow and
            // episodeAutoFocusAllowed). The tab's own memory is written here
            // too: it is what DOWN out of the strip comes back to.
            lastChainLandingRow = target
            tabLastRow[activeTab] = target
            // The GENRE -> KEYWORDS handoff, logged when it does NOT happen. The
            // chain steps over a row the page does not have by design, so a
            // title with no keywords skips the row and looks exactly like a
            // broken handoff - and a failure INSIDE that row is logged where it
            // fails (see focusRow). Between the two, the log says which cause
            // this is: no row at all, the row there but not composed, or the
            // focus landing going elsewhere.
            if (
                from == DetailRow.GENRE &&
                direction == DetailFocusDirection.DOWN &&
                target != DetailRow.KEYWORDS
            ) {
                Log.w(
                    TAG,
                    "GENRE DOWN stepped over KEYWORDS: hasKeywordsRow=" +
                        "${settledRows.hasKeywordsRow}, target=$target, visibleKeys=" +
                        detailListState.layoutInfo.visibleItemsInfo.map { it.key }
                )
            }
            // DOWN into the Media row lands on its tab strip, never on a card:
            // the strip is the row's selector, and a press that skipped it left
            // the tab-switcher behind an UP the viewer has no reason to expect -
            // the reported "I land on the first trailer and have to press UP to
            // reach the tabs". The column the press arrived with is recorded
            // either way, so the strip can hand it back on the way up.
            val landing =
                if (target == DetailRow.MEDIA && direction == DetailFocusDirection.DOWN) {
                    lastMediaCardColumn = fromColumn
                    askMediaStrip(from)
                } else {
                    askRow(target, fromColumn, from, direction, presence)
                }
            tracedVia = landing.via.name.lowercase()
            tracedLanded = landing.landed
            tracedVerified = landing.verified
            tracedObserved = landing.observed
            if (landing.landed) return true

            // F1a: an UP that walked to the header and could not LAND on it is a
            // miss, not an edge, and a miss must move. The edge rule below still
            // says UP off the genres is the top of the page - and it is - but the
            // press asked for the row above it and that row refused, which is the
            // momentary state the field found after a walk: focus alive on the
            // chip, PLAY one row up, and the press consumed with nothing moved
            // because the edge arm read the miss as the edge. So the geometric
            // search runs here, from where the viewer actually is: PLAY sits
            // directly above the chips in the fixed header, so UP finds it.
            if (target == DetailRow.HEADER && direction == DetailFocusDirection.UP) {
                val moved = focusByGeometry(DetailFocusDirection.UP)
                if (moved) awaitFrame()
                tracedVia = "geometry"
                tracedLanded = moved
                tracedVerified = false
                tracedObserved = focusedRowNow
                return moved
            }

            // F1 (detail-down-wait): the press can also just be too EARLY, which
            // is the DOWN mirror of the UP trap. The chain found a row - EPISODES
            // on a title whose episodes are still arriving - so the press skipped
            // [awaitRowsThenMove] entirely, and the landing failed because the
            // section's chips are not composed yet: reveal cannot reveal a rail
            // that has no content, and the geometric search finds nothing below a
            // page that has not drawn it. The move then ended at the edge, six
            // times in one walk, and landed the moment the episodes arrived. So a
            // failed landing waits for the rows the same way a missing one does -
            // same budget, one re-ask - and only then falls to the tail.
            //
            // F1b (detail-down-wait, failed landing): that wait used to be gated
            // on the loading flags, and on the 0.9.208 paste it never fired. On
            // Dark Marvels the episode data was IN (`loading=false` on all six
            // GENRE DOWN lines) and the EPISODES row was in presence - the chain
            // named it as the target - while the section's chips had not composed
            // yet: the same unlandable row, one composition late instead of one
            // load late. `waited=false` on every line is that gate reading the
            // loads and not the landing. So the gate is the landing: a target the
            // chain found is a row this page HAS ([DetailFocusChain.exists]), and
            // a press that failed to land on it waits whether or not a load is
            // still in flight. Same budget, one re-ask, no second wait loop.
            //
            // The retry re-runs the landing for the SAME target with the presence
            // that settled, because the row the press aimed at is still the row
            // it means; nothing below it was ever asked for.
            if (rowsStillArriving() || DetailFocusChain.exists(target, settledRows)) {
                var waited = 0
                // A press that arrived while the page was loading stops the
                // moment the load does. A press that arrived on a settled page
                // has nothing to wait FOR that this handler can see - the row is
                // there and the chip has not registered - so it spends the
                // budget, which is what gives that composition the frames it
                // needs. `tracedLoading` is the state the press ARRIVED in, so
                // the two reads cannot disagree.
                while (waited < RETURN_FOCUS_STEPS && (rowsStillArriving() || !tracedLoading)) {
                    delay(RETURN_FOCUS_DELAY_MS)
                    waited += 1
                }
                // The composition that landed the rows, not the one that made the
                // handler (see [awaitRowsThenMove]).
                val settled = latestRowPresence.value ?: presence
                // Whether the wait actually SPENT anything, so a press that fell
                // through with no steps taken does not report a wait it did not
                // make.
                tracedWaited = waited > 0
                val retried =
                    if (target == DetailRow.MEDIA && direction == DetailFocusDirection.DOWN) {
                        askMediaStrip(from)
                    } else {
                        askRow(target, fromColumn, from, direction, settled)
                    }
                tracedVia = retried.via.name.lowercase()
                tracedLanded = retried.landed
                tracedVerified = retried.verified
                tracedObserved = retried.observed
                if (retried.landed) return true
            }

            // F2 (2026-11-14): the row the press aimed at gets one more honest
            // attempt before the press is handed to the platform. The reported
            // cycle turned on this link - DOWN from the genres would not land the
            // tag rail, and the press ended on the overview's toggle, whose own
            // DOWN sent it back up to the genres. The first attempt runs while
            // the route is still being composed and its budget can be spent on
            // the wrong frame: the list had just been scrolled (up the page and
            // back), so the rail it aims at may have been between compositions
            // for every frame of it. The second attempt runs after the settle,
            // with a fresh reveal, and only for a press that is mid-page - a real
            // edge has nowhere to aim and is still consumed where it is.
            // NOT gated on an edge verdict. A target the chain found IS the proof
            // that this page has a row that way ([DetailFocusChain.nextRow] only
            // ever answers with a row it exists on), so a second, independent
            // presence read can never be allowed to call the press the end of the
            // page and skip the retry that follows. The two reads are one snapshot
            // here - `settledRows` - and that is the point: an edge verdict that
            // contradicts the row the press just aimed at is a bug, and this is
            // where it used to be able to happen.
            val secondAsk =
                if (target == DetailRow.MEDIA && direction == DetailFocusDirection.DOWN) {
                    askMediaStrip(from)
                } else {
                    askRow(target, fromColumn, from, direction, settledRows)
                }
            tracedVia = secondAsk.via.name.lowercase()
            tracedLanded = secondAsk.landed
            tracedVerified = secondAsk.verified
            tracedObserved = secondAsk.observed
            if (secondAsk.landed) return true

            // Nothing landed - not the row the press aimed at, not any row beyond
            // it - and this is where the press used to be swallowed with the
            // focus unmoved. Only the two real edges of the page may still do
            // that; every other press falls through to the platform's default
            // geometric search, which is a move the viewer can see, rather than a
            // key the page took and did nothing with (see
            // [fallThroughIfMidPage]).
            val fellThrough = fallThroughIfMidPage(from, direction, settledRows)
            if (fellThrough) awaitFrame()
            tracedVia = "geometry"
            tracedLanded = fellThrough
            tracedVerified = false
            tracedObserved = focusedRowNow ?: tracedObserved
            if (fellThrough) return true

            // F2 (2026-11-14): the fall-through NO LONGER ends on the overview's
            // toggle. It used to - "a mid-page DOWN still has one honest
            // landing" - and that arm is what closed the reported cycle: the
            // toggle is drawn INSIDE the list, below the genre chips, so a press
            // that lands there has moved DOWN a row but holds a stop whose own
            // DOWN climbs back UP to the genres. Two stops and no third: DOWN
            // from the genres reached no further than the toggle, and DOWN from
            // the toggle reached no further than the genres. The toggle is not a
            // landing for a DOWN press that has a row below it; the row below is
            // (see [DetailFocusChain.toggleDownRow] for the toggle's own press).
            //
            // A press at a REAL edge never reaches this line: the chain answers
            // null instead of a target and the move returns there, so the focus
            // stays where it is - unchanged. Reaching here means the page HAS a
            // row that way and nothing would take the focus, which is a miss to
            // name, not an edge to disguise as one.
            tracedVia = "blocked"
            return false
        } catch (cancelled: CancellationException) {
            // An OPPOSITE press cancels the move in flight ([startFocusMove]), and
            // a cancel is neither a landing nor an edge. It is still a line - the
            // press happened - and naming it is what stops a cancelled move being
            // read as "the chain had nowhere to go". Since the same-direction
            // press coalesces, this line now only ever follows a reversal.
            tracedVia = "cancelled"
            throw cancelled
        } finally {
            DetailTrace.note(
                "detail move $from $direction -> ${tracedTarget ?: "none"} " +
                    "landed=$tracedLanded verified=$tracedVerified via=$tracedVia " +
                    "observed=${tracedObserved?.name ?: "none"} " +
                    "loading=$tracedLoading waited=$tracedWaited"
            )
        }
    }

    LaunchedEffect(focusRepeatSerial) {
        if (focusRepeatSerial == 0) return@LaunchedEffect
        val repeatFrom = queuedFocusRepeatFrom ?: return@LaunchedEffect
        val repeatDirection = queuedFocusRepeatDirection ?: return@LaunchedEffect
        val repeatPresence =
            queuedFocusRepeatPresence ?: latestRowPresence.value ?: return@LaunchedEffect
        queuedFocusRepeatDirection = null
        queuedFocusRepeatFrom = null
        queuedFocusRepeatPresence = null
        startFocusMove(repeatFrom, repeatDirection, repeatPresence) {
            moveFocusVertical(repeatFrom, repeatDirection, 0, repeatPresence)
        }
    }

    /**
     * The key handler EVERY row of the page uses for its vertical presses; no
     * rail carries its own UP/DOWN logic any more.
     *
     * A press the chain can act on is consumed and handed to
     * [moveFocusVertical], which owns the (asynchronous) move: consuming it is
     * what stops the default search - and the rail's own focusRestorer, which
     * remembers the item it was last left on - from moving the focus a second
     * time.
     *
     * A DOWN the chain has no row for - the bottom of the page, where the Media
     * row is the last row painted - is consumed too, and goes NOWHERE: the
     * focus stays on the card or the strip the viewer is holding. The Media row
     * is terminal, so there is nothing below it to aim at, and throwing the
     * focus back up to the header PLAY from the bottom of a long page reads as
     * the D-pad having lost the viewer's place. UP never reaches that arm -
     * [DetailRow.HEADER] always exists and sits at the top, so an upward walk
     * always ends on it.
     *
     * [directions] is the set of presses this row answers. The episodes row
     * takes only DOWN; its UP belongs to the episode card, which owns the season
     * chip (see [focusSeasonChip]).
     */
    /**
     * A press that reached the end of the PAINTED page while its rows are still
     * arriving: wait for them, then ask the chain again with the presence that
     * landed.
     *
     * The field report: DOWN on a genre chip did nothing at all, on a title whose
     * sections were still coming in. The press was read as the bottom of the page
     * - the walk found no row below it because the page had not said it had one
     * yet - and consumed with the focus unmoved. Absence while loading is "not
     * yet", never an edge, so the press waits instead of dying, and a page that
     * genuinely has nothing that way still ends exactly where it did: on the row
     * the viewer is holding.
     */
    suspend fun awaitRowsThenMove(
        from: DetailRow,
        direction: DetailFocusDirection,
        column: Int,
        presence: DetailRowPresence
    ) {
        var waited = 0
        while (rowsStillArriving() && waited < RETURN_FOCUS_STEPS) {
            delay(RETURN_FOCUS_DELAY_MS)
            waited += 1
        }
        // The composition that landed the rows, not the one that made the
        // handler: this is the whole point of the wait.
        val settled = latestRowPresence.value ?: presence
        if (DetailFocusChain.nextRow(from, direction, settled) == null) {
            Log.i(
                TAG,
                "$from $direction stayed put after waiting: the page has no row that way"
            )
            return
        }
        if (!moveFocusVertical(from, direction, column, settled)) {
            // A row that arrived and still would not take the focus is the same
            // mid-page answer as any other - never a press that did nothing.
            fallThroughIfMidPage(from, direction, settled)
        }
    }

    fun detailRowVerticalFocus(
        row: DetailRow,
        column: Int,
        presence: DetailRowPresence,
        directions: Set<DetailFocusDirection> =
            setOf(DetailFocusDirection.UP, DetailFocusDirection.DOWN)
    ): (KeyEvent) -> Boolean = { keyEvent ->
        val direction = when {
            keyEvent.type != KeyEventType.KeyDown -> null
            keyEvent.key == Key.DirectionUp -> DetailFocusDirection.UP
            keyEvent.key == Key.DirectionDown -> DetailFocusDirection.DOWN
            else -> null
        }
        if (direction == null || direction !in directions) {
            false
        } else if (DetailFocusChain.nextRow(row, direction, presence) == null) {
            // The bottom of the chain. On a SETTLED page the press stops HERE:
            // the Media row is the last row the page paints, so a DOWN off its
            // cards is the end of the page and the focus stays on the card the
            // viewer is holding. Consumed like every other press this handler
            // owns, so the key is never handed to the default search - and not
            // moved either: being thrown back to the header PLAY from the bottom
            // of the page is the disorientation this arm used to cause.
            //
            // While the rows are still arriving, absence is not this answer: a
            // section below the viewer that has not landed yet reads exactly the
            // same as a page that ends here, and consuming it is the reported
            // dead press (see [awaitRowsThenMove]).
            if (rowsStillArriving()) {
                startFocusMove(row, direction, presence) {
                    awaitRowsThenMove(row, direction, column, presence)
                }
            }
            true
        } else {
            startFocusMove(row, direction, presence) {
                moveFocusVertical(row, direction, column, presence)
            }
            true
        }
    }

    /**
     * The vertical handler for the page's NON-RAIL focusables.
     *
     * The rails answer through [detailRowVerticalFocus], which reads the chain
     * for the row the press is standing on. The header's action buttons are not
     * rows and borrow a chain position; the overview's "View more" toggle owns
     * OVERVIEW now; and the season chips are one half of the EPISODES row, whose
     * DOWN has to stay inside the section instead of stepping to the row beneath
     * it. So the press is read
     * here, in one place, and [onUp] / [onDown] say what this surface's press
     * means. Consuming it is the point: left to the default search, each of the
     * three could be a press into empty space - a genre-less title has nothing
     * under the header to find - which the field reads as a dead remote.
     *
     * The toggle is the one user of this that has since moved to
     * [nonRailVerticalFocusWithDownOutcome]: keeping a DOWN it cannot place was
     * the other half of the reported trap there. The two others keep this
     * wrapper, and its contract is unchanged.
     */
    fun nonRailVerticalFocus(
        onUp: () -> Unit,
        onDown: () -> Unit
    ): (KeyEvent) -> Boolean = { keyEvent ->
        if (keyEvent.type != KeyEventType.KeyDown) {
            false
        } else {
            when (keyEvent.key) {
                Key.DirectionUp -> {
                    onUp()
                    true
                }

                Key.DirectionDown -> {
                    onDown()
                    true
                }

                else -> false
            }
        }
    }

    /**
     * [nonRailVerticalFocus] for the one surface whose DOWN can be answered or
     * NOT: the overview's "View more" toggle.
     *
     * Every other user of the wrapper above has a landing it can always ask for
     * (the header's PLAY, the season chips' own section), so keeping the key is
     * right for them and their contract is unchanged. The toggle asks instead:
     * since 2026-11-21 the strip is always painted directly under it, so the
     * answer is normally "kept" - but the question is still asked rather than
     * assumed, because that is the rule the whole chain is built on.
     *
     * So this variant asks [onDown] whether the press was the page's to keep. It
     * answers synchronously, at press time, because the move itself is
     * asynchronous: what it decides is whether the page HAS somewhere to put the
     * press (see [DetailFocusChain.toggleDownIsConsumed]). Once the move starts,
     * [moveFocusVertical] already hands an unlandable press to the platform's
     * search, so a kept press can never end unmoved without the platform having
     * been asked - which is the rule the whole chain is built on.
     */
    fun nonRailVerticalFocusWithDownOutcome(
        onUp: () -> Unit,
        onDown: () -> Boolean
    ): (KeyEvent) -> Boolean = { keyEvent ->
        if (keyEvent.type != KeyEventType.KeyDown) {
            false
        } else {
            when (keyEvent.key) {
                Key.DirectionUp -> {
                    onUp()
                    true
                }

                Key.DirectionDown -> onDown()

                else -> false
            }
        }
    }

    /**
     * DOWN out of a header action button: the chain's DOWN out of HEADER, aimed
     * by this button's COLUMN in the action row.
     *
     * The buttons carry no row of their own - HEADER is a DESTINATION in the
     * chain (UP out of the genre chips lands on PLAY), and its own DOWN had never
     * been asked. Left to the default search that press found the genre chips on
     * a title with genres and NOTHING on one without them, which is the reported
     * dead DOWN on the page's most-used control. Borrowing HEADER's position is
     * the smallest honest answer: the chain walks to the first row this page
     * actually has (genres, else tags, else the episode section, else the cast),
     * and every chip rail is entered by COLUMN exactly as it is from the genres.
     *
     * The handler lives on the BUTTONS, not on the row: a row-level handler sees
     * no column (the network rail's own lesson), and the column is what decides
     * which chip the press lands on.
     *
     * UP is GIVEN BACK, not consumed (2026-11-21): "can we make up press from
     * topmost buttons on detail bring up the top menu". The action row is the
     * top of the page and nothing above it is focusable, so the press has no
     * step to take here - and the app shell already answers exactly that press:
     * its bubble-phase handler runs the default search and, when it finds
     * nothing (which from this row it cannot), raises the TV top bar (see
     * [com.kennyb1201.kbstream.ui.components.TvTopBarOverlay]).
     *
     * Consuming it here was the reason the bar never appeared from this page:
     * a screen that keeps a dead Up is a screen the shell never gets to answer.
     * The alternative - a private copy of the bar's summon inside this screen -
     * would have meant a second route to the same window, and the shell's is the
     * one that also serves SEARCH / TV GUIDE / LIBRARY / SETTINGS from every
     * other screen.
     *
     * The press is traced before it is released so a paste can tell "the shell
     * was asked" from "the key handler ate it", the same distinction the strip's
     * DOWN trace exists for.
     */
    fun headerActionVerticalFocus(
        column: Int,
        presence: DetailRowPresence
    ): (KeyEvent) -> Boolean = { keyEvent ->
        if (keyEvent.type != KeyEventType.KeyDown) {
            false
        } else {
            when (keyEvent.key) {
                Key.DirectionUp -> {
                    DetailTrace.note("detail header UP -> top bar")
                    false
                }

                Key.DirectionDown -> {
                    startFocusMove(DetailRow.HEADER, DetailFocusDirection.DOWN, presence) {
                        moveFocusVertical(
                            DetailRow.HEADER,
                            DetailFocusDirection.DOWN,
                            column,
                            presence
                        )
                    }
                    true
                }

                else -> false
            }
        }
    }

    /**
     * The season posters' vertical press.
     *
     * Both directions are the chain's moves now (spec 2026-12-17, F1.3): the
     * painted order puts the episode-order row ABOVE the posters, then the
     * season posters (EPISODES), then the episode cards below. So UP leaves
     * through the chain (EPISODE_ORDER when the show has alternate orders, else
     * the row above - tabs in the Episodes tab), and DOWN goes to the next
     * chain row, EPISODE_CARDS, whose landing asks [focusEpisodeCard] and never
     * a season poster (a poster that is already focused must not answer the
     * press as "landed"). Any landing failure falls through through
     * [moveFocusVertical]'s own [fallThroughIfMidPage] path, so the press never
     * does nothing.
     */
    fun seasonChipVerticalFocus(presence: DetailRowPresence): (KeyEvent) -> Boolean =
        nonRailVerticalFocus(
            onUp = {
                startFocusMove(DetailRow.EPISODES, DetailFocusDirection.UP, presence) {
                    moveFocusVertical(
                        DetailRow.EPISODES,
                        DetailFocusDirection.UP,
                        0,
                        presence
                    )
                }
            },
            onDown = {
                startFocusMove(DetailRow.EPISODES, DetailFocusDirection.DOWN, presence) {
                    moveFocusVertical(
                        DetailRow.EPISODES,
                        DetailFocusDirection.DOWN,
                        0,
                        presence
                    )
                }
            }
        )

    /**
     * The overview's "View more" toggle: the first focusable row inside the
     * Details tab, directly under the strip.
     *
     * UP is the strip, which is the fixed row above the tab content. DOWN is
     * the next row inside Details (the tag rail, then the network/production
     * rails) or, when the tab has only its leaf fact and rating cards, the
     * platform's geometric search.
     *
     * The reported trap: "DOWN does nothing after going up" (Dark Marvels).
     * The handler asked the chain with the [presence] it was COMPOSED with - the
     * overview item draws before the seasons stream in, so that list said the
     * page had no rows below, the chain answered null, and the press was
     * consumed regardless. The press is now answered with the rows the page has
     * NOW ([latestRowPresence], the captured presence being only the fallback
     * for a press that arrives before anything has landed), and it is kept only
     * when that answer has somewhere to go
     * ([DetailFocusChain.toggleDownIsConsumed]).
     */
    fun overviewToggleVerticalFocus(presence: DetailRowPresence): (KeyEvent) -> Boolean =
        nonRailVerticalFocusWithDownOutcome(
            // F1b: the same rule as the chain's head arm above, for the one
            // surface that owns the first content row: the toggle consumed its
            // UP unconditionally, so a landing that failed left the key taken
            // and the focus on the toggle. The search is started here because
            // the key is already ours (F1c) - UP from the toggle finds the
            // strip above it.
            onUp = {
                // The strip, in the chain's own terms (2026-11-22). The
                // toggle has its own OVERVIEW row immediately below TABS, so
                // UP is the strip rather than the genre chips above it.
                startFocusMove(DetailRow.OVERVIEW, DetailFocusDirection.UP, presence) {
                    val rows = latestRowPresence.value ?: presence
                    val target =
                        DetailFocusChain.nextRow(
                            DetailRow.OVERVIEW,
                            DetailFocusDirection.UP,
                            rows
                        ) ?: DetailRow.HEADER
                    val landed =
                        focusRow(target, 0, DetailRow.OVERVIEW, DetailFocusDirection.UP, rows) ||
                            focusTopOfPage("toggle-up")
                    // E3: the toggle's own outcome, readable without the move
                    // line.
                    DetailTrace.note("detail toggle UP -> $target landed=$landed")
                }
            },
            onDown = {
                val rows = latestRowPresence.value ?: presence
                if (!DetailFocusChain.toggleDownIsConsumed(rows, rowsStillArriving())) {
                    // Nothing below and nothing still arriving: hand the press
                    // back to the platform's search rather than taking a key
                    // that cannot move.
                    false
                } else {
                    startFocusMove(DetailRow.OVERVIEW, DetailFocusDirection.DOWN, rows) {
                        val target = DetailFocusChain.nextRow(
                            DetailRow.OVERVIEW,
                            DetailFocusDirection.DOWN,
                            rows
                        )
                        val landed =
                            (target != null &&
                                focusRow(
                                    target,
                                    0,
                                    DetailRow.OVERVIEW,
                                    DetailFocusDirection.DOWN,
                                    rows
                                )) ||
                                focusByGeometry(DetailFocusDirection.DOWN)
                        DetailTrace.note(
                            "detail toggle DOWN -> ${target?.name ?: "geometry"} " +
                                "landed=$landed"
                        )
                    }
                    true
                }
            }
        )

    /**
     * DOWN out of the Media row's tab strip: the card of the page that is
     * active in the column the viewer last held ([lastMediaCardColumn]), not
     * column 0 - a viewer who stepped UP out of the fifth card expects the
     * DOWN back to return to it.
     *
     * Asked for directly first, because the cards are laid out immediately
     * under the strip - and then through the same reveal every other rail uses,
     * for the case where the scroll has put the row out of composition (see
     * [revealAndFocusChipColumn]).
     *
     * The remembered column needs no bounds check of its own: the column rule
     * clamps to the rail's own last card (a page with fewer cards than the one
     * the column was remembered on), and the second ask covers the other way a
     * direct request can miss - the remembered slot being the one card the
     * scroll has not composed yet, while the first card is there.
     */
    suspend fun focusFirstMediaCard(): Boolean {
        if (focusChipColumn(MEDIA_ROW_KEY, lastMediaCardColumn)) return true
        if (lastMediaCardColumn != 0 && focusChipColumn(MEDIA_ROW_KEY, 0)) return true
        // Anchored on the STRIP, not on the cards row. This arm runs with the
        // viewer standing on the strip, so the strip's own index is a hint the
        // reveal can actually use - and the cards are the list item directly
        // under it. Anchored on the cards' key the hint collapsed to 0 whenever
        // that row had scrolled out of composition, and [revealRail] only
        // searches its window of eight either side of the hint, so on a long
        // page (a title with a dozen reviews above the row) the media cards at
        // index ~20 were out of reach and DOWN off the strip did nothing at
        // all.
        // F3: answers whether the last resort landed - all three attempts can
        // miss when the cards row will not come back into composition, and the
        // caller now falls through to the geometric search on that answer.
        return revealAndFocusChipColumn(MEDIA_ROW_KEY, MEDIA_STRIP_KEY, lastMediaCardColumn)
    }

    /**
     * The Media row's tab strip: LEFT/RIGHT walk the pages of the row, DOWN
     * steps into the cards of the page that is now active, and UP is the
     * chain's press out of the row - the review rail above it, or More Like
     * This on a title with no reviews.
     *
     * A tab strip is a row inside a row, which is the one shape the page's
     * chain does not model ([DetailRow.MEDIA] is a single row as far as the
     * handoff between rows goes), so the rails inside it are traded between
     * here rather than by [DetailFocusChain]. That is also why the strip reads
     * the chain for UP alone: a DOWN belongs to the cards under it, not to the
     * row below.
     *
     * Every press is consumed, LEFT/RIGHT included: there is no second tab node
     * for the default search to find, and a LEFT that fell through to it would
     * walk the focus out of the row entirely.
     */
    fun mediaStripFocus(
        tabs: List<MediaTab>,
        activeIndex: () -> Int,
        onActiveIndex: (Int) -> Unit,
        onFocusContent: () -> Unit,
        presence: DetailRowPresence
    ): (KeyEvent) -> Boolean = { keyEvent ->
        val step = when (keyEvent.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            else -> 0
        }
        when {
            keyEvent.type != KeyEventType.KeyDown -> false
            step != 0 -> {
                onActiveIndex(DetailMediaRow.switched(activeIndex(), step, tabs.size))
                true
            }
            keyEvent.key == Key.DirectionDown -> {
                onFocusContent()
                true
            }
            else -> detailRowVerticalFocus(
                DetailRow.MEDIA,
                // The column the section remembers, not 0: coming DOWN out of
                // the More Like This rail, this press has to be able to give
                // back the column it arrived on.
                lastMediaCardColumn,
                presence,
                setOf(DetailFocusDirection.UP)
            )(keyEvent)
        }
    }

    /**
     * A card of the Media row: UP returns to the row's tab strip, and DOWN is
     * the chain's press out of the row - which here IS the bottom of the page:
     * the handler delegates DOWN to [detailRowVerticalFocus] for MEDIA, and a
     * page with nothing below that row consumes the press and stays on the card
     * rather than landing on the header PLAY (F6).
     * LEFT/RIGHT are the lazy row's own and are left alone.
     *
     * UP belongs to the row rather than to the chain because it is about the
     * strip, not about the row above: a viewer on a trailer who presses UP means
     * the tabs, and the collection rail is one press further out (see
     * [mediaStripFocus]). DOWN hands over the card's COLUMN like every other
     * card rail here, so a return press lands on the card above the one it was
     * aimed at rather than on whichever card the rail was last left on.
     */
    fun mediaCardFocus(
        index: Int,
        onFocusStrip: () -> Unit,
        presence: DetailRowPresence
    ): (KeyEvent) -> Boolean = { keyEvent ->
        if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionUp) {
            // The card the viewer is leaving IS the column the strip owes them
            // on the way back down (see [lastMediaCardColumn]). Recorded here
            // as well as when a card takes focus, so the round trip through
            // the strip is exact for a card that got the focus without a focus
            // event of its own.
            lastMediaCardColumn = index
            onFocusStrip()
            true
        } else {
            detailRowVerticalFocus(
                DetailRow.MEDIA,
                index,
                presence,
                setOf(DetailFocusDirection.DOWN)
            )(keyEvent)
        }
    }

    /**
     * Opens a title's trailer in the fullscreen player.
     *
     * The resolve (InnerTube → NewPipe → Piped, with its caches) stays in
     * `data.youtube.TrailerPlayerLauncher`; the INTENT that starts the player
     * lives here, in the UI layer that owns it. Building it used to happen
     * inside the data object, which is what made `data/` import
     * `ui.player.NativePlayerActivity` - a data-layer type reaching into an
     * Activity it cannot launch without a Context anyway.
     */
    /**
     * The player launch for a resolved trailer source.
     *
     * `stream_headers` carries the User-Agent of the YouTube client the
     * googlevideo URL was signed for: that host only serves a signed URL to
     * that UA, and the fullscreen player applies the header over its own
     * default. Null for NewPipe/Piped sources.
     */
    // The intent shape now lives beside its phone caller (see
    // DetailTrailerLaunch), so the two form factors cannot file a trailer two
    // different ways.
    fun trailerPlayerIntent(
        context: Context,
        source: PlayableSource,
        videoId: String,
        titleName: String? = null,
        videoName: String? = null
    ): Intent =
        DetailTrailerLaunch.intent(
            context,
            source,
            videoId,
            titleName = titleName,
            videoName = videoName
        )

    /**
     * Plays ONE of the title's videos, which is what the [DetailRow.MEDIA]
     * row's cards ask for: a card plays the video it shows, and the header
     * button plays its own pick through the same call (below).
     *
     * Delegated, not re-implemented: this used to resolve and launch on its own,
     * line for line the same as the shared launch, under a different log tag - so
     * the same failure was findable only by its spelling, and a future fix to the
     * shared path (a user-visible failure, say) would silently miss this screen.
     * The phone's Media row has always called the shared one.
     *
     * Why the TV still opens the FULLSCREEN player here while the phone plays an
     * inline hero trailer on Detail is a deliberate split, not an oversight: a
     * leanback detail page has focus traversal over its rows and no autoplaying
     * media region, and the fullscreen player is where a TV viewer already
     * expects a trailer to run (the same player the TRAILERS tab uses). The
     * phone's inline owner follows the other convention - autoplay after the
     * hero dwell, retry in place - because its Detail header is a video surface.
     * Converging them means porting the inline owner onto leanback focus rules;
     * until then this is the documented shape, and a mid-stream death here is
     * handled by the player's own single-class resume (see TrailerPlayerLauncher).
     */
    fun playTrailer(context: Context, video: TmdbVideo?) {
        // The title travels with the trailer so the player names it after the
        // title instead of showing the bare word (2026-12-07).
        DetailTrailerLaunch.play(
            context,
            scope,
            video,
            imdbId = detailImdbId,
            tmdbId = tmdbDetail?.id,
            type = normalizedType,
            titleName = tmdbDetail?.title ?: tmdbDetail?.name,
            // One funnel for the header button and the media-row cards: a
            // playable video whose resolve dies says so in the screen's own
            // channel, the way a title that cannot be resolved already does.
            // The UNAVAILABLE badge only covers videos the player cannot open
            // at all (see MediaThumbCard) - this is the one it promised to play.
            onFailure = {
                feedback.show(
                    text = context.getString(R.string.detail_couldnt_play_trailer),
                    isError = true
                )
            }
        )
    }

    /** The header button's trailer: the one pick its label was built from. */
    fun playTrailer(context: Context) {
        playTrailer(context, trailerVideo)
    }

    /**
     * Plays a Themes card's video (spec 2026-11-13).
     *
     * No resolve: the URL AnimeThemes gave is the file. It goes through the
     * shared one-off launch, which carries no title identity into the player, so
     * a theme is a viewing rather than a playback session - no history row, no
     * resume point, no Continue Watching card (S4).
     */
    fun playTheme(context: Context, card: MediaCardItem) {
        DetailTrailerLaunch.playUrl(context, card.themeVideoUrl, card.title)
    }

    val loadedMeta = meta
    when {
        // A Continue Watching / Up Next deep link opens this screen only to
        // hand the player the title's backdrop/overview/cast - it auto-plays
        // the moment metadata lands, so the detail page itself is never
        // actually seen. A centered spinner on black for that whole load
        // reads as a stalled playback, and the spinner means "the video is
        // buffering" everywhere else in the app, so this open shows the same
        // loading splash the player uses instead (backdrop + pulsing
        // clearlogo, or the name when there is no logo art). An ordinary
        // detail open keeps the plain spinner.
        isLoading && initialTarget != null -> {
            // The poster is deliberately NOT used as a backdrop fallback: a
            // portrait stretched full-screen reads as a zoomed, wrong
            // backdrop. No widescreen art keeps the dark splash + pulsing
            // logo, exactly like the player's own first load.
            AutoPlayLoadSplash(
                backdropUrl = initialBackdrop,
                clearLogoUrl = initialClearLogo,
                title = upNextDisplayTitleOrNull(initialTarget.displayName)
                    ?: UNKNOWN_SHOW_NAME,
                // The splash is the cover for this title's playback, so it
                // honors the still the viewer chose for it (see ImageOverrides).
                tmdbId = overrideTmdbId
            )
        }

        isLoading -> {
            // The app's one status card (spinner + word), the same shape the
            // browse screens show while they load. This page had its own
            // hand-rolled centered spinner, one screen away from the card.
            KBStatusMessage(loading = true, message = KB_STATUS_LOADING)
        }

        error != null -> {
            // Was a bare Text("Error: ...") in a Box with no color at all, so
            // it inherited the tv theme's default bright content color and
            // sat against the left edge while every sibling screen showed a
            // centered card.
            //
            // The retry is the reason DetailViewModel.isFreshDetailLoad treats
            // a failed load as never-fresh ("the error screen has to be able to
            // retry"): without it a load that died was a dead end you had to
            // back out of and re-open -- and on a Continue Watching deep link,
            // back out of entirely. Bumping the tick re-runs the two load
            // effects above, which is exactly what re-opening the screen does.
            KBStatusMessage(
                message = "Error: $error",
                onRetry = { detailRetryTick++ }
            )
        }

        loadedMeta != null -> {
            val m = loadedMeta

            // The name this screen prints and copies into every play target:
            // the meta's own name, then TMDB's, with any raw internal id
            // rejected at each rung (see upNextDisplayTitleOrNull). This
            // screen is the producer the player's Up Next panel reads its
            // show title from, so an id that got past here used to surface
            // there - and ride every autoplay after it.
            val displayName = remember(m, tmdbDetail?.name, tmdbDetail?.title) {
                detailDisplayName(
                    metaName = m.name,
                    tmdbName = tmdbDetail?.name,
                    tmdbTitle = tmdbDetail?.title,
                    hasArtwork = !m.poster.isNullOrBlank()
                )
            }

            // THE KEYWORDS ROW IS DROPPED ON A KIDS PROFILE (spec 2026-11-18,
            // F2). A keyword is a content descriptor, not a label, and this
            // title passed the ceiling - so it is one of each of its keywords'
            // titles, and vetting the row the way collections are vetted would
            // clear every chip on it. The names themselves are the leak. The
            // search rail's own keywords are vetted by their titles instead
            // (TmdbRepository.kidsFilterKeywords), where that rule does work.
            val keywords = remember(tmdbDetail?.keywords, kidsCeiling) {
                if (kidsCeiling != null) {
                    emptyList()
                } else {
                    tmdbDetail?.keywords?.list().orEmpty().distinctBy { it.id }
                }
            }

            // The title's own description, with TMDB's richer text replacing
            // the add-on's when it lands. It is the first item of the Details
            // tab, not a fixed header block (2026-11-22).
            val overviewText = remember(tmdbDetail?.overview, m.description) {
                tmdbDetail?.overview
                    ?.takeIf { it.isNotBlank() }
                    ?: m.description
            }
            LaunchedEffect(overviewText) {
                // A new text has to earn its toggle again; the Details item
                // republishes the measured answer when it composes.
                overviewToggleAvailable = false
            }

            // The rows this page actually paints, in one place: the chain
            // ([DetailFocusChain]) reads these and nothing else, and every field
            // is the same expression that renders its row below - so "the row
            // exists" and "the row is on screen" cannot drift apart.
            // Remembered above the rails: these used to be de-duplicated inside
            // each rail's itemsIndexed argument, i.e. on every re-execution of
            // the list content lambda, allocating a new list for a value that
            // only changes when the detail does.
            val networks = remember(tmdbDetail?.networks) {
                tmdbDetail?.networks.orEmpty().distinctBy { it.id }
            }
            val companies = remember(tmdbDetail?.productionCompanies) {
                tmdbDetail?.productionCompanies.orEmpty().distinctBy { it.id }
            }
            // The genre chips live in the fixed header above the list and the
            // review rail is the section between More Like This and the Media
            // row; both are read here - with the same expression that renders
            // them - so their presence in the chain means "on screen", exactly
            // like every other row's.
            val reviewContext = LocalContext.current
            val rawReviews = remember(
                allReviews,
                tmdbDetail?.reviews,
                reviewListPublished,
                reviewFilteredCount,
                spoilerFreeRevision
            ) {
                val source = if (reviewListPublished) {
                    allReviews
                } else {
                    allReviews.ifEmpty {
                        val target = ReviewLanguageRules.targetLanguage(
                            AppPreferences.getAppLanguage(reviewContext)
                        )
                        val englishOnly = AppPreferences.getBrowseEnglishOnly(reviewContext)
                        ReviewLanguageRules.filterReviews(
                            tmdbDetail?.reviews?.results.orEmpty(),
                            target,
                            englishOnly
                        ).kept
                    }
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
            // A4: the header counts the painted post-filter cards (visible
            // window of the post-filter loaded list).
            val reviewPostFilterCount = rawReviews.size
            val reviewCountTotal = maxOf(reviewTotalCount, rawReviews.size)
            val anyReviewLoading = tmdbReviewLeg.loading || traktReviewLeg.loading
            val anyReviewFailed = tmdbReviewLeg.failed || traktReviewLeg.failed
            val reviewLegsPending =
                (!tmdbReviewLeg.loaded && !tmdbReviewLeg.failed) ||
                    (!traktReviewLeg.loaded && !traktReviewLeg.failed)
            fun captureReviewAnchorForUserAction() {
                val focused = reviewFocusedId?.takeIf { id ->
                    reviews.any { it.id == id }
                }
                val visible = reviewsRowState.layoutInfo.visibleItemsInfo
                    .firstOrNull { info ->
                        (info.key as? String)?.startsWith("review:") == true
                    }
                    ?.key as? String
                reviewAnchorId = focused ?: visible?.removePrefix("review:")
                reviewAnchorScrollPending = reviewAnchorId != null
            }
            fun focusReviewRailEntry() {
                scope.launch {
                    if (!focusChipColumn(REVIEWS_ROW_KEY, 0)) {
                        revealAndFocusChipColumn(REVIEWS_ROW_KEY, "reviews-header", 0)
                    }
                }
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
                        runCatching { reviewsRowState.scrollToItem(index) }
                        ReviewsTrace.noteAnchor(index = index, scroll = 0)
                    }
                }
                reviewAnchorScrollPending = false
            }
            // Whether this profile can post a review (spec 2026-11-29, E2/F5).
            // Read once per page composition: the tile is honest either way, and
            // returning from the connect page rebuilds the page, which is what
            // re-reads the token it just wrote.
            val composeConnected = remember {
                runCatching {
                    viewModel.traktRepository.isConfigured() &&
                        viewModel.traktRepository.hasToken()
                }.getOrDefault(false)
            }
            val hasProductionRow = companies.isNotEmpty()
            val hasNetworkRow = normalizedType == "series" && networks.isNotEmpty()
            val hasCollectionRow = collectionParts.isNotEmpty()
            val hasMoreLikeThisRow = recommendations.isNotEmpty()
            // The Media row is painted LAST, under More Like This (see the
            // LazyColumn below and [DetailRow.MEDIA]).
            val hasMediaRow = mediaTabs.isNotEmpty()
            val ratingsBindings = rememberRatingsGridBindings(
                detailKey = detailKey,
                summaries = tmdbDetail?.seasons.orEmpty(),
                episodeRatings = episodeRatings,
                episodeMalRatings = episodeMalRatings,
                episodes = episodes,
                vmLoadedSeason = vmLoadedSeason,
                ratingsSeasonEpisodes = ratingsSeasonEpisodes,
                ratingsSeasonLoading = ratingsSeasonLoading,
                ratingsSeasonFailed = ratingsSeasonFailed,
                ratingsSeasonLoaded = ratingsSeasonLoaded,
                today = today,
                kidsBlocked = kidsBlocked
            )
            val ratingsEpisodesBySeason = ratingsBindings.episodesBySeason
            val ratingsColumns = ratingsBindings.columns
            val ratingsSource = ratingsBindings.source
            val ratingsHasScores = ratingsBindings.hasScores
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
            // Watch-provider cluster in the fixed hero header: filtered for kids
            // (no Rent/Buy) and shown as soon as the answer lands, with no list
            // insertion and no focus involvement (spec 2026-12-17, F1/F3).
            val visibleWatchProviders = remember(watchProviders, kidsCeiling) {
                watchProviders
                    ?.let { if (kidsCeiling != null) it.forKids() else it }
                    ?.takeIf { it.hasProviders() }
            }

            // F1.5 (2026-12-17): an async episode-order arrival inserts a row
            // ABOVE the season posters. It must never move focus. If the
            // insertion pushes the focused episode row down, compensate the
            // outer list scroll by the shift (capped at the inserted row's own
            // height) so the focused poster/card stays where the viewer left
            // it. The keyed LazyColumn already preserves the node in most
            // cases; measuring the before/after offset means we only scroll
            // when content actually moved.
            val episodeOrderRowRendered =
                activeTab == DetailTab.EPISODES &&
                    normalizedType == "series" &&
                    seasons.isNotEmpty() &&
                    episodeOrders.size > 1
            var orderInsertionAnchor by remember(type, id) {
                mutableStateOf<Pair<String, Int>?>(null)
            }
            LaunchedEffect(episodeOrderRowRendered, focusedRowNow) {
                if (!episodeOrderRowRendered) {
                    val focusedKey = when (focusedRowNow) {
                        DetailRow.EPISODES -> SEASON_ROW_KEY
                        DetailRow.EPISODE_CARDS -> EPISODES_ROW_KEY
                        else -> null
                    }
                    orderInsertionAnchor = focusedKey?.let { key ->
                        detailListState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.key == key }
                            ?.let { key to it.offset }
                    }
                    return@LaunchedEffect
                }
                val anchor = orderInsertionAnchor ?: return@LaunchedEffect
                orderInsertionAnchor = null
                val (focusedKey, beforeOffset) = anchor
                var afterOffset: Int? = null
                var insertedHeight = 0
                var attempts = 0
                while (attempts < 3 && (afterOffset == null || insertedHeight <= 0)) {
                    awaitFrame()
                    val focusedItem = detailListState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.key == focusedKey }
                    val orderItem = detailListState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.key == EPISODE_ORDER_ROW_KEY }
                    if (focusedItem != null && orderItem != null) {
                        afterOffset = focusedItem.offset
                        insertedHeight = orderItem.size
                    }
                    attempts++
                }
                val settledAfter = afterOffset ?: return@LaunchedEffect
                val shift = settledAfter - beforeOffset
                if (shift > 0 && insertedHeight > 0) {
                    runCatching {
                        detailListState.scrollBy(
                            shift.coerceAtMost(insertedHeight).toFloat()
                        )
                    }
                }
            }
            val pageRowPresence = DetailRowPresence(
                hasGenreRow = genreChips.any { it.navigable },
                // The overview's toggle is the first row inside Details:
                // whether it EXISTS is the overflow measurement the block
                // publishes, and DetailTabChain.rowPresence exposes it only
                // while Details is the active tab.
                hasOverviewRow = overviewToggleAvailable,
                hasKeywordsRow = keywords.isNotEmpty(),
                hasEpisodesRow = normalizedType == "series" && seasons.isNotEmpty(),
                hasEpisodeOrderRow = episodeOrders.size > 1,
                hasEpisodeCardsRow = normalizedType == "series" && seasons.isNotEmpty(),
                hasRatingsGridRow = normalizedType == "series" && seasons.isNotEmpty(),
                hasPeopleRow = hasPeopleRow,
                hasNetworkRow = hasNetworkRow,
                hasProductionRow = hasProductionRow,
                // The reviews section no longer disappears when the rail is
                // empty: the "Write a review" tile lives there (spec
                // 2026-11-29, E2/F5), so the row exists for every title - which
                // is what lets DOWN from More Like This reach it.
                hasReviewsRow = true,
                hasCollectionRow = hasCollectionRow,
                hasMoreLikeThisRow = hasMoreLikeThisRow,
                hasMediaRow = hasMediaRow
            )

            // ── The tabs those rows live in (see [DetailTabs]) ───────────────
            //
            // The strip is NOT decided here any more (spec 2026-11-21, rule 3).
            // `availableTabs` is the title's stable answer, read once at screen
            // scope; these rows decide only what a press may LAND on. There is
            // deliberately no effect that moves `activeTab` when a section
            // lands: a tab the payload could add or remove was a tab that could
            // rebuild itself under the focused pill, and the eight restarting
            // `HEADER -> GENRE -> TABS` cycles in the field paste were exactly
            // that. A viewer's own choice is still theirs; the default was
            // already applied before the first composition.

            // The rows of the SELECTED tab, in the shape the vertical chain
            // reads: everything outside the tab answers absent, so a press
            // inside a tab can never walk into a row painted in another one.
            val detailRowPresence = remember(activeTab, pageRowPresence) {
                DetailTabChain.rowPresence(activeTab, pageRowPresence)
            }

            // The rows this page has, published for the presses that outlive a
            // composition: a wait for a still-arriving section has to re-ask the
            // chain with the presence that LANDED, not the one the handler was
            // made with (see [awaitRowsThenMove]).
            SideEffect {
                latestPageRowPresence.value = pageRowPresence
                latestRowPresence.value = detailRowPresence
            }

            // The title's art, in two shapes, because two consumers want
            // different things from it.
            //
            // [backdropArtUrl] is WIDESCREEN art only: TMDB's w1280 still,
            // the rung that matches this surface's 1280x720 decode, else the
            // add-on's own backdrop - fanart etc. from
            // the meta provider, and when no add-on answered, the fallback meta
            // was built from TMDB itself, so this still lands on TMDB art. This
            // is the copy handed on to the player's loading splash, and the
            // only value the COVER splash may draw: the poster rungs below are
            // a PORTRAIT, and the splash fills the whole frame, so a poster
            // there is the zoomed, wrong still this screen's own loading splash
            // already refuses to show.
            //
            // [backdropUrl] is that plus the poster rungs, for the two surfaces
            // that only need SOMETHING behind the title and have no widescreen
            // art to fall back on: this screen's hero, and the hand-off to the
            // player.
            val backdropArtUrl = remember(tmdbDetail?.backdropPath, m.background) {
                tmdbDetail?.backdropPath?.let {
                    // The hero decodes at 1280x720, so `/original` only bought
                    // extra download bytes and disk-cache pressure (perf audit,
                    // detail #4). w1280 is the matching rung.
                    TmdbRepository.BACKDROP_BASE + it
                }
                    ?: m.background
            }

            // fanart's background, ONLY where nothing above answered (F5): the
            // same TMDB-first ladder, one rung lower. TMDB-first is the
            // invariant - a title with a TMDB backdrop never reaches this call at
            // all, so it cannot change what a title with art looks like. A
            // failed lookup is a null answer and the ladder falls straight
            // through to the poster rungs, exactly as before.
            var fanartBackdropUrl by remember { mutableStateOf<String?>(null) }
            val fanartBackdropContext = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(backdropArtUrl, tmdbDetail?.id, normalizedType) {
                if (backdropArtUrl != null) {
                    fanartBackdropUrl = null
                    return@LaunchedEffect
                }
                val artId = tmdbDetail?.id
                if (artId == null) return@LaunchedEffect
                val isMovie = normalizedType == "movie"
                val fanartTwin = if (isMovie) {
                    artId
                } else {
                    runCatching {
                        com.kennyb1201.kbstream.data.tmdb.TmdbRepository
                            .getInstance(fanartBackdropContext)
                            .resolveTvdbId(artId, "series")
                    }.getOrNull()
                }
                fanartBackdropUrl = com.kennyb1201.kbstream.data.fanart.FanartArtRepository
                    .getInstance(fanartBackdropContext)
                    .backdrop(
                        kind = if (isMovie) {
                            com.kennyb1201.kbstream.data.fanart.FanartKind.Movie
                        } else {
                            com.kennyb1201.kbstream.data.fanart.FanartKind.Tv
                        },
                        id = fanartTwin,
                        // The hero is the whole screen: ask for the 4K set,
                        // and take a 1080p one when that is all fanart has.
                        want4k = true
                    )
            }

            val backdropUrl = remember(backdropArtUrl, fanartBackdropUrl, tvdbArt, m, initialPoster) {
                backdropArtUrl
                    ?: fanartBackdropUrl
                    // F4/F16: TVDB artwork is the LAST rung, only after TMDB and Fanart.
                    ?: tvdbArt?.background?.takeIf { it.isNotBlank() }
                    ?: tvdbArt?.banner?.takeIf { it.isNotBlank() }
                    ?: m.poster
                    ?: initialPoster
            }

            // Hand the resolved still up as soon as it exists, exactly as the
            // clearlogo above is handed up. Without it the cover splash has no
            // way to learn this value: MainActivity paints it from the deep
            // link's own art, which for a Continue Watching / Up Next card is
            // the history row's - usually empty - backdrop.
            LaunchedEffect(backdropArtUrl) {
                backdropArtUrl?.takeIf { it.isNotBlank() }?.let(onBackdropResolved)
            }

            // What the HERO draws: the still the viewer chose for this page when
            // they chose one, and [backdropUrl] otherwise (see ImageOverrideArt).
            // Only the hero: a still picked for this page is not a choice about
            // the streams screen or the player's loading splash, which have
            // their own - and those keep the art the route carries.
            val heroBackdropUrl = remember(backdropUrl, overridePaths, overrideTmdbId) {
                imageOverrideBackdropUrl(
                    paths = overridePaths,
                    tmdbId = overrideTmdbId,
                    screen = ImageOverrides.SCREEN_DETAIL,
                    fallbackUrl = backdropUrl
                )
            }

            // The hero decodes at 1280x720. Its source URL is still the
            // full-resolution one (the same value is handed to the player's
            // splash, which really does fill the frame), so swap only the size
            // segment on the way into Coil - the bytes the hero throws away
            // after decoding are the ones this removes.
            val heroDrawBackdropUrl = remember(heroBackdropUrl) {
                TmdbRepository.backdropAtWidth(heroBackdropUrl)
            }

            val context = LocalContext.current

            val playLabel: String

            // Builds this screen's play target for a root id the CALLER
            // supplies: the screen's own `streamRootId` for the target painted
            // here, or the root a play press waited for - which is a different
            // id while the TMDB external-ids lookup is still in flight, and the
            // one that has to name the request (see
            // DetailViewModel.awaitStreamRootId).
            val playTargetFor: (String) -> StreamsTarget
            val playTarget: StreamsTarget

            // Two ways a viewer can ask to start over, and both win over the
            // saved progress the target would otherwise resume from: Home's
            // Continue Watching row opens this screen with a target that
            // already carries the flag, while a poster menu's "Play from
            // Beginning" on any other screen can only raise a one-shot request
            // and navigate here (see PlayFromBeginningSelection). Read once, as
            // this title's screen appears; declared before the auto-play effect
            // below so it has landed by the time that effect reads it.
            var startOver by remember(type, id) {
                mutableStateOf(false)
            }
            LaunchedEffect(type, id) {
                startOver = PlayFromBeginningSelection.consume(type, id)
            }

            // Long press on the hero Play button opens this menu instead of
            // jumping straight into the picker. The two rows are the same two
            // a poster's long press offers (see PosterContextMenu's derived
            // rows), because the button's long press means the same thing as
            // every other long press in the app; the difference is that this
            // screen already holds the target, so each row drives the press
            // itself rather than navigating somewhere that would.
            var playButtonMenu by remember {
                mutableStateOf(false)
            }

            // Which action-row button holds focus, for the row's accent (spec
            // 2026-11-28, F1). The accent used to sit on PLAY permanently - a
            // chosen theme accent tinted its brand mark and its resume bar at
            // all times - so an unfocused row still carried the theme colour.
            // Now each button reports its own focus and its glyph (or, for
            // RATE, its text) takes the accent only while it is the one
            // focused; nothing focused means no accent in the row at all.
            //
            // `hasFocus` is the Trailer button's existing test: it keeps the
            // accent while a menu this button raised is open and holding focus
            // (Play and Library both have one), which is what stops the mark
            // going white the instant the long-press menu appears.
            var playFocused by remember { mutableStateOf(false) }
            var randomFocused by remember { mutableStateOf(false) }
            var libraryFocused by remember { mutableStateOf(false) }
            var likeFocused by remember { mutableStateOf(false) }
            var dislikeFocused by remember { mutableStateOf(false) }
            var rateFocused by remember { mutableStateOf(false) }

            // Closing this menu used to clear the flag and nothing else: the
            // menu is drawn over the page in its own focus group (see
            // PosterContextMenu), so it took focus with it and the D-pad
            // restarted from the top of the screen. Focus goes back to the
            // button that raised it, on the action rows and on Back alike -
            // the same hand-back the poster, season and episode menus already
            // do (dismissPosterMenu and friends).
            fun dismissPlayButtonMenu() {
                playButtonMenu = false
                handFocusBack("play button menu", playButtonFocusRequester)
            }

            // The Library button in the action row: "+" saves the title this
            // page is about, "−" takes it back off, and a long press raises the
            // shared title menu (Add to Library / Add to list…), so a personal
            // list is still reachable from here.
            //
            // The mark is painted from the STORE, never from what the last
            // press asked for: [LibraryAdds.revision] ticks when an add or a
            // removal has actually finished, which is how an add made through
            // that long-press menu - one that resolves an IMDB id first, long
            // after the menu is gone - still flips this button.
            var inLibrary by remember(type, id) { mutableStateOf(false) }
            var libraryButtonMenu by remember { mutableStateOf(false) }
            val libraryButtonTarget = LibraryAddTarget(
                mediaType = normalizedType,
                imdbId = id.takeIf { it.startsWith("tt") },
                tmdbId = tmdbDetail?.id,
                title = displayName.ifBlank { "Untitled" },
                posterUrl = viewModel.currentPosterUrl()
            )
            LaunchedEffect(libraryButtonTarget, LibraryAdds.revision) {
                inLibrary = LibraryAdds.inMyList(context, libraryButtonTarget)
            }
            var simklKnownStatus by remember(libraryButtonMenu, id) {
                mutableStateOf<String?>(null)
            }
            LaunchedEffect(libraryButtonMenu, id, tmdbDetail?.id) {
                simklKnownStatus = if (
                    libraryButtonMenu &&
                    com.kennyb1201.kbstream.data.library.LibraryMirror.simklConnected(context)
                ) {
                    runCatchingCancellable {
                        viewModel.simklRepository.getKnownSimklStatus(
                            mediaType = normalizedType,
                            imdbId = libraryButtonTarget.imdbId,
                            tmdbId = libraryButtonTarget.tmdbId,
                            simklId = null
                        )
                    }.getOrNull()
                } else {
                    null
                }
            }

            // Taste, the two rows right after the Library toggle.
            //
            // The identification is the same pair the poster menus hand the
            // store - the TMDB id plus the resolved IMDB one - so a thumb
            // pressed here and a thumb pressed on the title's poster in a rail
            // are ONE signal, not two. The year rides along for the name
            // fallback that bridges the two id namespaces.
            val tasteYear: Int? = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                ?.take(4)
                ?.toIntOrNull()
            val tasteIds = remember(type, id, tmdbDetail?.id) {
                listOf(
                    id.takeIf { it.startsWith("tt") },
                    tmdbDetail?.id?.let { "tmdb:$it" }
                )
            }
            // Painted from the store, never from the last press, and re-read
            // when the store changes - so a thumb set from a poster menu flips
            // this row without a revisit (see rememberTasteSignal).
            val tasteSignal = rememberTasteSignal(
                mediaType = normalizedType,
                title = libraryButtonTarget.title,
                year = tasteYear,
                ids = tasteIds
            )
            // The number, from the same store and repainted with the thumbs: a
            // rating set from a poster menu shows here without a revisit.
            val tasteRating = rememberTasteRating(
                mediaType = normalizedType,
                title = libraryButtonTarget.title,
                year = tasteYear,
                ids = tasteIds
            )
            // The rating dialog is a flag, like the play and library menus: it
            // is not a destination and carries no route.
            var ratingDialog by remember { mutableStateOf(false) }

            // The press: the thumb that was pressed decides the next signal
            // (the active one clears it, the other flips it), the store
            // answers, and the buttons repaint from its answer - the bookmark
            // toggle's own rule, so a press can never claim a signal that did
            // not persist. One write path for the whole app, so the BingeCat
            // favorites leg (see TasteAdds) rides along here and on every other
            // thumb without a second copy.
            val detailResources = androidx.compose.ui.platform.LocalResources.current
            fun pressTaste(signal: String) {
                // H1: press off the main thread; feedback lands when the write does.
                TasteAdds.press(
                    context = context,
                    mediaType = normalizedType,
                    title = libraryButtonTarget.title,
                    posterUrl = viewModel.currentPosterUrl(),
                    year = tasteYear,
                    ids = tasteIds,
                    signal = signal,
                    isAnime = viewModel.knownAnimeTitle()
                ) { result ->
                    feedback.show(
                        text = when {
                            !result.stored -> detailResources.getString(R.string.detail_rating_save_failed)
                            result.next == null -> detailResources.getString(
                                R.string.detail_rating_removed_title,
                                libraryButtonTarget.title
                            )
                            result.next == TasteSignals.LIKE -> detailResources.getString(
                                R.string.detail_rating_liked_title,
                                libraryButtonTarget.title
                            )
                            else -> detailResources.getString(
                                R.string.detail_rating_disliked_title,
                                libraryButtonTarget.title
                            )
                        },
                        isError = !result.stored
                    )
                }
            }

            // The numeric rating's writers. One press on a plate IS the
            // commit; the dialog's answer is painted from the store, so a write
            // that failed is reported instead of claimed.
            fun pressRating(number: Int) {
                ratingDialog = false
                TasteSignals.setRatingAsync(
                    context = context,
                    mediaType = normalizedType,
                    title = libraryButtonTarget.title,
                    posterUrl = viewModel.currentPosterUrl(),
                    year = tasteYear,
                    ids = tasteIds,
                    rating = number,
                    isAnime = viewModel.knownAnimeTitle()
                ) { stored ->
                    feedback.show(
                        text = if (stored) {
                            detailResources.getString(
                                R.string.detail_rating_rated_title,
                                EpisodeRatingStore.formatRating(number.toDouble()),
                                libraryButtonTarget.title
                            )
                        } else {
                            detailResources.getString(R.string.detail_rating_save_failed)
                        },
                        isError = !stored
                    )
                }
            }

            fun removeTaste() {
                ratingDialog = false
                TasteSignals.clearSignalAsync(
                    context = context,
                    mediaType = normalizedType,
                    title = libraryButtonTarget.title,
                    year = tasteYear,
                    ids = tasteIds
                ) { cleared ->
                    feedback.show(
                        text = if (cleared) {
                            detailResources.getString(
                                R.string.detail_rating_removed_title,
                                libraryButtonTarget.title
                            )
                        } else {
                            detailResources.getString(R.string.detail_rating_save_failed)
                        },
                        isError = !cleared
                    )
                }
            }

            val wantsBeginning =
                initialTarget?.startFromBeginning == true || startOver

            if (!isSeriesType(type)) {
                val hasResume = resumeInfo?.positionMs?.let { it > 0 } == true

                playLabel =
                    // Asking to play from the beginning means the button will
                    // NOT resume, so it must not claim to: the label follows
                    // what the press actually does.
                    if (hasResume && !wantsBeginning) "RESUME" else "PLAY"

                playTargetFor = { streamRootId ->
                    // Prefer the actual recorded duration (accurate for the
                    // file that was watched); fall back to TMDB's runtime.
                    val recordedMinutes =
                        resumeInfo?.durationMs
                            ?.div(60_000L)
                            ?.toInt()
                            ?.takeIf { it > 0 }
                    StreamsTarget(
                        contentType = "movie",
                        streamId = streamRootId,
                        title = displayName,
                        displayName = displayName,
                        season = null,
                        episode = null,
                        resumePositionMs =
                            if (wantsBeginning) 0L else resumeInfo.realResumeSeekMs(),
                        startFromBeginning = wantsBeginning,
                        runtimeMinutes =
                            recordedMinutes
                                ?: tmdbDetail?.runtime
                                    ?.takeIf { it > 0 },
                        year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                            ?.take(4)?.toIntOrNull()
                    )
                }
                playTarget = remember(
                    resumeInfo,
                    id,
                    streamRootId,
                    displayName,
                    tmdbDetail?.runtime,
                    wantsBeginning
                ) {
                    playTargetFor(streamRootId)
                }
            } else {
                val targetSeason =
                    effectiveSeason
                        ?: initialTarget?.season?.takeIf {
                            it in seasons
                        }
                        ?: seasons.firstOrNull()
                        ?: 1

                val targetEpisode =
                    resolvedTargetEpisode?.episodeNumber
                        ?: initialTarget?.episode
                        ?: resumeEpisode
                        ?: 1

                val isResumingHere =
                    hasSeriesResume &&
                        targetSeason == resumeSeason &&
                        targetEpisode == resumeEpisode

                val isDeepLinkedHere =
                    initialTarget?.season == effectiveSeason &&
                        initialTarget?.episode != null &&
                        !isResumingHere

                // The last resort - no resolved row, no resume, no incoming
                // target - names the episode from its TMDB number, so it is
                // mapped to the FILE the addons resolve: on a show whose files
                // hold two segments each, the TMDB number is not a file (see
                // EpisodeScheme). Read once per target rather than per
                // recomposition, because the store is a prefs lookup.
                val fallbackStreamId = remember(
                    context,
                    id,
                    streamRootId,
                    targetSeason,
                    targetEpisode,
                    tmdbDetail?.id
                ) {
                    fileEpisodeStreamId(
                        context = context,
                        rootId = streamRootId,
                        tmdbId = tmdbDetail?.id,
                        season = targetSeason,
                        tmdbEpisode = targetEpisode
                    )
                }

                // The same file under a GIVEN root id: what a play press that
                // waited for a root this screen did not hold yet re-derives
                // (see DetailViewModel.awaitStreamRootId), and where a stored
                // id lands when it was written under a different root (see
                // filedUnder below). The resolved row is the one rung already
                // built from the root the season listing verified (see
                // TmdbRepository.getSeasonEpisodes).
                fun fallbackIdFor(rootId: String): String =
                    if (rootId == streamRootId) {
                        fallbackStreamId
                    } else {
                        fileEpisodeStreamId(
                            context = context,
                            rootId = rootId,
                            tmdbId = tmdbDetail?.id,
                            season = targetSeason,
                            tmdbEpisode = targetEpisode
                        )
                    }

                // An id this episode is ALREADY filed under - by the history
                // row being resumed, or by the deep link that opened this
                // screen - kept only while it was written under the root this
                // request is being named by. A row filed before the root was
                // verified carries the CATALOG id instead of TMDB's (see
                // TmdbRepository.streamRootIdFor), and playing it as-is is how
                // every episode of one show asked for another title's streams;
                // dropping such an id hands the target to the fallback above,
                // which names the same episode under the root the press waited
                // for. A Continue Watching row is exactly this case, and it is
                // the reason the rail cannot be trusted to know the root.
                fun filedUnder(streamId: String?, rootId: String): String? =
                    streamId?.takeIf { EpisodeMatch.seriesRootFrom(it) == rootId }

                playLabel = when {
                    isDeepLinkedHere ->
                        "PLAY S${targetSeason} E${targetEpisode}"

                    resolvedTargetEpisode != null ->
                        // The ViewModel labels a paused episode "Resume S..E..",
                        // but a Play-from-Beginning request means this press
                        // will not resume, so the label follows the press.
                        if (wantsBeginning && vmPlayButtonResumes) {
                            "Play" + vmPlayButtonText.removePrefix("Resume")
                        } else {
                            vmPlayButtonText
                        }

                    else ->
                        "PLAY"
                }

                // Only trust the resolved episode's name when it actually is
                // the episode this target plays (the resolution can fall back
                // to a different row, e.g. the first episode of the season).
                // When the resolved row doesn't line up but we're resuming the
                // target episode, fall back to the episode name stored in the
                // watch-history entry.
                val playTargetEpisodeName =
                    resolvedTargetEpisode
                        ?.takeIf {
                            it.episodeNumber == targetEpisode
                        }
                        ?.name
                        ?.takeIf { it.isNotBlank() }
                        ?: resumeInfo?.episodeTitle
                            ?.takeIf { isResumingHere }
                            ?.takeIf { it.isNotBlank() }

                // Same gate for the runtime: the resolved row's runtime only
                // counts when it is the target episode; when resuming, prefer
                // the actual recorded duration of the watched file.
                val playTargetRuntimeMinutes: Int? =
                    if (isResumingHere) {
                        resumeInfo?.durationMs
                            ?.div(60_000L)
                            ?.toInt()
                            ?.takeIf { it > 0 }
                    } else {
                        resolvedTargetEpisode
                            ?.takeIf {
                                it.episodeNumber == targetEpisode
                            }
                            ?.runtimeMinutes
                            ?.takeIf { it > 0 }
                    }

                playTargetFor = { streamRootId ->
                    val targetStreamId =
                        resolvedTargetEpisode?.streamId
                            ?: resumeStreamId
                                ?.takeIf { isResumingHere }
                                ?.let { filedUnder(it, streamRootId) }
                            ?: initialTarget?.streamId
                                ?.takeIf {
                                    initialTarget.season == targetSeason &&
                                        initialTarget.episode == targetEpisode
                                }
                                ?.let { filedUnder(it, streamRootId) }
                            ?: fallbackIdFor(streamRootId)
                    val episodeSuffix =
                        playTargetEpisodeName?.let {
                            " • $it"
                        } ?: ""
                    StreamsTarget(
                        contentType = "series",
                        streamId = targetStreamId,
                        title =
                            "$displayName S$targetSeason E$targetEpisode$episodeSuffix",
                        displayName = displayName,
                        season = targetSeason,
                        episode = targetEpisode,
                        resumePositionMs =
                            if (wantsBeginning) {
                                0L
                            } else if (isResumingHere) {
                                resumeInfo.realResumeSeekMs()
                            } else {
                                0L
                            },
                        startFromBeginning = wantsBeginning,
                        totalEpisodesInSeason = airedEpisodesInSeason,
                        runtimeMinutes = playTargetRuntimeMinutes,
                        year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                            ?.take(4)?.toIntOrNull()
                    )
                }
                playTarget = remember(
                    id,
                    displayName,
                    targetSeason,
                    targetEpisode,
                    streamRootId,
                    tmdbDetail?.id,
                    resolvedTargetEpisode,
                    resumeStreamId,
                    initialTarget,
                    isResumingHere,
                    resumeInfo?.positionMs,
                    resumeInfo?.episodeTitle,
                    playTargetEpisodeName,
                    playTargetRuntimeMinutes,
                    wantsBeginning
                ) {
                    playTargetFor(streamRootId)
                }
            }

            // Resume affordance, read off the target the button will actually
            // play: anything above 0 means this press picks up where you left
            // off, so the button shows the play glyph plus how far in you
            // already are. A "from the beginning" target and a target that is
            // not the in-progress episode both carry position 0 — which is why
            // they correctly show no bar rather than a bar at 0%.
            val resumeProgress: Float? = run {
                val position = playTarget.resumePositionMs
                val duration = resumeInfo?.durationMs ?: 0L
                // Batch I1/I2: one typed conversion; over-duration and unknown
                // duration paint no bar (never a full bar beside runtime).
                com.kennyb1201.kbstream.data.history.ProgressUnits
                    .fractionFromPosition(position, duration)
                    ?.value
            }

            // The page's default focus. Two things this used to get wrong:
            //
            //  - `runCatching` around `requestFocus()` reports success for every
            //    call ever made, because an unattached node answers FALSE rather
            //    than throwing. [landFocusOn] reads that answer and retries across
            //    frames, which is the app's one rule for landing a focus.
            //  - It also ran on a DRILL-DOWN RETURN, where the return effect
            //    below takes the focus to the rail card a moment later: the play
            //    button visibly grabbed it first and was then yanked away. A page
            //    with a pending return record for this title belongs to the rail.
            //  - And the guard had a hole of its own: `returnTarget` is CLEARED
            //    by the return effect below (`returnTarget = null`, "read once,
            //    whatever came of it"), which restarts this effect with a null
            //    key - the guard then passed - so the play button grabbed the
            //    focus straight back off the rail card the return effect had just
            //    landed on. The field behaviour was a flash of the right card
            //    followed by Play taking it: still "loses the viewer's place".
            //    [restoredReturnFocus] is the latch that says the rail owns focus
            //    for this page (the resume-episode focus already honours it), so
            //    the default-focus effect has to honour it too.
            LaunchedEffect(returnTarget, restoredReturnFocus) {
                if (returnTarget != null || restoredReturnFocus) return@LaunchedEffect
                val landed = landFocusOn(playButtonFocusRequester)
                // E6: a page that opens with the focus nowhere now has a line
                // for it, and the landed flag says whether the open took.
                DetailTrace.note("detail entry focus=play landed=$landed")
            }

            // A rail on this page opened a drill-down: an actor page, a
            // network or production-company page, a genre or keyword chip, or a
            // title off the collection / More Like This rail. Coming back, the
            // page has
            // been rebuilt from scratch - its scroll offset, its focus and the
            // restorer that remembered which card was selected are all gone -
            // so the rail is put back on screen and the card that was pressed
            // takes the focus again. Reopening at the top with the play button
            // focused loses the viewer's place in the rail they were working
            // through.
            LaunchedEffect(returnTarget, isLoading, tmdbDetail, collection) {
                val target = returnTarget ?: return@LaunchedEffect
                if (isLoading || tmdbDetail == null) return@LaunchedEffect

                val rowState = when (target.rowKey) {
                    GENRE_ROW_KEY -> genreRowState
                    KEYWORDS_ROW_KEY -> keywordsRowState
                    PEOPLE_ROW_KEY -> peopleRowState
                    NETWORK_ROW_KEY -> networkRowState
                    PRODUCTION_ROW_KEY -> productionRowState
                    COLLECTION_ROW_KEY -> collectionRowState
                    RECS_ROW_KEY -> recsRowState
                    else -> return@LaunchedEffect
                }

                // The rail owns the focus from here, so the resume-episode
                // focus below must leave it alone (see the flag's declaration).
                restoredReturnFocus = true

                // The genre chips are the one rail in the fixed header above
                // the list, so there is nothing to scroll them into view.
                val onScreen =
                    target.rowKey == GENRE_ROW_KEY ||
                        detailListState.revealRail(target.rowKey, target.rowIndex)

                var entryLanded = false
                if (onScreen) {
                    if (target.itemIndex >= 0) {
                        runCatching { rowState.scrollToItem(target.itemIndex) }
                    }

                    // Two budgets, not one - the same rule the browse pages'
                    // own hand-back states ([browseReturnDecision]): a card that
                    // has not COMPOSED yet has no requester in this map, and
                    // that is an arrival, not a missed landing. Charging the
                    // landing budget for it spent every one of these attempts
                    // on the rail still building itself, so the loop gave up a
                    // frame or two before the card it was returning to
                    // existed - and the page reopened with the focus where the
                    // reopen had left it. The arrival is waited for on TIME
                    // instead, and only a request made against a card that has
                    // a focus node spends an attempt.
                    val waitStartMs = System.currentTimeMillis()
                    var attempts = 0
                    var focused = false
                    while (!focused && attempts < RETURN_FOCUS_STEPS) {
                        val requester = railFocusRequesters[target.targetKey]
                        if (requester == null) {
                            if (System.currentTimeMillis() - waitStartMs >
                                BROWSE_RETURN_WAIT_MS
                            ) {
                                break
                            }
                            delay(RETURN_FOCUS_DELAY_MS)
                            continue
                        }
                        // The landing is the request's own answer, not "the
                        // call did not throw": a requester whose card the rail
                        // has not composed returns false rather than throwing,
                        // so `isSuccess` ended this loop on its first pass and
                        // left the focus wherever the reopen had put it - the
                        // stranding this record exists to undo (see
                        // [focusChipColumn] and [BrowseReturnFocus]).
                        focused = runCatching { requester.requestFocus() }
                            .getOrDefault(false)
                        if (!focused) {
                            delay(RETURN_FOCUS_DELAY_MS)
                        }
                        attempts++
                    }
                    entryLanded = focused
                }

                // E6: the drill-down return's landing, named by the row it went
                // back to - row keys only, never a title or an id.
                DetailTrace.note(
                    "detail entry focus=return:${target.rowKey} landed=$entryLanded"
                )

                // Read once, whatever came of it: a later update to the detail
                // must not scroll the page out from under the viewer.
                returnTarget = null
            }

            // Continue Watching / Up Next deep-links auto-resume playback
            // once the metadata (and episodes, for series) are ready, so the
            // streams screen gets the rich backdrop/clearlogo/overview/cast
            // without the user having to press Play again.
            // A poster menu's "Play Manually" on any other screen can only get
            // here: the play target (a series' next episode in particular) is
            // resolved on this screen. Read once, as this title's screen
            // appears, and cleared - the request belongs to whatever title was
            // asked for, so one left behind by a poster whose navigation never
            // happened cannot turn a later, unrelated Play press into a
            // picker. Declared before the auto-play effect below so it has
            // landed by the time that effect reads it.
            var manualPick by remember(type, id) {
                mutableStateOf(false)
            }

            // Every press that has to end in the picker is RECORDED here, and
            // the effect below delivers it.
            //
            // The counter is what makes a press a press. The flags a press
            // sets (`manualPick`, `startOver`) are also what that effect keys
            // on, so a press whose flag is ALREADY in the state it wants - the
            // field report: arrive here from a poster menu's "Play Manually",
            // long-press Play, choose "Play Manually" again - changed no key
            // at all and did nothing, twice over: `manualPick` was already
            // true, and `autoPlayed = false` is not a key, so the effect never
            // ran. A recorded press always re-runs it.
            var playPress by remember(type, id) { mutableIntStateOf(0) }

            LaunchedEffect(type, id) {
                manualPick = ManualSourceSelection.consume()
                // A poster menu's marker is a press like any other: recorded,
                // so the delivery below is the one thing that acts on it and
                // the log names which press opened the picker.
                if (manualPick) playPress++
            }

            var autoPlayed by remember { mutableStateOf(false) }
            val prephaseGateTrace = rememberDetailPrephaseGateTrace(type, id)
            // The movie deep link's own bound (see MOVIE_RESUME_WAIT_MS), read
            // from its own composable so this page's method stays under the
            // JVM's limit: started only for a movie with a deep-linked target.
            val resumeWaitExpired = rememberMovieResumeWaitExpired(
                type = type,
                id = id,
                initialTarget = initialTarget,
                normalizedType = normalizedType
            )
            LaunchedEffect(
                initialTarget,
                // F3: the billboard's Play is a press like any other, so it is a
                // key of this effect rather than a second delivery path - the
                // target built here IS the target the Play button builds.
                autoPlay,
                playPress,
                manualPick,
                startOver,
                isLoading,
                meta,
                tmdbDetail,
                episodes,
                episodesLoading,
                // A failed load changes no other key: the list stays empty and
                // loading flips false once, so without this a CW deep link
                // parked in the wait below for good and the player never opened.
                episodeError,
                resumeInfo,
                // The movie deep link's bound: the flip is what lets a deep link
                // whose resume read never published play from the start instead
                // of parking on its splash forever.
                resumeWaitExpired
            ) {
                if (autoPlayed) return@LaunchedEffect
                if (
                    !manualPick &&
                    !startOver &&
                    initialTarget == null &&
                    // The billboard's Play is the page's own press, so it
                    // deliberately has no deep-linked episode to wait for.
                    !autoPlay
                ) return@LaunchedEffect
                if (isLoading) {
                    prephaseGateTrace.note("loading", onPrephaseWaitingGate)
                    return@LaunchedEffect
                }
                if (meta == null) {
                    prephaseGateTrace.note("meta", onPrephaseWaitingGate)
                    return@LaunchedEffect
                }
                // The episode list: a press waits for it while it is LOADING -
                // the target is the season's next episode, and the list is what
                // names it - but never on an empty one. `playTargetFor` builds
                // exactly the target the Play button builds, which falls back to
                // the season's first file, so parking on "empty" is the second
                // way "Play Manually" did nothing while the button beside it
                // played: on a show whose listing had failed, no key was ever
                // going to change again.
                //
                // The deep link waits for the list itself only while the load is
                // IN FLIGHT or the season loaded EMPTY - an empty season has
                // nothing to play, and parking on it is unchanged. A FAILED list
                // is neither: it says nothing about the season, and parking on it
                // was the third silent dead end (the deep link never opened the
                // player and no key was ever going to change again). A failure
                // therefore proceeds on the deep link's own season/episode - the
                // same target the Play button builds. Without the list that pair
                // is not list-validated; if it is stale, `playTargetFor` falls
                // back to the season's first file, which is a degraded-but-
                // playing outcome and beats stalling with nothing said.
                // A1: an empty listing cannot veto an exact deep-link target.
                // When the CW/Up Next target already names its season and
                // episode, an empty payload (read-park, negative-cache,
                // zero-named or synthetic-empty) proceeds on that pair at
                // once; only a genuine no-target park stays bounded by the
                // shell watchdog.
                val deepLinkExactTarget =
                    initialTarget?.season != null &&
                        initialTarget?.episode != null &&
                        normalizedType == "series"
                val waitingForEpisodes =
                    if (manualPick || startOver) {
                        episodesLoading
                    } else {
                        episodesLoading ||
                            (
                                episodes.isEmpty() &&
                                    episodeError == null &&
                                    !deepLinkExactTarget
                                )
                    }
                if (
                    normalizedType == "series" &&
                    waitingForEpisodes
                ) {
                    prephaseGateTrace.detail(
                        "episodes=${episodes.size} loading=$episodesLoading " +
                            "error=${episodeError != null} " +
                            "loadedSeason=${vmLoadedSeason ?: "-"} " +
                            "targetSeason=${initialTarget?.season ?: effectiveSeason ?: "-"} " +
                            "targetEpisode=${initialTarget?.episode ?: "-"} " +
                            "shape=${episodeListingState?.traceName ?: "none"} " +
                            "exactTarget=$deepLinkExactTarget verdict=wait " +
                            "timeoutSuppress=none"
                    )
                    prephaseGateTrace.note("episodes", onPrephaseWaitingGate)
                    return@LaunchedEffect
                }
                if (
                    normalizedType == "series" &&
                    deepLinkExactTarget &&
                    episodes.isEmpty() &&
                    !episodesLoading
                ) {
                    PlaybackSessionTrace.note(
                        "prephase: episodes proceed episodes=0 " +
                            "error=${episodeError != null} " +
                            "loadedSeason=${vmLoadedSeason ?: "-"} " +
                            "targetSeason=${initialTarget?.season ?: "-"} " +
                            "targetEpisode=${initialTarget?.episode ?: "-"} " +
                            "shape=${episodeListingState?.traceName ?: "none"} " +
                            "exactTarget=true"
                    )
                }
                // A manual pick and a "play from the beginning" are both
                // fresh starts: unlike the Continue Watching deep link they
                // have no progress to wait for, so a movie does not need
                // resume info to be ready before opening.
                if (
                    !manualPick &&
                    !startOver &&
                    // A billboard Play on a never-watched movie has no resume
                    // row to wait for: it plays from the start, exactly like the
                    // button beside it.
                    !autoPlay &&
                    normalizedType != "series" &&
                    resumeInfo == null &&
                    // ...but not forever: a history read that never publishes
                    // must not hold the splash up with no player behind it.
                    !resumeWaitExpired
                ) {
                    prephaseGateTrace.note("resume", onPrephaseWaitingGate)
                    return@LaunchedEffect
                }

                // Wait for the resolved root id before the request is named.
                // This effect fires as soon as the target is ready, and for a
                // Continue Watching deep link that can be before the TMDB
                // external-ids lookup has answered - the target built then
                // names the catalog id, which is another title's for a show
                // whose catalog mapping is wrong (see
                // DetailViewModel.awaitStreamRootId).
                //
                // The wait comes BEFORE the delivered flag is latched, and
                // that order is the whole point: this is a suspension point,
                // and every one of this effect's other keys - resumeInfo, the
                // episode list, the meta - publishes during a load, which
                // CANCELS the run here and restarts it. Latching first meant
                // the restarted run answered "already auto-played" and the
                // press was gone for good: the picker never opened (a poster
                // menu's "Play Manually" left the viewer on this screen), and
                // no later press could revive it. Latched after the wait, a
                // cancelled run delivers nothing and the restart delivers the
                // press.
                if (vmStreamRootId.isBlank()) {
                    prephaseGateTrace.note("root-id", onPrephaseWaitingGate)
                }
                val autoPlayTarget =
                    playTargetFor(viewModel.awaitStreamRootId(id))
                prephaseGateTrace.reset()
                autoPlayed = true
                Log.d(
                    DETAIL_PLAY_TAG,
                    "play delivered: manual=$manualPick startOver=$startOver " +
                        "deepLink=${initialTarget != null} billboard=$autoPlay " +
                        "press=$playPress " +
                        "target=${autoPlayTarget.contentType}:${autoPlayTarget.streamId}"
                )
                if (manualPick) {
                    // Handed on rather than consumed here: MainActivity is what
                    // reads this, to open the picker for the target instead of
                    // auto-selecting a source. The target rides along so the
                    // picker it opens does not then auto-select the top result
                    // and jump to the player - with Auto-select on, "Play
                    // Manually" is the one action that must reach the picker,
                    // and this is the only route that knows the target before
                    // MainActivity builds the screen.
                    ManualSourceSelection.request(
                        "${autoPlayTarget.contentType}:${autoPlayTarget.streamId}"
                    )
                }
                onNavigateStreams(
                    autoPlayTarget,
                    id,
                    type,
                    m.poster,
                    backdropUrl,
                    clearLogoUrl,
                    resolvedTargetEpisode?.overview ?: m.description,
                    tmdbDetail?.credits?.cast.orEmpty()
                )
            }

            // ── The screensaver ───────────────────────────────────────
            //
            // The same overlay Home shows, armed by the same shared host (see
            // rememberScreensaver): the idle pref, the resumed screen, the menu
            // gate, the frozen pool and the art gate are one implementation, so
            // the two screens cannot drift. What is this page's own is the pool
            // and the hand-back.
            //
            // Detail's TV trailers open the fullscreen player rather than a
            // surface on this page, so there is never one on screen here to
            // hold the gate: leaving for the player pauses Detail, which is the
            // host's resumed gate, and coming back restarts the full wait.
            val screensaverPool = remember(
                tmdbDetail?.id,
                normalizedType,
                recommendations,
                screensaverSimilar
            ) {
                detailScreensaverCandidates(
                    tmdbId = tmdbDetail?.id,
                    title = tmdbDetail?.title ?: tmdbDetail?.name ?: m.name,
                    type = normalizedType,
                    // The rail's own order and its own ceiling - the page's
                    // recommendations have already been through this screen's
                    // filters, and this adds nothing on top.
                    related = recommendations.map { rec ->
                        ScreensaverRelated(
                            tmdbId = rec.id,
                            name = rec.title ?: rec.name,
                            // The same field the rail's own rows read.
                            series = rec.title.isNullOrBlank()
                        )
                    },
                    // The fallback rung, after the rail (F5): rotation cannot
                    // rotate through a fixed 31-title pool, so a page's own
                    // /similar list widens it to roughly 70.
                    moreRelated = screensaverSimilar.map { rec ->
                        ScreensaverRelated(
                            tmdbId = rec.id,
                            name = rec.title ?: rec.name,
                            series = rec.title.isNullOrBlank()
                        )
                    }
                )
            }
            val screensaverContext = LocalContext.current

            // The corner label's genres. This page already holds the CURRENT
            // title's genres in its loaded detail, so its slide labels itself
            // without asking anyone. The related slides use the persisted map
            // the idle wait writes through - the same map Home reads - so a
            // title resolved on any earlier evening still keeps its line here.
            val screensaverPersistedGenres = remember(screensaverPool, screensaverContext) {
                AppPreferences.getScreensaverGenres(screensaverContext)
            }
            val screensaverCurrentKey =
                tmdbDetail?.id?.let { tmdbId -> "tmdb:$tmdbId:$normalizedType" }
            val screensaverCurrentGenre =
                screensaverGenre(tmdbDetail?.genres?.map { it.name })

            // The art gate, once, for both passes: the clean (textless-first)
            // card backdrop and a clearlogo, or the title is not a slide. The
            // shared landscape resolver is what the page's own cards use, so a
            // slide's picture is the same artwork its card shows.
            val screensaverNegativeCache = remember { ScreensaverWarmNegativeCache() }
            suspend fun screensaverSlideOf(item: MetaPreview): MetaPreview? {
                val key = "${item.id}:${item.type}"
                val nowMs = System.currentTimeMillis()
                if (screensaverNegativeCache.isBlocked(key, nowMs)) return null
                val art = GlobalLandscapeArtCache.resolve(
                    context = screensaverContext,
                    request = LandscapeArtRequest(id = item.id, type = item.type, tmdbOnly = true)
                )
                val backdrop = art.first?.takeIf { it.isNotBlank() }
                val logo = art.second?.takeIf { it.isNotBlank() }
                if (backdrop == null || logo == null) screensaverNegativeCache.markUnresolvable(key, nowMs)
                if (backdrop == null || logo == null) return null
                return item.copy(background = backdrop, logo = logo)
            }

            val screensaver = rememberScreensaver(
                pool = screensaverPool,
                surface = "detail",
                // Anything the viewer has open is them mid-task, not idle: the
                // two header long-press menus, the rating dialog, the studio
                // chip menu, and the poster/season/episode/image menus.
                blocked = studioChipMenu != null ||
                    posterMenu != null ||
                    seasonMenu != null ||
                    episodeMenu != null ||
                    mediaImageMenu != null ||
                    playButtonMenu ||
                    libraryButtonMenu ||
                    ratingDialog,
                trailerPlaying = false,
                warmPool = { items -> items.forEach { screensaverSlideOf(it) } },
                resolveSlides = { items -> items.mapNotNull { screensaverSlideOf(it) } },
                // Everything focused here stays composed underneath the
                // overlay, so the page keeps its own focus state; the restorer
                // on the page's root is what lands the dismissing press back
                // on the control that held it.
                captureFocus = { null },
                restoreFocus = {}
            )

            /**
             * Whether the chain can put the focus back on [row] right now.
             * A row that is no longer in the tab's presence (tab switched, data
             * changed) is not reclaimed onto; the chain's normal next-row logic
             * owns that case.
             */
            fun reclaimRowPresent(row: DetailRow): Boolean {
                val page = latestPageRowPresence.value ?: latestRowPresence.value
                return when (row) {
                    DetailRow.HEADER,
                    DetailRow.TABS -> true
                    else -> {
                        val rows = page?.let { DetailTabChain.rowPresence(activeTab, it) }
                        rows != null && DetailFocusChain.exists(row, rows)
                    }
                }
            }

            /**
             * Re-asks for the chain row the framework just revoked.
             *
             * Every row goes back through the chain's own landing ask, in the
             * column the chain last placed. If the scroll disposed a card rail,
             * its reveal puts it back and the ask follows the scroll, never the
             * other way round (the 449 rule).
             */
            suspend fun reclaimFocusRow(row: DetailRow, from: DetailRow?): Boolean {
                val page = latestPageRowPresence.value ?: latestRowPresence.value ?: return false
                val rows = DetailTabChain.rowPresence(activeTab, page)
                // Reclaim through the same landing ask every press uses, so a
                // reclaimed row is verified and retried exactly like a move -
                // and there is no second route onto the fixed rows.
                return if (row == DetailRow.MEDIA) {
                    askMediaStrip(from ?: DetailRow.TABS).landed
                } else {
                    askRow(
                        row,
                        lastOwnedColumn,
                        from ?: row,
                        DetailFocusDirection.DOWN,
                        rows
                    ).landed
                }
            }

            // The screensaver return, scoped out of the page's focus machinery.
            // The root used to carry a focusRestorer for this, which also
            // answered every chain revocation by restoring its last child
            // (Play, the header's first control). The overlay is the only case
            // that needs a restorer, so it is handled here, through the same
            // verified reclaim path as any other lost row.
            LaunchedEffect(screensaver.visible) {
                if (screensaver.visible) {
                    screensaverWasVisible = true
                } else if (screensaverWasVisible) {
                    screensaverWasVisible = false
                    awaitFrame()
                    val row = lastOwnedRow
                    if (
                        focusedRowNow == null &&
                        pendingFocusReclaim == null &&
                        row != null &&
                        reclaimRowPresent(row)
                    ) {
                        pendingFocusReclaim = DetailFocusReclaim(row, null)
                        focusReclaimSerial++
                    }
                }
            }

            /**
             * F1 of the 2026-11-22 revocation spec: the chain reclaims a row the
             * framework's restart-to-Play took, without waiting out a verify
             * window. Every legitimate owner of a press suppresses this - a move
             * in flight, a hand-back, the drill-down return, or an open
             * menu/dialog. One reclaim per revocation: a reclaim that is itself
             * revoked is traced as failed and blocked until the next real press,
             * never looped.
             */
            LaunchedEffect(
                focusReclaimSerial,
                chainMoveActive,
                handFocusBack.pending,
                markReturnPending,
                returnTarget,
                studioChipMenu,
                posterMenu,
                seasonMenu,
                episodeMenu,
                mediaImageMenu,
                playButtonMenu,
                libraryButtonMenu,
                ratingDialog,
                screensaver.visible
            ) {
                val request = pendingFocusReclaim ?: return@LaunchedEffect
                val menuOpen = studioChipMenu != null ||
                    posterMenu != null ||
                    seasonMenu != null ||
                    episodeMenu != null ||
                    mediaImageMenu != null ||
                    playButtonMenu ||
                    libraryButtonMenu ||
                    ratingDialog ||
                    screensaver.visible
                if (
                    chainMoveActive ||
                    handFocusBack.pending != null ||
                    markReturnPending != null ||
                    returnTarget != null ||
                    menuOpen
                ) {
                    pendingFocusReclaim = null
                    return@LaunchedEffect
                }
                if (reclaimBlockedFor == request.row) {
                    pendingFocusReclaim = null
                    return@LaunchedEffect
                }
                pendingFocusReclaim = null
                if (!reclaimRowPresent(request.row)) {
                    DetailTrace.note(
                        "detail focus reclaim skipped row=${request.row.name} " +
                            "from=${request.observed?.name ?: "none"} (row gone)"
                    )
                    return@LaunchedEffect
                }

                DetailTrace.note(
                    "detail focus reclaim row=${request.row.name} " +
                        "from=${request.observed?.name ?: "none"}"
                )
                // One frame used to be the whole patience budget. A revocation
                // caused by a scroll disposing the focused chip can land while
                // the replacement item is still recomposing, so a single ask
                // reads `observed=none` and the reclaim gives up on a page that
                // is about to be ready. Ask, yield a frame, verify, and retry
                // inside this one reclaim - the same bounded shape focusTabStrip
                // uses - before declaring it failed.
                var landed = false
                var attempts = 0
                while (attempts < RETURN_FOCUS_STEPS) {
                    landed = reclaimFocusRow(request.row, request.observed)
                    awaitFrame()
                    if (landed && focusedRowNow == request.row) break
                    attempts++
                    if (attempts < RETURN_FOCUS_STEPS) delay(RETURN_FOCUS_DELAY_MS)
                }
                if (landed && focusedRowNow == request.row) {
                    reclaimBlockedFor = null
                } else {
                    reclaimBlockedFor = request.row
                    DetailTrace.note(
                        "detail focus reclaim failed row=${request.row.name} " +
                            "from=${request.observed?.name ?: "none"} " +
                            "observed=${focusedRowNow?.name ?: "none"}"
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // Any press is activity for the screensaver's idle clock -
                    // a focus move, a select, a menu key. Never consumed: the
                    // press still has to reach the focus system.
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            screensaver.onActivity()
                            // Viewer D-pad input wins during a pending mark return:
                            // cancel it now so no later frame yanks focus back.
                            val pendingReturn = markReturnPending
                            if (pendingReturn != null && isDetailMarkCancelKey(event.key)) {
                                markReturnPending = null
                                DetailTrace.note(
                                    "detail mark-return ${pendingReturn.pinnedTrace()} " +
                                        "reason=${DetailMarkReturnReleaseReason.USER_INPUT.trace}"
                                )
                            }
                            // One step for the `detail-walk` frame session (see
                            // the meter above): the walk is counted here because
                            // this page has no per-card focus publication, and
                            // every step begins with one of these presses.
                            if (event.key.isWalkDirectionKey()) detailWalkStep++
                        }
                        false
                    }
                    // NO focusRestorer on the page root: its job is the
                    // screensaver return (handled above through the verified
                    // reclaim path), and as a root restorer it also answered
                    // chain revocations by restoring its last child, which is
                    // the Play control. That is the `observed=HEADER` reclaim
                    // failure from the 452 field paste; one owner stays the
                    // rule here too.
            ) {
                // TalkBack mark announcement: the live region changes only when
                // the semantics row reports the new watched state, using the
                // existing watched/unwatched label and never a new string.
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
                // Zero-size focus sink for season swaps (see declaration).
                // A child, not a modifier on this Box: children of a Box
                // measure independently, so its 1px bounds constrain
                // nothing while giving the focus system a stable node.
                Box(
                    modifier = Modifier
                        .size(1.dp)
                        .alpha(0f)
                        .focusRequester(seasonSwapFocusSink)
                        .focusProperties { canFocus = seasonSwapSinkArmed }
                        .focusable()
                )
                AsyncImage(
            model = remember(heroDrawBackdropUrl) {
                ImageRequest.Builder(context)
                    .data(heroDrawBackdropUrl)
                    .size(Size(1280, 720))
                    // The detail hero is one of the two surfaces that may use
                    // hardware bitmaps, and it follows the setting rather than
                    // overriding it: this used to be a hard `true`, which is
                    // how the "software" setting still left the biggest bitmap
                    // on the screen decoded in hardware (see BackdropArt).
                    .allowBackdropHardware(context)
                    // The full-bleed hero is one of the few surfaces that
                    // keeps the fade: it is a single image the user is
                    // looking at, not a tile in a rail, so the handover
                    // reads as intentional rather than as flicker.
                    .crossfade(true)
                    // Hero-class: stays 8888 (see newImageLoader).
                    .allowRgb565(false)
                    .build()
            },
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        // Outermost so the recorded bounds are the
                        // full-bleed hero itself. Same key the poster
                        // declared, which is what pairs the two ends.
                        .heroSharedElement(type, id)
                        .fillMaxSize()
                )

                // Batch 3: Home-parity scrim bounds. The original stops are
                // transparent over the top third, so only the bottom 2/3 is
                // drawn; the stops are rescaled into that box.
                val detailHeroVerticalScrimBrush = remember {
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Transparent,
                            0.48f to KBVoid.copy(alpha = 0.32f),
                            1f to KBVoid.copy(alpha = 0.80f)
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.667f)
                        .background(detailHeroVerticalScrimBrush)
                )

                // FIXED: the title/meta-line/genre header sits in the top
                // portion of the screen, where the vertical gradient above
                // is still mostly transparent -- so on bright backdrops the
                // dim KBTextLo meta line (rating/year/runtime/IMDb) was
                // barely legible. This adds a left-side horizontal scrim
                // behind the whole header block, independent of how bright
                // or dark the backdrop happens to be, without darkening the
                // rest of the image.
                val detailHeroLeftScrimBrush = remember {
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0f to KBVoid.copy(alpha = 0.55f),
                            .40f / .70f to KBVoid.copy(alpha = 0.36f),
                            1f to KBVoid.copy(alpha = 0.10f)
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(0.70f)
                        .align(Alignment.CenterStart)
                        .background(detailHeroLeftScrimBrush)
                )

                Column(
                    modifier = Modifier.fillMaxSize()
                ) {
                    Spacer(
                        modifier = Modifier.height(20.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.TopStart
                        ) {
                            if (!clearLogoUrl.isNullOrBlank()) {
                                val logoHeightPx = with(LocalDensity.current) {
                                    68.dp.roundToPx()
                                }
                                AsyncImage(
                                    // Batch E (fifth sweep): remember and size the
                                    // hero logo request.
                                    model = remember(clearLogoUrl, context, logoHeightPx) {
                                        ImageRequest.Builder(context)
                                            .data(clearLogoUrl)
                                            // The hero logo arrives with the backdrop
                                            // under it, so it fades in as one piece
                                            // with the art behind it rather than
                                            // popping onto a finished hero.
                                            .size(1280, logoHeightPx.coerceAtLeast(1))
                                            .crossfade(true)
                                            // Hero-class: stays 8888 (see newImageLoader).
                                            .allowRgb565(false)
                                            .build()
                                    },
                                    contentDescription = displayName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(68.dp)
                                )
                            } else {
                                Text(
                                    displayName,
                                    style = MaterialTheme.typography.headlineLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        // Top-right overlay cluster (spec 2026-12-17, F1):
                        // reserve its width only when logos are present, so the
                        // title/clearlogo block stops left of it and an absent
                        // cluster leaves the header layout exactly as before.
                        visibleWatchProviders?.let { providers ->
                            Spacer(modifier = Modifier.width(16.dp))
                            WatchProvidersCluster(
                                providers = providers,
                                maxLogos = WATCH_PROVIDERS_TV_MAX_LOGOS,
                                logoSize = 36.dp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .padding(
                                start = 24.dp,
                                top = 8.dp,
                                bottom = 6.dp
                            )
                            .focusGroup()
                            // NO focusRestorer on the header (spec 2026-11-21
                            // follow-up, Defect 2). It remembered PLAY as the
                            // last focused child - exactly the row the 443
                            // paste lands on after a successful pill ask - and
                            // it is the only surface that can restore focus
                            // THERE, after the chain has already placed it
                            // lower. The chain owns vertical placement on this
                            // row; PLAY and the actions still form one focus
                            // group for sideways traversal, and UP from the
                            // genres asks for PLAY explicitly.
                            // Rule 5: this row's focus gains and losses are
                            // observed, so a move into the header can be
                            // verified.
                            .then(traceRowFocus(DetailRow.HEADER))
                            .scrollToTopOnFocus(detailListState, scope) {
                                // Not while a menu's hand-back is in flight: the
                                // focus the header sees then is the framework's
                                // temporary pick, not the viewer's destination
                                // (see the modifier).
                                handFocusBack.pending == null
                            }
                    ) {
                        val headerActionButtons: @Composable () -> Unit = {
                        // The action row's COLUMN order, named once: DOWN out of
                        // a button lands on the rail below in this column (see
                        // headerActionVerticalFocus). Fixed numbers rather than a
                        // running count, so a button means the same column on a
                        // movie (no Random episode) as on a series.
                        val playColumn = 0
                        val randomColumn = 1
                        val trailerColumn = 2
                        val libraryColumn = 3
                        val likeColumn = 4
                        val dislikeColumn = 5
                        val rateColumn = 6

                        // One REMEMBERED key handler per button (2026-12-04).
                        // [headerActionVerticalFocus] builds a new lambda on
                        // every call, and a new lambda is a different Modifier
                        // element - so these buttons' modifier chains compared
                        // unequal on every recomposition of the page and all
                        // seven card bodies ran again. The 0.9.646 walk measured
                        // exactly that: 218 `churn kbcard` bodies over 36 frames,
                        // seven action cards re-run about 31 times each, and the
                        // cost sat in `uiAnimP50=12ms` with `uiLayout=0ms` and
                        // `decodeFrames=0` - composition for no new layout, no
                        // new image and no new data. Remembered on the two values
                        // the handler closes over, a button Compose skips is a
                        // button the page's own recomposition no longer pays for.
                        //
                        // ONE `remember`, indexed by column, rather than seven of
                        // them: this function is already at the JVM's 64 KB
                        // method limit, and seven inline `remember` blocks were
                        // enough to push `compileDebugKotlin` over it
                        // (`MethodTooLargeException`) on the first attempt at
                        // this fix. The lookup is smaller than the call it
                        // replaces, so the method shrinks. The list is in COLUMN
                        // order - index 0 is Play, index 6 the rating - which is
                        // what makes `headerKeys[playColumn]` the button's own
                        // handler; adding a column means adding it here.
                        val headerKeys = remember(detailRowPresence) {
                            listOf(
                                playColumn,
                                randomColumn,
                                trailerColumn,
                                libraryColumn,
                                likeColumn,
                                dislikeColumn,
                                rateColumn
                            ).map { column ->
                                headerActionVerticalFocus(column, detailRowPresence)
                            }
                        }

                        val openStreams: () -> Unit = {
                            // The viewer has taken the play action themselves, so
                            // retire the pending auto-play effect before this
                            // navigation (HD-P2-1). For a series that is still
                            // loading episodes the effect is deliberately
                            // parked - it has not set `autoPlayed` yet - and the
                            // Play button is already live, so a short press in
                            // that window used to navigate here AND then have the
                            // effect fire a second `onNavigateStreams` once the
                            // episodes landed. That second pass also issued its
                            // own ManualSourceSelection.request, which is what
                            // made the picker open instead of auto-selecting.
                            // The menu rows below clear this again on purpose:
                            // they hand the press back to the effect.
                            autoPlayed = true
                            // This press NAMES the request, so it waits for the
                            // resolved root id before building the target: a
                            // press that lands while the TMDB external-ids
                            // lookup is still in flight would otherwise use the
                            // catalog id and ask for another title's streams
                            // (see DetailViewModel.awaitStreamRootId).
                            scope.launch {
                                onNavigateStreams(
                                    playTargetFor(viewModel.awaitStreamRootId(id)),
                                    id,
                                    type,
                                    m.poster,
                                    backdropUrl,
                                    clearLogoUrl,
                                    m.description,
                                    tmdbDetail?.credits?.cast.orEmpty()
                                )
                            }
                        }

                        KBCard(
                            onClick = openStreams,
                            // Long press opens the play menu (Play Manually /
                            // Play from Beginning) rather than going straight
                            // into the picker: with only the manual route there
                            // was no way to ask this button to start the title
                            // over.
                            onLongClick = { playButtonMenu = true },
                            // The three icon-only controls in this row are
                            // BUTTONS, not cards: a pill edge and the button
                            // step of the focus scale, so they read the same as
                            // every other control the viewer presses.
                            shape = KBShapePill,
                            focusedScale = KBFocusButton,
                            modifier = Modifier
                                .kbCustomActions(
                                    listOf(
                                        KBCustomAction(
                                            label = stringResource(R.string.detail_play_from_beginning)
                                        ) {
                                            startOver = true
                                            autoPlayed = false
                                            playPress++
                                        },
                                        KBCustomAction(
                                            label = stringResource(R.string.detail_play_manually)
                                        ) {
                                            manualPick = true
                                            autoPlayed = false
                                            playPress++
                                        }
                                    )
                                )
                                .testTag("detail_play_button")
                                .padding(end = 8.dp)
                                .onFocusChanged {
                                    playFocused = it.isFocused || it.hasFocus
                                }
                                .focusRequester(
                                    playButtonFocusRequester
                                )
                                // DOWN is the genre chips (or the first row
                                // this page has), in this button's column; UP
                                // is the top of the page and stays.
                                .onPreviewKeyEvent(headerKeys[playColumn])
                        ) {
                            // Wider labeled Play pill: the state name is now
                            // visible beside the brand mark, in a fixed-width
                            // slot so fresh/resume/next-episode labels never
                            // shift the neighboring circular secondaries.
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.widthIn(min = 136.dp)
                            ) {
                                IconButtonBody(
                                    // The logo/icon's ringed brass play button
                                    // rather than the bare control-bar triangle, so
                                    // the detail PLAY control matches the brand.
                                    iconRes = R.drawable.ic_brand_play,
                                    // The label is visible below and still carries
                                    // its name for TalkBack.
                                    contentDescription = playLabel,
                                    progress = resumeProgress,
                                    focused = playFocused
                                )
                                Text(
                                    text = playLabel,
                                    color = if (playFocused) KBAccentText else KBTextHi,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 2.dp, end = 12.dp)
                                )
                            }
                        }

                        if (normalizedType == "series") {
                            val randomScope = scope
                            KBCard(
                                onClick = {
                                    // A random episode needs an aired pick, which
                                    // takes a TMDB lookup — so the button resolves it
                                    // first and then opens the same way Play does.
                                    // Every branch navigates, so the pending
                                    // auto-play effect is retired here too
                                    // (HD-P2-1).
                                    autoPlayed = true
                                    randomScope.launch {
                                        val pick = randomAiredEpisode(
                                            context = context,
                                            showId = id,
                                            showType = type,
                                            excludeSeason = effectiveSeason,
                                            excludeEpisode =
                                                resolvedTargetEpisode?.episodeNumber
                                        )
                                        if (pick == null) {
                                            // Nothing aired to choose from: play the
                                            // target the Play button would have -
                                            // built from the root id this screen
                                            // waited for, like that press.
                                            onNavigateStreams(
                                                playTargetFor(
                                                    viewModel.awaitStreamRootId(id)
                                                ),
                                                id,
                                                type,
                                                m.poster,
                                                backdropUrl,
                                                clearLogoUrl,
                                                m.description,
                                                tmdbDetail?.credits?.cast.orEmpty()
                                            )
                                            return@launch
                                        }
                                        val randomName = pick.name
                                            ?.takeIf { it.isNotBlank() }
                                        onNavigateStreams(
                                            StreamsTarget(
                                                contentType = "series",
                                                streamId = pick.streamId,
                                                title = buildString {
                                                    append("$displayName S${pick.season}")
                                                    append(" E${pick.episode}")
                                                    if (randomName != null) append(" • $randomName")
                                                },
                                                displayName = displayName,
                                                season = pick.season,
                                                episode = pick.episode,
                                                // The player resumes this episode's own
                                                // saved progress when it has any.
                                                resumePositionMs = 0L,
                                                totalEpisodesInSeason = pick.episodeCount,
                                                runtimeMinutes = pick.runtimeMinutes,
                                                randomEpisodes = true,
                                                year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                                                    ?.take(4)?.toIntOrNull()
                                            ),
                                            id,
                                            type,
                                            m.poster,
                                            backdropUrl,
                                            clearLogoUrl,
                                            m.description,
                                            tmdbDetail?.credits?.cast.orEmpty()
                                        )
                                    }
                                },
                                shape = KBShapePill,
                                focusedScale = KBFocusButton,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .onFocusChanged {
                                        randomFocused = it.isFocused || it.hasFocus
                                    }
                                    .onPreviewKeyEvent(headerKeys[randomColumn])
                            ) {
                                IconButtonBody(
                                    iconRes = R.drawable.ic_detail_shuffle,
                                    contentDescription = stringResource(R.string.detail_random_episode),
                                    focused = randomFocused
                                )
                            }
                        }

                        if (trailerVideo != null) {
                            KBCard(
                                onClick = {
                                    playTrailer(context)
                                },
                                shape = KBShapePill,
                                focusedScale = KBFocusButton,
                                modifier = Modifier
                                    .onFocusChanged {
                                        trailerActionFocused = it.isFocused || it.hasFocus
                                    }
                                    .onPreviewKeyEvent(headerKeys[trailerColumn])
                            ) {
                                IconButtonBody(
                                    iconRes = R.drawable.ic_detail_trailer,
                                    contentDescription = stringResource(R.string.home_trailer),
                                    // The same flag that warms the trailer
                                    // pipeline once this button is focused.
                                    focused = trailerActionFocused
                                )
                            }
                        }

                        // Keep this title, right after the trailer: an outline
                        // bookmark that fills in once it is saved, and turns the
                        // page's own title into a one-press toggle instead of
                        // only offering an add somewhere else in the app.
                        val libraryMenuHost = LocalPosterMenuHost.current
                        val libraryActions = com.kennyb1201.kbstream.ui.components
                            .simklStatusActions(
                                context = context,
                                target = libraryButtonTarget,
                                knownStatus = simklKnownStatus,
                                onPicked = { picked ->
                                    simklKnownStatus = picked
                                    libraryButtonMenu = false
                                },
                                onCompleted = {
                                    libraryButtonTarget.tmdbId?.let { tmdbId ->
                                        viewModel.markPosterWatched(
                                            tmdbId,
                                            libraryButtonTarget.mediaType
                                        )
                                    }
                                }
                            )
                            .toMenuSemanticsActions() + listOf(
                            KBCustomAction(
                                label = stringResource(
                                    if (inLibrary) {
                                        R.string.app_in_library
                                    } else {
                                        R.string.app_add_to_library
                                    }
                                )
                            ) {
                                LibraryAdds.toggle(context, libraryButtonTarget) {}
                            },
                            KBCustomAction(
                                label = stringResource(R.string.app_add_to_list)
                            ) {
                                libraryMenuHost.openListPicker(
                                    libraryButtonTarget,
                                    invokerKey = "detail_library_button"
                                )
                            }
                        )
                        KBCard(
                            onClick = {
                                val wasSaved = inLibrary
                                val name = libraryButtonTarget.title
                                // The press acts on the state the button is
                                // SHOWING - an outline bookmark adds, a filled
                                // one removes - and the button is repainted from
                                // the store's answer, so it can never claim a
                                // save that did not happen.
                                LibraryAdds.toggle(context, libraryButtonTarget) { nowSaved ->
                                    inLibrary = nowSaved
                                    val changed = nowSaved != wasSaved
                                    feedback.show(
                                        text = when {
                                            changed && nowSaved -> "Added to My List: $name"
                                            changed -> "Removed from My List: $name"
                                            wasSaved -> "Couldn't remove $name"
                                            else -> "Couldn't add $name"
                                        },
                                        isError = !changed
                                    )
                                }
                            },
                            // The hold is the same menu every poster raises,
                            // so "Add to list…" and the title's other rows are
                            // reachable from the page being read.
                            onLongClick = { libraryButtonMenu = true },
                            shape = KBShapePill,
                            focusedScale = KBFocusButton,
                            modifier = Modifier
                                .kbCustomActions(libraryActions)
                                .padding(start = 8.dp)
                                .onFocusChanged {
                                    libraryFocused = it.isFocused || it.hasFocus
                                }
                                .focusRequester(libraryButtonFocusRequester)
                                .onPreviewKeyEvent(headerKeys[libraryColumn])
                        ) {
                            IconButtonBody(
                                iconRes = if (inLibrary) {
                                    R.drawable.ic_detail_bookmark_filled
                                } else {
                                    R.drawable.ic_detail_bookmark_outline
                                },
                                // Keeps what the mark means available to
                                // TalkBack, since the glyph alone says it.
                                contentDescription = if (inLibrary) {
                                    "Remove from My List"
                                } else {
                                    "Add to My List"
                                },
                                // A filled mark is a STATE mark, not a tint:
                                // only the colour follows focus (spec F5).
                                focused = libraryFocused
                            )
                        }

                        // Taste, after the Library toggle: thumbs down first
                        // looks natural but thumbs UP is the one the viewer
                        // reaches for, so the like sits first and the dislike
                        // beside it. Outline until the signal lands, filled
                        // once it has - the bookmark pair's own grammar, so the
                        // row reads as one set of state marks. Not a tracker
                        // control and not a dialog: a press records the signal
                        // and says so, and pressing the active thumb again takes
                        // it back off.
                        KBCard(
                            onClick = { pressTaste(TasteSignals.LIKE) },
                            shape = KBShapePill,
                            focusedScale = KBFocusButton,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .onFocusChanged {
                                    likeFocused = it.isFocused || it.hasFocus
                                }
                                .onPreviewKeyEvent(headerKeys[likeColumn])
                        ) {
                            IconButtonBody(
                                iconRes = if (tasteSignal == TasteSignals.LIKE) {
                                    R.drawable.ic_detail_thumb_up_filled
                                } else {
                                    R.drawable.ic_detail_thumb_up_outline
                                },
                                // The glyph alone never says which thumb this
                                // is or what pressing it again does, so
                                // TalkBack is told both.
                                contentDescription = if (tasteSignal == TasteSignals.LIKE) {
                                    stringResource(R.string.detail_liked_tap_to_remove_your_like)
                                } else {
                                    stringResource(R.string.detail_like_this_title)
                                },
                                focused = likeFocused
                            )
                        }

                        KBCard(
                            onClick = { pressTaste(TasteSignals.DISLIKE) },
                            shape = KBShapePill,
                            focusedScale = KBFocusButton,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .onFocusChanged {
                                    dislikeFocused = it.isFocused || it.hasFocus
                                }
                                .onPreviewKeyEvent(headerKeys[dislikeColumn])
                        ) {
                            IconButtonBody(
                                iconRes = if (tasteSignal == TasteSignals.DISLIKE) {
                                    R.drawable.ic_detail_thumb_down_filled
                                } else {
                                    R.drawable.ic_detail_thumb_down_outline
                                },
                                contentDescription =
                                    if (tasteSignal == TasteSignals.DISLIKE) {
                                        stringResource(R.string.detail_disliked_tap_to_remove_your_dislike)
                                    } else {
                                        stringResource(R.string.detail_dislike_this_title)
                                    },
                                focused = dislikeFocused
                            )
                        }

                        // The numeric rating, beside the thumbs. Icon-plus-text
                        // rather than icon-only: the pill carries the state it
                        // would change, and a glyph cannot say "8/10".
                        val rateDesc = tasteRating?.let {
                            stringResource(R.string.detail_rating_current_desc, it)
                        } ?: stringResource(R.string.app_rate_this_title)
                        val rateText = tasteRating?.let {
                            "$it/10"
                        } ?: stringResource(R.string.detail_rate_short)
                        KBCard(
                            onClick = { ratingDialog = true },
                            shape = KBShapePill,
                            focusedScale = KBFocusButton,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .onFocusChanged {
                                    rateFocused = it.isFocused || it.hasFocus
                                }
                                .onPreviewKeyEvent(headerKeys[rateColumn])
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .semantics {
                                        contentDescription = rateDesc
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = rateText,
                                    // The row's only text, and it reads as one
                                    // set with the glyphs beside it: accent
                                    // while focused, KBTextHi otherwise (spec
                                    // 2026-11-28, F3).
                                    color = if (rateFocused) KBAccentText else KBTextHi,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        }
                        headerActionButtons()
                    }

                    Column(
                        modifier = Modifier
                            .padding(
                                start = 24.dp,
                                end = 24.dp,
                                bottom = 6.dp
                            )
                            .scrollToTopOnFocus(detailListState, scope) {
                                handFocusBack.pending == null
                            }
                    ) {
                        val heroMetaAndGenres: @Composable () -> Unit = {
                        val metaLine = remember(
                            m,
                            tmdbDetail,
                            type,
                            mdbListRatings,
                            animeIdentity
                        ) {
                            val yearInfo =
                                if (normalizedType == "series") {
                                    tmdbDetail?.seriesYearRange()
                                        ?: tmdbDetail?.releaseYear()
                                        ?: m.releaseInfo
                                } else {
                                    tmdbDetail?.movieYear()
                                        ?: m.releaseInfo
                                }

                            listOfNotNull(
                                tmdbDetail?.certification(
                                    !isSeriesType(type)
                                ),
                                yearInfo,
                                when {
                                    type.equals(
                                        "series",
                                        ignoreCase = true
                                    ) ->
                                        tmdbDetail
                                            ?.seriesStatusLabel()
                                            ?.uppercase()

                                    type.equals(
                                        "movie",
                                        ignoreCase = true
                                    ) ->
                                        tmdbDetail
                                            ?.movieStatusTag()
                                            ?.uppercase()

                                    else -> null
                                },
                                formatRuntimeLabel(
                                    tmdbDetail?.runtime,
                                    m.runtime
                                ),
                                m.language?.takeIf { it.isNotBlank() }?.uppercase(),
                                // IMDb score, and ONLY when the RATINGS strip
                                // below cannot show it (spec audit 2026-11-18,
                                // Detail M1). The strip draws an IMDb chip from
                                // MDBList, and this line preferred that same
                                // figure - so on any title with MDBList ratings
                                // the page printed one number twice, three rows
                                // apart, while the comment here claimed the
                                // strip was its only source. Now: MDBList sends
                                // an IMDb figure -> the chip is the one place it
                                // appears; it does not -> the meta add-on's own
                                // rating is printed here, where no chip exists to
                                // duplicate it.
                                m.imdbRating
                                    ?.takeIf { rating ->
                                        rating.isNotBlank() &&
                                            mdbListRatings?.imdb
                                                ?.isNotBlank() != true
                                    }
                                    ?.let { "IMDb $it" },
                                // AniList's community score, labelled so the two
                                // scores on this screen can never be confused
                                // (F3). Absent when AniList has none.
                                com.kennyb1201.kbstream.data.anime.aniListScoreLabel(
                                    animeIdentity.averageScore
                                ),
                                // MAL's own score and rank, labelled so three
                                // scores on one line can never be confused
                                // (spec 2026-11-13, F4). Both are absent for a
                                // title MAL does not score - and for every
                                // live-action title, which has no MAL id at all.
                                com.kennyb1201.kbstream.data.anime.malScoreLabel(
                                    mean = animeIdentity.malScore,
                                    rank = animeIdentity.malRank
                                ),
                                // AniList's next airing episode, and ONLY when
                                // TMDB has none: one next-episode line, never two.
                                com.kennyb1201.kbstream.data.anime.aniListNextAiringLabel(
                                    episode = animeIdentity.nextAiringEpisode,
                                    airingAtSeconds = animeIdentity.nextAiringAtSeconds,
                                    tmdbHasNextEpisode = tmdbDetail?.nextEpisodeToAir != null
                                )
                            ).joinToString(" • ")
                        }

                        if (metaLine.isNotBlank()) {
                            Text(
                                metaLine,
                                color = KBTextHi,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                // TWO lines, like the phone's (spec audit
                                // 2026-11-18, Detail M2). This line is a long
                                // `` • ``-joined run - certification, year,
                                // status, runtime, language, and up to three
                                // scores - and one line ellipsised the TAIL, so
                                // the scores this page exists to show were the
                                // first casualties on a narrow hero.
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(
                                    top = 2.dp
                                )
                            )
                        }

                        // Genre and keyword pills live on Details only (spec
                        // 2026-12-20); the meta line above stays on every tab.
                        // Both gates mirror DetailTabChain.rowPresence's
                        // non-Details post-scope (`hasGenreRow = false,
                        // hasKeywordsRow = false`), so presence and paint cannot
                        // drift. The layout shift is instant: no animated height
                        // to fight focus geometry.
                        if (activeTab == DetailTab.DETAILS && genreChips.isNotEmpty()) {
                            RailRow(
                                state = genreRowState,
                                // Start/end insets live INSIDE the row's clip
                                // bounds so the focused chip's 2dp border +
                                // glow (which paint outside the chip bounds)
                                // don't get sliced at the row's edge — same
                                // treatment as the keyword rail below.
                                contentPadding = PaddingValues(
                                    start = 6.dp,
                                    end = 6.dp,
                                    top = 6.dp,
                                    bottom = 6.dp
                                ),
                                // No row-level handler: UP and DOWN are decided
                                // by the chip itself (see its own handler
                                // below), exactly as the network and production
                                // rails do. The row's focusRestorer would answer
                                // a vertical press with whichever chip it was
                                // LAST left on, and its old single-case DOWN
                                // (a series with no tags) is now the chain's own
                                // job (see DetailFocusChain).
                                modifier = Modifier
                                    .focusGroup()
                                    .focusRestorer()
                                    .then(traceRowFocus(DetailRow.GENRE))
                                    .then(
                                        rememberDetailRailGlide(
                                            state = genreRowState,
                                            enabled = detailGlide.enabled,
                                            onGlideActiveChange = detailGlide.onActiveChange
                                        ) { index ->
                                            chipColumnRequesters[GENRE_ROW_KEY]
                                                ?.getOrNull(index)
                                        }
                                    )
                            ) {
                                itemsIndexed(
                                    genreChips,
                                    key = { _, genre -> genre.key }
                                ) { genreIndex, genre ->
                                    val chipKey = genre.key
                                    val chipFocusRequester =
                                        remember(chipKey) {
                                            FocusRequester()
                                        }
                                    if (genre.navigable) {
                                        RegisterRailRequester(
                                            railFocusRequesters,
                                            chipKey,
                                            chipFocusRequester
                                        )
                                        // Filed by column like every rail inside the
                                        // list, so a press INTO this header rail from
                                        // the tag rail below is aimed at the chip in
                                        // the column it came from (see focusRow).
                                        registerChipColumn(
                                            GENRE_ROW_KEY,
                                            genreIndex,
                                            chipFocusRequester
                                        )

                                        GenreChip(
                                            name = genre.name,
                                            onClick = {
                                                rememberReturnTarget(
                                                    GENRE_ROW_KEY,
                                                    chipKey,
                                                    genreIndex
                                                )
                                                if (genre.id > 0) {
                                                    onNavigateTag(
                                                        genre.id,
                                                        genre.name,
                                                        false
                                                    )
                                                }
                                            },
                                            modifier = Modifier
                                                .focusRequester(
                                                    chipFocusRequester
                                                )
                                                // The page's one vertical handoff,
                                                // answered by the chip because this
                                                // rail sits in the fixed header: UP
                                                // is the PLAY row above it and DOWN is
                                                // the tag rail below (or the episode
                                                // section on a series with no tags),
                                                // both decided by the chain (see
                                                // DetailFocusChain).
                                                .onPreviewKeyEvent(
                                                    detailRowVerticalFocus(
                                                        DetailRow.GENRE,
                                                        genreIndex,
                                                        detailRowPresence
                                                    )
                                                )
                                                .padding(
                                                    end = 8.dp
                                                )
                                        )
                                    } else {
                                        GenreChipUnresolved(
                                            name = genre.name
                                        )
                                    }
                                }
                            }
                        }
                        if (activeTab == DetailTab.DETAILS && keywords.isNotEmpty()) {
                            RailRow(
                                state = keywordsRowState,
                                contentPadding = PaddingValues(
                                    start = 6.dp,
                                    end = 6.dp,
                                    top = 2.dp,
                                    bottom = 6.dp
                                ),
                                modifier = Modifier
                                    .focusGroup()
                                    .focusRestorer()
                                    .then(traceRowFocus(DetailRow.KEYWORDS))
                                    .then(
                                        rememberDetailRailGlide(
                                            state = keywordsRowState,
                                            enabled = detailGlide.enabled,
                                            onGlideActiveChange = detailGlide.onActiveChange
                                        ) { index ->
                                            chipColumnRequesters[KEYWORDS_ROW_KEY]
                                                ?.getOrNull(index)
                                        }
                                    )
                            ) {
                                itemsIndexed(
                                    keywords,
                                    key = { _, kw -> "keyword:${kw.id}" }
                                ) { keywordIndex, kw ->
                                    val chipKey = "keyword:${kw.id}"
                                    val chipFocusRequester =
                                        remember(kw.id) {
                                            FocusRequester()
                                        }
                                    RegisterRailRequester(
                                        railFocusRequesters,
                                        chipKey,
                                        chipFocusRequester
                                    )
                                    registerChipColumn(
                                        KEYWORDS_ROW_KEY,
                                        keywordIndex,
                                        chipFocusRequester
                                    )
                                    KeywordChip(
                                        name = kw.name,
                                        onClick = {
                                            rememberReturnTarget(
                                                KEYWORDS_ROW_KEY,
                                                chipKey,
                                                keywordIndex
                                            )
                                            if (kw.id > 0) {
                                                onNavigateTag(
                                                    kw.id,
                                                    kw.name,
                                                    true
                                                )
                                            }
                                        },
                                        modifier = Modifier
                                            .focusRequester(chipFocusRequester)
                                            .onPreviewKeyEvent(
                                                detailRowVerticalFocus(
                                                    DetailRow.KEYWORDS,
                                                    keywordIndex,
                                                    detailRowPresence
                                                )
                                            )
                                            .padding(end = 6.dp)
                                    )
                                }
                            }
                        }
                        }
                        heroMetaAndGenres()
                    }

                    // The strip: pinned under the header tag cluster, above the
                    // list, and composed whether or not the selected tab has
                    // loaded - the row every press can land on. It is keyed so
                    // late keyword arrival above it never rebuilds its focus
                    // nodes. The overview is the first row of the Details tab.
                    key("detail-tab-strip") {
                    DetailTabStrip(
                        tabs = availableTabs,
                        selected = activeTab,
                        requesters = tabFocusRequesters,
                        stripFocused = tabStripFocused,
                        onStripFocusChanged = { tabStripFocused = it },
                        onSelect = { tab ->
                            tabChosenByViewer = true
                            detailTabInteractionFence = true
                            activeTab = tab
                            DetailTabMemory.record(detailKey, tab)
                        },
                        onStep = { delta ->
                            // Walk the pills that are ON SCREEN: the stable,
                            // keyed strip the viewer is holding (see
                            // DetailTabChain.stableTabs).
                            val next = DetailTabChain.step(activeTab, delta, availableTabs)
                            tabChosenByViewer = true
                            activeTab = next
                            detailTabInteractionFence = true
                            DetailTabMemory.record(detailKey, next)
                            scope.launch {
                                runCatching {
                                    tabFocusRequesters.getValue(next).requestFocus()
                                }
                            }
                        },
                        onUp = {
                            // A CHAIN MOVE, not a raw launch (spec 2026-11-27).
                            //
                            // This handler lands on Play - by geometry, or
                            // through focusTopOfPage's fallback - and a HEADER
                            // gain with no move in flight is exactly what the
                            // reclaim reads as a theft (see traceRowFocus). So
                            // the strip's own deliberate landing used to file a
                            // reclaim for TABS and yank the viewer straight back
                            // onto the pill: press UP, land on Play, be returned
                            // to the strip, press UP again. Every other surface's
                            // UP/DOWN already runs through startFocusMove (HEADER,
                            // EPISODES, OVERVIEW, MEDIA); the strip was the only
                            // one that bypassed it, which is also why its presses
                            // were invisible in the paste - the loop's moves
                            // looked like disposals because no move was ever
                            // traced.
                            //
                            // Through the move, the landing is the page's own
                            // in-flight move: the gain arm sees chainMoveActive
                            // and hands the row to the press instead of filing a
                            // reclaim, the reclaim effect stays suppressed while
                            // the landing retries, and a repeat press coalesces
                            // (traced `via=coalesced`) instead of restarting the
                            // move from nothing.
                            //
                            // No presence argument: the strip is painted while
                            // the page's rows are still arriving, so the move (and
                            // its coalesce line) reads the presence that actually
                            // landed ([latestRowPresence]), not a stale capture.
                            startFocusMove(DetailRow.TABS, DetailFocusDirection.UP) {
                                // The genre chips are painted directly above
                                // the strip; the search is the honest way to
                                // reach whichever one is in the viewer's
                                // column, and PLAY above them is its fallback.
                                if (!focusByGeometry(DetailFocusDirection.UP)) {
                                    focusTopOfPage("strip-up")
                                }
                            }
                        },
                        onDown = {
                            // The same move discipline, for the other two
                            // reasons it exists: a repeat DOWN now coalesces into
                            // an entry that is still retrying its tab's first row
                            // instead of restarting it from nothing (the class of
                            // bug COALESCE was added for), and the press is in the
                            // trace. DOWN cannot produce the UP fight above -
                            // enterTabContent only ever lands on a content row or
                            // the content sink, never on HEADER.
                            startFocusMove(DetailRow.TABS, DetailFocusDirection.DOWN) {
                                enterTabContent()
                            }
                        },
                        modifier = Modifier.then(traceRowFocus(DetailRow.TABS))
                    )
                    }

                    // The content region's focus sink: 1dp, transparent, and
                    // focusable only while a DOWN out of the strip is looking
                    // for a landing (see `enterTabContent`). Placed at the TOP
                    // of the region so the platform's own search from it goes
                    // DOWN into the tab's first row.
                    Box(
                        modifier = Modifier
                            .size(1.dp)
                            .alpha(0f)
                            .focusRequester(tabContentFocusSink)
                            .focusProperties { canFocus = tabContentSinkArmed }
                            .focusable()
                            .onFocusChanged { state ->
                                tabContentSinkHoldsFocus = state.isFocused
                                if (!state.isFocused && tabContentSinkArmed) {
                                    tabContentSinkArmed = false
                                }
                            }
                            // The sink's own presses (rule 4): while a tab's
                            // rows are still arriving it is the only focusable
                            // surface inside the tab, so UP must still reach
                            // the strip and DOWN must be the first row the
                            // moment one exists - never a dead key.
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) {
                                    false
                                } else {
                                    when (event.key) {
                                        Key.DirectionUp -> {
                                            scope.launch { focusTabStrip() }
                                            true
                                        }

                                        Key.DirectionDown -> {
                                            scope.launch {
                                                val rows = DetailTabChain.rowPresence(
                                                    activeTab,
                                                    latestPageRowPresence.value
                                                        ?: detailRowPresence
                                                )
                                                val target = DetailTabChain.firstRow(
                                                    activeTab,
                                                    rows
                                                )
                                                val landing = target?.let { asked ->
                                                    askRow(
                                                        asked,
                                                        0,
                                                        DetailRow.TABS,
                                                        DetailFocusDirection.DOWN,
                                                        rows
                                                    )
                                                }
                                                val name = target?.name ?: "none"
                                                DetailTrace.note(
                                                    "detail sink DOWN -> $name " +
                                                        "landed=${landing?.landed == true} " +
                                                        "verified=${landing?.verified == true} " +
                                                        "via=${landing?.via?.name?.lowercase() ?: "none"} " +
                                                        "observed=${landing?.observed?.name ?: "none"}"
                                                )
                                                if (landing?.landed != true) {
                                                    fallThroughIfMidPage(
                                                        DetailRow.TABS,
                                                        DetailFocusDirection.DOWN,
                                                        rows
                                                    )
                                                }
                                            }
                                            true
                                        }

                                        else -> false
                                    }
                                }
                            }
                    )

                    // THE SINK'S HANDOFF (spec 2026-11-21, rule 4). While the
                    // sink holds the focus, the moment the tab's first row
                    // composes it takes the focus - traced, bounded, and
                    // only on a real change in presence, so a tab that is
                    // genuinely empty leaves the sink enterable instead of
                    // bouncing the viewer to the header.
                    LaunchedEffect(
                        tabContentSinkHoldsFocus,
                        activeTab,
                        detailRowPresence
                    ) {
                        if (!tabContentSinkHoldsFocus) return@LaunchedEffect
                        val rows = DetailTabChain.rowPresence(
                            activeTab,
                            latestPageRowPresence.value ?: detailRowPresence
                        )
                        val target = DetailTabChain.firstRow(activeTab, rows)
                            ?: return@LaunchedEffect
                        val landing =
                            if (target == DetailRow.MEDIA) {
                                askMediaStrip(DetailRow.TABS)
                            } else {
                                askRow(
                                    target,
                                    0,
                                    DetailRow.TABS,
                                    DetailFocusDirection.DOWN,
                                    rows
                                )
                            }
                        DetailTrace.note(
                            "detail sink handoff -> ${target.name} " +
                                "landed=${landing.landed} verified=${landing.verified} " +
                                "via=${landing.via.name.lowercase()} " +
                                "observed=${landing.observed?.name ?: "none"}"
                        )
                    }

                    // A Ratings press with autoplay on resumes from the same
                    // per-episode history row the episode card reads, and
                    // counts the target season's aired episodes.
                    fun playRatingEpisode(episode: ResolvedEpisode, season: Int) {
                        val resumeRow = inProgressByStreamId[episode.streamId]
                            ?: resumeInfo?.takeIf {
                                it.episodeStreamId == episode.streamId
                            }
                        val target = episodeStreamsTarget(
                            episode = episode,
                            season = season,
                            resume = resumeRow,
                            totalEpisodesInSeason = seasonEpisodeNumbersFor(season)?.size,
                            displayName = displayName,
                            year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                                ?.take(4)?.toIntOrNull()
                        )
                        onNavigateStreams(
                            target,
                            id,
                            type,
                            m.poster,
                            backdropUrl,
                            clearLogoUrl,
                            episode.overview ?: m.description,
                            tmdbDetail?.credits?.cast.orEmpty()
                        )
                    }

                    fun pressRatingCell(season: Int, episode: Int) {
                        val autoPlay = AppPreferences.getAutoSelectStream(context)
                        val resolved = ratingsEpisodesBySeason[season]
                            ?.firstOrNull { it.episodeNumber == episode }
                        if (
                            autoPlay &&
                            resolved != null &&
                            !isEpisodeUnavailable(resolved.airDate, today)
                        ) {
                            ratingsPendingPlay = null
                            playRatingEpisode(resolved, season)
                            return
                        }
                        if (autoPlay && resolved == null) {
                            ratingsPendingPlay = season to episode
                            viewModel.loadRatingsSeasonEpisodes(season)
                            return
                        }
                        ratingsPendingPlay = null
                        jumpToRatingEpisode(season, episode)
                    }

                    LaunchedEffect(
                        ratingsPendingPlay,
                        ratingsEpisodesBySeason,
                        activeTab,
                        today
                    ) {
                        val pending = ratingsPendingPlay ?: return@LaunchedEffect
                        if (activeTab != DetailTab.RATINGS) {
                            ratingsPendingPlay = null
                            return@LaunchedEffect
                        }
                        val listing = ratingsEpisodesBySeason[pending.first]
                            ?: return@LaunchedEffect
                        ratingsPendingPlay = null
                        val episode = listing.firstOrNull {
                            it.episodeNumber == pending.second
                        } ?: return@LaunchedEffect
                        if (isEpisodeUnavailable(episode.airDate, today)) {
                            jumpToRatingEpisode(pending.first, pending.second)
                        } else {
                            playRatingEpisode(episode, pending.first)
                        }
                    }

                    LaunchedEffect(activeTab) {
                        // Genre and keyword pills live on Details only (spec
                        // 2026-12-20): a programmatic switch to any non-Details
                        // tab (history default or touch) can leave focus on a
                        // pill row that tab hides. Move it to the keyed strip
                        // instead of stranding it on a disposed chip; normal
                        // strip LEFT/RIGHT switches already hold the strip and
                        // skip this guard.
                        if (
                            activeTab != DetailTab.DETAILS &&
                            (focusedRowNow == DetailRow.GENRE ||
                                focusedRowNow == DetailRow.KEYWORDS)
                        ) {
                            focusTabStrip()
                        }
                        if (activeTab == DetailTab.RATINGS) {
                            runCatching { detailListState.scrollToItem(0, 0) }
                        }
                    }

                    LazyColumn(
                        state = detailListState,
                        // Dig four: Detail had no pre-composition either, so the
                        // row below the viewport was composed on the frame the
                        // scroll reached it. Half a viewport each way, filled
                        // while the page is idle (the window rides
                        // `detailListState`).
                        modifier = Modifier
                            .weight(1f, fill = true)
                            .fillMaxWidth()
                            // PASSIVE CONTAINER (spec 2026-11-21, rule 1). The
                            // list used to carry its own `focusRestorer` and
                            // make its own focus decisions beside the chain -
                            // a requestFocus() the chain had verified could be
                            // taken back a frame later by this restorer. The
                            // chain is the only thing that moves focus now;
                            // the list only groups its rows so a search stays
                            // inside them.
                            .focusGroup(),
                        contentPadding = PaddingValues(
                            top = if (activeTab == DetailTab.RATINGS) 0.dp else 6.dp
                        )
                    ) {
                        if (activeTab == DetailTab.RATINGS) {
                            // E6: the empty explanation paints first; the dash
                            // grid follows below, never after the reason.
                            if (!ratingsHasScores && !kidsBlocked) {
                                item(
                                    key = "ratings-empty-first",
                                    contentType = "status"
                                ) {
                                    val emptyRes = DetailTabChain.placeholderRes(
                                        DetailTab.RATINGS,
                                        rowsStillArriving() ||
                                            ratingsSeasonLoading.isNotEmpty()
                                    ) ?: R.string.detail_placeholder_ratings_empty
                                    Text(
                                        text = stringResource(emptyRes),
                                        color = KBTextLo,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 12.dp,
                                            bottom = 8.dp
                                        )
                                    )
                                }
                            }
                            item(
                                key = RATINGS_GRID_ROW_KEY,
                                contentType = "ratings-grid"
                            ) {
                                DetailRatingsTab(
                                    detailKey = detailKey,
                                    columns = ratingsColumns,
                                    source = ratingsSource,
                                    imdbRatings = episodeRatings,
                                    malRatings = episodeMalRatings,
                                    today = today,
                                    episodesBySeason = ratingsEpisodesBySeason,
                                    onRequestSeason = { season ->
                                        viewModel.loadRatingsSeasonEpisodes(season)
                                    },
                                    spoilerFree = spoilerFreeEnabled,
                                    parentId = id,
                                    completedEpisodeIds = completedEpisodeIdsState.value,
                                    watchedEpisodeKeys = watchedEpisodeKeys,
                                    simklWatchedEpisodes = simklWatchedEpisodes,
                                    startedStreamIds = startedStreamIds,
                                    onCellPress = { season, episode ->
                                        pressRatingCell(season, episode)
                                    },
                                    onFocusMoved = { ratingsPendingPlay = null },
                                    onExitToStrip = {
                                        ratingsPendingPlay = null
                                        scope.launch { focusTabStrip() }
                                    },
                                    gridFocusRequester = ratingsGridFocusRequester,
                                    loadingSeasons = ratingsSeasonLoading,
                                    // The grid takes the list viewport's height
                                    // (content padding is 0 on this tab), so
                                    // the inner rows scroll against the real
                                    // visible height.
                                    modifier = Modifier
                                        .fillParentMaxHeight()
                                        .then(traceRowFocus(DetailRow.RATINGS_GRID))
                                )
                            }
                        }

                        // The overview is the FIRST item of the Details tab,
                        // directly under the strip (2026-11-22). It is no
                        // longer fixed header content: switching to another
                        // tab removes it, and the header is shorter on every
                        // tab as a result. Collapsed/expanded and the View
                        // more toggle are unchanged.
                        if (activeTab == DetailTab.DETAILS && overviewText != null) {
                            item(key = OVERVIEW_ROW_KEY, contentType = "section-row") {
                                // Keyed on the text, so the states reset when the
                                // richer TMDB overview replaces the add-on's.
                                var overviewExpanded by remember(overviewText) {
                                    mutableStateOf(false)
                                }
                                var overviewOverflows by remember(overviewText) {
                                    mutableStateOf(false)
                                }
                                var overviewToggleFocused by remember {
                                    mutableStateOf(false)
                                }
                                // The chain's OVERVIEW stop. Written from an
                                // effect so the presence the presses read and
                                // the toggle actually drawn cannot disagree: an
                                // overview that fits has no toggle, and a row
                                // that is not on screen must never be landed
                                // on. The value is exposed only in the Details
                                // tab by DetailTabChain.rowPresence.
                                SideEffect { overviewToggleAvailable = overviewOverflows }
                                Column(
                                    modifier = Modifier
                                        .padding(
                                            start = 24.dp,
                                            end = 24.dp,
                                            bottom = 8.dp
                                        )
                                        .then(traceRowFocus(DetailRow.OVERVIEW))
                                ) {
                                    Text(
                                        overviewText,
                                        maxLines = if (overviewExpanded) {
                                            overviewExpandedLines
                                        } else {
                                            overviewCollapsedLines
                                        },
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { textLayoutResult ->
                                            if (
                                                !overviewExpanded &&
                                                textLayoutResult.hasVisualOverflow
                                            ) {
                                                overviewOverflows = true
                                            }
                                        },
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                    if (overviewOverflows) {
                                        Surface(
                                            onClick = {
                                                overviewExpanded = !overviewExpanded
                                            },
                                            shape = ClickableSurfaceDefaults.shape(
                                                shape = KBShapeSmall
                                            ),
                                            colors = ClickableSurfaceDefaults.colors(
                                                containerColor = Color.Transparent,
                                                contentColor = KBTextLo,
                                                focusedContainerColor = KBSurfaceRaised,
                                                focusedContentColor = KBAccentText,
                                                pressedContainerColor = KBSurfaceRaised,
                                                pressedContentColor = KBAccentText
                                            ),
                                            scale = ClickableSurfaceDefaults.scale(
                                                focusedScale = KBFocusChip,
                                                pressedScale = KBFocusPressed
                                            ),
                                            border = ClickableSurfaceDefaults.border(
                                                border = Border(
                                                    border = BorderStroke(
                                                        1.dp,
                                                        KBTextLo.copy(alpha = 0.35f)
                                                    ),
                                                    shape = KBShapeSmall
                                                ),
                                                focusedBorder = Border(
                                                    border = KBFocusBorder,
                                                    shape = KBShapeSmall
                                                )
                                            ),
                                            glow = ClickableSurfaceDefaults.glow(
                                                focusedGlow = rememberSettledGlow(
                                                    focused = overviewToggleFocused,
                                                    elevation = KBFocusGlowSmall
                                                )
                                            ),
                                            // The same room the actor page's
                                            // biography pill takes: the scale,
                                            // ring and glow are drawn outside
                                            // this Surface, so the room goes
                                            // INSIDE it and the offset cancels
                                            // it - the toggle is drawn where it
                                            // was.
                                            modifier = Modifier
                                                .padding(KBFocusChipInset)
                                                .offset(
                                                    x = -KBFocusChipInset,
                                                    y = -KBFocusChipInset
                                                )
                                                .focusRequester(overviewToggleRequester)
                                                .onFocusChanged {
                                                    overviewToggleFocused =
                                                        it.isFocused || it.hasFocus
                                                    if (it.isFocused) {
                                                        DetailTrace.note(
                                                            "detail toggle took the focus"
                                                        )
                                                    }
                                                }
                                                // UP is the strip above it;
                                                // DOWN is the next Details row
                                                // (see overviewToggleVerticalFocus).
                                                .onPreviewKeyEvent(
                                                    overviewToggleVerticalFocus(
                                                        detailRowPresence
                                                    )
                                                )
                                                .padding(top = 8.dp)
                                        ) {
                                            Text(
                                                text = if (overviewExpanded) {
                                                    "View less"
                                                } else {
                                                    "View more"
                                                },
                                                style =
                                                    MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(
                                                    horizontal = 10.dp,
                                                    vertical = 5.dp
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        val detailFacts = buildList {
                            tmdbDetail?.bestReleaseDate()
                                ?.let {
                                    formatDisplayDate(it)
                                }
                                ?.let {
                                    add(
                                        DetailFactItem(
                                            "Release Date",
                                            it
                                        )
                                    )
                                }

                            if (!isSeriesType(type)) {
                                tmdbDetail?.budget
                                    ?.takeIf { it > 0L }
                                    ?.let {
                                        add(
                                            DetailFactItem(
                                                "Budget",
                                                formatUsd(it)
                                            )
                                        )
                                    }

                                tmdbDetail?.revenue
                                    ?.takeIf { it > 0L }
                                    ?.let {
                                        add(
                                            DetailFactItem(
                                                "Revenue",
                                                formatUsd(it)
                                            )
                                        )
                                    }
                            }

                            // Awards, from OMDB (TMDB carries none). Movies
                            // AND shows: unlike budget/revenue above, a series
                            // has awards too. Shown only when the lookup
                            // answered with real text — no "Awards: —"
                            // placeholder — and in full: the fact row wraps
                            // rather than truncating.
                            awards
                                ?.takeIf { it.isNotBlank() }
                                ?.let {
                                    add(
                                        DetailFactItem(
                                            "Awards",
                                            it,
                                            wrap = true
                                        )
                                    )
                                }

                            m.country
                                ?.takeIf { it.isNotBlank() }
                                ?.let {
                                    add(
                                        DetailFactItem(
                                            "Country",
                                            it
                                        )
                                    )
                                }
                            }

                        // Critic/audience ratings, right under the overview.
                        // They used to render at the very BOTTOM of the page
                        // inside the REVIEWS section — under cast, network and
                        // production — so in practice they were never seen.
                        //
                        // Spec 2026-11-17, F1/F2: the "RATINGS" header the
                        // strip used to draw above them is gone, and the strip's
                        // own padding with the fact row's are trimmed, so the
                        // chips and the Release Date / Country cards hug the
                        // overview instead of sitting a header's height below
                        // it. The chips and the fact cards themselves are
                        // untouched - same sources, same items, same order.
                        //
                        // The row now needs EITHER source: MDBList's chips, or
                        // TMDB's own score as the TMDB chip. Requiring an
                        // MDBList figure meant a title with no tracker ratings
                        // showed nothing here at all, even though TMDB's score
                        // was already loaded for this screen.
                        val tmdbScore =
                            tmdbDetail
                                ?.voteAverage
                                ?.takeIf { it > 0.0 }
                        if (activeTab == DetailTab.DETAILS &&
                            !kidsBlocked &&
                            (mdbListRatings?.hasAny == true || tmdbScore != null || tvdbScore != null)
                        ) {
                            item(key = RATINGS_ROW_KEY, contentType = "section-row") {
                                MdbListRatingsStrip(
                                    ratings = mdbListRatings,
                                    tmdbFallback = tmdbScore,
                                    tvdbScore = tvdbScore,
                                    voteCount = tmdbDetail?.voteCount,
                                    // A neighbour of the poster row (F3): the
                                    // chips are focus stops, so arriving on one
                                    // must leave the poster row whole below it.
                                    modifier = Modifier
                                        .revealSeasonRowOnFocus(
                                            seasonRowReveal,
                                            RATINGS_ROW_KEY
                                        )
                                )
                            }
                        }

                        if (activeTab == DetailTab.DETAILS && detailFacts.isNotEmpty()) {
                            item(key = DETAIL_FACTS_ROW_KEY, contentType = "section-row") {
                                RailRow(
                                    contentPadding =
                                        PaddingValues(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 0.dp,
                                            bottom = 4.dp
                                        ),
                                    modifier = Modifier
                                        .padding(bottom = 4.dp)
                                        .focusGroup()
                                        .focusRestorer()
                                        .revealSeasonRowOnFocus(
                                            seasonRowReveal,
                                            DETAIL_FACTS_ROW_KEY
                                        )
                                ) {
                                    items(
                                        detailFacts,
                                        key = { it.label }
                                    ) { fact ->
                                        DetailFactCard(
                                            fact = fact,
                                            modifier =
                                                Modifier.padding(
                                                    end = 8.dp
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        if (
                            activeTab == DetailTab.EPISODES &&
                            normalizedType == "series" &&
                            seasons.isNotEmpty()
                        ) {
                            // Beside the season pills and above the episode
                            // cards: the row that says which numbering they
                            // are in. Draws nothing unless the show really
                            // has an alternate order.
                            if (episodeOrders.size > 1) {
                                item(key = EPISODE_ORDER_ROW_KEY, contentType = "section-row") {
                                    EpisodeOrderSection(
                                        options = episodeOrders,
                                        selected = episodeOrder,
                                        busy = episodeOrderBusy,
                                        onSelect = { type ->
                                            viewModel.selectEpisodeOrder(type)
                                        },
                                        // The nearest neighbour when the show
                                        // has alternate orders, so its chips ask
                                        // for the same reveal the fact cards do.
                                        state = episodeOrderRowState,
                                        onChipFocus = { index, requester ->
                                            registerChipColumn(
                                                EPISODE_ORDER_ROW_KEY,
                                                index,
                                                requester
                                            )
                                        },
                                        chipModifier = { index ->
                                            Modifier.onPreviewKeyEvent(
                                                detailRowVerticalFocus(
                                                    DetailRow.EPISODE_ORDER,
                                                    index,
                                                    detailRowPresence
                                                )
                                            )
                                        },
                                        attributionClickable = false,
                                        // The nearest neighbour when the show
                                        // has alternate orders, so its chips ask
                                        // for the same reveal the fact cards do.
                                        modifier = Modifier
                                            .padding(top = 10.dp)
                                            .revealSeasonRowOnFocus(
                                                seasonRowReveal,
                                                EPISODE_ORDER_ROW_KEY
                                            )
                                            .then(traceRowFocus(DetailRow.EPISODE_ORDER))
                                    )
                                }
                            } else if (tvdbAttribution) {
                                item(key = "tvdb-attribution", contentType = "section-row") {
                                    TvdbAttributionLine(
                                        Modifier.padding(top = 10.dp),
                                        clickable = false
                                    )
                                }
                            }
                            // F20: labelled estimate from episode runtimes.
                            if (!tvdbBingeText.isNullOrBlank()) {
                                item(key = "tvdb-binge-estimate", contentType = "section-row") {
                                    Text(
                                        text = tvdbBingeText.orEmpty(),
                                        color = KBTextLo,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 6.dp
                                        )
                                    )
                                }
                            }

                            // The season POSTERS (spec 2026-11-15, the poster
                            // season picker): the row that used to be chips under
                            // an "EPISODES" heading, now the seasons themselves -
                            // poster, caption, tap to enter. The row's own focus is
                            // landed in full by the framework and stays that way;
                            // the two neighbours ask for the same on arrival (spec
                            // 2026-11-17, F3 - see [SeasonRowReveal]), because a
                            // minimal landing leaves the next row cut at the edge.
                            item(key = SEASON_ROW_KEY, contentType = "section-row") {
                                val seasonSemanticsContext = LocalContext.current
                                SeasonPosterRow(
                                    posterResolver = seasonPosterResolver,
                                    tvdbSeasonPosters = tvdbSeasonPosters,
                                    // Rule 5: the season chips are the EPISODES
                                    // row's first half, so their focus is
                                    // observed under the same row name as the
                                    // cards below them.
                                    rowModifier = Modifier.then(
                                        traceRowFocus(DetailRow.EPISODES)
                                    ),
                                    episodesPaused = episodesLoading,
                                    seasonNameFor = { season ->
                                        tmdbDetail?.displaySeasonName(season)
                                    },
                                    state = seasonRowState,
                                    holdToGlide = detailGlide.enabled,
                                    onGlideActiveChange = detailGlide.onActiveChange,
                                    seasons = seasons,
                                    seasonPremiereDates = seasonPremiereDates,
                                    today = today,
                                    currentSelectedSeason =
                                        effectiveSeason,
                                    onSeasonSelected = {
                                        seasonNum ->
                                        userManuallyChangedSeason =
                                            true
                                        pendingSeasonFocus = null
                                        clearEpisodeTransitionState()
                                        if (seasonNum == effectiveSeason) {
                                            // A5: same-season re-press retries a
                                            // failed/empty listing; the owner
                                            // coalesces success and in-flight.
                                            viewModel.loadEpisodesForSeason(seasonNum)
                                        }
                                        selectedSeason = seasonNum
                                    },
                                    // A focus move only ASKS for the season; the
                                    // dwell effect above applies it if the focus
                                    // stays (dig four §2a - a walk across the row
                                    // used to reload the episode list per poster).
                                    onSeasonFocused = {
                                        seasonNum ->
                                        if (
                                            selectedSeason !=
                                                seasonNum
                                        ) {
                                            pendingSeasonFocus =
                                                seasonNum
                                        } else {
                                            // A5: same-season focus retries a
                                            // failed/empty listing.
                                            viewModel.loadEpisodesForSeason(seasonNum)
                                        }
                                    },
                                    // The chips answer UP and DOWN here, not
                                    // through the default search (see
                                    // seasonChipVerticalFocus).
                                    chipVerticalFocus =
                                        seasonChipVerticalFocus(
                                            detailRowPresence
                                        ),
                                    seasonFocusRequesters =
                                        seasonFocusRequesters,
                                    seasonEpisodeNumbersFor =
                                        seasonEpisodeNumbersFor,
                                    onSeasonLongPress = {
                                        seasonNum,
                                        seasonName,
                                        episodeNumbers,
                                        focusRequester ->
                                        lastSeasonFocusRequester =
                                            focusRequester
                                        seasonMenu =
                                            SeasonMenuTarget(
                                                seasonNumber =
                                                    seasonNum,
                                                seasonName =
                                                    seasonName,
                                                episodeNumbers =
                                                    episodeNumbers
                                            )
                                    },
                                    seasonSemanticsActions = { seasonNum ->
                                        val numbers = seasonEpisodeNumbersFor(seasonNum).orEmpty()
                                        val watchedSet = WatchedEpisodeState
                                            .effectiveWatchedEpisodesForSeason(
                                                parentId = id,
                                                season = seasonNum,
                                                simklWatchedEpisodes = simklWatchedEpisodes,
                                                watchedEpisodeKeys = watchedEpisodeKeys
                                            )
                                        val isSeasonWatched = numbers.isNotEmpty() &&
                                            numbers.all { it in watchedSet }
                                        seasonMenuActions(
                                            context = seasonSemanticsContext,
                                            seasonName = tmdbDetail?.displaySeasonName(seasonNum)
                                                ?: "SEASON $seasonNum",
                                            isSeasonWatched = isSeasonWatched,
                                            wholeSeriesWatched = wholeSeriesWatched,
                                            simklPageUrl = simklPageUrl,
                                            onToggleSeason = {
                                                if (isSeasonWatched) {
                                                    viewModel.markSeasonUnwatched(seasonNum, numbers)
                                                } else {
                                                    viewModel.markSeasonWatched(seasonNum, numbers)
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
                                                seasonRateTarget = seasonNum to
                                                    (tmdbDetail?.displaySeasonName(seasonNum)
                                                        ?: "SEASON $seasonNum")
                                            }
                                        ).toMenuSemanticsActions()
                                    }
                                )
                            }

                            when {
                                episodesLoading -> {
                                    item(
                                        key = "episodesloading"
                                    ) {
                                        EpisodesStatusMessage(
                                            icon = KB_STATUS_ICON_WAITING,
                                            message =
                                                stringResource(R.string.detail_loading_episodes)
                                        )
                                    }
                                }

                                episodeError != null -> {
                                    item(
                                        key = "episodeserror"
                                    ) {
                                        // B4: the ViewModel already produced the one
                                        // error text; TV prints it once, with no
                                        // repeated "Couldn't load episodes" prefix.
                                        EpisodesStatusMessage(
                                            icon = KB_STATUS_ICON_ERROR,
                                            message = episodeError.orEmpty(),
                                            onRetry = effectiveSeason?.let { season ->
                                                { viewModel.retryEpisodesForSeason(season) }
                                            }
                                        )
                                    }
                                }

                                effectiveSeason != null &&
                                    seasonUnavailable(effectiveSeason) -> {
                                    // Announced-but-unreleased season: TMDB still returns a
                                    // placeholder episode row for these, so intercept BEFORE the
                                    // episode list renders and explain with the premiere date.
                                    item(
                                        key = "seasonunavailable"
                                    ) {
                                        val premiere =
                                            seasonPremiereDates[effectiveSeason]
                                        if (premiere != null) {
                                            EpisodesStatusMessage(
                                                icon = KB_STATUS_ICON_CALENDAR,
                                                message = stringResource(
                                                    R.string.detail_season_premiere,
                                                    effectiveSeason,
                                                    premiere.format(premiereDateFormatter)
                                                )
                                            )
                                        }
                                    }
                                }

                                seasonEpisodes.isEmpty() -> {
                                    item(
                                        key = "episodesempty"
                                    ) {
                                        // B1: each typed empty has its own honest
                                        // copy and every empty/error branch has a
                                        // RETRY that bypasses the negative window.
                                        EpisodesStatusMessage(
                                            icon = KB_STATUS_ICON_INBOX,
                                            message = stringResource(
                                                episodeListingMessageRes(episodeListingState)
                                            ),
                                            onRetry = effectiveSeason?.let { season ->
                                                { viewModel.retryEpisodesForSeason(season) }
                                            }
                                        )
                                    }
                                }

                                else -> {
                                    item(
                                        key = EPISODES_ROW_KEY
                                    ) {
                                        // ONE collector for the whole rail. Each
                                        // episode card used to ask the ViewModel
                                        // for this same series-level flow and
                                        // collect it (observeIsWatched returns
                                        // one shared flow per id/type), so a
                                        // 24-episode season paid 24 collectors
                                        // for one boolean - on the app's hottest
                                        // screen. The poster tiles' half of this
                                        // pattern was hoisted by PosterTileEnv;
                                        // this is the rail's.
                                        val seriesWatched by
                                            remember(id, type) {
                                                viewModel.observeIsWatched(
                                                    id,
                                                    type
                                                )
                                            }.collectAsStateWithLifecycle()
                                        // The rail's landing (2026-12-06): the
                                        // card a press lands on is pinned to the
                                        // row's start padding, so the highlight
                                        // stays on the leftmost episode in view
                                        // and the row follows it a card per press
                                        // (see [RailCardLandingSpec]).
                                        val episodesRailDensity = LocalDensity.current
                                        val episodesRailSpec =
                                            remember(episodesRailDensity) {
                                                RailCardLandingSpec(
                                                    insetPx =
                                                        with(episodesRailDensity) {
                                                            DetailEpisodeRailInset.toPx()
                                                        }
                                                )
                                            }
                                        CompositionLocalProvider(
                                            LocalBringIntoViewSpec
                                                provides
                                                episodesRailSpec
                                        ) {
                                            LazyRow(
                                                state =
                                                    episodesRowState,
                                                contentPadding =
                                                    PaddingValues(
                                                        start = DetailEpisodeRailInset,
                                                        end = DetailEpisodeRailInset,
                                                        top = 10.dp,
                                                        bottom = 10.dp
                                                    ),
                                                modifier = Modifier
                                                    .padding(
                                                        bottom = 14.dp
                                                    )
                                                    .focusGroup()
                                                    .focusRestorer()
                                                    .then(traceRowFocus(DetailRow.EPISODE_CARDS))
                                                    // The row BELOW the poster row:
                                                    // its cards ask for the reveal
                                                    // the fact cards ask for above
                                                    // (F3).
                                                    .revealSeasonRowOnFocus(
                                                        seasonRowReveal,
                                                        EPISODES_ROW_KEY
                                                    )
                                                    // DOWN is the page's vertical
                                                    // handoff, decided by the
                                                    // chain like every other row.
                                                    // UP is NOT answered here: the
                                                    // episode card owns it, and it
                                                    // exists to land on the season
                                                    // chip the viewer is inside
                                                    // (see focusSeasonChip) - an
                                                    // ancestor handler runs first,
                                                    // so taking UP here would throw
                                                    // that away.
                                                    .onPreviewKeyEvent(
                                                        detailRowVerticalFocus(
                                                            DetailRow.EPISODE_CARDS,
                                                            0,
                                                            detailRowPresence,
                                                            setOf(DetailFocusDirection.DOWN)
                                                        )
                                                    )
                                                    // The episode rail is the one
                                                    // page rail whose cards are
                                                    // filed by (season, episode)
                                                    // rather than by column (see
                                                    // episodeFocusRequesters), so
                                                    // its landing resolves through
                                                    // that pair.
                                                    .then(
                                                        rememberDetailRailGlide(
                                                            state = episodesRowState,
                                                            enabled = detailGlide.enabled,
                                                            onGlideActiveChange = detailGlide.onActiveChange
                                                        ) { index ->
                                                            val episode =
                                                                seasonEpisodes.getOrNull(index)
                                                            val season =
                                                                effectiveSeason
                                                            if (episode != null && season != null) {
                                                                episodeFocusRequesters[
                                                                    season to
                                                                        episode.episodeNumber
                                                                ]
                                                            } else {
                                                                null
                                                            }
                                                        }
                                                    )
                                            ) {
                                                items(
                                                    items = seasonEpisodes,
                                                    // The episode's own identity, not its
                                                    // stream id: the id is the FILE that
                                                    // holds it and is shared by every
                                                    // episode of a segmented show (see
                                                    // episodeRowKey - keying by it is the
                                                    // "Key ... was already used" crash).
                                                    key = { ep ->
                                                        episodeRowKey(
                                                            id,
                                                            effectiveSeason,
                                                            ep.episodeNumber
                                                        )
                                                    }
                                                ) { ep ->
                                                    val episodeKey =
                                                        remember(
                                                            id,
                                                            effectiveSeason,
                                                            ep.episodeNumber
                                                        ) {
                                                            effectiveSeason?.let {
                                                                season ->
                                                                "$id:$season:${ep.episodeNumber}"
                                                            }
                                                        }

                                                    val isEpisodeWatched =
                                                        remember(
                                                            ep.episodeNumber,
                                                            watchedEpisodesForSeason,
                                                            episodeKey,
                                                            watchedEpisodeKeys,
                                                            seriesWatched
                                                        ) {
                                                            seriesWatched ||
                                                                ep.episodeNumber in
                                                                    watchedEpisodesForSeason ||
                                                                (
                                                                    episodeKey != null &&
                                                                        episodeKey in
                                                                            watchedEpisodeKeys
                                                                    )
                                                        }

                                                    val focusRequester =
                                                        remember {
                                                            FocusRequester()
                                                        }

                                                    effectiveSeason?.let { season ->
                                                        val slot = season to ep.episodeNumber
                                                        // Unfile on dispose so the live map never keeps a
                                                        // dead requester from a card the rail removed.
                                                        DisposableEffect(slot, focusRequester) {
                                                            episodeFocusRequesters[slot] = focusRequester
                                                            onDispose {
                                                                if (episodeFocusRequesters[slot] === focusRequester) {
                                                                    episodeFocusRequesters.remove(slot)
                                                                }
                                                            }
                                                        }
                                                    }

                                                    // DATA ARRIVAL NEVER MOVES FOCUS
                                                    // (spec 2026-11-21, rule 2).
                                                    // There used to be an effect
                                                    // here that asked this card
                                                    // for the focus when the
                                                    // resume episode arrived,
                                                    // and it was the quiet half
                                                    // of the trap: the viewer's
                                                    // focus was on PLAY (or on
                                                    // a pill), the episode list
                                                    // landed a second later, and
                                                    // the D-pad was yanked into
                                                    // the list. The 
                                                    // requester stays filed for
                                                    // the chain; nothing asks
                                                    // for it on a load.

                                                    // Round four F8b: the same
                                                    // tick round three put on
                                                    // Home's rail items, on
                                                    // Detail's own episode rail
                                                    // - the one surface a
                                                    // season walk moves. A
                                                    // `SideEffect` runs after
                                                    // the composition it
                                                    // belongs to is applied, so
                                                    // an item Compose skips is
                                                    // not counted.
                                                    // Round 2 D1: split first composition
                                                    // from invalidation on Detail's rail,
                                                    // like Home's railItems line.
                                                    val detailFirstTick = remember(ep.streamId) {
                                                        intArrayOf(1)
                                                    }
                                                    androidx.compose.runtime.SideEffect {
                                                        val firstComposition =
                                                            detailFirstTick[0] == 1
                                                        detailFirstTick[0] = 0
                                                        com.kennyb1201.kbstream.data.reporting
                                                            .RecompositionTrace.noteItem(
                                                                com.kennyb1201.kbstream.data.reporting
                                                                    .RecompositionTrace.SURFACE_DETAIL,
                                                                android.os.SystemClock.elapsedRealtime(),
                                                                firstComposition = firstComposition
                                                            )
                                                    }

                                                    val isFirstEpisode =
                                                        ep.streamId ==
                                                            episodes
                                                                .firstOrNull()
                                                                ?.streamId

                                                    val isLastEpisode =
                                                        ep.streamId ==
                                                            episodes
                                                                .lastOrNull()
                                                                ?.streamId

                                                    val currentSeasonIndex =
                                                        seasons.indexOf(
                                                            effectiveSeason
                                                        )

                                                    EpisodeCard(
                                                        ep = ep,
                                                        listedSeason =
                                                            effectiveSeason ?: 0,
                                                        imdbRating =
                                                            effectiveSeason
                                                                ?.let { season ->
                                                                    episodeRatings[season]
                                                                }
                                                                ?.get(
                                                                    ep.episodeNumber
                                                                ),
                                                        malRating =
                                                            effectiveSeason
                                                                ?.let { season ->
                                                                    episodeMalRatings[season]
                                                                }
                                                                ?.get(
                                                                    ep.episodeNumber
                                                                ),
                                                        isWatched =
                                                            isEpisodeWatched,
                                                        semanticsActions = episodeRowSemanticsActions(
                                                            context = LocalContext.current,
                                                            viewModel = viewModel,
                                                            season = effectiveSeason ?: 1,
                                                            episode = ep.episodeNumber,
                                                            streamId = ep.streamId,
                                                            isWatched = isEpisodeWatched,
                                                            onSemanticsMark = {
                                                                    season,
                                                                    episode,
                                                                    streamId,
                                                                    announcement ->
                                                                beginSemanticsMarkNoSteer(
                                                                    season,
                                                                    episode,
                                                                    streamId,
                                                                    announcement
                                                                )
                                                            }
                                                        ),
                                                        airDatesTrusted =
                                                            effectiveSeason !in seasonsWithStaleDates,
                                                        spoilerFree =
                                                            spoilerFreeEnabled,
                                                        progressFraction = run {
                                                            // A watched episode never shows a progress
                                                            // bar. The tick and a partial bar are two
                                                            // contradictory statements about the same
                                                            // episode, and the row behind the bar is a
                                                            // leftover: leaving in the closing minutes
                                                            // before the end card was raised files a
                                                            // resume point locally while the tracker is
                                                            // told the episode is watched. The tick is
                                                            // the tracker's verdict, so it wins.
                                                            //
                                                            // Per-episode progress first (any
                                                            // in-progress episode), then the
                                                            // resume row (covers the Simkl
                                                            // cloud-derived fallback which has
                                                            // no local history row).
                                                            val row =
                                                                inProgressByStreamId[ep.streamId]
                                                                    ?: resumeInfo?.takeIf {
                                                                        it.episodeStreamId == ep.streamId
                                                                    }
                                                            if (isEpisodeWatched) {
                                                                0f
                                                            } else if (row != null) {
                                                                com.kennyb1201.kbstream.data.history.ProgressUnits
                                                                    .fractionFromPosition(
                                                                        row.positionMs,
                                                                        row.durationMs
                                                                    )
                                                                    ?.value ?: 0f
                                                            } else {
                                                                0f
                                                            }
                                                        },
                                                        fallbackImageUrl =
                                                            backdropUrl
                                                                ?: m.poster,
                                                        onClick = {
                                                            // The row the progress bar above reads: per-episode
                                                            // history first, then the resume fallback. Clicking a
                                                            // card that shows 40% must resume at 40%, not 0 - the
                                                            // old code only passed a position when this episode
                                                            // happened to be the single newest resume row.
                                                            val resumeRow =
                                                                inProgressByStreamId[ep.streamId]
                                                                    ?: resumeInfo
                                                                        ?.takeIf {
                                                                            it.episodeStreamId ==
                                                                                ep.streamId
                                                                        }

                                                            val target =
                                                                episodeStreamsTarget(
                                                                    episode = ep,
                                                                    season = effectiveSeason ?: 1,
                                                                    resume = resumeRow,
                                                                    totalEpisodesInSeason = airedEpisodesInSeason,
                                                                    displayName = displayName,
                                                                    year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                                                                        ?.take(4)?.toIntOrNull()
                                                                )

                                                            onNavigateStreams(
                                                                target,
                                                                id,
                                                                type,
                                                                m.poster,
                                                                backdropUrl,
                                                                clearLogoUrl,
                                                                ep.overview
                                                                    ?: m.description,
                                                                tmdbDetail?.credits?.cast.orEmpty()
                                                            )
                                                        },
                                                        onLongClick = {
                                                            val seasonForMenu =
                                                                effectiveSeason
                                                            if (
                                                                seasonForMenu !=
                                                                null
                                                            ) {
                                                                lastEpisodeFocusRequester =
                                                                    focusRequester
                                                                episodeMenu =
                                                                    EpisodeMenuTarget(
                                                                        season =
                                                                            seasonForMenu,
                                                                        episode =
                                                                            ep.episodeNumber,
                                                                        episodeTitle =
                                                                            ep.name,

                                                                        // The same number list the
                                                                        // season-chip menu marks,
                                                                        // filtered for unaired
                                                                        // episodes. This used to
                                                                        // pass the raw loaded
                                                                        // listing, so the
                                                                        // episode-card menu marked
                                                                        // next week's episode (and
                                                                        // pushed it to the
                                                                        // trackers) while the chip
                                                                        // menu two rows above did
                                                                        // not.
                                                                        seasonEpisodeNumbers =
                                                                            seasonEpisodeNumbersFor(
                                                                                seasonForMenu
                                                                            )
                                                                                .orEmpty(),
                                                                        streamId =
                                                                            ep.streamId,
                                                                        overview =
                                                                            ep.overview,
                                                                        runtimeMinutes =
                                                                            ep.runtimeMinutes
                                                                    )
                                                            }
                                                        },
                                                        modifier = Modifier
                                                            .focusRequester(
                                                                focusRequester
                                                            )
                                                            // Preview, not the ordinary key pass:
                                                            // the focus system moves focus with
                                                            // the same key, and a handler that runs
                                                            // afterwards can only correct where
                                                            // focus landed, never prevent the wrong
                                                            // chip from being focused and selected
                                                            // on the way.
                                                            .onPreviewKeyEvent {
                                                                keyEvent ->
                                                                if (
                                                                    keyEvent.type !=
                                                                        KeyEventType.KeyDown
                                                                ) {
                                                                    return@onPreviewKeyEvent false
                                                                }

                                                                when {
                                                                    // UP belongs to the
                                                                    // season on screen. This
                                                                    // rail can be scrolled to
                                                                    // an episode deep into a
                                                                    // late season while the
                                                                    // chip row starts at
                                                                    // season 1, and the
                                                                    // default focus search
                                                                    // lands on whichever chip
                                                                    // sits above the rail -
                                                                    // season 2 - which also
                                                                    // SELECTS it.
                                                                                                                                        keyEvent.key ==
                                                                        Key.DirectionUp &&
                                                                        episodeTransitionState.edge ==
                                                                            null -> {
                                                                        // The chain's UP from the cards is the
                                                                        // season posters (EPISODES); focusRow's
                                                                        // EPISODES arm targets the on-screen
                                                                        // season's poster and records
                                                                        // lastChainLandingRow in the one move
                                                                        // funnel (spec 2026-12-17, F1.3).
                                                                        startFocusMove(
                                                                            DetailRow.EPISODE_CARDS,
                                                                            DetailFocusDirection.UP,
                                                                            detailRowPresence
                                                                        ) {
                                                                            moveFocusVertical(
                                                                                DetailRow.EPISODE_CARDS,
                                                                                DetailFocusDirection.UP,
                                                                                0,
                                                                                detailRowPresence
                                                                            )
                                                                        }
                                                                        true
                                                                    }

                                                                    isFirstEpisode &&
                                                                        keyEvent.key ==
                                                                            Key.DirectionLeft &&
                                                                        currentSeasonIndex >
                                                                            0 -> {
                                                                        userManuallyChangedSeason =
                                                                            false
                                                                        episodeTransitionState =
                                                                            EpisodeTransitionState(
                                                                                edge =
                                                                                    EpisodeFocusEdge.END
                                                                            )
                                                                        // Arm the
                                                                        // root sink
                                                                        // BEFORE the
                                                                        // season swap
                                                                        // disposes the
                                                                        // focused card,
                                                                        // and park on it
                                                                        // a frame later -
                                                                        // the same-frame
                                                                        // park read a
                                                                        // canFocus the
                                                                        // recomposition
                                                                        // had not applied
                                                                        // yet (see
                                                                        // armSeasonSwapSink).
                                                                        armSeasonSwapSink(
                                                                            EpisodeFocusEdge.END,
                                                                            seasons[
                                                                                currentSeasonIndex -
                                                                                    1
                                                                            ]
                                                                        )
                                                                        selectedSeason =
                                                                            seasons[
                                                                                currentSeasonIndex -
                                                                                    1
                                                                            ]
                                                                        true
                                                                    }

                                                                    isLastEpisode &&
                                                                        keyEvent.key ==
                                                                            Key.DirectionRight &&
                                                                        currentSeasonIndex !=
                                                                            -1 &&
                                                                        currentSeasonIndex <
                                                                            seasons.size -
                                                                                1 -> {
                                                                        userManuallyChangedSeason =
                                                                            false
                                                                        episodeTransitionState =
                                                                            EpisodeTransitionState(
                                                                                edge =
                                                                                    EpisodeFocusEdge.START
                                                                            )
                                                                        // Arm the
                                                                        // root sink
                                                                        // BEFORE the
                                                                        // season swap
                                                                        // disposes the
                                                                        // focused card,
                                                                        // and park on it
                                                                        // a frame later -
                                                                        // the same-frame
                                                                        // park read a
                                                                        // canFocus the
                                                                        // recomposition
                                                                        // had not applied
                                                                        // yet (see
                                                                        // armSeasonSwapSink).
                                                                        armSeasonSwapSink(
                                                                            EpisodeFocusEdge.START,
                                                                            seasons[
                                                                                currentSeasonIndex +
                                                                                    1
                                                                            ]
                                                                        )
                                                                        selectedSeason =
                                                                            seasons[
                                                                                currentSeasonIndex +
                                                                                    1
                                                                            ]
                                                                        true
                                                                    }

                                                                    else -> false
                                                                }
                                                            }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }


                        if (activeTab == DetailTab.CAST && hasPeopleRow) {
                            item(key = "peoplerow", contentType = "section-row") {
                                // Round four F5: the cast rail's next portraits,
                                // decoded before the D-pad walks to them. Sized at
                                // the 96dp avatar the card draws - not at the rail
                                // slot, which is taller because of the caption, so a
                                // warm there would file an entry the card never
                                // reads. A member with no portrait warms nothing.
                                val castDensity = LocalDensity.current
                                WarmRowAhead(
                                    state = peopleRowState,
                                    count = peopleItems.size,
                                    sizePx = with(castDensity) {
                                        val side = 96.dp.roundToPx()
                                        IntSize(side, side)
                                    }
                                ) { index ->
                                    (peopleItems.getOrNull(index) as? PeopleRowItem.Person)
                                        ?.member?.let { member ->
                                            member.profilePath?.let { "https://image.tmdb.org/t/p/w342$it" }
                                                ?: member.tvdbImageUrl
                                        }
                                }

                                RailRow(
                                    state = peopleRowState,
                                    contentPadding =
                                        PaddingValues(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 16.dp,
                                            bottom = 16.dp
                                        ),
                                    modifier = Modifier
                                        .padding(
                                            top = 14.dp,
                                            bottom = 12.dp
                                        )
                                        // Attached BEFORE the group so
                                        // requestFocus() redirects into it
                                        // (focusRestorer then lands on the
                                        // last-viewed or first card).
                                        .focusRequester(
                                            movieDetailsFocusRequester
                                        )
                                        .focusGroup()
                                        .focusRestorer()
                                        .then(traceRowFocus(DetailRow.PEOPLE))
                                        .then(
                                            rememberDetailRailGlide(
                                                state = peopleRowState,
                                                enabled = detailGlide.enabled,
                                                onGlideActiveChange = detailGlide.onActiveChange
                                            ) { index ->
                                                // The people rail's slots are
                                                // the poster COLUMNS, not the
                                                // item indices: a separator is
                                                // an item with no card (see
                                                // peopleColumns), so the item
                                                // the row stopped on has to be
                                                // translated before it is asked
                                                // for.
                                                peopleColumns.getOrNull(index)
                                                    ?.let { column ->
                                                        chipColumnRequesters[
                                                            PEOPLE_ROW_KEY
                                                        ]?.getOrNull(column)
                                                    }
                                            }
                                        )
                                ) {
                                    itemsIndexed(
                                        items = peopleItems,
                                        key = { _, person ->
                                            when (person) {
                                                is PeopleRowItem.Person ->
                                                    personRowKey(person.member)

                                                PeopleRowItem.Separator ->
                                                    "peopleseparator"
                                            }
                                        }
                                    ) { personIndex, person ->
                                        when (person) {
                                            is PeopleRowItem.Person -> {
                                                val cardKey =
                                                    personRowKey(person.member)
                                                val cardFocusRequester =
                                                    remember(
                                                        person.member.id,
                                                        person.member.character
                                                    ) {
                                                        FocusRequester()
                                                    }
                                                RegisterRailRequester(
                                                    railFocusRequesters,
                                                    cardKey,
                                                    cardFocusRequester
                                                )
                                                // The card's COLUMN in the rail
                                                // (a separator has none), which
                                                // is what the chips below step
                                                // by.
                                                val column =
                                                    peopleColumns.getOrNull(
                                                        personIndex
                                                    )
                                                if (column != null) {
                                                    registerChipColumn(
                                                        PEOPLE_ROW_KEY,
                                                        column,
                                                        cardFocusRequester
                                                    )
                                                }

                                                CastCard(
                                                    member =
                                                        person.member,
                                                    onClick = {
                                                        rememberReturnTarget(
                                                            PEOPLE_ROW_KEY,
                                                            cardKey,
                                                            personIndex
                                                        )
                                                        onNavigateActor(
                                                            person.member.id,
                                                            if (person.crew) {
                                                                ActorEntryRole.CREW
                                                            } else {
                                                                ActorEntryRole.CAST
                                                            },
                                                            if (person.crew) {
                                                                tmdbDetail?.id?.let { tmdbId ->
                                                                    actorTitleEntryKey(
                                                                        normalizedType,
                                                                        tmdbId
                                                                    )
                                                                }
                                                            } else {
                                                                null
                                                            }
                                                        )
                                                    },
                                                    modifier = Modifier
                                                        .focusRequester(
                                                            cardFocusRequester
                                                        )
                                                        // The page's one vertical
                                                        // handoff, with the COLUMN
                                                        // kept on the way: into the
                                                        // chips below, or up to the
                                                        // episode section above
                                                        // (see DetailFocusChain).
                                                        .onPreviewKeyEvent(
                                                            detailRowVerticalFocus(
                                                                DetailRow.PEOPLE,
                                                                column ?: 0,
                                                                detailRowPresence
                                                            )
                                                        )
                                                )
                                            }

                                            PeopleRowItem.Separator ->
                                                PeopleSeparatorCard()
                                        }
                                    }
                                }
                            }
                        } else if (activeTab == DetailTab.CAST && !m.cast.isNullOrEmpty()) {
                            item(key = "castfallback", contentType = "status") {
                                Text(
                                    stringResource(
                                        R.string.detail_cast_list,
                                        m.cast.orEmpty().joinToString(", ")
                                    ),
                                    modifier = Modifier.padding(
                                        start = 24.dp,
                                        top = 10.dp,
                                        end = 24.dp
                                    )
                                )
                            }
                        } else if (activeTab == DetailTab.CAST) {
                            m.director
                                ?.takeIf { it.isNotEmpty() }
                                ?.let { directors ->
                                    item(key = "directorfallback", contentType = "status") {
                                        Text(
                                            stringResource(
                                                R.string.detail_director_list,
                                                directors.joinToString(", ")
                                            ),
                                            color = KBTextLo,
                                            modifier =
                                                Modifier.padding(
                                                    start = 24.dp,
                                                    top = 6.dp,
                                                    end = 24.dp
                                                )
                                        )
                                    }
                                }
                        }

                        if (activeTab == DetailTab.DETAILS && hasNetworkRow) {
                            item(key = "networkheader", contentType = "section-header") {
                                KBSectionHeader(
                                    title = stringResource(R.string.detail_network),
                                    modifier = Modifier.padding(
                                        start = KBScreenEdge,
                                        top = 14.dp
                                    )
                                )
                            }

                            item(key = "networkrow", contentType = "section-row") {
                                RailRow(
                                    state = networkRowState,
                                    contentPadding =
                                        PaddingValues(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 10.dp,
                                            bottom = 10.dp
                                        ),
                                    modifier = Modifier
                                        .padding(
                                            bottom = 8.dp
                                        )
                                        .focusGroup()
                                        .focusRestorer()
                                        .then(traceRowFocus(DetailRow.NETWORK))
                                        .then(
                                            rememberDetailRailGlide(
                                                state = networkRowState,
                                                enabled = detailGlide.enabled,
                                                onGlideActiveChange = detailGlide.onActiveChange
                                            ) { index ->
                                                chipColumnRequesters[NETWORK_ROW_KEY]
                                                    ?.getOrNull(index)
                                            }
                                        )
                                        // No UP handler on the ROW any more.
                                        // UP and DOWN are decided by the chip
                                        // itself (see its own key handler
                                        // below), because this rail's
                                        // focusRestorer - and the default
                                        // search behind it - answers a vertical
                                        // press with the chip or card that rail
                                        // was LAST left on rather than the one
                                        // in the column the viewer is actually
                                        // in. A row-level handler cannot know
                                        // that column; a chip can.
                                ) {
                                    itemsIndexed(
                                        networks,
                                        key = { _, n -> "network:${n.id}" }
                                    ) { networkIndex, n ->
                                        val chipKey = "network:${n.id}"
                                        val chipFocusRequester =
                                            remember(n.id) { FocusRequester() }
                                        RegisterRailRequester(
                                            railFocusRequesters,
                                            chipKey,
                                            chipFocusRequester
                                        )
                                        registerChipColumn(
                                            NETWORK_ROW_KEY,
                                            networkIndex,
                                            chipFocusRequester
                                        )

                                        StudioChip(
                                            semanticsActions = studioChipMenuActions(
                                                context = chipMenuContext,
                                                target = StudioChipMenuTarget(
                                                    categoryKey = "services",
                                                    id = n.id,
                                                    name = n.name,
                                                    onHome = BrowseHomeShortcuts.chipKey(
                                                        "services",
                                                        n.id,
                                                        n.name
                                                    ) in browseHomeShortcutKeys
                                                ),
                                                onDone = {}
                                            ).toMenuSemanticsActions(),
                                            name = n.name,
                                            logoPath = n.logoPath,
                                            onClick = {
                                                if (n.id > 0) {
                                                    rememberReturnTarget(
                                                        NETWORK_ROW_KEY,
                                                        chipKey,
                                                        networkIndex
                                                    )
                                                    onNavigateStudio(
                                                        n.id,
                                                        n.name,
                                                        true
                                                    )
                                                }
                                            },
                                            onLongClick = {
                                                lastStudioChipFocusRequester =
                                                    chipFocusRequester
                                                studioChipMenu =
                                                    StudioChipMenuTarget(
                                                        categoryKey = "services",
                                                        id = n.id,
                                                        name = n.name,
                                                        onHome = BrowseHomeShortcuts.chipKey(
                                                    "services",
                                                    n.id,
                                                    n.name
                                                ) in browseHomeShortcutKeys
                                                    )
                                            },
                                            modifier = Modifier
                                                .focusRequester(
                                                    chipFocusRequester
                                                )
                                                // UP and DOWN are the page's one
                                                // vertical handoff: the chain
                                                // decides which row this press
                                                // leaves for, and the COLUMN is
                                                // kept on the way - the people
                                                // card directly above this chip,
                                                // the production chip directly
                                                // below it, and neither rail is
                                                // asked to remember where it was
                                                // (see DetailFocusChain and
                                                // DetailChipColumns).
                                                .onPreviewKeyEvent(
                                                    detailRowVerticalFocus(
                                                        DetailRow.NETWORK,
                                                        networkIndex,
                                                        detailRowPresence
                                                    )
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        if (activeTab == DetailTab.DETAILS && hasProductionRow) {
                            item(key = "productionheader", contentType = "section-header") {
                                KBSectionHeader(
                                    title = stringResource(R.string.detail_production),
                                    modifier = Modifier.padding(
                                        start = KBScreenEdge,
                                        top = 14.dp
                                    )
                                )
                            }

                            item(key = "productionrow", contentType = "section-row") {
                                RailRow(
                                    state = productionRowState,
                                    contentPadding =
                                        PaddingValues(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 10.dp,
                                            bottom = 10.dp
                                        ),
                                    modifier = Modifier
                                        .padding(
                                            bottom = 8.dp
                                        )
                                        .focusGroup()
                                        .focusRestorer()
                                        .then(traceRowFocus(DetailRow.PRODUCTION))
                                        .then(
                                            rememberDetailRailGlide(
                                                state = productionRowState,
                                                enabled = detailGlide.enabled,
                                                onGlideActiveChange = detailGlide.onActiveChange
                                            ) { index ->
                                                chipColumnRequesters[PRODUCTION_ROW_KEY]
                                                    ?.getOrNull(index)
                                            }
                                        )
                                ) {
                                    itemsIndexed(
                                        companies,
                                        key = { _, c -> "company:${c.id}" }
                                    ) { companyIndex, c ->
                                        val chipKey = "company:${c.id}"
                                        val chipFocusRequester =
                                            remember(c.id) { FocusRequester() }
                                        RegisterRailRequester(
                                            railFocusRequesters,
                                            chipKey,
                                            chipFocusRequester
                                        )
                                        registerChipColumn(
                                            PRODUCTION_ROW_KEY,
                                            companyIndex,
                                            chipFocusRequester
                                        )

                                        StudioChip(
                                            semanticsActions = studioChipMenuActions(
                                                context = chipMenuContext,
                                                target = StudioChipMenuTarget(
                                                    categoryKey = "studios",
                                                    id = c.id,
                                                    name = c.name,
                                                    onHome = BrowseHomeShortcuts.chipKey(
                                                        "studios",
                                                        c.id,
                                                        c.name
                                                    ) in browseHomeShortcutKeys
                                                ),
                                                onDone = {}
                                            ).toMenuSemanticsActions(),
                                            name = c.name,
                                            logoPath = c.logoPath,
                                            onClick = {
                                                if (c.id > 0) {
                                                    rememberReturnTarget(
                                                        PRODUCTION_ROW_KEY,
                                                        chipKey,
                                                        companyIndex
                                                    )
                                                    onNavigateStudio(
                                                        c.id,
                                                        c.name,
                                                        false
                                                    )
                                                }
                                            },
                                            onLongClick = {
                                                lastStudioChipFocusRequester =
                                                    chipFocusRequester
                                                studioChipMenu =
                                                    StudioChipMenuTarget(
                                                        categoryKey = "studios",
                                                        id = c.id,
                                                        name = c.name,
                                                        onHome =
                                                            BrowseHomeShortcuts.chipKey(
                                                                "studios",
                                                                c.id,
                                                                c.name
                                                            ) in browseHomeShortcutKeys
                                                    )
                                            },
                                            modifier = Modifier
                                                .focusRequester(
                                                    chipFocusRequester
                                                )
                                                // UP keeps its column like every
                                                // other rail: the chain decides
                                                // which row is above this one and
                                                // the column is carried across
                                                // (see DetailFocusChain).
                                                .onPreviewKeyEvent(
                                                    detailRowVerticalFocus(
                                                        DetailRow.PRODUCTION,
                                                        companyIndex,
                                                        detailRowPresence
                                                    )
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        if (activeTab == DetailTab.MORE_LIKE_THIS && hasCollectionRow) {
                            item(key = "collectionheader", contentType = "section-header") {
                                KBSectionHeader(
                                    title = collection?.name?.uppercase()
                                        ?: "COLLECTION",
                                    modifier = Modifier.padding(
                                        start = KBScreenEdge,
                                        top = 14.dp
                                    )
                                )
                            }

                            item(key = "collectionrow", contentType = "section-row") {
                                RailRow(
                                    state = collectionRowState,
                                    // Poster rails need an explicit gap: without
                                    // one the 124dp tiles sit flush and captions
                                    // run into the neighboring poster.
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding =
                                        PaddingValues(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 10.dp,
                                            bottom = 10.dp
                                        ),
                                    modifier = Modifier
                                        .padding(
                                            bottom = 14.dp
                                        )
                                        .focusGroup()
                                        .focusRestorer()
                                        .then(traceRowFocus(DetailRow.COLLECTION))
                                        .then(
                                            rememberDetailRailGlide(
                                                state = collectionRowState,
                                                enabled = detailGlide.enabled,
                                                onGlideActiveChange = detailGlide.onActiveChange
                                            ) { index ->
                                                chipColumnRequesters[COLLECTION_ROW_KEY]
                                                    ?.getOrNull(index)
                                            }
                                        )
                                ) {
                                    itemsIndexed(
                                        collectionParts,
                                        key = { _, part -> "collection:${part.id}" }
                                    ) { partIndex, part ->
                                        // Focus requester for restoring focus
                                        // after the long-press menu dismisses.
                                        val requester = remember(
                                            part.id
                                        ) {
                                            FocusRequester()
                                        }
                                        val partKey = "collection:${part.id}"
                                        RegisterRailRequester(
                                            railFocusRequesters,
                                            partKey,
                                            requester
                                        )
                                        // Filed by index like the chip rails, so
                                        // a vertical press INTO this rail can be
                                        // aimed at the column it came from (see
                                        // focusRow).
                                        registerChipColumn(
                                            COLLECTION_ROW_KEY,
                                            partIndex,
                                            requester
                                        )

                                        PosterGridCard(
                                            posterPath =
                                                part.posterPath,
                                            artId = part.id.toString(),
                                            artType = "movie",
                                            contentDescription =
                                                part.title ?: "",
                                            captionYear =
                                                part.releaseDate?.take(4),
                                            captionRating =
                                                part.voteAverage,
                                            isWatched =
                                                resolvedPosterIdsState.value[
                                                    viewModel
                                                        .posterLookupKey(
                                                            part.id,
                                                            "movie"
                                                        )
                                                ]?.let {
                                                    imdbId ->
                                                    viewModel.watchedKey(
                                                        imdbId,
                                                        "movie"
                                                    ) in watchedKeysState.value
                                                } == true ||
                                                // The poster's own `tmdb:<n>`
                                                // id: the only key a part TMDB
                                                // has no `imdb_id` for ever
                                                // has (see
                                                // [WatchedStatusKeys]).
                                                viewModel.watchedKey(
                                                    WatchedStatusKeys
                                                        .tmdbKeyId(part.id),
                                                    "movie"
                                                ) in watchedKeysState.value,
                                            isPartiallyWatched =
                                                resolvedPosterIdsState.value[
                                                    viewModel
                                                        .posterLookupKey(
                                                            part.id,
                                                            "movie"
                                                        )
                                                ]?.let {
                                                    imdbId ->
                                                    viewModel.watchedKey(
                                                        imdbId,
                                                        "movie"
                                                    ) in partialWatchedKeysState.value
                                                } == true ||
                                                viewModel.watchedKey(
                                                    WatchedStatusKeys
                                                        .tmdbKeyId(part.id),
                                                    "movie"
                                                ) in partialWatchedKeysState.value,
                                            onClick = {
                                                scope.launch {
                                                    val imdbId =
                                                        viewModel
                                                            .resolveImdbId(
                                                                part.id,
                                                                "movie"
                                                            )

                                                    if (
                                                        imdbId != null
                                                    ) {
                                                        rememberReturnTarget(
                                                            COLLECTION_ROW_KEY,
                                                            partKey,
                                                            partIndex
                                                        )
                                                        onNavigateDetail(
                                                            "movie",
                                                            imdbId
                                                        )
                                                    } else {
                                                        // No IMDb id means no
                                                        // detail route. Say so
                                                        // instead of eating the
                                                        // press.
                                                        feedback.show(
                                                            "Couldn't open this title",
                                                            isError = true
                                                        )
                                                    }
                                                }
                                            },
                                            onLongClick = {
                                                lastPosterFocusRequester =
                                                    requester
                                                posterMenu =
                                                    PosterMenuTarget(
                                                        tmdbId = part.id,
                                                        mediaType = "movie",
                                                        name = part.title ?: "",
                                                        posterUrl = part.posterPath?.let {
                                                            TmdbRepository.POSTER_BASE + it
                                                        },
                                                        returnTarget =
                                                            returnTargetFor(
                                                                COLLECTION_ROW_KEY,
                                                                partKey,
                                                                partIndex
                                                            )
                                                    )
                                            },
                                            modifier = Modifier
                                                .focusRequester(requester)
                                                // The page's one vertical
                                                // handoff, so UP out of a
                                                // collection poster reaches the
                                                // production row above it and
                                                // DOWN reaches More Like This
                                                // (see DetailFocusChain).
                                                .onPreviewKeyEvent(
                                                    detailRowVerticalFocus(
                                                        DetailRow.COLLECTION,
                                                        partIndex,
                                                        detailRowPresence
                                                    )
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        if (activeTab == DetailTab.MORE_LIKE_THIS && hasMoreLikeThisRow) {
                            item(key = "recsrow", contentType = "section-row") {
                                RailRow(
                                    state = recsRowState,
                                    // Poster rails need an explicit gap: without
                                    // one the 124dp tiles sit flush and captions
                                    // run into the neighboring poster.
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding =
                                        PaddingValues(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 10.dp,
                                            bottom = 10.dp
                                        ),
                                    modifier = Modifier
                                        .padding(
                                            top = 14.dp,
                                            bottom = 14.dp
                                        )
                                        .focusGroup()
                                        .focusRestorer()
                                        .then(traceRowFocus(DetailRow.MORE_LIKE_THIS))
                                        .then(
                                            rememberDetailRailGlide(
                                                state = recsRowState,
                                                enabled = detailGlide.enabled,
                                                onGlideActiveChange = detailGlide.onActiveChange
                                            ) { index ->
                                                chipColumnRequesters[RECS_ROW_KEY]
                                                    ?.getOrNull(index)
                                            }
                                        )
                                ) {
                                    itemsIndexed(
                                        recommendations.take(30),
                                        key = { _, rec -> "rec:${rec.id}" }
                                    ) { recIndex, rec ->
                                        // Focus requester for restoring focus
                                        // after the long-press menu dismisses.
                                        val requester = remember(
                                            rec.id
                                        ) {
                                            FocusRequester()
                                        }
                                        val recKey = "rec:${rec.id}"
                                        RegisterRailRequester(
                                            railFocusRequesters,
                                            recKey,
                                            requester
                                        )
                                        // Same as the collection rail: the
                                        // poster's index is the column a
                                        // vertical press keeps.
                                        registerChipColumn(
                                            RECS_ROW_KEY,
                                            recIndex,
                                            requester
                                        )

                                        PosterGridCard(
                                            posterPath =
                                                rec.posterPath,
                                            artId = rec.id.toString(),
                                            artType = normalizedType,
                                            contentDescription =
                                                rec.title
                                                    ?: rec.name
                                                    ?: "",
                                            captionYear =
                                                (rec.releaseDate
                                                    ?: rec.firstAirDate)?.take(4),
                                            captionRating =
                                                rec.voteAverage,
                                            // Why the blend put this
                                            // title here. The rail's own
                                            // one-line answer, never a
                                            // match percentage.
                                            captionReason = rec.reason,
                                            // Both badges are keyed on
                                            // [normalizedType], never on the
                                            // route's own spelling: the sets
                                            // are filed under "series::…",
                                            // while a show's route says "tv",
                                            // so every key built from `type`
                                            // missed and the whole rail came up
                                            // bare (checkmark, eye and all).
                                            isWatched =
                                                resolvedPosterIdsState.value[
                                                    viewModel
                                                        .posterLookupKey(
                                                            rec.id,
                                                            normalizedType
                                                        )
                                                ]?.let {
                                                    imdbId ->
                                                    viewModel.watchedKey(
                                                        imdbId,
                                                        normalizedType
                                                    ) in watchedKeysState.value
                                                } == true ||
                                                // Same fallback as the
                                                // collection rail above.
                                                viewModel.watchedKey(
                                                    WatchedStatusKeys
                                                        .tmdbKeyId(rec.id),
                                                    normalizedType
                                                ) in watchedKeysState.value,
                                            isPartiallyWatched =
                                                resolvedPosterIdsState.value[
                                                    viewModel
                                                        .posterLookupKey(
                                                            rec.id,
                                                            normalizedType
                                                        )
                                                ]?.let {
                                                    imdbId ->
                                                    viewModel.watchedKey(
                                                        imdbId,
                                                        normalizedType
                                                    ) in partialWatchedKeysState.value
                                                } == true ||
                                                viewModel.watchedKey(
                                                    WatchedStatusKeys
                                                        .tmdbKeyId(rec.id),
                                                    normalizedType
                                                ) in partialWatchedKeysState.value,
                                            onClick = {
                                                scope.launch {
                                                    val imdbId =
                                                        viewModel
                                                            .resolveImdbId(
                                                                rec.id,
                                                                type
                                                            )

                                                    if (
                                                        imdbId != null
                                                    ) {
                                                        rememberReturnTarget(
                                                            RECS_ROW_KEY,
                                                            recKey,
                                                            recIndex
                                                        )
                                                        onNavigateDetail(
                                                            type,
                                                            imdbId
                                                        )
                                                    } else {
                                                        feedback.show(
                                                            "Couldn't open this title",
                                                            isError = true
                                                        )
                                                    }
                                                }
                                            },
                                            onLongClick = {
                                                lastPosterFocusRequester =
                                                    requester
                                                posterMenu =
                                                    PosterMenuTarget(
                                                        tmdbId = rec.id,
                                                        // The rail's own
                                                        // spelling, so the
                                                        // toggle matches the
                                                        // badge it sits on (see
                                                        // the rail's isWatched).
                                                        mediaType = normalizedType,
                                                        name = rec.title
                                                            ?: rec.name
                                                            ?: "",
                                                        posterUrl = rec.posterPath?.let {
                                                            TmdbRepository.POSTER_BASE + it
                                                        },
                                                        returnTarget =
                                                            returnTargetFor(
                                                                RECS_ROW_KEY,
                                                                recKey,
                                                                recIndex
                                                            )
                                                    )
                                            },
                                            modifier = Modifier
                                                .focusRequester(requester)
                                                // The same handoff as the rails
                                                // above: UP reaches the
                                                // collection, DOWN the review
                                                // rail painted below this one (or
                                                // the Media row, with no reviews).
                                                .onPreviewKeyEvent(
                                                    detailRowVerticalFocus(
                                                        DetailRow.MORE_LIKE_THIS,
                                                        recIndex,
                                                        detailRowPresence
                                                    )
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        // Bundled page-1 reviews plus extra pages fetched in
                        // the background (allReviews) - more reviews appear as
                        // the additional pages land. `reviews` itself is read
                        // once above, so the chain's presence and this guard are
                        // the same value.
                        //
                        // Painted here, under Collection and More Like This and
                        // above the Media row: the reviews are an addendum to a
                        // title the viewer has already decided about, while the
                        // collection and the recommendations are how they find
                        // the next one (see DetailRow's painted order).
                        if (activeTab == DetailTab.REVIEWS) {
                            // The section exists for every title, even one
                            // nobody has reviewed: the "Write a review" tile
                            // below is the reason (E2/F5). An empty rail says so
                            // in the tab's own words, once - this tab's trailing
                            // placeholder is now null, so the section is the only
                            // place it is said.
                            item(key = "reviews-header", contentType = "status") {
                                Column(
                                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.reviews_showing_count,
                                            reviews.size,
                                            reviewPostFilterCount
                                        ),
                                        color = KBTextLo,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (reviewLanguageIsEnglishFallback(reviews)) {
                                        Text(
                                            text = stringResource(R.string.reviews_language_english),
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ReviewRailControl(
                                            stringResource(R.string.reviews_sort_newest),
                                            reviewSort == ReviewSort.NEWEST,
                                            modifier = Modifier.focusRequester(
                                                reviewHeaderFirstFocusRequester
                                            ),
                                            onDown = { focusReviewRailEntry() }
                                        ) {
                                            captureReviewAnchorForUserAction()
                                            viewModel.setReviewSort(ReviewSort.NEWEST)
                                        }
                                        ReviewRailControl(
                                            stringResource(R.string.reviews_sort_oldest),
                                            reviewSort == ReviewSort.OLDEST,
                                            onDown = { focusReviewRailEntry() }
                                        ) {
                                            captureReviewAnchorForUserAction()
                                            viewModel.setReviewSort(ReviewSort.OLDEST)
                                        }
                                        ReviewRailControl(
                                            stringResource(R.string.reviews_sort_helpful),
                                            reviewSort == ReviewSort.HELPFUL,
                                            onDown = { focusReviewRailEntry() }
                                        ) {
                                            captureReviewAnchorForUserAction()
                                            viewModel.setReviewSort(ReviewSort.HELPFUL)
                                        }
                                        if (anyReviewFailed) {
                                            ReviewRailControl(
                                                stringResource(R.string.reviews_retry),
                                                onDown = { focusReviewRailEntry() }
                                            ) { viewModel.retryReviews() }
                                        }
                                        if (reviews.isNotEmpty() && reviews.size < maxOf(reviewCountTotal, rawReviews.size)) {
                                            ReviewRailControl(
                                                stringResource(R.string.reviews_load_more),
                                                onDown = { focusReviewRailEntry() }
                                            ) {
                                                captureReviewAnchorForUserAction()
                                                viewModel.loadMoreReviews()
                                            }
                                        }
                                    }
                                }
                            }
                            if (reviews.isEmpty()) {
                                item(key = "reviews-empty", contentType = "status") {
                                    if (anyReviewFailed) {
                                        ReviewRailControl(
                                            stringResource(R.string.reviews_load_failed_retry),
                                            onClick = { viewModel.retryReviews() },
                                            modifier = Modifier.padding(start = 24.dp, top = 6.dp)
                                        )
                                    } else if (
                                        reviewListPublished && reviewFilteredCount > 0 &&
                                        !anyReviewLoading && !reviewLegsPending
                                    ) {
                                        Text(
                                            text = stringResource(R.string.reviews_filtered_empty),
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(
                                                start = 24.dp,
                                                top = 10.dp
                                            )
                                        )
                                    } else {
                                        Text(
                                            text = if (anyReviewLoading || reviewLegsPending || rowsStillArriving()) {
                                                DetailTabChain.placeholder(DetailTab.REVIEWS, true).orEmpty()
                                            } else {
                                                DetailTabChain.placeholder(DetailTab.REVIEWS, false).orEmpty()
                                            },
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(
                                                start = 24.dp,
                                                top = 10.dp
                                            )
                                        )
                                    }
                                }
                            }
                            item(key = REVIEWS_ROW_KEY, contentType = "section-row") {
                                key(detailKey) {
                                RailRow(
                                    // The rail's own scroll state, so the
                                    // reveal can scroll a card in the press's
                                    // column into composition before asking for
                                    // it, exactly as every other chain rail
                                    // does (see railStateFor).
                                    state = reviewsRowState,
                                    contentPadding =
                                        PaddingValues(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = 10.dp,
                                            bottom = 10.dp
                                        ),
                                    modifier = Modifier
                                        .padding(
                                            top = 14.dp,
                                            bottom = 12.dp
                                        )
                                        .focusGroup()
                                        .focusRestorer()
                                        .then(traceRowFocus(DetailRow.REVIEWS))
                                        .then(
                                            rememberDetailRailGlide(
                                                state = reviewsRowState,
                                                enabled = detailGlide.enabled,
                                                onGlideActiveChange = detailGlide.onActiveChange
                                            ) { index ->
                                                chipColumnRequesters[REVIEWS_ROW_KEY]
                                                    ?.getOrNull(index)
                                            }
                                        )
                                ) {
                                    itemsIndexed(
                                        reviews,
                                        key = { _, review -> "review:${review.id}" }
                                    ) { reviewIndex, review ->
                                        val reviewFocusRequester =
                                            remember(review.id) {
                                                FocusRequester()
                                            }
                                        // Filed by id as well as by column, so the
                                        // fullscreen overlay's hand-back can find
                                        // THIS tile again at delivery time even if
                                        // its requester instance was rebuilt while
                                        // the overlay was up (see the page's
                                        // hand-back driver).
                                        RegisterRailRequester(
                                            railFocusRequesters,
                                            "review:${review.id}",
                                            reviewFocusRequester
                                        )
                                        // Filed by column like every rail in the
                                        // list, so a press into the review rail
                                        // from the More Like This rail above (or
                                        // the Media row below) is aimed at the
                                        // review in the column it came from (see
                                        // focusRow).
                                        registerChipColumn(
                                            REVIEWS_ROW_KEY,
                                            reviewIndex,
                                            reviewFocusRequester
                                        )

                                        val previewGated = spoilerFreeEnabled &&
                                            review.id !in revealedReviewIds
                                        ReviewCard(
                                            review = review,
                                            previewGated = previewGated,
                                            onReveal = {
                                                revealedReviewIds = revealedReviewIds + review.id
                                            },
                                            onClick = {
                                                lastReviewTileFocusRequester =
                                                    reviewFocusRequester
                                                selectedReview = it
                                            },
                                            modifier = Modifier
                                                .onFocusChanged { focusState ->
                                                    if (focusState.isFocused) {
                                                        reviewFocusedId = review.id
                                                    }
                                                }
                                                .focusRequester(
                                                    reviewFocusRequester
                                                )
                                                // B3: the first review card's UP reaches the
                                                // header controls painted above it, and its
                                                // DOWN stays on the chain below.
                                                .onPreviewKeyEvent { event ->
                                                    if (
                                                        reviewIndex == 0 &&
                                                        event.type == KeyEventType.KeyDown &&
                                                        event.key == Key.DirectionUp
                                                    ) {
                                                        runCatching {
                                                            reviewHeaderFirstFocusRequester
                                                                .requestFocus()
                                                        }.getOrDefault(false)
                                                    } else {
                                                        false
                                                    }
                                                }
                                                // The review rail is a chain row
                                                // of its own now, so its cards
                                                // answer UP and DOWN through the
                                                // page's one handoff: UP reaches
                                                // More Like This, DOWN the Media
                                                // row (see DetailFocusChain).
                                                .onPreviewKeyEvent(
                                                    detailRowVerticalFocus(
                                                        DetailRow.REVIEWS,
                                                        reviewIndex,
                                                        detailRowPresence
                                                    )
                                                )
                                        )
                                    }

                                    // The rail's last item, always: the entry
                                    // point to the composer (or the connect
                                    // page, disconnected - F5). It is filed by
                                    // column at the END of the rail so a press
                                    // from above aims at the reviews it can
                                    // see, and it has its own registry key so
                                    // the composer's hand-back can find it.
                                    item(
                                        key = REVIEW_COMPOSE_KEY,
                                        contentType = "review-compose"
                                    ) {
                                        val composeTileFocusRequester =
                                            remember { FocusRequester() }
                                        RegisterRailRequester(
                                            railFocusRequesters,
                                            REVIEW_COMPOSE_KEY,
                                            composeTileFocusRequester
                                        )
                                        registerChipColumn(
                                            REVIEWS_ROW_KEY,
                                            reviews.size,
                                            composeTileFocusRequester
                                        )

                                        TraktReviewTile(
                                            phone = false,
                                            connected = composeConnected,
                                            onClick = {
                                                composeError = null
                                                if (composeConnected) {
                                                    lastComposeTileFocusRequester =
                                                        composeTileFocusRequester
                                                    composeReview = true
                                                } else {
                                                    onOpenTrakt()
                                                }
                                            },
                                            modifier = Modifier
                                                .focusRequester(
                                                    composeTileFocusRequester
                                                )
                                                .onPreviewKeyEvent(
                                                    detailRowVerticalFocus(
                                                        DetailRow.REVIEWS,
                                                        reviews.size,
                                                        detailRowPresence
                                                    )
                                                )
                                        )
                                    }
                                }
                                }
                            }
                        }

                        // The Media row - the title's videos, its other
                        // backdrops and its posters - is painted LAST, under
                        // More Like This and the reviews: one row of the chain,
                        // several rails inside it.
                        if (activeTab == DetailTab.MEDIA && hasMediaRow) {
                            // The strip, then the cards of the page it is on:
                            // one row of the chain, several rails inside it
                            // (see mediaStripFocus / mediaCardFocus).
                            item(key = MEDIA_STRIP_KEY, contentType = "section-row") {
                                MediaTabStrip(
                                    tabs = mediaTabs,
                                    activeIndex = mediaTabIndex,
                                    focusRequester = mediaStripFocusRequester,
                                    onKey = mediaStripFocus(
                                        tabs = mediaTabs,
                                        activeIndex = { mediaTabIndex },
                                        onActiveIndex = { index ->
                                            mediaTabIndex = index
                                        },
                                        onFocusContent = {
                                            // DOWN out of the strip: the page's
                                            // cards, in the column the section
                                            // remembers (see
                                            // focusFirstMediaCard).
                                            startFocusMove(DetailRow.MEDIA, DetailFocusDirection.DOWN) {
                                                // F3: the row's own handoff is the
                                                // first resort, the platform's
                                                // search the second - a cards
                                                // row that will not come back
                                                // must not leave the press
                                                // unmoved.
                                                val landed = focusFirstMediaCard()
                                                DetailTrace.note(
                                                    "detail media DOWN landed=$landed"
                                                )
                                                if (!landed) {
                                                    focusByGeometry(
                                                        DetailFocusDirection.DOWN
                                                    )
                                                }
                                            }
                                        },
                                        presence = detailRowPresence
                                    ),
                                    modifier = Modifier
                                        .padding(
                                            start = KBScreenEdge,
                                            top = 14.dp,
                                            bottom = 10.dp
                                        )
                                        .then(traceRowFocus(DetailRow.MEDIA))
                                )
                            }

                            item(key = MEDIA_ROW_KEY, contentType = "section-row") {
                                // A fresh column map per page, parked under the
                                // row's key as the row composes: a card of the
                                // page the viewer just switched away from is
                                // disposed, and a disposed card's requester
                                // still sitting in the row's slots is exactly
                                // the "rail that exists but cannot answer" the
                                // vertical handoff would then have to guess
                                // about (see focusChipColumn).
                                val mediaRowColumns = remember(mediaTab) {
                                    mutableListOf<FocusRequester?>()
                                }
                                chipColumnRequesters[MEDIA_ROW_KEY] = mediaRowColumns

                                // Round four F5 on the media strip: 240x135 is what
                                // a landscape thumb is drawn at. A PORTRAIT card in
                                // the same strip draws at the Poster Size instead,
                                // and warming it at the landscape size would file an
                                // entry it never reads - so those are skipped rather
                                // than warmed wrongly.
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

                                RailRow(
                                    state = mediaRowState,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(
                                        start = 24.dp,
                                        end = 24.dp,
                                        top = 10.dp,
                                        bottom = 10.dp
                                    ),
                                    modifier = Modifier
                                        .padding(bottom = 14.dp)
                                        .focusGroup()
                                        .focusRestorer()
                                        .then(traceRowFocus(DetailRow.MEDIA))
                                        .then(
                                            rememberDetailRailGlide(
                                                state = mediaRowState,
                                                enabled = detailGlide.enabled,
                                                onGlideActiveChange = detailGlide.onActiveChange
                                            ) { index ->
                                                chipColumnRequesters[MEDIA_ROW_KEY]
                                                    ?.getOrNull(index)
                                            }
                                        )
                                ) {
                                    itemsIndexed(
                                        mediaCards,
                                        key = { _, card -> card.id }
                                    ) { cardIndex, card ->
                                        val requester = remember(card.id) {
                                            FocusRequester()
                                        }
                                        val mediaItemContext = LocalContext.current
                                        val mediaSemanticsType = when (mediaTab) {
                                            MediaTab.POSTERS -> ImageOverrides.TYPE_POSTER
                                            MediaTab.CLEARART, MediaTab.CHARACTER_ART -> ImageOverrides.TYPE_LOGO
                                            else -> ImageOverrides.TYPE_BACKDROP
                                        }
                                        val mediaSemantics = mediaOverrideMenuActions(
                                            context = mediaItemContext,
                                            card = card,
                                            tab = mediaTab,
                                            menuType = mediaSemanticsType,
                                            hasOverride = ImageOverrides.hasOverride(
                                                paths = overridePaths,
                                                tmdbId = overrideTmdbId,
                                                type = mediaSemanticsType
                                            ),
                                            overrideTmdbId = overrideTmdbId,
                                            onDone = {}
                                        ).toMenuSemanticsActions()
                                        // Filed by column like every other rail,
                                        // so a press into this one from the
                                        // review rail above it (More Like This
                                        // when there are none) is aimed at the
                                        // column it came from (see focusRow).
                                        registerChipColumn(
                                            MEDIA_ROW_KEY,
                                            cardIndex,
                                            requester
                                        )

                                        MediaThumbCard(
                                            semanticsActions = mediaSemantics,
                                            imageUrl = card.imageUrl,
                                            badge = card.badge,
                                            contentDescription = card.title,
                                            transparent = card.transparent,
                                            fitContained = card.fitContained,
                                            // A poster draws portrait (see
                                            // MediaCardItem.portrait).
                                            portrait = card.portrait,
                                            // A video the player cannot speak
                                            // says so on the card (see
                                            // MediaThumbCard), so the press is
                                            // never a guess. A Themes card with
                                            // no chosen video is marked the same
                                            // way (see MediaCardItem.isThemeCard).
                                            unplayable = if (card.isThemeCard) {
                                                !card.playable
                                            } else {
                                                card.video != null && !card.playable
                                            },
                                            // The Themes page's cards are
                                            // backdrops behind a song, so the song
                                            // and its artist/range are drawn ON
                                            // the card - every card would
                                            // otherwise look the same.
                                            caption = card.title.takeIf {
                                                card.isThemeCard || card.video != null
                                            },
                                            subtitle = card.subtitle.takeIf { card.isThemeCard },
                                            onClick = {
                                                val video = card.video
                                                when {
                                                    // A theme: played straight from
                                                    // its own URL, and a card with
                                                    // none says so rather than
                                                    // opening its backdrop.
                                                    card.isThemeCard -> {
                                                        if (card.playable) {
                                                            playTheme(context, card)
                                                        }
                                                    }
                                                    // A video the trailer player
                                                    // cannot open: the card
                                                    // carries the mark, and the
                                                    // press resolves nothing.
                                                    // It used to build a
                                                    // youtube.com URL out of a
                                                    // Vimeo key and fail in a
                                                    // logged exception the
                                                    // viewer never saw - a dead
                                                    // press that looked like a
                                                    // broken remote.
                                                    video != null && !card.playable -> Unit
                                                    video != null ->
                                                        playTrailer(context, video)
                                                    else -> {
                                                        lastBackdropCardFocusRequester =
                                                            requester
                                                        selectedBackdrop =
                                                            card.fullImageUrl
                                                        selectedBackdropTransparent =
                                                            card.transparent
                                                    }
                                                }
                                            },
                                            modifier = Modifier
                                                .focusRequester(requester)
                                                // Where the section's column
                                                // memory is kept current as the
                                                // viewer walks the cards, so
                                                // both the strip's DOWN and its
                                                // UP can give the column back
                                                // (see lastMediaCardColumn).
                                                .onFocusChanged { state ->
                                                    if (state.hasFocus) {
                                                        lastMediaCardColumn = cardIndex
                                                    }
                                                }
                                                // The row's own handoff: UP is
                                                // the tab strip, DOWN is the
                                                // chain's press out of the page.
                                                .onPreviewKeyEvent(
                                                    mediaCardFocus(
                                                        cardIndex,
                                                        onFocusStrip = {
                                                            startFocusMove(DetailRow.MEDIA, DetailFocusDirection.UP) {
                                                                // F3: strip first,
                                                                // geometry second -
                                                                // a strip the
                                                                // scroll disposed
                                                                // and the reveal
                                                                // could not bring
                                                                // back is a miss,
                                                                // not a dead key.
                                                                val landed = focusMediaStrip(
                                                                    DetailRow.MEDIA
                                                                )
                                                                DetailTrace.note(
                                                                    "detail media UP landed=$landed"
                                                                )
                                                                if (!landed) {
                                                                    focusByGeometry(
                                                                        DetailFocusDirection.UP
                                                                    )
                                                                }
                                                            }
                                                        },
                                                        presence = detailRowPresence
                                                    )
                                                ),
                                            // The row's long press: which surface of
                                            // this title the pressed still becomes.
                                            // Only artwork offers one - a trailer
                                            // card carries no imagePath, and the
                                            // Trailers page offers no rows either.
                                            onLongClick = {
                                                if (card.video == null && !card.isThemeCard &&
                                                    (card.imagePath != null || card.remoteUrl != null)
                                                ) {
                                                    mediaImageMenuCardFocusRequester =
                                                        requester
                                                    mediaImageMenu = card
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // A STABLE STRIP CAN OPEN A TAB WITH NOTHING IN IT
                        // YET (spec 2026-11-21, rule 3). The pill no longer
                        // pops in with its content, so the tab says which of
                        // "still loading" and "this title has none" it is
                        // instead of painting an unexplained blank region.
                        // Details has no sentence: its facts and ratings are
                        // leaf surfaces, and an empty Details tab is exactly
                        // what the content sink is for (acceptance 6).
                        val emptyTabRes = when (activeTab) {
                            DetailTab.EPISODES ->
                                if (!pageRowPresence.hasEpisodesRow) {
                                    DetailTabChain.placeholderRes(
                                        activeTab,
                                        rowsStillArriving()
                                    )
                                } else {
                                    null
                                }
                            DetailTab.DETAILS ->
                                if (
                                    !pageRowPresence.hasKeywordsRow &&
                                    !pageRowPresence.hasNetworkRow &&
                                    !pageRowPresence.hasProductionRow &&
                                    detailFacts.isEmpty() &&
                                    mdbListRatings?.hasAny != true &&
                                    (tmdbDetail?.voteAverage ?: 0.0) <= 0.0
                                ) {
                                    DetailTabChain.placeholderRes(activeTab, false)
                                } else {
                                    null
                                }
                            DetailTab.RATINGS ->
                                if (!ratingsHasScores) {
                                    DetailTabChain.placeholderRes(
                                        activeTab,
                                        rowsStillArriving()
                                    )
                                } else {
                                    null
                                }
                            DetailTab.CAST ->
                                if (
                                    !pageRowPresence.hasPeopleRow &&
                                    m.cast.isNullOrEmpty() &&
                                    m.director.isNullOrEmpty()
                                ) {
                                    DetailTabChain.placeholderRes(
                                        activeTab,
                                        rowsStillArriving()
                                    )
                                } else {
                                    null
                                }
                            DetailTab.MORE_LIKE_THIS ->
                                if (
                                    !pageRowPresence.hasCollectionRow &&
                                    !pageRowPresence.hasMoreLikeThisRow
                                ) {
                                    DetailTabChain.placeholderRes(
                                        activeTab,
                                        rowsStillArriving()
                                    )
                                } else {
                                    null
                                }
                            // The reviews section is always on the page now
                            // (the write tile lives in it, E2/F5), and it prints
                            // its own empty line - so this tab has no separate
                            // placeholder to add at the end.
                            DetailTab.REVIEWS -> null
                            DetailTab.MEDIA ->
                                if (!pageRowPresence.hasMediaRow) {
                                    DetailTabChain.placeholderRes(
                                        activeTab,
                                        rowsStillArriving()
                                    )
                                } else {
                                    null
                                }
                        }
                        if (emptyTabRes != null) {
                            if (activeTab != DetailTab.RATINGS) {
                                item(
                                    key = "tabplaceholder:${activeTab.name}",
                                    contentType = "status"
                                ) {
                                    if (activeTab == DetailTab.EPISODES) {
                                        // B3: a series with no seasons gets an
                                        // honest placeholder WITH RETRY on TV,
                                        // matching the phone's card.
                                        val loadingPlaceholder = rowsStillArriving()
                                        EpisodesStatusMessage(
                                            icon = if (loadingPlaceholder) {
                                                KB_STATUS_ICON_WAITING
                                            } else {
                                                KB_STATUS_ICON_INBOX
                                            },
                                            message = stringResource(emptyTabRes),
                                            onRetry = if (loadingPlaceholder) {
                                                null
                                            } else {
                                                {
                                                    viewModel.invalidateDetailFreshnessForRetry()
                                                    detailRetryTick++
                                                }
                                            }
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(emptyTabRes),
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(
                                                start = 24.dp,
                                                end = 24.dp,
                                                top = 12.dp
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "bottomspacer", contentType = "spacer") {
                            Box(
                                modifier = Modifier.height(40.dp)
                            )
                        }
                    }
                }

                // The Media row's backdrop press: the still, fullscreen, over a
                // scrim, and dismissed by Back or either vertical press. This
                // page's only destination-less zoom (see BackdropOverlay).
                selectedBackdrop?.let { backdrop ->
                    BackdropOverlay(
                        imageUrl = backdrop,
                        transparent = selectedBackdropTransparent,
                        onDismiss = { dismissBackdropOverlay() }
                    )
                }

                val detailOverlayMenus: @Composable () -> Unit = {
                // The Media row's long-press menu (see DetailMediaRow.overrideRows).
                // Rows are written with the SURFACE the card's own page keyed
                // them by: a still on the Backdrops page is a candidate for the
                // four surfaces that draw a backdrop, a poster for the one that
                // draws a poster everywhere.
                mediaImageMenu?.let { card ->
                    val menuType = when (mediaTab) {
                        MediaTab.POSTERS -> ImageOverrides.TYPE_POSTER
                        MediaTab.CLEARART, MediaTab.CHARACTER_ART -> ImageOverrides.TYPE_LOGO
                        else -> ImageOverrides.TYPE_BACKDROP
                    }
                    PosterContextMenu(
                        title = upNextDisplayTitleOrNull(tmdbDetail?.title)
                            ?: upNextDisplayTitleOrNull(tmdbDetail?.name)
                            ?: UNKNOWN_SHOW_NAME,
                        subtitle = mediaTab?.label,
                        actions = mediaOverrideMenuActions(
                            context = context,
                            card = card,
                            tab = mediaTab,
                            menuType = menuType,
                            hasOverride = ImageOverrides.hasOverride(
                                paths = overridePaths,
                                tmdbId = overrideTmdbId,
                                type = menuType
                            ),
                            overrideTmdbId = overrideTmdbId,
                            onDone = { dismissMediaImageMenu() }
                        ),
                        onDismiss = { dismissMediaImageMenu() }
                    )
                }

                selectedReview?.let { review ->
                    ReviewOverlay(
                        review = review,
                        onDismiss = {
                            dismissReviewOverlay()
                        }
                    )
                }

                // The review composer (spec 2026-11-29, E2/F4). Composed while
                // it is open, so a failed post keeps the dialog - and with it
                // the viewer's text - on screen; success closes it, and the
                // new review at the head of the rail is the confirmation.
                if (composeReview && kidsCeiling == null) {
                    val draft = ReviewDraftMemory.read(profileDetailKey)
                    TraktReviewCompose(
                        phone = false,
                        pending = composePending,
                        error = composeError,
                        draftKey = profileDetailKey,
                        initialText = draft?.first.orEmpty(),
                        initialSpoiler = draft?.second == true,
                        onDraftChange = { text, spoiler ->
                            ReviewDraftMemory.save(profileDetailKey, text, spoiler)
                        },
                        onDismiss = { dismissReviewCompose() },
                        onPost = { text, spoiler ->
                            val session = composeSession
                            val requestKey = profileDetailKey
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
                                    requestKey != profileDetailKey ||
                                    viewModel.currentProfileKey() != requestProfile
                                ) {
                                    return@launch
                                }
                                composePending = false
                                if (outcome is TraktCommentOutcome.Landed) {
                                    dismissReviewCompose()
                                } else {
                                    composeError = outcome
                                }
                            }
                        },
                        onReconnect = {
                            // The connect page owns the grant; leaving the
                            // composer is honest, because there is nothing
                            // this dialog can send until it lands.
                            composeSession += 1
                            composePending = false
                            composeReview = false
                            composeError = null
                            onOpenTrakt()
                        }
                    )
                }

                // Long-press on a NETWORK or PRODUCTION chip: mirror it onto
                // Home exactly like a Search browse chip, so a network the
                // viewer keeps coming back to gets its own tile on Home. The
                // chip's own category decides the rail - a network lands on
                // the Services & Networks rail, a production company on the
                // Studios rail - so the tile joins the right row without the
                // menu having to choose one. A press already opens the chip's
                // screen, so this menu holds only what a press cannot say.
                studioChipMenu?.let { target ->
                    PosterContextMenu(
                        title = target.name,
                        subtitle = if (target.categoryKey == "studios") {
                            "Production company"
                        } else {
                            "Network"
                        },
                        actions = studioChipMenuActions(
                            context = chipMenuContext,
                            target = target,
                            onDone = {
                                dismissStudioChipMenu()
                                chipMenuRevision += 1
                            }
                        ),
                        onDismiss = {
                            dismissStudioChipMenu()
                        }
                    )
                }

                posterMenu?.let { target ->
                    // Same key/type the rail badges use, so the toggle always
                    // matches what the poster currently shows.
                    val menuMediaType =
                        target.mediaType.lowercase()

                    // The IMDB flavor first, then the poster's own
                    // `tmdb:<n>` one, so the mark/unmark toggle matches a
                    // poster that badges off the unresolved flavor.
                    val isWatched =
                        resolvedPosterIdsState.value[
                            viewModel.posterLookupKey(
                                target.tmdbId,
                                menuMediaType
                            )
                        ]?.let { imdbId ->
                            viewModel.watchedKey(
                                imdbId,
                                menuMediaType
                            ) in watchedKeysState.value
                        } == true ||
                            viewModel.watchedKey(
                                WatchedStatusKeys.tmdbKeyId(target.tmdbId),
                                menuMediaType
                            ) in watchedKeysState.value

                    PosterContextMenu(
                        title = target.name.ifBlank { "Untitled" },
                        // The recommendation's TMDB id plus the IMDB one this
                        // screen already resolved for the poster badge, so an
                        // add from a recommendation reaches the trackers with
                        // the pair they key off instead of a TMDB id alone.
                        libraryTarget = LibraryAddTarget(
                            mediaType = target.mediaType,
                            imdbId = resolvedPosterIdsState.value[
                                viewModel.posterLookupKey(
                                    target.tmdbId,
                                    menuMediaType
                                )
                            ],
                            tmdbId = target.tmdbId,
                            title = target.name.ifBlank { "Untitled" },
                            posterUrl = target.posterUrl ?: viewModel.currentPosterUrl()
                        ),
                        hideTarget = hideTarget(
                            target.name.ifBlank { "Untitled" },
                            target.mediaType,
                            target.posterUrl ?: viewModel.currentPosterUrl(),
                            listOf(
                                "tmdb:${target.tmdbId}",
                                resolvedPosterIdsState.value[
                                    viewModel.posterLookupKey(
                                        target.tmdbId,
                                        menuMediaType
                                    )
                                ]
                            )
                        ),
                        actions = listOf(
                            PosterContextAction(
                                menuId = PosterMenuActionId.GO_TO_DETAILS,
                                label = stringResource(R.string.action_go_to_details),
                                description = "Open this title's detail page"
                            ) {
                                val selected = target
                                posterMenu = null
                                selected.returnTarget?.let {
                                    DetailReturnFocus.record(it)
                                }
                                scope.launch {
                                    val imdbId = viewModel
                                        .resolveImdbId(
                                            selected.tmdbId,
                                            selected.mediaType
                                        )

                                    if (imdbId != null) {
                                        onNavigateDetail(
                                            selected.mediaType,
                                            imdbId
                                        )
                                    }
                                }
                            },
                            PosterContextAction(
                                label = watchedMenuLabel(
                                    isWatched = isWatched,
                                    mediaType = target.mediaType
                                ),
                                description = watchedMenuDescription(
                                    isWatched = isWatched,
                                    mediaType = target.mediaType
                                )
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
                                handFocusBack("poster menu", lastPosterFocusRequester) {
                                    selected.returnTarget?.targetKey
                                        ?.let { railFocusRequesters[it] }
                                }
                            }
                        ),
                        onDismiss = {
                            dismissPosterMenu()
                        }
                    )
                }

                seasonMenu?.let { target ->
                    val seasonWatchedSet =
                        WatchedEpisodeState
                            .effectiveWatchedEpisodesForSeason(
                                parentId = id,
                                season = target.seasonNumber,
                                simklWatchedEpisodes =
                                    simklWatchedEpisodes,
                                watchedEpisodeKeys =
                                    watchedEpisodeKeys
                            )
                    val isSeasonWatched =
                        target.episodeNumbers.isNotEmpty() &&
                            target.episodeNumbers.all {
                                it in seasonWatchedSet
                            }
                    val menuContext = LocalContext.current

                    PosterContextMenu(
                        title = displayName.ifBlank {
                            "Untitled"
                        },
                        subtitle = target.seasonName,
                        actions = seasonMenuActions(
                            context = menuContext,
                            seasonName = target.seasonName,
                            isSeasonWatched = isSeasonWatched,
                            wholeSeriesWatched = wholeSeriesWatched,
                            simklPageUrl = simklPageUrl,
                            onToggleSeason = {
                                val selected = target
                                seasonMenu = null
                                beginSeasonMarkReturn(selected)
                                if (isSeasonWatched) {
                                    viewModel.markSeasonUnwatched(
                                        selected.seasonNumber,
                                        selected.episodeNumbers
                                    )
                                } else {
                                    viewModel.markSeasonWatched(
                                        selected.seasonNumber,
                                        selected.episodeNumbers
                                    )
                                }
                                handFocusBack("season menu", lastSeasonFocusRequester) {
                                    seasonFocusRequesters[target.seasonNumber]
                                }
                            },
                            onToggleSeries = {
                                val selected = target
                                seasonMenu = null
                                beginSeasonMarkReturn(selected)
                                if (wholeSeriesWatched) {
                                    viewModel.markSeriesUnwatched()
                                } else {
                                    viewModel.markSeriesWatched(wholeSeriesEpisodeNumbers)
                                }
                                handFocusBack("season menu", lastSeasonFocusRequester) {
                                    seasonFocusRequesters[target.seasonNumber]
                                }
                            },
                            onSimklOpened = { dismissSeasonMenu() },
                            onRateSeason = {
                                val selected = target
                                dismissSeasonMenu()
                                seasonRateTarget = selected.seasonNumber to selected.seasonName
                            }
                        ),
                        onDismiss = {
                            dismissSeasonMenu()
                        }
                    )
                }

                // The hero Play button's long-press menu. Both rows hand the
                // press back to the auto-play effect above (which owns the one
                // navigation into the picker) rather than building a second
                // copy of it here: the flag each row sets is what that effect
                // reads, and clearing `autoPlayed` lets it run again for a
                // title whose screen has already auto-played once.
                if (playButtonMenu) {
                    PosterContextMenu(
                        title = displayName.ifBlank { "Play" },
                        subtitle = playLabel,
                        // The title's own page is the most natural place to
                        // add it to My List; before this the only Library rows
                        // were on OTHER titles' poster menus (a More Like This
                        // or collection card), so a viewer had to leave the
                        // page they were on to save it. The shared menu adds
                        // the Add to Library / Add to list rows itself.
                        libraryTarget = LibraryAddTarget(
                            mediaType = normalizedType,
                            imdbId = id.takeIf { it.startsWith("tt") },
                            tmdbId = tmdbDetail?.id,
                            title = displayName.ifBlank { "Untitled" },
                            posterUrl = viewModel.currentPosterUrl()
                        ),
                        actions = listOf(
                            PosterContextAction(
                                menuId = PosterMenuActionId.PLAY_FROM_BEGINNING,
                                label = stringResource(R.string.detail_play_from_beginning),
                                description =
                                    "Start this title over, ignoring saved progress"
                            ) {
                                dismissPlayButtonMenu()
                                startOver = true
                                autoPlayed = false
                                playPress++
                            },
                            PosterContextAction(
                                menuId = PosterMenuActionId.PLAY_MANUALLY,
                                label = stringResource(R.string.detail_play_manually),
                                description = "Pick a source instead of auto-selecting"
                            ) {
                                dismissPlayButtonMenu()
                                manualPick = true
                                autoPlayed = false
                                playPress++
                            }
                        ),
                        onDismiss = { dismissPlayButtonMenu() }
                    )
                }
                }
                detailOverlayMenus()

                // Keep the tail overlays in their own composable lambda so the
                // giant DetailScreen method stays under the JVM 64 KB limit.
                val detailTailOverlays: @Composable () -> Unit = {
                // The Library button's hold: the app's shared title menu, so
                // "Add to list…" behaves here exactly as it does from a poster
                // - and its own Add to Library / In Library row is this
                // button's long form. Nothing is spelled out again: the menu
                // builds both library rows itself from the target.
                val ratingHost = LocalPosterMenuHost.current
                LaunchedEffect(ratingDialog) {
                    if (ratingDialog) {
                        ratingHost.openRating(
                            target = HideTarget(
                                title = libraryButtonTarget.title,
                                mediaType = libraryButtonTarget.mediaType,
                                posterUrl = libraryButtonTarget.posterUrl,
                                ids = listOf(libraryButtonTarget.imdbId, libraryButtonTarget.tmdbId?.toString()),
                                year = libraryButtonTarget.year
                            ),
                            invokerKey = "detail_library_button",
                            onDismiss = { ratingDialog = false }
                        )
                    }
                }

                if (libraryButtonMenu) {
                    PosterContextMenu(
                        title = displayName.ifBlank { "Untitled" },
                        actions = com.kennyb1201.kbstream.ui.components.simklStatusActions(
                            context = context,
                            target = libraryButtonTarget,
                            knownStatus = simklKnownStatus,
                            onPicked = { picked ->
                                simklKnownStatus = picked
                                libraryButtonMenu = false
                                handFocusBack(
                                    "library button menu",
                                    libraryButtonFocusRequester
                                )
                            },
                            onCompleted = {
                                libraryButtonTarget.tmdbId?.let { tmdbId ->
                                    viewModel.markPosterWatched(tmdbId, libraryButtonTarget.mediaType)
                                }
                            }
                        ),
                        libraryTarget = libraryButtonTarget,
                        onDismiss = {
                            libraryButtonMenu = false
                            handFocusBack(
                                "library button menu",
                                libraryButtonFocusRequester
                            )
                        }
                    )
                }

                SeasonRateDialogHost(
                    target = seasonRateTarget,
                    mediaType = type,
                    ids = listOf(id),
                    title = displayName,
                    year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                        ?.take(4)?.toIntOrNull(),
                    onDismiss = { seasonRateTarget = null }
                )

                episodeMenu?.let { target ->
                    DetailEpisodeMenuOverlay(
                        target = target,
                        id = id,
                        type = type,
                        displayName = displayName,
                        year = (tmdbDetail?.releaseDate ?: tmdbDetail?.firstAirDate)
                            ?.take(4)?.toIntOrNull(),
                        poster = m.poster,
                        description = m.description,
                        backdropUrl = backdropUrl,
                        clearLogoUrl = clearLogoUrl,
                        cast = tmdbDetail?.credits?.cast.orEmpty(),
                        airedEpisodesInSeason = airedEpisodesInSeason,
                        spoilerFreeEnabled = spoilerFreeEnabled,
                        wholeSeriesWatched = wholeSeriesWatched,
                        wholeSeriesEpisodeNumbers = wholeSeriesEpisodeNumbers,
                        simklWatchedEpisodes = simklWatchedEpisodes,
                        watchedEpisodeKeys = watchedEpisodeKeys,
                        inProgressByStreamId = inProgressByStreamId,
                        resumeInfo = resumeInfo,
                        viewModel = viewModel,
                        onNavigateStreams = onNavigateStreams,
                        onClose = { episodeMenu = null },
                        onDismiss = { dismissEpisodeMenu() },
                        onMarkAction = { beginEpisodeMarkReturn(target) },
                        onHandFocusBack = {
                            // First frame after the menu closes: hold the pressed
                            // card while watched/resume republication is settling.
                            // The pending window re-asserts this same pinned card
                            // after settlement through recordPinned.
                            handFocusBack("episode menu", lastEpisodeFocusRequester) {
                                episodeFocusRequesters[target.season to target.episode]
                            }
                        }
                    )
                }

                // The screensaver is drawn LAST, over the page and every menu
                // it can raise: it is the whole screen for as long as it is
                // up. A composable of this page, not a route, so the back
                // stack, the scroll position and the rails' focus state are
                // untouched by the show.
                BackHandler(enabled = screensaver.visible) {
                    screensaver.dismiss()
                }
                if (screensaver.visible && screensaver.slides.isNotEmpty()) {
                    HomeScreensaver(
                        slides = screensaver.slides,
                        // The current title's own genres come from the detail
                        // this page already loaded; the related titles read the
                        // persisted map (never a fetch the overlay has to wait
                        // on). A related title nothing has resolved yet simply
                        // shows its wordmark alone.
                        genreOf = { meta ->
                            if (
                                screensaverCurrentKey != null &&
                                "${meta.id}:${meta.type}" == screensaverCurrentKey
                            ) {
                                screensaverCurrentGenre
                            } else {
                                screensaverPersistedGenres["${meta.id}:${meta.type}"]
                            }
                        },
                        onExit = { screensaver.dismiss() }
                    )
                }
                }
                detailTailOverlays()
            }
        }
    }
}

@Composable
private fun DetailFactCard(
    fact: DetailFactItem,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = KBShapeChip,
        colors = SurfaceDefaults.colors(
            containerColor =
                KBSurfaceRaised.copy(alpha = 0.96f),
            contentColor = KBTextHi
        )
    ) {
        Column(
            modifier = Modifier
                // A wrapping fact gets room to be read: the two-line cap below
                // is what truncated it, but at 150dp even an uncapped sentence
                // would stack into a column taller than the posters above it.
                .width(if (fact.wrap) 280.dp else 150.dp)
                .padding(
                    horizontal = 11.dp,
                    vertical = 9.dp
                )
        ) {
            Text(
                text = fact.label.uppercase(),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = fact.value,
                color = KBTextHi,
                style = MaterialTheme.typography.bodySmall,
                // Only a wrapping fact may exceed two lines (see [wrap]):
                // everything else keeps the ellipsis it has always had.
                maxLines = if (fact.wrap) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun SeasonPosterRow(
    posterResolver: SeasonPosterResolver,
    // F10: TVDB season poster URLs (season number -> URL), last rung only.
    tvdbSeasonPosters: Map<Int, String> = emptyMap(),
    // The page's own modifier for the row: it carries the focus observation
    // that makes the EPISODES landing verifiable (spec 2026-11-21, rule 5).
    rowModifier: Modifier = Modifier,
    // Rule 7: while the selected season's episodes are loading, the posters
    // wait instead of competing for the same network.
    episodesPaused: Boolean = false,
    state: LazyListState,
    // Hold-to-glide, handed from the page (see rememberDetailRailGlide): the
    // switch it read once, and the frame session it opened.
    holdToGlide: Boolean,
    onGlideActiveChange: (Boolean) -> Unit,
    seasons: List<Int>,
    seasonPremiereDates: Map<Int, LocalDate>,
    today: LocalDate,
    currentSelectedSeason: Int?,
    onSeasonSelected: (Int) -> Unit,
    onSeasonFocused: (Int) -> Unit,
    seasonFocusRequesters: MutableMap<Int, FocusRequester>,
    // The season's own name when TMDB gives it one (American Horror Story's
    // "Coven", Monster's "The Jeffrey Dahmer Story"), else null and the row
    // falls back to its number. The heading used to borrow this name; the
    // caption under the poster is where it belongs now.
    seasonNameFor: (Int) -> String?,
    seasonEpisodeNumbersFor: (Int) -> List<Int>?,
    onSeasonLongPress: (
        Int,
        String,
        List<Int>,
        FocusRequester
    ) -> Unit,
    // The item's own vertical press. Owned by the page and handed in whole
    // rather than decided here: what UP and DOWN mean in this section is a
    // chain question (see seasonChipVerticalFocus), and the row must not grow
    // a second idea of where the rows around it are.
    chipVerticalFocus: (KeyEvent) -> Boolean,
    seasonSemanticsActions: ((Int) -> List<KBCustomAction>)? = null
) {
    // The seasons as POSTERS (spec 2026-11-15, the poster season picker): one
    // item per season, its own poster and a caption under it, and the whole row
    // is what focus lands on - there is no heading above it to be cut off, which
    // is the clip bug fixed by deletion rather than by another scroll fix.
    //
    // ONE STRONG RING (spec 2026-11-28, F1): whether the focus is anywhere in
    // this row. `hasFocus`, not `isFocused`, because the row's own node is never
    // the focused one - an item's Box is (the same read the strip's container
    // uses). While it is true the selected poster keeps its full 2dp accent
    // ring; once the focus leaves for a card below or a pill above, that ring
    // drops to the faint 1dp mark and the live focus is the only strong ring on
    // the page. Hoisted here rather than per item because it is a ROW fact: a
    // move between two posters keeps it true and so never recomposes the row.
    var rowFocused by
        remember {
            mutableStateOf(false)
        }

    RailRow(
        state = state,
        contentPadding = PaddingValues(
            start = 24.dp,
            end = 24.dp,
            top = 10.dp,
            bottom = 10.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = rowModifier
            .onFocusChanged { focusState ->
                rowFocused = focusState.hasFocus
            }
            .padding(bottom = 10.dp)
            .focusGroup()
            // Hold Left / Right to glide the seasons; the landing is the season
            // poster the row stopped at, by the season number its card is filed
            // under (see seasonFocusRequesters).
            .then(
                rememberDetailRailGlide(
                    state = state,
                    enabled = holdToGlide,
                    onGlideActiveChange = onGlideActiveChange
                ) { index ->
                    seasons.getOrNull(index)?.let { season ->
                        seasonFocusRequesters[season]
                    }
                }
            )
    ) {
        items(
            items = seasons,
            key = { it }
        ) { season ->
            val selected =
                season == currentSelectedSeason

            val seasonPremiere =
                seasonPremiereDates[season]

            val seasonUnavailable =
                seasonPremiere?.isAfter(today) == true

            val posterFocusRequester =
                remember(season) {
                    FocusRequester()
                }

            // Unfile the poster's requester on dispose so a season-chip return
            // never resolves a dead instance from the live map.
            DisposableEffect(season, posterFocusRequester) {
                seasonFocusRequesters[season] = posterFocusRequester
                onDispose {
                    if (seasonFocusRequesters[season] === posterFocusRequester) {
                        seasonFocusRequesters.remove(season)
                    }
                }
            }

            // The caption is the season's OWN name when it has one, else its
            // number - the label the chip carried, with the name the heading
            // used to wear. It is TEXT now: no pill, no chip chrome (see
            // SeasonPosterArt).
            val ownName = seasonNameFor(season)?.takeIf { it.isNotBlank() }
            val seasonName =
                when {
                    season == 0 -> "SPECIALS"
                    ownName != null -> ownName.uppercase(Locale.US)
                    seasonUnavailable -> "SEASON $season \u00b7 ${seasonPremiere?.year}"
                    else -> "SEASON $season"
                }

            val episodeNumbers =
                seasonEpisodeNumbersFor(season)

            // The poster for THIS season, resolved as the item composes - which
            // is the repository's Lazy rule: a LazyRow composes the seasons in
            // and near the viewport, so the row resolves those and the rest as
            // they scroll in. No poster of its own = the caption alone, with no
            // frame drawn (see SeasonPosterArt).
            val posterUrl =
                rememberSeasonPoster(
                    season = season,
                    resolver = posterResolver,
                    // Rule 7: the selected season's episodes are the thing the
                    // viewer is waiting for; poster lookups wait their turn
                    // instead of competing for the same host's requests.
                    paused = episodesPaused,
                    tvdbFallback = tvdbSeasonPosters[season]
                )

            var posterFocused by remember(season) {
                mutableStateOf(false)
            }

            Box(
                modifier = Modifier
                    .focusRequester(posterFocusRequester)
                    // Focus SELECTS the season, exactly as the chip's did: the
                    // episodes below change as the focus moves across the row.
                    .onFocusChanged { focusState ->
                        posterFocused = focusState.isFocused
                        if (focusState.isFocused) {
                            onSeasonFocused(season)
                        }
                    }
                    .onPreviewKeyEvent(chipVerticalFocus)
                    // Long press opens the season menu - withheld on a season
                    // with no episodes to mark yet, and on one no source can
                    // enumerate: there is nothing honest for the menu to offer.
                    .then(
                        rememberLongPressModifier(
                            if (seasonUnavailable || episodeNumbers.isNullOrEmpty()) {
                                null
                            } else {
                                {
                                    onSeasonLongPress(
                                        season,
                                        seasonName,
                                        episodeNumbers,
                                        posterFocusRequester
                                    )
                                }
                            }
                        )
                    )
                    .clickable {
                        onSeasonSelected(season)
                    }
                    .kbCustomActions(
                        seasonSemanticsActions?.invoke(season).orEmpty()
                    )
                    .padding(vertical = 2.dp)
            ) {
                SeasonPosterArt(
                    posterUrl = posterUrl,
                    caption = seasonName,
                    posterWidth = 84.dp,
                    selected = selected,
                    available = !seasonUnavailable,
                    focused = posterFocused,
                    surface = "tv",
                    // F1: the full selected ring only while this row holds the
                    // focus - demoted to the faint 1dp mark the moment it does
                    // not, which is what leaves one strong ring on screen.
                    focusOnRow = rowFocused
                )
            }
        }
    }
}

@Composable
private fun CastCard(
    member: TmdbCastMember,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember {
        mutableStateOf(false)
    }

    // Reduced motion: the portrait does not zoom. It also took the default
    // spring where every sibling focus cue in the app uses a short tween, so
    // the same press eased differently here than on the poster beside it.
    val reducedMotion = rememberReducedMotion()
    val imageScale by animateFloatAsState(
        targetValue =
            if (isFocused && !reducedMotion) 1.08f else 1f,
        animationSpec = tween(rememberMotionMs(KB_ALPHA_FADE_MS)),
        label = "castImageScale"
    )

    val posterUrl = remember(
        member.profilePath,
        member.tvdbImageUrl
    ) {
        member.profilePath?.let {
            // w342 gives enough pixels for the 96dp circle + 1.08f focus
            // scale without looking grainy on high-density TV panels.
            "https://image.tmdb.org/t/p/w342$it"
        } ?: member.tvdbImageUrl?.takeIf { it.isNotBlank() }
    }

    val initials = remember(member.name) {
        member.name
            .trim()
            .split(" ")
            .mapNotNull {
                it.firstOrNull()?.uppercaseChar()
            }
            .take(2)
            .joinToString("")
    }

    Column(
        horizontalAlignment =
            Alignment.CenterHorizontally,
        modifier = Modifier
            .width(132.dp)
            .padding(end = 20.dp)
    ) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(
                shape = CircleShape
            ),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = KBSurfaceRaised,
                contentColor = KBTextHi,
                focusedContainerColor =
                    KBSurfaceRaised,
                focusedContentColor = KBTextHi,
                pressedContainerColor =
                    KBSurfaceRaised,
                pressedContentColor = KBTextHi
            ),
            scale = ClickableSurfaceDefaults.scale(
                // No growth: the cast rail packs several circles per row, and growing
                // one would shove its neighbors; the press-in still gives feedback.
                focusedScale = KBFocusNone,
                pressedScale = KBFocusPressed
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(
                    border = BorderStroke(
                        1.dp,
                        KBTextLo.copy(alpha = 0.25f)
                    ),
                    shape = CircleShape
                ),
                focusedBorder = Border(
                    // 2dp, the ring every focused surface in the app draws; a
                    // cast circle is a row-class target, not a heavier one.
                    border = KBFocusBorder,
                    shape = CircleShape
                )
            ),
            glow = ClickableSurfaceDefaults.glow(
                focusedGlow = rememberSettledGlow(
                    focused = isFocused,
                    elevation = KBFocusGlowSmall
                )
            ),
            modifier = modifier
                .size(96.dp)
                .onFocusChanged {
                    isFocused = it.isFocused
                }
        ) {
            if (posterUrl != null) {
                AsyncImage(
                    // No ImageRequest and no crossfade: this rail paints a
                    // row of circles at once, so it takes the loader's
                    // no-fade default (see MainApplication.newImageLoader).
                    model = posterUrl,
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        // graphicsLayer, not Modifier.scale: the focus
                        // animation reads imageScale INSIDE the layer block,
                        // so it invalidates the layer per frame instead of
                        // recomposing this card (and re-resolving its image)
                        // on every focus transition.
                        .graphicsLayer {
                            scaleX = imageScale
                            scaleY = imageScale
                        }
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initials,
                        style =
                            MaterialTheme.typography.titleLarge,
                        color = KBTextLo
                    )
                }
            }
        }

        Text(
            member.name,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style =
                MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .padding(top = 10.dp)
                .fillMaxWidth()
        )

        member.character?.let {
            Text(
                it,
                color = KBTextLo,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                style =
                    MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PeopleSeparatorCard() {
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(96.dp)
            .padding(end = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .kbPillPanel(KBShapePill)
                .padding(horizontal = 6.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.detail_crew),
                color = KBTextLo,
                style = com.kennyb1201.kbstream.ui.theme.KBType.eyebrow,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun EpisodeCard(
    ep: ResolvedEpisode,
    /** The season the rail was loaded for - the fallback when no order renumbers this card. */
    listedSeason: Int,
    /**
     * OMDb's score for this episode, or null before that season's answer (see
     * [DetailViewModel.episodeRatings]). Used only where TMDB has no score of
     * its own; the plate then says IMDB rather than TMDB.
     */
    imdbRating: Double? = null,
    /**
     * MyAnimeList's score for this episode, or null for a show SeriesGraph has
     * none for (every live-action title). Drawn as its own plate in the card's
     * header, because it answers a different question than the score above it:
     * anime viewers judge the episode by MAL, not by IMDb.
     */
    malRating: Double? = null,
    isWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    fallbackImageUrl: String? = null,
    progressFraction: Float = 0f,
    semanticsActions: List<KBCustomAction> = emptyList(),
    /**
     * False when TMDB's dates for this season are known to be contradicted
     * elsewhere (see seasonsWithStaleDates): a future air date then no longer
     * marks the card UNAVAILABLE, because the row is stale rather than the
     * episode unaired.
     */
    airDatesTrusted: Boolean = true,
    /**
     * The screen's already-collected mode. One collector for the whole page
     * instead of one per episode card (a 24-episode season used to run 24
     * collectors on the same flow and re-read the pref in each).
     */
    spoilerFree: Boolean
) {
    val posterUrl = remember(ep.thumbnail, fallbackImageUrl) {
        ep.thumbnail?.takeIf {
            it.isNotBlank()
        } ?: fallbackImageUrl?.takeIf {
            it.isNotBlank()
        } ?: ""
    }
    // Batch 3: one remembered scrim per episode card, not a fresh brush on
    // every focus-driven recomposition.
    val episodeScrimBrush = remember {
        Brush.verticalGradient(
            listOf(
                KBVoid.copy(alpha = 0.2f),
                KBVoid.copy(alpha = 0.7f),
                KBVoid.copy(alpha = 0.95f)
            )
        )
    }

    val isUnavailable = remember(ep.airDate, airDatesTrusted) {
        airDatesTrusted && isEpisodeUnavailable(ep.airDate)
    }

    // Spoiler-free mode. An episode the viewer has not started is listed
    // without its own identity - no name, no synopsis, no frame from it - so
    // browsing a season cannot hand them a plot they have not reached. Watched
    // episodes and the one they are part-way through keep everything: the
    // first is behind them, the second is where they left off. [spoilerFree] is
    // collected once by the screen through the synced revision, so a mode
    // switched on another device still repaints the cards already on screen.
    val hidesSpoiler = SpoilerFree.hidesIdentity(
        enabled = spoilerFree,
        watched = isWatched,
        started = progressFraction > 0f
    )
    val listedTitle = if (hidesSpoiler) {
        SpoilerFree.episodeLabel(
            hidden = true,
            // The chosen order's number, else TMDB's (spec 2026-11-13, F3).
            episodeNumber = ep.shownEpisode(listedSeason),
            realTitle = ep.name
        )
    } else {
        ep.name ?: ""
    }

    // Stable per-card click (perf spec 2026-11-22, item 4 remainder): an
    // episode row hands the card a fresh closure on every pass otherwise, and
    // the handler is read through rememberUpdatedState so a new callback from
    // the caller does not rebuild the card.
    val currentOnClick = rememberUpdatedState(onClick)
    val posterClick = remember(isUnavailable) {
        { if (!isUnavailable) currentOnClick.value() }
    }

    PosterCard(
        posterUrl = posterUrl,
        // Never the real name when hidden: a screen reader announcing "The
        // Funeral" is the same spoiler the visible title is.
        contentDescription = listedTitle,
        // The spoiler cover below (a 0.94-alpha void scrim over the artwork)
        // is what guarantees an unwatched episode's frame is never legible, on
        // every API level. The per-frame RenderEffect blur that used to soften
        // it on API 31+ is gone: it re-evaluated while this episode row
        // scrolled, and under a 94% scrim it was not visible anyway.
        isWatched = isWatched,
        // An unaired episode still draws the UNAVAILABLE badge; it must not
        // also be playable. Clicking it used to launch source resolution for an
        // episode that has not aired, which then failed with a source error.
        onClick = posterClick,
        onLongClick = if (isUnavailable) null else onLongClick,
        modifier = modifier
            .kbCustomActions(
                actions = semanticsActions + listOf(
                    KBCustomAction(
                        label = stringResource(R.string.detail_play_manually),
                        enabled = !isUnavailable,
                        onAction = { posterClick() }
                    )
                )
            )
            .width(260.dp)
            .height(170.dp)
            .padding(end = 10.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            if (hidesSpoiler) {
                // The guarantee, on every API level, that no frame of an
                // unwatched episode is legible - blurred artwork above it
                // notwithstanding, since the blur is a platform no-op below
                // API 31.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(KBVoid.copy(alpha = 0.94f))
                )
                Surface(
                    shape = KBShapePill,
                    colors = SurfaceDefaults.colors(
                        containerColor = KBVoid.copy(alpha = 0.85f)
                    ),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(
                            horizontal = 5.dp,
                            vertical = 1.dp
                        )
                    ) {
                        Text(
                            text = SpoilerFree.HIDDEN_STILL_LABEL,
                            style = MaterialTheme.typography.labelSmall,
                            color = KBTextLo
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(episodeScrimBrush)
            )

            if (isUnavailable) {
                Surface(
                    shape =
                        KBShapePill,
                    colors =
                        SurfaceDefaults.colors(
                            containerColor =
                                KBTextLo.copy(
                                    alpha = 0.35f
                                )
                        ),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(
                            horizontal = 5.dp,
                            vertical = 1.dp
                        )
                    ) {
                        Text(
                            text =
                                stringResource(R.string.episode_unavailable),
                            style =
                                MaterialTheme.typography.labelSmall,
                            color = KBTextHi
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalArrangement =
                    Arrangement.SpaceBetween
            ) {
                Column {
                    Row(
                        verticalAlignment =
                            Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(
                            bottom = 4.dp
                        )
                    ) {
                        Surface(
                            shape =
                                KBShapePill,
                            colors =
                                SurfaceDefaults.colors(
                                    containerColor =
                                        KBVoid.copy(
                                            alpha = 0.75f
                                        )
                                )
                        ) {
                            Box(
                                modifier = Modifier.padding(
                                    horizontal = 5.dp,
                                    vertical = 1.dp
                                )
                            ) {
                                Text(
                                    text =
                                        stringResource(R.string.detail_episode_1_value, ep.shownEpisode(listedSeason)),
                                    style =
                                        MaterialTheme.typography.labelSmall,
                                    color = KBTextHi
                                )
                            }
                        }
                    }

                    (if (hidesSpoiler) listedTitle else ep.name)?.let { episodeName ->
                        Text(
                            text = episodeName,
                            color = KBTextHi,
                            style =
                                MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow =
                                TextOverflow.Ellipsis
                        )
                    }
                    // F9 (spec 2026-12-14): TVDB's finale marker, only where
                    // TVDB flags the episode and TMDB did not.
                    if (!hidesSpoiler) {
                        ep.finaleMarker?.takeIf { it.isNotBlank() }?.let { marker ->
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
                }

                (if (hidesSpoiler) {
                    SpoilerFree.HIDDEN_SYNOPSIS
                } else {
                    ep.overview?.takeIf { it.isNotBlank() }
                })
                    ?.let { overviewText ->
                        Text(
                            text = overviewText,
                            color = KBTextLo,
                            style =
                                MaterialTheme.typography.bodySmall,
                            maxLines = Int.MAX_VALUE,
                            overflow =
                                TextOverflow.Ellipsis,
                            modifier = Modifier.padding(
                                vertical = 3.dp
                            )
                        )
                    }

                Box(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ep.runtimeMinutes?.let {
                        runtime ->
                        // In-progress episodes show time-left instead of
                        // total runtime, matching the Home continue-watching
                        // card's "42m left" / "1h 12m left" formatting.
                        val runtimeLabel =
                            if (progressFraction > 0f && progressFraction < 1f) {
                                val remaining =
                                    (runtime * (1f - progressFraction))
                                        .toInt()
                                        .coerceAtLeast(1)
                                "${formatRuntimeMinutes(remaining)} left"
                            } else {
                                formatRuntimeMinutes(runtime)
                            }
                        Text(
                            text = runtimeLabel,
                            color = KBTextLo,
                            style =
                                MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow =
                                TextOverflow.Ellipsis,
                            // The three items on this row are absolutely
                            // aligned in one fixed 260dp box, so nothing kept
                            // a long "🕒 1h 12m left" from reaching the
                            // centred rating (spec audit 2026-11-18, Detail
                            // L1). Each side now owns at most a third of the
                            // card and ellipsises inside it; the rating's slot
                            // in the middle stays clear.
                            modifier = Modifier
                                .align(
                                    Alignment.CenterStart
                                )
                                .fillMaxWidth(EPISODE_CARD_SIDE_FRACTION)
                        )
                    }

                    // No score on an UNAVAILABLE card. A future episode's
                    // TMDB vote average is computed from a handful of early
                    // votes, so it lands on flat junk (a 2.0 is common) and
                    // reads as a real rating next to the badge saying the
                    // episode is not out yet.
                    //
                    // One plate, and the shared rule picks it: MAL on an anime
                    // episode, TMDB's where it has one, the fallback fetch's
                    // (SeriesGraph, then OMDb) where TMDB left it blank
                    // (2026-12-06). MAL used to sit in the header beside the
                    // episode badge as a second plate, which made an anime card
                    // carry two scores for an episode that has one.
                    val score =
                        if (isUnavailable) {
                            null
                        } else {
                            episodeScorePlate(
                                tmdbVote = ep.voteAverage,
                                imdbFallback = imdbRating,
                                malScore = malRating
                            )
                        }

                    if (
                        score != null
                    ) {
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(6.dp),
                            verticalAlignment =
                                Alignment.CenterVertically,
                            modifier = Modifier.align(
                                Alignment.Center
                            )
                        ) {
                            Surface(
                                shape =
                                    KBShapePill,
                                // The plate names the source the number actually
                                // came from (spec audit 2026-11-18, Detail H1:
                                // a TMDB number must never wear IMDb's yellow).
                                // Each plate wears the source it names: TMDB's
                                // cyan, IMDb's yellow, MyAnimeList's own tint.
                                colors =
                                    SurfaceDefaults.colors(
                                        containerColor =
                                            when (score.source) {
                                                EpisodeScoreSource.MAL -> MyAnimeListTint
                                                EpisodeScoreSource.TMDB -> TmdbTint
                                                EpisodeScoreSource.IMDB -> KBImdbTint
                                            }
                                    )
                            ) {
                                Box(
                                    modifier =
                                        Modifier.padding(
                                            horizontal = 3.dp,
                                            vertical = 1.dp
                                        )
                                ) {
                                    Text(
                                        text = score.label,
                                        color =
                                            Color.Black,
                                        style =
                                            MaterialTheme.typography.labelSmall
                                    )
                                }
                            }

                            Text(
                                text =
                                    stringResource(R.string.detail_1_1f, score.value),
                                color = KBTextHi,
                                style =
                                    MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    ep.airDate
                        ?.takeIf { it.isNotBlank() }
                        ?.let { airDate ->
                            val airDateLabel = remember(airDate) {
                                formatEpisodeAirDate(airDate)
                            }
                            Text(
                                text = airDateLabel,
                                color = KBTextLo,
                                style =
                                    MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow =
                                    TextOverflow.Ellipsis,
                                textAlign = TextAlign.End,
                                // The same third, for the same reason (Detail
                                // L1): an airdate is short, but the guarantee
                                // is what keeps the middle clear.
                                modifier = Modifier
                                    .align(
                                        Alignment.CenterEnd
                                    )
                                    .fillMaxWidth(EPISODE_CARD_SIDE_FRACTION)
                            )
                        }
                }

                if (progressFraction > 0f) {
                    KBProgressBar(progress = progressFraction)
                }
            }
        }
    }
}

@Composable
private fun GenreChip(
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var chipFocused by remember { mutableStateOf(false) }
    val chipDescription = stringResource(R.string.detail_browse_genre_1_value, name)
    Surface(
        onClick = onClick,
        modifier = modifier
            .onFocusChanged { chipFocused = it.isFocused || it.hasFocus }
            .semantics { contentDescription = chipDescription },
        shape = ClickableSurfaceDefaults.shape(
            shape = KBShapePill
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = KBPillSurface,
            contentColor = KBTextHi,
            focusedContainerColor =
                KBSurfaceRaised,
            focusedContentColor = KBAccentText,
            pressedContainerColor =
                KBSurfaceRaised,
            pressedContentColor = KBAccentText
        ),
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusChip,
            pressedScale = KBFocusPressed
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, KBHairline),
                shape = KBShapePill
            ),
            focusedBorder = Border(
                border = KBFocusBorder,
                shape = KBShapePill
            )
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = chipFocused,
                elevation = KBFocusGlowSmall,
                color = KBAccentText
            )
        )
    ) {
        Text(
            name,
            style =
                MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = 14.dp,
                vertical = 6.dp
            )
        )
    }
}

@Composable
private fun GenreChipUnresolved(
    name: String
) {
    val chipDescription = stringResource(R.string.detail_genre_1_value, name)
    Surface(
        shape = KBShapePill,
        colors = SurfaceDefaults.colors(
            containerColor = KBPillSurface,
            contentColor = KBTextHi.copy(alpha = 0.85f)
        ),
        border = Border(
            border = BorderStroke(1.dp, KBHairline),
            shape = KBShapePill
        ),
        modifier = Modifier
            .padding(end = 8.dp)
            .semantics { contentDescription = chipDescription }
    ) {
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = 14.dp,
                vertical = 6.dp
            )
        )
    }
}

@Composable
private fun KeywordChip(
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var chipFocused by remember { mutableStateOf(false) }
    val chipDescription = stringResource(R.string.detail_browse_keyword_1_value, name)
    Surface(
        onClick = onClick,
        modifier = modifier
            .onFocusChanged { chipFocused = it.isFocused || it.hasFocus }
            .semantics { contentDescription = chipDescription },
        shape = ClickableSurfaceDefaults.shape(
            shape = KBShapePill
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = KBPillSurface,
            contentColor = KBTextHi.copy(alpha = 0.85f),
            focusedContainerColor =
                KBSurfaceRaised,
            focusedContentColor = KBAccentText,
            pressedContainerColor =
                KBSurfaceRaised,
            pressedContentColor = KBAccentText
        ),
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusChip,
            pressedScale = KBFocusPressed
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, KBHairline),
                shape = KBShapePill
            ),
            focusedBorder = Border(
                border = KBFocusBorder,
                shape = KBShapePill
            )
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = chipFocused,
                elevation = KBFocusGlowSmall,
                color = KBAccentText
            )
        )
    ) {
        Text(
            stringResource(R.string.detail_hash_name, name),
            // A chip label, like the genre chip beside it.
            style =
                MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = 11.dp,
                vertical = 5.dp
            )
        )
    }
}

@Composable
private fun EpisodesStatusMessage(
    icon: String,
    message: String,
    // A failed load is the one state in this list that has somewhere to go,
    // and it is the only caller that passes one: KBStatusMessage's RETRY is
    // the affordance the title-load error on this same screen already uses,
    // and without it a dead season load was a page you had to back out of.
    // Loading / unreleased / empty are not faults, so they offer nothing.
    onRetry: (() -> Unit)? = null
) {
    // The app's one status card, inline in the episodes list. The old
    // hand-rolled chip row was the last browse-style status outside
    // KBStatusMessage; its "⏳" glyph is now the shared loading flag.
    KBStatusMessage(
        loading = icon == KB_STATUS_ICON_WAITING,
        icon = icon,
        message = message,
        onRetry = onRetry,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
    )
}

/**
 * Shared poster tile used by both the collection row and
 * recommendations row.
 */
@Composable
private fun PosterGridCard(
    posterPath: String?,
    contentDescription: String,
    isWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isPartiallyWatched: Boolean = false,
    captionYear: String? = null,
    captionRating: Double? = null,
    // Why the recommendation blend put this title here ("Directed by ...",
    // "Similar theme: heist"). Only More Like This carries one - the collection
    // rail's entries are here because the title is in the same saga, which the
    // rail itself already says.
    captionReason: String? = null,
    // Raw id + type for the shared landscape-art resolver, so a recommendation
    // or collection part (which carries only a poster path) still draws a real
    // backdrop with a corner clearlogo when landscape mode is on.
    artId: String? = null,
    artType: String? = null
) {
    // The Column must be pinned to the poster width: a LazyRow measures
    // children with unbounded width, so an unconstrained caption would let
    // single-line titles run wide and overlap the next tile.

    // The whole tile — poster plus caption — owns the focus state, so the
    // caption can marquee while the tile it belongs to is focused.
    var focused by remember { mutableStateOf(false) }
    // Follow the app-wide Settings poster size so these rails match every
    // other poster surface.
    val posterSize = rememberPosterSize()
    val menuActions = rememberPosterCardMenuActions(
        libraryTarget = LibraryAddTarget(
            mediaType = artType ?: "movie",
            imdbId = null,
            tmdbId = artId?.toIntOrNull(),
            title = contentDescription,
            year = captionYear?.toIntOrNull(),
            posterUrl = posterPath?.let { TmdbRepository.POSTER_BASE + it }
        ),
        hideTarget = hideTarget(
            contentDescription,
            artType ?: "movie",
            posterPath?.let { TmdbRepository.POSTER_BASE + it },
            listOf(artId),
            year = captionYear?.toIntOrNull()
        ),
        watched = isWatched,
        partiallyWatched = isPartiallyWatched,
        hasReminder = artType == "series",
        onClick = onClick
    )
    // Landscape tiles are wider than the poster they replace, so the tile's own
    // container follows the shape the card is about to draw.
    val tileWidth = rememberPosterTileWidth(posterSize.width)

    Column(
        modifier = Modifier
            .width(tileWidth)
            .onFocusChanged { focused = it.hasFocus }
    ) {
        GlobalPosterCard(
            posterUrl = remember(posterPath) {
                posterPath?.let {
                    TmdbRepository.POSTER_BASE + it
                }
            },
            contentDescription = contentDescription,
            isWatched = isWatched,
            isPartiallyWatched = isPartiallyWatched,
            onClick = onClick,
            onLongClick = onLongClick,
            semanticsActions = menuActions,
            posterWidth = posterSize.width,
            posterHeight = posterSize.height,
            artId = artId,
            artType = artType,
            modifier = modifier
        )

        PosterCaptions(
            title = contentDescription,
            year = captionYear,
            rating = captionRating,
            focused = focused,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 5.dp)
        )

        // The reason line, under the caption it belongs to and in the accent so
        // it reads as the app talking rather than as another fact about the
        // title. One line, ellipsised, never a second row of layout.
        captionReason?.takeIf { it.isNotBlank() }?.let { reason ->
            Text(
                text = reason,
                style = MaterialTheme.typography.labelSmall,
                color = KBAccentText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
            )
        }
    }
}

/**
 * Snap the detail list back to its top when focus returns to the header
 * region (title/logo, Play/Trailer row) above the LazyColumn. The overview
 * is the list's first, non-focusable item: walking focus back up used to
 * keep the old scroll offset, leaving the overview permanently scrolled out
 * of view. Composable so it can read `detailListState` composition-locally.
 *
 * The snap is the one thing on this page that moves the list on its own, so
 * it is spent only on the focus it was written for: the viewer WALKING UP to
 * the header. It used to fire on any focus the header reported, and the field
 * report (0.9.36) is what that costs - long-press an episode card, mark it
 * watched, and the page scrolled up to the PLAY button while the hand-back put
 * the focus back on the card: the overlay's focused node leaves the tree in
 * the same recomposition that records the hand-back, the header is the row the
 * framework picks while the ask is still a frame away, and this modifier turned
 * that one transient frame into a full `animateScrollToItem(0)` - which then
 * kept animating after the focus was already back on the card. Two gates:
 *
 *  - [canSnap] is false while a hand-back is pending, and a pending hand-back
 *    means focus is being delivered to a recorded surface (the card that raised
 *    the menu) rather than being left here by the viewer;
 *  - the snap waits a frame and re-reads the header's focus, so a focus that
 *    lands and leaves again within that frame can never move the page. A snap
 *    that already started is cancelled the moment the header loses focus, and
 *    the check is repeated on the way in for a focus the gate could not predict.
 */
@Composable
private fun Modifier.scrollToTopOnFocus(
    listState: LazyListState,
    scope: kotlinx.coroutines.CoroutineScope,
    canSnap: () -> Boolean
): Modifier {
    var headerFocused by remember { mutableStateOf(false) }
    var snapJob by remember { mutableStateOf<Job?>(null) }
    return this.onFocusChanged { state ->
        headerFocused = state.hasFocus
        if (!state.hasFocus) {
            // Whatever was travelling belongs to the focus that just left the
            // header: let it stop here rather than settle the page somewhere
            // nobody asked for.
            snapJob?.cancel()
            return@onFocusChanged
        }
        val scrolled =
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > 0
        if (!scrolled || snapJob?.isActive == true) return@onFocusChanged
        snapJob =
            scope.launch {
                awaitFrame()
                // A transient focus has been replaced by now (the hand-back asks
                // one frame after the dismissal), so this is the viewer's own
                // arrival at the header and only it may move the list.
                if (!headerFocused || !canSnap()) return@launch
                listState.animateScrollToItem(0)
            }
    }
}

/**
 * One review tile. [modifier] is where the rail hangs its focus requester and
 * the page's vertical key handler (see DetailScreen's review rail), so the
 * card is reachable by D-pad like every other row.
 */
@Composable
private fun ReviewCard(
    review: TmdbReview,
    onClick: (TmdbReview) -> Unit,
    previewGated: Boolean = false,
    onReveal: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    KBCard(
        onClick = {
            if (previewGated) onReveal() else onClick(review)
        },
        modifier = modifier
            .width(240.dp)
            .padding(end = 10.dp)
    ) {
        Column(
            modifier = Modifier.padding(11.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = review.author,
                    style =
                        MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                review.authorDetails?.rating?.let { rating ->
                    Text(
                        text = stringResource(R.string.detail_star_rating, rating),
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
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            reviewForeignLanguageLabel(review)?.let { languageLabel ->
                Text(
                    text = stringResource(R.string.reviews_language_foreign, languageLabel),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            // D4/D3: spoiler-flagged reviews and spoiler-free profiles never
            // leak preview text; each card is an explicit reveal stop.
            if (previewGated || review.spoiler) {
                Text(
                    text = if (previewGated) {
                        stringResource(R.string.reviews_spoiler_free_reveal)
                    } else {
                        stringResource(R.string.detail_spoiler_click_to_reveal)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    modifier = Modifier.padding(top = 6.dp)
                )
            } else {
                Text(
                    text = cleanReviewText(review.content),
                    color = KBTextLo,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(
                        top = 6.dp
                    )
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
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

/** D1: focusable rail control (sort / retry / load-more) for the TV rail. */
@Composable
private fun ReviewRailControl(
    text: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onDown: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .onPreviewKeyEvent { event ->
                if (
                    onDown != null &&
                    event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionDown
                ) {
                    onDown()
                    true
                } else {
                    false
                }
            }
            .clip(KBShapePill)
            .background(if (selected) KBSurfaceRaised else KBSurface)
            .border(
                1.dp,
                if (selected || focused) KBAccent else KBHairline,
                KBShapePill
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            color = if (selected) KBAccentText else KBTextHi,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun ReviewOverlay(
    review: TmdbReview,
    onDismiss: () -> Unit
) {
    val scrollFocusRequester =
        remember { FocusRequester() }
    val revealFocusRequester = remember(review.id) { FocusRequester() }
    var revealFocused by remember(review.id) { mutableStateOf(false) }

    // D3: scroll position is remembered per review, so revealing keeps it.
    val scrollState = remember(review.id) { ScrollState(0) }
    val scope = rememberCoroutineScope()
    var spoilerRevealed by remember(review.id) { mutableStateOf(false) }

    LaunchedEffect(review.id, spoilerRevealed) {
        if (review.spoiler && !spoilerRevealed) {
            revealFocusRequester.requestFocus()
        } else {
            scrollFocusRequester.requestFocus()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                KBVoid.copy(alpha = 0.88f)
            )
            .onKeyEvent { keyEvent ->
                if (
                    keyEvent.type !=
                        KeyEventType.KeyDown
                ) {
                    return@onKeyEvent false
                }

                when (keyEvent.key) {
                    Key.Back,
                    Key.Escape -> {
                        onDismiss()
                        true
                    }

                    Key.DirectionDown -> {
                        scope.launch {
                            scrollState.scrollTo(
                                scrollState.value + 220
                            )
                        }
                        true
                    }

                    Key.DirectionUp -> {
                        scope.launch {
                            scrollState.scrollTo(
                                (
                                    scrollState.value - 220
                                ).coerceAtLeast(0)
                            )
                        }
                        true
                    }

                    else -> false
                }
            }
    ) {
        Box(
            modifier = Modifier
                .padding(
                    horizontal = 64.dp,
                    vertical = 40.dp
                )
                .fillMaxWidth()
                .fillMaxHeight()
                .kbDialogPlate(KBShapeDialog)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement =
                        Arrangement.SpaceBetween,
                    verticalAlignment =
                        Alignment.CenterVertically
                ) {
                    Column(
                        modifier =
                            Modifier.weight(1f)
                    ) {
                        Text(
                            text = review.author,
                            style =
                                MaterialTheme.typography.headlineMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 540.dp)
                        )

                        review.authorDetails?.rating?.let {
                            rating ->
                            Text(
                                text = com.kennyb1201.kbstream.ui.components.formatMetaRating(rating.toDouble())
                                    ?: String.format(
                                        com.kennyb1201.kbstream.data.settings.AppLanguage.currentDisplayLocale(),
                                        "%.1f",
                                        rating
                                    ),
                                color = KBAccentText,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .kbPillPanel(KBShapePill)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }

                        formatDisplayDate(
                            review.createdAt?.substringBefore("T")
                        )
                            ?.let { createdAt ->
                                Text(
                                    text = createdAt,
                                    color = KBTextLo,
                                    style =
                                        MaterialTheme.typography.bodySmall,
                                    modifier =
                                        Modifier.padding(
                                            top = 4.dp
                                        )
                                )
                            }
                    }
                }

                // D3: the reveal control is a named focus stop BEFORE the
                // scroll body, so TV remote and TalkBack can reach it; the
                // scroll Box no longer eats the first focus.
                if (review.spoiler && !spoilerRevealed) {
                    Box(
                        modifier = Modifier
                            .padding(top = 20.dp)
                            .fillMaxWidth()
                            .clip(KBShapeCard)
                            .background(KBSurface)
                            .border(
                                if (revealFocused) 2.dp else 1.dp,
                                if (revealFocused) KBAccent else KBAccent.copy(alpha = 0.45f),
                                KBShapeCard
                            )
                            .onFocusChanged { revealFocused = it.isFocused }
                            .focusRequester(revealFocusRequester)
                            .clickable { spoilerRevealed = true }
                            .padding(horizontal = 18.dp, vertical = 22.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.detail_this_review_contains_spoilers_click_to_reveal),
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(top = 20.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(scrollFocusRequester)
                                .focusable()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(scrollState)
                            ) {
                                Text(
                                    text = cleanReviewText(review.content),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(bottom = 32.dp)
                                )
                            }
                        }
                        // D3: scrollbar paint on the overlay's scroll body.
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(4.dp)
                                .background(KBHairline)
                        ) {
                            val maxScroll = scrollState.maxValue
                            if (maxScroll > 0) {
                                val fraction = (scrollState.value.toFloat() / maxScroll)
                                    .coerceIn(0f, 1f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(fraction.coerceAtLeast(0.08f))
                                        .background(KBAccent)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Parses an ISO-8601 date string (e.g. TMDB's "yyyy-MM-dd")
 * and formats it as "MM/dd/yyyy".
 */
internal fun formatDisplayDate(
    raw: String?
): String? {
    val trimmed = raw?.trim()

    if (trimmed.isNullOrBlank()) {
        return null
    }

    return runCatching {
        LocalDate.parse(trimmed)
            .format(DateFormats.DISPLAY_DATE)
    }.getOrDefault(trimmed)
}

/**
 * An episode's air date as the cards print it.
 *
 * Internal rather than private because the phone's episode rail draws the same
 * line: the two surfaces must format one date the same way, and the TV page is
 * where every episode-card rule lives (see [DetailSeasonEpisodes.episodeAirDate]).
 */
internal fun formatEpisodeAirDate(
    raw: String
): String =
    DetailSeasonEpisodes.episodeAirDate(raw)
        ?.format(DateFormats.DISPLAY_DATE)
        ?: formatDisplayDate(raw)
        ?: raw

/**
 * True only when the episode has an announced air date that's still
 * in the future. A missing/unparseable air date is NOT treated as
 * unavailable -- TMDB just doesn't always have one for already-aired
 * episodes, and we don't want to mislabel those.
 *
 * [today] is injectable so the boundary can be checked without a clock; the
 * episode cards take the default.
 */
internal fun isEpisodeUnavailable(
    airDate: String?,
    today: LocalDate = LocalDate.now()
): Boolean {
    val date = DetailSeasonEpisodes.episodeAirDate(airDate) ?: return false
    return date.isAfter(today)
}

/**
 * How many of a season listing have actually aired - the total behind every
 * "X of Y aired episodes watched" line and every per-season episode total a
 * history row stores.
 *
 * The loaded season lists unaired episodes on purpose (their cards are drawn
 * greyed rather than dropped, see [isEpisodeUnavailable]), so the list's own
 * size is not the aired count. Counting the whole list is what made a show with
 * two scheduled episodes left read "14 of 16 aired episodes watched" instead of
 * "14 of 14" - and, because the same number is what a resume row stores as its
 * season total, what kept such a show looking unfinished in Continue Watching
 * once every aired episode had been watched.
 *
 * [airDatesTrusted] is false for a season whose dates are contradicted
 * elsewhere (see `seasonsWithStaleDates`): a future date there means the ROW is
 * stale rather than the episode unaired, so the list is left alone instead of
 * guessed at - the same rule the season mark/unmark path applies. The rule is
 * one-sided on purpose: an episode is only ever removed from the total when a
 * date proves it has not aired, so a missing or unparseable date keeps its
 * episode counted ([isEpisodeUnavailable] returns false for both).
 *
 * [today] is injectable so the boundary can be checked without a clock; every
 * caller in the app takes the default.
 */
internal fun airedEpisodeCount(
    episodes: List<ResolvedEpisode>,
    airDatesTrusted: Boolean = true,
    today: LocalDate = LocalDate.now()
): Int =
    if (airDatesTrusted) {
        episodes.count { episode -> !isEpisodeUnavailable(episode.airDate, today) }
    } else {
        episodes.size
    }

/**
 * `$12,000,000` - the TV meta line's money format, shared with the phone's
 * facts block so the two pages cannot word a budget two ways.
 */
/**
 * One currency formatter per thread.
 *
 * `formatUsd` sits in the facts block, so a Detail recomposition called it
 * twice and each call constructed a fresh `NumberFormat`. The formatter is
 * mutable and not thread-safe, hence the thread-local rather than a shared
 * top-level value.
 */
private val UsdFormat: ThreadLocal<NumberFormat> =
    ThreadLocal.withInitial { NumberFormat.getCurrencyInstance(Locale.US) }

internal fun formatUsd(
    amount: Long
): String = UsdFormat.get().format(amount)

/**
 * The Media row's tab strip: the row's pages as a row of pills, the active
 * one tinted.
 *
 * ONE focus node rather than one per tab, and that is the whole design: the tab
 * a viewer is on is the strip's own selection, walked by LEFT/RIGHT (see
 * mediaStripFocus), not a focus position. Two focusable tabs would put the two
 * pages on opposite ends of a D-pad press the default search resolves
 * geometrically, which is the same geometric guess the page's chip rails had to
 * stop making; with one node there is nothing sideways to guess about.
 *
 * Focus is spoken by a FILLED BAR, and that is deliberate: the cards one press
 * below carry the app's ring-and-glow, so an outlined pill sitting directly
 * above an outlined card read as the same kind of thing at TV distance, and the
 * viewer could not tell whether the D-pad was on the row's selector or on its
 * content. A filled bar is a selector; a ring is content (see KBCard). The
 * selected page goes solid accent inside the bar so it stays legible on the
 * wash, and the labels are otherwise unchanged - focus is never spoken by the
 * text alone.
 */
@Composable
private fun MediaTabStrip(
    tabs: List<MediaTab>,
    activeIndex: Int,
    focusRequester: FocusRequester,
    onKey: (KeyEvent) -> Boolean,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    // One focus node, restyled to the app's pill vocabulary (W2): pill-surface
    // bar with a hairline, selected wash + border, and a 2dp focus ring drawn
    // as an overlay so layout never changes.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(KBShapePill)
            .background(if (isFocused) KBSelectedFill else KBPillSurface)
            .border(1.dp, KBHairline, KBShapePill)
            .border(2.dp, if (isFocused) KBAccent else Color.Transparent, KBShapePill)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.hasFocus }
            .onPreviewKeyEvent(onKey)
            .focusable()
    ) {
        tabs.forEachIndexed { index, tab ->
            val active = index == activeIndex
            Box(
                modifier = Modifier
                    .clip(KBShapePill)
                    .background(
                        when {
                            active -> KBSelectedFill
                            else -> Color.Transparent
                        }
                    )
                    .border(
                        1.dp,
                        if (active) KBSelectedBorder else Color.Transparent,
                        KBShapePill
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = tab.label.uppercase(Locale.US),
                    color = if (active) KBAccentText else KBTextLo,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * One card of the Media row: a still with the video's type badged over its
 * top-left corner, or - on the Posters page - 2:3 portrait artwork.
 *
 * The badge is what tells a trailer from the teaser and the clips beside it -
 * TMDB files a title's videos as a flat list, and on a rail of near-identical
 * stills the type is the only thing distinguishing one card from the next.
 *
 * [portrait] is [MediaCardItem.portrait]: a poster is 2:3, so it is drawn at the
 * viewer's own poster size (Settings → Display, the same width every poster
 * surface in the app uses) instead of a 16:9 crop through the middle of it.
 */
@Composable
internal fun mediaOverrideMenuActions(
    context: Context,
    card: MediaCardItem,
    tab: MediaTab?,
    menuType: String,
    hasOverride: Boolean,
    overrideTmdbId: Int?,
    onDone: () -> Unit
): List<PosterContextAction> = DetailMediaRow
    .overrideRows(
        tab = tab,
        hasOverride = hasOverride,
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
                if (row.isEnabled && overrideTmdbId != null) {
                    val surface = row.screen
                    if (surface == null) {
                        ImageOverrides.reset(context, overrideTmdbId, menuType)
                    } else if (card.remoteUrl != null) {
                        ImageOverrides.choose(
                            context = context,
                            tmdbId = overrideTmdbId,
                            type = menuType,
                            screen = surface,
                            imagePath = "",
                            source = ImageOverrides.SOURCE_FANART,
                            remoteUrl = card.remoteUrl
                        )
                    } else if (path != null) {
                        ImageOverrides.choose(
                            context = context,
                            tmdbId = overrideTmdbId,
                            type = menuType,
                            screen = surface,
                            imagePath = path
                        )
                    }
                }
                onDone()
            }
        )
    }

private fun studioChipMenuActions(
    context: Context,
    target: StudioChipMenuTarget,
    onDone: () -> Unit
): List<PosterContextAction> {
    val railTitle = com.kennyb1201.kbstream.data.kb
        .browseShortcutRail(target.categoryKey)
        ?.title
        ?: "Browse"
    return listOf(
        PosterContextAction(
            label = context.getString(
                if (target.onHome) R.string.library_remove_from_home else R.string.search_add_to_home
            ),
            description = if (target.onHome) {
                context.getString(R.string.search_take_chip_off_rail_home, railTitle)
            } else {
                context.getString(R.string.search_keep_chip_on_home_rail, railTitle)
            },
            isDestructive = target.onHome
        ) {
            if (target.onHome) {
                BrowseHomeShortcuts.remove(
                    context,
                    target.categoryKey,
                    target.id,
                    target.name
                )
            } else {
                BrowseHomeShortcuts.add(
                    context,
                    BrowseHomeShortcut(
                        categoryKey = target.categoryKey,
                        id = target.id,
                        name = target.name
                    )
                )
            }
            onDone()
        }
    )
}

@Composable
private fun MediaThumbCard(
    imageUrl: String?,
    badge: String?,
    contentDescription: String,
    onClick: () -> Unit,
    portrait: Boolean = false,
    /**
     * A video card the trailer player cannot open (see
     * [MediaCardItem.playable]): the card is drawn with an UNAVAILABLE mark so
     * the press is answered BEFORE it is made, and the press itself resolves
     * nothing.
     */
    unplayable: Boolean = false,
    /**
     * A card whose face has to say WHAT it is, because its picture cannot: every
     * Themes card draws the title's backdrop, so without a caption the page is a
     * row of identical stills under OP1/OP2 badges. Null on every other page,
     * whose images are the thing being chosen.
     */
    caption: String? = null,
    /** The line under [caption] - a theme's artist and episode range. */
    subtitle: String? = null,
    /** Transparent art gets a neutral mid-grey backing (never checkerboard/theme). */
    transparent: Boolean = false,
    /** Letterbox art (banners) or fit-contained art (cutouts/discs). */
    fitContained: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    semanticsActions: List<KBCustomAction> = emptyList()
) {
    val posterSize = rememberPosterSize()
    val tileWidth = if (portrait) posterSize.width else 240.dp
    val tileHeight = if (portrait) posterSize.height else 135.dp
    val captionScrimBrush = remember {
        Brush.verticalGradient(listOf(Color.Transparent, KBVoid.copy(alpha = 0.92f)))
    }

    KBCard(
        onClick = onClick,
        // The image menu on a backdrop or a poster (see the row's long press).
        onLongClick = onLongClick,
        // A 16:9 tile has no room to grow inside a rail of them without shoving
        // its neighbours - the same call the cast rail makes - so focus is
        // spoken by the ring and the glow here rather than by the lift (see
        // KBCard).
        focusedScale = KBFocusNone,
        shape = posterEdgeShape(),
        modifier = modifier.width(tileWidth).kbCustomActions(semanticsActions)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(tileHeight)
                // Neutral mid-grey for transparent PNGs: a checkerboard reads
                // as a broken image on TV, while a theme background makes white
                // art vanish on light themes and black art vanish on AMOLED.
                .background(if (transparent) KBLogoPlate else KBSurface)
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    // No ImageRequest and no crossfade: this rail paints a row
                    // of stills at once, so it takes the loader's no-fade
                    // default (see MainApplication.newImageLoader).
                    model = imageUrl,
                    contentDescription = contentDescription,
                    contentScale = if (fitContained) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = contentDescription,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            badge?.takeIf { it.isNotBlank() }?.let { label ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(KBShapePill)
                        .background(KBVoid.copy(alpha = 0.78f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = label,
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            // The caption a Themes card needs (see the parameter): the song on a
            // scrim, the artist and range under it. Scrim rather than a plain
            // Text because the backdrop behind it is arbitrary art.
            caption?.takeIf { it.isNotBlank() }?.let { line ->
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(captionScrimBrush)
                        .padding(start = 10.dp, end = 10.dp, top = 18.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = line,
                        color = KBTextHi,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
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

            // The other corner, and the other kind of fact: the type badge
            // names WHAT the video is, this one says it cannot be opened. Its
            // own chip rather than a change to the badge, because a teaser is
            // still a teaser - and it is the whole answer to "the press does
            // nothing", which is what a trailer the player cannot speak used to
            // be (see MediaCardItem.playable). Danger-tinted so it reads as the
            // exception at TV distance, not as another label.
            if (unplayable) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(KBShapePill)
                        .background(KBDanger.copy(alpha = 0.22f))
                        .border(1.dp, KBDanger.copy(alpha = 0.65f), KBShapePill)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = stringResource(R.string.episode_unavailable),
                        color = KBDangerHi,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * The page's tab strip: one pill per tab that has content, pinned under the
 * genre chips and above the list.
 *
 * It is the page's third vertical stop and the only route into the content, so
 * it owns its presses:
 *
 *  - LEFT/RIGHT switch tabs, and are CLAMPED at the ends (see
 *    [DetailTabChain.step]) - the strip is a list the viewer can see, so
 *    wrapping from the last tab to the first would contradict its geometry.
 *  - DOWN enters the selected tab's content, at the row the viewer last had
 *    there ([enterTabContent]).
 *  - UP is the genre chips above it.
 *
 * Composed whether or not the selected tab has data: the strip is the row a
 * press can always land on, which is the direct fix for the reported six-second
 * dead zone while the episodes loaded.
 *
 * Selected is drawn with the accent, not only with the focused ring: a viewer
 * coming BACK from the content (focus on the strip, but on a different pill's
 * neighbour) must still be able to see which tab is open.
 *
 * ONE STRONG RING (spec 2026-11-28, F2). That accent border is the pill's to wear
 * while the strip holds the focus. With the focus down in the tab's content the
 * selected pill steps back to the unselected border (1dp KBTextLo at 0.25) and
 * reads as selected from its raised surface and its accent label instead - the
 * two marks that were always there and never needed the line. Otherwise the
 * open tab's border and the focused episode card's ring were the same accent on
 * the same screen, and the viewer could not tell the live focus from the mark.
 */
@Composable
private fun DetailTabStrip(
    tabs: List<DetailTab>,
    selected: DetailTab,
    requesters: Map<DetailTab, FocusRequester>,
    stripFocused: Boolean,
    onStripFocusChanged: (Boolean) -> Unit,
    onSelect: (DetailTab) -> Unit,
    onStep: (Int) -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // Long localized tab labels scroll instead of clipping or shoving
            // the strip past the screen edge. The padding sits AFTER the
            // scroll so it is inside the clip bounds: the focused pill grows
            // by KBFocusChip and carries a KBFocusGlowSmall glow, and padding
            // outside the scroll clipped that ring flat on the left edge.
            .horizontalScroll(rememberScrollState())
            .padding(
                start = KBScreenEdge,
                end = KBScreenEdge,
                top = KBFocusChipInset,
                bottom = KBFocusChipInset
            )
            // THE strip is one focus group: LEFT/RIGHT are answered by the pills
            // themselves (see below), so the group only keeps the focus
            // traversal from leaving the strip sideways.
            .focusGroup()
            .onFocusChanged { focusState ->
                onStripFocusChanged(focusState.hasFocus)
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tabs.forEach { tab ->
            // KEYED BY TAB (spec 2026-11-21, rule 3). Unkeyed, a pill's node is
            // recreated whenever the list around it changes, and a recreated
            // node cannot keep the focus - which is how eight Down presses in
            // one paste each restarted from the header. The key is the tab, not
            // its index, so the Episodes pill keeps its identity when a viewer
            // steps to Details and back.
            key(tab) {
                DetailTabPill(
                    tab = tab,
                    selected = tab == selected,
                    // F2: the selected border is the strip's to wear only while
                    // the strip has the focus.
                    stripFocused = stripFocused,
                    requester = requesters.getValue(tab),
                    onSelect = onSelect,
                    onStep = onStep,
                    onUp = onUp,
                    onDown = onDown
                )
            }
        }
    }
}

/**
 * One pill of the strip, extracted so the keyed `key(tab)` wrapper above is the
 * only thing that owns the pill's identity.
 *
 * Every press is consumed: LEFT/RIGHT switch tabs and are clamped by the caller,
 * DOWN enters the tab's content ([onDown]), and UP is the row above the strip.
 * The pill never moves focus sideways itself - [onStep] selects the next tab and
 * the screen asks that pill for the focus in the same move, so focus follows the
 * selection rather than the platform's geometric search finding a neighbour.
 */
@Composable
private fun DetailTabPill(
    tab: DetailTab,
    selected: Boolean,
    stripFocused: Boolean,
    requester: FocusRequester,
    onSelect: (DetailTab) -> Unit,
    onStep: (Int) -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit
) {
    // The pill's OWN focus, traced apart from the strip container (spec
    // 2026-11-21 follow-up, Defect 2). The 443 paste has no `GAIN TABS` at all
    // while `focusTabStrip()` reported success, so the next paste has to say
    // whether the pill EVER held the focus or whether the request itself was
    // dropped. Kept per pill, so a focus move between pills is a LOST/GAIN pair.
    var pillHadFocus by remember(tab) { mutableStateOf(false) }
    var pillFocused by remember(tab) { mutableStateOf(false) }
    // A pill recomposes on every focus move along the strip - that IS the strip
    // - so its chrome is remembered rather than rebuilt per step (perf spec
    // 2026-11-22, item 4). The rest border is still the only one that depends
    // on a value, and it now depends on two: the selection AND whether the
    // strip has the focus (spec 2026-11-28, F2 - the accent belongs to the live
    // focus, so a selected pill in a strip the viewer has left wears the
    // unselected line instead); `shape` and `colors` are @Composable defaults
    // calls and stay inline.
    val pillScale = remember {
        ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusChip,
            pressedScale = KBFocusPressed
        )
    }
    val pillBorder = remember(selected, stripFocused, KBAccent) {
        Border(
            border = BorderStroke(
                1.dp,
                if (selected) KBAccent.copy(alpha = 0.7f)
                else KBHairline
            ),
            shape = KBShapePill
        )
    }
    val pillFocusedBorder = remember(KBAccent) {
        Border(
            border = KBFocusBorder,
            shape = KBShapePill
        )
    }
    Surface(
        onClick = { onSelect(tab) },
        shape = ClickableSurfaceDefaults.shape(shape = KBShapePill),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) KBSurfaceRaised else KBPillSurface,
            contentColor = if (selected) KBTextHi else KBTextHi.copy(alpha = 0.85f),
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBAccentText,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBAccentText
        ),
        scale = pillScale,
        border = ClickableSurfaceDefaults.border(
            border = pillBorder,
            focusedBorder = pillFocusedBorder
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = pillFocused,
                elevation = KBFocusGlowSmall,
                color = KBAccentText
            )
        ),
        modifier = Modifier
            .focusRequester(requester)
            .onFocusChanged { state ->
                pillFocused = state.isFocused || state.hasFocus
                if (state.isFocused && !pillHadFocus) {
                    DetailTrace.note("detail pill GAIN ${tab.name}")
                } else if (!state.isFocused && pillHadFocus) {
                    DetailTrace.note("detail pill LOST ${tab.name}")
                }
                pillHadFocus = state.isFocused
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.DirectionLeft -> {
                        onStep(-1)
                        true
                    }
                    Key.DirectionRight -> {
                        onStep(1)
                        true
                    }
                    Key.DirectionDown -> {
                        onDown()
                        true
                    }
                    Key.DirectionUp -> {
                        onUp()
                        true
                    }
                    else -> false
                }
            }
    ) {
        Text(
            text = stringResource(tab.labelRes),
            color = if (selected) KBTextHi else KBTextHi.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

/**
 * A backdrop off the Media row, fullscreen over a scrim.
 *
 * A still has nowhere to go, so the press is answered with the thing itself
 * rather than with a card that does nothing: the whole rail is a viewer asking
 * to look at the title's art, and the card is a 240dp crop of it. Dismissed by
 * Back or by either vertical press, and it holds the focus while it is up, so
 * the D-pad cannot reach the page behind the scrim.
 */
@Composable
private fun BackdropOverlay(
    imageUrl: String,
    onDismiss: () -> Unit,
    transparent: Boolean = false
) {
    val dismissFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        dismissFocusRequester.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Same neutral mid-grey as the transparent Media cards in the
            // fullscreen viewer, so cutouts stay visible on every theme.
            .background(if (transparent) KBLogoPlate else KBVoid.copy(alpha = 0.94f))
            .focusRequester(dismissFocusRequester)
            .onKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) {
                    return@onKeyEvent false
                }

                when (keyEvent.key) {
                    Key.Back,
                    Key.Escape,
                    Key.DirectionDown,
                    Key.DirectionUp -> {
                        onDismiss()
                        true
                    }

                    else -> false
                }
            }
            .focusable()
    ) {
        AsyncImage(
            model = imageUrl,
            contentDescription = stringResource(R.string.detail_backdrop),
            // Fit, not Crop: the point of the press is to see the whole frame,
            // and a crop would answer with the same framing the card already
            // showed, only larger.
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(KBScreenEdge)
        )
    }
}

/**
 * Hold to glide one rail of the Detail page (2026-12-05, the all-screens pass).
 *
 * The page keeps one ordered slot per COLUMN of a rail for its own vertical
 * handoff ([chipColumnRequesters]); this hook reuses those slots as the glide's
 * landing, so a rail that could already hand the D-pad vertically can hand it a
 * glide horizontally without a second registry to keep in step.
 *
 * The landing is [glideLandingIndex]'s - the first card fully inside the viewport
 * - and it is delivered through the verified hand-back (a single ask can miss
 * while the row is still settling, see `rememberFocusHandBack`).
 *
 * The episode rail and the season row do not have column slots (one is filed by
 * season + episode, the other by season number), so their callers pass their own
 * `requesterAt`; nothing here assumes how a rail names its cards.
 */
@Composable
private fun rememberDetailRailGlide(
    state: LazyListState,
    enabled: Boolean,
    onGlideActiveChange: (Boolean) -> Unit,
    requesterAt: (Int) -> FocusRequester?
): Modifier {
    val handFocusBack = rememberFocusHandBack()
    return rememberHoldToGlide(
        state = state,
        axis = GlideAxis.Horizontal,
        enabled = enabled,
        surface = "detail",
        onGlideActiveChange = onGlideActiveChange,
        onLanded = { info ->
            handFocusBack(glideLandingIndex(info)?.let(requesterAt))
        }
    )
}

/**
 * The title page's glide state, in a method of its own (2026-12-05).
 *
 * Not a style choice. `DetailScreen`'s own method is at the size the JVM will
 * compile - the 12:44 run failed with `Method too large:
 * DetailScreenKt.DetailScreen` when this state block was inline in its body - and
 * a page this large has no room to spend on four `remember`s and two effect
 * lambdas. Everything the rails need is created here, so the body holds a
 * reference and nothing else:
 *
 *  - [enabled] is the switch, read once per entry like every other surface's;
 *  - [onActiveChange] is what a rail's hook calls when it starts and stops
 *    gliding, which is the frame session the paste reads (`frame: detail-glide`).
 *
 * One instance per page is deliberate: two rails cannot glide at once (the press
 * belongs to the rail the focus is in), so one session describes the whole
 * page's gesture.
 */
private class DetailGlide(
    val enabled: Boolean,
    private val active: MutableState<Boolean>
) {
    val onActiveChange: (Boolean) -> Unit = { active.value = it }
}

@Composable
private fun rememberDetailGlide(): DetailGlide {
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled = remember { AppPreferences.getHoldToGlide(context) }
    val active = remember { mutableStateOf(false) }
    LaunchedEffect(active.value) {
        UiFrameTrace.noteGlideActive(active.value, label = "detail-glide")
    }
    DisposableEffect(Unit) {
        onDispose { UiFrameTrace.noteGlideActive(false, label = "detail-glide") }
    }
    return remember(enabled) { DetailGlide(enabled, active) }
}
