package com.kennyb1201.kbstream.data.addon

import com.kennyb1201.kbstream.data.badges.StreamBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SourcePicker Batch B: kids paint sanitization and derived facts.
 */
class KidsStreamSanitizerTest {

    private fun unsafeRow() = Stream(
        name = "AIOStreams",
        title = "Fucked Up Movie 1080p 2.0 GB English",
        description = "Watch at https://evil.example/file.mkv?token=SECRET123",
        url = "https://cdn.example/movie.mkv",
        addonName = "AIOStreams",
        badges = listOf(
            StreamBadge(name = "PackArt", imageURL = "https://img.example/pack.png"),
            StreamBadge(name = "HD")
        )
    )

    @Test
    fun `adult profiles paint the row verbatim`() {
        val row = unsafeRow()
        assertSame(row, KidsStreamSanitizer.sanitizeForPaint(row, kids = false))
        assertTrue(KidsStreamSanitizer.displayText(row, kids = false).contains("Fucked Up Movie"))
        assertTrue(KidsStreamSanitizer.displayText(row, kids = false).contains("SECRET123"))
        assertEquals(row.badges, KidsStreamSanitizer.badges(row, kids = false))
    }

    @Test
    fun `kids never paint profane release text or a token bearing URL`() {
        val row = unsafeRow()
        val paint = KidsStreamSanitizer.sanitizeForPaint(row, kids = true)
        val paintedText = listOfNotNull(paint.name, paint.title, paint.description).joinToString(" ")
        assertFalse(paintedText.contains("Fucked", ignoreCase = true))
        assertFalse(paintedText.contains("evil.example", ignoreCase = true))
        assertFalse(paintedText.contains("SECRET123"))
        assertFalse(paintedText.contains("https://", ignoreCase = true))
        assertFalse(paintedText.contains("token", ignoreCase = true))
        assertTrue(paintedText.contains("1080p"))
        assertTrue(paintedText.contains("2.0 GB"))
        assertTrue(paintedText.contains("English"))
        assertFalse(KidsStreamSanitizer.displayText(row, kids = true).contains("Fucked"))
        assertFalse(KidsStreamSanitizer.rowLabel(row, kids = true).contains("SECRET123"))
    }

    @Test
    fun `kids rows keep no badge pack image chip and derive fact chips`() {
        val row = unsafeRow()
        val badges = KidsStreamSanitizer.badges(row, kids = true)
        assertTrue("remote image chip is suppressed", badges.none { it.name == "PackArt" })
        assertTrue("text-only pack chip still paints", badges.any { it.name == "HD" })
        assertTrue("no badge may carry a remote image", badges.all { it.imageURL.isBlank() })
        assertTrue(badges.any { it.name == "1080p" })
        assertTrue(badges.any { it.name == "2.0 GB" })
    }

    @Test
    fun `url host and token fields are masked on kids but not on adult`() {
        assertEquals("https://evil.example/a?token=x", KidsStreamSanitizer.safeText("https://evil.example/a?token=x", false))
        assertNull(KidsStreamSanitizer.safeText("https://evil.example/a?token=x", true))
        assertNull(KidsStreamSanitizer.safeText("visit evil.example now", true))
        assertNull(KidsStreamSanitizer.safeText("password=hunter2", true))
        assertNull(KidsStreamSanitizer.safeText("An Adult Spoiler Title", true))
        assertEquals("Paw Patrol", KidsStreamSanitizer.safeText("Paw Patrol", true))
        assertNull("blocked words apply to labels too", KidsStreamSanitizer.safeLabel("Fucked Up Addon", true))
        assertNull("adult labels stay off kids", KidsStreamSanitizer.safeLabel("Adult XXX", true))
        assertEquals("ProfileEdit", KidsStreamSanitizer.safeLabel("ProfileEdit", true))
        assertEquals("Paw Patrol", KidsStreamSanitizer.safeLabel("Paw Patrol", true))
    }

    @Test
    fun `url-only kids rows fall back to derived facts or the safe unavailable label`() {
        val urlOnly = Stream(
            name = "https://cdn.example/live/user/pass/1.ts?token=secret",
            title = "https://cdn.example/file.mkv",
            description = "https://cdn.example/desc"
        )
        val kidsLabel = KidsStreamSanitizer.rowLabel(urlOnly, kids = true)
        assertTrue(kidsLabel.isNotBlank())
        assertFalse(kidsLabel.contains("http"))
        assertFalse(kidsLabel.contains("cdn.example"))
        assertFalse(kidsLabel.contains("secret"))
        val kidsText = KidsStreamSanitizer.displayText(urlOnly, kids = true)
        assertTrue(kidsText.isNotBlank())
        assertFalse(kidsText.contains("http"))
        assertFalse(kidsText.contains("cdn.example"))
        assertFalse(kidsText.contains("secret"))
        val withFacts = urlOnly.copy(title = null, description = "1080p 2.0 GB English")
        val fallback = KidsStreamSanitizer.rowLabel(withFacts, kids = true)
        assertTrue(fallback, fallback.contains("1080p"))
        assertFalse(fallback, fallback.contains("http"))
    }

    @Test
    fun `cloud filenames go through the same kids gate and adult stays verbatim`() {
        val cloud = Stream(
            name = "TorBox Cloud",
            title = "Adult XXX Porn 1080p.mkv",
            description = "Fucked Up Release"
        )
        val adultText = KidsStreamSanitizer.displayText(cloud, kids = false)
        assertTrue(adultText.contains("Adult XXX Porn"))
        val kidsText = KidsStreamSanitizer.displayText(cloud, kids = true)
        assertFalse(kidsText.contains("Adult", ignoreCase = true))
        assertFalse(kidsText.contains("XXX", ignoreCase = true))
        assertFalse(kidsText.contains("Porn", ignoreCase = true))
        assertFalse(kidsText.contains("Fucked", ignoreCase = true))
        assertTrue(kidsText.contains("1080p"))
    }
}
