package com.kennyb1201.kbstream.ui.player

import android.content.Context
import com.kennyb1201.kbstream.R
import java.net.URI
import java.util.Base64
import kotlin.math.roundToLong
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * The container-level chapter reader: a file's chapters, read from its own
 * bytes (spec 2026-11-29, "Exo chapter marks").
 *
 * Why it exists: the shared bar has painted chapter ticks since the chapters
 * spec, but only MPV ever fed it — libmpv reports a file's chapters through its
 * property interface, while media3 exposes no chapter list at all. An ExoPlayer
 * session therefore showed a chapter-capable bar with nothing on it, for every
 * file that HAS chapters.
 *
 * This file is the parsing half, and it is deliberately pure: bytes in, marks
 * out, no Android type, no network, no coroutine. The fetch half is
 * [ContainerChapters]; the wiring is the player activity's. That seam is what
 * lets the rules below be unit-tested on the JVM against hand-built containers,
 * the same seam [FrameRateProbe.trackReader] gives the frame-rate probe.
 *
 * Everything returns the shared [ChapterMark] — there is no second chapter
 * model to invent, and the bar already knows how to paint any list of these.
 *
 * The three outcomes are NOT two:
 *
 *  - [ChapterScan.Marks] with a non-empty list — the file has these chapters;
 *  - [ChapterScan.Marks] with an empty list — the container was walked whole and
 *    genuinely carries no chapters (a file does not gain chapters between
 *    plays, so this is cacheable);
 *  - [ChapterScan.Truncated] / [ChapterScan.Unreadable] — cannot say. Truncated
 *    means the bytes ran out mid-walk (fetch more and try again); Unreadable
 *    means these bytes are not that container, or are malformed in it. Re-reading
 *    the same head would return the same nothing, which is exactly the
 *    distinction [FrameRateProbe]'s NETWORK/UNUSABLE taxonomy makes.
 */

/** What one scan of a container's bytes could say. */
internal sealed interface ChapterScan {

    /**
     * The container was parsed. [marks] is empty when it has no chapters, which
     * is a real answer, not a failure.
     */
    data class Marks(val marks: List<ChapterMark>) : ChapterScan

    /** The buffer ended mid-element: more bytes than these are needed. */
    data object Truncated : ChapterScan

    /** These bytes are not the container they were expected to be, or malformed. */
    data object Unreadable : ChapterScan

    /**
     * The Segment's chapters sit past this head, and its index says where
     * (spec 2026-12-08, F1).
     *
     * The offsets are ABSOLUTE file offsets, so the fetch half can read them
     * without knowing where this buffer started. [chaptersAt] names the
     * Chapters element's first header byte; [seekHeadAt] names a second
     * SeekHead to consult (one hop, when the first named no Chapters);
     * [infoAt] names the Info element, for its TimestampScale.
     *
     * This is "cannot say" until the fetch answers: a file whose index points
     * at an element that is not there is not a file with no chapters.
     */
    data class Elsewhere(
        val chaptersAt: Long?,
        val infoAt: Long? = null,
        val seekHeadAt: Long? = null,
        val timestampScale: Long = MATROSKA_DEFAULT_TIMESTAMP_SCALE,
        /** Where the Segment's payload starts; a hopped SeekHead is measured from it. */
        val segmentDataStart: Long = 0L,
    ) : ChapterScan

    /**
     * The segment reached its media with no chapters and no index to say where
     * they are (spec 2026-12-08, F1).
     *
     * Deliberately NOT an empty [Marks]: some remuxers write Chapters after the
     * clusters, and answering "no chapters" for such a file is the false-empty
     * this whole spec is about. Nothing is cached for it.
     */
    data object Unindexed : ChapterScan
}

/**
 * Matroska Chapters → marks, or null when the bytes carry no parseable
 * Chapters. An empty list means "this file has no chapters" (walked, none
 * found); null means "cannot say".
 */
fun parseMatroskaChapters(bytes: ByteArray): List<ChapterMark>? =
    (scanMatroska(bytes) as? ChapterScan.Marks)?.marks

/**
 * MP4 Nero `chpl` → marks, or null when the bytes carry no parseable `chpl`.
 *
 * Only usable when the `moov` box is inside [bytes] — a faststart file, or a
 * `moov` fetched on its own from the tail (see [parseMp4MoovBox] and
 * `ContainerChapters`).
 */
fun parseMp4Chapters(bytes: ByteArray): List<ChapterMark>? =
    (scanMp4(bytes) as? ChapterScan.Marks)?.marks

/**
 * The one normaliser both containers go through, so the cache can never hold
 * junk the bar would have to filter again:
 *
 *  - negative starts clamp to 0 (a mark before the file starts is the start);
 *  - marks are sorted by start time;
 *  - marks past [durationMs] drop — only when a duration is known, since the
 *    reader often runs before the player has one;
 *  - two marks at the same millisecond collapse to the first one, keeping its
 *    title (a duplicated timestamp is one chapter, and the strip has one label).
 *
 * A mark with no title keeps `title = null`: its tick still paints, and the
 * strip's label stays blank until the next titled chapter — the same behaviour
 * MPV's `currentChapterTitle` has.
 */
internal const val MAX_CHAPTER_COUNT = 500
internal const val MAX_CHAPTER_TITLE_CHARS = 256

/** A file with two or more chapters gets a strip; one chapter is not a strip. */
internal fun chapterStripEligible(marks: List<ChapterMark>): Boolean = marks.size >= 2

/**
 * The title painted for [mark] at [index], with the untitled / kids / spoiler
 * gates applied through the localized chapter-number string.
 */
internal fun chapterDisplayTitle(
    mark: ChapterMark,
    index: Int,
    kids: Boolean = false,
    spoilerFree: Boolean = false,
    chapterNumber: (Int) -> String
): String = displayChapterTitle(mark.title, index, kids, spoilerFree, chapterNumber)

internal fun displayChapterTitle(
    title: String?,
    index: Int,
    kids: Boolean = false,
    spoilerFree: Boolean = false,
    chapterNumber: (Int) -> String
): String {
    val raw = title?.trim().orEmpty()
    if (raw.isEmpty() || kids || spoilerFree) return chapterNumber(index + 1)
    return raw.take(MAX_CHAPTER_TITLE_CHARS)
}

internal fun displayChapterTitle(
    context: Context,
    title: String?,
    index: Int,
    kids: Boolean = false,
    spoilerFree: Boolean = false
): String = displayChapterTitle(title, index, kids, spoilerFree) { number ->
    context.getString(R.string.player_chapter_number, number)
}

/** "PREV 2/10" / "NEXT 3/10": position and count for the strip controls. */
internal fun chapterStepDescription(context: Context, label: String, position: Int, count: Int): String =
    context.getString(R.string.player_chapter_step, label, position, count)

/** F6: how close a scrub release must be to snap to a chapter mark. */
internal const val CHAPTER_SCRUB_SNAP_MS = 2_500L

/** F6: the nearest chapter mark within [windowMs], else the released position. */
internal fun snapToChapter(
    positionMs: Long,
    marks: List<ChapterMark>,
    windowMs: Long = CHAPTER_SCRUB_SNAP_MS
): Long {
    if (windowMs <= 0L || marks.isEmpty()) return positionMs
    var best = positionMs
    var bestDistance = Long.MAX_VALUE
    marks.forEach { mark ->
        val distance = kotlin.math.abs(mark.timeMs - positionMs)
        if (distance <= windowMs && distance < bestDistance) {
            best = mark.timeMs
            bestDistance = distance
        }
    }
    return best
}

// ── F7: HLS / DASH manifest chapter parsers (pure) ───────────────────────

/**
 * F7: HLS Apple chapters are announced by `EXT-X-SESSION-DATA` with
 * `DATA-ID="com.apple.hls.chapters"` and a URI to the JSON chapter list.
 */
