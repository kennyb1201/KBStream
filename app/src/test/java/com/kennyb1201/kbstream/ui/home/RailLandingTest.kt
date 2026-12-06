package com.kennyb1201.kbstream.ui.home

import androidx.compose.foundation.lazy.LazyListItemInfo
import com.kennyb1201.kbstream.ui.components.RailCardLandingSpec
import com.kennyb1201.kbstream.ui.components.railCardLandingDistance
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home's rail landing, and the next rail's title it has to keep on screen.
 *
 * Two failures live here. An unfloored landing scrolled a poster rail's OWN
 * title under the hero; flooring it at "a whole title's worth" then bought the
 * focused heading back at the cost of the next rail's heading, which became a
 * row of white dots at the bottom of the panel.
 *
 * A third, the same mistake one level down, is pinned here too: the spec was
 * handed the focused CARD and the landing was computed from the card's bounds,
 * so a rail's own top landed wherever its card's inset put it. Every rail on
 * Home insets its card by ~39-42dp and the old preferred landing was the 40dp
 * inset, so nothing showed until the Upcoming rail, whose card is inset ~52dp
 * and whose title came out with its top third above the viewport. The RAIL is
 * what a landing is about - its title is at its top, and its height is what the
 * band below it is charged against - so the request is mapped back to its item
 * first (see [railItemContaining]).
 *
 * A fourth is the segmented sliver reported across the hero's bottom edge under
 * a short landscape rail: the rail above ends exactly one section gap above the
 * focused rail's top, so any landing deeper than that gap leaves a strip of its
 * artwork inside the viewport. The landing is now capped at the gap, which is
 * what the code comment always claimed; the 40dp "KB parity" preferred landing
 * is gone because it is what admitted the strip.
 *
 * The device these numbers are tight on is a 1080p TV at xhdpi: 540dp of
 * screen, the hero capped at 48% of it, and ~281dp of rails viewport left
 * below. The inputs below (panel, poster rail, landscape rail, title line) are
 * that case, stated here rather than read from the screen because they are what
 * the packing has to hold for. What the tests pin is the RELATIONSHIP: the
 * floor and the section gap are spent out of a budget that is barely wider than
 * a poster rail plus one line of text, so raising either one takes the next
 * title off the bottom of the panel and these tests say so.
 */
class RailLandingTest {

    /** A 1080p TV: 540dp tall, hero = 48% of it, rest is the rails viewport. */
    private val panel = 540f - (540f * 0.48f)

    /** A poster rail: ~25dp title, and a 180dp poster plus the glow its card box reserves. */
    private val posterRail = 234f

    /** A rail of landscape (16:9) cards, which is short enough for the roomier landing. */
    private val landscapeRail = 172f

    /** One line of a section title at the default type scale. */
    private val titleLine = 25f

    /**
     * A built-in rail (Continue Watching / Upcoming): the title, then a row of
     * its own with 10dp of top and 12dp of bottom padding around a card box that
     * reserves 24dp of focus headroom - 30 + 10 + 170 + 12.
     */
    private val builtinRail = 222f

    /** The focused card of a built-in rail, and how far into its rail it starts. */
    private val builtinCard = 146f
    private val builtinCardInset = 52f

    private val floor get() = RailLanding.HeaderFloor.value
    private val gap get() = RailLanding.SectionGap.value

    private fun band(titleLinePx: Float) = railRevealBandPx(
        sectionGapPx = gap,
        titleHeightPx = titleLinePx,
        fallbackTitlePx = RailLanding.FallbackTitleHeight.value,
        sliverPx = RailLanding.NextTitleSliver.value
    )

    private fun landing(railHeight: Float, titleLinePx: Float = titleLine) = railLandingTarget(
        floorPx = floor,
        revealTargetPx = panel - railHeight - band(titleLinePx),
        aboveClearancePx = gap
    )

    @Test
    fun `a rail of landscape cards lands at the section gap`() {
        // It used to land on the 40dp "KB parity" inset, which left the bottom
        // 28dp of the rail above inside the viewport - the segmented sliver.
        assertEquals(gap, landing(landscapeRail), 0.01f)
    }

