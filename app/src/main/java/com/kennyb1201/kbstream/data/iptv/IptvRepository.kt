package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.kennyb1201.kbstream.data.iptv.db.CachedPlaylistChannelEntity
import com.kennyb1201.kbstream.data.iptv.db.CachedPlaylistChannelRow
import com.kennyb1201.kbstream.data.iptv.db.EpgChannelAliasEntity
import com.kennyb1201.kbstream.data.iptv.db.EpgChannelEntity
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import com.kennyb1201.kbstream.data.iptv.db.EpgSearchIndex
import com.kennyb1201.kbstream.data.iptv.db.GuideAliasMatchRow
import com.kennyb1201.kbstream.data.iptv.db.IptvDatabase
import com.kennyb1201.kbstream.data.iptv.db.PlaylistEpgMatchEntity
import com.kennyb1201.kbstream.data.memory.MemoryPressure
import com.kennyb1201.kbstream.data.memory.ReleaseTier
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.runCatchingCancellable
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Coarse time bucket for the lineup memo key. The guide window slides with
 * `now` on every request, so keying on the raw bounds could never match. One
 * minute is short enough that a memoized "now playing" cannot go visibly stale
 * and long enough to absorb the duplicate request the field log showed.
 */
internal fun guideWindowBucket(utcMillis: Long): Long = utcMillis / GUIDE_WINDOW_BUCKET_MS

internal const val GUIDE_WINDOW_BUCKET_MS = 60_000L

/** A fully-aired program with a resolved catch-up (DVR) playback URL. */
data class CatchupProgram(
    val title: String,
    val description: String?,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val url: String
)

/**
 * One playlist channel's identity, for resolving which guide channel it matches
 * when the caller holds no resolved match yet.
 *
 * The in-player guide is launched from the guide screen's lineup, which carries
 * the resolved [ZapChannel.epgChannelId] — but only once the guide screen's own
 * matching has run against an imported guide. Click into a channel before the
 * import lands and every entry is unmatched, so the player had no guide id to
 * query with and the overlay stayed blank for good. This is what lets the
 * player resolve the match itself, using the same [matchEpgChannel] rules.
 */
data class GuideMatchQuery(
    /** Caller's key for the channel; the resolved id comes back under it. */
    val key: String,
    val epgUrl: String,
    val idCandidates: List<String?>,
    val nameCandidates: List<String?>,
    /**
     * The channel's callsign keys ([epgCallsignKeys]) for the matcher's fourth
     * pass.
     *
     * Callers MUST fill this in: the guide screen resolves locals through it,
     * and a query left at the default would keep the player overlay and
     * catch-up history blank for exactly the channels the lineup now fills -
     * the "guide screen has programs, the player says no guide data" split this
     * module already carries a comment about. Empty stays the default so an
     * older caller and every existing test keep their behaviour.
     */
    val callsignCandidates: List<String?> = emptyList()
)

/**
 * One guide source's stored state, as diagnostics print it (see
 * [IptvRepository.guideStateRows]).
 */
data class GuideSourceState(
    val url: String,
    val channels: Int,
    val programsInWindow: Int,
    /**
     * Channels holding at least one program in the window: the grid's row yield
     * (spec 2026-11-14, F2). Programs can exist while the grid is empty if they
     * all sit on a handful of channels, and only this number shows that.
     */
    val channelsWithPrograms: Int,
    /** The newest program end this source holds, or null when it holds none. */
    val newestProgramEndMs: Long?,
    val hasValidators: Boolean,
    /** B5: last import's count-only diagnosis (no URL/title/body). */
    val lastImport: GuideImportLastRun? = null
)

/**
 * Whether a `304 Not Modified` may be honored for a source with [channels]
 * channels and [programsInWindow] programs inside the window the guide reads.
 *
 * Channels ALONE was the old test, and it is the field report this exists for:
 * a provider whose file did not change kept answering 304 while the stored
 * schedule aged out of the window and the rows were pruned. The channels were
 * still there, so every refresh was honored - a two-second no-op, an empty
 * guide, and no error anywhere. A guide is current only when the schedule the
 * screens read is in it.
 *
 * Pure and separate so the two cases are pinned by a test rather than only by
 * reading the branch.
 */
internal fun honorNotModified(channels: Int, programsInWindow: Int): Boolean =
    channels > 0 && programsInWindow > 0

