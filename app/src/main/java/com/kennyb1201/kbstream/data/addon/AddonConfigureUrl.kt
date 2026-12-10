package com.kennyb1201.kbstream.data.addon

/**
 * The page where an add-on is configured, derived from the address it was
 * installed with. 2026-12-10, Kenny: "a button that opens the configuration
 * page of the addons because the open url button doesnt take me to the
 * configuration like it should" — OPEN URL hands the manifest address to the
 * browser, and a manifest is JSON, so the viewer got a wall of text where they
 * expected their settings.
 *
 * Stremio add-ons serve the manifest at `<base>/manifest.json` and the settings
 * page at `<base>/configure`. The path between host and file is the add-on's
 * identity: AIOStreams, Comet, Torrentio and MediaFusion all keep an install
 * token there, so the prefix is carried over untouched and never rewritten.
 *
 * A query string is kept as well, for the same reason: some installs carry
 * their key that way, and dropping it would open a page with no account.
 * A fragment is dropped, because a manifest's fragment means nothing to a
 * page.
 *
 * Returns null when the address does not name a manifest file at all. A guessed
 * `/configure` on an add-on that serves none would open a 404 in the viewer's
 * face, so the caller draws no button in that case rather than a broken one.
 */
object AddonConfigureUrl {

    private const val HTTP = "http://"
    private const val HTTPS = "https://"

    /** What a manifest file's path may end in, longest first. */
    private val MANIFEST_TAILS = listOf("/manifest.json", "/manifest")

    /**
     * The configure page for [manifestUrl], or null when none can be named.
     *
     * Only http(s) addresses qualify: a `file://` or a relative address has no
     * page to open.
     */
    fun forManifest(manifestUrl: String?): String? {
        val trimmed = manifestUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (!lower.startsWith(HTTP) && !lower.startsWith(HTTPS)) return null

        val hashAt = trimmed.indexOf('#')
        val withoutFragment = if (hashAt >= 0) trimmed.substring(0, hashAt) else trimmed
        val queryAt = withoutFragment.indexOf('?')
        val path = if (queryAt >= 0) withoutFragment.substring(0, queryAt) else withoutFragment
        val query = if (queryAt >= 0) withoutFragment.substring(queryAt) else ""

        val pathLower = path.lowercase()
        val tail = MANIFEST_TAILS.firstOrNull { pathLower.endsWith(it) } ?: return null
        val base = path.dropLast(tail.length)

        // `https://host/manifest.json` leaves an empty base: `/configure` still
        // hangs off the host's root, so nothing has to be added to it.
        return base + "/configure" + query
    }
}
