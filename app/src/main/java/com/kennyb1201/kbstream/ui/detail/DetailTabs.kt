package com.kennyb1201.kbstream.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.ProfileManager

/**
 * The detail page's tabs, in the order the strip paints them.
 *
 * The page paints exactly the same items it always did; a tab is only the
 * NAME of the group they live in. That is what makes the page navigable: the
 * vertical chain used to be eleven rows long (see [DetailRow]), so DOWN from
 * the genre chips had to walk past rows that were still loading to reach the
 * episodes, and a press that could not land spent its time in geometric search.
 * With the sections behind tabs the chain is HEADER -> GENRE -> KEYWORDS ->
 * TABS -> the Details tab's own rows on Details, and HEADER -> TABS -> the
 * selected tab's own rows on every other tab: the genre and keyword pills live
 * on Details only (spec 2026-12-20). In the Details tab the overview's toggle
 * is the first row under the strip, when its text overflows the four collapsed
 * lines.
 *
 * [DETAILS] is first because it describes the title and is the default tab on
 * every page. A series with watch history flips to [EPISODES] once the history
 * answer lands; with no history - or none known yet - it opens on Details.
 */
internal enum class DetailTab(val labelRes: Int, val label: String) {
    DETAILS(R.string.detail_tab_details, "Details"),
    EPISODES(R.string.detail_tab_episodes, "Episodes"),
    RATINGS(R.string.detail_tab_ratings, "Ratings"),
    CAST(R.string.detail_tab_cast, "Cast"),
    MORE_LIKE_THIS(R.string.detail_tab_more_like_this, "More Like This"),
    REVIEWS(R.string.detail_tab_reviews, "Reviews"),
    MEDIA(R.string.detail_tab_media, "Media")
}

/**
 * What a Detail page knows about a title's watch history (spec 2026-11-27).
 *
 * The tab a series opens on depends on it, and the three states exist because
 * "not read yet" and "nothing watched" are NOT the same answer: a tracker that
 * has not answered, or a local read still in flight, must not open a show the
 * viewer is part-way through on Details. UNKNOWN leaves the title-only default
 * where it is; NONE and SOME are decisions.
 */
internal enum class DetailHistoryPresence {
    UNKNOWN,
    NONE,
    SOME
}

/**
 * The presence a Detail page decides its default tab from (spec 2026-11-27).
 *
 * [hasHistory] is any source naming history: a local row, an in-progress row, a
 * completed episode, a resume point or a tracker's watched set. One real mark is
 * enough - the answer cannot become "no history" later - so SOME does not wait
 * for anything.
 *
 * NONE is the answer that has to be earned: it needs the local read to have
 * finished AND every configured tracker leg to have answered for this show. A
 * tracker that has not answered is UNKNOWN, not empty, because treating it as
 * empty would open a show the viewer watches elsewhere on Details.
 *
 * ## The persisted answer (2026-12-02, field report)
 *
 * A leg that cannot answer at all - Simkl parked on a spent daily quota, a
 * revoked token, no network - left every title UNKNOWN, so the page never
 * moved off its first-frame Episodes default: "shows with no watch history
 * still open on Episodes". The poster had no eye on those same titles, so the
 * page and the poster disagreed about the same show.
 *
 * [cachedHistory] is the persisted show-level answer the eye already reads
 * (`watched_status_cache`, filled by every tracker read and kept across parks
 * and restarts): `true` when it marks the title watched or partially watched,
 * `false` when it holds a row that marks neither, `null` when this profile has
 * never statused the title. A typed row is durable evidence either way, and a
 * live leg still overrides it the moment it answers ([hasHistory]).
 */
internal fun detailHistoryPresence(
    hasHistory: Boolean,
    localRead: Boolean,
    trackersComplete: Boolean,
    cachedHistory: Boolean? = null
): DetailHistoryPresence =
    when {
        // Any live/local mark is history at once - and a live mark always wins
        // over a stale cached row that said none.
        hasHistory -> DetailHistoryPresence.SOME
        // Once the local read and every presence-settled tracker leg have
        // answered, the live answer is complete: a stale cached "watched" row
        // is demoted below it instead of latching Episodes forever.
        localRead && trackersComplete -> DetailHistoryPresence.NONE
        // While a leg is still out, the persisted show-level row answers in
        // its place; a leg failure settles the presence markers without
        // stamping watched-keys completeness, so NONE can still be earned.
        cachedHistory == true -> DetailHistoryPresence.SOME
        localRead && cachedHistory == false -> DetailHistoryPresence.NONE
        else -> DetailHistoryPresence.UNKNOWN
    }

