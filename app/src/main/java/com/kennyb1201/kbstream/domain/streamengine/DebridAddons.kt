package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.AddonIdentity
import com.kennyb1201.kbstream.data.addon.InstalledAddon

/**
 * SourcePicker Batch D4: debrid-addon capability is an explicit declaration on
 * the addon's own URL identity, never a prefix of its display name.
 *
 * Addons Batch B made the manifest URL the install identity. This object keys
 * the debrid capability by that identity ([AddonIdentity.keyOf]) and reads the
 * capability from the manifest's own declaration (`capabilities` containing
 * `debrid`, or `debrid: true`) or from a verified URL declaration. A display
 * name that merely starts with `AIOStreams…` or `Comet…` proves nothing: any
 * addon can call itself that, and a scraper addon could then promote its rows
 * and hold the autoplay window under false colours.
 */
internal object DebridAddons {

    const val CAPABILITY_DEBRID = "debrid"

    /**
     * Verified hosted instances of the debrid-first searchers. These are exact
     * hosts, not name prefixes: a spoof host such as `aiostreams.example` or a
     * display name such as "AIOStreams Spoof" never matches.
     */
    private val VERIFIED_HOSTS: Set<String> = setOf(
        "aiostreams.elfhosted.com",
        "comet.elfhosted.com",
        "mediafusion.elfhosted.com",
        "peerflix.elfhosted.com",
        "jackettio.elfhosted.com",
        "aiostreams.viren070.me",
        "comet.strem.io"
    )

    /** Verified hosted subdomains, matched on exact family label + trusted host. */
    private val VERIFIED_HOST_PATTERN = Regex(
        """^(?:[a-z0-9-]+\.)?(?:aiostreams|comet|mediafusion|peerflix|jackettio)\.elfhosted\.com$"""
    )

    /** Legacy report vocabulary; never used for tier or wait identity. */
    val KNOWN_DEBRID_ADDON_IDS: Set<String> = setOf(
        "aiostreams",
        "comet",
        "mediafusion",
        "peerflix",
        "jackettio"
    )

    /** True when a manifest or install explicitly declares debrid capability. */
    fun declaresDebrid(capabilities: Collection<String>?): Boolean =
        capabilities?.any { capability ->
            val key = SourceAddonPreference.normalize(capability)
            key == CAPABILITY_DEBRID ||
                key == "debridserved" ||
                key == "debridfirst" ||
                key == "torrents"
        } == true

    private fun hostOf(manifestUrl: String): String {
        val authority = manifestUrl.substringAfter("://", "").substringBefore('/')
        return authority.substringAfterLast('@').substringBefore(':').lowercase()
    }

    /** True when the manifest URL itself names a verified debrid-first host. */
    fun isVerifiedDebridUrl(manifestUrl: String?): Boolean {
        val url = manifestUrl?.trim().orEmpty()
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) return false
        val host = hostOf(url)
        if (host in VERIFIED_HOSTS) return true
        return VERIFIED_HOST_PATTERN.matches(host)
    }

    /** The URL identity of a debrid-capable install, or null when it declares none. */
    fun identityOf(manifestUrl: String?, capabilities: Collection<String>? = null): String? {
        if (manifestUrl.isNullOrBlank()) return null
        if (!declaresDebrid(capabilities) && !isVerifiedDebridUrl(manifestUrl)) return null
        return AddonIdentity.keyOf(manifestUrl)
    }

    fun identityOf(addon: InstalledAddon): String? =
        identityOf(addon.manifestUrl, addon.capabilities)

    /** True when this installed addon is debrid-capable by URL identity + declaration. */
    fun isDebridAddon(addon: InstalledAddon): Boolean = identityOf(addon) != null

    /**
     * The exact identity keys [StreamRanker] compares each stream's `addonKey`
     * against. Empty when no installed addon declares debrid capability.
     */
    fun declaredKeys(addons: List<InstalledAddon>): Set<String> =
        addons.mapNotNull { identityOf(it) }.toSet()

    /**
     * Legacy compatibility surface for callers that only hold URL/manifest
     * strings. Display names deliberately do not match: pass manifest URLs or
     * capability declarations.
     */
    fun isDebridCapable(vararg identities: String?): Boolean =
        identities.any { identity ->
            val value = identity?.trim().orEmpty()
            if (value.isEmpty()) return@any false
            declaresDebrid(listOf(value)) || isVerifiedDebridUrl(value)
        }

    /**
     * Verified URL identities for the known hosted instances, used only where
     * installed addons are not available. Not a name-based family set.
     */
    fun normalizedIds(): Set<String> =
        VERIFIED_HOSTS.map { host -> AddonIdentity.keyOf("https://$host/manifest.json") }.toSet()

    fun servedIds(hasAccount: Boolean): Set<String> =
        if (hasAccount) normalizedIds() else emptySet()

    /** Enabled installed addons that declare debrid capability, by URL identity. */
    fun forDevice(context: android.content.Context): Set<String> = runCatching {
        declaredKeys(
            com.kennyb1201.kbstream.data.addon.AddonManager
                .getInstance(context)
                .getEnabledAddons()
        )
    }.getOrDefault(emptySet())

    /**
     * Report vocabulary only. It never decides a tier or an autoplay hold; for
     * that use [identityOf]/[declaredKeys].
     */
    fun familyWord(identity: String?): String {
        if (identity.isNullOrBlank()) return "unknown"
        if (isVerifiedDebridUrl(identity) || declaresDebrid(listOf(identity))) {
            val label = if (isVerifiedDebridUrl(identity)) hostOf(identity) else identity
            val key = SourceAddonPreference.normalize(label)
            return when {
                key.startsWith("aiostreams") -> "aiostreams"
                key.startsWith("aios") -> "aios-instant"
                key.startsWith("comet") -> "comet"
                else -> "debrid-family"
            }
        }
        return "http"
    }
}
