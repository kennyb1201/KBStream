package com.kennyb1201.kbstream.ui

import com.kennyb1201.kbstream.data.tmdb.StudioItem
import com.kennyb1201.kbstream.data.tmdb.StudioSection
import com.kennyb1201.kbstream.data.tmdb.TmdbDiscoverItem
import com.kennyb1201.kbstream.ui.browse.browseTitleIsWatched
import com.kennyb1201.kbstream.ui.browse.withoutWatched
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The UNWATCHED chip on the four browse drill-downs (spec 2026-11-29).
 *
 * Library has had this filter since it was written; Tag, Studio, Decade and
 * Collection had none, so long-pressing one poster at a time was the only way
 * to get a watched title off those pages. What has to hold, and is pinned here:
 *
 *  1. each of the four view models carries a session-scoped `hideWatched`
 *     Boolean, default false, flipped by `toggleHideWatched()` — the Library
 *     toggle's semantics, not a persisted pref (F1);
 *  2. the filter is a presentation pass over rows the page already holds,
 *     keyed off `watchedKeys` — the badge's own predicate, both id flavors —
 *     and never off the resolution pass, which is capped at 300 ids per load
 *     (F2);
 *  3. only FULLY watched drops: a partially watched title (the eye) stays, a
 *     title another profile owns stays, and a title with no usable id stays;
 *  4. switching the chip off restores the full list in its original order —
 *     the canonical sections are never mutated;
 *  5. the chip is in each page's header on both form factors, with Library's
 *     exact labels, and an all-watched page says so instead of going blank
 *     (F3/F5).
 *
 * The Actor page is deliberately excluded: it shares the badge pipeline and
 * would take the same treatment, but it was not commissioned, and a chip
 * there is pinned absent.
 *
 * The predicate and the rail pass are tested directly. They cannot be reached
 * through the view models — each constructs its repository privately and needs
 * an Android runtime — which is why the rule lives in two pure functions under
 * `ui/browse` instead of in four copies.
 */
class HideWatchedFilterContractTest {

    // ── the predicate ───────────────────────────────────────────────

    @Test
    fun `a title is watched under its resolved imdb key`() {
        assertTrue(
            browseTitleIsWatched(
                tmdbId = 100,
                mediaType = "movie",
                imdbId = "tt100",
                watchedKeys = setOf("movie::tt100")
            )
        )
    }

    @Test
    fun `a cold page is judged under its tmdb key, with no resolution`() {
        // Past the 300-id resolution cap, or simply first paint: there is no
        // IMDb id, and the title is still hidden - the same key the page's badge
        // already drew its checkmark from.
        assertTrue(
            browseTitleIsWatched(
                tmdbId = 601,
                mediaType = "series",
                imdbId = null,
                watchedKeys = setOf("series::tmdb:601")
            )
        )
    }

    @Test
    fun `either flavor counts when both are candidates`() {
        // Resolved, but only the raw TMDB key is in the set (the viewer marked it
        // before the resolution landed): still watched.
        assertTrue(
            browseTitleIsWatched(
                tmdbId = 100,
                mediaType = "movie",
                imdbId = "tt100",
                watchedKeys = setOf("movie::tmdb:100")
            )
        )
    }

    @Test
    fun `a partially watched title is not watched`() {
        // The eye badge's keys live in partialWatchedKeys, which this predicate
        // never sees - exactly Library's rule, where applyUnwatched drops only
        // watchedKeys membership.
        assertFalse(
            browseTitleIsWatched(
                tmdbId = 100,
                mediaType = "movie",
                imdbId = "tt100",
                watchedKeys = emptySet()
            )
        )
    }

    @Test
    fun `a sibling-owned title stays`() {
        // The view models' own pipelines drop keys another profile positively
        // owns, so the title has no key here - and the filter inherits the
        // badge's rule: no checkmark, no hiding.
        assertFalse(
            browseTitleIsWatched(
                tmdbId = 100,
                mediaType = "movie",
                imdbId = "tt100",
                watchedKeys = setOf("movie::tt999")
            )
        )
    }

    @Test
    fun `a keyless title stays`() {
        assertFalse(
            browseTitleIsWatched(
                tmdbId = 100,
                mediaType = "movie",
                imdbId = null,
                watchedKeys = emptySet()
            )
        )
    }

