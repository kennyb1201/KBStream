package com.kennyb1201.kbstream.ui.search

import com.kennyb1201.kbstream.data.library.HiddenTitleKeys
import com.kennyb1201.kbstream.data.tmdb.genreIdForName

/**
 * The rules behind Search's "Pick something" screen (spec 2026-12-08, picker).
 *
 * The screen exists to answer one question - "what do I watch right now?" - and
 * everything that decides the answer is here, pure and free of Android, so a
 * plain-JVM test pins it rather than a device. The UI is a view of three
 * choices (runtime, mood, sources) and one list of candidates; the shuffle
 * dialogue, the empty state and the per-profile "not tonight" list are all
 * derived from these functions.
 *
 * Deliberately NOT on Home: Home's rows and rails are untouched, and nothing
 * here is reachable from it (the entry lives at the top of Search).
 */

/**
 * The runtime chips.
 *
 * [capMinutes] is the ceiling, in minutes, applied to a MOVIE's runtime or a
 * SERIES' typical episode runtime - the only runtime TMDB has for a show. A
 * candidate with no known runtime is excluded once a cap is chosen and kept
 * when the choice is [ANY]: "Under 90" is a promise about the number, and a
 * title whose number nobody knows cannot keep it, while "Any" promises nothing.
 */
internal enum class PickerRuntime(val label: String, val capMinutes: Int?) {
    ANY("Any", null),
    UNDER_60("Under 60", 60),
    UNDER_90("Under 90", 90),
    UNDER_2H("Under 2h", 120);

    /**
     * The next looser chip, for the empty state's "try …" sentence.
     *
     * Looser for "Under 60" is "Under 90" (the example in the spec), because a
     * shorter ceiling is the stricter promise; past the widest cap the answer
     * is the unconstrained one.
     */
    val looser: PickerRuntime
        get() = entries.getOrNull(ordinal + 1) ?: ANY
}

/**
 * The mood chips, and the only place a mood is defined.
 *
 * TMDB genre names, lower-cased, plus the keywords the two moods that no genre
 * alone describes are built from. A mood matches on genre OR keyword, so
 * "Mind-bending" reaches a science-fiction film by its genre and a twist-led
 * thriller by its keyword. The discover query maps these names through the
 * shared cross-media genre table ([genreIdForName]), never a second local
 * movie/TV id table.
 *
 * [BACKGROUND] is the "something on while I do something else" mood: it uses
 * the light, familiar genres and asks the ordering to put what the viewer has
 * already started first ([prefersStarted]), which is the "rewatchable" half of
 * the promise - the picker never invents a rewatch, it just sorts one up.
 */
internal enum class PickerMood(
    val label: String,
    val genres: Set<String>,
    val keywords: Set<String> = emptySet(),
    val prefersStarted: Boolean = false
) {
    ANY("Any", emptySet()),
    LIGHT("Light", setOf("comedy", "family", "romance")),
    TENSE("Tense", setOf("thriller", "horror", "crime")),
    FUNNY("Funny", setOf("comedy")),
    FAMILY("Family", setOf("family", "animation")),
    MIND_BENDING(
        "Mind-bending",
        setOf("science fiction", "mystery"),
        setOf("twist", "mind bending", "time loop", "parallel world", "unreliable narrator", "puzzle")
    ),
    BACKGROUND(
        "Background",
        setOf("comedy", "family", "romance", "documentary"),
        prefersStarted = true
    )
}

/**
 * Where the picker is allowed to look.
 *
 * [EVERYWHERE] is the default (spec 2026-12-08): the first open of the picker
 * showed a handful of local rows or nothing at all, and the field report was
 * "yes more pages and yes everywhere auto on". It is the catalog through the
 * reads Search already makes, so a picker open answers with a deep grid without
 * a chip being touched first.
 *
 * The local sources are off until asked for: [LIBRARY] and [WATCHLIST] are
 * "stuff already meant to be watched" and stay one press away, and [CONTINUE] is
 * the only source under which a WATCHED title may appear (the picker is for
 * deciding, not re-deciding). A viewer who has ever toggled a source keeps their
 * choice - only a profile that never did gets this default (see
 * [PickerFilters.sources] and the ViewModel's loader).
 */
