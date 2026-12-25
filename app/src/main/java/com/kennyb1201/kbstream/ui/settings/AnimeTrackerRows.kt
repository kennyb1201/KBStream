package com.kennyb1201.kbstream.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.anime.AniListAuth
import com.kennyb1201.kbstream.data.anime.AniListConnectionState
import com.kennyb1201.kbstream.data.kitsu.KitsuAuth
import com.kennyb1201.kbstream.data.kitsu.KitsuConnectionState
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker
import com.kennyb1201.kbstream.data.mal.MalApiClient
import com.kennyb1201.kbstream.data.mal.MalAuth
import com.kennyb1201.kbstream.data.mal.MalConnectionState
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import kotlinx.coroutines.delay

/**
 * The three anime tracker rows - AniList, Kitsu, MyAnimeList - for BOTH Settings
 * surfaces (spec 2026-11-13: AniList/Kitsu on TV + phone, MAL on both).
 *
 * The rows were the gap the field report named: the MAL backend was complete
 * and had no row anywhere, and AniList/Kitsu connected only on the TV. The fix
 * is one block rather than six rows, so a row cannot exist on one surface and
 * not the other, and the labels, descriptions, states, dialogs and disconnect
 * behaviour are the same code on both. The two screens differ only in the plate:
 * [row] is the surface's own row component (the TV pane's `NavigationRow`, the
 * phone pane's `SettingsNavRowMobile`), exactly as their neighbouring rows are
 * drawn.
 *
 * WHAT EACH ROW IS:
 *  - AniList: the phase-1 public-username read plus the implicit-grant connect
 *    (paste the token AniList shows). No client secret exists anywhere in it.
 *  - Kitsu: the phase-1 public-username read plus the password grant.
 *  - MAL: OAuth only - MAL has no public username read - through [MalAuth]'s
 *    PKCE flow. On a phone the connect opens MAL in the browser; on a TV the
 *    dialog shows `MalLinks.startLink()` as a QR, because scanning it runs the
 *    connect on the phone and the session reaches the TV through the profile's
 *    synced `KEY_MAL_AUTH`. Either way "connected as <name>" comes from MAL's own
 *    `/users/@me` read, cached per profile.
 *
 * THE STATES RE-SEED on the profile and the sync revision, on every dialog
 * action, and when the pane comes back to the foreground: a MAL connect finishes
 * in a browser (or on another device), so nothing on this screen sees the change
 * when it happens, and the resume is what makes the row stop saying "connect".
 * The one delayed re-read covers the exchange still running as the pane resumes.
 *
 * DISCONNECT IS PER PROFILE AND LOCAL-SAFE: it drops that profile's session (and
 * the rating queue's view of that tracker) and touches no history and no other
 * tracker - the same contract the TV rows already had.
 */
