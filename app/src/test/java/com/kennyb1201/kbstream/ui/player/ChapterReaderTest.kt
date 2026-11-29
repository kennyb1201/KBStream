package com.kennyb1201.kbstream.ui.player

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The container-level chapter reader (spec 2026-11-29, "Exo chapter marks").
 *
 * These are hand-built containers — a minimal Matroska with one edition and
 * three atoms (one nested), and a minimal MP4 with a `moov.udta.chpl` — so the
 * rules are tested against bytes rather than against a device. The reader is
 * pure for exactly this reason, the same seam `FrameRateProbe.trackReader`
 * gives the AFR probe.
 *
 * What is pinned: the ms conversion runs through the file's own TimestampScale;
 * the walk stops at the first cluster instead of chasing media; a truncated
 * buffer is "cannot say" (so the orchestrator fetches more) while a walked file
 * with no Chapters is an empty list (so it is cached as "no chapters"); a
 * malformed container is null, never a throw; `chpl` titles survive, including
 * an untitled chapter; and the three seek rules (current / PREV with its one
 * second of grace / NEXT) land on the right mark.
 */
class ChapterReaderTest {

    // ── Matroska ────────────────────────────────────────────────────

    @Test
    fun `a Matroska file's chapters come out in document order, nested one included`() {
        val bytes = matroska(chapters = chaptersElement(defaultEdition = true), scale = 1_000_000L)
        assertEquals(
            listOf(
                ChapterMark(0L, "Intro"),
                ChapterMark(5_000L, "Part Two"),
                ChapterMark(6_000L, "Nested")
            ),
            parseMatroskaChapters(bytes)
        )
    }

    @Test
    fun `the file's own TimestampScale converts the times`() {
        // One timecode unit is 2 ms at this scale, so 5,000 units are 10 s.
        val bytes = matroska(chapters = chaptersElement(defaultEdition = true), scale = 2_000_000L)
        assertEquals(
            listOf(0L, 10_000L, 12_000L),
            parseMatroskaChapters(bytes)?.map { it.timeMs }
        )
    }

    @Test
    fun `the default edition wins over the one written first`() {
        val other = edition(default = false, startUnits = 0L, title = "Other")
        val default = edition(default = true, startUnits = 7_000L, title = "Default")
        val bytes = matroska(chapters = element(ID_CHAPTERS, other + default), scale = 1_000_000L)
        assertEquals(listOf(ChapterMark(7_000L, "Default")), parseMatroskaChapters(bytes))
    }

    @Test
    fun `a Chapters element after the first cluster reads as no chapters`() {
        // Pathological muxing: the walk stops at the cluster rather than
        // ranged-reading the media to find the metadata behind it.
        val bytes = matroska(
            chapters = clusterElement() + chaptersElement(defaultEdition = true),
            scale = 1_000_000L
        )
        assertEquals(emptyList<ChapterMark>(), parseMatroskaChapters(bytes))
    }

    @Test
    fun `a file with no Chapters element reads as no chapters, not as a failure`() {
        val bytes = matroska(chapters = ByteArray(0), scale = 1_000_000L)
        assertEquals(emptyList<ChapterMark>(), parseMatroskaChapters(bytes))
    }

    @Test
    fun `a truncated element is cannot-say, not a throw`() {
        val whole = matroska(chapters = chaptersElement(defaultEdition = true), scale = 1_000_000L)
        // Cut inside the Chapters element: the head needs more bytes.
        val cut = whole.copyOfRange(0, whole.size - 20)
        assertNull(parseMatroskaChapters(cut))
    }

