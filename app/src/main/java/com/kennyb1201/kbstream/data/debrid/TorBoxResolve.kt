package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.network.awaitResponse
import com.kennyb1201.kbstream.data.reporting.ResolveStory
import com.kennyb1201.kbstream.data.reporting.TorBoxFunnel
import com.kennyb1201.kbstream.data.reporting.TorBoxTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import com.kennyb1201.kbstream.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MultipartBody
import okhttp3.Request

/**
 * Turns a cached infohash source into a link the player can open.
 *
 * A debrid-first add-on (or a plain Torrentio row) hands over a torrent hash and
 * expects the viewer's own account to serve it. This app has no torrent engine,
 * so such a row used to be both unplayable AND unbadged - it sank to the bottom
 * of the ranked list and the picker's player-side SOURCES list dropped it. The
 * Cached chip ([TorBoxCachedBadges]) marked it, which made the dead end worse:
 * the one row labelled "this will start instantly" was the one that did nothing
 * when pressed.
 *
 * This closes that gap for the rows TorBox already holds: creating (or reusing)
 * the torrent in the account and asking for its CDN link is the whole job, and
 * the resulting URL starts in well under a second - exactly the stall the ranker
 * and the chip were built around.
 *
 * Three deliberate limits:
 *
 *  - **Cached rows only.** The hash must already be in the account's cache,
 *    which is the same answer [TorBoxClient.checkCached] gives the badge pass,
 *    so pressing a chipped row costs one more request rather than a download
 *    that may never finish.
 *  - **One resolution per play.** Nothing is resolved while browsing: creating
 *    a torrent is a write to the viewer's cloud, and doing it for every row of
 *    every list would fill their account with files they never watched. Round 2
 *    adds a pre-mint that starts during the collection grace, and the single
 *    flight below keeps it to ONE resolve: the walk joins the run instead of
 *    asking twice, and a completed run is answered from the link memo.
 *  - **Adding is opt-in.** A torrent that is not in the account yet is only
 *    added when the viewer switched that on ("Add missing torrents on play",
 *    off by default - see [AppPreferences.getTorboxResolveCreate]). Switched
 *    off, this plays only what the account already holds and every other hash
 *    row keeps today's behaviour, because an app must not put files in
 *    someone's paid account on its own initiative.
 *  - **Fail soft.** Any failure (no key, no hash, not cached, HTTP error, no
 *    file to pick) answers null and the picker behaves exactly as it did before
 *    this existed. The reason goes to [TorBoxTrace] so the diagnostics report
 *    can say which of those it was.
 *
 * Everything that can be decided without the network is a pure function here
 * ([isUnresolved], [normalizedHash], [pickFile], the parsers) so it is unit
 * tested; the calls themselves are the thin part.
 */
internal object TorBoxResolve {

    private const val TAG = "TORBOX"

    private const val MYLIST_URL = "https://api.torbox.app/v1/api/torrents/mylist"
    private const val CREATE_URL = "https://api.torbox.app/v1/api/torrents/createtorrent"
    private const val REQUEST_DL_URL = "https://api.torbox.app/v1/api/torrents/requestdl"
    private const val WEB_REQUEST_DL_URL = "https://api.torbox.app/v1/api/webdl/requestdl"

    /** A hash shorter than this cannot be a torrent infohash. */
    private const val MIN_HASH_LENGTH = 32

    /** TorBox's answer for a torrent the account already holds (spec F2). */
    private const val DUPLICATE_CODE = "DUPLICATE_ITEM"

    /**
     * How long a minted link is handed to a second caller.
     *
     * The only second caller is the handoff that follows a next-episode
     * preload within seconds (see `NextEpisodeHeadStart`), and TorBox links live
     * hours, so a short window costs nothing and cannot hand out a link that sat
     * around long enough to die.
     */
    private const val LINK_TTL_MS = 30 * 60_000L

    /** Ceiling on the link memo. One entry per preloaded episode is a handful. */
    private const val MAX_LINKS = 16

