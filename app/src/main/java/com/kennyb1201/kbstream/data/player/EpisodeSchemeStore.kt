package com.kennyb1201.kbstream.data.player

import android.content.Context
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.tvdb.TvdbOrderStore
import com.kennyb1201.kbstream.domain.streamengine.EpisodeMatch

/**
 * Remembers the [EpisodeScheme] detected for a show, so the NEXT session is
 * exact from the first frame it plays instead of re-learning the mapping from
 * the file it happens to open.
 *
 * Global, not profile-scoped, and that is deliberate: which file holds which
 * episode is a property of the show's release set on the addons, not of the
 * person watching it. Two profiles on one device watching Paw Patrol must not
 * each pay to rediscover it, and a wrong scheme for one viewer is a wrong
 * scheme for every viewer.
 *
 * Local-only prefs, never synced: the player falls back to 1:1 without it, so a
 * device that has never seen the show is no worse off than the app was before
 * this existed, and there is nothing here another device needs.
 */
internal object EpisodeSchemeStore {

    private const val PREFS = "kbstream_episode_scheme"
    private const val KEY_PREFIX = "episode_scheme_"

    /**
     * The id a show's scheme is filed under.
     *
     * The IMDB flavor when the show has one - the same canonical form the
     * playback-history rows use, so the id the player files its history under
     * and the id its own readers look the scheme up with are the same string.
     * A show reachable only as `tmdb:<n>` is filed under that.
     *
     * Null when nothing usable was offered, which means "no entry" - never a
     * key built from a blank id, which would file every such show together.
     */
    fun stableShowId(imdbId: String?, tmdbId: Int?): String? {
        val imdb = imdbId?.trim().orEmpty()
        if (imdb.startsWith("tt") && imdb.length > 2) return imdb
        return tmdbId?.takeIf { it > 0 }?.let { "tmdb:$it" }
    }

    /** The stored scheme for [stableShowId], or 1:1 when there is none. */
    fun get(context: Context, stableShowId: String?): EpisodeScheme {
        val key = keyFor(stableShowId) ?: return EpisodeScheme.ONE_TO_ONE
        val raw = runCatching {
            prefs(context).getString(key, null)
        }.getOrNull()
        return EpisodeScheme.decode(raw)
    }

    /**
     * A3: the stored scheme, revalidated BEFORE a source query uses it.
     *
     * A split-show scheme read from a short/wrong file (fe3/fe4) is not
     * trusted to build a query until a valid play proves it, and any non-1:1
     * scheme whose mapped query episode is past the aired season count is
     * cleared. Clearing on read is what stops the wrong episode being queried
     * before the play that would self-correct it.
     */
    fun getForQuery(
        context: Context,
        stableShowId: String?,
        requestedEpisode: Int? = null,
        seasonCount: Int? = null
    ): EpisodeScheme {
        val stored = get(context, stableShowId)
        if (stored.kind == SchemeKind.ONE_TO_ONE) return stored
        val mapped = requestedEpisode?.takeIf { it > 0 }
            ?.let { stored.fileForTmdbEpisode(it) }
        val exceedsAired = mapped != null && seasonCount != null &&
            seasonCount > 0 && mapped > seasonCount
        val unverifiedSplit = stored.kind == SchemeKind.FILES_PER_EPISODE &&
            stored.factor >= 3
        if (exceedsAired || unverifiedSplit) {
            val reason = if (exceedsAired) {
                "mapped query episode $mapped exceeds aired $seasonCount"
            } else {
                "unverified ${stored.encode() ?: "scheme"}"
            }
            put(context, stableShowId, EpisodeScheme.ONE_TO_ONE)
            com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
                "scheme cleared for ${stableShowId ?: "?"}: $reason"
            )
            return EpisodeScheme.ONE_TO_ONE
        }
        return stored
    }

    /**
     * Files [scheme] as this show's, overwriting whatever was there: the last
     * thing detected against a real file is the best evidence the app has.
     *
     * A 1:1 detection clears the entry rather than storing it - "no entry" is
     * how the format spells 1:1, and a stored one would make a show that was
     * once misdetected sticky when a re-detection says otherwise. A wrong
     * segment equivalence that passed the matcher's guards self-corrects the
     * same way: the played file's ~1.0 duration ratio detects 1:1 and this
     * write removes the entry, restoring strict comparison on the next ask.
     */
    /** Removes the stored scheme (1:1 is stored as absence). */
    fun clear(context: Context, stableShowId: String?) {
        put(context, stableShowId, EpisodeScheme.ONE_TO_ONE)
    }

    fun put(context: Context, stableShowId: String?, scheme: EpisodeScheme) {
        val key = keyFor(stableShowId) ?: return
        runCatching {
            val edit = prefs(context).edit()
            val encoded = scheme.encode()
            if (encoded == null) edit.remove(key) else edit.putString(key, encoded)
            edit.apply()
        }
    }

    private fun keyFor(stableShowId: String?): String? =
        stableShowId?.trim()?.takeIf { it.isNotBlank() }?.let { KEY_PREFIX + it }

    private fun prefs(context: Context) = Prefs.file(context.applicationContext, PREFS)
}

