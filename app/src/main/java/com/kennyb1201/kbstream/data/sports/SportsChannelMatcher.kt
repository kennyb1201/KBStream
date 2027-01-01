package com.kennyb1201.kbstream.data.sports

import com.kennyb1201.kbstream.data.iptv.IptvChannel
import kotlin.math.abs

/**
 * One EPG program, as the matcher sees it.
 *
 * Deliberately not the guide's own row types: the matcher needs a few facts per
 * program - which channel airs it, what it is called, what it is about, and when
 * it runs - and taking those by value keeps the rule pure and testable without a
 * database, a playlist or a ViewModel.
 */
data class MatcherProgram(
    val channelId: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    /**
     * The guide's own synopsis, where it has one.
     *
     * Providers routinely title a game generically ("NHL Hockey") and name the
     * two teams only in the description ("The Tampa Bay Lightning visit the
     * Florida Panthers at Amerant Bank Arena."). Tier 1 reads it as a strictly
     * WEAKER signal than the title - a synopsis naming both teams can be a
     * preview show, while a title naming both is the game itself.
     */
    val description: String? = null,
) {
    /**
     * [title]'s tokens, worked out once for the pass that holds this row.
     *
     * The guide tier and its trace read the same row's title for EVERY card on
     * the slate - the trace alone reads every program's title and description
     * per card - and re-tokenizing them each time was pure repetition: identical
     * strings, identical answer. The row is built by a pass and dropped with it,
     * so this cache cannot outlive the guide it came from. NONE is safe because a
     * pass reads its rows on one dispatcher; a second thread would at worst
     * tokenize the same string twice.
     */
    internal val titleTokens: List<String> by lazy(LazyThreadSafetyMode.NONE) {
        tokensFor(title)
    }

    /** [description]'s tokens, cached for the same reason as [titleTokens]. */
    internal val descriptionTokens: List<String> by lazy(LazyThreadSafetyMode.NONE) {
        tokensFor(description.orEmpty())
    }

    internal companion object {
        /** Batch D2: token lists survive across the pass's phase-1/phase-2 rows. */
        private const val MAX_TOKEN_CACHE = 2048
        private val tokenCache = object : LinkedHashMap<String, List<String>>(256, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, List<String>>?,
            ): Boolean = size > MAX_TOKEN_CACHE
        }

        private fun tokensFor(raw: String): List<String> = synchronized(tokenCache) {
            tokenCache.getOrPut(raw) { SportsChannelMatcher.words(raw) }
        }
    }
}

/**
 * A game's two sides' name forms, resolved ONCE for a matching pass.
 *
 * The tiers used to call [SportsChannelMatcher.strongVariants] for every program
 * they looked at, which on a full slate is tens of thousands of rebuilds of the
 * same two teams' word-lists - the single biggest cost in the match loop. The
 * forms do not change between programs, so the caller builds this once per game
 * and hands it back on each call; the matching rules themselves are untouched.
 */
data class TeamVariants(
    val away: List<List<String>>,
    val home: List<List<String>>,
    /** Batch D2: city tokens hoisted once beside the variants (null = derive once). */
    val awayCity: List<String>? = null,
    val homeCity: List<String>? = null,
)

/**
 * Picks the playlist channel that is carrying a game, or null.
 *
 * Tiers, strongest first, and it never guesses past them: a wrong game on the
 * wrong channel is worse than "Not in your playlist".
 *
 *  0. **The viewer's own past pick**, in two scopes since 2026-12-01.
 *     A pick made on THIS matchup (the `rememberedMatchup` argument) wins
 *     outright: the same two teams meeting again - a playoff series on the same
 *     regional feed - is what the correction was made for, so it leads the
 *     guide's own rows too. A pick made on a TEAM (`remembered`) is the weaker
 *     record: it cannot tell a provider mapping ("the Lightning are on 2100")
 *     from a game-carriage fact ("the regional carried Lightning-Panthers
 *     tonight"), so it leads only where the guide has no STRONG row naming both
 *     teams. Beside a strong row it is offered BEHIND the tiers as a backup,
 *     never as the head - which is the fix for a one-game correction that used
 *     to win every later game of both teams, including a national broadcast the
 *     guide matched by both real names.
 *
 *     Either pick that is gone from the playlist falls through to the tiers
 *     below.
 *  1. **EPG program match.** The program airing at the game's start names BOTH
 *     teams - first in its TITLE, and then in its DESCRIPTION (a synopsis can
 *     be a preview show, so it is the weaker text). This finds the game on any
 *     network - national, an RSN, or a team channel - without knowing the
 *     network in advance. A single-team hit is a pregame show or a repeat, not
 *     the game, and a hit that names one side by its CITY alone is weaker
 *     still: it is only used when no full hit exists (see [guideFeeds]). That
 *     description pass is what the tests call tier 1b; the name pass below is
 *     1c.
 *  1c. **Channel-name matchup.** The channel's OWN NAME names the game - a
 *     per-game League Pass feed called "Timberwolves @ Magic". This runs on
 *     every game, not as a fallback: a provider generates that name for this
 *     game tonight, so it is carriage evidence, while a guide row is a schedule
 *     claim that outlives schedule changes. It is also the only tier that can
 *     see a matchup channel with NO guide data at all, which is how those feeds
 *     ship (see [nameHits]).
 *  2. **Broadcast network match.** ESPN's own `broadcasts[].names` resolved
 *     against the playlist by normalized name. "ESPN" must not land on "ESPN2"
 *     - or on "ESPN AU" - when an ESPN feed is in the playlist: exact, then the
 *     qualified domestic feed, then the international variant, then the family.
 *     A streaming-exclusive name ([STREAMING_EXCLUSIVES]) never matches here at
 *     all - no cable channel carries it - so a game ESPN+ streams is found by
 *     the EPG tier (the RSN or local channel simulcasting it) or the team's own
 *     RSN. If tier 1 keeps missing those, that is a bug in [guideFeeds] (team-name
 *     variants, window width) to fix THERE, not a reason to widen tier 2.
 *
 * The two are not exclusive. The guide says WHAT is airing, the broadcast list
 * says WHERE the game is carried, and a viewer reads both as facts about their
 * own playlist - so the feeds the named network resolves to lead the guide's
 * hits when the guide agrees with the network, and are offered ahead of a
 * stranger's hit when it does not (see [guideFeeds]).
 *  3. **Team RSN fallback.** A small static map of team abbreviation -> the
 *     regional networks that carry them, home team first. Last resort, and
 *     best-effort by design.
 *
 * [matches] returns the same answer as a LIST: every confident hit, strongest
 * first, so a provider that airs one game on two feeds has a backup to fall to
 * and the sheet can offer it. [match] is its head, unchanged - a backup can
 * never displace the feed a card used to play.
 *
 * Pure: no I/O, no clock of its own, no Compose. [SportsChannelMatcherTest] pins
 * every tier and the ordering between them.
 */
internal object SportsChannelMatcher {

    /**
     * How far either side of a game's scheduled start a matching EPG program may
     * sit. Broadcasts routinely start a few minutes late, and a provider's
     * schedule is not to the second; 45 minutes is wide enough for the real
     * drift and narrow enough that the previous or next program cannot qualify.
     */
    const val EPG_WINDOW_MS = 45L * 60_000L

    /**
     * How many feeds one game keeps.
     *
     * Four is a long enough ladder to reach a working feed and short enough to
     * stay honest: the player itself auto-advances over at most two of them (see
     * its own switch cap), and a sheet offering ten rows of "maybe the game is
     * on this one" would be guessing in public. The primary is always first, so
     * the cap can never change what a card plays.
     */
    const val MAX_MATCHES = 4

    /**
     * The weakest [ChannelIndex] resolution strength that still counts as the
     * feed a broadcast name MEANS: 5 an exact name, 4 the same brand under a
     * domestic qualifier ("ESPN HD").
     *
     * Everything below is the brand's OTHER feeds - a foreign-region variant
     * (3, "ESPN AU"), a different channel sharing the prefix (2, "ESPN2",
     * "ESPN+3"), a name that merely contains it (1). Those can air the game and
     * are worth a backup slot, but they are not what the broadcast name says,
     * so a guide row on one of them must never be why the plain channel is
     * absent (see [fillFor]).
     */
    private const val PRIMARY_NETWORK_STRENGTH = 4

    /**
     * Known national networks, normalized form -> canonical form.
     *
     * Only the forms that genuinely differ are listed (a broadcast "FS1" against
     * a playlist's "FOX Sports 1"); a name that normalizes to itself needs no
     * entry, which is why most of the aliases above the table are absent.
     */
    private val NETWORK_ALIASES: Map<String, String> = mapOf(
        "foxsports1" to "fs1",
        "foxsports2" to "fs2",
        "nbcsn" to "nbcsports",
        "nbcsportsnetwork" to "nbcsports",
        "nbcsportnetwork" to "nbcsports",
        "cbssportsnetwork" to "cbssn",
        "nbatelevision" to "nbatv",
        "nflnet" to "nflnetwork",
    )

    /**
     * Streaming services with no playlist equivalent.
     *
     * A broadcast naming one must not resolve to a similarly-named cable channel:
     * "ESPN+" is not "ESPN", and matching it there plays the WRONG channel with
     * confidence - the exact failure tier 2 is built to avoid. These services are
     * exclusive to their own app, so there is nothing in a provider's cable lineup
     * to match; returning nothing lets the caller fall through to the EPG tier
     * (the local/RSN simulcast a guide row names) and then the team RSN map.
     *
     * Data, not code: a service that turns out to simulcast is removed here, one
     * line. "Prime Video" is deliberately absent - Thursday Night Football is also
     * on local channels, and the EPG tier finds those - so only services whose
     * games are exclusive to the app belong.
     */
    private val STREAMING_EXCLUSIVES: Set<String> = setOf(
        "espn+",
        "appletv+",
        "peacock",
        "dazn",
        "paramount+",
    )

    /**
     * Two-letter region codes marking a channel as a non-domestic feed of its
     * brand ("ESPN AU"). Only codes that cannot be mistaken for ordinary words:
     * "in", "us", "it", "is" and their kin are deliberately absent, so a name
     * like "ESPN Inside" can never read as international.
     *
     * Data, not code: grown from observed misses like STREAMING_EXCLUSIVES and
     * TEAM_SHORT_FORMS - "au" is the Georgia/Auburn miss of 2026-10-17, when the
     * hub served ESPN AU for an ESPN broadcast. A code earns its place the same
     * way: a real card that picked the wrong region's feed.
     */
    private val INTERNATIONAL_REGION_CODES: Set<String> = setOf("au", "uk", "ca", "nz", "ie")

    /** Batch F1: full country/region words that mark a non-domestic feed anywhere. */
    private val INTERNATIONAL_REGION_WORDS: Set<String> = setOf(
        "australia", "canada", "zealand", "ireland", "england", "scotland", "wales",
        "britain", "british", "europe", "asia", "africa", "latam", "india", "mexico",
        "brasil", "brazil", "spain", "france", "germany", "italy", "portugal",
        "netherlands", "poland", "turkey", "japan", "korea", "china", "taiwan",
        "singapore", "malaysia", "indonesia", "thailand", "philippines", "pakistan",
        "hongkong", "caribbean"
    )

    /** Phrases that normalize to one compact token, so they need substring checks. */
    private val INTERNATIONAL_REGION_PHRASES: List<String> = listOf(
        "australia", "canada", "newzealand", "unitedkingdom", "greatbritain",
        "ireland", "england", "scotland", "wales", "southafrica", "latinamerica",
        "middleeast", "newzealand", "puertorico", "srilanka"
    )

    /** Batch F1: domestic qualifiers stripped before checking the brand itself. */
    private val DOMESTIC_QUALIFIERS: Set<String> = setOf(
        "us", "usa", "hd", "fhd", "uhd", "sd", "4k", "8k", "hq", "1080p", "1080",
        "720p", "720", "2160p", "2160", "1080i", "fil", "feed"
    )

    /** Batch F1: true when ANY token is a region code or country name. */
    private fun List<String>.isInternationalVariant(): Boolean =
        any { it in INTERNATIONAL_REGION_CODES || it in INTERNATIONAL_REGION_WORDS }

    private fun containsCountryPhrase(compact: String): Boolean =
        INTERNATIONAL_REGION_PHRASES.any { compact.contains(it) }

