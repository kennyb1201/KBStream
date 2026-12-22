package com.kennyb1201.kbstream.ui.components

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.ComposeHostActivityRule
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.notifications.AirReminderStore
import com.kennyb1201.kbstream.ui.detail.MediaCardItem
import com.kennyb1201.kbstream.ui.detail.MediaTab
import com.kennyb1201.kbstream.ui.detail.mediaOverrideMenuActions
import com.kennyb1201.kbstream.ui.detail.seasonMenuActions
import com.kennyb1201.kbstream.ui.kb.kbFolderItemMenuSpec
import com.kennyb1201.kbstream.ui.library.CalendarEpisode
import com.kennyb1201.kbstream.ui.library.CalendarEpisodeRow
import com.kennyb1201.kbstream.ui.library.calendarReminderActions
import com.kennyb1201.kbstream.ui.library.toggleCalendarReminder
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Family assertions for the TalkBack gap-close families: phone season chip,
 * Detail TV season + media target, KBFolder TV folder card, and the Calendar
 * reminder row. These compose production elements where possible; where a
 * screen needs Hilt/navigation state they assert the production builder or
 * spec through its consumer seam instead of a stand-in.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = TalkBackRemainderFamiliesTest.NoopApplication::class, sdk = [35])
class TalkBackRemainderFamiliesTest {

    class NoopApplication : Application()

    @get:Rule(order = 0)
    val composeHostActivity = ComposeHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private class RecordingContext(base: Context) : ContextWrapper(base) {
        val started = mutableListOf<Intent>()

        override fun startActivity(intent: Intent) {
            started += intent
        }
    }

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun seasonLabels(
        seasonWatched: Boolean,
        seriesWatched: Boolean,
        simklUrl: String?
    ): List<String> = buildList {
        add(
            context.getString(
                if (seasonWatched) R.string.detail_mark_as_unwatched else R.string.detail_mark_as_watched
            )
        )
        add(
            context.getString(
                if (seriesWatched) {
                    R.string.detail_mark_entire_series_as_unwatched
                } else {
                    R.string.detail_mark_entire_series_as_watched
                }
            )
        )
        if (simklUrl != null) add(context.getString(R.string.detail_view_on_simkl))
    }

    @Test
    fun `phone season chip semantics mirror menu rows in every watched and Simkl state`() {
        val simklUrl = "https://simkl.com/tv/42/show"
        val launchContext = RecordingContext(context)
        for (seasonWatched in listOf(false, true)) {
            for (seriesWatched in listOf(false, true)) {
                for (simkl in listOf<String?>(null, simklUrl)) {
                    val menuEvents = mutableListOf<String>()
                    val semanticEvents = mutableListOf<String>()
                    launchContext.started.clear()
                    val menuRows = seasonMenuActions(
                        context = launchContext,
                        seasonName = "Season 2",
                        isSeasonWatched = seasonWatched,
                        wholeSeriesWatched = seriesWatched,
                        simklPageUrl = simkl,
                        onToggleSeason = { menuEvents += "season" },
                        onToggleSeries = { menuEvents += "series" },
                        onSimklOpened = { menuEvents += "simkl" }
                    )
                    val semantics = seasonMenuActions(
                        context = launchContext,
                        seasonName = "Season 2",
                        isSeasonWatched = seasonWatched,
                        wholeSeriesWatched = seriesWatched,
                        simklPageUrl = simkl,
                        onToggleSeason = { semanticEvents += "season" },
                        onToggleSeries = { semanticEvents += "series" },
                        onSimklOpened = { semanticEvents += "simkl" }
                    ).toMenuSemanticsActions()
                    val expected = seasonLabels(seasonWatched, seriesWatched, simkl)
                    assertEquals(expected, menuRows.map { it.label })
                    assertEquals(menuRows.map { it.label }, semantics.map { it.label })
                    assertEquals(simkl != null, semantics.size == 3)

                    menuRows.forEach { it.onClick() }
                    val menuIntents = launchContext.started.toList()
                    launchContext.started.clear()
                    semantics.forEach { it.onAction() }
                    val semanticsIntents = launchContext.started.toList()
                    assertEquals(menuEvents, semanticEvents)
                    assertEquals(
                        listOf("season", "series") + listOfNotNull("simkl".takeIf { simkl != null }),
                        menuEvents
                    )
                    assertEquals(menuIntents.map { it.dataString }, semanticsIntents.map { it.dataString })
                    if (simkl != null) {
                        assertEquals(listOf(simkl), menuIntents.map { it.dataString })
                    } else {
                        assertTrue(menuIntents.isEmpty())
                    }
                }
            }
        }
    }

