package com.kennyb1201.kbstream.data.addon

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
        ?.let { return it }
    return ytId
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { id -> "https://www.youtube.com/watch?v=$id" }
}
