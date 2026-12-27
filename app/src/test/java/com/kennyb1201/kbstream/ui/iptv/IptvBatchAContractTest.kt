package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A (safety): masking, confirm+undo (8 s), removal propagation, phone
 * manager doors, full-group reorder/hide truth, and profile-stamped jobs.
 *
 * The screen and ViewModel wiring is pinned from source, the way this tree's
 * other contract tests are (a JVM test cannot compose or instantiate them).
 */
class IptvBatchAContractTest {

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
    private val payload by lazy { read("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt") }
    private val backup by lazy { read("com/kennyb1201/kbstream/data/backup/BackupManager.kt") }

    @Test
    fun `A1 setup masks all five fields by default on both platforms`() {
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue("$name uses the shared masking transformation", src.contains("secretFieldTransformation("))
            assertTrue(
                "$name reveals one field at a time and resets on profile key",
                src.contains("var revealedField by remember(profileKey)")
            )
        }
        assertTrue(
            "TV subtitle paints the host-only producer, never the raw URL",
            tv.contains("GuideRefreshStatus.sourceLabel(playlistUrl)")
        )
        assertFalse(
            "TV setup no longer paints playlistUrl directly",
            tv.contains("} else playlistUrl,")
        )
        listOf("playlistUrl", "epgUrl", "extraEpgUrls", "extraPlaylistUrls", "playlistName")
            .forEach { field ->
                assertTrue("TV masks/reveals $field", tv.contains("\"$field\""))
                assertTrue("phone masks/reveals $field", mobile.contains("\"$field\""))
            }
        assertTrue(
            "both setup panels are profile-keyed (A6)",
            tv.contains("profileKey = activeProfileId?.id.orEmpty()") &&
                mobile.contains("profileKey = activeProfileId?.id.orEmpty()")
        )
    }

    @Test
    fun `A2 destructive actions confirm and undo inside 8 seconds on both platforms`() {
        assertTrue(vm.contains("data.iptv.IptvUndoRules") || vm.contains("IptvUndoRules.WINDOW_MS"))
        assertTrue(vm.contains("val pendingUndo: StateFlow<PendingSetupUndo?>"))
        assertTrue(vm.contains("fun undoLastAction()"))
        assertTrue(vm.contains("IptvUndoRules.withinWindow("))
        assertTrue(vm.contains("fun clearAll()"))
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue(
                "$name confirms a source remove with IPTV copy",
                src.contains("guide_remove_source_body") && src.contains("guide_clear_body")
            )
            assertTrue("$name confirms CLEAR", src.contains("R.string.addons_clear"))
            assertTrue("$name names Free Remove", src.contains("R.string.guide_remove_free_tv"))
            assertTrue("$name renders UNDO", src.contains("R.string.app_undo"))
            assertTrue("$name calls the shared undo", src.contains("viewModel.undoLastAction()"))
            assertTrue("$name restores hidden state on undo", src.contains("restoreHiddenChannels("))
        }
        assertTrue(
            "CLEAR cancels in-flight load and clears lineup/errors",
            vm.substringAfter("fun clearAll()")
                .substringBefore("private fun forgetPlaylistRows(")
                .let { clear ->
                    clear.contains("loadJob?.cancel()") &&
                        clear.contains("restoreJob?.cancel()") &&
                        clear.contains("_playlist.value = null") &&
                        clear.contains("_error.value = null") &&
                        clear.contains("_guideError.value = null")
                }
        )
        assertTrue(
            "phone gains CLEAR with the same contract",
            mobile.contains("onClear = {") && mobile.contains("viewModel.clearAll()")
        )
    }

    @Test
    fun `A3 removal propagates through applyIptv and restore reports skipped IPTV`() {
        assertTrue(
            "applyIptv uses key-present removal rules",
            payload.contains("val remote = IptvConfigRules.readConfig(payload)") &&
                payload.contains("if (remote.playlistUrl != null) editor.putString(\"playlist_url\", nextPlaylistUrl)")
        )
        assertTrue(
            "a config change (including removal) re-schedules the worker",
            payload.contains("configChanged &&") &&
                payload.contains("EpgRefreshScheduler.schedule(context)")
        )
        assertTrue(
            "backup restore names a missing/older IPTV section",
            backup.contains("private fun iptvRestoreNote(") &&
                backup.contains("IptvText.restoreNoIptv()") &&
                backup.contains("IptvText.restoreOlderIptv()")
        )
    }

    @Test
    fun `A4 phone manager dialogs compose inside the setup branch before early return`() {
        val setupBranch = mobile.substringAfter("if (setupVisible) {")
            .substringBefore("// Channel-name search")
        assertTrue(
            "groups and hidden dialogs compose inside setup",
            setupBranch.contains("MobileGroupsDialog(") &&
                setupBranch.contains("MobileHiddenChannelsDialog(")
        )
        assertTrue(
            "leaving setup resets both dialog flags",
            mobile.contains("LaunchedEffect(setupVisible)") &&
                mobile.contains("showHidden = false") &&
                mobile.contains("showGroups = false")
        )
        val afterSetup = mobile.substringAfter("// Channel-name search")
            .substringBefore("private fun MobileGroupsDialog(")
        assertFalse(
            "no manager dialog is composed over the guide",
            afterSetup.contains("MobileGroupsDialog(") ||
                afterSetup.contains("MobileHiddenChannelsDialog(")
        )
    }

    @Test
    fun `A5 reorder uses full group list and manager rows close pinned collisions`() {
        assertTrue(
            "TV moves over full playlist groups incl hidden",
            tv.contains("orderedPlaylistGroupLabels(playlistGroupsAll, groupOrder)")
        )
        assertTrue(
            "phone moves over full playlist groups incl hidden",
            mobile.contains("orderedPlaylistGroupLabels(allGroupTitles, groupOrder)")
        )
        assertTrue(
            "TV manager uses collision-aware rows",
            tv.contains("buildGroupManagerRows(")
        )
        assertTrue(
            "phone manager uses collision-aware rows",
            mobile.contains("buildGroupManagerRows(")
        )
        assertTrue(
            "pinned labels are guarded on the TV chip and phone sheet",
            tv.contains("isHideableGroupLabel(group, playlistGroupsAll)") &&
                mobile.contains("isHideableGroupLabel(group, allGroupTitles)")
        )
    }

    @Test
    fun `A6 install forget and refresh jobs are profile-stamped`() {
        listOf(
            "install" to vm.substringAfter("fun installFreeLineup(")
                .substringBefore("fun removeFreeLineup("),
            "forget" to vm.substringAfter("private fun forgetPlaylistRows(")
                .substringBefore("private fun activeProfileId("),
            "refresh" to vm.substringAfter("private suspend fun refreshPlaylistInBackground()")
                .substringBefore("private suspend fun importGuideInternal(")
        ).forEach { (job, body) ->
            assertTrue("$job captures the owning profile id", body.contains("activeProfileId()"))
            assertTrue("$job guards completion on the active profile", body.contains("activeProfileId() != ownerProfileId") || body.contains("activeProfileId() == ownerProfileId"))
        }
        assertTrue(
            "a profile switch clears pending undo and cancels install",
            vm.contains("installJob?.cancel()") && vm.contains("_pendingUndo.value = null")
        )
    }
}
