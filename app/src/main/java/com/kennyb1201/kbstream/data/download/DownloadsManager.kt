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
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadCursor
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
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

    private val _records = MutableStateFlow<List<DownloadRecord>>(emptyList())

    /** Legacy records whose one rating lookup has already been tried this process. */
    private val ratingAttempts: MutableSet<String> = ConcurrentHashMap.newKeySet()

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
            Log.w(TAG, "no usable download directory; downloads are unavailable here")
            return null
        }
        return runCatching {
            val database = StandaloneDatabaseProvider(app)
            val downloadCache = SimpleCache(dir, NoOpCacheEvictor(), database)
            val downloadManager = DownloadManager(
                app,
                database,
                downloadCache,
                OkHttpDataSource.Factory(downloadClient(app)).setUserAgent(downloadUserAgent),
                executor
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
                    finalException?.let {
                        Log.w(TAG, "download ${download.request.id} reported ${it.javaClass.simpleName}")
                    }
                    // Progress is in-memory; a terminal state is worth a write,
                    // because it is what has to survive the process. Write the
                    // OWNING profile captured from the record, not whichever
                    // profile happens to be active at this tick.
                    val terminal = download.state == Download.STATE_COMPLETED ||
                        download.state == Download.STATE_FAILED
                    val located = DownloadsStore.locate(app, download.request.id)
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
            Log.w(TAG, "download manager could not start: ${it.message}")
            // A cache that cannot open must not take the app with it: the
            // feature degrades to "no downloads", the way every other
            // startup-time subsystem here degrades.
        }.getOrNull()
    }

    /**
     * Application start on a phone: build the manager, apply the Wi-Fi rule, and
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
        val downloadManager = ensure(app) ?: return
        // Hold each profile's downloads by its OWN cellular permission and
        // budget stamp before deciding whether the active profile may start.
        runCatching { enforceOwnershipRules(app, downloadManager) }
        val exhaustedAt = DownloadsStore.budgetExhaustedAt(app)
        if (!DownloadBudget.mayAutoResume(exhaustedAt, System.currentTimeMillis())) {
            // The platform stopped this service for the day. Walking straight
            // back into the same spent budget is the restart loop the spec
            // names; the rows stay paused and say why, and a viewer's Resume
            // press still goes through (see [resume]).
            Log.i(TAG, "downloads left paused: the platform budget ran out recently")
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
            runCatching {
                downloadManager?.setStopReason(download.request.id, DownloadBudget.STOP_REASON)
            }.onFailure { Log.w(TAG, "budget stop ${download.request.id} failed: ${it.message}") }
            val located = DownloadsStore.locate(app, download.request.id)
            val owner = located?.profileId
            owners += owner
            markLocally(app, owner, download.request.id) {
                it.copy(
                    state = DownloadState.PAUSED,
                    percent = null,
                    reason = DownloadBudget.REASON
                )
            }
        }
        if (owners.isEmpty()) {
            DownloadsStore.markBudgetExhausted(app, now)
        } else {
            owners.forEach { owner ->
                DownloadsStore.markBudgetExhaustedForProfile(app, owner, now)
            }
        }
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
        val downloadManager = manager
        val live = readLive(downloadManager)
        val lowOnSpace = isLowOnSpace(app)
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
                val merged = reconcile(record, live.byId[record.id], live.readOk, lowOnSpace, now)
                    ?: return@mapNotNull null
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

        // A download that failed because the device ran out of room must not
        // leave its partial bytes behind (spec §7): the row stays, with the
        // reason, and the corpse goes. The removal frees the cache entry, which
        // is what makes the header total and the device's free space agree
        // again.
        if (live.readOk) {
            merged.filter { it.reason == DownloadSpace.OUT_OF_SPACE_REASON }
                .forEach { failed ->
                    downloadManager?.let { removeFromDownloader(app, it, failed.id) }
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
        return when (val prep = prepareEnqueue(app, stream, target, profileId)) {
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
                runCatching { applyOwnershipHoldForRecord(app, prep.record) }
                refreshProfile(app, profileId, persist = true)
                if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
                    refresh(app, persist = false)
                }
                Log.i(TAG, "enqueued ${prep.record.id} (${prep.record.qualityLabel})")
                DownloadEnqueueResult.Started(prep.record.id)
            }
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
        val gate = DownloadGates.evaluate(
            stream = stream,
            isLiveChannel = target.parentType == "channel",
            online = isOnline(app)
        )
        when (gate) {
            DownloadGate.Hidden -> return EnqueuePreparation.Refused(LIVE_REFUSED)
            is DownloadGate.Disabled -> return EnqueuePreparation.Refused(gate.reason)
            DownloadGate.Offline -> return EnqueuePreparation.Refused(DownloadGates.CONNECT_TO_DOWNLOAD)
            is DownloadGate.Allowed -> Unit
        }

        // A hash-only row resolves first, through the very path a stream press
        // uses - and a resolve that fails is this download's failure, with the
        // resolver's own words (spec §5).
        val resolved = if (gate.needsResolve) {
            val request = TorBoxResolve.TorBoxRequest(
                season = target.season,
                episode = target.episode,
                runtimeMinutes = target.runtimeMinutes,
                parentId = target.parentId.takeIf { it.isNotBlank() }
            )
            runCatching { TorBoxResolve.playableStream(app, stream, request) }.getOrNull()
                ?: return EnqueuePreparation.Refused(DownloadFailureReasons.RESOLVE_FAILED)
        } else {
            stream
        }
        val url = resolved.url?.trim().orEmpty()
        if (url.isBlank()) {
            return EnqueuePreparation.Refused(DownloadFailureReasons.NO_SOURCE)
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

        // Known length is refused BEFORE a byte is written; unknown length
        // starts and lets the downloader's own failure speak (spec §3).
        val mimeType = resolvedMimeType(url)
        val length = probeLength(url, resolved.requestHeaders, mimeType)
        val free = DownloadsFiles.directory(app)?.usableSpace ?: 0L
        if (!DownloadSpace.hasRoomFor(free, length)) {
            return EnqueuePreparation.Refused(DownloadSpace.NOT_ENOUGH_SPACE)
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

        val customCacheKey = if (isAdaptive(mimeType, url)) null else id
        val request = DownloadRequest.Builder(id, Uri.parse(url))
            .apply {
                mimeType?.let { setMimeType(it) }
                customCacheKey?.let { setCustomCacheKey(it) }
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
            sourceUrl = url,
            customCacheKey = customCacheKey,
            mimeType = mimeType,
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
            totalBytes = length ?: retryOf?.totalBytes?.takeIf { it > 0L }
                ?: DownloadSpace.UNKNOWN_LENGTH,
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
            markLocally(app, profileId, id) { it.copy(state = DownloadState.PAUSED, percent = null) }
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
        if (!located.record.infoHash.isNullOrBlank()) {
            // A hash row's signed URL may have expired while it was stopped.
            // Re-resolve once before resuming so the expired link cannot only
            // fail into a destructive retry.
            scope.launch { resumeByReResolving(app, profileId, id) }
            return
        }
        markLocally(app, profileId, id) { it.copy(state = DownloadState.QUEUED, reason = null) }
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
                val updated = prep.record.copy(state = DownloadState.QUEUED, reason = null)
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
                    paintRetryRefusal(app, profileId, old, DownloadFailureReasons.FAILED)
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
        val located = DownloadsStore.locate(app, id)
        val profileId = located?.profileId
        if (located != null) {
            val removed = DownloadsStore.removeForProfile(app, profileId, id)
            if (!removed) {
                Log.w(TAG, "delete refused: record removal did not commit")
                return
            }
        }
        manager?.let { removeFromDownloader(app, it, id) }
        if (located != null) {
            refreshProfile(app, profileId, persist = false)
            if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
                refresh(app, persist = false)
            }
        } else {
            refresh(app, persist = false)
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
        val located = DownloadsStore.locate(app, id)
            ?: return DownloadEnqueueResult.Refused(NOT_FOUND)
        val old = located.record
        val profileId = located.profileId
        return when (val prep = prepareEnqueue(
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
                    paintRetryRefusal(app, profileId, old, DownloadFailureReasons.FAILED)
                    return DownloadEnqueueResult.Refused(DownloadFailureReasons.FAILED)
                }
                runCatching { applyOwnershipHoldForRecord(app, prep.record) }
                refreshProfile(app, profileId, persist = true)
                if (com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(app) != profileId) {
                    refresh(app, persist = false)
                }
                DownloadEnqueueResult.Started(prep.record.id)
            }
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
        DownloadsStore.mutateForProfile(app, profileId) { current ->
            current.map { record ->
                if (record.id != old.id) record
                else record.copy(
                    state = DownloadState.FAILED,
                    reason = reason,
                    percent = null,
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
     * Re-applies the Wi-Fi rule. Called when either toggle is flipped, so the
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
        refresh(app, persist = false)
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
            // the record's cache key explicitly as well as through Media3 so the
            // awaited removal cannot leave spans behind if the service is slow.
            val cacheKey = record.customCacheKey ?: record.sourceUrl
            if (cacheKey.isNotBlank()) {
                runCatching { cache?.removeResource(cacheKey) }
                    .onFailure { Log.w(TAG, "profile delete cache cleanup failed: ${it.message}") }
            }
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
            // asynchronous, so also drop the orphan request's own cache key.
            request?.let { req ->
                val key = req.customCacheKey ?: req.uri.toString()
                if (key.isNotBlank()) runCatching { cache?.removeResource(key) }
            }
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
        val downloadManager = ensure(app) ?: return DownloadPlaybackStatus.MISSING
        val live = readLive(downloadManager)
        // A downloader that could not be asked is not a downloader that has
        // lost the bytes: the record's own answer stands, because refusing a
        // play the viewer can see in the list would turn a hiccup into "this
        // download is no longer on this phone".
        if (!live.readOk) {
            return if (record.state.isComplete) {
                DownloadPlaybackStatus.PLAYABLE
            } else {
                DownloadPlaybackStatus.MISSING
            }
        }
        return if (isPlayable(record, live.byId[record.id])) {
            DownloadPlaybackStatus.PLAYABLE
        } else {
            DownloadPlaybackStatus.MISSING
        }
    }

    /** Marks a record whose bytes have gone, so the list offers a Retry rather than a Play. */
    fun markMissing(context: Context, downloadId: String) {
        val app = context.applicationContext
        val located = DownloadsStore.locate(app, downloadId) ?: return
        val profileId = located.profileId
        markLocally(app, profileId, downloadId) {
            it.copy(
                state = DownloadState.FAILED,
                reason = DownloadFailureReasons.MISSING,
                percent = null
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
        return CacheDataSource.Factory()
            .setCache(downloadCache)
            .setUpstreamDataSourceFactory(
                OkHttpDataSource.Factory(offlineClient()).setUserAgent(downloadUserAgent)
            )
            // Read-only: a playback must not write cache entries of its own, or
            // the download's byte accounting stops matching what is on disk.
            .setCacheWriteDataSinkFactory(null)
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
                            download.state == Download.STATE_QUEUED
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
     * couple profiles: one profile's Wi-Fi-only row would block another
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
            refresh(app, persist = false)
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
                    if (current.state.isPartial) {
                        current.copy(
                            state = DownloadState.PAUSED,
                            reason = DownloadBudget.REASON,
                            percent = null,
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
            }
        }
    }

    /**
     * The stop reason a viewer's Resume should leave on the download: the
     * owning profile's cellular hold when it still refuses mobile data, else
     * none. Replaces the old unconditional STOP_REASON_NONE so Resume can
     * never start a Wi-Fi-only download on cellular (B1).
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
     * The client every download fetch uses: the app's shared client, plus an
     * interceptor that adds each download's own headers to the requests for it.
     *
     * Media3's `DownloadRequest` has no header slot, and a gated host (Referer,
     * Origin, Cookie) answers a header-less request with a throttled or
     * short-lived variant - the same failure the player's own header plumbing
     * exists for. Matching is by exact URL first and by directory prefix after,
     * because an HLS download's segments are fetched as their own URLs: they
     * share the playlist's directory, and that is where the headers have to
     * follow them.
     */
    private fun downloadClient(context: Context) =
        BaseHttpClient.derived {
            // A download is a whole-file playback read, so it takes the
            // playback receive window (spec 2026-12-08, F1).
            socketFactory(PlaybackSocketTuning.socketFactory)
            addInterceptor(RecordHeaderInterceptor { url -> recordHeaders(context, url) })
        }

    /**
     * The headers this app stored for the download the given URL belongs to.
     *
     * Read from the store per request rather than cached, because the headers
     * belong to a record that can be deleted mid-transfer and a stale map is how
     * a deleted download keeps fetching.
     */
    private fun recordHeaders(context: Context, url: String): Map<String, String> {
        // Deliberately profile-blind: the request belongs to a download started
        // under its owning profile, and a mid-transfer profile switch must not
        // strip its headers by making the incoming profile the only store read.
        return DownloadOwnership.headersForUrl(DownloadsStore.allRecords(context), url)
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

    /** True when this device is close enough to full that a failure is worth calling space. */
    private fun isLowOnSpace(context: Context): Boolean {
        val free = DownloadsFiles.directory(context)?.usableSpace ?: return false
        return free < DownloadSpace.MARGIN_BYTES
    }

    /**
     * The row's length before enqueue, when the response states one.
     *
     * A HEAD for a progressive URL is the only pre-enqueue length that can be
     * had for free, and it is what the spec's space rule wants. An adaptive row
     * (HLS/DASH/SmoothStreaming) has no single length to read, and Media3's own
     * estimate needs a Looper-bound `DownloadHelper.prepare` - deliberately not
     * done here: the spec's own fallback for an unknown length is to enqueue and
     * surface the out-of-space failure in the same words, which
     * [DownloadSpace.OUT_OF_SPACE_REASON] does.
     */
    private suspend fun probeLength(
        url: String,
        headers: Map<String, String>,
        mimeType: String?
    ): Long? {
        if (isAdaptive(mimeType, url)) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val builder = Request.Builder().url(url).head()
                headers.forEach { (key, value) -> builder.header(key, value) }
                BaseHttpClient.get().newCall(builder.build()).execute().use { response ->
                    response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                }
            }.getOrNull()
        }
    }

    /**
     * Whether this row is a segmented stream rather than one file.
     *
     * Two signals, because a row often has neither: the mime type when the
     * addon bothered to state one ([resolvedMimeType] reads it off the URL when
     * there is no extension to key on), and the URL's own shape - an `.m3u8` is
     * HLS whatever its content type says, and that is the format downloads of
     * this app's sources mostly are.
     */
    private fun isAdaptive(mimeType: String?, url: String): Boolean {
        val lower = url.lowercase()
        if (mimeType?.startsWith("application/vnd.apple.mpegurl") == true) return true
        if (mimeType?.startsWith("application/x-mpegURL") == true) return true
        if (mimeType?.startsWith("application/dash+xml") == true) return true
        if (mimeType?.startsWith("application/vnd.ms-sstr+xml") == true) return true
        return ADAPTIVE_EXTENSIONS.any { lower.contains(it) }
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

    private const val TV_REFUSED = "Downloads aren't available on this device"
    private const val LIVE_REFUSED = "Live channels can't be downloaded"
    private const val NO_STORAGE = "This device has no room for downloads"
    private const val ALREADY_DOWNLOADED = "Already downloaded"
    private const val NOT_FOUND = "This download is no longer listed"

    private val ADAPTIVE_EXTENSIONS = listOf(".m3u8", ".mpd", ".ism/manifest", ".isml")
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
    val runtimeMinutes: Int? = null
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
    episodeStreamId = episodeStreamId
)

/** The one interceptor the download fetches need: per-URL headers from the records. */
private class RecordHeaderInterceptor(
    private val headersFor: (String) -> Map<String, String>
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val headers = headersFor(request.url.toString())
        if (headers.isEmpty()) return chain.proceed(request)
        val builder: Request.Builder = request.newBuilder()
        headers.forEach { (name, value) -> if (value.isNotBlank()) builder.header(name, value) }
        return chain.proceed(builder.build())
    }
}
