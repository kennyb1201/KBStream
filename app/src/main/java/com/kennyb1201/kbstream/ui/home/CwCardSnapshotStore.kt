package com.kennyb1201.kbstream.ui.home

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A snapshot that is still fresh enough to paint (spec 2026-12-17, F2.3). */
internal data class CwServableSnapshot(
    val items: List<UpNextItem>,
    val ageMs: Long
)

/**
 * Persisted Continue Watching cards, one JSON file per profile, stale-served on
 * a cold start and replaced wholesale once the fresh legs answer.
 *
 * Fail-soft like CwWidgetStore: a missing file is no snapshot, an unreadable
 * one falls back to the `.bak`, and nothing here throws into a Home load. A
 * snapshot older than seven days is not served at all. Session-only fields
 * (streamUrl, playbackId, advanceProvisional) are never written.
 */
internal object CwCardSnapshotStore {

    private const val TAG = "CwCardSnapshotStore"
    const val MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L

    /** B2: format version written into every snapshot file. */
    const val SNAPSHOT_FORMAT_VERSION = 2
    const val VERSION_PREFS = "kbstream_cw_snapshot_version"
    const val VERSION_KEY = "cw_snapshot_seed_version"

    /**
     * B2: one-time invalidation on the first launch of this build. Old
     * snapshots predate the caught-up/ownership paint funnel and can hold
     * ghost pairs or another profile's cards, so they must never be served
     * again. Both stores are cleared and the version key is then stamped.
     */
    fun invalidateStaleSeedVersion(context: Context): Boolean =
        runCatching {
            val app = context.applicationContext
            val prefs = Prefs.file(app, VERSION_PREFS)
            if (prefs.getInt(VERSION_KEY, 0) >= SNAPSHOT_FORMAT_VERSION) {
                false
            } else {
                invalidateAll(app)
                LocalNextUpSnapshot.invalidateAll(app)
                prefs.edit().putInt(VERSION_KEY, SNAPSHOT_FORMAT_VERSION).apply()
                true
            }
        }.getOrDefault(false)