    private val client by lazy {
        BaseHttpClient.derived {
            connectTimeout(10, TimeUnit.SECONDS)
            readTimeout(20, TimeUnit.SECONDS)
            // A wall-clock ceiling on the whole call: this runs on the way to the
            // player, so a hung connection must not hold the tap open.
            callTimeout(25, TimeUnit.SECONDS)
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** One file inside a torrent, as `mylist` describes it. */
    data class TorrentFile(val id: Int, val name: String, val size: Long)

    /** A torrent in the account, with the files a play can choose from. */
    data class Torrent(val id: Long, val files: List<TorrentFile>)

    /**
     * The link minted for a hash, with the file it was minted for.
     *
     * [fileIdx] is kept so a caller that names no file still matches (it would
     * be given the same `pickFile` answer), while a caller naming a DIFFERENT
     * file is not handed an episode it did not ask for. [profile] keeps one
     * profile's minted link out of another's session: the TorBox key is per
     * profile, so the link minted with it must be too.
     */
    private class LinkAt(
        val url: String,
        val fileIdx: Int?,
        val profile: String?,
        val atMs: Long,
        /** Whether a collection pre-mint produced it (spec F1/F4). */
        val premint: Boolean = false
    )

    /**
     * hash -> link, so the next-episode preload and the handoff that follows it
     * spend ONE `requestdl` between them instead of two.
     *
     * This is what makes the debrid half of the head start a MOVE of the
     * resolve, not an extra call against a plan's request budget: the preload
     * resolves the row the handoff is about to play, and the handoff's own walk
     * (which still ranks and orders exactly as it did) finds the link here. A
     * miss - a different source picked, a different file, an expired entry - is
     * the resolve it always was.
     */
    private val links = ConcurrentHashMap<String, LinkAt>()

    /**
     * The hash resolves running right now, by profile + hash + file (spec F1).
     *
     * The pre-mint starts one during the collection grace and the walk that
     * follows asks for the same row; this is what makes the second ask a JOIN
     * instead of a second `requestdl`. The link memo covers a COMPLETED run, so
     * the two together answer "one resolve per hash per press" for both the
     * running and the finished case.
     */
    private val flights = TorBoxSingleFlight<Stream?>()

    /**
     * A link for [stream], or null when this source cannot be served from the
     * viewer's TorBox account.
     *
     * The stream is only ever a HASH row: a source that already carries a URL is
     * playable as it is and must never be routed through debrid, which would
     * spend an account write to replace a working link.
     */
    suspend fun playableStream(context: Context, stream: Stream): Stream? =
        prepare(context, stream, premint = false)

    /**
     * Starts [playableStream]'s work before the walk reaches the row (spec round
     * 2, F1).
     *
     * Called from the collection grace, so the resolve overlaps a wait the press
     * was already paying. The walk that follows joins this run through
     * [TorBoxSingleFlight], so the row is resolved once, not twice. The caller
     * has already proven the row cached and that a resolve of it cannot create
     * (see TorBoxInstantRules.shouldPremint): a pre-mint must never put a
     * torrent in the viewer's account for a row they may not end up playing.
     */
    suspend fun premint(context: Context, stream: Stream): Stream? =
        prepare(context, stream, premint = true)

    /** Records a race outcome on the resolve line (spec F2/F4). */
    fun noteRace(outcome: String) {
        TorBoxTrace.note(ResolveStory(race = outcome, outcome = "raced").line())
    }

    /**
     * Whether resolving [stream] could ADD a torrent to the account.
     *
     * The pre-mint and the race both read this (F1/F2): creating is a write to
     * the viewer's account, so neither may overlap a wait when the resolve could
     * take that step. Off by setting, the answer is false for every row. On, it
     * is false for a torrent the resolve memo or the account snapshot already
     * names, because that resolve has nothing to create.
     */
    fun mayCreate(context: Context, stream: Stream): Boolean {
        if (!AppPreferences.getTorboxResolveCreate(context)) return false
        val hash = normalizedHash(stream.infoHash) ?: return false
        val apiKey = AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) return false
        val now = System.currentTimeMillis()
        val entry = memoEntry(context, apiKey, hash)
        if (entry != null &&
            (TorBoxResolveMemo.usable(entry, now) || TorBoxResolveMemo.fresh(entry, now))
        ) {
            return false
        }
        if (snapshotTorrent(apiKey, hash) != null) return false
        return true
    }

    /**
     * The shared body of [playableStream] and [premint].
     *
     * The hash path is wrapped in one single flight, so a pre-mint still running
     * when the walk asks for the same row is awaited instead of duplicated. The
     * cached check and the account work travel inside the flight for the same
     * reason: it is the same resolve.
     */
    private suspend fun prepare(
        context: Context,
        stream: Stream,
        premint: Boolean
    ): Stream? = withContext(Dispatchers.IO) {
            // A cloud row names a file in the account rather than a hash, and
            // its link is minted from exactly the same `requestdl` call: the
            // row is playable for the same reason a matched one is, with no
            // add-on and no cached check in between (spec F1b).
            TorBoxCloudPicker.refOf(stream.url)?.let { ref ->
                return@withContext playCloudFile(context, stream, ref)
            }
            if (!isUnresolved(stream)) return@withContext null
            val hash = normalizedHash(stream.infoHash) ?: return@withContext null
            // The next-episode preload resolves this row a few seconds before
            // the handoff asks for it, and round 2's pre-mint starts one during
            // the collection grace. Answering from the memo is the whole point
            // of both - and it is deliberately BELOW the cloud-row branch above:
            // a cloud row names a file, never a hash.
            rememberedLink(context, hash, stream.fileIdx)?.let { entry ->
                TorBoxTrace.note("resolve · reusing the preloaded link")
                // `hit` only when a PRE-MINT produced it: a next-episode
                // preload is an earlier resolve, not this round's overlap.
                if (entry.premint) {
                    TorBoxTrace.note(ResolveStory(premint = "hit", outcome = "played").line())
                    // The funnel counts what reached a watch, so the play is
                    // counted HERE when the pre-mint's link is the one used.
                    TorBoxFunnel.played()
                }
                return@withContext playable(stream, entry.url)
            }
            val joined = flights.run(flightKey(context, hash, stream.fileIdx)) {
                resolveHash(context, stream, hash, premint)
            }
            if (joined.joined) {
                val url = joined.value
                // The walk's own line, near zero: the work was already running
                // when it asked (spec F4). `miss` says the pre-mint ran but
                // produced no link, so the row is treated exactly as it was.
                if (url != null) TorBoxFunnel.played()
                TorBoxTrace.note(
                    ResolveStory(
                        premint = if (url != null) "hit" else "miss",
                        outcome = if (url != null) "played" else "premint-failed"
                    ).line()
                )
            }
            joined.value
        }

    /** The flight key: one resolve per hash, file and profile. */
    private fun flightKey(context: Context, hash: String, fileIdx: Int?): String =
        "${ProfileStorage.activeProfileId(context).orEmpty()}:$hash:${fileIdx ?: "-"}"

    /**
     * The network half of a hash resolve: the cached check, the account, and
     * the link. [premint] marks the link memo entry this run creates, so a later
     * walk can say the link was pre-minted rather than freshly resolved.
     */
    private suspend fun resolveHash(
        context: Context,
        stream: Stream,
        hash: String,
        premint: Boolean
    ): Stream? {
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) return null
            val allowCreate = AppPreferences.getTorboxResolveCreate(context)

            // Shares the badge pass's memo: when the chip is already on screen
            // this answers without a request, and when it is not (a fresh
            // process, a list whose badge pass has not finished) it asks once.
            //
            // Unavailable is unplayable, exactly as an empty set was: a hash
            // nobody proved cached cannot be served off TorBox's cache, and this
            // path adds nothing that is not already there.
            // Whether the answer below is already in the process memo, which is
            // the difference between a free chip and a round trip - the first
            // stage the trace names (spec F7).
            val cachedWasMemo = TorBoxClient.knownCached(listOf(hash)).isNotEmpty()
            val checkStartedAt = System.currentTimeMillis()
            val cached = when (val answer = TorBoxClient.checkCached(context, listOf(hash))) {
                is TorBoxCachedAnswer.Answered -> answer.cached
                TorBoxCachedAnswer.Unavailable -> {
                    TorBoxTrace.note("resolve · no cached answer, left unplayable")
                    TorBoxTrace.note(
                        ResolveStory(
                            cached = if (cachedWasMemo) "memo" else "net",
                            cachedMs = System.currentTimeMillis() - checkStartedAt,
                            outcome = "uncached-unknown"
                        ).line()
                    )
                    return null
                }
            }
            if (hash !in cached) {
                TorBoxTrace.note("resolve · the source is not cached, left unplayable")
                TorBoxTrace.note(
                    ResolveStory(
                        cached = if (cachedWasMemo) "memo" else "net",
                        cachedMs = System.currentTimeMillis() - checkStartedAt,
                        outcome = "not-cached"
                    ).line()
                )
                return null
            }

            // One line per resolve (spec F7): every stage named, so a cold play
            // can say which half cost the seconds and a repeat play can prove
            // it asked nothing. The story travels into [resolve] so a failure
            // thrown out of it still prints the stages it got through.
            val story = ResolveStory(
                cached = if (cachedWasMemo) "memo" else "net",
                cachedMs = System.currentTimeMillis() - checkStartedAt,
                // Spec 2026-12-11, F4: `none` on a create-capable resolve used
                // to read exactly like "no pre-mint was possible". It was
                // VETOED, and the veto is the invariant (never create for a row
                // that was not played), not a missing optimisation.
                premint = if (allowCreate && !premint) "vetoed-create" else "none"
            )
            val resolveStartedAt = System.currentTimeMillis()
            // Cancellable, not plain runCatching: a cancel is not a failed
            // source (see RunCatchingCancellable). Swallowed, this answers null
            // and the walk moves on to the next candidate after the viewer
            // pressed Back on the "Finding sources" splash, spending the
            // budget for a result nobody will see (spec 2026-12-01, V4).
            val played = runCatchingCancellable {
                resolve(context, apiKey, stream, hash, allowCreate, story, premint)
            }
                .onFailure {
                    // Never the key or the hash, and never a raw exception message:
                    // both are user data, and a download URL carries the key. A
                    // [Rejection] is the one exception whose text this file built
                    // itself, from a status code and TorBox's own error code.
                    val reason = reasonOf(it)
                    Log.w(TAG, "resolve failed: $reason")
                    TorBoxTrace.note("resolve failed: $reason")
                    story.outcome = "failed:" + reason.lowercase().replace(' ', '-')
                }
                .getOrNull()
            story.totalMs = System.currentTimeMillis() - resolveStartedAt
            TorBoxTrace.note(story.line())
            // A pre-mint that nothing plays is not a play: its funnel count is
            // taken by the caller that uses the link (see [prepare]), so a
            // superseded pre-mint cannot inflate the funnel.
            if (played != null && !premint) TorBoxFunnel.played()
            return played
        }

