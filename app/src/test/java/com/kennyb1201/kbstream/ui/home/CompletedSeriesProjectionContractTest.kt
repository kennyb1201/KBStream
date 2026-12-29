package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.toCompletedSeriesRow
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F7 step 2: completed-rows projection, hasArt, ordering, and re-typed fns. */
class CompletedSeriesProjectionContractTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `completed rows query projects only read columns with CASE art and the same ORDER BY`() {
        // Batch F2: the projection lives on the paged query; the wrapper pages
        // it to exhaustion instead of a fixed LIMIT 500.
        val dao = source("com/kennyb1201/kbstream/data/history/WatchHistoryDao.kt")
        val query = dao.substringAfter("suspend fun getCompletedSeriesRows")
        val annotation = dao.substringBefore("suspend fun getCompletedSeriesRows")
            .substringAfterLast("@Query(")
        assertTrue("projection, not SELECT *", !annotation.contains("SELECT *"))
        listOf(
            "id", "parentId", "type", "name", "season", "episode",
            "completedAt", "updatedAt"
        ).forEach { assertTrue("projects $it", annotation.contains(it)) }
        // F7.4 (smoothness round 2): art URLs are no longer projected.
        listOf("poster", "backdropUrl", "clearLogo").forEach {
            assertFalse("does not project $it", annotation.contains("$it,"))
        }
        assertTrue("CASE art presence", annotation.contains("CASE WHEN"))
        assertTrue("hasArt alias", annotation.contains("AS hasArt"))
        assertTrue(
            "ordering preserved exactly",
            annotation.contains("ORDER BY completedAt DESC, updatedAt DESC")
        )
        assertTrue("filter unchanged", annotation.contains("lower(type) NOT IN ('movie', 'channel')"))
        assertTrue("projection return type", query.contains("List<CompletedSeriesRow>"))
        val row = source("com/kennyb1201/kbstream/data/history/CompletedSeriesRow.kt")
        assertTrue("projection carries hasArt", row.contains("val hasArt: Boolean"))
        assertTrue("recent-rows conversion helper", row.contains("fun WatchHistoryEntity.toCompletedSeriesRow()"))
    }

    @Test
    fun `pure consumers are re-typed to the projection`() {
        val rules = source("com/kennyb1201/kbstream/ui/home/LocalNextUpRules.kt")
        assertTrue(rules.contains("completedRows: List<CompletedSeriesRow>"))
        assertTrue(rules.contains("List<Pair<String, CompletedSeriesRow>>"))
        assertTrue(rules.contains("val rows: List<CompletedSeriesRow>"))
        val upNext = source("com/kennyb1201/kbstream/ui/home/HomeUpNext.kt")
        assertTrue(upNext.contains("completedRows: List<CompletedSeriesRow>"))
        val caughtUp = source("com/kennyb1201/kbstream/ui/home/UpcomingCaughtUp.kt")
        assertTrue(caughtUp.contains("rows: List<CompletedSeriesRow>"))
        val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        assertTrue(home.contains("completedRowsSnapshot: Result<List<CompletedSeriesRow>>?"))
        assertTrue(home.contains("recentRows.map { it.toCompletedSeriesRow() }"))
        assertTrue(home.contains("row: CompletedSeriesRow"))
        assertFalse(
            "no completed-rows SELECT * remains in Home",
            home.contains("SELECT * FROM watch_history")
        )
        val calendar = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt")
        assertTrue(
            calendar.contains("val history: Pair<List<CompletedSeriesRow>, List<WatchHistoryEntity>>?")
        )
    }

    @Test
    fun `recent-rows conversion mirrors the SQL art presence`() {
        val withPoster = WatchHistoryEntity(
            id = "1",
            parentId = "tt1",
            type = "series",
            name = "Show",
            poster = "https://image/p.jpg",
            streamUrl = null,
            positionMs = 0L,
            durationMs = 0L,
            updatedAt = 10L,
            isCompleted = true,
            completedAt = 10L
        )
        assertTrue(withPoster.toCompletedSeriesRow().hasArt)
        val withBackdrop = withPoster.copy(poster = null, backdropUrl = "https://image/b.jpg")
        assertTrue(withBackdrop.toCompletedSeriesRow().hasArt)
        val noArt = withPoster.copy(poster = null, backdropUrl = null)
        assertFalse(noArt.toCompletedSeriesRow().hasArt)
        val blankPoster = withPoster.copy(poster = "   ")
        assertFalse(blankPoster.toCompletedSeriesRow().hasArt)
    }
}
