package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.reporting.CwHistoryDiagnostics
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec 2026-12-29 ghost-card fix (Batches A/B): completed shows must not print
 * their last watched episode as "Next Up".
 */
class CwGhostCardVerdictTest {

    @Test
    fun `tt and tmdb twin parents resolve to one show verdict`() {
        val tt = cwStrongKey("tt1234567")
        val tmdb = cwStrongKey("tmdb:98765")
        assertEquals("parent:series:tt1234567", tt)
        assertEquals("parent:series:tmdb:98765", tmdb)

        val ledger = CwCaughtUpLedger()
        ledger.record(
            CaughtUpEvidence(
                source = "simkl-tally",
                idKeys = cwStrongKeysForShow("tt1234567", 98765),
                watchedCount = 10,
                totalCount = 12,
                notAiredCount = 2
            )
        )
        val byTmdb = ledger.verdict(cwStrongKeys("tmdb:98765"))
        assertTrue(byTmdb.caughtUp)
        assertTrue(byTmdb.unairedComing == false)
        assertEquals("caught-up:simkl-tally", byTmdb.label)
    }

    @Test
    fun `anaired coming exemption keeps caught up for CW and flags upcoming`() {
        val verdict = sharedCaughtUpVerdict(
            identityKeys = cwStrongKeys("tt100"),
            evidence = listOf(
                CaughtUpEvidence(
                    source = "simkl-tally",
                    idKeys = cwStrongKeys("tt100"),
                    watchedCount = 8,
                    totalCount = 10,
                    notAiredCount = 2
                )
            ),
            nextEpisodeIsUnaired = true
        )
        assertTrue(
            "all aired episodes watched with unaired coming is still caught up",
            verdict.caughtUp
        )
        assertTrue("and the unaired next is flagged for Upcoming", verdict.unairedComing)
    }

    @Test
    fun `trakt completed catches a show even when its episode set has gaps`() {
        val verdict = sharedCaughtUpVerdict(
            identityKeys = cwStrongKeys("tt200"),
            evidence = listOf(
                CaughtUpEvidence(
                    source = "trakt-completed",
                    idKeys = cwStrongKeys("tt200"),
                    watchedEpisodes = setOf(1 to 1, 1 to 10),
                    traktCompleted = true
                )
            ),
            target = 1 to 10
        )
        assertTrue(verdict.caughtUp)
        assertEquals("caught-up:trakt-completed", verdict.label)
    }

    @Test
    fun `finale episode evidence catches up even with null totals`() {
        val verdict = sharedCaughtUpVerdict(
            identityKeys = cwStrongKeys("tt300"),
            evidence = listOf(
                CaughtUpEvidence(
                    source = "bingecat-episodes",
                    idKeys = cwStrongKeys("tt300"),
                    watchedEpisodes = setOf(1 to 1, 1 to 2, 2 to 1, 2 to 2),
                    finaleWatched = true
                )
            ),
            lastAired = 2 to 2
        )
        assertTrue(verdict.caughtUp)
        assertEquals("caught-up:bingecat-episodes-finale", verdict.label)
    }

    @Test
    fun `incomplete legs answer unknown and never caught up`() {
        val verdict = sharedCaughtUpVerdict(
            identityKeys = cwStrongKeys("tt400"),
            evidence = listOf(
                CaughtUpEvidence(
                    source = "trakt-episodes",
                    idKeys = cwStrongKeys("tt400"),
                    watchedEpisodes = setOf(1 to 1),
                    incompleteLegs = setOf("mdblist", "bingecat")
                )
            ),
            target = 1 to 2,
            lastAired = 1 to 2
        )
        assertTrue(verdict.unknown)
        assertTrue(verdict.incompleteLegs.contains("mdblist"))
        assertTrue(verdict.incompleteLegs.contains("bingecat"))
        assertEquals(
            "unknown:incomplete-legs:bingecat+mdblist",
            verdict.label
        )
    }

    @Test
    fun `null totals are not proof that an episode is unwatched`() {
        val verdict = sharedCaughtUpVerdict(
            identityKeys = cwStrongKeys("tt500"),
            evidence = emptyList(),
            target = 1 to 5,
            lastAired = null,
            totalAired = null,
            watchedAired = null
        )
        assertTrue(verdict.unknown)
        assertEquals("null-totals", verdict.reason)
    }

    @Test
    fun `a genuine next episode stays not caught up every leg`() {
        val evidence = listOf(
            CaughtUpEvidence(
                source = "trakt-episodes",
                idKeys = cwStrongKeys("tt600"),
                watchedEpisodes = setOf(1 to 1, 1 to 2)
            ),
            CaughtUpEvidence(
                source = "mdblist-episodes",
                idKeys = cwStrongKeys("tt600"),
                watchedEpisodes = setOf(1 to 1, 1 to 2)
            )
        )
        val verdict = sharedCaughtUpVerdict(
            identityKeys = cwStrongKeys("tt600"),
            evidence = evidence,
            target = 1 to 3,
            lastAired = 1 to 4,
            totalAired = 4,
            watchedAired = 2
        )
        assertEquals(CaughtUpVerdictState.NOT_CAUGHT_UP, verdict.state)
        assertFalse(verdict.caughtUp)
        assertFalse(verdict.unknown)
    }

