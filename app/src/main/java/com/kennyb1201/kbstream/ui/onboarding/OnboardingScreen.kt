package com.kennyb1201.kbstream.ui.onboarding

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBTextField
import com.kennyb1201.kbstream.ui.components.rememberSettledGlow
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBFocusButton
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBFocusRow
import androidx.compose.foundation.shape.CircleShape
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.android.awaitFrame
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Frames to keep asking for a focus target before giving up (the verified-retry
 * loop [KBStatusMessage] documents: `requestFocus()` reports a node that is not
 * attached yet by returning false rather than by throwing, and this screen's
 * targets land a frame or two after the composable that wants them).
 */
private const val ONBOARDING_FOCUS_ATTEMPTS = 12

/** First-run completion flag — lives in its own prefs file. */
object OnboardingPrefs {

    private const val PREFS = "kbstream_onboarding"
    private const val KEY_COMPLETE = "complete"

    fun isComplete(context: Context): Boolean =
        Prefs.file(context, PREFS)
            .getBoolean(KEY_COMPLETE, false)

    fun setComplete(context: Context, complete: Boolean) {
        // commit(), not apply(): the flag is one-way and written exactly once
        // per device, so the write costs nothing here - and apply() leaves a
        // window where a process killed between the tap and the flush came back
        // to a first-run screen the viewer had already finished (onboarding I2).
        Prefs.file(context, PREFS)
            .edit()
            .putBoolean(KEY_COMPLETE, complete)
            .commit()
    }
}

/**
 * First-run welcome screen shown until the user taps "Start Browsing".
 *
 * Two panes rather than one column, and that is a layout fix, not a taste one.
 * The TV canvas is ~960x540dp whatever the panel resolution (1080p reports at
 * 2px/dp, 4K at 4), so a single column stacking the welcome copy, the three
 * setup cards, the account form and the start button came to roughly 800dp of
 * content against 540dp of screen. Everything past the first setup card ran off
 * the bottom edge with nothing to scroll — the account form and "Start
 * Browsing" itself were unreachable from the D-pad, the same failure the
 * Settings rail documents. The TV is wide and short, so the fix is to use the
 * width it has: the account form on the left, the source rows in their own
 * column on the right, and both fit with room to spare.
 *
 * The account step is the FIRST of the four options, ahead of the three source
 * hand-offs. It is the only one that can arrive already finished — on a second
 * TV, signing in brings this device's add-ons, IPTV and settings *from* the
 * account, so the source rows are usually not needed at all. They stay for an
 * install with nothing to inherit, and for adding a source afterwards.
 *
 * It never blocks: every action hands off to a real screen, signing in is
 * optional, and the user can finish setup later from Settings. The scroll is
 * insurance for a larger system font scale rather than something anyone should
 * need — focus scrolls the focused control into view on its own.
 *
 * The account form's text is owned by the CALLER, not by this screen: the caller
 * composes this screen only while Home is the current screen, so a `remember`
 * here was discarded the moment a setup row handed off to Add-ons, Live TV or
 * Simkl — type the credentials, tap a row to check something first, come back,
 * and both fields were blank (onboarding C1). See MainActivity's onboarding
 * branch for why the hoisted pair is a plain `remember` rather than a
 * `rememberSaveable`.
 */