/**
 * Which tabs this page shows.
 *
 * Every field is the presence of the ROWS inside that tab (see
 * [DetailRowPresence]), so \"the tab exists\" and \"the tab has content\" are the
 * same answer: a series with no seasons has no Episodes tab, a title with no
 * reviews has no Reviews tab, and there is no empty tab to press into.
 *
 * [DetailTab.DETAILS] has no field because it cannot be absent: the facts, the
 * ratings and the title's own rows are its content, and a title with no
 * keywords and no networks still has those. The overview lives inside the
 * Details tab; it is a row of that tab, not a separate tab.
 */
internal data class DetailTabPresence(
    val hasEpisodesTab: Boolean,
    val hasCastTab: Boolean,
    val hasMoreLikeThisTab: Boolean,
    val hasReviewsTab: Boolean,
    val hasMediaTab: Boolean,
    val hasRatingsTab: Boolean = false
) {
    companion object {
        fun of(rows: DetailRowPresence): DetailTabPresence = DetailTabPresence(
            // The same expression the episode section renders behind
            // (`normalizedType == "series" && seasons.isNotEmpty()` is folded
            // into hasEpisodesRow where the presence is built).
            hasEpisodesTab = rows.hasEpisodesRow,
            hasRatingsTab = rows.hasEpisodesRow,
            hasCastTab = rows.hasPeopleRow,
            // Collection and recommendations are one tab: a collection WITHOUT
            // recommendations still has a rail there, and vice versa.
            hasMoreLikeThisTab = rows.hasCollectionRow || rows.hasMoreLikeThisRow,
            hasReviewsTab = rows.hasReviewsRow,
            hasMediaTab = rows.hasMediaRow
        )
    }
}

/**
 * The tab-level rules: which tabs are on the strip, which one a page opens on,
 * what LEFT/RIGHT does, and which [DetailRow]s belong to the selected tab.
 *
 * Pure and separate from the screen, in the same style as [DetailFocusChain],
 * because what uses it is a key handler and a composable, and no unit test can
 * press a key. The screen reads it; this file decides.
 */
internal object DetailTabChain {

    /** Whether [tab] is on this page at all. */
    fun exists(tab: DetailTab, presence: DetailTabPresence): Boolean = when (tab) {
        // The page's own description of the title: always there.
        DetailTab.DETAILS -> true
        DetailTab.EPISODES -> presence.hasEpisodesTab
        DetailTab.RATINGS -> presence.hasRatingsTab
        DetailTab.CAST -> presence.hasCastTab
        DetailTab.MORE_LIKE_THIS -> presence.hasMoreLikeThisTab
        DetailTab.REVIEWS -> presence.hasReviewsTab
        DetailTab.MEDIA -> presence.hasMediaTab
    }

    /** The tabs on this page, in strip order (the content-presence rule). */
    fun tabs(presence: DetailTabPresence, kidsProfile: Boolean = false): List<DetailTab> =
        DetailTab.entries.filter {
            exists(it, presence) && !(kidsProfile && it == DetailTab.REVIEWS)
        }

    /**
     * The tabs the strip PAINTS, decided from the title alone (spec
     * 2026-11-21, rule 3: the strip is stable from first frame).
     *
     * [tabs] answers what the loaded payload happens to contain, and that was
     * the trap: every section lands at a different moment, so the strip grew a
     * pill per arrival, recomposed, reset the focused pill's node and parked
     * focus at the top of the page. Eight identical `HEADER -> GENRE -> TABS`
     * cycles in one paste were eight Down presses restarting on a strip that had
     * been rebuilt under them.
     *
     * So the strip no longer asks the payload. A series is the one shape whose
     * tab set differs from every other title - it has Episodes - and the route
     * already says whether this is a series (`type` is what chose the screen),
     * so the answer is known before the first frame. Everything else can have
     * cast, recommendations, reviews and media, so those pills are painted from
     * the start and each shows its own loading or empty state until (or unless)
     * its content lands. A pill that never disappears cannot lose the focus.
     *
     * This is deliberately NOT [tabs]: presence is still the right question for
     * which ROW a press may land on ([firstRow]), because landing on a rail that
     * has not composed is still a miss. It is the wrong question for which pills
     * exist, because the pill is the stable surface the viewer holds while the
     * rows below it arrive.
     */
    fun stableTabs(isSeries: Boolean, kidsProfile: Boolean = false): List<DetailTab> =
        DetailTab.entries.filter { tab ->
            ((tab != DetailTab.EPISODES && tab != DetailTab.RATINGS) || isSeries) &&
                !(kidsProfile && tab == DetailTab.REVIEWS)
        }

