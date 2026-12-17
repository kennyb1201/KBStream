package com.kennyb1201.kbstream.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import com.kennyb1201.kbstream.BuildConfig
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.NetworkMetering
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * In-app self-update for sideloaded installs.
 *
 * KBStream is not distributed through an app store, so updates come from this
 * repo's GitHub releases: CI publishes a release on a version tag, or on a
 * hand-run workflow, carrying the signed APK plus a
 * metadata.json ({versionCode, versionName}).
 * The updater compares that versionCode against the installed one — strictly
 * increasing run numbers, so any newer release wins.
 *
 * The publish side is guarded against the trap that makes a run number unsafe
 * as a version: re-running an OLDER commit still gets a HIGHER run number, so
 * publishing on every push could have offered an old build to every install as
 * an upgrade. The workflow refuses to publish unless the run's versionCode is
 * above the published one AND the published commit is already contained in the
 * commit being published.
 *
 * Install strategy: a PackageInstaller session first (silently replaces the
 * app when this install owns the package, e.g. after the first in-app
 * update). The session's status callback is delivered as a broadcast to
 * [InstallStatusReceiver]: when Android answers EXTRA_STATUS_PENDING_USER_ACTION
 * (the normal case — it wants the user to confirm the install), the receiver
 * launches the confirmation dialog. Without it the "handing to installer"
 * state would hang forever, because commit()'s IntentSender is ONLY the
 * status callback — it is never shown to the user. If the system denies the
 * session (Android 12+ update-ownership rule when the app was last installed
 * via adb), it falls back to the system ACTION_INSTALL_PACKAGE prompt. On
 * success the system relaunches KBStream — the app process is killed during
 * an install, and the confirmation activity relaunches us afterward.
 *
 * Reporting an install is therefore split across two launches, because the
 * process that starts one never lives to see how it ended: before the handoff
 * the target version is written to prefs ([recordPendingInstall]), and every
 * later launch checks whether the running build is that version
 * ([confirmInstallOnLaunch]) and raises a one-shot [UpdateState.Updated]. That
 * marker is also what makes the download leg visible at all — [UpdateState]
 * carries percent and byte counts, so the UI can show the fetch and the
 * install instead of going silent the moment the user taps Install.
 */
object AppUpdater {

    sealed interface UpdateState {
        data object Idle : UpdateState
        data object Checking : UpdateState

        /** A newer release exists on GitHub. */
        data class Available(
            val versionName: String,
            val versionCode: Long,
            val notes: String,
            val downloadUrl: String,
            val sizeBytes: Long,
            /**
             * SHA-256 of the APK asset, from the release's metadata.json.
             * Null for a release published before the field existed, in which
             * case the download cannot be verified (and is also unverifiable
             * older-format data, never the current build).
             */
            val sha256: String? = null
        ) : UpdateState

        /**
         * The APK is being fetched. [downloadedBytes]/[totalBytes] are carried
         * alongside the percentage so the UI can show real amounts ("53 of
         * 126 MB") instead of a bar with no scale — [totalBytes] is -1 when
         * the server sent no Content-Length, in which case the byte count is
         * the only honest thing to show.
         */
        data class Downloading(
            val percent: Int,
            val downloadedBytes: Long = 0L,
            val totalBytes: Long = -1L,
            /** Version being fetched, so the dialog can keep naming it. */
            val versionName: String = "",
            val versionCode: Long = 0L
        ) : UpdateState

        /**
         * Downloaded and handed to the system installer. This is the state an
         * install sits in while Android runs it — and it is where the user
         * sees progress at all, because a successful install kills this
         * process without ever reporting back to it.
         */
        data class ReadyToInstall(
            val apkFile: File,
            val versionName: String = "",
            val versionCode: Long = 0L,
            /**
             * True when the download finished by itself and the install is
             * waiting for the box to go idle (spec 2026-12-08, F2): the UI says
             * "downloaded, installs when idle" and Install still installs now.
             */
            val waitingForIdle: Boolean = false
        ) : UpdateState

        data object UpToDate : UpdateState
        data class Failed(val message: String) : UpdateState

        /**
         * One-shot confirmation that an install landed: the build named here
         * is the one now running.
         *
         * An install kills this process, so the session that started it can
         * never report success — the launch *after* it is the only place that
         * can, which is why [confirmInstallOnLaunch] raises this from a marker
         * written before the handoff. Consumed once by the UI, then Idle.
         */
        data class Updated(
            val versionName: String,
            val versionCode: Long,
            /**
             * What the build that just landed says changed, carried across the
             * install so the confirmation can show it. The install kills this
             * process, so the notes have to ride the pre-handoff marker
             * ([recordPendingInstall]) - there is no in-memory path from the
             * offer to the launch that reports it.
             */
            val notes: String = ""
        ) : UpdateState
    }

    private const val REPO_OWNER = "kennyb1201"
    private const val REPO_NAME = "KBStream"
    private const val LATEST_URL =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val PREFS = "app_update"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    /** versionCode the user dismissed the update banner for (no re-nagging). */
    private const val KEY_DISMISSED_CODE = "dismissed_version_code"

    /**
     * The install handed to the system installer: which version, and when.
     * Written before the handoff and read by the next launch, which is the
     * only place an install's success can be observed (see
     * [confirmInstallOnLaunch]).
     */
    private const val KEY_PENDING_INSTALL_CODE = "pending_install_code"
    private const val KEY_PENDING_INSTALL_NAME = "pending_install_name"
    private const val KEY_PENDING_INSTALL_AT = "pending_install_at"
    private const val KEY_PENDING_INSTALL_NOTES = "pending_install_notes"

    /**
     * Device-local post-update confirmation state (spec 2026-12-17, F1/F2).
     * Not synced and not per-profile: this is one device event, so four profiles
     * must not mean four popups. Written with commit() before the dialog draws
     * so a crash cannot lose an unanswered update.
     */
    private const val KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"
    private const val KEY_POST_UPDATE_POPUP_PENDING_CODE = "post_update_popup_pending_code"

    /**
     * The offer, persisted (spec 2026-12-08, F2).
     *
     * The background download runs in a WorkManager-spawned process where
     * `state` is freshly Idle, so what to download has to travel in prefs. The
     * URL and hash come straight from the check that found the release; a hash
     * is still required, so a persisted offer cannot become an unverified
     * install.
     */
    private const val KEY_OFFER_CODE = "offer_code"
    private const val KEY_OFFER_NAME = "offer_name"
    private const val KEY_OFFER_URL = "offer_url"
    private const val KEY_OFFER_SHA = "offer_sha"
    private const val KEY_OFFER_NOTES = "offer_notes"

    /** One background attempt per version per day: code, and when it was spent. */
    private const val KEY_ATTEMPT_CODE = "attempt_code"
    private const val KEY_ATTEMPT_AT = "attempt_at"

    /**
     * When the app last left the foreground (spec 2026-12-08, F2).
     *
     * Persisted because the idle install can run in a WorkManager process where
     * nothing of the app's own session exists: an in-memory clock would read 0
     * and the gate would refuse forever, which is the same as not implementing
     * it.
     */
    private const val KEY_LEFT_FOREGROUND_AT = "left_foreground_at"
    internal const val BACKGROUND_ATTEMPT_INTERVAL_MS = 24L * 60 * 60 * 1000

    /**
     * Set while a SILENT install session is committing (F2).
     *
     * Android answers PENDING_USER_ACTION when the session is not allowed to
     * install silently - the app is not the update owner yet. A foreground
     * install launches that prompt; a background one must not (a dialog from a
     * background receiver is dropped by API 29+, and dragging the app to the
     * front over Home was the 2026-12-03 complaint). The flag is how the
     * receiver tells the two apart.
     */
    @Volatile
    private var silentInstallInFlight = false

    /**
     * Set while a VIEWER-INITIATED install owns the flow (spec 2026-12-08).
     *
     * Field report: "i have to click install too many times". The viewer pressed
     * INSTALL NOW, and the background download that was already running finished
     * afterwards and published its own `ReadyToInstall(waitingForIdle = true)` -
     * so the dialog replaced progress with UPDATE READY and a second INSTALL NOW.
     * The press had already said yes; a background stage may not ask again.
     *
     * While this is set the background paths (the wall-clock worker and the idle
     * install) publish no state and start no session. It is cleared where the
     * attempt ends - the installer's answer, or a failure - so the background
     * pipeline takes over again on the next launch if the install was refused.
     */
    @Volatile
    private var manualInstallInFlight = false

