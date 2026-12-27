package com.kennyb1201.kbstream.ui.search

import java.net.URLDecoder

/**
 * Share-target query extraction (Batch Q, fifth sweep).
 *
 * Receives shared text/URLs from other apps and turns them into a Search seed.
 * It never adds anything to Library without confirmation; that decision stays
 * with the viewer on the Search/Detail screen.
 */
object ShareTargetRules {
    private const val MAX_QUERY_LENGTH = 120

    fun extractQuery(text: CharSequence?, subject: CharSequence?): String? {
        val rawText = text?.toString()?.trim().orEmpty()
        val rawSubject = subject?.toString()?.trim().orEmpty()
        val url = Regex("https?://\\S+").find(rawText)?.value?.trimEnd('.', ',', ')')
        val candidate = when {
            rawSubject.isNotBlank() -> rawSubject
            url != null -> titleFromUrl(url)
            else -> rawText
        }.replace(Regex("\\s+"), " ").trim()
        return candidate.takeIf { it.isNotBlank() }?.take(MAX_QUERY_LENGTH)
    }

    /**
     * Batch G4: a shared http(s) URL that looks like an M3U playlist.
     *
     * The guide offers to add it as a source (draft, review before Apply)
     * instead of turning it into a Search seed. Ordinary links still return
     * null so they follow the existing share-to-search path.
     */
    fun playlistShareUrl(text: CharSequence?, subject: CharSequence?): String? {
        listOf(text, subject).forEach { source ->
            val raw = source?.toString().orEmpty()
            Regex("https?://\\S+").findAll(raw).forEach { match ->
                val url = match.value.trimEnd('.', ',', ')', ']', '}', '"', '\'')
                if (looksLikePlaylistUrl(url)) return url
            }
        }
        return null
    }

    private fun looksLikePlaylistUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val withoutFragment = lower.substringBefore('#')
        val path = withoutFragment.substringAfter("://", "")
            .substringBefore('?')
            .substringAfter('/', "")
        val query = withoutFragment.substringAfter('?', "")
        if (path.endsWith(".m3u") || path.endsWith(".m3u8")) return true
        return query.split('&', ';').any { part ->
            val key = part.substringBefore('=', "").trim()
            val value = part.substringAfter('=', "").trim()
            (key == "type" && value.contains("m3u")) ||
                (key == "output" && value.contains("m3u")) ||
                (key == "format" && value.contains("m3u"))
        }
    }

    private fun titleFromUrl(url: String): String {
        val path = url.substringAfter("://", "").substringAfter('/', "")
        val last = path.substringBefore('?').substringBefore('#').trimEnd('/')
        if (last.isBlank()) return url
        val decoded = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
        return decoded
            .replace('-', ' ')
            .replace('_', ' ')
            .replace(Regex("\\.(html?|php|aspx?)$"), "")
    }
}
