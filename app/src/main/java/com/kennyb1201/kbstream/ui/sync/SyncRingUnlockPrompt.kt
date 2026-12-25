package com.kennyb1201.kbstream.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
import com.kennyb1201.kbstream.data.sync.secret.SyncSecretTrace
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBSecretField
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Whether one of the two ring dialogs may draw right now (2026-12-13, F1+F2).
 *
 * Pure, so the decision is a test rather than a reading of a composable. Two
 * separate facts feed it, and both come from field reports:
 *
 *  - [restoreSettled] is F1. A process starts with the ring in LOCKED and only
 *    learns otherwise when the local key restores, so a prompt drawn before that
 *    answered is a prompt drawn for a device that is not locked. The phone report
 *    is exactly that: "the sync password dialog keeps showing up in the
 *    background on phone behind the update dialog even after entering pw".
 *  - [launchDialogHeld] is F2. The update popup and these two dialogs are
 *    separate windows, and nothing ordered them, so the password prompt drew
 *    under the update dialog. The update goes first (it is what the viewer saw
 *    first), the password waits for it to go.
 *
 * The genuinely locked device is untouched by both: once a restore answers with
 * no key, `ringState` is LOCKED and [restoreSettled] is true, which is the case
 * this prompt was built for (the 2026-12-12 Fire Stick downgrade).
 */
internal object SyncRingDialogRules {

    /** The password prompt's condition, whole. */
    fun shouldPromptUnlock(
        signedIn: Boolean,
        restoreSettled: Boolean,
        ringState: SyncKeyRing.State,
        profileCount: Int,
        skippedLocked: Int,
        dismissed: Boolean,
        launchDialogHeld: Boolean,
        postAuthGateActive: Boolean = false,
        postAuthSkipped: Boolean = false
    ): Boolean =
        signedIn &&
            restoreSettled &&
            !launchDialogHeld &&
            !postAuthGateActive &&
            // postAuthSkipped only silences the prompt while the post-auth gate
            // is still active (postAuthGateActive above). Once that gate is
            // gone, a still-LOCKED ring prompts in the same launch.
            !dismissed &&
            ringState == SyncKeyRing.State.LOCKED &&
            (profileCount == 0 || skippedLocked > 0)

    /** The reconnect notice's condition, whole. It offers no password. */
    fun shouldShowReconnect(
        signedIn: Boolean,
        restoreSettled: Boolean,
        ringState: SyncKeyRing.State,
        dismissed: Boolean,
        launchDialogHeld: Boolean,
        postAuthGateActive: Boolean = false,
        postAuthSkipped: Boolean = false
    ): Boolean =
        signedIn &&
            restoreSettled &&
            !launchDialogHeld &&
            !postAuthGateActive &&
            !dismissed &&
            ringState == SyncKeyRing.State.NEEDS_RECONNECT
}

/** Explicit unlock door from the onboarding signed-in strip. */
internal object SyncRingUnlockTrigger {
    private val _requested = MutableStateFlow(false)
    val requested: StateFlow<Boolean> = _requested.asStateFlow()

    fun request() {
        _requested.value = true
    }

    fun clear() {
        _requested.value = false
    }
}

/** Whether the launch prompt was dismissed this launch, for diagnostics. */
internal object SyncRingPromptTrace {
    @Volatile
    var dismissed: Boolean = false

    @Volatile
    var reconnectDismissed: Boolean = false

    internal fun reset() {
        dismissed = false
        reconnectDismissed = false
    }
}

/**
 * The launch window's one-dialog arbiter (spec 2026-12-17, F4).
 *
 * The kids time lock is already handled outside the gate (nothing here composes
 * while the veil is up). Among the remaining launch dialogs, the order is:
 *
 *  1. Sync ring unlock / reconnect / sync password gate (functional)
 *  2. Setup-transfer approval (a person is waiting on the other end)
 *  3. Update Offer popup
 *
 * Each dialog registers a request while its own condition is eligible; [decide]
 * is pure and picks the highest-priority request. Only the holder composes its
 * Dialog, so two windows never stack and a queued dialog consumes nothing.
 */
internal object LaunchDialogGate {

    enum class Priority(val rank: Int) {
        KIDS_TIME_LOCK(1),
        SYNC_KEYS(2),
        SETUP_APPROVAL(3),
        UPDATE_OFFER(4)
    }

