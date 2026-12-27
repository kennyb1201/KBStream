package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C (edit integrity, zero new strings): draft-and-Apply, validation at
 * Apply, per-source enable/reorder, Free managed repair, phone parity, manager
 * universe truth. Pins the elements and their wiring across both forms.
 */
class IptvBatchCContractTest {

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
        throw AssertionError("main source root not found")
    }

    private fun read(relative: String): String =
        File(sourceRoot, relative).also {
            assertTrue("source missing: $it", it.isFile)
        }.readText()

    private val tv by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt") }
    private val mobile by lazy { read("com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt") }
    private val vm by lazy { read("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt") }
    private val rules by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvSetupRules.kt") }
    private val freeLineup by lazy { read("com/kennyb1201/kbstream/data/iptv/FreeLineup.kt") }
    private val sync by lazy { read("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt") }
    private val selectionSync by lazy { read("com/kennyb1201/kbstream/data/sync/IptvSelectionSync.kt") }
    private val gridRules by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideGridRules.kt") }
    private val strings by lazy { File(sourceRoot, "../res/values/strings.xml").readText() }
    private val iptvText by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvText.kt") }

    @Test
    fun `C1 typing edits a draft and Apply or LOAD commits once`() {
        val handlers = vm.substringAfter("fun onPlaylistUrlChanged(")
            .substringBefore("// ── Batch C1/C2")
        assertFalse("typing persists nothing", handlers.contains("saveInputs()"))
        assertFalse("typing syncs nothing", handlers.contains("enqueuePrefs"))
        val epg = vm.substringAfter("fun onEpgUrlChanged(").substringBefore("fun removeEpgSource(")
        assertFalse("EPG typing never persists", epg.contains("saveInputs()"))
        assertFalse("EPG typing never nukes the guide", epg.contains("clearGuideMemory"))
        assertFalse("EPG typing never reschedules the worker", epg.contains("refreshEpgSchedule"))
        assertTrue(vm.contains("fun applyDraft()"))
        assertTrue(vm.contains("fun discardDraft()"))
        assertTrue(vm.contains("fun confirmDraftWarning()"))
        assertTrue(vm.contains("fun dismissDraftWarning()"))
        assertTrue(
            "LOAD failure restores the working config flows and persists nothing",
            vm.contains("// C1: a failed LOAD leaves the working config intact.") &&
                vm.contains("setAppliedFields(previous)")
        )
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue(
                "$name offers Apply",
                src.contains("R.string.addons_apply") &&
                    src.contains("R.string.guide_draft_leave_apply")
            )
            assertTrue("$name offers Discard", src.contains("R.string.guide_draft_leave_discard"))
            assertTrue("$name offers Stay", src.contains("R.string.guide_draft_leave_stay"))
            assertTrue("$name reads draft fields", src.contains("viewModel.draftPlaylistUrl"))
        }
    }

    @Test
    fun `C2 validation, cap and warning are wired on both forms`() {
        assertTrue(rules.contains("const val MAX_SOURCES = 32"))
        assertTrue(rules.contains("enum class Error"))
        assertTrue(rules.contains("MISSING_SOURCE"))
        assertTrue(rules.contains("MALFORMED_URL"))
        assertTrue(rules.contains("DUPLICATE_SOURCE"))
        assertTrue(rules.contains("TOO_MANY_SOURCES"))
        assertTrue(vm.contains("IptvSetupRules.validate(composed)"))
        assertTrue(vm.contains("IptvText.setupInvalidUrl()"))
        assertTrue(vm.contains("IptvText.setupDuplicateSource()"))
        assertTrue(vm.contains("IptvText.setupSourceLimit(IptvSetupRules.MAX_SOURCES)"))
        assertTrue(iptvText.contains("R.string.guide_setup_error_invalid_url"))
        assertTrue(iptvText.contains("R.string.guide_setup_error_duplicate_source"))
        assertTrue(iptvText.contains("R.string.guide_setup_error_source_limit"))
        assertTrue(rules.contains("isHttpOrPrivate"))
        assertTrue(vm.contains("validation.insecure"))
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue("$name warns with IPTV copy", src.contains("guide_url_warning_title") &&
                src.contains("guide_url_warning_body"))
            assertTrue("$name wires the warning confirm", src.contains("onConfirmDraftWarning"))
        }
    }

    @Test
    fun `C3 source enable disable and order are wired and sync per profile`() {
        assertTrue(vm.contains("fun setSourceEnabled(url: String, enabled: Boolean)"))
        assertTrue(vm.contains("fun moveSource(url: String, direction: Int)"))
        assertTrue(vm.contains("KEY_DISABLED_SOURCES"))
        assertTrue(vm.contains("KEY_SOURCE_ORDER"))
        assertTrue(vm.contains("IptvSetupRules.effectiveExtraEntries"))
        assertTrue(vm.contains("enabledPrimaryPlaylistUrl"))
        assertTrue(selectionSync.contains("\"disabled_source_urls\""))
        assertTrue(sync.contains("putJsonArray(\"disabled_source_urls\")"))
        assertTrue(sync.contains("putJsonArray(\"source_order\")"))
        assertTrue(sync.contains("payload[\"source_order\"]"))
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue("$name toggles a source", src.contains("setSourceEnabled("))
            assertTrue("$name reorders a source", src.contains("moveSource("))
            assertTrue("$name marks disabled rows", src.contains("disabledSourceUrls"))
        }
    }

    @Test
    fun `C4 Free repair, fresh install Xumo, managed rows and per-source failures`() {
        assertTrue(freeLineup.contains("fun repairPlan("))
        assertTrue(freeLineup.contains("needsXumo"))
        assertTrue(vm.contains("fun repairFreeLineup()"))
        assertTrue(vm.contains("freeLineupRepair"))
        assertTrue(vm.contains("val xumoAdded = migrateFreeLineupXumoEpg()") &&
            vm.contains("if (xumoAdded) importXumoAdapterOnly()"))
        assertTrue(vm.contains("_extraPlaylistFailures.value = failures"))
        assertTrue(tv.contains("guide_source_failed") || mobile.contains("guide_source_failed"))
        assertTrue(tv.contains("if (failed)") && !tv.contains("if (failed && noPlaylist)"))
        assertTrue(mobile.contains("freeLineupRepair?.needsRepair == true"))
        assertTrue(tv.contains("repair?.needsRepair == true"))
        assertTrue(vm.contains("IptvSetupRules.manualPlaylistExtras"))
        assertTrue(vm.contains("IptvSetupRules.manualGuideExtras"))
        assertTrue(read("com/kennyb1201/kbstream/data/iptv/EpgSources.kt")
            .contains("FreeLineup.isFreeLineupEpgEntry(url)"))
    }

    @Test
    fun `C5 phone parity reload extras-only and TV field order`() {
        assertTrue(mobile.contains("onReload = { viewModel.reload() }"))
        assertTrue(mobile.contains("R.string.guide_reload"))
        assertTrue(mobile.contains("extraPlaylistUrls.isNotBlank() || freeLineupInstalled"))
        val setup = mobile.substringAfter("private fun MobileGuideSetup(")
        val order = listOf(
            "label = stringResource(R.string.guide_playlist_url_2),",
            "label = stringResource(R.string.guide_epg_url),",
            "label = stringResource(R.string.guide_extra_epg_sources_optional),",
            "label = stringResource(R.string.guide_extra_playlists_optional),",
            "label = stringResource(R.string.guide_playlist_name_optional),"
        ).map { setup.indexOf(it) }
        assertTrue("phone field order matches TV: $order", order.all { it >= 0 } &&
            order == order.sorted())
    }

    @Test
    fun `C6 manager order, counts, pruning and phone all-hidden group truth`() {
        assertTrue(tv.contains("playlistGroupLabelsWithUngrouped("))
        val hiddenDialog = tv.substringAfter("private fun HiddenItemsDialog(")
            .substringBefore("private fun HiddenGroupsTab(")
        assertFalse("TV manager no longer sorts alphabetically", hiddenDialog.contains("sorted()"))
        assertTrue(tv.contains("GuideMembershipRules.groupChannelCounts"))
        assertTrue(mobile.contains("GuideMembershipRules.groupChannelCounts"))
        assertTrue(mobile.contains("GuideMembershipRules.pruneGroupLabels"))
        assertTrue(tv.contains("GuideMembershipRules.pruneGroupLabels"))
        assertTrue(tv.contains("GuideMembershipRules.pruneKeys"))
        assertTrue(mobile.contains("GuideMembershipRules.pruneKeys"))
        assertTrue(gridRules.contains("channelCount: Int = 0"))
        assertTrue(tv.contains("row.channelCount"))
        assertTrue(mobile.contains("row.channelCount"))
        assertTrue(mobile.contains("playlistGroupLabelsWithUngrouped("))
    }

    @Test
    fun `Batch C adds no strings`() {
        assertFalse(strings.contains("disabled_source_urls"))
        assertFalse(strings.contains("draft_apply"))
    }
}
