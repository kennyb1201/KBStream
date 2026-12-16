package com.kennyb1201.kbstream.data.settings

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The save gate for API-key / PIN fields (follow-up 4, 2026-12-15).
 *
 * Field report: a full diagnostics paste landed in TheTVDB key field and saved.
 * A key is one short token, so interior whitespace or a length far beyond any
 * real key is refused with a message; blank stays allowed because that is how a
 * field clears itself.
 */
class ApiKeyValueGuardTest {

    @Test
    fun `a normal key, a UUID and a PIN pass`() {
        assertNull(apiKeyValueRejection("12345"))
        assertNull(apiKeyValueRejection("c9c21c36-2fc3-4e7f-827b-9a3173ad73d0"))
        assertNull(apiKeyValueRejection("4821"))
        assertNull("outer whitespace is trimmed, not refused", apiKeyValueRejection("  abc123  "))
    }

    @Test
    fun `blank is allowed so the field can clear itself`() {
        assertNull(apiKeyValueRejection(""))
        assertNull(apiKeyValueRejection("   "))
    }

    @Test
    fun `a pasted report with spaces or line breaks is refused`() {
        val report = "KBStream diagnostics\napp version 0.9.929\ntvdb: user key configured"
        assertNotNull("a multi-line paste is not a key", apiKeyValueRejection(report))
        assertNotNull("a space in the middle is not a key", apiKeyValueRejection("two words"))
        assertNotNull("a newline in the middle is not a key", apiKeyValueRejection("abc\ndef"))
        assertNotNull("a tab in the middle is not a key", apiKeyValueRejection("abc\tdef"))
        assertNotNull("a NUL control char is not in a key", apiKeyValueRejection("abc\u0000def"))
        assertNotNull("a DEL control char is not in a key", apiKeyValueRejection("abc\u007fdef"))
    }

    @Test
    fun `text far longer than a key is refused`() {
        assertNotNull(
            "one past the cap",
            apiKeyValueRejection("a".repeat(MAX_API_KEY_LENGTH + 1))
        )
        assertNull(
            "the cap itself passes",
            apiKeyValueRejection("a".repeat(MAX_API_KEY_LENGTH))
        )
    }

    @Test
    fun `the refusal says the earlier value is kept`() {
        listOf(
            apiKeyValueRejection("two words"),
            apiKeyValueRejection("a".repeat(MAX_API_KEY_LENGTH + 1))
        ).forEach { line ->
            assertNotNull(line)
            assertTrue("names the refusal: $line", line!!.contains("Refused"))
            assertTrue("says the old value stays: $line", line.contains("earlier value is kept"))
        }
    }
}
