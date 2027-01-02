package com.kennyb1201.kbstream.ui.streams

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.KidsStreamSanitizer
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.hostOfUrl
import com.kennyb1201.kbstream.data.download.DownloadGates
import com.kennyb1201.kbstream.data.player.HostFailureMemory
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.domain.streamengine.StreamKey
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.showPillToast
import com.kennyb1201.kbstream.ui.theme.KBStreamTheme
import com.kennyb1201.kbstream.ui.theme.KBTextHi

/**
 * SourcePicker Batch I: picker performance, row menu records and presentation
 * snapshot shared by TV, phone and both in-player pickers.
 *
 * Every piece here is either pure or a small Android side-effect helper so the
 * row menu on all three surfaces names the SAME pressed row (identity, heading,
 * Retry target) and the screens do not rebuild derived presentation on Main.
 */

/**
 * Per-load cache for progressive publishes (Batch I2): each arriving stream is
 * prepared once, not every merged row on every add-on arrival.
 */
internal class ProgressivePreparedCache {
    private val seen = java.util.IdentityHashMap<Stream, Boolean>()
    val prepared = mutableListOf<StreamRanker.Prepared>()

    fun fresh(merged: List<Stream>): List<Stream> = merged.filter { stream ->
        seen.put(stream, true) == null
    }
}

/**
 * Derived presentation computed once per publish off Main (Batch I2). The
 * screens read these values rather than recomputing episode context, notices
 * and lazy-list keys across every stream on every recomposition.
 */
internal data class PickerPresentation(
    val matchContext: EpisodeMatch.Context = EpisodeMatch.Context(),
    val mismatchNotice: String? = null,
    val ceilingNotice: String? = null,
    val rowKeys: List<String> = emptyList(),
    /** The published row count this snapshot was derived from. */
    val rowCount: Int = 0,
    /** Batch B1: the publish generation this snapshot was derived from. */
    val snapshotId: Long = 0L,
    /** Batch B1: the exact published list object this snapshot paired with. */
    val snapshotRows: List<Stream> = emptyList()
) {
    /** Pairing proof: same snapshot generation and exact current list, never row count alone. */
    fun matchesPairing(currentStreams: List<Stream>): Boolean =
        snapshotId > 0L && snapshotRows === currentStreams &&
            rowKeys.size == snapshotRows.size
}

internal data class SourceRowMenuRecord(
    val rowKey: String,
    val stream: Stream,
    val addonLabel: String?,
    val heading: String,
    val label: String,
    val isLiveChannel: Boolean,
    val kidsProfile: Boolean,
    val wrongEpisode: Boolean,
    val knownBad: Boolean
)

internal object SourceRowMenuRules {

    /** The pressed row's identity, never a title-level key. */
    fun rowKeyOf(stream: Stream): String = StreamKey.of(stream)

    fun recordOf(
        stream: Stream,
        addonLabel: String?,
        isLiveChannel: Boolean,
        kidsProfile: Boolean,
        season: Int? = null,
        episode: Int? = null,
        context: EpisodeMatch.Context? = null,
        preferredLanguage: String = "en"
    ): SourceRowMenuRecord {
        val rawLabel = StreamRanker.labelOf(stream)
        val rawHeading = stream.name?.takeIf { it.isNotBlank() } ?: rawLabel
        // F5/G5: every profile's SHOWN label/heading strips URL tokens (path
        // and query suffix included); kids still fail closed and drop the field.
        val label = if (kidsProfile) {
            Redaction.label(KidsStreamSanitizer.safeLabel(rawLabel, true).orEmpty())
        } else {
            Redaction.label(rawLabel)
        }
        val heading = if (kidsProfile) {
            Redaction.label(KidsStreamSanitizer.safeLabel(rawHeading, true).orEmpty())
                .ifBlank { label }
        } else {
            Redaction.label(rawHeading).ifBlank { label }
        }
        val safeAddon = if (kidsProfile) {
            addonLabel?.let { KidsStreamSanitizer.safeLabel(it, true) }
                ?.let { Redaction.label(it).takeIf { label -> label.isNotBlank() } }
        } else {
            addonLabel?.let { Redaction.label(it).takeIf { label -> label.isNotBlank() } }
        }
        val wrongEpisode = season != null && episode != null && context != null &&
            EpisodeMatch.isOtherEpisode(stream, season, episode, context)
        return SourceRowMenuRecord(
            rowKey = rowKeyOf(stream),
            stream = stream,
            addonLabel = safeAddon,
            heading = heading,
            label = label,
            isLiveChannel = isLiveChannel,
            kidsProfile = kidsProfile,
            wrongEpisode = wrongEpisode,
            knownBad = StreamRanker.isKnownBadStream(stream, preferredLanguage)
        )
    }

    /** Retry resolves the pressed row, not whichever row is now at its index. */
    fun retryTarget(record: SourceRowMenuRecord): Stream = record.stream

