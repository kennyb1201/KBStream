package com.kennyb1201.kbstream.data.youtube

/**
 * The state of the trailer pipeline's PO-token layer, for the in-app
 * Diagnostics report.
 *
 * This component carries maintenance in a way the rest of the trailer stack
 * does not: BotGuard changes without notice, and token binding rules have
 * shifted before. The mitigation is structural - failure degrades to today's
 * behavior - but a silent upstream break must be visible in ONE field capture
 * instead of a user report. So the report says, per context, whether the last
 * mint produced a token, whether it came from the cache, or the class of what
 * went wrong; how long the mint took; how the page's visitor relates to the one
 * the request was scraped with (`match`, `adopted` - the usual case - or
 * `unknown`); and whether the last resolve's URLs actually carried `pot`, signed
 * by which client.
 *
 * The lines OUTLIVE the refusal that drops the tokens. Clearing them there - as
 * this did at first - erased the evidence at the exact moment it mattered: the
 * field capture showed one `pot.cache: cleared` line and nothing about how the
 * tokens that were just refused had been obtained, or whether they had been
 * spent at all. The refusal therefore stamps the resolve line
 * (`invalidatedAfter=true`) and leaves every recorded fact in place.
 *
 * Never the token itself. A PO token is a live credential for this device's
 * session and this report is copied to a clipboard and pasted into a chat.
 */
object PoTokenTrace {

    /** Appended to the resolve line by [recordInvalidated], once. */
    internal const val INVALIDATED_FLAG = "invalidatedAfter=true"

    /** The event line a refusal leaves behind. */
    internal const val CLEARED_EVENT = "pot.cache: cleared"

    /** [recordWarm]'s vocabulary: no page, a page loading, a page holding tokens. */
    internal const val WARM_COLD = "cold"
    internal const val WARM_WARMING = "warming"
    internal const val WARM_READY = "ready"

    private val contextLines = LinkedHashMap<String, String>()

    private var resolveLine: String? = null

    /** Which trailer SOURCE the last hand-over came from (see [recordTrailerSource]). */
    private var sourceLine: String? = null

    /**
     * The pre-warm's state, always printable: an unset line reads `state=cold`,
     * which is a fact too (this box never warmed).
     */
    private var warmLine: String? = null

    /**
     * The last thing that happened to the warm PAGE (ANDROID-1Z, F5).
     *
     * `pot.warm` says whether a page is holding tokens. It cannot say whether a
     * WebView with a live YouTube document was resident while the app was idle on
     * Home - which is the question the ANR paste could not answer. One line, one
     * shape: `pot.page: event=parked residentMs=1200s document=blank`.
     */
    private var warmPageLine: String? = null

    /**
     * How long the last resolve actually blocked on minting (0.9.408).
     *
     * `pot.gvs: state=minted latency=7241ms` cannot be read on its own. The
     * resolver's GVS budget is 6 s and a provider-level mint is allowed 10 s, so
     * a mint recorded at 7241 ms may have finished AFTER the resolve stopped
     * waiting: the token was minted, was never handed to the request, and the
     * cost the viewer felt was the 6 s cut-off rather than the 7.2 s. The two
     * lines together settle it - this one is the wait, that one is the mint - and
     * only this one is a playback latency.
     */
    private var mintLine: String? = null

    private var eventLine: String? = null

    /**
     * The one line a trailer boundary death leaves behind (see
     * [recordTrailerDeath]). Null on a session no trailer died in, so an
     * ordinary capture stays exactly as short as it was.
     */
    private var deathLine: String? = null

    /** The signing client of the last resolve, for the resume path. */
    private var lastResolveClient: String? = null

    /** The source shape the last resolve returned: hls | adaptive | progressive. */
    private var lastResolveKind: String? = null

    /**
     * The chunk range a googlevideo read died in, when one did (see
     * [recordChunkDeath]). Held as its own fact rather than folded into
     * [deathLine] because the hero writes that line, and it writes it a moment
     * after the throw - the offset has to survive that gap.
     */
    private var chunkDeath: ChunkDeath? = null

    /**
     * What one MOUNTED trailer source carried, as it was when it mounted.
     *
     * [client] is the client that signed the mounted source, or null for the
     * NewPipe/Piped fallback, which names no InnerTube client and carries no
     * InnerTube tokens.
     */
    data class MountTokens(
        val client: String?,
        val playerToken: Boolean,
        val pot: Boolean
    ) {
        /** True for the fallback: no InnerTube client signed this mount. */
        val fallback: Boolean get() = client.isNullOrBlank()
    }

