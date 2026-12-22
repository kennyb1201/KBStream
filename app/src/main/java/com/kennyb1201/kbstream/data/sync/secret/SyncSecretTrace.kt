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

    /**
     * What this device did with the LAST row it saw for each SECRET key.
     *
     * Added for field 2026-12-13 (Dad's keys still absent after a phone
     * sign-out/in, a ring unlock and Sync Now). The counters above say a device
     * skipped or failed to open a row; they cannot say whether the row the
     * sibling needs was ever DOWNLOADED, or whether it was downloaded and then
     * refused as stale, retired or a deleted profile's tombstone. One silent
     * screen, several causes - the same gap `cw.skip` closed for the rail.
     *
     * `held` (2026-12-13) is the fifth word and the normal one: the row carries
     * the very stamp this device applied, which the gate drops and used to call
     * `stale`. Without it, every row this device had itself published read
     * `=stale` on the next pull and a genuinely older sibling looked the same.
     *
     * Keyed by the bare pref key, so the line stays short and never carries a
     * value. Latest verdict wins; a pull always follows the paste.
     */
    private val verdicts = java.util.LinkedHashMap<String, String>()

    @Synchronized
    fun recordVerdict(prefKey: String, verdict: String) {
        verdicts[com.kennyb1201.kbstream.data.sync.SyncKeys.unscoped(prefKey)] = verdict
    }

    /** `key=verdict` for every SECRET row this device has seen, oldest first. */
    @Synchronized
    fun verdictLines(): List<String> = verdicts.map { (key, verdict) -> "$key=$verdict" }

    /** Test hook: the counters are process-wide and must not leak between cases. */
    @Synchronized
    internal fun reset() {
        plainApplied = 0
        openedOnPull = 0
        sealedOnPush = 0
        openFailures = 0
        skippedWhileLocked = 0
        lockedSkips.value = 0
        verdicts.clear()
    }

    internal data class Counts(
        val plain: Int,
        val enc: Int,
        val pushed: Int,
        val failed: Int
    )
}

/**
  * `sync secrets: secretBlobs=plain:N,enc:M ring=... pushed=... failed=... skipped=N (this run) ring restore=... retries=N`
 *
 * `plain` is what the field check must see reach 0; `enc` is what proves the
 * reader is decrypting rather than skipping; `ring` separates "converged"
 * from "this device never had a key". The final `ring restore=...` segment
 * names the last restore outcome (`unlocked`, `locked-no-key` or
 * `locked-read-failed`) and how many bounded retries it used; `ring
 * persist=failed` appears only when the local key write could not be verified.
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
    skippedLocked: Int,
    restoreOutcome: String = SyncRingRestoreRules.Outcome.LOCKED_NO_KEY.word,
    restoreRetries: Int = 0,
    persistFailed: Boolean = false,
    ringStore: String = "unknown",
    ringStoreMode: String = "not-opened",
    ringPersist: String = "never",
    promptSignedIn: Boolean = false,
    promptSettled: Boolean = false,
    promptProfiles: Int = 0,
    promptSkipped: Int = 0,
    promptDismissed: Boolean = false,
    promptHeld: Boolean = false,
    promptPostAuth: Boolean = false,
    promptSkippedPostAuth: Boolean = false,
    launchHolder: String = "none"
): String = "sync secrets: secretBlobs=plain=${counts.plain},enc=${counts.enc} " +
    "ring=$ringState pushed=${counts.pushed} failed=${counts.failed} " +
    // `this run`, because every number here is this process's: the counters are
    // in memory, and a paste taken after a restart read `pushed=0` beside a
    // working push and looked like a device that had never published
    // (2026-12-13). The line's other half - what the cloud holds - is the row
    // verdicts below it, which are answered from what this run actually saw.
    "skipped=$skippedLocked (this run) " +
    // F2/F3 (spec 2026-12-15): name the restore outcome, its bounded retry
    // count, and a failed local persist. Words and counts only - never a key,
    // an account id or a stored value.
    "ring restore=$restoreOutcome retries=$restoreRetries" +
    (if (persistFailed) " ring persist=failed" else "") +
    // Batch A (2026-12-21): store presence/mode, proof level of the last
    // persist, and every prompt-gate input. Words, booleans and counts only.
    " ringStore=$ringStore ringStoreMode=$ringStoreMode ringPersist=$ringPersist" +
    " ringPrompt=signedIn=${if (promptSignedIn) 1 else 0}" +
    ",settled=${if (promptSettled) 1 else 0}" +
    ",profiles=$promptProfiles,skipped=$promptSkipped" +
    ",dismissed=${if (promptDismissed) 1 else 0}" +
    ",held=${if (promptHeld) 1 else 0}" +
    ",postAuth=${if (promptPostAuth) 1 else 0}" +
    ",skippedPostAuth=${if (promptSkippedPostAuth) 1 else 0}" +
    " launchHolder=$launchHolder"
