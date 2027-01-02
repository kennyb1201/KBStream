package com.kennyb1201.kbstream.data.iptv

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale
import java.util.UUID

class M3uParser {

    /** Whether the last parse saw an M3U marker line (#EXTM3U or #EXTINF). */
    var sawM3uMarker: Boolean = false
        private set

    fun parse(
        content: String,
        sourceUrl: String? = null,
        playlistName: String? = null
    ): IptvPlaylist = parseLines(
        lines = content.lines().asSequence().map { it.trim() }.filter { it.isNotEmpty() },
        sourceUrl = sourceUrl,
        playlistName = playlistName
    )

    /**
     * C1: parse an M3U body incrementally line by line. No total body size cap
     * and no whole-body String materialization: each line is bounded to
     * [MAX_LINE_CHARS] and the rest is consumed without allocating it.
     */
    fun parse(
        input: InputStream,
        sourceUrl: String? = null,
        playlistName: String? = null
    ): IptvPlaylist = parseLines(
        lines = boundedLines(input),
        sourceUrl = sourceUrl,
        playlistName = playlistName
    )

    private fun parseLines(
        lines: Sequence<String>,
        sourceUrl: String?,
        playlistName: String?
    ): IptvPlaylist {
        sawM3uMarker = false

        var headerAttrs: Map<String, String> = emptyMap()
        val channels = mutableListOf<IptvChannel>()
        var pendingAttrs: Map<String, String>? = null
        var pendingName: String? = null
        // Per-entry #EXTVLCOPT lines (the canonical `http-user-agent` /
        // `http-referrer` headers many providers require). They arrive on their
        // OWN line, either before or after the #EXTINF, so they accumulate here
        // and are merged when the stream URL line is reached. Every comment
        // line used to be dropped, which left those channels playing with the
        // app's default User-Agent.
        val pendingVlcOpts = linkedMapOf<String, String>()
        // Tracks every id assigned so far in this parse, mapped to the stream
        // URL it was assigned for -> lets us tell "same channel repeated" (a
        // true duplicate, safe to drop) apart from "different channel that
        // collided on a reused tvg-id" (disambiguate, don't drop). Keyed by
        // stream URL so the disambiguation is stable regardless of list order.
        val assignedIds = HashMap<String, String>()

        lines.forEach { line ->
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    sawM3uMarker = true
                    headerAttrs = parseAttributes(
                        line.substringAfter("#EXTM3U", missingDelimiterValue = "").trim()
                    )
                }

                line.startsWith("#EXTVLCOPT", ignoreCase = true) -> {
                    pendingVlcOpts.putAll(parseVlcOptions(line))
                }

                line.startsWith("#EXTHTTP", ignoreCase = true) -> {
                    pendingVlcOpts.putAll(parseExthttpLine(line))
                }

                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    sawM3uMarker = true
                    // A new entry starts here. If an EXTINF already began one
                    // and no URL line ever followed, the #EXTVLCOPT lines that
                    // accumulated for it belong to a channel that does not
                    // exist - and they used to ride on into the NEXT channel,
                    // sending one provider's User-Agent/Referer to another
                    // channel's host (which surfaces as random 403s on a feed
                    // that works everywhere else). Options written BEFORE this
                    // entry's own #EXTINF are kept, which is the other legal
                    // place for them.
                    if (pendingAttrs != null) pendingVlcOpts.clear()
                    val extinfBody = line.substringAfter(":", "")
                    val commaIndex = findExtinfNameDelimiter(extinfBody)
                    val attrsPart = if (commaIndex >= 0) {
                        extinfBody.substring(0, commaIndex)
                    } else {
                        extinfBody
                    }
                    val namePart = if (commaIndex >= 0) {
                        extinfBody.substring(commaIndex + 1).trim()
                    } else {
                        // Sloppy sources omit the comma entirely. Whatever is
                        // left once the attributes and the duration are gone is
                        // the name; with no salvage those entries were dropped
                        // as "Unknown Channel", silently losing live channels.
                        ANY_ATTR.replace(extinfBody, " ")
                            .replaceFirst(DURATION_PREFIX, "")
                            .trim()
                    }

                    pendingAttrs = parseAttributes(attrsPart)
                    pendingName = namePart
                }

