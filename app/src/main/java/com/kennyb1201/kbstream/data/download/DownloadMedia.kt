package com.kennyb1201.kbstream.data.download

import androidx.media3.exoplayer.offline.DownloadRequest
import java.net.URI

/**
 * Batch D (Downloads space and integrity): pure media, cache-key, and
 * completion-verification rules. Everything here is free of Android and
 * media3 types so the rules can be pinned by JVM tests.
 */
internal enum class ManifestKind { HLS, DASH, SMOOTH }

internal object DownloadMedia {

    const val MIME_HLS = "application/x-mpegURL"
    const val MIME_DASH = "application/dash+xml"
    const val MIME_SMOOTH = "application/vnd.ms-sstr+xml"

    private val ADAPTIVE_EXTENSIONS = listOf(".m3u8", ".mpd", ".ism/manifest", ".isml")

    private val GENERIC_BINARY_TYPES = setOf(
        "application/octet-stream",
        "binary/octet-stream",
        "application/x-download",
        "application/force-download",
        "application/mp4",
        "application/ogg",
        "application/x-matroska"
    )

    private val HLS_TYPES = setOf(
        "application/x-mpegurl",
        "application/vnd.apple.mpegurl",
        "audio/mpegurl",
        "audio/x-mpegurl",
        "application/vnd.apple.mpegurl.audio"
    )

    private val DASH_TYPES = setOf(
        "application/dash+xml",
        "application/xml+dash"
    )

    private val SMOOTH_TYPES = setOf(
        "application/vnd.ms-sstr+xml",
        "application/smil+xml"
    )

