package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.addon.MetaPreview

/**
 * One re-deal, decided before anything is published (spec 2026-11-30, F1).
 *
 * [pages] is the deal in pager order; a page the published list already holds in
 * a SETTLED state is carried forward as the same object rather than reseeded
 * unsettled. [hold] says the deal cannot be published yet - see
 * [planBillboardDeal].
 */
internal data class BillboardDealPlan(
    val pages: List<BillboardPage>,
    val hold: Boolean
) {
    /** Pages that still need a resolve; a carried page is already settled. */
    val unsettledCount: Int get() = pages.count { page -> !page.settled }
}

/**
 * Plans a re-deal over [dealt], carrying settled pages forward.
 *
 * The rule exists because a deal used to reseed EVERY page unsettled, and the
 * hero is only composed while some page is settled (`SpotlightHome`'s early
 * return). So every late rail arrival re-dealt the pool, the hero was disposed
 * for a resolve round trip, and the viewer's focus fell from the billboard's
 * Play pill to the first focusable row below (Continue Watching) - ~3 times on a
 * cold Spotlight entry, once per arrival. Focus was never the villain: the
 * disposal was.
 *
 * Two cases:
 *
 *  - **A deal that shares settled keys** carries those pages forward verbatim
 *    (same key, same resolved object). `pages.any { settled }` is true the
 *    moment the deal is published, so the hero stays composed and keeps focus;
 *    only the new titles resolve. [BillboardPage.key] is already the deal's
 *    identity - it orders a same-pool deal and matches resolve landings - so it
 *    is what matches here too.
 *  - **A deal that shares NO settled key** (a genuine pool replacement) can
 *    carry nothing forward, so publishing it now would still dispose the hero.
 *    That deal is [hold]: the caller keeps the old pool on screen and stages the
 *    new one until its first page settles, then publishes it whole. The cold
 *    start (nothing settled yet) is not held - there is no hero to protect.
 *
 * Pure, so the rule is testable without a view model, a player or a network.
 */
internal fun planBillboardDeal(
    dealt: List<MetaPreview>,
    published: List<BillboardPage>,
    fresh: (MetaPreview) -> BillboardPage
): BillboardDealPlan {
    val publishedByKey = published.associateBy { page -> page.key }
    val pages = dealt.map { item ->
        val key = billboardPageKey(item)
        publishedByKey[key]?.takeIf { page -> page.settled } ?: fresh(item)
    }
    val carried = pages.count { page -> page.settled }
    return BillboardDealPlan(
        pages = pages,
        hold = pages.isNotEmpty() && carried == 0 && published.any { page -> page.settled }
    )
}

/**
 * Whether one page of a deal still has to be resolved: the published list has no
 * settled page under [key] (spec 2026-11-30, F1.2).
 *
 * A carried page answers false - it is the same resolved object the viewer is
 * already looking at, so resolving it again is a second network round trip for
 * art on screen, and a settled -> settled swap that can only flicker.
 */
internal fun billboardPageNeedsResolve(published: List<BillboardPage>, key: String): Boolean =
    published.none { page -> page.key == key && page.settled }
