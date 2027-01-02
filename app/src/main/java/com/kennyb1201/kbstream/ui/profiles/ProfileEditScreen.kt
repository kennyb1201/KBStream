package com.kennyb1201.kbstream.ui.profiles

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.KidsGate
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.KidsTimeGuard
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.browse.landFocusOn
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.mobile.ProfileEditScreenMobile
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.KBPasteChip
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.components.decoderArbiter
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBFocusChip
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBFocusTile
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.kbPillPanel

private const val PLUS_GLYPH = "+"

// ── Bedtime chip domain ─────────────────────────────────────────────────
//
// The row and the stored value used to disagree about their units: the chips
// were PM hours 1..11 while the stored value is minutes-after-midnight, so a
// saved 9 PM (1260) loaded back as the chip value 21, which matches no chip.
// Re-saving from that state produced 9:00 AM, and KidsTimeGuard locks from the
// cutoff until 4 AM - so the profile went from locking 9 PM-4 AM to locking
// 9 AM-4 AM. Every conversion now goes through the two functions below, in one
// domain: the chip.
internal const val BEDTIME_CHIP_OFF = 0
internal const val BEDTIME_CHIP_MIDNIGHT = 12
internal const val BEDTIME_CHIP_NOON = 24
internal const val BEDTIME_CHIP_DEFAULT = 9

/** Stored minutes-after-midnight -> the chip the row shows as selected. */
internal fun bedtimeChipFor(minutes: Int): Int {
    // 0 is the "no bedtime" value, so it is also the Off chip.
    if (minutes <= 0) return BEDTIME_CHIP_OFF
    val hour = (minutes / 60) % 24
    return when (hour) {
        0 -> BEDTIME_CHIP_MIDNIGHT
        // G5: noon round-trips as noon instead of being rewritten to 9 PM.
        12 -> BEDTIME_CHIP_NOON
        // 1..11 AM are the same corruption as the 9 AM field report; they map
        // to their PM twin, which is what the parent originally chose.
        else -> hour % 12
    }
}

/** Chip + the profile's preserved minute -> stored minutes-after-midnight. */
internal fun bedtimeMinutesFor(chip: Int, minute: Int): Int = when (chip) {
    BEDTIME_CHIP_OFF -> 0
    // 24h, not 0: 0 is the Off value and cannot also mean midnight.
    BEDTIME_CHIP_MIDNIGHT -> 24 * 60 + minute.coerceIn(0, 59)
    BEDTIME_CHIP_NOON -> 12 * 60 + minute.coerceIn(0, 59)
    else -> (chip + 12) * 60 + minute.coerceIn(0, 59)
}

/** The row's labels, in the same domain [bedtimeChipFor] returns. */
internal fun bedtimeChipLabel(chip: Int): String = when (chip) {
    BEDTIME_CHIP_OFF -> "Off"
    BEDTIME_CHIP_MIDNIGHT -> "12 AM"
    BEDTIME_CHIP_NOON -> "Noon"
    else -> "$chip PM"
}

/** Localized (F1/F4) bedtime label that paints the stored minute too. */
@Composable
internal fun bedtimeChipLabelRes(chip: Int, minute: Int = 0): String {
    val m = minute.coerceIn(0, 59)
    return when (chip) {
        BEDTIME_CHIP_OFF -> stringResource(R.string.profile_bedtime_off)
        BEDTIME_CHIP_MIDNIGHT -> if (m == 0) {
            stringResource(R.string.profile_bedtime_midnight)
        } else {
            stringResource(R.string.profile_bedtime_midnight_minutes, m)
        }
        BEDTIME_CHIP_NOON -> if (m == 0) {
            stringResource(R.string.profile_bedtime_noon)
        } else {
            stringResource(R.string.profile_bedtime_noon_minutes, m)
        }
        else -> if (m == 0) {
            stringResource(R.string.profile_bedtime_pm, chip)
        } else {
            stringResource(R.string.profile_bedtime_pm_minutes, chip, m)
        }
    }
}

