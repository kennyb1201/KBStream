package com.kennyb1201.kbstream.data.sync.secret

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.security.SecureTokenStore
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The account's data key (DEK), in memory and nowhere else (release blocker
 * spec 2026-12-11, F1).
 *
 * The wrapped DEK lives in the cloud's `sync_keys` row, so a second device
 * rebuilds it from the password. This object is the LOCAL copy: it exists so
 * the app does not ask for the password again on every refresh, it is wiped on
 * sign-out, and it is written to [SecureTokenStore] - the same Tink-under-
 * AndroidKeyStore store the session token uses - rather than to ordinary
 * prefs.
 *
 * ## What a missing key means
 *
 * Three states, and the difference matters:
 *
 *  - [State.LOCKED]: signed in on a device that has no DEK yet and no password
 *    in hand (a session restored at launch). SECRET blobs are neither read nor
 *    published; the next sign-in unlocks.
 *  - [State.NEEDS_RECONNECT]: a password-derived unwrap failed after Supabase
 *    accepted the password. Either the password was reset (the DEK under the
 *    old password is gone by design) or the row was tampered with. Never
 *    overwrite the row from here - a device that cannot unwrap must not decide
 *    that everyone else's ciphertext is invalid.
 *  - [State.UNLOCKED]: the DEK is in memory and SECRET blobs read and write.
 *
 * A device in LOCKED or NEEDS_RECONNECT publishes NO SECRET key at all. That is
 * the same shape as the existing "a profile that never connected says
 * nothing" gate: publishing an empty plaintext blob over the account's
 * ciphertext would erase every sibling's tracker session.
 */
internal object SyncKeyRing {

    private const val TAG = "SYNC_KEYRING"
    private const val STORE = "sync_keyring"
    private const val KEY_DEK = "dek"
    private const val KEY_KID = "kid"
    private const val KEY_ACCOUNT = "account"

    enum class State { LOCKED, NEEDS_RECONNECT, UNLOCKED }

    @Volatile
    private var dek: ByteArray? = null

    @Volatile
    private var keyId: String = ""

    @Volatile
    private var accountId: String? = null

    // Observable as well as readable. The field check (2026-12-12) needed a
    // SCREEN to react to LOCKED: a device that restored its session but lost the
    // DEK sat on an empty app with no explanation. A plain @Volatile var cannot
    // wake a composable; this flow is the same value.
    private val _state = MutableStateFlow(State.LOCKED)

    /** The ring state, for a screen that must prompt when it is not UNLOCKED. */
    val stateFlow: StateFlow<State> = _state.asStateFlow()

    @Volatile
    var state: State = State.LOCKED
        private set(value) {
            val was = field
            field = value
            _state.value = value
            if (value == State.UNLOCKED && was != State.UNLOCKED) {
                com.kennyb1201.kbstream.data.bingecat.BingeCatRepository.resetRefusedRetry()
                com.kennyb1201.kbstream.data.library.PinnedRailFeed.bump()
            }
        }

    /**
     * Whether [restore] has ANSWERED for this process yet (2026-12-13, F1).
     *
     * [state] starts LOCKED because that is what a process with no key is, but a
     * cold start passes through that value on its way to UNLOCKED: the restore
     * runs after the saved session is refreshed. The 2026-12-13 phone report is
     * what that window costs - "the sync password dialog keeps showing up in the
     * background on phone behind the update dialog even after entering pw" - a
     * prompt drawn for a ring that was about to unlock by itself.
     *
     * So LOCKED is only an ANSWER once a restore has said so. This flag is set by
     * every outcome of [restore] (unlocked, no key, or a failure to read the
     * store), by [install] (the key is in hand), by [markNeedsReconnect] (the
     * unwrap answered) and by [wipe] (this device has no account). A prompt waits
     * for it; nothing waits on a clock, because restore latency is not predictable
     * and a guessed delay either still flashes or delays a device that really is
     * locked.
     */
    private val _restoreSettled = MutableStateFlow(false)

    /** True once a restore has answered. Screens must not prompt before it. */
    val restoreSettledFlow: StateFlow<Boolean> = _restoreSettled.asStateFlow()

    @Volatile
    var restoreSettled: Boolean = false
        private set(value) {
            field = value
            _restoreSettled.value = value
        }

    /** Outcome of the last restore/persist answer, for the sync secrets line. */
    @Volatile
    private var restoreOutcome: SyncRingRestoreRules.Outcome =
        SyncRingRestoreRules.Outcome.LOCKED_NO_KEY

