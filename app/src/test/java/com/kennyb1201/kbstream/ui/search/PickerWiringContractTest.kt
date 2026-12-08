package com.kennyb1201.kbstream.ui.search

import java.io.File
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
    private val phone by lazy { source("com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt") }
    private val home by lazy { source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt") }
    private val viewModel by lazy { source("com/kennyb1201/kbstream/ui/search/PickerViewModel.kt") }
    private val store by lazy { source("com/kennyb1201/kbstream/data/library/PickerNotTonight.kt") }
    private val sync by lazy { source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt") }

    // ── 6 (first half). the entry is Search's, and only Search's ───────────

    @Test
    fun `the entry is at the top of Search on both surfaces`() {
        assertTrue(
            "the television page draws it directly under the search field",
            tv.contains("item(key = \"pick-something\")") && tv.contains("PickerEntry(")
        )
        assertTrue(
            "and the phone draws the same entry, from the same composable",
            phone.contains("PickerEntry(") &&
                phone.contains("item(key = \"pick-something\")")
        )
    }

    @Test
    fun `Home has no picker anywhere on it`() {
        assertFalse(
            "no row, rail, chip or billboard entry: Home parity is untouched",
            home.contains("PickerEntry") || home.contains("PickerScreen")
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
                text.contains("onClose = { pickerOpen = false }")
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
            viewModel.contains("if (tmdb.kidsMaxAge() == null) return")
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
            viewModel.contains("ProfileStorage.prefsName(context, PREFS_BASE)") &&
                viewModel.contains("KEY_RUNTIME") &&
                viewModel.contains("KEY_MOOD") &&
                viewModel.contains("KEY_SOURCES")
        )
    }

    @Test
    fun `the shuffle dialogue offers exactly the three answers`() {
        val screen = source("com/kennyb1201/kbstream/ui/search/PickerScreen.kt")
        assertTrue(
            "Play, Respin and Not tonight",
            screen.contains("label = \"Play\"") &&
                screen.contains("label = \"Respin\"") &&
                screen.contains("label = \"Not tonight\"")
        )
        assertTrue(
            "and a Respin asks the rule for a different title",
            viewModel.contains("shuffle(respin = true)") ||
                viewModel.contains("shuffleIndex(matches.size, exclude)")
        )
    }
}
