package com.kennyb1201.kbstream.ui.player

/**
 * The one mapping from the app's subtitle settings to what each renderer can
 * honour - and the one list of text sizes both engines answer to.
 *
 * Two questions live here, because they are the same question asked twice:
 * what a size index means to an IMAGE-based renderer (the scale and lift
 * below), and what it means to mpv's own text renderer ([mpvFontSize], which
 * is stated in the main player's sp steps so the two engines cannot disagree
 * about how big "large" is).
 *
 * Text cues are restyled directly (size, background, gravity). The other two
 * subtitle paths in the Exo player are pictures with authored pixels: Media3's
 * bitmap cues (PGS today) and the libass overlay that typesets an ASS/SSA
 * script. Neither can be re-typeset by the app, so the honest mapping of the
 * two settings that DO mean something for a picture is:
 *
 *  - SIZE is a scale on the view, anchored bottom-centre - where a subtitle
 *    sits - so growing it pushes up from the same baseline instead of sinking
 *    off screen;
 *  - POSITION is a vertical lift, in the same low / mid / high bands the text
 *    renderer's gravity uses.
 *
 * Kept as a top-level object with no Android types so the rule is testable on
 * the JVM, and shared by both paths so a bitmap cue and an ASS line cannot
 * disagree about what "large" or "high" means (audit U-F14).
 */
internal object SubtitleOverlayStyle {

    /** The size steps, as the preference stores them. */
    const val SIZE_SMALL = 0
    const val SIZE_NEUTRAL = 1
    const val SIZE_LARGE = 2
    const val SIZE_XL = 3

    /** The position steps, as the preference stores them. */
    const val POSITION_LOW = 0
    const val POSITION_MID = 1
    const val POSITION_HIGH = 2

    /** +/-15/20% around the authored picture, matching the text steps. */
    const val SCALE_SMALL = 0.85f
    const val SCALE_LARGE = 1.2f
    const val SCALE_XL = 1.45f

    /**
     * How far one position step lifts the picture, in dp. Unified with the
     * Exo text renderer's Low/Mid/High bands (56dp / 112dp), so the same
     * position setting lands in the same band on both engines.
     */
    const val POSITION_STEP_DP = 56f

    /** Edge styles shared by the text renderer and the MPV engine. */
    const val EDGE_NONE = 0
    const val EDGE_OUTLINE = 1
    const val EDGE_SHADOW = 2

    /** Colour presets: ARGB values the style controls paint. */
    const val COLOR_WHITE = 0xFFFFFFFF.toInt()
    const val COLOR_YELLOW = 0xFFFFEB3B.toInt()
    const val COLOR_CYAN = 0xFF80DEEA.toInt()
    const val COLOR_GREEN = 0xFFA5D6A7.toInt()
    const val COLOR_ORANGE = 0xFFFFB74D.toInt()

    val COLOR_PRESETS: IntArray = intArrayOf(
        COLOR_WHITE, COLOR_YELLOW, COLOR_CYAN, COLOR_GREEN, COLOR_ORANGE
    )

    /**
     * Kenny photo 2027-01-01 — the clean Nuvio-style caption look:
     * white bold sans, a thin ~2px semi-transparent black outline, no window
     * or background box, minimal soft shadow and a low-centre bottom margin.
     *
     * These are the DEFAULTS only. Every stored viewer size, position, colour,
     * edge, background, opacity and typeface still overrides them; existing
     * ASS override behaviour and authored bitmap cues stay untouched.
     */
    const val DEFAULT_SIZE = SIZE_NEUTRAL
    const val DEFAULT_BACKGROUND = 0
    const val DEFAULT_POSITION = POSITION_LOW
    const val DEFAULT_COLOR = COLOR_WHITE
    const val DEFAULT_EDGE = EDGE_OUTLINE
    const val DEFAULT_OPACITY = 100
    const val DEFAULT_TYPEFACE = 0

    /** Exo/Media3 CaptionStyle edge width, about 2px on the photo scale. */
    const val OUTLINE_SIZE_PX = 2f

