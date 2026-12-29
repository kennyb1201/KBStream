package com.kennyb1201.kbstream.data.history

/**
 * Batch I1/I2: one typed boundary for progress values.
 *
 * The rail stores a FRACTION (0..1) in `UpNextItem.progressPercent`, while
 * trackers report whole PERCENT (0..100) and the old helpers took whichever
 * number a caller happened to hold. The two units are distinct types here so a
 * raw percent cannot cross into the fraction side (or the reverse) by accident.
 */
@JvmInline
value class ProgressFraction(val value: Float)

@JvmInline
value class ProgressPercent(val value: Float)

object ProgressUnits {

    const val MAX_PERCENT = 100f

    private fun cleanPercent(raw: Float?): Float? =
        raw?.takeIf { !it.isNaN() }?.coerceIn(0f, MAX_PERCENT)

    private fun cleanFraction(raw: Float?): Float? =
        raw?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f)

    /** Whole percent (0..100) -> the rail's fraction (0..1). */
    fun fractionFromPercent(percent: ProgressPercent): ProgressFraction =
        ProgressFraction((percent.value / MAX_PERCENT).coerceIn(0f, 1f))

    /** The rail's fraction (0..1) -> whole percent (0..100). */
    fun percentFromFraction(fraction: ProgressFraction): ProgressPercent =
        ProgressPercent((fraction.value.coerceIn(0f, 1f)) * MAX_PERCENT)

    /** Tracker-reported whole percent -> typed percent, null when absent. */
    fun percentOf(raw: Number?): ProgressPercent? =
        cleanPercent(raw?.toFloat())?.let(::ProgressPercent)

    /** Rail-stored fraction -> typed fraction, null when absent. */
    fun fractionOf(raw: Number?): ProgressFraction? =
        cleanFraction(raw?.toFloat())?.let(::ProgressFraction)

    /** Whole percent -> fraction directly, for builder call sites. */
    fun fractionFromWholePercent(raw: Number?): ProgressFraction? =
        percentOf(raw)?.let(::fractionFromPercent)

    /** Real positions -> fraction. Unknown duration or complete rows have no bar. */
    fun fractionFromPosition(positionMs: Long, durationMs: Long): ProgressFraction? {
        if (positionMs <= 0L || durationMs <= 0L || positionMs >= durationMs) return null
        val fraction = (positionMs.toDouble() / durationMs.toDouble())
            .toFloat()
            .coerceIn(0.005f, 0.99f)
        return ProgressFraction(fraction)
    }

    /** Whole percent to use in a 0..100 API contract; never NaN. */
    fun wholePercent(percent: ProgressPercent?): Float? =
        percent?.let { cleanPercent(it.value) }

    /** Fraction to use on a 0..1 surface; never NaN. */
    fun fractionValue(fraction: ProgressFraction?): Float? =
        fraction?.let { cleanFraction(it.value) }
}

/**
 * Synthetic tracker-resume rows (DetailPlaybackResume) carry an id under one of
 * these prefixes. Their position is derived from runtime x percent, so it is
 * display-only and must never become the player's resume seek point.
 */
private val DERIVED_RESUME_PREFIXES = listOf(
    "simkl-playback:",
    "mdblist-playback:",
    "trakt-playback:"
)

fun isDerivedResumePositionId(id: String?): Boolean =
    id != null && DERIVED_RESUME_PREFIXES.any { id.startsWith(it) }

val WatchHistoryEntity.isDerivedResumePosition: Boolean
    get() = isDerivedResumePositionId(id)

/** The position a player may seek to; derived tracker rows always answer 0. */
fun WatchHistoryEntity?.realResumeSeekMs(): Long {
    val row = this ?: return 0L
    if (row.isDerivedResumePosition) return 0L
    return row.positionMs.coerceAtLeast(0L)
}
