package com.kennyb1201.kbstream.data.watched

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An EXPLICIT mark on the active profile is never swallowed - and after spec
 * 2026-12-01 there is nothing left for it to be exempted FROM.
 *
 * The filter's evidence is name+type ownership (`TitleProfileOwnership`), so a
 * title the kids profile has watched counted as owned elsewhere even after the
 * viewer marked it here - and the publish stripped their own mark off every
 * surface while the write sat intact in this profile's override store. Field
 * report: Spider-Man: Brand New Day did not badge after Mark as watched, while
 * Ali G (owned by nobody) did. The fix then was an exemption: explicit local
 * override > ownership filter > tracker-derived state.
 *
 * SUPERSEDED (spec 2026-12-01). The filter is gone from every badge and card
 * site - Detail first, then Home, Continue Watching, Library, Search, Actor,
 * Collection, Decade, Studio and Tag - because every tracker leg resolves per
 * ACTIVE profile, so the filter only withheld the viewer's own signed-in state.
 * There is no precedence question left: the mark writes this profile's own rows
 * and override, and every surface publishes them directly.
 *
 * What this file still protects: (1) the override store the badges OR in is one
 * accessor over the marks the viewer actually made, twin expanded and read live
 * ([WatchedStatusRepository.explicitWatchedOverrideKeys]) - no new store, no new
 * key; (2) no badge/card site carries an ownership filter any more, pinned over
 * the whole tree so a new screen cannot reintroduce the gate; (3) the
 * ownership predicate itself survives only for its write-side consumer. These
 * pins are source-text because each site is a lambda inside an Android view
 * model; [ExplicitMarkExemptionTest] exercises the set itself.
 */
class ExplicitMarkBeatsOwnershipContractTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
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

    /** The `src/main/java` directory the other helpers read files out of. */
    private fun sourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun count(src: String, fragment: String): Int =
        src.split(fragment).size - 1

    private val repository: String by lazy { source(REPOSITORY) }
    private val home: String by lazy { source(HOME) }
    private val search: String by lazy { source(SEARCH) }
    private val detail: String by lazy { source(DETAIL) }
    private val library: String by lazy { source(LIBRARY) }

    @Test
    fun `the exemption is the badge resolver's own set, twin expanded`() {
        assertTrue(
            "one accessor, over the set the badges already OR in: read raw, then " +
                "expand the twin through the same memo the resolver uses",
            repository.contains(
                "suspend fun explicitWatchedOverrideKeys(): Set<String> =\n" +
                    "        expandOverrideTwins(localWatchedOverrideKeys())"
            )
        )
        assertFalse(
            "no second store, no new key: the override blob is the only place an " +
                "explicit mark is recorded",
            repository.contains("EXEMPT") && repository.contains("KEY_EXEMPT")
        )
    }

    @Test
    fun `home's badge sites and live collector carry no ownership filter`() {
        // The four filtered sites and the three exemption reads that served them
        // are gone; a mark made here now needs no exemption because nothing
        // subtracts it.
        listOf("keyOwnedByAnotherProfile", "explicitWatchedKeys", "filterNot { key ->")
            .forEach { term ->
                assertFalse("Home must not carry $term", home.contains(term))
            }
        assertTrue(
            "both badge sets publish as the preload resolved them",
            home.contains("_watchedKeys.value = resolvedWatchedKeys") &&
                home.contains("resolvedPartialWatchedKeys - resolvedWatchedKeys")
        )
        assertTrue(
            "and a live event is applied as it arrived, in both sets",
            home.contains("_watchedKeys.value = current") &&
                home.contains("_partialWatchedKeys.value = partial")
        )
    }

    @Test
    fun `search's preload and both live branches carry no ownership filter`() {
        listOf("keyOwnedByAnotherProfile", "explicitWatchedKeys", "filterNot { key ->")
            .forEach { term ->
                assertFalse("Search must not carry $term", search.contains(term))
            }
        assertTrue(
            "the preload publishes both sets directly",
            search.contains("_watchedKeys.value = (_watchedKeys.value + watched).toSet()") &&
                search.contains(
                    "((_partialWatchedKeys.value + partial) - watched).toSet()"
                )
        )
        assertTrue(
            "and the live branches add or remove without a second opinion",
            search.contains("applyWatchStateBatch(") &&
                search.contains("_watchedKeys.value = current") &&
                search.contains("_partialWatchedKeys.value = partial")
        )
        assertFalse(
            "the old gate shape must not come back",
            search.contains("if (keyOwnedByAnotherProfile(update.key)) {")
        )
    }

    @Test
    fun `the five browse pages carry no ownership predicate`() {
        browsePages.forEach { (name, path) ->
            val src = source(path)
            listOf(
                "siblingOwnedMarkerIdsFor",
                "keyOwnedByAnotherProfile",
                "explicitWatchedKeys",
                "explicitWatchedOverrideKeys"
            ).forEach { term ->
                assertFalse("$name must not carry $term", src.contains(term))
            }
            assertTrue(
                "$name publishes its eye set as a plain Set subtraction",
                src.contains(".toSet() - watchedKeys.value")
            )
        }
    }

    /**
     * SUPERSEDED (spec 2026-12-01): Detail has no ownership filter left to
     * exempt, because the gate it exempted is gone. The explicit mark still
     * wins - it writes this profile's own rows and override, and both surfaces
     * publish them unconditionally now - so what this pin has to protect is
     * that the poster pass is NOT re-narrowed by a sibling's ownership.
     */
    @Test
    fun `detail's poster badges are not narrowed by a sibling's ownership`() {
        listOf("ownedElsewhere", "withheldElsewhere", "explicitWatched")
            .forEach { term ->
                assertFalse(
                    "no ownership bookkeeping survives on the poster pass: $term",
                    detail.contains(term)
                )
            }
        assertFalse(
            "and no poster site filters on a TMDB id set",
            detail.contains("filterNot { item -> item.tmdbId in")
        )
        assertTrue(
            "both badge sets ask the repository directly",
            count(detail, "matches = watchedStatusRepository::isWatchedCached") == 1 &&
                count(
                    detail,
                    "matches = watchedStatusRepository::isPartiallyWatchedCached"
                ) == 1
        )
    }

    /**
     * SUPERSEDED (spec 2026-12-01): there is no "who owns this title" branch on
     * the episode publish any more. A mark made here is a local row, and local
     * rows ride the same merged build as every tracker leg - which is per active
     * profile - so the mark needs no exemption: it simply publishes.
     */
    @Test
    fun `detail publishes this profile's own episode rows beside every tracker leg`() {
        assertTrue(
            "local completed ids are per-profile by construction, so they always publish",
            detail.contains("_completedEpisodeIds.value = completedEntries.map { it.id }.toSet()")
        )
        val publish = detail.substringAfter("private fun publishWatchedEpisodeKeys(")
            .substringBefore("/**")
        assertTrue(
            "the local rows are part of the ONE merged build",
            publish.contains("localCompletedEntries = localCompletedEntries") &&
                publish.contains("_watchedEpisodeKeys.value =")
        )
        assertTrue(
            "and the tracker slices are unioned beside them, not behind a gate",
            publish.contains("mdbListWatchedEpisodes") &&
                !publish.contains("detailOwnedByAnotherProfile")
        )
        assertFalse(
            "no publish of the local slice alone",
            publish.contains("_watchedEpisodeKeys.value = localSlice")
        )
    }

    @Test
    fun `library has no badge gate left to exempt`() {
        // The row's badge is this profile's own state; with no ownership filter
        // in the enrichment there is nothing to exempt a mark from - it simply
        // resolves into the badge like every other key.
        listOf(
            "explicitBadgeKeys",
            "explicitlyMarked",
            "explicitWatchedOverrideKeys",
            "titleOwnedByAnotherProfile"
        ).forEach { term ->
            assertFalse("Library must not carry $term", library.contains(term))
        }
        assertTrue(
            "and the eye still yields to the checkmark",
            library.contains("watched == null") &&
                library.contains("imdbId != null")
        )
    }

    /*
     * ── every rail, not just the one in the report ───────────────────────
     *
     * The field report named one pinned rail, but the filter is not rail-wide
     * by construction: Home publishes ONE pair of key sets and every rail
     * (Top Today, catalog rails, add-on rails, Because You Watched, the catalog
     * grid) draws its badge from them. So the fix has to be proven over the
     * whole tree rather than over the ten files the spec happened to list -
     * otherwise the next rail added copies the bare filter and the same bug
     * comes back on a different row of cards.
     */

    @Test
    fun `every ownership filter in the tree exempts an explicit mark`() {
        // Walks the whole source tree, so a filter added later in a file this
        // spec never mentions fails here instead of on Kenny's TV.
        val sourceRoot = sourceRoot()
        val offenders = mutableListOf<String>()
        var sites = 0
        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val lines = file.readLines()
                lines.forEachIndexed { index, raw ->
                    val line = raw.trim()
                    // Comments describe the rule, and the declarations ARE it.
                    if (line.startsWith("//") || line.startsWith("*") ||
                        line.startsWith("/*")
                    ) return@forEachIndexed
                    if (!line.contains("keyOwnedByAnotherProfile(")) return@forEachIndexed
                    if (line.contains("fun keyOwnedByAnotherProfile(")) return@forEachIndexed
                    sites++
                    // A filter is a lambda that may wrap, so the exemption is
                    // read from the call and the next two lines. Nothing in
                    // the tree puts it further away than that.
                    val window = lines.subList(index, minOf(lines.size, index + 3))
                        .joinToString(" ")
                    if (!window.contains("!in explicitWatched")) {
                        offenders += "${file.name}:${index + 1}: $line"
                    }
                }
            }

        assertEquals(
            "no badge or card site filters on sibling ownership any more (spec " +
                "2026-12-01): the legs resolve per active profile, so such a filter " +
                "can only strip the viewer's own signed-in state",
            emptyList<String>(),
            offenders
        )
        assertEquals(
            "and the sweep must be looking at the tree at all - zero filter sites " +
                "is the assertion, not a broken walk (it found 18 at the pre-spec tip: " +
                "Home x4, Search x4, five browse pages x2)",
            0,
            sites
        )
    }

    @Test
    fun `no rail builds its own watched state`() {
        // HomeScreen draws the badge for EVERY rail - pinned top lists, catalog
        // rails, add-on rails, built-ins - from `viewModel.watchedKeys` /
        // `partialWatchedKeys`, which are the two exempted sets. A rail that
        // asked the repository itself would have to re-implement the filter.
        val screen = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        assertFalse(
            "a rail reading the repository could bypass the exemption",
            screen.contains("WatchedStatusRepository") ||
                screen.contains("isWatchedCached") ||
                screen.contains("preloadAndGetWatchedKeys")
        )
        assertTrue(
            "both badge sets come from the ViewModel that publishes them (and no " +
                "longer filters them)",
            screen.contains("viewModel.watchedKeys.collectAsStateWithLifecycle()") &&
                screen.contains("viewModel.partialWatchedKeys.collectAsStateWithLifecycle()")
        )
        val grid = source("com/kennyb1201/kbstream/ui/home/CatalogGridScreen.kt")
        assertTrue(
            "the full catalog grid is a rail too: same two sets, same exemption",
            grid.contains("viewModel.watchedKeys.collectAsStateWithLifecycle()") &&
                grid.contains("viewModel.partialWatchedKeys.collectAsStateWithLifecycle()")
        )
        // KB folders apply NO ownership filter at all (spec 4.6), so there is
        // nothing there to strip an explicit mark: pinned that way on purpose.
        val kb = source("com/kennyb1201/kbstream/ui/kb/KBFolderViewModel.kt")
        assertFalse(
            "if a KB rail ever gains the filter it must gain the exemption with it",
            kb.contains("keyOwnedByAnotherProfile") || kb.contains("titleOwnedByAnotherProfile")
        )
    }

    @Test
    fun `no view model caches a sibling-ownership answer`() {
        // The filter is gone, so nothing needs an exemption cache - and nothing
        // may smuggle the filter back in through a field either. A cached owner
        // set would also outlive a profile switch, which is the bug class the
        // CW snapshot fixed with owner-stamping rather than a gate.
        val files = listOf(HOME, SEARCH, DETAIL, LIBRARY) + browsePages.map { it.second }
        files.forEach { path ->
            val src = source(path)
            listOf(
                "private val explicitWatchedKeys",
                "private var explicitWatchedKeys",
                "private val explicitWatched =",
                "private var siblingOwnedMarkerIds",
                "private val siblingOwnedMarkerIds"
            ).forEach { field ->
                assertFalse("$path must not hold $field", src.contains(field))
            }
        }
    }

    private companion object {
        private const val REPOSITORY =
            "com/kennyb1201/kbstream/data/watched/WatchedStatusRepository.kt"
        private const val HOME = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        private const val SEARCH = "com/kennyb1201/kbstream/ui/search/SearchViewModel.kt"
        private const val DETAIL = "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
        private const val LIBRARY = "com/kennyb1201/kbstream/ui/library/LibraryViewModel.kt"

        private val browsePages = listOf(
            "ActorViewModel" to "com/kennyb1201/kbstream/ui/actor/ActorViewModel.kt",
            "CollectionViewModel" to
                "com/kennyb1201/kbstream/ui/collection/CollectionViewModel.kt",
            "DecadeViewModel" to "com/kennyb1201/kbstream/ui/decade/DecadeViewModel.kt",
            "StudioViewModel" to "com/kennyb1201/kbstream/ui/studio/StudioViewModel.kt",
            "TagViewModel" to "com/kennyb1201/kbstream/ui/tag/TagViewModel.kt"
        )
    }
}
