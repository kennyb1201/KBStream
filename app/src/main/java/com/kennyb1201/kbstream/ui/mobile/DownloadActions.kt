package com.kennyb1201.kbstream.ui.mobile

import android.content.Context
import android.content.Intent
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.showPillToast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.download.DownloadActionGate
import com.kennyb1201.kbstream.data.download.DownloadEnqueueResult
import com.kennyb1201.kbstream.data.download.DownloadFailureCode
import com.kennyb1201.kbstream.data.download.DownloadIdentity
import com.kennyb1201.kbstream.data.download.DownloadPlaybackStatus
import com.kennyb1201.kbstream.data.download.DownloadRecord
import com.kennyb1201.kbstream.data.download.DownloadState
import com.kennyb1201.kbstream.data.download.DownloadTarget
import com.kennyb1201.kbstream.data.download.DownloadText
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.domain.streamengine.AutoplayPick
import com.kennyb1201.kbstream.domain.streamengine.DebridAddons
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.ui.components.touch.MobileFilterChip
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.ui.player.ExternalPlayerActivity
import com.kennyb1201.kbstream.ui.player.MpvPlayerActivity
import com.kennyb1201.kbstream.ui.player.NativePlayerActivity
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.KBOnAccent
import kotlinx.coroutines.launch

/**
 * The download half of the phone's browsing surfaces: the one place the Streams
 * picker's long-press menu (the phone's only download action) and the Downloads
 * screen agree on what a download's state looks like and on what pressing it
 * does. The Detail page reads nothing from here but [DownloadedBadge]'s record
 * lookup - it shows that a title is here, never how to start one.
 *
 * It exists because those surfaces are different layouts over one behaviour.
 * Everything that could drift - the label a state shows, whether the action is
 * offered at all, and what launching a downloaded play actually hands the
 * player - is expressed once, here, and read from all of them.
 */

/**
 * The active profile's downloads, as a Compose state.
 *
 * [DownloadsManager.records] is the in-memory view the manager keeps up to date
 * from the downloader's own listener, and this refreshes it once as the screen
 * appears: a process that was killed mid-download comes back with the downloader
 * already knowing the transfer, and the first read is what turns that into rows.
 */
@Composable
internal fun rememberDownloadRecords(): List<DownloadRecord> {
    val context = LocalContext.current
    val records by DownloadsManager.records.collectAsStateWithLifecycle()
    val profile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    // A profile switch is a different download list: re-read through the
    // ownership gate instead of keeping the outgoing profile's rows on screen.
    LaunchedEffect(profile?.id) { DownloadsManager.refresh(context, persist = false) }
    return records
}

/** The record for one identity, when this phone has one. */
internal fun downloadFor(
    records: List<DownloadRecord>,
    mediaKey: String,
    season: Int?,
    episode: Int?
): DownloadRecord? = records.firstOrNull { record ->
    record.mediaKey == mediaKey && record.season == season && record.episode == episode
}

/** The chip's word for a download's state. */
internal fun downloadActionLabel(record: DownloadRecord): String {
    val locale = AppLanguage.currentDisplayLocale()
    return when (record.state) {
        DownloadState.DOWNLOADED -> DownloadText.stateLabel(DownloadState.DOWNLOADED).uppercase(locale)
        DownloadState.DOWNLOADING -> record.percent?.let { "${it.toInt()}%" }
            ?: DownloadText.stateLabel(DownloadState.DOWNLOADING).uppercase(locale)
        DownloadState.QUEUED -> if (record.waitingForNetwork) {
            DownloadText.waitingUnmetered().uppercase(locale)
        } else {
            DownloadText.stateLabel(DownloadState.QUEUED).uppercase(locale)
        }
        DownloadState.PAUSED -> DownloadText.stateLabel(DownloadState.PAUSED).uppercase(locale)
        DownloadState.FAILED -> DownloadText.actionRetry().uppercase(locale)
        DownloadState.DELETED -> DownloadText.downloadLabel().uppercase(locale)
    }
}