    /**
     * Whether pressing [stream] needs this object before it can play: a hash row
     * (which the account has to resolve) or a cloud row (whose link is minted
     * from the account). Every other row is playable as it stands.
     *
     * The pickers test this instead of [isUnresolved], so a cloud row goes
     * through the same one-attempt press path a hash row does.
     */
    fun needsPreparation(stream: Stream): Boolean =
        isUnresolved(stream) || TorBoxCloudPicker.isCloudRow(stream)

    /**
     * The link [hash] was resolved to, when one was minted recently enough and
     * by THIS profile.
     */
    private fun rememberedLink(context: Context, hash: String, fileIdx: Int?): LinkAt? {
        val entry = links[hash] ?: return null
        if (System.currentTimeMillis() - entry.atMs >= LINK_TTL_MS) {
            links.remove(hash, entry)
            return null
        }
        if (entry.profile != ProfileStorage.activeProfileId(context)) return null
        if (fileIdx != null && entry.fileIdx != null && fileIdx != entry.fileIdx) return null
        return entry
    }

    /**
     * Forgets the link minted for [stream].
     *
     * Called when the next-episode preload read that link and got nothing: the
     * handoff asking the same row would otherwise hit the memo and play a dead
     * link instead of resolving a live one.
     */
    fun forgetLink(context: Context, stream: Stream) {
        normalizedHash(stream.infoHash)?.let { hash ->
            val entry = links[hash] ?: return@let
            // Only the entry this profile's own read just proved dead: another
            // profile's live link for the same hash is not this caller's to drop.
            if (entry.profile == ProfileStorage.activeProfileId(context)) links.remove(hash, entry)
        }
    }

