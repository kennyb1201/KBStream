package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Batch E (guide instant-load spec 2026-12-19): the persisted first-paint grid
 * window.
 *
 * The last painted grid window is stored as channel rows, their cells (rebuilt
 * from those rows at the saved window), and the now-line anchor. On entry it is
 * painted immediately if the key still matches - profile + group + hour bucket +
 * lineup/guide revision - and the normal repository path revalidates behind it
 * and swaps rows in place. It is a PAINT ACCELERATOR ONLY: focus landing,
 * preview and play keep acting on live playlist rows, never on cached cells.
 *
 * The key fields are all stored in the snapshot so a mismatch (a changed
 * playlist/guide/profile, or a later hour) discards the cache instead of
 * painting wrong or dead rows.
 */
internal data class GuideGridPaintKey(
    val profileId: String,
    val group: String,
    val hourBucketStartUtcMillis: Long,
    val lineupRevision: String,
    val guideRevision: String,
)

internal data class GuideGridPaintSnapshot(
    val key: GuideGridPaintKey,
    val windowStartUtcMillis: Long,
    val windowEndUtcMillis: Long,
    /** The clock anchor the grid's now-line was painted at. */
    val nowAnchorUtcMillis: Long,
    /** Playlist channel id -> painted programs for the saved window. */
    val programsByChannel: Map<String, List<GridProgram>>,
) {
    fun isUsableFor(
        currentKey: GuideGridPaintKey,
        currentWindowStartUtcMillis: Long,
        currentWindowEndUtcMillis: Long,
    ): Boolean = key == currentKey &&
        windowStartUtcMillis == currentWindowStartUtcMillis &&
        windowEndUtcMillis == currentWindowEndUtcMillis
}

internal object GuideGridPaintCacheRules {
    const val FILE_NAME = "guide_grid_paint_cache.json"
    const val VERSION = 1

    /** The hour bucket the grid opens on; hour rollover changes this. */
    fun hourBucketStart(nowUtcMillis: Long): Long =
        GridWindow.opening(nowUtcMillis).startUtcMillis

    /**
     * Durable guide inputs for the persisted paint key. The in-process
     * [com.kennyb1201.kbstream.data.iptv.GuideRevision.total] counter restarts
     * on a cold process and must not invalidate a persisted window.
     */
    fun durableGuideRevision(epgUpdatedAt: Long, stamps: Map<String, String>): String =
        epgUpdatedAt.toString() + "|" +
            stamps.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }

    fun key(
        profileId: String,
        group: String,
        windowStartUtcMillis: Long,
        lineupRevision: String,
        guideRevision: String,
    ): GuideGridPaintKey = GuideGridPaintKey(
        profileId = profileId,
        group = group.trim().ifEmpty { GRID_GROUP_ALL },
        hourBucketStartUtcMillis = windowStartUtcMillis,
        lineupRevision = lineupRevision,
        guideRevision = guideRevision,
    )

    /**
     * Whether a persisted snapshot may paint for the current entry. A key or
     * window mismatch is a discard, never a repaint.
     */
    fun usable(
        snapshot: GuideGridPaintSnapshot?,
        currentKey: GuideGridPaintKey,
        currentWindowStartUtcMillis: Long,
        currentWindowEndUtcMillis: Long,
    ): Boolean = snapshot?.isUsableFor(
        currentKey = currentKey,
        currentWindowStartUtcMillis = currentWindowStartUtcMillis,
        currentWindowEndUtcMillis = currentWindowEndUtcMillis,
    ) == true
}

internal class GuideGridPaintCache(private val file: File) {

    fun load(): GuideGridPaintSnapshot? {
        if (!file.isFile) return null
        return runCatching {
            val root = JSONObject(file.readText())
            if (root.optInt("version", 0) != GuideGridPaintCacheRules.VERSION) return null
            val keyObject = root.optJSONObject("key") ?: return null
            val key = GuideGridPaintKey(
                profileId = keyObject.optString("profileId"),
                group = keyObject.optString("group"),
                hourBucketStartUtcMillis = keyObject.optLong("hourBucketStartUtcMillis"),
                lineupRevision = keyObject.optString("lineupRevision"),
                guideRevision = keyObject.optString("guideRevision"),
            )
            val rowsObject = root.optJSONObject("rows") ?: JSONObject()
            val rows = HashMap<String, List<GridProgram>>(rowsObject.length())
            val channelIds = rowsObject.keys()
            while (channelIds.hasNext()) {
                val channelId = channelIds.next()
                val array = rowsObject.optJSONArray(channelId) ?: continue
                val programs = ArrayList<GridProgram>(array.length())
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val start = item.optLong("startUtcMillis")
                    val end = item.optLong("endUtcMillis")
                    if (end <= start) continue
                    programs += GridProgram(
                        channelKey = item.optString("channelKey", channelId),
                        title = item.optString("title"),
                        description = item.optStringOrNull("description"),
                        startUtcMillis = start,
                        endUtcMillis = end,
                        category = item.optStringOrNull("category"),
                    )
                }
                if (programs.isNotEmpty()) rows[channelId] = programs
            }
            if (rows.isEmpty()) return null
            GuideGridPaintSnapshot(
                key = key,
                windowStartUtcMillis = root.optLong("windowStartUtcMillis"),
                windowEndUtcMillis = root.optLong("windowEndUtcMillis"),
                nowAnchorUtcMillis = root.optLong("nowAnchorUtcMillis"),
                programsByChannel = rows,
            )
        }.getOrNull()
    }

    fun save(snapshot: GuideGridPaintSnapshot) {
        val root = JSONObject()
        root.put("version", GuideGridPaintCacheRules.VERSION)
        root.put(
            "key",
            JSONObject()
                .put("profileId", snapshot.key.profileId)
                .put("group", snapshot.key.group)
                .put("hourBucketStartUtcMillis", snapshot.key.hourBucketStartUtcMillis)
                .put("lineupRevision", snapshot.key.lineupRevision)
                .put("guideRevision", snapshot.key.guideRevision)
        )
        root.put("windowStartUtcMillis", snapshot.windowStartUtcMillis)
        root.put("windowEndUtcMillis", snapshot.windowEndUtcMillis)
        root.put("nowAnchorUtcMillis", snapshot.nowAnchorUtcMillis)
        val rowsObject = JSONObject()
        snapshot.programsByChannel.forEach { (channelId, programs) ->
            val array = JSONArray()
            programs.forEach { program ->
                array.put(
                    JSONObject()
                        .put("channelKey", program.channelKey)
                        .put("title", program.title)
                        .put("description", program.description ?: JSONObject.NULL)
                        .put("startUtcMillis", program.startUtcMillis)
                        .put("endUtcMillis", program.endUtcMillis)
                        .put("category", program.category ?: JSONObject.NULL)
                )
            }
            rowsObject.put(channelId, array)
        }
        root.put("rows", rowsObject)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(root.toString())
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    fun clear() {
        runCatching { file.delete() }
        runCatching { File(file.parentFile, "${file.name}.tmp").delete() }
    }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }
}
