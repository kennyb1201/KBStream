package com.kennyb1201.kbstream.ui.simkl

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.simkl.SimklRepository
import com.kennyb1201.kbstream.data.sync.KidsTimeGuard
import com.kennyb1201.kbstream.data.sync.ProfileBinding
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.ui.profiles.ParentPinSubmit
import com.kennyb1201.kbstream.ui.profiles.parentPinPromptSpec
import com.kennyb1201.kbstream.ui.profiles.submitParentPin as submitParentPinPrompt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SimklViewModel @Inject constructor(
    app: Application,
    private val repository: SimklRepository
) : AndroidViewModel(app) {

    private val appContext = app.applicationContext
    private val watchedStatusRepository = WatchedStatusRepository(appContext)
    private val guard = KidsTimeGuard

    private val _uiState = MutableStateFlow(
        SimklUiState(
            isConfigured = repository.isConfigured(),
            isConnected = repository.hasToken(),
            isLegacySession = repository.isLegacySession(),
            linkedElsewhereName = repository.linkOfferName(),
            statusMessage = if (repository.hasToken()) appContext.getString(R.string.simkl_status_connected) else null
        )
    )
    val uiState: StateFlow<SimklUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null

    /** Automatic code renewals since the viewer last asked for one (H1). */
    private var autoCodeRestarts = 0

    /** Drives the on-screen countdown for the code's own lifetime. */
    private var countdownJob: Job? = null

    /**
     * When the code on screen was issued, on the monotonic clock.
     *
     * Both the countdown and the poll loop measure against this rather than
     * against their own start, because a poll can be RESUMED (F4) after a
     * terminal failure - and a resumed poll that restarted its clock would let an
     * expired code keep polling for another fifteen minutes.
     */
    private var codeIssuedAtMs: Long = 0L

    /** B1: profile active when the current device-code flow started. */
    private var deviceFlowProfileId: String? = null

    /**
     * The PIN request, so a re-entry cancels the previous one.
     *
     * It used to be an unnamed launch: a double-tap left two createPinCode()
     * calls in flight, both wrote state, and the second startPolling() cancelled
     * the first poll - leaving a code on screen from the request that had been
     * discarded.
     */
    private var codeJob: Job? = null

    init {
        if (repository.hasToken()) {
            loadAccountInfo()
            loadContinueWatching()
            loadWatchedCounts()
        }
        observeProfileSwitches()
    }

    /**
     * Profile-switch reset: the token STORE is per-profile (scoped prefs,
     * re-read on every hasToken()/request), but this ViewModel is
     * activity-scoped and was showing the previous profile's snapshot
     * ("Connected" + their continue-watching/counts) after a switch — the
     * Simkl screen looked like one account was shared across profiles.
     * Re-derive the state from the incoming profile's token store and
     * reload its data; drop any in-flight device-code poll started under
     * the other profile.
     */
    private fun observeProfileSwitches() {
        viewModelScope.launch {
            var first = true
            com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
                .collect {
                    if (first) {
                        first = false
                        return@collect
                    }
                    pollJob?.cancel()
                    pollJob = null
                    codeJob?.cancel()
                    codeJob = null
                    countdownJob?.cancel()
                    countdownJob = null
                    val connected = repository.hasToken()
                    _uiState.value = SimklUiState(
                        isConfigured = repository.isConfigured(),
                        isConnected = connected,
                        isLegacySession = repository.isLegacySession(),
                        linkedElsewhereName = repository.linkOfferName(),
                        statusMessage = if (connected) appContext.getString(R.string.simkl_status_connected) else null
                    )
                    if (connected) {
                        loadAccountInfo()
                        loadContinueWatching()
                        loadWatchedCounts()
                    }
                }
        }
    }

    /**
     * Which Simkl account is connected. Best-effort: on failure the line
     * simply stays hidden. This is the ground truth the user checks to
     * confirm each profile carries its OWN account.
     */
    private fun loadAccountInfo(
        profileId: String? = ProfileStorage.activeProfileId(appContext)
    ) {
        viewModelScope.launch {
            ProfileBinding.withProfile(profileId) {
                val user = runCatchingCancellable { repository.getAccountInfo() }.getOrNull()
                // The link state's only content is this name, and this read is where
                // it becomes known on a device that just linked (F1). Saving it is
                // also what publishes the row: a V2 session saved a moment ago said
                // nothing, because it could not name the account yet.
                repository.saveAccountName(user?.name)
                _uiState.value = _uiState.value.copy(
                    accountName = user?.name,
                    linkedElsewhereName = repository.linkOfferName()
                )
            }
        }
    }

    /**
     * Library totals (movies / series watched) for the connect screen.
     * Best-effort: on failure the counters simply stay hidden.
     *
     * Cached by default (F3, spec 2026-11-30): screen init, profile switch and
     * connect success all take the cached path, so a visit no longer re-fires the
     * two heaviest Simkl reads. [force] is the explicit Refresh tap's request.
     */
    private fun loadWatchedCounts(
        force: Boolean = false,
        profileId: String? = ProfileStorage.activeProfileId(appContext)
    ) {
        viewModelScope.launch {
            ProfileBinding.withProfile(profileId) {
                val counts = runCatchingCancellable {
                    repository.getWatchedCounts(forceRefresh = force)
                }.getOrNull()
                counts?.let {
                    _uiState.value = _uiState.value.copy(watchedCounts = it)
                }
            }
        }
    }

    /**
     * Requests a code, after the parent gate.
     *
     * Linking an account is a parent-gated act on BOTH trackers (trackers C1):
     * Trakt's startConnect has always required the parent PIN on a kids
     * profile, while Simkl's link was ungated - so a kids profile could hook the
     * household's Simkl account up unaided and sync its watching into it. The
     * rule lives here rather than on the screens, so TV, mobile and any later
     * caller inherit it (Trakt's lives in its own ViewModel for the same
     * reason).
     *
     * Unlinking needs the same gate, and for the same reason (spec 2026-11-16,
     * kids-profile disconnect/reconnect F1/F2 - this paragraph used to say the
     * opposite). The old note claimed Simkl's DISCONNECT was hidden on a kids
     * profile "because it destroys the local watch corpus"; disconnect has not
     * wiped local data since playback spec C4/D1. `clearAuth()` revokes the V2
     * grant and drops the tracker session, and nothing else - so the restriction
     * was never about a wipe, it is about WHO may act. A kids profile gets both
     * controls, and both sit behind the parent PIN: RECONNECT is this same
     * device authorisation, DISCONNECT is the session drop.
     */
    fun generateCode() {
        // A deliberate request resets the automatic-renewal budget.
        autoCodeRestarts = 0
        pollJob?.cancel()
        codeJob?.cancel()

        // Checked here rather than only on the screen, the way Trakt's
        // startConnect does it: a build with no client id cannot request a code,
        // and its failure should be a sentence rather than the request's own
        // thrown error (trackers I2). Checked before the PIN - no PIN fixes a
        // build that was shipped without a client id.
        if (!repository.isConfigured()) {
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                errorMessage = appContext.getString(R.string.simkl_error_not_configured),
                statusMessage = null
            )
            return
        }

        if (ProfileManager.activeProfile.value?.kidsMaxAge != null) {
            requireParentPin(SimklParentAction.LINK)
            return
        }

        beginCodeRequest()
    }

    /**
     * The parent PIN entry on a kids profile.
     *
     * What happens after a correct PIN depends on WHAT was asked (see
     * [SimklParentAction]): a link or a reconnect starts the device
     * authorisation, a disconnect does not - it hands the screen the approval so
     * the confirmation it already draws can run the existing `disconnect()`
     * path. Nothing else about a correct PIN changes.
     */
    fun submitParentPin(pin: String) {
        if (!guard.verifyParentPin(pin)) {
            _uiState.value = _uiState.value.copy(pinError = true)
            return
        }
        runParentAction(_uiState.value.parentPinAction)
    }

    /**
     * The CREATE prompt's submit (F1/F2, 2026-11-17).
     *
     * A kids profile with no parent PIN on this device used to be told to go and
     * set one and left there. It now sets it here, through the SAME rules the
     * profile editors use ([parentPinPromptSpec] CREATE + [submitParentPin]), so a
     * short PIN, a mismatch and a failed write behave exactly as they do there:
     * shown inline, prompt stays open, nothing proceeds.
     *
     * An accepted PIN does not ask again in this session: the pressed act runs,
     * which is the same [runParentAction] a verified PIN reaches - a reconnect
     * starts the device flow, a disconnect hands back the approval the page's own
     * confirmation draws.
     */
    fun submitParentPinCreation(newPin: String, confirmPin: String) {
        val spec = parentPinPromptSpec(gated = true, credentialExists = guard.hasParentPin())
        val result = submitParentPinPrompt(
            spec = spec,
            gateTarget = ProfileManager.activeProfile.value,
            currentPin = "",
            newPin = newPin,
            confirmPin = confirmPin,
            writePin = { pin -> guard.setParentPin(pin) }
        )
        when (result) {
            is ParentPinSubmit.Accepted -> {
                _uiState.value = _uiState.value.copy(
                    parentPinCreate = false,
                    parentPinMessage = null,
                    pinError = false
                )
                runParentAction(_uiState.value.parentPinAction)
            }

            is ParentPinSubmit.Rejected -> {
                _uiState.value = _uiState.value.copy(parentPinMessage = result.message)
            }
        }
    }

    /**
     * Runs the gated act, for an accepted PIN from EITHER mode.
     *
     * One implementation on purpose (F1): a PIN that was verified and a PIN that
     * was just created must leave the screen in exactly the same state, and only a
     * LINK may start a code request - a DISCONNECT hands back the approval so the
     * confirmation the page already draws can run.
     */
    private fun runParentAction(action: SimklParentAction) {
        when (action) {
            SimklParentAction.DISCONNECT -> _uiState.value = _uiState.value.copy(
                requiresParentPin = false,
                pinError = false,
                parentPinCreate = false,
                parentPinMessage = null,
                approvedParentAction = SimklParentAction.DISCONNECT
            )

            SimklParentAction.LINK -> {
                _uiState.value = _uiState.value.copy(
                    requiresParentPin = false,
                    pinError = false,
                    parentPinCreate = false,
                    parentPinMessage = null
                )
                beginCodeRequest()
            }
        }
    }

    /**
     * DISCONNECT on a kids profile (spec 2026-11-16, F2): the same PIN gate the
     * link uses, then the screen's own confirmation and `disconnect()`.
     *
     * The missing-PIN sentence is [PARENT_PIN_MISSING], the one a link shows,
     * on purpose: a parent who has not set a PIN yet is being sent to the same
     * place for either act, and two near-identical sentences would only invite
     * the guess that the two are fixed in different settings.
     */
    fun requestDisconnect() {
        if (ProfileManager.activeProfile.value?.kidsMaxAge == null) return
        requireParentPin(SimklParentAction.DISCONNECT)
    }

    /**
     * Opens the parent-PIN gate for [action] - the one path both gated acts take.
     *
     * The gate's MODE is a fact about this device, not about the pressed button:
     * a device holding a PIN gets the field + UNLOCK (the path that works on the
     * phone), and a device holding none gets the CREATE prompt, because there is
     * nothing to verify (F1, 2026-11-17). Before this, the no-PIN case set a
     * sentence and returned, so the TV - which has no PIN - had no way to get one
     * from here at all.
     */
    private fun requireParentPin(action: SimklParentAction) {
        _uiState.value = _uiState.value.copy(
            requiresParentPin = true,
            parentPinAction = action,
            approvedParentAction = null,
            parentPinCreate = !guard.hasParentPin(),
            parentPinMessage = null,
            pinError = false,
            errorMessage = null
        )
    }

    /** The screen has acted on (or dismissed) an accepted PIN. */
    fun consumeParentApproval() {
        if (_uiState.value.approvedParentAction != null) {
            _uiState.value = _uiState.value.copy(approvedParentAction = null)
        }
    }

    fun cancelParentPin() {
        _uiState.value = _uiState.value.copy(
            requiresParentPin = false,
            pinError = false,
            parentPinAction = SimklParentAction.LINK,
            approvedParentAction = null,
            parentPinCreate = false,
            parentPinMessage = null
        )
    }

    /** A keystroke in the PIN field retires the wrong-PIN line. */
    fun clearPinError() {
        if (_uiState.value.pinError || _uiState.value.parentPinMessage != null) {
            _uiState.value = _uiState.value.copy(
                pinError = false,
                parentPinMessage = null
            )
        }
    }

    /**
     * Starts an AUTH V2 device authorisation (spec 2026-11-16, F1).
     *
     * The request asks for `media:read media:write` and the QR carries
     * `verification_uri_complete`, so a scan lands on the consent screen with the
     * code already filled in. The device code stays in this state only - it is
     * the polling credential and is never drawn or logged.
     */
    private fun beginCodeRequest() {
        pollJob?.cancel()
        countdownJob?.cancel()
        val flowProfileId = ProfileStorage.activeProfileId(appContext)
        deviceFlowProfileId = flowProfileId
        codeJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                // D4 sibling sweep: clear the connected branch for UI
                // selection while linking, so a legacy reconnect shows its
                // code instead of staying on the Connected panel.
                isConnected = false,
                errorMessage = null,
                userCode = null,
                deviceCode = null,
                verificationUrl = null,
                secondsRemaining = null,
                statusMessage = appContext.getString(R.string.simkl_status_requesting_code)
            )

            runCatchingCancellable {
                repository.startDeviceAuthorization(profileId = flowProfileId)
            }
                .onSuccess { authorization ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isConnected = false,
                        isLegacySession = ProfileBinding.runWithProfile(flowProfileId) {
                            repository.isLegacySession()
                        },
                        userCode = authorization.userCode,
                        deviceCode = authorization.deviceCode,
                        verificationUrl = authorization.verificationUriComplete,
                        expiresIn = authorization.expiresInSeconds,
                        intervalSeconds = authorization.intervalSeconds,
                        secondsRemaining = authorization.expiresInSeconds,
                        statusMessage = appContext.getString(R.string.simkl_status_enter_code),
                        errorMessage = null
                    )
                    codeIssuedAtMs = SystemClock.elapsedRealtime()
                    startCountdown(authorization.expiresInSeconds)
                    startPolling()
                }
                .onFailure { error ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isConnected = repository.hasToken(),
                        errorMessage = error.message
                            ?: appContext.getString(R.string.simkl_error_request_code),
                        statusMessage = null
                    )
                }
        }
    }

    /**
     * Ticks the code's countdown down to zero (F1).
     *
     * Display only: the poll loop owns expiry, because the same `expires_in` has
     * to end the attempt even on a device whose countdown was missed while
     * backgrounded. Measured on the monotonic clock, so a wall-clock jump cannot
     * make a code look dead early.
     */
    private fun startCountdown(expiresInSeconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            val startedAtMs = codeIssuedAtMs
            while (true) {
                val elapsed = (SystemClock.elapsedRealtime() - startedAtMs) / 1_000L
                val left = com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules
                    .secondsRemaining(elapsed, expiresInSeconds)
                val current = _uiState.value
                if (current.userCode == null) return@launch
                _uiState.value = current.copy(secondsRemaining = left)
                if (left <= 0) return@launch
                delay(1_000L)
            }
        }
    }

    /**
     * Polls until the code is approved, the code expires, or the poll cannot be
     * asked.
     *
     * Two answers the first version could not give (trackers C4): a THROWN poll
     * is not a pending one - a viewer whose network drops used to read "Waiting
     * for authorization…" for the full ten minutes with nothing saying the poll
     * was never reaching Simkl - and the code's own lifetime is honoured, so a
     * code the server said expires in two minutes reports an expiry instead of
     * the generic timeout ten minutes later. Expiry is measured on the monotonic
     * clock, as Trakt's loop does: a wall-clock jump must not read as one.
     */
    /**
     * Polls `POST /oauth2/token` until the code is approved, refused, or past its
     * own lifetime (spec 2026-11-16, F1's polling discipline).
     *
     * Three answers are handled rather than lumped together: `authorization_pending`
     * keeps the wait, `slow_down` widens the interval by five seconds before the
     * next poll, and an expiry starts a FRESH code instead of leaving a dead one on
     * screen - the old flow told the viewer to generate a new one, which is the same
     * work done by hand on a D-pad.
     *
     * A decline is invisible on the wire (Simkl writes nothing), so the code's own
     * `expires_in` is the only signal the attempt ever gets.
     */
    private fun startPolling() {
        val deviceCode = _uiState.value.deviceCode ?: return
        val flowProfileId = deviceFlowProfileId
        var interval = _uiState.value.intervalSeconds.coerceAtLeast(1)
        val expiresInSeconds = _uiState.value.expiresIn ?: 0

        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            // The code's clock, not this loop's: a poll RESUMED after a terminal
            // failure (F4) must still expire when the code does, not fifteen
            // fresh minutes later.
            val issuedAtMs = codeIssuedAtMs
            var consecutiveFailures = 0

            while (true) {
                delay(interval * 1000L)

                val elapsed = (SystemClock.elapsedRealtime() - issuedAtMs) / 1_000L
                if (expiresInSeconds > 0 && elapsed >= expiresInSeconds) {
                    restartExpiredCode()
                    return@launch
                }

                val outcome = runCatchingCancellable {
                    repository.pollDeviceAuthorization(
                        deviceCode = deviceCode,
                        elapsedSeconds = elapsed,
                        expiresInSeconds = expiresInSeconds,
                        intervalSeconds = interval,
                        profileId = flowProfileId
                    )
                }.getOrNull()

                if (outcome == null) {
                    consecutiveFailures++
                    if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                        fail(appContext.getString(R.string.simkl_error_unreachable))
                        return@launch
                    }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        statusMessage = appContext.getString(R.string.simkl_status_retrying)
                    )
                    continue
                }

                // A poll that answered - even "not yet" - is a reached Simkl, so
                // the failure run ends here.
                consecutiveFailures = 0
                when (outcome.state) {
                    com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.Poll.APPROVED -> {
                        onAuthorized(flowProfileId)
                        return@launch
                    }

                    com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.Poll.PENDING -> {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            statusMessage = appContext.getString(R.string.simkl_status_waiting)
                        )
                    }

                    com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.Poll.SLOW_DOWN -> {
                        interval = (outcome.intervalSeconds ?: interval).coerceAtLeast(1)
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            intervalSeconds = interval,
                            statusMessage = appContext.getString(R.string.simkl_status_waiting)
                        )
                    }

                    com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.Poll.EXPIRED -> {
                        restartExpiredCode()
                        return@launch
                    }

                    // A request that never landed is a blip, not an answer (spec
                    // 2026-11-16, F1). The viewer is usually in a browser when it
                    // happens, with a code that stays valid for minutes: ending
                    // the attempt on one failed request left an approved code
                    // unseen and GENERATE CODE as the only way out. It joins the
                    // SAME failure run as a thrown poll, so three in a row still
                    // end the attempt (F2) and a reached Simkl still resets it.
                    com.kennyb1201.kbstream.data.simkl.SimklAuthV2Rules.Poll.FAILED -> {
                        consecutiveFailures++
                        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                            fail(appContext.getString(R.string.simkl_error_unreachable))
                            return@launch
                        }
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            statusMessage = appContext.getString(R.string.simkl_status_retrying)
                        )
                    }

                    // A decline and a bad client id are ANSWERS: retrying them is
                    // spinning, not recovering (F3).
                    else -> {
                        fail(outcome.message ?: appContext.getString(R.string.simkl_error_authorise))
                        return@launch
                    }
                }
            }
        }
    }

    /** One shape for an approved poll: the session is already saved by the repository. */
    private fun onAuthorized(profileId: String? = deviceFlowProfileId) {
        ProfileBinding.runWithProfile(profileId) {
            repository.forceClearWatchedActivitySync()
            watchedStatusRepository.clearRemoteSyncCheckpoint()
            countdownJob?.cancel()

            _uiState.value = _uiState.value.copy(
                isLoading = false,
                isConnected = repository.hasToken(),
                isLegacySession = repository.isLegacySession(),
                linkedElsewhereName = repository.linkOfferName(),
                userCode = null,
                deviceCode = null,
                verificationUrl = null,
                secondsRemaining = null,
                statusMessage = appContext.getString(R.string.simkl_status_connected),
                errorMessage = null
            )
            loadAccountInfo(profileId)
            loadContinueWatching(profileId)
            loadWatchedCounts(profileId = profileId)
            // A connect is one of the three drain triggers for the queued taste
            // signals (see TasteRatingSubmission): the fresh grant re-opens the leg
            // and this profile's pending ratings are due.
            TasteRatingSubmission.onTrackerConnected(
                appContext,
                TasteRatingTracker.SIMKL
            )
        }
    }

    /**
     * Resume the attempt on the code already on screen (spec 2026-11-16, F4).
     *
     * This is the stranded-code case: the code was approved in the browser while
     * the poll was failing, the app then failed out, and the only offer was
     * GENERATE CODE - which mints a new code and abandons the approved one. While
     * this code still has life, retrying picks the poll back up where it was; a
     * code that has already run out takes the ordinary expiry path instead of
     * polling a dead credential.
     */
    fun retryPoll() {
        val state = _uiState.value
        val deviceCode = state.deviceCode ?: return
        val expiresInSeconds = state.expiresIn ?: 0
        val elapsed = (SystemClock.elapsedRealtime() - codeIssuedAtMs) / 1_000L
        if (expiresInSeconds > 0 && elapsed >= expiresInSeconds) {
            restartExpiredCode()
            return
        }
        if (deviceCode.isBlank()) return
        _uiState.value = _uiState.value.copy(
            isLoading = false,
            errorMessage = null,
            statusMessage = appContext.getString(R.string.simkl_status_retrying)
        )
        startPolling()
    }

    /**
     * The code died on its own: issue another, rather than leaving a dead one on
     * screen for the viewer to notice and fix by hand (F1).
     *
     * CAPPED (spec audit 2026-11-18, Onboarding H1). This used to restart without
     * a limit, and the ViewModel is activity-scoped with no stop on exit, so
     * backing out of the connect screen left the app requesting a fresh device
     * code every ~15 minutes for as long as the activity lived - and a later
     * approval then silently connected the profile. Two automatic renewals are
     * plenty; past that the viewer is asked to press GENERATE CODE, which is a
     * deliberate action on the screen that owns the flow.
     */
    private fun restartExpiredCode() {
        if (autoCodeRestarts >= MAX_AUTO_CODE_RESTARTS) {
            fail(appContext.getString(R.string.simkl_error_code_expired))
            return
        }
        autoCodeRestarts++
        _uiState.value = _uiState.value.copy(
            statusMessage = appContext.getString(R.string.simkl_status_expired_regenerating),
            errorMessage = null
        )
        beginCodeRequest()
    }

    /**
     * Ends the in-flight authorisation attempt (spec audit 2026-11-18,
     * Onboarding M1): the connect screen calls this as it leaves, so leaving the
     * page stops the poll instead of waiting for a code to expire - and a code
     * approved while the viewer is elsewhere can no longer connect the profile
     * behind their back.
     */
    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    /** One shape for every way the poll can end without a token. */
    private fun fail(message: String) {
        _uiState.value = _uiState.value.copy(
            isLoading = false,
            isConnected = repository.hasToken(),
            userCode = null,
            deviceCode = null,
            verificationUrl = null,
            secondsRemaining = null,
            errorMessage = message,
            statusMessage = null
        )
    }

    fun loadContinueWatching(
        profileId: String? = ProfileStorage.activeProfileId(appContext)
    ) {
        viewModelScope.launch {
            ProfileBinding.withProfile(profileId) {
                if (!repository.hasToken()) return@withProfile
                _uiState.value = _uiState.value.copy(
                    isLoadingWatching = true,
                    errorMessage = null
                )

                runCatchingCancellable { repository.getContinueWatching() }
                    .onSuccess { items ->
                        _uiState.value = _uiState.value.copy(
                            isConnected = true,
                            isLoadingWatching = false,
                            continueWatching = items,
                            statusMessage = if (items.isEmpty()) {
                                appContext.getString(R.string.simkl_status_cw_none)
                            } else {
                                appContext.getString(R.string.simkl_status_cw_loaded, items.size)
                            },
                            errorMessage = null
                        )
                    }
                    .onFailure { error ->
                        _uiState.value = _uiState.value.copy(
                            isLoadingWatching = false,
                            continueWatching = emptyList(),
                            errorMessage = error.message
                                ?: appContext.getString(R.string.simkl_error_load_cw)
                        )
                    }
            }
        }
    }

    fun refreshSimklNow() {
        if (!repository.hasToken()) {
            _uiState.value = _uiState.value.copy(
                isConnected = false,
                errorMessage = appContext.getString(R.string.simkl_error_connect_first),
                statusMessage = null
            )
            return
        }

        viewModelScope.launch {
            repository.forceClearWatchedActivitySync()
            watchedStatusRepository.clearRemoteSyncCheckpoint()

            _uiState.value = _uiState.value.copy(
                isLoadingWatching = true,
                errorMessage = null,
                statusMessage = appContext.getString(R.string.simkl_status_refreshing)
            )

            runCatchingCancellable { repository.getContinueWatching(forceRefresh = true) }
                .onSuccess { items ->
                    runCatchingCancellable { repository.markWatchedActivitySynced() }
                    // The one path that asks for fresh counts (F3.2): the user
                    // pressed Refresh, so both legs are read live.
                    loadWatchedCounts(force = true)
                    loadAccountInfo()

                    _uiState.value = _uiState.value.copy(
                        isConnected = true,
                        isLoadingWatching = false,
                        continueWatching = items,
                        statusMessage = if (items.isEmpty()) {
                            appContext.getString(R.string.simkl_status_refreshed_none)
                        } else {
                            appContext.getString(R.string.simkl_status_refreshed_loaded, items.size)
                        },
                        errorMessage = null
                    )
                }
                .onFailure { error ->
                    _uiState.value = _uiState.value.copy(
                        isLoadingWatching = false,
                        errorMessage = error.message
                            ?: appContext.getString(R.string.simkl_error_refresh),
                        statusMessage = null
                    )
                }
        }
    }

    /**
     * Unlinks the account: the Simkl link and the tracker-side snapshots go;
     * nothing the viewer did locally does.
     *
     * This used to also clear the profile's local history table, "by design" -
     * and that was a REGRESSION of the invariant the Trakt integration
     * documents and this app relies on (playback spec C4/D1, 2026-10-28): a
     * disconnect is not a data wipe. It emptied every resume and history row in
     * the active profile with no tombstone, so the next pull put them back
     * (destructive locally, non-durable) - and Continue Watching was gone in
     * between. See [TraktViewModel.disconnect], which never did this.
     *
     * [WatchedStatusRepository.clearAllWatchState] is the only clear a
     * disconnect runs, and what it clears is TRACKER state: the Simkl link
     * itself ([clearLocalWatchState] → `simklRepository.clearAuth()`), the
     * cached Simkl/MDBList/Trakt snapshots and the resolved badge cache - all of
     * which refill from their own sources. Local history, resume rows, watched
     * markers and title ownership survive, on TV and on mobile alike.
     *
     * The token clear rides inside that call, so a throw in it can leave the
     * session on disk - and the screen used to publish "Disconnected" whatever
     * happened. Re-reading the token is what separates the two outcomes
     * (trackers C2). The grant on Simkl's own side is a different matter, and
     * the confirm dialog names it: this app has no revoke to call (trackers C3).
     */
    fun disconnect() {
        pollJob?.cancel()
        codeJob?.cancel()
        codeJob = null
        countdownJob?.cancel()
        countdownJob = null

        viewModelScope.launch {
            val cleared = runCatchingCancellable {
                watchedStatusRepository.clearAllWatchState()
            }
            val stillConnected = repository.hasToken()

            if (!stillConnected) {
                // The session is gone, so the pending SIMKL ratings go with it:
                // they must not fire into whatever grant a later re-link
                // produces. The TRAKT leg's entries and the local thumbs are
                // untouched, and ratings already on Simkl stand.
                TasteRatingSubmission.onTrackerDisconnected(
                    appContext,
                    TasteRatingTracker.SIMKL
                )
                com.kennyb1201.kbstream.ui.home.CwCardSnapshotStore.invalidateAll(appContext)
            }

            _uiState.value = when {
                stillConnected -> SimklUiState(
                    isConfigured = repository.isConfigured(),
                    isConnected = true,
                    isLegacySession = repository.isLegacySession(),
                    linkedElsewhereName = repository.linkOfferName(),
                    errorMessage = appContext.getString(R.string.simkl_error_signout_failed)
                )
                cleared.isFailure -> SimklUiState(
                    isConfigured = repository.isConfigured(),
                    isConnected = false,
                    // A disconnect SUPPRESSES the offer on this device (F4), so
                    // this read answers null here even though the synced link
                    // state still names the account.
                    linkedElsewhereName = repository.linkOfferName(),
                    errorMessage = appContext.getString(R.string.simkl_error_drop_session_prefix) +
                        cleared.exceptionOrNull()?.message
                )
                else -> SimklUiState(
                    isConfigured = repository.isConfigured(),
                    isConnected = false,
                    linkedElsewhereName = repository.linkOfferName(),
                    // Says the quiet part out loud, because the old copy promised
                    // the opposite: nothing local was deleted.
                    statusMessage = appContext.getString(R.string.simkl_status_disconnected_local)
                )
            }
        }
    }

    private companion object {
        /**
         * Three unreachable polls in a row end the attempt. A poll that throws
         * is not the answer "not yet", and ten minutes of "Waiting…" over a
         * network that is down tells the viewer nothing (trackers C4).
         */
        const val MAX_CONSECUTIVE_FAILURES = 3

        /**
         * How many times an expired code may be renewed without the viewer asking
         * (spec audit 2026-11-18, Onboarding H1).
         */
        const val MAX_AUTO_CODE_RESTARTS = 2

        // Trackers F: user-visible status and error sentences now live in
        // strings.xml (es/de/ja parity), not as literals in this companion.
    }
}
