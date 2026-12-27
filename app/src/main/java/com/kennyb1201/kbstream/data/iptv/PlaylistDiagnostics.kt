package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.reporting.Redaction

/**
 * Batch H6: the playlist side of the diagnostics paste.
 *
 * Per playlist source: counts, status and age; the guide's freshness is printed
 * BESIDE it, never folded into one "stale" verdict, so "channels dead but guide
 * fresh" (or the reverse) is readable from one line. Hosts only - never a URL
 * path/query, never a channel name (Diagnostics A fence).
 */
internal data class PlaylistDiagSource(
    val host: String,
    val channels: Int,
    val outcome: String,
    val lineupAtMs: Long,
    val hasValidators: Boolean
)

internal object PlaylistDiagnostics {

    /** Host only, with no scheme/path/query; a malformed URL is reported as unknown. */
    fun hostLabel(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return "unknown"
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return "unknown"
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return "unknown"
        return host
    }

    /** Coarse age token: never / seconds / minutes / hours / days. */
    fun ageLabel(nowMs: Long, atMs: Long): String {
        if (atMs <= 0L) return "never"
        val age = (nowMs - atMs).coerceAtLeast(0L)
        return when {
            age < 60_000L -> "${age / 1_000L}s"
            age < 3_600_000L -> "${age / 60_000L}m"
            age < 86_400_000L -> "${age / 3_600_000L}h"
            else -> "${age / 86_400_000L}d"
        }
    }

    fun lines(
        sources: List<PlaylistDiagSource>,
        nowMs: Long,
        guideUpdatedAtMs: Long,
        guideAttemptAtMs: Long
    ): List<String> {
        val totalChannels = sources.sumOf { it.channels }
        val lineupAt = sources.map { it.lineupAtMs }.filter { it > 0L }.maxOrNull() ?: 0L
        val guideLine = "guideAge=${ageLabel(nowMs, guideUpdatedAtMs)}" +
            " guideAttemptAge=${ageLabel(nowMs, guideAttemptAtMs)}"
        val summary = "playlist: sources=${sources.size} totalChannels=$totalChannels" +
            " lineupAge=${ageLabel(nowMs, lineupAt)} $guideLine"
        val rows = sources.mapIndexed { index, source ->
            "playlist[${index + 1}]: host=${Redaction.text(source.host)}" +
                " channels=${source.channels}" +
                " status=${source.outcome.take(24)}" +
                " age=${ageLabel(nowMs, source.lineupAtMs)}" +
                " validators=${if (source.hasValidators) "yes" else "no"}" +
                " $guideLine"
        }
        return listOf(summary) + rows
    }
}