    private fun safeProfile(profileId: String): String =
        profileId.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "legacy" }

    fun file(context: Context, profileId: String): File =
        File(context.applicationContext.filesDir, "cw_cards_${safeProfile(profileId)}.json")

    private fun backupFile(context: Context, profileId: String): File =
        File(context.applicationContext.filesDir, "cw_cards_${safeProfile(profileId)}.bak")

    fun write(
        context: Context,
        profileId: String,
        items: List<UpNextItem>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (profileId.isBlank()) return
        if (items.isEmpty()) {
            invalidate(context, profileId)
            return
        }
        val target = file(context, profileId)
        val encoded = runCatching {
            JSONObject()
                .put("profile", profileId)
                .put("version", SNAPSHOT_FORMAT_VERSION)
                .put("written", nowMs)
                .put("items", encodeItems(items))
                .toString()
        }.getOrNull() ?: return
        runCatching {
            if (target.isFile) {
                runCatching { target.copyTo(backupFile(context, profileId), overwrite = true) }
            }
            val temp = File(target.parentFile, "${target.name}.tmp")
            temp.writeText(encoded)
            if (!temp.renameTo(target)) {
                target.writeText(encoded)
                temp.delete()
            }
        }.onFailure { Log.w(TAG, "could not write snapshot: ${it.javaClass.simpleName}") }
    }

    fun read(
        context: Context,
        profileId: String,
        nowMs: Long = System.currentTimeMillis()
    ): CwServableSnapshot? {
        if (profileId.isBlank()) return null
        val target = file(context, profileId)
        val primary = readFile(target, profileId)
        if (primary != null) {
            val age = (nowMs - primary.first).coerceAtLeast(0L)
            if (age < MAX_AGE_MS && primary.second.isNotEmpty()) {
                return CwServableSnapshot(primary.second, age)
            }
        }
        val backup = readFile(backupFile(context, profileId), profileId) ?: return null
        val age = (nowMs - backup.first).coerceAtLeast(0L)
        if (age >= MAX_AGE_MS || backup.second.isEmpty()) return null
        return CwServableSnapshot(backup.second, age)
    }

    fun invalidate(context: Context, profileId: String) {
        runCatching { file(context, profileId).delete() }
        runCatching { backupFile(context, profileId).delete() }
    }

    /** Drops every profile's cards after a tracker disconnect. */
    fun invalidateAll(context: Context) {
        runCatching {
            context.applicationContext.filesDir
                .listFiles()
                ?.filter { it.name.startsWith("cw_cards_") }
                ?.forEach { it.delete() }
        }
    }

    private fun readFile(file: File, profileId: String): Pair<Long, List<UpNextItem>>? {
        return try {
            if (!file.isFile) return null
            val root = JSONObject(file.readText())
            val storedProfile = root.optString("profile").trim()
            if (storedProfile != profileId) return null
            if (root.optInt("version", 0) != SNAPSHOT_FORMAT_VERSION) return null
            val written = root.optLong("written", 0L)
            val array = root.optJSONArray("items") ?: return null
            val items = ArrayList<UpNextItem>(array.length())
            for (i in 0 until array.length()) {
                val node = array.optJSONObject(i) ?: continue
                decodeItem(node)?.let { items += it }
            }
            written to items
        } catch (_: Exception) {
            null
        }
    }

    private fun encodeItems(items: List<UpNextItem>): JSONArray {
        val array = JSONArray()
        items.forEach { item ->
            val node = JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("poster", item.poster ?: "")
                .put("badge", item.badge.name)
                .put("showTitle", item.showTitle ?: "")
                .put("episodeTitle", item.episodeTitle ?: "")
                .put("episodeDescription", item.episodeDescription ?: "")
                .put("tmdbRating", item.tmdbRating ?: -1.0)
                .put("imdbRating", item.imdbRating ?: -1.0)
                .put("runtimeMinutes", item.runtimeMinutes ?: -1)
                .put("remainingMinutes", item.remainingMinutes ?: -1)
                .put("episodesRemaining", item.episodesRemaining ?: -1)
                .put("episodesWatched", item.episodesWatched ?: -1)
                .put("episodesTotal", item.episodesTotal ?: -1)
                .put("episodeThumbnail", item.episodeThumbnail ?: "")
                .put("backdrop", item.backdrop ?: "")
                .put("clearLogo", item.clearLogo ?: "")
                .put("airDateLabel", item.airDateLabel ?: "")
                .put("airDateFull", item.airDateFull ?: "")
                // Batch D: enum + ISO date; old files still decode via the
                // legacy airDateLabel/airDateFull fields above.
                .put("airDateLabelKind", item.airDateKind?.name ?: "")
                .put("airDateIso", item.airDateIso ?: "")
                .put("subtitle", item.subtitle ?: "")
                .put("progressPercent", item.progressPercent ?: -1.0)
                .put("parentId", item.parentId ?: "")
                .put("parentType", item.parentType ?: "")
                .put("season", item.season ?: -1)
                .put("episode", item.episode ?: -1)
                .put("episodeStreamId", item.episodeStreamId ?: "")
                .put("startPositionMs", item.startPositionMs)
                .put("resumePositionDerived", item.resumePositionDerived)
                .put("recencyTimestamp", item.recencyTimestamp)
                .put("historyRowId", item.historyRowId ?: "")
                .put("resumeSource", item.resumeSource.name)
                .put("isSeasonFinale", item.isSeasonFinale)
                .put("isSeriesFinale", item.isSeriesFinale)
                .put("tmdbId", item.tmdbId ?: -1)
            item.nextEpisodeAir?.let { air ->
                node.put(
                    "nextEpisodeAir",
                    JSONObject()
                        .put("seasonNumber", air.seasonNumber ?: -1)
                        .put("episodeNumber", air.episodeNumber ?: -1)
                        .put("airDate", air.airDate ?: "")
                        .put("name", air.name ?: "")
                )
            }
            array.put(node)
        }
        return array
    }

    private fun decodeItem(node: JSONObject): UpNextItem? {
        val id = node.optString("id").trim()
        if (id.isEmpty()) return null
        val badge = runCatching {
            UpNextBadge.valueOf(node.optString("badge"))
        }.getOrNull() ?: UpNextBadge.CONTINUE_WATCHING
        val source = runCatching {
            ResumeSource.valueOf(node.optString("resumeSource"))
        }.getOrNull() ?: ResumeSource.LOCAL
        val rating = node.optDouble("tmdbRating", -1.0).takeIf { !it.isNaN() && it >= 0.0 }
        val imdb = node.optDouble("imdbRating", -1.0).takeIf { !it.isNaN() && it >= 0.0 }
        val progress = node.optDouble("progressPercent", -1.0)
            .takeIf { !it.isNaN() && it >= 0.0 }?.toFloat()
        val air = node.optJSONObject("nextEpisodeAir")?.let { a ->
            TmdbEpisodeAirInfo(
                seasonNumber = a.optInt("seasonNumber", -1).takeIf { it >= 0 },
                episodeNumber = a.optInt("episodeNumber", -1).takeIf { it >= 0 },
                airDate = a.optString("airDate").trim().takeIf { it.isNotEmpty() },
                name = a.optString("name").trim().takeIf { it.isNotEmpty() }
            )
        }
        return UpNextItem(
            id = id,
            title = node.optString("title"),
            poster = node.optString("poster").trim().takeIf { it.isNotEmpty() },
            badge = badge,
            showTitle = node.optString("showTitle").trim().takeIf { it.isNotEmpty() },
            episodeTitle = node.optString("episodeTitle").trim().takeIf { it.isNotEmpty() },
            episodeDescription = node.optString("episodeDescription").trim().takeIf { it.isNotEmpty() },
            tmdbRating = rating,
            imdbRating = imdb,
            runtimeMinutes = node.optInt("runtimeMinutes", -1).takeIf { it >= 0 },
            remainingMinutes = node.optInt("remainingMinutes", -1).takeIf { it >= 0 },
            episodesRemaining = node.optInt("episodesRemaining", -1).takeIf { it >= 0 },
            episodesWatched = node.optInt("episodesWatched", -1).takeIf { it >= 0 },
            episodesTotal = node.optInt("episodesTotal", -1).takeIf { it >= 0 },
            episodeThumbnail = node.optString("episodeThumbnail").trim().takeIf { it.isNotEmpty() },
            backdrop = node.optString("backdrop").trim().takeIf { it.isNotEmpty() },
            clearLogo = node.optString("clearLogo").trim().takeIf { it.isNotEmpty() },
            airDateLabel = node.optString("airDateLabel").trim().takeIf { it.isNotEmpty() },
            airDateFull = node.optString("airDateFull").trim().takeIf { it.isNotEmpty() },
            airDateKind = node.optString("airDateLabelKind").trim().takeIf { it.isNotEmpty() }
                ?.let { raw -> AirDateLabelKind.entries.firstOrNull { it.name == raw } },
            airDateIso = node.optString("airDateIso").trim().takeIf { it.isNotEmpty() },
            subtitle = node.optString("subtitle").trim().takeIf { it.isNotEmpty() },
            progressPercent = progress,
            parentId = node.optString("parentId").trim().takeIf { it.isNotEmpty() },
            parentType = node.optString("parentType").trim().takeIf { it.isNotEmpty() },
            season = node.optInt("season", -1).takeIf { it >= 0 },
            episode = node.optInt("episode", -1).takeIf { it >= 0 },
            episodeStreamId = node.optString("episodeStreamId").trim().takeIf { it.isNotEmpty() },
            startPositionMs = node.optLong("startPositionMs", 0L).coerceAtLeast(0L),
            resumePositionDerived = node.optBoolean(
                "resumePositionDerived",
                source != ResumeSource.LOCAL && node.optLong("startPositionMs", 0L) > 0L
            ),
            recencyTimestamp = node.optLong("recencyTimestamp", 0L),
            historyRowId = node.optString("historyRowId").trim().takeIf { it.isNotEmpty() },
            resumeSource = source,
            isSeasonFinale = node.optBoolean("isSeasonFinale", false),
            isSeriesFinale = node.optBoolean("isSeriesFinale", false),
            nextEpisodeAir = air,
            tmdbId = node.optInt("tmdbId", -1).takeIf { it > 0 }
        )
    }
}
