package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.R
import android.content.Context
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.TmdbSearchTitleResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A file in the account that belongs to the title a picker is showing.
 *
 * Top-level and public rather than nested in [TorBoxCloudPicker] because it is
 * the identity a TAP carries: the cloud-file list hands it to the settings pane
 * (a public composable), and the pane hands it to the player route, so the
 * (torrent, file) pair the viewer pressed travels instead of being re-derived
 * from a name. The rest of the object stays internal - only this value crosses
 * a screen boundary.
 */
data class CloudMatch(
    val torrentId: Long,
    val fileId: Int,
    val torrentName: String,
    val fileName: String,
    val size: Long,
    /** True when the id is a web download id, not a torrent id. */
    val isWeb: Boolean = false,
    /** SourcePicker Batch D6: release year carried from the matched torrent. */
    val year: Int? = null,
    /** SourcePicker Batch D6: torrent hash when the source is a torrent. */
    val torrentHash: String = "",
    /** E6: exact identity plays direct; title-only/low-confidence confirms first. */
    val confidence: CloudMatchConfidence = CloudMatchConfidence.TITLE_ONLY
)

/**
 * TorBox cloud FILES in the stream picker.
 *
 * The picker has always known one way to reach the viewer's TorBox account: an
 * add-on hands over a torrent HASH, and the account is asked whether it holds
 * that hash (`TorBoxClient.checkCached` / `TorBoxResolve`). A file the viewer
 * downloaded straight into TorBox has no add-on row to match, so it is
 * invisible to every picker - which is the field report this exists for
 * (Landman S1E10, downloaded on 2026-11-08, no TorBox row anywhere).
 *
 * So this is the other direction: read the account's own torrent list, and turn
 * the files in it into picker rows for the title the viewer has open.
 *
 * Two rules keep it honest, both borrowed from the library sync
 * ([TorBoxCloudRules]):
 *
 *  - a torrent whose release name does not confidently name the picker's title
 *    is skipped, never guessed at;
 *  - the FILE is the authority on the episode. A season pack's torrent name
 *    says only "S01"; only a file inside it that names an episode earns a row,
 *    and only for that episode.
 *
 * Everything decidable without the network is a pure function here ([refOf],
 * [rowStream], [matches], [insertIndex]) so it is unit tested; [TorBoxCloudCache]
 * is the thin part that talks to the API.
 */
internal object TorBoxCloudPicker {

    /** The row's label: distinct from an add-on-matched TorBox row (F1b). */
    val ROW_LABEL: String
        get() = TorBoxCopy.text(R.string.streams_torbox_cloud_row, "TorBox Cloud")

    /**
     * What the one discreet offer row says when the feature is switched off.
     * SourcePicker Batch H: localized at the source; English stays the fallback
     * when no configured context exists (unit tests and JVM helpers).
     */
    val OFFER_LABEL: String
        get() {
            val context = AppLanguage.configuredContext() ?: return "Show TorBox cloud file"
            return runCatching {
                AppLanguage.localizedContext(context)
                    .getString(com.kennyb1201.kbstream.R.string.streams_torbox_cloud_offer)
            }.getOrDefault("Show TorBox cloud file")
        }

    /**
     * The scheme a cloud row's URL carries instead of a link.
     *
     * A row needs to name (torrent id, file id) and nothing else; the link is
     * only minted on the tap, through the same `requestdl` path an
     * add-on-matched row uses. Encoding the pair in the URL keeps the row a
     * plain [Stream] - the list, the ranker, the tabs and the player's source
     * hand-off all keep working without knowing what it is - and makes the
     * "is this one of ours" test a parse rather than a side table.
     */
    private const val SCHEME = "kbstream-torbox-cloud"
    private const val WEB_SCHEME = "kbstream-torbox-web"

    /** One cloud file, as a play needs it: an account id, a file id and its type. */
    data class CloudRef(
        val torrentId: Long,
        val fileId: Int,
        val isWeb: Boolean = false
    )

    /** E1: refs this app actually minted for rows it produced this session/account. */
    private data class IssuedCloudRef(val match: CloudMatch, val keyFingerprint: String?)

    private val issuedRefs =
        java.util.concurrent.ConcurrentHashMap<String, IssuedCloudRef>()

    private fun activeKeyFingerprint(): String? = runCatching {
        val app = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
            ?: return@runCatching null
        val key = AppPreferences.getTorboxApiKey(app)
        key.takeIf { it.isNotBlank() }?.let(::torboxKeyFingerprint)
    }.getOrNull()

