package com.kennyb1201.kbstream.ui.mobile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.KidsGate
import com.kennyb1201.kbstream.data.sync.KidsMode
import com.kennyb1201.kbstream.data.sync.KidsTimeGuard
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBPasteChip
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.profiles.BEDTIME_CHIP_DEFAULT
import com.kennyb1201.kbstream.ui.profiles.BEDTIME_CHIP_MIDNIGHT
import com.kennyb1201.kbstream.ui.profiles.BEDTIME_CHIP_OFF
import com.kennyb1201.kbstream.ui.profiles.ParentPinPromptMode
import com.kennyb1201.kbstream.ui.profiles.ParentPinSubmit
import com.kennyb1201.kbstream.ui.profiles.bedtimeChipFor
import com.kennyb1201.kbstream.ui.profiles.bedtimeChipLabel
import com.kennyb1201.kbstream.ui.profiles.bedtimeMinutesFor
import com.kennyb1201.kbstream.ui.profiles.parentPinPromptSpec
import com.kennyb1201.kbstream.ui.profiles.rememberParentPinSession
import com.kennyb1201.kbstream.ui.profiles.submitParentPin
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

private const val PLUS_GLYPH = "+"

/**
 * Create/edit a profile, for a finger.
 *
 * The TV editor's form and its rules, unchanged - only the controls are the
 * phone's:
 *
 *  - name, the 8 generic avatar colours, an uploaded photo or a typed image
 *    URL, and REMOVE PHOTO;
 *  - the profile's own 4-digit PIN, with the current PIN required to change or
 *    remove it;
 *  - guest profile and Kids Mode (ceiling, lock add-ons, kid-safe Live TV,
 *    PIN-to-leave, daily limit, bedtime hour plus its minute);
 *  - the manage-mode chip row that switches which profile is edited (with the
 *    M7 gate on a target that carries a PIN or is a kids profile);
 *  - DELETE, guarded by [KidsGate.deleteNeedsPin].
 *
 * The parent-PIN gates are the TV editor's, verbatim: a first PIN on a PIN-less
 * profile needs an existing parent PIN (M6, no create-the-PIN fallback), a save
 * that changes kids configuration / a PIN / creates a profile beside a kids one
 * asks for the parent PIN first (C2/C5/M11), and backing out of that prompt
 * refuses the action rather than applying it with its protection dropped.
 *
 * The save itself mirrors `ProfileEditScreen.saveProfile` step for step -
 * validate the PIN fields, create-or-migrate, finalize the avatar, write guest,
 * Kids Mode and its options, then the PIN - because the two form factors must
 * write the same profile. The verified D-pad focus retries have no touch twin.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditScreenMobile(
    editingProfileId: String? = null,
    onBack: () -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val feedback = rememberKBFeedback()
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()

    var effectiveEditId by remember(editingProfileId) {
        mutableStateOf<String?>(editingProfileId)
    }
    val editing = profiles.firstOrNull { it.id == effectiveEditId }

    var name by remember(effectiveEditId) { mutableStateOf(editing?.name.orEmpty()) }
    var avatarIndex by remember(effectiveEditId) {
        mutableIntStateOf(editing?.avatarIndex ?: 0)
    }
    var pendingAvatarUrl by remember(effectiveEditId) {
        mutableStateOf<String?>(null)
    }
    var avatarUrlInput by remember(effectiveEditId) { mutableStateOf("") }
    var currentPinInput by remember(effectiveEditId) { mutableStateOf("") }
    var newPinInput by remember(effectiveEditId) { mutableStateOf("") }
    var confirmPinInput by remember(effectiveEditId) { mutableStateOf("") }
    var kidsModeOn by remember(effectiveEditId) {
        mutableStateOf(editing?.kidsMaxAge != null)
    }
    var kidsLevel by remember(effectiveEditId) {
        mutableIntStateOf(
            editing?.kidsMaxAge.let(KidsMode::normalize)
                ?: ProfileManager.KIDS_DEFAULT_MAX_AGE
        )
    }
    var guestProfile by remember(effectiveEditId) {
        mutableStateOf(editing?.guest ?: false)
    }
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
    // Minutes, not hours (spec audit 2026-11-18, Settings M3): the phone had the
    // same truncating seed as the TV editor (`minutes / 60`), so editing a 30- or
    // 90-minute limit and saving turned it into Off or 1h.
    var kidsDailyLimitMinutes by remember(effectiveEditId) {
        mutableIntStateOf(editing?.kidsDailyLimitMinutes ?: 0)
    }
    var kidsBedtime by remember(effectiveEditId) {
        val mins = editing?.kidsBedtimeMinutes ?: 0
        mutableIntStateOf(
            bedtimeChipFor(mins).takeIf { it != BEDTIME_CHIP_OFF }
                ?: BEDTIME_CHIP_DEFAULT
        )
    }
    var kidsBedtimeMinute by remember(effectiveEditId) {
        val mins = editing?.kidsBedtimeMinutes ?: 0
        mutableIntStateOf(if (mins == 0) 0 else mins % 60)
    }
    var kidsBedtimeOn by remember(effectiveEditId) {
        mutableStateOf((editing?.kidsBedtimeMinutes ?: 0) > 0)
    }

    var parentPinPrompt by remember(effectiveEditId) { mutableStateOf(false) }
    var parentPinPromptGated by remember(effectiveEditId) { mutableStateOf(false) }
    var parentPinPromptWhy by remember(effectiveEditId) { mutableStateOf<String?>(null) }
    var parentPinAfterVerify by remember(effectiveEditId) {
        mutableStateOf<(() -> Unit)?>(null)
    }
    var parentPinGateTarget by remember(effectiveEditId) {
        mutableStateOf<ProfileManager.Profile?>(null)
    }
    var parentPinCurrent by remember(effectiveEditId) { mutableStateOf("") }
    var parentPinNew by remember(effectiveEditId) { mutableStateOf("") }
    var parentPinConfirm by remember(effectiveEditId) { mutableStateOf("") }
    var parentPinError by remember(effectiveEditId) { mutableStateOf<String?>(null) }
    var parentPinRevision by remember(effectiveEditId) { mutableIntStateOf(0) }
    // One verification per editor session: a parent asked three times for one
    // change is the field report this closes. Dies with the editor and never
    // leaves this screen (see [ParentPinSession]).
    val parentPinSession = rememberParentPinSession(effectiveEditId)

    // B1 (release-readiness audit, 2026-11-10): the profile DELETE arm, the TV
    // editor's rule on the phone. The row is destructive and unrecoverable, and
    // the parent PIN beside it is a credential check rather than a confirmation
    // - an adult deleting an adult profile has none to answer - so the press
    // opened straight onto the wipe. It arms the dialog below instead.
    var deleteTarget by remember(effectiveEditId) {
        mutableStateOf<ProfileManager.Profile?>(null)
    }

    var useCustomAvatar by remember(effectiveEditId) {
        mutableStateOf(editing?.customAvatarUrl != null || editing?.avatarData != null)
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

    val shownCustomUrl = when {
        avatarUrlInput.isNotBlank() -> avatarUrlInput.trim()
        useCustomAvatar -> pendingAvatarUrl ?: editing?.customAvatarUrl ?: editing?.avatarData
        else -> null
    }

    val closeParentPinPrompt: (Boolean) -> Unit = { refused ->
        val wasGated = parentPinPromptGated
        parentPinPrompt = false
        parentPinPromptGated = false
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

    val gateWithParentPin: (String, ProfileManager.Profile?, () -> Unit) -> Unit =
        { why, target, action ->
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

    // The delete itself, run from the confirmation dialog, through the same
    // parent-PIN gate it always had (see the TV editor's deleteProfile).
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

    // The save, as a lambda because the parent-PIN prompt runs it too. Same
    // validation order and the same writes as the TV editor.
    val saveProfile: () -> Unit = save@{
        val pinChanged = newPinInput.isNotBlank() || confirmPinInput.isNotBlank()
        val wantsClear = newPinInput.isBlank() && confirmPinInput.isBlank() &&
            currentPinInput.isNotBlank()
        var pinTargetId = editing?.id
        val hasExistingPin = editing?.pinHash != null
        if (pinChanged || wantsClear) {
            val currentOk = !hasExistingPin ||
                ProfileManager.verifyPin(requireNotNull(editing), currentPinInput)
            val newPinOk = !pinChanged ||
                (newPinInput.length == 4 && newPinInput == confirmPinInput)
            if (!currentOk || !newPinOk) {
                feedback.show(
                    text = when {
                        !currentOk -> kbResources.getString(
                            R.string.profile_edit_current_pin_incorrect
                        )
                        pinChanged && newPinInput.length != 4 -> kbResources.getString(
                            R.string.profile_edit_new_pin_invalid
                        )
                        else -> kbResources.getString(R.string.profile_edit_pins_mismatch)
                    },
                    isError = true
                )
                return@save
            }
        }

        val typedUrl = avatarUrlInput.trim().takeIf { it.startsWith("http") }
        val kidsTargetId: String?
        if (editing == null) {
            val created = ProfileManager.createAndMigrateLegacy(context, name, avatarIndex)
            // The TV editor's rule, for the same reason: a refused create means
            // the stored list could not be read, not that a profile now exists.
            if (created == null) {
                feedback.show(
                    text = kbResources.getString(R.string.profile_edit_unreadable),
                    isError = true
                )
                return@save
            }
            kidsTargetId = created.id
            pinTargetId = created.id
            when {
                typedUrl != null ->
                    ProfileManager.finalizeAvatar(context, created.id, typedUrl)
                pendingAvatarUrl != null ->
                    ProfileManager.finalizeAvatar(context, created.id, pendingAvatarUrl)
            }
        } else {
            kidsTargetId = editing.id
            ProfileManager.rename(context, editing.id, name, avatarIndex)
            when {
                typedUrl != null ->
                    ProfileManager.finalizeAvatar(context, editing.id, typedUrl)
                pendingAvatarUrl != null ->
                    ProfileManager.finalizeAvatar(context, editing.id, pendingAvatarUrl)
                !useCustomAvatar &&
                    (editing.customAvatarUrl != null || editing.avatarData != null) ->
                    ProfileManager.setCustomAvatar(context, editing.id, null)
            }
        }

        kidsTargetId?.let { id ->
            ProfileManager.setGuest(context, id, guestProfile)
        }
        kidsTargetId?.let { id ->
            ProfileManager.setKidsMaxAge(
                context,
                id,
                if (kidsModeOn) kidsLevel else null
            )
            ProfileManager.setKidsOptions(
                context,
                id,
                hideAddons = kidsHideAddons,
                lockLiveTv = kidsLockLiveTv,
                requirePinToExit = kidsRequirePinToExit,
                dailyLimitMinutes = kidsDailyLimitMinutes,
                bedtimeMinutes = if (kidsBedtimeOn) {
                    bedtimeMinutesFor(kidsBedtime, kidsBedtimeMinute)
                } else 0
            )
        }
        when {
            pinTargetId != null && pinChanged ->
                ProfileManager.setPin(context, pinTargetId, newPinInput)
            pinTargetId != null && wantsClear ->
                ProfileManager.setPin(context, pinTargetId, null)
        }
        onDone()
    }

    MobileTheme {
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
                .verticalScroll(scrollState)
                .mobileScrollbar(scrollState)
                .padding(horizontal = 16.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The arrow is a CANCEL: it pops exactly as system back does (no
            // save, no onDone). Top-left of the form, like every other page.
            Row(modifier = Modifier.fillMaxWidth()) {
                MobileBackButton(onBack = onBack)
            }

            // Manage mode: pick which profile to edit, or a new one.
            if (editingProfileId == null && profiles.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    profiles.forEach { p ->
                        TouchChoiceChip(
                            label = p.name,
                            selected = effectiveEditId == p.id,
                            onClick = {
                                // M7: this row is how a kid reaches another
                                // profile's editor. A target with a PIN, or a
                                // kids sandbox, opens only with the parent PIN.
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
                    TouchChoiceChip(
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

            Text(
                text = if (editing == null) {
                    stringResource(R.string.profile_edit_new_title)
                } else {
                    stringResource(R.string.profile_edit_edit_title)
                },
                color = KBTextHi,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 16.dp)
            )

            EditSectionMobile(
                stringResource(R.string.profile_edit_section_name),
                modifier = Modifier.padding(top = 16.dp)
            ) {
                KBTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = stringResource(R.string.profile_edit_name_placeholder),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // ── Parental PIN ─────────────────────────────────────────
            EditSectionMobile(
                stringResource(R.string.profile_edit_section_parental),
                modifier = Modifier.padding(top = 16.dp)
            ) {
            Hint(
                if (editing?.pinHash != null) {
                    stringResource(R.string.profile_edit_pin_is_set)
                } else {
                    stringResource(R.string.profile_edit_pin_require)
                }
            )
            if (editing?.pinHash != null) {
                PinField(
                    value = currentPinInput,
                    onValueChange = { currentPinInput = it.filter(Char::isDigit).take(4) },
                    placeholder = stringResource(
                        R.string.profile_edit_current_pin_placeholder
                    )
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                KBTextField(
                    value = newPinInput,
                    onValueChange = { newPinInput = it.filter(Char::isDigit).take(4) },
                    placeholder = stringResource(R.string.trakt_new_pin_placeholder),
                    modifier = Modifier.weight(1f),
                    keyboardType = KeyboardType.NumberPassword,
                    visualTransformation = PasswordVisualTransformation()
                )
                KBTextField(
                    value = confirmPinInput,
                    onValueChange = { confirmPinInput = it.filter(Char::isDigit).take(4) },
                    placeholder = stringResource(
                        R.string.profile_edit_confirm_placeholder_phone
                    ),
                    modifier = Modifier.weight(1f),
                    keyboardType = KeyboardType.NumberPassword,
                    visualTransformation = PasswordVisualTransformation()
                )
            }

            }

            // ── Guest profile ────────────────────────────────────────
            EditSectionMobile(
                stringResource(R.string.profile_edit_guest_profile),
                modifier = Modifier.padding(top = 16.dp)
            ) {
            Hint(
                if (guestProfile) {
                    stringResource(R.string.profile_edit_guest_on)
                } else {
                    stringResource(R.string.profile_edit_guest_off)
                }
            )
            ChipRow(
                options = listOf(
                    stringResource(R.string.profile_edit_off) to false,
                    stringResource(R.string.profile_edit_on) to true
                ),
                selected = guestProfile,
                onSelect = { guestProfile = it }
            )

            }

            // ── Kids Mode ────────────────────────────────────────────
            EditSectionMobile(
                stringResource(R.string.profile_edit_kids_mode),
                modifier = Modifier.padding(top = 16.dp)
            ) {
            Hint(
                if (kidsModeOn) {
                    stringResource(R.string.profile_edit_kids_on)
                } else {
                    stringResource(R.string.profile_edit_kids_off)
                }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                TouchChoiceChip(
                    label = stringResource(R.string.profile_edit_off),
                    selected = !kidsModeOn,
                    onClick = { kidsModeOn = false }
                )
                listOf(
                    stringResource(R.string.profile_edit_kids_pg13) to KidsMode.CEIL_PG13,
                    stringResource(R.string.profile_edit_kids_pg) to KidsMode.CEIL_PG,
                    stringResource(R.string.profile_edit_kids_g) to KidsMode.CEIL_G
                ).forEach { (label, level) ->
                    TouchChoiceChip(
                        label = label,
                        selected = kidsModeOn && kidsLevel == level,
                        onClick = {
                            kidsModeOn = true
                            kidsLevel = level
                        }
                    )
                }
            }

            if (kidsModeOn) {
                SectionTitle(
                    stringResource(R.string.profile_edit_kids_options),
                    top = 18.dp,
                    small = true
                )
                KidsOption(
                    title = stringResource(R.string.profile_edit_lock_addons_title),
                    hint = stringResource(R.string.profile_edit_lock_addons_hint),
                    options = listOf(
                        stringResource(R.string.profile_edit_on) to true,
                        stringResource(R.string.profile_edit_off) to false
                    ),
                    selected = kidsHideAddons,
                    onSelect = { kidsHideAddons = it }
                )
                KidsOption(
                    title = stringResource(R.string.profile_edit_kid_safe_live_tv_title),
                    hint = stringResource(R.string.profile_edit_kid_safe_live_tv_hint),
                    options = listOf(
                        stringResource(R.string.profile_edit_on) to true,
                        stringResource(R.string.profile_edit_off) to false
                    ),
                    selected = kidsLockLiveTv,
                    onSelect = { kidsLockLiveTv = it }
                )
                KidsOption(
                    title = stringResource(R.string.profile_edit_pin_to_leave_title),
                    hint = stringResource(R.string.profile_edit_pin_to_leave_hint_phone),
                    options = listOf(
                        stringResource(R.string.profile_edit_on) to true,
                        stringResource(R.string.profile_edit_off) to false
                    ),
                    selected = kidsRequirePinToExit,
                    onSelect = { kidsRequirePinToExit = it }
                )
                KidsOption(
                    title = stringResource(R.string.profile_edit_daily_limit_title),
                    hint = stringResource(R.string.profile_edit_daily_limit_hint),
                    options = listOf(
                        stringResource(R.string.profile_edit_off) to 0,
                        stringResource(R.string.profile_edit_hour_1) to 1,
                        stringResource(R.string.profile_edit_hour_2) to 2,
                        stringResource(R.string.profile_edit_hour_3) to 3,
                        stringResource(R.string.profile_edit_hour_4) to 4
                    ),
                    // A limit that is not a whole hour selects nothing, and
                    // survives untouched until a chip is picked.
                    selected = kidsDailyLimitMinutes
                        .takeIf { it > 0 && it % 60 == 0 }
                        ?.div(60)
                        ?: -1,
                    onSelect = { kidsDailyLimitMinutes = it * 60 }
                )
                KidsOption(
                    title = stringResource(R.string.profile_edit_bedtime_lock_title),
                    hint = stringResource(R.string.profile_edit_bedtime_lock_hint),
                    options = (BEDTIME_CHIP_OFF..BEDTIME_CHIP_MIDNIGHT).map { h ->
                        val minute = kidsBedtimeMinute.coerceIn(0, 59)
                        val label = when {
                            !kidsBedtimeOn || h != kidsBedtime || minute == 0 ->
                                bedtimeChipLabel(h)
                            h == BEDTIME_CHIP_MIDNIGHT ->
                                "12:${minute.toString().padStart(2, '0')} AM"
                            h == BEDTIME_CHIP_OFF -> bedtimeChipLabel(h)
                            else -> "$h:${minute.toString().padStart(2, '0')} PM"
                        }
                        label to h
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
                if (kidsBedtimeOn) {
                    KidsOption(
                        title = stringResource(R.string.profile_edit_bedtime_minute_title),
                        hint = stringResource(R.string.profile_edit_bedtime_minute_hint),
                        options = listOf(
                            stringResource(R.string.profile_edit_minute_00) to 0,
                            stringResource(R.string.profile_edit_minute_30) to 30
                        ),
                        selected = if (kidsBedtimeMinute >= 30) 30 else 0,
                        onSelect = { kidsBedtimeMinute = it }
                    )
                }

                // ── The app-level parent PIN ─────────────────────────
                val parentPinSet = remember(parentPinRevision) {
                    KidsTimeGuard.hasParentPin()
                }
                Text(
                    text = stringResource(R.string.profile_edit_parent_pin_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = KBTextHi,
                    modifier = Modifier.padding(top = 16.dp)
                )
                Hint(
                    if (parentPinSet) {
                        stringResource(R.string.profile_edit_parent_pin_set_phone)
                    } else {
                        stringResource(R.string.profile_edit_parent_pin_unset_phone)
                    }
                )
                KBButton(
                    label = if (parentPinSet) {
                        stringResource(R.string.profile_edit_change)
                    } else {
                        stringResource(R.string.profile_edit_set)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    parentPinPromptGated = false
                    parentPinPromptWhy = null
                    parentPinGateTarget = null
                    parentPinAfterVerify = null
                    parentPinPrompt = true
                }
            }

            }

            // ── Avatars ──────────────────────────────────────────────
            EditSectionMobile(
                stringResource(R.string.profile_edit_section_avatar),
                modifier = Modifier.padding(top = 16.dp)
            ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp)
            ) {
                item(key = "custom") {
                    AvatarPlate(
                        selected = useCustomAvatar && shownCustomUrl != null,
                        label = null,
                        onClick = {
                            imagePicker.launch("image/*")
                            useCustomAvatar = true
                        }
                    ) {
                        if (shownCustomUrl != null) {
                            AsyncImage(
                                model = shownCustomUrl,
                                contentDescription = stringResource(
                                    R.string.profile_edit_custom_avatar_description
                                ),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, KBAccent, CircleShape)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(KBSurfaceRaised)
                                    .border(1.dp, KBAccent.copy(alpha = 0.5f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = PLUS_GLYPH,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = KBTextHi
                                )
                            }
                        }
                    }
                }

                items((0 until ProfileManager.AVATAR_COUNT).toList(), key = { "avatar:$it" }) {
                        index ->
                    val (bg, fg) = ProfileManager.AVATAR_COLORS[index]
                    val selected = avatarIndex == index
                    AvatarPlate(
                        selected = selected,
                        label = null,
                        onClick = {
                            avatarIndex = index
                            if (pendingAvatarUrl != null) pendingAvatarUrl = null
                            avatarUrlInput = ""
                            useCustomAvatar = false
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(Color(bg))
                                .border(
                                    width = if (selected) 3.dp else 0.dp,
                                    color = KBTextHi,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = name.take(1).uppercase().ifBlank { "?" },
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(fg)
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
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
                    modifier = Modifier.weight(1f),
                    keyboardType = KeyboardType.Uri
                )
                Spacer(modifier = Modifier.width(8.dp))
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

            // ── Actions ──────────────────────────────────────────────
            EditSectionMobile(
                stringResource(R.string.profile_edit_section_save_delete),
                modifier = Modifier.padding(top = 16.dp)
            ) {
            KBButton(
                label = stringResource(R.string.action_save),
                enabled = name.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp)
            ) {
                // M6: a FIRST PIN on a PIN-less profile is refused until a
                // parent PIN exists - no create-the-PIN fallback here.
                val anyPinField = newPinInput.isNotBlank() ||
                    confirmPinInput.isNotBlank() || currentPinInput.isNotBlank()
                if (anyPinField && KidsGate.firstPinNeedsParentPin(editing)) {
                    // Same dead end the TV editor had (spec audit 2026-11-18,
                    // Settings L1): a refusal with nowhere to go. The refusal
                    // stays, but it now raises the prompt's CREATE shape and
                    // runs this save once the parent PIN is written.
                    parentPinPromptGated = false
                    parentPinPromptWhy = kbResources.getString(
                        R.string.profile_edit_parent_pin_protect_reason
                    )
                    parentPinGateTarget = editing
                    parentPinAfterVerify = saveProfile
                    parentPinPrompt = true
                    return@KBButton
                }

                // C2/C5: what this save would change. The bedtime is compared
                // through bedtimeMinutesFor so the preserved :30 minute is part
                // of the comparison.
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                onDone()
            }

            if (shownCustomUrl != null) {
                KBButton(
                    label = stringResource(R.string.profile_edit_remove_photo),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    pendingAvatarUrl = null
                    avatarUrlInput = ""
                    useCustomAvatar = false
                    editing?.let {
                        ProfileManager.setCustomAvatar(context, it.id, null)
                    }
                }
            }

            if (editing != null && profiles.size > 1) {
                KBButton(
                    label = stringResource(R.string.action_delete),
                    danger = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    // B1: arms the confirmation dialog below rather than acting.
                    deleteTarget = editing
                }
            }

            if (editing == null && profiles.isEmpty()) {
                Text(
                    text = stringResource(R.string.profile_edit_existing_library_note),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 16.dp)
                )
            }
            }
        }

        // ── The delete confirmation (B1) ──
        // The phone's half of the TV editor's dialog: named profile, what goes
        // with it, DELETE tinted as the destructive arm.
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
                    KBButton(
                        label = stringResource(R.string.action_delete),
                        danger = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        deleteTarget = null
                        deleteProfile(target)
                    }
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        deleteTarget = null
                    }
                }
            }
        }

        // ── The parent-PIN prompt: the row above, and every gated action ──
        if (parentPinPrompt) {
            val gateTarget = parentPinGateTarget
            val credentialExists = remember(
                parentPinRevision,
                gateTarget?.id,
                effectiveEditId
            ) {
                KidsGate.hasCredential(gateTarget)
            }
            // Verify-only when the credential exists, create when it does not,
            // rotate for the Parent PIN row (see parentPinPromptSpec).
            val spec = parentPinPromptSpec(
                gated = parentPinPromptGated,
                credentialExists = credentialExists
            )
            Dialog(onDismissRequest = { closeParentPinPrompt(true) }) {
                KBDialogPanel(
                    title = stringResource(R.string.profile_picker_parent_pin_title),
                    subtitle = parentPinPromptWhy,
                    width = 480.dp
                ) {
                    Text(
                        text = when {
                            parentPinPromptGated && !credentialExists ->
                                stringResource(
                                    R.string.profile_edit_parent_prompt_create_body_phone
                                )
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
                                stringResource(
                                    R.string.profile_edit_current_pin_placeholder
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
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
                            placeholder = stringResource(R.string.profile_picker_new_pin_placeholder),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardType = KeyboardType.NumberPassword,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        KBTextField(
                            value = parentPinConfirm,
                            onValueChange = {
                                parentPinConfirm = it.filter(Char::isDigit).take(4)
                                parentPinError = null
                            },
                            placeholder = stringResource(R.string.trakt_confirm_pin_placeholder),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardType = KeyboardType.NumberPassword,
                            visualTransformation = PasswordVisualTransformation()
                        )
                    }
                    parentPinError?.let { message ->
                        Text(
                            text = message,
                            color = KBDanger,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        KBButton(
                            label = stringResource(R.string.action_save),
                            modifier = Modifier.weight(1f)
                        ) {
                            // The decision itself is shared with the TV editor
                            // (see submitParentPin). A refusal - wrong PIN, or
                            // a write that failed - keeps this dialog open and
                            // never runs the action that was waiting.
                            when (
                                val result = submitParentPin(
                                    spec = spec,
                                    gateTarget = gateTarget,
                                    currentPin = parentPinCurrent,
                                    newPin = parentPinNew,
                                    confirmPin = parentPinConfirm
                                )
                            ) {
                                is ParentPinSubmit.Rejected -> parentPinError = result.message
                                is ParentPinSubmit.Accepted -> {
                                    parentPinSession.markVerified()
                                    if (result.wrotePin) parentPinRevision += 1
                                    val after = parentPinAfterVerify
                                    closeParentPinPrompt(false)
                                    after?.invoke()
                                }
                            }
                        }
                        KBButton(
                            label = stringResource(R.string.action_cancel),
                            modifier = Modifier.weight(1f)
                        ) {
                            closeParentPinPrompt(true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, top: androidx.compose.ui.unit.Dp, small: Boolean = false) {
    Text(
        text = text,
        style = if (small) {
            MaterialTheme.typography.titleSmall
        } else {
            MaterialTheme.typography.titleMedium
        },
        color = if (small) KBTextLo else KBTextHi,
        modifier = Modifier.padding(top = top)
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        color = KBTextLo,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 2.dp)
    )
}

@Composable
private fun PinField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    KBTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        keyboardType = KeyboardType.NumberPassword,
        visualTransformation = PasswordVisualTransformation()
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        options.forEach { (label, value) ->
            TouchChoiceChip(
                label = label,
                selected = selected == value,
                onClick = { onSelect(value) }
            )
        }
    }
}

@Composable
private fun <T> KidsOption(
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
    ChipRow(options = options, selected = selected, onSelect = onSelect)
}

/** One avatar plate: a circle with the chosen ring, or the add-photo tile. */
@Composable
private fun AvatarPlate(
    selected: Boolean,
    label: String?,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(if (selected) KBAccent.copy(alpha = 0.2f) else Color.Transparent)
                .border(
                    width = if (selected) 3.dp else 0.dp,
                    color = if (selected) KBAccent else Color.Transparent,
                    shape = CircleShape
                )
                .clickable(onClick = onClick)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .padding(top = 3.dp)
                    .size(6.dp)
                    .background(KBAccent, CircleShape)
            )
        }
        label?.let {
            Text(
                text = it,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun EditSectionMobile(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .kbPillPanel(KBShapePanel)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title.uppercase(),
            color = KBAccent,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp
        )
        content()
    }
}
