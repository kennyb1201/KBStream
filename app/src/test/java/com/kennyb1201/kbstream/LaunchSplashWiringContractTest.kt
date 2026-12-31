package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The launch splash at the seams a JVM test cannot press: the manifest, the two
 * theme resources, and the one line of `onCreate` that hands the branded frame
 * over to Compose.
 *
 * Three of these fail silently if dropped. No `android:theme` on the activity
 * and the window before the first composition is the plain void again. No
 * `setTheme` before `super.onCreate` and the splash theme stops being a
 * pre-Compose frame - it becomes the theme every dialog and screen inherits.
 * And a logo size that is not shared between the drawable and the composable is
 * a mark that jumps at the handoff, which is the one thing the two halves exist
 * to prevent. Source text is the only thing that can see any of them, in the
 * style of [DeepLinkWiringContractTest].
 */
class LaunchSplashWiringContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }
    private val mainRoot: File by lazy {
        requireNotNull(sourceRoot.parentFile) { "no src/main beside ${sourceRoot.path}" }
    }
    private val resRoot: File by lazy { File(mainRoot, "res") }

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

    private fun res(path: String): String {
        val file = File(resRoot, path)
        assertTrue("resource missing: $file", file.isFile)
        return file.readText()
    }

    /** Whitespace collapsed, so an assertion does not depend on line wrapping. */
    private fun flat(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    @Test
    fun `the launcher activity is themed with the splash`() {
        val manifestFile = File(mainRoot, "AndroidManifest.xml")
        assertTrue("manifest missing: $manifestFile", manifestFile.isFile)
        val manifest = flat(manifestFile.readText())
        val mainActivity = manifest
            .substringAfter("<activity android:name=\".MainActivity\"")
            .substringBefore("</activity>")
        assertTrue(
            "the system paints MainActivity's starting window from its own " +
                "android:theme, so without the splash theme the first thing the " +
                "viewer sees is a flat void window again",
            mainActivity.contains("android:theme=\"@style/Theme.KBStream.Splash\"")
        )
        assertTrue(
            "and the rest of the app keeps the ordinary theme at the application level",
            manifest.contains("android:theme=\"@style/Theme.KBStream\"")
        )
    }

    @Test
    fun `the splash theme is the base theme plus a window background`() {
        val themes = flat(res("values/themes.xml"))
        assertTrue(
            "Theme.KBStream.Splash must exist, parented on the ordinary theme",
            themes.contains("<style name=\"Theme.KBStream.Splash\" parent=\"Theme.KBStream\">")
        )
        assertTrue(
            "its window background is the branded layer-list",
            themes.contains(
                "<item name=\"android:windowBackground\">@drawable/splash_background</item>"
            )
        )
        assertTrue(
            "and the base theme keeps the void colorBackground the app has always " +
                "launched with, so the splash has not replaced it",
            themes.contains("<style name=\"Theme.KBStream\"") &&
                themes.contains("<item name=\"android:colorBackground\">#0A0E14</item>")
        )
    }

    /**
     * Android 12+ replaces that starting window with its own: the platform's
     * SplashScreen API paints `windowSplashScreenBackground` plus
     * `windowSplashScreenAnimatedIcon` and ignores the layer-list. Without this
     * theme variant those boxes got the launcher icon on the default
     * background - a branded frame on 11 and below, an unbranded one on the
     * devices most likely to be in front of a TV.
     */
    @Test
    fun `Android 12 and later draw the same mark on the same void`() {
        val themes = flat(res("values-v31/themes.xml"))
        assertTrue(
            "the v31 folder must redefine the SAME splash theme, or 31+ devices " +
                "never see these attributes",
            themes.contains("<style name=\"Theme.KBStream.Splash\" parent=\"Theme.KBStream\">")
        )
        assertTrue(
            "the platform splash background is the void the rest of the launch uses",
            themes.contains(
                "<item name=\"android:windowSplashScreenBackground\">@color/kb_void</item>"
            )
        )
        assertTrue(
            "and its icon is the same brass vector the layer-list and Compose draw, " +
                "not the adaptive launcher icon",
            themes.contains(
                "<item name=\"android:windowSplashScreenAnimatedIcon\">" +
                    "@drawable/ic_launcher_foreground</item>"
            )
        )
        assertTrue(
            "a style REPLACES its other configurations rather than merging, so the " +
                "v31 definition has to repeat windowBackground itself",
            themes.contains(
                "<item name=\"android:windowBackground\">@drawable/splash_background</item>"
            )
        )
        assertFalse(
            "the mark has no plate, so no icon background circle may be asked for",
            themes.contains("<item name=\"android:windowSplashScreenIconBackgroundColor\">")
        )
    }

    @Test
    fun `the window background is the void with the centred mark and nothing else`() {
        val drawable = flat(res("drawable/splash_background.xml"))
        assertTrue(
            "a layer-list, so the void can sit under the mark",
            drawable.contains("<layer-list")
        )
        assertTrue(
            "the void layer",
            drawable.contains("<item android:drawable=\"@color/kb_void\" />")
        )
        assertTrue(
            "the brass play-button vector, centred",
            drawable.contains("android:drawable=\"@drawable/ic_launcher_foreground\"") &&
                drawable.contains("android:gravity=\"center\"")
        )
        assertTrue(
            "sized from the one dp value the Compose splash also reads - a " +
                "second literal here is the mark jumping at the handoff",
            drawable.contains("android:width=\"@dimen/splash_logo_size\"") &&
                drawable.contains("android:height=\"@dimen/splash_logo_size\"")
        )
        assertFalse(
            "a layer-list draws drawables only: the wordmark belongs to Compose",
            drawable.contains("@string/")
        )
    }

    @Test
    fun `the Compose splash starts from the system mark then paints the whole brand mark`() {
        val splash = flat(source("com/kennyb1201/kbstream/ui/components/LaunchSplash.kt"))
        val timeline = flat(source("com/kennyb1201/kbstream/ui/LaunchSplashTimeline.kt"))
        assertTrue(
            "the logo's opening size must come from the dimension resource the " +
                "window background draws, not a literal",
            splash.contains("dimensionResource(R.dimen.splash_logo_size)")
        )
        assertTrue(
            "frame one is the icon-only system vector, then the reveal starts next frame",
            splash.split("painterResource(R.drawable.ic_launcher_foreground)").size - 1 == 1 &&
                splash.contains("if (animate && !started)") &&
                splash.contains("withFrameNanos { }")
        )
        assertTrue(
            "the mark is drawn whole from the picker asset exactly once at the splash size",
            splash.split("painterResource(R.drawable.ic_brand_mark)").size - 1 == 1 &&
                splash.contains("private val TightMarkSize = 144.dp")
        )
        assertTrue(
            "no split-clip geometry, inset layer or stale settled-mark comment remains",
            listOf(
                "clipToMarkRing",
                "clipToMarkDisc",
                "MarkPlayDiscRatio",
                "MarkInnerRingRatio",
                "clipPath",
                "PathFillType",
                "settled frame is the existing brand mark"
            ).none { splash.contains(it) }
        )
        assertTrue(
            "the reveal scales and fades the whole mark from the timeline's handoff bounds",
            timeline.contains("internal const val MARK_HANDOFF_SCALE = 0.64f") &&
                timeline.contains("internal const val MARK_OVERSHOOT_SCALE = 1.03f") &&
                splash.contains("SplashTimeline.markScale(") &&
                splash.contains("SplashTimeline.markAlpha(") &&
                splash.contains("val animateWarm = mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion")
        )
        assertTrue(
            "the lockup gap and anchor shift stay on the draw path",
            splash.contains("private val WordmarkGap = 12.dp") &&
                splash.contains("translationX") &&
                splash.contains("translationY") &&
                splash.contains("SplashTimeline.wordSettleFraction(")
        )
        assertTrue(
            "the background is the live void token, so an AMOLED viewer gets the " +
                "black the rest of the app is painting under it",
            splash.contains(".background(KBVoid)")
        )
        assertTrue(
            "the reveal runs on a linear clock with per-stage windows, not one eased fraction",
            splash.contains("easing = LinearEasing") &&
                splash.contains("SplashTimeline.COLD_REVEAL_MS") &&
                splash.contains("SplashTimeline.WARM_REVEAL_MS") &&
                splash.contains("SplashTimeline.elapsedMs(") &&
                !splash.contains("CubicBezierEasing") &&
                !splash.contains("SplashEntranceMs")
        )
        assertTrue(
            "points, ring, rule, sheen and capsule each read their own stage window",
            splash.contains("SplashTimeline.ringAlpha(") &&
                splash.contains("SplashTimeline.ruleFraction(") &&
                splash.contains("SplashTimeline.sheenFraction(") &&
                splash.contains("SplashTimeline.capsuleFraction(") &&
                timeline.contains("COLD_POINTS_START_MS = 200L") &&
                timeline.contains("COLD_POINTS_END_MS = 1_050L") &&
                timeline.contains("COLD_RING_START_MS = 950L") &&
                timeline.contains("COLD_CAPSULE_START_MS = 2_050L")
        )
        assertTrue(
            "hold motion starts when the reveal ends, never gated behind the floor",
            splash.contains("rememberSplashPulse(enabled = holdMotionEnabled)") &&
                splash.contains("rememberSplashShimmer(enabled = holdMotionEnabled)") &&
                splash.contains("val holdMotionEnabled = animate && entranceComplete && showCapsule") &&
                splash.contains("entranceComplete = true") &&
                !splash.contains("delay(LAUNCH_SPLASH_COLD_FLOOR_MS") &&
                timeline.contains("COLD_REVEAL_MS = 2_500L") &&
                timeline.contains("WARM_REVEAL_MS = 1_250L")
        )
        assertTrue(
            "the constellation replaces streaks and ring-build with the fixed point table",
            splash.contains("SplashConstellation(") &&
                splash.contains("splashPointTable(mode)") &&
                splash.contains("drawCircle(") &&
                splash.contains("drawLine(") &&
                splash.contains("drawWithCache") &&
                !splash.contains("SplashStreaks") &&
                !splash.contains("SplashRingBuild") &&
                !splash.contains("SPLASH_STREAK_COUNT") &&
                !splash.contains("StreakSpec") &&
                timeline.contains("SPLASH_COLD_POINT_COUNT = 24") &&
                timeline.contains("SPLASH_WARM_POINT_COUNT = 14")
        )
    }

    @Test
    fun `the constellation has no connecting lines, runtime randomness, or blur`() {
        val splash = flat(source("com/kennyb1201/kbstream/ui/components/LaunchSplash.kt"))
        val timeline = flat(source("com/kennyb1201/kbstream/ui/LaunchSplashTimeline.kt"))
        listOf(splash, timeline).forEach { text ->
            assertFalse("no runtime randomness in the splash", text.contains("Random"))
            assertFalse("no blur filters", text.contains("RenderEffect"))
            assertFalse("no bitmaps or Lottie", text.contains("Lottie") || text.contains("drawBitmap"))
            assertFalse("no constellation polylines or paths", text.contains("drawPath("))
        }
        assertEquals(
            "only the per-point trail and the underline rule draw lines",
            2,
            splash.split("drawLine(").size - 1
        )
        val brandMark = splash
            .substringAfter("private fun BrandMark(")
            .substringBefore("private fun SplashConstellation(")
        val constellationAt = brandMark.indexOf("SplashConstellation(")
        val shimmerAt = brandMark.indexOf("SplashHoldShimmer(")
        val markAt = brandMark.indexOf("painterResource(R.drawable.ic_brand_mark)")
        assertTrue(
            "points, ring and shimmer paint behind the whole mark, never over it",
            constellationAt >= 0 && shimmerAt >= 0 && markAt > constellationAt && markAt > shimmerAt
        )
        assertTrue(
            "the constellation table is remembered, not rebuilt per frame",
            splash.contains("val pointVisuals = remember(mode)") &&
                splash.contains("splashPointTable(mode)") &&
                timeline.contains("private val COLD_POINT_TABLE") &&
                timeline.contains("private val WARM_POINT_TABLE")
        )
    }

    @Test
    fun `diagnostics stage names are the five constellation beats`() {
        val timeline = flat(source("com/kennyb1201/kbstream/ui/LaunchSplashTimeline.kt"))
        listOf("points", "ring", "letters", "dissolve", "hold").forEach { stage ->
            assertTrue(
                "the stage name \"$stage\" is present in stageAt",
                timeline.contains("\"$stage\"")
            )
        }
        assertFalse("streaks is no longer a stage name", timeline.contains("\"streaks\""))
        assertFalse("sheen is no longer a stage name", timeline.contains("\"sheen\""))
        assertFalse("mark is no longer a warm stage name", timeline.contains("\"mark\""))
        assertTrue(
            "profile and reduced motion stay settled",
            timeline.contains("-> \"settled\"")
        )
    }

    @Test
    fun `the splash sources contain no competitor name or asset`() {
        val sources = listOf(
            source("com/kennyb1201/kbstream/ui/components/LaunchSplash.kt"),
            source("com/kennyb1201/kbstream/ui/LaunchSplashTimeline.kt"),
            source("com/kennyb1201/kbstream/ui/LaunchSplashRules.kt"),
            res("drawable/splash_background.xml")
        )
        listOf("nuvio", "stremio", "kodi", "netflix", "plex", "jellyfin").forEach { name ->
            sources.forEach { text ->
                assertFalse(
                    "no competitor name in splash sources: $name",
                    text.contains(name, ignoreCase = true)
                )
            }
        }
    }

    @Test
    fun `onCreate swaps to the ordinary theme before the window exists`() {
        val activity = source("com/kennyb1201/kbstream/MainActivity.kt")
        val setTheme = activity.indexOf("setTheme(R.style.Theme_KBStream)")
        val superCreate = activity.indexOf("super.onCreate(savedInstanceState)")
        val setContent = activity.indexOf("setContent {")

        assertTrue("onCreate must set the ordinary theme", setTheme >= 0)
        assertTrue(
            "setTheme has to come BEFORE super.onCreate: the superclass is what " +
                "builds the window, and a splash theme applied after it is a theme " +
                "the screens and dialogs inherit rather than a pre-Compose frame",
            setTheme < superCreate
        )
        assertTrue(
            "and the Compose tree is built after both, i.e. never under the splash theme",
            superCreate < setContent
        )
    }

    @Test
    fun `the readiness signal comes from the Home instance the screen composes`() {
        val activity = flat(source("com/kennyb1201/kbstream/MainActivity.kt"))
        assertTrue(
            "Home's readiness is read from an activity-scoped HomeViewModel - the " +
                "same instance HomeScreen's default `hiltViewModel()` resolves",
            activity.contains("val splashHomeViewModel =") &&
                activity.contains("hiltViewModel<HomeViewModel>()")
        )
        assertTrue(
            "both halves of the condition HomeScreen's skeleton uses: still " +
                "loading, and no rails to show",
            activity.contains("splashHomeViewModel.isLoading.collectAsStateWithLifecycle()") &&
                activity.contains("splashHomeViewModel.rails.collectAsStateWithLifecycle()")
        )
        assertTrue(
            "the rule itself is the shared, tested function rather than an inline " +
                "copy of it",
            activity.contains("launchSplashDecision(")
        )
        assertTrue(
            "the cold floor is an explicit arm-keyed timer input, never a ticker",
            activity.contains("splashFloorPassed") &&
                activity.contains("splashFloorMs") &&
                activity.contains("delay(splashFloorMs)") &&
                activity.contains("LAUNCH_SPLASH_WARM_FLOOR_MS") &&
                activity.contains("coldFloor = splashColdFloor") &&
                activity.contains("mode = splashMode") &&
                activity.contains("reducedMotion = splashReducedMotion") &&
                activity.contains("skipPressed = splashSkipPressed")
        )
        assertTrue(
            "the cold floor is initial-cold-arm only and never a restored or picked arm",
            activity.contains("val splashColdFloor = coldLaunch &&") &&
                activity.contains("splashArmKey == 0") &&
                activity.contains("splashMode == LaunchSplashMode.ANIMATED_COLD")
        )
        assertTrue(
            "a profile pick re-arms it, or choosing a profile shows the skeleton " +
                "stack the splash exists to cover",
            activity.contains("splashTarget = LaunchSplashTarget.HOME") &&
                activity.contains("splashArmKey += 1")
        )
    }

    /**
     * The reported profile-switch bug, at the seam a JVM test cannot press.
     *
     * Arming happens in the picker's `onSelect`, at a moment when the OLD
     * profile's rails are still composed and nothing is loading. Without a stale
     * signal in the rule, that first composition reads as "ready", the latch
     * disarms, and the viewer gets the skeleton stack one frame later. These
     * assertions fail on exactly that un-fixed shape.
     */
    @Test
    fun `a profile switch is covered until the new profile's rails land`() {
        val activity = flat(source("com/kennyb1201/kbstream/MainActivity.kt"))
        assertTrue(
            "the splash has to read which profile Home's rails were built for, or " +
                "the previous profile's rows still count as content",
            activity.contains(
                "splashHomeViewModel.railsProfileId.collectAsStateWithLifecycle()"
            )
        )
        assertTrue(
            "and compare that with the profile that is active now",
            activity.contains("com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile") &&
                activity.contains("activeProfileId")
        )
        assertTrue(
            "null means no profile yet (legacy scope), which is never stale - only " +
                "rails built for a DIFFERENT profile are",
            activity.contains("railsProfileId != null && railsProfileId != activeProfileId")
        )
        assertTrue(
            "the verdict reaches the shared, tested rule rather than an inline copy",
            activity.contains("railsStale = splashRailsStale")
        )
        // Scoped to the pick handler's own block: choosing a profile starts on
        // Home, and the cover re-arms unless this is a same-profile re-pick
        // with current rails (see launchSplashShouldArmProfileCover).
        val pick = activity.substringAfter("is Screen.ProfilePicker -> {")
            .substringBefore("onManage = {")
        assertTrue(
            "and the pick handler still re-arms on the way into Home, which is the " +
                "beat those rails exist to cover",
            pick.contains("screen = Screen.Home") &&
                pick.contains("splashTarget = LaunchSplashTarget.HOME") &&
                pick.contains("splashArmKey += 1")
        )
        assertTrue(
            "the static profile cover is armed only from the pick handler",
            activity.split("splashMode = LaunchSplashMode.STATIC_PROFILE").size - 1 == 1 &&
                pick.contains("splashMode = LaunchSplashMode.STATIC_PROFILE") &&
                pick.contains("launchSplashShouldArmProfileCover(")
        )
    }

    @Test
    fun `the settle cover reads readiness from Home and caps at 3_4s`() {
        val activity = flat(source("com/kennyb1201/kbstream/MainActivity.kt"))
        assertTrue(
            "the rule gets every settle input explicitly",
            activity.contains("railsForActiveProfile = splashRailsForActiveProfile") &&
                activity.contains("loadFinished = splashLoadFinished") &&
                activity.contains("heroLegSettled = splashHeroLegSettled") &&
                activity.contains("publishQuiet = splashPublishQuiet")
        )
        assertTrue(
            "the hero leg is scoped to the current build and classified for diagnostics",
            activity.contains("launchSplashHeroLeg(") &&
                activity.contains("launchSplashHeroSettled(") &&
                activity.contains("heroApplicable = splashHeroApplicable")
        )
        assertTrue(
            "hero applicability comes from the same layout prefs Home reads",
            activity.contains("AppPreferences.getHomeBillboardEnabled(context)") &&
                activity.contains("HomeLayout.fromStored(AppPreferences.getHomeLayout(context))")
        )
        assertTrue(
            "HOME caps at 3.4s while the picker keeps its 8s failsafe",
            activity.contains("LAUNCH_SPLASH_HOME_CAP_MS") &&
                activity.contains("delay(splashCapMs)") &&
                activity.contains("elapsedMs = splashElapsedMs")
        )
        assertTrue(
            "publish-quiet is keyed on a cheap rails snapshot, not a deep compare",
            activity.contains("System.identityHashCode(splashRailsList)") &&
                activity.contains("splashRailsList.size") &&
                activity.contains("first.addonName") &&
                activity.contains("last.addonName")
        )
        val quietBlock = activity.substringAfter("350ms publish-quiet")
            .substringBefore("val splashHeroLegSettled")
        assertTrue(
            "quiet starts only after active rails and restarts on every publish",
            quietBlock.contains("if (!splashRailsForActiveProfile) return@LaunchedEffect") &&
                quietBlock.contains("splashPublishQuiet = false") &&
                quietBlock.contains("delay(LAUNCH_SPLASH_PUBLISH_QUIET_MS)") &&
                quietBlock.contains("splashPublishQuiet = true")
        )
    }

    @Test
    fun `skip consumes one press only while the cover is visible`() {
        val activity = flat(source("com/kennyb1201/kbstream/MainActivity.kt"))
        assertTrue(
            "skip input is gated on cover visibility and scoped to the static cover or cold floor",
            activity.contains("val splashSkipInputActive = splashVisible && (") &&
                activity.contains("splashMode == LaunchSplashMode.STATIC_PROFILE ||") &&
                activity.contains("splashColdFloor &&") &&
                activity.contains("splashElapsedMs < LAUNCH_SPLASH_COLD_FLOOR_MS")
        )
        val skipBlock = activity.substringAfter("A skip press on the cold floor")
            .substringBefore("Bubble phase")
        assertTrue(
            "TV skip takes OK/Enter/NumPadEnter/Back only, consuming down and its up",
            skipBlock.contains("Key.DirectionCenter") &&
                skipBlock.contains("Key.Enter") &&
                skipBlock.contains("Key.NumPadEnter") &&
                skipBlock.contains("Key.Back") &&
                skipBlock.contains("splashSkipKeyHeld && event.type == KeyEventType.KeyUp")
        )
        assertFalse(
            "D-pad directions pass through untouched",
            skipBlock.contains("Key.DirectionLeft") ||
                skipBlock.contains("Key.DirectionRight") ||
                skipBlock.contains("Key.DirectionUp") ||
                skipBlock.contains("Key.DirectionDown")
        )
        assertTrue(
            "Back skips the same beat and the cover hands the tap skip only while active",
            activity.contains("BackHandler(enabled = splashSkipInputActive)") &&
                activity.contains("onSkip = if (splashSkipInputActive)")
        )
        val splash = flat(source("com/kennyb1201/kbstream/ui/components/LaunchSplash.kt"))
        assertTrue(
            "phone tap skips with no ripple and the cover node carries a dismiss action",
            splash.contains("detectTapGestures { onSkip() }") &&
                splash.contains("dismiss {") &&
                !splash.contains("focusable")
        )
    }

    @Test
    fun `each dismissal emits one diagnostics line from a single shell site`() {
        val activity = flat(source("com/kennyb1201/kbstream/MainActivity.kt"))
        assertTrue(
            "one record call in the shell, carrying mode, duration, reason, hero leg and stage",
            activity.split("LaunchSplashTrace.record(").size - 1 == 1 &&
                activity.contains("mode = splashMode.wire") &&
                activity.contains("durationMs = splashDurationMs") &&
                activity.contains("android.os.SystemClock.elapsedRealtime() - splashArmedAtMs") &&
                activity.contains("reason = (splashDecision.dismissReason?.wire ?: \"ready\")") &&
                activity.contains("heroLeg = if (splashTarget == LaunchSplashTarget.HOME)") &&
                activity.contains("stage = launchSplashRevealStage(") &&
                activity.contains("elapsedMs = splashDurationMs") &&
                activity.contains("reducedMotion = splashReducedMotion")
        )
        val trace = flat(source("com/kennyb1201/kbstream/data/reporting/LaunchSplashTrace.kt"))
        assertTrue(
            "the trace keeps its old fields and appends the reveal stage",
            trace.contains("append(\"mode=\").append(mode)") &&
                trace.contains("append(\" durationMs=\").append(durationMs)") &&
                trace.contains("append(\" reason=\").append(reason)") &&
                trace.contains("append(\" hero=\").append(heroLeg)") &&
                trace.contains("append(\" stage=\").append(stage)")
        )
        val diagnostics = flat(source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"))
        assertTrue(
            "the launch diagnostics section prints the trace lines",
            diagnostics.contains("LaunchSplashTrace.lines().forEach { report.appendLine(\"splash: \$it\") }")
        )
    }

    @Test
    fun `the profile switch clears the previous hero settled key`() {
        val homeVm = flat(source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"))
        val switchBlock = homeVm.substringAfter("_railArt.value = emptyMap()")
            .substringBefore("rebuildRailsForActiveProfile()")
        assertTrue(
            "a previous profile's hero key must not count for the incoming build",
            switchBlock.contains("_heroSettledKey.value = null")
        )
    }

    /**
     * The loading indicator the amendment added, pinned the same way: small and
     * brass and still under reduced motion, and NOT the big centred spinner the
     * player uses for a mid-playback rebuffer.
     */
    @Test
    fun `the Compose splash paints the profile cover settled from frame one`() {
        val splash = flat(source("com/kennyb1201/kbstream/ui/components/LaunchSplash.kt"))
        assertTrue(
            "only animated modes run an entrance; the profile cover starts settled",
            splash.contains("val animateCold = mode == LaunchSplashMode.ANIMATED_COLD && !reducedMotion") &&
                splash.contains("val animateWarm = mode == LaunchSplashMode.ANIMATED_WARM && !reducedMotion") &&
                splash.contains("Animatable(if (animate) 0f else 1f)") &&
                splash.contains("var started by remember(mode) { mutableStateOf(!animate) }") &&
                splash.contains("var entranceComplete by remember(mode) { mutableStateOf(!animate) }")
        )
        assertTrue(
            "pulse and shimmer are reveal-hold only and disabled under reduced motion",
            splash.contains("rememberSplashPulse(enabled = holdMotionEnabled)") &&
                splash.contains("rememberSplashShimmer(enabled = holdMotionEnabled)") &&
                splash.contains("val holdMotionEnabled = animate && entranceComplete && showCapsule") &&
                splash.contains("if (!enabled || reducedMotion) return remember") &&
                splash.contains("rememberInfiniteTransition(")
        )
        val rules = flat(source("com/kennyb1201/kbstream/ui/LaunchSplashRules.kt"))
        assertTrue(
            "STATIC_PROFILE is a real mode with a diagnostics wire name",
            rules.contains("STATIC_PROFILE(\"profile\")")
        )
        assertTrue(
            "ANIMATED_WARM is a real mode with a diagnostics wire name",
            rules.contains("ANIMATED_WARM(\"warm\")")
        )
    }

    @Test
    fun `the Compose splash draws a small loading ring under the wordmark`() {
        val splash = flat(source("com/kennyb1201/kbstream/ui/components/LaunchSplash.kt"))
        assertTrue(
            "the splash needs its own loading signal - the logo's alpha pulse reads " +
                "as branding",
            splash.contains("LinearProgressIndicator(")
        )
        assertTrue(
            "a slim capsule track: 160dp wide, 4dp tall, clipped to the shared pill",
            splash.contains("private val TrackWidth = 160.dp") &&
                splash.contains("private val TrackHeight = 4.dp") &&
                splash.contains(".clip(KBShapePill)")
        )
        assertTrue(
            "brass, so it reads as part of the wordmark block rather than a second " +
                "colour on the splash",
            splash.contains("color = KBBrandAccent")
        )
        assertFalse(
            "the splash must use the pinned brand accent, never the live/profile accent",
            splash.contains("KBAccent")
        )
        assertTrue(
            "the brand token is pinned to the default palette entry",
            source("com/kennyb1201/kbstream/ui/theme/Theme.kt")
                .contains("val KBBrandAccent: Color")
        )
        val autoPlay = flat(source("com/kennyb1201/kbstream/ui/components/AutoPlayLoadSplash.kt"))
        assertTrue(
            "the auto-play splash follows the profile accent (Kenny fence: finding sources is not a launch brand moment)",
            autoPlay.contains("KBAccentText")
        )
        assertFalse(
            "the auto-play splash must not use the pinned launch brand accent",
            autoPlay.contains("KBBrandAccent")
        )
        assertTrue(
            "reduced motion holds the track still, like the pulse",
            splash.contains("if (rememberReducedMotion())") &&
                splash.contains("progress = { StillProgress }")
        )
        val mainBody = splash.substringBefore("private fun LockupRow(")
        val lockupCall = mainBody.indexOf("LockupRow(")
        val spacer = mainBody.indexOf("Spacer(Modifier.height(SpinnerGap))")
        assertTrue(
            "the progress track comes after the horizontal lockup",
            lockupCall >= 0 && spacer > lockupCall &&
                mainBody.indexOf("SplashProgress(") > spacer
        )
        assertTrue(
            "the first Compose frame is icon-only, then settles into the lockup",
            splash.contains("if (animate && !started)") &&
                splash.contains("withFrameNanos { }") &&
                splash.contains("fun LockupRow(")
        )
        assertTrue(
            "the capsule is a demoted late hint, not the dominant element",
            splash.contains("SPLASH_CAPSULE_MAX_ALPHA * capsuleFractionAt(") &&
                splash.contains("SplashTimeline.capsuleFraction(") &&
                splash.contains("val capsuleAllowed = showCapsule") &&
                flat(source("com/kennyb1201/kbstream/ui/LaunchSplashTimeline.kt"))
                    .contains("COLD_CAPSULE_START_MS = 2_050L")
        )
        assertTrue(
            "a ready screen never passes the capsule to the splash",
            flat(source("com/kennyb1201/kbstream/MainActivity.kt"))
                .contains("showCapsule = !splashReady")
        )
    }

    @Test
    fun `the splash is drawn above the screen transition container`() {
        val activity = source("com/kennyb1201/kbstream/MainActivity.kt")
        // The screen transition container is the host now (navcompose F3-F5):
        // its arms close here, and the host that draws them is emitted below.
        val transitionClose = activity.indexOf(
            "} // closes renderScreen( current ) - the arm table"
        )
        // The splash is emitted through an AnimatedVisibility now (it fades out
        // into the screen instead of being cut), so its `visible` line is what
        // locates the emission. Ordering in the Box is what this test is for,
        // and that is unchanged.
        val emit = activity.indexOf("visible = splashVisible,")
        assertTrue("the transition container must still be identifiable", transitionClose >= 0)
        assertTrue("the splash must be emitted from the shell", emit >= 0)
        assertTrue(
            "and its exit fades, so the handover is not a rectangle being removed",
            activity.contains("exit = fadeOut(tween(splashExitMs))")
        )
        assertTrue(
            "the overlay has to be emitted AFTER the transition container, because " +
                "drawing order in a Box is emission order - before it, every screen " +
                "would compose over the splash",
            emit > transitionClose
        )
        assertTrue(
            "and it is the composable the theme half hands over to, in the arm's mode",
            activity.contains("LaunchSplash(") &&
                activity.contains("mode = splashMode") &&
                activity.contains("showCapsule = !splashReady")
        )
        assertTrue(
            "the shell fade-out is raised to 250ms",
            activity.contains("val splashExitMs = rememberMotionMs(250)")
        )
    }

    @Test
    fun `the warm launcher beat is armed only by a plain launcher entry into the resident process`() {
        val activity = flat(source("com/kennyb1201/kbstream/MainActivity.kt"))
        assertTrue(
            "onCreate detects a plain launcher relaunch with no saved state, not a config rebuild",
            activity.contains("val launcherRelaunch = shellStarted &&") &&
                activity.contains("savedInstanceState == null &&") &&
                activity.contains("isPlainLauncherIntent(")
        )
        assertTrue(
            "the warm eligibility rule gates the create path and the warm onNewIntent path",
            activity.contains("launchSplashWarmEligible(") &&
                activity.contains("warmLauncherOnCreate") &&
                activity.contains("residentProcess = true")
        )
        assertTrue(
            "a warm launcher arrival arms the short warm mode over the unchanged screen",
            activity.contains("fun armWarmSplash()") &&
                activity.contains("splashMode = LaunchSplashMode.ANIMATED_WARM") &&
                activity.contains("armWarmSplash()") &&
                activity.contains("splashTarget = LaunchSplashTarget.HOME") &&
                activity.contains("splashArmKey += 1")
        )
        assertTrue(
            "warm arrivals use the warm floor and skip input is active on the warm cover",
            activity.contains("LAUNCH_SPLASH_WARM_FLOOR_MS") &&
                activity.contains("splashMode == LaunchSplashMode.ANIMATED_WARM ||") &&
                activity.contains("showCapsule = !splashReady")
        )
        assertTrue(
            "cold and warm diagnostics keep the single shared trace line",
            activity.contains("mode = splashMode.wire")
        )
    }
}
