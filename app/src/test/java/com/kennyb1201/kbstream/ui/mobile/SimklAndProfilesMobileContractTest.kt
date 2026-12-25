package com.kennyb1201.kbstream.ui.mobile

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phases 2's rule for the two launch-path screens: one `FormFactor` branch in
 * each TV file, the phone layout in a tv-free file, and the same state holders
 * and gates behind both.
 *
 * Both screens carry a safety rule that a port can quietly lose - Simkl's
 * disconnect confirmation (and its absence on a kids profile), and the
 * profile picker's PIN / kids exit gates - so those are pinned here by name.
 */
class SimklAndProfilesMobileContractTest {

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun simklScreen(): String =
        source("com/kennyb1201/kbstream/ui/simkl/SimklConnectScreen.kt")

    private fun simklMobile(): String =
        source("com/kennyb1201/kbstream/ui/mobile/SimklConnectScreenMobile.kt")

    private fun simklDisconnectCopy(): String =
        source("com/kennyb1201/kbstream/ui/simkl/SimklDisconnectCopy.kt")

    private fun pickerScreen(): String =
        source("com/kennyb1201/kbstream/ui/profiles/ProfilePickerScreen.kt")

    private fun pickerMobile(): String =
        source("com/kennyb1201/kbstream/ui/mobile/ProfilePickerScreenMobile.kt")

    @Test
    fun `both screens dispatch on the form factor at their entry`() {
        val simkl = simklScreen()
        val simklDispatch = simkl.indexOf("if (!com.kennyb1201.kbstream.FormFactor.isTv)")
        val simklCall = simkl.indexOf("SimklConnectScreenMobile(")
        assertTrue("SimklConnectScreen must branch on FormFactor.isTv", simklDispatch >= 0)
        assertTrue(simklCall > simklDispatch)
        val simklBlock = simkl.substring(simklCall).substringBefore("val uiState")
        assertTrue(
            "the Simkl branch hands over the same callback and ViewModel",
            simklBlock.contains("onBack = onBack") && simklBlock.contains("vm = vm")
        )
        assertTrue(
            "the Simkl branch returns, so the TV page never composes on a phone",
            simklBlock.contains("return")
        )
        assertTrue(
            "the TV Simkl page is still the panel it was",
            simkl.substringAfter("val uiState").contains("DisconnectConfirmDialog(")
        )

        val picker = pickerScreen()
        val pickerDispatch = picker.indexOf("if (!com.kennyb1201.kbstream.FormFactor.isTv)")
        val pickerCall = picker.indexOf("ProfilePickerScreenMobile(")
        assertTrue("ProfilePickerScreen must branch on FormFactor.isTv", pickerDispatch >= 0)
        assertTrue(pickerCall > pickerDispatch)
        val pickerBlock = picker.substring(pickerCall).substringBefore("val pickerContext")
        assertTrue(
            "the picker branch hands over both navigation callbacks",
            pickerBlock.contains("onSelect = onSelect") &&
                pickerBlock.contains("onManage = onManage")
        )
        assertTrue(
            "the picker branch returns, so the TV page never composes on a phone",
            pickerBlock.contains("return")
        )
        assertTrue(
            "the TV picker still wraps tiles into rows of five",
            picker.substringAfter("val pickerContext").contains("PROFILES_PER_ROW")
        )
    }

    @Test
    fun `both mobile screens are built on the touch twins and the mobile theme`() {
        listOf("Simkl" to simklMobile(), "Profiles" to pickerMobile())
            .forEach { (name, mobile) ->
                assertTrue("$name must apply MobileTheme", mobile.contains("MobileTheme {"))
                assertTrue(
                    "$name must use the touch button and dialog plate",
                    mobile.contains("ui.components.touch.KBButton") &&
                        mobile.contains("ui.components.touch.KBDialogPanel")
                )
                assertFalse(
                    "$name must not import a tv-material3 widget",
                    mobile.contains("import androidx.tv.material3.")
                )
            }
        assertTrue(
            "the PIN fields are the touch text field",
            pickerMobile().contains("ui.components.touch.KBTextField")
        )
    }

    @Test
    fun `the mobile Simkl page drives the tv view model`() {
        val mobile = simklMobile()
        listOf(
            "vm.uiState",
            "vm::generateCode",
            "vm::refreshSimklNow",
            "vm.disconnect()",
            "uiState.isConnected",
            "uiState.accountName",
            "uiState.watchedCounts",
            "uiState.verificationUrl",
            "uiState.userCode",
            "uiState.statusMessage",
            "uiState.errorMessage",
            "uiState.isLoadingWatching"
        ).forEach { read ->
            assertTrue("mobile Simkl must use $read", mobile.contains(read))
        }
        assertTrue(
            "the code is shown as a code, with its own label",
            mobile.contains("R.string.simkl_code_label") &&
                mobile.contains("style = MaterialTheme.typography.displaySmall")
        )
    }

