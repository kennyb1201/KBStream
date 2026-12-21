package com.kennyb1201.kbstream.ui.components.touch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.notifications.AirReminderRules
import com.kennyb1201.kbstream.data.notifications.AirReminderStore
import com.kennyb1201.kbstream.ui.components.HideTarget
import com.kennyb1201.kbstream.ui.components.LibraryAddTarget
import com.kennyb1201.kbstream.ui.components.LibraryAddToListDialog
import com.kennyb1201.kbstream.ui.components.LibraryAdds
import com.kennyb1201.kbstream.ui.components.ManualSourceSelection
import com.kennyb1201.kbstream.ui.components.PlayFromBeginningSelection
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.PosterMenuSpec
import com.kennyb1201.kbstream.ui.components.contextMenuSectionRank
import com.kennyb1201.kbstream.ui.components.posterMenuRows
import com.kennyb1201.kbstream.ui.components.isSeriesType
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.TouchTitleRatingDialog
import com.kennyb1201.kbstream.ui.components.tasteMenuActions
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.work.NewEpisodeWorker

/**
 * The touch twin of `ui/components/PosterContextMenu.kt`: what a long press on
 * a poster raises on a phone.
 *
 * It is a [KBModalSheet] instead of the TV's centred panel because that is
 * what a thumb can reach and what the platform already knows how to dismiss
 * (swipe down, tap the scrim, Back). Everything that decides *what* the menu
 * offers is kept, in the same order:
 *
 *  - the library rows ("Add to Library" / "In list ✓", "Add to list…") from the
 *    shared [LibraryAdds] pipeline, so an add resolves the missing IMDB id and
 *    reports its outcome exactly as it does on a TV;
 *  - the air-reminder row for a series;
 *  - "Play Manually" and "Play from Beginning", derived from the caller's own
 *    "Go to Details" row, so those actions exist wherever they do on TV;
 *  - the destructive "Hide everywhere" row, with the same undo feedback;
 *  - the canonical section order, from the shared [contextMenuSectionRank].
 *
 * What is gone is the D-pad plumbing - the focus anchor, the retry loops, the
 * edge-key consumption and the focus trap. A sheet is its own window layer: it
 * takes every tap, and system Back closes it through `ModalBottomSheet`'s own
 * handler, so none of that has anything left to do.
 *
 * Rows are label-only, exactly as the TV menu draws them. The phone used to
 * print each action's description under its label because there was vertical
 * room for it, but the sheet is a list of things to do, not an explanation of
 * them - the label already says what the row does (``Mark Entire Series as
 * Unwatched`` needs no gloss), and the extra lines doubled the height of every
 * menu for text nobody reads before tapping. The description strings are still
 * carried by [PosterContextAction] for the surfaces that spell the consequence
 * out elsewhere; this sheet simply stops drawing them.
 *
 * The one exception is a row the caller marked `isEnabled = false`: it is drawn
 * muted, does not act, and DOES print its description - because there the words
 * are the point, not a gloss (a protected title's download says why it cannot
 * happen).
 */
