package com.kennyb1201.kbstream.ui.player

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
internal fun normaliseChapters(marks: List<ChapterMark>, durationMs: Long): List<ChapterMark> {
    if (marks.isEmpty()) return emptyList()
    val seen = HashSet<Long>(marks.size)
    return marks
        .map { mark -> mark.copy(timeMs = mark.timeMs.coerceAtLeast(0L)) }
        .sortedBy { mark -> mark.timeMs }
        .filter { mark -> durationMs <= 0L || mark.timeMs <= durationMs }
        .filter { mark -> seen.add(mark.timeMs) }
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

    fun get(url: String): List<ChapterMark>? = synchronized(lock) { entries[url] }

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
    load: suspend () -> ChapterLoad
): ChapterLoad {
    cache.get(url)?.let { cached -> return ChapterLoad.Marks(cached) }
    val loaded = try {
        load()
    } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        ChapterLoad.Network
    }
    if (loaded is ChapterLoad.Marks) cache.put(url, loaded.marks)
    return loaded
}

// ── Matroska (EBML) ──────────────────────────────────────────────────────

/*
 * The walk is bounded on purpose. A Matroska file's Chapters element sits
 * before its clusters in every well-formed file (the muxer writes the metadata
 * up front), so the reader walks the Segment's top-level children in order and
 * STOPS at the first Cluster: a file that puts chapters after the media is
 * pathological, and chasing it means ranged-reading gigabytes of video to find
 * a handful of marks. Such a file reads as "no chapters" — today's chrome.
 *
 * Anything malformed is a null, never a throw: a truncated varint, an element
 * size that runs past the buffer, an absurd length. The only state that asks
 * for more bytes is [TruncatedHead], which the caller answers by extending the
 * head.
 */

private const val ID_EBML_HEADER = 0x1A45DFA3L
private const val ID_SEGMENT = 0x18538067L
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
        if (pos + count > data.size) throw TruncatedHead()
        val out = data.copyOfRange(pos.toInt(), pos.toInt() + count)
        pos += count
        return out
    }

    /** Advances past an element's payload without reading it. */
    fun skip(size: Long) {
        if (size < 0L || size > MAX_ELEMENT_BYTES) throw MalformedHead()
        pos += size
    }

    private fun byte(): Int {
        if (pos >= data.size) throw TruncatedHead()
        val value = data[pos.toInt()].toInt() and 0xFF
        pos += 1
        return value
    }

    private fun readBigEndian(length: Int): Long {
        if (pos + length > data.size) throw TruncatedHead()
        var value = 0L
        repeat(length) { value = (value shl 8) or byte().toLong() }
        return value
    }
}

/**
 * Scans [bytes] as a Matroska file: the EBML header, then the Segment's own
 * children, bounded at the first cluster.
 */
internal fun scanMatroska(bytes: ByteArray): ChapterScan =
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
            val segmentEnd = if (size < 0L) bytes.size.toLong() else reader.pos + size
            result = scanSegment(reader, segmentEnd)
            break
        }
        result ?: if (sawSegment) ChapterScan.Truncated else ChapterScan.Unreadable
    } catch (truncated: TruncatedHead) {
        ChapterScan.Truncated
    } catch (malformed: MalformedHead) {
        ChapterScan.Unreadable
    }

/** One Segment's top-level children: Info first (for its timescale), then Chapters. */
private fun scanSegment(reader: Ebml, segmentEnd: Long): ChapterScan {
    var timestampScale = MATROSKA_DEFAULT_TIMESTAMP_SCALE
    var chapters: List<ChapterMark>? = null
    while (reader.pos < segmentEnd) {
        if (reader.pos >= reader.dataSize) throw TruncatedHead()
        val id = reader.id()
        val size = reader.size()
        when (id) {
            ID_INFO -> {
                timestampScale = readTimestampScale(reader.bytes(size)) ?: timestampScale
            }
            ID_CHAPTERS -> {
                chapters = parseChapterElements(reader.bytes(size), timestampScale)
            }
            // Chapters live before the media in every well-formed file; a file
            // that puts them after is read as "no chapters" rather than chased
            // through gigabytes.
            ID_CLUSTER -> return ChapterScan.Marks(chapters.orEmpty())
            else -> reader.skip(size)
        }
    }
    return ChapterScan.Marks(chapters.orEmpty())
}