    /** Ends the viewer's attempt; the background paths may act again. */
    private fun finishManualInstall() {
        manualInstallInFlight = false
    }

    /**
     * The current attempt's clock (spec 2026-12-08): when the viewer pressed,
     * when the download started and ended, and when the session was committed.
     *
     * One attempt at a time is the whole reason this is a field and not a
     * parameter: the three observers (the press, the download coroutine, the
     * broadcast receiver) are in different frames, and the line they complete
     * together is the one the next slow prompt is read from. A second press
     * simply restarts the clock, which is the attempt worth measuring.
     */
    private class TapTrace {
        var tapAt = 0L
        var downloadStartAt = 0L
        var downloadEndAt = 0L
        var commitAt = 0L
        var assetName = ""
        var sizeBytes = 0L
        var abi = ""
    }

    @Volatile
    private var tapTrace = TapTrace()

    /**
     * A background download a press can adopt (spec 2026-12-08, the launch
     * popup).
     *
     * At a launch the check raises the popup and queues the download in the same
     * breath, so the viewer's INSTALL NOW usually lands while the box is already
     * fetching the APK - that is the flow the report was about. Cancelling and
     * restarting it threw away every byte already fetched, which on a TV stick
     * is the prompt "taking forever"; this handle lets the press wait for the
     * very download that is running, with the progress it already has.
     *
     * [finished] is completed on EVERY exit of the worker - success, failure and
     * cancellation - so an adopting press can never be left waiting on a dead
     * download. Its result is the verified APK, or null when the attempt gave up
     * (the press then runs its own download, which is the only retry it needs).
     */
    private class BackgroundDownload(val versionCode: Long) {
        val finished = kotlinx.coroutines.CompletableDeferred<File?>()

        /** Set by the press; the worker then skips its idle install. */
        @Volatile
        var adoptedByPress = false
    }

    @Volatile
    private var backgroundDownload: BackgroundDownload? = null

    private fun startTapTrace(assetName: String, sizeBytes: Long) {
        tapTrace = TapTrace().apply {
            tapAt = System.currentTimeMillis()
            downloadStartAt = tapAt
            downloadEndAt = tapAt
            this.assetName = assetName
            this.sizeBytes = sizeBytes
            abi = runCatching { Build.SUPPORTED_ABIS.firstOrNull().orEmpty() }
                .getOrDefault("")
        }
    }

    private fun noteDownloadStart() {
        tapTrace.downloadStartAt = System.currentTimeMillis()
    }

    private fun noteDownloadEnd() {
        tapTrace.downloadEndAt = System.currentTimeMillis()
    }

    /** Stamped by [installApk] itself, so the silent path is measured too. */
    private fun noteCommit() {
        tapTrace.commitAt = System.currentTimeMillis()
    }

    /**
     * Writes the one line [UpdateTapTiming] formats. Called where the prompt is
     * opened (the end of the flow the report was about) and on a failure, so a
     * prompt that never comes still says how far the attempt got.
     */
    private fun logTapTrace(now: Long) {
        val trace = tapTrace
        if (trace.tapAt <= 0L) return
        Log.i(
            TAG,
            UpdateTapTiming.line(
                assetName = trace.assetName,
                abi = trace.abi,
                sizeBytes = trace.sizeBytes,
                // A reused staged file never downloaded: "n/a", not 0ms.
                tapToDownloadMs = if (trace.downloadEndAt > trace.downloadStartAt) {
                    trace.downloadStartAt - trace.tapAt
                } else {
                    -1L
                },
                downloadMs = if (trace.downloadEndAt > trace.downloadStartAt) {
                    trace.downloadEndAt - trace.downloadStartAt
                } else {
                    -1L
                },
                stagedToCommitMs = if (trace.commitAt > 0L) {
                    trace.commitAt - trace.downloadEndAt
                } else {
                    -1L
                },
                commitToPromptMs = if (trace.commitAt > 0L) {
                    now - trace.commitAt
                } else {
                    -1L
                }
            )
        )
    }

    /**
     * How long a handoff stays claimable. After this the marker cannot be
     * assumed to describe what the user just launched into — a prompt waved
     * away and forgotten must not announce a success weeks later.
     */
    private const val PENDING_INSTALL_TTL_MS = 7L * 24 * 60 * 60 * 1000

    /** Byte spacing for progress when the server sends no Content-Length. */
    private const val UNKNOWN_TOTAL_STEP_BYTES = 4L * 1024 * 1024

    /**
     * How much of the release body the update row shows. The publish workflow
     * writes a commit list into it and Settings renders it under the version
     * line, where an unbounded body would push the Install action off the
     * screen — so the text is cut here rather than trusted to stay short.
     */
    private const val MAX_NOTES_CHARS = 800

    /** Room for the Settings → About changelog card (see [releaseChangelog]). */
    private const val MAX_CHANGELOG_CHARS = 2400

    private val AUTO_CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L

    private const val REQUEST_CODE_INSTALL = 4242

    /** Broadcast action the session status callback is delivered to. */
    private const val ACTION_INSTALL_STATUS =
        "com.kennyb1201.kbstream.action.INSTALL_STATUS"