class IptvRepository(
    context: Context,
    private val client: OkHttpClient = IptvHttpClient.create(),
    private val m3uParser: M3uParser = M3uParser()
) : MemoryPressure.Releasable {
    // Capture the app context: constructor params are not in scope inside
    // custom getter accessors.
    private val appContext: Context = context.applicationContext

    // DB/DAO rebind per access: IptvDatabase.getInstance resolves the ACTIVE
    // profile's scoped DB file. Capturing the DAO once pinned this repository
    // to whatever profile was active at construction - after a switch, reads
    // and imports would land in the previous profile's EPG database.
    private val db: IptvDatabase get() = IptvDatabase.getInstance(appContext)
    private val dao: com.kennyb1201.kbstream.data.iptv.db.IptvDao get() = db.iptvDao()

    /**
     * An importer bound to the guide file it STARTED on ([dbName]).
     *
     * The DAO is re-resolved per batch, so an import survives its database
     * instance being retired and rebuilt mid-flight (see [XmltvImporter]). The
     * NAME check is the other half: if the active profile really changes while
     * the import is running, rebinding blindly would promote the outgoing
     * profile's guide into the incoming profile's database, so the provider
     * fails the import instead and the caller retries on the new profile.
     */
    private fun xmltvImporterFor(
        dbName: String,
        playlistMatchKeys: Set<String>
    ): XmltvImporter = XmltvImporter(
        daoProvider = {
            check(IptvDatabase.activeFileName(appContext) == dbName) {
                "profile changed during guide import"
            }
            dao
        },
        playlistMatchKeys = playlistMatchKeys,
        usableSpaceBytes = {
            appContext.getDatabasePath(dbName).parentFile?.usableSpace
        },
        dbSizeBytes = { guideDbBytes(appContext, dbName) }
    )

    /**
     * Main database file only: A2 excludes the WAL/SHM sidecars from size
     * measurements so a staging transaction's high-water mark is not reported
     * as live guide size.
     */
    private fun guideDbBytes(context: Context, dbName: String): Long {
        val file = context.getDatabasePath(dbName)
        return if (file.exists()) file.length() else 0L
    }

    private fun playlistFailureReason(error: Throwable): String = when {
        error is IptvHttpClient.PermanentHttpException -> "permanent-http"
        error.javaClass.simpleName.contains("Http") -> "http"
        error.javaClass.simpleName.contains("Gzip") -> "gzip"
        else -> error.javaClass.simpleName
    }

    /**
     * The matcher keys of every channel in the configured playlist(s), read
     * from the CACHED playlist rather than the network: an import must not
     * depend on a playlist fetch - the background worker has no UI to trigger
     * one - and the cache is what a cold start has. Anything unreadable
     * contributes nothing, and an empty result means the import keeps every
     * channel's programs exactly as it used to.
     *
     * Pref names match IptvViewModel's: both address the same profile-scoped
     * "iptv_prefs" store.
     */
    private suspend fun playlistGuideMatchKeys(): Set<String> {
        val prefs = iptvPrefs()

        // Parsed by the one rule that also names the guide file (see
        // GuideFiles): channel matching and a guide's identity have to agree on
        // what this profile's playlists are.
        val playlistUrls = playlistUrlsOf(
            playlistUrl = prefs.getString("playlist_url", ""),
            extraPlaylistUrls = prefs.getString("extra_playlist_urls", "")
        )

        if (playlistUrls.isEmpty()) return emptySet()

        val playlistName = prefs.getString("playlist_name", "").orEmpty()
        val keys = HashSet<String>()
        playlistUrls.forEach { url ->
            val cached = runCatchingCancellable { loadCachedPlaylist(url, playlistName) }
                .getOrNull()
                ?: return@forEach
            keys.addAll(playlistEpgMatchKeys(cached.channels))
        }

        Log.i(
            TAG,
            "GUIDE IMPORT MATCH KEYS keys=${keys.size} playlists=${playlistUrls.size}"
        )
        return keys
    }

    /**
     * D2 (2026-12-18): match-record persistence runs off the guide-entry path.
     * The resolved map is authoritative for this entry; persisted rows are a
     * cache for the next one, so the insert may finish after publish.
     */
    private val matchWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Batch D: listeners told after an import promotes a fresh guide. Both an
     * in-app import and the background worker bump [GuideRevision] on this
     * shared instance; the guide screen uses this to re-read its open grid
     * rows in place instead of blanking them.
     */
    private val guidePromotionListeners =
        java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun addGuidePromotionListener(listener: () -> Unit) {
        guidePromotionListeners.addIfAbsent(listener)
    }

    fun removeGuidePromotionListener(listener: () -> Unit) {
        guidePromotionListeners.remove(listener)
    }

    private fun notifyGuidePromoted() {
        guidePromotionListeners.forEach { listener ->
            runCatching { listener() }
        }
    }

    /** Background lineup matching after import/restore; separate from entry reads. */
    private val backgroundMatchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val backgroundMatchMutex = Mutex()
    private val backgroundMatchLock = Any()
    private var backgroundMatchJob: Job? = null
    private val aliasBackfillMutex = Mutex()

    private val guideSnapshotMutex = Mutex()

    // Each entry carries the import revision it was built from, so an import
    // that happened in ANOTHER instance (the background worker owns its own
    // repository) invalidates it too - see GuideRevision.
    private val guideSnapshots = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedGuideSnapshot>(
            MAX_CACHED_GUIDE_SNAPSHOTS,
            0.75f,
            true
        ) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, CachedGuideSnapshot>
            ): Boolean {
                if (size <= MAX_CACHED_GUIDE_SNAPSHOTS) return false
                snapshotTrimDrops++
                return true
            }
        }
    )

    /**
     * What the last [warmGuideSnapshot] did, for the diagnostics dump
     * (2026-12-07).
     *
     * The 0.9.696 paste still paid `snapshot=2729ms` at the entry on a process
     * whose warm was supposed to have built it 12 s in, and nothing in the dump
     * said whether the warm ran, how long it took, or whether what it built was
     * still cached when the entry asked. Without that the next fix is a guess
     * between three answers - the warm never ran, it ran and lost, or it ran and
     * its answer was dropped - so the `iptv:` line carries it.
     */
    @Volatile
    private var lastWarmNote = "none"

    // Batch G (spec 2026-12-18): measure-only counters. Decision gate: do not
    // tune cache size, warm timing or query shape from these until field
    // pastes answer hit rate, warm cost, overlap and rows kept vs returned.
    @Volatile
    private var warmHits = 0
    @Volatile
    private var warmMisses = 0
    @Volatile
    private var warmOverlaps = 0
    @Volatile
    private var snapshotTrimDrops = 0
    @Volatile
    private var gridRowsReturned = 0
    @Volatile
    private var gridRowsKept = 0

    /**
     * The last tier that released the guide caches, for the `iptv:` line
     * (spec 2026-12-16, F2): `critical:windows`, `lowmem:all` or `none`.
     */
    @Volatile
    private var lastReleaseNote = "none"

    /** H5: last playlist load's stream cost and heap before/after, counts only. */
    @Volatile
    private var lastPlaylistLoadNote = "none"

    /**
     * True after a low-memory release dropped the channel snapshot. The app
     * re-warms it on the next foreground return, off the guide entry path.
     */
    @Volatile
    private var snapshotDroppedByLowMemory = false

    // Memoized lineup results. The guide flow is re-subscribed on every screen
    // recomposition and refresh tick, and each pass re-runs the entire
    // pipeline: match resolution plus a program query per 8 channels. The
    // field log caught the identical pass twice inside 0.4s — same batch row
    // counts, same 665 rows emitted — which is pure duplicate DB work. The
    // 14,344-channel snapshot was cached; nothing else was.
    private val guideQueryCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<GuideQueryKey, CachedGuideQuery>(8, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<GuideQueryKey, CachedGuideQuery>
            ): Boolean = size > MAX_CACHED_GUIDE_QUERIES
        }
    )

    /**
     * The grid's window answers, keyed by the read (spec 2026-12-09, F1).
     *
     * [guideQueryCache] serves the list's "now and next" pass only; the grid's
     * [loadGuideGridWindow] had no cache at all, and its keys in the ViewModel
     * live and die with the screen. Every re-entry into the guide (a new
     * ViewModel, the same window) therefore bought the same read again - the
     * 11:34 paste's `query=2447ms` on an entry whose match cache answered in
     * 7 ms. This cache belongs to the repository, which outlives the screen, so
     * the second entry of a process answers from it.
     */
    private val guideGridWindowCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<GuideGridWindowKey, CachedGuideGridWindow>(8, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<GuideGridWindowKey, CachedGuideGridWindow>
            ): Boolean = size > MAX_CACHED_GUIDE_GRID_WINDOWS
        }
    )

    /**
     * A2 (2027-01-01): one hot grid window kept across a CRITICAL trim. The
     * cheap LRU is still cleared as the old contract requires, but the entry
     * that follows does not pay a cold window query when its window is this
     * survivor; LOW_MEMORY still drops it.
     */
    @Volatile
    private var criticalGuideWindowSurvivor:
        Pair<GuideGridWindowKey, CachedGuideGridWindow>? = null

    init {
        // These two caches are the largest Java-heap structures the app builds
        // and they are owned by an Activity-scoped ViewModel, so nothing would
        // otherwise release them for the whole session — including while a 4K
        // player is holding the rest of the heap. Registered here so
        // MemoryPressure can drop them under pressure or before playback.
        MemoryPressure.register(this)
        // Migration backfill runs off the entry path: existing guide channels
        // get their alias rows in the background on the first open after
        // upgrade, never inside a guide entry read.
        matchWriteScope.launch {
            runCatchingCancellable { backfillGuideChannelAliasesIfNeeded() }
        }
    }

    /**
     * Drops the memoized guide state at the full tier, for callers that do not
     * distinguish pressure levels.
     */
    override fun releaseCaches() {
        releaseCaches(ReleaseTier.LOW_MEMORY)
    }

    /**
     * Drops the memoized guide state by rebuild cost (spec 2026-12-16, F2).
     *
     * [ReleaseTier.CRITICAL] keeps the per-EPG-source channel snapshot (every
     * channel plus its two lookup maps, the ~3 s rebuild) and drops only the
     * grid windows and query cache. [ReleaseTier.LOW_MEMORY] drops all three.
     */
    override fun releaseCaches(tier: ReleaseTier) {
        when (tier) {
            ReleaseTier.CRITICAL -> {
                // Critical trim drops the cheap LRU but keeps the entry head
                // window as a survivor (the smallest window is the 8-channel
                // head the next entry asks for first, not the tail chunk that
                // may have been touched last). The next entry restores that
                // exact window instead of paying a cold requery (A2).
                criticalGuideWindowSurvivor = synchronized(guideGridWindowCache) {
                    guideGridWindowCache.entries
                        .minByOrNull { entry ->
                            entry.key.channelIdentities.count { ch -> ch == '\u0001' }
                        }
                        ?.let { it.key to it.value }
                }
                guideQueryCache.clear()
                guideGridWindowCache.clear()
                lastReleaseNote = "critical:windows"
            }
            ReleaseTier.LOW_MEMORY -> {
                guideSnapshots.clear()
                guideQueryCache.clear()
                guideGridWindowCache.clear()
                criticalGuideWindowSurvivor = null
                snapshotDroppedByLowMemory = true
                snapshotTrimDrops++
                lastReleaseNote = "lowmem:all"
            }
        }
    }

    /**
     * A5: drops every in-memory guide cache on a profile switch so the
     * incoming profile can never paint the outgoing profile's snapshot.
     */
    fun clearProfileMemoryCaches() {
        guideSnapshots.clear()
        guideQueryCache.clear()
        guideGridWindowCache.clear()
        criticalGuideWindowSurvivor = null
        lastWarmNote = "none"
        snapshotDroppedByLowMemory = false
    }

    /** Whether a low-memory release dropped the channel snapshot. */
    fun guideSnapshotDropped(): Boolean = snapshotDroppedByLowMemory

    /**
     * Re-warms every configured guide source's snapshot off the entry path
     * (spec 2026-12-16, F2). Called on foreground return after a low-memory
     * drop; the caller checks that playback is not active.
     */
    suspend fun warmConfiguredGuideSnapshots() {
        // I5: snapshot warming is retired. Startup/import only backfills the
        // persisted alias index and prewarms the head matches through it; it
        // never reads every source's whole channel table to build an index.
        runCatchingCancellable { backfillGuideChannelAliasesIfNeeded() }
        runCatchingCancellable { prewarmCachedEntryHeadMatches() }
        snapshotDroppedByLowMemory = false
        lastWarmNote = "alias-index"
    }

    /**
     * What the guide is holding, for the diagnostics dump.
     *
     * These are the app's largest Java-heap structures, so the counts are the
     * number to read after a guide session: snapshots are keyed by EPG source
     * (one per configured source), and the query windows are an LRU against a
     * hard cap — printed with the cap so a leak would show as a climb past it.
     */
    override fun cacheStats(): String =
        "iptv: guideSnapshots=${guideSnapshots.size}/$MAX_CACHED_GUIDE_SNAPSHOTS" +
            " guideQueries=${guideQueryCache.size}/$MAX_CACHED_GUIDE_QUERIES" +
            " guideWindows=${guideGridWindowCache.size}/$MAX_CACHED_GUIDE_GRID_WINDOWS" +
            " warm=$lastWarmNote" +
            " warmHits=$warmHits warmMisses=$warmMisses warmOverlap=$warmOverlaps" +
            " snapTrimDrop=$snapshotTrimDrops" +
            " snapHeapKb=${snapshotHeapEstimateKb()}" +
            " gridRowsRet=$gridRowsReturned gridRowsKept=$gridRowsKept" +
            " guideRelease=$lastReleaseNote" +
            " playlistLoad=$lastPlaylistLoadNote"

    /**
     * Forgets one playlist's own storage: its cached channel list and every
     * guide match recorded against it.
     *
     * The removal half of Playlist Setup's per-source Remove. Deleting the
     * CACHE is what makes a removed source stop answering the reads that do not
     * go through the configured-URL list (a stale match, a cold-start cache
     * read), and deleting the MATCHES is what takes its rows out of the guide
     * immediately instead of at the next import's prune. The guide SOURCE
     * itself - the EPG URL and its channels - is a separate source and is left
     * alone: it may serve other playlists.
     *
     * The DAO's replace-with-nothing transaction is the primitive: it exists to
     * rewrite one playlist's cache, and rewriting it to no rows is exactly the
     * delete, matches included.
     */
    suspend fun forgetPlaylist(playlistUrl: String): Unit = withContext(Dispatchers.IO) {
        val normalizedUrl = playlistUrl.trim()
        if (normalizedUrl.isEmpty()) return@withContext
        // Batch B4: the guide file is shared by profiles on the same playlist.
        // One profile's forget must not delete cached rows/matches another
        // profile still reads; only the per-profile prefs are its own.
        if (GuideFiles.playlistReferencedByOtherProfile(
                appContext,
                com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(appContext),
                normalizedUrl
            )
        ) {
            PlaylistContentFingerprint.clear(appContext, normalizedUrl)
            Log.i(
                TAG,
                "PLAYLIST FORGET KEPT SHARED source=${Redaction.url(normalizedUrl)}"
            )
            return@withContext
        }
        dao.replaceCachedPlaylistChannels(
            playlistUrl = normalizedUrl,
            channels = emptyList()
        )
        PlaylistContentFingerprint.clear(appContext, normalizedUrl)
        Log.i(TAG, "PLAYLIST FORGOTTEN source=${Redaction.url(normalizedUrl)}")
    }

    suspend fun loadPlaylist(
        playlistUrl: String,
        playlistName: String? = null,
        forceFresh: Boolean = false
    ): IptvPlaylist = withContext(Dispatchers.IO) {
        val normalizedUrl = playlistUrl.trim()
        var playlistBytesRead = 0L
        val loadStartedAt = System.currentTimeMillis()
        val heapBeforeKb = usedHeapKb()
        var responseEtag: String? = null
        var responseLastModified: String? = null

        // C1: stream the M3U line by line (plain or raw gzip) with bounded
        // lines instead of materializing the whole body as bytes + String.
        // There is no invented total-byte ceiling; stored channels/time hold
        // the bound. Any failure names bytes read and reason class, never the
        // URL or body text.
        val parsed: IptvPlaylist = if (IptvLocalImportRules.isPlaylistKey(normalizedUrl)) {
            // Batch G4: an imported local M3U file is read from this profile's
            // app-private store, then parsed by the same M3U parser/policy.
            val bytes = LocalIptvStore.read(appContext, null, normalizedUrl)
                ?: error("Local playlist file missing")
            playlistBytesRead = bytes.size.toLong()
            withContext(Dispatchers.Default) {
                java.io.ByteArrayInputStream(bytes).use { stream ->
                    m3uParser.parse(
                        input = stream,
                        sourceUrl = normalizedUrl,
                        playlistName = playlistName
                    )
                }
            }
        } else try {
            // Batch H1: a conditional refresh sends the stored validators, so
            // an unchanged playlist answers 304 with no body. Only a caller
            // that explicitly forces fresh (or a profile with no cached rows)
            // pays for a full download.
            val validators = if (forceFresh) null else PlaylistCacheHeaders.get(appContext, normalizedUrl)
            val first = fetchPlaylistConditional(
                normalizedUrl = normalizedUrl,
                playlistName = playlistName,
                validators = validators,
                onBytesRead = { bytes -> playlistBytesRead = bytes }
            )
            if (first is IptvHttpClient.PlaylistFetch.NotModified) {
                val cached = loadCachedPlaylist(normalizedUrl, playlistName)
                if (cached != null) {
                    // B3: a 304 body carries no max_connections; restore the
                    // persisted caps and re-register before serving the cache.
                    LiveStreamCapStore.attach(appContext)
                    LiveStreamCapStore.restoreInto(LiveStreamConnectionGate.shared)
                    cached.registerProviderLimits()
                    val now = System.currentTimeMillis()
                    PlaylistRefreshStore.record(
                        appContext,
                        normalizedUrl,
                        now,
                        "not-modified",
                        cached.channels.size,
                        playlistBytesRead
                    )
                    Log.i(
                        TAG,
                        "PLAYLIST NOT MODIFIED channels=${cached.channels.size} " +
                            "source=${Redaction.url(normalizedUrl)}"
                    )
                    lastPlaylistLoadNote = "channels=${cached.channels.size} bytes=0 " +
                        "elapsedMs=${(now - loadStartedAt).coerceAtLeast(0L)} outcome=304 " +
                        "heapBeforeKb=$heapBeforeKb heapAfterKb=${usedHeapKb()}"
                    return@withContext cached
                }
                // A 304 over an empty cache is not a usable lineup: ask again
                // unconditionally rather than paint nothing.
                val second = fetchPlaylistConditional(
                    normalizedUrl = normalizedUrl,
                    playlistName = playlistName,
                    validators = null,
                    onBytesRead = { bytes -> playlistBytesRead = bytes }
                )
                when (second) {
                    is IptvHttpClient.PlaylistFetch.Streamed -> {
                        responseEtag = second.etag
                        responseLastModified = second.lastModified
                        second.value
                    }
                    is IptvHttpClient.PlaylistFetch.NotModified ->
                        error("Playlist server answered 304 to an unconditional request")
                }
            } else {
                val streamed = first as IptvHttpClient.PlaylistFetch.Streamed
                responseEtag = streamed.etag
                responseLastModified = streamed.lastModified
                streamed.value
            }
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            val keptCount = runCatching { dao.countCachedPlaylistChannels(normalizedUrl) }
                .getOrDefault(0)
            PlaylistRefreshStore.record(
                appContext,
                normalizedUrl,
                System.currentTimeMillis(),
                "failed",
                keptCount,
                playlistBytesRead
            )
            Log.w(
                TAG,
                "PLAYLIST LOAD FAILED source=${Redaction.url(normalizedUrl)} " +
                    "bytesRead=$playlistBytesRead reason=${playlistFailureReason(error)}"
            )
            throw error
        }
        if (!m3uParser.sawM3uMarker) {
            error("Playlist response does not look like M3U")
        }
        // Only a body that actually parsed as M3U earns validators: storing a
        // login page's ETag would let the next refresh receive 304 and keep
        // serving the cache forever.
        if (!IptvLocalImportRules.isPlaylistKey(normalizedUrl)) {
            PlaylistCacheHeaders.put(
                appContext,
                normalizedUrl,
                responseEtag,
                responseLastModified
            )
        }
        Log.i(
            TAG,
            "PLAYLIST PARSED channels=${parsed.channels.size} " +
                "bytesRead=$playlistBytesRead source=${Redaction.url(normalizedUrl)}"
        )

        // The built-in lineup's US-only rule, at the one choke point every load
        // of it passes through (see [FreeLineup.isUsChannel]): `us.m3u` is a
        // country list that still carries a few international feeds, and the
        // filter has to be a LOAD rule rather than an install step - the
        // install, a refresh, and the same URL pasted into the primary or the
        // extras slot all arrive here, and each write replaces every cached row
        // for this URL, so a refreshed playlist cannot leak a foreign entry
        // back in.
        //
        // Scoped to that URL deliberately. Any other playlist - a provider's, a
        // custom one - keeps every channel it has, whatever country its ids
        // name; "US only" is a promise about THIS lineup, not a global filter.
        val playlist = if (normalizedUrl.equals(FreeLineup.PLAYLIST_URL, ignoreCase = true)) {
            val kept = parsed.channels.filter(FreeLineup::isUsChannel)
            Log.i(
                TAG,
                "PLAYLIST US FILTER kept=${kept.size} " +
                    "dropped=${parsed.channels.size - kept.size} " +
                    "source=${Redaction.url(normalizedUrl)}"
            )
            parsed.copy(channels = kept)
        } else {
            parsed
        }
        // Batch B1: a body that parsed to zero or implausibly few channels
        // (login page, truncated download, header-only M3U) never replaces the
        // cached lineup or its guide matches. Return the last good cached
        // listing and mark it so the caller can show the kept-live status.
        val cachedCount = dao.countCachedPlaylistChannels(normalizedUrl)
        if (PlaylistShrinkGuard.shouldKeepCached(cachedCount, playlist.channels.size)) {
            val cached = loadCachedPlaylist(normalizedUrl, playlistName)
            Log.w(
                TAG,
                "PLAYLIST SHRINK GUARD kept cached source=${Redaction.url(normalizedUrl)} " +
                    "cachedChannels=$cachedCount parsedChannels=${playlist.channels.size}"
            )
            if (cached != null) {
                // The suspicious parsed body's caps were not registered; keep
                // the cached caps restored/registered instead.
                LiveStreamCapStore.attach(appContext)
                LiveStreamCapStore.restoreInto(LiveStreamConnectionGate.shared)
                cached.registerProviderLimits()
                PlaylistRefreshStore.record(
                    appContext,
                    normalizedUrl,
                    System.currentTimeMillis(),
                    "guarded",
                    cached.channels.size,
                    playlistBytesRead
                )
                return@withContext cached.copy(shrinkGuardKeptLive = true)
            }
            // B5: a guarded body must NOT fall through to the accepted path when
            // the cache could not be reconstructed; registering the suspicious
            // parse or overwriting the store would defeat the guard.
            Log.w(
                TAG,
                "PLAYLIST SHRINK GUARD no cached body source=${Redaction.url(normalizedUrl)} " +
                    "cachedChannels=$cachedCount parsedChannels=${playlist.channels.size}"
            )
            return@withContext playlist.copy(shrinkGuardKeptLive = true)
        }

        // B2/B3: only an accepted lineup may register/persist its provider
        // max_connections; a shrink-guarded body must not lower a good cap.
        playlist.registerProviderLimits(appContext)

        Log.d(
            TAG,
            "PLAYLIST CACHE WRITE START channels=${playlist.channels.size} " +
                "source=${Redaction.url(normalizedUrl)}"
        )

        // Same reasoning as the guide writes: this replaces every cached
        // channel row in one transaction, and a playlist refresh can be
        // triggered while something is already playing.
        EpgWriteGate.holdWhilePlaying()
        dao.replaceCachedPlaylistChannels(
            playlistUrl = normalizedUrl,
            channels = playlist.channels.mapIndexed { index, channel ->
                channel.toCachedEntity(
                    playlistUrl = normalizedUrl,
                    position = index
                )
            }
        )
        PlaylistContentFingerprint.record(appContext, normalizedUrl, playlist.channels)
        val finishedAt = System.currentTimeMillis()
        PlaylistRefreshStore.record(
            appContext,
            normalizedUrl,
            finishedAt,
            "fresh",
            playlist.channels.size,
            playlistBytesRead
        )
        lastPlaylistLoadNote = "channels=${playlist.channels.size} bytes=$playlistBytesRead " +
            "elapsedMs=${(finishedAt - loadStartedAt).coerceAtLeast(0L)} outcome=200 " +
            "heapBeforeKb=$heapBeforeKb heapAfterKb=${usedHeapKb()}"

        Log.d(
            TAG,
            "PLAYLIST CACHE WRITE END channels=${playlist.channels.size} " +
                "source=${Redaction.url(normalizedUrl)}"
        )

        playlist
    }

    /**
     * Batch H1: one conditional playlist GET, parsing on the IO stream (the
     * conditional successor of streamPlaylistWithRetry()). The response
     * validators are stored on a 200 here so every caller (entry, background
     * refresh, the all-profile worker) keeps them in step.
     */
    private suspend fun fetchPlaylistConditional(
        normalizedUrl: String,
        playlistName: String?,
        validators: GuideCacheValidators?,
        onBytesRead: (Long) -> Unit
    ): IptvHttpClient.PlaylistFetch<IptvPlaylist> {
        val fetch = withContext(Dispatchers.Default) {
            IptvHttpClient.streamPlaylistConditionalWithRetry(
                client = client,
                url = normalizedUrl,
                validators = validators,
                onBytesRead = onBytesRead
            ) { stream ->
                m3uParser.parse(
                    input = stream,
                    sourceUrl = normalizedUrl,
                    playlistName = playlistName
                )
            }
        }
        return fetch
    }

    private fun usedHeapKb(): Long {
        val runtime = Runtime.getRuntime()
        return ((runtime.totalMemory() - runtime.freeMemory()) / 1024L).coerceAtLeast(0L)
    }

    /**
     * Imports one EPG source, and answers HOW it ended.
     *
     * [joinActiveImport] is the normal case and stays the invariant: callers
     * that ask for the same URL at the same time (the background worker and the
     * guide screen) share one download rather than racing two of them. It is
     * turned off by exactly one caller - the stall watchdog's retry, which must
     * open a connection of its own instead of awaiting the attempt it has just
     * aborted, since that attempt is still unwinding and would fail the retry
     * with its own cancellation.
     *
     * [forceFresh] is the manual IMPORT EPG button's: it sends NO validators, so
     * the server has to answer with a body. The button is the viewer's recovery
     * act ("the one I press because the last one wedged"), and a conditional
     * fetch turns it into the same two-second `304` no-op the automatic refresh
     * already performed - which is exactly the state the field report came from.
     * Every automatic path keeps the conditional fetch: the bandwidth saving is
     * theirs to keep.
     */
    suspend fun importGuide(
        epgUrl: String,
        joinActiveImport: Boolean = true,
        forceFresh: Boolean = false,
        displaceActive: Boolean = false
    ): GuideImportOutcome = withContext(Dispatchers.IO) {
        val normalizedUrl = epgUrl.trim()
        require(normalizedUrl.isNotBlank()) { "EPG URL is required" }

        val requestKey = normalizeGuideKey(normalizedUrl)
        val waiter = CompletableDeferred<Result<GuideImportOutcome>>()
        val myJob = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]

        // The attempt this call displaces, if any. Cancelled OUTSIDE the lock
        // below.
        var displaced: kotlinx.coroutines.Job? = null

        val activeImport = importRequestMutex.withLock {
            val running = if (joinActiveImport) {
                if (displaceActive) {
                    // A recovery press displaces the owner even though ordinary
                    // callers still join: take its Job, cancel it below, and
                    // replace the map entry so a fresh download starts now.
                    displaced = activeImportJobs.remove(requestKey)
                    activeGuideImports.remove(requestKey)
                    null
                } else {
                    activeGuideImports[requestKey]?.also {
                        Log.w(TAG, "GUIDE IMPORT JOIN source=${Redaction.url(normalizedUrl)}")
                    }
                }
            } else {
                // The retry is displacing an attempt, not merely ignoring it.
                // It used to REPLACE the map entry and leave the previous owner
                // running: both attempts then staged under the same
                // "<url>@importing" key, and `swapStagedGuideIntoLive` is a
                // clear-live-then-re-key-staged in one transaction - so a wedged
                // attempt that un-wedged after the retry had finished deleted
                // the retry's complete live guide and promoted its own partial
                // leftovers. Taking the owner's Job is what lets this call stop
                // it; the importer's own pre-swap ensureActive() is the second
                // half of the same guard.
                displaced = activeImportJobs.remove(requestKey)
                activeGuideImports.remove(requestKey)
                null
            }
            running ?: waiter.also {
                activeGuideImports[requestKey] = it
                if (myJob != null) activeImportJobs[requestKey] = myJob
                Log.d(TAG, "GUIDE IMPORT START source=${Redaction.url(normalizedUrl)}")
            }
        }
        displaced?.cancel()

        val disposition = when {
            activeImport !== waiter -> "joined"
            displaced != null -> "displaced-wedged"
            else -> "fresh"
        }
        Log.d(
            TAG,
            "GUIDE IMPORT DISPOSITION source=${Redaction.url(normalizedUrl)} " +
                "disposition=$disposition displaced=${displaced != null}"
        )

        if (activeImport !== waiter) {
            val joined = activeImport.await()
            val existingRun = GuideImportLastRunStore.get(appContext, normalizedUrl)
            val joinedBase = when (val joinedOutcome = joined.getOrNull()) {
                is GuideImportOutcome.Imported -> "promoted"
                is GuideImportOutcome.Unchanged -> "unchanged"
                is GuideImportOutcome.EmptyFeedKeptLive -> "refused"
                is GuideImportOutcome.Failed -> "failed"
                is GuideImportOutcome.Cancelled -> "cancelled"
                null -> existingRun?.outcome?.substringAfter(':') ?: "failed"
            }
            if (joined.isSuccess || existingRun != null) {
                GuideImportLastRunStore.put(
                    appContext,
                    normalizedUrl,
                    (existingRun ?: GuideImportLastRun()).copy(outcome = "joined:$joinedBase")
                )
            }
            return@withContext joined.getOrThrow()
        }

        try {
            // The playlist's matcher keys, read once: they are what the importer
            // filters with AND what a resumed import's validity is keyed on.
            val matchKeys = playlistGuideMatchKeys()
            val importer = xmltvImporterFor(
                dbName = IptvDatabase.activeFileName(appContext),
                playlistMatchKeys = matchKeys
            )
            val matchKeysFingerprint = GuideImportCheckpointCodec.fingerprint(matchKeys)
            // Whether this call actually parsed a body. A `304 Not Modified`
            // leaves the rows exactly as they were, so it must not bump the
            // revision or drop the snapshot cache - doing so would tell every
            // live instance to re-read rows that never changed.
            var importedFresh = false
            // Channel ids before the import, for the routine-refresh check: a
            // stable channel set keeps the negative-match stamp (and its
            // verdicts) intact; only a material change rotates it.
            val previousChannelIds = dao.getChannelIdsForSource(normalizedUrl).toSet()
            val hadDurableStamp = GuideImportStamp.hasRecorded(appContext, normalizedUrl)
            fun recordOutcomeOnly(base: String) {
                val prior = GuideImportLastRunStore.get(appContext, normalizedUrl)
                GuideImportLastRunStore.put(
                    appContext,
                    normalizedUrl,
                    (prior ?: GuideImportLastRun()).copy(outcome = "$disposition:$base")
                )
            }
            // Plain runCatching, deliberately: `waiter.complete(result)` on the
            // next line is what releases every other caller that joined this
            // import (see the activeGuideImports handshake above), so the block
            // has to hand back a Result even when this coroutine is canceled -
            // a rethrow here would leave those joiners awaiting a deferred
            // nobody completes. The cancellation still propagates:
            // result.getOrThrow() rethrows it just below.
            val result: Result<GuideImportOutcome> = runCatching {
                // ── the Xumo adapter ─────────────────────────────────────
                // A JSON source is not a file to download: it is fetched page
                // by page and translated in memory, and the XMLTV that comes
                // out goes to the SAME importer as every other source - so the
                // staged swap, the empty-feed guard, prune and the profile pin
                // are this call's, not a parallel implementation's.
                //
                // Routed BEFORE the validators block because there is nothing
                // to make conditional: no server holds this document, so a
                // validator would be inventing an ETag for bytes we generated.
                // Kept inside this runCatching so it completes `waiter` and
                // joins the same failure shape as every other source.
                //
                // SCOPE: this source is NOT resumable. Its XMLTV is generated
                // page by page at fetch time, so no validator identifies the
                // document a checkpoint's rows came from - and a checkpoint
                // that cannot prove it matches is exactly the wrong guide the
                // validity rule exists to refuse. A stopped Free TV import
                // therefore starts from its first page again; what it keeps
                // is Part 1's retry (it no longer waits for the 6h tick).
                if (normalizedUrl == XumoGuide.SOURCE_KEY) {
                    val translator = XumoEpgTranslator { url ->
                        // Reuses the playlist/guide fetcher's retry and backoff,
                        // so a stalled Xumo page is retried like a stalled
                        // download. A page that still fails throws, which is a
                        // per-source failure (see the caller's error handling).
                        IptvHttpClient.fetchTextWithRetry(client, url)
                    }
                    // The window the importer stores is the window the adapter
                    // must cover: passing the same pair to both is what makes
                    // §7's day-coverage rule and the importer's row filter
                    // agree instead of guessing at each other.
                    val nowMs = System.currentTimeMillis()
                    val windowStartMs = nowMs - EpgWindow.PAST_MS
                    val windowEndMs = nowMs + EpgWindow.FUTURE_MS
                    val stats = translator.fetch(windowStartMs, windowEndMs).use { stream ->
                        importer.import(normalizedUrl, stream, windowStartMs, windowEndMs)
                    }
                    importedFresh = !stats.keptLiveByGuard
                    return@runCatching streamedOutcome(stats)
                }

                // Batch G4: an imported local XMLTV guide is read from this
                // profile's app-private store. No network, no validators, and
                // the same importer/staging/empty-feed guard as every guide.
                if (IptvLocalImportRules.isGuideKey(normalizedUrl)) {
                    val bytes = LocalIptvStore.read(appContext, null, normalizedUrl)
                        ?: error("Local guide file missing")
                    val nowMs = System.currentTimeMillis()
                    val windowStartMs = nowMs - EpgWindow.PAST_MS
                    val windowEndMs = nowMs + EpgWindow.FUTURE_MS
                    val stats = java.io.ByteArrayInputStream(bytes).use { stream ->
                        importer.import(normalizedUrl, stream, windowStartMs, windowEndMs)
                    }
                    importedFresh = !stats.keptLiveByGuard
                    GuideImportLastRunStore.put(
                        appContext,
                        normalizedUrl,
                        GuideImportLastRun(
                            bytesRead = bytes.size.toLong(),
                            parsedPrograms = stats.parsedPrograms,
                            keptPrograms = stats.keptPrograms,
                            truncatedFields = stats.truncatedFields,
                            outcome = if (stats.keptLiveByGuard) {
                                "$disposition:refused"
                            } else {
                                "$disposition:promoted"
                            }
                        )
                    )
                    return@runCatching streamedOutcome(stats)
                }

                // The validators stored by the last successful import of this
                // URL, if any. They make the fetch conditional: a guide that has
                // not changed (guides routinely run to a few hundred megabytes
                // decompressed) must not be re-downloaded and re-parsed every
                // refresh. A FORCED import sends none: see [forceFresh].
                val validators =
                    if (forceFresh) null else GuideCacheHeaders.get(appContext, normalizedUrl)
                // One window for the whole attempt, computed before the fetch:
                // a resumed attempt reuses the STOPPED attempt's window instead,
                // because its staged rows were filtered by it and the skip only
                // lands on the right rows if the filter did not move.
                val passNowMs = System.currentTimeMillis()
                val passWindowStartMs = passNowMs - EpgWindow.PAST_MS
                val passWindowEndMs = passNowMs + EpgWindow.FUTURE_MS
                val fetch = IptvHttpClient.streamXmltvWithRetry(
                    client,
                    normalizedUrl,
                    validators
                ) { stream, responseValidators ->
                    importStreamedGuide(
                        importer = importer,
                        stream = stream,
                        url = normalizedUrl,
                        windowStartMs = passWindowStartMs,
                        windowEndMs = passWindowEndMs,
                        responseValidators = responseValidators,
                        matchKeysFingerprint = matchKeysFingerprint,
                        startedAtMs = passNowMs
                    )
                }

                when (fetch) {
                    is IptvHttpClient.XmltvFetch.Streamed -> {
                        // Stored even when the import was REFUSED (an empty
                        // feed): the response was current, it is the content
                        // that was empty, so the next refresh must not
                        // re-download a dead file every tick. When the feed
                        // regenerates its validators change and the next fetch
                        // is unconditional by itself.
                        GuideCacheHeaders.put(
                            appContext,
                            normalizedUrl,
                            fetch.etag,
                            fetch.lastModified
                        )
                        GuideImportLastRunStore.put(
                            appContext,
                            normalizedUrl,
                            GuideImportLastRun(
                                bytesRead = fetch.value.bytesRead,
                                parsedPrograms = fetch.value.parsedPrograms,
                                keptPrograms = fetch.value.keptPrograms,
                                truncatedFields = fetch.value.truncatedFields,
                                outcome = if (fetch.value.keptLiveByGuard) {
                                    "$disposition:refused"
                                } else {
                                    "$disposition:promoted"
                                }
                            )
                        )
                        val streamed = streamedOutcome(fetch.value)
                        // The attempt ran to the end of the document: it either
                        // promoted (staged rows re-keyed) or refused (staged
                        // rows cleared), so there is nothing left to resume.
                        GuideImportCheckpointStore.clear(appContext, normalizedUrl)
                        // A refusal promoted nothing: the rows every live
                        // instance is holding are still current.
                        importedFresh = !fetch.value.keptLiveByGuard
                        streamed
                    }

                    IptvHttpClient.XmltvFetch.NotModified -> {
                        // Whether this 304 can be HONORED is not "does the
                        // database have the source's channels" - that was the
                        // bug: programs age out of the stored window while the
                        // provider's file sits unchanged, so the channels
                        // survived, the schedule did not, and every refresh
                        // (manual presses included) was honored into a two
                        // second no-op with the guide empty and no visible
                        // cause. The window read here is the one the screens
                        // query with.
                        val nowMs = System.currentTimeMillis()
                        val channels = dao.countChannelsForSource(normalizedUrl)
                        val programsInWindow = dao.countProgramsForSourceInWindow(
                            normalizedUrl,
                            nowMs - EpgWindow.READ_PAST_MS,
                            nowMs + EpgWindow.READ_FUTURE_MS
                        )
                        if (honorNotModified(channels, programsInWindow)) {
                            // The guide is current: count it as used, or the idle
                            // sweep deletes it for not having been WRITTEN in a
                            // fortnight (a 304 writes nothing).
                            GuideStorage.touchActive(appContext)
                            // The stored guide satisfies the unchanged file: no
                            // stopped attempt is waiting to be resumed.
                            GuideImportCheckpointStore.clear(appContext, normalizedUrl)
                            Log.d(
                                TAG,
                                "GUIDE NOT MODIFIED source=${Redaction.url(normalizedUrl)} " +
                                    "channels=$channels programsInWindow=$programsInWindow"
                            )
                            recordOutcomeOnly("unchanged")
                            GuideImportOutcome.Unchanged(channels, programsInWindow)
                        } else {
                            // A 304 the database cannot satisfy: no channels at
                            // all (a recreated profile DB, a prune) or channels
                            // with nothing in the window the guide reads. Drop
                            // the stale validators and fetch the whole file
                            // once.
                            Log.w(
                                TAG,
                                "GUIDE NOT MODIFIED but unusable " +
                                    "(channels=$channels programsInWindow=$programsInWindow) " +
                                    "source=${Redaction.url(normalizedUrl)}; refetching in full"
                            )
                            GuideCacheHeaders.clear(appContext, normalizedUrl)
                            val fresh = IptvHttpClient.streamXmltvWithRetry(
                                client,
                                normalizedUrl
                            ) { stream, responseValidators ->
                                importStreamedGuide(
                                    importer = importer,
                                    stream = stream,
                                    url = normalizedUrl,
                                    windowStartMs = passWindowStartMs,
                                    windowEndMs = passWindowEndMs,
                                    responseValidators = responseValidators,
                                    matchKeysFingerprint = matchKeysFingerprint,
                                    startedAtMs = passNowMs
                                )
                            }
                            if (fresh is IptvHttpClient.XmltvFetch.Streamed) {
                                GuideCacheHeaders.put(
                                    appContext,
                                    normalizedUrl,
                                    fresh.etag,
                                    fresh.lastModified
                                )
                                GuideImportCheckpointStore.clear(appContext, normalizedUrl)
                                GuideImportLastRunStore.put(
                                    appContext,
                                    normalizedUrl,
                                    GuideImportLastRun(
                                        bytesRead = fresh.value.bytesRead,
                                        parsedPrograms = fresh.value.parsedPrograms,
                                        keptPrograms = fresh.value.keptPrograms,
                                        truncatedFields = fresh.value.truncatedFields,
                                        outcome = if (fresh.value.keptLiveByGuard) {
                                            "$disposition:refused"
                                        } else {
                                            "$disposition:promoted"
                                        }
                                    )
                                )
                                val refetched = streamedOutcome(fresh.value)
                                importedFresh = !fresh.value.keptLiveByGuard
                                refetched
                            } else {
                                // A server that answers 304 to an UNCONDITIONAL
                                // request leaves us exactly where we started.
                                // Said out loud rather than thrown: nothing
                                // failed, and the counts are what was just read.
                                recordOutcomeOnly("unchanged")
                                GuideImportOutcome.Unchanged(channels, programsInWindow)
                            }
                        }
                    }
                }
            }

            val failed = result.exceptionOrNull()
            if (
                failed != null &&
                failed !is kotlinx.coroutines.CancellationException &&
                (failed is GuideStorageException || IptvHttpClient.isPermanentGuideFailure(failed))
            ) {
                // A deterministic failure (low storage, malformed XML, an HTTP
                // 4xx) will reproduce on the same bytes: its staged rows and
                // checkpoint must not outlive the one honest failure.
                GuideImportCheckpointStore.clear(appContext, normalizedUrl)
            }
            if (failed != null && failed !is kotlinx.coroutines.CancellationException) {
                val storageFailure = generateSequence(failed as Throwable?) { it.cause }
                    .filterIsInstance<GuideStorageException>()
                    .firstOrNull()
                GuideImportLastRunStore.put(
                    appContext,
                    normalizedUrl,
                    GuideImportLastRun(
                        outcome = when {
                            // Batch B2: a capped Xumo walk is partial, never a
                            // complete import and never stamped fresh.
                            failed is XumoPartialWalkException -> "$disposition:partial"
                            storageFailure != null ->
                                "$disposition:failed-storage:${storageFailure.reasonToken}"
                            else -> "$disposition:failed-${failed.javaClass.simpleName}"
                        },
                        dbBytes = storageFailure?.dbBytes,
                        freeBytes = storageFailure?.freeBytes
                    )
                )
            }
            waiter.complete(result)
            val outcome = result.getOrThrow()
            if (importedFresh) {
                // Bumped BEFORE the local invalidation: this is what tells every
                // other live instance (the guide screen's ViewModel) that the
                // snapshot and rows it is holding predate this import.
                GuideRevision.bump(normalizedUrl)
                // F3: a "no match" verdict is keyed to the durable stamp. Keep
                // the stamp stable across routine refreshes whose channel set
                // stays the same, so negatives survive the 6h import; rotate it
                // only when the channel set changes materially.
                val newChannelIds = dao.getChannelIdsForSource(normalizedUrl).toSet()
                if (
                    !hadDurableStamp ||
                    GuideMatchRetentionRules.isMaterialChannelSetChange(
                        previousChannelIds,
                        newChannelIds
                    )
                )                 {
                    GuideImportStamp.record(appContext, normalizedUrl)
                }
                invalidateGuideSnapshot(normalizedUrl)
                // Batch D: wake the guide screen's open grid so it re-reads
                // rows in place behind first paint, without blanking them.
                notifyGuidePromoted()
                scheduleCachedPrimaryMatchWarmup()
            }
            outcome
        } finally {
            importRequestMutex.withLock {
                activeGuideImports.remove(requestKey, waiter)
                if (activeGuideImports[requestKey] == null) activeImportJobs.remove(requestKey)
            }

            Log.d(TAG, "GUIDE IMPORT END source=${Redaction.url(normalizedUrl)}")
        }
    }

    /**
     * Deletes every stored row belonging to one guide source.
     *
     * Written for the Xumo adapter, whose source key is not a line the viewer
     * could delete: removing Free TV has to take its programs out explicitly,
     * because there is no text removal that does it implicitly. It is
     * deliberately source-agnostic - the staging key is swept as well, so an
     * import that died mid-swap cannot leave rows behind that the next import
     * of that source would resurrect.
     */
    suspend fun forgetGuideSource(sourceKey: String) = withContext(Dispatchers.IO) {
        val key = sourceKey.trim()
        if (key.isEmpty()) return@withContext
        // Batch B4: only clear shared guide rows when no other profile still
        // references this source. This profile's own validators/stamps/history
        // are per-profile and always go.
        val shared = GuideFiles.guideUrlReferencedByOtherProfile(
            appContext,
            com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(appContext),
            key
        )
        if (!shared) {
            dao.clearGuideBySource(key)
            dao.clearGuideBySource("$key@importing")
            dao.deleteSource(key)
            dao.deleteSource("$key@importing")
            invalidateGuideSnapshot(key)
        }
        val prefs = iptvPrefsStore()
        GuideCacheHeaders.clear(appContext, key)
        GuideImportCheckpointStore.clear(appContext, key)
        GuideImportLastRunStore.clear(appContext, key)
        GuideImportStamp.clear(appContext, key)
        GuideSourceStamps.remove(prefs, key)
        Log.i(
            TAG,
            "GUIDE SOURCE FORGOTTEN sharedKept=$shared source=${Redaction.url(key)}"
        )
    }

    /**
     * Batch B3: collects storage whose source URL no longer exists in ANY
     * profile's config (B4: shared files keep rows another profile still uses).
     *
     * Covers cached playlist rows, guide match rows (including no-match keys),
     * EPG source rows, and the guide prefs keys that embed an old URL. Returns
     * the number of orphaned URLs/keys swept. Never touches live sources.
     */
    suspend fun collectOrphans(): Int = withContext(Dispatchers.IO) {
        val referencedPlaylists = GuideFiles.allReferencedPlaylistUrls(appContext)
        val referencedGuides = GuideFiles.allReferencedGuideUrls(appContext)
        var swept = 0

        val cachedPlaylistUrls = dao.getCachedPlaylistUrls()
        val matchedPlaylistUrls = dao.getMatchPlaylistUrls()
        (cachedPlaylistUrls + matchedPlaylistUrls).distinct().forEach { url ->
            if (GuideOrphanCleanup.isReferenced(url, referencedPlaylists)) return@forEach
            if (url in cachedPlaylistUrls) {
                dao.replaceCachedPlaylistChannels(url, emptyList())
            } else {
                dao.deletePlaylistEpgMatchesByPlaylist(url)
            }
            PlaylistContentFingerprint.clear(appContext, url)
            swept++
        }

        val guideSources = dao.getSourceUrls()
        guideSources.distinct().forEach { url ->
            val base = url.removeSuffix("@importing")
            if (GuideOrphanCleanup.isReferenced(base, referencedGuides)) return@forEach
            clearGuideSourceStorageOnly(url)
            if (url != base) clearGuideSourceStorageOnly(base)
            swept++
        }

        val prefs = iptvPrefsStore()
        swept += GuideOrphanCleanup.clearOrphanPrefs(prefs, referencedGuides)
        swept += GuideOrphanCleanup.clearOrphanStamps(prefs, referencedGuides)
        if (swept > 0) Log.i(TAG, "ORPHAN STORAGE SWEPT count=$swept")
        swept
    }

    /** Removes one guide source's rows and DB identity without prefs work. */
    private suspend fun clearGuideSourceStorageOnly(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        dao.clearGuideBySource(trimmed)
        dao.clearGuideBySource("$trimmed@importing")
        dao.deleteSource(trimmed)
        dao.deleteSource("$trimmed@importing")
        invalidateGuideSnapshot(trimmed)
    }

    private fun iptvPrefsStore() = Prefs.file(
        appContext,
        com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(appContext, GuideFiles.PREFS)
    )

    /**
     * What a STREAMED fetch means for the viewer, and for every live instance.
     *
     * A body that kept no programs over a guide that had some is the empty-feed
     * guard's refusal ([XmltvImporter]): the live rows did not change, so this
     * answers [GuideImportOutcome.EmptyFeedKeptLive], and the caller leaves
     * `importedFresh` false for it - there is nothing new for the guide screen
     * to read, exactly as with a satisfied `304`. The guide was still USED, and a
     * refused import writes nothing, so the idle sweep's marker is bumped the
     * same way the `304` branch does it.
     *
     * Anything else was promoted and reports the count it stored.
     */
    private fun streamedOutcome(stats: GuideImportStats): GuideImportOutcome {
        if (stats.keptLiveByGuard) {
            GuideStorage.touchActive(appContext)
            // I2/I6: reuse the existing kept-live status copy so a refused
            // shrink is never reported as a complete import.
            return GuideImportOutcome.EmptyFeedKeptLive
        }
        return GuideImportOutcome.Imported(stats.keptPrograms, resumed = stats.resumed)
    }

    /**
     * Imports the body [stream] carries, resuming a stopped attempt's staged
     * rows when the response proves they came from this same feed.
     *
     * The window is the one the pass opened with, unless the attempt resumes:
     * then it is the stopped attempt's own window and age, because the staged
     * rows were filtered by that window and the skip counts rows of that
     * filter. A resumed attempt re-walks the document from byte 0 (XML cannot
     * be entered mid-stream) and drops the rows the staging table already
     * holds, so what it saves is the batch inserts and the write-gate holds.
     * The swap still re-keys everything that is staged, once.
     *
     * Nothing is cleared here: the caller clears the checkpoint once the
     * attempt has actually reached the end of the document, and a cancelled or
     * failed attempt leaves it exactly where its last flush put it.
     */
    private suspend fun importStreamedGuide(
        importer: XmltvImporter,
        stream: java.io.InputStream,
        url: String,
        windowStartMs: Long,
        windowEndMs: Long,
        responseValidators: GuideCacheValidators,
        matchKeysFingerprint: String,
        startedAtMs: Long
    ): GuideImportStats {
        val resume = resumeCheckpoint(
            checkpoint = GuideImportCheckpointStore.get(appContext, url),
            nowMs = System.currentTimeMillis(),
            etag = responseValidators.etag,
            lastModified = responseValidators.lastModified,
            matchKeysFingerprint = matchKeysFingerprint
        )
        val importWindowStart = resume?.windowStartMs ?: windowStartMs
        val importWindowEnd = resume?.windowEndMs ?: windowEndMs
        return importer.import(
            sourceUrl = url,
            input = stream,
            windowStartMs = importWindowStart,
            windowEndMs = importWindowEnd,
            resume = resume,
            checkpoint = GuideImportCheckpointStore.sink(
                context = appContext,
                url = url,
                windowStartMs = importWindowStart,
                windowEndMs = importWindowEnd,
                etag = responseValidators.etag,
                lastModified = responseValidators.lastModified,
                matchKeysFingerprint = matchKeysFingerprint,
                createdAtMs = resume?.createdAtMs ?: startedAtMs
            )
        )
    }

    /**
     * What each configured guide source actually HOLDS, for diagnostics.
     *
     * The field case this exists for took three rounds of guessing: the guide
     * read "No program data" everywhere, the file was 32 MB and recently
     * written, and nothing in the report could tell "channels, no programs"
     * from a healthy guide or from a source whose validators were suppressing
     * the import. Per source: the channels, the programs inside the window the
     * guide reads, and whether a conditional fetch would be sent at all.
     *
     * Read through [GuideFiles.guideUrls] so the rows are the sources this
     * profile is configured with, including one that has never landed (all
     * three figures then read "nothing").
     */
    suspend fun guideStateRows(): List<GuideSourceState> = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        configuredGuideUrls().map { url ->
            val normalizedUrl = url.trim()
            GuideSourceState(
                url = normalizedUrl,
                channels = dao.countChannelsForSource(normalizedUrl),
                programsInWindow = dao.countProgramsForSourceInWindow(
                    normalizedUrl,
                    nowMs - EpgWindow.READ_PAST_MS,
                    nowMs + EpgWindow.READ_FUTURE_MS
                ),
                channelsWithPrograms = dao.countChannelsWithProgramsInWindow(
                    normalizedUrl,
                    nowMs - EpgWindow.READ_PAST_MS,
                    nowMs + EpgWindow.READ_FUTURE_MS
                ),
                newestProgramEndMs = dao.maxProgramEndForSource(normalizedUrl),
                hasValidators = GuideCacheHeaders.get(appContext, normalizedUrl) != null,
                lastImport = GuideImportLastRunStore.get(appContext, normalizedUrl)
            )
        }
    }

    /**
     * The newest program end across every configured guide source, or null when
     * no source holds a single program.
     *
     * The one fact that says a feed is FROZEN rather than merely unchanged. The
     * guide screens render it beside a finished import's outcome (see
     * [GuideImportProgress.withStaleness]); across sources, because the lineup
     * reads programs from all of them.
     */
    suspend fun newestGuideProgramEndMs(): Long? = guideStateRows()
        .mapNotNull { it.newestProgramEndMs }
        .maxOrNull()

    /**
     * Batch H6: per-playlist-source counts/status/age beside guide freshness.
     * Reads only cached counts and existing status stamps; no fetch, no URLs
     * or channel names in the output. Null when this profile has no playlist
     * configured, so a profile without Live TV keeps the report silent.
     */
    suspend fun playlistDiagnosticsLines(): List<String>? = withContext(Dispatchers.IO) {
        val prefs = iptvPrefs()
        val urls = playlistUrlsOf(
            playlistUrl = prefs.getString("playlist_url", ""),
            extraPlaylistUrls = prefs.getString("extra_playlist_urls", "")
        )
        if (urls.isEmpty()) return@withContext null
        val nowMs = System.currentTimeMillis()
        val guideStamps = GuideSourceStamps.read(prefs)
        val guideUpdatedAt = maxOf(
            prefs.getLong("epg_updated_at", 0L),
            guideStamps.values.maxOrNull() ?: 0L
        )
        val guideAttemptAt = prefs.getLong("epg_attempt_at", 0L)
        val fallbackLineupAt = prefs.getLong(PlaylistRefreshStore.KEY_PLAYLIST_UPDATED_AT, 0L)
        val sources = urls.map { url ->
            val status = PlaylistRefreshStore.status(appContext, url)
            PlaylistDiagSource(
                host = PlaylistDiagnostics.hostLabel(url),
                channels = runCatching { dao.countCachedPlaylistChannels(url) }.getOrDefault(0),
                outcome = status.outcome,
                lineupAtMs = status.atMs.takeIf { it > 0L } ?: fallbackLineupAt,
                hasValidators = PlaylistCacheHeaders.get(appContext, url) != null
            )
        }
        PlaylistDiagnostics.lines(sources, nowMs, guideUpdatedAt, guideAttemptAt)
    }

    /**
     * The hot guide reads' `EXPLAIN QUERY PLAN`, for diagnostics.
     *
     * Null when no source is configured (there is no guide to plan) or the
     * database cannot be opened: an absent line is a fact, while a fabricated
     * "indexed" verdict would hide a regression. Only plans - no row reads.
     */
    suspend fun guideQueryPlanLine(): String? = withContext(Dispatchers.IO) {
        if (configuredGuideUrls().isEmpty()) return@withContext null
        runCatching {
            val sqlite = db.openHelper.readableDatabase
            EpgQueryPlans.line(sqlite) + " | " + EpgDbStat.line(sqlite)
        }.getOrNull()
    }

    /** Approximate heap held by the guide channel snapshots, for diagnostics only. */
    private fun snapshotHeapEstimateKb(): Int {
        var channels = 0
        guideSnapshots.values.forEach { cached ->
            channels += cached.snapshot.guideChannels.size
        }
        // ~180 bytes per channel object/map entry is a rough field ratio.
        return channels * 180 / 1024
    }

    /**
     * Which guide source resolved each playlist channel, for diagnostics.
     *
     * This profile's playlist channels - primary plus extras, read from the
     * CACHE, so the rows are the ones the guide lists (the Free TV US filter and
     * every other load-time filter were applied when the cache was written) -
     * attributed to the first source in [GuideFiles.guideUrls] order that
     * resolves them, by the same [matchEpgChannel] the lineup query uses. It
     * reads no program rows and never fetches: `guideStateRows` above says what
     * each source HOLDS, this says who it is holding it FOR, and between them a
     * pasted capture is the missing-channels list.
     *
     * Null when this profile has no cached playlist at all (never opened Live TV
     * / Guide here, or the cache was cleared) - there is then no lineup to
     * describe, and a guessed one would be worse than none.
     *
     * Hidden channels are left out, because the guide leaves them out: hiding is
     * a viewer decision, not a matching failure, and a hidden channel in the
     * unmatched list would read as one.
     */
    suspend fun guideMatchReport(): GuideMatchReport? = withContext(Dispatchers.IO) {
        val prefs = iptvPrefs()
        val playlistUrls = playlistUrlsOf(
            playlistUrl = prefs.getString("playlist_url", ""),
            extraPlaylistUrls = prefs.getString("extra_playlist_urls", "")
        )
        if (playlistUrls.isEmpty()) return@withContext null

        val playlistName = prefs.getString("playlist_name", "").orEmpty()
        val channels = ArrayList<IptvChannel>()
        playlistUrls.forEach { url ->
            val cached = runCatchingCancellable { loadCachedPlaylist(url, playlistName) }
                .getOrNull()
                ?: return@forEach
            channels.addAll(cached.channels)
        }
        if (channels.isEmpty()) return@withContext null

        // The same two screen-level filters the guide applies to what it lists
        // (see IptvViewModel.visibleChannels); names/group titles only, no frame
        // of program data involved. `hidden_channel_ids` is the key
        // IptvViewModel.KEY_HIDDEN_CHANNEL_IDS and SyncPrefsPayload address - the
        // same store, in the data layer where the guide file is also named.
        val hidden = prefs.getStringSet("hidden_channel_ids", emptySet()).orEmpty()
        val visible = KidsLiveTvFilter.visible(
            if (hidden.isEmpty()) channels else channels.filterNot { it.id in hidden }
        )

        val sources = configuredGuideUrls().map { url ->
            val snapshot = getOrCreateGuideSnapshot(url)
            // A source that has never landed matches nothing, and still gets a
            // row in the by-source line with 0 - which is the difference between
            // a dead source and a missing line.
            GuideMatchSource(
                url = snapshot.sourceUrl.ifBlank { url },
                byId = snapshot.guideById,
                byName = snapshot.guideByDisplayName,
                // So the report can say which guide names carry a `by <network>`
                // suffix - report only, nothing matches on it (see
                // GuideNetworkSuffixRow).
                identityOf = { channel ->
                    GuideChannelIdentity(channel.id, channel.displayNames())
                }
            )
        }

        Log.i(TAG, "GUIDE MATCH REPORT channels=${visible.size} sources=${sources.size}")
        attributeGuideMatches(visible, sources)
    }

    /**
     * This profile's `iptv_prefs` store - the one IptvViewModel's own reads and
     * writes address, resolved through the same profile-scoped name so a
     * non-active profile can never answer for the active one's playlists.
     */
    private fun iptvPrefs() = Prefs.file(appContext, com.kennyb1201.kbstream.data.sync.ProfileStorage.prefsName(appContext, "iptv_prefs"))

    /**
     * Resolves each [GuideMatchQuery] against the guide imported for its
     * [GuideMatchQuery.epgUrl], returning `key -> guide channel id` for the ones
     * that match.
     *
     * The id returned is the guide channel's RAW id (as `<channel id=...>` spells
     * it); callers put it through [epgProgramChannelKey] before querying programs,
     * exactly as the importer did. Queries with no match — including a source
     * whose guide has never been imported — are simply absent from the result.
     *
     * A source is only read once however many queries name it, through the same
     * revision-cached snapshot the guide screen's matching uses.
     */
    suspend fun resolveGuideChannelIds(
        queries: List<GuideMatchQuery>
    ): Map<String, String> = withContext(Dispatchers.IO) {
        if (queries.isEmpty()) return@withContext emptyMap()
        // I5: catch-up and player overlay matching read the persisted alias
        // index, never a full 18k-channel snapshot built on demand.
        runCatchingCancellable { backfillGuideChannelAliasesIfNeeded() }
        val out = HashMap<String, String>(queries.size)
        queries.groupBy { it.epgUrl.trim() }.forEach { (epgUrl, group) ->
            if (epgUrl.isBlank()) return@forEach
            val probeKeys = HashSet<String>(group.size * 12)
            group.forEach { query ->
                query.idCandidates.forEach { candidate ->
                    candidate?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { probeKeys.add(epgLookupKey(it)) }
                }
                query.nameCandidates.forEach { candidate ->
                    candidate?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
                        probeKeys.add(epgLookupKey(name))
                        simplifyEpgChannelName(name)?.let(probeKeys::add)
                        probeKeys.addAll(numberedVariantKeys(name))
                        probeKeys.addAll(platformAffixKeys(name))
                    }
                }
                query.callsignCandidates.forEach { candidate ->
                    candidate?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { probeKeys.add(epgLookupKey(it)) }
                }
            }
            if (probeKeys.isEmpty()) return@forEach
            val rows = ArrayList<GuideAliasMatchRow>()
            probeKeys.filter { it.isNotBlank() }.chunked(ALIAS_QUERY_BATCH_SIZE).forEach { batch ->
                rows.addAll(dao.getGuideAliasMatches(epgUrl, batch))
            }
            if (rows.isEmpty()) return@forEach
            val maps = buildAliasMaps(rows)
            group.forEach { query ->
                matchEpgChannel(
                    idCandidates = query.idCandidates,
                    nameCandidates = query.nameCandidates,
                    byId = maps.first,
                    byName = maps.second,
                    callsignCandidates = query.callsignCandidates
                )?.first?.id?.let { matched -> out[query.key] = matched }
            }
        }
        out
    }

    /**
     * Batch B1 (spec 2026-12-31): [resolveGuideChannelIds], also reading and
     * writing the persisted [PlaylistEpgMatchEntity] verdicts.
     *
     * The sports hub's cold guide-index build asks about every visible channel
     * at once. A channel the guide already answered - matched OR known
     * unmatched for this lineup and guide stamp - is not probed again, and a
     * new verdict is filed so the next cold build starts warm too.
     */
    suspend fun resolveGuideChannelIdsCached(
        queries: List<GuideMatchQuery>,
        playlistUrl: String,
        playlistChannelIds: List<String>,
    ): Map<String, String> = withContext(Dispatchers.IO) {
        if (queries.isEmpty()) return@withContext emptyMap()
        val normalizedPlaylist = playlistUrl.trim()
        if (normalizedPlaylist.isEmpty() || playlistChannelIds.isEmpty()) {
            return@withContext resolveGuideChannelIds(queries)
        }
        val epgUrls = queries.map { it.epgUrl.trim() }.filter { it.isNotEmpty() }.distinct()
        if (epgUrls.isEmpty()) return@withContext emptyMap()
        runCatchingCancellable { backfillGuideChannelAliasesIfNeeded() }
        val cachedMatches = loadCachedMatchesAcrossSources(
            playlistUrl = normalizedPlaylist,
            epgUrls = epgUrls,
            playlistChannelIds = playlistChannelIds
        )
        val negativeKey = GuideMatchKey.negative(
            playlistUrl = normalizedPlaylist,
            playlistFingerprint = GuideMatchKey.playlistFingerprint(playlistChannelIds),
            guideUrls = epgUrls,
            guideStamp = { url -> GuideImportStamp.of(appContext, url) }
        )
        val cachedNegative = loadCachedMatches(
            playlistUrl = normalizedPlaylist,
            epgUrl = negativeKey,
            playlistChannelIds = playlistChannelIds.filterNot { it in cachedMatches }
        )
        val out = HashMap<String, String>(queries.size)
        val toProbe = ArrayList<GuideMatchQuery>()
        queries.forEach { query ->
            val cached = cachedMatches[query.key]
            val guideId = cached?.epgChannelId?.takeIf { it.isNotBlank() }
            when {
                guideId != null -> out[query.key] = guideId
                cachedNegative.containsKey(query.key) -> Unit
                else -> toProbe += query
            }
        }
        if (toProbe.isEmpty()) return@withContext out
        val updatedAt = System.currentTimeMillis()
        val records = ArrayList<PlaylistEpgMatchEntity>()
        toProbe.groupBy { it.epgUrl.trim() }.forEach { (epgUrl, group) ->
            if (epgUrl.isBlank()) return@forEach
            val probeKeys = HashSet<String>(group.size * 12)
            group.forEach { query ->
                query.idCandidates.forEach { candidate ->
                    candidate?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { probeKeys.add(epgLookupKey(it)) }
                }
                query.nameCandidates.forEach { candidate ->
                    candidate?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
                        probeKeys.add(epgLookupKey(name))
                        simplifyEpgChannelName(name)?.let(probeKeys::add)
                        probeKeys.addAll(numberedVariantKeys(name))
                        probeKeys.addAll(platformAffixKeys(name))
                    }
                }
                query.callsignCandidates.forEach { candidate ->
                    candidate?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { probeKeys.add(epgLookupKey(it)) }
                }
            }
            if (probeKeys.isEmpty()) return@forEach
            val rows = ArrayList<GuideAliasMatchRow>()
            probeKeys.filter { it.isNotBlank() }.chunked(ALIAS_QUERY_BATCH_SIZE).forEach { batch ->
                rows.addAll(dao.getGuideAliasMatches(epgUrl, batch))
            }
            val maps = if (rows.isEmpty()) null else buildAliasMaps(rows)
            group.forEach { query ->
                val matched = maps?.let {
                    matchEpgChannel(
                        idCandidates = query.idCandidates,
                        nameCandidates = query.nameCandidates,
                        byId = it.first,
                        byName = it.second,
                        callsignCandidates = query.callsignCandidates
                    )?.first?.id
                }
                if (matched != null) {
                    out[query.key] = matched
                    records += PlaylistEpgMatchEntity(
                        playlistUrl = normalizedPlaylist,
                        playlistChannelId = query.key,
                        epgUrl = epgUrl,
                        epgChannelId = matched,
                        matchType = EpgMatchType.NAME_MATCH.name,
                        updatedAtUtcMillis = updatedAt
                    )
                } else {
                    records += PlaylistEpgMatchEntity(
                        playlistUrl = normalizedPlaylist,
                        playlistChannelId = query.key,
                        epgUrl = negativeKey,
                        epgChannelId = null,
                        matchType = EpgMatchType.NO_MATCH.name,
                        updatedAtUtcMillis = updatedAt
                    )
                }
            }
        }
        if (records.isNotEmpty()) {
            runCatchingCancellable {
                writeMatchRecords(
                    playlistUrl = normalizedPlaylist,
                    recordsToSave = records,
                    negativeKey = negativeKey,
                    traceChunk = "",
                    entryRequestId = null
                )
            }
        }
        out
    }

    fun observeLineupWithGuides(
        playlist: IptvPlaylist,
        epgUrls: List<String>,
        windowStart: Long,
        windowEnd: Long,
        limit: Int = Int.MAX_VALUE
    ): Flow<List<IptvChannelWithEpg>> = flow {
        val normalizedGuideUrls = epgUrls.map(String::trim).filter(String::isNotEmpty)
        val normalizedPlaylistUrl = playlist.sourceUrl.orEmpty().trim()

        if (
            normalizedGuideUrls.isEmpty() ||
            normalizedPlaylistUrl.isBlank() ||
            playlist.channels.isEmpty()
        ) {
            emit(playlist.channels.map(::unmatchedItem))
            return@flow
        }

        // Identical playlist, guides, channel window and minute: the rows
        // cannot have changed (a successful import clears this cache), so hand
        // back the previous answer instead of re-querying for it.
        val cacheKey = GuideQueryKey(
            playlistUrl = normalizedPlaylistUrl,
            guideUrls = normalizedGuideUrls,
            channelIds = playlist.channels.map { it.id },
            // The matcher reads these fields, and the key did not: a playlist
            // refresh that changed only a channel's tvgName/displayName (id
            // stable) was served the previous match - programs and all - for up
            // to the 60 s TTL. Bounded and self-healing, but wrong for that
            // minute on every rename, so the identity is part of the key.
            channelIdentities = playlist.channels.joinToString("\u0001") { channel ->
                channel.id + "\u0002" + channel.tvgId.orEmpty() +
                    "\u0002" + channel.tvgName.orEmpty() +
                    "\u0002" + channel.name +
                    "\u0002" + channel.displayName +
                    "\u0002" + channel.providerChannelId.orEmpty()
            },
            windowStartBucket = guideWindowBucket(windowStart),
            windowEndBucket = guideWindowBucket(windowEnd),
            limit = limit
        )
        guideQueryCache[cacheKey]?.let { cached ->
            if (
                cached.revision == GuideRevision.total() &&
                System.currentTimeMillis() - cached.atUtcMillis < GUIDE_QUERY_CACHE_TTL_MS
            ) {
                Log.w(
                    TAG,
                    "LINEUP QUERY memo hit channels=${playlist.channels.size} " +
                        "rows=${cached.items.size}"
                )
                emit(cached.items)
                return@flow
            }
            guideQueryCache.remove(cacheKey)
        }

        // I5: the list and catch-up read only the persisted alias index and
        // match table. They never build every source's channel snapshot.
        val channelIds = playlist.channels.map { it.id }

        // First source with a cached match for a channel wins; ties keep
        // the earlier (primary) source's match.
        val cachedMatches = HashMap<String, PlaylistEpgMatchEntity>(channelIds.size)
        for (guideUrl in normalizedGuideUrls) {
            val perSource = loadCachedMatches(
                playlistUrl = normalizedPlaylistUrl,
                epgUrl = guideUrl,
                playlistChannelIds = channelIds.filterNot { it in cachedMatches }
            )
            perSource.forEach { (channelId, match) ->
                cachedMatches.putIfAbsent(channelId, match)
            }
        }
        // A no-match is cached under its own guide-set key, never under a
        // source URL: the positive loader must keep treating "no source matched"
        // as different from "this source matched". Without it every lineup
        // query re-ran the name/callsign matcher for every unmatched channel.
        // F3 (spec 2026-12-10): the same durable key the grid window builds, so
        // the lineup and the grid agree about which verdicts are current.
        val negativeKey = GuideMatchKey.negative(
            playlistUrl = normalizedPlaylistUrl,
            playlistFingerprint = GuideMatchKey.playlistFingerprint(channelIds),
            guideUrls = normalizedGuideUrls,
            guideStamp = { url -> GuideImportStamp.of(appContext, url) }
        )
        val cachedNegative = loadCachedMatches(
            playlistUrl = normalizedPlaylistUrl,
            epgUrl = negativeKey,
            playlistChannelIds = channelIds.filterNot { it in cachedMatches }
        )

        val resolvedMatches = resolveMatchesViaAliasIndex(
            playlistUrl = normalizedPlaylistUrl,
            epgUrls = normalizedGuideUrls,
            playlistChannels = playlist.channels,
            cachedMatches = cachedMatches,
            cachedNegative = cachedNegative,
            negativeKey = negativeKey,
            traceChunk = "lineup",
            entryRequestId = null
        )

        // The program rows were stored under the importer's key
        // ([epgProgramChannelKey], lowercased), not under the guide channel's
        // raw id. The DAO matches `channelId IN (...)` case-sensitively, so
        // asking with the raw id returned nothing for every channel whose
        // guide id carries an uppercase letter -- programs imported and in
        // the database, but a permanent "No program data" on screen.
        val matchedGuideIds = resolvedMatches.values
            .mapNotNull { it.epgChannel?.id }
            .map(::epgProgramChannelKey)
            .distinct()

        Log.w(
            TAG,
            "LINEUP QUERY playlist=${playlist.channels.size} matched=${matchedGuideIds.size} sources=${normalizedGuideUrls.size}"
        )

        // Programs may live under any source (a channel matched from the
        // second guide has its rows keyed by that guide's URL), so query
        // every configured source and merge — dedupe keeps a program imported
        // by two overlapping sources from rendering twice.
        val rows = ArrayList<EpgProgramRow>()
        var remainingLimit = limit
        for (sourceUrl in normalizedGuideUrls) {
            if (remainingLimit <= 0) break
            val sourceRows = loadProgramsChunked(
                sourceUrl = sourceUrl,
                channelIds = matchedGuideIds,
                windowStart = windowStart,
                windowEnd = windowEnd,
                totalLimit = remainingLimit
            )
            rows.addAll(sourceRows)
            remainingLimit -= sourceRows.size
        }

        val dedupedRows = rows
            .groupBy { ProgramKey(it.channelId, it.startUtcMillis, it.endUtcMillis, it.title) }
            .map { it.value.first() }

        Log.w(
            TAG,
            "LINEUP QUERY rows=${dedupedRows.size} sources=${normalizedGuideUrls.size}"
        )

        val items = mapChannels(
            channels = playlist.channels,
            resolvedMatches = resolvedMatches,
            rows = dedupedRows,
            nowUtcMillis = System.currentTimeMillis()
        )
        guideQueryCache[cacheKey] = CachedGuideQuery(
            revision = GuideRevision.total(),
            items = items,
            atUtcMillis = System.currentTimeMillis()
        )
        emit(items)
    }.flowOn(Dispatchers.Default)

    /**
     * The programs each of [playlist]'s channels holds in
     * [windowStart]..[windowEnd] - the timeline grid's one read.
     *
     * This is deliberately NOT [observeLineupWithGuides]: that answers "what is
     * on now and next" for a row, while the grid draws every program overlapping
     * the window at its real width, so it needs the whole window per channel.
     * The matching, the source snapshots and the per-batch reads are the same
     * ones the list already runs - only the DAO query and the shape of the answer
     * differ.
     *
     * Keyed by PLAYLIST channel id (the grid's rows and the zap lineup are), with
     * an empty list for a channel that matched the guide but has no program in
     * this window. A channel that matched nothing at all is absent: the grid
     * renders that difference (D3) and must not confuse "still loading" with
     * "nothing there".
     *
     * [perChannelLimit] bounds each channel's row so a music channel with
     * 15-minute slots cannot truncate the rest of the window; the batching stays
     * [PROGRAM_QUERY_BATCH_SIZE] channel ids per query, which is what keeps a
     * grid open from becoming a bigger read than the list's.
     */
    suspend fun loadGuideGridWindow(
        playlist: IptvPlaylist,
        epgUrls: List<String>,
        windowStart: Long,
        windowEnd: Long,
        perChannelLimit: Int,
        /**
         * Answer from the match table only (spec 2026-12-10, F2).
         *
         * The entry's head read used to be a full window read: if even one of
         * its eight channels had no cached verdict, it built the 15,863-channel
         * source snapshot and ran the fuzzy resolve - `snapshot=2149ms` and
         * `resolve=11815ms` on Kenny's 30 s entry - to answer a question the
         * match table already answered for the others. In this mode no snapshot
         * is built, no `guideByDisplayName` index is touched and no verdict is
         * written: only channels the table already matched are answered, and
         * the caller fills the rest from a full read behind first paint.
         */
        cachedOnly: Boolean = false,
        /**
         * Which read this is, for [GuideEntryTrace] (spec F7): `head`, `fill`,
         * `tail`, `scroll`. Only `head` writes the entry line's stages, so a
         * concurrent tail or scroll read can no longer contribute a stage to
         * the entry it did not own.
         */
        chunk: String = "head",
        /**
         * F4 (spec 2026-12-17): the entry request identity for the head read
         * and the fill serving its head channels. Reads with this identity may
         * write the entry line; scroll and tail reads pass null.
         */
        entryRequestId: String? = null,
        /**
         * The identity the durable no-match key names (spec F3).
         *
         * Defaults to THIS playlist's channels, which is right for the lineup
         * read. The grid calls it per chunk - a playlist holding only the eight
         * head channels - and passes the FULL lineup's fingerprint instead, or
         * the head's verdicts would be filed under a key the lineup read (and
         * its prune) never sees, and every cold start would re-resolve them.
         */
        playlistIdentity: String =
            GuideMatchKey.playlistFingerprint(playlist.channels.map { channel -> channel.id })
    ): Map<String, List<EpgProgramRow>> = withContext(Dispatchers.IO) {
        val guideUrls = epgUrls.map(String::trim).filter(String::isNotEmpty)
        val playlistUrl = playlist.sourceUrl.orEmpty().trim()
        if (
            guideUrls.isEmpty() ||
            playlistUrl.isBlank() ||
            playlist.channels.isEmpty() ||
            perChannelLimit <= 0 ||
            windowEnd <= windowStart
        ) {
            return@withContext emptyMap()
        }

        // The entry's four stages, timed for [GuideEntryTrace] (2026-12-07).
        // `guide.entry` on the 0.9.692 paste was 20 s on a read whose query is
        // bound to 80 channels and whose plan is an index seek, so the paste
        // could not say which stage owned it - and the four want opposite fixes
        // (the snapshot is a 15,893-channel load, the match pass is the one that
        // could move to import time, the query is the one the plan already
        // clears). A scroll's window read records nothing: the trace is closed
        // once the entry has been reported.
        // Which half of the warm story this entry is in (spec 2026-12-09, F1).
        // The 0.9.737 paste reported `warm=399ms` - a warm that DID leave a
        // snapshot behind - beside a `guide.entry=30359ms`, and the paste could
        // not say whether the entry then found that snapshot or rebuilt it
        // anyway (memory pressure drops it, an import invalidates it). Naming the
        // stage `warm=hit` or `warm=miss` makes that readable: a miss seconds
        // after a warm that reported no `(lost)` is the bug to chase, and a hit
        // means the wait is somewhere else entirely.
        val snapshotsWarm = guideUrls.all { url ->
            val normalized = url.trim()
            guideSnapshots[normalized]?.revision == GuideRevision.of(normalized)
        }

        // A window a PREVIOUS entry of this process already read answers here
        // (spec 2026-12-09, F1). The ViewModel's own read keys live with the
        // screen, so a re-entry re-read the same window - `query=2447ms` on the
        // 11:34 paste. The revision string is what makes an import miss: it is
        // rebuilt from [GuideRevision] on every read.
        val windowKey = GuideGridWindowKey(
            playlistUrl = playlistUrl,
            guideUrls = guideUrls,
            channelIdentities = playlist.channels.joinToString("\u0001") { channel ->
                channel.id + "\u0002" + channel.tvgId.orEmpty() +
                    "\u0002" + channel.tvgName.orEmpty() +
                    "\u0002" + channel.name +
                    "\u0002" + channel.displayName +
                    "\u0002" + channel.providerChannelId.orEmpty()
            },
            windowStart = windowStart,
            windowEnd = windowEnd,
            perChannelLimit = perChannelLimit
        )
        val revisionNow = guideUrls.joinToString("\u0001") { url ->
            val normalized = url.trim()
            "$normalized=${GuideRevision.of(normalized)}"
        }
        guideGridWindowCache[windowKey]?.let { cached ->
            if (cached.revision == revisionNow) {
                GuideEntryTrace.markFlag("window=cached", chunk, entryRequestId)
                GuideEntryTrace.markStage("query", 0L, chunk, entryRequestId)
                return@withContext cached.answers
            }
            guideGridWindowCache.remove(windowKey)
        }
        // A CRITICAL trim cleared the LRU but kept its hottest window. If this
        // entry asks for that exact window/revision, restore it instead of a
        // cold requery.
        criticalGuideWindowSurvivor?.let { (key, cached) ->
            if (key == windowKey) {
                if (cached.revision == revisionNow) {
                    criticalGuideWindowSurvivor = null
                    guideGridWindowCache[windowKey] = cached
                    GuideEntryTrace.markFlag("window=critical-survivor", chunk, entryRequestId)
                    GuideEntryTrace.markStage("query", 0L, chunk, entryRequestId)
                    return@withContext cached.answers
                }
                criticalGuideWindowSurvivor = null
            }
        }

        var stageAtMs = SystemClock.elapsedRealtime()
        val channelIds = playlist.channels.map { it.id }
        // Batch C: per-source match-table loads run in parallel, merged in
        // configured-source order so the first matching source still wins.
        val cachedMatches = loadCachedMatchesAcrossSources(
            playlistUrl = playlistUrl,
            epgUrls = guideUrls,
            playlistChannelIds = channelIds
        )
        // F3: a durable key, so a "no match" verdict survives the process. The
        // playlist half names its own channel ids (a reload invalidates it), the
        // guide half each source's persisted import stamp (an unchanged 304
        // keeps it). See [GuideMatchKey].
        val negativeKey = GuideMatchKey.negative(
            playlistUrl = playlistUrl,
            playlistFingerprint = playlistIdentity,
            guideUrls = guideUrls,
            guideStamp = { url -> GuideImportStamp.of(appContext, url) }
        )
        val cachedNegative = loadCachedMatches(
            playlistUrl = playlistUrl,
            epgUrl = negativeKey,
            playlistChannelIds = channelIds.filterNot { it in cachedMatches }
        )

        val matchCacheMs = SystemClock.elapsedRealtime() - stageAtMs
        GuideEntryTrace.markStage("matchCache", matchCacheMs, chunk, entryRequestId)
        stageAtMs = SystemClock.elapsedRealtime()

        // The snapshot is an 18k-channel read, and it is needed only to RESOLVE
        // a channel the match table has not answered: a channel with a cached
        // verdict (matched or `NO_MATCH`) gets the same answer from the table
        // alone, and the grid only reads the matched guide channel's id. The
        // 11:34 paste paid `snapshot=2982ms` and then `resolve=13ms` - the table
        // had already answered everything, and the read was pure waste.
        // A row recorded against a source that is no longer configured is not an
        // answer any more: the old path found no snapshot for it and re-resolved
        // it, so it is treated as unresolved here too.
        val cachedGuideUrlKeys = guideUrls.map { it.trim().lowercase(Locale.US) }.toSet()
        val usableCached = cachedMatches.filterValues { match ->
            match.epgUrl.trim().lowercase(Locale.US) in cachedGuideUrlKeys
        }
        val unresolved = playlist.channels.filterNot { channel ->
            usableCached.containsKey(channel.id) || cachedNegative.containsKey(channel.id)
        }
        // F2: the head path never builds a snapshot. Nothing it does may sit
        // between the press and the first rows, and the table has already
        // answered every channel it can.
        val skipResolve = cachedOnly && unresolved.isNotEmpty()
        // F1.5 (spec 2026-12-17): the head path NEVER builds a snapshot, even
        // when every channel is unresolved: `skipResolve` is true whenever
        // cachedOnly has anything left to resolve.
        //
        // Batch B (2026-12-19): the fill path no longer builds one either. An
        // unresolved channel resolves through the persisted alias index, so a
        // low-memory snapshot drop degrades to indexed lookups rather than a
        // rebuild stall. Kept as an empty list because the program read below
        // already falls back to the configured guide URLs.
        val snapshots: List<GuideSnapshot> = if (unresolved.isEmpty() || skipResolve) {
            emptyList()
        } else {
            emptyList()
        }
        if (skipResolve) {
            // Named `deferred`, not a small number: a paste must say the head
            // read did no snapshot and no fuzzy pass, not that they were cheap.
            GuideEntryTrace.markFlag("snapshot=deferred", chunk, entryRequestId)
            GuideEntryTrace.markFlag("resolve=deferred", chunk, entryRequestId)
        } else {
            val snapshotMs = 0L
            GuideEntryTrace.markStage("snapshot", snapshotMs, chunk, entryRequestId)
            if (chunk == "fill") {
                GuideEntryTrace.markStage(
                    "deferredSnapshot",
                    snapshotMs,
                    chunk,
                    entryRequestId
                )
            }
            GuideEntryTrace.markFlag(
                when {
                    unresolved.isEmpty() -> "snapshot=skipped"
                    else -> "snapshot=skipped(alias-index)"
                },
                chunk,
                entryRequestId
            )
        }
        stageAtMs = SystemClock.elapsedRealtime()

        val resolvedMatches = if (unresolved.isEmpty() || skipResolve) {
            // Nothing to resolve: the match table IS the resolved answer. Not
            // calling the resolver is also what keeps it from writing a new
            // record for a channel it would have re-derived.
            emptyMap()
        } else {
            GuideEntryTrace.markResolveStart(chunk, entryRequestId)
            resolveMatchesViaAliasIndex(
                playlistUrl = playlistUrl,
                epgUrls = guideUrls,
                playlistChannels = playlist.channels,
                cachedMatches = cachedMatches,
                cachedNegative = cachedNegative,
                negativeKey = negativeKey,
                traceChunk = chunk,
                entryRequestId = entryRequestId
            )
        }
        if (!skipResolve) {
            val resolveMs = SystemClock.elapsedRealtime() - stageAtMs
            GuideEntryTrace.markStage("resolve", resolveMs, chunk, entryRequestId)
            if (chunk == "fill") {
                GuideEntryTrace.markStage("deferredResolve", resolveMs, chunk, entryRequestId)
            }
            stageAtMs = SystemClock.elapsedRealtime()
        }
        if (!skipResolve && unresolved.isNotEmpty() && resolvedMatches.isEmpty()) {
            GuideEntryTrace.markStage("query", 0L, chunk, entryRequestId)
            return@withContext emptyMap()
        }

        // Playlist channel id -> the guide channel's raw id. Built in PLAYLIST
        // order on both paths, because [playlistIdByProgramKey] keeps the first
        // channel for a shared guide id and the order decides which one wins.
        val guideChannelIdByPlaylistId = LinkedHashMap<String, String>(
            playlist.channels.size
        )
        // Batch C: each channel matched exactly one source; keep that source
        // beside its guide channel id so the program read asks only that source.
        val sourceUrlByPlaylistId = HashMap<String, String>(playlist.channels.size)
        if (unresolved.isEmpty() || skipResolve) {
            // With [skipResolve] the unresolved channels have no verdict yet, so
            // they simply contribute no row: the caller sees them unanswered by
            // their absence, not by an empty list that would read as "no data".
            playlist.channels.forEach { channel ->
                val cached = usableCached[channel.id] ?: return@forEach
                val guideId = cached.epgChannelId
                if (!guideId.isNullOrBlank()) {
                    guideChannelIdByPlaylistId[channel.id] = guideId
                    canonicalGuideUrl(cached.epgUrl, guideUrls)?.let { sourceUrl ->
                        sourceUrlByPlaylistId[channel.id] = sourceUrl
                    }
                }
            }
        } else {
            resolvedMatches.forEach { (playlistChannelId, match) ->
                match.epgChannel?.id?.let { rawId ->
                    guideChannelIdByPlaylistId[playlistChannelId] = rawId
                    val source = match.epgUrl
                        ?: usableCached[playlistChannelId]?.epgUrl
                    source?.let { raw ->
                        canonicalGuideUrl(raw, guideUrls)?.let { sourceUrl ->
                            sourceUrlByPlaylistId[playlistChannelId] = sourceUrl
                        }
                    }
                }
            }
        }
        // Row channel id -> playlist channel id. Programs are stored under the
        // importer's key (epgProgramChannelKey), which is what both sides of
        // this map are normalized to.
        val playlistIdByProgramKey = HashMap<String, String>(guideChannelIdByPlaylistId.size)
        guideChannelIdByPlaylistId.forEach { (playlistChannelId, rawId) ->
            playlistIdByProgramKey.putIfAbsent(epgProgramChannelKey(rawId), playlistChannelId)
        }
        if (playlistIdByProgramKey.isEmpty()) {
            GuideEntryTrace.markStage("query", 0L, chunk, entryRequestId)
            return@withContext emptyMap()
        }

        val out = LinkedHashMap<String, MutableList<EpgProgramRow>>(playlistIdByProgramKey.size)
        playlistIdByProgramKey.values.forEach { playlistChannelId ->
            out.getOrPut(playlistChannelId) { ArrayList() }
        }

        // Group the program keys by the source each channel matched, so one
        // source is asked only for its own channels. Sources (and their query
        // batches) run in parallel; no serial all-sources fan-out on entry.
        val keysBySource = LinkedHashMap<String, MutableList<String>>()
        playlistIdByProgramKey.forEach { (programKey, playlistChannelId) ->
            val sourceUrl = sourceUrlByPlaylistId[playlistChannelId] ?: return@forEach
            keysBySource.getOrPut(sourceUrl) { ArrayList() }.add(programKey)
        }
        if (keysBySource.isEmpty()) {
            GuideEntryTrace.markStage("query", 0L, chunk, entryRequestId)
            return@withContext emptyMap()
        }
        val rows = ArrayList<EpgProgramRow>()
        coroutineScope {
            keysBySource.flatMap { (sourceUrl, programKeys) ->
                programKeys.distinct().chunked(PROGRAM_QUERY_BATCH_SIZE).map { batch ->
                    async(Dispatchers.IO) {
                        // Batch C: lite grid query - description/category are
                        // fetched on demand by preview/detail, not on entry.
                        dao.getProgramsForChannelsInWindowLite(
                            sourceUrl = sourceUrl,
                            channelIds = batch,
                            windowStart = windowStart,
                            windowEnd = windowEnd,
                            perChannelLimit = perChannelLimit
                        )
                    }
                }
            }.awaitAll().forEach { rows.addAll(it) }
        }

        val queryMs = SystemClock.elapsedRealtime() - stageAtMs
        GuideEntryTrace.markStage("query", queryMs, chunk, entryRequestId)

        val seen = HashSet<ProgramKey>(rows.size)
        rows.forEach { row ->
            val playlistChannelId = playlistIdByProgramKey[normalizeLookupKey(row.channelId)]
                ?: return@forEach
            if (seen.add(ProgramKey(row.channelId, row.startUtcMillis, row.endUtcMillis, row.title))) {
                out[playlistChannelId]?.add(row)
            }
        }
        gridRowsReturned = rows.size
        gridRowsKept = out.values.sumOf { it.size }

        val answers = out.mapValues { (_, channelRows) ->
            channelRows.sortedBy { it.startUtcMillis }
        }
        // Only a real answer is memoized: an empty map is also what this read
        // returns when the guide has not been imported yet, and caching that
        // would keep a just-imported source blank until the next import bumped
        // the revision.
        // A cache-only answer is a PARTIAL answer (its unanswered channels are
        // absent), so it must not be memoized as the whole window: the next read
        // of this window - the fill just behind it - has to ask again.
        if (answers.isNotEmpty() && !skipResolve) {
            guideGridWindowCache[windowKey] = CachedGuideGridWindow(
                revision = revisionNow,
                answers = answers
            )
        }
        answers
    }

    /**
     * Why this entry did not find a warmed snapshot (spec 2026-12-09, F1).
     *
     * The 11:34 paste said `warm=miss` and stopped there, which leaves four
     * different repairs: no warm ran (`none`), the warm ran and left nothing
     * (`lost`, its own note), an import replaced the table after the warm
     * (`stale` - the map still holds the old revision), or MemoryPressure dropped
     * it (`dropped`). Naming the one that happened is what makes the next paste
     * actionable instead of a guess between a warm that never ran and one whose
     * result was thrown away.
     */
    private fun warmMissReason(guideUrls: List<String>): String {
        val note = lastWarmNote
        if (note == "none") return "none"
        if (note == "running") return "running"
        if (note.endsWith("(lost)")) return "lost"
        val held = guideUrls.any { url -> guideSnapshots[url.trim()] != null }
        return if (held) "stale" else "dropped"
    }

    private suspend fun getOrCreateGuideSnapshot(
        epgUrl: String,
        traceChunk: String = "warm",
        entryRequestId: String? = null
    ): GuideSnapshot {
        val normalizedGuideUrl = epgUrl.trim()
        if (normalizedGuideUrl.isBlank()) {
            return GuideSnapshot(
                sourceUrl = normalizedGuideUrl,
                guideChannels = emptyList(),
                guideById = emptyMap()
            )
        }

        val revision = GuideRevision.of(normalizedGuideUrl)
        val cachedNow = guideSnapshots[normalizedGuideUrl]
            ?.takeIf { it.revision == revision }
        if (traceChunk != "warm") {
            if (cachedNow != null) warmHits++ else warmMisses++
            if (lastWarmNote == "running") warmOverlaps++
        }
        cachedNow?.let { return it.snapshot }

        val lockWaitStart = SystemClock.elapsedRealtime()
        return guideSnapshotMutex.withLock {
            // F5.3 (spec 2026-12-17): name lock-wait separately so a paste can
            // clear or convict an unrelated warm/import holding the snapshot lock.
            GuideEntryTrace.markStage(
                "snapshotLockWait",
                SystemClock.elapsedRealtime() - lockWaitStart,
                traceChunk,
                entryRequestId
            )
            guideSnapshots[normalizedGuideUrl]
                ?.takeIf { it.revision == revision }
                ?.let { return@withLock it.snapshot }

            val guideChannels = withContext(Dispatchers.IO) {
                dao.getChannelsBySource(normalizedGuideUrl)
            }

            val guideById = guideChannels.associateBy { normalizeLookupKey(it.id) }

            // F4: a warm that raced an import must not leave its result held as
            // current. The revision is re-read AFTER the read, and a result that
            // crossed a bump is not memoized at all - the store is then empty
            // (a later warm or a background resolve rebuilds it), never holding
            // revision N's channels under revision N+1.
            val currentRevision = GuideRevision.of(normalizedGuideUrl)

            GuideSnapshot(
                sourceUrl = normalizedGuideUrl,
                guideChannels = guideChannels,
                guideById = guideById
            ).also { snapshot ->
                // An EMPTY answer is not memoized (2026-12-07). The guide's first
                // window read would take an empty snapshot as "this source has no
                // channels" and return no programs at all, and with the revision
                // unchanged nothing would ever rebuild it - so a warm that ran
                // before the first import would have left the grid blank for the
                // life of the process. [warmGuideSnapshot] makes that race routine
                // rather than theoretical.
                if (guideChannels.isNotEmpty() && currentRevision == revision) {
                    guideSnapshots[normalizedGuideUrl] = CachedGuideSnapshot(revision, snapshot)
                }
                Log.w(
                    TAG,
                    "GUIDE SNAPSHOT BUILT channels=${guideChannels.size} " +
                        "epgUrl=${Redaction.url(normalizedGuideUrl)}"
                )
            }
        }
    }

    /**
     * Builds [epgUrl]'s channel snapshot and leaves it cached, reading no programs.
     *
     * The snapshot is the guide entry's biggest stage: `snapshot=2960ms` of a
     * `first-row=10986ms` entry on the Fire TV paste of 2026-12-07, for a source
     * whose 15,837 channels are read in full the first time any window is
     * requested in a process. Nothing about it needs to happen at entry - it is a
     * pure function of the imported channel table - so the app builds it ahead of
     * time and the entry finds it cached. A concurrent entry is not duplicated
     * work: both go through [guideSnapshotMutex] and the second finds the first's
     * answer. [releaseCaches] still drops it under memory pressure, which costs a
     * later entry the same 2.9 s it costs today and nothing more.
     */
    suspend fun warmGuideSnapshot(epgUrl: String) {
        val normalizedGuideUrl = epgUrl.trim()
        if (normalizedGuideUrl.isEmpty()) return
        val startedAtMs = SystemClock.elapsedRealtime()
        lastWarmNote = "running"
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                // D3: the display-name index joins the warm. It is a pure
                // function of the snapshot; leaving it lazy moved its build
                // into the worst moment (fill resolve on entry).
                getOrCreateGuideSnapshot(normalizedGuideUrl).guideByDisplayName
            }
        }
        // `(lost)` is the one that matters: the warm completed and did NOT leave
        // a snapshot behind (an empty read, or a cancelled one), which is the
        // only way the entry can still pay the full stage after a warm.
        lastWarmNote = "${SystemClock.elapsedRealtime() - startedAtMs}ms" +
            if (guideSnapshots.containsKey(normalizedGuideUrl)) "" else "(lost)"
    }

    /**
     * D3 (2026-12-18): pre-resolve the entry group's head channels off the
     * entry path so a cold match table cannot answer 0/8 on a normal entry.
     *
     * Batch B (2026-12-19): resolves through the persisted alias index instead
     * of building the 18k-channel snapshot. The writes are awaited here because
     * this is import/startup work, not a publish path.
     */
    suspend fun prewarmGuideEntryMatches(
        playlist: IptvPlaylist,
        epgUrls: List<String>,
        channelIds: List<String>
    ) = withContext(Dispatchers.IO) {
        val guideUrls = epgUrls.map(String::trim).filter(String::isNotEmpty)
        val playlistUrl = playlist.sourceUrl.orEmpty().trim()
        if (guideUrls.isEmpty() || playlistUrl.isBlank() || channelIds.isEmpty()) {
            return@withContext
        }
        backfillGuideChannelAliasesIfNeeded()
        val wanted = channelIds.toSet()
        val byId = HashMap<String, IptvChannel>(wanted.size * 2)
        playlist.channels.forEach { channel ->
            if (channel.id in wanted) byId.putIfAbsent(channel.id, channel)
        }
        val channels = channelIds.mapNotNull { id -> byId[id] }
        if (channels.isEmpty()) return@withContext
        val ids = channels.map { it.id }
        val playlistIdentity = GuideMatchKey.playlistMatchFingerprint(playlist.channels)
        val cachedMatches = loadCachedMatchesAcrossSources(
            playlistUrl = playlistUrl,
            epgUrls = guideUrls,
            playlistChannelIds = ids
        )
        val negativeKey = GuideMatchKey.negative(
            playlistUrl = playlistUrl,
            playlistFingerprint = playlistIdentity,
            guideUrls = guideUrls,
            guideStamp = { url -> GuideImportStamp.of(appContext, url) }
        )
        val cachedNegative = loadCachedMatches(
            playlistUrl = playlistUrl,
            epgUrl = negativeKey,
            playlistChannelIds = ids.filterNot { it in cachedMatches }
        )
        val unresolved = channels.filterNot { channel ->
            cachedMatches.containsKey(channel.id) || cachedNegative.containsKey(channel.id)
        }
        if (unresolved.isNotEmpty()) {
            resolveMatchesViaAliasIndex(
                playlistUrl = playlistUrl,
                epgUrls = guideUrls,
                playlistChannels = channels,
                cachedMatches = cachedMatches,
                cachedNegative = cachedNegative,
                negativeKey = negativeKey,
                traceChunk = "prewarm",
                entryRequestId = null,
                writeSynchronously = true
            )
        }
    }

    /**
     * Batch B (2026-12-19): background-resolve the lineup and write verdicts
     * to `playlist_epg_matches` after an import promotes or a playlist restores
     * with unresolved channels.
     *
     * [priorityChannelIds] are the entry group and its lookahead, resolved
     * first; the rest of the lineup follows in chunks. The loop yields between
     * chunks and waits for playback, an import, or an open guide entry, using
     * the same deferral discipline as the refresh worker.
     */
    fun scheduleGuideMatchBackfill(
        playlist: IptvPlaylist,
        epgUrls: List<String>,
        priorityChannelIds: List<String> = emptyList()
    ) {
        val guideUrls = epgUrls.map(String::trim).filter(String::isNotEmpty).distinct()
        val playlistUrl = playlist.sourceUrl.orEmpty().trim()
        if (guideUrls.isEmpty() || playlistUrl.isBlank() || playlist.channels.isEmpty()) return
        val stablePlaylist = playlist.copy(channels = playlist.channels.distinctBy { it.id })
        synchronized(backgroundMatchLock) {
            backgroundMatchJob?.cancel()
            backgroundMatchJob = backgroundMatchScope.launch {
                backgroundMatchMutex.withLock {
                    runCatchingCancellable {
                        resolveLineupInBackground(
                            playlist = stablePlaylist,
                            playlistUrl = playlistUrl,
                            guideUrls = guideUrls,
                            priorityChannelIds = priorityChannelIds
                        )
                    }
                }
            }
        }
    }

    private suspend fun resolveLineupInBackground(
        playlist: IptvPlaylist,
        playlistUrl: String,
        guideUrls: List<String>,
        priorityChannelIds: List<String>
    ) = withContext(Dispatchers.IO) {
        backfillGuideChannelAliasesIfNeeded()
        val byId = HashMap<String, IptvChannel>(playlist.channels.size * 2)
        playlist.channels.forEach { channel -> byId.putIfAbsent(channel.id, channel) }
        val priority = priorityChannelIds.mapNotNull { id -> byId[id] }
        val priorityIds = priorityChannelIds.toSet()
        val ordered = priority + playlist.channels.filterNot { it.id in priorityIds }
        if (ordered.isEmpty()) return@withContext
        val playlistIdentity = GuideMatchKey.playlistMatchFingerprint(playlist.channels)
        val revisionAtStart = guideRevisionOf(guideUrls)
        var index = 0
        while (index < ordered.size) {
            currentCoroutineContext().ensureActive()
            // Do not compete with a running import or a guide entry.
            while (GuideImportProgress.isRunning || GuideEntryTrace.isEntryInFlight()) {
                delay(BACKGROUND_MATCH_WAIT_MS)
                currentCoroutineContext().ensureActive()
            }
            if (guideRevisionOf(guideUrls) != revisionAtStart) return@withContext
            EpgWriteGate.holdWhilePlaying()
            val chunk = ordered.subList(
                index,
                minOf(index + BACKGROUND_MATCH_CHUNK_SIZE, ordered.size)
            )
            val ids = chunk.map { it.id }
            val cachedMatches = loadCachedMatchesAcrossSources(
                playlistUrl = playlistUrl,
                epgUrls = guideUrls,
                playlistChannelIds = ids
            )
            val negativeKey = GuideMatchKey.negative(
                playlistUrl = playlistUrl,
                playlistFingerprint = playlistIdentity,
                guideUrls = guideUrls,
                guideStamp = { url -> GuideImportStamp.of(appContext, url) }
            )
            val cachedNegative = loadCachedMatches(
                playlistUrl = playlistUrl,
                epgUrl = negativeKey,
                playlistChannelIds = ids.filterNot { it in cachedMatches }
            )
            val unresolved = chunk.filterNot { channel ->
                cachedMatches.containsKey(channel.id) || cachedNegative.containsKey(channel.id)
            }
            if (unresolved.isNotEmpty()) {
                resolveMatchesViaAliasIndex(
                    playlistUrl = playlistUrl,
                    epgUrls = guideUrls,
                    playlistChannels = chunk,
                    cachedMatches = cachedMatches,
                    cachedNegative = cachedNegative,
                    negativeKey = negativeKey,
                    traceChunk = "background",
                    entryRequestId = null,
                    writeSynchronously = true
                )
            }
            index += chunk.size
            yield()
            delay(BACKGROUND_MATCH_YIELD_MS)
        }
    }

    private fun guideRevisionOf(guideUrls: List<String>): String =
        guideUrls.joinToString("\u0001") { url ->
            val normalized = url.trim()
            "$normalized=${GuideRevision.of(normalized)}"
        }

    /**
     * Backfills persisted alias rows for guide channels imported before the
     * alias table existed. Runs off the entry path (repository init / warm).
     */
    suspend fun backfillGuideChannelAliasesIfNeeded() = withContext(Dispatchers.IO) {
        aliasBackfillMutex.withLock {
            val missing = dao.sourceUrlsWithChannelsMissingAliases()
            missing.forEach { url ->
                val sourceId = dao.ensureSourceId(url)
                val channels = dao.getChannelsBySource(url)
                channels.chunked(BACKGROUND_MATCH_CHUNK_SIZE).forEach { batch ->
                    currentCoroutineContext().ensureActive()
                    EpgWriteGate.holdWhilePlaying()
                    dao.deleteChannelAliasesForChannels(sourceId, batch.map { it.id })
                    val aliases = batch.flatMap { channel ->
                        epgChannelAliasKeys(
                            id = channel.id,
                            primaryDisplayName = channel.primaryDisplayName,
                            allDisplayNames = channel.allDisplayNames
                        ).map { alias ->
                            EpgChannelAliasEntity(
                                sourceId = sourceId,
                                channelId = channel.id,
                                aliasKey = alias.key,
                                kind = alias.kind
                            )
                        }
                    }
                    if (aliases.isNotEmpty()) dao.insertChannelAliases(aliases)
                    yield()
                }
            }
        }
    }

    private suspend fun prewarmCachedEntryHeadMatches() {
        val prefs = iptvPrefs()
        val primaryUrl = prefs.getString("playlist_url", "").orEmpty().trim()
        if (primaryUrl.isBlank()) return
        val playlist = runCatchingCancellable {
            loadCachedPlaylist(primaryUrl, prefs.getString("playlist_name", ""))
        }.getOrNull() ?: return
        val hidden = prefs.getStringSet("hidden_channel_ids", emptySet()).orEmpty()
        val headIds = playlist.channels.asSequence()
            .filterNot { it.id in hidden }
            .map { it.id }
            .distinct()
            .take(GuideEntryFirstPaint.HEAD_CHANNELS)
            .toList()
        if (headIds.isNotEmpty()) {
            prewarmGuideEntryMatches(playlist, configuredGuideUrls(), headIds)
        }
    }

    /**
     * After a completed import, schedule the background match pass for the
     * cached primary playlist even when no ViewModel ran the import (the
     * refresh worker). Extras are namespaced by the ViewModel and are covered
     * by its own schedule after restore.
     */
    private fun scheduleCachedPrimaryMatchWarmup() {
        val prefs = iptvPrefs()
        val primaryUrl = prefs.getString("playlist_url", "").orEmpty().trim()
        val guideUrls = configuredGuideUrls()
        if (primaryUrl.isBlank() || guideUrls.isEmpty()) return
        matchWriteScope.launch {
            runCatchingCancellable {
                val playlist = loadCachedPlaylist(
                    primaryUrl,
                    prefs.getString("playlist_name", "")
                ) ?: return@launch
                val hidden = prefs.getStringSet("hidden_channel_ids", emptySet()).orEmpty()
                val visible = playlist.channels
                    .asSequence()
                    .filterNot { it.id in hidden }
                    .distinctBy { it.id }
                    .toList()
                if (visible.isEmpty()) return@launch
                val priority = visible.take(MAX_GUIDE_CHANNELS_PER_REQUEST).map { it.id }
                scheduleGuideMatchBackfill(
                    playlist = playlist.copy(channels = visible),
                    epgUrls = guideUrls,
                    priorityChannelIds = priority
                )
            }
        }
    }

    private fun configuredGuideUrls(): List<String> {
        val urls = GuideFiles.guideUrls(appContext).toMutableList()
        if (iptvPrefs().getBoolean(FreeLineup.XUMO_EPG_APPLIED_KEY, false)) {
            urls += XumoGuide.SOURCE_KEY
        }
        return urls.map(String::trim).filter(String::isNotEmpty).distinct()
    }

    /**
     * Batch B: resolve missing playlist verdicts through the indexed alias
     * table, preserving [matchEpgChannel]'s exact pass order and source order.
     * No 18k-channel snapshot is read or built here.
     */
    private suspend fun resolveMatchesViaAliasIndex(
        playlistUrl: String,
        epgUrls: List<String>,
        playlistChannels: List<IptvChannel>,
        cachedMatches: Map<String, PlaylistEpgMatchEntity>,
        cachedNegative: Map<String, PlaylistEpgMatchEntity>,
        negativeKey: String?,
        traceChunk: String,
        entryRequestId: String?,
        writeSynchronously: Boolean = false
    ): Map<String, ResolvedEpgMatch> = withContext(Dispatchers.IO) {
        val resolved = LinkedHashMap<String, ResolvedEpgMatch>(playlistChannels.size)
        val recordsToSave = ArrayList<PlaylistEpgMatchEntity>()
        val updatedAt = System.currentTimeMillis()
        val channelsToResolve = playlistChannels.filter { channel ->
            cachedMatches[channel.id] == null && !cachedNegative.containsKey(channel.id)
        }
        val mapsByUrl = HashMap<String, Pair<Map<String, XmltvChannel>, Map<String, XmltvChannel>>>()
        var aliasesReady = true
        if (channelsToResolve.isNotEmpty()) {
            val probeKeys = playlistAliasProbeKeys(channelsToResolve).toList()
            // Batch C: per-source alias lookups run in parallel; source order
            // is preserved by matching against the returned maps in epgUrls order.
            val perSource = coroutineScope {
                epgUrls.map { url ->
                    async(Dispatchers.IO) {
                        val ready = dao.hasChannelAliasesForSource(url) ||
                            !dao.hasChannelsForSource(url)
                        if (!ready) return@async Triple(url, false, emptyList<GuideAliasMatchRow>())
                        val rows = ArrayList<GuideAliasMatchRow>()
                        probeKeys.chunked(ALIAS_QUERY_BATCH_SIZE).forEach { batch ->
                            rows.addAll(dao.getGuideAliasMatches(url, batch))
                        }
                        Triple(url, true, rows)
                    }
                }.awaitAll()
            }
            perSource.forEach { (url, ready, rows) ->
                if (!ready) aliasesReady = false else mapsByUrl[url] = buildAliasMaps(rows)
            }
        }

        playlistChannels.forEach { channel ->
            val cached = cachedMatches[channel.id]
            val match = when {
                cached != null -> ResolvedEpgMatch(
                    epgChannel = cached.epgChannelId
                        ?.takeIf { it.isNotBlank() }
                        ?.let { id -> XmltvChannel(id, emptyList(), null) },
                    matchType = cached.matchType.toEpgMatchType(),
                    epgUrl = cached.epgUrl
                )
                cachedNegative.containsKey(channel.id) -> ResolvedEpgMatch(
                    epgChannel = null,
                    matchType = EpgMatchType.NO_MATCH
                )
                else -> {
                    var found: ResolvedEpgMatch? = null
                    var nameFallback: ResolvedEpgMatch? = null
                    for (url in epgUrls) {
                        val maps = mapsByUrl[url] ?: continue
                        val matched = matchEpgChannel(
                            idCandidates = channel.epgIdCandidates(),
                            nameCandidates = channel.epgNameCandidates(),
                            byId = maps.first,
                            byName = maps.second,
                            callsignCandidates = channel.epgCallsignCandidates()
                        ) ?: continue
                        val candidate = ResolvedEpgMatch(
                            epgChannel = matched.first,
                            matchType = if (matched.second == EpgMatchKind.ID) {
                                EpgMatchType.ID_MATCH
                            } else {
                                EpgMatchType.NAME_MATCH
                            },
                            epgUrl = url
                        )
                        // C5: an exact id hit from a later source beats a weak
                        // name hit from an earlier source.
                        if (matched.second == EpgMatchKind.ID) {
                            found = candidate
                            break
                        }
                        if (nameFallback == null) nameFallback = candidate
                    }
                    val resolvedMatch = found ?: nameFallback ?: ResolvedEpgMatch(
                        epgChannel = null,
                        matchType = EpgMatchType.NO_MATCH
                    )
                    val epgUrl = resolvedMatch.epgUrl
                    // C6: during partial alias backfill a positive hit from a
                    // later source could miss an exact id in an unindexed
                    // earlier source. Show it, but do not file it as final.
                    if (epgUrl != null && aliasesReady) {
                        recordsToSave += PlaylistEpgMatchEntity(
                            playlistUrl = playlistUrl,
                            playlistChannelId = channel.id,
                            epgUrl = epgUrl,
                            epgChannelId = resolvedMatch.epgChannel?.id,
                            matchType = resolvedMatch.matchType.name,
                            updatedAtUtcMillis = updatedAt
                        )
                    } else if (negativeKey != null && aliasesReady) {
                        // Only a fully indexed source set can honestly say "no
                        // match"; during the one-time post-upgrade backfill a
                        // miss must not be persisted as a durable negative.
                        recordsToSave += PlaylistEpgMatchEntity(
                            playlistUrl = playlistUrl,
                            playlistChannelId = channel.id,
                            epgUrl = negativeKey,
                            epgChannelId = null,
                            matchType = EpgMatchType.NO_MATCH.name,
                            updatedAtUtcMillis = updatedAt
                        )
                    }
                    resolvedMatch
                }
            }
            resolved[channel.id] = match
        }

        if (recordsToSave.isNotEmpty()) {
            if (writeSynchronously) {
                writeMatchRecords(
                    playlistUrl = playlistUrl,
                    recordsToSave = recordsToSave,
                    negativeKey = negativeKey,
                    traceChunk = traceChunk,
                    entryRequestId = entryRequestId
                )
            } else {
                matchWriteScope.launch {
                    writeMatchRecords(
                        playlistUrl = playlistUrl,
                        recordsToSave = recordsToSave,
                        negativeKey = negativeKey,
                        traceChunk = traceChunk,
                        entryRequestId = entryRequestId
                    )
                }
            }
        }
        resolved
    }

    private fun playlistAliasProbeKeys(channels: List<IptvChannel>): Set<String> {
        val keys = HashSet<String>(channels.size * 12)
        channels.forEach { channel ->
            channel.epgIdCandidates().forEach { candidate ->
                candidate?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { keys.add(epgLookupKey(it)) }
            }
            channel.epgNameCandidates().forEach { candidate ->
                candidate?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { name ->
                        keys.add(epgLookupKey(name))
                        simplifyEpgChannelName(name)?.let(keys::add)
                        keys.addAll(numberedVariantKeys(name))
                        keys.addAll(platformAffixKeys(name))
                    }
            }
            channel.epgCallsignCandidates().forEach { candidate ->
                candidate?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { keys.add(epgLookupKey(it)) }
            }
        }
        return keys.filterTo(HashSet()) { it.isNotBlank() }
    }

    private fun buildAliasMaps(
        rows: List<GuideAliasMatchRow>
    ): Pair<Map<String, XmltvChannel>, Map<String, XmltvChannel>> {
        val byId = HashMap<String, XmltvChannel>()
        val byName = HashMap<String, XmltvChannel>()
        val channelCache = HashMap<String, XmltvChannel>()
        rows.forEach { row ->
            val channel = channelCache.getOrPut(row.channelId) {
                EpgChannelEntity(
                    id = row.channelId,
                    sourceId = 0L,
                    primaryDisplayName = row.primaryDisplayName,
                    allDisplayNames = row.allDisplayNames,
                    iconUrl = row.iconUrl
                ).toXmltvChannel()
            }
            if (row.kind == GUIDE_ALIAS_KIND_ID) {
                // Snapshot guideById is associateBy: the last channel wins.
                byId[row.aliasKey] = channel
            } else {
                // Snapshot guideByDisplayName uses putIfAbsent: the first wins.
                byName.putIfAbsent(row.aliasKey, channel)
            }
        }
        return byId to byName
    }

    private suspend fun invalidateGuideSnapshot(epgUrl: String) {
        val normalizedGuideUrl = epgUrl.trim()
        if (normalizedGuideUrl.isBlank()) return

        guideSnapshotMutex.withLock {
            guideSnapshots.remove(normalizedGuideUrl)
        }
        // Freshly imported programs: any memoized lineup is stale by definition.
        guideQueryCache.clear()
        // And every memoized grid window, for the same reason: its rows were
        // read before this import landed.
        guideGridWindowCache.clear()
        criticalGuideWindowSurvivor = null
    }

    /**
     * Loads the match table for each configured source in parallel, merging in
     * source order so the first source that answered a channel wins.
     */
    private suspend fun loadCachedMatchesAcrossSources(
        playlistUrl: String,
        epgUrls: List<String>,
        playlistChannelIds: List<String>
    ): HashMap<String, PlaylistEpgMatchEntity> = coroutineScope {
        val perSource = epgUrls.map { guideUrl ->
            async(Dispatchers.IO) {
                loadCachedMatches(playlistUrl, guideUrl, playlistChannelIds)
            }
        }.awaitAll()
        val merged = HashMap<String, PlaylistEpgMatchEntity>(playlistChannelIds.size)
        perSource.forEach { matches ->
            matches.forEach { (channelId, match) -> merged.putIfAbsent(channelId, match) }
        }
        merged
    }

    private fun canonicalGuideUrl(raw: String, guideUrls: List<String>): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return guideUrls.firstOrNull { it.equals(trimmed, ignoreCase = true) }
    }

    private suspend fun loadCachedMatches(
        playlistUrl: String,
        epgUrl: String,
        playlistChannelIds: List<String>
    ): Map<String, PlaylistEpgMatchEntity> {
        if (playlistChannelIds.isEmpty()) return emptyMap()

        // F1.3 (spec 2026-12-17): one IO hop for the whole call, chunks
        // sequential inside it. The DAO query is backed by the composite
        // (playlistUrl, epgUrl, playlistChannelId) index (v10 migration).
        return withContext(Dispatchers.IO) {
            playlistChannelIds
                .distinct()
                .chunked(CHANNEL_QUERY_BATCH_SIZE)
                .flatMap { batch ->
                    dao.getPlaylistEpgMatches(
                        playlistUrl = playlistUrl,
                        epgUrl = epgUrl,
                        playlistChannelIds = batch
                    )
                }
                .associateBy { it.playlistChannelId }
        }
    }

    /**
     * Match every playlist channel against the FIRST source that resolves
     * it, in [epgUrls] order (primary first). A channel can end up matched
     * in source A while its neighbor matches in source B — per-source
     * caching keys everything by epgUrl so both coexist.
     */
    private suspend fun resolveMatchesMulti(
        playlistUrl: String,
        epgUrls: List<String>,
        snapshots: List<GuideSnapshot>,
        playlistChannels: List<IptvChannel>,
        cachedMatches: Map<String, PlaylistEpgMatchEntity>,
        cachedNegative: Map<String, PlaylistEpgMatchEntity> = emptyMap(),
        negativeKey: String? = null,
        traceChunk: String = "lineup",
        entryRequestId: String? = null,
        writeSynchronously: Boolean = false
    ): Map<String, ResolvedEpgMatch> {
        val resolved = LinkedHashMap<String, ResolvedEpgMatch>(playlistChannels.size)
        val recordsToSave = ArrayList<PlaylistEpgMatchEntity>()
        val updatedAt = System.currentTimeMillis()
        val snapshotByUrl = snapshots.associateBy { it.sourceUrl }
        // D1: force the lazy display-name index inside a named stage so a cold
        // index can never silently absorb seconds between snapshot and publish.
        // The warm (D3) has already built it on the steady path, making this ~0.
        val byNameStartedAt = SystemClock.elapsedRealtime()
        snapshots.forEach { snapshot -> snapshot.guideByDisplayName }
        val byNameMs = SystemClock.elapsedRealtime() - byNameStartedAt
        GuideEntryTrace.markStage(
            if (traceChunk == "fill") "fillByNameIndex" else "byNameIndex",
            byNameMs,
            traceChunk,
            entryRequestId
        )

        playlistChannels.forEach { channel ->
            val cached = cachedMatches[channel.id]
            val cachedSnapshot = cached?.epgUrl
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { raw -> snapshotByUrl.entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } }
                ?.value
            val cachedGuideChannel = cached?.epgChannelId
                ?.let(::normalizeLookupKey)
                ?.let { key -> cachedSnapshot?.guideById?.get(key) }

            val match = if (
                cached == null &&
                cachedNegative.containsKey(channel.id)
            ) {
                // The same guide set already answered "nothing matches this
                // channel". The positive cache is a separate lookup by source
                // URL, so a negative can never mask a source that would match.
                ResolvedEpgMatch(
                    epgChannel = null,
                    matchType = EpgMatchType.NO_MATCH
                )
            } else if (
                cached != null &&
                cachedSnapshot != null &&
                (cached.epgChannelId == null || cachedGuideChannel != null)
            ) {
                ResolvedEpgMatch(
                    epgChannel = cachedGuideChannel?.toXmltvChannel(),
                    matchType = cached.matchType.toEpgMatchType()
                )
            } else {
                findBestMatchMulti(
                    channel = channel,
                    epgUrls = epgUrls,
                    snapshots = snapshots
                ).also { resolvedMatch ->
                    val epgUrl = resolvedMatch.epgUrl
                    if (epgUrl != null) {
                        recordsToSave += PlaylistEpgMatchEntity(
                            playlistUrl = playlistUrl,
                            playlistChannelId = channel.id,
                            epgUrl = epgUrl,
                            epgChannelId = resolvedMatch.epgChannel?.id,
                            matchType = resolvedMatch.matchType.name,
                            updatedAtUtcMillis = updatedAt
                        )
                    } else if (negativeKey != null) {
                        recordsToSave += PlaylistEpgMatchEntity(
                            playlistUrl = playlistUrl,
                            playlistChannelId = channel.id,
                            epgUrl = negativeKey,
                            epgChannelId = null,
                            matchType = EpgMatchType.NO_MATCH.name,
                            updatedAtUtcMillis = updatedAt
                        )
                    }
                }
            }

            resolved[channel.id] = match
        }

        if (recordsToSave.isNotEmpty()) {
            if (writeSynchronously) {
                writeMatchRecords(
                    playlistUrl = playlistUrl,
                    recordsToSave = recordsToSave,
                    negativeKey = negativeKey,
                    traceChunk = traceChunk,
                    entryRequestId = entryRequestId
                )
            } else {
                // D2: publish is never held by the match write. The write gate
                // and insert run on their own IO after resolve returns; a
                // crash before they land costs one re-resolve, not a row.
                matchWriteScope.launch {
                    writeMatchRecords(
                        playlistUrl = playlistUrl,
                        recordsToSave = recordsToSave,
                        negativeKey = negativeKey,
                        traceChunk = traceChunk,
                        entryRequestId = entryRequestId
                    )
                }
            }
        }

        return resolved
    }

    private suspend fun writeMatchRecords(
        playlistUrl: String,
        recordsToSave: List<PlaylistEpgMatchEntity>,
        negativeKey: String?,
        traceChunk: String,
        entryRequestId: String?
    ) = withContext(Dispatchers.IO) {
        val prefix = if (traceChunk == "fill") "fill" else ""
        val gateStartedAt = SystemClock.elapsedRealtime()
        // The lineup flow re-runs behind the player (the guide screen stays
        // started under it), and each pass writes a row for every newly-matched
        // channel. Those writes are small but land exactly while the decoder is
        // configuring, so let them wait for playback to end instead.
        EpgWriteGate.holdWhilePlaying()
        val gateMs = SystemClock.elapsedRealtime() - gateStartedAt
        GuideEntryTrace.markStage(
            "${prefix}WriteGate",
            gateMs,
            traceChunk,
            entryRequestId
        )
        val insertStartedAt = SystemClock.elapsedRealtime()
        if (negativeKey != null) {
            dao.deleteStalePlaylistEpgNegativeMatches(playlistUrl, negativeKey)
        }
        dao.insertPlaylistEpgMatches(recordsToSave)
        val insertMs = SystemClock.elapsedRealtime() - insertStartedAt
        GuideEntryTrace.markStage(
            "${prefix}MatchInsert",
            insertMs,
            traceChunk,
            entryRequestId
        )
    }

    private fun findBestMatchMulti(
        channel: IptvChannel,
        epgUrls: List<String>,
        snapshots: List<GuideSnapshot>
    ): ResolvedEpgMatch {
        val idCandidates = channel.epgIdCandidates()
        val nameCandidates = channel.epgNameCandidates()
        // Hoisted out of the source loop: it is the channel's identity, not the
        // source's, and a local has to reach the same guide channel whichever
        // approved source is asked.
        val callsignCandidates = channel.epgCallsignCandidates()

        var nameFallback: ResolvedEpgMatch? = null
        epgUrls.forEach { epgUrl ->
            val snapshot = snapshots.firstOrNull { it.sourceUrl == epgUrl }
                ?: return@forEach

            // id -> exact normalized name -> simplified name; the rules live in
            // matchEpgChannel so the fallback pass is unit tested. The
            // simplified pass is what turns a decorated M3U spelling ("ESPN2
            // HD") into a hit on the guide's bare one ("ESPN2") instead of a
            // permanent "no program data".
            val matched = matchEpgChannel(
                idCandidates = idCandidates,
                nameCandidates = nameCandidates,
                byId = snapshot.guideById,
                byName = snapshot.guideByDisplayName,
                callsignCandidates = callsignCandidates
            ) ?: return@forEach

            val candidate = ResolvedEpgMatch(
                epgChannel = matched.first.toXmltvChannel(),
                matchType = if (matched.second == EpgMatchKind.ID) {
                    EpgMatchType.ID_MATCH
                } else {
                    EpgMatchType.NAME_MATCH
                },
                epgUrl = epgUrl
            )
            // C5: strength-major across sources, not source-order-major.
            if (matched.second == EpgMatchKind.ID) return candidate
            if (nameFallback == null) nameFallback = candidate
        }

        return nameFallback ?: ResolvedEpgMatch(
            epgChannel = null,
            matchType = EpgMatchType.NO_MATCH
        )
    }

    private suspend fun loadProgramsChunked(
        sourceUrl: String,
        channelIds: List<String>,
        windowStart: Long,
        windowEnd: Long,
        totalLimit: Int
    ): List<EpgProgramRow> {
        if (sourceUrl.isBlank() || channelIds.isEmpty() || totalLimit <= 0) {
            return emptyList()
        }

        // Fetch the batches concurrently.
        //
        // The batches are disjoint channel ranges of a list that is already in
        // channel order, and each still trims itself to its own row cap - a
        // memory guard, since a 600-channel lineup is ~75 batches. What is gone
        // is the RUNNING budget that used to shrink later batches as
        // [totalLimit] was consumed and stop the loop early.
        //
        // That is a real (if small) behavior change, and it is stated plainly
        // rather than papered over: when [totalLimit] binds, the rows selected
        // can differ. The old shape truncated each batch by START TIME while a
        // cross-batch budget ran down, so the survivors were a mix of two
        // orderings; this one leaves the per-batch cap in place and lets the
        // final pipeline below - dedupe, sort by (channelId, start), take
        // [totalLimit] - choose, which makes the result exactly the first
        // [totalLimit] rows in the order the screen shows them. Both satisfy
        // the "at most [totalLimit]" contract; this one no longer depends on
        // how the batches happened to be cut.
        //
        // The batching ran one query at a time, so a 200-channel lineup waited
        // for the SUM of ~25 indexed reads instead of roughly the slowest one.
        // Room's own query executor bounds how many run at once, so the
        // in-flight row count stays capped.
        val results = ArrayList<EpgProgramRow>()

        coroutineScope {
            channelIds.chunked(PROGRAM_QUERY_BATCH_SIZE)
                .map { batch ->
                    async(Dispatchers.IO) {
                        val perBatchTarget = (batch.size * PROGRAMS_PER_CHANNEL_TARGET)
                            .coerceAtMost(MAX_PROGRAM_ROWS_PER_BATCH)

                        val batchRows = dao.getProgramsForChannelsInWindowLite(
                            sourceUrl = sourceUrl,
                            channelIds = batch,
                            windowStart = windowStart,
                            windowEnd = windowEnd,
                            perChannelLimit = PROGRAMS_PER_CHANNEL_TARGET
                        )
                            .sortedBy { it.startUtcMillis }
                            .take(perBatchTarget)

                        Log.d(
                            TAG,
                            "PROGRAM BATCH channels=${batch.size} rows=${batchRows.size} target=$perBatchTarget"
                        )

                        batchRows
                    }
                }
                .awaitAll()
                .forEach { batchRows -> results.addAll(batchRows) }
        }

        val seen = HashSet<ProgramKey>(results.size)

        return results.asSequence()
            .map { row -> row.copy(channelId = normalizeLookupKey(row.channelId)) }
            .filter { row ->
                seen.add(
                    ProgramKey(
                        channelId = row.channelId,
                        startUtcMillis = row.startUtcMillis,
                        endUtcMillis = row.endUtcMillis,
                        title = row.title
                    )
                )
            }
            .sortedWith(compareBy<EpgProgramRow> { it.channelId }.thenBy { it.startUtcMillis })
            .take(totalLimit)
            .toList()
    }

    private fun mapChannels(
        channels: List<IptvChannel>,
        resolvedMatches: Map<String, ResolvedEpgMatch>,
        rows: List<EpgProgramRow>,
        nowUtcMillis: Long
    ): List<IptvChannelWithEpg> {
        val programsByChannel = rows.groupByTo(HashMap()) { it.channelId }

        return channels.map { channel ->
            val match = resolvedMatches[channel.id] ?: ResolvedEpgMatch(
                epgChannel = null,
                matchType = EpgMatchType.NO_MATCH
            )
            val guideChannelId = match.epgChannel?.id?.let(::normalizeLookupKey)
            val matchedPrograms = guideChannelId
                ?.let(programsByChannel::get)
                .orEmpty()
                .sortedBy { it.startUtcMillis }

            val now = matchedPrograms.firstOrNull { program ->
                nowUtcMillis >= program.startUtcMillis &&
                    nowUtcMillis < program.endUtcMillis
            }

            // STRICTLY after the clock. `>=` made a program that starts exactly
            // at nowUtcMillis both NOW (the predicate above already claimed it)
            // and NEXT, so the detail panel drew it on both cards. The guide's
            // in-memory clock advance (GuideClockAdvance.advancePrograms) holds
            // the same rule and has to keep holding it.
            val next = matchedPrograms.firstOrNull { program ->
                program.startUtcMillis > nowUtcMillis
            }

            val upcoming = matchedPrograms.asSequence()
                .filter { program ->
                    next != null && program.startUtcMillis > next.startUtcMillis
                }
                .take(MAX_UPCOMING_PROGRAMS)
                .map(::mapProgramRow)
                .toList()

            val item = IptvChannelWithEpg(
                channel = channel,
                epgChannel = match.epgChannel,
                epgMatchType = match.matchType,
                now = now?.let(::mapProgramRow),
                next = next?.let(::mapProgramRow),
                upcoming = upcoming
            )

            

            item
        }
    }

    private fun unmatchedItem(channel: IptvChannel): IptvChannelWithEpg =
        IptvChannelWithEpg(
            channel = channel,
            epgChannel = null,
            epgMatchType = EpgMatchType.NO_MATCH,
            now = null,
            next = null,
            upcoming = emptyList()
        )

    private fun EpgChannelEntity.displayNames(): List<String> =
        buildList {
            add(id)
            add(primaryDisplayName)
            allDisplayNames
                .split("\n", "\r", "|")
                .map(String::trim)
                .filter(String::isNotBlank)
                .forEach(::add)
        }.distinct()

    private fun EpgChannelEntity.toXmltvChannel(): XmltvChannel =
        XmltvChannel(
            id = id,
            displayNames = displayNames().filterNot { it == id },
            iconUrl = iconUrl
        )

    private fun String.toEpgMatchType(): EpgMatchType =
        runCatching { EpgMatchType.valueOf(this) }
            .getOrDefault(EpgMatchType.NO_MATCH)

    suspend fun loadCachedPlaylist(
        playlistUrl: String,
        playlistName: String? = null
    ): IptvPlaylist? = withContext(Dispatchers.IO) {
        val normalizedUrl = playlistUrl.trim()

        if (normalizedUrl.isBlank()) {
            Log.d(TAG, "PLAYLIST CACHE READ SKIPPED: blank URL")
            return@withContext null
        }

        Log.w(TAG, "PLAYLIST CACHE READ START source=${Redaction.url(normalizedUrl)}")

        val channels = ArrayList<IptvChannel>()
        var offset = 0

        while (true) {
            val page = dao.getCachedPlaylistChannelPage(
                playlistUrl = normalizedUrl,
                limit = CACHE_PAGE_SIZE,
                offset = offset
            )

            if (page.isEmpty()) {
                break
            }

            channels.addAll(
                page.map(::cachedRowToChannel)
                    .filter { IptvUrlPolicy.allowsStreamUrl(it.streamUrl) }
            )
            offset += page.size

            if (page.size < CACHE_PAGE_SIZE) {
                break
            }
        }

        Log.w(
            TAG,
            "PLAYLIST CACHE READ END channels=${channels.size} " +
                "source=${Redaction.url(normalizedUrl)}"
        )

        if (channels.isEmpty()) {
            null
        } else {
            // B5: cached rows do not carry max_connections. Reattach the durable
            // per-host cap so cached.registerProviderLimits() is not a no-op
            // after a 304 or cold process read.
            LiveStreamCapStore.attach(appContext)
            val reconstructed = channels.map { channel ->
                val cap = liveStreamHostKey(channel.streamUrl)?.let(LiveStreamCapStore::read)
                if (cap != null) channel.copy(maxConnections = cap) else channel
            }
            IptvPlaylist(
                name = playlistName,
                sourceUrl = normalizedUrl,
                channels = reconstructed
            )
        }
    }

    private fun IptvChannel.toCachedEntity(
        playlistUrl: String,
        position: Int
    ): CachedPlaylistChannelEntity =
        CachedPlaylistChannelEntity(
            playlistUrl = playlistUrl,
            position = position,
            id = id,
            name = name,
            displayName = displayName,
            streamUrl = streamUrl,
            groupTitle = groupTitle,
            logoUrl = logoUrl,
            tvgId = tvgId,
            tvgName = tvgName,
            tvgChno = tvgChno,
            catchup = catchup,
            catchupDays = catchupDays,
            catchupSource = catchupSource,
            providerChannelId = providerChannelId,
            headersText = JSONObject(headers).toString()
        )

    private fun cachedRowToChannel(
        row: CachedPlaylistChannelRow
    ): IptvChannel =
        IptvChannel(
            id = row.id,
            name = row.name,
            displayName = row.displayName,
            streamUrl = row.streamUrl,
            groupTitle = row.groupTitle,
            logoUrl = row.logoUrl?.takeIf(IptvUrlPolicy::allowsAssetUrl),
            tvgId = row.tvgId,
            tvgName = row.tvgName,
            tvgChno = row.tvgChno,
            catchup = row.catchup,
            catchupDays = row.catchupDays,
            catchupSource = row.catchupSource?.takeIf(IptvUrlPolicy::allowsCatchupTemplate),
            providerChannelId = row.providerChannelId,
            headers = parseHeaders(row.headersText)
        )

    private fun parseHeaders(headersText: String?): Map<String, String> =
        runCatching {
            if (headersText.isNullOrBlank()) {
                return@runCatching emptyMap()
            }

            val json = JSONObject(headersText)
            buildMap {
                json.keys().forEach { key ->
                    json.optString(key)
                        .trim()
                        .takeIf { it.isNotBlank() }
                        ?.let { value -> put(key, value) }
                }
            }
        }.getOrDefault(emptyMap())

    private fun mapProgramRow(row: EpgProgramRow): XmltvProgram =
        XmltvProgram(
            channelId = row.channelId,
            title = row.title,
            description = row.description?.takeIf { it.isNotBlank() },
            category = row.category?.takeIf { it.isNotBlank() },
            startUtcMillis = row.startUtcMillis,
            endUtcMillis = row.endUtcMillis
        )

    /** See [epgLookupKey] — the matching rules live there so they are testable. */
    private fun normalizeLookupKey(value: String): String = epgLookupKey(value)

    private fun normalizeGuideKey(value: String): String =
        value.trim().lowercase(Locale.US)

    /**
     * Guide-wide program search ("what's on with X tonight"): title match
     * across every channel for programs that have not finished yet.
     *
     * Two stages, cheapest first:
     * 1. the FTS index, with every query word as a prefix term;
     * 2. only if that returns nothing, the original `LIKE '%q%'` scan, so
     *    mid-word fragments still match.
     * Stage two is what the search used to do for every keystroke, which is
     * why a leading wildcard could block the query thread on a big guide.
     *
     * Channel visibility is applied by the caller — the guide owns the
     * hidden-channel rules, and a channel the user hid must not resurface
     * through a program match. Short queries return nothing (a one-letter
     * query matches most of the guide and would look like a freeze).
     */
    data class ProgramSearchResult(
        val rows: List<EpgProgramRow>,
        val truncated: Boolean = false
    )

    suspend fun searchPrograms(query: String, limit: Int = 60): List<EpgProgramRow> =
        searchProgramsResult(query, limit).rows

    suspend fun searchProgramsResult(
        query: String,
        limit: Int = 60
    ): ProgramSearchResult {
        val q = query.trim()
        if (q.length < MIN_PROGRAM_SEARCH_LENGTH) return ProgramSearchResult(emptyList())
        return withContext(Dispatchers.IO) {
            val fromMillis = System.currentTimeMillis()
            val fetchLimit = limit + 1

            val indexed = runCatchingCancellable {
                // Scoped to the title column: the viewer-facing search must
                // stay a TITLE search even though the index now also holds
                // descriptions (for the sports hub). Without the scope, a query
                // would start returning programs that only mention the words in
                // their synopsis.
                ftsPrefixExpression(q, column = "title")?.let { expression ->
                    Log.d(TAG, "PROGRAM SEARCH indexed terms=\"$expression\"")
                    dao.searchProgramsByTitleFts(ftsSearchQuery(expression, fromMillis, fetchLimit))
                }
            }.getOrElse { t ->
                // Missing or unreadable index (EpgSearchIndex creates it on
                // open) — the LIKE scan below is the whole fallback path.
                Log.w(TAG, "indexed program search unavailable: ${t.message}")
                null
            }
            val ranked = if (!indexed.isNullOrEmpty()) {
                rankProgramSearchRows(indexed, fromMillis)
            } else {
                runCatchingCancellable {
                    dao.searchProgramsByTitleLike(likeContainsPattern(q), fromMillis, fetchLimit)
                }.getOrElse { t ->
                    Log.w(TAG, "program search failed: ${t.message}")
                    emptyList()
                }.let { rows -> rankProgramSearchRows(rows, fromMillis) }
            }
            ProgramSearchResult(
                rows = ranked.take(limit),
                truncated = ranked.size > limit
            )
        }
    }

    /** D1 + D4: dedupe, then live first, soonest start, channel order. */
    private fun rankProgramSearchRows(
        rows: List<EpgProgramRow>,
        nowMillis: Long
    ): List<EpgProgramRow> = rows.distinctBy { row ->
        listOf(
            row.channelId.lowercase(Locale.US),
            row.startUtcMillis,
            row.endUtcMillis,
            row.title.trim().lowercase(Locale.US)
        )
    }.sortedWith(
        compareBy<EpgProgramRow> { row ->
            if (row.startUtcMillis <= nowMillis && row.endUtcMillis > nowMillis) 0 else 1
        }
            .thenBy { row -> row.startUtcMillis }
            .thenBy { row -> row.channelId.lowercase(Locale.US) }
    )

    /**
     * Guide rows that have not finished yet and that name EVERY word in
     * [terms], in the title OR the description, ordered by start time.
     *
     * The sports hub's tier-1 lookup: it hands in the two teams of a game
     * together ("yankees red"), and FTS4's implicit AND means only a program
     * naming both comes back - a pregame show or the same channel's next game
     * is excluded by the index rather than by a later pass.
     *
     * Deliberately unscoped: a guide frequently titles a game generically
     * ("NHL Hockey") and names the teams only in the description, so both
     * columns are wanted here. The matcher sorts out which is which - a title
     * hit outranks a description hit - so this only has to be generous.
     *
     * This stops at the index: the fallback is the SIBLING below
     * ([searchProgramsByTitleTermsLike]), which the hub calls only when this
     * answers nothing - never per question. A scoreboard refresh asks about
     * every live game at once, and each empty answer scanning the program table
     * is exactly the regression `searchPrograms`' two-stage split avoids, so the
     * caller owns the bound (`EpgTermLookup`). No terms, or no index, means no
     * rows - the hub reads that as "no EPG signal" and falls through to the
     * network tiers.
     */
    suspend fun searchProgramsByTitleTerms(
        terms: List<String>,
        limit: Int = 40
    ): List<EpgProgramRow> = withContext(Dispatchers.IO) {
        val expression = ftsPrefixExpression(terms.joinToString(" "))
            ?: return@withContext emptyList()
        runCatchingCancellable {
            dao.searchProgramsByTitleFts(
                ftsSearchQuery(
                    expression = expression,
                    fromMillis = System.currentTimeMillis(),
                    limit = limit,
                    sourceUrls = configuredGuideUrls()
                )
            )
        }.getOrElse { t ->
            Log.w(TAG, "term program search failed: ${t.message}")
            emptyList()
        }
    }

    /**
     * The `LIKE` stage of the same question, for the case where the index holds
     * nothing (see [likeTermsQuery]): every term must appear in the title OR the
     * description, programs that have not finished yet, soonest first, the same
     * [limit].
     *
     * A scan, not a lookup - which is why nothing calls it on its own. The hub
     * reaches it through `EpgTermLookup`, only after the indexed query answered
     * empty and only while that pass's scan budget lasts.
     */
    suspend fun searchProgramsByTitleTermsLike(
        terms: List<String>,
        limit: Int = 40
    ): List<EpgProgramRow> = withContext(Dispatchers.IO) {
        val prepared = likeTermsQuery(terms, System.currentTimeMillis(), limit)
            ?: return@withContext emptyList()
        runCatchingCancellable {
            dao.searchProgramsByTitleTermsLike(
                SimpleSQLiteQuery(prepared.sql, prepared.args)
            )
        }.getOrElse { t ->
            Log.w(TAG, "like term program search failed: ${t.message}")
            emptyList()
        }
    }

    /**
     * Indexed title search. `MATCH` must name the FTS table itself (an alias
     * would not resolve), and the join drops index entries whose program row is
     * gone, which is what makes the standalone index safe to leave stale.
     */
    private fun ftsSearchQuery(
        expression: String,
        fromMillis: Long,
        limit: Int,
        sourceUrls: List<String> = emptyList()
    ): SupportSQLiteQuery {
        // Batch A5: an upper window bound keeps the index from ranking programs
        // weeks ahead of the slate, and an optional source scope keeps matches
        // to the guide URLs this profile is configured to read (a guide DB may
        // still hold rows from a source that was removed).
        val upperMs = fromMillis + FTS_FUTURE_WINDOW_MS
        val urls = sourceUrls.map(String::trim).filter(String::isNotEmpty).distinct()
        val sourceClause = if (urls.isEmpty()) {
            ""
        } else {
            "\n          AND p.sourceId IN (SELECT id FROM epg_sources WHERE url IN (" +
                urls.joinToString(",") { "?" } + "))"
        }
        val args = ArrayList<Any?>(3 + urls.size)
        args += expression
        args += fromMillis
        args += upperMs
        args.addAll(urls)
        args += limit
        return SimpleSQLiteQuery(
            """
            SELECT
                p.channelId AS channelId,
                p.title AS title,
                p.description AS description,
                p.category AS category,
                p.startUtcMillis AS startUtcMillis,
                p.endUtcMillis AS endUtcMillis
            FROM `${EpgSearchIndex.TABLE}`
            JOIN epg_programs AS p ON p.id = `${EpgSearchIndex.TABLE}`.rowid
            WHERE ${EpgSearchIndex.TABLE} MATCH ?
              AND p.endUtcMillis > ?
              AND p.startUtcMillis < ?$sourceClause
            ORDER BY p.startUtcMillis ASC
            LIMIT ?
            """.trimIndent(),
            args.toTypedArray()
        )
    }

    /**
     * Catch-up entries for one channel: the channel's last programs that
     * have fully aired (newest first), each carrying a resolved DVR URL
     * template built from the channel's M3U catch-up attributes. Channels
     * without catch-up attributes resolve to an empty list — the guide then
     * renders the section as unavailable instead of silently dead entries.
     */
    suspend fun getRecentCatchupPrograms(
        channel: IptvChannel,
        epgUrl: String,
        count: Int = 12,
        /**
         * How far back to look, in ms. Defaults to what the EPG actually
         * STORES, not to the provider's DVR depth (spec audit 2026-11-18, Live
         * TV H1): this function used to ask for seven days while
         * [EpgWindow.PAST_MS] keeps two hours, so on a multi-day-DVR provider
         * the list was silently clipped to the last two shows. Deeper catch-up
         * needs its own stored history - the grid's window is sized for the
         * schedule, not for DVR depth - so the honest thing here is to look at
         * exactly what exists.
         */
        windowMs: Long = EpgWindow.PAST_MS
    ): List<CatchupProgram> = withContext(Dispatchers.IO) {
        val template = channel.catchupSource
            ?: channel.catchup
            ?: return@withContext emptyList()

        val guideUrl = epgUrl.trim()
        if (guideUrl.isBlank()) return@withContext emptyList()

        val now = System.currentTimeMillis()
        // Resolve the guide channel the way the guide screen and the player
        // already do instead of insisting on tvg-id. A provider that identifies
        // its channels by name or provider id only (or whose tvg-id is not the
        // guide's `<channel id>`) had EVERY catch-up lookup answered empty -
        // while the channel menu still offered CATCH-UP because the M3U carried
        // a `catchup` attribute - so the section said "no aired history - try
        // again after EPG imports" forever over imported programs.
        val matchedGuideId = resolveGuideChannelIds(
            listOf(
                GuideMatchQuery(
                    key = channel.id,
                    epgUrl = guideUrl,
                    idCandidates = listOf(channel.tvgId, channel.providerChannelId),
                    nameCandidates = listOf(channel.tvgName, channel.displayName, channel.name),
                    callsignCandidates = playlistCallsignKeys(channel).toList()
                )
            )
        )[channel.id]
        // The matcher's answer first; tvg-id stays as the fallback because it is
        // what the stored programs are most likely keyed under when matching
        // could not run at all (guide not imported yet).
        val epgChannelId = matchedGuideId ?: channel.tvgId?.trim().orEmpty()
        if (epgChannelId.isBlank()) return@withContext emptyList()

        val rows = dao.getRecentProgramsForChannels(
            sourceUrl = guideUrl,
            // Ask under the key the importer stored, not the channel's raw id:
            // see epgProgramChannelKey.
            channelIds = listOf(epgProgramChannelKey(epgChannelId)),
            nowMillis = now,
            windowStart = now - windowMs,
            perChannelLimit = count
        )

        rows.mapNotNull { row ->
            // Only fully-aired programs are seekable on provider DVR.
            if (row.endUtcMillis > now) return@mapNotNull null
            if (!CatchupUrls.withinDvrWindow(channel.catchupDays, row.startUtcMillis, now)) {
                return@mapNotNull null
            }
            val url = CatchupUrls.build(
                template = template,
                startUtcMillis = row.startUtcMillis,
                endUtcMillis = row.endUtcMillis,
                nowUtcMillis = now
            ) ?: return@mapNotNull null
            CatchupProgram(
                title = row.title,
                description = row.description?.takeIf { it.isNotBlank() },
                startUtcMillis = row.startUtcMillis,
                endUtcMillis = row.endUtcMillis,
                url = url
            )
        }
    }

    private data class ResolvedEpgMatch(
        val epgChannel: XmltvChannel?,
        val matchType: EpgMatchType,
        /** Source URL the match came from — null for NO_MATCH. */
        val epgUrl: String? = null
    )

    private data class ProgramKey(
        val channelId: String,
        val startUtcMillis: Long,
        val endUtcMillis: Long,
        val title: String
    )

    /**
     * One guide source's channels, and the two lookup shapes the matcher asks
     * for.
     *
     * `guideByDisplayName` is LAZY since 2026-12-07. It is the fuzzy path's
     * index - an entry per display-name variant of every guide channel, i.e.
     * tens of thousands of normalised strings on this source's 15,893 - and the
     * only caller that needs it is a channel whose id matched nothing. The
     * snapshot is built on the FIRST window read of every process (and after
     * every import), so that allocation used to sit on the guide's own entry
     * path for a shape most entries never reach. The paste that made it worth
     * naming is `guide.entry=20222ms`; [GuideEntryTrace]'s stage split says
     * whether the snapshot was the stage that owned it.
     *
     * `inner` (2026-12-07) because the index is built from the repository's own
     * `displayNames()` and `normalizeLookupKey`, and a nested class has no
     * receiver to call either through - the release build said so at the lazy
     * body twice. The alternative was lifting the name normaliser to a
     * file-level function, which is a wider change than a cache entry's
     * visibility; the snapshot's lifetime is already the repository's, since
     * the map that holds it is one of the repository's fields.
     */
    private inner class GuideSnapshot(
        val sourceUrl: String,
        val guideChannels: List<EpgChannelEntity>,
        val guideById: Map<String, EpgChannelEntity>
    ) {
        val guideByDisplayName: Map<String, EpgChannelEntity> by lazy {
            val byName = HashMap<String, EpgChannelEntity>(guideChannels.size * 2)
            guideChannels.forEach { guideChannel ->
                guideChannel.displayNames().forEach { displayName ->
                    byName.putIfAbsent(normalizeLookupKey(displayName), guideChannel)
                }
            }
            byName
        }
    }

    /**
     * Identity of a lineup query — everything that can change the emitted rows.
     * Hits are decided by structural equality, not by a hash, so a collision
     * can never hand back another window's programs.
     */
    private data class GuideQueryKey(
        val playlistUrl: String,
        val guideUrls: List<String>,
        val channelIds: List<String>,
        /** The channel fields the EPG matcher reads, so a rename misses the memo. */
        val channelIdentities: String,
        val windowStartBucket: Long,
        val windowEndBucket: Long,
        val limit: Int
    )

    private data class CachedGuideQuery(
        /** [GuideRevision.total] when these rows were read. */
        val revision: Long,
        val items: List<IptvChannelWithEpg>,
        val atUtcMillis: Long
    )

    /**
     * One grid window read's inputs (spec 2026-12-09, F1).
     *
     * The channel identity string is the same one [GuideQueryKey] carries and
     * for the same reason: the match pass reads tvgName/displayName, so a
     * rename that keeps the id must miss this window too. `epgUrls` are part of
     * the value, not the key, because the whole set of guides feeds one answer.
     */
    private data class GuideGridWindowKey(
        val playlistUrl: String,
        val guideUrls: List<String>,
        val channelIdentities: String,
        val windowStart: Long,
        val windowEnd: Long,
        val perChannelLimit: Int
    )

    /** A grid window answer plus the [GuideRevision]s it was read at. */
    private data class CachedGuideGridWindow(
        val revision: String,
        val answers: Map<String, List<EpgProgramRow>>
    )

    /** A guide snapshot plus the [GuideRevision] it was built from. */
    private data class CachedGuideSnapshot(
        val revision: Long,
        val snapshot: GuideSnapshot
    )

    companion object {
        /**
         * The one repository the app shares.
         *
         * A repository owns the memoized guide state ([guideSnapshots]): every
         * channel of a guide plus its two lookup maps, which on the playlists
         * this app is used with is the largest Java-heap structure in the
         * process. Both the guide screen and the in-player guide resolve
         * playlist channels against an imported guide, and the player is
         * launched FROM the guide screen - which stays composed underneath it -
         * so two instances meant two full copies of the SAME guide in memory at
         * once. That is why the in-player guide is the surface that loses data:
         * its own copy is built later, under a heap the guide screen's copy has
         * already filled, and a resolution that cannot finish leaves every
         * channel it needed reading "No guide data" while the guide screen -
         * whose snapshot is already built - is fully populated.
         *
         * One instance also means the player's resolution reuses the snapshot
         * the guide screen has already built, so the in-player guide's first
         * read is answered from memory instead of a second parse of the guide.
         */
        fun shared(context: Context): IptvRepository =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: IptvRepository(context.applicationContext)
                    .also { sharedInstance = it }
            }

        @Volatile
        private var sharedInstance: IptvRepository? = null

        private const val TAG = "IptvRepository"

        private const val CACHE_PAGE_SIZE = 500
        private const val CHANNEL_QUERY_BATCH_SIZE = 400
        private const val ALIAS_QUERY_BATCH_SIZE = 400
        private const val MAX_GUIDE_CHANNELS_PER_REQUEST = 80
        private const val BACKGROUND_MATCH_CHUNK_SIZE = 80
        private const val BACKGROUND_MATCH_WAIT_MS = 250L
        private const val BACKGROUND_MATCH_YIELD_MS = 25L
        // Batch G (fifth sweep, 2026-12-19): 200 channel ids per query. An
        // 18k-channel guide fill used to fan out ~750 queries at 24/query; at
        // 200/query it is ~90 (one query per 200 ids, still one per visible
        // grid request of 80). 200 ids + the query's other bindings stay well
        // below SQLITE_MAX_QUERY_VARIABLES (900). The batch row cap scales with
        // it so a full batch still keeps the same 12 programs per channel,
        // never silently truncating the lineup.
        private const val PROGRAM_QUERY_BATCH_SIZE = 200
        private const val PROGRAMS_PER_CHANNEL_TARGET = 12
        private const val MAX_PROGRAM_ROWS_PER_BATCH =
            PROGRAM_QUERY_BATCH_SIZE * PROGRAMS_PER_CHANNEL_TARGET
        private const val MAX_UPCOMING_PROGRAMS = 12

        // Program search needs at least this many characters: one letter
        // matches most of the guide and would block the query thread for no
        // useful result.
        private const val MIN_PROGRAM_SEARCH_LENGTH = 2

        /** Batch A5: FTS results stop this far past the query clock (14 days). */
        private const val FTS_FUTURE_WINDOW_MS = 14L * 24L * 60L * 60L * 1000L

        /** Bound on memoized lineup windows (the guide paginates 80 at a time). */
        /**
         * H5: hard cap on resident guide channel snapshots. The cache used to
         * be unbounded; a viewer with several EPG sources could keep every
         * parsed snapshot (~180 B/channel) resident for the session. Profile
         * switches already clear the map (clearProfileMemoryCaches), and this
         * bound keeps one profile's many sources honest too.
         */
        private const val MAX_CACHED_GUIDE_SNAPSHOTS = 4

        private const val MAX_CACHED_GUIDE_QUERIES = 8

        /**
         * Bound on memoized GRID windows. An entry reads the viewport plus a
         * lookahead; scrolling pages the window three hours at a time, so this
         * is a handful of screens, not a whole schedule.
         */
        private const val MAX_CACHED_GUIDE_GRID_WINDOWS = 8

        /** How long a memoized lineup may be reused before it is recomputed. */
        private const val GUIDE_QUERY_CACHE_TTL_MS = 60_000L


        private val importRequestMutex = Mutex()
        private val activeGuideImports =
            ConcurrentHashMap<String, CompletableDeferred<Result<GuideImportOutcome>>>()

        /**
         * The Job of whoever OWNS each active import, keyed like
         * [activeGuideImports].
         *
         * The deferred alone cannot stop an import: it only releases the
         * callers that joined it. The watchdog's retry has to end the attempt it
         * is displacing, or the two race over one staging key (see
         * [importGuide]).
         */
        private val activeImportJobs = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    }
}
