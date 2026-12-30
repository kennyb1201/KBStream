package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Pick Something rebuild: valid rating floor, honest Everywhere leg,
 * paste-able shuffle diagnostics, the aligned finished-title rule, and the
 * caption-aware grid landing wires.
 */
class PickerShuffleRebuildTest {

    private fun candidate(
        key: String,
        name: String = key,
        watch: PickerWatch = PickerWatch.NONE,
        inLibrary: Boolean = false,
        inWatchlist: Boolean = false,
        inContinue: Boolean = false,
        inCatalog: Boolean = false,
        rating: Double? = null
    ) = PickerCandidate(
        key = key,
        id = key,
        name = name,
        type = "movie",
        watch = watch,
        inLibrary = inLibrary,
        inWatchlist = inWatchlist,
        inContinue = inContinue,
        inCatalog = inCatalog,
        rating = rating
    )

    @Test
    fun `the rating floor is on TMDB's 0 to 10 scale and a catalog fixture is non-empty`() {
        val floor = PickerCatalogRules.VOTE_AVERAGE_FLOOR
        assertTrue("floor must be a valid TMDB vote_average value", floor in 0..10)
        assertTrue("the floor still filters out poor titles", floor > 0)
        assertTrue("the vote-count floor is a real count", PickerCatalogRules.VOTE_COUNT_FLOOR > 0)

        val fixture = listOf(
            candidate("movie:tmdb:1", rating = 6.4),
            candidate("movie:tmdb:2", rating = 7.9),
            candidate("movie:tmdb:3", rating = 4.9)
        )
        val kept = fixture.filter { PickerCatalogRules.ratingFloorAllows(it.rating) }
        assertEquals(2, kept.size)
        assertTrue("a valid catalog page fixture must keep rows", kept.isNotEmpty())
        assertFalse(PickerCatalogRules.ratingFloorAllows(null))
    }

    @Test
    fun `an empty successful catalog read is not healthy`() {
        assertEquals(
            PickerCatalogLeg.EMPTY,
            pickerCatalogLegState(everywhereOn = true, loading = false, failed = false, catalogRows = 0)
        )
        assertEquals(
            PickerCatalogLeg.FAILED,
            pickerCatalogLegState(everywhereOn = true, loading = false, failed = true, catalogRows = 0)
        )
        assertEquals(
            PickerCatalogLeg.LOADING,
            pickerCatalogLegState(everywhereOn = true, loading = true, failed = false, catalogRows = 0)
        )
        assertEquals(
            PickerCatalogLeg.LOADED,
            pickerCatalogLegState(everywhereOn = true, loading = false, failed = false, catalogRows = 24)
        )
        assertEquals(
            PickerCatalogLeg.OFF,
            pickerCatalogLegState(everywhereOn = false, loading = false, failed = false, catalogRows = 0)
        )
    }

    @Test
    fun `the shuffle pool follows the grid rule for finished titles`() {
        val finished = candidate(
            "movie:done",
            watch = PickerWatch.COMPLETE,
            inLibrary = true
        )
        assertFalse(
            "Continue Watching off: both grid and shuffle exclude it",
            pickerShufflePool(
                candidates = listOf(finished),
                filters = PickerFilters()
            ).any { it.key == finished.key }
        )
        assertFalse(sourcesAllow(finished, PickerSource.defaults))
        assertTrue(
            "Continue Watching on: the shuffle allows what the grid shows",
            pickerShufflePool(
                candidates = listOf(finished),
                filters = PickerFilters(sources = PickerSource.defaults + PickerSource.CONTINUE)
            ).any { it.key == finished.key }
        )
        assertTrue(sourcesAllow(finished, PickerSource.defaults + PickerSource.CONTINUE))
    }

    @Test
    fun `the shuffle diagnostics count every source and the applied chips`() {
        val local = listOf(candidate("movie:local", inLibrary = true))
        val cont = listOf(candidate("movie:continue", inContinue = true))
        val catalog = listOf(candidate("movie:catalog", inCatalog = true))
        val filters = PickerFilters(
            runtime = PickerRuntime.UNDER_90,
            mood = PickerMood.TENSE,
            sources = setOf(PickerSource.EVERYWHERE, PickerSource.CONTINUE)
        )
        val pool = pickerShufflePool(local + cont + catalog, filters = filters)
        val diag = pickerPoolDiagnostics(local, cont, catalog, pool, filters)
        assertEquals(1, diag.local)
        assertEquals(1, diag.continueWatching)
        assertEquals(1, diag.catalog)
        assertEquals(pool.size, diag.pool)
        assertEquals(filters, diag.filters)
    }

