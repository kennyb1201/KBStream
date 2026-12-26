package com.kennyb1201.kbstream.ui.browse

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.FocusRequester
import com.kennyb1201.kbstream.data.tmdb.canonicalGenreId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The title a browse screen's Detail page was opened from.
 *
 * The browse pages (Genre/Keyword, Studio, Collection, Decade) are rebuilt from
 * scratch when their Detail page is backed out of: the list's scroll, the focus
 * and every card's requester go with the composition. Without a record of what
 * was pressed the page reopens at its first rail with its first card focused,
 * which loses the viewer's place in a list they may have scrolled a long way
 * down - the reported "Back returns to the top of the list".
 *
 * [screenKey] is what keeps the record honest: a browse page is one page per
 * route (this genre, this studio, this collection, this decade), and a record
 * left by one of them must not be read by another. See [tagBrowseScreenKey] and
 * its siblings, which are the only place the keys are spelled out.
 *
 * The screens are RAILS, not grids, which is why the record carries the rail as
 * well as the card: landing on position 20 means the list has to be put back on
 * the rail that holds it, and that rail has to be put back on position 20.
 */
data class BrowseReturnTarget(
    /** Which browse page this was pressed on (see the key builders below). */
    val screenKey: String,
    /** The pressed card, keyed the way its own rail keys it. */
    val itemId: String,
    /** Where the card sits in its rail - the position the page comes back to. */
    val position: Int,
    /**
     * The list key of the rail that holds the card, or null for a page with no
     * rail list to scroll (the collection's single rail is one row, and its
     * first card is already on screen).
     */
    val railKey: String? = null,
    /** Where that rail sat in the list, so it can be put back. */
    val railIndex: Int = 0,
    /** Batch C3: the selected calendar day (ISO date) when opened from Calendar. */
    val calendarDay: String? = null,
    /** Batch C3: the calendar month (ISO year-month) to restore. */
    val calendarMonth: String? = null,
    /** Batch C3: the calendar episode row key that was pressed. */
    val calendarEpisodeKey: String? = null,
    /** Batch C3: row index fallback when the key is no longer present. */
    val calendarRowIndex: Int = 0,
    /** Batch C3: list scroll offset before Detail opened. */
    val calendarRowOffset: Int = 0
)

/**
 * Handoff from a browse page to itself, across the Detail page it opens. The
 * page records the card on the way out and reads the record back the next time
 * that same page composes.
 *
 * Held outside the composition because that is exactly what does not survive
 * the trip: leaving the browse screen disposes it. Read once, by the page it was
 * raised for and no other, and aged out on top of that in case the Back it was
 * waiting for never comes.
 *
 * ONE SLOT PER PAGE, not one slot in total. A single slot made a chained
 * drill-down lose the first page's record: Tag A -> Detail X -> Studio B ->
 * Detail Y recorded the studio's card over the tag's, so backing all the way out
 * reopened Tag A at the top instead of on the card that was pressed. The
 * `screenKey` only protected READING another page's record, never WRITING over
 * it. Keyed records make each page's record independent, and the garbage is
 * bounded by age ([VALID_FOR_MS]) and by [MAX_PENDING].
 *
 * The same shape as the detail page's own DetailReturnFocus, which does this for
 * its drill-downs; the two are deliberately separate records, because a browse
 * page and a detail page can both be waiting for a Back at the same time.
 */
object BrowseReturnFocus {

    private class Recorded(val target: BrowseReturnTarget, val recordedAtMs: Long)

    /** screenKey -> that page's record. Insertion-ordered, for the size cap. */
    private val pending = LinkedHashMap<String, Recorded>()

    /**
     * Long enough for a Detail page to be browsed before coming back, short
     * enough that a session-old record cannot answer for a fresh open of the
     * same genre.
     */
    private const val VALID_FOR_MS = 30 * 60 * 1000L

