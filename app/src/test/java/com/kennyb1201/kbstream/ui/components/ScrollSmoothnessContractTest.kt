package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 2026-11-14 scrolling spec's wiring, pinned where a device would be needed.
 *
 * The report was "scrolling is laggy on every screen, on every TV, and smooth on
 * the phone". Nothing in the app could say WHY, so the spec starts with evidence
 * (F1) and then fixes the two causes the code can prove: a decoded-bitmap cache
 * that was being emptied during ordinary browsing (F2), and a focus treatment
 * that rasterizes a blurred shadow per D-pad step at 4K (F4). The Spotlight
 * bounds reporting (F5) is the third.
 *
 * What is pinned here is the part no unit test can press: Compose modifiers, an
 * Application trim callback, and a Compose `LaunchedEffect`. The behaviour they
 * carry is stated in each test's message, and the decision that drives them -
 * capping the UI layer's resolution vs. cutting per-pixel cost - is F3's, taken
 * from the code because a UI-only 1080p cap has no safe API on these boxes (see
 * the commit for the reasoning).
 */
class ScrollSmoothnessContractTest {

    private val app by lazy { read("MainApplication.kt") }
    private val cacheBudget by lazy { read("data/memory/ImageCacheBudget.kt") }
    private val diagnostics by lazy { read("data/reporting/Diagnostics.kt") }
    private val card by lazy { read("ui/components/KBCard.kt") }
    private val posterCard by lazy { read("ui/components/PosterCard.kt") }
    private val landscapeCard by lazy { read("ui/components/LandscapeCard.kt") }
    private val mobileHome by lazy { read("ui/mobile/HomeScreenMobile.kt") }
    private val spotlightHome by lazy { read("ui/home/SpotlightHome.kt") }
    private val homeScreen by lazy { read("ui/home/HomeScreen.kt") }

    // ── F1: the evidence reaches the paste ────────────────────────────────

    @Test
    fun `every completed image request is counted by where its pixels came from`() {
        assertTrue(
            "one global listener, not a per-request one: the counters are what " +
                "separate a warm scroll (memory=) from a cache that is being " +
                "emptied (disk= growing) in a paste",
            app.contains(".eventListener(") &&
                app.contains("ImageLoadTrace.noteImage(") &&
                app.contains("coil3.decode.DataSource.MEMORY_CACHE ->") &&
                app.contains("coil3.decode.DataSource.DISK ->") &&
                app.contains("coil3.decode.DataSource.NETWORK ->")
        )
        assertTrue(
            "and the decoded PIXELS are what it records, so a 3840-wide decode " +
                "on a rail tile is visible instead of implied",
            app.contains("width = result.image.width") &&
                app.contains("height = result.image.height")
        )
    }

    @Test
    fun `the paste names the framebuffer, the cache and the loads`() {
        assertTrue(
            "F1: three lines beside the memory line, because that is where a " +
                "reader of the paste looks for this",
            diagnostics.contains("report.appendLine(displayLine(app))") &&
                diagnostics.contains("imageCacheLine(app)?.let { report.appendLine(it) }") &&
                diagnostics.contains(
                    "ImageLoadTrace.lines().forEach { report.appendLine(\"image: \$it\") }"
                )
        )
        assertTrue(
            "the rendered size and the panel mode are reported SEPARATELY: a 4K " +
                "panel upscaling a 1080p UI and a 4K UI on a 4K panel are " +
                "different facts and only one of them is four times the fill-rate",
            diagnostics.contains("val ui = context.resources.displayMetrics") &&
                diagnostics.contains(
                    "manager?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.mode"
                ) &&
                diagnostics.contains("display: ui=")
        )
    }

    // ── F2: the cache survives a browse ───────────────────────────────────

