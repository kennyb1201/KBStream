package com.kennyb1201.kbstream.data.sync

import com.kennyb1201.kbstream.data.iptv.ChannelNumberEntry
import com.kennyb1201.kbstream.data.iptv.ChannelOverride
import com.kennyb1201.kbstream.data.iptv.IptvUrlPolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Batch F6: per-channel override fields (rename / renumber / logo) synced per
 * profile, keyed on stable channel identity, per channel newest-wins with a
 * removal tombstone. The order half travels through [IptvOrderedSync]; keeping
 * the two halves apart means a reorder on one device cannot erase a rename
 * from a sibling.
 */
object IptvChannelOverrideSync {

    const val STATE_KEY = "channel_overrides_state"

    data class Entry(
        val name: String? = null,
        val chno: String? = null,
        val logoUrl: String? = null,
        val at: Long = 0L,
        val removed: Boolean = false
    )

    data class State(
        val entries: Map<String, Entry> = emptyMap()
    ) {
        val newestAt: Long get() = entries.values.maxOfOrNull { it.at } ?: 0L
    }

    /** Builds the synced state from the local map, tombstoning cleared ids. */
    fun fromMap(
        byId: Map<String, ChannelOverride>,
        at: Long,
        previous: State = State()
    ): State {
        val out = LinkedHashMap<String, Entry>()
        byId.forEach { (id, value) ->
            if (value.isEmpty) return@forEach
            out[id] = Entry(
                name = value.name,
                chno = value.chno,
                logoUrl = value.logoUrl,
                at = at,
                removed = false
            )
        }
        previous.entries.forEach { (id, old) ->
            if (id !in out) {
                out[id] = if (old.removed) old else Entry(at = at, removed = true)
            }
        }
        return State(out)
    }

    /** Present overrides, newest edited first, for stable encodings. */
    fun toMap(state: State): Map<String, ChannelOverride> {
        val out = LinkedHashMap<String, ChannelOverride>()
        state.entries.forEach { (id, entry) ->
            if (entry.removed) return@forEach
            val override = ChannelOverride(
                name = entry.name?.trim()?.takeIf { it.isNotEmpty() },
                chno = entry.chno?.trim()?.let(ChannelNumberEntry::normalizedOverride),
                logoUrl = entry.logoUrl?.trim()?.takeIf(IptvUrlPolicy::allowsAssetUrl)
            )
            if (!override.isEmpty) out[id] = override
        }
        return out
    }

    fun merge(local: State, remote: State): State {
        val out = LinkedHashMap<String, Entry>()
        (local.entries.keys + remote.entries.keys).forEach { id ->
            val chosen = choose(local.entries[id], remote.entries[id])
            if (chosen != null) out[id] = chosen
        }
        return State(out)
    }

    private fun choose(local: Entry?, remote: Entry?): Entry? {
        if (local == null) return remote
        if (remote == null) return local
        if (remote.at > local.at) return remote
        if (local.at > remote.at) return local
        if (local.removed != remote.removed) return if (local.removed) local else remote
        return local
    }

    fun encode(state: State): String = buildJsonObject {
        state.entries.toSortedMap().forEach { (id, entry) ->
            put(
                id,
                buildJsonObject {
                    entry.name?.let { put("name", JsonPrimitive(it)) }
                    entry.chno?.let { put("chno", JsonPrimitive(it)) }
                    entry.logoUrl?.let { put("logo", JsonPrimitive(it)) }
                    put("at", JsonPrimitive(entry.at))
                    put("removed", JsonPrimitive(entry.removed))
                }
            )
        }
    }.toString()

    fun decode(raw: String?): State? {
        if (raw.isNullOrBlank()) return null
        val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return null
        val entries = LinkedHashMap<String, Entry>()
        obj.forEach { (id, value) ->
            val entry = value as? JsonObject ?: return@forEach
            val at = (entry["at"] as? JsonPrimitive)?.longOrNull ?: 0L
            val removed = (entry["removed"] as? JsonPrimitive)?.booleanOrNull ?: false
            entries[id] = Entry(
                name = (entry["name"] as? JsonPrimitive)?.contentOrNull,
                chno = (entry["chno"] as? JsonPrimitive)?.contentOrNull,
                logoUrl = (entry["logo"] as? JsonPrimitive)?.contentOrNull,
                at = at,
                removed = removed
            )
        }
        return State(entries)
    }
}