/** Info's TimestampScale, or null when it does not declare one. */
private fun readTimestampScale(info: ByteArray): Long? {
    val reader = Ebml(info)
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        if (id == ID_TIMESTAMP_SCALE) {
            return reader.uint(size.toInt()).takeIf { it > 0L }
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
    return (defaultEdition ?: firstEdition ?: emptyList()).sortedBy { it.timeMs }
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
            ID_EDITION_FLAG_DEFAULT -> isDefault = reader.uint(size.toInt()) != 0L
            ID_CHAPTER_ATOM -> marks += parseChapterAtom(reader.bytes(size), timestampScale)
            else -> reader.skip(size)
        }
    }
    return Edition(marks, isDefault)
}

/**
 * One ChapterAtom: its start time in timecode units (converted to ms through
 * the file's own TimestampScale), the first ChapString of its display as the
 * title when it has one, and any nested atoms after it.
 */
private fun parseChapterAtom(atom: ByteArray, timestampScale: Long): List<ChapterMark> {
    val reader = Ebml(atom)
    var startUnits: Long? = null
    var title: String? = null
    val nested = ArrayList<ChapterMark>()
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        when (id) {
            ID_CHAPTER_TIME_START -> startUnits = reader.uint(size.toInt())
            ID_CHAPTER_DISPLAY -> title = title ?: readChapString(reader.bytes(size))
            ID_CHAPTER_ATOM -> nested += parseChapterAtom(reader.bytes(size), timestampScale)
            else -> reader.skip(size)
        }
    }
    val start = startUnits ?: return nested
    val mark = ChapterMark(
        timeMs = start * timestampScale / 1_000_000L,
        title = title?.takeIf { it.isNotBlank() }
    )
    return listOf(mark) + nested
}

