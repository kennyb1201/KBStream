package com.kennyb1201.kbstream.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.pow
import kotlin.math.roundToInt
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Shapes
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences

// Base palette -- a private screening room, not another dark-mode SaaS panel.
// The public KBVoid / KBSurface / KBSurfaceRaised tokens below are state-backed
// so the AMOLED toggle can swap them app-wide without touching call sites:
// reads inside composables are snapshot-tracked, so flipping the toggle
// recomposes every screen that paints one of these colors.
private val KBVoidDefault = Color(0xFF0A0E14)
private val KBSurfaceDefault = Color(0xFF141A24)
private val KBSurfaceRaisedDefault = Color(0xFF1D2530)
private val KBVoidAmoled = Color(0xFF000000)
private val KBSurfaceAmoled = Color(0xFF06080B)
private val KBSurfaceRaisedAmoled = Color(0xFF0D1117)
private val KBSurfacePureBlack = Color(0xFF000000)
private val KBSurfaceRaisedPureBlack = Color(0xFF050505)

/** Backing state for the AMOLED black toggle. Init from prefs at app start. */
val kbAmoledBlackState = mutableStateOf(false)

/**
 * Backing state for the Pure Black Surface toggle (KB-style): when on,
 * cards / panels / containers join the background at true black. Requires
 * the AMOLED toggle — the getters below enforce that dependency, so a
 * synced blob that flips AMOLED off also lifts pure black.
 */
val kbPureBlackSurfaceState = mutableStateOf(false)

/**
 * Backing state for the phone's Dynamic color setting (spec 2026-11-16, A1/A2).
 *
 * Device-local, default OFF. It only ever affects the PHONE theme
 * ([MobileTheme]) - a television has no wallpaper to tint from - and while it is
 * on the phone's scheme comes from the system palette instead of
 * [KBAccentPalette]; turning it off restores the chosen accent exactly, because
 * nothing about the accent is written while it is on.
 */
val kbDynamicColorState = mutableStateOf(false)

/**
 * The accent the wallpaper palette hands the app, while Dynamic color is on
 * (spec 2026-11-16, Part A F1).
 *
 * PUBLISHED BY THE PHONE THEME, not stored: [MobileTheme] builds the wallpaper
 * scheme, publishes its primary here after each pass, and clears it the moment
 * the switch goes off - which is what makes turning the switch off restore the
 * picked accent exactly, with nothing written and nothing to undo. It is null on
 * a television and below API 31, because nothing ever publishes it there.
 *
 * Held as state rather than passed down because [KBAccent] is a global getter
 * read by dozens of screens: the accent has to move for all of them at once, the
 * same way [kbAmoledBlackState] moves the surfaces.
 */
val kbDynamicAccentState = mutableStateOf<Color?>(null)

/**
 * Re-reads the AMOLED / pure-black prefs into the live theme state.
 *
 * The stored prefs are the source of truth and the state below is a Compose
 * snapshot value; this is the single place the two are tied together, so the
 * settings store itself can stay a plain data-layer object with no UI import.
 *
 * Call it wherever the stored value may have moved behind the theme's back:
 * before the first composition at launch, on every active-profile switch (the
 * toggles are profile-scoped), and right after a remote sync blob is applied.
 */
fun refreshThemeMirrors(context: Context) {
    kbAmoledBlackState.value = AppPreferences.getAmoledBlack(context)
    kbPureBlackSurfaceState.value = AppPreferences.getPureBlackSurface(context)
    kbDynamicColorState.value = AppPreferences.getDynamicColor(context)
    kbAccentIndexState.value =
        AppPreferences.getAccentIndex(context, DEFAULT_ACCENT_INDEX)
    kbCustomAccentState.value =
        customAccentColorOrNull(AppPreferences.getCustomAccent(context))
}

/**
 * The chosen accent as an ARGB int, for the XML views (player chrome, guide
 * rows) that tint themselves at runtime rather than through a Compose token.
 * Reads the STORED index, not the live state: it is called from activities
 * that read their theming straight from prefs.
 */
fun themeAccentColor(context: Context): Int {
    val index = AppPreferences.getAccentIndex(context, DEFAULT_ACCENT_INDEX)
    val picked = if (index == CUSTOM_ACCENT_INDEX) {
        customAccentColorOrNull(AppPreferences.getCustomAccent(context))
            ?: KBAccentPalette[DEFAULT_ACCENT_INDEX].color
    } else {
        KBAccentPalette.getOrNull(index)?.color
            ?: KBAccentPalette[DEFAULT_ACCENT_INDEX].color
    }
    // Part A F1, the half that is not Compose: the player chrome and the guide
    // rows tint themselves from this int, so leaving it on the picked accent
    // would make the one screen that covers everything else ignore the switch.
    // Reads the STORED pref, like the rest of this function (it runs before any
    // composition exists).
    if (DynamicAccentRules.applies(
            Build.VERSION.SDK_INT,
            AppPreferences.getDynamicColor(context)
        ) &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        return DynamicAccentRules.resolve(
            applies = true,
            wallpaperPrimaryArgb = dynamicWallpaperPrimary(context).toArgb(),
            pickedArgb = picked.toArgb()
        )
    }
    return picked.toArgb()
}

