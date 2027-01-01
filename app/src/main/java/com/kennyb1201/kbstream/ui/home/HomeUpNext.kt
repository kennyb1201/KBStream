package com.kennyb1201.kbstream.ui.home

import androidx.compose.runtime.Immutable
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedSnapshot
import com.kennyb1201.kbstream.data.history.CompletedSeriesRow
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.titleIdentityName
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import com.kennyb1201.kbstream.data.tmdb.TmdbDetailLookup
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import com.kennyb1201.kbstream.data.tmdb.namesNoTitle
import com.kennyb1201.kbstream.ui.components.LandscapeArt
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.map

// The rail and up-next models, and the pure helpers that key, group and
// de-duplicate them. Split out of HomeViewModel.kt, whose bulk is one very
// large class: these declarations are top-level and take no part in the
// ViewModel's state, so keeping them in that file only made the models hard to
// find. HomeViewModel.kt still owns the loading, the caches and the IO; this
// file owns what a card IS.
internal const val PREFS_DISMISSED_UPNEXT =
    "continue_watching_dismissals"

/**
 * Ceiling on how many caught-up shows one Upcoming refresh looks up on TMDB.
 * The candidate list is already narrowed to followed shows Simkl knows have
 * unaired episodes; this only keeps a huge library from turning one refresh
 * into dozens of lookups.
 *
 * Raised from 25 when a finished show started counting as a candidate too
 * (a returning show reads as "completed" until its new season airs), which
 * doubled the eligible set: at 25 a library with plenty of returning shows
 * silently dropped the tail of them from the rail, which is the symptom the
 * cap must never cause. Every candidate is one cached TMDB detail lookup.
 */
internal const val MAX_CAUGHT_UP_UPCOMING_ITEMS =
    50

/**
 * How long a loaded set of caught-up Upcoming cards is reused. The Upcoming
 * schedule re-derives on every Continue Watching publish (two of those per
 * refresh, plus one per watched-state change), and the candidates behind it
 * are network work: within this window the previous answer stands.
 */
internal const val CAUGHT_UP_UPCOMING_TTL_MS =
    60_000L

/** Sync bookkeeping key inside the dismissals prefs store. */
internal const val DISMISSALS_SYNCED_AT = "dismissals_synced_at"

/** Batch C1: re-arm tombstones (key -> clearedAt), merged per key. */
internal const val PREFS_DISMISSED_UPNEXT_REMOVED =
    "continue_watching_dismissals_removed"

/**
 * How many candidates one Continue Watching walk may re-ask TMDB about before
 * believing a "finished" verdict (spec 2026-11-29, F3).
 *
 * The cached series detail can be up to thirty days old, so a show that was
 * caught up when it was fetched reads as finished for that whole month. The
 * returning pass used to carry this re-ask for the shows its own 10-cap
 * selected; with the local cap gone (F2/F3) every candidate can be affected, so
 * the build asks - and this is the same ten attempts per walk, kept as a
 * literal bound rather than derived from a selection that no longer exists.
 *
 * It bounds NETWORK work, not cards: a walk over ~100 shows still asks about at
 * most ten of them, and only the ones whose cached verdict says finished.
 */
internal const val RETURNING_FRESH_REFETCH_ATTEMPTS =
    10

/** Parallel TMDB resolutions while building the local next-up cards. */
internal const val LOCAL_NEXT_UP_CONCURRENCY =
    4

/**
 * Parallel TMDB resolutions while building the MDBList cards. They each resolve
 * the show's watched/total aired counts now, so the pass is no longer a cheap
 * per-session metadata read (see [upNextArrivalBadge] and the counts the card
 * carries).
 */
internal const val MDBLIST_UP_NEXT_CONCURRENCY =
    4

/**
 * How long after it airs an episode still counts as news: the window the
 * arrival badges read ("New Season" / "New Episode"), and the one the local
 * next-up card uses to decide a premiere is a season RETURN rather than one
 * more episode.
 *
 * Seven days is the same week a tracker's own "new" flag covers, so a card
 * stops claiming to be news at the point the next episode is usually out.
 */
internal const val NEW_RELEASE_WINDOW_DAYS =
    7

@Immutable
data class Rail(
    val addonName: String,
    val catalogName: String,
    val type: String,
    val items: List<MetaPreview>,
    val catalogId: String? = null,
    val baseUrl: String? = null,
    // Landscape-card artwork per item id ("movie:tmdb:603" style key):
    // resolved backdrop + clearlogo, filled when the landscape toggle is
    // on. Poster mode never reads these.
    val landscapeArt: Map<String, LandscapeArt> = emptyMap(),
    // Draw each card's position as a rank number, the way a "Top 10" row
    // reads. Only the pinned "Top ... Today" rows (and their kids-profile
    // stand-ins) are rankings: every other rail arrives in an order the add-on
    // chose to be browsed, not one it claims is a standing.
    //
    // The number is the rail's own order and not a field of the item, because
    // the add-on sends its ranking as the order of its catalog and these rails
    // keep it. That same artwork is the reason the number is not simply shown
    // with it: the pinned backdrops carry a burned-in logo, which is what made
    // these rows TMDB-art rows in the first place (see
    // LandscapeArtRequest.tmdbOnly), and TMDB art has no number on it. So the
    // card draws it, or it is not shown at all.
    val ranked: Boolean = false,
    /**
     * Id of the user-built catalog this rail was composed from, or null for a
     * row that came from an add-on (or from one of the app's own hardcoded
     * rails).
     *
     * Exactly the same role a manifest URL plays for an add-on rail: it is what
     * the Home arrangement keys the rail by (see
     * `KBHomeOrderPrefs.customCatalogKey`), so a built catalog is pinned, moved
     * and hidden like every other rail. It is also the one thing that tells the
     * merge apart from a HARDCODED row, which is otherwise the same shape (a
     * null [baseUrl], no manifest to key against).
     */
    val customCatalogId: String? = null
)

enum class UpNextBadge {
    CONTINUE_WATCHING,
    NEXT_UP,
    NEW_EPISODE,
    NEW_SEASON
}

/**
 * Where a card's resume point came from.
 *
 * The rail always merges all of them; the viewer's
 * [com.kennyb1201.kbstream.data.settings.ResumeAuthority] decides which one wins
 * a title they all know (see [resumeAuthorityWinner]). [LOCAL] also covers the
 * Upcoming rail's computed next episodes, which carry no tracker session at
 * all.
 */
enum class ResumeSource {
    LOCAL,
    SIMKL,
    MDBLIST,
    TRAKT,

    /**
     * BingeCat's watched history, read as a next-episode leg.
     *
     * Added for the leg itself: its cards have to seed their own feed slot and
     * cluster with their twins like any other tracker card. Deliberately NOT
     * added to [com.kennyb1201.kbstream.data.settings.ResumeAuthority] - that
     * enum is the viewer's choice of whose position wins, BingeCat is not
     * offered as one, and a BINGECAT card therefore never wins a cluster as the
     * authority's pick; it competes on the ordinary order like any other
     * unpreferred card.
     */
    BINGECAT,

    /**
     * The read-only anime legs (spec 2026-11-13, F2): an AniList or Kitsu
     * public list's in-progress anime. Same rule as BingeCat - they are legs,
     * not resume authorities, so neither is offered in
     * [com.kennyb1201.kbstream.data.settings.ResumeAuthority] and both compete
     * on the ordinary order.
     */
    ANILIST,
    KITSU,

    /**
     * MyAnimeList's own list, as a Continue Watching leg (spec 2026-11-29, G4).
     *
     * The third anime leg and the same rule again: MAL is a card source, not a
     * resume authority - adding it to
     * [com.kennyb1201.kbstream.data.settings.ResumeAuthority] would offer a
     * preference no viewer asked for, so a MAL card competes on the ordinary
     * order and never wins a cluster as the authority's pick.
     */
    MAL
}

@Immutable
data class UpNextItem(
    val id: String,
    val title: String,
    val poster: String?,
    val badge: UpNextBadge,

    // Display metadata
    val showTitle: String? = null,
    val episodeTitle: String? = null,
    val episodeDescription: String? = null,
    val tmdbRating: Double? = null,
    val imdbRating: Double? = null,
    val runtimeMinutes: Int? = null,
    val remainingMinutes: Int? = null,
    val episodesRemaining: Int? = null,
    val episodesWatched: Int? = null,    val episodesTotal: Int? = null,
    val episodeThumbnail: String? = null,
    val backdrop: String? = null,
    val clearLogo: String? = null,

    // Upcoming-rail items only: the relative air-date label ("Today",
    // "In 5 days") and the absolute calendar date ("Mon, Sep 15") so the
    // hero can say "Airs Tomorrow" with the real date underneath.
    val airDateLabel: String? = null,
    val airDateFull: String? = null,
    /** Batch D: semantic label kind; logic branches on this, never the text. */
    val airDateKind: AirDateLabelKind? = null,
    /** Batch D: ISO air date for enum+date snapshot/repair keys and migration. */
    val airDateIso: String? = null,

    val subtitle: String? = null,
    /** Fraction 0..1 (see ProgressFraction / ProgressUnits; never 0..100). */
    val progressPercent: Float? = null,
    val streamUrl: String? = null,
    val parentId: String? = null,
    val parentType: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeStreamId: String? = null,
    val startPositionMs: Long = 0L,
    /** Batch I1: true when startPositionMs is synthesized (runtime x percent), never a seek point. */
    val resumePositionDerived: Boolean = false,
    val recencyTimestamp: Long = 0L,

    /**
     * Raw watch_history row id backing this item ("history:..." without the
     * prefix). Non-history items (SIMKL) leave it null. Long-press Remove
     * uses it to fall back when parentId is unavailable.
     */
    val historyRowId: String? = null,

    /** Which source produced this card's resume point (see [ResumeSource]). */
    val resumeSource: ResumeSource = ResumeSource.LOCAL,

    /**
     * Simkl /sync/playback session id when this card came from a paused
     * Simkl playback session. Long-press Remove deletes the session so the
     * card stops reappearing from the remote Continue Watching feed.
     */
    val playbackId: Int? = null,

    /**
     * True when this card's episode is the last aired episode of its
     * season. Renders as the "SEASON FINALE" tag on the rail and hero.
     */
    val isSeasonFinale: Boolean = false,

    /**
     * True when this card's episode is the show's final aired episode
     * (the last episode of the last aired season). Takes precedence over
     * [isSeasonFinale] and renders as the "SERIES FINALE" tag.
     */
    val isSeriesFinale: Boolean = false,

    /** Batch E3: marker state inherited from watched progress. */
    val isWatched: Boolean = false,
    val isPartiallyWatched: Boolean = false,
    /** Batch E3: finale flag shared with Calendar/Continue Watching badges. */
    val isFinale: Boolean = false,

    /**
     * TMDB "next episode to air" for this title (season, episode number
     * and air date), captured from the same detail response the Continue
     * Watching enrichment already fetches — so the Upcoming rail costs no
     * extra network calls. Null when unknown / not a returning series.
     */
    val nextEpisodeAir: TmdbEpisodeAirInfo? = null,

    /**
     * Batch H: a watchlist movie's upcoming digital release date (ISO).
     * Upcoming builds a digital-release card from this and never an episode.
     */
    val digitalReleaseDate: String? = null,

    /** Batch H: AniList's exact next-airing instant and absolute episode. */
    val nextAiringAtSeconds: Long? = null,
    val nextAiringEpisodeNumber: Int? = null,

    /** TMDB show id when enrichment resolved one, for episode-title fallback. */
    val tmdbId: Int? = null,

    /**
     * True while this card is a CARRIED advance card (`nextup:`) - the rail's
     * own copy from the previous rail, or the set the last launch stored - and
     * the walk that rebuilds those cards has not answered yet (spec 2026-12-10,
     * F1).
     *
     * The card paints first on purpose: the local half must not wait for the
     * walk. What the mark buys is the evidence gate in front of that paint
     * (see [provisionalAdvanceVerdicts] and
     * `HomeViewModel.dropHeldAdvanceCards`): a carried card can be held when
     * this device's own completed rows, or the feeds' caught-up verdict, prove
     * it is stale. It is cleared by the fresh walk answer, which replaces the
     * slot wholesale - so a fresh card is never held by that gate, and a card
     * the walk no longer offers cannot come back.
     *
     * Deliberately NOT drawn, persisted or read by any surface: it is the
     * publish path's own note about where a card came from, so it stays out of
     * [com.kennyb1201.kbstream.ui.home.CwCardFingerprint].
     */
    val advanceProvisional: Boolean = false
) {

    /**
     * The watched count the hero's "X of Y aired episodes watched" line shows -
     * reported as 0 rather than as nothing whenever the total is known.
     *
     * [episodesWatched] is null for a title with no COMPLETED episode yet: the
     * local-history builder stores the count with `takeIf { it > 0 }`, so a show
     * the viewer has just started arrives with a total and no count at all - and
     * the hero, which needs both halves to make a sentence, showed no episode
     * line for exactly the case the line is asked about (reported: started a
     * show, paused mid-episode 1, and the hero was the only card without a
     * count, since every other show had at least one episode finished).
     *
     * A known total with no count means zero watched. A movie, or a show whose
     * episode list never resolved, has no total - and those still get no line,
     * because there is nothing truthful to say. The count is clamped to the
     * total so a stale watched tally cannot read "13 of 12".
     */
    val episodesWatchedForDisplay: Int?
        get() = episodesTotal
            ?.takeIf { it > 0 }
            ?.let { total -> (episodesWatched ?: 0).coerceIn(0, total) }
}

/**
 * Media type as the Continue Watching dedupe rule sees it. Anything the app
 * cannot place (a rail type like "anime") collapses to "unknown" rather than
 * inventing a second bucket for the same show.
 */
/**
 * Batch A2/A3: the cache key for one Upcoming partial-leg result. The profile
 * identity and the kids ceiling are BOTH part of the key, so tightening (or
 * loosening) a ceiling can never serve a result built under the old one and a
 * TTL hit always re-gates or misses (spec 2026-12-22, Batch A).
 */
internal fun upcomingLegCacheKey(profileId: String?, kidsMaxAge: Int?): String =
    "${profileId.orEmpty()}:${kidsMaxAge?.toString() ?: "all"}"

internal fun upNextMediaType(type: String?): String =
    when (type?.trim()?.lowercase()) {
        "movie" -> "movie"
        "series", "show", "tv" -> "series"
        else -> "unknown"
    }

/**
 * Batch A3: one canonical type resolution for identity keys. An unknown or
 * blank type is resolved to series (the Continue Watching default) instead of
 * emitting an orphan `parent:unknown:<id>` key that a rebuilt series card can
 * never match.
 */
internal fun upNextCanonicalMediaType(
    type: String?,
    season: Int? = null,
    episode: Int? = null
): String {
    val resolved = upNextMediaType(type)
    if (resolved != "unknown") return resolved
    return if (season != null && episode != null) "series" else "series"
}

/**
 * Dedupe id form: "tt..." stays as it is, prefixed ids lose their prefix
 * ("tmdb:123", "simkl:9", "tvdb:456" and "trakt:789" become "123" / "9" /
 * "456" / "789").
 *
 * A row filed under a prefix this function did NOT unwrap kept the prefix in its
 * key, so its "parent" identity never met the bare number another side builds -
 * ids and title both correct, still unmatchable. The prefix vocabulary is the
 * one [RAW_ID_PREFIXES] already recognises; the function is shared by every side
 * of every comparison that uses it, so same-flavor pairs cannot be affected by
 * it.
 */
internal fun upNextIdentifier(rawId: String?): String? {
    if (rawId.isNullOrBlank()) return null

    val trimmed = rawId.trim().lowercase()
    if (trimmed.startsWith("tt")) return trimmed

    val tokens = trimmed.split(':').filter { it.isNotBlank() }
    // Batch A2: keep the id namespace. A bare number is ambiguous across
    // tmdb/simkl/tvdb/trakt, so it is kept under "raw:" and never widened to
    // a colliding namespace during a lookup or migration.
    val namespaceIndex = tokens.indexOfFirst { it in ID_NAMESPACES }
    if (namespaceIndex >= 0) {
        val namespace = tokens[namespaceIndex]
        val rest = tokens.drop(namespaceIndex + 1).joinToString(":")
        if (rest.isNotBlank()) {
            if (namespace == "imdb") {
                val imdb = rest.substringAfterLast(':')
                return if (imdb.startsWith("tt")) imdb else null
            }
            return "$namespace:$rest"
        }
    }

    val tt = tokens.firstOrNull { it.startsWith("tt") && it.length > 2 }
    if (tt != null) return tt

    val remaining = tokens.filterNot { it in ID_WRAPPER_TOKENS }.joinToString(":")
    if (remaining.isBlank()) return null
    return "raw:$remaining"
}

private val ID_NAMESPACES = setOf("tmdb", "simkl", "tvdb", "trakt", "imdb")

private val ID_WRAPPER_TOKENS = setOf(
    "parent",
    "movie",
    "series",
    "show",
    "tv",
    "nextup",
    "bingecat",
    "anilist",
    "kitsu",
    "mal",
    "addon",
    "history",
    "raw"
)

/**
 * The legacy bare id form, used only where a numeric id (or a TMDB resolver
 * key) is needed. Identity keys and suppression/dismissal keys must use
 * [upNextIdentifier] so namespaces never collide.
 */
internal fun upNextBareId(rawId: String?): String? {
    if (rawId.isNullOrBlank()) return null
    val trimmed = rawId.trim().lowercase()
    if (trimmed.startsWith("tt")) return trimmed
    var value = trimmed
    while (true) {
        val prefix = LEGACY_IDENTIFIER_PREFIXES.firstOrNull { value.startsWith(it) } ?: break
        value = value.removePrefix(prefix)
        if (value.startsWith("tt")) return value
    }
    return value.takeIf { it.isNotBlank() }
}

