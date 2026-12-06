package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The next-episode head start is wired to the cache the player actually reads
 * (2026-12-06).
 *
 * [com.kennyb1201.kbstream.data.player.HeadStartRulesTest] pins what may be read;
 * what this pins is that the read happens at all, on both engines' cards, and
 * that it is pointed at the same cache directory the next session plays through.
 * That pairing is the whole feature: a prefetch into any other cache would still
 * pass its own unit test and would still buy nothing.
 *
 * This is wiring inside Android activities and a media3 data source, so a device
 * cannot be avoided here; what a contract test can pin is the shape.
 */
class NextEpisodeHeadStartContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private companion object {
        const val PLAYER = "com/kennyb1201/kbstream/ui/player/"
        const val NATIVE = PLAYER + "NativePlayerActivity.kt"
        const val MPV = PLAYER + "MpvPlayerActivity.kt"
        const val PREWARM = PLAYER + "NextSourcePrewarm.kt"
        const val HEAD_START = "com/kennyb1201/kbstream/data/player/NextEpisodeHeadStart.kt"
        const val ADDONS = "com/kennyb1201/kbstream/data/addon/AddonRepository.kt"
    }

    @Test
    fun `both engines follow the warm with the head start`() {
        listOf(NATIVE, MPV).forEach { path ->
            val text = source(path)
            assertTrue(
                "$path must keep the source prewarm",
                text.contains("NextSourcePrewarm.warm(")
            )
            assertTrue(
                "$path must hand the warmed list to the head start",
                text.contains("val landings = NextSourcePrewarm.warm(")
            )
            assertTrue(
                "$path must start the head start for the next episode",
                text.contains("NextEpisodeHeadStart.start(")
            )
        }
    }

    @Test
    fun `the head start fills the cache the player reads through`() {
        val headStart = source(HEAD_START)
        assertTrue(
            "the fill must target the shared read-ahead cache",
            headStart.contains("StreamDiskCache.get(context)")
        )
        assertTrue(
            "and it must write through media3's CacheWriter",
            headStart.contains("CacheWriter(")
        )
        // The native player's source is what makes the fill visible to the next
        // session: if this pairing ever goes, the prefetch becomes dead bytes.
        assertTrue(
            "the player must still read through StreamDiskCache",
            source(NATIVE).contains("StreamDiskCache.get(this)")
        )
    }

    @Test
    fun `a link that cannot be read drops the warmed answer`() {
        assertTrue(
            "a dead prewarmed link must be invalidated, not reused",
            source(HEAD_START).contains("repository.invalidateStreams(")
        )
        assertTrue(
            "and the repository must offer that operation",
            source(ADDONS).contains("suspend fun invalidateStreams(")
        )
    }

    @Test
    fun `the read stands down for an engine with no shared cache`() {
        // One engine's cache is the other's dead weight: MPV has no path into
        // StreamDiskCache, so the fill must not run for it.
        val headStart = source(HEAD_START)
        assertTrue(
            "the engine gate must be there",
            headStart.contains("AppPreferences.PLAYER_ENGINE_MPV") ||
                headStart.contains("PLAYER_ENGINE_EXO")
        )
    }

    @Test
    fun `the prewarm hands its answers back for the fill`() {
        assertTrue(
            "warm must return the landed lists, or there is no URL to read",
            source(PREWARM).contains("): List<WarmLanding>")
        )
        val repository = source(ADDONS)
        assertTrue(
            "prewarmStreams must return what landed",
            repository.contains("): List<Stream>")
        )
    }

    @Test
    fun `the two players' cards both reach it exactly once each`() {
        listOf(NATIVE, MPV).forEach { path ->
            assertEquals(
                "$path: one prewarm call site, one head start",
                1,
                Regex("NextEpisodeHeadStart\\.start\\(").findAll(source(path)).count()
            )
        }
    }
}
