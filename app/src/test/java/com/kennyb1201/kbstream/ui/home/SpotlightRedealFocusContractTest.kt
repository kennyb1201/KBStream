package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A re-deal never disposes the Spotlight hero (spec 2026-11-30, F1), read out of
 * the sources because the dealer needs a ViewModel, a profile, a repository and
 * a network - the same reason this tree's other Home contracts read the source.
 *
 * The rule itself is asserted as behaviour in [BillboardDealCarryForwardTest].
 * What this pins is that the ViewModel APPLIES it, in the four places that can
 * silently regress:
 *
 *  - the deal is seeded from [planBillboardDeal] instead of reseeding every page
 *    unsettled (the line whose absence is the whole bug);
 *  - a carried page is not resolved again;
 *  - a disjoint deal is held and published only when it has a settled page;
 *  - the hold is cleared wherever the pool is cleared.
 *
 * And that the two things the fix must NOT lean on are still untouched: the
 * hero's cold-start gate and the first-settle claim (SpotlightHome), and the
 * same-pool skip guard.
 */
class SpotlightRedealFocusContractTest {

    private val home by lazy { source(VIEW_MODEL) }
    private val spotlight by lazy { source(SPOTLIGHT_HOME) }
    private val trace by lazy { source(DIAG_TRACE) }

    /** The dealer, to the resolve pass it now hands off to. */
    private val publish by lazy {
        home.substringAfter("private fun publishBillboardPool(")
            .substringBefore("private fun resolveDealPages(")
    }

    /** The per-page resolve pass, to the two publish helpers it calls. */
    private val resolve by lazy {
        home.substringAfter("private fun resolveDealPages(")
            .substringBefore("private fun publishResolvedPage(")
    }

    private val heldPublish by lazy {
        home.substringAfter("private fun publishHeldPage(")
            .substringBefore("private fun rewalkEmptyBillboard(")
    }

    // ── F1.1: the deal is seeded by the carry-forward rule ────────────────

    @Test
    fun `the deal is seeded by the carry-forward rule, not page by page`() {
        assertTrue(
            "the rule decides the deal: settled pages carried, new ones fresh",
            publish.contains("val plan = planBillboardDeal(")
        )
        assertTrue(
            "and the plan's pages are what gets published",
            publish.contains("_billboardPages.value = plan.pages")
        )
        assertFalse(
            "the old seeding - every page of the deal reseeded unsettled - is " +
                "exactly the zero-settled state that disposed the hero",
            publish.contains("_billboardPages.value = dealt.map")
        )
        assertEquals(
            "one assignment to the published pool on this path: a second one " +
                "would be a way to unsettle it again",
            1,
            publish.split("_billboardPages.value = ").size - 1
        )
    }

    @Test
    fun `the same-pool skip guard and its trace are untouched`() {
        assertTrue(
            "the guard still skips a same-pool feed while it is working or settled",
            publish.contains("val stillWorking = billboardResolveJob?.isActive == true") &&
                publish.contains("if (stillWorking || settledNow == currentKeys.size) {")
        )
        assertTrue(
            "and still says so, which is how a paste tells a skip from a deal",
            publish.contains("SpotlightDiagTrace.billboardDealSkipped(")
        )
    }

    // ── F1.2: a carried page is not resolved again ────────────────────────

    @Test
    fun `a carried page is skipped before it takes a resolve permit`() {
        val skip = resolve.indexOf("billboardPageNeedsResolve(")
        val permit = resolve.indexOf("billboardResolveSemaphore")
        assertTrue("the skip is in the per-page coroutine", skip >= 0)
        assertTrue("and ahead of the network", permit > skip)
        assertTrue(
            "it returns before the permit, so a carried page costs no request",
            resolve.substring(skip, permit).contains("return@launch")
        )
        assertTrue(
            "the stagger is still per PAGE INDEX, so the cadence of the pages " +
                "that do resolve is unchanged",
            resolve.contains("orderedPages.forEachIndexed { index, page ->") &&
                resolve.contains("index * BILLBOARD_RESOLVE_STAGGER_MS")
        )
    }

    // ── F1.3: the disjoint deal is held, then published whole ─────────────

    @Test
    fun `a deal with nothing to carry is staged instead of published`() {
        assertTrue(
            "the dealer branches on the plan's hold",
            publish.contains("if (plan.hold) {")
        )
        assertTrue(
            "and stages the deal's pages rather than the published pool",
            publish.contains("billboardPendingPages.value = plan.pages")
        )
        assertTrue(
            "the hold is traced, so a paste can tell a staged pool from a skipped one",
            publish.contains("SpotlightDiagTrace.billboardDealHeld(")
        )
        assertEquals(
            "one call site: the hold is decided in the dealer, not scattered",
            1,
            publish.split("SpotlightDiagTrace.billboardDealHeld(").size - 1
        )
        assertTrue(
            "the entry hold is answered only by the published path - a staged deal " +
                "has not reached the hero",
            publish.indexOf("billboardDealHeld(") <
                publish.indexOf("_billboardReady.value = dealt.isNotEmpty()")
        )
    }

