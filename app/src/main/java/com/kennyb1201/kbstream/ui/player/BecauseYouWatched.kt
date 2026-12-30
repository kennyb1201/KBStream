package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.compose.runtime.snapshotFlow
import com.kennyb1201.kbstream.data.crew.isWriterFamilyJob
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.LibraryAdds
import com.kennyb1201.kbstream.ui.components.showPillToast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.view.OneShotPreDrawListener
import coil3.load
import com.kennyb1201.kbstream.ui.components.logoRequest
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.TasteAdds
import com.kennyb1201.kbstream.ui.components.clipToPosterEdge
import com.kennyb1201.kbstream.ui.components.posterEdgeBackground
import com.kennyb1201.kbstream.ui.components.posterEdgeRadiusPx
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import com.kennyb1201.kbstream.data.library.TasteProfileStore
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.player.EpisodePanelStore
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.tmdb.BYW_CERT_TIMEOUT_MS
import com.kennyb1201.kbstream.data.tmdb.BYW_PICK_COUNT
import com.kennyb1201.kbstream.data.tmdb.BYW_POOL_COUNT
import com.kennyb1201.kbstream.data.tmdb.BlendCreditRole
import com.kennyb1201.kbstream.data.tmdb.BlendParams
import com.kennyb1201.kbstream.data.tmdb.BlendPerson
import com.kennyb1201.kbstream.data.tmdb.BlendPick
import com.kennyb1201.kbstream.data.tmdb.BlendReason
import com.kennyb1201.kbstream.data.tmdb.BlendWatchedMode
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.isSelfAppearance
import com.kennyb1201.kbstream.data.tmdb.render
import com.kennyb1201.kbstream.data.tmdb.bestLogoPath
import com.kennyb1201.kbstream.data.tmdb.buildRecommendationBlend
import com.kennyb1201.kbstream.data.tmdb.displayCardMeta
import com.kennyb1201.kbstream.data.tmdb.displayDescription
import com.kennyb1201.kbstream.data.tmdb.displayMetaLine
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The end-credits "Because you watched" recommendations, shared by both players.
 *
 * The main player grew this panel first; the MPV backup engine then needed the
 * same row so an end of playback looks and behaves the same whichever engine
 * played it. Rather than a second copy of the pick engine and the card builder -
 * two places for the ranking tiers, the doubled-logo fix and the focus rules to
 * drift apart - the recommendation logic and the row's view construction live
 * here, and each activity supplies only what is genuinely its own: the panel
 * views from its own layout, its theme colors, its pill styling, and where a
 * PLAY / DETAILS press should go.
 */

/**
 * One recommendation card inside the because-you-watched row: poster + name,
 * with the ids the result handoff needs. Built as views (not Compose) because
 * the panel lives in the player's view hierarchy.
 */
internal data class BywPick(
    val tmdbId: Int,
    val type: String,
    val name: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val logoUrl: String?,
    val overview: String?,
    /**
     * Why this pick is here, as structured data. Filled by the shared blend
     * and resolved with localized string resources when the card paints.
     */
    val reason: BlendReason? = null,
    val year: Int? = null,
    var imdbId: String? = null
)

/**
 * The parent type the player carries, as the two types every other surface
 * writes: `series` | `movie`.
 *
 * ANIME IS THE ONE LIST THAT IS EASY TO MISS HERE, and missing it cost the
 * panel its thumbs. Anime catalogs spell a show `anime` (and `anime.series`; only
 * their films are `anime.movie`), and every other surface normalizes that to
 * `series` - Detail, the poster menus, the hidden and taste stores, the episode
 * endpoints. This function was the one place that read only `series`/`show`/`tv`
 * and filed everything else as a film, so an anime session asked the taste store
 * for `movie::tmdb:<n>` while the Detail page it was liked on had written
 * `series::tmdb:<n>`. The two never met, the IMDB flavor was resolved from the
 * wrong endpoint (movie, for a show's TMDB id, so it came back empty), the name
 * fallback could not bridge them either (its key carries the type) - and the
 * thumbs opened unlit on a title the viewer had already liked, lighting only
 * after a press wrote the panel's own spelling. The blend's seed got the same
 * wrong type, so the picks were anime films' similar titles for an anime show.
 */
internal fun bywMediaType(parentType: String): String = when (parentType.trim().lowercase()) {
    "series", "show", "tv", "anime", "anime.series" -> "series"
    else -> "movie"
}

/**
 * The credits row's picks: the shared recommendation blend, with the player's
 * own parameters.
 *
 * The tiers, the scoring, the ranking, the reason labels and the kids ceiling
 * all live in [buildRecommendationBlend] - one engine, shared with Detail's
 * "More Like This" rail, so the two surfaces cannot drift apart. This function
 * is the player's own wrapper around it and supplies only what is genuinely the
 * panel's:
 *
 *  - the finished title's detail as the seed;
 *  - the SAME FRANCHISE tier, which belongs to this surface only (Detail's
 *    Collections rail already carries the saga);
 *  - eight picks;
 *  - the DROP watched rule: this panel suggests something NEW to watch, so a
 *    title this profile has already seen is gone rather than pushed down;
 *  - hidden titles dropped, the same rule Detail's rail uses;
 *  - the profile's own Kids Mode ceiling, certified through the repository's
 *    cached lookup with the player's bounded timeout.
 *
 * A null [kidsMaxAge] is an ordinary profile: the ceiling never runs and no
 * certification fetch is made.
 */
internal suspend fun buildBecauseYouWatchedPicks(
    ctx: Context,
    tmdbId: Int,
    mediaType: String,
    kidsMaxAge: Int? = null,
    episodePeople: List<BlendPerson> = emptyList(),
    takeAll: Boolean = false
): List<BywPick> {
    val repo = TmdbRepository.getInstance(ctx)
    val detail = runCatchingCancellable {
        repo.getDetailByTmdbId(tmdbId, mediaType)
    }.getOrNull() ?: return emptyList()

    // The profile's affinities, gathered lazily (one capped history read, and
    // the evidence reads only when something changed) so the panel's own
    // scoring sees them. Null/empty profiles rank exactly as before.
    val profile = runCatchingCancellable { TasteProfileStore.current(ctx, repo) }.getOrNull()

    return runCatchingCancellable {
        val picks = buildRecommendationBlend(
            BlendParams(
                context = ctx,
                repo = repo,
                detail = detail,
                mediaType = bywMediaType(mediaType),
                seedName = detail.title ?: detail.name.orEmpty(),
                pickCount = BYW_PICK_COUNT,
                poolCount = BYW_POOL_COUNT,
                includeFranchise = true,
                watchedMode = BlendWatchedMode.DROP,
                kidsMaxAge = kidsMaxAge,
                browseLanguage = AppLanguage.browseFilter(ctx),
                episodePeople = episodePeople,
                dropHidden = true,
                // The profile's taste signals, so a title this viewer thumbed
                // down is never suggested to them here either (the same rule
                // More Like This applies). Local and profile-scoped.
                taste = TasteSignals.snapshot(ctx),
                profile = profile,
                certify = { candidate ->
                    repo.usCertification(
                        tmdbId = candidate.pick.tmdbId,
                        mediaType = candidate.pick.type,
                        timeoutMs = BYW_CERT_TIMEOUT_MS
                    )
                }
            )
        )

        // The digital-release gate (spec 2026-12-09).
        //
        // Reported: Focker In-Law (digital release 2026-12-29, theatres only at
        // the time) sat in this row while the Home rails, which pass every row
        // through the app's availability rule, had already hidden it. BYW is a
        // rail of suggestions like any other, so it now asks the SAME pass - not
        // a second copy of the date rule - and a title nobody can watch yet is
        // gone from it while the filter is on.
        //
        // The call is unconditional because the decision is the pass's own: it
        // answers `items` unchanged when Settings' digital filter is off (see
        // filterByHomeAvailability), which is what keeps "present with the
        // filter off" and "absent with it on" from being two code paths that
        // can drift apart.
        //
        // No new fan-out: this is the pass Home's rails already use, keyed by
        // `tmdb:<id>` and the NORMALIZED type, so a verdict a Home rail reached
        // this session is reused here instead of re-deriving it, and the
        // enriched read behind it is the repository's cached one (12h memory /
        // 30d disk). Only the eight (or fewer) picks actually drawn are asked
        // about; a candidate the row never carried costs nothing.
        //
        // Watched handling is untouched: this surface already DROPs a completed
        // title (`watchedMode` above), and the spec's "watched titles still
        // always show" points at surfaces that keep them. Nothing here can
        // resurrect or re-hide a watched pick except the availability pass, as
        // the spec asks.
        repo.filterByHomeAvailability(
            items = picks,
            key = { pick -> pick.tmdbId to pick.type }
        )
    }.getOrNull().orEmpty().map { it.toBywPick() }
        .let { all -> if (takeAll) all else all.take(BYW_PICK_COUNT) }
}

/** The blend's pick, as the panel's own card shape (paths -> the URLs it loads). */
private fun BlendPick.toBywPick(): BywPick = BywPick(
    tmdbId = tmdbId,
    type = type,
    name = name,
    posterUrl = posterPath?.let { TmdbRepository.POSTER_BASE + it },
    backdropUrl = backdropPath?.let { TmdbRepository.BACKDROP_BASE + it },
    logoUrl = null,
    overview = overview,
    reason = reason,
    year = (releaseDate ?: firstAirDate)?.take(4)?.toIntOrNull(),
    imdbId = imdbId
)



/**
 * The active profile's Kids Mode ceiling, or null for an ordinary profile.
 *
 * The players hand this to [buildBecauseYouWatchedPicks], so the credits row is
 * gated by the same per-profile setting every other surface uses (see
 * TmdbRepository.kidsMaxAge, which reads it for the rails).
 */
internal fun activeKidsMaxAge(): Int? = ProfileManager.activeProfile.value?.kidsMaxAge

/**
 * The identity the credits thumbs write with: the title the viewer has just
 * finished, as the taste store keys it.
 *
 * Built PER RAISE, from the session's own parent id and type - never cached
 * across sessions, never read from the previous panel's state, and never derived
 * from a pick (a pick is what the row SUGGESTS, not what was watched). [keys]
 * carries every identity spelling the watched-key rule emits for this title, so
 * a thumb pressed in the panel and a thumb pressed on the same title's poster in
 * a rail are ONE signal, whichever id namespace the surface that raised the
 * player happened to know.
 *
 * There is deliberately nothing per-episode here: a series thumb is a thumb for
 * the SHOW the finished episode belongs to, which is why the shape has no season
 * or episode member to fill in.
 */
internal data class FinishedTitle(
    /** `type::id` spellings from [WatchedStatusKeys], the IMDB flavor first. */
    val keys: List<String>,
    /** The name the panel was raised with, for the store entry and the Toast. */
    val title: String,
    /** `series` | `movie`, already normalized. */
    val mediaType: String,
    /**
     * Always null from the panel: it supplies no artwork (the store entry's
     * poster is diagnostics-only), and inventing one here would be a fetch the
     * panel does not need.
     */
    val posterUrl: String? = null
) {

    /**
     * The id flavors the taste store takes, read back out of [keys].
     *
     * [WatchedStatusKeys.key] spells a key `type::id`, and the store keys an id
     * itself (`HiddenTitles.keyFor`: `series::tmdb:603` for a TMDB flavor,
     * `id::tt0133093` for anything else). Handing it the flavors - both of them,
     * the IMDB one first - is what makes one signal answer under either
     * spelling; the media type travels beside them.
     */
    val storeIds: List<String>
        get() = keys
            .map { it.substringAfter("::") }
            .filter { it.isNotBlank() }
            .distinct()
}

/**
 * The identity spellings for one finished title: the resolved IMDB flavor and
 * the TMDB one, in the watched-key order (see [WatchedStatusKeys]).
 *
 * Pure, so the both-flavor rule and the `tv`/`show` -> `series` mapping are
 * pinned by a plain JVM test instead of through three activities. A null
 * [imdbId] - an unresolved twin, or a title TMDB holds no IMDB id for - leaves
 * the TMDB flavor alone, which is exactly what the store's own rule does.
 */
internal fun finishedTitleKeys(mediaType: String, tmdbId: Int, imdbId: String?): List<String> =
    listOfNotNull(
        imdbId?.trim()?.takeIf { it.isNotBlank() }?.let { WatchedStatusKeys.key(it, mediaType) },
        WatchedStatusKeys.key(WatchedStatusKeys.tmdbKeyId(tmdbId), mediaType)
    ).distinct()

/** How long the panel waits for the finished title's IMDB flavor. */
internal const val BYW_FINISHED_IMDB_TIMEOUT_MS = 2_500L

/**
 * The finished title's identity, resolved where the picks are.
 *
 * The TMDB flavor needs nothing (the panel is only ever raised with a resolved
 * TMDB id), so the IMDB twin is the one lookup this adds - and it is BOUNDED,
 * because a slow TMDB must never delay the raise: on null, failure or timeout
 * the keys are TMDB-flavor only and the panel opens on time. The store matches
 * by whichever spelling a reading surface has, so an unresolved twin costs
 * nothing but the cross-namespace shortcut until the next write.
 */