    /**
     * The tab a page paints on the first frame, before any payload or watch
     * history has arrived (Batch A, 2026-12-30).
     *
     * Details is the first frame for every title, series included. A series
     * with history flips to Episodes once that answer lands; a series with no
     * history - or a tracker that never answers - stays on Details the whole
     * visit instead of showing an episode list for an unstarted show.
     */
    fun stableDefaultTab(isSeries: Boolean): DetailTab = DetailTab.DETAILS

    /**
     * The tab a page opens on once the title's watch history is KNOWN (spec
     * 2026-11-27).
     *
     * A series the viewer has not started opens on Details: the episode list is
     * for a show they are watching, and a title with no history has nothing in
     * it they have seen. A series with any history - a local row, a watched
     * episode on a tracker, or a resume point - opens on Episodes, which is
     * where they left off. Everything else keeps its title-only default.
     *
     * This is not the first-frame default: it needs the watched state read, so
     * the screen applies it once, before the viewer has touched the strip, and
     * keeps [stableDefaultTab] as the answer until then. A movie is Details in
     * both, which is why the [isSeries] guard is what makes the rule safe to
     * apply late.
     */
    fun historyDefaultTab(isSeries: Boolean, hasHistory: Boolean): DetailTab =
        if (isSeries && hasHistory) DetailTab.EPISODES else DetailTab.DETAILS

    /**
     * The tab the page opens on: Details, always (Batch A, 2026-12-30).
     *
     * Kept as a pure rule over the row presence so no page can name a tab the
     * strip does not paint; the history answer is what moves a series to
     * Episodes after the first frame.
     */
    fun defaultTab(isSeries: Boolean, presence: DetailTabPresence): DetailTab =
        DetailTab.DETAILS

    /**
     * The tab the page paints on entry (Batch A).
     *
     * A fresh open is Details first frame, with the history correction below
     * deciding whether a series moves to Episodes. An explicit episode request
     * (CW initialTarget, billboard autoPlay) opens Episodes directly, and a
     * return from the player or a drill-down honours the tab last shown for
     * the title - but only on a return, never on a fresh open.
     */
    fun entryTab(
        isSeries: Boolean,
        explicitEpisodeIntent: Boolean = false,
        entryKind: DetailTabEntryKind = DetailTabEntryKind.FRESH,
        rememberedTab: DetailTab? = null
    ): DetailTab =
        when {
            !isSeries -> DetailTab.DETAILS
            explicitEpisodeIntent -> DetailTab.EPISODES
            entryKind == DetailTabEntryKind.RETURN && rememberedTab != null -> rememberedTab
            else -> stableDefaultTab(isSeries)
        }

    /**
     * The one history correction a Detail page may apply after first frame.
     *
     * Null means leave the tab where it is: a movie has no history rule, an
     * explicit episode intent or a remembered return tab is never overridden,
     * any viewer interaction fences late moves (so focused content is never
     * disposed under the viewer), and UNKNOWN is not an answer. Otherwise the
     * rule answers Details for NONE and Episodes for SOME; because the live
     * complete answer can demote a stale cached SOME, the correction may run
     * again before the fence is raised.
     */
    fun historyCorrection(
        isSeries: Boolean,
        presence: DetailHistoryPresence,
        entryKind: DetailTabEntryKind,
        rememberedTab: DetailTab?,
        explicitEpisodeIntent: Boolean,
        fenced: Boolean
    ): DetailTab? {
        if (!isSeries) return null
        if (explicitEpisodeIntent) return null
        if (entryKind == DetailTabEntryKind.RETURN && rememberedTab != null) return null
        if (fenced) return null
        if (presence == DetailHistoryPresence.UNKNOWN) return null
        return historyDefaultTab(isSeries, hasHistory = presence == DetailHistoryPresence.SOME)
    }

