package com.kennyb1201.kbstream.data.iptv

/**
 * Registry of the channel lineup the player is currently working from, so
 * the CH+/CH− keys on a remote can zap between live channels without going
 * back through the guide. MainActivity refreshes it every time it launches
 * the player from the guide (single source of truth: the guide's own
 * filtered/ordered channel list).
 *
 * It carries every browsable GROUP as well as the one being browsed: the
 * in-player guide switches groups with LEFT/RIGHT (see
 * [offsetGroup]), and the group it lands on is then what UP/DOWN zaps
 * through - the same "the group you are browsing is what changes channels"
 * rule the guide screen's own chips follow.
 */
object LiveChannelZapRegistry {

    /**
     * Minimal channel descriptor — the full IptvChannel is not needed for
     * zapping, only what the player needs to start the next stream and show
     * the channel-info banner (EPG matching + identity).
     */
    data class ZapChannel(
        val channelId: String,
        val name: String,
        val streamUrl: String,
        val logoUrl: String?,
        val headers: Map<String, String> = emptyMap(),
        /** M3U channel number attribute, if the playlist provides one. */
        val chno: String? = null,
        /**
         * Guide channel id this M3U channel matched to — the exact key the
         * EPG program tables are queried with. Null = no guide match.
         */
        val epgChannelId: String? = null,
        /**
         * The guide source this channel's programs are stored under, when a
         * single one is known. Prefer [epgUrls] — a channel may be matched in
         * any configured source, and the player has to be able to ask about
         * all of them (see [epgUrls]).
         */
        val epgUrl: String? = null,
        /**
         * Every configured guide source URL, in the order the guide screen
         * resolves them (primary first, then extras).
         *
         * The player queries programs per source — the DAO resolves a source
         * by URL — so a channel whose guide lives in a SECONDARY source used
         * to read as "No guide data" in the player while the guide screen was
         * fully populated: the screen reads every source and merges, the
         * player asked only the primary. Empty means "no guide sources
         * published"; [epgUrl] is then used on its own.
         */
        val epgUrls: List<String> = emptyList(),
        /**
         * The channel's own guide identity, so a reader that holds no resolved
         * match yet (the in-player guide, opened before the guide screen's
         * matching finished) can resolve one itself against the imported
         * guide. The matching rules are the guide screen's; these are the same
         * candidates it feeds them - [providerChannelId] included, because a
         * playlist whose `tvg-id` is blank keeps its id in `channel-id`/`id`,
         * and the guide screen matches on it while a player that only had
         * `tvg-id` could not.
         */
        val tvgId: String? = null,
        val tvgName: String? = null,
        val providerChannelId: String? = null
    )

    /**
     * One browsable group of the guide ("All", "Favorites", "Recent", a
     * category…), in the guide screen's own order.
     */
    data class ZapGroup(
        val label: String,
        val channels: List<ZapChannel>
    )

    @Volatile
    private var channels: List<ZapChannel> = emptyList()

    /**
     * ``channelId -> first index`` for [channels], rebuilt whenever the active
     * group changes.
     *
     * Identity lookups used to be a linear scan of the lineup, and the lineup
     * is a whole IPTV group - tens of thousands of entries is ordinary, and the
     * in-player guide's open path asks for one on the main thread. On a slow TV
     * box that scan was long enough to hold input dispatch past the ANR window:
     * Sentry caught the main thread inside [indexOfChannel] with the guide's
     * long-press opener above it (ANDROID-Z, onn. 4K Plus). The scan is now paid
     * once, when the group is published, so a lookup is a map read.
     */
    @Volatile
    private var channelIndex: Map<String, Int> = emptyMap()

    /**
     * ``streamUrl -> first index``, built alongside [channelIndex] for the same
     * reason: it is the fallback identity when the launch id is not in the
     * lineup, so it sits on the same main-thread path.
     */
    @Volatile
    private var streamUrlIndex: Map<String, Int> = emptyMap()

    /**
     * The lineup's channel-number attributes, in lineup order, built alongside
     * the two indexes above.
     *
     * [ChannelNumberEntry.target] needs the whole list (not a map: a typed
     * number resolves by position and normalization, not by exact key), and it
     * runs on the main thread from the player's typed-number tune. Mapping
     * `channels.map { it.chno }` per commit rebuilt that list on every digit
     * commit, which is the same tens-of-thousands-entry main-thread scan the
     * indexes above exist to remove.
     */
    @Volatile
    private var channelNumbers: List<String?> = emptyList()

