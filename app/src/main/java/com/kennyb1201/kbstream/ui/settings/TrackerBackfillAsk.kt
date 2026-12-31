package com.kennyb1201.kbstream.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker
import com.kennyb1201.kbstream.data.library.TrackerBackfillChoice
import com.kennyb1201.kbstream.data.library.TrackerBackfillStore
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * C4: the unified first-connect backfill ask, shown above the shell so every
 * leg (Trakt/Simkl/MDBList/Kitsu/AniList/MAL) gets the same press and fate.
 * Until answered, presses queue bounded and nothing drains. Copy is a G-batch
 * debt; these literals are the zero-new-strings landing.
 */
@Composable
fun TrackerBackfillAskHost() {
    val context = LocalContext.current
    val phone = !FormFactor.isTv
    val revision by TrackerBackfillStore.askRevision.collectAsState()
    val activeProfile by ProfileManager.activeProfile.collectAsState()
    val pending = remember(revision, activeProfile?.id) {
        TasteRatingTracker.entries.firstOrNull { tracker ->
            TrackerBackfillStore.pendingAsk(context, tracker)
        }
    } ?: return

    Dialog(onDismissRequest = { /* choice required; answered by the two actions */ }) {
        AnimeDialogPanel(phone = phone, title = "Send your ratings history?") {
            Text(
                text = "${pending.label}: do you want this app to send the ratings " +
                    "you already have, or only new ratings from now on? " +
                    "Until you choose, new ratings wait in a bounded queue and none are sent.",
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            AnimeDialogButton(
                phone = phone,
                onClick = {
                    TasteRatingSubmission.answerBackfillAsk(
                        context,
                        pending,
                        TrackerBackfillChoice.SEND_HISTORY
                    )
                }
            ) {
                Text(
                    text = "Send history",
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            AnimeDialogButton(
                phone = phone,
                onClick = {
                    TasteRatingSubmission.answerBackfillAsk(
                        context,
                        pending,
                        TrackerBackfillChoice.FUTURE_ONLY
                    )
                }
            ) {
                Text(
                    text = "Future only",
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Text(
                text = "Same rule for every tracker, including Kitsu, AniList and MAL.",
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
