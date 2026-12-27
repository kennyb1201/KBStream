package com.kennyb1201.kbstream.data.iptv.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery
import com.kennyb1201.kbstream.data.iptv.epgChannelAliasKeys

/**
 * Guide storage.
 *
 * Every guide row references its source by INTEGER id ([EpgSourceEntity]) rather
 * than repeating the source URL — see that class for what the string cost. The
 * API here is still keyed by URL, because that is the only thing callers have:
 * each query resolves it with the uncorrelated scalar subquery
 * `(SELECT id FROM epg_sources WHERE url = :sourceUrl)`, which SQLite evaluates
 * once and then uses the `sourceId` index for. No caller has to know an id.
 */
@Dao
interface IptvDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannelsRaw(channels: List<EpgChannelEntity>)

    /**
     * Inserts guide channels and their persisted alias keys in one transaction.
     * Every import path and test insertion goes through here, so the alias
     * table stays in step with `epg_channels` without a separate caller step.
     */
    @Transaction
    suspend fun insertChannels(channels: List<EpgChannelEntity>) {
        if (channels.isEmpty()) return
        insertChannelsRaw(channels)
        channels.groupBy { it.sourceId }.forEach { (sourceId, group) ->
            deleteChannelAliasesForChannels(sourceId, group.map { it.id })
            val aliases = group.flatMap { channel ->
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
            if (aliases.isNotEmpty()) insertChannelAliases(aliases)
        }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChannelAliases(aliases: List<EpgChannelAliasEntity>)

    @Query("DELETE FROM epg_channel_aliases WHERE sourceId = :sourceId AND channelId IN (:channelIds)")
    suspend fun deleteChannelAliasesForChannels(sourceId: Long, channelIds: List<String>)

    @Query(
        "DELETE FROM epg_channel_aliases " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)"
    )
    suspend fun deleteChannelAliasesBySource(sourceUrl: String)

    @Query(
        "UPDATE epg_channel_aliases " +
            "SET sourceId = (SELECT id FROM epg_sources WHERE url = :newUrl) " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :oldUrl)"
    )
    suspend fun rekeyChannelAliasesSource(oldUrl: String, newUrl: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrograms(programs: List<EpgProgramEntity>)

    /**
     * I2: drops programmes whose channel has no guide channel row.
     *
     * Program rows are stored under [epgProgramChannelKey] (trimmed and
     * lowercased) while the guide channel row keeps the XMLTV id as spelled,
     * so the comparison normalizes the channel id the same way. Without this,
     * every uppercase id (`KGTV`, `BBC One`) lost all of its programmes at the
     * swap as "orphans".
     */
    @Query(
        "DELETE FROM epg_programs WHERE sourceId = :sourceId AND channelId NOT IN " +
            "(SELECT lower(trim(id)) FROM epg_channels WHERE sourceId = :sourceId)"
    )
    suspend fun deleteOrphanProgramsForSourceId(sourceId: Long)

    /** I2: keeps one row for each channel/start pair, dropping duplicate variants. */
    @Query(
        "DELETE FROM epg_programs WHERE sourceId = :sourceId AND id NOT IN " +
            "(SELECT MAX(id) FROM epg_programs WHERE sourceId = :sourceId " +
            "GROUP BY channelId, startUtcMillis)"
    )
    suspend fun dedupeProgramsForSourceId(sourceId: Long)

    @Query("SELECT COUNT(*) FROM epg_programs WHERE sourceId = :sourceId")
    suspend fun countProgramsForSourceId(sourceId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCachedPlaylistChannels(
        channels: List<CachedPlaylistChannelEntity>
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistEpgMatches(
        matches: List<PlaylistEpgMatchEntity>
    )

    // ── Guide source identity ───────────────────────────────────────

    /**
     * Inserts [source], or nothing when its URL is already known. Returns the
     * new row id, or -1 when the unique `url` index rejected it.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSource(source: EpgSourceEntity): Long

    @Query("SELECT id FROM epg_sources WHERE url = :url")
    suspend fun sourceIdOf(url: String): Long?

    /** Batch B1: how many cached channels [playlistUrl] holds (0 = no cache). */
    @Query("SELECT COUNT(*) FROM cached_playlist_channels WHERE playlistUrl = :playlistUrl")
    suspend fun countCachedPlaylistChannels(playlistUrl: String): Int

    /** Batch B3: playlist URLs that still own cached channel rows. */
    @Query("SELECT DISTINCT playlistUrl FROM cached_playlist_channels")
    suspend fun getCachedPlaylistUrls(): List<String>

    /** Batch B3: playlist URLs that still own guide match rows. */
    @Query("SELECT DISTINCT playlistUrl FROM playlist_epg_matches")
    suspend fun getMatchPlaylistUrls(): List<String>

    /**
     * The id of [url]'s source row, creating it if this is the first write for
     * that guide. The insert-then-select shape is what makes this safe to call
     * from concurrent imports: the URL is UNIQUE, so whoever loses the race
     * reads the winner's id instead of creating a second one.
     *
     * The failure message deliberately carries no URL: a guide URL can be an
     * Xtream account's credentials, and this string reaches logs and Sentry.
     */
    @Transaction
    suspend fun ensureSourceId(url: String): Long {
        val normalized = url.trim()
        val inserted = insertSource(EpgSourceEntity(url = normalized))
        if (inserted != -1L) return inserted
        return sourceIdOf(normalized) ?: error("guide source row not found after insert")
    }

    // ── Guide rows ──────────────────────────────────────────────────

    @Query(
        "DELETE FROM epg_channels " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)"
    )
    suspend fun deleteChannelsBySource(sourceUrl: String)

    @Query(
        "DELETE FROM epg_programs " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)"
    )
    suspend fun deleteProgramsBySource(sourceUrl: String)

    @Query("DELETE FROM cached_playlist_channels WHERE playlistUrl = :playlistUrl")
    suspend fun deleteCachedPlaylistChannels(playlistUrl: String)

    @Query("DELETE FROM playlist_epg_matches WHERE playlistUrl = :playlistUrl")
    suspend fun deletePlaylistEpgMatchesByPlaylist(playlistUrl: String)

    @Query("DELETE FROM playlist_epg_matches WHERE epgUrl = :epgUrl")
    suspend fun deletePlaylistEpgMatchesByGuide(epgUrl: String)

    /**
     * Drops remembered no-match answers for this playlist except the current
     * guide-set key. A guide import changes the key, so the previous set's rows
     * are stale; the current set's rows must survive a pass that only resolved
     * a few new channels.
     */
    @Query(
        "DELETE FROM playlist_epg_matches " +
            "WHERE playlistUrl = :playlistUrl " +
            "AND epgUrl LIKE 'no-match:%' " +
            "AND epgUrl != :keepKey"
    )
    suspend fun deleteStalePlaylistEpgNegativeMatches(
        playlistUrl: String,
        keepKey: String
    )

    @Query(
        """
        SELECT
            playlistUrl,
            playlistChannelId,
            epgUrl,
            epgChannelId,
            matchType,
            updatedAtUtcMillis
        FROM playlist_epg_matches
        WHERE playlistUrl = :playlistUrl
          AND epgUrl = :epgUrl
          AND playlistChannelId IN (:playlistChannelIds)
        """
    )
    suspend fun getPlaylistEpgMatches(
        playlistUrl: String,
        epgUrl: String,
        playlistChannelIds: List<String>
    ): List<PlaylistEpgMatchEntity>

    @Query(
        """
        SELECT
            playlistUrl,
            position,
            id,
            name,
            displayName,
            streamUrl,
            groupTitle,
            logoUrl,
            tvgId,
            tvgName,
            tvgChno,
            catchup,
            catchupDays,
            catchupSource,
            providerChannelId,
            headersText
        FROM cached_playlist_channels
        WHERE playlistUrl = :playlistUrl
        ORDER BY position ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getCachedPlaylistChannelPage(
        playlistUrl: String,
        limit: Int,
        offset: Int
    ): List<CachedPlaylistChannelRow>

    @Query(
        """
        SELECT
            playlistUrl,
            position,
            id,
            name,
            displayName,
            streamUrl,
            groupTitle,
            logoUrl,
            tvgId,
            tvgName,
            tvgChno,
            catchup,
            catchupDays,
            catchupSource,
            providerChannelId,
            headersText
        FROM cached_playlist_channels
        WHERE playlistUrl = :playlistUrl
        ORDER BY position ASC
        """
    )
    suspend fun getCachedPlaylistChannelsForMatchCheck(
        playlistUrl: String
    ): List<CachedPlaylistChannelRow>

    @Transaction
    suspend fun replaceCachedPlaylistChannels(
        playlistUrl: String,
        channels: List<CachedPlaylistChannelEntity>
    ) {
        val oldInput = getCachedPlaylistChannelsForMatchCheck(playlistUrl)
            .map { row -> "${row.id}|${row.name}|${row.displayName}|${row.groupTitle.orEmpty()}" }
        val newInput = channels.map { row ->
            "${row.id}|${row.name}|${row.displayName}|${row.groupTitle.orEmpty()}"
        }
        deleteCachedPlaylistChannels(playlistUrl)
        if (oldInput.isEmpty() || oldInput != newInput) {
            deletePlaylistEpgMatchesByPlaylist(playlistUrl)
        }

        if (channels.isNotEmpty()) {
            insertCachedPlaylistChannels(channels)
        }
    }

    @Transaction
    suspend fun clearGuideBySource(sourceUrl: String, keepMatches: Boolean = false) {
        deleteProgramsBySource(sourceUrl)
        deleteChannelsBySource(sourceUrl)
        deleteChannelAliasesBySource(sourceUrl)
        if (!keepMatches) deletePlaylistEpgMatchesByGuide(sourceUrl)
    }

    /**
     * Drops positive match rows for [sourceUrl] whose guide channel id vanished
     * from the promoted channel table. Runs after the promotion re-key so the
     * new channels are visible to the anti-join; negative rows live under a
     * no-match key and are not touched here.
     */
    @Query(
        """
        DELETE FROM playlist_epg_matches
        WHERE epgUrl = :sourceUrl
          AND NOT EXISTS (
              SELECT 1 FROM epg_channels c
              WHERE c.sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)
                AND c.id = playlist_epg_matches.epgChannelId
          )
        """
    )
    suspend fun deletePlaylistEpgMatchesForMissingChannels(sourceUrl: String)

    /** The guide channel ids [sourceUrl] currently holds, lightest read for diffing. */
    @Query(
        "SELECT id FROM epg_channels " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)"
    )
    suspend fun getChannelIdsForSource(sourceUrl: String): List<String>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM epg_channels " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl) LIMIT 1)"
    )
    suspend fun hasChannelsForSource(sourceUrl: String): Boolean

    /** How many channels [sourceUrl]'s guide holds (0 when it has never landed). */
    @Query(
        "SELECT COUNT(*) FROM epg_channels " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)"
    )
    suspend fun countChannelsForSource(sourceUrl: String): Int

    /**
     * How many of [sourceUrl]'s programs OVERLAP the window
     * [windowStartMs]..[windowEndMs] - the same now-anchored window the guide
     * screens query with.
     *
     * Counted rather than "any": this is the figure diagnostics print, and it is
     * what separates "channels but no schedule" from a healthy guide. Overlap
     * (`start < end AND end > start`), not containment, because that is how the
     * read queries select the rows they draw.
     */
    @Query(
        "SELECT COUNT(*) FROM epg_programs " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl) " +
            "AND startUtcMillis < :windowEndMs AND endUtcMillis > :windowStartMs"
    )
    suspend fun countProgramsForSourceInWindow(
        sourceUrl: String,
        windowStartMs: Long,
        windowEndMs: Long
    ): Int

    /**
     * How many of [sourceUrl]'s CHANNELS hold at least one program in the window
     * - the guide grid's row yield (spec 2026-11-14, F2).
     *
     * The difference between this and [countChannelsForSource] is the one a
     * field capture could not see: 15,396 channels and 11,587 programs can still
     * draw an empty grid if the programs sit on a handful of channels, and a
     * grid that is empty over a FRESH import is a render/snapshot bug rather
     * than a refresh one. Same overlap test as the read queries, so the figure
     * describes the rows the grid would draw.
     */
    @Query(
        "SELECT COUNT(DISTINCT channelId) FROM epg_programs " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl) " +
            "AND startUtcMillis < :windowEndMs AND endUtcMillis > :windowStartMs"
    )
    suspend fun countChannelsWithProgramsInWindow(
        sourceUrl: String,
        windowStartMs: Long,
        windowEndMs: Long
    ): Int

    /**
     * The newest program end [sourceUrl]'s guide holds, or null when it holds
     * none.
     *
     * A date in the past is the one figure that separates "this provider's
     * guide is frozen" from "this provider's guide has not changed" - both of
     * which read as "No program data" on screen and as `validators=yes` in
     * diagnostics. See [com.kennyb1201.kbstream.data.iptv.IptvRepository.guideStateRows].
     */
    @Query(
        "SELECT MAX(endUtcMillis) FROM epg_programs " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)"
    )
    suspend fun maxProgramEndForSource(sourceUrl: String): Long?

    @Query(
        "UPDATE epg_channels " +
            "SET sourceId = (SELECT id FROM epg_sources WHERE url = :newUrl) " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :oldUrl)"
    )
    suspend fun rekeyChannelsSource(oldUrl: String, newUrl: String)

    @Query(
        "UPDATE epg_programs " +
            "SET sourceId = (SELECT id FROM epg_sources WHERE url = :newUrl) " +
            "WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :oldUrl)"
    )
    suspend fun rekeyProgramsSource(oldUrl: String, newUrl: String)

    /**
     * Atomic import promotion: a successful parse staged rows under a
     * temporary source key; this moves them onto the real one inside a
     * single transaction, so readers never observe an empty or partially
     * imported guide. Re-keying is a plain UPDATE on the `sourceId` column
     * (no row reload into memory), and the live rows were already cleared
     * inside this same transaction so the composite keys never collide.
     *
     * Both source rows are ensured first: the staging key is created by the
     * import that is being promoted, and the live key may be brand new on a
     * first import — a re-key to or from a missing id would silently move
     * nothing (SQLite evaluates the subquery to NULL and matches no rows).
     */
    @Transaction
    suspend fun swapStagedGuideIntoLive(sourceUrl: String, stagingUrl: String) {
        ensureSourceId(sourceUrl)
        ensureSourceId(stagingUrl)

        clearGuideBySource(sourceUrl, keepMatches = true)

        rekeyChannelsSource(oldUrl = stagingUrl, newUrl = sourceUrl)
        rekeyProgramsSource(oldUrl = stagingUrl, newUrl = sourceUrl)
        rekeyChannelAliasesSource(oldUrl = stagingUrl, newUrl = sourceUrl)
        deletePlaylistEpgMatchesForMissingChannels(sourceUrl)

        // The staging source row goes with the rows that named it. It was
        // created above and by the import that is being promoted, and nothing
        // referenced it once the re-key moved its channels and programmes onto
        // the live URL - so leaving it behind added one dead `epg_sources` row
        // per import, for the life of the database (there is no other sweep of
        // that table). Deleted AFTER the re-keys, so no row is orphaned by a
        // delete that ran first.
        deleteSource(stagingUrl)
    }

    /**
     * Removes one source row by its URL. Only ever called for a STAGING url,
     * whose rows the promotion has just re-keyed onto the live one; the live
     * rows' own cleanup is [clearGuideBySource]'s job.
     */
    @Query("DELETE FROM epg_sources WHERE url = :url")
    suspend fun deleteSource(url: String)

    @Query(
        """
        SELECT *
        FROM epg_channels
        WHERE sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)
        """
    )
    suspend fun getChannelsBySource(sourceUrl: String): List<EpgChannelEntity>

    /**
     * Indexed alias lookup for one source and a batch of playlist probe keys.
     * Joined back to the channel row so the resolver can build the same
     * `XmltvChannel` the snapshot path built, and ordered by [aliasId] so
     * collision winners match the snapshot's first/last-win maps.
     */
    @Query(
        """
        SELECT
            a.aliasId AS aliasId,
            a.aliasKey AS aliasKey,
            a.kind AS kind,
            c.id AS channelId,
            c.primaryDisplayName AS primaryDisplayName,
            c.allDisplayNames AS allDisplayNames,
            c.iconUrl AS iconUrl
        FROM epg_channel_aliases a
        JOIN epg_channels c
          ON c.sourceId = a.sourceId AND c.id = a.channelId
        WHERE a.sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)
          AND a.aliasKey IN (:aliasKeys)
        ORDER BY a.aliasId ASC
        """
    )
    suspend fun getGuideAliasMatches(
        sourceUrl: String,
        aliasKeys: List<String>
    ): List<GuideAliasMatchRow>

    @Query("SELECT url FROM epg_sources")
    suspend fun getSourceUrls(): List<String>

    /** Sources holding channels but no alias rows yet (post-migration backfill). */
    @Query(
        """
        SELECT s.url FROM epg_sources s
        WHERE EXISTS (SELECT 1 FROM epg_channels c WHERE c.sourceId = s.id)
          AND NOT EXISTS (SELECT 1 FROM epg_channel_aliases a WHERE a.sourceId = s.id)
        """
    )
    suspend fun sourceUrlsWithChannelsMissingAliases(): List<String>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM epg_channel_aliases a " +
            "WHERE a.sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl) LIMIT 1)"
    )
    suspend fun hasChannelAliasesForSource(sourceUrl: String): Boolean

    /**
     * The first [perChannelLimit] programs per channel in the window: the guide's
     * own rows, without the description/category the full read carries.
     *
     * The SQL returns one ordered index range for the batch; [takePerChannel]
     * keeps the first N of each channel in Kotlin. This replaced a correlated
     * `COUNT(*)` per candidate row, which re-scanned the channel's window for
     * every row it was deciding about. Window functions were never an option:
     * they need SQLite 3.25+, while minSdk is 26 (SQLite 3.19) and Fire OS on the
     * Fire Cube ships 3.22, where the clause is a syntax error that used to
     * force-close the app (Sentry often missed it because the process died
     * before the report flushed). The full ordered range is still bounded by the
     * batch size and the guide's own 22-hour window, and the alternative paid
     * O(programs²) per channel. Equal starts stay in `rowid` order, so the trim
     * remains deterministic.
     */
    @Query(
        """
        SELECT
            p1.channelId AS channelId,
            p1.title AS title,
            '' AS description,
            '' AS category,
            p1.startUtcMillis AS startUtcMillis,
            p1.endUtcMillis AS endUtcMillis
        FROM epg_programs p1
        WHERE p1.sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)
          AND p1.endUtcMillis > :windowStart
          AND p1.startUtcMillis < :windowEnd
          AND p1.channelId IN (:channelIds)
        ORDER BY p1.channelId ASC, p1.startUtcMillis ASC, p1.rowid ASC
        """
    )
    suspend fun getProgramsForChannelsInWindowLiteAll(
        sourceUrl: String,
        channelIds: List<String>,
        windowStart: Long,
        windowEnd: Long
    ): List<EpgProgramRow>

    suspend fun getProgramsForChannelsInWindowLite(
        sourceUrl: String,
        channelIds: List<String>,
        windowStart: Long,
        windowEnd: Long,
        perChannelLimit: Int
    ): List<EpgProgramRow> = getProgramsForChannelsInWindowLiteAll(
        sourceUrl = sourceUrl,
        channelIds = channelIds,
        windowStart = windowStart,
        windowEnd = windowEnd
    ).takePerChannel(perChannelLimit)

    /**
     * The [perChannelLimit] LATEST programs per channel that have already aired,
     * newest first — the guide's "what just finished" rows.
     *
     * The DESC twin of [getProgramsForChannelsInWindowLiteAll] and trimmed by
     * the same [takePerChannel], so "latest N" is the first N of an ordered
     * index range rather than a correlated count. `:nowMillis` and the window
     * floor are the query's own predicates, and equal starts stay in `rowid`
     * order — the same tie-break the ascending read uses, so neither depends on
     * scan order.
     */
    @Query(
        """
        SELECT
            p1.channelId AS channelId,
            p1.title AS title,
            p1.description AS description,
            p1.category AS category,
            p1.startUtcMillis AS startUtcMillis,
            p1.endUtcMillis AS endUtcMillis
        FROM epg_programs p1
        WHERE p1.sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)
          AND p1.endUtcMillis <= :nowMillis
          AND p1.endUtcMillis > :windowStart
          AND p1.channelId IN (:channelIds)
        ORDER BY p1.channelId ASC, p1.startUtcMillis DESC, p1.rowid ASC
        """
    )
    suspend fun getRecentProgramsForChannelsAll(
        sourceUrl: String,
        channelIds: List<String>,
        nowMillis: Long,
        windowStart: Long
    ): List<EpgProgramRow>

    suspend fun getRecentProgramsForChannels(
        sourceUrl: String,
        channelIds: List<String>,
        nowMillis: Long,
        windowStart: Long,
        perChannelLimit: Int
    ): List<EpgProgramRow> = getRecentProgramsForChannelsAll(
        sourceUrl = sourceUrl,
        channelIds = channelIds,
        nowMillis = nowMillis,
        windowStart = windowStart
    ).takePerChannel(perChannelLimit)

    /**
     * The first [perChannelLimit] programs per channel in the window, with the
     * description and category the in-player guide shows.
     *
     * The same ordered batch read and [takePerChannel] trim as the lite query,
     * with this read's own column list: the limit decides how many rows a channel
     * contributes, never which columns they carry.
     */
    @Query(
        """
        SELECT
            p1.channelId AS channelId,
            p1.title AS title,
            p1.description AS description,
            p1.category AS category,
            p1.startUtcMillis AS startUtcMillis,
            p1.endUtcMillis AS endUtcMillis
        FROM epg_programs p1
        WHERE p1.sourceId = (SELECT id FROM epg_sources WHERE url = :sourceUrl)
          AND p1.endUtcMillis > :windowStart
          AND p1.startUtcMillis < :windowEnd
          AND p1.channelId IN (:channelIds)
        ORDER BY p1.channelId ASC, p1.startUtcMillis ASC, p1.rowid ASC
        """
    )
    suspend fun getProgramsForChannelsInWindowAll(
        sourceUrl: String,
        channelIds: List<String>,
        windowStart: Long,
        windowEnd: Long
    ): List<EpgProgramRow>

    suspend fun getProgramsForChannelsInWindow(
        sourceUrl: String,
        channelIds: List<String>,
        windowStart: Long,
        windowEnd: Long,
        perChannelLimit: Int
    ): List<EpgProgramRow> = getProgramsForChannelsInWindowAll(
        sourceUrl = sourceUrl,
        channelIds = channelIds,
        windowStart = windowStart,
        windowEnd = windowEnd
    ).takePerChannel(perChannelLimit)

    /**
     * Guide-wide program search: title match on every channel, limited to
     * programs that have not finished yet ("what's on with X tonight").
     *
     * This is the SUBSTRING half of the search and the slower one: a leading
     * wildcard cannot use an index, so it scans and sorts every program that
     * has not finished yet. It runs only when the indexed search (below) found
     * nothing, and it is what lets a mid-word fragment ("waii" for "Hawaii
     * Five-0") still match. [pattern] is a `%q%` pattern built by
     * `likeContainsPattern`, which escapes `%`, `_` and `\` so those are
     * matched literally; the ESCAPE clause must match that escaping.
     *
     * Deliberately NOT filtered by source or channel: the caller drops
     * hits whose channel is hidden and maps the rest through the guide's own
     * channel list, which is the only place that knows what is visible.
     * SQLite's LIKE is case-insensitive for ASCII, so no COLLATE is needed.
     */
    @Query(
        """
        SELECT
            channelId,
            title,
            description,
            category,
            startUtcMillis,
            endUtcMillis
        FROM epg_programs
        WHERE title LIKE :pattern ESCAPE '\'
          AND endUtcMillis > :fromMillis
        ORDER BY startUtcMillis ASC
        LIMIT :limit
        """
    )
    suspend fun searchProgramsByTitleLike(
        pattern: String,
        fromMillis: Long,
        limit: Int
    ): List<EpgProgramRow>

    /**
     * Indexed half of the guide search: [query] carries an FTS4 `MATCH`
     * expression against `epg_programs_fts`, joined back to `epg_programs` on
     * the program id so an index entry whose program is gone cannot surface.
     * Throws when the index is missing, which the caller treats as "use the
     * LIKE scan". Raw because the FTS table lives outside Room's schema
     * (see EpgSearchIndex for why it is not a `@Fts4` entity).
     */
    @RawQuery
    suspend fun searchProgramsByTitleFts(query: SupportSQLiteQuery): List<EpgProgramRow>

    /**
     * The unindexed half of the sports hub's term search (see
     * [likeTermsQuery] and `EpgTermLookup`): a `LIKE` scan the FTS index's empty
     * answer falls back to. Raw for the same reason the indexed query is - the
     * statement is built per matchup, one title/description pair per term.
     */
    @RawQuery
    suspend fun searchProgramsByTitleTermsLike(query: SupportSQLiteQuery): List<EpgProgramRow>
}
