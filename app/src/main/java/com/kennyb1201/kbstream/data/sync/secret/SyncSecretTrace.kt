package com.kennyb1201.kbstream.data.sync.secret

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The `sync secrets:` diagnostics line (release blocker spec 2026-12-11, F1).
 *
 * The field check needs one answer that a paste can prove: has this account's
 * ciphertext converged, i.e. is the cloud still holding any plaintext SECRET
 * row? Process-lifetime counters are enough because they are counted at the
 * point rows are read - a pull that applies the account's blobs fills them in
 * one pass - and a paste always follows a pull, sign-in or "Sync now".
 *
 * Counts only. Never a key's value, never its content.
 */
internal object SyncSecretTrace {

    private var plainApplied = 0
    private var openedOnPull = 0
    private var sealedOnPush = 0
    private var openFailures = 0
    private var skippedWhileLocked = 0

    /**
     * Envelopes this device skipped because it holds no data key, as flowable
     * state: the unlock prompt reads it to know that the account HAS SECRET rows
     * waiting, which is different from a device that never connected a tracker.
     */
    private val lockedSkips = MutableStateFlow(0)
    val skippedLockedFlow: StateFlow<Int> = lockedSkips

    @Synchronized
    fun recordPlainApplied(prefKey: String) {
        plainApplied++
    }

    @Synchronized
    fun recordOpened(prefKey: String) {
        openedOnPull++
    }

    @Synchronized
    fun recordSealed(prefKey: String) {
        sealedOnPush++
    }

    @Synchronized
    fun recordOpenFailure(prefKey: String) {
        openFailures++
    }

    @Synchronized
    fun recordSkippedLocked(prefKey: String) {
        skippedWhileLocked++
        lockedSkips.value = skippedWhileLocked
    }

    /** Envelopes skipped so far because the ring is locked; diagnostics only. */
    @Synchronized
    fun lockedSkipCount(): Int = skippedWhileLocked

    @Synchronized
    fun counts(): Counts = Counts(
        plain = plainApplied,
        enc = openedOnPull,
        pushed = sealedOnPush,
        failed = openFailures
    )

    /** Test hook: the counters are process-wide and must not leak between cases. */
    @Synchronized
    internal fun reset() {
        plainApplied = 0
        openedOnPull = 0
        sealedOnPush = 0
        openFailures = 0
        skippedWhileLocked = 0
        lockedSkips.value = 0
    }

    internal data class Counts(
        val plain: Int,
        val enc: Int,
        val pushed: Int,
        val failed: Int
    )
}

/**
 * `sync secrets: secretBlobs=plain:N,enc:M ring=... pushed=... failed=... skipped=N`
 *
 * `plain` is what the field check must see reach 0; `enc` is what proves the
 * reader is decrypting rather than skipping; `ring` separates "converged"
 * from "this device never had a key".
 *
 * `skipped` is the count the locked branch adds, and it was invisible until
 * 2026-12-13: Dad's Fire Stick held the account's tracker keys in the cloud and
 * applied none of them, and the paste read `failed=0` because a skip is not a
 * failure. A non-zero `skipped` with `enc=0` says "this device has no data key";
 * `failed` says "it has one and the ciphertext did not open" - different causes,
 * different fixes, and only one of them is a password prompt.
 */
internal fun syncSecretsLine(
    counts: SyncSecretTrace.Counts,
    ringState: String,
    skippedLocked: Int
): String = "sync secrets: secretBlobs=plain=${counts.plain},enc=${counts.enc} " +
    "ring=$ringState pushed=${counts.pushed} failed=${counts.failed} " +
    "skipped=$skippedLocked"
