package com.kennyb1201.kbstream.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Batch T: Robolectric semantics tests for the card menu mirror plus the
 * single-owner/required-host contract pins from Batch H.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = BatchTSemanticsTest.NoopApplication::class, sdk = [35])
class BatchTSemanticsTest {

    class NoopApplication : Application()

    @get:Rule
    val composeRule = createComposeRule()

    private val labels = PosterMenuLabelBundle(
        goToDetails = "Go to Details",
        playManually = "Play Manually",
        playFromBeginning = "Play from Beginning",
        addToLibrary = "Add to Library",
        inLibrary = "In Library",
        addToList = "Add to list…",
        like = "Like this title",
        dislike = "Dislike this title",
        rate = "Rate this title",
        remindMe = "Remind me when it airs",
        reminderOn = "Reminder on",
        hideEverywhere = "Hide everywhere",
        markWatched = "Mark as Watched",
        markUnwatched = "Mark as Unwatched",
        unavailableSuffix = "unavailable"
    )

    @Test
    fun `seeded card semantics labels equal posterMenuRows for no state partly and fully watched`() {
        val host = PosterMenuHostState()
        val calls = mutableListOf<String>()
        listOf(
            WatchedState.NONE to "Mark as Watched",
            WatchedState.PARTLY to "Mark as Unwatched",
            WatchedState.FULLY to "Mark as Unwatched"
        ).forEach { (watched, watchedLabel) ->
            val spec = PosterMenuSpec(
                hasLibrary = true,
                hasHide = true,
                hasTaste = true,
                hasGoToDetails = true,
                hasWatchedToggle = true,
                watched = watched
            )
            val expected = posterMenuRows(labels, spec).map { it.label }
            val actions = posterMenuRows(labels, spec).toKBCustomActions(
                PosterMenuHandlers(
                    derived = mapOf(
                        PosterMenuActionId.GO_TO_DETAILS to { calls += "details" },
                        PosterMenuActionId.ADD_TO_LIBRARY to { calls += "library" },
                        PosterMenuActionId.ADD_TO_LIST to { calls += "list" },
                        PosterMenuActionId.RATE to { calls += "rate" },
                        PosterMenuActionId.MARK_WATCHED to { calls += "watched" },
                        PosterMenuActionId.MARK_UNWATCHED to { calls += "watched" }
                    )
                )
            )
            composeRule.setContent {
                CompositionLocalProvider(LocalPosterMenuHost provides host) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .testTag("seed_card")
                            .kbCustomActions(actions = actions)
                    )
                }
            }
            composeRule.waitForIdle()
            val config = composeRule.onNodeWithTag("seed_card")
                .fetchSemanticsNode().config[SemanticsProperties.CustomActions]
            assertEquals(expected, config.map { it.label })
            assertTrue(config.any { it.label == watchedLabel })
            actions.first { it.label == "Go to Details" }.onAction()
            actions.first { it.label == "Add to list…" }.onAction()
            assertEquals(listOf("details", "list"), calls)
        }
    }

    @Test
    fun `host opens list and rating dialogs with no menu composed and clears on dismiss`() {
        val host = PosterMenuHostState()
        val listTarget = LibraryAddTarget("movie", "tt1", 1, "Seed", 2026, null)
        val ratingTarget = HideTarget("Seed", "movie", null, listOf("tt1", "1"), 2026)
        composeRule.setContent {
            CompositionLocalProvider(LocalPosterMenuHost provides host) {
                PosterMenuHost(state = host, tv = true)
            }
        }
        composeRule.runOnIdle { host.openListPicker(listTarget, invokerKey = "card_1") }
        composeRule.waitForIdle()
        assertNotNull(host.libraryPickTarget)
        assertEquals("card_1", host.lastInvokerKey)
        composeRule.runOnIdle { host.clearListPicker() }
        assertNull(host.libraryPickTarget)

        composeRule.runOnIdle { host.openRating(ratingTarget, invokerKey = "card_2") }
        composeRule.waitForIdle()
        assertNotNull(host.ratingTarget)
        assertEquals("card_2", host.lastInvokerKey)
        composeRule.runOnIdle { host.clearRating() }
        assertNull(host.ratingTarget)
    }

    @Test
    fun `batch H singles out PosterMenuHost as the menu dialog owner and requires a host`() {
        val root = findMainRoot()
        val tv = File(root, "ui/components/PosterContextMenu.kt").readText()
        val phone = File(root, "ui/components/touch/TouchContextMenu.kt").readText()
        listOf(tv, phone).forEach { menu ->
            assertTrue(menu.contains("LocalPosterMenuHost.current"))
            assertTrue(!menu.contains("rememberPosterMenuHostState()"))
            assertTrue(!menu.contains("TvTitleRatingDialog("))
            assertTrue(!menu.contains("TouchTitleRatingDialog("))
            assertTrue(!menu.contains("LibraryAddToListDialog("))
        }
        val host = File(root, "ui/components/PosterMenuHost.kt").readText()
        assertTrue(host.contains("error(\"PosterMenuHost is not composed for this screen\")"))

        val dialogCallers = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file ->
                val text = file.readText()
                text.contains("TvTitleRatingDialog(") ||
                    text.contains("TouchTitleRatingDialog(") ||
                    text.contains("LibraryAddToListDialog(")
            }
            .map { it.name }
            .toSet()
        assertEquals(setOf("TitleRatingDialog.kt", "LibraryPicker.kt", "PosterMenuHost.kt"), dialogCallers)
    }

    @Test
    fun `home tv family matches rows and caller spy fires`() {
        assertFamily("home_tv", PosterMenuSpec(
            hasLibrary = true, hasHide = true, hasTaste = true, hasGoToDetails = true,
            hasWatchedToggle = true, watched = WatchedState.PARTLY,
            callerRows = listOf(PosterMenuCallerRow(handlerKey = "remove_cw", label = "Remove from Continue Watching"))
        ))
    }

    @Test
    fun `home phone family matches rows and caller spy fires`() {
        assertFamily("home_phone", PosterMenuSpec(
            hasLibrary = true, hasHide = true, hasTaste = true, hasGoToDetails = true,
            hasWatchedToggle = true, watched = WatchedState.FULLY,
            callerRows = listOf(PosterMenuCallerRow(handlerKey = "remove_cw", label = "Remove from Continue Watching"))
        ))
    }

    @Test fun `library tv family matches rows`() = assertLibraryFamily("library_tv", WatchedState.NONE)

    @Test fun `library phone family matches rows`() = assertLibraryFamily("library_phone", WatchedState.PARTLY)

    @Test fun `search tv family matches rows`() = assertLibraryFamily("search_tv", WatchedState.FULLY)

    @Test fun `search phone family matches rows`() = assertLibraryFamily("search_phone", WatchedState.NONE)

    @Test fun `detail related tv family matches rows`() = assertLibraryFamily("detail_tv", WatchedState.PARTLY)

    @Test fun `detail related phone family matches rows`() = assertLibraryFamily("detail_phone", WatchedState.FULLY)

    @Test fun `ratings grid tv family matches rows`() = assertLibraryFamily("ratings_tv", WatchedState.NONE)

    @Test fun `ratings grid phone family matches rows`() = assertLibraryFamily("ratings_phone", WatchedState.PARTLY)

    @Test fun `actor collection tag grid tv family matches rows`() = assertLibraryFamily("grid_tv", WatchedState.FULLY)

    @Test fun `actor collection tag grid phone family matches rows`() = assertLibraryFamily("grid_phone", WatchedState.NONE)

    private fun assertLibraryFamily(tag: String, watched: WatchedState) {
        assertFamily(tag, PosterMenuSpec(
            hasLibrary = true, hasHide = true, hasTaste = true, hasGoToDetails = true,
            hasWatchedToggle = true, watched = watched
        ))
    }

    private fun assertFamily(tag: String, spec: PosterMenuSpec) {
        val calls = mutableListOf<String>()
        val host = PosterMenuHostState()
        val expected = posterMenuRows(labels, spec).map { it.label }
        val derived = buildMap<PosterMenuActionId, () -> Unit> {
            PosterMenuActionId.entries.forEach { id ->
                put(id) { calls += id.name }
            }
        }
        val callers = spec.callerRows.associate { row -> row.handlerKey to ({ calls += row.handlerKey }) }
        val actions = posterMenuRows(labels, spec).toKBCustomActions(
            PosterMenuHandlers(derived = derived, callers = callers)
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalPosterMenuHost provides host) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .testTag(tag)
                        .kbCustomActions(actions = actions)
                )
            }
        }
        composeRule.waitForIdle()
        val exposed = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode().config[SemanticsProperties.CustomActions]
        assertEquals(expected, exposed.map { it.label })
        actions.first { it.label == "Add to list…" }.onAction()
        assertEquals(PosterMenuActionId.ADD_TO_LIST.name, calls.last())
        val caller = spec.callerRows.firstOrNull()
        if (caller != null) {
            actions.first { it.label == caller.label }.onAction()
            assertEquals(caller.handlerKey, calls.last())
        }
    }

    private fun findMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main root not found")
    }
}
