package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Profiles improvements (Batches A-H): pure rules plus source/resource pins for
 * the gates, ordering, sync safety, editor transactions, copy and diagnostics.
 */
class ProfilesImprovementsContractTest {

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun resource(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/res/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("resource missing: $relative")
    }

    // ── A: PIN / kids escape trio ──────────────────────────────────────────

    @Test
    fun `A1-A2 selection steps put exit gate before destination PIN and cover active PIN`() {
        val picker = source("ui/profiles/ProfilePickerScreen.kt")
        val mobile = source("ui/mobile/ProfilePickerScreenMobile.kt")
        listOf(picker, mobile).forEach { src ->
            assertTrue(src.contains("KidsGate.selectionSteps(active, profile)"))
            assertTrue(src.contains("KidsGate.SelectionStep.EXIT_GATE"))
            assertTrue(src.contains("KidsGate.SelectionStep.DESTINATION_PIN"))
            assertTrue(src.contains("KidsGate.attemptProfilePin(pinProfile, pinEntry)"))
        }
        val gate = source("data/sync/KidsGate.kt")
        assertTrue(gate.contains("lockedSelf = target.id == active?.id && timeLocked(active)"))
        assertTrue(gate.contains("if (leaving || lockedSelf) steps += SelectionStep.EXIT_GATE"))
        assertTrue(gate.contains("if (ProfileManager.hasPin(target)) steps += SelectionStep.DESTINATION_PIN"))
    }

    @Test
    fun `A3 PIN clear removes the vault entry in the same operation and reports failure`() {
        val vault = source("data/security/PinVault.kt")
        val manager = source("data/sync/ProfileManager.kt")
        assertTrue(vault.contains("fun clearProfileHash"))
        assertTrue(vault.contains("setProfileHash(context, profileId, null)"))
        val pinBlock = manager.substringAfter("fun setPin(").substringBefore("fun setKidsMaxAge(")
        assertTrue(pinBlock.contains("PinVault.clearProfileHash(context, profileId)"))
        assertTrue(pinBlock.contains("PinVault.setProfileHash(context, profileId, newHash)"))
        assertTrue(pinBlock.contains("return false"))
    }

    // ── B: gates, throttle, weak PIN ───────────────────────────────────────

    @Test
    fun `B1 only an adult session may create the first parent PIN`() {
        val gate = source("data/sync/KidsGate.kt")
        assertTrue(gate.contains("fun mayCreateParentPin(active: ProfileManager.Profile?): Boolean"))
        assertTrue(gate.contains("active == null || !isKids(active)"))
        assertTrue(
            source("ui/profiles/ProfileEditScreen.kt")
                .contains("!KidsGate.mayCreateParentPin(ProfileManager.activeProfile.value)")
        )
        assertTrue(
            source("ui/mobile/ProfileEditScreenMobile.kt")
                .contains("!KidsGate.mayCreateParentPin(ProfileManager.activeProfile.value)")
        )
    }

    @Test
    fun `B2-B3 throttle has free attempts, growing delay, no hard lock and UI verifies off thread`() {
        val throttle = PinDelayThrottle(freeAttempts = 3, baseDelayMs = 5_000L, maxDelayMs = 60_000L)
        assertEquals(0L, throttle.registerFailure(0L))
        assertEquals(0L, throttle.registerFailure(1L))
        assertEquals(0L, throttle.registerFailure(2L))
        assertEquals(5_000L, throttle.registerFailure(10L))
        assertEquals(10_000L, throttle.registerFailure(20L))
        assertEquals(20_000L, throttle.registerFailure(30L))
        assertEquals(40_000L, throttle.registerFailure(40L))
        assertEquals(60_000L, throttle.registerFailure(50L))
        assertEquals(60_000L, throttle.registerFailure(60L))
        assertEquals(60_000L, throttle.remainingMs(60L))
        assertEquals(0L, throttle.remainingMs(120_001L))
        throttle.registerSuccess()
        assertEquals(0L, throttle.registerFailure(200_000L))
        assertTrue(source("data/sync/KidsGate.kt").contains("fun attemptPin("))
        assertTrue(source("data/sync/KidsGate.kt").contains("fun attemptProfilePin("))
        assertTrue(
            source("ui/profiles/ProfilePickerScreen.kt").contains("withContext(Dispatchers.Default)")
        )
        assertTrue(
            source("ui/mobile/ProfilePickerScreenMobile.kt").contains("withContext(Dispatchers.Default)")
        )
    }

