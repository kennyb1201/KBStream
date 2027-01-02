package com.kennyb1201.kbstream.data.settings.prefs

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Every preference store in the app, moved onto DataStore without moving the
 * callers.
 *
 * The app reads and writes preferences through the `SharedPreferences` API in
 * about a thousand places - `getBoolean`, `edit().putString(..).apply()`, and
 * so on - and every one of those lines stays exactly as it is. What changes is
 * where the file lives and how it is written: [file] hands back a
 * [SharedPreferences] whose storage is a DataStore file
 * (`files/datastore/<name>.preferences_pb`) instead of
 * `shared_prefs/<name>.xml`.
 *
 * ## Why a shim and not a rewrite
 *
 * A `SharedPreferences`-shaped store is synchronous by contract: `getString`
 * returns a value, not a `Flow`, and `commit()` reports whether the write
 * landed. DataStore is the opposite - every read and write is suspending. The
 * shim bridges the two by keeping the decoded preference set in memory: reads
 * are served from that snapshot, `apply()` updates it and queues the disk write,
 * and `commit()` updates it and blocks until the queue has written that batch.
 * The snapshot is loaded (and the XML migrated) the first time a store is
 * touched, so a read before [Prefs.warm] has warmed it still returns the right
 * value - it just pays for the load on the calling thread, exactly as opening a
 * `SharedPreferences` file always did.
 *
 * ## The one-time migration
 *
 * [SharedPreferencesMigration] imports every key from the existing
 * `shared_prefs/<name>.xml` into the DataStore file on its first open and
 * deletes the emptied XML. Store NAMES are unchanged, because profile scoping
 * (`ProfileStorage.prefsName`), profile deletion
 * (`ProfileManager.namespaces`) and backups all address these stores by name;
 * only the file format moves.
 *
 * ## Identity and lifetime
 *
 * DataStore refuses to let two instances own one file, so stores are cached per
 * file path for the life of the process ([Prefs.file] returns the same instance
 * for the same name). [Prefs.delete] cancels that instance before removing the
 * file, which is what keeps the "delete a profile, then recreate it with the
 * same id" path working.
 */

private const val TAG = "PREF"

/** One staged write batch, as the editor submitted it. */
internal data class QueuedWriteBatch(
    val values: Map<String, Any?>,
    val clear: Boolean,
)

/**
 * Coalesces write batches that queued while the writer was busy (Batch G, fifth
 * sweep). The merged batch is the same transformation as applying the queued
 * batches one after another: a `clear` discards everything before it, later
 * values win per key, and a null value still means remove.
 */
internal object PreferenceWriteMerge {
    fun coalesce(batches: List<QueuedWriteBatch>): QueuedWriteBatch {
        var clear = false
        val values = LinkedHashMap<String, Any?>()
        batches.forEach { batch ->
            if (batch.clear) {
                clear = true
                values.clear()
            }
            batch.values.forEach { (key, value) -> values[key] = value }
        }
        return QueuedWriteBatch(values = values, clear = clear)
    }
}

/** Writes are queued in call order; one consumer applies them in merged batches. */
private class Write(
    val batch: QueuedWriteBatch,
    val done: CompletableDeferred<Boolean>?,
)

/**
 * A [SharedPreferences] view over one DataStore preferences file.
 *
 * Internal on purpose: callers get theirs from [Prefs.file], which also owns the
 * one-instance-per-file rule.
 */
