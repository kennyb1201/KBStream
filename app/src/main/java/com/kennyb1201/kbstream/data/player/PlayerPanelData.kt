package com.kennyb1201.kbstream.data.player

import com.kennyb1201.kbstream.data.tmdb.EpisodeCrewCredit
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbCrewMember
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.certification
import com.kennyb1201.kbstream.data.tmdb.list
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

/** One Director/Writer crew tile, jobs merged per person. */
data class PlayerPanelCrew(
    val id: Int,
    val name: String,
    val jobs: List<String> = emptyList(),
    val profilePath: String? = null
)

/** One in-hand TMDB video row that can play through the trailer player. */
data class PlayerPanelVideo(
    val key: String,
    val name: String = "",
    val type: String = "",
    val site: String = "YouTube"
)

/**
 * Everything X-Ray-style the player panel may show, assembled from data
 * already in hand (Detail's season payload and TMDB detail). Absent fields stay
 * null/empty and their section is omitted. It copies JSON into the launch
 * payload so both engines paint the same panel and a process death keeps it.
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
    val originCountries: List<String> = emptyList(),
    val networks: List<String> = emptyList(),
    val productionCompanies: List<String> = emptyList(),
    val tagline: String? = null,
    val certification: String? = null,
    val budget: Long? = null,
    val revenue: Long? = null,
    val collectionName: String? = null,
    val originalLanguage: String? = null,
    val videos: List<PlayerPanelVideo> = emptyList()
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
        if (guests.isNotEmpty()) {
            o.put("guests", JSONArray().apply {
                guests.forEach { g ->
                    put(JSONObject().apply {
                        put("id", g.id)
                        put("name", g.name)
                        g.character?.let { put("character", it) }
                        g.profilePath?.let { put("profilePath", it) }
                    })
                }
            })
        }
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
        return o.toString()
    }

    companion object {
        fun parse(raw: String?): PlayerPanelData? {
            if (raw.isNullOrBlank()) return null
            return try {
                val o = JSONObject(raw)
                fun strings(name: String): List<String> {
                    val a = o.optJSONArray(name) ?: return emptyList()
                    return (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
                }
                val guests = o.optJSONArray("guests")?.let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val g = a.optJSONObject(i) ?: return@mapNotNull null
                        val id = g.optInt("id", 0)
                        val name = g.optString("name", "").trim()
                        if (id <= 0 || name.isBlank()) return@mapNotNull null
                        PlayerPanelGuest(
                            id = id,
                            name = name,
                            character = g.optString("character", "").ifBlank { null },
                            profilePath = g.optString("profilePath", "").ifBlank { null }
                        )
                    }
                }.orEmpty()
                val crew = o.optJSONArray("crew")?.let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val c = a.optJSONObject(i) ?: return@mapNotNull null
                        val id = c.optInt("id", 0)
                        val name = c.optString("name", "").trim()
                        if (id <= 0 || name.isBlank()) return@mapNotNull null
                        val jobs = c.optJSONArray("jobs")?.let { ja ->
                            (0 until ja.length()).mapNotNull { ja.optString(it).takeIf(String::isNotBlank) }
                        }.orEmpty()
                        PlayerPanelCrew(
                            id = id,
                            name = name,
                            jobs = jobs,
                            profilePath = c.optString("profilePath", "").ifBlank { null }
                        )
                    }
                }.orEmpty()
                val videos = o.optJSONArray("videos")?.let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val v = a.optJSONObject(i) ?: return@mapNotNull null
                        val key = v.optString("key", "").trim()
                        if (key.isBlank()) return@mapNotNull null
                        PlayerPanelVideo(
                            key = key,
                            name = v.optString("name", ""),
                            type = v.optString("type", ""),
                            site = v.optString("site", "YouTube")
                        )
                    }
                }.orEmpty()
                val counts = HashMap<Int, Int>()
                o.optJSONObject("guestSeasonCounts")?.let { obj ->
                    obj.keys().forEach { key ->
                        val id = key.toIntOrNull() ?: return@forEach
                        val count = obj.optInt(key, 0)
                        if (count > 1) counts[id] = count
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
                    originCountries = strings("originCountries"),
                    networks = strings("networks"),
                    productionCompanies = strings("productionCompanies"),
                    tagline = o.optString("tagline", "").ifBlank { null },
                    certification = o.optString("certification", "").ifBlank { null },
                    budget = if (o.has("budget")) o.optLong("budget") else null,
                    revenue = if (o.has("revenue")) o.optLong("revenue") else null,
                    collectionName = o.optString("collectionName", "").ifBlank { null },
                    originalLanguage = o.optString("originalLanguage", "").ifBlank { null },
                    videos = videos
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

private fun profileUrl(path: String?): String? {
    val clean = path?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return if (clean.startsWith("http://") || clean.startsWith("https://")) clean
    else if (clean.startsWith("/")) "https://image.tmdb.org/t/p/w185$clean"
    else "https://image.tmdb.org/t/p/w185/$clean"
}

/** Crew tiles rendered below the cast band: directors first, writers after, TMDB order within a job. */
private const val MAX_PANEL_CREW_TILES = 8

