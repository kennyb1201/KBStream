package com.kennyb1201.kbstream.data.sync

import android.content.SharedPreferences
import com.kennyb1201.kbstream.data.iptv.IptvGroupIdentity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.putJsonObject

/**
 * Batch D5: group order sync using the same per-key newest-wins/tombstone rule
 * as the Guide H2 selection sets (IptvSelectionSync).
 *
 * Every group carries its own rank, edit stamp and removal tombstone. A merge
 * picks each group independently, so a reorder on one device never replaces a
 * sibling's whole blob and a removed group is not resurrected by an older
 * remote order.
 */
object IptvGroupOrderSync {

    const val STATE_KEY = "group_order_state"
    const val LEGACY_ORDER_KEY = "group_order"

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

    /**
     * Turns a full local order into per-group entries. Groups absent from the
     * new order keep a tombstone; a group that reappears later is a fresh
     * present entry.
     */
    fun fromOrder(
        labels: List<String>,
        at: Long,
        previous: State = State()
    ): State {
        val out = LinkedHashMap<String, Entry>()
        var rank = 0
        labels.forEach { raw ->
            val id = IptvGroupIdentity.identity(raw)
            if (id.isNotBlank() && out[id] == null) {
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

    /** Present groups in rank order, deterministic on ties. */
    fun applyOrder(state: State): List<String> =
        state.entries
            .filterValues { !it.removed }
            .entries
            .sortedWith(compareBy({ it.value.rank }, { it.key }))
            .map { it.key }

    /** Per-group newest-wins merge with tombstone dominance on equal stamps. */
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
        // Equal timestamps: a removal tombstone beats a stale present entry so
        // the same merge order can never resurrect a group. Remaining ties pick
        // the lower rank deterministically, so both devices converge.
        if (local.removed != remote.removed) return if (local.removed) local else remote
        return if (local.rank <= remote.rank) local else remote
    }

    fun encode(state: State): String = buildJsonObject {
        state.entries.toSortedMap().forEach { (id, entry) ->
            putJsonObject(id) {
                put("rank", JsonPrimitive(entry.rank))
                put("at", JsonPrimitive(entry.at))
                put("removed", JsonPrimitive(entry.removed))
            }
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

    fun stateFromLegacy(raw: String?): State {
        if (raw.isNullOrBlank()) return State()
        val array = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
            ?: return State()
        val labels = array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        if (labels.isEmpty()) return State()
        return fromOrder(labels, at = 0L)
    }

    fun encodeLegacyOrder(labels: List<String>): String = buildJsonArray {
        labels.forEach { add(JsonPrimitive(it)) }
    }.toString()

    fun readState(prefs: SharedPreferences): State =
        decode(prefs.getString(STATE_KEY, null))
            ?: stateFromLegacy(prefs.getString(LEGACY_ORDER_KEY, null))

    /** One combined prefs write for the state and the legacy display list. */
    fun writeState(prefs: SharedPreferences, state: State) {
        prefs.edit()
            .putString(STATE_KEY, encode(state))
            .putString(LEGACY_ORDER_KEY, encodeLegacyOrder(applyOrder(state)))
            .apply()
    }
}