    /** Batch F2: tvg-id suffix and group-title country signals count as region. */
    private fun channelRegionSignal(channel: IptvChannel): Boolean {
        val tvg = channel.tvgId.orEmpty().lowercase()
        if (tvg.isNotEmpty()) {
            val suffix = tvg.substringAfterLast('.', "").substringAfterLast('-', "")
            if (suffix.length == 2 && suffix in INTERNATIONAL_REGION_CODES) return true
        }
        val group = channel.groupTitle.orEmpty()
        if (group.isBlank()) return false
        val groupWords = words(group)
        if (groupWords.isInternationalVariant()) return true
        return containsCountryPhrase(compact(group))
    }

    /** Batch F4: a channel that is a foreign-region feed by name or signal. */
    private fun channelIsInternationalVariant(channel: IptvChannel): Boolean {
        val name = channel.displayName.ifBlank { channel.name }
        if (words(name).isInternationalVariant()) return true
        if (containsCountryPhrase(compact(name))) return true
        return channelRegionSignal(channel)
    }

    /**
     * Alternate names a provider's EPG uses in place of a team's own, keyed by
     * the short form seen in the guide and valued with the team's full name it
     * stands for ("TBL" -> "Tampa Bay Lightning").
     *
     * EMPTY on purpose. An entry goes in only when a real EPG title that missed
     * proves the need, and the title goes in the comment beside it - this is data
     * grown from observed misses, never from imagination. [strongVariants] reads
     * it, so an entry here is the last team-name variant before city-alone.
     */
    val TEAM_SHORT_FORMS: Map<String, String> = emptyMap()

    /**
     * `LEAGUE:ABBR` -> the regional networks that carry the team.
     *
     * Data, not code: a league's RSN situation changes every year and this is
     * the only part of the matcher that needs editing when it does. It is the
     * LAST resort behind a real EPG match and a real network name.
     *
     * The asymmetry is the point, and it is why this stays small: a MISSING
     * entry costs nothing but a "not in your playlist" on a game that had no
     * other signal, while a WRONG one offers a feed that is not carrying the
     * game - so a team whose own regional network is not known here is
     * deliberately absent rather than guessed. The NHL block was added whole
     * (2026-10-27): the league had no entries at all, so every regional hockey
     * game fell straight through to "not in your playlist" whenever the guide
     * and the feed's own network names both missed, which for a regional
     * hockey game on an IPTV lineup is the ordinary case (audit C12's remaining
     * half - the league-blind key was the other half, already fixed).
     *
     * The league is in the key because an abbreviation is not unique across
     * them (see [rsnNetworks]): `SF` belongs to one team here and could be
     * another league's tomorrow, and `CHI`/`CWS` share a city outright.
     */
    val TEAM_RSN: Map<String, List<String>> = mapOf(
        // Keys are "LEAGUE:ABBR" (the league path's last segment, upper-cased):
        // see rsnNetworks for why the league is part of the key rather than the
        // abbreviation alone.
        // MLB
        "MLB:NYY" to listOf("YES Network"),
        "MLB:NYM" to listOf("SNY"),
        "MLB:BOS" to listOf("NESN"),
        "MLB:LAD" to listOf("Spectrum SportsNet LA"),
        "MLB:LAA" to listOf("FanDuel Sports Network West", "Bally Sports West"),
        "MLB:CHC" to listOf("Marquee Sports Network"),
        "MLB:CWS" to listOf("Chicago Sports Network"),
        "MLB:PHI" to listOf("NBC Sports Philadelphia"),
        "MLB:SF" to listOf("NBC Sports Bay Area"),
        "MLB:SEA" to listOf("Root Sports Northwest"),
        "MLB:BAL" to listOf("MASN"),
        "MLB:WSH" to listOf("MASN"),
        "MLB:ATL" to listOf("FanDuel Sports Network South"),
        "MLB:DET" to listOf("FanDuel Sports Network Detroit"),
        "MLB:CLE" to listOf("FanDuel Sports Network Great Lakes"),
        "MLB:MIN" to listOf("FanDuel Sports Network North"),
        "MLB:KC" to listOf("FanDuel Sports Network Kansas City"),
        "MLB:STL" to listOf("FanDuel Sports Network Midwest"),
        "MLB:HOU" to listOf("Space City Home Network"),
        "MLB:TEX" to listOf("FanDuel Sports Network Southwest"),
        "MLB:COL" to listOf("Rockies.TV"),
        "MLB:SD" to listOf("Padres.TV"),
        "MLB:ARI" to listOf("Diamondbacks.TV"),
        "MLB:MIL" to listOf("FanDuel Sports Network Wisconsin"),
        "MLB:PIT" to listOf("SportsNet Pittsburgh"),
        "MLB:CIN" to listOf("FanDuel Sports Network Ohio"),
        "MLB:TOR" to listOf("Sportsnet"),
        // NBA
        "NBA:LAL" to listOf("Spectrum SportsNet"),
        "NBA:LAC" to listOf("FanDuel Sports Network SoCal"),
        "NBA:BKN" to listOf("YES Network"),
        "NBA:POR" to listOf("Root Sports Plus"),
        // The rest of the league (2026-10-27): four teams had entries, so a
        // regional NBA game outside those four markets had nothing behind the
        // guide. Same rule as the NHL block below - the team's own network, or
        // no entry.
        "NBA:ATL" to listOf("FanDuel Sports Network Southeast"),
        "NBA:BOS" to listOf("NBC Sports Boston"),
        "NBA:CHA" to listOf("FanDuel Sports Network Southeast"),
        "NBA:CHI" to listOf("Chicago Sports Network"),
        "NBA:CLE" to listOf("FanDuel Sports Network Ohio"),
        "NBA:DAL" to listOf("FanDuel Sports Network Southwest"),
        "NBA:DEN" to listOf("Altitude"),
        "NBA:DET" to listOf("FanDuel Sports Network Detroit"),
        "NBA:GS" to listOf("NBC Sports Bay Area"),
        "NBA:HOU" to listOf("Space City Home Network"),
        "NBA:IND" to listOf("FanDuel Sports Network Indiana"),
        "NBA:MEM" to listOf("FanDuel Sports Network Southeast"),
        "NBA:MIA" to listOf("FanDuel Sports Network Sun"),
        "NBA:MIL" to listOf("FanDuel Sports Network Wisconsin"),
        "NBA:MIN" to listOf("FanDuel Sports Network North"),
        "NBA:NYK" to listOf("MSG Network"),
        "NBA:OKC" to listOf("FanDuel Sports Network Oklahoma"),
        "NBA:ORL" to listOf("FanDuel Sports Network Florida"),
        "NBA:PHI" to listOf("NBC Sports Philadelphia"),
        "NBA:SA" to listOf("FanDuel Sports Network Southwest"),
        "NBA:SAC" to listOf("NBC Sports California"),
        "NBA:TOR" to listOf("Sportsnet"),
        "NBA:WAS" to listOf("Monumental Sports Network"),
        // NFL
        "NFL:NYG" to listOf("MSG Network"),
        "NFL:NYJ" to listOf("MSG Network"),
        "NFL:NE" to listOf("NBC Sports Boston"),
        "NFL:CHI" to listOf("Chicago Sports Network"),
        // NHL
        "NHL:ANA" to listOf("FanDuel Sports Network SoCal"),
        "NHL:BOS" to listOf("NESN"),
        "NHL:BUF" to listOf("MSG Network"),
        "NHL:CAR" to listOf("FanDuel Sports Network South"),
        "NHL:CBJ" to listOf("FanDuel Sports Network Ohio"),
        "NHL:CHI" to listOf("Chicago Sports Network"),
        "NHL:COL" to listOf("Altitude"),
        "NHL:DAL" to listOf("FanDuel Sports Network Southwest"),
        "NHL:DET" to listOf("FanDuel Sports Network Detroit"),
        "NHL:FLA" to listOf("FanDuel Sports Network Florida"),
        "NHL:LA" to listOf("FanDuel Sports Network West"),
        "NHL:MIN" to listOf("FanDuel Sports Network North"),
        "NHL:NJ" to listOf("MSG Sportsnet"),
        "NHL:NSH" to listOf("FanDuel Sports Network South"),
        "NHL:NYI" to listOf("MSG Sportsnet"),
        "NHL:NYR" to listOf("MSG Network"),
        "NHL:PHI" to listOf("NBC Sports Philadelphia"),
        "NHL:PIT" to listOf("SportsNet Pittsburgh"),
        "NHL:SJ" to listOf("NBC Sports California"),
        "NHL:STL" to listOf("FanDuel Sports Network Midwest"),
        "NHL:TB" to listOf("FanDuel Sports Network Sun"),
        "NHL:WSH" to listOf("Monumental Sports Network"),
    )

    /** The channel carrying [game], or null when no tier is confident. */
    fun match(
        game: SportsGame,
        channels: List<IptvChannel>,
        programs: List<MatcherProgram>,
        remembered: (String) -> IptvChannel? = { null },
        rememberedMatchup: (SportsGame) -> IptvChannel? = { null },
    ): IptvChannel? =
        matches(game, channels, programs, remembered, rememberedMatchup).firstOrNull()