internal fun hlsChapterDataUri(manifest: String): String? {
    manifest.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        if (!line.startsWith("#EXT-X-SESSION-DATA:", ignoreCase = true)) return@forEach
        val attrs = parseQuotedAttributes(line.substringAfter(':'))
        val dataId = attrs["DATA-ID"].orEmpty()
        if (dataId.equals("com.apple.hls.chapters", ignoreCase = true) ||
            dataId.contains("chapter", ignoreCase = true)
        ) {
            attrs["URI"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
    }
    return null
}

/** Resolves an HLS chapter URI against the playlist URL. */
internal fun resolveChapterUri(baseUrl: String, relative: String): String {
    val trimmed = relative.trim()
    if (trimmed.isEmpty()) return trimmed
    return runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrDefault(trimmed)
}

/** Parses Apple's HLS chapter JSON; null when the document is not usable. */
internal fun decodeHlsChaptersJson(json: String): List<ChapterMark>? {
    val root = runCatching { JSONTokener(json).nextValue() }.getOrNull() ?: return null
    val array = when (root) {
        is JSONArray -> root
        is JSONObject -> root.optJSONArray("chapters") ?: return null
        else -> return null
    }
    val out = ArrayList<ChapterMark>(minOf(array.length(), MAX_CHAPTER_COUNT))
    for (i in 0 until array.length()) {
        val item = array.optJSONObject(i) ?: continue
        val seconds = when (val raw = item.opt("start-time")) {
            is Number -> raw.toDouble()
            is String -> raw.trim().toDoubleOrNull()
            else -> null
        } ?: continue
        if (!seconds.isFinite() || seconds < 0.0) continue
        val timeMs = (seconds * 1000.0).roundToLong()
        val title = hlsChapterTitle(item.opt("titles")) ?: hlsChapterTitle(item.opt("title"))
        out += ChapterMark(timeMs, normaliseChapterTitle(title))
    }
    return normaliseChapters(out, 0L)
}

internal fun parseHlsChaptersJson(json: String): List<ChapterMark> =
    decodeHlsChaptersJson(json).orEmpty()

private fun hlsChapterTitle(value: Any?): String? = when (value) {
    is String -> value.trim().takeIf { it.isNotEmpty() }
    is JSONObject -> listOf("title", "value", "name", "text")
        .firstNotNullOfOrNull { key -> value.optString(key).trim().takeIf { it.isNotEmpty() } }
    is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { hlsChapterTitle(value.opt(it)) }
    else -> null
}

/**
 * F7: DASH chapter events live in an `<EventStream>` whose scheme names
 * chapters (or a generic event stream that only carries title events). The
 * parser is bounded and returns the marks sorted and deduped.
 */
internal fun parseDashChapters(manifest: String): List<ChapterMark> {
    val streamRegex = Regex(
        "<EventStream\\b([^>]*)>(.*?)</EventStream\\s*>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    val eventRegex = Regex(
        "<Event\\b([^>]*?)(?:/>|>(.*?)</Event\\s*>)",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    val out = ArrayList<ChapterMark>()
    streamRegex.findAll(manifest).forEach { stream ->
        val attrs = stream.groupValues[1]
        val body = stream.groupValues[2]
        val scheme = xmlAttribute(attrs, "schemeIdUri").orEmpty().lowercase()
        val isChapter = scheme.contains("chapter") || scheme.contains("toc") ||
            attrs.contains("chapter", ignoreCase = true) ||
            body.contains("chapter", ignoreCase = true) ||
            (scheme.contains("event") && !scheme.contains("scte") && !scheme.contains("ad"))
        if (!isChapter) return@forEach
        eventRegex.findAll(body).forEach { event ->
            if (out.size >= MAX_CHAPTER_COUNT) return@forEach
            val eventAttrs = event.groupValues[1]
            val timeMs = parseDashPresentationTime(
                xmlAttribute(eventAttrs, "presentationTime")
            ) ?: return@forEach
            val childText = event.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
            val rawTitle = xmlAttribute(eventAttrs, "messageData")
                ?: xmlAttribute(eventAttrs, "title")
                ?: childText
            val title = decodeDashEventTitle(rawTitle)
            out += ChapterMark(timeMs, normaliseChapterTitle(title))
        }
    }
    return normaliseChapters(out, 0L)
}

private fun parseQuotedAttributes(raw: String): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    val regex = Regex("([A-Za-z0-9-]+)=((?:\\\"[^\\\"]*\\\")|[^,]*)")
    regex.findAll(raw).forEach { match ->
        val key = match.groupValues[1].uppercase()
        val value = match.groupValues[2].trim().removeSurrounding("\"")
        out[key] = value
    }
    return out
}

private fun xmlAttribute(attrs: String, name: String): String? {
    val regex = Regex("(?:^|\\s)${Regex.escape(name)}\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    val match = regex.find(attrs) ?: return null
    return (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim().takeIf { it.isNotEmpty() }
}

private fun parseDashPresentationTime(raw: String?): Long? {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return null
    value.toDoubleOrNull()?.let { seconds ->
        if (!seconds.isFinite() || seconds < 0.0) return null
        return (seconds * 1000.0).roundToLong()
    }
    val match = Regex(
        "^P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:([\\d.]+)S)?)?$",
        RegexOption.IGNORE_CASE
    ).find(value) ?: return null
    if (match.groupValues.drop(1).all { it.isEmpty() }) return null
    val days = match.groupValues[1].toLongOrNull() ?: 0L
    val hours = match.groupValues[2].toLongOrNull() ?: 0L
    val minutes = match.groupValues[3].toLongOrNull() ?: 0L
    val seconds = match.groupValues[4].toDoubleOrNull() ?: 0.0
    val totalMs = ((days * 86_400.0) + (hours * 3_600.0) + (minutes * 60.0) + seconds) * 1000.0
    if (!totalMs.isFinite() || totalMs < 0.0) return null
    return totalMs.roundToLong()
}

private fun decodeDashEventTitle(raw: String?): String? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    val decoded = runCatching {
        Base64.getDecoder().decode(text).toString(Charsets.UTF_8)
    }.getOrNull() ?: runCatching {
        Base64.getUrlDecoder().decode(text).toString(Charsets.UTF_8)
    }.getOrNull()
    val printable = decoded?.takeIf { candidate ->
        candidate.isNotBlank() && !candidate.contains('\uFFFD')
    }
    return (printable ?: text).trim().takeIf { it.isNotEmpty() }
}

internal fun normaliseChapterTitle(title: String?): String? =
    title?.trim()?.take(MAX_CHAPTER_TITLE_CHARS)?.takeIf { it.isNotEmpty() }

internal fun normaliseChapters(marks: List<ChapterMark>, durationMs: Long): List<ChapterMark> {
    if (marks.isEmpty()) return emptyList()
    val cap = minOf(marks.size, MAX_CHAPTER_COUNT)
    val seen = HashSet<Long>(cap)
    val out = ArrayList<ChapterMark>(cap)
    val sorted = marks
        .map { mark ->
            mark.copy(
                timeMs = mark.timeMs.coerceAtLeast(0L),
                title = normaliseChapterTitle(mark.title)
            )
        }
        .sortedBy { mark -> mark.timeMs }
    for (mark in sorted) {
        if (out.size >= MAX_CHAPTER_COUNT) break
        if (durationMs > 0L && mark.timeMs >= durationMs) continue
        if (seen.add(mark.timeMs)) out += mark
    }
    return out
}

/**
 * The mark whose chapter contains [position], or null before the first one.
 * The strip's label and the badge's "now playing" line are both this rule.
 */
internal fun currentChapter(position: Long, marks: List<ChapterMark>): ChapterMark? =
    marks.lastOrNull { mark -> mark.timeMs <= position }

/**
 * The mark PREV goes to: the last one that starts more than a second before the
 * playhead. The grace is what makes PREV inside a chapter's first second go to
 * the chapter BEFORE it — otherwise the press would land on the chapter it is
 * already in and look like a no-op.
 */
internal fun prevChapterMark(position: Long, marks: List<ChapterMark>): ChapterMark? =
    marks.lastOrNull { mark -> mark.timeMs < position - PREV_GRACE_MS }

/** The mark NEXT goes to: the first one still ahead of the playhead. */
internal fun nextChapterMark(position: Long, marks: List<ChapterMark>): ChapterMark? =
    marks.firstOrNull { mark -> mark.timeMs > position }

/** PREV's grace window, in milliseconds. */
internal const val PREV_GRACE_MS = 1_000L

/**
 * Why a chapter read came back null.
 *
 * [NETWORK]: the bytes never arrived — timeout, refused request, a connection
 * that died mid-copy. [UNUSABLE]: the head arrived and carries no chapters this
 * reader can use. The distinction is [FrameRateProbe]'s, for the same reason: a
 * retry can fix the first and can never fix the second.
 */
internal enum class ChapterFailure { NETWORK, UNUSABLE }

/** What one fetch-and-parse pass produced. */
internal sealed interface ChapterLoad {

    /** The container answered: [marks] may be empty (a file with no chapters). */
    data class Marks(val marks: List<ChapterMark>) : ChapterLoad

    /** The bytes arrived and say nothing usable. Never retried, never cached. */
    data object Unusable : ChapterLoad

    /** The bytes never arrived. Not cached: the next play may read them. */
    data object Network : ChapterLoad
}

/**
 * The in-memory chapter results for the process, most-recently-used last and
 * bounded — the same shape as [FrameRateProbe]'s cache, and for the same reason:
 * a television stays up for days, and signed URLs rotate, so the honest hit is
 * "the same URL again inside one session".
 *
 * Both real answers are stored: a found list, and an empty list for a file that
 * has no chapters (a file does not gain chapters between plays). A null is
 * never stored — see [ChapterLoad].
 */
internal class ChapterCache(private val maxEntries: Int = 32) {

    private val lock = Any()

    private val entries = object : LinkedHashMap<String, List<ChapterMark>>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, List<ChapterMark>>?
        ): Boolean = size > maxEntries
    }

    /**
     * A cached answer, revalidated against the duration known NOW.
     *
     * The cache stores the container's raw marks; the duration filter is
     * applied on every read so a short first-play duration can never poison a
     * later play of the same file (C3).
     */
    fun get(url: String, durationMs: Long = 0L): List<ChapterMark>? = synchronized(lock) {
        val cached = entries[url] ?: return null
        normaliseChapters(cached, durationMs)
    }

    fun put(url: String, marks: List<ChapterMark>) {
        synchronized(lock) { entries[url] = marks }
    }

    fun size(): Int = synchronized(lock) { entries.size }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }
}