internal enum class PickerSource(val label: String, val defaultOn: Boolean) {
    LIBRARY("My Library", false),
    WATCHLIST("Watchlist", false),
    CONTINUE("Continue Watching", false),
    EVERYWHERE("Everywhere", true);

    companion object {
        /** What a fresh profile's picker opens with. */
        val defaults: Set<PickerSource> = entries.filter { it.defaultOn }.toSet()
    }
}

/**
 * The /discover genre ids for [mood], or null when it constrains nothing.
 *
 * `|` joins them because that is TMDB's OR separator: "Light" has to mean
 * comedy OR family OR romance, not films that are all three. The shared
 * cross-media genre table supplies the id for the media type being queried;
 * a genre with no TV counterpart is dropped honestly instead of falling back
 * to an invalid movie id.
 */
internal fun moodGenreIds(mood: PickerMood, isTv: Boolean): String? =
    genreIdsOf(mood.genres, isTv)

/** The same mapping for arbitrary names, so the ids are testable on their own. */
internal fun genreIdsOf(names: Collection<String>, isTv: Boolean): String? {
    if (names.isEmpty()) return null
    val ids = names.mapNotNull { name -> genreIdForName(name, isTv) }.distinct()
    return ids.takeIf { it.isNotEmpty() }?.joinToString("|")
}

/**
 * How a picked title reads in its corner (spec 2026-12-09).
 *
 * The APP's marker rule, not a picker rule: a movie takes the checkmark once it
 * is watched; a show takes the eye while it is started but unfinished and the
 * checkmark once it is finished. [NONE] draws nothing. The verdict comes from
 * the same badge pass Home and Browse read ([WatchedStatusRepository]), so the
 * picker cannot disagree with the rail the same title sits on.
 */
internal enum class PickerWatch {
    NONE,
    PARTIAL,
    COMPLETE
}

/**
 * The verdict for a key the badge pass answered (spec 2026-12-09).
 *
 * The checkmark wins when a title resolves to both, the way Home's marker pass
 * subtracts the eye from the finished set: a show whose last episode was just
 * watched still reports "partial" until the tracker's next refresh.
 */
internal fun watchOf(watched: Boolean, partially: Boolean): PickerWatch = when {
    watched -> PickerWatch.COMPLETE
    partially -> PickerWatch.PARTIAL
    else -> PickerWatch.NONE
}

/**
 * The key a watched verdict is reported under for a candidate's own parts.
 *
 * The repository keys its cache `type::id` with the type normalized to
 * `movie`/`series`, and it resolves BOTH id forms (IMDb `tt…` and `tmdb:<n>`) - 
 * so a catalog title watched under its IMDb id still matches, which is the same
 * normalization rule the Home markers use. Null means this id is not one the
 * badge caches know, and the candidate keeps whatever mark it already has.
 */
internal fun watchedMarkerKey(id: String, type: String): String? {
    val normalized = id.trim()
    if (!normalized.startsWith("tt") && !normalized.startsWith("tmdb:")) return null
    val mediaType = when (type.lowercase()) {
        "movie" -> "movie"
        "series", "show", "tv" -> "series"
        else -> type.lowercase()
    }
    return "$mediaType::$normalized"
}

/**
 * The mark to draw after the badge pass answered.
 *
 * [current] is the mark the candidate already carries, which is what a
 * Continue Watching row says when the trackers answer nothing about it: such a
 * row IS started (that is why it is in the history), so an empty answer must
 * not take its eye away - only upgrade it to a checkmark.
 */
internal fun resolveWatch(
    current: PickerWatch,
    complete: Set<String>,
    partial: Set<String>,
    key: String?
): PickerWatch {
    if (key == null) return current
    val resolved = watchOf(watched = key in complete, partially = key in partial)
    return if (resolved == PickerWatch.NONE) current else resolved
}

/**
 * One thing the picker may choose.
 *
 * [key] is the dismissal identity (the "not tonight" list) and is deliberately
 * wider than [id]: the same title arrives as `tmdb:6032` from the catalog and as
 * a bare catalogue id from the library, and a dismissal has to mean the title.
 * Keys are built by the callers that DO know the spellings (see `pickerKey`),
 * exactly as HiddenTitles' identity set is.
 *
 * [rating] and [popular] exist for one ordering rule (taste/rating first); a
 * missing value sorts last rather than as zero, because "unknown" is not "bad".
 */