    private fun recordFor(url: String?): IssuedCloudRef? {
        val key = url?.trim() ?: return null
        val record = issuedRefs[key] ?: return null
        val current = activeKeyFingerprint()
        if (record.keyFingerprint != null && current != null &&
            record.keyFingerprint != current
        ) {
            issuedRefs.remove(key, record)
            return null
        }
        return record
    }

    fun isIssuedRef(url: String?): Boolean = recordFor(url) != null

    /** E2: the paint-time identity a ref was issued with, or null for an add-on ref. */
    fun issuedMatch(url: String?): CloudMatch? = recordFor(url)?.match

    /** E1/E2: the stream still carries the row identity this ref was issued for. */
    fun isIssuedRow(stream: Stream): Boolean {
        val ref = refOf(stream.url) ?: return false
        val match = issuedMatch(stream.url) ?: return false
        if (ref.torrentId != match.torrentId || ref.fileId != match.fileId ||
            ref.isWeb != match.isWeb
        ) return false
        // An add-on row carrying the same id has none of these paint fields.
        if (stream.fileIdx != match.fileId) return false
        if (stream.behaviorHints?.filename != match.fileName) return false
        if (!stream.title.isNullOrBlank() && stream.title != match.fileName) return false
        if (!stream.infoHash.isNullOrBlank() && match.torrentHash.isNotBlank() &&
            !TorBoxCloudRules.sameHash(stream.infoHash, match.torrentHash)
        ) return false
        return true
    }

    /** E6: a fuzzy cloud row confirms with its matched filename before playing. */
    fun needsConfirm(stream: Stream): Boolean =
        issuedMatch(stream.url)?.confidence?.let { it != CloudMatchConfidence.EXACT } == true

    fun needsConfirm(match: CloudMatch): Boolean =
        match.confidence != CloudMatchConfidence.EXACT

    /** The URL that carries [torrentId]/[fileId] on a cloud row. */
    fun refUrl(torrentId: Long, fileId: Int, isWeb: Boolean = false): String =
        "${if (isWeb) WEB_SCHEME else SCHEME}://$torrentId/$fileId"

    /**
     * The (account id, file id) [url] carries, or null for any other URL -
     * including a real link, so nothing can mistake a playable address for a
     * cloud reference.
     */
    fun refOf(url: String?): CloudRef? {
        val value = url?.trim() ?: return null
        val isWeb = value.startsWith("$WEB_SCHEME://")
        val prefix = if (isWeb) "$WEB_SCHEME://" else "$SCHEME://"
        if (!value.startsWith(prefix)) return null
        val parts = value.removePrefix(prefix).trim('/').split('/')
        if (parts.size != 2) return null
        val torrentId = parts[0].toLongOrNull() ?: return null
        val fileId = parts[1].toIntOrNull() ?: return null
        if (torrentId <= 0 || fileId < 0) return null
        return CloudRef(torrentId, fileId, isWeb)
    }

    /** True when [stream] is a cloud row drawn by this feature. */
    fun isCloudRow(stream: Stream): Boolean = refOf(stream.url) != null

    /**
     * The picker row for [match]: labeled "TorBox Cloud", with the file's own
     * name as its subtitle so the viewer can confirm it is their file (F1b).
     *
     * The torrent's name is kept as the description only when it says something
     * the file name does not - a season pack, where "the release" is the pack
     * and the file is one episode of it.
     */
    fun rowStream(match: CloudMatch): Stream = Stream(
        name = ROW_LABEL,
        title = match.fileName,
        description = match.torrentName
            .takeIf { it.isNotBlank() && !it.equals(match.fileName, ignoreCase = true) },
        url = refUrl(match.torrentId, match.fileId, match.isWeb).also { url ->
            issuedRefs[url] = IssuedCloudRef(match, activeKeyFingerprint())
        },
        infoHash = match.torrentHash.takeIf { it.isNotBlank() },
        fileIdx = match.fileId,
        behaviorHints = StreamBehaviorHints(
            filename = match.fileName,
            videoSize = match.size.takeIf { it > 0L }
        ),
        releaseYear = match.year
    )

