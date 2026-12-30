package com.kennyb1201.kbstream.data.reporting

/**
 * What the Detail page's history-presence answer last did (Batch A, 2026-12-30).
 *
 * The tab default is decided from a tri-state presence answer: local read,
 * tracker legs (answered, failed or parked), the persisted cache row as a
 * fallback, the verdict, and the tab the page chose. Without a paste line a
 * field report could only say "it opened on Details/Episodes", not which leg
 * went quiet or whether the verdict was ever settled.
 *
 * Counts and outcomes only - never a title, an id or an episode.
 */
internal object DetailPresenceTrace {

    private val lock = Any()

    /** One entry per tracker leg, in the order the load reads them. */
    private val legs = LinkedHashMap<String, String>()

    private var local: String? = null
    private var cache: String? = null
    private var verdict: String? = null
    private var entry: String? = null
    private var tab: String? = null

    /** A new title owns the legs, local/cache evidence and verdict. */
    fun beginLoad() {
        synchronized(lock) {
            legs.clear()
            local = null
            cache = null
            verdict = null
        }
    }

    /** One leg's outcome: answered, failed, parked or skipped. */
    fun noteLeg(leg: String, outcome: String) {
        synchronized(lock) { legs[leg] = outcome }
    }

    /** Marks a configured leg pending if it has not reported yet. */
    fun ensureLeg(leg: String) {
        synchronized(lock) { if (!legs.containsKey(leg)) legs[leg] = "pending" }
    }

    fun noteLocal(read: Boolean) {
        synchronized(lock) { local = if (read) "read" else "pending" }
    }

    fun noteCache(evidence: Boolean?) {
        synchronized(lock) {
            cache = when (evidence) {
                true -> "some"
                false -> "none"
                null -> "unset"
            }
        }
    }

    fun noteVerdict(value: String) {
        synchronized(lock) { verdict = value }
    }

    fun noteEntry(value: String) {
        synchronized(lock) { entry = value }
    }

    fun noteTab(value: String) {
        synchronized(lock) { tab = value }
    }

    /**
     * `presence: local=read cache=unset simkl=failed trakt=failed bingecat=parked
     * anime=skipped | verdict=none entry=fresh tab=details`, or null before a
     * Detail page has read anything.
     */
    fun summary(): String? =
        synchronized(lock) {
            if (legs.isEmpty() && local == null && verdict == null) return null
            val legText =
                if (legs.isEmpty()) "no-legs"
                else legs.entries.joinToString(" ") { (leg, outcome) -> "$leg=$outcome" }
            val parts = buildList {
                add("presence:")
                add("local=${local ?: "pending"}")
                add("cache=${cache ?: "unset"}")
                addAll(legText.split(" "))
                verdict?.let { add("| verdict=$it") }
                entry?.let { add("entry=$it") }
                tab?.let { add("tab=$it") }
            }
            parts.joinToString(" ")
        }

    /** Clears the whole line (tests). */
    fun reset() {
        synchronized(lock) {
            legs.clear()
            local = null
            cache = null
            verdict = null
            entry = null
            tab = null
        }
    }
}
