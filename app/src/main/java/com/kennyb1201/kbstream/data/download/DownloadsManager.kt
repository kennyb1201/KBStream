package com.kennyb1201.kbstream.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadCursor
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.offline.Downloader
import androidx.media3.exoplayer.offline.DownloaderFactory
import androidx.media3.exoplayer.scheduler.Requirements
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.network.PlaybackSocketTuning
import com.kennyb1201.kbstream.data.player.StreamUserAgent
import com.kennyb1201.kbstream.data.settings.NetworkMetering
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * The app's one download manager (spec §3): the Media3 `DownloadManager`, the
 * cache its bytes live in, and the records this device keeps about them.
 *
 * ## Why Media3 and not a byte copier
 *
 * A progressive file is a copy, but an HLS row is a playlist of segments:
 * copying "the file" is not a thing you can do to it. `DownloadManager` already
 * downloads segments, resumes a half-finished transfer, tracks per-download
 * progress and holds a download for a network reason - and every one of those is
 * behaviour this feature needs rather than behaviour it would otherwise write
 * twice. The manager is created once, at application start, and the
 * `DownloadsService` is the only thing that writes.
 *
 * ## Where the bytes are (and what that means for playback)
 *
 * Media3's downloads are stored in a `SimpleCache`, keyed by their source URI
 * (or by a custom cache key), NOT as a standalone file on disk - and Media3
 * provides no export-to-file API. So playback of a download is not "open the
 * local file": it is the player reading the same URI through a cache data source
 * that is pointed at this cache ([playbackDataSourceFactory]). See that method
 * for why the cache is also the reason playback can never silently fall back to
 * the network, which is the property §6 actually asks for.
 *
 * ## What this object is, and is not, on a television
 *
 * Nothing here can produce a download on a TV: [enqueue] refuses outright on that
 * form factor, and no TV screen calls it. [ensure] still builds the manager on
 * any form factor, because the `DownloadsService` must be able to answer
 * `getDownloadManager()` if the platform ever starts it - a null there is a
 * crash, and a crash is a worse answer than an idle manager (spec §8's P0 case).
 */
object DownloadsManager {

    private const val TAG = "DOWNLOADS"

    /**
     * The stop reason this app sets when the VIEWER paused one download.
     *
     * Media3 has no pause-one-download call - `sendPauseDownloads` stops every
     * transfer - so a row's own pause is a stop reason on that row alone, and
     * resuming it is the same call with [Download.STOP_REASON_NONE]. The value
     * is the app's to choose; anything but zero means "do not run this one".
     */
    private const val STOP_REASON_PAUSED = 1

    /**
     * The user agent every download fetch uses.
     *
     * Resolved from an empty header map, which is [StreamUserAgent]'s own
     * documented default: a download is not one source's request, it is many
     * (a playlist and its segments, a redirect chain), and the per-record
     * headers are injected per URL by [recordHeaders] instead.
     */
    private val downloadUserAgent: String by lazy { StreamUserAgent.resolve(emptyMap()) }

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kbstream-downloads")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var manager: DownloadManager? = null

    @Volatile
    private var cache: SimpleCache? = null

    /** True when the last ensure/resolve found the saved storage unavailable or unopenable. */
    @Volatile
    private var storageUnavailable: Boolean = false

    /** Non-null fallback only for the service's non-null getDownloadManager contract. */
    @Volatile
    private var idleManager: DownloadManager? = null

    private val _records = MutableStateFlow<List<DownloadRecord>>(emptyList())

    /** Legacy records whose one rating lookup has already been tried this process. */
    private val ratingAttempts: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Failure reason codes classified from the REAL downloader exception this
     * process saw (Batch C1), keyed by download id. The index itself only keeps
     * a generic FAILURE_REASON_UNKNOWN, so the listener records the classified
     * code here for the next merge and persists it before refreshing.
     */
    private val reportedFailureCodes = ConcurrentHashMap<String, String>()

    /** Single-flight gate for enqueue/retry/delete (Batch C4, double-tap safe). */
    private val actionGate = DownloadActionGate()

    /** When the next quiet-window budget auto-resume is due, or MAX_VALUE for none. */
    @Volatile
    private var budgetResumeScheduledAt: Long = Long.MAX_VALUE

    /**
     * The active profile's downloads, as the app should draw them right now.
     *
     * Held in memory and refreshed from the downloader: a progress tick is not
     * worth a disk write, and the durable half of a record only changes when its
     * state does (see [refresh]).
     */
    val records: StateFlow<List<DownloadRecord>> = _records.asStateFlow()

    /**
     * Builds the manager on first use. Safe to call from anywhere; a television
     * gets an idle manager it never enqueues on.
     *
     * The `SimpleCache` holds an exclusive lock on its directory, so this is the
     * ONLY cache instance for downloads in the process and there is exactly one
     * per device - which is also why the per-profile split lives in the records
     * and the cache keys, not in the directory (see [DownloadsFiles]).
     */
    @Synchronized
    fun ensure(context: Context): DownloadManager? {
        manager?.let { return it }
        val app = context.applicationContext
        val dir = DownloadsFiles.directory(app)
        if (dir == null) {
            storageUnavailable = true
            Log.w(TAG, "no usable download directory; downloads are unavailable here")
            return null
        }
        storageUnavailable = false
        return runCatching {
            val database = StandaloneDatabaseProvider(app)
            val downloadCache = SimpleCache(dir, NoOpCacheEvictor(), database)
            // Batch D3: every new download carries its own cache-key namespace.
            // Media3 refuses a customCacheKey for adaptive requests, so the
            // prefix is applied by a per-request CacheKeyFactory instead. The
            // request's data blob is the marker that selects namespacing; legacy
            // index entries have no marker and keep their old keys.
            val downloaderFactory = object : DownloaderFactory {
                override fun createDownloader(request: DownloadRequest): Downloader {
                    val namespace = DownloadCacheKeys.requestNamespace(request)
                    val cacheFactory = CacheDataSource.Factory()
                        .setCache(downloadCache)
                        .setUpstreamDataSourceFactory(
                            OkHttpDataSource.Factory(downloadClient(app, request.id))
                                .setUserAgent(downloadUserAgent)
                        )
                    if (namespace != null) {
                        cacheFactory.setCacheKeyFactory(
                            CacheKeyFactory { dataSpec ->
                                DownloadCacheKeys.keyForNamespace(
                                    namespace,
                                    dataSpec.key ?: dataSpec.uri.toString()
                                )
                            }
                        )
                    }
                    return DefaultDownloaderFactory(cacheFactory, executor)
                        .createDownloader(request)
                }
            }
            val downloadManager = DownloadManager(
                app,
                DefaultDownloadIndex(database),
                downloaderFactory
            )
            cache = downloadCache
            manager = downloadManager
            downloadManager.addListener(object : DownloadManager.Listener {
                override fun onInitialized(downloadManager: DownloadManager) {
                    // Manager init is one of the two automatic orphan-sweep
                    // points (decision 4). A live index entry with no record in
                    // any profile is a transfer nobody owns; remove it before
                    // it spends more data or space.
                    sweepOrphansInternal(app, downloadManager)
                    runCatching { enforceOwnershipRules(app, downloadManager) }
                    refresh(app, persist = false)
                }

                override fun onDownloadChanged(
                    downloadManager: DownloadManager,
                    download: Download,
                    finalException: Exception?
                ) {
                    val downloadId = download.request.id
                    if (download.state == Download.STATE_COMPLETED) {
                        // Batch D2: a completed index entry is not yet a
                        // Downloaded row. Verify spans/length/content type
                        // before reconcile is allowed to promote it.
                        val located = DownloadsStore.locate(app, downloadId)
                        if (located != null) {
                            val verification = verifyRecordCache(
                                located.record,
                                maxOf(download.bytesDownloaded, located.record.bytesDownloaded)
                            )
                            if (!verification.ok) {
                                val code = verification.reason
                                    ?: DownloadFailureCode.INCOMPLETE
                                reportedFailureCodes[downloadId] = code
                                markLocally(app, located.profileId, downloadId) { record ->
                                    record.copy(
                                        state = DownloadState.FAILED,
                                        reason = code,
                                        stopReason = DownloadStopReason.NONE,
                                        waitingForNetwork = false
                                    )
                                }
                                removeCachedRequest(download.request)
                                removeFromDownloader(app, downloadManager, downloadId)
                                refreshProfile(app, located.profileId, persist = true)
                                refresh(app, persist = false)
                                Log.w(TAG, "download $downloadId failed integrity check code=$code")
                                return
                            }
                        }
                    }
                    if (download.state == Download.STATE_FAILED) {
                        val code = finalException?.let {
                            DownloadFailureClassifier.codeFor(it)
                        }
                        finalException?.let {
                            Log.w(
                                TAG,
                                "download $downloadId reported " +
                                    "${it.javaClass.simpleName} code=${code ?: "unknown"}"
                            )
                        }
                        if (code != null) {
                            reportedFailureCodes[downloadId] = code
                            val located = DownloadsStore.locate(app, downloadId)
                            if (located != null) {
                                // Persist the REAL reason code before the refresh
                                // so it survives a process death; progress fields
                                // are kept as last known (Batch C1/C3).
                                markLocally(app, located.profileId, downloadId) { record ->
                                    record.copy(
                                        state = DownloadState.FAILED,
                                        reason = code,
                                        stopReason = DownloadStopReason.NONE,
                                        waitingForNetwork = false
                                    )
                                }
                            }
                        }
                    } else {
                        reportedFailureCodes.remove(downloadId)
                    }
                    // Progress is in-memory; a terminal state is worth a write,
                    // because it is what has to survive the process. Write the
                    // OWNING profile captured from the record, not whichever
                    // profile happens to be active at this tick.
                    val terminal = download.state == Download.STATE_COMPLETED ||
                        download.state == Download.STATE_FAILED
                    val located = DownloadsStore.locate(app, downloadId)
                    if (located != null) {
                        refreshProfile(app, located.profileId, persist = terminal)
                    }
                    refresh(app, persist = false)
                }

                override fun onDownloadRemoved(
                    downloadManager: DownloadManager,
                    download: Download
                ) {
                    val located = DownloadsStore.locate(app, download.request.id)
                    if (located != null) {
                        refreshProfile(app, located.profileId, persist = true)
                    }
                    refresh(app, persist = false)
                }
            })
            registerNetworkRules(app)
            downloadManager
        }.onFailure {
            storageUnavailable = true
            Log.w(TAG, "download manager could not start: ${it.message}")
            // A cache that cannot open must not take the app with it: the
            // feature degrades to a painted storage error, never a crash.
        }.getOrNull()
    }

    /**
     * A non-null fallback for `DownloadsService.getDownloadManager()` only.
     * It never downloads: DownloadsService.onCreate stops before super when
     * [ensure] failed, so the platform's non-null service contract is met
     * without the old `error()` crash path.
     */
    @Synchronized
    fun idleManager(context: Context): DownloadManager {
        idleManager?.let { return it }
        val app = context.applicationContext
        val database = StandaloneDatabaseProvider(app)
        val unavailableFactory = DownloaderFactory { request: DownloadRequest ->
            throw IOException("download storage unavailable: ${request.id}")
        }
        val created = DownloadManager(app, DefaultDownloadIndex(database), unavailableFactory)
        idleManager = created
        return created
    }

    /**
     * Application start on a phone: build the manager, apply the unmetered rule, and
     * pick up anything a previous process left unfinished.
     *
     * The resume is §7's "the download resumes on next launch": the download
     * index on disk knows what was in flight, but nothing is running until the
     * service is told to look. Deliberately not called on a TV - there is nothing
     * to resume, and starting the service there is the one way this feature
     * could produce a notification on a television.
     */
    fun start(context: Context) {
        if (FormFactor.isTv) return
        val app = context.applicationContext
        val downloadManager = ensure(app)
        if (downloadManager == null) {
            // Storage unavailable/failed at launch: publish the records painted
            // as storage-unavailable instead of leaving the list empty or crashing.
            refresh(app, persist = false)
            return
        }
        // Hold each profile's downloads by its OWN cellular permission and
        // budget stamp before deciding whether the active profile may start.
        runCatching { enforceOwnershipRules(app, downloadManager) }
        val exhaustedAt = DownloadsStore.budgetExhaustedAt(app)
        if (!DownloadBudget.mayAutoResume(exhaustedAt, System.currentTimeMillis())) {
            // The platform stopped this service for the day. Walking straight
            // back into the same spent budget is the restart loop the spec
            // names; the rows stay paused and say why, and a viewer's Resume
            // press still goes through (see [resume]). A timer resumes them
            // when the quiet window clears even if this process stays alive
            // (Batch C2).
            Log.i(TAG, "downloads left paused: the platform budget ran out recently")
            scheduleBudgetAutoResume(app, exhaustedAt)
            refresh(app, persist = false)
            return
        }
        DownloadsStore.clearBudgetExhausted(app)
        runCatching { applyNetworkRequirement(app, downloadManager) }
        runCatching { DownloadService.start(app, DownloadsService::class.java) }
        refresh(app, persist = false)
    }

    /**
     * Answers `Service.onTimeout` for the platform's `dataSync` budget.
     *
     * Stops every running transfer with [DownloadBudget.STOP_REASON] (resumable,
     * unlike a failure), gives each row the plain-words reason, and stamps the
     * moment so [start] leaves the service alone for a while. Called by
     * [DownloadsService] while it is being stopped; safe when no manager could
     * be built - the stamp is written either way, because the budget is spent
     * whether or not this process had a directory to download into.
     */
    fun onPlatformBudgetExhausted(context: Context) {
        val app = context.applicationContext
        val downloadManager = ensure(app)
        val now = System.currentTimeMillis()
        val active = runCatching { downloadManager?.currentDownloads.orEmpty() }.getOrDefault(emptyList())
        val owners = LinkedHashSet<String?>()
        active.forEach { download ->
            val located = DownloadsStore.locate(app, download.request.id)
            val owner = located?.profileId
            owners += owner
            // A viewer-paused transfer keeps its own stop reason and is never
            // re-labelled as a budget pause (Batch C2).
            if (download.stopReason == STOP_REASON_PAUSED) return@forEach
            runCatching {
                downloadManager?.setStopReason(download.request.id, DownloadBudget.STOP_REASON)
            }.onFailure { Log.w(TAG, "budget stop ${download.request.id} failed: ${it.message}") }
            markLocally(app, owner, download.request.id) {
                if (it.stopReason == DownloadStopReason.USER || !it.state.isPartial) {
                    it
                } else {
                    it.copy(
                        state = DownloadState.PAUSED,
                        reason = DownloadFailureCode.BUDGET,
                        stopReason = DownloadStopReason.BUDGET,
                        waitingForNetwork = false
                    )
                }
            }
        }
        if (owners.isEmpty()) {
            DownloadsStore.markBudgetExhausted(app, now)
        } else {
            owners.forEach { owner ->
                DownloadsStore.markBudgetExhaustedForProfile(app, owner, now)
            }
        }
        scheduleBudgetAutoResume(app, now)
        refresh(app, persist = true)
        Log.w(TAG, "downloads paused by the platform budget active=${active.size}")
    }

    /**
     * Re-reads the ACTIVE profile's records and merges them with the downloader's
     * own state.
     *
     * The profile is captured ONCE, at the start. A profile switch that races
     * this refresh cannot make the outgoing profile's rows overwrite the
     * incoming profile's store; the captured store is written and the visible
     * list is only published while that profile is still active.
     *
     * @param persist whether the durable store should take the merged result.
     *   False for a progress tick or a first read; true whenever a state could
     *   have changed in a way that must outlive the process (enqueue, pause,
     *   resume, delete, a terminal state).
     */
    fun refresh(context: Context, persist: Boolean = true) {
        val app = context.applicationContext
        val profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app)
        refreshProfile(app, profileId, persist = persist, publish = true)
    }

    private fun refreshProfile(
        context: Context,
        profileId: String?,
        persist: Boolean,
        publish: Boolean = true
    ) {
        val app = context.applicationContext
        val downloadManager = manager ?: ensure(app)
        val storage = DownloadsFiles.resolve(app)
        if (storage is DownloadsFiles.Resolution.Unavailable || downloadManager == null) {
            // Batch D4: do not reconcile/persist or paint MISSING while the
            // chosen location is away. Publish a storage-unavailable overlay;
            // the stored records and bytes stay exactly as they were.
            publishStorageUnavailable(app, profileId, publish)
            return
        }
        val live = readLive(downloadManager)
        val now = System.currentTimeMillis()
        val metered = NetworkMetering.isMetered(app)
        // Budget is per OWNING profile, never the active profile; cache the
        // stamps for this pass so one merge does not re-read the store per row.
        val budgetStamps = HashMap<String?, Long>()
        fun budgetStamp(owner: String?): Long = budgetStamps.getOrPut(owner) {
            DownloadsStore.budgetExhaustedAtForProfile(app, owner)
        }

        fun merge(stored: List<DownloadRecord>): List<DownloadRecord> =
            stored.mapNotNull { record ->
                // `live.readOk` rather than "the map is not empty": an empty map is
                // also what a device with no downloads in flight looks like, and a
                // failed read must never be read as "the downloader forgot every
                // download" - it would fail every row on a device that hiccuped.
                // lowOnSpace is deliberately false: Batch C1 forbids guessing a
                // failure reason from current free space. The real exception
                // code travels on the live row.
                val merged = reconcile(
                    record,
                    live.byId[record.id],
                    live.readOk,
                    lowOnSpace = false,
                    now
                ) ?: return@mapNotNull null
                val hold = DownloadOwnership.holdFor(
                    merged,
                    metered,
                    budgetStamp(profileId),
                    now
                )
                DownloadOwnership.paint(merged, hold)
            }

        val merged: List<DownloadRecord>
        if (persist) {
            var computed: List<DownloadRecord> = emptyList()
            val written = DownloadsStore.mutateForProfile(app, profileId) { stored ->
                computed = merge(stored)
                computed
            }
            if (written) {
                merged = computed
            } else {
                Log.w(TAG, "could not persist download records for captured profile store")
                merged = merge(DownloadsStore.recordsForProfile(app, profileId))
            }
        } else {
            merged = merge(DownloadsStore.recordsForProfile(app, profileId))
        }

        // Partial bytes are purged ONLY when this transfer failed with the
        // proven ENOSPC code (Batch C1). A legacy/guessed English "Out of space"
        // reason is never a purge trigger, and current free space is never
        // consulted here. The row stays, with the reason, and the corpse goes.
        if (live.readOk) {
            merged.filter {
                it.state == DownloadState.FAILED &&
                    it.reason == DownloadFailureCode.OUT_OF_SPACE
            }.forEach { failed ->
                val liveEntry = live.byId[failed.id]
                if (liveEntry != null && liveEntry.state == LiveDownloadState.FAILED) {
                    downloadManager?.let { removeFromDownloader(app, it, failed.id) }
                    removeCachedDownload(failed)
                }
            }
        }

        // Legacy records without a stored certification reset once in the
        // background; until an answer lands a kids profile hides them (B2).
        scheduleRatingResolutions(app, profileId, merged)

        if (!publish) return
        val activeNow = com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app)
        if (activeNow == profileId) {
            val kidsMaxAge = kidsCeilingForProfile(app, profileId)
            _records.value = DownloadAccess.visibleRecords(merged, profileId, activeNow, kidsMaxAge)
        } else {
            // A switch landed mid-refresh: the outgoing store was written
            // correctly, and the list on screen must show the incoming profile.
            refresh(app, persist = false)
        }
    }

    /** Publishes stored rows painted storage-unavailable without writing them back. */
    private fun publishStorageUnavailable(
        app: Context,
        profileId: String?,
        publish: Boolean
    ) {
        if (!publish) return
        val painted = DownloadsStore.recordsForProfile(app, profileId)
            .map { DownloadAccess.paintStorageUnavailable(it) }
        val activeNow = com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app)
        if (activeNow == profileId) {
            val kidsMaxAge = kidsCeilingForProfile(app, profileId)
            _records.value = DownloadAccess.visibleRecords(painted, profileId, activeNow, kidsMaxAge)
        } else {
            refresh(app, persist = false)
        }
    }

    /** The active profile's records, without touching prefs. */
    fun currentRecords(): List<DownloadRecord> = _records.value

    /**
     * Starts a download for one picked row (spec §2.3: the row IS the choice -
     * nothing here re-picks or re-ranks).
     *
     * The owning profile is captured BEFORE any suspend work (resolve, probe),
     * so a profile switch during those calls cannot file the queue entry or its
     * record under the incoming profile.
     */
    suspend fun enqueue(
        context: Context,
        stream: Stream,
        target: DownloadTarget
    ): DownloadEnqueueResult {
        val app = context.applicationContext
        if (FormFactor.isTv) return DownloadEnqueueResult.Refused(TV_REFUSED)
        val profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app)
        // SourcePicker Batch B: a kids profile never enqueues a download. The
        // active profile is captured before any suspend work, so a switch from
        // an adult menu to a kids profile cannot sneak the press through.
        if (kidsCeilingForProfile(app, profileId) != null) {
            return DownloadEnqueueResult.Refused(DownloadFailureCode.KIDS_REFUSED)
        }
        // Double-tap safe (Batch C4): the same enqueue key is refused while it
        // is already resolving/probing, so a second tap cannot start a second
        // transfer or a second resolve.
        val identityKey = DownloadIdentity.key(
            profileId,
            DownloadIdentity.mediaKey(target.parentId, target.parentId),
            target.season,
            target.episode,
            DownloadIdentity.rowKey(stream)
        )
        val gateKey = "enqueue:$identityKey"
        if (!actionGate.tryBegin(gateKey)) {
            return DownloadEnqueueResult.Started(DownloadIdentity.downloadId(identityKey))
        }
        return try {
            when (val prep = prepareEnqueue(app, stream, target, profileId)) {
                is EnqueuePreparation.Existing -> DownloadEnqueueResult.Started(prep.id)
                is EnqueuePreparation.Refused -> DownloadEnqueueResult.Refused(prep.reason)
                is EnqueuePreparation.Ready -> {
                    val persisted = DownloadsStore.mutateForProfile(app, profileId) { current ->
                        if (current.any { it.id == prep.record.id }) {
                            current.map { if (it.id == prep.record.id) prep.record else it }
                        } else {
                            current + prep.record
                        }
                    }
                    if (!persisted) {
                        Log.w(TAG, "enqueue refused: record write did not commit")
                        return DownloadEnqueueResult.Refused(NO_STORAGE)
                    }
                    val sent = runCatching {
                        ensure(app)?.let { applyNetworkRequirement(app, it) }
                        DownloadService.sendAddDownload(
                            app,
                            DownloadsService::class.java,
                            prep.request,
                            false
                        )
                    }.isSuccess
                    if (!sent) {
                        DownloadsStore.removeForProfile(app, profileId, prep.record.id)
                        Log.w(TAG, "enqueue refused: downloader did not accept the request")
                        return DownloadEnqueueResult.Refused(NO_STORAGE)
                    }
                    reportedFailureCodes.remove(prep.record.id)
                    runCatching { applyOwnershipHoldForRecord(app, prep.record) }
                    refreshProfile(app, profileId, persist = true)
                    if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
                        refresh(app, persist = false)
                    }
                    Log.i(TAG, "enqueued ${prep.record.id} (${prep.record.qualityLabel})")
                    DownloadEnqueueResult.Started(prep.record.id)
                }
            }
        } finally {
            actionGate.end(gateKey)
        }
    }

    /** The validated result of resolving/probing one enqueue or retry. */
    private sealed interface EnqueuePreparation {
        data class Ready(val record: DownloadRecord, val request: DownloadRequest) : EnqueuePreparation
        data class Existing(val id: String) : EnqueuePreparation
        data class Refused(val reason: String) : EnqueuePreparation
    }

    /**
     * Validates and resolves a row without touching the record store or the
     * downloader index. Retry calls this BEFORE swapping anything, which is what
     * keeps a refused retry non-destructive: the old record and its partial
     * bytes are still exactly where they were.
     */
    private suspend fun prepareEnqueue(
        app: Context,
        stream: Stream,
        target: DownloadTarget,
        profileId: String?,
        retryOf: DownloadRecord? = null
    ): EnqueuePreparation {
        ensure(app) ?: return EnqueuePreparation.Refused(NO_STORAGE)
        val kidsProfile = kidsCeilingForProfile(app, profileId) != null
        if (kidsProfile) return EnqueuePreparation.Refused(DownloadFailureCode.KIDS_REFUSED)
        // SourcePicker Batch I4: the gate now hides blank/external rows too, so
        // keep their enqueue refusal word (no playable source), not live's.
        if (stream.externalTargetUrl != null ||
            (stream.url.isNullOrBlank() && stream.infoHash.isNullOrBlank())
        ) {
            return EnqueuePreparation.Refused(DownloadFailureCode.NO_SOURCE)
        }
        val gate = DownloadGates.evaluate(
            stream = stream,
            isLiveChannel = target.parentType == "channel",
            online = isOnline(app),
            kidsProfile = kidsProfile
        )
        when (gate) {
            DownloadGate.Hidden -> return EnqueuePreparation.Refused(LIVE_REFUSED)
            is DownloadGate.Disabled ->
                return EnqueuePreparation.Refused(DownloadFailureCode.DRM_REFUSED)
            DownloadGate.Offline ->
                return EnqueuePreparation.Refused(DownloadFailureCode.OFFLINE)
            is DownloadGate.Allowed -> Unit
        }

        // A hash-only row resolves first, through the very path a stream press
        // uses - and a resolve that fails is this download's failure, with the
        // resolver's own words (spec §5).
        val resolved = if (gate.needsResolve) {
            // C2: setting OFF stays READ-ONLY for owned rows. The warm/prefetch
            // setting is not a download gate: with it off a download may still
            // read a torrent this account owns, but it never registers a new
            // one. Kids profiles were refused above.
            val allowCreate = com.kennyb1201.kbstream.data.settings.AppPreferences
                .getTorboxResolveCreate(app) && !TorBoxResolve.isKidsProfile(app)
            val request = TorBoxResolve.TorBoxRequest(
                season = target.season,
                episode = target.episode,
                runtimeMinutes = target.runtimeMinutes,
                parentId = target.parentId.takeIf { it.isNotBlank() }
            )
            runCatching {
                TorBoxResolve.playableStream(app, stream, request, approvedCreate = allowCreate)
            }.getOrNull()
                ?: return EnqueuePreparation.Refused(DownloadFailureCode.RESOLVE_FAILED)
        } else {
            stream
        }
        val url = resolved.url?.trim().orEmpty()
        if (url.isBlank()) {
            return EnqueuePreparation.Refused(DownloadFailureCode.NO_SOURCE)
        }
        val mediaKey = DownloadIdentity.mediaKey(target.parentId, target.parentId)
        val rowKey = DownloadIdentity.rowKey(stream)
        val key = DownloadIdentity.key(profileId, mediaKey, target.season, target.episode, rowKey)
        val id = DownloadIdentity.downloadId(key)

        // Identity is the dedup: the same row asked for twice is one download
        // (spec §3), and the second ask is told so rather than starting a second
        // transfer of the same bytes. Retry opts out: it is replacing this very
        // record only after validation succeeds.
        if (retryOf == null) {
            DownloadsStore.recordsForProfile(app, profileId).firstOrNull { it.key == key }
                ?.let { existing ->
                    return when {
                        existing.state.isComplete ->
                            EnqueuePreparation.Refused(ALREADY_DOWNLOADED)
                        else -> EnqueuePreparation.Existing(existing.id)
                    }
                }
        }

        // Batch D1: validate HTTP status/content-type and read the declared
        // length/manifest BEFORE a byte is enqueued, then count both existing
        // bytes and other queued reservations (all profiles share the phone's
        // free space). Adaptive/unknown transfers need a sane free-space floor.
        val declaredSize = (target.declaredSizeBytes
            ?: retryOf?.declaredSizeBytes)?.takeIf { it > 0L }
        val probe = probeMedia(
            url = url,
            headers = resolved.requestHeaders,
            hintedMime = resolvedMimeType(url),
            qualityLabel = target.qualityLabel
        )
        val media = when (probe) {
            is ProbeResult.Refused -> return EnqueuePreparation.Refused(probe.reason)
            is ProbeResult.Ok -> probe.media
        }
        val mimeType = media.mimeType
        val adaptive = media.adaptive
        val length = if (adaptive) null else media.lengthBytes
        val gateLength = if (adaptive) declaredSize else (length ?: declaredSize)
        val free = DownloadsFiles.directory(app)?.usableSpace ?: 0L
        val reservations = DownloadSpace.reservedByQueued(
            DownloadsStore.allRecords(app).filter { it.id != retryOf?.id }
        )
        if (!DownloadSpace.hasRoomFor(free, gateLength, reservations)) {
            return EnqueuePreparation.Refused(DownloadFailureCode.NOT_ENOUGH_SPACE)
        }

        // Each download captures its owning profile's cellular permission and
        // the title's certification now, so a later profile switch or ceiling
        // change cannot rewrite what this download is allowed to do (B1/B2).
        val allowCellular = DownloadsStore.getDownloadOverCellularForProfile(app, profileId)
        val ratingLookup = if (retryOf != null && retryOf.ratingChecked) {
            DownloadRatingLookup(retryOf.ratingChecked, retryOf.rating)
        } else {
            DownloadRating.resolve(app, mediaKey, target.parentType)
        }

        val cacheNamespace = DownloadCacheKeys.namespace(id)
        val customCacheKey = if (adaptive) null else id
        val finalUrl = media.finalUrl
        val request = DownloadRequest.Builder(id, Uri.parse(finalUrl))
            .apply {
                mimeType?.let { setMimeType(it) }
                customCacheKey?.let { setCustomCacheKey(it) }
                // Marker selecting the per-download cache-key namespace in the
                // downloader factory; legacy requests have no marker.
                setData(cacheNamespace.toByteArray(Charsets.UTF_8))
            }
            .build()

        val now = System.currentTimeMillis()
        val record = DownloadRecord(
            id = id,
            key = key,
            profileId = profileId,
            mediaKey = mediaKey,
            season = target.season,
            episode = target.episode,
            title = target.title,
            episodeLabel = target.episodeLabel,
            qualityLabel = target.qualityLabel,
            posterUrl = target.posterUrl,
            parentType = target.parentType,
            parentId = target.parentId,
            episodeStreamId = target.episodeStreamId,
            sourceUrl = finalUrl,
            customCacheKey = customCacheKey,
            cacheNamespace = cacheNamespace,
            mimeType = mimeType,
            declaredSizeBytes = declaredSize,
            sourceHeaders = resolved.requestHeaders,
            allowCellular = allowCellular,
            rating = ratingLookup.rating,
            ratingChecked = ratingLookup.checked,
            sourceName = stream.name,
            sourceTitle = stream.title,
            sourceDescription = stream.description,
            infoHash = stream.infoHash,
            fileIdx = stream.fileIdx,
            state = DownloadState.QUEUED,
            totalBytes = if (adaptive) {
                retryOf?.totalBytes?.takeIf { it > 0L } ?: DownloadSpace.UNKNOWN_LENGTH
            } else {
                length ?: declaredSize ?: retryOf?.totalBytes?.takeIf { it > 0L }
                    ?: DownloadSpace.UNKNOWN_LENGTH
            },
            bytesDownloaded = retryOf?.bytesDownloaded?.coerceAtLeast(0L) ?: 0L,
            addedAt = retryOf?.addedAt ?: now,
            updatedAt = now
        )
        return EnqueuePreparation.Ready(record, request)
    }

    fun pause(context: Context, id: String) {
        val app = context.applicationContext
        val located = DownloadsStore.locate(app, id)
        val profileId = located?.profileId
        reportedFailureCodes.remove(id)
        runCatching {
            DownloadService.sendSetStopReason(
                app,
                DownloadsService::class.java,
                id,
                STOP_REASON_PAUSED,
                false
            )
        }.onFailure { Log.w(TAG, "pause $id failed: ${it.message}") }
        if (located != null) {
            // Keeps the last-known progress (Batch C3) and records the USER
            // stop reason so this pause never auto-resumes (Batch C2).
            markLocally(app, profileId, id) {
                it.copy(
                    state = DownloadState.PAUSED,
                    reason = null,
                    stopReason = DownloadStopReason.USER,
                    waitingForNetwork = false
                )
            }
            // Persisted even though the downloader records the stop itself: a
            // paused row is what the list shows between now and the next merge,
            // and a process that dies in that window should come back to it.
            refreshProfile(app, profileId, persist = true)
            if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
                refresh(app, persist = false)
            }
        } else {
            refresh(app, persist = false)
        }
    }

    fun resume(context: Context, id: String) {
        val app = context.applicationContext
        // A press is intent: it overrides the quiet window a platform timeout
        // left behind, so the next launch starts transfers again too.
        DownloadsStore.clearBudgetExhausted(app)
        val located = DownloadsStore.locate(app, id) ?: return
        val profileId = located.profileId
        DownloadsStore.clearBudgetExhaustedForProfile(app, profileId)
        reportedFailureCodes.remove(id)
        if (!located.record.infoHash.isNullOrBlank()) {
            // A hash row's signed URL may have expired while it was stopped.
            // Re-resolve once before resuming so the expired link cannot only
            // fail into a destructive retry.
            scope.launch { resumeByReResolving(app, profileId, id) }
            return
        }
        markLocally(app, profileId, id) {
            it.copy(
                state = DownloadState.QUEUED,
                reason = null,
                stopReason = DownloadStopReason.NONE
            )
        }
        val resumed = DownloadsStore.locate(app, id)?.record ?: located.record
        runCatching {
            DownloadService.sendSetStopReason(
                app,
                DownloadsService::class.java,
                id,
                resumeStopReason(app, resumed, profileId),
                false
            )
        }.onFailure { Log.w(TAG, "resume $id failed: ${it.message}") }
        refreshProfile(app, profileId, persist = true)
        if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
            refresh(app, persist = false)
        }
    }

    /** Re-resolves once and resumes; a refusal keeps the record and partials. */
    private suspend fun resumeByReResolving(app: Context, profileId: String?, id: String) {
        val located = DownloadsStore.locate(app, id) ?: return
        val old = located.record
        if (old.infoHash.isNullOrBlank()) return
        when (val prep = prepareEnqueue(
            app = app,
            stream = old.retrySource(),
            target = old.downloadTarget(),
            profileId = profileId,
            retryOf = old
        )) {
            is EnqueuePreparation.Refused -> {
                paintRetryRefusal(app, profileId, old, prep.reason)
            }

            is EnqueuePreparation.Existing -> Unit

            is EnqueuePreparation.Ready -> {
                reportedFailureCodes.remove(old.id)
                val updated = prep.record.copy(
                    state = DownloadState.QUEUED,
                    reason = null,
                    stopReason = DownloadStopReason.NONE
                )
                val persisted = DownloadsStore.mutateForProfile(app, profileId) { current ->
                    current.map { if (it.id == old.id) updated else it }
                }
                if (!persisted) {
                    paintRetryRefusal(app, profileId, old, NO_STORAGE)
                    return
                }
                val sent = runCatching {
                    ensure(app)?.let { applyNetworkRequirement(app, it) }
                    DownloadService.sendAddDownload(
                        app,
                        DownloadsService::class.java,
                        prep.request,
                        false
                    )
                    DownloadService.sendSetStopReason(
                        app,
                        DownloadsService::class.java,
                        old.id,
                        resumeStopReason(app, updated, profileId),
                        false
                    )
                }.isSuccess
                if (!sent) {
                    DownloadsStore.mutateForProfile(app, profileId) { current ->
                        current.map { if (it.id == old.id) old else it }
                    }
                    paintRetryRefusal(app, profileId, old, DownloadFailureCode.FAILED)
                    return
                }
                refreshProfile(app, profileId, persist = true)
                if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
                    refresh(app, persist = false)
                }
            }
        }
    }

    /**
     * Deletes one download: its bytes go with its record.
     *
     * The record is removed first, under its owning profile's lock; if that
     * write is refused the bytes are left alone. Once it commits, removing the
     * downloader entry frees the cache entry, and a process death between the
     * two leaves an orphan the sweep can reclaim safely.
     */
    fun delete(context: Context, id: String) {
        val app = context.applicationContext
        val gateKey = "delete:$id"
        // Double-tap safe (Batch C4): a repeat tap during the same delete, or
        // after the record is gone, is a no-op.
        if (!actionGate.tryBegin(gateKey)) return
        try {
            val located = DownloadsStore.locate(app, id) ?: return
            val profileId = located.profileId
            val removed = DownloadsStore.removeForProfile(app, profileId, id)
            if (!removed) {
                Log.w(TAG, "delete refused: record removal did not commit")
                return
            }
            reportedFailureCodes.remove(id)
            manager?.let { removeFromDownloader(app, it, id) }
            refreshProfile(app, profileId, persist = false)
            if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
                refresh(app, persist = false)
            }
        } finally {
            actionGate.end(gateKey)
        }
    }

    /**
     * Notification-cancel cleanup: removes ONE download's record from the
     * notification's owning profile only. Called after the service removed the
     * downloader entry; a record in another profile (or a missing record) is
     * never touched.
     */
    fun purgeCancelledNotificationRecord(
        context: Context,
        downloadId: String,
        owningProfileId: String?
    ) {
        val app = context.applicationContext
        val located = DownloadsStore.locate(app, downloadId) ?: return
        if (located.profileId != owningProfileId) return
        if (!DownloadsStore.removeForProfile(app, located.profileId, downloadId)) return
        if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) == located.profileId) {
            refresh(app, persist = false)
        }
    }

    /**
     * Retry, which is a RE-RESOLVE and not a retry of a dead URL (spec §7).
     *
     * Validation/re-resolution happens BEFORE the record or downloader entry is
     * touched. A refusal (offline, no space, resolve failure, no source) paints
     * the reason on the existing record and leaves the record and partial bytes
     * intact. Only a validated replacement swaps the record, and direct-URL rows
     * can retry because [DownloadRecord.retrySource] keeps their own URL.
     */
    suspend fun retry(context: Context, id: String): DownloadEnqueueResult {
        val app = context.applicationContext
        if (FormFactor.isTv) return DownloadEnqueueResult.Refused(TV_REFUSED)
        val gateKey = "retry:$id"
        if (!actionGate.tryBegin(gateKey)) return DownloadEnqueueResult.Started(id)
        return try {
            val located = DownloadsStore.locate(app, id)
                ?: return DownloadEnqueueResult.Refused(NOT_FOUND)
            val old = located.record
            val profileId = located.profileId
            when (val prep = prepareEnqueue(
                app = app,
                stream = old.retrySource(),
                target = old.downloadTarget(),
                profileId = profileId,
                retryOf = old
            )) {
                is EnqueuePreparation.Refused -> {
                    paintRetryRefusal(app, profileId, old, prep.reason)
                    DownloadEnqueueResult.Refused(prep.reason)
                }

                is EnqueuePreparation.Existing -> DownloadEnqueueResult.Started(prep.id)

                is EnqueuePreparation.Ready -> {
                    val persisted = DownloadsStore.mutateForProfile(app, profileId) { current ->
                        if (current.any { it.id == prep.record.id }) {
                            current.map { if (it.id == prep.record.id) prep.record else it }
                        } else {
                            current + prep.record
                        }
                    }
                    if (!persisted) {
                        paintRetryRefusal(app, profileId, old, NO_STORAGE)
                        return DownloadEnqueueResult.Refused(NO_STORAGE)
                    }
                    val sent = runCatching {
                        ensure(app)?.let { applyNetworkRequirement(app, it) }
                        DownloadService.sendAddDownload(
                            app,
                            DownloadsService::class.java,
                            prep.request,
                            false
                        )
                    }.isSuccess
                    if (!sent) {
                        // Restore the old record: same index id, partial bytes never
                        // left the cache, so the failed retry changed nothing.
                        DownloadsStore.mutateForProfile(app, profileId) { current ->
                            current.map { if (it.id == old.id) old else it }
                        }
                        paintRetryRefusal(app, profileId, old, DownloadFailureCode.FAILED)
                        return DownloadEnqueueResult.Refused(DownloadFailureCode.FAILED)
                    }
                    reportedFailureCodes.remove(prep.record.id)
                    runCatching { applyOwnershipHoldForRecord(app, prep.record) }
                    refreshProfile(app, profileId, persist = true)
                    if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
                        refresh(app, persist = false)
                    }
                    DownloadEnqueueResult.Started(prep.record.id)
                }
            }
        } finally {
            actionGate.end(gateKey)
        }
    }

    /** Paints a retry/resume refusal on the existing record without deleting bytes. */
    private fun paintRetryRefusal(
        app: Context,
        profileId: String?,
        old: DownloadRecord,
        reason: String
    ) {
        val now = System.currentTimeMillis()
        reportedFailureCodes.remove(old.id)
        DownloadsStore.mutateForProfile(app, profileId) { current ->
            current.map { record ->
                if (record.id != old.id) record
                else record.copy(
                    state = DownloadState.FAILED,
                    reason = DownloadFailureCode.fromMessage(reason),
                    stopReason = DownloadStopReason.NONE,
                    waitingForNetwork = false,
                    updatedAt = now
                )
            }
        }
        refreshProfile(app, profileId, persist = true)
        if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
            refresh(app, persist = false)
        }
    }

    /**
     * Re-applies the unmetered rule. Called when either toggle is flipped, so the
     * change takes effect on downloads already queued rather than only on the
     * next one.
     */
    fun onTogglesChanged(context: Context) {
        val app = context.applicationContext
        // The switch belongs to the owning profile only: re-stamp that
        // profile's records, never another profile's queue (B1).
        val profileId = ProfileStorage.activeProfileId(app)
        val enabled = DownloadsStore.getDownloadOverCellularForProfile(app, profileId)
        DownloadsStore.mutateForProfile(app, profileId) { current ->
            DownloadOwnership.applyCellularToggle(current, enabled)
        }
        val downloadManager = ensure(app) ?: return
        runCatching { applyNetworkRequirement(app, downloadManager) }
        runCatching { enforceOwnershipRules(app, downloadManager) }
        // Persist the network hold stop reason alongside the toggle change.
        refresh(app, persist = true)
    }

    /**
     * Bytes the completed downloads on this phone hold. Partials never count
     * (spec §7). See [completedDownloadBytes] for what a row contributes - a
     * completed adaptive download has no length to sum, so its own bytes are
     * what count.
     */
    fun totalBytes(context: Context): Long =
        completedDownloadBytes(visibleRecords(context.applicationContext))

    /**
     * The active profile's downloads that the ONE visibility gate lets us list:
     * profile ownership plus the kids ceiling (B2/B4). The Settings summary,
     * the total and the badge all read this instead of raw store rows.
     */
    fun visibleRecords(context: Context): List<DownloadRecord> {
        val app = context.applicationContext
        val profileId = ProfileStorage.activeProfileId(app)
        val kidsMaxAge = kidsCeilingForProfile(app, profileId)
        return DownloadAccess.visibleRecords(
            DownloadsStore.recordsForProfile(app, profileId),
            profileId,
            profileId,
            kidsMaxAge
        )
    }

    /**
     * Whether a download exists for one of [mediaKeys] at the given episode - the
     * Downloaded badge's question.
     *
     * A set of keys rather than one because a title id has flavours (an IMDb id,
     * `tmdb:<n>`, the catalog's own id) and the screen asking the question does
     * not always know which one the download was filed under. Season/episode are
     * part of the match so a downloaded S01E02 does not badge the whole show.
     */
    fun isDownloaded(
        context: Context,
        mediaKeys: Collection<String>,
        season: Int?,
        episode: Int?
    ): Boolean {
        val keys = mediaKeys.filter { it.isNotBlank() }.toSet()
        if (keys.isEmpty()) return false
        return visibleRecords(context.applicationContext).any { record ->
            record.state.isComplete &&
                record.mediaKey in keys &&
                record.season == season &&
                record.episode == episode
        }
    }

    /**
     * The "delete after finishing" half of the settings toggle (spec §4.5).
     *
     * Called once a completion has been FILED - not during playback - so the
     * viewer finishes the episode and the download goes afterwards. Off by
     * default, and a no-op when it is off or when nothing matches.
     *
     * Scoped by the finished record's OWN id ([finishedDownloadIds]), never by
     * its title key: on a series episode that key is the show's, so the old
     * title-keyed match deleted every completed episode of the show the viewer
     * had (audit C2, 2026-10-27).
     */
    fun onTitleCompleted(context: Context, downloadId: String) {
        val app = context.applicationContext
        val located = DownloadsStore.locate(app, downloadId)
        if (!DownloadsStore.getDeleteAfterFinishForProfile(app, located?.profileId)) return
        val activeMatches = finishedDownloadIds(DownloadsStore.records(app), downloadId)
        val ids = if (activeMatches.isNotEmpty()) {
            activeMatches
        } else if (located != null) {
            finishedDownloadIds(listOf(located.record), downloadId)
        } else {
            emptyList()
        }
        ids.forEach { delete(app, it) }
    }

    /**
     * Profile deletion: that profile's records and its bytes go, and no other
     * profile's are touched (spec §7).
     *
     * The records live in a preference namespace the profile wipe already clears,
     * so this exists for the BYTES: each download has to leave the downloader's
     * index, which is what frees its cache entry. Called before the wipe, while
     * the records can still be read. Removal is synchronous (not a fire-and-
     * forget coroutine), so the wipe cannot race the byte removal, and the
     * profile-blind sweep runs after it to reclaim anything left behind.
     */
    fun deleteAllForProfile(context: Context, profileId: String) {
        if (profileId.isBlank()) return
        val app = context.applicationContext
        // Read THAT profile's own store, not the active one: a profile deleted
        // while another is on screen still has downloads to remove, and the
        // active profile's records are not its own.
        val mine = DownloadsStore.recordsFor(app, profileId)
        val downloadManager = ensure(app) ?: return
        mine.forEach { record ->
            removeFromDownloader(app, downloadManager, record.id)
            // A profile's completed/partial bytes are owned by its record; drop
            // the record's cache key/namespace explicitly as well as through
            // Media3 so the awaited removal cannot leave spans behind if the
            // service is slow. Namespace isolation keeps sibling downloads safe.
            removeCachedDownload(record)
        }
        sweepOrphansInternal(app, downloadManager)
        refresh(app, persist = false)
    }

    /**
     * Bytes the orphan-sweep can reclaim right now: live index entries that no
     * record in ANY profile owns. Same profile-blind ownership rule as the
     * sweep itself; never reads or reports a title.
     */
    fun reclaimableBytes(context: Context): Long {
        val app = context.applicationContext
        val downloadManager = manager ?: ensure(app) ?: return 0L
        val live = readLive(downloadManager)
        if (!live.readOk) return 0L
        val owned = DownloadsStore.allRecords(app).mapTo(HashSet()) { it.id }
        return reclaimableOrphanBytes(owned, live.byId)
    }

    /**
     * Force-sweeps orphan index entries and returns the bytes that were
     * reclaimable when it started. The automatic sweep runs on manager init and
     * after profile delete; this is the same operation for a caller that wants
     * to reclaim immediately.
     */
    fun sweepOrphans(context: Context): Long {
        val app = context.applicationContext
        val downloadManager = ensure(app) ?: return 0L
        val reclaimed = sweepOrphansInternal(app, downloadManager)
        if (reclaimed > 0L) refresh(app, persist = false)
        return reclaimed
    }

    private fun sweepOrphansInternal(app: Context, downloadManager: DownloadManager): Long {
        val live = readLive(downloadManager)
        if (!live.readOk) return 0L
        // Ownership is profile-blind: a record in ANY profile protects its own
        // bytes. Only live index entries with no record at all are swept.
        val owned = DownloadsStore.allRecords(app).mapTo(HashSet()) { it.id }
        val orphans = orphanDownloadIds(owned, live.byId.keys)
        if (orphans.isEmpty()) return 0L
        val reclaimable = reclaimableOrphanBytes(owned, live.byId)
        orphans.forEach { id ->
            val request = runCatching { downloadManager.downloadIndex.getDownload(id)?.request }
                .getOrNull()
            removeFromDownloader(app, downloadManager, id)
            // Belt and braces for the bytes: removal through the service is
            // asynchronous, so also drop the orphan request's own cache key or
            // namespaced keys.
            request?.let { req -> removeCachedRequest(req) }
        }
        Log.i(TAG, "orphan sweep removed=${orphans.size} reclaimable=$reclaimable")
        return reclaimable
    }

    // ── Playback of a download ────────────────────────────────────────────────

    /** The record a playback launch names, or null when this phone no longer has it. */
    fun playbackRecord(context: Context, downloadId: String?): DownloadRecord? =
        downloadId?.takeIf { it.isNotBlank() }
            ?.let { id -> DownloadsStore.locate(context.applicationContext, id)?.record }

    /**
     * Whether the bytes are here to play.
     *
     * Both halves are required: the record must say Downloaded, and the
     * downloader must still hold it as completed. A record that survived but
     * whose cache entry did not (storage cleared behind the app, a partial
     * delete) answers false, which is what turns into "This download is no
     * longer on this phone" instead of a player that opens and then fails
     * halfway in (spec §6).
     */
    fun isPlayable(context: Context, downloadId: String?): Boolean =
        playbackStatus(context, downloadId) == DownloadPlaybackStatus.PLAYABLE

    /**
     * Whether a downloaded play may open right now, using the one visibility
     * gate the list and badge read (B2/B4).
     *
     * HIDDEN (another profile's record, or above the active kids ceiling) is
     * deliberately distinct from MISSING: a ceiling refusal must not reclassify
     * good bytes as "no longer on this phone".
     */
    fun playbackStatus(context: Context, downloadId: String?): DownloadPlaybackStatus {
        val app = context.applicationContext
        if (downloadId.isNullOrBlank()) return DownloadPlaybackStatus.MISSING
        val located = DownloadsStore.locate(app, downloadId)
            ?: return DownloadPlaybackStatus.MISSING
        val record = located.record
        val activeProfileId = ProfileStorage.activeProfileId(app)
        val kidsMaxAge = kidsCeilingForProfile(app, activeProfileId)
        if (!DownloadAccess.visibleForOwner(record, located.profileId, activeProfileId, kidsMaxAge)) {
            return DownloadPlaybackStatus.HIDDEN
        }
        // Batch D4: unavailable storage is not a missing/deleted download.
        val storage = DownloadsFiles.resolve(app)
        if (storage is DownloadsFiles.Resolution.Unavailable) {
            return DownloadPlaybackStatus.UNAVAILABLE
        }
        val downloadManager = ensure(app) ?: return DownloadPlaybackStatus.UNAVAILABLE
        val live = readLive(downloadManager)
        // A downloader that could not be asked is not a downloader that has
        // lost the bytes: verify the cache spans directly rather than painting
        // a hiccup as missing.
        if (!live.readOk) {
            return if (record.state.isComplete && verifyRecordCache(record).ok) {
                DownloadPlaybackStatus.PLAYABLE
            } else if (record.state.isComplete) {
                DownloadPlaybackStatus.MISSING
            } else {
                DownloadPlaybackStatus.MISSING
            }
        }
        return if (isPlayable(record, live.byId[record.id])) {
            // Batch D2: play-time cache miss on a Downloaded record reclassifies
            // honestly (caller marks missing) instead of the A4 network fallback.
            if (verifyRecordCache(record).ok) DownloadPlaybackStatus.PLAYABLE
            else DownloadPlaybackStatus.MISSING
        } else {
            DownloadPlaybackStatus.MISSING
        }
    }

    /** Marks a record whose bytes have gone, so the list offers a Retry rather than a Play. */
    fun markMissing(context: Context, downloadId: String) {
        val app = context.applicationContext
        // Storage unavailable is not a proven missing file: do not corrupt the
        // record while the volume is away.
        if (!DownloadsFiles.isAvailable(app)) return
        val located = DownloadsStore.locate(app, downloadId) ?: return
        val profileId = located.profileId
        markLocally(app, profileId, downloadId) {
            it.copy(
                state = DownloadState.FAILED,
                reason = DownloadFailureCode.MISSING,
                stopReason = DownloadStopReason.NONE,
                waitingForNetwork = false
            )
        }
        refreshProfile(app, profileId, persist = true)
        if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
            refresh(app, persist = false)
        }
    }

    /**
     * The data source a downloaded session reads through: this cache, and no
     * network at all.
     *
     * That second half is the whole point. Media3 stores a download in its cache
     * rather than exporting a file, so "play the local file" is "read this URI
     * from this cache" - and the one thing that must never happen is a cache miss
     * quietly becoming a network fetch of the source URL, which would look like
     * it worked on the sofa and fail on the plane. So the upstream factory here
     * is an OkHttp client whose only interceptor refuses every request: a cache
     * miss fails the session with the same words the launch-time check uses,
     * instead of streaming (spec §6's last bullet).
     */
    fun playbackDataSourceFactory(context: Context, record: DownloadRecord): DataSource.Factory? {
        val downloadCache = cache ?: return null
        val factory = CacheDataSource.Factory()
            .setCache(downloadCache)
            .setUpstreamDataSourceFactory(
                OkHttpDataSource.Factory(offlineClient()).setUserAgent(downloadUserAgent)
            )
            // Read-only: a playback must not write cache entries of its own, or
            // the download's byte accounting stops matching what is on disk.
            .setCacheWriteDataSinkFactory(null)
        // Batch D3: namespaced downloads read through the same prefix factory;
        // legacy records with an empty namespace keep their old key shape.
        if (record.cacheNamespace.isNotBlank()) {
            val namespace = record.cacheNamespace
            factory.setCacheKeyFactory(
                CacheKeyFactory { dataSpec ->
                    DownloadCacheKeys.keyForNamespace(
                        namespace,
                        dataSpec.key ?: dataSpec.uri.toString()
                    )
                }
            )
        }
        return factory
    }

    /**
     * A data source that refuses every upstream request. Used as the last
     * resort for a downloaded session when its cache or record is unavailable,
     * so a download can fail but never silently become a stream.
     */
    fun offlinePlaybackDataSourceFactory(): DataSource.Factory =
        OkHttpDataSource.Factory(offlineClient()).setUserAgent(downloadUserAgent)

    /** The MediaItem cache key a downloaded session must carry, or null for adaptive rows. */
    fun playbackCacheKey(record: DownloadRecord): String? = record.customCacheKey

    // ── Internals ────────────────────────────────────────────────────────────

    /**
     * The downloader's view of every download it knows, and whether reading it
     * actually worked - which is the difference between "this download is gone"
     * and "this device could not be asked".
     */
    private data class LiveSnapshot(
        val byId: Map<String, LiveDownload>,
        val readOk: Boolean
    )

    /** The downloader's view of every download it knows, by id. */
    private fun readLive(downloadManager: DownloadManager?): LiveSnapshot {
        val manager = downloadManager ?: return LiveSnapshot(emptyMap(), false)
        return runCatching {
            // Media3 has no per-download "waiting for the network" flag: a
            // download held back by an unmet requirement is simply left QUEUED
            // while the MANAGER reports the requirement. The manager's own
            // unmet mask is therefore the honest signal, read once per pass.
            val networkUnmet = (manager.notMetRequirements and
                (Requirements.NETWORK or Requirements.NETWORK_UNMETERED)) != 0
            val out = LinkedHashMap<String, LiveDownload>()
            val cursor: DownloadCursor = manager.downloadIndex.getDownloads()
            try {
                while (cursor.moveToNext()) {
                    val download = cursor.download
                    out[download.request.id] = LiveDownload(
                        state = liveStateOf(download.state),
                        percent = download.percentDownloaded.takeIf { it >= 0f },
                        bytesDownloaded = download.bytesDownloaded,
                        totalBytes = download.contentLength,
                        waitingForNetwork = networkUnmet &&
                            download.state == Download.STATE_QUEUED,
                        failureCode = if (download.state == Download.STATE_FAILED) {
                            reportedFailureCodes[download.request.id]
                        } else {
                            null
                        },
                        stopReason = download.stopReason
                    )
                }
            } finally {
                cursor.close()
            }
            LiveSnapshot(out, readOk = true)
        }.onFailure {
            Log.w(TAG, "download index read failed: ${it.message}")
        }.getOrDefault(LiveSnapshot(emptyMap(), readOk = false))
    }

    /** Media3's state ints, in this module's vocabulary. */
    private fun liveStateOf(state: Int): LiveDownloadState = when (state) {
        Download.STATE_QUEUED -> LiveDownloadState.QUEUED
        Download.STATE_DOWNLOADING -> LiveDownloadState.DOWNLOADING
        Download.STATE_STOPPED -> LiveDownloadState.STOPPED
        Download.STATE_COMPLETED -> LiveDownloadState.COMPLETED
        Download.STATE_FAILED -> LiveDownloadState.FAILED
        else -> LiveDownloadState.REMOVED
    }

    private fun removeFromDownloader(context: Context, manager: DownloadManager, id: String) {
        runCatching {
            DownloadService.sendRemoveDownload(context, DownloadsService::class.java, id, false)
        }.onFailure { Log.w(TAG, "remove $id failed: ${it.message}") }
        // Belt and braces for the in-memory view: the service's own removal is
        // asynchronous, and the row must stop being listed the moment it is
        // deleted even if the service is slow to answer.
        val tracked = runCatching { manager.downloadIndex.getDownload(id) }.getOrNull()
        if (tracked != null) {
            runCatching { manager.removeDownload(id) }
                .onFailure { Log.w(TAG, "index removal of $id failed: ${it.message}") }
        }
    }

    /** Removes every cached key of one record, or only its exact legacy key. */
    private fun removeCachedDownload(record: DownloadRecord) {
        val downloadCache = cache ?: return
        val keys = runCatching {
            if (record.cacheNamespace.isNotBlank()) {
                downloadCache.keys.filter { DownloadCacheKeys.belongsTo(record, it) }
            } else {
                listOf(DownloadCacheKeys.baseKey(record)).filter { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
        removeCachedKeys(downloadCache, keys)
    }

    /** Removes cached keys for a DownloadRequest (namespaced or legacy). */
    private fun removeCachedRequest(request: DownloadRequest) {
        val downloadCache = cache ?: return
        val keys = runCatching {
            val namespace = DownloadCacheKeys.requestNamespace(request)
            if (namespace != null) {
                downloadCache.keys.filter { it.startsWith(namespace) }
            } else {
                val key = request.customCacheKey?.takeIf { it.isNotBlank() }
                    ?: request.uri.toString()
                listOf(key).filter { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
        removeCachedKeys(downloadCache, keys)
    }

    /** Media3's Cache.removeResource is worker-thread annotated. */
    private fun removeCachedKeys(downloadCache: SimpleCache, keys: List<String>) {
        if (keys.isEmpty()) return
        scope.launch {
            keys.forEach { key ->
                runCatching { downloadCache.removeResource(key) }
                    .onFailure { Log.w(TAG, "cache cleanup failed: ${it.message}") }
            }
        }
    }

    /**
     * Gathers the cache evidence for one record and applies the shared D2
     * verification rule. Used both at completion and at play time so a short,
     * corrupt, HTML, or playlist-only result can never paint Downloaded.
     */
    private fun verifyRecordCache(
        record: DownloadRecord,
        downloadedBytes: Long = record.bytesDownloaded
    ): CompletionVerification {
        val downloadCache = cache
            ?: return CompletionVerification(false, DownloadFailureCode.INCOMPLETE)
        val keys = runCatching {
            downloadCache.keys.filter { DownloadCacheKeys.belongsTo(record, it) }
        }.getOrDefault(emptyList())
        val primaryKey = DownloadCacheKeys.primaryKey(record)
        val manifestKey = DownloadCacheKeys.manifestKey(record)
        val contiguous = runCatching {
            downloadCache.getCachedLength(primaryKey, 0L, Long.MAX_VALUE)
        }.getOrDefault(0L).coerceAtLeast(0L)
        val cachedBytes = runCatching {
            keys.sumOf { key ->
                downloadCache.getCachedSpans(key).sumOf { span ->
                    if (!span.isCached) 0L else span.length.coerceAtLeast(0L)
                }
            }
        }.getOrDefault(0L).coerceAtLeast(0L)
        val adaptive = DownloadMedia.isAdaptive(record.mimeType, record.sourceUrl)
        val segmentKeys = if (adaptive) {
            keys.count { it != manifestKey && it != primaryKey }
        } else {
            0
        }
        val declared = record.totalBytes.takeIf { it > 0L }
            ?: record.declaredSizeBytes?.takeIf { it > 0L }
            ?: -1L
        return DownloadIntegrity.verify(
            CompletionEvidence(
                contentType = record.mimeType,
                adaptive = adaptive,
                declaredBytes = if (adaptive) -1L else declared,
                downloadedBytes = downloadedBytes,
                contiguousBytes = contiguous,
                cachedBytes = cachedBytes,
                segmentKeys = segmentKeys,
                isolatedNamespace = record.cacheNamespace.isNotBlank()
            )
        )
    }

    /**
     * Writes one record's change through to its OWNING profile store, when it
     * is there to change. Callers refresh the owning/profile view explicitly, so
     * a loop over several downloads does not re-read the whole index per row.
     */
    private fun markLocally(
        context: Context,
        profileId: String?,
        id: String,
        change: (DownloadRecord) -> DownloadRecord
    ): Boolean {
        val now = System.currentTimeMillis()
        return DownloadsStore.mutateForProfile(context, profileId) { current ->
            if (current.none { it.id == id }) current
            else current.map { record ->
                if (record.id == id) change(record).copy(updatedAt = now) else record
            }
        }
    }

    /**
     * Tells the downloader that a download needs a network, while each
     * download's OWN cellular permission is enforced by a per-download stop
     * reason ([enforceOwnershipRules]). A global UNMETERED requirement would
     * couple profiles: one profile's unmetered-only row would block another
     * profile's cellular-allowed row, and a toggle flip would change rules the
     * other profile already captured (Batch B1).
     */
    private fun applyNetworkRequirement(context: Context, downloadManager: DownloadManager) {
        // The manager-level rule only says "a network is needed". Cellular
        // permission is per DOWNLOAD ([DownloadOwnership]) because one global
        // UNMETERED rule would let a kid's toggle block an adult's allowed
        // transfer, or an adult's rule leak into the kid's queue (B1).
        downloadManager.setRequirements(Requirements(Requirements.NETWORK))
    }

    /**
     * Registers for network changes so a download held by its owning profile's
     * cellular rule starts or stops when the connection's metered state moves.
     * Registered once with the singleton manager; the callback runs on the
     * manager's own scope.
     */
    private fun registerNetworkRules(app: Context) {
        val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refreshOwnershipRules(app)
            override fun onLost(network: Network) = refreshOwnershipRules(app)
            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) = refreshOwnershipRules(app)
        }
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }
            .onFailure { Log.w(TAG, "download network rule listener failed: ${it.message}") }
    }

    private fun refreshOwnershipRules(app: Context) {
        scope.launch {
            val downloadManager = ensure(app) ?: return@launch
            runCatching { enforceOwnershipRules(app, downloadManager) }
            // Persist the network hold stop reason when connectivity moves.
            refresh(app, persist = true)
        }
    }

    /**
     * Applies every owning profile's cellular permission and budget stamp to
     * the downloads in the shared index. Only partial rows are held; a record
     * in another profile is evaluated against THAT profile's own stamp, and
     * the viewer's own pause (STOP_REASON_PAUSED) is never overwritten.
     */
    private fun enforceOwnershipRules(app: Context, downloadManager: DownloadManager) {
        val now = System.currentTimeMillis()
        val metered = NetworkMetering.isMetered(app)
        val stamps = HashMap<String?, Long>()
        DownloadsStore.allLocated(app).forEach { located ->
            val record = located.record
            if (!record.state.isPartial) return@forEach
            val owner = located.profileId
            val stamp = stamps.getOrPut(owner) {
                DownloadsStore.budgetExhaustedAtForProfile(app, owner)
            }
            val hold = DownloadOwnership.holdFor(record, metered, stamp, now)
            applyOwnershipHold(app, downloadManager, record, hold)
            if (hold == DownloadHold.BUDGET) {
                markLocally(app, owner, record.id) { current ->
                    if (current.state.isPartial &&
                        current.stopReason != DownloadStopReason.USER
                    ) {
                        current.copy(
                            state = DownloadState.PAUSED,
                            reason = DownloadFailureCode.BUDGET,
                            stopReason = DownloadStopReason.BUDGET,
                            waitingForNetwork = false
                        )
                    } else {
                        current
                    }
                }
            }
        }
        stamps.forEach { (owner, stamp) ->
            if (stamp > 0L && DownloadBudget.mayAutoResume(stamp, now)) {
                DownloadsStore.clearBudgetExhaustedForProfile(app, owner)
            } else if (stamp > 0L) {
                scheduleBudgetAutoResume(app, stamp)
            }
        }
    }

    /**
     * Schedules the one timer that resumes budget-paused downloads when the
     * quiet window clears without a relaunch (Batch C2). An earlier pending
     * timer is kept; when it fires it reschedules the next remaining stamp.
     */
    @Synchronized
    private fun scheduleBudgetAutoResume(app: Context, stampMs: Long) {
        if (FormFactor.isTv || stampMs <= 0L) return
        val due = stampMs + DownloadBudget.QUIET_AFTER_TIMEOUT_MS
        val now = System.currentTimeMillis()
        if (due <= now) return
        if (budgetResumeScheduledAt <= due) return
        budgetResumeScheduledAt = due
        scope.launch {
            delay((due - System.currentTimeMillis()).coerceAtLeast(1L))
            synchronized(this@DownloadsManager) {
                budgetResumeScheduledAt = Long.MAX_VALUE
            }
            runCatching { autoResumeBudgetPausedDownloads(app) }
                .onFailure { Log.w(TAG, "budget auto-resume failed: ${it.message}") }
        }
    }

    /**
     * Resumes downloads that a platform-budget pause held, once their owning
     * profile's quiet window has cleared (Batch C2). The viewer's own pauses
     * carry [DownloadStopReason.USER] and are never touched.
     */
    private fun autoResumeBudgetPausedDownloads(app: Context) {
        val now = System.currentTimeMillis()
        val owners = LinkedHashSet<String?>()
        owners += ProfileStorage.activeProfileId(app)
        DownloadsStore.allLocated(app).forEach { owners += it.profileId }
        val releasedOwners = HashSet<String?>()
        owners.forEach { owner ->
            val stamp = DownloadsStore.budgetExhaustedAtForProfile(app, owner)
            when {
                stamp <= 0L -> releasedOwners += owner
                DownloadBudget.mayAutoResume(stamp, now) -> {
                    DownloadsStore.clearBudgetExhaustedForProfile(app, owner)
                    releasedOwners += owner
                }
                else -> scheduleBudgetAutoResume(app, stamp)
            }
        }
        if (releasedOwners.isEmpty()) return
        val downloadManager = ensure(app) ?: return
        runCatching { enforceOwnershipRules(app, downloadManager) }
        DownloadsStore.allLocated(app).forEach { located ->
            if (located.profileId !in releasedOwners) return@forEach
            if (located.record.stopReason != DownloadStopReason.BUDGET) return@forEach
            markLocally(app, located.profileId, located.record.id) { current ->
                if (current.stopReason == DownloadStopReason.BUDGET) {
                    current.copy(
                        state = if (current.state == DownloadState.PAUSED) {
                            DownloadState.QUEUED
                        } else {
                            current.state
                        },
                        reason = null,
                        stopReason = DownloadStopReason.NONE,
                        waitingForNetwork = false
                    )
                } else {
                    current
                }
            }
        }
        runCatching { applyNetworkRequirement(app, downloadManager) }
        runCatching { DownloadService.start(app, DownloadsService::class.java) }
        // The store already holds the released rows; a non-persisting refresh
        // publishes them while the downloader's listener catches up.
        refresh(app, persist = false)
        Log.i(TAG, "downloads resumed after platform budget window")
    }

    /**
     * The stop reason a viewer's Resume should leave on the download: the
     * owning profile's cellular hold when it still refuses mobile data, else
     * none. Replaces the old unconditional STOP_REASON_NONE so Resume can
     * never start a unmetered-only download on cellular (B1).
     */
    private fun resumeStopReason(
        app: Context,
        record: DownloadRecord,
        ownerProfileId: String?
    ): Int {
        val metered = NetworkMetering.isMetered(app)
        val stamp = DownloadsStore.budgetExhaustedAtForProfile(app, ownerProfileId)
        val hold = DownloadOwnership.holdFor(record, metered, stamp, System.currentTimeMillis())
        return DownloadOwnership.stopReasonFor(hold)
    }

    /** Applies the hold for one record just added or resumed. */
    private fun applyOwnershipHoldForRecord(app: Context, record: DownloadRecord) {
        if (!record.state.isPartial) return
        val downloadManager = ensure(app) ?: return
        val metered = NetworkMetering.isMetered(app)
        val stamp = DownloadsStore.budgetExhaustedAtForProfile(app, record.profileId)
        val hold = DownloadOwnership.holdFor(record, metered, stamp, System.currentTimeMillis())
        applyOwnershipHold(app, downloadManager, record, hold)
    }

    private fun applyOwnershipHold(
        app: Context,
        downloadManager: DownloadManager,
        record: DownloadRecord,
        hold: DownloadHold
    ) {
        val live = runCatching { downloadManager.downloadIndex.getDownload(record.id) }.getOrNull()
        val current = live?.stopReason
        if (hold == DownloadHold.NONE) {
            if (current == STOP_REASON_PAUSED) return
            if (current == DownloadOwnership.STOP_REASON_CELLULAR ||
                current == DownloadBudget.STOP_REASON
            ) {
                setRecordStopReason(app, downloadManager, record.id, Download.STOP_REASON_NONE)
            }
            return
        }
        if (current == STOP_REASON_PAUSED) return
        val reason = DownloadOwnership.stopReasonFor(hold)
        if (current != reason) {
            setRecordStopReason(app, downloadManager, record.id, reason)
        }
    }

    private fun setRecordStopReason(
        app: Context,
        downloadManager: DownloadManager,
        id: String,
        reason: Int
    ) {
        val present = runCatching { downloadManager.downloadIndex.getDownload(id) }
            .getOrNull() != null
        if (present) {
            runCatching { downloadManager.setStopReason(id, reason) }
                .onFailure { Log.w(TAG, "stop reason for $id failed: ${it.message}") }
        } else {
            // The add intent is still queued: the service applies the stop
            // reason right after adding the request.
            runCatching {
                DownloadService.sendSetStopReason(
                    app,
                    DownloadsService::class.java,
                    id,
                    reason,
                    false
                )
            }.onFailure { Log.w(TAG, "queued stop reason for $id failed: ${it.message}") }
        }
    }

    /**
     * Legacy records (ratingChecked = false) get one background re-resolution
     * per process, written back into their OWN profile store.
     */
    private fun scheduleRatingResolutions(
        app: Context,
        ownerProfileId: String?,
        records: List<DownloadRecord>
    ) {
        records.filter { !it.ratingChecked && it.id.isNotBlank() }.forEach { record ->
            if (!ratingAttempts.add(record.id)) return@forEach
            scope.launch {
                val lookup = runCatching {
                    DownloadRating.resolve(app, record.mediaKey, record.parentType)
                }.getOrNull() ?: return@launch
                if (!lookup.checked) return@launch
                DownloadsStore.mutateForProfile(app, ownerProfileId) { current ->
                    current.map { existing ->
                        if (existing.id == record.id && !existing.ratingChecked) {
                            existing.copy(rating = lookup.rating, ratingChecked = true)
                        } else {
                            existing
                        }
                    }
                }
                refreshProfile(app, ownerProfileId, persist = true)
            }
        }
    }

    /**
     * The client a download's own requests use (Batch D5). The download id is
     * bound at DownloaderFactory creation time, so every request for that
     * download (manifest, segments, redirects on the same call) attaches ONLY
     * its own headers. Two downloads on one host never share cookies through
     * host/directory prefix matching.
     */
    private fun downloadClient(context: Context, downloadId: String) =
        BaseHttpClient.derived {
            // A download is a whole-file playback read, so it takes the
            // playback receive window (spec 2026-12-08, F1).
            socketFactory(PlaybackSocketTuning.socketFactory)
            addInterceptor(RecordHeaderInterceptor { recordHeaders(context, downloadId) })
        }

    /**
     * Headers captured for the EXACT download identity. Read from the store per
     * request rather than cached, because the headers belong to a record that
     * can be deleted mid-transfer and a stale map is how a deleted download
     * keeps fetching. Deliberately profile-blind: the download belongs to the
     * profile captured at enqueue.
     */
    private fun recordHeaders(context: Context, downloadId: String): Map<String, String> {
        return DownloadOwnership.headersForDownload(DownloadsStore.allRecords(context), downloadId)
    }

    /** A client that cannot fetch anything, for a session that must read only the cache. */
    private fun offlineClient() = BaseHttpClient.derived {
        addInterceptor { chain: Interceptor.Chain ->
            throw IOException(DownloadFailureReasons.MISSING)
        }
    }

    /**
     * Whether the device has a usable connection right now - the enqueue gate's
     * own question, public because the surfaces ask it to decide what to offer
     * BEFORE a press rather than after one.
     *
     * Answers true when the platform cannot be asked at all: the gate's purpose
     * is to catch a phone that obviously has no network, not to become a second
     * connectivity oracle that blocks downloads on a device whose service
     * happens to be missing.
     */
    fun isOnline(context: Context): Boolean {
        val manager = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
            as? android.net.ConnectivityManager ?: return true
        return runCatching {
            val network = manager.activeNetwork ?: return@runCatching false
            val caps = manager.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private data class MediaProbe(
        val lengthBytes: Long?,
        val mimeType: String?,
        val adaptive: Boolean,
        val finalUrl: String
    )

    private sealed interface ProbeResult {
        data class Ok(val media: MediaProbe) : ProbeResult
        data class Refused(val reason: String) : ProbeResult
    }

    private data class ProbeResponse(
        val ok: Boolean,
        val contentType: String?,
        val contentLength: Long?,
        val contentRange: String?,
        val body: ByteArray?
    )

    /**
     * Batch D1/D3 probe. Validates the HTTP status and content type before a
     * row can enqueue, reads a declared length from HEAD or a small range GET,
     * sniffs manifest/HTML bytes when the type is generic or missing, and for
     * HLS pins the picked quality's variant URI from the master playlist.
     */
    private suspend fun probeMedia(
        url: String,
        headers: Map<String, String>,
        hintedMime: String?,
        qualityLabel: String
    ): ProbeResult = withContext(Dispatchers.IO) {
        runCatching {
            val client = BaseHttpClient.get()
            val head = runCatching {
                val builder = Request.Builder().url(url).head().withHeaders(headers)
                client.newCall(builder.build()).execute().use { response ->
                    ProbeResponse(
                        ok = response.isSuccessful,
                        contentType = response.header("Content-Type"),
                        contentLength = response.header("Content-Length")
                            ?.toLongOrNull()?.takeIf { it > 0L },
                        contentRange = response.header("Content-Range"),
                        body = null
                    )
                }
            }.getOrNull()

            val headOk = head?.ok == true
            val headType = head?.contentType
            val headAdaptive = DownloadMedia.isAdaptiveContentType(headType)
            val hintedAdaptive = DownloadMedia.isAdaptive(hintedMime, url)
            var rangeLoaded: ProbeResponse? = null
            fun loadRange(): ProbeResponse? {
                rangeLoaded?.let { return it }
                val loaded = runCatching {
                    val builder = Request.Builder().url(url)
                        .header("Range", "bytes=0-2047")
                        .withHeaders(headers)
                    client.newCall(builder.build()).execute().use { response ->
                        val bytes = if (response.isSuccessful) {
                            runCatching { response.peekBody(2048).bytes() }.getOrNull()
                        } else {
                            null
                        }
                        ProbeResponse(
                            ok = response.isSuccessful,
                            contentType = response.header("Content-Type"),
                            contentLength = response.header("Content-Length")
                                ?.toLongOrNull()?.takeIf { it > 0L },
                            contentRange = response.header("Content-Range"),
                            body = bytes
                        )
                    }
                }.getOrNull()
                rangeLoaded = loaded
                return loaded
            }

            if (!headOk) {
                val range = loadRange()
                    ?: return@runCatching ProbeResult.Refused(DownloadFailureCode.FAILED)
                if (!range.ok) {
                    return@runCatching ProbeResult.Refused(DownloadFailureCode.FAILED)
                }
            }

            val needsBody = !headOk ||
                headType == null ||
                DownloadMedia.isGenericContentType(headType) ||
                headAdaptive ||
                hintedAdaptive ||
                !DownloadMedia.isAcceptableContentType(headType)
            val range = if (needsBody) loadRange() else null
            if (range != null && !range.ok) {
                return@runCatching ProbeResult.Refused(DownloadFailureCode.FAILED)
            }

            val headTypeOk = DownloadMedia.isAcceptableContentType(headType)
            val rangeType = range?.contentType
            val rangeTypeOk = DownloadMedia.isAcceptableContentType(rangeType)
            if (!headTypeOk || !rangeTypeOk) {
                return@runCatching ProbeResult.Refused(DownloadFailureCode.FAILED)
            }
            if (DownloadMedia.looksLikeHtml(head?.body) ||
                DownloadMedia.looksLikeHtml(range?.body)
            ) {
                return@runCatching ProbeResult.Refused(DownloadFailureCode.FAILED)
            }

            val sniffed = DownloadMedia.sniffManifest(range?.body)
            val contentHeader = when {
                !headType.isNullOrBlank() && !DownloadMedia.isGenericContentType(headType) -> headType
                !rangeType.isNullOrBlank() && !DownloadMedia.isGenericContentType(rangeType) -> rangeType
                else -> headType ?: rangeType
            }
            val manifestKind = when {
                sniffed != null -> sniffed
                DownloadMedia.isHlsType(contentHeader) -> ManifestKind.HLS
                DownloadMedia.isDashType(contentHeader) -> ManifestKind.DASH
                DownloadMedia.isSmoothType(contentHeader) -> ManifestKind.SMOOTH
                else -> null
            }
            val adaptive = manifestKind != null ||
                DownloadMedia.isAdaptiveContentType(contentHeader) ||
                (hintedAdaptive && (contentHeader.isNullOrBlank() ||
                    DownloadMedia.isGenericContentType(contentHeader)))
            val canonical = DownloadMedia.canonicalMimeType(contentHeader, manifestKind)
                ?: (if (adaptive) DownloadMedia.mimeForManifest(ManifestKind.HLS) else null)
                ?: hintedMime

            if (adaptive) {
                val isHls = manifestKind == ManifestKind.HLS ||
                    DownloadMedia.isHlsType(contentHeader) ||
                    (hintedAdaptive && manifestKind == null && DownloadMedia.hasAdaptiveExtension(url))
                val manifestText = if (isHls) {
                    fetchManifestText(client, url, headers)
                        ?: return@runCatching ProbeResult.Refused(DownloadFailureCode.FAILED)
                } else {
                    null
                }
                if (DownloadMedia.looksLikeHtml(manifestText)) {
                    return@runCatching ProbeResult.Refused(DownloadFailureCode.FAILED)
                }
                val pinned = if (isHls) {
                    DownloadMedia.pinHlsVariant(url, manifestText, qualityLabel)
                } else {
                    null
                }
                ProbeResult.Ok(
                    MediaProbe(
                        lengthBytes = null,
                        mimeType = if (isHls) DownloadMedia.MIME_HLS else canonical,
                        adaptive = true,
                        finalUrl = pinned ?: url
                    )
                )
            } else {
                val length = probeLengthFrom(headLength = head?.contentLength, range = range)
                ProbeResult.Ok(
                    MediaProbe(
                        lengthBytes = length,
                        mimeType = canonical,
                        adaptive = false,
                        finalUrl = url
                    )
                )
            }
        }.getOrElse { ProbeResult.Refused(DownloadFailureCode.FAILED) }
    }

    private fun Request.Builder.withHeaders(headers: Map<String, String>): Request.Builder {
        headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) header(key, value)
        }
        return this
    }

    private fun fetchManifestText(
        client: okhttp3.OkHttpClient,
        url: String,
        headers: Map<String, String>
    ): String? {
        return runCatching {
            val builder = Request.Builder().url(url).get().withHeaders(headers)
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val type = response.header("Content-Type")
                if (type != null && !DownloadMedia.isAcceptableContentType(type)) {
                    return@use null
                }
                val text = response.body?.string() ?: return@use null
                if (text.isBlank() || DownloadMedia.looksLikeHtml(text)) null else text
            }
        }.getOrNull()
    }

    private fun probeLengthFrom(headLength: Long?, range: ProbeResponse?): Long? {
        val rangeTotal = range?.contentRange
            ?.let { Regex("""/(\d+)\s*$""").find(it)?.groupValues?.getOrNull(1)?.toLongOrNull() }
            ?.takeIf { it > 0L }
        if (rangeTotal != null) return rangeTotal
        if (range != null && range.contentLength != null) {
            // A 200 response to the range request is the full body length; a
            // 206 without Content-Range must not report the 2 KB chunk as size.
            val isPartial = range.contentRange?.startsWith("bytes ", ignoreCase = true) == true
            if (!isPartial && range.contentLength > 2048L) return range.contentLength
        }
        return headLength
    }

    /** The mime type a row's URL announces, when it announces one. */
    private fun resolvedMimeType(url: String): String? {
        val lower = url.lowercase().substringBefore('?')
        return when {
            lower.endsWith(".m3u8") -> "application/x-mpegURL"
            lower.endsWith(".mpd") -> "application/dash+xml"
            lower.endsWith(".ism") || lower.contains(".ism/manifest") ->
                "application/vnd.ms-sstr+xml"

            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".ts") -> "video/mp2t"
            else -> null
        }
    }

    /**
     * The launch extra that tells the player it is opening a download.
     *
     * Public because two modules have to agree on it: the mobile UI writes it,
     * NativePlayerActivity reads it. An extra rather than a field on
     * Screen.Player, deliberately - the player already takes a downloaded
     * session's url as its `stream_url`, so a download is a normal playback with
     * one extra fact, not a second kind of screen.
     */
    const val EXTRA_DOWNLOAD_ID = "download_id"

    private const val TV_REFUSED = DownloadFailureCode.TV_REFUSED
    private const val LIVE_REFUSED = DownloadFailureCode.LIVE_REFUSED
    private const val NO_STORAGE = DownloadFailureCode.NO_STORAGE
    private const val ALREADY_DOWNLOADED = DownloadFailureCode.ALREADY_DOWNLOADED
    private const val NOT_FOUND = DownloadFailureCode.NOT_FOUND
}

