package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.badges.StreamBadge
import com.kennyb1201.kbstream.domain.streamengine.StreamDedup
import java.util.concurrent.ConcurrentHashMap

/**
 * SourcePicker Batch D1/D2: turns file-level TorBox truth into the one proven
 * "Cached" chip.
 *
 * A hash-level cached answer is not enough when the service returned the
 * torrent's file list: the requested file must be in the pack. The chip is
 * marked `proven` so a badge-pack chip can never mint or suppress it, and a
 * failed press demotes the claim for the rest of the session.
 */
internal object TorBoxCachedBadges {

    const val BADGE_NAME = "Cached"

    private val CACHED_BADGE = StreamBadge(
        name = BADGE_NAME,
        tagStyle = "filled",
        tagColor = "#2E3DBB6A",
        textColor = "#FF3DBB6A",
        borderColor = "#593DBB6A",
        proven = true
    )

    private val EPISODE = Regex("""(?i)\bS(\d{1,2})[ ._-]?E(\d{1,3})\b""")

    /**
     * Batch D (2027-01-01): a press failure demotes the Cached claim for a TTL,
     * not for the whole session. A transient CDN/create failure must not hide a
     * working source until the app process restarts.
     */
    const val DEMOTION_TTL_MS = 10 * 60_000L

    /** Keyed by torrent file (or torrent) -> expiry timestamp in ms. */
    private val demoted = ConcurrentHashMap<String, Long>()

    private fun demotionKey(stream: Stream): String? {
        val hash = StreamDedup.normalizeHash(stream.infoHash) ?: return null
        val file = stream.fileIdx?.let { "idx:$it" }
            ?: stream.behaviorHints?.filename?.trim()?.lowercase()
            ?: stream.title?.trim()?.lowercase()
            ?: ""
        return "$hash|$file"
    }

    fun notePressFailure(stream: Stream, nowMs: Long = System.currentTimeMillis()) {
        demotionKey(stream)?.let { demoted[it] = nowMs + DEMOTION_TTL_MS }
    }

    fun isDemoted(stream: Stream, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = demotionKey(stream) ?: return false
        val until = demoted[key] ?: return false
        if (nowMs >= until) {
            demoted.remove(key, until)
            return false
        }
        return true
    }

    fun clearSessionDemotions() {
        demoted.clear()
    }

    /** SourcePicker Batch F4: true only when this row carries the proven Cached chip. */
    fun isCachedProven(stream: Stream): Boolean =
        stream.badges.any { badge ->
            badge.proven && badge.name.equals(BADGE_NAME, ignoreCase = true)
        }

    private fun hasHash(stream: Stream, cachedHashes: Set<String>): Boolean {
        val hash = StreamDedup.normalizeHash(stream.infoHash) ?: return false
        if (hash in cachedHashes.map { it.trim().lowercase() }) return true
        // Cached sets may carry a base32 or hex spelling; compare normalized.
        return cachedHashes.any { raw ->
            val normalized = StreamDedup.normalizeHash(raw)
            normalized != null && normalized == hash
        }
    }

    private fun filesForHash(
        stream: Stream,
        filesByHash: Map<String, List<TorBoxCachedFile>>
    ): List<TorBoxCachedFile>? {
        val hash = StreamDedup.normalizeHash(stream.infoHash) ?: return null
        filesByHash[stream.infoHash?.trim()?.lowercase()]?.let { return it }
        filesByHash[hash]?.let { return it }
        return filesByHash.entries.firstOrNull { (raw, _) ->
            StreamDedup.normalizeHash(raw) == hash
        }?.value
    }