    @Test
    fun `a poster rail lands on the floor, and the next title still fits below it`() {
        val landed = landing(posterRail)

        assertEquals(floor, landed, 0.01f)

        // The whole point of this module: the rail lands, and the next section's
        // title line is still on screen underneath it. Raise the floor or the
        // section gap far enough and this is what fails — which is the bug the
        // previous floor caused.
        val nextTitleBottom = landed + posterRail + gap + titleLine
        assertTrue(
            "next rail title bottom ($nextTitleBottom) must stay inside the $panel dp panel",
            nextTitleBottom <= panel
        )
    }

    @Test
    fun `the floor is clearance from the hero, not a reserved title line`() {
        // Flooring at a whole title is what ate the space below the rail: the
        // title is drawn inside the rail, so the floor only has to hold the rail
        // clear of the hero. If this ever stops being true, the packing above is
        // being paid for out of the focused rail's own heading.
        assertTrue("floor $floor should be a small clearance", floor < titleLine / 2f)
    }

    @Test
    fun `a rail too tall for its band is never pushed above the hero`() {
        // A poster rail's band does not fit; the pull-up stops at the floor
        // rather than landing above the viewport, which is what used to scroll
        // the focused rail's own title out of sight.
        assertTrue(landing(posterRail) > 0f)
        assertEquals(
            floor,
            railLandingTarget(floorPx = floor, revealTargetPx = -120f, aboveClearancePx = gap),
            0.01f
        )
    }

    @Test
    fun `landing is never asked for below the above-rail clearance`() {
        // A very short rail (a row of small tiles) would have a huge reveal
        // target; it still lands at the gap rather than adrift in the panel.
        assertEquals(
            gap,
            railLandingTarget(floorPx = floor, revealTargetPx = 1_000f, aboveClearancePx = gap),
            0.01f
        )
    }

    @Test
    fun `the rail above ends fully above the viewport, for every rail shape`() {
        // The invariant this file exists for, and the one the old preferred
        // inset broke: landing at or above the gap means the rail above (which
        // ends exactly one gap above the focused rail) has a bottom edge at or
        // above 0. Both the measured and the fallback title band are covered,
        // because the band changes the landing for tall rails.
        listOf(
            "very short" to 100f,
            "landscape" to landscapeRail,
            "built-in" to builtinRail,
            "poster" to posterRail,
            "oversize" to 300f
        ).forEach { (what, height) ->
            listOf(titleLine, RailLanding.FallbackTitleHeight.value).forEach { line ->
                val landed = landing(height, line)
                val aboveBottom = landed - gap
                assertTrue(
                    "the $what rail (${height}dp, ${line}dp title) lands at $landed dp, " +
                        "so the rail above ends at $aboveBottom dp - artwork inside the viewport",
                    aboveBottom <= 0f
                )
            }
        }
    }

    @Test
    fun `the built-in rail moves 1_8dp and no more`() {
        // 13.8dp was its old landing (the reveal target doing the work); the cap
        // takes it to 12dp. Pinned exactly, so a restored inset is caught here
        // before it reaches a television.
        assertEquals(gap, landing(builtinRail), 0.01f)
    }

    @Test
    fun `the band uses the measured title line once a rail has reported one`() {
        // 12 gap + the real 25dp line + 8 sliver -- NOT the 32dp stand-in: on a
        // panel this tight an over-estimate is charged to the next rail's title.
        assertEquals(gap + titleLine + RailLanding.NextTitleSliver.value, band(titleLine), 0.01f)
    }

    @Test
    fun `the band stands in a line of its own before any rail has drawn`() {
        assertEquals(
            gap + RailLanding.FallbackTitleHeight.value + RailLanding.NextTitleSliver.value,
            band(0f),
            0.01f
        )
    }

    @Test
    fun `a raised font scale reserves a taller line`() {
        val bigLine = 40f
        assertEquals(gap + bigLine + RailLanding.NextTitleSliver.value, band(bigLine), 0.01f)
        assertTrue(band(bigLine) > band(titleLine))
    }

