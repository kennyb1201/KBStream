package com.kennyb1201.kbstream.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.screensaver.ScreensaverShellHold

/**
 * App-level single owner for the two dialogs that poster menu rows can open.
 * This is deliberate (Batch H2): the dialogs are modal, and one owner gives
 * every menu and TalkBack action the same dialog path. Do not split it into
 * one host per screen.
 *
 * Menus and card TalkBack actions call the same host methods, so the list
 * picker and rating dialog have one owner and one target. The host survives
 * the menu that launched it, so a dialog is not unmounted with the menu.
 */
class PosterMenuHostState {
    var libraryPickTarget by mutableStateOf<LibraryAddTarget?>(null)
        private set
    var ratingTarget by mutableStateOf<HideTarget?>(null)
        private set
    var revision by mutableStateOf(0)
        private set
    private var onListDialogDismiss: (() -> Unit)? = null
    private var onRatingDialogDismiss: (() -> Unit)? = null
    private var listReturnFocus: (() -> Unit)? = null
    private var ratingReturnFocus: (() -> Unit)? = null
    private var listInvokerKey: String? = null
    private var ratingInvokerKey: String? = null
    var lastInvokerKey: String? = null
        private set

    /** True only when the callback belongs to the dialog's current invoker. */
    fun invokerMatches(key: String?): Boolean = key == lastInvokerKey

    fun openListPicker(
        target: LibraryAddTarget,
        invokerKey: String? = null,
        onDismiss: (() -> Unit)? = null,
        onReturnFocus: (() -> Unit)? = null
    ) {
        libraryPickTarget = target
        listInvokerKey = invokerKey
        lastInvokerKey = invokerKey
        onListDialogDismiss = onDismiss
        listReturnFocus = onReturnFocus
    }

    fun clearListPicker(notify: Boolean = true) {
        val wasCurrent = invokerMatches(listInvokerKey)
        libraryPickTarget = null
        if (notify && wasCurrent) {
            onListDialogDismiss?.invoke()
            listReturnFocus?.invoke()
        }
        if (wasCurrent) lastInvokerKey = null
        onListDialogDismiss = null
        listReturnFocus = null
        listInvokerKey = null
    }

    /** Profile switch / shell reset: drop stale targets without callbacks. */
    fun clearForShellReset() {
        clearListPicker(notify = false)
        clearRating(notify = false)
        lastInvokerKey = null
        reminderFlagsRevision = Long.MIN_VALUE
        reminderFlags = emptySet()
    }

    fun openRating(
        target: HideTarget,
        invokerKey: String? = null,
        onDismiss: (() -> Unit)? = null,
        onReturnFocus: (() -> Unit)? = null
    ) {
        ratingTarget = target
        ratingInvokerKey = invokerKey
        lastInvokerKey = invokerKey
        onRatingDialogDismiss = onDismiss
        ratingReturnFocus = onReturnFocus
    }

    fun clearRating(notify: Boolean = true) {
        val wasCurrent = invokerMatches(ratingInvokerKey)
        ratingTarget = null
        if (notify && wasCurrent) {
            onRatingDialogDismiss?.invoke()
            ratingReturnFocus?.invoke()
        }
        if (wasCurrent) lastInvokerKey = null
        onRatingDialogDismiss = null
        ratingReturnFocus = null
        ratingInvokerKey = null
    }

    /**
     * Round 2 C2: one hoisted reminder snapshot per store revision. Card
     * composition asks [isReminderFlagged] instead of opening the reminder prefs
     * and copying its set per tile.
     */
    private var reminderFlagsRevision: Long = Long.MIN_VALUE
    private var reminderFlags: Set<String> = emptySet()

    fun isReminderFlagged(context: android.content.Context, showId: String): Boolean {
        val current = revision
        if (reminderFlagsRevision != current) {
            reminderFlags = com.kennyb1201.kbstream.data.notifications.AirReminderStore(context)
                .flagged()
            reminderFlagsRevision = current
        }
        return showId in reminderFlags
    }