    /** How many bounded read retries the last restore used. */
    @Volatile
    private var restoreRetriesUsed: Int = 0

    /** True when the last local key write could not be verified durable. */
    @Volatile
    private var persistFailure: Boolean = false

    /** True when SECRET blobs may be read and published for [account]. */
    fun isUnlockedFor(account: String?): Boolean =
        state == State.UNLOCKED && account != null && accountId == account && dek != null

    /** The DEK for [account], or null when this device holds none for it. */
    fun dekFor(account: String?): ByteArray? {
        if (account == null || accountId != account) return null
        return dek
    }

    fun keyId(): String = keyId

    /** The account the held key belongs to, or null when none is held. */
    fun account(): String? = accountId

    /**
     * Holds [dek] for [accountId] and persists it for this process's successors
     * in [SecureTokenStore]. Called at sign-in (unwrapped, or freshly generated)
     * and never with a key that was not proven to open the account's blobs.
     */
    fun install(context: Context, accountId: String, dek: ByteArray, kid: String) {
        this.dek = dek.copyOf()
        this.keyId = kid
        this.accountId = accountId
        this.state = State.UNLOCKED
        // A key in hand is the settled answer: never a transient state.
        this.restoreSettled = true
        this.restoreOutcome = SyncRingRestoreRules.Outcome.UNLOCKED
        this.restoreRetriesUsed = 0

        val encoded = Base64.getEncoder().encodeToString(dek)
        val appContext = context.applicationContext
        val persisted = runCatching {
            val prefs = SecureTokenStore.prefs(appContext, STORE)
            // F3: commit and read back. An apply() queued write can be lost
            // when the update restarts the process, and a session-only store
            // cannot survive a restart at all.
            val committed = prefs.edit()
                .putString(KEY_DEK, encoded)
                .putString(KEY_KID, kid)
                .putString(KEY_ACCOUNT, accountId)
                .commit()
            val readBack = prefs.getString(KEY_DEK, null) == encoded &&
                prefs.getString(KEY_KID, null) == kid &&
                prefs.getString(KEY_ACCOUNT, null) == accountId
            val durableMode =
                SecureTokenStore.mode(STORE) != SecureTokenStore.StoreMode.SESSION_ONLY
            committed && readBack && durableMode
        }.getOrElse { e ->
            // The cloud row still holds the wrapped key, so losing the local copy
            // costs a password prompt, not the data. Never a plaintext file.
            Log.w(TAG, "could not persist the data key: ${e.javaClass.simpleName}")
            false
        }
        persistFailure = !persisted
        if (!persisted) {
            Log.w(TAG, "data key persistence could not be verified; persist=failed")
        }
    }

    /**
     * Re-reads the persisted DEK for [accountId] at launch.
     *
     * No password needed: the local copy is already this device's, protected by
     * the KeyStore like the session token next to it. False means LOCKED.
     * A failed or empty read with a store file present is retried a bounded
     * number of times first, because the first key-store read after an update
     * can fail while the stored key is intact (spec 2026-12-15, F2).
     */
    fun restore(context: Context, accountId: String): Boolean {
        if (accountId.isBlank()) {
            // No account id yet is not evidence of a missing key. Leave the
            // restore unsettled so a prompt cannot draw on a false LOCKED.
            Log.w(TAG, "key ring restore skipped: account id is not available")
            return false
        }
        if (isUnlockedFor(accountId)) {
            restoreOutcome = SyncRingRestoreRules.Outcome.UNLOCKED
            restoreRetriesUsed = 0
            restoreSettled = true
            return true
        }
        val appContext = context.applicationContext
        var result = readStoredKey(appContext, accountId, reopen = false)
        var retries = 0
        while (result is RingRead.ReadFailed &&
            SyncRingRestoreRules.shouldRetry(SyncRingRestoreRules.ReadResult.READ_FAILED, retries)
        ) {
            retries++
            runCatching { Thread.sleep(SyncRingRestoreRules.retryDelayMs(retries)) }
            result = readStoredKey(appContext, accountId, reopen = true)
        }
        // EVERY outcome settles, including "no key for this account": that is
        // the Fire Stick case this prompt exists for, and it must still ask.
        restoreSettled = true
        restoreRetriesUsed = retries
        return when (result) {
            is RingRead.Unlocked -> {
                dek = result.dek.copyOf()
                keyId = result.kid
                this.accountId = accountId
                state = State.UNLOCKED
                restoreOutcome = SyncRingRestoreRules.Outcome.UNLOCKED
                persistFailure = false
                true
            }
            RingRead.NoKey -> {
                restoreOutcome = SyncRingRestoreRules.Outcome.LOCKED_NO_KEY
                false
            }
            RingRead.ReadFailed -> {
                restoreOutcome = SyncRingRestoreRules.Outcome.LOCKED_READ_FAILED
                false
            }
        }
    }