    /**
     * How many pages may be waiting at once. A drill-down chain is a handful;
     * this only stops a pathological session accumulating records nobody will
     * read.
     */
    private const val MAX_PENDING = 8

    /** Records the card a Detail page is being opened from, for that page. */
    @Synchronized
    fun record(target: BrowseReturnTarget) {
        val now = System.currentTimeMillis()
        prune(now)
        // Re-insert so this page's record is the newest for the size cap.
        pending.remove(target.screenKey)
        pending[target.screenKey] = Recorded(target, now)
        while (pending.size > MAX_PENDING) {
            pending.remove(pending.keys.first())
        }
    }

    /**
     * Reads the record for [screenKey], if there is one, and clears it once.
     *
     * Records for other pages stay where they are: a title opened from one
     * browse page can open another (a "More Like This" poster, a studio link),
     * and that page must not swallow the record the first one is still waiting
     * for. [BrowseReturnTarget.screenKey] is what keeps them apart - which is
     * also what makes opening a DIFFERENT genre start at the top.
     */
    @Synchronized
    fun consume(screenKey: String): BrowseReturnTarget? {
        prune(System.currentTimeMillis())
        return pending.remove(screenKey)?.target
    }

    /** Drops every aged-out record: stale for the page that raised it too. */
    private fun prune(now: Long) {
        pending.entries.removeAll { now - it.value.recordedAtMs > VALID_FOR_MS }
    }
}

/**
 * How many attempts a browse page makes at landing the focus on the card it
 * came back for, and how long it waits between them.
 *
 * The card only has a focus node once the rail has been composed AND scrolled
 * to it, which is a frame or more after the scroll that reveals the rail (see
 * [revealBrowseReturnRail]) - and a request against a card that is not composed
 * yet is a silent miss (`requestFocus()` returns false). The budget is the
 * detail page's own for the same race, long enough for two scrolls to settle.
 *
 * It counts LANDING TRIES - the recorded rail is on screen, a request was made,
 * and it missed - and never the WAITING for that rail to arrive at all. That
 * wait is bounded by [BROWSE_RETURN_WAIT_MS], and spending landing tries on it
 * is how a genre page whose pressed rail built slower than its other rails ran
 * the budget out on unrelated arrivals and fell through to its own first card
 * (see [browseReturnDecision]).
 */
internal const val BROWSE_RETURN_FOCUS_STEPS = 12

/**
 * How long a browse page holds its Detail-return record waiting for the rail
 * that card sits in, before it gives up and takes its own first card.
 *
 * The rails stream in one at a time and the pressed rail is not always early,
 * so the wait has to be long enough to cover a rail that builds behind several
 * others - and it is bounded by TIME rather than by the landing budget, because
 * no landing can be tried until the rail exists at all. Ten seconds is several
 * orders of magnitude past the frame or two a rail really takes, and short
 * enough that a rail whose load FAILED hands the D-pad to the first card
 * instead of leaving it nowhere.
 */
internal const val BROWSE_RETURN_WAIT_MS = 10_000L

internal enum class BrowseReturnDecision {
    /** Recorded rail not on screen yet: hold the record, spend nothing. */
    WAIT_FOR_RAIL,

    /** Rail here (or no rail to wait for): spend one attempt on the landing. */
    TRY_LANDING,

    /** Ordinary open, exhausted budget, or rail never arrived: first card. */
    FIRST_CARD
}

/**
 * What a browse page should do about its held Detail-return record on this
 * composition. Pure so the table below is pinnable without a composition.
 *
 * [arrivedRailKeys] is the key space the page's records use: `section.title`
 * for Tag/Studio/Decade, `"rail:${sourceId}"` for KB folders (their records
 * are keyed that way; see `KBFolderLayouts`). A null `railKey` (the folder
 * grid, which has no rail) counts as arrived.
 *
 * The two budgets are separate on purpose, and that is the whole point of the
 * rule. The landing budget ([BROWSE_RETURN_FOCUS_STEPS]) is spent by tries,
 * because a try means a request was made against a card that has a focus node;
 * the wait is spent by TIME, because the arrival of a rail is not the page's
 * doing - charging a landing attempt for it abandoned the card the page had
 * been handed as soon as the page's OTHER rails arrived first.
 *
 * The wait is bounded so a rail whose load failed falls back to the first card
 * instead of stranding the D-pad; the 30-minute [BrowseReturnFocus] age-out
 * still bounds cross-session staleness.
 */