private val LEGACY_IDENTIFIER_PREFIXES = listOf(
    "parent:",
    "movie:",
    "series:",
    "show:",
    "imdb:",
    "tmdb:",
    "simkl:",
    "tvdb:",
    "trakt:"
)

/**
 * A card's title key, built from a raw name rather than from an item - the form
 * the completion marks need, and the ONE construction both sides route through
 * ([upNextTitleKey] is this, plus the empty key a blank title has always had).
 *
 * The name is reduced by [titleIdentityName], which the ownership key beside it
 * uses too: two title keys that disagree
 * about punctuation are two keys that never meet, which is how a finished
 * show's card survived every merge ("R.J. Decker" vs "RJ Decker").
 */
internal fun upNextTitleKeyFor(title: String?, parentType: String?): String? {
    // The normaliser itself lives beside the ownership key, which builds the
    // same shape from the other side (see TitleProfileOwnership): sharing it is
    // what makes "the two keys cannot drift" true by construction rather than
    // by a test noticing afterwards.
    val normalized = titleIdentityName(title) ?: return null
    return "title:${upNextMediaType(parentType)}:$normalized"
}

/** Id prefixes that are internal lookup keys, never part of a title. */
private val RAW_ID_PREFIXES = setOf(
    "tmdb", "imdb", "simkl", "tvdb", "trakt", "kitsu", "mal", "anilist", "anidb"
)

/**
 * True when [value] is an internal media id rather than a name.
 *
 * Cards reach the rail titled with one of these when the source's own name
 * field was missing or its enrichment failed: "tmdb:12345", "tt0111161", or a
 * bare "12345". The tell is that the same failure is what leaves the card
 * with no artwork, so those two symptoms travel together - which is why a
 * bare number is only an id when the card has NO poster. Real titles are
 * numbers too ("1917", "2012"), and the prefixed forms are unambiguous.
 */
internal fun looksLikeRawMediaId(
    value: String,
    hasArtwork: Boolean = true
): Boolean {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return false

    // tt0111161
    if (
        trimmed.startsWith("tt", ignoreCase = true) &&
        trimmed.length > 2 &&
        trimmed.substring(2).all { it.isDigit() }
    ) {
        return true
    }

    // tmdb:12345 / imdb:tt0111161 / simkl:123 / tvdb:456, and multi-segment
    // ids like tmdb:12345:3:17 (each colon-segment must itself be numeric, so
    // the colons cannot slip past the check).
    val prefix = trimmed.substringBefore(":", missingDelimiterValue = "")
    if (prefix.lowercase() in RAW_ID_PREFIXES) {
        val rest = trimmed.substringAfter(":", missingDelimiterValue = "")
        if (
            rest.isNotEmpty() && rest.split(":").all { seg ->
                seg.isNotEmpty() && seg.substringAfter("tt").all { it.isDigit() }
            }
        ) {
            return true
        }
    }

    // Bare number: only an id when nothing identifies the card as a real
    // title, i.e. it has no artwork either.
    return !hasArtwork && trimmed.all { it.isDigit() }
}

/**
 * A card's display title, or null when there is no real name to show.
 *
 * Blank and id-like names both mean "this card has no title". Callers fall
 * back to a resolved name or skip the card; putting an internal id on screen
 * is what made the phantom duplicates so confusing - they could not even be
 * paired with the right card by name.
 */
internal fun upNextDisplayTitleOrNull(
    raw: String?,
    hasArtwork: Boolean = true
): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    if (looksLikeRawMediaId(trimmed, hasArtwork)) return null
    return trimmed
}

/** What the player falls back to when a card has no name to give it. */
internal const val UNKNOWN_SHOW_NAME = "Unknown Show"

/**
 * Whether [raw] is the placeholder rather than a name (spec 2026-11-16).
 *
 * The literal is what the app PRINTS when nothing names a card - and a stored
 * history row can therefore carry it: an older build persisted the player's
 * fallback name into the row's own `name` field. Read back as a name it beats
 * every real one, because it is neither blank nor id-like, which is how a
 * Continue Watching card for Forbidden History printed "Unknown Show" over
 * correct art, a correct episode label and the right ids (tt4192786 / tmdb
 * 73626). A placeholder is a missing name, never a name.
 */
internal fun upNextNameIsPlaceholder(raw: String?): Boolean =
    raw?.trim()?.equals(UNKNOWN_SHOW_NAME, ignoreCase = true) == true

/**
 * The name a card prints for its show, in the Detail screen's order: the
 * source's own name, then the TMDB detail's name, then its title.
 *
 * The source name is gated twice - [upNextDisplayTitleOrNull] rejects a blank or
 * an internal id, [upNextNameIsPlaceholder] rejects the placeholder - and only a
 * name that survives both is taken over the detail's. A card whose detail knows
 * the show gets the detail's name; a card no source can name is null here, and
 * the caller decides between dropping it and printing the literal.
 *
 * One asymmetry, deliberate: a source that carried the PLACEHOLDER, and a detail
 * that cannot name the show either, gets the placeholder back rather than null.
 * That card exists today - "Unknown Show" over its art and episode label - and it
 * must not vanish because the app stopped trusting its stored name (spec
 * 2026-11-16, and the settler that keeps the literal for a card with no name
 * anywhere). A source that offered NOTHING still answers null: a card nobody can
 * name was never drawn, and this does not start drawing it.
 *
 * [sourceHasArtwork] is the source's own art signal (a bare-number name is an id
 * only when the row has nothing else to identify it); the detail's name needs no
 * such allowance, because a resolved detail IS the identification.
 */
internal fun upNextCardNameOrNull(
    sourceName: String?,
    detailName: String?,
    detailTitle: String?,
    sourceHasArtwork: Boolean
): String? {
    val source = upNextDisplayTitleOrNull(sourceName, sourceHasArtwork)
    if (source != null && !upNextNameIsPlaceholder(source)) return source
    upNextDisplayTitleOrNull(detailName, true)?.let { return it }
    upNextDisplayTitleOrNull(detailTitle, true)?.let { return it }
    return source
}

/**
 * Whether a Continue Watching row's card is a ZOMBIE: a row filed under an id
 * that names no title, with nothing else to draw or say.
 *
 * The reported failure was a rail of black tiles whose only text was an episode
 * title twice, and Detail opening on the raw id (`tmdb:3634822`) - rows written
 * under an id whose title does not exist. Such a card can name neither its show
 * nor its art, and the builder already refuses a card titled with an internal
 * id; this extends that principle to a card that cannot name itself at all.
 *
 * The lookup's KIND is load-bearing, not a detail: [TmdbDetailLookup.NotFound]
 * is TMDB saying the id names no title, and it is the only verdict that drops a
 * card. A [TmdbDetailLookup.Transient] failure means we could not ask - an
 * outage, a quota trip, a timeout - and dropping on that would empty Continue
 * Watching every time TMDB hiccups. Art on the row keeps the card whatever the
 * lookup said (a failed lookup must not blank a card that already had a
 * backdrop), and so does any name that resolved.
 *
 * Only the CARD is dropped. The history row keeps the resume point, stays
 * resumable from search and the Library, and a fresh correct play supersedes it.
 *
 * The condition is three parts and stays three parts - a verdict that names no
 * title ([namesNoTitle]), no artwork, and no name that resolved - but the SET of
 * such verdicts is two: a 404, and an id of a shape no lookup can ask about (see
 * [TmdbDetailLookup.Unresolvable]). The first cut of this rule knew only the
 * 404, and three of the four id flavors the builders see never produced one -
 * which is why the cards survived it.
 */
internal fun dropsZombieCard(
    lookup: TmdbDetailLookup,
    hasArtwork: Boolean,
    resolvedName: String?
): Boolean =
    lookup.namesNoTitle && !hasArtwork && resolvedName == null

/**
 * Whether the Continue Watching / Up Next builders write their drop-decision
 * trace line.
 *
 * On, like [com.kennyb1201.kbstream.data.simkl.UPCOMING_DIAGNOSTICS] and for the
 * same reason: a card that is missing cannot say why it is missing, and the Nov
 * 2026 investigation had three logcat dumps that proved it. One line per card per
 * build is cheap next to guessing - flip this off once the rail stops
 * misbehaving.
 */
internal const val UP_NEXT_DIAGNOSTICS = true

/**
 * The shape of a raw id, in the words a trace needs: which lookup it takes, if
 * any.
 *
 * Named rather than inlined into the trace line so the same vocabulary is used
 * by every builder, and so "the row travelled on an unhandled shape" - the hole
 * this whole bug class lived in - is visible as `shape=slug` in one line.
 */
internal fun upNextIdShape(rawId: String?): String {
    val trimmed = rawId?.trim().orEmpty()
    return when {
        trimmed.isEmpty() -> "blank"
        trimmed.startsWith("tmdb:", ignoreCase = true) -> "tmdb"
        trimmed.startsWith("tt", ignoreCase = true) -> "imdb"
        trimmed.startsWith("tvdb:", ignoreCase = true) -> "tvdb"
        trimmed.all(Char::isDigit) -> "number"
        else -> "slug"
    }
}

/**
 * One line naming the drop decision the builder just took, and the three facts
 * it took it on.
 *
 * [source] is the builder (`local`, `local-nextup`, `simkl`, `trakt`,
 * `mdblist`), because the same dead id can arrive on a history row and on a
 * tracker session, and only the card family's own name says which one produced
 * the card that survived. [dropped] is the decision itself, so a KEPT card maps
 * to the rule that saved it (the verdict, its art, or its name).
 */
internal fun upNextZombieDiagLine(
    source: String,
    parentId: String?,
    lookup: TmdbDetailLookup,
    hasArtwork: Boolean,
    resolvedName: String?,
    dropped: Boolean
): String =
    "zombie source=$source id='${parentId.orEmpty()}' shape=${upNextIdShape(parentId)} " +
        "verdict=${lookup.label} artwork=$hasArtwork name=${resolvedName ?: "-"} " +
        "-> ${if (dropped) "drop" else "keep"}"

/**
 * One line per Simkl card a Continue Watching gate dropped (spec 2026-11-29,
 * G8), in the zombie line's shape: the loader's summary line shows the drop
 * COUNT, and this says which card and which gate - the field test has to tell
 * "gated" from "never arrived".
 *
 * [gate] is `resolver-null` (the season walk counted the show and found nothing
 * left) or `caught-up` (the resolver answered a pair whose totals say every
 * aired episode is watched).
 */
internal fun upNextSimklGateDiagLine(
    sourceId: String?,
    title: String?,
    season: Int?,
    episode: Int?,
    gate: String
): String =
    "simkl gate=$gate id='${sourceId.orEmpty()}' title='${title.orEmpty()}' " +
        "pair=${season?.toString() ?: "-"}/${episode?.toString() ?: "-"} -> drop"

/** A verdict's name for the trace line (the class names, not `toString()`). */
private val TmdbDetailLookup.label: String
    get() = when (this) {
        is TmdbDetailLookup.Found -> "Found"
        TmdbDetailLookup.NotFound -> "NotFound"
        TmdbDetailLookup.Transient -> "Transient"
        TmdbDetailLookup.Unresolvable -> "Unresolvable"
    }

/**
 * The name a Continue Watching / Up Next card hands the PLAYER, i.e. the
 * `StreamsTarget.displayName` that becomes `itemName`.
 *
 * This is the show name: it is what the Up Next panel prints as the title of
 * the episode coming next, and what the autoplay handoff copies into the next
 * session. [cardTitle] ([UpNextItem.title]) is usually exactly that - but when
 * the source's own name was missing and enrichment failed it is the internal id
 * instead ("tmdb:114666"). [upNextDisplayTitleOrNull] already keeps such a name
 * off the CARD; the play path used to copy the raw field straight into the
 * target, so the id reached the player anyway, was printed as the show title,
 * and rode the handoff into every episode after it.
 *
 * The chain never ends on an id: the card title, then [showTitle], then
 * [composedTitle] (the "S4 E41 • Name" field), then [UNKNOWN_SHOW_NAME].
 *
 * [composedTitle] gets one extra condition. It is built by appending the
 * season/episode marker to the CARD title, so an id-like card title makes it
 * "tmdb:114666 S4 E41" - which is NOT [looksLikeRawMediaId] (the marker stops it
 * being all-numeric) even though it still prints an internal id. So the composed
 * field is only trusted when there was no id-like card title for it to inherit
 * from; otherwise the literal is better than an id with a suffix.
 */
internal fun upNextPlayerDisplayName(
    cardTitle: String?,
    showTitle: String?,
    composedTitle: String?,
    hasArtwork: Boolean,
    fallback: String = UNKNOWN_SHOW_NAME
): String {
    upNextDisplayTitleOrNull(cardTitle, hasArtwork)?.let { return it }
    upNextDisplayTitleOrNull(showTitle, hasArtwork)?.let { return it }
    if (!looksLikeRawMediaId(cardTitle.orEmpty(), hasArtwork)) {
        upNextDisplayTitleOrNull(composedTitle, hasArtwork)?.let { return it }
    }
    return fallback
}

/**
 * [upNextDisplayTitleOrNull] for the handoff paths, which carry only the name a
 * running session already had and have no second field to fall back to.
 *
 * The autoplay and picker-restore paths copy the session's `itemName` into the
 * next target's `displayName`; a session that was launched before the name was
 * sanitized (or by a route that never sanitized it) would otherwise propagate an
 * internal id into every episode after it. The literal is the honest answer.
 */
internal fun upNextPlayerNameOrUnknown(name: String?, hasArtwork: Boolean): String =
    upNextDisplayTitleOrNull(name, hasArtwork) ?: UNKNOWN_SHOW_NAME

/**
 * The small season/episode label a rail card carries - "S2 E8".
 *
 * Both Home rails that print a pair read it: the Continue Watching hero line and
 * cards, and the Upcoming cards, so "S02 · E08" beside "S2 E8" on one screen is
 * not a thing that can happen. The Continue Watching long-press menu reads it
 * too.
 *
 * Extracted from the card so the one thing that must never happen here can be
 * pinned by a test: printing an episode number the sources never really named.
 * A tracker and an add-on both spell "no episode" as 0 (see
 * [com.kennyb1201.kbstream.data.namedEpisodeNumber]), and formatting that
 * straight through is what put a rail of cards reading "S2 E0" over blank
 * artwork in front of a viewer. The season half is still worth saying on its
 * own; when neither half is a real number the label goes away rather than
 * becoming an empty "S2 E0" shape.
 *
 * The pair is UNPADDED ("S2 E8", not "S02 · E08"): this is a glanceable corner
 * caption, not a column to sort by, and the zeroes only made the numbers read
 * like a form field. The television rail, its hero line and the phone's own
 * card all format through here, so the three cannot number one episode two
 * ways.
 */
internal fun upNextEpisodeLabel(
    season: Int?,
    episode: Int?
): String? {
    val named =
        namedEpisodeNumber(episode)

    return when {
        season != null && named != null ->
            "S$season E$named"

        season != null ->
            "S$season"

        named != null ->
            "E$named"

        else ->
            null
    }
}

/**
 * The season/episode pair a Continue Watching card should print, given the
 * watch-history row's own pair and the episode the show resolved to continue
 * at.
 *
 * A resume row does not always name an episode. A row written as "season 2,
 * episode 0" (before the 0-is-not-an-episode rule) or one a hand-off wrote
 * with a season but no episode reaches the builder as season 2 with no
 * episode, and the card then printed the season alone - "S02" with no episode
 * beside it - even though the show's next episode was perfectly well known.
 * The pair is therefore completed from the resolution, and only from it:
 *
 *  - a row that already names a real episode keeps its own pair, untouched, so
 *    a genuine resume still points at the episode it was paused on;
 *  - a row with no episode takes the resolved pair WHOLE (both season and
 *    episode), never the row's season spliced onto the resolved episode:
 *    that splice manufactured S1E17 from an S1 season-only row and an S3E17
 *    resolution (spec 2026-12-29, A1);
 *  - with no resolved episode the row keeps its season alone;
 *  - a row with an episode but no season keeps its episode and invents no
 *    season, because the resolution cannot know which season that episode
 *    belonged to.
 */
internal fun upNextCardEpisodePair(
    rowSeason: Int?,
    rowEpisode: Int?,
    resolvedSeason: Int?,
    resolvedEpisode: Int?
): Pair<Int?, Int?> {

    val namedRowEpisode =
        namedEpisodeNumber(rowEpisode)

    if (namedRowEpisode != null) {
        return rowSeason to namedRowEpisode
    }

    val namedResolvedEpisode = namedEpisodeNumber(resolvedEpisode)
    if (namedResolvedEpisode != null) {
        return resolvedSeason to namedResolvedEpisode
    }

    return rowSeason to null
}

/**
 * Local-history parent ids that describe a show: the id a Continue Watching
 * row is keyed by plus the twins the SAME show is stored under.
 *
 * The same title arrives under more than one id flavor - TMDB search results
 * and the kids rails carry "tmdb:<n>", add-on catalogs and Continue Watching
 * carry "tt..." - and playback history is written under whichever flavor
 * started it. Reading only the row's own flavor is what made Continue Watching
 * blind to watch state the detail screen could see: the show resolved no
 * watched episode, so its card fell back to "season 1 episode 1" while its
 * episode markers were ticked on Detail. Every local history read that feeds
 * the series resolution goes through this list (the detail screen's twin of
 * this rule lives in DetailViewModel.localHistoryParentIds).
 */