    @Test
    fun `detail TV season semantics match menu rows and invoke the same handlers`() {
        val menuEvents = mutableListOf<String>()
        val semanticEvents = mutableListOf<String>()
        val menuRows = seasonMenuActions(
            context = context,
            seasonName = "Season 1",
            isSeasonWatched = false,
            wholeSeriesWatched = true,
            simklPageUrl = null,
            onToggleSeason = { menuEvents += "season" },
            onToggleSeries = { menuEvents += "series" },
            onSimklOpened = { menuEvents += "simkl" }
        )
        val semantics = seasonMenuActions(
            context = context,
            seasonName = "Season 1",
            isSeasonWatched = false,
            wholeSeriesWatched = true,
            simklPageUrl = null,
            onToggleSeason = { semanticEvents += "season" },
            onToggleSeries = { semanticEvents += "series" },
            onSimklOpened = { semanticEvents += "simkl" }
        ).toMenuSemanticsActions()
        assertEquals(
            listOf(
                context.getString(R.string.detail_mark_as_watched),
                context.getString(R.string.detail_mark_entire_series_as_unwatched)
            ),
            menuRows.map { it.label }
        )
        assertEquals(menuRows.map { it.label }, semantics.map { it.label })
        menuRows.forEach { it.onClick() }
        semantics.forEach { it.onAction() }
        assertEquals(listOf("season", "series"), menuEvents)
        assertEquals(menuEvents, semanticEvents)
    }

    @Test
    fun `detail TV media target actions equal menu rows and invoke their handler`() {
        var menuActions = emptyList<PosterContextAction>()
        var completed = 0
        composeRule.setContent {
            val localContext = LocalContext.current
            menuActions = mediaOverrideMenuActions(
                context = localContext,
                card = MediaCardItem(
                    id = "poster:42",
                    imageUrl = null,
                    badge = null,
                    title = "Poster artwork",
                    imagePath = null
                ),
                tab = MediaTab.POSTERS,
                menuType = ImageOverrides.TYPE_POSTER,
                hasOverride = false,
                overrideTmdbId = 4242,
                onDone = { completed += 1 }
            )
        }
        composeRule.waitForIdle()
        val semantics = menuActions.toMenuSemanticsActions()
        assertEquals(
            listOf(context.getString(R.string.detail_override_set_as_poster)),
            menuActions.map { it.label }
        )
        assertEquals(menuActions.map { it.label }, semantics.map { it.label })
        menuActions.single().onClick()
        assertEquals(1, completed)
        semantics.single().onAction()
        assertEquals(2, completed)
    }