internal class DataStorePrefs(
    private val name: String,
    parent: CoroutineScope,
    produceStore: (CoroutineScope) -> DataStore<Preferences>,
) : SharedPreferences {

    /** Own job so [close] can release the file for a later instance. */
    private val job = SupervisorJob(parent.coroutineContext[Job])

    private val scope = CoroutineScope(parent.coroutineContext + job)

    /**
     * The store is built from this instance's own scope, so cancelling [close]
     * releases the file. A caller that needs a different serializer (the
     * encrypted token store) supplies its own; [Prefs] supplies the ordinary
     * preferences file with its one-time XML adoption.
     */
    private val store: DataStore<Preferences> = produceStore(scope)

    private val listeners =
        CopyOnWriteArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()

    /** One-shot listeners waiting for this store's first successful decode. */
    private val loadListeners = CopyOnWriteArrayList<() -> Unit>()

    private val writes = Channel<Write>(Channel.UNLIMITED)

    /**
     * How many `store.edit` calls this store has actually issued. Test hook for
     * the coalescing contract: a burst of queued batches must collapse into one
     * disk rewrite, not one per batch.
     */
    @Volatile
    internal var diskEditCount: Int = 0
        private set

    private val loaded = AtomicBoolean(false)

    /** True when the latest disk read failed; the snapshot is not trusted yet. */
    @Volatile
    private var loadFailed = false

    /** Elapsed milliseconds of the last decode attempt (0 until loaded). */
    @Volatile
    private var loadMillis: Long = 0L

    /** Cold applies waiting for this store's decode, strictly FIFO (A2). */
    private val coldApplyLock = Any()
    private val pendingColdApplies = ArrayDeque<Pair<Map<String, Any?>, Boolean>>()
    private var coldApplyScheduled = false

    /** Exposes a failed decode to callers that must not treat it as empty. */
    internal fun lastLoadFailed(): Boolean = loadFailed

    /** True once this store's first decode has landed. */
    internal fun isLoaded(): Boolean = loaded.get()

    internal fun loadElapsedMs(): Long = loadMillis

    /** Registers a one-shot callback for the first loaded snapshot. */
    internal fun addLoadListener(listener: () -> Unit) {
        loadListeners.addIfAbsent(listener)
    }

    internal fun warmAsync() {
        if (!loaded.get()) Prefs.enqueueWarm(this)
    }

    internal fun preloadBlocking(): Boolean = loadNow()

    /** Applies a staged write after an off-main decode, for the warm dispatcher. */
    internal fun applyWhenLoaded(values: Map<String, Any?>, clear: Boolean) {
        if (!job.isActive) return
        if (!ensureLoaded()) return
        if (applyOrdered(values, clear)) Prefs.enqueueApply(this)
    }

    /**
     * Queues a cold apply behind every earlier one for THIS store, so two
     * `apply()` calls can never be reordered by the warm actor pool (A2).
     */
    internal fun enqueueColdApply(values: Map<String, Any?>, clear: Boolean) {
        if (!job.isActive) return
        var changed: Set<String>? = null
        val kick = synchronized(coldApplyLock) {
            pendingColdApplies.addLast(values.toMap() to clear)
            changed = applyToSnapshot(values, clear)
            if (coldApplyScheduled) {
                false
            } else {
                coldApplyScheduled = true
                true
            }
        }
        changed?.let(::notifyListeners)
        if (kick) Prefs.enqueueApply(this)
    }

    /**
     * One ordered write decision under [coldApplyLock]: queued cold writes are
     * strictly FIFO, and a write that arrives while any are pending MUST join
     * the queue behind them rather than jump them with a direct submit.
     * Returns true when the caller must schedule the warm drain actor.
     */
    private fun applyOrdered(values: Map<String, Any?>, clear: Boolean): Boolean {
        var changed: Set<String>? = null
        val kick = synchronized(coldApplyLock) {
            if (!loaded.get() || pendingColdApplies.isNotEmpty()) {
                pendingColdApplies.addLast(values.toMap() to clear)
                changed = applyToSnapshot(values, clear)
                if (coldApplyScheduled) {
                    false
                } else {
                    coldApplyScheduled = true
                    true
                }
            } else {
                submit(values.toMap(), clear, null)
                false
            }
        }
        // SharedPreferences.apply() is visible to the caller's next read even
        // when the store is still decoding: update the snapshot now, and let
        // loadNow merge the pending queue when the disk decode lands.
        changed?.let(::notifyListeners)
        return kick
    }

    /** Applies a staged batch to the in-memory snapshot, returning its keys. */
    private fun applyToSnapshot(values: Map<String, Any?>, clear: Boolean): Set<String> =
        synchronized(this) {
            val next = if (clear) LinkedHashMap() else LinkedHashMap(snapshot)
            values.forEach { (key, value) ->
                if (value == null) next.remove(key) else next[key] = value
            }
            snapshot = next
            if (clear) snapshot.keys + values.keys else values.keys
        }

    /** Drains this store's queued cold applies on one warm actor, in order. */
    internal fun drainColdApplies() {
        try {
            if (!ensureLoaded()) {
                // Do not clear pendingColdApplies here: a transient read
                // failure or a main-thread guard used to drop every cold write
                // that had already been applied to the snapshot. Keep the FIFO
                // intact for the next successful decode/drain.
                synchronized(coldApplyLock) {
                    coldApplyScheduled = false
                }
                return
            }
            synchronized(coldApplyLock) {
                while (true) {
                    val next = pendingColdApplies.removeFirstOrNull()
                    if (next == null) {
                        coldApplyScheduled = false
                        break
                    }
                    submit(next.first, next.second, null, notify = false)
                }
            }
        } catch (error: Throwable) {
            synchronized(coldApplyLock) {
                coldApplyScheduled = false
            }
            throw error
        }
    }

    internal suspend fun awaitLoaded(): Boolean {
        if (loaded.get()) return true
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { loadNow() }
    }

    internal fun isOnMainLooperThread(): Boolean = onCompositionThread()

    /**
     * The decoded store. Replaced wholesale, never mutated in place, so a read
     * on any thread sees one consistent map.
     */
    @Volatile
    private var snapshot: Map<String, Any?> = emptyMap()

    init {
        scope.launch { drainWrites() }
    }

    // ── Reads ────────────────────────────────────────────────────────

    override fun getAll(): Map<String, *> {
        ensureLoaded()
        return HashMap(snapshot)
    }

    /**
     * Reads are type-strict on purpose, exactly like the platform's.
     *
     * `getInt` on a key a sync pull wrote as a Long must throw
     * `ClassCastException`, not quietly answer with the default: the app has
     * read paths that catch that and re-read as the other type (see
     * `AppPreferences.getAccentIndex`), and a shim that swallowed the type
     * mismatch would turn "a synced value" into "no value" without a word.
     * An ABSENT key still returns [defValue].
     */
    override fun getString(key: String?, defValue: String?): String? {
        val value = stored(key) ?: return defValue
        return value as String
    }

    override fun getStringSet(
        key: String?,
        defValues: MutableSet<String>?,
    ): MutableSet<String>? {
        val values = stored(key) ?: return defValues
        @Suppress("UNCHECKED_CAST")
        val set = values as Set<String>
        return LinkedHashSet(set)
    }

    override fun getInt(key: String?, defValue: Int): Int {
        val value = stored(key) ?: return defValue
        return value as Int
    }

    override fun getLong(key: String?, defValue: Long): Long {
        val value = stored(key) ?: return defValue
        return value as Long
    }

    override fun getFloat(key: String?, defValue: Float): Float {
        val value = stored(key) ?: return defValue
        return value as Float
    }

    override fun getBoolean(key: String?, defValue: Boolean): Boolean {
        val value = stored(key) ?: return defValue
        return value as Boolean
    }

    override fun contains(key: String?): Boolean = stored(key) != null

    private fun stored(key: String?): Any? {
        if (key == null) return null
        ensureLoaded()
        return snapshot[key]
    }

    // ── Writes ───────────────────────────────────────────────────────

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) {
        if (listener == null) return
        listeners.addIfAbsent(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) {
        if (listener == null) return
        listeners.remove(listener)
    }

    /** One staged batch; nothing is visible until `apply`/`commit`. */
    private inner class Editor : SharedPreferences.Editor {

        private val values = LinkedHashMap<String, Any?>()

        private var clear = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor =
            stage(key, value)

        override fun putStringSet(
            key: String?,
            value: MutableSet<String>?,
        ): SharedPreferences.Editor = stage(key, value?.let { LinkedHashSet(it) })

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor =
            stage(key, value)

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor =
            stage(key, value)

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor =
            stage(key, value)

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor =
            stage(key, value)

        override fun remove(key: String?): SharedPreferences.Editor = stage(key, null)

        override fun clear(): SharedPreferences.Editor {
            values.clear()
            clear = true
            return this
        }

        override fun commit(): Boolean {
            // A closed store has no writer left to answer, so a commit here is a
            // failure rather than a wait for something that is never coming.
            if (!job.isActive) return false
            // commit() is the blocking durability fence. Decode first so a
            // queued commit from a setup/worker path never drops because the
            // store had not been read yet; a read failure still leaves it
            // unloaded and submit() refuses below.
            if (!loaded.get()) loadNow()
            val done = CompletableDeferred<Boolean>()
            synchronized(coldApplyLock) {
                if (loaded.get()) {
                    // Earlier queued cold applies are OLDER than this commit:
                    // land them first, in FIFO order, before this batch.
                    while (true) {
                        val next = pendingColdApplies.removeFirstOrNull() ?: break
                        submit(next.first, next.second, null, notify = false)
                    }
                }
                submit(values.toMap(), clear, done)
            }
            return runBlocking { done.await() }
        }

        override fun apply() {
            // A cold apply must never decode on the main thread. Hand the write
            // to the bounded warm dispatcher, which decodes and submits off the
            // caller's thread; a failed decode still refuses inside submit().
            if (!job.isActive) return
            if (applyOrdered(values, clear)) Prefs.enqueueApply(this@DataStorePrefs)
        }

        private fun stage(key: String?, value: Any?): SharedPreferences.Editor {
            if (key != null) values[key] = value
            return this
        }
    }

    /**
     * Publishes [values] to the snapshot immediately (so the caller's next read
     * sees its own write, as `SharedPreferences` promises), then hands the batch
     * to the writer.
     */
    private fun submit(
        values: Map<String, Any?>,
        clear: Boolean,
        done: CompletableDeferred<Boolean>?,
        notify: Boolean = true
    ) {
        if (!job.isActive) {
            done?.complete(false)
            return
        }
        if (!ensureLoaded()) {
            // Never rewrite an unreadable file from an empty snapshot: that is
            // how one failed decode becomes permanent key loss.
            if (clear && name.startsWith("sync_keyring")) {
                Log.i("SYNC_KEYRING", "clear store=$name accepted=false reason=read-failed")
            }
            done?.complete(false)
            return
        }
        if (clear && name.startsWith("sync_keyring")) {
            Log.i("SYNC_KEYRING", "clear store=$name accepted=true")
        }
        val changed = synchronized(this) {
            val next = if (clear) LinkedHashMap() else LinkedHashMap(snapshot)
            values.forEach { (key, value) ->
                if (value == null) next.remove(key) else next[key] = value
            }
            snapshot = next
            values.keys
        }
        if (clear) {
            writes.trySend(Write(QueuedWriteBatch(values, true), done))
            if (notify) notifyListeners(snapshot.keys + values.keys)
            return
        }
        writes.trySend(Write(QueuedWriteBatch(values, false), done))
        if (notify) notifyListeners(changed)
    }

    /**
     * Applies queued batches in order, coalescing every batch already waiting
     * when the drain wakes into ONE `store.edit` rewrite.
     *
     * Durability fence: a commit's `done` is completed only after the merged
     * edit that contains it has landed (or failed, in which case every merged
     * `done` gets false and memory reloads from disk). A durability write is
     * never delayed behind a burst because the burst itself is one edit.
     */
    private suspend fun drainWrites() {
        for (first in writes) {
            val batch = ArrayList<Write>()
            batch += first
            while (true) {
                batch += writes.tryReceive().getOrNull() ?: break
            }
            val merged = PreferenceWriteMerge.coalesce(batch.map { it.batch })
            val ok = try {
                diskEditCount += 1
                store.edit { prefs ->
                    if (merged.clear) prefs.clear()
                    merged.values.forEach { (key, value) ->
                        if (value == null) {
                            remove(prefs, key)
                        } else {
                            prefs.putValue(key, value)
                        }
                    }
                }
                true
            } catch (cancellation: CancellationException) {
                // [close] cancels this job; every caller merged into this edit
                // must be released rather than wait for a writer that is never
                // coming back.
                batch.forEach { it.done?.complete(false) }
                throw cancellation
            } catch (error: Exception) {
                Log.w(TAG, "could not write '$name': ${error.message}")
                false
            }
            // The in-memory snapshot is the only copy a reader trusts; if the
            // write failed, re-read the store so memory stops disagreeing with
            // disk instead of silently claiming a value that was never saved.
            if (!ok) reload()
            batch.forEach { it.done?.complete(ok) }
        }
    }

    private fun remove(prefs: MutablePreferences, key: String) {
        prefs -= stringPreferencesKey(key)
        prefs -= intPreferencesKey(key)
        prefs -= longPreferencesKey(key)
        prefs -= floatPreferencesKey(key)
        prefs -= booleanPreferencesKey(key)
        prefs -= stringSetPreferencesKey(key)
    }

    /**
     * Writes [value] under [key], first dropping the other typed forms of it.
     *
     * In a [MutablePreferences] an int key and a long key with the same name are
     * two different keys, so a value that CHANGES TYPE would otherwise leave the
     * old one behind and the store would hold both. SharedPreferences holds one
     * value per name, and the app changes types on purpose (a sync pull writes a
     * Long where the device wrote an Int - see `getAccentIndex`), so a write here
     * has to mean one value.
     */
    @Suppress("UNCHECKED_CAST")
    private fun MutablePreferences.putValue(key: String, value: Any) {
        remove(this, key)
        val typed = when (value) {
            is String -> stringPreferencesKey(key)
            is Int -> intPreferencesKey(key)
            is Long -> longPreferencesKey(key)
            is Float -> floatPreferencesKey(key)
            is Boolean -> booleanPreferencesKey(key)
            is Set<*> -> stringSetPreferencesKey(key) as Preferences.Key<Any>
            else -> stringPreferencesKey(key)
        }
        val stored = if (value is Set<*>) value.filterIsInstance<String>().toSet() else value
        this[typed as Preferences.Key<Any>] = stored
    }

    private fun notifyListeners(keys: Set<String>) {
        if (keys.isEmpty() || listeners.isEmpty()) return
        val delivery = Runnable {
            listeners.forEach { listener ->
                keys.forEach { listener.onSharedPreferenceChanged(this, it) }
            }
        }
        val main = Looper.getMainLooper()
        if (Looper.myLooper() == main) {
            delivery.run()
        } else {
            Handler(main).post(delivery)
        }
    }

    // ── Loading ──────────────────────────────────────────────────────

    /** Blocks until the store has been decoded, migrations included. */
    internal fun preload() {
        ensureLoaded()
    }

    internal data class StoreLoadStats(
        val name: String,
        val loaded: Boolean,
        val failed: Boolean,
        val loadMs: Long
    )

    companion object {
        private val stats = java.util.concurrent.ConcurrentHashMap<String, StoreLoadStats>()

        private fun recordStats(statsValue: StoreLoadStats) {
            stats[statsValue.name] = statsValue
        }

        internal fun statsFor(name: String): StoreLoadStats? = stats[name]

        internal fun statsSnapshot(): Map<String, StoreLoadStats> = stats.toMap()
    }

    /**
     * True on the Android main Looper, whatever the thread is called.
     *
     * Closing the old Robolectric name exemption is deliberate: production
     * code must behave the same in Robolectric and on a Fire Stick, and a test
     * that names its thread "main" must see the non-blocking composition path
     * too. Tests that seed a store through XML use commit()/preloadBlocking().
     */
    private fun onCompositionThread(): Boolean =
        Looper.myLooper() != null &&
            Looper.myLooper() == Looper.getMainLooper()

    private fun ensureLoaded(): Boolean {
        if (loaded.get()) return true
        if (onCompositionThread()) {
            // Round 2 C5: never runBlocking on a first touch from composition.
            // Decode through the bounded warm dispatcher instead; identity
            // stores are joined before the first frame, and a cold cosmetic
            // store serves defaults until this decode lands.
            Prefs.enqueueWarm(this)
            return false
        }
        return loadNow()
    }

    private fun loadNow(): Boolean {
        var loadedNow = false
        var decodeFailed = false
        var keys: Set<String> = emptySet()
        // Same lock order as applyOrdered: cold queue first, snapshot second.
        // The decoded file is merged with any optimistic cold writes already
        // visible to readers, so a pending apply is never briefly reverted.
        synchronized(coldApplyLock) {
            synchronized(this) {
                if (loaded.get()) return true
                val startedNs = System.nanoTime()
                val decoded = readStore()
                val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L
                loadMillis = elapsedMs
                if (decoded == null) {
                    loadFailed = true
                    recordStats(StoreLoadStats(name, loaded = false, failed = true, loadMs = elapsedMs))
                    decodeFailed = true
                } else {
                    val merged = LinkedHashMap(decoded)
                    pendingColdApplies.forEach { (values, clear) ->
                        if (clear) merged.clear()
                        values.forEach { (key, value) ->
                            if (value == null) merged.remove(key) else merged[key] = value
                        }
                    }
                    snapshot = merged
                    loadFailed = false
                    loaded.set(true)
                    keys = merged.keys
                    loadedNow = true
                    recordStats(StoreLoadStats(name, loaded = true, failed = false, loadMs = elapsedMs))
                }
            }
        }
        if (decodeFailed) return false
        if (loadedNow) {
            // A completed load is a visible change to every key: listeners and
            // ProfileManager's re-emit both wake from here (B1).
            notifyListeners(keys)
            loadListeners.toList().forEach { listener -> runCatching { listener() } }
            val kick = synchronized(coldApplyLock) {
                if (pendingColdApplies.isNotEmpty() && !coldApplyScheduled) {
                    coldApplyScheduled = true
                    true
                } else false
            }
            if (kick) Prefs.enqueueApply(this)
        }
        return true
    }

    private fun reload() {
        val reread = readStore()
        if (reread == null) {
            loadFailed = true
            loaded.set(false)
            return
        }
        synchronized(coldApplyLock) {
            synchronized(this) {
                val merged = LinkedHashMap(reread)
                pendingColdApplies.forEach { (values, clear) ->
                    if (clear) merged.clear()
                    values.forEach { (key, value) ->
                        if (value == null) merged.remove(key) else merged[key] = value
                    }
                }
                snapshot = merged
                loadFailed = false
            }
        }
    }

    private fun readStore(): Map<String, Any?>? {
        val decoded = try {
            runBlocking { store.data.first() }
        } catch (e: Exception) {
            // A store that cannot be read must not take the caller down with
            // it: a preference read is never worth a crash. Keep it unloaded so
            // a retry can recover it, and never let a later write replace the
            // file with an empty snapshot.
            Log.w(TAG, "could not read '$name': ${e.message}")
            if (name.startsWith("sync_keyring")) {
                Log.w("SYNC_KEYRING", "read-failure-empty store=$name error=${e.javaClass.simpleName}")
            }
            return null
        }
        return decoded.asMap().entries.associate { (key, value) -> key.name to value }
    }

    /**
     * Cancels this store's work and waits for the file to be released.
     *
     * The wait is the point: DataStore keeps a process-wide record of the files
     * it owns and refuses a second owner, and cancelling a scope releases that
     * record asynchronously. Reopening the same path - a profile deleted and
     * recreated, a new Application over the same data directory - would race it
     * and throw. Nothing calls this from inside the store's own scope, so the
     * wait cannot deadlock.
     */
    internal fun close() {
        runBlocking {
            job.cancelAndJoin()
            // Anything queued after the writer stopped would otherwise wait for
            // an answer that never comes.
            while (true) {
                val leftover = writes.tryReceive().getOrNull() ?: break
                leftover.done?.complete(false)
            }
        }
    }
}