@Composable
fun OnboardingScreen(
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
    // The anime trackers open a dialog of their own (spec audit 2026-11-18,
    // Onboarding L2): MAL, AniList and Kitsu were connectable only from
    // Settings, so a first run could not set any of them up.
    var showAnimeTrackers by remember { mutableStateOf(false) }
    // Nothing claimed focus on entry, so the first D-pad press landed on the
    // email field - the first focusable - and its default openKeyboardOnFocus
    // threw the full-screen IME over the welcome copy. Setup now opens on the
    // first SOURCE hand-off instead (the row below), and the two account fields
    // are set not to open the keyboard on focus by themselves.
    val entryFocusRequester = remember { FocusRequester() }
    // Where focus lands when a sign-in finishes and the account form is replaced
    // by the "SIGNED IN" strip: the strip carries no focusable node, so without
    // an explicit re-aim the D-pad is left with nothing (see OnboardingAccountPanel).
    val startBrowsingFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        var landed = false
        var attempts = 0
        while (!landed && attempts < ONBOARDING_FOCUS_ATTEMPTS) {
            awaitFrame()
            landed = runCatching { entryFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 48.dp, vertical = 24.dp)
        ) {
            Column(modifier = Modifier.width(392.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .background(KBAccent.copy(alpha = 0.18f), CircleShape)
                            .border(1.dp, KBAccent.copy(alpha = 0.35f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = KBAccent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.splash_wordmark),
                        color = KBAccent,
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 6.sp,
                        modifier = Modifier.padding(start = 12.dp)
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

                Spacer(modifier = Modifier.height(18.dp))

                // The account step comes FIRST, ahead of the three source
                // hand-offs, because it is the only step that can arrive
                // already finished: signing in brings this device's add-ons,
                // IPTV and settings from the account. It also used to be
                // reachable only from Settings → Sync, so a new install on a
                // second TV had no obvious way to get any of it.
                OnboardingAccountPanel(
                    email = email,
                    onEmailChange = onEmailChange,
                    password = password,
                    onPasswordChange = onPasswordChange,
                    signedInFocusRequester = startBrowsingFocusRequester
                )
            }

            Spacer(modifier = Modifier.width(34.dp))

            Column(modifier = Modifier.weight(1f)) {
                OnboardingSourceRow(
                    title = stringResource(R.string.onboarding_add_addons_title),
                    description = stringResource(R.string.onboarding_add_addons_description),
                    icon = Icons.Filled.Add,
                    onClick = onOpenAddons,
                    // The screen's entry focus (see the requester above).
                    focusRequester = entryFocusRequester
                )
                Spacer(modifier = Modifier.height(10.dp))
                OnboardingSourceRow(
                    title = stringResource(R.string.onboarding_live_tv_title),
                    description = stringResource(R.string.onboarding_live_tv_description),
                    icon = Icons.Filled.LiveTv,
                    onClick = onOpenGuide
                )
                Spacer(modifier = Modifier.height(10.dp))
                OnboardingSourceRow(
                    title = stringResource(R.string.onboarding_connect_simkl_title),
                    description = stringResource(R.string.onboarding_connect_simkl_description),
                    icon = Icons.Filled.Sync,
                    onClick = onOpenSimkl
                )
                Spacer(modifier = Modifier.height(10.dp))
                // m8: Trakt had no row here at all while Simkl did, so the
                // second tracker could only be found in Settings → Trackers.
                // Same hand-off shape, its own page and its own token store.
                OnboardingSourceRow(
                    title = stringResource(R.string.onboarding_connect_trakt_title),
                    description = stringResource(R.string.onboarding_connect_trakt_description),
                    icon = Icons.Filled.Sync,
                    onClick = onOpenTrakt
                )
                Spacer(modifier = Modifier.height(10.dp))
                // The two hand-offs a first run was missing (spec audit
                // 2026-11-18, Onboarding L2): BingeCat has a page of its own,
                // and the three anime trackers share one dialog because they
                // are the same kind of step with a different account.
                OnboardingSourceRow(
                    title = stringResource(R.string.onboarding_connect_bingecat_title),
                    description = stringResource(R.string.onboarding_connect_bingecat_description),
                    icon = Icons.Filled.Sync,
                    onClick = onOpenBingeCat
                )
                Spacer(modifier = Modifier.height(10.dp))
                OnboardingSourceRow(
                    title = stringResource(R.string.onboarding_anime_trackers_title),
                    description = stringResource(R.string.onboarding_anime_trackers_description),
                    icon = Icons.Filled.AccountCircle,
                    onClick = { showAnimeTrackers = true }
                )

                Spacer(modifier = Modifier.height(22.dp))

                var startBrowsingFocused by remember { mutableStateOf(false) }
                androidx.tv.material3.Surface(
                    onClick = onFinish,
                    shape = ClickableSurfaceDefaults.shape(shape = KBShapePill),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = KBAccent,
                        contentColor = KBVoid,
                        focusedContainerColor = KBAccent,
                        focusedContentColor = KBVoid,
                        pressedContainerColor = KBAccent.copy(alpha = 0.85f),
                        pressedContentColor = KBVoid
                    ),
                    scale = ClickableSurfaceDefaults.scale(
                        focusedScale = KBFocusButton,
                        pressedScale = KBFocusPressed
                    ),
                    glow = ClickableSurfaceDefaults.glow(
                        focusedGlow = rememberSettledGlow(
                            focused = startBrowsingFocused,
                            elevation = KBFocusGlowSmall
                        )
                    ),
                    // Where focus is re-aimed when a sign-in finishes and the
                    // account form it was inside is replaced (see
                    // OnboardingAccountPanel).
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(startBrowsingFocusRequester)
                        .onFocusChanged {
                            startBrowsingFocused = it.isFocused || it.hasFocus
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 13.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = KBVoid,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.onboarding_start_browsing),
                            color = KBVoid,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 10.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.onboarding_skip_note),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        // The three anime trackers, in one dialog rather than three rows on the
        // page (spec audit 2026-11-18, Onboarding L2). The rows and their
        // connect dialogs are Settings' own composable, so a first-run connect
        // can never drift from the one in Settings - the same code, the same
        // flows, the same disconnect rules.
        if (showAnimeTrackers) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { showAnimeTrackers = false }
            ) {
                androidx.tv.material3.Surface(
                    shape = KBShapeDialog,
                    colors = SurfaceDefaults.colors(
                        containerColor = KBSurfaceRaised,
                        contentColor = KBTextHi
                    ),
                    modifier = Modifier
                        .width(540.dp)
                        .kbDialogPlate(KBShapeDialog)
                ) {
                    Column(modifier = Modifier.padding(22.dp)) {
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
                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                        )
                        com.kennyb1201.kbstream.ui.settings.AnimeTrackerRows(
                            phone = false,
                            row = { label, description, onClick ->
                                OnboardingSourceRow(
                                    title = label,
                                    description = description,
                                    icon = Icons.Filled.AccountCircle,
                                    onClick = onClick
                                )
                            }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OnboardingSourceRow(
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
 * "KBStream account" is the user-facing name for it — the backend behind it is
 * an implementation detail the user never has to know. Mirrors the Settings →
 * Sync form (same calls, same email + 6-character-password rule) so the two
 * cannot drift; the panel swaps itself for a confirmation strip once signed in,
 * and the app's own auth hooks start the first sync from there.
 *
 * [signedInFocusRequester] belongs to the START BROWSING card below the panel.
 * Signing in replaces this whole form with the "SIGNED IN" strip, which holds
 * no focusable node of its own, so the D-pad would be left with nowhere to be;
 * focus is re-aimed there the moment the form goes away.
 *
 * The typed credentials arrive from the caller (see [OnboardingScreen]), and
 * `busy` stays here: it is derived from the auth state, which lives in
 * SupabaseSync and outlives this panel either way.
 */
@Composable
private fun OnboardingAccountPanel(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    signedInFocusRequester: FocusRequester
) {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val syncError by SupabaseSync.syncError.collectAsStateWithLifecycle()

    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(authState) {
        busy = authState is SupabaseSync.AuthState.SigningIn
    }

    val signedIn = authState as? SupabaseSync.AuthState.SignedIn

    // The SECOND focus drop of the sign-in round trip: the form (and the button
    // the viewer just pressed) is replaced by the signed-in strip, which is not
    // focusable at all. Seeded with the state the panel opened in, so a profile
    // that is ALREADY signed in does not steal the entry focus this screen just
    // placed on its first setup row - only the transition re-aims.
    var wasSignedIn by remember { mutableStateOf(signedIn != null) }
    LaunchedEffect(signedIn != null) {
        val nowSignedIn = signedIn != null
        val changed = nowSignedIn != wasSignedIn
        wasSignedIn = nowSignedIn
        if (!changed || !nowSignedIn) return@LaunchedEffect
        var landed = false
        var attempts = 0
        while (!landed && attempts < ONBOARDING_FOCUS_ATTEMPTS) {
            awaitFrame()
            landed = runCatching { signedInFocusRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }
    val credentialsValid = email.isNotBlank() && password.length >= 6
    val shape = KBShapePanel

    androidx.tv.material3.Surface(
        // Plain (non-clickable) Surface: it takes a Shape, SurfaceColors and a
        // Border, not the Clickable*Defaults variants the rows beside it use.
        shape = shape,
        colors = SurfaceDefaults.colors(
            containerColor = KBSurface.copy(alpha = 0.95f),
            contentColor = KBTextHi
        ),
        border = Border(
            border = BorderStroke(1.dp, KBAccent.copy(alpha = 0.28f)),
            shape = shape
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .background(KBAccent.copy(alpha = 0.18f), CircleShape)
                        .border(
                            1.dp,
                            if (signedIn != null) KBAccent.copy(alpha = 0.35f)
                            else KBTextLo.copy(alpha = 0.18f),
                            CircleShape
                        )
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
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            if (signedIn == null) {
                (authState as? SupabaseSync.AuthState.Error)?.let { error ->
                    Text(
                        text = error.message,
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
                syncError?.takeIf { authState !is SupabaseSync.AuthState.Error }?.let { err ->
                    Text(
                        text = err,
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                if (SupabaseSync.isTvPairingConfigured()) {
                    com.kennyb1201.kbstream.ui.sync.TvPairingSignInControl(
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    Text(
                        text = com.kennyb1201.kbstream.ui.sync.GOOGLE_SIGN_IN_NOTE,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                // Stacked, like Settings → Sync: two fields side by side in a
                // column this narrow would put the password's own placeholder
                // out of view.
                KBTextField(
                    value = email,
                    onValueChange = onEmailChange,
                    placeholder = stringResource(R.string.email_placeholder),
                    keyboardType = KeyboardType.Email,
                    // Committing a field must not drop focus, or the next
                    // D-pad Down escapes the form (same as Settings → Sync).
                    keepFocusOnDone = true,
                    // The first D-pad press of a first run landed on this field,
                    // and its default openKeyboardOnFocus threw the full-screen
                    // IME over the welcome copy before the viewer had read a
                    // word. Focus now passes over the form silently; OK starts
                    // editing and Done ends it (the settings-search rule).
                    openKeyboardOnFocus = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                )
                KBTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    placeholder = stringResource(R.string.sync_password_hint),
                    keyboardType = KeyboardType.Password,
                    visualTransformation = PasswordVisualTransformation(),
                    keepFocusOnDone = true,
                    openKeyboardOnFocus = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                )

                // m8: the press on a not-ready button says why it did nothing.
                // The card is reachable either way, so a D-pad user who lands
                // here learns the rule instead of finding a node that is not
                // there at all.
                var blockedNote by remember { mutableStateOf<String?>(null) }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    OnboardingActionButton(
                        label = if (busy) {
                            stringResource(R.string.sync_signing_in)
                        } else {
                            stringResource(R.string.sync_sign_in)
                        },
                        credentialsValid = credentialsValid,
                        busy = busy,
                        onBlocked = {
                            blockedNote = kbResources.getString(
                                R.string.onboarding_invalid_credentials_note
                            )
                        }
                    ) {
                        SupabaseSync.signIn(context, email, password)
                    }
                    OnboardingActionButton(
                        label = stringResource(R.string.sync_create_account),
                        credentialsValid = credentialsValid,
                        busy = busy,
                        onBlocked = {
                            blockedNote = kbResources.getString(
                                R.string.onboarding_invalid_credentials_note
                            )
                        }
                    ) {
                        SupabaseSync.signUp(context, email, password)
                    }
                }
                com.kennyb1201.kbstream.ui.sync.ForgotPasswordControl(
                    email = email,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                com.kennyb1201.kbstream.ui.sync.EmailOtpControl(
                    email = email,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                blockedNote?.let { note ->
                    Text(
                        text = note,
                        color = KBDanger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                Text(
                    text = stringResource(R.string.onboarding_footer_tv),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

/**
 * The Settings → Sync button, with one difference that is the whole point of
 * this signature being split in two.
 *
 * [credentialsValid] says whether the form is ready, NOT whether the card is
 * drawn. It used to swap the focusable `KBCard` for a plain (unfocusable)
 * `Surface` while the form was incomplete, which made SIGN IN and CREATE
 * ACCOUNT unreachable by D-pad on a first run and said nothing about why (m8) -
 * and it is the same disposal that dropped focus mid-press when a single flag
 * was used. The card is always a card now: ready acts, not-ready explains
 * itself through [onBlocked], and [busy] only dims the label.
 */
@Composable
private fun OnboardingActionButton(
    label: String,
    credentialsValid: Boolean,
    busy: Boolean,
    onBlocked: () -> Unit,
    onClick: () -> Unit
) {
    val ready = credentialsValid && !busy
    KBCard(onClick = { if (ready) onClick() else onBlocked() }) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            // KBCard paints its content bright in both focus states (see
            // its own comment), and a form that is not ready must not read as
            // one that is.
            color = if (ready) KBTextHi else KBTextLo,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}

/**
 * One setup hand-off: a compact row rather than a tall card, so three of them
 * plus the welcome copy still fit above the start button on a 540dp canvas.
 */
@Composable
private fun OnboardingSourceRow(
    title: String,
    description: String,
    icon: ImageVector,
    onClick: () -> Unit,
    // Only the first row is given one: it is where the screen places entry
    // focus (see OnboardingScreen), so the D-pad has a home the moment setup
    // opens instead of landing on the account form.
    focusRequester: FocusRequester? = null
) {
    var rowFocused by remember { mutableStateOf(false) }
    androidx.tv.material3.Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = KBShapePill),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = KBSurfaceRaised.copy(alpha = 0.82f),
            contentColor = KBTextHi,
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBAccent,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBAccent
        ),
        // A row, not a card: it grows by the row step (the seven shared row
        // surfaces - add-ons, guide, library - all use KBFocusRow), and the
        // card step here made three stacked rows breathe like posters.
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusRow,
            pressedScale = KBFocusPressed
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, KBTextLo.copy(alpha = 0.18f)),
                shape = KBShapePill
            ),
            focusedBorder = Border(
                border = KBFocusBorder,
                shape = KBShapePill
            )
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = rowFocused,
                elevation = KBFocusGlowSmall
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { rowFocused = it.isFocused || it.hasFocus }
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .background(KBAccent.copy(alpha = 0.18f), CircleShape)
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
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = description,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}
