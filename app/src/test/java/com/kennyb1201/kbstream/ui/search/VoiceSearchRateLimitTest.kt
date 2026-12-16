package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSearchRateLimitTest {

    @Test
    fun `a burst is capped and the window slides`() {
        VoiceSearchRateLimit.resetForTest()
        val start = 1_000L
        repeat(VoiceSearchRateLimit.MAX_REQUESTS) { index ->
            assertTrue("request $index is allowed", VoiceSearchRateLimit.allow(start + index))
        }
        assertFalse("the next request in the same window is refused", VoiceSearchRateLimit.allow(start + 100))

        assertTrue(
            "after the window the oldest request expires",
            VoiceSearchRateLimit.allow(start + VoiceSearchRateLimit.WINDOW_MS)
        )
        VoiceSearchRateLimit.resetForTest()
    }

    @Test
    fun `the activity checks the limiter before any lookup`() {
        val root = findSourceRoot()
        val activity = File(root, "com/kennyb1201/kbstream/ui/search/VoiceSearchActivity.kt")
            .readText()
        val call = activity.indexOf("VoiceSearchRateLimit.allow()")
        val lookup = activity.indexOf("openSpokenTitle(")
        assertTrue("the limiter must run in onCreate", call >= 0)
        assertTrue("the limiter must run before any spoken-title lookup", call < lookup)
        assertTrue(activity.contains("if (!VoiceSearchRateLimit.allow()) {"))
    }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