/** A ChapterDisplay's first ChapString, decoded as UTF-8. */
private fun readChapString(display: ByteArray): String? {
    val reader = Ebml(display)
    while (!reader.eof()) {
        val id = reader.id()
        val size = reader.size()
        if (id == ID_CHAP_STRING) {
            return String(reader.bytes(size), Charsets.UTF_8)
        }
        reader.skip(size)
    }
    return null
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

/** The `ftyp` box's type — how an MP4 announces itself at offset 4. */
internal const val MP4_FTYP = 0x66747970L

/** The chapters-per-second unit of a `chpl` entry's start time. */
private const val CHPL_UNITS_PER_SECOND = 10_000_000L

/** Scans [bytes] as an MP4 from offset 0, through its top-level boxes. */
internal fun scanMp4(bytes: ByteArray): ChapterScan {
    return try {
        var pos = 0L
        while (pos + 8L <= bytes.size.toLong()) {
            val size32 = readU32(bytes, pos)
            val type = readU32(bytes, pos + 4)
            val headerSize = if (size32 == 1L) 16L else 8L
            val boxSize = when {
                size32 == 1L -> readU64(bytes, pos + 8)
                size32 == 0L -> bytes.size.toLong() - pos
                else -> size32
            }
            if (boxSize < headerSize) return ChapterScan.Unreadable
            if (pos + boxSize > bytes.size.toLong()) return ChapterScan.Truncated
            if (type == BOX_MOOV) {
                return parseMp4Moov(bytes, pos + headerSize, pos + boxSize)
            }
            pos += boxSize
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
        parseMp4Moov(box, headerSize, minOf(boxSize, box.size.toLong()))
    } catch (truncated: TruncatedHead) {
        ChapterScan.Truncated
    } catch (malformed: MalformedHead) {
        ChapterScan.Unreadable
    }
}

/** The `moov` payload: `udta.chpl`, or `udta.meta.chpl` one level deeper. */
private fun parseMp4Moov(bytes: ByteArray, start: Long, end: Long): ChapterScan {
    var pos = start
    while (pos + 8L <= end) {
        val size32 = readU32(bytes, pos)
        val type = readU32(bytes, pos + 4)
        val headerSize = if (size32 == 1L) 16L else 8L
        val boxSize = when {
            size32 == 1L -> readU64(bytes, pos + 8)
            size32 == 0L -> end - pos
            else -> size32
        }
        if (boxSize < headerSize) return ChapterScan.Unreadable
        val boxEnd = pos + boxSize
        if (boxEnd > end) return ChapterScan.Unreadable
        if (type == BOX_UDTA) {
            val found = findChplIn(bytes, pos + headerSize, boxEnd)
            if (found != null) return found
        }
        pos = boxEnd
    }
    // A `moov` this reader walked whole carries no chapter list.
    return ChapterScan.Marks(emptyList())
}

/** Looks for `chpl` in a `udta`, directly or under its `meta`. */
private fun findChplIn(bytes: ByteArray, start: Long, end: Long): ChapterScan.Marks? {
    var pos = start
    while (pos + 8L <= end) {
        val size32 = readU32(bytes, pos)
        val type = readU32(bytes, pos + 4)
        val headerSize = if (size32 == 1L) 16L else 8L
        val boxSize = when {
            size32 == 1L -> readU64(bytes, pos + 8)
            size32 == 0L -> end - pos
            else -> size32
        }
        if (boxSize < headerSize) return null
        val boxEnd = pos + boxSize
        if (boxEnd > end) return null
        if (type == BOX_CHPL) {
            return ChapterScan.Marks(parseChpl(bytes, pos + headerSize, boxEnd))
        }
        if (type == BOX_META) {
            // `meta` is a FullBox: four bytes of version/flags before its
            // children, which is why this descent skips them.
            findChplIn(bytes, pos + headerSize + 4L, boxEnd)?.let { return it }
        }
        pos = boxEnd
    }
    return null
}

/** The Nero chapter list itself. */
private fun parseChpl(bytes: ByteArray, start: Long, end: Long): List<ChapterMark> {
    // version+flags (4), reserved (4), count (1).
    var pos = start + 9L
    if (pos > end) throw MalformedHead()
    val count = (bytes[(start + 8L).toInt()].toInt() and 0xFF)
    val marks = ArrayList<ChapterMark>(count)
    repeat(count) {
        if (pos + 9L > end) throw MalformedHead()
        val units = readU64(bytes, pos)
        val titleLength = (bytes[(pos + 8L).toInt()].toInt() and 0xFF)
        pos += 9L
        if (pos + titleLength > end) throw MalformedHead()
        val title = decodeChplTitle(bytes, pos.toInt(), titleLength)
        pos += titleLength
        marks += ChapterMark(
            timeMs = units / (CHPL_UNITS_PER_SECOND / 1_000L),
            title = title?.takeIf { it.isNotBlank() }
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
    return if (hasControl) String(slice, Charsets.UTF_16BE) else utf8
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
                val end = headerStart + boxSize
                if (boxSize >= headerSize && end > headerStart && end <= fileSize) {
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
    if (offset < 0L || offset + 4 > bytes.size) throw TruncatedHead()
    var value = 0L
    for (i in 0 until 4) {
        value = (value shl 8) or (bytes[(offset + i).toInt()].toLong() and 0xFF)
    }
    return value
}

private fun readU64(bytes: ByteArray, offset: Long): Long {
    if (offset < 0L || offset + 8 > bytes.size) throw TruncatedHead()
    var value = 0L
    for (i in 0 until 8) {
        value = (value shl 8) or (bytes[(offset + i).toInt()].toLong() and 0xFF)
    }
    return value
}