private fun movieCrew(crew: List<TmdbCrewMember>): List<PlayerPanelCrew> {
    data class Acc(
        var name: String,
        var path: String?,
        var firstIndex: Int,
        val jobs: MutableSet<String>
    )
    val order = listOf("Director", "Writer")
    val people = LinkedHashMap<Int, Acc>()
    crew.forEachIndexed { index, member ->
        val job = member.job?.trim() ?: return@forEachIndexed
        if (job !in order) return@forEachIndexed
        val existing = people[member.id]
        if (existing == null) {
            people[member.id] = Acc(member.name.trim(), member.profilePath, index, mutableSetOf(job))
        } else {
            existing.jobs += job
            if (existing.path == null) existing.path = member.profilePath
        }
    }
    return people.entries
        .sortedWith(compareBy({ if ("Director" in it.value.jobs) 0 else 1 }, { it.value.firstIndex }))
        .map { (id, acc) ->
            PlayerPanelCrew(
                id = id,
                name = acc.name,
                jobs = order.filter { it in acc.jobs },
                profilePath = profileUrl(acc.path)
            )
        }
}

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
    kids: Boolean
): String = buildPlayerPanel(
    routeId = parentId,
    season = season,
    episode = episode,
    isMovie = parentType.equals("movie", ignoreCase = true),
    episodes = EpisodePanelStore.season(parentId, season),
    detail = EpisodePanelStore.detail(parentId),
    kids = kids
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
    kids: Boolean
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
        episodeRow?.episodeCrew.orEmpty().map { credit: EpisodeCrewCredit ->
            PlayerPanelCrew(
                id = credit.id,
                name = credit.name,
                jobs = credit.jobs,
                profilePath = profileUrl(credit.profilePath)
            )
        }
            .sortedBy { if ("Director" in it.jobs) 0 else 1 }
            .take(MAX_PANEL_CREW_TILES)
    }
    val review = detail?.reviews?.results.orEmpty()
        .firstOrNull { !it.spoiler && it.content.isNotBlank() }
    val keywords = if (kids) {
        emptyList()
    } else {
        detail?.keywords?.list().orEmpty().map { it.name.trim() }.filter { it.isNotBlank() }.distinct().take(12)
    }
    val videos = detail?.videos?.results.orEmpty()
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
    val title = if (isMovie) detail?.title ?: detail?.name else episodeRow?.name
    val overview = if (isMovie) detail?.overview else episodeRow?.overview
    val airDate = if (isMovie) detail?.releaseDate else episodeRow?.airDate
    val runtime = if (isMovie) detail?.runtime else episodeRow?.runtimeMinutes
    val rating = if (isMovie) detail?.voteAverage else episodeRow?.voteAverage
    val ratingCount = if (isMovie) detail?.voteCount else null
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
        reviewAuthor = review?.author?.trim()?.takeIf { it.isNotBlank() },
        reviewContent = review?.content
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.take(420),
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
        videos = videos
    )
}