    /**
     * The files in [torrents] that belong to the title a picker is showing.
     *
     * [mediaType] is the picker's own (`series` / `movie`), [title] its heading
     * (see [TorBoxCloudRules.showTitleOf]) and [year] the title's year when the
     * caller knows it. Series matching is keyed on season+episode from the
     * episode's canonical identity, never on a displayed number, so the
     * Landman stored-scheme quirk cannot misroute a file.
     *
     * A torrent still downloading is skipped outright (F0e): the feature must
     * not add clutter, and a percent-complete row is clutter that cannot play.
     */
    fun matches(
        torrents: List<TorBoxClient.CloudTorrent>,
        mediaType: String,
        title: String,
        year: Int?,
        season: Int?,
        episode: Int?
    ): List<CloudMatch> {
        val wantedTitle = TorBoxCloudRules.showTitleOf(title)
        if (wantedTitle.isBlank()) return emptyList()
        if (mediaType == "series") {
            if (season == null || episode == null) return emptyList()
            return matchesEpisode(torrents, wantedTitle, year, season, episode)
        }
        return matchesMovie(torrents, wantedTitle, year)
    }

    /** Every cloud FILE that holds [episode] of [season] of [wantedTitle]. */
    private fun matchesEpisode(
        torrents: List<TorBoxClient.CloudTorrent>,
        wantedTitle: String,
        year: Int?,
        season: Int,
        episode: Int
    ): List<CloudMatch> {
        val found = mutableListOf<CloudMatch>()
        for (torrent in torrents) {
            if (!torrent.complete) continue
            val parsed = TorBoxCloudRules.parseName(torrent.name) ?: continue
            if (!TorBoxCloudRules.confidentMatch(parsed, wantedTitle, year)) continue
            // The shared rule, with the picker's own fallback kept: a picker has
            // to offer something to play for the open title even when a torrent
            // holds nothing the rule recognises.
            val files = torrent.files.filter { TorBoxCloudRules.isVideo(it.name) }
                .ifEmpty { torrent.files }
                .filter {
                    TorBoxCloudRules.isVideo(it.name) &&
                        !TorBoxCloudRules.isSampleOrExtra(it.name)
                }
            for (file in files) {
                val span = TorBoxCloudRules.fileSpan(torrent.name, file.name)
                if (!TorBoxCloudRules.spanCovers(span, season, episode)) continue
                val explicit = TorBoxCloudRules.episodeSpan(file.name)
                    ?.let { it.season == season && episode in it.start..it.end } == true
                found += CloudMatch(
                    torrentId = torrent.id,
                    fileId = file.id,
                    torrentName = torrent.name,
                    fileName = file.name,
                    size = file.size,
                    year = parsed.year,
                    torrentHash = torrent.hash,
                    confidence = TorBoxCloudRules.matchConfidence(
                        parsed.year,
                        year,
                        explicit
                    )
                )
            }
        }
        return found
    }

    /** The file a cloud torrent of [wantedTitle] holds, for a film's picker. */
    private fun matchesMovie(
        torrents: List<TorBoxClient.CloudTorrent>,
        wantedTitle: String,
        year: Int?
    ): List<CloudMatch> {
        val found = mutableListOf<CloudMatch>()
        for (torrent in torrents) {
            if (!torrent.complete) continue
            val parsed = TorBoxCloudRules.parseName(torrent.name) ?: continue
            if (!TorBoxCloudRules.confidentMatch(parsed, wantedTitle, year)) continue
            // A series release is not a film of the same name, however the
            // title alone reads.
            if (TorBoxCloudRules.looksLikeSeries(torrent.name)) continue
            val file = torrent.files
                .filter {
                    TorBoxCloudRules.isVideo(it.name) &&
                        !TorBoxCloudRules.isSampleOrExtra(it.name)
                }
                .maxByOrNull { it.size }
                ?: continue
            val fileParsed = TorBoxCloudRules.parseName(file.name)
            val explicit = fileParsed != null && parsed.year != null &&
                TorBoxCloudRules.normalizedTitle(fileParsed.title) ==
                TorBoxCloudRules.normalizedTitle(wantedTitle) &&
                (fileParsed.year == null ||
                    TorBoxCloudRules.yearsAgree(fileParsed.year, parsed.year))
            found += CloudMatch(
                torrentId = torrent.id,
                fileId = file.id,
                torrentName = torrent.name,
                fileName = file.name,
                size = file.size,
                year = parsed.year,
                torrentHash = torrent.hash,
                confidence = TorBoxCloudRules.matchConfidence(
                    parsed.year,
                    year,
                    explicit
                )
            )
        }
        return found
    }

