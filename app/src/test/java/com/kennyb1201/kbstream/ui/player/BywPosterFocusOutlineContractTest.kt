package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The poster's focus ring on the finished-title credits panel (spec 2026-11-30).
 *
 * Kenny's report: "on byw can we have the poster have a focus outline for the
 * whatever poster is focused on play or details". The panel's pills-only focus
 * rule is deliberate and stays (a focusable card swallowed the D-pad - see the
 * class KDoc); what was missing is the visual echo of pill focus on the poster
 * beside it.
 *
 * There is no device in CI, so the wiring is pinned by source contract, exactly
 * as the panel's focus graph is in [BywPanelFitAndFocusContractTest]. What these
 * pins defend:
 *
 *  - the ring is the pills' OWN focus language (accent, 2dp, poster radius),
 *    not a second style invented beside them;
 *  - it is per CARD ("either pill focused"), so Play -> Details inside one card
 *    does not flicker;
 *  - it is paint (a frame foreground) and never a size, margin or scale change,
 *    so it cannot re-open the panel-growth field class;
 *  - nothing new takes focus, and the thumbs stay outside the rule.
 */
class BywPosterFocusOutlineContractTest {

    private val src: String by lazy { source(BYW) }

    @Test
    fun `the ring is the pills' own focus language, not a second style`() {
        val outline = src.substringAfter("internal fun bywPosterFocusOutline(")
            .substringBefore("internal class BecauseYouWatchedUi(")

        assertTrue(
            "the accent is the pills' focused stroke's: one focus colour in the panel",
            outline.contains("themeAccentColor(context)")
        )
        assertTrue(
            "and the weight is the pills' 2dp stroke (see pillChipBackground)",
            src.contains("internal const val BYW_POSTER_OUTLINE_DP = 2") &&
                outline.contains("setStroke(") &&
                outline.contains("BYW_POSTER_OUTLINE_DP")
        )
        assertTrue(
            "it follows the poster's saved corner radius, so the ring sits on the " +
                "artwork's edge rather than on an invented shape",
            outline.contains("cornerRadius = posterEdgeRadiusPx(context)")
        )
        assertTrue(
            "and its stroke is CENTRED on the artwork's edge, not inset inside it: " +
                "the first cut copied the season chip's half-stroke inset, and the " +
                "field read the result as the ring not being on the poster at all " +
                "- \"it floats around the poster, it's smaller than the actual " +
                "poster\" (2026-12-03) - because a ring drawn a stroke inside the " +
                "edge is a line the artwork appears to extend past on every side",
            !outline.contains("InsetDrawable") &&
                outline.contains("return GradientDrawable().apply") &&
                outline.contains("(BYW_POSTER_OUTLINE_DP * density)")
        )
    }

    @Test
    fun `the artwork clips itself, so the ring's outer half can paint`() {
        val frame = buildBody().substringAfter("val posterFrame = FrameLayout(host).apply {")
            .substringBefore("val poster = ImageView(host).apply {")
        val artwork = buildBody().substringAfter("val poster = ImageView(host).apply {")
            .substringBefore("posterFrame.addView(poster)")

        assertTrue(
            "the poster's frame no longer clips to the poster edge: a clipped " +
                "frame cuts away the half of the centred stroke that lies outside " +
                "the artwork",
            !frame.contains("clipToOutline") && !frame.contains("clipToPosterEdge")
        )
        assertTrue(
            "the ARTWORK carries the rounded clip instead, at the saved edge",
            artwork.contains("clipToPosterEdge(this)")
        )
        assertTrue(
            "and the frame behind the ring is cut to the same rounded edge, so the " +
                "corners the ring crosses show the panel's surface and not a square plate",
            frame.contains("posterEdgeBackground(host, surfaceColor())")
        )
        val polish = src.substringAfter("private fun polish()")
            .substringBefore("private companion object")
        assertTrue(
            "the post-layout polish pass clips the artwork inside the frame, never " +
                "the frame itself",
            polish.contains("(refs.posterFrame as? ViewGroup)?.getChildAt(0)") &&
                !polish.contains("clipToPosterEdge(refs.posterFrame)")
        )
    }

