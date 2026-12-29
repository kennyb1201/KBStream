package com.kennyb1201.kbstream.ui.streams

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedFile
import com.kennyb1201.kbstream.data.debrid.TorBoxCachedOnly

/**
 * How the cached-only filter is applied to the picker's published lists.
 *
 * The rule itself is [TorBoxCachedOnly] (proven-cached rows only). What is here
 * is the bookkeeping the merged list needs and the tabs need kept in step:
 * [keptIndices] filters by position, [groups] drops an emptied tab, and
 * [failOpen] names the zero-proven case the caller must handle without painting
 * an empty list.
 */
internal object CachedOnlyVisible {

    fun keptIndices(
        streams: List<Stream>,
        cachedHashes: Set<String>,
        filesByHash: Map<String, List<TorBoxCachedFile>> = emptyMap(),
        unjudgedHashes: Set<String> = emptySet()
    ): List<Int> = streams.indices.filter {
        TorBoxCachedOnly.keeps(streams[it], cachedHashes, filesByHash, unjudgedHashes)
    }

    fun <T> alongside(values: List<T>, streamCount: Int, kept: List<Int>): List<T> =
        if (values.size == streamCount) kept.map { values[it] } else values

    fun groups(
        groups: List<StreamAddonGroup>,
        cachedHashes: Set<String>,
        filesByHash: Map<String, List<TorBoxCachedFile>> = emptyMap(),
        unjudgedHashes: Set<String> = emptySet()
    ): List<StreamAddonGroup> =
        groups.mapNotNull { group ->
            val kept = group.streams.filter {
                TorBoxCachedOnly.keeps(it, cachedHashes, filesByHash, unjudgedHashes)
            }
            if (kept.isEmpty()) null else group.copy(streams = kept)
        }

    /** SourcePicker Batch D3: an answered check with nothing proven fails open. */
    fun failsOpen(streamCount: Int, keptCount: Int): Boolean =
        streamCount > 0 && keptCount == 0
}