internal data class PickerCandidate(
    val key: String,
    val id: String,
    val name: String,
    val type: String,
    val year: Int? = null,
    val posterUrl: String? = null,
    val runtimeMinutes: Int? = null,
    val genres: Set<String> = emptySet(),
    val keywords: Set<String> = emptySet(),
    val rating: Double? = null,
    val popular: Double? = null,
    /**
     * The corner marker, resolved by the badge pass (spec 2026-12-09). A
     * Continue Watching row starts as [PickerWatch.PARTIAL] because its history
     * says it is started; the pass may upgrade it to the checkmark.
     */
    val watch: PickerWatch = PickerWatch.NONE,
    val inLibrary: Boolean = false,
    val inWatchlist: Boolean = false,
    val inContinue: Boolean = false,
    val inCatalog: Boolean = false,
    /**
     * The runtime promise was applied by the READ that produced this row (a
     * /discover query with a runtime ceiling), not by a number this build has.
     * Only [PickerSource.EVERYWHERE] sets it, and only for the filters its own
     * query carried - see [PickerViewModel], which reloads when they change.
     */
    val runtimeVerified: Boolean = false,

    /** The mood was applied by the read that produced this row (a genre query). */
    val moodVerified: Boolean = false,

    /**
     * TMDB's `original_language` for a row the CATALOG read returned (spec
     * 2026-12-09, the foreign-title report). Null for every row the device
     * handed in and for a catalog row whose language TMDB did not send.
     *
     * Kept on the candidate rather than decided at the wire because the two
     * questions are different: the query asks TMDB for English titles, and this
     * says whether the row that came back is one (a page can carry a title the
     * query could not exclude, and the shuffle pool has to answer for rows that
     * are already loaded).
     */
    val originalLanguage: String? = null
) {

    /**
     * Already started: what the source rule calls watched.
     *
     * "Started" is the meaning here, not "finished" - [sourcesAllow] excludes
     * such a title unless the viewer asked for Continue Watching, and
     * [pickerOrder]'s background mood floats them. A CARD must not use it for
     * its checkmark: see [completeWatched].
     */
    val watched: Boolean
        get() = watch != PickerWatch.NONE

    /** Started and not finished: the eye badge. */
    val partiallyWatched: Boolean
        get() = watch == PickerWatch.PARTIAL

    /**
     * Finished: the checkmark badge, and only the checkmark (2026-12-13, F4).
     *
     * The grid and the shuffle overlay passed [watched] as the card's
     * `isWatched`, and `PosterCard` draws the checkmark BEFORE it considers the
     * eye - so a half-watched show always drew a checkmark and the eye was
     * unreachable in the picker. The field report is a shuffle pick of Lethal
     * Weapon, started and not finished, showing a checkmark.
     *
     * Named apart from [watched] rather than changed in place: the source rule
     * and the ordering want "started", and narrowing them would change which
     * titles the picker offers.
     */
    val completeWatched: Boolean
        get() = watch == PickerWatch.COMPLETE
}

/** The three chips, as one value. */
internal data class PickerFilters(
    val runtime: PickerRuntime = PickerRuntime.ANY,
    val mood: PickerMood = PickerMood.ANY,
    val sources: Set<PickerSource> = PickerSource.defaults
)

/** True when [candidate] has the genre or keyword [mood] is made of. */
internal fun moodMatches(
    mood: PickerMood,
    genres: Collection<String>,
    keywords: Collection<String>
): Boolean {
    // A mood with neither a genre nor a keyword cannot match anything; the
    // table above never creates one, and this keeps a future entry that does
    // from silently emptying the grid.
    if (mood.genres.isEmpty() && mood.keywords.isEmpty()) return false
    val genreNames = genres.mapTo(HashSet()) { it.trim().lowercase() }
    if (mood.genres.any { it in genreNames }) return true
    if (mood.keywords.isEmpty()) return false
    val keywordNames = keywords.mapTo(HashSet()) { it.trim().lowercase() }
    return mood.keywords.any { it in keywordNames }
}