    @Test
    fun `the key carries the title's own media type`() {
        val watched = setOf("series::tmdb:100")
        assertTrue(browseTitleIsWatched(100, "series", null, watched))
        assertFalse(
            "a series' key must not match a movie's",
            browseTitleIsWatched(100, "movie", null, watched)
        )
    }

    // ── the rail pass ───────────────────────────────────────────────

    @Test
    fun `with the chip off the rails come back untouched`() {
        val sections = sampleSections()
        assertTrue(
            "nothing to filter has to mean the very same list, not a rebuild",
            sections.withoutWatched(false) { true } === sections
        )
    }

    @Test
    fun `watched tiles drop and the survivors keep their order`() {
        val kept = sampleSections().withoutWatched(true) { it.item.id % 2 == 0 }
        assertEquals(listOf("A", "B"), kept.map { it.title })
        assertEquals(listOf(1, 3), kept[0].items.map { it.item.id })
        assertEquals(listOf(5), kept[1].items.map { it.item.id })
    }

    @Test
    fun `a rail that filters down to nothing drops whole`() {
        val kept = sampleSections().withoutWatched(true) { it.item.id >= 4 }
        assertEquals(listOf("A"), kept.map { it.title })
    }

    @Test
    fun `switching the chip off restores the canonical list`() {
        val canonical = sampleSections()
        val filtered = canonical.withoutWatched(true) { it.item.id == 2 }
        assertEquals(listOf(1, 3), filtered[0].items.map { it.item.id })
        // The canonical list was never touched: the same three ids, in the same
        // order, still there to come back when the chip is switched off.
        assertEquals(listOf(1, 2, 3), canonical[0].items.map { it.item.id })
        val restored = canonical.withoutWatched(false) { it.item.id == 2 }
        assertNotSame(filtered, restored)
        assertEquals(canonical, restored)
    }

    // ── the view models (F1) ────────────────────────────────────────

    @Test
    fun `each drill-down view model carries the session-scoped toggle`() {
        VIEW_MODELS.forEach { path ->
            val vm = code(path)
            assertTrue(
                "$path: the toggle has to default to false, like Library's",
                vm.contains("private val _hideWatched = MutableStateFlow(false)")
            )
            assertTrue(
                "$path: and be published for the screen",
                vm.contains("val hideWatched: StateFlow<Boolean> = _hideWatched.asStateFlow()")
            )
            assertTrue(
                "$path: and flipped by the same tiny toggle",
                vm.contains("_hideWatched.value = !_hideWatched.value")
            )
            assertFalse(
                "$path: session-scoped, NOT persisted - the Home rails pref is a " +
                    "different switch and these four must not share a stored value with it",
                Regex("fun toggleHideWatched\\(\\)[\\s\\S]{0,300}(AppPreferences|DataStore|editor)")
                    .containsMatchIn(vm)
            )
        }
    }

    // ── the filter pass (F2) ────────────────────────────────────────

