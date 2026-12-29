package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.R
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale

/**
 * Copy and pure rules for adding a TorBox web download (spec F2).
 *
 * TorBox web downloads fetch from supported file hosters, not arbitrary direct
 * links. The link can carry a hoster token, so it is never logged or put in
 * diagnostics; only the refusal code and hoster-match flag are recorded.
 */
internal object TorBoxWebRules {

    val ROW_LABEL: String
        get() = TorBoxCopy.text(R.string.torbox_web_row_label, "Add a web download")

    val ROW_DESCRIPTION: String
        get() = TorBoxCopy.text(
            R.string.torbox_web_row_description,
            "Paste a file-host link and TorBox will fetch it to your cloud."
        )

    val NO_KEY_DESCRIPTION: String
        get() = TorBoxCopy.text(
            R.string.torbox_web_no_key,
            "Add a TorBox API key first."
        )

    val HINT: String
        get() = TorBoxCopy.text(
            R.string.torbox_web_hint,
            "Works with supported file hosts. TorBox checks the link when you add it."
        )

    val HOSTER_WARNING: String
        get() = TorBoxCopy.text(
            R.string.torbox_web_hoster_warning,
            "This host isn't on TorBox's supported list — it may be refused."
        )

    val SUCCESS_MESSAGE: String
        get() = TorBoxCopy.text(
            R.string.torbox_web_success,
            "Added — TorBox is fetching it. Find it under TorBox cloud files."
        )

    val TIMEOUT_MESSAGE: String
        get() = TorBoxCopy.text(
            R.string.torbox_web_timeout,
            "Couldn't confirm — check TorBox cloud files before adding it again."
        )

    const val MAX_LINK_LENGTH = 2048
    const val MAX_MAGNET_LENGTH = 4096
    const val MAX_TORRENT_FILE_BYTES = 5 * 1024 * 1024
    private const val MAX_PATTERN_LENGTH = 512
    private const val MAX_PATTERN_INPUT = 2048

    /** Disables Add until the field holds a syntactically valid http(s) URL. */
    fun isValidUrl(raw: String): Boolean {
        val value = raw.trim()
        if (value.isEmpty() || value.any { it.isWhitespace() }) return false
        if (value.length > MAX_LINK_LENGTH) return false
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        return !uri.host.isNullOrBlank()
    }

    fun isOverlong(raw: String): Boolean = raw.trim().length > MAX_LINK_LENGTH

    fun isMagnetOverlong(raw: String): Boolean =
        raw.trim().length > MAX_MAGNET_LENGTH

    /** G3: the filename a pasted link names, when it names one. */
    fun webDownloadNameFromLink(link: String): String? {
        val raw = runCatching { URI(link.trim()).rawPath }.getOrNull()?.trim().orEmpty()
        val encoded = raw.substringAfterLast('/').trim()
        if (encoded.isEmpty()) return null
        val decoded = runCatching { URLDecoder.decode(encoded, "UTF-8") }
            .getOrDefault(encoded)
            .trim()
        return decoded.takeIf { it.isNotEmpty() }
    }

    /** G3: an existing account web download matching the link's filename. */
    fun findExistingWebDownload(
        downloads: List<TorBoxClient.CloudWebDownload>,
        link: String
    ): TorBoxClient.CloudWebDownload? {
        val fileName = webDownloadNameFromLink(link) ?: return null
        return downloads.firstOrNull { download ->
            val existing = download.name.trim()
            existing.isNotEmpty() && (
                existing.equals(fileName, ignoreCase = true) ||
                    existing.contains(fileName, ignoreCase = true)
                )
        }
    }

    /** G4: an existing account torrent matching a validated v1 hash. */
    fun findExistingTorrent(
        torrents: List<TorBoxClient.CloudTorrent>,
        hash: String
    ): TorBoxClient.CloudTorrent? {
        val normalized = TorBoxResolve.normalizedHash(hash) ?: return null
        return torrents.firstOrNull { torrent ->
            TorBoxCloudRules.sameHash(torrent.hash, normalized) ||
                TorBoxResolve.normalizedHash(torrent.hash) == normalized
        }
    }

    /**
     * G4: reads the v1 infohash out of a bencoded .torrent file (SHA-1 of the
     * raw `info` dictionary) before anything is uploaded. Garbage bytes answer
     * null and are refused before a request.
     */
    fun torrentFileHash(bytes: ByteArray): String? {
        if (bytes.isEmpty() || bytes.size > MAX_TORRENT_FILE_BYTES) return null
        val span = bencodeInfoSpan(bytes) ?: return null
        val digest = runCatching {
            MessageDigest.getInstance("SHA-1")
                .digest(bytes.copyOfRange(span.first, span.second))
        }.getOrNull() ?: return null
        val hex = digest.joinToString("") { String.format(Locale.US, "%02x", it) }
        return TorBoxResolve.normalizedHash(hex)
    }