/**
 * True when the runtime promise holds; see [PickerRuntime].
 *
 * [verified] is the catalog's case: a /discover query that carried the ceiling
 * has already answered the question for every row it returned, and those rows
 * carry no runtime field to re-check.
 */
internal fun runtimeAllows(
    runtime: PickerRuntime,
    minutes: Int?,
    verified: Boolean = false
): Boolean {
    val cap = runtime.capMinutes ?: return true
    if (verified) return true
    return minutes != null && minutes <= cap
}

/** True when [candidate] belongs to [source]. */
internal fun inSource(candidate: PickerCandidate, source: PickerSource): Boolean = when (source) {
    PickerSource.LIBRARY -> candidate.inLibrary
    PickerSource.WATCHLIST -> candidate.inWatchlist
    PickerSource.CONTINUE -> candidate.inContinue
    PickerSource.EVERYWHERE -> true
}

/**
 * The source rule, watched exclusion included.
 *
 * A watched title is picked only when [PickerSource.CONTINUE] is one of the
 * chosen sources: the picker decides what to start, and a title the viewer has
 * already finished is not a decision - except that "Continue Watching" is a
 * source whose rows ARE the started ones, so selecting it is the viewer asking
 * for exactly those.
 */
internal fun sourcesAllow(candidate: PickerCandidate, sources: Set<PickerSource>): Boolean {
    if (sources.isEmpty()) return false
    if (candidate.watched && PickerSource.CONTINUE !in sources) return false
    return sources.any { inSource(candidate, it) }
}

/** The one predicate every grid, shuffle and respin shares. */
internal fun pickerMatches(candidate: PickerCandidate, filters: PickerFilters): Boolean {
    if (!sourcesAllow(candidate, filters.sources)) return false
    if (!runtimeAllows(filters.runtime, candidate.runtimeMinutes, candidate.runtimeVerified)) {
        return false
    }
    return filters.mood == PickerMood.ANY ||
        candidate.moodVerified ||
        moodMatches(filters.mood, candidate.genres, candidate.keywords)
}

/**
 * Taste/rating order first, then popularity, then the name.
 *
 * [PickerMood.BACKGROUND] is the one mood that reorders before the rating: a
 * half-watched show is what "something on in the background" most often means,
 * so the started titles come first inside the same matches.
 */
internal fun pickerOrder(
    candidates: List<PickerCandidate>,
    mood: PickerMood = PickerMood.ANY
): List<PickerCandidate> {
    val comparators = mutableListOf<Comparator<PickerCandidate>>()
    if (mood.prefersStarted) {
        comparators += compareByDescending<PickerCandidate> { it.inContinue || it.watched }
    }
    comparators += compareByDescending<PickerCandidate> { it.rating ?: -1.0 }
    comparators += compareByDescending<PickerCandidate> { it.popular ?: -1.0 }
    comparators += compareBy { it.name.lowercase() }
    return candidates.sortedWith(comparators.reduce { a, b -> a.then(b) })
}

/**
 * What the viewer may be offered: the matches, minus what is hidden "tonight",
 * in order.
 *
 * [hiddenUntil] maps a dismissal key to the wall-clock millisecond it lapses at;
 * an entry that has lapsed is treated as absent (and pruned by the store), so
 * the list cannot drift into a permanent ban by accident.
 */
internal fun pickerOffer(
    candidates: List<PickerCandidate>,
    filters: PickerFilters,
    hiddenUntil: Map<String, Long> = emptyMap(),
    nowMs: Long = 0L,
    globallyHidden: Set<String> = emptySet()
): List<PickerCandidate> = pickerOrder(
    mergePickerCandidates(candidates).filter {
        pickerMatches(it, filters) &&
            !stillHidden(hiddenUntil[it.key], nowMs) &&
            !pickerGloballyHidden(it, globallyHidden)
    },
    filters.mood
)

/**
 * Merges rows from every source by stable key before they reach the grid or
 * the shuffle pool. The same title can arrive from Library, Watchlist,
 * Continue Watching and the catalog; one card must carry every source flag
 * it belongs to, not appear several times under one LazyGrid key.
 */
internal fun mergePickerCandidates(candidates: List<PickerCandidate>): List<PickerCandidate> {
    val merged = LinkedHashMap<String, PickerCandidate>()
    candidates.forEach { row ->
        val existing = merged[row.key]
        merged[row.key] = if (existing == null) row else mergePickerCandidate(existing, row)
    }
    return merged.values.toList()
}