/**
 * The background tone for the launch WINDOW, for the layer that paints before
 * Compose exists.
 *
 * The theme's `colorBackground` is a static resource, so it could only ever
 * match one of the two palettes: an AMOLED-enabled launch flashed the ordinary
 * void first, and an ordinary launch flashed pure black under every screen that
 * is not Home. Mirrors [KBVoid] instead. Reads the STORED toggle, like
 * [themeAccentColor], because it is called from an Activity that has not
 * composed yet.
 */
fun themeVoidWindowColor(context: Context): Int =
    if (AppPreferences.getAmoledBlack(context)) KBVoidAmoled.toArgb() else KBVoidDefault.toArgb()

private val pureBlackActive: Boolean
    get() = kbAmoledBlackState.value && kbPureBlackSurfaceState.value

val KBVoid: Color
    get() = if (kbAmoledBlackState.value) KBVoidAmoled else KBVoidDefault
val KBSurface: Color
    get() = when {
        pureBlackActive -> KBSurfacePureBlack
        kbAmoledBlackState.value -> KBSurfaceAmoled
        else -> KBSurfaceDefault
    }
val KBSurfaceRaised: Color
    get() = when {
        pureBlackActive -> KBSurfaceRaisedPureBlack
        kbAmoledBlackState.value -> KBSurfaceRaisedAmoled
        else -> KBSurfaceRaisedDefault
    }

/** One choice in the accent palette: a string resource for its name, and its colour. */
data class KBAccentColor(val nameRes: Int, val color: Color)

/**
 * The app's accent palette - a broad spread of hues for the global theme
 * changer, all bright enough to read AS the accent on the dark screening-room
 * surfaces (a mid-tone that looks right as a chip fill is invisible as a
 * 1dp border). The FIRST entry is the default, which is why the stored
 * preference is an index rather than a colour: index 0 means "untouched".
 *
 * Batch H1: every display name is a resource so es/de/ja localize without
 * changing any colour or order.
 */
val KBAccentPalette: List<KBAccentColor> = listOf(
    KBAccentColor(R.string.accent_palette_brass, Color(0xFFE8A33D)),
    KBAccentColor(R.string.accent_palette_amber, Color(0xFFF0B44A)),
    KBAccentColor(R.string.accent_palette_gold, Color(0xFFF2C14E)),
    KBAccentColor(R.string.accent_palette_ember, Color(0xFFE8752F)),
    KBAccentColor(R.string.accent_palette_coral, Color(0xFFFF6B5C)),
    KBAccentColor(R.string.accent_palette_crimson, Color(0xFFE14B57)),
    KBAccentColor(R.string.accent_palette_ruby, Color(0xFFD2385A)),
    KBAccentColor(R.string.accent_palette_rose, Color(0xFFF06A8A)),
    KBAccentColor(R.string.accent_palette_magenta, Color(0xFFE247A6)),
    KBAccentColor(R.string.accent_palette_orchid, Color(0xFFC05CE0)),
    KBAccentColor(R.string.accent_palette_violet, Color(0xFF9B6BE8)),
    KBAccentColor(R.string.accent_palette_indigo, Color(0xFF6E7BE8)),
    KBAccentColor(R.string.accent_palette_sapphire, Color(0xFF4C82E8)),
    KBAccentColor(R.string.accent_palette_azure, Color(0xFF3C9BE8)),
    KBAccentColor(R.string.accent_palette_ice, Color(0xFF7FD3E8)),
    KBAccentColor(R.string.accent_palette_cyan, Color(0xFF35C4D8)),
    KBAccentColor(R.string.accent_palette_teal, Color(0xFF2FC2A8)),
    KBAccentColor(R.string.accent_palette_emerald, Color(0xFF35C56B)),
    KBAccentColor(R.string.accent_palette_lime, Color(0xFF8FD14A)),
    KBAccentColor(R.string.accent_palette_chartreuse, Color(0xFFC2D64B)),
    KBAccentColor(R.string.accent_palette_sand, Color(0xFFD9C08A)),
    KBAccentColor(R.string.accent_palette_copper, Color(0xFFC98A5E)),
    KBAccentColor(R.string.accent_palette_slate, Color(0xFF8FA3BF)),
    KBAccentColor(R.string.accent_palette_neon_pink, Color(0xFFFF4FA3))
)

/** The accent index used when the viewer has never chosen one (the brass). */
const val DEFAULT_ACCENT_INDEX = 0

/** Backing state for the accent choice. Init from prefs at app start. */
val kbAccentIndexState = mutableStateOf(DEFAULT_ACCENT_INDEX)

/**
 * The index that means "the viewer's own colour" rather than a palette entry.
 *
 * It sits one past the end of [KBAccentPalette], so every index an existing
 * install already stored keeps meaning exactly what it meant before, and an
 * index read back from a newer build on an older one lands out of range and
 * falls back to the default rather than throwing.
 */
val CUSTOM_ACCENT_INDEX = KBAccentPalette.size

/**
 * Backing state for the custom accent: null when the viewer has not set one.
 *
 * Mirrored from the pref by [refreshThemeMirrors] like the index above, so a
 * colour typed in Settings repaints every screen at once.
 */
val kbCustomAccentState = mutableStateOf<Color?>(null)

