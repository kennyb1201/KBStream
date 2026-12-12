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
            field = value
            _state.value = value
        }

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
        runCatching {
            SecureTokenStore.prefs(context.applicationContext, STORE).edit()
                .putString(KEY_DEK, Base64.getEncoder().encodeToString(dek))
                .putString(KEY_KID, kid)
                .putString(KEY_ACCOUNT, accountId)
                .apply()
        }.onFailure { e ->
            // The cloud row still holds the wrapped key, so losing the local copy
            // costs a password prompt, not the data. Never a plaintext file.
            Log.w(TAG, "could not persist the data key: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Re-reads the persisted DEK for [accountId] at launch.
     *
     * No password needed: the local copy is already this device's, protected by
     * the KeyStore like the session token next to it. False means LOCKED.
     */
    fun restore(context: Context, accountId: String): Boolean {
        if (isUnlockedFor(accountId)) return true
        return runCatching {
            val prefs = SecureTokenStore.prefs(context.applicationContext, STORE)
            val storedAccount = prefs.getString(KEY_ACCOUNT, null)
            val stored = prefs.getString(KEY_DEK, null)
            if (storedAccount != accountId || stored.isNullOrBlank()) return false
            dek = Base64.getDecoder().decode(stored)
            keyId = prefs.getString(KEY_KID, "").orEmpty()
            this.accountId = accountId
            state = State.UNLOCKED
            true
        }.getOrElse { false }
    }

    /**
     * A password-derived unwrap failed after auth succeeded: this device cannot
     * read the account's SECRET blobs, and it must not publish over them.
     */
    fun markNeedsReconnect() {
        dek = null
        keyId = ""
        state = State.NEEDS_RECONNECT
    }

    /** Sign-out / account switch: forget the key on this device. */
    fun wipe(context: Context) {
        dek = null
        keyId = ""
        accountId = null
        state = State.LOCKED
        runCatching {
            SecureTokenStore.prefs(context.applicationContext, STORE).edit().clear().apply()
        }
    }

    /** Diagnostics only: `unlocked` / `locked` / `needs-reconnect`. */
    fun stateWord(): String = when (state) {
        State.UNLOCKED -> "unlocked"
        State.NEEDS_RECONNECT -> "needs-reconnect"
        State.LOCKED -> "locked"
    }
}
