package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFocusTraceTest {

    @Test
    fun `line carries every mandatory field and no title`() {
        val line = libraryFocusLine(
            event = "sort-down",
            filter = "ALL",
            sort = "ADDED",
            items = 123,
            target = "movie::tt1",
            index = 0,
            attempts = 3,
            via = "explicit",
            observed = "movie::tt1",
            result = "landed"
        )
        assertTrue(
            line.startsWith(
                "library-focus: event=sort-down filter=ALL sort=ADDED items=123 " +
                    "target=movie::tt1 index=0 attempts=3 via=explicit " +
                    "observed=movie::tt1 result=landed"
            )
        )
        assertFalse("a landed outcome carries no reason", line.contains("reason="))
    }

    @Test
    fun `stay and failure lines name the reason`() {
        val stay = libraryFocusLine(
            event = "sort-down",
            filter = "MY_LIST",
            sort = "TITLE",
            items = 0,
            target = "none",
            index = null,
            attempts = 0,
            via = "stay",
            observed = "sort",
            result = "stay",
            reason = "type-emptied"
        )
        assertTrue(stay.contains("index=none"))
        assertTrue(stay.contains("result=stay reason=type-emptied"))
        val failed = libraryFocusLine(
            event = "rail-right",
            filter = "LISTS",
            sort = "DATE",
            items = 4,
            target = "movie::tt4",
            index = 2,
            attempts = 12,
            via = "geometry",
            observed = "sort",
            result = "failed",
            reason = "geometry-missed"
        )
        assertTrue(failed.contains("via=geometry"))
        assertTrue(failed.contains("result=failed reason=geometry-missed"))
    }

    @Test
    fun `trace keeps only the last eight outcomes`() {
        LibraryFocusTrace.reset()
        repeat(LibraryFocusTrace.MAX_LINES + 3) { index ->
            LibraryFocusTrace.record(
                libraryFocusLine(
                    event = "sort-down",
                    filter = "ALL",
                    sort = "ADDED",
                    items = index,
                    target = "tar$index",
                    index = 0,
                    attempts = 2,
                    via = "explicit",
                    observed = "tar$index",
                    result = "landed"
                )
            )
        }
        val lines = LibraryFocusTrace.lines()
        assertEquals(LibraryFocusTrace.MAX_LINES, lines.size)
        assertTrue(lines.first().contains("items=3 "))
        assertTrue(lines.last().contains("items=10 "))
        LibraryFocusTrace.reset()
    }
}
