package com.kennyb1201.kbstream.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.HiddenTitles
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
    onMarkWatched: (() -> Unit)? = null,
    onMarkUnwatched: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
    onBeforeHide: (() -> Unit)? = null,
    onAfterHide: (() -> Unit)? = null,
    onOpenInGrid: (() -> Unit)? = null,
    onAddToHome: (() -> Unit)? = null,
    callers: Map<String, () -> Unit> = emptyMap()
): List<KBCustomAction> {
    val reminderShowId = libraryTarget
        ?.takeIf { isSeriesType(it.mediaType) }
        ?.let { AirReminderRules.showIdFor(it.imdbId, it.tmdbId) }
    val markWatched = onMarkWatched ?: onWatched
    val markUnwatched = onMarkUnwatched ?: onWatched
    val derived = buildMap<PosterMenuActionId, () -> Unit> {
        put(PosterMenuActionId.GO_TO_DETAILS) { onClick() }
        // Batch C1: each action runs its own real handler; never borrowed.
        onPlayManually?.let { put(PosterMenuActionId.PLAY_MANUALLY) { it() } }
        onPlayFromBeginning?.let { put(PosterMenuActionId.PLAY_FROM_BEGINNING) { it() } }
        onOpenInGrid?.let { put(PosterMenuActionId.OPEN_IN_GRID) { it() } }
        onAddToHome?.let { put(PosterMenuActionId.ADD_TO_HOME) { it() } }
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
                    feedback.show(
                        text = context.getString(
                            if (nowOn) R.string.poster_reminder_on else R.string.poster_reminder_off,
                            libraryTarget?.title.orEmpty()
                        )
                    )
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
            put(PosterMenuActionId.HIDE_EVERYWHERE) {
                onBeforeHide?.invoke()
                if (onHide != null) {
                    onHide()
                } else {
                    val target = hideTarget
                    val hiddenKeys = HiddenTitles.keysFor(target.mediaType, target.ids)
                    val stored = HiddenTitles.hide(
                        context = context,
                        title = target.title,
                        mediaType = target.mediaType,
                        posterUrl = target.posterUrl,
                        ids = target.ids,
                        year = target.year
                    )
                    feedback.show(
                        text = if (stored) {
                            context.getString(R.string.poster_hidden_title, target.title)
                        } else {
                            context.getString(R.string.poster_couldnt_hide_title, target.title)
                        },
                        actionLabel = if (stored) context.getString(R.string.app_undo) else null,
                        onAction = { HiddenTitles.unhide(context, hiddenKeys) },
                        isError = !stored
                    )
                    host.noteStoreRevision()
                }
                onAfterHide?.invoke()
            }
        }
        if (markWatched != null) {
            put(PosterMenuActionId.MARK_WATCHED) { markWatched() }
        }
        if (markUnwatched != null) {
            put(PosterMenuActionId.MARK_UNWATCHED) { markUnwatched() }
        }
    }
    // Batch C1: never advertise a row whose handler is absent. The caller's
    // spec describes intent; this is the surface where it becomes actions.
    val truthfulSpec = spec.copy(
        hasLibrary = spec.hasLibrary && libraryTarget != null,
        hasHide = spec.hasHide && hideTarget != null,
        hasReminder = spec.hasReminder && libraryTarget != null && reminderShowId != null,
        hasTaste = spec.hasTaste && hideTarget != null,
        hasPlayManually = spec.hasPlayManually && onPlayManually != null,
        hasPlayFromBeginning = spec.hasPlayFromBeginning && onPlayFromBeginning != null,
        hasWatchedToggle = spec.hasWatchedToggle && (markWatched != null || markUnwatched != null),
        callerRows = spec.callerRows.filter { it.handlerKey in callers }
    )
    return posterMenuRows(labels, truthfulSpec).toKBCustomActions(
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
    onPlayFromBeginning: (() -> Unit)? = null,
    onWatched: (() -> Unit)? = null,
    onMarkWatched: (() -> Unit)? = null,
    onMarkUnwatched: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
    onBeforeHide: (() -> Unit)? = null,
    onAfterHide: (() -> Unit)? = null
): List<KBCustomAction> {
    val host = LocalPosterMenuHost.current
    // Round 2 C1: the bundle is hoisted once by PosterTileHost, not rebuilt
    // (17 getString calls) per card.
    val labels = LocalPosterMenuLabels.current
    val feedback = rememberKBFeedback()
    val context = LocalContext.current
    val reminderShowId = libraryTarget
        ?.takeIf { isSeriesType(it.mediaType) }
        ?.let { AirReminderRules.showIdFor(it.imdbId, it.tmdbId) }
    val reminderRevision = host.revision
    val reminderOn = remember(reminderShowId, reminderRevision) {
        // Round 2 C2: the host caches the flagged set per revision, so card
        // composition does not open/read the reminder prefs per tile.
        reminderShowId != null && host.isReminderFlagged(context, reminderShowId)
    }
    // Batch H5: a partly watched title only advertises both Mark Entire and
    // Mark Unwatched when the caller supplied two distinct handlers. A surface
    // with one toggle (onWatched) paints a single Mark Entire row visually, so
    // its TalkBack action set matches that exact choice.
    val splitPartialHandlers = onMarkWatched != null && onMarkUnwatched != null
    val spec = PosterMenuSpec(
        hasLibrary = libraryTarget != null,
        hasHide = hideTarget != null,
        hasReminder = hasReminder && reminderShowId != null,
        hasTaste = hideTarget != null,
        hasGoToDetails = true,
        hasPlayManually = onPlayManually != null,
        hasPlayFromBeginning = onPlayFromBeginning != null,
        hasWatchedToggle = onWatched != null || onMarkWatched != null || onMarkUnwatched != null,
        watched = when {
            partiallyWatched && splitPartialHandlers -> WatchedState.PARTLY
            partiallyWatched -> WatchedState.NONE
            watched -> WatchedState.FULLY
            else -> WatchedState.NONE
        },
        reminderOn = reminderOn,
        mediaType = libraryTarget?.mediaType ?: hideTarget?.mediaType
    )
    // Actor Batch G2: the action list is remembered by the tile's identity and
    // menu state; callback lambdas are read through rememberUpdatedState so a
    // recomposition neither rebuilds the list nor pins stale handlers.
    val latestOnClick = rememberUpdatedState(onClick)
    val latestOnPlayManually = rememberUpdatedState(onPlayManually)
    val latestOnPlayFromBeginning = rememberUpdatedState(onPlayFromBeginning)
    val latestOnWatched = rememberUpdatedState(onWatched)
    val latestOnMarkWatched = rememberUpdatedState(onMarkWatched)
    val latestOnMarkUnwatched = rememberUpdatedState(onMarkUnwatched)
    val latestOnHide = rememberUpdatedState(onHide)
    val latestOnBeforeHide = rememberUpdatedState(onBeforeHide)
    val latestOnAfterHide = rememberUpdatedState(onAfterHide)
    return remember(
        context,
        labels,
        spec,
        host,
        feedback,
        libraryTarget,
        hideTarget,
        onWatched != null,
        onMarkWatched != null,
        onMarkUnwatched != null
    ) {
        posterCardMenuActions(
            context = context,
            labels = labels,
            spec = spec,
            host = host,
            feedback = feedback,
            libraryTarget = libraryTarget,
            hideTarget = hideTarget,
            onClick = { latestOnClick.value() },
            onPlayManually = latestOnPlayManually.value?.let {
                { latestOnPlayManually.value?.invoke() }
            },
            onPlayFromBeginning = latestOnPlayFromBeginning.value?.let {
                { latestOnPlayFromBeginning.value?.invoke() }
            },
            onWatched = latestOnWatched.value?.let {
                { latestOnWatched.value?.invoke() }
            },
            onMarkWatched = latestOnMarkWatched.value?.let {
                { latestOnMarkWatched.value?.invoke() }
            },
            onMarkUnwatched = latestOnMarkUnwatched.value?.let {
                { latestOnMarkUnwatched.value?.invoke() }
            },
            onHide = latestOnHide.value?.let {
                { latestOnHide.value?.invoke() }
            },
            onBeforeHide = latestOnBeforeHide.value?.let {
                { latestOnBeforeHide.value?.invoke() }
            },
            onAfterHide = latestOnAfterHide.value?.let {
                { latestOnAfterHide.value?.invoke() }
            }
        )
    }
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
    onWatched: (() -> Unit)? = null,
    onMarkWatched: (() -> Unit)? = null,
    onMarkUnwatched: (() -> Unit)? = null,
    callerRows: List<PosterMenuCallerRow> = emptyList(),
    callers: Map<String, () -> Unit> = emptyMap(),
    onPlayFromBeginning: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
    onBeforeHide: (() -> Unit)? = null,
    onAfterHide: (() -> Unit)? = null
): List<KBCustomAction> {
    val host = LocalPosterMenuHost.current
    val labels = LocalPosterMenuLabels.current
    val feedback = rememberKBFeedback()
    val context = LocalContext.current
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
    val reminderShowId = libraryTarget
        .takeIf { isSeriesType(mediaType) }
        ?.let { AirReminderRules.showIdFor(it.imdbId, it.tmdbId) }
    val reminderRevision = host.revision
    val reminderOn = remember(reminderShowId, reminderRevision) {
        reminderShowId != null && host.isReminderFlagged(context, reminderShowId)
    }
    val spec = PosterMenuSpec(
        hasLibrary = true,
        hasHide = hide != null,
        hasReminder = isSeriesType(mediaType) && reminderShowId != null,
        hasTaste = hide != null,
        hasGoToDetails = true,
        hasPlayManually = onPlayManually != null,
        hasPlayFromBeginning = onPlayFromBeginning != null,
        hasWatchedToggle = onWatched != null || onMarkWatched != null || onMarkUnwatched != null,
        watched = when {
            partiallyWatched -> WatchedState.PARTLY
            watched -> WatchedState.FULLY
            else -> WatchedState.NONE
        },
        reminderOn = reminderOn,
        callerRows = callerRows,
        mediaType = mediaType
    )

    // Actor Batch G2: remember the list by title identity/state; caller lambdas
    // come through rememberUpdatedState so the remembered actions stay live.
    val latestOnClick = rememberUpdatedState(onClick)
    val latestOnPlayManually = rememberUpdatedState(onPlayManually)
    val latestOnPlayFromBeginning = rememberUpdatedState(onPlayFromBeginning)
    val latestOnWatched = rememberUpdatedState(onWatched)
    val latestOnMarkWatched = rememberUpdatedState(onMarkWatched)
    val latestOnMarkUnwatched = rememberUpdatedState(onMarkUnwatched)
    val latestOnHide = rememberUpdatedState(onHide)
    val latestOnBeforeHide = rememberUpdatedState(onBeforeHide)
    val latestOnAfterHide = rememberUpdatedState(onAfterHide)
    val latestCallers = rememberUpdatedState(callers)
    return remember(
        context,
        labels,
        spec,
        host,
        feedback,
        libraryTarget,
        hide,
        callers.keys,
        onWatched != null,
        onMarkWatched != null,
        onMarkUnwatched != null
    ) {
        val liveCallers = latestCallers.value.keys.associateWith { key ->
            {
                val action = latestCallers.value[key]
                if (action != null) action() else Unit
            }
        }
        posterCardMenuActions(
            context = context,
            labels = labels,
            spec = spec,
            host = host,
            feedback = feedback,
            libraryTarget = libraryTarget,
            hideTarget = hide,
            callers = liveCallers,
            onClick = { latestOnClick.value() },
            onPlayManually = latestOnPlayManually.value?.let {
                { latestOnPlayManually.value?.invoke() }
            },
            onPlayFromBeginning = latestOnPlayFromBeginning.value?.let {
                { latestOnPlayFromBeginning.value?.invoke() }
            },
            onWatched = latestOnWatched.value?.let {
                { latestOnWatched.value?.invoke() }
            },
            onMarkWatched = latestOnMarkWatched.value?.let {
                { latestOnMarkWatched.value?.invoke() }
            },
            onMarkUnwatched = latestOnMarkUnwatched.value?.let {
                { latestOnMarkUnwatched.value?.invoke() }
            },
            onHide = latestOnHide.value?.let {
                { latestOnHide.value?.invoke() }
            },
            onBeforeHide = latestOnBeforeHide.value?.let {
                { latestOnBeforeHide.value?.invoke() }
            },
            onAfterHide = latestOnAfterHide.value?.let {
                { latestOnAfterHide.value?.invoke() }
            }
        )
    }
}