/**
 * The registry: one [DataStorePrefs] per store name per process.
 *
 * Stores are keyed by the resolved DataStore file path rather than by name, so
 * two `Context`s with different data directories never share a store, and the
 * same `Context` never opens one file twice. An Application that is not the one
 * that opened a store (a test runner hands out a new one per test) replaces it
 * instead of inheriting it - see [Open].
 */
object Prefs {

    internal const val ONBOARDING_STORE = "kbstream_onboarding"
    internal const val PROFILES_STORE = "kbstream_profiles"

    private const val DIR = "datastore"

    private const val SUFFIX = ".preferences_pb"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Batch A: one bounded actor dispatcher for warm decodes and cold applies.
     * Four workers cap concurrent DataStore reads/migrations, while the channel
     * keeps request order. Duplicate warm names coalesce.
     */
    private const val WARM_ACTORS = 4
    private sealed interface WarmTask {
        val key: String
        data class ByName(val app: Context, val name: String) : WarmTask {
            override val key: String get() = "name:${System.identityHashCode(app)}:$name"
        }
        data class ByInstance(val store: DataStorePrefs) : WarmTask {
            override val key: String get() = "store:${System.identityHashCode(store)}"
        }
        data class Apply(val store: DataStorePrefs, override val key: String) : WarmTask
    }
    private val warmTasks = Channel<WarmTask>(Channel.UNLIMITED)
    private val warmQueued = ConcurrentHashMap.newKeySet<String>()
    private var warmActorsStarted = false

