package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.fanart.FanartImage
import com.kennyb1201.kbstream.data.fanart.FanartLandscapeSlot
import com.kennyb1201.kbstream.data.fanart.pickFanartLandscapeImage
import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F3 remainder: production landscape keys use logoCacheTag, Detail reacts to language, Background requires proof. */
class F3LandscapeKeysRemainderTest {

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Test
    fun `Auto and strict English land on different production landscape rows`() {
        val autoTag = TmdbLanguage.logoCacheTagFor(null, "en")
        val strictTag = TmdbLanguage.logoCacheTagFor("en", "en")
        val frenchTag = TmdbLanguage.logoCacheTagFor("fr", "fr")
        assertEquals("en", autoTag)
        assertEquals("en_strict", strictTag)
        assertEquals("fr", frenchTag)
        assertNotEquals(autoTag, strictTag)
        assertNotEquals(
            "Auto and strict English must not share a disk row",
            landscapeArtDiskKey("movie:tt1", autoTag, tmdbOnly = false),
            landscapeArtDiskKey("movie:tt1", strictTag, tmdbOnly = false)
        )
        assertNotEquals(
            "Auto and strict English must not share a memo row",
            landscapeArtMemoKey("movie:tt1", autoTag, tmdbOnly = false),
            landscapeArtMemoKey("movie:tt1", strictTag, tmdbOnly = false)
        )
        assertEquals("landscape_art_v6:en:movie:tt1", landscapeArtDiskKey("movie:tt1", autoTag))
        assertEquals("landscape_art_v6:en_strict:movie:tt1", landscapeArtDiskKey("movie:tt1", strictTag))
    }

    @Test
    fun `production landscape cache reads and writes through logoCacheTag`() {
        val global = read("com/kennyb1201/kbstream/ui/components/GlobalLandscapeArt.kt")
        val disk = read("com/kennyb1201/kbstream/ui/components/LandscapeArtDiskCache.kt")
        assertEquals(
            "every resolver entry resolves its language from logoCacheTag",
            4,
            Regex("val language = TmdbLanguage\\.logoCacheTag\\(\\)").findAll(global).count()
        )
        assertTrue(!global.contains("TmdbLanguage.imageLanguage()"))
        assertTrue(disk.contains("language: String = TmdbLanguage.logoCacheTag()"))
    }

    @Test
    fun `Detail TV and phone reload and recompute their logo when language arrives`() {
        listOf(
            "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt"
        ).forEach { path ->
            val screen = read(path)
            assertTrue("$path observes locale arrivals", screen.contains("AppLanguage"))
            assertTrue("$path subscribes to localeArrivals", screen.contains("localeArrivals.collectAsStateWithLifecycle()"))
            assertTrue("$path reloads Detail on a language tick", screen.contains("LaunchedEffect(type, id, detailRetryTick, localeTick)") ||
                screen.contains("detailRetryTick,\n        localeTick"))
            assertTrue("$path keys the logo on the language tick", screen.contains("remember(tmdbDetail?.id, tmdbDetail?.images, localeTick)"))
            assertTrue("$path refreshes the review language fence on a tick", screen.contains("LaunchedEffect(localeTick) {\n            viewModel.refreshReviewLanguageFence()\n        }") ||
                screen.contains("LaunchedEffect(localeTick) {\n        viewModel.refreshReviewLanguageFence()\n    }"))
        }
    }

    @Test
    fun `Background requires proven textless 00 and rejects unset language`() {
        val proven = FanartImage(url = "neutral-bg", lang = "00", likes = 1)
        val unset = FanartImage(url = "unset-bg", lang = null, likes = 99)
        val blank = FanartImage(url = "blank-bg", lang = "", likes = 99)
        val english = FanartImage(url = "en-bg", lang = "en", likes = 100)
        assertEquals(
            proven,
            pickFanartLandscapeImage(listOf(english, unset, blank, proven), FanartLandscapeSlot.Background, null)
        )
        assertNull(pickFanartLandscapeImage(listOf(unset), FanartLandscapeSlot.Background, null))
        assertNull(pickFanartLandscapeImage(listOf(blank), FanartLandscapeSlot.Background, null))
        assertNull(pickFanartLandscapeImage(listOf(english), FanartLandscapeSlot.Background, null))
    }
}
