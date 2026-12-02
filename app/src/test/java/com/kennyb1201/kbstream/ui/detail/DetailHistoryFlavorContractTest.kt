package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detail's local history read resolves a title's id twins OFFLINE first, from
 * the same cache the poster badges read (field report 2026-12-02).
 *
 * The page is a member of an Android view model (Room, a Context, the Compose
 * source set), so the JVM harness cannot instantiate it; the rule itself is
 * pure and covered by `LocalHistoryIdFormsTest`, and this pins the wiring that
 * feeds it from the text - the same posture the other Detail contract tests
 * take.
 */
class DetailHistoryFlavorContractTest {

    private fun source(path: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun localHistoryParentIdsBody(): String {
        val text = source("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
        val start = text.indexOf("private suspend fun localHistoryParentIds(")
        assertTrue("localHistoryParentIds is gone", start >= 0)
        val end = text.indexOf("private fun normalizeMediaType(", start)
        assertTrue("localHistoryParentIds has no readable end", end > start)
        return text.substring(start, end)
    }

    @Test
    fun `the offline twin cache is read before the live lookup`() {
        val body = localHistoryParentIdsBody()

        assertTrue(
            "Detail must read the GLOBAL resolution cache, never the profile's",
            body.contains("WatchHistoryDatabase.resolutionCacheDao(app)") &&
                body.contains(".parentIdFlavors(parentId)")
        )
        assertTrue(
            "and never the profile-scoped history DAO",
            !body.contains("historyDao.parentIdFlavors")
        )
        assertTrue(
            "the cached twins must reach the shared rule",
            body.contains("cachedFlavors = cachedFlavors")
        )
        assertTrue(
            "the live TMDB twin is still resolved as a supplement",
            body.contains("tmdbRepository.resolveImdbId(")
        )
    }

    @Test
    fun `the rule is the one shared with every local history read`() {
        val body = localHistoryParentIdsBody()

        assertTrue(
            "Detail must not build the form list by hand",
            body.contains("LocalHistoryIdForms.of(")
        )
    }

    @Test
    fun `the cache read is the save path's own flavor query`() {
        val dao = source("com/kennyb1201/kbstream/data/cache/ImdbResolutionDao.kt")
        val start = dao.indexOf("suspend fun parentIdFlavors(")
        assertTrue("parentIdFlavors is gone from the resolution DAO", start >= 0)

        val query = dao.substring((start - 1400).coerceAtLeast(0), start)
        assertTrue(
            "the query must resolve both directions of the twin",
            query.contains("imdb_resolution_cache") &&
                query.contains("tmdb:' || tmdbId")
        )
        assertTrue(
            "and must not live on the profile-scoped history DAO",
            !source("com/kennyb1201/kbstream/data/history/WatchHistoryDao.kt")
                .contains("suspend fun parentIdFlavors(")
        )
    }
}