    /** One launch dialog's claim on the slot; ordinal breaks same-priority ties. */
    enum class Request(val priority: Priority, val diagnosticName: String) {
        SYNC_UNLOCK(Priority.SYNC_KEYS, "sync-unlock"),
        SYNC_RECONNECT(Priority.SYNC_KEYS, "sync-reconnect"),
        SYNC_PASSWORD_GATE(Priority.SYNC_KEYS, "sync-password"),
        SETUP_APPROVAL(Priority.SETUP_APPROVAL, "setup"),
        UPDATE_OFFER(Priority.UPDATE_OFFER, "offer")
    }

    /** Pure arbitration: the highest-priority eligible request wins. */
    fun decide(eligible: Set<Request>): Request? =
        eligible.minWithOrNull(compareBy<Request>({ it.priority.rank }, { it.ordinal }))

    private val _requests = MutableStateFlow<Map<Request, Int>>(emptyMap())
    val activeRequests: StateFlow<Map<Request, Int>> = _requests.asStateFlow()

    private val _holder = MutableStateFlow<Request?>(null)
    val holder: StateFlow<Request?> = _holder.asStateFlow()

    private val _updateDialogShowing = MutableStateFlow(false)

    /** Legacy boolean for the Offer-only holder; the arbiter above is the rule. */
    val updateDialogShowing: StateFlow<Boolean> = _updateDialogShowing.asStateFlow()

    val holderDiagnosticName: String get() = _holder.value?.diagnosticName ?: "none"

    fun request(request: Request) {
        synchronized(this) {
            val next = _requests.value.toMutableMap()
            next[request] = (next[request] ?: 0) + 1
            _requests.value = next
            recompute(next)
        }
    }

    fun release(request: Request) {
        synchronized(this) {
            val next = _requests.value.toMutableMap()
            val count = (next[request] ?: 0) - 1
            if (count > 0) next[request] = count else next.remove(request)
            _requests.value = next
            recompute(next)
        }
    }

    private fun recompute(requests: Map<Request, Int>) {
        val active = requests.filterValues { it > 0 }
        _holder.value = decide(active.keys)
        _updateDialogShowing.value = (active[Request.UPDATE_OFFER] ?: 0) > 0
    }

    fun granted(request: Request): Boolean = _holder.value == request

    /** True when another request at [priority] or above holds/wants the slot. */
    fun heldAtOrAbove(
        priority: Priority,
        except: Request? = null,
        requests: Map<Request, Int> = _requests.value
    ): Boolean = requests.any { (request, count) ->
        count > 0 && request != except && request.priority.rank <= priority.rank
    }

    /** Legacy entry point for the Offer popup's old hold flag. */
    fun noteUpdateDialog(showing: Boolean) {
        if (showing) request(Request.UPDATE_OFFER) else release(Request.UPDATE_OFFER)
    }
}

/** Registers one launch dialog's claim and reports whether it owns the slot. */
@Composable
internal fun LaunchDialogAdmission(
    request: LaunchDialogGate.Request,
    active: Boolean = true
): Boolean {
    val holder by LaunchDialogGate.holder.collectAsStateWithLifecycle()
    DisposableEffect(request, active) {
        if (active) LaunchDialogGate.request(request)
        onDispose { if (active) LaunchDialogGate.release(request) }
    }
    return active && holder == request
}

/**
 * Asks for the account password when the app is signed in but this device holds
 * no data key and has no profiles to show (release blocker spec 2026-12-12, the
 * Fire Stick downgrade report).
 *
 * What the field saw: a downgrade wiped the token store, the re-upgrade restored
 * the SESSION (the token-store fix) but not the DEK, and the app opened on an
 * empty screen - `profiles: 0`, `ring=locked` - with no way to fix it except
 * signing out and in again. This dialog IS that way: same password, same
 * [SupabaseSync.unlockRingWithPassword] path the sign-in uses, then one
 * pull/push pass, and the profiles come back.
 *
 * It first appeared for the case that cannot explain itself (no profiles at all).
 * The 2026-12-13 field report added the other half: Dad's profile was on the Fire
 * Stick, but the tracker keys saved on the other devices never arrived, because a
 * locked ring cannot open the account's SECRET rows - and nothing on screen said
 * why. So the prompt also fires when the pull skipped SECRET rows for want of a
 * key ([SyncSecretTrace.skippedLockedFlow]). A device that holds its own data key
 * is UNLOCKED and never sees it, a device whose account has nothing secret never
 * sees it either, and "Not now" leaves it until the next launch - it is a prompt,
 * not a lockout.
 */