    /**
     * The mount-time snapshots, by `videoId` and signing client.
     *
     * Keyed by BOTH, and populated when a source is handed over for playback
     * rather than when the resolve line is written, because that is the only
     * spelling that survives the case this exists for
     * (2026-11-05, Onn): an `android_vr` progressive mount died at 15.2 s and a
     * replacement `client android` played. The replacement's resolve overwrites
     * [resolveLine] - by design, it is the latest resolve - so the death line
     * had no token state at all, and the ONE fact that tells the pot wall from
     * the player-token wall from a fallback death was gone by the time the
     * capture was pasted. A per-client key means the replacement cannot
     * overwrite the dead mount's pair; they are different entries.
     *
     * Bounded: a long session resolves a trailer per hero rotation, and this
     * map outlives the launcher's bounded source cache. The eldest entry goes
     * when the cap is reached; the cap is above that cache's, so an entry that
     * can still be served back and die is still here.
     */
    private val mountTokens = LinkedHashMap<String, MountTokens>()

    /**
     * The source most recently mounted for a video, by video.
     *
     * Only one source is mounted per video at a time, and the fallback has no
     * client to be keyed by - the first half of [mountTokensFor]'s answer.
     */
    private val lastMount = LinkedHashMap<String, MountTokens>()

    /**
     * A failed chunk read, in the terms a capture needs to act on it.
     *
     * [videoId] is read from the signed URL's own `id` parameter, so a
     * full-player failure for one clip can never be quoted as another's; it is
     * null when the URL carried none. [totalBytes] is the length the chunker
     * believed at that moment (null when the server never said), which is what
     * turns the offset into a media-time skip on the resume side.
     */
    data class ChunkDeath(
        val videoId: String?,
        val offsetBytes: Long,
        val totalBytes: Long?,
        val reason: String
    )

    /**
     * Records the last state of one context.
     *
     * [state] is [PoTokenState]'s vocabulary (`none | minted | cached |
     * failed:<class>`), [latencyMs] how long the mint took when there was one,
     * [bind] how the page's visitor relates to the request's (`match | adopted |
     * unknown`), and [spent] whether the token was handed to the resolve. Null
     * when it is not the question being answered (a pre-warm caches, it does not
     * spend).
     */
    @Synchronized
    fun record(
        context: PoTokenContext,
        state: String,
        latencyMs: Long? = null,
        bind: String? = null,
        spent: Boolean? = null,
        source: String? = null
    ) {
        val line = StringBuilder("pot.${context.label}: state=$state")
        if (latencyMs != null && latencyMs >= 0L) line.append(" latency=${latencyMs}ms")
        if (bind != null) line.append(" bind=$bind")
        // Stated both ways on purpose: "state=minted bind=adopted" alone leaves
        // the next question - was it actually used for the request? - unanswered,
        // and a capture must be able to say "spent under an adopted identity"
        // without inference.
        if (spent != null) line.append(" spent=${if (spent) "yes" else "no"}")
        // Where the token came from: the pre-warmed page or a mint the resolve
        // ran itself. The next capture has to be able to say "the resolve spent a
        // warm token" without inferring it from a latency.
        if (source != null) line.append(" source=$source")
        contextLines[context.label] = line.toString()
    }

    /**
     * Records how long a resolve blocked on minting, and whether the GVS mint
     * returned inside the budget it was given.
     *
     * [gvsInBudget] is "the resolve got a GVS token within [budgetMs]", which is the
     * half a capture cannot infer from `pot.gvs`: a mint that reports `minted`
     * at a latency above this budget arrived after the resolve had already gone
     * on, so it decorated nothing.
     */
    private var mintWaitMs: Long = -1L
    private var mintBudgetMs: Long = 0L
    private var mintGvsInBudget: Boolean = false
    private var mintGvsMs: Long = -1L
    private var mintPlayerMs: Long = -1L
    private var mintRemintMs: Long = -1L
    private val mintClientTimings = StringBuilder()