internal fun browseReturnDecision(
    recorded: BrowseReturnTarget?,
    arrivedRailKeys: Set<String>,
    attemptsSpent: Int,
    waitStartMs: Long,
    nowMs: Long
): BrowseReturnDecision {
    if (recorded == null) return BrowseReturnDecision.FIRST_CARD
    val railKey = recorded.railKey
    if (railKey != null && railKey !in arrivedRailKeys) {
        return if (waitStartMs == 0L || nowMs - waitStartMs < BROWSE_RETURN_WAIT_MS) {
            BrowseReturnDecision.WAIT_FOR_RAIL
        } else {
            BrowseReturnDecision.FIRST_CARD
        }
    }
    return if (attemptsSpent < BROWSE_RETURN_FOCUS_STEPS) {
        BrowseReturnDecision.TRY_LANDING
    } else {
        BrowseReturnDecision.FIRST_CARD
    }
}
internal const val BROWSE_RETURN_FOCUS_DELAY_MS = 40L

/**
 * Puts the focus on [requester] once the node it names is attached.
 *
 * The app's one rule for a hand-back, and it reads the request's own answer for
 * the reason [KBStatusMessage] documents: `requestFocus()` returns FALSE for a
 * node that is not in the tree yet rather than throwing, so `runCatching`
 * reports success for every call ever made and a missed landing leaves no trace.
 * The node a hand-back names is usually one that is being (re)composed in the
 * same frame - a menu's scrim is leaving, a lazy row is putting a card back, a
 * row is un-dimming - so the ask is retried across frames like the browse
 * return record's own landing.
 *
 * Answers whether it landed. A caller that only wants the D-pad somewhere (the
 * menu dismiss paths) can ignore the answer; one that is choosing between two
 * targets can read it and fall back.
 */
/**
 * The app's one hand-back for a menu or a poster overlay, held per screen.
 *
 * Two rules, and they belong together because a dismiss is where both are
 * needed:
 *
 *  - the ask is [landFocusOn]'s, not a bare `requestFocus()`, because the menu's
 *    scrim and the card underneath it are recomposed in the same frame, and a
 *    request against a node that cannot take focus yet answers false rather
 *    than throwing. A miss there is silent, and the viewer reads it as
 *    "closing the menu dropped me at the top of the page".
 *  - a newer hand-back CANCELS the one still waiting on a frame. Each landing
 *    is a retry loop, so without this a dismiss the viewer has already
 *    superseded keeps asking for its own card and can land it a moment after
 *    the next one moved - the focus jumping back to where they were.
 *
 * A row inside a menu that hands the focus to a tile BEFORE that tile's
 * neighbour leaves the tree (see `PosterContextMenu`'s `onBeforeHide`) is not
 * this: there the node is known to be attached and the ask has to be made in
 * that same frame, so it stays a direct request.
 *
 * The FIRST ask is made SYNCHRONOUSLY, inside the caller's own callback, and
 * that ordering is the fix for the reported "marking something as watched
 * scrolls the screen up a little": a hand-back launched on the composition's
 * scope is queued behind the frame that is already disposing the menu, so there
 * is a moment with no focused node at all, and the framework fills it with the
 * page's own default - a rail above, the search field, the grid's first card.
 * Focus arriving there scrolls the page to it (bringIntoView), and the verified
 * retry that lands on the raised tile a frame later cannot undo that scroll, so
 * the tile the viewer was on ends up out of sight. Asking while the menu is
 * still composed means the raised node takes the focus over directly and the
 * page never had to move; the retry stays for the node that misses (an
 * unattached card, a rail that is still rebuilding).
 */
