package com.kennyb1201.kbstream.ui.player

import android.util.Log
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.addon.StreamBehaviorHints
import com.kennyb1201.kbstream.data.addon.StreamDrm
import com.kennyb1201.kbstream.data.addon.StreamProxyHeaders
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.domain.streamengine.StreamKey
import com.kennyb1201.kbstream.domain.streamengine.StreamKeyOrdinals
import java.util.IdentityHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * The ranked source list a session was launched with, shared by both engines.
 *
 * The launch extras carry the whole list as `sources_json` (see the player
 * intent in MainActivity), so the SOURCES picker can offer the same rows - the
 * same labels, the same badge chips, the same "which one is playing" mark -
 * and a source switch means the same thing whichever engine is on screen.
 * Reading that payload in one place is what keeps the two pickers identical.
 */

/**
 * The label the SOURCES picker and the settings panel show for one stream.
 *
 * Named rather than sharing the main player's own `Stream.displayLabel`, which
 * is file-private to that activity; the two must produce the same string, and
 * the shape below is that one verbatim.
 */
internal fun currentSourceFallback(): String {
    val context = AppLanguage.configuredContext() ?: return "Current source"
    return AppLanguage.localizedContext(context).getString(R.string.player_current_source)
}

internal fun Stream.sourceLabel(): String = listOfNotNull(
    name?.let { Redaction.label(it) },
    title?.let { Redaction.label(it) },
    description?.let { Redaction.label(it) }
).filter { it.isNotBlank() && it != Redaction.MASK }
    .distinct()
    .joinToString(" • ")
    .ifBlank { currentSourceFallback() }

/**
 * The file name this stream is named by, as the episode-scheme detector reads
 * it (see [com.kennyb1201.kbstream.data.player.EpisodeScheme.detect]).
 *
 * The addon's `title` is the release name ("Paw Patrol S01E01E02 1080p"), the
 * `name` is usually the addon's own, and `description` sometimes carries the
 * name again - all three are candidates, joined so one string holds every
 * signal the row has. The URL's last path segment is the fallback for a source
 * launched with only a URL and no addon row: a direct link usually ends in the
 * file name. A magnet's segment holds no `S<season>E<episode>` shape, so it
 * cannot match anything.
 *
 * Null when nothing was named at all, which the detector reads as "no filename
 * signal" rather than as an empty name to search.
 */
internal fun Stream.detectionFileName(): String? {
    val named = listOfNotNull(name, title, description)
        .map { it.trim() }
        .filter { it.isNotBlank() }
    val fromUrl = url
        ?.substringAfterLast('/')
        ?.substringBefore('?')
        ?.takeIf { it.isNotBlank() }
    return (named + listOfNotNull(fromUrl)).joinToString(" ").ifBlank { null }
}

/**
 * The stream to fall back to when a caller launched the player with only a
 * `stream_url` (or with a list that does not contain it): the session must
 * always have at least the source it is playing, so the picker can mark it.
 */
internal fun currentSourceStream(
    url: String,
    audioUrl: String?,
    label: String? = null
): Stream = Stream(
    name = label?.let { Redaction.label(it) }?.takeIf { it.isNotBlank() } ?: currentSourceFallback(),
    title = null,
    url = url,
    audioUrl = audioUrl
)

/**
 * SourcePicker Batch I2: serializes the launch's source list off Main.
 *
 * The writer used to build the whole JSON array inside the intent builder on
 * the composition thread; a busy title's hundreds of rows froze a frame before
 * playback started. MainActivity now calls this on Dispatchers.Default and
 * puts the string into the launch payload map.
 */
