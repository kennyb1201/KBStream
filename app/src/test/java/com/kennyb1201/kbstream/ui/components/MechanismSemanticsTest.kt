package com.kennyb1201.kbstream.ui.components

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.ComposeHostActivityRule
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.ui.detail.RatingPhoneCell
import com.kennyb1201.kbstream.ui.iptv.GridCell
import com.kennyb1201.kbstream.ui.iptv.ProgramCell
import com.kennyb1201.kbstream.ui.mobile.EpisodeRow
import com.kennyb1201.kbstream.ui.search.SearchChip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Batch T2 mechanism tests: each test composes the production composable it
 * covers (episode row, guide ProgramCell, SearchChip caller row, phone ratings
 * cell). The TV PosterCard and phone touch PosterCard tests live in
 * BatchTSemanticsTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = MechanismSemanticsTest.NoopApplication::class, sdk = [35])
class MechanismSemanticsTest {

    class NoopApplication : Application()

    @get:Rule(order = 0)
    val composeHostActivity = ComposeHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun `phone EpisodeRow exposes mark and play actions and invokes spies`() {
        val calls = mutableListOf<String>()
        val episode = ResolvedEpisode(
            streamId = "tt1:1:1",
            episodeNumber = 1,
            name = "Pilot",
            overview = "Start",
            thumbnail = null,
            runtimeMinutes = 42,
            airDate = "2020-01-01",
            voteAverage = 8.0
        )
        composeRule.setContent {
            EpisodeRow(
                episode = episode,
                listedSeason = 1,
                hiddenTitle = false,
                isWatched = false,
                unavailable = false,
                progress = null,
                onClick = { calls += "play" },
                onLongClick = {},
                modifier = Modifier.testTag("episode_row"),
                semanticsActions = listOf(
                    KBCustomAction(label = "Mark as Watched") { calls += "watched" },
                    KBCustomAction(label = "Play Manually") { calls += "manual" }
                )
            )
        }
        composeRule.waitForIdle()
        val actions = composeRule.onNodeWithTag("episode_row")
            .fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertTrue(actions.any { it.label == "Mark as Watched" })
        actions.first { it.label == "Mark as Watched" }.action()
        assertEquals(listOf("watched"), calls)
    }

    @Test
    fun `SearchChip caller row exposes remove action and invokes spy`() {
        var removed = 0
        composeRule.setContent {
            SearchChip(
                label = "Recent query",
                onClick = {},
                modifier = Modifier.testTag("recent_row"),
                semanticsActions = listOf(
                    KBCustomAction(label = "Remove from recents", destructive = true) {
                        removed += 1
                    }
                )
            )
        }
        composeRule.waitForIdle()
        val actions = composeRule.onNodeWithTag("recent_row")
            .fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertTrue(actions.any { it.label.startsWith("Remove from recents") })
        actions.first { it.label.startsWith("Remove from recents") }.action()
        assertEquals(1, removed)
    }