@Composable
internal fun rememberFocusHandBack(): FocusHandBack {
    val scope = rememberCoroutineScope()
    return remember(scope) { FocusHandBack(scope) }
}

/** See [rememberFocusHandBack]: `handBack(requester)` hands the focus back. */
internal class FocusHandBack(private val scope: CoroutineScope) {

    /** The landing in flight, cancelled by the next hand-back. */
    private var inFlight: Job? = null

    operator fun invoke(requester: FocusRequester?) {
        if (requester == null) return
        inFlight?.cancel()

        // The same-frame ask, seeded into the verdict so a single acceptance
        // cannot pass for a landing (see FocusLandingVerdict): it counts as the
        // first of the two consecutive answers the retry below needs.
        val verdict = FocusLandingVerdict()
        verdict.accepted(runCatching { requester.requestFocus() }.getOrDefault(false))

        inFlight = scope.launch {
            var landed = false
            var attempts = 0
            while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
                delay(BROWSE_RETURN_FOCUS_DELAY_MS)
                landed = verdict.accepted(
                    runCatching { requester.requestFocus() }.getOrDefault(false)
                )
                attempts++
            }
        }
    }
}

internal data class FocusLandingOutcome(
    val landed: Boolean,
    val attempts: Int
)

internal suspend fun landFocusOn(
    requester: FocusRequester?,
    cancelled: () -> Boolean = { false }
): Boolean {
    if (requester == null) return false
    val verdict = FocusLandingVerdict()
    var landed = false
    var attempts = 0
    // Ask immediately while the target is attached; wait between retries only
    // after a miss, so a ready node lands without a frame of delay.
    var waitBeforeAsk = false
    while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
        if (waitBeforeAsk) delay(BROWSE_RETURN_FOCUS_DELAY_MS)
        // C4: entry assistance stops the moment the viewer starts navigating;
        // a still-running landing must never steal focus back.
        if (cancelled()) return false
        val asked = runCatching { requester.requestFocus() }.getOrDefault(false)
        waitBeforeAsk = !asked
        landed = verdict.accepted(asked)
        attempts++
    }
    return landed
}

/** Same verified landing as [landFocusOn], with the attempt count for focus traces. */
internal suspend fun landFocusOnDetailed(
    requester: FocusRequester?,
    cancelled: () -> Boolean = { false }
): FocusLandingOutcome {
    if (requester == null) return FocusLandingOutcome(landed = false, attempts = 0)
    val verdict = FocusLandingVerdict()
    var landed = false
    var attempts = 0
    var waitBeforeAsk = false
    while (!landed && attempts < BROWSE_RETURN_FOCUS_STEPS) {
        if (waitBeforeAsk) delay(BROWSE_RETURN_FOCUS_DELAY_MS)
        if (cancelled()) return FocusLandingOutcome(false, attempts)
        val asked = runCatching { requester.requestFocus() }.getOrDefault(false)
        waitBeforeAsk = !asked
        landed = verdict.accepted(asked)
        attempts++
    }
    return FocusLandingOutcome(landed, attempts)
}

/**
 * The verdict every driven focus landing shares: one acceptance is not a
 * landing.
 *
 * Compose offers exactly one observation of a focus request - `requestFocus()`'s
 * own answer - and an unattached node answers false, so a false is already a
 * miss the retry loops handle. What they did NOT handle is a node that ACCEPTS
 * the request and is disposed a frame later: a rail rebuilding under a
 * hand-back, a card replaced by a reload. That answers true and leaves the
 * viewer with focus nowhere while the log says "landed".
 *
 * There is no public "is this requester focused right now" query, so the second
 * observation is a second ASK: the same requester on the next attempt must also
 * accept, and only two CONSECUTIVE acceptances answer true [accepted]. A miss
 * in between resets the streak, so a node that came and went cannot inherit an
 * older acceptance.
 *
 * This is the profile picker's observed-state standard expressed with the
 * observation the rest of the app can get: the picker's own tiles each report
 * their focus state, which is stronger and stays where it is (see
 * ProfilePickerFocus) - but no landing may now call a single unconfirmed answer
 * a delivery.
 */
