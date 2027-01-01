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
 * buffer is "cannot say" (so the orchestrator fetches more); a segment with no
 * Chapters and no index is cannot-say too, never a false-empty, while an index
 * that names none IS an empty answer (spec 2026-12-08); chapters after the
 * clusters are found through the SeekHead; a QuickTime chapter track's times
 * come from `stts` and its titles from the samples; a malformed container is
 * null, never a throw; `chpl` titles survive, including an untitled chapter; and
 * the three seek rules (current / PREV with its one second of grace / NEXT) land
 * on the right mark.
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
    fun `a Chapters element after the first cluster with no index is cannot-say`() {
        // Chapters behind the media and no SeekHead to say where they are
        // (spec 2026-12-08, F1). This used to be cached as "no chapters",
        // which is the false-empty that hid a real chapter list on Exo.
        val bytes = matroska(
            chapters = clusterElement() + chaptersElement(defaultEdition = true),
            scale = 1_000_000L
        )
        assertNull(parseMatroskaChapters(bytes))
        assertEquals(ChapterScan.Unindexed, scanMatroska(bytes))
    }

    @Test
    fun `a segment with no Chapters and no index is cannot-say, not an empty answer`() {
        val bytes = matroska(chapters = ByteArray(0), scale = 1_000_000L)
        assertNull(parseMatroskaChapters(bytes))
        assertEquals(ChapterScan.Unindexed, scanMatroska(bytes))
    }

    @Test
    fun `chapters after the clusters are FOUND through the SeekHead`() {
        // Legal Matroska: the muxer appends the Chapters element and indexes it
        // from the front. MPV reads it (libmpv walks the container); this is
        // the head-only reader learning to follow the index (F1).
        val chapters = chaptersElement(defaultEdition = true)
        val cluster = clusterElement()
        val info = element(ID_INFO, ByteArray(0))
        // SeekPosition is measured from the Segment's payload, and the index's
        // own size is part of that, so the position is computed against a
        // same-sized placeholder first.
        val placeholder = element(ID_SEEK_HEAD, seekEntry(ID_CHAPTERS, 0L))
        val chaptersAt = (info.size + placeholder.size + cluster.size).toLong()
        val seekHead = element(ID_SEEK_HEAD, seekEntry(ID_CHAPTERS, chaptersAt))
        val payload = info + seekHead + cluster + chapters
        val file = element(ID_EBML_HEADER, byteArrayOf(0x42, 0x82.toByte())) +
            element(ID_SEGMENT, payload)

        val scan = scanMatroska(file)
        assertTrue("the index must be followed, not the head given up on", scan is ChapterScan.Elsewhere)
        val elsewhere = scan as ChapterScan.Elsewhere
        assertEquals(
            "the offset is ABSOLUTE, so the fetch half can read exactly it",
            (file.size - payload.size).toLong() + chaptersAt,
            elsewhere.chaptersAt
        )
        // And the element the fetch would read is the chapter list itself.
        val marks = parseChaptersElementAt(chapters, 0, MATROSKA_DEFAULT_TIMESTAMP_SCALE)
            ?: error("the indexed element must parse")
        assertEquals(listOf(0L, 5_000L, 6_000L), marks.map { it.timeMs })
        assertEquals(listOf("Intro", "Part Two", "Nested"), marks.map { it.title })
    }

    @Test
    fun `an index that names no Chapters is a real empty answer`() {
        // Walked, and the file's own index says there are none: cacheable.
        val info = element(ID_INFO, ByteArray(0))
        val seekHead = element(ID_SEEK_HEAD, seekEntry(ID_INFO, 0L))
        val payload = info + seekHead + clusterElement()
        val file = element(ID_EBML_HEADER, byteArrayOf(0x42, 0x82.toByte())) +
            element(ID_SEGMENT, payload)
        assertEquals(emptyList<ChapterMark>(), parseMatroskaChapters(file))
    }

    // ── MP4 chapter TRACK (spec 2026-12-08, F2) ────────────────────

    @Test
    fun `a QuickTime chapter track's times come from stts`() {
        val samples = parseMp4ChapterSamples(mp4WithChapterTrack())!!
        assertEquals(2, samples.size)
        assertEquals(listOf(0L, 1_000L), samples.map { it.startMs })
        assertEquals(
            "chunk 1000 holds both samples: the second follows the first by its size",
            listOf(1_000L, 1_005L),
            samples.map { it.offset }
        )
        assertEquals(listOf(5, 7), samples.map { it.size })
    }

    @Test
    fun `a chapter track's samples carry the titles`() {
        val samples = parseMp4ChapterSamples(mp4WithChapterTrack())!!
        val window = ByteArray(16)
        // sample 1 at window offset 0: 16-bit length 3, then "One".
        window[1] = 3
        "One".toByteArray().copyInto(window, 2)
        // sample 2 at window offset 5: length 3, then "Two".
        window[6] = 3
        "Two".toByteArray().copyInto(window, 7)
        val marks = mp4ChapterMarks(samples, window, windowStart = 1_000L)
        assertEquals(listOf("One", "Two"), marks.map { it.title })
        assertEquals(listOf(0L, 1_000L), marks.map { it.timeMs })
    }

    @Test
    fun `a title window that is too big is not read`() {
        val samples = parseMp4ChapterSamples(mp4WithChapterTrack())!!
        assertNull(mp4ChapterTitleWindow(samples, cap = 4L))
        assertEquals(1_000L to 1_011L, mp4ChapterTitleWindow(samples, cap = 1_024L))
    }

    @Test
    fun `a text sample with no readable title is untitled, never a failure`() {
        assertNull(decodeQuickTimeTitle(ByteArray(0)))
        assertNull(decodeQuickTimeTitle(byteArrayOf(0, 0)))
        assertEquals("Chapter", decodeQuickTimeTitle(byteArrayOf(0, 0) + "Chapter".toByteArray()))
    }

    @Test
    fun `a Chapter element's declared size is readable for the ranged fetch`() {
        val element = chaptersElement(defaultEdition = true)
        // Four id bytes + the four-byte size vint the fixture writes.
        assertEquals((element.size - 8).toLong(), ebmlElementPayloadSize(element, 0))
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
        val loaded = chapterReadCached("https://host/a.mkv", cache, load = {
            throw IllegalStateException("socket closed")
        })
        assertEquals(ChapterLoad.Network, loaded)
    }

    // ── Batch C: parser hardening and title gates ──────────────────

    @Test
    fun `deeply nested ChapterAtoms fail as unreadable, never StackOverflowError`() {
        var atom = atom(1_000L, "Deep", nested = null)
        repeat(40) {
            atom = element(ID_CHAPTER_ATOM, element(ID_CHAPTER_TIME_START, uintBytes(1L)) + atom)
        }
        val chapters = element(
            ID_CHAPTERS,
            element(ID_EDITION_ENTRY, element(ID_EDITION_FLAG_DEFAULT, uintBytes(1L)) + atom)
        )
        val bytes = matroska(chapters, 1_000_000L)
        assertEquals(ChapterScan.Unreadable, scanMatroska(bytes))
        assertNull(parseMatroskaChapters(bytes))
    }

    @Test
    fun `hidden and disabled ChapterAtoms are dropped`() {
        val hidden = element(
            ID_CHAPTER_ATOM,
            element(ID_CHAPTER_TIME_START, uintBytes(0L)) +
                element(0x98L, uintBytes(1L)) +
                element(ID_CHAPTER_DISPLAY, element(ID_CHAP_STRING, "Hidden".toByteArray()))
        )
        val disabled = element(
            ID_CHAPTER_ATOM,
            element(ID_CHAPTER_TIME_START, uintBytes(0L)) +
                element(0x4598L, uintBytes(0L)) +
                element(ID_CHAPTER_DISPLAY, element(ID_CHAP_STRING, "Disabled".toByteArray()))
        )
        val visible = atom(0L, "Visible", nested = null)
        val chapters = element(ID_CHAPTERS, element(ID_EDITION_ENTRY, hidden + disabled + visible))
        assertEquals(
            listOf(ChapterMark(0L, "Visible")),
            parseMatroskaChapters(matroska(chapters, 1_000_000L))
        )
    }

    @Test
    fun `ChapLanguage chooses the English display instead of first-display-wins`() {
        val display = element(
            ID_CHAPTER_DISPLAY,
            element(ID_CHAP_STRING, "Auftakt".toByteArray()) +
                element(0x437CL, "ger".toByteArray())
        ) + element(
            ID_CHAPTER_DISPLAY,
            element(ID_CHAP_STRING, "Opening".toByteArray()) +
                element(0x437CL, "eng".toByteArray())
        )
        val atom = element(
            ID_CHAPTER_ATOM,
            element(ID_CHAPTER_TIME_START, uintBytes(0L)) + display
        )
        val chapters = element(ID_CHAPTERS, element(ID_EDITION_ENTRY, atom))
        assertEquals(
            listOf(ChapterMark(0L, "Opening")),
            parseMatroskaChapters(matroska(chapters, 1_000_000L))
        )
    }

    @Test
    fun `chapter count and title length are capped on both engines`() {
        val many = (0 until 620).fold(ByteArray(0)) { acc, index ->
            acc + atom(index.toLong(), "T".repeat(400), nested = null)
        }
        val parsed = parseMatroskaChapters(
            matroska(element(ID_CHAPTERS, element(ID_EDITION_ENTRY, many)), 1_000_000L)
        ).orEmpty()
        assertEquals(MAX_CHAPTER_COUNT, parsed.size)
        assertTrue(parsed.all { it.title?.length ?: 0 <= MAX_CHAPTER_TITLE_CHARS })
        val normalised = normaliseChapters(
            (0 until 620).map { ChapterMark(it.toLong(), "X".repeat(400)) },
            durationMs = 0L
        )
        assertEquals(MAX_CHAPTER_COUNT, normalised.size)
        assertEquals(MAX_CHAPTER_TITLE_CHARS, normalised.first().title?.length)
    }

    @Test
    fun `single chapter is not a strip and untitled titles become Chapter N`() {
        assertFalse(chapterStripEligible(listOf(ChapterMark(0L, "Only"))))
        assertTrue(chapterStripEligible(listOf(ChapterMark(0L, "A"), ChapterMark(1000L, "B"))))
        assertEquals(
            "Chapter 2",
            chapterDisplayTitle(ChapterMark(1000L, null), index = 1) { "Chapter $it" }
        )
        assertEquals(
            "Chapter 1",
            chapterDisplayTitle(ChapterMark(0L, "Spoiler"), index = 0, spoilerFree = true) { "Chapter $it" }
        )
        assertEquals(
            "Chapter 1",
            chapterDisplayTitle(ChapterMark(0L, "Spoiler"), index = 0, kids = true) { "Chapter $it" }
        )
    }

    @Test
    fun `the cache revalidates a duration-blind answer instead of poisoning it`() = runBlocking {
        val cache = ChapterCache()
        var loads = 0
        val load: suspend () -> ChapterLoad = {
            loads++
            ChapterLoad.Marks(listOf(ChapterMark(0L, "A"), ChapterMark(90_000L, "B")))
        }
        val short = chapterReadCached(
            "https://host/a.mkv", cache, load, durationMs = 60_000L
        ) as ChapterLoad.Marks
        assertEquals(listOf(0L), short.marks.map { it.timeMs })
        val long = chapterReadCached(
            "https://host/a.mkv", cache, load, durationMs = 120_000L
        ) as ChapterLoad.Marks
        assertEquals(listOf(0L, 90_000L), long.marks.map { it.timeMs })
        assertEquals("the raw marks stay cached once", 1, loads)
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

    /** One `Seek` entry: the element it points at, and where it starts. */
    private fun seekEntry(id: Long, position: Long): ByteArray =
        element(
            ID_SEEK,
            element(ID_SEEK_ID, idBytes(id)) + element(ID_SEEK_POSITION, u64Bytes(position))
        )

    /**
     * A faststart MP4 with a QuickTime chapter track: track 1's `tref/chap`
     * names track 2, a text track with two 1-second samples (titles "One" and
     * "Two" in the offsets [mp4ChapterTitleWindow] would read).
     */
    private fun mp4WithChapterTrack(): ByteArray {
        val chapterTrak = box(
            TYPE_TRAK,
            tkhd(trackId = 2L) +
                box(
                    TYPE_MDIA,
                    mdhd(timescale = 1_000L) +
                        box(
                            TYPE_MINF,
                            box(
                                TYPE_STBL,
                                stts(deltas = listOf(1_000L, 1_000L)) +
                                    stsz(sizes = listOf(5, 7)) +
                                    stsc(samplesPerChunk = 2) +
                                    stco(offsets = listOf(1_000L))
                            )
                        )
                )
        )
        val videoTrak = box(
            TYPE_TRAK,
            tkhd(trackId = 1L) + box(TYPE_TREF, box(TYPE_CHAP, u32Bytes(2L)))
        )
        val moov = box(TYPE_MOOV, videoTrak + chapterTrak)
        return box(TYPE_FTYP, byteArrayOf(0x69, 0x73, 0x6F, 0x6D)) + moov
    }

    private fun tkhd(trackId: Long): ByteArray =
        box(
            TYPE_TKHD,
            // version+flags, creation, modification, then the track id.
            ByteArray(4) + u32Bytes(0L) + u32Bytes(0L) + u32Bytes(trackId)
        )

    private fun mdhd(timescale: Long): ByteArray =
        box(
            TYPE_MDHD,
            // version+flags, creation, modification, timescale, duration.
            ByteArray(4) + u32Bytes(0L) + u32Bytes(0L) + u32Bytes(timescale) + u32Bytes(0L)
        )

    private fun stts(deltas: List<Long>): ByteArray {
        var payload = ByteArray(4) + u32Bytes(deltas.size.toLong())
        deltas.forEach { delta -> payload += u32Bytes(1L) + u32Bytes(delta) }
        return box(TYPE_STTS, payload)
    }

    private fun stsz(sizes: List<Int>): ByteArray {
        var payload = ByteArray(4) + u32Bytes(0L) + u32Bytes(sizes.size.toLong())
        sizes.forEach { size -> payload += u32Bytes(size.toLong()) }
        return box(TYPE_STSZ, payload)
    }

    private fun stsc(samplesPerChunk: Int): ByteArray =
        box(
            TYPE_STSC,
            ByteArray(4) + u32Bytes(1L) +
                u32Bytes(1L) + u32Bytes(samplesPerChunk.toLong()) + u32Bytes(1L)
        )

    private fun stco(offsets: List<Long>): ByteArray {
        var payload = ByteArray(4) + u32Bytes(offsets.size.toLong())
        offsets.forEach { offset -> payload += u32Bytes(offset) }
        return box(TYPE_STCO, payload)
    }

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
        const val TYPE_TRAK = 0x7472616BL
        const val TYPE_TREF = 0x74726566L
        const val TYPE_CHAP = 0x63686170L
        const val TYPE_TKHD = 0x746B6864L
        const val TYPE_MDIA = 0x6D646961L
        const val TYPE_MDHD = 0x6D646864L
        const val TYPE_MINF = 0x6D696E66L
        const val TYPE_STBL = 0x7374626CL
        const val TYPE_STTS = 0x73747473L
        const val TYPE_STSZ = 0x7374737AL
        const val TYPE_STSC = 0x73747363L
        const val TYPE_STCO = 0x7374636FL
        const val TYPE_META = 0x6D657461L
        const val TYPE_CHPL = 0x6368706CL
        const val TYPE_FREE = 0x66726565L
    }
}
