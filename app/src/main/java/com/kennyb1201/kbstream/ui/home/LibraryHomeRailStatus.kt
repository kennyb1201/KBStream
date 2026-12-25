package com.kennyb1201.kbstream.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.reporting.PinnedRailTrace

/**
 * When Home warns about pinned lists that are drawing held rows.
 *
 * Held-first paint and every in-flight reload draw held rows on purpose (F3),
 * so only a SETTLED load may warn (Batch A1). Only a failed fresh read that
 * fell back to held rows counts (A2): an authoritative empty answer is still an
 * answer, and filter answers are the viewer's own settings. A fresh hold is a
 * brief outage; only rows older than 24h are stale enough to mention (A3).
 */
internal const val HELD_WARNING_MIN_AGE_MS = 24L * 60L * 60L * 1000L

/** Read-failure reasons: the only held rails that can warn. */
internal val HELD_WARNING_FAILURE_REASONS = setOf(PinnedRailTrace.REASON_NULL_ROWS)

/** Authoritative-empty answers: real answers, never refresh failures or warnings. */
internal val HELD_AUTHORITATIVE_EMPTY_REASONS = setOf(
    PinnedRailTrace.REASON_EMPTY,
    PinnedRailTrace.REASON_NO_IDS
)

internal fun isFailureHeldRail(rail: LibraryHomeRailUi): Boolean =
    rail.held && rail.reason in HELD_WARNING_FAILURE_REASONS

/** Failure-held rails whose saved rows are past the staleness threshold. */
internal fun staleFailureHeldRails(state: LibraryHomeRailsState): List<LibraryHomeRailUi> =
    if (!state.settled) {
        emptyList()
    } else {
        state.rails.filter { rail ->
            isFailureHeldRail(rail) && rail.heldAgeMs > HELD_WARNING_MIN_AGE_MS
        }
    }

/** The stale list names Home warns about, in rail (pin) order. */
internal fun heldWarningNames(state: LibraryHomeRailsState): List<String> =
    staleFailureHeldRails(state).map { it.pin.name }

/** Localized named warning, mirroring the unreadable line's one/many shape. */
@Composable
internal fun libraryRailHeldNoteLocalized(names: List<String>): String {
    if (names.isEmpty()) return ""
    val list = names.joinToString(", ")
    return if (names.size == 1) {
        stringResource(R.string.library_rail_held_note_one, list)
    } else {
        stringResource(R.string.library_rail_held_note_many, list)
    }
}
