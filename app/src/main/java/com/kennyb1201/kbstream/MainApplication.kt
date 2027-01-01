package com.kennyb1201.kbstream

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.bitmapFactoryMaxParallelism
import coil3.disk.directory
import coil3.svg.SvgDecoder
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.kennyb1201.kbstream.data.memory.ImageCacheBudget
import com.kennyb1201.kbstream.data.memory.ImageCacheRelease
import com.kennyb1201.kbstream.data.memory.ImageCacheTrim
import com.kennyb1201.kbstream.data.memory.MemoryPressure
import com.kennyb1201.kbstream.data.memory.ReleaseTier
import com.kennyb1201.kbstream.data.memory.releaseImageMemoryCache
import com.kennyb1201.kbstream.data.memory.trimImageMemoryCache
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.bingecat.BingeCatRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.trakt.TraktRepository
import com.kennyb1201.kbstream.data.reporting.ImageLoadTrace
import com.kennyb1201.kbstream.data.sports.SportsPrewarm
import com.kennyb1201.kbstream.data.reporting.UiFrameTrace
import com.kennyb1201.kbstream.data.reporting.CrashReporter
import com.kennyb1201.kbstream.data.reporting.CrashReportPrefs
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import com.kennyb1201.kbstream.data.reporting.PlaybackDeathMarker
import com.kennyb1201.kbstream.data.reporting.ProcessExitRecord
import com.kennyb1201.kbstream.data.reporting.ProcessStartTrace
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.youtube.KBStreamDownloader
import com.kennyb1201.kbstream.data.youtube.NewPipeManager
import com.kennyb1201.kbstream.data.youtube.TrailerPlayerLauncher
import com.kennyb1201.kbstream.work.AddonManifestRefreshWorker
import com.kennyb1201.kbstream.work.CacheMaintenanceWorker
import com.kennyb1201.kbstream.work.NewEpisodeWorker
import com.kennyb1201.kbstream.work.OutboxFlushWorker
import com.kennyb1201.kbstream.work.ReminderWorker
import com.kennyb1201.kbstream.work.SimklSyncWorker
import com.kennyb1201.kbstream.work.WorkPolicies
import com.kennyb1201.kbstream.work.SportsNotificationWorker
import com.kennyb1201.kbstream.work.TorBoxLibraryWorker
import com.kennyb1201.kbstream.work.TvdbPrefetchWorker
import com.kennyb1201.kbstream.work.TvdbUpdatesWorker
import dagger.hilt.android.HiltAndroidApp
import io.sentry.android.core.SentryAndroid
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.kennyb1201.kbstream.data.runCatchingCancellable

@HiltAndroidApp
class MainApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {

    // ── The graph's singletons ───────────────────────────────────────────────
    // Spec 2026-11-22, item 3. The application hosts the graph and is an
    // injection point of its own, so the startup steps below replay against the
    // same BingeCat queue and addon list every screen uses. Hilt fills these in
    // before onCreate's body runs.
    @Inject lateinit var addonManager: AddonManager
    @Inject lateinit var bingecatRepository: BingeCatRepository
    @Inject lateinit var kbStreamDownloader: KBStreamDownloader
    @Inject lateinit var tmdbRepository: TmdbRepository
    @Inject lateinit var addonRepository: AddonRepository
    @Inject lateinit var traktRepository: TraktRepository

