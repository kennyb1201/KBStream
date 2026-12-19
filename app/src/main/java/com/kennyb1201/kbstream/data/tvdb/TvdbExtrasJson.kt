package com.kennyb1201.kbstream.data.tvdb

import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON parsers for the extended TVDB record data (spec 2026-12-14, F7-F21).
 *
 * Every parser is tolerant: a missing or malformed field is an absent value,
 * never an exception. They never read or log a credential.
 */

internal fun parseTvdbSeriesExtras(
    data: JSONObject?,
    mediaType: String,
    fallbackId: Int = 0
): TvdbSeriesExtras? {
    val obj = data ?: return null
    val id = obj.optInt("id", 0).takeIf { it > 0 } ?: fallbackId
    val rating = obj.optString("score").trim().toDoubleOrNull()
        ?: obj.optDouble("score", Double.NaN).takeIf { !it.isNaN() }
    val statusRaw = obj.optJSONObject("status")?.optString("name")?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: obj.optString("status").trim().takeIf { it.isNotEmpty() && it != "null" }
    val year = obj.optInt("year", 0).takeIf { it > 0 }
        ?: obj.optString("year").trim().toIntOrNull()?.takeIf { it > 0 }
    val firstAired = obj.optString("firstAired").trim().takeIf { it.isNotEmpty() }
        ?: obj.optString("first_release_date").trim().takeIf { it.isNotEmpty() }
        ?: obj.optJSONObject("first_release")?.optString("date")?.trim()?.takeIf { it.isNotEmpty() }
        ?: year?.let { "$it" }

    return TvdbSeriesExtras(
        tvdbId = id,
        mediaType = mediaType,
        name = obj.optString("name").trim().takeIf { it.isNotEmpty() },
        overview = obj.optString("overview").trim().takeIf { it.isNotEmpty() },
        score = rating,
        status = statusRaw,
        firstAired = firstAired,
        lastAired = obj.optString("lastAired").trim().takeIf { it.isNotEmpty() },
        nextAired = obj.optString("nextAired").trim().takeIf { it.isNotEmpty() },
        originalCountry = obj.optString("originalCountry").trim().takeIf { it.isNotEmpty() },
        originalLanguage = obj.optString("originalLanguage").trim().takeIf { it.isNotEmpty() },
        year = year,
        runtime = obj.optInt("runtime", 0).takeIf { it > 0 },
        aliases = parseTvdbAliases(obj.optJSONArray("aliases")),
        genres = parseTvdbNames(obj.optJSONArray("genres")),
        tags = parseTvdbTagNames(obj.optJSONArray("tags")),
        networks = parseTvdbCompanies(obj, "network"),
        studios = parseTvdbCompanies(obj, "studio") + parseTvdbCompanies(obj, "production"),
        contentRatings = parseTvdbContentRatings(obj.optJSONArray("contentRatings")),
        trailers = parseTvdbTrailers(obj.optJSONArray("trailers")),
        characters = parseTvdbCharacters(obj.optJSONArray("characters")),
        seasonImages = parseTvdbSeasonImages(obj.optJSONArray("seasons")),
        seasonIds = parseTvdbSeasonIds(obj.optJSONArray("seasons")),
        translations = parseTvdbTranslations(obj.optJSONObject("translations")),
        remoteTmdbId = parseTvdbRemoteTmdb(obj.optJSONArray("remoteIds")),
        remoteImdbId = parseTvdbRemoteImdb(obj.optJSONArray("remoteIds")),
        artworks = parseTvdbArtworks(obj)
    )
}

internal fun parseTvdbEpisodeExtras(data: JSONObject?): TvdbEpisodeExtras? {
    val obj = data ?: return null
    val crews = obj.optJSONArray("crews") ?: obj.optJSONArray("crew")
    val crewNames = ArrayList<String>()
    val directors = ArrayList<String>()
    if (crews != null) {
        for (index in 0 until crews.length()) {
            val row = crews.optJSONObject(index) ?: continue
            val name = row.optString("name").trim().ifEmpty {
                row.optString("personName").trim()
            }
            if (name.isNotEmpty()) {
                crewNames += name
                val job = row.optString("job").ifEmpty { row.optString("type") }
                if (job.contains("director", ignoreCase = true)) directors += name
            }
        }
    }
    return TvdbEpisodeExtras(
        finaleType = obj.optString("finaleType").trim().takeIf { it.isNotEmpty() },
        characters = parseTvdbCharacters(obj.optJSONArray("characters")),
        crewNames = crewNames.distinct(),
        directors = directors.distinct(),
        contentRatings = parseTvdbContentRatings(obj.optJSONArray("contentRatings")),
        translations = parseTvdbTranslations(obj.optJSONObject("translations"))
    )
}

