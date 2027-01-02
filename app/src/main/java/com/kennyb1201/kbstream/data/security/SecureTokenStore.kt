package com.kennyb1201.kbstream.data.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.tink.AeadSerializer
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.crypto.tink.Aead
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.AesGcmKeyManager
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.kennyb1201.kbstream.data.settings.prefs.DataStorePrefs
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.buffer
import okio.sink
import okio.source

/**
 * The one place the app's bearer credentials are read and written.
 *
 * The Supabase refresh token and the Simkl access token are live credentials:
 * whoever reads one can act as the user against that service until it is
 * revoked. They used to sit in ordinary `SharedPreferences` files, which on a
 * rooted or adb-enabled box are plain XML — a single `cat` on
 * `/data/data/<pkg>/shared_prefs/` recovered a working session, and a cloud
 * backup or a device transfer carried it off the device intact.
 *
 * [prefs] now returns a [SharedPreferences] over a DataStore file whose bytes
 * are encrypted with Tink AES-GCM, under a keyset that lives in the
 * AndroidKeyStore and never leaves the device. Nothing above this object
 * changed: the callers still call `getString`/`edit()` on a
 * [SharedPreferences], because the sync facade is the same one every other
 * store in the app uses ([DataStorePrefs]).
 *
 * ## Why DataStore and not EncryptedSharedPreferences
 *
 * `androidx.security:security-crypto` is deprecated and its 1.1.0 release never
 * left beta. Its replacement is the pair this uses: `datastore-tink` for the
 * encrypted serializer, and a Tink keyset in the AndroidKeyStore for the key.
 * The file format changes; the store identity does not (see below).
 *
 * ## Store names are unchanged, and the old store is adopted
 *
 * Callers keep the exact store name they used before (for example
 * `"<profileId>.simkl_auth"`). That matters: profile adoption, profile
 * deletion and the cloud blobs that mirror these stores all address them by
 * that name. So the first time a name is opened, the values in its
 * EncryptedSharedPreferences file (`shared_prefs/<name>.xml`) are read with the
 * SAME master key alias that wrote them, copied into the new encrypted store,
 * and only then is the old file deleted. Nobody signs in again: what the
 * previous build wrote is what this one reads.
 *
 * The marker for that ("done for this name") lives in a plain store, because it
 * is a boolean per store name and never a secret.
 *
 * ## Files
 *
 * `files/secure/<name>.secure` — the encrypted store.
 * `files/secure/<name>.plain`  — the fallback, used only when no key is
 * available at all (see below).
 *
 * Two files rather than one so a device that loses its keystore can still run
 * without ever reading ciphertext as preferences, or preferences as ciphertext.
 *
 * ## Why there is a plaintext fallback
 *
 * Every failure mode here is a device the app must still run on: a KeyStore
 * that will not hand out the keyset on a damaged/flashed box, or a Robolectric
 * JVM with no keystore at all. Refusing to return a store would turn a token
 * read into a crash on those devices, so a failure logs and falls back to a
 * plain DataStore file. That is a deliberate degradation: it is exactly the
 * old fallback (a plain store when encryption was unavailable), and the
 * alternative is an app that cannot sign in.
 *
 * ## Caching
 *
 * Building the keyset does KeyStore work and is far too expensive for the
 * per-access getters that read these stores, so instances are cached by
 * resolved name for the life of the process. The map is keyed by the
 * fully-resolved store name (profile-scoped names included), so a profile
 * switch reads a different entry rather than a stale one.
 */
object SecureTokenStore {

    private const val TAG = "SECURE_PREFS"

    private const val KEYRING_TAG = "SYNC_KEYRING"

    private const val RING_STORE = "sync_keyring"

    private fun isKeyRingStore(name: String): Boolean =
        name == RING_STORE || name == "${RING_STORE}_backup"

    /**
     * Master-key alias. Versioned so a future rotation can introduce
     * `..._v2` and re-encrypt without colliding with the existing key.
     *
     * The same alias the EncryptedSharedPreferences store was written under:
     * that is what makes adoption possible without a re-login.
     */
    private const val MASTER_KEY_ALIAS = "kbstream_secure_prefs_v1"

