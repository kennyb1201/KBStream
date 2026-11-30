package com.kennyb1201.kbstream.ui.kb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wiring behind the folder badge and title fixes (spec 2026-11-30), read out
 * of the sources because the view model needs Android, a profile and a network.
 *
 * The RULES are asserted as behaviour in `KBBadgePlanTest` and
 * `KBAddonRailTitleTest`. This pins that each file APPLIES them, at the points
 * that can silently regress:
 *
 *  - the folder's badge pass plans the addon ids, warms the `tt` keys, resolves
 *    the rest under the shared semaphore, and caches before it publishes;
 *  - both badge flows read a resolved TMDB id in place of `item.tmdbId`;
 *  - the `tvdb:` resolution is the lightweight `/find` twin, never a full detail
 *    fetch;
 *  - the loader hands `railTitleFor` the folder's title;
 *  - FOLLOW_LAYOUT draws the folder's title, between hero and tabs.
 */
class KBFolderBadgeTitleWiringContractTest {

    private val vm by lazy { source(FOLDER_VM) }
    private val loader by lazy { source(CONTENT_LOADER) }
    private val layouts by lazy { source(FOLDER_LAYOUTS) }
    private val tmdb by lazy { source(TMDB_REPOSITORY) }

    private val badgePass by lazy {
        vm.substringAfter("private suspend fun resolveAndPreload(")
            .substringBefore("private suspend fun resolveAddonTmdbIds(")
    }

    private val addonResolve by lazy {
        vm.substringAfter("private suspend fun resolveAddonTmdbIds(")
            .substringBefore("/**\n     * A tile press")
    }

    // ── F1.1/F1.2/F1.3: the pass ──────────────────────────────────────────

    @Test
    fun `the pass plans the addon ids instead of assuming they need nothing`() {
        assertTrue(
            "the plan is built from the addon items (those with no tmdbId)",
            badgePass.contains("planKbBadgePass(") &&
                badgePass.contains("KBBadgeCandidate(rawId = item.id, mediaType = normalized)")
        )
        assertTrue(
            "the old assumption - 'addon items already carry imdb ids' - is gone: it " +
                "held for some catalogs and not for the ones Kenny's folders use",
            !badgePass.contains("item.tmdbId?.let { WatchedStatusKeys.tmdbKeyId(it) to normalized }")
        )
    }

    @Test
    fun `the tt keys are warmed before anything is resolved`() {
        val warm = badgePass.indexOf("preload(badgePass.imdbKeys.distinct())")
        val resolve = badgePass.indexOf("resolveAddonTmdbIds(")
        assertTrue("the warm keys are preloaded", warm >= 0)
        assertTrue(
            "ahead of the network, so a tt item badges while its resolution is " +
                "still in flight, capped out, or failed",
            warm < resolve
        )
    }

    @Test
    fun `the resolved id is cached before it is published`() {
        val preload = badgePass.indexOf("WatchedStatusKeys.tmdbKeyId(tmdbId) to target.mediaType")
        val publish = badgePass.indexOf("_resolvedTmdbIds.value = _resolvedTmdbIds.value + addonTmdbIds")
        assertTrue("the tmdb flavor is preloaded", preload >= 0)
        assertTrue("the map is published", publish >= 0)
        assertTrue(
            "cache first: the badge flow recomputes the moment the map changes, and " +
                "an un-preloaded tmdb key reads as unwatched",
            preload < publish
        )
    }

    @Test
    fun `both badge flows read the resolved id in place of item tmdbId`() {
        assertEquals(
            "watched keys AND the eye twin - the shape must not be left half-fixed",
            2,
            vm.split("resolvedTmdb[kbBadgeItemKey(item.id, normalized)]").size - 1
        )
        assertEquals(
            "both flows subscribe to the resolved map, or the id would arrive " +
                "without a recomputation",
            2,
            vm.split("_resolvedIds,\n        _resolvedTmdbIds,").size - 1
        )
        assertTrue(
            "the item's own tmdbId still wins when it has one",
            vm.contains("val tmdbId = item.tmdbId") &&
                vm.contains("?: resolvedTmdb[kbBadgeItemKey(item.id, normalized)]")
        )
    }

    @Test
    fun `addon resolution runs under the shared semaphore, capped`() {
        assertTrue(
            "the same eight-permit budget the TMDB->IMDb batch lives under",
            addonResolve.contains("imdbResolveSemaphore.withPermit")
        )
        assertTrue(
            "a tt id goes through the existing reverse resolver, not a copy of it",
            addonResolve.contains("tmdbRepository.resolveTmdbId(")
        )
        assertTrue(
            "and a tvdb id through the new twin",
            addonResolve.contains("tmdbRepository.resolveTvdbIdToTmdb(") &&
                addonResolve.contains("\"tvdb_id\" ->")
        )
        assertTrue(
            "the cap is the same 300 the TMDB batch uses",
            badgePass.contains("limit = KB_BADGE_TARGET_LIMIT")
        )
        assertTrue(
            "a failure answers empty rather than throwing the folder away",
            addonResolve.contains("emptyMap()")
        )
    }

    // ── the repository twin ───────────────────────────────────────────────