    /**
     * The tab [delta] steps from [from] along the strip, clamped at both ends.
     *
     * Clamped rather than wrapped: LEFT on the first tab and RIGHT on the last
     * are the ends of a list the viewer can see, and jumping from Media back to
     * Details would be a move the strip's own geometry contradicts.
     */
    fun step(from: DetailTab, delta: Int, presence: DetailTabPresence): DetailTab =
        step(from, delta, tabs(presence))

    /**
     * [step] along the strip the page actually paints ([stableTabs]).
     *
     * The screen reads this overload, so LEFT/RIGHT walk the KEYED pills that
     * are on screen - never a presence list that could name a different set for
     * a frame while a section lands.
     */
    fun step(from: DetailTab, delta: Int, visible: List<DetailTab>): DetailTab {
        if (visible.isEmpty()) return DetailTab.DETAILS
        val index = visible.indexOf(from).let { if (it < 0) 0 else it }
        return visible[(index + delta).coerceIn(0, visible.size - 1)]
    }

    /**
     * What a tab with no content says (spec 2026-11-21, rule 3).
     *
     * A stable strip means a tab can be opened before its section has arrived - 
     * and, for a title that genuinely has none, opened when it never will. The
     * pill itself never changes; the tab says which of the two this is. The
     * wording is deliberately the title's, never an internal id.
     *
     * Details has no message: its facts and ratings are leaf surfaces, and an
     * empty Details tab is the case the content sink exists for (acceptance 6).
     */
    fun placeholderRes(tab: DetailTab, loading: Boolean): Int? {
        val res = when (tab) {
            DetailTab.DETAILS -> return null
            DetailTab.EPISODES -> if (loading) {
                R.string.detail_placeholder_episodes_loading
            } else {
                R.string.detail_placeholder_episodes_empty
            }
            DetailTab.RATINGS -> if (loading) {
                R.string.detail_placeholder_ratings_loading
            } else {
                R.string.detail_placeholder_ratings_empty
            }
            DetailTab.CAST -> if (loading) {
                R.string.detail_placeholder_cast_loading
            } else {
                R.string.detail_placeholder_cast_empty
            }
            DetailTab.MORE_LIKE_THIS -> if (loading) {
                R.string.detail_placeholder_more_loading
            } else {
                R.string.detail_placeholder_more_empty
            }
            DetailTab.REVIEWS -> if (loading) {
                R.string.detail_placeholder_reviews_loading
            } else {
                R.string.detail_placeholder_reviews_empty
            }
            DetailTab.MEDIA -> if (loading) {
                R.string.detail_placeholder_media_loading
            } else {
                R.string.detail_placeholder_media_empty
            }
        }
        return res
    }

    @Composable
    fun placeholder(tab: DetailTab, loading: Boolean): String? =
        placeholderRes(tab, loading)?.let { stringResource(it) }

    /**
     * The rows of [tab], in the shape the existing vertical chain reads.
     *
     * Everything outside the tab is answered `false`, which is what keeps a
     * press inside a tab from walking into a row that is painted in another
     * one: the chain steps over absent rows, so the first row of a tab is its
     * own top and its last row its own bottom. The genre and keyword chips live
     * on Details only (spec 2026-12-20): they are painted in the fixed header
     * above the strip on that tab, so every other tab clears both flags after
     * its arm runs. The post-scope covers the hand-written EPISODES and
     * MORE_LIKE_THIS arms as well as the `only()` arms: every non-Details chain
     * goes HEADER -> TABS -> that tab's rows.
     */
    fun rowPresence(tab: DetailTab, rows: DetailRowPresence): DetailRowPresence {
        val scoped = when (tab) {
            DetailTab.EPISODES -> rows.copy(
                hasOverviewRow = false,
                hasRatingsGridRow = false,
                hasPeopleRow = false,
                hasNetworkRow = false,
                hasProductionRow = false,
                hasReviewsRow = false,
                hasCollectionRow = false,
                hasMoreLikeThisRow = false,
                hasMediaRow = false
            )
            DetailTab.RATINGS -> DetailTabPresenceScope.only(rows, DetailRow.RATINGS_GRID)
            DetailTab.DETAILS -> DetailTabPresenceScope.copyWithoutListSections(rows)
            DetailTab.CAST -> DetailTabPresenceScope.only(rows, DetailRow.PEOPLE)
            DetailTab.MORE_LIKE_THIS -> rows.copy(
                hasOverviewRow = false,
                hasEpisodesRow = false,
                hasEpisodeOrderRow = false,
                hasEpisodeCardsRow = false,
                hasRatingsGridRow = false,
                hasPeopleRow = false,
                hasNetworkRow = false,
                hasProductionRow = false,
                hasReviewsRow = false,
                hasMediaRow = false
            )
            DetailTab.REVIEWS -> DetailTabPresenceScope.only(rows, DetailRow.REVIEWS)
            DetailTab.MEDIA -> DetailTabPresenceScope.only(rows, DetailRow.MEDIA)
        }
        return if (tab == DetailTab.DETAILS) {
            scoped
        } else {
            scoped.copy(hasGenreRow = false, hasKeywordsRow = false)
        }
    }

