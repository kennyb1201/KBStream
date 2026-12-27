package com.kennyb1201.kbstream.data.iptv

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Channel-number entry: what a remote's digits mean.
 *
 * The player tunes on the result of [ChannelNumberEntry.target], so a wrong
 * answer here changes which channel the user lands on — including the case
 * where a playlist ships no channel numbers at all, which is common enough
 * that "type a number and nothing happens" would read as a broken feature.
 */
class ChannelNumberEntryTest {

    // ── digit decoding ──────────────────────────────────────────────

    @Test
    fun `top-row digits decode`() {
        assertEquals(0, ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_0))
        assertEquals(7, ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_7))
        assertEquals(9, ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_9))
    }

    @Test
    fun `numpad digits decode the same way`() {
        assertEquals(0, ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_NUMPAD_0))
        assertEquals(4, ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_NUMPAD_4))
        assertEquals(9, ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_NUMPAD_9))
    }

    @Test
    fun `non-digit keys carry no digit`() {
        assertNull(ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_DPAD_UP))
        assertNull(ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(ChannelNumberEntry.digitFor(KeyEvent.KEYCODE_CHANNEL_UP))
    }

    // ── accumulation ────────────────────────────────────────────────

    @Test
    fun `digits accumulate`() {
        var entry = ""
        listOf(1, 2, 0, 4).forEach { entry = ChannelNumberEntry.push(entry, it) }
        assertEquals("1204", entry)
    }

    @Test
    fun `entry stops at the digit limit`() {
        var entry = "1234"
        // A fifth press must be ignored rather than shifting a channel away.
        entry = ChannelNumberEntry.push(entry, 5)
        assertEquals("1234", entry)
        assertEquals(ChannelNumberEntry.MAX_DIGITS, entry.length)
    }

    @Test
    fun `dot keys type subchannels like 7_1`() {
        assertTrue(ChannelNumberEntry.isDotKey(KeyEvent.KEYCODE_PERIOD))
        assertTrue(ChannelNumberEntry.isDotKey(KeyEvent.KEYCODE_NUMPAD_DOT))
        assertFalse(ChannelNumberEntry.isDotKey(KeyEvent.KEYCODE_7))
        var entry = ""
        "7.1".forEach { ch -> entry = ChannelNumberEntry.pushChar(entry, ch) }
        assertEquals("7.1", entry)
        // A second dot or a leading dot is refused.
        assertEquals("7.1", ChannelNumberEntry.pushChar(entry, '.'))
        assertEquals("", ChannelNumberEntry.pushChar("", '.'))
    }

    // ── matching ────────────────────────────────────────────────────

    private val numbered = listOf("101", "102", "1204", null, "  ")

    @Test
    fun `an exact channel number matches`() {
        assertEquals(1, ChannelNumberEntry.target(numbered, "102"))
        assertEquals(2, ChannelNumberEntry.target(numbered, "1204"))
    }

    @Test
    fun `leading zeros are ignored`() {
        // Remote users type 07 for channel 7, however many zeros they add.
        assertEquals(1, ChannelNumberEntry.target(numbered, "0102"))
        assertEquals(1, ChannelNumberEntry.target(numbered, "000102"))
    }

    @Test
    fun `a number absent from the lineup does not match`() {
        assertEquals(-1, ChannelNumberEntry.target(numbered, "999"))
        // Prefixes are not matches: "12" is not channel "1204".
        assertEquals(-1, ChannelNumberEntry.target(numbered, "12"))
    }

    @Test
    fun `blank entries never match`() {
        assertEquals(-1, ChannelNumberEntry.target(numbered, ""))
        assertEquals(-1, ChannelNumberEntry.target(numbered, "   "))
    }

    @Test
    fun `blank channel numbers are skipped, not treated as zero`() {
        // A null / whitespace chno must not answer to "0".
        assertEquals(-1, ChannelNumberEntry.target(listOf(null, "  ", "5"), "0"))
        assertEquals(2, ChannelNumberEntry.target(listOf(null, "  ", "5"), "5"))
    }

    @Test
    fun `a playlist with no numbers falls back to positions`() {
        val unnumbered = listOf(null, "", null, null)
        assertEquals(0, ChannelNumberEntry.target(unnumbered, "1"))
        assertEquals(3, ChannelNumberEntry.target(unnumbered, "4"))
    }

    @Test
    fun `positions outside the lineup do not match`() {
        val unnumbered = listOf(null, null)
        assertEquals(-1, ChannelNumberEntry.target(unnumbered, "0"))
        assertEquals(-1, ChannelNumberEntry.target(unnumbered, "3"))
        assertEquals(-1, ChannelNumberEntry.target(emptyList(), "1"))
    }

    // ── the partial-entry check ─────────────────────────────────────

    @Test
    fun `a prefix that some channel still starts with could match`() {
        // m11: the Guide shows "No channel N" on a real miss. Saying it while
        // the digits are still the beginning of a channel number would call a
        // channel the viewer is halfway through typing nonexistent.
        val lineup = listOf("12", "125", "7", null)
        assertTrue(ChannelNumberEntry.couldMatch(lineup, "1"))
        assertTrue(ChannelNumberEntry.couldMatch(lineup, "12"))
        assertTrue(ChannelNumberEntry.couldMatch(lineup, "125"))
        assertTrue("leading zeros still match the normalised number",
            ChannelNumberEntry.couldMatch(lineup, "07"))
    }

    @Test
    fun `digits no channel starts with are a real miss`() {
        val lineup = listOf("12", "125", "7")
        assertFalse(ChannelNumberEntry.couldMatch(lineup, "2"))
        assertFalse(ChannelNumberEntry.couldMatch(lineup, "13"))
    }

    @Test
    fun `an unnumbered lineup or an empty entry is never a miss`() {
        // F4: painted fallback numbers count as numbers, so a partial entry that
        // can still become a position could match; an empty entry is not a
        // search at all and an empty lineup can never be called a miss.
        assertTrue(ChannelNumberEntry.couldMatch(listOf(null, "", null), "2"))
        assertFalse(ChannelNumberEntry.couldMatch(listOf(null, "", null), "9"))
        assertTrue(ChannelNumberEntry.couldMatch(listOf("12"), ""))
        assertTrue(ChannelNumberEntry.couldMatch(emptyList(), "9"))
    }

    @Test
    fun `unnumbered channels fall back to position even beside numbered ones`() {
        // F4: a channel with no number gets its 1-based position painted and is
        // reachable by digits. A numbered channel at that position is NOT a
        // positional match: "1" must not land on channel 9.
        val oneNumbered = listOf("9", null, null)
        assertEquals(1, ChannelNumberEntry.target(oneNumbered, "2"))
        assertEquals(2, ChannelNumberEntry.target(oneNumbered, "3"))
        assertEquals(-1, ChannelNumberEntry.target(oneNumbered, "1"))
        // Explicit numbers still win over positions.
        assertEquals(0, ChannelNumberEntry.target(listOf(null, "1"), "1"))
    }

    @Test
    fun `subchannel numbers are typeable and never positional`() {
        val locals = listOf("7.1", "7.2", "7")
        assertEquals(0, ChannelNumberEntry.target(locals, "7.1"))
        assertEquals(1, ChannelNumberEntry.target(locals, "07.2"))
        assertEquals(2, ChannelNumberEntry.target(locals, "7"))
        assertEquals(-1, ChannelNumberEntry.target(locals, "7.3"))
    }

    @Test
    fun `duplicates resolve first-in-lineup and are disclosed`() {
        val chnos = listOf("12", "12", null, "5", "05")
        assertEquals(0, ChannelNumberEntry.target(chnos, "12"))
        assertEquals(listOf("12", "5"), ChannelNumberEntry.duplicateNumbers(chnos))
        assertEquals(listOf("12", "12", "3", "5", "05"), ChannelNumberEntry.paintedNumbers(chnos))
    }

    @Test
    fun `override numbers are validated and normalised`() {
        assertEquals("7.1", ChannelNumberEntry.normalizedOverride(" 07.10 "))
        assertEquals("12", ChannelNumberEntry.normalizedOverride("012"))
        assertNull(ChannelNumberEntry.normalizedOverride("abc"))
        assertNull(ChannelNumberEntry.normalizedOverride("7.1.2"))
        assertNull(ChannelNumberEntry.normalizedOverride(""))
    }
}
