package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * First-run setup, for a finger.
 *
 * The TV page is a two-column `Row` - the account form in a fixed 392dp pane on
 * the left, the three setup rows in the weight pane on the right - and that is
 * exactly what broke on a phone. On a 411dp-wide screen the fixed pane takes the
 * whole width, so the source rows were laid out past the right edge with nothing
 * to scroll towards them, and the only thing a new phone user could see was the
 * sign-in form. Worse, the fields it did show were the TV `KBTextField`, a
 * D-pad-driven `BasicTextField`: a tap focused it but the leanback IME never
 * opened one, so onboarding was a dead end on touch.
 *
 * So this is ONE vertical scroll stacking everything in reading order - welcome
 * copy, account panel, Add Add-ons, Live TV, Connect Simkl, START BROWSING, the
 * skip note - with every control a full-width touch target. The keyboard fix is
 * the field itself: [KBTextField] here is the touch twin, a Material 3
 * `OutlinedTextField`, so the platform IME opens on tap because that is what a
 * tap on an `OutlinedTextField` does.
 *
 * Nothing about the contract changes: the same four callbacks, and completion
 * still goes through `OnboardingPrefs`, so finishing here satisfies the TV's
 * check and vice versa. Signing in makes the same `SupabaseSync` calls as
 * Settings → Sync, and the panel still swaps itself for the "signed in" strip -
 * the TV's re-aiming of focus has no touch twin, because there is no focus to
 * lose.
 *
 * The account form's text arrives from the caller, exactly as on the TV page:
 * the caller composes this screen only while Home is the current screen, so
 * fields `remember`ed here were gone the moment a setup row opened Add-ons,
 * Live TV or Simkl (onboarding C1). See MainActivity's onboarding branch for
 * why the hoisted pair is a plain `remember`.
 */
@Composable
fun OnboardingScreenMobile(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    onOpenAddons: () -> Unit,
    onOpenSimkl: () -> Unit,
    onOpenTrakt: () -> Unit,
    onOpenBingeCat: () -> Unit,
    onOpenGuide: () -> Unit,
    onFinish: () -> Unit
) {
    // The two hand-offs this page was missing (spec audit 2026-11-18,
    // Onboarding L2) - see the TV page, which draws the same pair.
    var showAnimeTrackers by remember { mutableStateOf(false) }

    MobileTheme {
        val scrollState = rememberScrollState()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .mobileScrollbar(scrollState)
                    .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.splash_wordmark),
                        color = KBAccent,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 4.sp
                    )
                    Text(
                        text = stringResource(R.string.onboarding_welcome_title),
                        color = KBTextHi,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Text(
                        text = stringResource(R.string.onboarding_optional_note),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                OnboardingAccountPanelMobile(
                    email = email,
                    onEmailChange = onEmailChange,
                    password = password,
                    onPasswordChange = onPasswordChange
                )

                // The three source hand-offs, in the same order as the TV page:
                // the account is the one step that can arrive already finished,
                // these are for an install with nothing to inherit and for adding
                // a source afterwards.
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_add_addons_title),
                    description = stringResource(R.string.onboarding_add_addons_description),
                    icon = Icons.Filled.Add,
                    onClick = onOpenAddons
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_live_tv_title),
                    description = stringResource(R.string.onboarding_live_tv_description),
                    icon = Icons.Filled.LiveTv,
                    onClick = onOpenGuide
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_connect_simkl_title),
                    description = stringResource(R.string.onboarding_connect_simkl_description),
                    icon = Icons.Filled.Sync,
                    onClick = onOpenSimkl
                )
                // m8: Trakt's half of the TV page's row - present here for the
                // same reason, and absent for the same reason it was there.
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_connect_trakt_title),
                    description = stringResource(R.string.onboarding_connect_trakt_description),
                    icon = Icons.Filled.Sync,
                    onClick = onOpenTrakt
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_connect_bingecat_title),
                    description = stringResource(R.string.onboarding_connect_bingecat_description),
                    icon = Icons.Filled.Sync,
                    onClick = onOpenBingeCat
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_anime_trackers_title),
                    description = stringResource(R.string.onboarding_anime_trackers_description),
                    icon = Icons.Filled.AccountCircle,
                    onClick = { showAnimeTrackers = true }
                )

                Spacer(modifier = Modifier.height(2.dp))

                // The accent plate is the one primary action on this page, so it
                // is a filled Material 3 button on the theme's own primary
                // (KBAccent with the void label) rather than the raised-plate
                // KBButton every secondary action uses.
                Button(
                    onClick = onFinish,
                    shape = KBShapePill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = KBAccent,
                        contentColor = KBVoid
                    ),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.onboarding_start_browsing),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }

                Text(
                    text = stringResource(R.string.onboarding_skip_note),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // The anime trackers, in one dialog (spec audit 2026-11-18, Onboarding
        // L2). Settings' own rows and connect dialogs, so the two surfaces and
        // the first run can never disagree about what connecting means.
        if (showAnimeTrackers) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { showAnimeTrackers = false }
            ) {
                androidx.compose.material3.Surface(
                    shape = KBShapeDialog,
                    color = KBSurfaceRaised,
                    modifier = Modifier
                        .fillMaxWidth()
                        .kbDialogPlate(KBShapeDialog)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = stringResource(R.string.onboarding_anime_dialog_title),
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.onboarding_anime_dialog_body),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
                        )
                        com.kennyb1201.kbstream.ui.settings.AnimeTrackerRows(
                            phone = true,
                            row = { label, description, onClick ->
                                OnboardingSourceRowMobile(
                                    title = label,
                                    description = description,
                                    icon = Icons.Filled.AccountCircle,
                                    onClick = onClick
                                )
                            }
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OnboardingSourceRowMobile(
                            title = stringResource(R.string.onboarding_done_title),
                            description = stringResource(R.string.onboarding_done_description),
                            icon = Icons.Filled.Check,
                            onClick = { showAnimeTrackers = false }
                        )
                    }
                }
            }
        }
    }
}

