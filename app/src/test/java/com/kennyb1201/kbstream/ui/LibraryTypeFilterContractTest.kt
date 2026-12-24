package com.kennyb1201.kbstream.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Library's Movies / Series type chips (spec 2026-11-29).
 *
 * The only view control Library had was WHICH list is showing (ALL / MY LIST /
 * WATCHLIST / LISTS / CALENDAR), so a viewer whose ALL view mixes films and
 * series could not ask for one half. Search's Titles rail already solved this
 * with [com.kennyb1201.kbstream.ui.search.TitleTypeFilter] and a one-pass filter
 * over rows already loaded, and the fix is that same rule - not a second enum -
 * applied inside Library's own display pipeline.
 *
 * What is pinned, and why a source-level test: the rule lives in the Library view
 * model, which constructs Hilt repositories privately and needs an Android
 * runtime, so neither the state nor `applyTypeFilter` is reachable from a JVM
 * test here (the same reason [HideWatchedFilterContractTest] pins the UNWATCHED
 * toggle by reading source).
 *
 *  1. `applyTypeFilter` feeds the row's NORMALIZED type into Search's predicate -
 *     the store files a blank `mediaType` as a movie, while the raw predicate
 *     would file it under SERIES, and the two must not disagree on one row;
 *  2. ALL returns the input list ITSELF (identity), like the UNWATCHED pass, and
 *     MOVIES / SERIES keep the rows' original order - they narrow, never reorder;
 *  3. the pass sits in the one `rebuild()` every Library control funnels through,
 *     outside the sort, so tapping a type chip cannot disturb sort, the UNWATCHED
 *     toggle or the text query, and vice versa;
 *  4. both strips carry the same three chips, labelled `ALL TYPES` / `MOVIES` /
 *     `SERIES`, hidden while CALENDAR (a pane, not a grid) is showing;
 *  5. a view whose rows the chips hid says "No movies here." / "No series here."
 *     instead of its usual empty sentence - and never over a load still arriving,
 *     a read that failed, or a text no-match.
 */
class LibraryTypeFilterContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /** The same source with every comment line dropped, so a rule grades code. */
    private fun code(text: String): String =
        text.lines()
            .filterNot { line ->
                val trimmed = line.trimStart()
                trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
            }
            .joinToString("\n")

    /** Whitespace-flattened, for pins on wrapped call shapes. */
    private fun flat(text: String): String = text.replace(Regex("\\s+"), " ")

    private fun section(text: String, from: String, to: String): String {
        val start = text.indexOf(from)
        assertTrue("missing anchor: $from", start >= 0)
        val end = text.indexOf(to, start + from.length)
        assertTrue("missing anchor after $from: $to", end > start)
        return text.substring(start, end)
    }

    private val viewModel by lazy { code(source(VIEW_MODEL)) }

    private val typePass by lazy {
        section(viewModel, "internal fun applyTypeFilter(", "\n}\n")
    }

    // ── 1. the pass ─────────────────────────────────────────────────────

    @Test
    fun `the pass reads the row's normalized type through Search's predicate`() {
        assertTrue(
            "one rule for `is this a movie`, and it is Search's",
            typePass.contains(
                "titleMatchesFilter(LocalLibraryStore.normalizedType(it.mediaType), filter)"
            )
        )
        assertFalse(
            "the RAW string must not reach the predicate: normalizedType files a " +
                "blank type as a movie, and the raw predicate would call that \"not " +
                "a movie\" and show it under SERIES",
            typePass.contains("titleMatchesFilter(it.mediaType") ||
                typePass.contains("titleMatchesFilter(it.mediaType.trim()")
        )
    }

    @Test
    fun `ALL keeps the list's identity and neither chip reorders`() {
        assertTrue(
            "the ALL fast path returns the input list itself, like applyUnwatched",
            typePass.contains("if (filter == TitleTypeFilter.ALL) return items")
        )
        assertTrue(
            "and the narrowed halves are one filter pass",
            typePass.contains("return items.filter {")
        )
        assertFalse(
            "a type chip narrows, it never reorders - the sort chip owns the order",
            typePass.contains("sortedWith") || typePass.contains("sortedBy")
        )
    }

    @Test
    fun `the pass is inside the one rebuild every control funnels through`() {
        val rebuild =
            section(viewModel, "fun rebuild(rows: List<LibraryItem>)", "val displayed = state.copy(")
        assertTrue(
            "the pipeline now ends with the type filter",
            flat(rebuild).contains("= applyTypeFilter( applyUnwatched( applyPosters(")
        )
        assertTrue(
            "fed from the state flag, so the narrow section rebuilds apply it too",
            rebuild.contains("state.typeFilter")
        )
    }

    // ── 2. the state and the setter ─────────────────────────────────────

    @Test
    fun `the filter is session state, defaulted to ALL`() {
        assertTrue(
            "Library's own state field, defaulting to both halves",
            viewModel.contains("val typeFilter: TitleTypeFilter = TitleTypeFilter.ALL,")
        )
        assertTrue(
            "Search's enum, not a Library copy of it",
            source(VIEW_MODEL).contains("import com.kennyb1201.kbstream.ui.search.TitleTypeFilter")
        )
    }

    @Test
    fun `a type chip press is a no-op on the value already selected`() {
        val setter = section(viewModel, "fun setTypeFilter(filter: TitleTypeFilter) {", "\n    }")
        assertTrue(
            "the same guard Search uses - a press on the selected chip republishes nothing",
            setter.contains("if (state.typeFilter == filter) return")
        )
        assertTrue(
            "and nothing else is touched: the sort, its direction and the toggle stay",
            setter.contains("_uiState.value = state.copy(typeFilter = filter)") &&
                !setter.contains("sort") &&
                !setter.contains("hideWatched")
        )
        assertTrue("then the one display pipeline", setter.contains("pushDisplay()"))
    }

    // ── 3. the chips, on both surfaces ──────────────────────────────────

    @Test
    fun `the labels are ALL TYPES, MOVIES and SERIES`() {
        val labels = section(viewModel, "internal fun libraryTypeFilterLabel(", "\n}\n")
        assertTrue(
            "MOVIES / SERIES are Search's words exactly",
            labels.contains("TitleTypeFilter.MOVIES -> \"MOVIES\"") &&
                labels.contains("TitleTypeFilter.SERIES -> \"SERIES\"")
        )
        assertTrue(
            "and the reset chip is ALL TYPES, not a second bare ALL: the strip already " +
                "has one",
            labels.contains("TitleTypeFilter.ALL -> \"ALL TYPES\"")
        )
    }

    @Test
    fun `both strips carry the three chips, hidden while CALENDAR shows`() {
        val tv = flat(code(source(TV_SCREEN)))
        assertTrue(
            "TV: one chip per type filter, keyed, wired to the setter",
            tv.contains("itemsIndexed( TitleTypeFilter.entries, key = { _, type -> \"type_\${type.name.lowercase()}\" } )") &&
                tv.contains("label = libraryTypeFilterLabelLocalized(type)") &&
                tv.contains("selected = state.typeFilter == type") &&
                (tv.contains("onClick = { viewModel.setTypeFilter(type) }") ||
                    tv.contains("onClick = { onSetTypeFilter(type) }"))
        )
        assertTrue(
            "TV: hidden on the calendar pane, which has no title grid to narrow",
            tv.contains("if (state.filter != LibraryFilter.CALENDAR) { Box(")
        )

        val phone = flat(code(source(PHONE_SCREEN)))
        assertTrue(
            "phone: the same three chips as touch chips",
            phone.contains("items( TitleTypeFilter.entries, key = { \"type_\${it.name.lowercase()}\" } )") &&
                phone.contains("label = libraryTypeFilterLabelLocalized(type)") &&
                phone.contains("onClick = { viewModel.setTypeFilter(type) }")
        )
        assertTrue(
            "phone: same hidden-on-CALENDAR rule",
            phone.contains("if (state.filter != LibraryFilter.CALENDAR) { Box(") &&
                phone.contains("items( TitleTypeFilter.entries, key = { \"type_\${it.name.lowercase()}\" } )")
        )
    }

    @Test
    fun `the chips sit after UNWATCHED and before the sort group`() {
        val strip = flat(code(source(TV_SCREEN)))
            .let { it.substringAfter("item(key = \"unwatched\")") }
        assertTrue(
            "the two narrowing controls sit together, ahead of the sort group",
            strip.contains("TitleTypeFilter.entries") &&
                strip.indexOf("TitleTypeFilter.entries") in 0 until strip.indexOf("LibrarySort.entries")
        )
    }

    // ── 4. the type-empty sentence ──────────────────────────────────────

    @Test
    fun `the type sentence is here, not match`() {
        val sentences = section(viewModel, "internal fun libraryTypeEmptyText(", "\n}\n")
        assertTrue(
            "a narrowed view of a list the viewer owns was not searched",
            sentences.contains("TitleTypeFilter.MOVIES -> \"No movies here.\"") &&
                sentences.contains("TitleTypeFilter.SERIES -> \"No series here.\"")
        )
        assertTrue(
            "and with the chips off there is no type reason at all",
            sentences.contains("TitleTypeFilter.ALL -> null")
        )
    }

    @Test
    fun `the sentence only answers for a view that HAS rows, and never over loading or a failure`() {
        assertTrue(
            "the state records which views the chips emptied, against the canonical rows",
            viewModel.contains("val typeFilterEmptied: Set<LibraryFilter> = emptySet(),") &&
                viewModel.contains(
                    "if (canonicalAll.isNotEmpty() && state.allItems.isEmpty()) add(LibraryFilter.ALL)"
                ) &&
                viewModel.contains("if (canonicalLocal.isNotEmpty() && state.localItems.isEmpty()) {") &&
                viewModel.contains(
                    "if (canonicalWatchlist.isNotEmpty() && state.watchlistItems.isEmpty()) {"
                ) &&
                viewModel.contains(
                    "if (canonicalListItems.isNotEmpty() && state.selectedListItems.isEmpty()) {"
                )
        )
        assertTrue(
            "and it is dropped on a filter switch, so the next view answers for itself",
            viewModel.contains(
                "_uiState.value = current.copy(filter = filter, typeFilterEmptied = emptySet())"
            )
        )

        val watchlist = section(
            viewModel,
            "internal fun libraryWatchlistEmptyText(",
            "val reasons = buildList {"
        )
        assertTrue(
            "a wait still outranks the type sentence",
            watchlist.indexOf("if (loading || remoteLoading)") in 0 until
                watchlist.indexOf("typeEmptyText != null) return typeEmptyText")
        )
        assertTrue(
            "and so does a read that failed",
            watchlist.contains("if (failed.isEmpty() && typeEmptyText != null) return typeEmptyText")
        )
    }

    @Test
    fun `both grids use it, with loading first`() {
        val tv = code(source(TV_SCREEN))
        assertTrue(
            "the sentence is looked up only for a view the chips emptied",
            tv.contains(
                "if (state.filter in state.typeFilterEmptied) {"
            ) && tv.contains("libraryTypeEmptyTextLocalized(state.typeFilter)")
        )
        val allBranch = section(tv, "LibraryFilter.ALL -> {", "LibraryFilter.MY_LIST -> {")
        assertTrue(
            "TV: a list still arriving never reads as a list with no movies",
            allBranch.indexOf("if (state.loading)") in 0 until
                allBranch.indexOf("typeEmptyText != null")
        )
        assertTrue(
            "TV: the open list ranks it below loading and a failed read",
            tv.indexOf("listLoading -> stringResource(R.string.library_loading_list)") in 0 until
                tv.indexOf("typeEmptyText != null -> typeEmptyText") &&
                tv.indexOf("listReadFailed ->") in 0 until
                tv.indexOf("typeEmptyText != null -> typeEmptyText")
        )

        val phone = code(source(PHONE_SCREEN))
        assertTrue(
            "phone: the same lookup and the same precedence",
            phone.contains("if (state.filter in state.typeFilterEmptied) {") &&
                phone.contains("typeEmptyText = typeEmptyText") &&
                phone.indexOf("state.listLoading -> stringResource(R.string.library_loading_list)") in 0 until
                phone.indexOf("typeEmptyText != null -> typeEmptyText") &&
                phone.indexOf("state.listReadFailed ->") in 0 until
                phone.indexOf("typeEmptyText != null -> typeEmptyText")
        )
    }

    private companion object {
        const val UI = "com/kennyb1201/kbstream/ui/"

        const val VIEW_MODEL = "${UI}library/LibraryViewModel.kt"
        const val TV_SCREEN = "${UI}library/LibraryScreen.kt"
        const val PHONE_SCREEN = "${UI}mobile/LibraryScreenMobile.kt"
    }
}