    /** Thin dark outline: black at ~80% alpha, not a hard opaque box. */
    const val OUTLINE_COLOR = 0xCC000000.toInt()
    const val OUTLINE_COLOR_MPV = "#CC000000"

    /** Minimal soft shadow, black at ~40% alpha with a one-pixel offset. */
    const val SOFT_SHADOW_COLOR = 0x66000000.toInt()
    const val SOFT_SHADOW_COLOR_MPV = "#66000000"
    const val SOFT_SHADOW_OFFSET_PX = 1f

    /**
     * Default caption height as a fraction of the player surface, matching
     * Media3's SubtitleView default (5.33% of frame height). This is the
     * photo look's relative height; an explicit viewer size still wins.
     */
    const val DEFAULT_TEXT_SIZE_FRACTION = 0.0533f

    /**
     * The view scale for a size index. An out-of-range index (a synced blob
     * written by another build) reads as neutral rather than throwing on the
     * first cue of every launch.
     */
    fun scaleForSize(sizeIndex: Int): Float = when (sizeIndex) {
        SIZE_SMALL -> SCALE_SMALL
        SIZE_LARGE -> SCALE_LARGE
        SIZE_XL -> SCALE_XL
        else -> 1f
    }

    /**
     * ONE authored bitmap line, as a fraction of the frame height.
     *
     * A bitmap subtitle is a picture: PGS authors it at a near-constant height
     * per line for a given frame (~48px on a 1080p frame), which is why a
     * bitmap line rendered 1:1 on a 1080p TV is already larger than the 18sp
     * text size and reads as "subtitles got bigger".
     *
     * A MEASURED STARTING VALUE, not a universal truth: an author can author
     * taller or shorter lines, and a bitmap that is not PGS has no reason to
     * follow it. If a field check shows a one-line bitmap rendering smaller
     * than one line of text, this is the ONE number to move - never a
     * per-title or per-resolution table.
     */
    const val BITMAP_LINE_FRACTION = 0.045f

    /** Never shrink a bitmap below this: unreadable is worse than oversized. */
    const val BITMAP_SCALE_MIN = 0.2f

    /**
     * The scale for a BITMAP subtitle, computed in the SAME space the painter
     * draws in: fractions of the subtitle surface's height (spec 2026-11-30, F1).
     *
     * Media3's `SubtitlePainter` draws a PGS cue at `parentHeight * cue.bitmapHeight`,
     * and that fraction is the authored bitmap height over the PLANE it was
     * authored on (`PgsParser`), not over the playing video's current height. So
     * the one number that turns authored lines into text lines is a divisor in
     * that same fraction space:
     *
     *  - a cue one authored line tall ([BITMAP_LINE_FRACTION]) is painted
     *    `viewHeight * 0.045` high, and this scale - `target / viewHeight / 0.045`
     *    - renders it at exactly the TEXT height of [sizeIndex];
     *  - a two-line cue is painted twice that tall, so it renders two text lines;
     *  - every cue's rendered height is `bitmapHeight fraction * viewHeight * scale`,
     *    strictly proportional to its authored size, with no rounding anywhere.
     *
     * The old version estimated a line count with `round(bitmapHeight / (frame *
     * 0.045))`, which put a cliff at every half line: 72px and 74px on a 1080
     * frame rounded to 1 and 2 lines and rendered 28px and 56px - the "bitmap
     * subtitles change size scene by scene" report. It also measured the live
     * VIDEO height, so an adaptive rendition switch resized identical subtitles.
     * Neither number is an input any more: [viewHeightPx] is the subtitle
     * surface's height - the painter's parent, which no rendition switch moves.
     *
     * SHRINK-ONLY and floored at [BITMAP_SCALE_MIN]: upscaling an authored image
     * only blurs it. 0 or negative inputs (an unmeasured view, a density the view
     * has not reported) answer 1.0 - the authored size - rather than a guess.
     * Pure arithmetic on primitives, so a JVM test can pin the numbers without a
     * player, a surface or an Android build.
     */
    fun bitmapScaleForSize(
        sizeIndex: Int,
        viewHeightPx: Int,
        scaledDensity: Float
    ): Float {
        if (viewHeightPx <= 0 || scaledDensity <= 0f) return 1f
        val targetLinePx = exoTextSp(sizeIndex) * scaledDensity
        return (targetLinePx / viewHeightPx / BITMAP_LINE_FRACTION)
            .coerceIn(BITMAP_SCALE_MIN, 1f)
    }