/**
 * The accent colour a stored index resolves to.
 *
 * The custom sentinel resolves to [custom] when the viewer has set one, and to
 * the palette default when they have not - an index synced from a device that
 * has a custom colour must not leave this one with no accent at all. Any other
 * out-of-range index falls back the same way. Pure, so [ThemeAccentTest] can
 * pin the resolution without a composition.
 */
fun accentForIndex(index: Int, custom: Color?): Color =
    if (index == CUSTOM_ACCENT_INDEX) {
        custom ?: KBAccentPalette[DEFAULT_ACCENT_INDEX].color
    } else {
        KBAccentPalette.getOrNull(index)?.color
            ?: KBAccentPalette[DEFAULT_ACCENT_INDEX].color
    }

/**
 * The one accent, app-wide. Every Compose call site reads this getter, so
 * changing [kbAccentIndexState] or [kbCustomAccentState] recomposes the whole
 * UI - the same mechanism the AMOLED surface tokens above use. The palette is
 * never empty, so the default is always a real colour.
 *
 * Dynamic color (spec 2026-11-16, Part A) redirects it: while the phone's switch
 * is on, the wallpaper palette's primary wins and the picked accent waits behind
 * [kbDynamicAccentState]. That is the whole fix for "the switch changes nothing" -
 * the picked accent was always what the UI read, so the switch has to move THIS
 * value, not just the Material scheme nobody consults.
 */
val KBAccent: Color
    get() = Color(
        DynamicAccentRules.resolve(
            applies = kbDynamicColorState.value,
            wallpaperPrimaryArgb = kbDynamicAccentState.value?.toArgb(),
            pickedArgb = accentForIndex(kbAccentIndexState.value, kbCustomAccentState.value).toArgb()
        )
    )

/**
 * The app's own brand accent (the default brass), pinned.
 *
 * The launch splash is the one brand moment: it must never follow the last
 * profile's custom colour, the dynamic wallpaper, or a synced accent. The
 * profile accent takes over on the first app surface after the splash fade,
 * including the "Finding sources" auto-play splash (Kenny fence: that surface
 * uses the profile accent, not the pinned brand colour). Reads only the
 * immutable palette default, so it also cannot be changed by
 * [refreshThemeMirrors] or a composition-local live mirror.
 */
val KBBrandAccent: Color
    get() = KBAccentPalette[DEFAULT_ACCENT_INDEX].color

/** The readable text variant of the pinned brand accent for the launch splash. */
val KBBrandAccentText: Color
    get() = Color(
        liftForContrast(
            KBAccentPalette[DEFAULT_ACCENT_INDEX].color.toArgb(),
            KB_ACCENT_TEXT_MIN_CONTRAST
        )
    )

/**
 * The stored custom accent as a colour, or null when none is set.
 *
 * `0` is the stored "unset" sentinel: ARGB 0x00000000 is fully transparent
 * black, which is not a colour anybody could pick as a visible accent.
 */
fun customAccentColorOrNull(argb: Int): Color? =
    if (argb == 0) null else Color(argb)

/**
 * A colour split into the custom picker's three bars.
 *
 * [hue] is in degrees (0 until 360), [saturation] and [brightness] are
 * fractions (0..1). This is the model the picker edits: a television has no
 * free pointer and no colour wheel, and almost nobody can recite a colour
 * code, so the accent is MIXED on three D-pad bars instead of typed.
 */
data class KBHsv(val hue: Float, val saturation: Float, val brightness: Float)

/**
 * Splits an ARGB int into the picker's three bars.
 *
 * Deliberately pure Kotlin rather than android.graphics.Color's conversions:
 * the JVM unit tests run against the android.jar stub
 * (`unitTests.isReturnDefaultValues = true`), where those calls return their
 * default values instead of doing anything, which would make the picker's
 * maths impossible to pin. A grey has no hue and reports 0.
 */
fun hsvFromArgb(argb: Int): KBHsv {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val hue = when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    return KBHsv(
        hue = if (hue < 0f) hue + 360f else hue,
        saturation = if (max == 0f) 0f else delta / max,
        brightness = max
    )
}

/**
 * Rebuilds an opaque ARGB int from the picker's three bars.
 *
 * The inverse of [hsvFromArgb], rounded to the nearest byte so a colour taken
 * out to the bars and put back home is unchanged - otherwise reopening
 * Settings would darken the viewer's accent by a notch every time. Out-of-range
 * input is clamped and the hue wraps (370 degrees is 10), so a caller can hand
 * in the result of an arithmetic step without pre-sorting it.
 */
