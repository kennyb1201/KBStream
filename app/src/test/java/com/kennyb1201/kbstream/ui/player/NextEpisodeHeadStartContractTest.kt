package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        const val TORBOX = "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"
    }

    @Test
    fun `the preload is not lost when the popup is switched off`() {
        // The warm started life inside the Up Next card, so switching the card
        // off silently switched the preload off with it - and a viewer who
        // pressed Next before the card's point got nothing either. It is the
        // END OF THE EPISODE that owns the warm now (2026-12-06), and only the
        // playback-over path skips it.
        listOf(NATIVE, MPV).forEach { path ->
            val text = source(path)
            assertTrue(
                "$path must warm from the end-of-episode decision",
                text.contains("prewarmNextSources(target.first, target.second)")
            )
            assertEquals(
                "$path: one call site - the card must not warm again",
                2,
                Regex("prewarmNextSources\\s*\\(").findAll(text).count()
            )
            assertTrue(
                "$path must stand down once playback is over",
                text.contains("showEndPanels(prewarm = false)")
            )
            assertTrue(
                "$path must keep the trigger alive with both panels off",
                text.contains("!AppPreferences.getPrewarmNextEpisode(this)")
            )
        }
    }

    @Test
    fun `a debrid library gets the link prepared for the handoff`() {
        val headStart = source(HEAD_START)
        assertTrue(
            "the torrent half must go through the resolver with the create gate",
            headStart.contains("TorBoxResolve.playableStream(") &&
                headStart.contains("approvedCreate = allowCreate")
        )
        assertTrue(
            "a link that read nothing must be forgotten, not handed on",
            headStart.contains("TorBoxResolve.forgetLink(context, candidate, request)")
        )
    }

    @Test
    fun `the debrid half is cached-only - it can never spend a plan`() {
        // This is the promise the feature was allowed in on: a pre-resolve must
        // not add a torrent, start a download or take an active slot. It holds
        // because the resolver refuses every hash the cache does not already
        // hold, and because that refusal comes BEFORE anything that writes to
        // the account.
        val resolver = source(TORBOX)
        val cachedOnly = resolver.indexOf(".addFormDataPart(\"add_only_if_cached\", \"true\")")
        val mintLink = resolver.indexOf("requestDownloadUrl(apiKey")
        assertTrue("the cached-only create-first refusal must exist", cachedOnly > 0)
        assertTrue("and it must precede the link request", mintLink > cachedOnly)
        assertFalse(
            "pre-resolve never passes add_only_if_cached=false",
            resolver.contains("add_only_if_cached\", \"false")
        )
    }

    @Test
    fun `the preload and the handoff share one link, not two`() {
        // The memo is what makes the preload a MOVE of the handoff's own
        // request rather than an extra one against a request budget.
        val resolver = source(TORBOX)
        val remember = resolver.indexOf("rememberLink(")
        val reuse = Regex(
            "rememberedLink\\(\\s*context, hash, stream.fileIdx, request"
        ).containsMatchIn(resolver)
        assertTrue("a minted link must be remembered", remember > 0)
        assertTrue("and answered on the next ask", reuse)
        assertTrue(
            "the memo must expire - a stashed link is not a permanent one",
            resolver.contains("LINK_TTL_MS")
        )
        // The key that minted a link is per profile, so the link must be too:
        // a shared memo would hand one profile's link to another's session.
        assertTrue(
            "the memo must be profile-scoped",
            resolver.contains("ProfileStorage.activeProfileId(context)")
        )
        // The handoff resolves through the same entry point, which is the only
        // reason a memo can help it at all.
        val main = source("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(
            "the handoff must still resolve through playableStream",
            main.contains("TorBoxResolve.playableStream(")
        )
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