    @Synchronized
    private fun ensureWarmActors() {
        if (warmActorsStarted) return
        warmActorsStarted = true
        repeat(WARM_ACTORS) {
            scope.launch {
                for (task in warmTasks) {
                    try {
                        when (task) {
                            is WarmTask.ByName -> runCatching { instance(task.app, task.name).preload() }
                            is WarmTask.ByInstance -> runCatching { task.store.preload() }
                            is WarmTask.Apply -> runCatching { task.store.drainColdApplies() }
                        }
                    } finally {
                        warmQueued.remove(task.key)
                    }
                }
            }
        }
    }

    internal fun enqueueWarm(store: DataStorePrefs) {
        val task = WarmTask.ByInstance(store)
        if (warmQueued.add(task.key)) {
            ensureWarmActors()
            if (!warmTasks.trySend(task).isSuccess) warmQueued.remove(task.key)
        }
    }

    private val applySequence = java.util.concurrent.atomic.AtomicLong(0L)

    internal fun enqueueApply(store: DataStorePrefs) {
        ensureWarmActors()
        val key = "apply:${System.identityHashCode(store)}:${applySequence.incrementAndGet()}"
        if (warmQueued.add(key)) {
            if (!warmTasks.trySend(WarmTask.Apply(store, key)).isSuccess) warmQueued.remove(key)
        }
    }