    override fun onCreate() {
        super.onCreate()
        // Start the clock the diagnostics perf block measures startup against.
        // Must stay first: everything below is part of the launch cost.
        com.kennyb1201.kbstream.data.reporting.PerfTrace.markAppStart()
        ProcessStartTrace.markReason("application")
        PerfTrace.installMainLooperWatchdog()
        // Attach the application context BEFORE anything lazy can build the
        // shared addon HTTP client: its 20MB disk cache resolves cacheDir here.
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext =
            applicationContext
        // Form factor, resolved before any activity exists. One artifact ships
        // to both TVs and phones (the self-updater downloads this same APK),
        // so every mobile branch reads this rather than a build variant. It
        // only drives orientation today; the TV composables are untouched.
        FormFactor.init(this)
        // The player preference stores, decoded in the background while the
        // rest of startup runs (spec 2026-11-22, DataStore). Every prefs read in
        // the app now goes through one shim whose first touch is a disk read;
        // this pays for the two stores the launch path is about to read.
        com.kennyb1201.kbstream.data.settings.AppPreferences.warm(this)
        com.kennyb1201.kbstream.data.settings.AppLanguage.configure(this)
        com.kennyb1201.kbstream.data.youtube.YouTubeClients.configure(this)
        // Crash-report consent is read synchronously before Sentry starts; warm
        // its DataStore first so that read is not the first disk touch.
        com.kennyb1201.kbstream.data.reporting.CrashReportPrefs.warm(this)
        // Round 2 C5: every prefs store this device already has is decoded on
        // the IO scope before the first composition can touch it, so a screen's
        // first read is not a runBlocking disk decode on the main thread.
        com.kennyb1201.kbstream.data.settings.prefs.Prefs.warmAll(this)
        // The two Simkl 429 parks, read back before anything can trigger a drain
        // (spec 2026-11-19, Simkl quota F1): a TV that updates or reboots during
        // a 16-hour park must not spend a quota call re-learning it.
        com.kennyb1201.kbstream.data.simkl.installSimklParkStores(this)
        // The account's DAILY budget (spec 2026-12-01): the persisted spend and
        // learned envelope, read back before any leg can spend. A restart on the
        // same UTC day must resume the count - the Nov 30 evening update started
        // a fresh process with the quota already spent, and a memory-only count
        // would have read 0 a minute later.
        com.kennyb1201.kbstream.data.simkl.installSimklDailyBudget(this)
        // The same for every other rate-limited leg (spec 2026-11-20): BingeCat's
        // reads and writes, Kitsu's reads and writes, AniList, MAL and Trakt.
        // A restart must not re-learn a 429 by firing the fan-out that earned
        // it - which is exactly what the 0.9.407 paste showed happening.
        com.kennyb1201.kbstream.data.network.installRateLimitParkStores(
            this,
            traktRepository
        )
        // Build fingerprint, logged before anything that can fail. The question
        // every device test turns on is "which build is this?": a logcat full of
        // behavior from a stale APK wastes the whole session, and a suppression
        // record written by an older build reads as a live bug. Log.i survives
        // release minification — -assumenosideeffects strips only Log.v/Log.d.
        Log.i(
            "APP_BUILD",
            "KBStream ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})" +
                " sha=${BuildConfig.GIT_SHA}"
        )
        // Foreground presence for the idle update install (spec 2026-12-08,
        // F2). Application-level, not MainActivity's own onStart/onStop: the
        // player is a separate Activity, so MainActivity stops on every
        // playback start - exactly the confusion KidsTimeGuard's callbacks
        // already avoid. Cheap (two counter writes), and it has to be installed
        // before the first activity starts.
        runCatching {
            registerActivityLifecycleCallbacks(
                object : Application.ActivityLifecycleCallbacks {
                    override fun onActivityStarted(activity: android.app.Activity) {
                        ProcessStartTrace.markReason("activity")
                        ProcessStartTrace.markForeground()
                        val wasForeground =
                            com.kennyb1201.kbstream.data.update.AppPresence.isForeground
                        com.kennyb1201.kbstream.data.update.AppPresence.enter()
                        if (!wasForeground) {
                            scheduleGuideRewarmIfNeeded()
                            // Batch D: cheap app-open staleness check kicks the
                            // background guide refresh early, before guide entry.
                            com.kennyb1201.kbstream.data.iptv.EpgRefreshCatchUp
                                .onAppForeground(this@MainApplication)
                        }
                        com.kennyb1201.kbstream.data.update.AppUpdater.noteForeground(this@MainApplication)
                    }

                    override fun onActivityStopped(activity: android.app.Activity) {
                        com.kennyb1201.kbstream.data.update.AppPresence.exit()
                        if (!com.kennyb1201.kbstream.data.update.AppPresence.isForeground) {
                            com.kennyb1201.kbstream.data.update.AppUpdater.noteBackground(this@MainApplication)
                        }
                    }

                    override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit

                    override fun onActivityResumed(activity: android.app.Activity) = Unit

                    override fun onActivityPaused(activity: android.app.Activity) = Unit

                    override fun onActivitySaveInstanceState(
                        activity: android.app.Activity,
                        state: android.os.Bundle
                    ) = Unit

                    override fun onActivityDestroyed(activity: android.app.Activity) = Unit
                }
            )
        }.onFailure { Log.w("APP_START", "update presence callbacks not installed", it) }
        com.kennyb1201.kbstream.data.sync.SupabaseSync.appContextRef =
            java.lang.ref.WeakReference(applicationContext)
        // Crash reporting FIRST so every step below is observable.
        runCatching { initCrashReporting() }
        // NewPipe's transport, installed with the graph's downloader instead of
        // one the extractor builds for itself on the first trailer resolve
        // (spec 2026-11-22, item 3). NewPipe.init only assigns a static, so this
        // is a couple of field writes, not work.
        runCatching { NewPipeManager.install(kbStreamDownloader) }.onFailure {
            // Warning: a trailer resolve would then throw where it used to
            // silently build a second OkHttp stack, and a field capture has to
            // be able to name that before it becomes a mystery crash.
            Log.w("APP_START", "NewPipe transport not installed", it)
        }
        // The trailer ladder's TMDB, same shape and same reason: it runs from
        // static surfaces (hero focus, detail entry, the player's press) and used
        // to reach for the accessor (spec 2026-11-22, item 3).
        runCatching { TrailerPlayerLauncher.install(tmdbRepository) }.onFailure {
            Log.w("APP_START", "trailer TMDB not installed", it)
        }
        // YouTube PO-token minting for trailers, installed once with the app
        // context. Nothing is created here: the WebView is built only when a
        // trailer resolve asks for a token, and the youtube_po_token_enabled
        // preference (default on) is read per call. Without this line the
        // extractor's provider is the null one and resolves exactly as before.
        runCatching {
            com.kennyb1201.kbstream.data.youtube.PoTokens.install(
                com.kennyb1201.kbstream.data.youtube.WebViewPoTokenProvider.from(
                    applicationContext
                )
            )
        }.onFailure {
            // Warning, not debug: without an install the extractor silently
            // resolves tokenless, which is exactly the kind of degradation a
            // field capture has to be able to name (Fire OS hides debug logs).
            Log.w("APP_START", "YouTube PO token provider not installed", it)
        }
        // Startup isolation: an exception thrown from Application.onCreate
        // kills the process before any Activity exists — on a TV that is a
        // black screen for ~2s, then the launcher. Each step is independent
        // (sync, workers, addon refresh, update check); losing any one of
        // them degrades a feature, but must never take down the launch.
        // runCatching catches Throwable, covering Error subclasses that the
        // inner try/catch(Exception) blocks cannot see.
        // Phone-as-a-remote (spec 2026-11-13). The TV advertises itself over NSD
        // and serves its own LAN address; a phone never starts a server, it only
        // discovers. Both sides install the key injector, which is inert until an
        // activity is in front. Off the launch path: enumerating interfaces and
        // binding a socket is I/O, and nothing on the first frame needs it.
        runCatching {
            com.kennyb1201.kbstream.data.remote.RemoteKeyInjector.install(this)
            if (FormFactor.isTv) {
                startupScope.launch {
                    ProcessStartTrace.awaitFirstForeground()
                    ProcessStartTrace.noteRemote()
                    com.kennyb1201.kbstream.data.remote.RemoteControlRuntime
                        .start(this@MainApplication)
                }
            } else {
                // The other end of that channel (spec 2026-11-16, F1): a phone that
                // has already paired resumes that TV on launch and keeps the socket
                // up, so its Detail page's PLAY ON TV button reflects something real
                // instead of only working while the Remote screen happened to be
                // open. An unpaired phone starts nothing - no socket, no scan - and
                // discovery stays the Remote screen's and the reconnect's business.
                startupScope.launch {
                    ProcessStartTrace.awaitFirstForeground()
                    ProcessStartTrace.noteRemote()
                    com.kennyb1201.kbstream.data.remote.RemoteClientProvider
                        .get(this@MainApplication)
                        .keepConnected()
                }
            }
        }.onFailure {
            com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                it, mapOf("source" to "app_create_remote_start")
            )
        }
        // F3 (spec 2026-12-18): session restore is I/O and nothing on the
        // first frame needs it; keep it off the launch path.
        startupScope.launch {
            ProcessStartTrace.awaitFirstForeground()
            runCatching { com.kennyb1201.kbstream.data.sync.SupabaseSync.init(this@MainApplication) }
                .onFailure {
                    com.kennyb1201.kbstream.data.reporting.CrashReporter.recordNonFatal(
                        it, mapOf("source" to "app_create_supabase_init")
                    )
                }
        }
        // Everything below this point is scheduling and bookkeeping:
        // WorkManager enqueues (each a write into WorkManager's own database),
        // four SharedPreferences files read for their throttles, and two
        // throttled checks. None of it can change what the first frame shows,
        // and as main-thread I/O it sat directly in front of that first frame
        // on every cold start. One hop to the IO pool takes the whole chain off
        // the launch path; the steps keep their individual isolation, and each
        // is timed into PerfTrace so the cost stays visible (see Diagnostics)
        // rather than assumed.
        startupScope.launch {
            // A2 (fifth sweep): background-started processes do only their own
            // job and crash init; foreground warm/bookkeeping waits for the
            // first Activity ON_START.
            ProcessStartTrace.awaitFirstForeground()
            // F7.8 (smoothness round 2): the two first-rail warms start at once;
            // the bookkeeping chain below waits past the first frame.
            startupScope.launch {
                ProcessStartTrace.noteWarm("catalog")
                runCatchingCancellable {
                    PerfTrace.timedSuspend("startup.catalogWarm") {
                        addonManager
                            .warmHomeCatalogCache()
                    }
                }.onFailure { error ->
                    CrashReporter.recordNonFatal(
                        error,
                        mapOf("source" to "app_create_catalog_warm")
                    )
                }
            }
            startupScope.launch {
                ProcessStartTrace.noteWarm("pinned")
                runCatchingCancellable {
                    PerfTrace.timedSuspend("startup.pinnedWarm") {
                        com.kennyb1201.kbstream.data.home.HomePinnedWarm.warm(
                            this@MainApplication,
                            tmdbRepository,
                            addonRepository
                        )
                    }
                }.onFailure { error ->
                    CrashReporter.recordNonFatal(
                        error,
                        mapOf("source" to "app_create_pinned_warm")
                    )
                }
            }
            kotlinx.coroutines.delay(STARTUP_DEFER_MS)
            // The queues a dead process left behind (spec 2026-12-02). All six
            // used to run in the SYNCHRONOUS body above, which is the one place
            // a launch must not spend time: each is a preferences read per queue
            // at best, and the first one of them also drags WorkManager's own
            // initialisation onto the launch path. Nothing on the first frame
            // reads a drained queue, so they belong beside the other disk work -
            // one hop to IO, timed as one step so the paste still names the cost.
            //
            // A taste queue parked by an earlier session gets its retry here (spec
            // audit 2026-11-18, Data H1): a grant adopted from account sync or a
            // token refreshed in the background never goes through the connect
            // screen, so nothing ever drained what the profile had queued.
            //
            // Simkl's COMPLETIONS (spec 2026-11-20, F2) and BingeCat's (spec audit
            // 2026-11-18, Data M2) follow: a completion queued during a playback
            // park outlives the session that watched the episode, and app start is
            // the one place the app can see that a park recorded before the last
            // exit may now be over. Then the BingeCat favorites (spec 2026-11-29,
            // audit G11) and the two queues that made Trakt and MDBList the odd
            // ones out (audit G10 F1/F2). Every one of them is silent when its
            // queue is empty, unmapped, unapproved or parked.
            startupStep("startup.drains", "app_create_queue_drains") {
                runCatching {
                    com.kennyb1201.kbstream.data.library.TasteRatingSubmission
                        .requestDrain(applicationContext)
                }
                runCatching {
                    com.kennyb1201.kbstream.data.simkl.SimklCompletionSubmission
                        .requestDrain(applicationContext)
                }
                runCatching {
                    bingecatRepository.schedulePendingHistoryFlush()
                }
                runCatching {
                    bingecatRepository.schedulePendingFavoritesFlush()
                }
                runCatching {
                    com.kennyb1201.kbstream.data.trakt.TraktCompletionQueue
                        .requestDrain(applicationContext)
                }
                runCatching {
                    com.kennyb1201.kbstream.data.mdblist.MdbListCompletionQueue
                        .requestDrain(applicationContext)
                }
                // Spec 2026-12-13, F2: a tracker remove parked by the last
                // session was the one queue missing here. It only ran when the
                // next unmark parked another one, so a show unmarked before a
                // force-stop kept its tracker row until something else asked.
                // Silent when the queue is empty or every entry is parked.
                runCatching {
                    com.kennyb1201.kbstream.data.trackers.PendingTrackerRemovesDrain
                        .requestDrain(applicationContext)
                }
                // Batch H6: marks parked before a tracker was connected (or
                // that failed offline) get the same app-start retry door.
                runCatching {
                    com.kennyb1201.kbstream.data.trackers.PendingTrackerMarksDrain
                        .requestDrain(applicationContext)
                }
            }
            // Notification channels must exist before anything posts, and this is
            // the earliest point that is not the launch path: nothing can post
            // before the app has been in the foreground, which is long after this
            // IO hop. Same reason as the drains above.
            startupStep("startup.notificationChannels", "app_create_notification_channels") {
                com.kennyb1201.kbstream.data.notifications.NotificationCenter
                    .ensureChannels(applicationContext)
            }
            // A detail row cached from wrong upstream data outlives its TTL, and a
            // parked bucket answers from its caches however old they are - so
            // correcting TMDB's data needs this side too: drop any known-poisoned
            // row that still holds its bad value, so the next read refetches the
            // corrected one (spec 2026-11-30, F1). Off the launch path, and
            // isolated like the steps below.
            runCatching {
                com.kennyb1201.kbstream.data.tmdb.TmdbCacheRepairs
                    .run(this@MainApplication)
            }.onFailure {
                CrashReporter.recordNonFatal(
                    it,
                    mapOf("source" to "startup.tmdbCacheRepair")
                )
            }
            // The launch after a death. A process killed under playback - an OOM
            // kill at the player's memory peak, a vendor codec abort, a native
            // crash whose handler never ran - leaves nothing behind: the viewer
            // is back on the launcher and Sentry has no event, because no code
            // of ours got to run. [PlaybackDeathMarker] is the one record that
            // survives that, so a marker still on disk here IS the previous
            // session's death. Reported first: it is the only step in this chain
            // whose subject cannot be reconstructed later.
            startupStep("startup.playbackDeath", "app_create_playback_death") {
                // The OS's account of how the previous process ended, read
                // ONCE and unconditionally.
                //
                // It used to be read only inside the playback-death branch
                // below, so a process the system ended WITHOUT a playback
                // session left no trace anywhere: no marker (nothing was
                // playing), nothing in Sentry (a system kill is not an
                // exception, an ANR or a signal), and therefore nothing in the
                // diagnostics export either. The field report that made this
                // concrete was the Trakt public-lists page on a 1.7 GB TCL,
                // which killed the app on open and vanished without a record.
                // The platform's exit history is the one place that death is
                // written down, so it is read here for every launch.
                val exit = ProcessExitRecord.previous(applicationContext)
                if (exit != null && !exit.deliberate) {
                    // Deliberate exits - force-stop, an update, a permission
                    // change, the app switching itself off - are not deaths and
                    // would be pure noise in the export. Everything else is
                    // recorded, including the crash / native-signal / ANR
                    // reasons Sentry already has a stack for: one line here
                    // names the cause beside it, and nothing is sent to the
                    // crash feed.
                    CrashReporter.recordEvent(
                        "process_exit",
                        "previous process: ${exit.label}"
                    )
                }
                PlaybackDeathMarker.consume(applicationContext)?.let { death ->
                    // The marker proves the session never finished; the exit
                    // read above says why (see ProcessExitRecord), and that
                    // answer decides whether this is a death at all: an app the
                    // installer replaced mid-session leaves the same marker a
                    // native abort does.
                    when {
                        exit?.deliberate == true -> CrashReporter.recordEvent(
                            // Force-stopped, updated, or switched off on purpose:
                            // worth a line in the diagnostics export (it explains
                            // a session that stopped mid-episode) and nothing in
                            // the crash feed.
                            "playback_process_death_deliberate",
                            death.sentence(exit)
                        )
                        exit?.alreadyReported == true -> CrashReporter.recordEvent(
                            // A Java crash, a native signal or an ANR is a death
                            // the crash reporter already sent, with a stack; the
                            // marker only owes the diagnostics export the facts
                            // that stack cannot carry (which session, how far in).
                            // Reporting it as a non-fatal too is how one death
                            // became two issues (Sentry ANDROID-1J, whose entire
                            // content was the signal recorded against ANDROID-1K),
                            // so the sentence is retained here and not sent.
                            "playback_process_death_reported",
                            death.sentence(exit)
                        )
                        death.wasOnScreen -> CrashReporter.recordNonFatal(
                            PlaybackDeathMarker.DeathReport(death.sentence(exit)),
                            mapOf(
                                "source" to "playback_process_death",
                                "engine" to death.engine,
                                "stage" to death.stage,
                                // A splash has three waits and the sentence says
                                // which one; the tag makes them filterable, so
                                // the next death of this class can be read
                                // against its own phase (ANDROID-1S).
                                "phase" to death.phase.ifBlank { "none" },
                                "process_exit" to (exit?.label ?: "unknown")
                            ),
                            // The sentence carries the title and source host,
                            // so default Sentry grouping made every show and
                            // stream a separate issue. Group by the playback
                            // class instead; title and host stay in the event.
                            fingerprint = listOf(
                                "playback-death",
                                death.engine,
                                death.stage,
                                death.phase.ifBlank { "none" }
                            )
                        )
                        else -> CrashReporter.recordEvent(
                            // Backgrounded: the system reclaiming a paused player
                            // is ordinary - the external engine is background by
                            // design for the whole film - so it belongs in the
                            // diagnostics export, not in the crash feed.
                            "playback_process_death_background",
                            death.sentence(exit)
                        )
                    }
                }
            }
            startupStep("startup.simklWorker", "app_create_simkl_worker") {
                scheduleSimklPeriodicSync()
            }
            // Durable sync outbox: retry anything stranded by a previous
            // process death (an offline write that never reached the cloud).
            // The worker is network-gated and survives the app being closed.
            startupStep("startup.outboxFlush", "app_create_outbox_flush_worker") {
                OutboxFlushWorker.enqueue(applicationContext)
            }
            // Offline downloads (mobile only). Builds the download manager and
            // resumes whatever a previous process left in flight, and does
            // nothing at all on a television: nothing there can enqueue a
            // download, so there is nothing to resume and no reason to start the
            // service (spec §8). Runs before the periodic workers because a
            // download's own service is what keeps the transfer moving.
            startupStep("startup.downloads", "app_create_downloads") {
                com.kennyb1201.kbstream.data.download.DownloadsManager
                    .start(this@MainApplication)
            }
            startupStep("startup.newEpisodeWorker", "app_create_new_episode_worker") {
                scheduleNewEpisodeChecks()
            }
            startupStep("startup.reminderWorker", "app_create_reminder_worker") {
                scheduleReminderAlerts()
            }
            startupStep("startup.torboxLibraryWorker", "app_create_torbox_library_worker") {
                scheduleTorBoxLibrarySync()
            }
            // Followed-team game reminders. Armed only when the toggle is on
            // and at least one team is followed (following is the opt-in), so
            // a viewer who never used the hub's FAVORITES tab never wakes for
            // it. Also what re-arms the round across a process restart.
            startupStep("startup.sportsReminderWorker", "app_create_sports_reminder_worker") {
                SportsNotificationWorker.syncScheduleForPrefs(applicationContext)
            }
            startupStep("startup.addonWorker", "app_create_addon_worker") {
                scheduleAddonManifestRefresh()
            }
            // TVDB maintenance (spec 2026-12-14, F5/F6): the daily updates
            // round (bounded, tracked shows only) and the user-key Continue
            // Watching prefetch (verified user key only; built-in key never
            // enqueues it). Both are background-priority and yield to any
            // foreground TVDB call.
            startupStep("startup.tvdbWorkers", "app_create_tvdb_workers") {
                TvdbUpdatesWorker.schedule(applicationContext)
                TvdbUpdatesWorker.enqueueOnStartIfUserKey(applicationContext)
                TvdbPrefetchWorker.enqueueForUserKey(applicationContext)
            }
            // Storage: the TMDB JSON cache is the app's only unbounded disk
            // store, and deleting rows from it never gave the file's space
            // back. Both halves are handled here - the budget on the write
            // path, and the VACUUM that only a background pass can take the
            // lock for - with a one-off run so an install that already grew
            // gets reclaimed now rather than at the next daily tick.
            startupStep("startup.cacheMaintenance", "app_create_cache_maintenance") {
                CacheMaintenanceWorker.schedule(applicationContext)
            }
            // IPTV guide: enqueue the periodic EPG refresh. The only caller
            // used to be the cloud-sync prefs applier, so a guide configured in
            // the app itself never got a background refresh and went stale
            // between manual ones. No-op when no guide is configured (the
            // worker returns success on a blank epg_url), and WorkManager
            // persists the request across process death, so this covers the app
            // being closed.
            startupStep("startup.epgWorker", "app_create_epg_worker") {
                com.kennyb1201.kbstream.data.iptv.EpgRefreshScheduler
                    .schedule(applicationContext)
            }
            // ...and the third guide path (spec 2026-11-16): when a title ends
            // and the player closes, a stale guide gets a one-time refresh then,
            // instead of waiting for a 6h tick that a playing television keeps
            // deferring. Arming it here rather than in a player is what makes it
            // fire on BOTH engines and from the hero's trailer player too - the
            // listener lives on the write gate, not on an activity.
            startupStep("startup.epgCatchUp", "app_create_epg_catch_up") {
                com.kennyb1201.kbstream.data.iptv.EpgRefreshCatchUp
                    .install(applicationContext)
            }
            // Launch-time auto-update: picks up addon manifest changes on the
            // first launch after any restart. Throttled internally (shared with
            // the periodic worker) so frequent app relaunches don't spam every
            // manifest URL.
            //
            // This is only HALF the automatic path. It fires on PROCESS
            // creation, and a TV box keeps the process alive for weeks once it
            // is warm, so a long-lived install would rely on WorkManager alone
            // - which is exactly what does not run on time on Fire OS. The
            // other half is the same call from the foreground transition (see
            // MainActivity.onStart), which costs one throttled prefs read on
            // every return to the app.
            startupStep("startup.addonRefresh", "app_create_addon_launch_refresh") {
                addonManager
                    .refreshInstalledAddonsSoon()
            }
            // Open the stream disk cache once here, off the first playback's
            // path. SimpleCache construction reads its SQLite metadata; doing it
            // from createPlayer() put that on the first play's TTFF frame (perf
            // audit, players #10). The cache stays process-wide after this, so
            // playback only takes the existing singleton.
            startupScope.launch {
                runCatchingCancellable {
                    com.kennyb1201.kbstream.data.player.StreamDiskCache
                        .get(this@MainApplication)
                }
            }
            // Home rails pinned to a Library list: check that the list still
            // exists at the service that holds it. A list deleted on a website
            // has no event behind it - the absence from a read is the only
            // signal - so without this a dead pin waited for the viewer to open
            // the Library. Its own launch, and the launcher does nothing at all
            // when no remote list is pinned (see LibraryHomeRailReconcile), so
            // the launch path never pays for a network read it does not need.
            startupScope.launch {
                runCatchingCancellable {
                    PerfTrace.timedSuspend("startup.homeRailReconcile") {
                        com.kennyb1201.kbstream.data.library.LibraryHomeRailReconcile
                            .runOnce(
                                this@MainApplication,
                                traktRepository,
                                bingecatRepository
                            )
                    }
                }.onFailure { error ->
                    CrashReporter.recordNonFatal(
                        error,
                        mapOf("source" to "app_create_home_rail_reconcile")
                    )
                }
            }
            // The stored continue-watching rows of older builds name their
            // shows by the id the CATALOG handed out rather than TMDB's (see
            // HistoryRootMigration). Every read re-roots them, so playback is
            // already correct; this is the one-shot repair of the ROWS, so the
            // sync layer stops handing those stale ids to other devices. Its
            // own launch: it resolves each show's verified root, and the steps
            // after it are disk work that must not queue behind that.
            startupScope.launch {
                runCatchingCancellable {
                    PerfTrace.timedSuspend("startup.historyRootMigration") {
                        com.kennyb1201.kbstream.data.history.HistoryRootMigration
                            .runOnce(
                                this@MainApplication,
                                tmdbRepository
                            )
                    }
                }.onFailure { error ->
                    CrashReporter.recordNonFatal(
                        error,
                        mapOf("source" to "app_create_history_root_migration")
                    )
                }
            }
            // Self-update: if an install was handed to the system installer
            // before this process existed, record it for Settings' Updated
            // copy. Runs first so the record outranks the 12h check below.
            startupStep("startup.updateConfirm", "app_create_update_confirm") {
                com.kennyb1201.kbstream.data.update.AppUpdater
                    .confirmInstallOnLaunch(this@MainApplication)
            }
            // Self-update: quiet GitHub-release check at most every 12h; only
            // downloads when the user accepts the prompt in Settings.
            startupStep("startup.updateCheck", "app_create_update_check") {
                com.kennyb1201.kbstream.data.update.AppUpdater
                    .maybeAutoCheck(this@MainApplication)
            }
            // Play build only: adopt an update Play downloaded while this
            // process was not running. A flexible download outlives the app,
            // so without this the file would sit downloaded until someone
            // opened Settings; `begin` hands it to Play, which installs it on
            // the restart the viewer confirms. A no-op on every other build,
            // on a debug install, and on a television (see PlayUpdater).
            startupStep("startup.playUpdate", "app_create_play_update") {
                com.kennyb1201.kbstream.data.update.PlayUpdater
                    .begin(this@MainApplication)
            }
        }

