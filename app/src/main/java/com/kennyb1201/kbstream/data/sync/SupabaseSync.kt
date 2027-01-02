package com.kennyb1201.kbstream.data.sync

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.providers.builtin.OTP
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.reporting.CrashReporter
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.cache.SyncOutboxDao
import com.kennyb1201.kbstream.data.cache.SyncOutboxEntity
import com.kennyb1201.kbstream.data.cache.WatchedStatusEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.history.looksLikeMarkedWatchedRow
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.images.ImageOverrideEntity
import com.kennyb1201.kbstream.data.watched.WatchedStatusRepository
import com.kennyb1201.kbstream.data.update.PlaybackPresence
import com.kennyb1201.kbstream.data.runCatchingCancellable

/**
 * Cross-device sync over Supabase.
 *
 * What syncs (per user request):
 *  - watch history / resume positions / completion   → sync_watch_history
 *  - watched markers (overrides + cache)             → sync_watched_status
 *  - poster / backdrop overrides (long-press, Media) → sync_image_overrides
 *  - display prefs, addons, Simkl token, Trakt session, IPTV config → sync_prefs
 *    (keyed JSON blobs)
 *    (playback/decoder settings deliberately EXCLUDED — those are per-device)
 *
 * How:
 *  - Local writes enqueue into an in-memory outbox and flush immediately
 *    (also retried on reconnect/interval) — offline-safe.
 *  - A realtime subscription on all four tables applies remote changes
 *    within ~a second of the other device writing them.
 *  - Merge is last-write-wins per item using payload updatedAt (epoch ms),
 *    so newer progress always wins regardless of which device wrote it.
 */
object SupabaseSync {

    private const val TAG = "SUPABASE_SYNC"

    // ── forceFullResync outcome lines ─────────────────────────────────
    //
    // Fixed here, not at the two call sites: TV and phone draw the same run, so
    // they may not describe it in two different ways. Each line starts with one
    // of three stable words, which is what Settings colours on - "failed" in the
    // danger colour, "skipped" as plain information, "resynced" in the accent.
    // "exchanged", not "current": a run where three of four tables answered is
    // still a success, and the health rows above are what say which. Claiming
    // "current" would repeat, in a smaller place, the overstatement this line
    // exists to remove.
    const val RESYNC_DONE =
        "resynced — this profile's data was exchanged with the cloud"
    const val RESYNC_FAILED = "resync failed"
    const val RESYNC_SKIPPED = "resync skipped — not signed in to a sync account"
    const val RESYNC_ALREADY_RUNNING = "resync skipped — one is already running"
    const val RESYNC_NOTHING_ANSWERED =
        "resync failed — no table answered, so nothing was pulled or pushed"

    // Session-restore retry: a TV box is often still offline for the first
    // seconds after boot / an app-update restart. Transient refresh failures
    // are retried with exponential backoff so the saved session signs back
    // in automatically instead of leaving the user manually re-authing.
    @Volatile
    private var restoreAttempts = 0

    private const val MAX_RESTORE_ATTEMPTS = 5
    private const val RESTORE_RETRY_BASE_MS = 15_000L
    private const val RESTORE_RETRY_MAX_MS = 120_000L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // ── Public state ────────────────────────────────────────────────

    sealed interface AuthState {
        data object SignedOut : AuthState
        /** A saved session is being restored/retried; the sign-in form must stay inert. */
        data object Restoring : AuthState
        data object SigningIn : AuthState
        data class SignedIn(
            val email: String,
            val method: String = SyncAuthRules.Method.EMAIL.word,
            val hasPassword: Boolean = true,
            val hasGoogle: Boolean = false,
            val googleEmail: String? = null,
            val emptyAccountNotice: Boolean = false
        ) : AuthState
        data class Error(val message: String) : AuthState
        /** Sign-up succeeded but the account still needs email confirmation (success paint). */
        data class Confirmation(val message: String) : AuthState
    }

    /** The shared post-auth keyring gate for Google, OTP and pairing sign-ins. */
    sealed interface PostAuthGate {
        val email: String
        val method: String

        data class CreateSyncPassword(
            override val email: String,
            override val method: String,
            val emptyAccountNotice: Boolean = false
        ) : PostAuthGate

        data class Unlock(
            override val email: String,
            override val method: String
        ) : PostAuthGate
    }

    private val _authState = MutableStateFlow<AuthState>(AuthState.SignedOut)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _postAuthGate = MutableStateFlow<PostAuthGate?>(null)
    val postAuthGate: StateFlow<PostAuthGate?> = _postAuthGate.asStateFlow()

    private val _postAuthGateError = MutableStateFlow<String?>(null)
    val postAuthGateError: StateFlow<String?> = _postAuthGateError.asStateFlow()

    private val _postAuthSkipped = MutableStateFlow(false)
    val postAuthSkipped: StateFlow<Boolean> = _postAuthSkipped.asStateFlow()

    @Volatile
    private var lastAuthMethod = SyncAuthRules.Method.EMAIL

    @Volatile
    private var lastRingWord = "locked"

    @Volatile
    private var lastLinkWord = SyncAuthRules.Link.NONE

    @Volatile
    private var manualLinkActive = false

    private val otpRequestedAt = ConcurrentHashMap<String, Long>()

    private val _syncEnabled = MutableStateFlow(false)
    val syncEnabled: StateFlow<Boolean> = _syncEnabled.asStateFlow()

    private val _lastSyncAtMs = MutableStateFlow(0L)
    val lastSyncAtMs: StateFlow<Long> = _lastSyncAtMs.asStateFlow()

    // ── Sync health (Settings → Sync) ───────────────────────────────
    // Pull and push are tracked separately: "nothing arrives anymore" and
    // "nothing uploads anymore" are different failures, and the old single
    // timestamp could not tell them apart.
    private val _lastPullAtMs = MutableStateFlow(0L)
    val lastPullAtMs: StateFlow<Long> = _lastPullAtMs.asStateFlow()

    private val _lastPushAtMs = MutableStateFlow(0L)
    val lastPushAtMs: StateFlow<Long> = _lastPushAtMs.asStateFlow()

    /**
     * The pref rows the last bulk push actually enqueued, comma-joined (spec
     * 2026-11-13, F6.2).
     *
     * "Did the tracker session travel?" could not be answered from a paste: the
     * auth blobs are skipped SILENTLY by design (a profile that never connected
     * publishes nothing), so a capture showed the same thing whether the row was
     * filtered out or the push never ran. This is what the diagnostics line reads
     * to say which rows left this device. Keys only - no values.
     */
    private val _lastPushedPrefKeys = MutableStateFlow("")
    val lastPushedPrefKeys: StateFlow<String> = _lastPushedPrefKeys.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _pendingOutbox = MutableStateFlow(0)
    val pendingOutboxCount: StateFlow<Int> = _pendingOutbox.asStateFlow()

    private val _realtimeStatus = MutableStateFlow("stopped")
    val realtimeStatus: StateFlow<String> = _realtimeStatus.asStateFlow()

    private val _realtimeChannelCount = MutableStateFlow(0)
    val realtimeChannelCount: StateFlow<Int> = _realtimeChannelCount.asStateFlow()

    /**
     * Last sync failure message, surfaced in Settings → Sync. Without this,
     * pull/push failures were swallowed (log-only) and "Last sync" kept
     * updating as if everything worked — a broken sync was invisible to the
     * user (missing profiles looked like a mystery, not an error).
     */
    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError.asStateFlow()

    /** What the onboarding signed-in strip paints; never "SYNC IS ON" before the pull lands. */
    private val _signedInSyncPhase = MutableStateFlow<SyncAuthRules.SignedInStripState?>(
        null
    )
    internal val signedInSyncPhase: StateFlow<SyncAuthRules.SignedInStripState?> =
        _signedInSyncPhase.asStateFlow()