    @Test
    fun `both pills paint it, and neither drops the strip call`() {
        val build = buildBody()

        listOf("play", "details").forEach { pill ->
            val listener = build.substringAfter("$pill.setOnFocusChangeListener")
                .substringBefore("}")
            assertTrue(
                "$pill keeps its pill styling",
                listener.contains("applyPill(v as TextView,")
            )
            assertTrue(
                "$pill keeps driving the featured strip",
                listener.contains("if (hasFocus) feature(pick)")
            )
            assertTrue(
                "$pill paints the poster ring too",
                listener.contains("paintPosterOutline()")
            )
            assertTrue(
                "and the strip call still comes first: the outline is an addition, " +
                    "not a replacement",
                listener.indexOf("feature(pick)") < listener.indexOf("paintPosterOutline()")
            )
        }
    }

    @Test
    fun `the outline is per card, so Play to Details cannot flicker it`() {
        val paint = src.substringAfter("fun paintPosterOutline()")
            .substringBefore("play.setOnFocusChangeListener")

        assertTrue(
            "either pill of this card focused keeps the ring up - not per pill",
            paint.contains(
                "if (play.isFocused || details.isFocused) posterOutline else null"
            )
        )
    }

    @Test
    fun `the outline is paint, not layout`() {
        assertTrue(
            "the ring is a FOREGROUND on the poster's own frame: inside its bounds, " +
                "and not the background the theme pass re-tints",
            src.contains("posterFrame.foreground =")
        )
        val paint = src.substringAfter("fun paintPosterOutline()")
            .substringBefore("play.setOnFocusChangeListener")
        listOf("layoutParams", "scaleX", "scaleY", "margin", "setPadding").forEach { shift ->
            assertFalse(
                "an outline that moved geometry ($shift) would re-open the panel-" +
                    "growth field class the fit pass exists to close",
                paint.contains(shift)
            )
        }
        assertTrue(
            "and it is cleared on focus loss, not merely repainted",
            paint.contains("else null")
        )
    }

    @Test
    fun `an accent change re-tints a ring that is already up`() {
        val theme = src.substringAfter("fun applyTheme()")
            .substringBefore("/** Renders the pick cards")

        assertTrue(
            "the ring is built from the accent at focus time, so a theme change " +
                "while it is up must rebuild it with the pills",
            theme.contains("frame.foreground = bywPosterFocusOutline(host)") &&
                theme.contains("if (frame.foreground != null)")
        )
    }

    @Test
    fun `nothing new takes focus, and the poster is still not a button`() {
        val posterBuild = src.substringAfter("val poster = ImageView(host).apply {")
            .substringBefore("card.addView(posterFrame)")

        assertFalse(
            "the poster must not become a focusable stop - the pills-only rule " +
                "exists for the field reason this panel's KDoc records",
            posterBuild.contains("isFocusable")
        )
        assertFalse(
            "and it must not become a button either",
            posterBuild.contains("setOnClickListener")
        )
        assertTrue(
            "the only click handlers on a card are still the two pills",
            buildBody().contains("play.setOnClickListener { playPick(pick) }") &&
                buildBody().contains("details.setOnClickListener { onDetails(pick, imdbFor(pick)) }")
        )
    }

    @Test
    fun `the thumbs do not outline anything`() {
        val thumbs = src.substringAfter("private fun paintThumbs(")
            .substringBefore("private fun ")

        assertFalse(
            "a thumb is not a pick and does not drive the strip: focusing one must " +
                "leave every poster un-outlined (the pill's loss clears it)",
            thumbs.contains("foreground")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    /** The `build` function's body: the only place cards, pills and listeners exist. */
    private fun buildBody(): String =
        src.substringAfter("fun build(picks: List<BywPick>)")
            .substringBefore("private fun applyCardWidth(")

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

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
        throw AssertionError("src/main/java not found above ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val BYW = "com/kennyb1201/kbstream/ui/player/BecauseYouWatched.kt"
    }
}