internal fun localHistoryParentIdsForShow(
    parentId: String,
    tmdbShowId: Int?,
    imdbId: String? = null,
    tvdbId: Int? = null
): List<String> {
    if (parentId.isBlank()) return emptyList()

    val ids = linkedSetOf(parentId)

    // A synthetic / unresolved id (-1) must never become a fake "tmdb:-1" key.
    val tmdbId =
        tmdbShowId?.takeIf { it > 0 }
    if (tmdbId != null) {
        ids += "tmdb:$tmdbId"

        // The BARE number is a flavor of its own: catalogs emit unprefixed
        // numeric ids (`fetchEnrichedMeta` reads one as a TMDB id) and
        // [upNextIdentifier] already treats "4567" as the same show as
        // "tmdb:4567" - so a row filed under "4567" was invisible here, and
        // the read looked complete because a list missing a flavor looks
        // exactly like one that has nothing to match.
        ids += tmdbId.toString()
    }

    imdbId
        ?.trim()
        ?.takeIf { it.startsWith("tt") }
        ?.let { ids += it }

    // TVDB-sourced add-ons file their rows under "tvdb:<n>". The id comes off
    // the same `/external_ids` answer the IMDb twin does (see
    // TmdbRepository.resolveTvdbId), so covering it costs no extra request.
    tvdbId
        ?.takeIf { it > 0 }
        ?.let { ids += "tvdb:$it" }

    return ids.toList()
}

/**
 * Whether the IMDb twin of a show is UNKNOWN - i.e. a history read built from
 * [localHistoryParentIdsForShow] may be blind to "tt..."-filed rows.
 *
 * The twin list only adds the IMDB flavor when the lookup answered, so a failed
 * lookup silently narrows the read: Continue Watching then reads the `tmdb:<n>`
 * rows alone, finds none of the "tt..."-filed completions, and walks from the
 * furthest episode it DOES see - printing the finished episode as "next up" on
 * a cold build. Because the narrowed list still looks like a normal list, the
 * preload had no way to report the hole; this predicate is that report.
 *
 * "Unknown" is narrowed deliberately, because the two null answers from
 * `TmdbRepository.resolveImdbId` mean different things:
 *
 * - A FAILED lookup (network, quota, cancellation) records nothing. The twin
 *   may well exist, so the read may be blind: unknown.
 * - A SUCCESSFUL blank answer records a miss (`resolutionMissTtlMs`). TMDB says
 *   there is no mapping, the twin genuinely adds nothing, and a show with no
 *   IMDb record must not be permanently unreadable: proven absent.
 *
 * A `tt...` parent id is its own twin (`localHistoryParentIdsForShow` keeps the
 * row's own flavor first), and a show with no TMDB id was never looked up at
 * all - neither is blind.
 *
 * @param tmdbId the show's TMDB id; 0 or less means no lookup was attempted.
 * @param imdbId the resolved IMDb id, null/blank when the lookup did not answer.
 * @param parentId the id the history read is keyed by.
 * @param missRecorded whether the repository currently holds a proven
 *   no-mapping answer for this TMDB id.
 * @return true when the read may be blind to the other id flavor.
 */
internal fun isImdbTwinUnknown(
    tmdbId: Int,
    imdbId: String?,
    parentId: String,
    missRecorded: Boolean
): Boolean {
    if (tmdbId <= 0) return false
    if (!imdbId.isNullOrBlank()) return false
    if (parentId.trim().startsWith("tt", ignoreCase = true)) return false
    return !missRecorded
}

/**
 * The TVDB half of [isImdbTwinUnknown], same rule and same exemptions.
 *
 * `localHistoryParentIdsForShow` only adds the `tvdb:<n>` flavor when the
 * lookup answered, so a FAILED lookup narrows the read silently - the same
 * blindness the IMDb twin had, one flavor over. A `tvdb:`-keyed row is its own
 * twin, and a proven "TMDB has no TVDB id" answer is not blindness.
 *
 * @param tvdbId the resolved TVDB id; 0 or less means no usable answer.
 * @param missRecorded whether the repository holds a proven no-mapping answer.
 */
internal fun isTvdbTwinUnknown(
    tmdbId: Int,
    tvdbId: Int?,
    parentId: String,
    missRecorded: Boolean
): Boolean {
    if (tmdbId <= 0) return false
    if (tvdbId != null && tvdbId > 0) return false
    if (parentId.trim().startsWith("tvdb:", ignoreCase = true)) return false
    return !missRecorded
}

/**
 * Whether the id list [localHistoryParentIdsForShow] built may be BLIND to a
 * flavor - either twin failed to resolve without a proven miss.
 *
 * One aggregate because every consumer of the flag (the watched-state
 * preload, its incomplete-state set, and through it the advance-card and
 * caught-up rules) cares about the same fact: "this read may not be the whole
 * story". Reporting the twins separately would invite a caller to handle one
 * and forget the other, which is exactly how the TVDB hole survived the IMDb
 * fix.
 */
internal fun isIdTwinReadIncomplete(
    tmdbId: Int,
    imdbId: String?,
    tvdbId: Int?,
    parentId: String,
    imdbMissRecorded: Boolean,
    tvdbMissRecorded: Boolean
): Boolean =
    isImdbTwinUnknown(
        tmdbId = tmdbId,
        imdbId = imdbId,
        parentId = parentId,
        missRecorded = imdbMissRecorded
    ) || isTvdbTwinUnknown(
        tmdbId = tmdbId,
        tvdbId = tvdbId,
        parentId = parentId,
        missRecorded = tvdbMissRecorded
    )

/**
 * The Home hero's Continue Watching line: the card's own season/episode label
 * behind its action prefix ("Resume  •  S2 E8").
 *
 * The hero sits directly above the rail, and it used to format the season and
 * episode itself. That meant the card's own rule (see [upNextEpisodeLabel])
 * only ever reached the rail: for the very card whose corner had been fixed,
 * the hero still read "Resume  •  S2 E0", which is what made the fix look
 * like it had not taken. Both surfaces now spell the pair the same way, and a
 * prefix with nothing to attach to stays a bare prefix.
 */
internal fun upNextHeroEpisodeLabel(
    prefix: String,
    season: Int?,
    episode: Int?
): String =
    upNextEpisodeLabel(season, episode)
        ?.let { label -> "$prefix  •  $label" }
        ?: prefix

/**
 * Title key: the fallback identity of a show when its ids disagree.
 *
 * Routed through [upNextTitleKeyFor] so a card and a completed row can never
 * disagree about how a title is spelled - they used to be two constructions, and
 * only one of them is what the drop's mark builds. A blank title keeps the empty
 * key it has always had, since [upNextShowKey] falls back to it.
 */
internal fun upNextTitleKey(item: UpNextItem): String =
    upNextTitleKeyFor(item.title, item.parentType)
        ?: "title:${upNextMediaType(item.parentType)}:"

/**
 * This card's pass through the hidden-titles filter (see
 * [upNextHiddenDecision] for the rule and why the identity had to widen).
 *
 * The only part that belongs to the rail rather than to the rule is the lookup:
 * a card that arrived without a show title takes its show's name from the
 * parent row, which HomeViewModel publishes off the same history read these
 * cards are built from (see `continueWatchingShowNames`). Both spellings a card
 * can carry are tried - the parent id as the rail keys it, and the history row
 * id it was built from.
 */
internal fun UpNextItem.hiddenDecision(
    hiddenKeys: Set<String>,
    showNamesFromHistory: Map<String, String>
): UpNextHiddenDecision =
    upNextHiddenDecision(
        hiddenKeys = hiddenKeys,
        parentType = parentType,
        title = title,
        showTitle = showTitle,
        episodeTitle = episodeTitle,
        season = season,
        episode = episode,
        parentId = parentId,
        id = id,
        tmdbId = tmdbId,
        historyRowId = historyRowId,
        showNameFromHistory = historyShowName(showNamesFromHistory)
    )

/**
 * The token a Continue Watching card's line carries when the card was withheld
 * because its episode has not aired yet (see [upNextUnairedForCW]).
 *
 * It rides the same `cw.filter:` line the hidden-titles pass writes, because
 * that is the line a paste carries: the `cw skip` logcat lines never reach one,
 * so a rule whose verdict is only in logcat is a rule a report cannot check.
 */
internal const val CW_UNAIRED_DROP_SUFFIX = " dropped=unaired"

/**
 * True when a Continue Watching card must be withheld because the episode it
 * points at has not aired yet.
 *
 * Reported 2026-11-13 (build 0.9.267): MobLand S2E9 and Tulsa King S4E5 appear
 * in Continue Watching on the day they air, when they belong only in Upcoming
 * until the episode has actually aired. Both were Simkl-leg cards whose feed
 * still saw them as not caught up, so the merged walk handed the builder the
 * tracker's next pair with no air-date check - and the same card is the one
 * thing feeding leg (a) of Upcoming. That is why the rule lives HERE, at the CW
 * read, and not in the publish path: dropping the card from `_upNext` would
 * take it out of Upcoming too (the 2026-11-12 regression), while filtering the
 * CW read leaves the schedule untouched.
 *
 * Three conditions, all required, so the rule can only ever fire on the shape it
 * was written for:
 *
 *  1. a TRACKER card OR this rail's own carried/fresh `nextup:` advance card
 *     (spec 2026-12-10, F3). Local cards are built from history rows, and the
 *     resolver's walk already skips unaired episodes for them - but the advance
 *     card names a next episode the walk resolved from a cached detail, and a
 *     stale one can name an episode that airs today. History/resume cards stay
 *     out of this rule;
 *  2. no progress - a genuine resume keeps its card whatever the air date says;
 *  3. [trackerCardNamesUnairedEpisode] - the air record must name the CARD's own
 *     episode and date it today or later. A card with no air info, or one whose
 *     air info names a different episode (a stale card for the episode just
 *     finished, carrying the show's next airing), proves nothing and stays -
 *     fail open, always.
 *
 * [today] is the caller's, so one pass cannot see two different days, and the
 * date is part of the pass's identity: the morning after an episode airs the
 * same card proves its episode has aired and comes back on its own.
 */
internal fun upNextUnairedForCW(
    item: UpNextItem,
    today: LocalDate = LocalDate.now(ZoneId.systemDefault())
): Boolean =
    upNextOwnEpisodeAirEpochDay(item)?.let { airDay -> airDay >= today.toEpochDay() } ?: false

/**
 * The air date of the episode THIS card names, as an epoch day, when the card
 * proves it is a tracker card pointing at its own unplayed, dated episode.
 *
 * The time-varying half of [upNextUnairedForCW] pulled out on its own, because a
 * surface that keeps the card past a publish (the home-screen widget's snapshot,
 * spec 2026-11-16) has to re-ask "has it aired yet?" later without the card's
 * `UpNextItem` in hand. The card's identity conditions are decided here once -
 * tracker-sourced, nothing played, the air record naming the card's OWN pair
 * ([trackerCardNamesUnairedEpisode]) - and the caller compares the day to its own
 * `today`, so the verdict can move from "unaired" to "aired" without a republish
 * and can never drift inside one pass.
 *
 * Null when the card proves nothing: a local card, a started one, no air record,
 * a record for a different episode, or a date that does not parse.
 */
internal fun upNextOwnEpisodeAirEpochDay(item: UpNextItem): Long? {
    // Tracker cards and this rail's own `nextup:` advance cards (F3): both are
    // built from a CACHED show detail, so both can name an episode that airs
    // today. A resume/history card is built from a row the viewer already
    // played, so it keeps its card whatever the air record says.
    if (!isTrackerSourcedCard(item) && !isLocalAdvanceCard(item)) return null
    if (item.startPositionMs != 0L) return null
    val air = item.nextEpisodeAir ?: return null

    return episodeOwnAirEpochDay(
        cardSeason = item.season,
        cardEpisode = item.episode,
        airSeason = air.seasonNumber,
        airEpisode = air.episodeNumber,
        airDate = air.airDate
    )
}

/**
 * One card's pass through BOTH Continue Watching read-site filters: the
 * hidden-titles verdict, and the unaired-episode one beside it.
 *
 * Kept as one function so the two screens cannot drift, and so the line a paste
 * carries names the rule that fired: `hidden=` stays the hidden-titles verdict
 * alone, and `dropped=unaired` is present exactly when [upNextUnairedForCW] is.
 */
internal fun upNextContinueWatchingDecision(
    item: UpNextItem,
    hiddenKeys: Set<String>,
    showNamesFromHistory: Map<String, String>,
    today: LocalDate = LocalDate.now(ZoneId.systemDefault())
): UpNextHiddenDecision {
    val hidden = item.hiddenDecision(hiddenKeys, showNamesFromHistory)

    if (!upNextUnairedForCW(item, today)) return hidden

    return hidden.copy(
        line = hidden.line + CW_UNAIRED_DROP_SUFFIX,
        dropped = true
    )
}

/**
 * The same identity, for the other direction: the long-press "Hide everywhere"
 * on a Continue Watching card stores its keys from this (see the card menus in
 * HomeScreen / HomeScreenMobile).
 *
 * Both directions have to agree, or the settler that hides a title from its own
 * CW card breaks in exactly the case this fix widens: the old menu stored a TMDB
 * id as "movie::tmdb:n" (its own `season != null` guess) and the widened filter
 * then asked as "series::tmdb:n", so the hide would leave the card on screen.
 * One rule, two callers.
 */
internal fun UpNextItem.hiddenIdentity(
    showNamesFromHistory: Map<String, String>
): UpNextHiddenIdentity =
    upNextHiddenIdentity(
        parentType = parentType,
        title = title,
        showTitle = showTitle,
        episodeTitle = episodeTitle,
        season = season,
        episode = episode,
        parentId = parentId,
        id = id,
        tmdbId = tmdbId,
        historyRowId = historyRowId,
        showNameFromHistory = historyShowName(showNamesFromHistory)
    )

/**
 * The show name the card is missing, from its parent row's name - tried under
 * both spellings the card carries (the rail's parent key and the history row
 * id). Null when this profile's history holds no row for the card (a tracker
 * card, typically), which leaves the name leg to the card's own `showTitle`.
 */
private fun UpNextItem.historyShowName(
    showNamesFromHistory: Map<String, String>
): String? =
    parentId
        ?.let { upNextBareId(it) }
        ?.let { showNamesFromHistory[it] }
        ?: historyRowId?.let { showNamesFromHistory[it] }

/**
 * True when this card came from a TRACKER account (Simkl, MDBList, Trakt,
 * BingeCat, AniList, Kitsu, MAL) rather than from this profile's own watch
 * history.
 *
 * The seven feeds are one class of input for every rule that weighs them against
 * local evidence: an account-wide library whose copy of a title can lag what this
 * device has already watched, and whose ownership is the ACCOUNT's rather than
 * this profile's. Trakt was the one that used to slip past those rules by
 * falling outside this predicate; AniList and Kitsu were the next pair (spec
 * 2026-11-29, audit G13) - a locally finished or sibling-profile anime card
 * survived every rule a Simkl card obeys.
 *
 * MAL is the seventh, added as G13's named follow-up. G13 left it out because its
 * out-of-scope list assumed MAL had no Continue Watching leg; it does -
 * `idPrefix = "mal:next:"` (spec 2026-11-29, G4) - so while `mal:` was absent a
 * MAL-only viewer's cards escaped the locally-finished filter, the
 * just-completed suppression and the profile-ownership rule, exactly the way the
 * anime legs did before G13. The `watching` entries MAL's list read returns are
 * the same account-wide, lagging shape as the other six.
 *
 * The anime legs' own prefixes are `anilist:next:` / `kitsu:next:` / `mal:next:`
 * (see `loadAnimeUpNextItems`), which is why the test is a prefix test on the
 * SERVICE rather than an equality: the suffix is the card builder's, not the
 * source's.
 */
internal fun isTrackerSourcedCard(item: UpNextItem): Boolean =
    item.id.startsWith("simkl:", ignoreCase = true) ||
        item.id.startsWith("mdblist:", ignoreCase = true) ||
        item.id.startsWith("trakt:", ignoreCase = true) ||
        item.id.startsWith("bingecat:", ignoreCase = true) ||
        item.id.startsWith("anilist:", ignoreCase = true) ||
        item.id.startsWith("kitsu:", ignoreCase = true) ||
        item.id.startsWith("mal:", ignoreCase = true)

/**
 * The time fields an ADVANCE ("next up") card carries.
 *
 * An advance card points at an episode the viewer has not started, so nothing
 * about it is "left": [remainingMinutes] is null, never the full duration of
 * the episode a completed row (or a tracker session) recorded, and
 * [startPositionMs] is 0, never inherited from the row the card was derived
 * from. [runtimeMinutes] is the TARGET episode's runtime - the same resolution
 * that supplies its rating and still - or null when it carries none.
 *
 * Reported: a NEXT UP card for S1 E6 whose hero read "44m left", the full
 * duration of the episode just finished, presented as the next one's remaining
 * time. The fields have to describe the card's own episode or be absent, and
 * this is the one place that says so.
 */
internal data class UpNextAdvanceTimes(
    val remainingMinutes: Int?,
    val runtimeMinutes: Int?,
    val startPositionMs: Long
)

internal fun upNextAdvanceTimes(targetRuntimeMinutes: Int?): UpNextAdvanceTimes =
    UpNextAdvanceTimes(
        remainingMinutes = null,
        runtimeMinutes = targetRuntimeMinutes?.takeIf { it > 0 },
        startPositionMs = 0L
    )