        // The launch window, split (spec 2026-12-02). `startup.mainCreate`
        // measures this method's first line to the first Activity's onCreate,
        // and the 13:10 paste read 42525ms there while every step recorded above
        // was under 6s.
        //
        // The residue is in two places this file cannot see: the synchronous
        // body just finished (this figure), and the platform's work between this
        // method returning and the Activity being created - which is where every
        // ContentProvider initialiser runs, always AFTER Application.onCreate,
        // once more for WorkManager's SQLite open unless its initialiser is
        // removed (it is - see the manifest). MainActivity records the second
        // half as `startup.launchGap`.
        PerfTrace.markAppCreateDone()
        PerfTrace.sinceAppStartMs().takeIf { spent -> spent >= 0L }?.let { spent ->
            PerfTrace.record("startup.appCreate", spent)
        }
    }

    /**
     * WorkManager's configuration, supplied ON DEMAND instead of by its
     * ContentProvider initialiser (spec 2026-12-02).
     *
     * `androidx.startup`'s `WorkManagerInitializer` runs during the
     * ContentProvider phase, which is after `Application.onCreate` and before
     * the first Activity - the same window `startup.mainCreate` measures - and
     * it opens `androidx.work.workdb` on the calling thread. On this class of
     * box that database is the largest thing the launch touches, and every
     * enqueue below then costs a millisecond because the work is already done.
     *
     * With the initialiser removed (see the `tools:node="remove"` in
     * AndroidManifest) and this configuration supplied, WorkManager initialises
     * on the first `getInstance` instead - and every one of those in this app
     * runs on [startupScope] or inside a worker, not on the launch path.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    /**
     * Launch-time work that does not have to finish before the first frame.
     *
     * Dispatched to IO because every step is disk or database work (WorkManager
     * enqueues and prefs reads), and because nothing here is read by the UI
     * until long after the first frame. The Application outlives every screen,
     * so the scope is never canceled; SupervisorJob keeps one failing step
     * from taking the rest of the chain down with it.
     */
    private val startupScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Serializes bitmap-cache trims off the main thread. Coil's own
     * ComponentCallbacks2 walks the LRU on the calling thread, and that walk
     * ANR'd an idle Fire TV (ANDROID-38); this executor replaces it.
     */
    private val imageTrimExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "kbstream-image-trim").apply { isDaemon = true }
        }

    /** F7.8: non-essential startup bookkeeping waits past the first frame. */
    private val STARTUP_DEFER_MS = 1_500L

    /**
     * One launch step: isolated, and timed into PerfTrace.
     *
     * An exception here must degrade a single feature and never the launch
     * (Application.onCreate throwing kills the process before any Activity
     * exists -- on a TV that is a black screen, then the launcher), so this
     * keeps the runCatching that every call site used to spell out.
     */
    private fun startupStep(label: String, source: String, block: () -> Unit) {
        runCatching { PerfTrace.timed(label, block) }
            .onFailure { CrashReporter.recordNonFatal(it, mapOf("source" to source)) }
    }

    /**
     * Crash reporting via Sentry. Only initializes when a DSN was baked into
     * the build (SENTRY_DSN in local.properties or the CI environment) AND
     * this process is not a JVM unit test (see CrashReporter.isJvmUnitTest);
     * without either, the app behaves exactly as before and a Robolectric run
     * cannot report into the production project.
     *
     * Native (NDK) crashes are covered by this same call, and deliberately so:
     * `io.sentry:sentry-android` depends on `io.sentry:sentry-android-ndk`,
     * which bundles sentry-native as libsentry.so for all four ABIs, and
     * SentryAndroid.init installs io.sentry.android.core.NdkIntegration as
     * soon as it finds io.sentry.android.ndk.SentryNdk on the classpath. That
     * is the half that matters on the devices this ships to — libmpv, the
     * software FFmpeg decoder, the MediaCodec shim and the Dolby Vision
     * compat layer all run native code, and a native abort (SIGSEGV/SIGABRT)
     * never becomes a Java exception for CrashReporter to see.
     *
     * Two edits would silently take it away again, so they are written down
     * here: an `exclude group: "io.sentry"` (the kind added to drop a
     * transitive module such as sentry-android-replay) or a switch to
     * `sentry-android-core` removes the native half with no build or runtime
     * signal, and the manifest meta-data `io.sentry.ndk.enable = false`
     * disables it outright. Native frames come back symbolicated only when the
     * Sentry Gradle plugin uploads the native debug symbols (uploadNativeSymbols
     * in the sentry block of app/build.gradle.kts, off by default) — without
     * them the crash is still reported, with addresses instead of function
     * names.
     */
    private fun initCrashReporting() {
        // Field report 2026-12-12 (TCL, Android 12, armeabi-v7a): the Tink keyset
        // could not be built at all, this line made every store session-only, and
        // the app signed the viewer out on every restart. A release build no
        // longer refuses the plain fallback; SecureTokenStore retries the
        // keystore on each launch, persists to its private file meanwhile, and
        // reports the mode and the exception class that caused it.
        // (Nothing to set here: the store's own default is the one release uses.)
        // Refuses for a build with no DSN baked in, for any JVM unit test even
        // when one is, and when the viewer has switched crash reports off (F5) - 
        // see CrashReporter.shouldInitCrashReporting.
        if (
            !CrashReporter.shouldInitCrashReporting(
                BuildConfig.SENTRY_DSN,
                CrashReportPrefs.enabled(this)
            )
        ) {
            return
        }
        SentryAndroid.init(this) { options ->
            options.dsn = BuildConfig.SENTRY_DSN
            // Build identity on every event: crash reports aggregate per
            // release in the dashboard and each one pins the exact build
            // number + commit, so a report maps to the APK that produced it.
            // CI stamps VERSION_CODE/VERSION_NAME/GIT_SHA (build.gradle.kts).
            options.release = "kbstream@${BuildConfig.VERSION_NAME}"
            options.dist = BuildConfig.VERSION_CODE.toString()
            options.setTag("git_sha", BuildConfig.GIT_SHA.take(10))

            // Performance tracing, at a deliberately low rate. Until now only
            // CRASHES left the device, so a slow rail, a stuttering player or a
            // sync that quietly takes 40 s had no signal at all - the app-side
            // PerfTrace ring buffer only exists in this process. Tracing turns
            // those into spans keyed by the same release/dist above, which is
            // what makes "only slow on this one TV" answerable.
            //
            // 10%: these are 1.7 GB TV boxes, and full sampling would put a
            // measurable SDK cost on the exact devices being diagnosed. 10% of
            // many thousands of sessions is plenty to read a percentile from,
            // and it keeps the transaction quota bounded.
            options.tracesSampleRate = 0.1
            // Scrub the TEXT of everything that leaves the device. supabase-kt
            // request exceptions embed the full request URL and headers --
            // bearer token included -- in the exception message (see the note
            // in SupabaseSync.recordSyncError), and the raw Throwable is what
            // gets captured, so the event is kept and only its message text is
            // rewritten. The stack trace -- the reason the report exists -- is
            // untouched. See Redaction for what is masked.
            options.beforeSend = io.sentry.SentryOptions.BeforeSendCallback { event, _ ->
                event.message?.let { message -> message.message = Redaction.text(message.message) }
                event.exceptions?.forEach { exception ->
                    exception.value = Redaction.text(exception.value)
                }
                // m38: the message and the exception value were the only text
                // scrubbed. The extras and the tag values travel with the same
                // event and can carry a URL, a header or a token just as easily -
                // structural today (no leaking call site was found), which is
                // exactly the time to close it rather than after the first leak.
                // The stack trace stays untouched. `extras` (not `extra`) is the
                // map accessor on SentryBaseEvent; `getExtra(key)` is the single
                // -key getter and `extra` is a private field.
                event.extras?.let { extras ->
                    extras.keys.toList().forEach { key ->
                        val value = extras[key]
                        if (value is String) extras[key] = Redaction.text(value)
                    }
                }
                event.tags?.let { tags ->
                    tags.keys.toList().forEach { key ->
                        val value = tags[key]
                        if (value != null) tags[key] = Redaction.text(value)
                    }
                }
                event
            }
            // PERFORMANCE events were the hole in the scrub above (F5):
            // `beforeSend` never runs for them, so a transaction name, a span
            // description or a span's data map could carry the URL of an add-on
            // manifest or an IPTV provider - and those embed account
            // credentials in the path or the query. Only the host is kept: it
            // answers "which service was slow", which is the whole point of the
            // span, and carries nobody's account.
            // The protocol objects this callback receives (SentryTransaction,
            // SentrySpan) expose their name, description and data READ-ONLY, so
            // there is nothing here to rewrite. The rule is applied instead of
            // a scrub: a transaction whose name, span descriptions or span data
            // carry anything below a host is DROPPED. Perf data is a 10% sample
            // and losing one is invisible; a provider password in a span is
            // not.
            options.beforeSendTransaction =
                io.sentry.SentryOptions.BeforeSendTransactionCallback { transaction, _ ->
                    val name = runCatching { transaction.transaction }.getOrNull()
                    val spans = transaction.spans.orEmpty()
                    val unsafe = !Redaction.isHostOnlySafe(name) ||
                        spans.any { span ->
                            !Redaction.isHostOnlySafe(span.description) ||
                                span.data?.values?.any { value ->
                                    value is String && !Redaction.isHostOnlySafe(value)
                                } == true
                        }
                    if (unsafe) null else transaction
                }
            // Breadcrumbs carry text too, and a future logcat/HTTP integration
            // would route Log.* and request URLs through here without any other
            // code change, so they get the same scrub.
            options.beforeBreadcrumb = io.sentry.SentryOptions.BeforeBreadcrumbCallback { crumb, _ ->
                crumb.message = Redaction.text(crumb.message)
                crumb.data?.let { data ->
                    data.keys.toList().forEach { key ->
                        val value = data[key]
                        if (value is String) crumb.setData(key, Redaction.text(value))
                    }
                }
                crumb
            }
        }
    }

    override fun newImageLoader(context: android.content.Context): ImageLoader {
        return ImageLoader.Builder(context)
            // Off by default, and on purpose. The two places this loader is
            // asked for art are a rail or a grid - hundreds of tiles a session
            // on a 1.7 GB box - and a fade on every one of them reads as
            // flicker on a 10-foot UI while it costs a per-tile animation the
            // user is about to scroll past. The few surfaces where the fade is
            // the intended look (the hero backdrop, the Detail hero, the
            // pre-playback splash) opt back in on their own ImageRequest.
            // Coil applies a request's own crossfade over this default, so
            // opting in is a one-liner at the call site.
            .crossfade(false)
            // F1 (2026-11-20): RGB_565 for every image that has no alpha.
            //
            // The walk-median diagnosis put the TCL's remaining jank on decode
            // VOLUME against a 48 MB cache that turns over mid-scroll: the same
            // posters were decoded, evicted and decoded again. 565 halves the
            // bytes per bitmap, so the same cache holds roughly twice the tiles
            // (fewer evictions, fewer re-decodes) and each decode copies half
            // as much memory on a weak SoC.
            //
            // The hero-class surfaces opt back OUT per request (see the
            // crossfade note above: they are exactly the requests that ask for
            // a fade). Banding is what 565 costs on a smooth gradient, and a
            // full-bleed backdrop is the one place it would be visible at ten
            // feet. Posters and tiles have neither the gradient nor the size.
            .allowRgb565(true)
            // F3 (2026-11-20): cap parallel decodes at four. Unbounded
            // parallelism lets a rail's worth of decodes compete with the main
            // thread on this class of hardware; four keeps a fill moving while
            // leaving the frame alone.
            .bitmapFactoryMaxParallelism(
                com.kennyb1201.kbstream.data.memory.ImageDecodeParallelism.forTotalRam(
                    com.kennyb1201.kbstream.data.memory.PlayerMemoryBudget.of(context).totalRamBytes
                )
            )
            // Software bitmaps by DEFAULT, with hardware as a per-request opt-in
            // (2026-11-21).
            //
            // This was `.allowHardware(!getSoftwareImageBitmaps(context))` - a
            // global switch - until the TCL A/B showed what a global one costs:
            // hardware decoding was faster per image (worst decode 2647ms ->
            // 1258ms) but took back the app's ability to reclaim memory, because
            // an evicted hardware bitmap's pixels are native and no GC pressure
            // follows its eviction. 53MB of evicted-but-alive art sat outside the
            // 48MB budget and the system trimmed the rail mid-scroll.
            //
            // The rails are the volume, so they are what stays software; the
            // full-bleed backdrops opt in through
            // `ImageRequest.allowBackdropHardware(context)` (see BackdropArt),
            // which is where the decode actually shows and where churn is a few
            // images per screen.
            .allowHardware(false)
            // TV browsing shows hundreds of posters/backdrops; a generous
            // memory cache keeps tiles resident so re-scrolling a rail never
            // re-decodes (the default is a small fraction of free RAM).
            .memoryCache(
                coil3.memory.MemoryCache.Builder()
                    .maxSizeBytes(imageMemoryCacheBytes(context))
                    .build()
            )
            // The same number, reported beside the hero counts (spec 2026-12-08,
            // F5): the paste could read `hero 38 MB` but not what the hero was
            // allowed to hold, so the budget could not be judged against it.
            .also { imageMemoryCacheBytes(context).let { bytes ->
                com.kennyb1201.kbstream.data.reporting.ImageLoadTrace.noteCacheBudget(bytes)
            } }
            // Coil 3 ships NO default disk cache — without this every app
            // restart re-downloads every poster/backdrop over the network,
            // which on a TV means slow, half-populated rails after relaunch.
            // Sized from usable storage: ~2% with a 64 MB floor and a
            // 256 MB ceiling so small-stick devices stay reasonable. The floor
            // was 32 MB until the 0.9.650 paste (image pipeline) read
            // `storage caches: image_cache=31MB` - i.e. sitting ON the floor -
            // beside `image: loads: network=273 disk=130` in one 142 s session:
            // the disk held a couple of hundred pictures, the session wanted
            // more than that, and everything past it has to be fetched again on
            // the next launch. See [imageDiskCacheBytes].
            .diskCache(
                coil3.disk.DiskCache.Builder()
                    .directory(
                        java.io.File(
                            context.applicationContext.cacheDir,
                            "image_cache"
                        )
                    )
                    .maxSizeBytes(imageDiskCacheBytes(context))
                    .build()
            )
            // KB badge packs commonly ship .svg chip art; without this
            // decoder those badges silently fail to render (blank chips).
            .components {
                add(SvgDecoder.Factory())
                // Round 2 A2: one shared decoder budget for every producer
                // (hero, card, ArtWarm, tile, logo, billboard, prefetch) with
                // a reserved hero slot and step/preemption cancellation.
                add(com.kennyb1201.kbstream.ui.components.DecoderArbiterInterceptor())
                // F4 (2026-11-20): art gets its own HTTP client - wide
                // dispatcher, IPv4-first DNS, TCP_NODELAY, 4/5/8s timeouts and
                // one tighter retry - instead of the shared default one sized
                // for API calls. See ImageHttp for why each part is there.
                add(
                    coil3.network.okhttp.OkHttpNetworkFetcherFactory(
                        callFactory = {
                            com.kennyb1201.kbstream.data.image.imageHttpClient
                        }
                    )
                )
            }
            // F1 of the 2026-11-14 scrolling spec: one count per completed
            // request, by where its pixels came from and how big the bitmap
            // actually was. A session's paste can then tell a warm scroll (hits
            // high, decodes few) from one that re-decoded every card, and can
            // say which sizes the surfaces really asked for - which is the
            // evidence the full-resolution hero bug had no line for (see
            // [ImageLoadTrace]). One branch and one increment per image, not
            // per frame.
            .eventListener(
                object : coil3.EventListener() {
                    // One map entry per in-flight request, kept by request
                    // IDENTITY: Coil hands the same instance to `onStart`,
                    // `resolveSizeEnd` and the result that reaches `onSuccess`.
                    // Removed on every terminal callback.
                    private val inFlight =
                        java.util.IdentityHashMap<
                            coil3.request.ImageRequest,
                            CoilRequestTiming
                            >()

                    override fun onStart(request: coil3.request.ImageRequest) {
                        synchronized(inFlight) {
                            inFlight[request] = CoilRequestTiming(System.nanoTime())
                        }
                    }

                    override fun resolveSizeEnd(
                        request: coil3.request.ImageRequest,
                        size: coil3.size.Size
                    ) {
                        synchronized(inFlight) {
                            inFlight[request]?.let { start ->
                                start.askedWidth = size.width.pixelsOrZero()
                                start.askedHeight = size.height.pixelsOrZero()
                            }
                        }
                    }

                    // The DECODER's own window (0.9.399): Coil brackets the
                    // decoder, not the whole request, so this is the only place
                    // that can say how long decoding an image costs on this box.
                    // `onStart`..bitmap was doing that job and could not: it
                    // includes the disk read and the network, which is why the
                    // field's `decode:` line read `ge16 == ge33 == n` on every
                    // build.
                    override fun decodeStart(
                        request: coil3.request.ImageRequest,
                        decoder: coil3.decode.Decoder,
                        options: coil3.request.Options
                    ) {
                        synchronized(inFlight) {
                            inFlight[request]?.let { start ->
                                start.decodeStartNs = System.nanoTime()
                            }
                        }
                    }

                    override fun decodeEnd(
                        request: coil3.request.ImageRequest,
                        decoder: coil3.decode.Decoder,
                        options: coil3.request.Options,
                        result: coil3.decode.DecodeResult?
                    ) {
                        synchronized(inFlight) {
                            inFlight[request]?.let { start ->
                                if (start.decodeStartNs > 0L) {
                                    start.decodeMs =
                                        ((System.nanoTime() - start.decodeStartNs) /
                                            1_000_000L).toInt()
                                }
                            }
                        }
                    }

                    override fun onCancel(request: coil3.request.ImageRequest) {
                        synchronized(inFlight) { inFlight.remove(request) }
                    }

                    override fun onError(
                        request: coil3.request.ImageRequest,
                        result: coil3.request.ErrorResult
                    ) {
                        synchronized(inFlight) { inFlight.remove(request) }
                    }

                    override fun onSuccess(
                        request: coil3.request.ImageRequest,
                        result: coil3.request.SuccessResult
                    ) {
                        val start = synchronized(inFlight) { inFlight.remove(request) }
                        val durationMs = start?.let {
                            ((System.nanoTime() - it.atNs) / 1_000_000L).toInt()
                        } ?: 0
                        // F1 of the 2026-11-17 dynamic-colour fix: the tint
                        // samples the DISK cache, so a load that reached the
                        // disk is the moment its answer became readable. The
                        // listener is the app's only place that knows this, which
                        // is why the arrival signal is fed from here rather than
                        // polled for by every tinted surface. Memory hits are
                        // skipped: the file was already there, and the sampler's
                        // own window has covered that case.
                        if (result.dataSource != coil3.decode.DataSource.MEMORY_CACHE) {
                            com.kennyb1201.kbstream.ui.theme.ArtworkTintArrivals.noteLoaded(
                                request.data as? String
                            )
                        }
                        ImageLoadTrace.noteImage(
                            source = when (result.dataSource) {
                                coil3.decode.DataSource.MEMORY_CACHE ->
                                    ImageLoadTrace.Source.MEMORY

                                coil3.decode.DataSource.DISK -> ImageLoadTrace.Source.DISK
                                coil3.decode.DataSource.NETWORK -> ImageLoadTrace.Source.NETWORK
                                else -> ImageLoadTrace.Source.OTHER
                            },
                            width = result.image.width,
                            height = result.image.height,
                            durationMs = durationMs,
                            decodeMs = start?.decodeMs ?: 0,
                            askedWidth = start?.askedWidth ?: 0,
                            askedHeight = start?.askedHeight ?: 0,
                            duringFrame =
                                com.kennyb1201.kbstream.data.reporting.UiFrameTrace
                                    .isRunning(),
                            // Wider than duringFrame on purpose: the art a step
                            // asks for is decoded after the frame session closes
                            // (600 ms dwell, 350 ms settle), so the walk's own
                            // counts have to outlive the gesture. See
                            // ImageLoadTrace.noteImage.
                            walkActive =
                                com.kennyb1201.kbstream.data.reporting.UiFrameTrace
                                    .inWalkWindow()
                        )
                    }
                }
            )
            .build()
    }

    /**
     * Coil image disk-cache budget: 2% of usable storage, clamped to
     * [64 MB, 256 MB]. Pure disk math — no Context retained.
     *
     * The floor is what a relaunch pays. 32 MB held roughly two hundred of the
     * sizes this app requests, and the 0.9.650 paste showed the cache parked on
     * it (`image_cache=31MB`) while the same session pulled 273 images over the
     * network - so the rail was wider than the cache and the next launch would
     * fetch it again. 64 MB doubles the resident set for a few minutes of a
     * television's storage, still bounded by the 2% rule on boxes that can
     * afford more and by the 256 MB ceiling on boxes that cannot.
     */
    private fun imageDiskCacheBytes(context: android.content.Context): Long {
        val usable = context.cacheDir.usableSpace
        val twoPercent = usable * com.kennyb1201.kbstream.data.cache.StorageCaps.IMAGE_DISK_PERCENT / 100
        // The bounds are [StorageCaps]'s: the diagnostics line that reports
        // this cap reads the same two constants, so the number on screen cannot
        // drift from the number enforced here (spec 2026-12-08, F6).
        return twoPercent.coerceIn(
            com.kennyb1201.kbstream.data.cache.StorageCaps.IMAGE_DISK_FLOOR_BYTES,
            com.kennyb1201.kbstream.data.cache.StorageCaps.IMAGE_DISK_CEILING_BYTES
        )
    }

    /**
     * Coil image memory-cache budget: 25% of the reported heap class, floored
     * at 24 MB and capped at 64 MB (the arithmetic is
     * [com.kennyb1201.kbstream.data.memory.ImageCacheBudget]'s, and it is
     * pinned by a JVM test).
     *
     * A plain percentage is not safe here. `android:largeHeap="true"` raises
     * the memory class the system reports (512 MB on the field TV), and the
     * previous 30% of that was ~150 MB of decoded bitmaps on a device whose
     * Java heap growth limit is 192 MB — the same heap the player's buffers
     * have to fit inside. The cap is what makes the budget survivable; the
     * floor keeps rails from re-decoding on every scroll on small boxes.
     */
    private fun imageMemoryCacheBytes(context: android.content.Context): Long {
        val activityManager =
            context.getSystemService(android.content.Context.ACTIVITY_SERVICE)
                as? ActivityManager
                ?: return ImageCacheBudget.DEFAULT_BYTES
        // The arithmetic - the heap share and both bounds - is
        // [ImageCacheBudget]'s, kept pure so the budget is pinned by a JVM test
        // rather than by a comment (2026-12-06).
        val heapBytes = activityManager.memoryClass.toLong() * 1024 * 1024
        return ImageCacheBudget.forHeapClass(heapBytes)
    }

    /**
     * The system is out of memory right now: hand back everything that can be
     * rebuilt. Called on the main thread and may be called at any time, so it
     * must not block, allocate, or throw.
     */
    override fun onLowMemory() {
        super.onLowMemory()
        runCatching {
            releaseImageMemoryCache(this)
            MemoryPressure.releaseBrowsingCaches(ReleaseTier.LOW_MEMORY)
            if (com.kennyb1201.kbstream.data.update.AppPresence.isForeground) {
                scheduleGuideRewarmIfNeeded()
            }
        }
    }

    /** Whether the process has enough headroom to re-warm the guide (F7.6). */
    private fun hasGuideRewarmHeadroom(): Boolean {
        val am = getSystemService(android.content.Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return true
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return !info.lowMemory && info.availMem > 64L * 1024L * 1024L
    }

    /**
     * Restores the browsing caches' warm work after a fullscreen player exits.
     *
     * The player releases the bitmap and guide caches on entry for playback
     * headroom (see NativePlayerActivity/MpvPlayerActivity onCreate). The Home
     * screen re-warms its art from Coil's disk cache when it resumes and sees
     * the cache epoch move; this puts the guide snapshot's background rebuild
     * back on the same exit path. A hand-off to another engine leaves
     * PlaybackPresence active, so this waits for the real exit instead.
     */
    internal fun restoreBrowsingAfterPlayback() {
        if (com.kennyb1201.kbstream.data.update.PlaybackPresence.isActive) return
        if (com.kennyb1201.kbstream.data.update.AppPresence.isForeground) {
            scheduleGuideRewarmIfNeeded()
        }
    }

    /**
     * Re-warms the guide snapshot after a low-memory release, off the guide
     * entry path (spec 2026-12-16, F2; F7.6 smoothness round 2). Never runs
     * during playback or a walk, waits for idle, and abandons if pressure
     * returns before the warm starts.
     */
    private fun scheduleGuideRewarmIfNeeded() {
        if (com.kennyb1201.kbstream.data.update.PlaybackPresence.isActive) return
        if (UiFrameTrace.inWalkWindow()) return
        if (!hasGuideRewarmHeadroom()) return
        val repository = com.kennyb1201.kbstream.data.iptv.IptvRepository.shared(this)
        if (!repository.guideSnapshotDropped()) return
        startupScope.launch {
            kotlinx.coroutines.delay(5_000L)
            if (com.kennyb1201.kbstream.data.update.PlaybackPresence.isActive) return@launch
            if (UiFrameTrace.inWalkWindow()) return@launch
            if (!hasGuideRewarmHeadroom()) return@launch
            if (!repository.guideSnapshotDropped()) return@launch
            runCatchingCancellable { repository.warmConfiguredGuideSnapshots() }
        }
    }

    /**
     * Memory-pressure response, ordered by what it costs to rebuild.
     *
     * Bitmaps are the biggest reclaimable block and cost only a decode from
     * Coil's disk cache to get back, so they go first. The guide caches cost a
     * database read to rebuild, so they wait for real pressure or for the app
     * going away — by then the user is not looking at the guide anyway.
     */
    // FIVE levels stopped being DELIVERED in API 34 - RUNNING_MODERATE (5),
    // RUNNING_LOW (10), RUNNING_CRITICAL (15), MODERATE (60) and COMPLETE (80) -
    // and onLowMemory() is never called there either (all deprecated in API 35;
    // see the AOSP ComponentCallbacks2 javadoc). Only UI_HIDDEN (20) and
    // BACKGROUND (40) still arrive on API 34+, and both are >= the threshold
    // below, so on those boxes this branch is a BACKGROUNDING response only: a
    // resume cost, never a mid-scroll one. On API 33 and older (the TCL field
    // box) the RUNNING_* levels still arrive and a foreground CRITICAL can fire
    // mid-scroll, which is the case the graded trim exists for.
    // Do not reason about MODERATE/COMPLETE arriving on an API 34+ box: they
    // never do.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        // Do not pass RUNNING_LOW and above to super: Application.onTrimMemory
        // dispatches to Coil's ComponentCallbacks2, which walks and evicts the
        // bitmap cache synchronously on this main thread, bypassing the
        // RUNNING_LOW hint rule and the walk deferral below. That LRU walk
        // ANR'd the box while idle (ANDROID-38). Below RUNNING_LOW Coil does
        // nothing, so forwarding those levels is harmless.
        if (level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            super.onTrimMemory(level)
        }
        runCatching {
            // F1 of the 2026-11-14 scrolling spec: every delivery is recorded
            // with its own name, because the report could not tell "the cache
            // was wiped mid-scroll" from "the cache was wiped after the viewer
            // left" and the two need opposite fixes (see [ImageLoadTrace]).
            ImageLoadTrace.noteTrim(trimLevelName(level))
            SportsPrewarm.onTrimMemory()
            // F2: the bitmap cache no longer goes at RUNNING_LOW. On the boxes
            // this is for that level fires during ordinary browsing - it is a
            // hint, not an emergency - and dropping ~40 MB of decoded art there
            // bought nothing back that the browse session was not about to
            // need again: scroll, wipe, re-decode the same tiles from disk,
            // scroll, wipe. It now goes at RUNNING_CRITICAL and on
            // onLowMemory(), which are the two levels that mean the process is
            // actually in trouble; the 64 MB cap is what keeps the cache from
            // being the trouble in the first place.
            //
            // F4 of the 2026-11-15 scrolling round-two spec: CRITICAL now gives
            // back HALF the bitmap cache instead of all of it. The `clear()` that
            // used to run here is the mid-scroll wipe the paste kept showing - the
            // rail on screen then re-decoded as the viewer kept moving. A full
            // clear is still what onLowMemory() does, and that is the level that
            // means the process itself is about to die.
            // TWO STAGES (dig four, 2026-11-16, §3b/§3e rank 2). One branch used
            // to serve "the process is under pressure mid-scroll" and "the viewer
            // left" alike, which is why backgrounding got the scrolling
            // treatment while a foreground CRITICAL got the same.
            //
            // BACKGROUND (40) and above means the process has left the screen and
            // is on the system's LRU list; near-death levels (MODERATE 60 /
            // COMPLETE 80) arrive only on API 33 and older, and mean it more. With
            // nothing on screen a full clear is free, gives the system the most
            // headroom and makes the box less likely to kill us; the return pays a
            // disk re-decode, which is the honest cost of having been away.
            //
            // RUNNING_CRITICAL (15) is the only mid-scroll case, and only API 33
            // and older deliver it: there the graded LRU trim runs, keeping the
            // rail the viewer is actually looking at (see [trimImageMemoryCache]).
            // Decide on main (UiFrameTrace is main-thread only) and run the walk
            // off it: the LRU walk itself was the ANR.
            val imageCacheRelease = ImageCacheTrim.releaseFor(
                backgrounded = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
                critical = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
                // 2026-11-26 (art-decode audit, trim eviction): a trim that
                // lands mid-walk evicts the cards the walk is about to read,
                // because they are the entries nothing has touched yet -
                // the paste showed `cardDiskDecodes` rising after the trim
                // tag. The rule defers it; see [ImageCacheTrim.releaseFor].
                inWalkWindow = UiFrameTrace.inWalkWindow(),
            )
            if (imageCacheRelease != ImageCacheRelease.NONE) {
                imageTrimExecutor.execute { applyImageCacheRelease(imageCacheRelease) }
            }
            // ANDROID-1Z (F3): the warm page goes at RUNNING_LOW, not only at
            // CRITICAL. A cached token is a string; a warm page is a renderer
            // holding a live YouTube document. On the ANR's box CRITICAL arrived
            // with 23 MiB free and the GC already thrashing - and the trim
            // callback itself needs the main thread Chromium was occupying. LOW
            // is the first level that is a hint about THIS process, so it is the
            // one that gives up the speculative half.
            //
            // The image-cache rules above are untouched on purpose: that cache is
            // what the rail on screen is drawn from, and dropping it at LOW is
            // the mid-scroll wipe the earlier scrolling specs removed.
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                runCatching {
                    com.kennyb1201.kbstream.data.youtube.PoTokenTrace.recordWarmPage(
                        "released",
                        detail = "trim=${trimLevelName(level)}"
                    )
                    com.kennyb1201.kbstream.data.youtube.PoTokens.releaseWarm()
                }
            }
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
                // F2 (spec 2026-12-16): RUNNING_CRITICAL drops only the cheap
                // guide windows/queries; the channel snapshot waits for
                // COMPLETE-level pressure or onLowMemory.
                val tier = if (level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
                    ReleaseTier.LOW_MEMORY
                } else {
                    ReleaseTier.CRITICAL
                }
                MemoryPressure.releaseBrowsingCaches(tier)
                // F7.6: a foreground low-memory drop re-warms once idle.
                if (com.kennyb1201.kbstream.data.update.AppPresence.isForeground) {
                    scheduleGuideRewarmIfNeeded()
                }
            }
        }
    }

    /**
     * The bitmap-cache half of a trim delivery, run off the main thread by
     * [imageTrimExecutor]. The release was already chosen on main by
     * [ImageCacheTrim.releaseFor]: BACKGROUND clears, CRITICAL (and UI_HIDDEN)
     * trims the smaller bite, and a metered walk defers it.
     */
    private fun applyImageCacheRelease(release: ImageCacheRelease) {
        when (release) {
            ImageCacheRelease.CLEAR -> releaseImageMemoryCache(this)
            // The smaller bite (round four F3c): this path runs at rest, so
            // the deeper reclaim belongs to the backgrounding clear above.
            ImageCacheRelease.TRIM ->
                trimImageMemoryCache(this, ImageCacheTrim.SCROLL_FRACTION)
            ImageCacheRelease.NONE -> Unit
        }
    }

    /**
     * The platform's trim level, spelled for the diagnostics paste.
     *
     * The RUNNING_* halves and MODERATE/COMPLETE are deprecated in API 35 (the
     * platform stopped delivering all five in API 34); they are still named
     * because an API 33 or older box - the TCL - does deliver them, and a paste
     * from one must not read as LEVEL_15.
     */
    @Suppress("DEPRECATION")
    private fun trimLevelName(level: Int): String = when (level) {
        ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> "RUNNING_MODERATE"
        ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> "RUNNING_LOW"
        ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> "RUNNING_CRITICAL"
        ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> "UI_HIDDEN"
        ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> "BACKGROUND"
        ComponentCallbacks2.TRIM_MEMORY_MODERATE -> "MODERATE"
        ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> "COMPLETE"
        else -> "LEVEL_$level"
    }

    private fun scheduleSimklPeriodicSync() {
        val workManager = WorkManager.getInstance(this)
        val simkl = com.kennyb1201.kbstream.data.simkl.SimklRepository.getInstance(this)
        if (!simkl.isConfigured() || !simkl.hasToken()) {
            workManager.cancelUniqueWork(SIMKL_SYNC_WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<SimklSyncWorker>(
            12, TimeUnit.HOURS, 4, TimeUnit.HOURS
        )
            .setBackoffCriteria(
                BackoffPolicy.LINEAR,
                WorkPolicies.PLAYER_DEFER_BACKOFF_MINUTES,
                TimeUnit.MINUTES
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(!com.kennyb1201.kbstream.FormFactor.isTv)
                    .build()
            )
            .build()

        workManager.enqueueUniquePeriodicWork(
            SIMKL_SYNC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    /**
     * Twice-daily "has a new episode aired?" round. Same cadence and network
     * gate as the Simkl refresh, but a separate job so new-episode alerts
     * don't depend on a connected tracker account.
     *
     * Honors the settings toggle: switching notifications off cancels the
     * work instead of leaving a job that wakes up only to bail out.
     */
    private fun scheduleNewEpisodeChecks() {
        // Keyed on the toggle OR a flagged air reminder (see the worker).
        NewEpisodeWorker.syncScheduleForPrefs(this)
    }

    /**
     * Live-TV program reminder alerts. Each reminder gets its own delayed
     * job armed at the program's start time; this is what re-arms the
     * reminders stored on a previous run, and what honors the toggle.
     */
    private fun scheduleReminderAlerts() {
        ReminderWorker.syncSchedule(
            this,
            AppPreferences.getLiveReminderNotifications(this)
        )
    }

    /**
     * TorBox cloud → Library rounds. Armed only when the toggle is on and a
     * TorBox key is set (see the worker), so an unrelated device never wakes
     * for it.
     *
     * A round is queued here as well as the periodic one, because
     * [com.kennyb1201.kbstream.data.debrid.TorBoxCloudStore]'s own record says
     * the sync runs "on a schedule and on every app launch" and only the
     * schedule was ever armed: a viewer who turned the switch on and reopened
     * the app still waited out a window before anything reached the Library.
     * The round is cheap once caught up (only torrents new since the last one
     * cost a TMDB lookup), and the worker's own gate skips it entirely when the
     * switch is off or the key is blank.
     */
    private fun scheduleTorBoxLibrarySync() {
        TorBoxLibraryWorker.syncOnLaunch(this)
    }

    private fun scheduleAddonManifestRefresh() {
        val workManager = WorkManager.getInstance(this)
        if (addonManager.getInstalledAddons().isEmpty()) {
            workManager.cancelUniqueWork(ADDON_REFRESH_WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<AddonManifestRefreshWorker>(
            24, TimeUnit.HOURS, 6, TimeUnit.HOURS
        )
            .setBackoffCriteria(
                BackoffPolicy.LINEAR,
                WorkPolicies.PLAYER_DEFER_BACKOFF_MINUTES,
                TimeUnit.MINUTES
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(!com.kennyb1201.kbstream.FormFactor.isTv)
                    .build()
            )
            .build()

        workManager.enqueueUniquePeriodicWork(
            ADDON_REFRESH_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    companion object {
        const val SIMKL_SYNC_WORK_NAME = "simkl_periodic_sync"
        const val ADDON_REFRESH_WORK_NAME = "addon_manifest_refresh"
    }
}

/**
 * When one image request started, and what size the layout resolved it to.
 *
 * The 2026-11-18 diagnosis (§1, §7) had counts and sizes but no durations:
 * nothing could tie a decode to the 33 ms frame the walk measured.
 *
 * A top-level class, not a nested one: Kotlin forbids a class declaration
 * inside the anonymous `EventListener` that owns the map.
 */
private class CoilRequestTiming(val atNs: Long) {
    var askedWidth = 0
    var askedHeight = 0

    /** `System.nanoTime()` at Coil's `decodeStart`; 0 if it never fired. */
    var decodeStartNs = 0L

    /** The decoder's own cost, 0 until `decodeEnd` has run. */
    var decodeMs = 0
}

/**
 * A resolved Coil dimension in pixels, or 0 when Coil left it undefined
 * (`Size.ORIGINAL`: no size was requested, so there is nothing to record).
 */
private fun coil3.size.Dimension.pixelsOrZero(): Int =
    if (this is coil3.size.Dimension.Pixels) px else 0
