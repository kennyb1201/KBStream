package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import com.kennyb1201.kbstream.ui.components.SettlePriority
import com.kennyb1201.kbstream.ui.components.yieldToWalk
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The tracker feeds merged beside the local resume cards, in the order the rail
 * merges them (see [ContinueWatchingArrivals]).
 *
 * [BINGECAT] is the watched-history leg added in Slice A: its cards carry
 * [ResumeSource.BINGECAT] and go last, so every existing feed keeps the
 * precedence it had before the leg existed.
 */
internal enum class TrackerFeed {
    SIMKL,
    MDBLIST,
    TRAKT,
    BINGECAT,

    /**
     * The anime legs (spec 2026-11-13, F2; MAL added 2026-11-29, G4). One slot
     * per service rather than one for all three: they have separate accounts and
     * separate answers, so one answering must not erase the others' cards - the
     * same reason every other tracker has its own slot.
     */
    ANILIST,
    KITSU,
    MAL
}

/**
 * Continue Watching's rail as the tracker feeds arrive, one publish per arrival.
 *
 * The rail already published its local cards first and left the trackers to a
 * single merged publish once ALL of them had answered, so a slow tracker held
 * the entire enriched rail even though its own cards were ready. This holds what
 * has landed so far and republishes on every arrival instead: local cards, then
 * each feed's cards the moment that feed answers.
 *
 * What the incremental publishes must not change is the contents. Every publish
 * runs the same funnel the single merged publish ran - the locally-finished
 * filter over the tracker cards, [dedupeAndSortUpNext] over local-then-tracker,
 * then the dismissals - and the merge order is fixed rather than arrival-ordered,
 * so the rail's final contents are the merged publish's contents whatever order
 * the feeds answered in. A feed's slot is REPLACED when it answers, never
 * appended to, so a fresh result cannot arrive beside its own stale cards; a feed
 * that has not answered leaves its previous cards (seeded from the rail that was
 * already on screen) exactly where they were.
 *
 * [publish] is the sink: the caller puts the snapshot on screen, gated by its own
 * request version. [dismiss] is passed in as a suspending filter because it reads
 * and rewrites the viewer's preferences, and it runs on EVERY publish - a
 * dismissed title must not flash back when a tracker lands late.
 *
 * The LOCAL advance cards (`nextup:`) get a slot of their own (spec 2026-11-28).
 * They are the rail's local half too, but unlike the resume cards they are not
 * rebuilt by the pass that publishes first: the pass's resume slices land row by
 * row, while the `nextup:` cards only exist after `loadLocalNextUpItems` has
 * walked every finished show's seasons. Until this slot existed, every rebuild's
 * first publishes replaced the rail with resume cards alone and the 14 local
 * advance cards vanished for the 10-15s that walk takes. The slot is seeded from
 * the rail already on screen and REPLACED when the walk answers, so it behaves
 * exactly like a feed slot - one slice of the rail, carried until its own fresh
 * answer lands.
 */
