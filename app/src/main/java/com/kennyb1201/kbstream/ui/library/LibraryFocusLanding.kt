package com.kennyb1201.kbstream.ui.library

import com.kennyb1201.kbstream.data.reporting.LibraryFocusTrace
import com.kennyb1201.kbstream.data.reporting.libraryFocusLine
import java.time.LocalDate

/**
 * The focus target currently observed on the Library's strip and panes.
 *
 * Written by the focusable surfaces' own `onFocusChanged`, never inferred from
 * a `requestFocus()` answer: a node can accept and be disposed a frame later.
 * The landing verdict and the `library-focus:` trace both read this.
 */
internal class LibraryFocusObservation {
    var focusedCardKey: String? = null
    var focusedRailKey: String? = null
    var focusedRailIndex: Int? = null
    var focusedCalendarDay: LocalDate? = null
    var focusedSort: LibrarySort? = null

    fun onCardFocus(key: String, focused: Boolean) {
        if (focused) {
            focusedCardKey = key
        } else if (focusedCardKey == key) {
            focusedCardKey = null
        }
    }

    fun onRailFocus(key: String, index: Int, focused: Boolean) {
        if (focused) {
            focusedRailKey = key
            focusedRailIndex = index
        } else if (focusedRailKey == key) {
            focusedRailKey = null
            focusedRailIndex = null
        }
    }

    fun onCalendarDayFocus(day: LocalDate, focused: Boolean) {
        if (focused) {
            focusedCalendarDay = day
        } else if (focusedCalendarDay == day) {
            focusedCalendarDay = null
        }
    }

    fun onSortFocus(sort: LibrarySort, focused: Boolean) {
        if (focused) {
            focusedSort = sort
        } else if (focusedSort == sort) {
            focusedSort = null
        }
    }
}

/** Files one settled outcome in the bounded Library focus trace. */
internal fun traceLibraryFocus(
    event: String,
    filter: LibraryFilter,
    sort: LibrarySort,
    items: Int,
    target: String,
    index: Int?,
    attempts: Int,
    via: String,
    observed: String,
    result: String,
    reason: String? = null
) {
    LibraryFocusTrace.record(
        libraryFocusLine(
            event = event,
            filter = filter.name,
            sort = sort.name,
            items = items,
            target = target,
            index = index,
            attempts = attempts,
            via = via,
            observed = observed,
            result = result,
            reason = reason
        )
    )
}