    private sealed class RingRead {
        class Unlocked(val dek: ByteArray, val kid: String) : RingRead()
        object NoKey : RingRead()
        object ReadFailed : RingRead()
    }

    /** One bounded read attempt; never logs a key, an account id or a value. */
    private fun readStoredKey(
        appContext: Context,
        accountId: String,
        reopen: Boolean
    ): RingRead {
        val prefs = try {
            if (reopen) SecureTokenStore.reopenForRetry(appContext, STORE)
            else SecureTokenStore.prefs(appContext, STORE)
        } catch (e: Exception) {
            Log.w(TAG, "key ring store open failed: ${e.javaClass.simpleName}")
            return RingRead.ReadFailed
        }
        val hasDisk = runCatching {
            SecureTokenStore.hasPersistedData(appContext, STORE)
        }.getOrDefault(false)
        val storedAccount: String?
        val storedKid: String?
        val storedDek: String?
        try {
            storedAccount = prefs.getString(KEY_ACCOUNT, null)
            storedKid = prefs.getString(KEY_KID, null)
            storedDek = prefs.getString(KEY_DEK, null)
        } catch (e: Exception) {
            Log.w(TAG, "key ring read failed: ${e.javaClass.simpleName}")
            return RingRead.ReadFailed
        }
        if (storedAccount == null && storedDek == null) {
            // An empty answer beside a non-empty store file is a failed read,
            // not a fresh device: retry before calling it locked-no-key.
            return if (hasDisk) RingRead.ReadFailed else RingRead.NoKey
        }
        if (storedAccount != null && storedAccount != accountId) {
            return RingRead.NoKey
        }
        if (storedAccount == null || storedDek.isNullOrBlank()) {
            return RingRead.ReadFailed
        }
        val bytes = try {
            Base64.getDecoder().decode(storedDek)
        } catch (e: Exception) {
            Log.w(TAG, "stored key could not be decoded: ${e.javaClass.simpleName}")
            return RingRead.ReadFailed
        }
        if (bytes.isEmpty()) return RingRead.ReadFailed
        return RingRead.Unlocked(bytes, storedKid.orEmpty())
    }

    /** Diagnostics only: `unlocked` / `locked-no-key` / `locked-read-failed`. */
    fun restoreOutcomeWord(): String = restoreOutcome.word

    /** Diagnostics only: bounded retries used by the last restore. */
    fun restoreRetryCount(): Int = restoreRetriesUsed

    /** Diagnostics only: true when the local key write could not be verified. */
    fun persistFailed(): Boolean = persistFailure


    /**
     * An explicit unlock ATTEMPT answered, whatever its answer was (2026-12-13).
     *
     * [restoreSettled] is otherwise set only by [restore] and by the outcomes it
     * can reach, and an attempt can fail before either: a key-ring row read that
     * times out at sign-in returns false with the ring still LOCKED. That device
     * knows it holds no key, so the prompt must be allowed to offer the password
     * again on the next pass - this is the call that says so, and it is what keeps
     * F1 from swallowing the case the prompt was built for.
     */
    fun markAttemptSettled() {
        restoreSettled = true
    }

    /**
     * A password-derived unwrap failed after auth succeeded: this device cannot
     * read the account's SECRET blobs, and it must not publish over them.
     */
    fun markNeedsReconnect() {
        dek = null
        keyId = ""
        state = State.NEEDS_RECONNECT
        restoreSettled = true
    }

    /** Sign-out / account switch: forget the key on this device. */
    fun wipe(context: Context) {
        dek = null
        keyId = ""
        accountId = null
        state = State.LOCKED
        // A wiped device knows it holds nothing; a sign-out is not a restore in
        // flight.
        restoreSettled = true
        restoreOutcome = SyncRingRestoreRules.Outcome.LOCKED_NO_KEY
        restoreRetriesUsed = 0
        persistFailure = false
        runCatching {
            SecureTokenStore.prefs(context.applicationContext, STORE).edit().clear().commit()
        }
    }

    /** Diagnostics only: `unlocked` / `locked` / `needs-reconnect`. */
    fun stateWord(): String = when (state) {
        State.UNLOCKED -> "unlocked"
        State.NEEDS_RECONNECT -> "needs-reconnect"
        State.LOCKED -> "locked"
    }
}