    /** True when the link matches one of TorBox's supported hoster patterns. */
    fun matchesHoster(patterns: List<String>, link: String): Boolean {
        if (link.length > MAX_PATTERN_INPUT) return false
        return patterns.any { pattern ->
            // G6: bounded patterns and bounded input; patterns that could
            // backtrack catastrophically are skipped.
            if (pattern.length > MAX_PATTERN_LENGTH) return@any false
            if (isUnsafePattern(pattern)) return@any false
            runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
                .getOrNull()
                ?.let { regex ->
                    runCatching { regex.containsMatchIn(link) }.getOrDefault(false)
                } ?: false
        }
    }

    // G3/G4/G6 copy debt landed in Batch H: every refusal branch now names a
    // string resource while keeping its English fallback for pure tests.
    fun refusalMessage(code: String, existingName: String? = null): String {
        val safeCode = TorBoxManageRules.sanitizeCode(code)
        return when (safeCode) {
            "ALREADY_PRESENT" -> if (!existingName.isNullOrBlank()) {
                TorBoxCopy.text(
                    R.string.torbox_web_already_named,
                    "Already present in your TorBox account: $existingName.",
                    existingName
                )
            } else {
                TorBoxCopy.text(
                    R.string.torbox_web_already,
                    "That item is already present in your TorBox account."
                )
            }
            "LINK_TOO_LONG" -> TorBoxCopy.text(
                R.string.torbox_web_link_too_long,
                "TorBox refused that link: it is too long (max $MAX_LINK_LENGTH characters).",
                MAX_LINK_LENGTH
            )
            "MAGNET_TOO_LONG" -> TorBoxCopy.text(
                R.string.torbox_web_magnet_too_long,
                "TorBox refused that magnet: it is too long (max $MAX_MAGNET_LENGTH characters).",
                MAX_MAGNET_LENGTH
            )
            "INVALID_HASH" -> TorBoxCopy.text(
                R.string.torbox_web_invalid_hash,
                "That magnet link doesn't carry a valid infohash."
            )
            "INVALID_TORRENT_FILE" -> TorBoxCopy.text(
                R.string.torbox_web_invalid_torrent,
                "That .torrent file couldn't be read (or is larger than 5 MB)."
            )
            "SLOT_LIMIT" -> TorBoxCopy.text(
                R.string.torbox_web_slot_limit,
                "TorBox refused that link: all active download slots are in use."
            )
            "STORAGE_FULL" -> TorBoxCopy.text(
                R.string.torbox_web_storage_full,
                "TorBox refused that link: your TorBox storage is full."
            )
            "BANDWIDTH_LIMIT" -> TorBoxCopy.text(
                R.string.torbox_web_bandwidth,
                "TorBox refused that link: your TorBox bandwidth allowance is used up."
            )
            "COOLDOWN_LIMIT" -> TorBoxCopy.text(
                R.string.torbox_web_cooldown,
                "TorBox refused that link: your TorBox account is cooling down."
            )
            "CHECK_FAILED" -> TorBoxCopy.text(
                R.string.torbox_web_check_failed,
                "TorBox couldn't check your cloud files, so nothing was added."
            )
            else -> TorBoxCopy.text(
                R.string.torbox_web_refused,
                "TorBox refused that link ($safeCode).",
                safeCode
            )
        }
    }

    /** G3/G4: a 5xx-after-accept re-check names what actually landed. */
    fun unconfirmedMessage(existingName: String? = null): String =
        if (!existingName.isNullOrBlank()) {
            TorBoxCopy.text(
                R.string.torbox_web_unconfirmed_named,
                "TorBox already has $existingName — couldn't confirm the response, so don't add it again.",
                existingName
            )
        } else {
            TIMEOUT_MESSAGE
        }

    fun diagnosticsMatch(patterns: List<String>?, link: String): String = when {
        patterns == null -> "-"
        patterns.isEmpty() -> "0"
        matchesHoster(patterns, link) -> "1"
        else -> "0"
    }

    // ── G6: bounded hoster regex screening ───────────────────────────────────

    private fun isUnsafePattern(pattern: String): Boolean {
        var i = 0
        while (i < pattern.length) {
            when (pattern[i]) {
                '\\' -> i += 2
                '[' -> i = skipCharClass(pattern, i)
                '(' -> {
                    val close = findGroupClose(pattern, i)
                    if (close < 0) return false
                    val rawBody = pattern.substring(i + 1, close)
                    val body = stripGroupPrefix(rawBody)
                    val after = close + 1
                    val quantified = after < pattern.length &&
                        (pattern[after] == '*' || pattern[after] == '+' ||
                            pattern[after] == '{')
                    if (quantified) {
                        if (body.contains('|')) return true
                        if (body.startsWith(".*") || body.startsWith(".+")) return true
                        if (!hasUnquantifiedAtom(body)) return true
                    }
                    if (isUnsafePattern(body)) return true
                    i = close + 1
                }
                else -> i++
            }
        }
        return false
    }

