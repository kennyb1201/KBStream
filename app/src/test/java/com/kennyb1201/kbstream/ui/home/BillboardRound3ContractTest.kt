package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Smoothness round 3, Batch A (spec 2026-12-17). */
class BillboardRound3ContractTest {

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private val mobile by lazy {
        source("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
    }
    private val tvHome by lazy { source("com/kennyb1201/kbstream/ui/home/SpotlightHome.kt") }
    private val trace by lazy { source("com/kennyb1201/kbstream/data/reporting/SpotlightDiagTrace.kt") }

    @Test
    fun `resolve order follows pager distance from the priority page`() {
        val pages = listOf("a", "b", "c", "d", "e")
        assertEquals(
            listOf("c", "d", "e", "a", "b"),
            billboardResolveOrder(pages, { it }, "c")
        )
        assertEquals(pages, billboardResolveOrder(pages, { it }, null))
        assertEquals(pages, billboardResolveOrder(pages, { it }, "missing"))
    }

    @Test
    fun `auto-advance never lands on an unsettled page and skips a stuck one`() {
        val cycle = mobile.substring(
            mobile.indexOf("val pagesNow = rememberUpdatedState(pages)"),
            mobile.indexOf("// The sweep and the entrance pause")
        )
        assertTrue(cycle.contains("if (nowPages.size <= 1) return@collectLatest"))
        assertTrue(cycle.contains("nowPages.getOrNull(next)?.settled == true"))
        assertTrue(
            "waits one extra full cycle for the next page to settle",
            cycle.contains("withTimeoutOrNull(cycleMs)") &&
                cycle.contains(".first { it }")
        )
        assertTrue(
            "skips past a never-settling page to the next settled one",
            cycle.contains("(1 until nowPages.size)") &&
                cycle.contains(".firstOrNull { index ->")
        )
    }

    @Test
    fun `unsettled page draws art and title but no meta line or clearlogo slot flash`() {
        val hero = mobile.substring(
            mobile.indexOf("private fun MobileHero("),
            mobile.indexOf("private fun BillboardPageChevron(")
        )
        assertTrue(hero.contains("settled: Boolean = true"))
        assertTrue(
            "clearlogo slot waits for settle",
            hero.contains("if (settled && logo != null && !logoFailed) {")
        )
        assertTrue(
            "meta line waits for settle",
            hero.contains("if (settled) {\n                if (heroHeight != null) {") &&
                hero.contains("text = heroMetaLine(meta, yearRange, statusLabel, certification)") &&
                hero.contains("val heroMeta = heroMetaLines(meta, yearRange, statusLabel, certification)")
        )
        assertTrue("title still draws while unsettled", hero.contains("text = meta.name"))
    }

    @Test
    fun `prefs are keyed on revision and resume, and HOLD scope is labeled`() {
        assertTrue(
            mobile.contains("remember(activeProfileId?.id, syncRevision, homeResumeRevision)")
        )
        assertTrue(tvHome.contains("remember(activeProfileId, syncRevision, homeResumeRevision)"))
        val manager = source("com/kennyb1201/kbstream/ui/mobile/HomeManagerDialogMobile.kt")
        val settings = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        assertTrue(
            manager.contains("This phone only") ||
                manager.contains("R.string.addons_this_phone_only")
        )
        assertTrue(
            settings.contains("Syncs between TVs") ||
                settings.contains("R.string.settings_syncs_between_tvs")
        )
    }

    @Test
    fun `cycle diagnostic line carries the full spec shape`() {
        assertTrue(
            trace.contains("fun billboardCycle(") &&
                trace.contains("\"cycle stored=") &&
                trace.contains("held=") &&
                trace.contains("page=") &&
                trace.contains("settled=") &&
                trace.contains("nextSettled=")
        )
        assertTrue(mobile.contains("SpotlightDiagTrace.billboardCycle("))
    }
}