internal fun sourcesJsonForLaunch(
    sources: List<Stream>,
    sourceAddons: List<String?>
): String {
    val sourcesArray = JSONArray()
    sources.forEachIndexed { index, stream ->
        val addonName = stream.addonName
            ?: sourceAddons.getOrNull(index)?.takeIf { it.isNotBlank() }
        val obj = JSONObject().apply {
            put("name", stream.name)
            put("title", stream.title)
            put("description", stream.description)
            put("url", stream.url)
            put("audioUrl", stream.audioUrl)
            put("infoHash", stream.infoHash)
            put("fileIdx", stream.fileIdx)
            addonName?.let {
                put("addon", it)
                put(
                    "addonKey",
                    stream.addonKey ?: StreamKey.addonIdentity(it)
                )
            }
            stream.addonKey?.let { put("addonKey", it) }
            stream.sourceKey?.let { put("sourceKey", it) }
            stream.headers?.takeIf { it.isNotEmpty() }?.let { headers ->
                put("headers", JSONObject(headers as Map<*, *>))
            }
            stream.bingeGroup?.let { put("bingeGroup", it) }
            stream.behaviorHints?.filename
                ?.takeIf { it.isNotBlank() }
                ?.let { put("filename", it) }
            stream.externalUrl?.takeIf { it.isNotBlank() }?.let { put("externalUrl", it) }
            stream.ytId?.takeIf { it.isNotBlank() }?.let { put("ytId", it) }
            stream.drm?.let { drm ->
                put("drm", JSONObject().apply {
                    drm.type?.let { put("type", it) }
                    drm.licenseUrl?.let { put("licenseUrl", it) }
                    drm.headers?.let { put("headers", JSONObject(it as Map<*, *>)) }
                })
            }
            stream.behaviorHints?.let { hints ->
                val hintsObj = JSONObject().apply {
                    hints.bingeGroup?.let { put("bingeGroup", it) }
                    hints.notWebReady?.let { put("notWebReady", it) }
                    hints.filename?.let { put("filename", it) }
                    hints.videoSize?.let { put("videoSize", it) }
                    hints.proxyHeaders?.let { proxy ->
                        put("proxyHeaders", JSONObject().apply {
                            proxy.request?.let {
                                put("request", JSONObject(it as Map<*, *>))
                            }
                            proxy.response?.let {
                                put("response", JSONObject(it as Map<*, *>))
                            }
                        })
                    }
                }
                put("behaviorHints", hintsObj)
            }
            if (stream.badges.isNotEmpty()) {
                val badgesArray = JSONArray()
                stream.badges.forEach { badge ->
                    badgesArray.put(
                        JSONObject().apply {
                            put("name", badge.name)
                            put("imageURL", badge.imageURL)
                            put("tagColor", badge.tagColor)
                            put("tagStyle", badge.tagStyle)
                            put("textColor", badge.textColor)
                            put("borderColor", badge.borderColor)
                            put("proven", badge.proven)
                        }
                    )
                }
                put("badges", badgesArray)
            }
        }
        sourcesArray.put(obj)
    }
    return sourcesArray.toString()
}

/**
 * Parses the `sources_json` extra into the ranked stream list.
 *
 * Batch A1: blank-URL rows are kept. A cached TorBox row has an infoHash and
 * no URL, and filtering it here is what removed it from the in-player picker
 * and from the engines' hash-switch path. Add-on attribution also travels on
 * each row (not a parallel array), and the legacy `source_addons` array is used
 * only at parse time for a payload written before this change, before any row
 * can be dropped.
 *
 * A blank or malformed payload yields an empty list rather than an exception:
 * the session still has the stream it was launched with, and [withCurrentSource]
 * puts that one back at the front.
 */
