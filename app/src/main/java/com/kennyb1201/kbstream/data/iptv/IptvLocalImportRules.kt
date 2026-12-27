package com.kennyb1201.kbstream.data.iptv

import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * Batch G4: the pure rules behind local-file import.
 *
 * A file picked from the device is one of two things - an M3U playlist or an
 * XMLTV guide - and it is stored under an app-private key that looks like a
 * URL only to the setup fields. The key never contains a credential and is
 * only ever produced here; user-typed file:/content:/intent: URLs remain
 * refused by [IptvUrlPolicy] and [IptvSetupRules].
 */
object IptvLocalImportRules {

    /** Upper bound for one picked file, read before any parsing. */
    const val MAX_IMPORT_BYTES: Long = 16L * 1024L * 1024L

    private const val PREFIX = "kbstream-local://"

    private val TOKEN_RE = Regex("[a-f0-9]{8,64}")

    enum class Kind(val segment: String) {
        PLAYLIST("playlist"),
        GUIDE("guide")
    }

    enum class FileImportError {
        UNREADABLE,
        INVALID,
        TOO_LARGE,
        NO_CHANNELS,
        SOURCE_LIMIT,
        DUPLICATE,
        NO_PICKER
    }

    fun isLocalKey(raw: String?): Boolean = kindOf(raw) != null

    fun isPlaylistKey(raw: String?): Boolean = kindOf(raw) == Kind.PLAYLIST

    fun isGuideKey(raw: String?): Boolean = kindOf(raw) == Kind.GUIDE

    fun kindOf(raw: String?): Kind? {
        val parts = keyParts(raw) ?: return null
        return when (parts.first) {
            Kind.PLAYLIST.segment -> Kind.PLAYLIST
            Kind.GUIDE.segment -> Kind.GUIDE
            else -> null
        }
    }

    fun tokenOf(raw: String?): String? = keyParts(raw)?.second

    /** The safe display label kept in the key's last segment. */
    fun displayNameOf(raw: String?): String? {
        val parts = keyParts(raw) ?: return null
        val name = sanitizeName(parts.third)
        return name.takeIf { it.isNotBlank() && it != "file" } ?: parts.second
    }

    fun labelOf(raw: String?): String = displayNameOf(raw).orEmpty()

    fun keyFor(kind: Kind, token: String, fileName: String?): String {
        val safeToken = token.trim().lowercase(Locale.US)
        val name = sanitizeName(fileName)
        return "$PREFIX${kind.segment}/$safeToken/$name"
    }

    /** File-system name for one stored local source. */
    fun fileId(kind: Kind, token: String): String =
        "${kind.segment}-${token.trim().lowercase(Locale.US)}.data"

    fun sanitizeName(fileName: String?): String {
        val base = fileName.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        val mapped = buildString {
            base.forEach { ch ->
                when {
                    ch.isLetterOrDigit() && ch.code < 128 -> append(ch)
                    ch == '.' || ch == '-' || ch == '_' -> append(ch)
                    else -> append('_')
                }
            }
        }
            .trim('_', '.')
            .take(48)
        return mapped.ifBlank { "file" }
    }

    /** Recognises an M3U playlist or XMLTV document from its first bytes. */
    fun detectKind(bytes: ByteArray): Kind? {
        if (bytes.isEmpty()) return null
        val text = decodeText(bytes)
        val trimmed = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (trimmed.isEmpty()) return null
        val firstLine = trimmed.lineSequence().firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
        if (firstLine.startsWith("#EXTM3U", ignoreCase = true) ||
            firstLine.startsWith("#EXTINF", ignoreCase = true)
        ) {
            return Kind.PLAYLIST
        }
        if (XMLTV_TV_RE.containsMatchIn(text.take(65_536))) return Kind.GUIDE
        return null
    }

    /**
     * Validates the picked bytes with the same M3U parser and URL policy a
     * network playlist gets, or checks that an XMLTV document carries channels.
     */
    fun validateContent(kind: Kind, bytes: ByteArray): FileImportError? {
        if (bytes.size.toLong() > MAX_IMPORT_BYTES) return FileImportError.TOO_LARGE
        if (bytes.isEmpty()) return FileImportError.INVALID
        return when (kind) {
            Kind.PLAYLIST -> {
                val parser = M3uParser()
                val parsed = runCatching {
                    parser.parse(ByteArrayInputStream(bytes))
                }.getOrNull() ?: return FileImportError.INVALID
                if (!parser.sawM3uMarker) return FileImportError.INVALID
                if (parsed.channels.isEmpty()) return FileImportError.NO_CHANNELS
                null
            }
            Kind.GUIDE -> {
                val text = decodeText(bytes)
                if (!XMLTV_TV_RE.containsMatchIn(text)) return FileImportError.INVALID
                if (!XMLTV_CHANNEL_RE.containsMatchIn(text)) return FileImportError.NO_CHANNELS
                null
            }
        }
    }

    private fun decodeText(bytes: ByteArray): String =
        String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")

    private fun keyParts(raw: String?): Triple<String, String, String>? {
        val value = raw?.trim().orEmpty()
        if (!value.startsWith(PREFIX, ignoreCase = true)) return null
        val rest = value.substring(PREFIX.length)
        val parts = rest.split('/')
        if (parts.size < 2) return null
        val segment = parts[0].lowercase(Locale.US)
        val token = parts[1].lowercase(Locale.US)
        if (!TOKEN_RE.matches(token)) return null
        val label = parts.drop(2).joinToString("/")
        return Triple(segment, token, label)
    }

    private val XMLTV_TV_RE = Regex("""<\s*(?:\w+:)?tv[\s>]""", RegexOption.IGNORE_CASE)
    private val XMLTV_CHANNEL_RE = Regex("""<\s*(?:\w+:)?channel[\s>]""", RegexOption.IGNORE_CASE)
}