/** The gate's decision for one row, as the screens ask it. */
internal fun downloadGate(
    context: Context,
    stream: Stream?,
    isLiveChannel: Boolean,
    kidsProfile: Boolean = false,
    wrongEpisode: Boolean = false,
    knownBad: Boolean = false
) = com.kennyb1201.kbstream.data.download.DownloadGates.evaluate(
    stream = stream,
    isLiveChannel = isLiveChannel,
    online = DownloadsManager.isOnline(context),
    kidsProfile = kidsProfile,
    wrongEpisode = wrongEpisode,
    knownBad = knownBad
)

/**
 * Builds the target from the route's own title identity.
 *
 * [parentId] is what the player carries as `parent_id` for this title, which is
 * what makes a downloaded play land on the same watch-history row a streamed one
 * does. The screens pass the id they would hand `Screen.Player`.
 */
internal fun downloadTargetFor(
    parentId: String,
    parentType: String,
    title: String,
    qualityLabel: String,
    episodeLabel: String? = null,
    season: Int? = null,
    episode: Int? = null,
    posterUrl: String? = null,
    episodeStreamId: String? = null,
    runtimeMinutes: Int? = null,
    declaredSizeBytes: Long? = null
): DownloadTarget = DownloadTarget(
    parentType = parentType,
    parentId = parentId,
    title = title,
    episodeLabel = episodeLabel,
    season = season,
    episode = episode,
    posterUrl = posterUrl,
    qualityLabel = qualityLabel,
    episodeStreamId = episodeStreamId,
    runtimeMinutes = runtimeMinutes,
    declaredSizeBytes = declaredSizeBytes
)

/**
 * What a press on a Download action means, from wherever it was pressed - the
 * phone's streams menu today.
 *
 * A FAILED row's press is a RETRY, and a retry re-resolves the row through the
 * normal resolve path instead of retrying a URL that may be dead (spec §7);
 * every other press is a fresh enqueue.
 *
 * The press is acknowledged HERE, before the suspend work starts. Enqueueing is
 * not instant even for a URL row - a hash row resolves through TorBox first, and
 * every row probes its length - so a menu that only spoke when the manager
 * returned could sit silent for seconds and read as a press that did nothing.
 * The manager's own Toast still lands on completion (or on its refusal), so the
 * immediate notice is the acknowledgement and the second one is the outcome -
 * [retryDownload] is what speaks it on the retry side, for this menu and for the
 * Downloads screen alike.
 */
internal fun downloadPress(
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    stream: Stream,
    record: DownloadRecord?,
    target: DownloadTarget
) {
    // SourcePicker Batch B: the menu is omitted on kids, and this second gate
    // catches a profile switch between opening the menu and pressing a row.
    if (ProfileManager.activeProfile.value?.kidsMaxAge != null) {
        showPillToast(context.applicationContext, context.getString(R.string.streams_kids_download_blocked))
        return
    }
    val retrying = record?.state == DownloadState.FAILED
    showPillToast(
        context.applicationContext,
        if (retrying) DownloadText.retryingDownload() else DownloadText.preparingDownload()
    )
    scope.launch {
        if (record?.state == DownloadState.FAILED) {
            retryDownload(context, record)
        } else {
            startDownload(context, stream, target)
        }
    }
}

/**
 * Retries one download and says why when the retry is refused.
 *
 * The mirror of [startDownload] for the other press a download row offers, and
 * it exists because the two surfaces that offer a Retry have to answer the same
 * way: a retry re-resolves the row, so it can be refused for reasons the store
 * cannot show - offline ("Connect to download"), an unresolvable hash row, no
 * playable link, a record that is no longer listed - and a refusal that says
 * nothing is exactly the silence this feature can least afford. Only a REFUSAL
 * is announced: a retry that starts turns the row back into Queued, which the
 * list already shows.
 */