    /**
     * The finished web-download files that belong to the picker's title, under
     * the same rules as [matches] and the same picker toggle (spec F2).
     */
    fun matchesWebDownloads(
        downloads: List<TorBoxClient.CloudWebDownload>,
        mediaType: String,
        title: String,
        year: Int?,
        season: Int?,
        episode: Int?
    ): List<CloudMatch> {
        val wantedTitle = TorBoxCloudRules.showTitleOf(title)
        if (wantedTitle.isBlank()) return emptyList()
        val found = mutableListOf<CloudMatch>()
        for (download in downloads) {
            if (!download.complete) continue
            val parsed = TorBoxCloudRules.parseName(download.name) ?: continue
            if (!TorBoxCloudRules.confidentMatch(parsed, wantedTitle, year)) continue
            if (mediaType == "series") {
                if (season == null || episode == null) continue
                val files = download.files.filter { TorBoxCloudRules.isVideo(it.name) }
                    .ifEmpty { download.files }
                    .filter {
                        TorBoxCloudRules.isVideo(it.name) &&
                            !TorBoxCloudRules.isSampleOrExtra(it.name)
                    }
                for (file in files) {
                    val span = TorBoxCloudRules.fileSpan(download.name, file.name)
                    if (!TorBoxCloudRules.spanCovers(span, season, episode)) continue
                    val explicit = TorBoxCloudRules.episodeSpan(file.name)
                        ?.let { it.season == season && episode in it.start..it.end } == true
                    found += CloudMatch(
                        torrentId = download.id,
                        fileId = file.id,
                        torrentName = download.name,
                        fileName = file.name,
                        size = file.size,
                        isWeb = true,
                        year = parsed.year,
                        confidence = TorBoxCloudRules.matchConfidence(
                            parsed.year,
                            year,
                            explicit
                        )
                    )
                }
            } else {
                if (TorBoxCloudRules.looksLikeSeries(download.name)) continue
                val file = download.files
                    .filter {
                        TorBoxCloudRules.isVideo(it.name) &&
                            !TorBoxCloudRules.isSampleOrExtra(it.name)
                    }
                    .maxByOrNull { it.size }
                    ?: continue
                val fileParsed = TorBoxCloudRules.parseName(file.name)
                val explicit = fileParsed != null && parsed.year != null &&
                    TorBoxCloudRules.normalizedTitle(fileParsed.title) ==
                    TorBoxCloudRules.normalizedTitle(wantedTitle) &&
                    (fileParsed.year == null ||
                        TorBoxCloudRules.yearsAgree(fileParsed.year, parsed.year))
                found += CloudMatch(
                    torrentId = download.id,
                    fileId = file.id,
                    torrentName = download.name,
                    fileName = file.name,
                    size = file.size,
                    isWeb = true,
                    year = parsed.year,
                    confidence = TorBoxCloudRules.matchConfidence(
                        parsed.year,
                        year,
                        explicit
                    )
                )
            }
        }
        return found
    }

    /**
     * True when [stream] is a row served by the viewer's TorBox account: the
     * add-on matched one (it carries the Cached chip, or names the service), a
     * cloud row, or a link that already points at it.
     *
     * Cloud rows are inserted directly after the last of these, so a filled
     * row sorts in the debrid tier but never outranks a row the add-on ranker
     * actually placed (F1c).
     */
    fun isTorBoxRow(stream: Stream): Boolean {
        if (isCloudRow(stream)) return true
        if (stream.badges.any { it.name.equals(TorBoxCachedBadges.BADGE_NAME, ignoreCase = true) }) {
            return true
        }
        return listOfNotNull(stream.name, stream.title, stream.description, stream.url)
            .any { it.contains("torbox", ignoreCase = true) }
    }

    /**
     * Where [rows] should take a cloud row: after the last TorBox row the
     * ranking produced, or at the head when there is none.
     *
     * Head-of-list is the honest answer for "no TorBox row today": the cloud
     * file is a completed file on the viewer's own account, which is the same
     * tier the ranker puts debrid-served links in, above every HTTP link. It
     * still cannot outrank a matched row, because then the index is that row's
     * own + 1.
     */
    fun insertIndex(rows: List<Stream>): Int {
        if (rows.isEmpty()) return 0
        val last = rows.indexOfLast { isTorBoxRow(it) }
        return if (last >= 0) last + 1 else 0
    }

    /** True when [rows] already hold a cloud row: a merge must not double it. */
    fun alreadyMerged(rows: List<Stream>): Boolean = rows.any { isCloudRow(it) }

