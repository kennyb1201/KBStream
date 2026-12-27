package com.kennyb1201.kbstream.data.iptv

import org.json.JSONObject
import java.net.URI
import java.util.Locale

/**
 * Batch H4: playlist header policy.
 *
 * Providers increasingly gate streams on a Cookie or a #EXTHTTP block beside
 * the classic User-Agent / Referer / Origin lines. Every one of those values
 * arrives from an untrusted playlist, so it is cleaned and capped at PARSE
 * time - never handed raw to a player and discovered at tune. The same rules
 * own the redirect boundary: a header that belongs to the playlist host must
 * not follow a redirect to another origin.
 */
internal object IptvHeaderRules {

    const val MAX_NAME_LENGTH = 64
    const val MAX_VALUE_LENGTH = 1024
    const val MAX_HEADERS = 24

    /** Baseline request headers that may follow any redirect. */
    private val REDIRECT_SAFE = setOf(
        "user-agent",
        "accept",
        "accept-language",
        "accept-encoding",
        "range",
        "if-range"
    )

    /** Headers that must never be supplied by a playlist. */
    private val BLOCKED = setOf(
        "host",
        "content-length",
        "transfer-encoding",
        "connection",
        "upgrade",
        "te",
        "trailer",
        "proxy-authorization",
        "proxy-authenticate",
        "expect",
        "if-none-match",
        "if-modified-since",
        "range"
    )

    private val NAME_PATTERN = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")
    private val CONTROL = Regex("[\\u0000-\\u001F\\u007F]")

    /** Header names as the playlist spells them, normalized for lookup. */
    private val KNOWN_NAMES = mapOf(
        "http-user-agent" to "User-Agent",
        "user-agent" to "User-Agent",
        "http-referrer" to "Referer",
        "http-referer" to "Referer",
        "referrer" to "Referer",
        "referer" to "Referer",
        "origin" to "Origin",
        "cookie" to "Cookie",
        "http-cookie" to "Cookie"
    )

    /** Canonical name for a playlist header, or null when it is not safe. */
    fun canonicalName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_NAME_LENGTH) return null
        if (!NAME_PATTERN.matches(trimmed)) return null
        val lower = trimmed.lowercase(Locale.US)
        if (lower in BLOCKED) return null
        return KNOWN_NAMES[lower] ?: trimmed
    }

    /** A clean, capped value, or null when the value carries header breaks. */
    fun cleanValue(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (CONTROL.containsMatchIn(trimmed)) return null
        return if (trimmed.length > MAX_VALUE_LENGTH) trimmed.take(MAX_VALUE_LENGTH) else trimmed
    }

    /**
     * Adds [name]: [value] to [headers] only when both pass the parse policy.
     * Returns true when the header was kept.
     */
    fun put(headers: MutableMap<String, String>, name: String, value: String): Boolean {
        if (headers.size >= MAX_HEADERS) return false
        val canonical = canonicalName(name) ?: return false
        val clean = cleanValue(value) ?: return false
        headers[canonical] = clean
        return true
    }

    /** `#EXTVLCOPT` option key -> canonical HTTP header name, or null. */
    fun vlcOptionHeader(rawKey: String): String? {
        val key = rawKey.trim().lowercase(Locale.US)
        return KNOWN_NAMES[key]
    }

    /**
     * Parses a `#EXTHTTP:` body. Both the common JSON object form and a
     * simple `Name=Value` / `Name: Value` list are accepted; anything
     * malformed yields an empty map rather than a half-built header set.
     */
    fun parseExthttp(body: String): Map<String, String> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return emptyMap()
        val out = linkedMapOf<String, String>()
        if (trimmed.startsWith("{")) {
            runCatching {
                val json = JSONObject(trimmed)
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key, "")
                    if (out.size >= MAX_HEADERS) break
                    val canonical = canonicalName(key) ?: continue
                    val clean = cleanValue(value) ?: continue
                    out[canonical] = clean
                }
            }
            return out
        }
        val parts = trimmed.split('&', ';', '\n')
        parts.forEach { part ->
            if (out.size >= MAX_HEADERS) return@forEach
            val separator = when {
                '=' in part -> '='
                ':' in part -> ':'
                else -> return@forEach
            }
            val key = part.substringBefore(separator).trim()
            val value = part.substringAfter(separator).trim()
            val canonical = canonicalName(key) ?: return@forEach
            val clean = cleanValue(value) ?: return@forEach
            out[canonical] = clean
        }
        return out
    }

    /** True when both URLs name the same scheme, host and port. */
    fun sameOrigin(fromUrl: String, toUrl: String): Boolean = runCatching {
        val a = URI(fromUrl)
        val b = URI(toUrl)
        a.scheme.equals(b.scheme, ignoreCase = true) &&
            a.host.equals(b.host, ignoreCase = true) &&
            effectivePort(a) == effectivePort(b)
    }.getOrDefault(false)

    private fun effectivePort(uri: URI): Int {
        if (uri.port > 0) return uri.port
        return when (uri.scheme?.lowercase(Locale.US)) {
            "https" -> 443
            "http" -> 80
            else -> -1
        }
    }

    /**
     * Headers that may ride a redirect from [fromUrl] to [toUrl].
     *
     * Same origin keeps everything (including validators). Cross origin keeps
     * only the transport baseline: User-Agent and Accept* stay, while Cookie,
     * Authorization, Referer, Origin and every provider-specific header are
     * dropped so one host's credentials can never be sent to another.
     */
    fun headersAfterRedirect(
        fromUrl: String,
        toUrl: String,
        headers: List<Pair<String, String>>
    ): List<Pair<String, String>> {
        val cross = !sameOrigin(fromUrl, toUrl)
        if (!cross) return headers
        return headers.filter { (name, _) ->
            name.lowercase(Locale.US) in REDIRECT_SAFE
        }
    }
}
