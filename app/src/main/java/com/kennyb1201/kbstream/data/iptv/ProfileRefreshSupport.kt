package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.iptv.db.CachedPlaylistChannelEntity
import com.kennyb1201.kbstream.data.iptv.db.IptvDatabase
import com.kennyb1201.kbstream.data.iptv.db.IptvDao
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.work.WorkPolicies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Batch H1/H2: profile-targeted background refresh.
 *
 * The existing worker owns the active profile's full guide pipeline. This
 * support refreshes any OTHER profile's playlist and guide sources into that
 * profile's own database and prefs, so an adult profile keeps its guide fresh
 * while a kids profile is the one on screen overnight. Nothing here touches the
 * active profile's database instance or its prefs.
 */
internal data class ProfileRefreshOutcome(
    val playlistsFresh: Int = 0,
    val playlistsNotModified: Int = 0,
    val playlistsFailed: Int = 0,
    val guidesLanded: Int = 0,
    val guidesSkipped: Int = 0,
    val guidesFailed: Int = 0
)

internal object ProfileRefreshSupport {

    private const val TAG = "ProfileRefresh"
    private const val KEY_PLAYLIST = "playlist_url"
    private const val KEY_EXTRA_PLAYLISTS = "extra_playlist_urls"
    private const val KEY_EPG_URL = "epg_url"
    private const val KEY_EXTRA_EPG_URLS = "extra_epg_urls"
    private const val KEY_EPG_UPDATED_AT = "epg_updated_at"
    private const val KEY_EPG_ATTEMPT_AT = "epg_attempt_at"
    private const val KEY_EPG_REFRESH_FAILING = "epg_refresh_failing"
    private const val KEY_EPG_EMPTY_RUNS = "epg_empty_runs"
    private const val CACHE_PAGE_SIZE = 500