    @Test
    fun `the bitmap cache is dropped at real pressure only`() {
        val trim = app.substringAfter("override fun onTrimMemory(level: Int) {")
            .substringBefore("private fun trimLevelName")
        val critical = trim.indexOf("ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL")
        // F4 of the 2026-11-15 scrolling round-two spec: CRITICAL trims HALF the
        // bitmap cache (biggest first) instead of clearing it. The full clear is
        // onLowMemory now - the level that means the process is about to die.
        // The graded trim takes the fraction it gives back (ImageCacheTrim),
        // because the CRITICAL bite is smaller than the backgrounding clear.
        val graded = trim.indexOf("trimImageMemoryCache(this,")
        assertTrue("the graded trim is under the critical guard", graded > 0)
        assertTrue(
            "F2: RUNNING_LOW is a hint, and on these boxes it fires during " +
                "ordinary browsing - releasing ~40 MB of decoded art there is the " +
                "scroll/wipe/re-decode loop the field reports as jank. The " +
                "release now waits for RUNNING_CRITICAL",
            critical in 0 until graded
        )
        // Dig four §3b/§3e (rank 2) split the response by level: a foreground
        // CRITICAL trims (graded LRU), and only BACKGROUND and above - the
        // process has left the screen - clears the whole cache.
        // 2026-11-26 (art-decode audit): the level split is
        // [ImageCacheTrim.releaseFor]'s rule now, so the old ordering check -
        // the clear's line after the BACKGROUND guard's - became a wiring
        // check: BACKGROUND is what ASKS for the clear, and the clear arm is
        // the one that answers it. The rule itself is pinned in
        // TwoStageTrimContractTest, where it can be run.
        assertTrue(
            "a full clear is gated on BACKGROUND and above, where nothing is on " +
                "screen to blank",
            trim.contains(
                "backgrounded = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND"
            ) &&
                trim.contains("ImageCacheRelease.CLEAR -> releaseImageMemoryCache(this)")
        )
        // 2026-11-26 (art-decode audit): the response is a `when` over
        // ImageCacheRelease now. The property this test keeps is unchanged - a
        // foreground critical never clears - and it gains one: the clear arm is
        // reachable only from the BACKGROUND mapping.
        assertTrue(
            "the clear sits in the BACKGROUND arm and the trim in the CRITICAL " +
                "one: a foreground critical trims, never clears: $trim",
            trim.contains("ImageCacheRelease.CLEAR -> releaseImageMemoryCache(this)") &&
                trim.contains("ImageCacheRelease.TRIM ->") &&
                trim.contains("trimImageMemoryCache(this, ImageCacheTrim.SCROLL_FRACTION)")
        )
        assertTrue(
            "and a critical delivery during a metered walk is deferred (2026-11-26): " +
                "it is the cards the walk is about to read that a trim would evict",
            trim.contains("inWalkWindow = UiFrameTrace.inWalkWindow()")
        )
        assertTrue(
            "the level is still recorded, which is the evidence that a wipe " +
                "happened and when",
            trim.contains("ImageLoadTrace.noteTrim(trimLevelName(level))")
        )
        assertTrue(
            "and onLowMemory still hands everything back: that really is the end",
            app.contains("override fun onLowMemory() {") &&
                app.substringAfter("override fun onLowMemory() {")
                    .substringBefore("override fun onTrimMemory")
                    .contains("releaseImageMemoryCache(this)")
        )
    }

    @Test
    fun `the cache is sized to the heap it lives in, and the 64 MB cap stays`() {
        assertTrue(
            "the binding reads the reported class and delegates the arithmetic " +
                "to the pure budget (2026-12-06), so the numbers are covered by " +
                "the JVM suite instead of living only in a comment",
            app.contains("val heapBytes = activityManager.memoryClass.toLong() * 1024 * 1024") &&
                app.contains("ImageCacheBudget.forHeapClass(heapBytes)")
        )
        assertTrue(
            "25% of the reported class, so a 256 MB-class box reaches the cap " +
                "instead of stopping at 38 MB - which is what made a Home screen " +
                "plus a Detail page turn the cache over mid-scroll",
            cacheBudget.contains("const val HEAP_SHARE_PERCENT = 25L")
        )
        assertTrue(
            "the cap that replaced the 150 MB blowout is untouched, and the " +
                "floor still keeps a small box from re-decoding its rail",
            cacheBudget.contains("const val MIN_BYTES = 24L * 1024 * 1024") &&
                cacheBudget.contains("const val MAX_BYTES = 64L * 1024 * 1024") &&
                cacheBudget.contains("share.coerceIn(MIN_BYTES, MAX_BYTES)")
        )
    }

