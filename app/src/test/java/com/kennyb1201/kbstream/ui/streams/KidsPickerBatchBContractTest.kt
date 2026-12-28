package com.kennyb1201.kbstream.ui.streams

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.allowedExternalTargetUrl
import com.kennyb1201.kbstream.data.addon.encodeYouTubeId
import com.kennyb1201.kbstream.data.addon.externalTargetRefusedOf
import com.kennyb1201.kbstream.data.addon.externalTargetUrlOf
import com.kennyb1201.kbstream.data.download.DownloadFailureCode
import com.kennyb1201.kbstream.data.download.DownloadGate
import com.kennyb1201.kbstream.data.download.DownloadGates
import com.kennyb1201.kbstream.data.download.DownloadText
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SourcePicker Batch B contract: kids paint, link, download and cloud wiring
 * across TV, phone and both in-player pickers.
 */
class KidsPickerBatchBContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun flat(path: String): String = source(path).replace(Regex("\\s+"), " ")

    @Test
    fun `external schemes are allowlisted and youtube ids are encoded`() {
        assertEquals("https://example.com/a", externalTargetUrlOf(null, null, " https://example.com/a ", null))
        assertNull(externalTargetUrlOf(null, null, "intent://scan/#Intent;scheme=zxing;end", null))
        assertNull(externalTargetUrlOf(null, null, "file:///sdcard/x.mp4", null))
        assertNull(externalTargetUrlOf(null, null, "javascript:alert(1)", null))
        assertNull(allowedExternalTargetUrl("intent:foo"))
        assertTrue(externalTargetRefusedOf(null, null, "file:///sdcard/x.mp4", null))
        assertFalse(externalTargetRefusedOf(null, null, "https://example.com/a", null))
        assertFalse(externalTargetRefusedOf("https://cdn.example/file.mkv", null, "file:///x", null))

        val encoded = externalTargetUrlOf(null, null, null, "a&b=c?d#e f")
        assertEquals("https://www.youtube.com/watch?v=a%26b%3Dc%3Fd%23e%20f", encoded)
        assertEquals("dQw4w9WgXcQ", encodeYouTubeId("dQw4w9WgXcQ"))
    }

    @Test
    fun `download gate hides the action on kids and enqueue refuses`() {
        val row = Stream(name = "A", url = "https://cdn.example/file.mkv")
        assertTrue(DownloadGates.evaluate(row, isLiveChannel = false, online = true) is DownloadGate.Allowed)
        assertEquals(
            DownloadGate.Hidden,
            DownloadGates.evaluate(row, isLiveChannel = false, online = true, kidsProfile = true)
        )
        val reason = DownloadText.failureReason(DownloadFailureCode.KIDS_REFUSED)
        assertTrue(!reason.isNullOrBlank())

        val manager = flat("com/kennyb1201/kbstream/data/download/DownloadsManager.kt")
        assertTrue(manager.contains("kidsCeilingForProfile(app, profileId) != null"))
        assertTrue(manager.contains("KIDS_REFUSED"))
        val actions = flat("com/kennyb1201/kbstream/ui/mobile/DownloadActions.kt")
        assertTrue(actions.contains("ProfileManager.activeProfile.value?.kidsMaxAge != null"))
        assertTrue(actions.contains("R.string.detail_kids_blocked"))
    }

    @Test
    fun `all three picker surfaces sanitize rows and suppress remote badge images`() {
        val tv = flat("com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt")
        val phone = flat("com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt")
        val native = flat("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val mpv = flat("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        listOf("TV" to tv, "phone" to phone, "native" to native, "MPV" to mpv).forEach { (name, surface) ->
            assertTrue("$name must use the kids sanitizer", surface.contains("KidsStreamSanitizer.sanitizeForPaint("))
            assertTrue(
                "$name must track the active profile's kids ceiling",
                surface.contains("kidsMaxAge != null") || surface.contains("activeKidsMaxAge() != null")
            )
        }
        assertTrue(tv.contains("allowRemoteImages = !kids"))
        assertTrue(phone.contains("allowRemoteImages = !kids"))
        assertTrue(phone.contains("kidsProfile = kidsProfile"))
        assertTrue(native.contains("allowBadgeImages = !isKids"))
        assertTrue(mpv.contains("allowBadgeImages = !isKids"))

        val chip = flat("com/kennyb1201/kbstream/ui/components/StreamBadgeChip.kt")
        assertTrue(chip.contains("badge.imageURL.isNotBlank() && allowRemoteImages"))
        val adapter = flat("com/kennyb1201/kbstream/ui/player/PickerAdapter.kt")
        assertTrue(adapter.contains("bindBadgeRow(holder.badges, item.badges, item.allowBadgeImages)"))
        assertTrue(adapter.contains("badge.imageURL.isNotBlank() && allowRemoteImages"))
    }

    @Test
    fun `link presses are gated on kids and allowlisted on adult in shell and players`() {
        val main = flat("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(main.contains("stream.externalTargetUrl"))
        assertTrue(main.contains("allowedExternalTargetUrl(externalTarget)"))
        assertTrue(main.contains("activeProfile.value?.kidsMaxAge"))
        assertTrue(main.contains("R.string.streams_kids_link_blocked"))
        assertTrue(main.contains("externalTargetRefusedOf("))
        assertTrue(main.contains("Intent(Intent.ACTION_VIEW, Uri.parse(externalTarget))"))

        val native = flat("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val mpv = flat("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        listOf("native" to native, "MPV" to mpv).forEach { (name, player) ->
            assertTrue("$name must gate link rows", player.contains("allowedExternalTargetUrl(externalTarget)"))
            assertTrue("$name must show the kids notice", player.contains("R.string.streams_kids_link_blocked"))
        }
    }
}
