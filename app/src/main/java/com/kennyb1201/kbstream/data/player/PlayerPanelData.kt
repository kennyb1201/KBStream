package com.kennyb1201.kbstream.data.player

import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.mdblist.MdbListRatings
import com.kennyb1201.kbstream.data.tmdb.EpisodeCrewCredit
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbCollectionDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbCrewMember
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.certification
import com.kennyb1201.kbstream.data.tmdb.keepRecommendedGenre
import com.kennyb1201.kbstream.data.tmdb.list
import com.kennyb1201.kbstream.data.tmdb.seriesYearRange
import java.time.LocalDate
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** One guest-star row for the episode panel and the Up Next strip. */
data class PlayerPanelGuest(
    val id: Int,
    val name: String,
    val character: String? = null,
    val profilePath: String? = null
)

/** One crew tile, jobs merged per person. */
data class PlayerPanelCrew(
    val id: Int,
    val name: String,
    val jobs: List<String> = emptyList(),
    val profilePath: String? = null
)

/** One full-cast tile; [count] is this-season appearances, null when not provable. */
data class PlayerPanelCast(
    val id: Int,
    val name: String,
    val character: String? = null,
    val profilePath: String? = null,
    val count: Int? = null,
    val isGuest: Boolean = false
)

/** One non-spoiler review row. */
data class PlayerPanelReview(
    val author: String? = null,
    val content: String,
    val rating: Double? = null
)

/** One director/writer credit line on a More From tile. */
data class PlayerPanelMoreFromCredit(
    val personId: Int,
    val personName: String,
    val isDirector: Boolean = false,
    val isWriter: Boolean = false
)

/** One More Like This / collection-part / More From tile. */
data class PlayerPanelRecommendation(
    val id: Int,
    val title: String,
    val mediaType: String = "movie",
    val posterUrl: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    /** Runtime-only credit lines for the More From band; never serialized. */
    val credits: List<PlayerPanelMoreFromCredit> = emptyList()
)

/** Next episode block (series only). */
data class PlayerPanelNextEpisode(
    val season: Int? = null,
    val episode: Int? = null,
    val name: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
    val overview: String? = null,
    val guests: List<PlayerPanelGuest> = emptyList(),
    val episodeType: String? = null,
    val unaired: Boolean = false
)

/** Ratings row values, formatted exactly as Detail formats its sources. */
data class PlayerPanelRatings(
    val episodeScore: Double? = null,
    val episodeVotes: Int? = null,
    val seriesScore: Double? = null,
    val seriesVotes: Int? = null,
    val imdb: String? = null,
    val rottenTomatoes: String? = null,
    val metacritic: String? = null,
    val trakt: String? = null,
    val tmdb: String? = null
) {
    val hasAny: Boolean
        get() = episodeScore != null || seriesScore != null || imdb != null ||
            rottenTomatoes != null || metacritic != null || trakt != null || tmdb != null
}

/** Series/movie facts block; absent fields omit. */
data class PlayerPanelFacts(
    val genres: List<String> = emptyList(),
    val status: String? = null,
    val years: String? = null,
    val seasonCount: Int? = null,
    val episodeCount: Int? = null,
    val spokenLanguages: List<String> = emptyList(),
    val nextAirDate: String? = null
) {
    val hasAny: Boolean
        get() = genres.isNotEmpty() || status != null || years != null ||
            seasonCount != null || episodeCount != null || spokenLanguages.isNotEmpty() ||
            nextAirDate != null
}

/** One in-hand TMDB video row that can play through the trailer player. */
data class PlayerPanelVideo(
    val key: String,
    val name: String = "",
    val type: String = "",
    val site: String = "YouTube"
)

/**
 * Focused-person mini-card data resolved lazily by a host callback. Never
 * serialized into the launch payload.
 */
data class PlayerPanelPersonCard(
    val personId: Int,
    val name: String,
    val role: String? = null,
    val knownFor: List<String> = emptyList(),
    val bio: String? = null,
    val meta: String? = null
)

/**
 * Everything the below-cast panel may show, assembled from data already in
 * hand. Absent fields stay null/empty and their section is omitted. It copies
 * JSON into the launch payload so both engines paint the same panel and a
 * process death keeps it.
 */
