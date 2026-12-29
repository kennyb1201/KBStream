package com.kennyb1201.kbstream.ui.navigation

import com.kennyb1201.kbstream.data.kb.KBContentItem
import com.kennyb1201.kbstream.ui.kb.kbFolderLibraryIdentity
import com.kennyb1201.kbstream.ui.kb.kbFolderResolvedTmdbId
import com.kennyb1201.kbstream.ui.kb.kbFolderWatchedKeys
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drilldowns Batch D: TalkBack/marker truth and empty-state focus on the
 * Collection / Studio / Tag / Decade / CatalogGrid / KBFolder surfaces, TV
 * and phone. Zero new strings.
 */
class DrilldownsBatchDContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    // ── D1: card actions tell the truth ─────────────────────────────────

    @Test
    fun `catalog grid card actions parse identity and wire play handlers`() {
        val tv = code(GRID_TV)
        assertTrue(tv.contains("val metaIds = LibraryIds.split(meta.id)"))
        assertTrue(tv.contains("imdbId = metaIds.imdbId"))
        assertTrue(tv.contains("tmdbId = metaIds.tmdbId"))
        assertTrue(tv.contains("onPlayManually = {"))
        assertTrue(tv.contains("ManualSourceSelection.request()"))
        assertTrue(tv.contains("onPlayFromBeginning = {"))
        assertTrue(
            tv.contains("PlayFromBeginningSelection.request(") &&
                tv.contains("metaIds.imdbId") &&
                tv.contains("metaIds.tmdbId?.toString()")
        )
        assertTrue(tv.contains("rememberPosterCardMenuActions("))

        val phoneTile = code(GRID_PHONE)
            .substringAfter("private fun CatalogTile(")
        assertTrue(phoneTile.contains("val metaIds = LibraryIds.split(meta.id)"))
        assertTrue(phoneTile.contains("imdbId = metaIds.imdbId"))
        assertTrue(phoneTile.contains("tmdbId = metaIds.tmdbId"))
        assertTrue(phoneTile.contains("ManualSourceSelection.request()"))
        assertTrue(
            phoneTile.contains("PlayFromBeginningSelection.request(") &&
                phoneTile.contains("metaIds.imdbId") &&
                phoneTile.contains("metaIds.tmdbId?.toString()")
        )
        assertTrue(phoneTile.contains("rememberPosterCardMenuActions("))
        assertTrue(phoneTile.contains("onMarkWatched = onMarkWatched"))
        assertTrue(phoneTile.contains("onMarkUnwatched = onMarkUnwatched"))
    }

    @Test
    fun `kb folder cards use shared actions with real play, hide and live locals`() {
        val kb = code(KB_TV)
        assertTrue(
            "menu action lookups must not be stale across recompositions",
            kb.contains("compositionLocalOf<(KBContentItem) -> List<KBCustomAction>>") &&
                !kb.contains("staticCompositionLocalOf<(KBContentItem)")
        )
        assertTrue(kb.contains("val openDetail: () -> Unit = {"))
        assertTrue(kb.contains("onPlayManually = {"))
        assertTrue(kb.contains("onPlayFromBeginning = {"))
        assertTrue(kb.contains("hasPlayManually = true"))
        assertTrue(kb.contains("hasPlayFromBeginning = true"))
        assertTrue(kb.contains("kbFolderLibraryIdentity("))
        assertTrue(!kb.contains("onHide = {}"))
        assertTrue(kb.contains("posterCardMenuActions("))

        val layouts = code(KB_LAYOUTS)
        val grid = layouts.substringAfter("private fun GridLayout(")
        assertTrue(
            "the TV GRID layout carries the same semantics actions as Rows",
            grid.contains("semanticsActions = LocalKBFolderItemMenuActions.current(item)")
        )

        val phone = code(KB_PHONE)
        assertTrue(phone.contains("val itemIdentity = kbFolderLibraryIdentity("))
        assertTrue(phone.contains("onPlayManually = {"))
        assertTrue(phone.contains("onPlayFromBeginning = {"))
        assertTrue(phone.contains("rememberPosterCardMenuActions("))
        assertTrue(phone.contains("posterCardLabel("))
    }

    // ── D2: chips, labels, headings ────────────────────────────────────

    @Test
    fun `chips and source tabs announce selected state`() {
        val libraryChip = code(LIBRARY)
            .substringAfter("internal fun LibraryFilterChip(")
        assertTrue(libraryChip.contains(".semantics { this.selected = selected }"))

        val discoverChip = code(GENRE_ROW)
            .substringAfter("private fun DiscoverFilterChip(")
        assertTrue(discoverChip.contains(".semantics { this.selected = selected }"))

        val tabChip = code(KB_LAYOUTS)
            .substringAfter("private fun TabChip(")
            .substringBefore("private fun FolderStatus(")
        assertTrue(
            tabChip.contains(".semantics {") &&
                tabChip.contains("this.selected = selected")
        )
    }

    @Test
    fun `poster labels carry title, year and marker state everywhere`() {
        val card = source(POSTER_CARD)
        val label = card
            .substringAfter("fun posterCardLabel(")
            .substringBefore("/**\n * Eye badge")
        assertTrue(label.contains("R.string.badge_watched"))
        assertTrue(label.contains("R.string.badge_started"))
        assertTrue(label.contains("joinToString(\" · \")"))

        listOf(
            GRID_TV, GRID_PHONE, KB_LAYOUTS, KB_PHONE, COLLECTION_TV,
            COLLECTION_PHONE, STUDIO, DECADE, TAG, BROWSE_MOBILE, BROWSE_SEE_ALL
        ).forEach { path ->
            assertTrue("$path: poster label uses the shared title+year+marker label", code(path).contains("posterCardLabel("))
        }
    }

    @Test
    fun `rail titles are headings on TV and phone`() {
        listOf(STUDIO, DECADE, TAG).forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: the rail title is a heading",
                screen.contains("text = localizedRailTitle(section.title)") &&
                    screen.contains(".kbHeading()")
            )
        }
        val seeAll = code(BROWSE_SEE_ALL)
        assertTrue(seeAll.contains("text = title,") && seeAll.contains(".kbHeading()"))

        val phone = code(BROWSE_MOBILE)
        assertTrue(phone.contains("text = title.uppercase(),") && phone.contains(".kbHeading()"))
        assertTrue(phone.contains("text = localizedRailTitle(section.title).uppercase()"))

        val kb = code(KB_LAYOUTS)
        val railTitle = kb.substringAfter("private fun RailTitle(")
            .substringBefore("private fun FolderItemCard(")
        assertTrue(railTitle.contains(".kbHeading()"))
    }

    // ── D3: KBFolder markers see resolved add-on ids past the cap ───────

    @Test
    fun `addon ids resolve watched keys and library identity through the pass`() {
        val rules = code(KB_RULES)
        assertTrue(rules.contains("internal fun kbFolderWatchedKeys("))
        assertTrue(rules.contains("internal fun kbFolderLibraryIdentity("))

        val addon = item(id = "tvdb:123", type = "tv")
        val resolvedTmdb = mapOf("series::tvdb:123" to 456)
        val resolvedImdb = mapOf("series::456" to "tt999")

        assertTrue(kbFolderResolvedTmdbId(addon, "series", resolvedTmdb) == 456)
        assertEquals(
            "an add-on row keys on the resolved IMDb flavor then its TMDB flavor",
            listOf("series::tt999", "series::tmdb:456"),
            kbFolderWatchedKeys(addon, resolvedImdb, resolvedTmdb)
        )
        val tvdbIdentity = kbFolderLibraryIdentity(addon, "series", resolvedImdb, resolvedTmdb)
        assertEquals("tt999", tvdbIdentity.first)
        assertTrue(tvdbIdentity.second == 456)

        val rawTmdb = item(id = "tmdb:603")
        val tmdbIdentity = kbFolderLibraryIdentity(
            rawTmdb,
            "movie",
            mapOf("movie::603" to "tt0133093"),
            emptyMap()
        )
        assertEquals("tt0133093", tmdbIdentity.first)
        assertTrue(tmdbIdentity.second == 603)

        val rawImdb = item(id = "tt0111161")
        val imdbIdentity = kbFolderLibraryIdentity(rawImdb, "movie", emptyMap(), emptyMap())
        assertEquals("tt0111161", imdbIdentity.first)
        assertNull(imdbIdentity.second)

        assertEquals(
            "an addon row's tt id alone still keys its own watched flavor",
            listOf("movie::tt0111161"),
            kbFolderWatchedKeys(rawImdb, emptyMap(), emptyMap())
        )
    }

    @Test
    fun `badge pass continues past the 300 title cap and layouts read resolved ids`() {
        val vm = code(KB_VM)
        assertTrue(vm.contains("val resolvedTmdbIds: StateFlow<Map<String, Int>>"))
        assertTrue(vm.contains(".drop(KB_BADGE_TARGET_LIMIT)"))
        assertTrue(vm.contains("planKbBadgePass(candidates = chunk, limit = KB_BADGE_TARGET_LIMIT)"))
        assertTrue(vm.contains("resolveAddonTmdbIds(continuationTargets)"))
        assertTrue(vm.contains("+ continuationTmdbIds"))

        val layouts = code(KB_LAYOUTS)
        assertTrue(layouts.contains("viewModel.resolvedTmdbIds"))
        val watched = layouts.substringAfter("private fun itemWatched(")
            .substringBefore("private fun itemWatchedPartially(")
        assertTrue(watched.contains("kbFolderResolvedTmdbId(item, normalized, resolvedTmdbIds)"))
        val partial = layouts.substringAfter("private fun itemWatchedPartially(")
            .substringBefore("private fun normalizeItemType(")
        assertTrue(partial.contains("kbFolderResolvedTmdbId(item, normalized, resolvedTmdbIds)"))

        val phone = code(KB_PHONE)
        val keys = phone.substringAfter("internal fun mobileKbWatchedKeys(")
            .substringBefore("@Composable")
        assertTrue(keys.contains("kbFolderWatchedKeys(item, resolvedIds, resolvedTmdbIds)"))
        assertTrue(phone.contains("resolvedTmdbIds"))
    }

    // ── D4: empty and error states are announced with focusable recovery ─

    @Test
    fun `all hidden states are live regions with a recovery action`() {
        val status = code(KB_STATUS)
        assertTrue(status.contains("liveRegion = LiveRegionMode.Polite"))

        val mobileStatus = code(MOBILE_CHROME)
            .substringAfter("fun MobileStatus(")
        assertTrue(mobileStatus.contains("liveRegion = LiveRegionMode.Polite"))
        assertTrue(mobileStatus.contains("actionRequester.requestFocus()"))
        assertTrue(mobileStatus.contains(".focusRequester(actionRequester)"))

        val browseStatus = code(BROWSE_MOBILE)
            .substringAfter("private fun BrowseStatus(")
        assertTrue(browseStatus.contains("MobileStatus("))
        assertTrue(!browseStatus.contains("Column("))

        listOf(COLLECTION_TV, STUDIO, DECADE, TAG, KB_LAYOUTS, GRID_TV).forEach { path ->
            val screen = code(path)
            assertTrue("$path: all-hidden uses the empty status card", screen.contains("icon = KB_STATUS_ICON_EMPTY"))
            assertTrue(
                "$path: all-hidden offers UNHIDE ALL",
                screen.contains("HiddenTitles.unhideAll(context)")
            )
        }
        listOf(COLLECTION_PHONE, KB_PHONE, BROWSE_MOBILE, GRID_PHONE).forEach { path ->
            val screen = code(path)
            assertTrue(
                "$path: phone all-hidden offers UNHIDE ALL",
                screen.contains("HiddenTitles.unhideAll(context)")
            )
        }
    }

    // ── test plumbing ───────────────────────────────────────────────────

    private fun item(
        id: String,
        type: String = "movie",
        tmdbId: Int? = null
    ) = KBContentItem(
        id = id,
        type = type,
        title = "Title $id",
        posterUrl = null,
        backdropUrl = null,
        year = "2020",
        rating = null,
        tmdbId = tmdbId
    )

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /** Source with comment-only lines dropped, so a rule grades code. */
    private fun code(path: String): String =
        source(path)
            .lines()
            .filterNot { line ->
                val trimmed = line.trimStart()
                trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
            }
            .joinToString("\n")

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

    private companion object {
        const val UI = "com/kennyb1201/kbstream/ui/"

        const val STUDIO = "${UI}studio/StudioScreen.kt"
        const val DECADE = "${UI}decade/DecadeScreen.kt"
        const val TAG = "${UI}tag/TagScreen.kt"
        const val COLLECTION_TV = "${UI}collection/CollectionScreen.kt"
        const val GRID_TV = "${UI}home/CatalogGridScreen.kt"
        const val KB_TV = "${UI}kb/KBFolderScreen.kt"
        const val KB_LAYOUTS = "${UI}kb/KBFolderLayouts.kt"
        const val KB_VM = "${UI}kb/KBFolderViewModel.kt"
        const val KB_RULES = "${UI}kb/KBFolderNavRules.kt"

        const val BROWSE_MOBILE = "${UI}mobile/BrowseSectionsMobile.kt"
        const val BROWSE_SEE_ALL = "${UI}browse/BrowseRailSeeAll.kt"
        const val COLLECTION_PHONE = "${UI}mobile/CollectionScreenMobile.kt"
        const val GRID_PHONE = "${UI}mobile/CatalogGridScreenMobile.kt"
        const val KB_PHONE = "${UI}mobile/KBFolderScreenMobile.kt"

        const val LIBRARY = "${UI}library/LibraryScreen.kt"
        const val GENRE_ROW = "${UI}components/GenreChipRow.kt"
        const val POSTER_CARD = "${UI}components/PosterCard.kt"
        const val KB_STATUS = "${UI}components/KBStatusMessage.kt"
        const val MOBILE_CHROME = "${UI}components/touch/MobileChrome.kt"
    }
}
