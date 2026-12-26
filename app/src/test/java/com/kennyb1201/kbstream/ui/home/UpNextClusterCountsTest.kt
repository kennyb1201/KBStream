package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The merged card must print the title's episode counts, whichever twin
 * resolved them.
 *
 * Reported bug (2026-12-02): the counts in the hero line and on the card
 * ("N ep. left") appeared for some items and then vanished on the next build,
 * sometimes never returning. The cluster keeps one card per show, chosen for
 * what it will RESUME, while every leg resolves its counts on its own path -
 * and the cold-state guard withholds them per target (spec 2026-12-01). So a
 * twin that resolved "9 of 16" could lose to a twin that resolved nothing, and
 * only the local twin's counts were ever upgraded after the fact by the
 * deferred pass, never a tracker card's.
 */
class UpNextClusterCountsTest {

    /**
     * A local resume row for a show: it answers the continue point on every
     * path, so it carries real counts, but its `winnerScore` is lower than a
     * paused tracker session's (no remaining time, no stream id).
     */
    private fun localResume(
        parentId: String = "tt1234567",
        title: String = "The Show",
        watched: Int? = 9,
        total: Int? = 16,
        remaining: Int? = 7,
        tmdbId: Int = 1234
    ) = UpNextItem(
        id = "history:$parentId",
        title = title,
        poster = "https://image.tmdb.org/t/p/w342/poster.jpg",
        badge = UpNextBadge.CONTINUE_WATCHING,
        parentId = parentId,
        parentType = "series",
        tmdbId = tmdbId,
        season = 2,
        episode = 5,
        startPositionMs = 4L * 60L * 1000L,
        progressPercent = 0.3f,
        episodesWatched = watched,
        episodesTotal = total,
        episodesRemaining = remaining,
        recencyTimestamp = 9_000L,
        historyRowId = parentId
    )

    /**
     * A paused tracker session for the same show. Richer progress fields give
     * it the higher `winnerScore`, and it is built while the watched state is
     * cold, so it carries no counts - the shape the guard produces.
     */
    private fun trackerResume(
        parentId: String = "tt1234567",
        title: String = "The Show",
        watched: Int? = null,
        total: Int? = null,
        remaining: Int? = null,
        tmdbId: Int? = 1234
    ) = UpNextItem(
        id = "simkl:5",
        title = title,
        poster = "https://image.tmdb.org/t/p/w342/poster.jpg",
        badge = UpNextBadge.CONTINUE_WATCHING,
        // Its own leg, so the duplicate collapse keeps it when the viewer chose
        // that service as the resume authority.
        resumeSource = ResumeSource.SIMKL,
        parentId = parentId,
        parentType = "series",
        tmdbId = tmdbId,
        season = 2,
        episode = 5,
        episodeStreamId = "tmdb:1234:2:5",
        startPositionMs = 1L,
        progressPercent = 0.3f,
        remainingMinutes = 22,
        episodesWatched = watched,
        episodesTotal = total,
        episodesRemaining = remaining,
        recencyTimestamp = 0L
    )

    /**
     * The `nextup:` advance card for the same show: no resume point at all, so
     * `collapseDuplicateUpNextCards` drops it as a redundant suggestion before
     * the cluster is formed.
     */
    private fun advanceCard(
        parentId: String = "tt1234567",
        title: String = "The Show",
        watched: Int? = 9,
        total: Int? = 16,
        remaining: Int? = 7,
        tmdbId: Int = 1234
    ) = UpNextItem(
        id = "nextup:$parentId",
        title = title,
        poster = "https://image.tmdb.org/t/p/w342/poster.jpg",
        badge = UpNextBadge.NEXT_UP,
        parentId = parentId,
        parentType = "series",
        tmdbId = tmdbId,
        season = 2,
        episode = 6,
        episodesWatched = watched,
        episodesTotal = total,
        episodesRemaining = remaining,
        recencyTimestamp = 1_000L
    )

    /**
     * The viewer chose Simkl as the resume authority, so a paused Simkl session
     * is the card this show must show - and the local row is the only twin left
     * holding the counts.
     */
    private val simkl = ResumeAuthority.SIMKL

    @Test
    fun `a count-less winner prints its twin's counts`() {
        val result =
            dedupeAndSortUpNext(
                listOf(trackerResume(), localResume()),
                authority = simkl
            )

        assertEquals(1, result.size)
        // The tracker card still wins the slot (richer resume fields)...
        assertEquals("simkl:5", result.single().id)
        // ...but the title's counts are the local twin's real answer.
        assertEquals(9, result.single().episodesWatched)
        assertEquals(16, result.single().episodesTotal)
        assertEquals(7, result.single().episodesRemaining)
    }

    @Test
    fun `the hero line and the card chip read the same carried counts`() {
        val card =
            dedupeAndSortUpNext(
                listOf(trackerResume(), localResume()),
                authority = simkl
            ).single()

        // HomeScreen's hero prints episodesWatchedForDisplay over episodesTotal;
        // the card prints episodesRemaining. Both must be present and agree.
        assertEquals(9, card.episodesWatchedForDisplay)
        assertEquals(16, card.episodesTotal)
        assertEquals(7, card.episodesRemaining)
    }

    @Test
    fun `a winner with its own counts keeps them`() {
        val result =
            dedupeAndSortUpNext(
                listOf(
                    trackerResume(watched = 4, total = 16, remaining = 12),
                    localResume(watched = 9, total = 16, remaining = 7)
                ),
                authority = simkl
            )

        assertEquals(1, result.size)
        assertEquals(4, result.single().episodesWatched)
        assertEquals(16, result.single().episodesTotal)
        assertEquals(12, result.single().episodesRemaining)
    }