fun argbFromHsv(hue: Float, saturation: Float, brightness: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = brightness.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * The stored custom accent as `#RRGGBB` for the picker's read-out, or blank
 * when unset. Shown, never typed into: it is there for the viewer who does
 * know colour codes, not as the way to choose one.
 */
fun customAccentHexText(argb: Int): String {
    if (argb == 0) return ""
    return "#" + Integer.toHexString(argb and 0xFFFFFF).padStart(6, '0').uppercase()
}

/**
 * Contrast floor tokens (Batch J, fifth sweep).
 *
 * WCAG relative luminance and contrast ratio are pure ARGB math so the theme
 * tokens and the JVM tests read the same numbers. The accent itself stays the
 * true chosen colour for fills, borders and glow; [KBAccentText] and
 * [KBAccentFocus] are getters that lift it just enough to clear the floor on
 * every dark surface variant (normal, raised, AMOLED, pure black).
 */
const val KB_ACCENT_TEXT_MIN_CONTRAST = 4.5
const val KB_FOCUS_BORDER_MIN_CONTRAST = 3.0

/** Every background the accent can be drawn on. The lightest is #1D2530. */
internal val KBContrastSurfacesArgb: List<Int> = listOf(
    0xFF0A0E14.toInt(),
    0xFF141A24.toInt(),
    0xFF1D2530.toInt(),
    0xFF000000.toInt(),
    0xFF06080B.toInt(),
    0xFF0D1117.toInt(),
    0xFF050505.toInt()
)

/** WCAG relative luminance of an opaque ARGB colour: 0 black, 1 white. */
fun relativeLuminance(argb: Int): Double {
    fun channel(value: Int): Double {
        val s = value / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }
    val red = channel((argb shr 16) and 0xFF)
    val green = channel((argb shr 8) and 0xFF)
    val blue = channel(argb and 0xFF)
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}

/** WCAG contrast ratio between two opaque ARGB colours, 1.0 to 21.0. */
fun contrastRatio(a: Int, b: Int): Double {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

fun contrastRatio(a: Color, b: Color): Double = contrastRatio(a.toArgb(), b.toArgb())

/** Smallest contrast of [argb] against the app's surface variants. */
fun minContrastAgainstSurfaces(
    argb: Int,
    surfaces: List<Int> = KBContrastSurfacesArgb
): Double = surfaces.minOf { background -> contrastRatio(argb, background) }

/**
 * Lifts [argb] toward white along its own hue/saturation until it clears
 * [minimum] contrast against every surface. Returns [argb] untouched when it
 * already passes, so Emerald and Brass keep their settled look. The exact
 * chosen colour is never overwritten: callers use this only for the text or
 * focus token, never the fill.
 */
fun liftForContrast(
    argb: Int,
    minimum: Double,
    surfaces: List<Int> = KBContrastSurfacesArgb
): Int {
    val opaque = argb or 0xFF000000.toInt()
    if (minContrastAgainstSurfaces(opaque, surfaces) >= minimum) return opaque
    val hsv = hsvFromArgb(opaque)
    // Raise brightness first (keeps saturated hues vivid), then desaturate at
    // full brightness toward white while preserving the hue. A saturated red
    // like #D90004 cannot reach 4.5:1 at full brightness, so the old fallback
    // returned pure white and threw the hue away; reducing saturation gives
    // the readable #FF4246-shaped red instead.
    val brightest = argbFromHsv(hsv.hue, hsv.saturation, 1f)
    if (minContrastAgainstSurfaces(brightest, surfaces) < minimum) {
        // low = a passing (less saturated) value, high = a failing (more
        // saturated) value; keep the LARGEST saturation that clears the floor
        // so the lifted colour stays as vivid as the hue allows.
        var low = 0f
        var high = hsv.saturation
        repeat(24) {
            val mid = (low + high) / 2f
            val candidate = argbFromHsv(hsv.hue, mid, 1f)
            if (minContrastAgainstSurfaces(candidate, surfaces) >= minimum) {
                low = mid
            } else {
                high = mid
            }
        }
        return argbFromHsv(hsv.hue, low, 1f)
    }
    var low = hsv.brightness
    var high = 1f
    repeat(24) {
        val mid = (low + high) / 2f
        val candidate = argbFromHsv(hsv.hue, hsv.saturation, mid)
        if (minContrastAgainstSurfaces(candidate, surfaces) >= minimum) {
            high = mid
        } else {
            low = mid
        }
    }
    return argbFromHsv(hsv.hue, hsv.saturation, high)
}

/** The readable shade the picker offers when a custom accent is too dark. */
fun readableAccentShade(argb: Int): Int =
    liftForContrast(argb, KB_ACCENT_TEXT_MIN_CONTRAST)

/**
 * Foreground for a filled-accent surface (Batch F1), computed per accent.
 *
 * Emerald, Brass and every other bright accent keep the app's void foreground
 * byte-identical when it already clears 4.5:1; darker accents (Ruby and dark
 * custom picks) switch to white (or pure black at the luminance crossover) so
 * filled-pill text never drops below 4.5:1.
 */
const val KB_ON_ACCENT_MIN_CONTRAST = 4.5
const val KB_ON_ACCENT_VOID_ARGB = 0xFF0A0E14.toInt()
const val KB_ON_ACCENT_WHITE_ARGB = 0xFFFFFFFF.toInt()
const val KB_ON_ACCENT_BLACK_ARGB = 0xFF000000.toInt()

fun onAccentColor(accentArgb: Int): Int {
    val voidContrast = contrastRatio(accentArgb, KB_ON_ACCENT_VOID_ARGB)
    val whiteContrast = contrastRatio(accentArgb, KB_ON_ACCENT_WHITE_ARGB)
    if (voidContrast >= KB_ON_ACCENT_MIN_CONTRAST && voidContrast >= whiteContrast) {
        return KB_ON_ACCENT_VOID_ARGB
    }
    if (whiteContrast >= KB_ON_ACCENT_MIN_CONTRAST) return KB_ON_ACCENT_WHITE_ARGB
    // At the luminance crossover neither void nor white clears 4.5:1; pure
    // black always does once white has failed.
    return KB_ON_ACCENT_BLACK_ARGB
}

/** Filled-accent foreground: void where it passes, white/black otherwise. */
val KBOnAccent: Color
    get() = Color(onAccentColor(KBAccent.toArgb()))

/** Accent as text: the true accent lifted to at least 4.5:1 on the surfaces. */
val KBAccentText: Color
    get() = Color(liftForContrast(KBAccent.toArgb(), KB_ACCENT_TEXT_MIN_CONTRAST))

/** Accent as focus border: the true accent lifted to at least 3:1. */
val KBAccentFocus: Color
    get() = Color(liftForContrast(KBAccent.toArgb(), KB_FOCUS_BORDER_MIN_CONTRAST))

val KBTextHi = Color(0xFFF3EFE4)
val KBTextLo = Color(0xFF8891A0)
// Neutral plate under transparent logo/art cutouts (K4, batch K).
val KBLogoPlate = Color(0xFF6B6B6B)
val KBDanger = Color(0xFFB0453C)
// A destructive label that stays legible on the RAISED surface under focus.
// KBDanger is a plate tint: at 16px on KBTextHi's plate it reads, but a focused
// card lifts to KBSurfaceRaised and wears the accent focus glow, and the dark
// red was reported washed out there (the review queue's REMOVE). Same hue, lit
// enough to hold contrast against either plate.
val KBDangerHi = Color(0xFFFF7A6E)
val KBSuccess = Color(0xFF3DBB6A)
// Semantic badge companions (muted, same screening-room palette): season
// finales, next-up, new seasons on Up-Next cards. Raw Material-palette
// literals previously used here clashed with the brass accent.
val KBRust = Color(0xFFA8542E)   // burned sienna — season finale
val KBSteel = Color(0xFF3E5C76)  // desaturated navy — next up
val KBPlum = Color(0xFF6E4E7E)   // muted aubergine — new season

// The card corner as both a dp value and a shape: the player's end-of-episode
// artwork is built from classic Views, which clip through an outline and need a
// radius rather than a Shape (see PosterEdge.radiusDp). One value, both sides.
val KBCornerCardDp = 12.dp
val CardShape = RoundedCornerShape(KBCornerCardDp)

// The corner scale. Radii had drifted to fourteen distinct literals
// (2/3/4/5/6/8/10/12/13/14/16/18/20/999) with no rule behind which surface
// got which: two dialogs a screen apart at 16 and 18 and 20, the same inner
// row at 14 on one screen and 12 on the next. Two dp of corner is invisible
// at ten feet, so the drift bought nothing and only made the code
// unpredictable. Everything now comes from this scale. The only literals left
// are the 2–5dp hairline radii on progress bars and dividers, where the shape
// of a few-dp-tall bar genuinely does depend on the exact value.
//
// Shape families — one family per surface type, TV and phone. This table is
// the document of record: a full-width row never wears a pill plate, an inset
// badge never paints a row, and poster tiles keep the viewer's Poster Edge choice.
//
// | Family | Token | Surfaces | Rule |
// |---|---|---|---|
// | Row | KBShapeRow 16dp | full-width list/settings/menu/dialog rows | wrapper, fill, border, ring and ripple clip all Row; silhouette never changes with state |
// | Card/tile | KBShapeCard 12dp (= CardShape) | poster tiles, grid cards, inner tiles | poster edge stays the viewer's Poster Edge choice |
// | Pill | KBShapePill 999dp | wrap-content choice pills/chips, avatars, dots, accent bars | wrapper must be pill too (SettingsPillCard pattern); never a full-width row plate |
// | Panel/Dialog | KBShapePanel 18 / KBShapeDialog 24 | panels, hero cards, floating dialog/menu plates | one plate, one token, shadow+clip+border agree |
// | Badge | KBShapeChip 10 / KBShapeSmall 8 | inset rating/badge chips, small controls, checkbox squares | inset only — never the plate of a full-width row |
// | Sheet | KBShapeSheet 28 | phone bottom-sheet plates | one plate, one token, 12dp inset; not a full-width row |
val KBShapePanel = RoundedCornerShape(18.dp) // dialogs, panels, hero cards
val KBShapeDialog = RoundedCornerShape(24.dp) // one floating dialog/menu plate
val KBShapeSheet = RoundedCornerShape(28.dp) // phone bottom-sheet plate (sheet family)
val KBShapeRow = RoundedCornerShape(16.dp) // menu and settings rows
val KBShapeCard = CardShape // cards, tiles, inner rows, list rows
val KBShapeChip = RoundedCornerShape(10.dp) // rating / badge chips
val KBShapeSmall = RoundedCornerShape(8.dp) // small pills, poster fans
val KBShapePill = RoundedCornerShape(999.dp) // avatars, fully-round pills

// A firmer-than-card radius for a poster's "Pill" edge. Not KBShapePill: a
// capsule rounds a portrait poster's short side by half its width, which eats
// into the artwork and clips the corners of the image. This is a plain, larger
// corner instead, so a pill poster reads as "more curved than rounded" rather
// than as a lozenge.
val KBCornerSoftPillDp = 20.dp
val KBShapeSoftPill = RoundedCornerShape(KBCornerSoftPillDp)

// The screen edge: the one inset a screen lines its own content up to.
//
// Like the corner scale, this had drifted - Search and the two discover grids
// inset their rails by 20dp while the rest of the app used 24dp - and because
// the drift was only ever a few dp it never read as a mistake, just as screens
// that did not quite line up when the viewer walked from one to the next. Home
// is the documented exception and keeps its 12dp edge (see
// [TvSafeAreaHorizontal] in HomeScreen): its hero is full-bleed by design.
val KBScreenEdge = 24.dp

/**
 * The spacing scale.
 *
 * Gaps had drifted the same way the corners and the focus scales did: two
 * rails of the same posters spaced 10dp on one screen and 12dp on the next, a
 * list ending 16dp above the rail under it and 24dp above the one after that.
 * Four dp is invisible at ten feet, so nothing was gained by the drift - only
 * unpredictability. Everything comes from these five steps; a gap that needs
 * its own value needs its own comment saying why.
 */
object KBSpacing {
    /** Between a label and the thing it labels. */
    val xs = 4.dp

    /** Between chips inside one row. */
    val sm = 8.dp

    /** Between items in a row or a grid - the default gap. */
    val md = 12.dp

    /** Between a section and the section after it. */
    val lg = 16.dp

    /** A screen's own padding, and the space past the end of a list. */
    val xl = 24.dp
}

// The focus scale. D-pad focus is the app's most-touched feedback — a viewer
// crosses a rail in twenty focus steps — and like the corner radii it had
// drifted to nine hand-picked values (1.0 / 1.015 / 1.02 / 1.03 / 1.04 / 1.05 /
// 1.06 / 1.08 / 1.1) with no rule behind them: two chips in one row grew by
// different amounts, and the same kind of button grew by 1.04 on one screen
// and 1.08 on another. The rule that actually applies is the surface's own
// size — a fixed percentage of a chip is a few pixels, and the same percentage
// of a full-bleed row is a lurch that shoves its neighbors — so the scale is
// now chosen by surface class and nothing else:
//
//   card (1.015) < row (1.02) < button (1.04) < chip (1.06) < tile (1.08)
//
// The card sat at 1.03 until 2026-11-26: a rail walk runs two of these
// animations per D-pad step (the card being left shrinking, the one being
// entered growing) on top of the scroll, and the lift is the cheapest piece of
// that work there is to halve. It is not the cue at rest either — the 2dp ring
// is — so a smaller lift costs nothing a viewer was reading. That puts the card
// just UNDER the row rather than just over it; every other pair is unchanged.
//
// KBFocusNone is not "unpolished": a surface wider than about half the screen
// takes its focus cue from color and border instead, because growing it would
// move more than it lights up.
const val KBFocusNone = 1f
const val KBFocusRow = 1.02f
const val KBFocusCard = 1.015f
const val KBFocusButton = 1.04f
const val KBFocusChip = 1.06f
const val KBFocusTile = 1.08f

// The press-in: what an interactive surface does under Select. tv-material3's
// default press scale is 1f, so until now a click produced nothing but the
// ripple — the one interaction a viewer performs thousands of times had no
// physical feel. A surface that travels toward the viewer when focused and
// back away when pressed is most of the difference between poking a picture
// and pressing a button.
const val KBFocusPressed = 0.97f

// Focus glow radius: the shared card, and the smaller controls that host it.
val KBFocusGlow = 12.dp
val KBFocusGlowSmall = 8.dp

// The one focus ring and the one selected-wash ring. Every surface reads these
// instead of spelling out its own 2dp accent border, so the ring stays pixel-
// identical across rows, grids, chips and menus (Batch A, 2026-12-17).
val KBFocusBorder: BorderStroke get() = BorderStroke(2.dp, KBAccentFocus)
val KBFocusBorderSelected: BorderStroke get() = BorderStroke(1.dp, KBAccent.copy(alpha = 0.35f))

/**
 * D1 (2027-01-01): uniform inset between a picker chrome pill's visible bounds
 * and its focus ring. Picker chrome chips use no focus scale and no glow, so
 * ring bounds = pill bounds + this token on every side (never inflated by
 * KBFocusChip or a blurred shadow).
 */
val KBFocusRingInset = 4.dp

// The modernize language (2026-12-17): one translucent pill fill, one dialog
// plate fill, one selected wash, and the neutral hairline every plate carries.
val KBPillSurface: Color get() = KBSurfaceRaised.copy(alpha = 0.82f)
val KBPlateSurface: Color get() = KBSurfaceRaised.copy(alpha = 0.95f)
val KBSelectedFill: Color get() = KBAccent.copy(alpha = 0.18f)
val KBSelectedBorder: Color get() = KBAccent.copy(alpha = 0.35f)
val KBHairline: Color get() = KBTextLo.copy(alpha = 0.18f)

/**
 * The one floating dialog/menu plate: 24dp radius, raised surface at 0.95
 * over the scrim, 12dp shadow and a 1dp neutral hairline. Callers keep their
 * own padding and accent heading; shadow/clip/border order is fixed here so
 * every dialog and menu reads the same, including on AMOLED where the hairline
 * carries the elevation.
 */
fun Modifier.kbDialogPlate(shape: Shape = KBShapeDialog): Modifier = this
    .shadow(12.dp, shape, clip = false)
    .clip(shape)
    .background(KBPlateSurface, shape)
    .border(1.dp, KBHairline, shape)

/**
 * The inner pill-surface panel: 16dp radius, 0.82 raised wash and the neutral
 * hairline. Used for panels nested inside a modern outer plate (tracker connect
 * inners, IPTV diagnostics) so an inner block reads as part of the same
 * surface family instead of a flat opaque slab.
 */
fun Modifier.kbPillPanel(shape: Shape = KBShapeRow): Modifier = this
    .clip(shape)
    .background(KBPillSurface, shape)
    .border(1.dp, KBHairline, shape)

// Side room a horizontal CHIP row must leave inside its own scroll bounds.
//
// A LazyRow clips its content to its own bounds, so a chip that grows by
// KBFocusChip (and carries a KBFocusGlowSmall glow) was cut flat along the
// row's left edge: the discover screens' genre row clipped the focused "All"
// chip, and the Library filter strip had the same cut on its first control,
// which is the one focus lands on. Neither could be fixed by padding the row
// from outside - a parent's padding is OUTSIDE the clip, which is why the
// chip still lost its left border and glow there.
//
// A row pairs `contentPadding = PaddingValues(horizontal = KBFocusChipInset)`
// (the inset is inside the clip, so the growth has somewhere to go) with
// `offset(x = -KBFocusChipInset)` (which cancels it on the outside, leaving
// the caller's left alignment - 28dp on the discover screens, 24dp in the
// Library - exactly as it was). The last chip gets the mirrored room, so
// focusing it at the end of the row is not clipped either.
//
// 12dp covers the widest chip at this scale (growth is 3% of a chip's own
// width per side, so only a 400dp chip would outgrow it) plus the 8dp glow.
val KBFocusChipInset = 12.dp

// Side room a vertical list of ROWS must leave inside its own scroll bounds -
// the counterpart of [KBFocusChipInset] one axis over, and needed for the same
// reason: a LazyColumn clips its content to its own bounds, so a card that
// focus had to scroll to was sheared off flat along the bottom edge of the
// list, its 2dp border and its glow simply ending there. The FIRST card of a
// section never showed it - focus arrives from the row above with that card
// already fully visible, so nothing scrolls - and every card after it, which
// the D-pad does have to scroll to, did.
//
// It cannot be fixed by padding the list: `contentPadding` sits inside the
// clip, and the default bring-into-view is handed the scrollable's whole
// viewport and counts the focused node's LAYOUT rectangle as visible the
// moment it fits in that. The margin therefore has to be given to the scroll in
// a BringIntoViewSpec, which IS handed the viewport and can inset it by this
// (see the sports hub's HubList).
//
// 16dp is the 12dp glow plus the ~1% of its own height that [KBFocusRow] grows
// a card by per side; a 400dp row is still inside it.
//
// Read it as the room AROUND the card the viewer sees: the hub's landing
// (SportsCardBringIntoViewSpec) expands the measured layout rect by that same
// glow and half-growth before it reads this margin, so a tall focused card -
// the WNBA Finals shape - is landed with its drawn bottom edge clear instead of
// its layout edge. The value is unchanged on purpose: it is a margin, and a
// margin measured from the wrong rect was the defect, not a margin too small.
val KBFocusRowInset = 16.dp

/**
 * The app's one family, in four static weights.
 *
 * Inter rather than a condensed display face because most of this app's text is
 * 11-16sp: a poster face sets that small copy cramped and heavy, and it only
 * shipped three weights (Medium and up), so body text had no regular to fall
 * back to. Inter reads true-to-size at these sizes and has a real Regular.
 *
 * Static weights, not the variable file: [FontFamily] here is built from
 * `Font(resId, weight)` entries, and a variable font would need a different
 * loading path for no gain at four weights.
 */
val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold)
)