@Composable
fun SyncRingUnlockPrompt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val ringState by SyncKeyRing.stateFlow.collectAsStateWithLifecycle()
    val restoreSettled by SyncKeyRing.restoreSettledFlow.collectAsStateWithLifecycle()
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()
    val skippedLocked by SyncSecretTrace.skippedLockedFlow.collectAsStateWithLifecycle()
    val launchDialogRequests by LaunchDialogGate.activeRequests.collectAsStateWithLifecycle()
    val launchDialogHeld = LaunchDialogGate.heldAtOrAbove(
        priority = LaunchDialogGate.Priority.SYNC_KEYS,
        except = LaunchDialogGate.Request.SYNC_UNLOCK,
        requests = launchDialogRequests
    )
    val postAuthGateActive by SupabaseSync.postAuthGate.collectAsStateWithLifecycle()
    val postAuthSkipped by SupabaseSync.postAuthSkipped.collectAsStateWithLifecycle()
    val manualRequest by SyncRingUnlockTrigger.requested.collectAsStateWithLifecycle()

    // Process/launch scoped, not saveable: NOT NOW silences this launch only,
    // and a restored saved-state must not keep it silent on the next launch.
    var dismissed by remember { mutableStateOf(false) }
    SideEffect { SyncRingPromptTrace.dismissed = dismissed }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    val signedIn = authState is SupabaseSync.AuthState.SignedIn
    // F-locked (2026-12-13): two cases, one cause. An empty profile list is the
    // old one; a device that HAS profiles but skipped the account's SECRET rows
    // because it holds no key is the field report this widens for. A device with
    // nothing secret in the account sees neither, so it is not nagged.
    //
    // F1 and F2 (2026-12-13) are in the rule, not here: no prompt until a restore
    // has answered, and none while the update dialog holds the launch window.
    val needsPassword =
        SyncRingDialogRules.shouldPromptUnlock(
            signedIn = signedIn,
            restoreSettled = restoreSettled,
            ringState = ringState,
            profileCount = profiles.size,
            skippedLocked = skippedLocked,
            dismissed = dismissed,
            launchDialogHeld = launchDialogHeld,
            postAuthGateActive = postAuthGateActive != null,
            postAuthSkipped = postAuthSkipped
        ) || (manualRequest && signedIn && !launchDialogHeld)
    if (!needsPassword) return
    if (!LaunchDialogAdmission(LaunchDialogGate.Request.SYNC_UNLOCK)) return

    SyncDialog(
        title = stringResource(R.string.sync_ring_unlock_title),
        onDismissRequest = { /* Explicit buttons only: this is a decision. */ }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.sync_ring_unlock_body),
                color = KBTextLo
            )
            val signedInState = authState as? SupabaseSync.AuthState.SignedIn
            if (signedInState != null && signedInState.method == "google") {
                Text(
                    text = stringResource(R.string.sync_ring_unlock_google_note),
                    color = KBTextLo,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            KBSecretField(
                value = password,
                onValueChange = {
                    password = it
                    failed = false
                },
                placeholder = stringResource(R.string.password_placeholder),
                keepFocusOnDone = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            )
            if (failed) {
                Text(
                    text = stringResource(R.string.sync_ring_unlock_failed),
                    color = KBDanger,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 10.dp)
            ) {
                KBButton(
                    label = if (busy) {
                        stringResource(R.string.sync_password_unlocking)
                    } else {
                        stringResource(R.string.sync_password_unlock_button)
                    },
                    enabled = !busy && password.isNotBlank(),
                    onClick = {
                        busy = true
                        failed = false
                        scope.launch {
                            val opened = runCatching {
                                SupabaseSync.unlockRingWithPassword(context, password)
                            }.getOrDefault(false)
                            busy = false
                            if (opened) {
                                password = ""
                                dismissed = true
                                SyncRingUnlockTrigger.clear()
                                SyncRingPromptTrace.dismissed = true
                            } else {
                                failed = true
                            }
                        }
                    }
                )
                KBButton(
                    label = stringResource(R.string.sync_password_not_now),
                    enabled = !busy,
                    onClick = {
                        dismissed = true
                        SyncRingUnlockTrigger.clear()
                        SyncRingPromptTrace.dismissed = true
                    }
                )
            }
        }
    }
}