    @Test
    fun `a twin holding only one half of the counts is not used`() {
        val totalOnly =
            dedupeAndSortUpNext(
                listOf(
                    trackerResume(),
                    localResume(watched = null, total = 16, remaining = 7)
                ),
                authority = simkl
            ).single()

        assertNull(totalOnly.episodesWatched)
        assertNull(totalOnly.episodesTotal)

        val watchedOnly =
            dedupeAndSortUpNext(
                listOf(
                    trackerResume(),
                    localResume(watched = 9, total = null, remaining = null)
                ),
                authority = simkl
            ).single()

        assertNull(watchedOnly.episodesWatched)
        assertNull(watchedOnly.episodesTotal)
        assertNull(watchedOnly.episodesRemaining)
    }

    @Test
    fun `the freshest reading wins when several twins answered`() {
        val advance =
            UpNextItem(
                id = "nextup:tt1234567",
                title = "The Show",
                poster = "https://image.tmdb.org/t/p/w342/poster.jpg",
                badge = UpNextBadge.NEXT_UP,
                parentId = "tt1234567",
                parentType = "series",
                tmdbId = 1234,
                season = 2,
                episode = 6,
                episodesWatched = 5,
                episodesTotal = 16,
                episodesRemaining = 11,
                recencyTimestamp = 1_000L
            )

        val result =
            dedupeAndSortUpNext(
                listOf(trackerResume(), advance, localResume()),
                authority = simkl
            )

        assertEquals(1, result.size)
        // The watched count only grows, so 9 beats 5, and the chip follows the
        // same twin rather than being recomputed from the other one.
        assertEquals(9, result.single().episodesWatched)
        assertEquals(16, result.single().episodesTotal)
        assertEquals(7, result.single().episodesRemaining)
    }

    @Test
    fun `a twin the collapse drops still answers for the survivor`() {
        val result =
            dedupeAndSortUpNext(
                listOf(
                    advanceCard(),
                    localResume(watched = null, total = null, remaining = null)
                )
            )

        assertEquals(1, result.size)
        // The redundant suggestion is gone; the resume row is the survivor.
        assertEquals("history:tt1234567", result.single().id)
        assertEquals(9, result.single().episodesWatched)
        assertEquals(16, result.single().episodesTotal)
        assertEquals(7, result.single().episodesRemaining)
    }

    @Test
    fun `a dropped twin of another show donates nothing`() {
        val result =
            dedupeAndSortUpNext(
                listOf(
                    advanceCard(
                        parentId = "tt0000002",
                        title = "Another Show",
                        tmdbId = 5678
                    ),
                    localResume(watched = null, total = null, remaining = null)
                )
            )

        assertEquals(2, result.size)
        val card = result.single { it.id == "history:tt1234567" }
        assertNull(card.episodesWatched)
        assertNull(card.episodesTotal)
        assertNull(card.episodesRemaining)
    }

    @Test
    fun `display fields are carried from an enriched twin onto the bare winner`() {
        val enrichedLocal =
            localResume().copy(
                showTitle = "The Show",
                episodeTitle = "Episode Five",
                episodeDescription = "Episode description",
                episodeThumbnail = "https://img.example.test/ep5.jpg",
                imdbRating = 8.1,
                tmdbRating = 8.4,
                backdrop = "https://img.example.test/backdrop.jpg",
                isSeasonFinale = true
            )

        val card =
            dedupeAndSortUpNext(
                listOf(trackerResume(), enrichedLocal),
                authority = simkl
            ).single()

        assertEquals("simkl:5", card.id)
        assertEquals("The Show", card.showTitle)
        assertEquals("Episode Five", card.episodeTitle)
        assertEquals("Episode description", card.episodeDescription)
        assertEquals("https://img.example.test/ep5.jpg", card.episodeThumbnail)
        assertEquals(8.1, card.imdbRating!!, 0.001)
        assertEquals(8.4, card.tmdbRating!!, 0.001)
        assertEquals("https://img.example.test/backdrop.jpg", card.backdrop)
        assertEquals(true, card.isSeasonFinale)
        assertEquals(9, card.episodesWatched)
        assertEquals(16, card.episodesTotal)
        // Playback facts stay on the winner.
        assertEquals("tmdb:1234:2:5", card.episodeStreamId)
        assertEquals(22, card.remainingMinutes)
    }

    @Test
    fun `episode fields are not carried from a twin on another episode`() {
        val otherEpisode =
            localResume().copy(
                season = 2,
                episode = 6,
                showTitle = "The Show",
                episodeTitle = "Episode Six",
                episodeDescription = "Other episode",
                episodeThumbnail = "https://img.example.test/ep6.jpg",
                backdrop = "https://img.example.test/backdrop.jpg",
                isSeasonFinale = true
            )

        val card =
            dedupeAndSortUpNext(
                listOf(trackerResume(), otherEpisode),
                authority = simkl
            ).single()

        assertEquals("simkl:5", card.id)
        assertEquals("The Show", card.showTitle)
        assertEquals("https://img.example.test/backdrop.jpg", card.backdrop)
        assertNull(card.episodeTitle)
        assertNull(card.episodeDescription)
        assertNull(card.episodeThumbnail)
        assertEquals(false, card.isSeasonFinale)
    }

    @Test
    fun `counts are not carried across different titles`() {
        val otherShow =
            localResume(
                parentId = "tt0000002",
                title = "Another Show",
                watched = 3,
                total = 10,
                remaining = 7,
                tmdbId = 5678
            )

        val result = dedupeAndSortUpNext(listOf(trackerResume(), otherShow))

        assertEquals(2, result.size)
        val card = result.single { it.id == "simkl:5" }
        assertNull(card.episodesWatched)
        assertNull(card.episodesTotal)
        assertNull(card.episodesRemaining)
    }
}
