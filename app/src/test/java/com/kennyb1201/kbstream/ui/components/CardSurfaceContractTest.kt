package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rail card's measure path.
 *
 * The 0.9.651 paste (`frame: home-walk ... uiAnimP50=13ms`, `churn
 * landscape=168 ... kbcard=135` over 226 frames) is about one card composed per
 * frame, at the cost of a whole frame each. The card was paying a
 * `BoxWithConstraints` for one piece of arithmetic - the corner logo and rank
 * sized from the card's own width - and that is a SubcomposeLayout: a second
 * measure pass, and one subcomposition per tile in a scrolling rail.
 *
 * The rail already knows that width, so the card takes it and lays out with a
 * plain `Box`. These pins guard the three ways that fix can silently disappear:
 * the parameter, the branch, and the call sites that have to pass it.
 */
class CardSurfaceContractTest {

    private companion object {
        const val LANDSCAPE_CARD =
            "com/kennyb1201/kbstream/ui/components/LandscapeCard.kt"
        const val HOME_SCREEN =
            "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
    }

    private val projectRoot: File by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return@lazy dir
            if (File(dir, "src/main/java").isDirectory) return@lazy dir.parentFile ?: dir
            dir = dir.parentFile
        }
        throw AssertionError("project root not found from " + System.getProperty("user.dir"))
    }

    private fun source(relative: String): String {
        val root = listOf(
            File(projectRoot, "app/src/main/java"),
            File(projectRoot, "src/main/java")
        ).firstOrNull { it.isDirectory }
            ?: throw AssertionError("main source root missing under $projectRoot")
        val file = File(root, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `the card takes a known width and lays out without subcomposing`() {
        val card = source(LANDSCAPE_CARD)

        assertTrue(
            "the card must still offer the width opt-in, or every rail tile pays " +
                "the SubcomposeLayout again",
            card.contains("cardWidth: Dp? = null")
        )
        assertTrue(
            "the body must go through CardSurface with the caller's width",
            card.contains("CardSurface(\n            knownWidth = cardWidth,")
        )
        assertTrue(
            "the known-width branch is a plain Box, which is the whole point",
            card.contains("Box(modifier) { content(knownWidth) }")
        )
        assertTrue(
            "and BoxWithConstraints may only remain as the fallback for surfaces " +
                "that size their own cards",
            card.contains("BoxWithConstraints(modifier) { content(maxWidth) }")
        )
        assertTrue(
            "the opt-in is nullable, not Dp.Unspecified - that is NaN-backed and a " +
                "`!=` against it answers false",
            !card.contains("knownWidth != Dp.Unspecified")
        )
        assertTrue(
            "the body must read the width it was handed, not a measured one",
            card.contains("(boxWidth * 0.135f)") &&
                card.contains("(boxWidth * 0.22f)") &&
                !card.contains("(maxWidth * 0.135f)")
        )
    }

    @Test
    fun `every rail card in Home passes its width`() {
        val home = source(HOME_SCREEN)

        val calls = Regex("\\bLandscapeCard\\(").findAll(home).count()
        // The DRAWN width: the wrapper pads the rail gap off the card it sizes,
        // so the card's own box is the rail width less that gap. Passing the
        // rail width would move the corner logo and rank by the gap.
        val passed = Regex("cardWidth =\\s*cardWidth - HomeRailGap").findAll(home).count()

        assertTrue("no LandscapeCard call found - did the scan break?", calls > 0)
        assertEquals(
            "every LandscapeCard in Home draws into a card whose width the rail " +
                "already knows ($calls calls, $passed pass it)",
            calls,
            passed
        )
    }
}
