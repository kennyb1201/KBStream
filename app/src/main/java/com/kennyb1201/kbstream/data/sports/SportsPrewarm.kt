package com.kennyb1201.kbstream.data.sports

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kennyb1201.kbstream.data.iptv.FreeLineup
import com.kennyb1201.kbstream.data.iptv.GuideImportStamp
import com.kennyb1201.kbstream.data.iptv.GuideMatchQuery
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvRepository
import com.kennyb1201.kbstream.data.iptv.KidsLiveTvFilter
import com.kennyb1201.kbstream.data.iptv.PlaylistContentFingerprint
import com.kennyb1201.kbstream.data.iptv.XumoGuide
import com.kennyb1201.kbstream.data.iptv.epgProgramChannelKey
import com.kennyb1201.kbstream.data.iptv.playlistCallsignKeys
import com.kennyb1201.kbstream.data.iptv.playlistUrlsOf
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.update.PlaybackPresence
import dagger.hilt.android.qualifiers.ApplicationContext
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val SPORTS_PREWARM_PREFS = "iptv_prefs"
private const val SPORTS_PREWARM_KEY_PLAYLIST = "playlist_url"
private const val SPORTS_PREWARM_KEY_EXTRA_PLAYLISTS = "extra_playlist_urls"
private const val SPORTS_PREWARM_KEY_EPG = "epg_url"
private const val SPORTS_PREWARM_KEY_EXTRA_EPG = "extra_epg_urls"

/** Builds the profile's guide-source list exactly as the hub does (Xumo last). */
internal fun sportsEpgUrls(prefs: SharedPreferences): List<String> =
    buildList {
        listOf(SPORTS_PREWARM_KEY_EPG, SPORTS_PREWARM_KEY_EXTRA_EPG).forEach { key ->
            prefs.getString(key, "").orEmpty()
                .split('\n', ';')
                .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
                .forEach(::add)
        }
        if (prefs.getBoolean(FreeLineup.XUMO_EPG_APPLIED_KEY, false)) {
            add(XumoGuide.SOURCE_KEY)
        }
    }.distinct()

/** Stable kids/profile identity: a profile edit to the kids filter changes it. */
internal fun sportsProfileIdentity(
    profileId: String?,
    kidsMaxAge: Int?,
    kidsLockLiveTv: Boolean,
): String = "${profileId ?: "legacy"}|${kidsMaxAge ?: -1}|$kidsLockLiveTv"

/** The exact identity a warmed bundle is valid for. */
internal data class SportsWarmKey(
    val profileId: String,
    val profileIdentity: String,
    val playlistUrls: List<String>,
    val playlistContentFingerprint: String,
    val epgUrls: List<String>,
    val guideStamps: Map<String, String>,
)

internal fun sportsWarmKey(context: Context): SportsWarmKey? {
    val app = context.applicationContext
    val prefs = Prefs.file(app, ProfileStorage.prefsName(app, SPORTS_PREWARM_PREFS))
    val playlistUrls = playlistUrlsOf(
        playlistUrl = prefs.getString(SPORTS_PREWARM_KEY_PLAYLIST, ""),
        extraPlaylistUrls = prefs.getString(SPORTS_PREWARM_KEY_EXTRA_PLAYLISTS, ""),
    )
    if (playlistUrls.isEmpty()) return null
    val epgUrls = sportsEpgUrls(prefs)
    val profile = ProfileManager.activeProfile.value
    val profileId = profile?.id ?: ProfileStorage.activeProfileId(app) ?: "legacy"
    val lineupFingerprint = playlistUrls.sorted().joinToString("\n") { url ->
        "$url#${PlaylistContentFingerprint.read(app, url)}"
    }
    return SportsWarmKey(
        profileId = profileId,
        profileIdentity = sportsProfileIdentity(profileId, profile?.kidsMaxAge, profile?.kidsLockLiveTv == true),
        playlistUrls = playlistUrls,
        playlistContentFingerprint = digestLineup(lineupFingerprint),
        epgUrls = epgUrls,
        guideStamps = epgUrls.associateWith { url -> GuideImportStamp.of(app, url) },
    )
}

private fun digestLineup(raw: String): String =
    java.security.MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }

/** One warmed local bundle: lineup, guide index and the channel indexes. */
internal class SportsWarmBundle(
    val key: SportsWarmKey,
    val channels: List<IptvChannel>,
    val visibleChannels: List<IptvChannel>,
    val guideIndex: Map<String, IptvChannel>,
    val channelIndex: SportsChannelMatcher.ChannelIndex,
    val channelById: Map<String, IptvChannel>,
    val builtAtMs: Long,
) {
    fun isExpired(nowMs: Long): Boolean = nowMs - builtAtMs > SportsPrewarm.TTL_MS
}