@Composable
internal fun AnimeTrackerRows(
    phone: Boolean,
    row: @Composable (label: String, description: String, onClick: () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val profileRowKey = rememberProfileRowKey()
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()

    var resumeRevision by remember { mutableStateOf(0) }
    var settledRevision by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeRevision++ }
    LaunchedEffect(resumeRevision) {
        if (resumeRevision > 0) {
            // Returning from the browser can beat the code exchange by a beat;
            // one re-read after it lands is what turns the row to "connected".
            delay(1_500)
            settledRevision++
        }
    }

    // ── AniList ────────────────────────────────────────────────────────────
    var aniListEditor by remember(profileRowKey) { mutableStateOf(false) }
    var aniListRevision by remember { mutableStateOf(0) }
    val aniListUsername = remember(profileRowKey, syncedRevision, aniListRevision) {
        AppPreferences.getAniListUsername(context)
    }
    val aniListState = remember(
        profileRowKey,
        syncedRevision,
        resumeRevision,
        settledRevision,
        aniListRevision
    ) {
        AniListAuth.connectionState(context)
    }
    val aniListViewer = remember(
        profileRowKey,
        syncedRevision,
        resumeRevision,
        settledRevision,
        aniListRevision
    ) {
        AniListAuth.viewerName(context)
    }
    row(
        when (aniListState) {
            // Same rule as the MAL row: a build with no app id says so, because
            // the Connect can do nothing and no setting can change that.
            AniListConnectionState.NotConfigured -> "AniList — not configured"
            // The row names the account it is connected to (spec 2026-11-14,
            // F1). The name was already resolved for this row - it just sat in
            // the description, where a viewer reads it as prose rather than as
            // "which account am I on".
            AniListConnectionState.Connected -> connectedAsLabel("AniList", aniListViewer)
            else -> animeTrackerRowLabel("AniList", aniListUsername)
        },
        when (aniListState) {
            AniListConnectionState.NotConfigured ->
                "This build has no AniList app id, so connecting is unavailable " +
                    "here. The public-profile read still works: enter your AniList " +
                    "username to read a public anime list."
            AniListConnectionState.Connected ->
                "Connected reads your list including private, writes progress and " +
                    "ratings, and feeds Continue Watching, Calendar and Library. " +
                    "Open to disconnect, or to read a public profile instead."
            else -> animeTrackerDescription("AniList", aniListUsername)
        },
        { aniListEditor = true }
    )
    if (aniListEditor) {
        AniListConnectDialog(
            state = aniListState,
            authorizeUrl = AniListAuth.authorizeUrl(),
            currentUsername = aniListUsername,
            phone = phone,
            missingClientSecret = com.kennyb1201.kbstream.data.anime.AniListConfig
                .missingClientSecret,
            onDismiss = { aniListEditor = false },
            onConnect = { pasted ->
                val result = AniListAuth.connect(context, pasted)
                aniListRevision++
                if (result is AniListAuth.ConnectResult.Failed) {
                    result.reason
                } else {
                    // A connect re-opens the rating leg, so anything queued while
                    // the session was dead is due now.
                    TasteRatingSubmission.onTrackerConnected(
                        context,
                        TasteRatingTracker.ANILIST
                    )
                    null
                }
            },
            // TV only: the phone approves and catches `kbstream://oauth/anilist`;
            // this device learns about the session on a sync round, and the periodic
            // one can be minutes away. Field report 2026-12-12.
            onCheckPhone = if (phone) {
                null
            } else {
                {
                    SupabaseSync.syncNow(context)
                    kotlinx.coroutines.delay(3_000)
                    aniListRevision++
                }
            },
            onDisconnect = {
                AniListAuth.disconnect(context)
                TasteRatingSubmission.onTrackerDisconnected(
                    context,
                    TasteRatingTracker.ANILIST
                )
                aniListRevision++
            },
            onSaveUsername = { username ->
                AppPreferences.setAniListUsername(context, username)
                aniListRevision++
            }
        )
    }

    // ── Kitsu ──────────────────────────────────────────────────────────────
    var kitsuEditor by remember(profileRowKey) { mutableStateOf(false) }
    var kitsuRevision by remember { mutableStateOf(0) }
    val kitsuUsername = remember(profileRowKey, syncedRevision, kitsuRevision) {
        AppPreferences.getKitsuUsername(context)
    }
    val kitsuState = remember(
        profileRowKey,
        syncedRevision,
        resumeRevision,
        settledRevision,
        kitsuRevision
    ) {
        KitsuAuth.connectionState(context)
    }
    // The connected account's name, resolved once per state change and cached in
    // the session store (spec 2026-11-14, F1/F2): the row has to say WHICH Kitsu
    // account, and it has to say it offline from the cache. Same shape as MAL's
    // row below - the read is cached-first, so entering Settings again costs
    // nothing.
    var kitsuViewer by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(
        profileRowKey,
        syncedRevision,
        resumeRevision,
        settledRevision,
        kitsuRevision,
        kitsuState
    ) {
        kitsuViewer = if (kitsuState == KitsuConnectionState.Connected) {
            KitsuAuth.viewerName(context)
        } else {
            null
        }
    }
    row(
        if (kitsuState == KitsuConnectionState.Connected) {
            connectedAsLabel("Kitsu", kitsuViewer)
        } else {
            animeTrackerRowLabel("Kitsu", kitsuUsername)
        },
        if (kitsuState == KitsuConnectionState.Connected) {
            "Connected reads your library including private, writes progress and ratings, " +
                "and feeds Continue Watching, Calendar and Library. " +
                "Open to disconnect, or to read a public profile instead."
        } else {
            animeTrackerDescription("Kitsu", kitsuUsername)
        },
        { kitsuEditor = true }
    )
    if (kitsuEditor) {
        KitsuConnectDialog(
            state = kitsuState,
            currentUsername = kitsuUsername,
            viewerName = kitsuViewer,
            phone = phone,
            onDismiss = { kitsuEditor = false },
            onConnect = { email, password ->
                val result = KitsuAuth.connect(context, email, password)
                kitsuRevision++
                if (result is KitsuAuth.ConnectResult.Failed) {
                    result.reason
                } else {
                    TasteRatingSubmission.onTrackerConnected(
                        context,
                        TasteRatingTracker.KITSU
                    )
                    null
                }
            },
            onDisconnect = {
                KitsuAuth.disconnect(context)
                TasteRatingSubmission.onTrackerDisconnected(
                    context,
                    TasteRatingTracker.KITSU
                )
                kitsuRevision++
            },
            onSaveUsername = { username ->
                AppPreferences.setKitsuUsername(context, username)
                kitsuRevision++
                kitsuEditor = false
            }
        )
    }

    // ── MyAnimeList ────────────────────────────────────────────────────────
    var malEditor by remember(profileRowKey) { mutableStateOf(false) }
    var malRevision by remember { mutableStateOf(0) }
    val malState = remember(
        profileRowKey,
        syncedRevision,
        resumeRevision,
        settledRevision,
        malRevision
    ) {
        MalAuth.connectionState(context)
    }
    var malViewer by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(
        profileRowKey,
        syncedRevision,
        resumeRevision,
        settledRevision,
        malRevision,
        malState
    ) {
        malViewer = if (malState == MalConnectionState.Connected) {
            MalApiClient.viewerName(context)
        } else {
            null
        }
    }
    row(
        malRowLabel(malState, malViewer),
        malRowDescription(malState, malViewer),
        { malEditor = true }
    )
    if (malEditor) {
        MalConnectDialog(
            state = malState,
            viewerName = malViewer,
            phone = phone,
            onDismiss = { malEditor = false },
            onDisconnect = { malRevision++ }
        )
    }
}

/** The Settings row's description for one anime tracker (F4 copy honesty). */
internal fun animeTrackerDescription(service: String, username: String?): String {
    val name = username?.trim().orEmpty()
    if (name.isEmpty()) {
        return "Not connected. Enter your $service username to read a public " +
            "anime list only: in-progress anime join Continue Watching and finished ones " +
            "feed Upcoming. Connect to read your list including private, write progress " +
            "and ratings, and use it in Calendar and Library."
    }
    return "Reading the public anime list of '$name'. In-progress anime join " +
        "Continue Watching and finished ones feed Upcoming. A private profile " +
        "needs the connected account; connect to read it and write progress. " +
        "CLEAR to disconnect."
}

/** The row label: the service, and which username is connected. */
internal fun animeTrackerRowLabel(service: String, username: String?): String {
    val name = username?.trim().orEmpty()
    return if (name.isEmpty()) service else "$service \u2014 $name"
}
