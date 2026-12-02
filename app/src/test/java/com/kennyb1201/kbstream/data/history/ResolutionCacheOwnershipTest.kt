package com.kennyb1201.kbstream.data.history

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The id-resolution cache has ONE database owner (field report 2026-12-02).
 *
 * `imdb_resolution_cache` maps an IMDb id to a TMDB one - a fact about the
 * title, not about the profile - so `TmdbRepository` writes it into the GLOBAL
 * history database. Every reader used to ask the PROFILE-SCOPED database for it,
 * whose copy of the table is empty: the poster badges resolved no twin, the save
 * path's superseded-resume cleanup matched nothing, and Detail's history flavors
 * fell back to the route id alone. The eye on a poster and the episode checkmarks
 * beside it could then read two different id flavors of the same show.
 *
 * These are source pins, like the other wiring contracts in this module, because
 * the readers are Android view models/repositories the JVM harness cannot
 * instantiate.
 */
class ResolutionCacheOwnershipTest {

    private fun mainRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String = File(mainRoot(), path).readText()

    private fun allSources(): List<File> =
        mainRoot().walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `no reader takes the global cache from the profile-scoped database`() {
        val scopedCacheRead =
            Regex("""getInstanceScoped\([^)]*\)\s*\.\s*imdbResolutionDao\(\)""")

        val offenders =
            allSources().filter { file ->
                scopedCacheRead.containsMatchIn(file.readText())
            }

        assertTrue(
            "these read the global cache through the ACTIVE PROFILE's database: " +
                offenders.joinToString { it.name },
            offenders.isEmpty()
        )
    }

    @Test
    fun `the cache has one door and every reader uses it`() {
        val database = source("com/kennyb1201/kbstream/data/history/WatchHistoryDatabase.kt")

        assertTrue(
            "the owning accessor is gone",
            database.contains("fun resolutionCacheDao(context: Context): ImdbResolutionDao")
        )
        assertTrue(
            "the accessor must take the GLOBAL instance",
            database.contains("resolutionCacheDao(context: Context): ImdbResolutionDao =\n            getInstance(context).imdbResolutionDao()") ||
                database.contains("getInstance(context).imdbResolutionDao()")
        )

        listOf(
            "com/kennyb1201/kbstream/data/watched/WatchedStatusRepository.kt",
            "com/kennyb1201/kbstream/data/history/PlaybackHistoryWriter.kt",
            "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
        ).forEach { path ->
            assertTrue(
                "$path must read the cache through resolutionCacheDao",
                source(path).contains("WatchHistoryDatabase.resolutionCacheDao(")
            )
        }
    }

    @Test
    fun `the save path's flavor query lives with the cache`() {
        val historyDao = source("com/kennyb1201/kbstream/data/history/WatchHistoryDao.kt")
        val resolutionDao = source("com/kennyb1201/kbstream/data/cache/ImdbResolutionDao.kt")

        assertTrue(
            "parentIdFlavors must not be declared on the scoped history DAO",
            !historyDao.contains("suspend fun parentIdFlavors(")
        )
        assertTrue(
            "parentIdFlavors belongs to the cache's DAO",
            resolutionDao.contains("suspend fun parentIdFlavors(")
        )
    }
}
