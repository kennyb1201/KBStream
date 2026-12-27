package com.kennyb1201.kbstream.data.iptv

import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * Batch F6: per-profile channel overrides — rename, renumber, logo override
 * and channel order — keyed on the channel's stable identity (M3U A6 id), so
 * they survive URL rotation and playlist refresh.
 *
 * The stored map holds only what the viewer changed; clearing a channel's
 * override drops it from the map and returns the upstream name, number, logo
 * and order. `applyToChannels` also fills every still-unnumbered channel's
 * painted fallback number (F4), so the guide, player, manager and number entry
 * all read the same one value.
 */
data class ChannelOverride(
    val name: String? = null,
    val chno: String? = null,
    val logoUrl: String? = null
) {
    val isEmpty: Boolean
        get() = name.isNullOrBlank() && chno.isNullOrBlank() && logoUrl.isNullOrBlank()
}

data class ChannelOverrides(
    val byId: Map<String, ChannelOverride> = emptyMap(),
    val order: List<String> = emptyList()
) {

    /** The channel with its renamed/renumbered/relogo values applied. */
    fun applyToChannel(channel: IptvChannel): IptvChannel {
        val override = byId[channel.id] ?: return channel
        val renamed = override.name?.trim()?.takeIf { it.isNotEmpty() }
        val renumbered = override.chno?.trim()
            ?.let(ChannelNumberEntry::normalizedOverride)
        val relogo = override.logoUrl?.trim()?.takeIf { IptvUrlPolicy.allowsAssetUrl(it) }
        if (renamed == null && renumbered == null && relogo == null) return channel
        return channel.copy(
            displayName = renamed ?: channel.displayName,
            tvgChno = renumbered ?: channel.tvgChno,
            logoUrl = relogo ?: channel.logoUrl
        )
    }

    /** Overrides + order + painted fallback numbers for one lineup. */
    fun applyToChannels(channels: List<IptvChannel>): List<IptvChannel> {
        val ordered = applyOrder(channels, order)
        val unique = ordered.distinctBy { it.id }
        return unique.mapIndexed { index, channel ->
            val applied = applyToChannel(channel)
            if (applied.tvgChno.isNullOrBlank()) {
                applied.copy(tvgChno = ChannelNumberEntry.displayNumber(null, index))
            } else {
                applied
            }
        }
    }

    fun applyToPlaylist(playlist: IptvPlaylist): IptvPlaylist =
        // Even with no override the fallback number is painted (F4).
        playlist.copy(channels = applyToChannels(playlist.channels))

    fun withField(
        channelId: String,
        name: String? = byId[channelId]?.name,
        chno: String? = byId[channelId]?.chno,
        logoUrl: String? = byId[channelId]?.logoUrl
    ): ChannelOverrides {
        val existing = byId[channelId]
        val next = ChannelOverride(
            name = name?.trim()?.takeIf { it.isNotEmpty() },
            chno = chno?.trim()?.let(ChannelNumberEntry::normalizedOverride),
            logoUrl = logoUrl?.trim()?.takeIf { IptvUrlPolicy.allowsAssetUrl(it) }
        )
        if (next.isEmpty) {
            if (existing == null) return this
            return copy(byId = byId - channelId)
        }
        if (next == existing) return this
        return copy(byId = byId + (channelId to next))
    }

    fun cleared(channelId: String, channels: List<IptvChannel>): ChannelOverrides =
        copy(
            byId = byId - channelId,
            order = clearOrder(order, channels, channelId)
        )

    fun moved(channelId: String, direction: Int, channels: List<IptvChannel>): ChannelOverrides =
        copy(order = move(order, channels, channelId, direction))

    companion object {
        /** Stored overrides map (JSON object keyed by channel id). */
        const val FIELDS_KEY = "channel_overrides"

        /** Stored legacy order list (JSON array of channel ids). */
        const val ORDER_KEY = "channel_order"

        fun load(prefs: SharedPreferences): ChannelOverrides {
            val byId = decodeFields(prefs.getString(FIELDS_KEY, null))
            val order = decodeOrder(prefs.getString(ORDER_KEY, null))
            return ChannelOverrides(byId = byId, order = order)
        }

        fun encodeFields(byId: Map<String, ChannelOverride>): String = buildJsonObject {
            byId.toSortedMap().forEach { (id, value) ->
                put(
                    id,
                    buildJsonObject {
                        value.name?.let { put("name", JsonPrimitive(it)) }
                        value.chno?.let { put("chno", JsonPrimitive(it)) }
                        value.logoUrl?.let { put("logo", JsonPrimitive(it)) }
                    }
                )
            }
        }.toString()

        fun decodeFields(raw: String?): Map<String, ChannelOverride> {
            if (raw.isNullOrBlank()) return emptyMap()
            val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                ?: return emptyMap()
            val out = LinkedHashMap<String, ChannelOverride>()
            obj.forEach { (id, value) ->
                val entry = value as? JsonObject ?: return@forEach
                val override = ChannelOverride(
                    name = (entry["name"] as? JsonPrimitive)?.contentOrNull,
                    chno = (entry["chno"] as? JsonPrimitive)?.contentOrNull
                        ?.let(ChannelNumberEntry::normalizedOverride),
                    logoUrl = (entry["logo"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf(IptvUrlPolicy::allowsAssetUrl)
                )
                if (!override.isEmpty) out[id] = override
            }
            return out
        }

        fun encodeOrder(order: List<String>): String =
            kotlinx.serialization.json.buildJsonArray {
                order.forEach { add(JsonPrimitive(it)) }
            }.toString()

        fun decodeOrder(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            val array = runCatching {
                Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonArray
            }.getOrNull() ?: return emptyList()
            return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .filter { it.isNotBlank() }
                .distinct()
        }

        /** Explicit order first (rank order), then any new ids in lineup order. */
        fun applyOrder(channels: List<IptvChannel>, order: List<String>): List<IptvChannel> {
            if (order.isEmpty()) return channels
            val byId = HashMap<String, IptvChannel>(channels.size * 2)
            channels.forEach { channel -> if (channel.id !in byId) byId[channel.id] = channel }
            val out = ArrayList<IptvChannel>(channels.size)
            val emitted = HashSet<String>(channels.size * 2)
            order.forEach { id ->
                val channel = byId[id] ?: return@forEach
                if (emitted.add(id)) out.add(channel)
            }
            channels.forEach { channel ->
                if (emitted.add(channel.id)) out.add(channel)
            }
            return out
        }

        private fun naturalOrder(channels: List<IptvChannel>): List<String> =
            channels.map { it.id }.distinct()

        private fun workingOrder(order: List<String>, channels: List<IptvChannel>): List<String> {
            val natural = naturalOrder(channels)
            val live = natural.toSet()
            val out = ArrayList<String>(natural.size)
            order.forEach { id -> if (id in live && id !in out) out.add(id) }
            natural.forEach { id -> if (id !in out) out.add(id) }
            return out
        }

        /**
         * Move [channelId] one slot up/down within its own group (F6). At the
         * edge of its group the list is returned unchanged.
         */
        fun move(
            order: List<String>,
            channels: List<IptvChannel>,
            channelId: String,
            direction: Int
        ): List<String> {
            if (direction == 0) return order
            val current = workingOrder(order, channels)
            val index = current.indexOf(channelId)
            if (index < 0) return order
            val groups = channels.associate { it.id to IptvGroupIdentity.identity(it.groupTitle) }
            val group = groups[channelId] ?: ""
            var neighbor = index + direction
            while (neighbor in current.indices) {
                val candidate = current[neighbor]
                if ((groups[candidate] ?: "") == group) {
                    val swapped = current.toMutableList()
                    swapped[index] = candidate
                    swapped[neighbor] = channelId
                    val next = if (swapped == naturalOrder(channels)) emptyList() else swapped
                    return next
                }
                neighbor += direction
            }
            return order
        }

        /**
         * Clear one channel's order override: return it to its upstream slot by
         * placing it beside its natural predecessor without disturbing the
         * relative order of the other overridden channels.
         */
        fun clearOrder(
            order: List<String>,
            channels: List<IptvChannel>,
            channelId: String
        ): List<String> {
            if (order.isEmpty()) return order
            val natural = naturalOrder(channels)
            if (channelId !in natural) return order.filterNot { it == channelId }
            val current = workingOrder(order, channels).filterNot { it == channelId }.toMutableList()
            val naturalIndex = natural.indexOf(channelId)
            var insertAt = 0
            for (i in naturalIndex - 1 downTo 0) {
                val previousId = natural[i]
                val found = current.indexOf(previousId)
                if (found >= 0) {
                    insertAt = found + 1
                    break
                }
            }
            current.add(insertAt, channelId)
            return if (current == natural) emptyList() else current
        }
    }
}
