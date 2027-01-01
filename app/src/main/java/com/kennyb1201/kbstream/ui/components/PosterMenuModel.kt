package com.kennyb1201.kbstream.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import com.kennyb1201.kbstream.R

/** Stable identity for every menu row. Ordering uses this id, never label text. */
enum class PosterMenuActionId(val sectionRank: Int) {
    MARK_WATCHED(0),
    MARK_UNWATCHED(0),
    GO_TO_DETAILS(1),
    OPEN_IN_GRID(1),
    ADD_TO_HOME(1),
    PLAY_MANUALLY(2),
    PLAY_FROM_BEGINNING(2),
    ADD_TO_LIBRARY(3),
    IN_LIBRARY(3),
    ADD_TO_LIST(3),
    REMOVE_FROM_LIBRARY(3),
    LIKE(4),
    DISLIKE(4),
    RATE(4),
    REMIND_ME(5),
    REMINDER_ON(5),
    HIDE_EVERYWHERE(7),
    CALLER(6),
    LIBRARY_REMOVE(7),
    OPEN_ON_SIMKL(6)
}

enum class WatchedState { NONE, PARTLY, FULLY }

/** Descriptor row: labels and state only, no lambdas. */
data class PosterMenuRowDescriptor(
    val id: PosterMenuActionId,
    val handlerKey: String,
    val label: String,
    val description: String? = null,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val submenu: Boolean = false
)

data class PosterMenuCallerRow(
    val id: PosterMenuActionId = PosterMenuActionId.CALLER,
    val handlerKey: String,
    val label: String,
    val description: String? = null,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val submenu: Boolean = false
)

/** What a surface knows about one card; state comes from values already painted. */
data class PosterMenuSpec(
    val hasLibrary: Boolean = false,
    val hasHide: Boolean = false,
    val hasReminder: Boolean = false,
    val hasTaste: Boolean = false,
    val hasGoToDetails: Boolean = false,
    val hasPlayManually: Boolean = false,
    val hasPlayFromBeginning: Boolean = false,
    val hasWatchedToggle: Boolean = false,
    val watched: WatchedState = WatchedState.NONE,
    val librarySaved: Boolean = false,
    val reminderOn: Boolean = false,
    val tasteSignal: String? = null,
    val rating: Int? = null,
    val callerRows: List<PosterMenuCallerRow> = emptyList(),
    val preserveOrder: Boolean = false,
    val mediaType: String? = null
)

class PosterMenuHandlers(
    private val derived: Map<PosterMenuActionId, () -> Unit> = emptyMap(),
    private val callers: Map<String, () -> Unit> = emptyMap()
) {
    fun dispatch(row: PosterMenuRowDescriptor): Boolean {
        if (!row.enabled) return false
        // Batch C1: no silent fallback from one action id to another. An
        // action with no real handler reports failure instead of running a
        // different action and claiming success.
        val handler = derived[row.id] ?: callers[row.handlerKey] ?: return false
        handler()
        return true
    }
}

data class PosterMenuLabelBundle(
    val goToDetails: String,
    val playManually: String,
    val playFromBeginning: String,
    val addToLibrary: String,
    val inLibrary: String,
    val addToList: String,
    val like: String,
    val dislike: String,
    val rate: String,
    val remindMe: String,
    val reminderOn: String,
    val hideEverywhere: String,
    val markWatched: String,
    val markUnwatched: String,
    val unavailableSuffix: String,
    val markSeriesWatched: String = markWatched,
    val markSeriesUnwatched: String = markUnwatched,
    val moreActions: String = "More actions"
)

/** English host fallback used outside the app shell; no getString per card. */
internal val DefaultPosterMenuLabels = PosterMenuLabelBundle(
    goToDetails = "Go to details",
    playManually = "Play manually",
    playFromBeginning = "Play from beginning",
    addToLibrary = "Add to library",
    inLibrary = "In library",
    addToList = "Add to list",
    like = "Like this title",
    dislike = "Dislike this title",
    rate = "Rate this title",
    remindMe = "Remind me when it airs",
    reminderOn = "Reminder on",
    hideEverywhere = "Hide everywhere",
    markWatched = "Mark as Watched",
    markUnwatched = "Mark as Unwatched",
    unavailableSuffix = "unavailable",
    markSeriesWatched = "Mark Entire Series as Watched",
    markSeriesUnwatched = "Mark Entire Series as Unwatched",
    moreActions = "More actions"
)