    fun normalizeContentType(contentType: String?): String? =
        contentType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotBlank() }

    fun isHlsType(contentType: String?): Boolean =
        normalizeContentType(contentType) in HLS_TYPES

    fun isDashType(contentType: String?): Boolean =
        normalizeContentType(contentType) in DASH_TYPES

    fun isSmoothType(contentType: String?): Boolean =
        normalizeContentType(contentType) in SMOOTH_TYPES

    fun isAdaptiveContentType(contentType: String?): Boolean {
        val type = normalizeContentType(contentType) ?: return false
        return type in HLS_TYPES || type in DASH_TYPES || type in SMOOTH_TYPES
    }

    fun isGenericContentType(contentType: String?): Boolean {
        val type = normalizeContentType(contentType) ?: return true
        return type in GENERIC_BINARY_TYPES
    }

    /**
     * Whether a response content type is safe to enqueue as a video/audio
     * download. A login page served as 200 text/html is not a download; a bare
     * octet-stream or a known manifest type is.
     */
    fun isAcceptableContentType(contentType: String?): Boolean {
        val type = normalizeContentType(contentType) ?: return true
        if (type.startsWith("text/")) return false
        if (type == "application/xhtml+xml" ||
            type == "application/json" ||
            type == "application/javascript" ||
            type == "application/zip"
        ) {
            return false
        }
        if (type.startsWith("video/") || type.startsWith("audio/")) return true
        return type in GENERIC_BINARY_TYPES ||
            type in HLS_TYPES ||
            type in DASH_TYPES ||
            type in SMOOTH_TYPES
    }

    /** True when a URL's own extension or declared MIME says adaptive. */
    fun isAdaptive(mimeType: String?, url: String): Boolean {
        if (isAdaptiveContentType(mimeType)) return true
        val lower = url.lowercase()
        return ADAPTIVE_EXTENSIONS.any { lower.contains(it) }
    }

    /** True when a URL's extension says adaptive, independent of the response. */
    fun hasAdaptiveExtension(url: String): Boolean {
        val lower = url.lowercase()
        return ADAPTIVE_EXTENSIONS.any { lower.contains(it) }
    }

    /** Detects a manifest signature from the first bytes of a response. */
    fun sniffManifest(bytes: ByteArray?): ManifestKind? {
        if (bytes == null || bytes.isEmpty()) return null
        val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (text.startsWith("#EXTM3U", ignoreCase = true)) return ManifestKind.HLS
        val upper = text.take(4096)
        if (upper.contains("<MPD", ignoreCase = true)) return ManifestKind.DASH
        if (upper.contains("<SmoothStreamingMedia", ignoreCase = true)) return ManifestKind.SMOOTH
        return null
    }

    /** True when the first bytes look like an HTML/XML login or error page. */
    fun looksLikeHtml(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.isEmpty()) return false
        val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .lowercase()
        return text.startsWith("<!doctype html") ||
            text.startsWith("<html") ||
            text.startsWith("<head") ||
            text.startsWith("<body") ||
            text.contains("<html")
    }

    fun looksLikeHtml(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
        return lower.startsWith("<!doctype html") ||
            lower.startsWith("<html") ||
            lower.startsWith("<head") ||
            lower.startsWith("<body") ||
            lower.contains("<html")
    }

    /** The canonical Media3 MIME type for a probed content response. */
    fun canonicalMimeType(contentType: String?, sniffed: ManifestKind?): String? = when (sniffed) {
        ManifestKind.HLS -> MIME_HLS
        ManifestKind.DASH -> MIME_DASH
        ManifestKind.SMOOTH -> MIME_SMOOTH
        null -> when {
            isHlsType(contentType) -> MIME_HLS
            isDashType(contentType) -> MIME_DASH
            isSmoothType(contentType) -> MIME_SMOOTH
            else -> normalizeContentType(contentType)
        }
    }

    fun mimeForManifest(kind: ManifestKind?): String? = when (kind) {
        ManifestKind.HLS -> MIME_HLS
        ManifestKind.DASH -> MIME_DASH
        ManifestKind.SMOOTH -> MIME_SMOOTH
        null -> null
    }

    /**
     * Pins the selected HLS rendition.
     *
     * A master playlist can carry several resolutions. Media3's adaptive
     * downloader takes a stream-key subset for tracks, not a resolution
     * choice, so the picked quality is pinned by selecting the matching
     * `#EXT-X-STREAM-INF` variant URI. A media playlist (no stream-inf) is
     * returned unchanged (null), and an unrecognised label keeps the master
     * unchanged rather than silently choosing a different quality.
     */
    fun pinHlsVariant(
        masterUrl: String,
        manifest: String?,
        qualityLabel: String
    ): String? {
        if (manifest.isNullOrBlank()) return null
        val targetHeight = requestedHeight(qualityLabel) ?: return null
        val lines = manifest.lines()
        val variants = ArrayList<Pair<Int, String>>()
        var pendingHeight: Int? = null
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                val resolution = Regex("""RESOLUTION=(\d+)[xX](\d+)""")
                    .find(line)
                pendingHeight = resolution?.groupValues?.getOrNull(2)?.toIntOrNull()
                continue
            }
            if (line.isEmpty() || line.startsWith("#")) continue
            if (pendingHeight != null) {
                variants += pendingHeight to line
                pendingHeight = null
            }
        }
        if (variants.isEmpty()) return null
        val chosen = variants.firstOrNull { it.first == targetHeight }
            ?: variants.filter { it.first <= targetHeight }.maxByOrNull { it.first }
            ?: variants.minByOrNull { it.first }
            ?: return null
        return runCatching {
            URI(masterUrl).resolve(chosen.second).toString()
        }.getOrNull() ?: chosen.second
    }

    private fun requestedHeight(qualityLabel: String): Int? {
        val lower = qualityLabel.lowercase()
        Regex("""\b(\d{3,4})[pi]\b""").find(lower)?.let { return it.groupValues[1].toIntOrNull() }
        if (Regex("""\b(4k|uhd)\b""").containsMatchIn(lower)) return 2160
        return null
    }
}

/**
 * Cache-key namespacing and at-rest URL scrubbing (Batch D3/D5).
 *
 * Every new download gets its own namespace prefix. Progressive downloads keep
 * their custom cache key (`id`) and adaptive downloads keep a null custom cache
 * key (Media3 requires that), while the per-request downloader/playback
 * CacheKeyFactory prefixes every resource or segment key with the download id.
 * Two downloads of one manifest therefore never share cached segments, and
 * deleting one cannot gut the other.
 *
 * Legacy records carry an empty namespace and keep their old key shape so
 * existing offline bytes stay reachable after the update.
 */