/**
 * One read, through [cache]: a hit answers without calling [load], a real
 * answer is stored, and a failure is not — so a network failure is retried on
 * the next play while an unreadable head is not (it would download the same
 * bytes for the same nothing).
 *
 * Pure apart from the suspend lambda, which is the seam a JVM test drives.
 */
internal suspend fun chapterReadCached(
    url: String,
    cache: ChapterCache,
    load: suspend () -> ChapterLoad,
    durationMs: Long = 0L
): ChapterLoad {
    cache.get(url, durationMs)?.let { cached -> return ChapterLoad.Marks(cached) }
    val loaded = try {
        load()
    } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        ChapterLoad.Network
    }
    if (loaded is ChapterLoad.Marks) cache.put(url, loaded.marks)
    return if (loaded is ChapterLoad.Marks) {
        ChapterLoad.Marks(normaliseChapters(loaded.marks, durationMs))
    } else {
        loaded
    }
}

// ── Matroska (EBML) ──────────────────────────────────────────────────────

/*
 * The walk is bounded on purpose: the Segment's top-level children are walked in
 * order and the walk STOPS at the first Cluster, because chasing gigabytes of
 * video for a handful of marks is not a chapter read.
 *
 * Stopping is no longer the end of the answer, though (spec 2026-12-08, F1).
 * Chapters are written before the media by well-behaved muxers, but the format
 * allows them anywhere, and a remuxer that appends them writes them AFTER the
 * clusters. Matroska's own answer to that is the SeekHead index at the front of
 * the Segment: it names the offset of each top-level element, Chapters
 * included. So the walk reads the SeekHead, and when it reaches the clusters
 * without having seen Chapters it answers [ChapterScan.Elsewhere] with the
 * indexed offset - the fetch half reads exactly that element. A file with
 * neither chapters in the head nor an index naming them is
 * [ChapterScan.Unindexed], a cannot-say, never a false-empty.
 *
 * Anything malformed is a null, never a throw: a truncated varint, an element
 * size that runs past the buffer, an absurd length. The only state that asks
 * for more bytes is [TruncatedHead], which the caller answers by extending the
 * head.
 */

private const val ID_EBML_HEADER = 0x1A45DFA3L
private const val ID_SEGMENT = 0x18538067L
internal const val ID_SEEK_HEAD = 0x114D9B74L
internal const val ID_SEEK = 0x4DBBL
internal const val ID_SEEK_ID = 0x53ABL
internal const val ID_SEEK_POSITION = 0x53ACL
private const val ID_INFO = 0x1549A966L
private const val ID_TIMESTAMP_SCALE = 0x2AD7B1L
private const val ID_CHAPTERS = 0x1043A770L
private const val ID_CLUSTER = 0x1F43B675L
private const val ID_EDITION_ENTRY = 0x45B9L
private const val ID_EDITION_FLAG_DEFAULT = 0x45DBL
private const val ID_CHAPTER_ATOM = 0xB6L
private const val ID_CHAPTER_TIME_START = 0x91L
private const val ID_CHAPTER_DISPLAY = 0x80L
private const val ID_CHAP_STRING = 0x85L
private const val ID_CHAP_LANGUAGE = 0x437CL
private const val ID_CHAPTER_FLAG_HIDDEN = 0x98L
private const val ID_CHAPTER_FLAG_ENABLED = 0x4598L
private const val MAX_CHAPTER_RECURSION_DEPTH = 16
private const val MAX_SAMPLE_TOTAL = 100_000
private const val MAX_SAMPLE_SIZE_BYTES = 16_777_216L

/** EBML's default TimestampScale: one timecode unit is one millisecond. */
internal const val MATROSKA_DEFAULT_TIMESTAMP_SCALE = 1_000_000L

/** The EBML magic at offset 0 of every Matroska file. */
internal const val MATROSKA_MAGIC = 0x1A45DFA3L

/** Nothing legitimate here is bigger than this; a bigger claim is garbage. */
private const val MAX_ELEMENT_BYTES = 16L * 1024L * 1024L

/** The bytes ran out mid-element: fetch more and scan again. */
private class TruncatedHead : RuntimeException()

/** These bytes are not that container, or are broken inside it. */
private class MalformedHead : RuntimeException()

/**
 * A cursor over one EBML buffer. Reads are big-endian; ids keep their marker
 * bits (that is what makes `0x1A45DFA3` the EBML header's id), sizes drop them.
 */
private class Ebml(private val data: ByteArray) {
    var pos: Long = 0L

    /** How many bytes this buffer actually holds. */
    val dataSize: Int get() = data.size

    fun eof(): Boolean = pos >= data.size.toLong()

    /** The next element id, marker bits included. */
    fun id(): Long {
        if (pos >= data.size) throw TruncatedHead()
        val first = data[pos.toInt()].toInt() and 0xFF
        val length = when {
            first and 0x80 != 0 -> 1
            first and 0x40 != 0 -> 2
            first and 0x20 != 0 -> 3
            first and 0x10 != 0 -> 4
            else -> throw MalformedHead()
        }
        return readBigEndian(length)
    }

    /** The next element's size; -1 for the "unknown size" encoding. */
    fun size(): Long {
        if (pos >= data.size) throw TruncatedHead()
        val first = data[pos.toInt()].toInt() and 0xFF
        val length = when {
            first and 0x80 != 0 -> 1
            first and 0x40 != 0 -> 2
            first and 0x20 != 0 -> 3
            first and 0x10 != 0 -> 4
            first and 0x08 != 0 -> 5
            first and 0x04 != 0 -> 6
            first and 0x02 != 0 -> 7
            first and 0x01 != 0 -> 8
            else -> throw MalformedHead()
        }
        val markerMask = (0xFF shr length) and 0xFF
        var value = (first and markerMask).toLong()
        var allOnes = value == markerMask.toLong()
        pos += 1
        for (i in 1 until length) {
            val byte = byte()
            value = (value shl 8) or byte.toLong()
            allOnes = allOnes && byte == 0xFF
        }
        return if (allOnes) -1L else value
    }

    /** An unsigned integer of [length] bytes (an EBML uint). */
    fun uint(length: Int): Long {
        if (length <= 0) return 0L
        if (length > 8) throw MalformedHead()
        var value = 0L
        repeat(length) { value = (value shl 8) or byte().toLong() }
        return value
    }

    /** [size] bytes as a fresh array; the whole element's payload. */
    fun bytes(size: Long): ByteArray {
        if (size < 0L || size > MAX_ELEMENT_BYTES) throw MalformedHead()
        val count = size.toInt()
        if (pos < 0L || pos > data.size.toLong() - count.toLong()) throw TruncatedHead()
        val start = pos.toInt()
        val out = data.copyOfRange(start, start + count)
        pos = safeAdd(pos, count.toLong())
        return out
    }

    /** Advances past an element's payload without reading it. */
    fun skip(size: Long) {
        if (size < 0L) throw MalformedHead()
        pos = safeAdd(pos, size)
    }

    /** An EBML uint whose declared byte count must fit in 0..8 bytes. */
    fun uintValue(size: Long): Long {
        if (size < 0L || size > 8L) throw MalformedHead()
        return uint(size.toInt())
    }

    private fun byte(): Int {
        if (pos >= data.size) throw TruncatedHead()
        val value = data[pos.toInt()].toInt() and 0xFF
        pos += 1
        return value
    }

    private fun readBigEndian(length: Int): Long {
        if (length <= 0 || length > 8 || pos < 0L ||
            pos > data.size.toLong() - length.toLong()
        ) throw TruncatedHead()
        var value = 0L
        repeat(length) { value = (value shl 8) or byte().toLong() }
        return value
    }
}

