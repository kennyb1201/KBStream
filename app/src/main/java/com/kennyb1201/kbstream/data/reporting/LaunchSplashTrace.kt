package com.kennyb1201.kbstream.data.reporting

/**
 * One diagnostics line per launch-splash beat that ends.
 *
 * The profile settle cover observes Home's readiness but never participates in
 * it, so without this line a cover that always hits its cap would look like a
 * normal launch. Each record carries mode, duration, why the beat ended and
 * the reveal stage reached; only one line is built per beat, at dismissal,
 * never per frame.
 */
internal object LaunchSplashTrace {

    private const val MAX_LINES = 12

    private val lines = ArrayDeque<String>()
    private val lock = Any()

    fun record(
        mode: String,
        durationMs: Long,
        reason: String,
        heroLeg: String? = null,
        stage: String? = null,
    ) {
        val line = buildString {
            append("mode=").append(mode)
            append(" durationMs=").append(durationMs)
            append(" reason=").append(reason)
            if (heroLeg != null) append(" hero=").append(heroLeg)
            if (stage != null) append(" stage=").append(stage)
        }
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    fun lines(): List<String> = synchronized(lock) { lines.toList() }

    /** Test hook. */
    fun clear() {
        synchronized(lock) { lines.clear() }
    }
}
