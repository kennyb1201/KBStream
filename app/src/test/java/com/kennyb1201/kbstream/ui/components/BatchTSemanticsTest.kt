package com.kennyb1201.kbstream.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.ComposeHostActivityRule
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

    @get:Rule(order = 0)
    val composeHostActivity = ComposeHostActivityRule()

    @get:Rule(order = 1)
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
        var current by mutableStateOf(listOf<KBCustomAction>())
        composeRule.setContent {
            CompositionLocalProvider(LocalPosterMenuHost provides host) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .testTag("seed_card")
                        .kbCustomActions(actions = current)
                )
            }
        }
        listOf(
            WatchedState.NONE to "Mark as Watched",
            WatchedState.PARTLY to "Mark as Unwatched",
            WatchedState.FULLY to "Mark as Unwatched"
        ).forEach { (watched, watchedLabel) ->
            val calls = mutableListOf<String>()
            val spec = PosterMenuSpec(
                hasLibrary = true,
                hasHide = true,
                hasTaste = true,
                hasGoToDetails = true,
                hasWatchedToggle = true,
                watched = watched
            )
            val expected = posterMenuRows(labels, spec).map {
                it.label + if (it.destructive) " (destructive)" else ""
            }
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
            composeRule.runOnIdle { current = actions }
            composeRule.waitForIdle()
            val config = composeRule.onNodeWithTag("seed_card")
                .fetchSemanticsNode().config[SemanticsActions.CustomActions]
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
    fun `TV PosterCard exposes menu labels and dispatches host and caller rows`() {
        assertProductionCard(phone = false, watched = WatchedState.PARTLY, tag = "tv_card")
    }

    @Test
    fun `phone TouchPosterCard exposes menu labels and dispatches host and caller rows`() {
        assertProductionCard(phone = true, watched = WatchedState.FULLY, tag = "phone_card")
    }

    private fun assertProductionCard(phone: Boolean, watched: WatchedState, tag: String) {
        val calls = mutableListOf<String>()
        val host = PosterMenuHostState()
        val listTarget = LibraryAddTarget("movie", "tt1", 1, "Seed", 2026, null)
        val hide = HideTarget("Seed", "movie", null, listOf("tt1", "1"), 2026)
        val spec = PosterMenuSpec(
            hasLibrary = true, hasHide = true, hasTaste = true, hasGoToDetails = true,
            hasWatchedToggle = true, watched = watched,
            callerRows = listOf(PosterMenuCallerRow(handlerKey = "remove_cw", label = "Remove from Continue Watching"))
        )
        val actions = posterCardMenuActions(
            context = androidx.test.core.app.ApplicationProvider.getApplicationContext(),
            labels = labels,
            spec = spec,
            host = host,
            feedback = KBFeedbackState(),
            libraryTarget = listTarget,
            hideTarget = hide,
            callers = mapOf("remove_cw" to { calls += "remove_cw" }),
            onClick = { calls += "click" },
            onWatched = { calls += "watched" }
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalPosterMenuHost provides host) {
                if (phone) {
                    com.kennyb1201.kbstream.ui.components.touch.PosterCard(
                        posterUrl = null,
                        contentDescription = "Seed",
                        isWatched = watched == WatchedState.FULLY,
                        isPartiallyWatched = watched == WatchedState.PARTLY,
                        onClick = {},
                        onLongClick = {},
                        modifier = Modifier.size(100.dp, 150.dp).testTag(tag),
                        semanticsActions = actions
                    )
                } else {
                    PosterCard(
                        posterUrl = null,
                        contentDescription = "Seed",
                        isWatched = watched == WatchedState.FULLY,
                        isPartiallyWatched = watched == WatchedState.PARTLY,
                        onClick = {},
                        onLongClick = {},
                        modifier = Modifier.size(100.dp, 150.dp).testTag(tag),
                        semanticsActions = actions
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val exposed = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(
            posterMenuRows(labels, spec).map {
                it.label + if (it.destructive) " (destructive)" else ""
            } + "More actions",
            exposed.map { it.label }
        )
        actions.first { it.label == "Add to list…" }.onAction()
        assertNotNull(host.libraryPickTarget)
        actions.first { it.label == "Rate this title" }.onAction()
        assertNotNull(host.ratingTarget)
        actions.first { it.label == "Remove from Continue Watching" }.onAction()
        actions.first { it.label == labels.markUnwatched }.onAction()
        assertEquals(listOf("remove_cw", "watched"), calls)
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
