package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.addon.Meta
import com.kennyb1201.kbstream.data.addon.MetaPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The billboard's re-deal rule (spec 2026-11-30, F1.1/F1.3), as behaviour.
 *
 * The reported bug: on a fresh Spotlight entry, focus bounced billboard ->
 * Continue Watching -> billboard about three times, once per late catalog-rail
 * arrival. The mover was the billboard re-dealing itself - every deal reseeded
 * EVERY page unsettled, the hero only composes while some page is settled, so
 * each deal disposed the hero and focus fell to the first focusable row below.
 *
 * [planBillboardDeal] is the whole fix for the common case (a settled page
 * carried forward, so the deal is published with a settled page in it) and the
 * detector for the disjoint case (nothing to carry, so the deal is held). These
 * assertions ARE the negation of the reproduction: a deal over a feed that
 * shares a settled key always comes back with a settled page.
 */
class BillboardDealCarryForwardTest {

    private fun item(id: String, type: String = "movie") =
        MetaPreview(id = id, type = type, name = id)

    private fun page(item: MetaPreview, settled: Boolean) = BillboardPage(
        key = billboardPageKey(item),
        preview = item,
        meta = Meta(id = item.id, type = item.type, name = item.name),
        backdropUrl = if (settled) "art:${item.id}" else null,
        logoUrl = null,
        trailerKey = null,
        settled = settled
    )

    private fun fresh(item: MetaPreview) = page(item, settled = false)

    // ── F1.1: settled pages are carried forward ───────────────────────────

    @Test
    fun `a settled page survives a re-deal as the same object`() {
        val a = item("a")
        val b = item("b")
        val c = item("c")
        val d = item("d")
        val published = listOf(page(a, true), page(b, true), page(c, false))

        val plan = planBillboardDeal(listOf(b, c, d, a), published, ::fresh)

        assertEquals(
            "the deal keeps its own order - the pager's order is not this rule's to change",
            listOf("movie:b", "movie:c", "movie:d", "movie:a"),
            plan.pages.map { page -> page.key }
        )
        assertSame("b was settled: the resolved object is reused", published[1], plan.pages[0])
        assertSame("so is a, at its new position", published[0], plan.pages[3])
        assertTrue(
            "the art the viewer is looking at comes with it",
            plan.pages.all { page -> page.settled || page.backdropUrl == null }
        )
        assertEquals("only the pages that were not settled are fresh", 2, plan.unsettledCount)
        assertFalse("the deal can be published: it has a settled page", plan.hold)
    }

    @Test
    fun `the guard's never-settled page is the only one that re-resolves`() {
        // The same-pool path the guard falls through when a page never settled.
        val a = item("a")
        val c = item("c")
        val published = listOf(page(a, true), page(c, false))

        val plan = planBillboardDeal(listOf(a, c), published, ::fresh)

        assertSame("the settled page is not reseeded", published[0], plan.pages[0])
        assertNotSame(
            "the page that never settled is the one the deal exists to retry",
            published[1],
            plan.pages[1]
        )
        assertEquals(1, plan.unsettledCount)
        assertFalse(plan.hold)
    }

    @Test
    fun `a carried page never comes back unsettled`() {
        val a = item("a", "series")
        val b = item("b", "movie")
        val published = listOf(page(a, true), page(b, true))

        // Every dealt order, because a changed pool is dealt a fresh shuffle.
        listOf(
            listOf(a, b),
            listOf(b, a)
        ).forEach { dealt ->
            val plan = planBillboardDeal(dealt, published, ::fresh)
            assertEquals(
                "two settled keys in, two settled pages out (${dealt.map { it.id }})",
                2,
                plan.pages.count { page -> page.settled }
            )
            assertFalse(plan.hold)
        }
    }

    @Test
    fun `a partly new pool carries what it shares`() {
        val a = item("a")
        val fresh1 = item("fresh1")
        val fresh2 = item("fresh2")
        val published = listOf(page(a, true))

        val plan = planBillboardDeal(listOf(fresh1, a, fresh2), published, ::fresh)

        assertEquals(1, plan.pages.count { page -> page.settled })
        assertEquals(2, plan.unsettledCount)
        assertFalse("one shared settled key is enough to publish now", plan.hold)
    }

    // ── F1.3: the disjoint case is held, not published ────────────────────

    @Test
    fun `a pool that shares no settled key is held`() {
        val published = listOf(page(item("old-1"), true), page(item("old-2"), true))

        val plan = planBillboardDeal(listOf(item("new-1"), item("new-2")), published, ::fresh)

        assertTrue(
            "publishing this now would leave the hero with zero settled pages - " +
                "the disposal that dropped focus",
            plan.hold
        )
        assertEquals("and nothing in it could be carried", 2, plan.unsettledCount)
        assertEquals(
            "the held deal is still the new pool, in dealt order",
            listOf("movie:new-1", "movie:new-2"),
            plan.pages.map { page -> page.key }
        )
    }

    @Test
    fun `a shared key that never settled does not count as carried`() {
        val a = item("a")
        // The pool is on screen (its b page settled) but THIS title's page never did.
        val published = listOf(page(a, false), page(item("b"), true))

        val plan = planBillboardDeal(listOf(a, item("n1"), item("n2")), published, ::fresh)

        assertEquals(
            "an unsettled page is not a resolved object to carry",
            0,
            plan.pages.count { page -> page.settled }
        )
        assertTrue(
            "so publishing now would leave the hero with zero settled pages: held",
            plan.hold
        )
    }

    @Test
    fun `the cold start publishes immediately`() {
        val plan = planBillboardDeal(listOf(item("1"), item("2")), emptyList(), ::fresh)

        assertFalse(
            "there is no hero composed yet, so there is nothing to protect and " +
                "nothing to wait for",
            plan.hold
        )
        assertEquals(2, plan.unsettledCount)
    }

    @Test
    fun `an empty deal is never held`() {
        val published = listOf(page(item("a"), true))
        val plan = planBillboardDeal(emptyList(), published, ::fresh)
        assertTrue(plan.pages.isEmpty())
        assertFalse("an empty feed has its own branch; it is not a held deal", plan.hold)
    }

    // ── F1.2: the resolve skip ────────────────────────────────────────────

    @Test
    fun `a carried page needs no resolve`() {
        val a = item("a")
        val published = listOf(page(a, true))

        assertFalse(
            "a settled page is art the viewer is already looking at",
            billboardPageNeedsResolve(published, billboardPageKey(a))
        )
        assertTrue(
            "a page that never settled still does",
            billboardPageNeedsResolve(listOf(page(a, false)), billboardPageKey(a))
        )
        assertTrue(
            "and so does a title the published pool has never seen",
            billboardPageNeedsResolve(published, billboardPageKey(item("new")))
        )
    }
}
