package com.kennyb1201.kbstream.ui.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpandedSurfaceRulesTest {
    @Test
    fun `every mobile surface states an Expanded behavior and Compact stays unchanged`() {
        MobileSurface.entries.forEach { surface ->
            assertEquals(0 to false, ExpandedSurfaceRules.spec(surface, MobileWidthClass.Compact))
            assertTrue(
                "Expanded ${surface.name} must state a cap or a pane decision",
                surface.capWidthDp > 0 || surface.twoPane
            )
        }
        assertTrue(ExpandedSurfaceRules.spec(MobileSurface.Library, MobileWidthClass.Expanded).first == 1200)
        assertTrue(ExpandedSurfaceRules.spec(MobileSurface.Settings, MobileWidthClass.Expanded).second)
        assertTrue(ExpandedSurfaceRules.spec(MobileSurface.Profile, MobileWidthClass.Expanded).first == 720)
    }

    @Test
    fun `hinge split requires a vertical hinge with enough room on both sides`() {
        assertTrue(ExpandedSurfaceRules.splitAtHinge(1200, 24, hingeIsVertical = true))
        assertFalse(ExpandedSurfaceRules.splitAtHinge(900, 600, hingeIsVertical = true))
        assertFalse(ExpandedSurfaceRules.splitAtHinge(1200, 24, hingeIsVertical = false))
    }
}