data class PlayerPanelData(
    val isMovie: Boolean = false,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val type: String? = null,
    val title: String? = null,
    val overview: String? = null,
    val stillUrl: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeName: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
    val voteAverage: Double? = null,
    val voteCount: Int? = null,
    val episodeType: String? = null,
    val guests: List<PlayerPanelGuest> = emptyList(),
    val crew: List<PlayerPanelCrew> = emptyList(),
    val previousOverview: String? = null,
    val guestSeasonCounts: Map<Int, Int> = emptyMap(),
    val keywords: List<String> = emptyList(),
    val awards: String? = null,
    val reviewAuthor: String? = null,
    val reviewContent: String? = null,
    val reviews: List<PlayerPanelReview> = emptyList(),
    val originCountries: List<String> = emptyList(),
    val networks: List<String> = emptyList(),
    val productionCompanies: List<String> = emptyList(),
    val tagline: String? = null,
    val certification: String? = null,
    val budget: Long? = null,
    val revenue: Long? = null,
    val collectionName: String? = null,
    val originalLanguage: String? = null,
    val videos: List<PlayerPanelVideo> = emptyList(),
    val nextEpisode: PlayerPanelNextEpisode? = null,
    val fullCast: List<PlayerPanelCast> = emptyList(),
    val ratings: PlayerPanelRatings? = null,
    val facts: PlayerPanelFacts? = null,
    val recommendations: List<PlayerPanelRecommendation> = emptyList(),
    val collectionParts: List<PlayerPanelRecommendation> = emptyList(),
    val stills: List<String> = emptyList(),
    /** Runtime-only More From band, filled after READY; never in launch JSON. */
    val moreFrom: List<PlayerPanelRecommendation> = emptyList()
) {
    fun toJson(): String {
        val o = JSONObject()
        o.put("isMovie", isMovie)
        imdbId?.let { o.put("imdbId", it) }
        tmdbId?.let { o.put("tmdbId", it) }
        type?.let { o.put("type", it) }
        title?.let { o.put("title", it) }
        overview?.let { o.put("overview", it) }
        stillUrl?.let { o.put("stillUrl", it) }
        season?.let { o.put("season", it) }
        episode?.let { o.put("episode", it) }
        episodeName?.let { o.put("episodeName", it) }
        airDate?.let { o.put("airDate", it) }
        runtimeMinutes?.let { o.put("runtimeMinutes", it) }
        voteAverage?.let { o.put("voteAverage", it) }
        voteCount?.let { o.put("voteCount", it) }
        episodeType?.let { o.put("episodeType", it) }
        if (guests.isNotEmpty()) o.put("guests", guestsJson(guests))
        if (crew.isNotEmpty()) {
            o.put("crew", JSONArray().apply {
                crew.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("jobs", JSONArray(c.jobs))
                        c.profilePath?.let { put("profilePath", it) }
                    })
                }
            })
        }
        previousOverview?.let { o.put("previousOverview", it) }
        if (guestSeasonCounts.isNotEmpty()) {
            o.put("guestSeasonCounts", JSONObject().apply {
                guestSeasonCounts.forEach { (id, count) -> put(id.toString(), count) }
            })
        }
        if (keywords.isNotEmpty()) o.put("keywords", JSONArray(keywords))
        awards?.let { o.put("awards", it) }
        reviewAuthor?.let { o.put("reviewAuthor", it) }
        reviewContent?.let { o.put("reviewContent", it) }
        if (reviews.isNotEmpty()) {
            o.put("reviews", JSONArray().apply {
                reviews.forEach { r ->
                    put(JSONObject().apply {
                        r.author?.let { put("author", it) }
                        put("content", r.content)
                        r.rating?.let { put("rating", it) }
                    })
                }
            })
        }
        if (originCountries.isNotEmpty()) o.put("originCountries", JSONArray(originCountries))
        if (networks.isNotEmpty()) o.put("networks", JSONArray(networks))
        if (productionCompanies.isNotEmpty()) o.put("productionCompanies", JSONArray(productionCompanies))
        tagline?.let { o.put("tagline", it) }
        certification?.let { o.put("certification", it) }
        budget?.let { o.put("budget", it) }
        revenue?.let { o.put("revenue", it) }
        collectionName?.let { o.put("collectionName", it) }
        originalLanguage?.let { o.put("originalLanguage", it) }
        if (videos.isNotEmpty()) {
            o.put("videos", JSONArray().apply {
                videos.forEach { v ->
                    put(JSONObject().apply {
                        put("key", v.key)
                        put("name", v.name)
                        put("type", v.type)
                        put("site", v.site)
                    })
                }
            })
        }
        nextEpisode?.let { n ->
            o.put("nextEpisode", JSONObject().apply {
                n.season?.let { put("season", it) }
                n.episode?.let { put("episode", it) }
                n.name?.let { put("name", it) }
                n.airDate?.let { put("airDate", it) }
                n.runtimeMinutes?.let { put("runtimeMinutes", it) }
                n.overview?.let { put("overview", it) }
                if (n.guests.isNotEmpty()) put("guests", guestsJson(n.guests))
                n.episodeType?.let { put("episodeType", it) }
                if (n.unaired) put("unaired", true)
            })
        }
        if (fullCast.isNotEmpty()) {
            o.put("fullCast", JSONArray().apply {
                fullCast.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        c.character?.let { put("character", it) }
                        c.profilePath?.let { put("profilePath", it) }
                        c.count?.let { put("count", it) }
                        if (c.isGuest) put("isGuest", true)
                    })
                }
            })
        }
        ratings?.let { r ->
            o.put("ratings", JSONObject().apply {
                r.episodeScore?.let { put("episodeScore", it) }
                r.episodeVotes?.let { put("episodeVotes", it) }
                r.seriesScore?.let { put("seriesScore", it) }
                r.seriesVotes?.let { put("seriesVotes", it) }
                r.imdb?.let { put("imdb", it) }
                r.rottenTomatoes?.let { put("rottenTomatoes", it) }
                r.metacritic?.let { put("metacritic", it) }
                r.trakt?.let { put("trakt", it) }
                r.tmdb?.let { put("tmdb", it) }
            })
        }
        facts?.let { f ->
            o.put("facts", JSONObject().apply {
                if (f.genres.isNotEmpty()) put("genres", JSONArray(f.genres))
                f.status?.let { put("status", it) }
                f.years?.let { put("years", it) }
                f.seasonCount?.let { put("seasonCount", it) }
                f.episodeCount?.let { put("episodeCount", it) }
                if (f.spokenLanguages.isNotEmpty()) put("spokenLanguages", JSONArray(f.spokenLanguages))
                f.nextAirDate?.let { put("nextAirDate", it) }
            })
        }
        if (recommendations.isNotEmpty()) o.put("recommendations", recsJson(recommendations))
        if (collectionParts.isNotEmpty()) o.put("collectionParts", recsJson(collectionParts))
        if (stills.isNotEmpty()) o.put("stills", JSONArray(stills))
        return o.toString()
    }

    companion object {
        fun parse(raw: String?): PlayerPanelData? {
            if (raw.isNullOrBlank()) return null
            return try {
                val o = JSONObject(raw)
                fun strings(name: String): List<String> {
                    val a = o.optJSONArray(name) ?: return emptyList()
                    return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
                }
                fun parseGuests(a: JSONArray?): List<PlayerPanelGuest> {
                    if (a == null) return emptyList()
                    return (0 until a.length()).mapNotNull { i ->
                        val g = a.optJSONObject(i) ?: return@mapNotNull null
                        val id = g.optInt("id", 0)
                        val name = g.optString("name", "")
                        if (id <= 0 || name.isBlank()) return@mapNotNull null
                        PlayerPanelGuest(
                            id = id,
                            name = name,
                            character = g.optString("character", "").ifBlank { null },
                            profilePath = g.optString("profilePath", "").ifBlank { null }
                        )
                    }
                }
                val guests = parseGuests(o.optJSONArray("guests"))
                val crew = (o.optJSONArray("crew") ?: JSONArray()).let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val c = a.optJSONObject(i) ?: return@mapNotNull null
                        val id = c.optInt("id", 0)
                        val name = c.optString("name", "")
                        if (id <= 0 || name.isBlank()) return@mapNotNull null
                        val jobs = c.optJSONArray("jobs")?.let { ja ->
                            (0 until ja.length()).mapNotNull {
                                ja.optString(it).takeIf { s -> s.isNotBlank() }
                            }
                        }.orEmpty()
                        PlayerPanelCrew(
                            id = id,
                            name = name,
                            jobs = jobs,
                            profilePath = c.optString("profilePath", "").ifBlank { null }
                        )
                    }
                }
                val counts = HashMap<Int, Int>()
                o.optJSONObject("guestSeasonCounts")?.let { obj ->
                    obj.keys().forEach { key ->
                        val id = key.toIntOrNull() ?: return@forEach
                        val count = obj.optInt(key, 0)
                        if (count > 1) counts[id] = count
                    }
                }
                val reviews = (o.optJSONArray("reviews") ?: JSONArray()).let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val r = a.optJSONObject(i) ?: return@mapNotNull null
                        val content = r.optString("content", "")
                        if (content.isBlank()) return@mapNotNull null
                        PlayerPanelReview(
                            author = r.optString("author", "").ifBlank { null },
                            content = content,
                            rating = if (r.has("rating")) r.optDouble("rating").takeIf { !it.isNaN() } else null
                        )
                    }
                }
                val nextEpisode = o.optJSONObject("nextEpisode")?.let { n ->
                    PlayerPanelNextEpisode(
                        season = if (n.has("season")) n.optInt("season") else null,
                        episode = if (n.has("episode")) n.optInt("episode") else null,
                        name = n.optString("name", "").ifBlank { null },
                        airDate = n.optString("airDate", "").ifBlank { null },
                        runtimeMinutes = if (n.has("runtimeMinutes")) n.optInt("runtimeMinutes") else null,
                        overview = n.optString("overview", "").ifBlank { null },
                        guests = parseGuests(n.optJSONArray("guests")),
                        episodeType = n.optString("episodeType", "").ifBlank { null },
                        unaired = n.optBoolean("unaired", false)
                    )
                }
                val fullCast = (o.optJSONArray("fullCast") ?: JSONArray()).let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val c = a.optJSONObject(i) ?: return@mapNotNull null
                        val id = c.optInt("id", 0)
                        val name = c.optString("name", "")
                        if (id <= 0 || name.isBlank()) return@mapNotNull null
                        PlayerPanelCast(
                            id = id,
                            name = name,
                            character = c.optString("character", "").ifBlank { null },
                            profilePath = c.optString("profilePath", "").ifBlank { null },
                            count = if (c.has("count")) c.optInt("count").takeIf { it > 1 } else null,
                            isGuest = c.optBoolean("isGuest", false)
                        )
                    }
                }
                val ratings = o.optJSONObject("ratings")?.let { r ->
                    fun dbl(name: String) = if (r.has(name)) r.optDouble(name).takeIf { !it.isNaN() } else null
                    fun int(name: String) = if (r.has(name)) r.optInt(name) else null
                    fun str(name: String) = r.optString(name, "").ifBlank { null }
                    PlayerPanelRatings(
                        episodeScore = dbl("episodeScore"),
                        episodeVotes = int("episodeVotes"),
                        seriesScore = dbl("seriesScore"),
                        seriesVotes = int("seriesVotes"),
                        imdb = str("imdb"),
                        rottenTomatoes = str("rottenTomatoes"),
                        metacritic = str("metacritic"),
                        trakt = str("trakt"),
                        tmdb = str("tmdb")
                    )
                }
                val facts = o.optJSONObject("facts")?.let { f ->
                    fun int(name: String) = if (f.has(name)) f.optInt(name) else null
                    PlayerPanelFacts(
                        genres = f.optJSONArray("genres")?.let { a ->
                            (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
                        }.orEmpty(),
                        status = f.optString("status", "").ifBlank { null },
                        years = f.optString("years", "").ifBlank { null },
                        seasonCount = int("seasonCount"),
                        episodeCount = int("episodeCount"),
                        spokenLanguages = f.optJSONArray("spokenLanguages")?.let { a ->
                            (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
                        }.orEmpty(),
                        nextAirDate = f.optString("nextAirDate", "").ifBlank { null }
                    )
                }
                fun recs(a: JSONArray?): List<PlayerPanelRecommendation> {
                    if (a == null) return emptyList()
                    return (0 until a.length()).mapNotNull { i ->
                        val r = a.optJSONObject(i) ?: return@mapNotNull null
                        val id = r.optInt("id", 0)
                        val title = r.optString("title", "")
                        if (id <= 0 || title.isBlank()) return@mapNotNull null
                        PlayerPanelRecommendation(
                            id = id,
                            title = title,
                            mediaType = r.optString("mediaType", "movie").ifBlank { "movie" },
                            posterUrl = r.optString("posterUrl", "").ifBlank { null },
                            year = if (r.has("year")) r.optInt("year") else null,
                            rating = if (r.has("rating")) r.optDouble("rating").takeIf { !it.isNaN() } else null
                        )
                    }
                }
                val videos = (o.optJSONArray("videos") ?: JSONArray()).let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val v = a.optJSONObject(i) ?: return@mapNotNull null
                        val key = v.optString("key", "")
                        if (key.isBlank()) return@mapNotNull null
                        PlayerPanelVideo(
                            key = key,
                            name = v.optString("name", ""),
                            type = v.optString("type", ""),
                            site = v.optString("site", "YouTube").ifBlank { "YouTube" }
                        )
                    }
                }
                PlayerPanelData(
                    isMovie = o.optBoolean("isMovie", false),
                    imdbId = o.optString("imdbId", "").ifBlank { null },
                    tmdbId = o.optInt("tmdbId", 0).takeIf { it > 0 },
                    type = o.optString("type", "").ifBlank { null },
                    title = o.optString("title", "").ifBlank { null },
                    overview = o.optString("overview", "").ifBlank { null },
                    stillUrl = o.optString("stillUrl", "").ifBlank { null },
                    season = o.optInt("season", -1).takeIf { it >= 0 },
                    episode = o.optInt("episode", -1).takeIf { it >= 0 },
                    episodeName = o.optString("episodeName", "").ifBlank { null },
                    airDate = o.optString("airDate", "").ifBlank { null },
                    runtimeMinutes = o.optInt("runtimeMinutes", 0).takeIf { it > 0 },
                    voteAverage = if (o.has("voteAverage")) {
                        o.optDouble("voteAverage").takeIf { !it.isNaN() }
                    } else {
                        null
                    },
                    voteCount = if (o.has("voteCount")) o.optInt("voteCount") else null,
                    episodeType = o.optString("episodeType", "").ifBlank { null },
                    guests = guests,
                    crew = crew,
                    previousOverview = o.optString("previousOverview", "").ifBlank { null },
                    guestSeasonCounts = counts,
                    keywords = strings("keywords"),
                    awards = o.optString("awards", "").ifBlank { null },
                    reviewAuthor = o.optString("reviewAuthor", "").ifBlank { null },
                    reviewContent = o.optString("reviewContent", "").ifBlank { null },
                    reviews = reviews,
                    originCountries = strings("originCountries"),
                    networks = strings("networks"),
                    productionCompanies = strings("productionCompanies"),
                    tagline = o.optString("tagline", "").ifBlank { null },
                    certification = o.optString("certification", "").ifBlank { null },
                    budget = if (o.has("budget")) o.optLong("budget") else null,
                    revenue = if (o.has("revenue")) o.optLong("revenue") else null,
                    collectionName = o.optString("collectionName", "").ifBlank { null },
                    originalLanguage = o.optString("originalLanguage", "").ifBlank { null },
                    videos = videos,
                    nextEpisode = nextEpisode,
                    fullCast = fullCast,
                    ratings = ratings?.takeIf { it.hasAny },
                    facts = facts?.takeIf { it.hasAny },
                    recommendations = recs(o.optJSONArray("recommendations")),
                    collectionParts = recs(o.optJSONArray("collectionParts")),
                    stills = strings("stills")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

private fun guestsJson(guests: List<PlayerPanelGuest>): JSONArray = JSONArray().apply {
    guests.forEach { g ->
        put(JSONObject().apply {
            put("id", g.id)
            put("name", g.name)
            g.character?.let { put("character", it) }
            g.profilePath?.let { put("profilePath", it) }
        })
    }
}

private fun recsJson(recs: List<PlayerPanelRecommendation>): JSONArray = JSONArray().apply {
    recs.forEach { r ->
        put(JSONObject().apply {
            put("id", r.id)
            put("title", r.title)
            put("mediaType", r.mediaType)
            r.posterUrl?.let { put("posterUrl", it) }
            r.year?.let { put("year", it) }
            r.rating?.let { put("rating", it) }
        })
    }
}

private fun profileUrl(path: String?): String? {
    val clean = path?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return if (clean.startsWith("http://") || clean.startsWith("https://")) clean
    else if (clean.startsWith("/")) "https://image.tmdb.org/t/p/w185$clean"
    else "https://image.tmdb.org/t/p/w185/$clean"
}

internal fun posterUrl(path: String?): String? {
    val clean = path?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return if (clean.startsWith("http://") || clean.startsWith("https://")) clean
    else if (clean.startsWith("/")) "https://image.tmdb.org/t/p/w342$clean"
    else "https://image.tmdb.org/t/p/w342/$clean"
}

/** Crew tiles rendered below the cast band: expanded jobs, TMDB order within a job. */
private const val MAX_PANEL_CREW_TILES = 8
private const val MAX_PANEL_CAST_TILES = 12
private const val MAX_PANEL_RECOMMENDATIONS = 12
private const val MAX_PANEL_STILLS = 8

private val PANEL_CREW_JOB_ORDER = listOf(
    "Director",
    "Writer",
    "Creator",
    "Producer",
    "Executive Producer",
    "Composer"
)

/** Player A9: TMDB's full writing family canonicalizes to Writer upstream. */
private val WRITER_FAMILY_JOBS = setOf(
    "writer",
    "screenplay",
    "story",
    "screenstory",
    "teleplay",
    "story by",
    "screenplay by",
    "written by"
)

internal fun isWriterFamilyJob(raw: String?): Boolean =
    raw?.trim()?.lowercase(Locale.US)?.let { it in WRITER_FAMILY_JOBS } == true

/** Maps a raw TMDB job to the panel's canonical crew job; Director stays exact. */
internal fun canonicalPanelCrewJob(raw: String?): String? {
    val job = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (job.equals("Director", ignoreCase = true)) return "Director"
    if (isWriterFamilyJob(job)) return "Writer"
    return PANEL_CREW_JOB_ORDER.firstOrNull { it.equals(job, ignoreCase = true) } ?: job
}

private fun movieCrew(crew: List<TmdbCrewMember>): List<PlayerPanelCrew> {
    data class Acc(
        var name: String,
        var path: String?,
        var firstIndex: Int,
        val jobs: MutableSet<String>
    )
    val people = LinkedHashMap<Int, Acc>()
    crew.forEachIndexed { index, member ->
        val job = member.job?.trim() ?: return@forEachIndexed
        val canonical = canonicalPanelCrewJob(job)
            ?.takeIf { it in PANEL_CREW_JOB_ORDER }
            ?: return@forEachIndexed
        val existing = people[member.id]
        if (existing == null) {
            people[member.id] = Acc(member.name.trim(), member.profilePath, index, mutableSetOf(canonical))
        } else {
            existing.jobs += canonical
            if (existing.path == null) existing.path = member.profilePath
        }
    }
    return people.entries
        .sortedWith(
            compareBy(
                { (_, acc) ->
                    PANEL_CREW_JOB_ORDER.indexOfFirst { it in acc.jobs }.takeIf { it >= 0 } ?: Int.MAX_VALUE
                },
                { (_, acc) -> acc.firstIndex }
            )
        )
        .map { (id, acc) ->
            PlayerPanelCrew(
                id = id,
                name = acc.name,
                jobs = PANEL_CREW_JOB_ORDER.filter { it in acc.jobs },
                profilePath = profileUrl(acc.path)
            )
        }
}

private fun episodeCrew(credit: EpisodeCrewCredit): PlayerPanelCrew {
    val canonicalJobs = credit.jobs.mapNotNull { canonicalPanelCrewJob(it) }.distinct()
    val known = PANEL_CREW_JOB_ORDER.filter { canonical -> canonical in canonicalJobs }
    val unknown = canonicalJobs.filter { job ->
        job.isNotBlank() && PANEL_CREW_JOB_ORDER.none { it.equals(job, ignoreCase = true) }
    }
    return PlayerPanelCrew(
        id = credit.id,
        name = credit.name,
        jobs = (known + unknown).distinct(),
        profilePath = profileUrl(credit.profilePath)
    )
}

internal fun yearOf(date: String?): Int? =
    date?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1800..2200 }