internal fun parseSourcesJson(
    raw: String?,
    legacyAddonsRaw: String? = null
): List<Stream> {
    if (raw.isNullOrBlank()) return emptyList()
    val legacyAddonsAll = parseSourceAddonsJson(legacyAddonsRaw)
    return try {
        val arr = JSONArray(raw)
        // A legacy parallel array is safe to consult only while its length
        // still matches the row array; after any row was dropped it is a
        // shifted list, and zipping it by index would hand a survivor another
        // row's add-on. New payloads embed attribution on each row.
        val legacyAddons = if (legacyAddonsAll.size == arr.length()) legacyAddonsAll else emptyList()
        val parsed = (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            obj.toStream().let { stream ->
                val withAddon = if (stream.addonName == null) {
                    legacyAddons.getOrNull(i)?.let { stream.copy(addonName = it) } ?: stream
                } else {
                    stream
                }
                // SourcePicker Batch D6: a cloud reference is never a player
                // source URL; pressing it resolves the link first.
                if (com.kennyb1201.kbstream.data.debrid.TorBoxCloudPicker.isCloudRow(withAddon)) {
                    withAddon.copy(url = null)
                } else {
                    withAddon
                }
            }
        }
        // Assign keys only where the payload did not already carry one. Batch
        // B2: seed the ordinal allocator from pre-keyed rows so an unkeyed twin
        // cannot mint the same `#0` key that is already in the list.
        val ordinals = StreamKeyOrdinals(
            parsed.filter { !it.sourceKey.isNullOrBlank() }
        )
        parsed.map { stream ->
            if (!stream.sourceKey.isNullOrBlank()) {
                stream
            } else {
                val addonKey = stream.addonKey ?: stream.addonName
                stream.copy(sourceKey = ordinals.next(stream, addonKey))
            }
        }
    } catch (e: Exception) {
        Log.w("PLAYER_SOURCES", "Failed to parse sources_json", e)
        emptyList()
    }
}

/**
 * The parsed list with the playing stream guaranteed to be on it.
 *
 * Sits at the front, where it landed when the list was ranked, when the payload
 * did not carry it - e.g. a session launched with a bare `stream_url`, or one
 * whose stream was resolved after the list was built.
 */
internal fun List<Stream>.withCurrentSource(current: Stream): List<Stream> =
    if (any { it.url == current.url }) this else listOf(current) + this

/**
 * Resolves the session's playing-row index: the carried index wins when it
 * still names the playing row, so duplicate URLs do not move it; URL matching
 * is only the sanity fallback when the index is missing or stale.
 */
internal fun restoredSourceIndex(
    sources: List<Stream>,
    restoredIndex: Int,
    currentUrl: String,
    currentAudioUrl: String?
): Int {
    if (restoredIndex in sources.indices) {
        val row = sources[restoredIndex]
        if (row.url == currentUrl && row.audioUrl == currentAudioUrl) return restoredIndex
    }
    val exact = sources.indexOfFirst {
        it.url == currentUrl && it.audioUrl == currentAudioUrl
    }
    if (exact >= 0) return exact
    return sources.indexOfFirst { it.url == currentUrl }
}

/**
 * The `source_addons` extra: each source's addon name, in the same order as
 * `sources_json`.
 *
 * The parallel array the in-session demotion needs (see
 * [SourceAddonSession]): the players advance over `sources: List<Stream>`, but
 * which addon each candidate came from is known only where the list was built.
 * `JSONObject.NULL` (rather than an empty string) marks an entry the writer did
 * not know, so a missing name and a blank name are both read back as null.
 */
internal fun sourceAddonsJson(addons: List<String?>): String {
    val arr = JSONArray()
    addons.forEach { name ->
        if (name.isNullOrBlank()) arr.put(JSONObject.NULL) else arr.put(name)
    }
    return arr.toString()
}

/**
 * Parses the `source_addons` extra into a list parallel to `sources_json`.
 *
 * Absent, blank or malformed payloads yield an empty list rather than an
 * exception: missing names degrade to "unknown addon", which is never skipped
 * and never demoted. Length is preserved so index `i` here lines up with index
 * `i` of [parseSourcesJson].
 */
internal fun parseSourceAddonsJson(raw: String?): List<String?> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            if (arr.isNull(i)) null else arr.optString(i).ifBlank { null }
        }
    } catch (e: Exception) {
        Log.w("PLAYER_SOURCES", "Failed to parse source_addons", e)
        emptyList()
    }
}