    /**
     * SourcePicker Batch D6: drops cloud rows that duplicate an add-on row or
     * another cloud row. A duplicate is the same torrent file (normalized hash
     * and file) or the same release file name.
     */
    fun dedupeAgainstAddonRows(
        addonRows: List<Stream>,
        cloudRows: List<Stream>
    ): List<Stream> {
        if (cloudRows.isEmpty()) return cloudRows
        fun hashOf(row: Stream): String? =
            com.kennyb1201.kbstream.domain.streamengine.StreamDedup.normalizeHash(row.infoHash)
        fun nameOf(row: Stream): String? = listOfNotNull(
            row.behaviorHints?.filename,
            row.title,
            row.description
        ).firstOrNull { it.isNotBlank() }
            ?.substringAfterLast('/')
            ?.lowercase()
            ?.removeSuffix(".mkv")
            ?.removeSuffix(".mp4")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val addonHashes = addonRows.mapNotNull { row ->
            hashOf(row)?.let { hash -> hash to row.fileIdx }
        }.toSet()
        val addonNames = addonRows.mapNotNull(::nameOf).toSet()
        val seenCloud = HashSet<String>()
        return cloudRows.filter { cloud ->
            val cloudHash = hashOf(cloud)
            if (cloudHash != null && addonHashes.any { (hash, fileIdx) ->
                    hash == cloudHash && fileIdx == cloud.fileIdx
                }
            ) {
                return@filter false
            }
            val cloudName = nameOf(cloud)
            if (cloudName != null && cloudName in addonNames) return@filter false
            val dedupeKey = cloud.url?.takeIf { it.isNotBlank() }
                ?: "$cloudHash:${cloud.fileIdx}:$cloudName"
            if (!seenCloud.add(dedupeKey)) return@filter false
            true
        }
    }

    /** One cloud file's title, as TMDB knows it (the cloud screen's tap). */
    data class ResolvedTitle(val mediaType: String, val tmdbId: Int, val title: String)

    /**
     * The TMDB title a cloud release name names, or null when nothing is a
     * confident match (the sync's own bar - see [TorBoxCloudRules.bestMatch]).
     *
     * This is the cloud list's tap: a file that names a title and an episode
     * opens that episode's picker, and one that names only a title opens the
     * title. null is "could not tell" - TMDB being unreachable and a name no
     * title matches are the same answer here, because both mean the tap must not
     * guess.
     */
    suspend fun resolveTitle(context: Context, torrentName: String): ResolvedTitle? {
        val parsed = TorBoxCloudRules.parseName(torrentName) ?: return null
        val repository = TmdbRepository.getInstance(context)
        val candidates = if (TorBoxCloudRules.looksLikeSeries(torrentName)) {
            val shows = repository.searchTvOrNull(parsed.title) ?: return null
            shows.map { it.toCandidate("series") }
        } else {
            // A release name alone cannot tell a film from a show, so both are
            // searched - the same question the sync asks.
            val movies = repository.searchMoviesOrNull(parsed.title) ?: return null
            val shows = repository.searchTvOrNull(parsed.title) ?: return null
            movies.map { it.toCandidate("movie") } + shows.map { it.toCandidate("series") }
        }
        val match = TorBoxCloudRules.bestMatch(parsed, candidates) ?: return null
        return ResolvedTitle(match.mediaType, match.tmdbId, match.title)
    }

    private fun TmdbSearchTitleResult.toCandidate(mediaType: String): TorBoxCloudRules.Candidate =
        TorBoxCloudRules.Candidate(
            mediaType = mediaType,
            tmdbId = id,
            title = title ?: name ?: "",
            year = (releaseDate ?: firstAirDate)?.substringBefore('-')?.toIntOrNull(),
            posterPath = posterPath,
            voteAverage = voteAverage
        )

    /**
     * [rows] as the PLAYER may receive them.
     *
     * A cloud row's URL is a reference, not a link: pressing it mints the link
     * first, and a list handed to the player still holding an un-pressed cloud
     * row's reference would give the player's own "next source" walk an address
     * it cannot open. Clearing the URL leaves the row in its place (so the
     * parallel add-on array stays aligned) and out of every player path that
     * filters for playable rows - the same treatment a hash row gets.
     */
    fun forPlayer(rows: List<Stream>): List<Stream> =
        rows.map { if (isCloudRow(it)) it.copy(url = null) else it }
}