    /** Refreshes every playlist source owned by [profileId]. */
    suspend fun refreshPlaylists(
        context: Context,
        profileId: String,
        nowMs: Long = System.currentTimeMillis()
    ): ProfileRefreshOutcome {
        val prefs = GuideFiles.prefsFor(context, profileId)
        val urls = GuideFiles.playlistUrls(context, profileId).filterNot {
            IptvLocalImportRules.isPlaylistKey(it)
        }
        if (urls.isEmpty()) return ProfileRefreshOutcome()
        prefs.edit().putLong(PlaylistRefreshStore.KEY_PLAYLIST_ATTEMPT_AT, nowMs).apply()

        var fresh = 0
        var notModified = 0
        var failed = 0
        runCatchingCancellable {
            IptvDatabase.withProfileDatabase(context, profileId) { db ->
                val dao = db.iptvDao()
                val client = IptvHttpClient.create()
                urls.forEach { rawUrl ->
                    val url = rawUrl.trim()
                    if (url.isEmpty()) return@forEach
                    val sourceStarted = System.currentTimeMillis()
                    try {
                        val validators = PlaylistCacheHeaders.get(context, url, profileId)
                        val cachedCount = dao.countCachedPlaylistChannels(url)
                        val first = fetchPlaylist(context, profileId, client, url, validators)
                        if (first is IptvHttpClient.PlaylistFetch.NotModified && cachedCount > 0) {
                            // B3: a 304 has no body to parse; restore persisted
                            // provider caps so the gate does not drop to cap 1.
                            LiveStreamCapStore.attach(context)
                            LiveStreamCapStore.restoreInto(LiveStreamConnectionGate.shared)
                            notModified++
                            PlaylistRefreshStore.record(
                                context, url, nowMs, "not-modified", cachedCount, 0L, profileId
                            )
                            return@forEach
                        }
                        val fetch = if (first is IptvHttpClient.PlaylistFetch.NotModified) {
                            fetchPlaylist(context, profileId, client, url, null)
                        } else {
                            first
                        }
                        if (fetch !is IptvHttpClient.PlaylistFetch.Streamed) return@forEach
                        val parsed = fetch.value
                        if (!parsed.sawMarker) error("playlist response missing M3U marker")
                        PlaylistCacheHeaders.put(
                            context, url, fetch.etag, fetch.lastModified, profileId
                        )
                        val playlist = if (url.equals(FreeLineup.PLAYLIST_URL, ignoreCase = true)) {
                            parsed.playlist.copy(
                                channels = parsed.playlist.channels.filter(FreeLineup::isUsChannel)
                            )
                        } else {
                            parsed.playlist
                        }
                        if (PlaylistShrinkGuard.shouldKeepCached(cachedCount, playlist.channels.size)) {
                            // A guarded body must not lower a good provider cap:
                            // keep the persisted/cached caps restored instead.
                            LiveStreamCapStore.attach(context)
                            LiveStreamCapStore.restoreInto(LiveStreamConnectionGate.shared)
                            PlaylistRefreshStore.record(
                                context,
                                url,
                                nowMs,
                                "guarded",
                                cachedCount,
                                parsed.bytesRead,
                                profileId
                            )
                            return@forEach
                        }
                        // Only an accepted lineup registers/persists its caps; a
                        // fresh parse may raise a provider cap from a stale low one.
                        playlist.registerProviderLimits(context)
                        dao.replaceCachedPlaylistChannels(
                            playlistUrl = url,
                            channels = playlist.channels.mapIndexed { index, channel ->
                                channel.toCachedEntity(url, index)
                            }
                        )
                        PlaylistContentFingerprint.record(context, url, playlist.channels, profileId)
                        fresh++
                        PlaylistRefreshStore.record(
                            context,
                            url,
                            nowMs,
                            "fresh",
                            playlist.channels.size,
                            parsed.bytesRead,
                            profileId
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        failed++
                        PlaylistRefreshStore.record(
                            context,
                            url,
                            nowMs,
                            "failed",
                            0,
                            System.currentTimeMillis() - sourceStarted,
                            profileId
                        )
                        Log.w(
                            TAG,
                            "PLAYLIST REFRESH FAILED source=${Redaction.url(url)} " +
                                "reason=${error.javaClass.simpleName}"
                        )
                    }
                }
            }
        }.onFailure { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "PLAYLIST REFRESH PROFILE FAILED reason=${error.javaClass.simpleName}")
            failed += urls.size
        }
        if (fresh + notModified > 0) {
            prefs.edit().putLong(PlaylistRefreshStore.KEY_PLAYLIST_UPDATED_AT, nowMs).apply()
        }
        return ProfileRefreshOutcome(
            playlistsFresh = fresh,
            playlistsNotModified = notModified,
            playlistsFailed = failed
        )
    }

    private data class ParsedPlaylist(
        val playlist: IptvPlaylist,
        val sawMarker: Boolean,
        val bytesRead: Long
    )

    private suspend fun fetchPlaylist(
        context: Context,
        profileId: String,
        client: okhttp3.OkHttpClient,
        url: String,
        validators: GuideCacheValidators?
    ): IptvHttpClient.PlaylistFetch<ParsedPlaylist> {
        var bytesRead = 0L
        val parser = M3uParser()
        val fetch = IptvHttpClient.streamPlaylistConditionalWithRetry(
            client = client,
            url = url,
            validators = validators,
            onBytesRead = { bytesRead = it }
        ) { stream ->
            parser.parse(
                input = stream,
                sourceUrl = url,
                playlistName = null
            )
        }
        return when (fetch) {
            is IptvHttpClient.PlaylistFetch.NotModified -> fetch
            is IptvHttpClient.PlaylistFetch.Streamed -> {
                IptvHttpClient.PlaylistFetch.Streamed(
                    value = ParsedPlaylist(fetch.value, parser.sawM3uMarker, bytesRead),
                    etag = fetch.etag,
                    lastModified = fetch.lastModified,
                    finalUrl = fetch.finalUrl
                )
            }
        }
    }