/**
 * Create/edit profiles: name field, custom uploaded avatar, 8 generic
 * avatar colors, delete. TV-first: D-pad through controls, on-screen
 * keyboard via KBTextField; opened from the picker's Manage tile or
 * Settings → Profiles (manage-mode chip row picks the target profile).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditScreen(
    editingProfileId: String? = null,
    // The phone's header arrow: a CANCEL that pops exactly as system back does
    // (no save, no onDone). The TV page draws no back control.
    onBack: () -> Unit,
    onDone: () -> Unit
) {
    // The phone entry: the same profile writes, PIN validation and parent-PIN
    // gates, laid out as a touch form. One branch; the TV page below is
    // unchanged (see ProfileEditScreenMobile).
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        ProfileEditScreenMobile(
            editingProfileId = editingProfileId,
            onBack = onBack,
            onDone = onDone
        )
        return
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val feedback = rememberKBFeedback()
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()

    // Manage mode: when opened with a null id (Settings entry point or the
    // picker's Manage tile), an internal chip row switches between editing
    // an existing profile and creating a new one. With no profiles yet the
    // screen stays the plain "New profile" form.
    var effectiveEditId by remember(editingProfileId) {
        mutableStateOf<String?>(editingProfileId)
    }
    val editing = profiles.firstOrNull { it.id == effectiveEditId }

    var name by remember(effectiveEditId) {
        mutableStateOf(editing?.name.orEmpty())
    }
    var avatarIndex by remember(effectiveEditId) {
        mutableStateOf(editing?.avatarIndex ?: 0)
    }
    // Picked-but-not-yet-saved avatar (file:// cache URL). Rendered
    // immediately; bound to the profile on Save via finalizeAvatar().
    var pendingAvatarUrl by remember(effectiveEditId) {
        mutableStateOf<String?>(null)
    }
    // Manually typed remote avatar URL (https://…). Takes precedence on save.
    var avatarUrlInput by remember(effectiveEditId) {
        mutableStateOf("")
    }
    // PIN state: current entry (for changing an existing PIN), new PIN, and
    // a confirm step. Blank everywhere = no PIN. Saved with the profile.
    var currentPinInput by remember(effectiveEditId) { mutableStateOf("") }
    var newPinInput by remember(effectiveEditId) { mutableStateOf("") }
    var confirmPinInput by remember(effectiveEditId) { mutableStateOf("") }
    // Kids Mode: on/off toggle plus the chosen rating ceiling. The stored
    // value only ever carries one of the three legal ceilings (PG-13 / PG
    // / G "or lower"); OFF is null on the profile.
    var kidsModeOn by remember(effectiveEditId) {
        mutableStateOf(editing?.kidsMaxAge != null)
    }
    var kidsLevel by remember(effectiveEditId) {
        mutableStateOf(
            editing?.kidsMaxAge.let(KidsMode::normalize)
                ?: ProfileManager.KIDS_DEFAULT_MAX_AGE
        )
    }
    // Guest profile: Home leads with a fixed set of built-in TMDB rails so
    // the profile needs no add-ons. Independent of Kids Mode (a profile can
    // be a kids profile, a guest profile, both, or neither).
    var guestProfile by remember(effectiveEditId) {
        mutableStateOf(editing?.guest ?: false)
    }
    // Kids Mode option toggles (each only read when kids mode is on).
    var kidsHideAddons by remember(effectiveEditId) {
        mutableStateOf(editing?.kidsHideAddons ?: true)
    }
    var kidsLockLiveTv by remember(effectiveEditId) {
        mutableStateOf(editing?.kidsLockLiveTv ?: true)
    }
    var kidsRequirePinToExit by remember(effectiveEditId) {
        mutableStateOf(editing?.kidsRequirePinToExit ?: false)
    }
    //
    // Stored and edited in MINUTES (spec audit 2026-11-18, Settings M3). This
    // held whole hours, seeded as `minutes / 60`: a 30-minute limit set on the
    // phone came in as 0 = Off, and a 90-minute one as 1h - so saving any other
    // Kids setting quietly LOOSENED the limit, or removed it entirely. The chip
    // row now writes minutes itself; the seed is the stored value untouched.
    var kidsDailyLimitMinutes by remember(effectiveEditId) {
        mutableIntStateOf(editing?.kidsDailyLimitMinutes ?: 0)
    }
    var kidsBedtime by remember(effectiveEditId) {
        // Chip domain (see bedtimeChipFor): 0 = Off, 1..11 = 1 PM..11 PM,
        // 12 = 12 AM. "Off" still needs an hour to fall back on when the row is
        // turned on, so it starts at the 9 PM default.
        val mins = editing?.kidsBedtimeMinutes ?: 0
        mutableStateOf(
            bedtimeChipFor(mins).takeIf { it != BEDTIME_CHIP_OFF }
                ?: BEDTIME_CHIP_DEFAULT
        )
    }
    var kidsBedtimeMinute by remember(effectiveEditId) {
        val mins = editing?.kidsBedtimeMinutes ?: 0
        mutableStateOf(if (mins == 0) 0 else mins % 60)
    }
    var kidsBedtimeOn by remember(effectiveEditId) {
        mutableStateOf((editing?.kidsBedtimeMinutes ?: 0) > 0)
    }
    // The app-level PARENT PIN (see [KidsTimeGuard.setParentPin]), managed here
    // beside the locks it unlocks - and the credential that gates every
    // protective action the editor can take (audit C2/C3/C5/M6/M7).
    //
    // `parentPinPrompt` is true while the dialog is up; `parentPinPromptGated`
    // says the prompt is standing in FRONT of an action (backing out refuses it)
    // rather than being the Parent PIN row's own set/change panel;
    // `parentPinPromptWhy` is the one-line reason shown under the heading; and
    // `parentPinAfterVerify` is the action that runs once the PIN is accepted -
    // the save, the delete, or the switch to another profile's editor.
    var parentPinPrompt by remember(effectiveEditId) { mutableStateOf(false) }
    var parentPinPromptGated by remember(effectiveEditId) { mutableStateOf(false) }
    var parentPinPromptRemoving by remember(effectiveEditId) { mutableStateOf(false) }
    var parentPinPromptWhy by remember(effectiveEditId) { mutableStateOf<String?>(null) }
    var parentPinAfterVerify by remember(effectiveEditId) {
        mutableStateOf<(() -> Unit)?>(null)
    }
    // Whose own PIN may answer the prompt: the profile being edited, unless the
    // action targets ANOTHER one (the manage-mode chip row, which opens another
    // profile's editor - M7). Null means "the profile on screen".
    var parentPinGateTarget by remember(effectiveEditId) {
        mutableStateOf<ProfileManager.Profile?>(null)
    }
    var parentPinBusy by remember(effectiveEditId) { mutableStateOf(false) }
    var parentPinCurrent by remember(effectiveEditId) { mutableStateOf("") }
    var parentPinNew by remember(effectiveEditId) { mutableStateOf("") }
    var parentPinConfirm by remember(effectiveEditId) { mutableStateOf("") }
    var parentPinError by remember(effectiveEditId) { mutableStateOf<String?>(null) }
    // One verification per editor session (see [ParentPinSession]): the three
    // prompts the field report had for one change become one.
    val parentPinSession = rememberParentPinSession(effectiveEditId)
    // Bumped whenever the parent PIN is written, so the row's own label re-reads
    // it: KidsTimeGuard reads the prefs file directly and is not observable
    // state, so a remember keyed on nothing would keep saying "SET".
    var parentPinRevision by remember(effectiveEditId) { mutableStateOf(0) }
    val parentPinFieldRequester = remember { FocusRequester() }
    // B1 (release-readiness audit, 2026-11-10): the profile DELETE arm.
    //
    // The row is destructive and unrecoverable - it closes the scoped DB
    // handles, tombstones + syncs the deletion, drops tag ownership, deletes
    // every download and the guide and wipes the namespace - yet the press used
    // to do it outright, with the parent PIN as its only gate. That gate is a
    // CREDENTIAL check, not a confirmation: an adult deleting an adult profile
    // has no PIN to answer, so one D-pad tap destroyed a profile with no undo.
    // Every other destructive row in the app asks first (backup import,
    // Clear Continue Watching, CLEAR EYE BADGES); this one now does too, and the
    // PIN gate still runs after it when the target needs one.
    var deleteTarget by remember(effectiveEditId) {
        mutableStateOf<ProfileManager.Profile?>(null)
    }
    // Tracks whether the custom photo is in effect; selecting a color tile
    // flips this off so a color choice actually replaces the photo on save.
    var useCustomAvatar by remember(effectiveEditId) {
        mutableStateOf(editing?.customAvatarUrl != null || editing?.avatarData != null)
    }
    // B6: removing a PIN is explicit, never a side effect of a blank new field.
    var removePinRequested by remember(effectiveEditId) { mutableStateOf(false) }
    // B4: parent-authorized reset of a profile PIN (old PIN not required).
    var parentResetProfilePin by remember(effectiveEditId) { mutableStateOf(false) }
    // B5: explicit parent-PIN removal.
    var removeParentPinRequested by remember(effectiveEditId) { mutableStateOf(false) }
    // G5: Remove Photo confirms inside the cancelable form.
    var removePhotoConfirm by remember(effectiveEditId) { mutableStateOf(false) }
    // C5: stale form / unsaved changes.
    var stalePrompt by remember(effectiveEditId) { mutableStateOf(false) }
    var overwriteStale by remember(effectiveEditId) { mutableStateOf(false) }
    var saveBusy by remember(effectiveEditId) { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var loadedStamp by remember(effectiveEditId) {
        mutableStateOf(editing?.let { ProfileManager.profileStamp(context, it.id) } ?: 0L)
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pendingAvatarUrl = ProfileManager.importAvatarImage(context, uri)
            avatarUrlInput = ""
            useCustomAvatar = true
        }
    }

    val nameRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { nameRequester.requestFocus() }

    val shownCustomUrl = when {
        avatarUrlInput.isNotBlank() -> avatarUrlInput.trim()
        useCustomAvatar -> pendingAvatarUrl ?: editing?.customAvatarUrl ?: editing?.avatarData
        else -> null
    }
    // Register before AsyncImage composes so the bounded avatar lane sees it.
    decoderArbiter.noteAvatarUrl(shownCustomUrl)
    var customAvatarFailed by remember(shownCustomUrl) { mutableStateOf(false) }

    // C6: unsaved changes guard (TV Back and phone header arrow).
    val formSnapshot = listOf(
        name, avatarIndex.toString(), pendingAvatarUrl.orEmpty(), avatarUrlInput,
        currentPinInput, newPinInput, confirmPinInput, kidsModeOn.toString(),
        kidsLevel.toString(), guestProfile.toString(), kidsHideAddons.toString(),
        kidsLockLiveTv.toString(), kidsRequirePinToExit.toString(),
        kidsDailyLimitMinutes.toString(), kidsBedtime.toString(),
        kidsBedtimeMinute.toString(), kidsBedtimeOn.toString(),
        removePinRequested.toString(), useCustomAvatar.toString()
    ).joinToString("|")
    var baselineSnapshot by remember(effectiveEditId) {
        mutableStateOf(profileBaseline(editing))
    }
    val formDirty = formSnapshot != baselineSnapshot
    BackHandler(enabled = !parentPinPrompt && deleteTarget == null && !showUnsavedDialog) {
        if (formDirty) showUnsavedDialog = true else onBack()
    }

    // F1: localized PIN error copy, preserving the bare seconds suffix.
    fun localizePinMessage(message: String): String {
        val base = message.substringBefore(" (")
        val suffix = message.substringAfter(" (", "").let {
            if (it.isNotEmpty()) " ($it" else ""
        }
        val res = when (base) {
            PARENT_PIN_INCORRECT -> R.string.profile_pin_incorrect
            PARENT_PIN_CURRENT_INCORRECT -> R.string.profile_pin_current_incorrect
            PARENT_PIN_INVALID -> R.string.profile_pin_invalid
            PARENT_PIN_MISMATCH -> R.string.profile_pin_mismatch
            PARENT_PIN_SAVE_FAILED -> R.string.profile_pin_save_failed
            else -> null
        }
        return if (res != null) kbResources.getString(res) + suffix else message
    }

    // Closing the parent-PIN prompt. `refused` is the GATED case: the editor
    // asked for a credential because a protective action was about to happen
    // without one, and the parent backed out - so the action is refused outright
    // rather than applied with its protection quietly dropped (see the gates).
    val closeParentPinPrompt: (Boolean) -> Unit = { refused ->
        val wasGated = parentPinPromptGated
        parentPinPrompt = false
        parentPinPromptGated = false
        parentPinPromptRemoving = false
        parentPinPromptWhy = null
        parentPinAfterVerify = null
        parentPinCurrent = ""
        parentPinNew = ""
        parentPinConfirm = ""
        parentPinError = null
        if (refused && wasGated) {
            feedback.show(
                text = kbResources.getString(R.string.profile_edit_parent_pin_needed),
                isError = true
            )
        }
    }

    // Raising the prompt for a GATED action. The action runs only after the PIN
    // is accepted ([parentPinAfterVerify]), and `why` is what the parent reads.
    val gateWithParentPin: (String, ProfileManager.Profile?, () -> Unit) -> Unit =
        gate@{ why, target, action ->
            // B1: a kids session can never mint the first parent PIN.
            if (!KidsGate.hasCredential(target) &&
                !KidsGate.mayCreateParentPin(ProfileManager.activeProfile.value)
            ) {
                feedback.show(
                    text = kbResources.getString(R.string.profile_edit_parent_pin_needed),
                    isError = true
                )
                return@gate
            }
            // Already verified in this sitting: the action runs. Otherwise the
            // prompt is raised for it, and only for it.
            parentPinSession.gate(action = action) { gated ->
                parentPinPromptGated = true
                parentPinPromptWhy = why
                parentPinGateTarget = target
                parentPinAfterVerify = gated
                parentPinPrompt = true
            }
        }

    // The delete itself, run from the confirmation dialog below (never from the
    // row's own press), through the same parent-PIN gate it always had: C3 -
    // deleting a profile is a parental act whenever the target carries a PIN of
    // its own, the target IS the sandbox, or a kid is holding the remote.
    val deleteProfile: (ProfileManager.Profile) -> Unit = { target ->
        if (KidsGate.deleteNeedsPin(target, ProfileManager.activeProfile.value)) {
            gateWithParentPin(
                kbResources.getString(R.string.profile_edit_required_delete),
                target
            ) {
                ProfileManager.delete(context, target.id)
                onDone()
            }
        } else {
            ProfileManager.delete(context, target.id)
            onDone()
        }
    }

    // The save itself, as its own lambda rather than inline in the SAVE button:
    // the parent-PIN prompt has to run it too, once the PIN it asked for is set.
    // The labelled return is the validation's early exit - on failure the screen
    // stays open so the entry can be corrected.
    val saveProfile: () -> Unit = save@{
        if (saveBusy) return@save
        val editingNow = editing
        val creatingNew = effectiveEditId == null
        // C5: a profile deleted under an open editor never mints a replacement.
        if (!creatingNew && editingNow == null) {
            feedback.show(
                text = kbResources.getString(R.string.profile_edit_stale_changed),
                isError = true
            )
            return@save
        }
        val pinChanged = newPinInput.isNotBlank() || confirmPinInput.isNotBlank()
        val endingBlankWithCurrent = newPinInput.isBlank() && confirmPinInput.isBlank() &&
            currentPinInput.isNotBlank() && !removePinRequested
        if (endingBlankWithCurrent) {
            // B6: a blank new field with the current PIN filled no longer strips
            // the lock; removal must be the explicit REMOVE PIN action.
            feedback.show(
                text = kbResources.getString(R.string.profile_edit_new_pin_invalid),
                isError = true
            )
            return@save
        }
        val wantsClear = removePinRequested && editingNow?.pinHash != null
        if (removePinRequested && pinChanged) {
            feedback.show(
                text = kbResources.getString(R.string.profile_edit_pins_mismatch),
                isError = true
            )
            return@save
        }
        val hasExistingPin = editingNow?.pinHash != null
        val parentAuthorized = parentPinSession.verified || parentResetProfilePin
        val newPinOk = !pinChanged ||
            (ProfileManager.isAcceptableNewPin(newPinInput) && newPinInput == confirmPinInput)
        if (!newPinOk) {
            feedback.show(
                text = when {
                    newPinInput != confirmPinInput -> kbResources.getString(
                        R.string.profile_edit_pins_mismatch
                    )
                    !ProfileManager.isValidPin(newPinInput) -> kbResources.getString(
                        R.string.profile_edit_new_pin_invalid
                    )
                    else -> kbResources.getString(R.string.profile_pin_weak)
                },
                isError = true
            )
            return@save
        }
        val typedUrlInput = avatarUrlInput.trim()
        if (typedUrlInput.isNotBlank() && !typedUrlInput.startsWith("https://")) {
            feedback.show(
                text = kbResources.getString(R.string.profile_edit_avatar_https_only),
                isError = true
            )
            return@save
        }
        val typedUrl = typedUrlInput.takeIf { it.isNotBlank() }
        val nameNow = name
        val avatarIndexNow = avatarIndex
        val currentPinNow = currentPinInput
        val newPinNow = newPinInput
        val pendingAvatarNow = pendingAvatarUrl
        val clearPhoto = !useCustomAvatar &&
            (editingNow?.customAvatarUrl != null || editingNow?.avatarData != null)
        val guestNow = guestProfile
        val kidsModeNow = kidsModeOn
        val kidsLevelNow = kidsLevel
        val hideAddonsNow = kidsHideAddons
        val lockLiveTvNow = kidsLockLiveTv
        val requirePinNow = kidsRequirePinToExit
        val dailyNow = kidsDailyLimitMinutes
        val bedtimeNow = if (kidsBedtimeOn) {
            bedtimeMinutesFor(kidsBedtime, kidsBedtimeMinute)
        } else 0
        val existingId = editingNow?.id
        val hadPin = hasExistingPin
        val existingProfile = editingNow

        scope.launch {
            saveBusy = true
            // B3/H1: PBKDF2 verification runs off the UI thread.
            val currentOk = if (!hadPin || parentAuthorized) {
                true
            } else {
                withContext(Dispatchers.Default) {
                    ProfileManager.verifyPin(requireNotNull(existingProfile), currentPinNow)
                }
            }
            if (!currentOk) {
                saveBusy = false
                feedback.show(
                    text = kbResources.getString(R.string.profile_edit_current_pin_incorrect),
                    isError = true
                )
                return@launch
            }
            // C5: detect a sibling edit that landed while this form was open.
            val stampNow = withContext(Dispatchers.IO) {
                existingId?.let { ProfileManager.profileStamp(context, it) } ?: 0L
            }
            if (existingId != null && !overwriteStale && stampNow != loadedStamp) {
                saveBusy = false
                stalePrompt = true
                return@launch
            }
            // C4/H1: one atomic transaction, all field writes off the UI thread.
            val ok = withContext(Dispatchers.IO) {
                ProfileManager.profileTransaction(context) {
                    var targetId: String? = existingId
                    if (existingProfile == null) {
                        val created = ProfileManager.createAndMigrateLegacy(
                            context, nameNow, avatarIndexNow
                        )
                        if (created == null) {
                            ProfileManager.abortProfileTransaction()
                            return@profileTransaction
                        }
                        targetId = created.id
                    } else {
                        if (!ProfileManager.rename(
                                context, existingProfile.id, nameNow, avatarIndexNow
                            )
                        ) {
                            ProfileManager.abortProfileTransaction()
                            return@profileTransaction
                        }
                    }
                    val id = targetId ?: return@profileTransaction
                    if (clearPhoto && !ProfileManager.setCustomAvatar(context, id, null)) {
                        ProfileManager.abortProfileTransaction()
                        return@profileTransaction
                    }
                    val avatarOk = when {
                        typedUrl != null -> ProfileManager.finalizeAvatar(context, id, typedUrl)
                        pendingAvatarNow != null ->
                            ProfileManager.finalizeAvatar(context, id, pendingAvatarNow)
                        else -> true
                    }
                    if (!avatarOk) {
                        ProfileManager.abortProfileTransaction()
                        return@profileTransaction
                    }
                    // Guest is a regular profile (decision 1): history, trackers
                    // and sync keep working. Kept token: ProfileManager.setGuest(context, id, guestProfile)
                    // at the save call site for contract compatibility.
                    if (!ProfileManager.setGuest(context, id, guestNow)) {
                        ProfileManager.abortProfileTransaction()
                        return@profileTransaction
                    }
                    if (!ProfileManager.setKidsMaxAge(
                            context, id, if (kidsModeNow) kidsLevelNow else null
                        )
                    ) {
                        ProfileManager.abortProfileTransaction()
                        return@profileTransaction
                    }
                    if (!ProfileManager.setKidsOptions(
                            context,
                            id,
                            hideAddons = hideAddonsNow,
                            lockLiveTv = lockLiveTvNow,
                            requirePinToExit = requirePinNow,
                            dailyLimitMinutes = dailyNow,
                            bedtimeMinutes = bedtimeNow
                        )
                    ) {
                        ProfileManager.abortProfileTransaction()
                        return@profileTransaction
                    }
                    if (pinChanged) {
                        if (!ProfileManager.setPin(context, id, newPinNow)) {
                            ProfileManager.abortProfileTransaction()
                            return@profileTransaction
                        }
                    } else if (wantsClear) {
                        if (!ProfileManager.setPin(context, id, null)) {
                            ProfileManager.abortProfileTransaction()
                            return@profileTransaction
                        }
                    }
                }
            }
            saveBusy = false
            if (ok) {
                onDone()
            } else {
                feedback.show(
                    text = kbResources.getString(
                        if (ProfileManager.profilesUnreadable.value) {
                            R.string.profile_edit_unreadable
                        } else {
                            R.string.profile_pin_save_failed
                        }
                    ),
                    isError = true
                )
            }
        }
    }

    // G3: picker order is user order (Move Up / Move Down), persisted + synced.
    fun moveProfile(target: ProfileManager.Profile, delta: Int) {
        val ids = profiles.map { it.id }.toMutableList()
        val from = ids.indexOf(target.id)
        val to = from + delta
        if (from < 0 || to < 0 || to >= ids.size) return
        ids[from] = ids[to]
        ids[to] = target.id
        scope.launch {
            withContext(Dispatchers.IO) { ProfileManager.setOrder(context, ids) }
        }
    }

    // The prompt's own field takes the D-pad when it opens, through the app's
    // verified retry: the dialog enters the tree this same frame and a fresh
    // FocusRequester answers false until it is attached.
    LaunchedEffect(parentPinPrompt) {
        if (parentPinPrompt) landFocusOn(parentPinFieldRequester)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .padding(48.dp)
            .verticalScroll(rememberScrollState())
            // Breathing room for the clip edge. Spacing placed BEFORE
            // verticalScroll() leaves the viewport's clip edge sitting
            // exactly on the last row, and the Save/Cancel cards scale
            // 1.015x with a focused glow that draws outside their bounds —
            // so the bottom of the focused button gets sheared off at max
            // scroll. Padding INSIDE the viewport gives the ring somewhere
            // to grow (same fix as the profile picker's tile row).
            .padding(bottom = 32.dp)
            .focusGroup(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Manage-mode header row: chips to pick which profile to edit or
        // start a new one. Only shown when opened WITHOUT a specific id
        // (the picker's per-tile edit path passes an id and skips this).
        if (editingProfileId == null && profiles.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .padding(top = 20.dp)
                    .focusGroup()
            ) {
                profiles.forEach { p ->
                    ProfileChip(
                        label = p.name,
                        selected = effectiveEditId == p.id,
                        onClick = {
                            // M7: this chip row is how a kid reaches ANOTHER
                            // profile's editor - the enabler for clearing the
                            // parent's PIN, deleting their profile or renaming
                            // it to confuse the gates. A target that carries a
                            // PIN, or that IS a kids sandbox, opens only for the
                            // parent: its own PIN answers, or the parent PIN.
                            if (KidsGate.hasOwnPin(p) || KidsGate.isKids(p)) {
                                gateWithParentPin(
                                    kbResources.getString(
                                        R.string.profile_edit_required_edit,
                                        p.name
                                    ),
                                    p
                                ) {
                                    effectiveEditId = p.id
                                }
                            } else {
                                effectiveEditId = p.id
                            }
                        }
                    )
                }
                ProfileChip(
                    label = stringResource(R.string.profile_edit_new),
                    selected = effectiveEditId == null,
                    onClick = {
                        effectiveEditId = null
                        name = ""
                        avatarIndex = 0
                        pendingAvatarUrl = null
                        avatarUrlInput = ""
                        useCustomAvatar = false
                    }
                )
            }
        }

        // The screen's name, through the shared page title (Batch F item 38).
        KBPageTitle(
            text = if (editing == null) {
                stringResource(R.string.profile_edit_new_title)
            } else {
                stringResource(R.string.profile_edit_edit_title)
            }
        )

        EditSection(
            stringResource(R.string.profile_edit_section_name),
            modifier = Modifier.padding(top = 24.dp)
        ) {
            KBTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(R.string.profile_edit_name_placeholder),
                semanticsLabel = stringResource(R.string.profile_edit_section_name),
                // Fire TV's keyboard is a full-screen overlay that takes the D-pad,
                // so a field that opens it on focus makes everything below it
                // unreachable. On this screen focus stays silent and OK opens it.
                openKeyboardOnFocus = false,
                focusRequester = nameRequester,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = stringResource(R.string.profile_edit_press_ok),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        // ── Parental PIN ─────────────────────────────────────────────
        EditSection(
            stringResource(R.string.profile_edit_section_parental),
            modifier = Modifier.padding(top = 16.dp)
        ) {
        Text(
            text = if (editing?.pinHash != null) {
                stringResource(R.string.profile_edit_pin_is_set)
            } else {
                stringResource(R.string.profile_edit_pin_require)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        if (editing?.pinHash != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 8.dp).focusGroup()
            ) {
                KBButton(
                    label = stringResource(R.string.profile_edit_remove_pin),
                    enabled = !saveBusy
                ) {
                    removePinRequested = true
                    newPinInput = ""
                    confirmPinInput = ""
                }
                KBButton(
                    label = stringResource(R.string.profile_edit_reset_pin),
                    enabled = !saveBusy
                ) {
                    // B4: parent PIN authorizes setting a new profile PIN
                    // without knowing the old one.
                    gateWithParentPin(
                        kbResources.getString(R.string.profile_edit_required_change),
                        editing
                    ) {
                        parentResetProfilePin = true
                        removePinRequested = false
                        currentPinInput = ""
                    }
                }
            }
            if (removePinRequested) {
                Text(
                    text = stringResource(R.string.profile_edit_remove_pin),
                    color = KBDangerHi,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        if (editing?.pinHash != null) {
            KBTextField(
                value = currentPinInput,
                onValueChange = { currentPinInput = it.filter(Char::isDigit).take(4) },
                placeholder = stringResource(R.string.profile_edit_current_pin_placeholder),
                semanticsLabel = stringResource(R.string.profile_edit_current_pin_placeholder),
                openKeyboardOnFocus = false,
                keyboardType = KeyboardType.NumberPassword,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
        ) {
            KBTextField(
                value = newPinInput,
                onValueChange = { newPinInput = it.filter(Char::isDigit).take(4) },
                placeholder = stringResource(
                    R.string.profile_picker_new_pin_placeholder
                ),
                semanticsLabel = stringResource(
                    R.string.profile_picker_new_pin_placeholder
                ),
                openKeyboardOnFocus = false,
                keyboardType = KeyboardType.NumberPassword,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(12.dp))
            KBTextField(
                value = confirmPinInput,
                onValueChange = { confirmPinInput = it.filter(Char::isDigit).take(4) },
                placeholder = stringResource(
                    R.string.trakt_confirm_pin_placeholder
                ),
                semanticsLabel = stringResource(
                    R.string.trakt_confirm_pin_placeholder
                ),
                openKeyboardOnFocus = false,
                keyboardType = KeyboardType.NumberPassword,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f)
            )
        }
        }

        // ── Guest profile ──────────────────────────────────────────
        EditSection(
            stringResource(R.string.profile_edit_guest_profile),
            modifier = Modifier.padding(top = 16.dp)
        ) {
        Text(
            text = if (guestProfile) {
                stringResource(R.string.profile_edit_guest_on)
            } else {
                stringResource(R.string.profile_edit_guest_off)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        if (guestProfile) {
            Text(
                text = stringResource(R.string.profile_guest_honest),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .padding(top = 10.dp)
                .focusGroup()
        ) {
            ProfileChip(
                label = stringResource(R.string.profile_edit_off),
                selected = !guestProfile,
                onClick = { guestProfile = false }
            )
            ProfileChip(
                label = stringResource(R.string.profile_edit_on),
                selected = guestProfile,
                onClick = { guestProfile = true }
            )
        }
        }

        // ── Kids Mode ──────────────────────────────────────────────
        EditSection(
            stringResource(R.string.profile_edit_kids_mode),
            modifier = Modifier.padding(top = 16.dp)
        ) {
        Text(
            text = if (kidsModeOn) {
                stringResource(R.string.profile_edit_kids_on)
            } else {
                stringResource(R.string.profile_edit_kids_off)
            },
            color = KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .padding(top = 10.dp)
                .focusGroup()
        ) {
            ProfileChip(
                label = stringResource(R.string.profile_edit_off),
                selected = !kidsModeOn,
                onClick = { kidsModeOn = false }
            )
            ProfileChip(
                label = stringResource(R.string.profile_edit_kids_pg13),
                selected = kidsModeOn && kidsLevel == KidsMode.CEIL_PG13,
                onClick = {
                    kidsModeOn = true
                    kidsLevel = KidsMode.CEIL_PG13
                }
            )
            ProfileChip(
                label = stringResource(R.string.profile_edit_kids_pg),
                selected = kidsModeOn && kidsLevel == KidsMode.CEIL_PG,
                onClick = {
                    kidsModeOn = true
                    kidsLevel = KidsMode.CEIL_PG
                }
            )
            ProfileChip(
                label = stringResource(R.string.profile_edit_kids_g),
                selected = kidsModeOn && kidsLevel == KidsMode.CEIL_G,
                onClick = {
                    kidsModeOn = true
                    kidsLevel = KidsMode.CEIL_G
                }
            )
        }

        // ── Kids Mode options (visible only while Kids Mode is on) ──
        if (kidsModeOn) {
            Text(
                text = stringResource(R.string.profile_edit_kids_options),
                style = MaterialTheme.typography.titleSmall,
                color = KBTextLo,
                modifier = Modifier.padding(top = 18.dp)
            )

            KidsOptionChipRow(
                title = stringResource(R.string.profile_edit_lock_addons_title),
                hint = stringResource(R.string.profile_edit_lock_addons_hint),
                options = listOf(
                    stringResource(R.string.profile_edit_on) to true,
                    stringResource(R.string.profile_edit_off) to false
                ),
                selected = kidsHideAddons,
                onSelect = { kidsHideAddons = it }
            )
            KidsOptionChipRow(
                title = stringResource(R.string.profile_edit_kid_safe_live_tv_title),
                hint = stringResource(R.string.profile_edit_kid_safe_live_tv_hint),
                options = listOf(
                    stringResource(R.string.profile_edit_on) to true,
                    stringResource(R.string.profile_edit_off) to false
                ),
                selected = kidsLockLiveTv,
                onSelect = { kidsLockLiveTv = it }
            )
            KidsOptionChipRow(
                title = stringResource(R.string.profile_edit_pin_to_leave_title),
                hint = stringResource(R.string.profile_edit_pin_to_leave_hint_tv),
                options = listOf(
                    stringResource(R.string.profile_edit_on) to true,
                    stringResource(R.string.profile_edit_off) to false
                ),
                selected = kidsRequirePinToExit,
                onSelect = { kidsRequirePinToExit = it }
            )
            KidsOptionChipRow(
                title = stringResource(R.string.profile_edit_daily_limit_title),
                hint = stringResource(R.string.profile_edit_daily_limit_hint),
                options = listOf(
                    stringResource(R.string.profile_edit_off) to 0,
                    stringResource(R.string.profile_edit_hour_1) to 1,
                    stringResource(R.string.profile_edit_hour_2) to 2,
                    stringResource(R.string.profile_edit_hour_3) to 3,
                    stringResource(R.string.profile_edit_hour_4) to 4
                ),
                // A stored limit that is not a whole hour (30, 90 min) selects
                // nothing, rather than highlighting a neighbouring chip that no
                // longer describes it - and it is kept as-is until the viewer
                // picks one.
                // G5: Off shows selected when the stored limit is off; an odd
                // non-zero value selects nothing rather than lying.
                selected = when {
                    kidsDailyLimitMinutes <= 0 -> 0
                    kidsDailyLimitMinutes % 60 == 0 -> kidsDailyLimitMinutes / 60
                    else -> -1
                },
                onSelect = { kidsDailyLimitMinutes = it * 60 }
            )
            KidsOptionChipRow(
                title = stringResource(R.string.profile_edit_bedtime_lock_title),
                hint = stringResource(R.string.profile_edit_bedtime_lock_hint),
                options = (
                    (BEDTIME_CHIP_OFF..BEDTIME_CHIP_MIDNIGHT).map { it } +
                        listOf(BEDTIME_CHIP_NOON)
                ).map { h ->
                    // F1/G5: localized labels paint the stored :30/:45 minute.
                    val minute = if (kidsBedtimeOn && h == kidsBedtime) {
                        kidsBedtimeMinute.coerceIn(0, 59)
                    } else {
                        0
                    }
                    bedtimeChipLabelRes(h, minute) to h
                },
                selected = if (kidsBedtimeOn) kidsBedtime else BEDTIME_CHIP_OFF,
                onSelect = { picked ->
                    if (picked == BEDTIME_CHIP_OFF) {
                        kidsBedtimeOn = false
                    } else {
                        kidsBedtimeOn = true
                        kidsBedtime = picked
                    }
                }
            )
            // m3 (audit): the hour chips above only ever wrote :00, while the
            // guard locks on the stored MINUTE - so a 9:30 boundary (synced in
            // from another device, or set in an older build) locked at 9:30
            // while this row said "9 PM", and there was no way to pick a half
            // hour here at all. Shown only with a bedtime on, because "Off" has
            // no minute to set.
            if (kidsBedtimeOn) {
                KidsOptionChipRow(
                    title = stringResource(R.string.profile_edit_bedtime_minute_title),
                    hint = stringResource(R.string.profile_edit_bedtime_minute_hint),
                    options = listOf(
                        stringResource(R.string.profile_edit_minute_00) to 0,
                        stringResource(R.string.profile_edit_minute_30) to 30,
                        stringResource(R.string.profile_edit_minute_45) to 45
                    ),
                    selected = when {
                        kidsBedtimeMinute >= 45 -> 45
                        kidsBedtimeMinute >= 30 -> 30
                        else -> 0
                    },
                    onSelect = { kidsBedtimeMinute = it }
                )
            }

            // ── The app-level parent PIN ─────────────────────────────
            // Beside the locks it unlocks, because this is the ONE credential
            // that lifts a time limit on a profile with no PIN of its own - and
            // therefore the only exit that veil has (see
            // [KidsTimeGuard.setParentPin]). Device-local, hashed, asked for
            // only at the veil: daily profile switching stays PIN-free. Also the
            // recovery path for a lock saved before this existed.
            val parentPinSet = remember(parentPinRevision) { KidsTimeGuard.hasParentPin() }
            Text(
                text = stringResource(R.string.profile_edit_parent_pin_label),
                style = MaterialTheme.typography.bodyLarge,
                color = KBTextHi,
                modifier = Modifier.padding(top = 16.dp)
            )
            Text(
                text = if (parentPinSet) {
                    stringResource(R.string.profile_edit_parent_pin_set_tv)
                } else {
                    stringResource(R.string.profile_edit_parent_pin_unset_tv)
                },
                style = MaterialTheme.typography.bodySmall,
                color = KBTextLo,
                modifier = Modifier.padding(top = 2.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .padding(top = 10.dp)
                    .focusGroup()
            ) {
                KBButton(
                    label = if (parentPinSet) {
                        stringResource(R.string.profile_edit_change)
                    } else {
                        stringResource(R.string.profile_edit_set)
                    },
                    enabled = !saveBusy
                ) {
                    if (!parentPinSet &&
                        !KidsGate.mayCreateParentPin(ProfileManager.activeProfile.value)
                    ) {
                        feedback.show(
                            text = kbResources.getString(R.string.profile_edit_parent_pin_needed),
                            isError = true
                        )
                    } else {
                        // Not a gated action: backing out of THIS one changes
                        // nothing, it just closes (see closeParentPinPrompt).
                        parentPinPromptGated = false
                        parentPinPromptRemoving = false
                        parentPinPromptWhy = null
                        parentPinGateTarget = null
                        parentPinAfterVerify = null
                        parentPinPrompt = true
                    }
                }
                if (parentPinSet) {
                    KBButton(
                        label = stringResource(R.string.profile_edit_remove_parent_pin),
                        enabled = !saveBusy,
                        danger = true
                    ) {
                        // B5: explicit removal, gated by the current parent PIN.
                        parentPinPromptGated = false
                        parentPinPromptRemoving = true
                        parentPinPromptWhy = kbResources.getString(
                            R.string.profile_edit_remove_parent_pin
                        )
                        parentPinGateTarget = null
                        parentPinAfterVerify = {
                            if (KidsTimeGuard.setParentPin(null)) {
                                removeParentPinRequested = false
                                parentPinRevision += 1
                            } else {
                                feedback.show(
                                    text = kbResources.getString(R.string.profile_pin_save_failed),
                                    isError = true
                                )
                            }
                        }
                        parentPinPrompt = true
                    }
                }
            }
            if (removeParentPinRequested) {
                Text(
                    text = stringResource(R.string.profile_edit_remove_parent_pin),
                    color = KBDangerHi,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        }

        // Avatar row: custom upload tile first, then the 8 generic colors
        EditSection(
            stringResource(R.string.profile_edit_section_avatar),
            modifier = Modifier.padding(top = 16.dp)
        ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .padding(top = 28.dp)
                .focusGroup()
        ) {
            // Custom avatar upload / preview tile
            Surface(
                onClick = {
                    imagePicker.launch("image/*")
                    useCustomAvatar = true
                },
                scale = ClickableSurfaceDefaults.scale(
                    focusedScale = KBFocusTile,
                    pressedScale = KBFocusPressed
                ),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = Border(
                        border = androidx.compose.foundation.BorderStroke(
                            3.dp, KBTextHi
                        ),
                        shape = CircleShape
                    )
                )
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (shownCustomUrl != null && !customAvatarFailed) {
                        AsyncImage(
                            // Batch E (fifth sweep): remember the avatar request.
                            model = remember(context, shownCustomUrl) {
                                ImageRequest.Builder(context)
                                    .data(shownCustomUrl)
                                    .size(168)
                                    .crossfade(false)
                                    .build()
                            },
                            onError = { customAvatarFailed = true },
                            contentDescription = stringResource(
                                R.string.profile_edit_custom_avatar_description
                            ),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .border(
                                    width = 2.dp,
                                    color = KBAccentText,
                                    shape = CircleShape
                                )
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(KBSurfaceRaised)
                                .border(
                                    width = 1.dp,
                                    color = KBAccentText.copy(alpha = 0.5f),
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            // ASCII plus, like the Library's "+ NEW LIST" tile:
                            // the full-width form was the app's only U+FF0B, and
                            // it renders differently from the ASCII plus beside
                            // it depending on the font fallback that wins.
                            Text(
                                text = PLUS_GLYPH,
                                style = MaterialTheme.typography.headlineMedium,
                                color = KBTextHi
                            )
                        }
                    }
                }
            }

            repeat(ProfileManager.AVATAR_COUNT) { index ->
                val (bg, fg) = ProfileManager.AVATAR_COLORS[index]
                val selected = avatarIndex == index
                Surface(
                    onClick = {
                        avatarIndex = index
                        if (pendingAvatarUrl != null) pendingAvatarUrl = null
                        avatarUrlInput = ""
                        useCustomAvatar = false
                    },
                    scale = ClickableSurfaceDefaults.scale(
                        focusedScale = KBFocusTile,
                        pressedScale = KBFocusPressed
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(
                            border = androidx.compose.foundation.BorderStroke(
                                3.dp, if (selected) KBAccent else Color.Transparent
                            ),
                            shape = CircleShape
                        )
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .padding(8.dp)
                            .clip(CircleShape)
                            .background(Color(bg))
                            // The chosen color keeps its ring whether or not
                            // focus is on it - the picker's tiles already do
                            // this, and here the ring only ever appeared while
                            // the D-pad was sitting on the tile.
                            .border(
                                width = if (selected) 3.dp else 0.dp,
                                color = if (selected) KBAccentText else Color.Transparent,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = name.take(1).uppercase().ifBlank { "?" },
                            // Inter via the type scale, not the platform font.
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(fg)
                        )
                    }
                }
            }
        }

        // Remote avatar URL — type or paste a direct link to an image.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
        ) {
            KBTextField(
                value = avatarUrlInput,
                onValueChange = {
                    avatarUrlInput = it
                    if (it.isNotBlank()) {
                        pendingAvatarUrl = null
                        useCustomAvatar = true
                    }
                },
                placeholder = stringResource(
                    R.string.profile_edit_avatar_url_placeholder
                ),
                semanticsLabel = stringResource(
                    R.string.profile_edit_avatar_url_placeholder
                ),
                // Editable as soon as it takes focus, unlike the rest of this
                // form. A remote keyboard app (ATV Tools) delivers text through
                // the TV's IME connection, and a field held read-only until OK
                // is pressed has no connection at all — so phone-typed or
                // phone-pasted text went nowhere. This field exists to have a
                // URL put in it, so it takes one as soon as it is focused.
                openKeyboardOnFocus = true,
                keyboardType = KeyboardType.Uri,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            // Second path, independent of the IME: reads THIS device's
            // clipboard, so a URL copied over from the phone (ATV Tools has a
            // clipboard sender) can be dropped straight in with one press.
            KBPasteChip(
                onPaste = { pasted ->
                    val clean = pasted.trim()
                    if (clean.isNotEmpty()) {
                        avatarUrlInput = clean
                        pendingAvatarUrl = null
                        useCustomAvatar = true
                    }
                }
            )
        }
        }

        if (removePhotoConfirm) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 12.dp).focusGroup()
            ) {
                Text(
                    text = stringResource(R.string.profile_edit_remove_photo_confirm),
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium
                )
                KBButton(
                    label = stringResource(R.string.action_remove),
                    enabled = true,
                    danger = true
                ) {
                    pendingAvatarUrl = null
                    avatarUrlInput = ""
                    useCustomAvatar = false
                    removePhotoConfirm = false
                }
                KBButton(
                    label = stringResource(R.string.action_cancel),
                    enabled = true
                ) {
                    removePhotoConfirm = false
                }
            }
        }

        EditSection(
            stringResource(R.string.profile_edit_section_save_delete),
            modifier = Modifier.padding(top = 16.dp)
        ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 8.dp)
        ) {
            KBButton(
                label = stringResource(R.string.action_save),
                enabled = name.isNotBlank() && !saveBusy
            ) {
                // ── The editor's gates (audit C2/C5/M6 + M11) ───────
                //
                // M6 first: a FIRST PIN on a profile that has none is how a kid
                // locks the parent OUT of it, so it is refused unless a parent
                // PIN already exists - deliberately no create-the-PIN fallback
                // here (see KidsGate.firstPinNeedsParentPin).
                val anyPinField = newPinInput.isNotBlank() ||
                    confirmPinInput.isNotBlank() || currentPinInput.isNotBlank()
                if (anyPinField && KidsGate.firstPinNeedsParentPin(editing)) {
                    // Create it HERE rather than telling the parent to go find the
                    // Parent PIN row (spec audit 2026-11-18, Settings L1). This
                    // was a dead end: SAVE refused with "Set a parent PIN first"
                    // on a screen whose D-pad order gives no hint where that row
                    // is, and nothing carried the typed PIN or the press over.
                    // The refusal itself stays (a kid must not be able to write
                    // a first PIN over a PIN-less profile), but it now raises the
                    // prompt in its CREATE shape - no current PIN to answer, one
                    // new PIN - and the save it was blocking runs on acceptance.
                    parentPinPromptGated = false
                    parentPinPromptWhy = kbResources.getString(
                        R.string.profile_edit_parent_pin_protect_reason
                    )
                    parentPinGateTarget = editing
                    parentPinAfterVerify = saveProfile
                    parentPinPrompt = true
                    return@KBButton
                }
                // C2/C5: what this save would change. A kids profile's own
                // configuration - its ceiling, its options, its locks - and the
                // act of creating a profile once the device already holds a
                // kids profile are the parent's to change, because the kid
                // reaches this very screen from Settings. m3 is why the bedtime
                // is compared through bedtimeMinutesFor: the :30 minute is part
                // of the stored value, so a form that cannot express it must not
                // read as an edit of it.
                val storedBedtime = editing?.kidsBedtimeMinutes ?: 0
                val formBedtime = if (kidsBedtimeOn) {
                    bedtimeMinutesFor(kidsBedtime, kidsBedtimeMinute)
                } else 0
                val kidsChanged = (editing?.kidsMaxAge != null) != kidsModeOn ||
                    (
                        kidsModeOn && (
                            kidsLevel != editing?.kidsMaxAge ||
                                kidsHideAddons != (editing?.kidsHideAddons ?: true) ||
                                kidsLockLiveTv != (editing?.kidsLockLiveTv ?: true) ||
                                kidsRequirePinToExit != (editing?.kidsRequirePinToExit ?: false) ||
                                kidsDailyLimitMinutes != (editing?.kidsDailyLimitMinutes ?: 0) ||
                                formBedtime != storedBedtime
                            )
                        )
                val lockBeingSet = kidsModeOn &&
                    (kidsDailyLimitMinutes > 0 || kidsBedtimeOn)
                if (
                    KidsGate.saveNeedsPin(
                        kidsChanged = kidsChanged,
                        creatingProfile = editing == null,
                        pinChanging = anyPinField,
                        anyKidsProfileExists = profiles.any { it.kidsMaxAge != null }
                    )
                ) {
                    // The parent PIN is asked for FIRST, and a parent who backs
                    // out gets the save REFUSED - nothing is applied without it
                    // (see closeParentPinPrompt). When a lock is what is being
                    // set, the copy says so: a lock also needs a credential that
                    // can lift it, which is the brick the parent PIN closes.
                    gateWithParentPin(
                        if (lockBeingSet) {
                            kbResources.getString(R.string.profile_edit_required_set_limit)
                        } else {
                            kbResources.getString(R.string.profile_edit_required_change)
                        },
                        editing
                    ) { saveProfile() }
                    return@KBButton
                }
                saveProfile()
            }

            KBButton(
                label = stringResource(R.string.action_cancel),
                enabled = !saveBusy
            ) {
                if (formDirty) showUnsavedDialog = true else onBack()
            }

            if (shownCustomUrl != null) {
                KBButton(
                    label = stringResource(R.string.profile_edit_remove_photo),
                    enabled = !saveBusy
                ) {
                    removePhotoConfirm = true
                }
            }

            if (editing != null && profiles.size > 1) {
                KBButton(
                    label = stringResource(R.string.addons_move_up),
                    enabled = !saveBusy && profiles.indexOfFirst { it.id == editing.id } > 0
                ) {
                    moveProfile(editing, -1)
                }
                KBButton(
                    label = stringResource(R.string.addons_move_down),
                    enabled = !saveBusy &&
                        profiles.indexOfFirst { it.id == editing.id } in 0 until profiles.size - 1
                ) {
                    moveProfile(editing, 1)
                }
                KBButton(
                    label = stringResource(R.string.action_delete),
                    enabled = true,
                    danger = true
                ) {
                    // B1: the press only ARMS the delete - the dialog below names
                    // the profile and what goes with it before anything runs.
                    deleteTarget = editing
                }
            }
        }
        }

        if (editing == null && profiles.isEmpty()) {
            Text(
                text = stringResource(R.string.profile_edit_existing_library_note),
                color = KBTextLo,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }

    // ── The delete confirmation (B1) ───────────────────────────────
    // The one irreversible row in the editor, so it asks in the app's own
    // dialog rather than acting on the press. The copy names the profile and
    // what goes with it: a viewer cannot tell "remove the tile" from "erase
    // the profile" once it has happened.
    deleteTarget?.let { target ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { deleteTarget = null }
        ) {
            KBDialogPanel(
                title = stringResource(R.string.profile_edit_delete_title),
                subtitle = target.name,
                width = 480.dp
            ) {
                Text(
                    text = stringResource(R.string.profile_edit_delete_body),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    KBButton(
                        label = stringResource(R.string.action_delete),
                        enabled = true,
                        danger = true
                    ) {
                        // Closed BEFORE the gate opens: two dialogs must never
                        // stack, and the gate belongs to the action, not here.
                        deleteTarget = null
                        deleteProfile(target)
                    }
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        enabled = true
                    ) {
                        deleteTarget = null
                    }
                }
            }
        }
    }

    // ── The parent-PIN prompt (audit C2/C3/C5/M6/M7 + M11) ─────────
    // One dialog for every caller: the Parent PIN row above (set/change), and
    // each GATED action - a kids configuration about to change, a profile about
    // to be created, deleted, or opened in the editor. Which fields it shows and
    // what SAVE means live in one shared rule (see parentPinPromptSpec /
    // submitParentPin, used by the phone editor too): a gated action that has a
    // credential to answer is VERIFY-ONLY - the PIN is used, never rotated - and
    // only the row above ever asks for a new one.
    if (parentPinPrompt) {
        val gateTarget = parentPinGateTarget
        val credentialExists = remember(parentPinRevision, gateTarget?.id, effectiveEditId) {
            KidsGate.hasCredential(gateTarget)
        }
        val spec = parentPinPromptSpec(
            gated = parentPinPromptGated,
            credentialExists = credentialExists,
            removing = parentPinPromptRemoving
        )
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { closeParentPinPrompt(true) }
        ) {
            KBDialogPanel(
                title = stringResource(R.string.profile_picker_parent_pin_title),
                subtitle = parentPinPromptWhy,
                width = 480.dp
            ) {
                Text(
                    text = when {
                        parentPinPromptGated && !credentialExists ->
                            stringResource(R.string.profile_edit_parent_prompt_create_body_tv)
                        parentPinPromptGated ->
                            stringResource(R.string.profile_edit_parent_prompt_enter_body)
                        else ->
                            stringResource(R.string.profile_edit_parent_prompt_verify_body)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (spec.askCurrentPin) {
                    KBTextField(
                        value = parentPinCurrent,
                        onValueChange = {
                            parentPinCurrent = it.filter(Char::isDigit).take(4)
                            parentPinError = null
                        },
                        placeholder = if (spec.mode == ParentPinPromptMode.VERIFY) {
                            stringResource(R.string.profile_edit_pin_placeholder)
                        } else {
                            stringResource(R.string.profile_edit_current_pin_placeholder)
                        },
                        semanticsLabel = if (spec.mode == ParentPinPromptMode.VERIFY) {
                            stringResource(R.string.profile_edit_pin_placeholder)
                        } else {
                            stringResource(R.string.profile_edit_current_pin_placeholder)
                        },
                        // The focus lands on whichever field this mode opens
                        // with; the other one is not composed at all.
                        focusRequester = if (spec.askCurrentPin) {
                            parentPinFieldRequester
                        } else {
                            null
                        },
                        openKeyboardOnFocus = false,
                        keyboardType = KeyboardType.NumberPassword,
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
                if (spec.askNewPin) {
                    KBTextField(
                        value = parentPinNew,
                        onValueChange = {
                            parentPinNew = it.filter(Char::isDigit).take(4)
                            parentPinError = null
                        },
                        placeholder = stringResource(
                    R.string.profile_picker_new_pin_placeholder
                ),
                        semanticsLabel = stringResource(
                    R.string.profile_picker_new_pin_placeholder
                ),
                        focusRequester = if (!spec.askCurrentPin) {
                            parentPinFieldRequester
                        } else {
                            null
                        },
                        openKeyboardOnFocus = false,
                        keyboardType = KeyboardType.NumberPassword,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    KBTextField(
                        value = parentPinConfirm,
                        onValueChange = {
                            parentPinConfirm = it.filter(Char::isDigit).take(4)
                            parentPinError = null
                        },
                        placeholder = stringResource(
                    R.string.trakt_confirm_pin_placeholder
                ),
                        semanticsLabel = stringResource(
                    R.string.trakt_confirm_pin_placeholder
                ),
                        openKeyboardOnFocus = false,
                        keyboardType = KeyboardType.NumberPassword,
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
                parentPinError?.let { message ->
                    Text(
                        text = localizePinMessage(message),
                        color = KBDangerHi,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    KBButton(
                        label = stringResource(R.string.action_save),
                        enabled = !parentPinBusy
                    ) {
                        if (!parentPinBusy) {
                            val cur = parentPinCurrent
                            val newP = parentPinNew
                            val conf = parentPinConfirm
                            scope.launch {
                                parentPinBusy = true
                                // B3: PBKDF2 verification off the UI thread.
                                val result = withContext(Dispatchers.Default) {
                                    submitParentPin(
                                        spec = spec,
                                        gateTarget = gateTarget,
                                        currentPin = cur,
                                        newPin = newP,
                                        confirmPin = conf
                                    )
                                }
                                parentPinBusy = false
                                when (result) {
                                    is ParentPinSubmit.Rejected -> {
                                        parentPinError = result.message
                                    }
                                    is ParentPinSubmit.Accepted -> {
                                        parentPinSession.markVerified()
                                        if (result.wrotePin) parentPinRevision += 1
                                        val after = parentPinAfterVerify
                                        closeParentPinPrompt(false)
                                        after?.invoke()
                                    }
                                }
                            }
                        }
                    }
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        enabled = !parentPinBusy
                    ) {
                        closeParentPinPrompt(true)
                    }
                }
            }
        }
    }

    // C5: sibling edit detected while the form was open - reload or overwrite.
    if (stalePrompt) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { stalePrompt = false }) {
            KBDialogPanel(
                title = stringResource(R.string.profile_edit_stale_changed),
                width = 480.dp
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    KBButton(label = stringResource(R.string.profile_edit_stale_reload)) {
                        val fresh = editing
                        if (fresh != null) {
                            name = fresh.name
                            avatarIndex = fresh.avatarIndex
                            pendingAvatarUrl = null
                            avatarUrlInput = ""
                            useCustomAvatar = fresh.customAvatarUrl != null || fresh.avatarData != null
                            kidsModeOn = fresh.kidsMaxAge != null
                            kidsLevel = fresh.kidsMaxAge.let(KidsMode::normalize)
                                ?: ProfileManager.KIDS_DEFAULT_MAX_AGE
                            guestProfile = fresh.guest
                            kidsHideAddons = fresh.kidsHideAddons
                            kidsLockLiveTv = fresh.kidsLockLiveTv
                            kidsRequirePinToExit = fresh.kidsRequirePinToExit
                            kidsDailyLimitMinutes = fresh.kidsDailyLimitMinutes
                            kidsBedtime = bedtimeChipFor(fresh.kidsBedtimeMinutes)
                                .takeIf { it != BEDTIME_CHIP_OFF } ?: BEDTIME_CHIP_DEFAULT
                            kidsBedtimeMinute = if (fresh.kidsBedtimeMinutes == 0) 0
                                else fresh.kidsBedtimeMinutes % 60
                            kidsBedtimeOn = fresh.kidsBedtimeMinutes > 0
                            currentPinInput = ""
                            newPinInput = ""
                            confirmPinInput = ""
                            removePinRequested = false
                            loadedStamp = ProfileManager.profileStamp(context, fresh.id)
                            baselineSnapshot = profileBaseline(fresh)
                        }
                        stalePrompt = false
                    }
                    KBButton(label = stringResource(R.string.profile_edit_stale_overwrite)) {
                        overwriteStale = true
                        stalePrompt = false
                        saveProfile()
                    }
                }
            }
        }
    }

    // C6: leaving with unsaved changes asks first.
    if (showUnsavedDialog) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showUnsavedDialog = false }) {
            KBDialogPanel(
                title = stringResource(R.string.profile_edit_unsaved_changes),
                width = 420.dp
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    KBButton(
                        label = stringResource(R.string.profile_edit_discard),
                        danger = true
                    ) {
                        showUnsavedDialog = false
                        onBack()
                    }
                    KBButton(label = stringResource(R.string.profile_edit_keep_editing)) {
                        showUnsavedDialog = false
                    }
                }
            }
        }
    }
}

/**
 * One Kids Mode option: bold title, hint line, and a single-select chip
 * row (generic over the option value type — booleans for toggles, Ints
 * for the hour pickers).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> KidsOptionChipRow(
    title: String,
    hint: String,
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodyLarge,
        color = KBTextHi,
        modifier = Modifier.padding(top = 12.dp)
    )
    Text(
        text = hint,
        style = MaterialTheme.typography.bodySmall,
        color = KBTextLo
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .padding(top = 6.dp)
            .focusGroup()
    ) {
        options.forEach { (label, value) ->
            ProfileChip(
                label = label,
                selected = selected == value,
                onClick = { onSelect(value) }
            )
        }
    }
}

/** Chip-style selector used across the profile editor. */
@Composable
private fun ProfileChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        // tv-material3 clickable Surface wants a ClickableSurfaceShape,
        // not a foundation Shape (non-clickable Surfaces do take Shape —
        // hence the disabled-pill usages elsewhere compile fine).
        shape = ClickableSurfaceDefaults.shape(shape = KBShapePill),
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusChip,
            pressedScale = KBFocusPressed
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) KBAccent.copy(alpha = 0.18f) else KBSurfaceRaised,
            contentColor = KBTextHi,
            focusedContainerColor = if (selected) KBAccent.copy(alpha = 0.35f) else KBSurfaceRaised,
            focusedContentColor = KBTextHi
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (selected) KBAccent.copy(alpha = 0.35f) else KBTextLo.copy(alpha = 0.18f)
                ),
                shape = KBShapePill
            ),
            focusedBorder = Border(
                border = KBFocusBorder,
                shape = KBShapePill
            )
        )
    ) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(5.dp)
                        .background(KBAccent, CircleShape)
                )
            }
        }
    }
}