    /**
     * Forgets everything remembered for one deleted torrent's [hash] (spec F1):
     * its minted link, the in-memory single-flight answer (dropped by key), and
     * its persisted account memo entry. Fail-soft.
     */
    fun forgetHash(context: Context, hash: String) {
        val clean = normalizedHash(hash) ?: return
        links.remove(clean)
        val apiKey = AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) return
        runCatching {
            val key = TorBoxResolveMemo.entryKey(
                apiKey,
                ProfileStorage.activeProfileId(context),
                clean
            )
            TorBoxResolveMemoStore.write(
                context,
                TorBoxResolveMemo.forget(TorBoxResolveMemoStore.read(context), key)
            )
        }.onFailure {
            Log.w(TAG, "resolve memo forget failed: ${it.javaClass.simpleName}")
        }
    }

    /**
     * Remembers the link just minted. Never throws: a memo that fails is a spent
     * resolve, not a failed play, so nothing here may reach the caller.
     */
    private fun rememberLink(
        context: Context,
        hash: String,
        fileIdx: Int?,
        url: String,
        premint: Boolean = false
    ) {
        runCatching {
            val now = System.currentTimeMillis()
            links.entries.removeAll { now - it.value.atMs >= LINK_TTL_MS }
            if (links.size >= MAX_LINKS) {
                links.minByOrNull { it.value.atMs }?.key?.let { links.remove(it) }
            }
            links[hash] = LinkAt(url, fileIdx, ProfileStorage.activeProfileId(context), now, premint)
        }
    }

    /**
     * Warms the cached-answer memo for a whole candidate list in ONE request
     * (m19).
     *
     * The badge pass is fire-and-forget, so an autoplay launched straight from
     * Detail or Continue Watching on a fresh process used to reach the walk with
     * a cold memo - and [playableStream] then paid one live `checkCached` per
     * hash row, serially, inside the walk's own budget. Several unmemoized rows
     * burned that budget on round-trips instead of preparing candidates. One
     * batched call beforehand is the same total information for one request, and
     * every row's own check afterwards is a memo hit.
     *
     * Best-effort by design: a failed or unavailable answer leaves the walk
     * exactly as it was, and the per-row checks still ask.
     */
    suspend fun prefetchCached(context: Context, streams: List<Stream>) {
        val hashes = streams
            .asSequence()
            .filter { isUnresolved(it) }
            .mapNotNull { normalizedHash(it.infoHash) }
            .distinct()
            .toList()
        // One hash is what the row itself asks for; batching it buys nothing.
        if (hashes.size < 2) return
        // One warm per landing (spec round 3, F2): a list the viewer has already
        // landed on holds an answer for every hash, and TorBox answers the same
        // hour from its own cache - so a second batch here is a request spent to
        // learn what this process already knows. It fires again as soon as one
        // hash is missing or older than the hour, which is exactly when the
        // answer would differ.
        if (TorBoxClient.answersAll(hashes)) {
            TorBoxTrace.note("cached prefetch skipped: ${hashes.size} hashes already answered")
            return
        }
        // Cancellable: best-effort never at the cost of the cancel - a Back
        // press on the splash must end the resolve here, not after this request
        // (spec 2026-12-01, F1.2).
        runCatchingCancellable {
            TorBoxClient.checkCached(context, hashes)
        }.onFailure {
            Log.w(TAG, "cached prefetch failed: ${it.javaClass.simpleName}")
        }
    }

    /**
     * The CDN link for one file of a cloud row, built through the same
     * `requestDownloadUrl` (and its retry) an add-on-matched row uses.
     *
     * No cached check: the file is in the viewer's own cloud by definition, and
     * `requestdl` is the authority on whether it is linkable. Fail-soft like the
     * hash path - no key, a rejected request, a torrent whose files are not
     * linked -> null, with the reason in the trace and never the key.
     */
    private suspend fun playCloudFile(
        context: Context,
        stream: Stream,
        ref: TorBoxCloudPicker.CloudRef
    ): Stream? {
        val apiKey = AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) {
            TorBoxTrace.note("cloud · no key, the file is unplayable")
            return null
        }
        // Same rule as the hash path above: a cancelled mint is a cancel, not an
        // unplayable file (spec 2026-12-01, F1.2).
        return runCatchingCancellable {
            // A cloud row is not a hash resolve: the viewer already owns the
            // file, so there is no cached/account/files story to file. The
            // throwaway story keeps the mint on the one retrying path without
            // printing a `torbox.resolve` line for a play that never looked a
            // hash up.
            val url = if (ref.isWeb) {
                requestWebDownloadUrl(
                    apiKey,
                    ref.torrentId,
                    ref.fileId,
                    ResolveStory()
                )
            } else {
                requestDownloadUrl(
                    apiKey,
                    ref.torrentId,
                    ref.fileId,
                    ResolveStory()
                )
            }
            TorBoxTrace.note(
                if (ref.isWeb) {
                    "cloud · playing web file ${ref.fileId} of web download ${ref.torrentId}"
                } else {
                    "cloud · playing file ${ref.fileId} of torrent ${ref.torrentId}"
                }
            )
            playable(stream, url)
        }.onFailure {
            val reason = reasonOf(it)
            Log.w(TAG, "cloud play failed: $reason")
            TorBoxTrace.note("cloud play failed: $reason")
        }.getOrNull()
    }

    /**
     * The minted link for [hash], with the stages it took recorded in [story].
     *
     * The account answer comes from the persisted memo FIRST (spec F1): a hash
     * this profile resolved within seven days names its torrent and its files,
     * so the play is one `requestdl` and no `mylist` at all. A memo entry the
     * account no longer serves (the viewer deleted it) is proven dead by that
     * one call, dropped, and the live path is taken EXACTLY ONCE - never a
     * loop, and never a second look at the same stale entry.
     */
    private suspend fun resolve(
        context: Context,
        apiKey: String,
        stream: Stream,
        hash: String,
        allowCreate: Boolean,
        story: ResolveStory,
        premint: Boolean = false
    ): Stream? {
        val startedAt = System.currentTimeMillis()
        val memo = memoEntry(context, apiKey, hash)
        val now = System.currentTimeMillis()
        // Named for the paste (spec round 3, F1) before the branch, so a resolve
        // that read the memo and could not use it says `memo=miss` rather than
        // saying nothing at all - the two are different answers, and only the
        // second one is a bug.
        val usableMemo = memo?.takeIf { TorBoxResolveMemo.usable(it, now) }
        if (usableMemo != null) {
            story.memo = "hit"
            story.memoAgeHours = (now - usableMemo.atMs).coerceAtLeast(0L) / 3_600_000L
        } else {
            story.memo = "miss"
        }
        if (usableMemo != null) {
            story.account = "memo"
            story.files = "memo"
            val torrent = Torrent(
                id = usableMemo.torrentId,
                files = usableMemo.files.map { TorrentFile(it.id, it.name, it.size) }
            )
            val file = pickFile(torrent.files, stream.fileIdx, stream.behaviorHints?.filename)
            if (file != null) {
                TorBoxFunnel.resolved()
                val url = runCatchingCancellable {
                    requestDownloadUrl(apiKey, torrent.id, file.id, story)
                }
                    .onFailure {
                        // The entry named a torrent this account no longer
                        // serves. Drop it so the next play starts from the
                        // live path, and let this one fall through to it.
                        Log.w(TAG, "memo link refused: ${reasonOf(it)}")
                        forgetMemo(context, apiKey, hash)
                        story.dlAttempts = 0
                    }
                    .getOrNull()
                if (url != null) {
                    rememberLink(context, hash, stream.fileIdx, url, premint)
                    TorBoxTrace.note("resolve · playing TorBox link (file ${file.id})")
                    story.outcome = "played"
                    return playable(stream, url)
                }
            } else {
                // A viable entry never lists no files (see [TorBoxResolveMemo.usable]).
                TorBoxTrace.note("resolve · the remembered torrent has no file to play")
                forgetMemo(context, apiKey, hash)
            }
        }
        story.accountMs += System.currentTimeMillis() - startedAt

        val accountStartedAt = System.currentTimeMillis()
        val torrent = knownTorrent(context, apiKey, hash, allowCreate, story)
        story.accountMs += System.currentTimeMillis() - accountStartedAt
        if (torrent == null) {
            TorBoxTrace.note("resolve · not in the cloud, adding is switched off")
            story.outcome = "not-in-account"
            return null
        }
        val file = pickFile(
            files = torrent.files,
            fileIdx = stream.fileIdx,
            filename = stream.behaviorHints?.filename
        )
        if (file == null) {
            TorBoxTrace.note("resolve · torrent has no file to play")
            story.outcome = "no-file"
            return null
        }
        TorBoxFunnel.resolved()
        val url = requestDownloadUrl(apiKey, torrent.id, file.id, story)
        rememberLink(context, hash, stream.fileIdx, url, premint)
        TorBoxTrace.note("resolve · playing TorBox link (file ${file.id})")
        story.outcome = "played"
        return playable(stream, url)
    }

    /**
     * The entry the memo holds for [hash] in THIS key and profile, or null.
     * Fail-soft: a memo that cannot be read is a spent lookup, never a failed
     * play (see [TorBoxResolveMemoStore]).
     */
    private fun memoEntry(context: Context, apiKey: String, hash: String): TorBoxResolveMemo.Entry? =
        runCatching {
            TorBoxResolveMemoStore.read(context)[
                TorBoxResolveMemo.entryKey(apiKey, ProfileStorage.activeProfileId(context), hash)
            ]
        }.getOrNull()

    /** Remembers what this play learned about [hash]. Never throws. */
    private fun rememberTorrent(context: Context, apiKey: String, hash: String, torrent: Torrent) {
        runCatching {
            val now = System.currentTimeMillis()
            val key = TorBoxResolveMemo.entryKey(apiKey, ProfileStorage.activeProfileId(context), hash)
            val entry = TorBoxResolveMemo.Entry(
                torrentId = torrent.id,
                atMs = now,
                files = torrent.files.map { TorBoxResolveMemo.File(it.id, it.name, it.size) }
            )
            TorBoxResolveMemoStore.write(
                context,
                TorBoxResolveMemo.upsert(TorBoxResolveMemoStore.read(context), key, entry, now)
            )
        }.onFailure {
            Log.w(TAG, "resolve memo write failed: ${it.javaClass.simpleName}")
        }
    }

    /** Drops what the memo held for [hash], for the reason the caller found. */
    private fun forgetMemo(context: Context, apiKey: String, hash: String) {
        runCatching {
            val key = TorBoxResolveMemo.entryKey(apiKey, ProfileStorage.activeProfileId(context), hash)
            TorBoxResolveMemoStore.write(
                context,
                TorBoxResolveMemo.forget(TorBoxResolveMemoStore.read(context), key)
            )
        }.onFailure {
            Log.w(TAG, "resolve memo forget failed: ${it.javaClass.simpleName}")
        }
    }

    /**
     * [stream] as the player should receive it: the account's CDN link as its
     * address, and the torrent fields that described how to *find* that address
     * cleared, so nothing downstream mistakes the hash for a URL again.
     *
     * The badges are kept: the Cached chip on the row is still true.
     *
     * The filename is kept too (spec 2026-12-14, F3): it is the release name,
     * and after the link is replaced it is the ONLY text on a TorBox Instant row
     * that names the file - so it is what the player overlay's badge catch-up
     * matches the pack against. Clearing it left the overlay with a CDN address
     * and an add-on's label, and the row kept just its Cached chip.
     */
    fun playable(stream: Stream, url: String): Stream = stream.copy(
        url = url,
        infoHash = null,
        fileIdx = null
    )

    /**
     * The account's torrent for [hash], added first when it is missing and
     * [allowCreate] permits it. Null when the account does not hold it and may
     * not be given it.
     */
    /**
     * The account's entry for [hash], registering a CACHED one that is not in
     * the account yet when [allowCreate] permits it (spec S2/D7).
     *
     * [allowCreate] no longer means "add an uncached torrent on play": TorBox
     * Instant serves only torrents its cache already holds, so a hash the walk
     * got here with is one [TorBoxClient.checkCached] said is cached, and the
     * only thing ever registered is that cached torrent, under the viewer's
     * account. An uncached hash never reaches this call - [playableStream] has
     * already answered null for it - so nothing is downloaded, created or
     * queued on the viewer's behalf.
     */
    private suspend fun knownTorrent(
        context: Context,
        apiKey: String,
        hash: String,
        allowCreate: Boolean,
        story: ResolveStory
    ): Torrent? {
        val now = System.currentTimeMillis()
        val entry = memoEntry(context, apiKey, hash)
        if (entry != null) {
            if (TorBoxResolveMemo.usable(entry, now)) {
                story.account = "memo"
                story.files = "memo"
                return Torrent(entry.torrentId, entry.files.map { TorrentFile(it.id, it.name, it.size) })
            }
            if (TorBoxResolveMemo.fresh(entry, now)) {
                // It names the torrent but not its files: ONE `mylist?id`, not
                // the whole account.
                story.account = "memo"
                story.files = "net"
                val torrent = fetchTorrent(apiKey, entry.torrentId)
                if (torrent != null && torrent.files.isNotEmpty()) {
                    rememberTorrent(context, apiKey, hash, torrent)
                    return torrent
                }
            }
            // Stale, or naming a torrent that no longer lists files.
            forgetMemo(context, apiKey, hash)
        }

        // The account list the library sync / cloud picker already read, when it
        // is still fresh for THIS key (spec F1): no full `mylist` download.
        snapshotTorrent(apiKey, hash)?.let { torrent ->
            story.account = "snapshot"
            story.files = "memo"
            rememberTorrent(context, apiKey, hash, torrent)
            return torrent
        }

        // Spec 2026-12-11, F4: a fresh snapshot for this key that does NOT list
        // the hash has already answered the question `mylist` would ask. The
        // full account download was pure toll on the reported press - the paste
        // read `account=create`, which hid the `mylist` stage that preceded it.
        // Only a missing or stale snapshot pays it.
        val snapshotAnswered = TorBoxCloudCache.snapshotFor(apiKey) != null
        if (!snapshotAnswered) {
            story.account = "mylist"
            story.files = "memo"
            findInAccount(apiKey, hash)?.let { torrent ->
                rememberTorrent(context, apiKey, hash, torrent)
                return torrent
            }
        }

        if (!allowCreate) return null

        story.account = if (snapshotAnswered) "snapshot-miss-create" else "create"
        val filesStartedAt = System.currentTimeMillis()
        val id = createTorrent(apiKey, hash)
        if (id == null) {
            // DUPLICATE_ITEM (spec F2): the account already holds it, so the
            // search above missed it (another device added it, a stale list).
            // That is success information, not a failed play - read it back
            // once, by the same snapshot-then-list order, and carry on.
            TorBoxTrace.note("resolve · the account already held it, reading it back")
            val existing = snapshotTorrent(apiKey, hash) ?: findInAccount(apiKey, hash)
            if (existing == null) return null
            rememberTorrent(context, apiKey, hash, existing)
            return existing
        }
        TorBoxTrace.note("resolve · added the missing torrent to the cloud")
        // The id is known now, the files are not, so the memo carries the id
        // with no files and the next resolve pays one `mylist?id` at most.
        rememberTorrent(context, apiKey, hash, Torrent(id, emptyList()))
        // A torrent that was just created is listed a beat after the call
        // returns; the first `mylist?id` can answer with no files at all.
        // delay, not Thread.sleep: this runs on a coroutine, and the wait has to
        // be cancellable like the calls around it (spec F2).
        story.files = "net"
        try {
            repeat(TorBoxBackoff.ATTEMPTS) { attempt ->
                val torrent = fetchTorrent(apiKey, id)
                if (torrent != null && torrent.files.isNotEmpty()) {
                    rememberTorrent(context, apiKey, hash, torrent)
                    return torrent
                }
                // Retries are 1-based: attempt 0 is the first try, and the wait
                // before the second try is delayMs(1) = 300 ms, then 600 ms.
                if (attempt < TorBoxBackoff.ATTEMPTS - 1) delay(TorBoxBackoff.delayMs(attempt + 1))
            }
            return Torrent(id, emptyList())
        } finally {
            story.filesMs += System.currentTimeMillis() - filesStartedAt
        }
    }

    /**
     * The account's entry for [hash] as the cloud snapshot already lists it, or
     * null when the snapshot is missing, stale, or was read for another key.
     *
     * Pure apart from the fingerprint comparison: no request, so a resolve that
     * lands on it reaches `requestdl` without downloading the account.
     */
    private fun snapshotTorrent(apiKey: String, hash: String): Torrent? {
        val rows = TorBoxCloudCache.snapshotFor(apiKey) ?: return null
        return rows
            .firstOrNull { it.hash.equals(hash, ignoreCase = true) }
            ?.takeIf { it.files.isNotEmpty() }
            ?.let { row ->
                Torrent(
                    id = row.id,
                    files = row.files.map { TorrentFile(it.id, it.name, it.size) }
                )
            }
    }

    /**
     * The account's own entry for [hash], or null when it does not hold it.
     *
     * `mylist` without an id is the documented way to list the account, and the
     * match is on the hash rather than the name because a name is whatever the
     * uploader called it.
     */
    private suspend fun findInAccount(apiKey: String, hash: String): Torrent? {
        val request = Request.Builder()
            .url(MYLIST_URL)
            .header("Authorization", "Bearer $apiKey")
            .build()
        // awaitResponse, not execute(): a cancelled walk must abort the exchange
        // rather than leave a write running behind the gone screen (spec S3).
        client.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                // Named, not swallowed (2026-12-03): a refused `mylist` used to
                // leave the press with nothing to say, and the paste could not
                // tell a rate limit from a missing torrent.
                val named = failureName("mylist", response.code, response.body?.string())
                Log.w(TAG, named)
                TorBoxTrace.note("resolve · $named")
                return null
            }
            return parseTorrentList(response.body?.string().orEmpty())
                .firstOrNull { it.first.equals(hash, ignoreCase = true) }
                ?.let { Torrent(it.second, it.third) }
        }
    }

    /** The account entry for one torrent id, for its file list. */
    private suspend fun fetchTorrent(apiKey: String, torrentId: Long): Torrent? {
        // bypass_cache so a torrent created a moment ago is visible instead of
        // waiting out TorBox's own cache on this route.
        val request = Request.Builder()
            .url("$MYLIST_URL?id=$torrentId&bypass_cache=true")
            .header("Authorization", "Bearer $apiKey")
            .build()
        client.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                val named = failureName("mylist?id", response.code, response.body?.string())
                Log.w(TAG, named)
                TorBoxTrace.note("resolve · $named")
                return null
            }
            val body = response.body?.string().orEmpty()
            val torrent = parseTorrent(body) ?: return null
            return if (torrent.id > 0) torrent else torrent.copy(id = torrentId)
        }
    }

    /**
     * Adds [hash] to the account and answers its torrent id, or NULL when
     * TorBox says the account already holds it.
     *
     * The magnet is built from the hash alone: a hash row from an add-on names
     * no trackers, and a cached torrent needs no peers to be served, so there is
     * nothing for a tracker list to contribute. `seed=3` is TorBox's "do not
     * seed" - the file is already on their servers, and a viewer asking to play
     * an episode has not asked to upload it.
     *
     * `DUPLICATE_ITEM` is read as an answer rather than a failure (spec F2): the
     * account holds the torrent, and the lookup above missed it. The caller
     * reads it back and plays it, instead of handing the viewer a picker for a
     * source they own.
     */
    private suspend fun createTorrent(apiKey: String, hash: String): Long? {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("magnet", "magnet:?xt=urn:btih:$hash")
            .addFormDataPart("seed", "3")
            .build()
        val request = Request.Builder()
            .url(CREATE_URL)
            .header("Authorization", "Bearer $apiKey")
            .post(body)
            .build()
        client.newCall(request).awaitResponse().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                // DUPLICATE_ITEM means the account already holds what we were
                // about to add - see this function's own note. Any other
                // rejection is still a rejection.
                val named = failureName("createtorrent", response.code, text)
                if (errorCodeOf(text) == DUPLICATE_CODE) {
                    TorBoxTrace.note("resolve · createtorrent HTTP ${response.code} $DUPLICATE_CODE")
                    return null
                }
                Log.w(TAG, named)
                throw Rejection(named)
            }
            return parseCreatedTorrentId(text)
                ?: throw IllegalStateException("createtorrent body had no torrent id")
        }
    }

    /**
     * The download link for one file of [torrentId], with its own attempts and
     * the backoff between them recorded in [story].
     *
     * Retried a couple of times: a torrent that was just created is registered
     * on TorBox's side asynchronously, and the first attempt can land before the
     * file is linkable. [TorBoxBackoff] starts at 300 ms rather than the flat
     * 1.2 s this used to sleep, and the wait is a cancellable `delay` (spec F2).
     * `token` is the documented auth for this route (it does not take the bearer
     * header), so the key travels in the query string of one in-memory request -
     * it is never logged, never recorded in the trace, and never shown.
     */
    private suspend fun requestDownloadUrl(
        apiKey: String,
        torrentId: Long,
        fileId: Int,
        story: ResolveStory
    ): String {
        val startedAt = System.currentTimeMillis()
        var lastFailure: Throwable? = null
        try {
            repeat(TorBoxBackoff.ATTEMPTS) { attempt ->
                story.dlAttempts = attempt + 1
                // delay, not Thread.sleep: this runs on a coroutine, and the wait
                // has to be cancellable like the calls around it (spec S3).
                if (attempt > 0) delay(TorBoxBackoff.delayMs(attempt))
                runCatching { requestDownloadOnce(apiKey, torrentId, fileId) }
                    .onSuccess { return it }
                    .onFailure { lastFailure = it }
            }
            throw lastFailure ?: IllegalStateException("requestdl failed")
        } finally {
            story.dlMs += System.currentTimeMillis() - startedAt
        }
    }

    private suspend fun requestDownloadOnce(apiKey: String, torrentId: Long, fileId: Int): String {
        val request = Request.Builder()
            .url("$REQUEST_DL_URL?token=$apiKey&torrent_id=$torrentId&file_id=$fileId&redirect=false")
            .build()
        client.newCall(request).awaitResponse().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw Rejection(failureName("requestdl", response.code, text))
            }
            return parseDownloadUrl(text)
                ?: throw Rejection("requestdl body had no link")
        }
    }

    /** Web-download twin of [requestDownloadUrl]; `web_id` is the documented param. */
    private suspend fun requestWebDownloadUrl(
        apiKey: String,
        webId: Long,
        fileId: Int,
        story: ResolveStory
    ): String {
        val startedAt = System.currentTimeMillis()
        var lastFailure: Throwable? = null
        try {
            repeat(TorBoxBackoff.ATTEMPTS) { attempt ->
                story.dlAttempts = attempt + 1
                if (attempt > 0) delay(TorBoxBackoff.delayMs(attempt))
                runCatching { requestWebDownloadOnce(apiKey, webId, fileId) }
                    .onSuccess { return it }
                    .onFailure { lastFailure = it }
            }
            throw lastFailure ?: IllegalStateException("webdl requestdl failed")
        } finally {
            story.dlMs += System.currentTimeMillis() - startedAt
        }
    }

    private suspend fun requestWebDownloadOnce(
        apiKey: String,
        webId: Long,
        fileId: Int
    ): String {
        val request = Request.Builder()
            .url("$WEB_REQUEST_DL_URL?token=$apiKey&web_id=$webId&file_id=$fileId&redirect=false")
            .build()
        client.newCall(request).awaitResponse().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw Rejection(failureName("webdl requestdl", response.code, text))
            }
            return parseDownloadUrl(text)
                ?: throw Rejection("webdl requestdl body had no link")
        }
    }

    /**
     * A resolve failure whose text this file composed, so it is safe to print
     * (2026-12-03).
     *
     * The second-device report was "spinner, then nothing": the walk gave up and
     * said so nowhere the viewer could see, because every exception message was
     * withheld as possibly carrying the API key (a `requestdl` URL does). This
     * class is the exception to that rule - its message is a route, a status
     * code and TorBox's own error code, all of which this object wrote itself.
     */
    class Rejection(reason: String) : IllegalStateException(reason)

    /** The reason to print for [error]: safe text for a [Rejection], else a type. */
    private fun reasonOf(error: Throwable): String =
        (error as? Rejection)?.message ?: error.javaClass.simpleName

    /** `route HTTP 429 ACTIVE_LIMIT`, from values this object owns. */
    private fun failureName(route: String, code: Int, body: String?): String =
        "$route HTTP $code" + (errorCodeOf(body)?.let { " $it" } ?: "")

    /**
     * TorBox's error code from an error body (`ACTIVE_LIMIT`, `COOLDOWN_LIMIT`,
     * `DOWNLOAD_LIMIT_REACHED`, …), or null.
     *
     * Deliberately narrow: only an all-caps, underscore-separated token from the
     * `error` field is returned, so nothing from the response can reach a log or
     * the diagnostics report. The `detail` text is never read - it is prose about
     * the viewer's account.
     */
    fun errorCodeOf(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return null
        val field = ((root["error"] ?: root["code"]) as? JsonPrimitive)?.content ?: return null
        return field.trim().takeIf { ERROR_CODE.matches(it) }
    }

    /** TorBox's error codes: upper case, digits and underscores, e.g. ACTIVE_LIMIT. */
    private val ERROR_CODE = Regex("^[A-Z][A-Z0-9_]{2,39}$")

    // ── pure rules ───────────────────────────────────────────────────────────

    /**
     * Whether [stream] is a hash row that needs resolving: no URL of its own and
     * an infohash to resolve. A source with a URL is playable already.
     */
    fun isUnresolved(stream: Stream): Boolean =
        stream.url.isNullOrBlank() && !stream.infoHash.isNullOrBlank()

    /** The torrent infohash in the spelling the API expects, or null if absent. */
    fun normalizedHash(infoHash: String?): String? =
        infoHash?.trim()?.lowercase()?.takeIf { it.length >= MIN_HASH_LENGTH }

    /**
     * The file a play should request.
     *
     * Preference order:
     *
     *  1. the add-on's own `fileIdx`, when the torrent has a file with that id -
     *     the add-on chose that file for this episode, and it is right far more
     *     often than any guess about names;
     *  2. the hinted filename, compared on the full name and on the basename;
     *  3. the largest video file (a season pack's biggest entry is one of its
     *     episodes, which is wrong, but it is at least a playable video);
     *  4. the largest file at all.
     *
     * Answers null only when the torrent lists no files at all.
     */
    fun pickFile(files: List<TorrentFile>, fileIdx: Int?, filename: String?): TorrentFile? {
        if (files.isEmpty()) return null
        if (fileIdx != null) {
            files.firstOrNull { it.id == fileIdx }?.let { return it }
        }
        if (!filename.isNullOrBlank()) {
            val wanted = filename.trim()
            val base = wanted.substringAfterLast('/').substringAfterLast('\\')
            files.firstOrNull { it.name.equals(wanted, ignoreCase = true) }?.let { return it }
            files.firstOrNull {
                val candidate = it.name.substringAfterLast('/').substringAfterLast('\\')
                candidate.equals(base, ignoreCase = true)
            }?.let { return it }
        }
        // The shared rule (TorBoxCloudRules.isVideo), so the resolver, the picker
        // and the cloud list cannot disagree about what is playable.
        return files.filter { TorBoxCloudRules.isVideo(it.name) }
            .maxByOrNull { it.size }
            ?: files.maxByOrNull { it.size }
    }

    // ── response readers ─────────────────────────────────────────────────────

    /**
     * Reads `{"data": {"torrent_id": 123, "hash": "..."}}`.
     *
     * The id arrives as a JSON number on the documented shape; a string is
     * accepted too because every TorBox id field has been seen in both spellings
     * across their SDKs.
     */
    fun parseCreatedTorrentId(body: String): Long? {
        val data = dataOf(body) as? JsonObject ?: return null
        return (data["torrent_id"] as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
    }

    /**
     * Reads a `mylist` answer for ONE torrent: `data` is documented as an object
     * there, but the generated SDK models it as a list, so both are accepted.
     */
    fun parseTorrent(body: String): Torrent? = parseTorrentList(body).firstOrNull()
        ?.let { Torrent(it.second, it.third) }

    /** Every torrent in a `mylist` answer, as (hash, id, files). */
    fun parseTorrentList(body: String): List<Triple<String, Long, List<TorrentFile>>> {
        val data = dataOf(body) ?: return emptyList()
        val entries = when (data) {
            is JsonArray -> data
            is JsonObject -> JsonArray(listOf(data))
            else -> return emptyList()
        }
        return entries.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
                ?: return@mapNotNull null
            val hash = (obj["hash"] as? JsonPrimitive)?.content?.trim().orEmpty()
            Triple(hash, id, parseFiles(obj["files"]))
        }
    }

    private fun parseFiles(element: JsonElement?): List<TorrentFile> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { file ->
            val obj = file as? JsonObject ?: return@mapNotNull null
            // The SDK's models rename `id` to `id_` (a Python-side spelling), so
            // both are read rather than trusting one generated name.
            val id = (obj["id"] as? JsonPrimitive ?: obj["id_"] as? JsonPrimitive)
                ?.content?.trim()?.toIntOrNull()
                ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            val size = (obj["size"] as? JsonPrimitive)?.content?.trim()?.toLongOrNull() ?: 0L
            TorrentFile(id = id, name = name, size = size)
        }
    }

    /** Reads `{"data": "https://..."}`, and the object spelling defensively. */
    fun parseDownloadUrl(body: String): String? {
        val data = dataOf(body) ?: return null
        val url = when (data) {
            is JsonPrimitive -> data.content
            is JsonObject -> (data["url"] as? JsonPrimitive)?.content
            else -> null
        }?.trim().orEmpty()
        return url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun dataOf(body: String): JsonElement? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return null
        return root["data"]
    }
}
