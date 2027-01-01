package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ticket 2027-01-01, Batch B: the handoff carries the show's real name in a
 * trailing backward-compatible field, and every consumer heals a placeholder
 * or raw id by parentId before building the next target or picker header.
 */
class NextEpisodeShowNameTest {

    private val pending = NextEpisodeResult.PendingNext(
        season = 1,
        episode = 3,
        title = "S1E3 The Studio",
        streamId = "tt1234567:1:3",
        runtimeMinutes = 30,
        bingeGroup = "grp",
        addonName = "Torrentio",
        overview = "The crew meets.",
        showName = "The Studio"
    )

    @Test
    fun `showName survives a round trip and strips an internal separator`() {
        val decoded = NextEpisodeResult.decode(NextEpisodeResult.encode(pending))
        assertEquals(pending, decoded)
        assertEquals("The Studio", decoded?.showName)
        val piped = NextEpisodeResult.decode(
            NextEpisodeResult.encode(pending.copy(showName = "The|Studio"))
        )
        assertEquals("TheStudio", piped?.showName)
    }

    @Test
    fun `an older eight-field record still decodes without showName`() {
        val legacy = NextEpisodeResult.encode(pending.copy(showName = null))
        assertEquals(8, legacy.split("|").size)
        val decoded = NextEpisodeResult.decode(legacy)
        assertNull(decoded?.showName)
        assertEquals("The crew meets.", decoded?.overview)
        assertNull(
            NextEpisodeResult.decode(
                "1|3|S1E3|tt1234567:1:3|30|grp|Torrentio|The crew meets."
            )?.showName
        )
    }

    @Test
    fun `a blank showName is omitted from the wire format`() {
        val encoded = NextEpisodeResult.encode(pending.copy(showName = "   "))
        assertEquals(8, encoded.split("|").size)
        assertNull(NextEpisodeResult.decode(encoded)?.showName)
    }

    @Test
    fun `all three engines populate and send next_show_name`() {
        for (engine in listOf(NATIVE, MPV, EXTERNAL)) {
            val src = readSource(engine)
            assertTrue("$engine must fill showName", src.contains("showName = itemName.takeIf { it.isNotBlank() }"))
            assertTrue("$engine must send next_show_name", src.contains("putExtra(\"next_show_name\", pending"))
        }
    }

    @Test
    fun `the shell heals by parentId and never turns a raw id into displayName`() {
        val main = readSource(MAIN)
        assertTrue(main.contains("healShowName("))
        assertTrue(main.contains("cachedHealedShowName("))
        assertTrue(main.contains("preferred = next.showName ?: current.itemName"))
        assertTrue(main.contains("data.getStringExtra(\"next_show_name\")"))
        assertTrue(!main.contains("displayName = showId"))
        assertTrue(!main.contains("displayName = safeShowId"))
        assertTrue(!main.contains("displayName = pendingShow"))
        assertTrue(!main.contains("displayName = current.parentId"))
    }

    @Test
    fun `the picker header heals by parentId before printing`() {
        val screen = readSource(SCREEN)
        assertTrue(screen.contains("val healedDisplayName"))
        assertTrue(screen.contains("healShowName("))
        assertTrue(screen.contains("displayName = healedDisplayName"))
        assertTrue(!screen.contains("displayName = parentId"))
    }

    private fun readSource(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val NATIVE = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val EXTERNAL = "com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt"
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
        const val SCREEN = "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt"
    }
}