    @Test
    fun `the held pool is published only once it has a settled page`() {
        assertTrue(
            "the settle writes the held list",
            heldPublish.contains("val pending = billboardPendingPages.value") &&
                heldPublish.contains("if (page.key == key) resolved else page")
        )
        assertTrue(
            "and the publication is gated on a settled page and is one-shot",
            heldPublish.contains("if (!billboardHeldPublished && updated.any { it.settled }) {")
        )
        val guard = heldPublish.indexOf("if (!billboardHeldPublished && updated.any { it.settled }) {")
        val assignment = heldPublish.indexOf("_billboardPages.value = updated")
        assertTrue("the guard runs before the assignment", guard >= 0 && guard < assignment)
        assertTrue(
            "the settle line comes after the deal line it belongs to",
            heldPublish.indexOf("billboardDealt(updated.size, poolSize,") <
                heldPublish.indexOf("billboardPageResolved(")
        )
        assertTrue(
            "a page that lands after the hold was published goes into the live " +
                "pool, and only while the key is still there",
            heldPublish.substringBefore("val updated = pending.map").let { afterPublish ->
                afterPublish.contains("_billboardPages.value.any { page -> page.key == key }") &&
                    afterPublish.contains("publishResolvedPage(key, resolved)")
            }
        )
        assertTrue(
            "the new pool becomes the published one here, so the deal's line is here too",
            heldPublish.contains("billboardPoolFor = billboardPendingFor") &&
                heldPublish.contains("SpotlightDiagTrace.billboardDealt(updated.size, poolSize,")
        )
        assertTrue(
            "…and readiness, because the published list now has a settled page",
            heldPublish.contains("_billboardReady.value = true")
        )
    }

    @Test
    fun `a held deal cannot outlive the pool it belongs to`() {
        assertTrue(
            "the hold has its own field beside the requested pool",
            home.contains("private val billboardPendingPages = MutableStateFlow<List<BillboardPage>?>(null)")
        )
        assertTrue(
            "clearing the billboard clears the hold",
            home.substringAfter("fun clearBillboard(").let { clear ->
                clear.substringBefore("fun resolveBillboard(").contains("billboardPendingPages.value = null")
            }
        )
        assertTrue(
            "so does a profile switch, which cancels the pool job for the same reason",
            home.split("billboardPendingPages.value = null").size - 1 >= 3
        )
        assertTrue(
            "and every new deal starts from a clean hold",
            home.contains("billboardHeldPublished = false")
        )
    }

    @Test
    fun `the hold is traced`() {
        assertTrue(
            "one new trace call beside billboardDealt",
            trace.contains("fun billboardDealHeld(pages: Int, pool: Int, epoch: Int)")
        )
        assertTrue(
            "it names the pages, the pool and the epoch, like the deal it stands in for",
            trace.substringAfter("fun billboardDealHeld(")
                .substringBefore("}")
                .let { body ->
                    body.contains("pages") && body.contains("pool") && body.contains("epoch")
                }
        )
    }

    // ── the hero side is untouched ────────────────────────────────────────

    @Test
    fun `the hero still gates on a settled page and claims once`() {
        assertTrue(
            "the cold-start gate is unchanged: no settled page, no hero",
            spotlight.contains("if (!billboardEnabled || pages.none { page -> page.settled }) {")
        )
        assertTrue(
            "and the first-settle claim is still the bounded retry it was",
            spotlight.contains("firstPillFocus.requestFocus()") &&
                spotlight.contains("while (!landed && frames < SPOTLIGHT_CLAIM_RETRY_FRAMES)")
        )
        assertTrue(
            "the claim budget is the pinned 12 frames",
            spotlight.contains("SPOTLIGHT_CLAIM_RETRY_FRAMES = 12")
        )
        assertTrue(
            "the claim effect still sits BELOW the gate, which is what makes a " +
                "disposal drop focus at all",
            spotlight.indexOf("pages.none { page -> page.settled }") <
                spotlight.indexOf("firstPillFocus.requestFocus()")
        )
    }

    // ── test plumbing ─────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(findMainSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val SPOTLIGHT_HOME = "com/kennyb1201/kbstream/ui/home/SpotlightHome.kt"
        const val DIAG_TRACE = "com/kennyb1201/kbstream/data/reporting/SpotlightDiagTrace.kt"
    }
}