    /**
     * Where Tink keeps the keyset, wrapped by that AndroidKeyStore key.
     *
     * Two names, and they are not interchangeable: [KEYSET_NAME] is the key
     * inside the preferences file, [KEYSET_PREFS] is the file. The master key URI
     * is a THIRD argument, and only to `withMasterKeyUri` - see [buildAead].
     */
    private const val KEYSET_NAME = "kbstream_secure_keyset"

    private const val KEYSET_PREFS = "kbstream_secure_keyset_prefs"

    /** The keyset's AndroidKeyStore URI. */
    private const val MASTER_KEY_URI = "android-keystore://$MASTER_KEY_ALIAS"

    /**
     * Plaintext bookkeeping for the one-time migrations. Holds only booleans
     * per store name — never a secret — so it is safe to keep in the clear. It
     * goes through the ordinary prefs shim, so a device that already has the
     * old XML is adopted there too.
     */
    private const val MIGRATION_PREFS = "kbstream_secure_migration"

    private const val DIR = "secure"

    /**
     * The reserved entry EncryptedSharedPreferences writes its keyset under,
     * inside the same XML as the ciphertext. Its presence is what makes a file
     * an ESP store rather than a plain one - see [isEncryptedSharedPreferences].
     */
    private const val KEYSET_MARKER = "__androidx_security_crypto_encrypted_prefs_key_keyset__"

    /** Every name EncryptedSharedPreferences reserves for itself in a store. */
    private const val RESERVED_PREFIX = "__androidx_security_crypto_encrypted_prefs_"

    /** Remembers that a keyset was built once on this device (never a secret). */
    private const val KEY_ENCRYPTION_WORKED = "encryption_worked_v1"

    private const val ENCRYPTED_SUFFIX = ".secure"

    private const val PLAIN_SUFFIX = ".plain"

    /** Writes are not on any caller's critical path; IO is right for them. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * One open store per name, plus the Application that opened it.
     *
     * The owner matters for the same reason it does in the prefs registry: a
     * process has one Application, but a test runner hands out a new one per
     * test over the same files. The cached store would serve the previous
     * test's contents, and DataStore will not let a second owner open a file the
     * old instance still holds - so a different owner closes it and reopens.
     */
    private class Open(val prefs: DataStorePrefs, val owner: Context)

    private val cache = ConcurrentHashMap<String, Open>()

    /**
     * The in-memory store of a device with no usable keyset, kept so the SAME
     * instance answers every open.
     *
     * It used to be created per call, which made the degradation worse than the
     * words "session only" promise: a caller that wrote a value and a caller
     * that read it back got two different empty maps, so a parent PIN written
     * while the keystore was broken could not be verified even within the one
     * session it was supposed to survive. Pinned by the release-variant PIN
     * tests.
     */
    private class OpenSession(val prefs: SessionOnlyPrefs, val owner: Context)

    private val sessions = ConcurrentHashMap<String, OpenSession>()

    /**
     * False once a keyset could not be built on this device. Process-wide: the
     * keystore does not come back within a run, and paying for it on every
     * store would slow down exactly the devices that are already broken.
     */
    @Volatile
    private var encryptionAvailable = true

    /**
     * How each opened store ended up (release blocker spec 2026-12-11, F9).
     *
     * A plain or in-memory store is a fact the viewer is entitled to see, and
     * the only way to say it is to remember which path each name took. Purely a
     * diagnostic: nothing reads this to decide behaviour.
     */
    enum class StoreMode { ENCRYPTED, PLAIN, SESSION_ONLY }

    private val modes = ConcurrentHashMap<String, StoreMode>()

    /**
     * Whether a store that cannot be encrypted may be written to DISK.
     *
     * True for tests and debug builds, which rely on the plain file surviving a
     * process. A release build sets this false at startup
     * ([com.kennyb1201.kbstream.MainApplication]): a stranger's refresh token
     * must not sit readable on a box whose keystore failed, so the store becomes
     * [SessionOnlyPrefs] and costs one sign-in per launch instead.
     */
    @Volatile
    var allowPlaintextFallback: Boolean = true