    // ── F4: the focus step is cheap while the viewer is moving ────────────

    @Test
    fun `the glow waits for the focus to settle, and is not removed`() {
        assertTrue(
            "the deferred half: the shadow is a blurred, re-rasterized layer per " +
                "focus step, so it arms only after the focus has stopped",
            card.contains("private const val FOCUS_GLOW_SETTLE_MS = 220L") &&
                card.contains("delay(FOCUS_GLOW_SETTLE_MS)") &&
                card.contains("glowArmed = true")
        )
        assertTrue(
            "and while it is not armed the elevation is ZERO - no shadow at all, " +
                "not a cheaper one. The `!gliding` half is the 2026-11-16 hold: " +
                "while a list GLIDES the focus is not on the card it is leaving, " +
                "so the settled shadow is withheld too - and only then",
            card.contains(
                "elevation = if (glowArmed && !gliding) KBFocusGlow else 0.dp"
            ) && card.contains("val gliding = LocalGlideActive.current")
        )
        assertTrue(
            "at rest the look is today's: the same accent glow, the same scale - " +
                "the glide gate falls back to the caller's own focused scale",
            card.contains("Glow(") &&
                card.contains("elevationColor = KBAccent") &&
                card.contains(
                    "focusedScale = if (gliding) KBFocusNone else focusedScale"
                ) &&
                card.contains(".onFocusChanged { focused = it.isFocused }")
        )
    }

    @Test
    fun `the Ken Burns sweep holds while a scroll is in flight`() {
        assertTrue(
            "the billboard takes the scroll as a LAMBDA: read at the call site it " +
                "would recompose the whole Home on every scroll start and stop",
            mobileHome.contains("scrollHeld: () -> Boolean = { false },")
        )
        assertTrue(
            "and it is part of the same pause list as the pager and the trailer",
            mobileHome.contains("scrollHeld() ||")
        )
        assertTrue(
            "both callers hand it their own list state - the phone's page list " +
                "and the TV's rails list",
            mobileHome.contains("scrollHeld = { listState.isScrollInProgress },") &&
                spotlightHome.contains("scrollHeld = scrollHeld,") &&
                homeScreen.contains("scrollHeld = { railListState.isScrollInProgress },")
        )
        assertFalse(
            "the sweep's duration is NOT touched: the 10s pace is the look",
            mobileHome.contains("BILLBOARD_KEN_BURNS_MANUAL_MS =")
        )
    }

    // ── F5: bounds on focus, not on every layout ──────────────────────────

    @Test
    fun `Spotlight bounds are measured on layout but reported on focus`() {
        listOf("poster card" to posterCard, "landscape card" to landscapeCard)
            .forEach { (name, src) ->
                assertTrue(
                    "$name: the measurement writes a plain field, so a scrolling " +
                        "rail no longer invalidates every card per frame",
                    src.contains("spotlightBounds.rect = coordinates.boundsInRoot()") &&
                        src.contains("val spotlightBounds = remember { CardBoundsHolder() }")
                )
                assertTrue(
                    "$name: and the snapshot is built from it when the focus arrives",
                    src.contains("spotlightBounds.rect") &&
                        src.contains("spotlightFocus.updateBounds(spotlightBounds.rect)")
                )
                assertFalse(
                    "$name: no per-layout state write survives - that is the cost " +
                        "F5 removes",
                    src.contains("mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)")
                )
            }
        assertTrue(
            "the holder itself says why it is not Compose state",
            posterCard.contains("internal class CardBoundsHolder")
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private fun read(relative: String): String =
        normalized(
            stripComments(
                File(findMainSourceRoot(), "com/kennyb1201/kbstream/$relative").readText()
            )
        )

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private fun findMainSourceRoot(): File {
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
}