/** One single-flight gate per process for UI-triggered download actions (Batch C4). */
private val downloadActionGate = DownloadActionGate()

private fun enqueueGateKey(context: Context, stream: Stream, target: DownloadTarget): String {
    val profileId = ProfileStorage.activeProfileId(context.applicationContext)
    val identity = DownloadIdentity.key(
        profileId,
        DownloadIdentity.mediaKey(target.parentId, target.parentId),
        target.season,
        target.episode,
        DownloadIdentity.rowKey(stream)
    )
    return "enqueue:$identity"
}

internal suspend fun retryDownload(context: Context, record: DownloadRecord) {
    val key = "retry:${record.id}"
    if (!downloadActionGate.tryBegin(key)) return
    try {
        val result = DownloadsManager.retry(context.applicationContext, record.id)
        if (result is DownloadEnqueueResult.Refused) {
            showPillToast(
                context.applicationContext,
                DownloadText.refusalReason(result.reason)
            )
        }
    } finally {
        downloadActionGate.end(key)
    }
}

/**
 * Asks for a download and reports what happened, in the app's own voice.
 *
 * The suspend call is the manager's; this is only the message - a refusal is
 * always shown, because a press that silently does nothing is the failure this
 * feature can least afford (the viewer is standing in a spot with no signal and
 * needs to know why).
 */
internal suspend fun startDownload(
    context: Context,
    stream: Stream,
    target: DownloadTarget
) {
    val key = enqueueGateKey(context, stream, target)
    if (!downloadActionGate.tryBegin(key)) return
    try {
        val result = DownloadsManager.enqueue(context.applicationContext, stream, target)
        val message = when (result) {
            is DownloadEnqueueResult.Started -> DownloadText.downloadingQuality(target.qualityLabel)
            is DownloadEnqueueResult.Refused -> DownloadText.refusalReason(result.reason)
        }
        showPillToast(context.applicationContext, message)
    } finally {
        downloadActionGate.end(key)
    }
}

/**
 * Opens a downloaded title in the ExoPlayer engine.
 *
 * The launch is the ordinary playback launch with two additions:
 * [DownloadsManager.EXTRA_DOWNLOAD_ID], which tells the player to read the bytes
 * out of the download cache and to refuse the network entirely, and the title
 * metadata the player would have been given anyway - so resume rows, watch
 * history, scrobbling and the end-of-episode panels behave identically to a
 * streamed play (spec §6).
 *
 * `start_position_ms` is deliberately NOT set: the player's own
 * `PlaybackResume` reads the saved position from the same history row a streamed
 * play would have written, which is what makes pausing a download and reopening
 * it resume where it stopped, network or not.
 */
