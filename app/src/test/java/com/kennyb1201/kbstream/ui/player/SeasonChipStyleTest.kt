package com.kennyb1201.kbstream.ui.player

import android.app.Application
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.theme.themeAccentColor
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The season chip's ring, built for real (spec 2026-11-15).
 *
 * Field report: the focused chip's FILL and its text render, and the episode
 * rows highlight, but the 2dp outline never draws on any chip - so a focused
 * unselected chip is indistinguishable from its neighbours on AMOLED, where the
 * raised and surface fills are both near-black.
 *
 * F1 was written to settle two suspects. The first is settled here, and it is
 * settled NO: the theme walk's copy of a shape does keep the stroke. AOSP's
 * `GradientDrawable.GradientState` copies `mStrokeWidth` and `mStrokeColors` in
 * its copy constructor, so `constantState.newDrawable()` - which is all
 * `themedShape` uses before it rewrites the fill - reproduces a 2dp stroke
 * exactly. The test below pins that, so a future change to that copy path cannot
 * silently become the reason a ring disappears.
 *
 * The ring is therefore not lost in the copy, and it has been moved out of the
 * background anyway: `SeasonChipStyle.ring` is the chip's FOREGROUND, which the
 * walk never touches. The chip's fill and accent are resolved here rather than
 * left to the walk, because the walk now skips the chip entirely - the first
 * test proves a themed copy is faithful, and it is still the wrong shape for
 * state that the adapter owns.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = SeasonChipStyleTest.NoopApplication::class)
class SeasonChipStyleTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    /** Kenny's theme: AMOLED on, an accent that is not the default brass. */
    private fun moveTheme() {
        AppPreferences.setAmoledBlack(context, true)
        AppPreferences.setAccentIndex(context, 1)
    }

    // ── F1(a): the copy keeps the stroke ──────────────────────────────────

    @Test
    fun `the themed copy of a focused chip keeps its ring`() {
        moveTheme()
        // The chip's shape as 317 built it - the XML tones, and the ring as a
        // background stroke - because that is the drawable the walk copied. The
        // chip no longer writes its ring there, and a themed fill would make the
        // copy an identity, so the old shape is what this asserts on.
        val density = context.resources.displayMetrics.density
        val original = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 10 * density
            setColor(ContextCompat.getColor(context, R.color.kb_surface_raised))
            setStroke((2 * density).toInt(), ContextCompat.getColor(context, R.color.kb_accent))
        }
        val before = stroke(original)

        val copy = requireNotNull(themedChromeBackground(context, original)) as GradientDrawable

        assertNotSame("the walk replaces the drawable with a copy", original, copy)
        assertEquals("the copy keeps the ring's width", before.first, stroke(copy).first)
        assertEquals("and its colour", before.second, stroke(copy).second)
        assertTrue("a stroke is what the chip is drawn with", before.first > 0)
    }

    // ── F2: the ring the chip actually wears ──────────────────────────────

    @Test
    fun `the focused ring is a 3dp accent outline on an unselected chip`() {
        moveTheme()
        val outline = SeasonChipStyle.ringOutline(context, selected = false)
        val density = context.resources.displayMetrics.density

        val (width, color) = stroke(outline)
        assertEquals((3 * density).toInt().coerceAtLeast(1), width)
        assertEquals(
            "the accent, so it reads on the focused plate",
            themeAccentColor(context),
            color
        )
        assertTrue("the ring draws the outline only, over the fill", transparentFill(outline))
    }

    @Test
    fun `the whole ring is drawn inside the chip`() {
        // Spec 2026-11-30, F3.1. A GradientDrawable draws its stroke CENTRED on
        // the shape, so a 3dp ring on the chip's own bounds put half of itself
        // outside them - and every parent clips - leaving ~1.5dp at the panel's
        // edge. The foreground is inset by half the stroke now, so all 3dp is
        // inside the chip's measured rect at the strip's edge and mid-strip.
        val density = context.resources.displayMetrics.density
        val expectedInset = (3 * density / 2f).roundToInt().coerceAtLeast(1)

        assertEquals(
            "the inset is half the 3dp stroke",
            expectedInset,
            SeasonChipStyle.ringInsetPx(context)
        )
        val ring = SeasonChipStyle.ring(context, selected = false)
        assertTrue(
            "and the drawable the chip wears is that inset wrapper, not the bare stroke",
            ring is android.graphics.drawable.InsetDrawable
        )
        // InsetDrawable exposes no public inset getters, so assert the geometry
        // it actually lays out: the outline it wraps is drawn at the inset rect.
        val section = ring as android.graphics.drawable.InsetDrawable
        val size = 100
        section.setBounds(0, 0, size, size)
        val outline = requireNotNull(section.drawable) { "the wrapper lost its outline" }
        assertEquals(expectedInset, outline.bounds.left)
        assertEquals(expectedInset, outline.bounds.top)
        assertEquals(size - expectedInset, outline.bounds.right)
        assertEquals(size - expectedInset, outline.bounds.bottom)
    }

    @Test
    fun `the focused plate is not the panel's own background`() {
        // Spec 2026-11-30, F3.3. The focused-unselected fill used to be
        // kb_surface_raised - pixel-identical to panel_bg, so the chip dissolved
        // into the panel and the ring was the only thing left to see.
        val focused = SeasonChipStyle.fillFor(context, selected = false, focused = true)
        val panel = ContextCompat.getColor(context, R.color.kb_surface_raised)
        val plain = SeasonChipStyle.fillFor(context, selected = false, focused = false)

        assertTrue(
            "the focused plate reads against the panel it sits on",
            SeasonChipContrast.contrastRatio(focused, panel) >= 1.5
        )
        assertTrue(
            "and it is not the plain chip's fill either",
            focused != plain
        )
        val ring = stroke(SeasonChipStyle.ringOutline(context, selected = false)).second
        assertTrue(
            "while the ring re-derived from that plate still clears 3:1",
            SeasonChipContrast.contrastRatio(focused, ring) >=
                SeasonChipContrast.MIN_RING_CONTRAST
        )
    }

    @Test
    fun `the target chip grows and goes bold, and gives both back when focus leaves`() {
        // Spec 2026-11-17, F2: a 2dp ring was read as no ring three times in the
        // field, so the focused chip carries three marks at once. The ring is
        // pinned above; these are the other two, set by the same call that draws
        // it, so a bind cannot deliver one without the others.
        val chip = TextView(context)
        chip.id = R.id.picker_season_chip

        SeasonChipStyle.apply(chip, selected = false, focused = true)
        assertEquals("the target grows", SeasonChipStyle.FOCUS_SCALE, chip.scaleX, 0.001f)
        assertEquals("in both axes", SeasonChipStyle.FOCUS_SCALE, chip.scaleY, 0.001f)
        assertEquals(
            "on the bold cut",
            R.font.inter_bold,
            SeasonChipStyle.labelFontRes(focused = true)
        )
        assertNotNull("and the cut is actually applied to the label", chip.typeface)

        SeasonChipStyle.apply(chip, selected = false, focused = false)
        assertEquals("a plain chip is its measured size", 1f, chip.scaleX, 0.001f)
        assertEquals("in both axes", 1f, chip.scaleY, 0.001f)
        assertEquals(
            "and reads in the chip's own medium cut again - a re-bound chip keeps " +
                "neither of the target's marks",
            R.font.inter_medium,
            SeasonChipStyle.labelFontRes(focused = false)
        )
    }

    @Test
    fun `the selected chip's ring contrasts with the accent it sits on`() {
        // Second attempt (spec 2026-11-15): the ring used to be kb_text_hi here,
        // which is 2.0:1 on the field's Emerald - drawn, and invisible. The ring
        // is chosen from the fill now, and on an accent fill that is the void.
        moveTheme()
        val color = stroke(SeasonChipStyle.ringOutline(context, selected = true)).second

        assertEquals(
            "the dark ring on the accent-filled chip",
            ContextCompat.getColor(context, R.color.kb_void),
            color
        )
        val fill = SeasonChipStyle.fillFor(context, selected = true, focused = true)
        assertTrue(
            "and it reads against that fill",
            SeasonChipContrast.contrastRatio(fill, color) >=
                SeasonChipContrast.MIN_RING_CONTRAST
        )
        assertTrue(
            "while the near-white the old rule drew does not",
            SeasonChipContrast.contrastRatio(
                fill,
                ContextCompat.getColor(context, R.color.kb_text_hi)
            ) < SeasonChipContrast.MIN_RING_CONTRAST
        )
    }

    @Test
    fun `the chip turns the platform's own focus highlight off`() {
        // The proven cause of "white pill, no ring": View.draw() paints the
        // default focus highlight AFTER the foreground, so it covered both.
        val view = android.view.LayoutInflater.from(context)
            .inflate(R.layout.picker_season_chip, null)
        val chip = view.findViewById<TextView>(R.id.picker_season_chip)
        // The getter is getDefaultFocusHighlightEnabled() (API 26) - not an
        // `is…` form, which is what failed the 326 and 327 builds.
        assertTrue(
            "the layout switched the framework highlight off",
            !chip.defaultFocusHighlightEnabled
        )
    }

    // ── The walk cannot take it away ──────────────────────────────────────

    @Test
    fun `the theme walk leaves the chip's own background alone`() {
        moveTheme()
        val chip = TextView(context)
        chip.id = R.id.picker_season_chip
        SeasonChipStyle.apply(chip, selected = false, focused = true)
        val ringed = chip.background
        assertNotNull(ringed)

        retintPlayerChromeView(chip, context)

        assertSame("the chip's state is the adapter's, not the walk's", ringed, chip.background)
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    /**
     * The stroke a shape was built with: width in pixels and colour.
     *
     * There is no public getter for either, so it is read off the shape's own
     * ConstantState - the same state the walk's copy is made from.
     */
    private fun stroke(shape: GradientDrawable): Pair<Int, Int> {
        val state = requireNotNull(shape.constantState) { "a GradientDrawable always has a state" }
        val width = state.javaClass.field(state, "mStrokeWidth") as Int
        val colors = state.javaClass.field(state, "mStrokeColors") ?: state.javaClass.field(state, "mStrokeColorStateList")
        val color = when (colors) {
            is ColorStateList -> colors.defaultColor
            else -> colors?.javaClass?.getMethod("getDefaultColor")?.invoke(colors) as Int
        }
        return width to color
    }

    private fun transparentFill(shape: GradientDrawable): Boolean =
        (shape.color?.defaultColor ?: 0) == 0

    private fun Class<*>.field(instance: Any, name: String): Any? {
        var type: Class<*>? = this
        while (type != null) {
            type.declaredFields.firstOrNull { it.name == name }?.let { field ->
                field.isAccessible = true
                return field.get(instance)
            }
            type = type.superclass
        }
        throw AssertionError("GradientDrawable state has no $name")
    }
}
