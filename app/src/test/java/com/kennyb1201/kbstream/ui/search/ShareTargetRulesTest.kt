package com.kennyb1201.kbstream.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareTargetRulesTest {
    @Test
    fun `shared subject wins, otherwise URL path becomes the query`() {
        assertEquals(
            "Severance",
            ShareTargetRules.extractQuery("https://example.com/x", "Severance")
        )
        assertEquals(
            "watch",
            ShareTargetRules.extractQuery("https://youtube.com/watch?v=abc", null)
        )
        assertEquals(
            "Dune Part Two",
            ShareTargetRules.extractQuery("Dune Part Two", null)
        )
        assertNull(ShareTargetRules.extractQuery("   ", null))
    }
}