@Composable
fun rememberPosterMenuLabelBundle(): PosterMenuLabelBundle {
    // B4: one remembered bundle instead of 17 stringResource reads on every
    // card recomposition. Keyed on resources/configuration so a locale or
    // density change rebuilds it.
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    return remember(resources, configuration) {
        PosterMenuLabelBundle(
            goToDetails = resources.getString(R.string.action_go_to_details),
            playManually = resources.getString(R.string.detail_play_manually),
            playFromBeginning = resources.getString(R.string.detail_play_from_beginning),
            addToLibrary = resources.getString(R.string.app_add_to_library),
            inLibrary = resources.getString(R.string.app_in_library),
            addToList = resources.getString(R.string.app_add_to_list),
            like = resources.getString(R.string.detail_like_this_title),
            dislike = resources.getString(R.string.detail_dislike_this_title),
            rate = resources.getString(R.string.app_rate_this_title),
            remindMe = resources.getString(R.string.app_remind_me_when_it_airs),
            reminderOn = resources.getString(R.string.app_reminder_on),
            hideEverywhere = resources.getString(R.string.app_hide_everywhere),
            markWatched = resources.getString(R.string.detail_mark_as_watched),
            markUnwatched = resources.getString(R.string.detail_mark_as_unwatched),
            unavailableSuffix = resources.getString(R.string.menu_action_unavailable_suffix),
            markSeriesWatched = resources.getString(R.string.detail_mark_entire_series_as_watched),
            markSeriesUnwatched = resources.getString(R.string.detail_mark_entire_series_as_unwatched),
            moreActions = resources.getString(R.string.menu_more_actions)
        )
    }
}

fun posterMenuLabelBundle(context: Context): PosterMenuLabelBundle = PosterMenuLabelBundle(
    goToDetails = context.getString(R.string.action_go_to_details),
    playManually = context.getString(R.string.detail_play_manually),
    playFromBeginning = context.getString(R.string.detail_play_from_beginning),
    addToLibrary = context.getString(R.string.app_add_to_library),
    inLibrary = context.getString(R.string.app_in_library),
    addToList = context.getString(R.string.app_add_to_list),
    like = context.getString(R.string.detail_like_this_title),
    dislike = context.getString(R.string.detail_dislike_this_title),
    rate = context.getString(R.string.app_rate_this_title),
    remindMe = context.getString(R.string.app_remind_me_when_it_airs),
    reminderOn = context.getString(R.string.app_reminder_on),
    hideEverywhere = context.getString(R.string.app_hide_everywhere),
    markWatched = context.getString(R.string.detail_mark_as_watched),
    markUnwatched = context.getString(R.string.detail_mark_as_unwatched),
    unavailableSuffix = context.getString(R.string.menu_action_unavailable_suffix),
    markSeriesWatched = context.getString(R.string.detail_mark_entire_series_as_watched),
    markSeriesUnwatched = context.getString(R.string.detail_mark_entire_series_as_unwatched),
    moreActions = context.getString(R.string.menu_more_actions)
)