internal class ContinueWatchingArrivals(
    private var localCards: List<UpNextItem>,
    private val resumeAuthority: ResumeAuthority,
    previousTrackerCards: List<UpNextItem>,
    private val locallyFinished: (List<UpNextItem>) -> List<UpNextItem>,
    private val dismiss: suspend (List<UpNextItem>) -> List<UpNextItem>,
    /**
     * The sink, told WHAT caused the publish (spec 2026-12-11, F3): `local`,
     * `advance`, or `feed:TRAKT`. The 6898 paste published 108 cards at +72 s
     * and 134 at +82 s and nothing in it named the leg behind either.
     */
    private val publish: suspend (List<UpNextItem>, String) -> Unit,
    /**
     * The last-good cards of each feed from an earlier process, keyed by feed
     * (spec 2026-12-11, F3): a cold pass paints near-final contents instead of
     * 49 -> 108 -> 134 as each tracker answers. Only used for a slot the rail
     * itself has nothing for - a warm pass's own cards win.
     */
    feedSeeds: Map<TrackerFeed, List<UpNextItem>> = emptyMap(),
    /**
     * Cards from the previous rail (A2 donors). They never enter a slot; they
     * only donate fields when a bare fresh card replaces an enriched one.
     */
    previousRailCards: List<UpNextItem> = previousTrackerCards,
    /** When each feed's read was launched this pass, for the `cwFeed:` line. */
    private val launchedAtMs: Map<TrackerFeed, Long> = emptyMap(),
    /** One line per feed arrival, built here because only this class knows it. */
    private val trace: (String) -> Unit = {},
    /** Writes [feed]'s cards back as the next pass's seed (spec 2026-12-11, F3). */
    private val saveFeed: suspend (TrackerFeed, List<UpNextItem>) -> Unit = { _, _ -> },
    /** How long arrivals are gathered before one publish. */
    private val coalesceMs: Long = CW_FEED_COALESCE_MS,
    /** C1: holds tracker publishes until local suppression sets are loaded. */
    private val awaitSuppressionReady: suspend () -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    /** The profile this pass was resolved for. */
    private val passProfileId: String? = null,
    /** Active pass profile at arrival time; a switched value rejects late legs. */
    private val currentPassProfileId: () -> String? = { passProfileId },
    /** True while this pass is still the newest request for its profile. */
    private val isPassCurrent: () -> Boolean = { true }
) {

    /**
     * Each feed's latest answer. Seeded with the cards already on the rail so
     * the local-first publish keeps them - replacing the rail with the local
     * cards alone is what used to make every tracker card vanish until the
     * merged publish landed.
     */
    private val feeds = HashMap<TrackerFeed, List<UpNextItem>>()

    /**
     * The rail's carried local advance cards (`nextup:`): state of the same kind
     * as [feeds], for the one slice that is not a feed and is not in [localCards]
     * yet - the pass's resume slices replace [localCards] long before
     * `loadLocalNextUpItems` can answer. Seeded in `init`, replaced wholesale by
     * [arriveLocalAdvance], never touched by the local-slice publishes.
     */
    private var localAdvance: List<UpNextItem> = emptyList()

    private var seededLocalAdvanceCount: Int = 0

    /**
     * How many advance cards this build carried as PROVISIONAL - the slot's
     * seeded cards, whose mark tells the publish path to weigh the evidence
     * already in hand before they paint (spec 2026-12-10, F1/F2).
     *
     * A count rather than the cards: the `cwload:` `nextupSlot` line reports it
     * beside `held=`, so a paste can say how many cards were carried into the
     * wait and how many of them the gate withheld. Kept after the walk answers
     * so the same line can still tell the two apart.
     */
    private var provisionalAdvanceCount: Int = 0

    val localAdvanceProvisionalCount: Int
        get() = provisionalAdvanceCount

    /**
     * How many advance cards the slot was seeded with, for the build's trace line
     * (see the `cwload:` `nextupSlot` record in HomeViewModel).
     *
     * A count rather than the cards themselves: the paste needs to tie a first
     * publish's card count to the slot, and this is what says whether the carry
     * had anything in it at all.
     */
    val localAdvanceSeededCount: Int
        get() = seededLocalAdvanceCount

    /**
     * Serialises arrivals, so two feeds answering within the same frame publish
     * one after the other rather than racing the snapshot they both build on.
     */
    private val arrivals = Mutex()

    /**
     * Round 2 B3: serialises actual publish/sink calls in FIFO order, SEPARATE
     * from [arrivals]. A publish waits for a walk in [publishNow] without
     * holding [arrivals], so feed slots keep landing while the viewer walks
     * and feeds queue fairly behind a long walk (no starvation; each turn sees
     * the latest slots and makes bounded visible progress).
     */
    private val publishGate = Mutex()

    init {
        // Each feed is seeded with ITS OWN previous cards, taken from the rail
        // that is already on screen. Everything used to be seeded into the SIMKL
        // slot - which worked only because Trakt and MDBList previous cards rode
        // there, were replaced one by one, and were never a separate slot until
        // one feed answered. A new feed seeded with nothing would have flashed
        // its cards out on the local-first publish, and widening the same lie to
        // cover it would have put four feeds' cards in one feed's slot.
        //
        // The local advance cards are the EXCEPTION: they belong to no feed, but
        // they are carried into [localAdvance] rather than dropped. They are the
        // rail's own half, and the pass publishes its resume slices before the
        // walk that rebuilds them - so dropping them here is exactly the 10-15s
        // hole in which the 14 `nextup:` cards vanished on every rebuild.
        //
        // Any OTHER card whose source matches no feed (a local card that somehow
        // lost its history row) still falls out of the seed rather than into the
        // wrong slot: the next successful answer for it re-supplies it, and the
        // merge would have collapsed it with its own twin anyway.
        previousTrackerCards.forEach { card ->
            if (isLocalAdvanceCard(card)) {
                // Marked PROVISIONAL (spec 2026-12-10, F1): this card is carried,
                // not fresh, so the publish path weighs the evidence it already
                // has before letting it paint (see
                // [provisionalAdvanceVerdicts]). The mark goes away with the
                // walk's own answer below.
                localAdvance = localAdvance + card.copy(advanceProvisional = true)
                return@forEach
            }
            val feed = card.resumeSource.toTrackerFeed() ?: return@forEach
            feeds[feed] = feeds[feed].orEmpty() + card
        }
        seededLocalAdvanceCount = localAdvance.size
        provisionalAdvanceCount = localAdvance.size
        // The last process's answers, for the slots this rail has nothing for
        // (spec 2026-12-11, F3): a cold start used to publish the local cards
        // alone and then grow by each tracker's arrival - 49, then 108, then
        // 134 in the 6898 paste - because no tracker card survived the process.
        feedSeeds.forEach { (feed, cards) ->
            if (feeds[feed].isNullOrEmpty() && cards.isNotEmpty()) {
                feeds[feed] = cards
            }
        }
    }

    /**
     * Arrival counter for the coalescing window (spec 2026-12-11, F3): only the
     * newest arrival inside one window publishes, so three feeds answering in
     * the same frame cause one publish, not three.
     */
    private val arrivalSeq = java.util.concurrent.atomic.AtomicLong(0L)

    /** What the last publish drew, for every arrival line's `changed=` counts. */
    private var lastPublished: List<UpNextItem> = emptyList()

    /** Previous-rail and persisted-snapshot donors (A2), never slot contents. */
    private val railDonors: List<UpNextItem> =
        previousRailCards + feedSeeds.values.flatten()

    /** A2 diagnostics: arrivals rejected because their leg or pass profile did not match. */
    private var rejectedArrivalCount: Int = 0

    private val rejectedByFeed = LinkedHashMap<TrackerFeed, Int>()

    fun rejectedArrivals(): Int = rejectedArrivalCount

    fun rejectedArrivalsLine(): String =
        "cwArrivalsRejected count=$rejectedArrivalCount " +
            "legs=" + rejectedByFeed.entries.joinToString(",") { (feed, count) ->
                "${feed.name}:$count"
            } + " pass=${passProfileId ?: "legacy"} active=${currentPassProfileId() ?: "legacy"}"

    private fun rejectionReason(legProfileId: String?): String? {
        if (legProfileId != passProfileId) return "leg-profile-mismatch"
        if (!isPassCurrent()) return "stale-pass"
        if (currentPassProfileId() != passProfileId) return "pass-profile-inactive"
        return null
    }

    private fun recordRejected(
        feed: TrackerFeed,
        legProfileId: String?,
        reason: String
    ) {
        rejectedArrivalCount += 1
        rejectedByFeed[feed] = (rejectedByFeed[feed] ?: 0) + 1
        trace(
            "cwFeedRejected feed=${feed.name} " +
                "leg=${legProfileId ?: "legacy"} " +
                "pass=${passProfileId ?: "legacy"} " +
                "active=${currentPassProfileId() ?: "legacy"} " +
                "reason=$reason rejected=$rejectedArrivalCount"
        )
    }

    /** Publishes the local cards plus whatever trackers already answered. */
    suspend fun publishLocal() {
        publishNow("local")
    }

    /**
     * One publish, and the bookkeeping every line needs.
     *
     * B3: the walk gate is waited on BEFORE any lock (never while holding
     * [arrivals]); [publishGate] then gives each caller a fair FIFO turn. Only
     * the small slot capture and the `lastPublished` write hold [arrivals].
     */
    private suspend fun publishNow(source: String): List<UpNextItem> {
        // B1: every CW arrival publish stands aside until a walk settles.
        yieldToWalk("cw-publish", SettlePriority.VISIBLE)
        return publishGate.withLock {
            val inputs = arrivals.withLock { capturePublishInputsLocked() }
            val result = snapshot(inputs)
            publish(result, source)
            arrivals.withLock { lastPublished = result }
            result
        }
    }

    /**
     * Publishes the local slice AS IT STANDS (spec 2026-11-26, CW load F5).
     *
     * The pass hands over the cards that have answered so far, so the rail
     * fills while the remaining rows are still being enriched instead of
     * waiting for the slowest wave. Same lock, same snapshot, same merge and
     * dismissals as [publishLocal] - only the list's length moved, so the
     * contents are the merged publish's contents and every publish - not only
     * the last - is gated and filtered.
     */
    suspend fun publishLocalCards(cards: List<UpNextItem>) {
        // A2 (spec 2026-12-18, fourth round): per-row local enrich publishes
        // share the SAME arrival window as the tracker feeds. The slot is taken
        // immediately and the newest arrival inside the window owns the publish,
        // so a burst of enriched rows is one O(n) publish, not one per row.
        // The trailing edge always fires: if a feed arrival supersedes this
        // sequence, that publish already carries these local cards.
        val seq = arrivalSeq.incrementAndGet()
        arrivals.withLock {
            // A2: a bare local row replacing an enriched one keeps its fields.
            val previousLocal =
                localCards +
                    lastPublished.filter { card -> card.historyRowId != null } +
                    railDonors.filter { card -> card.historyRowId != null }
            localCards = cards.map { card -> withCarriedFields(card, previousLocal) }
        }
        if (coalesceMs > 0L) kotlinx.coroutines.delay(coalesceMs)
        val shouldPublish = arrivals.withLock {
            if (seq != arrivalSeq.get()) return@withLock false
            true
        }
        if (shouldPublish) publishNow("local")
    }

    /**
     * The local advance walk answered (see `loadLocalNextUpItems` in HomeViewModel).
     *
     * Replaces the carried slot WHOLESALE, exactly as [arrive] replaces a feed:
     * an answer that no longer carries a card - every candidate caught up, a show
     * removed - drops it on replacement, and one whose episode or label changed
     * is refreshed rather than frozen at the carried version. An EMPTY answer is
     * still an answer and clears the slot; a failed walk does not call this at
     * all (see the caller), so no answer never empties it.
     */
    suspend fun arriveLocalAdvance(
        items: List<UpNextItem>,
        /**
         * False for an incremental partial answer: cards this leg has not
         * re-derived yet are HELD from the previous publish until the final
         * settled answer replaces the slot (spec 2026-12-17, Batch C).
         */
        settled: Boolean = true
    ) {
        arrivals.withLock {
            // The walk's own cards are NOT provisional (F1): they are the fresh
            // answer the gate was waiting for, so the mark is cleared here even
            // if a carried card somehow reaches this call already wearing it.
            val fresh = items.map { card -> card.copy(advanceProvisional = false) }
                .map { card -> withCarriedFields(card, localAdvance) }
            if (settled) {
                localAdvance = fresh
            } else {
                val freshById = LinkedHashMap<String, UpNextItem>(fresh.size)
                fresh.forEach { card -> freshById[card.id] = card }
                val merged = ArrayList<UpNextItem>(maxOf(localAdvance.size, fresh.size))
                val heldIds = HashSet<String>()
                localAdvance.forEach { existing ->
                    val replacement = freshById.remove(existing.id)
                    if (replacement != null) {
                        merged += withCarriedFields(replacement, listOf(existing))
                    } else {
                        merged += existing
                        heldIds += existing.id
                    }
                }
                freshById.values.forEach { card -> merged += card }
                localAdvance = merged
                if (heldIds.isNotEmpty()) {
                    trace("advance held=${heldIds.size}")
                }
            }
        }
        // B3: publish outside the arrivals lock, after the walk gate.
        publishNow("advance")
    }

    /**
     * A feed's partial answer (smoothness round 2, F2.3): the cards resolved
     * so far, published at once without waiting for the rest of the leg. The
     * final [arrive] replaces the slot with the complete answer.
     */
    suspend fun arrivePartial(
        feed: TrackerFeed,
        items: List<UpNextItem>,
        legProfileId: String? = passProfileId
    ) {
        rejectionReason(legProfileId)?.let { reason ->
            recordRejected(feed, legProfileId, reason)
            return
        }
        arrivals.withLock {
            rejectionReason(legProfileId)?.let { reason ->
                recordRejected(feed, legProfileId, reason)
                return
            }
            val previous = feeds[feed].orEmpty()
            val freshById = LinkedHashMap<String, UpNextItem>(items.size)
            items.forEach { card -> freshById[card.id] = card }
            val merged = ArrayList<UpNextItem>(maxOf(previous.size, items.size))
            var held = 0
            previous.forEach { existing ->
                val replacement = freshById.remove(existing.id)
                if (replacement != null) {
                    merged += withCarriedFields(replacement, listOf(existing))
                } else {
                    merged += existing
                    held += 1
                }
            }
            freshById.values.forEach { card -> merged += card }
            feeds[feed] = merged
            if (held > 0) trace("feed:${feed.name} held=$held")
        }
        // C1: a tracker card never paints before the local suppression
        // state that could hide it has been loaded.
        awaitSuppressionReady()
        val rejected = arrivals.withLock {
            rejectionReason(legProfileId)?.let { reason ->
                recordRejected(feed, legProfileId, reason)
                return@withLock true
            }
            false
        }
        // B3: publish outside the arrivals lock; the walk gate and the fair
        // publish queue live in publishNow.
        if (!rejected) publishNow("feed:${feed.name}")
    }

    /**
     * One feed answered, or answered with nothing (an unconfigured tracker).
     *
     * On FAILURE the caller does not call this at all: no answer is not an empty
     * answer, and the feed's previous cards stay on the rail.
     */
    suspend fun arrive(
        feed: TrackerFeed,
        items: List<UpNextItem>,
        legProfileId: String? = passProfileId
    ) {
        // A2: a leg built for another profile (or a pass superseded by a
        // profile switch) must never merge, paint or seed. Count it and name
        // the leg and both profiles in the paste.
        rejectionReason(legProfileId)?.let { reason ->
            recordRejected(feed, legProfileId, reason)
            return
        }
        // The slot is taken immediately; only the publish waits (spec
        // 2026-12-11, F3). Two or three feeds answering in the same frame then
        // publish once, with the combined contents - an arrival is never
        // dropped, only folded into the publish that carries it.
        val seq = arrivalSeq.incrementAndGet()
        var slotForSeed: List<UpNextItem> = items
        arrivals.withLock {
            rejectionReason(legProfileId)?.let { reason ->
                recordRejected(feed, legProfileId, reason)
                return
            }
            // A2: the slot is replaced wholesale (cards the answer no longer
            // carries are gone), but a bare replacement keeps the fields of the
            // enriched card it replaces - richer fields never replaced bare.
            val previousSlot = feeds[feed].orEmpty()
            val mergedSlot =
                items.map { fresh -> withCarriedFields(fresh, previousSlot) }
            feeds[feed] = mergedSlot
            slotForSeed = mergedSlot
        }
        awaitSuppressionReady()
        if (coalesceMs > 0L) kotlinx.coroutines.delay(coalesceMs)
        val shouldPublish = arrivals.withLock {
            rejectionReason(legProfileId)?.let { reason ->
                recordRejected(feed, legProfileId, reason)
                return@withLock false
            }
            // A newer arrival inside the window owns the publish that follows.
            // Not an early return: the seed write below must happen for EVERY
            // answer, including one whose publish a sibling arrival folded in.
            if (seq != arrivalSeq.get()) return@withLock false
            true
        }
        if (shouldPublish) {
            val previous = arrivals.withLock { lastPublished }
            val result = publishNow("feed:${feed.name}")
            trace(
                cwFeedLine(
                    feed = feed.name,
                    launchedAtMs = launchedAtMs[feed] ?: -1L,
                    arrivedAtMs = nowMs(),
                    cards = items.size,
                    publishCards = result.size,
                    change = CwCardFingerprint.change(previous, result)
                )
            )
        }
        // A3: a switch during the coalesce window writes nothing. Verify again
        // right before the seed write, after the publish.
        rejectionReason(legProfileId)?.let { reason ->
            recordRejected(feed, legProfileId, reason)
            return
        }
        // After the publish, never before it: the paint does not wait for a
        // disk write, and a failed write only costs the next cold start its
        // seed. A2: persist the field-unioned slot so the carried fields
        // survive a cold start.
        saveFeed(feed, slotForSeed)
    }

    /**
     * A feed did NOT answer, and says so in the paste (2026-12-13, F7).
     *
     * The slot is not touched: no answer is not an empty answer, so its previous
     * cards stay on the rail exactly as they did. Only the line is new. A feed
     * whose read threw and a feed still waiting when the paste was exported used
     * to look identical - both simply missing from the `cwFeed:` list - and the
     * 19:55 TCL diagnostics is that shape for SIMKL and TRAKT at once.
     */
    fun noteNotAnswered(feed: TrackerFeed, error: Throwable?) {
        trace(
            cwFeedFailedLine(
                feed = feed.name,
                launchedAtMs = launchedAtMs[feed] ?: -1L,
                failedAtMs = nowMs(),
                error = error
            )
        )
    }

    private suspend fun snapshot(inputs: PublishInputs): List<UpNextItem> {
        val trackerCards = locallyFinished(inputs.trackerRaw)
        // Positive evidence (locally-finished) applies to held advance cards too:
        // a card Kenny just finished must never resurrect while a partial leg
        // carries it (spec 2026-12-17, Batch C). An empty advance slot skips
        // the call so a publish without advance cards runs the filter once.
        val advanceCards = if (inputs.advanceRaw.isEmpty()) {
            emptyList()
        } else {
            locallyFinished(inputs.advanceRaw)
        }

        // The advance slot sits INSIDE the local half, after the resume slices
        // and before the tracker cards - exactly where the walk's fresh cards sit
        // in the final publish, so the dedupe keeps the same card it always kept
        // (a `nextup:` card still beats its `simkl:` twin) and the merged publish's
        // contents are unchanged for the same inputs. Only the timing moved.
        val merged =
            dedupeAndSortUpNext(
                inputs.localCards + advanceCards + trackerCards,
                resumeAuthority,
                carriedCards = inputs.carriedDonors
            )

        // The merged publish's own fallback: a rail of local cards is worth
        // showing when every tracker answered with nothing.
        val result =
            when {
                merged.isNotEmpty() -> merged
                inputs.localCards.isNotEmpty() || advanceCards.isNotEmpty() ->
                    dedupeAndSortUpNext(
                        inputs.localCards + advanceCards,
                        resumeAuthority,
                        carriedCards = inputs.carriedDonors
                    )
                else -> emptyList()
            }

        return dismiss(result)
    }

    /** Coherent copy of the mutable slots, taken under [arrivals]. */
    private class PublishInputs(
        val localCards: List<UpNextItem>,
        val trackerRaw: List<UpNextItem>,
        val advanceRaw: List<UpNextItem>,
        val carriedDonors: List<UpNextItem>
    )

    private fun capturePublishInputsLocked(): PublishInputs =
        PublishInputs(
            localCards = this.localCards,
            trackerRaw = MERGE_ORDER.flatMap { feed -> feeds[feed].orEmpty() },
            advanceRaw = this.localAdvance,
            carriedDonors = railDonors + this.lastPublished
        )

    /**
     * A2: fills a fresh card from same-show cards already held. Playback facts
     * stay on the fresh card; display fields, counts and remainingMinutes are
     * unioned so a bare twin never replaces an enriched one.
     */
    private fun withCarriedFields(
        fresh: UpNextItem,
        previous: List<UpNextItem>
    ): UpNextItem {
        if (previous.isEmpty()) return fresh
        val freshKeys = upNextGroupingKeys(fresh)
        val donors =
            previous.filter { card ->
                card.id == fresh.id ||
                    upNextGroupingKeys(card).any { key -> key in freshKeys }
            }
        if (donors.isEmpty()) return fresh
        return carryUpNextDisplayFields(fresh, donors)
    }

    private companion object {
        /**
         * Today's merge order, kept as the merge order rather than as arrival
         * order: the dedupe keeps the first card of a show and the ranking
         * decides the rest, so this is what makes the final contents
         * independent of which tracker answered first.
         *
         * BingeCat is appended LAST so the three feeds that merged before this
         * slice keep their exact precedence.
         *
         * The anime legs follow, then MAL last (spec 2026-11-29, G4): merge order
         * is what makes the final contents independent of arrival order, and
         * [dedupeAndSortUpNext] keeps the first card of a show - so appending a
         * feed is the only placement that changes no existing card.
         */
        val MERGE_ORDER = listOf(
            TrackerFeed.SIMKL,
            TrackerFeed.MDBLIST,
            TrackerFeed.TRAKT,
            TrackerFeed.BINGECAT,
            TrackerFeed.ANILIST,
            TrackerFeed.KITSU,
            TrackerFeed.MAL
        )
    }
}

