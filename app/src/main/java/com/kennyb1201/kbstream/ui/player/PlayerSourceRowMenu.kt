package com.kennyb1201.kbstream.ui.player

import androidx.activity.ComponentActivity
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.download.DownloadGate
import com.kennyb1201.kbstream.data.download.DownloadIdentity
import com.kennyb1201.kbstream.data.download.DownloadRecord
import com.kennyb1201.kbstream.data.download.DownloadText
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.mobile.DownloadActionKind
import com.kennyb1201.kbstream.ui.mobile.downloadActionLabel
import com.kennyb1201.kbstream.ui.mobile.downloadFor
import com.kennyb1201.kbstream.ui.mobile.downloadPlan
import com.kennyb1201.kbstream.ui.mobile.downloadPress
import com.kennyb1201.kbstream.ui.mobile.downloadTargetFor
import com.kennyb1201.kbstream.ui.mobile.playDownloaded
import com.kennyb1201.kbstream.ui.streams.SourceRowMenuActions
import com.kennyb1201.kbstream.ui.streams.SourceRowMenuRules
import kotlinx.coroutines.CoroutineScope

/**
 * SourcePicker Batch I4: the in-player picker's long-press menu, shared by both
 * engines. The record is the pressed row's identity (heading, Retry, state), and
 * the download gate refuses live, kids, blank, external, wrong-episode and
 * known-bad rows.
 */
internal object PlayerSourceRowMenu {

    /** SourcePicker Batch I4: the row's painted download state, if any. */
    fun downloadStateFor(
        stream: Stream,
        records: List<DownloadRecord>,
        parentId: String,
        title: String,
        season: Int?,
        episode: Int?
    ): String? {
        val effectiveParentId = parentId.takeIf { it.isNotBlank() } ?: title
        val mediaKey = DownloadIdentity.mediaKey(effectiveParentId, effectiveParentId)
        return downloadFor(records, mediaKey, season, episode)
            ?.takeIf { SourceRowMenuRules.recordMatchesStream(it, stream) }
            ?.let { downloadActionLabel(it) }
    }

    fun show(
        activity: ComponentActivity,
        scope: CoroutineScope,
        menu: PickerEpisodeMenu,
        stream: Stream,
        addonLabel: String?,
        isLiveChannel: Boolean,
        isKids: Boolean,
        season: Int?,
        episode: Int?,
        runtimeMinutes: Int?,
        parentId: String,
        parentType: String,
        title: String,
        posterUrl: String?,
        episodeStreamId: String?,
        preferredLanguage: String,
        onRepaint: () -> Unit
    ) {
        val pressed = SourceRowMenuRules.recordOf(
            stream = stream,
            addonLabel = addonLabel,
            isLiveChannel = isLiveChannel,
            kidsProfile = isKids,
            season = season,
            episode = episode,
            context = EpisodeMatch.Context(runtimeMinutes = runtimeMinutes),
            preferredLanguage = preferredLanguage
        )
        val effectiveParentId = parentId.takeIf { it.isNotBlank() } ?: title
        val mediaKey = DownloadIdentity.mediaKey(effectiveParentId, effectiveParentId)
        val records = DownloadsManager.currentRecords()
        val stored = records.firstOrNull { record ->
            record.mediaKey == mediaKey &&
                record.season == season &&
                record.episode == episode &&
                SourceRowMenuRules.recordMatchesStream(record, stream)
        }
        val gate = SourceRowMenuRules.isAllowedForDownload(
            pressed,
            DownloadsManager.isOnline(activity)
        )
        val plan = when (gate) {
            DownloadGate.Hidden -> emptyList()
            is DownloadGate.Disabled -> downloadPlan(
                record = stored,
                idleLabel = DownloadText.downloadLabel(),
                disabledReason = DownloadText.gateReason(gate.reason),
                inert = false
            )
            DownloadGate.Offline -> downloadPlan(
                record = stored,
                idleLabel = DownloadText.gateOffline(),
                disabledReason = null,
                inert = true
            )
            is DownloadGate.Allowed -> downloadPlan(
                record = stored,
                idleLabel = DownloadText.downloadLabel(),
                disabledReason = null,
                inert = false
            )
        }
        val target = downloadTargetFor(
            parentId = effectiveParentId,
            parentType = parentType,
            title = title,
            qualityLabel = StreamRanker.labelOf(stream),
            episodeLabel = if (season != null && episode != null) {
                "S%02d · E%02d".format(season, episode)
            } else null,
            season = season,
            episode = episode,
            posterUrl = posterUrl,
            episodeStreamId = episodeStreamId,
            runtimeMinutes = runtimeMinutes,
            declaredSizeBytes = stream.behaviorHints?.videoSize
        )
        val actions = mutableListOf<PosterContextAction>()
        plan.forEach { item ->
            actions += PosterContextAction(
                description = item.reason,
                label = item.label,
                isDestructive = item.kind == DownloadActionKind.DELETE,
                isEnabled = item.enabled,
                onClick = {
                    when (item.kind) {
                        DownloadActionKind.DOWNLOAD -> downloadPress(
                            context = activity,
                            scope = scope,
                            stream = SourceRowMenuRules.retryTarget(pressed),
                            record = stored,
                            target = target
                        )
                        DownloadActionKind.PLAY -> stored?.let { playDownloaded(activity, it) }
                        DownloadActionKind.PAUSE -> stored?.let { DownloadsManager.pause(activity, it.id) }
                        DownloadActionKind.RESUME -> stored?.let { DownloadsManager.resume(activity, it.id) }
                        DownloadActionKind.DELETE -> stored?.let { DownloadsManager.delete(activity, it.id) }
                        DownloadActionKind.STATE -> Unit
                    }
                }
            )
        }
        actions += PosterContextAction(
            label = DownloadText.menuDetails(),
            onClick = { SourceRowMenuActions.showDetails(activity, pressed) }
        )
        if (SourceRowMenuRules.canCopyLink(pressed)) {
            actions += PosterContextAction(
                label = DownloadText.menuCopyLink(),
                onClick = { SourceRowMenuActions.copyLink(activity, pressed.stream) }
            )
        }
        actions += PosterContextAction(
            label = DownloadText.menuMarkDead(),
            onClick = {
                if (SourceRowMenuActions.markDead(pressed.stream)) onRepaint()
            }
        )
        menu.show(
            title = pressed.heading,
            subtitle = pressed.label.takeIf { it != pressed.heading },
            actions = actions
        )
    }
}
