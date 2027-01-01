package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Ticket 2027-01-01, Batches B/C: display-name classification and id forms. */
class ShowNameHealTest {

    @Test
    fun `displayName classes split real, placeholder and raw id`() {
        assertEquals("real", showNameDisplayClass("The Studio"))
        assertEquals("placeholder", showNameDisplayClass(UNKNOWN_SHOW_NAME))
        assertEquals("placeholder", showNameDisplayClass(UNKNOWN_SHOW_NAME.lowercase()))
        assertEquals("placeholder", showNameDisplayClass("   "))
        assertEquals("placeholder", showNameDisplayClass(null))
        assertEquals("raw-id", showNameDisplayClass("tmdb:12345"))
        assertEquals("raw-id", showNameDisplayClass("tt1234567"))
        assertEquals("raw-id", showNameDisplayClass("1917"))
    }

    @Test
    fun `usableShowName rejects placeholder and id but keeps real titles`() {
        assertEquals("The Studio", usableShowName("The Studio"))
        assertNull(usableShowName(UNKNOWN_SHOW_NAME))
        assertNull(usableShowName("tmdb:12345"))
        assertNull(usableShowName(""))
    }

    @Test
    fun `history lookup checks both raw parentId and tmdb flavor`() {
        assertEquals(listOf("tmdb:42", "42"), showHistoryParentIdForms("tmdb:42"))
        assertEquals(listOf("42", "tmdb:42"), showHistoryParentIdForms("42"))
        assertEquals(listOf("tt1234567"), showHistoryParentIdForms("tt1234567"))
        assertEquals(emptyList<String>(), showHistoryParentIdForms(" "))
    }
}