/**
 * Keeps the first item that introduces a show and drops any later one that
 * shares ONE id form with it.
 *
 * `distinctBy { keysOf(it) }` is not the same thing, and the difference is
 * visible: it compares the key SETS, so a show MDBList knows only by its TMDB id
 * and the local pass knows by its imdb id survives twice even though the sets
 * overlap. The 12:36 paste on 0.9.404 caught it in
 * `caught-up cards (local+mdb)=11`: 'Eternally Yours' twice, once as
 * `tt33078239` and once as `tmdb:313630` - the same show, one row.
 *
 * An item with no keys at all cannot collide with anything, so it is kept.
 */
internal fun <T> collapseBySharedKey(
    items: List<T>,
    keysOf: (T) -> Set<String>
): List<T> {
    val seen = HashSet<String>()
    return items.filter { item ->
        val keys = keysOf(item)
        if (keys.any { key -> key in seen }) {
            false
        } else {
            seen += keys
            true
        }
    }
}

/**
 * The parent identity keys a show is known by, in the same vocabulary as
 * [upNextGroupingKeys]. Built from raw fields because a locally CAUGHT-UP show
 * has no card to read them off - it is precisely the show that must not appear
 * on the rail.
 */
internal fun upNextShowParentKeys(
    parentId: String?,
    parentType: String?,
    tmdbId: Int?
): Set<String> {
    val mediaType = upNextCanonicalMediaType(parentType)

    return buildSet {
        upNextIdentifier(parentId)
            ?.let { add("parent:$mediaType:$it") }

        tmdbId
            ?.takeIf { it > 0 }
            ?.let { add("parent:$mediaType:tmdb:$it") }
    }
}

/**
 * One show the local pass proved caught up, plus the furthest episode it can
 * prove watched (Slice B, ii-1).
 *
 * The pair is what lets the tracker filter tell the two cards apart that the
 * show-key-only record could not: the card for the episode just finished (a
 * stale twin the rule exists for) and the card for an episode that aired after
 * the verdict was formed (the one the viewer is owed). [furthestWatched] is null
 * when no watched-state source named a placeable episode - then the record is the
 * old show-key-only verdict and suppresses every card for the show.
 */
internal data class LocallyFinishedShow(
    /** Every identity key the show answers to (see [upNextShowParentKeys]). */
    val keys: Set<String>,
    /**
     * Furthest (season, episode) the local pass positively proved watched, or
     * null when it could not prove one.
     */
    val furthestWatched: Pair<Int, Int>?
)

/**
 * True when a tracker card (Simkl, MDBList, Trakt, BingeCat) names a show this
 * profile has already finished locally, and the card does not point PAST what
 * was finished.
 *
 * The local pass proves a show is caught up - every aired episode it counted is
 * watched and nothing is left to resume (see [hasNothingLeftToWatch]) - while the
 * tracker feed keeps listing the show until the local completion is pushed AND
 * the tracker's own feed catches up. That gap is what kept a finished title on
 * Continue Watching for as long as another server took to agree, so the local
 * verdict is authoritative here.
 *
 * Authoritative about the EPISODES IT COUNTED, not about every episode forever:
 * the verdict can be formed against a series detail that is up to 30 days old
 * (Slice B, F2), and then the show has aired an episode the verdict never saw.
 * A card pointing at that episode is exactly what the viewer is owed, so the
 * comparison is season-major "at or before the furthest watched episode" - the
 * shape [trackerCardJustCompletedByProfile] already uses, generalised from
 * equality to `<=` because caught-up means every episode THROUGH the furthest is
 * watched, not just one.
 *
 * The conservative cases stay conservative:
 *  - a show recorded with no pair suppresses every card for it (today's
 *    behaviour: unknown evidence is not a licence to re-admit a card);
 *  - a card naming no episode cannot be told apart from the finished one, so it
 *    is suppressed, exactly as the sibling does;
 *  - a card at or before the furthest watched episode is a watched episode's
 *    stale twin, whatever the detail said.
 *
 * Matching is by the id vocabulary the duplicate collapse already uses, so the
 * card still pairs with the caught-up show across the "tt..." / "tmdb:<n>"
 * flavors.
 */
internal fun trackerCardLocallyFinished(
    item: UpNextItem,
    finishedShows: Map<String, LocallyFinishedShow>
): Boolean {
    if (!isTrackerSourcedCard(item)) return false
    if (finishedShows.isEmpty()) return false

    val show =
        upNextGroupingKeys(item).firstNotNullOfOrNull { key -> finishedShows[key] }
            ?: return false

    // No pair: the old show-key verdict, unchanged.
    val furthest = show.furthestWatched ?: return true

    // A card that cannot name its episode is indistinguishable from the one
    // just finished (the sibling's rule).
    val cardSeason = namedEpisodeNumber(item.season) ?: return true
    val cardEpisode = namedEpisodeNumber(item.episode) ?: return true

    return cardSeason < furthest.first ||
        (cardSeason == furthest.first && cardEpisode <= furthest.second)
}

/**
 * The furthest (season, episode) any watched-state source positively lists for
 * one show, or null when none of them names a placeable episode.
 *
 * This is the pair a local "caught up" verdict is recorded with (see
 * [LocallyFinishedShow]): the furthest episode the pass can PROVE watched, not
 * the latest one the detail claims. Season-major, the order the rail compares
 * episodes in - a later season wins whatever its episode number - and a pair
 * numbering 0 in either field is not an episode at all, exactly as the `S1E1`
 * and specials rules already say elsewhere.
 *
 * Kept here, pure and top-level, because the episode-aware suppression is only
 * as good as this pair: a wrong further episode would either hide the card the
 * viewer is owed or keep a watched one alive.
 */
internal fun furthestWatchedPair(
    mergedWatchedKeys: Set<String>,
    trackerWatchedEpisodes: Set<Pair<Int, Int>>
): Pair<Int, Int>? {
    val mergedPairs =
        mergedWatchedKeys.mapNotNull { key ->
            parseEpisodeKey(key)?.let { (_, season, episode) -> season to episode }
        }

    val trackerPairs =
        trackerWatchedEpisodes.filter { (season, episode) ->
            season > 0 && episode > 0
        }

    return (mergedPairs + trackerPairs).maxWithOrNull(
        compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second }
    )
}

/** Whether [pair] is one the merged watched state positively lists. */
internal fun isEpisodeInWatchedEvidence(
    pair: Pair<Int, Int>,
    mergedWatchedKeys: Set<String>,
    trackerWatchedEpisodes: Set<Pair<Int, Int>>
): Boolean =
    pair in trackerWatchedEpisodes ||
        mergedWatchedKeys.any { key ->
            val parsed = parseEpisodeKey(key) ?: return@any false
            parsed.second == pair.first && parsed.third == pair.second
        }

/**
 * How long after a completion on THIS device the tracker feeds are still
 * allowed to disagree about the title.
 *
 * The feeds are what keeps Continue Watching working across devices, but their
 * copy of a title this profile just finished is stale by definition: the
 * completion is pushed to them in seconds (see syncCompletedToSimkl), and the
 * tracker's own feed can take a minute or more to move on. The card that still
 * points at the episode just completed is therefore hidden on LOCAL evidence
 * for this long - the tracker-lag window and then some. Nothing is hidden once
 * the feed catches up, and a card the tracker has moved on to (the NEXT
 * episode) is a different pair and is never hidden at all.
 */
internal const val JUST_COMPLETED_CARD_SUPPRESSION_MS =
    10L * 60L * 1000L

/**
 * One title this profile finished on this device, in the rail's own identity
 * vocabulary ([upNextGroupingKeys] / [upNextTitleKey]).
 */
internal data class CompletedTitleMark(
    /**
     * Every key a card could name this title by: the parent id flavors AND the
     * title key, because a local row filed under "tt123" and a tracker card
     * carrying "tmdb:123" meet on neither id unless the card resolved TMDB.
     */
    val keys: Set<String>,
    /** The episode that was completed, or null for a movie / an unnamed one. */
    val season: Int?,
    val episode: Int?,
    /** When the completion was filed; null keeps the old pure-rule behavior. */
    val completedAtMs: Long? = null
)

/**
 * Builds the mark for one completed history row, or null when it can be keyed
 * by nothing.
 *
 * Two things here are not simply "the row's own fields":
 *
 *  - [tmdbId] is the row's TMDB id, resolved by the caller (a history row has
 *    no such column - see `HomeViewModel.dropJustCompletedTrackerCards`). Null
 *    is fine and is exactly the old behaviour; a number adds the
 *    `parent:<type>:<n>` key the tracker cards ALREADY carry, which is the one
 *    identity both sides could always have shared.
 *  - the type bucket. Every key is bucketed by [upNextMediaType], and an addon's
 *    own type flavour ("anime", an empty string) collapses to "unknown" - a
 *    bucket no show card ever visits. A row that names an episode IS a series,
 *    so it is keyed as one, and its ids and title land where its card is
 *    looking. A movie (or a row with no episode) keeps its real type.
 */
internal fun completedTitleMark(
    parentId: String?,
    parentType: String?,
    tmdbId: Int?,
    season: Int?,
    episode: Int?,
    title: String?,
    completedAtMs: Long? = null
): CompletedTitleMark? {
    val namedSeason = namedEpisodeNumber(season)
    val namedEpisode = namedEpisodeNumber(episode)

    val bucketType =
        if (namedSeason != null && namedEpisode != null) "series" else parentType

    val keys =
        upNextShowParentKeys(
            parentId,
            bucketType,
            tmdbId
        ) +
            listOfNotNull(upNextTitleKeyFor(title, bucketType))

    if (keys.isEmpty()) return null

    return CompletedTitleMark(
        keys = keys,
        season = namedSeason,
        episode = namedEpisode,
        completedAtMs = completedAtMs
    )
}

/**
 * True when the card PROVES that the episode it points at has not aired yet.
 *
 * Reported (2026-11-12, build 253): a show finished its last aired episode and
 * vanished from Upcoming - MobLand, Tulsa King, Eternally Yours and The
 * Unbelievable with Dan Aykroyd, each with a next episode airing the following
 * day. The caught-up Upcoming card is the ONLY route to that rail for such a
 * show (finishing the last aired episode removes the local resume row, so the
 * Continue Watching leg has nothing to offer), and [trackerCardJustCompletedByProfile]
 * dropped it: its target pair was null, and a card naming no episode was
 * assumed to be the episode just finished.
 *
 * The proof has to be exact, because [UpNextItem.nextEpisodeAir] is the SHOW's
 * next airing, not the card's own episode: a stale Continue Watching card for
 * the episode just finished carries the same field, and exempting every
 * future-dated card would put it back on the rail (the stall this rule exists
 * to prevent). So the air info must name this card's own (season, episode), and
 * that date must be today or later - an episode that has not aired cannot have
 * been completed, whatever the completed rows say.
 *
 * A card that fails the proof is not evidence of anything: it is decided by the
 * rule as before.
 */
internal fun trackerCardNamesUnairedEpisode(
    item: UpNextItem,
    today: LocalDate = LocalDate.now(ZoneId.systemDefault())
): Boolean {
    val air = item.nextEpisodeAir ?: return false

    return episodeProvablyUnaired(
        cardSeason = item.season,
        cardEpisode = item.episode,
        airSeason = air.seasonNumber,
        airEpisode = air.episodeNumber,
        airDate = air.airDate,
        today = today
    )
}

/**
 * The card an Upcoming-only caught-up leg advertises, naming the episode it
 * shows (spec 2026-11-12, F2).
 *
 * A tracker caught-up card's pair is whatever the tracker last resolved - the
 * episode just finished, or nothing at all - while [UpNextItem.nextEpisodeAir]
 * is the episode the card is actually advertising. The schedule builder reads
 * the air, so the rail is right either way; the pair is what makes the card
 * legible to [trackerCardJustCompletedByProfile]'s exact-match branch ("a card
 * for a LATER episode is deliberately kept") and to the diagnostics, which
 * print `S<season>E<episode>`.
 *
 * Only for cards that are Upcoming-only (never published to Continue Watching),
 * and only when the air names a real pair - a card with nothing dated keeps its
 * nulls, exactly as [buildSimklUpNextItem] builds it.
 */
internal fun upcomingCardWithNextEpisodePair(item: UpNextItem): UpNextItem {
    val air = item.nextEpisodeAir ?: return item

    val season = namedEpisodeNumber(air.seasonNumber) ?: return item
    val episode = namedEpisodeNumber(air.episodeNumber) ?: return item

    if (item.season == season && item.episode == episode) return item

    return item.copy(
        season = season,
        episode = episode
    )
}

/**
 * True when a TRACKER card must be hidden because this profile has already
 * watched what the card still points at.
 *
 * Reported: after watching something, its Continue Watching card stayed for
 * around forty-five seconds, and later re-merges could put it back for longer.
 * Nothing local was wrong - the finished row leaves the rail's own query the
 * moment it is written - but the tracker feed that card came from still listed
 * the title, and the rail only re-read that feed on a coarse schedule. The
 * local completion is the one fact that is known immediately, so it is what
 * decides: a tracker card pointing at something this profile has already
 * completed is stale, whatever the feed says, however long ago it was watched
 * (see [dropTrackerCardsForCompletedTargets]).
 *
 * [trackerCardLocallyFinished] is the other half of the same principle and
 * covers the rest: it proves a show caught up from the TMDB walk (every aired
 * episode watched), which this rule cannot - here the local row is the only
 * evidence, and a movie's completion is evidence enough on its own.
 *
 * A card for a LATER episode of the same show is deliberately kept: that is the
 * tracker having moved on to what is next, which is exactly the card the rail
 * should show. Local cards are never this rule's business - they are built from
 * the history row the completion just rotated out.
 */
internal fun trackerCardJustCompletedByProfile(
    item: UpNextItem,
    completed: List<CompletedTitleMark>,
    /**
     * Shows the TRACKER FEEDS THEMSELVES record as finished, as the identity
     * keys [upNextStrongIdentityKeys] builds (spec 2026-11-12, F2).
     *
     * [completed] is this DEVICE's evidence, and it was the only evidence this
     * rule read. A show finished on another device - or finished before this TV
     * ever saw it, with the tracker as the only witness - leaves no local row,
     * so the ghost card survived every merge (Eternally Yours S1E6). The caller
     * supplies the feeds' own verdict here (see
     * `HomeViewModel.caughtUpShowKeysFor`), which is what makes the rule
     * independent of which device did the watching. Empty keeps the local-only
     * rule, which is exactly what a cold cache or a tracker-less setup gets.
     */
    caughtUpShowKeys: Set<String> = emptySet()
): Boolean {
    if (!isTrackerSourcedCard(item)) return false

    // An episode that has not aired cannot be the one just finished, and
    // Upcoming's caught-up cards are exactly that shape: a card naming a future
    // episode was being dropped for the finished episode behind it, which took
    // four reported shows off Upcoming entirely (see
    // [trackerCardNamesUnairedEpisode]). Checked BEFORE the caught-up verdict
    // too, because that card is the one legitimate card for a finished show.
    if (trackerCardNamesUnairedEpisode(item)) return false

    // The tracker's own answer: a show it records as finished has nothing left
    // to watch, so a "next up" card for it is stale whatever this device's
    // history does or does not say (F2).
    if (
        caughtUpShowKeys.isNotEmpty() &&
        upNextStrongIdentityKeys(item).any { key -> key in caughtUpShowKeys } &&
        !localCompletedLeavesCardAhead(item, completed)
    ) {
        return true
    }

    if (completed.isEmpty()) return false

    // The title key is carried alongside the id keys on purpose: a local row
    // filed under "tt123" and a tracker card carrying "tmdb:123" meet on
    // neither id, and the episode pair below is what keeps a same-named show
    // from being caught by the name alone.
    val cardKeys =
        upNextGroupingKeys(item) +
            upNextTitleKey(item)

    val cardTitleName = titleKeyName(upNextTitleKey(item))
    val cardSeason = namedEpisodeNumber(item.season)
    val cardEpisode = namedEpisodeNumber(item.episode)

    return completed.any { mark ->
        // The two identities, weighed apart (F1, 2026-11-12). The old gate asked
        // "does ANY key intersect", which made the type bucket part of the
        // answer: a mark bucketed "series" and a card whose parentType had
        // collapsed to "unknown" built different title keys, and the episode
        // pair below - the thing that actually identifies an episode - was
        // never consulted.
        val idsMeet =
            mark.keys.any { key ->
                !key.startsWith(TITLE_KEY_PREFIX) && key in cardKeys
            }

        val titlesMeet =
            cardTitleName != null &&
                mark.keys.any { key -> titleKeyName(key) == cardTitleName }

        if (!idsMeet) {
            // The id flavors do not meet. What may drop the card here is the
            // title plus the episode, never the title alone and never an
            // episode pair alone:
            //
            //  - the FULL TRIPLE (same title, same season, same episode) - the
            //    case this branch exists for; or
            //  - a completion of the whole title (a movie, a row that named no
            //    episode), or a card that names no episode at all - the two
            //    shapes no episode pair can describe, which a shared title has
            //    always been enough for.
            if (!titlesMeet) return@any false
            return@any when {
                mark.season == null || mark.episode == null -> true
                cardSeason == null || cardEpisode == null -> true
                else -> mark.season == cardSeason && mark.episode == cardEpisode
            }
        }

        // A mark with no episode is a movie (or a row that named none): the
        // whole title is finished, so any card for it is stale.
        if (mark.season == null || mark.episode == null) return@any true

        // A card that names no episode cannot be told apart from the one just
        // finished, and the local pass owns that show's next card anyway.
        if (cardSeason == null || cardEpisode == null) return@any true

        mark.season == cardSeason && mark.episode == cardEpisode
    }
}

/** The prefix every title identity key carries (see [upNextTitleKeyFor]). */
private const val TITLE_KEY_PREFIX = "title:"