/**
 * Scans [bytes] as a Matroska file: the EBML header, then the Segment's own
 * children, bounded at the first cluster.
 *
 * [fileOffset] is the absolute file offset of [bytes]`[0]`, so an index entry
 * can be answered as an absolute offset by the fetch half. It is 0 for a head
 * read, which is the only case that has one.
 */
internal fun scanMatroska(bytes: ByteArray, fileOffset: Long = 0L): ChapterScan =
    try {
        val reader = Ebml(bytes)
        var result: ChapterScan? = null
        var sawSegment = false
        while (!reader.eof()) {
            val id = reader.id()
            val size = reader.size()
            if (id == ID_EBML_HEADER) {
                reader.skip(size)
                continue
            }
            if (id != ID_SEGMENT) {
                reader.skip(size)
                continue
            }
            sawSegment = true
            val segmentDataStart = safeAdd(fileOffset, reader.pos)
            val segmentEnd = if (size < 0L) {
                safeAdd(fileOffset, bytes.size.toLong())
            } else {
                safeAdd(reader.pos, size)
            }
            result = scanSegment(reader, segmentDataStart, segmentEnd)
            break
        }
        result ?: if (sawSegment) ChapterScan.Truncated else ChapterScan.Unreadable
    } catch (truncated: TruncatedHead) {
        ChapterScan.Truncated
    } catch (malformed: MalformedHead) {
        ChapterScan.Unreadable
    }

/**
 * One Segment's top-level children: Info (for its timescale), the SeekHead
 * index, then Chapters.
 *
 * [segmentDataStart] is the absolute file offset of the Segment's payload; a
 * SeekPosition is measured from it, so every indexed offset is answered as an
 * absolute one.
 */
private fun scanSegment(reader: Ebml, segmentDataStart: Long, segmentEnd: Long): ChapterScan {
    var timestampScale = MATROSKA_DEFAULT_TIMESTAMP_SCALE
    var chapters: List<ChapterMark>? = null
    var index: SeekIndex? = null
    while (reader.pos < segmentEnd) {
        if (reader.pos >= reader.dataSize) throw TruncatedHead()
        val id = reader.id()
        val size = reader.size()
        when (id) {
            ID_INFO -> {
                timestampScale = readTimestampScale(reader.bytes(size)) ?: timestampScale
            }
            ID_SEEK_HEAD -> {
                // The FIRST head is the one followed (F1): a later one is at
                // most a pointer to another, and one hop is enough.
                val found = readSeekHead(reader.bytes(size))
                if (index == null) index = found
            }
            ID_CHAPTERS -> {
                chapters = parseChapterElements(reader.bytes(size), timestampScale)
            }
            ID_CLUSTER -> {
                // The media starts here. Chapters were not in the head, so the
                // index decides: answer where they are, or say that the file
                // gave no answer at all.
                val found = chapters
                if (found != null) {
                    return ChapterScan.Marks(found)
                }
                val head = index
                if (head != null) {
                    if (head.chaptersAt != null || head.seekHeadAt != null) {
                        return ChapterScan.Elsewhere(
                            chaptersAt = head.chaptersAt?.let { safeAdd(segmentDataStart, it) },
                            infoAt = head.infoAt?.let { safeAdd(segmentDataStart, it) },
                            seekHeadAt = head.seekHeadAt?.let { safeAdd(segmentDataStart, it) },
                            timestampScale = timestampScale,
                            segmentDataStart = segmentDataStart,
                        )
                    }
                    // Walked, and the index names no Chapters: a real answer.
                    return ChapterScan.Marks(emptyList())
                }
                // Neither in the head nor indexed: cannot say.
                return ChapterScan.Unindexed
            }
            else -> reader.skip(size)
        }
    }
    return if (chapters != null || index != null) {
        ChapterScan.Marks(chapters.orEmpty())
    } else {
        ChapterScan.Unindexed
    }
}

/**
 * A SeekHead's entries: the requirements the fetch half may need, as offsets
 * from the Segment's payload start, plus one hop to a further SeekHead.
 */
internal data class SeekIndex(
    val chaptersAt: Long? = null,
    val infoAt: Long? = null,
    val seekHeadAt: Long? = null,
)

/** Every Seek entry the head names, by the id it points at (F1). */
internal fun readSeekHead(payload: ByteArray): SeekIndex {
    val reader = Ebml(payload)
    var chaptersAt: Long? = null
    var infoAt: Long? = null
    var seekHeadAt: Long? = null
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        if (id != ID_SEEK) {
            reader.skip(size)
            continue
        }
        val seek = Ebml(reader.bytes(size))
        var seekId: Long? = null
        var position: Long? = null
        while (!seek.eof()) {
            val childId = seek.id()
            val childSize = seek.size()
            when (childId) {
                ID_SEEK_ID -> seekId = seek.uintValue(childSize)
                ID_SEEK_POSITION -> position = seek.uintValue(childSize)
                else -> seek.skip(childSize)
            }
        }
        val at = position ?: continue
        when (seekId) {
            ID_CHAPTERS -> if (chaptersAt == null) chaptersAt = at
            ID_INFO -> if (infoAt == null) infoAt = at
            ID_SEEK_HEAD -> if (seekHeadAt == null) seekHeadAt = at
        }
    }
    return SeekIndex(chaptersAt = chaptersAt, infoAt = infoAt, seekHeadAt = seekHeadAt)
}

/**
 * The declared payload size of the EBML element at [offset] in [bytes]`[0]`, or
 * null when the header is not wholly inside the buffer.
 *
 * The fetch half uses it to read exactly a Chapters element it located through
 * the SeekHead instead of asking for a window and hoping.
 */
internal fun ebmlElementPayloadSize(bytes: ByteArray, offset: Int = 0): Long? {
    return try {
        val reader = Ebml(bytes)
        reader.pos = offset.toLong()
        reader.id()
        reader.size().takeIf { it >= 0L }
    } catch (truncated: TruncatedHead) {
        null
    } catch (malformed: MalformedHead) {
        null
    }
}

/**
 * Parses the Chapters element at [offset] in [bytes], with [timestampScale] from
 * the file's Info - the ranged-fetch half's entry point (F1).
 */
internal fun parseChaptersElementAt(
    bytes: ByteArray,
    offset: Int = 0,
    timestampScale: Long = MATROSKA_DEFAULT_TIMESTAMP_SCALE,
): List<ChapterMark>? {
    return try {
        val reader = Ebml(bytes)
        reader.pos = offset.toLong()
        val id = reader.id()
        if (id != ID_CHAPTERS) return null
        val size = reader.size()
        if (size < 0L || size > MAX_ELEMENT_BYTES) return null
        parseChapterElements(reader.bytes(size), timestampScale)
    } catch (truncated: TruncatedHead) {
        null
    } catch (malformed: MalformedHead) {
        null
    }
}

/**
 * The SeekHead element at [offset], parsed, or null when it is not one.
 *
 * Used for the one-hop case: a head whose first SeekHead points at a second one
 * (spec 2026-12-08, F1).
 */
internal fun parseSeekHeadAt(bytes: ByteArray, offset: Int = 0): SeekIndex? {
    return try {
        val reader = Ebml(bytes)
        reader.pos = offset.toLong()
        val id = reader.id()
        if (id != ID_SEEK_HEAD) return null
        val size = reader.size()
        if (size < 0L || size > MAX_ELEMENT_BYTES) return null
        readSeekHead(reader.bytes(size))
    } catch (truncated: TruncatedHead) {
        null
    } catch (malformed: MalformedHead) {
        null
    }
}

/** The TimestampScale declared by the Info element at [offset], or null. */
internal fun parseInfoTimestampScaleAt(bytes: ByteArray, offset: Int = 0): Long? {
    return try {
        val reader = Ebml(bytes)
        reader.pos = offset.toLong()
        val id = reader.id()
        if (id != ID_INFO) return null
        val size = reader.size()
        if (size < 0L || size > MAX_ELEMENT_BYTES) return null
        readTimestampScale(reader.bytes(size))
    } catch (truncated: TruncatedHead) {
        null
    } catch (malformed: MalformedHead) {
        null
    }
}

/** Info's TimestampScale, or null when it does not declare one. */
private fun readTimestampScale(info: ByteArray): Long? {
    val reader = Ebml(info)
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        if (id == ID_TIMESTAMP_SCALE) {
            return reader.uintValue(size).takeIf { it > 0L }
        }
        reader.skip(size)
    }
    return null
}

/**
 * The Chapters element's own children: one mark per ChapterAtom, the default
 * edition first (an edition flagged default is the one the file means; else the
 * first one written), nested atoms flattened in document order.
 */