private val KBStreamColorScheme get() = darkColorScheme(
    primary = KBAccent,
    onPrimary = KBOnAccent,
    background = KBVoid,
    surface = KBSurface,
    onBackground = KBTextHi,
    onSurface = KBTextHi
)

// EVERY slot is defined, not just the handful the first pass needed. A
// Typography slot that is left out silently keeps TV Material3's default,
// which is the platform font — so screen titles, dialog titles, section
// labels and chips written against headlineSmall / headlineMedium /
// titleSmall / labelMedium were rendering in Roboto while the rest of the app
// was in the bundled face. Which typeface a heading got depended on nothing
// but which style name the call site happened to pick.
//
// One family, hierarchy by weight: Bold display, SemiBold titles, Regular body,
// Medium labels. Batch I1 bumps the body/title/label slots for ten-foot TV
// viewing; the phone scale lives in KBPhoneTypography. Tracking
// is near zero because the old 1-1.5sp was compensating for condensed forms;
// labels keep a breath of it for the eyebrow feel. The hierarchy is strictly
// ordered:
//   displayLarge > displayMedium > displaySmall > headlineLarge >
//   headlineMedium > headlineSmall > titleLarge > titleMedium > titleSmall
private val KBStreamTypography = Typography(
    displayLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 40.sp, letterSpacing = (-0.5).sp
    ),
    displayMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.5).sp
    ),
    displaySmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = 0.sp
    ),
    headlineLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, letterSpacing = 0.sp, lineHeight = 34.sp
    ),
    headlineMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, letterSpacing = 0.sp, lineHeight = 32.sp
    ),
    headlineSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = 0.sp, lineHeight = 28.sp
    ),
    titleLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, letterSpacing = 0.sp, lineHeight = 26.sp
    ),
    // Batch I1: the TV body/rail scale is bumped for ten-foot viewing. The
    // phone keeps its arm's-length scale in [KBPhoneTypography].
    titleMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, letterSpacing = 0.sp, lineHeight = 24.sp
    ),
    titleSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = 0.sp, lineHeight = 22.sp
    ),
    bodyLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 18.sp, letterSpacing = 0.15.sp, lineHeight = 26.sp
    ),
    bodyMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, letterSpacing = 0.15.sp, lineHeight = 22.sp
    ),
    bodySmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, letterSpacing = 0.15.sp, lineHeight = 18.sp
    ),
    labelLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, letterSpacing = 0.5.sp, lineHeight = 22.sp
    ),
    labelMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, letterSpacing = 0.sp, lineHeight = 18.sp
    ),
    labelSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.sp, lineHeight = 16.sp
    )
)

