package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.download.formatDownloadBytes
import java.time.Instant
import java.time.OffsetDateTime

/** Which account list an item came from (spec F1). */
internal enum class TorBoxItemKind(val chip: String) {
    TORRENT("Torrent"),
    WEB("Web")
}

/** One row of the TorBox cloud management dialog. */
internal data class TorBoxItem(
    val kind: TorBoxItemKind,
    val id: Long,
    val name: String,
    val complete: Boolean,
    val progress: Double,
    val state: String,
    val size: Long,
    val files: List<TorBoxClient.CloudFile>,
    val hash: String = "",
    val createdAtMs: Long = 0L
) {
    val key: String get() = "${kind.name.lowercase()}:$id"
    val fileCount: Int get() = files.size
}

/** Result of one explicit write: no automatic retry. */
internal sealed interface TorBoxWriteResult {
    data object Ok : TorBoxWriteResult
    data class Refused(val code: String) : TorBoxWriteResult
    data object Unknown : TorBoxWriteResult
}

internal object TorBoxManageRules {

    /** Combine torrents and web downloads newest first; zero dates keep input order. */
    fun items(
        torrents: List<TorBoxClient.CloudTorrent>,
        webDownloads: List<TorBoxClient.CloudWebDownload>
    ): List<TorBoxItem> {
        val all = torrents.map { torrent ->
            TorBoxItem(
                kind = TorBoxItemKind.TORRENT,
                id = torrent.id,
                name = torrent.name,
                complete = torrent.complete,
                progress = torrent.progress,
                state = torrent.state,
                size = torrent.size,
                files = torrent.files,
                hash = torrent.hash,
                createdAtMs = torrent.createdAtMs
            )
        } + webDownloads.map { download ->
            TorBoxItem(
                kind = TorBoxItemKind.WEB,
                id = download.id,
                name = download.name,
                complete = download.complete,
                progress = download.progress,
                state = download.state,
                size = download.size,
                files = download.files,
                createdAtMs = download.createdAtMs
            )
        }
        return all.sortedByDescending { it.createdAtMs }
    }

    /**
     * `N items · X` (never a quota claim: bytes are the sum of listed item
     * sizes, not account usage). When [shown] differs from the total, the count
     * reads `N of TOTAL items`; bytes always describe all items.
     */
    fun header(items: List<TorBoxItem>, shown: Int = items.size): String {
        val total = items.size
        val word = if (total == 1) "item" else "items"
        val totalText = formatCount(total)
        val shownText = formatCount(shown)
        val countPart = if (shown != total) "$shownText of $totalText $word" else "$totalText $word"
        val bytes = items.sumOf { it.size }
        // G1: this is the sum of LISTED rows, never the account's storage quota.
        return "$countPart · listed ${formatDownloadBytes(bytes)}"
    }

    private fun formatCount(count: Int): String =
        java.text.NumberFormat.getIntegerInstance().format(count)

    fun stateLabel(item: TorBoxItem): String {
        if (item.complete) return "Ready"
        val word = item.state.trim().lowercase()
        if (word.contains("stall") || word.startsWith("failed") || word.contains("error")) {
            return "Stalled"
        }
        if (word.contains("expir") || word.contains("missing")) return "Expired"
        val percent = (item.progress.coerceIn(0.0, 1.0) * 100).toInt()
        return "Downloading $percent%"
    }

    fun fileCountLabel(count: Int): String = if (count == 1) "1 file" else "$count files"

    fun deleteConfirmBody(item: TorBoxItem): String =
        "“${item.name}” and all ${fileCountLabel(item.fileCount)} in it will be removed " +
            "from your TorBox account. This affects every profile using this account " +
            "and can't be undone."

    fun deleteErrorLine(code: String): String =
        if (code == "UNKNOWN") {
            // D3: a delete that may have landed never invites a second press.
            "Couldn't confirm the delete — refresh to see what remains."
        } else {
            "Couldn't delete — TorBox said ${sanitizeCode(code)}. Try again."
        }

    /** Documented delete body. `all` is never sent. */
    fun controlTorrentDeleteBody(torrentId: Long): String =
        "{\"torrent_id\":$torrentId,\"operation\":\"delete\"}"

    fun controlWebDeleteBody(webdlId: Long): String =
        "{\"webdl_id\":$webdlId,\"operation\":\"delete\"}"

    /** Keep only a short safe code from a server error, never prose. */
    fun sanitizeCode(raw: String?): String {
        val value = raw?.trim().orEmpty()
        if (value.matches(Regex("^[A-Z][A-Z0-9_]{1,39}$"))) return value
        if (value.matches(Regex("^HTTP [1-5][0-9]{2}$"))) return value.removePrefix("HTTP ")
        return "unknown error"
    }

    fun parseTimestamp(raw: String?): Long {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.equals("null", ignoreCase = true)) return 0L
        text.toLongOrNull()?.let { number ->
            return if (number < 10_000_000_000L) number * 1000L else number
        }
        runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()?.let { return it }
        return runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .getOrDefault(0L)
    }
}
