package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.reporting.DetailPresenceTrace
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A (2026-12-30): Detail tab default no longer opens a no-history series
 * on Episodes. Details is the first frame; a series with SOME history flips
 * once to Episodes; tracker failures settle presence without stamping the
 * watched-keys completeness markers; explicit episode intent and returns are
 * exempt; fresh opens ignore a remembered tab, and interaction fences late
 * flips.
 */
class DetailTabDefaultBatchAContractTest {

    @Test
    fun `Details is the first frame for every title`() {
        assertEquals(DetailTab.DETAILS, DetailTabChain.stableDefaultTab(isSeries = true))
        assertEquals(DetailTab.DETAILS, DetailTabChain.stableDefaultTab(isSeries = false))
        assertEquals(
            DetailTab.DETAILS,
            DetailTabChain.entryTab(isSeries = true)
        )
    }

    @Test
    fun `explicit episode intent and return entry open Episodes`() {
        assertEquals(
            "CW initialTarget / billboard autoPlay opens Episodes",
            DetailTab.EPISODES,
            DetailTabChain.entryTab(isSeries = true, explicitEpisodeIntent = true)
        )
        assertEquals(
            "a return entry honours the remembered Episodes tab",
            DetailTab.EPISODES,
            DetailTabChain.entryTab(
                isSeries = true,
                entryKind = DetailTabEntryKind.RETURN,
                rememberedTab = DetailTab.EPISODES
            )
        )
        assertEquals(
            "a fresh open ignores remembered Episodes",
            DetailTab.DETAILS,
            DetailTabChain.entryTab(
                isSeries = true,
                entryKind = DetailTabEntryKind.FRESH,
                rememberedTab = DetailTab.EPISODES
            )
        )
        assertEquals(
            "a movie never opens on Episodes",
            DetailTab.DETAILS,
            DetailTabChain.entryTab(isSeries = false, explicitEpisodeIntent = true)
        )
    }

    @Test
    fun `the history correction is fenced and exempts episode intent and returns`() {
        assertEquals(
            DetailTab.EPISODES,
            DetailTabChain.historyCorrection(
                isSeries = true,
                presence = DetailHistoryPresence.SOME,
                entryKind = DetailTabEntryKind.FRESH,
                rememberedTab = null,
                explicitEpisodeIntent = false,
                fenced = false
            )
        )
        assertEquals(
            DetailTab.DETAILS,
            DetailTabChain.historyCorrection(
                isSeries = true,
                presence = DetailHistoryPresence.NONE,
                entryKind = DetailTabEntryKind.FRESH,
                rememberedTab = DetailTab.EPISODES,
                explicitEpisodeIntent = false,
                fenced = false
            )
        )
        assertNull(
            DetailTabChain.historyCorrection(
                isSeries = true,
                presence = DetailHistoryPresence.SOME,
                entryKind = DetailTabEntryKind.FRESH,
                rememberedTab = null,
                explicitEpisodeIntent = true,
                fenced = false
            )
        )
        assertNull(
            DetailTabChain.historyCorrection(
                isSeries = true,
                presence = DetailHistoryPresence.NONE,
                entryKind = DetailTabEntryKind.RETURN,
                rememberedTab = DetailTab.EPISODES,
                explicitEpisodeIntent = false,
                fenced = false
            )
        )
        assertNull(
            "a content landing or scroll fences the late flip",
            DetailTabChain.historyCorrection(
                isSeries = true,
                presence = DetailHistoryPresence.SOME,
                entryKind = DetailTabEntryKind.FRESH,
                rememberedTab = null,
                explicitEpisodeIntent = false,
                fenced = true
            )
        )
        assertNull(
            DetailTabChain.historyCorrection(
                isSeries = true,
                presence = DetailHistoryPresence.UNKNOWN,
                entryKind = DetailTabEntryKind.FRESH,
                rememberedTab = null,
                explicitEpisodeIntent = false,
                fenced = false
            )
        )
        assertNull(
            DetailTabChain.historyCorrection(
                isSeries = false,
                presence = DetailHistoryPresence.SOME,
                entryKind = DetailTabEntryKind.FRESH,
                rememberedTab = null,
                explicitEpisodeIntent = false,
                fenced = false
            )
        )
    }

    @Test
    fun `leg failure settles NONE and live complete demotes stale cache`() {
        assertEquals(
            "a failed/parked leg settles presence without stamping ticks",
            DetailHistoryPresence.NONE,
            detailHistoryPresence(
                hasHistory = false,
                localRead = true,
                trackersComplete = true,
                cachedHistory = null
            )
        )
        assertEquals(
            "a stale cached SOME is demoted by the live complete NONE",
            DetailHistoryPresence.NONE,
            detailHistoryPresence(
                hasHistory = false,
                localRead = true,
                trackersComplete = true,
                cachedHistory = true
            )
        )
        assertEquals(
            "a live SOME overrides an early cached NONE",
            DetailHistoryPresence.SOME,
            detailHistoryPresence(
                hasHistory = true,
                localRead = true,
                trackersComplete = false,
                cachedHistory = false
            )
        )
    }

    @Test
    fun `entry kind is a return signal and is consumed once`() {
        DetailTabMemory.reset()
        DetailTabMemory.record("series:entry", DetailTab.EPISODES)
        assertEquals(DetailTab.EPISODES, DetailTabMemory.read("series:entry"))
        assertEquals(
            "a fresh open has no return signal",
            DetailTabEntryKind.FRESH,
            DetailTabMemory.consumeEntryKind("series:entry")
        )
        DetailTabMemory.markReturn("series:entry")
        assertEquals(
            DetailTabEntryKind.RETURN,
            DetailTabMemory.consumeEntryKind("series:entry")
        )
        assertEquals(
            "the return signal is read once",
            DetailTabEntryKind.FRESH,
            DetailTabMemory.consumeEntryKind("series:entry")
        )
        DetailTabMemory.reset()
    }

