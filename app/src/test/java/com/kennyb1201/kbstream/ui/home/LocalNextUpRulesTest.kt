package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.history.CompletedSeriesRow
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Continue Watching's local "next up" selection. The rail is built one show at
 * a time, but WHICH shows become candidates — and in what order — is this
 * pure rule, so it can be pinned without a database or a network.
 */
class LocalNextUpRulesTest {

    private fun row(
        id: String,
        parentId: String,
        completedAt: Long?,
        updatedAt: Long = completedAt ?: 0L
    ) = CompletedSeriesRow(
        id = id,
        parentId = parentId,
        type = "series",
        name = id,
        season = null,
        episode = null,
        completedAt = completedAt,
        updatedAt = updatedAt
    )

    @Test
    fun `one candidate per show, and the newest completion wins`() {
        val result = selectLocalNextUpCandidates(
            completedRows = listOf(
                row("e1", "tt1", completedAt = 100),
                row("e2", "tt1", completedAt = 300),
                row("e3", "tt2", completedAt = 200)
            ),
            representedIdentifiers = emptySet(),
            max = 10
        )

        assertEquals(listOf("tt1", "tt2"), result.map { it.first })
        assertEquals("e2", result.first().second.id)
    }

    @Test
    fun `newest completion sorts first across shows`() {
        val result = selectLocalNextUpCandidates(
            completedRows = listOf(
                row("a", "tt1", completedAt = 10),
                row("b", "tt2", completedAt = 50),
                row("c", "tt3", completedAt = 30)
            ),
            representedIdentifiers = emptySet(),
            max = 10
        )

        assertEquals(listOf("tt2", "tt3", "tt1"), result.map { it.first })
    }

    @Test
    fun `a show already on the rail is skipped, matching id forms`() {
        // "tmdb:123" and "123" are the same show to the dedupe rule.
        val result = selectLocalNextUpCandidates(
            completedRows = listOf(
                row("a", "tmdb:123", completedAt = 10),
                row("b", "tt9", completedAt = 20)
            ),
            representedIdentifiers = setOf("123"),
            max = 10
        )

        assertEquals(listOf("tt9"), result.map { it.first })
    }

    @Test
    fun `a blank parent id falls back to the row id`() {
        val result = selectLocalNextUpCandidates(
            completedRows = listOf(
                row("alpha", "  ", completedAt = 10),
                row("beta", "", completedAt = 20)
            ),
            representedIdentifiers = emptySet(),
            max = 10
        )

        assertEquals(setOf("alpha", "beta"), result.map { it.first }.toSet())
    }

    @Test
    fun `an unbounded max keeps every show, newest first`() {
        // Spec 2026-11-29: the walk passes Int.MAX_VALUE, so the rail's local
        // half is the whole history. The field case: Lethal Weapon S1E6 finished
        // a couple of days ago, no resume row, and it aged out of the 25 newest
        // completions - a show that did nothing wrong.
        val rows =
            (1..120).map { index ->
                row("e$index", "tt$index", completedAt = index.toLong())
            }
        val result =
            selectLocalNextUpCandidates(
                completedRows = rows,
                representedIdentifiers = emptySet(),
                max = Int.MAX_VALUE
            )

        assertEquals(
            "every show is a candidate, not the newest 25",
            120,
            result.size
        )
        assertEquals(
            "and the order is unchanged: newest completion first, all the way " +
                "down to the oldest",
            "tt120",
            result.first().first
        )
        assertEquals("tt1", result.last().first)
        assertTrue(
            "the show that commissioned it - finished days ago, still there",
            result.map { it.first }.contains("tt117")
        )
    }

    @Test
    fun `the cap keeps the newest shows`() {
        val result = selectLocalNextUpCandidates(
            completedRows = listOf(
                row("a", "tt1", completedAt = 10),
                row("b", "tt2", completedAt = 20),
                row("c", "tt3", completedAt = 30)
            ),
            representedIdentifiers = emptySet(),
            max = 2
        )

        assertEquals(listOf("tt3", "tt2"), result.map { it.first })
    }

