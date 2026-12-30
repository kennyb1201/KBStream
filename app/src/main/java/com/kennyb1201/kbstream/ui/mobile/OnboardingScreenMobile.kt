package com.kennyb1201.kbstream.ui.mobile

import android.app.Activity
import androidx.compose.foundation.Image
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.android.awaitFrame
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.reporting.CrashReportPrefs
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.data.sync.PrefsPayloadApplier
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.SyncAuthRules
import com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
import com.kennyb1201.kbstream.ui.onboarding.LegalLinks
import com.kennyb1201.kbstream.ui.onboarding.OnboardingCredentialRules
import com.kennyb1201.kbstream.ui.onboarding.OnboardingReturnTarget
import com.kennyb1201.kbstream.ui.onboarding.rememberOnboardingRowStates
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.touch.KBTextField
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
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
import com.kennyb1201.kbstream.ui.theme.KBOnAccent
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
    onFinish: () -> Unit,
    commitFailed: Boolean = false
) {
    // The two hand-offs this page was missing (spec audit 2026-11-18,
    // Onboarding L2) - see the TV page, which draws the same pair.
    val context = LocalContext.current
    var showAnimeTrackers by remember { mutableStateOf(false) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    var showRegionPicker by remember { mutableStateOf(false) }
    var showSetupFromDevice by remember { mutableStateOf(false) }
    var setupDone by remember { mutableStateOf(false) }
    val syncedRevision by PrefsPayloadApplier.revision.collectAsStateWithLifecycle()
    var appLanguage by remember(syncedRevision) { mutableStateOf(AppPreferences.getAppLanguage(context)) }
    var appRegion by remember(syncedRevision) { mutableStateOf(AppPreferences.getAppRegion(context)) }
    var crashEnabled by remember { mutableStateOf(CrashReportPrefs.enabled(context)) }
    val rowStates = rememberOnboardingRowStates()
    val rowPositions = remember { mutableStateMapOf<String, Int>() }

    MobileTheme {
        val scrollState = rememberScrollState()
        LaunchedEffect(Unit) {
            val target = OnboardingReturnTarget.consume()
            if (target != null) {
                awaitFrame()
                rowPositions[target]?.let { y ->
                    scrollState.scrollTo(y.coerceAtLeast(0))
                }
            }
        }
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(R.drawable.ic_brand_mark),
                            contentDescription = null,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = stringResource(R.string.splash_wordmark),
                            color = KBAccentText,
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                            modifier = Modifier.padding(start = 10.dp)
                        )
                    }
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
                    onPasswordChange = onPasswordChange,
                    onSignedOut = { onPasswordChange("") }
                )

                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_language_region_title),
                    description = stringResource(
                        R.string.onboarding_language_region_description,
                        AppLanguage.label(appLanguage),
                        AppRegion.label(appRegion)
                    ),
                    icon = Icons.Filled.AccountCircle,
                    onClick = { showLanguagePicker = true },
                    announcedStateOverride = stringResource(
                        R.string.onboarding_language_region_description,
                        AppLanguage.label(appLanguage),
                        AppRegion.label(appRegion)
                    ),
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["language"] = it.positionInParent().y.toInt()
                    }
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_region_title),
                    description = stringResource(
                        R.string.onboarding_region_description,
                        AppRegion.label(appRegion)
                    ),
                    icon = Icons.Filled.AccountCircle,
                    onClick = { showRegionPicker = true },
                    announcedStateOverride = stringResource(
                        R.string.onboarding_region_description,
                        AppRegion.label(appRegion)
                    )
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_setup_from_device_title),
                    description = stringResource(R.string.onboarding_setup_from_device_description),
                    icon = Icons.Filled.Sync,
                    onClick = {
                        OnboardingReturnTarget.mark("setup")
                        showSetupFromDevice = true
                    },
                    done = setupDone,
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["setup"] = it.positionInParent().y.toInt()
                    }
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_add_addons_title),
                    description = stringResource(R.string.onboarding_add_addons_description),
                    icon = Icons.Filled.Add,
                    onClick = {
                        OnboardingReturnTarget.mark("addons")
                        onOpenAddons()
                    },
                    done = rowStates.addons,
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["addons"] = it.positionInParent().y.toInt()
                    }
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_live_tv_title),
                    description = stringResource(R.string.onboarding_live_tv_description),
                    icon = Icons.Filled.LiveTv,
                    onClick = {
                        OnboardingReturnTarget.mark("live")
                        onOpenGuide()
                    },
                    done = rowStates.liveTv,
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["live"] = it.positionInParent().y.toInt()
                    }
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_connect_simkl_title),
                    description = stringResource(R.string.onboarding_connect_simkl_description),
                    icon = Icons.Filled.Sync,
                    onClick = {
                        OnboardingReturnTarget.mark("simkl")
                        onOpenSimkl()
                    },
                    done = rowStates.simkl,
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["simkl"] = it.positionInParent().y.toInt()
                    }
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_connect_trakt_title),
                    description = stringResource(R.string.onboarding_connect_trakt_description),
                    icon = Icons.Filled.Sync,
                    onClick = {
                        OnboardingReturnTarget.mark("trakt")
                        onOpenTrakt()
                    },
                    done = rowStates.trakt,
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["trakt"] = it.positionInParent().y.toInt()
                    }
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_connect_bingecat_title),
                    description = stringResource(R.string.onboarding_connect_bingecat_description),
                    icon = Icons.Filled.Sync,
                    onClick = {
                        OnboardingReturnTarget.mark("bingecat")
                        onOpenBingeCat()
                    },
                    done = rowStates.bingecat,
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["bingecat"] = it.positionInParent().y.toInt()
                    }
                )
                OnboardingSourceRowMobile(
                    title = stringResource(R.string.onboarding_anime_trackers_title),
                    description = stringResource(R.string.onboarding_anime_trackers_description),
                    icon = Icons.Filled.AccountCircle,
                    onClick = {
                        OnboardingReturnTarget.mark("anime")
                        showAnimeTrackers = true
                    },
                    done = rowStates.anime,
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["anime"] = it.positionInParent().y.toInt()
                    }
                )
                OnboardingToggleRowMobile(
                    title = stringResource(R.string.onboarding_crash_title),
                    description = stringResource(R.string.onboarding_crash_description),
                    checked = crashEnabled,
                    onClick = {
                        val next = !crashEnabled
                        crashEnabled = next
                        CrashReportPrefs.setEnabled(context, next)
                    },
                    modifier = Modifier.onGloballyPositioned {
                        rowPositions["crash"] = it.positionInParent().y.toInt()
                    }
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
                        contentColor = KBOnAccent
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
                if (commitFailed) {
                    Text(
                        text = stringResource(R.string.onboarding_completion_failed),
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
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
                    Column(
                        modifier = Modifier
                            .heightIn(max = 480.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(18.dp)
                    ) {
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

        if (showLanguagePicker) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { showLanguagePicker = false }) {
                AppLanguagePickerPanelMobile(
                    selected = appLanguage,
                    onSelect = { code ->
                        val previous = appLanguage
                        appLanguage = code
                        AppPreferences.setAppLanguage(context, code)
                        showLanguagePicker = false
                        if (AppLanguage.languageChangesLocale(previous, code)) {
                            AppLanguage.requestFocusAfterRecreate("language.app")
                            (context as? Activity)?.recreate()
                        }
                    },
                    onDismiss = { showLanguagePicker = false }
                )
            }
        }
        if (showRegionPicker) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { showRegionPicker = false }) {
                AppRegionPickerPanelMobile(
                    selected = appRegion,
                    onSelect = { code ->
                        appRegion = code
                        AppPreferences.setAppRegion(context, code)
                        showRegionPicker = false
                    },
                    onDismiss = { showRegionPicker = false }
                )
            }
        }
        if (showSetupFromDevice) {
            com.kennyb1201.kbstream.ui.settings.SetupFromDeviceDialog(
                onDismiss = { showSetupFromDevice = false },
                onImported = { _ ->
                    setupDone = true
                    onFinish()
                }
            )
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
    onPasswordChange: (String) -> Unit,
    onSignedOut: () -> Unit = {}
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val syncError by SupabaseSync.syncError.collectAsStateWithLifecycle()
    val syncPhase by SupabaseSync.signedInSyncPhase.collectAsStateWithLifecycle()
    val ringState by SyncKeyRing.stateFlow.collectAsStateWithLifecycle()

    var passwordVisible by remember { mutableStateOf(false) }
    var confirmPassword by remember { mutableStateOf("") }
    var createMode by remember { mutableStateOf(false) }
    var blockedNote by remember { mutableStateOf<String?>(null) }
    val busy = authState is SupabaseSync.AuthState.SigningIn
    val restoring = authState is SupabaseSync.AuthState.Restoring
    val signedIn = authState as? SupabaseSync.AuthState.SignedIn
    val confirmation = authState as? SupabaseSync.AuthState.Confirmation
    val emailFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    val emailValid = OnboardingCredentialRules.isValidEmail(email)
    val passwordValid = OnboardingCredentialRules.isValidPassword(password)
    val credentialsValid = OnboardingCredentialRules.canSignIn(email, password)
    val createValid = OnboardingCredentialRules.canCreate(email, password, confirmPassword)
    val stripState = SyncAuthRules.signedInStripState(
        syncing = syncPhase == null || syncPhase == SyncAuthRules.SignedInStripState.SYNCING,
        failed = syncPhase == SyncAuthRules.SignedInStripState.FAILED,
        ringLocked = ringState == SyncKeyRing.State.LOCKED
    )
    LaunchedEffect(email, password, confirmPassword) {
        if (credentialsValid || (createMode && createValid)) blockedNote = null
    }
    val stripTitleRes = when {
        restoring -> R.string.onboarding_restoring_session
        signedIn != null -> when (stripState) {
            SyncAuthRules.SignedInStripState.SYNCED -> R.string.onboarding_signed_in_title
            SyncAuthRules.SignedInStripState.SYNCING -> R.string.onboarding_sync_syncing_title
            SyncAuthRules.SignedInStripState.FAILED -> R.string.onboarding_sync_failed_title
            SyncAuthRules.SignedInStripState.RING_LOCKED ->
                R.string.onboarding_sync_ring_locked_title
        }
        confirmation != null -> R.string.onboarding_account_created_title
        else -> R.string.onboarding_sign_in_title
    }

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
                    tint = KBAccentText,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(
                    text = stringResource(stripTitleRes),
                    color = if (signedIn != null || confirmation != null) KBAccentText else KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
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

        if (restoring) {
            Text(
                text = stringResource(R.string.onboarding_restoring_session),
                color = KBAccentText,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        } else if (signedIn == null) {
            confirmation?.let { success ->
                Text(
                    text = success.message,
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            (authState as? SupabaseSync.AuthState.Error)?.let { error ->
                Text(
                    text = error.message,
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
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
                focusRequester = emailFocus,
                imeAction = ImeAction.Next,
                onImeAction = { passwordFocus.requestFocus() },
                autofillContentType = ContentType.EmailAddress,
                isError = email.isNotEmpty() && !emailValid,
                errorText = if (email.isNotEmpty() && !emailValid) {
                    stringResource(R.string.onboarding_email_invalid_note)
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth()
            )
            KBTextField(
                value = password,
                onValueChange = onPasswordChange,
                placeholder = stringResource(R.string.sync_password_hint),
                keyboardType = KeyboardType.Password,
                focusRequester = passwordFocus,
                imeAction = if (createMode) ImeAction.Next else ImeAction.Done,
                onImeAction = if (createMode) {
                    { confirmFocus.requestFocus() }
                } else {
                    null
                },
                autofillContentType = if (createMode) {
                    ContentType.NewPassword
                } else {
                    ContentType.Password
                },
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                isError = password.isNotEmpty() && !passwordValid,
                errorText = if (password.isNotEmpty() && !passwordValid) {
                    stringResource(R.string.onboarding_password_invalid_note)
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth()
            )
            KBButton(
                label = stringResource(
                    if (passwordVisible) R.string.onboarding_hide_password
                    else R.string.onboarding_show_password
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                passwordVisible = !passwordVisible
            }
            if (createMode) {
                KBTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    placeholder = stringResource(R.string.onboarding_confirm_password_placeholder),
                    keyboardType = KeyboardType.Password,
                    focusRequester = confirmFocus,
                    imeAction = ImeAction.Done,
                    autofillContentType = ContentType.NewPassword,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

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
                    // Phone buttons never silently disable: press explains why.
                    enabled = !busy && !restoring,
                    modifier = Modifier.weight(1f)
                ) {
                    when {
                        !credentialsValid -> blockedNote = resources.getString(
                            when {
                                !emailValid -> R.string.onboarding_email_invalid_note
                                else -> R.string.onboarding_password_invalid_note
                            }
                        )
                        else -> SupabaseSync.signIn(context, email, password)
                    }
                }
                KBButton(
                    label = stringResource(R.string.sync_create_account),
                    enabled = !busy && !restoring,
                    modifier = Modifier.weight(1f)
                ) {
                    when {
                        !credentialsValid -> blockedNote = resources.getString(
                            when {
                                !emailValid -> R.string.onboarding_email_invalid_note
                                else -> R.string.onboarding_password_invalid_note
                            }
                        )
                        !createMode -> {
                            createMode = true
                            blockedNote = resources.getString(
                                R.string.onboarding_confirm_password_note
                            )
                        }
                        !OnboardingCredentialRules.passwordsMatch(password, confirmPassword) -> {
                            blockedNote = resources.getString(
                                R.string.onboarding_password_mismatch_note
                            )
                        }
                        else -> SupabaseSync.signUp(context, email, password)
                    }
                }
            }
            blockedNote?.let { note ->
                Text(
                    text = note,
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                KBButton(
                    label = stringResource(R.string.onboarding_privacy_policy),
                    modifier = Modifier.weight(1f)
                ) {
                    LegalLinks.open(context, LegalLinks.PRIVACY_URL)
                }
                KBButton(
                    label = stringResource(R.string.onboarding_terms),
                    modifier = Modifier.weight(1f)
                ) {
                    LegalLinks.open(context, LegalLinks.TERMS_URL)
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
        } else {
            when (stripState) {
                SyncAuthRules.SignedInStripState.SYNCING -> Text(
                    text = stringResource(R.string.onboarding_sync_syncing_title),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
                SyncAuthRules.SignedInStripState.SYNCED -> Text(
                    text = stringResource(R.string.onboarding_signed_in_title),
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodySmall
                )
                SyncAuthRules.SignedInStripState.FAILED -> {
                    Text(
                        text = stringResource(R.string.onboarding_sync_failed_title),
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Assertive
                        }
                    )
                    KBButton(
                        label = stringResource(R.string.action_retry),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SupabaseSync.retryInitialSync(context)
                    }
                }
                SyncAuthRules.SignedInStripState.RING_LOCKED -> {
                    Text(
                        text = stringResource(R.string.sync_ring_unlock_body),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    KBButton(
                        label = stringResource(R.string.sync_ring_unlock_title),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        com.kennyb1201.kbstream.ui.sync.SyncRingUnlockTrigger.request()
                    }
                }
            }
        }

        syncError?.takeIf { authState !is SupabaseSync.AuthState.Error }?.let { err ->
            Text(
                text = err,
                color = KBDanger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
            )
        }
        if (signedIn != null) {
            KBButton(
                label = if (stripState == SyncAuthRules.SignedInStripState.FAILED) {
                    stringResource(R.string.onboarding_switch_account)
                } else {
                    stringResource(R.string.sync_sign_out)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                onSignedOut()
                SupabaseSync.signOut(context)
            }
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    done: Boolean = false,
    announcedStateOverride: String? = null
) {
    val announcedState = announcedStateOverride ?: stringResource(
        if (done) R.string.onboarding_done_title else R.string.onboarding_row_not_done
    )
    KBCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .semantics { stateDescription = announcedState },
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
                    imageVector = if (done) Icons.Filled.Check else icon,
                    contentDescription = null,
                    tint = KBAccentText,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                Text(
                    text = title,
                    color = if (done) KBAccentText else KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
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
            if (done && announcedStateOverride == null) {
                Text(
                    text = stringResource(R.string.onboarding_done_title),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

/** Crash-reporting opt-out twin for phone. */
@Composable
private fun OnboardingToggleRowMobile(
    title: String,
    description: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stateText = stringResource(
        if (checked) R.string.settings_send_crash_reports_on
        else R.string.settings_send_crash_reports_off
    )
    KBCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .semantics {
                role = Role.Switch
                stateDescription = stateText
            },
        shape = KBShapePanel
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = description,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            Text(
                text = stateText,
                color = if (checked) KBAccentText else KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}
