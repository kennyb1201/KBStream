package com.kennyb1201.kbstream.ui.components

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.notifications.AirReminderRules
import com.kennyb1201.kbstream.data.notifications.AirReminderStore
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.TrailerPick
import com.kennyb1201.kbstream.ui.detail.DetailTrailerLaunch
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBIconSize
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBFocusNone
import com.kennyb1201.kbstream.ui.theme.KBFocusRow
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPlateSurface
import com.kennyb1201.kbstream.ui.theme.KBSelectedFill
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * Shared "a poster context menu is open" state (Batch A4, 2026-12-18).
 *
 * The menu is modal: while it is up nothing behind the scrim may take a press
 * or focus. The shell's dead-press top-bar summon, Home's top-bar drive and
 * hold-to-glide used to act on background presses during the menu's entry
 * window (before a row held focus and the overlay's own key handler could see
 * the event), which stole focus out of the menu. They read this one gate.
 */
object PosterMenuModal {
    var openCount by mutableIntStateOf(0)
        private set

    val isOpen: Boolean get() = openCount > 0

    internal fun opened() {
        openCount++
    }

    internal fun closed() {
        openCount = (openCount - 1).coerceAtLeast(0)
    }
}

/**
 * Label for the long-press watched toggle on a poster / title tile. On a
 * SERIES the action marks or clears the whole show — every season, on this
 * device and on the connected trackers — so it says so outright instead of
 * the ambiguous "Mark as Watched", which is what someone hunting for a
 * one-shot "mark the entire series" action needs to be able to find.
 */
fun watchedMenuLabel(
    isWatched: Boolean,
    mediaType: String?
): String = PosterMenuText.watchedLabel(isWatched, mediaType)

/** Every media-type spelling the app has to treat as a series. */
fun isSeriesType(mediaType: String?): Boolean =
    mediaType?.trim()?.lowercase() in
        setOf("series", "tv", "show", "anime", "anime.series")

/**
 * Description paired with [watchedMenuLabel]: movies flip one title's watched
 * state, a series flips every season of it on this device and on the
 * connected trackers (Simkl / MDBList).
 */
fun watchedMenuDescription(
    isWatched: Boolean,
    mediaType: String?
): String = PosterMenuText.watchedDescription(isWatched, mediaType)

/** What a press that cannot play anything answers, on every surface. */
private const val NO_TRAILER_TOAST = "No trailer for this title"

/**
 * The scope the trailer row's fetch and resolve run on.
 *
 * Deliberately NOT the screen's `rememberCoroutineScope()`: the action contract
 * is "dismiss the menu first, then run the action", and the call sites dismiss
 * by clearing a `menuTarget` / `menuItem` state that composes this whole block
 * conditionally - so the remembered scope is cancelled in the same frame the
 * press that started the work dismisses it, and the trailer would silently
 * never resolve. This one outlives any screen, which is what a press that hands
 * off to the fullscreen player needs.
 */
