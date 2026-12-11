package com.kennyb1201.kbstream.data.badges

import java.security.MessageDigest

/**
 * Badges already resolved for a row's text, per pack (spec 2026-12-11, F3).
 *
 * Why: the same title is fetched again and again - a refresh, a second episode
 * of the same pack-and-text shape, the same season from two add-ons - and every
 * fetch re-ran 171 regexes over its 40 rows. The batch compiled pack is cached
 * across fetches already (`cache=hit`, `loadMs=0` in the field paste); the
 * MATCH cost was not, and `matchMs=13110` was paid on each press.
 *
 * The key is the pack fingerprint plus a digest of the row's own candidate text,
 * and the value is that row's OWN badge list - never a group union, which is
 * built per list (see [BadgeSession.apply]). A different pack, another profile's
 * pack, or a row whose text changed misses.
 *
 * Bounded and process-lifetime: the report is taken from Settings after a Home
 * or picker visit, so the entry that matters is the one the last fetch made. A
 * miss is always correct; an eviction only costs the matching it would have
 * saved.
 */
internal object BadgeResultMemo {

    /** Enough for a deep season's rows across several packs. */
    const val MAX_ENTRIES = 1_024

    private val entries = object : LinkedHashMap<String, List<StreamBadge>>(
        64,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, List<StreamBadge>>
        ): Boolean = size > MAX_ENTRIES
    }

    /** The row's identity for the memo: a digest of its candidate text. */
    fun rowKey(candidates: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(candidates.joinToString("\u0000").toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    /** The badges [rowKey] resolved under [packKey], or null. */
    fun get(packKey: String, rowKey: String): List<StreamBadge>? =
        synchronized(entries) { entries["$packKey|$rowKey"] }

    /** Remembers one row's own badges. A blank pack key never memoizes. */
    fun put(packKey: String, rowKey: String, badges: List<StreamBadge>) {
        if (packKey.isBlank()) return
        synchronized(entries) { entries["$packKey|$rowKey"] = badges }
    }

    /** Tests only: an empty memo. */
    fun reset() {
        synchronized(entries) { entries.clear() }
    }
}