/**
 * Whether a card is a local ADVANCE card - the rail's own "next up" pointer,
 * built by the series extension in HomeViewModel and id'd `nextup:<parentId>`.
 *
 * The id prefix is the convention, the same one [isTrackerSourcedCard] uses for
 * its feeds: these cards carry their real source in [UpNextItem.resumeSource]
 * nowhere, and the walk that rebuilds them is the only thing that can say a show
 * is still owed one. Case-insensitive for the same reason the tracker prefixes
 * are - an id is compared, not parsed.
 */
internal fun isLocalAdvanceCard(item: UpNextItem): Boolean =
    item.id.startsWith("nextup:", ignoreCase = true)

/**
 * The feed a card's source feeds, or null for a card that belongs to no feed.
 *
 * [ResumeSource.LOCAL] is the null case: local cards never live in a tracker
 * slot (they are the rail's own half), and `previousTrackerCards` does not carry
 * them in the first place.
 */
private fun ResumeSource.toTrackerFeed(): TrackerFeed? =
    when (this) {
        ResumeSource.LOCAL -> null
        ResumeSource.SIMKL -> TrackerFeed.SIMKL
        ResumeSource.MDBLIST -> TrackerFeed.MDBLIST
        ResumeSource.TRAKT -> TrackerFeed.TRAKT
        ResumeSource.BINGECAT -> TrackerFeed.BINGECAT
        ResumeSource.ANILIST -> TrackerFeed.ANILIST
        ResumeSource.KITSU -> TrackerFeed.KITSU
        ResumeSource.MAL -> TrackerFeed.MAL
    }