internal class FocusLandingVerdict {

    private var acceptedOnPreviousAsk = false

    /** Records one ask's answer; true only for the second acceptance in a row. */
    fun accepted(asked: Boolean): Boolean {
        val landed = asked && acceptedOnPreviousAsk
        acceptedOnPreviousAsk = asked
        return landed
    }
}

/**
 * The unique key of each browse page. Every route the page is opened with that
 * leads to a DIFFERENT list is part of the key.
 *
 * Ids alone are not enough for the genre page: a genre and a keyword are two
 * different TMDB namespaces that share one numbering, so genre 18 and keyword 18
 * would otherwise be the same key. Same argument for the studio page, where a
 * network id and a company id are different namespaces.
 *
 * The media type is deliberately NOT part of it (audit 2026-11-30, B4). The page
 * lists BOTH media types - `getByGenre` / `getByKeyword` never filter - so a
 * genre opened as a "movie" page and the same genre opened as a "series" page
 * are one page. The old suffix gave one page two keys, so a return record
 * written from one surface could never answer for the other; it is gone. A
 * record saved by an older build under the suffixed key simply misses, and the
 * return falls back to the top of the page - return records are session-scoped,
 * so there is nothing to migrate.
 */
internal fun tagBrowseScreenKey(id: Int, isKeyword: Boolean): String =
    "tag:${if (isKeyword) "keyword" else "genre"}:${if (isKeyword) id else canonicalGenreId(id)}"

internal fun studioBrowseScreenKey(id: Int, isNetwork: Boolean, providerId: Int?): String =
    "studio:${if (isNetwork) "network" else "company"}:$id:service:${providerId ?: -1}"

internal fun collectionBrowseScreenKey(collectionId: Int): String =
    "collection:$collectionId"

internal fun decadeBrowseScreenKey(decadeStart: Int): String =
    "decade:$decadeStart"

/**
 * The imported KB folder page: one key per folder, so a title opened from one
 * folder cannot answer for a return into another.
 *
 * Keyed on the folder id rather than its route alone: two profiles can import
 * the same manifest, and the folders they resolve to are different lists.
 */
internal fun kbFolderBrowseScreenKey(folderId: String): String =
    "kbfolder:$folderId"

/**
 * Scrolls the rail keyed [railKey] back into view, or answers false if it cannot
 * be found.
 *
 * A list composes the rails near the viewport and nothing else, so a rail the
 * scroll left behind has no card to focus at all - which reads exactly like a
 * rail that is not on the page, and is what left the page reopening at the top.
 * [railIndex] is where the rail stood when the card was pressed, and the walk
 * around it covers the rails that moved while the viewer was away (a hidden
 * title, a new release, a paging load).
 *
 * The same reveal the detail page uses for its own rails, at the browse pages'
 * scale: the hint first, then a step each way until the rail's own key is among
 * the composed items.
 */
internal suspend fun LazyListState.revealBrowseReturnRail(
    railKey: String,
    railIndex: Int
): Boolean {
    var waited = 0
    while (layoutInfo.totalItemsCount == 0 && waited < BROWSE_RETURN_FOCUS_STEPS) {
        delay(BROWSE_RETURN_FOCUS_DELAY_MS)
        waited++
    }

    val hint = railIndex.coerceAtLeast(0)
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
        delay(BROWSE_RETURN_FOCUS_DELAY_MS)
        if (layoutInfo.visibleItemsInfo.any { it.key == railKey }) return true
    }

    return false
}
