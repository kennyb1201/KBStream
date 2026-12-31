package com.kennyb1201.kbstream.data.reporting

import java.util.ArrayDeque

/**
 * Batch D (screensaver spec 2026-12-31): one bounded line per arming.
 *
 * Surface, profile, pool candidates, warmed (drawable) count, stored shown-set
 * size, drawn count and how many of the drawn slides were oldest-shown top-ups.
 * Counts only - never a title, URL, provider name or key. A paste taken after a
 * thin show names the pool that produced it without logcat.
 */
internal data class ScreensaverArmSnapshot(
    val surface: String,
    val profile: String,
    val candidates: Int,
    val warmed: Int,
    val shownSet: Int,
    val drawn: Int,
    val toppedUp: Int
)

private fun screensaverLabel(value: String): String =
    value.trim().lowercase()
        .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        .ifEmpty { "none" }

private fun screensaverCount(value: Int): Int = value.coerceIn(0, 999_999)

/** Formats the one bounded, single-line screensaver arm record. No titles. */
internal fun formatScreensaverArmLine(snapshot: ScreensaverArmSnapshot): String =
    "screensaver: surface=${screensaverLabel(snapshot.surface)}" +
        " profile=${screensaverLabel(snapshot.profile)}" +
        " candidates=${screensaverCount(snapshot.candidates)}" +
        " warmed=${screensaverCount(snapshot.warmed)}" +
        " shownSet=${screensaverCount(snapshot.shownSet)}" +
        " drawn=${screensaverCount(snapshot.drawn)}" +
        " toppedUp=${screensaverCount(snapshot.toppedUp)}"

/**
 * The latest arm lines, oldest first, bounded to [MAX_LINES]. Process-wide so a
 * paste taken later still names the shows that just ran.
 */
internal object ScreensaverDiagnostics {

    private const val MAX_LINES = 8
    private val lock = Any()
    private val recent = ArrayDeque<String>()

    fun record(snapshot: ScreensaverArmSnapshot) {
        val line = formatScreensaverArmLine(snapshot)
        synchronized(lock) {
            recent.addLast(line)
            while (recent.size > MAX_LINES) recent.removeFirst()
        }
    }

    /** Oldest-first arm lines, for the Diagnostics paste. */
    fun lines(): List<String> = synchronized(lock) { recent.toList() }

    /** The newest arm line, or null before a show has armed. */
    fun line(): String? = synchronized(lock) { recent.peekLast() }

    /** Clears the record (tests). */
    fun reset() {
        synchronized(lock) { recent.clear() }
    }
}