/**
 * The same explanation for the OTHER unopenable state: the account's key row is
 * present but this device cannot unwrap it (a password reset, or a row changed
 * elsewhere). A password will not help here, so the line names the way back
 * instead of offering a field that must fail.
 */
@Composable
fun SyncRingReconnectNotice() {
    val authState by SupabaseSync.authState.collectAsStateWithLifecycle()
    val ringState by SyncKeyRing.stateFlow.collectAsStateWithLifecycle()
    val restoreSettled by SyncKeyRing.restoreSettledFlow.collectAsStateWithLifecycle()
    val launchDialogRequests by LaunchDialogGate.activeRequests.collectAsStateWithLifecycle()
    val launchDialogHeld = LaunchDialogGate.heldAtOrAbove(
        priority = LaunchDialogGate.Priority.SYNC_KEYS,
        except = LaunchDialogGate.Request.SYNC_RECONNECT,
        requests = launchDialogRequests
    )
    val postAuthGateActive by SupabaseSync.postAuthGate.collectAsStateWithLifecycle()
    val postAuthSkipped by SupabaseSync.postAuthSkipped.collectAsStateWithLifecycle()
    var dismissed by remember { mutableStateOf(false) }

    val signedIn = authState is SupabaseSync.AuthState.SignedIn
    // Same two gates as the prompt above: a restore must have answered, and the
    // update dialog owns the launch window while it is up (F2).
    val showing =
        SyncRingDialogRules.shouldShowReconnect(
            signedIn = signedIn,
            restoreSettled = restoreSettled,
            ringState = ringState,
            dismissed = dismissed,
            launchDialogHeld = launchDialogHeld,
            postAuthGateActive = postAuthGateActive != null,
            postAuthSkipped = postAuthSkipped
        )
    if (!showing) return
    if (!LaunchDialogAdmission(LaunchDialogGate.Request.SYNC_RECONNECT)) return

    SyncRingReconnectDialog(
        onDismiss = {
            dismissed = true
            SyncRingPromptTrace.reconnectDismissed = true
        }
    )
}

/** The reconnect / start-fresh dialog, shared by the launch notice and Settings. */
@Composable
fun SyncRingReconnectDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var confirmStart by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    SyncDialog(
        title = stringResource(R.string.sync_ring_reconnect_title),
        onDismissRequest = { if (!busy) onDismiss() }
    ) {
        Column {
            Text(
                text = stringResource(R.string.sync_ring_reconnect_body),
                color = KBTextLo
            )
            if (confirmStart) {
                KBSecretField(
                    value = password,
                    onValueChange = { password = it; failed = false },
                    placeholder = stringResource(
                        R.string.sync_ring_new_password_placeholder
                    ),
                    keepFocusOnDone = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                )
                Text(
                    text = stringResource(R.string.sync_ring_reconnect_warning),
                    color = KBDanger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            if (failed) {
                Text(
                    text = stringResource(R.string.sync_ring_reconnect_failed),
                    color = KBDanger,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 10.dp)
            ) {
                if (!confirmStart) {
                    KBButton(
                        label = stringResource(R.string.sync_ring_start_fresh),
                        onClick = { confirmStart = true }
                    )
                } else {
                    KBButton(
                        label = if (busy) {
                            stringResource(R.string.sync_ring_starting)
                        } else {
                            stringResource(R.string.sync_ring_start_fresh_now)
                        },
                        enabled = !busy && password.length >= 6,
                        onClick = {
                            busy = true
                            failed = false
                            scope.launch {
                                val result = runCatching {
                                    SupabaseSync.startFreshSecretKeyRing(context, password)
                                }
                                busy = false
                                if (result.isSuccess) {
                                    password = ""
                                    onDismiss()
                                } else {
                                    failed = true
                                }
                            }
                        }
                    )
                }
                KBButton(
                    label = stringResource(R.string.sync_password_not_now),
                    enabled = !busy,
                    onClick = onDismiss
                )
            }
        }
    }
}