    /**
     * True when the requested file is present in [files]. A file list that does
     * not distinguish the requested file (no fileIdx, no episode, no filename,
     * one-file torrent) is read as present; a mismatch on any explicit signal
     * is absent.
     */
    fun filePresent(stream: Stream, files: List<TorBoxCachedFile>): Boolean {
        if (files.isEmpty()) return false
        val fileIdx = stream.fileIdx
        if (fileIdx != null) {
            return files.any { it.id == fileIdx } || (fileIdx in files.indices && files[fileIdx].id == fileIdx)
        }
        val episode = episodeOf(stream)
        val filename = stream.behaviorHints?.filename?.trim()?.lowercase()
        if (episode != null) {
            return files.any { file ->
                val declared = EPISODE.find(file.name)
                declared != null &&
                    declared.groupValues[1].toIntOrNull() == episode.first &&
                    declared.groupValues[2].toIntOrNull() == episode.second
            }
        }
        if (!filename.isNullOrBlank()) {
            val wanted = baseName(filename)
            if (files.any { baseName(it.name.lowercase()) == wanted || it.name.lowercase().contains(wanted) }) {
                return true
            }
            return false
        }
        val titleTokens = significantTokens(searchable(stream))
        if (titleTokens.isNotEmpty()) {
            return files.any { file ->
                val fileTokens = significantTokens(file.name)
                val name = baseName(file.name)
                val common = titleTokens.count { token -> token in fileTokens || name.contains(token) }
                val needed = if (titleTokens.size == 1) 1 else maxOf(2, (titleTokens.size + 1) / 2)
                common >= needed
            }
        }
        return files.size == 1
    }

    private fun episodeOf(stream: Stream): Pair<Int, Int>? {
        val text = searchable(stream)
        val match = EPISODE.find(text) ?: return null
        val season = match.groupValues[1].toIntOrNull() ?: return null
        val ep = match.groupValues[2].toIntOrNull() ?: return null
        return season to ep
    }

    private fun searchable(stream: Stream): String = listOfNotNull(
        stream.name,
        stream.title,
        stream.description,
        stream.behaviorHints?.filename
    ).joinToString(" ")

    private fun baseName(name: String): String {
        val clean = name.substringAfterLast('/').substringAfterLast('\\').lowercase().trim()
        return clean.substringBeforeLast('.').ifBlank { clean }
    }

    private fun significantTokens(text: String): Set<String> =
        Regex("""[a-z0-9]{3,}""").findAll(text.lowercase())
            .map { it.value }
            .filter { token ->
                token !in STOP_TOKENS &&
                    token.toIntOrNull() == null &&
                    token.length > 3
            }
            .toSet()

    private val STOP_TOKENS = setOf(
        "cached", "instant", "multi", "dual", "audio", "subs", "subtitle",
        "bluray", "webrip", "webdl", "hdtv", "remux", "proper", "repack",
        "1080", "2160", "720", "480", "hevc", "xvid", "x264", "x265", "h264", "h265"
    )

    private fun isCachedNamed(badge: StreamBadge): Boolean =
        badge.name.equals(BADGE_NAME, ignoreCase = true)

    fun mark(streams: List<Stream>, cachedHashes: Set<String>): List<Stream> =
        mark(
            streams,
            cachedHashes,
            TorBoxClient.knownCachedFiles(streams.map { it.infoHash })
        )

    /**
     * Returns [streams] with the proven Cached chip on every row whose file is
     * proven cached, and strips every unproven or demoted Cached chip (pack or
     * stale proven chip) so the chip is always file-level truth.
     */
    fun mark(
        streams: List<Stream>,
        cachedHashes: Set<String>,
        filesByHash: Map<String, List<TorBoxCachedFile>>
    ): List<Stream> {
        if (streams.isEmpty()) return streams
        if (cachedHashes.isEmpty() &&
            streams.none { it.badges.any(::isCachedNamed) || isDemoted(it) }
        ) {
            return streams
        }
        return streams.map { stream ->
            val withoutCached = stream.badges.filterNot(::isCachedNamed)
            val proven = hasHash(stream, cachedHashes) &&
                !isDemoted(stream) &&
                filesForHash(stream, filesByHash)?.let { filePresent(stream, it) } != false
            val badges = if (proven) withoutCached + CACHED_BADGE else withoutCached
            if (badges == stream.badges) stream else stream.copy(badges = badges)
        }
    }
}