/**
 * The TITLE a [TITLE_KEY_PREFIX] key names, without its media-type bucket.
 *
 * The bucket is an accident of which side built the key - a completed row that
 * names an episode is always bucketed "series", while a tracker card whose
 * `parentType` was missing or an add-on's flavour ("anime") collapses to
 * "unknown" - so a bucket compared as part of the key hides a pair that is the
 * same show. The name is what the two sides can always agree on, and the caller
 * still requires the episode pair before anything is dropped.
 */
private fun titleKeyName(key: String): String? =
    key
        .takeIf { it.startsWith(TITLE_KEY_PREFIX) }
        ?.removePrefix(TITLE_KEY_PREFIX)
        ?.substringAfter(':')
        ?.takeIf { it.isNotBlank() }

/**
 * The merge-time invariant behind "Continue Watching never offers an episode
 * this profile has already watched".
 *
 * The completion cleanup used to be an EVENT: a bus fired when the completion
 * push landed, and the tracker cards for what was just finished were dropped
 * once, by name. Every later re-merge - a resume refresh, the lag retries, a
 * TTL expiry - re-read the trackers' copy of the title and could re-admit a
 * card pointing at the episode the local database already records as watched.
 * A queued, failed or slow push left the stale card until the next cold start.
 *
 * The local database is this device's own viewing: it is never staler than a
 * tracker feed ABOUT it. So the rule belongs in the merge, where every publish
 * passes, and it needs no event and no recency window: a tracker card that
 * points at a completed episode is stale whenever that completion happened.
 *
 * Local cards are deliberately untouched - they are built from the same rows
 * this predicate reads. A tracker card for a DIFFERENT (unwatched) episode of
 * the same show survives: that is the feed having moved on to what is next.
 * A show with no local rows has no marks, so its cards are unaffected.
 */
internal fun dropTrackerCardsForCompletedTargets(
    items: List<UpNextItem>,
    completedRows: List<CompletedSeriesRow>,
    /**
     * The TMDB id of each completed row's parent, keyed by the identifier form
     * [upNextIdentifier] produces ("tt123" for an IMDb id). Built by the caller,
     * which is where the resolver lives; empty = today's behaviour, every mark
     * built from the row's own fields alone.
     */
    tmdbByParentId: Map<String, Int> = emptyMap(),
    /**
     * The tracker feeds' own finished verdict, as [upNextStrongIdentityKeys]
     * builds it - see [trackerCardJustCompletedByProfile]'s parameter of the
     * same name for why local rows are not the only evidence a completion
     * leaves (F2, 2026-11-12). Empty = local rows only.
     */
    caughtUpShowKeys: Set<String> = emptySet(),
    /**
     * The verdict [provisionalAdvanceVerdicts] reached for the carried advance
     * cards in [items], keyed by card id (spec 2026-12-10, F2). The caller owns
     * the classification because it also reports the counts; this rule owns
     * what a verdict means. Empty = no carried card was classified, which is
     * the behaviour for every rail that has no provisional cards.
     */
    provisionalVerdicts: Map<String, ProvisionalAdvanceHold> = emptyMap()
): List<UpNextItem> {
    if (items.isEmpty()) return items
    if (items.none { item -> isTrackerSourcedCard(item) || item.id in provisionalVerdicts }) {
        return items
    }
    // The rows read is skipped only when there is no evidence of EITHER kind:
    // a completion that lives in the tracker alone has no local row to build a
    // mark from, and returning here was what let that card survive (F2).
    if (completedRows.isEmpty() && caughtUpShowKeys.isEmpty() && provisionalVerdicts.isEmpty()) {
        return items
    }

    val marks = completedTargetMarks(completedRows, tmdbByParentId)

    if (marks.isEmpty() && caughtUpShowKeys.isEmpty() && provisionalVerdicts.isEmpty()) return items

    return items.filterNot { item ->
        when (provisionalVerdicts[item.id]) {
            // A carried advance card held before paint: positively proved stale,
            // so it is out of the publish entirely (and out of Upcoming's leg
            // (a), which reads this list).
            ProvisionalAdvanceHold.COMPLETED,
            ProvisionalAdvanceHold.CAUGHT_UP -> true

            // Proven to name its own unaired episode: withheld from Continue
            // Watching at the READ site instead (see [upNextUnairedForCW]), so
            // the card stays in the list for Upcoming's leg (a) - the same
            // arrangement the tracker card above has always had.
            ProvisionalAdvanceHold.UNAIRED -> false

            null -> trackerCardJustCompletedByProfile(item, marks, caughtUpShowKeys)
        }
    }
}

/**
 * Batch A4: the same completed/caught-up verdict for LOCAL resume and advance
 * cards at every publish. A stale in-progress row (its own episode or a later
 * one already completed) and a completed show's leftover resume row leave the
 * rail; a genuine rewatch started AFTER the completion survives by stamp.
 */
internal fun dropLocalCardsForCompletedTargets(
    items: List<UpNextItem>,
    completedRows: List<CompletedSeriesRow>,
    tmdbByParentId: Map<String, Int> = emptyMap(),
    caughtUpShowKeys: Set<String> = emptySet()
): List<UpNextItem> {
    if (items.isEmpty()) return items
    val marks = completedTargetMarks(completedRows, tmdbByParentId)
    return items.filterNot { item ->
        if (isTrackerSourcedCard(item)) return@filterNot false
        val localResume = item.historyRowId != null && !isLocalAdvanceCard(item)
        val localAdvance = isLocalAdvanceCard(item)
        if (!localResume && !localAdvance) return@filterNot false
        if (
            item.parentType != "movie" &&
            item.season != null &&
            item.episodesRemaining == 0
        ) {
            return@filterNot true
        }
        if (localAdvance && upNextUnairedForCW(item)) return@filterNot false
        val keys = upNextStrongIdentityKeys(item)
        if (
            caughtUpShowKeys.isNotEmpty() &&
            keys.any { key -> key in caughtUpShowKeys }
        ) {
            if (isTrackerSourcedCard(item)) {
                if (!localCompletedLeavesCardAhead(item, marks)) return@filterNot true
            } else {
                // A completed show's leftover local resume/advance row drops
                // even when its own pair is ahead of the last completed row.
                // A genuine rewatch started AFTER that completion survives.
                val rewatchAfterCompletion = marks.any { mark ->
                    mark.keys.any { key ->
                        !key.startsWith(TITLE_KEY_PREFIX) && key in keys
                    } &&
                        mark.completedAtMs != null &&
                        item.recencyTimestamp > mark.completedAtMs
                }
                if (!rewatchAfterCompletion) return@filterNot true
            }
        }
        if (localResume) {
            val cardSeason = namedEpisodeNumber(item.season)
            val cardEpisode = namedEpisodeNumber(item.episode)
            return@filterNot marks.any { mark ->
                val idsMeet =
                    mark.keys.any { key -> !key.startsWith(TITLE_KEY_PREFIX) && key in keys }
                if (!idsMeet) return@any false
                val targetReached =
                    mark.season == null || mark.episode == null ||
                        cardSeason == null || cardEpisode == null ||
                        cardSeason < mark.season ||
                        (cardSeason == mark.season && cardEpisode <= mark.episode)
                if (!targetReached) return@any false
                val stamp = mark.completedAtMs
                stamp == null || item.recencyTimestamp <= 0L || stamp >= item.recencyTimestamp
            }
        }
        localAdvance && provisionalAdvanceCompletedTarget(item, marks)
    }
}

/**
 * True when this show's OWN completed rows sit strictly BEFORE the card's
 * episode - the local contradiction to a tracker's caught-up verdict (F2,
 * spec 2026-12-15).
 *
 * A tracker leg that is stale, rate-blocked or merged from another account
 * can answer "caught up" while this device's history still holds a watched
 * episode and an aired episode after it. The local row is the viewer's own
 * write and outranks that verdict, so the tracker drop must not fire and the
 * card stays until the next episode is really watched or the viewer dismisses
 * it. A card with no matching local rows (a tracker-only show) is untouched.
 */
internal fun localCompletedLeavesCardAhead(
    item: UpNextItem,
    completed: List<CompletedTitleMark>
): Boolean {
    if (completed.isEmpty()) return false

    val cardSeason = namedEpisodeNumber(item.season) ?: return false
    val cardEpisode = namedEpisodeNumber(item.episode) ?: return false
    val cardIds = upNextStrongIdentityKeys(item)
    if (cardIds.isEmpty()) return false

    val matching =
        completed.filter { mark ->
            mark.keys.any { key ->
                !key.startsWith(TITLE_KEY_PREFIX) && key in cardIds
            }
        }
    if (matching.isEmpty()) return false

    val furthest =
        matching.mapNotNull { mark ->
            val season = namedEpisodeNumber(mark.season) ?: return@mapNotNull null
            val episode = namedEpisodeNumber(mark.episode) ?: return@mapNotNull null
            season to episode
        }.maxWithOrNull(
            compareBy<Pair<Int, Int>> { pair -> pair.first }
                .thenBy { pair -> pair.second }
        ) ?: return false

    return cardSeason > furthest.first ||
        (cardSeason == furthest.first && cardEpisode > furthest.second)
}

/**
 * The completed rows as [CompletedTitleMark]s - one construction, so the drop
 * above and the carried-card gate beside it cannot read the same rows two
 * different ways.
 */
internal fun completedTargetMarks(
    completedRows: List<CompletedSeriesRow>,
    tmdbByParentId: Map<String, Int> = emptyMap()
): List<CompletedTitleMark> =
    completedRows.mapNotNull { row ->
        completedTitleMark(
            parentId = row.parentId,
            parentType = row.type,
            tmdbId = upNextBareId(row.parentId)
                ?.let { identifier -> tmdbByParentId[identifier] },
            season = row.season,
            episode = row.episode,
            title = row.name,
            completedAtMs = row.completedAt ?: row.updatedAt
        )
    }

/**
 * Why a CARRIED advance card must not paint - the evidence gate's three
 * answers (spec 2026-12-10, F2).
 *
 * The ghost card this exists for: Continue Watching published 80 cards, then
 * 49, then 106, and a card was on screen for a minute or two before a later
 * reconcile removed it. The card that did that was a `nextup:` card carried
 * from the previous rail (or the last launch's stored set) and painted before
 * `loadLocalNextUpItems` could replace the slot - and nothing in the publish
 * path ever asked whether the evidence already in hand had anything to say
 * about it. Tracker cards have obeyed these classes for a long time; a carried
 * advance card is the same kind of offer and must obey them too.
 *
 * The classes, and ONLY positive proof of one of them, may hold a card:
 *
 *  - [UNAIRED] - its own air record dates the card's own episode today or
 *    later (the shared [upNextUnairedForCW] rule, now also reached by a local
 *    advance card, spec 2026-12-10 F3);
 *  - [CAUGHT_UP] - the feeds' own verdict (`isWatchedCached` over this show)
 *    proves the show has nothing aired left;
 *  - [COMPLETED] - this device's rows prove the card's own episode, or a later
 *    one, was already watched (see [provisionalAdvanceCompletedTarget]).
 *
 * A card that proves nothing is not held: a cold cache, a failed read, a show
 * with no rows and no verdict all answer null and it paints exactly as before.
 * That is the fail-open rule the whole rail keeps - the gate may only remove a
 * card for a reason it can name.
 */
internal enum class ProvisionalAdvanceHold {
    COMPLETED,
    CAUGHT_UP,
    UNAIRED
}

/**
 * Classifies one rail's carried advance cards against the evidence the publish
 * pass already has (spec 2026-12-10, F2).
 *
 * Pure, and per card rather than per slot: a show the evidence proves stale is
 * held while its neighbours paint, because holding the whole slot until the
 * walk answers is exactly the wait this spec must not add.
 *
 * [completed] is the caller's own mark list (see [completedTargetMarks]), so the
 * identity vocabulary here is the one the tracker rule already uses. [today] is
 * the caller's day, so one pass cannot see two dates, and the morning after an
 * episode airs the same card classifies as aired without a publish.
 */
internal fun provisionalAdvanceVerdicts(
    cards: List<UpNextItem>,
    completed: List<CompletedTitleMark>,
    caughtUpShowKeys: Set<String> = emptySet(),
    today: LocalDate = LocalDate.now(ZoneId.systemDefault())
): Map<String, ProvisionalAdvanceHold> {
    val verdicts = LinkedHashMap<String, ProvisionalAdvanceHold>()

    cards.forEach { item ->
        if (!isLocalAdvanceCard(item)) return@forEach

        val reason =
            when {
                upNextUnairedForCW(item, today) ->
                    ProvisionalAdvanceHold.UNAIRED

                caughtUpShowKeys.isNotEmpty() &&
                    upNextStrongIdentityKeys(item).any { key -> key in caughtUpShowKeys } &&
                    !localCompletedLeavesCardAhead(item, completed) ->
                    ProvisionalAdvanceHold.CAUGHT_UP

                provisionalAdvanceCompletedTarget(item, completed) ->
                    ProvisionalAdvanceHold.COMPLETED

                else -> return@forEach
            }

        verdicts[item.id] = reason
    }

    return verdicts
}

/**
 * True when local completed rows prove this carried advance card's own episode
 * - or a LATER episode of the same show - is already watched (spec 2026-12-10,
 * F2).
 *
 * Stricter than the tracker twin beside it, and on purpose. That rule may fall
 * back to "same title AND same episode" when the ids do not meet, because a
 * tracker card can arrive with no usable id. A carried advance card is built by
 * this rail's own walk, always with its parent id and, once enriched, its TMDB
 * id - so the identity here must meet on a STRONG id: a title-only match is
 * not enough for a series, and a same-named show can never be held by its
 * namesake's completion.
 *
 * The comparison is season-major against the furthest watched episode: a card
 * pointing at or before it is the stale twin, and a card pointing PAST it is
 * exactly the episode the viewer is owed, so it survives. A mark with no
 * episode is a movie (or a row that named none) and proves the whole title.
 */
internal fun provisionalAdvanceCompletedTarget(
    item: UpNextItem,
    completed: List<CompletedTitleMark>
): Boolean {
    if (completed.isEmpty()) return false

    val cardIds = upNextStrongIdentityKeys(item)
    if (cardIds.isEmpty()) return false

    val cardSeason = namedEpisodeNumber(item.season)
    val cardEpisode = namedEpisodeNumber(item.episode)

    return completed.any { mark ->
        val idsMeet =
            mark.keys.any { key -> !key.startsWith(TITLE_KEY_PREFIX) && key in cardIds }

        if (!idsMeet) return@any false

        if (mark.season == null || mark.episode == null) return@any true
        if (cardSeason == null || cardEpisode == null) return@any true

        cardSeason < mark.season ||
            (cardSeason == mark.season && cardEpisode <= mark.episode)
    }
}

/**
 * The chip a Continue Watching card draws - the ONE rule for every surface that
 * draws one (spec 2026-11-16).
 *
 * The finale overrides come first, then the badge [upNextArrivalBadge] decided:
 * a show's last episode is news about the SHOW, not about the viewer's queue, and
 * that order is what the Home cards have always used. The strings are the Home
 * cards' own, character for character.
 *
 * It takes the whole [UpNextItem] rather than the badge alone because the finale
 * flags live beside the badge: a widget handed only the enum would have to be
 * handed the flags too and re-implement this order, which is exactly how the
 * rail and the launcher drifted apart in the first place. Every chip - the TV
 * card, the phone card, the home-screen widget - comes from this function, so
 * two of them cannot disagree about the same title.
 */
/**
 * True when the viewer has STARTED this card: it keeps a progress bar and a
 * time-left, and its press resumes at the saved playhead.
 *
 * One rule for every surface that draws a Continue Watching card - the TV rail,
 * the phone rail and the home-screen widget (spec 2026-11-16, F3/F4). A next-up,
 * new-episode or new-season card has nobody's playhead to show: it is an offer to
 * start something, so a bar at 0% and a full runtime dressed up as "44m left"
 * would both be claims about progress that does not exist. A finale being
 * resumed is still a resume card (it has a saved position); a plain up-next
 * finale has none to show.
 */
internal fun upNextIsResumeCard(item: UpNextItem): Boolean =
    item.badge == UpNextBadge.CONTINUE_WATCHING ||
        (item.startPositionMs > 0L && (item.isSeasonFinale || item.isSeriesFinale))

internal fun upNextChipLabel(item: UpNextItem): String =
    when {
        item.isSeriesFinale -> "SERIES FINALE"
        item.isSeasonFinale -> "SEASON FINALE"
        else ->
            when (item.badge) {
                UpNextBadge.CONTINUE_WATCHING -> "RESUME"
                UpNextBadge.NEXT_UP -> "NEXT UP"
                UpNextBadge.NEW_EPISODE -> "NEW EPISODE"
                UpNextBadge.NEW_SEASON -> "NEW SEASON"
            }
    }

/** The localized card chip; the pure function above stays for JVM callers/tests. */
internal fun upNextChipLabel(context: android.content.Context, item: UpNextItem): String {
    val resId = when {
        item.isSeriesFinale -> R.string.upnext_chip_series_finale
        item.isSeasonFinale -> R.string.upnext_chip_season_finale
        else -> when (item.badge) {
            UpNextBadge.CONTINUE_WATCHING -> R.string.upnext_chip_resume
            UpNextBadge.NEXT_UP -> R.string.upnext_chip_next_up
            UpNextBadge.NEW_EPISODE -> R.string.upnext_chip_new_episode
            UpNextBadge.NEW_SEASON -> R.string.upnext_chip_new_season
        }
    }
    return context.getString(resId)
}

/**
 * A tracker card's subtitle: the action word and the episode pair, or the
 * tracker's own text when there is no pair to print.
 *
 * The pair used to be concatenated unconditionally, so a card whose resolution
 * came back with nothing at all read "Up Next - " - a dangling separator - or
 * worse, "Up Next - S1 E1" from the invented default pair. The tracker's own
 * line ("S2 · E5", "Paused 34%") is real information; it stands when the pair
 * is not.
 */
