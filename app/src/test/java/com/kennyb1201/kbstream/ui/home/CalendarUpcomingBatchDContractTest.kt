package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.ui.library.calendarWeekStart
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D: Calendar/Upcoming strings, air-date enum, snapshot keys and locale headings. */
class CalendarUpcomingBatchDContractTest {

    private val today = LocalDate.of(2026, 12, 25)

    @Test
    fun `air-date labels are classified as enum kinds`() {
        assertEquals(AirDateLabelKind.TBA, airDateLabel(null, today).kind)
        assertEquals(AirDateLabelKind.TBA, airDateLabel("garbage", today).kind)
        assertEquals(AirDateLabelKind.TODAY, airDateLabel(today.toString(), today).kind)
        assertEquals(AirDateLabelKind.TOMORROW, airDateLabel(today.plusDays(1).toString(), today).kind)
        val inDays = airDateLabel(today.plusDays(4).toString(), today)
        assertEquals(AirDateLabelKind.IN_DAYS, inDays.kind)
        assertEquals(4, inDays.days)
        assertEquals(AirDateLabelKind.DATE, airDateLabel(today.plusDays(20).toString(), today).kind)
        assertTrue(isRelativeAirDate(AirDateLabelKind.TODAY))
        assertFalse(isRelativeAirDate(AirDateLabelKind.DATE))
        assertEquals("Today", formatAirDateLabel(airDateLabel(today.toString(), today)))
        assertEquals(
            "In 4 days",
            formatAirDateLabel(airDateLabel(today.plusDays(4).toString(), today))
        )
    }

    @Test
    fun `new copy keys exist in all four shipped locales`() {
        val keys = listOf(
            "air_date_tba",
            "air_date_today",
            "air_date_tomorrow",
            "air_date_airs",
            "calendar_loading_month",
            "calendar_nothing_scheduled",
            "calendar_badge_premiere",
            "calendar_badge_finale"
        )
        listOf("values", "values-es", "values-de", "values-ja").forEach { dir ->
            val xml = source("res/$dir/strings.xml")
            keys.forEach { key ->
                assertTrue("$dir missing $key", xml.contains("name=\"$key\""))
            }
            assertTrue("$dir missing plural", xml.contains("name=\"air_date_in_days\""))
        }
    }

    @Test
    fun `no display string decides logic and snapshots key on enum plus date`() {
        val pane = normalized(source("java/com/kennyb1201/kbstream/ui/library/LibraryCalendarPane.kt"))
        val home = normalized(source("java/com/kennyb1201/kbstream/ui/home/HomeScreen.kt"))
        val mobile = normalized(source("java/com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt"))
        val rules = normalized(source("java/com/kennyb1201/kbstream/ui/home/AirDateRules.kt"))
        val store = normalized(source("java/com/kennyb1201/kbstream/ui/home/CwCardSnapshotStore.kt"))
        val local = normalized(source("java/com/kennyb1201/kbstream/ui/home/LocalNextUpSnapshot.kt"))
        val repair = normalized(source("java/com/kennyb1201/kbstream/ui/home/UpcomingRepairKey.kt"))
        val filterMemo = normalized(source("java/com/kennyb1201/kbstream/ui/home/CwFilterMemo.kt"))

        assertFalse(pane.contains("CalendarNotice(\"Loading this month…\""))
        assertFalse(pane.contains("CalendarNotice(\"Nothing scheduled this month.\""))
        assertFalse(pane.contains("CalendarBadge(\"PREMIERE\")"))
        assertFalse(pane.contains("CalendarBadge(\"FINALE\")"))
        assertTrue(
            pane.contains("R.string.calendar_loading_month") &&
                pane.contains("R.string.calendar_nothing_scheduled") &&
                pane.contains("R.string.calendar_badge_premiere") &&
                pane.contains("R.string.calendar_badge_finale")
        )
        assertTrue(home.contains("R.string.air_date_airs") && home.contains("AirDateLabelKind.TODAY"))
        assertFalse(home.contains("airDateLabel != \"Today\""))
        assertFalse(mobile.contains("airDateLabel != \"Today\""))
        assertTrue(mobile.contains("AirDateLabelKind.TODAY"))
        assertFalse(home.contains("continueWatchingItem.airDateLabel != fullDate"))
        assertTrue(rules.contains("enum class AirDateLabelKind"))
        assertTrue(rules.contains("R.string.air_date_today") && rules.contains("R.plurals.air_date_in_days"))
        assertTrue(
            store.contains("airDateLabelKind") &&
                store.contains("airDateIso") &&
                local.contains("card.airDateKind?.name.orEmpty()") &&
                local.contains("card.airDateIso.orEmpty()") &&
                repair.contains("item.airDateKind?.name.orEmpty()") &&
                repair.contains("item.airDateIso.orEmpty()") &&
                filterMemo.contains("card.airDateKind?.name.orEmpty()")
        )
    }

    @Test
    fun `headings follow App Language and week start is locale-driven with English staying Monday`() {
        val rules = normalized(source("java/com/kennyb1201/kbstream/ui/library/LibraryCalendarRules.kt"))
        assertTrue(rules.contains("AppLanguage.currentDisplayLocale()"))
        assertTrue(rules.contains("WeekFields.of(regionLocale).firstDayOfWeek"))
        assertFalse(rules.contains("DateTimeFormatter.ofPattern(\"MMMM yyyy\", Locale.getDefault())"))
        assertEquals(DayOfWeek.MONDAY, calendarWeekStart(Locale.US))
        assertEquals(DayOfWeek.MONDAY, calendarWeekStart(Locale.GERMANY))
        assertEquals(DayOfWeek.MONDAY, calendarWeekStart(Locale.forLanguageTag("es")))
        assertEquals(DayOfWeek.MONDAY, calendarWeekStart(Locale.forLanguageTag("de")))
        assertEquals(DayOfWeek.SUNDAY, calendarWeekStart(Locale.forLanguageTag("ja")))
        assertEquals(DayOfWeek.SUNDAY, calendarWeekStart(Locale.JAPAN))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/$relative")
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