private fun isFutureDate(raw: String?, today: LocalDate): Boolean {
    val date = raw?.trim()?.takeIf { it.isNotBlank() }?.let {
        runCatching { LocalDate.parse(it.take(10)) }.getOrNull()
    } ?: return false
    return date.isAfter(today)
}

private fun cleanText(raw: String?, max: Int): String? =
    raw?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() }?.take(max)

private fun countryLabel(code: String): String {
    val clean = code.trim().uppercase()
    if (clean.isBlank()) return clean
    val label = Locale.getDefault().getDisplayCountry(Locale("", clean))
    return label.takeIf { it.isNotBlank() && !it.equals(clean, ignoreCase = true) } ?: clean
}

/**
 * Assembles the launch payload from the in-memory Detail store and serializes
 * it for the player intent. Kept out of the composable launch block so that
 * block stays small.
 */
fun buildLaunchPanelJson(
    parentId: String,
    parentType: String?,
    season: Int?,
    episode: Int?,
    kids: Boolean,
    hideUnreleased: Boolean = false,
    profileLanguage: String = "",
    onlyShowLanguage: String? = null,
    hiddenTitleKeys: Set<String> = emptySet()
): String = buildPlayerPanel(
    routeId = parentId,
    season = season,
    episode = episode,
    isMovie = parentType.equals("movie", ignoreCase = true),
    episodes = EpisodePanelStore.season(parentId, season),
    detail = EpisodePanelStore.detail(parentId),
    kids = kids,
    nextSeasonEpisodes = EpisodePanelStore.season(parentId, season?.plus(1)),
    nextSeason = season?.plus(1),
    hideUnreleased = hideUnreleased,
    profileLanguage = profileLanguage,
    onlyShowLanguage = onlyShowLanguage,
    hiddenTitleKeys = hiddenTitleKeys,
    ratings = runCatching {
        val detail = EpisodePanelStore.detail(parentId)
        val type = if (parentType.equals("movie", ignoreCase = true)) "movie" else "show"
        val id = detail?.externalIds?.imdbId?.takeIf { it.startsWith("tt") }
            ?: parentId.takeIf { it.startsWith("tt") }
            ?: detail?.id?.toString()
        if (id == null) null else com.kennyb1201.kbstream.data.mdblist.MdbListRatingsCache.lookup(id, type)
    }.getOrNull()
).toJson()