    @Test
    fun `the Upcoming rail lands by its own top, so its title is never clipped`() {
        // The reported bug. Its card is inset furthest of any rail (title 30dp,
        // the row's 10dp top padding, 12dp of box centering), and a landing
        // built from the CARD folds that inset into the landing - which leaves
        // the rail's own top above the viewport, eating the top of its title.
        val cardAligned = railLandingTarget(
            floorPx = floor,
            revealTargetPx = panel - builtinCard - band(titleLine),
            aboveClearancePx = gap
        )
        assertTrue(
            "the card-aligned landing ($cardAligned) is the bug: it puts this " +
                "rail's top at ${cardAligned - builtinCardInset}dp, above the viewport",
            cardAligned - builtinCardInset < 0f
        )

        // From the RAIL, the same screen lands it on screen with the title in
        // full - and still leaves the next rail its line.
        val landed = landing(builtinRail)
        assertTrue("the Upcoming title must clear the viewport top, got $landed dp", landed > 0f)
        assertTrue(
            "the next title must still fit below it",
            landed + builtinRail + gap + titleLine <= panel
        )
    }

    @Test
    fun `a focused card's leading edge maps back to its own rail`() {
        // The rail column as laid out: the hero spacer, the rails 12dp apart.
        val spacer = fakeItem(index = 0, offset = 0, size = 2)
        val upcoming = fakeItem(index = 1, offset = 14, size = builtinRail.toInt())
        val below = fakeItem(
            index = 2,
            offset = (14 + builtinRail + gap).toInt(),
            size = posterRail.toInt()
        )
        val items = listOf(spacer, upcoming, below)

        // A card 52dp into its rail belongs to THAT rail, and so does a card in
        // the last one - the mapping is what keeps the landing off the card.
        assertEquals(
            upcoming,
            railItemContaining(upcoming.offset.toFloat() + builtinCardInset, items)
        )
        assertEquals(below, railItemContaining(below.offset.toFloat() + 39f, items))

        // The gap between two rails belongs to neither, so the caller keeps the
        // child's own bounds rather than inventing a rail.
        assertNull(railItemContaining((upcoming.offset + upcoming.size + 4).toFloat(), items))
    }

    @Test
    fun `Home's spec maps each bring-into-view request back to its rail`() {
        // Pinned on the source because this is a wiring decision that compiles
        // cleanly either way - and it was wrong for as long as it was wrong.
        val home = read(HOME_SOURCE)
        val mapping = home.indexOf("railItemContaining(")
        val landing = home.indexOf("railLandingTarget(")
        assertTrue(
            "the rail spec must map the focused card back to its LazyColumn item " +
                "BEFORE computing the landing: a landing built from the card puts " +
                "a rail's title wherever that rail's card inset puts it",
            mapping in 1 until landing
        )
        assertTrue(
            "the mapping needs the rail column's own layout",
            home.contains("visibleItems = railListState.layoutInfo.visibleItemsInfo")
        )
        assertTrue(
            "the RAIL's height must replace the focused card's in the landing",
            home.contains("val railSize = rail?.size?.toFloat() ?: abs(size)")
        )
    }

    @Test
    fun `the sliver of the next rail's cards is the first thing given up`() {
        // Only the title has to fit; the cards behind it are the reserve. On a
        // panel where the band does not fit, the landing is floored, so what
        // shows below the title is whatever is left over rather than nothing.
        val landed = landing(posterRail)
        val visibleCards = panel - (landed + posterRail + gap + titleLine)
        assertTrue(
            "the title line must come before the sliver, but $visibleCards dp should still show",
            visibleCards > 0f && visibleCards <= RailLanding.NextTitleSliver.value + 0.01f
        )
    }

    // ── The leading-edge pin (2026-12-06) ──

    /** A rail's row on the tight 1080p box: viewport, card and the row's inset. */
    private val rowViewport = 1_000f
    private val rowCard = 200f
    private val rowInset = 20f
    private val deadzone = 5f

    /** One press of the walk: the card plus the row's gap, which the offset carries. */
    private val rowStep = rowCard + 16f