/** Pure builder: callers, menus and card semantics all get the same descriptors. */
fun posterMenuRows(
    labels: PosterMenuLabelBundle,
    spec: PosterMenuSpec
): List<PosterMenuRowDescriptor> {
    val rows = buildList {
        if (spec.hasLibrary) {
            add(
                PosterMenuRowDescriptor(
                    id = if (spec.librarySaved) {
                        PosterMenuActionId.IN_LIBRARY
                    } else {
                        PosterMenuActionId.ADD_TO_LIBRARY
                    },
                    handlerKey = "library",
                    label = if (spec.librarySaved) labels.inLibrary else labels.addToLibrary,
                    selected = spec.librarySaved
                )
            )
            add(
                PosterMenuRowDescriptor(
                    id = PosterMenuActionId.ADD_TO_LIST,
                    handlerKey = "add_to_list",
                    label = labels.addToList,
                    submenu = true
                )
            )
        }
        if (spec.hasTaste) {
            add(
                PosterMenuRowDescriptor(
                    id = PosterMenuActionId.LIKE,
                    handlerKey = "like",
                    label = labels.like,
                    selected = spec.tasteSignal == "like"
                )
            )
            add(
                PosterMenuRowDescriptor(
                    id = PosterMenuActionId.DISLIKE,
                    handlerKey = "dislike",
                    label = labels.dislike,
                    selected = spec.tasteSignal == "dislike"
                )
            )
            add(
                PosterMenuRowDescriptor(
                    id = PosterMenuActionId.RATE,
                    handlerKey = "rate",
                    label = labels.rate,
                    submenu = true
                )
            )
        }
        if (spec.hasReminder) {
            add(
                PosterMenuRowDescriptor(
                    id = if (spec.reminderOn) {
                        PosterMenuActionId.REMINDER_ON
                    } else {
                        PosterMenuActionId.REMIND_ME
                    },
                    handlerKey = "reminder",
                    label = if (spec.reminderOn) labels.reminderOn else labels.remindMe,
                    selected = spec.reminderOn
                )
            )
        }
        if (spec.hasWatchedToggle) {
            val series = isSeriesType(spec.mediaType)
            if (spec.watched == WatchedState.NONE || spec.watched == WatchedState.PARTLY) {
                add(
                    PosterMenuRowDescriptor(
                        id = PosterMenuActionId.MARK_WATCHED,
                        handlerKey = "watched",
                        label = if (series) labels.markSeriesWatched else labels.markWatched
                    )
                )
            }
            if (spec.watched == WatchedState.PARTLY || spec.watched == WatchedState.FULLY) {
                add(
                    PosterMenuRowDescriptor(
                        id = PosterMenuActionId.MARK_UNWATCHED,
                        handlerKey = "watched",
                        label = if (series) labels.markSeriesUnwatched else labels.markUnwatched
                    )
                )
            }
        }
        if (spec.hasGoToDetails) {
            add(
                PosterMenuRowDescriptor(
                    id = PosterMenuActionId.GO_TO_DETAILS,
                    handlerKey = "details",
                    label = labels.goToDetails
                )
            )
        }
        if (spec.hasPlayManually) {
            add(
                PosterMenuRowDescriptor(
                    id = PosterMenuActionId.PLAY_MANUALLY,
                    handlerKey = "play_manually",
                    label = labels.playManually
                )
            )
        }
        if (spec.hasPlayFromBeginning) {
            add(
                PosterMenuRowDescriptor(
                    id = PosterMenuActionId.PLAY_FROM_BEGINNING,
                    handlerKey = "play_from_beginning",
                    label = labels.playFromBeginning
                )
            )
        }
        spec.callerRows.forEach { row ->
            add(
                PosterMenuRowDescriptor(
                    id = row.id,
                    handlerKey = row.handlerKey,
                    label = row.label,
                    description = row.description,
                    destructive = row.destructive,
                    enabled = row.enabled,
                    selected = row.selected,
                    submenu = row.submenu
                )
            )
        }
        if (spec.hasHide) {
            add(
                PosterMenuRowDescriptor(
                    id = PosterMenuActionId.HIDE_EVERYWHERE,
                    handlerKey = "hide",
                    label = labels.hideEverywhere,
                    destructive = true
                )
            )
        }
    }
    return if (spec.preserveOrder) rows else rows.sortedBy { it.id.sectionRank }
}

fun posterMenuRows(context: Context, spec: PosterMenuSpec): List<PosterMenuRowDescriptor> =
    posterMenuRows(posterMenuLabelBundle(context), spec)

fun List<PosterMenuRowDescriptor>.toKBCustomActions(
    handlers: PosterMenuHandlers
): List<KBCustomAction> = map { row ->
    KBCustomAction(
        label = row.label,
        enabled = row.enabled,
        destructive = row.destructive,
        onAction = { handlers.dispatch(row) }
    )
}
