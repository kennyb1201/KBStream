package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.sync.AvatarRules
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E/G3 remainder: valid host scope, avatar registration/slot denominator, rate trap and preview landscape. */
class EG3RemainderTest {

    private fun read(relative: String, sourceSet: String = "main"): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/$sourceSet/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Test
    fun `valid DNS hosts with numeric labels are accepted while shorthand literals stay blocked`() {
        listOf(
            "https://123.example.com/avatar.png",
            "https://media.4.example/avatar.png",
            "https://api.1.2.test/a.png?x=1",
            "https://cdn.example.com./a.png"
        ).forEach { url ->
            assertEquals("valid host $url", url, AvatarRules.safeRemoteUrl(url))
        }
        listOf(
            "https://127.1/avatar.png",
            "https://0x7f.0.0.1/avatar.png",
            "https://2130706433/avatar.png",
            "https://10.0.0.5/a.png"
        ).forEach { url ->
            assertNull("shorthand/private $url must stay blocked", AvatarRules.safeRemoteUrl(url))
        }
    }

    @Test
    fun `only sanitized avatar URLs and bounded data URIs register for the avatar lane`() {
        val arbiter = DecoderArbiter(totalSlots = 2, reservedHeroSlots = 1, avatarSlots = 1)
        arbiter.resetForTest()
        val valid = "https://cdn.example.com/avatar.png"
        val invalid = "http://cdn.example.com/avatar.png"
        val huge = "data:image/png;base64," + "A".repeat(AvatarRules.MAX_AVATAR_DATA_CHARS)
        arbiter.noteAvatarUrl(valid, nowMs = 1_000L)
        arbiter.noteAvatarUrl(invalid, nowMs = 1_000L)
        arbiter.noteAvatarUrl("https://192.168.1.2/a.png", nowMs = 1_000L)
        assertTrue(arbiter.isAvatarUrl(valid, nowMs = 1_000L))
        assertFalse(arbiter.isAvatarUrl(invalid, nowMs = 1_000L))
        assertFalse(arbiter.isAvatarUrl("https://192.168.1.2/a.png", nowMs = 1_000L))
        assertFalse("oversized data URI is not avatar-lane exempt", arbiter.isAvatarUrl(huge, nowMs = 1_000L))
        assertFalse(
            "registration expires back to the shared lanes",
            arbiter.isAvatarUrl(valid, nowMs = 1_000L + AVATAR_URL_REGISTRATION_TTL_MS + 1L)
        )
    }

    @Test
    fun `avatar slot is bounded and the request denominator counts queued requests once`() = runBlocking {
        val arbiter = DecoderArbiter(totalSlots = 2, reservedHeroSlots = 1, avatarSlots = 1)
        arbiter.resetForTest()
        val releaseFirst = CompletableDeferred<Unit>()
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val one = launch(start = CoroutineStart.UNDISPATCHED) {
            arbiter.withAvatarSlot {
                firstStarted.complete(Unit)
                releaseFirst.await()
            }
        }
        firstStarted.await()
        val two = launch(start = CoroutineStart.UNDISPATCHED) {
            arbiter.withAvatarSlot { secondStarted.complete(Unit) }
        }
        assertEquals(1, arbiter.avatarActiveForTest())
        assertEquals(1, arbiter.avatarWaitingForTest())
        assertFalse("second avatar waits behind the bounded slot", secondStarted.isCompleted)
        // Shared lanes stayed free: the avatar lane never consumes hero/card slots.
        assertEquals(0, arbiter.activeCountForTest())
        releaseFirst.complete(Unit)
        withTimeout(1_000L) { one.join() }
        withTimeout(1_000L) { two.join() }
        assertTrue(secondStarted.isCompleted)
        assertEquals(0, arbiter.avatarActiveForTest())
        val line = arbiter.line()
        assertTrue(line, line.contains("totalSlots=3"))
        assertTrue(line, line.contains("avatarSlots=1"))
        assertTrue("two requested avatar decodes are the denominator", line.contains("avatarRequests=2"))
        assertTrue(line, line.contains("avatarQueue=1"))
        assertEquals("shared slots unaffected by avatar lane", 2, line.substringAfter("slots=").substringBefore(" ").toInt())
    }

    @Test
    fun `avatar registration happens before AsyncImage and is no longer a delayed effect`() {
        listOf(
            "com/kennyb1201/kbstream/ui/components/touch/ProfileAvatar.kt",
            "com/kennyb1201/kbstream/ui/profiles/ProfilePickerScreen.kt",
            "com/kennyb1201/kbstream/ui/home/HomeScreen.kt",
            "com/kennyb1201/kbstream/ui/profiles/ProfileEditScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/ProfileEditScreenMobile.kt"
        ).forEach { path ->
            val source = read(path)
            assertFalse("$path must not wait for LaunchedEffect to register", source.contains("LaunchedEffect(customAvatarUrl) {\n        decoderArbiter.noteAvatarUrl"))
            assertFalse(path, source.contains("LaunchedEffect(customAvatarUrl) { decoderArbiter.noteAvatarUrl"))
            val registerAt = listOf(
                "decoderArbiter.noteAvatarUrl(customAvatarUrl)",
                "decoderArbiter.noteAvatarUrl(shownCustomUrl)"
            ).map { source.indexOf(it) }.filter { it >= 0 }.minOrNull()
            assertTrue("$path registers synchronously", registerAt != null)
            assertTrue(
                "$path registration comes before AsyncImage",
                registerAt!! < source.indexOf("AsyncImage(")
            )
        }
        val arbiter = read("com/kennyb1201/kbstream/ui/components/DecoderArbiter.kt")
        assertTrue(arbiter.contains("AvatarRules.safeRemoteUrl(url) == null"))
        assertTrue(arbiter.contains("totalSlots=\${totalSlots + avatarSlots}"))
    }

    @Test
    fun `rate Remove row passes Down through and previews handle landscape geometry`() {
        val chrome = read("com/kennyb1201/kbstream/ui/player/PlayerChrome.kt")
        assertFalse(
            "Down on Remove must not be consumed",
            chrome.contains("KEYCODE_DPAD_DOWN && option === remove -> true")
        )
        assertTrue(
            "Remove row carries the explicit next panel stop",
            chrome.contains("remove.nextFocusDownId = if (savedDoorDownId == View.NO_ID)")
        )
        val settings = read("com/kennyb1201/kbstream/ui/settings/SubtitleStylePreview.kt")
        assertTrue(settings.contains("internal fun posterPreviewTileSize("))
        assertTrue(settings.contains("landscapeTileWidth(posterWidthDp.dp)"))
        assertTrue(settings.contains("landscapeTileHeight(posterWidthDp.dp)"))
        assertTrue(settings.contains("previewFrameHeightDp(FormFactor.isTv, screenHeightDp)"))
        val uiTest = read("com/kennyb1201/kbstream/ui/player/PlayerPanelUiTest.kt", sourceSet = "test")
        assertTrue(uiTest.contains("Down on Remove must not be consumed"))
        assertTrue(
            "rate landing behavior checks the actual focus landing",
            uiTest.contains("Remove routes Down past the grid to the next panel stop") &&
                uiTest.contains("remove.focusSearch(View.FOCUS_DOWN)")
        )
    }
}