    private fun pinLanding(offset: Float, size: Float = rowCard) = railCardLandingDistance(
        offsetPx = offset,
        sizePx = size,
        containerSizePx = rowViewport,
        insetPx = rowInset,
        deadzonePx = deadzone
    )

    @Test
    fun `a landed card asks for no scroll`() {
        // The row's resting position IS the landing, at both ends of its own
        // padding, so focus arriving on a landed card cannot nudge anything -
        // and a card that lands where it was asked to land asks for nothing on
        // the next pass, which is what keeps the row from oscillating.
        assertEquals(0f, pinLanding(offset = rowInset), 0.01f)
        assertEquals(0f, pinLanding(offset = rowInset + deadzone - 1f), 0.01f)
        assertEquals(0f, pinLanding(offset = rowInset - deadzone + 1f), 0.01f)
    }

    @Test
    fun `a press pins the next card to the row's leading edge`() {
        // The field report - "focus should stay on the leftmost tile while
        // scrolling". The card the press lands on comes to rest on the row's
        // own start padding, so the highlight does not move on screen and the
        // whole rest of the row stays visible to its right.
        val next = rowInset + rowStep
        val distance = pinLanding(next)
        assertEquals(rowStep, distance, 0.01f)
        assertEquals(
            "the card lands exactly where the row's first card rests",
            rowInset,
            next - distance,
            0.01f
        )
    }

    @Test
    fun `a walk moves the row exactly one card per press`() {
        // The cost of the pin, and what makes a walk uniform: every press asks
        // for one card plus the row's gap - no more (a jump) and no less (a
        // highlight leaving the leading edge). A card that is further away than
        // one press - a remembered focus restored several cards in, or a page of
        // cards - is caught up by its own distance in a single ask.
        var landed = rowInset
        repeat(4) {
            val next = landed + rowStep
            val distance = pinLanding(next)
            assertEquals(rowStep, distance, 0.01f)
            landed = next - distance
            assertEquals(rowInset, landed, 0.01f)
        }
        assertEquals(
            "a card restored ten steps along is caught up in one ask",
            10f * rowStep,
            pinLanding(rowInset + 10f * rowStep),
            0.01f
        )
    }

    @Test
    fun `the row's end is the one landing the pin cannot reach`() {
        // There is nothing to the right of the last card, so pinning it to the
        // leading edge would need row the list does not have: the ask names the
        // full distance and the list clamps it at its own end, where the card
        // rests. That is where the row ends anyway - the pin costs the last card
        // only the place it could never have had, and never asks the row to
        // scroll backwards.
        val last = rowViewport - rowInset - rowCard
        val distance = pinLanding(last)
        assertEquals(last - rowInset, distance, 0.01f)
        assertTrue("the row's end is only ever reached by scrolling forward", distance > 0f)
    }

    @Test
    fun `walking back pins the card just off the left the same way`() {
        // Backwards is the same rule with the other sign: the card one step to
        // the left comes to rest on the start padding too, so the highlight
        // stays put and the row slides the other way.
        val back = rowInset - rowStep
        assertEquals(-rowStep, pinLanding(back), 0.01f)
        assertEquals(rowInset, back - pinLanding(back), 0.01f)
    }

    @Test
    fun `a card a hair off the inset is not nudged`() {
        // Remeasurement moves a card by fractions; a request for it would make
        // the row re-scroll on every pass. Inside the deadzone is satisfied, on
        // either side of the landing line.
        assertEquals(0f, pinLanding(offset = rowInset + deadzone - 0.5f), 0.01f)
        assertEquals(0f, pinLanding(offset = rowInset - deadzone + 0.5f), 0.01f)
        assertEquals(
            "past the deadzone the ask is the shortfall itself, not the whole line",
            deadzone * 2f,
            pinLanding(offset = rowInset + deadzone * 2f),
            0.01f
        )
    }