/** What one Download action is for: the row's context plus the title it belongs to. */
data class DownloadTarget(
    val parentType: String,
    val parentId: String,
    /** The title's display name, or the episode's own line for a series. */
    val title: String,
    val episodeLabel: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val posterUrl: String? = null,
    /** The picked row's quality label - shown on the download row as the choice made. */
    val qualityLabel: String,
    /** The episode's stream id, so a downloaded play files the same history row. */
    val episodeStreamId: String? = null,
    /** The episode's runtime, for the resolver's segment guard. */
    val runtimeMinutes: Int? = null,
    /** Server-declared media size (Stream.behaviorHints.videoSize), when known. */
    val declaredSizeBytes: Long? = null
)

/** The outcome of asking for a download, so the caller can say the right thing. */
sealed interface DownloadEnqueueResult {
    data class Started(val id: String) : DownloadEnqueueResult
    data class Refused(val reason: String) : DownloadEnqueueResult
}

/** One record as the target a Retry re-enqueues under. */
internal fun DownloadRecord.downloadTarget(): DownloadTarget = DownloadTarget(
    parentType = parentType,
    parentId = parentId,
    title = title,
    episodeLabel = episodeLabel,
    season = season,
    episode = episode,
    posterUrl = posterUrl,
    qualityLabel = qualityLabel,
    episodeStreamId = episodeStreamId,
    declaredSizeBytes = declaredSizeBytes
)

/** The one interceptor the download fetches need: exact-download headers. */
private class RecordHeaderInterceptor(
    private val headersFor: () -> Map<String, String>
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val headers = headersFor()
        if (headers.isEmpty()) return chain.proceed(request)
        val builder: Request.Builder = request.newBuilder()
        headers.forEach { (name, value) -> if (value.isNotBlank()) builder.header(name, value) }
        return chain.proceed(builder.build())
    }
}