    /**
     * The first row the chain should land on when the viewer presses DOWN out
     * of the strip into [tab]: the row directly under the strip in that tab.
     *
     * Read from the chain, not written down here, so the answer cannot drift
     * from the order the rows are painted in. In the Details tab that is the
     * overview toggle when it is available, then the network/production rails
     * (header genre and keyword rows are above the strip, so they never count).
     * Null only for a tab whose content is entirely leaf surfaces (the Details
     * tab of a title with no overview toggle, networks or production companies);
     * the screen then falls back to the geometric search, which is what reaches
     * the fact and rating cards.
     */
    fun firstRow(tab: DetailTab, rows: DetailRowPresence): DetailRow? =
        DetailFocusChain.nextRow(
            DetailRow.TABS,
            DetailFocusDirection.DOWN,
            rowPresence(tab, rows)
        )
}

/**
 * The small arithmetic [DetailTabChain.rowPresence] needs, kept together so
 * the table above reads as a table.
 */
private object DetailTabPresenceScope {

    /**
     * Every list row absent, the genre and keyword chips left as passed in:
     * they are painted in the fixed header above the strip on Details only, so
     * [DetailTabChain.rowPresence] clears both on every non-Details tab after
     * the tab's arm runs (spec 2026-12-20). The overview is CONTENT now, so its
     * presence is added back only by the Details tab.
     */
    private fun bare(rows: DetailRowPresence): DetailRowPresence = rows.copy(
        hasOverviewRow = false,
        hasEpisodesRow = false,
        hasEpisodeOrderRow = false,
        hasEpisodeCardsRow = false,
        hasRatingsGridRow = false,
        hasPeopleRow = false,
        hasNetworkRow = false,
        hasProductionRow = false,
        hasReviewsRow = false,
        hasCollectionRow = false,
        hasMoreLikeThisRow = false,
        hasMediaRow = false
    )

    /**
     * Only [row] survives; [DetailTabChain.rowPresence] post-scopes the header
     * chips away on every non-Details tab.
     */
    fun only(rows: DetailRowPresence, row: DetailRow): DetailRowPresence = when (row) {
        DetailRow.HEADER, DetailRow.GENRE, DetailRow.KEYWORDS, DetailRow.OVERVIEW,
        DetailRow.TABS -> bare(rows)
        DetailRow.EPISODES -> bare(rows).copy(hasEpisodesRow = rows.hasEpisodesRow)
        DetailRow.EPISODE_ORDER ->
            bare(rows).copy(hasEpisodeOrderRow = rows.hasEpisodeOrderRow)
        DetailRow.EPISODE_CARDS ->
            bare(rows).copy(hasEpisodeCardsRow = rows.hasEpisodeCardsRow)
        DetailRow.RATINGS_GRID ->
            bare(rows).copy(hasRatingsGridRow = rows.hasRatingsGridRow)
        DetailRow.PEOPLE -> bare(rows).copy(hasPeopleRow = rows.hasPeopleRow)
        DetailRow.NETWORK -> bare(rows).copy(hasNetworkRow = rows.hasNetworkRow)
        DetailRow.PRODUCTION -> bare(rows).copy(hasProductionRow = rows.hasProductionRow)
        DetailRow.COLLECTION -> bare(rows).copy(hasCollectionRow = rows.hasCollectionRow)
        DetailRow.MORE_LIKE_THIS ->
            bare(rows).copy(hasMoreLikeThisRow = rows.hasMoreLikeThisRow)
        DetailRow.REVIEWS -> bare(rows).copy(hasReviewsRow = rows.hasReviewsRow)
        DetailRow.MEDIA -> bare(rows).copy(hasMediaRow = rows.hasMediaRow)
    }