/**
 * KBStream sign in / create account, inline on the welcome screen.
 *
 * Same calls and same 6-character-password rule as the TV panel and Settings →
 * Sync, so the three cannot drift. What is dropped is the TV panel's focus
 * choreography: nothing here has to re-aim a D-pad when the form is replaced by
 * the signed-in strip, so the panel just reads the auth state and swaps. The
 * typed credentials come from the caller, so a round trip through a hand-off
 * keeps them (see [OnboardingScreenMobile]); `busy` is derived from the auth
 * state and stays here.
 */
@Composable
private fun OnboardingAccountPanelMobile(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit
) {
    val context = LocalContext.current
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val syncError by SupabaseSync.syncError.collectAsStateWithLifecycle()

    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(authState) {
        busy = authState is SupabaseSync.AuthState.SigningIn
    }

    val signedIn = authState as? SupabaseSync.AuthState.SignedIn
    val credentialsValid = email.isNotBlank() && password.length >= 6

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .kbDialogPlate()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .background(KBAccent.copy(alpha = 0.16f), KBShapeCard)
            ) {
                Icon(
                    imageVector = if (signedIn != null) {
                        Icons.Filled.Check
                    } else {
                        Icons.Filled.AccountCircle
                    },
                    contentDescription = null,
                    tint = KBAccent,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(
                    text = if (signedIn != null) {
                        stringResource(R.string.onboarding_signed_in_title)
                    } else {
                        stringResource(R.string.onboarding_sign_in_title)
                    },
                    color = if (signedIn != null) KBAccent else KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (signedIn != null) {
                        stringResource(
                            R.string.onboarding_signed_in_body,
                            signedIn.email
                        )
                    } else {
                        stringResource(R.string.onboarding_sign_in_body)
                    },
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        if (signedIn == null) {
            (authState as? SupabaseSync.AuthState.Error)?.let { error ->
                Text(
                    text = error.message,
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            syncError?.takeIf { authState !is SupabaseSync.AuthState.Error }?.let { err ->
                Text(
                    text = err,
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            com.kennyb1201.kbstream.ui.sync.PhoneGoogleSignInControl(
                modifier = Modifier.fillMaxWidth()
            )
            if (SupabaseSync.isGoogleConfigured()) {
                Spacer(modifier = Modifier.height(4.dp))
            }

            KBTextField(
                value = email,
                onValueChange = onEmailChange,
                placeholder = stringResource(R.string.email_placeholder),
                keyboardType = KeyboardType.Email,
                modifier = Modifier.fillMaxWidth()
            )
            KBTextField(
                value = password,
                onValueChange = onPasswordChange,
                placeholder = stringResource(R.string.sync_password_hint),
                keyboardType = KeyboardType.Password,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                KBButton(
                    label = if (busy) {
                        stringResource(R.string.sync_signing_in)
                    } else {
                        stringResource(R.string.sync_sign_in)
                    },
                    enabled = credentialsValid && !busy,
                    modifier = Modifier.weight(1f)
                ) {
                    SupabaseSync.signIn(context, email, password)
                }
                KBButton(
                    label = stringResource(R.string.sync_create_account),
                    enabled = credentialsValid && !busy,
                    modifier = Modifier.weight(1f)
                ) {
                    SupabaseSync.signUp(context, email, password)
                }
            }

            com.kennyb1201.kbstream.ui.sync.ForgotPasswordControl(
                email = email,
                modifier = Modifier.fillMaxWidth()
            )
            com.kennyb1201.kbstream.ui.sync.EmailOtpControl(
                email = email,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = stringResource(R.string.onboarding_footer_phone),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/**
 * One setup hand-off: a full-width tappable row rather than the TV's compact
 * strip, because on a phone the row IS the target and a thumb wants the whole
 * width of it.
 */
@Composable
private fun OnboardingSourceRowMobile(
    title: String,
    description: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    KBCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = KBShapePanel
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .background(KBAccent.copy(alpha = 0.16f), KBShapeCard)
                    .border(1.dp, KBAccent.copy(alpha = 0.4f), KBShapeCard)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = KBAccent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.padding(start = 14.dp)) {
                Text(
                    text = title,
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = description,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}