/**
 * Batch I1: the unchanged phone type scale. MobileTheme maps these slots into
 * Material 3 so ten-foot TV bumps never alter phone paint.
 */
internal val KBPhoneTypography = Typography(
    displayLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 40.sp, letterSpacing = (-0.5).sp
    ),
    displayMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.5).sp
    ),
    displaySmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = 0.sp
    ),
    headlineLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, letterSpacing = 0.sp, lineHeight = 34.sp
    ),
    headlineMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, letterSpacing = 0.sp, lineHeight = 32.sp
    ),
    headlineSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = 0.sp, lineHeight = 28.sp
    ),
    titleLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, letterSpacing = 0.sp, lineHeight = 26.sp
    ),
    titleMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = 0.sp, lineHeight = 22.sp
    ),
    titleSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 0.sp, lineHeight = 20.sp
    ),
    bodyLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, letterSpacing = 0.15.sp, lineHeight = 24.sp
    ),
    bodyMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, letterSpacing = 0.15.sp, lineHeight = 20.sp
    ),
    bodySmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, letterSpacing = 0.15.sp, lineHeight = 16.sp
    ),
    labelLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, letterSpacing = 0.5.sp, lineHeight = 20.sp
    ),
    labelMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.sp, lineHeight = 16.sp
    ),
    labelSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.sp, lineHeight = 14.sp
    )
)

