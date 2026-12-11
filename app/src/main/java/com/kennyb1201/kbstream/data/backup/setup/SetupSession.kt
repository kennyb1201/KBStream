package com.kennyb1201.kbstream.data.backup.setup

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The new device's session state machine, with no socket and no Android in it
 * (release blocker spec 2026-12-11, F2).
 *
 * Every transition is a compare-and-set on one [MutableStateFlow]:
 *
 *  - [begin] installs a new code with a new generation id, which is how a stale
 *    handler is made harmless: its generation no longer matches;
 *  - [consume] is WAITING -> CLAIMED and succeeds for exactly one caller, so
 *    two racing pushes cannot both import;
 *  - [landed] and [failed] apply only to the generation that claimed the code;
 *  - five failed proofs burn the code instead of leaving it guessable.
 *
 * Kept separate so a JVM test can hammer it concurrently without a Context.
 */
internal data class SetupConfirm(
    val senderName: String,
    val fingerprint: String,
    val profileName: String?,
    val profileKids: Boolean,
    val scope: String,
    val counts: SetupPairingRules.Counts,
    val mismatch: String?
)

internal data class SetupSession(
    val code: String,
    val deviceId: String,
    val issuedAtMs: Long,
    val generation: String,
    val phase: Phase = Phase.WAITING,
    val summary: String = "",
    val failure: SetupPairingRules.Failure? = null,
    val failedProofs: Int = 0,
    val confirm: SetupConfirm? = null
) {
    enum class Phase { WAITING, CLAIMED, CONFIRM, DONE, FAILED }

    /** True while the QR may still be used (scanned, or a sender is proving itself). */
    fun isLive(nowMs: Long): Boolean =
        (phase == Phase.WAITING || phase == Phase.CLAIMED) &&
            !SetupPairingRules.isExpired(issuedAtMs, nowMs)
}

internal class SetupSessionRegistry(
    private val newGeneration: () -> String = { UUID.randomUUID().toString() }
) {
    private val _session = MutableStateFlow<SetupSession?>(null)

    /** The code on screen, or null when the sheet is closed. */
    val session: StateFlow<SetupSession?> = _session.asStateFlow()

    fun begin(code: String, deviceId: String, issuedAtMs: Long): SetupSession {
        val fresh = SetupSession(
            code = code,
            deviceId = deviceId,
            issuedAtMs = issuedAtMs,
            generation = newGeneration()
        )
        _session.value = fresh
        return fresh
    }

    /** Replaces the session with a failure (no LAN, for example); same generation. */
    fun replace(session: SetupSession) {
        _session.value = session
    }

    /** Invalidates by removal: nothing can land into a closed sheet. */
    fun end() {
        _session.value = null
    }

    fun current(): SetupSession? = _session.value

    /**
     * Claims the live code for [offered], or names why not.
     *
     * WAITING -> CLAIMED succeeds for exactly one caller. A loser, an expired
     * code, a wrong code, a regenerated generation or a second push all get a
     * named refusal.
     */
    fun consume(
        deviceId: String,
        generation: String,
        offeredCode: String?,
        nowMs: Long = System.currentTimeMillis()
    ): SetupPairingRules.Failure? {
        while (true) {
            val current = _session.value ?: return SetupPairingRules.Failure.REFUSED
            if (current.deviceId != deviceId || current.generation != generation) {
                return SetupPairingRules.Failure.REFUSED
            }
            if (current.phase != SetupSession.Phase.WAITING) {
                return SetupPairingRules.Failure.REFUSED
            }
            if (SetupPairingRules.isExpired(current.issuedAtMs, nowMs)) {
                _session.compareAndSet(
                    current,
                    current.copy(failure = SetupPairingRules.Failure.EXPIRED)
                )
                return SetupPairingRules.Failure.EXPIRED
            }
            if (!SetupPairingRules.codeAccepts(
                    current.code,
                    current.issuedAtMs,
                    nowMs,
                    offeredCode
                )
            ) {
                return SetupPairingRules.Failure.REFUSED
            }
            if (_session.compareAndSet(current, current.copy(phase = SetupSession.Phase.CLAIMED))) {
                return null
            }
        }
    }

    /** Counts a failed proof for this session and burns the code on the fifth. */
    fun recordFailedProof(deviceId: String, generation: String): Int {
        while (true) {
            val current = _session.value ?: return SetupWire.MAX_PROOF_FAILURES
            if (current.deviceId != deviceId || current.generation != generation) {
                return SetupWire.MAX_PROOF_FAILURES
            }
            val count = current.failedProofs + 1
            val burned = count >= SetupWire.MAX_PROOF_FAILURES
            val next = current.copy(
                failedProofs = count,
                phase = if (burned) SetupSession.Phase.FAILED else current.phase,
                failure = if (burned) {
                    SetupPairingRules.Failure.TOO_MANY_ATTEMPTS
                } else {
                    current.failure
                }
            )
            if (_session.compareAndSet(current, next)) return count
        }
    }

    /** CLAIMED -> CONFIRM, once, for the generation that claimed it. */
    fun markConfirm(deviceId: String, generation: String, confirm: SetupConfirm): Boolean {
        while (true) {
            val current = _session.value ?: return false
            if (current.deviceId != deviceId || current.generation != generation) return false
            if (_session.compareAndSet(
                    current,
                    current.copy(phase = SetupSession.Phase.CONFIRM, confirm = confirm)
                )
            ) {
                return true
            }
        }
    }

    /** The import finished: what landed, and what this device still owes. */
    fun landed(deviceId: String, generation: String, summary: String) {
        while (true) {
            val current = _session.value ?: return
            if (current.deviceId != deviceId || current.generation != generation) return
            if (_session.compareAndSet(
                    current,
                    current.copy(
                        phase = SetupSession.Phase.DONE,
                        summary = summary,
                        confirm = null
                    )
                )
            ) {
                return
            }
        }
    }

    /** The import refused the payload, or the socket failed after consuming. */
    fun failed(deviceId: String, generation: String, failure: SetupPairingRules.Failure) {
        while (true) {
            val current = _session.value ?: return
            if (current.deviceId != deviceId || current.generation != generation) return
            if (current.phase == SetupSession.Phase.DONE) return
            if (_session.compareAndSet(
                    current,
                    current.copy(
                        phase = SetupSession.Phase.FAILED,
                        failure = failure,
                        confirm = null
                    )
                )
            ) {
                return
            }
        }
    }
}
