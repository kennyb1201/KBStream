package com.kennyb1201.kbstream.data.trackers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * The shared answer for every tracker remove: the parked queue and the
 * immediate send path both consume this one type. Only [LANDED] discharges a
 * parked entry; every other answer keeps it parked with its outcome visible in
 * diagnostics.
 */
enum class TrackerRemoveOutcome(val label: String) {
    /** The server deleted the play, or confirmed it was already absent. */
    LANDED("landed"),

    /** The server answered but could not resolve or delete every selector. */
    UNRESOLVED("unresolved"),

    /** Unmapped, no token or no write scope: nothing was attempted. */
    NOT_CONFIGURED("not-configured"),

    /** The leg refused the grant or scope (401/403). */
    REFUSED("refused"),

    /** Transport failure, 5xx, a thrown request or another failed attempt. */
    FAILED("failed")
}

/** One leg's remove answer, with counts kept for diagnostics when supplied. */
data class TrackerRemoveResult(
    val outcome: TrackerRemoveOutcome,
    val detail: String? = null
) {
    val isLanded: Boolean get() = outcome == TrackerRemoveOutcome.LANDED
}

/** Counts from a remove response body; absent counts never pretend to be zero. */
data class TrackerRemoveCounts(
    val deleted: Int,
    val unresolved: Int
) {
    val detail: String get() = "deleted=$deleted unresolved=$unresolved"
}

/**
 * Parses the optional deleted/not-found counts a leg's remove endpoint returns
 * and applies the one landing rule:
 *  - unresolved >= 1 -> UNRESOLVED (kept parked, no attempts spent);
 *  - deleted >= 1 or already-absent with zero unresolved -> LANDED;
 *  - a 2xx body with no counts stays LANDED and carries no invented counts.
 */
internal object TrackerRemoveResponseRules {

    fun resultFromBody(bodyText: String?): TrackerRemoveResult {
        val counts = parseCounts(bodyText) ?: return TrackerRemoveResult(TrackerRemoveOutcome.LANDED)
        return resultFromCounts(counts)
    }

    fun resultFromCounts(counts: TrackerRemoveCounts): TrackerRemoveResult =
        if (counts.unresolved > 0) {
            TrackerRemoveResult(TrackerRemoveOutcome.UNRESOLVED, counts.detail)
        } else {
            TrackerRemoveResult(TrackerRemoveOutcome.LANDED, counts.detail)
        }

    fun resultFromCounts(deleted: Int, unresolved: Int): TrackerRemoveResult =
        resultFromCounts(TrackerRemoveCounts(deleted, unresolved))

    fun parseCounts(bodyText: String?): TrackerRemoveCounts? {
        val text = bodyText?.trim().orEmpty()
        if (text.isEmpty() || !text.startsWith("{")) return null
        val root = runCatching {
            Json.parseToJsonElement(text) as? JsonObject
        }.getOrNull() ?: return null
        if (!root.containsKey("deleted") && !root.containsKey("not_found")) return null
        return TrackerRemoveCounts(
            deleted = countOf(root["deleted"]),
            unresolved = countOf(root["not_found"])
        )
    }

    /** Accepts numeric counts, arrays of unresolved refs, or nested count buckets. */
    private fun countOf(element: JsonElement?): Int = when (element) {
        null, JsonNull -> 0
        is JsonPrimitive -> element.intOrNull ?: 0
        is JsonArray -> element.size
        is JsonObject -> element.values.sumOf { value ->
            if (value is JsonPrimitive) value.intOrNull ?: 0 else countOf(value)
        }
    }
}

/** Maps an HTTP refusal code to the shared outcome. */
internal fun trackerRemoveHttpFailure(code: Int): TrackerRemoveResult = when (code) {
    401, 403 -> TrackerRemoveResult(
        TrackerRemoveOutcome.REFUSED,
        "http=$code"
    )
    else -> TrackerRemoveResult(
        TrackerRemoveOutcome.FAILED,
        "http=$code"
    )
}
