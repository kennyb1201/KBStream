package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wiring around the picker, read from source (spec 2026-12-08, picker).
 *
 * [PickerRulesTest] pins what the picker decides; this pins the two things a
 * unit test of a pure function cannot: WHERE the screen is reachable from, and
 * which reads feed it. Both are load-bearing promises of the spec -
 *
 *  - the entry is at the top of Search, on the television and the phone, and
 *    Home has none of it (no row, rail, chip or billboard entry);
 *  - Everywhere is the catalog through the gated read (`discoverKB`, which
 *    carries the kids ceiling and the digital-release filter), never a new
 *    client or a direct API call, and local rows are vetted for a kids profile
 *    before they can be offered;
 *  - "not tonight" is seven days, per profile, picker-only, and travels through
 *    the same preferences payload as the other dismissals.
 */
class PickerWiringContractTest {

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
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

    private val tv by lazy { source("com/kennyb1201/kbstream/ui/search/SearchScreen.kt") }
    private val browser by lazy { source("com/kennyb1201/kbstream/ui/search/BrowseBrowser.kt") }
    private val screen by lazy { source("com/kennyb1201/kbstream/ui/search/PickerScreen.kt") }
    private val phone by lazy { source("com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt") }
    private val home by lazy { source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt") }
    private val viewModel by lazy { source("com/kennyb1201/kbstream/ui/search/PickerViewModel.kt") }
    private val store by lazy { source("com/kennyb1201/kbstream/data/library/PickerNotTonight.kt") }
    private val sync by lazy { source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt") }

    // ── 6 (first half). the entry is Search's, and only Search's ───────────

    @Test
    fun `the entry sits under the Browse header on both surfaces`() {
        // Spec 2026-12-08 (Kenny): "add the pick somthing chip to under browse
        // header above the browse chips and have the outline same as the browse
        // chips so u can tell its selectsble". One entry, in the browser, drawn
        // as a browse chip.
        assertTrue(
            "the television page hands the browser its picker door",
            tv.contains("onOpenPicker = {") && tv.contains("pickerOpen = true")
        )
        assertTrue(
            "and the browser draws it: under the header, above the category strip",
            browser.contains("if (onOpenPicker != null)") &&
                browser.contains("PickSomethingChip(onClick = onOpenPicker)")
        )
        val chip = browser.indexOf("PickSomethingChip(onClick = onOpenPicker)")
        val strip = browser.indexOf("horizontalScroll(rememberScrollState())")
        val header = browser.indexOf("KBSectionHeader(title = stringResource(R.string.browse_rail_legacy))")
        assertTrue("the browser has a Browse header", header >= 0)
        assertTrue("the chip is drawn under that header", chip > header)
        assertTrue(
            "and above the category strip, so it is one stop before the chips",
            strip > chip
        )
        assertTrue(
            "the phone draws it in the same place, in its own browse chip",
            phone.contains("item(key = \"pick_something\")") &&
                (phone.contains("label = \"Pick something\"") ||
                    phone.contains("R.string.picker_title")) &&
                phone.indexOf("item(key = \"browse_header\")") <
                phone.indexOf("item(key = \"pick_something\")") &&
                phone.indexOf("item(key = \"pick_something\")") <
                phone.indexOf("item(key = \"browse_tabs\")")
        )
    }

    @Test
    fun `the entry is outlined like the browse chips`() {
        assertTrue(
            "the television chip is the category tabs' own plate",
            browser.contains("private fun PickSomethingChip(") &&
                browser.contains("BrowseChipPlate(selected = false, onClick = onClick") &&
                browser.contains("private fun BrowseChipPlate(")
        )
        assertTrue(
            "and the tabs use it too, so the outline, corner and focus ring cannot drift",
            browser.contains("BrowseChipPlate(\n            selected = selected,")
        )
        assertTrue(
            "the phone uses the same chip component as its browse tabs",
            phone.contains("TouchChoiceChip(\n                                label = stringResource(R.string.picker_title)")
        )
    }

    @Test
    fun `the old placement is gone, not duplicated`() {
        listOf(tv to "television", phone to "phone").forEach { (text, name) ->
            assertFalse(
                "$name has no entry under the search field any more",
                text.contains("item(key = \"pick-something\")")
            )
        }
        assertFalse(
            "and the old shared entry composable is gone with it",
            source("com/kennyb1201/kbstream/ui/search/PickerScreen.kt")
                .contains("PickerEntry")
        )
    }

    @Test
    fun `the watch markers come from the app's badge pass, not a picker copy`() {
        assertTrue(
            "the picker asks the same repository Home reads, one preload for both halves",
            viewModel.contains("watchedStatus.preloadAndGetWatchedAndPartialKeys(")
        )
        assertTrue(
            "and builds its keys through the one id rule every badge surface uses",
            viewModel.contains("watchedMarkerPreload(")
        )
        assertTrue(
            "the pass is bounded: ids already answered are not asked again",
            viewModel.contains("private val marked = HashSet<String>()")
        )
        assertTrue(
            "and only one pass runs at a time",
            viewModel.contains("if (marking) return")
        )
        assertTrue(
            "the verdict reaches the rules, so a watched title is excluded",
            source("com/kennyb1201/kbstream/ui/search/PickerRules.kt")
                .contains("if (candidate.watched && PickerSource.CONTINUE !in sources) return false")
        )
        listOf(
            "the grid tile" to screen.indexOf("onClick = { onOpen(candidate) }"),
            "the shuffle popup" to screen.indexOf("onClick = onDetails,")
        ).none { (_, at) -> at < 0 }.let { found ->
            assertTrue("both poster cards are drawn", found)
        }
        assertEquals(
            "and both carry the eye, not just the checkmark",
            2,
            screen.split("isPartiallyWatched = candidate.partiallyWatched").size - 1
        )
    }

    @Test
    fun `Home has no picker anywhere on it`() {
        assertFalse(
            "no row, rail, chip or billboard entry: Home parity is untouched",
            home.contains("PickerScreen") || home.contains("PickSomethingChip")
        )
        assertFalse(
            "and not by its wording either",
            home.contains("Pick something")
        )
    }

    @Test
    fun `Back returns to Search with the query and filters as they were left`() {
        listOf(tv to "television", phone to "phone").forEach { (text, name) ->
            assertTrue(
                "$name keeps the picker as state of the Search page, not a destination",
                text.contains("var pickerOpen by rememberSaveable { mutableStateOf(false) }")
            )
            assertTrue(
                "$name closes onto the page it came from",
                text.contains("onClose = {") && text.contains("pickerOpen = false")
            )
            assertTrue(
                "$name reports the pick through the same title open Search uses",
                text.contains("MetaPreview(")
            )
        }
    }

    // ── 3. the gates ───────────────────────────────────────────────────────

    @Test
    fun `Everywhere is the catalog through the read that owns both gates`() {
        assertTrue(
            "the widening goes through discoverKB, which applies the kids ceiling " +
                "and the digital-release filter itself",
            viewModel.contains("tmdb.discoverKB(")
        )
        assertTrue(
            "and it carries the chips into the query rather than filtering afterwards",
            viewModel.contains("withGenres = moodGenreIds(") &&
                viewModel.contains("withRuntimeLte = cap")
        )
        assertFalse(
            "a second client or a direct API call would be a path around those gates",
            viewModel.contains("discoverTvGeneric(") || viewModel.contains("api.")
        )
    }

    @Test
    fun `a kids profile vets the rows the picker was handed`() {
        assertTrue(
            "the ceiling's own rule is reused, not re-implemented",
            viewModel.contains("tmdb.kidsFilterMetas(")
        )
        assertTrue(
            "and only when the profile has a ceiling at all",
            viewModel.contains("val kids = tmdb.kidsMaxAge() != null") &&
                viewModel.contains("if (!kids && !digital)")
        )
    }

    // ── 4. not tonight ─────────────────────────────────────────────────────

    @Test
    fun `not tonight is seven days, per profile, and picker-only`() {
        assertTrue(
            "the lapse is the rule's own constant, not a number at the call site",
            store.contains("nowMs + NOT_TONIGHT_MS")
        )
        assertTrue(
            "per profile, like every other dismissal",
            store.contains("ProfileStorage.prefsName")
        )
        assertFalse(
            "a dismissal here must never touch the library, the watchlist or history",
            store.contains("LocalLibraryStore") ||
                store.contains("WatchHistoryRepository") ||
                store.contains("removeFromMyList")
        )
    }

    @Test
    fun `the dismissals ride the same preferences payload as the other dismissals`() {
        assertTrue(
            "the key is published, gated and applied",
            sync.contains("const val KEY_PICKER_NOT_TONIGHT = \"picker_not_tonight\"") &&
                sync.contains("KEY_PICKER_NOT_TONIGHT to buildPickerNotTonight(context)") &&
                sync.contains("keys += KEY_PICKER_NOT_TONIGHT") &&
                sync.contains("PrefsPayloadBuilder.KEY_PICKER_NOT_TONIGHT ->")
        )
        assertTrue(
            "and its merge goes through the store, not a second parser",
            sync.contains("PickerNotTonight") && sync.contains(".mergeFromSync(")
        )
    }

    // ── 5. the chips remember ──────────────────────────────────────────────

    @Test
    fun `the last chips are remembered per profile on this device`() {
        assertTrue(
            "runtime, mood and sources survive closing the picker",
            viewModel.contains("AppPreferences.getPickerRuntime(context)") &&
                viewModel.contains("AppPreferences.getPickerMood(context)") &&
                viewModel.contains("AppPreferences.getPickerSources(context)") &&
                viewModel.contains("AppPreferences.setPickerSources(")
        )
    }

    @Test
    fun `the shuffle dialogue offers exactly the three answers`() {
        val screen = source("com/kennyb1201/kbstream/ui/search/PickerScreen.kt")
        assertTrue(
            "Details, Respin and Not tonight",
            screen.contains("R.string.picker_details") &&
                screen.contains("R.string.picker_respin") &&
                screen.contains("R.string.picker_not_tonight")
        )
        assertTrue(
            "and a Respin asks the rule for a different title",
            viewModel.contains("shuffle(respin = true)") ||
                viewModel.contains("shuffleIndex(matches.size, exclude)")
        )
    }
}
