package com.kennyb1201.kbstream.data.watched

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An episode unmark has to end the rows locally AND tell the cloud they ended
 * (spec 2026-12-11, CW unmark F1).
 *
 * The field case: episodes 2-4 were unmarked, the checkmarks cleared, and the
 * show still did not come back to Continue Watching - even after a force-stop.
 * The episode path deleted its history rows by query, with no tombstone, so the
 * next pull re-inserted the cloud copies and the show read as finished again.
 *
 * This is a source contract, in the shape the held-pin and delete-order pins
 * already use: the two halves of the pair cannot be checked without Room.
 */
class EpisodeUnmarkTombstoneContractTest {

    /**
     * Reads a source file from whichever directory the test runs in (Gradle uses
     * the module, the local harness the repo root), the same walk the held-pin
     * wiring pin uses.
     */
    private fun readSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun repositorySource(): String =
        readSource(
            "app/src/main/java/com/kennyb1201/kbstream/data/watched/WatchedStatusRepository.kt"
        )

    /** The body of the episode unmark, up to the tracker fan-out. */
    private fun unmarkBody(): String {
        val source = repositorySource()
        val start = source.indexOf("suspend fun markEpisodesUnwatchedLocal(")
        assertTrue("the episode unmark still exists", start >= 0)
        val end = source.indexOf("// 3. Trackers", start)
        assertTrue("the local half still ends before the trackers", end > start)
        return source.substring(start, end)
    }

    @Test
    fun `the rows that go are published before they are deleted`() {
        val body = unmarkBody()
        val published = body.indexOf("deleteHistoryRows(")
        val deleted = body.indexOf("historyDao.deleteByIds(")
        assertTrue("the unmark files tombstones", published >= 0)
        assertTrue("and deletes the rows it filed", deleted >= 0)
        assertTrue(
            "the tombstone goes first: it is the durable half of the pair",
            published < deleted
        )
    }

    @Test
    fun `the capture is not limited to completed rows`() {
        val body = unmarkBody()
        assertTrue(
            "a resume row a few minutes shy of the end re-reads as watched",
            !body.contains("deleteCompletedForParentsSeasonEpisode")
        )
        assertTrue(
            "every row of the episode is captured by id",
            body.contains("getForParentsSeasonEpisode(")
        )
    }

    @Test
    fun `the dao holds the season and episode capture the unmark reads`() {
        val dao =
            readSource(
                "app/src/main/java/com/kennyb1201/kbstream/data/history/WatchHistoryDao.kt"
            )
        val start = dao.indexOf("suspend fun getForParentsSeasonEpisode(")
        assertTrue("the capture query exists", start >= 0)
        val query = dao.substring(
            dao.lastIndexOf("@Query(", start),
            start
        )
        assertTrue("it filters by parent", query.contains("parentId IN (:parentIds)"))
        assertTrue("by season", query.contains("season = :season"))
        assertTrue("and by episode", query.contains("episode = :episode"))
        assertTrue(
            "and it takes in-progress rows too, not only completed ones",
            !query.contains("isCompleted")
        )
    }
}
