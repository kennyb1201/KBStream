package com.kennyb1201.kbstream.data.badges

import com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges

/**
 * The player overlay's badge catch-up, as pure rules (spec 2026-12-11,
 * overlay badges, F1/F2).
 *
 * The press-of-Play resolve does not await the pack (F3 of the autoplay spec),
 * so the row a player receives can carry only the built-in Cached chip. The
 * overlay resolves that one row after playback starts. These are the decisions
 * that resolve makes, kept out of the activities so the JVM suite covers them:
 * whether a catch-up is needed at all, how the pack result and the Cached chip
 * are put together, and whether a late result still belongs to the source on
 * screen.
 */
internal object OverlayBadgeRules {

    /** True for the proven TorBox chip, the one badge no pack produced. */
    fun isCached(badge: StreamBadge): Boolean =
        badge.proven && badge.name.equals(TorBoxCachedBadges.BADGE_NAME, ignoreCase = true)

    /**
     * True when the row already carries a pack badge.
     *
     * A content test, not a path test: a manual pick whose chips were stripped
     * in handoff still gets the catch-up, and an autoplay pick that somehow
     * arrived with them does not pay for it twice.
     */
    fun hasPackBadges(badges: List<StreamBadge>): Boolean = badges.any { !isCached(it) }

    /**
     * The pack's badges, then exactly one Cached chip.
     *
     * The pack replaces a stream's badge list wholesale, so the resolve path
     * re-attaches Cached after it ([com.kennyb1201.kbstream.data.debrid.TorBoxCachedBadges.mark]
     * appends it there). The same order and the same "never twice" rule hold
     * here: pack chips first, and the incoming Cached chip kept - whether the
     * pack matched nothing, matched rows, or itself defines a chip named
     * Cached.
     */
    fun mergeWithCached(
        packBadges: List<StreamBadge>,
        incoming: List<StreamBadge>
    ): List<StreamBadge> {
        val cached = incoming.firstOrNull(::isCached)
        // A pack chip is never Cached, proven or otherwise: pack Cached is
        // dropped, and only the incoming proven chip can be carried.
        val pack = packBadges.filterNot {
            isCached(it) || it.name.equals(TorBoxCachedBadges.BADGE_NAME, ignoreCase = true)
        }
        return if (cached == null) pack else pack + cached
    }

    /**
     * Whether a catch-up that started for one source may still paint.
     *
     * Both halves are needed: the generation catches a source changed by a
     * path that keeps the same URL (a recovery to the same link, an engine
     * handoff), and the URL catches a stale result whose generation was never
     * bumped because its site did not adopt a source.
     *
     * [capturedUrl] is null for a row that has no link of its own - a hash row
     * (spec 2026-12-14, F2). Its catch-up is the one that matters most for
     * TorBox Instant, and it has no URL to compare, so the generation alone
     * decides: a result for a row the viewer has left is already caught by the
     * bump that leaving causes.
     */
    fun stillCurrent(
        capturedGeneration: Int,
        currentGeneration: Int,
        capturedUrl: String?,
        currentUrl: String?
    ): Boolean = capturedGeneration == currentGeneration &&
        (capturedUrl == null || currentUrl == capturedUrl)
}
