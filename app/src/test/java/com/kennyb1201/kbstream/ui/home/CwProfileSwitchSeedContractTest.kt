package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A profile switch must not let the outgoing CW pass outlive the switch, and the
 * new pass must not re-seed its feed slots from the rail the outgoing profile
 * left behind (spec 2026-11-29).
 *
 * At the tip this spec was written against, the switch emptied `_upNext` but
 * never bumped `upNextRequestVersion`, so every `isLatestUpNextRequest` gate kept
 * passing for the outgoing pass until the new profile's Room re-subscribe crossed
 * the debounce and `collectLatest` cancelled it. In that window the old pass
 * republished the cards of the profile being left over the emptied rail, and the
 * new pass built `ContinueWatchingArrivals(previousTrackerCards = ...)` from
 * whatever was on the rail - which knows no profile, because an [UpNextItem]
 * carries none. A Failed feed then preserved the contamination, every later
 * refresh re-seeded it, and it survived until an app reset.
 *
 * None of that wiring can be exercised without a TV, so it is asserted from the
 * source, in the [ResumeSuppressionTrackerSnapshotContractTest] style: the switch
 * turn bumps the version before it empties the rail, the seed is gated on the
 * sidecar that records which profile published those cards, the sidecar is
 * written in exactly two places, and the pass records what it was handed.
 */
class CwProfileSwitchSeedContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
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

    private val viewModel: String by lazy {
        val file =
            File(
                sourceRoot,
                "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
            )
        assertTrue("source missing: $file", file.isFile)
        file.readText()
    }

    /** The source from [header] up to (not including) [stopAt]. */
    private fun body(header: String, stopAt: String): String {
        val start = viewModel.indexOf(header)
        assertTrue("$header must exist", start >= 0)
        val end = viewModel.indexOf(stopAt, start)
        assertTrue("$stopAt must follow $header", end > start)
        return viewModel.substring(start, end)
    }

    // ── F1: the switch turn invalidates the pass ────────────────────────────

    @Test
    fun `the switch turn bumps the CW request version before it empties the rail`() {
        val switch =
            body(
                "private fun beginProfileSwitchTurn(",
                "private fun observeAddonChanges()"
            )

        val bump = switch.indexOf("invalidateUpNextRequestsNow()")
        assertTrue(
            "A1: the switch turn must invalidate the outgoing CW pass in the clear turn",
            bump >= 0
        )

        val empty = switch.indexOf("_upNext.value = emptyList()")
        assertTrue("the switch turn must still empty the rail", empty > bump)

        assertTrue(
            "the bump belongs beside the other epoch bumps, so the three read together",
            switch.indexOf("upcomingBuildEpoch += 1") in 0 until bump
        )

        assertTrue(
            "the suspend bump still exists for the next-pass version",
            viewModel.contains("private suspend fun invalidateUpNextRequests(): Long") &&
                viewModel.contains("private fun invalidateUpNextRequestsNow(): Long") &&
                viewModel.contains(
                    "private suspend fun nextUpNextRequestVersion(): Long =\n" +
                        "        invalidateUpNextRequests()"
                )
        )
    }

    // ── F2: the seed is gated on the profile that built the rail ────────────

    @Test
    fun `the seed is handed nothing when the rail's cards came from another profile`() {
        val seed =
            body(
                "private fun previousSimklUpNextItems(",
                "private fun publishUpNext("
            )

        assertTrue(
            "the seed must be told which profile the pass was resolved for",
            seed.contains("passProfileId: String?")
        )
        assertTrue(
            "and compare it with the profile that published the rail's cards",
            seed.contains("upNextTrackerProfileId == passProfileId")
        )
        assertTrue(
            "a different profile must seed nothing - that is what stops the carryover " +
                "preserving the outgoing profile's cards through a failed feed",
            seed.contains("emptyList()")
        )
    }

    @Test
    fun `the sidecar is stamped by the publisher and reset by the switch, nowhere else`() {
        val assignments =
            Regex("upNextTrackerProfileId\\s*=\\s*(?:passProfileId|null)")
                .findAll(viewModel)
                .map { it.value }
                .toList()

        assertEquals(
            "exactly two writes: the publish stamp and the switch-turn reset",
            2,
            assignments.size
        )
        assertTrue(
            "the publisher must record which profile built the cards",
            assignments.any { it.endsWith("passProfileId") }
        )
        assertTrue(
            "the switch turn must reset it, because the rail it described is emptied",
            assignments.any { it.endsWith("null") }
        )

        val instantSeed =
            body(
                "private suspend fun seedUpNextFromHistory(",
                "// ── The CW load's trace"
            )
        assertTrue(
            "the instant seed stamps ownership with the active profile it seeded for",
            instantSeed.contains("upNextTrackerProfileId = activeCwProfileId()")
        )
        assertFalse(
            "and never with a pass profile it did not build for",
            instantSeed.contains("upNextTrackerProfileId = passProfileId")
        )
        val completionDrop =
            body(
                "ContinueWatchingRefreshBus.requests.collect {",
                "refreshUpNext()"
            )
        assertTrue(
            "the completion path removes cards and adds none",
            completionDrop.contains("dropJustCompletedTrackerCards(")
        )
        assertFalse(
            "so it must not touch the sidecar either",
            completionDrop.contains("upNextTrackerProfileId")
        )
    }

    @Test
    fun `the pass carries its own profile id into the seed and the publisher`() {
        assertTrue(
            "A3: the profile-keyed outer flow must carry the profile the history " +
                "flow was resolved for and cancel the outgoing pass",
            viewModel.contains(".map { profile -> profile?.id }") &&
                viewModel.contains(".flatMapLatest { passProfileId ->")
        )
        assertTrue(
            "and the history rows must travel with it past the debounce",
            viewModel.contains("cwMergeFingerprint(passProfileId, trigger, rows, stamp)")
        )
        assertTrue(
            "the seed input must be the gated call, not the whole rail",
            viewModel.contains(
                "val seedCards =\n" +
                    "                        previousSimklUpNextItems(passProfileId)"
            )
        )
        assertTrue(
            "the arrivals must be handed that gated list - plus the last " +
                "launch's stored advance cards (2026-12-02), which are the same " +
                "profile's by construction (the store is keyed by it)",
            viewModel.contains("previousTrackerCards = seedCards + snapshotAdvance,")
        )
        assertTrue(
            "the publisher must stamp the pass's profile, not a fresh manager read",
            // The publish goes through the arrivals' callback now (spec
            // 2026-12-11), still under the request's own guard and still stamped
            // with the pass's profile.
            viewModel.contains("publishUpNext(items, passProfileId, source)") &&
                viewModel.contains("if (isLatestUpNextRequest(requestVersion)) {")
        )
        assertFalse(
            "every caller must name its profile - the ungated seed is the bug",
            viewModel.contains("previousSimklUpNextItems()")
        )
    }

    // ── F3: the seed decision is in the trace ───────────────────────────────

    @Test
    fun `the pass records what it seeded and whether the rail was its own`() {
        val note =
            body(
                "private fun noteCwSeed(",
                "private fun previousSimklUpNextItems("
            )

        assertTrue("the line must name the seed", note.contains("\"seed profile="))
        assertTrue("and the profile match verdict", note.contains("match="))
        listOf(
            "simkl=",
            "mdblist=",
            "trakt=",
            "bingecat=",
            "anilist=",
            "kitsu=",
            "nextup="
        ).forEach { label ->
            assertTrue("the seed line must count $label", note.contains(label))
        }

        val seedCards = viewModel.indexOf("val seedCards =")
        val arrivals = viewModel.indexOf("val arrivals =\n                        ContinueWatchingArrivals(")
        // Rewritten 2026-12-02: the line now counts what the arrivals were
        // actually handed, which includes the stored advance cards.
        val emitted = viewModel.indexOf("noteCwSeed(seedCards + snapshotAdvance, passProfileId)")

        assertTrue("the seed list must be captured before the arrivals", seedCards in 0 until arrivals)
        assertTrue(
            "the note must be emitted after the arrivals are constructed",
            emitted > arrivals
        )
    }
}