    /** The Details tab: its overview, chips and fact rows, nothing from rails. */
    fun copyWithoutListSections(rows: DetailRowPresence): DetailRowPresence = bare(rows).copy(
        hasOverviewRow = rows.hasOverviewRow,
        hasNetworkRow = rows.hasNetworkRow,
        hasProductionRow = rows.hasProductionRow
    )
}

/**
 * How a Detail page was entered (Batch A, 2026-12-30).
 *
 * A FRESH open (a poster, a search result, a deep link) ignores the remembered
 * tab and starts on Details, then lets history move a watched series to
 * Episodes. A RETURN (from the player or a drill-down off this page) honours
 * the tab the viewer was last on, so an episode-focused return is not pulled
 * back to Details by a no-history answer.
 */
internal enum class DetailTabEntryKind { FRESH, RETURN }

/**
 * The tab a viewer last had open on a title, held outside the composition.
 *
 * The page composes between the player and the drill-downs it opens, so a tab
 * held in `remember` would read as Episodes/Details again on the way back - the
 * spec asks for the tab AND the position inside it to survive the trip. Same
 * shape and lifetime rules as [DetailReturnFocus], for the same reason: one
 * record per title, aged out so a session-old record cannot answer for a fresh
 * open, capped so a pathological session cannot grow without bound.
 *
 * A return marker is set on the way OUT to the player or a drill-down and read
 * once on the way back (Batch A): a remembered tab on a fresh open is not a
 * return and must not override the NONE-history default.
 */
/**
 * B2: every remembered detail key carries the active profile identity. Screen
 * keys already include it; callers that pass a raw "type:id" key (for example
 * MainActivity's return marker) get the same profile prefix so one profile can
 * never inherit another's tab, scroll or draft.
 */
internal fun profileScopedDetailKey(detailKey: String): String {
    val profile = ProfileManager.activeProfile.value?.id
        ?.takeIf { it.isNotBlank() } ?: "default"
    val prefix = "$profile|"
    return if (detailKey.startsWith(prefix)) detailKey else "$prefix$detailKey"
}

internal object DetailTabMemory {

    private class Recorded(val tab: DetailTab, val recordedAtMs: Long)

    private val pending = LinkedHashMap<String, Recorded>()

    private val returns = LinkedHashMap<String, Long>()

    private const val VALID_FOR_MS = 30 * 60 * 1000L

    private const val MAX_PENDING = 16

    /** The tab last shown for [detailKey], if the record is still fresh. */
    @Synchronized
    fun read(detailKey: String): DetailTab? {
        prune(System.currentTimeMillis())
        return pending[profileScopedDetailKey(detailKey)]?.tab
    }

    /** Records [tab] as the tab [detailKey] should reopen on. */
    @Synchronized
    fun record(detailKey: String, tab: DetailTab) {
        val key = profileScopedDetailKey(detailKey)
        val now = System.currentTimeMillis()
        prune(now)
        pending.remove(key)
        pending[key] = Recorded(tab, now)
        while (pending.size > MAX_PENDING) {
            pending.remove(pending.keys.first())
        }
    }

    /** Marks that the next composition of [detailKey] is a return, not a fresh open. */
    @Synchronized
    fun markReturn(detailKey: String) {
        val key = profileScopedDetailKey(detailKey)
        val now = System.currentTimeMillis()
        prune(now)
        returns.remove(key)
        returns[key] = now
        while (returns.size > MAX_PENDING) {
            returns.remove(returns.keys.first())
        }
    }

    /** Reads and clears the entry kind for [detailKey]. */
    @Synchronized
    fun consumeEntryKind(detailKey: String): DetailTabEntryKind {
        prune(System.currentTimeMillis())
        return if (returns.remove(profileScopedDetailKey(detailKey)) != null) {
            DetailTabEntryKind.RETURN
        } else {
            DetailTabEntryKind.FRESH
        }
    }

    private fun prune(now: Long) {
        pending.entries.removeAll { now - it.value.recordedAtMs > VALID_FOR_MS }
        returns.entries.removeAll { now - it.value > VALID_FOR_MS }
    }

    /** Clears all memory (tests). */
    @Synchronized
    fun reset() {
        pending.clear()
        returns.clear()
    }
}