private fun parseChapterElements(chapters: ByteArray, timestampScale: Long): List<ChapterMark> {
    val reader = Ebml(chapters)
    var defaultEdition: List<ChapterMark>? = null
    var firstEdition: List<ChapterMark>? = null
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        if (id != ID_EDITION_ENTRY) {
            reader.skip(size)
            continue
        }
        val edition = parseEdition(reader.bytes(size), timestampScale)
        if (edition.isDefault && defaultEdition == null) defaultEdition = edition.marks
        if (firstEdition == null) firstEdition = edition.marks
    }
    // Flattened depth-first by [parseChapterAtom], then sorted: a nested atom
    // may start anywhere, and the bar (and the PREV/NEXT rules) need start
    // order whatever the document's nesting looks like.
    return (defaultEdition ?: firstEdition ?: emptyList())
        .sortedBy { it.timeMs }
        .take(MAX_CHAPTER_COUNT)
}

private class Edition(val marks: List<ChapterMark>, val isDefault: Boolean)

/** One EditionEntry: its default flag and its atoms (nested ones flattened). */
private fun parseEdition(edition: ByteArray, timestampScale: Long): Edition {
    val reader = Ebml(edition)
    var isDefault = false
    val marks = ArrayList<ChapterMark>()
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        when (id) {
            ID_EDITION_FLAG_DEFAULT -> isDefault = reader.uintValue(size) != 0L
            ID_CHAPTER_ATOM -> {
                val atom = parseChapterAtom(reader.bytes(size), timestampScale, depth = 0)
                for (mark in atom) {
                    if (marks.size >= MAX_CHAPTER_COUNT) break
                    marks += mark
                }
            }
            else -> reader.skip(size)
        }
    }
    return Edition(marks, isDefault)
}

/** A ChapterDisplay: its ChapString and every language tag it declares. */
private data class ChapterDisplayEntry(val title: String?, val languages: List<String>)

/**
 * One ChapterAtom: its start time in timecode units (converted to ms through
 * the file's own TimestampScale), the best-language display as the title, and
 * any nested atoms after it.
 *
 * Hidden and disabled atoms are dropped, and recursion is bounded so a crafted
 * nesting fails as malformed instead of overflowing the stack.
 */
private fun parseChapterAtom(
    atom: ByteArray,
    timestampScale: Long,
    depth: Int
): List<ChapterMark> {
    if (depth > MAX_CHAPTER_RECURSION_DEPTH) throw MalformedHead()
    val reader = Ebml(atom)
    var startUnits: Long? = null
    var hidden = false
    var enabled = true
    val displays = ArrayList<ChapterDisplayEntry>()
    val nested = ArrayList<ChapterMark>()
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        when (id) {
            ID_CHAPTER_TIME_START -> startUnits = reader.uintValue(size)
            ID_CHAPTER_FLAG_HIDDEN -> hidden = reader.uintValue(size) != 0L
            ID_CHAPTER_FLAG_ENABLED -> enabled = reader.uintValue(size) != 0L
            ID_CHAPTER_DISPLAY -> displays += parseChapterDisplay(reader.bytes(size))
            ID_CHAPTER_ATOM -> {
                val child = parseChapterAtom(reader.bytes(size), timestampScale, depth + 1)
                for (mark in child) {
                    if (nested.size >= MAX_CHAPTER_COUNT) break
                    nested += mark
                }
            }
            else -> reader.skip(size)
        }
    }
    if (hidden || !enabled) return emptyList()
    val start = startUnits ?: return nested
    val mark = ChapterMark(
        timeMs = safeMul(start, timestampScale) / 1_000_000L,
        title = selectChapterTitle(displays)
    )
    if (nested.size >= MAX_CHAPTER_COUNT) return nested
    return listOf(mark) + nested
}

/** Parses every ChapString/ChapLanguage pair in one ChapterDisplay. */
private fun parseChapterDisplay(display: ByteArray): ChapterDisplayEntry {
    val reader = Ebml(display)
    var title: String? = null
    val languages = ArrayList<String>(1)
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        when (id) {
            ID_CHAP_STRING -> {
                val text = String(reader.bytes(size), Charsets.UTF_8)
                if (title == null) title = text
            }
            ID_CHAP_LANGUAGE -> {
                val language = String(reader.bytes(size), Charsets.UTF_8).trim()
                if (language.isNotEmpty()) languages += language
            }
            else -> reader.skip(size)
        }
    }
    return ChapterDisplayEntry(title, languages)
}

/**
 * Picks the English display when one declares it, else the first usable one.
 * Reading every display (rather than stopping at the first) is the C4 fix: the
 * old first-ChapterDisplay-wins rule could paint the German title on an
 * English file.
 */
private fun selectChapterTitle(displays: List<ChapterDisplayEntry>): String? {
    val usable = displays.mapNotNull { display ->
        normaliseChapterTitle(display.title)?.let { title -> display to title }
    }
    if (usable.isEmpty()) return null
    val english = usable.firstOrNull { (display, _) ->
        display.languages.any { language ->
            val tag = language.lowercase()
            tag == "en" || tag == "eng" || tag.startsWith("en-") || tag.startsWith("eng-")
        }
    }
    return (english ?: usable.first()).second
}

// ── MP4 (Nero `chpl`) ────────────────────────────────────────────────────

/*
 * MP4 chapters are not in the head by guarantee: they sit in the file's
 * `moov`, and a non-faststart file puts that box at the TAIL. So the head scan
 * answers one of three things — the marks, "walked whole, no `chpl`", or
 * `Truncated`, which for MP4 also means "the `moov` is not in this slice"; the
 * orchestrator then reads the tail and finds the box there.
 *
 * `chpl` is the Nero chapter list: version+flags, four reserved bytes, a count,
 * then per entry an 8-byte start in 1/10,000,000 s units, a one-byte title
 * length and the title's bytes.
 */

private const val BOX_MOOV = 0x6D6F6F76L
private const val BOX_UDTA = 0x75647461L
private const val BOX_META = 0x6D657461L
private const val BOX_CHPL = 0x6368706CL

// ── The QuickTime chapter track (spec 2026-12-08, F2) ─────────────────

private const val BOX_TRAK = 0x7472616BL
private const val BOX_TREF = 0x74726566L
private const val BOX_CHAP = 0x63686170L
private const val BOX_TKHD = 0x746B6864L
private const val BOX_EDTS = 0x65647473L
private const val BOX_ELST = 0x656C7374L
private const val BOX_MDIA = 0x6D646961L
private const val BOX_MDHD = 0x6D646864L
private const val BOX_MINF = 0x6D696E66L
private const val BOX_STBL = 0x7374626CL
private const val BOX_STTS = 0x73747473L
private const val BOX_STSZ = 0x7374737AL
private const val BOX_STSC = 0x73747363L
private const val BOX_STCO = 0x7374636FL
private const val BOX_CO64 = 0x636F3634L

/** The `ftyp` box's type — how an MP4 announces itself at offset 4. */
internal const val MP4_FTYP = 0x66747970L

/** The chapters-per-second unit of a `chpl` entry's start time. */
private const val CHPL_UNITS_PER_SECOND = 10_000_000L

/** Scans [bytes] as an MP4 from offset 0, through its top-level boxes. */
internal fun scanMp4(bytes: ByteArray): ChapterScan {
    return try {
        var pos = 0L
        val size = bytes.size.toLong()
        while (pos <= size - 8L) {
            val size32 = readU32(bytes, pos)
            val type = readU32(bytes, pos + 4)
            val headerSize = if (size32 == 1L) 16L else 8L
            val boxSize = when {
                size32 == 1L -> readU64(bytes, pos + 8)
                size32 == 0L -> size - pos
                else -> size32
            }
            if (boxSize < headerSize) return ChapterScan.Unreadable
            if (boxSize > size - pos) return ChapterScan.Truncated
            if (type == BOX_MOOV) {
                return parseMp4Moov(bytes, safeAdd(pos, headerSize), safeAdd(pos, boxSize))
            }
            pos = safeAdd(pos, boxSize)
        }
        // Every box present was walked and none was the `moov`: it lives later
        // in the file (the tail, on a non-faststart mux).
        ChapterScan.Truncated
    } catch (truncated: TruncatedHead) {
        ChapterScan.Truncated
    } catch (malformed: MalformedHead) {
        ChapterScan.Unreadable
    }
}

/**
 * Scans a complete `moov` box — header included — which is what the tail read
 * fetches once it knows where the box is (see [findMoovInTail]).
 */