@Composable
fun PosterContextMenu(
    title: String,
    subtitle: String? = null,
    actions: List<PosterContextAction>,
    onDismiss: () -> Unit,
    hideTarget: HideTarget? = null,
    libraryTarget: LibraryAddTarget? = null,
    onBeforeHide: (() -> Unit)? = null,
    /** Keeps the caller's row order instead of the canonical section sort. */
    preserveActionOrder: Boolean = false
) {
    val context = LocalContext.current

    // Every screen's poster menu shares this one channel, so an add or a hide
    // confirms in the same place app-wide (and a screen-reader user hears it).
    val feedback = rememberKBFeedback()

    val librarySaved = libraryTarget != null && LibraryAdds.inMyList(context, libraryTarget)
    var libraryPickTarget by remember { mutableStateOf<LibraryAddTarget?>(null) }

    // The title the rating dialog is open for, if any. The dialog is hosted
    // here rather than at each caller for the same reason the list picker is:
    // the "Rate this title" row and its dialog cannot be composed apart.
    var ratingTarget by remember { mutableStateOf<HideTarget?>(null) }

    val reminderShowId = libraryTarget
        ?.takeIf { isSeriesType(it.mediaType) }
        ?.let { AirReminderRules.showIdFor(it.imdbId, it.tmdbId) }
    var reminderOn by remember(reminderShowId) {
        mutableStateOf(
            reminderShowId != null && AirReminderStore(context).isFlagged(reminderShowId)
        )
    }

    val menuSpec = PosterMenuSpec(
        hasLibrary = libraryTarget != null,
        hasHide = hideTarget != null,
        hasReminder = reminderShowId != null,
        hasTaste = hideTarget != null,
        librarySaved = librarySaved,
        reminderOn = reminderOn,
        preserveOrder = preserveActionOrder
    )
    // The shared pure builder orders rows by stable action id; this menu and
    // TalkBack consume the same model instead of ranking English labels.
    val builtIds = posterMenuRows(context, menuSpec).map { it.id }
    val rows = buildList {
        libraryTarget?.let { target ->
            add(
                PosterContextAction(
                    menuId = if (librarySaved) {
                        PosterMenuActionId.IN_LIBRARY
                    } else {
                        PosterMenuActionId.ADD_TO_LIBRARY
                    },
                    label = if (librarySaved) stringResource(R.string.app_in_library_2) else stringResource(R.string.app_add_to_library),
                    description = if (librarySaved) {
                        stringResource(R.string.app_already_on_this_profiles_my_list)
                    } else {
                        stringResource(R.string.poster_save_to_my_list) +
                            LibraryAdds.mirrorSuffix(context)
                    }
                ) {
                    LibraryAdds.add(context, target) { added ->
                        feedback.show(
                            text = if (added) {
                                context.getString(
                                    R.string.poster_added_to_my_list,
                                    target.title
                                )
                            } else {
                                context.getString(
                                    R.string.poster_couldnt_add_title,
                                    target.title
                                )
                            },
                            isError = !added
                        )
                    }
                    onDismiss()
                }
            )
            add(
                PosterContextAction(
                    menuId = PosterMenuActionId.ADD_TO_LIST,
                    label = stringResource(R.string.app_add_to_list),
                    description = stringResource(R.string.app_pick_a_personal_list_or_watchlist)
                ) {
                    libraryPickTarget = target
                }
            )
        }

        // The taste rows, from the same builder the TV panel uses: the two
        // signals are one pair of rows defined once, and
        // [contextMenuSectionRank] drops them into the taste section on both
        // surfaces. Only menus about a title carry them (see the hide target).
        hideTarget?.let { target ->
            addAll(
                tasteMenuActions(context, target, feedback, onDismiss) {
                    ratingTarget = target
                }
            )
        }

        if (reminderShowId != null) {
            add(
                PosterContextAction(
                    menuId = if (reminderOn) {
                        PosterMenuActionId.REMINDER_ON
                    } else {
                        PosterMenuActionId.REMIND_ME
                    },
                    label = if (reminderOn) stringResource(R.string.app_reminder_on_2) else stringResource(R.string.app_remind_me_when_it_airs),
                    description = if (reminderOn) {
                        stringResource(R.string.app_youll_be_alerted_on_the_day_a)
                    } else {
                        stringResource(R.string.app_get_a_notification_on_the_day_a)
                    }
                ) {
                    val nowOn = AirReminderStore(context).toggle(reminderShowId)
                    reminderOn = nowOn
                    runCatching {
                        NewEpisodeWorker.syncScheduleForPrefs(context, runImmediate = nowOn)
                    }
                    feedback.show(
                        text = if (nowOn) {
                            context.getString(
                                R.string.poster_reminder_on,
                                libraryTarget.title
                            )
                        } else {
                            context.getString(
                                R.string.poster_reminder_off,
                                libraryTarget.title
                            )
                        }
                    )
                }
            )
        }

        val alreadyOffered = actions.any { it.label == "Play Manually" }
        val alreadyOfferedFromBeginning = actions.any { it.label == "Play from Beginning" }
        actions.forEach { action ->
            add(action)
            if (action.label == "Go to Details") {
                if (!alreadyOffered) {
                    add(
                        PosterContextAction(
                            menuId = PosterMenuActionId.PLAY_MANUALLY,
                            label = stringResource(R.string.detail_play_manually),
                            description = stringResource(R.string.app_pick_a_source_instead_of_auto_selecting)
                        ) {
                            action.onClick()
                        }
                    )
                }
                if (!alreadyOfferedFromBeginning) {
                    add(
                        PosterContextAction(
                            menuId = PosterMenuActionId.PLAY_FROM_BEGINNING,
                            label = stringResource(R.string.detail_play_from_beginning),
                            description = stringResource(R.string.app_start_this_title_over_ignoring_saved_progress)
                        ) {
                            PlayFromBeginningSelection.request()
                            action.onClick()
                        }
                    )
                }
            }
        }

        hideTarget?.let { target ->
            add(
                PosterContextAction(
                    menuId = PosterMenuActionId.HIDE_EVERYWHERE,
                    label = stringResource(R.string.app_hide_everywhere),
                    description = stringResource(R.string.app_remove_this_title_from_every_screen),
                    isDestructive = true
                ) {
                    onBeforeHide?.invoke()
                    val hiddenKeys = HiddenTitles.keysFor(target.mediaType, target.ids)
                    val stored = HiddenTitles.hide(
                        context = context,
                        title = target.title,
                        mediaType = target.mediaType,
                        posterUrl = target.posterUrl,
                        ids = target.ids,
                        year = target.year
                    )
                    if (stored) {
                        feedback.show(
                            text = context.getString(
                                R.string.poster_hidden_title,
                                target.title
                            ),
                            actionLabel = context.getString(R.string.app_undo),
                            onAction = { HiddenTitles.unhide(context, hiddenKeys) }
                        )
                    }
                    onDismiss()
                }
            )
        }
    }.let { rows ->
        if (preserveActionOrder) {
            rows
        } else {
            rows.sortedWith(
                compareBy<PosterContextAction> { action ->
                    action.menuId?.let { builtIds.indexOf(it).takeIf { i -> i >= 0 } }
                        ?: Int.MAX_VALUE
                }.thenBy { contextMenuSectionRank(it) }
            )
        }
    }

    val rowOccurrences = mutableMapOf<String, Int>()
    val keyedRows = rows.map { action ->
        val occurrence = rowOccurrences[action.label] ?: 0
        rowOccurrences[action.label] = occurrence + 1
        action to "${action.label}#$occurrence"
    }

    KBModalSheet(onDismissRequest = onDismiss) {
        if (rows.size > 8) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "heading") {
                    KBPanelHeading(title = title, subtitle = subtitle)
                }
                item(key = "heading-gap") {
                    Spacer(modifier = Modifier.height(2.dp))
                }
                items(items = keyedRows, key = { it.second }) { (action, _) ->
                    SheetMenuActionRow(action)
                }
                // Room below the last row, so the panel's corner and the last
                // row are not the same line on a tall menu.
                item(key = "bottom-gap") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        } else {
            KBSheetContent {
                KBPanelHeading(title = title, subtitle = subtitle)
                Spacer(modifier = Modifier.height(2.dp))
                keyedRows.forEach { (action, _) ->
                    SheetMenuActionRow(action)
                }
                // Room below the last row, so the panel's corner and the last
                // row are not the same line on a tall menu.
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // The rating dialog behind "Rate this title", hosted here so the row can
    // never be offered without it. Committing or cancelling closes the dialog
    // AND the menu: the viewer asked for the dialog, and lands on the screen
    // behind it rather than back in the menu.
    ratingTarget?.let { target ->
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
            ratingTarget = null
            onDismiss()
        }
        TouchTitleRatingDialog(
            title = target.title,
            rating = rating,
            hasSignal = rating != null || signal != null,
            onPick = { number ->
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
                        context.getString(R.string.poster_rated_score, number)
                    } else {
                        context.getString(R.string.settings_couldnt_save_your_rating)
                    },
                    isError = !stored
                )
            },
            onRemove = {
                val cleared = TasteSignals.clearSignal(
                    context = context,
                    mediaType = target.mediaType,
                    title = target.title,
                    year = target.year,
                    ids = target.ids
                )
                close()
                feedback.show(
                    text = if (cleared) context.getString(R.string.app_rating_removed) else context.getString(R.string.settings_couldnt_save_your_rating),
                    isError = !cleared
                )
            },
            onCancel = { close() }
        )
    }

    // The picker behind "Add to list…", hosted here so a menu can never offer
    // that row without it - the same single-owner rule as the TV menu.
    libraryPickTarget?.let { target ->
        LibraryAddToListDialog(
            mediaType = target.mediaType,
            imdbId = target.imdbId,
            tmdbId = target.tmdbId,
            title = target.title,
            year = target.year,
            posterUrl = target.posterUrl,
            onDismiss = {
                libraryPickTarget = null
                onDismiss()
            }
        )
    }
}