    @Test
    fun `a card too wide for the row lands by its leading edge`() {
        // No landing keeps both edges, and the leading one is what the viewer
        // reads (the title, the ring, the card's own left edge) - the sports
        // hub's rule, one axis over. It is the same arithmetic as every other
        // card, which is the point: the pin never needs a branch for it.
        val wide = rowViewport - 10f
        assertEquals(480f, pinLanding(offset = 500f, size = wide), 0.01f)
        assertEquals(-420f, pinLanding(offset = -400f, size = wide), 0.01f)
    }

    @Test
    fun `Home's rail spec pins the focused card to the row's padding`() {
        // A wiring decision that compiles either way, so it is pinned on the
        // source: the row's spec must ask the rule above, with the row's own
        // content padding as its inset - and the lookahead it replaced must not
        // come back, because a lead would leave the card that much short of the
        // leading edge.
        val home = read(HOME_SOURCE)
        assertTrue(
            "Home's rail rows must land by [railCardLandingDistance]",
            home.contains("railCardLandingDistance(")
        )
        assertTrue(
            "the inset is the row's own content padding, at both ends",
            home.contains("insetPx = railInsetPx") &&
                home.contains("RailHorizontalStartPadding.toPx()")
        )
        assertTrue(
            "no lead: the pin is the landing, and the rest of the row is " +
                "already the lookahead (2026-12-06)",
            !home.contains("leadPx")
        )
    }

    @Test
    fun `the shared spec pins a rail to its inset with a quarter-inset deadzone`() {
        // The shape every screen installs around its row: Home, the actor page's
        // filmography and the title page's episode rail all ask this object, so
        // the rule they used to answer differently is now one answer. The
        // deadzone is a quarter of the inset (5 at an inset of 20), which is the
        // fraction Home's inline spec and the sports hub both use.
        val spec = RailCardLandingSpec(insetPx = 20f)
        assertEquals(0f, spec.calculateScrollDistance(16f, 200f, 1000f), 0.01f)
        assertEquals(
            "one press pins the next card, whatever the card's own size",
            216f,
            spec.calculateScrollDistance(236f, 200f, 1000f),
            0.01f
        )
        assertEquals(
            "a card inside the start inset comes back to the row's padding",
            -6f,
            spec.calculateScrollDistance(14f, 200f, 1000f),
            0.01f
        )
        assertEquals(
            "and a card further along is caught up by its own distance",
            580f,
            spec.calculateScrollDistance(600f, 200f, 1000f),
            0.01f
        )
        assertEquals(
            "the class is the rule above, not a copy of it",
            railCardLandingDistance(600f, 200f, 1000f, 20f, 5f),
            spec.calculateScrollDistance(600f, 200f, 1000f),
            0f
        )
        assertEquals(
            "and a card that has not measured asks for nothing at all",
            0f,
            spec.calculateScrollDistance(600f, 0f, 1000f),
            0f
        )
    }

    @Test
    fun `the shared row takes its inset from the row's own padding`() {
        // The one invariant that keeps every converted rail's landing on its
        // content: RailRow does not take a second inset, it reads the row's
        // leading contentPadding - so the two numbers cannot drift and re-nudge
        // the ends on every pass.
        val shared = read(COMPONENTS_SOURCE)
        assertTrue(
            "the row's inset is its own content padding",
            shared.contains("contentPadding.calculateLeftPadding(layoutDirection)")
        )
        assertTrue(
            "and the spec is built from it, at the caller's density",
            shared.contains("RailCardLandingSpec(insetPx = with(density) { inset.toPx() })")
        )
        assertTrue(
            "with the landing installed around the row itself",
            shared.contains("CompositionLocalProvider(LocalBringIntoViewSpec provides spec)")
        )
    }

    private fun fakeItem(
        index: Int,
        offset: Int,
        size: Int
    ): LazyListItemInfo = object : LazyListItemInfo {
        override val index = index
        override val key = "item$index"
        override val offset = offset
        override val size = size
    }

    private fun read(relative: String): String {
        val file = File(sourceRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private companion object {
        const val HOME_SOURCE = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"

        const val COMPONENTS_SOURCE =
            "com/kennyb1201/kbstream/ui/components/RailCardLanding.kt"
    }
}
