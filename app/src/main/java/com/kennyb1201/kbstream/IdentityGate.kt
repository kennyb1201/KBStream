package com.kennyb1201.kbstream

import com.kennyb1201.kbstream.data.sync.IdentityState

/**
 * A2 identity gate: the one decision the shell consumes from the two identity
 * loads (the identity preload join and ProfileManager's own load state).
 *
 * FAILED wins over LOADING so a failed store is never presented as a spinner,
 * and READY requires BOTH stores to have decoded. The shell may never open
 * Home until this returns READY.
 */
internal enum class IdentityGateView { LOADING, FAILED, READY }

internal fun identityGateView(
    preloadState: IdentityState,
    profileLoadState: IdentityState
): IdentityGateView = when {
    preloadState == IdentityState.FAILED ||
        profileLoadState == IdentityState.FAILED -> IdentityGateView.FAILED
    preloadState == IdentityState.READY &&
        profileLoadState == IdentityState.READY -> IdentityGateView.READY
    else -> IdentityGateView.LOADING
}

/** True when the identity gate requires the picker screen as the launch entry. */
internal fun identityGateNeedsPicker(
    view: IdentityGateView,
    pickerOnLaunch: Boolean
): Boolean = view != IdentityGateView.READY || pickerOnLaunch

internal enum class IdentityGateMove { NONE, TO_PICKER, TO_HOME }

/**
 * The post-composition recovery move for the gate.
 *
 * Picker-required conditions (a late-decoded PIN, unreadable profiles, a
 * failed store) ALWAYS force the picker, even after the launch gate settled:
 * that is what stops a delayed decode from leaving Home running ungated.
 * TO_HOME happens only once, when the gate becomes READY and the launch
 * itself did not require the picker.
 */
internal fun identityGateMove(
    view: IdentityGateView,
    pickerRequired: Boolean,
    onPicker: Boolean,
    gateSettled: Boolean,
    pickerOnLaunch: Boolean
): IdentityGateMove = when {
    view != IdentityGateView.READY || pickerRequired ->
        if (onPicker) IdentityGateMove.NONE else IdentityGateMove.TO_PICKER
    !onPicker -> IdentityGateMove.NONE
    !gateSettled && !pickerOnLaunch -> IdentityGateMove.TO_HOME
    else -> IdentityGateMove.NONE
}
