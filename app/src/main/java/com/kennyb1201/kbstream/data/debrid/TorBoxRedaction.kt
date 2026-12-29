package com.kennyb1201.kbstream.data.debrid

/**
 * Batch H2: the one scrubber used before TorBox text reaches a log or trace.
 *
 * Links can carry hoster tokens or the API key, magnet URIs carry hashes, and
 * exception messages can echo either. Names and titles are never logged at
 * all; this protects the remaining free-form text. The result is bounded and
 * keeps only counts, route names, status codes and outcome enums.
 */
internal object TorBoxRedaction {

    private val URL = Regex("""(?i)\b(?:https?|magnet):[^\s)\]}]+""")
    private val QUERY_SECRET = Regex("""(?i)\b(token|api[_-]?key|key|password|secret)=([^&\s]+)""")
    private val HASH = Regex("""\b[0-9a-fA-F]{32,64}\b""")
    private val BASE32 = Regex("""\b[A-Z2-7]{32,64}\b""")
    private val ID_PARAM = Regex("""(?i)\b(torrent_id|file_id|web_id|auth_id|id|file|torrent|web)\s*([#:=]?\s*)\d+\b""")
    private val FILE_NAME = Regex("""\b[^\s/]+\.(?:mkv|mp4|avi|mov|m4v|webm|ts|torrent|srt|ass|vtt|nfo|rar|zip)\b""", RegexOption.IGNORE_CASE)

    fun scrub(text: String?): String {
        if (text.isNullOrBlank()) return ""
        var out = text
        out = URL.replace(out, "[link]")
        out = QUERY_SECRET.replace(out, "$1=[redacted]")
        out = HASH.replace(out, "[hash]")
        out = BASE32.replace(out, "[hash]")
        out = FILE_NAME.replace(out, "[file]")
        out = ID_PARAM.replace(out) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}[id]"
        }
        return out.take(600)
    }
}
