package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A CARRIED advance card is weighed before it paints (spec 2026-12-10, F2/F3).
 *
 * The ghost card: a Continue Watching card was on screen for a minute or two and
 * then went away. The card that did that was a `nextup:` card seeded from the
 * previous rail (or the last launch's stored set) and painted before the walk
 * could replace the slot. Paint-first is deliberate; what was missing is that
 * nothing applied the evidence already in hand to those provisional cards, so a
 * card this device's own rows (or the feeds' caught-up verdict) proved stale got
 * its minute on screen and was removed by a later reconcile.
 *
 * These cases pin the three verdicts, the fail-open default, the identity rules
 * and the one place a held card is kept instead of removed.
 */
class ProvisionalAdvanceCardTest {

    // ── Completed target ──────────────────────────────────────────────────

    @Test
    fun `a carried card for an episode this device finished is held`() {
        val rows = (1..5).map { episode -> completedRow(episode = episode) }
        val card = advanceCard(episode = 5)

        assertEquals(
            "the card points at what the local rows record as watched",
            ProvisionalAdvanceHold.COMPLETED,
            provisionalAdvanceVerdicts(listOf(card), completedTargetMarks(rows))[card.id]
        )
    }

    @Test
    fun `a later finished episode also proves the card's own episode watched`() {
        val rows = listOf(completedRow(episode = 5))
        val card = advanceCard(episode = 3)

        assertEquals(
            "a show watched through E5 owes nothing at E3 - that is a stale twin",
            ProvisionalAdvanceHold.COMPLETED,
            provisionalAdvanceVerdicts(listOf(card), completedTargetMarks(rows))[card.id]
        )
    }

    @Test
    fun `a card pointing past the watched episode paints`() {
        val rows = (1..5).map { episode -> completedRow(episode = episode) }
        val card = advanceCard(episode = 6)

        assertNull(
            "the next unwatched episode is exactly the card the viewer is owed",
            provisionalAdvanceVerdicts(listOf(card), completedTargetMarks(rows))[card.id]
        )
    }

    @Test
    fun `a title-only match never holds a series card`() {
        val rows = listOf(completedRow(parentId = "tt9", episode = 2, name = SHOW))
        val card = advanceCard(parentId = "tt1", episode = 2)

        assertNull(
            "two shows that share a name are two shows; a completion by the " +
                "namesake must not hold this card",
            provisionalAdvanceVerdicts(listOf(card), completedTargetMarks(rows))[card.id]
        )
    }

    @Test
    fun `the strong id flavors meet, so a tmdb card pairs with an imdb row`() {
        val rows = listOf(completedRow(parentId = "tt7", episode = 2, name = SHOW))
        val card = advanceCard(parentId = "tmdb:42", episode = 2, tmdbId = 42)

        val marks =
            completedTargetMarks(
                rows,
                tmdbByParentId = mapOf("tt7" to 42)
            )

        assertEquals(
            "the row's resolved TMDB id lands on the key the card already carries",
            ProvisionalAdvanceHold.COMPLETED,
            provisionalAdvanceVerdicts(listOf(card), marks)[card.id]
        )
    }

    // ── Caught-up show ────────────────────────────────────────────────────

    @Test
    fun `a show the feeds record as caught up holds its carried card`() {
        val card = advanceCard(parentId = "tt1", episode = 2)
        val caughtUp = upNextStrongIdentityKeys(card)

        assertEquals(
            "nothing aired is left, so the offer is stale whatever the rows say",
            ProvisionalAdvanceHold.CAUGHT_UP,
            provisionalAdvanceVerdicts(
                listOf(card),
                completed = emptyList(),
                caughtUpShowKeys = caughtUp
            )[card.id]
        )
    }

    @Test
    fun `unknown evidence paints, exactly as today`() {
        val card = advanceCard(episode = 2)

        assertTrue(
            "no rows and no verdict is not a reason to hold a card - fail open",
            provisionalAdvanceVerdicts(listOf(card), completed = emptyList()).isEmpty()
        )
    }

    // ── Unaired own episode (F3) ──────────────────────────────────────────

    @Test
    fun `a carried card naming its own unaired episode is held as unaired`() {
        val today = LocalDate.of(2026, 12, 10)
        val card =
            advanceCard(
                episode = 7,
                air = TmdbEpisodeAirInfo(
                    seasonNumber = 1,
                    episodeNumber = 7,
                    airDate = "2026-12-10"
                )
            )

        assertEquals(
            "the air record names the CARD's own pair, dated today",
            ProvisionalAdvanceHold.UNAIRED,
            provisionalAdvanceVerdicts(
                listOf(card),
                completed = emptyList(),
                today = today
            )[card.id]
        )
    }

    @Test
    fun `an air record for a different episode proves nothing`() {
        val today = LocalDate.of(2026, 12, 10)
        val card =
            advanceCard(
                episode = 5,
                air = TmdbEpisodeAirInfo(
                    seasonNumber = 1,
                    episodeNumber = 7,
                    airDate = "2026-12-10"
                )
            )

        assertNull(
            "the show's next airing is a fact about the SHOW; a stale card for " +
                "another episode carries it too and must stay",
            provisionalAdvanceVerdicts(listOf(card), completed = emptyList(), today = today)[card.id]
        )
    }

