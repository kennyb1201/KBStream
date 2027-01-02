package com.kennyb1201.kbstream.data.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.kennyb1201.kbstream.data.addon.AddonRepository
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.debrid.TorBoxResolve
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import com.kennyb1201.kbstream.data.network.PlaybackSocketTuning
import okhttp3.OkHttpClient

private const val TAG = "HEAD_START"

/**
 * One add-on's warmed answer, kept with the URL it came from (2026-12-06).
 *
 * [baseUrl] is the only handle the head start has on "which add-on do I tell"
 * when the link it probed turns out to be dead: the prewarm already removed the
 * manifest suffix to build the request, and the invalidate call needs exactly
 * that back.
 */
internal data class WarmLanding(
    val baseUrl: String,
    val streams: List<Stream>
)

/**
 * Reads the opening of the next episode into the player's cache during the
 * credits (2026-12-06, the optional preload, second half).
 *
 * [com.kennyb1201.kbstream.ui.player.NextSourcePrewarm] already resolves the
 * next episode's sources before the handoff, which takes the add-on round trips
 * off the critical path. What is left on that path is the first read from the
 * source itself: connect, request, fill the decoder. On a slow host that is a
 * second of black screen after the new session's `prepare()`.
 *
 * This closes most of that gap by writing the first [HeadStartRules.TARGET_BYTES]
 * of the stream into the same [StreamDiskCache] the next ExoPlayer session reads
 * through (see `createPlayer`'s `CacheDataSource`): the handoff re-resolves from
 * the warmed add-on entry, gets the same URL, and the first read is a disk hit.
 *
 * Deliberately narrow. The byte read is ExoPlayer's cache, so a session that
 * will play on MPV gains nothing from it; the entry must be a candidate
 * ([HeadStartRules.isCandidate]) - a direct file, or a torrent row the debrid
 * layer can serve from cache (a plan is never spent: see below); one candidate
 * is read, not a list, because the disk budget belongs to the read-ahead the
 * current episode is still using. A failure - dead link, timeout, a host that
 * throttles - is not an error state: the handoff falls back to the network as it
 * always did, and a dead link additionally drops the warmed answer so the
 * handoff resolves it fresh instead of reusing it.
 *
 * The debrid half (2026-12-06) is cached-only and engine-independent. It asks
 * `TorBoxResolve.playableStream` for the row the handoff is about to play, which
 * answers null for any hash the account's cache does not hold, so nothing is
 * added, downloaded or queued and no active slot is taken - TorBox does not
 * count cached items against slots. The link it mints is then handed to the
 * handoff's own resolve through that resolver's memo, so the two share one
 * `requestdl` instead of spending two. For MPV (and an external player) that
 * memo IS the whole gain, and it is kept without reading a byte.
 */
internal object NextEpisodeHeadStart {