/**
 * The account's cloud torrents, kept for [TTL_MS] so opening pickers does not
 * ask TorBox the same question once per episode.
 *
 * One `mylist` call per stale open AT MOST (F1d): [fresh] holds the lock across
 * the request and re-checks the timestamp once it has it, so two pickers opened
 * together share one call rather than racing two. A failed request is NOT
 * cached - an outage must not teach the app that the cloud is empty for the
 * next quarter hour - which is why the client's nullable read is used here.
 *
 * The library sync refreshes this on its launch + 12 h round
 * ([TorBoxLibrarySync]), because it has just read the same list.
 */
internal object TorBoxCloudCache {

    /** How long an answer is trusted (spec F1d). */
    const val TTL_MS = 15 * 60_000L

    private val lock = Mutex()
    private val versionLock = Any()

    /** Batch H5: bumped on every list change so match caches key by version. */
    @Volatile
    private var listVersion = 0L

    /** Current in-memory list version for memoizing per-list matching. */
    fun version(): Long = listVersion

    private fun bumpVersion() {
        synchronized(versionLock) { listVersion += 1L }
    }

    private fun dropMismatchedTorrentKey(fp: String) {
        if (keyFingerprint != fp) {
            entries = null
            atMs = 0L
            keyFingerprint = null
            bumpVersion()
        }
    }

    private fun dropMismatchedWebKey(fp: String) {
        if (webKeyFingerprint != fp) {
            webEntries = null
            webAtMs = 0L
            webKeyFingerprint = null
            bumpVersion()
        }
    }

    private var entries: List<TorBoxClient.CloudTorrent>? = null
    private var atMs = 0L
    private var webEntries: List<TorBoxClient.CloudWebDownload>? = null
    private var webAtMs = 0L

    /**
     * The key fingerprints each leg was read with. Torrents and web downloads
     * carry SEPARATE fingerprints so a web refresh under a new key can never
     * re-stamp the torrent list (Batch A1).
     */
    private var keyFingerprint: String? = null
    private var webKeyFingerprint: String? = null

    /** True when the latest read failed, so the list can show an honest error row. */
    @Volatile
    var lastTorrentReadFailed: Boolean = false
        private set

    @Volatile
    var lastWebReadFailed: Boolean = false
        private set

    /** True when a page walk hit its cap and the list may be incomplete. */
    @Volatile
    var lastTorrentTruncated: Boolean = false
        private set

    @Volatile
    var lastWebTruncated: Boolean = false
        private set

    /** Last classified failure for each leg (route/page/outcome/bytes only). */
    @Volatile
    var lastTorrentFailure: TorBoxClient.CloudReadFailure? = null
        private set

    @Volatile
    var lastWebFailure: TorBoxClient.CloudReadFailure? = null
        private set

    /** When each leg was last attempted; drives the age in diagnostics. */
    @Volatile
    private var lastTorrentReadAtMs: Long = 0L

    @Volatile
    private var lastWebReadAtMs: Long = 0L

    private fun activeFingerprint(): String? {
        val app = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext ?: return null
        val key = AppPreferences.getTorboxApiKey(app)
        if (key.isBlank()) return null
        return torboxKeyFingerprint(key)
    }

    /** What is held and still fresh for the active key - for a synchronous merge. */
    @Synchronized
    fun snapshot(now: Long = System.currentTimeMillis()): List<TorBoxClient.CloudTorrent>? {
        val fp = activeFingerprint() ?: return null
        val held = entries ?: return null
        if (keyFingerprint != fp) return null
        return if (now - atMs < TTL_MS) held else null
    }

    /** The web-download half of the held account list, or null when stale/absent. */
    @Synchronized
    fun snapshotWebDownloads(
        now: Long = System.currentTimeMillis()
    ): List<TorBoxClient.CloudWebDownload>? {
        val fp = activeFingerprint() ?: return null
        val held = webEntries ?: return null
        if (webKeyFingerprint != fp) return null
        return if (now - webAtMs < TTL_MS) held else null
    }

    /**
     * [snapshot], but only when it was read with [apiKey] - the resolve's own
     * lookup (spec F1).
     *
     * A snapshot of another key's account would hand the resolver a torrent id
     * this key cannot request a link for, so "which account is this" is part of
     * whether the list may be used at all. Unknown fingerprint = not used: the
     * resolve then pays its one `mylist`, which is what it did before.
     */
    @Synchronized
    fun snapshotFor(
        apiKey: String,
        now: Long = System.currentTimeMillis()
    ): List<TorBoxClient.CloudTorrent>? {
        val held = entries ?: return null
        if (now - atMs >= TTL_MS) return null
        if (keyFingerprint != torboxKeyFingerprint(apiKey)) return null
        return held
    }

