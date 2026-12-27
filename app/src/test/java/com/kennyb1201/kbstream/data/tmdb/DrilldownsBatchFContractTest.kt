package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.data.kb.kbDiscoverFilters
import com.kennyb1201.kbstream.data.kb.kbMostVotedSort
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drilldowns Batch F contracts: paging identity, partial/empty honesty, header
 * computation and TOP RATED ordering. Pure floors/sorts/cache rules are driven
 * directly; wiring that lives in Android ViewModels is pinned in source.
 */
class DrilldownsBatchFContractTest {

    private val sourceRoot: File by lazy {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    @Test
    fun `TOP RATED uses rating sorts and named per-media floors everywhere`() {
        assertEquals(500, TmdbRailFloors.topRatedVoteFloor(isTv = false))
        assertEquals(200, TmdbRailFloors.topRatedVoteFloor(isTv = true))

        val railPages = source("com/kennyb1201/kbstream/data/tmdb/TmdbRailPages.kt")
        assertFalse(
            "no TOP RATED rail may sort by vote count",
            railPages.contains("\"vote_count.desc\"")
        )
        assertTrue(railPages.contains("repo.minTopRatedVoteCount(isTv = false)"))
        assertTrue(railPages.contains("repo.minTopRatedVoteCount(isTv = true)"))
        assertTrue(
            "every TOP RATED arm asks for rating order",
            Regex("vote_average\\.desc").findAll(railPages).count() >= 6
        )

        val repo = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("\"TOP RATED\" -> \"vote_average.desc\""))
        assertTrue(repo.contains("\"voted\" -> \"vote_average.desc\""))
        assertTrue(repo.contains("\"TOP RATED\" -> \"vote_average.desc\""))

        assertEquals("vote_average.desc", kbMostVotedSort("top_rated"))
        assertEquals("vote_average.desc", kbMostVotedSort("vote_average.desc"))
        assertEquals(
            "a Discovery source's TOP RATED floor is the movie floor",
            500,
            kbDiscoverFilters("top_rated", null, "movie")?.voteCountGte ?: -1
        )
        assertEquals(
            "a Discovery source's TOP RATED floor is the TV floor",
            200,
            kbDiscoverFilters("top_rated", null, "tv")?.voteCountGte ?: -1
        )
        assertNull(kbDiscoverFilters("popularity.desc", null, "movie"))
    }

    @Test
    fun `rail paging keeps same-id twins and source hasMore`() {
        val repo = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("internal const val TMDB_DISCOVER_PAGE_SIZE = 20"))
        assertTrue(repo.contains("val hasMore: Boolean = items.isNotEmpty()"))
        assertTrue(
            "rail dedupe identity includes media type",
            repo.contains("results.distinctBy { \"\${it.mediaType.lowercase()}:\${it.item.id}\" }")
        )
        assertTrue(repo.contains("hasMore = sourceHasMore"))
        assertTrue(
            "page hasMore comes from the source's raw page size",
            repo.contains("hasMore = first.size >= TMDB_DISCOVER_PAGE_SIZE")
        )