    private fun rebuildMintLine() {
        if (mintWaitMs < 0L) return
        mintLine = buildString {
            append("pot.mint: resolve waited ").append(mintWaitMs).append("ms")
            append(" budget=").append(mintBudgetMs).append("ms")
            append(" gvs=").append(if (mintGvsInBudget) "in-budget" else "none")
            append(" gvsMs=").append(mintGvsMs)
            append(" playerMs=").append(mintPlayerMs)
            append(" remintMs=").append(mintRemintMs)
            if (mintClientTimings.isNotEmpty()) append(" clients=").append(mintClientTimings)
        }
    }

    @Synchronized
    fun recordMintWait(
        waitedMs: Long,
        budgetMs: Long,
        gvsInBudget: Boolean,
        gvsMs: Long = -1L,
        playerMs: Long = -1L
    ) {
        mintWaitMs = waitedMs
        mintBudgetMs = budgetMs
        mintGvsInBudget = gvsInBudget
        mintGvsMs = gvsMs
        mintPlayerMs = playerMs
        rebuildMintLine()
    }

    @Synchronized
    fun recordRemintWait(remintMs: Long) {
        mintRemintMs = remintMs
        rebuildMintLine()
    }

    @Synchronized
    fun recordClientTiming(client: String, ms: Long) {
        if (mintClientTimings.isNotEmpty()) mintClientTimings.append(',')
        mintClientTimings.append(client).append('=').append(ms).append("ms")
        rebuildMintLine()
    }

    /**
     * Records where the pre-warm stands.
     *
     * [playerToken] is whether a cached player-context token is in hand at this
     * moment - the one half of the warm state that outlives the page, and the
     * half a resolve can spend with no mint at all. Null when it is not the
     * question being answered (the `warming` state).
     */
    @Synchronized
    fun recordWarm(state: String, playerToken: Boolean? = null) {
        warmLine = buildString {
            append("pot.warm: state=$state")
            if (playerToken != null) append(" playerToken=${if (playerToken) "yes" else "no"}")
        }
    }

    /**
     * Records one warm-page lifecycle event (ANDROID-1Z, F5): `created`,
     * `parked`, `expired`, `released` or `skipped-pressure`.
     *
     * [residentMs] is how long the page had been alive when it ended, [detail] a
     * short non-secret word (the trim level, the headroom percent). No URLs, no
     * tokens, no visitor data: this line is copied into a chat.
     */
    @Synchronized
    fun recordWarmPage(event: String, residentMs: Long? = null, detail: String? = null) {
        warmPageLine = buildString {
            append("pot.page: event=$event")
            if (residentMs != null && residentMs >= 0) append(" residentMs=$residentMs")
            if (detail != null) append(" detail=$detail")
        }
    }

    /**
     * Whether the last resolve's player request and stream URLs carried tokens.
     *
     * [client] is the signing client key of the returned source: the client
     * whose UA signs the URL that died is the first thing a field capture has
     * to name, because a dead stream on a tv/ios-signed source and a dead one
     * on an android-signed source are different problems.
     */
    @Synchronized
    fun recordResolve(
        videoId: String,
        playerToken: Boolean,
        pot: Boolean,
        client: String? = null,
        /** The shape the resolve returned: `hls`, `adaptive` or `progressive`. */
        kind: String? = null
    ) {
        lastResolveClient = client?.takeIf { it.isNotBlank() }
        lastResolveKind = kind?.takeIf { it.isNotBlank() }
        resolveLine = buildString {
            append("pot.resolve: video=$videoId playerToken=$playerToken pot=$pot")
            if (!client.isNullOrBlank()) append(" client=$client")
            if (!kind.isNullOrBlank()) append(" kind=$kind")
        }
    }

    /**
     * The client that signed the most recent resolve's URLs, or null.
     *
     * Read by a trailer that died at its first chunk boundary: the resume has
     * to exclude the client whose URL class refused every offset read, and this
     * is the only record of which one that was.
     */
    @Synchronized
    fun resolveClient(): String? = lastResolveClient

    /** The most recent resolve's source shape (`hls`/`adaptive`/`progressive`). */
    @Synchronized
    fun resolveKind(): String? = lastResolveKind

