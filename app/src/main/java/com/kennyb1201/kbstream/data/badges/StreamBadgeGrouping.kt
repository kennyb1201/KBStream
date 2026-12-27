package com.kennyb1201.kbstream.data.badges

import com.kennyb1201.kbstream.data.addon.Stream

/**
 * Which badges a `behaviorHints.bingeGroup` earns (2026-12-06).
 *
 * A bingeGroup names one release across addons, but addons do not describe that
 * release the same way: one states the quality in its title line, another only
 * the host. Resolving each row on its own text therefore gave the same file two
 * different badge sets - and left the row whose line said nothing bare. Nuvio
 * shipped the same rule in 1.2.0-beta.5 as "match stream badges against
 * behaviorHints.bingeGroup".
 *
 * The rule is a UNION per group, not a first-wins pick: every row of the release
 * reads the same, and a fact one addon stated is not lost on the others. The
 * union is only ever built from patterns that matched a member's own text, so a
 * badge cannot appear on a release nobody described that way.
 *
 * A blank or missing group is not a group. Addons that all omit the hint are
 * unrelated sources, and pooling them would label every ungrouped row with every
 * badge on the list.
 *
 * Pure: [resolve] is the caller's matcher, so this file needs no Context, no
 * saved pack and no image loader, and the grouping arithmetic is covered by the
 * JVM suite.
 */
internal object StreamBadgeGrouping {

    /**
     * The union of every badge [resolve] returns for each member of a group, in
     * pack order and de-duplicated by [badgeKey].
     */
    fun badgesByBingeGroup(
        streams: List<Stream>,
        resolve: (Stream) -> List<StreamBadge>
    ): Map<String, List<StreamBadge>> {
        val groups = LinkedHashMap<String, LinkedHashMap<String, StreamBadge>>()
        streams.forEach { stream ->
            val group = groupKey(stream) ?: return@forEach
            val badges = groups.getOrPut(group) { LinkedHashMap() }
            resolve(stream).forEach { badge -> badges.putIfAbsent(badgeKey(badge), badge) }
        }
        return groups.mapValues { (_, badges) -> badges.values.toList() }
    }

    /**
     * The group a stream is filed under, or null when it names none.
     *
     * SourcePicker Batch G4: when a row has any structured identity (Batch A6:
     * add-on, hash, file index, URL), that identity is appended to the group
     * name. A quality/language/Cached-text badge therefore never transfers to a
     * different add-on or a different file that happens to reuse the same
     * add-on-controlled bingeGroup string. Rows with no structured fields keep
     * the historical group name so the release-union rule still applies to
     * plain fixtures.
     */
    fun groupKey(stream: Stream): String? {
        val base = stream.bingeGroup?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: return null
        val structured = !stream.sourceKey.isNullOrBlank() ||
            !stream.infoHash.isNullOrBlank() ||
            !stream.url.isNullOrBlank() ||
            stream.fileIdx != null ||
            !stream.addonKey.isNullOrBlank() ||
            !stream.addonName.isNullOrBlank()
        return if (structured) {
            "$base|${com.kennyb1201.kbstream.domain.streamengine.StreamKey.of(stream)}"
        } else {
            base
        }
    }

    /** One badge's identity: its art when it has any, else its name. */
    fun badgeKey(badge: StreamBadge): String =
        badge.imageURL.ifBlank { badge.name }.lowercase()
}
