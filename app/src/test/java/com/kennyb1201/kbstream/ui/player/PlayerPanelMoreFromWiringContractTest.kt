package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPanelMoreFromWiringContractTest {

    private val mainRoot: File by lazy {
        generateSequence(File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
            .map { File(it, "app/src/main/java") }
            .first { it.isDirectory }
    }

    private fun source(relative: String): String {
        val file = File(mainRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun flat(value: String): String = value.replace(Regex("\\s+"), " ")

    private fun checkEngine(relative: String, readyCaller: String, functionTail: String) {
        val raw = source(relative)
        val flatSource = flat(raw)

        assertTrue(
            "$relative: READY/file-open must call cold fill and More From prefetch beside it",
            flatSource.contains("startPanelColdFillIfNeeded() startPanelMoreFromIfNeeded()")
        )
        if (readyCaller == "native") {
            assertTrue(
                "native READY must start both after STATE_READY",
                flatSource.contains("startChapterRead() startPanelColdFillIfNeeded() startPanelMoreFromIfNeeded()")
            )
        } else {
            assertTrue(
                "MPV onFileLoaded must start both after the file opens",
                flatSource.contains("private fun onFileLoaded(mediaTitle: String?) { fileLoaded = true startPanelColdFillIfNeeded() startPanelMoreFromIfNeeded()")
            )
        }

        val coldFill = raw
            .substringAfter("private fun startPanelColdFillIfNeeded()")
            .substringBefore("private fun startPanelMoreFromIfNeeded()")
        assertTrue("$relative cold fill still updates panelData", coldFill.contains("panelData = result.panel"))
        assertTrue("$relative cold fill still notifies chrome", coldFill.contains("chrome?.notifyPanelDataUpdated()"))
        val notifyIndex = coldFill.lastIndexOf("chrome?.notifyPanelDataUpdated()")
        val chainIndex = coldFill.lastIndexOf("startPanelMoreFromIfNeeded()")
        assertTrue(
            "$relative More From prefetch must chain after changed cold fill lands",
            chainIndex > notifyIndex && notifyIndex >= 0
        )

        val moreFrom = raw
            .substringAfter("private fun startPanelMoreFromIfNeeded()")
            .substringBefore(functionTail)
        val flatMoreFrom = flat(moreFrom)
        assertTrue(
            "$relative must call the shared loader",
            flatMoreFrom.contains("loadMoreFromCrew( repository = tmdbRepository, panelData = requestPanel,")
        )
        assertTrue(
            "$relative must guard landing by panel/url/season/episode identity",
            flatMoreFrom.contains(
                "if (requestPanel !== panelData || requestUrl != currentUrl || " +
                    "requestSeason != season || requestEpisode != episode )"
            )
        )
        assertTrue(
            "$relative must land through a panelData copy and notifyPanelDataUpdated",
            flatMoreFrom.contains("panelData = panelData.copy(moreFrom = result)") &&
                flatMoreFrom.contains("chrome?.notifyPanelDataUpdated()")
        )

        val recommendation = raw
            .substringAfter("override fun onChromePanelRecommendationPressed(rec: PlayerPanelRecommendation)")
            .substringBefore("private fun startPanelColdFillIfNeeded()")
        val flatRecommendation = flat(recommendation)
        assertTrue(
            "$relative recommendation click must save progress first",
            flatRecommendation.contains("saveProgress( reason = \"recommendation\"")
        )
        assertTrue(
            "$relative recommendation click must keep the go_details handoff",
            flatRecommendation.contains("BywHandoff.PendingByw( action = \"go_details\"")
        )
        val saveIndex = flatRecommendation.indexOf("saveProgress( reason = \"recommendation\"")
        val finishIndex = flatRecommendation.lastIndexOf("finish()")
        assertTrue("$relative must save before finish", saveIndex >= 0 && finishIndex > saveIndex)
        if (readyCaller == "mpv") {
            val pauseIndex = flatRecommendation.indexOf("surface?.setPaused(true)")
            assertTrue("MPV must keep pausing first", pauseIndex >= 0 && pauseIndex < saveIndex)
        }
        val announced = flat(raw)
            .substringAfter("private fun isAnnouncedSave(reason: String): Boolean =")
            .substringBefore("private fun traceSaveBailed")
        assertTrue(
            "$relative must announce recommendation saves",
            announced.contains("reason == \"recommendation\"")
        )
        assertTrue(
            "$relative must keep actor/stop/exit announcements",
            announced.contains("reason == \"actor\" || reason == \"stop\" || reason == \"exit\"")
        )
    }

    @Test
    fun `both engines prefetch after READY or cold fill with identity guard and deferred landing`() {
        checkEngine(
            "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt",
            "native",
            "private fun navigateToActor("
        )
        checkEngine(
            "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt",
            "mpv",
            "// ── the chrome's focus policy"
        )
    }

    @Test
    fun `shared loader uses actor rules and never the person store`() {
        val loader = source("com/kennyb1201/kbstream/data/player/PlayerPanelMoreFrom.kt")
        val flatLoader = flat(loader)
        assertTrue(flatLoader.contains("suspend fun loadMoreFromCrew( repository: TmdbRepository, panelData: PlayerPanelData, onlyShowLanguage: String? = null, hiddenTitleKeys: Set<String> = emptySet() )"))
        assertTrue(flatLoader.contains("repository.getPerson(personId)"))
        assertTrue(flatLoader.contains("eligibleCredits()"))
        assertTrue(flatLoader.contains("filmographyRanking()"))
        assertTrue(flatLoader.contains("MAX_MORE_FROM_PEOPLE = 6"))
        assertTrue(flatLoader.contains("MAX_MORE_FROM_TITLES = 12"))
        assertTrue(flatLoader.contains("PANEL_MORE_FROM: people="))
        assertTrue(flatLoader.contains("async(Dispatchers.IO)"))
        assertFalse("More From must never use the person-card store", loader.contains("PlayerPanelPersonStore"))

        val panelData = source("com/kennyb1201/kbstream/data/player/PlayerPanelData.kt")
        val toJson = panelData.substringAfter("fun toJson()").substringBefore("companion object")
        assertFalse("More From must not be serialized into launch JSON", toJson.contains("moreFrom"))
    }

    @Test
    fun `more-from renders after crew before full cast and stays out of the person-card map`() {
        val chrome = source("com/kennyb1201/kbstream/ui/player/PlayerChrome.kt")
        val bindPanel = chrome.substringAfter("private fun bindPanel(").substringBefore("private fun renderRecommendationBand(")
        val crew = bindPanel.indexOf("addPanelSectionHeading(content, R.string.panel_crew)")
        val more = bindPanel.indexOf("R.string.panel_more_from_director_writer")
        val fullCast = bindPanel.indexOf("addPanelSectionHeading(content, R.string.panel_full_cast)")
        assertTrue("crew section exists", crew >= 0)
        assertTrue("more-from heading exists", more >= 0)
        assertTrue("full cast section exists", fullCast >= 0)
        assertTrue("paint order is crew, more-from, full cast", crew < more && more < fullCast)

        val recommendationBand = chrome
            .substringAfter("private fun renderRecommendationBand(")
            .substringBefore("private fun recommendationCreditLine(")
        assertFalse(
            "recommendation tiles are titles, not people: never enter panelPersonIds",
            recommendationBand.contains("panelPersonIds")
        )
        assertTrue(
            "credit lines use localized panel_director / panel_writer labels",
            chrome.contains("R.string.panel_director") && chrome.contains("R.string.panel_writer")
        )
    }

    @Test
    fun `more-from loader and selection stay out of Detail Home Library and Up Next`() {
        val uiRoot = File(mainRoot, "com/kennyb1201/kbstream/ui")
        val dirs = listOf("detail", "home", "library").map { File(uiRoot, it) }
        val files = dirs.flatMap { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        } + listOf(
            File(uiRoot, "mobile/DetailScreenMobile.kt"),
            File(uiRoot, "mobile/HomeScreenMobile.kt"),
            File(uiRoot, "mobile/LibraryScreenMobile.kt")
        )
        files.forEach { file ->
            val text = file.readText()
            listOf("PlayerPanelMoreFrom", "loadMoreFromCrew", "selectMoreFromCrew").forEach { symbol ->
                assertFalse("${file.name} must not import $symbol", text.contains(symbol))
            }
        }
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt").forEach { name ->
            val src = source("com/kennyb1201/kbstream/ui/player/$name")
            val nextUp = src.substringAfter("private fun showNextUpPanel(")
                .substringBefore("private fun armNextUpAutoAdvance")
            assertFalse("$name Up Next must not carry More From", nextUp.contains("moreFrom"))
        }
    }
}