internal suspend fun finishedTitleFor(
    context: Context,
    tmdbId: Int,
    mediaType: String,
    title: String?
): FinishedTitle {
    val imdb = withTimeoutOrNull(BYW_FINISHED_IMDB_TIMEOUT_MS) {
        runCatchingCancellable {
            TmdbRepository.getInstance(context).resolveImdbId(tmdbId, mediaType)
        }.getOrNull()
    }
    return FinishedTitle(
        keys = finishedTitleKeys(mediaType, tmdbId, imdb),
        title = title.orEmpty(),
        mediaType = mediaType
    )
}

/**
 * What one panel raise needs: the finished title's identity and its picks.
 *
 * One value rather than two independent locals, because both are resolved in the
 * same IO block before the raise: the thumbs write for [finished], the row
 * renders [picks], and a pair also keeps a `var` written on IO and read on Main
 * out of the three call sites.
 *
 * [finished] is null only when the session has no TMDB id at all - and in that
 * case [picks] is empty too, so no panel is raised and the thumbs row has no
 * identity to exist without.
 */
internal data class BywPanelPlan(
    val finished: FinishedTitle?,
    val picks: List<BywPick>,
    /** Ranked, gated picks past the first row, retained for hide/paging. */
    val pool: List<BywPick> = emptyList()
)

/** Reads the finished episode's director, writer and up to two guests from store. */
internal fun episodePeopleFor(
    parentId: String?,
    season: Int?,
    episode: Int?
): List<BlendPerson> {
    if (parentId.isNullOrBlank() || season == null || episode == null) return emptyList()
    val row = EpisodePanelStore.episode(parentId, season, episode) ?: return emptyList()
    return buildList {
        row.episodeCrew.forEach { credit ->
            if (credit.jobs.any { it.equals("Director", ignoreCase = true) }) {
                add(BlendPerson(credit.id, credit.name, BlendCreditRole.DIRECTOR))
            }
            if (credit.jobs.any { isWriterFamilyJob(it) }) {
                add(BlendPerson(credit.id, credit.name, BlendCreditRole.WRITER))
            }
        }
        row.guestCast
            .filter { !it.character.isNullOrBlank() && !isSelfAppearance(it.character) }
            .take(2)
            .forEach { guest ->
                add(BlendPerson(guest.id, guest.name, BlendCreditRole.GUEST))
            }
    }.distinctBy { it.id }.take(4)
}

/** Builds the full session plan: finished identity, first row and retained pool. */
internal suspend fun buildBywPanelPlan(
    ctx: Context,
    tmdbId: Int,
    mediaType: String,
    title: String?,
    parentId: String?,
    season: Int?,
    episode: Int?,
    kidsMaxAge: Int?
): BywPanelPlan {
    val people = episodePeopleFor(parentId, season, episode)
    val all = buildBecauseYouWatchedPicks(
        ctx = ctx,
        tmdbId = tmdbId,
        mediaType = mediaType,
        kidsMaxAge = kidsMaxAge,
        episodePeople = people,
        takeAll = true
    )
    return BywPanelPlan(
        finished = finishedTitleFor(ctx, tmdbId, mediaType, title),
        picks = all.take(BYW_PICK_COUNT),
        pool = all.drop(BYW_PICK_COUNT)
    )
}

/** Time before the trigger that the in-app engines start warming the BYW plan. */
internal const val BYW_PREFETCH_LEAD_MS = 120_000L

/**
 * Warm point math: the trigger minus the lead, but never before half the file.
 * A resume already past the warm point (but before trigger) warms on this tick.
 */
internal fun bywWarmDue(pos: Long, dur: Long, triggerAt: Long): Boolean =
    dur > 0L && triggerAt > 0L && pos * 2 >= dur && pos >= triggerAt - BYW_PREFETCH_LEAD_MS

/** Stale-plan identity: parent id/type/season/episode only. */
internal fun bywIdentityToken(
    parentId: String?,
    parentType: String?,
    season: Int?,
    episode: Int?
): String = "${parentId.orEmpty()}|${parentType.orEmpty()}|${season ?: -1}|${episode ?: -1}"

/** One retained-pool page: page 0 is the first row, later pages advance by 8. */
internal fun bywPoolPage(
    firstPage: List<BywPick>,
    poolAfterFirst: List<BywPick>,
    pageIndex: Int
): List<BywPick> = if (pageIndex <= 0) {
    firstPage.toList()
} else {
    poolAfterFirst.drop((pageIndex - 1) * BYW_PICK_COUNT).take(BYW_PICK_COUNT)
}

/** AMOLED-aware stand-in for @color/kb_surface (card / artwork fills). */
internal fun playerPanelSurfaceColor(context: Context): Int = when {
    AppPreferences.getAmoledBlack(context) &&
        AppPreferences.getPureBlackSurface(context) -> 0xFF000000.toInt()

    AppPreferences.getAmoledBlack(context) -> 0xFF06080B.toInt()
    else -> ContextCompat.getColor(context, R.color.kb_surface)
}

/** AMOLED-aware stand-in for @color/kb_surface_raised (panel fills). */
internal fun playerPanelRaisedColor(context: Context): Int = when {
    AppPreferences.getAmoledBlack(context) &&
        AppPreferences.getPureBlackSurface(context) -> 0xFF050505.toInt()

    AppPreferences.getAmoledBlack(context) -> 0xFF0D1117.toInt()
    else -> ContextCompat.getColor(context, R.color.kb_surface_raised)
}

/**
 * Re-tints one XML chrome view to the current accent.
 *
 * The player and guide layouts resolve @color/kb_accent at inflation, so a
 * non-default global accent left every accent TextView, progress / seek tint
 * and ImageView tint on the old brass. Views are matched by the colour they
 * already carry rather than by id, so a new accent control is covered without a
 * hand-kept list, and a view that is not accent-coloured is left untouched.
 * Only called when the accent is actually non-default.
 */
internal fun retintAccentView(view: View, accent: Int, xmlAccent: Int) {
    when (view) {
        is TextView -> if (view.currentTextColor == xmlAccent) view.setTextColor(accent)
        is SeekBar -> {
            if (view.progressTintList?.defaultColor == xmlAccent) {
                view.progressTintList = ColorStateList.valueOf(accent)
            }
            if (view.indeterminateTintList?.defaultColor == xmlAccent) {
                view.indeterminateTintList = ColorStateList.valueOf(accent)
            }
            if (view.thumbTintList?.defaultColor == xmlAccent) {
                view.thumbTintList = ColorStateList.valueOf(accent)
            }
        }
        is ProgressBar -> {
            if (view.progressTintList?.defaultColor == xmlAccent) {
                view.progressTintList = ColorStateList.valueOf(accent)
            }
            if (view.indeterminateTintList?.defaultColor == xmlAccent) {
                view.indeterminateTintList = ColorStateList.valueOf(accent)
            }
        }
        is ImageView -> if (view.imageTintList?.defaultColor == xmlAccent) {
            view.imageTintList = ColorStateList.valueOf(accent)
        }
    }
}

/**
 * [retintAccentView] over a whole view tree, for screens the player's own
 * chrome walk does not already traverse (the guide rows, the external-player
 * panel). A no-op when the accent is still the default, so callers can run it
 * unconditionally.
 */
internal fun retintAccentChrome(root: View, context: Context) {
    val xmlAccent = ContextCompat.getColor(context, R.color.kb_accent)
    val accent = themeAccentColor(context)
    if (accent == xmlAccent) return
    retintAccentView(root, accent, xmlAccent)
    if (root is ViewGroup) {
        for (index in 0 until root.childCount) {
            retintAccentChrome(root.getChildAt(index), context)
        }
    }
}

/**
 * Tints the play/pause mark to the current global accent.
 *
 * @drawable/ic_player_play and ic_player_pause carry a fixed brass fill, so
 * the one control a viewer presses most kept the default brass under every
 * other accent: [retintAccentView] only retints an ImageView whose
 * imageTintList already equals the XML accent, and these marks carry no tint
 * list at all. Both players route the button's image through here so the mark
 * tracks the theme - at the default accent this is a no-op (the tint equals
 * the fill), and a flat tint still leaves the glyph's silhouette intact.
 */
internal fun tintPlayPauseIcon(view: ImageView, context: Context) {
    view.imageTintList = ColorStateList.valueOf(themeAccentColor(context))
}

/** Rounded rectangle standing in for the XML shape drawables. */
internal fun roundedPanelDrawable(
    context: Context,
    color: Int,
    radiusDp: Float
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    setColor(color)
    cornerRadius = radiusDp * context.resources.displayMetrics.density
}

/**
 * The in-player guide row's background, built in code so the focus outline
 * follows a non-default global accent.
 *
 * [retintAccentView] retints colours and tint lists, but the row's outline is a
 * stroke inside @drawable/channel_guide_item_bg, and a GradientDrawable's stroke
 * colour cannot be read back to patch it in place. Mirroring the selector here
 * is the reliable way: the focused and selected states keep the XML's accent
 * stroke (2dp / 1dp) at the chosen accent, and every fill goes through the same
 * AMOLED-aware panel colours the player panels use, so the outline and the row
 * body track the theme instead of the fixed brass they inflated with.
 */
internal fun themedGuideRowBackground(context: Context, accent: Int): Drawable {
    val density = context.resources.displayMetrics.density

    fun row(fill: Int, strokeWidthDp: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            setStroke((strokeWidthDp * density).toInt().coerceAtLeast(1), stroke)
            cornerRadius = 10f * density
        }

    val raised = playerPanelRaisedColor(context)
    val surface = playerPanelSurfaceColor(context)
    return StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), row(raised, 2, accent))
        addState(intArrayOf(android.R.attr.state_selected), row(raised, 1, accent))
        addState(
            intArrayOf(),
            row(surface, 1, ContextCompat.getColor(context, R.color.kb_overlay_gradient_mid))
        )
    }
}

/**
 * The control bar button's background, built from the CURRENT theme.
 *
 * @drawable/mpv_control_bg is the background of every control-bar button in both
 * engines, and it is a selector over three STATIC resources: @color/kb_surface
 * and @color/kb_surface_raised (which never follow the AMOLED toggle) and
 * @color/kb_accent (the brass default, not the viewer's accent).
 *
 * The chrome walk rebuilds that selector for the shared bar - but the live
 * overlay's CH / GUIDE buttons live in a block inflated AFTER the walk, so they
 * kept #141A24 plates and a brass focus ring while the shared buttons beside them
 * went pure black and green (field report 2026-11-12). This is the same
 * selector, resolved from the same AMOLED-aware fills the Compose tokens use and
 * the viewer's accent on the ring, so the two read as one bar.
 *
 * Built fresh rather than patched in place: the focused state's 2dp ring is a
 * shape STROKE, and the platform exposes no getter for one to read back.
 */
internal fun themedControlBackground(context: Context): Drawable {
    val density = context.resources.displayMetrics.density

    fun plate(fill: Int, strokeWidthDp: Float, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            setStroke((strokeWidthDp * density).toInt().coerceAtLeast(1), stroke)
            cornerRadius = 10f * density
        }

    return StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_focused),
            plate(playerPanelRaisedColor(context), 2f, themeAccentColor(context))
        )
        addState(
            intArrayOf(),
            plate(
                playerPanelSurfaceColor(context),
                1f,
                ContextCompat.getColor(context, R.color.kb_overlay_gradient_mid)
            )
        )
    }
}

/**
 * The accent button's background (the player's SKIP INTRO / recap control):
 * the accent fill with an optional focus ring, resolved from the CURRENT
 * theme.
 *
 * @drawable/button_accent_bg is a ripple whose content is an accent
 * GradientDrawable, so the chrome walk ([retintPlayerChromeView]) re-tints it -
 * but its FOCUSED twin was a LAYER-LIST, which the walk (matching a
 * GradientDrawable's own fill) cannot rebuild. A focused SKIP INTRO therefore
 * kept the default brass under every other accent, exactly like the pill
 * chips - and that twin has since been deleted, because this function is the
 * only thing that ever drew it. Built here, the fill and ring follow
 * [themeAccentColor], and the unfocused state keeps the XML's press flash.
 */
internal fun accentButtonBackground(context: Context, focused: Boolean): Drawable {
    val density = context.resources.displayMetrics.density
    val body = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor((themeAccentColor(context) and 0x00FFFFFF) or (0x2E shl 24))
        cornerRadius = 999f * density
        if (focused) {
            setStroke(
                (2f * density).toInt().coerceAtLeast(1),
                ContextCompat.getColor(context, R.color.kb_text_hi)
            )
        }
    }
    if (focused) return body
    // The XML's press flash (@color/kb_void), kept on the unfocused state.
    val mask = roundedPanelDrawable(context, 0xFF000000.toInt(), 999f)
    return RippleDrawable(
        ColorStateList.valueOf(ContextCompat.getColor(context, R.color.kb_void)),
        body,
        mask
    )
}