internal fun upNextTrackerSubtitle(
    prefix: String,
    season: Int?,
    episode: Int?,
    fallback: String?
): String? {
    val pair = formatSeasonEpisode(season, episode)
    return if (pair.isBlank()) {
        fallback?.takeIf { it.isNotBlank() }
    } else {
        "$prefix - $pair"
    }
}

/**
 * The badge a rail card carries for the episode it points at.
 *
 * One rule for all three sources of cards - this profile's history, MDBList and
 * Simkl - because they were deciding it separately and disagreeing: the Simkl
 * builder read the arrival window, the local builder handled only the season
 * PREMIERE case, and the MDBList builder hardcoded "continue watching". So a
 * viewer without a Simkl account never saw a "New Episode" chip at all, and one
 * whose tracker was MDBList saw no arrival chip anywhere, however recently the
 * episode had aired.
 *
 * A card with progress to resume is a resume, whatever aired: the viewer is
 * mid-episode, and the chip belongs on the card for the episode they have not
 * started. Otherwise a recently aired episode is news - a premiere is the show
 * RETURNING ("New Season"), anything else is one more episode of a show still
 * airing ("New Episode") - and anything older is simply what is up next.
 *
 * [episode] is the episode the CARD shows, so the season-premiere check
 * describes the same episode the viewer is being pointed at.
 */
internal fun upNextArrivalBadge(
    isResume: Boolean,
    airDate: String?,
    episode: Int?
): UpNextBadge {
    if (isResume) return UpNextBadge.CONTINUE_WATCHING

    val airedRecently =
        airDate?.let { isWithinDays(it, NEW_RELEASE_WINDOW_DAYS) } == true

    if (!airedRecently) return UpNextBadge.NEXT_UP

    return if (
        episode?.let { SeasonRules.isSeasonPremiere(it) } == true
    ) {
        UpNextBadge.NEW_SEASON
    } else {
        UpNextBadge.NEW_EPISODE
    }
}

/**
 * The action word a card's subtitle leads with, matching [upNextArrivalBadge]
 * so the chip and the line under the title never contradict each other (a
 * "NEW SEASON" badge over "Resume - S2E1" was the previous MDBList behavior).
 */
internal fun upNextBadgePrefix(
    badge: UpNextBadge
): String = when (badge) {
    UpNextBadge.CONTINUE_WATCHING -> "Resume"
    UpNextBadge.NEW_SEASON -> "New Season"
    UpNextBadge.NEW_EPISODE -> "New Episode"
    UpNextBadge.NEXT_UP -> "Up Next"
}

/** One card per show: keyed by parent id when the card has one, title otherwise. */
internal fun upNextShowKey(item: UpNextItem): String {
    val normalizedParentId =
        upNextIdentifier(item.parentId)

    if (normalizedParentId != null) {
        return "parent:${upNextMediaType(item.parentType)}:$normalizedParentId"
    }

    return upNextTitleKey(item)
}

/**
 * The keys a Continue Watching dismissal is recorded AND looked up under.
 *
 * [upNextShowKey] can only name the one id flavor a card happens to carry, so
 * a dismissal recorded from a card carrying "tt10986410" never matched the
 * card rebuilt from the kept completed-episode rows when those rows carry
 * "tmdb:97546". The card is built again on every Home build, so Remove looked
 * like it had not held.
 *
 * [upNextStrongIdentityKeys] already names every id form a card knows, and
 * "parent:<type>:<n>" is the SAME string whichever flavor produced it (a
 * "tmdb:97546" parent id normalizes to the bare number, which is also the
 * key the resolved [UpNextItem.tmdbId] emits), so the two flavors meet there.
 * The title key is the fallback for a card that has no id at all - exactly
 * the behaviour a single-key dismissal had, and it is deliberately NOT
 * recorded next to id keys (two shows can share a normalized title).
 *
 * The persisted key [upNextShowKey] builds is unchanged: this only decides
 * how many of the card's own keys are written for one dismissal.
 */
internal fun upNextDismissalKeys(item: UpNextItem): Set<String> =
    upNextStrongIdentityKeys(item).ifEmpty { setOf(upNextShowKey(item)) }

/**
 * The explicit hold/drop suppression word for [item], or null when not
 * suppressed (spec 2026-12-16, §3). Matched under every id flavor the card
 * carries, the same set a dismissal uses.
 */
internal fun upNextExplicitStatusReason(
    item: UpNextItem,
    suppressed: Map<String, String>
): String? {
    if (suppressed.isEmpty()) return null
    upNextDismissalKeys(item).forEach { key ->
        val word = suppressed[key]
        if (word == "hold" || word == "dropped") return word
    }
    return null
}

/**
 * Every identity this card carries, for the duplicate-collapse pass.
 *
 * A show reaches the rail under more than one id at once: local history and
 * add-on catalogs write "tt..." while the tracker cards and TMDB enrichment
 * use "tmdb:<n>". [upNextShowKey] can only name the one flavor a card
 * happens to carry, so the same show produced two different keys and survived
 * the collapse.
 *
 * What made that visible was a card whose enrichment had failed: no poster,
 * and the raw navigation id where its title should have been - so the title
 * fallback could not pair it with its twin either. Both twins resolve the
 * numeric TMDB id (enrichment fills it in, and a "tmdb:<n>" id normalizes to
 * the same number), so emitting a key per form the card knows lets them meet.
 *
 * [upNextShowKey] itself is deliberately NOT widened: it is the persisted
 * dismissal key, and changing its shape would orphan every dismissal already
 * stored on the device and in the cloud.
 */
internal fun upNextIdentityKeys(item: UpNextItem): Set<String> =
    upNextStrongIdentityKeys(item) + upNextTitleKey(item)

/**
 * The id-based identity keys only - [upNextIdentityKeys] without the title
 * fallback. A card with one of these can be compared exactly; the title exists
 * only for a card that has none (see [upNextGroupingKeys] and the duplicate
 * collapse's refusal to hide a differently-identified namesake).
 */
internal fun upNextStrongIdentityKeys(item: UpNextItem): Set<String> {
    val mediaType = upNextCanonicalMediaType(item.parentType, item.season, item.episode)

    return buildSet {
        upNextIdentifier(item.parentId)?.let { add("parent:$mediaType:$it") }

        item.tmdbId
            ?.takeIf { it > 0 }
            ?.let { add("parent:$mediaType:tmdb:$it") }
    }
}

/**
 * [upNextIdentityKeys] narrowed to one episode, so the same episode reached
 * from two id flavors pairs up - and a *different* episode of that show does
 * not, because it is a separate thing to continue.
 */
internal fun upNextEpisodeKeys(item: UpNextItem): Set<String> {
    val season =
        item.season

    val episode =
        item.episode

    if (season == null || episode == null) {
        return emptySet()
    }

    return upNextIdentityKeys(item)
        .mapTo(linkedSetOf()) { key -> "$key:$season:$episode" }
}

/**
 * Drops the redundant twin cards a show can pick up on the rail:
 *
 *  1. "up next" style cards (Next up / New episode / New season) for a show
 *     that already has an unfinished episode on the rail. A paused episode IS
 *     what "continue watching" means for that show, so the suggestion for the
 *     next one is only useful once the current episode is done.
 *  2. a remote card for the very same episode a local resume row covers,
 *     which can be keyed differently (imdb row vs tmdb/simkl card) and so
 *     survive the show-level dedupe. The local card wins: it is the one that
 *     can be resumed here with the exact stream it was paused on.
 *
 * Both cases are the same underlying bug - one show on the rail twice,
 * because the local row and the tracker card carry different id flavors
 * (which is how a show mid-S4E5 showed up alongside "New Episode S4E6").
 * Matching therefore falls back to the show title when the parent keys
 * disagree, and to the card's resolved TMDB id when even the titles cannot be
 * compared - a card whose enrichment failed carries the raw navigation id as
 * its title, which matches nothing (see [upNextIdentityKeys]).
 */
internal fun collapseDuplicateUpNextCards(
    items: List<UpNextItem>,
    authority: ResumeAuthority = ResumeAuthority.DEFAULT
): List<UpNextItem> {
    val authoritativeSource = authority.toResumeSource()

    fun hasSomethingToResume(item: UpNextItem): Boolean =
        item.badge == UpNextBadge.CONTINUE_WATCHING ||
            item.startPositionMs > 0L ||
            (item.progressPercent ?: 0f) > 0f

    fun isLocal(item: UpNextItem): Boolean =
        item.historyRowId != null

    val resumeKeys =
        items
            .filter { item -> hasSomethingToResume(item) }
            .flatMap { item -> upNextIdentityKeys(item) }
            .toSet()

    val localEpisodeKeys =
        items
            .filter { item -> isLocal(item) }
            .flatMap { item -> upNextEpisodeKeys(item) }
            .toSet()

    // F2 (spec 2026-12-15): a LOCAL advance card is this device's own next
    // episode, not a redundant tracker suggestion. A tracker resume card for an
    // older episode (or one Simkl left behind before it was rate-blocked) must
    // not collapse the local advance away in the dedupe pass - the local target
    // wins the cluster when the episodes disagree, and the tracker card may be
    // in-progress for an episode that is already finished.
    val localResumeKeys =
        items
            .filter { item ->
                item.historyRowId != null &&
                    !isLocalAdvanceCard(item) &&
                    hasSomethingToResume(item)
            }
            .flatMap { item -> upNextIdentityKeys(item) }
            .toSet()

    if (resumeKeys.isEmpty() && localEpisodeKeys.isEmpty()) {
        return items
    }

    return items.filterNot { item ->
        val matchesAnInProgressShow =
            upNextIdentityKeys(item)
                .any { key -> key in resumeKeys }

        val keptLocalAdvanceBesideTrackerResume =
            isLocalAdvanceCard(item) &&
                upNextIdentityKeys(item).none { key -> key in localResumeKeys }

        val redundantSuggestion =
            !hasSomethingToResume(item) &&
                matchesAnInProgressShow &&
                !keptLocalAdvanceBesideTrackerResume

        // A remote card that is the authoritative resume source is NOT a
        // redundant twin of this device's card for the same episode: the
        // viewer asked for its position to win, so it has to survive the
        // collapse to reach [resumeAuthorityWinner].
        val authoritativeRemoteResume =
            authority != ResumeAuthority.LOCAL &&
                item.resumeSource == authoritativeSource &&
                hasSomethingToResume(item)

        val remoteTwinOfALocalEpisode =
            !isLocal(item) &&
                !authoritativeRemoteResume &&
                upNextEpisodeKeys(item)
                    .any { key -> key in localEpisodeKeys }

        redundantSuggestion || remoteTwinOfALocalEpisode
    }
}

/**
 * Whether a Continue Watching card has art to draw.
 *
 * The card's own order, from `CompactUpNextCard`: the episode still, then the
 * show's backdrop, then its poster. Named here so the load trace counts what the
 * rail actually draws (spec 2026-11-24, F1) instead of a second reading of the
 * card's fallback chain - a card counted as "with art" for a field it never
 * draws would make every `cwload:` number a guess.
 */
internal fun upNextCardHasArt(item: UpNextItem): Boolean =
    !(item.episodeThumbnail ?: item.backdrop ?: item.poster).isNullOrBlank()

/**
 * One Continue Watching card built from a local watch-history row, and nothing
 * else.
 *
 * This was the body of the instant seed's `mapNotNull` (spec 2026-11-13): no
 * TMDB enrichment and no tracker round-trip, so the rail renders the moment Home
 * composes. It is a named function because the widget's background rebuild
 * (spec 2026-11-16, F1) needs the same card: that path has no ViewModel to hand
 * it a list, and a second reading of "what a history row looks like on the rail"
 * is exactly what a widget showing its own idea of Continue Watching would be.
 *
 * Null for a row that cannot make a card - no displayable name would be a blank
 * row - which every caller drops.
 */
internal fun instantContinueWatchingItem(
    entry: WatchHistoryEntity
): UpNextItem? {
    // A block body, not `=`: the title gate below is a `return null`, and Kotlin
    // forbids returns from an expression-bodied function.
    return UpNextItem(
        id = buildString {
            append("history:")
            append(entry.id)
            entry.season?.let { append(":s$it") }
            entry.episode?.let { append(":e$it") }
        },
        title =
            upNextDisplayTitleOrNull(
                entry.name,
                !entry.poster.isNullOrBlank()
            )
                ?: return null,
        poster = entry.poster,
        badge = UpNextBadge.CONTINUE_WATCHING,
        showTitle = if (entry.season != null && entry.episode != null) {
            entry.name
        } else {
            null
        },
        episodeTitle = entry.episodeTitle?.takeIf { it.isNotBlank() },
        episodeDescription = entry.overview?.takeIf { it.isNotBlank() },
        backdrop = entry.backdropUrl,
        clearLogo = entry.clearLogo,
        progressPercent = progressFromHistory(
            positionMs = entry.positionMs,
            durationMs = entry.durationMs
        ),
        remainingMinutes = calculateRemainingMinutes(
            positionMs = entry.positionMs,
            durationMs = entry.durationMs
        ),
        runtimeMinutes =
            if (entry.durationMs > 0L) {
                ((entry.durationMs + 30_000L) / 60_000L)
                    .toInt()
                    .coerceAtLeast(1)
            } else {
                null
            },
        streamUrl = entry.streamUrl,
        parentId = entry.parentId.ifBlank { entry.id },
        parentType = entry.type,
        season = entry.season,
        episode = namedEpisodeNumber(entry.episode),
        // A stream id keys an episode. When the row's episode is the source's
        // 0, there is no episode for it to key, so it is dropped with the number
        // rather than opening a phantom one.
        episodeStreamId = entry.episodeStreamId
            .takeIf { namedEpisodeNumber(entry.episode) != null },
        startPositionMs = entry.positionMs,
        recencyTimestamp = entry.updatedAt,
        historyRowId = entry.id
    )
}

/**
 * The show name of every Continue Watching parent a history read returned, keyed
 * by each spelling a card can carry (`upNextIdentifier` of the parent id, and the
 * row's own id).
 *
 * The hidden-titles filter needs a SHOW's name, and a card does not always arrive
 * with one: a resume row whose season never resolved is built without a
 * `showTitle`, and the card's own title can then be an episode's. The parent row
 * the builders read (`WatchHistoryEntity.name`) is the show's, so it is published
 * here - from the same rows the cards come from, which means a name is already in
 * hand when a card needs it and nothing reads the database again (see
 * `upNextHiddenIdentity`).
 *
 * Shared with the widget's background rebuild (spec 2026-11-16, F1) for the same
 * reason [instantContinueWatchingItem] is.
 */
internal fun continueWatchingShowNames(
    rows: List<WatchHistoryEntity>
): Map<String, String> =
    buildMap {
        rows.forEach { row ->
            val name =
                row.name.trim().takeIf { it.isNotEmpty() }
                    ?: return@forEach
            upNextBareId(row.parentId)
                ?.let { identifier -> put(identifier, name) }
            put(row.id, name)
        }
    }

/**
 * Minutes left in a card's episode, rounded up, or null when there is nothing to
 * count (no duration, no position, already finished).
 *
 * A top-level helper rather than a ViewModel member because the widget's
 * background rebuild builds the same card ([instantContinueWatchingItem]) with no
 * ViewModel in reach.
 */
internal fun calculateRemainingMinutes(
    positionMs: Long,
    durationMs: Long
): Int? {
    if (durationMs <= 0L || positionMs < 0L) {
        return null
    }

    val remainingMs =
        (durationMs - positionMs).coerceAtLeast(0L)

    // Batch I1: position >= duration is finished, not "no answer" - paint
    // 0m left (and no full bar) rather than hiding the time-left chip.
    if (remainingMs <= 0L) {
        return 0
    }

    return ((remainingMs + 30_000L) / 60_000L)
        .toInt()
        .coerceAtLeast(1)
}

/**
 * One card per show for the instant Continue Watching seed.
 *
 * The seed is built from `getContinueWatchingParentsSnapshot`, whose SQL
 * groups by the RAW parent id, so a show whose resume rows were written under
 * two id flavors ("tt..." from the player's canonicalization, "tmdb:<n>"
 * from the TMDB rows and the kids rails) arrives as TWO rows. The enriched
 * pass pairs those through the resolved TMDB id - which is exactly what the
 * snapshot does not have, since resolving it is the enrichment - so until that
 * pass finished the rail drew the same show twice.
 *
 * The display name is the only identity the two rows share at this point, so
 * that is what collapses them. [upNextTitleKey] is deliberately the key here
 * even though [upNextGroupingKeys] refuses it: a card with a resolved id can
 * meet its twin on that id, and grouping on the name would hide a different
 * title that shares one. A snapshot row has no such id to offer. Two genuinely
 * different titles that share a name would therefore collapse here too, but
 * only for the moment before the enriched list replaces this one, and the
 * newest row wins - so the card that survives is the one the viewer touched
 * last, not an arbitrary one.
 */
internal fun collapseInstantSnapshotItems(
    items: List<UpNextItem>
): List<UpNextItem> =
    items
        .groupBy(::upNextTitleKey)
        .mapNotNull { (_, group) ->
            group.maxWithOrNull(
                compareBy<UpNextItem> { it.recencyTimestamp }
                    // Furthest progress wins a same-touch tie: the card that
                    // records more of the episode is the one worth resuming.
                    // `thenByDescending` under maxWith picked the SMALLER
                    // position, i.e. the barely-started flavor.
                    .thenBy { it.startPositionMs }
                    .thenBy { it.id }
            )
        }