        val tagVm = source("com/kennyb1201/kbstream/ui/tag/TagViewModel.kt")
        val studioVm = source("com/kennyb1201/kbstream/ui/studio/StudioViewModel.kt")
        val decadeVm = source("com/kennyb1201/kbstream/ui/decade/DecadeViewModel.kt")
        listOf("tag" to tagVm, "studio" to studioVm, "decade" to decadeVm)
            .forEach { (page, vm) ->
                assertTrue("$page: hasMore comes from the source answer", vm.contains("hasMore = section.hasMore"))
                assertTrue(
                    "$page: resolved ids accumulate across pages",
                    vm.contains("_resolvedIds.value = _resolvedIds.value + newResolvedIds")
                )
            }
    }

    @Test
    fun `load-more failure has a visible retry tail on every drilldown`() {
        val tagVm = source("com/kennyb1201/kbstream/ui/tag/TagViewModel.kt")
        val studioVm = source("com/kennyb1201/kbstream/ui/studio/StudioViewModel.kt")
        val decadeVm = source("com/kennyb1201/kbstream/ui/decade/DecadeViewModel.kt")
        assertTrue(tagVm.contains("val loadFailed: Boolean = false"))
        assertTrue(studioVm.contains("val loadFailed: Boolean = false"))
        assertTrue(decadeVm.contains("import com.kennyb1201.kbstream.ui.tag.RailPagingState"))
        listOf("tag" to tagVm, "studio" to studioVm, "decade" to decadeVm)
            .forEach { (page, vm) ->
                assertTrue("$page: failures set loadFailed", vm.contains("loadFailed = true"))
                assertTrue("$page: failed repository pages are thrown", vm.contains("if (page.failed) throw IllegalStateException"))
            }

        listOf(
            "com/kennyb1201/kbstream/ui/tag/TagScreen.kt",
            "com/kennyb1201/kbstream/ui/studio/StudioScreen.kt",
            "com/kennyb1201/kbstream/ui/decade/DecadeScreen.kt"
        ).forEach { path ->
            val screen = source(path)
            assertTrue("$path: tail retries the failed page", screen.contains("RailPageTail.FAILED"))
            assertTrue(
                "$path: the infinite sentinel stops auto-looping while failed",
                screen.contains("hasMore = hasMore && !loadFailed")
            )
        }

        val mobile = source("com/kennyb1201/kbstream/ui/mobile/BrowseSectionsMobile.kt")
        assertTrue(mobile.contains("val loadFailed: Boolean = false"))
        assertTrue(mobile.contains("home_couldnt_load_more_tap_to_retry"))
    }

    @Test
    fun `partial pages retry on re-entry and the session cache records completeness`() {
        val section = StudioSection(
            title = "MOVIES · POPULAR",
            items = listOf(StudioItem(TmdbDiscoverItem(id = 1, title = "One"), "movie"))
        )
        val cache = BrowseRailSessionCache()
        cache.store("genre|12", mapOf(0 to section), complete = false)
        assertTrue(cache.isPartial("genre|12"))

        cache.store("genre|12", mapOf(0 to section))
        assertFalse(cache.isPartial("genre|12"))

        cache.markPartial("genre|12")
        assertTrue(cache.isPartial("genre|12"))
        cache.clear()
        assertFalse(cache.isPartial("genre|12"))

        listOf(
            "com/kennyb1201/kbstream/ui/tag/TagViewModel.kt",
            "com/kennyb1201/kbstream/ui/studio/StudioViewModel.kt",
            "com/kennyb1201/kbstream/ui/decade/DecadeViewModel.kt"
        ).forEach { path ->
            val vm = source(path)
            assertTrue("$path: partial guard refuses the same-route shortcut", vm.contains("!_partialFailure.value"))
            assertTrue("$path: partial cache is marked", vm.contains("BrowseRailCache.markPartial(cacheKey)"))
            assertTrue("$path: failed legs are reported by the stream", vm.contains("onFailedRails"))
        }
        val cacheSource = source("com/kennyb1201/kbstream/data/tmdb/BrowseRailCache.kt")
        assertTrue(cacheSource.contains("complete: Boolean = true"))
        assertTrue(cacheSource.contains("retryKeys.contains(scoped) || session.isPartial(scoped)"))
    }

    @Test
    fun `blank key and partial failures read honestly`() {
        val repo = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("fun isTmdbConfigured(): Boolean = apiKey.isNotBlank()"))
        assertTrue(
            "a missing network page never falls back to the company brand",
            repo.contains("val networkDetail = runCatchingCancellable { api.getNetworkDetail(entityId, apiKey) }") &&
                repo.contains("return networkDetail?.takeIf { !it.name.isNullOrBlank() }")
        )
        val entity = repo.substringAfter("suspend fun getEntityDetail(")
        val networkBlock = entity
            .substringAfter("if (isNetwork) {")
            .substringBefore("return runCatchingCancellable { api.getCompanyDetail")
        assertFalse(networkBlock.contains("getCompanyDetail"))

        val collectionVm = source("com/kennyb1201/kbstream/ui/collection/CollectionViewModel.kt")
        assertTrue(collectionVm.contains("tmdbRepository.getCollectionTotalCount(collectionId)"))
        assertTrue("blank key is unconfigured, not empty", collectionVm.contains("!tmdbRepository.isTmdbConfigured()"))

        val collectionScreen = source("com/kennyb1201/kbstream/ui/collection/CollectionScreen.kt")
        assertTrue(collectionScreen.contains("totalCount = collectionTotal"))
        assertTrue(collectionScreen.contains("library_type_empty_movies"))
        val collectionMobile = source("com/kennyb1201/kbstream/ui/mobile/CollectionScreenMobile.kt")
        assertTrue(collectionMobile.contains("val baseParts = remember(collectionRaw, collectionSort)"))
        assertTrue(collectionMobile.contains("sequence = baseParts"))

        val kbLayouts = source("com/kennyb1201/kbstream/ui/kb/KBFolderLayouts.kt")
        assertTrue(kbLayouts.contains("FolderFailedSources(state.failedSources)"))
        assertTrue(
            "hero seeds from visible rails only",
            kbLayouts.indexOf("val visibleRails = remember(") <
                kbLayouts.indexOf("Seed/reconcile the hero from the VISIBLE rails only")
        )
        val kbMobile = source("com/kennyb1201/kbstream/ui/mobile/KBFolderScreenMobile.kt")
        assertTrue(kbMobile.contains("folderCountLoadedOnly"))
        assertTrue(kbMobile.contains("R.string.player_sub_loaded"))

        val studio = source("com/kennyb1201/kbstream/ui/studio/StudioScreen.kt")
        assertTrue(studio.contains("isNetwork && ->") || studio.contains("isNetwork -> stringResource(R.string.app_network)"))
    }

    @Test
    fun `pinned grid restore fails with retry instead of reading as empty`() {
        val pinnedSource = source("com/kennyb1201/kbstream/ui/home/PinnedListGridPagingSource.kt")
        assertTrue(pinnedSource.contains("LoadResult.Error(e)"))
        val homeVm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        assertTrue(homeVm.contains("PinnedListGridPagingSource {"))
        assertTrue(homeVm.contains("?: throw IllegalStateException(\"pinned list unavailable\")"))
        val catalogSource = source("com/kennyb1201/kbstream/ui/home/CatalogGridPagingSource.kt")
        assertTrue(catalogSource.contains("\"\${meta.type.lowercase()}:\${meta.id}\""))
        assertTrue(catalogSource.contains("isHidden: (MetaPreview) -> Boolean"))
    }
}