/** The guide-index builder shared by the hub and the warmer. */
internal suspend fun buildSportsGuideIndex(
    iptv: IptvRepository,
    channels: List<IptvChannel>,
    epgUrls: List<String>,
    tag: String,
    playlistUrl: String = "",
): Map<String, IptvChannel> {
    if (epgUrls.isEmpty()) return emptyMap()
    val queries = ArrayList<GuideMatchQuery>(channels.size)
    channels.forEach { channel ->
        if (channel.tvgId.isNullOrBlank() &&
            channel.providerChannelId.isNullOrBlank() &&
            channel.tvgName.isNullOrBlank() &&
            channel.name.isBlank()
        ) {
            return@forEach
        }
        epgUrls.forEach { source ->
            queries += GuideMatchQuery(
                key = channel.id,
                epgUrl = source,
                idCandidates = listOf(channel.tvgId, channel.providerChannelId),
                nameCandidates = listOf(channel.tvgName, channel.displayName, channel.name),
                callsignCandidates = playlistCallsignKeys(channel).toList(),
            )
        }
    }
    if (queries.isEmpty()) return emptyMap()
    // Batch B1: reuse persisted PlaylistEpgMatch verdicts and negatives so a
    // cold guide-index build does not re-probe a channel the guide already
    // answered for this lineup.
    val resolved = if (playlistUrl.isNotBlank()) {
        iptv.resolveGuideChannelIdsCached(
            queries = queries,
            playlistUrl = playlistUrl,
            playlistChannelIds = channels.map { it.id }
        )
    } else {
        iptv.resolveGuideChannelIds(queries)
    }
    if (resolved.isEmpty()) return emptyMap()
    val byChannelId = channels.associateBy { it.id }
    val byGuideKey = LinkedHashMap<String, IptvChannel>(resolved.size)
    resolved.forEach { (channelId, guideId) ->
        val channel = byChannelId[channelId] ?: return@forEach
        byGuideKey.putIfAbsent(epgProgramChannelKey(guideId), channel)
    }
    Log.d(tag, "SPORTS GUIDE INDEX channels=${byGuideKey.size}")
    return byGuideKey
}

/**
 * App-scoped local warmer (spec 2026-12-22, Batch E).
 *
 * Holds at most one bundle and warms local data only: no network, no ESPN.
 * Triggered on Guide entry in the background after the guide has painted; the
 * hub adopts the bundle in init only on an exact key match.
 */
