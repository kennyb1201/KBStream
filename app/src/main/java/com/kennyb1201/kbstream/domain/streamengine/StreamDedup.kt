package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.addon.StreamProxyHeaders

/**
 * Collapses the same torrent file, or the same hash-less URL, into one row.
 *
 * SourcePicker Batch D5: the surviving row is the union of the twins' facts,
 * not just the first object. The first placed row keeps its identity and
 * placement, but a playable debrid URL, headers, audio URL, DRM, size or
 * instant claim found on a later twin is carried onto it. `fileIdx = null`
 * and `fileIdx = 0` are different choices; base32 and hex spellings of one
 * info hash are the same torrent; hash-less rows with one URL collapse and
 * carry every add-on attribution.
 */
internal object StreamDedup {

    fun collapse(streams: List<Stream>): List<Stream> {
        if (streams.size < 2) return streams
        val result = ArrayList<Stream>(streams.size)
        val slotByKey = HashMap<String, Int>()
        streams.forEachIndexed { index, stream ->
            val key = identityKey(stream)
            if (key == null) {
                result += stream
                return@forEachIndexed
            }
            val existingSlot = slotByKey[key]
            if (existingSlot == null) {
                slotByKey[key] = result.size
                result += stream
            } else {
                val survivor = result[existingSlot]
                // Attribution union is the required promise for a hash-less
                // same-URL collapse. Torrent twins keep the exact first row
                // when they have nothing new to contribute, preserving the
                // stable object identity the list relies on.
                val collectAttribution = !key.startsWith("h:")
                result[existingSlot] = merge(survivor, stream, collectAttribution)
            }
        }
        return result
    }

    /**
     * Identity of [stream], or null when it has neither a hash nor a URL and
     * therefore cannot collapse with another row.
     */
    private fun identityKey(stream: Stream): String? {
        val hash = normalizeHash(stream.infoHash)
        if (hash != null) {
            return "h:$hash:${stream.fileIdx?.toString() ?: "null"}"
        }
        val url = stream.url?.trim().orEmpty()
        if (url.isNotEmpty()) return "u:$url"
        return null
    }