    /**
     * Session status callback. PackageInstaller sends EXTRA_STATUS here after
     * commit(): PENDING_USER_ACTION means "show the confirmation dialog whose
     * intent is in EXTRA_INTENT", SUCCESS means the app was replaced (the
     * process is being killed - so the install-complete alert is posted from
     * here, which is the last moment anything can be said), anything else is a
     * failure.
     * Must be a declared receiver (the system targets it explicitly).
     */
    class InstallStatusReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status =
                intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            // The session answered, so the viewer's attempt is over and the
            // background pipeline may own the next one again (see
            // [manualInstallInFlight]). Done before the branches, because every
            // one of them is an answer.
            finishManualInstall()
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    // IntentCompat, not Intent.getParcelableExtra(String, Class):
                    // the two-arg form is API 33, and this app's floor is 26.
                    val confirm = IntentCompat.getParcelableExtra(
                        intent,
                        Intent.EXTRA_INTENT,
                        Intent::class.java
                    )
                    if (silentInstallInFlight) {
                        // A background install that Android would not take
                        // silently: leave the staged APK exactly where it is and
                        // hand the decision back to the viewer. The tap path is
                        // unchanged, so nothing is lost but the convenience.
                        silentInstallInFlight = false
                        Log.i(TAG, "background install needs the user: leaving it staged")
                        val apk = stagedApk(context)
                        if (apk != null) {
                            // waitingForIdle = true, because nothing was handed
                            // over: Android asked for the viewer and did not get
                            // them. It is exactly the state a press installs
                            // from, and the dialog reads it as "ready" rather
                            // than as "installing" (the dead end of the
                            // 2026-12-08 field report: a dialog that said it was
                            // installing while the file sat there waiting).
                            state.value = UpdateState.ReadyToInstall(
                                apkFile = apk,
                                versionName = apk.name.removePrefix("kbstream-")
                                    .substringBefore("-build"),
                                versionCode = versionCodeOf(apk),
                                waitingForIdle = true
                            )
                        }
                        return
                    }
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        // The end of the flow the field report was about, so the
                        // timing line is complete here.
                        logTapTrace(System.currentTimeMillis())
                        try {
                            context.startActivity(confirm)
                        } catch (t: Throwable) {
                            Log.e(TAG, "Install confirmation failed to start", t)
                            state.value = UpdateState.Failed(
                                "Couldn't open the install prompt: ${t.message ?: "unknown"}"
                            )
                        }
                    } else {
                        state.value = UpdateState.Failed(
                            "Installer asked for confirmation but sent no dialog"
                        )
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    // The install landed. The next launch announces it from its
                    // versionCode comparison (checkPostUpdatePopup), so the
                    // receiver has no notification or activity to start here:
                    // its job ends at the bookkeeping above.
                    Log.i(TAG, "install session reported success")
                }
                // The two ways a user-facing install stops short. Both are
                // the user's own action (or the device's policy), so they get
                // a sentence instead of the installer's raw status text.
                PackageInstaller.STATUS_FAILURE_ABORTED -> {
                    Log.i(TAG, "install canceled by the user")
                    discardStaged(context, "user cancel")
                    state.value = UpdateState.Failed("Install canceled")
                }
                PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                    Log.w(TAG, "install blocked by the device")
                    // Usually the unknown-sources switch. The file goes too, so
                    // the retry after granting it is a clean one, and the switch
                    // is offered on the press (see [ensureInstallPermission]).
                    discardStaged(context, "install blocked")
                    state.value = UpdateState.Failed(
                        "This device blocked the install. Allow KBStream to install " +
                            "updates, then try again."
                    )
                }
                else -> {
                    val message =
                        intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                            ?: "Install failed (status $status)"
                    Log.e(TAG, "PackageInstaller status $status: $message")
                    discardStaged(context, "installer status $status")
                    state.value = UpdateState.Failed(message)
                }
            }
        }
    }

    private const val TAG = "AppUpdater"

    /** Where a downloaded APK waits for the installer. */
    private const val UPDATES_DIR = "updates"

    /**
     * `...-build<versionCode>.apk`, the name CI publishes and the name the
     * updater writes — parsed on both sides so a staged file can be matched
     * against the installed build (see [clearStaleStagedApk]).
     */
    private val BUILD_NUMBER = Regex("build(\\d+)")

    // Derived from the process-wide base client: the long read window this
    // needs for an APK download stays its own, the sockets and threads do not.
    private val client = BaseHttpClient.derived {
        connectTimeout(15, TimeUnit.SECONDS)
        readTimeout(60, TimeUnit.SECONDS)
    }

    // Launch {} failures funnel here: without a handler an uncaught
    // Throwable on this scope kills the process (the updater runs at every
    // cold start, so a network-stack Error would make the app unlaunchable).
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, t ->
            Log.e(TAG, "update task failed hard", t)
            state.value = UpdateState.Failed(t.message ?: "Update error")
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                t, mapOf("source" to "app_updater_scope")
            )
        }
    )

    val state = MutableStateFlow<UpdateState>(UpdateState.Idle)

    /** True while the one post-update OPEN / DISMISS dialog is waiting to draw. */
    private val _postUpdatePopupPending = MutableStateFlow(false)
    val postUpdatePopupPending: StateFlow<Boolean> = _postUpdatePopupPending.asStateFlow()

    private data class PostUpdateDiagnostic(
        val decision: String,
        val lastSeen: Long,
        val current: Long,
        val pending: Long,
        val queued: String
    )

    private val _postUpdateDiagnostic = MutableStateFlow<PostUpdateDiagnostic?>(null)

    /**
     * The latest release's changelog, kept even when this build is already
     * current. [UpdateState.Available] carries notes only when there IS an
     * update to offer, but Settings → About shows the last changelog either
     * way, so it is captured on every successful check and cleared when the
     * feed has nothing (a 404, or a release with no body).
     */
    val latestChangelog = MutableStateFlow("")

    /**
     * True when the launch-time check found a newer release that the user has
     * NOT dismissed. The Settings row shows the update regardless of dismissal;
     * this gate is for the app-wide popup so "Later" actually stays quiet
     * (same version) instead of popping up on every launch.
     */
    fun isPopupEligible(context: Context): Boolean {
        val s = state.value
        if (s !is UpdateState.Available) return false
        val dismissed = Prefs.file(context, PREFS)
            .getLong(KEY_DISMISSED_CODE, 0L)
        return s.versionCode > dismissed
    }

    /** Remember the offered versionCode so the popup stops re-appearing. */
    fun dismissPopup(context: Context, available: UpdateState.Available) {
        Prefs.file(context, PREFS)
            .edit().putLong(KEY_DISMISSED_CODE, available.versionCode).apply()
    }

    /** Silent launch-time check, throttled to once per 12h. Failures are quiet. */
    fun maybeAutoCheck(context: Context) {
        if (BuildConfig.PLAY_BUILD || BuildConfig.DEBUG) return
        val last = Prefs.file(context, PREFS)
            .getLong(KEY_LAST_CHECK_MS, 0L)
        if (System.currentTimeMillis() - last < AUTO_CHECK_INTERVAL_MS) return
        when (state.value) {
            is UpdateState.Idle, is UpdateState.UpToDate, is UpdateState.Failed -> Unit
            else -> return
        }
        checkForUpdate(context)
    }

    /**
     * Launch-time check from MainActivity: fires whenever this process hasn't
     * checked yet (state still Idle), so reopening the app surfaces a fresh
     * release even when the Application-level 12h throttle would skip. A no-op
     * once any check/update is already in flight (the state guard in
     * [checkForUpdate] makes the race with Application.onCreate harmless).
     */
    fun checkOnLaunch(context: Context) {
        if (state.value != UpdateState.Idle) return
        checkForUpdate(context)
    }

    fun checkForUpdate(context: Context) {
        // A Play build has no self-update: REQUEST_INSTALL_PACKAGES is stripped
        // from its merged manifest, so the offer could only end in a failed
        // install (and asking for it is a Play policy risk). The check is a
        // no-op rather than an offer that cannot be accepted - the Settings row
        // is hidden on the same flag.
        //
        // A debug build is the side-by-side testing install: a `.debug`
        // applicationId and the debug signing key, so the release APK this feed
        // serves could never be installed over it. The check is a no-op for the
        // same reason, and its own updates come from the CI artifact.
        if (BuildConfig.PLAY_BUILD || BuildConfig.DEBUG) return
        when (state.value) {
            is UpdateState.Checking, is UpdateState.Downloading -> return
            is UpdateState.ReadyToInstall -> return // APK already staged
            else -> Unit
        }
        Prefs.file(context, PREFS)
            .edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()
        state.value = UpdateState.Checking
        scope.launch {
            try {
                val installedCode = installedVersionCode(context)
                val release = fetchLatestRelease()
                if (release == null) {
                    latestChangelog.value = ""
                    state.value = UpdateState.UpToDate
                    return@launch
                }
                // Read the changelog before any "nothing to install" exit
                // below: About shows it regardless of whether this build is
                // behind the release.
                latestChangelog.value = releaseChangelog(release)
                val apkAsset = assets(release)
                    .firstOrNull {
                        it.optString("name").endsWith(".apk") &&
                            it.optString("browser_download_url").isNotBlank()
                    }
                if (apkAsset == null) {
                    state.value = UpdateState.UpToDate
                    return@launch
                }
                val meta = fetchMetadata(release)
                if (meta == null || meta.versionCode <= installedCode) {
                    state.value = UpdateState.UpToDate
                    return@launch
                }
                // Per-ABI feed (spec 2026-12-08, F3): the metadata names one
                // APK per ABI plus a universal fallback, and this device takes
                // the first of ITS OWN ABIs that is published. A release with
                // no such list (any release before this one) keeps exactly the
                // old choice - the first `.apk` asset and the top-level hash.
                val pick = UpdateAssetSelection.pick(
                    Build.SUPPORTED_ABIS.toList(),
                    meta.assets
                )
                val chosen = pick?.let { wanted ->
                    assets(release).firstOrNull {
                        it.optString("name") == wanted.name &&
                            it.optString("browser_download_url").isNotBlank()
                    }
                }
                state.value = UpdateState.Available(
                    versionName = meta.versionName,
                    versionCode = meta.versionCode,
                    notes = releaseNotes(release),
                    downloadUrl = (chosen ?: apkAsset).optString("browser_download_url"),
                    sizeBytes = when {
                        chosen != null && pick.sizeBytes > 0L -> pick.sizeBytes
                        else -> apkAsset.optLong("size", -1L)
                    },
                    sha256 = pick?.sha256 ?: meta.sha256
                )
                rememberOffer(
                    context,
                    meta.versionCode,
                    meta.versionName,
                    (chosen ?: apkAsset).optString("browser_download_url"),
                    pick?.sha256 ?: meta.sha256,
                    releaseNotes(release)
                )
                // The download nobody has to watch for (spec 2026-12-08, F2).
                // Enqueued, not started: WorkManager owns the retry, the network
                // constraint and the wake-up, and an update check must never
                // leave a socket open behind the viewer's back.
                scheduleBackgroundDownload(context)
            } catch (t: Throwable) {
                // A canceled check is not a failed one: let the cancellation
                // through instead of parking a Failed state the UI would show.
                if (t is CancellationException) throw t
                state.value = UpdateState.Failed(t.message ?: "Network error")
            }
        }
    }

    /**
     * The viewer's own press (spec 2026-12-08: "one tap on Update/Install ->
     * download -> Android's prompt, in one continuous flow").
     *
     * Two things the press may never do, both of them field reports of
     * 2026-12-08:
     *
     * - Download what is already here. The background download stages the APK
     *   under this exact name, and the old code deleted that directory and
     *   re-fetched it, which is the prompt "taking forever". [UpdateTapReuse]
     *   answers whether the staged file is the offered build, and a yes goes
     *   straight to the installer.
     * - Race the background. A queued download would write the same path (and
     *   a second session would install it), so the press cancels that work
     *   first. Cancelling is cheap and idempotent; the background path
     *   re-queues itself on the next check.
     *
     * And a third, from the launch-popup report: it may not restart a download
     * that is already running. At a launch the check raises the popup and
     * queues the background download at the same moment, so the press lands
     * mid-fetch; adopting that download (see [BackgroundDownload]) is what keeps
     * the flow continuous instead of starting the tens of megabytes again.
     *
     * The idle gate is not consulted anywhere here: it exists for an install
     * nobody asked for, and this one was asked for.
     */
    fun downloadAndInstall(context: Context, available: UpdateState.Available) {
        // On a sideload install Android refuses the install until the viewer has
        // granted this app "install unknown apps", and a first update used to
        // dead-end at a blocked install with no way to reach the switch. Ask
        // first, open the switch, and leave the press's own file staged so the
        // next press installs without downloading anything again.
        if (!ensureInstallPermission(context)) return
        // This press owns the flow until the installer answers (see
        // [manualInstallInFlight]): a background stage that finishes meanwhile
        // must not replace the progress with a second INSTALL NOW.
        manualInstallInFlight = true
        val dir = File(context.cacheDir, UPDATES_DIR)
        val staged = UpdateTapReuse.stagedFor(dir, available.versionCode, available.sha256)
        if (staged != null) {
            startTapTrace(staged.name, staged.length())
            cancelBackgroundWork(context, available.versionCode)
            state.value = UpdateState.ReadyToInstall(
                apkFile = staged,
                versionName = available.versionName,
                versionCode = available.versionCode
            )
            handOff(context, staged, available.notes)
            return
        }
        // A background download for this exact build may already be running -
        // at a launch it almost always is, because the check that raises the
        // popup also queues one. Ride it: the press waits for the same file,
        // keeps its progress on screen, and installs the moment it verifies.
        backgroundDownload
            ?.takeIf { it.versionCode == available.versionCode }
            ?.let { inFlight ->
                adoptBackgroundDownload(context, dir, available, inFlight)
                return
            }
        // The cellular data saver covers the self-update as well as playback: an
        // APK is tens of megabytes, and starting one on a phone's data plan
        // without being asked is exactly what the saver exists to prevent (see
        // AppPreferences.getCellularDataSaver). The refusal is loud - a Failed
        // state carrying the reason, which the Settings row and the popup both
        // show - because a silent no-op on an Update press reads as a broken
        // updater, and the viewer can simply turn the saver off. Checked after
        // the staged-file shortcut: installing a file already on disk spends no
        // data at all.
        if (AppPreferences.getCellularDataSaver(context) &&
            NetworkMetering.isMetered(context)
        ) {
            finishManualInstall()
            state.value = UpdateState.Failed(
                "Connected over cellular - turn off the data saver in Settings to download updates"
            )
            return
        }
        startTapTrace(available.downloadUrl.substringAfterLast('/'), available.sizeBytes)
        cancelBackgroundWork(context, available.versionCode)
        beginDownload(context, dir, available)
    }

    /** Puts the press's own download on screen (0%) and starts it. */
    private fun beginDownload(context: Context, dir: File, available: UpdateState.Available) {
        state.value = UpdateState.Downloading(
            percent = 0,
            versionName = available.versionName,
            versionCode = available.versionCode
        )
        scope.launch { downloadNow(context, dir, available) }
    }

    /** The press's own download: fetch, verify, hand to the installer. */
    private suspend fun downloadNow(
        context: Context,
        dir: File,
        available: UpdateState.Available
    ) {
        try {
            dir.apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            noteDownloadStart()
            // Whatever was pending is being replaced by this download.
            clearPendingInstall(Prefs.file(context, PREFS))
            val apk = File(
                dir,
                "kbstream-${available.versionName}-build${available.versionCode}.apk"
            )
            download(
                url = available.downloadUrl,
                target = apk,
                expectedSha256 = available.sha256,
                versionName = available.versionName,
                versionCode = available.versionCode
            )
            state.value = UpdateState.ReadyToInstall(
                apkFile = apk,
                versionName = available.versionName,
                versionCode = available.versionCode
            )
            noteDownloadEnd()
            handOff(context, apk, available.notes)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            // A failed attempt still reports its stages: the line is the only
            // way the next report can tell a slow download from a slow
            // installer without guessing.
                            noteDownloadEnd()
                logTapTrace(System.currentTimeMillis())
                finishManualInstall()
                state.value = UpdateState.Failed(t.message ?: "Download failed")
        }
    }

    /**
     * Waits for the running background download instead of starting a second one
     * (spec 2026-12-08, the launch popup).
     *
     * The queued idle INSTALL is cancelled - it is the one that must never race
     * this - but the download is not: it becomes the press's download. Its
     * percent reports keep reaching the dialog through [state], so the flow is
     * continuous, and the install happens the moment the file verifies, with no
     * idle gate and no second attempt.
     */
    private fun adoptBackgroundDownload(
        context: Context,
        dir: File,
        available: UpdateState.Available,
        inFlight: BackgroundDownload
    ) {
        inFlight.adoptedByPress = true
        startTapTrace(available.downloadUrl.substringAfterLast('/'), available.sizeBytes)
        com.kennyb1201.kbstream.work.UpdateInstallWorker.cancel(context)
        if (state.value !is UpdateState.Downloading) {
            state.value = UpdateState.Downloading(
                percent = 0,
                versionName = available.versionName,
                versionCode = available.versionCode
            )
        }
        scope.launch {
            val apk = inFlight.finished.await()
            if (apk != null) {
                state.value = UpdateState.ReadyToInstall(
                    apkFile = apk,
                    versionName = available.versionName,
                    versionCode = available.versionCode
                )
                // The tap-to-file wait is this attempt's download, as far as
                // anyone reading the timing line is concerned.
                noteDownloadEnd()
                handOff(context, apk, available.notes)
            } else {
                // The background attempt gave up. The press's own download is
                // the retry, and the only one it needs.
                beginDownload(context, dir, available)
            }
        }
    }

    // ── Background download and the idle install (spec 2026-12-08, F2) ──

    /** Persists what a later (possibly new) process should download. */
    private fun rememberOffer(
        context: Context,
        versionCode: Long,
        versionName: String,
        url: String,
        sha256: String?,
        notes: String
    ) {
        if (url.isBlank() || sha256.isNullOrBlank()) return
        Prefs.file(context, PREFS).edit()
            .putLong(KEY_OFFER_CODE, versionCode)
            .putString(KEY_OFFER_NAME, versionName)
            .putString(KEY_OFFER_URL, url)
            .putString(KEY_OFFER_SHA, sha256)
            .putString(KEY_OFFER_NOTES, clampNotes(notes))
            .apply()
    }

    /** The persisted offer, or null when there is nothing worth downloading. */
    internal fun persistedOffer(context: Context): UpdateState.Available? {
        val prefs = Prefs.file(context, PREFS)
        val code = prefs.getLong(KEY_OFFER_CODE, 0L)
        if (code <= 0L) return null
        val url = prefs.getString(KEY_OFFER_URL, null).orEmpty()
        val sha = prefs.getString(KEY_OFFER_SHA, null).orEmpty()
        if (url.isBlank() || sha.isBlank()) return null
        val installed = runCatching { installedVersionCode(context) }.getOrNull() ?: 0L
        if (code <= installed) {
            clearOffer(prefs)
            return null
        }
        return UpdateState.Available(
            versionName = prefs.getString(KEY_OFFER_NAME, null).orEmpty(),
            versionCode = code,
            notes = prefs.getString(KEY_OFFER_NOTES, null).orEmpty(),
            downloadUrl = url,
            sizeBytes = -1L,
            sha256 = sha
        )
    }

    private fun clearOffer(prefs: android.content.SharedPreferences) {
        prefs.edit()
            .remove(KEY_OFFER_CODE)
            .remove(KEY_OFFER_NAME)
            .remove(KEY_OFFER_URL)
            .remove(KEY_OFFER_SHA)
            .remove(KEY_OFFER_NOTES)
            .apply()
    }

    /**
     * Whether a background attempt may be spent on [versionCode] right now.
     *
     * One attempt per version per [BACKGROUND_ATTEMPT_INTERVAL_MS], and the
     * marker is written when the attempt is SPENT, not when it succeeds: a
     * failure that is retried forever is exactly the loop the spec forbids. The
     * tap path is untouched by it - a viewer who wants it now just presses
     * Install.
     */
    internal fun backgroundAttemptAllowed(context: Context, versionCode: Long): Boolean {
        val prefs = Prefs.file(context, PREFS)
        return UpdateIdleGate.attemptAllowed(
            lastVersionCode = prefs.getLong(KEY_ATTEMPT_CODE, 0L),
            lastAttemptAtMs = prefs.getLong(KEY_ATTEMPT_AT, 0L),
            versionCode = versionCode,
            nowMs = System.currentTimeMillis(),
            intervalMs = BACKGROUND_ATTEMPT_INTERVAL_MS
        )
    }

    internal fun recordBackgroundAttempt(context: Context, versionCode: Long) {
        Prefs.file(context, PREFS).edit()
            .putLong(KEY_ATTEMPT_CODE, versionCode)
            .putLong(KEY_ATTEMPT_AT, System.currentTimeMillis())
            .apply()
    }

    /** Queues the background download for the persisted offer, at most one per day per version. */
    private fun scheduleBackgroundDownload(context: Context) {
        val offer = persistedOffer(context) ?: return
        if (!backgroundAttemptAllowed(context, offer.versionCode)) return
        // Cellular data saver covers this too; the worker re-checks, because the
        // network can change between the enqueue and the run.
        com.kennyb1201.kbstream.work.UpdateDownloadWorker.enqueue(context, offer.versionCode)
    }

    /**
     * The background download itself, run by [com.kennyb1201.kbstream.work.UpdateDownloadWorker].
     *
     * Downloads the persisted offer to the same staging directory the tap path
     * uses (so a tap while it runs simply finds the file), verifies the hash
     * exactly as [download] does, and only then asks whether the box is idle
     * enough to install. Any failure leaves the offer in place for tomorrow and
     * the tap path untouched.
     *
     * Returns true when an install was handed to the system installer.
     */
    internal suspend fun runBackgroundDownload(context: Context): Boolean {
        if (BuildConfig.PLAY_BUILD || BuildConfig.DEBUG) return false
        val offer = persistedOffer(context) ?: return false
        if (!backgroundAttemptAllowed(context, offer.versionCode)) return false
        if (AppPreferences.getCellularDataSaver(context) &&
            NetworkMetering.isMetered(context)
        ) return false
        // One attempt, spent up front: a retry storm is the failure mode the
        // budget exists to prevent, and WorkManager would happily retry.
        recordBackgroundAttempt(context, offer.versionCode)
        // Registered before the first byte is requested, so a press that lands
        // while this runs adopts the download instead of restarting it.
        val handle = BackgroundDownload(offer.versionCode)
        backgroundDownload = handle
        val apk = try {
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
                val target = File(
                    dir,
                    "kbstream-${offer.versionName}-build${offer.versionCode}.apk"
                )
                // A file already staged for this exact version is the previous
                // attempt's success - nothing to re-download.
                if (target.isFile && target.length() > 0L && shaMatches(target, offer.sha256)) {
                    target
                } else {
                    dir.listFiles()?.forEach { it.delete() }
                    download(
                        url = offer.downloadUrl,
                        target = target,
                        expectedSha256 = offer.sha256,
                        versionName = offer.versionName,
                        versionCode = offer.versionCode
                    )
                    target
                }
            }
        } catch (t: Throwable) {
            if (backgroundDownload === handle) backgroundDownload = null
            // Released before the cancellation is rethrown: an adopting press
            // must never be left waiting on a worker that is going away.
            handle.finished.complete(null)
            if (t is CancellationException) throw t
            Log.w(TAG, "background update download failed: ${t.message}")
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                t, mapOf("source" to "app_updater_background_download")
            )
            return false
        }
        if (backgroundDownload === handle) backgroundDownload = null
        if (handle.adoptedByPress) {
            // The viewer's press owns the flow: it installs from this file
            // itself, so nothing is written on its behalf and the idle gate is
            // not consulted at all.
            handle.finished.complete(apk)
            return false
        }
        // The viewer pressed while this was downloading (spec 2026-12-08): the
        // press owns the flow and installs from this file itself, so publishing
        // a waiting state here would replace its progress with a second INSTALL
        // NOW - the field report. The idle gate is not consulted either.
        if (manualInstallInFlight) {
            handle.finished.complete(apk)
            return false
        }
        state.value = UpdateState.ReadyToInstall(
            apkFile = apk,
            versionName = offer.versionName,
            versionCode = offer.versionCode,
            waitingForIdle = true
        )
        val handed = installIfIdle(context)
        handle.finished.complete(apk)
        return handed
    }

    private fun shaMatches(file: File, expected: String?): Boolean = runCatching {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
            .equals(expected.orEmpty().trim(), ignoreCase = true)
    }.getOrDefault(false)

    /**
     * Installs the staged update when nothing the viewer cares about is running
     * (spec 2026-12-08, F2).
     *
     * The gate is [UpdateIdleGate]: no playback, no player session, not in the
     * foreground, and at least its grace period away from the screen. When any
     * of that is unknown the answer is "not now", which costs nothing - the
     * download is staged and the tap path still installs it.
     *
     * Returns true when an install was started.
     */
    fun installIfIdle(context: Context): Boolean {
        if (BuildConfig.PLAY_BUILD) return false
        // A press is in flight: its own session is the install, and a second one
        // here would race it onto the same file (spec 2026-12-08).
        if (manualInstallInFlight) return false
        val apk = stagedApk(context) ?: return false
        val code = BUILD_NUMBER.find(apk.name)?.groupValues?.get(1)?.toLongOrNull()
            ?: return false
        val installed = runCatching { installedVersionCode(context) }.getOrNull() ?: return false
        if (installed >= code) return false
        val idle = UpdateIdleState(
            playbackActive = PlaybackPresence.isActive,
            playerSessionActive = PlaybackPresence.isActive,
            appForeground = AppPresence.isForeground,
            backgroundedForMs = backgroundedForMs(context)
        )
        if (!UpdateIdleGate.mayInstall(idle)) {
            val versionName = apk.name.removePrefix("kbstream-").substringBefore("-build")
            state.value = UpdateState.ReadyToInstall(
                apkFile = apk,
                versionName = versionName,
                versionCode = code,
                waitingForIdle = true
            )
            return false
        }
        PlaybackSessionTrace.note("update: installing build $code while idle")
        val notes = Prefs.file(context, PREFS).getString(KEY_OFFER_NOTES, null).orEmpty()
        return handOff(context, apk, notes, silent = true)
    }

    /**
     * How long the app has been out of the foreground, from the persisted
     * marker first (the only clock a worker process has) and the in-process one
     * as the fallback.
     */
    private fun backgroundedForMs(context: Context): Long {
        if (AppPresence.isForeground) return 0L
        val leftAt = Prefs.file(context, PREFS).getLong(KEY_LEFT_FOREGROUND_AT, 0L)
        if (leftAt > 0L) {
            return (System.currentTimeMillis() - leftAt).coerceAtLeast(0L)
        }
        return AppPresence.backgroundedForMs()
    }

    /** The app came to the front: the idle clock stops. */
    fun noteForeground(context: Context) {
        Prefs.file(context, PREFS).edit().putLong(KEY_LEFT_FOREGROUND_AT, 0L).apply()
    }

    /**
     * The app left the front (spec 2026-12-08, F2).
     *
     * Records when, and - when a download is already staged - queues the one
     * post-grace install attempt. Waiting that long in-process is not an option:
     * an idle TV box gets its app process reclaimed, and the install then never
     * runs. WorkManager wakes for it instead.
     */
    fun noteBackground(context: Context) {
        Prefs.file(context, PREFS).edit()
            .putLong(KEY_LEFT_FOREGROUND_AT, System.currentTimeMillis())
            .apply()
        if (BuildConfig.PLAY_BUILD || BuildConfig.DEBUG) return
        if (persistedOffer(context) == null && stagedApk(context) == null) return
        com.kennyb1201.kbstream.work.UpdateInstallWorker.enqueue(context)
    }

    /** The one staged APK in the update directory, or null. */
    internal fun stagedApk(context: Context): File? {
        val apk = File(context.cacheDir, UPDATES_DIR)
            .listFiles()
            ?.firstOrNull { it.isFile && it.name.endsWith(".apk") && it.length() > 0L }
            ?: return null
        // The hash was checked when the file was downloaded, but a file on disk
        // is not the file that was checked: process death during the rename, a
        // full disk, or a damaged cache all leave something with the right name.
        // Re-hash before it is offered as staged - the cost is one file read
        // against an install that fails with a status code nobody can read.
        val offer = persistedOffer(context)
        if (offer != null && apk.name.endsWith("-build${offer.versionCode}.apk") &&
            !shaMatches(apk, offer.sha256)
        ) {
            Log.w(TAG, "staged update failed its hash check; deleting so the next check re-downloads")
            apk.delete()
            clearPendingInstall(Prefs.file(context, PREFS))
            return null
        }
        return apk
    }

    /**
     * True when this app may start an install, opening the switch when not.
     *
     * API 26 is the app's floor, so `canRequestPackageInstalls` is always the
     * answer. The first intent is the per-app unknown-sources screen; some TV
     * settings builds do not carry it, so app details is the fallback. Neither
     * opening is fatal: the message still says what to change.
     */
    private fun ensureInstallPermission(context: Context): Boolean {
        val allowed = runCatching {
            context.packageManager.canRequestPackageInstalls()
        }.getOrDefault(true)
        if (allowed) return true
        state.value = UpdateState.Failed(
            "Allow KBStream to install updates, then press Update again."
        )
        val opened = runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess || runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
        Log.i(TAG, "install unknown apps not granted; settings opened=$opened")
        return false
    }

    /**
     * Removes the staged APK after an installer failure, so the next check
     * starts from a clean download instead of retrying the same bad file.
     */
    private fun discardStaged(context: Context, reason: String) {
        val removed = File(context.cacheDir, UPDATES_DIR)
            .listFiles()
            ?.count { it.delete() } ?: 0
        clearPendingInstall(Prefs.file(context, PREFS))
        Log.i(TAG, "discarded staged update after $reason (files=$removed)")
    }

    /**
     * Installs a staged APK because the viewer pressed something - the Settings
     * row or the dialog's INSTALL NOW while the file is waiting.
     *
     * The same two rules as [downloadAndInstall]: the idle gate is not
     * consulted (this install was asked for), and the background queue for that
     * version is cancelled first, so a queued install worker cannot open a
     * second session onto the same file. Returns false when nothing is staged,
     * which lets the caller fall back to a fresh download.
     */
    fun installStagedNow(context: Context): Boolean {
        // The staged file is verified below; what a sideload device may also
        // lack is the switch that lets this app install anything at all.
        if (!ensureInstallPermission(context)) return false
        val apk = stagedApk(context) ?: return false
        // Same ownership rule as the download route: no background stage may
        // interrupt the flow this press started.
        manualInstallInFlight = true
        startTapTrace(apk.name, apk.length())
        cancelBackgroundWork(context, versionCodeOf(apk))
        state.value = UpdateState.ReadyToInstall(
            apkFile = apk,
            versionName = apk.name.removePrefix("kbstream-").substringBefore("-build"),
            versionCode = versionCodeOf(apk)
        )
        val notes = Prefs.file(context, PREFS).getString(KEY_OFFER_NOTES, null).orEmpty()
        handOff(context, apk, notes)
        return true
    }

    /**
     * Hands an APK to the installer, turning a failure into a named state.
     *
     * [installApk] falls back to the system prompt when the session is denied,
     * but a session that cannot even be created (or a copy that runs out of
     * space) throws, and an exception on a press is a crash - never a state the
     * viewer can retry from. The message names the stage that failed, and the
     * Retry is the same press again: the APK is still staged, so it costs
     * nothing.
     *
     * Returns true when the handoff was made.
     */
    private fun handOff(
        context: Context,
        apk: File,
        notes: String,
        silent: Boolean = false
    ): Boolean = try {
        installApk(context, apk, notes = notes, silent = silent)
        true
    } catch (t: Throwable) {
        finishManualInstall()
        Log.e(TAG, "install handoff failed", t)
        logTapTrace(System.currentTimeMillis())
        state.value = UpdateState.Failed(
            "Couldn't hand the update to the installer: " +
                "${t.message ?: "unknown error"} - select update to try again"
        )
        false
    }

    /** The build number in a staged APK's name (`build<n>`), or 0. */
    private fun versionCodeOf(apk: File): Long =
        BUILD_NUMBER.find(apk.name)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    /**
     * Stops the background pipeline for [versionCode] before a manual install
     * starts. Two downloaders writing one path is how a verified APK becomes a
     * hash mismatch, and two sessions is two prompts.
     */
    private fun cancelBackgroundWork(context: Context, versionCode: Long) {
        com.kennyb1201.kbstream.work.UpdateDownloadWorker.cancel(context, versionCode)
        com.kennyb1201.kbstream.work.UpdateInstallWorker.cancel(context)
    }

    /**
     * Installs a downloaded APK. PackageInstaller session first; falls back to
     * the system install prompt when the session is denied (update-ownership).
     */
    fun installApk(
        context: Context,
        apk: File,
        notes: String = "",
        /**
         * True when nobody is at the screen (the idle install). Android then
         * decides whether the session may land silently; if it asks for a
         * confirmation instead, the receiver leaves the APK staged rather than
         * opening a dialog from the background.
         */
        silent: Boolean = false
    ) {
        // The install kills this process. Persist the CURRENT Supabase
        // refresh token first — a background auto-refresh since the last
        // save would leave the stored token spent, and the post-update cold
        // start would then fail refresh-token reuse detection and sign the
        // user out.
        com.kennyb1201.kbstream.data.sync.SupabaseSync.persistSessionBeforeProcessExit()
        // Remember what is being installed BEFORE the handoff: whether this
        // install works is only knowable from the next launch, and this marker
        // is what lets that launch say so.
        recordPendingInstall(context, apk, notes = notes)
        noteCommit()
        silentInstallInFlight = silent
        try {
            sessionInstall(context, apk)
        } catch (denied: SecurityException) {
            intentInstall(context, apk)
        } catch (denied: IllegalStateException) {
            intentInstall(context, apk)
        }
    }

    /**
     * The launch-time post-update check (spec 2026-12-17, F1/F2).
     *
     * Runs before [confirmInstallOnLaunch] so the pending-install marker can
     * still prove the seed case (first build carrying this feature, arrived via
     * the in-app updater). Compares the running versionCode with the device's
     * last-seen code, so an update by Play or sideload is caught too.
     *
     * A package-manager failure seeds nothing and shows nothing: an unreadable
     * version is not proof of an increase. On SHOW, both keys are committed
     * synchronously before the shell can compose the dialog, so a crash in the
     * next frame still leaves the pending code behind and the next launch asks
     * again.
     */
    fun checkPostUpdatePopup(context: Context) {
        val info = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        if (info == null) {
            checkPostUpdatePopup(
                context = context,
                current = 0L,
                firstInstallTime = 0L,
                lastUpdateTime = 0L,
                packageReadable = false
            )
        } else {
            checkPostUpdatePopup(
                context = context,
                current = versionCodeOf(info),
                firstInstallTime = info.firstInstallTime,
                lastUpdateTime = info.lastUpdateTime,
                packageReadable = true
            )
        }
    }

    internal fun checkPostUpdatePopup(
        context: Context,
        current: Long,
        firstInstallTime: Long,
        lastUpdateTime: Long,
        packageReadable: Boolean = true
    ) {
        val prefs = Prefs.file(context, PREFS)
        val lastSeen = prefs.getLong(KEY_LAST_SEEN_VERSION_CODE, 0L)
        val pendingPopup = prefs.getLong(KEY_POST_UPDATE_POPUP_PENDING_CODE, 0L)
        if (!packageReadable) {
            _postUpdatePopupPending.value = false
            recordPostUpdateDiagnostic(
                decision = PostUpdatePopupRules.Decision.NONE,
                lastSeen = lastSeen,
                current = 0L,
                pending = pendingPopup
            )
            return
        }
        val marker = prefs.getLong(KEY_PENDING_INSTALL_CODE, 0L)
        val decision = PostUpdatePopupRules.decide(
            lastSeen = lastSeen,
            pendingPopup = pendingPopup,
            current = current,
            firstInstallTime = firstInstallTime,
            lastUpdateTime = lastUpdateTime,
            pendingInstallCode = marker
        )
        when (decision) {
            PostUpdatePopupRules.Decision.SHOW -> {
                // commit(), not apply(): this must survive the process dying in
                // the next frame, before the dialog is even drawn.
                prefs.edit()
                    .putLong(KEY_LAST_SEEN_VERSION_CODE, current)
                    .putLong(KEY_POST_UPDATE_POPUP_PENDING_CODE, current)
                    .commit()
                _postUpdatePopupPending.value = true
            }
            PostUpdatePopupRules.Decision.SEED,
            PostUpdatePopupRules.Decision.DOWNGRADE -> {
                prefs.edit()
                    .putLong(KEY_LAST_SEEN_VERSION_CODE, current)
                    .commit()
                _postUpdatePopupPending.value = false
            }
            PostUpdatePopupRules.Decision.NONE -> {
                _postUpdatePopupPending.value = false
            }
        }
        val pendingAfter = when (decision) {
            PostUpdatePopupRules.Decision.SHOW -> current
            else -> pendingPopup
        }
        recordPostUpdateDiagnostic(decision, lastSeen, current, pendingAfter)
    }

    /**
     * Clears the queued popup after OPEN, DISMISS, Back or a scrim tap. The
     * last-seen code already equals the running build, so this version never
     * asks again and no path can show it twice after an answer.
     */
    fun dismissPostUpdatePopup(context: Context) {
        Prefs.file(context, PREFS).edit()
            .remove(KEY_POST_UPDATE_POPUP_PENDING_CODE)
            .commit()
        _postUpdatePopupPending.value = false
    }

    private fun recordPostUpdateDiagnostic(
        decision: PostUpdatePopupRules.Decision,
        lastSeen: Long,
        current: Long,
        pending: Long
    ) {
        _postUpdateDiagnostic.value = PostUpdateDiagnostic(
            decision = decision.diagnosticWord,
            lastSeen = lastSeen,
            current = current,
            pending = pending,
            queued = "none"
        )
    }

    /** Captured at the popup's first composition; diagnostics only. */
    internal fun notePostUpdatePopupQueued(queued: String) {
        val current = _postUpdateDiagnostic.value ?: return
        if (current.queued == "none") {
            _postUpdateDiagnostic.value = current.copy(queued = queued.ifBlank { "none" })
        }
    }

    /** One line for the diagnostics paste (F6), never version names or notes. */
    internal fun postUpdatePopupDiagnosticLine(): String {
        val d = _postUpdateDiagnostic.value ?: PostUpdateDiagnostic(
            decision = PostUpdatePopupRules.Decision.NONE.diagnosticWord,
            lastSeen = 0L,
            current = BuildConfig.VERSION_CODE.toLong(),
            pending = 0L,
            queued = "none"
        )
        val pendingWord = if (d.pending > 0L) d.pending.toString() else "none"
        return "update.popup: decision=${d.decision} lastSeen=${d.lastSeen} " +
            "current=${d.current} pending=$pendingWord queued=${d.queued}"
    }

    /**
     * Called once per launch, before any update check: if the running build is
     * at least the one that was handed to the installer, that install landed,
     * raise [UpdateState.Updated] for Settings' copy, and clear the marker.
     *
     * Silent when the handoff is still pending (the prompt is waiting, or the
     * user waved it away) and when the marker is older than
     * [PENDING_INSTALL_TTL_MS]. Reads the package manager, so a failure there
     * leaves the marker alone rather than guessing. It no longer drives a
     * dialog; [checkPostUpdatePopup] owns the one launch confirmation.
     */
    fun confirmInstallOnLaunch(context: Context) {
        val prefs = Prefs.file(context, PREFS)
        val pendingCode = prefs.getLong(KEY_PENDING_INSTALL_CODE, 0L)
        if (pendingCode <= 0L) return
        val stampedAt = prefs.getLong(KEY_PENDING_INSTALL_AT, 0L)
        if (System.currentTimeMillis() - stampedAt > PENDING_INSTALL_TTL_MS) {
            clearPendingInstall(prefs)
            return
        }
        val installed = runCatching { installedVersionCode(context) }.getOrNull() ?: return
        if (installed < pendingCode) return // handed off, not landed yet
        val versionName = prefs.getString(KEY_PENDING_INSTALL_NAME, null).orEmpty()
        clearPendingInstall(prefs)
        state.value = UpdateState.Updated(
            versionName = versionName.ifBlank { "build $pendingCode" },
            versionCode = installed,
            notes = prefs.getString(KEY_PENDING_INSTALL_NOTES, null).orEmpty()
        )
    }

    /**
     * Consumes a state the user has finished with — the one-shot [Updated]
     * confirmation, an [ReadyToInstall] handoff they want off the screen (the
     * package-installer fallback reports nothing back, so that dialog would
     * otherwise have no way out), or a [Failed] they have read. A no-op for
     * everything else: [Available], [Downloading] and [Checking] are states
     * the app owns, not the user.
     */
    fun acknowledge() {
        when (state.value) {
            is UpdateState.Updated,
            is UpdateState.ReadyToInstall,
            is UpdateState.Failed -> state.value = UpdateState.Idle
            else -> Unit
        }
    }

    /**
     * Records the build being handed to the installer, keyed off the staged
     * file's own name (`kbstream-<versionName>-build<versionCode>.apk` — the
     * name [downloadAndInstall] writes, and the one CI publishes). A name that
     * carries no build number is left unrecorded: there is nothing to verify
     * against later, and a guess would announce the wrong version.
     *
     * Internal, with [atMs] injectable, so the confirmation's two-sided
     * contract (report a landed install, stay quiet about a pending or expired
     * one) can be pinned without an installer.
     */
    internal fun recordPendingInstall(
        context: Context,
        apk: File,
        notes: String = "",
        atMs: Long = System.currentTimeMillis()
    ) {
        val code = BUILD_NUMBER.find(apk.name)?.groupValues?.get(1)?.toLongOrNull() ?: return
        val name = apk.name.removePrefix("kbstream-").substringBefore("-build")
        Prefs.file(context, PREFS).edit()
            .putLong(KEY_PENDING_INSTALL_CODE, code)
            .putString(KEY_PENDING_INSTALL_NAME, name)
            .putLong(KEY_PENDING_INSTALL_AT, atMs)
            // The release notes ride the marker: an install kills the process,
            // so this is the only way what the offer said can reach the launch
            // that announces the install landed. Clamped like every other use
            // of the body, since it is finally drawn in a dialog.
            .putString(KEY_PENDING_INSTALL_NOTES, clampNotes(notes))
            .apply()
    }

    private fun clearPendingInstall(prefs: android.content.SharedPreferences) {
        prefs.edit()
            .remove(KEY_PENDING_INSTALL_CODE)
            .remove(KEY_PENDING_INSTALL_NAME)
            .remove(KEY_PENDING_INSTALL_AT)
            .remove(KEY_PENDING_INSTALL_NOTES)
            .apply()
    }

    // ── Internals ──────────────────────────────────────────────────

    /**
     * Deletes a staged update APK that is not newer than the installed build,
     * returning whether anything went.
     *
     * `cacheDir/updates` is cleared before each download, so it only ever holds
     * one file — but that one file is a whole signed APK (tens of megabytes,
     * and an unsigned debug build is over a hundred), and it survives the case
     * that matters: the download succeeded, the user dismissed the install
     * prompt, and the build was installed by some other route afterwards. That
     * leftover is never downloaded again and never needed, because an update is
     * only ever offered when it is strictly newer than the installed code.
     *
     * Refuses to touch anything while a download or an install is pending:
     * the staged file is handed to PackageInstaller by path, so deleting it
     * under an in-flight install would break the install rather than save the
     * space. The comparison is `<=` on purpose — an APK for exactly the
     * installed build is already spent.
     */
    fun clearStaleStagedApk(context: Context): Boolean {
        val current = state.value
        if (current is UpdateState.Downloading || current is UpdateState.ReadyToInstall) {
            return false
        }
        val dir = File(context.cacheDir, UPDATES_DIR)
        if (!dir.isDirectory) return false
        val installed = runCatching { installedVersionCode(context) }.getOrNull() ?: return false

        var removed = false
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            // An unreadable build number goes too: nothing can install from a
            // name the updater itself could not parse, and that is exactly what
            // a half-written or renamed leftover looks like.
            val built = BUILD_NUMBER.find(file.name)?.groupValues?.get(1)?.toLongOrNull()
            if ((built == null || built <= installed) && file.delete()) removed = true
        }
        if (removed) Log.i(TAG, "cleared a staged update APK (installed=$installed)")
        return removed
    }

    private fun installedVersionCode(context: Context): Long =
        versionCodeOf(context.packageManager.getPackageInfo(context.packageName, 0))

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()

    /**
     * The release's asset objects, skipping anything malformed.
     *
     * opt* throughout, like the neighbouring release-body reads: a payload
     * whose `assets` is absent (or holds a non-object entry) used to THROW out
     * of [assets], which in [check] skipped both "nothing to install" exits and
     * surfaced as a failed update check, and in [fetchMetadata] aborted before
     * the filename fallback that function exists to provide.
     */
    private fun assets(release: JSONObject): List<JSONObject> {
        val arr = release.optJSONArray("assets") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    /**
     * The release body, as the update row's notes.
     *
     * Trimmed, with the literal `null` org.json hands back for a release that
     * has no body at all treated as no notes — otherwise the row would offer
     * to install the word "null". Clamped to [MAX_NOTES_CHARS] for the reason
     * that constant documents.
     */
    private fun releaseNotes(release: JSONObject): String =
        releaseBody(release, MAX_NOTES_CHARS)

    /**
     * A notes string already extracted from a release, clamped for the same
     * reason [releaseNotes] is: it ends up in a fixed-height row or a dialog.
     */
    private fun clampNotes(notes: String): String =
        if (notes.length <= MAX_NOTES_CHARS) {
            notes.trim()
        } else {
            notes.take(MAX_NOTES_CHARS).trimEnd() + "…"
        }

    /**
     * The same release body, with more room for the About card.
     *
     * [releaseNotes] is clamped tight because the update row sits beside an
     * Install action in a fixed-height row; About is a scrolling pane, so the
     * commit list there may run longer before it is cut.
     */
    private fun releaseChangelog(release: JSONObject): String =
        releaseBody(release, MAX_CHANGELOG_CHARS)

    /** The release body, trimmed and clamped to [maxChars]; "null"/blank = "". */
    private fun releaseBody(release: JSONObject, maxChars: Int): String {
        val body = release.optString("body", "").trim()
        if (body.isEmpty() || body == "null") return ""
        return if (body.length <= maxChars) {
            body
        } else {
            body.take(maxChars).trimEnd() + "…"
        }
    }

    /** Latest non-prerelease release JSON, or null when none exists (404). */
    private fun fetchLatestRelease(): JSONObject? {
        val request = Request.Builder()
            .url(LATEST_URL)
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("GitHub API HTTP ${response.code}")
            val body = response.body ?: return null
            return JSONObject(body.string())
        }
    }

    /** versionCode / versionName / APK hash from the release's metadata.json. */
    private data class ReleaseMeta(
        val versionCode: Long,
        val versionName: String,
        val sha256: String?,
        /**
         * The per-ABI APKs the release publishes, empty for a feed written
         * before they existed (spec 2026-12-08, F3). Order is the file's.
         */
        val assets: List<UpdateApkAsset> = emptyList()
    )

    /**
     * versionCode + versionName from the release's metadata.json asset, with a
     * filename fallback (...-buildN.apk) if that asset is missing or broken.
     * sha256 is the APK's own hash, verified after download; a null here (the
     * filename fallback, i.e. no metadata.json at all) is refused at install
     * time rather than installed unverified — see [download].
     */
    private fun fetchMetadata(release: JSONObject): ReleaseMeta? {
        val metaAsset = assets(release)
            .firstOrNull { it.optString("name") == "metadata.json" }
        if (metaAsset != null) {
            try {
                val metaUrl = metaAsset.optString("browser_download_url")
                if (metaUrl.isNotBlank()) {
                    val request = Request.Builder()
                        .url(metaUrl)
                        .build()
                    client.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            val obj = JSONObject(response.body?.string().orEmpty())
                            val code = obj.getLong("versionCode")
                            val name = obj.optString("versionName", "unknown")
                            val sha = obj.optString("sha256", "").trim()
                            return ReleaseMeta(
                                code,
                                name,
                                sha.takeIf { it.isNotBlank() },
                                readAssets(obj)
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                // Fall through to the filename parse.
            }
        }
        val apkName = assets(release)
            .firstOrNull { it.optString("name").endsWith(".apk") }
            ?.optString("name") ?: return null
        val match = BUILD_NUMBER.find(apkName) ?: return null
        val code = match.groupValues[1].toLongOrNull() ?: return null
        // No metadata.json means no published hash: filename fallback only.
        return ReleaseMeta(code, apkName.substringBefore("-build"), null)
    }

    /**
     * The `assets` array of metadata.json, skipping anything malformed - the
     * same tolerant read [assets] gives the release payload, because a broken
     * entry must not fail an otherwise usable update.
     */
    private fun readAssets(meta: JSONObject): List<UpdateApkAsset> {
        val arr = meta.optJSONArray("assets") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { index ->
            val obj = arr.optJSONObject(index) ?: return@mapNotNull null
            val name = obj.optString("name").trim()
            if (name.isEmpty()) return@mapNotNull null
            UpdateApkAsset(
                name = name,
                abi = obj.optString("abi").trim().takeIf { it.isNotEmpty() },
                sha256 = obj.optString("sha256").trim().takeIf { it.isNotEmpty() },
                sizeBytes = obj.optLong("size", -1L)
            )
        }
    }

    /**
     * Streams [url] to [target], hashing as it goes, then checks the result
     * against [expectedSha256]. Both a mismatch and a MISSING hash delete the
     * file and throw, so an unverified APK never reaches the installer: the CI
     * release always publishes the hash in metadata.json, so a feed without one
     * is a tampered or broken release rather than an ordinary case, and
     * refusing the update is the safer failure.
     */
    private fun download(
        url: String,
        target: File,
        expectedSha256: String?,
        versionName: String,
        versionCode: Long
    ) {
        val request = Request.Builder().url(url).build()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        // Written to a `.part` file and renamed only after the hash matches: a
        // process killed mid-download used to leave a partial file under the
        // final name, which looked staged, failed to install, and was retried
        // forever. `stagedApk` only accepts `.apk`, so a `.part` is never staged.
        val part = File(target.parentFile, "${target.name}${UpdateDownloadRules.PART_SUFFIX}")
        part.delete()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Download HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty download body")
            val total = body.contentLength()
            // Before the first byte: a download that cannot fit must not fill
            // the phone and then fail while the installer copies it.
            val usable = runCatching { target.parentFile?.usableSpace ?: 0L }.getOrDefault(0L)
            if (!UpdateDownloadRules.hasRoom(usable, total)) {
                throw IOException(UpdateDownloadRules.spaceMessage(usable, total))
            }
            var done = 0L
            var lastPercent = -1
            var lastEmitBytes = 0L
            body.byteStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        // With a known size, one emission per whole percent (a
                        // hundredth of the window). Without one the percentage
                        // would never move at all, so fall back to byte spacing
                        // and let the UI show the running total instead.
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        val emit = if (total > 0) {
                            percent != lastPercent
                        } else {
                            done - lastEmitBytes >= UNKNOWN_TOTAL_STEP_BYTES
                        }
                        if (emit) {
                            lastPercent = percent
                            lastEmitBytes = done
                            state.value = UpdateState.Downloading(
                                percent = percent,
                                downloadedBytes = done,
                                totalBytes = total,
                                versionName = versionName,
                                versionCode = versionCode
                            )
                        }
                    }
                }
            }
        }

        if (!expectedSha256.isNullOrBlank()) {
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                part.delete()
                throw IOException(
                    "Update failed its integrity check (SHA-256 mismatch)"
                )
            }
            if (!part.renameTo(target)) {
                part.delete()
                throw IOException("Downloaded update could not be saved")
            }
            Log.i(TAG, "update APK verified (sha256=$actual)")
        } else {
            // Fail closed. See the note above: the publish workflow always
            // writes sha256 into metadata.json, so its absence means the feed
            // was tampered with or is broken — not a reason to install a build
            // we cannot verify.
            part.delete()
            throw IOException(
                "Update refused: the release published no SHA-256 to verify against"
            )
        }
    }

    private fun sessionInstall(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val sessionId = installer.createSession(
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        )
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("kbstream.apk", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            // Status callback: the system reports back to the receiver, which
            // launches the confirmation dialog when required. (commit()'s
            // IntentSender is NOT shown to the user — that was the old bug.)
            val statusIntent = Intent(ACTION_INSTALL_STATUS)
                .setPackage(context.packageName)
            val pi = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE_INSTALL,
                statusIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pi.intentSender)
        }
    }

    // ACTION_INSTALL_PACKAGE is deprecated (the PackageInstaller session above
    // is the modern path) but it is the only fallback when a session could not
    // be created, and it still works on every API this app ships to.
    @Suppress("DEPRECATION")
    private fun intentInstall(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.updateprovider", apk
        )
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setData(uri)
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK
            )
        context.startActivity(intent)
    }
}
