package com.kennyb1201.kbstream.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.notifications.AirReminderRules
import com.kennyb1201.kbstream.data.notifications.AirReminderStore
import com.kennyb1201.kbstream.work.NewEpisodeWorker

/**
 * Batch S: card TalkBack actions are built from the same descriptor rows as
 * the long-press menu. Labels come from the caller's once-per-rail bundle;
 * derived rows dispatch by action id at invoke time, and add-to-list/rate
 * dispatch into the screen host through the same methods the menu uses.
 */
fun posterCardMenuActions(
    context: Context,
    labels: PosterMenuLabelBundle,
    spec: PosterMenuSpec,
    host: PosterMenuHostState,
    feedback: KBFeedbackState,
    libraryTarget: LibraryAddTarget?,
    hideTarget: HideTarget?,
    invokerKey: String? = null,
    onReturnFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
    onPlayManually: (() -> Unit)? = null,
    onPlayFromBeginning: (() -> Unit)? = null,
    onWatched: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
    onOpenInGrid: (() -> Unit)? = null,
    onAddToHome: (() -> Unit)? = null,
    callers: Map<String, () -> Unit> = emptyMap()
): List<KBCustomAction> {
    val reminderShowId = libraryTarget
        ?.takeIf { isSeriesType(it.mediaType) }
        ?.let { AirReminderRules.showIdFor(it.imdbId, it.tmdbId) }
    val derived = buildMap<PosterMenuActionId, () -> Unit> {
        put(PosterMenuActionId.GO_TO_DETAILS) { onClick() }
        put(PosterMenuActionId.PLAY_MANUALLY) { (onPlayManually ?: onClick)() }
        put(PosterMenuActionId.PLAY_FROM_BEGINNING) { (onPlayFromBeginning ?: onClick)() }
        put(PosterMenuActionId.OPEN_IN_GRID) { (onOpenInGrid ?: onClick)() }
        put(PosterMenuActionId.ADD_TO_HOME) { (onAddToHome ?: onClick)() }
        if (libraryTarget != null) {
            put(PosterMenuActionId.ADD_TO_LIBRARY) {
                val target = libraryTarget
                LibraryAdds.add(context, target) { added ->
                    feedback.show(
                        text = if (added) {
                            context.getString(R.string.poster_added_to_my_list, target.title)
                        } else {
                            context.getString(R.string.poster_couldnt_add_title, target.title)
                        },
                        isError = !added
                    )
                }
                host.noteStoreRevision()
            }
            put(PosterMenuActionId.IN_LIBRARY) {
                val target = libraryTarget
                LibraryAdds.add(context, target) { added ->
                    feedback.show(
                        text = if (added) {
                            context.getString(R.string.poster_added_to_my_list, target.title)
                        } else {
                            context.getString(R.string.poster_couldnt_add_title, target.title)
                        },
                        isError = !added
                    )
                }
                host.noteStoreRevision()
            }
            put(PosterMenuActionId.ADD_TO_LIST) {
                host.openListPicker(
                    target = libraryTarget,
                    invokerKey = invokerKey,
                    onReturnFocus = onReturnFocus
                )
            }
            if (reminderShowId != null) {
                val toggleReminder: () -> Unit = {
                    val nowOn = AirReminderStore(context).toggle(reminderShowId)
                    host.noteStoreRevision()
                    runCatching {
                        NewEpisodeWorker.syncScheduleForPrefs(
                            context,
                            runImmediate = nowOn
                        )
                    }
                }
                put(PosterMenuActionId.REMIND_ME, toggleReminder)
                put(PosterMenuActionId.REMINDER_ON, toggleReminder)
            }
        }
        if (hideTarget != null) {
            put(PosterMenuActionId.LIKE) {
                val result = TasteAdds.press(
                    context = context,
                    mediaType = hideTarget.mediaType,
                    title = hideTarget.title,
                    posterUrl = hideTarget.posterUrl,
                    year = hideTarget.year,
                    ids = hideTarget.ids,
                    signal = TasteSignals.LIKE
                )
                feedback.show(
                    text = if (result.stored) {
                        context.getString(R.string.poster_liked_title, hideTarget.title)
                    } else {
                        context.getString(R.string.settings_couldnt_save_your_rating)
                    },
                    isError = !result.stored
                )
                host.noteStoreRevision()
            }
            put(PosterMenuActionId.DISLIKE) {
                val result = TasteAdds.press(
                    context = context,
                    mediaType = hideTarget.mediaType,
                    title = hideTarget.title,
                    posterUrl = hideTarget.posterUrl,
                    year = hideTarget.year,
                    ids = hideTarget.ids,
                    signal = TasteSignals.DISLIKE
                )
                feedback.show(
                    text = if (result.stored) {
                        context.getString(R.string.poster_disliked_title, hideTarget.title)
                    } else {
                        context.getString(R.string.settings_couldnt_save_your_rating)
                    },
                    isError = !result.stored
                )
                host.noteStoreRevision()
            }
            put(PosterMenuActionId.RATE) {
                host.openRating(
                    target = hideTarget,
                    invokerKey = invokerKey,
                    onReturnFocus = onReturnFocus
                )
            }
            put(PosterMenuActionId.HIDE_EVERYWHERE) { (onHide ?: {})() }
        }
        if (onWatched != null) {
            put(PosterMenuActionId.MARK_WATCHED, onWatched)
            put(PosterMenuActionId.MARK_UNWATCHED, onWatched)
        }
    }
    return posterMenuRows(labels, spec).toKBCustomActions(
        PosterMenuHandlers(derived = derived, callers = callers)
    )
}