    /**
     * Records which TRAILER SOURCE the last hand-over came from.
     *
     * The resolve line above names the YouTube client and format, which says
     * nothing when the source was not YouTube's at all: an IMDb trailer plays as
     * one progressive MP4 and would otherwise read as `kind=progressive` with no
     * client, exactly like a NewPipe/Piped fallback. A field report asking
     * "did it use IMDb?" then has no line to read, so this one says it in the
     * report's own vocabulary: `imdb-mp4` or `imdb-hls`, with the id, height and
     * host. Never a signature or a query string.
     *
     * Only the IMDb leg writes it; a YouTube hand-over leaves it as it was (the
     * resolve line is that source's own record).
     */
    @Synchronized
    fun recordTrailerSource(line: String) {
        sourceLine = "trailer.source: " + line.trim()
    }

    /**
     * Records the chunk range a googlevideo read or open died in.
     *
     * Called from the chunked data source itself, at the moment it stops
     * retrying - the one place the byte offset, the stream length and the
     * reason still exist. Observation only: nothing in the retry, chunk-size or
     * backoff logic reads this back, so VOD playback is unchanged.
     *
     * It has a line of its own in [lines] (`trailer.chunk:`) AS WELL as being
     * quoted on the death line: a death line is rewritten by every answer to
     * the retry it asked for, and the chunk record is independent evidence that
     * must survive that. One clip's offset is never attributed to another
     * ([chunkDeathFor] does the matching).
     */
    @Synchronized
    fun recordChunkDeath(
        videoId: String?,
        offsetBytes: Long,
        totalBytes: Long?,
        reason: String
    ) {
        chunkDeath = ChunkDeath(
            videoId = videoId?.takeIf { it.isNotBlank() },
            offsetBytes = offsetBytes.coerceAtLeast(0L),
            totalBytes = totalBytes?.takeIf { it > 0L },
            reason = reason
        )
    }

    /**
     * The recorded chunk death, when it belongs to [videoId].
     *
     * Equality, not "the most recent one": a trailer that dies after the full
     * player failed on a different clip must not inherit that clip's offset.
     * Null when either side is unknown - a death with no chunk record is said
     * to have none rather than attributed to a guess.
     */
    @Synchronized
    fun chunkDeathFor(videoId: String?): ChunkDeath? {
        val recorded = chunkDeath ?: return null
        val wanted = videoId?.takeIf { it.isNotBlank() } ?: return null
        return recorded.takeIf { it.videoId == wanted }
    }

    /**
     * Records that a source is being handed to the player, with the token state
     * it carries at this moment.
     *
     * Called from the launcher at each of the three places a source is handed
     * over for playback - an InnerTube winner, a source served from the cache,
     * and the NewPipe/Piped fallback - and NOT from the resolve itself: a resolve
     * the gate refuses (a tokenless InnerTube winner) never reaches a player and
     * must leave no snapshot, or a fallback death would read back that refused
     * source's `pot=false` and be quoted as "a tokenless mount died", which is a
     * different bug entirely.
     *
     * A cache hit re-records the pair the source was CACHED with, so a mount
     * served from a URL signed ten minutes ago reports the tokens of that mint,
     * never the latest one.
     */
    @Synchronized
    fun recordMount(videoId: String, client: String?, playerToken: Boolean, pot: Boolean) {
        val id = videoId.takeIf { it.isNotBlank() } ?: return
        val mounted = MountTokens(
            client = client?.takeIf { it.isNotBlank() },
            playerToken = playerToken,
            pot = pot
        )
        lastMount[id] = mounted
        trimMounts(lastMount)
        val key = mounted.client ?: return
        mountTokens[mountKey(id, key)] = mounted
        trimMounts(mountTokens)
    }

    /**
     * The token state of the source that died, or null when none is recorded.
     *
     * The exact (video, [client]) snapshot is the answer whenever there is one:
     * that is the mount that is dying, whatever the latest resolve says. When
     * the caller's client never mounted this video - it is the latest resolve's
     * client rather than the mount's (the fallback names none, so a fallback
     * mount is reported under whatever resolved last) - the source most
     * recently mounted for the video is, and it says `fallback=true` on the line.
     *
     * Null when neither is known: a death is never given another source's
     * tokens, and an unknown is printed as an absence, not as `false`.
     */
    @Synchronized
    fun mountTokensFor(videoId: String?, client: String?): MountTokens? {
        val id = videoId?.takeIf { it.isNotBlank() } ?: return null
        val key = client?.takeIf { it.isNotBlank() }
        if (key != null) mountTokens[mountKey(id, key)]?.let { return it }
        return lastMount[id]
    }