    /**
     * Every channel the playlist carries [game] on, strongest first.
     *
     * The head is exactly what [match] has always returned; everything behind it
     * is a feed the playlist also holds for the same game, in the order a viewer
     * would want to fall to: the rest of tier 1 (another channel the guide says
     * is airing it), a channel whose own name names the matchup, then the
     * networks the feed names, then the teams' own regional networks - and, when
     * nothing stronger answered, a lone team channel.
     *
     * The channels a broadcast NAME resolves to are the one class that is never
     * ahead of real evidence: they are a backup behind every guide and
     * matchup-name hit, and lead only when there is nothing else (see the
     * ordering note in the body). The one exception is the feed the name MEANS
     * when the guide agreed only on a VARIANT of its network (plain ESPN beside
     * ESPN AU or ESPN+3): that feed leads, because the variant's row must never
     * be why the channel the game actually names is missing (field report
     * 2026-12-01, see [fillFor]).
     *
     * [rememberedMatchup] is the viewer's own correction for THIS matchup (see
     * `SportsChannelMemory.matchupKey`), and it leads outright. [remembered] is
     * the per-TEAM memory, kept as the provider-mapping fallback: it leads only
     * when the guide has no strong row, and is otherwise offered behind the
     * tiers (see [compose]). Both are lambdas so the matcher stays pure - the
     * caller owns the storage - and a hit still LEADs rather than replacing: the
     * tiers below run, so the other feeds the playlist holds for the same game
     * stay behind it and the sheet still has backups to offer (see [leadWith]).
     */
    fun matches(
        game: SportsGame,
        channels: List<IptvChannel>,
        programs: List<MatcherProgram>,
        remembered: (String) -> IptvChannel? = { null },
        /**
         * The viewer's own pick for THIS matchup, or null. A second lambda rather
         * than a widened `remembered` so a caller that only has the team memory
         * keeps compiling, and so the two scopes stay visibly different things.
         */
        rememberedMatchup: (SportsGame) -> IptvChannel? = { null },
        /**
         * The id -> channel map the caller already built for this pass. Defaults
         * to building it here, which is what a one-off call wants; a pass over a
         * whole slate passes the shared one and never rebuilds it per game.
         */
        channelById: Map<String, IptvChannel> = channels.associateBy { it.id },
        /**
         * The game's two sides' name forms, built once by the caller. Defaults to
         * resolving them here; see [TeamVariants] for why a pass must not let
         * this happen per program.
         */
        variants: TeamVariants = TeamVariants(
            away = strongVariants(game.away),
            home = strongVariants(game.home),
        ),
        /**
         * The pass's channel index, built once and handed to EVERY card the pass
         * matches (see [ChannelIndex]): the names it normalizes are the playlist's
         * and do not change under a pass. Defaults to building one here, which is
         * what a one-off call wants.
         */
        channelIndex: ChannelIndex = ChannelIndex.of(channels),
    ): List<IptvChannel> {
        if (channels.isEmpty()) return emptyList()
        // The viewer's own past pick beats every heuristic: if they once chose a
        // channel for a game involving either team, that channel LEADS the list.
        //
        // It leads the list rather than BEING it, and that distinction is the
        // fix for a dead end: a correction reorders the feeds, it does not
        // delete them. Returning the pick alone meant the pass after a
        // correction dropped every other channel for the game, so the sheet's
        // backup rows disappeared and the feed the viewer had just rejected was
        // the only one left to play - "i clicked one of the backup links it was
        // wrong so i tried to go back and click the other backup link and it
        // wont let me see them now". A pick that is gone from the playlist is
        // ignored and the tiers answer as they always did.
        val present = channelIndex.ids
        // The viewer's own pick, in its two scopes (2026-12-01).
        //
        // The MATCHUP pick is what a correction is: "this game was on that feed".
        // It leads outright, exactly as every remembered pick used to - the same
        // two teams meeting again is the case it was made for.
        val recalledMatchup = listOfNotNull(rememberedMatchup(game)).filter { it.id in present }
        // The TEAM pick is the demoted one. Filed under both sides, it carries a
        // one-game fact into every later game of both teams - the field report:
        // a regional pick made on Lightning-Panthers opened Lightning-Bruins,
        // whose guide row named both teams on the national channel, and
        // Panthers-Bruins with it. See [compose] for where it may lead.
        val recalled = listOfNotNull(
            remembered(game.home.favoriteKey),
            remembered(game.away.favoriteKey),
        ).filter { it.id in present }
        val guide = guideFeeds(game, programs, channelById, variants, channelIndex)
        // The channel-name tier ALWAYS runs, and it is not a fallback for an
        // empty guide. The field case (2026-10-23) is exactly why: a
        // Timberwolves @ Magic game listed two team channels whose guide rows
        // named the matchup, so the guide answered and the list closed on two
        // feeds that were not carrying it - while the matchup-named League Pass
        // channel for the game, with no guide data at all, was never even looked
        // at. The guide cannot know a feed is dark; the channel's own name can
        // say it is carrying the game tonight.
        val named = nameHits(game, variants, channelIndex)
        if (
            guide.primary.isNotEmpty() ||
            guide.primaryFill.isNotEmpty() ||
            guide.strangers.isNotEmpty() ||
            guide.fill.isNotEmpty()
        ) {
            // Where the names sit depends on what the guide found. Beside strong
            // guide hits they are the same evidence class, and they outrank a
            // STRANGER's guide row deliberately: a per-game generated channel
            // name is the provider asserting carriage of this game tonight, while
            // a stranger's guide row is a schedule claim that survives schedule
            // changes. When the guide only has WEAK rows (a city alone), a
            // both-teams name leads them, for the same reason.
            //
            // The broadcast FILL-IN goes LAST, behind every class of real
            // evidence (Kenny, 2026-11-03). It used to be folded into the guide's
            // head: whenever the guide found hits and none of them agreed with
            // the game's broadcast names, the fill took the whole head, and with
            // it every slot a strong hit needed. A Red Wings @ Lightning game
            // listed four kids channels that way - all of them fill - while two
            // STRONG guide rows and the matchup-named ESPN+ feeds the playlist
            // carried were capped out of the sheet entirely, so the only thing
            // Watch could play was a channel with no program evidence behind it.
            // A fill channel matches on a NAME alone, so it is a backup, never a
            // displacement:
            //
            //  - strong evidence exists: fill falls in behind the strangers, and
            //    disappears once four stronger feeds are listed;
            //  - nothing strong exists at all (no agreeing hit, no both-teams
            //    name, no strong stranger): fill still leads exactly as it did, so
            //    a game whose only signal is its broadcast name keeps listing its
            //    broadcast channels.
            //
            // The one exception is Case B, guide.primaryFill: the guide agreed
            // with the game only on a VARIANT of its network (ESPN AU or ESPN+3
            // for a broadcast of "ESPN"). That variant is a corroborated backup,
            // so the plain channel the game names LEADS it rather than sitting
            // out the sheet - the 2026-12-01 field report, and the reason the
            // fill's gate is "no primary agreeing hit" rather than "no agreeing
            // hit" (see [fillFor]).
            val ordered = if (guide.strong) {
                guide.primaryFill + guide.primary + named.strong + guide.strangers + guide.fill
            } else {
                // Rule B's own order for a weak-only guide answer, with the same
                // Case-B prepend inside the agreeing head; fill is otherwise only
                // computed when that head is empty.
                named.strong + guide.primaryFill + guide.primary + guide.fill +
                    guide.strangers
            }
            return composeForGame(game, recalledMatchup, recalled, ordered, guide.strong, channelIndex)
        }
        // Home before away: a regional playlist is likelier to carry the home
        // broadcast. Within a family, the best-named channel comes first.
        //
        // The families and the RSN feeds are kept apart and INTERLEAVED rather
        // than concatenated, because concatenation let a big family eat the
        // whole cap: ESPN + its variants could fill all four slots ahead of the
        // one RSN feed actually carrying the game (audit C13, 2026-10-23). The
        // head is unchanged - the first broadcast family's best-named channel is
        // still the pick - while the first RSN hit is now guaranteed a slot.
        val families = game.broadcastNames.flatMap { channelIndex.channelsFor(it) }
        val regionals = (rsnNetworks(game.home, game.league) + rsnNetworks(game.away, game.league))
            .flatMap { channelIndex.channelsFor(it) }
        val networks = buildList {
            families.firstOrNull()?.let(::add)
            regionals.firstOrNull()?.let(::add)
            addAll(families.drop(1))
            addAll(regionals.drop(1))
        }
        val networkHits = cap(networks)
        // A matchup name leads the networks (the provider asserted this game),
        // and a lone team channel trails them - a 24/7 channel is a viewer's
        // last resort, never a fabrication.
        //
        // No guide row answered, so there is no strong claim for a team pick to
        // give way to: the viewer's own mapping leads, as it always has, with
        // the matchup pick ahead of it when both exist.
        return composeForGame(
            game,
            recalledMatchup,
            recalled,
            cap(named.strong + networkHits + named.weak),
            strongGuide = false,
            channelIndex = channelIndex,
        )
    }

    /** Batch F4: the remembered pick reaches [compose], unless it is a foreign
     *  region variant and a domestic exact feed is present - then the domestic
     *  feed leads and the variant sits behind the ordered tiers. */
    private fun composeForGame(
        game: SportsGame,
        recalledMatchup: List<IptvChannel>,
        recalledTeam: List<IptvChannel>,
        ordered: List<IptvChannel>,
        strongGuide: Boolean,
        channelIndex: ChannelIndex,
    ): List<IptvChannel> {
        if (!DEMOTE_REGION_VARIANT_PICK ||
            (recalledMatchup.isEmpty() && recalledTeam.isEmpty())
        ) {
            return compose(recalledMatchup, recalledTeam, ordered, strongGuide)
        }
        val variantMatchup = recalledMatchup.filter { channelIsInternationalVariant(it) }
        val variantTeam = recalledTeam.filter { channelIsInternationalVariant(it) }
        if (variantMatchup.isEmpty() && variantTeam.isEmpty()) {
            return compose(recalledMatchup, recalledTeam, ordered, strongGuide)
        }
        val agreement = broadcastAgreement(game, channelIndex)
        val domesticExact = ordered.filter { agreement[it.id]?.primary == true }
        if (domesticExact.isEmpty()) {
            return compose(recalledMatchup, recalledTeam, ordered, strongGuide)
        }
        val leadingMatchup = recalledMatchup.filterNot { channelIsInternationalVariant(it) }
        val leadingTeam = recalledTeam.filterNot { channelIsInternationalVariant(it) }
        return cap(
            leadingMatchup + domesticExact + leadingTeam + ordered + variantMatchup + variantTeam
        )
    }

    /**
     * The recalled picks in front of the guide's ordered tiers (2026-12-01).
     *
     * Three cases, and the difference between the last two is the whole fix:
     *
     *  - **A matchup pick answers.** It is the head, whatever the guide says:
     *    the viewer corrected THIS pairing, and a recurring matchup (a playoff
     *    series on a regional feed) is exactly what that record is for. The
     *    tiers still run behind it, so the sheet keeps its backups.
     *  - **Only a team pick answers, and the guide has no strong row**
     *    (`!strongGuide`): it is the head, exactly as before. This is the
     *    provider-mapping case - "my provider puts the Lightning on 2100" - and
     *    the guide has nothing better to say than a city-only row or nothing at
     *    all.
     *  - **Only a team pick answers, and the guide named both teams** (a STRONG
     *    row): the guide leads. The team pick is appended BEHIND the ordered
     *    tiers - still offered, deduped by id, and dropped only if the cap
     *    fills - so a correction made on one game can never displace a row that
     *    names both teams on the national channel.
     *
     * A per-team pick that differs from the matchup pick is still appended as a
     * backup in the first case, never ahead of a strong guide row.
     */
    private fun compose(
        recalledMatchup: List<IptvChannel>,
        recalledTeam: List<IptvChannel>,
        ordered: List<IptvChannel>,
        strongGuide: Boolean,
    ): List<IptvChannel> = when {
        recalledMatchup.isNotEmpty() -> leadWith(recalledMatchup, cap(ordered + recalledTeam))
        strongGuide -> cap(ordered + recalledTeam)
        else -> leadWith(recalledTeam, cap(ordered))
    }

    /**
     * The feeds a game or event answers with: the viewer's own recalled channel
     * (if there is one) first, then the tiers' hits behind it.
     *
     * The head is what a card plays and what the player's own ladder falls from;
     * the tail is what the sheet's BACKUP CHANNELS rows offer. So a correction
     * moves a feed to the front WITHOUT taking the alternatives away, which is
     * the one thing a viewer who has just picked the wrong feed needs. [cap]
     * de-duplicates, so a recalled channel a tier also found is listed once, at
     * the head.
     *
     * Empty [recalled] is the ordinary case and answers [tierHits] itself, so an
     * uncorrected game is byte-for-byte the list it was before this existed.
     */
    private fun leadWith(
        recalled: List<IptvChannel>,
        tierHits: List<IptvChannel>,
    ): List<IptvChannel> = if (recalled.isEmpty()) tierHits else cap(recalled + tierHits)

    /** The channel carrying a tournament event, or null. */
    fun match(
        event: TournamentEvent,
        channels: List<IptvChannel>,
        programs: List<MatcherProgram>,
        remembered: (String) -> IptvChannel? = { null },
    ): IptvChannel? = matches(event, channels, programs, remembered).firstOrNull()

    /**
     * The channels carrying a tournament event, strongest first. See [matches].
     *
     * [remembered] is the viewer's own correction memory, keyed by the event's
     * own [TournamentEvent.favoriteKey] - a tournament has no teams to key it by,
     * so its stable name is what a past pick hangs off. As on the game path it
     * leads the returned list and the tiers still run behind it, so the event
     * keeps its other feeds; a pick that is gone from the playlist falls through
     * to them unseen.
     */
    fun matches(
        event: TournamentEvent,
        channels: List<IptvChannel>,
        programs: List<MatcherProgram>,
        remembered: (String) -> IptvChannel? = { null },
        channelById: Map<String, IptvChannel> = channels.associateBy { it.id },
        /** The pass's channel index, as on the game path; see there. */
        channelIndex: ChannelIndex = ChannelIndex.of(channels),
        /**
         * The clock the guide rows are ranked against (see [epgNameHits]).
         * Defaulted so a one-off call needs no clock, and read once per call so
         * a pass cannot rank two rows against two different "now"s.
         */
        nowMs: Long = System.currentTimeMillis(),
    ): List<IptvChannel> {
        if (channels.isEmpty()) return emptyList()
        val present = channelIndex.ids
        // The tournament half of the same rule: the viewer's pick leads, the
        // tiers' other feeds stay behind it (see [leadWith]).
        val recalled = listOfNotNull(
            remembered(event.favoriteKey)?.takeIf { it.id in present }
        )
        val epg = epgNameHits(event, programs, channelById, nowMs)
        if (epg.isNotEmpty()) {
            // Batch F3: the tournament path uses the game path's agreement
            // ordering and fill rules (domestic primary leads a variant row).
            val agreement = broadcastAgreement(event.broadcastNames, channelIndex)
            val indexed = epg.filter { it.id in agreement }.sortedWith(
                compareBy<IptvChannel> { agreement[it.id]?.position ?: Int.MAX_VALUE }
            )
            val strangers = epg.filter { it.id !in agreement }
            val headIds = (indexed + strangers).mapTo(HashSet()) { it.id }
            val hasPrimary = (indexed + strangers).any { agreement[it.id]?.primary == true }
            val resolved = event.broadcastNames
                .flatMap { channelIndex.channelsFor(it) }
                .distinctBy { it.id }
            val primaryFill = if (!hasPrimary) {
                resolved.filter { agreement[it.id]?.primary == true && it.id !in headIds }
            } else {
                emptyList()
            }
            val primaryFillIds = primaryFill.mapTo(HashSet()) { it.id }
            val restFill = if (!hasPrimary) {
                resolved.filter { it.id !in headIds && it.id !in primaryFillIds }
            } else {
                emptyList()
            }
            return leadWith(
                recalled,
                cap(primaryFill + indexed + strangers + restFill)
            )
        }
        val networkHits = cap(event.broadcastNames.flatMap { channelIndex.channelsFor(it) })
        return leadWith(recalled, networkHits)
    }

    // ── Search ───────────────────────────────────────────────────────

