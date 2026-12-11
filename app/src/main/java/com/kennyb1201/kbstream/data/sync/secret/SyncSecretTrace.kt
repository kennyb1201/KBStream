package com.kennyb1201.kbstream.data.sync.secret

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
    }

    internal data class Counts(
        val plain: Int,
        val enc: Int,
        val pushed: Int,
        val failed: Int
    )
}

/**
 * `sync secrets: secretBlobs=plain:N,enc:M ring=... pushed=... failed=...`
 *
 * `plain` is what the field check must see reach 0; `enc` is what proves the
 * reader is decrypting rather than skipping; `ring` separates "converged"
 * from "this device never had a key".
 */
internal fun syncSecretsLine(
    counts: SyncSecretTrace.Counts,
    ringState: String
): String = "sync secrets: secretBlobs=plain=${counts.plain},enc=${counts.enc} " +
    "ring=$ringState pushed=${counts.pushed} failed=${counts.failed}"
