package com.kennyb1201.kbstream.ui.home

import android.content.Context

/**
 * The tracker feeds' last-good cards, carried across a cold start (spec
 * 2026-12-11, F3).
 *
 * Build 6898 published 48 cards at +3.78 s, held ~49 through +24 s, then jumped
 * to 108 (+76 −19) at +72 s and 134 (+91 −65) at +82 s. The jump is the tracker
 * legs landing: the rail's seed carried almost no tracker cards
 * (`simkl=0 mdblist=1 trakt=0 bingecat=0`), so each leg's arrival published its
 * contents into a rail that had none. A warm pass - cards already on the rail -
 * is stable at 49-52, which says the contents were never the problem; the seed
 * was.
 *
 * So a feed's own answer is written after it lands and read back at the next
 * pass, exactly as [LocalNextUpSnapshot] does for the local advance cards: the
 * rail paints near-final contents first and each feed still replaces its own
 * slot when it answers. This is the same store, one scope per feed, so the age
 * and size limits, the format and its tests all apply unchanged.
 *
 * Profile isolation is the store's: the key carries the profile id, so a switch
 * can never paint another profile's shows. A feed that has never answered has no
 * seed, and [feedsNeedingSeed] says so rather than seeding emptiness.
 */
internal object TrackerUpNextSeed {

    /** The store scope of [feed]'s cards. */
    fun kindOf(feed: TrackerFeed): String = "tracker:" + feed.name.lowercase()

    /** [feed]'s cards from an earlier process, or empty when there are none. */
    suspend fun load(
        context: Context,
        profileId: String,
        feed: TrackerFeed,
        nowMs: Long = System.currentTimeMillis()
    ): List<UpNextItem> =
        LocalNextUpSnapshot.load(
            context = context,
            profileId = profileId,
            nowMs = nowMs,
            kind = kindOf(feed)
        )

    /** Writes [cards] as [feed]'s paint-first set; an empty answer clears it. */
    suspend fun save(
        context: Context,
        profileId: String,
        feed: TrackerFeed,
        cards: List<UpNextItem>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        LocalNextUpSnapshot.save(
            context = context,
            profileId = profileId,
            cards = cards,
            nowMs = nowMs,
            kind = kindOf(feed)
        )
    }

    /**
     * The feeds whose slot the rail carries nothing for yet.
     *
     * A warm pass already holds a feed's own cards; seeding that slot from disk
     * would replace newer cards with older ones for no gain, so only an empty
     * slot is seeded. [carried] is the rail's own previous tracker cards.
     */
    fun feedsNeedingSeed(carried: List<UpNextItem>): List<TrackerFeed> {
        val held = carried.mapNotNull { card -> card.feedOf() }.toSet()
        return SEEDABLE.filterNot { feed -> feed in held }
    }

    /** Every feed whose cards are persisted - the seven tracker legs. */
    private val SEEDABLE = TrackerFeed.entries.toList()

    private fun UpNextItem.feedOf(): TrackerFeed? =
        when (resumeSource) {
            ResumeSource.SIMKL -> TrackerFeed.SIMKL
            ResumeSource.MDBLIST -> TrackerFeed.MDBLIST
            ResumeSource.TRAKT -> TrackerFeed.TRAKT
            ResumeSource.BINGECAT -> TrackerFeed.BINGECAT
            ResumeSource.ANILIST -> TrackerFeed.ANILIST
            ResumeSource.KITSU -> TrackerFeed.KITSU
            ResumeSource.MAL -> TrackerFeed.MAL
            ResumeSource.LOCAL -> null
        }
}