    private fun mountKey(videoId: String, client: String): String =
        videoId + '\u0000' + client

    private fun trimMounts(snapshots: LinkedHashMap<String, MountTokens>) {
        while (snapshots.size > MAX_MOUNT_SNAPSHOTS) {
            snapshots.remove(snapshots.keys.first())
        }
    }

    /**
     * Records a trailer that died mid-play.
     *
     * The field case this exists for (2026-10-22: every trailer, every device,
     * at the first boundary past the initially-probed bytes) left NO line
     * anywhere in the report: the death is a soft one, the identity classifier
     * fires, and the session ends without a card. One capture had to be able to
     * say which client's URL class died, how far it got, and whether the
     * re-resolve with a different client recovered it.
     *
     * [resume] is the report's own CLOSED vocabulary - these values and no
     * others, because a capture has to be readable without knowing the code:
     *
     *  - `pending` - a replacement resolve was requested and no outcome is known
     *    yet. The only value that may describe an in-flight resume; a bare
     *    `none` must never stand in for it (it read exactly like "no resume was
     *    ever asked for", which is how the 2026-10-28 capture lost the thread).
     *  - `client <key> ok` - the replacement resolved and mounted.
     *  - `client <key> died` - a later identity-classified death, after which the
     *    video is blocked for the session (the ladder is exhausted).
     *  - `none: no other client` - the replacement resolve COMPLETED with no
     *    source from any remaining client.
     *  - `cancelled` - the requested resolve was cancelled (effect restart, scope
     *    cancellation, activity finishing) before its outcome was known. The
     *    request is still owed, never lost.
     *  - `blocked` - the resolve early-returned because the video was already
     *    blocked while a resume was owed. A bug state; its presence is a report.
     *  - `replacement ended` / `replacement failed` - the mounted replacement
     *    died in a shape the identity classifier does not catch (silent
     *    `STATE_ENDED`, the rebuffer watchdog, any non-identity error), so the
     *    death line names the resume instead of leaving the request's own line.
     *
     * Never a URL and never a token.
     *
     * The 2026-10-30 report (Detail hero, "dies at ~20 s on both attempts, same
     * spot") arrived with ZERO trailer lines in either paste, and the reason was
     * the surface, not the trace: the phone's hero never wrote one. It does now,
     * and the line carries what settles that report on its own - where it died,
     * which chunk range, which format, and which retry it was:
     *
     *  - [itag]/[chunkOffsetBytes]/[chunkTotalBytes]/[attempt] render only when
     *    the caller knows them. A capture must not read an invented itag as a
     *    fact, and the surfaces that predate this (the full player's trailer
     *    session) keep the line they always wrote.
     *  - [attempt] is 0 for the first play and 1.. for a retry; [change] says
     *    what that retry changed - `first`, `same` for an identical re-sign, or
     *    `class:<key>` when it re-resolved excluding the class that died.
     *
     * And it now carries the token state of the source that died (see
     * [recordMount]): `playerToken=` / `pot=` with the resolve line's own
     * spelling, plus `fallback=true` when the mount was the NewPipe/Piped
     * fallback. Read from the mount, never from the latest resolve - the two are
     * allowed to disagree, and on 2026-11-05 they did.
     *
     * One more `resume` value joins the closed vocabulary above:
     * `none: retries spent` - the ladder had no untried class left and the one
     * identical replay was already spent, so no replacement was requested at
     * all. It is the line that says "this is as far as the retry rules go".
     *
     * ONE line per death, WHOLESALE overwritten: a death and the answer to the
     * retry it asked for are the same event, so the second call replaces the
     * first rather than adding a line. That is why a caller answering a retry
     * must pass the DYING mount's [kind]/[itag]/[chunkOffsetBytes]/
     * [chunkTotalBytes] again - carried on its own pending record - and must not
     * read them off the replacement it just resolved: the replacement describes
     * the fix, and a capture needs the failure. Only `resume=` is the answer's
     * own (it names the client that signed the replacement).
     */
    @Synchronized
    fun recordTrailerDeath(
        videoId: String,
        client: String?,
        kind: String?,
        positionMs: Long,
        durationMs: Long,
        resume: String,
        /** The `itag` of the format that died, when its URL named one. */
        itag: String? = null,
        /** Which attempt this death belongs to: 0 is the first play. */
        attempt: Int? = null,
        /** What the retry that produced this attempt changed (see above). */
        change: String? = null,
        /** The chunk byte offset the read died at, when the chunker recorded one. */
        chunkOffsetBytes: Long? = null,
        /** The stream's length in bytes at that moment, or null when unknown. */
        chunkTotalBytes: Long? = null
    ) {
        val who = client?.takeIf { it.isNotBlank() } ?: "unknown"
        val shape = kind?.takeIf { it.isNotBlank() } ?: "unknown"
        val length = if (durationMs > 0L) durationMs.toString() else "?"
        val mounted = mountTokensFor(videoId, client)
        deathLine = buildString {
            append("trailer.death: video=$videoId client=$who kind=$shape")
            // Only when a mount was recorded: a capture must not read an
            // invented pair as a fact, and every surface that predates this
            // still writes exactly the line it always wrote.
            if (mounted != null) {
                append(" playerToken=${mounted.playerToken} pot=${mounted.pot}")
                if (mounted.fallback) append(" fallback=true")
            }
            itag?.takeIf { it.isNotBlank() }?.let { append(" itag=$it") }
            append(" at=${positionMs.coerceAtLeast(0L)}/$length")
            if (chunkOffsetBytes != null) {
                append(" chunk=${chunkOffsetBytes.coerceAtLeast(0L)}")
                append("/${chunkTotalBytes?.takeIf { it > 0L } ?: "?"}")
            }
            if (attempt != null) {
                append(" retry=${attempt.coerceAtLeast(0)}")
                change?.takeIf { it.isNotBlank() }?.let { append("/$it") }
            }
            append(" resume=$resume")
        }
    }