private fun mergePickerCandidate(a: PickerCandidate, b: PickerCandidate): PickerCandidate =
    a.copy(
        id = a.id.takeIf { it.isNotBlank() } ?: b.id,
        name = a.name.takeIf { it.isNotBlank() } ?: b.name,
        type = a.type.takeIf { it.isNotBlank() } ?: b.type,
        year = a.year ?: b.year,
        posterUrl = a.posterUrl ?: b.posterUrl,
        runtimeMinutes = a.runtimeMinutes ?: b.runtimeMinutes,
        genres = a.genres + b.genres,
        keywords = a.keywords + b.keywords,
        rating = a.rating ?: b.rating,
        popular = a.popular ?: b.popular,
        watch = if (a.watch.ordinal >= b.watch.ordinal) a.watch else b.watch,
        inLibrary = a.inLibrary || b.inLibrary,
        inWatchlist = a.inWatchlist || b.inWatchlist,
        inContinue = a.inContinue || b.inContinue,
        inCatalog = a.inCatalog || b.inCatalog,
        runtimeVerified = a.runtimeVerified || b.runtimeVerified,
        moodVerified = a.moodVerified || b.moodVerified,
        originalLanguage = a.originalLanguage ?: b.originalLanguage
    )

/** True when the title was hidden in Settings (all surfaces). */
internal fun pickerGloballyHidden(
    candidate: PickerCandidate,
    hiddenKeys: Set<String>
): Boolean = hiddenKeys.isNotEmpty() && HiddenTitleKeys.hides(
    hidden = hiddenKeys,
    mediaType = candidate.type,
    title = candidate.name,
    year = candidate.year,
    candidate.id,
    candidate.key
)

/**
 * The original language the picker's catalog rows are kept to (spec 2026-12-09).
 *
 * The same value Settings' English-only browse switch sends
 * (`with_original_language`), so a picker grid and the browse rails behind it
 * cannot disagree about what "English" means.
 */
internal const val PICKER_ENGLISH_LANGUAGE = "en"

/**
 * True when the title's own original language is KNOWN and is not English.
 *
 * The rule is deliberately one-sided, and it is the app's existing one (see
 * `TmdbRepository.browseLanguage`'s callers): a title that is positively foreign
 * goes, and a title whose language TMDB did not send stays - "unknown" is not
 * "foreign", and the field report was about a grid full of foreign broadcasters'
 * slates, not about titles with no language field.
 *
 * A row the viewer already owns is never foreign by this rule, whatever its
 * language says: My Library, the Watchlist and Continue Watching are the
 * viewer's own titles, and a Spanish film they saved is theirs to be offered
 * (spec 2026-12-09, "local rows unchanged"). Only [PickerCandidate.inCatalog]
 * rows - the ones the picker went and fetched - are filtered.
 */
internal fun foreignOnly(candidate: PickerCandidate): Boolean =
    foreignOnly(candidate, PICKER_ENGLISH_LANGUAGE)

/**
 * The same rule against the active profile's browse language. Null means the
 * only-show switch is off (worldwide), so no catalog row is foreign.
 */
internal fun foreignOnly(candidate: PickerCandidate, language: String?): Boolean {
    if (!candidate.inCatalog) return false
    val wanted = language?.trim()?.lowercase()
    if (wanted.isNullOrEmpty()) return false
    val actual = candidate.originalLanguage?.trim()?.lowercase()
    if (actual.isNullOrEmpty()) return false
    return actual != wanted
}