/**
 * Surface convenience: resolves the shared label bundle and screen host,
 * then builds the same descriptor rows the long-press menu uses.
 */
@Composable
fun rememberPosterCardMenuActions(
    libraryTarget: LibraryAddTarget?,
    hideTarget: HideTarget?,
    watched: Boolean = false,
    partiallyWatched: Boolean = false,
    hasReminder: Boolean = false,
    onClick: () -> Unit,
    onPlayManually: (() -> Unit)? = null,
    onWatched: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null
): List<KBCustomAction> {
    val host = LocalPosterMenuHost.current
    val labels = rememberPosterMenuLabelBundle()
    val feedback = rememberKBFeedback()
    val spec = PosterMenuSpec(
        hasLibrary = libraryTarget != null,
        hasHide = hideTarget != null,
        hasReminder = hasReminder && libraryTarget != null,
        hasTaste = hideTarget != null,
        hasGoToDetails = true,
        hasWatchedToggle = true,
        watched = when {
            partiallyWatched -> WatchedState.PARTLY
            watched -> WatchedState.FULLY
            else -> WatchedState.NONE
        }
    )
    return posterCardMenuActions(
        context = LocalContext.current,
        labels = labels,
        spec = spec,
        host = host,
        feedback = feedback,
        libraryTarget = libraryTarget,
        hideTarget = hideTarget,
        onClick = onClick,
        onPlayManually = onPlayManually,
        onWatched = onWatched,
        onHide = onHide
    )
}

/** Title-target overload for grid/rail cards that only carry title metadata. */
@Composable
fun rememberPosterCardMenuActions(
    title: String,
    tmdbId: Int?,
    mediaType: String,
    year: Int?,
    posterUrl: String?,
    imdbId: String? = null,
    watched: Boolean = false,
    partiallyWatched: Boolean = false,
    onClick: () -> Unit,
    onPlayManually: (() -> Unit)? = null,
    callerRows: List<PosterMenuCallerRow> = emptyList(),
    callers: Map<String, () -> Unit> = emptyMap()
): List<KBCustomAction> {
    val host = LocalPosterMenuHost.current
    val labels = rememberPosterMenuLabelBundle()
    val feedback = rememberKBFeedback()
    val libraryTarget = LibraryAddTarget(
        mediaType = mediaType,
        imdbId = imdbId,
        tmdbId = tmdbId,
        title = title,
        year = year,
        posterUrl = posterUrl
    )
    val hide = hideTarget(
        title,
        mediaType,
        posterUrl,
        listOf(imdbId, tmdbId?.toString()),
        year = year
    )
    val spec = PosterMenuSpec(
        hasLibrary = true,
        hasHide = hide != null,
        hasReminder = mediaType == "series",
        hasTaste = hide != null,
        hasGoToDetails = true,
        hasWatchedToggle = true,
        watched = when {
            partiallyWatched -> WatchedState.PARTLY
            watched -> WatchedState.FULLY
            else -> WatchedState.NONE
        },
        callerRows = callerRows
    )
    return posterCardMenuActions(
        context = LocalContext.current,
        labels = labels,
        spec = spec,
        host = host,
        feedback = feedback,
        libraryTarget = libraryTarget,
        hideTarget = hide,
        callers = callers,
        onClick = onClick,
        onPlayManually = onPlayManually
    )
}
