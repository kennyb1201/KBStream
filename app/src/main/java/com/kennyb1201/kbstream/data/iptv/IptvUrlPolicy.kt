package com.kennyb1201.kbstream.data.iptv

import java.util.Locale

/**
 * Batch D1: the URL policy every IPTV surface shares.
 *
 * Sources (playlist / EPG) already warn-and-allow cleartext and private hosts
 * at add time (Batch C2). Channel streams, logos and catch-up URLs are stricter:
 * only the playable/asset schemes are accepted, and automatic fetches (logos,
 * grid previews and focus prefetch) never touch a private/LAN address. An
 * explicit tune or load may still reach a private address the viewer was warned
 * about.
 *
 * Pure JVM on purpose so both the parser and the Compose surfaces call the same
 * rules.
 */
object IptvUrlPolicy {

    enum class Kind { STREAM, LOGO, CATCHUP }

    /** Explicit tune/playlist-load schemes. No file/content/intent/data/javascript. */
    private val STREAM_SCHEMES = setOf("http", "https", "rtmp", "rtsp", "udp")

    /** Logo and catch-up URLs are only ever HTTP(S). */
    private val ASSET_SCHEMES = setOf("http", "https")

    private val WHITESPACE = Regex("""\s+""")

    fun schemeOf(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val marker = value.indexOf("://")
        if (marker <= 0) return null
        val scheme = value.substring(0, marker).trim().lowercase(Locale.US)
        if (scheme.isEmpty() || scheme.any { !it.isLetterOrDigit() && it != '+' && it != '-' && it != '.' }) {
            return null
        }
        return scheme
    }

    /** The host portion, with userinfo and port removed, lowercase. */
    fun hostOf(raw: String?): String {
        val value = raw?.trim().orEmpty()
        val scheme = schemeOf(value) ?: return ""
        val rest = value.substringAfter("://", "")
        val authority = rest.substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        if (authority.startsWith("[")) {
            return authority.substringAfter('[').substringBefore(']').lowercase(Locale.US)
        }
        return authority.substringBefore(':').trimEnd('.').lowercase(Locale.US)
    }

    /** True for localhost, LAN literals, link-local, CGNAT and .local names. */
    fun isPrivateOrLan(raw: String?): Boolean {
        val host = hostOf(raw)
        if (host.isBlank()) return false
        if (host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local", ignoreCase = true) ||
            host.endsWith(".lan", ignoreCase = true) ||
            host.endsWith(".home.arpa", ignoreCase = true)
        ) {
            return true
        }
        if (host == "::1" || host == "0:0:0:0:0:0:0:1") return true
        if (host.contains(':')) {
            return host.startsWith("fc") || host.startsWith("fd") ||
                host.startsWith("fe80") || host.startsWith("::ffff:127.") ||
                host.startsWith("::ffff:10.") || host.startsWith("::ffff:192.168.") ||
                host.startsWith("::ffff:172.")
        }
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 0 ||
            parts[0] == 10 ||
            parts[0] == 127 ||
            (parts[0] == 100 && parts[1] in 64..127) ||
            (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 172 && parts[1] in 16..31) ||
            (parts[0] == 169 && parts[1] == 254)
    }

    /** True when an https request redirects to http (a transport downgrade). */
    fun isDowngrade(originalUrl: String?, redirectTarget: String?): Boolean =
        schemeOf(originalUrl) == "https" && schemeOf(redirectTarget) == "http"

    fun allowsAssetUrl(raw: String?): Boolean = allowsScheme(raw, ASSET_SCHEMES)

    fun allowsStreamUrl(raw: String?): Boolean = allowsScheme(raw, STREAM_SCHEMES)

    fun allowsCatchupTemplate(raw: String?): Boolean = allowsScheme(raw, ASSET_SCHEMES)

    fun allowsCatchupUrl(raw: String?): Boolean = allowsScheme(raw, ASSET_SCHEMES)

    fun allowsScheme(raw: String?, allowed: Set<String>): Boolean {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.any { it.isWhitespace() }) return false
        val scheme = schemeOf(value) ?: return false
        if (scheme !in allowed) return false
        val rest = value.substringAfter("://", "")
        if (rest.isBlank()) return false
        if (scheme == "http" || scheme == "https") {
            val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
            if (authority.isBlank()) return false
            val host = hostOf(value)
            if (host.isBlank()) return false
            if (WHITESPACE.containsMatchIn(host)) return false
        }
        return true
    }

    /**
     * The URL an automatic fetch may use, or null when it must stay a
     * placeholder. Logos and preview streams pointed at LAN/private hosts are
     * always refused; explicit tuning has its own [allowsStreamUrl] gate.
     */
    fun autoFetchUrl(raw: String?, kind: Kind = Kind.LOGO): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val allowed = when (kind) {
            Kind.LOGO, Kind.CATCHUP -> allowsAssetUrl(value)
            Kind.STREAM -> allowsStreamUrl(value)
        }
        if (!allowed) return null
        if (isPrivateOrLan(value)) return null
        return value
    }

    fun allowsAutoFetch(raw: String?, kind: Kind = Kind.LOGO): Boolean =
        autoFetchUrl(raw, kind) != null
}

/** Raised before following an HTTPS-to-HTTP IPTV redirect so the failure is
 * surfaced as the existing insecure-connection warning, never followed. */
class IptvDowngradeRedirectException(val targetUrl: String) :
    java.io.IOException("IPTV redirect downgrades https to http")