    /**
     * Whether a search [query] names either side of [game].
     *
     * The hub's search field is a filter over cards the viewer can already see,
     * so it answers a different question from [matches] - "is this the game I
     * meant?" rather than "which channel carries it?" - and it does that with
     * the SAME team names the EPG tier reads: the forms [strongVariants]
     * resolves (full name, abbreviation, nickname, short-form aliases) and the
     * city alone, which [namesBothTeamsStrength] also accepts as a weaker form.
     * Nothing about a name lives here; [searchVariants] is the one place that
     * says what a team answers to.
     *
     * Partial input matches, because typing is incremental on a remote: see
     * [matchesWords] for the two shapes a query can have (half a name, or a
     * whole name inside something longer), and [searchVariants] for what a team
     * answers to.
     *
     * Two additions over [namesBothTeamsStrength], both because this is a
     * viewer typing rather than a program title: the feed's own short name
     * ([SportsTeam.shortName] - "Yankees", where the tier deliberately reads the
     * last word of the display name instead) and the city alone, both of which
     * are what a person actually types. The tiers are untouched by this: it is a
     * separate entry point, not a change to [strongVariants].
     */
    fun matchesQuery(game: SportsGame, query: String): Boolean {
        val typed = words(query)
        if (typed.isEmpty()) return false
        return namesQuery(typed, game.away) || namesQuery(typed, game.home)
    }

    /**
     * Whether a search [query] names [event] - the tournament twin of
     * [matchesQuery].
     *
     * A golf round or a Grand Prix has no two sides to name, so the event's own
     * name is what is matched (and its venue, which is how a viewer refers to a
     * race - "Silverstone").
     */
    fun matchesQuery(event: TournamentEvent, query: String): Boolean {
        val typed = words(query)
        if (typed.isEmpty()) return false
        return matchesWords(typed, words(event.name)) ||
            matchesWords(typed, words(event.venue.orEmpty()))
    }

    private fun namesQuery(typed: List<String>, team: SportsTeam): Boolean =
        searchVariants(team).any { variant -> matchesWords(typed, variant) }

    /**
     * The names a viewer may type to find [team].
     *
     * Everything [strongVariants] reads - which now includes the feed's short
     * name, so a guide and a search box agree on it - plus the city on its own,
     * which [matchesQuery] allows for search but a tier does not (see
     * [namesBothTeamsStrength]).
     */
    private fun searchVariants(team: SportsTeam): List<List<String>> = buildList {
        addAll(strongVariants(team))
        cityOf(team)?.let { add(it) }
    }.filter { it.isNotEmpty() }

    /**
     * True when [typed] names the name [name], in either of the two shapes a
     * half-typed query takes on a TV remote.
     *
     *  - **What was typed sits inside the name**, its last word allowed to be
     *    half-typed: "lak" -> "Los Angeles Lakers" (via its own "Lakers"),
     *    "open champ" -> "The Open Championship". The run may start anywhere in
     *    the name, because a viewer skips the "The".
     *  - **The whole name sits inside what was typed**, matched exactly - a
     *    matchup read off a card and typed back ("Lakers at Celtics" ->
     *    "Lakers").
     *
     * Word runs rather than raw substrings, so "lal" cannot match "Florida" and
     * a one-letter query cannot match every team with that letter anywhere in its
     * name.
     */
    private fun matchesWords(typed: List<String>, name: List<String>): Boolean =
        containsRun(needle = name, haystack = typed, partialLast = false) ||
            containsRun(needle = typed, haystack = name, partialLast = true)