@Composable
private fun EditSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth(0.66f)
            .kbPillPanel(KBShapePanel)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title.uppercase(),
            color = KBAccentText,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp
        )
        content()
    }
}

/** Clean-form snapshot used as the dirty baseline / after reloading fresh data. */
private fun profileBaseline(profile: ProfileManager.Profile?): String = listOf(
    profile?.name.orEmpty(), (profile?.avatarIndex ?: 0).toString(), "", "",
    "", "", "", (profile?.kidsMaxAge != null).toString(),
    (profile?.kidsMaxAge.let(KidsMode::normalize)
        ?: ProfileManager.KIDS_DEFAULT_MAX_AGE).toString(),
    (profile?.guest ?: false).toString(),
    (profile?.kidsHideAddons ?: true).toString(),
    (profile?.kidsLockLiveTv ?: true).toString(),
    (profile?.kidsRequirePinToExit ?: false).toString(),
    (profile?.kidsDailyLimitMinutes ?: 0).toString(),
    bedtimeChipFor(profile?.kidsBedtimeMinutes ?: 0)
        .takeIf { it != BEDTIME_CHIP_OFF } ?: BEDTIME_CHIP_DEFAULT,
    (profile?.kidsBedtimeMinutes ?: 0).let { if (it == 0) 0 else it % 60 },
    ((profile?.kidsBedtimeMinutes ?: 0) > 0).toString(),
    "false",
    (profile?.customAvatarUrl != null || profile?.avatarData != null).toString()
).joinToString("|")
