package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.KidsGate
import com.kennyb1201.kbstream.data.sync.KidsTimeGuard
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.profiles.ProfileNamePill
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * Who's watching?, for a finger.
 *
 * The same picker rules as the TV screen, unchanged - only the surfaces are the
 * phone's:
 *
 *  - tapping the active profile enters the app without rebinding the
 *    singletons;
 *  - tapping a profile with its own PIN raises the Enter PIN dialog and asks
 *    for THAT profile's code, auto-verifying on the fourth digit;
 *  - leaving a gated kids profile (switching, or opening Manage) raises the
 *    exit gate, answered by the profile's PIN or the device's parent PIN;
 *  - with neither credential set the gate CREATES the parent PIN instead of
 *    failing open (see [KidsGate]);
 *  - MANAGE sits in the same grid as the people.
 *
 * There is no D-pad focus ring, no first-tile focus request and no dialog focus
 * retry: the avatar is a tappable circle, and a dialog is a modal layer.
 *
 * Manage opens [ProfileEditScreenMobile], the phone's own editor - the TV page
 * branches to it on a non-TV form factor and it carries the same [KidsGate]
 * save/delete/first-PIN/chip gates. (This note used to say the editor was "not
 * ported yet", which was true when the picker was written and stopped being
 * true when the editor landed; a stale "not ported" line is how a real gap gets
 * assumed away later.)
 */
