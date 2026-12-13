package com.kennyb1201.kbstream.data.sync.secret

import kotlinx.serialization.json.JsonObject

/**
 * The one place a SECRET pref blob is sealed on the way out and opened on the
 * way in (release blocker spec 2026-12-11, F1).
 *
 * Both sides are gates, not conveniences:
 *
 *  - [sealForPublish] returns null when this device has no data key for the
 *    account. The caller then publishes NOTHING for that key, which is the
 *    same rule the sync already applies to a profile that never connected a
 *    tracker: an empty blob would erase the account's ciphertext for every
 *    sibling.
 *  - [openForApply] returns null when an envelope will not open. A row that
 *    cannot be decrypted is not data; applying it as if it were plaintext, or
 *    replacing it with this device's blanks, is the failure mode that loses a
 *    user's tracker sessions.
 *
 * Plaintext rows keep working for one release train (dual-read, then
 * republish), so a device that updates before its sibling does not lose the
 * session it has not re-written yet.
 */
internal object SyncSecretBlobs {

    /**
     * True when this device can seal a SECRET blob right now.
     *
     * The outbox asks this before it queues a SECRET row: a locked device must
     * not publish one at all, because an empty blob would erase the account's
     * ciphertext for every sibling (the same rule the sync already applies to a
     * profile that never connected a tracker).
     */
    fun canPublishSecret(): Boolean {
        val account = SyncKeyRing.account() ?: return false
        return SyncKeyRing.state == SyncKeyRing.State.UNLOCKED &&
            SyncKeyRing.dekFor(account) != null
    }

    /**
     * Seals [payload] for [prefKey] under this device's data key.
     *
     * Plain keys come back unchanged. SECRET keys come back as an envelope, or
     * as null when the key ring is locked / needs a reconnect - never as
     * plaintext.
     */
    fun sealForPublish(prefKey: String, payload: JsonObject): JsonObject? {
        if (!SyncSecretRegistry.isSecret(prefKey)) return payload
        val account = SyncKeyRing.account() ?: return null
        val dek = SyncKeyRing.dekFor(account) ?: return null
        if (SyncKeyRing.state != SyncKeyRing.State.UNLOCKED) return null
        // The slot address is the BARE key: "p:<profileId>:trakt_auth" and
        // "trakt_auth" are the same blob, and the pull already strips the scope
        // before it applies. Addressing the ciphertext by the scoped form would
        // make the row unreadable the moment a profile id changed.
        val sealed = SyncSecretCrypto.seal(
            dek = dek,
            keyId = SyncKeyRing.keyId(),
            accountId = account,
            prefKey = com.kennyb1201.kbstream.data.sync.SyncKeys.unscoped(prefKey),
            plaintext = payload
        )
        SyncSecretTrace.recordSealed(prefKey)
        return sealed
    }

    /**
     * Opens a pulled [payload] for [prefKey], or null when the row must be
     * skipped.
     *
     * A legacy plaintext SECRET row is returned as-is (dual-read). A well-formed
     * envelope with no key on this device is null: the device cannot read it,
     * and must not overwrite what it cannot read.
     */
    fun openForApply(prefKey: String, payload: JsonObject): JsonObject? {
        val envelope = SyncSecretCrypto.isEnvelope(payload)
        if (!SyncSecretRegistry.isSecret(prefKey)) {
            // An envelope in a slot the registry calls plain is either a
            // mis-classified key or a replay into the wrong slot; both are
            // bugs, and applying ciphertext as data would be worse than
            // skipping one row. The AAD would have refused it anyway.
            return if (envelope) null else payload
        }
        if (!envelope) {
            // Legacy plaintext row: apply it, and the next write of this key
            // republishes it as an envelope (the migration's other half).
            SyncSecretTrace.recordPlainApplied(prefKey)
            return payload
        }
        val account = SyncKeyRing.account()
        val dek = if (account != null) SyncKeyRing.dekFor(account) else null
        if (account == null || dek == null) {
            // Field 2026-12-13 (Dad's Fire Stick): the account's tracker keys sat
            // in the cloud and never reached the device, because its ring was
            // locked and this branch skipped every one of them in silence. The
            // count is what turns that into the password prompt
            // (SyncRingUnlockPrompt); nothing is applied either way.
            SyncSecretTrace.recordSkippedLocked(prefKey)
            return null
        }
        return try {
            SyncSecretCrypto.open(
                dek,
                account,
                com.kennyb1201.kbstream.data.sync.SyncKeys.unscoped(prefKey),
                payload
            ).also {
                SyncSecretTrace.recordOpened(prefKey)
            }
        } catch (e: SyncSecretOpenException) {
            // Wrong key, edited ciphertext, or another account's row. Skipped,
            // never rewritten: see SyncKeyRing.markNeedsReconnect for why the
            // row is left alone.
            SyncSecretTrace.recordOpenFailure(prefKey)
            null
        }
    }
}