    /** Compatibility entry point: queues on the store, then schedules one drain. */
    internal fun enqueueApply(store: DataStorePrefs, values: Map<String, Any?>, clear: Boolean) {
        store.enqueueColdApply(values, clear)
    }

    /**
     * One open store per file, plus the Application that opened it.
     *
     * The owner is not bookkeeping: a process has exactly one Application, but a
     * test runner hands out a new one per test while reusing the data directory.
     * The cached store would then serve the previous test's snapshot, and
     * DataStore will not let a second owner open the file the old one still
     * holds - so a different owner means the old store is closed and reopened.
     */
    private class Open(val prefs: DataStorePrefs, val owner: Context)

    private val stores = ConcurrentHashMap<String, Open>()

    /** The store called [name], opened (and its legacy XML migrated) on first read. */
    fun file(context: Context, name: String): SharedPreferences = instance(context, name)

    internal fun instance(context: Context, name: String): DataStorePrefs {
        val app = context.applicationContext
        val target = fileFor(app, name)
        val key = target.absolutePath
        stores[key]?.let { if (it.owner === app) return it.prefs }
        return synchronized(stores) {
            val existing = stores[key]
            if (existing != null && existing.owner === app) {
                existing.prefs
            } else {
                existing?.prefs?.close()
                DataStorePrefs(name = name, parent = scope) { child ->
                    PreferenceDataStoreFactory.create(
                        migrations = listOf(SharedPreferencesMigration(app, name)),
                        scope = child,
                        produceFile = { target },
                    )
                }.also { stores[key] = Open(it, app) }
            }
        }
    }