    // ── wiring and copy ────────────────────────────────────────────────────

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $relative")
    }

    @Test
    fun `the view model uses the valid floor, client re-check and diagnostics`() {
        val vm = source("ui/search/PickerViewModel.kt")
        assertTrue(vm.contains("val VOTE_AVERAGE_FLOOR = PickerCatalogRules.VOTE_AVERAGE_FLOOR"))
        assertTrue(vm.contains("voteAverageGte = VOTE_AVERAGE_FLOOR"))
        assertTrue(vm.contains("PickerCatalogRules.ratingFloorAllows(row.voteAverage)"))
        assertTrue(vm.contains("_shuffleDiagnostics.value = pickerPoolDiagnostics("))
        assertTrue(vm.contains("PickerCatalogRules.ratingFloorAllows("))
        assertFalse("the old impossible 55 floor must be gone", vm.contains("VOTE_AVERAGE_FLOOR = 55"))
    }

    @Test
    fun `the picker screen makes empty feedback prominent and names the catalog leg`() {
        val screen = source("ui/search/PickerScreen.kt")
        assertTrue(screen.contains("R.string.picker_shuffle_empty_hint"))
        assertTrue(screen.contains("R.string.picker_shuffle_diag"))
        assertTrue(screen.contains("style = MaterialTheme.typography.titleMedium"))
        assertTrue(screen.contains("val catalogLeg = pickerCatalogLegState("))
        assertTrue(screen.contains("catalogLegText(catalogLeg, catalogCount)"))
        assertTrue(screen.contains("R.string.picker_catalog_empty_title"))
        assertFalse(
            "the old bodySmall-only empty line is gone",
            screen.contains("text = stringResource(R.string.picker_shuffle_empty),\n                    color = KBTextLo,\n                    style = MaterialTheme.typography.bodySmall")
        )
    }

    @Test
    fun `the picker and sibling grids install the caption-aware landing`() {
        val picker = source("ui/search/PickerScreen.kt")
        assertTrue(picker.contains("PosterGridLandingSpec("))
        assertTrue(picker.contains("CompositionLocalProvider(LocalBringIntoViewSpec provides landingSpec)"))
        assertTrue(picker.contains("onSizeChanged { onCaptionHeight(it.height) }"))

        val catalog = source("ui/home/CatalogGridScreen.kt")
        assertTrue(catalog.contains("PosterGridLandingSpec("))
        assertTrue(catalog.contains("CompositionLocalProvider(LocalBringIntoViewSpec provides posterLanding)"))
        assertTrue(catalog.contains("Modifier.onSizeChanged { size ->"))

        val seeAll = source("ui/browse/BrowseRailSeeAll.kt")
        assertTrue(seeAll.contains("PosterGridLandingSpec("))
        assertTrue(seeAll.contains("CompositionLocalProvider(LocalBringIntoViewSpec provides landingSpec)"))
    }

    @Test
    fun `all shipped locales carry the new picker keys`() {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var res: File? = null
        while (dir != null && res == null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/res")
                if (candidate.isDirectory) res = candidate
            }
            dir = dir.parentFile
        }
        val resDir = res ?: throw AssertionError("res root missing")
        val keys = listOf(
            "picker_shuffle_empty",
            "picker_shuffle_empty_hint",
            "picker_shuffle_diag",
            "picker_catalog_leg_loading",
            "picker_catalog_leg_loaded",
            "picker_catalog_leg_empty",
            "picker_catalog_leg_failed",
            "picker_catalog_empty_title",
            "picker_catalog_empty_hint"
        )
        listOf("values", "values-es", "values-de", "values-ja", "values-fr").forEach { locale ->
            val strings = File(resDir, "$locale/strings.xml").readText()
            keys.forEach { key ->
                assertTrue("$locale missing $key", strings.contains("<string name=\"$key\">"))
            }
        }
    }
}
