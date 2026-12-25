package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E: TalkBack semantics, markers/finale inheritance, reminder armed state. */
class CalendarUpcomingBatchEContractTest {

    private val pane = normalized(source("ui/library/LibraryCalendarPane.kt"))
    private val home = normalized(source("ui/home/HomeScreen.kt"))
    private val mobile = normalized(source("ui/mobile/HomeScreenMobile.kt"))
    private val vm = normalized(source("ui/home/HomeViewModel.kt"))
    private val upNext = normalized(source("ui/home/HomeUpNext.kt"))
    private val menu = normalized(source("ui/components/PosterContextMenu.kt"))

    @Test
    fun `day cells speak month day year selected today and count as one stop`() {
        assertTrue(
            pane.contains("calendarDaySpokenDate(day)") &&
                pane.contains("stringResource(R.string.calendar_day_selected)") &&
                pane.contains("stringResource(R.string.air_date_today)") &&
                pane.contains("pluralStringResource( R.plurals.library_episode_count, episodeCount,") &&
                pane.contains("Modifier.semantics(mergeDescendants = true)") &&
                pane.contains("this.selected = selected") &&
                pane.contains("heading()") &&
                pane.contains("liveRegion = LiveRegionMode.Polite") &&
                pane.contains("clearAndSetSemantics") &&
                pane.contains("private fun CalendarWeekdayRow(")
        )
        assertTrue(
            "TV chips carry selected state",
            pane.contains("CalendarChip(") && pane.contains(".semantics { this.selected = selected }")
        )
    }

    @Test
    fun `calendar rows announce spoiler-safe facts and paint reminder armed state`() {
        assertTrue(
            pane.contains("val rowDescription = listOfNotNull(") &&
                pane.contains("episode.showTitle") &&
                pane.contains("episode.episodeTitle") &&
                pane.contains("hideEpisodeTitle") &&
                pane.contains("premiereText") &&
                pane.contains("finaleText") &&
                pane.contains("watchedText") &&
                pane.contains("reminderText") &&
                pane.contains("contentDescription = rowDescription") &&
                pane.contains("stateDescription = reminderText") &&
                pane.contains("reminderArmed = reminderArmed") &&
                pane.contains("WatchedCheckBadge(") &&
                pane.contains("R.string.app_reminder_on_2")
        )
        assertTrue(
            "the context menu row announces its selected/armed state",
            menu.contains("this.selected = selected")
        )
    }

    @Test
    fun `markers and finale flags are wired on Upcoming from progress`() {
        assertTrue(
            upNext.contains("val isWatched: Boolean = false") &&
                upNext.contains("val isPartiallyWatched: Boolean = false") &&
                upNext.contains("val isFinale: Boolean = false")
        )
        assertTrue(
            vm.contains("val watchedCount = item.episodesWatched ?: 0") &&
                vm.contains("val fullyWatched = totalCount != null && totalCount > 0 && watchedCount >= totalCount") &&
                vm.contains("val episodeWatched = item.isWatched || fullyWatched") &&
                vm.contains("val episodePartiallyWatched = !episodeWatched &&") &&
                vm.contains("isWatched = episodeWatched,") &&
                vm.contains("isPartiallyWatched = episodePartiallyWatched,") &&
                vm.contains("isFinale = item.isFinale || item.isSeasonFinale || item.isSeriesFinale")
        )
        assertTrue(
            home.contains("isWatched = upcoming.isWatched,") &&
                home.contains("isPartiallyWatched = upcoming.isPartiallyWatched && !upcoming.isWatched,") &&
                home.contains("if (upcoming.isFinale)") &&
                home.contains("R.string.calendar_badge_finale") &&
                mobile.contains("isWatched = episode.isWatched,") &&
                mobile.contains("if (episode.isFinale)")
        )
        assertFalse(home.substringAfter("private fun UpcomingEpisodeCard(").substringBefore("private fun HomeHeroHost(").contains("isWatched = false"))
        assertFalse(mobile.substringAfter("private fun UpcomingCard(").substringBefore("private fun rememberHidesEpisodeTitle(").contains("isWatched = false"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source not found: $relative")
    }

    private fun normalized(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("//[^\\n]*"), " ")
            .replace(Regex("\\s+"), " ")
}