internal fun parseMp4MoovBox(box: ByteArray): ChapterScan {
    return try {
        if (box.size < 8) return ChapterScan.Unreadable
        val size32 = readU32(box, 0L)
        val type = readU32(box, 4L)
        if (type != BOX_MOOV) return ChapterScan.Unreadable
        val headerSize = if (size32 == 1L) 16L else 8L
        val boxSize = when {
            size32 == 1L -> readU64(box, 8L)
            size32 == 0L -> box.size.toLong()
            else -> size32
        }
        if (boxSize < headerSize) return ChapterScan.Unreadable
        if (boxSize > box.size.toLong()) return ChapterScan.Truncated
        parseMp4Moov(box, headerSize, boxSize)
    } catch (truncated: TruncatedHead) {
        ChapterScan.Truncated
    } catch (malformed: MalformedHead) {
        ChapterScan.Unreadable
    }
}

/** The `moov` payload: `udta.chpl`, or `udta.meta.chpl` one level deeper. */
private fun parseMp4Moov(bytes: ByteArray, start: Long, end: Long): ChapterScan {
    var chpl: ChapterScan.Marks? = null
    var pos = start
    while (pos <= end - 8L) {
        val size32 = readU32(bytes, pos)
        val type = readU32(bytes, pos + 4)
        val headerSize = if (size32 == 1L) 16L else 8L
        val boxSize = when {
            size32 == 1L -> readU64(bytes, pos + 8)
            size32 == 0L -> end - pos
            else -> size32
        }
        if (boxSize < headerSize || boxSize > end - pos) return ChapterScan.Unreadable
        val boxEnd = safeAdd(pos, boxSize)
        if (type == BOX_UDTA) {
            val found = findChplIn(bytes, safeAdd(pos, headerSize), boxEnd)
            if (found != null && chpl == null) chpl = found
        }
        pos = boxEnd
    }
    // Nero `chpl` first, then the QuickTime chapter TRACK (F2): the other
    // standard MP4 chapter form, which lives in a text track another track's
    // `tref/chap` names. Times come from `stts` alone, so the marks are usable
    // with no further fetch; the titles live in the track's samples and are
    // read in by the fetch half when it still has budget.
    if (chpl != null) return chpl
    val samples = parseMp4ChapterSamples(bytes, start, end).orEmpty()
    return ChapterScan.Marks(mp4ChapterMarks(samples, window = null, windowStart = 0L))
}

/** One chapter sample of a QuickTime chapter track, in file terms. */
internal data class Mp4ChapterSample(val startMs: Long, val offset: Long, val size: Int)

/**
 * The QuickTime chapter track's samples - times from `stts`, and where each
 * sample's own bytes sit in the file (spec 2026-12-08, F2).
 *
 * [moovPayloadStart]/[moovPayloadEnd] bound the `moov` payload inside [bytes];
 * omit them and the box is located in the buffer.
 *
 * Null when the file carries no chapter track. An empty list is not returned for
 * a track with no samples; that track still has nothing to show.
 */
internal fun parseMp4ChapterSamples(
    bytes: ByteArray,
    moovPayloadStart: Long = -1L,
    moovPayloadEnd: Long = -1L,
): List<Mp4ChapterSample>? {
    return try {
        var start = moovPayloadStart
        var end = moovPayloadEnd
        if (start < 0L || end <= start) {
            var pos = 0L
            start = -1L
            end = -1L
            val fileSize = bytes.size.toLong()
            while (pos <= fileSize - 8L) {
                val size32 = readU32(bytes, pos)
                val type = readU32(bytes, pos + 4)
                val headerSize = if (size32 == 1L) 16L else 8L
                val boxSize = when {
                    size32 == 1L -> readU64(bytes, pos + 8)
                    size32 == 0L -> fileSize - pos
                    else -> size32
                }
                if (boxSize < headerSize || boxSize > fileSize - pos) break
                val boxEnd = safeAdd(pos, boxSize)
                if (type == BOX_MOOV) {
                    start = safeAdd(pos, headerSize)
                    end = boxEnd
                    break
                }
                pos = boxEnd
            }
            if (start < 0L || end <= start) return null
        }
        val traks = boxesIn(bytes, start, end).filter { it.type == BOX_TRAK }
        if (traks.isEmpty()) return null
        // The standard marker: another track's `tref/chap` names this track's id.
        val referenced = HashSet<Long>()
        traks.forEach { trak ->
            boxesIn(bytes, trak.payloadStart, trak.end)
                .filter { it.type == BOX_TREF }
                .forEach { tref ->
                    boxesIn(bytes, tref.payloadStart, tref.end)
                        .filter { it.type == BOX_CHAP }
                        .forEach { chap ->
                            if (chap.payloadStart + 4 <= chap.end) {
                                referenced += readU32(bytes, chap.payloadStart)
                            }
                        }
                }
        }
        if (referenced.isEmpty()) return null
        traks.forEach { trak ->
            val id = trackIdOf(bytes, trak) ?: return@forEach
            if (id !in referenced) return@forEach
            val samples = chapterSamplesOfTrak(bytes, trak)
            if (samples != null) return samples
        }
        null
    } catch (truncated: TruncatedHead) {
        null
    } catch (malformed: MalformedHead) {
        null
    }
}

/** One MP4 box: its type, where its payload starts, and where the box ends. */
private class Mp4Box(val type: Long, val payloadStart: Long, val end: Long)

/** The well-formed boxes of one range; stops at the first broken or overlong one. */
private fun boxesIn(bytes: ByteArray, start: Long, end: Long): List<Mp4Box> {
    val out = ArrayList<Mp4Box>()
    var pos = start
    while (pos <= end - 8L) {
        val size32 = readU32(bytes, pos)
        val type = readU32(bytes, pos + 4)
        val headerSize = if (size32 == 1L) 16L else 8L
        val boxSize = when {
            size32 == 1L -> readU64(bytes, pos + 8)
            size32 == 0L -> end - pos
            else -> size32
        }
        if (boxSize < headerSize || boxSize > end - pos) break
        val boxEnd = safeAdd(pos, boxSize)
        out += Mp4Box(type, safeAdd(pos, headerSize), boxEnd)
        pos = boxEnd
    }
    return out
}

/** The track's own id from its `tkhd`, or null when it has none. */
private fun trackIdOf(bytes: ByteArray, trak: Mp4Box): Long? {
    val tkhd = boxesIn(bytes, trak.payloadStart, trak.end).firstOrNull { it.type == BOX_TKHD }
        ?: return null
    val version = (bytes[tkhd.payloadStart.toInt()].toInt() and 0xFF)
    // version+flags are four bytes; v0 then has two 32-bit times before the id,
    // v1 two 64-bit ones.
    val idAt = tkhd.payloadStart + 4L + if (version == 1) 16L else 8L
    if (idAt + 4 > tkhd.end) return null
    return readU32(bytes, idAt)
}

/**
 * One chapter track's samples: `stts` for the times, `stsz`/`stsc`/`stco` for
 * where each sample's text lives, and a single-entry `elst` for the shift a
 * chapter track usually carries.
 *
 * A complex edit list is left unshifted rather than guessed (F2).
 */
private fun chapterSamplesOfTrak(bytes: ByteArray, trak: Mp4Box): List<Mp4ChapterSample>? {
    val mdia = boxesIn(bytes, trak.payloadStart, trak.end).firstOrNull { it.type == BOX_MDIA }
        ?: return null
    val mdiaChildren = boxesIn(bytes, mdia.payloadStart, mdia.end)
    val mdhd = mdiaChildren.firstOrNull { it.type == BOX_MDHD } ?: return null
    val timescale = timescaleOf(bytes, mdhd) ?: return null
    if (timescale <= 0L) return null
    val minf = mdiaChildren.firstOrNull { it.type == BOX_MINF } ?: return null
    val stbl = boxesIn(bytes, minf.payloadStart, minf.end).firstOrNull { it.type == BOX_STBL }
        ?: return null
    val stblChildren = boxesIn(bytes, stbl.payloadStart, stbl.end)
    val starts = sampleStartsMs(bytes, stblChildren.firstOrNull { it.type == BOX_STTS } ?: return null, timescale)
    val sizes = sampleSizes(bytes, stblChildren.firstOrNull { it.type == BOX_STSZ } ?: return null)
    val offsets = sampleOffsets(bytes, stblChildren, sizes)
    if (starts.isEmpty() || starts.size > MAX_CHAPTER_COUNT ||
        sizes.size != starts.size || offsets.size != starts.size
    ) {
        // A layout this reader cannot line up exactly is not a chapter list:
        // a wrong count would paint ticks the file does not have.
        return null
    }
    val shiftMs = editShiftMs(bytes, trak, timescale)
    return starts.indices.map { index ->
        Mp4ChapterSample(
            startMs = (starts[index] - shiftMs).coerceAtLeast(0L),
            offset = offsets[index],
            size = sizes[index]
        )
    }
}