/**
 * Builds the one matcher context every surface shares: the persisted show
 * scheme, whether a chosen TVDB order is active, the runtime, the optional
 * season count, and the declarations in the source list. Keeping this in one
 * place is what keeps the picker, auto-play and the rank report from disagreeing
 * about whether a declared file is the requested segment.
 */
internal fun episodeMatchContext(
    context: Context,
    streamId: String? = null,
    parentId: String? = null,
    tmdbId: Int? = null,
    runtimeMinutes: Int? = null,
    season: Int? = null,
    seasonCount: Int? = null,
    streams: List<Stream> = emptyList(),
    showTitle: String? = null,
    showYear: Int? = null,
    episode: Int? = null
): EpisodeMatch.Context {
    val root = EpisodeMatch.seriesRootFrom(streamId) ?: parentId ?: streamId
    val resolvedTmdbId = tmdbId ?: root
        ?.takeIf { it.startsWith("tmdb:") }
        ?.removePrefix("tmdb:")
        ?.toIntOrNull()
    val stableShowId = root?.let { EpisodeSchemeStore.stableShowId(it, resolvedTmdbId) }
    val scheme = stableShowId
        ?.let {
            EpisodeSchemeStore.getForQuery(
                context = context.applicationContext,
                stableShowId = it,
                requestedEpisode = episode,
                seasonCount = seasonCount
            )
        }
        ?.takeIf { it.kind != SchemeKind.ONE_TO_ONE }
    val orderActive = stableShowId != null &&
        TvdbOrderStore.chosen(context.applicationContext, stableShowId) != null
    val declarations = if (season != null) {
        streams.mapNotNull { stream ->
            EpisodeMatch.declared(stream)?.takeIf { it.season == season }?.episode
        }
    } else {
        emptyList()
    }
    return EpisodeMatch.Context(
        runtimeMinutes = runtimeMinutes,
        scheme = scheme,
        seasonCount = seasonCount,
        orderActive = orderActive,
        seasonDeclarations = declarations,
        preferredLanguage = AppLanguage.preferredContentLanguage(context),
        // A2: the matcher never receives a placeholder or raw id as a title.
        showTitle = EpisodeMatch.matchableShowTitle(showTitle),
        showYear = showYear
    )
}

/**
 * The stream id to hand the addons for one TMDB episode: the FILE identity,
 * which is what a source resolves against.
 *
 * A stream id is `"<show id>:<season>:<episode>"`, and the app keeps two
 * different numbers for the same episode - the TMDB one every label, history
 * row and tracker push speaks, and the file one the addons name. This is where
 * the first becomes the second, so the three callers that build an episode id
 * out of a TMDB number (the TMDB season listing, the synthetic addon-video
 * listing, and the tracker-derived resume rows) cannot disagree about it.
 *
 * Under 1:1 - no entry, or no scheme detectable - this is the plain
 * `"$root:$season:$tmdbEpisode"` the app always built.
 */
internal fun fileEpisodeStreamId(
    context: Context,
    rootId: String,
    stableShowId: String?,
    season: Int,
    tmdbEpisode: Int
): String {
    val fileEpisode = if (stableShowId.isNullOrBlank()) {
        tmdbEpisode
    } else {
        EpisodeSchemeStore.getForQuery(
            context = context,
            stableShowId = stableShowId,
            requestedEpisode = tmdbEpisode
        ).fileForTmdbEpisode(tmdbEpisode)
    }
    return "$rootId:$season:$fileEpisode"
}

/**
 * [fileEpisodeStreamId] for a caller holding the raw parent id and the TMDB
 * number rather than a stable id: the store key is derived from the pair, so
 * the builders cannot each pick a different one for the same show.
 */