/**
 * The playback speed an engine handoff carries.
 *
 * Speed is profile-scoped (G1) and normally restores from AppPreferences;
 * this extra carries the exact session speed across an engine hand-off, so a
 * switch cannot land on a stale value. A launch without the extra restores the
 * profile's speed: the reader is a `takeIf { it > 0f }` fallback.
 */
internal const val EXTRA_PLAYBACK_SPEED = "playback_speed"

/**
 * The addon name for each stream in [streams].
 *
 * Batch A1: attribution travels with the row ([Stream.addonName]), so a
 * re-rank, a prepared-row substitution, a prepended current source or any
 * dropped row cannot shift another row's add-on. A row with no attribution
 * answers null - unknown, never skipped and never demoted.
 */
internal fun addonsFor(streams: List<Stream>): List<String?> =
    streams.map { it.addonName }

/**
 * [addonsFor]'s lookup as a function, for a caller that needs the add-on
 * *while* ordering the list rather than beside it.
 *
 * The stored per-row attribution is always the first answer; the keyed map is
 * only a fallback for a copied row that lost its metadata. No index-based
 * parallel array is consulted.
 */
internal fun addonLookup(parsed: List<Stream>): (Stream) -> String? {
    val byKey = HashMap<String, String?>()
    val byIdentity = IdentityHashMap<Stream, String?>()
    parsed.forEach { stream ->
        byIdentity[stream] = stream.addonName
        stream.sourceKey?.takeIf { it.isNotBlank() }?.let { key ->
            byKey.putIfAbsent(key, stream.addonName)
        }
    }
    return { stream ->
        stream.addonName
            ?: byIdentity[stream]
            ?: stream.sourceKey?.takeIf { it.isNotBlank() }?.let(byKey::get)
    }
}

/**
 * One row of the payload.
 *
 * `optString(key, "").ifBlank { null }` rather than a null fallback:
 * JSONObject's fallback parameter is @NonNull, so a null fallback makes Kotlin
 * infer a non-null result while a missing key / JSON null actually yields null.
 */