/** `mdhd`'s media timescale. */
private fun timescaleOf(bytes: ByteArray, mdhd: Mp4Box): Long? {
    val version = (bytes[mdhd.payloadStart.toInt()].toInt() and 0xFF)
    val at = mdhd.payloadStart + if (version == 1) 20L else 12L
    if (at + 4 > mdhd.end) return null
    return readU32(bytes, at)
}

/**
 * Per-sample start times from `stts`, as milliseconds from the track's start.
 * Sample deltas are in media timescale units.
 */
private fun sampleStartsMs(bytes: ByteArray, stts: Mp4Box, timescale: Long): List<Long> {
    val countLong = readU32(bytes, stts.payloadStart + 4L)
    if (countLong < 0L || countLong > MAX_SAMPLE_TOTAL) throw MalformedHead()
    val count = countLong.toInt()
    var pos = stts.payloadStart + 8L
    val out = ArrayList<Long>()
    var units = 0L
    repeat(count) {
        if (pos > stts.end - 8L) return out
        val sampleCount = readU32(bytes, pos)
        val delta = readU32(bytes, pos + 4)
        pos += 8
        val room = (MAX_SAMPLE_TOTAL - out.size).toLong()
        val limited = sampleCount.coerceAtMost(room.coerceAtLeast(0L))
        var remaining = limited
        while (remaining > 0L) {
            out += safeMul(units, 1_000L) / timescale
            units = safeAdd(units, delta)
            remaining--
        }
        if (out.size >= MAX_SAMPLE_TOTAL) return out
    }
    return out
}

/** Every sample's size, from a uniform `stsz` or its table. */
private fun sampleSizes(bytes: ByteArray, stsz: Mp4Box): List<Int> {
    val uniform = readU32(bytes, stsz.payloadStart + 4L)
    val countLong = readU32(bytes, stsz.payloadStart + 8L)
    if (countLong < 0L) throw MalformedHead()
    val capped = countLong.coerceAtMost(MAX_SAMPLE_TOTAL.toLong()).toInt()
    if (uniform != 0L) {
        if (uniform > MAX_SAMPLE_SIZE_BYTES) throw MalformedHead()
        return List(capped) { uniform.toInt() }
    }
    var pos = stsz.payloadStart + 12L
    val out = ArrayList<Int>(capped)
    repeat(capped) {
        if (pos > stsz.end - 4L) return out
        val size = readU32(bytes, pos)
        out += size.coerceAtMost(MAX_SAMPLE_SIZE_BYTES).toInt()
        pos += 4
    }
    return out
}

/**
 * Every sample's absolute file offset, from `stsc` + `stco`/`co64` and the
 * sizes: a chunk names where its first sample starts, and each sibling follows
 * the one before by its own size.
 */
private fun sampleOffsets(
    bytes: ByteArray,
    stblChildren: List<Mp4Box>,
    sizes: List<Int>
): List<Long> {
    val stsc = stblChildren.firstOrNull { it.type == BOX_STSC } ?: return emptyList()
    val chunkOffsets = stblChildren.firstOrNull { it.type == BOX_STCO }?.let { readChunkOffsets(bytes, it, wide = false) }
        ?: stblChildren.firstOrNull { it.type == BOX_CO64 }?.let { readChunkOffsets(bytes, it, wide = true) }
        ?: return emptyList()
    val stscCountLong = readU32(bytes, stsc.payloadStart + 4L)
    if (stscCountLong < 0L) throw MalformedHead()
    val stscCount = stscCountLong.coerceAtMost(MAX_SAMPLE_TOTAL.toLong()).toInt()
    var pos = stsc.payloadStart + 8L
    // firstChunk is 1-based; a run says how many samples each chunk holds.
    val runs = ArrayList<Triple<Int, Int, Int>>()
    repeat(stscCount) {
        if (pos > stsc.end - 12L) return emptyList()
        val firstChunk = readU32(bytes, pos).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val samplesPerChunk = readU32(bytes, pos + 4)
            .coerceAtMost(MAX_SAMPLE_TOTAL.toLong()).toInt()
        pos += 12
        runs += Triple(firstChunk, samplesPerChunk, 0)
    }
    if (runs.isEmpty()) return emptyList()
    val out = ArrayList<Long>(sizes.size)
    var sampleIndex = 0
    chunkOffsets.forEachIndexed { chunkIndex, chunkOffset ->
        if (out.size >= sizes.size) return out
        val chunkNumber = chunkIndex + 1
        val run = runs.lastOrNull { it.first <= chunkNumber } ?: return@forEachIndexed
        var cursor = chunkOffset
        repeat(run.second) {
            if (sampleIndex >= sizes.size) return out
            out += cursor
            cursor = safeAdd(cursor, sizes[sampleIndex].toLong())
            sampleIndex++
        }
    }
    return out
}

/** A `stco`/`co64` table's chunk offsets. */
private fun readChunkOffsets(bytes: ByteArray, box: Mp4Box, wide: Boolean): List<Long> {
    val countLong = readU32(bytes, box.payloadStart + 4L)
    if (countLong < 0L) throw MalformedHead()
    val count = countLong.coerceAtMost(MAX_SAMPLE_TOTAL.toLong()).toInt()
    var pos = box.payloadStart + 8L
    val out = ArrayList<Long>(count)
    repeat(count) {
        val width = if (wide) 8L else 4L
        if (pos > box.end - width) return out
        out += if (wide) readU64(bytes, pos) else readU32(bytes, pos)
        pos += width
    }
    return out
}

/**
 * The shift a single-entry edit list applies, in milliseconds.
 *
 * Chapter tracks are written with a media-time offset of 0 for the track's own
 * timeline, and files that put mediaTime > 0 mean "this track starts that far
 * into the media". A list with more than one entry is left alone: a complex
 * edit list is not a single shift, and guessing one would be worse than none.
 */
private fun editShiftMs(bytes: ByteArray, trak: Mp4Box, timescale: Long): Long {
    return try {
        val edts = boxesIn(bytes, trak.payloadStart, trak.end).firstOrNull { it.type == BOX_EDTS }
            ?: return 0L
        val elst = boxesIn(bytes, edts.payloadStart, edts.end).firstOrNull { it.type == BOX_ELST }
            ?: return 0L
        val version = (bytes[elst.payloadStart.toInt()].toInt() and 0xFF)
        val entryCountLong = readU32(bytes, elst.payloadStart + 4L)
        if (entryCountLong < 0L || entryCountLong > Int.MAX_VALUE) return 0L
        val entryCount = entryCountLong.toInt()
        if (entryCount != 1) return 0L
        val mediaTimeAt = if (version == 1) elst.payloadStart + 8L + 8L else elst.payloadStart + 8L + 4L
        if (mediaTimeAt + 4 > elst.end) return 0L
        val mediaTime = if (version == 1) {
            if (mediaTimeAt + 8 > elst.end) return 0L else readU64(bytes, mediaTimeAt)
        } else {
            readU32(bytes, mediaTimeAt)
        }
        if (mediaTime <= 0L) 0L else safeMul(mediaTime, 1_000L) / timescale
    } catch (truncated: TruncatedHead) {
        0L
    } catch (malformed: MalformedHead) {
        0L
    }
}

/**
 * The marks a chapter track's samples make, with titles decoded from [window]
 * when it covers them (see [mp4ChapterTitleWindow]).
 *
 * A sample the window does not cover keeps `title = null`: a title fetch that
 * failed or was skipped degrades to untitled marks, never to no marks (F2).
 */
internal fun mp4ChapterMarks(
    samples: List<Mp4ChapterSample>,
    window: ByteArray?,
    windowStart: Long
): List<ChapterMark> = samples.take(MAX_CHAPTER_COUNT).map { sample ->
    ChapterMark(
        timeMs = sample.startMs,
        title = window?.let { bytes ->
            val at = sample.offset - windowStart
            if (at < 0L || sample.size <= 0 || at > bytes.size.toLong() - sample.size.toLong()) {
                null
            } else {
                decodeQuickTimeTitle(bytes.copyOfRange(at.toInt(), at.toInt() + sample.size))
                    ?.take(MAX_CHAPTER_TITLE_CHARS)
            }
        }
    )
}

/**
 * The one range that holds every chapter sample's bytes, or null when it is
 * bigger than [cap] (a title read is a nicety, never a download).
 */
