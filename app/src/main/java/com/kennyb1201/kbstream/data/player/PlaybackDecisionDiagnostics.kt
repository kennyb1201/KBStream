package com.kennyb1201.kbstream.data.player

/**
 * Batch F5: counts-only playback decisions for the diagnostics report.
 *
 * Engine routing reasons, aspect mode applications, and Dolby Vision
 * suppression writes are counted by category — never by title, URL or stream
 * name. The report stays useful without carrying anything a viewer watched.
 */
internal object PlaybackDecisionDiagnostics {

    enum class RoutingReason(val key: String) {
        TOGGLE("toggle"),
        MEMORY("memory"),
        FALLBACK("fallback"),
        LIBMPV_UNAVAILABLE("libmpv-unavailable"),
        MANUAL_CARRY("manual-carry"),
        DEFAULT("default")
    }

    private val lock = Any()
    private val routing = IntArray(RoutingReason.values().size)
    private val aspect = IntArray(5)
    private val dvSuppression = IntArray(4) // unknown, video, audio, subtitle

    fun recordRouting(reason: RoutingReason) {
        synchronized(lock) { routing[reason.ordinal]++ }
    }

    fun recordAspect(mode: Int) {
        val index = mode.coerceIn(0, aspect.size - 1)
        synchronized(lock) { aspect[index]++ }
    }

    fun recordDvSuppression(trackKind: String) {
        val index = when (trackKind.trim().lowercase()) {
            "video" -> 1
            "audio" -> 2
            "subtitle", "text" -> 3
            else -> 0
        }
        synchronized(lock) { dvSuppression[index]++ }
    }

    fun routingCount(reason: RoutingReason): Int =
        synchronized(lock) { routing[reason.ordinal] }

    fun aspectCount(mode: Int): Int =
        synchronized(lock) { aspect[mode.coerceIn(0, aspect.size - 1)] }

    fun dvSuppressionCount(trackKind: String): Int {
        val index = when (trackKind.trim().lowercase()) {
            "video" -> 1
            "audio" -> 2
            "subtitle", "text" -> 3
            else -> 0
        }
        return synchronized(lock) { dvSuppression[index] }
    }

    /** Null until a decision has been counted, so a clean report stays short. */
    fun summary(): String? {
        synchronized(lock) {
            if (routing.all { it == 0 } && aspect.all { it == 0 } && dvSuppression.all { it == 0 }) {
                return null
            }
            val routeParts = RoutingReason.values()
                .filter { routing[it.ordinal] > 0 }
                .joinToString(",") { "${it.key}=${routing[it.ordinal]}" }
            val aspectParts = aspect.indices
                .filter { aspect[it] > 0 }
                .joinToString(",") { "$it=${aspect[it]}" }
            val dvParts = listOf("unknown", "video", "audio", "subtitle")
                .mapIndexedNotNull { index, name ->
                    dvSuppression[index].takeIf { it > 0 }?.let { "$name=$it" }
                }
                .joinToString(",")
            return "decisions: routing[$routeParts] aspect[$aspectParts] dvSuppress[$dvParts]"
        }
    }

    fun reset() {
        synchronized(lock) {
            routing.fill(0)
            aspect.fill(0)
            dvSuppression.fill(0)
        }
    }
}