@Singleton
class SportsPrewarm @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var bundle: SportsWarmBundle? = null
    private var warming = false
    private var warmingKey: SportsWarmKey? = null
    private var warmJob: Job? = null
    private var generation = 0L

    /** Published on every finished build so a late hub entry can adopt it. */
    private val completedBundles = MutableStateFlow<SportsWarmBundle?>(null)

    init {
        active = WeakReference(this)
    }

    /**
     * Starts a local warm if every gate allows one, or joins the warm already
     * running for the same key (Batch B3). A request for a DIFFERENT key
     * cancels the stale build instead of queueing a duplicate one behind it.
     */
    fun warmInBackground() {
        val app = context.applicationContext
        // Gates: a playlist, at least one enabled league, no active playback,
        // and not a low-RAM device. No warm on a device that cannot afford one.
        if (PlaybackPresence.isActive) return
        if (AppPreferences.getSportsEnabledLeagues(app).isEmpty()) return
        if (isLowRam(app)) return
        val key = sportsWarmKey(app) ?: return
        val now = System.currentTimeMillis()
        var startedGeneration = 0L
        synchronized(lock) {
            val current = bundle
            if (current != null && current.key == key && !current.isExpired(now)) return
            // Hub entry joins the in-flight warm instead of starting a second.
            if (warming && warmingKey == key) return
            if (warming) {
                warmJob?.cancel()
                warmJob = null
                generation++
            }
            bundle = null
            warming = true
            warmingKey = key
            startedGeneration = generation
        }
        val job = scope.launch {
            try {
                val built = runCatchingCancellable { buildBundle(app, key) }.getOrNull()
                if (built != null && sportsWarmKey(app) == key) {
                    synchronized(lock) {
                        if (generation == startedGeneration) {
                            bundle = built
                            completedBundles.value = built
                        }
                    }
                }
            } finally {
                synchronized(lock) {
                    if (warmingKey == key && generation == startedGeneration) {
                        warming = false
                        warmingKey = null
                        warmJob = null
                    }
                }
            }
        }
        synchronized(lock) {
            if (warmingKey == key && generation == startedGeneration) warmJob = job
        }
    }

    /**
     * Batch B3: waits for the in-flight (or just-finished) warm matching
     * [expectedKey] so a hub entered mid-warm adopts the bundle when it lands.
     * Consumes the one bundle on delivery, like [take].
     */
    internal suspend fun awaitBundle(
        expectedKey: SportsWarmKey,
        timeoutMs: Long = LATE_ADOPT_WAIT_MS,
    ): SportsWarmBundle? {
        val found = withTimeoutOrNull(timeoutMs) {
            completedBundles.filterNotNull().firstOrNull { candidate ->
                candidate.key == expectedKey && !candidate.isExpired(System.currentTimeMillis())
            }
        } ?: return null
        synchronized(lock) {
            if (bundle === found) bundle = null
        }
        return found.takeIf { !it.isExpired(System.currentTimeMillis()) }
    }

    /** Adopts and consumes the bundle only on an exact identity match. */
    internal fun take(expectedKey: SportsWarmKey, nowMs: Long = System.currentTimeMillis()): SportsWarmBundle? {
        synchronized(lock) {
            val current = bundle ?: return null
            bundle = null
            if (current.key != expectedKey || current.isExpired(nowMs)) return null
            return current
        }
    }

    /** Drops the one bundle and discards any warm already in flight. */
    fun evict() {
        synchronized(lock) {
            generation++
            bundle = null
            warmJob?.cancel()
            warmJob = null
            warming = false
            warmingKey = null
            completedBundles.value = null
        }
    }

    private suspend fun buildBundle(app: Context, key: SportsWarmKey): SportsWarmBundle? {
        val prefs = Prefs.file(app, ProfileStorage.prefsName(app, SPORTS_PREWARM_PREFS))
        val entries = playlistUrlsOf(
            playlistUrl = prefs.getString(SPORTS_PREWARM_KEY_PLAYLIST, ""),
            extraPlaylistUrls = prefs.getString(SPORTS_PREWARM_KEY_EXTRA_PLAYLISTS, ""),
        )
        if (entries.isEmpty()) return null
        val iptv = IptvRepository.shared(app)
        val loaded = entries.mapNotNull { url ->
            val playlist = runCatchingCancellable { iptv.loadCachedPlaylist(url) }.getOrNull()
                ?: return@mapNotNull null
            url to playlist
        }
        if (loaded.isEmpty()) return null
        val primaryUrl = prefs.getString(SPORTS_PREWARM_KEY_PLAYLIST, "").orEmpty()
            .substringBefore('|').trim()
        val merged = ArrayList<IptvChannel>()
        loaded.forEach { (url, playlist) ->
            if (primaryUrl.isNotEmpty() && url.equals(primaryUrl, ignoreCase = true)) {
                merged += playlist.channels
            } else {
                val ns = (url.hashCode().toUInt() and 0xFFFFFFu).toString(16)
                merged += playlist.channels.map { channel ->
                    if (channel.id.isBlank()) channel else channel.copy(id = "x$ns:${channel.id}")
                }
            }
        }
        val channels = merged.distinctBy { it.id }
        if (channels.isEmpty()) return null
        val visible = KidsLiveTvFilter.visible(channels)
        val guideIndex = runCatchingCancellable {
            buildSportsGuideIndex(iptv, visible, key.epgUrls, TAG, primaryUrl)
        }.getOrDefault(emptyMap())
        return SportsWarmBundle(
            key = key,
            channels = channels,
            visibleChannels = visible,
            guideIndex = guideIndex,
            channelIndex = SportsChannelMatcher.ChannelIndex.of(visible),
            channelById = visible.associateBy { it.id },
            builtAtMs = System.currentTimeMillis(),
        )
    }

    private fun isLowRam(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isLowRamDevice == true
    }.getOrDefault(false)

    companion object {
        private const val TAG = "SPORTS_PREWARM"

        /** One bundle TTL: stale warm data is never adopted. */
        const val TTL_MS = 30L * 60L * 1000L

        /** Batch B3: how long a late hub entry waits for an in-flight warm. */
        const val LATE_ADOPT_WAIT_MS = 20_000L

        @Volatile
        private var active: WeakReference<SportsPrewarm>? = null

        /** Process-pressure hook from MainApplication.onTrimMemory. */
        fun onTrimMemory() {
            active?.get()?.evict()
        }
    }
}
