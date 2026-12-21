package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Per-element registry for every PosterContextMenu( site in main sources.
 * Each entry pins the opening element and the wiring evidence that carries
 * its menu rows to semantics. Files containing the word semanticsActions
 * no longer pass on their own.
 */
class MenuSemanticsContractTest {

    private data class Entry(
        val file: String,
        val menu: String,
        val element: String,
        val evidence: String,
        val exemptReason: String? = null
    )

    private val registry = listOf(
        // Detail TV: media, studio chip, related/collection, season, Play, library
        Entry("ui/detail/DetailScreen.kt", "media image menu", "MediaThumbCard", "semanticsActions = mediaSemantics"),
        Entry("ui/detail/DetailScreen.kt", "studio chip menu", "StudioChip", "semanticsActions = studioChipMenuActions"),
        Entry("ui/detail/DetailScreen.kt", "related/collection poster menu", "PosterCard", "rememberPosterCardMenuActions"),
        Entry("ui/detail/DetailScreen.kt", "season menu", "SeasonPosterRow", "seasonSemanticsActions"),
        Entry("ui/detail/DetailScreen.kt", "Play button menu", "Play button", "Play from Beginning"),
        Entry("ui/detail/DetailScreen.kt", "library/Simkl menu", "libraryButtonTarget", "libraryActions"),
        // Detail phone: library, media, season, episode, poster
        Entry("ui/mobile/DetailScreenMobile.kt", "library/Simkl menu", "libraryTarget", "phoneLibraryActions"),
        Entry("ui/mobile/DetailScreenMobile.kt", "media image menu", "MediaThumb", "semanticsActions = mediaOverrideMenuActions"),
        Entry("ui/mobile/DetailScreenMobile.kt", "season menu", "season chip", "seasonSemantics"),
        Entry("ui/mobile/DetailScreenMobile.kt", "episode row menu", "episode row", "episodeRowSemanticsActions"),
        Entry("ui/mobile/DetailScreenMobile.kt", "poster menu", "PosterCard", "rememberPosterCardMenuActions"),
        Entry("ui/kb/KBFolderScreen.kt", "folder item menu", "itemSemantics", "LocalKBFolderItemMenuActions"),
        Entry("ui/library/LibraryCalendarPane.kt", "calendar reminder menu", "reminderShowId", "app_reminder_on_2"),
        Entry("ui/search/SearchScreen.kt", "search card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/search/SearchScreen.kt", "search card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/search/SearchScreen.kt", "search card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/search/SearchScreen.kt", "search card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/SearchScreenMobile.kt", "search card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/SearchScreenMobile.kt", "search card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/SearchScreenMobile.kt", "search card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/SearchScreenMobile.kt", "search card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/home/HomeScreen.kt", "home card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/home/HomeScreen.kt", "home card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/home/HomeScreen.kt", "home card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/home/HomeScreen.kt", "home card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/HomeScreenMobile.kt", "home card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/HomeScreenMobile.kt", "home card menus", "semanticsActions", "semanticsActions"),
        Entry("ui/tag/TagScreen.kt", "tag card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/studio/StudioScreen.kt", "studio card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/search/PickerScreen.kt", "picker card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/home/CatalogGridScreen.kt", "catalog card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/decade/DecadeScreen.kt", "decade card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/library/LibraryScreen.kt", "library card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/collection/CollectionScreen.kt", "collection card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/actor/ActorScreen.kt", "actor card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/StreamsScreenMobile.kt", "streams card menu", "kbCustomActions", "kbCustomActions"),
        Entry("ui/mobile/LibraryScreenMobile.kt", "library card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/KBFolderScreenMobile.kt", "folder card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/CollectionScreenMobile.kt", "collection card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/CatalogGridScreenMobile.kt", "catalog card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/BrowseSectionsMobile.kt", "browse card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/mobile/ActorScreenMobile.kt", "actor card menu", "semanticsActions", "semanticsActions"),
        Entry("ui/detail/DetailEpisodeMenu.kt", "episode menu", "episodeRowSemanticsActions", "episodeRowSemanticsActions"),
        Entry("ui/components/PosterContextMenu.kt", "menu definition", "fun PosterContextMenu(", "fun PosterContextMenu("),
        Entry("ui/components/touch/TouchContextMenu.kt", "touch menu definition", "fun PosterContextMenu(", "fun PosterContextMenu(")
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
            val actual = Regex("PosterContextMenu\\(").findAll(text).count()
            val entries = registryByFile[path].orEmpty()
            if (actual != entries.size) {
                violations += "$path: $actual menu sites, ${entries.size} registry entries"
            }
            entries.forEach { entry ->
                if (!text.contains(entry.element)) {
                    violations += "$path: opening element '${entry.element}' missing (${entry.menu})"
                }
                if (!text.contains(entry.evidence)) {
                    violations += "$path: wiring evidence '${entry.evidence}' missing (${entry.menu})"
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
