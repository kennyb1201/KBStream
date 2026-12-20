package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wiring behind "more results" (spec 2026-12-08), read from source.
 *
 * [PickerCatalogPageTest] pins how a page joins the grid; this pins the three
 * promises a pure function cannot make: that the read keeps going page by page
 * through the one gated call, that a saved source choice is never stomped by the
 * new default, and that the Shuffle chip lights from focus alone.
 */
class PickerMoreResultsContractTest {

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

    private val viewModel by lazy {
        source("com/kennyb1201/kbstream/ui/search/PickerViewModel.kt")
    }
    private val screen by lazy {
        source("com/kennyb1201/kbstream/ui/search/PickerScreen.kt")
    }

    /** `loadCatalog`'s body, up to the page helper that follows it. */
    private val loadCatalog by lazy {
        viewModel.substringAfter("internal fun loadCatalog()")
            .substringBefore("private suspend fun catalogPage(")
    }

    // ── 2. more pages, painted as they land ────────────────────────────────

    @Test
    fun `the catalog read keeps asking, page by page`() {
        assertTrue(
            "the read walks the pages the rules allow",
            loadCatalog.contains("for (page in 1..PickerCatalogRules.MAX_PAGES)")
        )
        assertTrue(
            "and asks each one by number, with the language filter that read carries " +
                "(2026-12-09: the English-only switch rides on every page)",
            loadCatalog.contains("catalogPage(filters, isTv, cap, page, withLanguage)")
        )
        assertTrue(
            "a page joins the grid through the dedupe rule",
            loadCatalog.contains("PickerCatalogRules.append(")
        )
        assertTrue(
            "the first page paints before the second is asked for",
            loadCatalog.contains("_catalog.value = loaded.toList()")
        )
        assertTrue(
            "and the read stops when the catalog has nothing left",
            loadCatalog.contains("PickerCatalogRules.more(")
        )
    }

    @Test
    fun `every page goes through the read that owns the gates`() {
        val page = viewModel.substringAfter("private suspend fun catalogPage(")
        assertTrue("the page is a discoverKB read", page.contains("tmdb.discoverKB("))
        assertTrue("with the page number it was asked for", page.contains("page = page,"))
        assertTrue(
            "and the kids ceiling plus the digital-release filter ride inside that " +
                "call, so no page can bypass them: the picker adds no filter of its own",
            !viewModel.contains("api.discover") &&
                !page.contains("kidsFilterMetas(") &&
                !page.contains("applyDigitalAvailabilityFilter(")
        )
    }

    // ── 1. the default, and a saved choice ─────────────────────────────────

    @Test
    fun `a fresh open reads the catalog without a chip press`() {
        val init = viewModel.substringAfter("    init {")
            .substringBefore("// ── rows handed in by the screen")
        assertTrue(
            "the default source has to be READ on open, or the grid would be empty " +
                "until a source chip is pressed",
            init.contains("loadCatalog()")
        )
    }

    @Test
    fun `a saved source choice survives the default flip`() {
        val loader = viewModel.substringAfter("private fun loadFilters()")
            .substringBefore("private fun saveFilters(")
        assertTrue("the saved sources are read first", loader.contains("getString(KEY_SOURCES"))
        assertTrue(
            "and the default only answers when there is nothing saved",
            loader.contains("?.takeIf { it.isNotEmpty() }") &&
                loader.contains("?: PickerSource.defaults")
        )
        assertTrue(
            "every toggle is written back, so the next open is the viewer's choice",
            viewModel.contains(".putString(KEY_SOURCES, filters.sources.joinToString(\",\") { it.name })")
        )
    }

    // ── 5. the Shuffle chip lights from focus, not from a hardcode ─────────

    @Test
    fun `no chip is hardcoded selected`() {
        assertEquals(
            "a hardcoded selected is what kept Shuffle lit while the D-pad was elsewhere",
            0,
            Regex("selected = true").findAll(screen).count()
        )
        assertTrue(
            "the Shuffle chip says it holds no value",
            screen.contains("label = stringResource(R.string.picker_shuffle)") &&
                screen.contains("selected = false,")
        )
        assertTrue(
            "and the popup's Play chip follows the same rule",
            // The chip names its D-pad edges now (focus spec 2026-12-09), so the
            // call carries more arguments than it did; the rule is the same.
            screen.contains("label = stringResource(R.string.picker_play),") &&
                screen.contains("selected = false,") &&
                screen.contains("onClick = onPlay,")
        )
        assertTrue(
            "focus is what draws the highlight",
            screen.contains("KBChoiceChip(") &&
                source("com/kennyb1201/kbstream/ui/components/KBChoiceChip.kt")
                    .contains(".onFocusChanged { focused = it.isFocused }")
        )
        assertTrue(
            "filter chips still show a chosen value",
            screen.contains("selected = option == selected") &&
                screen.contains("selected = source in sources")
        )
    }

    @Test
    fun `the count and the shuffle use the whole loaded pool`() {
        assertTrue(
            "the count is the offer's size, which grows as pages land",
            screen.contains("stringResource(R.string.picker_count, offer.size)")
        )
        val shuffle = viewModel.substringAfter("internal fun shuffle(respin: Boolean = false)")
            .substringBefore("/** \"Not tonight\"")
        // 2026-12-09: the pool is every SOURCE, not the chip-filtered offer - a
        // shuffle that could only reach the lit chips answered with the same few
        // titles. It still honours the language filter and tonight's dismissals,
        // which is that rule's own test (PickerEnglishFilterTest).
        assertTrue(
            "the shuffle draws from every loaded source, not page one and not the chips",
            shuffle.contains("pickerShufflePool(") &&
                shuffle.contains("_local.value + _continue.value + _catalog.value")
        )
    }
}
