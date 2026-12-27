package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch G (semantics, focus, entry doors — zero new strings):
 * G1 setup focus/semantics, G2 Settings row, G3 copy sources, G4 share/file
 * doors, G5 paste append. Every check pins the wired source contract.
 */
class IptvBatchGContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }
    private val resRoot: File by lazy { File(sourceRoot, "../res").canonicalFile }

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
    private val grid by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt") }
    private val vm by lazy { read("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt") }
    private val repo by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt") }
    private val rules by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvSetupRules.kt") }
    private val localRules by lazy {
        read("com/kennyb1201/kbstream/data/iptv/IptvLocalImportRules.kt")
    }
    private val localStore by lazy {
        read("com/kennyb1201/kbstream/data/iptv/LocalIptvStore.kt")
    }
    private val sourceCopy by lazy {
        read("com/kennyb1201/kbstream/data/iptv/IptvSourceCopy.kt")
    }
    private val picker by lazy { read("com/kennyb1201/kbstream/ui/iptv/IptvFilePicker.kt") }
    private val share by lazy { read("com/kennyb1201/kbstream/ui/search/ShareTargetRules.kt") }
    private val main by lazy { read("com/kennyb1201/kbstream/MainActivity.kt") }
    private val settingsTv by lazy {
        read("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
    }
    private val settingsMobile by lazy {
        read("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
    }
    private val settingsSearch by lazy {
        read("com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt")
    }
    private val strings by lazy {
        File(resRoot, "values/strings.xml").also {
            assertTrue("strings.xml missing: $it", it.isFile)
        }.readText()
    }

    private fun between(source: String, start: String, end: String): String {
        val from = source.indexOf(start)
        assertTrue("missing anchor: $start", from >= 0)
        val to = source.indexOf(end, from)
        assertTrue("missing anchor: $end after $start", to > from)
        return source.substring(from, to)
    }

    @Test
    fun `G1 setup focus, source semantics, admin reload and manager labels exist on both forms`() {
        // Initial focus goes to the first painted action, including Free block
        // and the first source row's Remove.
        assertTrue(tv.contains("initialFocusRequester = if (freeBlockHasAction)"))
        assertTrue(tv.contains("initial = if (firstActionIsSourceRemove)"))
        assertTrue(tv.contains("initial = if (firstActionIsEpgSource)"))
        assertTrue(tv.contains("PlaylistSourceRows(sources = sources, onRemove = onRemoveSource)"))

        // After a focused source is removed, focus lands on a named successor
        // (or the labelled field when the last one is gone).
        assertTrue(tv.contains("pendingSuccessorUrl"))
        assertTrue(tv.contains("requestFocusWhenAttached"))
        assertTrue(tv.contains("fallbackRequester"))

        // Reload never ejects an admin-opened panel.
        assertTrue(tv.contains("var setupAdmin by remember"))
        assertTrue(tv.contains("if (playlist != null && !setupAdmin) showSetup = false"))
        assertTrue(mobile.contains("var setupAdmin by remember(activeProfileId)"))
        assertTrue(mobile.contains("if (playlist != null && !setupAdmin) showSetup = false"))

        // Fields carry semantics labels; status and progress are live regions.
        assertTrue(tv.contains("semanticsLabel = label"))
        assertTrue(mobile.contains("semanticsLabel = label"))
        assertTrue(tv.contains("liveRegion = LiveRegionMode.Polite"))
        assertTrue(mobile.contains("liveRegion = LiveRegionMode.Polite"))

        // Remove buttons announce the source; toggle and move controls are
        // named/stateful on both forms.
        listOf("the TV form" to tv, "the phone form" to mobile).forEach { (name, src) ->
            assertTrue("$name names source removal", src.contains("guide_remove_source_named"))
            assertTrue("$name names source enable", src.contains("guide_a11y_enable_source"))
            assertTrue("$name names source disable", src.contains("guide_a11y_disable_source"))
            assertTrue("$name describes source state", src.contains("guide_source_enabled_state"))
            assertTrue("$name names source move", src.contains("guide_move_source_up"))
            assertTrue("$name manages copy sources", src.contains("CopySourcesDialog"))
        }

        // Sidebar rows are one merged stop with selected + click while the
        // existing D-pad handler stays the single activation path.
        val sidebar = grid.substringAfter("private fun GroupsSidebar(")
            .substringBefore("private fun ChannelCell(")
        assertTrue(grid.contains("onSelect = onSelectGroup"))
        assertTrue(sidebar.contains("semantics(mergeDescendants = true)"))
        assertTrue(sidebar.contains("selected = selected"))
        assertTrue(sidebar.contains("onSelect(label)"))
        assertTrue(sidebar.contains("onPreviewKeyEvent"))

        // Manager rows merge and the move arrows name their group.
        val managerRow = tv.substringAfter("private fun HiddenManagerRow(")
            .substringBefore("private fun HiddenMoveButton(")
        assertTrue(managerRow.contains("semantics(mergeDescendants = true)"))
        assertTrue(tv.contains("guide_move_group_up_named"))
        assertTrue(mobile.contains("guide_move_group_up_named"))
        assertTrue(mobile.contains("guide_move_group_down_named"))
    }

    @Test
    fun `G2 Settings Live TV setup row exists for adults and search finds the resolved label`() {
        listOf("TV" to settingsTv, "mobile" to settingsMobile).forEach { (name, src) ->
            val row = if (name == "TV") {
                between(src, "NavigationRow(", "settings_replay_setup")
            } else {
                between(src, "SettingsNavRowMobile(", "settings_replay_setup")
            }
            assertTrue(
                "$name Settings row uses the E entry label",
                row.contains("label = stringResource(R.string.guide_entry_settings_title)")
            )
            assertTrue(
                "$name Settings row uses the E entry description",
                row.contains("description = stringResource(R.string.guide_entry_settings_desc)")
            )
            assertTrue("$name Settings row opens Live TV setup", row.contains("onOpenGuideSetup"))
        }
        assertTrue(settingsSearch.contains("\"Live TV setup\""))
        assertTrue(settingsSearch.contains("playlist setup"))
        // Search label must resolve from the English values.
        assertTrue(strings.contains("<string name=\"guide_entry_settings_title\">Live TV setup</string>"))
        assertTrue(strings.contains("<string name=\"guide_entry_settings_desc\">"))

        // Kids route to the Guide A2 lock (profile/PIN picker), adults request setup.
        val route = main.substringAfter("onOpenGuideSetup = {")
            .substringBefore("onOpenProfiles =")
        assertTrue(route.contains("active?.kidsMaxAge != null"))
        assertTrue(route.contains("GuideSetupRequest.clear()"))
        assertTrue(route.contains("Screen.ProfilePicker(returnTo = Screen.Settings)"))
        assertTrue(route.contains("GuideSetupRequest.request()"))
        assertTrue(route.contains("Screen.Guide()"))
    }

    @Test
    fun `G3 copy sources consumes the addon PIN gate, blocks Guest and kids, and stays draft-only`() {
        assertTrue(sourceCopy.contains("AddonCopyGate.requiresPin"))
        assertTrue(sourceCopy.contains("AddonCopyGate.verify"))
        assertTrue(sourceCopy.contains("destination.guest"))
        assertTrue(sourceCopy.contains("destination.kidsMaxAge == null"))
        assertTrue(sourceCopy.contains("if (!verify(source, pin)) return null"))

        val copyMethod = between(vm, "fun copySourcesFromProfile(", "fun addPlaylistToDraft(")
        assertTrue(copyMethod.contains("IptvSourceCopy.canCopyInto"))
        assertTrue(copyMethod.contains("IptvSourceCopy.readSnapshot"))
        assertTrue(copyMethod.contains("LocalIptvStore.copyForProfiles"))
        assertTrue(copyMethod.contains("_draftPlaylistUrl.value = fields.playlistUrl"))
        assertTrue(copyMethod.contains("_draftEpgUrl.value = fields.epgUrl"))
        assertTrue(copyMethod.contains("refreshDraftDirty()"))
        assertFalse("copy must never persist live", copyMethod.contains("prefs.edit"))
        assertFalse("copy must never sync before Apply", copyMethod.contains("enqueueIptvPrefs"))
        assertFalse("copy must never write saved playlist flow", copyMethod.contains("_playlist.value ="))

        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            val title = if (name == "TV") "CopySourcesDialog" else "MobileCopySourcesDialog"
            val dialog = src.substringAfter("private fun $title(")
            assertTrue("$name copy dialog previews safely", dialog.contains("IptvSourceCopy.Snapshot"))
            assertTrue("$name copy dialog asks for PIN", dialog.contains("profile_picker_enter_pin_title"))
            assertTrue("$name copy dialog reports wrong PIN", dialog.contains("profile_pin_incorrect"))
            assertTrue("$name copy dialog uses E copy", dialog.contains("guide_copy_sources_action"))
            assertTrue("$name setup door is adult-only", src.contains("copySourcesAllowed"))
            assertTrue("$name setup passes profile filter", src.contains("copyProfiles = allProfiles.filter"))
        }
        // Raw source URLs never appear in the preview: the snapshot is built
        // through displayed()/safe labels only.
        assertTrue(sourceCopy.contains("IptvSetupRules.displayed(raw)"))
        assertTrue(localStore.contains("fun copyForProfiles("))
    }

    @Test
    fun `G4 share and local-file doors offer add, keep header EPG trust, and reuse URL policy`() {
        // Shared playlist link is intercepted before the Search seed.
        val shareBranch = between(
            main,
            "Batch G4: a shared playlist link",
            "ShareTargetRules.extractQuery"
        )
        assertTrue(shareBranch.contains("playlistShareUrl("))
        assertTrue(shareBranch.contains("offerSharedPlaylist(sharedPlaylist)"))
        assertTrue(shareBranch.contains("screen = Screen.Guide()"))
        assertTrue(shareBranch.contains("return true"))
        assertTrue(share.contains("fun playlistShareUrl("))
        assertTrue(share.contains("fun extractQuery("))

        // Both forms offer the shared link as a draft add, never live-save.
        assertTrue(tv.contains("sharedPlaylistOffer"))
        assertTrue(tv.contains("SharePlaylistOfferDialog("))
        assertTrue(tv.contains("viewModel.addPlaylistToDraft(sharedUrl)"))
        assertTrue(tv.contains("GuideSetupRequest.clearSharedPlaylist()"))
        assertTrue(mobile.contains("sharedPlaylistOffer"))
        assertTrue(mobile.contains("MobileSharePlaylistOfferDialog("))
        assertTrue(mobile.contains("viewModel.addPlaylistToDraft(sharedUrl)"))
        assertTrue(mobile.contains("GuideSetupRequest.clearSharedPlaylist()"))

        // Local-file import: bounded picker, validation, caps, duplicate, draft.
        assertTrue(picker.contains("rememberIptvFileImporter("))
        assertTrue(picker.contains("MAX_IMPORT_BYTES"))
        assertTrue(picker.contains("localFileImportErrorText("))
        assertTrue(localRules.contains("fun detectKind("))
        assertTrue(localRules.contains("fun validateContent("))
        assertTrue(localRules.contains("M3uParser()"))
        assertTrue(localRules.contains("MAX_IMPORT_BYTES"))
        val importMethod = between(vm, "fun importLocalIptvFile(", "private fun refreshFreeLineupRepair(")
        assertTrue(importMethod.contains("detectKind"))
        assertTrue(importMethod.contains("validateContent"))
        assertTrue(importMethod.contains("DUPLICATE"))
        assertTrue(importMethod.contains("SOURCE_LIMIT"))
        assertTrue(importMethod.contains("MAX_SOURCES"))
        assertTrue(importMethod.contains("_draftPlaylistUrl.value"))
        assertTrue(importMethod.contains("_draftEpgUrl.value"))
        assertFalse(importMethod.contains("prefs.edit"))
        assertTrue(rules.contains("IptvLocalImportRules.isLocalKey"))
        assertTrue(repo.contains("IptvLocalImportRules.isPlaylistKey"))
        assertTrue(repo.contains("IptvLocalImportRules.isGuideKey"))
        assertTrue(repo.contains("LocalIptvStore.read"))

        // Header EPG still needs the Guide C7 trust prompt on both forms.
        assertTrue(tv.contains("HeaderEpgTrustDialog("))
        assertTrue(mobile.contains("HeaderEpgTrustDialog("))
        assertTrue(vm.contains("private fun maybeSuggestHeaderEpg("))
        assertFalse(importMethod.contains("acceptSuggestedEpg"))
        assertFalse(between(vm, "fun addPlaylistToDraft(", "fun importLocalIptvFile(")
            .contains("acceptSuggestedEpg"))
    }

    @Test
    fun `G5 paste chips exist on primary fields and append on extras on both forms`() {
        val nativeField = tv.substringAfter("private fun NativeUrlField(")
            .substringBefore("private fun GuideHeader(")
        assertTrue(nativeField.contains("KBPasteChip"))
        assertTrue(nativeField.contains("semanticsLabel = label"))
        assertTrue(tv.contains("IptvSetupRules.appendPastedLine(extraEpgUrls, it)"))
        assertTrue(tv.contains("IptvSetupRules.appendPastedLine(extraPlaylistUrls, it)"))
        assertTrue(tv.contains("guide_paste_extra_line"))

        assertTrue(mobile.contains("pasteAppends = true"))
        assertTrue(mobile.contains("IptvSetupRules.appendPastedLine(value, pasted)"))
        assertTrue(mobile.contains("guide_paste_extra_line"))
        assertTrue(rules.contains("fun appendPastedLine("))
        assertTrue(rules.contains("existing + \"\\n\" + added"))
    }
}