    /**
     * Whether [needle] occurs as a consecutive run of words inside [haystack],
     * with its last word allowed to match only the start of the haystack's own
     * ([partialLast] - the half-typed word at the end of a query).
     */
    private fun containsRun(
        needle: List<String>,
        haystack: List<String>,
        partialLast: Boolean,
    ): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        for (start in 0..(haystack.size - needle.size)) {
            val hit = needle.withIndex().all { (index, word) ->
                val other = haystack[start + index]
                if (partialLast && index == needle.lastIndex) other.startsWith(word)
                else other == word
            }
            if (hit) return true
        }
        return false
    }

    /**
     * The caller's list: de-duplicated by channel and truncated to
     * [MAX_MATCHES], in the order it was handed in.
     *
     * De-duplicated here rather than in each tier because one channel can hit
     * twice - a provider that carries "ESPN" in its name AND airs the game on it
     * per the guide - and the same feed listed twice is not a second feed.
     */
    private fun cap(found: List<IptvChannel>): List<IptvChannel> {
        val seen = HashSet<String>(found.size)
        val out = ArrayList<IptvChannel>(minOf(found.size, MAX_MATCHES))
        found.forEach { channel ->
            if (out.size == MAX_MATCHES) return@forEach
            if (seen.add(channel.id)) out += channel
        }
        return out
    }

    // ── Tier 1 ───────────────────────────────────────────────────────

    /** One guide row that names both sides, and what ranking it needs. */
    private data class GuideHit(
        val channel: IptvChannel,
        /** |row start - game start|, the tiebreak INSIDE a group. */
        val distanceMs: Long,
        /** True when the row named both sides by a real name, not a city. */
        val strong: Boolean,
        /** True when the row's TITLE named them - the stronger text. */
        val title: Boolean,
    )

    /**
     * The guide's feeds for [game], ordered by what the game says about itself.
     *
     * The old rule answered with the title pass whenever it found anything and
     * never looked at descriptions at all, and the hub's tier 2 was skipped
     * outright the moment a guide row hit. Three defects composed into one
     * field report (Kenny, 2026-10-20): a Lightning game whose broadcast was
     * ESPN offered **ESPN+3**, plus **NFL RedZone**, and the plain **ESPN**
     * channel - the one the game named - was not in the list at all.
     *
     *  - ESPN's own guide row is generic ("NHL Hockey") with the teams in the
     *    DESCRIPTION, so the title hit on ESPN+3 suppressed it.
     *  - The network never got in at all: a non-empty guide list returned before
     *    the broadcast names were ever consulted.
     *  - The two rows started at the same minute, so guide order decided the
     *    head between them.
     *
     * So the hits are GROUPED by whether the game's broadcast names resolve to
     * them (the same [ChannelIndex.channelsFor] tier 2 uses, aliases and
     * [STREAMING_EXCLUSIVES] included), and the groups are ordered:
     *
     *  1. Agreeing channels - the network the game names, in the order that name
     *     resolved them, so the plain channel leads the variant that merely
     *     shares its name and both lead a stranger. When ONLY variants agree
     *     (ESPN AU or ESPN+3 for a broadcast of "ESPN"), the plain feed the name
     *     means is placed ahead of them anyway: the variant's row is a backup,
     *     and its being on file must not be why the game's own channel is
     *     missing (field report 2026-12-01 - see [fillFor]).
     *  2. The named network itself, when NO guide hit agrees with it - the
     *     network still gets its vote in the list, ahead of a stranger's claim.
     *  3. Everyone else. A TITLE hit beats a DESCRIPTION hit everywhere it can
     *     be seen (a stranger's rows, and two rows for one feed), and rows that
     *     start closest to kick-off come first when nothing else separates them.
     *     Agreeing feeds are ordered by the name's own resolution first: the
     *     field case is exactly that, where ESPN+3's title hit sat at the same
     *     minute as ESPN's description hit and the plain channel still had to
     *     lead.
     *
     * A WEAK hit - one side named by its city alone, which is how "Tampa Bay"
     * can read as the Buccaneers - is never mixed in with real hits: it is
     * dropped when any strong hit exists, and otherwise ranks below the
     * named network's fill-in. RedZone's weak hit in the field case is exactly
     * that, and it is gone.
     *
     * The grouping itself adds no work to the match loop: it partitions hit
     * lists it was handed and reads the pass's already-built [ChannelIndex].
     * What it does cost is the description half running ALONGSIDE the title half
     * rather than behind it, which is the point of rule A - the old short-circuit
     * is what hid ESPN's row - and it reads only the rows inside
     * [EPG_WINDOW_MS], the same window the description pass always read.
     *
     * The answer is split into the guide's LEADING group and its strangers (see
     * [GuideFeeds]) solely so the channel-name tier can be slotted between them;
     * the groups and their order are exactly the single list this used to return.
     */
    private fun guideFeeds(
        game: SportsGame,
        programs: List<MatcherProgram>,
        channelById: Map<String, IptvChannel>,
        variants: TeamVariants,
        channelIndex: ChannelIndex,
    ): GuideFeeds {
        val awayCity = variants.awayCity ?: cityOf(game.away)
        val homeCity = variants.homeCity ?: cityOf(game.home)
        val index = programIndexFor(programs)
        val titleHits = guideHits(
            game, index, channelById, variants, awayCity, homeCity, title = true
        )
        val titleChannels = titleHits.mapTo(HashSet()) { it.channel.id }
        // Batch D1: the description is read only when the title named nothing
        // for that channel.
        val descriptionHits = guideHits(
            game, index, channelById, variants, awayCity, homeCity,
            title = false, skipChannels = titleChannels
        )
        if (titleHits.isEmpty() && descriptionHits.isEmpty()) return GuideFeeds.EMPTY

        val agreement = broadcastAgreement(game, channelIndex)
        // Titles before descriptions, whatever group a hit lands in: the
        // preview-show doctrine is about the TEXT, not about the network.
        val hits = titleHits + descriptionHits
        val agreeing = hits.filter { it.channel.id in agreement }
        val strangers = hits.filter { it.channel.id !in agreement }

        val strongAgreeing = agreeing.filter { it.strong }
        val strongStrangers = strangers.filter { it.strong }
        // Any strong hit makes every weak one noise (rule C): a city alone is
        // not evidence beside a row that names both teams.
        if (strongAgreeing.isNotEmpty() || strongStrangers.isNotEmpty()) {
            val head = strongAgreeing.ordered(agreement)
            val fill = fillFor(game, channelIndex, agreement, head)
            return GuideFeeds(
                primary = head,
                strangers = strongStrangers.ordered(emptyMap()),
                strong = true,
                fill = fill.rest,
                primaryFill = fill.primary,
            )
        }

        // Weak hits only: still a last resort, and still behind the network the
        // game names when none of them agrees with it.
        val weakAgreeing = agreeing.filterNot { it.strong }
        val weakStrangers = strangers.filterNot { it.strong }
        val head = weakAgreeing.ordered(agreement)
        val fill = fillFor(game, channelIndex, agreement, head)
        return GuideFeeds(
            primary = head,
            strangers = weakStrangers.ordered(emptyMap()),
            strong = false,
            fill = fill.rest,
            primaryFill = fill.primary,
        )
    }

    /** Rule B's fill, split where it ranks. See [fillFor]. */
    private data class Fill(
        /** Case B's plain feeds: prepended to the guide's agreeing head. */
        val primary: List<IptvChannel>,
        /** The feed's other channels: last, behind every real hit (rule B). */
        val rest: List<IptvChannel>,
    ) {
        companion object {
            val EMPTY = Fill(emptyList(), emptyList())
        }
    }

    /**
     * Rule B's fill-in for a guide answer whose agreeing head is [head], split
     * by what that head already proved.
     *
     * **Case A - nothing agrees at all.** The head is empty (the guide's hits are
     * all strangers, or there were none), so the fill is the game's broadcast
     * channels entire, ranked LAST by [matches] behind every real hit. That is
     * the 2026-11-03 rule, unchanged: a fill channel's only evidence is that its
     * name resembles a broadcast name, so it is a backup, never a displacement.
     *
     * **Case B - a hit agrees, but none is PRIMARY** (see
     * [BroadcastAgreement.primary]). The guide named the game on a VARIANT of the
     * network the game says carries it - ESPN AU, ESPN+3, ESPN2 for a broadcast
     * of "ESPN". Those rows are real, corroborated carriage evidence, so they
     * stay; but their agreement must not be read as the named feed having
     * already answered. The fill's primary feeds are handed back separately so
     * [matches] can lead with the plain channel and let the variants sit behind
     * it as backups.
     *
     * That is the field report of 2026-12-01: Florida at Duke, broadcast ESPN,
     * and the sheet offered ESPN AU and ESPN+3 while plain ESPN - the channel the
     * game was actually on - was missing entirely. ESPN itself resolved on the
     * broadcast name the whole time; only its guide row was generic ("College
     * Basketball" with the teams in neither field), so the variant's title hit
     * was the only agreement and the old `head.isEmpty()` gate refused the fill.
     * The same hole served ESPN AU for the Lightning game of 2026-10-20 and for
     * every other game whose plain row sat outside [EPG_WINDOW_MS].
     *
     * Channels already in [head] are dropped from both halves, so a variant the
     * guide found is listed once, by the row it earned. The rest of the family
     * stays last: a broadcast name resolving to a prefix feed is still only a
     * name resemblance.
     */
    private fun fillFor(
        game: SportsGame,
        channelIndex: ChannelIndex,
        agreement: Map<String, BroadcastAgreement>,
        head: List<IptvChannel>,
    ): Fill {
        val resolved = game.broadcastNames.flatMap { channelIndex.channelsFor(it) }
        if (resolved.isEmpty()) return Fill.EMPTY
        val headIds = head.mapTo(HashSet(head.size)) { it.id }
        val fresh = resolved.filterNot { it.id in headIds }.distinctBy { it.id }
        // Case A: no agreement anywhere, so the fill is everything, last.
        if (head.isEmpty()) return Fill(primary = emptyList(), rest = fresh)
        // Already the feed the broadcast names mean: nothing to add, and nothing
        // to promote (F3 - plain ESPN keeps its single row).
        if (head.any { agreement[it.id]?.primary == true }) return Fill.EMPTY
        // Case B: the plain feeds lead the variant rows that exposed the hole.
        val primary = fresh.filter { agreement[it.id]?.primary == true }
        return Fill(
            primary = primary,
            rest = fresh.filterNot { agreement[it.id]?.primary == true },
        )
    }

    /**
     * The guide's answer, SPLIT where the channel-name tier slots in.
     *
     * Same groups, same order inside each, as the single list this used to
     * return: [primary] is the guide's agreeing hits, [strangers] is everyone
     * else it placed, and [fill] is rule B's broadcast fill-in. The split exists
     * so [matches] can put the channel-name hits between the two guide groups -
     * the one place the tiers interleave - and so the fill can be ranked for what
     * it is (see [fill]).
     */
    private data class GuideFeeds(
        val primary: List<IptvChannel>,
        val strangers: List<IptvChannel>,
        /**
         * True when a STRONG hit existed anywhere - both sides by a real name.
         * Rule C applies inside the guide's own groups (weak guide rows are not
         * mixed in with strong ones); this only says which group [primary] holds,
         * so a both-teams channel name can lead a weak-only guide answer.
         */
        val strong: Boolean,
        /**
         * Rule B's fill-in: the game's broadcast names' own channels, kept as a
         * BACKUP behind every real hit (Kenny, 2026-11-03) - a fill channel's
         * only evidence is that its name resembles a broadcast name, so it never
         * takes a slot a strong guide row or a matchup-named feed needed.
         *
         * The whole answer when NOTHING agrees with the guide's hits (Case A, so
         * a game whose only signal is its broadcast name still lists its
         * channels), and the non-primary remainder when only a variant agreed
         * (Case B, see [primaryFill]). Always empty beside an agreeing head that
         * holds the feed the broadcast names mean.
         */
        val fill: List<IptvChannel>,
        /**
         * Case B's fill-in: the feeds the broadcast names MEAN - an exact name or
         * a domestic qualified one (see [BroadcastAgreement.primary]) - when the
         * guide agrees with the game only on a VARIANT of the network (ESPN AU,
         * ESPN+3, ESPN2).
         *
         * [matches] prepends these ahead of [primary], because the variant rows
         * are corroborated backups, never the reason the plain channel the game
         * names is absent (field report 2026-12-01: Florida at Duke on ESPN
         * served as ESPN AU plus ESPN+3, with plain ESPN missing). Empty unless
         * Case B holds, and always disjoint from [primary] - a channel the guide
         * already found is listed once, by the row it earned.
         */
        val primaryFill: List<IptvChannel>,
    ) {
        companion object {
            val EMPTY = GuideFeeds(
                emptyList(),
                emptyList(),
                strong = false,
                fill = emptyList(),
                primaryFill = emptyList(),
            )
        }
    }

    // ── Tier 1 diagnostics ───────────────────────────────────────────

    /** How many near-miss rows one game's trace names (see [traceTier1]). */
    private const val MAX_NEAR_MISS_DROPS = 3

    /**
     * What tier 1 SAW for [game], and where each of [listed] came from.
     *
     * Diagnostics only: nothing here decides a match, and the tiers above do not
     * read it. It exists because every gate between a guide row and a card
     * drops the row silently (see [SportsTier1Ledger]), so a field miss could not
     * be attributed to a gate - search coverage, the guide index, the playlist
     * map, or the grade - from a capture.
     *
     * One pass over the candidate rows, in the game's own window: each row's
     * grade (title first, description only when the title names nothing, exactly
     * as [guideFeeds] reads it), the STRONG/WEAK counts those grades add up to,
     * the rows whose channel is not in [channelById], and the best grade per
     * channel. A row that names ONE side is the near-miss count, and is recorded
     * as a NONE_GRADE drop - that shape ("NHL Hockey" plus a synopsis cut short)
     * is precisely the row a viewer expects to have matched. Rows that name
     * neither side are not counted at all: the pool carries every matchup's
     * rows, so they were never this game's.
     *
     * [listed] is then labelled by what produced it, strongest evidence first:
     * the guide row (title, description, or a weak city-only grade), the
     * channel's own matchup name, the game's own broadcast names, then the team's
     * regional network. Anything else is `other` - a feed the list carries for a
     * reason this trace cannot see (a remembered pick leads the list that way).
     *
     * Two answers are specific to a card that listed WEAKER things than the guide
     * had (Kenny, 2026-11-03): [Tier1GameTrace.broadcasts] is the game's own
     * broadcast names, verbatim, and [Tier1GameTrace.lost] is every channel this
     * game's rows graded that [listed] does NOT carry - the displaced evidence,
     * graded and in guideFeeds' own order. Together they answer "what did the
     * fill displace?" from one capture instead of another round of theories.
     */
    internal fun traceTier1(
        game: SportsGame,
        programs: List<MatcherProgram>,
        channelById: Map<String, IptvChannel>,
        variants: TeamVariants,
        channelIndex: ChannelIndex,
        listed: List<IptvChannel>,
    ): Tier1GameTrace {
        var strong = 0
        var weak = 0
        var near = 0
        val drops = ArrayList<Tier1Drop>()
        // Best guide grade per channel: 3 a STRONG title, 2 a STRONG description,
        // 1 a WEAK row (one side by its city).
        val guideGrade = HashMap<String, Int>()
        // How far the row that earned a channel its best grade started from
        // kick-off: the tiebreak under the grade, the same one guideFeeds ranks a
        // stranger's rows by.
        val guideDistance = HashMap<String, Long>()
        val awayCity = variants.awayCity ?: cityOf(game.away)
        val homeCity = variants.homeCity ?: cityOf(game.home)
        val candidateTokens = gameCandidateTokens(variants, awayCity, homeCity)
        programIndexFor(programs).candidates(game.dateMs, candidateTokens).forEach { program ->
            val titleTokens = program.titleTokens
            val titleStrength = teamNameStrength(
                titleTokens, game.away, game.home, variants, awayCity, homeCity
            )
            val descriptionTokens = if (titleStrength == TeamNameStrength.NONE) {
                program.descriptionTokens
            } else {
                emptyList()
            }
            val strength = if (titleStrength != TeamNameStrength.NONE) {
                titleStrength
            } else {
                teamNameStrength(
                    descriptionTokens, game.away, game.home, variants, awayCity, homeCity
                )
            }
            if (strength == TeamNameStrength.NONE) {
                val namesATeam =
                    namesStrongTeam(titleTokens, variants.away) ||
                        namesStrongTeam(titleTokens, variants.home) ||
                        namesStrongTeam(descriptionTokens, variants.away) ||
                        namesStrongTeam(descriptionTokens, variants.home)
                // Only a NEAR MISS is counted: the pool also holds every other
                // matchup's rows, and a row naming neither side says nothing
                // about this game. A count that included them would read as
                // "forty rows were rejected" when they were never this game's.
                if (namesATeam) {
                    near++
                    if (drops.size < MAX_NEAR_MISS_DROPS) {
                        drops += Tier1Drop(TIER1_GATE_NONE_GRADE, program.channelId, program.title)
                    }
                }
                return@forEach
            }
            if (strength == TeamNameStrength.WEAK) weak++ else strong++
            if (channelById[program.channelId] == null) {
                drops += Tier1Drop(TIER1_GATE_CHANNEL_BY_ID, program.channelId, program.title)
                return@forEach
            }
            val grade = when {
                strength == TeamNameStrength.WEAK -> 1
                titleStrength != TeamNameStrength.NONE -> 3
                else -> 2
            }
            val distance = abs(program.startMs - game.dateMs)
            val best = guideGrade[program.channelId] ?: 0
            val bestDistance = guideDistance[program.channelId] ?: Long.MAX_VALUE
            if (grade > best || (grade == best && distance < bestDistance)) {
                guideGrade[program.channelId] = grade
                guideDistance[program.channelId] = distance
            }
        }
        val agreement = broadcastAgreement(game, channelIndex)
        val rsnIds = (rsnNetworks(game.home, game.league) + rsnNetworks(game.away, game.league))
            .flatMap { channelIndex.channelsFor(it) }
            .mapTo(HashSet()) { it.id }
        val listedIds = HashSet<String>(listed.size)
        val listedTiers = listed.map { channel ->
            val name = channel.displayName.ifBlank { channel.name }
            listedIds += channel.id
            val grade = guideGrade[channel.id]
            val nameTier = when (nameGrade(words(name), game, variants, awayCity, homeCity)) {
                NameGrade.BOTH -> "name-matchup"
                NameGrade.ONE -> "name-team"
                NameGrade.NONE -> null
            }
            val tier = when {
                grade != null -> guideGradeLabel(grade)
                nameTier != null -> nameTier
                channel.id in agreement -> "network"
                channel.id in rsnIds -> "rsn"
                else -> "other"
            }
            name to tier
        }
        // The rows the guide graded for THIS game that the card does not list:
        // the sheets where stronger evidence existed and was capped or ordered
        // out. Ranked the way guideFeeds ranks a stranger's rows - the best grade
        // first, the row nearest kick-off first inside a grade - so the field
        // capture reads as "here is what the guide had and the sheet did not".
        val lost = guideGrade.entries
            .filter { it.key !in listedIds && channelById.containsKey(it.key) }
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { guideDistance[it.key] ?: Long.MAX_VALUE }
            )
            .take(MAX_LOST_CHANNELS)
            .map { (id, grade) ->
                val channel = channelById.getValue(id)
                channel.displayName.ifBlank { channel.name } to guideGradeLabel(grade)
            }
        return Tier1GameTrace(
            strong = strong,
            weak = weak,
            near = near,
            drops = drops,
            listed = listedTiers,
            broadcasts = game.broadcastNames,
            lost = lost,
        )
    }

    /**
     * What tier 1 SAW for a TOURNAMENT card, and where each of [listed] came
     * from - the [traceTier1] twin an event needs (audit finding 18, 2026-12-01).
     *
     * A golf or F1 card used to leave no ledger line at all: the match loop traced
     * games only, so the card shape that most often reads "not in your playlist"
     * was the one the capture could say nothing about. The grades are the rule
     * [epgNameHits] already matches on, read from this side: a row whose TITLE
     * contains the whole event name in sequence is STRONG, a row whose
     * DESCRIPTION does is WEAK, and a title carrying only part of the name is the
     * near miss a viewer expects to have matched. There is no window: a
     * tournament's rows are not one slot (see [epgNameHits]).
     *
     * [drops] names a graded row whose channel the playlist map cannot resolve
     * ([TIER1_GATE_CHANNEL_BY_ID]); [listed] labels each feed by what produced
     * it; [lost] is every graded channel the card did not list, best grade first
     * and nearest the event's own slot first inside a grade.
     */
    internal fun traceTier1(
        event: TournamentEvent,
        programs: List<MatcherProgram>,
        channelById: Map<String, IptvChannel>,
        channelIndex: ChannelIndex,
        listed: List<IptvChannel>,
    ): Tier1GameTrace {
        val eventWords = words(event.name)
        var strong = 0
        var weak = 0
        var near = 0
        val drops = ArrayList<Tier1Drop>()
        // Best grade per channel: 3 a title hit, 2 a description hit.
        val guideGrade = HashMap<String, Int>()
        val guideDistance = HashMap<String, Long>()
        if (eventWords.isNotEmpty()) {
            programs.forEach { program ->
                val titleHit = program.titleTokens.containsSequence(eventWords)
                val descriptionHit = !titleHit &&
                    program.descriptionTokens.containsSequence(eventWords)
                if (!titleHit && !descriptionHit) {
                    // Part of the name, not all of it: the near miss, counted the
                    // way the game path counts one side. Rows naming none of it
                    // are never this event's, so they are not counted.
                    if (eventWords.any { it in program.titleTokens }) near++
                    return@forEach
                }
                if (channelById[program.channelId] == null) {
                    drops += Tier1Drop(TIER1_GATE_CHANNEL_BY_ID, program.channelId, program.title)
                    return@forEach
                }
                val grade = if (titleHit) 3 else 2
                if (titleHit) strong++ else weak++
                val distance = abs(program.startMs - event.dateMs)
                val best = guideGrade[program.channelId] ?: 0
                val bestDistance = guideDistance[program.channelId] ?: Long.MAX_VALUE
                if (grade > best || (grade == best && distance < bestDistance)) {
                    guideGrade[program.channelId] = grade
                    guideDistance[program.channelId] = distance
                }
            }
        }
        val networkIds = event.broadcastNames
            .flatMap { channelIndex.channelsFor(it) }
            .mapTo(HashSet()) { it.id }
        val listedIds = HashSet<String>(listed.size)
        val listedTiers = listed.map { channel ->
            listedIds += channel.id
            val grade = guideGrade[channel.id]
            val tier = when {
                grade != null -> guideGradeLabel(grade)
                channel.id in networkIds -> "network"
                else -> "other"
            }
            (channel.displayName.ifBlank { channel.name }) to tier
        }
        val lost = guideGrade.entries
            .filter { it.key !in listedIds && channelById.containsKey(it.key) }
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { guideDistance[it.key] ?: Long.MAX_VALUE }
            )
            .take(MAX_LOST_CHANNELS)
            .map { (id, grade) ->
                val channel = channelById.getValue(id)
                channel.displayName.ifBlank { channel.name } to guideGradeLabel(grade)
            }
        return Tier1GameTrace(
            strong = strong,
            weak = weak,
            near = near,
            drops = drops,
            listed = listedTiers,
            broadcasts = event.broadcastNames,
            lost = lost,
        )
    }

    /**
     * What a guide grade is called on a ledger line - the label a listed feed and
     * a displaced one are both printed with, so the two read alike.
     */
    private fun guideGradeLabel(grade: Int): String = when (grade) {
        3 -> "guide-title"
        2 -> "guide-description"
        1 -> "guide-weak"
        else -> "guide-unknown"
    }

    // ── Tier 1c: the channel's own name ─────────────────────────────

    /**
     * The playlist's channels whose own NAME names this game.
     *
     * The field case (Kenny, 2026-10-23): Timberwolves @ Magic, and the hub
     * listed an "Orlando Magic" channel and a "Timberwolves" channel - neither
     * showing the game - while the League Pass feed that WAS showing it, named
     * "Timberwolves @ Magic", carried no guide data at all and so was invisible
     * to every tier. That is not an unlucky playlist: providers name their
     * per-game feeds for the matchup and routinely ship them without EPG. The
     * name IS the carriage evidence, generated for this game tonight, and until
     * this tier nothing anywhere tested a channel's own name against the teams.
     *
     * Strength uses the guide's own machinery and its own two tests, so the two
     * tiers cannot disagree about what naming a team means:
     *
     *  - **Strong**: the name names BOTH sides ([namesBothTeamsStrength]'s
     *    both-teams test, cities allowed - "Timberwolves @ Magic", "MIN vs
     *    ORL"). Separators like `@`, `vs` and `at` are just words between the
     *    names, never team tokens.
     *  - **Weak**: the name names ONE side by a real name ([namesStrongTeam]) -
     *    a 24/7 team channel. A city alone is not enough: "Orlando" on its own
     *    is the Magic in one league and a tourism channel in another, the same
     *    reason the guide tier refuses a lone city.
     *  - Neither: nothing.
     *
     * Order inside each bucket is playlist order. Two strong names for one game
     * are both generated feeds for it (a provider's HD and SD spellings);
     * nothing here knows which is better, and the cap keeps the list honest.
     *
     * The names come from the pass's own [ChannelIndex], which normalized every
     * channel once already (see [ChannelIndex.forEachNamed]); this reads those
     * tokens and does no normalization of its own, so a full slate pays nothing
     * per game beyond the scan the network tier already does.
     */
    private fun nameHits(
        game: SportsGame,
        variants: TeamVariants,
        channelIndex: ChannelIndex,
    ): NameHits {
        val strong = ArrayList<IptvChannel>()
        val weak = ArrayList<IptvChannel>()
        val awayCity = variants.awayCity ?: cityOf(game.away)
        val homeCity = variants.homeCity ?: cityOf(game.home)
        // Only the channels that COULD name this game are graded. [nameGrade]
        // needs a whole name form (or a city) of one of the two teams inside the
        // channel's own name, so a channel that contains none of those words can
        // only ever answer NONE - and on a 40k-channel playlist that was every
        // card grading all 40k names to reject almost all of them, which is what
        // turned a sixteen-league slate into minutes of "Finding channel…".
        //
        // The candidate set is COMPLETE, not a heuristic: every grade but NONE
        // requires a run of tokens from one of those forms, so the union of their
        // words is exactly the set of names that could grade. The visit order is
        // still playlist order (the index walks its facts and filters), so the
        // feeds a card lists keep the precedence they had.
        channelIndex.forEachNamedMatching(gameCandidateTokens(variants, awayCity, homeCity)) { nameWords, channel ->
            when (nameGrade(nameWords, game, variants, awayCity, homeCity)) {
                NameGrade.BOTH -> strong += channel
                NameGrade.ONE -> weak += channel
                NameGrade.NONE -> Unit
            }
        }
        return NameHits(strong = strong, weak = weak)
    }

    /**
     * Every word [nameGrade] could match a channel's name on, for one game.
     *
     * The three things that make a grade anything but NONE: a real name form of
     * either side (the full name, the feed's short name, the abbreviation, the
     * last word, a short-form alias - all of them already resolved into
     * [TeamVariants]) and a team's city. Their union is what the channel-name
     * index is asked for; see [nameHits].
     */
    private fun gameCandidateTokens(
        variants: TeamVariants,
        awayCity: List<String>?,
        homeCity: List<String>?,
    ): Set<String> = buildSet {
        (variants.away + variants.home).forEach { addAll(it) }
        awayCity?.let(::addAll)
        homeCity?.let(::addAll)
    }

    /** What the channel-name tier found, in the two strengths [matches] orders by. */
    private data class NameHits(
        val strong: List<IptvChannel>,
        val weak: List<IptvChannel>,
    )

    /** How well a channel's own name names a game's two sides, per [nameHits]. */
    private enum class NameGrade {
        /** Both sides named: the provider generated this feed for tonight's game. */
        BOTH,

        /** One side named by a real name - a 24/7 team channel. */
        ONE,

        /** Neither: the name says nothing about this game. */
        NONE,
    }

    /**
     * [nameHits]' own rule, on a name the index already tokenized - and, for
     * [traceTier1], on a name read on the spot.
     *
     * One function so the tier and its trace cannot disagree about what naming
     * the game means: both sides, cities allowed ("Timberwolves @ Magic"), is
     * BOTH; one side by a real name is ONE; a city alone is not enough, and
     * neither is nothing.
     */
    private fun nameGrade(
        tokens: List<String>,
        game: SportsGame,
        variants: TeamVariants,
        awayCity: List<String>?,
        homeCity: List<String>?,
    ): NameGrade {
        val awayStrong = namesStrongTeam(tokens, variants.away)
        val homeStrong = namesStrongTeam(tokens, variants.home)
        val namesBoth =
            (awayStrong || cityNamesTeam(tokens, awayCity)) &&
                (homeStrong || cityNamesTeam(tokens, homeCity))
        return when {
            namesBoth -> NameGrade.BOTH
            awayStrong || homeStrong -> NameGrade.ONE
            else -> NameGrade.NONE
        }
    }

    /**
     * The rows whose [textOf] names both sides, with the facts the grouping
     * needs. [title] marks which pass this is, so a title hit outranks a
     * description hit for the same channel.
     */
    private fun guideHits(
        game: SportsGame,
        index: ProgramIndex,
        channelById: Map<String, IptvChannel>,
        variants: TeamVariants,
        awayCity: List<String>?,
        homeCity: List<String>?,
        title: Boolean,
        skipChannels: Set<String> = emptySet(),
    ): List<GuideHit> = index
        .candidates(game.dateMs, gameCandidateTokens(variants, awayCity, homeCity))
        .asSequence()
        .filter { it.channelId !in skipChannels }
        .mapNotNull { program ->
            // Read the row's cached tokens rather than re-tokenizing its title
            // and synopsis for every card on the slate. The cache is NONE: a
            // pass grades on its one match thread (EPG *lookups* may run in
            // parallel, grading does not).
            val titleStrength = teamNameStrength(
                program.titleTokens, game.away, game.home, variants, awayCity, homeCity
            )
            // Batch D1: a non-empty title answer stops the description read for
            // this row.
            if (!title && titleStrength != TeamNameStrength.NONE) return@mapNotNull null
            val tokens = if (title) program.titleTokens else program.descriptionTokens
            val strength = if (title) {
                titleStrength
            } else {
                teamNameStrength(tokens, game.away, game.home, variants, awayCity, homeCity)
            }
            if (strength == TeamNameStrength.NONE) return@mapNotNull null
            val channel = channelById[program.channelId] ?: return@mapNotNull null
            GuideHit(
                channel = channel,
                distanceMs = abs(program.startMs - game.dateMs),
                strong = strength == TeamNameStrength.STRONG,
                title = title,
            )
        }
        .toList()

    /**
     * [hits] in the order their group reads: by the position the broadcast name
     * resolved them to, then title before description, then closest to
     * kick-off.
     *
     * The resolution position is what puts the NAMED feed ahead of its own
     * family - broadcast "ESPN" resolves to ESPN first and ESPN+3 second - which
     * is what the field report asked for: the plain channel leads, the variant
     * sits behind it as a corroborated backup. A stranger's hit has no position
     * (empty [agreement]), so the same ordering reads as "title first, then
     * closest", exactly as the old single-tier list did.
     */
    private fun List<GuideHit>.ordered(
        agreement: Map<String, BroadcastAgreement>,
    ): List<IptvChannel> =
        sortedWith(
            compareBy<GuideHit>(
                { agreement[it.channel.id]?.position ?: Int.MAX_VALUE },
                { if (it.title) 0 else 1 },
                { it.distanceMs }
            )
        ).map { it.channel }

    /**
     * One channel a game's broadcast name resolved to, and how it ranked there.
     *
     * [position] is the ordering key [ordered] has always read. [strength] is the
     * same resolution's own grade ([ChannelIndex] band 5-1), and it is what tells
     * the plain feed apart from its variants: a position is not a strength, since
     * index 1 means "ESPN AU" for a broadcast of "ESPN" and "ESPN2" for one of
     * "ESPN2" alike.
     */
    private data class BroadcastAgreement(
        val position: Int,
        val strength: Int,
    ) {
        /**
         * True when this IS the feed the broadcast name means - an exact name or
         * the same brand under a domestic qualifier. Everything else is the
         * brand's other feed: a foreign-region variant, a prefix sibling, a name
         * that happens to contain it.
         */
        val primary: Boolean get() = strength >= PRIMARY_NETWORK_STRENGTH
    }

    /**
     * The playlist channels the game's own broadcast names resolve to, with the
     * position each was resolved at and the strength it scored (see
     * [ChannelIndex.rankedChannelsFor]).
     *
     * The SAME path tier 2 takes, so an alias resolves here as it does there and
     * a streaming-exclusive name resolves to nothing here as it does there.
     *
     * Ordering keeps the FIRST broadcast name's position, exactly as the map this
     * replaces did. Primary-ness is the channel's BEST strength across every
     * name, because which name resolved it first says nothing about whether it is
     * the feed that name means - a channel that is exact for the game's second
     * broadcast name is still primary evidence for the game.
     */
    private fun broadcastAgreement(
        game: SportsGame,
        channelIndex: ChannelIndex,
    ): Map<String, BroadcastAgreement> = broadcastAgreement(game.broadcastNames, channelIndex)

    private fun broadcastAgreement(
        broadcastNames: List<String>,
        channelIndex: ChannelIndex,
    ): Map<String, BroadcastAgreement> {
        if (broadcastNames.isEmpty()) return emptyMap()
        val rank = HashMap<String, BroadcastAgreement>()
        broadcastNames.forEach { name ->
            channelIndex.rankedChannelsFor(name).forEachIndexed { index, ranked ->
                val known = rank[ranked.channel.id]
                rank[ranked.channel.id] = BroadcastAgreement(
                    position = known?.position ?: index,
                    strength = maxOf(known?.strength ?: 0, ranked.strength),
                )
            }
        }
        return rank
    }

    /**
     * The channels whose guide row titles a tournament by name.
     *
     * NO TIME FILTER, deliberately - unlike a game, whose EPG tier only reads
     * rows inside [EPG_WINDOW_MS] of its kick-off. ESPN's own date for a golf,
     * tennis or racing event is ONE broadcast slot (the Baycurrent Classic is
     * dated 2026-10-08T04:00Z, a 1.5-hour window two days before its card was
     * read), while the tournament itself spans four days across several channels
     * and a tail of replays and highlights. Filtering by that slot therefore
     * killed every row the guide had for the event - 29 hits, all replays, all
     * outside the single-slot window - and the card read "not in your playlist"
     * over a playlist that was carrying it.
     *
     * So a tournament matches on its NAME alone, and the whole name at that (see
     * [words] and the sequence rule below): a replay or a highlight airing now
     * is a valid place to watch the tournament, and [TournamentEvent.dateMs]
     * stays only as the ordering key - the row whose start sits closest to
     * ESPN's slot comes first, exactly as before.
     */
    private fun epgNameHits(
        event: TournamentEvent,
        programs: List<MatcherProgram>,
        channelById: Map<String, IptvChannel>,
        nowMs: Long,
    ): List<IptvChannel> {
        val eventWords = words(event.name)
        if (eventWords.isEmpty()) return emptyList()
        val index = programIndexFor(programs)
        val hits = index.anyTimeCandidates(eventWords).filter { program ->
            program.titleTokens.containsSequence(eventWords)
        }
        if (hits.isEmpty()) return emptyList()
        // Which of a multi-day event's guide rows is the one on now, not which
        // one ESPN dated nearest the event's slot.
        //
        // Distance alone (audit C9, 2026-10-23) let an ENDED day-1 row that
        // happened to start closer to the slot outrank the live day-3 row on the
        // event's own card - the card then offered a finished day's feed as its
        // primary. The three buckets are the viewer's own question: airing now,
        // still to come, already over; within the second the soonest start wins,
        // within the third the most recent end.
        val live = hits.filter { it.startMs <= nowMs && it.endMs >= nowMs }
        val upcoming = hits.filter { it.startMs > nowMs }.sortedBy { it.startMs }
        val finished = hits.filter { it.endMs < nowMs }.sortedByDescending { it.endMs }
        return (live + upcoming + finished)
            .mapNotNull { channelById[it.channelId] }
            .distinctBy { it.id }
    }

    private fun overlapsWindow(program: MatcherProgram, startMs: Long): Boolean =
        program.startMs <= startMs + EPG_WINDOW_MS && program.endMs >= startMs - EPG_WINDOW_MS

    /** How well a guide text names the game's two sides. */
    private enum class TeamNameStrength {
        /** At least one side is not named at all - or only by its city. */
        NONE,

        /** Both named, but at least one by its city alone. */
        WEAK,

        /** Both named by a real name ([strongVariants]). */
        STRONG,
    }

    /**
     * How well already-tokenized text names BOTH sides of the game.
     *
     * A side is named STRONGLY by its full name, abbreviation, nickname or a
     * short-form alias, or WEAKLY by its city alone. Both sides must be named,
     * and a city-alone hit only counts when the other side carries a real name
     * ("Tampa Bay vs Florida", "Tampa Bay vs Panthers") - a lone "Tampa Bay" is
     * a travel show, not a game, so it must never match on its own.
     *
     * One definition, shared by [guideHits] and [traceTier1], reading the
     * program's cached tokens so a card never re-tokenizes a row it already saw.
     */
    private fun teamNameStrength(
        tokens: List<String>,
        away: SportsTeam,
        home: SportsTeam,
        variants: TeamVariants,
        awayCity: List<String>?,
        homeCity: List<String>?,
    ): TeamNameStrength {
        if (tokens.isEmpty()) return TeamNameStrength.NONE
        val awayStrong = namesStrongTeam(tokens, variants.away)
        val homeStrong = namesStrongTeam(tokens, variants.home)
        if (awayStrong && homeStrong) return TeamNameStrength.STRONG
        val awayNamed = awayStrong || cityNamesTeam(tokens, awayCity)
        val homeNamed = homeStrong || cityNamesTeam(tokens, homeCity)
        // Both sides named, and at least one of them only by its city.
        return if (awayNamed && homeNamed) TeamNameStrength.WEAK else TeamNameStrength.NONE
    }

    /**
     * Whether [tokens] carry one of the team's real names, whole-word matched:
     * the full display name, the abbreviation, the nickname on its own, then any
     * [TEAM_SHORT_FORMS] alias (in this order, so an earlier form's hit is
     * preferred by callers that care). The forms are the caller's, resolved once
     * per pass - see [TeamVariants].
     */
    private fun namesStrongTeam(tokens: List<String>, variants: List<List<String>>): Boolean =
        variants.any { tokens.containsSequence(it) }

    /**
     * The name forms [team] answers to, in the order the tiers prefer them.
     *
     * INTERNAL because the hub precomputes these once per matching pass (see
     * [TeamVariants]) rather than letting the tiers rebuild them for every
     * program; this stays the single definition of what a team is called.
     */
    internal fun strongVariants(team: SportsTeam): List<List<String>> = buildList {
        team.displayName.takeIf { it.isNotBlank() }?.let { add(words(it)) }
        // The feed's OWN short name, which is the name a guide titles a game
        // with far more often than any word of the full one: "Washington" for
        // the Washington Huskies (the full name's last word is "Huskies", which
        // a guide almost never writes), "Leeds" for Leeds United ("United"),
        // "White Sox" for the Chicago White Sox. Without it, tier 1 could not
        // see the row for whole sports - college football and basketball, and
        // every soccer league - no matter how many channels the guide carried
        // the game on. It is ADDITIVE: the full name, the abbreviation and the
        // last word are all still read, so a guide that spells any of them out
        // keeps matching exactly as before.
        team.shortName?.takeIf { it.isNotBlank() }?.let { add(words(it)) }
        team.abbreviation.takeIf { it.length >= 2 }?.let { add(words(it)) }
        team.displayName.trim().split(' ').lastOrNull()?.takeIf { it.length >= 3 }?.let { add(words(it)) }
        shortFormNames(team).forEach { add(words(it)) }
    }.filter { it.isNotEmpty() }

    /**
     * The aliases in [TEAM_SHORT_FORMS] that stand for [team]: the short forms
     * whose value is this team's full name, so a title carrying one names the
     * team. Empty while the map is empty, which is the shipped state.
     */
    private fun shortFormNames(team: SportsTeam): List<String> {
        val full = words(team.displayName)
        if (full.isEmpty()) return emptyList()
        return TEAM_SHORT_FORMS.filterValues { words(it) == full }.keys.toList()
    }

    /**
     * Whether [tokens] name the team by its CITY alone ("Tampa Bay" for the Tampa
     * Bay Lightning). A one-word display name has no city and never matches here.
     */
    private fun cityNamesTeam(tokens: List<String>, city: List<String>?): Boolean {
        if (city.isNullOrEmpty()) return false
        return tokens.containsSequence(city)
    }

    /** Batch D2: city tokens hoisted beside a team's variants. */
    internal fun cityTokens(team: SportsTeam): List<String>? = cityOf(team)

    private fun cityOf(team: SportsTeam): List<String>? {
        val parts = team.displayName.trim().split(' ').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        return words(parts.dropLast(1).joinToString(" ")).takeIf { it.isNotEmpty() }
    }

    // ── Tiers 2 and 3 ────────────────────────────────────────────────

    /**
     * The regional networks [team] plays on in [leaguePath], the team's own
     * listing order.
     *
     * Looked up BY LEAGUE as well as by abbreviation, because an abbreviation is
     * not unique across leagues (audit C12, 2026-10-23): a bare lookup resolved
     * whichever league's entry happened to exist, and tier 2 only runs where the
     * guide and the network names both missed - so the error landed on exactly
     * the hardest games. [TEAM_RSN]'s keys carry the league for that reason.
     */
    private fun rsnNetworks(team: SportsTeam, leaguePath: String): List<String> {
        val league = leaguePath.substringAfterLast('/').uppercase()
        val abbreviation = team.abbreviation.trim().uppercase()
        if (league.isEmpty() || abbreviation.isEmpty()) return emptyList()
        return TEAM_RSN["$league:$abbreviation"].orEmpty()
    }

    /**
     * The pass's playlist, indexed ONCE so no card has to walk it again.
     *
     * This is the fix for the slow match loop, and what it removes is worth
     * stating exactly. The broadcast tier below is NOT I/O: it reads the
     * in-memory channel list and compares names. What made it cost 1-3 SECONDS
     * PER CARD on a real provider playlist, and the whole of the 70-second pass,
     * is that each card re-normalized every channel's name from scratch, twice,
     * before comparing anything: five figures of channels through
     * [canonicalNetwork] and [words] for a name that had not changed since the
     * previous card, allocating a lowercased string and a fresh word list each
     * time and throwing both away. Sixty cards over forty thousand channels is
     * millions of rebuilds of the same strings.
     *
     * So the playlist is normalized HERE, once per pass, into [Fact]s - the same
     * `displayName.ifBlank { name }`, the same [canonicalNetwork], the same first
     * word and the same compact length the tier used to compute per call - and
     * the tier becomes a comparison against precomputed strings. The answers are
     * unchanged; the tier's own tests pin them, and they run through this class
     * now, because every path to a match comes through it.
     *
     * One of these belongs to a matching PASS, not to the app: it is built from
     * the pass's channel list, handed to every card that pass matches (see
     * [matches]) and dropped with it. [byNetwork] is why a pass then pays for a
     * network at most once however many cards name it - "ESPN" is on a dozen
     * games and its family is scanned for once - and that is safe because
     * [channelsFor] is a pure function of the network name and the list this was
     * built from, and a pass matches one card at a time.
     */
    internal class ChannelIndex private constructor(private val facts: List<Fact>) {

        /**
         * The ids in the pass's playlist.
         *
         * The same set the tier used to rebuild per card, which is what makes a
         * recalled pick that is gone from the playlist fail through instead of
         * being played. Hoisted for the same reason as the names: the playlist
         * does not change under a pass, and a card should not hash it again.
         */
        val ids: Set<String> = facts.mapTo(HashSet(facts.size)) { it.channel.id }

        /**
         * One channel's name, in the forms the tier compares against.
         *
         * Computed from the name the tier reads ([IptvChannel.displayName], or
         * the name when that is blank) exactly as it used to be per comparison.
         */
        private class Fact(
            /** Position in the playlist; the name tier visits candidates in this order. */
            val index: Int,
            /** The channel's name through the alias table and the RSN fold. */
            val canonical: String,
            /**
             * The raw name's normalized tokens, which is what the channel-name
             * tier reads (see [forEachNamed]). Computed here because the first
             * word below already needed them.
             */
            val nameWords: List<String>,
            /**
             * The raw name's first word, which is where a broadcast name lands
             * - "ESPN HD" is the same feed under a qualified name, while "ESPN2"
             * is a different channel sharing the prefix.
             */
            val firstWord: String,
            /**
             * Whether the name carries a foreign-region signal anywhere: a
             * region code ("ESPN AU", "ESPN AU HD"), a full country name
             * ("ESPN Australia"), or a tvg-id/group country marker (Batch F1/F2).
             */
            val international: Boolean,
            /** Brand text after stripping domestic qualifiers and region tokens. */
            val brand: String,
            /** [compact] length of the raw name: the tie-break between equals. */
            val length: Int,
            val channel: IptvChannel,
        ) {
            /**
             * 5 for the same normalized domestic name, 4 for the same brand under a
             * domestic qualified name ("ESPN HD", "US: ESPN HD"), 3 for the brand's
             * foreign-region variant ("ESPN AU", "ESPN AU HD", "ESPN Australia"),
             * 2 for a different channel sharing the prefix ("ESPN2"), 1 for
             * appearing anywhere inside, 0 for no match. Read off the precomputed
             * strings, so a comparison across the whole playlist allocates nothing.
             */
            fun strength(target: String): Int {
                if (canonical.isEmpty()) return 0
                if (!international && canonical == target) return 5
                if (brand == target) return if (international) 3 else 4
                if (international) {
                    if (brand.startsWith(target)) return 2
                    if (brand.contains(target)) return 1
                    return 0
                }
                if (canonical.startsWith(target)) {
                    return if (nameWords.size > 1 && nameWords.firstOrNull() == target) 4 else 2
                }
                if (canonical.contains(target)) return 1
                return 0
            }
        }

        /**
         * Name token -> the facts carrying it, built once when the index is.
         *
         * What makes [forEachNamedMatching] possible: a card names its game with
         * a handful of words, and only channels carrying one of them can be the
         * game. One bucket per distinct word per channel, built from the tokens
         * the index already normalized.
         */
        private val byToken: Map<String, List<Fact>> = buildMap {
            val buckets = HashMap<String, MutableList<Fact>>(facts.size * 2)
            facts.forEach { fact ->
                fact.nameWords.toHashSet().forEach { token ->
                    buckets.getOrPut(token) { ArrayList(2) } += fact
                }
            }
            putAll(buckets)
        }

        /**
         * One channel a broadcast name resolved to, with the grade it scored.
         *
         * The grade is what [SportsChannelMatcher.BroadcastAgreement.primary]
         * reads: a list position cannot say whether index 1 is the same brand
         * under a domestic qualifier (strength 4) or a foreign-region variant
         * (strength 3).
         */
        class RankedChannel(
            val strength: Int,
            /** [compact] length of the name: the tie-break between equals. */
            val length: Int,
            val channel: IptvChannel,
        )

        /**
         * One name's answer, computed once: the graded channels in rank order,
         * and the plain channel list most callers want.
         *
         * [channels] is built once here rather than mapped per call, so the
         * network tier keeps its old cost - one list per name per pass, not one
         * per game that asks.
         */
        private class Resolution(val ranked: List<RankedChannel>) {
            val channels: List<IptvChannel> = ranked.map { it.channel }
        }

        /** Network families resolved so far, by the RAW name they were asked for. */
        private val byNetwork = HashMap<String, Resolution>()

        /**
         * Every channel naming [network], best first: by descending strength
         * (exact equals, then the same brand under a domestic qualified name,
         * then the brand's foreign-region variant, then a different channel
         * sharing the prefix, then anywhere inside) and, among equals, the
         * shortest name - "ESPN" over "ESPN International".
         *
         * The head is the single channel this used to pick, so a backup can never
         * displace the primary; the rest are the same family (ESPN2 and ESPNews
         * for "ESPN", a provider's own "- Alt" feed for a regional network),
         * which is exactly where a game turns up when its main feed goes dark.
         * The same name is answered from [byNetwork] after the first time.
         */
        fun channelsFor(network: String): List<IptvChannel> = resolution(network).channels

        /**
         * [channelsFor] with each channel's strength carried alongside, in the
         * same order.
         *
         * The guide tier reads this instead of [channelsFor] when it has to tell
         * the feed a broadcast name MEANS from the rest of its family (see
         * [fillFor]): the ordering already puts the primary first, but only the
         * grade says where the primary stops.
         */
        fun rankedChannelsFor(network: String): List<RankedChannel> = resolution(network).ranked

        private fun resolution(network: String): Resolution =
            byNetwork.getOrPut(network) { networkResolution(network) }

        /**
         * Visits every channel in the pass with the name tokens this index has
         * already normalized, in playlist order.
         *
         * Kept for a caller that genuinely wants the whole playlist; the
         * channel-name tier does NOT use it any more - see
         * [forEachNamedMatching], which is the same visit narrowed to the only
         * channels that could answer.
         */
        fun forEachNamed(visit: (nameWords: List<String>, channel: IptvChannel) -> Unit) {
            facts.forEach { visit(it.nameWords, it.channel) }
        }

        /**
         * Visits only the channels whose name contains at least one of [tokens],
         * in playlist order.
         *
         * The channel-name tier's read (see [SportsChannelMatcher.nameHits]).
         * The token -> channels map is built once with the facts, so a card's
         * visit costs one hash lookup per token it asks about plus one per
         * candidate, instead of grading every name in the playlist. Playlist
         * order is preserved (the facts are walked and filtered rather than the
         * token buckets being concatenated), so a card's feed precedence cannot
         * change with the index.
         */
        fun forEachNamedMatching(
            tokens: Collection<String>,
            visit: (nameWords: List<String>, channel: IptvChannel) -> Unit,
        ) {
            if (tokens.isEmpty() || facts.isEmpty()) return
            val candidates = HashSet<Fact>()
            tokens.forEach { token -> byToken[token]?.let(candidates::addAll) }
            if (candidates.isEmpty()) return
            candidates.sortedBy { it.index }.forEach { visit(it.nameWords, it.channel) }
        }

        private fun networkResolution(network: String): Resolution {
            val target = canonicalNetwork(network)
            if (target.isEmpty()) return Resolution(emptyList())
            val ranked = facts
                .mapNotNull { fact ->
                    val strength = fact.strength(target)
                    if (strength == 0) {
                        null
                    } else {
                        RankedChannel(strength, fact.length, fact.channel)
                    }
                }
                .sortedWith(
                    compareByDescending<RankedChannel> { it.strength }.thenBy { it.length }
                )
            // A streaming exclusive has no cable equivalent: only a playlist
            // channel with that exact name can answer, never a similarly named
            // cable or prefix channel.
            if (target in STREAMING_EXCLUSIVES) {
                return Resolution(ranked.filter { it.strength >= 5 })
            }
            return Resolution(ranked)
        }

        companion object {
            /** The index of an empty lineup: no network has a channel in it. */
            val EMPTY = ChannelIndex(emptyList())

            /**
             * Normalizes [channels] once for the pass that is about to use it.
             * See [TeamVariants] and the caller's own `channelById` for the same
             * hoist one tier over; an empty list short-circuits, since no tier
             * can answer against it anyway.
             */
            fun of(channels: List<IptvChannel>): ChannelIndex =
                if (channels.isEmpty()) {
                    EMPTY
                } else {
                    ChannelIndex(
                        channels.mapIndexed { index, channel ->
                            val name = channel.displayName.ifBlank { channel.name }
                            val nameWords = words(name)
                            val canonical = canonicalNetwork(name)
                            val international = nameWords.isInternationalVariant() ||
                                containsCountryPhrase(canonical) ||
                                channelRegionSignal(channel)
                            val brand = nameWords.filterNot { token ->
                                token in DOMESTIC_QUALIFIERS ||
                                    token in INTERNATIONAL_REGION_CODES ||
                                    token in INTERNATIONAL_REGION_WORDS
                            }.joinToString("")
                            Fact(
                                index = index,
                                canonical = canonical,
                                nameWords = nameWords,
                                firstWord = nameWords.firstOrNull().orEmpty(),
                                international = international,
                                brand = brand,
                                length = compact(name).length,
                                channel = channel,
                            )
                        }
                    )
                }
        }
    }

    /**
     * Batch F4 fence: demote a remembered foreign-region pick below a domestic
     * exact feed when both are present (Kenny ruling not recorded yet).
     */
    internal const val DEMOTE_REGION_VARIANT_PICK = true

    /**
     * Batch D1: the pass's guide rows indexed by team token and window, built
     * once per programs list and reused by every card in the pass.
     */
    internal class ProgramIndex private constructor(
        private val rows: List<MatcherProgram>,
        private val byToken: Map<String, List<Int>>,
    ) {
        /** Rows overlapping [dateMs] within [EPG_WINDOW_MS] that carry a token. */
        fun candidates(dateMs: Long, tokens: Set<String>): List<MatcherProgram> {
            if (rows.isEmpty()) return emptyList()
            val lower = dateMs - EPG_WINDOW_MS
            val upper = dateMs + EPG_WINDOW_MS
            val matched = HashSet<Int>()
            if (tokens.isEmpty()) {
                rows.forEachIndexed { index, row ->
                    if (row.startMs <= upper && row.endMs >= lower) matched += index
                }
            } else {
                tokens.forEach { token ->
                    byToken[token]?.forEach { index ->
                        val row = rows[index]
                        if (row.startMs <= upper && row.endMs >= lower) matched += index
                    }
                }
            }
            if (matched.isEmpty()) return emptyList()
            return matched.sorted().map { rows[it] }
        }

        /** Rows carrying any token, with no time filter (tournament name match). */
        fun anyTimeCandidates(tokens: Collection<String>): List<MatcherProgram> {
            if (rows.isEmpty() || tokens.isEmpty()) return emptyList()
            val matched = HashSet<Int>()
            tokens.forEach { token -> byToken[token]?.let(matched::addAll) }
            if (matched.isEmpty()) return emptyList()
            return matched.sorted().map { rows[it] }
        }

        companion object {
            val EMPTY = ProgramIndex(emptyList(), emptyMap())

            fun of(programs: List<MatcherProgram>): ProgramIndex {
                if (programs.isEmpty()) return EMPTY
                val buckets = HashMap<String, MutableList<Int>>(programs.size * 4)
                programs.forEachIndexed { index, program ->
                    val tokens = HashSet<String>(
                        program.titleTokens.size + program.descriptionTokens.size
                    )
                    tokens += program.titleTokens
                    tokens += program.descriptionTokens
                    tokens.forEach { token ->
                        buckets.getOrPut(token) { ArrayList(2) } += index
                    }
                }
                return ProgramIndex(programs, buckets)
            }
        }
    }

    @Volatile
    private var cachedIndexSource: List<MatcherProgram>? = null
    @Volatile
    private var cachedIndex: ProgramIndex? = null

    /** Identity-cached index for one pass's programs list; rebuilt when it changes. */
    private fun programIndexFor(programs: List<MatcherProgram>): ProgramIndex {
        if (programs.isEmpty()) return ProgramIndex.EMPTY
        val current = cachedIndex
        if (current != null && cachedIndexSource === programs) return current
        val built = ProgramIndex.of(programs)
        cachedIndexSource = programs
        cachedIndex = built
        return built
    }

    /**
     * Brand prefixes of ONE regional-sports family, newest name first: what a
     * channel was called under FanDuel, before that under Bally, and before
     * that under FOX. See [foldRsnBrand].
     */
    private val RSN_BRANDS = listOf(
        "fanduelsportsnetwork",
        "ballysports",
        "foxsports",
    )

    /** What a folded regional brand becomes; see [foldRsnBrand]. */
    private const val RSN_PREFIX = "rsn:"

    /** Normalized broadcast name resolved through the alias table and the RSN fold. */
    private fun canonicalNetwork(raw: String): String {
        val normalized = compact(raw)
        return foldRsnBrand(NETWORK_ALIASES[normalized] ?: normalized)
    }

    /**
     * Folds a regional network's brand onto its region, so a channel named
     * before the last rebranding still matches the feed's own name for it.
     *
     * FOX Sports North became Bally Sports North, and that became FanDuel
     * Sports Network North: one channel, three names, and an M3U written during
     * any of those years carries the same feed. The BRAND is not what makes a
     * regional network that channel - the region is - so both sides of a
     * comparison fold the family to one prefix and meet on the part that has
     * not changed. Only the family that has actually been renamed folds:
     * "NBC Sports Boston" and "MSG Network" are different channels and stay
     * distinct, and FS1/FS2 stay national.
     *
     * Two shapes are left alone here. A BARE brand ("Bally Sports", with no
     * region) has nothing to fold onto, and a broadcast listed as plain "FOX
     * Sports" should keep matching a channel named exactly that. A brand
     * followed by a DIGIT is the national pair - FS1, FS2 and their HD
     * spellings - which are not regional networks and must never fold onto one.
     */
    private fun foldRsnBrand(normalized: String): String {
        RSN_BRANDS.forEach { brand ->
            if (!normalized.startsWith(brand)) return@forEach
            val region = normalized.removePrefix(brand)
            if (region.isEmpty() || region.first().isDigit()) return@forEach
            return RSN_PREFIX + region
        }
        return normalized
    }

    // ── normalization ────────────────────────────────────────────────

    /**
     * Lowercased, punctuation folded to spaces, trimmed - but KEEPS '+'.
     *
     * The plus is the entire difference between "ESPN" and "ESPN+", and folding
     * it to a space made the two normalize identically, so a game ESPN+ streams
     * matched the ESPN cable channel. Every other punctuation mark still folds:
     * "t.n.t" and "TNT" must stay the same network.
     */
    internal fun words(raw: String): List<String> =
        raw.lowercase()
            .map { if (it.isLetterOrDigit() || it == '+') it else ' ' }
            .joinToString("")
            .split(' ')
            .filter { it.isNotEmpty() }

    /** [words] with the spaces removed, for whole-name comparison. */
    internal fun compact(raw: String): String = words(raw).joinToString("")

    /** True when [target] appears as a contiguous run inside [source]. */
    private fun List<String>.containsSequence(target: List<String>): Boolean {
        if (target.isEmpty() || target.size > size) return false
        for (start in 0..(size - target.size)) {
            if (subList(start, start + target.size) == target) return true
        }
        return false
    }
}
