package com.kennyb1201.kbstream.data.tvdb

import org.json.JSONArray
import org.json.JSONObject

/** JSON codecs for TVDB artwork gap-fill (spec 2026-12-14, F4). */

private fun readSeasonId(row: JSONObject): Int? {
    val direct = row.optInt("seasonId", 0)
    if (direct > 0) return direct
    return row.optString("seasonId").trim().toIntOrNull()?.takeIf { it > 0 }
}

private fun readSeasonNumber(row: JSONObject): Int? {
    for (key in listOf("seasonNumber", "season")) {
        if (!row.has(key)) continue
        val direct = row.optInt(key, -1)
        if (direct >= 0) return direct
        val parsed = row.optString(key).trim().toIntOrNull()
        if (parsed != null && parsed >= 0) return parsed
    }
    return null
}

/** Parses the `data` object of `GET /series/{id}/artworks`. Never throws. */
internal fun parseTvdbArtworks(data: JSONObject?): List<TvdbArtwork> {
    val rows = data?.optJSONArray("artworks") ?: return emptyList()
    val out = ArrayList<TvdbArtwork>(rows.length())
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val image = row.optString("image").trim()
        if (image.isEmpty()) continue
        out += TvdbArtwork(
            image = image,
            thumbnail = row.optString("thumbnail").trim().takeIf { it.isNotEmpty() },
            language = row.optString("language").trim().takeIf { it.isNotEmpty() },
            type = row.optInt("type", 0),
            score = row.optInt("score", 0),
            includesText = if (row.has("includesText")) row.optBoolean("includesText") else null,
            seasonId = readSeasonId(row),
            seasonNumber = readSeasonNumber(row)
        )
    }
    return out
}

internal fun encodeTvdbArtworks(artworks: List<TvdbArtwork>): String {
    val rows = JSONArray()
    artworks.forEach { art ->
        rows.put(
            JSONObject()
                .put("image", art.image)
                .put("thumbnail", art.thumbnail ?: "")
                .put("language", art.language ?: "")
                .put("type", art.type)
                .put("score", art.score)
                .put("includesText", art.includesText ?: false)
                .put("seasonId", art.seasonId ?: 0)
                .put("seasonNumber", art.seasonNumber ?: -1)
        )
    }
    return JSONObject().put("artworks", rows).toString()
}

internal fun decodeTvdbArtworks(raw: String?): List<TvdbArtwork>? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    return runCatching {
        val rows = JSONObject(text).optJSONArray("artworks") ?: return null
        val out = ArrayList<TvdbArtwork>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val image = row.optString("image").trim()
            if (image.isEmpty()) continue
            out += TvdbArtwork(
                image = image,
                thumbnail = row.optString("thumbnail").trim().takeIf { it.isNotEmpty() },
                language = row.optString("language").trim().takeIf { it.isNotEmpty() },
                type = row.optInt("type", 0),
                score = row.optInt("score", 0),
                includesText = if (row.has("includesText")) row.optBoolean("includesText") else null,
                seasonId = readSeasonId(row),
                seasonNumber = readSeasonNumber(row)
            )
        }
        out
    }.getOrNull()
}

/** The compact row form [TvdbOrderStore] keeps TVDB episode gap data in. */
internal fun encodeTvdbEpisodeRecords(records: List<TvdbEpisodeRecord>): String {
    val rows = JSONArray()
    records.forEach { record ->
        rows.put(
            JSONArray().apply {
                put(record.season)
                put(record.number)
                put(record.name ?: "")
                put(record.airDate ?: "")
                put(record.runtimeMinutes ?: 0)
                put(record.overview ?: "")
                put(record.image ?: "")
                put(record.id ?: 0)
                put(record.finaleType ?: "")
            }
        )
    }
    return JSONObject().put("episodes", rows).toString()
}

internal fun decodeTvdbEpisodeRecords(raw: String?): List<TvdbEpisodeRecord>? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    return runCatching {
        val rows = JSONObject(text).optJSONArray("episodes") ?: return null
        val out = ArrayList<TvdbEpisodeRecord>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.optJSONArray(index) ?: continue
            if (row.length() < 7) continue
            val season = row.optInt(0, -1)
            val number = row.optInt(1, 0)
            if (season < 0 || number <= 0) continue
            out += TvdbEpisodeRecord(
                season = season,
                number = number,
                name = row.optString(2).takeIf { it.isNotBlank() },
                airDate = row.optString(3).takeIf { it.isNotBlank() },
                runtimeMinutes = row.optInt(4, 0).takeIf { it > 0 },
                overview = row.optString(5).takeIf { it.isNotBlank() },
                image = row.optString(6).takeIf { it.isNotBlank() },
                id = row.optInt(7, 0).takeIf { it > 0 },
                finaleType = row.optString(8).takeIf { it.isNotBlank() }
            )
        }
        out
    }.getOrNull()
}
