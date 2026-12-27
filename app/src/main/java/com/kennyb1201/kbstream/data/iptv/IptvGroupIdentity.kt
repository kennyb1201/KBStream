package com.kennyb1201.kbstream.data.iptv

import java.util.Locale

/**
 * Batch D4: one identity for a group label across TV, phone, hiding and sync.
 *
 * "Sports", "SPORTS" and "  Sports  " are one group; the chip and manager show
 * the first-seen display spelling. Blank-group channels belong to the special
 * Ungrouped group, which is hideable and reorderable like any playlist group.
 */
object IptvGroupIdentity {

    const val UNGROUPED_DISPLAY = "Ungrouped"
    const val UNGROUPED_IDENTITY = "ungrouped"

    const val ALL_IDENTITY = "all"
    const val RECENT_IDENTITY = "recent"
    const val FAVORITES_IDENTITY = "favorites"

    private val WHITESPACE = Regex("""\s+""")
    private val PINNED_IDENTITIES = setOf(ALL_IDENTITY, RECENT_IDENTITY, FAVORITES_IDENTITY)

    /** Trim and collapse runs of whitespace, preserving the first-seen case. */
    fun display(label: String?): String =
        label.orEmpty().trim().replace(WHITESPACE, " ")

    /** Case-folded, whitespace-collapsed identity. Blank labels map to Ungrouped. */
    fun identity(label: String?): String =
        display(label).lowercase(Locale.US).ifEmpty { UNGROUPED_IDENTITY }

    fun isUngrouped(label: String?): Boolean = identity(label) == UNGROUPED_IDENTITY

    fun hasLabel(label: String?): Boolean = display(label).isNotEmpty()

    fun isPinned(label: String?): Boolean = identity(label) in PINNED_IDENTITIES

    fun canonicalSet(labels: Iterable<String>): Set<String> =
        labels.mapTo(LinkedHashSet()) { identity(it) }

    /** Distinct live identities mapped to their first-seen display label. */
    fun firstSeen(titles: Iterable<String?>): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        titles.forEach { raw ->
            val ident = identity(raw)
            if (ident !in out) out[ident] = display(raw).ifEmpty { UNGROUPED_DISPLAY }
        }
        return out
    }
}