    /**
     * The store for [name]: encrypted, or a plain store if the platform cannot
     * provide a key. Never throws.
     *
     * Pass [legacyPlaintext] `true` for a store that predates encryption and
     * held a secret in plain XML; any leftover file from that migration is
     * drained into the new store once.
     */
    fun prefs(
        context: Context,
        name: String,
        legacyPlaintext: Boolean = false
    ): SharedPreferences {
        val appContext = context.applicationContext
        cache[name]?.let { if (it.owner === appContext) return it.prefs }
        sessions[name]?.let { if (it.owner === appContext) return it.prefs }
        return synchronized(cache) {
            val existing = cache[name]
            if (existing != null && existing.owner === appContext) {
                existing.prefs
            } else {
                existing?.prefs?.close()
                open(appContext, name, legacyPlaintext).also { store ->
                    // Each kind keeps its own map: a persisted store is closed
                    // and reopened for a new owner, while the session-only one
                    // has nothing to reopen and must simply be the same object.
                    when (store) {
                        is DataStorePrefs -> cache[name] = Open(store, appContext)
                        is SessionOnlyPrefs ->
                            sessions[name] = OpenSession(store, appContext)
                    }
                }
            }
        }
    }

    /**
     * How [name] was opened, or null when this process never opened it.
     *
     * The settings surfaces use this to warn when a token store could not be
     * encrypted; diagnostics print [healthWord].
     */
    fun mode(name: String): StoreMode? = modes[name]

    /**
     * True when [name] has a non-empty file on disk in either format.
     *
     * Used by the key-ring restore to tell a genuinely fresh device (no file,
     * no key) from a stored key that could not be read this time. No value is
     * read here.
     */
    internal fun hasPersistedData(context: Context, name: String): Boolean {
        val dir = File(context.applicationContext.filesDir, DIR)
        fun nonEmpty(file: File): Boolean = file.isFile && file.length() > 0L
        return nonEmpty(File(dir, "$name$ENCRYPTED_SUFFIX")) ||
            nonEmpty(File(dir, "$name$PLAIN_SUFFIX"))
    }

    /**
     * Drops the cached store for [name] without deleting its files, and clears
     * a process-wide keyset failure so the next open tries the KeyStore again.
     *
     * Called between bounded key-ring restore retries: a keyset call that
     * failed once on the first launch after an update must not turn an intact
     * stored key into "no key" for the whole process.
     */
    internal fun reopenForRetry(context: Context, name: String): SharedPreferences {
        val appContext = context.applicationContext
        synchronized(cache) {
            cache.remove(name)?.prefs?.close()
            sessions.remove(name)
            modes.remove(name)
        }
        if (!encryptionAvailable) {
            encryptionAvailable = true
            keyFailure = null
        }
        return prefs(appContext, name)
    }

    /** True when any store this process opened is not encrypted. */
    fun isFallingBack(): Boolean = modes.values.any { it != StoreMode.ENCRYPTED }

    /**
     * The paste line for diagnostics: `encrypted`, or the worst mode with a
     * count, e.g. `plain:2` / `session-only:1`. Values are never included.
     */
    fun healthWord(): String {
        val counts = modes.values.toList().groupingBy { it }.eachCount()
        if (counts.isEmpty()) return "unknown"
        val session = counts[StoreMode.SESSION_ONLY] ?: 0
        val plain = counts[StoreMode.PLAIN] ?: 0
        val count = when {
            session > 0 -> "session-only:$session"
            plain > 0 -> "plain:$plain"
            else -> return "encrypted"
        }
        // The reason rides along: without it the line says a store fell back but
        // not why, and 2026-12-12 was a whole field report spent on that gap.
        val why = keyFailure ?: return count
        return "$count/$why"
    }

    /**
     * Drops every cached store belonging to [profileId] (its resolved names are
     * `"<profileId>.<base>"`). Called when a profile is deleted: the cached
     * instance would otherwise keep serving that profile's secrets from memory,
     * and a profile later recreated with the same id would get the stale store
     * instead of a fresh one.
     */
    fun evictProfile(profileId: String) {
        if (profileId.isBlank()) return
        val prefix = "$profileId."
        cache.keys.toList().forEach { key ->
            if (key.startsWith(prefix)) evict(key)
        }
        modes.keys.toList().forEach { key ->
            if (key.startsWith(prefix)) modes.remove(key)
        }
    }

    /**
     * [evictProfile] AND its files: a deleted profile's tokens must not stay on
     * disk. The files are outside the ordinary prefs directory, so a profile
     * delete has to sweep them explicitly - that is what this is for.
     */
    fun discardProfile(context: Context, profileId: String) {
        if (profileId.isBlank()) return
        val appContext = context.applicationContext
        val prefix = "$profileId."
        evictProfile(profileId)
        runCatching {
            secureDir(appContext).listFiles()
                ?.filter { it.name.startsWith(prefix) }
                ?.forEach { it.delete() }
        }.onFailure { e ->
            Log.w(TAG, "could not delete secure files for a profile: ${e.message}")
        }
    }

