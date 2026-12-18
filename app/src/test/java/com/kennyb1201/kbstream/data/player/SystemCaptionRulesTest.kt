package com.kennyb1201.kbstream.data.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemCaptionRulesTest {
    @Test
    fun `system font scale maps to the three subtitle steps`() {
        assertEquals(0, SystemCaptionRules.sizeIndexFor(0.75f))
        assertEquals(1, SystemCaptionRules.sizeIndexFor(1.0f))
        assertEquals(2, SystemCaptionRules.sizeIndexFor(1.5f))
        assertEquals(0, SystemCaptionRules.backgroundIndexFor(0))
        assertEquals(1, SystemCaptionRules.backgroundIndexFor(2))
        assertEquals(2, SystemCaptionRules.backgroundIndexFor(1))
    }

    @Test
    fun `descriptive audio never outranks the language rule`() {
        val picked = SystemCaptionRules.preferredAudioIndex(
            languages = listOf("en", "en", "fr"),
            labels = listOf("English", "English (AD)", "French"),
            preferredLanguage = "en",
            preferDescriptive = true
        ) { tag, want -> tag == want }
        assertEquals(1, picked)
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
