package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C: Calendar/Upcoming layout, painted-order focus, return target, row geometry. */
class CalendarUpcomingBatchCContractTest {

    private val pane = normalized(source("ui/library/LibraryCalendarPane.kt"))
    private val home = normalized(source("ui/home/HomeScreen.kt"))
    private val browse = normalized(source("ui/browse/BrowseReturnFocus.kt"))
    private val library = normalized(source("ui/library/LibraryScreen.kt"))
    private val mobile = normalized(source("ui/mobile/LibraryScreenMobile.kt"))

    @Test
    fun `six-week months adapt to available height and phone landscape is a row`() {
        assertTrue(
            pane.contains("BoxWithConstraints") &&
                pane.contains("CALENDAR_CELL_MIN_HEIGHT") &&
                pane.contains("cellHeight = if (touchScroll) CALENDAR_CELL_HEIGHT else fit") &&
                pane.contains("compact = compact") &&
                pane.contains("calendarCells(state.month).chunked(7).size")
        )
        assertTrue(
            pane.contains("val configuration = LocalConfiguration.current") &&
                pane.contains("val phoneLandscape = touch && configuration.screenWidthDp > configuration.screenHeightDp") &&
                pane.contains("if (touch && !phoneLandscape) {") &&
                pane.contains("horizontalArrangement = Arrangement.spacedBy(if (touch) 12.dp else 22.dp)")
        )
    }

    @Test
    fun `painted-order focus chain and detail return target`() {
        assertTrue(
            pane.contains("val headerRequester = remember { FocusRequester() }") &&
                pane.contains("landFocusOn(headerRequester)") &&
                pane.contains("event.key == Key.DirectionDown && onDownToGrid != null") &&
                pane.contains("event.key == Key.DirectionRight && isLastColumn -> {") &&
                pane.contains("onEnterDayList() true") &&
                pane.contains("event.key == Key.DirectionLeft && isFirstColumn -> true") &&
                !pane.contains("onPrevMonth() true") &&
                !pane.contains("onNextMonth() true") &&
                pane.contains("onLeftPressed = if (!touch) onUpToGrid else null")
        )
        assertTrue(
            browse.contains("val calendarDay: String? = null") &&
                browse.contains("val calendarMonth: String? = null") &&
                browse.contains("val calendarEpisodeKey: String? = null") &&
                browse.contains("val calendarRowIndex: Int = 0") &&
                browse.contains("val calendarRowOffset: Int = 0") &&
                pane.contains("BrowseReturnFocus.record(") &&
                pane.contains("listState.scrollToItem(index)") &&
                pane.contains("onReturnHandled?.invoke(landed)") &&
                library.contains("returnTarget = returnTarget") &&
                library.contains("returnTarget = slot.returnTarget") &&
                mobile.contains("returnTarget = returnTarget") &&
                mobile.contains("onReturnHandled = { returnTarget = null }")
        )
    }

    @Test
    fun `row geometry and Upcoming focus return`() {
        assertTrue(
            pane.contains("CalendarBadge(stringResource(R.string.calendar_badge_premiere))") &&
                pane.contains("CalendarBadge(stringResource(R.string.calendar_badge_finale))") &&
                pane.contains("R.string.library_watched") &&
                pane.contains("R.string.poster_no_image") &&
                !pane.contains("text = \"No image\"") &&
                !pane.contains("modifier = Modifier.width(96.dp)")
        )
        assertTrue(
            home.contains("showFallbackText = false") &&
                home.contains("landOnSuccessorSignal: Int = 0") &&
                home.contains("landOnSuccessorIndex: Int = 0") &&
                home.contains("LaunchedEffect(landOnSuccessorSignal)") &&
                home.contains("upcomingLandOnSuccessorSignal++") &&
                home.contains("onFocused = onHeaderFocused") &&
                home.contains("SectionTitle( title, onHeight = onTitleHeight, onClick = onOpenCalendar ?: {}")
        )
        assertFalse(
            "Upcoming Hide must not land on the rail head only",
            home.contains("onBeforeHide = { // The card is about to leave the screen. Bump the rail's landing signal so it puts focus on its new head")
        )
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
