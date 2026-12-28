package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D4: case-fold + whitespace-collapse group identity and Ungrouped. */
class IptvGroupIdentityTest {

    @Test
    fun `case and whitespace variants share one identity and keep first-seen display`() {
        assertEquals("sports", IptvGroupIdentity.identity("Sports"))
        assertEquals("sports", IptvGroupIdentity.identity("SPORTS"))
        assertEquals("sports", IptvGroupIdentity.identity("  Sports  "))
        assertEquals("sports hd", IptvGroupIdentity.identity("Sports\t  HD"))
        assertEquals("Sports HD", IptvGroupIdentity.display("  Sports \t  HD "))
        val first = IptvGroupIdentity.firstSeen(
            listOf("Sports", "SPORTS", "  Sports  ", "News", "news")
        )
        assertEquals(listOf("sports", "news"), first.keys.toList())
        assertEquals(listOf("Sports", "News"), first.values.toList())
    }

    @Test
    fun `blank titles map to the Ungrouped identity`() {
        assertEquals("ungrouped", IptvGroupIdentity.identity(null))
        assertEquals("ungrouped", IptvGroupIdentity.identity(""))
        assertEquals("ungrouped", IptvGroupIdentity.identity("   "))
        assertTrue(IptvGroupIdentity.isUngrouped(" \t "))
        assertFalse(IptvGroupIdentity.hasLabel("   "))
        assertEquals("Ungrouped", IptvGroupIdentity.firstSeen(listOf<String?>("", null)).values.single())
    }

    @Test
    fun `pinned labels are identity-matched and hidden sets canonicalize`() {
        assertTrue(IptvGroupIdentity.isPinned("all"))
        assertTrue(IptvGroupIdentity.isPinned("  FAVORITES "))
        assertTrue(IptvGroupIdentity.isPinned("Recent"))
        assertFalse(IptvGroupIdentity.isPinned("Sports"))
        assertEquals(
            linkedSetOf("sports", "ungrouped", "all"),
            IptvGroupIdentity.canonicalSet(listOf("Sports", "SPORTS", "", "All"))
        )
    }
}