    @Test
    fun `a watched hint pair is caught up by the furthest pair`() {
        val verdict = sharedCaughtUpVerdict(
            identityKeys = cwStrongKeys("tt700"),
            evidence = listOf(
                CaughtUpEvidence(
                    source = "trakt-episodes",
                    idKeys = cwStrongKeys("tt700"),
                    watchedEpisodes = setOf(1 to 1, 1 to 8)
                )
            ),
            target = 1 to 8,
            lastAired = 1 to 10
        )
        assertTrue(verdict.caughtUp)
        assertEquals("caught-up:trakt-episodes", verdict.label)
    }

    @Test
    fun `field fixtures completed shows produce no CW card`() {
        // Trakt full history poured while Simkl/MDBList parked and BingeCat
        // refused: all five fixture shows are completed/incomplete, so the
        // shared verdict must answer caught up or unknown (both drop CW cards).
        val fixtures = listOf(
            "Hazardous History" to true,
            "Bookie" to true,
            "Stick" to true,
            "Line of Fire" to true,
            "Harry Potter" to false
        )
        fixtures.forEach { (title, completed) ->
            val keys = cwStrongKeys("tmdb:${title.hashCode()}")
            val evidence = buildList {
                add(
                    CaughtUpEvidence(
                        source = "trakt-episodes",
                        idKeys = keys,
                        watchedEpisodes = setOf(1 to 1, 1 to 2, 1 to 3),
                        traktCompleted = completed,
                        incompleteLegs = if (completed) emptySet() else setOf("bingecat")
                    )
                )
            }
            val verdict = sharedCaughtUpVerdict(
                identityKeys = keys,
                evidence = evidence,
                target = 1 to 3,
                lastAired = 1 to 3,
                totalAired = 3,
                watchedAired = 3
            )
            assertTrue("$title must not produce a CW card", verdict.caughtUp || verdict.unknown)
        }
    }

    @Test
    fun `cw-card diagnostics carry counts verdict source incomplete legs and veto`() {
        CwHistoryDiagnostics.clearCards()
        CwHistoryDiagnostics.recordCard(
            leg = "trakt",
            cardId = "trakt:next:tt123",
            season = 1,
            episode = 10,
            pairSource = "veto",
            frontier = "vetoed:caught-up-trakt-completed",
            watched = 10,
            total = 10,
            cwVerdict = "caught-up:trakt-completed",
            incompleteLegs = setOf("mdblist", "bingecat"),
            veto = "caught-up-finale"
        )
        val line = CwHistoryDiagnostics.lines().first { it.startsWith("cw-card:") }
        assertTrue(line.contains("leg=trakt"))
        assertTrue(line.contains("pair=S1E10"))
        assertTrue(line.contains("watched=10"))
        assertTrue(line.contains("total=10"))
        assertTrue(line.contains("verdict=caught-up:trakt-completed"))
        assertTrue(line.contains("incomplete=bingecat+mdblist"))
        assertTrue(line.contains("veto=caught-up-finale"))
    }

    @Test
    fun `source contracts keep shared verdict and fail closed drops wired`() {
        val vm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val resolver = vm.substringAfter(
            "private suspend fun resolveSeriesTargetFromSharedWatchedState("
        )
        val trackerBuilder = vm
            .substringAfter("private suspend fun buildTrackerNextEpisodeUpNextItem(")
            .substringBefore("private suspend fun buildSimklUpNextItem(")

        assertTrue(
            "A2: the resolver never falls through to the hint/furthest pair",
            !resolver.contains("if (countingFromWalk) 0 else null")
        )
        assertTrue(
            "A1: the resolver consumes the shared verdict",
            resolver.contains("cwCaughtUpLedger.verdict(")
        )
        assertTrue(
            "A2/A3: tracker builder drops zero-remaining and unknown states",
            trackerBuilder.contains("resolvedTarget.episodesRemaining == 0") &&
                trackerBuilder.contains("postVerdict.unknown")
        )
        assertTrue(
            "B1: tracker builder records cw-card/veto diagnostics with incomplete legs",
            trackerBuilder.contains("recordCwCardVeto(") &&
                trackerBuilder.contains("validateAndRecordCwCard(")
        )
        assertTrue(
            "B2: kept local advance reaches the paste with counts",
            vm.contains("leg = \"local-advance\"") &&
                vm.contains("pairSource = \"kept-advance\"") &&
                vm.contains("watched = resolved.episodesWatched")
        )
        assertTrue(
            "A4: local fallback walk skips the watched set",
            vm.contains("parseEpisodeKey(key)") &&
                vm.contains("if (pair in trackerWatchedEpisodes)")
        )
        assertTrue(
            "A5: parked MDBList/Simkl/BingeCat are failures, not empty successes",
            source("com/kennyb1201/kbstream/data/mdblist/MdbListClient.kt")
                .contains("MDBList playback did not answer") &&
                source("com/kennyb1201/kbstream/data/simkl/SimklRepository.kt")
                    .contains("throwWhenParkedWithoutAnswer") &&
                vm.contains("BingeCat history:read scope refused")
        )
    }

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
}