    /**
     * F4: the WHOLE visible lineup, not only the browsed group, for typed
     * channel numbers. A number from another group tunes across group lines.
     */
    @Volatile
    private var numberChannels: List<ZapChannel> = emptyList()

    @Volatile
    private var numberChannelsNumbers: List<String?> = emptyList()

    @Volatile
    private var groups: List<ZapGroup> = emptyList()

    @Volatile
    private var activeGroupIndex: Int = 0

    /**
     * Bumped on every publication, so a reader that took its own copy of the
     * lineup can tell that the published one changed WITHOUT diffing it.
     *
     * The in-player guide needs exactly this: the Guide screen republishes the
     * lineup as its batched matching fills each entry's `epgChannelId`, and that
     * matching is not an import - it does not bump `GuideRevision` - so a watcher
     * keyed only to imports never noticed the matches and left the overlay blank
     * for the session (build 262, field-reported 2026-11-12).
     */
    @Volatile
    private var publicationCount: Long = 0

    /**
     * The guide group the lineup stands for ("All", "Favorites", "Recent", a
     * category…). Shown in the zap banner so it is obvious why UP/DOWN went
     * where it went.
     */
    @Volatile
    private var browsingGroupLabel: String? = null

    /**
     * @param channels the ordered channels to zap through — the guide's own
     *        visible list for the group being browsed, so UP/DOWN stays inside
     *        that group instead of jumping the whole playlist.
     * @param browsingGroup the group [channels] came from, for the banner.
     */
    fun set(channels: List<ZapChannel>, browsingGroup: String? = null) {
        setGroups(
            groups = listOf(ZapGroup(browsingGroup?.trim().orEmpty(), channels)),
            selected = browsingGroup,
            numberLineup = channels
        )
    }

    /**
     * Publishes every browsable group, and which one to browse.
     *
     * Groups with no channels are dropped: the guide screen only offers a
     * group it has channels for, and an empty one would be a LEFT/RIGHT stop
     * that shows nothing. [selected] names the group to land on; an unknown or
     * blank name falls back to the first group.
     */
    fun setGroups(
        groups: List<ZapGroup>,
        selected: String? = null,
        /** F4: whole visible lineup for typed numbers (defaults to the groups' union). */
        numberLineup: List<ZapChannel> = emptyList()
    ) {
        val usable = groups.filter { it.channels.isNotEmpty() }
        this.groups = usable
        if (usable.isEmpty()) {
            channels = emptyList()
            channelIndex = emptyMap()
            streamUrlIndex = emptyMap()
            channelNumbers = emptyList()
            numberChannels = emptyList()
            numberChannelsNumbers = emptyList()
            browsingGroupLabel = null
            activeGroupIndex = 0
            publicationCount++
            return
        }
        publicationCount++
        numberChannels = if (numberLineup.isNotEmpty()) {
            numberLineup
        } else {
            usable.flatMap { it.channels }.distinctBy { it.channelId }
        }
        numberChannelsNumbers = numberChannels.map { it.chno }
        val wanted = selected?.trim()?.takeIf { it.isNotBlank() }
        activeGroupIndex =
            usable.indexOfFirst { it.label.trim().equals(wanted, ignoreCase = true) }
                .takeIf { it >= 0 }
                ?: 0
        applyActiveGroup()
    }

    private fun applyActiveGroup() {
        val group = groups.getOrNull(activeGroupIndex) ?: return
        channels = group.channels
        channelIndex = firstIndexBy(group.channels) { it.channelId }
        streamUrlIndex = firstIndexBy(group.channels) { it.streamUrl }
        channelNumbers = group.channels.map { it.chno }
        browsingGroupLabel = group.label.trim().takeIf { it.isNotBlank() }
    }

    /**
     * First index per key, matching the `indexOfFirst` the callers used to run
     * per lookup: a lineup that lists the same channel twice still resolves to
     * the earlier entry, which is the one the player zaps from.
     */
    private inline fun <K> firstIndexBy(
        list: List<ZapChannel>,
        crossinline key: (ZapChannel) -> K
    ): Map<K, Int> {
        val index = HashMap<K, Int>(list.size)
        for (i in list.indices) {
            val id = key(list[i])
            if (id !in index) index[id] = i
        }
        return index
    }

