package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg

/**
 * Batch C6: manager universe truth. Membership sets are pruned to what the
 * current playlist still carries so counts stay honest and sync tombstones stop
 * carrying ghosts; manager rows also get a per-group painted-channel count.
 */
internal object GuideMembershipRules {

    fun pruneKeys(keys: Set<String>, validKeys: Set<String>): Set<String> =
        keys.filter { it in validKeys }.toSet()

    fun pruneList(keys: List<String>, validKeys: Set<String>): List<String> =
        keys.filter { it in validKeys }.distinct()

    fun pruneGroupLabels(groups: Set<String>, playlistGroups: Collection<String>): Set<String> {
        val live = playlistGroups.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return groups.filter { it in live }.toSet()
    }

    /** Channels painted in each playlist group (hidden channels already removed). */
    fun groupChannelCounts(channels: List<IptvChannelWithEpg>): Map<String, Int> {
        val out = HashMap<String, Int>()
        channels.forEach { item ->
            val group = item.channel.groupTitle?.trim().orEmpty()
            if (group.isNotEmpty()) out[group] = (out[group] ?: 0) + 1
        }
        return out
    }

    /** Valid membership keys for favorites/recents from the full playlist. */
    fun validChannelKeys(channels: List<IptvChannelWithEpg>): Set<String> =
        channels.mapTo(HashSet()) { item ->
            item.channel.id.ifBlank { item.channel.streamUrl }
        }
}