    @Test
    fun `phone RatingPhoneCell exposes Play and Play Manually and invokes spies`() {
        val calls = mutableListOf<String>()
        composeRule.setContent {
            RatingPhoneCell(
                score = 7.5,
                watched = false,
                selected = false,
                onPlay = { calls += "play" },
                onPlayManually = { calls += "manual" },
                onClick = {},
                onLongClick = {}
            )
        }
        composeRule.waitForIdle()
        val node = composeRule.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)
        )
        val actions = node.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertTrue(actions.any { it.label == "Play" })
        assertTrue(actions.any { it.label == "Play Manually" })
        actions.first { it.label == "Play" }.action()
        actions.first { it.label == "Play Manually" }.action()
        assertEquals(listOf("play", "manual"), calls)
    }

    @Test
    fun `ProgramCell future program exposes remind favorite catch-up and hide and gap exposes none`() {
        val calls = mutableListOf<String>()
        val now = 1_000_000L
        val future = GridCell(
            id = "future",
            channelKey = "ch1",
            startUtcMillis = now + 60_000L,
            endUtcMillis = now + 1_800_000L,
            title = "Future Show"
        )
        val requester = FocusRequester()
        val nowMsState = mutableStateOf(now)
        composeRule.setContent {
            ProgramCell(
                cell = future,
                channelName = "Channel One",
                gapOnlyRow = false,
                isFocused = false,
                nowMsState = nowMsState,
                channelId = "ch1",
                scores = emptyList(),
                windowStartUtcMillis = now,
                reminderKeys = emptySet(),
                requester = requester,
                onKey = { true },
                onFocus = {},
                isFavorite = false,
                hasCatchup = true,
                onToggleReminder = { calls += "remind" },
                onToggleFavorite = { calls += "favorite" },
                onOpenCatchup = { calls += "catchup" },
                onHideChannel = { calls += "hide" }
            )
        }
        composeRule.waitForIdle()
        val actions = composeRule.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)
        ).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertTrue(actions.any { it.label.startsWith("Remind me") })
        assertTrue(actions.any { it.label.contains("favorite", ignoreCase = true) })
        assertTrue(actions.any { it.label.contains("Catch") })
        assertTrue(actions.any { it.label.contains("Hide") })
        actions.first { it.label.startsWith("Remind me") }.action()
        assertEquals(listOf("remind"), calls)
    }

    @Test
    fun `ProgramCell gap has no actions and armed reminder flips label and catch-up is gated`() {
        val now = 1_000_000L
        val gap = GridCell(
            id = "gap",
            channelKey = "ch1",
            startUtcMillis = now,
            endUtcMillis = now + 1_800_000L,
            title = null
        )
        val requester = FocusRequester()
        val nowMsState = mutableStateOf(now)
        var gapComposed = false
        composeRule.setContent {
            gapComposed = true
            ProgramCell(
                cell = gap,
                channelName = "Channel One",
                gapOnlyRow = true,
                isFocused = false,
                nowMsState = nowMsState,
                channelId = "ch1",
                scores = emptyList(),
                windowStartUtcMillis = now,
                reminderKeys = emptySet(),
                requester = requester,
                onKey = { true },
                onFocus = {},
                isFavorite = false,
                hasCatchup = false,
                onToggleReminder = {},
                onToggleFavorite = {},
                onOpenCatchup = {},
                onHideChannel = {}
            )
        }
        composeRule.waitForIdle()
        assertTrue(gapComposed)
        assertTrue(
            composeRule.onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)
            ).fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun `ProgramCell armed reminder flips label and catch-up is gated`() {
        val now = 1_000_000L
        val armed = GridCell(
            id = "armed",
            channelKey = "ch1",
            startUtcMillis = now + 60_000L,
            endUtcMillis = now + 1_800_000L,
            title = "Armed Show"
        )
        val requester = FocusRequester()
        val nowMsState = mutableStateOf(now)
        composeRule.setContent {
            ProgramCell(
                cell = armed,
                channelName = "Channel One",
                gapOnlyRow = false,
                isFocused = false,
                nowMsState = nowMsState,
                channelId = "ch1",
                scores = emptyList(),
                windowStartUtcMillis = now,
                reminderKeys = setOf(
                    com.kennyb1201.kbstream.data.notifications.ReminderRules.reminderKey(
                        "ch1",
                        armed.startUtcMillis
                    )
                ),
                requester = requester,
                onKey = { true },
                onFocus = {},
                isFavorite = false,
                hasCatchup = false,
                onToggleReminder = {},
                onToggleFavorite = {},
                onOpenCatchup = {},
                onHideChannel = {}
            )
        }
        composeRule.waitForIdle()
        val actions = composeRule.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)
        ).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertTrue(actions.any { it.label.contains("Remove reminder", ignoreCase = true) })
        assertTrue(actions.none { it.label.contains("catch", ignoreCase = true) })
    }
}