/**
 * The background of the screen the player's INFO button brings up: the same
 * accent hairline and 16dp corners the XML shape carried, but with an OPAQUE,
 * theme-aware fill.
 *
 * The old @drawable/info_panel_bg was translucent (#CC10141B), which is wrong
 * on the one surface that is meant to be read: it sits over the player's own
 * translucent overlay gradient, so the two washed into each other and the rails
 * behind them showed through the codec lines. Both players use this - the main
 * player's info screen and the MPV engine's own readout panel, which takes this
 * fill in its own activity the same way - so the two engines' info looks the
 * same and both follow the AMOLED / pure-black toggles instead of a fixed panel
 * color.
 */
internal fun infoPanelDrawable(context: Context): GradientDrawable =
    roundedPanelDrawable(
        context,
        playerPanelRaisedColor(context),
        24f
    ).apply {
        // One neutral hairline, matching the modernize dialog plate; the info
        // panel stays solid for codec-text legibility.
        setStroke(
            context.resources.displayMetrics.density.toInt().coerceAtLeast(1),
            0x2E8891A0
        )
    }

/**
 * The credits panel's fill with its top-right corner cut away.
 *
 * The end-credits arrangement shrinks the video (the credits themselves) into
 * the top-right corner and spreads the recommendations across the screen. That
 * video is a SurfaceView - a separate surface UNDER the activity's own views -
 * so anything the panel paints over its corner hides the credits outright. The
 * panel therefore cannot simply be drawn full width with the video sitting on
 * top of it; cutting the notch out of the fill is what lets the two share the
 * top of the screen. The header stops short of the notch, and the pick row
 * below it still gets the whole width - which is the point of moving the video
 * out of the bottom-right, where it used to sit under the row.
 *
 * One path, so the panel keeps its rounded corners everywhere except where the
 * notch meets the top edge.
 */
private class NotchedPanelDrawable(
    fillColor: Int,
    private val radiusPx: Float,
    private val notchWidthPx: Int,
    private val notchHeightPx: Int
) : Drawable() {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val silhouette = Path()
    private val corner = Path()
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty || notchWidthPx <= 0 || notchHeightPx <= 0) return
        rect.set(
            bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.right.toFloat(), bounds.bottom.toFloat()
        )
        silhouette.reset()
        silhouette.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
        rect.set(
            (bounds.right - notchWidthPx).toFloat(), bounds.top.toFloat(),
            bounds.right.toFloat(), (bounds.top + notchHeightPx).toFloat()
        )
        corner.reset()
        corner.addRect(rect, Path.Direction.CW)
        silhouette.op(corner, Path.Op.DIFFERENCE)
        canvas.drawPath(silhouette, fill)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(0, 0, bounds.width(), bounds.height(), radiusPx)
    }
}

/** The credits panel's fill, notched for the shrunk video's corner. */
internal fun creditsPanelDrawable(
    context: Context,
    color: Int,
    notchWidthPx: Int,
    notchHeightPx: Int
): Drawable = NotchedPanelDrawable(
    fillColor = color,
    radiusPx = 16f * context.resources.displayMetrics.density,
    notchWidthPx = notchWidthPx,
    notchHeightPx = notchHeightPx
)

/**
 * The stroke width of the poster's focus ring, in dp.
 *
 * The pills' own focused stroke: a focused pill is `playerPanelRaisedColor`
 * with a 2dp ring (see `pillChipBackground` in PillPanelUi), so the poster
 * echoes the pill's weight rather than inventing a second focus style beside
 * it.
 */
internal const val BYW_POSTER_OUTLINE_DP = 2

/**
 * The ring a focused card's POSTER wears (spec 2026-11-30, BYW panel).
 *
 * One focus language: the accent the pills' focused stroke uses, at the pills'
 * own 2dp weight, following the poster's saved corner radius so the ring sits on
 * the artwork's edge rather than on a second, invented shape. Painted as a
 * FOREGROUND - never as the frame's background, which the theme pass re-tints,
 * and never as a size, margin or scale change - so the credits fit pass and the
 * card widths cannot move when it appears.
 *
 * CENTRED on the artwork's edge, and not inset inside it. The `GradientDrawable`
 * centres its stroke on the shape's outline, so half of the 2dp band lies over
 * the poster's outermost pixel and half on the frame behind it; the card's frame
 * therefore no longer clips (the artwork clips itself, see [build]), which is
 * what lets that outer half paint. The season chip's half-stroke inset (see
 * SeasonChipStyle.ring) was copied here first, and the field read the result as
 * the ring not being on the poster at all - "it floats around the poster, it's
 * smaller than the actual poster" (2026-12-03) - because a ring drawn a stroke
 * INSIDE the artwork's edge on a bright poster is a line the artwork appears to
 * extend past on every side. The chip's own ring is still NOT reused: it is 3dp
 * at a chip's 10dp corners in a contrast-picked colour, which is a chip's
 * language, not the pills' this panel is echoing.
 */
internal fun bywPosterFocusOutline(context: Context): Drawable {
    val density = context.resources.displayMetrics.density
    val strokePx = (BYW_POSTER_OUTLINE_DP * density).toInt().coerceAtLeast(1)
    return GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(android.graphics.Color.TRANSPARENT)
        cornerRadius = posterEdgeRadiusPx(context)
        setStroke(strokePx, themeAccentColor(context))
    }
}

/**
 * The credits recommendation panel: the pick row, the featured strip under it,
 * and the focus rules that tie the two together.
 *
 * Focus deliberately lives on the PLAY / DETAILS pills and never on the card
 * itself. A focusable card swallowed the D-pad: stepping through the row landed
 * on whole posters (which lit the poster up and read as "the card is the
 * button"), the featured strip never changed because only the pills report
 * focus, and OK on a card opened DETAILS no matter which half of the card the
 * user thought they were on. Only the two pills take focus now, and both of them
 * drive the strip.
 *
 * What the cards DO carry is paint: while either pill of a card holds focus,
 * that card's poster wears the pills' own accent ring as a foreground
 * (spec 2026-11-30, [bywPosterFocusOutline]), so a row of posters says which
 * one the focused pill belongs to. The ring is per card, it is a foreground
 * rather than a size or a margin, and nothing about it is focusable.
 *
 * The header carries the second thing a viewer can press: the Like / Dislike pair
 * for the JUST-FINISHED title (see [FinishedTitle]), directly under the title and
 * above the pick row. Thumbs on the picks were rejected - a thumb on a title the
 * viewer has never played is a pre-judgment, not taste, and the blend consumes a
 * like as evidence about a title that was watched - so the pair belongs to the
 * one title in the room that just finished. The thumbs are focusable stops of
 * their own and never change the pills-only rule: no card gains a focusable, and
 * neither thumb drives the featured strip (the strip is about the focused PICK).
 */