    @Test
    fun `B4-B6 parent reset and remove, explicit profile remove, weak floor`() {
        assertTrue(PinRules.isWeak("1111"))
        assertTrue(PinRules.isWeak("1234"))
        assertTrue(PinRules.isWeak("4321"))
        assertTrue(PinRules.isWeak("9012"))
        assertFalse(PinRules.isWeak("2468"))
        assertFalse(PinRules.isWeak("2580"))
        assertTrue(PinRules.blankNewWouldStripLock(true, "", "", "2468"))
        assertFalse(PinRules.blankNewWouldStripLock(true, "1470", "", ""))
        assertTrue(ProfileManager.isAcceptableNewPin("2468"))
        assertFalse(ProfileManager.isAcceptableNewPin("1234"))
        val prompt = source("ui/profiles/ParentPinPrompt.kt")
        assertTrue(prompt.contains("REMOVE"))
        assertTrue(prompt.contains("removing -> ParentPinPromptSpec("))
        assertTrue(prompt.contains("writePin(null)") && prompt.contains("KidsTimeGuard.setParentPin(it)"))
        listOf(
            source("ui/profiles/ProfileEditScreen.kt"),
            source("ui/mobile/ProfileEditScreenMobile.kt")
        ).forEach { editor ->
            assertTrue(editor.contains("R.string.profile_edit_remove_pin"))
            assertTrue(editor.contains("R.string.profile_edit_reset_pin"))
            assertTrue(editor.contains("R.string.profile_edit_remove_parent_pin"))
            assertTrue(editor.contains("parentResetProfilePin"))
            assertTrue(editor.contains("endingBlankWithCurrent"))
        }
    }

    // ── C: sync correctness ─────────────────────────────────────────────────

    @Test
    fun `C1-C3 changed-only stamping, deterministic tiebreak and one manager lock`() {
        val manager = source("data/sync/ProfileManager.kt")
        assertTrue(manager.contains("val changedIds = profiles"))
        assertTrue(manager.contains("profiles.filter { it.id in changedIds }.forEach"))
        assertTrue(manager.contains("ProfileMergeRules.winnerForRecords("))
        assertTrue(manager.contains("synchronized(this)"))
        assertTrue(manager.contains("@Synchronized"))
        val epoch = 10_000_000L
        assertEquals(
            ProfileMergeRules.TAKE_REMOTE,
            ProfileMergeRules.winnerForRecords(5L, "a", 5L, "b")
        )
        assertEquals(
            ProfileMergeRules.KEEP_LOCAL,
            ProfileMergeRules.winnerForRecords(5L, "b", 5L, "a")
        )
        assertEquals(epoch, ProfileStampRules.sanitize(epoch + 3_600_000L, epoch))
        assertEquals(epoch - 1L, ProfileStampRules.sanitize(epoch - 1L, epoch))
        assertEquals(0L, ProfileStampRules.sanitize(-5L, epoch))
    }

    @Test
    fun `C4-C6 atomic save, stale-form honesty and unsaved guard`() {
        val manager = source("data/sync/ProfileManager.kt")
        assertTrue(manager.contains("fun profileTransaction(context: Context, block: () -> Unit): Boolean"))
        assertTrue(manager.contains("fun abortProfileTransaction()"))
        assertTrue(manager.contains("fun profileStamp(context: Context, profileId: String): Long"))
        listOf(
            source("ui/profiles/ProfileEditScreen.kt"),
            source("ui/mobile/ProfileEditScreenMobile.kt")
        ).forEach { editor ->
            assertTrue(editor.contains("ProfileManager.profileTransaction(context)"))
            assertTrue(editor.contains("ProfileManager.abortProfileTransaction()"))
            assertTrue(editor.contains("R.string.profile_edit_unsaved_changes"))
            assertTrue(editor.contains("R.string.profile_edit_stale_changed"))
            assertTrue(editor.contains("showUnsavedDialog"))
        }
    }

    // ── D: delete semantics and purge parity ────────────────────────────────