/**
 * Builds the panel from Detail's in-hand data. Pure: no network, no extra
 * rating client, no player-side fetch. A missing detail or season simply yields fewer sections.
 */
fun buildPlayerPanel(
    routeId: String?,
    season: Int?,
    episode: Int?,
    isMovie: Boolean,
    episodes: List<ResolvedEpisode>,
    detail: TmdbDetail?,
    kids: Boolean,
    nextSeasonEpisodes: List<ResolvedEpisode> = emptyList(),
    nextSeason: Int? = null,
    ratings: MdbListRatings? = null,
    collection: TmdbCollectionDetail? = null,
    hideUnreleased: Boolean = false,
    profileLanguage: String = "",
    onlyShowLanguage: String? = null,
    hiddenTitleKeys: Set<String> = emptySet(),
    today: LocalDate = LocalDate.now()
): PlayerPanelData {
    val episodeRow = if (!isMovie) episode?.let { n -> episodes.firstOrNull { it.episodeNumber == n } } else null
    val episodeIndex = if (episodeRow != null) episodes.indexOf(episodeRow) else -1
    val previousOverview = if (episodeIndex > 0) {
        episodes[episodeIndex - 1].overview?.trim()?.takeIf { it.isNotBlank() }
    } else {
        null
    }
    val recurrence = if (!isMovie) {
        val counts = HashMap<Int, Int>()
        episodes.forEach { ep ->
            ep.guestCast.forEach { guest -> counts[guest.id] = (counts[guest.id] ?: 0) + 1 }
        }
        counts.filterValues { it > 1 }
    } else {
        emptyMap()
    }
    val guests = episodeRow?.guestCast.orEmpty().map { g ->
        PlayerPanelGuest(
            id = g.id,
            name = g.name,
            character = g.character,
            profilePath = profileUrl(g.profilePath)
        )
    }
    val crew = if (isMovie) {
        movieCrew(detail?.credits?.crew.orEmpty()).take(MAX_PANEL_CREW_TILES)
    } else {
        val source = episodeRow?.panelCrew?.takeIf { it.isNotEmpty() } ?: episodeRow?.episodeCrew.orEmpty()
        source.map { credit -> episodeCrew(credit) }
            .sortedWith(
                compareBy(
                    { c ->
                        c.jobs.mapNotNull { job ->
                            PANEL_CREW_JOB_ORDER.indexOfFirst { it.equals(job, ignoreCase = true) }
                                .takeIf { it >= 0 }
                        }.minOrNull() ?: Int.MAX_VALUE
                    }
                )
            )
            .take(MAX_PANEL_CREW_TILES)
    }
    val fullCast: List<PlayerPanelCast> = if (isMovie) {
        detail?.credits?.cast.orEmpty().mapNotNull { c ->
            val name = c.name.trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PlayerPanelCast(
                id = c.id,
                name = name,
                character = c.character?.trim()?.takeIf { it.isNotBlank() },
                profilePath = profileUrl(c.profilePath)
            )
        }.distinctBy { it.id }.take(MAX_PANEL_CAST_TILES)
    } else {
        data class CastAcc(var member: PlayerPanelCast, var count: Int)
        val counts = LinkedHashMap<Int, CastAcc>()
        episodes.filterNot { ep -> isFutureDate(ep.airDate, today) }.forEach { ep ->
            ep.guestCast.forEach { g ->
                val existing = counts[g.id]
                if (existing != null) {
                    existing.count += 1
                    if (existing.member.profilePath == null && g.profilePath != null) {
                        existing.member = existing.member.copy(profilePath = profileUrl(g.profilePath))
                    }
                } else {
                    counts[g.id] = CastAcc(
                        PlayerPanelCast(
                            id = g.id,
                            name = g.name,
                            character = g.character?.trim()?.takeIf { it.isNotBlank() },
                            profilePath = profileUrl(g.profilePath),
                            isGuest = true
                        ),
                        1
                    )
                }
            }
        }
        val regulars = detail?.credits?.cast.orEmpty()
        val out = ArrayList<PlayerPanelCast>()
        counts.values.forEach { acc ->
            if (out.size >= MAX_PANEL_CAST_TILES) return@forEach
                                out += acc.member.copy(count = acc.count.takeIf { it > 1 }, isGuest = true)
        }
        regulars.forEach { c ->
            if (out.size >= MAX_PANEL_CAST_TILES) return@forEach
            if (counts.containsKey(c.id)) return@forEach
            val name = c.name.trim().takeIf { it.isNotBlank() } ?: return@forEach
            out += PlayerPanelCast(
                id = c.id,
                name = name,
                character = c.character?.trim()?.takeIf { it.isNotBlank() },
                profilePath = profileUrl(c.profilePath)
            )
        }
        out
    }
    val nextEpisode: PlayerPanelNextEpisode? = if (isMovie) {
        null
    } else {
        val sameSeason = if (episodeIndex >= 0 && episodeIndex + 1 < episodes.size) episodes[episodeIndex + 1] else null
        val crossSeason = if (sameSeason == null && nextSeasonEpisodes.isNotEmpty()) nextSeasonEpisodes.first() else null
        when {
            sameSeason != null -> {
                val unaired = isFutureDate(sameSeason.airDate, today)
                PlayerPanelNextEpisode(
                    season = season,
                    episode = sameSeason.episodeNumber,
                    name = sameSeason.name?.trim()?.takeIf { it.isNotBlank() },
                    airDate = sameSeason.airDate?.trim()?.takeIf { it.isNotBlank() },
                    runtimeMinutes = sameSeason.runtimeMinutes,
                    overview = if (unaired) null else cleanText(sameSeason.overview, 420),
                    guests = if (unaired) {
                        emptyList()
                    } else {
                        sameSeason.guestCast.map { g ->
                            PlayerPanelGuest(g.id, g.name, g.character, profileUrl(g.profilePath))
                        }
                    },
                    episodeType = sameSeason.episodeType,
                    unaired = unaired
                )
            }
            crossSeason != null -> {
                val unaired = isFutureDate(crossSeason.airDate, today)
                PlayerPanelNextEpisode(
                    season = nextSeason,
                    episode = crossSeason.episodeNumber,
                    name = crossSeason.name?.trim()?.takeIf { it.isNotBlank() },
                    airDate = crossSeason.airDate?.trim()?.takeIf { it.isNotBlank() },
                    runtimeMinutes = crossSeason.runtimeMinutes,
                    overview = if (unaired) null else cleanText(crossSeason.overview, 420),
                    guests = if (unaired) {
                        emptyList()
                    } else {
                        crossSeason.guestCast.map { g ->
                            PlayerPanelGuest(g.id, g.name, g.character, profileUrl(g.profilePath))
                        }
                    },
                    episodeType = crossSeason.episodeType,
                    unaired = unaired
                )
            }
            else -> detail?.nextEpisodeToAir?.takeIf { air ->
                air.seasonNumber != null || air.episodeNumber != null || !air.name.isNullOrBlank() || !air.airDate.isNullOrBlank()
            }?.let { air ->
                PlayerPanelNextEpisode(
                    season = air.seasonNumber,
                    episode = air.episodeNumber,
                    name = air.name?.trim()?.takeIf { it.isNotBlank() },
                    airDate = air.airDate?.trim()?.takeIf { it.isNotBlank() },
                    unaired = true
                )
            }
        }
    }
    val reviewRows = if (kids) {
        emptyList()
    } else {
        detail?.reviews?.results.orEmpty()
        .filter { !it.spoiler && it.content.isNotBlank() }
        .map { r ->
            PlayerPanelReview(
                author = r.author.trim().takeIf { it.isNotBlank() },
                content = cleanText(r.content, 420).orEmpty(),
                rating = r.authorDetails?.rating
            )
        }
        .filter { it.content.isNotBlank() }
        .take(3)
    }
    val review = reviewRows.firstOrNull()
    val keywords = if (kids) {
        emptyList()
    } else {
        detail?.keywords?.list().orEmpty().map { it.name.trim() }.filter { it.isNotBlank() }.distinct().take(12)
    }
    val videos = if (kids) {
        emptyList()
    } else {
        detail?.videos?.results.orEmpty()
        .filter { it.site.equals("YouTube", ignoreCase = true) && it.key.isNotBlank() }
        .distinctBy { it.key }
        .sortedBy { video ->
            when (video.type.trim().lowercase()) {
                "behind the scenes" -> 0
                "featurette" -> 1
                "teaser" -> 2
                "trailer" -> 3
                else -> 4
            }
        }
        .take(6)
        .map { PlayerPanelVideo(key = it.key, name = it.name.orEmpty(), type = it.type, site = it.site) }
    }
    val title = if (isMovie) detail?.title ?: detail?.name else episodeRow?.name
    val overview = if (isMovie) detail?.overview else episodeRow?.overview
    val airDate = if (isMovie) detail?.releaseDate else episodeRow?.airDate
    val runtime = if (isMovie) detail?.runtime else episodeRow?.runtimeMinutes
    val rating = if (isMovie) detail?.voteAverage else episodeRow?.voteAverage
    val ratingCount = if (isMovie) detail?.voteCount else episodeRow?.voteCount

    val recommendations = if (kids) {
        emptyList()
    } else {
        val parentIsUnscripted = detail?.genres.orEmpty().any { it.id in setOf(10763, 10764, 10766, 10767) }
        detail?.recommendations?.results.orEmpty()
            .filter { keepRecommendedGenre(it.genreIds, parentIsUnscripted) }
            .filter { onlyShowLanguage.isNullOrBlank() || it.originalLanguage.equals(onlyShowLanguage, ignoreCase = true) }
            .filterNot { hideUnreleased && (isFutureDate(it.releaseDate, today) || isFutureDate(it.firstAirDate, today)) }
            .filterNot { item ->
                val name = item.title ?: item.name
                val type = if (item.title != null) "movie" else "series"
                hiddenTitleKeys.isNotEmpty() &&
                    HiddenTitles.hides(hiddenTitleKeys, type, name, yearOf(item.releaseDate ?: item.firstAirDate), "tmdb:${item.id}")
            }
            .mapNotNull { item ->
                val name = (item.title ?: item.name)?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val date = item.releaseDate ?: item.firstAirDate
                PlayerPanelRecommendation(
                    id = item.id,
                    title = name,
                    mediaType = if (item.title != null) "movie" else "series",
                    posterUrl = posterUrl(item.posterPath),
                    year = yearOf(date),
                    rating = item.voteAverage?.takeIf { it > 0.0 }
                )
            }
            .distinctBy { it.mediaType to it.id }
            .take(MAX_PANEL_RECOMMENDATIONS)
    }
    val collectionParts = if (kids || collection == null) {
        emptyList()
    } else {
        collection.parts
            .filter { onlyShowLanguage.isNullOrBlank() || it.originalLanguage.equals(onlyShowLanguage, ignoreCase = true) }
            .filterNot { hideUnreleased && isFutureDate(it.releaseDate, today) }
            .filterNot { part ->
                val name = part.title ?: part.name
                hiddenTitleKeys.isNotEmpty() &&
                    HiddenTitles.hides(hiddenTitleKeys, "movie", name, yearOf(part.releaseDate), "tmdb:${part.id}")
            }
            .mapNotNull { part ->
                val name = (part.title ?: part.name)?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                PlayerPanelRecommendation(
                    id = part.id,
                    title = name,
                    mediaType = "movie",
                    posterUrl = posterUrl(part.posterPath),
                    year = yearOf(part.releaseDate),
                    rating = part.voteAverage?.takeIf { it > 0.0 }
                )
            }
            .distinctBy { it.id }
            .take(MAX_PANEL_RECOMMENDATIONS)
    }
    val stills = if (kids) {
        emptyList()
    } else {
        val backdrops = detail?.images?.backdrops.orEmpty().filter {
            !it.filePath.isNullOrBlank()
        }
        val lang = profileLanguage.trim().lowercase(Locale.US)
        val textless = backdrops.filter { it.iso6391.isNullOrBlank() || it.iso6391 == "xx" }
        val english = backdrops.filter { it.iso6391.equals("en", ignoreCase = true) }
        val profile = backdrops.filter { !lang.isBlank() && it.iso6391.equals(lang, ignoreCase = true) }
        val ordered = when {
            profile.isNotEmpty() -> profile + if (lang == "en") textless else english + textless
            english.isNotEmpty() -> english + textless
            else -> textless
        }
        ordered.mapNotNull { posterUrl(it.filePath) }.distinct().take(MAX_PANEL_STILLS)
    }
    val ratingsRow: PlayerPanelRatings? = run {
        fun score(value: Double?): Double? = value?.takeIf { it > 0.0 }
        PlayerPanelRatings(
            episodeScore = if (isMovie) null else score(episodeRow?.voteAverage),
            episodeVotes = if (isMovie) null else episodeRow?.voteCount?.takeIf { it > 0 },
            seriesScore = if (!isMovie) score(detail?.voteAverage) else null,
            seriesVotes = if (!isMovie) detail?.voteCount?.takeIf { it > 0 } else null,
            imdb = ratings?.imdb?.trim()?.takeIf { it.isNotBlank() },
            rottenTomatoes = ratings?.rottenTomatoes?.trim()?.takeIf { it.isNotBlank() },
            metacritic = ratings?.metacritic?.trim()?.takeIf { it.isNotBlank() },
            trakt = ratings?.trakt?.trim()?.takeIf { it.isNotBlank() },
            tmdb = ratings?.tmdb?.trim()?.takeIf { it.isNotBlank() }
        ).takeIf { it.hasAny }
    }
    val facts: PlayerPanelFacts? = detail?.let { d ->
        val languages = d.spokenLanguages.mapNotNull { lang ->
            (lang.englishName ?: lang.name ?: lang.iso6391)?.trim()?.takeIf { it.isNotBlank() }
        }.distinct()
        PlayerPanelFacts(
            genres = d.genres.map { it.name.trim() }.filter { it.isNotBlank() }.distinct(),
            status = d.status?.trim()?.takeIf { it.isNotBlank() },
            years = d.seriesYearRange(),
            seasonCount = d.numberOfSeasons?.takeIf { it > 0 },
            episodeCount = d.numberOfEpisodes?.takeIf { it > 0 },
            spokenLanguages = languages,
            nextAirDate = nextEpisode?.airDate
        ).takeIf { it.hasAny }
    }
    return PlayerPanelData(
        isMovie = isMovie,
        imdbId = routeId?.takeIf { it.startsWith("tt") },
        tmdbId = detail?.id?.takeIf { it > 0 },
        type = if (isMovie) "movie" else "series",
        title = title?.trim()?.takeIf { it.isNotBlank() },
        overview = overview?.trim()?.takeIf { it.isNotBlank() },
        stillUrl = if (isMovie) null else episodeRow?.thumbnail?.takeIf { it.isNotBlank() },
        season = if (isMovie) null else season,
        episode = if (isMovie) null else episode,
        episodeName = if (isMovie) null else episodeRow?.name?.trim()?.takeIf { it.isNotBlank() },
        airDate = airDate?.trim()?.takeIf { it.isNotBlank() },
        runtimeMinutes = runtime?.takeIf { it > 0 },
        voteAverage = rating?.takeIf { it > 0.0 },
        voteCount = ratingCount,
        episodeType = if (isMovie) null else episodeRow?.episodeType,
        guests = guests,
        crew = crew,
        previousOverview = previousOverview,
        guestSeasonCounts = recurrence,
        keywords = keywords,
        awards = detail?.awards?.trim()?.takeIf { it.isNotBlank() },
        reviewAuthor = review?.author,
        reviewContent = review?.content,
        reviews = reviewRows,
        originCountries = detail?.originCountries.orEmpty()
            .map { countryLabel(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(5),
        networks = detail?.networks.orEmpty().map { it.name.trim() }.filter { it.isNotBlank() }.distinct().take(4),
        productionCompanies = detail?.productionCompanies.orEmpty()
            .map { it.name.trim() }.filter { it.isNotBlank() }.distinct().take(4),
        tagline = detail?.tagline?.trim()?.takeIf { it.isNotBlank() },
        certification = detail?.certification(isMovie)?.trim()?.takeIf { it.isNotBlank() },
        budget = detail?.budget?.takeIf { it > 0L },
        revenue = detail?.revenue?.takeIf { it > 0L },
        collectionName = detail?.belongsToCollection?.name?.trim()?.takeIf { it.isNotBlank() },
        originalLanguage = detail?.originalLanguage?.trim()?.takeIf { it.isNotBlank() },
        videos = videos,
        nextEpisode = nextEpisode,
        fullCast = fullCast,
        ratings = ratingsRow,
        facts = facts,
        recommendations = recommendations,
        collectionParts = collectionParts,
        stills = stills
    )
}
