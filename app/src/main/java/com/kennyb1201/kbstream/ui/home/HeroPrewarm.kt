package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.tmdb.HeroArtwork
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import coil3.request.allowRgb565
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch

/*
 * What the Home hero pre-warms, in one place: the trailer key its inline player
 * arms on, and the image targets its prefetch fills Coil's cache with.
 *
 * Both are pure and both are read from two places in HomeViewModel - the key by
 * the early publish and by the final one, the targets by the prefetch - so
 * neither rule can drift into two spellings that quietly disagree.
 */

/**
 * The YouTube key the hero's inline trailer should play for [detail], or null
 * when TMDB holds no playable trailer for the title.
 *
 * Deliberately STRICTER than [com.kennyb1201.kbstream.data.tmdb.TrailerPick.best],
 * which the Detail page's trailer button uses: the hero AUTOPLAYS whatever it
 * finds, over the artwork a viewer is browsing, so only a real "Trailer"
 * qualifies. A teaser or a clip playing by itself there reads as the app having
 * put up the wrong video, which is why the broader ranking stays with the
 * button that only plays on request.
 *
 * YouTube only, and the key must be usable (the player resolves a
 * youtube.com/watch?v=<key> URL). TMDB's own order decides between several
 * candidates, so the same title always picks the same one.
 */
internal fun heroTrailerKeyOf(detail: TmdbDetail?): String? =
    detail?.videos?.results
        ?.firstOrNull { video ->
            video.site.equals("YouTube", ignoreCase = true) &&
                video.type.equals("Trailer", ignoreCase = true) &&
                video.key.isNotBlank()
        }
        ?.key

/**
 * How many of the prefetched titles have their hero art warmed as IMAGES.
 *
 * The URL prefetch above it covers a rail's worth of cards for almost nothing
 * (TMDB JSON, disk-cached), but warming image bytes is real traffic, so it is
 * bounded to the cards a viewer reaches first - the prefetch list is handed
 * over in rail order, so these are the top rows' items. Everything past the
 * limit still warms its URLs and pays for its artwork on focus, exactly as it
 * did before.
 */
internal const val HERO_ART_IMAGE_WARM_LIMIT = 10

/*
 * The decode sizes the warm uses. They are NOT the sizes the hero draws: the
 * point of the warm is the bytes Coil's DISK cache now holds (that cache is
 * keyed by URL, not by size), and decoding a thumbnail is the cheapest way to
 * get them there. A decode at the hero's own 1280x720 would cost ~8 MB of heap
 * per title and evict the art actually on screen from the memory cache.
 */
private const val HERO_BACKDROP_WARM_WIDTH = 640
private const val HERO_BACKDROP_WARM_HEIGHT = 360
private const val HERO_LOGO_WARM_WIDTH = 400
private const val HERO_LOGO_WARM_HEIGHT = 110

/**
 * One image the hero will draw, and the size to warm it at.
 *
 * [logo] marks the clearlogo arm: that warm decodes the SAME bitmap the hero
 * draws, so it must ask for the same pixel format. A warm that decodes a
 * transparent wordmark as RGB_565 writes the poisoned entry the hero then
 * draws, which is how a logo became a solid white block on 2026-11-21 even
 * though the hero's own request opts out.
 */
internal data class HeroArtWarmTarget(
    val url: String,
    val width: Int,
    val height: Int,
    val logo: Boolean = false
)

/**
 * The images to warm for one prefetched title, backdrop first.
 *
 * Missing and blank URLs are dropped: the hero's own fallbacks (the add-on
 * backdrop, then an alternate poster) are different images, and warming a blank
 * string would ask Coil for nothing. An artwork object with neither is simply
 * empty, which is the common case for a title TMDB has no art for.
 *
 * The backdrop is warmed at the size the hero DRAWS, not at the size the
 * artwork was resolved at: the hero pulls its art at the w1280 rung (see
 * HomeScreen), and this warm exists for the disk entry, which is keyed by URL -
 * so warming a different rung would download bytes the hero never asks for and
 * it would still pay for its own the moment the title is focused.
 */
/**
 * Batch 4: the hero's measured draw box in pixels, reported by the draw site and
 * read by the warm so both ask Coil for the exact same (url, size) entry.
 * 1280x720 remains the default until the first layout.
 */
