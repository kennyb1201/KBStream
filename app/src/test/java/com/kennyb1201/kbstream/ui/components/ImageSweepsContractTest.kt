package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.memory.ImageDecodeParallelism
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F11: brand-mark verdict cache, logo request sizing, decode parallelism. */
class ImageSweepsContractTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `brand-mark verdict cache stores real answers and rejects the failure fallback`() {
        BrandMarkVerdictCache.clear()
        val fallback = BrandMarkSample(BrandMark.AS_IS, null, 0, 0)
        assertFalse(BrandMarkVerdictCache.cacheable(fallback))
        BrandMarkVerdictCache.put("fallback", fallback)
        assertNull("exception/unavailable fallback is never cached", BrandMarkVerdictCache.get("fallback"))

        val realUnusable = BrandMarkSample(BrandMark.UNUSABLE, null, 256, 128)
        BrandMarkVerdictCache.put("unusable", realUnusable)
        assertTrue(BrandMarkVerdictCache.cacheable(realUnusable))
        assertEquals(realUnusable, BrandMarkVerdictCache.get("unusable"))

        val asIs = BrandMarkSample(BrandMark.AS_IS, null, 256, 128)
        BrandMarkVerdictCache.put("as-is", asIs)
        assertEquals(asIs, BrandMarkVerdictCache.get("as-is"))
        BrandMarkVerdictCache.clear()
        assertNull(BrandMarkVerdictCache.get("as-is"))
    }

    @Test
    fun `brand mark entry seeds from the cache and caches sampled verdicts`() {
        val image = source("com/kennyb1201/kbstream/ui/components/BrandMarkImage.kt")
        assertTrue(image.contains("BrandMarkVerdictCache.get(url)"))
        assertTrue(image.contains("BrandMarkVerdictCache.put(url, sampled)"))
        assertTrue(image.contains("LaunchedEffect(url, cachedVerdict?.treatment)"))
    }

    @Test
    fun `logo request sizing is at least twice the slot and capped`() {
        assertEquals(96, logoRequestSizePx(48f, 1f))
        assertEquals(192, logoRequestSizePx(48f, 2f))
        assertEquals(32, logoRequestSizePx(8f, 1f))
        assertEquals(512, logoRequestSizePx(400f, 2f))
        val helper = source("com/kennyb1201/kbstream/ui/components/LogoArt.kt")
        assertTrue(helper.contains("sizePx: Int? = null"))
        assertTrue(helper.contains("builder.size(sizePx)"))
        assertTrue(helper.contains("internal fun rememberLogoRequest("))
        assertTrue(helper.contains("remember(context, url, sizePx, crossfadeMs)"))
    }

    @Test
    fun `list cells use remembered slot-sized requests while hero and splash stay unsized`() {
        listOf(
            "com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt",
            "com/kennyb1201/kbstream/ui/components/touch/TouchStudioChip.kt",
            "com/kennyb1201/kbstream/ui/components/touch/TouchChips.kt",
            "com/kennyb1201/kbstream/ui/components/StreamBadgeChip.kt",
            "com/kennyb1201/kbstream/ui/components/StudioChip.kt",
            "com/kennyb1201/kbstream/ui/mobile/GuideGridMobileView.kt",
            "com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/AddonsScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/SportsHubScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt"
        ).forEach { path ->
            assertTrue("$path sizes its logo cell", source(path).contains("rememberLogoRequest("))
        }
        val splash = source("com/kennyb1201/kbstream/ui/components/AutoPlayLoadSplash.kt")
        assertTrue(splash.contains("logoRequest(LocalContext.current, url, crossfadeMs = ART_FADE_MS)"))
        val screensaver = source("com/kennyb1201/kbstream/ui/home/HomeScreensaver.kt")
        assertTrue(screensaver.contains("logoRequest(logoContext, slide.logo)"))
        assertFalse("hero/splash logo requests stay unsized", splash.contains("rememberLogoRequest("))
    }

    @Test
    fun `low-ram boxes decode two images at a time and others keep four`() {
        assertEquals(2, ImageDecodeParallelism.forTotalRam(1_600_000_000L))
        assertEquals(2, ImageDecodeParallelism.forTotalRam(ImageDecodeParallelism.LOW_RAM_MAX_BYTES))
        assertEquals(4, ImageDecodeParallelism.forTotalRam(ImageDecodeParallelism.LOW_RAM_MAX_BYTES + 1L))
        assertEquals("unknown RAM keeps the normal cap", 4, ImageDecodeParallelism.forTotalRam(0L))
        assertNotNull(ImageDecodeParallelism)
        val app = source("com/kennyb1201/kbstream/MainApplication.kt")
        assertTrue(app.contains("ImageDecodeParallelism.forTotalRam("))
        assertTrue(app.contains("bitmapFactoryMaxParallelism("))
    }
}