                !line.startsWith("#") -> {
                    val attrs = pendingAttrs.orEmpty()
                    val rawName = pendingName?.takeIf { it.isNotBlank() }
                        ?: attrs["tvg-name"]
                        ?: attrs["channel-name"]
                        ?: attrs["name"]
                        ?: "Unknown Channel"

                    if (!shouldIncludeEntry(rawName, line, attrs)) {
                        pendingAttrs = null
                        pendingName = null
                        pendingVlcOpts.clear()
                        return@forEach
                    }

                    val tvgName = firstNonBlank(
                        attrs["tvg-name"],
                        attrs["channel-name"],
                        pendingName
                    )?.let(::cleanupDisplayName)

                    val displayName = cleanupDisplayName(rawName)
                    val tvgId = firstNonBlank(
                        attrs["tvg-id"],
                        attrs["channel-id"],
                        attrs["tvg-channel-id"],
                        attrs["catchup-id"]
                    )?.let(::normalizeIdentifier)

                    val providerChannelId = firstNonBlank(
                        attrs["channel-id"],
                        attrs["channelid"],
                        attrs["id"],
                        attrs["cuid"]
                    )?.let(::normalizeIdentifier)

                    val groupTitle = firstNonBlank(
                        attrs["group-title"],
                        attrs["group_name"],
                        attrs["group"]
                    )

                    val logoUrl = firstNonBlank(
                        attrs["tvg-logo"],
                        attrs["logo"]
                    )?.let { raw ->
                        // Batch F5: relative logo URLs resolve against the playlist base.
                        ChannelLogos.resolveUrl(raw, sourceUrl)
                    }?.takeIf(IptvUrlPolicy::allowsAssetUrl)

                    val tvgChno = firstNonBlank(
                        attrs["tvg-chno"],
                        attrs["ch-number"],
                        attrs["channel-number"]
                    )

                    val baseId = stableChannelId(
                        streamUrl = line,
                        tvgId = tvgId,
                        name = displayName,
                        providerChannelId = providerChannelId,
                        groupTitle = groupTitle
                    )
                    val resolvedId = resolveUniqueId(
                        assignedIds,
                        baseId,
                        streamUrl = line,
                        stableToken = "${displayName.trim().lowercase(Locale.US)}|" +
                            groupTitle.orEmpty().trim().lowercase(Locale.US)
                    )
                    if (resolvedId == null) {
                        // Exact duplicate: same base id AND same stream URL as
                        // an entry we already emitted. Not a different channel,
                        // just the same line repeated in the source -> drop it
                        // instead of assigning it a second, position-based id.
                        pendingAttrs = null
                        pendingName = null
                        pendingVlcOpts.clear()
                        return@forEach
                    }

                    val channel = IptvChannel(
                        id = resolvedId,
                        name = displayName,
                        displayName = displayName,
                        streamUrl = line,
                        groupTitle = groupTitle,
                        logoUrl = logoUrl,
                        tvgId = tvgId,
                        tvgName = tvgName,
                        tvgChno = tvgChno,
                        catchup = attrs["catchup"]?.trim()?.ifBlank { null },
                        catchupDays = attrs["catchup-days"]?.trim()?.ifBlank { null },
                        // Batch D1: stream/logo/catch-up schemes are allowlisted.
                        catchupSource = attrs["catchup-source"]?.trim()
                            ?.ifBlank { null }
                            ?.takeIf(IptvUrlPolicy::allowsCatchupTemplate),
                        providerChannelId = providerChannelId,
                        // #EXTVLCOPT values first so an explicit #EXTINF
                        // attribute for the same header still wins.
                        headers = buildHeaders(pendingVlcOpts + attrs),
                        maxConnections = positiveInt(
                            attrs["max-connections"] ?: attrs["max_connections"]
                        )
                    )

                    channels += channel
                    pendingAttrs = null
                    pendingName = null
                    pendingVlcOpts.clear()
                }
            }
        }

        return IptvPlaylist(
            name = playlistName?.trim()?.ifBlank { null }
                ?: headerAttrs["x-tvg-name"]
                ?: headerAttrs["name"],
            sourceUrl = sourceUrl,
            epgUrl = headerAttrs["url-tvg"] ?: headerAttrs["x-tvg-url"],
            channels = channels,
            maxConnections = positiveInt(
                headerAttrs["max-connections"] ?: headerAttrs["max_connections"]
            )
        )
    }

    private fun positiveInt(raw: String?): Int? =
        raw?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    private fun boundedLines(input: InputStream): Sequence<String> = sequence {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
        val chunk = CharArray(8192)
        val line = StringBuilder(1024)
        var truncated = false
        var skipLf = false
        var firstChar = true
        while (true) {
            val count = reader.read(chunk)
            if (count < 0) break
            for (index in 0 until count) {
                val char = chunk[index]
                if (firstChar) {
                    firstChar = false
                    if (char == '\uFEFF') continue
                }
                if (char == '\r' || char == '\n') {
                    if (char == '\n' && skipLf) {
                        skipLf = false
                        continue
                    }
                    skipLf = char == '\r'
                    if (line.isNotEmpty() || truncated) {
                        yield(line.toString().trim())
                    }
                    line.setLength(0)
                    truncated = false
                } else {
                    skipLf = false
                    if (line.length < MAX_LINE_CHARS) {
                        line.append(char)
                    } else {
                        truncated = true
                    }
                }
            }
        }
        if (line.isNotEmpty() || truncated) {
            yield(line.toString().trim())
        }
    }

    private fun findExtinfNameDelimiter(value: String): Int {
        var quote: Char? = null

        value.forEachIndexed { index, char ->
            when {
                char == '"' && quote == null -> quote = char
                char == '\'' && quote == null -> quote = char
                char == quote -> quote = null
                char == ',' && quote == null -> return index
            }
        }

        return -1
    }

    /**
     * `#EXTVLCOPT:http-user-agent=Mozilla/5.0` -> `http-user-agent` to
     * `Mozilla/5.0`. Only the header options matter for playback; the player
     * options (`network-caching`, `http-reconnect`, ...) are ignored.
     */
    private fun parseVlcOptions(line: String): Map<String, String> {
        val body = line.substringAfter(':', "").trim()
        if (body.isBlank()) return emptyMap()

        // One option per line, and the value runs to end of line: a realistic
        // User-Agent contains spaces ("Mozilla/5.0 (Linux; Android 11)"), so
        // splitting the pair on whitespace would truncate it.
        val key = body.substringBefore('=', "").trim().lowercase(Locale.US)
        val value = body.substringAfter('=', "").trim()
        if (key.isBlank() || value.isBlank()) return emptyMap()

        // Normalize to the keys buildHeaders reads, so the alternate spellings
        // providers use all actually reach the request.
        val clean = IptvHeaderRules.cleanValue(value) ?: return emptyMap()
        return when (key) {
            "http-user-agent", "user-agent" -> linkedMapOf("user-agent" to clean)
            "http-referrer", "http-referer", "referrer", "referer" ->
                linkedMapOf("http-referrer" to clean)
            "origin" -> linkedMapOf("origin" to clean)
            "http-cookie", "cookie" -> linkedMapOf("cookie" to clean)
            else -> emptyMap()
        }
    }

    /**
     * Batch H4: `#EXTHTTP:{"Cookie":"...","X-Token":"..."}` (also accepts a
     * `Name=Value` list). Known headers fold into the same slots as their
     * #EXTVLCOPT twins; any other safe header keeps its canonical name under
     * an `hdr:` key so buildHeaders can pass it through the same cap and
     * sanitisation. Malformed rows are dropped here, at parse, never at play.
     */
    private fun parseExthttpLine(line: String): Map<String, String> {
        val body = line.substringAfter(':', "")
        val out = linkedMapOf<String, String>()
        IptvHeaderRules.parseExthttp(body).forEach { (rawName, rawValue) ->
            val canonical = IptvHeaderRules.canonicalName(rawName) ?: return@forEach
            val clean = IptvHeaderRules.cleanValue(rawValue) ?: return@forEach
            val key = when (canonical) {
                "User-Agent" -> "user-agent"
                "Referer" -> "http-referrer"
                "Origin" -> "origin"
                "Cookie" -> "cookie"
                else -> "hdr:$canonical"
            }
            out[key] = clean
        }
        return out
    }

    private fun parseAttributes(input: String): Map<String, String> {
        val attrs = linkedMapOf<String, String>()

        QUOTED_ATTR.findAll(input).forEach { match ->
            val key = match.groupValues[1].lowercase(Locale.US)
            val value = match.groupValues[2].ifBlank { match.groupValues[3] }.trim()
            attrs[key] = value
        }

        val strippedInput = QUOTED_ATTR.replace(input, " ")
        BARE_ATTR.findAll(strippedInput).forEach { match ->
            attrs.putIfAbsent(
                match.groupValues[1].lowercase(Locale.US),
                match.groupValues[2].trim()
            )
        }

        return attrs
    }

    private fun buildHeaders(attrs: Map<String, String>): Map<String, String> {
        val headers = linkedMapOf<String, String>()

        // Both spellings: `user-agent` as an #EXTINF attribute, and the
        // canonical `http-user-agent` from an #EXTVLCOPT line.
        firstNonBlank(attrs["user-agent"], attrs["http-user-agent"])
            ?.let { IptvHeaderRules.put(headers, "User-Agent", it) }

        // The #EXTVLCOPT spelling first, then the #EXTINF attribute, so an
        // explicit attribute for the same header wins - the precedence the
        // User-Agent above already has. Written the other way round, a file that
        // gives both sent the player line's Referer to a channel the entry had
        // named its own for, which is a 403 on a provider that checks it.
        firstNonBlank(
            attrs["referer"],
            attrs["referrer"],
            attrs["http-referrer"],
            attrs["http-referer"]
        )?.let { IptvHeaderRules.put(headers, "Referer", it) }

        attrs["origin"]
            ?.let { IptvHeaderRules.put(headers, "Origin", it) }

        firstNonBlank(attrs["cookie"], attrs["http-cookie"])
            ?.let { IptvHeaderRules.put(headers, "Cookie", it) }

        // Arbitrary #EXTHTTP names keep their own spelling under `hdr:`.
        attrs.forEach { (key, value) ->
            if (key.startsWith("hdr:")) {
                IptvHeaderRules.put(headers, key.removePrefix("hdr:"), value)
            }
        }

        return headers
    }

    private fun shouldIncludeEntry(
        name: String,
        streamUrl: String,
        attrs: Map<String, String>
    ): Boolean {
        val cleanedName = cleanupDisplayName(name)

        if (
            cleanedName.isBlank() ||
            cleanedName.equals("unknown channel", ignoreCase = true)
        ) {
            return false
        }

        val normalizedName = cleanedName.lowercase(Locale.US)
        val normalizedGroup = attrs["group-title"]
            ?.trim()
            ?.lowercase(Locale.US)
            .orEmpty()

        val separatorLike = cleanedName.matches(Regex("""^[#*\-_=\s|]+$""")) ||
            cleanedName.startsWith("###") ||
            cleanedName.startsWith("---") ||
            cleanedName.startsWith("***")

        // I3: only actual instructional banners are dropped. Words like
        // trial/support/renew can be ordinary channels and must be kept.
        val instructionalLike = listOf(
            "play this to learn",
            "how to use",
            "how to install",
            "contact us"
        ).any { normalizedName.contains(it) }

        val bannerGroupLike = listOf(
            "information",
            "instructions"
        ).any { normalizedGroup.contains(it) }

        // Batch D1: only the playable scheme allowlist is accepted; file://,
        // content:// and intent:// entries are dropped instead of reaching the
        // tune path.
        val missingPlayableUrl = !IptvUrlPolicy.allowsStreamUrl(streamUrl)

        return !separatorLike &&
            !instructionalLike &&
            !bannerGroupLike &&
            !missingPlayableUrl
    }

    private fun cleanupDisplayName(value: String): String = value
        .replace(Regex("""\s+"""), " ")
        .trim()
        .trim('-', '#', '*', '|', '_')
        .trim()

    private fun normalizeIdentifier(value: String): String = value.trim()

    companion object {
        /** `-1` / `1.5` duration prefix of an #EXTINF body. */
        val DURATION_PREFIX = Regex("""^\s*-?\d+(?:\.\d+)?\s*""")

        val QUOTED_ATTR = Regex("""([\w-]+)=(?:"([^"]*)"|'([^']*)')""")
        val BARE_ATTR = Regex("""([\w-]+)=([^\s,]+)""")
        val ANY_ATTR = Regex("""[\w-]+=(?:"[^"]*"|'[^']*'|[^\s,]+)""")

        /** C1: maximum characters retained from one M3U line. */
        const val MAX_LINE_CHARS = 65_536

        /** A6: the legacy URL-derived id, used only to migrate stored keys. */
        fun legacyUrlChannelId(name: String, streamUrl: String): String =
            "url:${UUID.nameUUIDFromBytes("$name|$streamUrl".toByteArray())}"
    }

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }
            ?.trim()
            ?.ifBlank { null }

    private fun stableChannelId(
        streamUrl: String,
        tvgId: String?,
        name: String,
        providerChannelId: String?,
        groupTitle: String?
    ): String = when {
        !tvgId.isNullOrBlank() -> "tvg:$tvgId"
        !providerChannelId.isNullOrBlank() -> "provider:$providerChannelId"
        // A6: derive identity from the channel's name and group, never from a
        // signed stream URL, so URL rotation does not orphan favorites/hidden.
        else -> "name:${UUID.nameUUIDFromBytes("${name.trim().lowercase(Locale.US)}|${groupTitle.orEmpty().trim().lowercase(Locale.US)}".toByteArray())}"
    }


    /**
     * Guarantees every channel id emitted by this parse is unique, without
     * ever basing that uniqueness on list position/index (a position-based
     * suffix breaks Compose's key-based item tracking the moment the list
     * reorders, which is what caused channels to flicker out while scrolling).
     *
     * - New id -> record it against this stream URL, return as-is.
     * - Id collides but the earlier entry had a DIFFERENT stream URL -> this
     *   is a distinct channel that happens to share a reused tvg-id/provider-id
     *   upstream (common with sloppy M3U sources). Disambiguate by folding the
     *   stream URL itself into the id. That's stable forever for this URL,
     *   regardless of parse order or list position.
     * - Id collides AND the stream URL is identical to the earlier entry ->
     *   this is the same channel listed twice. Return null so the caller drops
     *   the duplicate entry entirely rather than manufacturing a second id
     *   for the same stream.
     */
    private fun resolveUniqueId(
        assignedIds: MutableMap<String, String>,
        baseId: String,
        streamUrl: String,
        stableToken: String = streamUrl
    ): String? {
        val existingUrlForBaseId = assignedIds[baseId]
        if (existingUrlForBaseId == null) {
            assignedIds[baseId] = streamUrl
            return baseId
        }
        if (existingUrlForBaseId == streamUrl) return null

        // C4/A6: a reused tvg-id gets a stable suffix from name+group when
        // possible, so signed URL rotation does not change SD/HD variant ids.
        // A deeper collision falls back to the stream URL for uniqueness.
        val token = if ('#' in baseId) streamUrl else stableToken
        val disambiguatedId = "$baseId#${UUID.nameUUIDFromBytes(token.toByteArray())}"
        // Vanishingly unlikely, but keep this correct even if the
        // disambiguated id itself somehow collides with a different URL.
        return resolveUniqueId(assignedIds, disambiguatedId, streamUrl, streamUrl)
    }
}
