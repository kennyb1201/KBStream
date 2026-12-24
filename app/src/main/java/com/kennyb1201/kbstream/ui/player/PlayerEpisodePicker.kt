package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tvdb.shownEpisode
import com.kennyb1201.kbstream.data.tvdb.shownSeason
import com.kennyb1201.kbstream.ui.detail.formatEpisodeAirDate
import com.kennyb1201.kbstream.ui.detail.isEpisodeUnavailable
import kotlin.math.roundToInt

/**
 * Builds the in-player episode picker's rows, once for both engines.
 *
 * The picker is the stream picker's panel - same container, same list, same
 * focus handling (see `showPicker` in either activity) - so its rows are
 * [PickerItem]s. What differs from a track or source row is the content, and
 * that is all this file decides: a season strip on top, then one row per
 * episode carrying its still, its `S02 · E07` + title, and its overview as a
 * short description.
 *
 * Two rules live here rather than in the activities, because both must apply
 * them identically:
 *
 *  - an UNAIRED episode is listed (a season shows what it has) but is not
 *    playable, the same rule Detail's cards keep - the row keeps its still and
 *    its title and answers a press with nothing, rather than dropping out of
 *    the list or starting an episode nobody has;
 *  - the playing episode is the selected row, so the panel opens on the
 *    episode the viewer is watching and the activity can scroll to it, and it
 *    also carries the NOW PLAYING chip - the accent label alone was not
 *    readable at a glance next to the watched check.
 *
 * The seasons are NOT rows in that list any more (spec 2026-11-12): they are a
 * strip pinned above it (see [seasonStrip]), so switching season never means
 * scrolling past the season rows and the list is episodes only.
 *
 * The description is capped by the row layout (three lines, ellipsis), not here:
 * the full overview is handed over and the panel decides how much of it fits.
 */
internal object PlayerEpisodePicker {

    /** Added to the list while a season's episodes are being fetched. */
    const val LOADING_LABEL = "LOADING THIS SEASON…"

    /**
     * `S02 · E07` - THE episode label (audit 2026-11-30, P2).
     *
     * One episode used to be spelled four ways: unpadded thin-space `S2 E7` on
     * MPV's chrome, its splash and its lock-screen session; padded-dot
     * `S02 · E07` on Exo's chrome and splash; and bare `S2E7` in Exo's
     * MediaSession title and in this picker's rows. The same episode therefore
     * changed format when the viewer switched engines, and the picker agreed
     * with neither chrome.
     *
     * This is now the only formatter: both chromes, both splashes, both
     * engines' session metadata and these rows call it. Two digits keep S02 and
     * S10 the same width; `padStart` leaves three-digit numbers alone, so a
     * long-running show reads `S100 · E03`.
     */
    fun episodeLabel(season: Int, episode: Int): String =
        "S${season.toString().padStart(2, '0')} · E${episode.toString().padStart(2, '0')}"

    fun seasonLabel(season: Int): String = "Season $season"

    /**
     * The season strip's chips, pinned above the episode list.
     *
     * The same seasons the panel was handed, in the same order, as [PickerItem]s
     * - so both engines draw the strip from one builder and the chip a viewer
     * presses is the season the list will load. The selected season takes the
     * same selected treatment the episode rows do (the accent), and pressing
     * another chip goes through the panel's own [onSeason], which keeps the old
     * rows up while the new list loads.
     */
    fun seasonStrip(
        seasons: List<Int>,
        selectedSeason: Int?,
        onSeason: (Int) -> Unit
    ): List<PickerItem> = seasons.map { season ->
        PickerItem(
            label = seasonLabel(season),
            isSelected = season == selectedSeason,
            // The chip carries its season (spec 2026-11-30, F2.4): a rebind
            // hands the D-pad back to the season being browsed, and only the
            // item can say which one that is.
            season = season,
            onClick = { if (season != selectedSeason) onSeason(season) }
        )
    }

    /**
     * The selected season's own poster for the panel, or null (spec 2026-11-13,
     * F3).
     *
     * One resolver for both engines, exactly as [seasonStrip] and [rows] are, so
     * the TV and the phone cannot disagree about which season's art is on
     * screen. The ladder is the shared one: fanart's `seasonposter` for this
     * exact season, then TMDB's season poster, then nothing. It never answers
     * with the show's own poster - a season request returns season art or
     * nothing.
     *
     * Fail-soft throughout: an id that does not resolve, a season with no art,
     * no fanart key in the build and an offline device all answer null, which is
     * the panel drawing no poster at all (exactly what it did before this
     * existed).
     */
    suspend fun seasonPoster(
        context: android.content.Context,
        parentId: String,
        parentType: String,
        season: Int?
    ): String? {
        val wanted = season?.takeIf { it >= 0 } ?: return null
        if (parentId.isBlank()) return null
        val appContext = context.applicationContext
        val tmdbId = runCatching {
            PlaybackHistoryIds.resolveTmdbId(appContext, parentId, parentType)
        }.getOrNull() ?: return null
        val repository = com.kennyb1201.kbstream.data.tmdb.TmdbRepository.getInstance(appContext)
        val tvdbId = runCatching { repository.resolveTvdbId(tmdbId, parentType) }.getOrNull()
        return com.kennyb1201.kbstream.data.fanart.FanartArtRepository
            .getInstance(appContext)
            .seasonPoster(
                tvdbId = tvdbId,
                tmdbTvId = tmdbId,
                season = wanted,
                wantFullSize = false
            )
    }

    /** The Detail season poster's width on a television (spec 2026-11-17, F1). */
    internal const val TV_SEASON_POSTER_DP = 84

