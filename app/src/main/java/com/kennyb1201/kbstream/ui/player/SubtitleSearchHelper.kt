package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.net.Uri
import android.util.Log
import com.kennyb1201.kbstream.data.player.PlayerPanelData
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.settings.AppPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * One row in the in-player online subtitle search results.
 */
internal data class SubtitleSearchResult(
    val fileId: Long,
    val fileName: String,
    val language: String,
    val downloads: Int,
    val hearingImpaired: Boolean = false,
    val foreignPartsOnly: Boolean = false,
    val machineTranslated: Boolean = false,
    val aiTranslated: Boolean = false,
    val fps: Double? = null,
    val release: String? = null
)

/**
 * Everything OpenSubtitles needs to identify the title being searched.
 *
 * Manual search, auto-fetch, prefetch and the external handoff all carry this
 * one identity so the query is built in one place. IDs win over a title query,
 * and season/episode use the API's `season_number`/`episode_number` names.
 */
internal data class SubtitleSearchIdentity(
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val year: Int? = null,
    val type: String = ""
)

/**
 * Builds the search identity from the metadata each player already holds.
 * The panel carries the ids and the year; the parent intent carries the type.
 */
internal fun subtitleSearchIdentity(
    title: String,
    season: Int?,
    episode: Int?,
    parentId: String,
    parentType: String,
    panel: PlayerPanelData
): SubtitleSearchIdentity {
    val parent = parentType.trim().lowercase()
    val panelType = panel.type?.trim()?.lowercase().orEmpty()
    val imdb = panel.imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
        ?: parentId.trim().takeIf { it.startsWith("tt", ignoreCase = true) }
    val tmdb = panel.tmdbId?.takeIf { it > 0 }
        ?: parentId.trim().removePrefix("tmdb:").toIntOrNull()?.takeIf {
            it > 0 && parentId.trim().startsWith("tmdb:", ignoreCase = true)
        }
    val type = when {
        parent == "movie" || panel.isMovie || panelType == "movie" -> "movie"
        parent == "series" || panelType == "series" || season != null || episode != null -> "episode"
        else -> ""
    }
    val year = panel.facts?.years
        ?.let { Regex("\\b\\d{4}\\b").find(it)?.value?.toIntOrNull() }
    return SubtitleSearchIdentity(
        title = title,
        season = season,
        episode = episode,
        imdbId = imdb,
        tmdbId = tmdb,
        year = year,
        type = type
    )
}

/**
 * What a download attempt produced: the subtitle text, or a sentence saying why
 * there is none.
 *
 * The reason is carried out of here rather than logged because the failures are
 * not equivalent to the viewer: an exhausted daily quota and a rejected API key
 * both used to arrive as the same "Subtitle download failed" toast, and neither
 * is fixed by trying another row in the list.
 */
internal sealed interface SubtitleDownload {
    data class Ready(val body: String) : SubtitleDownload
    data class Failed(val reason: String) : SubtitleDownload
}

/**
 * Batch F1: why an OpenSubtitles search did not produce rows. These are not
 * interchangeable to the viewer - a bad key, an exhausted quota and a dead
 * server need different answers - so search keeps the answer instead of
 * collapsing every non-200 into an empty list.
 */
internal enum class SubtitleSearchFailureKind {
    API_KEY,
    QUOTA,
    SERVER
}

/** The complete answer to one OpenSubtitles search request. */
internal sealed interface SubtitleSearchOutcome {
    data class Results(val results: List<SubtitleSearchResult>) : SubtitleSearchOutcome
    data object Empty : SubtitleSearchOutcome
    data class Failed(
        val kind: SubtitleSearchFailureKind,
        val reason: String
    ) : SubtitleSearchOutcome

    val resultsOrEmpty: List<SubtitleSearchResult>
        get() = when (this) {
            is Results -> results
            Empty, is Failed -> emptyList()
        }
}