internal object HeroDrawSize {
    @Volatile var widthPx: Int = 1280
    @Volatile var heightPx: Int = 720
    @Volatile var logoWidthPx: Int = 0
    @Volatile var logoHeightPx: Int = 0

    fun update(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            widthPx = width
            heightPx = height
        }
    }

    fun updateLogo(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            logoWidthPx = width
            logoHeightPx = height
        }
    }
}

/** Batch 4: the logo box in dp, mirrored from HomeScreen's HeroLogoWidth/Height. */
internal const val HERO_LOGO_BOX_WIDTH_DP = 300f
internal const val HERO_LOGO_BOX_HEIGHT_DP = 82f

/**
 * Batch 4: exact-size logo bitmap warm on a small (~8 thread) dispatcher, with
 * a memo of the dark-monochrome verdict so an A -> B -> A walk does not run the
 * bitmap analysis again.
 */
internal object HeroLogoWarm {
    private val darkVerdicts = ConcurrentHashMap<String, Boolean>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val paintedUrls = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var paintedEpoch: Long = -1L
    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "hero-logo-warm").apply { isDaemon = true }
    }
    private val scope = CoroutineScope(executor.asCoroutineDispatcher() + SupervisorJob())

    fun peekDark(url: String): Boolean? = darkVerdicts[url]

    fun memoDark(url: String, dark: Boolean) {
        if (url.isNotBlank()) darkVerdicts[url] = dark
    }

    /** True while the exact logo is still resident in the image memory cache. */
    fun wasPainted(context: android.content.Context, url: String): Boolean {
        if (url.isBlank()) return false
        val revision = com.kennyb1201.kbstream.data.memory.MemoryPressure.imageCacheRevision()
        if (revision != paintedEpoch) return false
        val loader = coil3.SingletonImageLoader.get(context.applicationContext)
        return paintedUrls.contains(url) && loader.memoryCache != null
    }

    fun markPainted(url: String) {
        if (url.isBlank()) return
        val revision = com.kennyb1201.kbstream.data.memory.MemoryPressure.imageCacheRevision()
        synchronized(paintedUrls) {
            if (revision != paintedEpoch) {
                paintedUrls.clear()
                paintedEpoch = revision
            }
            paintedUrls.add(url)
        }
    }

    fun warm(context: android.content.Context, url: String, widthPx: Int, heightPx: Int) {
        if (url.isBlank() || widthPx <= 0 || heightPx <= 0) return
        val key = "$url|$widthPx|$heightPx"
        if (!inFlight.add(key)) return
        val app = context.applicationContext
        scope.launch {
            try {
                runCatching {
                    com.kennyb1201.kbstream.ui.components.decoderArbiter
                        .noteHeroUrls(listOf(url))
                    val result =
                        com.kennyb1201.kbstream.ui.components.decodeAs(
                            "hero-logo",
                            com.kennyb1201.kbstream.ui.components.DecodePriority.PREFETCH
                        ) {
                            coil3.SingletonImageLoader.get(app).execute(
                                coil3.request.ImageRequest.Builder(app)
                                    .data(url)
                                    .size(widthPx, heightPx)
                                    .allowRgb565(false)
                                    .build()
                            )
                        }
                    if (result is coil3.request.SuccessResult) markPainted(url)
                }
            } finally {
                inFlight.remove(key)
            }
        }
    }

    internal fun resetForTest() {
        darkVerdicts.clear()
        inFlight.clear()
        paintedUrls.clear()
        paintedEpoch = -1L
    }
}

internal fun heroArtWarmTargets(artwork: HeroArtwork?): List<HeroArtWarmTarget> =
    listOfNotNull(
        artwork?.backdropUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { TmdbRepository.backdropAtWidth(it) }
            ?.let {
                HeroArtWarmTarget(
                    url = it,
                    width = HERO_BACKDROP_WARM_WIDTH,
                    height = HERO_BACKDROP_WARM_HEIGHT
                )
            },
        artwork?.logoUrl
            ?.takeIf { it.isNotBlank() }
            ?.let {
                HeroArtWarmTarget(
                    url = it,
                    width = HERO_LOGO_WARM_WIDTH,
                    height = HERO_LOGO_WARM_HEIGHT,
                    logo = true
                )
            }
    )