    @Test
    fun `a genuine resume is never held by this gate`() {
        val today = LocalDate.of(2026, 12, 10)
        val rows = listOf(completedRow(episode = 5))
        val resume =
            UpNextItem(
                id = "history:tt1:1:5",
                title = SHOW,
                poster = null,
                badge = UpNextBadge.CONTINUE_WATCHING,
                parentId = "tt1",
                parentType = "series",
                season = 1,
                episode = 5,
                startPositionMs = 120_000L,
                historyRowId = "tt1:1:5",
                nextEpisodeAir = TmdbEpisodeAirInfo(
                    seasonNumber = 1,
                    episodeNumber = 5,
                    airDate = "2026-12-10"
                )
            )

        assertTrue(
            "a card with a saved playhead is the viewer's own progress, not an offer",
            provisionalAdvanceVerdicts(
                listOf(resume),
                completedTargetMarks(rows),
                today = today
            ).isEmpty()
        )
    }

    // ── The drop, and the one held card that stays ────────────────────────

    @Test
    fun `a held carried card leaves the list, while an unaired one stays for Upcoming`() {
        val today = LocalDate.of(2026, 12, 10)
        val completedCard = advanceCard(parentId = "tt1", episode = 5)
        val unairedCard =
            advanceCard(
                parentId = "tt2",
                episode = 7,
                air = TmdbEpisodeAirInfo(
                    seasonNumber = 1,
                    episodeNumber = 7,
                    airDate = "2026-12-10"
                )
            )
        val paintedCard = advanceCard(parentId = "tt3", episode = 6)

        val rows = listOf(completedRow(parentId = "tt1", episode = 5, name = SHOW))

        val verdicts =
            provisionalAdvanceVerdicts(
                cards = listOf(completedCard, unairedCard, paintedCard),
                completed = completedTargetMarks(rows),
                today = today
            )

        val kept =
            dropTrackerCardsForCompletedTargets(
                items = listOf(completedCard, unairedCard, paintedCard),
                completedRows = rows,
                provisionalVerdicts = verdicts
            )

        assertFalse(
            "the completed card is out of the publish entirely",
            kept.contains(completedCard)
        )
        assertTrue(
            "the unaired card is withheld at the READ site instead, so Upcoming's " +
                "leg (a) still has it",
            kept.contains(unairedCard)
        )
        assertTrue(
            "and a card the evidence cannot touch paints with its neighbours",
            kept.contains(paintedCard)
        )
    }

    @Test
    fun `the read site withholds a carried card naming its own unaired episode`() {
        val today = LocalDate.of(2026, 12, 10)
        val card =
            advanceCard(
                episode = 7,
                air = TmdbEpisodeAirInfo(
                    seasonNumber = 1,
                    episodeNumber = 7,
                    airDate = "2026-12-10"
                )
            )

        val onAirDay =
            upNextContinueWatchingDecision(
                item = card,
                hiddenKeys = emptySet(),
                showNamesFromHistory = emptyMap(),
                today = today
            )

        assertTrue("withheld from Continue Watching", onAirDay.dropped)
        assertTrue(
            "and the paste names the rule that fired",
            onAirDay.line.endsWith(CW_UNAIRED_DROP_SUFFIX)
        )

        val afterAirDate =
            upNextContinueWatchingDecision(
                item = card,
                hiddenKeys = emptySet(),
                showNamesFromHistory = emptyMap(),
                today = today.plusDays(1)
            )

        assertFalse(
            "the morning after it airs the same card returns by itself - no " +
                "publish, no dismissal to clear",
            afterAirDate.dropped
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun completedRow(
        parentId: String = "tt1",
        season: Int = 1,
        episode: Int,
        name: String = SHOW
    ): WatchHistoryEntity =
        WatchHistoryEntity(
            id = "$parentId:$season:$episode",
            parentId = parentId,
            type = "series",
            name = name,
            poster = null,
            streamUrl = null,
            season = season,
            episode = episode,
            positionMs = 0L,
            durationMs = 44L * 60L * 1000L,
            updatedAt = 1_000L,
            isCompleted = true,
            completedAt = 1_000L
        )

    private fun advanceCard(
        parentId: String = "tt1",
        season: Int = 1,
        episode: Int,
        tmdbId: Int? = null,
        air: TmdbEpisodeAirInfo? = null
    ): UpNextItem =
        UpNextItem(
            id = "nextup:$parentId",
            title = SHOW,
            poster = null,
            badge = UpNextBadge.NEXT_UP,
            parentId = parentId,
            parentType = "series",
            season = season,
            episode = episode,
            tmdbId = tmdbId,
            nextEpisodeAir = air,
            advanceProvisional = true
        )

    private companion object {
        const val SHOW = "The UnBelievable"
    }
}