    @Test
    fun `the Simkl disconnect keeps both safety rules`() {
        val mobile = simklMobile()
        // Revised by spec 2026-11-16 (kids-profile reconnect/disconnect F1/F2):
        // the button IS drawn on a kids profile now, and the parent PIN - not the
        // absence of the control - is what makes it a parent's action. The old pin
        // here asserted the opposite rule.
        assertTrue(
            "a kids profile gets both controls, and the PIN comes first",
            mobile.contains("kidsMaxAge != null") &&
                mobile.contains("vm.requestDisconnect()") &&
                mobile.contains("if (uiState.isLegacySession)")
        )
        assertFalse(
            "the blanket kids-profile exclusion is gone",
            mobile.contains("if (!kidsProfile)")
        )
        assertTrue(
            "the press opens a confirmation, never the disconnect itself",
            mobile.contains("showDisconnectConfirm = true") &&
                mobile.contains("Dialog(onDismissRequest = { showDisconnectConfirm = false })")
        )
        // Re-pointed by spec 2026-11-16 (phone dialog F3): the body moved into
        // SimklDisconnectCopy and is now per session. What is pinned here is the
        // C4/D1 half, which is identical in both variants.
        assertTrue(
            "the dialog states the body through the rule, not a paragraph of its own",
            mobile.contains("text = stringResource(SimklDisconnectCopy.bodyRes(uiState.isLegacySession))")
        )
        assertTrue(
            "and the rule says what SURVIVES the unlink, because nothing local is " +
                "wiped any more (playback spec C4/D1)",
            // The source is flattened, so a literal split across two `+` pieces is
            // read in halves: the keywords are what this pin is about.
            simklDisconnectCopy().contains("watch history") &&
                simklDisconnectCopy().contains("stay here")
        )
        assertFalse(
            "the wipe promise is gone, and no confirmation may name one",
            mobile.contains("clears every")
        )
        assertTrue(
            "only the confirm calls the view model",
            mobile.contains("vm.disconnect()")
        )
    }

    @Test
    fun `the mobile picker keeps the enter and exit gates`() {
        val mobile = pickerMobile()
        assertTrue(
            "selection uses the shared ordering helper: exit gate first, then destination PIN",
            mobile.contains("KidsGate.selectionSteps(active, profile)") &&
                mobile.contains("KidsGate.SelectionStep.EXIT_GATE") &&
                mobile.contains("KidsGate.SelectionStep.DESTINATION_PIN")
        )
        assertTrue(
            "a profile with its own PIN asks for THAT PIN (throttled, off UI thread)",
            mobile.contains("KidsGate.attemptProfilePin(pinProfile, pinEntry)") &&
                mobile.contains("withContext(Dispatchers.Default)")
        )
        assertTrue(
            "four digits verify themselves, and a wrong one clears the entry",
            mobile.contains("if (pinEntry.length == 4 && !pinBusy)") &&
                mobile.contains("pinError = true") &&
                mobile.contains("pinEntry = \"\"")
        )
        assertTrue(
            "leaving a gated kids profile asks first",
            mobile.contains("KidsGate.leavingNeedsPin(active)") &&
                mobile.contains("openExitGate(ExitGateAction.Switch(profile))")
        )
        assertTrue(
            "the exit gate accepts the parent PIN and never fails open",
            mobile.contains("KidsGate.hasCredential(active)") &&
                mobile.contains("KidsGate.attemptPin(gateProfile, exitGateEntry)")
        )
        assertTrue(
            "a kids session cannot mint the first parent PIN (B1)",
            mobile.contains("KidsGate.mayCreateParentPin(active)") &&
                mobile.contains("R.string.profile_edit_parent_pin_needed") &&
                mobile.contains("KidsTimeGuard.setParentPin(exitGateNew)")
        )
        assertTrue(
            "MANAGE sits in the same grid and is gated the same way",
            mobile.contains("R.string.profile_picker_manage") &&
                mobile.contains("ExitGateAction.Manage")
        )
    }

    @Test
    fun `the mobile picker draws the same avatars`() {
        val mobile = pickerMobile()
        val avatar = source("com/kennyb1201/kbstream/ui/components/touch/ProfileAvatar.kt")
        assertTrue(
            "a custom avatar is drawn first by the shared avatar token",
            mobile.contains("KBProfileAvatar(") &&
                avatar.contains("customAvatarUrl != null && !avatarFailed -> AsyncImage(")
        )
        assertTrue(
            "a generic avatar keeps the palette and the initial",
            avatar.contains("ProfileManager.AVATAR_COLORS[") &&
                avatar.contains("name.take(1).uppercase()")
        )
        assertTrue(
            "the selected profile keeps its light ring, handed to the shared avatar",
            mobile.contains("ringWidth = if (selected) 3.dp else 0.dp")
        )
    }
}