    /** Reminder state is keyed on the store revision so a toggle reloads rows. */
    fun noteStoreRevision() {
        revision += 1
    }
}

@Composable
fun rememberPosterMenuHostState(): PosterMenuHostState = remember { PosterMenuHostState() }

/**
 * The app's host. Reading this without the single MainActivity provider fails
 * loudly so a menu can never silently recreate menu-local dialog ownership.
 */
val LocalPosterMenuHost = staticCompositionLocalOf<PosterMenuHostState> {
    error("PosterMenuHost is not composed for this screen")
}

/**
 * App-level dialog owner, composed once in MainActivity above the whole shell
 * so a dialog survives the screen that opened it and every menu uses one owner.
 */
@Composable
fun PosterMenuHost(
    state: PosterMenuHostState,
    tv: Boolean,
    onDialogDismiss: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val feedback = rememberKBFeedback()
    val activeProfile by ProfileManager.activeProfile.collectAsState()
    val kidsLocalOnly = activeProfile?.kidsMaxAge != null
    // The app-level poster dialogs live above every screen: hold the shared
    // shell gate while either modal is showing.
    if (state.ratingTarget != null || state.libraryPickTarget != null) {
        ScreensaverShellHold()
    }
    state.ratingTarget?.let { target ->
        val rating = TasteSignals.ratingFor(
            context = context,
            mediaType = target.mediaType,
            title = target.title,
            year = target.year,
            ids = target.ids
        )
        val signal = TasteSignals.signalFor(
            context = context,
            mediaType = target.mediaType,
            title = target.title,
            year = target.year,
            ids = target.ids
        )
        fun close() {
            state.clearRating()
            onDialogDismiss()
        }
        val onPick: (Int) -> Unit = { number ->
            close()
            // H1: press off the main thread; feedback lands when the write does.
            TasteSignals.setRatingAsync(
                context = context,
                mediaType = target.mediaType,
                title = target.title,
                posterUrl = target.posterUrl,
                year = target.year,
                ids = target.ids,
                rating = number
            ) { stored ->
                feedback.show(
                    text = if (stored) {
                        if (tv) kbResources.getString(com.kennyb1201.kbstream.R.string.poster_rated_title, number, target.title)
                        else kbResources.getString(com.kennyb1201.kbstream.R.string.poster_rated_score, number)
                    } else {
                        kbResources.getString(com.kennyb1201.kbstream.R.string.settings_couldnt_save_your_rating)
                    },
                    isError = !stored
                )
            }
        }
        val onRemove: () -> Unit = {
            close()
            TasteSignals.clearSignalAsync(
                context = context,
                mediaType = target.mediaType,
                title = target.title,
                year = target.year,
                ids = target.ids
            ) { cleared ->
                feedback.show(
                    text = if (cleared) {
                        if (tv) kbResources.getString(com.kennyb1201.kbstream.R.string.settings_rating_removed, target.title)
                        else kbResources.getString(com.kennyb1201.kbstream.R.string.app_rating_removed)
                    } else {
                        kbResources.getString(com.kennyb1201.kbstream.R.string.settings_couldnt_save_your_rating)
                    },
                    isError = !cleared
                )
            }
        }
        if (tv) {
            TvTitleRatingDialog(
                title = target.title,
                rating = rating,
                hasSignal = rating != null || signal != null,
                onPick = onPick,
                onRemove = onRemove,
                onCancel = { close() },
                kidsLocalOnly = kidsLocalOnly
            )
        } else {
            TouchTitleRatingDialog(
                title = target.title,
                rating = rating,
                hasSignal = rating != null || signal != null,
                onPick = onPick,
                onRemove = onRemove,
                onCancel = { close() },
                kidsLocalOnly = kidsLocalOnly
            )
        }
    }
    state.libraryPickTarget?.let { target ->
        LibraryAddToListDialog(
            mediaType = target.mediaType,
            imdbId = target.imdbId,
            tmdbId = target.tmdbId,
            title = target.title,
            year = target.year,
            posterUrl = target.posterUrl,
            onDismiss = {
                state.clearListPicker()
                onDialogDismiss()
            }
        )
    }
}
