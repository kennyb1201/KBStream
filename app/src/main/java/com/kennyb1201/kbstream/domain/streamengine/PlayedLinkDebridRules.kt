package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream

/**
 * Whether a remembered play may skip collection (spec 2026-12-11, F5).
 *
 * `PlayedLinkCache` replays a link that played in the last three hours without
 * resolving anything at all. That is the right price for a working link - except
 * when the remembered link is a plain HTTP row and the install has a
 * debrid-capable add-on: one HTTP play then replays HTTP for three hours on every
 * episode of the same target, with AIOStreams never asked. That is mechanism 5 of
 * the "autoplay is still only picking http" report, and it leaves no
 * `autoplay.start` line at all, so a paste cannot even name it.
 *
 * The rule: an HTTP-only remembered set is not replayed while a debrid-capable
 * add-on is installed - resolve fresh instead, where the debrid rows can be
 * collected and ranked. A remembered set that holds any debrid-class row replays
 * as before, and so does every set on an install with no debrid add-on.
 *
 * Pure, so the decision is a unit test rather than a guess about the device.
 */
internal object PlayedLinkDebridRules {

    /**
     * True when NO remembered source is debrid-class: no debrid host and no
     * completion tag in the row, and no debrid-family add-on named beside it.
     */
    fun httpOnly(sources: List<Stream>, addons: List<String?>): Boolean {
        if (sources.isEmpty()) return false
        return sources.withIndex().none { (index, row) ->
            StreamRanker.isDebridServed(row) ||
                DebridAddons.isDebridCapable(addons.getOrNull(index))
        }
    }

    /**
     * Whether this cached play must go through a fresh resolve instead of
     * replaying: an HTTP-only remembered set on an install that has a
     * debrid-capable add-on.
     */
    fun shouldResolveFresh(
        sources: List<Stream>,
        addons: List<String?>,
        debridInstalled: Boolean
    ): Boolean = debridInstalled && httpOnly(sources, addons)
}
