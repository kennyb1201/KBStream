package com.kennyb1201.kbstream.data.iptv

import java.util.Locale

/**
 * Batch F5: logo parity rules shared by TV and phone.
 *
 * Both forms paint the same initials plate for a missing or broken logo, use
 * the same EPG-icon fallback, and resolve relative logo URLs against the
 * playlist's own base URL at parse time. The Batch D1 auto-fetch fence still
 * runs on top (see [IptvUrlPolicy.autoFetchUrl]) — these helpers only decide
 * *which* URL a channel means, never whether an automatic fetch may hit it.
 */
object ChannelLogos {

    /** The same initials plate the TV guide has always drawn, shared with the phone. */
    fun initials(name: String?): String {
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val words = trimmed.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (words.size >= 2) {
            return words.take(2)
                .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                .joinToString("")
        }
        return words.first().take(2).uppercase(Locale.US)
    }

    /**
     * Resolve [raw] against [baseUrl] when it is relative (`logo.png`,
     * `/images/logo.png`, `//cdn.example/logo.png`). Absolute URLs pass through.
     * Non-http(s) values return null so the parser's allowlist stays intact.
     */
    fun resolveUrl(raw: String?, baseUrl: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val absoluteScheme = IptvUrlPolicy.schemeOf(value)
        if (absoluteScheme != null) {
            return value.takeIf {
                absoluteScheme == "http" || absoluteScheme == "https"
            }
        }
        if (value.startsWith("//")) {
            val scheme = IptvUrlPolicy.schemeOf(baseUrl) ?: return null
            if (scheme != "http" && scheme != "https") return null
            return "$scheme:$value"
        }
        val base = baseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val scheme = IptvUrlPolicy.schemeOf(base) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val withoutFragment = base.substringBefore('#')
        val withoutQuery = withoutFragment.substringBefore('?')
        return if (value.startsWith("/")) {
            val authorityEnd = withoutQuery.indexOf("://").let { if (it < 0) -1 else it + 3 }
            if (authorityEnd < 0) return null
            val pathStart = withoutQuery.indexOf('/', authorityEnd)
            val prefix = if (pathStart < 0) withoutQuery else withoutQuery.substring(0, pathStart)
            prefix + value
        } else {
            val cut = withoutQuery.lastIndexOf('/')
            if (cut < 0) return null
            withoutQuery.substring(0, cut + 1) + value
        }
    }

    /** The logo a channel paints: its own logo first, then its guide icon. */
    fun bestLogoUrl(channelLogo: String?, epgIcon: String?): String? =
        channelLogo?.trim()?.takeIf { it.isNotEmpty() }
            ?: epgIcon?.trim()?.takeIf { it.isNotEmpty() }
}