internal fun parseTvdbList(data: JSONObject?): TvdbListData? {
    val obj = data ?: return null
    val id = obj.optInt("id", 0)
    val name = obj.optString("name").trim()
    if (id <= 0 || name.isEmpty()) return null
    val rows = obj.optJSONArray("entities")
        ?: obj.optJSONArray("records")
        ?: obj.optJSONArray("items")
    val entries = ArrayList<TvdbListEntry>()
    if (rows != null) {
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val seriesId = row.optInt("seriesId", 0).takeIf { it > 0 }
            val movieId = row.optInt("movieId", 0).takeIf { it > 0 }
            val typeHint = row.optString("recordType").ifEmpty { row.optString("entityType") }
                .ifEmpty { row.optString("type") }
            val idRaw = row.optInt("id", 0).takeIf { it > 0 }
            val (entityId, mediaType) = when {
                seriesId != null -> seriesId to "series"
                movieId != null -> movieId to "movie"
                typeHint.equals("movie", ignoreCase = true) && idRaw != null -> idRaw to "movie"
                typeHint.equals("series", ignoreCase = true) && idRaw != null -> idRaw to "series"
                idRaw != null -> idRaw to "series"
                else -> continue
            }
            entries += TvdbListEntry(
                tvdbId = entityId,
                mediaType = mediaType,
                name = row.optString("name").trim().takeIf { it.isNotEmpty() },
                order = row.optInt("order", index)
            )
        }
    }
    return TvdbListData(
        id = id,
        name = name,
        overview = obj.optString("overview").trim().takeIf { it.isNotEmpty() },
        entries = entries.sortedBy { it.order }
    )
}

private fun parseTvdbAliases(rows: JSONArray?): List<TvdbAlias> {
    if (rows == null) return emptyList()
    val out = ArrayList<TvdbAlias>(rows.length())
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val name = row.optString("name").trim()
        if (name.isEmpty()) continue
        out += TvdbAlias(
            name = name,
            language = row.optString("language").trim().takeIf { it.isNotEmpty() }
        )
    }
    return out.distinctBy { it.name.lowercase() }
}

private fun parseTvdbNames(rows: JSONArray?): List<String> {
    if (rows == null) return emptyList()
    val out = ArrayList<String>(rows.length())
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val name = row.optString("name").trim()
        if (name.isNotEmpty()) out += name
    }
    return out.distinct()
}

private fun parseTvdbTagNames(rows: JSONArray?): List<String> {
    if (rows == null) return emptyList()
    val out = ArrayList<String>(rows.length())
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val name = row.optString("name").trim().ifEmpty {
            row.optString("tagName").trim()
        }
        if (name.isNotEmpty()) out += name
    }
    return out.distinct()
}

private fun parseTvdbCompanies(obj: JSONObject, bucket: String): List<String> {
    val out = ArrayList<String>()
    val companies = obj.optJSONObject("companies")
    parseCompanyArray(companies?.optJSONArray(bucket), out)
    parseCompanyArray(obj.optJSONArray(bucket), out)
    if (bucket == "network") {
        obj.optJSONObject("latestNetwork")?.optString("name")?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { out += it }
        obj.optJSONObject("originalNetwork")?.optString("name")?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { out += it }
    }
    return out.distinct()
}

private fun parseCompanyArray(rows: JSONArray?, out: MutableList<String>) {
    if (rows == null) return
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val name = row.optString("name").trim()
        if (name.isNotEmpty()) out += name
    }
}

private fun parseTvdbContentRatings(rows: JSONArray?): List<TvdbContentRating> {
    if (rows == null) return emptyList()
    val out = ArrayList<TvdbContentRating>(rows.length())
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val rating = row.optString("name").trim().ifEmpty {
            row.optString("fullName").trim()
        }
        val country = row.optString("country").trim()
        if (rating.isEmpty()) continue
        out += TvdbContentRating(
            country = country,
            rating = rating,
            contentType = row.optString("contentType").trim().takeIf { it.isNotEmpty() }
        )
    }
    return out
}