    private suspend fun runInitialPull(context: Context): Boolean {
        if (!isSignedIn()) return false
        _signedInSyncPhase.value = SyncAuthRules.SignedInStripState.SYNCING
        clearSyncError()
        val ok = try {
            pullAllNow(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordSyncError("Sync", e)
            false
        }
        _signedInSyncPhase.value = if (ok) {
            SyncAuthRules.SignedInStripState.SYNCED
        } else {
            SyncAuthRules.SignedInStripState.FAILED
        }
        return ok
    }

    /** Retry from the onboarding strip after a failed first pull. */
    fun retryInitialSync(context: Context) {
        if (!isSignedIn()) return
        scope.launch { runInitialPull(context) }
    }

    private fun recordSyncError(where: String, e: Exception) {
        // supabase-kt request exceptions embed the full URL + headers
        // (including the bearer token) in the message — showing that raw
        // dump on a TV is useless and leaks the token onto the screen. The
        // first line carries the useful part ("new row violates row-level
        // security policy for table …").
        // Redacted as well: the first line is what reaches the TV screen and
        // the retained-error list, and supabase-kt's messages can carry the
        // request URL and the bearer header on it (see [Redaction]).
        val firstLine = Redaction.text(e.message ?: e.javaClass.simpleName)
            .lineSequence().firstOrNull()?.trim().orEmpty()
            .ifBlank { e.javaClass.simpleName }
        _syncError.value = "$where failed: $firstLine"
    }

    private fun clearSyncError() {
        _syncError.value = null
    }

    // ── Client ──────────────────────────────────────────────────────

    // Built on `scope` (see init) and read from other threads — signIn,
    // signOut, the enqueue paths and the UI all touch it — so publish it
    // safely now that the write is no longer on the caller's thread.
    @Volatile
    private var client: SupabaseClient? = null

    // init() is called once from MainApplication, but the client is now built
    // asynchronously: a plain `client != null` guard would let a second call
    // start a second build before the first one assigns.
    private val initStarted = AtomicBoolean(false)

    // Whether THIS launch ran the one-time watermark reset that goes with
    // server-stamped `updated_at` (release blocker spec 2026-12-11, F1). Only
    // the diagnostics read it; the decision itself is a versioned pref, so it
    // survives the process and runs exactly once per device.
    @Volatile
    private var watermarkResetForStamps = false

    // Last-resort net under every launch {} in this object: the per-path
    // try/catch blocks only catch Exception, but an Error/Throwable escaping
    // a launch on an unhandled scope CRASHES THE PROCESS (black screen →
    // launcher on TV). That is exactly what happened on signed-in devices:
    // the restoreSession/pull path is the only startup work signed-out
    // devices never run. This handler converts any such escape into a log +
    // Sentry capture instead of a dead app. Behavior is unchanged when
    // everything works.
    private val uncaughtHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "sync task failed hard", Redaction.throwable(throwable))
        com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
            throwable, mapOf("source" to "supabase_sync_scope")
        )
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + uncaughtHandler)

    private const val TABLE_HISTORY = "sync_watch_history"
    private const val TABLE_WATCHED = "sync_watched_status"
    private const val TABLE_PREFS = "sync_prefs"

    /**
     * The account's wrapped data key (release blocker spec 2026-12-11, F1).
     *
     * A table of its own rather than a `sync_prefs` row: the wrapped key is not
     * profile-scoped, it is never merged by stamp, and it must be readable at
     * sign-in BEFORE any prefs row is applied. Its RLS policy is the same
     * owner-only shape as the other tables (docs/supabase_sync_rls.sql), and it
     * is deliberately NOT in the realtime publication: the key changes only on
     * a password change or a reset, and both paths re-read it explicitly.
     */
    private const val TABLE_KEYS = "sync_keys"

    /** The single row's `pref_key`; the table is one row per account. */
    private const val KEYRING_ROW = "keyring"

    /**
     * Poster / backdrop overrides, one row per (title, kind, surface) - the
     * cloud twin of the local `image_overrides` table. Its key column is
     * `override_key` rather than `item_key`: the realtime applier identifies a
     * table from the fields its record carries, and a second table reusing
     * `item_key` would route its changes into the watched-marker merge.
     */
    private const val TABLE_OVERRIDES = "sync_image_overrides"
    private const val KEY_OVERRIDES = "override_key"

    /**
     * The tables realtime subscribes, in join order. One channel each: a table
     * is joined only when nothing is already tracking it (see [startRealtime]),
     * so this list is a checklist rather than a batch of unconditional joins.
     */
    private val REALTIME_TABLES =
        listOf(TABLE_HISTORY, TABLE_WATCHED, TABLE_OVERRIDES, TABLE_PREFS)

    /** Shown when auth is pressed in a build compiled without Supabase keys. */
    private const val SYNC_NOT_CONFIGURED_MESSAGE =
        "Sync is not available on this device."

    /** One in-flight guard serialises every auth path with restore and with each other. */
    private val authEntryLock = Any()
    private var authEntryInFlight = false
    @Volatile
    private var restoreInFlight = false

    /** Completes when the background client build has finished (configured builds only). */
    private val clientReady = CompletableDeferred<SupabaseClient?>()

    private const val AUTH_CLIENT_READY_TIMEOUT_MS = 10_000L
    private const val AUTH_TIMEOUT_MESSAGE =
        "Sign-in took too long. Check your connection and try again."
    private const val AUTH_BUSY_MESSAGE = "Sign-in is already in progress."

    private fun beginAuthEntry(): Boolean = synchronized(authEntryLock) {
        if (authEntryInFlight || restoreInFlight) {
            false
        } else {
            authEntryInFlight = true
            true
        }
    }

    private fun endAuthEntry() {
        synchronized(authEntryLock) { authEntryInFlight = false }
    }

    private fun finishRestore() {
        synchronized(authEntryLock) { restoreInFlight = false }
    }

    fun init(context: Context) {
        if (BuildConfig.SUPABASE_URL.isBlank() || BuildConfig.SUPABASE_ANON_KEY.isBlank()) {
            Log.i(TAG, "Supabase not configured — sync disabled")
            return
        }
        if (!initStarted.compareAndSet(false, true)) return

        // Foreground liveness (see [onAppForeground]). Registered here, once,
        // because every Activity — MainActivity and each player — is the app
        // coming back, and only the Application sees all of them.
        registerForegroundCallbacks(context)
        observePlaybackForSync()

        // createSupabaseClient builds a Ktor engine, an OkHttp stack and the
        // Auth/Postgrest/Realtime plugin chain — the single heaviest piece of
        // app startup, and it used to run inline here, on the main thread,
        // ahead of the first frame. Nothing on the first-frame path reads this
        // object: authState/syncEnabled start at SignedOut/false and the only
        // consumers are the onboarding and settings screens. restoreSession()
        // already dispatched to `scope`, so dispatching the client build puts
        // ALL of sync's startup on IO. The scope carries a
        // CoroutineExceptionHandler, so a failure here is logged and reported
        // instead of crashing the process.
        scope.launch {
            try {
                hydrateOutbox()
                applyWatermarkStampUpgrade(context)
                startClient(context)
            } catch (t: Throwable) {
                clientReady.complete(null)
                throw t
            }
        }
    }

    /**
     * Clears the pull watermarks ONCE per device, for the move to server-stamped
     * `updated_at` (release blocker spec 2026-12-11, F1).
     *
     * Watermarks stored by an older build were computed against timestamps the
     * DEVICE wrote, so a row a fast clock stamped into the future - or one that
     * flushed behind a sibling's watermark - sits behind a cursor that will
     * never reach it. A full read fixes it, and every applier is idempotent and
     * timestamp-compared, so a re-read writes only what is genuinely newer.
     *
     * Runs before [startClient]: the first pull of this launch must already be
     * unfiltered. Idempotent through [SyncWatermarkReset.PREF_KEY].
     */
    private fun applyWatermarkStampUpgrade(context: Context) {
        val stored = runCatching {
            syncPrefs(context).getInt(SyncWatermarkReset.PREF_KEY, 0)
        }.getOrDefault(0)
        if (!SyncWatermarkReset.shouldReset(stored)) {
            Log.i(TAG, SyncWatermarkReset.line(reset = false))
            return
        }
        watermarkResetForStamps = true
        runCatching { clearPullWatermarks(context) }
            .onFailure { Log.w(TAG, "watermark reset failed: ${Redaction.text(it.message)}") }
        runCatching {
            syncPrefs(context).edit()
                .putInt(SyncWatermarkReset.PREF_KEY, SyncWatermarkReset.VERSION)
                .apply()
        }
        Log.i(TAG, SyncWatermarkReset.line(reset = true))
    }

    /**
     * The `sync.watermark` diagnostics line: whether this launch ran the
     * one-time reset, and who stamps `updated_at`. Never a row, an id or a
     * timestamp.
     */
    fun watermarkDiagnostic(context: Context): String {
        val reset = watermarkResetForStamps || runCatching {
            syncPrefs(context).getInt(SyncWatermarkReset.PREF_KEY, 0) >=
                SyncWatermarkReset.VERSION
        }.getOrDefault(false)
        return SyncWatermarkReset.line(reset = reset)
    }

    /**
     * Builds the client, then starts session restore and the session-status
     * collector. Runs on [scope] — never the main thread.
     */
    private fun startClient(context: Context) {
        if (client != null) return

        client = createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_ANON_KEY
        ) {
            // Pin the Ktor engine instead of letting the SDK resolve one off
            // the classpath. Realtime opens a websocket per channel, so the
            // engine MUST advertise WebSocketCapability — the old
            // ktor-client-android (HttpURLConnection) engine does not, and
            // every join died with "Engine doesn't support WebSocketCapability"
            // while the SDK retried forever. OkHttp is the websocket-capable
            // engine here and the project already ships okhttp 4.12.0.
            httpEngine = io.ktor.client.engine.okhttp.OkHttp.create { }
            install(Auth)
            install(Postgrest)
            install(Realtime)
        }
        clientReady.complete(client)

        // Installing Realtime is not starting it, and this client was never
        // connected. The SDK keeps each channel's authorization in step with
        // the session by fanning setAuth() out to every live channel on every
        // auth event - session restore, sign-in, and each background token
        // refresh - and on a client with no websocket open that call reaches
        // getWebsocket(), which throws IllegalStateException("Websocket not yet
        // initialized") on the SDK's own dispatcher. Nothing here can catch
        // that: it is not raised inside any coroutine this app owns, so it
        // kills the process (the fatal crash on the 0.6.57 build). Opening the
        // socket once, here, is the fix - before session restore below can
        // raise the first auth event, and before startRealtime() registers a
        // channel that would need it. Dispatched rather than awaited so a slow
        // or refused handshake cannot hold up session restore, and guarded so
        // a realtime failure stays a log line instead of taking sync down.
        //
        // This ordering is no longer the whole defence: 3.8.0 still died this
        // way (Sentry ANDROID-Y on 0.9.136) when the SDK closed the socket
        // underneath an auth fan-out. The library floor is what makes that
        // non-fatal now - see the supabase block in app/build.gradle.kts and
        // RealtimeConnectContractTest.
        //
        // Batch F (fifth sweep): gate the socket on a real session. A signed-in
        // cold start (or one with a saved refresh token about to restore) still
        // connects BEFORE session restore can raise the first auth event. A
        // truly signed-out cold start opens nothing - no websocket, no
        // heartbeat/reconnect churn - until the user signs in, where channel
        // subscribe connects on demand and supabase-kt 3.9.0 makes an auth
        // fan-out on an unconnected client a safe no-op.
        if (SyncRealtimeGate.connectOnStart(isSignedIn(), hasSavedRefreshToken(context))) {
            scope.launch {
                runCatching { client?.realtime?.connect() }
                    .onSuccess {
                        com.kennyb1201.kbstream.data.reporting.ProcessStartTrace
                            .noteRealtime()
                    }
                    .onFailure {
                        Log.w(TAG, "realtime connect failed: ${Redaction.text(it.message)}")
                    }
            }
        }

        restoreSession(context)

        // Keep the persisted refresh token in lockstep with the client's
        // session. supabase-kt auto-refreshes in the background and ROTATES
        // the token on every refresh — memory-only unless re-saved here.
        // A saved token one generation behind turns the next forced process
        // restart (the in-app updater!) into Supabase refresh-token
        // reuse-detection, which revokes the whole session family: instant
        // sign-out after updating. Re-persist on every Authenticated event.
        scope.launch {
            client?.auth?.sessionStatus?.collect { status ->
                if (status is SessionStatus.Authenticated) {
                    val ctx = appContextRef?.get() ?: return@collect
                    runCatchingCancellable { persistSessionFromClient(ctx) }
                        .onFailure {
                            // Redacted: a supabase-kt exception carries the
                            // request URL, and the auth URL carries nothing
                            // secret - but the sign-in/sign-up bodies it also
                            // quotes do (see [Redaction.throwable]).
                            Log.w(TAG, "session persist failed", Redaction.throwable(it))
                        }
                    // The cloud half of the one-time cross-profile poison
                    // sweep needs a session; the ProfileManager.init call
                    // usually runs before auth restores, so retry here on
                    // every Authenticated event (flag-guarded → once).
                    runCatching { runOneTimePoisonSweep(ctx) }
                        .onFailure {
                            Log.w(TAG, "poison sweep trigger failed", Redaction.throwable(it))
                        }
                }
            }
        }
    }

    private fun hasSavedRefreshToken(context: Context): Boolean = runCatching {
        syncPrefs(context).getString(KEY_REFRESH_TOKEN, null)?.isNotBlank() == true
    }.getOrDefault(false)

    /**
     * Rewraps a restore failure into the token decision. Everything except a
     * definitive invalid/revoked grant keeps the token for retry.
     */
    private fun restoreFailureIsDefinitive(error: Throwable): Boolean {
        val status = (error as? io.github.jan.supabase.exceptions.RestException)?.statusCode
        return SyncAuthRules.classifyRestoreFailure(status, error.message) ==
            SyncAuthRules.RestoreFailure.CLEAR_TOKEN
    }

    private fun restoreSession(context: Context) {
        val c = client ?: return
        val prefs = syncPrefs(context)
        val refresh = prefs.getString(KEY_REFRESH_TOKEN, null)
        if (refresh == null) {
            finishRestore()
            _authState.value = AuthState.SignedOut
            return
        }
        synchronized(authEntryLock) { restoreInFlight = true }
        _authState.value = AuthState.Restoring
        scope.launch {
            try {
                // supabase-kt keeps sessions in memory; we persist the
                // refresh token ourselves so sign-in survives app restarts.
                val savedEmail = prefs.getString(KEY_EMAIL, null)
                if (refresh != null) {
                    // Cold start: the client has NO in-memory session, so
                    // refreshCurrentSession() would fail by definition — the
                    // saved token must be fed in explicitly via
                    // refreshSession(refreshToken), which also installs it as
                    // the current session for auto-refresh from here on.
                    val result = runCatching {
                        c.auth.refreshSession(refreshToken = refresh)
                    }
                    result.onSuccess {
                        // refreshSession() ROTATES the refresh token (the
                        // saved one is now spent). Re-persist the fresh token
                        // immediately: keeping the stale one guarantees the
                        // NEXT cold start trips Supabase's refresh-token
                        // reuse detection, which revokes the whole session
                        // family — the "signed out after updating" report.
                        // Field report 2026-12-12 (TCL): the Sync screen showed
                        // "Signed in as" with nothing after it. The saved email
                        // was empty on that device, and an empty one was written
                        // back on every launch. The refreshed session knows the
                        // address, so recover it here instead of keeping a blank.
                        val liveEmail = runCatching {
                            c.auth.currentUserOrNull()?.email
                        }.getOrNull()
                        val email = savedEmail?.takeIf { it.isNotBlank() }
                            ?: liveEmail?.takeIf { it.isNotBlank() }
                            ?: ""
                        persistSession(context, email)
                        // F1: a restored session has no password in hand, so the
                        // data key comes from this device's own encrypted store.
                        // A device that never had one stays LOCKED (it reads no
                        // ciphertext and publishes no SECRET row) until the user
                        // signs in again.
                        com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.restore(
                            context,
                            currentUserId().orEmpty()
                        )
                        runCatching {
                            com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
                                .retryPersist(context)
                        }
                        _authState.value = signedInState(
                            context = context,
                            email = email,
                            method = SyncAuthRules.Method.EMAIL
                        )
                        markLastAccountId(context)
                        _syncEnabled.value = true
                        rememberDeferredDeleteAccount(context, email)
                        startRealtime()
                        startPeriodicFlush()
                        ensureBackgroundPull(context)
                        // Replay this account's signed-out deletes BEFORE the
                        // pull, so the pull cannot restore a row they delete.
                        replayDeferredDeletes(context, email)
                        _signedInSyncPhase.value = SyncAuthRules.SignedInStripState.SYNCING
                        finishRestore()
                        pullAll(context)

                        restoreAttempts = 0
                    }.onFailure { e ->
                        // Only a definitive invalid/revoked grant clears the
                        // refresh token. 429, 5xx, offline timeouts and
                        // reworded server messages keep it and retry.
                        if (restoreFailureIsDefinitive(e)) {
                            Log.w(TAG, "session restore failed: ${Redaction.text(e.message)}")
                            syncPrefs(context)
                                .edit().remove(KEY_REFRESH_TOKEN).commit()
                            finishRestore()
                            _authState.value = AuthState.SignedOut
                        } else {
                            // Offline at launch (TV boots before its network
                            // is up, or the update restart raced the Wi-Fi).
                            // The token is kept, so schedule automatic retries
                            // with backoff — no manual sign-in needed. The
                            // form stays inert behind the Restoring paint.
                            if (restoreAttempts < MAX_RESTORE_ATTEMPTS) {
                                restoreAttempts += 1
                                val backoffMs = minOf(
                                    RESTORE_RETRY_BASE_MS shl (restoreAttempts - 1),
                                    RESTORE_RETRY_MAX_MS
                                )
                                Log.w(
                                    TAG,
                                    "session restore transient failure " +
                                        "(attempt $restoreAttempts/$MAX_RESTORE_ATTEMPTS, " +
                                        "retrying in ${backoffMs / 1000}s): ${Redaction.text(e.message)}"
                                )
                                _authState.value = AuthState.Restoring
                                scope.launch {
                                    delay(backoffMs)
                                    restoreSession(context)
                                }
                            } else {
                                Log.w(
                                    TAG,
                                    "session restore gave up after $restoreAttempts " +
                                        "transient failures (token kept for next launch)"
                                )
                                restoreAttempts = 0
                                finishRestore()
                                _authState.value = AuthState.SignedOut
                            }
                        }
                    }
                } else {
                    finishRestore()
                    _authState.value = AuthState.SignedOut
                }
            } catch (e: Exception) {
                // A canceled restore is not a restore that failed: propagate
                // so the caller's cancellation is honored instead of reported
                // as a token problem.
                if (e is CancellationException) throw e
                // Any unexpected error path: keep the saved token — the
                // next launch can still restore from it.
                Log.e(TAG, "restoreSession failed (token kept)", Redaction.throwable(e))
                finishRestore()
                _authState.value = AuthState.SignedOut
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                // Errors (LinkageError etc., e.g. an R8/codec mismatch on a
                // release build) are NOT Exceptions — letting one escape this
                // launch kills the process at every cold start on signed-in
                // devices. Swallow to the crash reporter and mark signed out.
                Log.e(TAG, "restoreSession crashed (token kept)", Redaction.throwable(t))
                com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                    t, mapOf("source" to "restore_session")
                )
                finishRestore()
                _authState.value = AuthState.SignedOut
            }
        }
    }

    // ── Auth ────────────────────────────────────────────────────────

    private suspend fun signInCore(context: Context, email: String, password: String): Result<Unit> {
        return try {
            val c = awaitClient()
                ?: throw IllegalStateException(SYNC_NOT_CONFIGURED_MESSAGE)
            withTimeout(SyncAuthRules.AUTH_TIMEOUT_MS) {
                c.auth.signInWith(io.github.jan.supabase.auth.providers.builtin.Email) {
                    this.email = email.trim()
                    this.password = password
                }
            }
            persistSession(context, email.trim())
            // F1: unlock the account's data key BEFORE the pull, so the
            // ciphertext this very pull delivers can be read. A device that
            // cannot unlock still signs in; it simply publishes no SECRET
            // blob (see SyncSecretBlobs).
            val unlocked = unlockSecretKeyRing(context, password)
            if (unlocked) markPasswordKnown(context)
            _authState.value = signedInState(
                context = context,
                email = email.trim(),
                method = SyncAuthRules.Method.EMAIL
            )
            lastRingWord = if (unlocked) "unlocked" else "locked"
            markLastAccountId(context)
            _syncEnabled.value = true
            rememberDeferredDeleteAccount(context, email.trim())
            startRealtime()
            startPeriodicFlush()
            // Replay this account's signed-out deletes BEFORE the pull, so
            // the pull cannot restore a row they delete.
            replayDeferredDeletes(context, email.trim())
            // Pull FIRST and AWAIT it: a fresh device must ingest the
            // cloud state before it pushes. The strip stays "syncing" until
            // this lands, or "failed" with a retry when it does not.
            runInitialPull(context)
            pushAllNow(context)
            // SAFETY NET: the awaited pull above covers the happy path,
            // but on flaky TV networks it can silently fail (transient
            // HTTP failure in pullPrefs) and the fresh device would come
            // up empty with no retry. The catch-up pull re-runs in a few
            // seconds; it's idempotent (remote-vs-local updatedAt merge)
            // so a redundant run only costs one read query.
            ensureBackgroundPull(context)
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "signIn timed out")
            _authState.value = AuthState.Error(
            authText(context, com.kennyb1201.kbstream.R.string.auth_error_timeout, AUTH_TIMEOUT_MESSAGE)
        )
            Result.failure(IllegalStateException(AUTH_TIMEOUT_MESSAGE))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "signIn failed", Redaction.throwable(e))
            val message = authErrorCopy(context, e)
            _authState.value = AuthState.Error(message)
            Result.failure(IllegalStateException(message))
        }
    }

    private fun authText(context: Context?, res: Int, fallback: String): String =
        context?.let { runCatching { it.getString(res) }.getOrNull() } ?: fallback

    private fun authErrorCopy(context: Context, error: Throwable): String {
        val status = (error as? io.github.jan.supabase.exceptions.RestException)?.statusCode
        val kind = SyncAuthRules.classifyAuthError(status, error.message)
        val res = when (kind) {
            SyncAuthRules.AuthErrorKind.INVALID_CREDENTIALS ->
                com.kennyb1201.kbstream.R.string.auth_error_invalid_credentials
            SyncAuthRules.AuthErrorKind.EMAIL_NOT_CONFIRMED ->
                com.kennyb1201.kbstream.R.string.auth_error_email_not_confirmed
            SyncAuthRules.AuthErrorKind.RATE_LIMITED ->
                com.kennyb1201.kbstream.R.string.auth_error_rate_limited
            SyncAuthRules.AuthErrorKind.NETWORK ->
                com.kennyb1201.kbstream.R.string.auth_error_network
            SyncAuthRules.AuthErrorKind.CODE_INVALID ->
                com.kennyb1201.kbstream.R.string.auth_error_code_invalid
            SyncAuthRules.AuthErrorKind.TIMEOUT ->
                com.kennyb1201.kbstream.R.string.auth_error_timeout
            SyncAuthRules.AuthErrorKind.PASSWORD_SHORT ->
                com.kennyb1201.kbstream.R.string.auth_error_password_short
            else -> com.kennyb1201.kbstream.R.string.auth_error_generic
        }
        return authText(context, res, "Sign-in failed. Check your connection and try again.")
    }

    fun signIn(context: Context, email: String, password: String) {
        if (!beginAuthEntry()) return
        _authState.value = AuthState.SigningIn
        scope.launch {
            try {
                signInCore(context, email, password)
            } finally {
                endAuthEntry()
            }
        }
    }

    fun signUp(context: Context, email: String, password: String) {
        if (!beginAuthEntry()) return
        _authState.value = AuthState.SigningIn
        scope.launch {
            try {
                val c = awaitClient()
                if (c == null) {
                    _authState.value = AuthState.Error(SYNC_NOT_CONFIGURED_MESSAGE)
                    return@launch
                }
                withTimeout(SyncAuthRules.AUTH_TIMEOUT_MS) {
                    c.auth.signUpWith(io.github.jan.supabase.auth.providers.builtin.Email) {
                        this.email = email.trim()
                        this.password = password
                    }
                }
                // Projects with "Confirm email" enabled return success but
                // NO session — the account exists only after the user clicks
                // the email link. Session-present means auto-confirm is on
                // and we're signed in for real. A confirmation is a SUCCESS
                // paint, never a red error.
                if (c.auth.currentSessionOrNull() == null) {
                    _authState.value = AuthState.Confirmation(
                        runCatching {
                            context.getString(
                                com.kennyb1201.kbstream.R.string.auth_confirmation_sent,
                                email.trim()
                            )
                        }.getOrDefault(
                            "Account created! Check ${email.trim()} for a confirmation " +
                                "link, then sign in here."
                        )
                    )
                    return@launch
                }
                persistSession(context, email.trim())
                // F1: a fresh account gets its data key here, under the password
                // that was just entered - there is nothing wrapped yet, and
                // waiting for a second sign-in would let the first push carry
                // plaintext rows.
                val unlocked = unlockSecretKeyRing(context, password)
                if (unlocked) markPasswordKnown(context)
                _authState.value = signedInState(
                    context = context,
                    email = email.trim(),
                    method = SyncAuthRules.Method.EMAIL
                )
                lastRingWord = if (unlocked) "unlocked" else "locked"
                markLastAccountId(context)
                _syncEnabled.value = true
                rememberDeferredDeleteAccount(context, email.trim())
                startRealtime()
                startPeriodicFlush()
                _signedInSyncPhase.value = SyncAuthRules.SignedInStripState.SYNCING
                // Fresh account: push local state up as the initial seed.
                pushAll(context)
                _signedInSyncPhase.value = SyncAuthRules.SignedInStripState.SYNCED
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "signUp timed out")
                _authState.value = AuthState.Error(
            authText(context, com.kennyb1201.kbstream.R.string.auth_error_timeout, AUTH_TIMEOUT_MESSAGE)
        )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "signUp failed", Redaction.throwable(e))
                _authState.value = AuthState.Error(authErrorCopy(context, e))
            } finally {
                endAuthEntry()
            }
        }
    }

    fun signOut(context: Context) {
        val c = client ?: return
        // Capture the account id BEFORE the session store is cleared below: a
        // delete made after this sign-out must be attributed to THIS account so
        // it replays only when this account signs back in (see
        // [stageSignedOutDelete]). An upgraded install may sign out before the
        // id was ever recorded, which is why this reads the session email too.
        rememberDeferredDeleteAccount(context)
        val previousAccountId = currentUserId()
        // Drop queued writes: they belong to the account being left, and a
        // later flush (or the OutboxFlushWorker) would push them under
        // whichever account signs in next.
        //
        // This does NOT wait for a flush already in flight (SD-6): one that
        // passed its entry check has its snapshot in hand and will finish
        // uploading. Those rows are the account's own and are correctly
        // attributed, so the outcome is a few lost writes on the way out - not
        // a misattribution - and the local Room state is what a same-account
        // sign-in recovers from. Blocking sign-out on the network to chase them
        // would trade a correct, immediate sign-out for a tardy one.
        outbox.clear()
        remoteChangeQueue.clear()
        pendingPullOnExit.set(false)
        foregroundPullJob?.cancel()
        foregroundPullJob = null
        // F1: the data key belongs to the account being left. Wiping it here is
        // what makes a sign-out mean what it says - the next account on this
        // device must not be able to open the previous one's SECRET blobs.
        com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.wipe(context)
        periodicFlushJob?.cancel()
        periodicFlushJob = null
        // Reset the one-shot guards so a subsequent sign-in on the SAME
        // process actually starts the loops again (previously a sign-out →
        // sign-in cycle left the app silently without realtime/flush loops —
        // reported changes only synced when the user manually hit Sync now).
        backgroundPullStarted = false
        // Flip the state and drop the session SYNCHRONOUSLY, before the network
        // sign-out runs: the app must stop treating the account as signed-in
        // - and stop stamping writes for it - the instant the user asks, not
        // whenever the server round-trip happens to finish. Doing this inside
        // the coroutine left a window where a queued write could be stamped
        // for the account being left and pushed under the next sign-in.
        syncPrefs(context).edit().clear().apply()
        if (!previousAccountId.isNullOrBlank()) {
            syncPrefs(context).edit()
                .putString(KEY_LAST_ACCOUNT_ID, previousAccountId)
                .apply()
        }
        _postAuthGate.value = null
        _postAuthGateError.value = null
        _postAuthSkipped.value = false
        manualLinkActive = false
        lastRingWord = "locked"
        lastLinkWord = SyncAuthRules.Link.NONE
        _signedInSyncPhase.value = null
        _authState.value = AuthState.SignedOut
        _syncEnabled.value = false
        finishRestore()
        // Stop realtime here too, alongside the state flip, and NOT after the
        // network sign-out (SD-7). The channels are subscribed with the account
        // being left, so a change they deliver during that round-trip was still
        // applied to local state - on a device that has already signed out, for
        // a session that is over. Waiting for `c.auth.signOut()` left the
        // subscription live for exactly as long as the network took.
        stopRealtime()
        scope.launch {
            runCatching { c.auth.signOut() }
        }
    }

    // ── Google / email-OTP / TV-pairing sign-in (spec 2026-12-16) ────

    fun isSyncConfigured(): Boolean =
        BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_ANON_KEY.isNotBlank()

    fun isGoogleConfigured(): Boolean =
        SyncAuthRules.googleConfigured(BuildConfig.GOOGLE_WEB_CLIENT_ID) && isSyncConfigured()

    fun isTvPairingConfigured(): Boolean =
        SyncAuthRules.tvPairingConfigured(
            webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID,
            pairingFlag = BuildConfig.TV_PAIRING_ENABLED,
            supabaseConfigured = isSyncConfigured()
        )

    fun isEmailOtpConfigured(): Boolean = SyncAuthRules.emailOtpConfigured(isSyncConfigured())

    /** Diagnostics line: words only, never an email, token, code or secret. */
    fun authDiagnosticsLine(): String =
        SyncAuthRules.authLine(lastAuthMethod, lastRingWord, lastLinkWord)

    fun currentAccessToken(): String? = runCatching {
        client?.auth?.currentAccessTokenOrNull()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    fun dismissEmptyAccountNotice() {
        val current = _authState.value as? AuthState.SignedIn ?: return
        if (current.emptyAccountNotice) {
            _authState.value = current.copy(emptyAccountNotice = false)
        }
    }

    private fun signedInState(
        context: Context,
        email: String,
        method: SyncAuthRules.Method,
        emptyAccountNotice: Boolean = false
    ): AuthState.SignedIn {
        val c = client
        val user = runCatching { c?.auth?.currentUserOrNull() }.getOrNull()
        val identities = user?.identities.orEmpty()
        val providers = identities.map { it.provider }.ifEmpty {
            when (method) {
                SyncAuthRules.Method.GOOGLE -> listOf("google")
                SyncAuthRules.Method.EMAIL,
                SyncAuthRules.Method.OTP -> listOf("email")
                SyncAuthRules.Method.PAIRING -> emptyList()
            }
        }
        val googleEmail = identities
            .firstOrNull { it.provider.equals("google", ignoreCase = true) }
            ?.identityData?.get("email")
            ?.jsonPrimitive?.contentOrNull
        val accountId = user?.id ?: currentUserId()
        val passwordKnownLocally = accountId != null &&
            syncPrefs(context).getString(KEY_SYNC_PASSWORD_UID, null) == accountId
        val summary = SyncAuthRules.identitySummary(
            providers = providers,
            googleEmail = googleEmail,
            passwordKnownLocally = passwordKnownLocally
        )
        val link = SyncAuthRules.linkWord(method, summary, manualLinkActive)
        lastAuthMethod = method
        lastLinkWord = link
        return AuthState.SignedIn(
            email = email.ifBlank { user?.email.orEmpty() },
            method = method.word,
            hasPassword = summary.hasPassword,
            hasGoogle = summary.hasGoogle,
            googleEmail = summary.googleEmail,
            emptyAccountNotice = emptyAccountNotice
        )
    }

    private fun refreshSignedInState(context: Context) {
        val current = _authState.value as? AuthState.SignedIn ?: return
        val method = SyncAuthRules.Method.entries
            .firstOrNull { it.word == current.method }
            ?: SyncAuthRules.Method.EMAIL
        _authState.value = signedInState(
            context = context,
            email = current.email,
            method = method,
            emptyAccountNotice = current.emptyAccountNotice
        )
    }

    private fun markLastAccountId(context: Context) {
        val accountId = currentUserId() ?: return
        syncPrefs(context).edit().putString(KEY_LAST_ACCOUNT_ID, accountId).apply()
    }

    private fun markPasswordKnown(context: Context) {
        val accountId = currentUserId() ?: return
        syncPrefs(context).edit().putString(KEY_SYNC_PASSWORD_UID, accountId).apply()
    }

    private data class KeyRingLookup(val readOk: Boolean, val row: JsonObject?)

    private suspend fun lookupKeyRingRow(): KeyRingLookup {
        if (client == null || currentUserId() == null) return KeyRingLookup(false, null)
        return try {
            val row = pullRows(TABLE_KEYS, "pref_key")
                .firstOrNull { it.prefKey == KEYRING_ROW }
                ?.payload
            KeyRingLookup(true, row)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "key ring lookup failed: ${e.javaClass.simpleName}")
            KeyRingLookup(false, null)
        }
    }

    fun signInWithGoogleIdToken(context: Context, idToken: String, rawNonce: String) {
        if (!isGoogleConfigured()) {
            _authState.value = AuthState.Error(SyncAuthRules.PROVIDER_DISABLED_COPY)
            return
        }
        if (!beginAuthEntry()) return
        _authState.value = AuthState.SigningIn
        scope.launch {
            try {
                val c = awaitClient()
                    ?: throw IllegalStateException(SYNC_NOT_CONFIGURED_MESSAGE)
                withTimeout(SyncAuthRules.AUTH_TIMEOUT_MS) {
                    c.auth.signInWith(IDToken) {
                        this.idToken = idToken
                        provider = Google
                        nonce = rawNonce
                    }
                }
                finishExternalSignIn(context, SyncAuthRules.Method.GOOGLE)
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "google sign-in timed out")
                _authState.value = AuthState.Error(
            authText(context, com.kennyb1201.kbstream.R.string.auth_error_timeout, AUTH_TIMEOUT_MESSAGE)
        )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "google sign-in failed: ${e.javaClass.simpleName}")
                _authState.value = AuthState.Error(
                    SyncAuthRules.googleSignInErrorCopy(e.message)
                )
            } finally {
                endAuthEntry()
            }
        }
    }

    suspend fun linkGoogleWithIdToken(
        context: Context,
        idToken: String,
        rawNonce: String
    ): Result<String> {
        val c = client ?: return Result.failure(
            IllegalStateException(SYNC_NOT_CONFIGURED_MESSAGE)
        )
        if (!isGoogleConfigured()) {
            return Result.failure(IllegalStateException(SyncAuthRules.PROVIDER_DISABLED_COPY))
        }
        if (!isSignedIn()) {
            return Result.failure(IllegalStateException("Sign in first."))
        }
        return try {
            c.auth.linkIdentityWithIdToken(provider = Google, idToken = idToken) {
                nonce = rawNonce
            }
            runCatching { c.auth.retrieveUserForCurrentSession(updateSession = true) }
            manualLinkActive = true
            refreshSignedInState(context)
            Result.success("Google linked.")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "google link failed: ${e.javaClass.simpleName}")
            Result.failure(IllegalStateException(SyncAuthRules.googleSignInErrorCopy(e.message)))
        }
    }

    suspend fun unlinkGoogle(context: Context): Result<String> {
        val c = client ?: return Result.failure(
            IllegalStateException(SYNC_NOT_CONFIGURED_MESSAGE)
        )
        val current = _authState.value as? AuthState.SignedIn
            ?: return Result.failure(IllegalStateException("Sign in first."))
        if (!current.hasPassword) {
            return Result.failure(
                IllegalStateException("Set a sync password before unlinking Google.")
            )
        }
        val identity = runCatching {
            c.auth.currentUserOrNull()?.identities
                ?.firstOrNull { it.provider.equals("google", ignoreCase = true) }
        }.getOrNull() ?: return Result.failure(
            IllegalStateException("Google is not linked to this account.")
        )
        val identityId = identity.identityId ?: identity.id
        return try {
            c.auth.unlinkIdentity(identityId, updateLocalUser = true)
            runCatching { c.auth.retrieveUserForCurrentSession(updateSession = true) }
            manualLinkActive = false
            refreshSignedInState(context)
            Result.success("Google unlinked.")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "google unlink failed: ${e.javaClass.simpleName}")
            Result.failure(IllegalStateException("Could not unlink Google. Try again."))
        }
    }

    enum class OtpIntent { SIGN_IN, SIGN_UP }

    suspend fun sendEmailOtp(
        email: String,
        intent: OtpIntent = OtpIntent.SIGN_IN
    ): Result<String> {
        val ctx = appContextRef?.get()
        val key = email.trim().lowercase()
        if (key.isEmpty() || !key.contains('@')) {
            return Result.failure(
                IllegalStateException(
                    authText(
                        ctx,
                        com.kennyb1201.kbstream.R.string.sync_enter_email_first,
                        "Enter your email first."
                    )
                )
            )
        }
        val now = System.currentTimeMillis()
        val wait = SyncAuthRules.otpCooldownRemainingMs(otpRequestedAt[key], now)
        if (wait > 0L) {
            val seconds = ((wait + 999L) / 1000L).coerceAtLeast(1L)
            return Result.failure(
                IllegalStateException(
                    ctx?.let {
                        runCatching {
                            it.getString(
                                com.kennyb1201.kbstream.R.string.sync_wait_seconds,
                                seconds
                            )
                        }.getOrNull()
                    } ?: "Please wait ${seconds}s before asking for another code."
                )
            )
        }
        if (!beginAuthEntry()) {
            return Result.failure(IllegalStateException(AUTH_BUSY_MESSAGE))
        }
        return try {
            val c = awaitClient() ?: return Result.failure(
                IllegalStateException(SYNC_NOT_CONFIGURED_MESSAGE)
            )
            withTimeout(SyncAuthRules.AUTH_TIMEOUT_MS) {
                c.auth.signInWith(OTP) {
                    this.email = key
                    createUser = intent == OtpIntent.SIGN_UP
                }
            }
            // Only a successful send spends the cooldown.
            otpRequestedAt[key] = now
            Result.success(
                authText(
                    ctx,
                    com.kennyb1201.kbstream.R.string.sync_otp_sent,
                    "If that email can sign in, a 6-digit code is on its way."
                )
            )
        } catch (e: TimeoutCancellationException) {
            Result.failure(
                IllegalStateException(
                    authText(
                        ctx,
                        com.kennyb1201.kbstream.R.string.auth_error_timeout,
                        AUTH_TIMEOUT_MESSAGE
                    )
                )
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "otp request failed: ${e.javaClass.simpleName}")
            val text = e.message?.lowercase().orEmpty()
            val res = if (text.contains("rate") || text.contains("too many")) {
                com.kennyb1201.kbstream.R.string.sync_otp_rate_limited
            } else {
                com.kennyb1201.kbstream.R.string.sync_otp_send_failed
            }
            val fallback = if (res == com.kennyb1201.kbstream.R.string.sync_otp_rate_limited) {
                "Please wait a minute before asking for another code."
            } else {
                "Couldn't send a code. Check your connection and try again."
            }
            Result.failure(IllegalStateException(authText(ctx, res, fallback)))
        } finally {
            endAuthEntry()
        }
    }

    fun verifyEmailOtp(context: Context, email: String, code: String) {
        val normalised = SyncAuthRules.normalizeOtpCode(code)
        if (normalised == null) {
            _authState.value = AuthState.Error(
                authText(
                    context,
                    com.kennyb1201.kbstream.R.string.sync_enter_6_digit_code,
                    "Enter the 6-digit code from your email."
                )
            )
            return
        }
        if (!isEmailOtpConfigured()) {
            _authState.value = AuthState.Error(SYNC_NOT_CONFIGURED_MESSAGE)
            return
        }
        if (!beginAuthEntry()) return
        _authState.value = AuthState.SigningIn
        scope.launch {
            try {
                val c = awaitClient()
                    ?: throw IllegalStateException(SYNC_NOT_CONFIGURED_MESSAGE)
                withTimeout(SyncAuthRules.AUTH_TIMEOUT_MS) {
                    c.auth.verifyEmailOtp(
                        type = OtpType.Email.EMAIL,
                        email = email.trim().lowercase(),
                        token = normalised
                    )
                }
                finishExternalSignIn(context, SyncAuthRules.Method.OTP)
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "otp verify timed out")
                _authState.value = AuthState.Error(
            authText(context, com.kennyb1201.kbstream.R.string.auth_error_timeout, AUTH_TIMEOUT_MESSAGE)
        )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "otp verify failed: ${e.javaClass.simpleName}")
                val kind = SyncAuthRules.classifyAuthError(
                    (e as? io.github.jan.supabase.exceptions.RestException)?.statusCode,
                    e.message
                )
                _authState.value = AuthState.Error(
                    if (kind == SyncAuthRules.AuthErrorKind.CODE_INVALID) {
                        authText(
                            context,
                            com.kennyb1201.kbstream.R.string.auth_error_code_invalid,
                            "That code didn't work. Check it, or ask for a new one."
                        )
                    } else {
                        authErrorCopy(context, e)
                    }
                )
            } finally {
                endAuthEntry()
            }
        }
    }

    fun completeTvPairingSignIn(context: Context, tokenHash: String) {
        if (tokenHash.isBlank()) {
            _authState.value = AuthState.Error(
                authText(
                    context,
                    com.kennyb1201.kbstream.R.string.sync_tv_pair_incomplete,
                    "This TV sign-in didn't complete. Ask for a new code."
                )
            )
            return
        }
        if (!beginAuthEntry()) return
        _authState.value = AuthState.SigningIn
        scope.launch {
            try {
                val c = awaitClient()
                    ?: throw IllegalStateException(SYNC_NOT_CONFIGURED_MESSAGE)
                withTimeout(SyncAuthRules.AUTH_TIMEOUT_MS) {
                    c.auth.verifyEmailOtp(
                        type = OtpType.Email.MAGIC_LINK,
                        tokenHash = tokenHash
                    )
                }
                finishExternalSignIn(context, SyncAuthRules.Method.PAIRING)
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "pairing sign-in timed out")
                _authState.value = AuthState.Error(
            authText(context, com.kennyb1201.kbstream.R.string.auth_error_timeout, AUTH_TIMEOUT_MESSAGE)
        )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "pairing sign-in failed: ${e.javaClass.simpleName}")
                _authState.value = AuthState.Error(
                    authText(
                        context,
                        com.kennyb1201.kbstream.R.string.sync_tv_pair_incomplete_qr,
                        "This TV sign-in didn't complete. Ask for a new QR code on the TV."
                    )
                )
            } finally {
                endAuthEntry()
            }
        }
    }

    private suspend fun finishExternalSignIn(context: Context, method: SyncAuthRules.Method) {
        val c = client ?: return
        val user = runCatching { c.auth.currentUserOrNull() }.getOrNull()
        val email = user?.email?.takeIf { it.isNotBlank() }
            ?: syncPrefs(context).getString(KEY_EMAIL, null).orEmpty()
        persistSession(context, email)
        val account = currentUserId()
        val ringUnlocked = account != null &&
            com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.isUnlockedFor(account)
        val lookup = if (ringUnlocked) KeyRingLookup(true, null) else lookupKeyRingRow()
        val decision = SyncAuthRules.gateDecision(
            hasKeyRow = if (lookup.readOk) lookup.row != null else null,
            ringUnlocked = ringUnlocked
        )
        val createdAtMs = runCatching { user?.createdAt?.toEpochMilliseconds() }.getOrNull()
        val previous = syncPrefs(context).getString(KEY_LAST_ACCOUNT_ID, null)
        val hasKeyRow = lookup.readOk && lookup.row != null
        val notice = SyncAuthRules.shouldNoticeEmptyAccount(
            method = method,
            createdAtMs = createdAtMs,
            nowMs = System.currentTimeMillis(),
            previousAccountId = previous,
            currentAccountId = account,
            hasKeyRow = hasKeyRow
        )
        _authState.value = signedInState(context, email, method, emptyAccountNotice = notice)
        lastRingWord = if (ringUnlocked) "unlocked" else "locked"
        markLastAccountId(context)
        _syncEnabled.value = true
        rememberDeferredDeleteAccount(context, email)
        startRealtime()
        startPeriodicFlush()
        replayDeferredDeletes(context, email)
        _postAuthGateError.value = null
        _postAuthSkipped.value = false
        _postAuthGate.value = when (decision) {
            SyncAuthRules.GateDecision.DONE,
            SyncAuthRules.GateDecision.KEEP_LOCKED -> null
            SyncAuthRules.GateDecision.PROMPT_UNLOCK ->
                PostAuthGate.Unlock(email, method.word)
            SyncAuthRules.GateDecision.PROMPT_CREATE ->
                PostAuthGate.CreateSyncPassword(email, method.word, notice)
        }
        _signedInSyncPhase.value = SyncAuthRules.SignedInStripState.SYNCING
        val landed = pullAllNow(context)
        _signedInSyncPhase.value = if (landed) {
            SyncAuthRules.SignedInStripState.SYNCED
        } else {
            SyncAuthRules.SignedInStripState.FAILED
        }
        pushAllNow(context)
        ensureBackgroundPull(context)
    }

    /**
     * Creates the sync password after Google/OTP/pairing sign-in. The Supabase
     * account password is updated FIRST; the `sync_keys` row is written only
     * after that succeeds, so a failure leaves no half-created key row and the
     * gate can be retried.
     */
    suspend fun resolvePostAuthGateCreate(context: Context, password: String): Result<Unit> {
        if (password.length < 6) {
            return failGate("Use a sync password of 6+ characters.")
        }
        val c = client ?: return failGate(SYNC_NOT_CONFIGURED_MESSAGE)
        val account = currentUserId() ?: return failGate("Sign in first.")
        _postAuthGateError.value = null
        val lookup = lookupKeyRingRow()
        if (!lookup.readOk) {
            return failGate("Couldn't check your sync key. Check your connection and try again.")
        }
        if (lookup.row != null) {
            val opened = unlockSecretKeyRing(context, password)
            if (!opened) {
                return failGate(
                    "That sync password did not open your keys. Nothing was changed in your account."
                )
            }
            finishGate(context, "unlocked")
            return Result.success(Unit)
        }
        val pendingPasswordSet =
            syncPrefs(context).getString(KEY_SYNC_PASSWORD_PENDING_UID, null) == account
        if (!pendingPasswordSet) {
            val newPassword = password
            val updated = try {
                c.auth.updateUser { this.password = newPassword }
                true
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "sync password update failed: ${e.javaClass.simpleName}")
                false
            }
            if (!updated) {
                return failGate("Could not set the sync password. Nothing was changed; try again.")
            }
            // Remember that the account password is already set, so a retry
            // after a failed keyring POST does not try to set it a second time.
            syncPrefs(context).edit()
                .putString(KEY_SYNC_PASSWORD_PENDING_UID, account)
                .apply()
        }
        val created = createFirstSecretKeyRing(context, password)
        if (!created) {
            return failGate("Could not create your sync key. Nothing was synced; try again.")
        }
        syncPrefs(context).edit().remove(KEY_SYNC_PASSWORD_PENDING_UID).apply()
        finishGate(context, "created")
        return Result.success(Unit)
    }

    suspend fun resolvePostAuthGateUnlock(context: Context, password: String): Result<Unit> {
        if (password.isBlank()) return failGate("Enter your sync password.")
        if (client == null) return failGate(SYNC_NOT_CONFIGURED_MESSAGE)
        _postAuthGateError.value = null
        val opened = unlockSecretKeyRing(context, password)
        if (!opened) {
            return failGate(
                "That password did not open your sync keys. Nothing was changed on " +
                    "this device or in your account."
            )
        }
        finishGate(context, "unlocked")
        return Result.success(Unit)
    }

    private suspend fun finishGate(context: Context, ringWord: String) {
        syncPrefs(context).edit().remove(KEY_SYNC_PASSWORD_PENDING_UID).apply()
        markPasswordKnown(context)
        lastRingWord = ringWord
        _postAuthGateError.value = null
        _postAuthSkipped.value = false
        _postAuthGate.value = null
        refreshSignedInState(context)
        runCatching {
            pullAllNow(context)
            pushAllNow(context)
        }.onFailure { e ->
            if (e is CancellationException) throw e
            Log.w(TAG, "post-gate sync failed: ${Redaction.text(e.message)}")
        }
    }

    private fun failGate(message: String): Result<Unit> {
        _postAuthGateError.value = message
        return Result.failure(IllegalStateException(message))
    }

    fun skipPostAuthGate() {
        if (_postAuthGate.value == null) return
        lastRingWord = "locked"
        _postAuthGate.value = null
        _postAuthGateError.value = null
        _postAuthSkipped.value = true
    }

    // ── Account deletion (release blocker spec 2026-12-11, F6) ───────

    /** What [deleteAccount] did, in words a settings row can show as-is. */
    sealed interface DeleteAccountResult {
        /** The account and every synced row are gone; this device is signed out. */
        data object Deleted : DeleteAccountResult

        /** Nothing was deleted. [message] is safe to show to the user. */
        data class Failed(val message: String) : DeleteAccountResult
    }

    /**
     * Deletes the signed-in account, everything synced to it, and everything
     * this device holds for it.
     *
     * Play requires a deletion path inside the app where account creation is
     * offered, and it must be a deliberate, verified action: the password is
     * re-entered here and checked by Supabase Auth before a single row is
     * touched. The deletion itself runs in the database
     * (`public.kbstream_delete_account`, docs/supabase_account_delete.sql), on
     * the caller's OWN token, so this device never needs a service-role key and
     * cannot delete another account even if it asked to.
     *
     * Local state is cleared only AFTER the server confirms: a failure leaves a
     * working signed-in device that can try again, never a signed-out one whose
     * cloud account still exists. [alsoClearLocalWatchData] clears this device's
     * watch history and markers too - a separate choice, because deleting the
     * account does not have to throw away what is already on this TV.
     */
    suspend fun deleteAccount(
        context: Context,
        password: String,
        alsoClearLocalWatchData: Boolean = false
    ): DeleteAccountResult {
        val c = client ?: return DeleteAccountResult.Failed(SYNC_NOT_CONFIGURED_MESSAGE)
        val email = (_authState.value as? AuthState.SignedIn)?.email
            ?: syncPrefs(context).getString(KEY_EMAIL, null)
            ?: return DeleteAccountResult.Failed(
                "This device is not signed in. Sign in, then try again."
            )
        // Re-authenticate. A session restored at launch has no password behind
        // it, so this is also what proves the person at the remote is the
        // account holder rather than someone who found an unlocked TV.
        val accepted = withContext(Dispatchers.IO) {
            runCatching {
                c.auth.signInWith(io.github.jan.supabase.auth.providers.builtin.Email) {
                    this.email = email
                    this.password = password
                }
            }.isSuccess
        }
        if (!accepted) {
            return DeleteAccountResult.Failed("Password not accepted. Nothing was deleted.")
        }
        val failure = withContext(Dispatchers.IO) {
            runCatching { c.postgrest.rpc("kbstream_delete_account") }.exceptionOrNull()
        }
        if (failure != null) {
            if (failure is CancellationException) throw failure
            // 401/403 means this token no longer owns an account - an earlier
            // run finished, or the app deleted it on another device. That is
            // the finished state, not a failure to retry.
            val status = (failure as? io.github.jan.supabase.exceptions.RestException)
                ?.statusCode
            if (status != 401 && status != 403) {
                Log.w(TAG, "account deletion failed: ${Redaction.text(failure.message)}")
                recordSyncError(
                    "Account deletion",
                    failure as? Exception ?: RuntimeException(failure.javaClass.simpleName)
                )
                return DeleteAccountResult.Failed(
                    "Deletion did not finish. Nothing on this device changed - try again."
                )
            }
        }
        // The account is gone. Nothing queued for it may outlive it: the outbox
        // belongs to that account, and a staged delete would replay into a NEW
        // account on the same email. Both go before the local wipe below.
        runCatchingCancellable { outbox.clear() }
        runCatching { SyncDeferredDeletes.forgetAccount(context) }
        // The data key sealed this account's SECRET blobs; it protects nothing
        // now, and leaving it on the device would keep a deleted account
        // readable. signOut() wipes it as part of the local state change.
        signOut(context)
        if (alsoClearLocalWatchData) {
            runCatchingCancellable {
                com.kennyb1201.kbstream.data.watched.WatchedStatusRepository(context)
                    .clearLocalWatchState(clearSimklAuth = false)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                Log.w(TAG, "local watch data clear failed: ${Redaction.text(e.message)}")
            }
        }
        Log.i(TAG, "account deleted; signed out on this device")
        return DeleteAccountResult.Deleted
    }

    private suspend fun persistSession(context: Context, email: String) {
        val c = client ?: return
        val refresh = c.auth.currentSessionOrNull()?.refreshToken
        syncPrefs(context)
            .edit()
            .putString(KEY_REFRESH_TOKEN, refresh)
            .putString(KEY_EMAIL, email)
            .commit()
    }

    /**
     * Re-saves the client's CURRENT refresh token (and the already-known
     * email) to prefs. Used by the session-status collector and the updater.
     */
    private suspend fun persistSessionFromClient(context: Context) {
        val c = client ?: return
        val refresh = c.auth.currentSessionOrNull()?.refreshToken ?: return
        if (refresh.isBlank()) return
        val prefs = syncPrefs(context)
        prefs.edit()
            .putString(KEY_REFRESH_TOKEN, refresh)
            .putString(KEY_EMAIL, prefs.getString(KEY_EMAIL, null).orEmpty())
            .commit()
    }

    /**
     * Synchronous one-shot save of the client's current refresh token.
     * Called right before the in-app updater commits an APK install: the
     * install kills this process, and a background auto-refresh since the
     * last persist would leave the saved token SPENT — the post-update cold
     * start would then trip Supabase's reuse detection and sign the user
     * out. Blocking briefly here is fine: we are on the updater's IO
     * coroutine and about to die anyway.
     */
    fun persistSessionBeforeProcessExit() {
        val context = appContextRef?.get() ?: return
        // Plain runCatching on purpose, not runCatchingCancellable: this runs
        // during an APK install, on a path where the process is about to be
        // replaced and nothing may throw. The block does not suspend (it
        // bridges with runBlocking), so there is no cancellation to swallow -
        // which is also why the migration scanner skips blocks that reach their
        // suspend calls through runBlocking.
        runCatching {
            kotlinx.coroutines.runBlocking { persistSessionFromClient(context) }
        }
    }

    // ── Outbox (offline-safe local-write flush) ─────────────────────

    // [OutboxItem] / [OutboxQueue] hold the coalescing contract (and are
    // unit tested). Every mutation reports the pending count to the Settings
    // sync-health panel.
    /**
     * Durable mirror behind [outbox]: every mutation is written to the
     * `sync_outbox` table so a write that never reached the cloud survives
     * process death. Off the main thread (its own scope), and a persistence
     * failure only costs durability, never the write itself.
     */
    /**
     * One thread for the mirror's write-behind ops.
     *
     * They used to be independent `scope.launch`es on Dispatchers.IO, i.e. no
     * order at all: a `delete` for a row that had just flushed could land before
     * the `save` that queued it (the flushed row resurrects and re-uploads after
     * a restart - idempotent, but a phantom), and a `save` could be overtaken by
     * a later `clear` (a queued write dropped without ever being attempted).
     * A single-parallelism dispatcher gives those three the order they were
     * written in, which is the only order that matches the queue they mirror.
     */
    private val outboxStoreScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val outboxStore = object : OutboxStore {
        override fun save(item: OutboxItem) {
            outboxStoreScope.launch {
                runCatchingCancellable { outboxDao()?.upsert(item.toEntity()) }
                    .onFailure { Log.w(TAG, "outbox persist failed: ${Redaction.text(it.message)}") }
            }
        }

        override fun delete(ids: Collection<String>) {
            if (ids.isEmpty()) return
            val list = ids.toList()
            outboxStoreScope.launch {
                runCatchingCancellable { outboxDao()?.deleteByIds(list) }
                    .onFailure { Log.w(TAG, "outbox delete failed: ${Redaction.text(it.message)}") }
            }
        }

        override fun clear() {
            outboxStoreScope.launch {
                runCatchingCancellable { outboxDao()?.deleteAll() }
                    .onFailure { Log.w(TAG, "outbox clear failed: ${Redaction.text(it.message)}") }
            }
        }

        /**
         * The delete form of [save]/[delete] - see [OutboxStore.replaceNow] for
         * why a tombstone cannot ride the fire-and-forget pair above.
         *
         * Blocking on purpose, and for a stronger reason than the sign-in
         * bridge ([persistSessionFromClient]) has: the caller has already
         * deleted the local row, so the tombstone is the ONLY half that can
         * repair the pair, and an ordinary launch is one process death away
         * from losing it. Room's suspend DAO runs on its own executor, so this
         * waits on a background write rather than performing one - no disk I/O
         * on the caller's thread - and it is one small write per user delete.
         */
        override fun replaceNow(
            removedIds: Collection<String>,
            items: List<OutboxItem>
        ): Boolean = runCatchingCancellable {
            kotlinx.coroutines.runBlocking {
                val dao = outboxDao()
                if (dao != null) {
                    // The drop goes first: the items below carry those same ids,
                    // and the other order would leave neither.
                    if (removedIds.isNotEmpty()) dao.deleteByIds(removedIds.toList())
                    if (items.isNotEmpty()) dao.upsertAll(items.map { it.toEntity() })
                }
            }
        }.onFailure {
            Log.w(TAG, "outbox delete persist failed: ${Redaction.text(it.message)}")
        }.isSuccess
    }

    private val outbox = OutboxQueue(
        onChange = { pending -> _pendingOutbox.value = pending },
        store = outboxStore
    )

    // ── Outbox retry state (spec 2026-12-08, F1) ──────────────────────────
    //
    // One state per row that has failed at least once, keyed by
    // [OutboxQueue.id]. The 18:36 paste ("flush: 200 attempted, 0 uploaded (no
    // progress)") is what this replaces: a row that can never upload is paced,
    // then named, then left alone - not offered to the network every minute
    // forever. Durable in the sync layer's own prefs, so a force-stop neither
    // loses the verdict nor resets the count.

    private val outboxRetry = ConcurrentHashMap<String, OutboxRetryPolicy.RowState>()

    /** Ids already reported as parked, so one row is named once, not per wake. */
    private val outboxParkedLogged = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var outboxRetryLoaded = false

    private fun loadOutboxRetry(context: Context) {
        if (outboxRetryLoaded) return
        outboxRetryLoaded = true
        runCatching {
            val raw = syncPrefs(context).getString(OutboxRetryPolicy.PREFS_RETRY_STATES, null)
            val stored = OutboxRetryPolicy.decode(raw)
            // A row parked by an OLDER build gets one fresh try on this one (see
            // `requeuedOnNewBuild`): the 2026-12-13 paste's `rejected:cx8` was a
            // minified class name, so that row was parked on a reason nobody
            // could read, and it would otherwise sit on this device forever.
            var requeued = 0
            stored.forEach { (rowId, state) ->
                val lifted = OutboxRetryPolicy.requeuedOnNewBuild(state, BuildConfig.VERSION_CODE)
                if (lifted !== state) requeued += 1
                outboxRetry[rowId] = lifted
            }
            if (requeued > 0) {
                Log.i(
                    TAG,
                    "outbox: $requeued row(s) parked by another build requeued for a fresh attempt"
                )
                persistOutboxRetry(context)
            }
        }
    }

    private fun persistOutboxRetry(context: Context) {
        runCatching {
            syncPrefs(context).edit()
                .putString(
                    OutboxRetryPolicy.PREFS_RETRY_STATES,
                    OutboxRetryPolicy.encode(outboxRetry)
                )
                .apply()
        }
    }

    /**
     * The rows a flush may attempt at [nowMs]: not parked, and past their
     * backoff. This is the only set `flushOutbox` sends, and the same set the
     * wait line counts as uploadable - one definition, not two.
     */
    private fun dueOutboxRows(nowMs: Long): List<OutboxItem> {
        appContextRef?.get()?.let { loadOutboxRetry(it) }
        return outbox.snapshot().filter { row ->
            OutboxRetryPolicy.isDue(outboxRetry[outbox.id(row)], nowMs)
        }
    }

    /** Rows the policy has stopped retrying, with their reason codes. */
    internal fun parkedOutboxRows(limit: Int = 5): List<SyncPushDiagnostics.ParkedRow> {
        appContextRef?.get()?.let { loadOutboxRetry(it) }
        return outbox.snapshot().mapNotNull { row ->
            val state = outboxRetry[outbox.id(row)]
            if (state?.quarantined != true) null
            else SyncPushDiagnostics.ParkedRow(row.table, row.key, state.reason, state.attempts)
        }.take(limit)
    }

    /**
     * The single pending definition for the paste (F1): every row still held,
     * split into the ones that can be sent now and the ones parked.
     */
    fun pendingOutboxLine(): String = SyncPushDiagnostics.pendingLine(
        pending = outbox.size,
        uploadable = dueOutboxRows(System.currentTimeMillis()).size,
        parked = parkedOutboxRows(Int.MAX_VALUE).size
    )

    private fun outboxDao(): SyncOutboxDao? =
        appContextRef?.get()?.let { ctx ->
            runCatching { WatchHistoryDatabase.getInstance(ctx).syncOutboxDao() }
                .getOrNull()
        }

    // Uses the companion id (not outbox.id) on purpose: `outbox` initializes
    // with `outboxStore`, and referencing `outbox` here would be a cycle the
    // compiler cannot infer through.
    private fun OutboxItem.toEntity() = SyncOutboxEntity(
        id = OutboxQueue.id(table, keyColumn, key),
        tableName = table,
        keyColumn = keyColumn,
        itemKey = key,
        payloadJson = payload.toString(),
        enqueuedAtMs = enqueuedAtMs
    )

    /**
     * Rebuilds the in-memory outbox from the durable table on startup, so
     * writes stranded by a previous process death are flushed by the normal
     * periodic loop while the app is open, or by
     * [com.kennyb1201.kbstream.work.OutboxFlushWorker] while it is closed.
     * [OutboxQueue.seed] never re-persists, so this is not a write loop.
     */
    private suspend fun hydrateOutbox() {
        appContextRef?.get()?.let { loadOutboxRetry(it) }
        val items = runCatchingCancellable {
            val dao = outboxDao()
            if (dao == null) {
                emptyList()
            } else {
                val outboxItems = ArrayList<OutboxItem>()
                var offset = 0
                while (true) {
                    val page = dao.getAllPaged(
                        com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                        offset
                    )
                    page.forEach { row ->
                        runCatching {
                            outboxItems.add(
                                OutboxItem(
                                    table = row.tableName,
                                    keyColumn = row.keyColumn,
                                    key = row.itemKey,
                                    payload = Json.parseToJsonElement(row.payloadJson).jsonObject,
                                    enqueuedAtMs = row.enqueuedAtMs
                                )
                            )
                        }
                    }
                    if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
                    offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
                }
                outboxItems
            }
        }.getOrNull().orEmpty()
        if (items.isEmpty()) return
        outbox.seed(items)
        Log.i(TAG, "outbox hydrated: ${items.size} pending write(s)")
    }

    /**
     * Profile scoping: item keys are prefixed with the profile id captured
     * at enqueue time so profiles never see each other's rows (the
     * account-level RLS keeps other accounts out; this keeps sibling
     * profiles separated). "p:<profileId>:<originalKey>".
     *
     * The pid is passed EXPLICITLY by the bulk push paths (pushHistory/
     * pushWatched stream hundreds of rows through enqueue*): re-resolving
     * the active profile per row meant a mid-push profile switch stamped
     * the OLD profile's rows with the NEW profile's scope — those rows then
     * synced back down onto the new profile as phantom watched markers
     * (with clean Simkl/MDBList dashboards, because the data never came
     * from the trackers — it was our own sync table echoing it back).
     *
     * Resolution also falls back to the profile persisted in the profiles
     * store when the in-memory active profile is not bound yet: this runs
     * from Application.onCreate (session restore, seed push) before
     * MainActivity activates a profile, and a null here used to publish the
     * legacy un-namespaced rows — which every profile then pulled and wrote
     * into its own stores.
     */
    private fun currentProfileId(): String? =
        appContextRef?.get()
            ?.let { com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(it) }
            ?: com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile.value?.id

    // Pure key rules live in [SyncKeys] so they are unit tested directly.
    private fun scopedKey(originalKey: String, pid: String? = currentProfileId()): String =
        SyncKeys.scoped(originalKey, pid)

    private fun unscopedKey(storedKey: String): String = SyncKeys.unscoped(storedKey)

    private fun storedKeyMatchesProfile(storedKey: String, pid: String?): Boolean =
        SyncKeys.matchesProfile(storedKey, pid)

    private fun storedKeyMatchesActiveProfile(storedKey: String): Boolean =
        storedKeyMatchesProfile(storedKey, currentProfileId())

    /**
     * Attributes the account's watched titles to the profiles that watched
     * them, from the cloud rows themselves.
     *
     * This is the only place that sees EVERY profile's history at once: a
     * synced row's key is scoped to the profile that wrote it, while the pull
     * below only applies the active profile's rows. The tracker feeds (Simkl,
     * MDBList) are account-wide, so a show watched under a sibling profile came
     * back as a Continue Watching card on this one, with no local history to
     * explain it - "there's a kids show in my continue watching on profile 1
     * that's supposed to be in profile 3". Recording the owners here means the
     * attribution is already complete after the first sync, instead of only
     * once each profile has been opened since the map existed (see
     * TitleProfileOwnership).
     *
     * Legacy unscoped rows name no profile and are skipped: they predate the
     * profile system, and guessing one would be worse than leaving the title
     * unattributed.
     *
     * MULTI-OWNER + RECENCY (spec C10, D4): every row ADDS its profile to the
     * title's owner set, keyed by that row's own `updatedAt`, so two profiles
     * watching one show keep it on both rails. Pull order decides nothing any
     * more - it used to decide EVERYTHING, because the single-owner map took
     * the last row in the batch, and the batch arrives key-ascending (so the
     * lexicographically-greatest profile id won, not the newest activity).
     *
     * A TOMBSTONE row is a removal event, not a skip: a profile that deleted its
     * history for the title no longer owns it (spec §5.3).
     */
    private fun recordHistoryTitleOwners(rows: List<SyncRowDto>) {
        if (rows.isEmpty()) return

        val context = appContextRef?.get() ?: return
        val owners = LinkedHashMap<String, Map<String, Long>>()

        for (row in rows) {
            val storedId = row.itemId ?: continue
            val profileId = SyncKeys.scopeOf(storedId) ?: continue
            val remote = row.payload

            val key = com.kennyb1201.kbstream.data.history.titleProfileKey(
                type = remote.str("type"),
                title = remote.str("name")
            ) ?: continue

            if (HistoryTombstoneRules.isTombstone(remote)) {
                com.kennyb1201.kbstream.data.history.TitleProfileOwnership
                    .removeOwner(context, key, profileId)
                continue
            }

            val atMs = remote.lng("updatedAt") ?: 0L
            val existing = owners[key]
            val stored = existing?.get(profileId)
            if (existing == null || stored == null || atMs > stored) {
                owners[key] = (existing ?: LinkedHashMap()) + (profileId to atMs)
            }
        }

        com.kennyb1201.kbstream.data.history.TitleProfileOwnership
            .recordAll(context, owners)
    }

    /** Account-wide keys (the profiles list itself) bypass the profile filter. */
    private fun storedKeyApplies(storedKey: String): Boolean {
        if (storedKey == PrefsPayloadBuilder.KEY_PROFILES) return true
        return storedKeyMatchesActiveProfile(storedKey)
    }

    // ── One-time cross-profile poison sweep ─────────────────────────
    //
    // The sweep itself — local cache wipe plus cloud-row cleanup for the
    // phantom markers a mid-flight profile switch used to leak — lives in
    // [PoisonSweep]. Only these two entry points stay here, so every existing
    // caller keeps working unchanged.

    /**
     * Fire-and-forget entry point; safe to call from anywhere (startup,
     * auth events). Concurrent callers are serialized inside [PoisonSweep]
     * and its flags make each part idempotent.
     */
    fun runOneTimePoisonSweep(context: Context) {
        PoisonSweep.run(
            context = context,
            scope = scope,
            client = { client },
            isSignedIn = { isSignedIn() },
            pullNow = { pullAllNow(it) }
        )
    }

    /**
     * One-line cleanup status for the Settings → Sync panel, so the user can
     * tell whether the cross-profile cleanup has run on this device.
     */
    fun poisonSweepStatus(context: Context): String = PoisonSweep.status(context)

    /**
     * CLEAR EYE BADGES — the deterministic reset of the ACTIVE profile's
     * in-progress state (resume rows + eye markers, local and cloud). The
     * automatic sweep can only delete rows it can PROVE are copies, which
     * leaves the phantom whose twin was already cleaned on another device; this
     * does not attribute anything, so it cannot miss. Fire-and-forget.
     */
    fun clearInProgressForActiveProfile(context: Context, onDone: (String) -> Unit = {}) {
        PoisonSweep.clearInProgressForActiveProfile(
            context = context,
            scope = scope,
            client = { client },
            isSignedIn = { isSignedIn() },
            pullNow = { pullAllNow(it) },
            onDone = onDone
        )
    }

    fun enqueueHistory(entity: WatchHistoryEntity, profileId: String? = currentProfileId()) {
        if (!isSignedIn()) return
        val payload = HistoryRowRules.payload(entity)
        val row = OutboxItem(TABLE_HISTORY, "item_id", scopedKey(entity.id, profileId), payload)
        outbox.put(row)
        // Completion is the one history write that bypasses the playback hold:
        // the sibling device's next-episode card has to appear promptly.
        if (entity.isCompleted || entity.completedAt != null) urgentFlushRequested = true
        scheduleFlush()
    }

    /**
     * Records a watch-history delete for [ids] as a TOMBSTONE that has to
     * STICK everywhere.
     *
     * A local row deletion used to be invisible to the sync layer, and the
     * merge ruled the other way: a DELETED local row has no timestamp at all, so
     * any surviving cloud copy won [remoteWins] and came straight back on the
     * next pull or realtime event — and realtime dropped the DELETE event
     * entirely, while a sibling device that still held the row re-uploaded it on
     * its next full push. That is how a resume row a "mark as watched" had just
     * cleared returned with its progress bar, and with it the Continue Watching
     * card, while the completed marker stayed behind (the marker is a different
     * row, so the checkmark and the bar showed at once).
     *
     * The delete is therefore a WRITE now: the same cloud row is replaced by a
     * payload that carries `deletedAt` and a matching `updatedAt`, so every
     * merge path (this device's own pull, realtime on a sibling, and the sibling's
     * next full push - see [pushHistory]) treats the delete as the newest write
     * and deletes the row instead of restoring it (see [HistoryTombstoneRules]).
     *
     * Enqueued through the durable outbox rather than fire-and-forget: the
     * tombstone survives process death and flushes on reconnect, so an offline
     * delete still reaches the account instead of leaving the cloud copy to win.
     * The pending outbox writes for those keys are dropped first - a queued
     * upload of the same row would otherwise flush after the tombstone and put
     * the live row back.
     *
     * Delete while SIGNED OUT. A signed-out device still has the account's cloud
     * rows, so dropping the delete let the next same-account sign-in pull the row
     * straight back. Such a delete cannot go into [outbox] - [signOut] clears
     * that on purpose so a queued write never lands under a DIFFERENT account -
     * so it is staged with the account id in [SyncDeferredDeletes] (see
     * [stageSignedOutDelete]) and replayed only when that SAME account signs
     * back in (see [replayDeferredDeletes], run before the pull on both the
     * sign-in and session-restore paths). The pull also honors a tombstone that
     * is queued but not yet flushed, so the pull racing a replay cannot
     * re-insert the row the tombstone deletes.
     */
    fun deleteHistoryRows(
        ids: List<String>,
        profileId: String? = currentProfileId(),
        requireDurable: Boolean = false
    ) {
        if (ids.isEmpty()) return
        if (!isSignedIn()) {
            // Signed out: there is no session to enqueue into, but the
            // account's cloud copy still EXISTS, so the next same-account
            // sign-in would pull this row straight back. Stage the delete under
            // the account it belongs to and replay it on that account's next
            // sign-in (see [SyncDeferredDeletes]).
            stageSignedOutDelete(ids, profileId)
            return
        }

        val cleanIds =
            ids.mapNotNull { id -> id.trim().takeIf { it.isNotBlank() } }.distinct()
        if (cleanIds.isEmpty()) return

        val now = System.currentTimeMillis()
        val tombstones = cleanIds.map { id ->
            OutboxItem(
                TABLE_HISTORY,
                "item_id",
                scopedKey(id, profileId),
                HistoryTombstoneRules.tombstone(id, now)
            )
        }
        // ONE awaited write for the pair: the queued uploads for these keys go
        // and the tombstones land, in that order, before this returns. The
        // local row is already gone here, so the tombstone is the only half
        // that can repair the delete - it may not sit in a launch the drop can
        // outrun, nor one a process death can lose (see
        // [OutboxStore.replaceNow]).
        if (!outbox.replaceKeys(
                TABLE_HISTORY,
                "item_id",
                cleanIds.map { id -> scopedKey(id, profileId) },
                tombstones
            )
        ) {
            Log.w(TAG, "history delete: ${cleanIds.size} tombstone(s) queued, not yet durable")
            if (requireDurable) {
                throw IllegalStateException("history tombstones were not durable")
            }
        }
        scheduleFlush()
    }

    /**
     * Wipes this profile's watch history + watched markers in the CLOUD.
     *
     * The Settings "Clear Continue Watching" reset cleared only the local
     * Room rows, so the pull merge immediately put everything back: the
     * remote copy is newer than the deleted local row (which has no timestamp
     * at all), so `pullHistory` re-inserted every resume row, and the resume
     * bar plus its Continue Watching card reappeared on the next sync - while
     * the completed markers came back too, so the episode card showed a
     * checkmark WITH a progress bar.
     *
     * Pending outbox writes for the profile and the tombstones that supersede
     * them go out as ONE awaited durable write per table (see
     * [OutboxQueue.replaceProfileScoped]): a queued progress write would
     * otherwise flush after the wipe and resurrect the row, and a tombstone
     * left in a fire-and-forget launch is one process death away from being
     * lost. The cloud rows are matched by their profile-scoped key, so only
     * this profile's state is touched.
     *
     * Signed out: the cloud rows still exist but cannot be enumerated (that
     * needs a session), so the wipe is STAGED from the local rows instead,
     * tagged with the last account, and replayed on that account's next
     * sign-in exactly like a single-row signed-out delete (see
     * [stageSignedOutClear]). Without this the reset looked like it worked and
     * then every resume row and marker came straight back on the next sync.
     */
    suspend fun clearWatchStateForActiveProfile() = clearWatchStateForProfile(currentProfileId())

    /**
     * The same cloud purge, for a profile that is being DELETED (m25).
     *
     * Deleting a profile wiped its local namespace and left every cloud row it
     * had ever written behind, keyed by a profile id nothing would ever read
     * again: the rows could not be merged into anyone else's state (the key is
     * scoped), could not be pulled into a re-used id (a deleted id is
     * tombstoned and never reissued), and so accumulated forever in the
     * viewer's account - one dead profile's whole watch history and marker
     * table per delete. This is the SAME pass [clearWatchStateForActiveProfile]
     * runs, with the id passed in instead of read, so a delete cannot be a
     * different (and wrong) delete path.
     */
    suspend fun clearWatchStateForProfile(
        pid: String?,
        clearResume: Boolean = true,
        clearCompleted: Boolean = true,
        clearMarkers: Boolean = true
    ): Boolean {
        if (!isSignedIn()) {
            if (clearResume && clearCompleted && clearMarkers) {
                stageSignedOutClear(pid)
            } else {
                // Batch D6: a scoped signed-out wipe stages only its own set,
                // never every local row.
                stageSignedOutClearScoped(pid, clearResume, clearCompleted, clearMarkers)
            }
            if (clearMarkers) stageSignedOutWatchedOverridesClear(context = appContextRef?.get(), profileId = pid)
            return true
        }
        val clearPartialMarkers = clearResume && !clearMarkers

        // The wipe is a WRITE now, not a cloud DELETE. A real delete is
        // invisible to a sibling that still holds the row - a pull only iterates
        // rows that still EXIST - so the sibling kept its resume bar and
        // checkmark forever (the "Clear Continue Watching doesn't reach my
        // other TV" report). Instead, enumerate this profile's cloud rows and
        // replace each with a history tombstone / a cleared watched marker
        // through the durable outbox - the same "a delete is a newer write"
        // mechanism single-row deletes use (see [HistoryTombstoneRules]), so
        // every merge path on every device deletes the row too.
        //
        // Batch D4: enumeration failure ABORTS before any tombstone is queued or
        // any local row is deleted. Proceeding with an empty tombstone set used
        // to let surviving cloud/sibling rows resurrect on the next pull.
        val completed = withContext(Dispatchers.IO) {
            val c = client
            if (c == null) {
                Log.w(TAG, "clearWatchState: client not ready, aborting")
                return@withContext false
            }
            val now = System.currentTimeMillis()

            val historyRows = if (clearResume || clearCompleted) {
                runCatching {
                    pullRows(TABLE_HISTORY, "item_id", scope = SyncPullScopes.forProfile(pid))
                }.getOrElse { e ->
                    Log.w(TAG, "clearWatchState history failed: ${Redaction.text(e.message)}")
                    (e as? Exception)?.let { recordSyncError("Clear", it) }
                    return@withContext false
                }
            } else {
                emptyList()
            }
            val watchedRows = if (clearMarkers || clearPartialMarkers) {
                runCatching {
                    pullRows(TABLE_WATCHED, "item_key", scope = SyncPullScopes.forProfile(pid))
                }.getOrElse { e ->
                    Log.w(TAG, "clearWatchState watched failed: ${Redaction.text(e.message)}")
                    (e as? Exception)?.let { recordSyncError("Clear", it) }
                    return@withContext false
                }
            } else {
                emptyList()
            }

            val tombstones = historyRows.mapNotNull { row ->
                val storedId = row.itemId ?: return@mapNotNull null
                if (!storedKeyMatchesProfile(storedId, pid)) return@mapNotNull null
                val remote = row.payload
                val isCompleted = remote.bool("isCompleted")
                val position = remote.lng("positionMs") ?: 0L
                val inProgress = !isCompleted && position > 0L
                val selected = when {
                    isCompleted -> clearCompleted
                    inProgress -> clearResume
                    else -> false
                }
                if (!selected) return@mapNotNull null
                OutboxItem(
                    TABLE_HISTORY,
                    "item_id",
                    storedId,
                    HistoryTombstoneRules.tombstone(unscopedKey(storedId), now)
                )
            }

            val clearedMarkers = watchedRows.mapNotNull { row ->
                val storedKey = row.itemKey ?: return@mapNotNull null
                if (!storedKeyMatchesProfile(storedKey, pid)) return@mapNotNull null
                val remote = row.payload
                val markers = WatchedMarkerRules.read(remote)
                val selected = if (clearMarkers) {
                    WatchedMarkerRules.shouldPublish(markers.isWatched, markers.isPartiallyWatched)
                } else {
                    !markers.isWatched && markers.isPartiallyWatched
                }
                if (!selected) return@mapNotNull null
                // A cleared watched row is a NEGATIVE marker with a
                // fresh stamp, not a delete: the watched table has
                // no tombstone field, so retracting a marker is how
                // it syncs (see [WatchedMarkerRules]).
                OutboxItem(
                    TABLE_WATCHED,
                    "item_key",
                    storedKey,
                    WatchedMarkerRules.payload(
                        key = remote.str("key") ?: unscopedKey(storedKey),
                        imdbId = remote.str("imdbId") ?: "",
                        mediaType = remote.str("mediaType") ?: "",
                        isWatched = false,
                        isPartiallyWatched = false,
                        updatedAt = now
                    )
                )
            }

            // ONE awaited write per table: dropping queued writes for this
            // scope is not optional, or one of them flushes after the wipe.
            // Batch D1: a table outside the chosen scope is left alone rather
            // than having its queued writes dropped.
            val historyDurable = if (clearResume || clearCompleted) {
                outbox.replaceProfileScoped(TABLE_HISTORY, "item_id", pid, tombstones)
            } else {
                true
            }
            val watchedDurable = if (clearMarkers || clearPartialMarkers) {
                outbox.replaceProfileScoped(TABLE_WATCHED, "item_key", pid, clearedMarkers)
            } else {
                true
            }
            if (!historyDurable || !watchedDurable) {
                Log.w(TAG, "clearWatchState: tombstones queued for profile=$pid, not yet durable")
            }
            Log.i(TAG, "clearWatchState: queued tombstones for profile=$pid")
            true
        }

        if (completed) scheduleFlush()
        return completed
    }

    /**
     * Purges a DELETED profile's `sync_prefs` rows - m25's second half.
     *
     * [clearWatchStateForProfile] took the history and watched rows; every
     * `p:<profileId>:*` row in [TABLE_PREFS] stayed, and the auth keys among them
     * are live credentials (Simkl's access token, Trakt's and BingeCat's access
     * plus refresh tokens - see `buildSimklAuth` / `buildTraktAuth` /
     * `buildBingeCatAuth`). A deleted profile - possibly a kids one - therefore
     * kept a working tracker session in the account for ever. The rows are inert
     * (the pull filters by active profile and profile ids are never reused), so
     * this is token hygiene, not a live-breaking fix: nothing could resurrect
     * the profile, but nothing would ever remove the tokens either.
     *
     * Same mechanism and same rule as the history half: a delete is a NEWER
     * WRITE through the durable outbox, never a cloud delete, because a real
     * delete is invisible to a sibling that still holds its copy.
     * [OutboxStore.replaceNow] (via [replaceProfileScoped]) also drops the queued
     * uploads for those keys first, or one of them would flush after the wipe and
     * put the row straight back.
     *
     * The account-wide profiles blob is skipped: it is not profile-scoped, it is
     * applied before the profile filter, and removing the deleted id from it is
     * the delete flow's own job (see [PrefsPayloadBuilder.KEY_PROFILES]).
     */
    suspend fun clearPrefsForProfile(pid: String?) {
        if (pid.isNullOrBlank()) return
        // Signed out there is no session to enumerate the cloud rows with: that
        // half is staged from the profile's LOCAL stores before the local wipe
        // (see [stageSignedOutPrefsClear], which the launcher calls for exactly
        // that reason).
        if (!isSignedIn()) return

        withContext(Dispatchers.IO) {
            val c = client
            val now = System.currentTimeMillis()
            val tombstones = if (c == null) {
                emptyList()
            } else {
                runCatching {
                    pullRows(TABLE_PREFS, "pref_key", scope = SyncPullScopes.forProfile(pid))
                        .mapNotNull { row -> row.prefKey }
                        .filter { storedKey -> storedKey != PrefsPayloadBuilder.KEY_PROFILES }
                        .filter { storedKey -> storedKeyMatchesProfile(storedKey, pid) }
                        .map { storedKey ->
                            OutboxItem(
                                TABLE_PREFS,
                                "pref_key",
                                storedKey,
                                PrefsRowTombstones.payloadFor(unscopedKey(storedKey), now)
                            )
                        }
                }.onFailure { e ->
                    Log.w(TAG, "clearPrefs failed: ${Redaction.text(e.message)}")
                    (e as? Exception)?.let { recordSyncError("Clear", it) }
                }.getOrDefault(emptyList())
            }

            // One awaited write, and it runs even when the enumeration above
            // failed: dropping the queued writes is not optional, or one of them
            // flushes after the purge and puts the row back (the history half's
            // rule, and [OutboxStore.replaceNow]).
            val durable = outbox.replaceProfileScoped(TABLE_PREFS, "pref_key", pid, tombstones)
            if (!durable) {
                Log.w(TAG, "clearPrefs: tombstones queued for profile=$pid, not yet durable")
            }
            Log.i(TAG, "clearPrefs: queued ${tombstones.size} tombstones for profile=$pid")
        }

        scheduleFlush()
    }

    /**
     * The signed-out half of [clearPrefsForProfile]: file the deleted profile's
     * prefs tombstones under the last account, for replay on its next sign-in.
     *
     * Not suspend, and called from [launchDeletedProfileRowPurge] BEFORE its
     * coroutine is launched: the enumeration reads the profile's LOCAL stores
     * and the caller wipes them the moment that function returns
     * (`wipeLocalProfileData` in ProfileManager.delete), so doing it inside the
     * coroutine would race the wipe and stage nothing. That ordering is why this
     * is not folded into [clearPrefsForProfile]'s signed-out branch.
     *
     * What can be enumerated is the device's own record of the row
     * ([PrefsPayloadBuilder.localPrefKeysForProfile]); the account's other rows
     * need a session to read, which is the same limitation
     * [stageSignedOutClear] documents.
     */
    internal fun stageSignedOutPrefsClear(context: Context, profileId: String) {
        if (profileId.isBlank()) return
        val accountId = SyncDeferredDeletes.lastAccountId(context) ?: return
        val now = System.currentTimeMillis()
        val keys = PrefsPayloadBuilder.localPrefKeysForProfile(context, profileId)
        if (keys.isEmpty()) return
        keys.forEach { key ->
            SyncDeferredDeletes.stage(
                context,
                SyncDeferredDeletes.Staged(
                    accountId = accountId,
                    table = TABLE_PREFS,
                    keyColumn = "pref_key",
                    key = scopedKey(key, profileId),
                    payloadJson = PrefsRowTombstones.payloadFor(key, now).toString(),
                    enqueuedAtMs = now
                )
            )
        }
        Log.i(
            TAG,
            "staged signed-out prefs clear for $accountId (${keys.size} keys: $keys)"
        )
    }

    /**
     * Publishes a cleared set of rows as WRITES instead of cloud deletes.
     *
     * Extracted from [clearWatchStateForActiveProfile] for the one-time
     * in-progress reset (see [PoisonSweep.clearInProgressForActiveProfile]) and
     * now shared with the poison sweep's own cloud pass
     * ([PoisonSweep.run]), which used to hard-DELETE its cloud rows. A real
     * delete is invisible to a sibling that still holds its copy - a pull only
     * iterates rows that still
     * EXIST - so the other TV went on drawing the resume bar and the eye badge
     * the viewer had just cleared on this one, and its next push put the row
     * back here. Each row is therefore replaced by a history tombstone or a
     * cleared watched marker through the durable outbox, the same "a delete is a
     * newer write" mechanism every other delete uses (see
     * [HistoryTombstoneRules] and [WatchedMarkerRules]).
     *
     * [historyIds] are BARE item ids; [watched] is the stored (already
     * profile-scoped) key of each marker row with the payload the cloud copy
     * carries. The pending outbox writes for those exact keys are dropped
     * first: a queued upload of a row this call is deleting would otherwise
     * flush afterwards and put it back.
     */
    internal fun publishClearedRows(
        historyIds: List<String>,
        watched: List<Pair<String, JsonObject>>,
        profileId: String?
    ) {
        if (!isSignedIn()) return
        val ids = historyIds.mapNotNull { id -> id.trim().takeIf { it.isNotBlank() } }.distinct()
        val markers = watched.filter { (storedKey, _) -> storedKey.isNotBlank() }
        if (ids.isEmpty() && markers.isEmpty()) return

        val now = System.currentTimeMillis()
        val historyTombstones = ids.map { id ->
            OutboxItem(
                TABLE_HISTORY,
                "item_id",
                scopedKey(id, profileId),
                HistoryTombstoneRules.tombstone(id, now)
            )
        }
        val clearedMarkers = markers.map { (storedKey, remote) ->
            // A cleared watched row is a NEGATIVE marker with a fresh stamp,
            // not a delete: the watched table has no tombstone field, so
            // retracting a marker is how it syncs (see [WatchedMarkerRules]).
            OutboxItem(
                TABLE_WATCHED,
                "item_key",
                storedKey,
                WatchedMarkerRules.payload(
                    key = remote.str("key") ?: unscopedKey(storedKey),
                    imdbId = remote.str("imdbId") ?: "",
                    mediaType = remote.str("mediaType") ?: "",
                    isWatched = false,
                    isPartiallyWatched = false,
                    updatedAt = now
                )
            )
        }
        // One awaited write per table: the queued writes for these keys go and
        // the clear lands in their place, in that order, before this returns.
        // The local rows are already gone, so a clear left in a
        // fire-and-forget launch is one process death away from putting them
        // back (see [OutboxStore.replaceNow]).
        if (ids.isNotEmpty() &&
            !outbox.replaceKeys(
                TABLE_HISTORY,
                "item_id",
                ids.map { id -> scopedKey(id, profileId) },
                historyTombstones
            )
        ) {
            Log.w(TAG, "in-progress clear: ${ids.size} tombstone(s) queued, not yet durable")
        }
        if (markers.isNotEmpty() &&
            !outbox.replaceKeys(
                TABLE_WATCHED,
                "item_key",
                markers.map { (storedKey, _) -> storedKey },
                clearedMarkers
            )
        ) {
            Log.w(TAG, "in-progress clear: ${markers.size} clear(s) queued, not yet durable")
        }
        scheduleFlush()
    }

    /**
     * Publishes a watched-override blob as a DELIBERATE EMPTY SET.
     *
     * The watched-override table has no tombstone field, so the "a delete is a
     * newer write" rule [publishClearedRows] applies to history rows and
     * watched markers takes its other legal shape here: an empty override set
     * that says it MEANS to be empty ([WatchedOverridesRules.CLEARED_FIELD]),
     * stamped now. The apply side reads that as an unmark of every key the
     * sibling holds, so the duplicated set the poison sweep identified cannot
     * be put back by that sibling's older stamp.
     *
     * Used by the sweep's cloud pass, which used to hard-DELETE these blobs -
     * invisible to a sibling that still holds one, so its next full push
     * re-uploaded exactly the cross-profile set the sweep had just removed.
     *
     * [storedKeys] are the stored (already profile-scoped) `pref_key`s, and the
     * queued writes for those keys are dropped in the same awaited write that
     * queues the clear.
     */
    internal fun publishOverrideClears(storedKeys: List<String>) {
        if (!isSignedIn()) return
        val keys = storedKeys
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        if (keys.isEmpty()) return
        val now = System.currentTimeMillis()
        val payload = buildJsonObject {
            put("updatedAt", now)
            put(WatchedOverridesRules.CLEARED_FIELD, true)
            putJsonArray("overrides") { }
            putJsonObject(WatchedOverridesRules.TIMESTAMPS_FIELD) { }
            putJsonObject(WatchedOverridesRules.REMOVED_FIELD) { }
        }
        val items = keys.map { stored ->
            OutboxItem(TABLE_PREFS, "pref_key", stored, payload)
        }
        if (!outbox.replaceKeys(TABLE_PREFS, "pref_key", keys, items)) {
            Log.w(TAG, "override clear: ${keys.size} blob(s) queued, not yet durable")
        }
        scheduleFlush()
    }

    /**
     * Publishes one poster/backdrop override to the account.
     *
     * Called by the long-press menu's write ([ImageOverrides.choose]) right
     * after the local row lands, so the choice reaches the other device through
     * the ordinary two channels - the outbox flush for the write, the realtime
     * channel for the sibling that is already open. Signed out, this is a
     * no-op exactly like [enqueueHistory]: there is no account to file it
     * under, and the same-account sign-in re-seeds what this device has (see
     * [pushOverrides]).
     */
    fun enqueueImageOverride(
        entity: ImageOverrideEntity,
        profileId: String? = currentProfileId(),
        updatedAt: Long = System.currentTimeMillis()
    ) {
        if (!isSignedIn()) return
        val row = OutboxItem(
            TABLE_OVERRIDES,
            KEY_OVERRIDES,
            scopedKey(entity.key, profileId),
            ImageOverrideRowRules.payload(entity, updatedAt)
        )
        outbox.put(row)
        scheduleFlush()
    }

    /**
     * Publishes a RESET ("Reset to default") as one tombstone per key.
     *
     * A tombstone rather than a cloud delete, for the reason the history table
     * documents at length: a row that is simply deleted is invisible to a pull,
     * so a sibling that still holds its copy goes on drawing the still the
     * viewer asked to be rid of. The reset is therefore a newer WRITE carrying
     * `deletedAt`, and every merge path reads it as "stop drawing this".
     *
     * Signed out there is no session to enqueue into - and the account's cloud
     * rows still exist - so the reset is staged against the account it belongs
     * to and replayed on that account's next sign-in, exactly like a signed-out
     * history delete ([SyncDeferredDeletes]).
     */
    fun clearImageOverrides(
        keys: List<String>,
        profileId: String? = currentProfileId()
    ) {
        val clean = keys.mapNotNull { key -> key.trim().takeIf { it.isNotBlank() } }.distinct()
        if (clean.isEmpty()) return
        if (!isSignedIn()) {
            stageSignedOutOverrideClear(clean, profileId)
            return
        }
        val now = System.currentTimeMillis()
        val tombstones = clean.map { key ->
            OutboxItem(
                TABLE_OVERRIDES,
                KEY_OVERRIDES,
                scopedKey(key, profileId),
                ImageOverrideRowRules.tombstone(key, now)
            )
        }
        // One awaited write for the pair, for the reason every other delete
        // path takes one: the local rows are gone, so the tombstone is the only
        // repair and may not lag a process death (see
        // [OutboxStore.replaceNow]).
        if (!outbox.replaceKeys(
                TABLE_OVERRIDES,
                KEY_OVERRIDES,
                clean.map { key -> scopedKey(key, profileId) },
                tombstones
            )
        ) {
            Log.w(TAG, "override reset: ${clean.size} tombstone(s) queued, not yet durable")
        }
        scheduleFlush()
    }

    fun enqueueWatched(entity: WatchedStatusEntity, profileId: String? = currentProfileId()) {
        if (!isSignedIn()) return
        // Both badge flags travel: a row that only carried isWatched arrived
        // on the other device looking un-watched, which is how a synced row
        // could erase that device's eye badge (see [WatchedMarkerRules]).
        val payload = WatchedMarkerRules.payload(
            key = entity.key,
            imdbId = entity.imdbId,
            mediaType = entity.mediaType,
            isWatched = entity.isWatched,
            isPartiallyWatched = entity.isPartiallyWatched,
            updatedAt = entity.updatedAt
        )
        val row = OutboxItem(TABLE_WATCHED, "item_key", scopedKey(entity.key, profileId), payload)
        outbox.put(row)
        scheduleFlush()
    }

    /**
     * Retracts the watched markers for [keys] everywhere (release blocker spec
     * 2026-12-11, F5: a restore must not resurrect what it removed).
     *
     * The watched table has no tombstone field, so a retraction is a NEGATIVE
     * marker with a fresh stamp - the same shape the Settings clear uses. The
     * write is AWAITED and replaces any queued upload for those keys, so a
     * restore cannot enqueue the negative markers and a survivor's positive row
     * in an order the flush later reverses. Signed out, the markers are staged
     * for the last account exactly like [deleteHistoryRows], or the next
     * same-account sign-in would pull the removed markers straight back.
     */
    suspend fun supersedeWatchedMarkers(
        keys: List<String>,
        profileId: String? = currentProfileId(),
        requireDurable: Boolean = false
    ) {
        val clean = keys.mapNotNull { key -> key.trim().takeIf { it.isNotBlank() } }.distinct()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        if (!isSignedIn()) {
            val context = appContextRef?.get() ?: return
            val accountId = SyncDeferredDeletes.lastAccountId(context) ?: return
            clean.forEach { key ->
                SyncDeferredDeletes.stage(
                    context,
                    SyncDeferredDeletes.Staged(
                        accountId = accountId,
                        table = TABLE_WATCHED,
                        keyColumn = "item_key",
                        key = scopedKey(key, profileId),
                        payloadJson = WatchedMarkerRules.payload(
                            key = key,
                            imdbId = "",
                            mediaType = "",
                            isWatched = false,
                            isPartiallyWatched = false,
                            updatedAt = now
                        ).toString(),
                        enqueuedAtMs = now
                    )
                )
            }
            Log.i(TAG, "staged ${clean.size} signed-out watched retraction(s)")
            return
        }
        val negatives = clean.map { key ->
            OutboxItem(
                TABLE_WATCHED,
                "item_key",
                scopedKey(key, profileId),
                WatchedMarkerRules.payload(
                    key = key,
                    imdbId = "",
                    mediaType = "",
                    isWatched = false,
                    isPartiallyWatched = false,
                    updatedAt = now
                )
            )
        }
        if (!outbox.replaceKeys(
                TABLE_WATCHED,
                "item_key",
                clean.map { key -> scopedKey(key, profileId) },
                negatives
            )
        ) {
            Log.w(TAG, "watched retraction: ${clean.size} marker(s) queued, not yet durable")
            if (requireDurable) {
                throw IllegalStateException("watched retractions were not durable")
            }
        }
        scheduleFlush()
    }

    /**
     * Prefs/addons/Simkl/IPTV blobs. [prefKey] is a stable string like
     * "display_prefs". Everything except the profiles list itself is stored
     * profile-scoped ("p:<profileId>:<prefKey>") so sibling profiles never
     * overwrite or read each other's settings in the cloud.
     */
    fun enqueuePrefs(
        context: Context,
        prefKey: String,
        payload: JsonObject,
        profileId: String? = currentProfileId()
    ) {
        if (!isSignedIn()) return
        // Batch F: an empty payload, or a profiles blob with no profiles and no
        // tombstones, must never enter the outbox (empty-account-known).
        if (payload.isEmpty()) {
            Log.i(TAG, "prefs $prefKey: empty payload not published")
            return
        }
        if (prefKey == PrefsPayloadBuilder.KEY_PROFILES) {
            val profileCount =
                (payload["profiles"] as? kotlinx.serialization.json.JsonArray)?.size ?: 0
            val deletedCount =
                (payload["deletedProfiles"] as? kotlinx.serialization.json.JsonArray)?.size ?: 0
            if (profileCount == 0 && deletedCount == 0) {
                Log.i(TAG, "prefs $prefKey: empty profiles and no tombstones not published")
                return
            }
        }
        // F1 (release blocker spec 2026-12-11): a SECRET row is only queued when
        // this device holds a data key for the account, because a row that
        // cannot be sealed would either go up in the clear or erase the
        // account's ciphertext with blanks on a sibling. A locked ring (or one
        // that could not unwrap after a password reset) publishes nothing.
        //
        // The SEAL itself happens at flush ([flushOutbox]), not here: the row on
        // disk is this device's own plaintext (no worse than its prefs store),
        // and keeping it plaintext is what preserves the tracker backfill's
        // change fingerprint - a random nonce per seal would otherwise read as
        // "this session changed" on every bulk push.
        if (com.kennyb1201.kbstream.data.sync.secret.SyncSecretRegistry.isSecret(prefKey) &&
            !com.kennyb1201.kbstream.data.sync.secret.SyncSecretBlobs.canPublishSecret()
        ) {
            Log.i(TAG, "prefs $prefKey: no data key on this device, SECRET row not published")
            return
        }
        val stored = if (prefKey == PrefsPayloadBuilder.KEY_PROFILES) {
            prefKey
        } else {
            scopedKey(prefKey, profileId)
        }
        val row = OutboxItem(TABLE_PREFS, "pref_key", stored, payload)
        outbox.put(row)
        // The home order's push leg (spec 2026-11-27): recorded HERE, where the
        // row actually enters the outbox. A rail arrangement edited on the phone
        // that never reaches the TV looks the same in every other line whether
        // the push never queued or the TV rejected it; this record separates
        // them, and it is the only place that can say a push was accepted.
        // Stamps, the decision and the profile only - never the arrangement.
        if (prefKey == PrefsPayloadBuilder.KEY_HOME_ORDER) {
            val updatedAt =
                (payload["updatedAt"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content
                    ?.toLongOrNull()
                    ?: 0L
            HomeOrderSyncTrace.record(
                side = HomeOrderSyncTrace.PUSH,
                updatedAt = updatedAt,
                localStamp = PrefsPayloadBuilder.homeOrderSyncedAt(context, profileId),
                decision = HomeOrderSyncTrace.PUBLISHED,
                profileId = profileId
            )
            // Durable for the diagnostics line only: the paste after a restart
            // still has to say which stamp the last push carried. No sync
            // decision reads it.
            syncPrefs(context).edit()
                .putLong(HOME_ORDER_LAST_PUSH_KEY, updatedAt)
                .apply()
        }
        scheduleFlush()
    }

    /**
     * The stamp the last home-order row this device queued carried, for the
     * `sync home-order:` diagnostics line. 0 means this device never queued one.
     *
     * Durable on purpose: the line is pasted after a restart, when the in-memory
     * trace is gone (spec 2026-11-27).
     */
    fun lastPushedHomeOrderAt(context: Context): Long =
        syncPrefs(context.applicationContext).getLong(HOME_ORDER_LAST_PUSH_KEY, 0L)

    private const val HOME_ORDER_LAST_PUSH_KEY = "home_order_last_push_at"

    // @Volatile: scheduleFlush()/startPeriodicFlush() run on the multi-threaded
    // IO scope, so the `?.isActive` check-then-act must see another thread's
    // write rather than a stale cached read.
    @Volatile
    private var flushJob: kotlinx.coroutines.Job? = null

    @Volatile
    private var urgentFlushRequested = false

    /** Realtime history/watched rows deferred while a player session is alive. */
    private val remoteChangeQueue = RemoteChangeQueue()

    /** A full pull is owed on playback exit (realtime queue overflow or repair). */
    private val pendingPullOnExit = AtomicBoolean(false)

    /** Start of the current playback hold; 0 outside playback. */
    @Volatile
    private var playbackHoldStartedAtMs = 0L

    private val playbackHeldFlushes = java.util.concurrent.atomic.AtomicInteger(0)
    private val playbackHeldRemoteApplies = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    private var playbackHeldSinceMs = 0L

    @Volatile
    private var playbackCapFlushJob: kotlinx.coroutines.Job? = null

    @Volatile
    private var playbackObserverStarted = false

    @Volatile
    private var foregroundPullJob: kotlinx.coroutines.Job? = null

    // Coalescing window for write bursts (bulk watched import, profile
    // switching, the player's position saves). Single-shot before: the
    // first enqueue started a 400ms timer, and any row enqueued AFTER the
    // timer fired stayed in the outbox until the NEXT enqueue or the 60s
    // periodic retry — remote devices saw that write seconds-to-minutes
    // late or not at all until the app was used again ("flaky sync").
    private const val FLUSH_DEBOUNCE_MS = 400L

    private fun scheduleFlush() {
        if (flushJob?.isActive == true) return
        // The arm that actually starts a flush, counted durably (spec 2026-11-14,
        // F2): the paste could not say whether an enqueue ever reached this
        // point. Recorded AFTER the guard on purpose - a swallowed arm is not an
        // arm, and this sits on the enqueue path of every synced write, so it
        // must not add a prefs write per write. The debounce below paces it.
        appContextRef?.get()?.let { recordFlushScheduled(it) }
        flushJob = scope.launch {
            while (true) {
                delay(FLUSH_DEBOUNCE_MS)
                val removed = flushOutbox()
                // Sign-out strands retry rows until the next sign-in (the
                // periodic loop restarts then) — don't busy-loop on them.
                if (!isSignedIn()) break
                // Loop while writes keep arriving so nothing strands: a row
                // enqueued during flushOutbox() re-arms this loop instead of
                // waiting for the next enqueue/60s retry.
                // F1: continue only while there is work the policy will let
                // through. A parked row is not a reason to keep looping, and a
                // row waiting out its backoff is the periodic loop's job.
                if (dueOutboxRows(System.currentTimeMillis()).isEmpty()) break
                // No rows left the queue: a chunk failed (offline, or rejected
                // by RLS), or a write that landed during the flush failed too.
                // Do NOT loop on that — the old `while(true)` retried every
                // 400 ms for as long as one row could never upload, a ~150
                // req/min storm. The 60 s periodic loop and the network-gated
                // OutboxFlushWorker own retries from here; the rows stay queued
                // (dead-lettering them would lose a legitimate offline write).
                if (removed == 0) break
            }
        }
    }

    // Retry loop for failed outbox rows (offline writes, RLS/network
    // failures). The header contract promises "retried on interval" — this
    // is that interval; without it a failed flush sits in the outbox until
    // the next local write happens to enqueue something.
    @Volatile
    private var periodicFlushJob: kotlinx.coroutines.Job? = null

    private fun startPeriodicFlush() {
        if (periodicFlushJob?.isActive == true) return
        periodicFlushJob = scope.launch {
            // The loop's liveness is the second half of the automatic push, and
            // until now nothing recorded it: a loop that never started and a
            // loop that quietly died produced the same paste (spec 2026-11-14,
            // F2). Start, heartbeat and exit all land in the sync layer's own
            // prefs, so the next process can answer for this one.
            val ctx = appContextRef?.get()
            ctx?.let { recordFlushLoopStarted(it) }
            try {
                while (isSignedIn()) {
                    // F1: wake only when there is uploadable work. A set waiting
                    // out a backoff sleeps until its earliest due row; a parked
                    // (or empty) set sleeps the full idle window instead of
                    // waking every minute to spend nothing.
                    if (dueOutboxRows(System.currentTimeMillis()).isEmpty()) {
                        val sleepMs = OutboxRetryPolicy.idleDelayMs(
                            states = outboxRetry.values,
                            nowMs = System.currentTimeMillis()
                        )
                        delay(sleepMs)
                        continue
                    }
                    delay(OUTBOX_RETRY_MS)
                    ctx?.let { recordFlushLoopAlive(it) }
                    runCatchingCancellable { flushOutbox() }
                }
                ctx?.let { recordFlushLoopExited(it, SyncPushDiagnostics.LOOP_SIGNED_OUT) }
            } catch (cancelled: CancellationException) {
                // The scope died under the loop (sign-out, teardown). A prefs
                // write does not suspend, so this records even here.
                ctx?.let { recordFlushLoopExited(it, SyncPushDiagnostics.LOOP_CANCELLED) }
                throw cancelled
            }
        }
    }

    /**
     * Returns how many rows left the outbox. A zero result with a non-empty
     * outbox means the flush made no progress — the caller uses that to stop
     * hot-looping on rows that cannot upload.
     */
    private suspend fun flushOutbox(): Int {
        val c = client ?: return 0
        if (!isSignedIn()) return 0

        // F10: hold uploads while a player session is alive except completion
        // (urgent) and the hold cap. Reads/heartbeats stay outside the network.
        val playbackActive = PlaybackPresence.isActive
        val urgent = urgentFlushRequested
        if (urgent) urgentFlushRequested = false
        val holdNow = System.currentTimeMillis()
        if (playbackActive && playbackHoldStartedAtMs <= 0L) {
            playbackHoldStartedAtMs = holdNow
        }
        val heldForMs =
            if (playbackActive) (holdNow - playbackHoldStartedAtMs).coerceAtLeast(0L) else 0L
        if (SyncPlaybackHold.flushDecision(playbackActive, heldForMs, urgent) ==
            SyncPlaybackHold.FlushDecision.HOLD
        ) {
            playbackHeldFlushes.incrementAndGet()
            if (playbackHeldSinceMs == 0L) playbackHeldSinceMs = playbackHoldStartedAtMs
            ensurePlaybackCapFlush()
            return 0
        }

        // F1: only rows the retry policy will let through. A parked row is
        // still held (never dropped, never lost), it is simply not sent again -
        // that is what limits a doomed row to a bounded number of attempts.
        val batch = dueOutboxRows(System.currentTimeMillis())
        if (batch.isEmpty()) return 0

        var removed = 0
        // True once any chunk uploaded. Distinguishes a real sync from a run
        // where every chunk threw, so the health timestamps are not stamped
        // over an all-failed attempt (see below).
        var anyChunkOk = false

        // Max one in-flight flush at a time: two flushOutbox() runs racing
        // (scheduled + periodic) would both upload the same rows — harmless
        // but wasteful, and interleaved chunk removals made the exact-row
        // accounting below harder to reason about.
        flushMutex.withLock {

        // Group by table and upload as batched upserts instead of one HTTP
        // round-trip per row — a bulk watched import used to fire hundreds
        // of sequential requests. Chunked so a huge outbox can't blow the
        // PostgREST request-size limit, and a failed chunk doesn't sink the
        // rest (failed rows stay in the outbox and retry idempotently).
        val byTable = batch.groupBy { it.table }
        for ((table, rows) in byTable) {
            rows.chunked(100).forEach { chunk ->
                try {
                    // F1: a SECRET pref row that entered the outbox on a build
                    // without a data key (an upgrade mid-session) is sealed
                    // here too, so what goes on the wire is ALWAYS ciphertext.
                    // The row on disk is left as it was; a row this device
                    // cannot seal is held back rather than uploaded plaintext,
                    // and the next enqueue or bulk push replaces it.
                    val sent = ArrayList<OutboxItem>(chunk.size)
                    val bodies = ArrayList<JsonObject>(chunk.size)
                    chunk.forEach row@{ row ->
                        val payload = if (row.table == TABLE_PREFS &&
                            com.kennyb1201.kbstream.data.sync.secret.SyncSecretRegistry
                                .isSecret(row.key)
                        ) {
                            com.kennyb1201.kbstream.data.sync.secret.SyncSecretBlobs
                                .sealForPublish(SyncKeys.unscoped(row.key), row.payload)
                                ?: return@row
                        } else {
                            row.payload
                        }
                        sent += row
                        bodies += buildJsonObject {
                            put(
                                when (row.keyColumn) {
                                    "item_id" -> "item_id"
                                    "item_key" -> "item_key"
                                    KEY_OVERRIDES -> KEY_OVERRIDES
                                    else -> "pref_key"
                                },
                                row.key
                            )
                            put("payload", payload)
                            // `updated_at` is NOT sent (release blocker spec
                            // 2026-12-11, F1): the server stamps it with a
                            // BEFORE INSERT OR UPDATE trigger, so two devices'
                            // clocks can never decide whether a row is pulled.
                            // See docs/supabase_sync_server_stamp.sql; the
                            // outbox's own enqueue time still orders retries
                            // and coalescing locally.
                        }
                    }
                    if (bodies.isEmpty()) return@forEach
                    c.from(table).upsert(bodies)
                    // Remove only if the slot still maps to the EXACT row we
                    // just uploaded. If a newer write for the same key was
                    // enqueued while this upload was in flight, the slot now
                    // holds that newer row — removing by key alone would
                    // silently drop a write that never reached the cloud
                    // (lost update).
                    sent.forEach { row ->
                        if (outbox.remove(row)) {
                            removed++
                            // A row that landed is no longer a retry candidate.
                            outboxRetry.remove(outbox.id(row))
                            // A tracker session that actually reached the cloud
                            // is exactly what the backfill's marker records
                            // (see [TrackerAuthBackfillRules]). Written only on
                            // the success path, so it never claims a push that
                            // failed.
                            recordPublishedTrackerAuth(row)
                        }
                    }
                    anyChunkOk = true
                    clearSyncError()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "flush $table chunk of ${chunk.size} failed: ${Redaction.text(e.message)}")
                    recordSyncError("Upload", e)
                    // F1: pace this chunk's rows, and park a row the server will
                    // never accept. Classified once per chunk, from the
                    // exception alone, so every row in it gets the same honest
                    // reason code (`rejected:403`, `too-large:413`, ...).
                    val (failure, reason) = OutboxRetryPolicy.Failure.of(e)
                    val failedAtMs = System.currentTimeMillis()
                    chunk.forEach { row ->
                        val rowId = outbox.id(row)
                        val state = OutboxRetryPolicy.onFailure(
                            previous = outboxRetry[rowId],
                            nowMs = failedAtMs,
                            failure = failure,
                            reason = reason,
                            build = BuildConfig.VERSION_CODE
                        )
                        outboxRetry[rowId] = state
                        if (state.quarantined && outboxParkedLogged.add(rowId)) {
                            // Named once, with the reason and the count: the
                            // difference between "the loop is dead" and "this
                            // row cannot upload" is exactly this line.
                            Log.w(
                                TAG,
                                "flush parked ${row.table}:${row.key} " +
                                    "reason=${state.reason} tries=${state.attempts}"
                            )
                            CrashReporter.recordEvent(
                                "sync",
                                SyncPushDiagnostics.parkedLine(
                                    listOf(
                                        SyncPushDiagnostics.ParkedRow(
                                            table = row.table,
                                            key = row.key,
                                            reason = state.reason,
                                            tries = state.attempts
                                        )
                                    )
                                ).orEmpty()
                            )
                        }
                    }
                    // Keep in outbox; the policy above decides when - and
                    // whether - it is tried again (spec 2026-12-08, F1).
                    //
                    // A write is never dropped, and a transient refusal (429,
                    // offline, an unknown throw) is retried forever at the
                    // 15-minute cap, so an offline write still lands when the
                    // network returns. A permanent refusal (RLS/403, 413) is
                    // parked on its second strike: the row stays on disk and in
                    // memory, is named in the diagnostics with its reason code,
                    // and is not sent again - which is what ends the 200-attempt
                    // paste without opening a path on which a write can vanish.
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    CrashReporter.recordNonFatal(
                        t,
                        mapOf("source" to "flush_outbox", "table" to table)
                    )
                    Log.e(TAG, "flush $table crashed: ${Redaction.text(t.message)}")
                }
            }
        }
        } // flushMutex
        // The retry verdicts are durable: the next process reads them instead of
        // starting every count over, and the panel answers after a force-stop.
        appContextRef?.get()?.let { persistOutboxRetry(it) }
        val flushedAt = System.currentTimeMillis()
        // A flush in which EVERY upload failed is not a successful sync: leave
        // the health timestamps at the last real one, so the UI cannot report a
        // fresh sync over an all-failed run. The failure itself is already
        // surfaced by recordSyncError, and the batch is non-empty here.
        if (anyChunkOk) {
            _lastSyncAtMs.value = flushedAt
            recordPushAt(flushedAt)
        }

        // This flush's own outcome, for the paste: the loop waking every minute
        // and uploading nothing is the difference between "the loop is dead"
        // and "the rows cannot upload", and only the numbers can say which
        // (spec 2026-11-14, F2). Recorded only when there were rows to attempt -
        // an empty outbox is not an outcome. A run that uploaded nothing is
        // recorded as an event as well, because that is the interesting one.
        if (batch.isNotEmpty()) {
            appContextRef?.get()?.let { ctx ->
                runCatching {
                    syncPrefs(ctx).edit()
                        .putLong(SyncPushDiagnostics.PREFS_FLUSH_AT, flushedAt)
                        .putInt(SyncPushDiagnostics.PREFS_FLUSH_ATTEMPTED, batch.size)
                        .putInt(SyncPushDiagnostics.PREFS_FLUSH_UPLOADED, removed)
                        .apply()
                }
            }
            if (removed == 0) {
                CrashReporter.recordEvent("sync", SyncPushDiagnostics.flushOutcomeLine(batch.size, 0))
            }
        }

        // Rows still pending means we were offline (or a chunk failed): hand
        // the retry to WorkManager, whose request survives process death, so
        // the writes land even if the app is closed before connectivity is
        // back. KEEP-coalesced, so this cannot queue a burst of workers.
        if (!outbox.isEmpty) {
            appContextRef?.get()?.let { ctx ->
                runCatching {
                    com.kennyb1201.kbstream.work.OutboxFlushWorker.enqueue(ctx)
                }
            }
        }
        return removed
    }

    /**
     * Flush entry point for [com.kennyb1201.kbstream.work.OutboxFlushWorker],
     * which can run with the app closed. Waits briefly for the async session
     * restore (kicked off by [init] from MainApplication) to finish, then
     * flushes.
     *
     * Does NOT call [startClient] itself: MainApplication.onCreate already
     * ran [init] in this process, and a second startClient racing the first
     * would build two clients.
     *
     * Returns true when there is nothing left this worker can do: the outbox is
     * empty, or every row still in it is parked by [OutboxRetryPolicy]. A row
     * waiting out a transient backoff is NOT done - the retry is kept, because
     * an offline write has to land when the network comes back.
     */
    suspend fun flushOutboxWhenReady(
        context: Context,
        timeoutMs: Long = 20_000L
    ): Boolean {
        if (BuildConfig.SUPABASE_URL.isBlank() || BuildConfig.SUPABASE_ANON_KEY.isBlank()) {
            return false
        }
        // Wait on the STATE, not a 250 ms poll.
        //
        // This used to be two `while (...) delay(250)` busy-waits: up to 80
        // wake-ups to watch two values that already have flows, and each wake
        // answered a question this object can answer directly. `client` is a
        // @Volatile field with no flow of its own, so it keeps a (much longer)
        // poll; the signed-in half - the one that actually has to wait on a
        // cold start, since session restore is a network round-trip - now
        // suspends on [_authState] until it leaves SignedOut/SigningIn.
        val deadline = System.currentTimeMillis() + timeoutMs
        while (client == null && System.currentTimeMillis() < deadline) {
            delay(250L)
        }
        if (client == null) return false
        val remaining = deadline - System.currentTimeMillis()
        if (remaining > 0L) {
            // A hard rejection or a transient failure ends as SignedOut too, so
            // this does not wait out the full budget for a session that is not
            // coming back - only a SigningIn that is still in flight keeps it
            // suspended, and the timeout bounds even that.
            withTimeoutOrNull(remaining) {
                _authState.first {
                    it !is AuthState.SignedOut && it !is AuthState.SigningIn
                }
            }
        }
        if (!isSignedIn()) return false
        // A stranded write from a dead process is only in the table until the
        // init-time hydrate ran; seed again here so the worker flushes it even
        // if it started before hydration finished (putIfAbsent makes it safe).
        runCatchingCancellable { hydrateOutbox() }
        runCatchingCancellable { flushOutbox() }
            .onFailure { Log.w(TAG, "outbox flush from worker failed: ${Redaction.text(it.message)}") }
        // F1 (spec 2026-12-08): an outbox that holds nothing but parked rows has
        // no work for this worker - asking WorkManager to retry it would be the
        // same "spin on a row that cannot upload" in another place. A waiting
        // (transient) row is still work, so its retry is kept.
        if (outbox.isEmpty) return true
        return parkedOutboxRows(Int.MAX_VALUE).size >= outbox.size
    }

    /** Serializes flushOutbox() bodies (see the mutex acquire above). */
    private val flushMutex = Mutex()

    // ── Pull + merge ────────────────────────────────────────────────

    fun pullAll(
        context: Context,
        profileId: String? = null
    ): kotlinx.coroutines.Job = scope.launch {
        val trackingFirstPull = isSignedIn() &&
            _signedInSyncPhase.value in listOf(
                null,
                SyncAuthRules.SignedInStripState.SYNCING
            )
        if (trackingFirstPull) {
            _signedInSyncPhase.value = SyncAuthRules.SignedInStripState.SYNCING
        }
        val ok = pullAllNow(context, profileId)
        if (trackingFirstPull && isSignedIn()) {
            _signedInSyncPhase.value = if (ok) {
                SyncAuthRules.SignedInStripState.SYNCED
            } else {
                SyncAuthRules.SignedInStripState.FAILED
            }
        }
    }

    fun pushAll(context: Context): kotlinx.coroutines.Job = scope.launch {
        pushAllNow(context)
    }

    /**
     * Awaits one pull of the account's prefs rows for the profile on screen.
     *
     * The four-table pull runs at sign-in, at app start and on a profile switch,
     * and realtime carries a row made elsewhere - but neither helps a screen
     * that has to decide NOW whether the account holds something it does not
     * (the BingeCat page's "is a profile mapped?", after a mapping was made on a
     * sibling device following this device's last pull). Callers get the SAME
     * merge the ordinary pull uses: this is a trigger for it, not a second
     * applier. Returns whether the read ran.
     */
    suspend fun pullPrefsNow(context: Context): Boolean = pullPrefs(context)

    /**
     * Awaited variants — callers that must sequence push-after-pull.
     * Prefs pull FIRST: the profiles blob inside it creates/activates the
     * account's profile on a fresh device, and the history/watched pulls
     * below filter rows by the ACTIVE profile — running them before the
     * profile exists would drop every scoped row (the fresh-device sign-in
     * transferred nothing, even when the pull itself succeeded).
     */
    private suspend fun pullAllNow(
        context: Context,
        profileId: String? = null
    ): Boolean {
        // The four pulls answer whether they RAN (see [pullHistory]). The order
        // is unchanged and still load-bearing: prefs FIRST, because the
        // profiles blob inside it creates/activates the account's profile on a
        // fresh device, and the history/watched pulls below filter rows by the
        // ACTIVE profile - running them before the profile exists would drop
        // every scoped row (the fresh-device sign-in transferred nothing, even
        // when the pull itself succeeded).
        // Batch F (fifth sweep): prefs first (it creates/activates the account
        // profile on a fresh device), then history/watched/overrides in
        // parallel - each table scopes its own rows and applies independently.
        val prefsRan = pullPrefs(context, profileId)
        val (historyRan, watchedRan, overridesRan) = coroutineScope {
            val history = async { pullHistory(context, profileId) }
            val watched = async { pullWatched(context, profileId) }
            val overrides = async { pullOverrides(context, profileId) }
            Triple(history.await(), watched.await(), overrides.await())
        }
        val ran = listOf(prefsRan, historyRan, watchedRan, overridesRan)
        // All four false is not a slow sync, it is no sync: the client is gone
        // (signed out, or the session died under it), the tables are
        // unreachable, or every read threw. Stamping the timestamps there made
        // the sync-health panel report a sync that never happened - and "last
        // sync" is the number a viewer reads to decide whether to trust what is
        // on screen. A PARTIAL run still stamps: three tables really did land.
        if (ran.none { it }) {
            // The backfill sits AFTER this gate, so a pull that ran nothing
            // never asked the question. That is a third answer, distinct from
            // "asked, nothing due" and "the loop is not running", and without
            // it the paste cannot tell a failed pull from a quiet backfill
            // (spec 2026-11-14, F1). Signed out, this would be noise on every
            // start, so it is recorded only when a real sync was attempted.
            if (isSignedIn()) {
                recordBackfillVerdict(
                    context,
                    SyncPushDiagnostics.BackfillVerdict(
                        signedIn = true,
                        pullRan = false,
                        scopeActive = true,
                        loopRunning = flushLoopRunning()
                    )
                )
            }
            return false
        }
        val pulledAt = System.currentTimeMillis()
        _lastSyncAtMs.value = pulledAt
        _lastPullAtMs.value = pulledAt

        // The pull is done, so a session this device already holds and the cloud
        // has never seen can be queued now without racing the first read (spec
        // 2026-11-14, F2). It enqueues only - the push is the ordinary flush -
        // and the markers make a later start queue nothing.
        runCatchingCancellable { backfillUnpublishedTrackerAuth(context) }
            // The wrapper swallowed the failure silently, which is one of the
            // three breaks this spec has to rule on: record the class (never
            // the message - it can carry a URL or a response body).
            .onFailure { error -> recordBackfillFailure(context, error) }
        return true
    }

    private suspend fun pushAllNow(context: Context) {
        // Batch D5: add-on edits made while the ring was locked publish now.
        if (isSignedIn() &&
            com.kennyb1201.kbstream.data.sync.secret.SyncSecretBlobs.canPublishSecret()
        ) {
            runCatching {
                com.kennyb1201.kbstream.data.addon.AddonManager.getInstance(context)
                    .flushPendingAddonsPublish(context)
            }
        }
        // The pushes answer whether they RAN, exactly like the four pulls above.
        // Stamping unconditionally made "Sync now" (and a full resync) report a
        // fresh sync after a run in which the client was gone and every push
        // returned immediately - the panel's "last sync" is what a viewer reads
        // to decide whether the screen can be trusted, so it may only move when
        // something was actually attempted. A run with nothing to publish still
        // stamps: the tables really were consulted.
        // Batch F (fifth sweep): all four pushes are independent; run them in
        // parallel and still stamp/record only after all have answered.
        val ran = coroutineScope {
            val history = async { pushHistory(context) }
            val watched = async { pushWatched(context) }
            val overrides = async { pushOverrides(context) }
            val prefBlobs = async { pushPrefsBlobs(context) }
            listOf(history.await(), watched.await(), overrides.await(), prefBlobs.await())
        }
        flushOutbox()
        if (ran.none { it }) return
        val pushedAt = System.currentTimeMillis()
        _lastSyncAtMs.value = pushedAt
        recordPushAt(pushedAt)
    }

    /**
     * Records a push that landed, in memory AND in the sync layer's durable
     * prefs (2026-12-13).
     *
     * The sync line's `lastPush=` read only the in-memory flow, so the first
     * paste after every restart said `lastPush=never` about a device that pushes
     * every minute - and three sessions went into looking for a dead push that
     * was never dead. The loop and backfill lines below it were already durable;
     * this is the same answer for the number beside them.
     */
    private fun recordPushAt(atMs: Long) {
        _lastPushAtMs.value = atMs
        appContextRef?.get()?.let { context ->
            runCatching {
                syncPrefs(context).edit()
                    .putLong(SyncPushDiagnostics.PREFS_LAST_PUSH_AT, atMs)
                    .apply()
            }
        }
    }

    /**
     * When this device's last push landed: the newer of this process's and the
     * durable one, or 0 when it has never pushed.
     */
    fun lastPushLandedAtMs(context: Context): Long = maxOf(
        _lastPushAtMs.value,
        runCatching {
            syncPrefs(context).getLong(SyncPushDiagnostics.PREFS_LAST_PUSH_AT, 0L)
        }.getOrDefault(0L)
    )

    /**
     * Called on every profile switch. Outbox rows already carry the profile
     * scope captured at enqueue time ("p:<oldProfile>:…"), so pending writes
     * still land on the right cloud rows — they must NOT be dropped. The only
     * required action is re-pulling the NEW profile's rows (history/watched/
     * prefs) so the UI reflects the profile you switched to immediately.
     */
    fun onProfileSwitched(context: Context, profileId: String?) {
        // D1: null means no profile is active; never pull as another profile or
        // the legacy store just because one exists in the list.
        if (profileId == null) return
        if (isSignedIn()) {
            pullAll(context, profileId)
        }
    }

    /**
     * Purges a DELETED profile's cloud rows (m25), off the caller's thread.
     *
     * ProfileManager.delete is synchronous and must not wait on the network -
     * the same reason [launchLauncherRepublish] exists - so the purge runs on
     * [scope]. Signed OUT, [clearWatchStateForProfile] stages the clear against
     * the local rows and replays it when that account signs in again, which is
     * why this is still worth calling before the local wipe.
     */
    fun launchDeletedProfileRowPurge(context: Context, profileId: String) {
        if (profileId.isBlank()) return
        // Signed out, BOTH halves are staged from this device's local state, and
        // the caller wipes that state as soon as this returns - so the prefs
        // keys are read and filed here, synchronously, instead of from the
        // coroutine below. (The history half's own staging reads Room inside that
        // coroutine; the prefs side cannot afford that race.)
        if (!isSignedIn()) {
            runCatching { stageSignedOutPrefsClear(context, profileId) }
                .onFailure { e ->
                    Log.w(TAG, "deleted-profile prefs staging failed: ${Redaction.text(e.message)}")
                }
        }
        scope.launch {
            runCatchingCancellable {
                clearWatchStateForProfile(profileId)
                clearPrefsForProfile(profileId)
            }.onFailure { e ->
                Log.w(TAG, "deleted-profile purge failed: ${Redaction.text(e.message)}")
            }
        }
    }

    /**
     * Republishes the TV-launcher Watch Next rows from the ACTIVE profile's
     * history. Runs on [scope] because the DAO read is suspend and callers
     * (ProfileManager's switch sequence) are non-suspend.
     */
    fun launchLauncherRepublish(context: Context, profileId: String? = null) {
        // D1: null means nothing active; clear the launcher channel instead of
        // resolving the first surviving profile.
        if (profileId == null) {
            launchLauncherClear(context)
            return
        }
        scope.launch {
            runCatchingCancellable {
                // [profileId] when a switch launched this: the drop runs before
                // the announcement, so resolving here would publish the channel
                // from the profile being left (S5).
                val entries = com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
                    .getInstanceScoped(context, profileId)
                    .watchHistoryDao()
                    .getResumeRowsForLauncher()
                com.kennyb1201.kbstream.data.tv.TvLauncherPublisher.sync(context, entries)
            }.onFailure { e ->
                Log.w(TAG, "launcher republish failed: ${Redaction.text(e.message)}")
            }
        }
    }

    /** D1: remove every Watch Next row after the active profile is deleted. */
    fun launchLauncherClear(context: Context) {
        scope.launch {
            runCatchingCancellable {
                com.kennyb1201.kbstream.data.tv.TvLauncherPublisher.sync(context, emptyList())
            }.onFailure { e ->
                Log.w(TAG, "launcher clear failed: ${Redaction.text(e.message)}")
            }
        }
    }

    /** One PostgREST page. Supabase's default `max-rows` is 1,000. */
    private const val PULL_PAGE_SIZE = 500

    /** Hard stop on a runaway walk: 200 pages is 100k rows per table. */
    private const val PULL_MAX_PAGES = 200

    /**
     * Reads a sync table, page by page, scoped server-side to one device's rows.
     *
     * A bare `select()` is CAPPED by the server's `max-rows` (1,000 by default
     * on Supabase). An explicit `range` plus a stable order on the table's key
     * column makes the cap a page size instead of a ceiling. The order is the
     * key column rather than `updated_at`: a page boundary needs a total order,
     * and two rows sharing an updated stamp would otherwise be able to repeat
     * or vanish between pages.
     *
     * [scope] is the server filter (Batch F, fifth sweep). These tables have no
     * profile column - the profile is encoded in the key itself ("p:<id>:...")
     * - so the filter is applied to [keyColumn] using that same prefix/exact-key
     * rule the client filter uses, not a schema change. A null scope (single-row
     * tables such as the keyring, and push-side presence checks) reads as before.
     */
    private suspend fun pullRows(
        table: String,
        keyColumn: String,
        /**
         * The ISO-8601 server timestamp this pull starts at, or null for a full
         * read (perf spec 2026-11-22, item 9).
         *
         * Comes from [SyncWatermark.windowStart], which applies the overlap the
         * merge needs; this function only carries it to PostgREST.
         */
        updatedSince: String? = null,
        scope: SyncPullScope? = null,
    ): List<SyncRowDto> {
        val c = client ?: return emptyList()
        val rows = ArrayList<SyncRowDto>()
        var page = 0
        while (page < PULL_MAX_PAGES) {
            val from = page.toLong() * PULL_PAGE_SIZE
            val batch = c.from(table)
                .select {
                    // `updated_at` is the SERVER's write time (a column default),
                    // not the payload's client clock - which is what makes it a
                    // usable cursor across devices.
                    if (updatedSince != null) {
                        filter { gt("updated_at", updatedSince) }
                    }
                    if (scope != null && !scope.isEmpty) {
                        filter {
                            val patterns = scope.prefixes.map { prefix -> "$prefix%" }
                            val exact = scope.exactKeys.toList()
                            val legacy = scope.legacyUnscoped
                            if (legacy && patterns.isEmpty() && exact.isEmpty()) {
                                filterNot(
                                    keyColumn,
                                    FilterOperator.LIKE,
                                    SyncPullScope.SCOPE_LIKE_PATTERN
                                )
                            } else if (!legacy && patterns.size == 1 && exact.isEmpty()) {
                                like(keyColumn, patterns.first())
                            } else {
                                or {
                                    if (legacy) {
                                        filterNot(
                                            keyColumn,
                                            FilterOperator.LIKE,
                                            SyncPullScope.SCOPE_LIKE_PATTERN
                                        )
                                    }
                                    patterns.forEach { pattern -> like(keyColumn, pattern) }
                                    exact.forEach { key -> eq(keyColumn, key) }
                                }
                            }
                        }
                    }
                    order(keyColumn, Order.ASCENDING)
                    range(from, from + PULL_PAGE_SIZE - 1)
                }
                .decodeList<SyncRowDto>()
            rows.addAll(batch)
            // A short page is the last one. An exactly-full last page costs one
            // extra (empty) request rather than risking a truncated pull.
            if (batch.size < PULL_PAGE_SIZE) return rows
            page++
        }
        Log.w(TAG, "pull $table hit the page limit; the tail was not read")
        return rows
    }

    // ── Pull watermarks (perf spec 2026-11-22, item 9) ───────────────
    //
    // One per (table, profile), in the same secure prefs store as the rest of
    // the sync state. Profile-scoped because the tables hold every profile's
    // rows; table-scoped because the four tables are written independently.

    /**
     * Prefs key prefix; also what [clearPullWatermarks] sweeps.
     *
     * A plain constant, not a nested object: this file IS an object, and a
     * `companion object` inside one does not compile.
     */
    private const val PULL_WATERMARK_PREFIX = "pull_watermark_"

    private fun pullWatermarkKey(table: String, pid: String?): String =
        "$PULL_WATERMARK_PREFIX${table}_${pid ?: "legacy"}"

    /** The server timestamp this table was last read through, or null. */
    private fun readPullWatermark(context: Context, table: String, pid: String?): Long? =
        syncPrefs(context).getLong(pullWatermarkKey(table, pid), 0L).takeIf { it > 0L }

    /**
     * Records the newest server timestamp a pull APPLIED.
     *
     * Called only from a pull that finished applying under the profile it
     * started with; a failed cycle or a mid-pull switch leaves the old value,
     * so its window is read again rather than skipped.
     */
    private fun writePullWatermark(
        context: Context,
        table: String,
        pid: String?,
        through: Long?
    ) {
        if (through == null) return
        syncPrefs(context).edit()
            .putLong(pullWatermarkKey(table, pid), through)
            .apply()
    }

    /**
     * Forgets every table's watermark so the next pull reads everything.
     *
     * For a full resync only: the ordinary paths must keep their cursors, and a
     * sign-out already drops the whole prefs store.
     */
    private fun clearPullWatermarks(context: Context) {
        val prefs = syncPrefs(context)
        val keys = prefs.all.keys.filter { it.startsWith(PULL_WATERMARK_PREFIX) }
        if (keys.isEmpty()) return
        val edit = prefs.edit()
        keys.forEach { key -> edit.remove(key) }
        edit.apply()
    }

    private suspend fun pullHistory(
        context: Context,
        profileId: String? = null
    ): Boolean {
        val c = client ?: return false
        // Scope the whole pull to ONE profile: a switch mid-pull would
        // otherwise filter rows against the NEW profile while still writing
        // into the OLD profile's Room instance (captured below), stranding rows
        // in the wrong database.
        //
        // [profileId] is explicit on the switch path (2026-11-17, F1): the drop
        // runs before the new profile is announced, so resolving the active
        // profile there names the one being left. Null keeps the old meaning -
        // resolved HERE, so a pull that had to wait still scopes to the profile
        // that is current when it runs.
        val pid = profileId ?: currentProfileId()
        // Whether this pull actually RAN. [pullAllNow] stamps "last sync" from
        // the four answers: a pull that fails swallows its exception here (it
        // must - one broken table cannot abort the other three), so without an
        // answer the stamp below claimed a sync that never happened.
        var ok = true
        // Only what changed since the last applied cycle (with the merge's
        // overlap); null on a first/forced sync, which reads as before.
        val watermark = readPullWatermark(context, TABLE_HISTORY, pid)
        try {
            val rows = pullRows(
                TABLE_HISTORY,
                "item_id",
                SyncWatermark.windowStart(watermark),
                SyncPullScopes.forProfile(pid)
            )

            // Which profile each title belongs to, taken from the rows of ALL
            // profiles (see recordHistoryTitleOwners) - done before the merge
            // below, which only applies this profile's.
            recordHistoryTitleOwners(rows)

            // Scoped to [pid], not to "whoever is active": on the switch path
            // the announcement has not happened yet, so the active answer is
            // still the profile being left.
            val db = WatchHistoryDatabase.getInstanceScoped(context, pid)
            // Batch-load every local row once, then merge in memory: the old
            // per-row getById() loop was an N+1 (one query per remote row) on
            // every pull — a multi-hundred-row history stalled sync for
            // seconds and churned the DB.
            val localById = db.watchHistoryDao()
                .getByIds(rows.mapNotNull { row ->
                    val storedId = row.itemId ?: return@mapNotNull null
                    if (!storedKeyMatchesProfile(storedId, pid)) null else unscopedKey(storedId)
                }.distinct())
                .associateBy { it.id }
            var applied = 0
            var removed = 0
            // Batched like pullWatched below: one upsertAll / deleteByIds for
            // the whole pull instead of a transaction per remote row. Both
            // lists are dropped if the profile switched mid-pull (the new
            // profile's own pull re-runs).
            val pendingUpdates = mutableListOf<WatchHistoryEntity>()
            val pendingDeletes = mutableListOf<String>()
            for (row in rows) {
                // Bail on a mid-pull profile switch: remaining rows belong
                // to a filter/DB pair that no longer matches.
                if (currentProfileId() != pid) return false
                val remote = row.payload
                val remoteUpdated = remote["updatedAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: continue
                val storedId = row.itemId ?: continue
                if (!storedKeyMatchesProfile(storedId, pid)) continue
                val id = unscopedKey(storedId)

                val localRow = localById[id]

                // A delete that is queued but not yet flushed outranks this
                // still-live cloud copy: applying the row here would resurrect
                // it locally, leaving the tombstone flush to remove only the
                // cloud copy. A signed-out delete replayed on sign-in walks
                // straight into this (replay runs before this pull). Apply the
                // queued delete locally instead.
                val pendingTombstone = outbox.pending(TABLE_HISTORY, "item_id", storedId)
                    ?.takeIf { HistoryTombstoneRules.isTombstone(it.payload) }
                if (pendingTombstone != null) {
                    // Removing the local row needs the same strictly-newer test
                    // a cloud tombstone gets below. The queue used to delete
                    // unconditionally, so a staged delete that had been overtaken
                    // by a later re-watch (the local row is the newer write)
                    // erased that resume position when the delete was flushed.
                    // The cloud row is skipped either way: it is the copy this
                    // delete is about to overwrite, and a newer local row is
                    // re-published by the push side once the tombstone is there.
                    val pendingDeletedAt =
                        HistoryTombstoneRules.deletedAt(pendingTombstone.payload)
                    if (localRow != null &&
                        pendingDeletedAt != null &&
                        HistoryTombstoneRules.tombstoneWins(
                            pendingDeletedAt,
                            localRow.updatedAt
                        )
                    ) {
                        pendingDeletes.add(id)
                        removed++
                    }
                    continue
                }

                // A tombstone is a delete, not a row to store: apply it by
                // removing the local copy when it is the newer write (see
                // HistoryTombstoneRules). This is what stops a delete from
                // being undone by the next pull.
                val deletedAt = HistoryTombstoneRules.deletedAt(remote)
                if (deletedAt != null) {
                    if (localRow != null &&
                        HistoryTombstoneRules.tombstoneWins(deletedAt, localRow.updatedAt)
                    ) {
                        pendingDeletes.add(id)
                        removed++
                    }
                    continue
                }

                val localUpdated = localRow?.updatedAt ?: 0L

                if (historyRemoteWins(
                        remoteUpdated = remoteUpdated,
                        remoteToken = HistoryTombstoneRules.mergeToken(remote),
                        localUpdated = localUpdated,
                        localToken = localRow?.let { HistoryTombstoneRules.mergeToken(HistoryRowRules.payload(it)) }
                    )
                ) {
                    pendingUpdates.add(
                        WatchHistoryEntity(
                            id = id,
                            parentId = remote.str("parentId") ?: "",
                            type = remote.str("type") ?: "movie",
                            name = remote.str("name") ?: "",
                            episodeTitle = remote.str("episodeTitle"),
                            overview = remote.str("overview"),
                            clearLogo = remote.str("clearLogo"),
                            backdropUrl = remote.str("backdropUrl"),
                            totalEpisodesInSeason = remote.lng("totalEpisodesInSeason")?.toInt(),
                            poster = remote.str("poster"),
                            streamUrl = remote.str("streamUrl"),
                            season = remote.lng("season")?.toInt(),
                            episode = remote.lng("episode")?.toInt(),
                            episodeStreamId = remote.str("episodeStreamId"),
                            positionMs = remote.lng("positionMs") ?: 0L,
                            durationMs = remote.lng("durationMs") ?: 0L,
                            updatedAt = remoteUpdated,
                            isCompleted = remote.bool("isCompleted"),
                            completedAt = remote.lng("completedAt"),
                            // A marker must stay a marker across devices, or
                            // the stats reads count it again on this one.
                            markedWatched = remote.markedWatchedRow()
                        )
                    )
                    applied++
                }
            }
            if ((pendingUpdates.isNotEmpty() || pendingDeletes.isNotEmpty()) &&
                currentProfileId() == pid
            ) {
                val dao = db.watchHistoryDao()
                if (pendingDeletes.isNotEmpty()) dao.deleteByIds(pendingDeletes)
                if (pendingUpdates.isNotEmpty()) dao.upsertAll(pendingUpdates)
            }
            if (applied > 0 || removed > 0) {
                Log.i(TAG, "history pull applied $applied rows, removed $removed (tombstones)")
                WatchedStatusRepository.invalidateAllCaches()
                com.kennyb1201.kbstream.data.tv.TvLauncherPublisher.sync(
                    context,
                    db.watchHistoryDao().getResumeRowsForLauncher()
                )
            }
            // This window is fully applied: remember how far the server has
            // answered, so the next cycle asks only for what came after it.
            // Advancing to the newest timestamp SEEN keeps a cycle that read
            // rows it then declined (an older remote) from re-reading them.
            if (currentProfileId() == pid) {
                writePullWatermark(
                    context,
                    TABLE_HISTORY,
                    pid,
                    SyncWatermark.nextThrough(watermark, rows.map { row -> row.updatedAt })
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ok = false
            Log.w(TAG, "pullHistory failed: ${Redaction.text(e.message)}")
            recordSyncError("History sync", e)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            ok = false
            CrashReporter.recordNonFatal(t, mapOf("source" to "pull_history"))
            Log.e(TAG, "pullHistory crashed: ${Redaction.text(t.message)}")
        }
        return ok
    }

    private suspend fun pullWatched(
        context: Context,
        profileId: String? = null
    ): Boolean {
        val c = client ?: return false
        // Same captured-scope rule as pullHistory above (and the same explicit
        // id on the switch path).
        val pid = profileId ?: currentProfileId()
        var ok = true
        val watermark = readPullWatermark(context, TABLE_WATCHED, pid)
        try {
            val rows = pullRows(
                TABLE_WATCHED,
                "item_key",
                SyncWatermark.windowStart(watermark),
                SyncPullScopes.forProfile(pid)
            )

            val db = WatchHistoryDatabase.getInstanceScoped(context, pid)
            // Same N+1 fix as pullHistory: load the relevant local rows once
            // and merge in memory instead of one getByKeys() round-trip per
            // remote row.
            val keysForActiveProfile = rows.mapNotNull { row ->
                val storedKey = row.itemKey ?: return@mapNotNull null
                if (!storedKeyMatchesProfile(storedKey, pid)) null else unscopedKey(storedKey)
            }.distinct()
            val localByKey = if (keysForActiveProfile.isEmpty()) {
                emptyMap()
            } else {
                db.watchedStatusDao().getByKeys(keysForActiveProfile).associateBy { it.key }
            }
            // Batch D4: a queued clear/negative marker newer than the cloud row
            // must win before the flush lands; otherwise an eye-clear's own
            // pull re-downloads the cloud-only positive row it just tombstoned.
            val pendingWatched = outbox.snapshot()
                .filter {
                    it.table == TABLE_WATCHED &&
                        it.keyColumn == "item_key" &&
                        SyncKeys.matchesProfile(it.key, pid)
                }
                .associateBy { unscopedKey(it.key) }
            val pendingUpdates = mutableListOf<WatchedStatusEntity>()
            var applied = 0
            for (row in rows) {
                // Bail on a mid-pull profile switch (same rule as pullHistory).
                if (currentProfileId() != pid) return false
                val remote = row.payload
                val storedKey = row.itemKey ?: continue
                if (!storedKeyMatchesProfile(storedKey, pid)) continue
                val key = unscopedKey(storedKey)

                val pending = pendingWatched[key]
                if (pending != null) {
                    val pendingUpdated = pending.payload.lng("updatedAt")
                        ?: pending.enqueuedAtMs
                    val remoteUpdated = remote.lng("updatedAt") ?: 0L
                    if (pendingUpdated >= remoteUpdated) continue
                }

                val localUpdated = localByKey[key]?.updatedAt ?: 0L

                // One shared merge rule (also used by the realtime applier) so
                // both badge flags always travel together.
                watchedMarkerRow(key, remote, localUpdated)?.let { merged ->
                    pendingUpdates.add(merged)
                    applied++
                }
            }
            // One batch write instead of one upsert per row. Dropped if the
            // profile switched mid-pull (the new profile's own pull re-runs).
            if (pendingUpdates.isNotEmpty() && currentProfileId() == pid) {
                db.watchedStatusDao().upsertAll(pendingUpdates)
            }
            if (applied > 0) {
                Log.i(TAG, "watched pull applied $applied rows")
                WatchedStatusRepository.invalidateAllCaches()
            }
            if (currentProfileId() == pid) {
                writePullWatermark(
                    context,
                    TABLE_WATCHED,
                    pid,
                    SyncWatermark.nextThrough(watermark, rows.map { row -> row.updatedAt })
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ok = false
            Log.w(TAG, "pullWatched failed: ${Redaction.text(e.message)}")
            recordSyncError("Watched sync", e)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            ok = false
            CrashReporter.recordNonFatal(t, mapOf("source" to "pull_watched"))
            Log.e(TAG, "pullWatched crashed: ${Redaction.text(t.message)}")
        }
        return ok
    }

    /**
     * Pulls the account's poster/backdrop overrides into the local table.
     *
     * Same shape as [pullWatched]: one read of the account's rows, then each of
     * them merged through [applyImageOverrideRow], which is also the realtime
     * applier for a single row - so the pull and the live channel can never
     * disagree about what a remote choice means, and the merge logic (the
     * profile filter, the pending-write skip, the tombstone clear, the no-op
     * for an identical row, the mirror refresh) exists once.
     *
     * What each row DOES is the applier's own verdict - it reads the local row
     * itself - so the pull does not repeat that decision to count it; the log
     * line below is the row count the account holds, not the number that
     * actually changed.
     */
    private suspend fun pullOverrides(
        context: Context,
        profileId: String? = null
    ): Boolean {
        val c = client ?: return false
        // Same captured-scope rule as pullHistory above (and the same explicit
        // id on the switch path).
        val pid = profileId ?: currentProfileId()
        var ok = true
        val watermark = readPullWatermark(context, TABLE_OVERRIDES, pid)
        try {
            val rows = pullRows(
                TABLE_OVERRIDES,
                KEY_OVERRIDES,
                SyncWatermark.windowStart(watermark),
                SyncPullScopes.forProfile(pid)
            )
            for (row in rows) {
                // Bail on a mid-pull profile switch (same rule as pullHistory).
                if (currentProfileId() != pid) return false
                val storedKey = row.overrideKey ?: continue
                if (!storedKeyMatchesProfile(storedKey, pid)) continue
                applyImageOverrideRow(row)
            }
            if (rows.isNotEmpty()) {
                Log.i(TAG, "override pull read ${rows.size} row(s) for profile=${pid ?: "legacy"}")
            }
            if (currentProfileId() == pid) {
                writePullWatermark(
                    context,
                    TABLE_OVERRIDES,
                    pid,
                    SyncWatermark.nextThrough(watermark, rows.map { row -> row.updatedAt })
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ok = false
            Log.w(TAG, "pullOverrides failed: ${Redaction.text(e.message)}")
            recordSyncError("Artwork sync", e)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            ok = false
            CrashReporter.recordNonFatal(t, mapOf("source" to "pull_overrides"))
            Log.e(TAG, "pullOverrides crashed: ${Redaction.text(t.message)}")
        }
        return ok
    }

    /**
     * Seeds the CLOUD from the local override table, for the keys the account
     * does not carry yet.
     *
     * Deliberately narrow: a key the cloud already holds is NOT re-published
     * here. The local table has no per-row timestamp, so a full push would have
     * to stamp every row with `now` - and a device whose copy of a key is the
     * older choice (it set it before the other TV changed it, or it simply has
     * not pulled yet) would then overwrite the newer one with a fresh stamp.
     * Missing keys are the only rows a push can add without that risk, and they
     * are exactly what a device that chose artwork while signed out has to
     * contribute.
     */
    private suspend fun pushOverrides(context: Context): Boolean {
        val c = client ?: return false
        val pid = currentProfileId()
        val overrideDao = WatchHistoryDatabase.getInstanceScoped(context).imageOverrideDao()
        val cloudKeys = runCatching {
            pullRows(TABLE_OVERRIDES, KEY_OVERRIDES, scope = SyncPullScopes.forProfile(pid))
                .mapNotNull { row -> row.overrideKey }
                .filter { storedKey -> storedKeyMatchesProfile(storedKey, pid) }
                .map { storedKey -> unscopedKey(storedKey) }
                .toSet()
        }.getOrElse { e ->
            Log.w(TAG, "pushOverrides could not read the cloud rows: ${Redaction.text(e.message)}")
            return false
        }
        if (!PushScopeRules.scopeStillActive(pid, currentProfileId())) return false
        val now = System.currentTimeMillis()
        var enqueued = 0
        var aborted = false
        var offset = 0
        while (true) {
            val page = overrideDao.getAllPaged(
                com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                offset
            )
            if (!PushScopeRules.scopeStillActive(pid, currentProfileId())) {
                aborted = true
                break
            }
            page.forEach { entity ->
                if (entity.key !in cloudKeys) {
                    enqueueImageOverride(entity, pid, now)
                    enqueued++
                }
            }
            if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
            offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
        }
        if (aborted) return false
        if (enqueued == 0) return true
        flushOutbox()
        return true
    }

    private suspend fun pullPrefs(
        context: Context,
        profileId: String? = null
    ): Boolean {
        val c = client ?: return false
        // Declared before the try, not inside it: the catchers are what set it
        // to false, and a variable declared in the try body is not in their
        // scope (same rule as the three pulls above).
        var ok = true
        try {
            // Pass 1: read and apply ONLY the account-wide profiles blob FIRST
            // so the active profile exists before scoped rows are filtered —
            // on a fresh device, every scoped row would otherwise be dropped
            // because no profile was active when the filter ran. This is one
            // row, not the whole account's prefs table.
            val blobRows = pullRows(
                TABLE_PREFS,
                "pref_key",
                scope = SyncPullScope(exactKeys = setOf(PrefsPayloadBuilder.KEY_PROFILES))
            )
            blobRows.firstOrNull { it.prefKey == PrefsPayloadBuilder.KEY_PROFILES }?.let {
                PrefsPayloadApplier.apply(context, PrefsPayloadBuilder.KEY_PROFILES, it.payload)
            }
            // Pass 2: apply the active profile's scoped rows (plus unscoped
            // rows when no profiles exist — legacy/no-profiles mode) and every
            // known local profile's SECRET rows. Resolved AFTER the blob above,
            // not at call time: on a fresh device the blob is what creates and
            // activates the profile. The switch path passes the incoming id
            // instead, because the drop runs before that profile is announced.
            //
            // Batch F (fifth sweep): the query is scoped server-side to exactly
            // those keys. These tables have no profile column; the profile is
            // encoded in the key prefix, and [SyncPullScopes.forPrefs] mirrors
            // the client filter below.
            val pid = profileId ?: currentProfileId()
            val known = ProfileManager.profiles.value
                .mapTo(mutableSetOf()) { it.id }
            val gone = ProfileManager.deletedIds(context)
            val secretKeys =
                com.kennyb1201.kbstream.data.sync.secret.SyncSecretRegistry.secretKeys
            val rows = pullRows(
                TABLE_PREFS,
                "pref_key",
                scope = SyncPullScopes.forPrefs(pid, known, gone, secretKeys)
            )
            for (row in rows) {
                val storedKey = row.prefKey ?: continue
                if (storedKey == PrefsPayloadBuilder.KEY_PROFILES) continue
                // A SECRET row belongs to the profile its key names, and it is
                // applied to THAT profile's store even when another profile is
                // on screen (field 2026-12-13: Dad's profile was on the Fire
                // Stick and the tracker keys the other devices had saved never
                // arrived - this loop dropped every row that was not the active
                // profile's, so a sibling's keys were only ever read after
                // switching to it). The realtime path below has applied by owner
                // for a while; the cold-start pull is the one that never did.
                // The owner is still validated against the profiles this device
                // has and the ones it knows are deleted, exactly as there.
                val owner = SyncKeys.scopeOf(storedKey)
                val bare = unscopedKey(storedKey)
                val secret = com.kennyb1201.kbstream.data.sync.secret.SyncSecretRegistry
                    .isSecret(bare)
                // H2: sibling completeness. Non-active profiles' addons, API
                // keys, language/display prefs and home order seed into THAT
                // profile's own stores without requiring activation here. The
                // owning profile is validated against the local list and
                // tombstones, and every write is resolved from owner alone.
                val siblingSeedKeys = setOf(
                    PrefsPayloadBuilder.KEY_ADDONS,
                    PrefsPayloadBuilder.KEY_API_KEYS,
                    PrefsPayloadBuilder.KEY_DISPLAY_PREFS,
                    PrefsPayloadBuilder.KEY_HOME_ORDER
                )
                if (!secret && owner != null && owner != pid && bare in siblingSeedKeys) {
                    if (RealtimePrefRules.ownerAllowed(owner, known, gone)) {
                        PrefsPayloadApplier.applyForProfile(
                            context, owner, bare, row.payload
                        )
                    }
                    continue
                }
                if (secret && owner != null) {
                    if (RealtimePrefRules.ownerAllowed(owner, known, gone)) {
                        PrefsPayloadApplier.applyForProfile(context, owner, unscopedKey(storedKey), row.payload)
                    } else {
                        Log.i(
                            TAG,
                            "pull prefs: secret row dropped (owner " +
                                (if (owner in gone) "deleted" else "unknown") + ")"
                        )
                    }
                    continue
                }
                if (!storedKeyMatchesProfile(storedKey, pid)) continue
                // Bail on a mid-pull profile switch: the applier resolves the
                // ACTIVE profile's prefs files at apply time, so continuing
                // here would land the previous profile's blobs (watched
                // overrides included) in the new profile's stores.
                if (currentProfileId() != pid) return false
                PrefsPayloadApplier.apply(context, unscopedKey(storedKey), row.payload)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            ok = false
            Log.w(TAG, "pullPrefs failed: ${Redaction.text(e.message)}")
            recordSyncError("Settings sync", e)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            ok = false
            CrashReporter.recordNonFatal(t, mapOf("source" to "pull_prefs"))
            Log.e(TAG, "pullPrefs crashed: ${Redaction.text(t.message)}")
        }
        return ok
    }

    // ── Push (initial seed / manual sync-now) ───────────────────────

    private suspend fun pushHistory(context: Context): Boolean {
        if (client == null) return false
        // Capture the scope FIRST: the DAO read below resolves the ACTIVE
        // profile, so a profile switch between the read and this capture used
        // to stamp the OLD profile's rows with the NEW profile's cloud scope
        // — poisoned rows that synced back down as phantom watched markers.
        // Pin the profile, read, then verify it is still active before
        // publishing (see [PushScopeRules]).
        val pid = currentProfileId()
        val db = WatchHistoryDatabase.getInstanceScoped(context)
        // getAllRows(), not getAll(): the latter is the launcher/stats read and
        // filters on positionMs > 0, but a COMPLETED row is stored with
        // positionMs = 0 (PlaybackHistoryWriter's own completion shape) - so
        // every completion was invisible here. A title finished on this device
        // was never seeded on sign-in, never re-published by "Sync now", and
        // never restored by the outbox replay after a sign-out, and the next
        // pull deleted it again. Rows are what push carries; position is not
        // the filter.
        val historyDao = db.watchHistoryDao()
        // A row this account already TOMBSTONED must never be re-uploaded. The
        // tombstone loses its race the moment a sibling that still holds the
        // row re-pushes it, which is how a deleted title came back; publishing
        // is therefore gated on the cloud not holding a newer delete (see
        // [HistoryTombstoneRules.shouldPublishOverTombstone]). A title played
        // AGAIN after the delete carries a newer stamp and publishes normally,
        // which is what clears the tombstone.
        // Fail closed: a failed tombstone read aborts this pass (retried on the
        // next sync door) instead of publishing every local row over a cloud
        // tombstone and resurrecting a deleted title.
        val cloudTombstones = cloudHistoryTombstones(pid) ?: return false
        var published = 0
        var aborted = false
        var historyOffset = 0
        while (true) {
            val page = historyDao.getAllRowsPaged(
                com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                historyOffset
            )
            if (!PushScopeRules.scopeStillActive(pid, currentProfileId())) {
                aborted = true
                break
            }
            page.forEach { entity ->
                val deletedAt = cloudTombstones[scopedKey(entity.id, pid)]
                if (deletedAt == null ||
                    HistoryTombstoneRules.shouldPublishOverTombstone(
                        localUpdatedAt = entity.updatedAt,
                        cloudDeletedAt = deletedAt
                    )
                ) {
                    enqueueHistory(entity, pid)
                    published++
                }
            }
            if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
            historyOffset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
        }
        if (aborted) return false
        if (published > 0) flushOutbox()
        return true
    }

    /**
     * storedKey -> `deletedAt` for every TOMBSTONED history row in the cloud.
     * Signed out / no client stays empty-map (nothing to publish to). When
     * signed in, a failed read answers null so [pushHistory] aborts the pass
     * and retries on the next sync door: losing one push cycle is recoverable,
     * while publishing everything over tombstones resurrects a deleted title -
     * the field bug this fail-closed rule prevents. The read mirrors
     * [cloudMarkerTimestamps].
     */
    private suspend fun cloudHistoryTombstones(pid: String?): Map<String, Long>? {
        if (client == null) return emptyMap()
        return runCatching {
            pullRows(TABLE_HISTORY, "item_id", scope = SyncPullScopes.forProfile(pid))
                .mapNotNull { row ->
                    val stored = row.itemId ?: return@mapNotNull null
                    val at = HistoryTombstoneRules.deletedAt(row.payload)
                        ?: return@mapNotNull null
                    stored to at
                }
                .toMap()
        }.onFailure {
            Log.w(TAG, "pushHistory: cloud tombstone read failed (${Redaction.text(it.message)})")
        }.getOrNull()
    }

    private suspend fun pushWatched(context: Context): Boolean {
        if (client == null) return false
        // Same captured-scope rule as pushHistory: pin the profile before the
        // DAO read and the (suspending) cloud-timestamp read, so a switch
        // during either cannot file these markers under the wrong profile.
        val pid = currentProfileId()
        val db = WatchHistoryDatabase.getInstanceScoped(context)
        val watchedDao = db.watchedStatusDao()
        // Only markers, never this device's derived "nothing watched here"
        // rows: every preloaded rail item gets one, and publishing them makes
        // a sibling device's correct badge lose the last-write-wins race to a
        // fresh negative (see [WatchedMarkerRules.shouldPublish]).
        //
        // And only markers NEWER than the account's copy — this device may not
        // have pulled the sibling's newer answer yet (see
        // [WatchedMarkerRules.shouldPush]).
        val cloudTimestamps = cloudMarkerTimestamps(pid)
        var published = 0
        var aborted = false
        var offset = 0
        while (true) {
            val page = watchedDao.getAllPaged(
                com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                offset
            )
            if (!PushScopeRules.scopeStillActive(pid, currentProfileId())) {
                aborted = true
                break
            }
            page.forEach { entity ->
                if (WatchedMarkerRules.shouldPublish(entity.isWatched, entity.isPartiallyWatched) &&
                    WatchedMarkerRules.shouldPush(
                        localUpdatedAt = entity.updatedAt,
                        cloudUpdatedAt = cloudTimestamps[scopedKey(entity.key, pid)]
                    )
                ) {
                    enqueueWatched(entity, pid)
                    published++
                }
            }
            if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
            offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
        }
        if (aborted) return false
        if (published > 0) flushOutbox()
        return true
    }

    /**
     * storedKey -> payload updatedAt for every watched row in the cloud.
     * Empty when signed out or when the read fails — publishing everything is
     * the safe fallback, since losing a user's marker is worse than a stale
     * overwrite that the next pull repairs.
     */
    private suspend fun cloudMarkerTimestamps(pid: String?): Map<String, Long> {
        val c = client ?: return emptyMap()
        return runCatching {
            pullRows(TABLE_WATCHED, "item_key", scope = SyncPullScopes.forProfile(pid))
                .mapNotNull { row ->
                    val stored = row.itemKey ?: return@mapNotNull null
                    val updated = row.payload["updatedAt"]
                        ?.jsonPrimitive?.content?.toLongOrNull() ?: return@mapNotNull null
                    stored to updated
                }
                .toMap()
        }.onFailure {
            Log.w(TAG, "pushWatched: cloud timestamp read failed (${Redaction.text(it.message)})")
        }.getOrDefault(emptyMap())
    }

    private suspend fun pushPrefsBlobs(context: Context): Boolean {
        if (client == null) return false
        // Captured once so every blob in this pass carries the SAME scope,
        // and verified after the build: the builders read the ACTIVE profile's
        // scoped stores, so a switch between the capture and the build used to
        // file one profile's blobs — its Simkl session and MDBList key among
        // them — under the other profile's cloud scope (the "my tracker login
        // followed me onto another profile" leak). Publish only while the
        // captured profile is still active (see [PushScopeRules]).
        val pid = currentProfileId()
        val blobs = PrefsPayloadBuilder.buildAll(context)
        if (!PushScopeRules.scopeStillActive(pid, currentProfileId())) return false
        val published = mutableListOf<String>()
        blobs.forEach { (key, payload) ->
            if (payload.isEmpty()) return@forEach
            // Belt-and-braces guard: an empty local profiles list must never
            // reach the cloud. A fresh device pushing before its first pull
            // would otherwise erase the account's profiles for every other
            // device (the sign-in race this guards against is fixed at the
            // call site, but any future caller ordering stays safe).
            //
            // It is empty AND tombstone-free that is the dangerous shape. A
            // device whose last profile was deleted also pushes an empty list,
            // and that push is the deletion itself: refusing it would strand
            // the tombstone on the device that made it, leaving the profile on
            // every sibling (the merge only ever adds).
            if (key == PrefsPayloadBuilder.KEY_PROFILES &&
                (payload["profiles"] as? kotlinx.serialization.json.JsonArray)
                    .let { it == null || it.isEmpty() } &&
                (payload["deletedProfiles"] as? kotlinx.serialization.json.JsonArray)
                    .let { it == null || it.isEmpty() }
            ) {
                return@forEach
            }
            // Same rule for the Simkl session: this bulk push runs on every
            // sign-in / Sync now / full resync, and a device that has never
            // connected Simkl would otherwise publish a blank token — which
            // the applier reads as "signed out", erasing the session on every
            // other device ("Simkl sign-in didn't sync"). A deliberate
            // disconnect publishes through SimklRepository.clearAuth().
            if (key == PrefsPayloadBuilder.KEY_SIMKL_AUTH &&
                !PrefsPayloadBuilder.hasSimklAuthToPublish(context)
            ) {
                return@forEach
            }
            // And the V2 link state: a device with no V2 session, or one whose
            // account name has not been resolved, has nothing to say - and its
            // empty row must not overwrite the account's name on a sibling (see
            // SimklLinkRules.shouldPublish).
            if (key == PrefsPayloadBuilder.KEY_SIMKL_LINK &&
                !PrefsPayloadBuilder.hasSimklLinkToPublish(context)
            ) {
                return@forEach
            }
            // And the Trakt session on exactly the same rule: a profile that
            // has never connected Trakt publishes nothing, so it cannot blank
            // the account's session; a deliberate disconnect publishes through
            // TraktRepository.revokeAndClear (see [TraktAuthRules]).
            if (key == PrefsPayloadBuilder.KEY_TRAKT_AUTH &&
                !PrefsPayloadBuilder.hasTraktAuthToPublish(context)
            ) {
                return@forEach
            }
            // And the BingeCat session on the same rule, for the same reason:
            // every profile that has not connected BingeCat would otherwise
            // publish its blank over the account's session. A deliberate
            // disconnect publishes through BingeCatRepository.disconnect (see
            // [BingeCatAuthRules]).
            if (key == PrefsPayloadBuilder.KEY_BINGECAT_AUTH &&
                !PrefsPayloadBuilder.hasBingeCatAuthToPublish(context)
            ) {
                return@forEach
            }
            // And the three later tracker sessions on that same rule, for the
            // same reason: this bulk push runs on every sign-in / Sync now, and a
            // profile that never connected Kitsu, MAL or AniList would otherwise
            // publish its blanks over the account's session. A connect, a refresh
            // and a deliberate disconnect each publish through their own auth
            // object instead (see KitsuAuth / MalAuth / AniListAuth's
            // publishAuthToSync).
            if (key == PrefsPayloadBuilder.KEY_KITSU_AUTH &&
                !PrefsPayloadBuilder.hasKitsuAuthToPublish(context)
            ) {
                return@forEach
            }
            if (key == PrefsPayloadBuilder.KEY_MAL_AUTH &&
                !PrefsPayloadBuilder.hasMalAuthToPublish(context)
            ) {
                return@forEach
            }
            if (key == PrefsPayloadBuilder.KEY_ANILIST_AUTH &&
                !PrefsPayloadBuilder.hasAnilistAuthToPublish(context)
            ) {
                return@forEach
            }
            // And the BingeCat MAPPING on the same rule, for the same reason: a
            // profile that was never mapped must publish nothing, or its blank
            // row erases the mapping every sibling reads from. A deliberate
            // unmap publishes through BingeCatRepository.disconnect (see
            // [BingeCatProfileMapRules]).
            if (key == PrefsPayloadBuilder.KEY_BINGECAT_PROFILE_MAP &&
                !PrefsPayloadBuilder.hasBingeCatProfileMapToPublish(context)
            ) {
                return@forEach
            }
            // And the taste signals, on the same rule for the same reason: a
            // profile that has never thumbed anything would publish an empty
            // set, and an empty set is what the applier refuses anyway - so
            // publishing it is pure noise. Batch A1 adds the tombstone half:
            // clear-all still publishes its removals so a sibling clears too.
            if (key == PrefsPayloadBuilder.KEY_TASTE_SIGNALS &&
                !PrefsPayloadBuilder.hasTasteSignalsToPublish(context)
            ) {
                return@forEach
            }
            // And the profile's personal lists, on the same rule for the same
            // reason: every profile that never made a list would otherwise
            // publish its empty row over the account's, and the sibling's lists
            // would vanish on its next pull (see [LocalListSyncRules]).
            if (key == PrefsPayloadBuilder.KEY_LIBRARY_LISTS &&
                !PrefsPayloadBuilder.hasLibraryListsToPublish(context)
            ) {
                return@forEach
            }
            // F2 (release blocker spec 2026-12-11): the four bulk blobs below
            // carry the stamp of this device's last LOCAL edit, and a device
            // that never edited one publishes NOTHING for it. Before this,
            // every bulk push (sign-in, Sync now, full resync) stamped them with
            // build time and skipped no gate, so a fresh install's My List,
            // dismissals and badge pack overwrote a real sibling. Deliberate
            // clears still publish: they are edits, and their tombstones ride
            // in the payload (an empty-but-edited list is not "never edited").
            if (key == PrefsPayloadBuilder.KEY_LIBRARY &&
                !SyncEditStamps.shouldPublish(context, SyncEditStamps.LIBRARY)
            ) {
                return@forEach
            }
            if (key == PrefsPayloadBuilder.KEY_DISMISSALS &&
                !SyncEditStamps.shouldPublish(context, SyncEditStamps.DISMISSALS)
            ) {
                return@forEach
            }
            if (key == PrefsPayloadBuilder.KEY_BADGE_PACK &&
                !SyncEditStamps.shouldPublish(context, SyncEditStamps.BADGE_PACK)
            ) {
                return@forEach
            }
            if (key == PrefsPayloadBuilder.KEY_LIBRARY_LISTS &&
                !SyncEditStamps.shouldPublish(context, SyncEditStamps.LIBRARY_LISTS)
            ) {
                return@forEach
            }
            // And the Library lists pinned to Home, on the same rule plus one
            // half of its own: a profile that never pinned one publishes
            // nothing, while a profile that removed its LAST pin still does -
            // the empty row IS its answer, and skipping it would let a sibling
            // put the rail back (see LibraryHomeRails.shouldPublish).
            if (key == PrefsPayloadBuilder.KEY_LIBRARY_HOME_RAILS &&
                !PrefsPayloadBuilder.hasLibraryHomeRailsToPublish(context)
            ) {
                return@forEach
            }
            // And the hidden titles, on the watched-overrides gate rather than
            // the taste one: "a device that only ever unhid still has something
            // to say", so the test is hides OR removal records, never hides
            // alone. Without it a fresh device pushes before its first pull and
            // publishes an empty set over the account's hidden titles - the
            // Simkl-session / IPTV-config / taste failure shape one more time.
            if (key == PrefsPayloadBuilder.KEY_HIDDEN_TITLES &&
                !PrefsPayloadBuilder.hasHiddenTitlesToPublish(context)
            ) {
                return@forEach
            }
            if (key == PrefsPayloadBuilder.KEY_STATUS_SUPPRESSION &&
                !PrefsPayloadBuilder.hasStatusSuppressionToPublish(context)
            ) {
                return@forEach
            }
            // Batch F: an untouched profile with no armed air reminders and no
            // disarm tombstone publishes nothing, so its blank row cannot
            // erase the account's armed set on a sibling.
            if (key == PrefsPayloadBuilder.KEY_AIR_REMINDERS &&
                !PrefsPayloadBuilder.hasAirRemindersToPublish(context)
            ) {
                return@forEach
            }
            // Display prefs are merged per key, and a blob with no per-key
            // timestamps carries no evidence of a local edit. This bulk push
            // runs on every sign-in / Sync now, so a freshly created profile
            // used to publish its defaults with `updatedAt=now` and an empty
            // timestamp map here - and the applier, reading each missing stamp
            // as `updatedAt`, let every default win on each sibling and
            // replaced that sibling's customized display prefs with them. Publish
            // only when this device has an edit of its own newer than the
            // account copy it last adopted (see [DisplayPrefsRules]).
            if (key == PrefsPayloadBuilder.KEY_DISPLAY_PREFS &&
                !DisplayPrefsRules.shouldPublish(
                    PrefsPayloadBuilder.displayEditedAt(context),
                    PrefsPayloadBuilder.displayCloudAt(context)
                )
            ) {
                return@forEach
            }
            // Catalog naming/ordering/hiding lives in this blob. Publish it
            // only when this device's configuration is newer than the account
            // copy it last adopted, so an untouched device never re-seeds the
            // cloud with its default order and cannot clobber a configured
            // sibling — whether or not it managed to pull first (see
            // [AddonsConfigRules]).
            if (key == PrefsPayloadBuilder.KEY_ADDONS) {
                val addons =
                    com.kennyb1201.kbstream.data.addon.AddonManager.getInstance(context)
                if (!AddonsConfigRules.shouldPublish(
                        addons.addonsConfigEditedAt(),
                        addons.addonsConfigCloudAt()
                    )
                ) {
                    return@forEach
                }
            }
            // Collections and Home's browse chips are full-replace blobs, so
            // the periodic push must not publish an EMPTY list: a device that
            // never imported a collection (or mirrored a chip) would erase the
            // account's list for every other device. A deliberate last-item
            // removal publishes through the store's own save path instead
            // (see [HomeListBlobRules]).
            if (key == PrefsPayloadBuilder.KEY_COLLECTIONS) {
                val urls =
                    (payload["profile_urls"] as? kotlinx.serialization.json.JsonArray)
                        ?.mapNotNull {
                            (it as? kotlinx.serialization.json.JsonPrimitive)?.content
                        }
                        .orEmpty()
                if (!HomeListBlobRules.shouldPublishCollections(urls)) {
                    return@forEach
                }
            }
            if (key == PrefsPayloadBuilder.KEY_BROWSE_SHORTCUTS) {
                val blob =
                    (payload["shortcuts_json"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content
                        .orEmpty()
                if (!HomeListBlobRules.shouldPublishBrowseShortcuts(blob)) {
                    return@forEach
                }
            }
            // Built catalogs are a full-replace blob as well, and the most
            // expensive state in the app to lose: a device that never opened
            // the Catalog Builder publishes nothing rather than an empty list.
            if (key == PrefsPayloadBuilder.KEY_CUSTOM_CATALOGS) {
                val blob =
                    (payload["catalogs_json"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content
                        .orEmpty()
                if (!HomeListBlobRules.shouldPublishCustomCatalogs(blob)) {
                    return@forEach
                }
            }
            // IPTV source config: the same rule the Simkl session and the
            // full-replace Home blobs get. This bulk push runs on every
            // sign-in / Sync now, so a profile whose playlist is configured on a
            // SIBLING device used to publish its empty config here, stamped with
            // its own push time - which won last-write-wins in the cloud and
            // replaced the configured device's row on every push, and whose
            // `iptv_synced_at` on the receiving end then blocked the real config
            // (the "the guest profile's IPTV didn't sync, every other profile
            // does" report: a guest profile is exactly the one a second device
            // has nothing set up for). Only a device whose config actually
            // changed, and out-runs the cloud copy it adopted, publishes (see
            // [IptvConfigRules]).
            if (key == PrefsPayloadBuilder.KEY_IPTV &&
                !IptvConfigRules.shouldPublish(
                    PrefsPayloadBuilder.iptvEditedAt(context),
                    PrefsPayloadBuilder.iptvCloudAt(context)
                )
            ) {
                return@forEach
            }
            // Manual watched overrides are a full-replace blob too, and the one
            // whose emptiness is legal in the store: a device that never
            // hand-marked a title — or whose overrides a repair cleared — used
            // to publish its empty set here on every sign-in / Sync now,
            // stamped with the push time, and the apply on every sibling
            // replaced their hand-marked set with it about a second later,
            // silently (the delete paths publish through the store too, so it
            // is really the next pull that removes the rows). Only a device
            // with marks of its own publishes; unmarking the last one is an
            // edit and publishes through
            // [WatchedStatusRepository.applyOverrideKeys] instead (see
            // [WatchedOverridesRules]).
            if (key == PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES) {
                val overrides =
                    (payload["overrides"] as? kotlinx.serialization.json.JsonArray)
                        ?.mapNotNull {
                            (it as? kotlinx.serialization.json.JsonPrimitive)?.content
                        }
                        .orEmpty()
                // The unmarks count as content too: a device that only ever
                // unmarked still has an edit to publish, and gating on the set
                // alone would strand it (see
                // [WatchedOverridesRules.shouldPublish]).
                val unmarked =
                    (payload[WatchedOverridesRules.REMOVED_FIELD]
                        as? kotlinx.serialization.json.JsonObject)
                        ?.keys
                        .orEmpty()
                if (!WatchedOverridesRules.shouldPublish(overrides.toSet(), unmarked)) {
                    return@forEach
                }
            }
            // Same rule for the service credentials (TorBox / OpenSubtitles /
            // MDBList), which travel per key with their own edit times: publish
            // when this device has an edit newer than the account copy it
            // adopted. A device that never pasted a key, and one that has just
            // adopted the account's, both publish nothing — so no device can
            // blank the account's keys, and no adoption is echoed back (see
            // [ApiKeySyncRules]).
            if (key == PrefsPayloadBuilder.KEY_API_KEYS &&
                !ApiKeySyncRules.shouldPublish(
                    // The PAYLOAD's own stamp, not a second walk of the stores
                    // (2026-12-12). [PrefsPayloadBuilder.buildApiKeys] stamps a
                    // key that holds a value but has no edit stamp - the device
                    // that pasted it before this blob existed - and that stamp is
                    // what the blob carries. Re-read here, the stamp was not yet
                    // written when the gate was written against the stores, so
                    // such a device could compute 0 and publish nothing: the
                    // "keys entered before the blob existed" half of the Dad
                    // report. Reading the payload also keeps a key this device
                    // cannot see (an allowlist entry it does not know) from
                    // opening the gate on its own.
                    (payload["updatedAt"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content?.toLongOrNull() ?: 0L,
                    // The adopted stamp only counts while the account's key ring
                    // is the one that sealed it. A sibling's fresh ring (a
                    // password reset) re-wraps the DEK under a new id, and every
                    // row sealed with the old one stops opening - so the stamp
                    // this device adopted is no longer a reason to stay quiet.
                    // Read as 0, a device that HOLDS credentials republishes
                    // them sealed under the new key, which is the only way the
                    // device that started the fresh ring gets them back. A
                    // device that holds none still publishes nothing, because
                    // its own stamp is 0 and 0 is not newer than 0.
                    if (
                        com.kennyb1201.kbstream.data.settings.AppPreferences
                            .apiKeysAdoptedKeyId(context) ==
                        com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.keyId()
                    ) {
                        com.kennyb1201.kbstream.data.settings.AppPreferences
                            .apiKeysCloudAt(context)
                    } else {
                        0L
                    }
                )
            ) {
                return@forEach
            }
            // The home order is a full-replace blob too: a device that never
            // arranged a rail must not publish its empty arrangement, or one
            // untouched TV erases every sibling's rail order (the "the order
            // doesn't sync" report). A deliberate arrangement publishes through
            // KBHomeOrderPrefs.save, not through this bulk push.
            if (key == PrefsPayloadBuilder.KEY_HOME_ORDER) {
                val blob =
                    (payload["home_order_json"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content
                        .orEmpty()
                if (!HomeListBlobRules.shouldPublishHomeOrder(blob)) {
                    return@forEach
                }
            }
            enqueuePrefs(context, key, payload, pid)
            published += key
        }
        // Sibling profiles' tracker sessions (field 2026-12-13: Dad's keys
        // missing on the Fire Stick even after a password unlock and Sync Now).
        // [PrefsPayloadBuilder.buildAll] reads the ACTIVE profile's stores only,
        // so the sessions a device holds for its other profiles - Dad's Trakt and
        // AniList logins on the phone, in the report - were never enqueued by
        // ANY bulk push and no row for them existed in the cloud. The Stick's
        // Dad profile then had nothing to pull, whatever the pull did with it.
        // Published here, scoped to their own profile, under the same
        // never-publish-a-blank gates; a locked ring drops each row in
        // [enqueuePrefs] and says so in the `sync secrets:` line.
        ProfileManager.profiles.value
            .map { profile -> profile.id }
            .filter { sibling -> sibling != pid }
            .forEach { sibling ->
                PrefsPayloadBuilder.buildSiblingTrackerSessions(context, sibling)
                    .forEach { (key, payload) ->
                        enqueuePrefs(context, key, payload, sibling)
                        published += key
                    }
            }
        _lastPushedPrefKeys.value = published.joinToString(",")
        flushOutbox()
        return true
    }

    // ── The enrollment backfill (spec 2026-11-14) ─────────────────────────

    /**
     * The fingerprint this device last published for one stored key, or null when
     * it never has.
     *
     * Kept in the sync layer's own prefs and keyed by the STORED (profile-scoped)
     * key, so two profiles' Kitsu sessions are two separate answers - the rule
     * every prefs row here follows. It cannot be an in-memory map:
     * `_lastPushedPrefKeys` is a StateFlow for the diagnostics panel and dies
     * with the process whose next start needs the answer.
     */
    private fun lastPublishedTrackerAuth(context: Context, storedKey: String): String? =
        syncPrefs(context).getString(TrackerAuthBackfillRules.markerKey(storedKey), null)

    /**
     * Records that [row] actually landed. Called from the successful chunk path
     * in [flushOutbox] only - the marker means "the cloud has this", never "this
     * device tried".
     */
    private fun recordPublishedTrackerAuth(row: OutboxItem) {
        if (row.table != TABLE_PREFS) return
        if (!TrackerAuthBackfill.isEnrolled(unscopedKey(row.key))) return
        val appContext = appContextRef?.get() ?: return
        syncPrefs(appContext).edit()
            .putString(
                TrackerAuthBackfillRules.markerKey(row.key),
                TrackerAuthBackfillRules.fingerprint(row.payload)
            )
            .apply()
    }

    /**
     * Enqueues the tracker sessions this profile holds but this device has never
     * published (spec 2026-11-14, F1).
     *
     * A session connected before its enrollment existed was never enqueued by
     * anything - connect/refresh/disconnect are the only publishers - so the
     * outbox never held it and the periodic flush (which only drains a non-empty
     * outbox) could not find it. This is that missing question, asked once per
     * start against a durable answer.
     *
     * Runs only after a pull that actually ran (see [pullAllNow]), so a fresh
     * device has already ingested the cloud before it offers anything of its
     * own. Nothing is queued for a tracker this profile never connected (the
     * same `has…AuthToPublish` gate the bulk push uses), so a blank cannot be
     * seeded over a live session; a deliberate disconnect travels as its own
     * tombstone and is due again because its blob changed.
     */
    private suspend fun backfillUnpublishedTrackerAuth(context: Context) {
        // Every exit records its own verdict (spec 2026-11-14, F1). This is the
        // half whose silence a paste could not tell from "nothing to do": three
        // builds of `pending=0 lastPush=never` and no way to say why.
        if (!isSignedIn() || client == null) {
            recordBackfillVerdict(
                context,
                SyncPushDiagnostics.BackfillVerdict(
                    signedIn = isSignedIn(),
                    pullRan = true,
                    scopeActive = true,
                    loopRunning = flushLoopRunning()
                )
            )
            return
        }
        val pid = currentProfileId()
        val enrolled = TrackerAuthBackfill.entries(context)
        if (!PushScopeRules.scopeStillActive(pid, currentProfileId())) {
            recordBackfillVerdict(
                context,
                SyncPushDiagnostics.BackfillVerdict(
                    signedIn = true,
                    pullRan = true,
                    scopeActive = false,
                    loopRunning = flushLoopRunning()
                )
            )
            return
        }
        val lastPublished = enrolled.associate { entry ->
            entry.prefKey to lastPublishedTrackerAuth(context, scopedKey(entry.prefKey, pid))
        }
        val due = TrackerAuthBackfillRules.due(enrolled, lastPublished)
        val queued = mutableSetOf<String>()
        due.forEach { prefKey ->
            val payload = TrackerAuthBackfill.blob(context, prefKey) ?: return@forEach
            enqueuePrefs(context, prefKey, payload, pid)
            queued += prefKey
        }
        // One verdict per ENROLLED key, not just the entries that exist: a tracker
        // this device holds no copy of at all is the answer to half the field
        // reports, and an absent key would otherwise read the same as one the
        // gate filtered out. `localSession` is "this device holds it", so a
        // session PULLED from the TV shows as a local copy with the gate shut -
        // a correct "nothing due", not a broken backfill (spec §4).
        recordBackfillVerdict(
            context,
            SyncPushDiagnostics.BackfillVerdict(
                signedIn = true,
                pullRan = true,
                scopeActive = true,
                loopRunning = flushLoopRunning(),
                keys = TrackerAuthBackfill.enrolledKeys().map { prefKey ->
                    val entry = enrolled.firstOrNull { it.prefKey == prefKey }
                    val marker = lastPublished[prefKey]
                    SyncPushDiagnostics.KeyVerdict(
                        key = prefKey.removeSuffix("_auth"),
                        localSession = entry != null,
                        gateOpen = entry?.hasSomethingToPublish == true,
                        marker = when {
                            marker == null -> SyncPushDiagnostics.Marker.ABSENT
                            entry != null && entry.fingerprint == marker -> SyncPushDiagnostics.Marker.MATCH
                            else -> SyncPushDiagnostics.Marker.MISMATCH
                        },
                        due = prefKey in due,
                        queued = prefKey in queued
                    )
                }
            )
        )
    }

    // ── The automatic push's own diagnostics (spec 2026-11-14, F1/F2/F3) ──

    /** True while the one-minute flush loop is running in THIS process. */
    private fun flushLoopRunning(): Boolean = periodicFlushJob?.isActive == true

    /**
     * Records one backfill verdict: the detailed line to the paste's recent
     * events, and the panel's summary - with its timestamp - to the sync layer's
     * own prefs, so both survive a force-stop. Diagnostic only: nothing here
     * decides whether anything is queued; the caller has already done that.
     */
    private fun recordBackfillVerdict(context: Context, verdict: SyncPushDiagnostics.BackfillVerdict) {
        CrashReporter.recordEvent("sync", SyncPushDiagnostics.backfillLine(verdict))
        // The spec's single most useful line: a backfill that queues rows into an
        // outbox nothing is draining looks exactly like a backfill that found
        // nothing due, unless this is said.
        if (!verdict.loopRunning) {
            CrashReporter.recordEvent("sync", SyncPushDiagnostics.pullEndLoopLine(false))
        }
        runCatching {
            syncPrefs(context).edit()
                .putString(SyncPushDiagnostics.PREFS_BACKFILL, SyncPushDiagnostics.backfillSummary(verdict))
                .putLong(SyncPushDiagnostics.PREFS_BACKFILL_AT, System.currentTimeMillis())
                .apply()
        }
    }

    /** A backfill that threw: the class only, never the message. */
    private fun recordBackfillFailure(context: Context, error: Throwable) {
        recordBackfillVerdict(
            context,
            SyncPushDiagnostics.BackfillVerdict(
                signedIn = true,
                pullRan = true,
                scopeActive = true,
                loopRunning = flushLoopRunning(),
                failureClass = error::class.java.simpleName
            )
        )
    }

    private fun recordFlushLoopStarted(context: Context) {
        runCatching {
            val prefs = syncPrefs(context)
            // A stored "alive" that this process has not started yet means the
            // last loop ended with its process - the one exit no code observes,
            // and the difference between "never runs" and "ran and stopped".
            if (prefs.getString(SyncPushDiagnostics.PREFS_LOOP_STATE, null) == SyncPushDiagnostics.LOOP_ALIVE) {
                prefs.edit()
                    .putString(SyncPushDiagnostics.PREFS_LOOP_EXIT, SyncPushDiagnostics.LOOP_PROCESS_END)
                    .putLong(SyncPushDiagnostics.PREFS_LOOP_EXIT_AT, System.currentTimeMillis())
                    .apply()
            }
            prefs.edit()
                .putString(SyncPushDiagnostics.PREFS_LOOP_STATE, SyncPushDiagnostics.LOOP_ALIVE)
                .putLong(SyncPushDiagnostics.PREFS_LOOP_ALIVE_AT, System.currentTimeMillis())
                .apply()
            CrashReporter.recordEvent("sync", "flush loop: started")
        }
    }

    /** The loop's heartbeat, once per wake. Durable: the next process reads it. */
    private fun recordFlushLoopAlive(context: Context) {
        runCatching {
            syncPrefs(context).edit()
                .putString(SyncPushDiagnostics.PREFS_LOOP_STATE, SyncPushDiagnostics.LOOP_ALIVE)
                .putLong(SyncPushDiagnostics.PREFS_LOOP_ALIVE_AT, System.currentTimeMillis())
                .apply()
        }
    }

    private fun recordFlushLoopExited(context: Context, state: String) {
        runCatching {
            syncPrefs(context).edit()
                .putString(SyncPushDiagnostics.PREFS_LOOP_STATE, state)
                .putString(SyncPushDiagnostics.PREFS_LOOP_EXIT, state)
                .putLong(SyncPushDiagnostics.PREFS_LOOP_EXIT_AT, System.currentTimeMillis())
                .apply()
            CrashReporter.recordEvent(
                "sync",
                "flush loop: exited — ${SyncPushDiagnostics.loopExitLabel(state)}"
            )
        }
    }

    /**
     * The enqueue-time flush arm, counted rather than logged: it fires on every
     * write burst, so a recent-events line per arm would bury the verdicts it is
     * meant to support. The count and stamp are durable and show in the panel.
     */
    private fun recordFlushScheduled(context: Context) {
        runCatching {
            val prefs = syncPrefs(context)
            prefs.edit()
                .putLong(SyncPushDiagnostics.PREFS_SCHEDULE_AT, System.currentTimeMillis())
                .putInt(
                    SyncPushDiagnostics.PREFS_SCHEDULE_COUNT,
                    prefs.getInt(SyncPushDiagnostics.PREFS_SCHEDULE_COUNT, 0) + 1
                )
                .apply()
        }
    }

    /**
     * The sync-health panel's backfill line, durable across a force-stop: the
     * last verdict plus how long ago it was produced.
     */
    fun backfillDiagnostics(context: Context): String {
        val prefs = syncPrefs(context)
        val summary = prefs.getString(SyncPushDiagnostics.PREFS_BACKFILL, null) ?: return "not run yet"
        val at = prefs.getLong(SyncPushDiagnostics.PREFS_BACKFILL_AT, 0L)
        return "$summary · ${SyncPushDiagnostics.ago(at, System.currentTimeMillis())}"
    }

    /**
     * The sync-health panel's flush-loop line. The live Job is authoritative
     * while this process runs it; otherwise the durable state says whether it
     * was signed out, cancelled, ended with its process, or never started.
     */
    fun flushLoopDiagnostics(context: Context): String {
        val prefs = syncPrefs(context)
        return SyncPushDiagnostics.loopLine(
            stateToken = SyncPushDiagnostics.loopStateToken(
                alive = flushLoopRunning(),
                storedState = prefs.getString(SyncPushDiagnostics.PREFS_LOOP_STATE, null)
            ),
            lastAliveAtMs = prefs.getLong(SyncPushDiagnostics.PREFS_LOOP_ALIVE_AT, 0L),
            lastFlushAtMs = prefs.getLong(SyncPushDiagnostics.PREFS_FLUSH_AT, 0L),
            lastUploaded = prefs.getInt(SyncPushDiagnostics.PREFS_FLUSH_UPLOADED, 0),
            lastAttempted = prefs.getInt(SyncPushDiagnostics.PREFS_FLUSH_ATTEMPTED, 0),
            nowMs = System.currentTimeMillis()
        )
    }

    /** Manual "Sync now" from Settings. */
    fun syncNow(context: Context) {
        if (!isSignedIn()) return
        scope.launch {
            flushOutbox()
            // PULL first, then push — same awaited contract as signIn() and
            // forceFullResync(). The old "push, then pull" pair also raced
            // each other (both were fire-and-forget Jobs): this device
            // re-seeded the cloud with its own local blobs before it had
            // ingested the other device's, which is exactly how an unset
            // Simkl session overwrote a live one.
            pullAllNow(context)
            pushAllNow(context)
        }
    }

    /**
     * Pending upload rows for the diagnostics report ("table:key"). Values
     * are the scoped cloud keys, so a row that keeps failing can be matched
     * against the cloud table by hand.
     */
    fun pendingOutboxSummary(limit: Int = 10): List<String> =
        outbox.snapshot().take(limit).map { item -> "${item.table}:${item.key}" }

    /**
     * "Force full resync" from the sync-health panel: ONE awaited
     * flush → pull → push pass, so the panel reports the result of a single
     * attempt instead of three racing fire-and-forget jobs. [isSyncing] stays
     * true for the duration so the button can disable itself.
     *
     * [onResult] answers with one line for the press, because the panel had no
     * way to tell a finished resync from a failed one: a failure was recorded as
     * a non-fatal and logged, the flag reset, and the button quietly returned to
     * its idle label. Everything here is reported through it, including the two
     * silent early returns (signed out, already running) - a press that did
     * nothing is a press that must say so. Copy is fixed here rather than at the
     * two call sites so TV and phone cannot describe the same run differently;
     * every line starts with [RESYNC_DONE], [RESYNC_FAILED] or [RESYNC_SKIPPED],
     * which is what the caller colours on.
     */
    fun forceFullResync(
        context: Context,
        onResult: (String) -> Unit = {}
    ): kotlinx.coroutines.Job = scope.launch {
        if (client == null || !isSignedIn()) {
            onResult(RESYNC_SKIPPED)
            return@launch
        }
        if (_isSyncing.value) {
            onResult(RESYNC_ALREADY_RUNNING)
            return@launch
        }
        _isSyncing.value = true
        // The timestamps are how a run answers "did anything actually happen".
        // pullAllNow/pushAllNow stamp them only when at least one table answered
        // (see their own kdocs), so a pass in which every read and write failed
        // leaves them where they were - which is exactly the failure the panel
        // used to report as success.
        val syncedBefore = _lastSyncAtMs.value
        try {
            // A full resync means "read everything again", so the cursors are
            // dropped first (perf spec 2026-11-22, item 9). Ordinary syncs keep
            // theirs.
            clearPullWatermarks(context)
            flushOutbox()
            pullAllNow(context)
            pushAllNow(context)
            Log.i(TAG, "force full resync complete")
            onResult(
                if (_lastSyncAtMs.value != syncedBefore) RESYNC_DONE
                else RESYNC_NOTHING_ANSWERED
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            CrashReporter.recordNonFatal(t, mapOf("source" to "force_full_resync"))
            Log.w(TAG, "force full resync failed: ${Redaction.text(t.message)}")
            onResult(
                "$RESYNC_FAILED — ${Redaction.text(t.message).ifBlank { "unknown error" }}"
            )
        } finally {
            _isSyncing.value = false
        }
    }

    /**
     * Catch-up re-pull after sign-in/restore. The initial pull races flaky
     * TV networks; a silent failure left a fresh device empty with no retry.
     * One delayed, idempotent re-run (merge is remote-vs-local updatedAt)
     * repairs that window without a visible cost in the success case.
     */
    @Volatile
    private var backgroundPullStarted = false

    private fun ensureBackgroundPull(context: Context) {
        if (backgroundPullStarted) return
        backgroundPullStarted = true
        scope.launch {
            delay(8_000L)
            if (isSignedIn()) {
                runCatchingCancellable { pullAllNow(context) }
                    .onFailure { Log.w(TAG, "catch-up pull failed: ${Redaction.text(it.message)}") }
            }
        }
    }

    // ── Realtime ────────────────────────────────────────────────────

    /**
     * One table's realtime channel plus the coroutine collecting its
     * postgres-change flow. Channels are never reused across joins: the
     * SDK's teardown() resets a dropped channel's callback manager, so a
     * repaired join needs a fresh channel object (see [subscribeTable]).
     */
    private class RealtimeSubscription(
        val table: String,
        val channel: io.github.jan.supabase.realtime.RealtimeChannel,
        val collectorJob: kotlinx.coroutines.Job
    )

    private val realtimeSubscriptions =
        java.util.concurrent.CopyOnWriteArrayList<RealtimeSubscription>()

    /*
     * Rebuild attempts per table since its last HEALTHY join.
     *
     * Realtime can be switched off server-side per table (the tables must be
     * added to the `supabase_realtime` publication). When they are not, the
     * join is rejected with a `system` error and supabase-kt leaves the
     * channel UNSUBSCRIBED forever - which this class' health watcher would
     * read as "dead channel, rebuild", re-joining every 15s and logging an
     * ERROR each time, indefinitely. The counter lets a genuinely
     * misconfigured deployment stop churning and say so once instead.
     */
    private val realtimeRebuildAttempts =
        java.util.concurrent.ConcurrentHashMap<String, Int>()

    // Serializes start/stop so two auth paths that fire near-simultaneously
    // (session restore racing a manual sign-in) can't both pass the
    // "already subscribed?" check and create DUPLICATE channels — which
    // doubled every remote-change event and leaked a websocket.
    private val realtimeMutex = Mutex()

    /**
     * The health watcher's job, so a re-join can replace it instead of leaving a
     * second watcher looping over the same table list (see [onAppForeground]).
     */
    private var realtimeHealthJob: kotlinx.coroutines.Job? = null

    /**
     * Bumped by every [stopRealtime].
     *
     * A join that queued on [realtimeMutex] before the stop belongs to the
     * session being discarded, and must not track channels after it: that left
     * `realtimeSubscriptions` non-empty while the status read "stopped", and the
     * next non-force join then bailed on its own "already subscribed?" check -
     * realtime silently dead until a force re-join.
     */
    @Volatile
    private var realtimeStopEpoch = 0

    /** True while at least one tracked channel is actually joined. */
    private val realtimeLive: Boolean
        get() = realtimeSubscriptions.any {
            it.channel.status.value ==
                io.github.jan.supabase.realtime.RealtimeChannel.Status.SUBSCRIBED
        }

    /**
     * Subscribes the four tables (once per session). [force] is the foreground
     * re-join (see [onAppForeground]): it first drops the tracked channels that
     * are DEAD, because a list that is non-empty but holds nothing live is
     * exactly the state the plain "already subscribed?" check would skip. A
     * channel that is merely SUBSCRIBING is left alone — tearing that down
     * mid-join would race the SDK — and a healthy join needs nothing.
     *
     * Only tables with NO tracked subscription are joined, in either mode. A
     * table that already has one — the SUBSCRIBING/UNSUBSCRIBING channel the
     * drop above leaves in place, or one a setup that threw halfway left
     * joined — must not get a second channel and collector, because nothing
     * ever cleans those up and every remote change would then be applied
     * twice to the same row.
     */
    private fun startRealtime(force: Boolean = false) {
        val c = client ?: return
        // Batch F: a signed-out process never opens realtime channels. The
        // initial realtime.connect() ordering remains untouched for the
        // SUPPORTED crash path (auth fan-out on an unconnected socket).
        if (!isSignedIn()) {
            _realtimeStatus.value = "stopped"
            _realtimeChannelCount.value = 0
            return
        }
        val epoch = realtimeStopEpoch

        scope.launch {
            realtimeMutex.withLock {
                if (epoch != realtimeStopEpoch) {
                    Log.w(
                        TAG,
                        "realtime: join abandoned, the session stopped while it queued"
                    )
                    return@withLock
                }
                if (!force && realtimeSubscriptions.isNotEmpty()) return@withLock
                if (force) {
                    val dead = realtimeSubscriptions.filter {
                        it.channel.status.value ==
                            io.github.jan.supabase.realtime.RealtimeChannel.Status.UNSUBSCRIBED
                    }
                    if (dead.isNotEmpty()) {
                        Log.w(TAG, "realtime: ${dead.size} dead channel(s); re-joining")
                        dead.forEach { sub ->
                            realtimeSubscriptions.remove(sub)
                            sub.collectorJob.cancel()
                            runCatching { sub.channel.unsubscribe() }
                        }
                    }
                }
                // Read AFTER the drop: a table whose dead channel was just
                // removed has nothing tracking it again and has to re-join,
                // while a healthy or mid-join table keeps the one channel it
                // already has.
                val missing = REALTIME_TABLES.filterNot { table ->
                    realtimeSubscriptions.any { it.table == table }
                }
                if (missing.isEmpty()) return@withLock
                // A fresh sign-in starts with a clean failure budget, so a
                // deployment that has since enabled Realtime recovers. A
                // foreground re-join deliberately KEEPS the budget: a table the
                // server has rejected must not be retried forever (and logged
                // about) just because the app came back, and the health
                // watcher's backoff stays what it was.
                if (!force) realtimeRebuildAttempts.clear()
                try {
                    // One channel per table; the flow must be created BEFORE the
                    // channel subscribes (supabase-kt requirement).
                    missing.forEach { table ->
                        subscribeTable(c, table)
                    }
                    // Subscribing connects the socket on demand (connectOnSubscribe),
                    // so reaching here means realtime really started for this session.
                    com.kennyb1201.kbstream.data.reporting.ProcessStartTrace.noteRealtime()
                    Log.i(
                        TAG,
                        "realtime subscribed to ${missing.size} new table(s); " +
                            "${realtimeSubscriptions.size} tracked"
                    )
                    _realtimeStatus.value = "live"
                    _realtimeChannelCount.value = realtimeSubscriptions.size
                    watchRealtimeHealth()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "realtime setup failed: ${Redaction.text(e.message)}")
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    CrashReporter.recordNonFatal(t, mapOf("source" to "realtime_setup"))
                    Log.e(TAG, "realtime setup crashed: ${Redaction.text(t.message)}")
                }
            }
        }
    }

    /**
     * Creates a fresh channel for [table], registers its postgres-change
     * flow + collector, subscribes, and tracks it.
     *
     * Fresh channels for EVERY join — including repairs. supabase-kt's
     * teardown() (called when a channel closes or errors) resets the
     * channel's callback manager; re-subscribing the same object would
     * re-join the topic but silently STOP dispatching change events to the
     * app's flows. Rebuilding the whole subscription is the only reliable
     * repair.
     */
    private suspend fun subscribeTable(c: SupabaseClient, table: String) {
        val ch = c.channel("kbstream_$table")
        val changeFlow = ch.postgresChangeFlow<io.github.jan.supabase.realtime.PostgresAction>(
            schema = "public"
        ) {
            this.table = table
        }
        val collector = scope.launch {
            changeFlow.collect { action -> onRemoteChange(action) }
        }
        try {
            ch.subscribe(blockUntilSubscribed = false)
        } catch (t: Throwable) {
            // A channel that never joined must not leak its collector.
            collector.cancel()
            throw t
        }
        // The subscribe above suspended; the user may have signed out during
        // it (the mutex serializes the joins, it does not end the session).
        // Track nothing for a signed-out session — a zombie subscription here
        // would make the NEXT sign-in's startRealtime bail on its not-empty
        // check.
        if (!isSignedIn()) {
            collector.cancel()
            runCatching { ch.unsubscribe() }
            return
        }
        realtimeSubscriptions.add(RealtimeSubscription(table, ch, collector))
        _realtimeChannelCount.value = realtimeSubscriptions.size
        _realtimeStatus.value = if (realtimeSubscriptions.any { it.channel.status.value ==
                io.github.jan.supabase.realtime.RealtimeChannel.Status.UNSUBSCRIBED }
        ) "reconnecting" else "live"
    }

    /**
     * THE core flakiness fix. supabase-kt does NOT re-join a channel that
     * dropped: a server kick / join error leaves it in Status.UNSUBSCRIBED
     * forever (the SDK's rejoinChannels only runs after a full WEBSOCKET
     * reconnect), so remote changes on the other device were simply never
     * delivered until this device did a manual pull (restart, Sync now,
     * profile switch). Symptoms matched the reports exactly: "stuff syncs
     * sometimes and other times it doesn't."
     *
     * This watcher detects dead channels and rebuilds those subscriptions
     * (fresh channel + collector, see [subscribeTable]); each repair is
     * followed by a one-shot pull so changes written while the channel was
     * dead are still ingested.
     */
    private fun watchRealtimeHealth() {
        realtimeHealthJob?.cancel()
        realtimeHealthJob = scope.launch {
            while (isSignedIn()) {
                // A hidden app has no UI to keep live, and the foreground hook
                // ([onAppForeground]) re-joins and catches up on return. Ticking
                // here while backgrounded only rebuilds dead channels and
                // re-opens websockets behind a process the viewer cannot see -
                // background wakeups and battery for a watcher whose only
                // consumer is the foreground UI.
                if (!appForegrounded) {
                    delay(REALTIME_BACKGROUND_WAIT_MS)
                    continue
                }
                delay(REALTIME_HEALTH_CHECK_MS)
                val c = client ?: break
                val subs = realtimeSubscriptions.toList()
                if (subs.isEmpty()) break
                var repaired = false
                for (sub in subs) {
                    if (!isSignedIn()) break

                    val attempts = realtimeRebuildAttempts.getOrDefault(sub.table, 0)
                    if (attempts >= REALTIME_MAX_REBUILD_ATTEMPTS) {
                        // Realtime is not enabled for this table server-side.
                        // Stop re-joining (and stop the per-attempt ERROR spam);
                        // remote changes still arrive via the manual/periodic pull.
                        Log.w(
                            TAG,
                            "realtime ${sub.table}: join rejected $attempts times — " +
                                "giving up; add the table to the supabase_realtime " +
                                "publication to enable live sync"
                        )
                        // Under the mutex like every other write to the tracked
                        // set: a drop racing a force re-join is how a table ends
                        // up with two channels.
                        realtimeMutex.withLock {
                            realtimeSubscriptions.remove(sub)
                            sub.collectorJob.cancel()
                            runCatching { sub.channel.unsubscribe() }
                            _realtimeStatus.value = "unavailable"
                            _realtimeChannelCount.value = realtimeSubscriptions.size
                        }
                        continue
                    }
                    // Only rebuild genuinely DEAD channels. UNSUBSCRIBED is
                    // the terminal state a kicked/errored channel is left in.
                    // SUBSCRIBING/UNSUBSCRIBING are transient in-flight states
                    // — tearing those down mid-join would race the SDK.
                    if (sub.channel.status.value ==
                        io.github.jan.supabase.realtime.RealtimeChannel.Status.UNSUBSCRIBED
                    ) {
                        try {
                            // The rebuild joins a channel, so it takes the SAME
                            // mutex startRealtime does. Without it a foreground
                            // force re-join racing this watcher subscribed the
                            // table twice - two channels and two collectors, so
                            // every remote change was applied twice.
                            repaired = realtimeMutex.withLock {
                                // Re-check under the lock: a force re-join may
                                // have already replaced this channel, and this
                                // snapshot's entry is then stale.
                                val stillTracked =
                                    realtimeSubscriptions.any { it === sub }
                                if (!stillTracked) {
                                    false
                                } else {
                                    realtimeRebuildAttempts[sub.table] = attempts + 1
                                    Log.w(
                                        TAG,
                                        "realtime channel ${sub.channel.topic} is " +
                                            "UNSUBSCRIBED; rebuilding"
                                    )
                                    _realtimeStatus.value = "rebuilding ${sub.table}"
                                    realtimeSubscriptions.remove(sub)
                                    sub.collectorJob.cancel()
                                    subscribeTable(c, sub.table)
                                    _realtimeStatus.value = "live"
                                    _realtimeChannelCount.value =
                                        realtimeSubscriptions.size
                                    true
                                }
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Log.w(TAG, "rebuild ${sub.table} failed: ${Redaction.text(e.message)}")
                        } catch (t: Throwable) {
                            if (t is CancellationException) throw t
                            CrashReporter.recordNonFatal(t, mapOf("source" to "realtime_resubscribe"))
                        }
                    } else {
                        // Healthy join: reset the table's failure budget.
                        realtimeRebuildAttempts.remove(sub.table)
                    }
                }
                if (repaired) {
                    if (PlaybackPresence.isActive) {
                        // F10: no pull/history apply during playback; repair on exit.
                        pendingPullOnExit.set(true)
                    } else {
                        appContextRef?.get()?.let { ctx ->
                            runCatching { pullAll(ctx) }
                                .onFailure {
                                    Log.w(TAG, "post-rebuild pull failed: ${Redaction.text(it.message)}")
                                }
                        }
                    }
                }
            }
        }
    }

    private fun onRemoteChange(action: io.github.jan.supabase.realtime.PostgresAction) {
        // Remote rows arrive as JSON records; apply via the same merge rules.
        scope.launch {
            try {
                // A DELETE carries its old row (and, with REPLICA IDENTITY
                // FULL, only the key columns): it is handled BEFORE the payload
                // is required, because a tombstone has none (spec 2026-12-11,
                // F5 - it used to be dropped entirely).
                val isDelete =
                    action is io.github.jan.supabase.realtime.PostgresAction.Delete
                val record = when (action) {
                    is io.github.jan.supabase.realtime.PostgresAction.Update ->
                        action.record as? JsonObject ?: return@launch
                    is io.github.jan.supabase.realtime.PostgresAction.Insert ->
                        action.record as? JsonObject ?: return@launch
                    is io.github.jan.supabase.realtime.PostgresAction.Delete ->
                        action.oldRecord as? JsonObject ?: return@launch
                    else -> return@launch
                }
                val table = when {
                    record["item_id"] != null -> TABLE_HISTORY
                    record["item_key"] != null -> TABLE_WATCHED
                    record[KEY_OVERRIDES] != null -> TABLE_OVERRIDES
                    else -> TABLE_PREFS
                }
                if (isDelete) {
                    // Only the prefs table owns a row THIS device may have
                    // written (a token store, a blob). History/watched/override
                    // deletes still have no local meaning: their rows are
                    // re-pushed from the local merge, which is the tombstone
                    // path those tables already use.
                    if (table == TABLE_PREFS) {
                        val context = appContextRef?.get() ?: return@launch
                        val deletedKey = record["pref_key"]?.jsonPrimitive?.content
                            ?: return@launch
                        val deletedOwner = SyncKeys.scopeOf(deletedKey)
                        val known = ProfileManager.profiles.value
                            .mapTo(mutableSetOf()) { it.id }
                        val gone = ProfileManager.deletedIds(context)
                        if (!RealtimePrefRules.ownerAllowed(deletedOwner, known, gone)) {
                            Log.i(TAG, "realtime prefs delete dropped (owner)")
                            return@launch
                        }
                        PrefsPayloadApplier.applyDeletionForProfile(
                            context,
                            deletedOwner,
                            unscopedKey(deletedKey)
                        )
                        _lastSyncAtMs.value = System.currentTimeMillis()
                        Log.i(TAG, "realtime prefs delete applied")
                    }
                    return@launch
                }
                val payload = record["payload"]?.jsonObject ?: return@launch

                // Reuse the pull merge for a single row by decoding through the DTO.
                val row = json.decodeFromJsonElement(SyncRowDto.serializer(), record)
                // F10: history/watched applies write Room and can wake the CW
                // merge. While a player session is alive they wait, coalesced
                // by table+key, newest-wins; an overflow drops the queue and
                // plans one full pull on exit instead.
                if (SyncPlaybackHold.shouldHoldRemoteApply(PlaybackPresence.isActive) &&
                    (table == TABLE_HISTORY || table == TABLE_WATCHED)
                ) {
                    val entryKey = if (table == TABLE_HISTORY) row.itemId else row.itemKey
                    if (entryKey != null) {
                        if (!remoteChangeQueue.offer(
                                RemoteChangeQueue.Entry(table, entryKey, record)
                            )
                        ) {
                            pendingPullOnExit.set(true)
                        }
                        playbackHeldRemoteApplies.incrementAndGet()
                        return@launch
                    }
                }
                when (table) {
                    TABLE_HISTORY -> applyHistoryRow(row)
                    TABLE_WATCHED -> applyWatchedRow(row)
                    TABLE_OVERRIDES -> applyImageOverrideRow(row)
                    TABLE_PREFS -> {
                        val context = appContextRef?.get() ?: return@launch
                        val storedKey = row.prefKey ?: return@launch
                        // The row names its profile in its own key, and that is
                        // the ONLY thing that picks the store here (never the
                        // active profile): a non-active profile's blob is
                        // applied to ITS store — ready for the next switch,
                        // exactly as the cold-start pull used to leave it — and
                        // can never reach the profile on screen. Dropping it
                        // (the old storedKeyApplies pin) is what made a guest
                        // profile's change wait for a restart.
                        // F5 (release blocker spec 2026-12-11): the owner is
                        // captured ONCE, here, and validated before anything
                        // is written. A row for a profile this device does not
                        // have - or one it knows is DELETED - used to recreate
                        // that profile's namespace (token stores included); the
                        // history path already had this guard, and now the prefs
                        // path shares it.
                        val owner = SyncKeys.scopeOf(storedKey)
                        if (owner != null) {
                            val known = ProfileManager.profiles.value
                                .mapTo(mutableSetOf()) { it.id }
                            val gone = ProfileManager.deletedIds(context)
                            if (!RealtimePrefRules.ownerAllowed(owner, known, gone)) {
                                // Count, never the payload: a paste has to say a
                                // row was refused without naming its contents.
                                Log.i(
                                    TAG,
                                    "realtime prefs row dropped (owner ${if (owner in gone) "deleted" else "unknown"})"
                                )
                                return@launch
                            }
                            PrefsPayloadApplier.applyForProfile(
                                context, owner, unscopedKey(storedKey), row.payload
                            )
                        } else if (storedKeyApplies(storedKey)) {
                            // Legacy unscoped row, or the account-wide profiles
                            // blob: no profile key to resolve, so the old rule
                            // stands.
                            PrefsPayloadApplier.applyForProfile(
                                context, null, unscopedKey(storedKey), row.payload
                            )
                        }
                    }
                }
                _lastSyncAtMs.value = System.currentTimeMillis()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "onRemoteChange failed: ${Redaction.text(e.message)}")
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                CrashReporter.recordNonFatal(t, mapOf("source" to "remote_change"))
                Log.e(TAG, "onRemoteChange crashed: ${Redaction.text(t.message)}")
            }
        }
    }

    /**
     * Runs [block] against the history database of the profile [storedKey]
     * NAMES: the ACTIVE profile's shared instance when that is the one, or a
     * one-shot handle on the owning profile's own file otherwise (see
     * [WatchHistoryDatabase.openForProfile] — the precedent
     * PlaybackHistoryWriter's redirect branch and the poison sweep follow).
     * [block]'s second argument says whether the profile is the active one,
     * which is what gates the live side effects (cache invalidation, the
     * override mirror).
     *
     * The target comes from the KEY, never from the active profile. That is what
     * keeps a sibling profile's realtime row out of the profile on screen, and
     * what lets it land in its own store instead of being dropped — the change
     * that used to only show up after a restart (the cold-start pull activated
     * that profile and applied it).
     *
     * A legacy unscoped row keeps the old rule: it applies only while the device
     * has no profile at all, because there is no profile store it could belong to.
     */
    /** Watches playback sessions so held sync work lands exactly once on exit. */
    private fun observePlaybackForSync() {
        if (playbackObserverStarted) return
        playbackObserverStarted = true
        scope.launch {
            var wasActive = false
            PlaybackPresence.active.collect { active ->
                if (active) {
                    if (!wasActive || playbackHoldStartedAtMs <= 0L) {
                        playbackHoldStartedAtMs = System.currentTimeMillis()
                    }
                    wasActive = true
                } else if (wasActive) {
                    wasActive = false
                    onPlaybackEnded()
                }
            }
        }
    }

    /** Applies the deferred outbox flush and queued realtime rows after playback. */
    private fun onPlaybackEnded() {
        playbackHoldStartedAtMs = 0L
        playbackHeldSinceMs = 0L
        playbackCapFlushJob?.cancel()
        playbackCapFlushJob = null
        val ctx = appContextRef?.get() ?: return
        if (!isSignedIn()) {
            remoteChangeQueue.clear()
            pendingPullOnExit.set(false)
            return
        }
        scope.launch {
            runCatchingCancellable {
                if (pendingPullOnExit.getAndSet(false)) {
                    remoteChangeQueue.clear()
                    pullAllNow(ctx)
                } else {
                    applyQueuedRemoteChanges(ctx)
                }
            }.onFailure {
                Log.w(TAG, "post-playback sync failed: ${Redaction.text(it.message)}")
            }
        }
        scheduleFlush()
    }

    /** One coalesced flush at the hold cap so a long film is never a sync blackout. */
    private fun ensurePlaybackCapFlush() {
        if (playbackCapFlushJob?.isActive == true) return
        val startedAt = playbackHoldStartedAtMs
        if (startedAt <= 0L) return
        playbackCapFlushJob = scope.launch {
            val remaining =
                SyncPlaybackHold.FLUSH_HOLD_CAP_MS - (System.currentTimeMillis() - startedAt)
            if (remaining > 0L) delay(remaining)
            if (isSignedIn() && PlaybackPresence.isActive &&
                playbackHoldStartedAtMs == startedAt
            ) {
                runCatchingCancellable { flushOutbox() }
            }
        }
    }

    /**
     * Applies realtime history/watched rows queued during playback, in arrival
     * order. Re-validates sign-in, profile existence and deleted profiles at
     * apply time; a sign-out or profile deletion drops the row instead of
     * resurrecting it.
     */
    private suspend fun applyQueuedRemoteChanges(context: Context) {
        val entries = remoteChangeQueue.drain()
        if (entries.isEmpty() || !isSignedIn()) return
        val known = ProfileManager.profileIds(context)
        val gone = ProfileManager.deletedIds(context)
        var applied = 0
        for (entry in entries) {
            if (!isSignedIn()) break
            val owner = SyncKeys.scopeOf(entry.key)
            if (owner != null && (owner in gone || owner !in known)) continue
            val row = runCatching {
                json.decodeFromJsonElement(SyncRowDto.serializer(), entry.record)
            }.getOrNull() ?: continue
            when (entry.table) {
                TABLE_HISTORY -> applyHistoryRow(row)
                TABLE_WATCHED -> applyWatchedRow(row)
            }
            applied += 1
        }
        if (applied > 0) {
            _lastSyncAtMs.value = System.currentTimeMillis()
            Log.i(TAG, "realtime queued rows applied after playback: $applied")
        }
    }

    /** Paste line: held flush count/age and queued realtime rows. */
    fun playbackHoldDiagnosticsLine(): String {
        val now = System.currentTimeMillis()
        val ageMs = if (PlaybackPresence.isActive && playbackHeldSinceMs > 0L) {
            (now - playbackHeldSinceMs).coerceAtLeast(0L)
        } else {
            0L
        }
        return "sync hold: flushHeld=${playbackHeldFlushes.get()} holdAgeMs=$ageMs " +
            "remoteHeld=${playbackHeldRemoteApplies.get()} queued=${remoteChangeQueue.size} " +
            "pullOnExit=${pendingPullOnExit.get()}"
    }

    private suspend fun withOwningProfileDb(
        context: Context,
        storedKey: String,
        block: suspend (WatchHistoryDatabase, Boolean) -> Unit
    ) {
        val owner = SyncKeys.scopeOf(storedKey)
        if (owner == null) {
            // The legacy unscoped row gets the SAME pin as the scoped branch
            // below, and for the same reason: the profile is read to decide
            // whether the row applies at all, and then the database is
            // resolved - two steps with a suspension and a switch possible in
            // between. Checking only before the resolve filed the row under
            // whatever profile had become active by the time the DB opened,
            // which is the defect the scoped branch's own re-check exists to
            // prevent (`owner` is derived from the key there, so that branch
            // cannot be aimed at the wrong profile - this one has to re-ask).
            val active = currentProfileId()
            if (!storedKeyMatchesProfile(storedKey, active)) return
            val db = WatchHistoryDatabase.getInstanceScoped(context)
            if (currentProfileId() != active) return
            block(db, true)
            return
        }
        val active = currentProfileId()
        if (owner == active) {
            // Pin the profile for the whole apply: filter the row against THIS
            // profile, resolve the DB, then drop the row if a switch landed in
            // between. Resolving the DB first and filtering after could file the
            // departing profile's row under the new profile's database.
            val db = WatchHistoryDatabase.getInstanceScoped(context)
            if (currentProfileId() != active) return
            block(db, true)
            return
        }
        // A row scoped to a profile this device does not have (deleted here,
        // or never pulled) must NOT be applied. openForProfile() would have Room
        // CREATE that profile's history database on the spot, so every such row
        // resurrected an orphan file that nothing enumerates or cleans up.
        if (owner !in ProfileManager.profileIds(context)) return
        // Another profile's row: its own file, opened and closed by us, so the
        // active instance's bookkeeping is left untouched (see
        // [WatchHistoryDatabase.openForProfile]).
        val oneShot = WatchHistoryDatabase.openForProfile(context, owner)
        try {
            block(oneShot, false)
        } finally {
            runCatching { oneShot.close() }
        }
    }

    private suspend fun applyHistoryRow(row: SyncRowDto) {
        val context = appContextRef?.get() ?: return
        val remote = row.payload
        val remoteUpdated = remote["updatedAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        val storedId = row.itemId ?: return
        withOwningProfileDb(context, storedId) { db, live ->
            val id = unscopedKey(storedId)

            val local = db.watchHistoryDao().getById(id)

            // A realtime tombstone deletes the local row, exactly like the pull
            // path. It arrives as an INSERT/UPDATE (a delete is a payload now), so
            // this is the same single-row apply a live row takes (see
            // HistoryTombstoneRules).
            val deletedAt = HistoryTombstoneRules.deletedAt(remote)
            if (deletedAt != null) {
                if (local != null &&
                    HistoryTombstoneRules.tombstoneWins(deletedAt, local.updatedAt)
                ) {
                    db.watchHistoryDao().deleteAnyById(id)
                    if (live) WatchedStatusRepository.invalidateAllCaches()
                }
                // A tombstone is a REMOVAL event for ownership too: the profile
                // that scoped this row no longer claims the title, so the
                // realtime channel must purge it exactly as the pull does
                // (spec §5.3). Before, realtime recorded no owners at all.
                SyncKeys.scopeOf(storedId)?.let { scopedProfile ->
                    com.kennyb1201.kbstream.data.history.TitleProfileOwnership
                        .removeOwner(
                            context = context,
                            type = remote.str("type"),
                            title = remote.str("name"),
                            profileId = scopedProfile
                        )
                }
                return@withOwningProfileDb
            }

            // A delete this device has QUEUED (and not yet flushed) outranks
            // this still-live cloud copy, exactly as it does on the pull path
            // ([pullHistory]'s own guard). The live channel used to skip that
            // check: a row the viewer had just removed came back the moment a
            // sibling - or this device's own earlier copy - re-published it,
            // and the queued tombstone then only removed the cloud copy, so the
            // row survived locally for good. Applying the queued delete locally
            // instead is what keeps a removal final across both channels.
            val pendingTombstone = outbox.pending(TABLE_HISTORY, "item_id", storedId)
                ?.takeIf { HistoryTombstoneRules.isTombstone(it.payload) }
            if (pendingTombstone != null) {
                val pendingDeletedAt = HistoryTombstoneRules.deletedAt(pendingTombstone.payload)
                if (local != null &&
                    pendingDeletedAt != null &&
                    HistoryTombstoneRules.tombstoneWins(pendingDeletedAt, local.updatedAt)
                ) {
                    db.watchHistoryDao().deleteAnyById(id)
                    if (live) WatchedStatusRepository.invalidateAllCaches()
                }
                return@withOwningProfileDb
            }

            val localUpdated = local?.updatedAt ?: 0L
            if (historyRemoteWins(
                    remoteUpdated = remoteUpdated,
                    remoteToken = HistoryTombstoneRules.mergeToken(remote),
                    localUpdated = localUpdated,
                    localToken = local?.let { HistoryTombstoneRules.mergeToken(HistoryRowRules.payload(it)) }
                )
            ) {
                db.watchHistoryDao().upsert(
                    WatchHistoryEntity(
                        id = id,
                        parentId = remote.str("parentId") ?: "",
                        type = remote.str("type") ?: "movie",
                        name = remote.str("name") ?: "",
                        episodeTitle = remote.str("episodeTitle"),
                        overview = remote.str("overview"),
                        clearLogo = remote.str("clearLogo"),
                        backdropUrl = remote.str("backdropUrl"),
                        totalEpisodesInSeason = remote.lng("totalEpisodesInSeason")?.toInt(),
                        poster = remote.str("poster"),
                        streamUrl = remote.str("streamUrl"),
                        season = remote.lng("season")?.toInt(),
                        episode = remote.lng("episode")?.toInt(),
                        episodeStreamId = remote.str("episodeStreamId"),
                        positionMs = remote.lng("positionMs") ?: 0L,
                        durationMs = remote.lng("durationMs") ?: 0L,
                        updatedAt = remoteUpdated,
                        isCompleted = remote.bool("isCompleted"),
                        completedAt = remote.lng("completedAt"),
                        markedWatched = remote.markedWatchedRow()
                    )
                )
                // Attribute the title to the profile that scoped this row, on
                // the same recency rule the pull uses: realtime used to record
                // no owners at all, so a title discovered on this channel was
                // attributed only on the next full pull (spec C10/D4).
                SyncKeys.scopeOf(storedId)?.let { scopedProfile ->
                    com.kennyb1201.kbstream.data.history.TitleProfileOwnership
                        .record(
                            context = context,
                            type = remote.str("type"),
                            title = remote.str("name"),
                            profileId = scopedProfile,
                            atMs = remoteUpdated
                        )
                }
                if (live) WatchedStatusRepository.invalidateAllCaches()
            }
        }
    }

    /**
     * Applies one remote poster/backdrop override.
     *
     * Unlike the history and watched merges this one has no local clock to
     * compare against - `image_overrides` is one row per surface, replaced in
     * place, and it carries no `updatedAt` (the local DAO and entity are
     * deliberately untouched by this feature). So the rule is the outcome the
     * other tables' last-write-wins produces, read from the other side: the
     * cloud row is the newest write unless this device has one queued for the
     * same key, and a row that differs from the local copy is applied. A row
     * that DOESN'T differ is a no-op, which is what keeps the two devices from
     * echoing each other's write back and forth forever.
     */
    private suspend fun applyImageOverrideRow(row: SyncRowDto) {
        val context = appContextRef?.get() ?: return
        val storedKey = row.overrideKey ?: return
        val key = unscopedKey(storedKey)
        val remote = row.payload
        val remoteUpdated = ImageOverrideRowRules.updatedAt(remote)

        withOwningProfileDb(context, storedKey) { db, live ->
            // A write this device has queued for the same key is the newer one when
            // its stamp is not older - the same test pullHistory applies to a
            // pending tombstone, so a slow flush cannot be walked back by a pull
            // that raced it.
            val queued = outbox.pending(TABLE_OVERRIDES, KEY_OVERRIDES, storedKey)
            if (queued != null && ImageOverrideRowRules.updatedAt(queued.payload) >= remoteUpdated) {
                return@withOwningProfileDb
            }

            val dao = db.imageOverrideDao()
            val local = dao.getByKey(key)

            val deletedAt = ImageOverrideRowRules.deletedAt(remote)
            if (deletedAt != null) {
                // A reset is a tombstone, not a delete: a row deleted only on the
                // device that asked for it is invisible to this one, which would
                // keep drawing the still the viewer just rejected.
                if (local != null) dao.clear(local.tmdbId, local.type, local.screen)
            } else {
                val entity = ImageOverrideRowRules.entity(key, remote) ?: return@withOwningProfileDb
                if (local?.imagePath == entity.imagePath &&
                    local?.source == entity.source &&
                    local?.remoteUrl == entity.remoteUrl
                ) return@withOwningProfileDb
                dao.set(entity)
            }
            // Republish the in-memory mirror the surfaces read, so the choice
            // appears live instead of after the screen is rebuilt. The mirror is
            // the ON-SCREEN profile's; a sibling profile's row is picked up when
            // that profile is next activated.
            if (live) ImageOverrides.refresh(context)
        }
    }

    private suspend fun applyWatchedRow(row: SyncRowDto) {
        val context = appContextRef?.get() ?: return
        val remote = row.payload
        val remoteUpdated = remote["updatedAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: return
        val storedKey = row.itemKey ?: return
        val key = unscopedKey(storedKey)

        withOwningProfileDb(context, storedKey) { db, live ->
            val local = db.watchedStatusDao().getByKeys(listOf(key)).firstOrNull()
            val localUpdated = local?.updatedAt ?: 0L
            // Same merge rule as the pull path — one place decides which badge
            // flags a remote row carries, so the live channel can no longer land a
            // row that erased the eye badge (see [watchedMarkerRow]).
            watchedMarkerRow(key, remote, localUpdated)?.let { merged ->
                db.watchedStatusDao().upsertAll(listOf(merged))
                if (live) WatchedStatusRepository.invalidateAllCaches()
            }
        }
    }

    private fun stopRealtime() {
        // The epoch FIRST, so a join queued behind the mutex abandons instead of
        // tracking channels this call is about to leave behind.
        realtimeStopEpoch++
        val subs = realtimeSubscriptions.toList()
        realtimeSubscriptions.clear()
        realtimeHealthJob?.cancel()
        realtimeHealthJob = null
        _realtimeStatus.value = "stopped"
        _realtimeChannelCount.value = 0
        scope.launch {
            realtimeMutex.withLock {
                subs.forEach { sub ->
                    runCatching { sub.collectorJob.cancel() }
                    runCatching { sub.channel.unsubscribe() }
                }
            }
        }
    }

    /**
     * Pauses the realtime socket while the process is backgrounded (Batch F,
     * fifth sweep): no heartbeat, no reconnect churn behind a UI nobody can
     * see. Channels are dropped from the SDK too, so the foreground hook's
     * force re-join builds fresh ones, and the foreground pull catches up any
     * changes made while the socket was closed. Only a signed-in session has a
     * socket to pause.
     */
    private fun pauseRealtimeForBackground() {
        val c = client ?: return
        if (!SyncRealtimeGate.pauseForBackground(isSignedIn(), appForegrounded)) return
        realtimeStopEpoch++
        val subs = realtimeSubscriptions.toList()
        realtimeSubscriptions.clear()
        realtimeHealthJob?.cancel()
        realtimeHealthJob = null
        _realtimeStatus.value = "stopped"
        _realtimeChannelCount.value = 0
        scope.launch {
            realtimeMutex.withLock {
                runCatching { c.realtime.disconnect() }
                subs.forEach { sub ->
                    runCatching { sub.collectorJob.cancel() }
                    runCatching { c.realtime.removeChannel(sub.channel) }
                }
            }
        }
    }

    /**
     * Process-foreground hook for [onAppForeground], registered with the
     * Application at [init].
     *
     * Process-scoped on purpose, and it reuses the kids guard's transition rule
     * rather than counting started Activities again: the app has one Activity per
     * player engine as well as MainActivity, so "the app came back" is the count
     * rising off zero, not any single Activity's onStart.
     */
    private var foregroundCallbacksRegistered = false

    /**
     * True while the PROCESS is foregrounded (the started-Activity count is
     * above zero). Written by the Application's lifecycle callbacks on the main
     * thread and read by the health watcher on [scope], hence @Volatile.
     */
    @Volatile
    private var appForegrounded = false

    private fun registerForegroundCallbacks(context: Context) {
        if (foregroundCallbacksRegistered) return
        val application =
            (context.applicationContext as? android.app.Application) ?: return
        foregroundCallbacksRegistered = true
        var startedActivities = 0
        application.registerActivityLifecycleCallbacks(
            object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: android.app.Activity) {
                    val previous = startedActivities
                    startedActivities += 1
                    if (
                        KidsTimeGuard.foregroundTransition(previous, startedActivities) ==
                        KidsTimeGuard.ForegroundTransition.FOREGROUNDED
                    ) {
                        appForegrounded = true
                        onAppForeground(activity.applicationContext)
                    }
                }

                override fun onActivityStopped(activity: android.app.Activity) {
                    val previous = startedActivities
                    startedActivities = (previous - 1).coerceAtLeast(0)
                    if (
                        KidsTimeGuard.foregroundTransition(previous, startedActivities) ==
                        KidsTimeGuard.ForegroundTransition.BACKGROUNDED
                    ) {
                        appForegrounded = false
                        pauseRealtimeForBackground()
                    }
                }

                override fun onActivityCreated(
                    activity: android.app.Activity,
                    savedInstanceState: android.os.Bundle?
                ) = Unit

                override fun onActivityResumed(activity: android.app.Activity) = Unit

                override fun onActivityPaused(activity: android.app.Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: android.app.Activity,
                    outState: android.os.Bundle
                ) = Unit

                override fun onActivityDestroyed(activity: android.app.Activity) = Unit
            }
        )
    }

    /**
     * Liveness hardening for the foreground: the app can come back from hours in
     * the background with realtime quietly dead — supabase-kt never re-joins a
     * dropped channel on its own (see [watchRealtimeHealth]) — which is what
     * "it only syncs after a restart" looks like from the sofa.
     *
     * So on every foreground, while signed in:
     *
     *  1. the channels are re-joined when none of them is live ([startRealtime]
     *     with `force`), and
     *  2. one pull follows it — a FULL catch-up pull when the channels had all
     *     died, the PREFS table alone when they were healthy.
     *
     * The full pull is the part that closes the missed window. A re-join only
     * streams FUTURE changes: rows a sibling wrote while all four channels were
     * dead were never delivered here, and the health watcher's compensating pull
     * does not cover this case — it repairs a channel it finds dead at a tick,
     * and this re-join is exactly what leaves them looking healthy. That made
     * cross-device resume/watched changes made during the away window silently
     * never land until a restart or a manual Sync. It costs one full pull per
     * foreground-with-dead-channels, which is a repair path, not a per-foreground
     * one: a healthy foreground still pays only for the cheap prefs table (the
     * display settings a viewer has just changed on the other TV).
     *
     * Foreground-gated only: deliberately no new periodic timer, and the health
     * watcher's own backoff budget is untouched.
     */
    fun onAppForeground(context: Context) {
        if (!isSignedIn()) return
        // Read BEFORE the re-join: `realtimeLive` is what decides whether the
        // forced call below rebuilds anything, and it flips asynchronously.
        val missedWindow = !realtimeLive
        if (missedWindow) startRealtime(force = true)
        // F10: foreground pulls wait past the first frame and coalesce; a
        // pull while a player is active waits for playback to end. Sign-in and
        // session-restore pulls call pullAllNow directly and are never delayed.
        foregroundPullJob?.cancel()
        foregroundPullJob = scope.launch {
            delay(SyncPlaybackHold.foregroundPullDelayMs())
            if (PlaybackPresence.isActive) {
                PlaybackPresence.active.filter { !it }.first()
            }
            runCatchingCancellable {
                if (missedWindow) pullAllNow(context) else pullPrefs(context)
            }.onFailure {
                Log.w(TAG, "foreground pull failed: ${Redaction.text(it.message)}")
            }
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────

    /** Waits for the background-built client; configured builds must never show the developer message. */
    private suspend fun awaitClient(): SupabaseClient? {
        if (!isSyncConfigured()) return null
        client?.let { return it }
        return withTimeoutOrNull(AUTH_CLIENT_READY_TIMEOUT_MS) { clientReady.await() }
    }

    internal var appContextRef: java.lang.ref.WeakReference<Context>? = null

    fun isSignedIn(): Boolean = _authState.value is AuthState.SignedIn

    /**
     * Remembers the account a later SIGNED-OUT delete belongs to (see
     * [stageSignedOutDelete]). Pass [email] when the account is known at the
     * call site; otherwise the current auth state - then the persisted session
     * email - is used, which is what [signOut] needs before it clears the
     * session store.
     */
    private fun rememberDeferredDeleteAccount(context: Context, email: String? = null) {
        val known = email
            ?: (_authState.value as? AuthState.SignedIn)?.email
            ?: syncPrefs(context).getString(KEY_EMAIL, null)
        // Record the Supabase USER ID alongside the email: the user id is the
        // stable identity, because it survives an email change, while the email
        // is what an install that has never had a session id knows (SD-5). Both
        // are stored, and matching accepts either, so a delete staged under the
        // old form still replays.
        SyncDeferredDeletes.rememberAccount(context, currentUserId(), known)
    }

    /**
     * The signed-in Supabase user id, or null when this process has no session
     * (or the session restore has not delivered one yet).
     */
    private fun currentUserId(): String? = runCatching {
        client?.auth?.currentUserOrNull()?.id
            ?: client?.auth?.currentSessionOrNull()?.user?.id
    }.getOrNull()?.takeIf { it.isNotBlank() }

    // ── Secret-blob key ring (release blocker spec 2026-12-11, F1) ───

    /**
     * Unlocks this device's data key for the account, creating it on the
     * account's first signed-in device.
     *
     * Runs at sign-in, where the password is in hand and auth has already
     * accepted it. Three outcomes, and only one of them publishes SECRET blobs:
     *
     *  - a row exists and unwraps: the DEK is installed, existing ciphertext
     *    reads, and new writes seal;
     *  - no row exists: this is the account's first device, so a DEK is created,
     *    wrapped under the password-derived key and POSTed BEFORE it is used -
     *    a key that never reached the cloud would make this device's blobs
     *    unreadable on every other one;
     *  - the row exists but does not unwrap: the ring goes to NEEDS_RECONNECT
     *    and the row is left untouched. A device that cannot unwrap must never
     *    decide the account's ciphertext is invalid.
     *
     * Returns true only when the ring is unlocked.
     */
    private suspend fun createFirstSecretKeyRing(context: Context, password: String): Boolean {
        val c = client ?: return false
        val account = currentUserId() ?: return false
        val ring = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
        val crypto = com.kennyb1201.kbstream.data.sync.secret.SyncSecretCrypto
        val dek = crypto.newDek()
        val salt = crypto.newSalt()
        val kid = crypto.newKeyId()
        val kek = withContext(Dispatchers.Default) { crypto.deriveKek(password, salt) }
        val wrapped = crypto.wrapDek(kek, account, kid, dek, salt)
        if (!postKeyRingRow(c, wrapped)) return false
        ring.install(context, account, dek, kid)
        return true
    }

    /** Sign-in path: auth already accepted [password] before this runs. */
    private suspend fun unlockSecretKeyRing(context: Context, password: String): Boolean =
        unlockSecretKeyRingChecked(context, password, authAccepted = true)

    /** Screen/post-auth path: a wrong password must stay LOCKED for retry. */
    private suspend fun unlockSecretKeyRingManual(context: Context, password: String): Boolean =
        unlockSecretKeyRingChecked(context, password, authAccepted = false)

    private suspend fun unlockSecretKeyRingChecked(
        context: Context,
        password: String,
        authAccepted: Boolean
    ): Boolean {
        // Every answer settles the ring for the launch-dialog rule (2026-12-13,
        // F1): a key-ring read that times out at sign-in returns false with the
        // ring still LOCKED, and a device in that state knows it holds no key. The
        // prompt may ask again; it may not draw before an attempt has answered.
        try {
            return unlockSecretKeyRingNow(context, password, authAccepted)
        } finally {
            com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing.markAttemptSettled()
        }
    }

    private suspend fun unlockSecretKeyRingNow(
        context: Context,
        password: String,
        authAccepted: Boolean
    ): Boolean {
        val account = currentUserId() ?: return false
        val ring = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
        // A LOCKED device trying the screen/post-auth password must fail in
        // place and stay LOCKED so the viewer can retry a typo. A password
        // already accepted by auth that still cannot unwrap is the password
        // reset/tamper case: keep NEEDS_RECONNECT unchanged for that path.
        val heldKey = ring.isUnlockedFor(account)
        val crypto = com.kennyb1201.kbstream.data.sync.secret.SyncSecretCrypto
        val row = try {
            pullRows(TABLE_KEYS, "pref_key")
                .firstOrNull { it.prefKey == KEYRING_ROW }
                ?.payload
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // A missing table is the owner's deployment step (docs/
            // supabase_sync_rls.sql). Stay LOCKED and publish nothing secret
            // rather than sealing under a key no other device can fetch. A key
            // this device ALREADY holds is untouched by a failed read: refusing
            // it here would silence every SECRET publish for one flaky call at
            // sign-in, which is how the old early return behaved.
            Log.w(TAG, "key ring read failed: ${Redaction.text(e.message)}")
            return ring.isUnlockedFor(account)
        }
        // A key held in memory is only this account's CURRENT key while the
        // cloud row still names it. Read after the row deliberately: a sibling's
        // fresh ring (a password reset) replaces the wrapped DEK with one under a
        // NEW id, and a device that kept the old in-memory key would seal its
        // next blobs under a key nobody else can open and refuse every row the
        // sibling wrote - which is exactly how the Fire Stick stayed empty after
        // its own reset. A row that is missing, or one this device cannot read an
        // id from, still counts as "nothing changed".
        val cloudKeyId = runCatching { row?.let { crypto.rowKeyId(it) } }
            .getOrNull()
            .takeIf { !it.isNullOrBlank() }
        if (ring.isUnlockedFor(account) && (cloudKeyId == null || ring.keyId() == cloudKeyId)) {
            return true
        }
        if (row == null) {
            return createFirstSecretKeyRing(context, password)
        }
        val kek = try {
            withContext(Dispatchers.Default) {
                crypto.deriveKek(password, crypto.rowSalt(row), crypto.rowIterations(row))
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "key derivation failed: ${e.javaClass.simpleName}")
            return false
        }
        return try {
            val dek = crypto.unwrapDek(kek, account, row)
            ring.install(context, account, dek, crypto.rowKeyId(row))
            true
        } catch (e: com.kennyb1201.kbstream.data.sync.secret.SyncSecretOpenException) {
            if (authAccepted || heldKey) ring.markNeedsReconnect()
            Log.w(
                TAG,
                "key ring did not open with this password; SECRET blobs are not read or published"
            )
            false
        }
    }

    /**
     * Unlock the data key from a password typed on a SCREEN, then sync.
     *
     * Field report 2026-12-12 (Fire Stick): a downgrade wiped the device's token
     * store, and the re-upgrade restored the session but not the DEK. The app then
     * showed `profiles: 0` and `ring=locked` on an empty screen with nothing to do
     * about it; signing out and in again with the password was the only way back,
     * and it restored everything. This is that path without the sign-out: the
     * same [unlockSecretKeyRing] the sign-in uses, followed by one pull/push pass
     * so the restored rows land before the screen is read again.
     *
     * Returns true only when the ring is unlocked. A false is a wrong password (or
     * a ring row this device cannot open), never a data problem.
     */
    suspend fun unlockRingWithPassword(context: Context, password: String): Boolean {
        if (!isSignedIn() || password.isBlank()) return false
        val opened = unlockSecretKeyRingManual(context, password)
        if (!opened) return false
        runCatching {
            pullAllNow(context)
            pushAllNow(context)
        }.onFailure { e ->
            if (e is CancellationException) throw e
            Log.w(TAG, "post-unlock sync failed: ${Redaction.text(e.message)}")
        }
        return true
    }

    /**
     * Writes the `sync_keys` row synchronously, unlike a prefs row.
     *
     * Deliberately not queued: the callers install the DEK only after this
     * returns true, and a queued write could fail hours later on a device that
     * has already sealed its tracker sessions under a key no sibling can fetch.
     */
    private suspend fun postKeyRingRow(
        c: io.github.jan.supabase.SupabaseClient,
        wrapped: JsonObject
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            c.from(TABLE_KEYS).upsert(
                listOf(
                    buildJsonObject {
                        put("pref_key", KEYRING_ROW)
                        put("payload", wrapped)
                    }
                )
            )
        }.onFailure { e ->
            if (e is CancellationException) throw e
            Log.w(TAG, "key ring write failed: ${Redaction.text(e.message)}")
            recordSyncError(
                "Secret keys",
                e as? Exception ?: RuntimeException(e.javaClass.simpleName)
            )
        }.isSuccess
    }

    /**
     * Starts a fresh key ring after a password reset (spec F1.5).
     *
     * Only reachable from an explicit user action, because it is destructive by
     * design: the old DEK is gone with the old password, so every SECRET blob
     * sealed under it is unreadable forever. This device's LOCAL credentials are
     * the source of truth from here on, and the caller must republish them - and
     * tell the user which trackers need reconnecting - rather than claim they
     * were recovered.
     */
    // ── Password reset / change (spec 2026-12-16, F5) ───────────────

    const val RECOVERY_REDIRECT = "kbstream://auth/recovery"
    const val RESET_GENERIC_MESSAGE =
        "If that email has an account, a reset link is on its way."
    private const val RESET_COOLDOWN_MS = 60_000L
    private val resetRequestedAt = ConcurrentHashMap<String, Long>()
    private val authHttp = OkHttpClient.Builder()
        .callTimeout(SyncAuthRules.AUTH_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        .connectTimeout(SyncAuthRules.AUTH_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        .readTimeout(SyncAuthRules.AUTH_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        .build()

    /** Remaining client-side cooldown for [email], for the honest countdown. */
    fun resetCooldownRemainingMs(email: String, nowMs: Long = System.currentTimeMillis()): Long {
        val key = email.trim().lowercase()
        val last = resetRequestedAt[key] ?: return 0L
        return (last + RESET_COOLDOWN_MS - nowMs).coerceAtLeast(0L)
    }

    /**
     * Requests a reset email. Client-side rate limit is one request per minute
     * per email; the copy never reveals whether an account exists.
     */
    suspend fun requestPasswordReset(email: String): Result<String> {
        val key = email.trim().lowercase()
        if (key.isEmpty() || !key.contains('@')) {
            return Result.failure(IllegalStateException("Enter your email first."))
        }
        val now = System.currentTimeMillis()
        val wait = resetCooldownRemainingMs(key, now)
        if (wait > 0L) {
            val seconds = ((wait + 999L) / 1000L).coerceAtLeast(1L)
            return Result.failure(
                IllegalStateException("Please wait ${seconds}s before asking again.")
            )
        }
        if (!beginAuthEntry()) {
            return Result.failure(IllegalStateException(AUTH_BUSY_MESSAGE))
        }
        return try {
            val c = awaitClient() ?: return Result.failure(
                IllegalStateException(SYNC_NOT_CONFIGURED_MESSAGE)
            )
            withTimeout(SyncAuthRules.AUTH_TIMEOUT_MS) {
                c.auth.resetPasswordForEmail(key, redirectUrl = RECOVERY_REDIRECT)
            }
            // Only a successful send spends the cooldown.
            resetRequestedAt[key] = now
            Result.success(RESET_GENERIC_MESSAGE)
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException(AUTH_TIMEOUT_MESSAGE))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "reset request failed: ${Redaction.text(e.message)}")
            // Network/server failure reports failure; the cooldown stays unspent.
            Result.failure(
                IllegalStateException("Could not send the reset email. Check your connection and try again.")
            )
        } finally {
            endAuthEntry()
        }
    }

    private fun authRequest(path: String, method: String, token: String?, body: JSONObject?): JSONObject? {
        val url = BuildConfig.SUPABASE_URL.trimEnd('/') + path
        val builder = Request.Builder()
            .url(url)
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        val text = body?.toString()
        when (method) {
            "GET" -> builder.get()
            "PUT" -> builder.put((text ?: "{}").toRequestBody("application/json".toMediaType()))
            else -> builder.post((text ?: "{}").toRequestBody("application/json".toMediaType()))
        }
        return runCatching {
            authHttp.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                JSONObject(response.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    private fun authUserId(email: String, password: String): String? =
        authRequest(
            "/auth/v1/token?grant_type=password",
            "POST",
            token = null,
            body = JSONObject().put("email", email).put("password", password)
        )?.optString("access_token")?.takeIf { it.isNotBlank() }

    private fun authUpdateUser(accessToken: String, newPassword: String): Boolean =
        authRequest(
            "/auth/v1/user",
            "PUT",
            token = accessToken,
            body = JSONObject().put("password", newPassword)
        ) != null

    private data class AuthIdentity(val id: String, val email: String?)

    private fun authUserIdentity(accessToken: String): AuthIdentity? {
        val obj = authRequest("/auth/v1/user", "GET", token = accessToken, body = null)
            ?: return null
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        return AuthIdentity(
            id = id,
            email = obj.optString("email").takeIf { it.isNotBlank() }
        )
    }

    private fun authUserEmail(accessToken: String): String? =
        authUserIdentity(accessToken)?.email

    private fun postKeyRingWithToken(accessToken: String, wrapped: JsonObject): Boolean {
        val url = BuildConfig.SUPABASE_URL.trimEnd('/') +
            "/rest/v1/$TABLE_KEYS?on_conflict=user_id,pref_key"
        val body = JSONObject()
            .put("pref_key", KEYRING_ROW)
            .put("payload", JSONObject(wrapped.toString()))
            .toString()
        val request = Request.Builder()
            .url(url)
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .header("Authorization", "Bearer $accessToken")
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=merge-duplicates")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            authHttp.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private suspend fun wrapSameDekUnderNewPassword(
        account: String,
        dek: ByteArray,
        newPassword: String
    ): JsonObject? = withContext(Dispatchers.Default) {
        val crypto = com.kennyb1201.kbstream.data.sync.secret.SyncSecretCrypto
        val salt = crypto.newSalt()
        val kid = crypto.newKeyId()
        val kek = crypto.deriveKek(newPassword, salt)
        crypto.wrapDek(kek, account, kid, dek, salt)
    }

    /**
     * Finishes a recovery deep link in-app. Updates the password with the
     * recovery token, re-wraps this device's held DEK under the new password
     * (so SECRET data survives), then signs in with the new password. The
     * caller shows the returned message; failure means expired/used link.
     */
    suspend fun completePasswordRecovery(
        accessToken: String,
        refreshToken: String?,
        newPassword: String
    ): Result<String> {
        if (accessToken.isBlank()) {
            return Result.failure(IllegalStateException(EXPIRED_RESET_LINK_MESSAGE))
        }
        if (newPassword.length < 6) {
            return Result.failure(IllegalStateException("Use a password of 6+ characters."))
        }
        if (!beginAuthEntry()) {
            return Result.failure(IllegalStateException(AUTH_BUSY_MESSAGE))
        }
        return try {
            val updated = withContext(Dispatchers.IO) { authUpdateUser(accessToken, newPassword) }
            if (!updated) {
                return Result.failure(IllegalStateException(EXPIRED_RESET_LINK_MESSAGE))
            }
            val identity = withContext(Dispatchers.IO) { authUserIdentity(accessToken) }
                ?: return Result.failure(IllegalStateException(EXPIRED_RESET_LINK_MESSAGE))
            val ring = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
            val heldAccount = ring.account()
            val heldDek = heldAccount?.let { ring.dekFor(it) }
            if (heldAccount != null && heldDek != null && heldAccount == identity.id) {
                // Rewrap the DEK only when the held ring belongs to the recovered
                // account. A mismatched held DEK is never posted to another account.
                val wrapped = wrapSameDekUnderNewPassword(heldAccount, heldDek, newPassword)
                    ?: return Result.failure(
                        IllegalStateException("Could not save your encryption key. Try again.")
                    )
                val posted = withContext(Dispatchers.IO) {
                    postKeyRingWithToken(accessToken, wrapped)
                }
                if (!posted) {
                    return Result.failure(
                        IllegalStateException("Could not save your encryption key. Try again.")
                    )
                }
            } else if (heldAccount != null && heldAccount != identity.id) {
                Log.w(TAG, "recovery account differs from held key ring; DEK not posted")
            }
            val ctx = appContextRef?.get()
            val email = identity.email
            if (ctx != null && email != null) {
                _authState.value = AuthState.SigningIn
                val signedIn = signInCore(ctx, email, newPassword)
                if (signedIn.isFailure) {
                    return Result.failure(
                        IllegalStateException("Password changed, but sign-in failed. Sign in with your new password.")
                    )
                }
                return Result.success("Password changed. Signing you in…")
            }
            return Result.success("Password changed. Sign in with your new password.")
        } finally {
            endAuthEntry()
        }
    }

    const val EXPIRED_RESET_LINK_MESSAGE =
        "This reset link is expired or already used. Request a new one."

    /**
     * In-app password change for a signed-in viewer; requires the current
     * password and re-wraps the same DEK under the new one.
     */
    suspend fun changePassword(
        context: Context,
        currentPassword: String,
        newPassword: String
    ): Result<String> {
        if (newPassword.length < 6) {
            return Result.failure(IllegalStateException("Use a password of 6+ characters."))
        }
        val email = (_authState.value as? AuthState.SignedIn)?.email
            ?: syncPrefs(context).getString(KEY_EMAIL, null)
        if (email.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Sign in first."))
        }
        val oldToken = withContext(Dispatchers.IO) {
            authUserId(email, currentPassword)
        } ?: return Result.failure(IllegalStateException("Current password is wrong."))
        val updated = withContext(Dispatchers.IO) { authUpdateUser(oldToken, newPassword) }
        if (!updated) return Result.failure(IllegalStateException("Could not change password."))
        val ring = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
        val account = ring.account() ?: currentUserId()
        val dek = account?.let { ring.dekFor(it) }
        if (account != null && dek != null) {
            val wrapped = wrapSameDekUnderNewPassword(account, dek, newPassword)
            val newToken = withContext(Dispatchers.IO) { authUserId(email, newPassword) }
            if (wrapped != null && newToken != null) {
                withContext(Dispatchers.IO) { postKeyRingWithToken(newToken, wrapped) }
            }
        }
        signIn(context, email, newPassword)
        return Result.success("Password changed.")
    }

    suspend fun startFreshSecretKeyRing(context: Context, password: String) {
        val c = client ?: return
        val account = currentUserId() ?: return
        val ring = com.kennyb1201.kbstream.data.sync.secret.SyncKeyRing
        val crypto = com.kennyb1201.kbstream.data.sync.secret.SyncSecretCrypto
        val dek = crypto.newDek()
        val salt = crypto.newSalt()
        val kid = crypto.newKeyId()
        val kek = withContext(Dispatchers.Default) { crypto.deriveKek(password, salt) }
        val wrapped = crypto.wrapDek(kek, account, kid, dek, salt)
        if (!postKeyRingRow(c, wrapped)) return
        ring.install(context, account, dek, kid)
        // Re-seal every SECRET blob this device holds under the new key. The old
        // rows are replaced in place (same pref_key, newer server stamp), and a
        // sibling that still holds the old ciphertext will overwrite them on its
        // next push - which is why the copy asks the user to reconnect rather
        // than promising recovery.
        pushPrefsBlobs(context)
    }

    /**
     * Stages a signed-out delete for replay on the account's next sign-in. A
     * no-op when no account has ever signed in on this device: there is nothing
     * to attribute the delete to, and no cloud copy it could be wrong about.
     */
    /**
     * Stages a signed-out RESET of poster/backdrop overrides, the override twin
     * of [stageSignedOutDelete]: the account's cloud rows still exist, so
     * dropping the reset would let the next same-account sign-in pull the still
     * straight back.
     */
    private fun stageSignedOutOverrideClear(keys: List<String>, profileId: String?) {
        val context = appContextRef?.get() ?: return
        val accountId = SyncDeferredDeletes.lastAccountId(context) ?: return
        val now = System.currentTimeMillis()
        keys.forEach { key ->
            SyncDeferredDeletes.stage(
                context,
                SyncDeferredDeletes.Staged(
                    accountId = accountId,
                    table = TABLE_OVERRIDES,
                    keyColumn = KEY_OVERRIDES,
                    key = scopedKey(key, profileId),
                    payloadJson = ImageOverrideRowRules.tombstone(key, now).toString(),
                    enqueuedAtMs = now
                )
            )
        }
        Log.i(TAG, "staged ${keys.size} signed-out artwork reset(s) for $accountId")
    }

    private fun stageSignedOutDelete(ids: List<String>, profileId: String?) {
        val context = appContextRef?.get() ?: return
        val accountId = SyncDeferredDeletes.lastAccountId(context) ?: return
        val cleanIds =
            ids.mapNotNull { id -> id.trim().takeIf { it.isNotBlank() } }.distinct()
        if (cleanIds.isEmpty()) return
        val now = System.currentTimeMillis()
        cleanIds.forEach { id ->
            SyncDeferredDeletes.stage(
                context,
                SyncDeferredDeletes.Staged(
                    accountId = accountId,
                    table = TABLE_HISTORY,
                    keyColumn = "item_id",
                    key = scopedKey(id, profileId),
                    payloadJson = HistoryTombstoneRules.tombstone(id, now).toString(),
                    enqueuedAtMs = now
                )
            )
        }
        Log.i(TAG, "staged ${cleanIds.size} signed-out delete(s) for $accountId")
    }

    /**
     * Stages the Settings "Clear Continue Watching" wipe made while SIGNED OUT.
     *
     * The signed-in path enumerates the account's CLOUD rows and tombstones
     * each. Signed out there is no session to enumerate with, but the local
     * rows this reset is about to clear are the device's own record of what the
     * account holds: every local history row becomes a history tombstone, and
     * every local watched row that actually carries a marker
     *
     * Known limitation (SD-4): with no session there is nothing to enumerate
     * the cloud with, so only THIS device's rows can be tombstoned. Rows another
     * device wrote survive the wipe and come back on the next pull - a "clear"
     * that is device-scoped rather than account-scoped - and the tombstones
     * carry stage-time stamps, so a row written elsewhere between staging and
     * replay wins last-write-wins. A truly account-wide wipe needs a
     * server-side clear; that is not something a signed-out client can do
     * safely, and widening this device's authority over rows it cannot see
     * would be worse than the limitation. (see
     * [WatchedMarkerRules.shouldPublish]) becomes a cleared marker - the
     * derived "nothing watched here" negatives are skipped, since they were
     * never published and clearing them would only push noise to the account.
     * All of it is filed under the last account and replayed on that account's
     * next sign-in.
     */
    private suspend fun stageSignedOutClear(profileId: String?) {
        val context = appContextRef?.get() ?: return
        val accountId = SyncDeferredDeletes.lastAccountId(context) ?: return
        val now = System.currentTimeMillis()
        val db = WatchHistoryDatabase.getInstanceScoped(context)

        // getAllRows(): a completed row has positionMs = 0, so getAll() would
        // stage tombstones for resume rows only and leave every completed
        // cloud row to come back on the next sign-in - the clear would not be
        // a clear.
        var historyCount = 0
        var markersCount = 0
        runCatchingCancellable {
            val dao = db.watchHistoryDao()
            var offset = 0
            while (true) {
                val page = dao.getAllRowsPaged(
                    com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                    offset
                )
                page.forEach { row ->
                    historyCount++
                    SyncDeferredDeletes.stage(
                        context,
                        SyncDeferredDeletes.Staged(
                            accountId = accountId,
                            table = TABLE_HISTORY,
                            keyColumn = "item_id",
                            key = scopedKey(row.id, profileId),
                            payloadJson = HistoryTombstoneRules.tombstone(row.id, now).toString(),
                            enqueuedAtMs = now
                        )
                    )
                }
                if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
                offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
            }
        }

        runCatchingCancellable {
            val dao = db.watchedStatusDao()
            var offset = 0
            while (true) {
                val page = dao.getAllPaged(
                    com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                    offset
                )
                page.filter { WatchedMarkerRules.shouldPublish(it.isWatched, it.isPartiallyWatched) }
                    .forEach { row ->
                        markersCount++
                        SyncDeferredDeletes.stage(
                            context,
                            SyncDeferredDeletes.Staged(
                                accountId = accountId,
                                table = TABLE_WATCHED,
                                keyColumn = "item_key",
                                key = scopedKey(row.key, profileId),
                                payloadJson = WatchedMarkerRules.payload(
                                    key = row.key,
                                    imdbId = row.imdbId,
                                    mediaType = row.mediaType,
                                    isWatched = false,
                                    isPartiallyWatched = false,
                                    updatedAt = now
                                ).toString(),
                                enqueuedAtMs = now
                            )
                        )
                    }
                if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
                offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
            }
        }
        Log.i(
            TAG,
            "staged signed-out clear for $accountId " +
                "($historyCount history, $markersCount watched)"
        )
    }

    /**
     * Batch D6: the scoped signed-out staging twin of [stageSignedOutClear].
     * Only the chosen set is filed under the last account: resume rows,
     * completed rows, and/or markers.
     */
    private suspend fun stageSignedOutClearScoped(
        profileId: String?,
        clearResume: Boolean,
        clearCompleted: Boolean,
        clearMarkers: Boolean
    ) {
        val context = appContextRef?.get() ?: return
        val accountId = SyncDeferredDeletes.lastAccountId(context) ?: return
        val now = System.currentTimeMillis()
        val db = WatchHistoryDatabase.getInstanceScoped(context, profileId)
        val clearPartialMarkers = clearResume && !clearMarkers

        var historyCount = 0
        var markersCount = 0
        if (clearResume || clearCompleted) {
            runCatchingCancellable {
                val dao = db.watchHistoryDao()
                var offset = 0
                while (true) {
                    val page = dao.getAllRowsPaged(
                        com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                        offset
                    )
                    page.forEach { row ->
                        val selected = when {
                            row.isCompleted -> clearCompleted
                            row.positionMs > 0L -> clearResume
                            else -> false
                        }
                        if (!selected) return@forEach
                        historyCount++
                        SyncDeferredDeletes.stage(
                            context,
                            SyncDeferredDeletes.Staged(
                                accountId = accountId,
                                table = TABLE_HISTORY,
                                keyColumn = "item_id",
                                key = scopedKey(row.id, profileId),
                                payloadJson = HistoryTombstoneRules.tombstone(row.id, now).toString(),
                                enqueuedAtMs = now
                            )
                        )
                    }
                    if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
                    offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
                }
            }
        }

        if (clearMarkers || clearPartialMarkers) {
            runCatchingCancellable {
                val dao = db.watchedStatusDao()
                var offset = 0
                while (true) {
                    val page = dao.getAllPaged(
                        com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE,
                        offset
                    )
                    page.filter { row ->
                        if (clearMarkers) {
                            WatchedMarkerRules.shouldPublish(
                                row.isWatched,
                                row.isPartiallyWatched
                            )
                        } else {
                            !row.isWatched && row.isPartiallyWatched
                        }
                    }.forEach { row ->
                        markersCount++
                        SyncDeferredDeletes.stage(
                            context,
                            SyncDeferredDeletes.Staged(
                                accountId = accountId,
                                table = TABLE_WATCHED,
                                keyColumn = "item_key",
                                key = scopedKey(row.key, profileId),
                                payloadJson = WatchedMarkerRules.payload(
                                    key = row.key,
                                    imdbId = row.imdbId,
                                    mediaType = row.mediaType,
                                    isWatched = false,
                                    isPartiallyWatched = false,
                                    updatedAt = now
                                ).toString(),
                                enqueuedAtMs = now
                            )
                        )
                    }
                    if (page.size < com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE) break
                    offset += com.kennyb1201.kbstream.data.db.DB_PAGE_SIZE
                }
            }
        }
        Log.i(
            TAG,
            "staged scoped signed-out clear for $accountId " +
                "(history=$historyCount watched=$markersCount)"
        )
    }

    /**
     * Batch D2/D6: a signed-out markers/everything clear also stages the
     * manual-override prefs tombstone so the next sign-in cannot restore the
     * pre-clear override blob.
     */
    internal fun stageSignedOutWatchedOverridesClear(
        context: Context?,
        profileId: String?
    ) {
        val appContext = context?.applicationContext ?: return
        val pid = profileId?.trim()?.takeIf { it.isNotBlank() } ?: return
        val accountId = SyncDeferredDeletes.lastAccountId(appContext) ?: return
        val key = PrefsPayloadBuilder.KEY_WATCHED_OVERRIDES
        val now = System.currentTimeMillis()
        SyncDeferredDeletes.stage(
            appContext,
            SyncDeferredDeletes.Staged(
                accountId = accountId,
                table = TABLE_PREFS,
                keyColumn = "pref_key",
                key = scopedKey(key, pid),
                payloadJson = PrefsRowTombstones.payloadFor(key, now).toString(),
                enqueuedAtMs = now
            )
        )
    }

    /**
     * Replays the deletes staged for [accountId] now that it has signed back
     * in: each becomes an ordinary tombstone in the outbox, so it flushes like
     * any other delete. Called BEFORE the pull so the tombstone is queued
     * first; only this account's staged deletes move, the rest stay for their
     * own sign-in.
     */
    private suspend fun replayDeferredDeletes(context: Context, accountId: String?) {
        // Match against BOTH identities the signing-in account is known by: the
        // Supabase user id (what new stages carry, and what survives an email
        // change) and the email (what stages written by an earlier build carry
        // - SD-5). Passing only one left the other form's deletes stranded.
        val uid = currentUserId()
        val normalizedEmail = DeferredDeleteRules.normalizeAccount(accountId)
        if (uid == null && normalizedEmail == null) return
        val staged = SyncDeferredDeletes.stagedFor(context, uid, normalizedEmail)
        if (staged.isEmpty()) return
        staged.forEach { item ->
            // The signed-in delete path may drop a queued upload of this key
            // because the row is going away in the same breath. A REPLAY cannot
            // borrow that: the tombstone was stamped when the delete was made
            // (stage time), and anything the viewer did to the same key since -
            // watching the title again, marking it after the wipe - is queued
            // behind it with a LATER stamp. Dropping that would lose the only
            // copy of the newer write, which is the one thing the outbox exists
            // to prevent.
            //
            // Last-write-wins, as everywhere else in the sync: the newer queued
            // write stands and the stale tombstone is dropped with it (the
            // staged rows are all cleared below). A stage time of 0 is treated
            // as older than anything queued - resurrecting a deleted row is
            // recoverable, losing the viewer's progress is not.
            val queued = outbox.pending(item.table, item.keyColumn, item.key)
            if (queued != null && queued.enqueuedAtMs > item.enqueuedAtMs) {
                Log.i(
                    TAG,
                    "stale staged delete for ${item.key} dropped: " +
                        "a newer write (${queued.enqueuedAtMs}) is queued"
                )
                return@forEach
            }
            // Otherwise: drop any queued upload of this key first, then enqueue
            // the tombstone.
            outbox.removeKeys(item.table, item.keyColumn, listOf(item.key))
            val payload = runCatching {
                Json.parseToJsonElement(item.payloadJson).jsonObject
            }.getOrNull() ?: return@forEach
            outbox.put(
                OutboxItem(
                    table = item.table,
                    keyColumn = item.keyColumn,
                    key = item.key,
                    payload = payload,
                    enqueuedAtMs = item.enqueuedAtMs.takeIf { it > 0L }
                        ?: System.currentTimeMillis()
                )
            )
        }
        SyncDeferredDeletes.remove(context, staged.map { it.id })
        scheduleFlush()
        Log.i(
            TAG,
            "replayed ${staged.size} signed-out delete(s) for " +
                (uid ?: normalizedEmail ?: "an unknown account")
        )
    }

    private fun JsonObject.str(key: String): String? =
        this[key]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }

    private fun JsonObject.lng(key: String): Long? =
        str(key)?.toLongOrNull()

    private fun JsonObject.bool(key: String): Boolean =
        str(key)?.toBooleanStrictOrNull() ?: false

    /**
     * Whether a history row is a "marked watched" marker.
     *
     * The explicit flag when the payload carries one (every build from v14 on),
     * otherwise the sentinel shape - a payload pushed by an OLDER build, which
     * has no flag to send. The fallback is the same classification the 13 -> 14
     * migration applies to rows already on disk.
     */
    private fun JsonObject.markedWatchedRow(): Boolean {
        str("markedWatched")?.toBooleanStrictOrNull()?.let { return it }
        return looksLikeMarkedWatchedRow(
            isCompleted = bool("isCompleted"),
            durationMs = lng("durationMs") ?: 0L,
            positionMs = lng("positionMs") ?: 0L
        )
    }

    private const val SYNC_PREFS = "kbstream_sync"
    private const val KEY_REFRESH_TOKEN = "supabase_refresh_token"
    private const val KEY_EMAIL = "supabase_email"
    private const val KEY_LAST_ACCOUNT_ID = "supabase_last_account_id"
    private const val KEY_SYNC_PASSWORD_UID = "supabase_sync_password_uid"
    private const val KEY_SYNC_PASSWORD_PENDING_UID = "supabase_sync_password_pending_uid"

    /**
     * The Supabase session store: the refresh token is a bearer credential,
     * so it lives behind [SecureTokenStore] (encrypted at rest) instead of in
     * a plain prefs file. The email is kept in the same store — it is not a
     * secret, but splitting one logical store across two files would only
     * make the clear-on-sign-out path easy to get wrong.
     */
    private fun syncPrefs(context: Context) =
        com.kennyb1201.kbstream.data.security.SecureTokenStore.prefs(
            context,
            SYNC_PREFS,
            legacyPlaintext = true
        )

    // Outbox retry cadence. One minute: short enough that an offline burst
    // lands promptly after reconnect, rare enough to be invisible.
    private const val OUTBOX_RETRY_MS = 60_000L

    // How often the realtime health watcher verifies the channels are still
    // joined and resubscribes the dead ones. 15s: a dropped channel is
    // repaired well inside the "user noticed nothing synced" window.
    private const val REALTIME_HEALTH_CHECK_MS = 15_000L

    // How long the watcher parks itself while the app is backgrounded. Nothing
    // in the background consumes the channels, and the foreground hook repairs
    // them on return, so this is only the granularity at which the loop notices
    // it may resume - not a repair interval.
    private const val REALTIME_BACKGROUND_WAIT_MS = 60_000L

    /// Rebuild attempts per table before realtime is treated as unavailable
    /// for it (see [realtimeRebuildAttempts]).
    private const val REALTIME_MAX_REBUILD_ATTEMPTS = 3
}
