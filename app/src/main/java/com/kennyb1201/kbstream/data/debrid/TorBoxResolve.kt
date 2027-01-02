package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.player.EpisodeScheme
import com.kennyb1201.kbstream.data.player.EpisodeSchemeStore
import com.kennyb1201.kbstream.data.player.SchemeKind
import com.kennyb1201.kbstream.data.player.bundledEpisodeNumbers
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.network.awaitResponse
import com.kennyb1201.kbstream.data.reporting.ResolveStory
import com.kennyb1201.kbstream.data.reporting.TorBoxFunnel
import com.kennyb1201.kbstream.data.reporting.TorBoxTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import com.kennyb1201.kbstream.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

    /** Cap on the declared labels named in a no-match diagnostic (paste hygiene). */
    private const val MAX_DECLARED_LABELS = 8

    /**
     * Overall deadline for one manual press, including add-offer accept and
     * the player picker. Autoplay's own budget is 20 s; a manual press gets a
     * little more room but must never leave "Preparing…" up for minutes.
     */
    const val PRESS_DEADLINE_MS = 25_000L

    /** Named resolve outcome when the overall press deadline fires. */
    const val OUTCOME_PRESS_TIMEOUT = "press-timeout"

    /** Bound for one background picker preparer attempt. */
    const val BACKGROUND_PREPARE_BUDGET_MS = 8_000L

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
    data class Torrent(
        val id: Long,
        val files: List<TorrentFile>,
        val name: String = ""
    ) {
        /** A user-facing name for an unconfirmed recheck row, never blank when a file exists. */
        fun displayName(): String = name.ifBlank { files.firstOrNull()?.name.orEmpty() }
    }

    /**
     * What the viewer asked for, threaded through the resolver.
     *
     * One small context object instead of four loose parameters: [season] and
     * [episode] are the requested episode in TMDB numbering, [runtimeMinutes] is
     * its runtime (the factor-2 segment guard), and [parentId]/[tmdbId] are the
     * show identity the persisted [EpisodeScheme] is looked up under. A movie
     * or cloud request has no episode and keeps the old behaviour.
     */
    data class TorBoxRequest(
        val season: Int? = null,
        val episode: Int? = null,
        val runtimeMinutes: Int? = null,
        val parentId: String? = null,
        val tmdbId: Int? = null
    ) {
        val isEpisode: Boolean get() = season != null && episode != null

        /** The requested episode in the label diagnostics and copy use. */
        val seasonEpisodeLabel: String
            get() = "S%02dE%02d".format(season ?: 0, episode ?: 0)
    }

    /** The outcome of one preparation, including the pick-failure reason. */
    data class PlayableResult(
        val stream: Stream?,
        val outcome: String,
        val pick: String? = null,
        /** Batch D2: cached but not account-held; offer adding at press time. */
        val offerAddToAccount: Boolean = false
    ) {
        val noFileMatch: Boolean get() = outcome == OUTCOME_NO_FILE_MATCH
    }

    const val OUTCOME_NO_FILE_MATCH = "no-file-match"

    data class PickResult(
        val file: TorrentFile,
        val verdict: String,
        val declared: EpisodeMatch.Declared?
    )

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
        val keyFingerprint: String,
        val atMs: Long,
        /** Whether a collection pre-mint produced it (spec F1/F4). */
        val premint: Boolean = false,
        /** The pick verdict that chose this file, for the reused-link line. */
        val pick: String? = null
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

    /** Drops every in-memory link/flight when the key changes or clears (A1). */
    fun invalidateCache() {
        links.clear()
        flights.clear()
    }

    /**
     * The hash resolves running right now, by profile + hash + file (spec F1).
     *
     * The pre-mint starts one during the collection grace and the walk that
     * follows asks for the same row; this is what makes the second ask a JOIN
     * instead of a second `requestdl`. The link memo covers a COMPLETED run, so
     * the two together answer "one resolve per hash per press" for both the
     * running and the finished case.
     */
    private val flights = TorBoxSingleFlight<PlayableResult>()

    /**
     * A link for [stream], or null when this source cannot be served from the
     * viewer's TorBox account.
     *
     * The stream is only ever a HASH row: a source that already carries a URL is
     * playable as it is and must never be routed through debrid, which would
     * spend an account write to replace a working link.
     */
    suspend fun playableStream(
        context: Context,
        stream: Stream,
        request: TorBoxRequest?,
        approvedCreate: Boolean = true
    ): Stream? = playableResult(context, stream, request, approvedCreate).stream

    /**
     * [playableStream] with its outcome kept, so a manual picker can tell an
     * honest `no-file-match` failure from any other failure.
     */
    suspend fun playableResult(
        context: Context,
        stream: Stream,
        request: TorBoxRequest?,
        approvedCreate: Boolean = true
    ): PlayableResult {
        val startedAt = System.currentTimeMillis()
        // The overall press deadline lives here as well as at the picker
        // surfaces, so every caller (manual press, add-offer accept, autoplay
        // candidate, player picker) is bounded even if it forgets its own wrap.
        val result = withTimeoutOrNull(PRESS_DEADLINE_MS) {
            prepare(context, stream, request, premint = false, approvedCreate = approvedCreate)
        }
        if (result != null) return result
        val elapsed = System.currentTimeMillis() - startedAt
        notePressTimeout(stream, elapsed)
        return PlayableResult(null, OUTCOME_PRESS_TIMEOUT)
    }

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
     *
     * Kenny ruling 2027-01-01 (Batch C): premint is allowed to run the
     * cached-only create-first leg (add_only_if_cached=true). It still can
     * never add an uncached torrent, so no consent gate is needed.
     */
    suspend fun premint(
        context: Context,
        stream: Stream,
        request: TorBoxRequest?
    ): Stream? {
        // Background registration is gated by the account-write setting and
        // kids profiles may never register torrents (C2). An OWNED row is
        // still readable read-only with the setting off; only the create-capable
        // warm is fenced.
        if (isKidsProfile(context)) return null
        if (!canWarm(context, stream)) return null
        return prepare(context, stream, request, premint = true, approvedCreate = true).stream
    }

    /** True when a warm may read [stream] read-only or (setting on) create it. */
    internal fun canWarm(context: Context, stream: Stream): Boolean {
        if (isKidsProfile(context)) return false
        if (AppPreferences.getTorboxResolveCreate(context)) return true
        return isOwned(context, stream)
    }

    /** True when the memo or cloud snapshot already names this row in the account. */
    internal fun isOwned(context: Context, stream: Stream): Boolean {
        val hash = normalizedHash(stream.infoHash) ?: return false
        val apiKey = AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) return false
        val now = System.currentTimeMillis()
        val entry = memoEntry(context, apiKey, hash)
        if (entry != null &&
            (TorBoxResolveMemo.usable(entry, now) || TorBoxResolveMemo.fresh(entry, now))
        ) return true
        return snapshotTorrent(apiKey, hash) != null
    }

    /** Records a race outcome on the resolve line (spec F2/F4). */
    fun noteRace(outcome: String) {
        TorBoxTrace.note(ResolveStory(race = outcome, outcome = "raced").line())
    }

    /**
     * Press deadline parity: a timed-out press is a failed press, so the row
     * loses its Cached claim for the session exactly like a failed walk row,
     * and the paste gets a named timeout outcome.
     */
    fun notePressTimeout(stream: Stream, elapsedMs: Long = PRESS_DEADLINE_MS) {
        TorBoxCachedBadges.notePressFailure(stream)
        TorBoxTrace.note("resolve · press timeout after ${elapsedMs}ms")
        TorBoxTrace.note(ResolveStory(outcome = OUTCOME_PRESS_TIMEOUT, totalMs = elapsedMs).line())
    }

    /**
     * Background picker preparer entry: bounded, cached-only create-first.
     *
     * The preparer shares the normal create-first resolve, whose create call
     * always carries `add_only_if_cached=true`; an uncached hash is answered
     * by TorBox as not cached and is never added.
     */
    suspend fun prepareInBackground(
        context: Context,
        stream: Stream,
        request: TorBoxRequest?
    ): Stream? {
        if (!canWarm(context, stream)) return null
        return withTimeoutOrNull(BACKGROUND_PREPARE_BUDGET_MS) {
            // premint=true keeps a preparer failure from demoting the row's Cached
            // claim before the viewer presses it; approvedCreate=true lets the
            // cached-only create-first leg mint a link ahead of the press.
            prepare(context, stream, request, premint = true, approvedCreate = true).stream
        }
    }

    /**
     * True when the active profile is a kids profile (account-add fence).
     * Fail-closed: an unloaded/unreadable identity store, an unknown active
     * profile, or profiles that exist with no active selection all read as kids
     * so no account registration can race a delayed identity load.
     */
    /**
     * C8: stored-vs-resolved identity mismatch, kept separate from the kids
     * classification. Unreadable/unready identity stores and an unknown stored
     * active id also count as mismatches so a caller can report the identity
     * cause instead of mislabelling it as KIDS_PROFILE.
     */
    internal fun identityMismatch(context: Context): Boolean {
        if (!Prefs.isLoaded(context, ProfileManager.PREFS_NAME)) return true
        val store = Prefs.file(context, ProfileManager.PREFS_NAME)
        if (store is com.kennyb1201.kbstream.data.settings.prefs.DataStorePrefs &&
            (!store.isLoaded() || store.lastLoadFailed())
        ) return true
        if (Prefs.storeLoadStats(ProfileManager.PREFS_NAME)?.failed == true) return true
        if (!com.kennyb1201.kbstream.data.security.PinVault.isReady(context)) return true
        val storedActiveRaw = store.getString("active_profile_id", null)
        val noActive = store.getBoolean("no_active_profile", false)
        val storedActive = if (noActive) null else storedActiveRaw?.takeIf { it.isNotBlank() }
        if (!storedActive.isNullOrBlank() &&
            runCatching { ProfileManager.profileForStored(context, storedActive) }.getOrNull() == null
        ) return true
        val id = ProfileStorage.activeProfileId(context)
        val live = ProfileManager.activeProfile.value
        // C7/C8: a persisted active id that disagrees with the resolved/live
        // identity is a race or stale state; fail closed rather than trusting
        // whichever adult copy happens to win the read. An explicit
        // no-active marker is handled by the kids/no-active branch below so
        // producers still name KIDS_PROFILE for it (C6).
        if (!noActive && storedActive != null) {
            if (id != storedActive) return true
            if (live?.id != storedActive) return true
        } else if (!noActive && (id != null || live != null)) {
            return true
        }
        return false
    }

    internal fun noActiveProfile(context: Context): Boolean =
        Prefs.file(context, ProfileManager.PREFS_NAME)
            .getBoolean("no_active_profile", false)

    internal fun profileMismatchRefusal(context: Context): String? =
        if (identityMismatch(context)) "PROFILE_MISMATCH" else null

    internal fun isKidsProfile(context: Context): Boolean {
        // Fail closed on any non-READY or mismatched identity: C8 keeps the
        // mismatch refusal distinct for callers, while this boolean stays
        // conservative so no write can race a delayed identity load.
        if (identityMismatch(context)) return true
        val id = ProfileStorage.activeProfileId(context)
        val live = ProfileManager.activeProfile.value
        if (id == null) {
            // No active profile is not a free pass: a stale adult live value
            // or an unloaded store must not allow writes. Only the legacy
            // profile-less device (no profiles at all, no live kid) is adult.
            if (ProfileManager.profiles.value.isNotEmpty()) return true
            if (ProfileManager.hasProfiles(context)) return true
            return live?.kidsMaxAge != null
        }
        val stored = runCatching { ProfileManager.profileForStored(context, id) }.getOrNull()
            ?: return true
        if (stored.kidsMaxAge != null) return true
        val memory = ProfileManager.profileFor(context, id)
        if (memory != null && memory.kidsMaxAge != null) return true
        if (live != null && live.id == id && live.kidsMaxAge != null) return true
        return false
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
        if (isKidsProfile(context)) return false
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
        request: TorBoxRequest?,
        premint: Boolean,
        approvedCreate: Boolean = true
    ): PlayableResult = withContext(Dispatchers.IO) {
            // Pin the profile and key at the START of the resolve. A switch
            // while the network work is in flight must never file the minted
            // link, memo entry, or forget under the incoming profile/key.
            val resolveProfile = ProfileStorage.activeProfileId(context)
            val resolveApiKey = AppPreferences.getTorboxApiKey(context)
            val prepareIdentity = TorBoxWriteIdentity(
                resolveProfile,
                if (resolveApiKey.isBlank()) "" else torboxKeyFingerprint(resolveApiKey)
            )
            fun abortPrepare(): PlayableResult? {
                val refusal = prepareIdentity.playbackRefusal(context) ?: return null
                TorBoxTrace.note("resolve · aborted: $refusal")
                return PlayableResult(null, "refused:" + refusal.lowercase())
            }
            // A cloud row names a file in the account rather than a hash, and
            // its link is minted from exactly the same `requestdl` call: the
            // row is playable for the same reason a matched one is, with no
            // add-on and no cached check in between (spec F1b).
            TorBoxCloudPicker.refOf(stream.url)?.let { ref ->
                // E1: an add-on-supplied cloud scheme URL is not an app row;
                // it never mints, downloads, or deletes anything.
                if (!TorBoxCloudPicker.isIssuedRef(stream.url)) {
                    return@withContext PlayableResult(null, "not-app-row")
                }
                if (!TorBoxCloudPicker.isIssuedRow(stream)) {
                    return@withContext PlayableResult(null, "not-app-row")
                }
                val issued = TorBoxCloudPicker.issuedMatch(stream.url)
                    ?: return@withContext PlayableResult(null, "not-app-row")
                // D2: the request S/E must agree with the matched cloud file
                // BEFORE any link is minted for it.
                if (cloudFileContradicts(issued, stream, request)) {
                    TorBoxTrace.note(
                        "cloud · request ${request?.seasonEpisodeLabel ?: "?"} contradicts matched file"
                    )
                    return@withContext PlayableResult(null, OUTCOME_NO_FILE_MATCH)
                }
                abortPrepare()?.let { return@withContext it }
                // E2: verify the paint-time identity against the LIVE account
                // item before minting. A reused id answers stale and refreshes.
                // Every answer rechecks the playback fence before it can return
                // or mint, so a mid-verify profile/key switch reaches the fence.
                when (TorBoxClient.verifyCloudMatch(context, issued)) {
                    CloudVerifyResult.STALE -> {
                        abortPrepare()?.let { return@withContext it }
                        TorBoxCloudCache.invalidate()
                        return@withContext PlayableResult(null, "stale")
                    }
                    CloudVerifyResult.UNAVAILABLE -> {
                        abortPrepare()?.let { return@withContext it }
                        return@withContext PlayableResult(null, "cloud-failed")
                    }
                    CloudVerifyResult.LIVE -> {
                        abortPrepare()?.let { return@withContext it }
                    }
                }
                abortPrepare()?.let { return@withContext it }
                val played = playCloudFile(context, stream, ref, prepareIdentity, resolveApiKey)
                if (played.stream == null && !premint && !played.outcome.startsWith("refused")) {
                    TorBoxCachedBadges.notePressFailure(stream)
                }
                return@withContext played
            }
            if (!isUnresolved(stream)) return@withContext PlayableResult(null, "skipped")
            // E3: a v2 hash is never sent as `urn:btih:`; answer unsupported named.
            if (isV2Hash(stream.infoHash)) {
                return@withContext PlayableResult(null, "unsupported-hash")
            }
            val hash = normalizedHash(stream.infoHash) ?: return@withContext PlayableResult(null, "skipped")
            // The next-episode preload resolves this row a few seconds before
            // the handoff asks for it, and round 2's pre-mint starts one during
            // the collection grace. Answering from the memo is the whole point
            // of both - and it is deliberately BELOW the cloud-row branch above:
            // a cloud row names a file, never a hash.
            abortPrepare()?.let { return@withContext it }
            val remembered = rememberedLink(
                context, hash, stream.fileIdx, request, resolveProfile, resolveApiKey
            )
            if (remembered != null) {
                // Batch E: a warm/memoized CDN link can have died since it was
                // minted. Probe it; if the CDN refuses to open, forget it and
                // re-mint ONE fresh link through the normal create-first path.
                if (probeCdnLink(remembered.url, stream.requestHeaders)) {
                    abortPrepare()?.let { return@withContext it }
                    val entry = remembered
                    TorBoxTrace.note("resolve · reusing the preloaded link")
                    // `hit` only when a PRE-MINT produced it: a next-episode
                    // preload is an earlier resolve, not this round's overlap.
                    if (entry.premint) {
                        TorBoxTrace.note(
                            ResolveStory(
                                premint = "hit",
                                outcome = "played",
                                pick = entry.pick
                            ).line()
                        )
                        // The funnel counts what reached a watch, so the play is
                        // counted HERE when the pre-mint's link is the one used.
                        TorBoxFunnel.played()
                    }
                    return@withContext PlayableResult(playable(stream, entry.url), "played", entry.pick)
                }
                abortPrepare()?.let { return@withContext it }
                TorBoxTrace.note("resolve · cached CDN link failed probe, re-minting once fresh link")
                forgetLink(context, stream, request, resolveProfile)
            }
            abortPrepare()?.let { return@withContext it }
            val joined = flights.run(
                flightKey(context, hash, stream.fileIdx, request, resolveProfile, resolveApiKey)
            ) {
                resolveHash(
                    context, stream, hash, request, premint, approvedCreate,
                    resolveProfile, resolveApiKey
                )
            }
            abortPrepare()?.let { return@withContext it }
            if (joined.joined) {
                val result = joined.value
                val url = result.stream
                // The walk's own line, near zero: the work was already running
                // when it asked (spec F4). `miss` says the pre-mint ran but
                // produced no link, so the row is treated exactly as it was.
                if (url != null) TorBoxFunnel.played()
                TorBoxTrace.note(
                    ResolveStory(
                        premint = if (url != null) "hit" else "miss",
                        outcome = when {
                            url != null -> "played"
                            result.noFileMatch -> OUTCOME_NO_FILE_MATCH
                            else -> "premint-failed"
                        },
                        pick = if (url != null) result.pick else if (result.noFileMatch) "none" else null
                    ).line()
                )
            }
            val result = joined.value
            if (result.stream == null && !premint && !result.offerAddToAccount &&
                !result.outcome.startsWith("refused")
            ) {
                TorBoxCachedBadges.notePressFailure(stream)
            }
            result
        }

    /**
     * The requested episode part of a link/flight key. Null for a movie or a
     * context-less request, which keeps the old key exactly as it was.
     */
    private fun episodeKey(request: TorBoxRequest?): String? =
        request?.takeIf { it.isEpisode }?.let { "s${it.season}e${it.episode}" }

    /** The flight key: one resolve per hash, file, requested episode and profile. */
    private fun flightKey(
        context: Context,
        hash: String,
        fileIdx: Int?,
        request: TorBoxRequest?,
        profileId: String? = ProfileStorage.activeProfileId(context),
        apiKey: String = AppPreferences.getTorboxApiKey(context)
    ): String {
        val fp = if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey)
        return "${profileId.orEmpty()}:$fp:$hash:${fileIdx ?: "-"}" +
            (episodeKey(request)?.let { ":$it" } ?: "")
    }

    /**
     * Link memo key (spec F3): the requested S/E is part of the key for an
     * episode request, so a link minted for S01E01 can never be replayed for
     * S01E05 of the same pack. A movie/context-less request keeps the plain
     * hash key it always had.
     */
    internal fun linkKey(hash: String, request: TorBoxRequest?): String =
        episodeKey(request)?.let { "$hash:$it" } ?: hash

    /**
     * The network half of a hash resolve: the cached check, the account, and
     * the link. [premint] marks the link memo entry this run creates, so a later
     * walk can say the link was pre-minted rather than freshly resolved.
     */
    private suspend fun resolveHash(
        context: Context,
        stream: Stream,
        hash: String,
        request: TorBoxRequest?,
        premint: Boolean,
        approvedCreate: Boolean = true,
        profileId: String? = ProfileStorage.activeProfileId(context),
        apiKey: String = AppPreferences.getTorboxApiKey(context)
    ): PlayableResult {
            if (apiKey.isBlank()) return PlayableResult(null, "failed:no-key")
            // Kenny ruling 2027-01-01 (Batch A/B): the create call itself is the
            // cached answer. There is NO checkcached pre-gate in resolve - the
            // badge pass keeps checkcached for chips and ranking only, and an
            // Unavailable badge answer can no longer make a playable row look
            // unplayable. The create is always cached-only
            // (add_only_if_cached=true), so an uncached hash is answered by
            // TorBox as not cached and is never added by this path.
            val createSettingOn = AppPreferences.getTorboxResolveCreate(context)
            val kidsProfile = isKidsProfile(context)
            // Kids profiles never register torrents, on any manual or
            // background door (C2). Setting OFF stays read-only for owned rows.
            val allowCreate = approvedCreate && createSettingOn && !kidsProfile
            val cachedWasMemo = TorBoxClient.knownCached(listOf(hash)).isNotEmpty()
            val checkStartedAt = System.currentTimeMillis()

            // One line per resolve (spec F7): create answers cached/not, so
            // there is no separate network check stage any more.
            val story = ResolveStory(
                cached = if (cachedWasMemo) "memo" else "create",
                cachedMs = System.currentTimeMillis() - checkStartedAt,
                premint = if (premint) "run" else "none"
            )
            val resolveStartedAt = System.currentTimeMillis()
            // Cancellable, not plain runCatching: a cancel is not a failed
            // source (see RunCatchingCancellable). Swallowed, this answers null
            // and the walk moves on to the next candidate after the viewer
            // pressed Back on the "Finding sources" splash, spending the
            // budget for a result nobody will see (spec 2026-12-01, V4).
            val played = runCatchingCancellable {
                resolve(context, apiKey, stream, hash, story, premint, request, allowCreate, profileId)
            }
                .onFailure {
                    // Never the key or the hash, and never a raw exception message:
                    // both are user data, and a download URL carries the key. A
                    // [Rejection] is the one exception whose text this file built
                    // itself, from a status code and TorBox's own error code.
                    val reason = reasonOf(it)
                    Log.w(TAG, "resolve failed: ${TorBoxRedaction.scrub(reason)}")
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
            // SourcePicker Batch D1 / Kenny 2027-01-01: a failed press demotes
            // this row's Cached claim for a TTL, not for the whole session.
            // Add-offer is only for an uncached true add (the create answered
            // not-cached) or when the create setting is off; a cached row that
            // create-first registered plays with no dialog.
            val missing = story.outcome == "not-cached" || story.outcome == "not-in-account"
            val offerAdd = played == null &&
                !premint &&
                !kidsProfile &&
                missing &&
                (story.outcome == "not-cached" || !createSettingOn || !approvedCreate)
            if (played == null && !premint && !offerAdd) {
                if (story.outcome?.startsWith("refused") != true) {
                    TorBoxCachedBadges.notePressFailure(stream)
                }
            }
            return PlayableResult(played, story.outcome, story.pick, offerAdd)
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
    private fun rememberedLink(
        context: Context,
        hash: String,
        fileIdx: Int?,
        request: TorBoxRequest?,
        profileId: String? = ProfileStorage.activeProfileId(context),
        apiKey: String = AppPreferences.getTorboxApiKey(context)
    ): LinkAt? {
        val key = linkKey(hash, request)
        val entry = links[key] ?: return null
        if (System.currentTimeMillis() - entry.atMs >= LINK_TTL_MS) {
            links.remove(key, entry)
            return null
        }
        if (entry.profile != profileId) return null
        val fp = if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey)
        if (entry.keyFingerprint != fp) return null
        if (fileIdx != null && entry.fileIdx != null && fileIdx != entry.fileIdx) return null
        return entry
    }

    /**
     * Batch E: cheap ranged-OPEN probe for a CDN link. A 2xx/206 answer means
     * the link opens; anything else (including timeout) means it is dead and
     * the caller may re-mint one fresh link. Fail-soft and bounded so a probe
     * can never hold the press longer than the resolve itself.
     */
    private suspend fun probeCdnLink(url: String, headers: Map<String, String>): Boolean =
        withContext(Dispatchers.IO) {
            if (url.isBlank()) return@withContext false
            val probeClient = client.newBuilder()
                .callTimeout(4_000L, TimeUnit.MILLISECONDS)
                .build()
            val builder = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-0")
            headers.forEach { (key, value) -> builder.header(key, value) }
            val request = builder.get().build()
            try {
                probeClient.newCall(request).execute().use { response ->
                    response.isSuccessful || response.code == 206
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                false
            }
        }

    /**
     * Forgets the link minted for [stream].
     *
     * Called when the next-episode preload read that link and got nothing: the
     * handoff asking the same row would otherwise hit the memo and play a dead
     * link instead of resolving a live one.
     */
    fun forgetLink(
        context: Context,
        stream: Stream,
        request: TorBoxRequest? = null,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ) {
        val hash = normalizedHash(stream.infoHash) ?: return
        val keys = if (request != null) {
            listOf(linkKey(hash, request))
        } else {
            links.keys.filter { it == hash || it.startsWith("$hash:") }
        }
        for (key in keys) {
            val entry = links[key] ?: continue
            // Only the entry this profile's own read just proved dead: another
            // profile's live link for the same hash is not this caller's to drop.
            if (entry.profile == profileId) links.remove(key, entry)
        }
    }

    /**
     * Forgets everything remembered for one deleted torrent's [hash] (spec F1):
     * its minted link, the in-memory single-flight answer (dropped by key), and
     * its persisted account memo entry. Fail-soft.
     */
    fun forgetHash(context: Context, hash: String) {
        val clean = normalizedHash(hash) ?: return
        links.keys.filter { it == clean || it.startsWith("$clean:") }.forEach { links.remove(it) }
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
        premint: Boolean = false,
        request: TorBoxRequest? = null,
        pick: String? = null,
        profileId: String? = ProfileStorage.activeProfileId(context),
        apiKey: String = AppPreferences.getTorboxApiKey(context)
    ) {
        runCatching {
            val now = System.currentTimeMillis()
            links.entries.removeAll { now - it.value.atMs >= LINK_TTL_MS }
            if (links.size >= MAX_LINKS) {
                links.minByOrNull { it.value.atMs }?.key?.let { links.remove(it) }
            }
            links[linkKey(hash, request)] = LinkAt(
                url = url,
                fileIdx = fileIdx,
                profile = profileId,
                keyFingerprint = if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey),
                atMs = now,
                premint = premint,
                pick = pick
            )
        }
    }

    /**
     * The most hashes one prefetch warm asks for: one full concurrent wave.
     *
     * TorBoxClient splits a query into `BATCH_SIZE` (100) chunks at
     * `BATCH_CONCURRENCY` (3) in flight, so 100 × 3 = 300 hashes is exactly one
     * concurrent wave bounded by the client's 15s callTimeout. Hashes past the
     * cap stay unmemoized and the walk's own per-row check asks for them on
     * demand, exactly as before the prefetch existed.
     */
    internal const val PREFETCH_WAVE_HASHES =
        TorBoxClient.BATCH_SIZE * TorBoxClient.BATCH_CONCURRENCY

    /** The capped head of a prefetch's candidate hashes, and whether it was cut. */
    data class PrefetchWave(val hashes: List<String>, val capped: Boolean)

    /**
     * Pure cap/order rule for [prefetchCached]: unresolved hashes in candidate
     * (walk) order, distinct, cut to one wave. The badge pass's own full-list
     * check is not affected.
     */
    internal fun prefetchWave(streams: List<Stream>): PrefetchWave {
        val candidates = streams
            .asSequence()
            .filter { isUnresolved(it) }
            .mapNotNull { normalizedHash(it.infoHash) }
            .distinct()
            .toList()
        val capped = candidates.size > PREFETCH_WAVE_HASHES
        return PrefetchWave(
            hashes = if (capped) candidates.take(PREFETCH_WAVE_HASHES) else candidates,
            capped = capped
        )
    }

    /**
     * Warms the cached-answer memo for a whole candidate list in ONE wave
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
        val hashes = prefetchWave(streams).hashes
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
     * The cached-only create-first request body: `add_only_if_cached=true` is
     * what guarantees an uncached hash can never be added.
     */
    private fun createCachedOnlyBody(hash: String): okhttp3.RequestBody =
        MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("magnet", "magnet:?xt=urn:btih:$hash")
            .addFormDataPart("seed", "3")
            .addFormDataPart("add_only_if_cached", "true")
            .build()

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
        ref: TorBoxCloudPicker.CloudRef,
        identity: TorBoxWriteIdentity,
        apiKey: String
    ): PlayableResult {
        if (apiKey.isBlank()) {
            TorBoxTrace.note("cloud · no key, the file is unplayable")
            return PlayableResult(null, "cloud-failed")
        }
        fun refusalOutcome(): PlayableResult? {
            val refusal = identity.playbackRefusal(context) ?: return null
            TorBoxTrace.note("cloud · aborted: $refusal")
            return PlayableResult(null, "refused:" + refusal.lowercase())
        }
        refusalOutcome()?.let { return it }
        // Same rule as the hash path above: a cancelled mint is a cancel, not an
        // unplayable file (spec 2026-12-01, F1.2).
        return runCatchingCancellable {
            // A cloud row is not a hash resolve: the viewer already owns the
            // file, so there is no cached/account/files story to file. The
            // throwaway story keeps the mint on the one retrying path without
            // printing a `torbox.resolve` line for a play that never looked a
            // hash up.
            val cloudStory = ResolveStory()
            val url = try {
                if (ref.isWeb) {
                    requestWebDownloadUrl(
                        apiKey,
                        ref.torrentId,
                        ref.fileId,
                        cloudStory,
                        guard = { identity.playbackRefusal(context) }
                    )
                } else {
                    requestDownloadUrl(
                        apiKey,
                        ref.torrentId,
                        ref.fileId,
                        cloudStory,
                        guard = { identity.playbackRefusal(context) }
                    )
                }
            } catch (refused: DlIdentityRefused) {
                return@runCatchingCancellable PlayableResult(
                    null,
                    "refused:" + refused.code.lowercase()
                )
            }
            refusalOutcome()?.let { return@runCatchingCancellable it }
            // H2: trace carries no account/file ids.
            TorBoxTrace.note(
                if (ref.isWeb) "cloud · playing a web file" else "cloud · playing a file"
            )
            PlayableResult(playable(stream, url), "played")
        }.onFailure {
            val reason = TorBoxRedaction.scrub(reasonOf(it))
            Log.w(TAG, "cloud play failed: $reason")
            TorBoxTrace.note("cloud play failed: $reason")
        }.getOrNull() ?: PlayableResult(null, "cloud-failed")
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
        story: ResolveStory,
        premint: Boolean = false,
        request: TorBoxRequest? = null,
        allowCreate: Boolean = true,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ): Stream? {
        val startedAt = System.currentTimeMillis()
        val resolveIdentity = TorBoxWriteIdentity(
            profileId,
            if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey)
        )
        fun abortIfIdentityChanged(): Boolean {
            // C7: the hash path includes the kids term; kids never mint hash
            // links or write memo entries even for an owned row.
            val refusal = resolveIdentity.createRefusal(context) ?: return false
            story.outcome = "refused:" + refusal.lowercase()
            TorBoxTrace.note("resolve · aborted: $refusal")
            return true
        }
        val episodeRequest = request?.takeIf { it.isEpisode }
        val scheme = episodeRequest?.let { schemeFor(context, it) } ?: EpisodeScheme.ONE_TO_ONE
        val memo = memoEntry(context, apiKey, hash, profileId)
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
            // F5 deferral: a wrong play caused by a mislabeled file cannot be
            // detected pre-play, and early exit / manual source switch is too
            // ambiguous to learn from (viewer changed mind, quality, subtitles).
            // Do not demote on those signals; a viewer-facing "wrong episode"
            // report action feeding failure memory is a separate commission.
            val picked = pickFileResult(
                files = torrent.files,
                fileIdx = stream.fileIdx,
                filename = stream.behaviorHints?.filename,
                request = request,
                scheme = scheme
            )
            val file = picked?.file
            if (picked != null && file != null) {
                if (abortIfIdentityChanged()) return null
                TorBoxFunnel.resolved()
                story.pick = picked.verdict
                var memoLinkFailed = false
                val url = runCatchingCancellable {
                    requestDownloadUrl(
                        apiKey,
                        torrent.id,
                        file.id,
                        story,
                        guard = { resolveIdentity.createRefusal(context) }
                    )
                }
                    .onFailure {
                        if (it is DlIdentityRefused) {
                            story.outcome = "refused:" + it.code.lowercase()
                            TorBoxTrace.note("resolve · requestdl aborted: ${it.code}")
                        } else {
                            // The entry named a torrent this account no longer
                            // serves. Drop it so the next play starts from the
                            // live path, and let this one fall through to it.
                            Log.w(TAG, "memo link refused: ${TorBoxRedaction.scrub(reasonOf(it))}")
                            memoLinkFailed = true
                        }
                    }
                    .getOrNull()
                if (story.outcome?.startsWith("refused") == true) return null
                if (memoLinkFailed) {
                    if (abortIfIdentityChanged()) return null
                    forgetMemo(context, apiKey, hash, profileId)
                    story.dlAttempts = 0
                }
                if (url != null) {
                    if (abortIfIdentityChanged()) return null
                    rememberLink(
                        context, hash, stream.fileIdx, url, premint,
                        request = request, pick = picked.verdict,
                        profileId = profileId, apiKey = apiKey
                    )
                    TorBoxTrace.note(playedLinkLine(picked))
                    story.outcome = "played"
                    story.pick = picked.verdict
                    return playable(stream, url)
                }
            } else if (episodeRequest != null) {
                // Memo stale files? Only the live account can prove otherwise;
                // failing closed here avoids a pointless request for the known
                // no-match case, and is the same answer the live path gives.
                noteNoFileMatch(torrent, episodeRequest, story)
                return null
            } else {
                // A viable entry never lists no files (see [TorBoxResolveMemo.usable]).
                TorBoxTrace.note("resolve · the remembered torrent has no file to play")
                forgetMemo(context, apiKey, hash, profileId)
            }
        }
        story.accountMs += System.currentTimeMillis() - startedAt

        val accountStartedAt = System.currentTimeMillis()
        val torrent = knownTorrent(context, apiKey, hash, story, allowCreate, profileId)
        story.accountMs += System.currentTimeMillis() - accountStartedAt
        if (torrent == null) {
            if (story.outcome == "not-cached") {
                // Uncached: create-first refused it because add_only_if_cached is
                // true. It is an offer (true add), never an automatic add.
                return null
            }
            if (story.outcome.isNullOrBlank()) {
                TorBoxTrace.note("resolve · not in the cloud, adding is switched off")
                story.outcome = "not-in-account"
            }
            return null
        }
        // F5 deferral: the pick site records verdict + declared S/E for a
        // report, and deliberately does NOT learn from early exit or manual
        // switch; a viewer-facing wrong-episode report action is a separate
        // commission.
        val picked = pickFileResult(
            files = torrent.files,
            fileIdx = stream.fileIdx,
            filename = stream.behaviorHints?.filename,
            request = request,
            scheme = scheme
        )
        val file = picked?.file
        if (picked == null || file == null) {
            if (episodeRequest != null) {
                noteNoFileMatch(torrent, episodeRequest, story)
            } else {
                TorBoxTrace.note("resolve · torrent has no file to play")
                story.outcome = "no-file"
            }
            return null
        }
        if (abortIfIdentityChanged()) return null
        TorBoxFunnel.resolved()
        story.pick = picked.verdict
        val url = try {
            requestDownloadUrl(
                apiKey,
                torrent.id,
                file.id,
                story,
                guard = { resolveIdentity.createRefusal(context) }
            )
        } catch (refused: DlIdentityRefused) {
            if (abortIfIdentityChanged()) return null
            story.outcome = "refused:" + refused.code.lowercase()
            TorBoxTrace.note("resolve · requestdl aborted: ${refused.code}")
            return null
        }
        if (abortIfIdentityChanged()) return null
        rememberLink(
            context, hash, stream.fileIdx, url, premint,
            request = request, pick = picked.verdict,
            profileId = profileId, apiKey = apiKey
        )
        TorBoxTrace.note(playedLinkLine(picked))
        story.outcome = "played"
        story.pick = picked.verdict
        return playable(stream, url)
    }

    /**
     * The entry the memo holds for [hash] in THIS key and profile, or null.
     * Fail-soft: a memo that cannot be read is a spent lookup, never a failed
     * play (see [TorBoxResolveMemoStore]).
     */
    private fun memoEntry(
        context: Context,
        apiKey: String,
        hash: String,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ): TorBoxResolveMemo.Entry? =
        runCatching {
            TorBoxResolveMemoStore.read(context)[
                TorBoxResolveMemo.entryKey(apiKey, profileId, hash)
            ]
        }.getOrNull()

    /** Remembers what this play learned about [hash]. Never throws. */
    private fun rememberTorrent(
        context: Context,
        apiKey: String,
        hash: String,
        torrent: Torrent,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ) {
        runCatching {
            val now = System.currentTimeMillis()
            val key = TorBoxResolveMemo.entryKey(apiKey, profileId, hash)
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
    private fun forgetMemo(
        context: Context,
        apiKey: String,
        hash: String,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ) {
        runCatching {
            val key = TorBoxResolveMemo.entryKey(apiKey, profileId, hash)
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
        fileIdx = null,
        torBoxHash = normalizedHash(stream.infoHash) ?: stream.torBoxHash,
        torBoxFileIdx = stream.torBoxFileIdx ?: stream.fileIdx
    )

    /**
     * Batch E: called ONCE by a player after a TorBox CDN link failed to open.
     * Drops the dead memo entry and re-mints one fresh link for the same source
     * hash. Returns null when there is no hash to re-mint or the fresh link is
     * identical (no point looping the player on the same dead address).
     */
    suspend fun remintAfterOpenFailure(
        context: Context,
        stream: Stream,
        request: TorBoxRequest?
    ): Stream? {
        val hash = normalizedHash(stream.torBoxHash ?: stream.infoHash) ?: return null
        val source = stream.copy(
            url = null,
            infoHash = hash,
            fileIdx = stream.torBoxFileIdx ?: stream.fileIdx,
            torBoxHash = null,
            torBoxFileIdx = stream.torBoxFileIdx ?: stream.fileIdx
        )
        forgetLink(context, source, request)
        TorBoxTrace.note("resolve · CDN open failed, re-minting once fresh link")
        val fresh = withTimeoutOrNull(PRESS_DEADLINE_MS) {
            playableResult(context, source, request, approvedCreate = true).stream
        } ?: return null
        if (fresh.url == stream.url) return null
        return fresh
    }

    /**
     * The account's entry for [hash]: memo, fresh snapshot, then cached-only
     * create-first (Batch A/B/C). There is no mylist walk on press. An uncached
     * hash is answered as `not-cached` by `add_only_if_cached=true`, never added.
     */
    private suspend fun knownTorrent(
        context: Context,
        apiKey: String,
        hash: String,
        story: ResolveStory,
        allowCreate: Boolean = true,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ): Torrent? {
        val identity = TorBoxWriteIdentity(
            profileId,
            if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey)
        )
        fun refused(): Torrent? {
            val refusal = identity.createRefusal(context) ?: return null
            story.outcome = "refused:" + refusal.lowercase()
            TorBoxTrace.note("resolve · known torrent aborted: $refusal")
            return null
        }
        // C7: memo/snapshot reads and writes carry the same key/profile/kids
        // fence as creates; an identity race must not return or remember rows.
        if (identity.createRefusal(context) != null) return refused()
        val now = System.currentTimeMillis()
        val entry = memoEntry(context, apiKey, hash, profileId)
        if (entry != null) {
            if (TorBoxResolveMemo.usable(entry, now)) {
                if (identity.createRefusal(context) != null) return refused()
                story.account = "memo"
                story.files = "memo"
                return Torrent(entry.torrentId, entry.files.map { TorrentFile(it.id, it.name, it.size) })
            }
            if (TorBoxResolveMemo.fresh(entry, now)) {
                // It names the torrent but not its files: ONE `mylist?id`, not
                // the whole account.
                story.account = "memo"
                story.files = "net"
                if (identity.createRefusal(context) != null) return refused()
                val torrent = fetchTorrent(apiKey, entry.torrentId)
                if (identity.createRefusal(context) != null) return refused()
                if (torrent != null && torrent.files.isNotEmpty()) {
                    rememberTorrent(context, apiKey, hash, torrent, profileId)
                    return torrent
                }
            }
            // Stale, or naming a torrent that no longer lists files.
            if (identity.createRefusal(context) != null) return refused()
            forgetMemo(context, apiKey, hash, profileId)
        }

        // The account list the library sync / cloud picker already read, when it
        // is still fresh for THIS key (spec F1): no full `mylist` download.
        if (identity.createRefusal(context) != null) return refused()
        snapshotTorrent(apiKey, hash)?.let { torrent ->
            if (identity.createRefusal(context) != null) return refused()
            story.account = "snapshot"
            story.files = "memo"
            rememberTorrent(context, apiKey, hash, torrent, profileId)
            return torrent
        }

        // Setting OFF or an unconsented caller performs NO create-first
        // registration: the account is only read (memo/snapshot). Press with
        // the setting ON may run cached-only create-first.
        if (!allowCreate) {
            story.outcome = "not-in-account"
            return null
        }
        if (identity.createRefusal(context) != null) return refused()
        story.account = "create"
        return createFirstTorrent(context, apiKey, hash, story, profileId)
    }

    /**
     * Cached-only create-first: `createtorrent add_only_if_cached=true` -> the
     * new id -> one `mylist?id` -> requestdl. A 409 (or TorBox's not-cached
     * error code) is a named not-cached outcome, not a create.
     */
    private sealed interface CreateFirst {
        data class Created(val id: Long) : CreateFirst
        data class Duplicate(val id: Long?) : CreateFirst
        data class Refused(val code: String) : CreateFirst
        data object NotCached : CreateFirst
    }

    private suspend fun createFirstTorrent(
        context: Context,
        apiKey: String,
        hash: String,
        story: ResolveStory,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ): Torrent? {
        story.account = "create"
        story.files = "net"
        val filesStartedAt = System.currentTimeMillis()
        try {
            when (val created = createCachedOnly(context, apiKey, hash, profileId)) {
                CreateFirst.NotCached -> {
                    TorBoxTrace.note("resolve · create-first not cached")
                    story.outcome = "not-cached"
                    return null
                }
                is CreateFirst.Refused -> {
                    story.outcome = "refused:" + created.code.lowercase()
                    TorBoxTrace.note("resolve · create-first aborted: ${created.code}")
                    return null
                }
                is CreateFirst.Created -> {
                    TorBoxTrace.note("resolve · cached torrent registered, reading its files")
                    val fetched = fetchAndRememberCreated(
                        context, apiKey, hash, created.id, profileId
                    )
                    if (fetched == null) {
                        val identity = TorBoxWriteIdentity(
                            profileId,
                            if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey)
                        )
                        val refusal = identity.createRefusal(context) ?: "PROFILE_CHANGED"
                        story.outcome = "refused:" + refusal.lowercase()
                        TorBoxTrace.note("resolve · created fetch aborted: $refusal")
                        return null
                    }
                    return fetched
                }
                is CreateFirst.Duplicate -> {
                    TorBoxTrace.note("resolve · the account already held it, reading it back")
                    // No mylist walk on press: a duplicate with no id can only be
                    // hydrated from the snapshot, otherwise it is an offer.
                    val existing = if (created.id != null) {
                        fetchTorrent(apiKey, created.id)
                    } else {
                        snapshotTorrent(apiKey, hash)
                    }
                    if (existing == null) {
                        story.outcome = "not-in-account"
                        return null
                    }
                    val full = if (existing.files.isNotEmpty()) {
                        existing
                    } else {
                        fetchTorrent(apiKey, existing.id) ?: existing
                    }
                    val duplicateIdentity = TorBoxWriteIdentity(
                        profileId,
                        if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey)
                    )
                    duplicateIdentity.createRefusal(context)?.let { refusal ->
                        story.outcome = "refused:" + refusal.lowercase()
                        TorBoxTrace.note("resolve · duplicate aborted: $refusal")
                        return null
                    }
                    rememberTorrent(context, apiKey, hash, full, profileId)
                    return full
                }
            }
        } finally {
            story.filesMs += System.currentTimeMillis() - filesStartedAt
        }
    }

    private suspend fun createCachedOnly(
        context: Context,
        apiKey: String,
        hash: String,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ): CreateFirst {
        val request = Request.Builder()
            .url(CREATE_URL)
            .header("Authorization", "Bearer $apiKey")
            .post(createCachedOnlyBody(hash))
            .build()
        val identity = TorBoxWriteIdentity(
            profileId,
            if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey)
        )
        identity.createRefusal(context)?.let { refusal ->
            TorBoxTrace.note("resolve · createtorrent refused: $refusal")
            return CreateFirst.Refused(refusal)
        }
        val retried = try {
            TorBoxPostRetry.await(
                maxAttempts = TorBoxBackoff.ATTEMPTS,
                interactive = true,
                guard = { identity.createRefusal(context) },
                send = { client.newCall(request).awaitResponse() }
            )
        } catch (refused: TorBoxPostRefused) {
            TorBoxTrace.note("resolve · createtorrent refused: ${refused.code}")
            return CreateFirst.Refused(refused.code)
        }
        retried.use { response ->
            val text = readBodyCapped(response, "createtorrent")
            val code = errorCodeOf(text)
            if (!response.isSuccessful) {
                // Classify duplicate BEFORE HTTP 409: TorBox answers an
                // already-present torrent with 409 + DUPLICATE_ITEM, which is
                // an account hit, not a not-cached refusal.
                if (code == DUPLICATE_CODE || code == "ALREADY_PRESENT") {
                    TorBoxTrace.note("resolve · createtorrent HTTP ${response.code} $DUPLICATE_CODE")
                    return CreateFirst.Duplicate(parseCreatedTorrentId(text))
                }
                if (response.code == 409 || code == "NOT_CACHED" ||
                    code == "NOT_IN_CACHE" || code == "CACHED_ONLY"
                ) {
                    TorBoxTrace.note("resolve · createtorrent HTTP 409 not-cached")
                    return CreateFirst.NotCached
                }
                val named = failureName("createtorrent", response.code, text)
                Log.w(TAG, TorBoxRedaction.scrub(named))
                TorBoxTrace.note("resolve · $named")
                throw Rejection(named)
            }
            if (code == DUPLICATE_CODE || code == "ALREADY_PRESENT") {
                return CreateFirst.Duplicate(parseCreatedTorrentId(text))
            }
            val id = parseCreatedTorrentId(text)
                ?: throw Rejection("createtorrent body had no torrent id")
            val postGuard = identity.createRefusal(context)
            if (postGuard != null) return CreateFirst.Refused(postGuard)
            return CreateFirst.Created(id)
        }
    }

    private suspend fun fetchAndRememberCreated(
        context: Context,
        apiKey: String,
        hash: String,
        id: Long,
        profileId: String? = ProfileStorage.activeProfileId(context)
    ): Torrent? {
        val identity = TorBoxWriteIdentity(
            profileId,
            if (apiKey.isBlank()) "" else torboxKeyFingerprint(apiKey)
        )
        // After Created, the memo write is still a create-path side effect:
        // recheck key/profile/kids before and after every hydrate fetch.
        if (identity.createRefusal(context) != null) return null
        var last = Torrent(id, emptyList())
        repeat(TorBoxBackoff.ATTEMPTS) { attempt ->
            val torrent = fetchTorrent(apiKey, id)
            if (identity.createRefusal(context) != null) return null
            if (torrent != null && torrent.files.isNotEmpty()) {
                rememberTorrent(context, apiKey, hash, torrent, profileId)
                return torrent
            }
            if (torrent != null) last = torrent
            if (attempt < TorBoxBackoff.ATTEMPTS - 1) delay(TorBoxBackoff.delayMs(attempt + 1))
        }
        if (identity.createRefusal(context) != null) return null
        rememberTorrent(context, apiKey, hash, last, profileId)
        return last
    }

    /**
     * A4: `TorBoxClient.createTorrentByHash` writes the resolve memo as soon as
     * the new id is known and its files are hydrated, so accepting an add offer
     * never re-walks the account for the torrent it just created.
     */
    suspend fun rememberCreatedTorrent(
        context: Context,
        hash: String,
        id: Long,
        profileId: String? = ProfileStorage.activeProfileId(context),
        apiKey: String? = null
    ) {
        val clean = normalizedHash(hash) ?: return
        if (id <= 0L) return
        val key = apiKey ?: AppPreferences.getTorboxApiKey(context)
        if (key.isBlank()) return
        val identity = TorBoxWriteIdentity(
            profileId,
            torboxKeyFingerprint(key)
        )
        if (identity.createRefusal(context) != null) return
        runCatchingCancellable {
            fetchAndRememberCreated(context, key, clean, id, profileId)
        }.getOrNull() ?: return
        if (identity.createRefusal(context) != null) return
    }

    /**
     * C2: hydrates the memo after a create returned Ok/ALREADY_PRESENT without
     * an id. One bounded account lookup finds the owned row; failure is
     * fail-soft, so a create never turns into an unbounded press hang.
     */
    suspend fun hydrateExistingTorrent(
        context: Context,
        hash: String,
        profileId: String? = ProfileStorage.activeProfileId(context),
        apiKey: String? = null
    ): Torrent? {
        val clean = normalizedHash(hash) ?: return null
        val key = apiKey ?: AppPreferences.getTorboxApiKey(context)
        if (key.isBlank()) return null
        val identity = TorBoxWriteIdentity(
            profileId,
            if (key.isBlank()) "" else torboxKeyFingerprint(key)
        )
        // C7: hydration belongs to the create path and carries the kids term.
        if (identity.createRefusal(context) != null) return null
        return withTimeoutOrNull(HYDRATE_BUDGET_MS) {
            runCatchingCancellable {
                if (identity.createRefusal(context) != null) return@runCatchingCancellable null
                val now = System.currentTimeMillis()
                memoEntry(context, key, clean, profileId)?.let { entry ->
                    if (TorBoxResolveMemo.usable(entry, now)) {
                        if (identity.createRefusal(context) != null) {
                            return@runCatchingCancellable null
                        }
                        return@runCatchingCancellable Torrent(
                            entry.torrentId,
                            entry.files.map { TorrentFile(it.id, it.name, it.size) }
                        )
                    }
                }
                snapshotTorrent(key, clean)?.let { torrent ->
                    if (identity.createRefusal(context) != null) return@runCatchingCancellable null
                    rememberTorrent(context, key, clean, torrent, profileId)
                    return@runCatchingCancellable torrent
                }
                val found = when (val lookup = findInAccount(key, clean)) {
                    is AccountLookup.Found -> lookup.torrent
                    else -> null
                } ?: return@runCatchingCancellable null
                if (identity.createRefusal(context) != null) return@runCatchingCancellable null
                val full = if (found.files.isNotEmpty()) {
                    found
                } else {
                    fetchTorrent(key, found.id) ?: found
                }
                if (identity.createRefusal(context) != null) return@runCatchingCancellable null
                rememberTorrent(context, key, clean, full, profileId)
                full
            }.getOrNull()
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
            .firstOrNull { TorBoxCloudRules.sameHash(it.hash, hash) }
            ?.takeIf { it.files.isNotEmpty() }
            ?.let { row ->
                Torrent(
                    id = row.id,
                    files = row.files.map { TorrentFile(it.id, it.name, it.size) },
                    name = row.name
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
    private sealed interface AccountLookup {
        val pages: Int
        val pageMs: List<Long>
        val elapsedMs: Long

        data class Found(
            val torrent: Torrent,
            override val pages: Int = 0,
            override val pageMs: List<Long> = emptyList(),
            override val elapsedMs: Long = 0L
        ) : AccountLookup
        data object NotFound : AccountLookup {
            override val pages: Int = 0
            override val pageMs: List<Long> = emptyList()
            override val elapsedMs: Long = 0L
        }
        /** Same answer as [NotFound], carrying the pages it took to know. */
        data class Missing(
            override val pages: Int = 0,
            override val pageMs: List<Long> = emptyList(),
            override val elapsedMs: Long = 0L
        ) : AccountLookup
        data class Failure(
            val reason: String,
            override val pages: Int = 0,
            override val pageMs: List<Long> = emptyList(),
            override val elapsedMs: Long = 0L
        ) : AccountLookup
    }

    private fun recordLookupTiming(story: ResolveStory, lookup: AccountLookup) {
        if (lookup.pages > 0) {
            story.mylistPages = lookup.pages
            story.mylistMs = lookup.elapsedMs
            story.mylistPageMs = lookup.pageMs
        }
    }

    private fun stampLookup(
        outcome: AccountLookup,
        pages: Int,
        pageTimes: List<Long>,
        startedAt: Long
    ): AccountLookup {
        val elapsed = System.currentTimeMillis() - startedAt
        return when (outcome) {
            is AccountLookup.Found ->
                outcome.copy(pages = pages, pageMs = pageTimes.toList(), elapsedMs = elapsed)
            is AccountLookup.Failure ->
                outcome.copy(pages = pages, pageMs = pageTimes.toList(), elapsedMs = elapsed)
            AccountLookup.NotFound ->
                AccountLookup.Missing(pages, pageTimes.toList(), elapsed)
            is AccountLookup.Missing ->
                outcome.copy(pages = pages, pageMs = pageTimes.toList(), elapsedMs = elapsed)
        }
    }

    /**
     * Walks hash-only account pages until [hash] is found or the list is
     * genuinely exhausted (Batch B1/B4). `files=false` keeps each page tiny;
     * the caller fetches one `mylist?id` only for a matched hash. Raw page size
     * decides termination, duplicates from a mutating list are ignored, and a
     * page-cap or time-cap walk answers Failure rather than claiming absence.
     */
    private suspend fun findInAccount(apiKey: String, hash: String): AccountLookup {
        val wanted = hash.trim().lowercase()
        val seen = HashSet<Long>()
        val startedAt = System.currentTimeMillis()
        val pageTimes = mutableListOf<Long>()
        var offset = 0
        var page = 0
        while (page < LOOKUP_MAX_PAGES) {
            if (System.currentTimeMillis() - startedAt >= LOOKUP_BUDGET_MS) {
                return AccountLookup.Failure(
                    "mylist timeout",
                    page,
                    pageTimes.toList(),
                    System.currentTimeMillis() - startedAt
                )
            }
            page++
            val pageStartedAt = System.currentTimeMillis()
            // H4: bypass TorBox's cache on the first page only.
            // Hash-only: never paginate whole-account file lists for one hash.
            val pageQuery = if (offset == 0) {
                "bypass_cache=true&limit=$LOOKUP_PAGE_LIMIT&offset=$offset&files=false"
            } else {
                "limit=$LOOKUP_PAGE_LIMIT&offset=$offset&files=false"
            }
            val request = Request.Builder()
                .url("$MYLIST_URL?$pageQuery")
                .header("Authorization", "Bearer $apiKey")
                .build()
            // awaitResponse, not execute(): a cancelled walk must abort the exchange
            // rather than leave a write running behind the gone screen (spec S3).
            val outcome = try {
                awaitWithRetry(request).use { response ->
                    if (!response.isSuccessful) {
                        // Named, not swallowed (2026-12-03): a refused `mylist` used to
                        // leave the press with nothing to say, and the paste could not
                        // tell a rate limit from a missing torrent.
                        val named = failureName("mylist", response.code, response.body?.string())
                        Log.w(TAG, TorBoxRedaction.scrub(named))
                        TorBoxTrace.note("resolve · $named")
                        return@use AccountLookup.Failure(named)
                    }
                    val body = readBodyCapped(response, "mylist")
                    val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
                        ?: return@use AccountLookup.Failure("mylist page=$page malformed-envelope")
                    val success = (root["success"] as? JsonPrimitive)?.content
                    if (success != null && !success.trim().equals("true", ignoreCase = true)) {
                        return@use AccountLookup.Failure("mylist page=$page envelope-failure")
                    }
                    val data = root["data"] as? JsonArray
                        ?: return@use AccountLookup.Failure("mylist page=$page malformed-envelope")
                    val rawSize = data.size
                    val entries = parseTorrentRows(body)
                    entries.forEach { entry ->
                        if (seen.add(entry.id) &&
                            TorBoxCloudRules.sameHash(entry.hash, wanted)
                        ) {
                            return@use AccountLookup.Found(Torrent(entry.id, entry.files, entry.name))
                        }
                    }
                    if (rawSize < LOOKUP_PAGE_LIMIT) return@use AccountLookup.NotFound
                    offset += rawSize
                    null
                }
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                val outcomeClass = when {
                    error is java.net.SocketTimeoutException -> "timeout"
                    error is java.io.InterruptedIOException ->
                        if (error.message?.contains("timeout", ignoreCase = true) == true) {
                            "timeout"
                        } else {
                            "io:${error.javaClass.simpleName}"
                        }
                    error is java.util.concurrent.TimeoutException -> "timeout"
                    else -> "io:${error.javaClass.simpleName}"
                }
                val named = "mylist page=$page $outcomeClass"
                Log.w(TAG, TorBoxRedaction.scrub(named))
                TorBoxTrace.note("resolve · $named")
                AccountLookup.Failure(named)
            }
            pageTimes += System.currentTimeMillis() - pageStartedAt
            TorBoxTrace.note("resolve · mylist page=$page ms=${pageTimes.last()}")
            if (outcome != null) return stampLookup(outcome, page, pageTimes, startedAt)
            if (page == LOOKUP_MAX_PAGES) {
                val truncated = AccountLookup.Failure("mylist truncated")
                return stampLookup(truncated, page, pageTimes, startedAt)
            }
        }
        val truncated = AccountLookup.Failure("mylist truncated")
        return stampLookup(truncated, page, pageTimes, startedAt)
    }

    private const val LOOKUP_PAGE_LIMIT = 1000
    private const val LOOKUP_MAX_PAGES = 8
    private const val LOOKUP_BUDGET_MS = 8_000L
    private const val HYDRATE_BUDGET_MS = 12_000L

    /** The account entry for one torrent id, for its file list. */
    private suspend fun fetchTorrent(apiKey: String, torrentId: Long): Torrent? {
        // Parse keeps the torrent's own name for unconfirmed-result messages.
        // bypass_cache so a torrent created a moment ago is visible instead of
        // waiting out TorBox's own cache on this route.
        val request = Request.Builder()
            .url("$MYLIST_URL?id=$torrentId&bypass_cache=true")
            .header("Authorization", "Bearer $apiKey")
            .build()
        awaitWithRetry(request).use { response ->
            if (!response.isSuccessful) {
                val named = failureName("mylist?id", response.code, response.body?.string())
                Log.w(TAG, TorBoxRedaction.scrub(named))
                TorBoxTrace.note("resolve · $named")
                return null
            }
            val body = readBodyCapped(response, "mylist?id")
            val torrent = parseTorrent(body) ?: return null
            return if (torrent.id > 0) torrent else torrent.copy(id = torrentId)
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
     * Batch H3: the key travels in the Authorization header, never in a URL
     * query; the URL is safe to name and is still never logged. Batch H4 honors
     * a 429's Retry-After with a bounded wait and never retries 401/404.
     */
    private suspend fun requestDownloadUrl(
        apiKey: String,
        torrentId: Long,
        fileId: Int,
        story: ResolveStory,
        guard: (() -> String?)? = null
    ): String {
        val startedAt = System.currentTimeMillis()
        var lastFailure: Throwable? = null
        try {
            repeat(TorBoxBackoff.ATTEMPTS) { attempt ->
                story.dlAttempts = attempt + 1
                // delay, not Thread.sleep: this runs on a coroutine, and the wait
                // has to be cancellable like the calls around it (spec S3).
                if (attempt > 0) {
                    val retryAfter = (lastFailure as? Rejection)?.retryAfterMs
                    delay(
                        TorBoxBackoff.delayMs(
                            attempt,
                            retryAfter,
                            TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
                        )
                    )
                }
                // C7: recheck the captured identity before the first attempt
                // and after every backoff wait, before any network exchange.
                guard?.invoke()?.let { refusal -> throw DlIdentityRefused(refusal) }
                // Cancellable: Back must abort the exchange, not be swallowed
                // into "this attempt failed" and retried (Batch H4).
                runCatchingCancellable { requestDownloadOnce(apiKey, torrentId, fileId) }
                    .onSuccess { return it }
                    .onFailure {
                        lastFailure = it
                        // H4: auth refusal and missing-file answers never retry.
                        val message = it.message.orEmpty()
                        if (message.contains("HTTP 401") || message.contains("HTTP 404")) throw it
                    }
            }
            throw lastFailure ?: IllegalStateException("requestdl failed")
        } finally {
            story.dlMs += System.currentTimeMillis() - startedAt
        }
    }

    internal class DlIdentityRefused(val code: String) : Exception("refused:$code")

    private suspend fun requestDownloadOnce(apiKey: String, torrentId: Long, fileId: Int): String {
        val request = Request.Builder()
            .url("$REQUEST_DL_URL?torrent_id=$torrentId&file_id=$fileId&redirect=false")
            .header("Authorization", "Bearer $apiKey")
            .build()
        client.newCall(request).awaitResponse().use { response ->
            val text = readBodyCapped(response, "requestdl")
            if (!response.isSuccessful) {
                throw Rejection(failureName("requestdl", response.code, text)).also {
                    it.retryAfterMs = TorBoxBackoff.retryAfterMs(
                        response.header("Retry-After"),
                        maxRetryAfterMs = TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
                    )
                }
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
        story: ResolveStory,
        guard: (() -> String?)? = null
    ): String {
        val startedAt = System.currentTimeMillis()
        var lastFailure: Throwable? = null
        try {
            repeat(TorBoxBackoff.ATTEMPTS) { attempt ->
                story.dlAttempts = attempt + 1
                if (attempt > 0) {
                    val retryAfter = (lastFailure as? Rejection)?.retryAfterMs
                    delay(
                        TorBoxBackoff.delayMs(
                            attempt,
                            retryAfter,
                            TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
                        )
                    )
                }
                guard?.invoke()?.let { refusal -> throw DlIdentityRefused(refusal) }
                runCatchingCancellable { requestWebDownloadOnce(apiKey, webId, fileId) }
                    .onSuccess { return it }
                    .onFailure {
                        lastFailure = it
                        val message = it.message.orEmpty()
                        if (message.contains("HTTP 401") || message.contains("HTTP 404")) throw it
                    }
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
            .url("$WEB_REQUEST_DL_URL?web_id=$webId&file_id=$fileId&redirect=false")
            .header("Authorization", "Bearer $apiKey")
            .build()
        client.newCall(request).awaitResponse().use { response ->
            val text = readBodyCapped(response, "webdl requestdl")
            if (!response.isSuccessful) {
                throw Rejection(failureName("webdl requestdl", response.code, text)).also {
                    it.retryAfterMs = TorBoxBackoff.retryAfterMs(
                        response.header("Retry-After"),
                        maxRetryAfterMs = TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
                    )
                }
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
    class Rejection(
        reason: String
    ) : IllegalStateException(reason) {
        /** Bounded Retry-After for a 429 answer, in milliseconds. */
        var retryAfterMs: Long? = null
    }

    /** The reason to print for [error]: safe text for a [Rejection], else a type. */
    private fun reasonOf(error: Throwable): String =
        (error as? Rejection)?.message ?: error.javaClass.simpleName

    /** Batch H4: bounded Retry-After handling for list/fetch/create routes. */
    private suspend fun awaitWithRetry(request: Request): okhttp3.Response {
        var attempt = 0
        while (true) {
            val response = client.newCall(request).awaitResponse()
            if (response.code != 429 || attempt >= TorBoxBackoff.ATTEMPTS - 1) return response
            val retryAfter = TorBoxBackoff.retryAfterMs(
                response.header("Retry-After"),
                maxRetryAfterMs = TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
            )
            response.close()
            attempt++
            delay(
                TorBoxBackoff.delayMs(
                    attempt,
                    retryAfter,
                    TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
                )
            )
        }
    }

    private fun readBodyCapped(response: okhttp3.Response, route: String): String {
        val body = response.body ?: return ""
        val input = body.byteStream()
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            val left = (MAX_RESPONSE_BYTES - total).coerceAtLeast(0L).toInt()
            if (left <= 0) {
                Log.w(TAG, "$route body over cap")
                break
            }
            val take = minOf(read, left)
            out.write(buffer, 0, take)
            total += take
            if (take < read) {
                Log.w(TAG, "$route body over cap")
                break
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private const val MAX_RESPONSE_BYTES = 4L * 1024L * 1024L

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
    /** E3: whether [infoHash] is a v2/multihash value, never cast to `urn:btih:`. */
    fun isV2Hash(infoHash: String?): Boolean {
        val raw = infoHash?.trim()?.lowercase() ?: return false
        if (raw.startsWith("urn:btmh:")) return true
        val bare = raw.removePrefix("urn:btih:")
        if (Regex("^[0-9a-f]{64}$").matches(bare)) return true
        return Regex("^1220[0-9a-f]{64}$").matches(bare)
    }

    fun normalizedHash(infoHash: String?): String? {
        var raw = infoHash?.trim()?.lowercase().orEmpty()
        if (raw.startsWith("urn:btih:")) raw = raw.removePrefix("urn:btih:")
        // E3: validate by SHAPE, never length alone. Query/magnet characters
        // (`&`, `#`, `?`) cannot pass either shape check.
        if (HEX_HASH.matches(raw)) return raw
        if (BASE32_HASH.matches(raw)) {
            return base32ToHex(raw).takeIf { it.isNotEmpty() }
        }
        // v2 hashes (64 hex / urn:btmh) are never sent as urn:btih:.
        return null
    }

    /** E3/G4: extracts and validates the v1 infohash from a magnet link. */
    fun normalizedMagnetHash(magnet: String?): String? {
        val raw = magnet?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (raw.contains("urn:btmh:", ignoreCase = true)) return null
        val match = MAGNET_BTIH.find(raw) ?: return null
        return normalizedHash(match.groupValues[1])
    }

    private fun base32ToHex(text: String): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz234567"
        val out = StringBuilder()
        var buffer = 0
        var bits = 0
        text.forEach { ch ->
            val value = alphabet.indexOf(ch)
            if (value < 0) return ""
            buffer = (buffer shl 5) or value
            bits += 5
            while (bits >= 8) {
                bits -= 8
                out.append(String.format("%02x", (buffer shr bits) and 0xff))
            }
        }
        val hex = out.toString().take(40)
        return if (HEX_HASH.matches(hex)) hex else ""
    }

    private val HEX_HASH = Regex("^[0-9a-f]{40}$")
    private val BASE32_HASH = Regex("^[a-z2-7]{32}$")
    private val MAGNET_BTIH = Regex("xt=urn:btih:([^&\\s]+)", RegexOption.IGNORE_CASE)

    /**
     * The file a play should request (spec F1/F2/F3).
     *
     * Filename evidence now outranks the add-on index; the old assumption that
     * an index alone could be trusted is retired. Movie or context-less requests
     * keep the old order unchanged: fileIdx, filename hint, largest video,
     * largest file.
     *
     * Episode requests are filename-first and fail closed:
     *
     *  1. a video file whose name declares exactly the requested S/E;
     *  2. a multi-episode bundle or segment-equivalent file per [EpisodeScheme]
     *     (persisted factor, else factor-2 only with runtime <= 15 min);
     *  3. the hinted filename, only when it does not declare a different
     *     episode of the same season;
     *  4. the add-on's `fileIdx`, only when its filename does not contradict
     *     (F3: opaque names or other/absolute numbering are UNKNOWN and trusted);
     *  5. largest video whose name does not confidently declare DIFFERENT
     *     (the ambiguous no-file-match fallback, Batch D 2027-01-01);
     *     otherwise null. Wrong episode/show fixtures are still refused.
     *
     * Within a tier samples/extras are demoted, then the largest file wins, so
     * pack order cannot change the answer. A single video file is the one
     * tolerance: unlabeled plays, but a same-season different episode fails.
     */
    fun pickFile(
        files: List<TorrentFile>,
        fileIdx: Int?,
        filename: String?,
        request: TorBoxRequest? = null,
        scheme: EpisodeScheme = EpisodeScheme.ONE_TO_ONE
    ): TorrentFile? = pickFileResult(files, fileIdx, filename, request, scheme)?.file

    fun pickFileResult(
        files: List<TorrentFile>,
        fileIdx: Int?,
        filename: String?,
        request: TorBoxRequest? = null,
        scheme: EpisodeScheme = EpisodeScheme.ONE_TO_ONE
    ): PickResult? {
        if (files.isEmpty()) return null
        val episodeRequest = request?.takeIf { it.isEpisode }
            ?: return pickMovie(files, fileIdx, filename)

        val season = episodeRequest.season ?: return null
        val episode = episodeRequest.episode ?: return null
        val effective = effectiveScheme(episodeRequest, scheme)
        // E5: samples/extras and non-video files never enter the episode pool.
        val videos = files.filter {
            TorBoxCloudRules.isVideo(it.name) && !isExtraName(it.name)
        }
        if (videos.isEmpty()) return null
        val ranked = videos.sortedWith(
            compareByDescending<TorrentFile> { it.size }
                .thenBy { it.id }
                .thenBy { it.name }
        )
        val parsed = ranked.map { it to EpisodeMatch.declaredIn(it.name) }

        // 1. Filename-declared exact match. E5: when one of the exact files is
        // the caller's chosen fileIdx (e.g. 720p instead of the remux), honor it.
        val exact = parsed.filter { (_, declared) -> declaresExact(declared, season, episode) }
        exact.firstOrNull { (file, _) -> fileIdx != null && file.id == fileIdx }
            ?.let { (file, declared) -> return PickResult(file, "match", declared) }
        exact.firstOrNull()
            ?.let { (file, declared) -> return PickResult(file, "match", declared) }

        // 2. Multi-episode bundle or segment-equivalent match.
        val equivalent = parsed.filter { (file, declared) ->
            isEquivalent(file, declared, season, episode, effective)
        }
        equivalent.firstOrNull { (file, _) -> fileIdx != null && file.id == fileIdx }
            ?.let { (file, declared) -> return PickResult(file, "equivalent", declared) }
        equivalent.firstOrNull()
            ?.let { (file, declared) -> return PickResult(file, "equivalent", declared) }

        // Single video tolerance: unlabeled plays; same-season different fails.
        if (videos.size == 1) {
            val (file, declared) = parsed.first()
            if (declared == null) return PickResult(file, "single", null)
            if (contradicts(file, declared, season, episode, effective)) return null
            return PickResult(file, "single", declared)
        }

        // 3. Hinted filename, only when it does not declare a different ep.
        if (!filename.isNullOrBlank()) {
            parsed.firstOrNull { (file, declared) ->
                hintMatches(file.name, filename) &&
                    !contradicts(file, declared, season, episode, effective)
            }?.let { (file, declared) -> return PickResult(file, "hint", declared) }
        }

        // 4. Add-on fileIdx, only when the filename does not contradict (F3).
        if (fileIdx != null) {
            val indexed = files.firstOrNull { it.id == fileIdx }
            if (indexed != null && videos.any { it.id == indexed.id }) {
                val declared = EpisodeMatch.declaredIn(indexed.name)
                if (!contradicts(indexed, declared, season, episode, effective)) {
                    return PickResult(indexed, "index", declared)
                }
            }
        }

        // 5. Fail closed: a multi-file pack with no confident S/E match is
        // ambiguous. Never guess the largest video on an episode request; the
        // viewer can pick a file manually.
        return null
    }

    /** Movie/context-less request: today's order, unchanged (F2). */
    private fun pickMovie(
        files: List<TorrentFile>,
        fileIdx: Int?,
        filename: String?
    ): PickResult? {
        fun playable(file: TorrentFile): Boolean =
            TorBoxCloudRules.isVideo(file.name) && !isExtraName(file.name)
        // E5: fileIdx is verified as a FILE ID, never a list index, and a
        // sample or non-video file id is never played as the movie.
        if (fileIdx != null) {
            files.firstOrNull { it.id == fileIdx && playable(it) }?.let {
                return PickResult(it, "movie", EpisodeMatch.declaredIn(it.name))
            }
        }
        if (!filename.isNullOrBlank()) {
            val wanted = filename.trim()
            val base = baseName(wanted)
            files.firstOrNull {
                playable(it) && it.name.equals(wanted, ignoreCase = true)
            }?.let {
                return PickResult(it, "movie", EpisodeMatch.declaredIn(it.name))
            }
            files.firstOrNull {
                playable(it) && baseName(it.name).equals(base, ignoreCase = true)
            }?.let {
                return PickResult(it, "movie", EpisodeMatch.declaredIn(it.name))
            }
        }
        val picked = files.filter(::playable).maxByOrNull { it.size }
        return picked?.let { PickResult(it, "movie", EpisodeMatch.declaredIn(it.name)) }
    }

    private fun effectiveScheme(request: TorBoxRequest, scheme: EpisodeScheme): EpisodeScheme {
        if (scheme.kind != SchemeKind.ONE_TO_ONE) return scheme
        val runtime = request.runtimeMinutes
        return if (runtime != null && runtime in 1..15) {
            EpisodeScheme(SchemeKind.SEGMENTS_PER_FILE, 2)
        } else {
            EpisodeScheme.ONE_TO_ONE
        }
    }

    /** Persisted show scheme, else the runtime-corroborated factor-2 guard. */
    private fun schemeFor(context: Context, request: TorBoxRequest): EpisodeScheme {
        if (!request.isEpisode) return EpisodeScheme.ONE_TO_ONE
        val parent = request.parentId?.trim().orEmpty()
        val parentTmdb = parent.removePrefix("tmdb:")
            .takeIf { parent.startsWith("tmdb:") }?.toIntOrNull()
        val stable = EpisodeSchemeStore.stableShowId(request.parentId, request.tmdbId ?: parentTmdb)
        val persisted = EpisodeSchemeStore.getForQuery(
            context = context,
            stableShowId = stable,
            requestedEpisode = request.episode
        )
        if (persisted.kind != SchemeKind.ONE_TO_ONE) return persisted
        val runtime = request.runtimeMinutes
        return if (runtime != null && runtime in 1..15) {
            EpisodeScheme(SchemeKind.SEGMENTS_PER_FILE, 2)
        } else {
            EpisodeScheme.ONE_TO_ONE
        }
    }

    private fun declaresExact(declared: EpisodeMatch.Declared?, season: Int, episode: Int): Boolean =
        declared != null && !declared.isMultiEpisode && declared.episode == episode &&
            (declared.season == null || declared.season == season)

    private fun isEquivalent(
        file: TorrentFile,
        declared: EpisodeMatch.Declared?,
        season: Int,
        episode: Int,
        scheme: EpisodeScheme
    ): Boolean {
        if (declared == null) return false
        if (declared.season != null && declared.season != season) return false
        bundledEpisodeNumbers(baseName(file.name))?.let { bundle ->
            if (episode in bundle) return true
        }
        if (declared.isMultiEpisode) return false
        if (scheme.kind == SchemeKind.ONE_TO_ONE) return false
        return scheme.fileHolds(declared.episode, episode)
    }

    internal fun cloudFileContradicts(
        match: CloudMatch,
        stream: Stream,
        request: TorBoxRequest?
    ): Boolean {
        if (request == null || !request.isEpisode) return false
        val season = request.season ?: return false
        val episode = request.episode ?: return false
        val declared = EpisodeMatch.declaredIn(match.fileName)
            ?: EpisodeMatch.declared(stream)
            ?: return false
        if (declared.isMultiEpisode) {
            val bundle = bundledEpisodeNumbers(baseName(match.fileName))
            if (bundle != null && episode in bundle) return false
            return true
        }
        if (declared.season != null && declared.season != season) return true
        return !declared.contains(episode)
    }

    private fun contradicts(
        file: TorrentFile,
        declared: EpisodeMatch.Declared?,
        season: Int,
        episode: Int,
        scheme: EpisodeScheme
    ): Boolean {
        if (declared == null) return false
        if (isEquivalent(file, declared, season, episode, scheme)) return false
        // C1/C2/D1: a multi-episode pack, an other-season declaration or a
        // bare mismatch contradicts the request unless equivalence proved it.
        if (declared.isMultiEpisode) return true
        if (declared.season != null && declared.season != season) return true
        if (declared.season == null) return !declared.contains(episode)
        return !declared.contains(episode)
    }

    private fun hintMatches(candidate: String, filename: String): Boolean {
        val wanted = filename.trim()
        if (candidate.equals(wanted, ignoreCase = true)) return true
        return baseName(candidate).equals(baseName(wanted), ignoreCase = true)
    }

    private fun baseName(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\')

    private fun isExtraName(name: String): Boolean =
        TorBoxCloudRules.isSampleOrExtra(name)

    private fun playedLinkLine(pick: PickResult): String {
        val declared = EpisodeMatch.declaredLabel(pick.declared) ?: "none"
        // H2: no file (or torrent) id reaches the trace.
        return "resolve · playing TorBox link " +
            "(declared=$declared verdict=${pick.verdict})"
    }

    private fun noteNoFileMatch(torrent: Torrent, request: TorBoxRequest, story: ResolveStory) {
        story.outcome = OUTCOME_NO_FILE_MATCH
        story.pick = "none"
        TorBoxTrace.note(
            "resolve · no file declares ${request.seasonEpisodeLabel} " +
                "(files=${torrent.files.size} declared=${declaredSummary(torrent.files)})"
        )
    }

    private fun declaredSummary(files: List<TorrentFile>): String {
        val videoFiles = files.filter { TorBoxCloudRules.isVideo(it.name) }
        val pool = videoFiles.ifEmpty { files }
        val labels = pool.mapNotNull { EpisodeMatch.declaredLabel(EpisodeMatch.declaredIn(it.name)) }
            .distinct()
            .sorted()
        if (labels.isEmpty()) return "none"
        val capped = labels.take(MAX_DECLARED_LABELS)
        val more = labels.size - capped.size
        return capped.joinToString(",") + if (more > 0) "+$more" else ""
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
    fun parseTorrent(body: String): Torrent? =
        parseTorrentRows(body).firstOrNull()?.let { row ->
            Torrent(row.id, row.files, row.name)
        }

    private data class TorrentRow(
        val hash: String,
        val id: Long,
        val files: List<TorrentFile>,
        val name: String
    )

    private fun parseTorrentRows(body: String): List<TorrentRow> {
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
            val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            TorrentRow(hash, id, parseFiles(obj["files"]), name)
        }
    }

    /** Every torrent in a `mylist` answer, as (hash, id, files). */
    fun parseTorrentList(body: String): List<Triple<String, Long, List<TorrentFile>>> =
        parseTorrentRows(body).map { row -> Triple(row.hash, row.id, row.files) }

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