    /** Refreshes every guide source owned by [profileId]. */
    suspend fun refreshGuides(
        context: Context,
        profileId: String,
        nowMs: Long = System.currentTimeMillis()
    ): ProfileRefreshOutcome {
        val prefs = GuideFiles.prefsFor(context, profileId)
        val urls = buildList {
            addAll(GuideFiles.guideUrls(context, profileId))
            if (GuideFiles.xumoApplied(context, profileId)) add(XumoGuide.SOURCE_KEY)
        }.map(String::trim).filter(String::isNotEmpty).distinct()
        if (urls.isEmpty()) return ProfileRefreshOutcome()
        prefs.edit().putLong(KEY_EPG_ATTEMPT_AT, nowMs).apply()

        val stampedAtStart = GuideSourceStamps.read(prefs)
        var landed = 0
        var skipped = 0
        var failed = 0
        val dbName = GuideFiles.expectedNameByProfile(context)[profileId]
            ?: GuideFiles.activeName(context)
        runCatchingCancellable {
            IptvDatabase.withProfileDatabase(context, profileId) { db ->
                val dao = db.iptvDao()
                val client = IptvHttpClient.create()
                val matchKeys = playlistMatchKeysForProfile(context, profileId, dao)
                val importer = XmltvImporter(
                    daoProvider = { dao },
                    playlistMatchKeys = matchKeys,
                    usableSpaceBytes = {
                        context.getDatabasePath(dbName).parentFile?.usableSpace
                    },
                    dbSizeBytes = { guideDbBytes(context, dbName) }
                )
                urls.forEach { url ->
                    if (WorkPolicies.epgSourceAlreadyLanded(stampedAtStart[url] ?: 0L, nowMs)) {
                        skipped++
                        return@forEach
                    }
                    val imported = withTimeoutOrNull(WorkPolicies.GUIDE_SOURCE_BUDGET_MS) {
                        refreshOneGuide(
                            context = context,
                            profileId = profileId,
                            url = url,
                            importer = importer,
                            client = client,
                            dao = dao
                        )
                    }
                    when (imported) {
                        true -> {
                            landed++
                            val stamps = GuideSourceStamps.recordSuccess(prefs, url, nowMs)
                            prefs.edit()
                                .putLong(KEY_EPG_UPDATED_AT, GuideSourceStamps.oldest(stamps, urls))
                                .apply()
                        }
                        false -> skipped++
                        null -> failed++
                    }
                }
            }
        }.onFailure { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "GUIDE REFRESH PROFILE FAILED reason=${error.javaClass.simpleName}")
            failed += urls.size
        }
        val emptyRuns = if (landed > 0) 0 else prefs.getInt(KEY_EPG_EMPTY_RUNS, 0) + 1
        prefs.edit()
            .putInt(KEY_EPG_EMPTY_RUNS, emptyRuns)
            .putBoolean(KEY_EPG_REFRESH_FAILING, landed == 0 && failed > 0)
            .apply()
        return ProfileRefreshOutcome(
            guidesLanded = landed,
            guidesSkipped = skipped,
            guidesFailed = failed
        )
    }

    /** Returns true when this source landed new guide rows, false when it was unchanged/refused. */
    private suspend fun refreshOneGuide(
        context: Context,
        profileId: String,
        url: String,
        importer: XmltvImporter,
        client: okhttp3.OkHttpClient,
        dao: IptvDao
    ): Boolean {
        if (IptvLocalImportRules.isGuideKey(url)) return false
        val windowStartMs = System.currentTimeMillis() - EpgWindow.PAST_MS
        val windowEndMs = System.currentTimeMillis() + EpgWindow.FUTURE_MS
        if (url == XumoGuide.SOURCE_KEY) {
            val translator = XumoEpgTranslator { pageUrl ->
                IptvHttpClient.fetchTextWithRetry(client, pageUrl)
            }
            val stats = translator.fetch(windowStartMs, windowEndMs).use { stream ->
                importer.import(url, stream, windowStartMs, windowEndMs)
            }
            return stats.keptPrograms > 0 && !stats.keptLiveByGuard
        }
        val validators = GuideCacheHeaders.get(context, url, profileId)
        val fetch = IptvHttpClient.streamXmltvWithRetry(client, url, validators) { stream, responseValidators ->
            val stats = importer.import(url, stream, windowStartMs, windowEndMs)
            responseValidators to stats
        }
        return when (fetch) {
            is IptvHttpClient.XmltvFetch.NotModified -> {
                val hasRows = runCatching {
                    dao.countProgramsForSourceInWindow(
                        url,
                        windowStartMs - EpgWindow.PAST_MS,
                        windowEndMs
                    ) > 0
                }.getOrDefault(false)
                if (hasRows) {
                    false
                } else {
                    // A 304 over an empty guide must not suppress the import.
                    val forced = IptvHttpClient.streamXmltvWithRetry(client, url, null) { stream, _ ->
                        importer.import(url, stream, windowStartMs, windowEndMs)
                    }
                    if (forced is IptvHttpClient.XmltvFetch.Streamed) {
                        GuideCacheHeaders.put(
                            context, url, forced.etag, forced.lastModified, profileId
                        )
                        forced.value.keptPrograms > 0 && !forced.value.keptLiveByGuard
                    } else {
                        false
                    }
                }
            }
            is IptvHttpClient.XmltvFetch.Streamed -> {
                GuideCacheHeaders.put(context, url, fetch.etag, fetch.lastModified, profileId)
                val stats = fetch.value.second
                stats.keptPrograms > 0 && !stats.keptLiveByGuard
            }
        }
    }

    private suspend fun playlistMatchKeysForProfile(
        context: Context,
        profileId: String,
        dao: IptvDao
    ): Set<String> {
        val prefs = GuideFiles.prefsFor(context, profileId)
        val playlistUrls = playlistUrlsOf(
            playlistUrl = prefs.getString(KEY_PLAYLIST, ""),
            extraPlaylistUrls = prefs.getString(KEY_EXTRA_PLAYLISTS, "")
        )
        val keys = HashSet<String>()
        playlistUrls.forEach { playlistUrl ->
            var offset = 0
            while (true) {
                val page = dao.getCachedPlaylistChannelPage(playlistUrl, CACHE_PAGE_SIZE, offset)
                if (page.isEmpty()) break
                val channels = page
                    .filter { IptvUrlPolicy.allowsStreamUrl(it.streamUrl) }
                    .map { row ->
                        IptvChannel(
                            id = row.id,
                            name = row.name,
                            displayName = row.displayName,
                            streamUrl = row.streamUrl,
                            groupTitle = row.groupTitle,
                            logoUrl = row.logoUrl,
                            tvgId = row.tvgId,
                            tvgName = row.tvgName,
                            tvgChno = row.tvgChno,
                            catchup = row.catchup,
                            catchupDays = row.catchupDays,
                            catchupSource = row.catchupSource,
                            providerChannelId = row.providerChannelId
                        )
                    }
                keys.addAll(playlistEpgMatchKeys(channels))
                offset += page.size
                if (page.size < CACHE_PAGE_SIZE) break
            }
        }
        return keys
    }

    private fun IptvChannel.toCachedEntity(
        playlistUrl: String,
        position: Int
    ): CachedPlaylistChannelEntity = CachedPlaylistChannelEntity(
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

    private fun guideDbBytes(context: Context, dbName: String): Long {
        val file = context.getDatabasePath(dbName)
        return listOf(
            file,
            java.io.File(file.path + "-wal"),
            java.io.File(file.path + "-shm")
        ).sumOf { if (it.exists()) it.length() else 0L }
    }
}
