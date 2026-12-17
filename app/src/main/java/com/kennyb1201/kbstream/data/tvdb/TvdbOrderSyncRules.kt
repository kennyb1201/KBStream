package com.kennyb1201.kbstream.data.tvdb

import org.json.JSONObject

/**
 * One profile's episode-order choice for one show, as it travels in the
 * display-prefs blob (spec 2026-12-16, F4).
 *
 * [seasonType] is null for a tombstone: the viewer cleared the choice back to
 * the aired order. A tombstone is a real value, not an absence, so a stale
 * device cannot resurrect the old order.
 */
internal data class TvdbOrderChoice(
    val showId: String,
    val seasonType: String?,
    val updatedAtMs: Long,
    val deviceId: String
)

internal data class TvdbOrderSyncStats(
    val synced: Int,
    val tombstones: Int
)

/**
 * The pure merge rules for synced episode-order choices (spec 2026-12-16, F4).
 *
 * Only the choice travels: the built catalogue, season-type lists, failure
 * parks and every other TVDB cache stay device-local and rebuild lazily. The
 * payload is a JSON string under the `episode_order_choices` display-pref key,
 * because the display blob is primitive-only.
 *
 * Merge is per show, not whole-blob: two devices choosing orders for different
 * shows must both survive. Equal timestamps break deterministically by the
 * lexicographically larger device id, then by the season type, so every device
 * converges on the same answer regardless of pull order.
 */
internal object TvdbOrderSyncRules {

    const val KEY = "episode_order_choices"

    const val VERSION = 1

    private const val FIELD_VERSION = "v"
    private const val FIELD_CHOICES = "choices"
    private const val FIELD_TYPE = "type"
    private const val FIELD_AT = "at"
    private const val FIELD_BY = "by"

    /** Encodes [choices] deterministically, sorted by show id. */
    fun encode(choices: Map<String, TvdbOrderChoice>): String {
        val out = StringBuilder()
        out.append('{')
        out.append(JSONObject.quote(FIELD_VERSION)).append(':').append(VERSION).append(',')
        out.append(JSONObject.quote(FIELD_CHOICES)).append(":{")
        choices.toSortedMap().entries.forEachIndexed { index, (showId, choice) ->
            if (index > 0) out.append(',')
            out.append(JSONObject.quote(showId)).append(":{")
            out.append(JSONObject.quote(FIELD_TYPE)).append(':')
            if (choice.seasonType == null) {
                out.append("null")
            } else {
                out.append(JSONObject.quote(choice.seasonType))
            }
            out.append(',').append(JSONObject.quote(FIELD_AT)).append(':')
                .append(choice.updatedAtMs)
            out.append(',').append(JSONObject.quote(FIELD_BY)).append(':')
                .append(JSONObject.quote(choice.deviceId))
            out.append('}')
        }
        out.append("}}")
        return out.toString()
    }

    /**
     * Decodes a payload fail-soft. A malformed string, an unknown version, an
     * unknown field or a missing timestamp is ignored rather than failing the
     * whole display-prefs blob.
     */
    fun decode(raw: String?): Map<String, TvdbOrderChoice> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val choices = root.optJSONObject(FIELD_CHOICES) ?: return emptyMap()
            val out = LinkedHashMap<String, TvdbOrderChoice>()
            choices.keys().forEach { rawId ->
                val showId = rawId.trim()
                if (showId.isEmpty()) return@forEach
                val row = choices.optJSONObject(rawId) ?: return@forEach
                val at = row.optLong(FIELD_AT, 0L)
                if (at <= 0L) return@forEach
                val typeRaw =
                    if (row.has(FIELD_TYPE) && !row.isNull(FIELD_TYPE)) {
                        row.optString(FIELD_TYPE)
                    } else {
                        null
                    }
                val type = TvdbOrders.normalise(typeRaw)
                val by = row.optString(FIELD_BY, "").trim()
                out[showId] = TvdbOrderChoice(showId, type, at, by)
            }
            out
        }.getOrDefault(emptyMap())
    }

    /**
     * Merges [remote] into [local] per show. Local choices absent from the
     * remote payload survive; a remote choice wins only when it is newer, or
     * equal and wins the deterministic tiebreak.
     */
    fun merge(
        local: Map<String, TvdbOrderChoice>,
        remote: Map<String, TvdbOrderChoice>
    ): Map<String, TvdbOrderChoice> {
        val out = LinkedHashMap(local)
        remote.forEach { (showId, candidate) ->
            if (wins(candidate, out[showId])) out[showId] = candidate
        }
        return out
    }

    /** Whether [candidate] replaces [current] for the same show. */
    fun wins(candidate: TvdbOrderChoice, current: TvdbOrderChoice?): Boolean {
        if (current == null) return true
        if (candidate.updatedAtMs != current.updatedAtMs) {
            return candidate.updatedAtMs > current.updatedAtMs
        }
        val byDevice = candidate.deviceId.compareTo(current.deviceId)
        if (byDevice != 0) return byDevice > 0
        return (candidate.seasonType ?: "").compareTo(current.seasonType ?: "") > 0
    }
}
