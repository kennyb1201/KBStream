package com.kennyb1201.kbstream.ui.mobile

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E (fifth sweep): render work is bounded and Coil requests are remembered. */
class BatchEFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `stats and catalog builder small tiles use remembered rgb565 requests without crossfade`() {
        val stats = read("com/kennyb1201/kbstream/ui/mobile/StatsScreenMobile.kt")
        val catalog = read("com/kennyb1201/kbstream/ui/addons/CatalogBuilderScreen.kt")
        assertTrue(stats.contains("Batch E: small tile, dropped 8888+crossfade."))
        assertTrue(stats.contains(".allowRgb565(true)"))
        assertTrue(stats.contains("model = remember(poster)"))
        assertTrue(catalog.contains("Batch E: small tile, dropped 8888+crossfade."))
        assertTrue(catalog.contains(".allowRgb565(true)"))
        assertTrue(catalog.contains("model = remember(meta.poster)"))
    }

    @Test
    fun `streams and guide rows drop the idle alpha layer and remember header art`() {
        val streams = read("com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt")
        val mobileStreams = read("com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt")
        val guide = read("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
        assertFalse(streams.contains("streamCardAlpha"))
        assertTrue(streams.contains("val logoRequest = remember(clearLogoUrl, context, logoHeightPx)"))
        assertTrue(streams.contains(".size(1280, logoHeightPx.coerceAtLeast(1))"))
        assertTrue(mobileStreams.contains("val backdropRequest = remember(backdropUrl, context)"))
        assertTrue(mobileStreams.contains(".size(1280, 720)"))
        assertTrue(mobileStreams.contains("val clearLogoRequest = remember(clearLogoUrl, context, logoHeightPx)"))
        assertFalse(guide.contains("channelRowAlpha"))
        assertFalse(guide.contains("channelRowAccentAlpha"))
    }

    @Test
    fun `hero and card gradients are remembered and tint draws in the draw phase`() {
        val home = read("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        val mobileHome = read("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
        val tint = read("com/kennyb1201/kbstream/ui/theme/ArtworkTint.kt")
        val browse = read("com/kennyb1201/kbstream/ui/search/BrowseBrowser.kt")
        assertTrue(home.contains("val heroLeftScrimBrush = remember"))
        assertTrue(home.contains("val heroSeamBrush = remember"))
        assertTrue(home.contains("val cardScrimBrush = remember"))
        assertTrue(mobileHome.contains("val folderScrimBrush = remember"))
        assertTrue(mobileHome.contains("val heroScrimBrush = remember"))
        assertTrue(tint.contains("drawWithCache {"))
        assertTrue(tint.contains(".graphicsLayer { this.alpha = alphaState.value }"))
        assertFalse(browse.contains("branchProgress"))
    }

    @Test
    fun `crest and addon tiles use plain async images over letter fallbacks`() {
        val sports = read("com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt")
        val mobileSports = read("com/kennyb1201/kbstream/ui/mobile/SportsHubScreenMobile.kt")
        val addons = read("com/kennyb1201/kbstream/ui/addons/AddonsComponents.kt")
        assertFalse(sports.contains("SubcomposeAsyncImage("))
        assertFalse(mobileSports.contains("SubcomposeAsyncImage("))
        assertFalse(addons.contains("SubcomposeAsyncImage("))
        assertTrue(sports.contains("onSuccess = { crestLoaded = true }"))
        assertTrue(mobileSports.contains("onSuccess = { crestLoaded = true }"))
        assertTrue(addons.contains("onSuccess = { logoLoaded = true }"))
    }

    @Test
    fun `touch landscape cards take a known width and remember requests`() {
        val touchCard = read("com/kennyb1201/kbstream/ui/components/touch/TouchLandscapeCard.kt")
        val mobileHome = read("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
        val detail = read("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")
        assertTrue(touchCard.contains("cardWidth: Dp? = null"))
        assertTrue(touchCard.contains("CardSurface(knownWidth = cardWidth"))
        assertTrue(touchCard.contains("BoxWithConstraints(modifier) { content(maxWidth) }"))
        assertTrue(touchCard.contains("remember(effectiveUrl, boxWidthPx, boxHeightPx)"))
        assertTrue(mobileHome.contains("cardWidth = railLandscapeWidth"))
        assertTrue(detail.contains(".size(1280, 720)"))
    }
}