    /**
     * The cache was thrown away because the identity was refused.
     *
     * Keeps [contextLines] and [resolveLine] exactly as they were - a refusal is
     * usually the ONLY interesting event in a capture, and it is the one that
     * used to delete everything worth reading - and stamps the resolve so the
     * order ("this resolve ran, then the identity was refused") is legible.
     */
    @Synchronized
    fun recordInvalidated() {
        resolveLine = resolveLine?.let { line ->
            if (line.contains(INVALIDATED_FLAG)) line else "$line $INVALIDATED_FLAG"
        }
        eventLine = CLEARED_EVENT
    }

    /**
     * Oldest-first, stable order: the two contexts, the resolve, the pre-warm,
     * then events, then the trailer's death and the chunk death that preceded it
     * (see [recordChunkDeath] for why that range gets a line of its own).
     *
     * The pre-warm line is printed even when it was never recorded, as
     * `state=cold`: a capture from a device that never warmed has to be able to
     * say so rather than leave the reader to notice the absence.
     */
    @Synchronized
    fun lines(): List<String> = buildList {
        PoTokenContext.values().forEach { context ->
            contextLines[context.label]?.let { add(it) }
        }
        resolveLine?.let { add(it) }
        sourceLine?.let { add(it) }
        add(warmLine ?: "pot.warm: state=$WARM_COLD")
        warmPageLine?.let { add(it) }
        eventLine?.let { add(it) }
        mintLine?.let { add(it) }
        deathLine?.let { add(it) }
        // Standalone, after the death line and independent of it: the death
        // line is overwritten by every answer to its retry (a chunk read that
        // died on the first mount, then a replacement that resolved, is ONE
        // death line), so quoting the offset only there lost it precisely when
        // a retry worked. Absence still means "no chunk record" - nothing here
        // invents a range, and this is only printed for the clip it was
        // recorded for.
        chunkDeath?.let { chunk ->
            add(
                "trailer.chunk: video=${chunk.videoId ?: "?"} " +
                    "offset=${chunk.offsetBytes}/${chunk.totalBytes ?: "?"} " +
                    "reason=${chunk.reason}"
            )
        }
    }

    /** Test seam. */
    @Synchronized
    fun clear() {
        contextLines.clear()
        resolveLine = null
        sourceLine = null
        warmLine = null
        warmPageLine = null
        mintLine = null
        eventLine = null
        deathLine = null
        chunkDeath = null
        lastResolveClient = null
        lastResolveKind = null
        mountTokens.clear()
        lastMount.clear()
    }

    /**
     * How many mount-time snapshots are kept. Above the launcher's own source
     * cache (100), so a source that can still be served back and die still has
     * its snapshot here.
     */
    private const val MAX_MOUNT_SNAPSHOTS = 128
}