    /**
     * Canonical hex spelling of an info hash. Base32 (32 chars, RFC 4648
     * alphabet) decodes to the same 20 bytes as the 40-char hex form.
     */
    internal fun normalizeHash(raw: String?): String? {
        val trimmed = raw?.trim()?.lowercase().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.length == 40 && trimmed.all { it in '0'..'9' || it in 'a'..'f' }) {
            return trimmed
        }
        val base32 = trimmed.trimEnd('=')
        if (base32.length == 32 && base32.all { it in 'a'..'z' || it in '2'..'7' }) {
            return runCatching { base32ToHex(base32) }.getOrNull() ?: trimmed
        }
        return trimmed
    }

    private fun base32ToHex(value: String): String? {
        val alphabet = "abcdefghijklmnopqrstuvwxyz234567"
        var buffer = 0L
        var bits = 0
        val bytes = ArrayList<Byte>(20)
        for (ch in value) {
            val digit = alphabet.indexOf(ch)
            if (digit < 0) return null
            buffer = (buffer shl 5) or digit.toLong()
            bits += 5
            while (bits >= 8) {
                bits -= 8
                bytes += ((buffer shr bits) and 0xffL).toByte()
            }
        }
        if (bytes.size != 20) return null
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun merge(survivor: Stream, twin: Stream, collectAttribution: Boolean): Stream {
        val survivorUrl = survivor.url?.takeIf { it.isNotBlank() }
        val twinUrl = twin.url?.takeIf { it.isNotBlank() }
        val url = when {
            survivorUrl == null -> twinUrl
            twinUrl == null -> survivorUrl
            isPlayableUrl(twinUrl) && isDebridUrl(twinUrl) &&
                !(isPlayableUrl(survivorUrl) && isDebridUrl(survivorUrl)) -> twinUrl
            !isPlayableUrl(survivorUrl) && isPlayableUrl(twinUrl) -> twinUrl
            else -> survivorUrl
        }
        // D4: when the twin's URL is the one grafted, keep the twin's identity
        // text so the grafted row's verdict is still the URL row's verdict.
        val graftedFromTwin = twinUrl != null && url == twinUrl && url != survivorUrl
        val headers = mergeMap(survivor.headers, twin.headers)
        val survivorProxy = survivor.behaviorHints?.proxyHeaders
        val twinProxy = twin.behaviorHints?.proxyHeaders
        val proxyRequest = mergeMap(survivorProxy?.request, twinProxy?.request)
        val proxyResponse = mergeMap(survivorProxy?.response, twinProxy?.response)
        val proxy = if (proxyRequest.isEmpty() && proxyResponse.isEmpty()) {
            null
        } else {
            StreamProxyHeaders(
                request = proxyRequest.takeIf { it.isNotEmpty() },
                response = proxyResponse.takeIf { it.isNotEmpty() }
            )
        }
        val sh = survivor.behaviorHints
        val th = twin.behaviorHints
        val hints = if (
            sh == null && th == null && proxy == null
        ) {
            null
        } else {
            StreamBehaviorHints(
                bingeGroup = sh?.bingeGroup?.takeIf { it.isNotBlank() }
                    ?: th?.bingeGroup?.takeIf { it.isNotBlank() },
                notWebReady = sh?.notWebReady ?: th?.notWebReady,
                filename = if (graftedFromTwin) {
                    th?.filename?.takeIf { it.isNotBlank() }
                } else {
                    sh?.filename?.takeIf { it.isNotBlank() }
                        ?: th?.filename?.takeIf { it.isNotBlank() }
                },
                videoSize = sh?.videoSize ?: th?.videoSize,
                proxyHeaders = proxy ?: sh?.proxyHeaders ?: th?.proxyHeaders
            )
        }
        val instantHint = when {
            StreamRanker.hasInstantHint(survivor.instantHint.orEmpty()) ||
                StreamRanker.hasInstantHint(searchable(survivor)) ->
                survivor.instantHint?.takeIf { StreamRanker.hasInstantHint(it) } ?: "instant"
            StreamRanker.hasInstantHint(twin.instantHint.orEmpty()) ||
                StreamRanker.hasInstantHint(searchable(twin)) ->
                twin.instantHint?.takeIf { StreamRanker.hasInstantHint(it) } ?: "instant"
            else -> null
        }
        val addonNames = if (collectAttribution) {
            val names = LinkedHashSet<String>()
            fun collect(row: Stream) {
                row.addonNames.forEach { if (it.isNotBlank()) names += it }
                val own = row.addonName?.takeIf { it.isNotBlank() }
                    ?: row.name?.takeIf { it.isNotBlank() }
                if (own != null) names += own
            }
            collect(survivor)
            collect(twin)
            names.toList()
        } else {
            emptyList()
        }
        return survivor.copy(
            name = if (graftedFromTwin && EpisodeMatch.declaredIn(twin.name) != null) {
                twin.name
            } else {
                survivor.name?.takeIf { it.isNotBlank() } ?: twin.name
            },
            title = if (graftedFromTwin) {
                twin.title?.takeIf { it.isNotBlank() }
            } else {
                survivor.title?.takeIf { it.isNotBlank() } ?: twin.title
            },
            description = if (graftedFromTwin) {
                twin.description?.takeIf { it.isNotBlank() }
            } else {
                survivor.description?.takeIf { it.isNotBlank() } ?: twin.description
            },
            url = url,
            audioUrl = survivor.audioUrl?.takeIf { it.isNotBlank() } ?: twin.audioUrl,
            behaviorHints = hints ?: survivor.behaviorHints,
            drm = survivor.drm ?: twin.drm,
            headers = headers.takeIf { it.isNotEmpty() } ?: survivor.headers,
            badges = if (survivor.badges.isNotEmpty()) survivor.badges else twin.badges,
            addonNames = addonNames.takeIf { it.size > 1 } ?: emptyList(),
            instantHint = instantHint,
            releaseYear = survivor.releaseYear ?: twin.releaseYear
        )
    }

    private fun searchable(stream: Stream): String = listOfNotNull(
        stream.name,
        stream.title,
        stream.description,
        stream.behaviorHints?.filename
    ).joinToString(" ")

    private fun isPlayableUrl(url: String): Boolean {
        val value = url.lowercase()
        return value.startsWith("http://") || value.startsWith("https://") ||
            value.startsWith("file://") || value.startsWith("rtmp://") ||
            value.startsWith("kbstream-torbox-cloud://") ||
            value.startsWith("kbstream-torbox-web://")
    }

    private fun isDebridUrl(url: String): Boolean =
        StreamRanker.isDebridServed(Stream(url = url))

    private fun mergeMap(
        first: Map<String, String>?,
        second: Map<String, String>?
    ): Map<String, String> {
        if (first.isNullOrEmpty()) return second.orEmpty()
        if (second.isNullOrEmpty()) return first
        return LinkedHashMap<String, String>(first.size + second.size).apply {
            putAll(first)
            second.forEach { (key, value) -> putIfAbsent(key, value) }
        }
    }
}
