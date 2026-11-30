package com.kennyb1201.kbstream.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The landscape memo's cap rule (spec 2026-11-30, screensaver rotation F4).
 *
 * The memo used to be wiped whole at 512 keys, and every landscape card in the
 * app plus the Browse-shaped screensavers' warm pass share it - so ordinary
 * browsing could empty a warmed screensaver set mid-evening. These tests pin the
 * replacement: one oldest entry leaves per insert, the cap holds, and nothing is
 * ever cleared.
 */
class LandscapeArtMemoTest {

    private fun art(tag: String) = "https://img/$tag.jpg" to "https://img/$tag.png"

    @Test
    fun `inserting past the cap evicts the oldest, never clears`() {
        val memo = LinkedHashMap<String, Pair<String?, String?>>()
        (1..3).forEach { index -> putLandscapeArtMemo(memo, "k$index", art("$index"), maxKeys = 3) }

        putLandscapeArtMemo(memo, "k4", art("4"), maxKeys = 3)

        assertEquals(
            "one out per one in: the map stays AT the cap",
            listOf("k2", "k3", "k4"),
            memo.keys.toList()
        )
        assertNull(
            "the oldest entry is gone, exactly as the LRU shape intends",
            memo["k1"]
        )
        assertTrue(
            "and the newest arrived",
            memo["k4"] == art("4")
        )
    }

    @Test
    fun `re-inserting a key makes it the newest`() {
        val memo = LinkedHashMap<String, Pair<String?, String?>>()
        listOf("a", "b", "c").forEach { putLandscapeArtMemo(memo, it, art(it), maxKeys = 3) }

        putLandscapeArtMemo(memo, "a", art("a2"), maxKeys = 3)
        putLandscapeArtMemo(memo, "d", art("d"), maxKeys = 3)

        assertEquals(
            "b is the oldest now, so b is what leaves",
            listOf("c", "a", "d"),
            memo.keys.toList()
        )
    }

    @Test
    fun `a non-positive cap refuses the write instead of dropping art`() {
        val memo = LinkedHashMap<String, Pair<String?, String?>>()

        putLandscapeArtMemo(memo, "k1", art("1"), maxKeys = 0)

        assertTrue("a caller that passes no cap must not lose the pair", memo.isEmpty())
    }
}