@Composable
private fun SheetMenuActionRow(action: PosterContextAction) {
    SheetActionRow(
        label = action.label,
        // Kept off enabled rows (see the class comment); a disabled row needs it
        // to say why it cannot be pressed.
        description = if (action.isEnabled) null else action.description,
        isDestructive = action.isDestructive,
        isEnabled = action.isEnabled,
        icon = action.icon,
        trailingText = action.trailing,
        selected = action.selected,
        showChevron = action.submenu,
        onClick = {
            if (action.label == "Play Manually") {
                ManualSourceSelection.request()
            }
            action.onClick()
        }
    )
}

/**
 * One row of the sheet: the label and a full-width tap target.
 *
 * A destructive row is drawn in [KBDanger] rather than filled red; the same
 * affordance the TV row and [KBButton] use, because hiding a title is a
 * deliberate act, not an alarm.
 *
 * A disabled row ([isEnabled] false) is drawn in [KBTextLo], takes no press, and
 * prints its [description] under the label - the reason it is offering nothing
 * is the reason it is on screen at all.
 */
@Composable
private fun SheetActionRow(
    label: String,
    description: String? = null,
    isDestructive: Boolean,
    isEnabled: Boolean = true,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    trailingText: String? = null,
    selected: Boolean = false,
    showChevron: Boolean = false,
    onClick: () -> Unit
) {
    KBSheetRow(
        label = label,
        description = description,
        isDestructive = isDestructive,
        isEnabled = isEnabled,
        icon = icon,
        trailingText = trailingText,
        selected = selected,
        showChevron = showChevron,
        onClick = onClick
    )
}
