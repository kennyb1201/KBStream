package com.kennyb1201.kbstream.data.addon

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Link-only add-on streams (2026-12-06).
 *
 * Stremio lets a row be a LINK (`externalUrl`) or a YouTube video (`ytId`)
 * instead of a file. This app modelled neither, so such a row was drawn in the
 * picker and did nothing when pressed - the launch reads `stream.url`.
 */
class StreamExternalTargetTest {

    @Test
    fun `an external url is opened when the row has no file`() {
        assertEquals(
            "https://example.com/watch/1",
            externalTargetUrlOf(
                url = null,
                infoHash = null,
                externalUrl = " https://example.com/watch/1 ",
                ytId = null
            )
        )
    }

    @Test
    fun `a youtube id becomes its watch url`() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            externalTargetUrlOf(url = null, infoHash = null, externalUrl = null, ytId = " dQw4w9WgXcQ ")
        )
    }

    @Test
    fun `the file always wins over the link`() {
        // A row with a playable url (or a hash the walk can prepare) is a file
        // with a page beside it; sending it to a browser would lose playback.
        assertNull(
            externalTargetUrlOf(
                url = "https://cdn/file.mkv",
                infoHash = null,
                externalUrl = "https://example.com/page",
                ytId = "abc"
            )
        )
        assertNull(
            externalTargetUrlOf(
                url = null,
                infoHash = "ABCDEF0123",
                externalUrl = "https://example.com/page",
                ytId = "abc"
            )
        )
    }

    @Test
    fun `no link and no file is nothing to open`() {
        assertNull(externalTargetUrlOf(null, null, null, null))
        assertNull(externalTargetUrlOf(null, null, "   ", "  "))
        assertNull(externalTargetUrlOf("", "  ", "", ""))
    }

    @Test
    fun `the model exposes the rule and the shell opens it`() {
        val main = find("app/src/main/java")
        val models = File(main, "com/kennyb1201/kbstream/data/addon/StremioModels.kt").readText()
        val activity = File(main, "com/kennyb1201/kbstream/MainActivity.kt").readText()

        assertTrue(
            "the wire fields are modelled",
            models.contains("val externalUrl: String? = null") &&
                models.contains("val ytId: String? = null")
        )
        assertTrue(
            "and the accessor is the pure rule",
            models.contains("get() = externalTargetUrlOf(url, infoHash, externalUrl, ytId)")
        )
        assertTrue(
            "the press handler branches before it reads stream.url",
            activity.contains("onStreamSelected = streamPick@{") &&
                activity.indexOf("stream.externalTargetUrl") in 1 until
                activity.indexOf("val streamUrl =\n                        stream.url.orEmpty()")
        )
        assertTrue(
            "an unopenable link says so instead of swallowing the press",
                            activity.contains("Intent(Intent.ACTION_VIEW, Uri.parse(externalTarget))") &&
                activity.contains("R.string.streams_no_app_can_open")
        )
    }

    private fun find(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("project root not found")
    }
}