private val trailerMenuScope by lazy {
    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

/**
 * The "Play trailer" row for the browse screens' long-press menus.
 *
 * One builder for every surface instead of a copy per screen: the fetch, the
 * pick and the hand-off to the player are the same three steps wherever a title
 * is long-pressed, and five copies would drift (the same reason the watched
 * label and description are built here rather than inline).
 *
 * The tracker ids come from whichever the caller has - the `tt…` id is optional
 * because a menu without one still has a trailer to play, and
 * [DetailTrailerLaunch.play] derives the IMDb id from [tmdbId] + [type] when it
 * has to. The TMDB id is not optional: it is what the videos call is keyed on,
 * so a title the caller cannot name on TMDB answers with the same toast a title
 * with no trailer does, rather than opening Detail the viewer did not ask for.
 *
 * The row is ALWAYS shown. Whether a trailer exists is only knowable from the
 * fetch, and pre-fetching one on every menu open would cost a network call per
 * long-press for a row most presses never take (rejected in the spec, F1).
 */
fun trailerMenuAction(
    context: Context,
    tmdbId: Int?,
    type: String?,
    imdbId: String?,
    /**
     * The title the row was long-pressed on, so the player names the trailer
     * after it instead of showing the bare word "Trailer" (2026-12-07).
     *
     * Required rather than defaulted: a caller that forgot it would silently
     * fall back to that bare word, which is the report this parameter fixes.
     */
    titleName: String?,
    /** The caller's own dismiss: clears its menu state before the fetch runs. */
    onDismissFirst: () -> Unit
): PosterContextAction = PosterContextAction(
    label = context.getString(R.string.app_play_trailer),
    description = context.getString(R.string.app_watch_this_titles_trailer)
) {
    // The contract (see [PosterContextAction]): dismiss, THEN fetch. The menu
    // is already animating out while the videos call is in flight.
    onDismissFirst()
    trailerMenuScope.launch {
        if (tmdbId == null) {
            showPillToast(context, NO_TRAILER_TOAST)
            return@launch
        }
        // Step 1 of three, in the spec's order: fetch the videos, pick the one
        // to play, hand it over. The repository answers an empty list on any
        // failure (offline, TMDB error), so an unreachable lookup takes the same
        // branch as a title with no videos: the toast, no navigation, no retry.
        val videos = TmdbRepository.getInstance(context).videosFor(tmdbId, type)
        val video = TrailerPick.best(videos)
        if (video == null) {
            showPillToast(context, NO_TRAILER_TOAST)
            return@launch
        }
        DetailTrailerLaunch.play(
            context = context,
            scope = this@launch,
            video = video,
            imdbId = imdbId,
            tmdbId = tmdbId,
            type = type,
            titleName = titleName
        )
    }
}

/**
 * One selectable row in a [PosterContextMenu]. The action itself is
 * responsible for dismissing the menu (the caller normally clears its
 * menu state first, then runs the action / restores focus).
 */
data class PosterContextAction(
    val label: String,
    val menuId: PosterMenuActionId? = null,
    val description: String? = null,
    val isDestructive: Boolean = false,
    /**
     * False for the one kind of row that is shown but cannot be pressed.
     *
     * The touch sheet draws it muted with [description] under it, because a
     * disabled row with no words is a bug the viewer has to guess at (the
     * download gate for a protected title is the case this exists for). Every
     * other menu in the app leaves it at the default.
     */
    val isEnabled: Boolean = true,
    val icon: ImageVector? = null,
    val trailing: String? = null,
    val selected: Boolean = false,
    val submenu: Boolean = false,
    val onClick: () -> Unit
)

/**
 * The order a long-press menu's rows are drawn in, by *function* rather than by
 * the order each caller happens to list them in.
 *
 * Every poster menu in the app is built by [PosterContextMenu] from the same
 * pieces - the shared library rows, the derived play rows, and whatever the
 * caller adds - so without a canonical order the sequence drifted: a rail menu
 * read "Add to Library, Open in Grid, Go to Details, …" while the Home
 * continue-watching menu read "Go to Details, Play Manually, …". Sorting by
 * this rank gives every menu the same section order, stable within a section so
 * a caller's own rows keep their relative sequence:
 *
 *  0. Watched - any "Mark …" row, FIRST in every menu that has one
 *  1. Open / navigate - "Go to Details", "Open in Grid", "Add to Home"
 *  2. Playback - "Play Manually", "Play from Beginning", "Resume"
 *  3. Library - "Add to Library" / "In Library ✓", "Add to list…"
 *  4. Taste - "Like this title" / "Liked ✓", "Dislike this title" / "Disliked ✓"
 *  5. Reminders - "Remind me when it airs"
 *  6. Anything else the caller adds
 *  7. Destructive last - "Hide", "Remove"
 *
 * The watched row leads because it is the action a long press is most often
 * opened to do - "this one is watched already" - and it used to sit sixth, past
 * rows that navigate away from the title. It keeps the top of the list, and the
 * first row is where focus lands, so one press of Select does the thing the
 * viewer reached for; destructive rows stay last (below) so nothing that removes
 * content is ever a stray Down press from where the menu opens.
 *
 * Taste sits directly under the library rows because both are the viewer's own
 * verdict on the title (keep it / rate it) rather than something the app does
 * with it, and above the reminder because a reminder is about a future episode
 * while a signal is about the title as it stands. It is ranked by LABEL PREFIX,
 * not by who added the row, so the TV panel and the phone sheet - which build
 * their rows independently - still order them the same way.
 */
internal fun contextMenuSectionRank(action: PosterContextAction): Int =
    action.menuId?.sectionRank ?: if (action.isDestructive) 7 else 6

/**
 * What a long-press menu needs in order to hide the title it was opened on:
 * the id spellings the caller knows for it, plus enough of the artwork to
 * draw the row in Settings → Hidden titles after the title itself is gone
 * from every rail that could have shown it.
 */
data class HideTarget(
    val title: String,
    val mediaType: String?,
    val posterUrl: String?,
    val ids: List<String?>,
    /** The title's year, when the surface has one, so the hidden entry can be
     *  matched by name without catching a different title that shares it. */
    val year: Int? = null
)

/**
 * Builds the hide target for one title, or null when the caller has no id to
 * key it on — a menu for an unidentifiable item simply gets no Hide row
 * instead of one that would hide nothing.
 */
fun hideTarget(
    title: String,
    mediaType: String?,
    posterUrl: String?,
    ids: List<String?>,
    year: Int? = null
): HideTarget? {
    val usable = ids.filterNotNull().mapNotNull { HiddenTitles.normalizeId(it) }
    if (usable.isEmpty()) return null
    return HideTarget(
        title = title.trim(),
        // Batch G6: canonical identity for hiding - "tv" and "series" must
        // record the same key Detail/Home/Library use for the same title.
        mediaType = HiddenTitles.normalizedType(mediaType),
        posterUrl = posterUrl?.takeIf { it.isNotBlank() },
        ids = ids,
        year = year
    )
}

/**
 * The active profile's hidden titles, re-read whenever the store changes, so
 * a screen that hid a title from its own long-press menu drops it on the next
 * frame without any other plumbing.
 */
@Composable
fun rememberHiddenTitleKeys(): Set<String> {
    val context = LocalContext.current
    val version by HiddenTitles.version.collectAsStateWithLifecycle()
    val profileId by
        com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
            .collectAsStateWithLifecycle()
    return remember(version, profileId) { HiddenTitles.keys(context) }
}

/**
 * The active profile's taste signal for one title, re-read whenever the store
 * changes, so a thumb set from a poster menu flips the Detail page's own row
 * without a revisit - and the other way round. Same repaint rule as the
 * library toggle's [LibraryAdds.revision]: state is painted from the store,
 * never from the last press.
 *
 * The painted signal is the local one OR BingeCat Favorites membership (see
 * [TasteAdds.favoriteSignal]): a title favorited on Bingecat's website, and
 * never thumbed on this device, opens with its thumb already lit - the
 * because-you-watched thumbs-lit precedent. A dislike paints only from the
 * local store, because BingeCat has no dislike to read back. [TasteAdds.revision]
 * is what re-reads the membership after a leg lands.
 *
 * [ids] are the spellings this surface knows, in the watched-key order (the
 * resolved IMDB flavor first, the raw `tmdb:<n>` second); the name and year
 * bridge the two id namespaces when only one of them is known.
 */
@Composable
fun rememberTasteSignal(
    mediaType: String?,
    title: String?,
    year: Int?,
    ids: List<String?>
): String? {
    val context = LocalContext.current
    val version by TasteSignals.version.collectAsStateWithLifecycle()
    // Read in composition on purpose: it is the signal that BingeCat's cached
    // favorites have changed under this thumb.
    val favoritesVersion = TasteAdds.revision
    return remember(version, favoritesVersion, mediaType, title, year, ids) {
        TasteAdds.paintedSignal(context, mediaType, title, year, ids)
    }
}

/**
 * The numeric rating this title carries, repainted on every store change - the
 * rating twin of [rememberTasteSignal], so a number set from a poster menu shows
 * on the title's own page without a revisit, and vice versa.
 */
@Composable
fun rememberTasteRating(
    mediaType: String?,
    title: String?,
    year: Int?,
    ids: List<String?>
): Int? {
    val context = LocalContext.current
    val version by TasteSignals.version.collectAsStateWithLifecycle()
    return remember(version, mediaType, title, year, ids) {
        TasteSignals.ratingFor(context, mediaType, title, year, ids)
    }
}

/**
 * The taste rows one title's menu carries: "Like this title" / "Liked ✓" and
 * the dislike pair.
 *
 * Built here rather than at the two menus' call sites (the TV panel and the
 * phone sheet) for the same reason the library rows are: a long press has to
 * mean the same thing on both, and a signal set from a rail has to be the same
 * signal the title's own page paints. The title's identity is the menu's own
 * [HideTarget] - the id spellings the surface already knows - so the store keys
 * a press here exactly as it keys a press from Detail.
 *
 * The labels carry the state-mark pattern the library and reminder rows use
 * ("Liked ✓"), and the press reports through the shared feedback channel: a
 * row that changes what the app thinks of a title while saying nothing is
 * indistinguishable from a row that failed. Pressing the active thumb clears
 * it, pressing the other flips it (see [TasteSignals.nextSignal]).
 */
internal fun tasteMenuActions(
    context: android.content.Context,
    target: HideTarget,
    feedback: KBFeedbackState,
    dismiss: () -> Unit,
    onRate: () -> Unit
): List<PosterContextAction> {
    // The same painted signal Detail's row draws, favorites included: a menu
    // that says "Like this title" over a thumb the title's own page shows lit
    // makes one of the two wrong.
    val current = TasteAdds.paintedSignal(
        context = context,
        mediaType = target.mediaType,
        title = target.title,
        year = target.year,
        ids = target.ids
    )
    val rating = TasteSignals.ratingFor(
        context = context,
        mediaType = target.mediaType,
        title = target.title,
        year = target.year,
        ids = target.ids
    )

    val press: (String) -> Unit = { signal ->
        // The one write path every thumb in the app shares (see [TasteAdds]):
        // the local signal, then the BingeCat favorites leg.
        val result = TasteAdds.press(
            context = context,
            mediaType = target.mediaType,
            title = target.title,
            posterUrl = target.posterUrl,
            year = target.year,
            ids = target.ids,
            signal = signal
        )
        feedback.show(
            text = when {
                !result.stored -> context.getString(R.string.settings_couldnt_save_your_rating)
                result.next == null ->
                    context.getString(R.string.settings_rating_removed, target.title)
                result.next == TasteSignals.LIKE ->
                    context.getString(R.string.poster_liked_title, target.title)
                else -> context.getString(R.string.poster_disliked_title, target.title)
            },
            isError = !result.stored
        )
        dismiss()
    }

    return listOf(
        PosterContextAction(
            menuId = PosterMenuActionId.LIKE,
            label = context.getString(R.string.detail_like_this_title),
            selected = current == TasteSignals.LIKE,
            description = if (current == TasteSignals.LIKE) {
                context.getString(R.string.app_already_liked_on_this_profile)
            } else {
                context.getString(R.string.app_tell_the_recommendations_you_like_this_title)
            }
        ) { press(TasteSignals.LIKE) },
        PosterContextAction(
            menuId = PosterMenuActionId.DISLIKE,
            label = context.getString(R.string.detail_dislike_this_title),
            selected = current == TasteSignals.DISLIKE,
            description = if (current == TasteSignals.DISLIKE) {
                context.getString(R.string.app_already_disliked_on_this_profile)
            } else {
                context.getString(R.string.app_keep_this_title_out_of_your_recommendations)
            }
        ) { press(TasteSignals.DISLIKE) },
        // The numeric rating, in the same taste section: the row OPENS the
        // rating dialog rather than writing, and it does not dismiss the menu -
        // the dialog takes over the layer and the menu goes when it closes (see
        // the two menus' own hosting). That is what makes a title rateable from
        // a rail: no trip through Detail.
        PosterContextAction(
            menuId = PosterMenuActionId.RATE,
            label = context.getString(R.string.app_rate_this_title),
            trailing = rating?.let { "$it/10" },
            submenu = true,
            description = if (rating != null) {
                context.getString(R.string.poster_already_rated_on_profile, rating)
            } else {
                context.getString(R.string.app_rate_this_title_from_1_to_10)
            }
        ) { onRate() }
    )
}

/**
 * One-shot handoff from a context-menu action to the navigation layer. The
 * detail screen's Play Manually action uses the shared menu, so this keeps
 * that intent available to MainActivity without changing every menu callback.
 */
object ManualSourceSelection {
    /**
     * A short-lived "open the streams picker rather than auto-selecting a
     * source" request. Raised by a "Play Manually" row in this menu and read
     * by whoever takes the user where the picking happens:
     *
     *  - screens that open the streams screen themselves (Continue Watching
     *    on Home) leave it for MainActivity's `onNavigateStreams`, which
     *    consumes it as it builds the screen;
     *  - the other poster menus can only navigate into the detail screen, so
     *    it sits there and the detail screen consumes it when it appears and
     *    hands it on to MainActivity the moment it opens the picker.
     *
     * Either way it is read once and cleared, and it ages out on its own, so
     * a request whose navigation never happened cannot turn a later, ordinary
     * Play press into a picker.
     */
    var requested: Boolean = false
        private set

    private var requestedAtMs: Long = 0L

    /** How long a request stays valid - long enough for a navigation to
     *  happen (including a TMDB id lookup), short enough that a stray one
     *  cannot outlive the press that made it. */
    private const val VALID_FOR_MS = 12_000L

    /**
     * The target the request is FOR, as the same raw "contentType:streamId"
     * key [com.kennyb1201.kbstream.ui.streams.StreamsViewModel] stamps on the
     * streams it loads (see [isPendingPickFor]). Null when the requester only
     * navigates and does not build the target itself - a poster menu row: the
     * target is resolved later on the detail screen, which re-raises the
     * request with the key in hand.
     *
     * Deliberately NOT cleared by [consume]: neither MainActivity nor the
     * detail screen has any use for the target, and the only screen that does
     * is the picker it opens - which is exactly the screen that has to know it
     * must not auto-select a source for it.
     */
    private var pickedKey: String? = null
    private var pickedAtMs: Long = 0L

    /**
     * When a request was raised WITHOUT knowing its target — a poster menu
     * row, or the detail screen's episode-card long-press. [consume] clears
     * the request itself, and the consumer (MainActivity) has no use for the
     * target anyway: the only screen that has to act on it is the picker, and
     * a keyless request can only mean the picker it opens is a manual pick.
     * Kept past [consume] for the same reason [pickedKey] is, and ages out on
     * its own.
     */
    private var keylessAtMs: Long = 0L

    fun request(targetKey: String? = null) {
        requested = true
        requestedAtMs = System.currentTimeMillis()
        if (targetKey != null) {
            pickedKey = targetKey
            pickedAtMs = requestedAtMs
            keylessAtMs = 0L
        } else {
            // A requester that does not know the target yet (a poster menu
            // row, or the episode-card long-press) starts a fresh request, so
            // a target left over from an earlier pick must not answer for it.
            pickedKey = null
            pickedAtMs = 0L
            keylessAtMs = requestedAtMs
        }
    }

    /** True while a fresh, unconsumed manual request is waiting for its screen. */
    fun isPending(): Boolean =
        requested && System.currentTimeMillis() - requestedAtMs <= VALID_FOR_MS

    /** Reads the request once and clears it, whether or not it was still fresh. */
    fun consume(): Boolean {
        val wanted =
            requested &&
                System.currentTimeMillis() - requestedAtMs <= VALID_FOR_MS
        requested = false
        requestedAtMs = 0L
        return wanted
    }

    /**
     * True while the picker opened for [targetKey] belongs to a "Play
     * Manually" request, so that opening it must NOT auto-select the top
     * source even with Auto-select turned on. With Auto-select on, "Play
     * Manually" is the one action that is supposed to reach the picker; the
     * poster menu already suppresses the picker's own autoplay for the
     * Continue-Watching route, but the route that goes through the detail
     * screen only opened the picker - the picker then auto-selected the top
     * result and jumped straight to the player, so the picker was never
     * usable.
     *
     * Read-only, so the picker can ask this from composition without a side
     * effect; the request ages out on its own (a later, unrelated pick for the
     * same target inside the window is still the same target and suppressing
     * its autoplay is what the viewer just asked for).
     */
    fun isPendingPickFor(targetKey: String?): Boolean {
        if (targetKey == null) return false
        val now = System.currentTimeMillis()
        val key = pickedKey
        if (key != null) return key == targetKey && now - pickedAtMs <= VALID_FOR_MS
        // No target carried: the request was raised by a screen that only
        // navigates, and any picker opened while it is fresh is that pick.
        return keylessAtMs != 0L && now - keylessAtMs <= VALID_FOR_MS
    }
}

/**
 * One-shot handoff from a poster menu's "Play from Beginning" row to the
 * detail screen, the same way [ManualSourceSelection] hands "Play Manually"
 * over: a poster menu can only navigate into the detail screen, and the
 * play target (position included) is built there. While it is fresh, the
 * detail screen starts the title at position 0 instead of resuming the saved
 * watch history - so the player never falls back to the progress either.
 */
object PlayFromBeginningSelection {
    var requested: Boolean = false
        private set

    private var requestedAtMs: Long = 0L

    /** Batch H7: the title/episode identities this intent is FOR. */
    private var targetKeys: Set<String> = emptySet()

    /** Same window as [ManualSourceSelection]: long enough for a navigation
     *  (including a TMDB id lookup), short enough that a stray request cannot
     *  outlive the press that made it. */
    private const val VALID_FOR_MS = 12_000L

    private fun normType(type: String?): String =
        when (type?.trim()?.lowercase()) {
            "series", "show", "tv" -> "series"
            "movie" -> "movie"
            else -> type?.trim()?.lowercase().orEmpty()
        }

    private fun normId(id: String?): String {
        val raw = id?.trim()?.lowercase().orEmpty()
        if (raw.startsWith("tt")) return raw
        return raw
            .removePrefix("tmdb:")
            .removePrefix("imdb:")
            .removePrefix("simkl:")
            .removePrefix("tvdb:")
            .removePrefix("trakt:")
            .trim()
    }

    private fun key(type: String?, id: String?): String? {
        val t = normType(type)
        val i = normId(id)
        return if (t.isNotBlank() && i.isNotBlank()) "$t:$i" else null
    }

    fun request() {
        request(mediaType = null, ids = emptyList())
    }

    /** Batch H7: request scoped to one title/episode identity. */
    fun request(mediaType: String?, ids: Collection<String?>) {
        requested = true
        requestedAtMs = System.currentTimeMillis()
        val t = normType(mediaType)
        targetKeys = if (t.isBlank()) {
            emptySet()
        } else {
            ids.mapNotNull { id -> key(t, id) }.toSet()
        }
    }

    /** Legacy keyless consume: clears any request (kept for old call sites). */
    fun consume(): Boolean {
        if (!requested) return false
        val fresh = System.currentTimeMillis() - requestedAtMs <= VALID_FOR_MS
        requested = false
        requestedAtMs = 0L
        targetKeys = emptySet()
        return fresh
    }

    /**
     * Batch H7: consume only for its own identity. A wrong Detail inside the
     * 12-second window leaves the intent intact for its real title; an expired
     * request clears and returns false.
     */
    fun consume(mediaType: String?, id: String?): Boolean {
        if (!requested) return false
        val fresh = System.currentTimeMillis() - requestedAtMs <= VALID_FOR_MS
        if (!fresh) {
            requested = false
            requestedAtMs = 0L
            targetKeys = emptySet()
            return false
        }
        val wantedKey = key(mediaType, id)
        if (targetKeys.isNotEmpty()) {
            if (wantedKey == null || wantedKey !in targetKeys) return false
        }
        requested = false
        requestedAtMs = 0L
        targetKeys = emptySet()
        return true
    }
}

/**
 * Shared long-press overlay menu for poster cards on every screen (Home
 * rails, actor credits, studio/network rails, genre/keyword rails, ...).
 *
 * Rendered in-window on top of the caller's screen with a dim scrim, just
 * like the per-screen menus it replaced. Three things keep D-pad focus from
 * escaping into the rails behind the scrim:
 *
 *  1. The overlay is its own [focusGroup] - focus search performed from a
 *     focused menu row is bounded by the group, so directional moves cannot
 *     reach focusables under the scrim.
 *  2. Left/Right are swallowed outright (a vertical action list has no
 *     horizontal neighbors), so a stray press can never strand focus on an
 *     invisible item behind the menu - which previously forced users to
 *     press Back to recover.
 *  3. Up/Down are OWNED: every vertical press is consumed and moves focus
 *     through this handler, whether or not there is a next row. The
 *     focusGroup only bounds focus *search*; when that search finds nothing
 *     the key event still falls through to the screen behind the scrim, and
 *     its scrollables/focusables pick it up - which is what scrolled Home's
 *     rails underneath an open menu (spec 2026-11-18, F1). Consuming
 *     EVERY vertical press, and doing the move ourselves, leaves nothing
 *     for the screen behind to receive and no dependence on which row
 *     reports focus first.
 */
@Composable
fun PosterContextMenu(
    title: String,
    subtitle: String? = null,
    actions: List<PosterContextAction>,
    onDismiss: () -> Unit,
    /**
     * The title this menu was opened on, when the caller can identify it.
     * Adds the destructive "Hide" row that removes it from every screen; see
     * [hideTarget] and [HiddenTitles].
     */
    hideTarget: HideTarget? = null,
    /**
     * The title's library rows: "Add to Library" and "Add to list…".
     *
     * Passing the title's ids gives this menu both rows, in the place and with
     * the behavior every other menu in the app has them (see [LibraryAdds]),
     * which is the point of them living here rather than being spelled out at
     * each of the ~15 call sites: a long press on a poster means the same thing
     * wherever it happens.
     *
     * Null means the menu must not offer them, and only two kinds of menu are
     * in that position: the Continue Watching card, which is one in-progress
     * episode of a show whose own poster carries both rows, and the detail
     * screen's season and episode menus, which play one specific episode
     * rather than being about a title at all. Every menu about a title — any
     * poster, any rail, any search result — passes it.
     */
    libraryTarget: LibraryAddTarget? = null,
    /**
     * Called when the viewer picks "Hide", BEFORE the title is actually taken
     * off the screens (and before [onDismiss]).
     *
     * The subject of the menu is about to leave the composition, so it is not a
     * place focus can be handed to - and the surrounding rail has to name what
     * takes its place while the gone cell is still in the tree. Only a caller
     * that can name a neighbour passes this (see the search results rail in
     * SearchScreen); every other surface lets the framework move focus to the
     * nearest remaining card, which is what the Hide row's own hand-back has
     * always relied on.
     */
    onBeforeHide: (() -> Unit)? = null,
    /** Keeps the caller's row order instead of the canonical section sort. */
    preserveActionOrder: Boolean = false
) {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val host = LocalPosterMenuHost.current

    // Tell the shell/Home/glide that a modal menu is up for as long as this
    // menu is composed (Batch A4). Released on dispose so normal summon and
    // glide resume immediately when the menu dismisses.
    DisposableEffect(Unit) {
        PosterMenuModal.opened()
        onDispose {
            PosterMenuModal.closed()
        }
    }

    // Every screen's poster menu shares this one channel, so the confirmation
    // for a destructive action lands in the same place app-wide.
    val feedback = rememberKBFeedback()

    // Library rows' state. Whether the title is already saved is read as the
    // menu is composed — it only exists while it is open, so the answer is as
    // fresh as the card that was pressed. The add itself runs on
    // [LibraryAdds]'s own scope, because the menu is dismissed as the row is
    // pressed; see `LibraryAdds.runAdd`.
    val librarySaved = libraryTarget != null && LibraryAdds.inMyList(context, libraryTarget)
    val libraryPickTarget = host.libraryPickTarget
    val ratingTarget = host.ratingTarget

    // The air reminder row, only for series (a movie has no air date). State is
    // kept here, above the row builder, so the label can flip in place as the
    // row is pressed without recomposing the whole menu through a reload.
    val reminderShowId = libraryTarget
        ?.takeIf { isSeriesType(it.mediaType) }
        ?.let { AirReminderRules.showIdFor(it.imdbId, it.tmdbId) }
    var reminderOn by remember(reminderShowId, host.revision) {
        mutableStateOf(
            reminderShowId != null && AirReminderStore(context).isFlagged(reminderShowId)
        )
    }

    // Focus anchor for the overlay itself: a plain 1x1 focusable spacer that
    // is composed in the same frame as the scrim, so requesting focus on it
    // reliably pulls focus off the poster behind the overlay while the
    // action rows are still attaching. It is a landing spot, not a fence: the
    // overlay's key handler owns every vertical press by addressing a row
    // directly (spec 2026-11-19, F1), and the enclosing focusGroup still bounds
    // whatever the framework itself navigates. Once the first row reports focus
    // the anchor stops being focusable so it cannot become an extra stop.
    val overlayFocusRequester = remember {
        FocusRequester()
    }

    // True once the first action row reports it actually holds focus. Used by
    // the LaunchedEffect below to keep re-requesting until focus really lands
    // inside the menu instead of assuming the very first request succeeded.
    var firstActionFocused by remember {
        mutableStateOf(false)
    }

    // True while the invisible overlay anchor holds focus (Phase 1 below).
    var overlayAnchorFocused by remember {
        mutableStateOf(false)
    }

    // Every title poster menu offers "Play Manually" and "Play from
    // Beginning", derived from the caller's own "Go to Details" row - same
    // navigation, just without auto-selecting a source, and starting this
    // title over instead of resuming it - dropped in right after it.
    // Deriving them here rather than at each of the ~15 call sites means a
    // long press on a poster means the same thing on every screen (Home
    // rails, actor credits, studio/network and genre rails, decade rails, KB
    // folders, the catalog grid, search results and the detail screen's own
    // rails). "Play from Beginning" is offered whether or not the title has
    // progress: the press is what decides to start over, and a menu that
    // sometimes has the row and sometimes does not is harder to use than one
    // that always does. Callers that already list their own row - Continue
    // Watching and the episode menus, which play one specific episode - keep
    // their wording and their position; menus with no "Go to Details" at all,
    // such as the browse chips, get no row.
    //
    // The list is then put in the app's canonical section order (see
    // [contextMenuSectionRank]) so every menu reads the same way; the sort is
    // stable, so a caller's own rows keep their relative order inside a section.
    /*
     * ...and the way out.
     *
     * Dismissal used to unmount the panel and its scrim in the frame the press
     * landed - the entrance was animated, the exit was a cut. The menu now fades
     * and shrinks over [KB_PANEL_EXIT_MS] and only then calls the caller's
     * [onDismiss], which is what actually unmounts it.
     *
     * The focus hand-back is untouched in ORDER and only shifted in TIME: the
     * caller captures its target and hands focus back in the same code it always
     * ran, after this. Nothing is asked for focus while the menu is fading, and
     * the menu stops taking input the moment the fade starts, so the 120ms
     * cannot swallow a press or re-trigger a row.
     *
     * Declared HERE, above the rows, because every row that closes the menu
     * calls it: a local declared after the list would not be in scope inside
     * the row lambdas that build it.
     */
    val exitScope = rememberCoroutineScope()
    var dismissing by remember { mutableStateOf(false) }
    val exit = remember { Animatable(1f) }
    val dismiss: () -> Unit = {
        if (!dismissing) {
            dismissing = true
            exitScope.launch {
                exit.animateTo(
                    0f,
                    tween(durationMillis = KB_PANEL_EXIT_MS, easing = KB_EASE)
                )
                onDismiss()
            }
        }
    }

    val undoLabel = stringResource(R.string.app_undo)
    val menuSpec = PosterMenuSpec(
        hasLibrary = libraryTarget != null,
        hasHide = hideTarget != null,
        hasReminder = reminderShowId != null && libraryTarget != null,
        hasTaste = hideTarget != null,
        librarySaved = librarySaved,
        reminderOn = reminderOn,
        preserveOrder = preserveActionOrder
    )
    // The shared pure builder orders rows by stable action id; this menu and
    // TalkBack consume the same model instead of ranking English labels.
    val builtIds = posterMenuRows(context, menuSpec).map { it.id }
    val rows = buildList {
        // The library rows are added here, but their PLACE in the menu is
        // decided by [contextMenuSectionRank] (the library section), not by
        // this order - the sort below puts them in the same place on every
        // menu that carries them.
        //
        // "In Library ✓" is a state, not a different action: pressing it again
        // re-runs the add, which is how a title whose tracker mirror failed
        // earlier heals (the local write is idempotent, and the mirrors fire
        // whether or not it changed anything). The confirmation goes to the
        // app's shared feedback channel, because a menu row that saves a title
        // while saying nothing at all is indistinguishable from a row that
        // failed.
        libraryTarget?.let { target ->
            add(
                PosterContextAction(
                    menuId = if (librarySaved) {
                        PosterMenuActionId.IN_LIBRARY
                    } else {
                        PosterMenuActionId.ADD_TO_LIBRARY
                    },
                    label = if (librarySaved) stringResource(R.string.app_in_library) else stringResource(R.string.app_add_to_library),
                    selected = librarySaved,
                    description = if (librarySaved) {
                        stringResource(R.string.app_already_on_this_profiles_my_list)
                    } else {
                        kbResources.getString(R.string.poster_save_to_my_list) +
                            LibraryAdds.mirrorSuffix(context)
                    }
                ) {
                    LibraryAdds.add(context, target) { added ->
                        feedback.show(
                            text = if (added) {
                                kbResources.getString(R.string.poster_added_to_my_list, target.title)
                            } else {
                                kbResources.getString(R.string.poster_couldnt_add_title, target.title)
                            },
                            isError = !added
                        )
                    }
                    dismiss()
                }
            )
            add(
                PosterContextAction(
                    menuId = PosterMenuActionId.ADD_TO_LIST,
                    label = stringResource(R.string.app_add_to_list),
                    description = stringResource(R.string.app_pick_a_personal_list_or_watchlist),
                    submenu = true
                ) {
                    host.openListPicker(target, onDismiss = dismiss)
                }
            )
        }

        // The taste rows, for any menu that is about a title at all (the same
        // hide target the library rows key off). A menu built around one
        // episode - Continue Watching, the season and episode lists - passes
        // no hide target and so offers no thumbs, which is right: a signal is
        // about a title, and those rows are about a file.
        hideTarget?.let { target ->
            addAll(
                tasteMenuActions(context, target, feedback, dismiss) {
                    host.openRating(target, onDismiss = dismiss)
                }
            )
        }

        if (reminderShowId != null && libraryTarget != null) {
            add(
                PosterContextAction(
                    label = if (reminderOn) stringResource(R.string.app_reminder_on) else stringResource(R.string.app_remind_me_when_it_airs),
                    selected = reminderOn,
                    description = if (reminderOn) {
                        stringResource(R.string.app_youll_be_alerted_on_the_day_a)
                    } else {
                        stringResource(R.string.app_get_a_notification_on_the_day_a)
                    }
                ) {
                    val nowOn = AirReminderStore(context).toggle(reminderShowId)
                    reminderOn = nowOn
                    host.noteStoreRevision()
                    // The pref alone schedules nothing: re-arm the round so a
                    // show flagged for an episode airing today is checked now,
                    // and a removed flag can drop the work when it was the last
                    // one.
                    runCatching {
                        com.kennyb1201.kbstream.work.NewEpisodeWorker.syncScheduleForPrefs(
                            context,
                            runImmediate = nowOn
                        )
                    }
                    feedback.show(
                        text = if (nowOn) {
                            kbResources.getString(R.string.poster_reminder_on, libraryTarget.title)
                        } else {
                            kbResources.getString(R.string.poster_reminder_off, libraryTarget.title)
                        }
                    )
                }
            )
        }

        val alreadyOffered =
            actions.any { it.menuId == PosterMenuActionId.PLAY_MANUALLY }
        val alreadyOfferedFromBeginning =
            actions.any { it.menuId == PosterMenuActionId.PLAY_FROM_BEGINNING }
        actions.forEach { action ->
            add(action)
            if (action.menuId == PosterMenuActionId.GO_TO_DETAILS) {
                if (!alreadyOffered) {
                    add(
                        PosterContextAction(
                            menuId = PosterMenuActionId.PLAY_MANUALLY,
                            label = stringResource(R.string.detail_play_manually),
                            description = stringResource(R.string.app_pick_a_source_instead_of_auto_selecting)
                        ) {
                            action.onClick()
                        }
                    )
                }
                if (!alreadyOfferedFromBeginning) {
                    add(
                        PosterContextAction(
                            menuId = PosterMenuActionId.PLAY_FROM_BEGINNING,
                            label = stringResource(R.string.detail_play_from_beginning),
                            description =
                                stringResource(R.string.app_start_this_title_over_ignoring_saved_progress)
                        ) {
                            // Read by the detail screen this row navigates to
                            // (see PlayFromBeginningSelection), so the title
                            // starts at 0 rather than at the saved position.
                            val idSource = libraryTarget
                            if (idSource != null) {
                                PlayFromBeginningSelection.request(
                                    idSource.mediaType,
                                    listOf(idSource.tmdbId?.toString(), idSource.imdbId)
                                )
                            } else {
                                PlayFromBeginningSelection.request()
                            }
                            action.onClick()
                        }
                    )
                }
            }
        }

        // Hide is destructive, so [contextMenuSectionRank] sorts it into the
        // last section: it is the one action here that takes the menu's own
        // subject off the screen, so it sits below everything a viewer reaches
        // for and never at a D-pad distance they could hit while aiming at
        // something else.
        hideTarget?.let { target ->
            add(
                PosterContextAction(
                    menuId = PosterMenuActionId.HIDE_EVERYWHERE,
                    // "everywhere" is what separates this row from a rail's own
                    // "Remove from Continue Watching" / "Remove from Home"
                    // sitting above it: those take the title off ONE row, this
                    // takes it off every screen, and the bare "Hide" read as the
                    // same kind of thing at a glance.
                    label = stringResource(R.string.app_hide_everywhere),
                    description = stringResource(R.string.app_remove_this_title_from_every_screen),
                    isDestructive = true
                ) {
                    // The caller's hand-off runs FIRST: the subject is about to
                    // leave the composition, so a rail that knows which cell
                    // takes its place has to focus that cell while the gone one
                    // is still attached to hand the focus over.
                    onBeforeHide?.invoke()
                    // Capture the key forms BEFORE hiding: the stored entry
                    // keeps every spelling of the title, and the undo has to
                    // match one of them.
                    val hiddenKeys = HiddenTitles.keysFor(target.mediaType, target.ids)
                    val stored = HiddenTitles.hide(
                        context = context,
                        title = target.title,
                        mediaType = target.mediaType,
                        posterUrl = target.posterUrl,
                        ids = target.ids,
                        year = target.year
                    )
                    if (stored) {
                        // The card leaves the screen the instant this runs, so
                        // with no message the app just silently deletes a
                        // title. It gets an undo because a menu row that
                        // removes content from EVERY screen is precisely the
                        // kind of action that needs one.
                        feedback.show(
                            text = kbResources.getString(R.string.poster_hidden_title, target.title),
                            actionLabel = undoLabel,
                            onAction = { HiddenTitles.unhide(context, hiddenKeys) }
                        )
                    }
                    // The caller's dismiss restores focus to the poster that
                    // was long-pressed; that card is on its way out of the
                    // composition, so Compose moves focus on to the nearest
                    // poster that is still there.
                    dismiss()
                }
            )
        }
    }.sortedWith(
        compareBy<PosterContextAction> { action ->
            action.menuId?.let { builtIds.indexOf(it).takeIf { i -> i >= 0 } }
                ?: Int.MAX_VALUE
        }.thenBy { contextMenuSectionRank(it) }
    )

    // One requester per row, indexed exactly like the rows loop below (spec
    // 2026-11-19, F1; identity-keyed 2026-12-18, A5). The menu used to move
    // focus by SEARCH (`FocusManager.moveFocus`) and trust the focusGroup to
    // bound it; at the first and last rows there is no next row inside the
    // group, so the search landed on the background card below the panel (and
    // above it) - the field's "long press menu on detail page loses focus to
    // the background". Consuming the press afterwards cannot undo a move that
    // already happened, so the handler addresses a row directly. Requesters
    // are keyed by stable row identity (menu id + occurrence index), NEVER by
    // the painted label: a localized label must not change which row owns a
    // requester or how a press acts (Batch G1).
    val rowRequesterByIdentity = remember { mutableMapOf<String, FocusRequester>() }
    val rowKeys = buildList {
        val seen = mutableMapOf<String, Int>()
        rows.forEach { action ->
            val identity = action.menuId?.name ?: "caller"
            val occurrence = seen.getOrDefault(identity, 0)
            seen[identity] = occurrence + 1
            add("$identity#$occurrence")
        }
    }
    val rowFocusRequesters = remember(rowKeys) {
        rowKeys.map { key ->
            rowRequesterByIdentity.getOrPut(key) { FocusRequester() }
        }
    }

    // Which row last reported focus. -1 means none yet: focus is on the anchor
    // while the take runs. Read only to CHOOSE a target, never to judge an
    // edge, and the target is clamped - so a report that lags a fast key repeat
    // costs at most a duplicate press (see [menuMoveTarget]).
    var focusedActionIndex by remember {
        mutableIntStateOf(-1)
    }

    // Row that currently holds focus (-1 = none). The watchdog below uses it
    // to notice a focused row leaving composition and recover inside the menu.
    var focusedRowIndex by remember {
        mutableIntStateOf(-1)
    }

    // Requests one of this menu's own rows. `getOrNull` is the empty-menu
    // guard: [menuMoveTarget] answers -1 when there are no rows, and -1 names
    // nothing. The answer is discarded, exactly as the old move's was - a row
    // that is not attached leaves focus where it is, never searching for
    // somewhere else.
    val moveToRow: (Int) -> Unit = { index ->
        rowFocusRequesters.getOrNull(index)?.let { requester ->
            runCatching { requester.requestFocus() }
        }
    }

    val dialogShape = KBShapeDialog

    // Dismiss on system Back. BackHandler is used instead of key-event
    // intercepts because the Activity back dispatcher consumes the Back key
    // before it ever reaches compose key handlers.
    BackHandler {
        dismiss()
    }

    LaunchedEffect(rowKeys) {
        if (rowKeys.isEmpty() || firstActionFocused) {
            return@LaunchedEffect
        }

        // A2: request row 0 IMMEDIATELY, with the anchor taken concurrently as
        // the safety net instead of a 160ms gate in front of the row. The
        // anchor is a real focusable attached in the same frame, so whichever
        // lands first puts focus inside the menu; row 0 is still the
        // destination and the observed-focus retry is the backstop.
        repeat(40) {
            if (firstActionFocused) {
                return@LaunchedEffect
            }
            if (!overlayAnchorFocused) {
                runCatching {
                    overlayFocusRequester.requestFocus()
                }
            }
            runCatching {
                // Row 0's own requester, the same one its row is attached to,
                // so the take and the key handler cannot address different
                // nodes (spec 2026-11-19, F1).
                rowFocusRequesters.first().requestFocus()
            }
            if (firstActionFocused) {
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(50L)
        }
    }

    // A3: in-menu focus watchdog. While the menu is open (not dismissing and
    // no second-stage dialog up), if neither the anchor nor any row holds
    // focus, re-request the last focused row (clamped; row 0 if none yet).
    // Covers a focused row leaving composition under the menu and any future
    // steal, so the take effect's "trust forever" exit cannot strand focus.
    LaunchedEffect(rowKeys, dismissing, libraryPickTarget, ratingTarget) {
        if (
            rowKeys.isEmpty() ||
            dismissing ||
            libraryPickTarget != null ||
            ratingTarget != null
        ) {
            return@LaunchedEffect
        }
        while (true) {
            kotlinx.coroutines.delay(50L)
            if (dismissing || libraryPickTarget != null || ratingTarget != null) {
                return@LaunchedEffect
            }
            if (!overlayAnchorFocused && focusedRowIndex < 0) {
                val target = focusedActionIndex.takeIf { it in rowKeys.indices } ?: 0
                runCatching {
                    rowFocusRequesters.getOrNull(target)?.requestFocus()
                }
            }
        }
    }

    /*
     * The menu fades up instead of appearing in one frame.
     *
     * Every poster menu in the app is this component - Home's title menu, the
     * Detail page's poster/backdrop/media menus, the browse grids - and every
     * one of them used to compose the scrim and the panel in the same frame. The
     * recent focus work made DISMISSAL graceful (the hand-back lands before the
     * node leaves); this is the same courtesy on the way in.
     *
     * Read in graphicsLayer so the fade costs no recomposition, and applied to
     * the scrim container as well as the panel so the dim arrives with the menu
     * rather than cutting to 60% black under it.
     */
    val menuEnter = rememberEntranceProgress()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = menuEnter.value * exit.value }
            // The picker is this menu's own second stage, and while it is open
            // the menu and its scrim step out of the way rather than sitting
            // dimmed behind it. The picker is a dialog window of its own, so
            // nothing composed under here can take a press while it is up.
            .alpha(if (libraryPickTarget == null && ratingTarget == null) 1f else 0f)
            .semantics { paneTitle = title }
            .focusGroup()
            .background(KBVoid.copy(alpha = 0.60f))
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else if (dismissing) {
                    // The fade is already running; the menu has stopped being
                    // the thing the remote is driving, so swallow the press
                    // rather than letting it reach a row that is on its way out.
                    true
                } else {
                    when (event.key) {
                        // No horizontal focus target exists inside a vertical
                        // menu; consuming Left/Right keeps focus trapped on
                        // the action list instead of letting it wander
                        // behind the scrim.
                        Key.DirectionLeft,
                        Key.DirectionRight -> true

                        // Vertical presses are OWNED, not just clipped.
                        //
                        // This used to swallow Up/Down only at the edges,
                        // judged by which row last reported focus - and that
                        // judgement was stale whenever the next press arrived
                        // before the focus callback did (the panel scrolls to
                        // follow focus, so navigating to an off-screen row is
                        // exactly when the callback lags). A stale index meant
                        // the edge press was NOT consumed, the event fell
                        // through to the screen behind the scrim, and Home's
                        // rails scrolled while this menu scrolled too (spec
                        // 2026-11-18, F1).
                        //
                        // So the move happens here instead, and the press is
                        // consumed either way - but moving by SEARCH still
                        // trusted the group to bound it, and the group does not
                        // have an edge. From the last row Down there is no next
                        // row inside the menu, so the search landed on the
                        // background card below the panel; from the first row Up
                        // it landed on the card above. That is the field's "long
                        // press menu on detail page loses focus to the
                        // background" (spec 2026-11-19, F1), and consuming the
                        // press afterwards cannot undo a move that already
                        // happened.
                        //
                        // So the handler addresses a row DIRECTLY: the target is
                        // computed from the last reported row and clamped to a
                        // real row index, then that row's own focusRequester is
                        // asked. No code path here can name a node outside the
                        // menu, at any press speed, with any reported index - a
                        // stale index costs a duplicate press, never an escape.
                        Key.DirectionUp -> {
                            moveToRow(menuMoveTarget(focusedActionIndex, -1, rows.lastIndex))
                            true
                        }
                        Key.DirectionDown -> {
                            moveToRow(menuMoveTarget(focusedActionIndex, 1, rows.lastIndex))
                            true
                        }

                        Key.Back -> {
                            // Some TV platforms deliver BACK straight to the
                            // focused compose hierarchy instead of routing it
                            // through the Activity back dispatcher, which
                            // can make the menu look like it needs two
                            // presses to dismiss. Consume it here too so a
                            // single press always closes the menu; the
                            // BackHandler above remains the primary path and
                            // simply no-ops when this already dismissed it.
                            dismiss()
                            true
                        }

                        else -> false
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // A long menu (Home's title menu carries library, reminder, watch and
        // hide rows) is taller than a short panel, and an unscrolled column
        // simply clipped its last row - the destructive "Hide" - off the
        // bottom with no way to D-pad to it. The panel is capped to the window
        // and the rows scroll inside it, so the last action is always
        // reachable.
        val maxPanelHeight = maxHeight * 0.92f

        // Invisible focus anchor: gives the overlay a focused node the moment
        // it appears, so directional presses are bounded by the focusGroup
        // even during the frame(s) before the action rows attach. Drops out
        // of the focus tree once the first row has focus.
        Spacer(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(1.dp)
                .focusProperties {
                    canFocus = !firstActionFocused
                }
                .focusRequester(overlayFocusRequester)
                .focusable()
                .onFocusChanged { focusState ->
                    overlayAnchorFocused =
                        focusState.isFocused
                }
        )

        Surface(
            onClick = dismiss,
            shape = ClickableSurfaceDefaults.shape(
                shape = dialogShape
            ),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = KBPlateSurface,
                contentColor = KBTextHi,
                focusedContainerColor = KBPlateSurface,
                focusedContentColor = KBTextHi
            ),
            scale = ClickableSurfaceDefaults.scale(
                scale = 1f,
                // No growth: this panel is nearly full width, so its focus cue
                // is the border and the lifted container color instead.
                focusedScale = KBFocusNone
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(
                    border = BorderStroke(1.dp, KBHairline),
                    shape = dialogShape
                ),
                focusedBorder = Border(
                    border = BorderStroke(1.dp, KBHairline),
                    shape = dialogShape
                )
            ),
            modifier = Modifier
                .width(380.dp)
                .heightIn(max = maxPanelHeight)
                .graphicsLayer {
                    val scale = 0.96f + 0.04f * menuEnter.value
                    scaleX = scale * exit.value
                    scaleY = scale * exit.value
                }
                // The dialog container is click-to-dismiss for pointer users
                // only; keeping it out of the focus search means pressing
                // Down/Up past the last/first action can never land D-pad
                // focus on the container itself.
                .focusProperties {
                    canFocus = false
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp)
                    // The scroll that keeps the last row reachable; the focused
                    // row is auto-scrolled into view by Compose.
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = title.uppercase(),
                    color = KBAccentText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                subtitle
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { sub ->
                        Text(
                            text = sub,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }

                Spacer(
                    modifier = Modifier.height(16.dp)
                )

                var lastSectionRank = -1
                rows.forEachIndexed { index, action ->
                    val rank = contextMenuSectionRank(action)
                    if (index > 0 && rank != lastSectionRank) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(KBHairline)
                        )
                        Text(
                            text = sectionEyebrow(rank),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                        )
                    } else if (index > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                    } else {
                        Text(
                            text = sectionEyebrow(rank),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    lastSectionRank = rank

                    ContextMenuActionRow(
                        label = action.label,
                        description = action.description,
                        isDestructive = action.isDestructive,
                        isEnabled = action.isEnabled,
                        icon = action.icon,
                        trailing = action.trailing,
                        selected = action.selected,
                        submenu = action.submenu,
                        // EVERY row, not only row 0: the key handler addresses a
                        // row by index, so each one owns the requester that
                        // index names (spec 2026-11-19, F1).
                        focusRequester = rowFocusRequesters[index],
                        onFocused = {
                            // Only REPORTED, never trusted as an edge decision:
                            // the handler clamps whatever this says.
                            focusedActionIndex = index
                            focusedRowIndex = index
                            if (index == 0) {
                                firstActionFocused = true
                            }
                        },
                        onBlur = {
                            if (focusedRowIndex == index) {
                                focusedRowIndex = -1
                            }
                        },
                        onClick = {
                            if (action.menuId == PosterMenuActionId.PLAY_MANUALLY) {
                                ManualSourceSelection.request()
                            }
                            action.onClick()
                        }
                    )
                }

                // Room below the last row for that row's own focus ring.
                //
                // The ring is drawn OUTSIDE the focused row's layout box -
                // KBFocusRow's 1.02x scale plus the 2dp accent border grow it
                // past its bounds - and the scroll container clips at its own
                // edge, so the 22dp panel padding was not enough: on the field
                // report the bottom of the focused "Hide" row's ring was cut
                // off flush with the menu's rounded bottom edge.
                //
                // A trailing spacer rather than more padding, following the
                // sports hub's list (SportsHubScreen): the scrolling area keeps
                // its visual inset and gains the overflow room, and only the
                // last row's focus ever expands into it.
                Spacer(modifier = Modifier.height(KBFocusRowInset))
            }
        }
    }

}

@Composable
private fun ContextMenuActionRow(
    label: String,
    description: String? = null,
    isDestructive: Boolean,
    isEnabled: Boolean = true,
    icon: ImageVector? = null,
    trailing: String? = null,
    selected: Boolean = false,
    submenu: Boolean = false,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    onBlur: (() -> Unit)? = null
) {
    var focused by remember {
        mutableStateOf(false)
    }

    val rowShape = KBShapeRow

    Surface(
        // A7: disabled rows stay focusable (inert) so the trap and row
        // addressing stay uniform and a single-disabled-row menu still traps.
        // Never pass enabled=false to the Surface - that removes the row from
        // the focus tree and reopens the background escape.
        onClick = { if (isEnabled) onClick() },
        shape = ClickableSurfaceDefaults.shape(
            shape = rowShape
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = if (isDestructive) {
                KBDanger
            } else {
                KBTextHi
            },
            focusedContainerColor = if (isDestructive) {
                KBDanger.copy(alpha = 0.18f)
            } else {
                KBSelectedFill
            },
            focusedContentColor = if (isDestructive) KBDanger else KBTextHi
        ),
        scale = ClickableSurfaceDefaults.scale(
            scale = 1f,
            focusedScale = KBFocusRow
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(0.dp, Color.Transparent),
                shape = rowShape
            ),
            focusedBorder = Border(
                border = if (isDestructive) {
                    BorderStroke(2.dp, KBDanger)
                } else {
                    KBFocusBorder
                },
                shape = rowShape
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { this.selected = selected }
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .onFocusChanged { focusState ->
                focused = focusState.isFocused

                if (focusState.isFocused) {
                    onFocused?.invoke()
                } else {
                    onBlur?.invoke()
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 16.dp,
                    vertical = 12.dp
                )
        ) {
            androidx.compose.foundation.layout.Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                val resolvedIcon = icon ?: defaultActionIcon(label)
                if (resolvedIcon != null) {
                    androidx.compose.foundation.layout.Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .background(KBSurfaceRaised.copy(alpha = 0.82f), CircleShape)
                    ) {
                        Icon(
                            imageVector = resolvedIcon,
                            contentDescription = null,
                            tint = when {
                                !isEnabled -> KBTextLo
                                isDestructive -> KBDanger
                                focused -> KBTextHi
                                else -> KBAccentText
                            },
                            modifier = Modifier.size(KBIconSize.md)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        color = when {
                            !isEnabled -> KBTextLo
                            isDestructive -> KBDanger
                            else -> KBTextHi
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // A6: reserve the description height whether focused or
                    // not, so focus moves never resize rows or re-scroll the
                    // panel under the viewer (K-R widened the jump to 66-82dp
                    // per focused row).
                    description?.takeIf { it.isNotBlank() }?.let { line ->
                        Text(
                            text = line,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = KBAccentText,
                        modifier = Modifier.size(KBIconSize.md)
                    )
                } else if (trailing != null) {
                    Text(
                        text = trailing,
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .background(KBAccent.copy(alpha = 0.18f), KBShapePill)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (submenu) {
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = KBTextLo,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(KBIconSize.md)
                    )
                }
            }
        }
    }
}

private fun defaultActionIcon(label: String): androidx.compose.ui.graphics.vector.ImageVector {
    val text = label.lowercase()
    return when {
        "unwatched" in text -> Icons.Filled.RadioButtonUnchecked
        "watched" in text -> Icons.Filled.CheckCircle
        "unhide" in text || "show" in text -> Icons.Filled.Visibility
        "hide" in text -> Icons.Filled.VisibilityOff
        "play" in text || "watch" in text || "resume" in text -> Icons.Filled.PlayArrow
        "trailer" in text -> Icons.Filled.Movie
        "delete" in text || "remove" in text -> Icons.Filled.Delete
        "pin" in text -> Icons.Filled.PushPin
        "share" in text -> Icons.Filled.Share
        "edit" in text || "rename" in text -> Icons.Filled.Edit
        "refresh" in text || "sync" in text || "simkl" in text || "trakt" in text ->
            Icons.Filled.Refresh
        "add" in text -> Icons.Filled.Add
        "library" in text || "bookmark" in text || "save" in text -> Icons.Filled.Bookmark
        "detail" in text || "info" in text -> Icons.Filled.Info
        else -> Icons.Filled.MoreVert
    }
}

private fun sectionEyebrow(rank: Int): String = when (rank) {
    0 -> "WATCHED"
    1 -> "OPEN"
    2 -> "PLAYBACK"
    3 -> "LIBRARY"
    4 -> "TASTE"
    5 -> "REMINDERS"
    7 -> "REMOVE"
    else -> "MORE"
}

/**
 * The row a vertical press moves to (spec 2026-11-19, F1).
 *
 * The clamp is the whole safety, and it is deliberately independent of how
 * fresh [currentIndex] is: whatever row last REPORTED focus - including one
 * that is a frame behind a fast key repeat - the answer is a real row of this
 * menu, or -1 for an empty one. The handler consumes the press in every case,
 * so a stale index costs a duplicate press and can never name a node outside
 * the menu's rows.
 *
 * `-1` for `currentIndex` means no row has reported focus yet (the overlay
 * anchor holds it during the take): both directions then land on row 0, the
 * only sensible target.
 */
internal fun menuMoveTarget(currentIndex: Int, delta: Int, lastIndex: Int): Int {
    if (lastIndex < 0) return -1
    return (currentIndex + delta).coerceIn(0, lastIndex)
}

/** Mirrors menu rows as TalkBack actions from the same row objects. */
fun List<PosterContextAction>.toMenuSemanticsActions(): List<KBCustomAction> =
    map { row ->
        KBCustomAction(
            label = row.label,
            enabled = row.isEnabled,
            destructive = row.isDestructive,
            onAction = row.onClick
        )
    }