/**
 * A STORED episode stream id, re-rooted under the root the app resolved for its
 * show.
 *
 * A stored id is not an id the app built: it is whatever the session that filed
 * it named its request by, and a row written before the root was verified
 * carries the CATALOG's id instead of TMDB's (see
 * [com.kennyb1201.kbstream.data.tmdb.preferredStreamRootId] for the field case -
 * a series catalog handing out `tt3121722` for a show whose TMDB record says
 * `tt4873036`). Two surfaces read such an id back: the Continue Watching rail
 * hands it to the player, the streams picker and on into the player's own
 * next-episode walk - the read the detail screen's guard cannot cover, because
 * "Play Manually" skips the detail screen entirely - and the one-shot history
 * root migration rewrites the rows themselves (see
 * [com.kennyb1201.kbstream.data.history.HistoryRootMigration]). Unre-rooted,
 * every episode of such a show asks for another title's streams.
 *
 * Only the ROOT is swapped. The `season:episode` suffix is kept exactly as the
 * row was filed with, because it names the FILE that was played - it is the
 * file numbering the add-ons answered then, and re-deriving it from the TMDB
 * episode would run the learned numbering over a file the viewer has already
 * watched (that is [fileEpisodeStreamId]'s job on a freshly resolved listing,
 * where the mapping IS the point).
 *
 * An id that names no episode is returned untouched, and so is one whose
 * resolved root is blank or the same as the stored one: `resolvedRoot` is
 * "nothing to verify" there - a title TMDB has no record for, a missing key, an
 * offline device - and the stored id is then the only id there is, which is the
 * same answer [com.kennyb1201.kbstream.data.tmdb.TmdbRepository.streamRootIdFor]
 * gives its own callers.
 */
internal fun rerootedEpisodeStreamId(
    storedStreamId: String,
    resolvedRoot: String
): String {
    val storedRoot =
        EpisodeMatch.seriesRootFrom(storedStreamId)
            ?: return storedStreamId

    val verified =
        resolvedRoot.trim()

    if (verified.isEmpty() || verified == storedRoot) return storedStreamId

    return verified + storedStreamId.removePrefix(storedRoot)
}

internal fun fileEpisodeStreamId(
    context: Context,
    rootId: String,
    tmdbId: Int?,
    season: Int,
    tmdbEpisode: Int
): String = fileEpisodeStreamId(
    context = context,
    rootId = rootId,
    stableShowId = EpisodeSchemeStore.stableShowId(rootId, tmdbId),
    season = season,
    tmdbEpisode = tmdbEpisode
)

/**
 * D3: a handoff stream id cross-checked against the card/target S/E.
 *
 * An agreeing tail is kept. A tail naming another episode, or a missing tail,
 * is rebuilt from the target S/E through the revalidated scheme; a poisoned
 * split scheme (fe3/fe4) is cleared by [EpisodeSchemeStore.getForQuery] first,
 * so the rebuilt id names the target episode and never the poison's tail.
 */
internal fun guardedHandoffStreamId(
    context: Context,
    streamId: String?,
    parentId: String?,
    tmdbId: Int?,
    season: Int?,
    episode: Int?,
    seasonCount: Int? = null
): String? {
    if (season == null || episode == null) return streamId
    val root = EpisodeMatch.seriesRootFrom(streamId)?.takeIf { it.isNotBlank() }
        ?: parentId?.trim()?.takeIf { it.isNotBlank() }
        ?: return streamId
    val stable = EpisodeSchemeStore.stableShowId(root, tmdbId)
    val scheme = if (stable.isNullOrBlank()) {
        EpisodeScheme.ONE_TO_ONE
    } else {
        EpisodeSchemeStore.getForQuery(context, stable, episode, seasonCount)
    }
    val expectedFile = scheme.fileForTmdbEpisode(episode)
    val fromId = EpisodeMatch.requestedFrom(streamId)
    if (fromId != null && fromId.first == season && fromId.second == expectedFile) {
        return streamId
    }
    val rebuilt = "$root:$season:$expectedFile"
    com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace.note(
        "handoff: stream id ${fromId?.let { "${it.first}:${it.second}" } ?: "missing"} " +
            "rebuilt for s=$season e=$episode (file=$expectedFile) to $rebuilt"
    )
    return rebuilt
}