    @Test
    fun `each rail page filters its display copy by the badge's own predicate`() {
        RAIL_SCREENS.forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: the hidden-titles pass and the chip's pass have to be separate, " +
                    "or F5 cannot tell which filter emptied the page",
                screen.contains("val sectionsUnwatched = remember(sectionsRaw")
            )
            assertTrue(
                "$path: the chip's pass has to run over that copy",
                screen.contains("sectionsUnwatched.withoutWatched(hideWatched)")
            )
            assertTrue(
                "$path: and be keyed on the watched set as well as the toggle",
                screen.contains("remember(sectionsUnwatched, resolvedIds, watchedKeys, hideWatched)")
            )
            assertTrue(
                "$path: judged by the shared two-flavor predicate",
                screen.contains("browseTitleIsWatched(")
            )
            assertTrue(
                "$path: the all-hidden state now has to test the HIDDEN-only copy",
                screen.contains("sectionsUnwatched.isEmpty() && sectionsRaw.any { it.items.isNotEmpty() }")
            )
            assertFalse(
                "$path: the filter path must never resolve an id - that pass is capped at " +
                    "300 per load and the filter works past it",
                screen.contains("resolveImdbId")
            )
        }
    }

    @Test
    fun `the collection filters its parts the same way`() {
        val tv = code(COLLECTION_TV)
        assertTrue(
            "the hidden-films pass and the chip's pass have to be separate (F5)",
            tv.contains("val collectionUnwatched =")
        )
        assertTrue(
            "the chip's pass runs over the hidden-filtered copy",
            tv.contains("val collection = remember(collectionUnwatched, resolvedIds, watchedKeys, hideWatched)")
        )
        assertTrue(
            "and uses the shared two-flavor predicate on the parts",
            tv.contains("browseTitleIsWatched(")
        )
        assertTrue(
            "the all-hidden state tests the HIDDEN-only copy, not the displayed one",
            tv.contains("collectionUnwatched?.parts.orEmpty().isEmpty()")
        )
        assertFalse("the filter path never resolves an id", tv.contains("resolveImdbId"))

        val mobile = code(COLLECTION_MOBILE)
        assertTrue(mobile.contains("val collectionUnwatched ="))
        assertTrue(
            mobile.contains("val collection = remember(collectionUnwatched, resolvedIds, watchedKeys, hideWatched)")
        )
        assertTrue(mobile.contains("browseTitleIsWatched("))
        assertTrue(mobile.contains("collectionUnwatched?.parts.orEmpty().isEmpty()"))
        assertFalse("the filter path never resolves an id", mobile.contains("resolveImdbId"))
    }

    @Test
    fun `no filter pass consults the partially watched set`() {
        RAIL_SCREENS.forEach { path ->
            val pass = filterPass(code(path), "sectionsUnwatched.withoutWatched(hideWatched)")
            assertFalse(
                "$path: only FULLY watched drops - the eye badge's set is not an input: $pass",
                pass.contains("partialWatchedKeys")
            )
        }
        val tv = filterPass(code(COLLECTION_TV), "val collection = remember(collectionUnwatched")
        assertFalse(
            "$COLLECTION_TV: only FULLY watched drops: $tv",
            tv.contains("partialWatchedKeys")
        )
    }

    // ── the chip (F3) ───────────────────────────────────────────────

    @Test
    fun `every page draws Library's chip, on both form factors`() {
        (RAIL_SCREENS + COLLECTION_TV).forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: the TV chip is Library's component",
                screen.contains("LibraryFilterChip(")
            )
            assertTrue(
                "$path: with Library's exact copy in both states",
                screen.contains("label = if (hideWatched) \"WATCHED HIDDEN\" else \"UNWATCHED\"") ||
                    (screen.contains("R.string.library_watched_hidden") &&
                        screen.contains("R.string.library_unwatched"))
            )
            assertTrue(
                "$path: wired to the view model's toggle",
                screen.contains("onClick = onToggleHideWatched")
            )
        }
        // The phone pages use the touch twin, exactly as Library's own phone
        // page does (TouchChoiceChip with the same two labels). The three rail
        // pages share one composable, so the chip is drawn there.
        MOBILE_CHIP_SCREENS.forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: the phone chip is the touch twin Library's phone page draws",
                screen.contains("TouchChoiceChip(")
            )
            assertTrue(
                "$path: with Library's exact copy in both states",
                (screen.contains("\"WATCHED HIDDEN\"") ||
                    screen.contains("R.string.library_watched_hidden")) &&
                    (screen.contains("\"UNWATCHED\"") ||
                        screen.contains("R.string.library_unwatched"))
            )
            assertTrue(
                "$path: wired to the toggle",
                screen.contains("onToggleHideWatched") || screen.contains("toggleHideWatched()")
            )
        }
        // ...and each mobile page hands its own view model's toggle over.
        MOBILE_PAGES.forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: the page has to hand the chip its state",
                screen.contains("hideWatched = hideWatched")
            )
            assertTrue(
                "$path: and its view model's toggle",
                screen.contains("onToggleHideWatched = { viewModel.toggleHideWatched() }")
            )
        }
    }

    // ── the all-watched state (F5) ──────────────────────────────────

    @Test
    fun `an all-watched page says so and offers the chip as the way out`() {
        (RAIL_SCREENS + COLLECTION_TV).forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: the state has to be drawn, not left blank",
                screen.contains("title = \"All watched.\"") ||
                    screen.contains("R.string.app_all_watched")
            )
            assertTrue(
                "$path: with the hint naming the way out",
                screen.contains("Tap UNWATCHED to show watched titles.") ||
                    screen.contains("R.string.app_tap_unwatched_to_show_watched_titles")
            )
            assertTrue(
                "$path: whose action IS the chip",
                screen.contains("onRetry = { viewModel.toggleHideWatched() }") &&
                    (screen.contains("actionLabel = \"UNWATCHED\"") ||
                        screen.contains("actionLabel = stringResource(R.string.library_unwatched)"))
            )
        }
        MOBILE_CHIP_SCREENS.forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: the phone says it in the same words",
                screen.contains("All watched. Tap UNWATCHED to show watched titles.") ||
                    screen.contains("R.string.app_all_watched_tap_unwatched_to_show_watched")
            )
        }
    }

    // ── scope: the Actor page is not part of this ───────────────────

    @Test
    fun `the actor page gets no chip`() {
        assertFalse(
            "Actor shares the badge pipeline but was not commissioned (spec, Out of scope)",
            code(ACTOR_TV).contains("LibraryFilterChip") || code(ACTOR_TV).contains("hideWatched")
        )
        assertFalse(
            code(ACTOR_MOBILE).contains("TouchChoiceChip") || code(ACTOR_MOBILE).contains("hideWatched")
        )
        assertFalse(code(ACTOR_VM).contains("hideWatched"))
    }

    // ── helpers ─────────────────────────────────────────────────────

    /** Two rails: A holds ids 1, 2, 3; B holds 4, 5. */
    private fun sampleSections(): List<StudioSection> = listOf(
        StudioSection(
            title = "A",
            items = listOf(1, 2, 3).map { id ->
                StudioItem(item = TmdbDiscoverItem(id = id), mediaType = "movie")
            }
        ),
        StudioSection(
            title = "B",
            items = listOf(4, 5).map { id ->
                StudioItem(item = TmdbDiscoverItem(id = id), mediaType = "movie")
            }
        )
    )

    /**
     * The source of one filter pass: from [marker] to the line that closes the
     * `remember` it sits in (four-space indented, which nothing inside uses).
     */
    private fun filterPass(screen: String, marker: String): String {
        val start = screen.indexOf(marker)
        assertTrue("$marker not found", start >= 0)
        val end = screen.indexOf("\n    }\n", start).takeIf { it > start } ?: screen.length
        return screen.substring(start, end)
    }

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
    private fun code(path: String): String =
        source(path)
            .lines()
            .filterNot { line ->
                val trimmed = line.trimStart()
                trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
            }
            .joinToString("\n")

    private companion object {
        const val UI = "com/kennyb1201/kbstream/ui/"

        val VIEW_MODELS = listOf(
            "${UI}tag/TagViewModel.kt",
            "${UI}studio/StudioViewModel.kt",
            "${UI}decade/DecadeViewModel.kt",
            "${UI}collection/CollectionViewModel.kt"
        )

        val RAIL_SCREENS = listOf(
            "${UI}tag/TagScreen.kt",
            "${UI}studio/StudioScreen.kt",
            "${UI}decade/DecadeScreen.kt"
        )

        const val COLLECTION_TV = "${UI}collection/CollectionScreen.kt"

        /** The two phone composables that draw the chip themselves. */
        val MOBILE_CHIP_SCREENS = listOf(
            "${UI}mobile/BrowseSectionsMobile.kt",
            "${UI}mobile/CollectionScreenMobile.kt"
        )

        /** The pages that hand it their view model's state and toggle. */
        val MOBILE_PAGES = listOf(
            "${UI}mobile/TagScreenMobile.kt",
            "${UI}mobile/StudioScreenMobile.kt",
            "${UI}mobile/DecadeScreenMobile.kt"
        )

        const val COLLECTION_MOBILE = "${UI}mobile/CollectionScreenMobile.kt"
        const val ACTOR_TV = "${UI}actor/ActorScreen.kt"
        const val ACTOR_MOBILE = "${UI}mobile/ActorScreenMobile.kt"
        const val ACTOR_VM = "${UI}actor/ActorViewModel.kt"
    }
}