/**
 * The shuffle's pool: everything the picker has loaded, from EVERY source.
 *
 * Kenny's 2026-12-09 note - "shuffle draws from everything (all sources), not
 * only chip selections" - fixes a real dead end: the shuffle used to draw from
 * the chip-filtered offer, so a viewer with "My Library" on could only ever be
 * handed one of their own saved titles, and a Respin walked the same handful.
 * The pool is therefore the whole loaded set, whatever chips are lit.
 *
 * What it still honours, because the pool is where a bad answer would come from:
 *
 *  - the language filter ([foreignOnly]) - unless [allowForeign], which is the
 *    one case the catalog read had to relax it to answer at all (an English-only
 *    read that found nothing);
 *  - "not tonight" ([stillHidden]);
 *  - the profile gates, which are not re-applied here because they are applied
 *    to the SOURCES when the rows land (see the ViewModel's `gateSources`) - a
 *    kids ceiling or a Hide Unreleased pass has already removed those titles, so
 *    the pool cannot hold one.
 *
 * The finished rule is the GRID's own rule, not a stricter copy: a finished
 * title is out while Continue Watching is off, and is allowed once Continue
 * Watching is one of the chips - exactly what [sourcesAllow] does for the grid.
 * The pool still draws from every loaded source rather than from the lit
 * source chips, which is the one deliberate difference; the pool is never
 * stricter than the grid, so a title the grid offers cannot be missing from
 * the shuffle.
 */
internal fun pickerShufflePool(
    candidates: List<PickerCandidate>,
    hiddenUntil: Map<String, Long> = emptyMap(),
    nowMs: Long = 0L,
    allowForeign: Boolean = false,
    language: String? = PICKER_ENGLISH_LANGUAGE,
    filters: PickerFilters? = null,
    globallyHidden: Set<String> = emptySet()
): List<PickerCandidate> {
    val continueWatchingOn = filters?.sources?.contains(PickerSource.CONTINUE) == true
    return pickerOrder(
        mergePickerCandidates(candidates).filter { candidate ->
            !(candidate.completeWatched && !continueWatchingOn) &&
                !stillHidden(hiddenUntil[candidate.key], nowMs) &&
                !pickerGloballyHidden(candidate, globallyHidden) &&
                (allowForeign || !foreignOnly(candidate, language)) &&
                (filters == null || (
                    runtimeAllows(
                        filters.runtime,
                        candidate.runtimeMinutes,
                        candidate.runtimeVerified
                    ) &&
                        (filters.mood == PickerMood.ANY ||
                            candidate.moodVerified ||
                            moodMatches(filters.mood, candidate.genres, candidate.keywords))
                    ))
        },
        filters?.mood ?: PickerMood.ANY
    )
}

/** What one shuffle press saw, so an empty pool can be diagnosed from a paste. */
internal data class PickerPoolDiagnostics(
    val local: Int,
    val continueWatching: Int,
    val catalog: Int,
    val pool: Int,
    val filters: PickerFilters
)

internal fun pickerPoolDiagnostics(
    local: List<PickerCandidate>,
    continueWatching: List<PickerCandidate>,
    catalog: List<PickerCandidate>,
    pool: List<PickerCandidate>,
    filters: PickerFilters
): PickerPoolDiagnostics = PickerPoolDiagnostics(
    local = local.size,
    continueWatching = continueWatching.size,
    catalog = catalog.size,
    pool = pool.size,
    filters = filters
)

/** The honesty state of the Everywhere catalog leg. */
internal enum class PickerCatalogLeg { OFF, LOADING, LOADED, EMPTY, FAILED }

/**
 * Never reports a healthy catalog when Everywhere is on and zero rows landed:
 * a zero-row successful response is [PickerCatalogLeg.EMPTY], and no successful
 * page at all is [PickerCatalogLeg.FAILED].
 */
internal fun pickerCatalogLegState(
    everywhereOn: Boolean,
    loading: Boolean,
    failed: Boolean,
    catalogRows: Int
): PickerCatalogLeg = when {
    !everywhereOn -> PickerCatalogLeg.OFF
    failed -> PickerCatalogLeg.FAILED
    loading -> PickerCatalogLeg.LOADING
    catalogRows > 0 -> PickerCatalogLeg.LOADED
    else -> PickerCatalogLeg.EMPTY
}

/**
 * Which chip to loosen when nothing matches.
 *
 * The spec's empty state names the filter to loosen rather than drawing a blank
 * grid ("Nothing under 60 in Tense — try Under 90"), so the sentence is derived
 * from the same values the chips show and can never name a chip that is not on
 * screen.
 */
/**
 * Why a tile is in the current offer: the active chip(s) and source that
 * matched it, short enough to paint under the poster captions. Null when no
 * chip or source narrows the offer.
 */
