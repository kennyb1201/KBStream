package com.kennyb1201.kbstream.data.badges

import com.kennyb1201.kbstream.data.addon.Stream

/**
 * The text one row offers a badge pack (spec 2026-12-14, F3).
 *
 * A pack filter is a regex over the stream's own words, so which fields are
 * handed to it decides every chip on the row. The matcher used to read four:
 * `name`, `title`, `description` and the whole `url`. A **hash row** - the
 * TorBox Instant shape, an infohash and no link - contributes no `url` at all,
 * so it offered the pack strictly LESS text than the same torrent's debrid row
 * does, and the release facts that live in `behaviorHints.filename` (where a
 * torrent add-on puts the file name) were never read. That is why Instant rows
 * showed Cached and nothing else while their URL twins showed quality and
 * language: the pass ran and found nothing to match.
 *
 * This is the ranker's own evidence list
 * ([com.kennyb1201.kbstream.domain.streamengine.StreamRanker]), so a chip can
 * never disagree with the verdict the ranker already reached about the same
 * row: name, title, description, the server's filename hint, and the LINK's
 * filename.
 *
 * The link contributes only its last path segment, decoded - never the host,
 * the directories or the query. The ranker refuses those for a reason it
 * records in full: an `en.` subdomain and a `?lang=en` token read as English
 * audio, a `cached` directory as availability, and both were scoring sinks.
 * A chip has to agree with the verdict, so it reads the same part.
 */
internal object BadgeCandidateText {

    /** The row's text, one entry per field, blanks dropped. */
    fun of(stream: Stream): List<String> = listOfNotNull(
        stream.name,
        stream.title,
        stream.description,
        stream.behaviorHints?.filename,
        linkFileName(stream.url)
    )
        .map { it.trim() }
        .filter { it.isNotBlank() }

    /**
     * The file name a link ends in, decoded, with the query and the fragment
     * dropped.
     *
     * Null when there is no file name to read: a row with no link at all (a
     * hash row), a link with no PATH - `https://en.example.com` has only a host,
     * and taking "the segment after the last slash" there hands the pack the
     * host itself, which is the `en.` sink this rule exists to close - and a
     * cloud reference, whose last segment is a file id and names no release.
     */
    private fun linkFileName(url: String?): String? {
        val value = url?.trim().orEmpty()
        if (value.isEmpty()) return null
        // The path may only be searched for AFTER the scheme's `://`, or the
        // first slash of `https://` would read as the start of one.
        val scheme = value.indexOf("://")
        val pathStart = value.indexOf('/', if (scheme >= 0) scheme + 3 else 0)
        if (pathStart < 0) return null
        val segment = value.substring(pathStart + 1)
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('/')
            .takeIf { it.isNotBlank() }
            ?: return null
        // The same decode the ranker does: `Some%20Film%201080p.mkv` must read
        // like the plain name the same add-on sends elsewhere.
        return runCatching { java.net.URLDecoder.decode(segment, "UTF-8") }
            .getOrDefault(segment)
    }
}