private fun parseTvdbTrailers(rows: JSONArray?): List<TvdbTrailerLink> {
    if (rows == null) return emptyList()
    val out = ArrayList<TvdbTrailerLink>(rows.length())
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val url = row.optString("url").trim()
        if (url.isEmpty()) continue
        out += TvdbTrailerLink(
            name = row.optString("name").trim().takeIf { it.isNotEmpty() } ?: "Trailer",
            url = url,
            language = row.optString("language").trim().takeIf { it.isNotEmpty() },
            runtime = row.optInt("runtime", 0).takeIf { it > 0 }
        )
    }
    return out
}

private fun parseTvdbCharacters(rows: JSONArray?): List<TvdbCharacterCredit> {
    if (rows == null) return emptyList()
    val out = ArrayList<TvdbCharacterCredit>(rows.length())
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val person = row.optString("personName").trim().ifEmpty {
            row.optString("name").trim()
        }
        if (person.isEmpty()) continue
        out += TvdbCharacterCredit(
            name = row.optString("name").trim(),
            personName = person,
            peopleType = row.optString("peopleType").trim().takeIf { it.isNotEmpty() },
            image = row.optString("personImgURL").trim().ifEmpty {
                row.optString("image").trim()
            }.takeIf { it.isNotEmpty() },
            peopleId = row.optInt("peopleId", 0).takeIf { it > 0 }
        )
    }
    return out
}

private fun parseTvdbSeasonImages(rows: JSONArray?): Map<Int, String> {
    if (rows == null) return emptyMap()
    val out = LinkedHashMap<Int, String>()
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val number = row.optInt("number", -1)
        val image = row.optString("image").trim()
        if (number >= 0 && image.isNotEmpty()) out.putIfAbsent(number, image)
    }
    return out
}

private fun parseTvdbSeasonIds(rows: JSONArray?): Map<Int, Int> {
    if (rows == null) return emptyMap()
    val out = LinkedHashMap<Int, Int>()
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val number = row.optInt("number", -1)
        val id = row.optInt("id", 0)
        if (number >= 0 && id > 0) out.putIfAbsent(number, id)
    }
    return out
}

private fun parseTvdbTranslations(obj: JSONObject?): List<TvdbTranslation> {
    if (obj == null) return emptyList()
    val names = HashMap<String, String>()
    val overviews = HashMap<String, String>()
    fun read(field: String, target: MutableMap<String, String>) {
        val rows = obj.optJSONArray(field) ?: return
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val lang = row.optString("language").trim()
            if (lang.isEmpty()) continue
            val value = row.optString("name").trim().ifEmpty { row.optString("overview").trim() }
            if (value.isNotEmpty()) target.putIfAbsent(lang, value)
        }
    }
    read("nameTranslations", names)
    // overviewTranslations rows carry their text in `overview` (not `name`).
    val rowOverviews = obj.optJSONArray("overviewTranslations")
    if (rowOverviews != null) {
        for (index in 0 until rowOverviews.length()) {
            val row = rowOverviews.optJSONObject(index) ?: continue
            val lang = row.optString("language").trim()
            if (lang.isEmpty()) continue
            val value = row.optString("overview").trim()
            if (value.isNotEmpty()) overviews.putIfAbsent(lang, value)
        }
    }
    val languages = LinkedHashSet<String>().apply {
        addAll(names.keys)
        addAll(overviews.keys)
    }
    return languages.map { lang ->
        TvdbTranslation(language = lang, name = names[lang], overview = overviews[lang])
    }
}

private fun parseTvdbRemoteTmdb(rows: JSONArray?): Int? {
    if (rows == null) return null
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val source = row.optString("sourceName").trim().lowercase()
        if ("moviedb" in source || source == "tmdb") {
            row.optString("id").trim().toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        }
    }
    return null
}

private fun parseTvdbRemoteImdb(rows: JSONArray?): String? {
    if (rows == null) return null
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val source = row.optString("sourceName").trim().lowercase()
        if (source == "imdb") {
            row.optString("id").trim().takeIf { it.startsWith("tt") }?.let { return it }
        }
    }
    return null
}
