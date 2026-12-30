package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.download.formatDownloadBytes
import java.time.Instant
import java.time.OffsetDateTime

/** Which account list an item came from (spec F1). */
internal enum class TorBoxItemKind(val fallbackChip: String) {
    TORRENT("Torrent"),
    WEB("Web");

    val chip: String
        get() = when (this) {
            TORRENT -> TorBoxCopy.text(R.string.torbox_item_chip_torrent, fallbackChip)
            WEB -> TorBoxCopy.text(R.string.torbox_item_chip_web, fallbackChip)
        }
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
    /** G3/G4: a duplicate names the existing item so the refusal is actionable. */
    data class Refused(
        val code: String,
        val existingName: String? = null,
        val existingId: Long? = null
    ) : TorBoxWriteResult
    data object Unknown : TorBoxWriteResult
}

internal object TorBoxManageRules {

    /** Combine torrents and web downloads newest first; zero dates keep input order. */
    fun items(
        torrents: List<TorBoxClient.CloudTorrent>,
        webDownloads: List<TorBoxClient.CloudWebDownload>
    ): List<TorBoxItem> {
        val all = torrents.distinctBy { it.id }.map { torrent ->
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
        } + webDownloads.distinctBy { it.id }.map { download ->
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
        val word = if (total == 1) {
            TorBoxCopy.text(R.string.torbox_manage_item_one, "item")
        } else {
            TorBoxCopy.text(R.string.torbox_manage_item_many, "items")
        }
        val totalText = formatCount(total)
        val shownText = formatCount(shown)
        val countPart = if (shown != total) {
            TorBoxCopy.text(
                R.string.torbox_manage_count_of,
                "$shownText of $totalText $word",
                shownText,
                totalText,
                word
            )
        } else {
            TorBoxCopy.text(
                R.string.torbox_manage_count_all,
                "$totalText $word",
                totalText,
                word
            )
        }
        val bytes = listedBytes(items)
        // G1: this is the sum of LISTED rows, never the account's storage quota.
        // F5: a zero byte total means TorBox sent no sizes, not real 0 bytes.
        val sizePart = if (bytes > 0L) {
            val size = formatDownloadBytes(bytes)
            TorBoxCopy.text(
                R.string.torbox_manage_listed_bytes,
                "listed $size",
                size
            )
        } else {
            TorBoxCopy.text(
                R.string.torbox_manage_listed_unknown,
                "listed size unknown"
            )
        }
        return TorBoxCopy.text(
            R.string.torbox_manage_header,
            "$countPart · $sizePart",
            countPart,
            sizePart
        )
    }

    /**
     * Bytes across the listed rows only. Negative/unknown sizes contribute
     * nothing and saturation keeps a very large account from wrapping the
     * signed Long into a negative total. This is not account storage usage.
     */
    fun listedBytes(items: List<TorBoxItem>): Long = items.fold(0L) { sum, item ->
        val size = item.size.coerceAtLeast(0L)
        if (size == 0L) sum else if (sum > Long.MAX_VALUE - size) Long.MAX_VALUE else sum + size
    }

    private fun formatCount(count: Int): String =
        java.text.NumberFormat.getIntegerInstance().format(count)

    fun stateLabel(item: TorBoxItem): String {
        if (item.complete) return TorBoxCopy.text(R.string.torbox_state_ready, "Ready")
        val word = item.state.trim().lowercase()
        if (word.contains("stall") || word.startsWith("failed") || word.contains("error")) {
            return TorBoxCopy.text(R.string.torbox_state_stalled, "Stalled")
        }
        if (word.contains("expir") || word.contains("missing")) {
            return TorBoxCopy.text(R.string.torbox_state_expired, "Expired")
        }
        val percent = (item.progress.coerceIn(0.0, 1.0) * 100).toInt()
        return TorBoxCopy.text(
            R.string.torbox_state_downloading,
            "Downloading $percent%",
            percent
        )
    }

    fun fileCountLabel(count: Int): String = if (count == 1) {
        TorBoxCopy.text(R.string.torbox_file_count_one, "1 file", 1)
    } else {
        TorBoxCopy.text(R.string.torbox_file_count_many, "$count files", count)
    }

    fun deleteConfirmBody(item: TorBoxItem): String {
        val files = fileCountLabel(item.fileCount)
        return TorBoxCopy.text(
            R.string.torbox_delete_confirm_body,
            "“${item.name}” and all $files in it will be removed " +
                "from your TorBox account. This affects every profile using this account " +
                "and can't be undone.",
            item.name,
            files
        )
    }

    fun deleteErrorLine(code: String): String =
        if (code == "UNKNOWN") {
            // D3: a delete that may have landed never invites a second press.
            TorBoxCopy.text(
                R.string.torbox_delete_error_confirm,
                "Couldn't confirm the delete — refresh to see what remains."
            )
        } else if (code == "STALE_ITEM") {
            // E2: the id was reused or the item changed; refresh instead.
            TorBoxCopy.text(
                R.string.torbox_delete_error_confirm,
                "Couldn't confirm the delete — refresh to see what remains."
            )
        } else {
            val safe = sanitizeCode(code)
            TorBoxCopy.text(
                R.string.torbox_delete_error_code,
                "Couldn't delete — TorBox said $safe. Try again.",
                safe
            )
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
        return TorBoxCopy.text(R.string.torbox_error_unknown, "unknown error")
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