internal fun playDownloaded(context: Context, record: DownloadRecord) {
    when (DownloadsManager.playbackStatus(context, record.id)) {
        DownloadPlaybackStatus.PLAYABLE -> Unit

        DownloadPlaybackStatus.HIDDEN -> {
            // Above the active kids ceiling (or another profile's record): do
            // not mark good bytes missing; refuse honestly (B2/B4).
            showPillToast(
                context,
                context.getString(R.string.detail_kids_blocked),
                long = true
            )
            return
        }

        DownloadPlaybackStatus.UNAVAILABLE -> {
            // Batch D4: storage is away, not deleted. Never mark the record
            // missing; keep the bytes intact until the chosen location returns.
            showPillToast(
                context,
                DownloadText.failureReason(DownloadFailureCode.STORAGE_UNAVAILABLE)
                    ?: DownloadText.failureReason(DownloadFailureCode.INTERRUPTED).orEmpty(),
                long = true
            )
            return
        }

        DownloadPlaybackStatus.MISSING -> {
            // The bytes are gone - cleared storage, a partial delete. Say so and
            // offer the row a Re-download; never open a player that would fall back
            // to streaming, which is the one thing that would defeat the feature.
            DownloadsManager.markMissing(context, record.id)
            showPillToast(
                context,
                context.getString(R.string.downloads_missing_file),
                long = true
            )
            return
        }
    }
    // Play honors the profile's engine preference. Only ExoPlayer can read the
    // Media3 download cache; MPV and External are launched with the download
    // identity and refuse honestly before any network use, offering Exo-from-
    // download. Passing no source URL to those two is deliberate: even a missed
    // refusal must not become a silent streaming replay.
    val engine = PlayerEngine.selected(context)
    val target = when (engine) {
        AppPreferences.PLAYER_ENGINE_MPV -> MpvPlayerActivity::class.java
        AppPreferences.PLAYER_ENGINE_EXTERNAL -> ExternalPlayerActivity::class.java
        else -> NativePlayerActivity::class.java
    }
    val intent = Intent(context, target).apply {
        if (target == NativePlayerActivity::class.java) {
            putExtra("stream_url", record.sourceUrl)
        }
        putExtra(DownloadsManager.EXTRA_DOWNLOAD_ID, record.id)
        putExtra("parent_id", record.parentId)
        putExtra("parent_type", record.parentType)
        record.season?.let { putExtra("season", it) }
        record.episode?.let { putExtra("episode", it) }
        record.episodeStreamId?.let { putExtra("episode_stream_id", it) }
        record.episodeLabel?.let { putExtra("episode_title", it) }
        putExtra("item_name", record.title)
        record.posterUrl?.let { putExtra("item_poster", it) }
    }
    runCatching { context.startActivity(intent) }
        .onFailure { showPillToast(context, DownloadText.openFailed()) }
}

/** The one wording for a download whose bytes are gone, shared with the list. */
internal val DownloadMissingMessage: String
    get() = DownloadText.failureReason(DownloadFailureCode.MISSING)
        ?: DownloadText.failureReason(DownloadFailureCode.INTERRUPTED).orEmpty()

/**
 * The badge a downloaded title wears.
 *
 * Drawn as the accent plate rather than as another chip: a download is a
 * property of the title (it is here, offline), not a piece of its metadata, and
 * it has to read as such at a glance from across a phone.
 */
@Composable
internal fun DownloadedBadge(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.app_downloaded),
        color = KBOnAccent,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(KBAccent, KBShapePanel)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/**
 * One source row's Download action, as a chip.
 *
 * A chip, not a full-width button: the card's whole surface is already the tap
 * target for playing it, so the action needs its own small target. [label] is
 * the state's own word (see [downloadActionLabel]). The phone offers this in a
 * long-press menu now (see [downloadPlan]); this is the inline shape, kept for a
 * surface that wants the actions beside the row's text.
 */