/**
 * Semantic type roles (modernize third sweep, U3).
 *
 * Surfaces pick a role instead of overriding `fontWeight=` on a shared slot.
 * Every role carries its own line height; numeric meta carries tabular numerals
 * so codes, counts and runtimes do not shift width.
 */
/** Icon sizes: small (inline marks), medium (buttons), large (standalone). */
object KBIconSize {
    val sm = 16.dp
    val md = 18.dp
    val lg = 20.dp
}

object KBType {
    val heroMeta = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, letterSpacing = 0.15.sp, lineHeight = 20.sp
    )
    val heroMetaSecondary = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, letterSpacing = 0.sp, lineHeight = 16.sp
    )
    /** Shared badge/chip/readout roles: explicit Inter so TV never falls back. */
    val badge = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp, letterSpacing = 0.sp, lineHeight = 14.sp
    )
    val chip = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Medium,
        fontSize = 12.sp, letterSpacing = 0.sp, lineHeight = 16.sp
    )
    val readout = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp, letterSpacing = 0.sp, lineHeight = 28.sp
    )
    val bodySmall = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, letterSpacing = 0.15.sp, lineHeight = 16.sp
    )
    val cardTitle = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, letterSpacing = 0.sp, lineHeight = 16.sp
    )
    val cardMeta = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.Medium,
        fontSize = 11.sp, letterSpacing = 0.sp, lineHeight = 14.sp,
        fontFeatureSettings = "tnum"
    )
    val eyebrow = TextStyle(
        fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp, letterSpacing = 0.5.sp, lineHeight = 14.sp
    )
}

/**
 * Material 3's five shape slots on the app's own radii, mirroring the phone
 * theme's standard slots. The phone-only increased slots stay in MobileTheme.
 */
private val KBStreamShapes = Shapes(
    extraSmall = KBShapeSmall,
    small = KBShapeCard,
    medium = KBShapeCard,
    large = KBShapePanel,
    extraLarge = KBShapePanel,
)

@Composable
fun KBStreamTheme(content: @Composable () -> Unit) {
    // darkColorScheme() builds a fresh ColorScheme. It is the provider value of
    // the whole app, so allocating it on every theme recomposition was needless
    // churn; remember it until one of its inputs actually moves.
    val colorScheme = remember(KBAccent, KBVoid, KBSurface) { KBStreamColorScheme }
    MaterialTheme(
        colorScheme = colorScheme,
        shapes = KBStreamShapes,
        typography = KBStreamTypography,
        content = content
    )
}
