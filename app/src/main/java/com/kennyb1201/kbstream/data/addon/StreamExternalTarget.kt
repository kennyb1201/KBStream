package com.kennyb1201.kbstream.data.addon

import java.net.URI

/**
 * The link a stream carries when it is not a file at all (2026-12-06).
 *
 * The Stremio stream spec allows a row to be a LINK rather than a playable
 * source: `externalUrl` (a page the viewer's browser or another app should
 * open - a YouTube video, a host's own page) or `ytId` (a YouTube video id).
 * This app modelled neither, so such a row was drawn in the picker and then
 * did nothing at all when pressed: the player's launch reads `stream.url`, and
 * a link-only row has none.
 *
 * The file wins whenever there is one. A row carrying both a playable
 * `url`/`infoHash` and an `externalUrl` is a file with a page beside it - the
 * player should still play it - so the link is only offered when the row has
 * nothing playable. That also keeps autoplay and the source fallback untouched:
 * they already skip rows with neither a url nor a hash.
 *
 * Batch B: the accessor only returns a link another app may actually be handed
 * (http/https with a host, or the YouTube arm with the id encoded). The raw
 * refusal is still detectable through [externalTargetRefusedOf] so the shell
 * can say so instead of swallowing the press.
 *
 * Pure, so the rule has a JVM test instead of living inside the shell's press
 * handler.
 */
internal fun externalTargetUrlOf(
    url: String?,
    infoHash: String?,
    externalUrl: String?,
    ytId: String?
): String? {
    if (!url.isNullOrBlank() || !infoHash.isNullOrBlank()) return null
    externalUrl
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { return allowedExternalTargetUrl(it) }
    return ytId
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { id -> "https://www.youtube.com/watch?v=${encodeYouTubeId(id)}" }
}

/**
 * The only external schemes the shell hands to Android's resolver: http and
 * https, with a host. `intent:`, `file:`, `javascript:` and every other scheme
 * are refused before an Intent is built.
 */
internal fun allowedExternalTargetUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val scheme = value.substringBefore(':', missingDelimiterValue = "").lowercase()
    if (scheme != "http" && scheme != "https") return null
    val uri = runCatching { URI(value) }.getOrNull() ?: return null
    val parsedScheme = uri.scheme?.lowercase()
    if (parsedScheme != "http" && parsedScheme != "https") return null
    if (uri.host.isNullOrBlank()) return null
    return value
}

/**
 * True when a row is a link row (no playable url/hash) whose link was refused
 * by the scheme allowlist. The shell paints the same refusal notice as an
 * unopenable link rather than falling through to the blank-url branch.
 */
internal fun externalTargetRefusedOf(
    url: String?,
    infoHash: String?,
    externalUrl: String?,
    ytId: String?
): Boolean {
    if (!url.isNullOrBlank() || !infoHash.isNullOrBlank()) return false
    val raw = externalUrl?.trim()?.takeIf { it.isNotEmpty() }
    if (raw != null) return allowedExternalTargetUrl(raw) == null
    return false
}

/** Property twin of [externalTargetRefusedOf] for call sites holding a row. */
internal val Stream.externalTargetRefused: Boolean
    get() = externalTargetRefusedOf(url, infoHash, externalUrl, ytId)

/**
 * Percent-encodes a YouTube id for the `v=` query value. Unreserved characters
 * stay readable; every reserved character (including `&`, `?`, `/`, `#`, `=`
 * and space) is UTF-8 percent-encoded so an add-on-supplied id cannot add or
 * change query parameters.
 */
internal fun encodeYouTubeId(id: String): String = buildString {
    val unreserved = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    id.toByteArray(Charsets.UTF_8).forEach { byte ->
        val value = byte.toInt() and 0xFF
        val ch = value.toChar()
        if (value < 128 && ch in unreserved) {
            append(ch)
        } else {
            append('%')
            append(String.format(java.util.Locale.US, "%02X", value))
        }
    }
}