    /**
     * Moves the browsed group by [delta], CLAMPED at either end.
     *
     * Clamped rather than wrapped so the two surfaces agree: the guide
     * screen's group chips stop at the ends (see its moveSelectedGroup), and a
     * wrap here would silently jump from the last category back to "All",
     * which reads as a mis-press rather than a group change.
     *
     * Returns true only when the browsed group actually changed, so a press at
     * an end does not repaint the overlay or re-read the guide.
     */
    fun offsetGroup(delta: Int): Boolean {
        if (groups.size <= 1) return false
        val next = (activeGroupIndex + delta).coerceIn(0, groups.lastIndex)
        if (next == activeGroupIndex) return false
        activeGroupIndex = next
        applyActiveGroup()
        return true
    }

    /**
     * Monotonic count of lineup publications (see [publicationCount]). A reader
     * that remembers the value it last read can ask whether the matches it
     * needs have been filled in since.
     */
    fun publication(): Long = publicationCount

    /** Browsable group labels, in the order they are offered. */
    fun groupLabels(): List<String> = groups.map { it.label }

    /** What the banner prints for the browsed group, or null when unknown. */
    fun browsingGroup(): String? = browsingGroupLabel

    /** 1-based position of the browsed group and the total, or null. */
    fun groupPosition(): Pair<Int, Int>? =
        if (groups.isEmpty()) null else (activeGroupIndex + 1) to groups.size

    /** True when there is more than one channel to move between. */
    fun zapEnabled(): Boolean = channels.size > 1

    fun indexOfChannel(channelId: String): Int = channelIndex[channelId] ?: -1

    /** Index of the channel a typed number tunes to, or -1 (see [ChannelNumberEntry]). */
    fun indexOfChannelNumber(entry: String): Int {
        val target = channelForNumber(entry) ?: return -1
        return indexOfChannel(target.channelId)
    }

    /**
     * F4: the channel a typed number means, searched across the WHOLE lineup
     * (not only the group being browsed).
     */
    fun channelForNumber(entry: String): ZapChannel? {
        val index = ChannelNumberEntry.target(numberChannelsNumbers, entry)
        return numberChannels.getOrNull(index)
    }

    /**
     * F4: resolve a typed number for tuning, switching to the target's group
     * when it lives outside the browsed group. Returns the active-group index
     * and channel, or null when nothing matches.
     */
    fun resolveNumberForTune(entry: String): Pair<Int, ZapChannel>? {
        val target = channelForNumber(entry) ?: return null
        var index = indexOfChannel(target.channelId)
        if (index < 0) {
            val groupIndex = groups.indexOfFirst { group ->
                group.channels.any { it.channelId == target.channelId }
            }
            if (groupIndex >= 0) {
                activeGroupIndex = groupIndex
                applyActiveGroup()
                index = indexOfChannel(target.channelId)
            }
        }
        if (index < 0) return null
        return index to (channelAt(index) ?: target)
    }

    /**
     * First index whose stream URL matches — fallback identity when the
     * player was launched with a parent id the lineup no longer contains.
     */
    fun indexOfStreamUrl(streamUrl: String): Int = streamUrlIndex[streamUrl] ?: -1

    fun channelAt(index: Int): ZapChannel? =
        channels.getOrNull(index)

    /** Channel [delta] positions from [index], wrapping around both ends. */
    fun offsetChannel(index: Int, delta: Int): ZapChannel? {
        val size = channels.size
        if (size == 0) return null
        val normalized = ((index + delta) % size + size) % size
        return channels.getOrNull(normalized)
    }

    fun size(): Int = channels.size

    /**
     * The published group's own list, not a copy.
     *
     * Readers that walk the whole lineup (the in-player guide plans its EPG
     * read over it) used to rebuild an equal list first, which on a long
     * playlist is another full allocation per call. The list is replaced, never
     * mutated, when the group changes, so holding it is safe.
     */
    fun snapshot(): List<ZapChannel> = channels

    fun clear() {
        channels = emptyList()
        channelIndex = emptyMap()
        streamUrlIndex = emptyMap()
        channelNumbers = emptyList()
        numberChannels = emptyList()
        numberChannelsNumbers = emptyList()
        groups = emptyList()
        activeGroupIndex = 0
        browsingGroupLabel = null
        publicationCount++
    }
}