    @Test
    fun `presence trace names legs, verdict, entry and tab`() {
        DetailPresenceTrace.reset()
        assertNull(DetailPresenceTrace.summary())
        DetailPresenceTrace.noteLeg("simkl", "failed")
        DetailPresenceTrace.noteLeg("trakt", "parked")
        DetailPresenceTrace.noteLeg("bingecat", "answered")
        DetailPresenceTrace.noteLocal(true)
        DetailPresenceTrace.noteCache(null)
        DetailPresenceTrace.noteVerdict("none")
        DetailPresenceTrace.noteEntry("fresh")
        DetailPresenceTrace.noteTab("details")
        assertEquals(
            "presence: local=read cache=unset simkl=failed trakt=parked " +
                "bingecat=answered | verdict=none entry=fresh tab=details",
            DetailPresenceTrace.summary()
        )
        DetailPresenceTrace.reset()
    }

    @Test
    fun `the view model settles presence separately from watched-keys completeness`() {
        val model = normalized(read(VM))
        assertTrue(
            "presence has its own per-leg settled markers",
            model.contains("private fun trackerLegsPresenceSettled(parentId: String): Boolean") &&
                model.contains("simklPresenceSettledFor = parentId") &&
                model.contains("mdbListPresenceSettledFor = parentId") &&
                model.contains("traktPresenceSettledFor = parentId") &&
                model.contains("bingecatPresenceSettledFor = parentId") &&
                model.contains("animePresenceSettledFor = animeParentId")
        )
        assertTrue(
            "the tab-default rule reads the settled markers, not the keys markers",
            model.contains("trackersComplete = trackerLegsPresenceSettled(parentId)")
        )
        assertTrue(
            "the watched-keys completeness rule still requires answered reads",
            model.contains("private fun trackerLegsComplete(parentId: String): Boolean")
        )
        assertTrue(
            "the anime leg settles and republishes presence even when unanswered",
            model.contains("animePresenceSettledFor = null publishHistoryPresence(animeParentId)") &&
                model.contains("animePresenceSettledFor = animeParentId") &&
                model.contains("publishHistoryPresence(animeParentId)")
        )
        assertTrue(
            "the presence trace records legs and verdict",
            model.contains("DetailPresenceTrace.noteLeg(") &&
                model.contains("DetailPresenceTrace.noteVerdict(verdict.name.lowercase())") &&
                model.contains("DetailPresenceTrace.beginLoad()")
        )
    }

    @Test
    fun `both screens use entry kind explicit intent and the interaction fence`() {
        val tv = normalized(read(TV))
        listOf(
            "DetailTabMemory.consumeEntryKind(detailKey)",
            "if (entryKind == DetailTabEntryKind.RETURN)",
            "val explicitEpisodeIntent = isSeriesTitle && (initialTarget != null || autoPlay)",
            "DetailTabChain.entryTab(",
            "DetailTabChain.historyCorrection(",
            "fenced = tabChosenByViewer || detailTabInteractionFence",
            "DetailTabMemory.record(detailKey, activeTab)",
            "DetailPresenceTrace.noteEntry(entryKind.name.lowercase())",
            "DetailPresenceTrace.noteTab(activeTab.name.lowercase())",
            "snapshotFlow { detailListState.isScrollInProgress }",
            "tabChosenByViewer = true",
            "detailTabInteractionFence = true"
        ).forEach { needle ->
            assertTrue("TV screen missing: $needle", tv.contains(needle))
        }

        val phone = normalized(read(PHONE))
        listOf(
            "DetailTabMemory.consumeEntryKind(detailKey)",
            "if (entryKind == DetailTabEntryKind.RETURN)",
            "val explicitEpisodeIntent = isSeriesTitle && (initialTarget != null || autoPlay)",
            "DetailTabChain.entryTab(",
            "DetailTabChain.historyCorrection(",
            "fenced = tabChosenByViewer",
            "DetailTabMemory.record(detailKey, activeTab)",
            "DetailPresenceTrace.noteEntry(entryKind.name.lowercase())",
            "DetailPresenceTrace.noteTab(activeTab.name.lowercase())",
            "snapshotFlow { sectionListState.isScrollInProgress }"
        ).forEach { needle ->
            assertTrue("phone screen missing: $needle", phone.contains(needle))
        }
    }

    @Test
    fun `returns are marked on the way out and the trace is in diagnostics`() {
        val activity = normalized(read(ACTIVITY))
        assertTrue(
            "player and drill-down exits mark the Detail entry as a return",
            activity.contains("DetailTabMemory.markReturn(\"\${current.type}:\${current.id}\")")
        )
        val diagnostics = normalized(read(DIAGNOSTICS))
        assertTrue(
            "the presence paste line is in the diagnostics report",
            diagnostics.contains("DetailPresenceTrace.summary()?.let { report.appendLine(it) }")
        )
    }

    private fun read(relative: String): String =
        File(findMainSourceRoot(), relative).readText()

    private fun normalized(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//[^\\n]*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun findMainSourceRoot(): File {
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
        const val VM = "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
        const val TV = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
        const val PHONE = "com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt"
        const val ACTIVITY = "com/kennyb1201/kbstream/MainActivity.kt"
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
    }
}