    @Test
    fun `KBFolder TV folder card keeps its full mirror and flips state labels`() {
        val labels = posterMenuLabelBundle(context)
        val libraryTarget = LibraryAddTarget(
            mediaType = "movie",
            imdbId = "tt42",
            tmdbId = 42,
            title = "Folder Title",
            year = 2024,
            posterUrl = null
        )
        val hide = HideTarget(
            title = "Folder Title",
            mediaType = "movie",
            posterUrl = null,
            ids = listOf("tt42"),
            year = 2024
        )
        for (showAsGrid in listOf(false, true)) {
            for (watched in listOf(false, true)) {
                val events = mutableListOf<String>()
                val spec = kbFolderItemMenuSpec(showAsGrid = showAsGrid, watched = watched)
                val actions = posterCardMenuActions(
                    context = context,
                    labels = labels,
                    spec = spec,
                    host = PosterMenuHostState(),
                    feedback = KBFeedbackState(),
                    libraryTarget = libraryTarget,
                    hideTarget = hide,
                    onClick = { events += "details" },
                    onWatched = { events += "watched" },
                    onHide = { events += "hide" },
                    callers = mapOf("grid_toggle" to { events += "grid" })
                )
                val byLabel = actions.associateBy { it.label }
                val gridLabel = if (showAsGrid) "Show as Rails" else "Open in Grid"
                val watchedLabel = context.getString(
                    if (watched) R.string.detail_mark_as_unwatched else R.string.detail_mark_as_watched
                )
                assertNotNull("folder card exposes the grid/rails row", byLabel[gridLabel])
                assertNotNull("folder card exposes the watched toggle", byLabel[watchedLabel])
                assertNotNull(
                    "folder card keeps the shared details row",
                    byLabel[context.getString(R.string.action_go_to_details)]
                )
                assertNotNull(
                    "folder card keeps the shared hide row",
                    byLabel[context.getString(R.string.app_hide_everywhere)]
                )
                assertNotNull(
                    "folder card keeps the shared library row",
                    byLabel[context.getString(R.string.app_add_to_library)]
                )
                assertTrue(
                    "folder card must not be a Go-to-Details-only mirror: ${actions.map { it.label }}",
                    actions.size > 2
                )
                byLabel.getValue(gridLabel).onAction()
                byLabel.getValue(watchedLabel).onAction()
                assertTrue(events.contains("grid"))
                assertTrue(events.contains("watched"))
            }
        }
    }

    @Test
    fun `Calendar reminder row flips armed label and invoke toggles the store`() {
        val showId = "tmdb:777"
        val store = AirReminderStore(context)
        store.setFlagged(showId, false)
        val episode = CalendarEpisode(
            showId = showId,
            openId = "777",
            showTitle = "Calendar Show",
            poster = null,
            backdrop = null,
            season = 1,
            episode = 2,
            episodeTitle = "Episode Two",
            airDate = LocalDate.of(2026, 12, 22),
            isPremiere = false,
            isFinale = false
        )
        val feedback = KBFeedbackState()
        var changed: Boolean? = null
        val actions = calendarReminderActions(
            context = context,
            reminderShowId = showId,
            reminderArmed = false
        ) {
            toggleCalendarReminder(
                context = context,
                feedback = feedback,
                episode = episode,
                showId = showId
            ) { changed = it }
        }
        composeRule.setContent {
            CalendarEpisodeRow(
                episode = episode,
                watched = false,
                touch = false,
                onClick = {},
                onLongPress = {},
                requester = null,
                onUpPressed = null,
                semanticsActions = actions
            )
        }
        composeRule.waitForIdle()
        val exposed = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            .fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(
            listOf(context.getString(R.string.app_remind_me_when_it_airs)),
            exposed.map { it.label }
        )
        exposed.single().action()
        assertTrue(store.isFlagged(showId))
        assertEquals(true, changed)

        // Resource-backed: a German context gives the localized armed label,
        // and it differs from the English string regardless of the ambient locale.
        val german = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.GERMANY) }
        )
        val english = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.US) }
        )
        val armed = calendarReminderActions(german, showId, reminderArmed = true) {}
        val unarmed = calendarReminderActions(german, showId, reminderArmed = false) {}
        assertEquals(german.getString(R.string.app_reminder_on_2), armed.single().label)
        assertEquals(german.getString(R.string.app_remind_me_when_it_airs), unarmed.single().label)
        assertTrue(
            "the armed label must come from resources, not a hardcoded English string",
            armed.single().label != english.getString(R.string.app_reminder_on_2)
        )
        assertTrue(calendarReminderActions(context, null, reminderArmed = false) {}.isEmpty())
        store.setFlagged(showId, false)
    }
}