    @Test
    fun `a row with no completion time falls back to its updated time`() {
        val result = selectLocalNextUpCandidates(
            completedRows = listOf(
                row("a", "tt1", completedAt = null, updatedAt = 5),
                row("b", "tt2", completedAt = null, updatedAt = 99)
            ),
            representedIdentifiers = emptySet(),
            max = 10
        )

        assertEquals(listOf("tt2", "tt1"), result.map { it.first })
    }

    private fun resumeRow(
        id: String,
        parentId: String,
        season: Int?,
        episode: Int?,
        touchedAt: Long
    ) = WatchHistoryEntity(
        id = id,
        parentId = parentId,
        type = "series",
        name = parentId,
        poster = null,
        streamUrl = null,
        season = season,
        episode = episode,
        positionMs = 60_000L,
        durationMs = 1_000_000L,
        updatedAt = touchedAt,
        isCompleted = false,
        completedAt = null
    )

    private fun completedRow(
        id: String,
        parentId: String,
        season: Int?,
        episode: Int?,
        completedAt: Long
    ) = CompletedSeriesRow(
        id = id,
        parentId = parentId,
        type = "series",
        name = parentId,
        season = season,
        episode = episode,
        completedAt = completedAt,
        updatedAt = completedAt
    )

    @Test
    fun `a resume row overtaken by a later episode is superseded`() {
        // The reported bug: paused S1E5 long ago, watched through S3E15 since.
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 1, 5, touchedAt = 10)
            ),
            completedRows = listOf(
                completedRow("c", "tt1", 3, 15, completedAt = 100)
            )
        )

        assertEquals(setOf("r"), superseded)
    }

    @Test
    fun `a same-episode local completion supersedes a stale resume row`() {
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tmdb:123", 2, 9, touchedAt = 10)
            ),
            completedRows = listOf(
                completedRow("c", "tt123", 2, 9, completedAt = 100)
            )
        )

        assertEquals(setOf("r"), superseded)
    }

    @Test
    fun `a deliberate rewatch after a same-episode completion keeps the resume row`() {
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt123", 2, 9, touchedAt = 500)
            ),
            completedRows = listOf(
                completedRow("c", "tt123", 2, 9, completedAt = 100)
            )
        )

        assertEquals(emptySet<String>(), superseded)
    }

    @Test
    fun `the furthest in-progress row is kept`() {
        // Paused in the middle of the newest episode -> still the resume point.
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 3, 15, touchedAt = 200)
            ),
            completedRows = listOf(
                completedRow("c", "tt1", 3, 14, completedAt = 100)
            )
        )

        assertEquals(emptySet<String>(), superseded)
    }

    @Test
    fun `rewatching a finished show keeps the fresh resume row`() {
        // Resume touched NOW, completions long past: not superseded.
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 1, 1, touchedAt = 500)
            ),
            completedRows = listOf(
                completedRow("c", "tt1", 3, 15, completedAt = 100)
            )
        )

        assertEquals(emptySet<String>(), superseded)
    }

    @Test
    fun `a movie resume row is never superseded`() {
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", null, null, touchedAt = 10)
            ),
            completedRows = listOf(
                completedRow("c", "tt1", 3, 15, completedAt = 100)
            )
        )

        assertEquals(emptySet<String>(), superseded)
    }

    @Test
    fun `a different show does not supersede`() {
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 1, 5, touchedAt = 10)
            ),
            completedRows = listOf(
                completedRow("c", "tt2", 3, 15, completedAt = 100)
            )
        )

        assertEquals(emptySet<String>(), superseded)
    }

    @Test
    fun `id flavors are matched on the show identifier`() {
        // Resume written under "tmdb:123", completions under plain "123".
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tmdb:123", 1, 5, touchedAt = 10)
            ),
            completedRows = listOf(
                completedRow("c", "123", 3, 15, completedAt = 100)
            )
        )

        assertEquals(setOf("r"), superseded)
    }

    // --- Tracker watched state as a supersede input -------------------------

    @Test
    fun `a resume row the tracker has watched is superseded with no local completion`() {
        // The reported leftover: Next pressed in the credits, so the handoff
        // filed a resume row while the same handoff's scrobble told the tracker
        // the episode is done. Nothing local ever completes it, so the
        // completed set is empty and only the tracker can condemn the row.
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 2, 4, touchedAt = 10)
            ),
            completedRows = emptyList(),
            trackerWatchedByShow = mapOf(
                supersededResumeShowKey("tt1")!! to setOf(2 to 4)
            )
        )

        assertEquals(setOf("r"), superseded)
    }

    @Test
    fun `a tracker mark for a different episode supersedes nothing`() {
        // The tracker is watching the SHOW, not blanket-approving it: an
        // episode the viewer paused and never finished still has a resume card.
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 2, 4, touchedAt = 10)
            ),
            completedRows = emptyList(),
            trackerWatchedByShow = mapOf(
                supersededResumeShowKey("tt1")!! to setOf(2 to 5)
            )
        )

        assertEquals(emptySet<String>(), superseded)
    }

    @Test
    fun `a tracker mark for another show supersedes nothing`() {
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 2, 4, touchedAt = 10)
            ),
            completedRows = emptyList(),
            trackerWatchedByShow = mapOf(
                supersededResumeShowKey("tt2")!! to setOf(2 to 4)
            )
        )

        assertEquals(emptySet<String>(), superseded)
    }

    @Test
    fun `a same-episode tracker mark does not turn on the row's timestamp`() {
        // A background touch moves `updatedAt` without unwatching anything, so
        // the "later completion" rule's timestamp comparison would keep this
        // row. A same-episode mark is decisive on its own.
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 2, 4, touchedAt = 10_000)
            ),
            completedRows = listOf(
                completedRow("c", "tt1", 2, 4, completedAt = 100)
            ),
            trackerWatchedByShow = mapOf(
                supersededResumeShowKey("tt1")!! to setOf(2 to 4)
            )
        )

        assertEquals(setOf("r"), superseded)
    }

    @Test
    fun `the watched set is keyed the way the rule keys its rows`() {
        // A watched set keyed by a different id flavor than the row never
        // matches - a silent no-op that looks exactly like the bug this input
        // exists to fix. Resume under "tmdb:123", watched set under "123".
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tmdb:123", 1, 5, touchedAt = 10)
            ),
            completedRows = emptyList(),
            trackerWatchedByShow = mapOf(
                supersededResumeShowKey("123")!! to setOf(1 to 5)
            )
        )

        assertEquals(setOf("r"), superseded)
    }

    @Test
    fun `no tracker state and no completions leaves every row alone`() {
        val superseded = supersededResumeRowIds(
            resumeRows = listOf(
                resumeRow("r", "tt1", 2, 4, touchedAt = 10)
            ),
            completedRows = emptyList()
        )

        assertEquals(emptySet<String>(), superseded)
    }

    // ── returning-show gate ─────────────────────────────────────────────

    @Test
    fun `a new season re-qualifies a finished show`() {
        // Chad Powers: S1 finished, S2E6 has since aired.
        assertTrue(
            hasUnwatchedAiredEpisodes(
                furthestSeason = 1,
                furthestEpisode = 6,
                lastAiredSeason = 2,
                lastAiredEpisode = 6
            )
        )
    }

    @Test
    fun `watching the last aired episode does not re-qualify`() {
        assertFalse(
            hasUnwatchedAiredEpisodes(
                furthestSeason = 2,
                furthestEpisode = 6,
                lastAiredSeason = 2,
                lastAiredEpisode = 6
            )
        )
    }

    @Test
    fun `a later episode in the same season re-qualifies`() {
        assertTrue(
            hasUnwatchedAiredEpisodes(
                furthestSeason = 2,
                furthestEpisode = 3,
                lastAiredSeason = 2,
                lastAiredEpisode = 6
            )
        )
    }

    @Test
    fun `a later season re-qualifies even at a lower episode number`() {
        // Season-major: S2E1 is beyond S1E10.
        assertTrue(
            hasUnwatchedAiredEpisodes(
                furthestSeason = 1,
                furthestEpisode = 10,
                lastAiredSeason = 2,
                lastAiredEpisode = 1
            )
        )
    }

    @Test
    fun `specials never re-qualify a show on their own`() {
        // Season 0 is not "later than" any real season.
        assertFalse(
            hasUnwatchedAiredEpisodes(
                furthestSeason = 2,
                furthestEpisode = 6,
                lastAiredSeason = 0,
                lastAiredEpisode = 4
            )
        )
    }

    @Test
    fun `an unknown local position cannot re-qualify`() {
        assertFalse(
            hasUnwatchedAiredEpisodes(
                furthestSeason = null,
                furthestEpisode = 6,
                lastAiredSeason = 2,
                lastAiredEpisode = 6
            )
        )
        assertFalse(
            hasUnwatchedAiredEpisodes(
                furthestSeason = 1,
                furthestEpisode = null,
                lastAiredSeason = 2,
                lastAiredEpisode = 6
            )
        )
    }

    @Test
    fun `no aired episode on record cannot re-qualify`() {
        // An announced season has no last_episode_to_air: never assumed.
        assertFalse(
            hasUnwatchedAiredEpisodes(
                furthestSeason = 1,
                furthestEpisode = 6,
                lastAiredSeason = null,
                lastAiredEpisode = null
            )
        )
        assertFalse(
            hasUnwatchedAiredEpisodes(
                furthestSeason = 1,
                furthestEpisode = 6,
                lastAiredSeason = 2,
                lastAiredEpisode = null
            )
        )
    }

    // ── the suppression snapshot is monotonic ────────────────────────────────

    @Test
    fun `a dropped show's marks survive a cycle whose fresh map lacks it`() {
        // The suppression drops tt1 at the top of the cycle, so the enrichment
        // pass never refills its marks - the fresh map has only tt2. Replacing
        // the snapshot here is the flicker: the next cycle keeps the row and
        // the cycle after drops it again.
        val merged = mergeSuppressionMarks(
            old = mapOf("tt1" to setOf(1 to 6)),
            fresh = mapOf("tt2" to setOf(3 to 4))
        )

        assertEquals(setOf(1 to 6), merged["tt1"])
        assertEquals(setOf(3 to 4), merged["tt2"])
    }

    @Test
    fun `a dropped show stays dropped across repeated refreshes`() {
        // The oscillation, played out: one enrichment, then refresh after
        // refresh that refills nothing because the show is suppressed each
        // time. A plain snapshot flips presence on every cycle; the union holds.
        var snapshot = mergeSuppressionMarks(
            old = emptyMap(),
            fresh = mapOf("tt1" to setOf(1 to 6))
        )
        repeat(3) {
            snapshot = mergeSuppressionMarks(old = snapshot, fresh = emptyMap())
            assertEquals(
                "cycle $it must keep the dropped show's marks",
                setOf(1 to 6),
                snapshot["tt1"]
            )
        }
    }

    @Test
    fun `a re-enriched show's fresh set replaces the old`() {
        // The show survived the suppression, so the tracker was re-read: its
        // fresh set is the truth, not the union with what was known before
        // (the tracker may have UNmarked an episode).
        val merged = mergeSuppressionMarks(
            old = mapOf("tt1" to setOf(1 to 2, 5 to 1)),
            fresh = mapOf("tt1" to setOf(1 to 3))
        )

        assertEquals(mapOf("tt1" to setOf(1 to 3)), merged)
    }

    // ── spec 2026-11-29 (G5): the snapshot is revalidated ──────────────────
    //
    // The accepted cost the oscillation fix named: a show that stays
    // continuously dropped is never re-enriched, so its marks outlive their
    // truth. These pin the pass that re-reads them - and, just as importantly,
    // that a NO ANSWER never lifts anything.

    @Test
    fun `a revalidated show whose fresh set lost the episode is lifted`() {
        // The reported gap: S2E8 is marked watched on the tracker, the local row
        // for it is suppressed, and the mark is then removed elsewhere. Without
        // the pass the row stays hidden until a restart.
        val row = resumeRow("r", "tt1", 2, 8, touchedAt = 10_000)
        val stale = mapOf("tt1" to setOf(2 to 8))
        assertEquals(
            "the stale mark suppresses the row",
            setOf("r"),
            supersededResumeRowIds(
                resumeRows = listOf(row),
                completedRows = emptyList(),
                trackerWatchedByShow = stale
            )
        )

        val lifted =
            revalidatedSuppressionMarks(
                old = stale,
                fresh =
                    mapOf(
                        "tt1" to
                            SuppressionRevalidationAnswer(
                                answered = true,
                                marks = setOf(2 to 7),
                                sources = setOf("trakt")
                            )
                    )
            )

        assertEquals("the fresh answer replaces the stale set", mapOf("tt1" to setOf(2 to 7)), lifted)
        assertEquals(
            "and its row is no longer dropped",
            emptySet<String>(),
            supersededResumeRowIds(
                resumeRows = listOf(row),
                completedRows = emptyList(),
                trackerWatchedByShow = lifted
            )
        )
    }

    @Test
    fun `a revalidated show that still carries the episode stays suppressed`() {
        val lifted =
            revalidatedSuppressionMarks(
                old = mapOf("tt1" to setOf(2 to 8)),
                fresh =
                    mapOf(
                        "tt1" to
                            SuppressionRevalidationAnswer(
                                answered = true,
                                // A different episode moved; the condemning one did not.
                                marks = setOf(2 to 7, 2 to 8)
                            )
                    )
            )

        assertEquals("the condemning pair is still there", mapOf("tt1" to setOf(2 to 7, 2 to 8)), lifted)
        assertEquals(
            "so the row stays dropped",
            setOf("r"),
            supersededResumeRowIds(
                resumeRows = listOf(resumeRow("r", "tt1", 2, 8, touchedAt = 10_000)),
                completedRows = emptyList(),
                trackerWatchedByShow = lifted
            )
        )
    }

    @Test
    fun `a no-answer never lifts a suppressed show`() {
        val old = mapOf("tt1" to setOf(2 to 8))

        assertEquals(
            "a failed read, a cold cache or an unconfigured source answered nothing",
            old,
            revalidatedSuppressionMarks(
                old = old,
                fresh = mapOf("tt1" to SuppressionRevalidationAnswer(answered = false))
            )
        )
        assertEquals(
            "and a show the pass could not ask about keeps its marks",
            old,
            revalidatedSuppressionMarks(old = old, fresh = emptyMap())
        )
    }

    @Test
    fun `a positive empty answer lifts the show out of the snapshot`() {
        val lifted =
            revalidatedSuppressionMarks(
                old = mapOf("tt1" to setOf(2 to 8), "tt2" to setOf(1 to 1)),
                fresh = mapOf("tt1" to SuppressionRevalidationAnswer(answered = true))
            )

        assertEquals(
            "the answered show goes, the unasked one stays",
            mapOf("tt2" to setOf(1 to 1)),
            lifted
        )
    }

    @Test
    fun `revalidation only ever shrinks what the snapshot holds`() {
        assertEquals(
            "a show the drop was not holding down is never added by this pass",
            mapOf("tt1" to setOf(2 to 8)),
            revalidatedSuppressionMarks(
                old = mapOf("tt1" to setOf(2 to 8)),
                fresh =
                    mapOf(
                        "tt9" to
                            SuppressionRevalidationAnswer(
                                answered = true,
                                marks = setOf(3 to 3)
                            )
                    )
            )
        )
    }
}