private fun JSONObject.toStream(): Stream {
    val legacyBinge = optString("bingeGroup", "").ifBlank { null }
    // The release name, carried since spec 2026-12-14 (F3) and kept top-level
    // for older payloads. Absent reads back as "no filename hint".
    val filename = optString("filename", "").ifBlank { null }
    val hintsObj = optJSONObject("behaviorHints")
    val legacyVideoSize = optLong("videoSize", -1L).takeIf { it >= 0L && has("videoSize") }
    val videoSizeValue = hintsObj?.let { obj ->
        obj.optLong("videoSize", -1L).takeIf { it >= 0L && obj.has("videoSize") }
    } ?: legacyVideoSize
    val proxyObj = hintsObj?.optJSONObject("proxyHeaders") ?: optJSONObject("proxyHeaders")
    val proxyHeaders = proxyObj?.let { obj ->
        StreamProxyHeaders(
            request = obj.optJSONObject("request")?.toStringMap(),
            response = obj.optJSONObject("response")?.toStringMap()
        )
    }
    val hints = StreamBehaviorHints(
        bingeGroup = hintsObj?.optString("bingeGroup", "")?.ifBlank { null } ?: legacyBinge,
        notWebReady = hintsObj?.let { obj ->
            if (obj.has("notWebReady") && !obj.isNull("notWebReady")) obj.optBoolean("notWebReady") else null
        },
        filename = hintsObj?.optString("filename", "")?.ifBlank { null } ?: filename,
        videoSize = videoSizeValue,
        proxyHeaders = proxyHeaders
    )
    val drmObj = optJSONObject("drm")
    val drm = drmObj?.let { obj ->
        StreamDrm(
            type = obj.optString("type", "").ifBlank { null },
            licenseUrl = obj.optString("licenseUrl", "").ifBlank { null },
            headers = obj.optJSONObject("headers")?.toStringMap()
        )
    }
    return Stream(
        name = optString("name", "").ifBlank { null },
        title = optString("title", "").ifBlank { null },
        description = optString("description", "").ifBlank { null },
        url = optString("url", "").ifBlank { null },
        audioUrl = optString("audioUrl", "").ifBlank { null },
        infoHash = optString("infoHash", "").ifBlank { null },
        // This source's own HTTP headers. Absent for every payload written before
        // the field existed, and absent is the empty map the player already treats
        // as "no headers" - so an older tree's extras still parse to what they did.
        headers = optJSONObject("headers")?.toStringMap(),
        fileIdx = optInt("fileIdx", -1).takeIf { it >= 0 },
        behaviorHints = if (
            hintsObj != null || hints.bingeGroup != null || hints.notWebReady != null ||
            hints.filename != null || hints.videoSize != null || hints.proxyHeaders != null
        ) {
            hints
        } else {
            null
        },
        drm = drm,
        // A2: link-only and DRM rows carry the whole row through the launch.
        externalUrl = optString("externalUrl", "").ifBlank { null },
        ytId = optString("ytId", "").ifBlank { null },
        // A1: attribution and stable identity travel ON the row.
        addonName = optString("addon", "").ifBlank { null }
            ?: optString("addonName", "").ifBlank { null },
        addonKey = optString("addonKey", "").ifBlank { null },
        sourceKey = optString("sourceKey", "").ifBlank { null },
        // The one badge parser (audit of the 2026-12-14 spec, item 5): this file
        // carried a copy of [parseStreamBadges] field for field, so a chip field
        // added to one would have been silently dropped by the other.
        badges = parseStreamBadges(optJSONArray("badges"))
    )
}

private fun JSONObject.toStringMap(): Map<String, String> =
    keys().asSequence().associateWith { key -> optString(key, "") }.takeIf { it.isNotEmpty() } ?: emptyMap()

/**
 * Parses the `cast_json` extra into the cast band's members.
 *
 * The same payload the main player renders ([PlayerCastMember], built by
 * MainActivity), read through one helper so both engines show the same people
 * in the same order. A blank or malformed payload yields an empty list - the
 * band then hides itself - rather than an exception.
 */
internal fun parseCastJson(raw: String?): List<PlayerCastMember> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            PlayerCastMember(
                id = obj.optInt("id", 0),
                name = obj.optString("name", ""),
                character = obj.optString("character", "").ifBlank { null },
                profilePath = obj.optString("profilePath", "").ifBlank { null },
                isGuest = obj.optBoolean("isGuest", false),
                entryRole = com.kennyb1201.kbstream.ui.actor.ActorEntryRole.entries
                    .firstOrNull {
                        it.name == obj.optString("entryRole", "").ifBlank { null }
                    }
                    ?: com.kennyb1201.kbstream.ui.actor.ActorEntryRole.CAST,
                entryCreditKey = obj.optString("entryCreditKey", "").ifBlank { null }
            )
        }.filter { it.name.isNotBlank() }
    } catch (e: Exception) {
        Log.w("PLAYER_CAST", "Failed to parse cast_json", e)
        emptyList()
    }
}

/**
 * The TMDB profile image URL for a cast member, tolerating a stored path
 * (`/abc.jpg`), a bare filename, or an already-absolute URL - the same three
 * shapes the main player's band accepts.
 */
internal fun PlayerCastMember.profileImageUrl(): String? = profilePath
    ?.trim()
    ?.takeIf { it.isNotBlank() }
    ?.let { path ->
        when {
            path.startsWith("http://") || path.startsWith("https://") -> path
            path.startsWith("/") -> "https://image.tmdb.org/t/p/w185$path"
            else -> "https://image.tmdb.org/t/p/w185/$path"
        }
    }