    @Test
    fun `bytes that are not Matroska at all are cannot-say`() {
        assertNull(parseMatroskaChapters(byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05)))
    }

    // ── MP4 ─────────────────────────────────────────────────────────

    @Test
    fun `an MP4 chpl yields its marks and keeps an untitled chapter untitled`() {
        val bytes = mp4WithChpl(
            entries = listOf(0L to "Chapter One", 10_000_000L to null)
        )
        assertEquals(
            listOf(ChapterMark(0L, "Chapter One"), ChapterMark(1_000L, null)),
            parseMp4Chapters(bytes)
        )
    }

    @Test
    fun `a moov without a chpl reads as no chapters`() {
        val moov = box(TYPE_MOOV, box(TYPE_UDTA, ByteArray(0)))
        val bytes = box(TYPE_FTYP, byteArrayOf(0x69, 0x73, 0x6F, 0x6D)) + moov
        assertEquals(emptyList<ChapterMark>(), parseMp4Chapters(bytes))
    }

    @Test
    fun `the box's own reader parses a moov fetched on its own`() {
        val chpl = chpl(listOf(0L to "A", 60_000_000L to "B"))
        val moov = box(TYPE_MOOV, box(TYPE_UDTA, box(TYPE_META, byteArrayOf(0, 0, 0, 0) + chpl)))
        val scan = parseMp4MoovBox(moov)
        assertTrue("a meta one level deeper is still the chapter list", scan is ChapterScan.Marks)
        assertEquals(
            listOf(ChapterMark(0L, "A"), ChapterMark(6_000L, "B")),
            (scan as ChapterScan.Marks).marks
        )
    }

    @Test
    fun `an MP4 whose moov is past the head is cannot-say, so the tail gets read`() {
        // ftyp then an mdat that runs past the buffer: this is the shape of a
        // non-faststart file, whose moov sits at the tail.
        val bytes = box(TYPE_FTYP, byteArrayOf(0x69, 0x73, 0x6F, 0x6D)) +
            byteArrayOf(0x00, 0x00, 0x10, 0x00) + ascii("mdat") + ByteArray(64)
        assertNull(parseMp4Chapters(bytes))
        assertEquals(ChapterScan.Truncated, scanMp4(bytes))
    }

    @Test
    fun `the tail hunt finds a moov that ends at the file's end`() {
        val moov = box(TYPE_MOOV, box(TYPE_UDTA, chpl(listOf(0L to "A"))))
        val free = box(TYPE_FREE, ByteArray(12))
        val windowStart = 900_000L
        val tail = free + moov
        val fileSize = windowStart + tail.size
        val span = findMoovInTail(tail, windowStart, fileSize) ?: error("no moov found")
        assertEquals(windowStart + free.size, span.start)
        assertEquals(fileSize, span.endExclusive)
    }

    @Test
    fun `the tail hunt says nothing when the window holds no moov`() {
        val tail = box(TYPE_FREE, ByteArray(32))
        assertNull(findMoovInTail(tail, 0L, tail.size.toLong()))
    }

    @Test
    fun `the container kind is decided by the magic, not the extension`() {
        val mkv = matroska(chapters = ByteArray(0), scale = 1_000_000L)
        assertTrue(looksLikeMatroska(mkv))
        assertFalse(looksLikeMp4(mkv))
        val mp4 = box(TYPE_FTYP, byteArrayOf(0x69, 0x73, 0x6F, 0x6D))
        assertTrue(looksLikeMp4(mp4))
        assertFalse(looksLikeMatroska(mp4))
    }

    // ── the normaliser ──────────────────────────────────────────────

    @Test
    fun `the normaliser sorts, clamps, dedupes and drops past the duration`() {
        val normalised = normaliseChapters(
            marks = listOf(
                ChapterMark(9_000L, "Third"),
                ChapterMark(-5L, "Before the start"),
                ChapterMark(1_000L, "Second"),
                ChapterMark(1_000L, "Duplicate"),
                ChapterMark(0L, "First"),
                ChapterMark(120_000L, "Past the end")
            ),
            durationMs = 60_000L
        )
        assertEquals(
            listOf(
                ChapterMark(0L, "Before the start"),
                ChapterMark(1_000L, "Second"),
                ChapterMark(9_000L, "Third")
            ),
            normalised
        )
    }

    @Test
    fun `an unknown duration drops nothing`() {
        val marks = listOf(ChapterMark(1L, null), ChapterMark(999_999_999L, "Late"))
        assertEquals(marks, normaliseChapters(marks, durationMs = 0L))
    }

    // ── the seek rules ──────────────────────────────────────────────

    @Test
    fun `the current chapter is the last mark at or before the playhead`() {
        val marks = listOf(ChapterMark(0L, "A"), ChapterMark(60_000L, "B"), ChapterMark(120_000L, "C"))
        assertNull("before the first mark", currentChapter(-1L, marks))
        assertEquals("A", currentChapter(0L, marks)?.title)
        assertEquals("B", currentChapter(90_000L, marks)?.title)
        assertEquals("C", currentChapter(300_000L, marks)?.title)
    }

    @Test
    fun `PREV inside a chapter's first second goes to the chapter before it`() {
        val marks = listOf(ChapterMark(0L, "A"), ChapterMark(60_000L, "B"), ChapterMark(120_000L, "C"))
        // 60.5 s: inside B, but only half a second in - PREV means A.
        assertEquals("A", prevChapterMark(60_500L, marks)?.title)
        // 61.5 s: comfortably inside B - PREV means the start of B.
        assertEquals("B", prevChapterMark(61_500L, marks)?.title)
        // At the very start there is nothing behind.
        assertNull(prevChapterMark(500L, marks))
    }

    @Test
    fun `NEXT is the first mark still ahead`() {
        val marks = listOf(ChapterMark(0L, "A"), ChapterMark(60_000L, "B"), ChapterMark(120_000L, "C"))
        assertEquals("B", nextChapterMark(0L, marks)?.title)
        assertEquals("C", nextChapterMark(60_000L, marks)?.title)
        assertNull("past the last mark there is no next", nextChapterMark(500_000L, marks))
    }

    // ── the cache (F5) ──────────────────────────────────────────────

    @Test
    fun `a second read of the same URL inside one session issues no second fetch`() = runBlocking {
        val cache = ChapterCache()
        var loads = 0
        val load: suspend () -> ChapterLoad = {
            loads++
            ChapterLoad.Marks(listOf(ChapterMark(0L, "A")))
        }
        val first = chapterReadCached("https://host/a.mkv", cache, load)
        val second = chapterReadCached("https://host/a.mkv", cache, load)
        assertEquals("the cache answers the second read", 1, loads)
        assertEquals(first, second)
    }

    @Test
    fun `a network failure is not cached, so the next play reads again`() = runBlocking {
        val cache = ChapterCache()
        var loads = 0
        val load: suspend () -> ChapterLoad = {
            loads++
            ChapterLoad.Network
        }
        assertEquals(ChapterLoad.Network, chapterReadCached("https://host/a.mkv", cache, load))
        chapterReadCached("https://host/a.mkv", cache, load)
        assertEquals("a failure must never be remembered as an answer", 2, loads)
        assertEquals(0, cache.size())
    }

    @Test
    fun `a file with no chapters is cached as that answer`() = runBlocking {
        val cache = ChapterCache()
        var loads = 0
        val load: suspend () -> ChapterLoad = {
            loads++
            ChapterLoad.Marks(emptyList())
        }
        chapterReadCached("https://host/a.mkv", cache, load)
        val second = chapterReadCached("https://host/a.mkv", cache, load)
        assertEquals(1, loads)
        assertEquals(ChapterLoad.Marks(emptyList()), second)
    }

    @Test
    fun `an unreadable head is not cached either`() = runBlocking {
        val cache = ChapterCache()
        var loads = 0
        val load: suspend () -> ChapterLoad = {
            loads++
            ChapterLoad.Unusable
        }
        chapterReadCached("https://host/a.mkv", cache, load)
        chapterReadCached("https://host/a.mkv", cache, load)
        assertEquals(2, loads)
        assertEquals(0, cache.size())
    }

    @Test
    fun `the cache is bounded`() {
        val cache = ChapterCache(maxEntries = 4)
        repeat(10) { index -> cache.put("https://host/$index.mkv", emptyList()) }
        assertEquals(4, cache.size())
        assertNull("the oldest entry was evicted", cache.get("https://host/0.mkv"))
        assertTrue(cache.get("https://host/9.mkv") != null)
    }

    @Test
    fun `a loader that throws is a network failure, not a crash`() = runBlocking {
        val cache = ChapterCache()
        val loaded = chapterReadCached("https://host/a.mkv", cache) {
            throw IllegalStateException("socket closed")
        }
        assertEquals(ChapterLoad.Network, loaded)
    }

    // ── fixture builders ────────────────────────────────────────────

    private fun matroska(chapters: ByteArray, scale: Long): ByteArray {
        val info = element(
            ID_INFO,
            if (scale == MATROSKA_DEFAULT_TIMESTAMP_SCALE) ByteArray(0)
            else element(ID_TIMESTAMP_SCALE, uintBytes(scale))
        )
        val ebmlHeader = element(ID_EBML_HEADER, byteArrayOf(0x42, 0x82.toByte()))
        val segment = element(ID_SEGMENT, info + chapters + clusterElement())
        return ebmlHeader + segment
    }

    /** One edition, flagged default: Intro (with a nested atom), then Part Two. */
    private fun chaptersElement(defaultEdition: Boolean): ByteArray =
        element(
            ID_CHAPTERS,
            element(
                ID_EDITION_ENTRY,
                (if (defaultEdition) element(ID_EDITION_FLAG_DEFAULT, uintBytes(1L)) else ByteArray(0)) +
                    atom(0L, "Intro", nested = atom(6_000L, "Nested", nested = null)) +
                    atom(5_000L, "Part Two", nested = null)
            )
        )

    /** One one-atom edition, for the default-edition rule. */
    private fun edition(default: Boolean, startUnits: Long, title: String): ByteArray =
        element(
            ID_EDITION_ENTRY,
            (if (default) element(ID_EDITION_FLAG_DEFAULT, uintBytes(1L)) else ByteArray(0)) +
                atom(startUnits, title, nested = null)
        )

    private fun atom(startUnits: Long, title: String, nested: ByteArray?): ByteArray {
        var payload = element(ID_CHAPTER_TIME_START, uintBytes(startUnits))
        payload += element(ID_CHAPTER_DISPLAY, element(ID_CHAP_STRING, title.toByteArray()))
        if (nested != null) payload += nested
        return element(ID_CHAPTER_ATOM, payload)
    }

    private fun clusterElement(): ByteArray = element(ID_CLUSTER, ByteArray(4))

    private fun mp4WithChpl(entries: List<Pair<Long, String?>>): ByteArray {
        val moov = box(TYPE_MOOV, box(TYPE_UDTA, chpl(entries)))
        return box(TYPE_FTYP, byteArrayOf(0x69, 0x73, 0x6F, 0x6D)) + moov
    }

    private fun chpl(entries: List<Pair<Long, String?>>): ByteArray {
        var payload = ByteArray(8) // version+flags, reserved
        payload += byteArrayOf(entries.size.toByte())
        entries.forEach { (units, title) ->
            payload += u64Bytes(units)
            val bytes = title?.toByteArray() ?: ByteArray(0)
            payload += byteArrayOf(bytes.size.toByte())
            payload += bytes
        }
        return box(TYPE_CHPL, payload)
    }

    private fun box(type: Long, payload: ByteArray): ByteArray =
        u32Bytes(8L + payload.size) + typeBytes(type) + payload

    private fun typeBytes(type: Long): ByteArray =
        byteArrayOf(
            ((type ushr 24) and 0xFF).toByte(),
            ((type ushr 16) and 0xFF).toByte(),
            ((type ushr 8) and 0xFF).toByte(),
            (type and 0xFF).toByte()
        )

    private fun ascii(value: String): ByteArray = value.toByteArray()

    private fun element(id: Long, payload: ByteArray): ByteArray =
        idBytes(id) + sizeBytes(payload.size) + payload

    private fun idBytes(id: Long): ByteArray {
        val out = ArrayList<Byte>(4)
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val byte = ((id ushr shift) and 0xFF).toByte()
            if (out.isEmpty() && byte.toInt() == 0) continue
            out.add(byte)
        }
        return out.toByteArray()
    }

    /** A four-byte EBML size vint (values here are far below 2^28). */
    private fun sizeBytes(value: Int): ByteArray =
        byteArrayOf(
            (0x10 or ((value ushr 24) and 0x0F)).toByte(),
            ((value ushr 16) and 0xFF).toByte(),
            ((value ushr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )

    private fun uintBytes(value: Long): ByteArray {
        if (value <= 0L) return byteArrayOf(0)
        val out = ArrayList<Byte>(8)
        var remaining = value
        while (remaining > 0L) {
            out.add(0, (remaining and 0xFF).toByte())
            remaining = remaining shr 8
        }
        return out.toByteArray()
    }

    private fun u32Bytes(value: Long): ByteArray =
        byteArrayOf(
            ((value ushr 24) and 0xFF).toByte(),
            ((value ushr 16) and 0xFF).toByte(),
            ((value ushr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )

    private fun u64Bytes(value: Long): ByteArray = ByteArray(8) { index ->
        ((value ushr (56 - 8 * index)) and 0xFF).toByte()
    }

    private companion object {
        // Matroska ids, marker bits included (see ChapterReader).
        const val ID_EBML_HEADER = 0x1A45DFA3L
        const val ID_SEGMENT = 0x18538067L
        const val ID_INFO = 0x1549A966L
        const val ID_TIMESTAMP_SCALE = 0x2AD7B1L
        const val ID_CHAPTERS = 0x1043A770L
        const val ID_CLUSTER = 0x1F43B675L
        const val ID_EDITION_ENTRY = 0x45B9L
        const val ID_EDITION_FLAG_DEFAULT = 0x45DBL
        const val ID_CHAPTER_ATOM = 0xB6L
        const val ID_CHAPTER_TIME_START = 0x91L
        const val ID_CHAPTER_DISPLAY = 0x80L
        const val ID_CHAP_STRING = 0x85L

        // MP4 box types.
        const val TYPE_FTYP = 0x66747970L
        const val TYPE_MOOV = 0x6D6F6F76L
        const val TYPE_UDTA = 0x75647461L
        const val TYPE_META = 0x6D657461L
        const val TYPE_CHPL = 0x6368706CL
        const val TYPE_FREE = 0x66726565L
    }
}