    /**
     * Drops one cached store belonging to [name] and deletes its file.
     *
     * The recovery half of a store that will not open: the ciphertext on disk
     * outlives the key that decrypts it (a restored backup, a re-flashed device,
     * a keyset an earlier build left half-written), and a store like that throws
     * on every open forever. Deleting the file is the only way back for a caller
     * that can accept the loss - a session it is about to write fresh anyway.
     * Evicting first matters: a cached instance would otherwise keep serving the
     * deleted file's contents.
     *
     * Returns true when there was a file to delete.
     */
    fun discard(context: Context, name: String): Boolean {
        val appContext = context.applicationContext
        evict(name)
        if (isKeyRingStore(name)) Log.i(KEYRING_TAG, "discard store=$name")
        return runCatching {
            val dir = secureDir(appContext)
            val encrypted = File(dir, "$name$ENCRYPTED_SUFFIX")
            val plain = File(dir, "$name$PLAIN_SUFFIX")
            val existed = encrypted.exists() || plain.exists()
            encrypted.delete()
            plain.delete()
            existed
        }.getOrDefault(false)
    }

    // ── Opening ──────────────────────────────────────────────────────

    /**
     * Opens [name] in the strongest form this device allows.
     *
     * Three outcomes:
     *
     *  - encrypted: the normal path;
     *  - plain: no keyset on this device. The session persists in the app's
     *    private directory and encryption is retried on every launch, so the
     *    first launch that gets a keyset adopts the file and deletes it;
     *  - session only: no keyset AND the caller refused the file
     *    (`allowPlaintextFallback = false`). The values live in memory only and a
     *    restart asks the viewer to reconnect - logged and reported, never silent.
     *
     * Whichever it is, the mode and the reason are recorded, so diagnostics say
     * `plain:11/KeyStoreException` rather than just naming a fallback.
     */
    private fun open(context: Context, name: String, legacyPlaintext: Boolean): SharedPreferences {
        val encryptedStore = encrypted(context, name)
        if (encryptedStore != null) {
            modes[name] = StoreMode.ENCRYPTED
            markEncryptionWorked(context)
            adopt(context, name, encryptedStore, legacyPlaintext)
            recoverPlaintextStore(context, name, encryptedStore)
            return encryptedStore
        }
        /*
         * The keystore answered nothing, so the fallback decides whether the
         * viewer stays signed in after a restart. Field report 2026-12-12 (TCL,
         * Android 12, armeabi-v7a): every store came out session-only and every
         * restart signed the box out - an app that forgets a sign-in on each
         * launch is worse for its owner than a token in the app's private
         * directory, which is where Android put the file the DataStore move
         * replaced anyway.
         *
         * So a broken keystore persists to the plain file and nothing else. The
         * encryption is retried on every launch, and the first launch that gets
         * a keyset adopts this file and deletes it (recoverPlaintextStore), so
         * the downgrade repairs itself. The mode is reported, never silent, and
         * `allowPlaintextFallback = false` still exists as the switch a caller
         * uses to refuse the file outright - the PIN and token tests use it.
         */
        if (!allowPlaintextFallback) {
            modes[name] = StoreMode.SESSION_ONLY
            Log.e(
                TAG,
                "token store '$name' cannot be encrypted and the fallback is off " +
                    "(${keyFailureWord()}) - keeping it in memory only"
            )
            if (isKeyRingStore(name)) {
                Log.w(KEYRING_TAG, "fallback-open store=$name mode=session-only")
            }
            reportFallback(name, "session-only")
            return SessionOnlyPrefs()
        }
        modes[name] = StoreMode.PLAIN
        Log.w(
            TAG,
            "token store '$name' has no keyset (${keyFailureWord()}) - " +
                "persisting to the plain file, retried for encryption next launch"
        )
        if (isKeyRingStore(name)) {
            Log.w(KEYRING_TAG, "fallback-open store=$name mode=plain")
        }
        reportFallback(name, "plain")
        val store = plain(context, name)
        adopt(context, name, store, legacyPlaintext)
        return store
    }