@Composable
fun ProfilePickerScreenMobile(
    onSelect: () -> Unit,
    onManage: () -> Unit
) {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()
    val active by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    // See ProfileManager.profilesUnreadable: the TV picker draws the same line,
    // because an unreadable blob is not an empty first run on either screen.
    val profilesUnreadable by ProfileManager.profilesUnreadable.collectAsStateWithLifecycle()

    var pinTarget by remember { mutableStateOf<ProfileManager.Profile?>(null) }
    var pinEntry by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    var exitGateAction by remember { mutableStateOf<ExitGateAction?>(null) }
    var exitGateEntry by remember { mutableStateOf("") }
    var exitGateError by remember { mutableStateOf(false) }
    var exitGateNew by remember { mutableStateOf("") }
    var exitGateConfirm by remember { mutableStateOf("") }
    var exitGateCreateError by remember { mutableStateOf<String?>(null) }

    val exitGateActive = KidsGate.leavingNeedsPin(active)
    val exitGateHasCredential = KidsGate.hasCredential(active)

    fun clearExitGate() {
        exitGateAction = null
        exitGateEntry = ""
        exitGateError = false
        exitGateNew = ""
        exitGateConfirm = ""
        exitGateCreateError = null
    }

    fun openExitGate(action: ExitGateAction) {
        pinTarget = null
        exitGateAction = action
        exitGateEntry = ""
        exitGateError = false
        exitGateNew = ""
        exitGateConfirm = ""
        exitGateCreateError = null
    }

    fun pick(profile: ProfileManager.Profile) {
        when {
            active?.id == profile.id -> onSelect()
            ProfileManager.hasPin(profile) -> {
                pinTarget = profile
                pinEntry = ""
                pinError = false
            }
            exitGateActive -> openExitGate(ExitGateAction.Switch(profile))
            else -> {
                ProfileManager.setActive(context, profile)
                onSelect()
            }
        }
    }

    MobileTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
                .padding(horizontal = 16.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The app's own mark and name, above the question (spec
            // 2026-11-25). The picker is the launch screen on a profiles
            // phone, and this is the surface that used to open with a bare
            // question and no brand at all. Same mark, wordmark, accent and
            // 6sp tracking as the splash, smaller - a header, not a splash.
            //
            // Nothing here is focusable or asked for focus: the mark is
            // decorative (the wordmark is the name) and touch needs no ring,
            // so the profile tiles keep the screen's only landing point.
            //
            // Side by side, not stacked (2026-11-26), the same lockup the
            // television picker draws: icon first, wordmark centred against
            // it, an 8dp gap.
            //
            // The tight mark and the balancing Spacer are the same two fixes
            // the television header got (2026-11-28): a cropped drawable, so
            // the 32dp box paints a 32dp ring and the 8dp padding is the real
            // gap, and a Spacer that gives the mark's side of the Row its own
            // width so the WORDMARK - not the lockup - is what ends up on the
            // screen's centre line, where "Who's watching?" is.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_brand_mark),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp)
                )
                Text(
                    text = stringResource(R.string.splash_wordmark),
                    color = KBAccent,
                    style = MaterialTheme.typography.titleLarge.copy(letterSpacing = 6.sp),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(start = 8.dp)
                )
                // 32dp mark + its 8dp padding, LESS the tracking compensation
                // (2026-11-28, the same field photo the television header took):
                // 6sp is added after the final M too, so the visible glyphs
                // sit 3sp left of the Text box the Spacer centres; narrowing
                // this side by the whole 6sp moves the Row 3sp right. 6sp is
                // 6dp at the default font scale.
                Spacer(modifier = Modifier.width(34.dp))
            }

            Text(
                text = stringResource(R.string.profile_picker_title),
                color = KBTextHi,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )

            if (profilesUnreadable) {
                Text(
                    text = stringResource(R.string.profile_picker_unreadable),
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp, start = 12.dp, end = 12.dp)
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 104.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.padding(top = 24.dp)
            ) {
                items(profiles, key = { "profile:${it.id}" }) { profile ->
                    ProfileAvatarTileMobile(
                        name = profile.name,
                        avatarIndex = profile.avatarIndex,
                        customAvatarUrl = profile.customAvatarUrl ?: profile.avatarData,
                        selected = active?.id == profile.id,
                        onClick = { pick(profile) }
                    )
                }
                item(key = "manage") {
                    ProfileAvatarTileMobile(
                        name = stringResource(R.string.profile_picker_manage),
                        avatarIndex = -1,
                        customAvatarUrl = null,
                        selected = false,
                        onClick = {
                            if (exitGateActive) {
                                openExitGate(ExitGateAction.Manage)
                            } else {
                                onManage()
                            }
                        }
                    )
                }
            }
        }

        // The ENTER gate: a profile with its own PIN.
        pinTarget?.let { pinProfile ->
            Dialog(
                onDismissRequest = {
                    pinTarget = null
                    pinEntry = ""
                    pinError = false
                }
            ) {
                KBDialogPanel(
                    title = stringResource(R.string.profile_picker_enter_pin_title),
                    subtitle = pinProfile.name,
                    width = 420.dp
                ) {
                    KBTextField(
                        value = pinEntry,
                        onValueChange = {
                            pinEntry = it.filter(Char::isDigit).take(4)
                            pinError = false
                        },
                        placeholder = stringResource(R.string.trakt_pin_placeholder),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardType = KeyboardType.NumberPassword,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    if (pinError) {
                        Text(
                            text = stringResource(R.string.trakt_wrong_pin),
                            color = KBDanger,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    KBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        pinTarget = null
                        pinEntry = ""
                        pinError = false
                    }
                }
            }

            // Four digits verify themselves; a wrong PIN clears the entry and
            // shows the error instead of kicking the viewer out.
            LaunchedEffect(pinEntry, pinProfile) {
                if (pinEntry.length == 4) {
                    if (ProfileManager.verifyPin(pinProfile, pinEntry)) {
                        pinTarget = null
                        pinEntry = ""
                        pinError = false
                        ProfileManager.setActive(context, pinProfile)
                        onSelect()
                    } else {
                        pinError = true
                        pinEntry = ""
                    }
                }
            }
        }

        // The EXIT gate: switching away from a gated kids profile, or opening
        // Manage from it. With no credential set it creates the parent PIN and
        // then runs the action, so a gated profile can never be left
        // unauthenticated.
        exitGateAction?.let { action ->
            val gateProfile = active
            val creating = gateProfile != null && !exitGateHasCredential
            val runGateAction = {
                clearExitGate()
                when (action) {
                    is ExitGateAction.Switch -> {
                        ProfileManager.setActive(context, action.target)
                        onSelect()
                    }
                    ExitGateAction.Manage -> onManage()
                }
            }

            Dialog(onDismissRequest = { clearExitGate() }) {
                KBDialogPanel(
                    title = stringResource(R.string.profile_picker_parent_pin_title),
                    subtitle = gateProfile?.name,
                    width = 460.dp
                ) {
                    Text(
                        text = if (creating) {
                            stringResource(R.string.profile_picker_parent_pin_create_body_phone)
                        } else {
                            stringResource(R.string.profile_picker_parent_pin_enter_body)
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    if (creating) {
                        KBTextField(
                            value = exitGateNew,
                            onValueChange = {
                                exitGateNew = it.filter(Char::isDigit).take(4)
                                exitGateCreateError = null
                            },
                            placeholder = stringResource(
                                R.string.profile_picker_new_pin_placeholder
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardType = KeyboardType.NumberPassword,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        KBTextField(
                            value = exitGateConfirm,
                            onValueChange = {
                                exitGateConfirm = it.filter(Char::isDigit).take(4)
                                exitGateCreateError = null
                            },
                            placeholder = stringResource(
                                R.string.trakt_confirm_pin_placeholder
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardType = KeyboardType.NumberPassword,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        exitGateCreateError?.let { message ->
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
                                val failure = when {
                                    !ProfileManager.isValidPin(exitGateNew) ->
                                        kbResources.getString(
                                            R.string.profile_picker_pin_invalid
                                        )
                                    exitGateNew != exitGateConfirm ->
                                        kbResources.getString(
                                            R.string.profile_picker_pin_mismatch
                                        )
                                    else -> null
                                }
                                if (failure != null) {
                                    exitGateCreateError = failure
                                } else {
                                    KidsTimeGuard.setParentPin(exitGateNew)
                                    runGateAction()
                                }
                            }
                            KBButton(
                                label = stringResource(R.string.action_cancel),
                                modifier = Modifier.weight(1f)
                            ) {
                                clearExitGate()
                            }
                        }
                    } else {
                        KBTextField(
                            value = exitGateEntry,
                            onValueChange = {
                                exitGateEntry = it.filter(Char::isDigit).take(4)
                                exitGateError = false
                            },
                            placeholder = stringResource(R.string.trakt_pin_placeholder),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardType = KeyboardType.NumberPassword,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        if (exitGateError) {
                            Text(
                                text = stringResource(R.string.trakt_wrong_pin),
                                color = KBDanger,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        KBButton(
                            label = stringResource(R.string.action_cancel),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            clearExitGate()
                        }
                    }
                }
            }

            LaunchedEffect(exitGateEntry) {
                if (!creating && exitGateEntry.length == 4) {
                    if (KidsGate.verifies(gateProfile, exitGateEntry)) {
                        runGateAction()
                    } else {
                        exitGateError = true
                        exitGateEntry = ""
                    }
                }
            }
        }
    }
}

/** What to run after the CURRENT gated profile's PIN is verified. */
private sealed class ExitGateAction {
    data class Switch(val target: ProfileManager.Profile) : ExitGateAction()
    object Manage : ExitGateAction()
}

/**
 * One circular avatar, or the MANAGE action in the same slot.
 *
 * The circle IS the tap target on a phone, so the tile is a clipped clickable
 * Box rather than a surface: the selected profile keeps its 3dp light ring, and
 * the label sits under it exactly as on TV.
 */
@Composable
private fun ProfileAvatarTileMobile(
    name: String,
    avatarIndex: Int,
    customAvatarUrl: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(104.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .padding(10.dp),
            contentAlignment = Alignment.Center
        ) {
            ProfileAvatarCircleMobile(
                name = name,
                avatarIndex = avatarIndex,
                customAvatarUrl = customAvatarUrl,
                size = 76.dp,
                ringWidth = if (selected) 3.dp else 0.dp
            )
        }

        ProfileNamePill(name = name, selected = selected, focused = selected)
    }
}

/**
 * One profile's avatar, as a circle - the single place the phone draws it.
 *
 * The picker uses it at 76dp with the selected tile's light ring and the bottom
 * bar at 30dp with no ring, but the resolution is one implementation: an
 * uploaded/custom image first, then the generic palette plus the initial, then
 * a manage glyph when there is no avatar at all. A profile therefore cannot
 * show one face in Who's Watching and another in the bar. Callers resolve the
 * image themselves - the pickers hand in `customAvatarUrl ?: avatarData`.
 */
@Composable
internal fun ProfileAvatarCircleMobile(
    name: String,
    avatarIndex: Int,
    customAvatarUrl: String?,
    size: Dp,
    ringWidth: Dp = 0.dp
) {
    com.kennyb1201.kbstream.ui.components.touch.KBProfileAvatar(
        name = name,
        avatarIndex = avatarIndex,
        customAvatarUrl = customAvatarUrl,
        size = size,
        ringWidth = ringWidth
    )
}