    /** True once store [name] has decoded for this app instance. */
    internal fun isLoaded(context: Context, name: String): Boolean {
        val app = context.applicationContext
        val open = stores[fileFor(app, name).absolutePath]
        return open != null && open.owner === app && open.prefs.isLoaded()
    }

    internal fun isMainLooperThread(): Boolean =
        android.os.Looper.myLooper() != null &&
            android.os.Looper.myLooper() == android.os.Looper.getMainLooper()

    internal fun storeLoadStats(name: String): DataStorePrefs.StoreLoadStats? =
        DataStorePrefs.statsFor(name)

    internal fun loadStatsSnapshot(): Map<String, DataStorePrefs.StoreLoadStats> =
        DataStorePrefs.statsSnapshot()

    internal fun addLoadListener(context: Context, name: String, listener: () -> Unit) {
        instance(context.applicationContext, name).addLoadListener(listener)
    }

    internal suspend fun awaitLoaded(context: Context, name: String): Boolean =
        instance(context.applicationContext, name).awaitLoaded()

    internal fun preloadBlocking(context: Context, name: String): Boolean =
        instance(context.applicationContext, name).preloadBlocking()

    /**
     * Decodes [names] off the main thread so the first read of a store the UI
     * draws from does not have to.
     */
    fun warm(context: Context, vararg names: String) {
        val app = context.applicationContext
        names.forEach { name ->
            val task = WarmTask.ByName(app, name)
            if (warmQueued.add(task.key)) {
                ensureWarmActors()
                if (!warmTasks.trySend(task).isSuccess) warmQueued.remove(task.key)
            }
        }
    }