/**
 * OpenSubtitles REST API helper for the player's "SEARCH SUBTITLES ONLINE…"
 * picker entry. The API key comes from Settings → Integrations (free key from
 * opensubtitles.com) and syncs across devices like the OMDb key. Search is
 * scoped by the playing item's title, season/episode, and the user's preferred
 * subtitle language; download resolves the file link and returns the subtitle
 * text, which the player then loads through the existing sidecar path.
 */
internal object SubtitleSearchHelper {
    private const val TAG = "SubtitleSearch"
    internal const val BASE = "https://api.opensubtitles.com/api/v1"
    private const val USER_AGENT = "KBStream v1.0"

    /**
     * Hosts an OpenSubtitles download link may name before the API key is
     * attached to the GET. The API returns the link itself; sending the key to
     * any other host (or over http) would hand it to whoever answered the POST.
     */
    private val TRUSTED_DOWNLOAD_HOSTS = listOf("opensubtitles.com", "opensubtitles.org")

    /** True only for an https link on an expected OpenSubtitles host. */
    internal fun isTrustedDownloadLink(link: String): Boolean {
        val uri = runCatching { java.net.URI(link.trim()) }.getOrNull() ?: return false
        if (uri.scheme?.equals("https", ignoreCase = true) != true) return false
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty()) return false
        return TRUSTED_DOWNLOAD_HOSTS.any { expected ->
            host == expected || host.endsWith(".$expected")
        }
    }

    /** OpenSubtitles `/subtitles` returns one fixed-size page of 50 rows. */
    internal const val API_PAGE_SIZE = 50

    /** Cache namespace: bumping it retires files fetched under the old search. */
    internal const val CACHE_VERSION = 2

    internal suspend fun search(
        context: Context,
        title: String,
        season: Int?,
        episode: Int?,
        languageHint: String
    ): List<SubtitleSearchResult> = search(
        context,
        SubtitleSearchIdentity(title = title, season = season, episode = episode),
        languageHint
    )

    internal suspend fun search(
        context: Context,
        identity: SubtitleSearchIdentity,
        languageHint: String
    ): List<SubtitleSearchResult> =
        searchOutcome(context, identity, languageHint).resultsOrEmpty

    /**
     * F1: same search, but with the failure class and reason preserved. Kept
     * as a four-argument overload so every existing call site can pin the
     * request it makes while the picker/auto-fetch read the typed answer.
     */
    internal suspend fun search(
        context: Context,
        identity: SubtitleSearchIdentity,
        languageHint: String,
        withOutcome: Boolean
    ): SubtitleSearchOutcome {
        if (!withOutcome) return SubtitleSearchOutcome.Results(search(context, identity, languageHint))
        return searchOutcome(context, identity, languageHint)
    }

    internal suspend fun searchOutcome(
        context: Context,
        identity: SubtitleSearchIdentity,
        languageHint: String,
        base: String = BASE
    ): SubtitleSearchOutcome = withContext(Dispatchers.IO) {
        val key = AppPreferences.getOpensubtitlesApiKey(context)
        val hasId = normalizedImdbId(identity.imdbId) != null ||
            identity.tmdbId?.let { it > 0 } == true
        if (key.isBlank()) {
            return@withContext SubtitleSearchOutcome.Failed(
                SubtitleSearchFailureKind.API_KEY,
                "OpenSubtitles rejected the API key"
            )
        }
        if (identity.title.isBlank() && !hasId) return@withContext SubtitleSearchOutcome.Empty
        try {
            val reply = request("GET", buildSearchUrl(identity, languageHint, base), key)
            when {
                reply.tooLarge -> SubtitleSearchOutcome.Failed(
                    SubtitleSearchFailureKind.SERVER,
                    "OpenSubtitles search response was too large"
                )
                reply.code in 200..299 -> {
                    val rows = parseSearchResults(reply.body)
                    if (rows.isEmpty()) SubtitleSearchOutcome.Empty
                    else SubtitleSearchOutcome.Results(rows)
                }
                reply.code == 401 || reply.code == 403 -> SubtitleSearchOutcome.Failed(
                    SubtitleSearchFailureKind.API_KEY,
                    failureReason(reply)
                )
                reply.code == 429 -> SubtitleSearchOutcome.Failed(
                    SubtitleSearchFailureKind.QUOTA,
                    quotaReason(reply)
                )
                reply.code >= 500 || reply.code == 0 -> SubtitleSearchOutcome.Failed(
                    SubtitleSearchFailureKind.SERVER,
                    failureReason(reply)
                )
                else -> SubtitleSearchOutcome.Failed(
                    SubtitleSearchFailureKind.SERVER,
                    failureReason(reply)
                )
            }
        } catch (cancellation: CancellationException) {
            // Leaving the picker must cancel this, not turn into "no results".
            throw cancellation
        } catch (t: Exception) {
            // Exception, not Throwable: an Error is not "no subtitles".
            Log.w(TAG, "OpenSubtitles search failed", t)
            SubtitleSearchOutcome.Failed(
                SubtitleSearchFailureKind.SERVER,
                "could not reach OpenSubtitles"
            )
        }
    }

    /**
     * The one place the OpenSubtitles search query is built.
     *
     * Episodes use `season_number`/`episode_number` and the parent series id;
     * an id-keyed request omits the text query so remakes cannot collide. A
     * title query with year and type is the fallback only when no id exists.
     */
    internal fun buildSearchUrl(
        identity: SubtitleSearchIdentity,
        languageHint: String,
        base: String = BASE
    ): String {
        val params = mutableListOf<Pair<String, String>>()
        val imdb = normalizedImdbId(identity.imdbId)
        val tmdb = identity.tmdbId?.takeIf { it > 0 }
        val apiType = when (identity.type.trim().lowercase()) {
            "movie" -> "movie"
            "series", "episode" -> "episode"
            else -> ""
        }
        val series = apiType == "episode" || identity.season != null || identity.episode != null
        if (series) {
            imdb?.let { params += "parent_imdb_id" to it }
        } else {
            imdb?.let { params += "imdb_id" to it }
        }
        tmdb?.let { params += "tmdb_id" to it.toString() }
        if (imdb == null && tmdb == null && identity.title.isNotBlank()) {
            params += "query" to identity.title.trim()
        }
        identity.season?.let { params += "season_number" to it.toString() }
        identity.episode?.let { params += "episode_number" to it.toString() }
        identity.year?.takeIf { it > 0 }?.let { params += "year" to it.toString() }
        apiType.takeIf { it.isNotBlank() }?.let { params += "type" to it }
        val lang = languageHint.trim().substringBefore('-')
        if (lang.isNotBlank()) params += "languages" to lang
        params += "order_by" to "download_count"
        val query = params.joinToString("&") { (name, value) ->
            "$name=${URLEncoder.encode(value, "UTF-8")}"
        }
        return "$base/subtitles?$query"
    }

    private fun normalizedImdbId(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val digits = if (trimmed.startsWith("tt", ignoreCase = true)) {
            trimmed.substring(2)
        } else {
            trimmed
        }
        if (digits.isEmpty() || !digits.all(Char::isDigit)) return null
        return digits.trimStart('0').ifEmpty { "0" }
    }

    /** Turns a `/subtitles` response into picker rows. */
    internal fun parseSearchResults(body: String): List<SubtitleSearchResult> {
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return emptyList()
        val out = mutableListOf<SubtitleSearchResult>()
        val limit = minOf(data.length(), API_PAGE_SIZE)
        for (i in 0 until limit) {
            val entry = data.optJSONObject(i)?.optJSONObject("attributes") ?: continue
            val file = entry.optJSONArray("files")?.optJSONObject(0) ?: continue
            val fileId = file.optLong("file_id")
            if (fileId <= 0) continue
            val release = entry.optString("release").trim().takeIf { it.isNotBlank() }
            val fps = entry.optDouble("fps").takeIf { it.isFinite() && it > 0.0 }
            out.add(
                SubtitleSearchResult(
                    fileId = fileId,
                    fileName = file.optString("file_name").ifBlank {
                        release ?: "Subtitle ${i + 1}"
                    },
                    language = entry.optString("language").ifBlank { "?" },
                    downloads = entry.optInt("download_count"),
                    hearingImpaired = entry.optBoolean("hearing_impaired"),
                    foreignPartsOnly = entry.optBoolean("foreign_parts_only"),
                    machineTranslated = entry.optBoolean("machine_translated"),
                    aiTranslated = entry.optBoolean("ai_translated"),
                    fps = fps,
                    release = release
                )
            )
        }
        return out
    }

    /**
     * Resolves the one-time download link and returns the subtitle text.
     *
     * F5: the cache is checked BEFORE the /download POST, so re-picking,
     * replaying, or prefetching a file already on disk never spends quota.
     */
    internal suspend fun download(context: Context, result: SubtitleSearchResult): SubtitleDownload =
        withContext(Dispatchers.IO) {
            cachedSubtitle(context, result)?.let { return@withContext it }
            val key = AppPreferences.getOpensubtitlesApiKey(context)
            if (key.isBlank()) {
                return@withContext SubtitleDownload.Failed(
                    "Subtitle download failed: add an OpenSubtitles API key in Settings"
                )
            }
            download(result.fileId, key)
        }

    /**
     * A valid cached copy for [result], keyed by the versioned cache name, or
     * null when the file is absent or no longer a usable subtitle. An invalid
     * file is removed before the network path can spend quota.
     */
    internal fun cachedSubtitle(context: Context, result: SubtitleSearchResult): SubtitleDownload.Ready? {
        val file = File(
            com.kennyb1201.kbstream.data.cache.DiskSweep.subtitleDir(context),
            cacheFileName(result)
        )
        if (!file.isFile) return null
        val bytes = runCatching {
            java.io.FileInputStream(file).use { input ->
                SubtitlePayload.readBounded(input, SubtitlePayload.MAX_SUBTITLE_BYTES)
            }
        }.getOrNull()
        val text = bytes?.let { SubtitlePayload.validate(it, assRenderable = true) }
        if (text == null) {
            runCatching { file.delete() }
            return null
        }
        return SubtitleDownload.Ready(text)
    }

    /**
     * The two-step download: ask `/download` for a one-time link, then fetch it.
     *
     * The first step is a POST with a JSON body — that is the endpoint's
     * contract, and it is not negotiable: the API answers a GET with
     * "405 Method Not Allowed", so every row in the picker failed while the
     * search above it worked, because search is the endpoint that takes a GET.
     * [base] and the separate [apiKey] exist so the whole exchange can be driven
     * against a local server in tests.
     */
    internal fun download(
        fileId: Long,
        apiKey: String,
        base: String = BASE
    ): SubtitleDownload {
        // Bodies are redacted before they are logged: the /download answer is a
        // JSON object carrying a one-time DOWNLOAD LINK, and an error page can
        // carry the same URL. Which body it was is what the line needs; its
        // contents are not.
        val meta = request(
            method = "POST",
            url = "$base/download",
            apiKey = apiKey,
            body = """{"file_id":$fileId}"""
        )
        if (meta.tooLarge) {
            return SubtitleDownload.Failed("Subtitle download failed: response too large")
        }
        if (meta.code !in 200..299) {
            Log.w(TAG, "OpenSubtitles /download HTTP ${meta.code}: ${bodyForLog(meta.body)}")
            return SubtitleDownload.Failed("Subtitle download failed: " + failureReason(meta))
        }
        val link = runCatching { JSONObject(meta.body).optString("link") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        if (link == null) {
            Log.w(TAG, "OpenSubtitles /download had no link: ${bodyForLog(meta.body)}")
            return SubtitleDownload.Failed("Subtitle download failed: no download link in the response")
        }
        // E1: the key only rides a validated https OpenSubtitles link.
        val trustedLink = isTrustedDownloadLink(link)
        val file = request(
            method = "GET",
            url = link,
            apiKey = if (trustedLink) apiKey else "",
            attachApiKey = trustedLink,
            maxBytes = SubtitlePayload.MAX_SUBTITLE_BYTES,
            decode = SubtitlePayload::decodeText
        )
        if (file.tooLarge) {
            Log.w(TAG, "OpenSubtitles subtitle file exceeded byte cap")
            return SubtitleDownload.Failed("Subtitle download failed: subtitle file is too large")
        }
        if (file.code !in 200..299) {
            Log.w(TAG, "OpenSubtitles subtitle file HTTP ${file.code}")
            return SubtitleDownload.Failed("Subtitle download failed: " + failureReason(file))
        }
        if (!looksLikeSubtitle(file.body)) {
            Log.w(
                TAG,
                "OpenSubtitles subtitle file was not a subtitle: ${bodyForLog(file.body)}"
            )
            return SubtitleDownload.Failed("Subtitle download failed: the server did not return a subtitle")
        }
        return SubtitleDownload.Ready(file.body)
    }

    /**
     * A response body as a log line may carry it: bounded, and redacted.
     *
     * The bound keeps a page out of logcat; the redaction keeps the one-time
     * download link (or a token fragment inside an error body) out of it too.
     */
    private fun bodyForLog(body: String): String =
        Redaction.text(body.take(200))

    /**
     * A subtitle payload has to at least look like one. An HTML body is an error
     * page the CDN served with a 200, and handing that to the player is a silent
     * no-cues failure instead of a message.
     */
    internal fun looksLikeSubtitle(body: String): Boolean {
        val head = body.trimStart()
        if (head.isEmpty()) return false
        val lower = head.take(64).lowercase()
        return !lower.startsWith("<!doctype html") && !lower.startsWith("<html")
    }

    /**
     * Whether a downloaded body can actually be drawn, not merely whether it is
     * an error page.
     *
     * [looksLikeSubtitle] catches the CDN's HTML served with a 200. This catches
     * the subtler shape that also arrives as [SubtitleDownload.Ready]: a
     * truncated file, a plain-text notice ("you have reached the download
     * limit") or binary junk - a body that is not HTML yet carries no cue the
     * player can render. Handing one of those on is a silent no-cues failure
     * dressed up as success, which is what the manual picker's "Subtitle
     * loaded" line and the auto-fetch toast both used to claim.
     *
     * It mirrors the player's own load path exactly, so a body this accepts is a
     * body the player can show: an ASS script counts when the engine can render
     * one, everything else has to parse into at least one cue. [assRenderable]
     * is the engine's answer - the ExoPlayer build's
     * `AssSubtitleRenderer.available`, or true for mpv, which renders ASS
     * itself. It stays a parameter so the rule is pure and unit tested rather
     * than discovered on the TV.
     */
    internal fun isUsableSubtitleBody(body: String, assRenderable: Boolean): Boolean =
        if (assRenderable && AssSubtitleSource.isAssContent(body)) {
            // A blank check is not enough for an ASS script: `isAssContent`
            // accepts a header-only file ([Script Info] and nothing else),
            // which renders no cue but still rebuilt the player for a track
            // that never drew (PB-P2-5). Require at least one Dialogue event.
            body.lineSequence().any {
                it.trimStart().startsWith("Dialogue:", ignoreCase = true)
            }
        } else {
            SubtitleFileParser.parse(body).isNotEmpty()
        }

    private fun apiMessage(reply: HttpReply): String =
        runCatching { JSONObject(reply.body).optString("message") }
            .getOrNull()
            ?.trim()
            .orEmpty()

    /** The API's own explanation when it sent one, else what the status means. */
    internal fun failureReason(reply: HttpReply): String {
        val message = apiMessage(reply)
        return when {
            message.isNotBlank() -> message
            reply.code == 0 -> "could not reach OpenSubtitles"
            reply.code == 401 || reply.code == 403 -> "OpenSubtitles rejected the API key"
            reply.code == 429 -> "OpenSubtitles quota reached - try again later"
            else -> "OpenSubtitles returned HTTP ${reply.code}"
        }
    }

    /** Quota wording stays explicit even when the API sent its own sentence. */
    private fun quotaReason(reply: HttpReply): String {
        val message = apiMessage(reply)
        return if (message.isNotBlank()) "OpenSubtitles quota: $message"
        else failureReason(reply)
    }

    /** The versioned cache name for one OpenSubtitles result. */
    internal fun cacheFileName(result: SubtitleSearchResult): String {
        val ext = when {
            result.fileName.endsWith(".vtt", true) -> "vtt"
            result.fileName.endsWith(".ass", true) ||
                result.fileName.endsWith(".ssa", true) -> "ass"
            else -> "srt"
        }
        // Deterministic by file id and version: re-picking the same track
        // overwrites its own file, while a pre-A6 file is never reused.
        return "v$CACHE_VERSION-${result.fileId}.$ext"
    }

    /** Writes subtitle text into the app cache and returns a file:// Uri. */
    internal fun toCacheUri(context: Context, result: SubtitleSearchResult, body: String): Uri {
        val dir = com.kennyb1201.kbstream.data.cache.DiskSweep.subtitleDir(context)
        // Pre-A6 OpenSubtitles files were the bare file id. They came from the
        // broken episode query, so delete them rather than leave a wrong-episode
        // file for a remembered URI to restore. Addon cache names use sub_<hash>.
        runCatching {
            dir.listFiles()
                ?.filter { it.isFile && Regex("^\\d+\\.(srt|ass|vtt)$", RegexOption.IGNORE_CASE).matches(it.name) }
                ?.forEach { it.delete() }
        }
        val f = File(dir, cacheFileName(result))
        val bytes = body.toByteArray(Charsets.UTF_8)
        // E2/E4: decoded text lands via temp-then-rename; a partial download
        // never becomes the cached file, and the cache budget is enforced.
        com.kennyb1201.kbstream.data.cache.DiskSweep.writeFileAtomically(f, bytes)
        com.kennyb1201.kbstream.data.cache.DiskSweep.enforceSubtitleByteBudget(context)
        return Uri.fromFile(f)
    }

    /** A response's status and body - including the body of an error, which is
     *  where the API puts the reason ("you have downloaded your allowed
     *  subtitles"). */
    internal data class HttpReply(
        val code: Int,
        val body: String,
        val tooLarge: Boolean = false
    )

    private fun request(
        method: String,
        url: String,
        apiKey: String,
        body: String? = null,
        attachApiKey: Boolean = true,
        maxBytes: Int = SubtitlePayload.MAX_API_BYTES,
        decode: (ByteArray) -> String = SubtitlePayload::decodeText
    ): HttpReply {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 10_000
                readTimeout = 15_000
                if (attachApiKey && apiKey.isNotBlank()) {
                    setRequestProperty("Api-Key", apiKey)
                }
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json,text/plain")
                if (body != null) setRequestProperty("Content-Type", "application/json")
            }
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (stream == null) return HttpReply(code, "")
            val raw = stream.use { SubtitlePayload.readBounded(it, maxBytes) }
            if (raw == null) return HttpReply(code, "", tooLarge = true)
            HttpReply(code, decode(raw))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (t: Exception) {
            // Host only (audit 2026-12-15): the download leg's URL is a signed
            // link, so the full value in logcat hands out a working token. The
            // host is all a report needs to tell a dead endpoint from a bad key.
            Log.w(TAG, "OpenSubtitles request failed: $method ${Redaction.hostOnly(url)}", t)
            HttpReply(0, "")
        } finally {
            conn?.disconnect()
        }
    }
}