    /** ...and on a phone, where the same row is drawn smaller. */
    internal const val PHONE_SEASON_POSTER_DP = 72

    /**
     * The panel's season poster width, in pixels (spec 2026-11-17, F1).
     *
     * The Detail season posters' two sizes, because this poster does the same
     * job Detail's row does: it says which season the episodes below belong to.
     * The panel gave each engine its own size instead (120dp on MPV, 96dp on
     * Native) - both of them bigger than the Detail row with the same meaning,
     * and both taking that height out of the episode list - and they disagreed
     * with each other on top of it. One number for both engines, chosen here
     * where the form factor is known and XML is not.
     */
    fun seasonPosterWidthPx(context: android.content.Context): Int {
        val dp = if (FormFactor.isTv) TV_SEASON_POSTER_DP else PHONE_SEASON_POSTER_DP
        return (dp * context.resources.displayMetrics.density).roundToInt()
    }

    /**
     * The panel's episode rows for one season.
     *
     * [selectedSeason] is the season chip the viewer is on; [listedSeason] is
     * the season [episodes] actually belongs to. They differ for exactly one
     * frame - the moment a season switch starts - and keeping them apart is what
     * lets the previous season's episodes stay on screen while the new list
     * loads, with each row still labelled by the season it is really from.
     *
     * [playingSeason] and [playingEpisode] are what is on screen now, which may
     * belong to another season - the current-episode mark is only claimed when
     * the list being drawn is the one it is in.
     *
     * [loading] appends the loading row INSTEAD of dropping the rows already on
     * screen: the panel never flashes empty.
     *
     * [onEpisodeMenu] is the row's long-press (spec 2026-11-13): the episode
     * menu Detail's cards open, on the picker's own row. It is passed for every
     * ACTIONABLE episode row - never for an unaired one (a press does nothing
     * there, so a hold does too), never for the loading row, never for the
     * season strip. Null (no host) leaves every row click-only.
     */
    fun rows(
        selectedSeason: Int?,
        listedSeason: Int?,
        episodes: List<ResolvedEpisode>,
        watched: Set<Int>,
        playingSeason: Int?,
        playingEpisode: Int?,
        loading: Boolean,
        fallbackImageUrl: String?,
        onPick: (ResolvedEpisode) -> Unit,
        onEpisodeMenu: ((ResolvedEpisode) -> Unit)? = null,
        spoilerFree: Boolean = false
    ): List<PickerItem> {
        val episodeRows = episodes.map { episode ->
            val unavailable = isEpisodeUnavailable(episode.airDate)
            val isCurrent = listedSeason != null &&
                playingSeason == listedSeason &&
                playingEpisode == episode.episodeNumber
            val hider = SpoilerFree.hidesIdentity(
                enabled = spoilerFree,
                watched = watched.contains(episode.episodeNumber),
                started = isCurrent
            )
            PickerItem(
                label = buildString {
                    // The chosen order's numbers, else TMDB's: the number the
                    // viewer reads here is the number a source is asked for
                    // (spec 2026-11-13, F3). The watched check below stays on
                    // the TMDB number - watched state is never re-keyed.
                    val season = listedSeason ?: selectedSeason ?: 0
                    append(episodeLabel(episode.shownSeason(season), episode.shownEpisode(season)))
                    if (!hider) {
                        episode.name?.takeIf { it.isNotBlank() }?.let { name ->
                            append(" · ")
                            append(name)
                        }
                    }
                },
                isSelected = isCurrent,
                // The marker beside the accent label: what is PLAYING now is a
                // chip of its own, so it reads apart from the watched check and
                // from whichever row merely has focus.
                nowPlaying = isCurrent,
                // Read by the row layout: the still (with the title's art as
                // its fallback), the overview under the title, the checkmark
                // for an episode the history already calls watched.
                // A4 spoiler-free: an unwatched, unstarted episode hides its
                // still and description exactly as Detail does.
                thumbnail = if (hider) null else episode.thumbnail,
                fallbackImageUrl = if (hider) null else fallbackImageUrl,
                description = if (hider) SpoilerFree.HIDDEN_SYNOPSIS else episode.overview,
                // The air date on the label line, through Detail's own formatter
                // (spec 2026-11-12): the picker already reads this field for the
                // UNAVAILABLE check, so an unaired episode shows the future date
                // right beside the badge that says it is not playable yet. Blank
                // or absent means no date and no separator.
                date = episode.airDate
                    ?.takeIf { it.isNotBlank() }
                    ?.let { raw -> formatEpisodeAirDate(raw) },
                // The crowd's rating, the same number the episode cards show -
                // not the viewer's own (per-episode user ratings are a separate
                // commission on both trackers). Null on an episode TMDB has no
                // vote average for, and the row then draws no chip at all.
                rating = episode.voteAverage,
                watched = watched.contains(episode.episodeNumber),
                unavailable = unavailable,
                // The episode menu, for a row that can act. An unaired episode
                // answers a press with nothing and a hold the same way; the
                // loading row below is not an episode at all.
                onLongClick = onEpisodeMenu?.takeIf { !unavailable }?.let { menu ->
                    { menu(episode) }
                },
                // An unaired episode still draws; a press on it does nothing.
                onClick = { if (!unavailable) onPick(episode) }
            )
        }
        val loadingRow = if (loading) {
            listOf(PickerItem(label = LOADING_LABEL, onClick = {}))
        } else {
            emptyList()
        }
        // No season rows (F1): the strip above the list owns them.
        return episodeRows + loadingRow
    }
}
