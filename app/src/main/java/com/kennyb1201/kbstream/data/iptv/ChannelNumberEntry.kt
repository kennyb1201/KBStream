package com.kennyb1201.kbstream.data.iptv

import android.view.KeyEvent

/**
 * Channel-number entry: the digits a remote sends and the channel they mean.
 *
 * Pure on purpose — the guide and the player both tune by number, and the
 * matching rule is worth unit testing instead of discovering on the TV. The
 * [KeyEvent] codes below are compile-time constants, so this stays testable
 * on the JVM.
 *
 * Batch F4: one numbering scope for guide + player. Every channel has a painted
 * number — its playlist number when it has one, otherwise its 1-based lineup
 * position — duplicates resolve deterministically (first in lineup wins) and are
 * disclosed in the manager, and subchannels such as `7.1` are typeable.
 */
internal object ChannelNumberEntry {

    /** Longest number a remote can type; matches the guide's own limit. */
    const val MAX_DIGITS = 4

    /** Longest entry string including a subchannel dot (e.g. `7.1`). */
    const val MAX_CHARS = 8

    private val VALID_NUMBER = Regex("""^\d{1,4}(\.\d{1,3})?$""")

    /** The digit [keyCode] carries, or null when it is not a number key. */
    fun digitFor(keyCode: Int): Int? = when (keyCode) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 ->
            keyCode - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }

    /** True for the remote keys that type the subchannel dot (`7.1`). */
    fun isDotKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_PERIOD || keyCode == KeyEvent.KEYCODE_NUMPAD_DOT

    /** [current] plus [digit], or unchanged when already at [MAX_DIGITS]. */
    fun push(current: String, digit: Int): String =
        if (current.length >= MAX_DIGITS) current else current + digit

    /** [current] plus one typed character (a digit or a single dot). */
    fun pushChar(current: String, ch: Char): String {
        if (ch.isDigit()) {
            if (ch == '0' || ch in '1'..'9') {
                if (current.count { it.isDigit() } >= MAX_DIGITS) return current
                if (current.length >= MAX_CHARS) return current
                return current + ch
            }
            return current
        }
        if (ch == '.') {
            if (current.isEmpty() || current.contains('.') || current.length >= MAX_CHARS) return current
            return current + ch
        }
        return current
    }

    /**
     * Index in [chnos] that [entry] tunes to, or -1 when nothing matches.
     *
     * An exact playlist number wins, compared with leading zeros ignored so a
     * remote user typing "07" still lands on channel 7. Channels with no
     * playlist number fall back to their 1-based lineup position, so every
     * painted number is reachable by digits. When two channels carry the same
     * number, the first in the lineup keeps it (deterministic, disclosed in the
     * override manager).
     */
    fun target(chnos: List<String?>, entry: String): Int {
        val wanted = normalize(entry)
        if (wanted.isEmpty()) return -1
        val explicit = chnos.indexOfFirst { raw ->
            val value = normalize(raw.orEmpty())
            value.isNotEmpty() && value == wanted
        }
        if (explicit >= 0) return explicit
        // A subchannel (7.1) is never a positional fallback.
        if (wanted.contains('.')) return -1
        val position = entry.trim().toIntOrNull() ?: return -1
        val index = position - 1
        if (index !in chnos.indices) return -1
        // The fallback belongs to an unnumbered channel only; an explicit
        // number at that position is not the same channel.
        return if (chnos[index].isNullOrBlank()) index else -1
    }

    /**
     * True when [entry] can still become a channel on [chnos] (m11).
     *
     * The guide's overlay uses this to tell "keep typing" from "no such
     * channel": `1` on a lineup that carries 12 is not a miss, while `99` on a
     * lineup that ends at 80 is. Fallback positions count as numbers, so typing
     * a position of an unnumbered channel keeps matching.
     */
    fun couldMatch(chnos: List<String?>, entry: String): Boolean {
        val wanted = normalize(entry)
        if (wanted.isEmpty()) return true
        if (chnos.isEmpty()) return true
        val candidates = chnos.mapIndexed { index, raw ->
            val value = normalize(raw.orEmpty())
            if (value.isEmpty()) (index + 1).toString() else value
        }
        return candidates.any { it == wanted || it.startsWith(wanted) }
    }

    /** The painted number for the channel at [index]: playlist number or position. */
    fun displayNumber(chno: String?, index: Int): String {
        val value = chno?.trim().orEmpty()
        return if (value.isNotEmpty()) value else (index + 1).toString()
    }

    /** Every channel's painted number, in lineup order. */
    fun paintedNumbers(chnos: List<String?>): List<String> =
        chnos.mapIndexed { index, raw -> displayNumber(raw, index) }

    /** Normalized numbers that more than one channel claims, in first-seen order. */
    fun duplicateNumbers(chnos: List<String?>): List<String> {
        val counts = LinkedHashMap<String, Int>()
        chnos.forEach { raw ->
            val value = normalize(raw.orEmpty())
            if (value.isNotEmpty()) counts[value] = (counts[value] ?: 0) + 1
        }
        return counts.filterValues { it > 1 }.keys.toList()
    }

    /** A manager-entered channel number is valid when it is digits, optionally with `.sub`. */
    fun isValidNumber(raw: String): Boolean = VALID_NUMBER.matches(raw.trim())

    /** Canonical override number, or null when [raw] is not a valid channel number. */
    fun normalizedOverride(raw: String): String? {
        val trimmed = raw.trim()
        if (!isValidNumber(trimmed)) return null
        return normalize(trimmed)
    }

    /** Blank for a missing number, otherwise the digits without leading zeros. */
    internal fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (!trimmed.contains('.')) {
            if (!trimmed.all { it.isDigit() }) return trimmed
            return trimmed.trimStart('0').ifEmpty { "0" }
        }
        val head = trimmed.substringBefore('.')
        val tail = trimmed.substringAfter('.')
        if (head.isEmpty() || tail.isEmpty() || !head.all { it.isDigit() } || !tail.all { it.isDigit() }) {
            return trimmed
        }
        val whole = head.trimStart('0').ifEmpty { "0" }
        val fraction = tail.trimEnd('0').ifEmpty { null }
        return if (fraction == null) whole else "$whole.$fraction"
    }
}
