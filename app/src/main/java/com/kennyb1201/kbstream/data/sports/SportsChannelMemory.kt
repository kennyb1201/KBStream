package com.kennyb1201.kbstream.data.sports

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * Which channel the viewer picked for a game, so the matcher stops guessing
 * next time.
 *
 * Reported problem: the hub resolved a game to a channel, the viewer knew it
 * was the wrong one and picked another, and the correction evaporated - the
 * next game involving that team went back to the same wrong guess and had to
 * be corrected again. The matcher is a set of heuristics and it cannot learn;
 * this is where it is taught.
 *
 * Keyed by the MATCHUP first and by each team second (2026-12-01).
 *
 * It used to be keyed by the teams alone, deliberately: a game has two teams, so
 * a pick was recorded under BOTH and either one could bring it back. That reads
 * every correction as a fact about the LINEUP ("my provider puts the Lightning
 * on channel 2100"), and half the time it is - but the other half it is a fact
 * about one GAME ("the regional feed carried Lightning-Panthers tonight").
 * Stored identically, the second kind became permanent and team-wide: a viewer
 * corrected one game, and the next week's Lightning-Bruins - a national
 * broadcast the guide matched STRONG on ESPN - opened the regional feed instead,
 * and Panthers-Bruins did too. Nothing could argue with it, because the key
 * carried no opponent, no date and no game id.
 *
 * So a pick is written under [matchupKey] (both [SportsTeam.favoriteKey]s,
 * sorted, so a home/away flip is the same matchup) AND under each team. The
 * matchup record is the primary one and wins outright - the same two teams
 * meeting again is the case the memory exists for. The team records are kept as
 * the provider-mapping fallback, and `SportsChannelMatcher` demotes them behind
 * a guide row that names both teams.
 *
 * Keys are [SportsTeam.favoriteKey]s rather than display names, because the key
 * is stable across the renames and network changes that make a name a poor
 * identity - and because the key is league-scoped, so the same abbreviation in
 * another league cannot collide.
 *
 * Per profile and never synced, like the favorite teams beside it: a playlist
 * mapping ("my provider puts the Lightning on channel 2100") is a fact about
 * this viewer's lineup, not about the account.
 *
 * [recall] and [recallMatchup] validate against the CURRENT channel list before
 * answering. A remembered id whose channel is gone - the provider renumbered,
 * the playlist was swapped - is not returned; the caller falls through to the
 * tiers as though nothing had been remembered, rather than being handed a dead
 * id.
 */
internal object SportsChannelMemory {

    private const val TAG = "SPORTS_CHANNEL_MEMORY"

    /**
     * How many entries EACH map (teams, matchups) keeps.
     *
     * A viewer's playlist mapping does not expire - channel 2100 is still the
     * Lightning next season - so there is no TTL here, only a bound, so a
     * long-lived install cannot grow the file forever. 200 teams is more than
     * any fan follows, and 200 matchups is a season of corrections for one
     * viewer; the oldest entry in a map is dropped past the cap.
     */
    internal const val MAX_ENTRIES = 200

    private const val PREFS_BASE = "sports_channel_memory"
    private const val KEY_ENTRIES = "sports_channel_memory"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * teamKey -> channel id ([teams]) and matchupKey -> channel id ([matchups]).
     *
     * Each map's ITERATION ORDER is the recency order: [record] re-inserts a key
     * at the end on every write, and evicts from the front, so a plain map is
     * the LRU list. kotlinx's decoder rebuilds a LinkedHashMap in document
     * order, so the order survives a round trip.
     *
     * [matchups] is DEFAULTED and [json] ignores unknown keys, so a blob written
     * before the matchup key existed decodes with an empty map and the team
     * records in it keep answering as the demoted fallback - no migration, no
     * sweep, and the old entries leave on their own as they are overwritten or
     * evicted.
     */
    @Serializable
    private data class Store(
        val teams: Map<String, String> = emptyMap(),
        val matchups: Map<String, String> = emptyMap(),
    )

    /**
     * Records that the viewer chose [channelId] for a game involving [teamKey].
     *
     * Last write wins, which is the point: the freshest correction is the
     * truest one, so re-remembering a team supersedes what was there - and
     * moves it to the front of the eviction queue.
     *
     * The matchup records are untouched: this is the per-team fallback (a
     * provider mapping, and a tournament's own pick), not a game's correction.
     */
    @Synchronized
    fun remember(context: Context, teamKey: String, channelId: String) {
        record(context, teams = listOf(teamKey), matchups = emptyList(), channelId = channelId)
    }

    /**
     * The matchup key for [game]: its two [SportsTeam.favoriteKey]s, SORTED, so
     * Panthers at Lightning and Lightning at Panthers are one matchup.
     *
     * The favourite key is already league-scoped ("hockey/nhl:tbl"), so the same
     * abbreviation in another league cannot collide, and the sort is total: the
     * home/away flip is the only thing a feed or an ESPN refresh changes about a
     * fixture's identity, and it must not be a different correction.
     */
    fun matchupKey(game: SportsGame): String =
        listOf(game.home.favoriteKey.trim(), game.away.favoriteKey.trim())
            .filter { it.isNotEmpty() }
            .sorted()
            .joinToString("|")

    /**
     * Records one manual pick for [game]: under the MATCHUP (the primary record,
     * see [matchupKey]) and under each team (the provider-mapping fallback).
     *
     * One write, not three: a pick that landed under the matchup but not the
     * teams - or the reverse - would be a half-remembered correction, and all
     * three keys live in one file anyway.
     */
    @Synchronized
    fun rememberPick(context: Context, game: SportsGame, channelId: String) {
        record(
            context,
            teams = listOf(game.home.favoriteKey, game.away.favoriteKey),
            matchups = listOf(matchupKey(game)),
            channelId = channelId
        )
    }

    /**
     * Writes [channelId] under every non-blank key in [teams] and [matchups],
     * evicting each map's oldest entry past [MAX_ENTRIES].
     *
     * Callers hold the lock; the read-modify-write is one pass so a game's
     * three keys always land in the same blob.
     */
    private fun record(
        context: Context,
        teams: List<String>,
        matchups: List<String>,
        channelId: String,
    ) {
        val id = channelId.trim()
        val teamKeys = teams.map { it.trim() }.filter { it.isNotEmpty() }
        val matchupKeys = matchups.map { it.trim() }.filter { it.isNotEmpty() }
        if (id.isEmpty() || (teamKeys.isEmpty() && matchupKeys.isEmpty())) return
        runCatching {
            val store = read(context)
            val teamMap = LinkedHashMap(store.teams)
            val matchupMap = LinkedHashMap(store.matchups)
            teamKeys.forEach { putBounded(teamMap, it, id) }
            matchupKeys.forEach { putBounded(matchupMap, it, id) }
            write(context, Store(teams = teamMap, matchups = matchupMap))
        }.onFailure {
            Log.w(TAG, "remember failed: ${it.message}")
        }
    }

    /** Last write wins, and the map's insertion order is the eviction order. */
    private fun putBounded(map: LinkedHashMap<String, String>, key: String, id: String) {
        map.remove(key)
        map[key] = id
        while (map.size > MAX_ENTRIES) {
            val oldest = map.keys.firstOrNull() ?: break
            map.remove(oldest)
        }
    }

    /**
     * Records one manual pick for [event]: a tournament has no teams to key, so
     * the pick hangs off the event's own stable name (see
     * [TournamentEvent.favoriteKey]) and the next round or broadcast of it opens
     * where the viewer put it.
     */
    fun rememberTournamentPick(context: Context, event: TournamentEvent, channelId: String) {
        remember(context, event.favoriteKey, channelId)
    }

    /**
     * The remembered channel for [teamKey], or null.
     *
     * The per-TEAM fallback, not the primary record (see [recallMatchup]): it
     * cannot tell a provider mapping from a game-carriage fact, so the matcher
     * only lets it lead where the guide has no strong answer.
     *
     * Null when nothing is remembered, and null when the remembered id is not
     * in [channels] - a playlist that no longer carries it must not be handed a
     * dead id, and the caller falls back to the tiers.
     */
    fun recall(context: Context, teamKey: String, channels: List<IptvChannel>): IptvChannel? {
        val key = teamKey.trim()
        if (key.isEmpty() || channels.isEmpty()) return null
        val id = runCatching { read(context).teams[key] }.getOrNull() ?: return null
        return channels.firstOrNull { it.id == id }
    }

    /**
     * The remembered channel for [game]'s MATCHUP, or null.
     *
     * This is the correction the viewer actually made: a pick on
     * Lightning-Panthers answers for Lightning-Panthers and for nothing else -
     * neither Lightning-Bruins nor Panthers-Bruins. Same playlist-presence rule
     * as [recall]: a channel the provider no longer carries answers null and the
     * caller falls through to the tiers.
     */
    fun recallMatchup(context: Context, game: SportsGame, channels: List<IptvChannel>): IptvChannel? {
        if (channels.isEmpty()) return null
        val key = matchupKey(game)
        if (key.isEmpty()) return null
        val id = runCatching { read(context).matchups[key] }.getOrNull() ?: return null
        return channels.firstOrNull { it.id == id }
    }

    /**
     * One pass's read of the memory, decoded once and reused for every card.
     *
     * The pass owns the snapshot: a correction written mid-pass is seen by the
     * next pass (the writer nulls the match key, as today), never by a half-read
     * card.  Recall validates through the pass's own channel-by-id map instead of
     * scanning the playlist per card.
     */
    class Snapshot internal constructor(
        private val teams: Map<String, String>,
        private val matchups: Map<String, String>,
    ) {
        /** Per-team fallback, from the snapshot, validated against [channelById]. */
        fun recall(teamKey: String, channelById: Map<String, IptvChannel>): IptvChannel? {
            val key = teamKey.trim()
            if (key.isEmpty() || channelById.isEmpty()) return null
            val id = teams[key] ?: return null
            return channelById[id]
        }

        /** Matchup pick, from the snapshot, validated against [channelById]. */
        fun recallMatchup(game: SportsGame, channelById: Map<String, IptvChannel>): IptvChannel? {
            if (channelById.isEmpty()) return null
            val key = matchupKey(game)
            if (key.isEmpty()) return null
            val id = matchups[key] ?: return null
            return channelById[id]
        }
    }

    /** Reads and decodes the store once for a matching pass. */
    fun snapshot(context: Context): Snapshot {
        val store = runCatching { read(context) }.getOrDefault(Store())
        return Snapshot(store.teams, store.matchups)
    }

    /** Forgets every mapping: the settings panel's one row. */
    @Synchronized
    fun clear(context: Context) {
        runCatching { write(context, Store()) }.onFailure {
            Log.w(TAG, "clear failed: ${it.message}")
        }
    }

    private fun read(context: Context): Store {
        val raw = prefs(context).getString(KEY_ENTRIES, null) ?: return Store()
        return runCatching { json.decodeFromString(Store.serializer(), raw) }
            .getOrElse {
                // A corrupt blob must never change what plays: drop and restart.
                Log.w(TAG, "store unreadable; resetting (${it.message})")
                Store()
            }
    }

    private fun write(context: Context, store: Store) {
        prefs(context)
            .edit()
            .putString(KEY_ENTRIES, json.encodeToString(Store.serializer(), store))
            .apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        Prefs.file(context.applicationContext, ProfileStorage.prefsName(context.applicationContext, PREFS_BASE))
}
