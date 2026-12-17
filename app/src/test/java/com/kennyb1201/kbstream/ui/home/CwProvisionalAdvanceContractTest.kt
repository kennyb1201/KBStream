package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The transient ghost Continue Watching card (spec 2026-12-10).
 *
 * Reported on build 0.9.773: "cw ghost cards are back cw was working perfectly
 * til this build", then "they went away after a min or two". The card that does
 * that is a CARRIED `nextup:` advance card: the slot seeds from the previous
 * rail (and, on a cold start, from the last launch's stored set) so the local
 * half paints first, and nothing asked whether the evidence already in hand
 * proved it stale. The predicate's behaviour is pinned in
 * [ProvisionalAdvanceCardTest]; what cannot be pinned there is the WIRING, and
 * the wiring is the fix:
 *
 *  1. **F1** - the seeded cards are MARKED provisional, the mark is cleared by
 *     the walk's own answer, and a failed walk leaves the mark (and the cards)
 *     exactly where they were.
 *  2. **F2** - the mark is what the publish path's evidence gate looks for, and
 *     the gate runs before the tracker cards' rule and before any publish.
 *  3. **F4** - the counts ride the `nextupSlot` line, so a paste can say how
 *     many cards were carried and how many the gate withheld.
 */
class CwProvisionalAdvanceContractTest {

    private val arrivalsSource by lazy {
        source("com/kennyb1201/kbstream/ui/home/ContinueWatchingArrivals.kt")
    }
    private val viewModel by lazy {
        source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    }
    private val rules by lazy {
        source("com/kennyb1201/kbstream/ui/home/HomeUpNext.kt")
    }

    // ── F1: the mark ──────────────────────────────────────────────────────

    @Test
    fun `the slot marks what it carries, and the walk's answer clears it`() {
        assertTrue(
            "a seeded advance card is carried as provisional",
            arrivalsSource.contains(
                "localAdvance = localAdvance + card.copy(advanceProvisional = true)"
            )
        )
        assertTrue(
            "the fresh answer is not provisional, even if a card reached it " +
                "wearing the mark",
            arrivalsSource.contains(
                "localAdvance = items.map { card -> card.copy(advanceProvisional = false) }"
            )
        )
        assertTrue(
            "a failed walk never calls arriveLocalAdvance (no answer is not an " +
                "empty answer), so the carried cards stay",
            viewModel.contains("advanceAnswered = freshNextUp != null")
        )
        assertTrue(
            "the mark is the model's, defaults off, and every other builder is " +
                "therefore unaffected",
            rules.contains("val advanceProvisional: Boolean = false")
        )
    }

    @Test
    fun `the build's own count of carried cards is reported`() {
        assertTrue(
            "the slot counts what it carried into the wait",
            arrivalsSource.contains("provisionalAdvanceCount = localAdvance.size") &&
                arrivalsSource.contains("val localAdvanceProvisionalCount: Int")
        )
    }

    // ── F2: the gate ──────────────────────────────────────────────────────

    @Test
    fun `the evidence gate runs before the tracker rule and before any publish`() {
        val drop = body(
            "private suspend fun dropJustCompletedTrackerCards(",
            "/**\n     * The tracker feeds' own \"nothing left to watch\" verdict"
        )

        val gateAt = drop.indexOf("val provisionalSafe = dropHeldAdvanceCards(items, completedRowsSnapshot)")
        val trackerOnlyAt = drop.indexOf("if (provisionalSafe.none { item -> isTrackerSourcedCard(item) })")

        assertTrue("the carried cards are weighed at all", gateAt >= 0)
        assertTrue(
            "and BEFORE the tracker-only early return, which cannot see them",
            trackerOnlyAt > gateAt
        )
        assertTrue(
            "every later decision is made on the surviving list",
            drop.contains("caughtUpShowKeysFor(provisionalSafe)") &&
                drop.contains("                provisionalSafe,\n                completedRowList,")
        )
        assertTrue(
            "the gate is per card: a held card leaves, an unaired one stays for " +
                "Upcoming's leg (a)",
            viewModel.contains("val provisional = items.filter { item -> item.advanceProvisional }") &&
                viewModel.contains("ProvisionalAdvanceHold.UNAIRED,\n                null -> false")
        )
        assertTrue(
            "and the evidence reads are reached once per build, not once per publish",
            viewModel.contains("cwProvisionalHolds\n            ?.takeIf { entry -> entry.first == key }") &&
                viewModel.contains("cwProvisionalHolds = null") &&
                viewModel.contains("cwHeldProvisionalAdvance.clear()")
        )
    }

    @Test
    fun `the gate reads the same evidence the tracker rule reads`() {
        val gate = body(
            "private suspend fun provisionalAdvanceHolds(",
            "/** Records this build's held carried cards"
        )

        assertTrue(
            "this device's own completed rows",
            gate.contains("historyDao.getRecentlyCompletedWithoutResume(") &&
                gate.contains("historyDao.getCompletedSeriesRows()")
        )
        assertTrue(
            "the one mark builder, and the one caught-up read",
            gate.contains("completedTargetMarks(") &&
                gate.contains("caughtUpShowKeysFor(provisional, includeCarriedAdvance = true)")
        )
        assertFalse(
            "no new network fan-out, no second walk: the evidence is already here",
            gate.contains("loadLocalNextUpItems(") ||
                gate.contains("tmdbRepository.fetchEnrichedMeta") ||
                gate.contains("watchedStatusRepository.isWatched(")
        )
    }

    // ── F4: the trace ─────────────────────────────────────────────────────

    @Test
    fun `the slot line reports carried, held, and the split`() {
        assertTrue(
            "the line carries both numbers",
            viewModel.contains(
                "\"provisional=\${arrivals.localAdvanceProvisionalCount} \" +\n" +
                    "                                \"held=\${cwHeldProvisionalAdvance.size}\""
            )
        )
        listOf("heldCompleted=", "heldCaughtUp=", "heldUnaired=").forEach { label ->
            assertTrue("the split names $label", viewModel.contains(label))
        }
        assertTrue(
            "the split is printed only when something was held",
            viewModel.contains("if (cwHeldProvisionalAdvance.isEmpty()) {")
        )
        assertTrue(
            "seeded/replaced stay on the line",
            viewModel.contains("\"nextupSlot seeded=\${arrivals.localAdvanceSeededCount} \"")
        )
    }

    // ── The mark is not a drawn property ──────────────────────────────────

    @Test
    fun `a mark flip alone does not republish the rail`() {
        val fingerprint =
            source("com/kennyb1201/kbstream/ui/home/CwCardFingerprint.kt")

        assertTrue(
            "the provisional mark is dropped with the ordering clock, so the " +
                "walk clearing it is not a publish the rail needs",
            fingerprint.contains("recencyTimestamp = 0L,\n                advanceProvisional = false")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun body(start: String, end: String): String {
        val from = viewModel.indexOf(start)
        assertTrue("missing: $start", from >= 0)
        val to = viewModel.indexOf(end, from + start.length)
        assertTrue("missing end: $end", to > from)
        return viewModel.substring(from, to)
    }
}
