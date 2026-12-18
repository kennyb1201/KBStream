package com.kennyb1201.kbstream.data.wear

import com.kennyb1201.kbstream.data.widget.CwWidgetRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WearCompanionRulesTest {
    private fun row() = CwWidgetRow(
        parentType = "series",
        parentId = "tt1",
        streamId = "s1",
        showTitle = "Show",
        episodeTitle = "Ep 1",
        season = 1,
        episode = 1,
        isResume = true,
        positionMs = 1200L
    )

    @Test
    fun `active profile rows survive and another profile is isolated`() {
        val state = WearCompanionRules.fromRows("kid", "kid", listOf(row()))
        assertEquals(1, state.rows.size)
        assertEquals("Show", state.rows.first().title)

        val other = WearCompanionRules.fromRows("parent", "kid", listOf(row()))
        assertTrue(other.rows.isEmpty())
    }
}
