package com.kennyb1201.kbstream.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Screen-level owner for the two dialogs that poster menu rows can open.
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
    var lastInvokerKey: String? = null
        private set

    fun openListPicker(
        target: LibraryAddTarget,
        invokerKey: String? = null,
        onDismiss: (() -> Unit)? = null,
        onReturnFocus: (() -> Unit)? = null
    ) {
        libraryPickTarget = target
        lastInvokerKey = invokerKey
        onListDialogDismiss = onDismiss
        listReturnFocus = onReturnFocus
    }

    fun clearListPicker(notify: Boolean = true) {
        libraryPickTarget = null
        if (notify) {
            onListDialogDismiss?.invoke()
            listReturnFocus?.invoke()
        }
        onListDialogDismiss = null
        listReturnFocus = null
    }

    fun openRating(
        target: HideTarget,
        invokerKey: String? = null,
        onDismiss: (() -> Unit)? = null,
        onReturnFocus: (() -> Unit)? = null
    ) {
        ratingTarget = target
        lastInvokerKey = invokerKey
        onRatingDialogDismiss = onDismiss
        ratingReturnFocus = onReturnFocus
    }

    fun clearRating(notify: Boolean = true) {
        ratingTarget = null
        if (notify) {
            onRatingDialogDismiss?.invoke()
            ratingReturnFocus?.invoke()
        }
        onRatingDialogDismiss = null
        ratingReturnFocus = null
    }

    /** Reminder state is keyed on the store revision so a toggle reloads rows. */
    fun noteStoreRevision() {
        revision += 1
    }
}

@Composable
fun rememberPosterMenuHostState(): PosterMenuHostState = remember { PosterMenuHostState() }

/**
 * The screen's host. Reading this without a provider fails loudly so a menu
 * can never silently recreate menu-local dialog ownership.
 */
val LocalPosterMenuHost = staticCompositionLocalOf<PosterMenuHostState> {
    error("PosterMenuHost is not composed for this screen")
}

/**
 * Screen-level dialog owner. TV and touch screens compose this once above
 * their rails and pass the same state to their menus and card actions.
 */
@Composable
fun PosterMenuHost(
    state: PosterMenuHostState,
    tv: Boolean,
    onDialogDismiss: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val feedback = rememberKBFeedback()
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
            val stored = TasteSignals.setRating(
                context = context,
                mediaType = target.mediaType,
                title = target.title,
                posterUrl = target.posterUrl,
                year = target.year,
                ids = target.ids,
                rating = number
            )
            close()
            feedback.show(
                text = if (stored) {
                    if (tv) context.getString(com.kennyb1201.kbstream.R.string.poster_rated_title, number, target.title)
                    else context.getString(com.kennyb1201.kbstream.R.string.poster_rated_score, number)
                } else {
                    context.getString(com.kennyb1201.kbstream.R.string.settings_couldnt_save_your_rating)
                },
                isError = !stored
            )
        }
        val onRemove: () -> Unit = {
            val cleared = TasteSignals.clearSignal(
                context = context,
                mediaType = target.mediaType,
                title = target.title,
                year = target.year,
                ids = target.ids
            )
            close()
            feedback.show(
                text = if (cleared) {
                    if (tv) context.getString(com.kennyb1201.kbstream.R.string.settings_rating_removed, target.title)
                    else context.getString(com.kennyb1201.kbstream.R.string.app_rating_removed)
                } else {
                    context.getString(com.kennyb1201.kbstream.R.string.settings_couldnt_save_your_rating)
                },
                isError = !cleared
            )
        }
        if (tv) {
            TvTitleRatingDialog(
                title = target.title,
                rating = rating,
                hasSignal = rating != null || signal != null,
                onPick = onPick,
                onRemove = onRemove,
                onCancel = { close() }
            )
        } else {
            TouchTitleRatingDialog(
                title = target.title,
                rating = rating,
                hasSignal = rating != null || signal != null,
                onPick = onPick,
                onRemove = onRemove,
                onCancel = { close() }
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
