package com.kennyb1201.kbstream.ui.player

/**
 * Which hosts have already refused this session, for the MPV recovery walk
 * (6918, F3).
 *
 * The field paste spent all three open-failure attempts on one CDN family:
 * `nexus-302.snam.tb-cdn.io`, then `nexus-296.snam.tb-cdn.io`, then a third
 * host that reported no reason. Those are the same service behind different
 * edge names, so "try the next source" walked a host that was already refusing
 * this device and never spent an attempt on the AIOStreams row that played.
 *
 * Counting is per REGISTRABLE DOMAIN rather than per exact host, because that is
 * the unit a CDN fails in: an edge name is an implementation detail, and two
 * edges of one service answer the same way. A different service still gets its
 * turn.
 *
 * Pure and session-scoped: the caller owns the map and drops it when playback
 * ends.
 */
object MpvHostTally {

    /** Open failures on one domain after which the rest of it is skipped. */
    const val FAILS_TO_END_HOST = 2

    /**
     * The part of [host] a service fails in: the last two labels, lowercased,
     * without a port (`nexus-302.snam.tb-cdn.io` -> `tb-cdn.io`).
     *
     * Two-label domains are returned whole. An IP literal is returned as it is:
     * every address of one box is its own service, and there is no suffix to
     * generalise to.
     */
    fun registrableDomain(host: String?): String? {
        val trimmed = host?.trim()?.lowercase()?.substringBefore(':')?.trimEnd('.') ?: return null
        if (trimmed.isEmpty()) return null
        if (trimmed.all { it.isDigit() || it == '.' }) return trimmed
        val labels = trimmed.split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return labels.joinToString(".")
        val lastTwo = labels.takeLast(2).joinToString(".")
        if (lastTwo in MULTI_LABEL_SUFFIXES && labels.size >= 3) {
            return labels.takeLast(3).joinToString(".")
        }
        return lastTwo
    }

    /** Public suffixes of two labels, so `x.co.uk` keeps three labels. */
    private val MULTI_LABEL_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk",
        "com.au", "net.au", "org.au",
        "co.nz", "co.jp", "ne.jp", "or.jp",
        "com.br", "com.mx", "com.tr", "com.sg", "com.hk",
        "co.kr", "co.in", "co.za", "com.ar"
    )
    }

    /**
     * Records one open failure on [host] and returns how many this domain now
     * has. A null or blank host is not counted: an unknown host is not evidence.
     */
    fun noteFailure(fails: MutableMap<String, Int>, host: String?): Int {
        val domain = registrableDomain(host) ?: return 0
        val next = (fails[domain] ?: 0) + 1
        fails[domain] = next
        return next
    }

    /** True when [host] belongs to a domain this session has already ended. */
    fun isEnded(fails: Map<String, Int>, host: String?): Boolean {
        val domain = registrableDomain(host) ?: return false
        return (fails[domain] ?: 0) >= FAILS_TO_END_HOST
    }
}
