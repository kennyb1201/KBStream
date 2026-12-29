package com.kennyb1201.kbstream.ui.components

import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Per-element registry for every PosterContextMenu( site in main sources.
 *
 * Every entry names the real opening element, a counted wiring anchor, and the
 * line window that ties the wiring to that element. One entry maps to one
 * PosterContextMenu( site; a file with four menus must register four distinct
 * elements.
 */
class MenuSemanticsContractTest {

    /**
     * Stated windows, by wiring family.
     *
     * CARD_COMPOSABLE: a card's builder and its card call live in one composable
     * body, so the wiring is within one body length of the card's signature or
     * call.
     * RAIL_ITEM: a rail card call, its long-press handler and the semantics
     * lambda passed at the call site share one lazy item block.
     * CONTROL_SITE: a button, chip or row keeps its long-press handler and its
     * semantics actions next to each other.
     * MENU_DEFINITION: the menu definition anchors itself.
     */
    private enum class Family(val windowLines: Int) {
        CARD_COMPOSABLE(130),
        RAIL_ITEM(90),
        CONTROL_SITE(30),
        MENU_DEFINITION(0)
    }

    private data class Entry(
        val file: String,
        val menu: String,
        val element: String,
        val elementAnchor: String,
        val evidence: String,
        val evidenceCount: Int = 1,
        val family: Family,
        val exemptReason: String? = null
    )

    private val registry = listOf(
        // Detail TV: media, studio chip, related/collection, season, Play, library
        Entry(
            "ui/detail/DetailScreen.kt", "media image menu",
            "Detail media rail cards (MediaThumbCard)",
            "MediaThumbCard(", "semanticsActions = mediaSemantics",
            family = Family.RAIL_ITEM
        ),
        Entry(
            "ui/detail/DetailScreen.kt", "studio chip menu",
            "Detail TV studio chips (networks/production rails)",
            "target = StudioChipMenuTarget(", "semanticsActions = studioChipMenuActions(",
            evidenceCount = 2, family = Family.RAIL_ITEM
        ),
        Entry(
            "ui/detail/DetailScreen.kt", "related/collection poster menu",
            "Detail TV collection/recommendation cards (PosterGridCard)",
            "private fun PosterGridCard(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/detail/DetailScreen.kt", "season menu",
            "Detail TV season posters (SeasonPosterRow)",
            "SeasonPosterRow(", "seasonSemanticsActions = { seasonNum ->",
            family = Family.RAIL_ITEM
        ),
        Entry(
            "ui/detail/DetailScreen.kt", "Play button menu",
            "Detail header Play button",
            "onLongClick = { playButtonMenu = true }", "R.string.detail_play_from_beginning",
            evidenceCount = 2, family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/detail/DetailScreen.kt", "library/Simkl menu",
            "Detail header library button",
            "onLongClick = { libraryButtonMenu = true }", "kbCustomActions(libraryActions)",
            family = Family.CONTROL_SITE
        ),
        // Detail phone: library, media, season, episode, poster
        Entry(
            "ui/mobile/DetailScreenMobile.kt", "library/Simkl menu",
            "Detail phone header library button",
            "onLongClick = { libraryMenu = true }", "kbCustomActions(phoneLibraryActions)",
            family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/mobile/DetailScreenMobile.kt", "media image menu",
            "Detail phone media rail cards (MediaThumb)",
            "MediaThumb(", "semanticsActions = mediaOverrideMenuActions(",
            family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/mobile/DetailScreenMobile.kt", "season menu",
            "Detail phone season chips",
            "onLongClick = seasonLongClick", "kbCustomActions(seasonSemantics)",
            family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/mobile/DetailScreenMobile.kt", "episode row menu",
            "Detail phone episode rows/cards",
            "episodeMenu = EpisodeMenuTarget(", "episodeRowSemanticsActions(",
            evidenceCount = 2, family = Family.RAIL_ITEM
        ),
        Entry(
            "ui/mobile/DetailScreenMobile.kt", "poster menu",
            "Detail phone recommendation poster cards (RecommendationTile)",
            "private fun RecommendationTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        // Search TV: recent chip, title rails, browse chip, category chip
        Entry(
            "ui/search/SearchScreen.kt", "recent search menu",
            "Search recent-search chips",
            "onLongClick = { recentMenu = recent }", "semanticsActions = listOf(",
            family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/search/SearchScreen.kt", "search title menu",
            "Search title rail cards (TitlePosterTile)",
            "TitlePosterTile(", "onLongClick = tileLongClick",
            evidenceCount = 2, family = Family.RAIL_ITEM
        ),
        Entry(
            "ui/search/SearchScreen.kt", "browse chip menu",
            "Search browse chips passed to SearchBrowseBrowser",
            "onChipLongPress = { categoryKey, entry, chipRequester ->",
            "onChipSemanticsActions = { categoryKey, entry ->",
            family = Family.RAIL_ITEM
        ),
        Entry(
            "ui/search/SearchScreen.kt", "category chip menu",
            "Search browse category chips",
            "onCategoryLongPress = { category ->",
            "onCategorySemanticsActions = { category ->",
            family = Family.RAIL_ITEM
        ),
        // Search phone: title cards, recent chip, browse chip, category chip
        Entry(
            "ui/mobile/SearchScreenMobile.kt", "search result menu",
            "Phone search title cards (SearchTile)",
            "fun SearchTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/SearchScreenMobile.kt", "recent search menu",
            "Phone recent-search TouchChoiceChips",
            "onLongClick = { recentMenu = recent }", "semanticsActions = listOf(",
            evidenceCount = 2, family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/mobile/SearchScreenMobile.kt", "browse chip menu",
            "Phone browse chips (BrowseChip)",
            "chipMenu = category.key to entry", "semanticsActions = listOf(",
            evidenceCount = 2, family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/mobile/SearchScreenMobile.kt", "category chip menu",
            "Phone browse category TouchChoiceChips",
            "if (hiddenCount > 0) categoryMenu = category", "semanticsActions = if (",
            family = Family.CONTROL_SITE
        ),
        // Home: continue watching, upcoming, poster rails, browse shortcut
        Entry(
            "ui/home/HomeScreen.kt", "continue watching menu",
            "Home Continue Watching cards (CompactUpNextCard)",
            "private fun CompactUpNextCard(", "semanticsActions = menuActions",
            evidenceCount = 4, family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/home/HomeScreen.kt", "upcoming menu",
            "Home Upcoming cards (UpcomingEpisodeCard)",
            "private fun UpcomingEpisodeCard(", "semanticsActions = menuActions",
            evidenceCount = 4, family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/home/HomeScreen.kt", "poster menu",
            "Home poster rail cards",
            "PosterCard(", "homeCardMenuActions(",
            evidenceCount = 6, family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/home/HomeScreen.kt", "browse shortcut menu",
            "Home browse-shortcut rail chips",
            "onShortcutLongPress = { shortcut, requester ->",
            "shortcutSemanticsActions = { shortcut ->",
            family = Family.RAIL_ITEM
        ),
        // Home phone: continue watching, upcoming, rail cards
        Entry(
            "ui/mobile/HomeScreenMobile.kt", "continue watching menu",
            "Phone Continue Watching cards (ContinueWatchingCard)",
            "private fun ContinueWatchingCard(", "semanticsActions = menuActions",
            evidenceCount = 6, family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/HomeScreenMobile.kt", "upcoming menu",
            "Phone Upcoming cards (UpcomingCard)",
            "private fun UpcomingCard(", "semanticsActions = menuActions",
            evidenceCount = 6, family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/HomeScreenMobile.kt", "rail card menu",
            "Phone home rail cards",
            "val menuActions = rememberPosterCardMenuActions(", "semanticsActions = menuActions",
            evidenceCount = 6, family = Family.CARD_COMPOSABLE
        ),
        // Single-menu screens: each card/row family names its own opening element.
        Entry(
            "ui/actor/ActorScreen.kt", "actor credit menu",
            "Actor credit cards (ActorCreditCard)",
            "private fun ActorCreditCard(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/collection/CollectionScreen.kt", "collection part menu",
            "Collection poster tiles (CollectionPosterTile)",
            "private fun CollectionPosterTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/decade/DecadeScreen.kt", "decade card menu",
            "Decade rail cards (GlobalPosterCard)",
            "GlobalPosterCard(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/detail/DetailEpisodeMenu.kt", "episode menu",
            "TV episode row semantics helper (episodeRowSemanticsActions)",
            "internal fun episodeRowSemanticsActions(", "R.string.detail_mark_as_watched",
            evidenceCount = 3, family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/home/CatalogGridScreen.kt", "catalog card menu",
            "Catalog grid cards (GlobalPosterCard)",
            "GlobalPosterCard(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/kb/KBFolderScreen.kt", "folder item menu",
            "KBFolder TV folder body/cards",
            "KBFolderBody(",
            "CompositionLocalProvider(LocalKBFolderItemMenuActions provides itemSemantics)",
            family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/library/LibraryCalendarPane.kt", "calendar reminder menu",
            "Calendar episode rows (CalendarEpisodeRow)",
            "CalendarEpisodeRow(", "semanticsActions = episodeActions",
            family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/library/LibraryScreen.kt", "library card menu",
            "Library poster cards (LibraryPosterCard)",
            "private fun LibraryPosterCard(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/ActorScreenMobile.kt", "actor credit menu",
            "Phone actor credit tiles (CreditTile)",
            "private fun CreditTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/BrowseSectionsMobile.kt", "browse card menu",
            "Phone browse tiles (BrowseTile)",
            "private fun BrowseTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/CatalogGridScreenMobile.kt", "catalog card menu",
            "Phone catalog tiles (CatalogTile)",
            "private fun CatalogTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/CollectionScreenMobile.kt", "collection card menu",
            "Phone collection part tiles (CollectionPartTile)",
            "private fun CollectionPartTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/KBFolderScreenMobile.kt", "folder card menu",
            "Phone KBFolder tiles (TouchGlobalPosterTile)",
            "TouchGlobalPosterTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/LibraryScreenMobile.kt", "library card menu",
            "Phone library tiles (LibraryTile)",
            "private fun LibraryTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/mobile/StreamsScreenMobile.kt", "streams card menu",
            "Phone stream cards (MobileStreamCard)",
            "MobileStreamCard(", "semanticsActions = streamActions",
            family = Family.CONTROL_SITE
        ),
        // SourcePicker Batch I4: TV stream rows now open the same long-press
        // menu as the phone, on the pressed row's own record.
        Entry(
            "ui/streams/StreamsScreen.kt", "TV streams row menu",
            "TV stream rows (StreamCard long-press)",
            "menuRecord?.let { pressed ->", "SourceRowMenuRules.isAllowedForDownload(",
            family = Family.CONTROL_SITE
        ),
        Entry(
            "ui/search/PickerScreen.kt", "picker card menu",
            "Picker tiles (PickerTile)",
            "private fun PickerTile(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/studio/StudioScreen.kt", "studio card menu",
            "Studio rail cards (GlobalPosterCard)",
            "GlobalPosterCard(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/tag/TagScreen.kt", "tag card menu",
            "Tag rail cards (GlobalPosterCard)",
            "GlobalPosterCard(", "semanticsActions = menuActions",
            family = Family.CARD_COMPOSABLE
        ),
        Entry(
            "ui/components/PosterContextMenu.kt", "menu definition",
            "TV menu definition",
            "fun PosterContextMenu(", "fun PosterContextMenu(",
            family = Family.MENU_DEFINITION
        ),
        Entry(
            "ui/components/touch/TouchContextMenu.kt", "touch menu definition",
            "touch menu definition",
            "fun PosterContextMenu(", "fun PosterContextMenu(",
            family = Family.MENU_DEFINITION
        )
    )

    @Test
    fun everyMenuSiteIsRegisteredWithOpeningElementEvidence() {
        val root = sourceRoot()
        val exemptions = registry.filter { it.exemptReason != null }
        assertTrue("Exempt list must stay empty: $exemptions", exemptions.isEmpty())
        val registryByFile = registry.groupBy { it.file }
        val sourceFiles = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associateBy { it.relativeTo(root).invariantSeparatorsPath }
        val violations = mutableListOf<String>()
        for ((path, file) in sourceFiles) {
            val text = file.readText()
            val lines = text.lines()
            val actual = Regex("PosterContextMenu\\(").findAll(text).count()
            val entries = registryByFile[path].orEmpty()
            if (actual != entries.size) {
                violations += "$path: $actual menu sites, ${entries.size} registry entries"
            }
            val elements = entries.map { it.element }
            if (elements.size != elements.toSet().size) {
                violations += "$path: duplicate opening element names in registry"
            }
            entries.forEach { entry ->
                val elementLines = lines.indices
                    .filter { lines[it].contains(entry.elementAnchor) }
                    .map { it + 1 }
                val evidenceLines = lines.indices
                    .filter { lines[it].contains(entry.evidence) }
                    .map { it + 1 }
                if (elementLines.isEmpty()) {
                    violations += "$path: opening element anchor '${entry.elementAnchor}' " +
                        "missing (${entry.menu})"
                }
                if (evidenceLines.size != entry.evidenceCount) {
                    violations += "$path: wiring evidence '${entry.evidence}' occurs " +
                        "${evidenceLines.size} times, registry claims ${entry.evidenceCount} " +
                        "(${entry.menu})"
                }
                val window = entry.family.windowLines
                val anchored = elementLines.any { elementLine ->
                    evidenceLines.any { evidenceLine ->
                        abs(elementLine - evidenceLine) <= window
                    }
                }
                if (!anchored) {
                    violations += "$path: wiring evidence '${entry.evidence}' is not within " +
                        "$window lines of opening element '${entry.elementAnchor}' " +
                        "(${entry.menu})"
                }
            }
        }
        registryByFile.keys.filter { it !in sourceFiles }.forEach {
            violations += "$it: registry points at a missing file"
        }
        assertTrue("Per-element contract violations:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun exemptListIsPinnedEmpty() {
        val exemptions = registry.filter { it.exemptReason != null }
        assertEquals(emptyList<Entry>(), exemptions)
    }

    private fun sourceRoot(): File {
        val candidates = listOf(
            File("src/main/java/com/kennyb1201/kbstream"),
            File("app/src/main/java/com/kennyb1201/kbstream")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Cannot find main source root from ${File(".").absolutePath}")
    }
}