@Composable
internal fun MobileDownloadAction(
    label: String,
    disabledReason: String?,
    onClick: () -> Unit
) {
    if (disabledReason != null) {
        // Disabled WITH its reason, the DRM case: the row still says Download is
        // a thing, and the reason is what the viewer needs to read. Not
        // offering the chip at all here would make a protected title look like
        // a bug (spec §5 - this is the one gate that must be learnable rather
        // than invisible).
        Text(
            text = stringResource(R.string.guide_grid_channel_line, label, disabledReason),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        return
    }
    MobileFilterChip(label = label, selected = false, onClick = onClick)
}

/**
 * The row auto-play would start, by auto-play's own rules.
 *
 * The picker asks this for its own auto-play start, deliberately through the
 * SAME call its downloadable rows are drawn from: the spec's rule is that a
 * download is the row auto-play would have played (spec §2.3, §4.2), and two
 * implementations of "what would auto-play pick" is exactly how the downloaded
 * row and the played row stop being the same row.
 */
internal fun autoplayPickFor(
    context: Context,
    sources: List<Stream>,
    season: Int?,
    episode: Int?,
    runtimeMinutes: Int?,
    /** The binge identity to continue, when the caller has one (spec C19). */
    binge: AutoplayPick.Binge = AutoplayPick.Binge(),
    /** The add-on behind each row, by identity; null when unknown. */
    addonOf: (Stream) -> String? = { null },
    /** The show, for the viewer's remembered pick (spec 2026-11-15). */
    parentId: String? = null,
    tmdbId: Int? = null,
    seasonCount: Int? = null,
    episodeContext: EpisodeMatch.Context? = null
): Stream? = AutoplayPick.pick(
    context = context,
    remaining = sources,
    season = season,
    episode = episode,
    runtimeMinutes = runtimeMinutes,
    binge = binge,
    addonOf = addonOf,
    // Read here rather than taken as a parameter, so the one phone entry point
    // cannot be called without it: a debrid row is never gated by the learned
    // bitrate ceiling (see DebridAddons.forDevice).
    debridAddons = DebridAddons.forDevice(context),
    parentId = parentId,
    tmdbId = tmdbId,
    seasonCount = seasonCount,
    episodeContext = episodeContext
)

/** The line under a download's title on the Downloads screen. */
internal fun downloadStatusLine(record: DownloadRecord): String =
    DownloadText.statusLine(record)

/** The colour a state's word is drawn in, so the list scans. */
internal fun downloadStateColor(record: DownloadRecord) = when (record.state) {
    DownloadState.FAILED -> KBAccentText
    DownloadState.DOWNLOADED -> KBAccentText
    else -> KBTextHi
}

/** The muted colour every secondary line on this feature's surfaces uses. */
internal val DownloadSecondaryColor = KBTextLo

/**
 * The word for a row that has no download yet.
 *
 * Sentence case because a menu row reads as a sentence (the chips that draw
 * this upper-case it themselves - see [MobileDownloadControl]).
 */
internal val DownloadLabel: String get() = DownloadText.downloadLabel()

/** Which press a [DownloadPlanRow] stands for. */
internal enum class DownloadActionKind { DOWNLOAD, PLAY, PAUSE, RESUME, DELETE, STATE }

/**
 * One row of the download state machine: what it says, whether it can be
 * pressed, and which action a press means.
 *
 * [reason] is only ever set on a disabled row, and is the words the viewer
 * needs to read (the DRM gate's, spec §5).
 */
internal data class DownloadPlanRow(
    val kind: DownloadActionKind,
    val label: String,
    val enabled: Boolean = true,
    val reason: String? = null
)

/**
 * The download state machine for one identity, as rows.
 *
 * Expressed as data rather than as a layout, because the phone now offers a
 * download from one surface and draws it two ways: the streams picker's
 * long-press menu reads these rows ([StreamsScreenMobile]), and
 * [MobileDownloadControl] keeps the chip rendering for a card that wants the
 * actions inline. Two copies of this `when` would be two chances to offer the
 * wrong press on a file that is not here, which is the failure this feature can
 * least afford.
 *
 * The states are closed, and mean exactly what [DownloadState] says:
 *
 *  - no record (or a DELETED one): **Download**;
 *  - QUEUED / DOWNLOADING: the state word (with its percentage when known)
 *    plus **Pause** and **Cancel download** - or the word alone on an [inert]
 *    surface (offline), where a cancel would offer to stop something that is
 *    waiting on the network the viewer does not have;
 *  - PAUSED: **Resume** plus **Cancel download**;
 *  - FAILED: **Retry** plus **Delete** (a retry, never a play: there are no
 *    bytes to play, and the retry re-resolves, spec §7);
 *  - DOWNLOADED: **Play downloaded** plus **Delete**.
 *
 * @param record this title's download, when there is one - and it is the whole
 *   state machine: null means nothing has been downloaded here yet.
 * @param idleLabel what to say when there is no record yet. [DownloadLabel] on
 *   a source row, and "Connect to download" where the device is offline.
 * @param disabledReason non-null for the one gate that shows a disabled row
 *   with its reason (DRM), so the gate stays learnable rather than hidden.
 * @param inert true on an offline surface, where a queued transfer is shown but
 *   its cancel is not offered.
 */
internal fun downloadPlan(
    record: DownloadRecord?,
    idleLabel: String,
    disabledReason: String?,
    inert: Boolean
): List<DownloadPlanRow> {
    if (disabledReason != null) {
        return listOf(
            DownloadPlanRow(
                kind = DownloadActionKind.DOWNLOAD,
                label = idleLabel,
                enabled = false,
                reason = disabledReason
            )
        )
    }
    if (record == null) {
        return listOf(DownloadPlanRow(DownloadActionKind.DOWNLOAD, idleLabel))
    }
    return when (record.state) {
        DownloadState.DOWNLOADED -> listOf(
            // The bytes are here: the primary press plays them, and the second
            // row is the way out of the download.
            DownloadPlanRow(DownloadActionKind.PLAY, DownloadText.actionPlayDownloaded()),
            DownloadPlanRow(DownloadActionKind.DELETE, DownloadText.actionDelete())
        )

        DownloadState.PAUSED -> listOf(
            DownloadPlanRow(DownloadActionKind.RESUME, DownloadText.actionResume()),
            DownloadPlanRow(DownloadActionKind.DELETE, DownloadText.actionCancelDownload())
        )

        DownloadState.FAILED -> listOf(
            DownloadPlanRow(DownloadActionKind.DOWNLOAD, DownloadText.actionRetry()),
            DownloadPlanRow(DownloadActionKind.DELETE, DownloadText.actionDelete())
        )

        DownloadState.QUEUED, DownloadState.DOWNLOADING -> buildList<DownloadPlanRow> {
            add(
                DownloadPlanRow(
                    kind = DownloadActionKind.STATE,
                    label = downloadStatusLine(record),
                    enabled = false
                )
            )
            if (!inert) {
                // Batch C3: a queued row can be paused too, not only one already
                // transferring.
                add(DownloadPlanRow(DownloadActionKind.PAUSE, DownloadText.actionPause()))
                add(DownloadPlanRow(DownloadActionKind.DELETE, DownloadText.actionCancelDownload()))
            }
        }

        DownloadState.DELETED -> listOf(DownloadPlanRow(DownloadActionKind.DOWNLOAD, idleLabel))
    }
}

/**
 * [downloadPlan] drawn as chips.
 *
 * Kept because the states are a policy and not a layout: a surface that draws
 * them beside a card (the streams row of an earlier build) gets the same rows
 * the long-press menu shows, in the chip shape the rest of the app uses. The
 * plan's labels arrive in sentence case and are upper-cased here, because that
 * is how a chip reads.
 */
@Composable
internal fun MobileDownloadControl(
    record: DownloadRecord?,
    idleLabel: String,
    disabledReason: String?,
    inert: Boolean,
    onDownload: () -> Unit,
    onPlay: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onPause: () -> Unit = {}
) {
    downloadPlan(record, idleLabel, disabledReason, inert).forEach { row ->
        when {
            row.kind == DownloadActionKind.STATE -> Text(
                text = row.label,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            row.reason != null -> MobileDownloadAction(
                label = row.label,
                disabledReason = row.reason,
                onClick = {}
            )

            else -> MobileFilterChip(
                label = row.label.uppercase(),
                selected = false,
                onClick = when (row.kind) {
                    DownloadActionKind.DOWNLOAD -> onDownload
                    DownloadActionKind.PLAY -> onPlay
                    DownloadActionKind.PAUSE -> onPause
                    DownloadActionKind.RESUME -> onResume
                    DownloadActionKind.DELETE -> onDelete
                    DownloadActionKind.STATE -> ({})
                }
            )
        }
    }
}