    private fun stripGroupPrefix(raw: String): String {
        val prefixes = listOf("?:", "?=", "?!", "?<=", "?<!", "?>")
        prefixes.firstOrNull { raw.startsWith(it) }?.let { return raw.removePrefix(it) }
        return raw
    }

    private fun hasUnquantifiedAtom(body: String): Boolean {
        var i = 0
        while (i < body.length) {
            var groupInner: String? = null
            when (body[i]) {
                '|', '^', '$' -> i++
                '\\' -> i = (i + 2).coerceAtMost(body.length)
                '[' -> i = skipCharClass(body, i)
                '(' -> {
                    val close = findGroupClose(body, i)
                    if (close < 0) {
                        i++
                    } else {
                        groupInner = stripGroupPrefix(body.substring(i + 1, close))
                        i = close + 1
                    }
                }
                else -> i++
            }
            var quantifier = false
            if (i < body.length) {
                when (body[i]) {
                    '*', '+', '?' -> {
                        quantifier = true
                        i++
                        if (i < body.length && body[i] == '?') i++
                    }
                    '{' -> {
                        val close = body.indexOf('}', i)
                        if (close > i) {
                            quantifier = true
                            i = close + 1
                            if (i < body.length && body[i] == '?') i++
                        }
                    }
                }
            }
            if (!quantifier) {
                // A group whose own body has no separator is still only
                // repeated material; it cannot make an outer repetition safe.
                if (groupInner != null && !hasUnquantifiedAtom(groupInner)) continue
                return true
            }
        }
        return false
    }

    private fun findGroupClose(pattern: String, open: Int): Int {
        var depth = 0
        var i = open
        while (i < pattern.length) {
            when (pattern[i]) {
                '\\' -> i += 2
                '[' -> i = skipCharClass(pattern, i)
                '(' -> {
                    depth++
                    i++
                }
                ')' -> {
                    depth--
                    if (depth == 0) return i
                    i++
                }
                else -> i++
            }
        }
        return -1
    }

    private fun skipCharClass(pattern: String, start: Int): Int {
        var i = start + 1
        if (i < pattern.length && pattern[i] == '^') i++
        if (i < pattern.length && pattern[i] == ']') i++
        while (i < pattern.length) {
            when (pattern[i]) {
                '\\' -> i += 2
                ']' -> return i + 1
                else -> i++
            }
        }
        return pattern.length
    }

    // ── G4: minimal bencode reader for .torrent files ────────────────────────

    private data class BString(val dataStart: Int, val end: Int, val text: String)

    private fun bStringSpan(data: ByteArray, start: Int): BString? {
        var i = start
        if (i >= data.size) return null
        var length = 0
        var digits = 0
        while (i < data.size) {
            val c = data[i].toInt().toChar()
            if (c !in '0'..'9') break
            length = length * 10 + (c - '0')
            digits++
            if (length > data.size || digits > 9) return null
            i++
        }
        if (digits == 0 || i >= data.size || data[i].toInt().toChar() != ':') return null
        val dataStart = i + 1
        val end = dataStart + length
        if (end > data.size) return null
        return BString(dataStart, end, String(data, dataStart, length, Charsets.UTF_8))
    }

    private fun bSkipValue(data: ByteArray, start: Int): Int? {
        if (start >= data.size) return null
        return when (data[start].toInt().toChar()) {
            'i' -> {
                var i = start + 1
                while (i < data.size && data[i].toInt().toChar() != 'e') i++
                if (i >= data.size) null else i + 1
            }
            'l' -> {
                var i = start + 1
                while (i < data.size) {
                    if (data[i].toInt().toChar() == 'e') return i + 1
                    i = bSkipValue(data, i) ?: return null
                }
                null
            }
            'd' -> {
                var i = start + 1
                while (i < data.size) {
                    if (data[i].toInt().toChar() == 'e') return i + 1
                    val key = bStringSpan(data, i) ?: return null
                    i = bSkipValue(data, key.end) ?: return null
                }
                null
            }
            in '0'..'9' -> bStringSpan(data, start)?.end
            else -> null
        }
    }

    private fun bencodeInfoSpan(data: ByteArray): Pair<Int, Int>? {
        if (data.isEmpty() || data[0].toInt().toChar() != 'd') return null
        var i = 1
        while (i < data.size) {
            if (data[i].toInt().toChar() == 'e') return null
            val key = bStringSpan(data, i) ?: return null
            i = key.end
            if (key.text == "info") {
                if (i >= data.size || data[i].toInt().toChar() != 'd') return null
                val end = bSkipValue(data, i) ?: return null
                return i to end
            }
            i = bSkipValue(data, i) ?: return null
        }
        return null
    }
}