/**
 * The identity keys that may GROUP two rail cards into one, as opposed to the
 * looser [upNextIdentityKeys] used to pair a suggestion with the episode it
 * duplicates.
 *
 * The difference is the title key, and it matters here: two DIFFERENT titles
 * legitimately share a name (the two "Ghostbusters", a remake and its
 * original, a US and a UK series), and grouping on the name would hide one of
 * them. A card with a usable id is therefore grouped by its ids alone - the
 * resolved TMDB id is what pairs an "tt..." card with its "tmdb:..." twin,
 * since both sources resolve it (see buildLocalNextUpItem /
 * buildSimklUpNextItem). Only a card with no id at all falls back to the name,
 * which is the case where two flavors have nothing else to meet on.
 */
internal fun upNextGroupingKeys(
    item: UpNextItem
): Set<String> {
    val idKeys = upNextStrongIdentityKeys(item)

    return idKeys.ifEmpty { setOf(upNextTitleKey(item)) }
}

/**
 * The rail's Compose key for one card: the SHOW, not the leg that won this
 * build.
 *
 * The merge already collapses a show's legs into one card, and the card that
 * survives keeps the WINNING leg's [UpNextItem.id] - `simkl:show-1218` on one
 * rebuild, `nextup:tt0096697` on the next. Keying the rail on that id made an
 * ordinary rebuild look like a different item to Compose: the old node was
 * disposed, a new one composed, and its poster + backdrop were requested from
 * Coil and decoded again against a ~29 MB cache on a 192 MB-heap TV. That
 * churn across every visible card at once - the field's 2026-11-09 flips on
 * The Simpsons, Universal Basic Guys, Animal Control, The Paper, Forbidden
 * History, Good Times, Rooster and Breaking Bear, then a freeze and a silent
 * LMK kill - is what this key exists to stop. A winner flip now updates the
 * card in place: same node, same image, focus requester untouched.
 *
 * The key is built from the identity the merge itself clusters on
 * ([upNextStrongIdentityKeys]), in the order that keeps it stable whichever
 * flavor produced the card:
 *
 *  1. the resolved TMDB id - the one id every flavor resolves, which is what
 *     pairs an `tt...` leg with a `tmdb:<n>` leg at all;
 *  2. else the normalized parent id, for a card whose enrichment has not
 *     landed yet;
 *  3. else the title key - only a card with no id at all gets there, which is
 *     exactly the case [upNextGroupingKeys] falls back to the name for too.
 *
 * Every branch is a member of [upNextGroupingKeys], so cards in one cluster
 * agree, and two published cards cannot collide: the merge clusters by
 * union-find over those keys, so distinct survivors carry disjoint key sets
 * (a duplicate key in a LazyRow throws - the ANDROID-1D crash family).
 *
 * [UpNextItem.id] and [resumeSource] are unchanged: the diagnostics still
 * print the leg, and Remove / Mark as Watched resolve through other fields.
 */
internal fun upNextRailKey(item: UpNextItem): String {
    val mediaType =
        upNextMediaType(item.parentType)

    item.tmdbId
        ?.takeIf { it > 0 }
        ?.let { return "parent:$mediaType:tmdb:$it" }

    upNextIdentifier(item.parentId)
        ?.let { return "parent:$mediaType:$it" }

    return upNextTitleKey(item)
}

/**
 * The second half of the rail's one-card-per-show rule: merges the strict
 * [upNextGroupingKeys] clusters that name the same show but could not meet on
 * an id.
 *
 * [upNextGroupingKeys] pairs a show through its resolved TMDB id, which is
 * exact - and that is the only id a card from another flavor is guaranteed to
 * share. When one side's TMDB resolution FAILED it carries just its own
 * flavor's parent id (an imdb one, typically) and the two clusters sit side by
 * side, which is the "a couple of shows stay doubled on Continue Watching"
 * report. The name is then the only common ground, so clusters are merged on
 * the title key - guarded, so the merge can never swallow a genuinely
 * different show: two clusters that each resolved a TMDB id are two different
 * shows however they are named (the two "Ghostbusters"), and only a pair whose
 * resolved ids do not contradict may merge. One unresolved twin therefore
 * joins its show, and two fully-resolved namesakes stay two cards.
 */
internal fun mergeTitleTwinClusters(
    groups: List<List<UpNextItem>>
): List<List<UpNextItem>> {
    if (groups.size < 2) return groups

    val parent = IntArray(groups.size) { it }

    fun root(index: Int): Int {
        var node = index
        while (parent[node] != node) node = parent[node]
        var cursor = index
        while (parent[cursor] != cursor) {
            val next = parent[cursor]
            parent[cursor] = node
            cursor = next
        }
        return node
    }

    // The TMDB ids each CLUSTER has resolved. Merging is only allowed while
    // the union of the two does not claim two different ids.
    val idsByRoot =
        groups
            .map { group ->
                group.mapNotNull { item -> item.tmdbId?.takeIf { it > 0 } }
                    .toMutableSet()
            }
            .toMutableList()

    fun union(a: Int, b: Int) {
        val rootA = root(a)
        val rootB = root(b)
        if (rootA == rootB) return
        val winner = if (rootA < rootB) rootA else rootB
        val loser = if (winner == rootA) rootB else rootA
        idsByRoot[winner] += idsByRoot[loser]
        idsByRoot[loser] = mutableSetOf()
        parent[loser] = winner
    }

    val firstByTitle = HashMap<String, Int>()

    groups.forEachIndexed { index, group ->
        for (key in group.mapTo(linkedSetOf()) { item -> upNextTitleKey(item) }) {
            val first = firstByTitle.putIfAbsent(key, index)
            if (first != null) {
                val unionIds = idsByRoot[root(first)] + idsByRoot[root(index)]
                if (unionIds.size <= 1) union(first, index)
            }
        }
    }

    val merged = LinkedHashMap<Int, MutableList<UpNextItem>>()
    groups.forEachIndexed { index, group ->
        merged.getOrPut(root(index)) { mutableListOf() }.addAll(group)
    }

    return merged.values.toList()
}

/**
 * Groups [items] into clusters that share at least one key, transitively:
 * A-B and B-C land in one cluster even when A and C have no key in common.
 *
 * Used wherever the rail must show one card per show. A show reaches it under
 * "tt...", "tmdb:<n>" and a bare numeric id at once, and each key alone only
 * names the flavor that card happens to carry - which is how the same show
 * survived as two cards after the show-level dedupe compared one hand-picked
 * key per card.
 *
 * Clusters come back in first-appearance order and keep input order inside a
 * cluster, so a caller that picks a winner and then sorts stays
 * deterministic.
 */
internal fun <T> clusterByIdentityKeys(
    items: List<T>,
    keysOf: (T) -> Set<String>
): List<List<T>> {
    if (items.isEmpty()) return emptyList()

    val parent = IntArray(items.size) { it }

    fun root(index: Int): Int {
        var node = index
        while (parent[node] != node) node = parent[node]

        // Path compression, so a card carrying many keys stays cheap to merge.
        var cursor = index
        while (parent[cursor] != cursor) {
            val next = parent[cursor]
            parent[cursor] = node
            cursor = next
        }
        return node
    }

    fun union(a: Int, b: Int) {
        val rootA = root(a)
        val rootB = root(b)
        if (rootA == rootB) return

        // Lower index wins, so the cluster's representative is its first
        // member and the output order above holds.
        if (rootA < rootB) parent[rootB] = rootA else parent[rootA] = rootB
    }

    val firstOwnerByKey = HashMap<String, Int>()

    items.forEachIndexed { index, item ->
        for (key in keysOf(item)) {
            val first = firstOwnerByKey.putIfAbsent(key, index)
            if (first != null) union(first, index)
        }
    }

    val clusters = LinkedHashMap<Int, MutableList<T>>()

    items.forEachIndexed { index, item ->
        clusters.getOrPut(root(index)) { mutableListOf() }.add(item)
    }

    return clusters.values.toList()
}

/**
 * Collapses the Upcoming rail's just-built rows to ONE per show.
 *
 * A show has exactly one next unaired episode, so a second row for the same
 * show is a duplicate. The rail merges two sources that name a show
 * differently - the local cards carry its canonical imdb id, the
 * Simkl-derived caught-up cards carry the tracker's flavor - and
 * [UpcomingEpisode] alone cannot tell those apart because it keeps no resolved
 * TMDB id. Pairing therefore happens on the SOURCE cards
 * ([upNextGroupingKeys]) before the winner is kept.
 *
 * The earliest air date wins: within one show the rows describe the same real
 * episode, so the earlier date is the one the second-source correction left in
 * place. Ties prefer the row that knows an episode title and then artwork, so
 * the surviving card is the informative one.
 */
internal fun selectUpcomingPerShow(
    rows: List<Pair<UpNextItem, UpcomingEpisode>>
): List<UpcomingEpisode> =
    clusterByIdentityKeys(
        rows
    ) { (item, _) -> upNextGroupingKeys(item) }
        .map { group ->
            group
                .minWith(
                    compareBy<Pair<UpNextItem, UpcomingEpisode>> { (_, episode) ->
                        // Batch H: an undated row must never beat a dated one,
                        // even when its epoch default is zero.
                        episode.airDateEpochMs <= 0L
                    }
                        .thenBy { (_, episode) -> episode.airDateEpochMs }
                        .thenBy { (_, episode) ->
                            if (episode.season > 0 && episode.episode > 0 || episode.isDigitalRelease) 0 else 1
                        }
                        .thenByDescending { (_, episode) ->
                            episode.episodeTitle != null
                        }
                        .thenByDescending { (_, episode) ->
                            !episode.poster.isNullOrBlank()
                        }
                        .thenBy { (item, _) -> item.title.lowercase() }
                )
                .second
        }

/**
 * True when a series resolution pass ended with nothing to continue to: it
 * counted the show's aired episodes and every one of them is watched, and the
 * caller supplied no next-episode hint.
 *
 * A pass that counted NOTHING ([totalAiredEpisodes] null / zero - every season
 * lookup failed) is not this case: an offline device cannot prove the viewer
 * is caught up, and hiding shows on a failed lookup is worse than showing one
 * card too many.
 *
 * The hint is excluded because it is the caller's own answer: a tracker can
 * queue an episode that TMDB has not aired or listed yet, and such a show is
 * deliberately kept on the rail (see
 * ShowCompletionRules.isContinueWatchingCandidate).
 *
 * Top level on purpose: the resolver that uses it is a private member of
 * HomeViewModel, and a rule declared next to it would be a member too - i.e.
 * unreachable from the unit tests that pin this behavior down.
 */
internal fun hasNothingLeftToWatch(
    @Suppress("UNUSED_PARAMETER") simklSeason: Int?,
    @Suppress("UNUSED_PARAMETER") simklEpisode: Int?,
    watchedAiredEpisodes: Int,
    totalAiredEpisodes: Int?
): Boolean =
    totalAiredEpisodes != null &&
        totalAiredEpisodes > 0 &&
        watchedAiredEpisodes >= totalAiredEpisodes

/**
 * The next-episode legs' admission rule (Slice A, X1b/X3b): a tracker row is a
 * Continue Watching candidate only while the show still has an aired episode the
 * profile has not watched.
 *
 * [resolveSeriesTargetFromSharedWatchedState] answers that from the same season
 * walk the local and Simkl legs use, and its null IS the caught-up answer, so a
 * leg drops a null target. But the walk is handed the tracker's own
 * furthest-watched pair as its hint, which keeps a tracker card alive for a show
 * whose AIRED queued episode the profile has already watched - on that path the
 * resolver does not answer null, it answers the known pair with the totals that
 * say nothing is left (see `hasNothingLeftToWatch`). This is the second test the
 * newer legs need, kept here so both of them read the same one. (An UNAIRED hint
 * is refused by the resolver itself since spec 2026-11-30; this test still backs
 * up the aired-but-already-watched case.)
 *
 * Conservative on purpose: a walk that could not count the show (no totals - an
 * offline device, or a watched state it could not read completely) keeps the
 * card, because an unreadable state cannot prove a backlog is finished.
 */
internal fun ResolvedHomeSeriesTarget.isCaughtUpByTotals(): Boolean {
    val watched = episodesWatched ?: return false
    val total = episodesTotal ?: return false
    return total > 0 && watched >= total
}

/**
 * Upcoming's INCLUSION rule: only a show the viewer is CAUGHT UP on advertises
 * its next unaired episode.
 *
 * Reported: "stuff I'm not caught up to is showing in the Upcoming because it
 * has new aired episodes out - only shows I'm caught up to should be seeing the
 * new unaired episodes". The rail is fed from Continue Watching, which carries
 * every show with something left to watch, so a show three episodes behind and
 * still airing was announcing "the next one airs Friday" over the episodes the
 * viewer has not got to yet. Those already-aired episodes are what is waiting;
 * the episode after them is not news.
 *
 * "Every aired episode watched" is the same caught-up the rest of the app
 * already means by it - the detail page's caught-up state and the eye marker's
 * rule (see `LocalSeriesProgress.isCaughtUp`) - so the rail now agrees with
 * them instead of contradicting them.
 *
 * Continue Watching is deliberately NOT gated this way. The NEW SEASON and
 * NEW EPISODE badges are the alert that an episode has ARRIVED, and they are
 * exactly what tells the viewer there is something to catch up on; the user
 * asked for those to be kept.
 *
 * A show whose episode list could not be counted ([UpNextItem.episodesTotal]
 * null or zero - every season lookup failed) is kept: an offline device cannot
 * prove a backlog, and the same reasoning keeps such a show on Continue
 * Watching (see [hasNothingLeftToWatch]). A tracker's queued next episode is
 * unaffected for the same reason - a show with every aired episode watched is
 * caught up even when the tracker is pointing at an episode TMDB has not aired.
 *
 * Top level and pure so the rule can be pinned by a test: the rail itself is
 * built by a private method that needs a database, a tracker session and a
 * network.
 */
internal fun isCaughtUpForUpcoming(item: UpNextItem): Boolean {
    val airedEpisodes = item.episodesTotal?.takeIf { it > 0 } ?: return true
    return (item.episodesWatched ?: 0) >= airedEpisodes
}

/**
 * The position of the Continue Watching rail's HEAD card: the first card, the
 * one the rail's own landing puts focus on.
 *
 * Named rather than written as a literal `0` at each use, so "the rail lands on
 * its head" reads the same in the scroll, the walk check and the tests.
 */
internal const val CONTINUE_WATCHING_HEAD_INDEX = 0

/**
 * How many frames the Continue Watching rail gives the head card to attach
 * before it stops asking for focus on it.
 *
 * A request against the head's `FocusRequester` is a miss while the card has no
 * node yet - `scrollToItem` composes it, but a busy first composition can still
 * need a frame or two - and the miss is silent (the call returns false), so the
 * rail retries rather than leaving the viewer on whatever card focus happened to
 * be on. Twelve frames is the guide's own retry budget for the same race.
 */
internal const val CONTINUE_WATCHING_LANDING_ATTEMPTS = 12

/**
 * Whether focus arriving on the card at [cardIndex] means the VIEWER has taken
 * the Continue Watching rail over.
 *
 * The rail loads in stages: the local snapshot seeds an older "most recent"
 * card, and the enriched merge (or a tracker's feed) then puts a newer one at
 * the front. The cards are keyed by identity, so the focus node FOLLOWS the card
 * that moved - which left the rail scrolled to the second card, focus on it, and
 * the real first card off-screen to the left (reported as "focus is on the chip
 * I already had, and I have to scroll left to see the new one").
 *
 * The rail corrects that by putting focus back on its head, but only for a rail
 * the viewer has not walked themselves. Focus sitting on a card that is NOT the
 * head is the viewer having chosen where to be - a D-pad step along the row, a
 * card a previous visit left them on - and a background refresh must never yank
 * focus off it. Focus on the head itself (what Compose puts there when Home
 * opens, and what the rail's own landing asks for) is not a walk.
 */
internal fun continueWatchingWalkedByFocus(cardIndex: Int): Boolean =
    cardIndex != CONTINUE_WATCHING_HEAD_INDEX

/**
 * Whether the Continue Watching rail may move focus back to its head card.
 *
 * [railHasFocus] is whether focus is anywhere inside the rail. A load that lands
 * while the viewer is in the top bar or on another rail must leave focus alone:
 * moving it would pull them into a rail they are not in.
 *
 * [viewerWalkedRail] is [continueWatchingWalkedByFocus] accumulated over the
 * rail's life. Once the viewer has walked it the rail is theirs for good, so a
 * refresh that arrives an hour later does not undo their choice either.
 */
internal fun continueWatchingLandsOnHead(
    railHasFocus: Boolean,
    viewerWalkedRail: Boolean,
    billboardClaimInFlight: Boolean = false
): Boolean = railHasFocus && !viewerWalkedRail && !billboardClaimInFlight