    /**
     * Styled bitmap height: the untouched clean default leaves authored bitmap
     * pixels alone; only an explicit viewer size applies the shrink-only rule.
     */
    fun bitmapScaleForStyle(
        sizeIndex: Int,
        viewHeightPx: Int,
        scaledDensity: Float,
        sizeIsDefault: Boolean
    ): Float = if (sizeIsDefault) {
        1f
    } else {
        bitmapScaleForSize(sizeIndex, viewHeightPx, scaledDensity)
    }

    /**
     * The text-cue steps of the MAIN player, in sp - `renderText`'s own list.
     *
     * One list, two engines: the MPV engine's regular subtitles are sized from
     * these same three numbers (see [mpvFontSize]) instead of carrying a second
     * set of its own, because one shared setting cannot mean 18sp on one engine
     * and something else on the other.
     */
    private val EXO_TEXT_SP = floatArrayOf(11f, 14f, 18f, 22f)

    /** The Exo size step for a size index, in sp. Out of range reads as neutral. */
    fun exoTextSp(sizeIndex: Int): Float =
        EXO_TEXT_SP.getOrElse(sizeIndex) { EXO_TEXT_SP[SIZE_NEUTRAL] }

    /**
     * The height mpv's `sub-font-size` is read against: mpv's own reference is
     * a WINDOW height of 720 (mpv's manual: the unit is "the size in scaled
     * pixels at a window height of 720", and `--sub-scale-by-window` /
     * `--sub-scale-with-window` both default to yes), so the same number on a
     * 1080-tall window renders 1.5x what it does on a 720-tall one.
     *
     * A model constant, not a measurement: if a field check shows the two
     * engines differ by one factor at every height, this is the one number to
     * move - never a per-resolution table.
     */
    const val MPV_REFERENCE_HEIGHT_PX = 720f

    /**
     * mpv's `sub-font-size` for a size index and the height of the WINDOW mpv
     * is drawing into - the surface, not the file.
     *
     * [scaledDensity] is the sp-to-pixel factor `COMPLEX_UNIT_SP` resolves
     * through (user font scale included), which is what [exoTextSp] is in; those
     * pixels are then re-expressed against mpv's 720-reference window, which is
     * the scale mpv draws in. So the same setting is the same rendered height
     * on both engines - Exo's 11 / 14 / 18sp, at whatever density the screen
     * reports - on every title, whatever its resolution.
     *
     * [windowHeightPx] is the SURFACE height, and it is the one number this
     * must use. Sizing against the VIDEO's height (`video-params/h`, which this
     * did) is wrong by exactly the two heights' ratio, because mpv scales its
     * cues with the window: a 2160p title on a 1080-tall surface came out HALF
     * size, and a 720p one on the same surface half again too large. That is
     * the "subtitles are tiny in mpv" report, and DV/HDR remuxes - usually
     * 2160p - were the titles it showed on.
     *
     * 0 means the surface has not been measured yet (or there is none); that is
     * answered with [mpvFallbackFontSize] rather than a guess.
     */
    fun mpvFontSize(sizeIndex: Int, scaledDensity: Float, windowHeightPx: Int): Double {
        if (windowHeightPx <= 0) return mpvFallbackFontSize(sizeIndex)
        val targetPx = exoTextSp(sizeIndex) * scaledDensity
        return (targetPx * MPV_REFERENCE_HEIGHT_PX / windowHeightPx).toDouble()
    }

    /**
     * The clean default caption size in pixels for a surface [viewHeightPx]
     * high: [DEFAULT_TEXT_SIZE_FRACTION] of the frame, so the default look is
     * the same relative height on phone, 1080p and 4K. Out-of-range heights
     * answer 0 so callers can fall back to their measured display height.
     */
    fun defaultTextSizePx(viewHeightPx: Int): Float =
        if (viewHeightPx > 0) viewHeightPx * DEFAULT_TEXT_SIZE_FRACTION else 0f

