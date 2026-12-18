package com.kennyb1201.kbstream.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceSearchRulesTest {
    @Test
    fun `best catalog match wins over a gibberish first result`() {
        assertEquals(
            "Severance",
            VoiceSearchRules.bestTranscript(listOf("sever ants", "Severance"), listOf("Severance"))
        )
        assertEquals("first", VoiceSearchRules.bestTranscript(listOf(" first "), emptyList()))
        assertNull(VoiceSearchRules.bestTranscript(emptyList(), listOf("x")))
    }
}
