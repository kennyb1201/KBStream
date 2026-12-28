package com.kennyb1201.kbstream.data.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemCaptionRulesTest {
    @Test
    fun `system font scale maps to the four subtitle steps and edge types map forward`() {
        assertEquals(0, SystemCaptionRules.sizeIndexFor(0.75f))
        assertEquals(1, SystemCaptionRules.sizeIndexFor(1.0f))
        assertEquals(2, SystemCaptionRules.sizeIndexFor(1.5f))
        assertEquals(3, SystemCaptionRules.sizeIndexFor(1.8f))
        // Corrected edge mapping: Android edge types are NOT backgrounds.
        assertEquals(0, SystemCaptionRules.edgeIndexFor(0))
        assertEquals(1, SystemCaptionRules.edgeIndexFor(1))
        assertEquals(2, SystemCaptionRules.edgeIndexFor(2))
        assertEquals(1, SystemCaptionRules.edgeIndexFor(3))
        assertEquals(1, SystemCaptionRules.edgeIndexFor(4))
        assertEquals(0, SystemCaptionRules.backgroundIndexFor(0))
        assertEquals(1, SystemCaptionRules.backgroundIndexFor(1))
        assertEquals(1, SystemCaptionRules.backgroundIndexFor(2))
    }

    @Test
    fun `descriptive audio never outranks the language rule`() {
        val picked = SystemCaptionRules.preferredAudioIndex(
            languages = listOf("en", "en", "fr"),
            labels = listOf("English", "English (AD)", "French"),
            preferredLanguage = "en",
            preferDescriptive = true
        ) { tag, want -> tag == want }
        // G4: AD never auto-arms even when the preference is set.
        assertEquals(0, picked)
        assertNull(
            SystemCaptionRules.preferredAudioIndex(
                languages = listOf("en"),
                labels = listOf("Director's Commentary"),
                preferredLanguage = "en",
                preferDescriptive = true
            ) { tag, want -> tag == want }
        )
        assertNull(
            SystemCaptionRules.preferredAudioIndex(
                languages = listOf("en"),
                labels = listOf("English (AD)"),
                preferredLanguage = "en",
                preferDescriptive = true
            ) { tag, want -> tag == want }
        )
        assertFalse(SystemCaptionRules.isMainAudioLabel("Director's Commentary"))
        assertFalse(SystemCaptionRules.isMainAudioLabel("English (AD)"))
        assertTrue(SystemCaptionRules.isMainAudioLabel("English 5.1"))
    }

    @Test
    fun `without descriptive preference the first language match wins`() {
        val picked = SystemCaptionRules.preferredAudioIndex(
            languages = listOf("en", "en", "fr"),
            labels = listOf("English", "English (AD)", "French"),
            preferredLanguage = "en",
            preferDescriptive = false
        ) { tag, want -> tag == want }
        assertEquals(0, picked)
        assertNull(
            SystemCaptionRules.preferredAudioIndex(emptyList(), emptyList(), "en", true)
        )
    }

    @Test
    fun `descriptive labels are detected and ordinary labels are not`() {
        assertTrue(SystemCaptionRules.isDescriptiveLabel("English (AD)"))
        assertTrue(SystemCaptionRules.isDescriptiveLabel("Audio Description"))
        assertFalse(SystemCaptionRules.isDescriptiveLabel("English 5.1"))
    }
}