internal fun pickerReason(candidate: PickerCandidate, filters: PickerFilters): String? {
    val parts = buildList {
        if (filters.runtime != PickerRuntime.ANY) add(filters.runtime.label)
        if (filters.mood != PickerMood.ANY) add(filters.mood.label)
        when {
            candidate.inContinue && PickerSource.CONTINUE in filters.sources -> add(PickerSource.CONTINUE.label)
            candidate.inLibrary && PickerSource.LIBRARY in filters.sources -> add(PickerSource.LIBRARY.label)
            candidate.inWatchlist && PickerSource.WATCHLIST in filters.sources -> add(PickerSource.WATCHLIST.label)
            candidate.inCatalog && PickerSource.EVERYWHERE in filters.sources -> add(PickerSource.EVERYWHERE.label)
        }
    }
    return parts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

internal fun pickerEmptyHint(filters: PickerFilters): String = when {
    filters.runtime != PickerRuntime.ANY && filters.mood != PickerMood.ANY ->
        "Nothing ${filters.runtime.label.lowercase()} in ${filters.mood.label} — " +
            "try ${filters.runtime.looser.label}"

    filters.runtime != PickerRuntime.ANY ->
        "Nothing ${filters.runtime.label.lowercase()} — try ${filters.runtime.looser.label}"

    filters.mood != PickerMood.ANY ->
        "Nothing in ${filters.mood.label} — try Any mood"

    filters.sources != PickerSource.defaults ->
        "Nothing in ${filters.sources.joinToString(", ") { it.label }} — try Everywhere"

    // Everywhere is the default source now (spec 2026-12-08), so an empty grid
    // with no chips set means the catalog had nothing to offer - not that a
    // library is empty. Both ways out are named.
    else ->
        "Nothing to pick from yet — try a local source, or add a few titles to " +
            "My Library or your watchlist"
}

/**
 * How deep the Everywhere read goes (spec 2026-12-08).
 *
 * One /discover page is twenty rows per namespace, so the first open of the
 * picker offered at most forty candidates and a Respin had nowhere to go but the
 * same few titles. Pages are read until the feed runs out or [TARGET] is reached,
 * and each one is published as it lands, so the grid grows instead of waiting.
 *
 * [pageSize] is judged on the FULL page rather than on what survived dedupe: a
 * page that came back short is the catalog saying there is nothing after it, and
 * that is the only honest stop signal - a page whose rows were all repeats is a
 * feed that shifted under the read, which is a reason to ask for the next one.
 */
internal object PickerCatalogRules {

    /** A full TMDB discover page: twenty rows. */
    const val PAGE_SIZE = 20

    /** The catalog's vote floor, so a one-vote title cannot lead. */
    const val VOTE_COUNT_FLOOR = 50

    /**
     * Rating floor for the popularity-weighted catalog ranking, on TMDB's
     * 0..10 `vote_average` scale. 5 is a whole point (5.0/10), the same floor
     * the Catalog Builder's options use (0, 5, 6, 7, 8) - 55 was a 5.5/10 value
     * sent on a scale whose API field tops out at 10, so nothing ever matched.
     */
    const val VOTE_AVERAGE_FLOOR = 5

    /** True when a discover row's own rating clears the floor. */
    fun ratingFloorAllows(rating: Double?): Boolean =
        rating != null && rating >= VOTE_AVERAGE_FLOOR

    /** The hard stop, so a huge catalog cannot keep the picker reading forever. */
    const val MAX_PAGES = 5

    /**
     * How deep the English-only read may go before its filter is relaxed (spec
     * 2026-12-09).
     *
     * The order is the point: a read that kept nothing WIDENS first and only
     * relaxes the language after that. Dropping `with_original_language=en` on
     * the first empty page would answer a viewer's English-only catalog with the
     * worldwide one - exactly the foreign grid the report was about - while five
     * more pages of the English catalog were still there to read. Wider than
     * [MAX_PAGES] because a page can be full and still contribute nothing once
     * its rows are filtered, so page count alone stops being a reason to give up.
     */
    const val MAX_PAGES_ENGLISH = 10

    /**
     * True while an English-only read that has kept nothing may ask for another
     * page instead of relaxing the filter.
     */
    fun widenAllowed(pagesRead: Int): Boolean =
        pagesRead >= 0 && pagesRead < MAX_PAGES_ENGLISH

    /** Where the read stops even when every page came back full. */
    const val TARGET = 100

    /**
     * Appends what [rows] adds to [loaded], dropping the ids already offered.
     *
     * One grid, one key per card: the two namespaces can return the same title
     * and a later page can repeat an earlier one, and a repeat is a duplicate
     * LazyGrid key rather than a second card. Returns how many rows were added.
     */
    fun append(loaded: MutableList<PickerCandidate>, rows: List<PickerCandidate>): Int {
        val known = loaded.mapTo(HashSet()) { it.key }
        var added = 0
        rows.forEach { row ->
            if (known.add(row.key)) {
                loaded += row
                added++
            }
        }
        return added
    }

    /** True when another page is worth asking for. */
    fun more(pageSize: Int, loaded: Int, pagesRead: Int): Boolean =
        pageSize >= PAGE_SIZE && pagesRead < MAX_PAGES && loaded < TARGET
}

/**
 * The identity a dismissal is kept under.
 *
 * Deliberately the TMDB id when there is one and the IMDb id otherwise: the
 * same film arrives as `tmdb:603` from the catalog, a bare `603` from the
 * library and a `tt0133093` from an add-on, and "not tonight" has to mean the
 * title rather than the spelling. A row with neither falls back to type+name,
 * which is still stable for the week the dismissal lives.
 */
internal fun pickerKey(
    type: String,
    imdbId: String? = null,
    tmdbId: Int? = null,
    name: String = ""
): String {
    val kind = if (type.equals("series", true) || type.equals("tv", true)) "series" else "movie"
    return when {
        tmdbId != null -> "$kind:tmdb:$tmdbId"
        !imdbId.isNullOrBlank() -> "$kind:$imdbId"
        else -> "$kind:${name.trim().lowercase()}"
    }
}

/** How long "Not tonight" hides a title: the spec's seven days, in millis. */
internal const val NOT_TONIGHT_MS = 7L * 24L * 60L * 60L * 1000L

/** True while a dismissal has not lapsed; null (never dismissed) is false. */
internal fun stillHidden(untilMs: Long?, nowMs: Long): Boolean =
    untilMs != null && untilMs > nowMs

/**
 * The shuffle's own index choice.
 *
 * [exclude] is the title just rejected: a Respin must land on a DIFFERENT match
 * (with one match it has nowhere else to go, so it lands there and the dialogue
 * says so). [draw] takes a bound and returns 0 until it - injected so the rule
 * is testable without a random source.
 */
internal fun shuffleIndex(size: Int, exclude: Int = -1, draw: (Int) -> Int): Int {
    if (size <= 0) return -1
    val choices = (0 until size).filter { it != exclude }
    if (choices.isEmpty()) return -1
    return choices[draw(choices.size).coerceIn(0, choices.size - 1)]
}

/**
 * Which chip in the next row a vertical press lands on (focus spec 2026-12-09).
 *
 * The field report was that Down skipped the mood row and the source row: a
 * chip row had no declared edges, so a vertical press was answered by
 * directional search over the whole screen, and the search found the grid
 * instead of the row directly below. The screen now names every edge, and this
 * is the arithmetic behind "the nearest chip": the rows are left-aligned and
 * their chips are the same size, so the same relative position is the nearest
 * one. The answer is clamped, so a seven-chip row landing on a four-chip row
 * always names a chip - never nothing.
 */
internal fun nearestChipIndex(from: Int, fromCount: Int, toCount: Int): Int {
    if (toCount <= 0) return -1
    if (fromCount <= 0) return 0
    val centre = (from.coerceIn(0, fromCount - 1) + 0.5) / fromCount
    return (centre * toCount).toInt().coerceIn(0, toCount - 1)
}

/**
 * Which card takes the focus when the focused title leaves the offer.
 *
 * [removedAt] is where the title sat in the list the viewer was looking at. The
 * answer is the card in that same place, or the last one when the list got
 * shorter: the nearest remaining card, never "nowhere" (focus spec 2026-12-09,
 * point 7). -1 means the offer is empty and there is no card to name.
 */
internal fun nearestCardIndex(removedAt: Int, remaining: Int): Int =
    if (remaining <= 0) -1 else removedAt.coerceIn(0, remaining - 1)