    @Test
    fun `D1-D5 last profile guard, shared purge, tombstone expiry horizon`() {
        val manager = source("data/sync/ProfileManager.kt")
        assertTrue(manager.contains("if (current.size <= 1) return"))
        assertTrue(manager.contains("if (current.none { it.id == profileId }) return"))
        assertTrue(manager.contains("fun purgeDeletedProfileData("))
        assertTrue(manager.contains("TOMBSTONE_TTL_MS"))
        assertTrue(manager.contains("MERGE_STAMP_TTL_MS"))
        assertTrue(manager.contains("survivingIds.isEmpty()"))
        assertTrue(manager.contains("KEY_NO_ACTIVE"))
        assertTrue(manager.contains("lastSyncApplyResult"))
        assertTrue(source("data/addon/AddonManager.kt").contains("_installedAddons.value = emptyList()"))
        assertTrue(source("data/sync/SupabaseSync.kt").contains("fun launchLauncherClear("))
        val main = source("MainActivity.kt")
        assertTrue(main.contains("Screen.ProfilePicker()"))
    }

    // ── E: TV geometry and focus ────────────────────────────────────────────

    @Test
    fun `E1-E5 editor wraps chips, dialogs focus, picker keys active tiles`() {
        val tv = source("ui/profiles/ProfileEditScreen.kt")
        assertTrue(tv.contains("FlowRow("))
        assertTrue(tv.contains("parentPinFieldRequester"))
        assertTrue(tv.contains("openKeyboardOnFocus = false"))
        val picker = source("ui/profiles/ProfilePickerScreen.kt")
        assertTrue(picker.contains("val landingProfile = profiles.firstOrNull { it.id == active?.id } ?: profiles.firstOrNull()"))
        assertTrue(picker.contains("key(tile.key)"))
        assertTrue(picker.contains("focusRequester = pinFieldRequester"))
        assertTrue(picker.contains("restoreGateFocus()"))
        assertTrue(
            source("ui/mobile/ProfilePickerScreenMobile.kt").contains("focusRequester(pinFieldRequester)")
        )
    }

    // ── F: copy and localization ────────────────────────────────────────────

    @Test
    fun `F1-F5 new copies exist in en es de ja with identical keys and no hardcoded bedroom labels`() {
        val newKeys = listOf(
            "profile_badge_selected", "profile_badge_kids", "profile_badge_pin",
            "profile_badge_guest", "profile_guest_honest", "profile_pin_incorrect",
            "profile_pin_current_incorrect", "profile_pin_invalid", "profile_pin_mismatch",
            "profile_pin_save_failed", "profile_pin_weak", "profile_bedtime_off",
            "profile_bedtime_midnight", "profile_bedtime_pm", "profile_bedtime_noon",
            "profile_bedtime_midnight_minutes", "profile_bedtime_pm_minutes",
            "profile_bedtime_noon_minutes", "profile_edit_minute_45",
            "profile_edit_remove_pin", "profile_edit_reset_pin",
            "profile_edit_remove_parent_pin", "profile_edit_remove_photo_confirm",
            "profile_edit_unsaved_changes", "profile_edit_discard",
            "profile_edit_keep_editing", "profile_edit_stale_changed",
            "profile_edit_stale_reload", "profile_edit_stale_overwrite",
            "profile_edit_name_too_long", "profile_edit_name_duplicate",
            "profile_edit_profile_limit", "profile_edit_avatar_https_only",
            "settings_whos_watching_scope"
        )
        val locales = listOf("values", "values-es", "values-de", "values-ja")
        val keysByLocale = locales.associateWith { locale ->
            Regex("<string name=\"([^\"]+)\">")
                .findAll(resource("$locale/strings.xml"))
                .map { it.groupValues[1] }
                .toSet()
        }
        val english = keysByLocale.getValue("values")
        locales.drop(1).forEach { locale ->
            assertEquals("FULL locale parity broken for $locale", english, keysByLocale.getValue(locale))
        }
        newKeys.forEach { key ->
            assertTrue("new F key missing: $key", key in english)
        }
        val tv = source("ui/profiles/ProfileEditScreen.kt")
        assertTrue(tv.contains("bedtimeChipLabelRes(h, minute)"))
        assertTrue(tv.contains("R.string.profile_guest_honest"))
        assertTrue(source("ui/mobile/ProfileEditScreenMobile.kt").contains("R.string.profile_guest_honest"))
        val picker = source("ui/profiles/ProfilePickerScreen.kt")
        assertTrue(picker.contains("mergeDescendants = true"))
        assertTrue(picker.contains("liveRegion = LiveRegionMode.Polite"))
    }

    // ── G: validation, order, avatar, badges, display truth, guest ──────────

