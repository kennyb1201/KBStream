package com.kennyb1201.kbstream.data.addon

import java.security.MessageDigest

/**
 * Stable, credential-free identity for one add-on install (Addons Batch A/B).
 *
 * The manifest URL is the install identity because two configs of one add-on
 * share a manifest id. The URL can carry a token, so it never goes into a
 * plaintext sync pref or Home arrangement key: every such key stores the
 * SHA-256 hex digest of the trimmed URL instead. The same function is used for
 * autoplay-pool keys and Home rail keys, so dual configs hash distinctly.
 */
object AddonIdentity {

    /** Normalised manifest URL used for comparison and hashing. */
    fun canonicalUrl(manifestUrl: String?): String =
        manifestUrl.orEmpty().trim()

    /** SHA-256 hex digest of the canonical manifest URL. */
    fun keyOf(manifestUrl: String?): String {
        val canonical = canonicalUrl(manifestUrl)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    /** True when a stored legacy key is a raw URL rather than a hash. */
    fun isLegacyUrlKey(key: String): Boolean {
        val value = key.trim()
        return value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)
    }

    /** Migrates a legacy raw-URL key to its hash; hashes and other keys pass through. */
    fun migrateStoredKey(key: String): String =
        if (isLegacyUrlKey(key)) keyOf(key) else key.trim()

    /** Migrates every line of a stored autoplay-key string. */
    fun migrateStoredList(stored: String?): List<String> =
        stored.orEmpty()
            .split("\n")
            .map { migrateStoredKey(it) }
            .filter { it.isNotEmpty() }
            .distinct()
}