internal fun mp4ChapterTitleWindow(
    samples: List<Mp4ChapterSample>,
    cap: Long
): Pair<Long, Long>? {
    if (samples.isEmpty()) return null
    val start = samples.minOf { it.offset }
    val end = samples.maxOf { safeAdd(it.offset, it.size.toLong()) }
    if (start < 0L || end <= start || end - start > cap) return null
    return start to end - 1L
}

/**
 * One QuickTime text sample as a title: a 16-bit big-endian length, then that
 * many UTF-8 bytes. A sample whose prefix does not fit is decoded whole with
 * trailing NULs trimmed, which is how some muxers write it.
 */
internal fun decodeQuickTimeTitle(sample: ByteArray): String? {
    if (sample.isEmpty()) return null
    var text: String = if (sample.size > 2) {
        val length = ((sample[0].toInt() and 0xFF) shl 8) or (sample[1].toInt() and 0xFF)
        if (length > 0 && length <= sample.size - 2) {
            String(sample, 2, length, Charsets.UTF_8)
        } else {
            String(sample, Charsets.UTF_8)
        }
    } else {
        String(sample, Charsets.UTF_8)
    }
    text = text.trim('\u0000').trim()
    // A style atom or a stray control byte is not a title.
    if (text.any { it.code in 1..31 }) {
        text = text.filter { it.code !in 1..31 }
    }
    return text.takeIf { it.isNotBlank() }?.take(MAX_CHAPTER_TITLE_CHARS)
}

/** Looks for `chpl` in a `udta`, directly or under its `meta`. */
private fun findChplIn(
    bytes: ByteArray,
    start: Long,
    end: Long,
    depth: Int = 0
): ChapterScan.Marks? {
    if (depth > MAX_CHAPTER_RECURSION_DEPTH) return null
    var pos = start
    while (pos <= end - 8L) {
        val size32 = readU32(bytes, pos)
        val type = readU32(bytes, pos + 4)
        val headerSize = if (size32 == 1L) 16L else 8L
        val boxSize = when {
            size32 == 1L -> readU64(bytes, pos + 8)
            size32 == 0L -> end - pos
            else -> size32
        }
        if (boxSize < headerSize || boxSize > end - pos) return null
        val boxEnd = safeAdd(pos, boxSize)
        if (type == BOX_CHPL) {
            return ChapterScan.Marks(parseChpl(bytes, safeAdd(pos, headerSize), boxEnd))
        }
        if (type == BOX_META) {
            // `meta` is a FullBox: four bytes of version/flags before its
            // children, which is why this descent skips them.
            findChplIn(bytes, safeAdd(safeAdd(pos, headerSize), 4L), boxEnd, depth + 1)
                ?.let { return it }
        }
        pos = boxEnd
    }
    return null
}

/** The Nero chapter list itself. */
private fun parseChpl(bytes: ByteArray, start: Long, end: Long): List<ChapterMark> {
    // version+flags (4), reserved (4), count (1).
    if (start < 0L || end < start || end - start < 9L) throw MalformedHead()
    val countAt = safeAdd(start, 8L)
    if (countAt > end - 1L) throw MalformedHead()
    var pos = safeAdd(start, 9L)
    if (pos > end) throw MalformedHead()
    val count = (bytes[countAt.toInt()].toInt() and 0xFF)
    val marks = ArrayList<ChapterMark>(minOf(count, MAX_CHAPTER_COUNT))
    for (index in 0 until count) {
        if (marks.size >= MAX_CHAPTER_COUNT) break
        if (pos > end - 9L) throw MalformedHead()
        val units = readU64(bytes, pos)
        val titleLength = (bytes[safeAdd(pos, 8L).toInt()].toInt() and 0xFF)
        pos = safeAdd(pos, 9L)
        if (pos > end - titleLength.toLong()) throw MalformedHead()
        val title = decodeChplTitle(bytes, pos.toInt(), titleLength)
        pos = safeAdd(pos, titleLength.toLong())
        marks += ChapterMark(
            timeMs = units / (CHPL_UNITS_PER_SECOND / 1_000L),
            title = normaliseChapterTitle(title)
        )
    }
    return marks
}

/**
 * A `chpl` title's bytes. The format is documented as UTF-8 and every muxer
 * this app has met writes it that way; a title whose bytes decode to control
 * characters is re-read as UTF-16BE, which is the other encoding the box is
 * seen with in the wild.
 */
private fun decodeChplTitle(bytes: ByteArray, start: Int, length: Int): String? {
    if (length <= 0) return null
    val slice = bytes.copyOfRange(start, start + length)
    val utf8 = String(slice, Charsets.UTF_8)
    val hasControl = utf8.any { ch -> ch.code in 1..31 }
    val text = if (hasControl) String(slice, Charsets.UTF_16BE) else utf8
    return normaliseChapterTitle(text)
}

/**
 * Where a `moov` box sits in a file, from a scan of the file's tail.
 *
 * [start] is the box's first header byte and [endExclusive] one past its last,
 * so the orchestrator can fetch exactly `bytes=start-<endExclusive-1>` when the
 * box is bigger than the tail window.
 */
internal data class Mp4MoovSpan(val start: Long, val endExclusive: Long)

/**
 * Finds the `moov` in a tail window of [tail] that begins at absolute
 * [windowStart], for a file of [fileSize] bytes — or null when this window
 * does not hold one.
 *
 * The walk is backwards in spirit and forwards in code: every occurrence of the
 * box type is checked against the size field in front of it, and only a box
 * whose declared end fits inside the file is accepted. The candidate that ends
 * exactly at the file's end wins (the last top-level box, which is what a
 * non-faststart mux writes), and a box that merely fits is the fallback — a
 * `moov` followed by a small `free` tail is not worth a second look.
 */
internal fun findMoovInTail(tail: ByteArray, windowStart: Long, fileSize: Long): Mp4MoovSpan? {
    if (tail.size < 8) return null
    var fallback: Mp4MoovSpan? = null
    try {
        var index = 0
        while (index + 8 <= tail.size) {
            val size32 = readU32(tail, index.toLong())
            val type = readU32(tail, index.toLong() + 4L)
            if (type == BOX_MOOV) {
                val headerStart = windowStart + index
                val headerSize = if (size32 == 1L) 16L else 8L
                val boxSize = when {
                    size32 == 1L ->
                        if (index + 16 <= tail.size) readU64(tail, index.toLong() + 8L) else -1L
                    size32 == 0L -> fileSize - headerStart
                    else -> size32
                }
                val end = safeAdd(headerStart, boxSize)
                if (boxSize >= headerSize && boxSize <= fileSize - headerStart &&
                    end > headerStart && end <= fileSize
                ) {
                    val span = Mp4MoovSpan(headerStart, end)
                    if (end == fileSize) return span
                    if (fallback == null) fallback = span
                }
            }
            index += 1
        }
    } catch (truncated: TruncatedHead) {
        return fallback
    }
    return fallback
}

/** Whether [bytes] start with the EBML magic. */
internal fun looksLikeMatroska(bytes: ByteArray): Boolean =
    bytes.size >= 4 && (readU32(bytes, 0L) and 0xFFFFFFFFL) == MATROSKA_MAGIC

/** Whether [bytes] carry an MP4 `ftyp` box at offset 4. */
internal fun looksLikeMp4(bytes: ByteArray): Boolean =
    bytes.size >= 8 && readU32(bytes, 4L) == MP4_FTYP

private fun readU32(bytes: ByteArray, offset: Long): Long {
    if (offset < 0L || offset > bytes.size.toLong() - 4L) throw TruncatedHead()
    var value = 0L
    for (i in 0 until 4) {
        value = (value shl 8) or (bytes[(offset + i).toInt()].toLong() and 0xFF)
    }
    return value
}

private fun readU64(bytes: ByteArray, offset: Long): Long {
    if (offset < 0L || offset > bytes.size.toLong() - 8L) throw TruncatedHead()
    var value = 0L
    for (i in 0 until 8) {
        value = (value shl 8) or (bytes[(offset + i).toInt()].toLong() and 0xFF)
    }
    return value
}

/** Saturating add: a forged container size can never wrap into a negative offset. */
private fun safeAdd(a: Long, b: Long): Long {
    if (b > 0L && a > Long.MAX_VALUE - b) return Long.MAX_VALUE
    if (b < 0L && a < Long.MIN_VALUE - b) return Long.MIN_VALUE
    return a + b
}

/** Saturating multiply: timestamp units times scale must not wrap. */
private fun safeMul(a: Long, b: Long): Long {
    if (a == 0L || b == 0L) return 0L
    if (a > 0L && b > 0L && a > Long.MAX_VALUE / b) return Long.MAX_VALUE
    if (a < 0L && b > 0L && a < Long.MIN_VALUE / b) return Long.MIN_VALUE
    return a * b
}