    /**
     * Why the last keyset attempt failed: the exception class, not the word
     * "fallback". A report that says "token store fallback" cannot be acted on;
     * `KeyStoreException` and `InvalidProtocolBufferException` point at two
     * different faults (a provider that refuses to make a key, and a keyset left
     * half-written on disk).
     */
    @Volatile
    private var keyFailure: String? = null

    /** The failure as one short word for the log and the diagnostics line. */
    private fun keyFailureWord(): String = keyFailure ?: "no attempt"

    /**
     * Once per process per store: lets Kenny see how common the fallback is
     * without a store name leaving the device in a form that identifies anyone.
     */
    private fun reportFallback(name: String, mode: String) {
        // A process opens 11 stores on a phone; eleven copies of one fault is
        // noise, not evidence. The first one carries the reason and the rest are
        // counted by [healthWord].
        if (!fallbackReported.compareAndSet(false, true)) return
        runCatching {
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                IllegalStateException("token store fallback: ${keyFailureWord()}"),
                mapOf("store" to name, "tokenStore" to mode, "reason" to keyFailureWord()),
                // Group by failure reason, not by the first caller's stack:
                // the old grouping made one broken keystore look like a dozen
                // separate Sentry issues depending on which store opened first.
                fingerprint = listOf("token-store-fallback", keyFailureWord())
            )
        }
    }

    private val fallbackReported = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The plaintext fallback file for [name], if a previous launch left one. */
    private fun recoverPlaintextStore(
        context: Context,
        name: String,
        target: SharedPreferences
    ) {
        val file = File(secureDir(context), "$name$PLAIN_SUFFIX")
        if (!file.exists()) return
        val marker = Prefs.file(context, MIGRATION_PREFS)
        val key = "recovered:$name"
        // A marker never authorises deleting an unexamined file: an update
        // may have written a new plain fallback after the first recovery, and
        // that copy can be the only DEK left. Always read and merge it first;
        // only an absent or verifiably empty file is safe to remove.
        // Opening the old plain file is the only way to read it, and it is
        // opened through the same encrypted-or-plain factory so its format is
        // whatever the build that wrote it used.
        val reader = plain(context, name)
        reader.preloadBlocking()
        val read = runCatching { reader.all }
        val readFailed = reader.lastLoadFailed()
        reader.close()
        if (read.isFailure) {
            // A failed read is not an empty store: keep the file so the next
            // open retries instead of deleting the only copy of the key.
            Log.w(TAG, "could not read the plaintext fallback for '$name'; will retry")
            if (isKeyRingStore(name)) {
                Log.w(KEYRING_TAG, "plain-recovery-keep store=$name reason=read-failed")
            }
            return
        }
        if (readFailed) {
            // DataStorePrefs surfaces a decode failure as lastLoadFailed rather
            // than by throwing; an empty snapshot from that path is not proof
            // the file is empty, so keep it for the next launch.
            Log.w(TAG, "could not decode the plaintext fallback for '$name'; will retry")
            if (isKeyRingStore(name)) {
                Log.w(KEYRING_TAG, "plain-recovery-keep store=$name reason=decode-failed")
            }
            return
        }
        val entries: Map<String, *> = read.getOrNull().orEmpty()
        val copied = copyInto(target, entries)
        if (!copied) return
        runCatching { file.delete() }
        marker.edit().putBoolean(key, true).apply()
        if (isKeyRingStore(name)) {
            Log.i(KEYRING_TAG, "plain-recovery-delete store=$name entries=${entries.size}")
        }
        Log.i(TAG, "moved '$name' from the plaintext fallback into the encrypted store")
    }

    /** Remembers that a keyset was built once on this device (never a secret). */
    private fun markEncryptionWorked(context: Context) {
        runCatching {
            val marker = Prefs.file(context, MIGRATION_PREFS)
            if (!marker.getBoolean(KEY_ENCRYPTION_WORKED, false)) {
                marker.edit().putBoolean(KEY_ENCRYPTION_WORKED, true).apply()
            }
        }
    }

    /** Kept for tests: whether a keyset was ever built on this device. */
    internal fun encryptionEverWorked(context: Context): Boolean = runCatching {
        Prefs.file(context, MIGRATION_PREFS).getBoolean(KEY_ENCRYPTION_WORKED, false)
    }.getOrDefault(false)

    /** The encrypted store, or null when this device cannot provide a key. */
    private fun encrypted(context: Context, name: String): DataStorePrefs? {
        if (!encryptionAvailable) return null
        val aead = runCatching { aead(context) }.getOrElse { e ->
            // simpleName of the CAUSE is the actionable half: the wrapper this
            // throws is always IllegalStateException.
            val fault = e.cause ?: e
            val words = fault.message?.take(60)?.trim()
            keyFailure =
                fault.javaClass.simpleName + if (words.isNullOrEmpty()) "" else ":$words"
            Log.w(
                TAG,
                "no usable keyset for '$name' (${e.javaClass.simpleName}: " +
                    "${e.message?.take(160)}) - the plain file keeps the session"
            )
            encryptionAvailable = false
            return null
        }
        val file = File(secureDir(context), "$name$ENCRYPTED_SUFFIX")
        return DataStorePrefs(name = name, parent = scope) { child ->
            DataStoreFactory.create(
                serializer = AeadSerializer(aead, PreferencesStreamSerializer, name.toByteArray()),
                scope = child,
                produceFile = { file },
            )
        }
    }

    private fun plain(context: Context, name: String): DataStorePrefs {
        val file = File(secureDir(context), "$name$PLAIN_SUFFIX")
        return DataStorePrefs(name = name, parent = scope) { child ->
            DataStoreFactory.create(
                serializer = PreferencesStreamSerializer,
                scope = child,
                produceFile = { file },
            )
        }
    }

    /** AES-GCM under a keyset that lives in the AndroidKeyStore. */
    private fun aead(context: Context): Aead {
        AeadConfig.register()
        return runCatching { buildAead(context) }.getOrElse { first ->
            // Some providers fail the first keystore call of a launch on an
            // older device and answer the second (a transient provider error,
            // not a missing key). One retry, then the fault is named.
            runCatching { buildAead(context) }.getOrElse { second ->
                throw IllegalStateException(
                    "keyset unavailable: ${first.javaClass.simpleName}: " +
                        "${first.message?.take(80)}; retry: " +
                        "${second.javaClass.simpleName}: ${second.message?.take(80)}",
                    second
                )
            }
        }
    }

    /**
     * The keyset, wrapped by the AndroidKeyStore master key.
     *
     * `withSharedPref` takes (context, keyset name, PREFERENCES FILE name). The
     * code here used to pass [MASTER_KEY_URI] as that third argument, so Android
     * was asked for a preferences file called
     * `android-keystore://kbstream_secure_prefs_v1` - which it refuses with
     * `IllegalArgumentException`, and the master key URI was never set at all.
     * Every store on every device therefore fell back, and the field reports of
     * 2026-12-12 (TCL and the sync phone, `plain:11/IllegalArgumentException`)
     * were this one wrong argument, not a broken keystore.
     */
    private fun buildAead(context: Context): Aead = AndroidKeysetManager.Builder()
        .withSharedPref(context, KEYSET_NAME, KEYSET_PREFS)
        .withMasterKeyUri(MASTER_KEY_URI)
        .withKeyTemplate(AesGcmKeyManager.aes256GcmTemplate())
        .build()
        .keysetHandle
        .getPrimitive(Aead::class.java)

    // ── One-time adoption ────────────────────────────────────────────

    /**
     * Moves the values this name had before it lived in [target].
     *
     * Two shapes of old store, both keyed by the same file name:
     *  - an EncryptedSharedPreferences file (ciphertext XML) — the store this
     *    replaces. Read with the same master key alias, copied, then deleted.
     *  - a plain XML file from before encryption existed. Its values are copied
     *    and the file is removed; [legacyPlaintext] also covers the
     *    `<name>.legacy.xml` a previous build may have left mid-migration.
     *
     * Each is marked done in [MIGRATION_PREFS] only after the copy COMMITS, so a
     * failure retries on the next open instead of silently losing a session.
     */
    private fun adopt(
        context: Context,
        name: String,
        target: SharedPreferences,
        legacyPlaintext: Boolean
    ) {
        val marker = Prefs.file(context, MIGRATION_PREFS)
        if (legacyPlaintext) drainRetiredPlaintext(context, name, target, marker)
        adoptEncryptedPrefs(context, name, target, marker)
    }

    /**
     * The `<name>.legacy.xml` half of the pre-encryption migration: an older
     * build renamed the plaintext file aside and could have died before
     * draining it.
     */
    private fun drainRetiredPlaintext(
        context: Context,
        name: String,
        target: SharedPreferences,
        marker: SharedPreferences
    ) {
        val key = "retired:$name"
        val retiredName = "$name.legacy"
        val retired = File(prefsDir(context), "$retiredName.xml")
        if (!retired.exists()) {
            if (!marker.getBoolean(key, false)) {
                marker.edit().putBoolean(key, true).apply()
            }
            return
        }
        // Through the shim: it adopts the XML (and deletes it), so this is a
        // plain read of a file that is about to stop existing.
        val source = Prefs.file(context, retiredName)
        if (source is DataStorePrefs) source.preloadBlocking()
        val entries = source.all
        if (source is DataStorePrefs && source.lastLoadFailed()) return
        if (!copyInto(target, entries)) return
        Prefs.delete(context, retiredName)
        marker.edit().putBoolean(key, true).apply()
        if (isKeyRingStore(name)) Log.i(KEYRING_TAG, "adoption-delete store=$name source=legacy")
        Log.i(TAG, "drained the retired plaintext file for '$name'")
    }

    /** Copies the EncryptedSharedPreferences store this name used to live in. */
    private fun adoptEncryptedPrefs(
        context: Context,
        name: String,
        target: SharedPreferences,
        marker: SharedPreferences
    ) {
        val key = "adopted:$name"
        val legacy = File(prefsDir(context), "$name.xml")
        if (!legacy.exists()) {
            // Nothing to adopt. Mark it so this is not re-checked on every open.
            if (!marker.getBoolean(key, false)) {
                marker.edit().putBoolean(key, true).apply()
            }
            return
        }
        if (!isEncryptedSharedPreferences(legacy)) {
            if (looksLikePlaintext(legacy)) {
                adoptPlaintextStore(context, name, target, marker, key)
            } else {
                // Neither shape this knows: a blob from some other tool. Leave
                // it exactly as it is rather than guess at it - and do not
                // mark it done, so a later build can still recognise it.
                Log.w(TAG, "unrecognised store file for '$name'; leaving it alone")
            }
            return
        }
        val entries = runCatching {
            val old = EncryptedSharedPreferences.create(
                context,
                name,
                masterKey(context),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            old.all
        }.getOrElse { e ->
            // A store that will not open is the case the callers' discard()
            // path exists for. Leave the marker alone: if the key comes back,
            // the next process adopts it; if it never does, the caller rebuilds.
            Log.w(
                TAG,
                "could not read the encrypted store '$name' " +
                    "(${e.javaClass.simpleName}: ${e.message}) - will retry"
            )
            return
        }
        // ESP keeps its own keysets in this same map under reserved names; they
        // are state, not preferences, and copying them would leave junk in the
        // new store.
        val values = entries.filterKeys { !it.startsWith(RESERVED_PREFIX) }
        if (!copyInto(target, values)) return
        // Committed into the new store: the old file is now a second copy of
        // live credentials, so it goes. Deleting the file rather than
        // Context.deleteSharedPreferences because nothing in this process opens
        // that name any more, so there is no cached instance left to clear.
        runCatching { File(prefsDir(context), "$name.xml").delete() }
        marker.edit().putBoolean(key, true).apply()
        if (isKeyRingStore(name)) Log.i(KEYRING_TAG, "adoption-delete store=$name source=encrypted")
        Log.i(TAG, "adopted the encrypted store '$name' (${entries.size} entries)")
    }

    /**
     * A name that was plaintext before encryption existed (the Simkl session
     * was). Its values are read through the ordinary prefs shim, which adopts
     * the XML, copied, and then the shim's copy is deleted: the plaintext file
     * must stop existing either way.
     */
    private fun adoptPlaintextStore(
        context: Context,
        name: String,
        target: SharedPreferences,
        marker: SharedPreferences,
        markerKey: String
    ) {
        val source = Prefs.file(context, name)
        if (source is DataStorePrefs) source.preloadBlocking()
        val entries = source.all
        if (source is DataStorePrefs && source.lastLoadFailed()) return
        if (!copyInto(target, entries)) return
        Prefs.delete(context, name)
        marker.edit().putBoolean(markerKey, true).apply()
        if (isKeyRingStore(name)) Log.i(KEYRING_TAG, "adoption-delete store=$name source=plain")
        Log.i(TAG, "adopted the plaintext store '$name'")
    }

    /**
     * Merges [entries] into [target]; true only when the merge committed.
     *
     * Existing encrypted values win per key. The key-ring triple (account,
     * kid, DEK) moves as a unit: a partial triple is never copied, and a target
     * that already holds any of it keeps all of it.
     */
    private fun copyInto(target: SharedPreferences, entries: Map<String, *>): Boolean {
        if (entries.isEmpty()) return true
        if (target is DataStorePrefs) target.preloadBlocking()
        if (target is DataStorePrefs && target.lastLoadFailed()) return false
        val existing = target.all
        if (target is DataStorePrefs && target.lastLoadFailed()) return false
        val triple = setOf("dek", "kid", "account")
        val targetHasTriple = triple.any { existing.containsKey(it) }
        val targetHasFullTriple = triple.all { existing.containsKey(it) }
        val sourceHasTriple = triple.any { entries.containsKey(it) }
        val sourceHasFullTriple = triple.all { entries.containsKey(it) }
        val sourcePartialTriple = sourceHasTriple && !sourceHasFullTriple &&
            !targetHasFullTriple
        val merged = LinkedHashMap<String, Any?>()
        entries.forEach { (key, value) ->
            if (key in triple) {
                if ((!targetHasTriple || !targetHasFullTriple) && sourceHasFullTriple) {
                    merged[key] = value
                }
            } else if (!existing.containsKey(key)) {
                merged[key] = value
            }
        }
        if (merged.isEmpty()) return !sourcePartialTriple
        val editor = target.edit()
        merged.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> @Suppress("UNCHECKED_CAST")
                editor.putStringSet(key, value as Set<String>)
            }
        }
        val committed = editor.commit()
        // A source with a partial triple is not a mergeable unit: keep its file
        // so a later build can inspect it instead of deleting unexamined data.
        return committed && !sourcePartialTriple
    }

    private fun evict(name: String) {
        cache.remove(name)?.prefs?.close()
        sessions.remove(name)
        modes.remove(name)
    }

    private fun secureDir(context: Context): File =
        File(context.filesDir, DIR).also { it.mkdirs() }

    private fun prefsDir(context: Context): File =
        File(context.filesDir.parentFile, "shared_prefs")

    /**
     * Whether [file] is an EncryptedSharedPreferences store rather than a plain
     * XML one.
     *
     * The two look identical for the first byte: ESP keeps its ciphertext in an
     * ordinary `shared_prefs/<name>.xml`, with base64 key names and base64
     * values. What separates them is the keyset ESP embeds under a reserved
     * name. Reading an ESP file through the plain path would copy base64 as if
     * it were a token and then delete the only readable copy, which is a
     * sign-out - so this check runs first and the plain path is the fallback.
     */
    internal fun isEncryptedSharedPreferences(file: File): Boolean = runCatching {
        file.readText().contains(KEYSET_MARKER)
    }.getOrDefault(false)

    /**
     * Whether [file] holds ordinary preference XML. Only consulted for a file
     * this migration has already ruled out as an ESP store.
     */
    internal fun looksLikePlaintext(file: File): Boolean = runCatching {
        val head = ByteArray(64)
        val read = file.inputStream().use { it.read(head) }
        if (read <= 0) return@runCatching false
        val text = String(head, 0, read, Charsets.ISO_8859_1)
        text.contains("<map") || text.startsWith("<?xml")
    }.getOrDefault(false)

    private fun masterKey(context: Context): MasterKey =
        MasterKey.Builder(context, MASTER_KEY_ALIAS)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
}

/**
 * The preferences protobuf as a stream, so Tink can wrap it.
 *
 * `PreferencesSerializer` speaks okio and `AeadSerializer` speaks
 * InputStream/OutputStream; this is the seam between them and nothing else.
 * Neither side is closed here - the streams belong to DataStore.
 */
private object PreferencesStreamSerializer : Serializer<Preferences> {

    override val defaultValue: Preferences = emptyPreferences()

    override suspend fun readFrom(input: InputStream): Preferences =
        PreferencesSerializer.readFrom(input.source().buffer())

    override suspend fun writeTo(t: Preferences, output: OutputStream) {
        val sink = output.sink().buffer()
        PreferencesSerializer.writeTo(t, sink)
        sink.flush()
    }
}