    /**
     * Whether a stored download record belongs to this source row (not just
     * the title/episode): a retry or state for another row's failed transfer
     * must never be painted on, or re-run from, the pressed row.
     */
    fun recordMatchesStream(record: com.kennyb1201.kbstream.data.download.DownloadRecord, stream: Stream): Boolean {
        val rowHash = stream.infoHash?.trim()?.lowercase().orEmpty()
        val recHash = record.infoHash?.trim()?.lowercase().orEmpty()
        if (rowHash.isNotEmpty() || recHash.isNotEmpty()) {
            return rowHash == recHash && record.fileIdx == stream.fileIdx
        }
        val rowUrl = stream.url?.trim().orEmpty()
        if (rowUrl.isNotEmpty() && record.sourceUrl.trim() == rowUrl) return true
        return record.sourceName == stream.name && record.sourceTitle == stream.title
    }

    fun isAllowedForDownload(
        record: SourceRowMenuRecord,
        online: Boolean
    ) = DownloadGates.evaluate(
        stream = record.stream,
        isLiveChannel = record.isLiveChannel,
        online = online,
        kidsProfile = record.kidsProfile,
        wrongEpisode = record.wrongEpisode,
        knownBad = record.knownBad
    )

    fun canCopyLink(record: SourceRowMenuRecord): Boolean =
        !record.kidsProfile && !record.isLiveChannel && !record.wrongEpisode &&
            !record.knownBad && record.stream.externalTargetUrl == null &&
            copyLinkText(record.stream) != null

    fun copyLinkText(stream: Stream): String? {
        val url = stream.url?.trim().orEmpty()
        if (url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true)
        ) {
            return url
        }
        val hash = stream.infoHash?.trim().orEmpty()
        return if (hash.isNotEmpty()) "magnet:?xt=urn:btih:$hash" else null
    }

    /** Marking dead feeds the same host-failure demotion the picker paints. */
    fun markDead(stream: Stream): Boolean {
        val host = hostOfUrl(stream.url.orEmpty()) ?: return false
        HostFailureMemory.noteFailure(host, "manual", SystemClock.elapsedRealtime())
        return true
    }

    /** Shown label for the pressed row, sanitized for every profile. */
    fun shownLabel(record: SourceRowMenuRecord): String =
        if (record.kidsProfile) {
            Redaction.label(KidsStreamSanitizer.safeLabel(record.label, true).orEmpty())
        } else {
            Redaction.label(record.label)
        }

    /** Dialog title for the pressed row: never a raw URL or blocked kids label. */
    fun shownHeading(record: SourceRowMenuRecord): String {
        val safe = if (record.kidsProfile) {
            Redaction.label(KidsStreamSanitizer.safeLabel(record.heading, true).orEmpty())
        } else {
            Redaction.label(record.heading)
        }
        return safe.ifBlank { shownLabel(record) }
    }

    fun detailsText(
        record: SourceRowMenuRecord,
        context: Context
    ): String {
        val localized = pickerLocalizedContext(context)
        val lines = mutableListOf<String>()
        record.addonLabel?.takeIf { it.isNotBlank() }?.let { addon ->
            val shown = if (record.kidsProfile) {
                // A blocked label is omitted, never painted raw as a fallback.
                KidsStreamSanitizer.safeLabel(addon, true)
                    ?.let { Redaction.label(it) }
                    ?.takeIf { it.isNotBlank() }
            } else {
                Redaction.label(addon).takeIf { it.isNotBlank() }
            }
            shown?.let { lines += it }
        }
        shownLabel(record).takeIf { it.isNotBlank() }?.let { lines += it }
        // Never print a URL/host/token in the details sheet (Diagnostics A
        // redaction depth): the painted description is sanitized for kids and
        // has any credential-bearing link removed on every profile.
        val described = Redaction.label(
            KidsStreamSanitizer.displayText(record.stream, record.kidsProfile, context)
        )
        if (described.isNotBlank()) lines += described
        if (record.isLiveChannel) lines += localized.getString(R.string.streams_live_tv)
        return lines.joinToString("\n")
    }
}

internal object SourceRowMenuActions {

    fun copyLink(context: Context, stream: Stream): Boolean {
        val text = SourceRowMenuRules.copyLinkText(stream) ?: return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("source", text))
        showPillToast(context, context.getString(R.string.public_lists_copied))
        return true
    }

    fun showDetails(context: Context, record: SourceRowMenuRecord) {
        val message = SourceRowMenuRules.detailsText(record, context)
        val dialog = android.app.Dialog(
            context,
            android.R.style.Theme_Translucent_NoTitleBar
        )
        val content = ComposeView(context)
        content.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    KBDialogPanel(title = SourceRowMenuRules.shownHeading(record), width = 520.dp) {
                        Text(
                            text = message,
                            color = KBTextHi,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(
                                12.dp,
                                Alignment.End
                            )
                        ) {
                            KBButton(
                                label = stringResource(R.string.action_close),
                                onClick = { dialog.dismiss() }
                            )
                        }
                    }
                }
            }
        }
        dialog.setContentView(content)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        dialog.window?.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
        dialog.show()
    }

    fun markDead(stream: Stream): Boolean = SourceRowMenuRules.markDead(stream)
}