    /**
     * Starts the head start for [landings], returning true when bytes were
     * cached.
     *
     * [episode] is the (season, episode) the warmed list belongs to, so the
     * candidate is chosen with the same episode rule the picker uses. Every
     * failure is either a silent no-op (nothing to read, wrong engine) or a
     * dead-link invalidation; the one exception is cancellation, which is the
     * caller leaving and must propagate.
     *
     * Two routes, one candidate: a direct HTTP file is read into the player's
     * cache, and a torrent row is resolved CACHED-ONLY so the handoff reuses the
     * link (2026-12-06). The second route is what covers a debrid library, and
     * it is deliberately cached-only: uncached hashes are left to the handoff,
     * so the head start never adds a torrent, starts a download or takes one of
     * a TorBox plan's active slots (those do not count cached items).
     */
    suspend fun start(
        context: Context,
        landings: List<WarmLanding>,
        episode: Pair<Int, Int>?,
        contentType: String,
        streamId: String,
        repository: AddonRepository,
        request: TorBoxResolve.TorBoxRequest? = null
    ): Boolean {
        if (landings.isEmpty()) return false
        // The read-ahead cache is the ExoPlayer engine's; a session that will be
        // played by MPV or an external app would pay the bytes and use none.
        // The DEBRID half is not: minting the next episode's cached link is what
        // the handoff reuses whichever engine plays it (see the memo in
        // TorBoxResolve), so that branch still runs for MPV.
        val engine = runCatching { AppPreferences.getPlayerEngine(context) }
            .getOrDefault(AppPreferences.PLAYER_ENGINE_EXO)
        val fillBytes =
            engine == AppPreferences.PLAYER_ENGINE_EXO ||
                engine == AppPreferences.PLAYER_ENGINE_EXO_ONLY

        // Off the main thread, like every other rank pass in the app: a list of
        // a few hundred sources is string work that has no business running on
        // the thread the credits card is drawing on.
        val ranked = runCatching {
            withContext(Dispatchers.Default) {
                StreamRanker.rank(
                    streams = landings.flatMap { it.streams },
                    episode = episode,
                    preferredLanguage = AppLanguage.preferredContentLanguage(context)
                )
            }
        }.getOrElse { return false }
        // The ranker's own first choice, so the cache is filled for the stream
        // the handoff is about to auto-play rather than a guess beside it. A
        // torrent row counts here: the debrid half prepares exactly that row.
        val candidate = ranked.firstOrNull {
            HeadStartRules.isCandidate(it.url, it.infoHash)
        } ?: return false
        val direct = HeadStartRules.isDirectFile(candidate.url, candidate.infoHash)
        if (direct && !fillBytes) return false

        // CACHED-ONLY, by the resolver's own contract: a hash the account's
        // cache does not hold answers null here and is left to the handoff, so
        // nothing is downloaded, queued or given an active slot on the viewer's
        // behalf. What this spends is the one link request the handoff would
        // have spent seconds later, and the resolver's memo hands that link to
        // the handoff instead of minting a second one.
        val prepared = if (direct) {
            candidate
        } else {
            // C2: kids profiles never register torrents. Setting OFF stays
            // read-only: an owned row can still be read (approvedCreate=false),
            // but this background head start never creates on the viewer's
            // behalf when the setting is off.
            if (TorBoxResolve.isKidsProfile(context)) return false
            val allowCreate = com.kennyb1201.kbstream.data.settings.AppPreferences
                .getTorboxResolveCreate(context)
            // Cancellable, not plain runCatching: leaving the player must end
            // this resolve rather than swallow the cancel and keep a request
            // alive for a screen nobody is looking at.
            runCatchingCancellable {
                TorBoxResolve.playableStream(
                    context,
                    candidate,
                    request,
                    approvedCreate = allowCreate
                )
            }.getOrNull() ?: return false
        }
        if (!direct && !fillBytes) {
            Log.i(TAG, "debrid link prepared; this engine has no cache to pre-read")
            return true
        }
        val url = prepared.url ?: return false

        val bytes = fill(context, url, prepared.headers ?: emptyMap())
        if (bytes >= HeadStartRules.DEAD_LINK_FLOOR_BYTES) {
            Log.i(TAG, "cached ${bytes / 1024} KB of the next episode")
            return true
        }

        // Nothing at all came back: the link is dead or gone. Drop that add-on's
        // answer so the handoff asks it again instead of reusing it, and drop a
        // minted debrid link for the same reason - the handoff would otherwise
        // hit the memo and play the corpse.
        if (!direct) TorBoxResolve.forgetLink(context, candidate, request)
        val owner = landings.firstOrNull { landing -> landing.streams.contains(candidate) }
        if (owner != null) {
            Log.i(TAG, "next-episode link unreadable; re-resolving ${owner.baseUrl}")
            runCatching { repository.invalidateStreams(owner.baseUrl, contentType, streamId) }
        }
        return false
    }

    /** Thrown from the progress listener to stop at the byte or time budget. */
    private class BudgetReached : Exception()

    /** Matches the player's own generous connect ceiling (see `createPlayer`). */
    private const val CONNECT_TIMEOUT_MS = 30_000L

    /** A stalled read ends as a partial fill, not as a hang. */
    private const val READ_TIMEOUT_MS = 15_000L

    private suspend fun fill(
        context: Context,
        url: String,
        headers: Map<String, String>
    ): Long = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        // cache() is blocking, so cancellation has to be noticed from inside it:
        // the progress listener is the only place this read can look at its own
        // job. Leaving the player must stop the read within one buffer, not at
        // the wall clock.
        val job = currentCoroutineContext()[Job]
        var cached = 0L
        var source: CacheDataSource? = null
        try {
            // The same shape the player's source has (OkHttp, the stream's own
            // headers, the resolved agent), because a provider that gates on
            // User-Agent or Referer must answer this request the way it will
            // answer the session's.
            val upstream = OkHttpDataSource.Factory(
                OkHttpClient.Builder()
                    // A head start reads the real stream ahead of the player, so
                    // it wants the playback receive window too (spec
                    // 2026-12-08, F1).
                    .socketFactory(PlaybackSocketTuning.socketFactory)
                    .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .build()
            )
                .setUserAgent(StreamUserAgent.resolve(headers))
                .setDefaultRequestProperties(headers)
            source = CacheDataSource.Factory()
                .setCache(StreamDiskCache.get(context))
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource() as CacheDataSource
            val spec = DataSpec.Builder()
                .setUri(Uri.parse(url))
                .setLength(HeadStartRules.TARGET_BYTES)
                .build()
            CacheWriter(source, spec, null) { _, bytesCached, _ ->
                cached = bytesCached
                if (job?.isActive == false ||
                    bytesCached >= HeadStartRules.TARGET_BYTES ||
                    System.currentTimeMillis() - startedAt > HeadStartRules.WALL_CLOCK_MS
                ) {
                    throw BudgetReached()
                }
            }.cache()
        } catch (e: BudgetReached) {
            // The budget is the design, not a failure: keep what was written.
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A dead link, a timeout or a host that refuses the range: the
            // handoff does what it did before this existed.
            Log.i(TAG, "head start stopped: ${e.javaClass.simpleName}")
        } finally {
            runCatching { source?.close() }
        }
        cached
    }
}