    @Test
    fun `G1-G5 caps, avatar allowlist, order, noon and minute45 round-trip`() {
        assertEquals(20, ProfileLimits.MAX_PROFILES)
        assertEquals(40, ProfileLimits.MAX_NAME_LENGTH)
        val existing = listOf(ProfileManager.Profile(id = "a", name = "Alex"))
        assertEquals("Alex (2)", ProfileLimits.uniqueName("Alex", existing))
        assertEquals("https://example.com/a.png", AvatarRules.safeRemoteUrl("https://example.com/a.png"))
        assertNull(AvatarRules.safeRemoteUrl("http://example.com/a.png"))
        assertNull(AvatarRules.safeRemoteUrl("javascript:alert(1)"))
        assertNull(AvatarRules.safeRemoteUrl("https://user@example.com/a.png"))
        assertNotNull(AvatarRules.safeAvatarData("data:image/png;base64,AAAA"))
        assertNull(AvatarRules.safeAvatarData("data:text/html;base64,AAAA"))
        assertNull(AvatarRules.safeAvatarData("data:image/png;base64," + "A".repeat(300_001)))
        assertNull(AvatarRules.safeAvatarData(""))
        assertNotNull(AvatarRules.safeRemoteUrl("https://cdn.example.com/x.jpg"))
        assertFalse(AvatarRules.validProfileId(" "))
        assertTrue(AvatarRules.validProfileId("p-1"))
        // G5 noon and :45 round-trip through the shared chip domain.
        assertEquals(24, com.kennyb1201.kbstream.ui.profiles.BEDTIME_CHIP_NOON)
        assertEquals(
            com.kennyb1201.kbstream.ui.profiles.BEDTIME_CHIP_NOON,
            com.kennyb1201.kbstream.ui.profiles.bedtimeChipFor(12 * 60 + 45)
        )
        assertEquals(
            12 * 60 + 45,
            com.kennyb1201.kbstream.ui.profiles.bedtimeMinutesFor(
                com.kennyb1201.kbstream.ui.profiles.BEDTIME_CHIP_NOON, 45
            )
        )
        assertEquals(
            21 * 60 + 45,
            com.kennyb1201.kbstream.ui.profiles.bedtimeMinutesFor(
                com.kennyb1201.kbstream.ui.profiles.BEDTIME_CHIP_DEFAULT, 45
            )
        )
        assertTrue(
            source("ui/profiles/ProfileEditScreen.kt").contains("profiles.indexOfFirst { it.id == editing.id }")
        )
        assertTrue(source("ui/mobile/ProfileEditScreenMobile.kt").contains("moveProfile(editing, -1)"))
    }

    @Test
    fun `G7 guest remains a regular profile for history, trackers and sync`() {
        val sync = source("data/sync/SupabaseSync.kt")
        assertFalse("Guest must not be filtered out of sync", sync.contains("p.guest"))
        assertFalse("Guest must not be filtered out of sync", sync.contains("profile.guest"))
        val manager = source("data/sync/ProfileManager.kt")
        assertTrue(manager.contains("put(\"guest\", p.guest)"))
        assertTrue(manager.contains("guest = bool(\"guest\", default = false)"))
        assertTrue(manager.contains("fun setGuest(context: Context, profileId: String, guest: Boolean): Boolean"))
    }

    // ── H: diagnostics / sibling completeness ───────────────────────────────

    @Test
    fun `H2-H3 sibling seeding and profiles diagnostics line`() {
        val sync = source("data/sync/SupabaseSync.kt")
        assertTrue(sync.contains("H2: sibling completeness"))
        assertTrue(sync.contains("PrefsPayloadBuilder.KEY_DISPLAY_PREFS"))
        assertTrue(sync.contains("PrefsPayloadBuilder.KEY_HOME_ORDER"))
        assertTrue(sync.contains("PrefsPayloadBuilder.KEY_API_KEYS"))
        assertTrue(sync.contains("PrefsPayloadBuilder.KEY_ADDONS"))
        val diag = source("data/reporting/Diagnostics.kt")
        assertTrue(diag.contains("\"profiles: count=\${profiles.size}"))
        assertTrue(diag.contains("parentPin=\$parent"))
        assertTrue(diag.contains("lastSyncApply=\${ProfileManager.lastSyncApplyResult}"))
        assertTrue(diag.contains("profile/\${index + 1}=\${kindOf(p)}(pin=\$pin)"))
    }
}