internal object DownloadCacheKeys {

    const val MARKER = "kbdl-ns-v1:"

    fun namespace(downloadId: String): String = "$MARKER$downloadId:"

    fun requestNamespace(request: DownloadRequest): String? = runCatching {
        val value = String(request.data, Charsets.UTF_8)
        value.takeIf { it.startsWith(MARKER) }
    }.getOrNull()

    /** Stable URL half of a cache key: signed query/fragment tokens never enter it. */
    fun stableBase(base: String): String = base.substringBefore('?').substringBefore('#')

    fun stripSecrets(url: String): String = stableBase(url)

    fun baseKey(record: DownloadRecord): String =
        record.customCacheKey?.takeIf { it.isNotBlank() } ?: record.sourceUrl

    fun manifestKey(record: DownloadRecord): String = keyFor(record, record.sourceUrl)

    fun primaryKey(record: DownloadRecord): String = keyFor(record, baseKey(record))

    /** Key for [base] in [record]'s namespace, or the legacy key when it predates D3. */
    fun keyFor(record: DownloadRecord, base: String): String =
        if (record.cacheNamespace.isBlank()) base
        else record.cacheNamespace + stableBase(base)

    fun belongsTo(record: DownloadRecord, key: String): Boolean =
        if (record.cacheNamespace.isBlank()) key == baseKey(record)
        else key.startsWith(record.cacheNamespace)

    fun keyForNamespace(namespace: String, base: String): String =
        namespace + stableBase(base)
}

/**
 * Evidence gathered from the cache at completion or play time. [verify] turns
 * it into one answer so "Downloaded" cannot be painted for a short, corrupted,
 * HTML, or playlist-only result (Batch D2).
 */
internal data class CompletionEvidence(
    val contentType: String?,
    val adaptive: Boolean,
    /** Declared media bytes, or <= 0 when no length was ever declared. */
    val declaredBytes: Long,
    val downloadedBytes: Long,
    /** Contiguously cached bytes from offset 0 for the primary resource. */
    val contiguousBytes: Long,
    /** All cached non-hole bytes under this download's keys. */
    val cachedBytes: Long,
    /** Cached keys other than the manifest/primary key. */
    val segmentKeys: Int,
    /** True when keys were found by this download's isolated namespace. */
    val isolatedNamespace: Boolean
)

internal data class CompletionVerification(
    val ok: Boolean,
    val reason: String? = null
)

internal object DownloadIntegrity {

    fun verify(evidence: CompletionEvidence): CompletionVerification {
        if (!DownloadMedia.isAcceptableContentType(evidence.contentType)) {
            return CompletionVerification(false, DownloadFailureCode.INCOMPLETE)
        }
        if (evidence.isolatedNamespace && evidence.cachedBytes <= 0L) {
            return CompletionVerification(false, DownloadFailureCode.INCOMPLETE)
        }
        if (evidence.adaptive) {
            if (evidence.isolatedNamespace && evidence.segmentKeys <= 0) {
                return CompletionVerification(false, DownloadFailureCode.INCOMPLETE)
            }
            if (!evidence.isolatedNamespace && evidence.contiguousBytes <= 0L &&
                evidence.cachedBytes <= 0L
            ) {
                return CompletionVerification(false, DownloadFailureCode.INCOMPLETE)
            }
            return CompletionVerification(true)
        }
        if (evidence.declaredBytes > 0L) {
            if (evidence.contiguousBytes < evidence.declaredBytes) {
                return CompletionVerification(false, DownloadFailureCode.INCOMPLETE)
            }
        } else {
            val expected = maxOf(evidence.downloadedBytes, 1L)
            if (evidence.contiguousBytes < expected) {
                return CompletionVerification(false, DownloadFailureCode.INCOMPLETE)
            }
        }
        return CompletionVerification(true)
    }
}