    /** The web-download half of [snapshotFor]. */
    @Synchronized
    fun snapshotWebDownloadsFor(
        apiKey: String,
        now: Long = System.currentTimeMillis()
    ): List<TorBoxClient.CloudWebDownload>? {
        val held = webEntries ?: return null
        if (now - webAtMs >= TTL_MS) return null
        if (webKeyFingerprint != torboxKeyFingerprint(apiKey)) return null
        return held
    }

    /**
     * The account's torrents, from the cache when it is fresh for THIS key or
     * from one `mylist` call otherwise. [force] is for the cloud screen's own
     * refresh, where the viewer asked to see the list as it stands.
     *
     * A held list from another key is dropped and never returned on failure: an
     * offline open after a key change paints nothing, never the previous
     * account's rows. The last list for the SAME key survives a failed refresh.
     */
    suspend fun fresh(
        context: Context,
        force: Boolean = false
    ): List<TorBoxClient.CloudTorrent> {
        val now = System.currentTimeMillis()
        val fp = torboxKeyFingerprint(AppPreferences.getTorboxApiKey(context))
        var held: List<TorBoxClient.CloudTorrent>? = null
        val cacheHit = lock.withLock {
            dropMismatchedTorrentKey(fp)
            held = entries
            if (!force && held != null && keyFingerprint == fp && now - atMs < TTL_MS) {
                lastTorrentReadFailed = false
                lastTorrentFailure = null
                lastTorrentReadAtMs = atMs
                true
            } else {
                false
            }
        }
        if (cacheHit) return held.orEmpty()
        // Batch H5: the network walk runs without the cache mutex, so a hung
        // walk never blocks snapshot()/seed() paints; a failed refresh leaves
        // the stale held list available.
        val page = TorBoxClient.cloudTorrentsPage(context)
        return lock.withLock {
            lastTorrentReadFailed = page == null
            lastTorrentReadAtMs = System.currentTimeMillis()
            lastTorrentFailure = page?.failure ?: if (page == null) {
                TorBoxClient.lastCloudFailure("mylist")
            } else {
                null
            }
            if (page == null) return@withLock held.orEmpty()
            if (torboxKeyFingerprint(AppPreferences.getTorboxApiKey(context)) != fp) {
                return@withLock emptyList()
            }
            entries = page.items
            atMs = System.currentTimeMillis()
            keyFingerprint = fp
            lastTorrentTruncated = page.truncated
            bumpVersion()
            page.items
        }
    }

    /** The account's web downloads, cached separately from torrents. */
    suspend fun freshWebDownloads(
        context: Context,
        force: Boolean = false
    ): List<TorBoxClient.CloudWebDownload> {
        val now = System.currentTimeMillis()
        val fp = torboxKeyFingerprint(AppPreferences.getTorboxApiKey(context))
        var held: List<TorBoxClient.CloudWebDownload>? = null
        val cacheHit = lock.withLock {
            dropMismatchedWebKey(fp)
            held = webEntries
            if (!force && held != null && webKeyFingerprint == fp && now - webAtMs < TTL_MS) {
                lastWebReadFailed = false
                lastWebFailure = null
                lastWebReadAtMs = webAtMs
                true
            } else {
                false
            }
        }
        if (cacheHit) return held.orEmpty()
        val page = TorBoxClient.cloudWebDownloadsPage(context)
        return lock.withLock {
            lastWebReadFailed = page == null
            lastWebReadAtMs = System.currentTimeMillis()
            lastWebFailure = page?.failure ?: if (page == null) {
                TorBoxClient.lastCloudFailure("webdl-mylist")
            } else {
                null
            }
            if (page == null) return@withLock held.orEmpty()
            if (torboxKeyFingerprint(AppPreferences.getTorboxApiKey(context)) != fp) {
                return@withLock emptyList()
            }
            webEntries = page.items
            webAtMs = System.currentTimeMillis()
            webKeyFingerprint = fp
            lastWebTruncated = page.truncated
            bumpVersion()
            page.items
        }
    }

    /**
     * Files [torrents] as the held answer, already read by someone else.
     *
     * The library sync reads the same `mylist` on every launch and every 12 h
     * round, so its answer is handed over here instead of being asked for again
     * by the next picker (spec F1d).
     */
    @Synchronized
    fun seed(
        torrents: List<TorBoxClient.CloudTorrent>,
        apiKey: String,
        truncated: Boolean = false
    ) {
        entries = torrents
        atMs = System.currentTimeMillis()
        keyFingerprint = torboxKeyFingerprint(apiKey)
        // B4/B6: the seed carries the page walk's own truncation state and
        // clears the stale failure mark from an earlier outage round.
        lastTorrentReadFailed = false
        lastTorrentFailure = null
        lastTorrentReadAtMs = System.currentTimeMillis()
        lastTorrentTruncated = truncated
        bumpVersion()
    }