/**
 * Whether Continue Watching may complete Home's INITIAL landing on its head
 * card.
 *
 * Reported (field, 2026-10-15): on fresh entry the rail's data arrives second -
 * the genre browse chip row composes first out of fast local data - and the
 * landing above never ran, because it is gated on [railHasFocus] and focus was
 * on the chip. The gate's intent is right ("a load that lands while the viewer
 * is in the top bar or on another rail must leave focus alone"); it simply
 * cannot tell the chip the viewer never left from one they chose. The viewer was
 * left scrolling up to reach the rail they had come for.
 *
 * Reported again (field, 2026-10-22, Onn 4K Plus, 0.9.25): the landing existed
 * but did not always win, with no pattern the viewer could see. Continue Watching
 * composes EMPTY until its data emits, so the framework's default focus settled
 * on the first focusable that existed - the chip row in the warm half of the
 * race, but just as often the Upcoming rail's head or a catalog rail's first
 * card (cold caches, a profile switch, a slow merge). The gate above read focus
 * LOCATION as a stand-in for viewer intent, so in those sessions the fresh-entry
 * branch declined its own landing, silently, and focus stayed wherever the race
 * happened to leave it. Upcoming and the catalog rails have no landing of their
 * own; nothing was stealing it.
 *
 * The gate is the viewer's INTENT now: [viewerMovedFocusSinceEntry] is latched by
 * the screen on the first deliberate D-pad press after entry (see HomeScreen's
 * root key handler), and where focus happens to rest is not consulted at all. A
 * default is not a choice, whichever rail it landed on - so the landing answers
 * the same whether the framework left focus on the chip row, on Upcoming or on
 * a catalog poster, and a viewer who has started navigating is never relocated.
 *
 * [isFreshEntry] keeps it out of the Detail return, where the ViewModel seeds a
 * focus-restore target and the existing restore owns the landing (see
 * HomeViewModel.lastFocusedRailItemKey); [initialLandingDone] makes it a one-shot
 * per composition, because the head card being deleted mid-session is the remove
 * signal's own landing and must still be able to run.
 *
 * [heroPresent] (spec 2026-11-12, F5) is the one layout that must NOT land here:
 * in Spotlight the hero is the rails list's own first item, so landing on a rail
 * scrolls the column - and the render line caught it doing exactly that, entry
 * after entry: `list=hero-not-visible first=#1+4px`. The hero owns the entry
 * focus in that layout (its Play pill), so the landing declines rather than
 * compete for it.
 */
internal fun continueWatchingLandsOnFreshEntry(
    isFreshEntry: Boolean,
    initialLandingDone: Boolean,
    viewerMovedFocusSinceEntry: Boolean,
    heroPresent: Boolean = false
): Boolean =
    isFreshEntry && !initialLandingDone && !viewerMovedFocusSinceEntry && !heroPresent

/**
 * Where a laid-out node sits in the window, as the fresh-entry landing's
 * visibility check reads it.
 *
 * Recorded from layout rather than held in Compose state on purpose: the head
 * card's bounds move on every frame of a scroll, and a state write there would
 * recompose the rail on every scroll tick to answer a question only the landing
 * coroutine asks - and asks by reading the field, after a frame has been
 * awaited. So this is a plain holder, not observable state.
 *
 * Both fields are NaN until a layout reports them - a node that has not been
 * measured yet - which is the "unknown" answer [landingCardOnScreen] treats as
 * NOT on screen: a landing cannot claim a visibility it has not observed.
 */
internal class LandingBounds {

    var topPx: Float = Float.NaN
        private set

    var bottomPx: Float = Float.NaN
        private set

    fun record(topPx: Float, bottomPx: Float) {
        this.topPx = topPx
        this.bottomPx = bottomPx
    }
}

/**
 * How much of the head card may sit outside the viewport and still count as
 * landed: one pixel.
 *
 * The landing line is computed in floats from measured heights, so a card that
 * sits exactly on it can round a hundredth past the edge. Anything more than
 * that would be a card the viewer still has to press Down to see, which is the
 * report this check exists for.
 */
internal const val LANDING_ON_SCREEN_TOLERANCE_PX = 1f

/**
 * Whether the Continue Watching head card is where the fresh-entry landing
 * promised it: inside the rails viewport, which is the band the viewer can
 * actually see under the hero.
 *
 * Both rects are in the same coordinate space (window, from `boundsInWindow`),
 * so the comparison is direct. Unknown bounds - NaN, from a node that has not
 * been measured yet - answer false rather than true: the landing retries, and a
 * card whose position was never observed must not be reported as landed.
 *
 * The bar is the card being FULLY inside, not merely intersecting. A four-pixel
 * sliver of a card at the bottom edge is the "you can't see what is focused"
 * state this fix is for, and "intersects" would call it a landing.
 */
internal fun landingCardOnScreen(
    cardTopPx: Float,
    cardBottomPx: Float,
    viewportTopPx: Float,
    viewportBottomPx: Float,
    tolerancePx: Float = LANDING_ON_SCREEN_TOLERANCE_PX
): Boolean {
    if (cardTopPx.isNaN() || cardBottomPx.isNaN()) return false
    if (viewportTopPx.isNaN() || viewportBottomPx.isNaN()) return false
    // A viewport with no height is not a viewport: nothing can be inside it.
    if (viewportBottomPx <= viewportTopPx) return false
    // A card with no height was never laid out.
    if (cardBottomPx <= cardTopPx) return false
    return cardTopPx >= viewportTopPx - tolerancePx &&
        cardBottomPx <= viewportBottomPx + tolerancePx
}

/**
 * One row in the Home "Upcoming" rail: a show's next unaired episode,
 * derived for free from the Continue Watching enrichment (the TMDB detail
 * it already fetches carries next_episode_to_air). No extra network calls.
 */
data class UpcomingEpisode(
    val id: String,
    val parentId: String,
    val parentType: String,
    val title: String,
    val poster: String?,
    val backdrop: String?,
    val season: Int,
    val episode: Int,
    val airDateEpochMs: Long,
    val airDateLabel: String,
    /** Batch D: semantic air-date kind for locale-independent logic. */
    val airDateKind: AirDateLabelKind = AirDateLabelKind.DATE,
    /** Batch D: ISO local air date (yyyy-MM-dd). */
    val airDateIso: String = "",
    /** Episode title from TMDB, when available for the unaired episode. */
    val episodeTitle: String? = null,
    /** Absolute calendar date ("Mon, Sep 15") for the hero's date line. */
    val airDateFull: String = "",
    /** True when E01 — renders the card's badge as "NEW SEASON". */
    val isSeasonPremiere: Boolean = false,
    /** Batch E3: the same markers and finale flag as the other rails. */
    val isWatched: Boolean = false,
    val isPartiallyWatched: Boolean = false,
    val isFinale: Boolean = false,
    /** Batch H: a watchlist movie's upcoming digital release, not an episode. */
    val isDigitalRelease: Boolean = false
)

internal data class ResolvedHomeSeriesTarget(
    // Nullable on purpose. The resolution's last resort - a show whose season
    // walk resolved no episode at all - knows no pair, and an unknown episode
    // must stay unknown: reported as Continue Watching cards reading "season 1
    // episode 1" for shows the viewer had actually been watching, which is
    // exactly the pair the S1E1 default invented for a show with no episode
    // list. Callers print what they have (see [upNextEpisodeLabel] /
    // [upNextCardEpisodePair]); null prints nothing rather than a guess.
    val season: Int? = null,
    val episode: Int? = null,
    val streamId: String? = null,
    val startPositionMs: Long = 0L,
    val isResume: Boolean = false,
    val airDate: String? = null,
    val episodeTitle: String? = null,
    val episodeDescription: String? = null,
    val runtimeMinutes: Int? = null,
    val episodesWatched: Int? = null,
    val episodesTotal: Int? = null,
    val episodesRemaining: Int? = null,

    /**
     * The counts are UNKNOWN, not zero (spec 2026-12-01, CW counts).
     *
     * Set only by the incomplete-state guard in
     * `resolveSeriesTargetFromSharedWatchedState`, whose answer is a non-null
     * target carrying no counts: the watched state could not be read
     * completely, so nothing may be counted from it. The Continue Watching row
     * build withholds its own local fallbacks when this is set - a whole-show
     * completion count paired with one season's stored total would print a
     * clamped lie ("22 of 22") where the confident wrong zero used to be.
     *
     * Cached totals are still trusted: under the new code the totals cache is
     * complete-derived by construction - only a target with BOTH counts, or a
     * prior entry that was itself complete-derived, can write it - so a
     * [com.kennyb1201.kbstream.ui.home.ShowEpisodeTotals] read from the cache
     * on a cold resolve is still a real answer.
     */
    val countsUnknown: Boolean = false,

    val episodeThumbnail: String? = null,
    val episodeRating: Double? = null,

    /** True when this target is the last aired episode of its season. */
    val isSeasonFinale: Boolean = false,

    /** True when this target is the show's final aired episode. */
    val isSeriesFinale: Boolean = false,
)

internal data class ShowEpisodeTotals(
    val watched: Int,
    val total: Int
)

/**
 * One card per show from a leg whose enumeration can name the same show twice.
 *
 * MDBList's watched index keeps the tracker's two id forms apart (see
 * `mdbListWatchedEpisodesByShow`), so one show can be enumerated as `tt1234567`
 * and again as `tmdb:456`. Both resolve to the same TMDB show, and two rail
 * slots for one show is exactly what [com.kennyb1201.kbstream.ui.home
 * .dedupeAndSortUpNext]'s funnel exists to prevent - but the funnel must be a
 * backstop, not the plan: the surviving card's identity would then be whichever
 * twin the cluster winner happened to pick, instead of a rule.
 *
 * So the leg dedupes itself, on the TMDB id the two forms share, preferring the
 * IMDb-form card (the app's identity rule - the same preference
 * `traktNextEpisodeParentId` states). A card with no TMDB id cannot be paired
 * with anything, because nothing says it is the same show, so it is kept as it
 * is.
 */
internal fun dedupeTrackerNextEpisodeCards(
    cards: List<UpNextItem>
): List<UpNextItem> {
    if (cards.size < 2) return cards

    val byTmdbId = LinkedHashMap<Int, UpNextItem>()
    val unpaired = ArrayList<UpNextItem>()

    cards.forEach { card ->
        val tmdbId = card.tmdbId ?: 0
        if (tmdbId <= 0) {
            unpaired += card
            return@forEach
        }

        val existing = byTmdbId[tmdbId]
        byTmdbId[tmdbId] =
            when {
                existing == null -> card
                // IMDb-first, deterministically: the surviving card must not
                // depend on which twin was enumerated first.
                !existing.isImdbFormCard() && card.isImdbFormCard() -> card
                else -> existing
            }
    }

    return byTmdbId.values.toList() + unpaired
}

/** True when this card's parent id is the IMDb form (`tt…`). */
internal fun UpNextItem.isImdbFormCard(): Boolean =
    parentId?.startsWith("tt", ignoreCase = true) == true

internal sealed interface SimklUpNextResult {

    data class Success(
        val items: List<UpNextItem>
    ) : SimklUpNextResult

    data object NotConfigured : SimklUpNextResult

    data class Failed(
        val error: Throwable
    ) : SimklUpNextResult
}

/**
 * What Trakt's next-episode leg answered.
 *
 * The tri-state is the Simkl one, and it is a sealed result rather than a bare
 * `List<UpNextItem>` because the caller has to tell two "nothing"s apart:
 *
 *  - [NotConfigured] - no Trakt account. Its cards are stale by definition, so
 *    the slot is arrived with the paused half alone - which is empty when there
 *    is no account - rather than left holding them.
 *  - [Failed] - the account is there but the read threw. No answer is not an
 *    empty answer: the caller does not arrive at all, and the previous cards
 *    stay on screen.
 *
 * The PAUSED half has its own result since spec 2026-11-29 (G6) - see
 * [TraktPausedUpNextResult]. Both halves are one slot, so a failed paused half
 * has to stop the whole arrival rather than look like an empty one.
 */
internal sealed interface TraktNextUpResult {

    data class Success(
        val items: List<UpNextItem>
    ) : TraktNextUpResult

    data object NotConfigured : TraktNextUpResult

    data class Failed(
        val error: Throwable
    ) : TraktNextUpResult
}

/**
 * What Trakt's PAUSED leg answered (spec 2026-11-29, G6).
 *
 * The same tri-state as [TraktNextUpResult], and it exists for the mirror-image
 * reason: this leg used to be a bare `List<UpNextItem>` whose playback-sessions
 * read degraded to `emptyList()` on a throw, so a transient failure on the LIVE
 * read was indistinguishable from "nothing paused" - and the fan-out, arriving
 * `paused + next.items`, replaced the slot with the next-episode cards and wiped
 * the paused ones. The next-episode half reads a CACHED snapshot, so it succeeds
 * exactly when the network is flaky, which is what made that a normal trigger
 * rather than an exotic one.
 *
 *  - [Success] - the read answered, even with zero sessions. An empty success
 *    is still an answer: a viewer who cleared every paused session must see the
 *    cards go, so this arm still arrives (and so clears stale paused cards).
 *  - [NotConfigured] - no account. Its cards are stale by definition; the slot
 *    is arrived with the next-episode half alone, as it always was.
 *  - [Failed] - the account is there but the session read threw. No answer is
 *    not an empty answer: the caller does not arrive at all, so the whole slot
 *    - paused AND next-episode cards - keeps its previous cards.
 *
 * Only the FETCH decides these arms: a single session that cannot be resolved
 * into a card is still dropped on its own, never the leg.
 */
internal sealed interface TraktPausedUpNextResult {

    data class Success(
        val items: List<UpNextItem>
    ) : TraktPausedUpNextResult

    data object NotConfigured : TraktPausedUpNextResult

    data class Failed(
        val error: Throwable
    ) : TraktPausedUpNextResult
}

/**
 * What BingeCat's next-episode leg answered (Slice A, X3).
 *
 * Same three states as [TraktNextUpResult], with one wrinkle that belongs to
 * BingeCat's read: the repository answers `null` BOTH for a failed page and for
 * its own gates (see `watchedHistorySnapshot`), so the leg checks the gates
 * itself first. Past those gates a `null` can only mean the read failed, and it
 * is reported as [Failed] rather than as an empty history.
 */
/**
 * The anime legs' Continue Watching answer (spec 2026-11-13, F2).
 *
 * The same three-way split as BingeCat's: a leg with no username saved is
 * NotConfigured and its slot is cleared, a failed read is Failed and the slot
 * keeps its previous cards, and an answer - even an empty one - replaces it.
 */
internal sealed interface AnimeNextUpResult {
    /**
     * The cards an anime leg's read proved, and whether the read was the whole
     * slice (spec 2026-11-29, audit G14).
     *
     * [complete] false means the read stopped on its fast page budget with more
     * rows behind it: these cards paint now, a completion pass follows, and the
     * slot is republished when that lands. A leg that answers in one response
     * (AniList, MAL) is always complete.
     */
    data class Success(
        val items: List<UpNextItem>,
        val complete: Boolean = true
    ) : AnimeNextUpResult
    data object NotConfigured : AnimeNextUpResult
    data class Failed(val error: Throwable) : AnimeNextUpResult
}

internal sealed interface BingeCatNextUpResult {

    data class Success(
        val items: List<UpNextItem>
    ) : BingeCatNextUpResult

    data object NotConfigured : BingeCatNextUpResult

    data class Failed(
        val error: Throwable
    ) : BingeCatNextUpResult
}

/**
 * What MDBList's next-episode leg answered (Slice A extension, X1).
 *
 * The same tri-state as [TraktNextUpResult] and [BingeCatNextUpResult], for the
 * same reason: the caller has to tell two "nothing"s apart.
 *
 *  - [NotConfigured] - no MDBList key. Its cards are stale by definition, so
 *    the slot is arrived with the paused half alone (empty without a key)
 *    rather than left holding them.
 *  - [Failed] - the key is there but the read threw. No answer is not an empty
 *    answer: the caller does not arrive at all, and the previous cards stay.
 *    The snapshot layer already serves its last good copy on a mid-walk
 *    failure, so this arm is a throw and nothing less.
 *
 * The PAUSED half has its own result since spec 2026-11-29 (G6) - see
 * [MdbListPausedUpNextResult].
 */
internal sealed interface MdbListNextUpResult {

    data class Success(
        val items: List<UpNextItem>
    ) : MdbListNextUpResult

    data object NotConfigured : MdbListNextUpResult

    data class Failed(
        val error: Throwable
    ) : MdbListNextUpResult
}

/**
 * What MDBList's PAUSED leg answered (spec 2026-11-29, G6).
 *
 * The same three states and the same reason as [TraktPausedUpNextResult]: the
 * leg used to swallow `getPlaybackSessions` AND the outer catch into
 * `emptyList()`, so the fan-out could not tell a failed live read from an
 * account with nothing paused, and arriving `paused + next.items` replaced the
 * slot - wiping the paused cards the viewer was looking at - while the cached
 * next-episode half answered successfully.
 *
 *  - [Success] - the read answered, even with zero sessions (an answer, so the
 *    stale paused cards go).
 *  - [NotConfigured] - no key; the slot is arrived with the next-episode half
 *    alone, as it always was.
 *  - [Failed] - the key is there but the session read threw. The caller does
 *    not arrive, so the whole slot keeps its previous cards.
 */
internal sealed interface MdbListPausedUpNextResult {

    data class Success(
        val items: List<UpNextItem>
    ) : MdbListPausedUpNextResult

    data object NotConfigured : MdbListPausedUpNextResult

    data class Failed(
        val error: Throwable
    ) : MdbListPausedUpNextResult
}

/**
 * What a BingeCat history read answered, carried into the watched-state union
 * (Slice A, X3c).
 *
 * A value rather than a nullable snapshot because "this caller never read
 * BingeCat's history" and "the read failed" are different answers: the first
 * contributes nothing and marks nothing, while the second is NO EVIDENCE and has
 * to mark the show incomplete - otherwise a BingeCat-only show would be resolved
 * against a map that says nothing was watched and land on S1E1.
 *
 * Passing it in is also what keeps the leg to ONE paged read per build: the
 * history feed has no cache of its own, so asking it per show would re-page the
 * account's whole timeline for every card.
 */
internal sealed interface BingeCatHistoryRead {

    data class Read(
        val snapshot: BingeCatWatchedSnapshot
    ) : BingeCatHistoryRead

    data object Failed : BingeCatHistoryRead
}