    @Test
    fun `the tvdb resolver is one find, cached, and never a detail fetch`() {
        val twin = tmdb.substringAfter("suspend fun resolveTvdbIdToTmdb(")
            .substringBefore("Records an already-known IMDB<->TMDB pair")
        assertTrue(
            "one /find with the tvdb source - the endpoint already accepts it",
            twin.contains("api.find(trimmedId, apiKey, \"tvdb_id\")")
        )
        assertTrue(
            "the same 30-day TTL as the IMDb direction",
            twin.contains("imdbResolutionTtlMs")
        )
        assertTrue(
            "a definitive answer is cached, a failure records nothing",
            twin.contains("tmdbFromTvdbMemoryCache[cacheKey] = now to tmdbId") &&
                twin.contains("if (found.isSuccess) recordResolutionMiss(")
        )
        assertFalse(
            "NOT the whole detail fetch: that is a TmdbDetail per item, the wrong " +
                "cost for a badge key",
            twin.contains("fetchEnrichedMetaCached") ||
                twin.contains("fetchEnrichedMetaProjection")
        )
        assertTrue(
            "results are read off the typed lists, by media type",
            twin.contains("tvResults.firstOrNull()?.id") &&
                twin.contains("movieResults.firstOrNull()?.id")
        )
        assertTrue(
            "and the cache is bounded and released with the others",
            tmdb.contains("pruneCache(tmdbFromTvdbMemoryCache") &&
                tmdb.contains("tmdbFromTvdbMemoryCache.clear()")
        )
    }

    // ── F2: the title ─────────────────────────────────────────────────────

    @Test
    fun `the loader hands the rail title the folder's own title`() {
        assertTrue(
            "the folder is in hand at the call site",
            loader.contains("title = railTitleFor(source, folder.title)")
        )
        assertTrue(
            "and the fallback rule is the shared pure one",
            loader.contains("private fun railTitleFor(source: KBSource, folderTitle: String)") &&
                loader.contains("return kbAddonRailTitle(")
        )
        assertTrue(
            "the addon name is the last resort, after the folder's title",
            loader.contains("folderTitle = folderTitle,") &&
                loader.contains("addonName = addon?.displayName,")
        )
    }

    @Test
    fun `FOLLOW_LAYOUT draws the folder title between hero and tabs`() {
        val follow = layouts.substringAfter("private fun FollowHomeLayout(")
            .substringBefore("private fun RowsLayout(")
        val hero = follow.indexOf("FolderHero(")
        val title = follow.indexOf("FolderTitleBlock(state.folder)")
        val tabs = follow.indexOf("SourceTabs(state, selectedSourceId, onSelectSource)")
        assertTrue("the title block is composed in this layout", title >= 0)
        assertTrue("below the hero, which keeps the focused item's art", hero in 0 until title)
        assertTrue("and above the source chips", tabs > title)
    }

    @Test
    fun `the other layouts keep their own title block`() {
        assertEquals(
            "one call per layout that renders a page header: FOLLOW, ROWS, GRID",
            3,
            layouts.split("FolderTitleBlock(state.folder)").size - 1
        )
    }

    // ── the press and the menu read the pass's answer (2026-11-30, L3) ────

    @Test
    fun `navigation and the watch menu read the id the badge pass resolved`() {
        // The drift this pins: the pass computed and filed a `tvdb:` item's TMDB
        // id, and neither navigation path read it - so a badged item did nothing
        // on tap and its menu toggle wrote nothing. One helper is now the only
        // reader, so the two paths cannot answer differently again.
        val navigate =
            vm.substringAfter("fun resolveAndNavigate(").substringBefore("fun markAsWatched(")
        val mark =
            vm.substringAfter("private suspend fun resolveForWatchAction(")
                .substringBefore("private fun resolvedTmdbId(")
        val helper = vm.substringAfter("private fun resolvedTmdbId(")

        assertTrue(
            "the press hands the rule the id the pass filed",
            navigate.contains("resolvedTmdbId = resolvedTmdbId(item, normalized)")
        )
        assertTrue(
            "and the menu toggle does too, or the two paths drift apart exactly as they did",
            mark.contains("val tmdbId = item.tmdbId ?: resolvedTmdbId(item, normalizedType)")
        )
        assertTrue(
            "both read the map the badge flows read, under the same item key",
            helper.contains("_resolvedTmdbIds.value[kbBadgeItemKey(item.id, normalizedType)]") &&
                vm.contains("resolvedTmdb[kbBadgeItemKey(item.id, normalized)]")
        )
        assertTrue(
            "no tap-time resolution: repeating the pass's `/find` could race its filing, " +
                "and the answer is already in the map",
            !navigate.contains("resolveTvdbIdToTmdb(") &&
                !mark.contains("resolveTvdbIdToTmdb(")
        )
        assertTrue(
            "both paths pass through the pure rules, so the precedence is checked in one place",
            navigate.contains("kbFolderRouteId(") &&
                mark.contains("kbFolderWatchKeyId(imdbId, tmdbId)")
        )
    }

    // ── test plumbing ─────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(findMainSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainSourceRoot(): File {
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

    private companion object {
        const val FOLDER_VM = "com/kennyb1201/kbstream/ui/kb/KBFolderViewModel.kt"
        const val CONTENT_LOADER = "com/kennyb1201/kbstream/data/kb/KBContentLoader.kt"
        const val FOLDER_LAYOUTS = "com/kennyb1201/kbstream/ui/kb/KBFolderLayouts.kt"
        const val TMDB_REPOSITORY = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
    }
}
