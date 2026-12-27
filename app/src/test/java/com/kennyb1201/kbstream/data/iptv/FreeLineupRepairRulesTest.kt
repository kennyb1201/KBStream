package com.kennyb1201.kbstream.data.iptv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C4: managed Free TV state repair/orphan sweep rules. */
class FreeLineupRepairRulesTest {

    @Test
    fun `fresh install with all managed lines and xumo needs no repair`() {
        val (playlists, guides) = FreeLineup.install("", "")
        val plan = FreeLineup.repairPlan(playlists, guides, xumoApplied = true)
        assertTrue(plan.installed)
        assertFalse(plan.needsRepair)
        assertFalse(plan.orphaned)
        assertFalse(plan.needsXumo)
    }

    @Test
    fun `hand-deleted managed guide line is detected`() {
        val (playlists, guides) = FreeLineup.install("", "")
        val withoutLocals = guides.split('\n')
            .filterNot { it.contains(FreeLineup.LOCALS_EPG_URL) }
            .joinToString("\n")
        val plan = FreeLineup.repairPlan(playlists, withoutLocals, xumoApplied = true)
        assertTrue(plan.installed)
        assertTrue(plan.needsRepair)
        assertTrue(plan.missingGuides.contains(FreeLineup.LOCALS_EPG_URL))
        val (_, repaired) = FreeLineup.install(playlists, withoutLocals)
        val after = FreeLineup.repairPlan(playlists, repaired, xumoApplied = true)
        assertFalse(after.needsRepair)
        assertTrue(repaired.contains(FreeLineup.LOCALS_EPG_URL))
    }

    @Test
    fun `missing xumo flag is repair and orphaned lines are swept`() {
        val (playlists, guides) = FreeLineup.install("", "")
        val missingXumo = FreeLineup.repairPlan(playlists, guides, xumoApplied = false)
        assertTrue(missingXumo.needsRepair)
        assertTrue(missingXumo.needsXumo)

        val orphan = FreeLineup.repairPlan(
            extraPlaylistUrls = "https://manual.example/a.m3u|Mine",
            extraEpgUrls = "https://manual.example/g.xml|Mine\n${FreeLineup.EPG_URL}",
            xumoApplied = true
        )
        assertFalse(orphan.installed)
        assertTrue(orphan.needsRepair)
        assertTrue(orphan.orphaned)
        val (kept, cleanedGuides) = FreeLineup.remove(
            "https://manual.example/a.m3u|Mine",
            "https://manual.example/g.xml|Mine\n${FreeLineup.EPG_URL}"
        )
        assertTrue(kept.contains("https://manual.example/a.m3u|Mine"))
        assertTrue(cleanedGuides.contains("https://manual.example/g.xml|Mine"))
        assertFalse(cleanedGuides.contains(FreeLineup.EPG_URL))
    }

    @Test
    fun `manual lines survive Free Remove`() {
        val (playlists, guides) = FreeLineup.install(
            "https://manual.example/a.m3u|Mine",
            "https://manual.example/g.xml|Mine"
        )
        val (keptPlaylists, keptGuides) = FreeLineup.remove(playlists, guides)
        assertTrue(keptPlaylists.contains("https://manual.example/a.m3u|Mine"))
        assertTrue(keptGuides.contains("https://manual.example/g.xml|Mine"))
        assertFalse(FreeLineup.isInstalled(keptPlaylists))
    }
}