    /** The clean default caption size in sp for Exo's TextView. */
    fun defaultTextSizeSp(viewHeightPx: Int, scaledDensity: Float): Float {
        if (viewHeightPx <= 0 || scaledDensity <= 0f) return exoTextSp(DEFAULT_SIZE)
        return defaultTextSizePx(viewHeightPx) / scaledDensity
    }

    /**
     * The clean default caption size for mpv. mpv's sub-font-size is sized at
     * its 720-reference window and scales with the window, so the same frame
     * fraction is the same option number on every surface height.
     */
    fun mpvDefaultFontSize(): Double =
        (MPV_REFERENCE_HEIGHT_PX * DEFAULT_TEXT_SIZE_FRACTION).toDouble()

    /**
     * mpv's fixed steps for a size index, used only while the video's height is
     * unknown: mpv's own 55 default +/-20%, which is what this engine applied
     * unconditionally before the size was computed.
     */
    fun mpvFallbackFontSize(sizeIndex: Int): Double = when (sizeIndex) {
        SIZE_SMALL -> 44.0
        SIZE_LARGE -> 66.0
        SIZE_XL -> 81.0
        else -> 55.0
    }

    /**
     * MPV's `sub-pos` for a position index, derived from the Exo lift bands so
     * Mid/High no longer sit far higher on MPV. 100 is mpv's bottom anchor and
     * each Exo step is [POSITION_STEP_DP] against [REFERENCE_HEIGHT_DP].
     */
    fun mpvSubPosForPosition(positionIndex: Int): Double {
        val lift = -liftDpForPosition(positionIndex)
        return (100f - (lift / REFERENCE_HEIGHT_DP) * 100f)
            .coerceIn(0f, 100f)
            .toDouble()
    }

    /**
     * MPV `sub-scale` for bitmap subtitles: the SAME shrink-only rule as Exo's
     * [bitmapScaleForSize], so one size setting cannot mean two heights. The
     * one-argument form is only the unmeasured fallback.
     */
    fun mpvBitmapScaleForSize(sizeIndex: Int): Double = scaleForSize(sizeIndex).toDouble()

    fun mpvBitmapScaleForSize(
        sizeIndex: Int,
        windowHeightPx: Int,
        scaledDensity: Float,
        sizeIsDefault: Boolean = false
    ): Double = bitmapScaleForStyle(
        sizeIndex = sizeIndex,
        viewHeightPx = windowHeightPx,
        scaledDensity = scaledDensity,
        sizeIsDefault = sizeIsDefault
    ).toDouble()

    /** Text colour with [opacityPercent] applied (0..100), preserving RGB. */
    fun applyOpacity(color: Int, opacityPercent: Int): Int {
        val alpha = ((opacityPercent.coerceIn(0, 100) / 100f) * 255f).toInt()
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }

    /** Hex ARGB string for mpv options, with opacity applied. */
    fun argbHex(color: Int, opacityPercent: Int): String =
        String.format("#%08X", applyOpacity(color, opacityPercent))

    /** The lift for a position index, in dp (negative is up). */
    fun liftDpForPosition(positionIndex: Int): Float = when (positionIndex) {
        POSITION_HIGH -> -POSITION_STEP_DP * 2f
        POSITION_MID -> -POSITION_STEP_DP
        else -> 0f
    }

    /**
     * The lift in pixels for a view of [viewHeightPx], scaled so the same
     * setting reads the same on a 720p and a 4K surface instead of a fixed
     * pixel nudge that disappears on a big screen.
     */
    fun liftPxForPosition(positionIndex: Int, viewHeightPx: Int): Float {
        val height = viewHeightPx.takeIf { it > 0 }?.toFloat() ?: 0f
        return (liftDpForPosition(positionIndex) / REFERENCE_HEIGHT_DP) * height
    }

    /** The height [liftPxForPosition] is expressed against. */
    private const val REFERENCE_HEIGHT_DP = 360f
}
