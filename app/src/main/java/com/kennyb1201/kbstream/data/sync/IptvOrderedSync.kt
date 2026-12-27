package com.kennyb1201.kbstream.data.sync

import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Batch F: per-item newest-wins/tombstone merge for ORDERED membership lists —
 * manual favorite order, recents order and the channel override order.
 *
 * The same rule as [IptvGroupOrderSync] and the Guide H2 selection sets: every
 * item carries its own rank, edit stamp and removal tombstone, so a reorder on
 * one device never replaces a sibling's whole list and a removal cannot be
 * resurrected by an older remote copy.
 */
object IptvOrderedSync {

    const val FAVORITE_ORDER_STATE_KEY = "favorite_order_state"
    const val FAVORITE_ORDER_LEGACY_KEY = "favorite_order"
    const val RECENT_ORDER_STATE_KEY = "recent_order_state"
    const val RECENT_ORDER_LEGACY_KEY = "recent_channels_ordered"
    const val CHANNEL_ORDER_STATE_KEY = "channel_order_state"
    const val CHANNEL_ORDER_LEGACY_KEY = "channel_order"

    data class Entry(
        val rank: Int,
        val at: Long,
        val removed: Boolean = false
    )

    data class State(
        val entries: Map<String, Entry> = emptyMap()
    ) {
        val newestAt: Long get() = entries.values.maxOfOrNull { it.at } ?: 0L
    }

    /** Turns a full ordered list into per-item entries; dropped ids tombstone. */
    fun fromList(
        ids: List<String>,
        at: Long,
        previous: State = State()
    ): State {
        val out = LinkedHashMap<String, Entry>()
        var rank = 0
        ids.forEach { raw ->
            val id = raw.trim()
            if (id.isNotEmpty() && id !in out) {
                out[id] = Entry(rank = rank++, at = at, removed = false)
            }
        }
        previous.entries.forEach { (id, old) ->
            if (id !in out) {
                out[id] = if (old.removed) old else Entry(Int.MAX_VALUE, at, removed = true)
            }
        }
        return State(out)
    }

    /** Present ids in rank order, deterministic on ties. */
    fun applyOrder(state: State): List<String> =
        state.entries
            .filterValues { !it.removed }
            .entries
            .sortedWith(compareBy({ it.value.rank }, { it.key }))
            .map { it.key }

    /** Per-item newest-wins merge with tombstone dominance on equal stamps. */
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
        return if (local.rank <= remote.rank) local else remote
    }

    fun encode(state: State): String = buildJsonObject {
        state.entries.toSortedMap().forEach { (id, entry) ->
            put(
                id,
                buildJsonObject {
                    put("rank", JsonPrimitive(entry.rank))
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
            val rank = (entry["rank"] as? JsonPrimitive)?.intOrNull ?: return@forEach
            val at = (entry["at"] as? JsonPrimitive)?.longOrNull ?: return@forEach
            val removed = (entry["removed"] as? JsonPrimitive)?.booleanOrNull ?: false
            entries[id] = Entry(rank = rank, at = at, removed = removed)
        }
        return State(entries)
    }

    /** A legacy newline-joined list becomes a state with zero timestamps. */
    fun stateFromNewline(raw: String?): State {
        if (raw.isNullOrBlank()) return State()
        val ids = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return State()
        return fromList(ids, at = 0L)
    }

    /** A legacy JSON array list becomes a state with zero timestamps. */
    fun stateFromJsonArray(raw: String?): State {
        if (raw.isNullOrBlank()) return State()
        val array = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
            ?: return State()
        val ids = array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        if (ids.isEmpty()) return State()
        return fromList(ids, at = 0L)
    }

    fun readState(prefs: SharedPreferences, stateKey: String): State =
        decode(prefs.getString(stateKey, null)) ?: State()

    fun encodeLegacyJson(ids: List<String>): String = buildJsonArrayString(ids)

    fun encodeLegacyNewline(ids: List<String>): String = ids.joinToString("\n")

    private fun buildJsonArrayString(ids: List<String>): String =
        ids.joinToString(prefix = "[", postfix = "]") { raw ->
            "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
}