    internal fun warmActorCountForTest(): Int = WARM_ACTORS

    /** Joins identity stores on the caller's thread; the splash covers it. */
    internal fun preloadBlocking(context: Context, vararg names: String): Map<String, Boolean> {
        val app = context.applicationContext
        return names.associateWith { name ->
            runCatching { instance(app, name).preloadBlocking() }.getOrDefault(false)
        }
    }

    /** Warms every store this device has, migrated or not. */
    fun warmAll(context: Context) {
        warm(context, *names(context).toTypedArray())
    }

    /**
     * Store names present on this device, in either format. A name appears once
     * whether its data is still in `shared_prefs/<name>.xml` or already in
     * `files/datastore/<name>.preferences_pb`.
     */
    fun names(context: Context): List<String> {
        val app = context.applicationContext
        val datastore = File(app.filesDir, DIR)
            .listFiles()
            ?.mapNotNull { file ->
                file.name.takeIf { it.endsWith(SUFFIX) }?.removeSuffix(SUFFIX)
            }
            .orEmpty()
        val legacy = File(app.filesDir.parentFile, "shared_prefs")
            .listFiles()
            ?.filter { it.name.endsWith(".xml") }
            ?.map { it.name.removeSuffix(".xml") }
            .orEmpty()
        return (datastore + legacy).distinct()
    }

    /**
     * Drops store [name] and its file. Cancels the instance first: DataStore
     * refuses to hand the same file to a second owner, and a profile recreated
     * with the same id must get a new, empty store rather than the deleted
     * one's cached contents.
     */
    fun delete(context: Context, name: String): Boolean {
        val target = fileFor(context, name)
        synchronized(stores) {
            stores.remove(target.absolutePath)?.prefs?.close()
        }
        return runCatching { target.delete() }.getOrDefault(false)
    }

    private fun fileFor(context: Context, name: String): File =
        File(File(context.applicationContext.filesDir, DIR), "$name$SUFFIX")
}