internal class BecauseYouWatchedUi(
    private val host: ComponentActivity,
    private val panel: LinearLayout,
    private val title: TextView,
    private val row: LinearLayout,
    private val surfaceColor: () -> Int,
    private val raisedColor: () -> Int,
    private val applyPill: (TextView, Boolean, Boolean) -> Unit,
    private val scope: () -> CoroutineScope?,
    private val onPlay: (BywPick, String) -> Unit,
    private val onDetails: (BywPick, String) -> Unit,
    /** HDR-dim alpha for the panel's own toasts; 1f outside a dimmed player. */
    private val toastAlpha: () -> Float = { 1f }
) {

    private val density = host.resources.displayMetrics.density

    private fun dp(value: Int): Int = (value * density).toInt()

    /**
     * Live view refs + mutable imdb id for one card in the row.
     *
     * [posterFrame], [nameView] and [reasonView] are here for the credits fit
     * pass (see [fitCreditsPanel]): an overflowing credits panel shrinks the
     * posters and their captions IN PLACE. Rebuilding a card would move focus
     * off the pill being pressed, so the pass only ever mutates these views'
     * own params.
     */
    private class CardRefs(
        val cardView: View,
        val posterFrame: View,
        val buttons: View,
        val playPill: TextView,
        val detailsPill: TextView,
        val nameView: TextView,
        val reasonView: TextView?,
        val metaView: TextView?,
        val badge: ImageView?,
        val pick: BywPick,
        var imdbId: String?
    )

    private class StopRefs(
        val frame: View,
        val labelView: TextView,
        val pill: TextView
    )

    /**
     * Per-pick metadata fetched alongside the logo pass: the featured strip's
     * meta line, the cards' compact line, and the description / backdrop the
     * ranking tiers could not supply (franchise and credits candidates carry
     * neither of their own).
     */
    private class PickMeta(
        val metaLine: String?,
        val cardLine: String?,
        val overview: String?,
        val backdropUrl: String?
    )

    /** A8: BYW identity is mediaType+id everywhere, so same-id movie and series coexist. */
    private data class BywKey(val id: Int, val mediaType: String)

    private fun BywPick.key(): BywKey = BywKey(tmdbId, type.trim().lowercase(java.util.Locale.US))

    private val cards = mutableMapOf<BywKey, CardRefs>()
    private val metaCache = mutableMapOf<BywKey, PickMeta>()
    private val logoCache = mutableMapOf<BywKey, String>()
    private val pills = mutableListOf<Pair<TextView, Boolean>>()
    private var featured: BywKey? = null

    // Retained pool and paging/hide state (spec Batch B/D).
    private var pendingPool: List<BywPick> = emptyList()
    private val firstPage = mutableListOf<BywPick>()
    private val poolAfterFirst = mutableListOf<BywPick>()
    private var pageIndex = 0
    private var rebuildingPage = false
    private var focusTargetIndex = 0
    private var focusTargetDetails = false
    private var showBackStop = false
    private var currentPicks: List<BywPick> = emptyList()
    private var libraryJob: Job? = null
    private var menuPopup: PopupWindow? = null
    private val stops = mutableListOf<StopRefs>()

    /** The finished title THIS raise writes for; null while the panel is down. */
    private var finishedTitle: FinishedTitle? = null

    /** The signal the thumbs are painting, as the store last answered. */
    private var tasteSignal: String? = null

    /** The taste row and its two thumbs; built once, kept for the panel's life. */
    private var tasteRow: LinearLayout? = null
    private var likeThumb: ImageView? = null
    private var dislikeThumb: ImageView? = null

    /**
     * How far the credits fit pass has shrunk this raise's panel (see
     * [fitCreditsPanel]). Monotonic within a raise: [build] resets it to 0 at
     * the full sizes, and the pass only ever moves DOWN a level.
     */
    private var fitLevel = BYW_FIT_LEVEL_FULL

    /**
     * The collector that repaints the thumbs whenever the store changes - a press
     * here, a press on the title's Detail page, a row in a poster menu. One per
     * raise, cancelled in [hide].
     */
    private var tasteJob: Job? = null

    /**
     * The end-credits arrangement, from [setCreditsLayout]: how far the header
     * stops short of the shrunk video's corner, how tall that corner is, and the
     * row's own top margin before the clearance pass below touched it.
     */
    private var creditsInsetPx = 0
    private var creditsNotchPx = 0
    private var creditsRowBaseMargin: Int? = null

    init {
        // The row is rebuilt on every show, so its artwork is polished from a
        // layout pass instead of once at build time - which is also what runs
        // after the theme has re-tinted those very views. The same pass keeps
        // the row clear of the video's notch.
        val onLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (isVisible) polish()
            keepRowClearOfNotch()
            // After the clearance pass, never before it: that pass only ever ADDS
            // margin (so it can grow the panel), and the fit pass measures what
            // is actually on screen, not what it hoped to save.
            fitCreditsPanel()
        }
        panel.addOnLayoutChangeListener(onLayout)
        row.addOnLayoutChangeListener(onLayout)
    }

    val isVisible: Boolean
        get() = panel.visibility == View.VISIBLE

    fun hasFocus(): Boolean = panel.hasFocus()

    /**
     * True when this raise carries a visible thumbs row - i.e. when the panel has
     * something for a vertical press to reach above the pick row.
     *
     * The HOSTS ask this before letting UP/DOWN through to the view tree (see
     * the two players' `dispatchKeyEvent`). Visibility is the test, not thumb
     * existence: both thumbs are built once and kept for the panel's life, so
     * they are non-null even on a raise with no identity, where the row is GONE
     * and focus search would skip the thumbs and walk out of the panel instead.
     * [ensureTasteRow] re-sets the row's visibility from the finished title on
     * every [show], so this is exact for every raise.
     */
    val hasTasteRow: Boolean
        get() = tasteRow?.visibility == View.VISIBLE

    /**
     * Raises the panel for [titleText], with [finished] as the title the thumbs
     * write for.
     *
     * [finished] is the identity resolved alongside the picks (see
     * [BywPanelPlan]); null means the session had no TMDB id, in which case no
     * panel is raised at all and this is only ever reached with an identity. The
     * row is inserted BEFORE the featured strip can be, because the strip is
     * built on the first pick and lands at its own index - a row added later
     * would sit under the strip instead of under the title.
     */
    fun show(titleText: String?, finished: FinishedTitle? = null) {
        finishedTitle = finished
        title.text = titleText?.takeIf { it.isNotBlank() } ?: host.getString(R.string.byw_this_title)
        ensureTasteRow()
        applyTheme()
        panel.visibility = View.VISIBLE
        observeTaste()
        observeLibrary()
    }

    fun hide() {
        // Nothing may paint or write for a title the panel is no longer showing:
        // the identity and the collector go with the raise, so a stale collector
        // can never repaint (or a press write) for the previous session's title.
        menuDismissFocus = null
        dismissActionMenu()
        tasteJob?.cancel()
        tasteJob = null
        libraryJob?.cancel()
        libraryJob = null
        finishedTitle = null
        panel.visibility = View.GONE
    }

    /** Sets the retained pool; hosts call this before build() on a new raise. */
    fun setPool(pool: List<BywPick>) {
        pendingPool = pool.toList()
    }

    /**
     * The clear logo the featured strip is showing for [pick], for the result
     * handoff: the wordmark the per-pick fetch landed, or null when it landed
     * none (the strip then draws nothing, and so does the player's splash).
     */
    fun clearLogoFor(pick: BywPick): String? = logoCache[pick.key()]

    /**
     * The backdrop the featured strip is showing for [pick], for the result
     * handoff.
     *
     * The fetched detail's backdrop first, then the pick's own - the strip's
     * chain. It stops there on purpose: the strip's last-resort poster is not a
     * backdrop, and the player already falls back to the item poster when none
     * arrives, so handing one over as a backdrop would only get it cropped as
     * one.
     */
    fun backdropFor(pick: BywPick): String? =
        metaCache[pick.key()]?.backdropUrl ?: pick.backdropUrl

    /**
     * Parks focus on the first pick in the credits row. The panel owns LEFT/RIGHT
     * while it is up, but focus is not always inside it by then: the row is built
     * a beat after the panel opens, and a skip prompt hands focus back to the
     * video surface when it hides. The activity calls this on the first
     * horizontal press so the pick pills can actually be reached. False when
     * there is nothing focusable yet, which leaves the press alone.
     */
    fun focusFirst(): Boolean {
        val queue = ArrayDeque<View>()
        queue.add(row)
        while (queue.isNotEmpty()) {
            val view = queue.removeFirst()
            if (view !== row && view.isFocusable && view.visibility == View.VISIBLE) {
                return view.requestFocus()
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) queue.add(view.getChildAt(index))
            }
        }
        return false
    }

    // --- the thumbs for the finished title ---------------------------------

    /**
     * Inserts the taste row - the Like / Dislike pair for the finished title -
     * into the header, directly under the title and above the pick row.
     *
     * Idempotent, and built once for the panel's lifetime the way the featured
     * strip is: [build] rebuilds the PICKS and must never touch this row, whose
     * thumbs belong to no pick. THE STRIP'S INDEX MOVES WITH IT (see
     * [FEATURED_STRIP_INDEX]) - a row added at index 2 while the strip also
     * inserts at 2 puts the strip above the thumbs and breaks the header order.
     *
     * The row is MATCH_PARENT with a top margin, so [applyHeaderInset] can hold
     * it clear of the shrunk credits video exactly like the title and the strip.
     */
    private fun ensureTasteRow() {
        val rowVisibility = if (finishedTitle != null) View.VISIBLE else View.GONE
        tasteRow?.let { row ->
            row.visibility = rowVisibility
            return
        }
        panel.findViewWithTag<View>(TAG_TASTE_ROW)?.let { existing ->
            tasteRow = existing as? LinearLayout
            likeThumb = existing.findViewWithTag(TAG_TASTE_LIKE)
            dislikeThumb = existing.findViewWithTag(TAG_TASTE_DISLIKE)
            existing.visibility = rowVisibility
            return
        }

        val like = thumbView(up = true)
        val dislike = thumbView(up = false)
        // LEFT/RIGHT is pinned by id instead of left to the geometric focus
        // search across the scroll view boundary, the way PillPanelUi pins its
        // stepper pads. DOWN is wired in [build], where the first card's pills
        // exist, and UP from a pill is wired there too.
        like.nextFocusRightId = dislike.id
        dislike.nextFocusLeftId = like.id

        val row = LinearLayout(host).apply {
            tag = TAG_TASTE_ROW
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            addView(like)
            addView(dislike)
        }
        row.visibility = rowVisibility
        panel.addView(
            row,
            TASTE_ROW_INDEX,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )
        tasteRow = row
        likeThumb = like
        dislikeThumb = dislike
    }

    /**
     * One thumb: a 36x28 plate with an 18dp glyph (dp(9) / dp(5) padding),
     * focusable and touch-focusable exactly like the card pills.
     *
     * The meaning is in the content description as well as the glyph - the mark
     * alone never says which thumb it is - and the press writes through the store
     * (see [pressThumb]). Nothing here requests focus: the panel's initial focus
     * stays on the first card's PLAY pill, and [focusFirst] walks the pick row
     * only, so the header is invisible to it.
     *
     * UP from a thumb is pinned to the thumb itself: the row is the TOP of the
     * panel's vertical chain, and without this the press ran the geometric focus
     * search, which walked out onto the controls overlay / seek bar underneath
     * and took the D-pad away from the panel. A self-pinned UP keeps focus where
     * it is, which is what lets the activities let vertical presses through at
     * all (see `BecauseYouWatchedUi.hasTasteRow`). Set here because this is the
     * thumbs' only constructor, so the trap survives every raise that reuses them.
     */
    private fun thumbView(up: Boolean): ImageView = ImageView(host).apply {
        tag = if (up) TAG_TASTE_LIKE else TAG_TASTE_DISLIKE
        id = View.generateViewId()
        val phone = !com.kennyb1201.kbstream.FormFactor.isTv
        layoutParams = LinearLayout.LayoutParams(
            if (phone) dp(48) else dp(36),
            if (phone) dp(48) else dp(28)
        ).apply {
            if (up) marginEnd = dp(8)
        }
        setPadding(dp(9), dp(5), dp(9), dp(5))
        scaleType = ImageView.ScaleType.FIT_CENTER
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
        // The chain's top end: UP from a thumb is a no-op.
        nextFocusUpId = id
        if (up) {
            setImageResource(R.drawable.ic_detail_thumb_up_outline)
            contentDescription = host.getString(R.string.byw_like)
        } else {
            setImageResource(R.drawable.ic_detail_thumb_down_outline)
            contentDescription = host.getString(R.string.byw_dislike)
        }
        setOnClickListener { pressThumb(if (up) TasteSignals.LIKE else TasteSignals.DISLIKE) }
        setOnFocusChangeListener { view, hasFocus ->
            applyThumbLook(host, view as ImageView, active = isThumbActive(up), focused = hasFocus)
        }
    }

    /**
     * One thumb's look: the panel's one pill background for its state, and the
     * glyph that state owns.
     *
     * The BACKGROUND is the state - accent fill when the signal is this thumb's,
     * the raised fill plus accent ring when focused, the surface fill otherwise
     * ([pillChipBackground] is the same function the PLAY / DETAILS pills wear) -
     * and there is deliberately no image tint, because the drawables carry their
     * own baked fill (the Detail row's rule). Which thumb this is comes from the
     * view's own tag, so both thumbs take the same call.
     */
    private fun applyThumbLook(
        context: Context,
        view: ImageView,
        active: Boolean,
        focused: Boolean
    ) {
        view.background = pillChipBackground(context, selected = active, focused = focused)
        val up = view.tag == TAG_TASTE_LIKE
        view.setImageResource(
            when {
                up && active -> R.drawable.ic_detail_thumb_up_filled
                up -> R.drawable.ic_detail_thumb_up_outline
                active -> R.drawable.ic_detail_thumb_down_filled
                else -> R.drawable.ic_detail_thumb_down_outline
            }
        )
        // The active plate is the accent fill. Its mark stays near-white (the
        // same kb_text_hi the baked glyphs use) so the pressed thumb is legible
        // at TV distance; the old kb_void tint drew a black glyph on the fill
        // and was hard to see against it (field 2026-12-29). The unselected
        // plate keeps the baked mark on the raised / surface fill, where it reads.
        view.imageTintList = if (active) {
            ColorStateList.valueOf(ContextCompat.getColor(context, R.color.kb_text_hi))
        } else {
            null
        }
    }

    /** True when [up]'s thumb is the one the painted signal belongs to. */
    private fun isThumbActive(up: Boolean): Boolean =
        tasteSignal == if (up) TasteSignals.LIKE else TasteSignals.DISLIKE

    /**
     * Paints both thumbs from the store's answer (null = this title carries no
     * signal).
     *
     * Called on show, on every store version change, after a press, and from
     * [applyTheme] - never from a press's own intent, so a write that did not
     * persist is never painted as one that did.
     */
    private fun paintThumbs(signal: String?) {
        tasteSignal = signal
        val like = likeThumb ?: return
        val dislike = dislikeThumb ?: return
        applyThumbLook(host, like, active = signal == TasteSignals.LIKE, focused = like.isFocused)
        applyThumbLook(
            host,
            dislike,
            active = signal == TasteSignals.DISLIKE,
            focused = dislike.isFocused
        )
        like.contentDescription = if (signal == TasteSignals.LIKE) {
            host.getString(R.string.byw_liked)
        } else {
            host.getString(R.string.byw_like)
        }
        dislike.contentDescription = if (signal == TasteSignals.DISLIKE) {
            host.getString(R.string.byw_disliked)
        } else {
            host.getString(R.string.byw_dislike)
        }
    }

    /**
     * Starts this raise's live repaint: one read now, so the panel opens already
     * painted, then the store's own version flow - a thumb pressed on the title's
     * Detail page, or in a poster menu, flips these thumbs without a revisit.
     *
     * The read happens off the main thread (the store has a blob to parse), and
     * the job dies with the raise, so no collector outlives the panel it belongs
     * to.
     */
    /** Repaints badges and TalkBack suffixes whenever a library write lands. */
    private fun observeLibrary() {
        libraryJob?.cancel()
        libraryJob = scope()?.launch {
            snapshotFlow { LibraryAdds.revision }.collectLatest {
                withContext(Dispatchers.Main) {
                    cards.values.forEach { refs ->
                        paintLibraryBadge(refs)
                        updatePillDescriptions(refs)
                    }
                }
            }
        }
    }

    private fun libraryTargetFor(pick: BywPick, imdbId: String?): LibraryAddTarget {
        val rawImdb = imdbId ?: pick.imdbId ?: cards[pick.key()]?.imdbId
        val imdb = rawImdb?.takeIf { it.isNotBlank() && !it.startsWith("tmdb:") }
        return LibraryAddTarget(
            mediaType = pick.type,
            imdbId = imdb,
            tmdbId = pick.tmdbId,
            title = pick.name,
            year = pick.year,
            posterUrl = pick.posterUrl
        )
    }

    private fun paintLibraryBadge(refs: CardRefs) {
        val badge = refs.badge ?: return
        val inList = runCatching {
            LibraryAdds.inMyList(host, libraryTargetFor(refs.pick, refs.imdbId))
        }.getOrDefault(false)
        if (!inList) {
            badge.visibility = View.GONE
            return
        }
        val accent = themeAccentColor(host)
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
            setStroke(dp(1), ContextCompat.getColor(host, R.color.kb_void))
        }
        badge.visibility = View.VISIBLE
    }

    private fun updatePillDescriptions(refs: CardRefs) {
        val reason = refs.pick.reason?.render(host)?.takeIf { it.isNotBlank() }
        val inList = runCatching {
            LibraryAdds.inMyList(host, libraryTargetFor(refs.pick, refs.imdbId))
        }.getOrDefault(false)
        val suffix = if (inList) host.getString(R.string.byw_talkback_in_list) else ""
        val playBase = if (reason != null) {
            host.getString(R.string.byw_talkback_play, refs.pick.name, reason)
        } else {
            host.getString(R.string.action_play) + " " + refs.pick.name
        }
        val detailsBase = if (reason != null) {
            host.getString(R.string.byw_talkback_details, refs.pick.name, reason)
        } else {
            host.getString(R.string.public_lists_details) + " " + refs.pick.name
        }
        refs.playPill.contentDescription = playBase + suffix
        refs.detailsPill.contentDescription = detailsBase + suffix
    }

    private fun pageItems(index: Int): List<BywPick> =
        bywPoolPage(firstPage, poolAfterFirst, index)

    private fun rebuildCurrentPage() {
        rebuildingPage = true
        try {
            build(pageItems(pageIndex))
        } finally {
            rebuildingPage = false
        }
    }

    private fun showNextPage() {
        val next = pageItems(pageIndex + 1)
        if (next.isEmpty()) return
        pageIndex += 1
        showBackStop = true
        focusTargetIndex = 0
        focusTargetDetails = false
        rebuildCurrentPage()
    }

    private fun showFirstPage() {
        pageIndex = 0
        showBackStop = false
        focusTargetIndex = 0
        focusTargetDetails = false
        rebuildCurrentPage()
    }

    private fun buildStopTile(
        labelRes: Int,
        tag: String,
        onClick: () -> Unit
    ): Pair<View, TextView> {
        val card = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(CARD_SIDE_PADDING_DP), dp(4), dp(CARD_SIDE_PADDING_DP), dp(8))
            this.tag = tag
        }
        val frame = FrameLayout(host).apply {
            layoutParams = LinearLayout.LayoutParams(
                dp(POSTER_FULL_WIDTH_DP),
                dp(POSTER_FULL_HEIGHT_DP)
            )
            background = posterEdgeBackground(host, surfaceColor())
        }
        val glyph = TextView(host).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            text = if (tag == TAG_MORE_STOP) "›" else "‹"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(themeAccentColor(host))
        }
        frame.addView(glyph)
        card.addView(frame)
        val pill = TextView(host).apply {
            text = host.getString(labelRes)
            textSize = PILL_TEXT_PX
            id = View.generateViewId()
            isFocusable = true
            isFocusableInTouchMode = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(POSTER_FULL_WIDTH_DP)
            setPadding(dp(PILL_PADDING_DP), dp(4), dp(PILL_PADDING_DP), dp(4))
            setTextColor(ContextCompat.getColor(host, R.color.kb_text_hi))
            nextFocusDownId = id
            nextFocusUpId = likeThumb?.id ?: id
            nextFocusLeftId = id
            nextFocusRightId = id
            ensurePhoneTouchTarget(this)
        }
        applyPill(pill, false, false)
        pill.setOnClickListener { onClick() }
        pill.setOnFocusChangeListener { v, hasFocus ->
            applyPill(v as TextView, false, hasFocus)
        }
        card.addView(pill)
        stops.add(StopRefs(frame = frame, labelView = pill, pill = pill))
        return card to pill
    }

    private fun hidePick(pick: BywPick, keepDetails: Boolean) {
        val slot = currentPicks.indexOfFirst { it.key() == pick.key() }.coerceAtLeast(0)
        val rawImdb = pick.imdbId ?: cards[pick.key()]?.imdbId
        val imdb = rawImdb?.takeIf { it.startsWith("tt") }
        val hostScope = scope()
        if (hostScope == null) {
            HiddenTitles.hide(
                host, pick.name, pick.type, pick.posterUrl,
                listOf("tmdb:${pick.tmdbId}", imdb), pick.year
            )
        } else {
            hostScope.launch {
                withContext(Dispatchers.IO) {
                    HiddenTitles.hide(
                        host, pick.name, pick.type, pick.posterUrl,
                        listOf("tmdb:${pick.tmdbId}", imdb), pick.year
                    )
                }
            }
        }
        if (pageIndex == 0) {
                            val at = firstPage.indexOfFirst { it.key() == pick.key() }
            if (at >= 0) {
                firstPage.removeAt(at)
                if (poolAfterFirst.isNotEmpty()) {
                    firstPage.add(at.coerceAtMost(firstPage.size), poolAfterFirst.removeAt(0))
                }
            }
        } else {
            val global = (pageIndex - 1) * BYW_PICK_COUNT + slot
            if (global in poolAfterFirst.indices) poolAfterFirst.removeAt(global)
        }
        val next = pageItems(pageIndex)
        if (next.isEmpty()) {
            if (pageIndex > 0) {
                pageIndex -= 1
                showBackStop = pageIndex > 0
                focusTargetIndex = 0
                focusTargetDetails = keepDetails
                rebuildCurrentPage()
            } else {
                hide()
            }
            return
        }
        focusTargetIndex = slot.coerceAtMost(next.lastIndex)
        focusTargetDetails = keepDetails
        rebuildCurrentPage()
    }

    private fun dismissActionMenu() {
        val popup = menuPopup ?: return
        menuPopup = null
        popup.dismiss()
    }

    private fun showActionMenu(pick: BywPick, anchor: View, returnFocus: View) {
        dismissActionMenu()
        val focusDetails = returnFocus === cards[pick.key()]?.detailsPill
        val target = libraryTargetFor(pick, cards[pick.key()]?.imdbId)
        val inList = runCatching { LibraryAdds.inMyList(host, target) }.getOrDefault(false)
        val density = host.resources.displayMetrics.density
        val screenWidth = host.resources.displayMetrics.widthPixels
        val menuWidth = minOf(dp(280), (screenWidth - dp(32)).coerceAtLeast(dp(160)))
        val content = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = ViewGroup.LayoutParams(menuWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
            background = GradientDrawable().apply {
                cornerRadius = 14f * density
                setColor(playerPanelRaisedColor(host))
                setStroke(dp(1), themeAccentColor(host) and 0x00FFFFFF or (0x66 shl 24))
            }
        }
        val header = TextView(host).apply {
            text = pick.name
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(themeAccentColor(host))
            setPadding(dp(10), dp(6), dp(10), dp(8))
            maxWidth = menuWidth - dp(36)
        }
        content.addView(header)
        val labels = buildList {
            add(host.getString(R.string.byw_not_interested) to { notInterested(pick, focusDetails) })
            add(
                host.getString(
                    if (inList) R.string.detail_remove_from_my_list
                    else R.string.detail_add_to_my_list
                ) to {
                    libraryToggle(pick, target)
                }
            )
        }
        val rowViews = mutableListOf<TextView>()
        labels.forEachIndexed { index, (label, action) ->
            val row = TextView(host).apply {
                id = View.generateViewId()
                text = label
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = true
                isFocusableInTouchMode = true
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(11), dp(14), dp(11))
                setTextColor(ContextCompat.getColor(host, R.color.kb_text_hi))
            }
            row.setOnClickListener {
                menuDismissFocus = returnFocus
                dismissActionMenu()
                action()
            }
            row.setOnFocusChangeListener { v, hasFocus ->
                applyPill(v as TextView, false, hasFocus)
            }
            rowViews.add(row)
            content.addView(row)
        }
        rowViews.forEachIndexed { index, row ->
            row.nextFocusUpId = rowViews.getOrNull(index - 1)?.id ?: row.id
            row.nextFocusDownId = rowViews.getOrNull(index + 1)?.id ?: row.id
        }
        val popup = PopupWindow(
            content,
            menuWidth,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
            elevation = dp(12).toFloat()
            setOnDismissListener {
                menuPopup = null
                val back = menuDismissFocus
                menuDismissFocus = null
                back?.post {
                    if (panel.visibility == View.VISIBLE && back.isAttachedToWindow && back.isShown) {
                        parkFocus(back)
                    }
                }
            }
        }
        menuPopup = popup
        runCatching {
            // Position the menu inside the visible display frame. showAsDropDown
            // put it below the card and left the last row past the screen edge
            // when the card sat near the bottom (field 2026-12-29). Measure the
            // content first, then flip above the anchor when below has no room.
            content.measure(
                View.MeasureSpec.makeMeasureSpec(menuWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val menuHeight = content.measuredHeight
            val frame = Rect()
            anchor.getWindowVisibleDisplayFrame(frame)
            if (frame.isEmpty) {
                frame.set(0, 0, screenWidth, host.resources.displayMetrics.heightPixels)
            }
            val location = IntArray(2)
            anchor.getLocationOnScreen(location)
            val gap = dp(4)
            val below = location[1] + anchor.height + gap
            val above = location[1] - menuHeight - gap
            val y = when {
                below + menuHeight <= frame.bottom -> below
                above >= frame.top -> above
                else -> below.coerceIn(
                    frame.top,
                    (frame.bottom - menuHeight).coerceAtLeast(frame.top)
                )
            }
            val x = location[0].coerceIn(
                frame.left,
                (frame.right - menuWidth).coerceAtLeast(frame.left)
            )
            popup.showAtLocation(anchor, Gravity.TOP or Gravity.START, x, y)
            rowViews.firstOrNull()?.let { parkFocus(it) }
        }.onFailure {
            menuPopup = null
            parkFocus(returnFocus)
        }
    }

    private var menuDismissFocus: View? = null

    private fun notInterested(pick: BywPick, focusDetails: Boolean) {
        hidePick(pick, focusDetails)
    }

    private fun libraryToggle(pick: BywPick, target: LibraryAddTarget) {
        val wasSaved = runCatching { LibraryAdds.inMyList(host, target) }.getOrDefault(false)
        LibraryAdds.toggle(host, target) { nowSaved ->
            val changed = nowSaved != wasSaved
            val messageRes = when {
                changed && nowSaved -> R.string.library_picker_added
                changed -> R.string.library_picker_removed
                wasSaved -> R.string.library_picker_remove_failed
                else -> R.string.library_picker_add_failed
            }
            showPillToast(host, host.getString(messageRes), alpha = toastAlpha())
        }
    }

    private fun observeTaste() {
        tasteJob?.cancel()
        tasteJob = null
        val finished = finishedTitle ?: return
        tasteJob = scope()?.launch {
            refreshThumbs(finished)
            TasteSignals.version.collectLatest { refreshThumbs(finished) }
        }
    }

    /** One read of the store, then a repaint on the main thread. */
    private suspend fun refreshThumbs(finished: FinishedTitle) {
        val signal = withContext(Dispatchers.IO) { readSignal(finished) }
        withContext(Dispatchers.Main) { paintThumbs(signal) }
    }

    /**
     * The store's answer for the finished title.
     *
     * No year: the identity is the id pair (both flavors), and the store's name
     * fallback exists for surfaces that have no id at all.
     *
     * The painted read goes through [TasteAdds.paintedSignal], the same one
     * Detail's row uses: a title favorited on Bingecat's website opens the
     * panel's thumbs lit, and a press on it is the clear the viewer sees.
     */
    private fun readSignal(finished: FinishedTitle): String? = TasteAdds.paintedSignal(
        context = host,
        mediaType = finished.mediaType,
        title = finished.title,
        year = null,
        ids = finished.storeIds
    )

    /**
     * A thumb press: the pressed thumb decides the next signal (the active one
     * clears it, the other flips it), the store answers, and the thumbs repaint
     * from ITS answer - the bookmark toggle's rule, so a press can never claim a
     * signal that did not persist.
     *
     * A press is INERT to everything else in the player, and that is pinned by
     * omission here: no countdown field, handler or runnable is touched (the Up
     * Next countdown belongs to a different panel, and none is running under this
     * one), no dismiss flag is set, the session is neither finished nor handed
     * back, playback is not paused or seeked, credits mode is not entered or left,
     * the picks are not rebuilt, the featured strip does not move, and focus stays
     * on the pressed thumb (the view is never removed, so there is nothing to hand
     * focus back to).
     */
    private fun pressThumb(pressed: String) {
        val finished = finishedTitle ?: return
        // Named apart from the scope accessor this reads: a local called `scope`
        // would shadow it for everything below.
        val hostScope = scope() ?: return
        hostScope.launch {
            // The same one write path as the poster menus' rows and Detail's own
            // row (see TasteAdds), so a thumb here reaches BingeCat's favorites
            // too. Off the main thread because the store write is disk work.
            val result = withContext(Dispatchers.IO) {
                TasteAdds.press(
                    context = host,
                    mediaType = finished.mediaType,
                    title = finished.title,
                    posterUrl = finished.posterUrl,
                    year = null,
                    ids = finished.storeIds,
                    signal = pressed
                )
            }
            withContext(Dispatchers.Main) {
                // A failed write repaints what the store still holds and reports
                // the failure; a stored one paints the new signal.
                paintThumbs(if (result.stored) result.next else result.current)
                showPillToast(
                    host,
                    when {
                        !result.stored ->
                            host.getString(R.string.settings_couldnt_save_your_rating)

                        result.next == null ->
                            host.getString(R.string.settings_rating_removed, finished.title)

                        result.next == TasteSignals.LIKE ->
                            host.getString(R.string.poster_liked_title, finished.title)

                        else ->
                            host.getString(R.string.poster_disliked_title, finished.title)
                    },
                    // The players report real problems for longer, as they do
                    // for every other failure toast.
                    long = !result.stored,
                    alpha = toastAlpha()
                )
            }
        }
    }

    /**
     * Switches the panel between its plain box and the end-credits arrangement,
     * where the shrunk video owns the top-right corner.
     *
     * [insetPx] is the width of that corner (the video plus the gap the panel
     * used to leave to the screen edge): the panel's fill is notched for it and
     * the header - kicker, title, the thumbs and the featured strip - stops short
     * of it, which is what keeps the header the width it has always been. The
     * pick row and the
     * hint under it are untouched, so they run the full width of the screen
     * instead of being cut off at the header's edge.
     *
     * Zero puts the plain box back.
     */
    fun setCreditsLayout(insetPx: Int, notchPx: Int) {
        creditsInsetPx = insetPx
        creditsNotchPx = notchPx
        if (insetPx <= 0) {
            clearRowClearance()
            creditsRowBaseMargin = null
        }
        applyPanelBackground()
        applyHeaderInset()
        keepRowClearOfNotch()
    }

    /** Focus helper kept outside the thumbs section so that section stays focus-inert. */
    private fun parkFocus(view: View) {
        view.requestFocus()
    }

    /**
     * The panel's fill: notched for the credits video's corner while the end
     * panel is up, the plain rounded box otherwise.
     */
    private fun applyPanelBackground() {
        panel.background = if (creditsInsetPx > 0 && creditsNotchPx > 0) {
            creditsPanelDrawable(host, raisedColor(), creditsInsetPx, creditsNotchPx)
        } else {
            roundedPanelDrawable(host, raisedColor(), 16f)
        }
    }

    /**
     * Holds the header - kicker, title, the thumbs and the featured strip - clear
     * of the shrunk video. The strip is built on the first pick, so [feature]
     * applies this too; the taste row is in the list for the same reason, or it
     * would run under the notch while everything around it stops short.
     */
    private fun applyHeaderInset() {
        val header = listOfNotNull(
            panel.getChildAt(0),
            title,
            panel.findViewWithTag<View>(TAG_TASTE_ROW),
            panel.findViewWithTag<View>(TAG_FEATURED_STRIP)
        )
        header.forEach { view ->
            val params = view.layoutParams as? LinearLayout.LayoutParams ?: return@forEach
            if (params.marginEnd == creditsInsetPx) return@forEach
            params.marginEnd = creditsInsetPx
            view.requestLayout()
        }
    }

    /** The scroll view the pick row lives in - the box the clearance moves. */
    private fun rowScroll(): View? = row.parent as? View

    /**
     * Holds the pick row clear of the shrunk video's corner: room below the video
     * first, the narrower row only when there is none.
     *
     * The row used to be narrowed and never moved: it took the header's own right
     * inset, ended before the video's left edge, and the picks past that edge were
     * reached by scrolling. That is right on a 1080p TV UI, where the panel is
     * full and the corner is tall - pushing the row down there made the panel's
     * total video + row + hint whatever the ladder shrank, so the ladder walked to
     * its floor (dropping the strip, and with it the clearlogo and the meta line)
     * and STILL clipped the pills off the bottom (field 2026-10-30).
     *
     * A phone in landscape is the other shape: the corner video is only ~200dp
     * tall, the header under it is about that same height, and the panel has
     * height to spare - so narrowing the row bought nothing and cost the last
     * pick its pills, which is what the field saw (2026-10-31: the row's last
     * DETAILS read "detai" and the posters ran into the corner video). Given room,
     * the row therefore MOVES DOWN to the video's bottom edge and keeps the full
     * width, which puts the whole row on screen. The narrow path stays for the
     * panel that cannot afford the height, and it is still chosen by measurement
     * - the content as it wants to be laid out against the parent's height - never
     * by the device it is running on.
     */
    private fun keepRowClearOfNotch() {
        if (creditsInsetPx <= 0 || creditsNotchPx <= 0) return
        val scroll = rowScroll() ?: return
        // Before the first layout the header has no measured height at all, and
        // taking that for a header would move the row for a frame. The layout
        // pass that follows calls this again with real numbers.
        if (scroll.top <= 0) return
        val params = scroll.layoutParams as? LinearLayout.LayoutParams ?: return
        val base = creditsRowBaseMargin ?: params.topMargin.also { creditsRowBaseMargin = it }
        // The row's top minus the margin it is wearing gives the header's height
        // on its own, whether or not this pass has already moved the row down: the
        // two terms grow together, so the answer cannot feed on itself and flip
        // between the two clearances on every layout pass.
        val header = scroll.top - panel.paddingTop - params.topMargin
        // Only when the row's top is under the video: a header taller than the
        // corner already ends below it, and either clearance would cost room for
        // nothing.
        val underVideo = header < creditsNotchPx
        val drop = if (underVideo) creditsNotchPx + dp(BYW_CORNER_GAP_DP) - header else 0
        val canDrop = drop > 0 &&
            panelContentHeight() - (params.topMargin - base) + drop <= panelAvailableHeight()
        val topMargin = base + if (canDrop) drop else 0
        val inset = if (underVideo && !canDrop) creditsInsetPx else 0
        var changed = false
        if (params.topMargin != topMargin) {
            params.topMargin = topMargin
            changed = true
        }
        if (params.marginEnd != inset) {
            params.marginEnd = inset
            changed = true
        }
        if (changed) scroll.requestLayout()
    }

    /**
     * The panel's height as its own content wants it, never the clipped viewport.
     *
     * [panel].measuredHeight cannot answer this: the panel is a `WRAP_CONTENT`
     * child of a clipping parent, so an over-full panel measures exactly the
     * available height and never a pixel more. The children keep their own
     * heights, so summing those is the layout the panel would make given the room —
     * which is what decides whether the row may move down under the video.
     */
    private fun panelContentHeight(): Int {
        var total = panel.paddingTop + panel.paddingBottom
        for (index in 0 until panel.childCount) {
            val child = panel.getChildAt(index)
            if (child.visibility == View.GONE) continue
            val params = child.layoutParams as? LinearLayout.LayoutParams
            total += child.measuredHeight + (params?.topMargin ?: 0) + (params?.bottomMargin ?: 0)
        }
        return total
    }

    /** The parent's measured height, less the panel's own margins. */
    private fun panelAvailableHeight(): Int {
        val params = panel.layoutParams as? ViewGroup.MarginLayoutParams ?: return 0
        val parentHeight = (panel.parent as? View)?.height ?: 0
        val available =
            (if (parentHeight > 0) parentHeight else host.resources.displayMetrics.heightPixels) -
                params.topMargin - params.bottomMargin
        return available
    }

    /**
     * Keeps the credits panel inside the screen by shrinking artwork, never by
     * sacrificing the pills or the hint.
     *
     * Runs from the panel's layout callback, AFTER [keepRowClearOfNotch], and
     * only in credits mode - the plain centered box (and the External player,
     * which never arms the credits arrangement) is untouched. It measures the
     * panel as laid out and asks [fitLevelFor] for the next level; the level it
     * applies is one step deeper at most, so the next layout pass re-measures the
     * real result instead of trusting an assumed saving.
     *
     * Available height is the parent's measured height minus the panel's own
     * margins (robust to overscan and insets); the display height is the fallback
     * for the frame before the parent has been measured.
     *
     * [panel].measuredHeight is the CLAMPED height, not the content's: the panel is
     * a `WRAP_CONTENT` child of a clipping parent, so an over-full panel measures
     * exactly the available height and never more. [fitLevelFor] reads that
     * equality as the overflow, which is what keeps the PLAY / DETAILS pills and
     * the hint on screen on a 540dp-tall TV UI.
     */
    private fun fitCreditsPanel() {
        if (creditsInsetPx <= 0 || !isVisible) return
        val params = panel.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val parentHeight = (panel.parent as? View)?.height ?: 0
        val available =
            (if (parentHeight > 0) parentHeight else host.resources.displayMetrics.heightPixels) -
                params.topMargin - params.bottomMargin
        val next = fitLevelFor(
            measuredHeightPx = panel.measuredHeight,
            availableHeightPx = available,
            currentLevel = fitLevel
        )
        if (next == fitLevel) return
        fitLevel = next
        applyFitLevel(next)
        // Ask again once this level is actually laid out. The panel is a
        // `WRAP_CONTENT` child of a clipping parent, so an over-full panel
        // measures the SAME clamped height at every level: its bounds never
        // change, which means the layout listener that started this pass never
        // fires again. Without this re-ask the ladder stopped after ONE step and
        // left the panel over-full - the pills and the hint under the clip, with
        // the strip already shrunk or hidden for nothing (field 2026-10-30).
        // One shot, on the pre-draw of the frame that carries the new level: a
        // plain `post` can land before that traversal and step on a stale
        // measurement, which is how the ladder overshoots the level that fits.
        // The corner clearance is re-asked with it - a level change moves the
        // strip and the posters, and the panel's own bounds do not move at all
        // when it is over-full, so a verdict taken off the pre-shrink header
        // would otherwise stand for the rest of the raise (field 2026-10-31).
        settleCreditsLayout()
    }

    /**
     * Re-asks the corner clearance and the fit on the frame that carries the new
     * arrangement.
     *
     * Both decisions are read off measured heights - the header's, which the
     * featured strip is most of, and the panel's content - and both change when
     * the strip is shown at build time, compacted or hidden by the fit ladder, or
     * when the posters step down a size. The layout listener cannot be the only
     * trigger for that: the panel is a `WRAP_CONTENT` child of a clipping parent,
     * so an over-full panel measures the same clamped height at every level and
     * never lays out again. That is how the TV kept the crowded narrow row after
     * the ladder had bought room for the drop: the clearance was left holding the
     * word it took before the strip shrank.
     *
     * Pre-draw, not `post`: the listener runs after the traversal that carries
     * the new sizes, so the clearance reads real heights instead of the layout it
     * is about to replace.
     */
    private fun settleCreditsLayout() {
        OneShotPreDrawListener.add(panel) {
            keepRowClearOfNotch()
            fitCreditsPanel()
        }
    }

    /**
     * Applies [level]'s sizes IN PLACE.
     *
     * The cards are never rebuilt here: a rebuild would drop focus off the pill
     * the viewer is on, which is exactly the moment this pass runs. Every level is
     * cumulative (its thresholds are `>=`), so stepping down one level at a time
     * always lands on a consistent arrangement.
     */
    private fun applyFitLevel(level: Int) {
        val compactStrip = level >= BYW_FIT_LEVEL_COMPACT_STRIP
        val compactPosters = level >= BYW_FIT_LEVEL_COMPACT_POSTERS

        panel.findViewWithTag<View>(TAG_FEATURED_STRIP)?.let { strip ->
            val backdrop = strip.findViewWithTag<View>(TAG_FEATURED_BACKDROP)
            (backdrop?.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                val height = dp(
                    if (compactStrip) STRIP_BACKDROP_COMPACT_DP else STRIP_BACKDROP_FULL_DP
                )
                if (params.height != height) {
                    params.height = height
                    backdrop?.requestLayout()
                }
            }
            val lines = if (compactStrip) STRIP_DESC_COMPACT_LINES else STRIP_DESC_FULL_LINES
            strip.findViewWithTag<TextView>(TAG_FEATURED_DESC)?.let { desc ->
                if (desc.maxLines != lines) {
                    desc.maxLines = lines
                    desc.requestLayout()
                }
            }
            // The floor. Terminal for the raise: [feature] never changes the
            // strip's visibility, and the next [build] puts it back.
            if (level >= BYW_FIT_LEVEL_STRIP_HIDDEN && strip.visibility != View.GONE) {
                strip.visibility = View.GONE
            }
        }

        val posterWidth = dp(
            if (compactPosters) POSTER_COMPACT_WIDTH_DP else POSTER_FULL_WIDTH_DP
        )
        val posterHeight = dp(
            if (compactPosters) POSTER_COMPACT_HEIGHT_DP else POSTER_FULL_HEIGHT_DP
        )
        cards.values.forEach { refs ->
            (refs.posterFrame.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                if (params.width != posterWidth || params.height != posterHeight) {
                    params.width = posterWidth
                    params.height = posterHeight
                    refs.posterFrame.requestLayout()
                }
            }
            // The captions are held to the poster's width, so they follow it - on
            // the card that is being SHRUNK as well as on the cards beside it.
            listOfNotNull(refs.nameView, refs.reasonView, refs.metaView).forEach { text ->
                if (text.maxWidth != posterWidth) {
                    text.maxWidth = posterWidth
                    text.requestLayout()
                }
            }
            // ...and the card's own width follows the level as well: the pair it
            // carries is measured against the poster this level wants.
            applyCardWidth(refs)
        }
        stops.forEach { stop ->
            (stop.frame.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                if (params.width != posterWidth || params.height != posterHeight) {
                    params.width = posterWidth
                    params.height = posterHeight
                    stop.frame.requestLayout()
                }
            }
            if (stop.pill.maxWidth != posterWidth) {
                stop.pill.maxWidth = posterWidth
                stop.pill.requestLayout()
            }
        }
    }

    /**
     * The width a card wears: never narrower than its own PLAY + DETAILS pair.
     *
     * The pair is the one child of a card with no width of its own - the poster,
     * the name, the reason and the meta line all have one - so it was also the
     * one a measure could squeeze. At the compact poster width the card wanted
     * 100dp while the pair wanted more, and the card cut the label short on
     * EVERY card, not only the last ("DETAI", field 2026-10-31). A card that
     * states its own width cannot be squeezed by the measure that hands it one,
     * and the row is a horizontal scroll, so width costs scroll length and
     * nothing else.
     *
     * At a compact level the pair first gives up its own generosity - pill
     * padding, then the label's size - so the card can stay the width the level
     * wants; only if even the tightest step is too wide does the card grow past
     * it. The label is never ellipsized and the poster is never shrunk to pay for
     * a pill: the poster size is the fit ladder's business, the label is not a
     * shrinking surface.
     */
    private fun applyCardWidth(refs: CardRefs) {
        val compactPosters = fitLevel >= BYW_FIT_LEVEL_COMPACT_POSTERS
        val posterWidth = dp(
            if (compactPosters) POSTER_COMPACT_WIDTH_DP else POSTER_FULL_WIDTH_DP
        )
        val cardPadding = dp(CARD_SIDE_PADDING_DP) * 2
        val wanted = posterWidth + cardPadding
        val ladder = if (compactPosters) PILL_LADDER else PILL_LADDER.take(1)
        var pair = 0
        for ((paddingDp, textPx) in ladder) {
            applyPillStyle(refs.playPill, paddingDp, textPx)
            applyPillStyle(refs.detailsPill, paddingDp, textPx)
            pair = pairWidth(refs.buttons)
            if (pair + cardPadding <= wanted) break
        }
        val width = maxOf(wanted, pair + cardPadding)
        val params = refs.cardView.layoutParams
        if (params is LinearLayout.LayoutParams) {
            if (params.width != width) {
                params.width = width
                refs.cardView.requestLayout()
            }
        } else {
            refs.cardView.layoutParams = LinearLayout.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    /**
     * The pair's natural width at whatever style the ladder has just set: the
     * two pills are measured unconstrained, which is the width they would take
     * if nothing else had a say.
     */
    private fun pairWidth(buttons: View): Int {
        val unconstrained = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        buttons.measure(unconstrained, unconstrained)
        return buttons.measuredWidth
    }

    /**
     * One pill at one step of the ladder: its side padding, and the label's size.
     * Never its text, its wrap or its ellipsis - the label stays whole.
     */
    private fun applyPillStyle(pill: TextView, paddingDp: Int, textPx: Float) {
        val padding = dp(paddingDp)
        if (pill.paddingLeft != padding || pill.paddingRight != padding) {
            pill.setPadding(padding, pill.paddingTop, padding, pill.paddingBottom)
        }
        if (pill.textSize != textPx) pill.textSize = textPx
    }

    /**
     * Puts the featured strip back to the full sizes and back on screen, for a
     * new raise.
     *
     * The strip outlives [build] (it is inserted once and found by tag after), so
     * a raise that ended with it hidden or shrunk must not leave it that way for
     * the next one. The cards need no equivalent: [build] constructs them at the
     * full sizes every time.
     */
    private fun resetFeaturedSizing() {
        val strip = panel.findViewWithTag<View>(TAG_FEATURED_STRIP) ?: return
        if (strip.visibility != View.VISIBLE) strip.visibility = View.VISIBLE
        val backdrop = strip.findViewWithTag<View>(TAG_FEATURED_BACKDROP)
        (backdrop?.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
            val height = dp(STRIP_BACKDROP_FULL_DP)
            if (params.height != height) {
                params.height = height
                backdrop?.requestLayout()
            }
        }
        strip.findViewWithTag<TextView>(TAG_FEATURED_DESC)?.let { desc ->
            if (desc.maxLines != STRIP_DESC_FULL_LINES) {
                desc.maxLines = STRIP_DESC_FULL_LINES
                desc.requestLayout()
            }
        }
    }

    /**
     * Puts the row's own margins back, on leaving the credits arrangement: both
     * the top margin and the credits corner's right inset.
     */
    private fun clearRowClearance() {
        val base = creditsRowBaseMargin ?: return
        val scroll = rowScroll() ?: return
        val params = scroll.layoutParams as? LinearLayout.LayoutParams ?: return
        var changed = false
        if (params.topMargin != base) {
            params.topMargin = base
            changed = true
        }
        if (params.marginEnd != 0) {
            params.marginEnd = 0
            changed = true
        }
        if (changed) scroll.requestLayout()
    }

    /** Re-tints everything the panel owns, after an AMOLED / theme change. */
    fun applyTheme() {
        applyPanelBackground()
        // Every piece of artwork sits in its own frame: the poster's frame and
        // the featured backdrop. Left alone they keep the XML's fixed
        // @color/kb_surface, which is what made the popup ignore the AMOLED /
        // pure-black toggles.
        cards.values.forEach { refs ->
            refs.posterFrame.background = posterEdgeBackground(host, surfaceColor())
            // A focused card's poster ring follows the accent with the pills
            // beside it: it is built from themeAccentColor at focus time, so an
            // accent change while it is up would otherwise leave brass behind
            // (the same trap the pill backgrounds were rebuilt to close).
            (refs.posterFrame as? FrameLayout)?.let { frame ->
                if (frame.foreground != null) {
                    frame.foreground = bywPosterFocusOutline(host)
                }
            }
            paintLibraryBadge(refs)
        }
        stops.forEach { stop ->
            stop.frame.background = posterEdgeBackground(host, surfaceColor())
            applyPill(stop.pill, false, stop.pill.isFocused)
        }
        panel.findViewWithTag<View>(TAG_FEATURED_BACKDROP)
            ?.setBackgroundColor(surfaceColor())
        pills.forEach { (pill, selected) -> applyPill(pill, selected, pill.isFocused) }
        // The thumbs wear the same theme-resolved chips, so an AMOLED / accent
        // change re-tints them with the pills beside them rather than leaving the
        // default brass behind.
        paintThumbs(tasteSignal)
    }

    /** Renders the pick cards: poster, name, meta line, PLAY + DETAILS. */
    fun build(picks: List<BywPick>) {
        if (!rebuildingPage) {
            firstPage.clear()
            firstPage.addAll(picks)
            val firstIds = picks.mapTo(HashSet()) { it.tmdbId }
            poolAfterFirst.clear()
            poolAfterFirst.addAll(pendingPool.filterNot { it.tmdbId in firstIds })
            pageIndex = 0
            showBackStop = false
            focusTargetIndex = 0
            focusTargetDetails = false
        }
        currentPicks = picks
        row.removeAllViews()
        cards.clear()
        pills.clear()
        stops.clear()
        metaCache.clear()
        logoCache.clear()
        featured = null
        // A raise is built at the full sizes; the credits fit pass may step
        // down from here, and every step is undone by the next build.
        fitLevel = BYW_FIT_LEVEL_FULL
        // The previous card's rightmost pill, so the row's own traversal can be
        // pinned card to card (see the RIGHT/LEFT wiring below).
        var prevDetails: TextView? = null
        if (showBackStop) {
            val (tile, pill) = buildStopTile(
                labelRes = R.string.byw_first_picks,
                tag = TAG_BACK_STOP
            ) { showFirstPage() }
            row.addView(tile)
            prevDetails = pill
        }

        picks.forEachIndexed { index, pick ->
            val card = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(
                    dp(CARD_SIDE_PADDING_DP), dp(4), dp(CARD_SIDE_PADDING_DP), dp(8)
                )
            }

            // Poster only: TMDB poster art already carries the title, so the
            // clear logo the row used to overlay on each card drew a second title
            // over the first - the doubled logo. The featured backdrop is a 16:9
            // still with no title on it, so its logo stays.
            // The FRAME does not clip; the artwork inside it does. The focus
            // ring straddles the poster's edge (see [bywPosterFocusOutline]),
            // and a frame that clipped to the outline would swallow the half
            // that lies outside the artwork - which put the original, fully
            // inset ring back. Its background is the same rounded edge as the
            // artwork so the corners behind the ring keep the panel's surface.
            val posterFrame = FrameLayout(host).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(POSTER_FULL_WIDTH_DP),
                    dp(POSTER_FULL_HEIGHT_DP)
                )
                background = posterEdgeBackground(host, surfaceColor())
            }
            val poster = ImageView(host).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToPosterEdge(this)
                pick.posterUrl?.let { load(it) }
            }
            posterFrame.addView(poster)
            // My List badge: not focusable, no layout change, part of the poster frame.
            val badge = ImageView(host).apply {
                id = View.generateViewId()
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(5)
                    marginEnd = dp(5)
                }
                setPadding(dp(4), dp(4), dp(4), dp(4))
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageResource(R.drawable.ic_detail_bookmark_filled)
                imageTintList = ColorStateList.valueOf(ContextCompat.getColor(host, R.color.kb_void))
                visibility = View.GONE
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            posterFrame.addView(badge)
            card.addView(posterFrame)

            val name = TextView(host).apply {
                text = pick.name
                textSize = 11f
                setTextColor(ContextCompat.getColor(host, R.color.kb_text_hi))
                maxWidth = dp(POSTER_FULL_WIDTH_DP)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(4), 0, 0)
                typeface = androidx.core.content.res.ResourcesCompat.getFont(
                    host, R.font.inter_medium
                )
            }
            card.addView(name)

            // WHY this pick is here: one short localized line from the shared
            // blend. A second caption line rather than a replacement for the
            // year and rating below it - "why" and "should I bother" are
            // different questions, and the row is wide enough for both.
            // Accent-tinted so the reason reads as the panel talking rather than
            // as metadata, and held to the poster's width so every card keeps one pitch.
            val renderedReason = pick.reason?.render(host)?.takeIf { it.isNotBlank() }
            val reasonView = renderedReason?.let { reason ->
                TextView(host).apply {
                    text = reason
                    textSize = 9f
                    setTextColor(themeAccentColor(host))
                    maxWidth = dp(POSTER_FULL_WIDTH_DP)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, dp(3), 0, 0)
                    typeface = androidx.core.content.res.ResourcesCompat.getFont(
                        host, R.font.inter_medium
                    )
                }.also { card.addView(it) }
            }

            // Year + length under the name: enough to compare picks without
            // focusing each one. Filled by the metadata pass.
            val cardMeta = TextView(host).apply {
                textSize = 9f
                setTextColor(ContextCompat.getColor(host, R.color.kb_text_lo))
                maxWidth = dp(POSTER_FULL_WIDTH_DP)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_HORIZONTAL
                typeface = androidx.core.content.res.ResourcesCompat.getFont(
                    host, R.font.inter_medium
                )
            }
            card.addView(cardMeta)

            val buttons = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val play = TextView(host).apply {
                text = host.getString(R.string.action_play)
                textSize = PILL_TEXT_PX
                // An id of its own, so the thumbs' DOWN wiring can name this pill
                // (see below); nothing else reads it.
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(dp(PILL_PADDING_DP), dp(4), dp(PILL_PADDING_DP), dp(4))
                setTextColor(ContextCompat.getColor(host, R.color.kb_void))
                ensurePhoneTouchTarget(this)
            }
            val details = TextView(host).apply {
                text = host.getString(R.string.public_lists_details)
                textSize = PILL_TEXT_PX
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(dp(PILL_PADDING_DP), dp(4), dp(PILL_PADDING_DP), dp(4))
                setTextColor(ContextCompat.getColor(host, R.color.kb_text_hi))
                ensurePhoneTouchTarget(this)
            }
            applyPill(play, true, false)
            applyPill(details, false, false)
            buttons.addView(play)
            buttons.addView(details)
            card.addView(buttons)

            // UP from either pill reaches the thumbs row above the pick row, and
            // DOWN from a thumb lands on the FIRST card's own pills - named by id
            // rather than left to the geometric search across the scroll view
            // boundary, the PillPanelUi precedent. Rebuilt with the pills on every
            // build, never cached across one.
            play.nextFocusUpId = likeThumb?.id ?: View.NO_ID
            details.nextFocusUpId = dislikeThumb?.id ?: View.NO_ID
            // The chain's bottom end: DOWN from a pill is a no-op, for EVERY
            // card. Without it a vertical press on the last row of the panel
            // walked the geometric search out under the panel, which is what
            // kept the D-pad from staying inside while UP/DOWN are let through.
            play.nextFocusDownId = play.id
            details.nextFocusDownId = details.id
            // LEFT/RIGHT across the row is pinned by id too. The row is a
            // horizontal scroll view that ends before the credits video, so the
            // picks past its right edge are off the window - and a geometric
            // search that stops at the window is what left them unreachable
            // (field 2026-10-30: "it has room for one more poster I can't
            // reach"). PLAY -> DETAILS inside a card stays geometric (DETAILS is
            // to the right of PLAY); only the card boundary is named.
            prevDetails?.nextFocusRightId = play.id
            play.nextFocusLeftId = prevDetails?.id ?: View.NO_ID
            // The row's right end is a no-op for the last card, the way DOWN is
            // for every pill.
            details.nextFocusRightId = details.id
            prevDetails = details
            if (index == 0) {
                likeThumb?.nextFocusDownId = play.id
                dislikeThumb?.nextFocusDownId = details.id
            }

            val refs = CardRefs(
                cardView = card,
                posterFrame = posterFrame,
                buttons = buttons,
                playPill = play,
                detailsPill = details,
                nameView = name,
                reasonView = reasonView,
                metaView = cardMeta,
                badge = badge,
                pick = pick,
                imdbId = pick.imdbId
            )
            cards[pick.key()] = refs
            // The card takes its width from the pair it carries, before anything
            // is laid out: the pair is the one child with no width of its own,
            // so it is the one a measure can squeeze (see [applyCardWidth]).
            applyCardWidth(refs)
            pills.add(play to true)
            pills.add(details to false)
            paintLibraryBadge(refs)

            // Only the two pills do anything on click; long-press opens the
            // shared action menu on any of the card's touch surfaces (phone card
            // or TV focused pill).
            play.setOnClickListener { playPick(pick) }
            details.setOnClickListener { onDetails(pick, imdbFor(pick)) }
            play.setOnLongClickListener {
                showActionMenu(pick, card, play)
                true
            }
            details.setOnLongClickListener {
                showActionMenu(pick, card, details)
                true
            }
            card.setOnLongClickListener {
                showActionMenu(pick, card, play)
                true
            }

            // The poster's echo of pill focus (spec 2026-11-30). Not a second
            // focusable and not a button: the pills keep the D-pad and the OK
            // semantics, and this only paints WHICH card the focused pill
            // belongs to on the artwork beside it. Per CARD, not per pill -
            // either pill focused keeps the ring up, so Play -> Details inside
            // one card never flickers it off and back on.
            val posterOutline = bywPosterFocusOutline(host)
            fun paintPosterOutline() {
                posterFrame.foreground =
                    if (play.isFocused || details.isFocused) posterOutline else null
            }

            play.setOnFocusChangeListener { v, hasFocus ->
                applyPill(v as TextView, true, hasFocus)
                if (hasFocus) feature(pick)
                paintPosterOutline()
            }
            details.setOnFocusChangeListener { v, hasFocus ->
                applyPill(v as TextView, false, hasFocus)
                if (hasFocus) feature(pick)
                paintPosterOutline()
            }
            updatePillDescriptions(refs)
            row.addView(card)
        }

        // More picks stop after the last card whenever the retained pool has
        // unshown picks on this or a later page.
        val remaining = if (pageIndex == 0) {
            poolAfterFirst.size
        } else {
            (poolAfterFirst.size - pageIndex * BYW_PICK_COUNT).coerceAtLeast(0)
        }
        if (remaining > 0) {
            val (tile, pill) = buildStopTile(
                labelRes = R.string.byw_more_picks,
                tag = TAG_MORE_STOP
            ) { showNextPage() }
            row.addView(tile)
            prevDetails?.let { lastDetails ->
                lastDetails.nextFocusRightId = pill.id
                pill.nextFocusLeftId = lastDetails.id
            }
            pill.nextFocusRightId = pill.id
        }

        // A raise always starts at full size: the cards above were just built
        // that way (see the level reset at the top), and the strip - which
        // outlives a raise - is put back to full and visible here, because the
        // previous raise's fit pass may have shrunk or hidden it (see
        // [fitCreditsPanel]).
        resetFeaturedSizing()

        // Reserve the strip BEFORE any pill takes focus. It used to be inserted
        // by the first pill focus (the `card.post` above), so the panel grew by
        // the strip's whole height at the exact moment a pill lit up - and the
        // panel is TOP-anchored in credits mode, so that growth is what pushed
        // the pills and the hint off the bottom edge on a 1080p UI (field
        // 2026-10-28). Same insert, same fill; it only happens early enough to
        // be in the first measure.
        picks.firstOrNull()?.let { feature(it) }

        // The strip is in and at its full size, so the header the corner
        // clearance reads is the real one: decide on THAT, not on the pre-strip
        // header the first layout pass saw (field 2026-10-31: the row met the
        // corner video with no daylight while the panel had room below it).
        settleCreditsLayout()

        // Focus lands after the row is built: a replacement/hide page keeps the
        // same slot's PLAY or DETAILS pill, paging lands the first card's PLAY.
        row.post {
            val target = picks.getOrNull(focusTargetIndex)?.let { cards[it.key()] }
                ?: picks.firstOrNull()?.let { cards[it.key()] }
            target?.let { refs ->
                val pill = if (focusTargetDetails) refs.detailsPill else refs.playPill
                pill.requestFocus()
                feature(refs.pick)
            }
        }

        // Clear-logo + description pass: per-pick detail+resolve concurrent,
        // bounded to 8, with each pick painting on Main as its answer lands.
        val hostScope = scope()
        if (hostScope != null) {
            val gate = Semaphore(8)
            picks.forEach { pick ->
                hostScope.launch {
                    val answer = withContext(Dispatchers.IO) {
                        gate.withPermit {
                            val detail = runCatchingCancellable {
                                TmdbRepository.getInstance(host)
                                    .getDetailByTmdbId(pick.tmdbId, pick.type)
                            }.getOrNull()
                            val imdb = runCatchingCancellable {
                                TmdbRepository.getInstance(host)
                                    .resolveImdbId(pick.tmdbId, pick.type)
                            }.getOrNull()
                            detail to imdb
                        }
                    }
                    val detail = answer.first
                    val imdb = answer.second
                    withContext(Dispatchers.Main) {
                        val refs = cards[pick.key()] ?: return@withContext
                        imdb?.let {
                            refs.imdbId = it
                            updatePillDescriptions(refs)
                        }
                        if (detail != null) {
                            val logo = detail.bestLogoPath()
                            val isMovie = pick.type != "series"
                            val meta = PickMeta(
                                metaLine = detail.displayMetaLine(isMovie, genreLimit = 1),
                                cardLine = detail.displayCardMeta(isMovie),
                                overview = pick.overview ?: detail.displayDescription(),
                                backdropUrl = pick.backdropUrl
                                    ?: detail.backdropPath?.takeIf { it.isNotBlank() }
                                        ?.let { TmdbRepository.BACKDROP_BASE + it }
                            )
                            if (!logo.isNullOrBlank()) {
                                logoCache[pick.key()] = TmdbRepository.LOGO_BASE + logo
                            }
                            metaCache[pick.key()] = meta
                            refs.metaView?.text = meta.cardLine.orEmpty()
                            if (featured == pick.key()) feature(pick)
                        }
                    }
                }
            }
        }
    }

    /** The imdb id PLAY / DETAILS hand back for a pick. */
    private fun imdbFor(pick: BywPick): String =
        pick.imdbId ?: cards[pick.key()]?.imdbId ?: "tmdb:${pick.tmdbId}"

    /**
     * PLAY for one card: hand the pick straight over, unresolved.
     *
     * Which of the two things happens next is not this panel's decision: PLAY
     * follows one rule everywhere in the app - auto-select resolves and plays
     * the best source, and with it off the source list opens (see MainActivity).
     * The panel used to resolve the sources here and hand over the single top
     * stream whatever the setting said, so with auto-select off there was no way
     * to reach the other sources, and a pick whose addons answered nothing
     * turned the press into DETAILS instead. What the press looks like while it
     * runs is the hand-off splash over the screen behind, not a hint line.
     */
    private fun playPick(pick: BywPick) {
        onPlay(pick, imdbFor(pick))
    }

    /**
     * Featured strip under the row: the focused pick's backdrop + clear logo +
     * description. Built once, from the panel's own children, so no extra layout
     * resource is needed.
     */
    private fun feature(pick: BywPick) {
        featured = pick.key()
        // The panel is: kicker, title, taste row, [featured strip], row scroll,
        // hint - the strip is inserted programmatically at its own index when
        // missing, one slot BELOW the thumbs row the header already carries.
        var strip = panel.findViewWithTag<LinearLayout>(TAG_FEATURED_STRIP)
        if (strip == null) {
            strip = LinearLayout(host).apply {
                tag = TAG_FEATURED_STRIP
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(4))
            }
            val backdrop = ImageView(host).apply {
                tag = TAG_FEATURED_BACKDROP
                layoutParams = LinearLayout.LayoutParams(
                    dp(192),
                    dp(STRIP_BACKDROP_FULL_DP)
                ).also {
                    it.marginEnd = dp(14)
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(surfaceColor())
                clipToPosterEdge(this)
            }
            strip.addView(backdrop)
            val textCol = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
            }
            val logo = ImageView(host).apply {
                tag = TAG_FEATURED_LOGO
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
                )
                scaleType = ImageView.ScaleType.FIT_START
            }
            textCol.addView(logo)
            // Full metadata (certification, year, length, genres, rating) between
            // the logo and the synopsis. Two lines max so a series' longer scope
            // string cannot push the description out of view.
            val meta = TextView(host).apply {
                tag = TAG_FEATURED_META
                textSize = 11f
                setTextColor(themeAccentColor(host))
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(5), 0, 0)
                typeface = androidx.core.content.res.ResourcesCompat.getFont(
                    host, R.font.inter_medium
                )
                visibility = View.GONE
            }
            textCol.addView(meta)
            val desc = TextView(host).apply {
                tag = TAG_FEATURED_DESC
                textSize = 12f
                setTextColor(ContextCompat.getColor(host, R.color.kb_text_lo))
                maxLines = STRIP_DESC_FULL_LINES
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
            }
            textCol.addView(desc)
            strip.addView(
                textCol,
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            )
            panel.addView(
                strip,
                FEATURED_STRIP_INDEX,
                // Explicit MATCH_PARENT: the header inset is a margin, and a
                // wrap_content strip would simply refuse to narrow.
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            applyHeaderInset()
        }
        val backdrop = strip.findViewWithTag<ImageView>(TAG_FEATURED_BACKDROP)
        val logo = strip.findViewWithTag<ImageView>(TAG_FEATURED_LOGO)
        val desc = strip.findViewWithTag<TextView>(TAG_FEATURED_DESC)
        val meta = strip.findViewWithTag<TextView>(TAG_FEATURED_META)
        // Metadata arrives with the same per-pick fetch as the logo, so the strip
        // shows what it has and fills in when the answer lands (feature is called
        // again for the still-focused card).
        val fetched = metaCache[pick.key()]
        meta.text = fetched?.metaLine.orEmpty()
        meta.visibility =
            if (fetched?.metaLine.isNullOrBlank()) View.GONE else View.VISIBLE
        (fetched?.backdropUrl ?: pick.backdropUrl ?: pick.posterUrl)
            ?.let { backdrop.load(it) }
        desc.text = (fetched?.overview ?: pick.overview).orEmpty()
        // Logo: from the per-pick logo pass if it landed already.
        // A clearlogo on transparency: 8888 (see [logoRequest]), never the 565
        // default - that is the decode that draws the wordmark as a block.
        logoCache[pick.key()]?.let { logo.load(logoRequest(logo.context, it)) }
            ?: run { logo.setImageDrawable(null) }
    }

    /** Clips the pick posters and the featured backdrop to the poster edge. */
    private fun polish() {
        cards.values.forEach { refs ->
            // The frame is deliberately NOT the clipped view: the focus ring
            // straddles the artwork's edge (see [bywPosterFocusOutline]) and a
            // clipped frame cuts its outer half away.
            (refs.posterFrame as? ViewGroup)?.getChildAt(0)
                ?.let { clipToPosterEdge(it) }
        }
        panel.findViewWithTag<View>(TAG_FEATURED_BACKDROP)
            ?.let { clipToPosterEdge(it) }
    }

    private companion object {
        const val TAG_FEATURED_STRIP = "byw_featured_strip"
        const val TAG_FEATURED_BACKDROP = "byw_featured_backdrop"
        const val TAG_FEATURED_LOGO = "byw_featured_logo"
        const val TAG_FEATURED_META = "byw_featured_meta"
        const val TAG_FEATURED_DESC = "byw_featured_desc"

        /** The thumbs row and its two marks (see [ensureTasteRow]). */
        const val TAG_TASTE_ROW = "byw_taste_row"
        const val TAG_TASTE_LIKE = "byw_taste_like"
        const val TAG_TASTE_DISLIKE = "byw_taste_dislike"

        const val TAG_MORE_STOP = "byw_more_picks"
        const val TAG_BACK_STOP = "byw_first_picks"

        /**
         * Kicker, title, taste row, [strip], row scroll, hint.
         *
         * The strip's index MOVED when the thumbs row landed, and the two are one
         * decision: the row inserts at [TASTE_ROW_INDEX] on show, and a strip still
         * inserting at 2 would land ABOVE it and break the header order.
         */
        const val FEATURED_STRIP_INDEX = 3

        /** The thumbs row's own slot: after the kicker and title, before the strip. */
        const val TASTE_ROW_INDEX = 2

        /**
         * The card and strip sizes the panel is BUILT at, and the sizes the
         * credits fit pass shrinks them to (see [applyFitLevel]). The full values
         * are the construction defaults: the fit pass always builds a raise back
         * to these and only ever overrides them downward within that raise.
         */
        const val POSTER_FULL_WIDTH_DP = 108
        const val POSTER_FULL_HEIGHT_DP = 162
        const val POSTER_COMPACT_WIDTH_DP = 88
        const val POSTER_COMPACT_HEIGHT_DP = 132

        /**
         * The card's own side padding, and the reason a card states a width at
         * all: PLAY + DETAILS is the one row on a card that has no width of its
         * own, so it is the one the card could squeeze down to "DETAI" (field
         * 2026-10-31). A card is never narrower than the pair plus this padding.
         */
        const val CARD_SIDE_PADDING_DP = 6

        /** The pills' side padding and label size, at build time and at the tight step. */
        const val PILL_PADDING_DP = 8
        const val PILL_PADDING_TIGHT_DP = 6
        const val PILL_TEXT_PX = 10f
        const val PILL_TEXT_TIGHT_PX = 9f

        /**
         * The order the pill pair gives up its own generosity in before the card
         * is widened past the width the level wants: side padding first, then the
         * label's size. The text itself never changes and is never ellipsized.
         */
        val PILL_LADDER = listOf(
            PILL_PADDING_DP to PILL_TEXT_PX,
            PILL_PADDING_TIGHT_DP to PILL_TEXT_PX,
            PILL_PADDING_TIGHT_DP to PILL_TEXT_TIGHT_PX
        )

        /**
         * The gap a row that moved down under the corner video keeps from it.
         *
         * The video is a SurfaceView with its own rounded corners, and a poster that
         * starts on the pixel below it still reads as touching it — "the posters
         * overlap into the pip" (field 2026-10-31). One hairline of air is all the
         * cue needs.
         */
        const val BYW_CORNER_GAP_DP = 8

        const val STRIP_BACKDROP_FULL_DP = 108
        const val STRIP_BACKDROP_COMPACT_DP = 80
        const val STRIP_DESC_FULL_LINES = 3
        const val STRIP_DESC_COMPACT_LINES = 2
    }
}