    /** Feeds the web-download half from the library sync's own read. */
    @Synchronized
    fun seedWebDownloads(
        downloads: List<TorBoxClient.CloudWebDownload>,
        apiKey: String,
        truncated: Boolean = false
    ) {
        webEntries = downloads
        webAtMs = System.currentTimeMillis()
        webKeyFingerprint = torboxKeyFingerprint(apiKey)
        lastWebReadFailed = false
        lastWebFailure = null
        lastWebReadAtMs = System.currentTimeMillis()
        lastWebTruncated = truncated
        bumpVersion()
    }

    /**
     * D4: names remaining after deleting [kind]/[id], or null when no fresh
     * complete snapshot of both legs is held. Absent, stale, truncated or
     * partially failed cache means "unknown", never "nothing remains".
     */
    @Synchronized
    fun deleteRemainingNames(kind: TorBoxItemKind, id: Long): List<String>? {
        val fp = activeFingerprint() ?: return null
        val torrents = entries ?: return null
        val web = webEntries ?: return null
        if (keyFingerprint != fp || webKeyFingerprint != fp) return null
        val now = System.currentTimeMillis()
        if (now - atMs >= TTL_MS || now - webAtMs >= TTL_MS) return null
        if (lastTorrentReadFailed || lastWebReadFailed) return null
        if (lastTorrentTruncated || lastWebTruncated) return null
        val torrentNames = torrents
            .filterNot { kind == TorBoxItemKind.TORRENT && it.id == id }
            .map { it.name }
        val webNames = web
            .filterNot { kind == TorBoxItemKind.WEB && it.id == id }
            .map { it.name }
        return torrentNames + webNames
    }

    /** Forgets both held lists, so the next open reads the account again. */
    @Synchronized
    fun invalidate() {
        entries = null
        atMs = 0L
        webEntries = null
        webAtMs = 0L
        keyFingerprint = null
        webKeyFingerprint = null
        lastTorrentReadFailed = false
        lastWebReadFailed = false
        lastTorrentFailure = null
        lastWebFailure = null
        lastTorrentReadAtMs = 0L
        lastWebReadAtMs = 0L
        lastTorrentTruncated = false
        lastWebTruncated = false
        bumpVersion()
    }

    /** Last outcome + age of the torrent leg, for the diagnostics paste. */
    @Synchronized
    fun torrentReadOutcome(now: Long = System.currentTimeMillis()): String =
        legOutcome(
            now = now,
            readAtMs = lastTorrentReadAtMs,
            failed = lastTorrentReadFailed,
            truncated = lastTorrentTruncated,
            failure = lastTorrentFailure,
            heldAtMs = atMs,
            heldKeyMatches = keyFingerprint == activeFingerprint() && entries != null
        )

    /** Last outcome + age of the web-download leg, for the diagnostics paste. */
    @Synchronized
    fun webReadOutcome(now: Long = System.currentTimeMillis()): String =
        legOutcome(
            now = now,
            readAtMs = lastWebReadAtMs,
            failed = lastWebReadFailed,
            truncated = lastWebTruncated,
            failure = lastWebFailure,
            heldAtMs = webAtMs,
            heldKeyMatches = webKeyFingerprint == activeFingerprint() && webEntries != null
        )

    private fun legOutcome(
        now: Long,
        readAtMs: Long,
        failed: Boolean,
        truncated: Boolean,
        failure: TorBoxClient.CloudReadFailure?,
        heldAtMs: Long,
        heldKeyMatches: Boolean
    ): String {
        if (readAtMs <= 0L) return "unknown age=-"
        val ageSec = ((now - readAtMs).coerceAtLeast(0L) / 1000L)
        val age = "age=${ageSec}s"
        val cacheAge = if (heldKeyMatches && heldAtMs > 0L) {
            " cache_age=${((now - heldAtMs).coerceAtLeast(0L) / 1000L)}s"
        } else {
            ""
        }
        val outcome = when {
            failure != null && failed -> "fail(${failure.label()})"
            failure != null -> "partial(${failure.label()})"
            failed -> "fail"
            truncated -> "partial"
            else -> "ok"
        }
        return "$outcome $age$cacheAge"
    }
}
