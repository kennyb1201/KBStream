package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chapters work on Exo, not only on MPV (spec 2026-12-08).
 *
 * Field report: "chapters hardly work and when they did work it only worked on
 * mpv." MPV asks libmpv, which indexes the whole container; Exo's chapters come
 * from this app's own bounded ranged read ([ContainerChapters] +
 * [ChapterReader]), and that reader had blind spots the field file fell into:
 * Matroska chapters written after the clusters were unreachable (the walk
 * stopped at the first Cluster), MP4 QuickTime chapter tracks were not parsed at
 * all, a failed read waited for a READY that a clean session never delivers, and
 * a false-empty answer was cached as fact.
 *
 * The parsing side is pinned against hand-built containers in [ChapterReaderTest]
 * - bytes in, marks out. What cannot be tested that way is the wiring, so it is
 * read out of the source here, the way the app's other contracts are:
 *
 *  - the SeekHead is followed, and "cannot say" is a real outcome;
 *  - the MP4 chapter TRACK is parsed and its titles read in one bounded range;
 *  - a failed read schedules exactly one timed retry with a larger budget;
 *  - only a walked container may answer "no chapters";
 *  - the read outcome reaches COPY DIAGNOSTICS, host only;
 *  - MPV keeps re-syncing until its marks match libmpv's count;
 *  - the strip's Exo gate is the marks, with no engine-specific second rule.
 */
class ChapterParityContractTest {

    private val reader = source(READER)
    private val container = source(CONTAINER)
    private val exo = source(EXO)
    private val mpv = source(MPV)
    private val seekBar = source(SEEK_BAR)

    // ── F1: Matroska ──────────────────────────────────────────────

    @Test
    fun `Matroska chapters after the clusters are found through the SeekHead`() {
        assertTrue(
            "the index is parsed, not ignored",
            reader.contains("internal fun readSeekHead(") &&
                reader.contains("ID_SEEK_HEAD") &&
                reader.contains("ID_SEEK_POSITION")
        )
        assertTrue(
            "and the walk answers where the chapters are instead of \"none\"",
            reader.contains("ChapterScan.Elsewhere(")
        )
        assertTrue(
            "the fetch half reads exactly that element, with the file's own timescale",
            container.contains("chaptersThroughIndex(") &&
                container.contains("parseChaptersElementAt(") &&
                container.contains("parseInfoTimestampScaleAt(")
        )
        assertTrue(
            "one hop to a second SeekHead is allowed; more is not chased",
            reader.contains("if (head.seekHeadAt != null)") ||
                container.contains("parseSeekHeadAt(")
        )
    }

    @Test
    fun `reaching the media with no chapters and no index is cannot-say, never empty`() {
        assertTrue(reader.contains("data object Unindexed : ChapterScan"))
        val walk = reader.substringAfter("ID_CLUSTER -> {")
            .substringBefore("return if (chapters != null || index != null)")
        assertTrue(
            "the cluster branch answers Elsewhere or Unindexed",
            walk.contains("ChapterScan.Elsewhere(") &&
                walk.contains("ChapterScan.Unindexed")
        )
        assertTrue(
            "an empty answer is only reachable when an index was consulted",
            walk.substringAfter("if (head != null) {")
                .substringBefore("// Neither in the head")
                .contains("return ChapterScan.Marks(emptyList())")
        )
    }

    // ── F2: MP4 chapter track ─────────────────────────────────────

    @Test
    fun `the QuickTime chapter track is parsed, times and titles`() {
        assertTrue(
            "the standard marker: another track's tref/chap names it",
            reader.contains("BOX_CHAP") && reader.contains("val referenced = HashSet<Long>()")
        )
        assertTrue(
            "times come from stts alone",
            reader.contains("private fun sampleStartsMs(")
        )
        assertTrue(
            "titles are read in one bounded range, and a failed read degrades to untitled marks",
            container.contains("withMp4Titles(") &&
                container.contains("mp4ChapterTitleWindow(") &&
                reader.contains("internal fun decodeQuickTimeTitle(")
        )
        assertTrue(
            "and a complex edit list is left unshifted rather than guessed",
            reader.contains("if (entryCount != 1) return 0L")
        )
    }

    // ── F3: retry and fetch discipline ────────────────────────────

    @Test
    fun `a failed read schedules exactly one timed retry with the larger budget`() {
        assertTrue(
            "the retry is armed from the failed read",
            exo.contains("if (marks == null && retryBudgetMs == null) scheduleChapterRetry(readUrl)")
        )
        assertTrue(
            "it is per source, and it re-enters the read with the cold-host budget",
            exo.contains("private fun scheduleChapterRetry(url: String)") &&
                exo.contains("if (chapterRetryFor == url) return") &&
                exo.contains("startChapterRead(ContainerChapters.RETRY_BUDGET_MS)")
        )
        assertTrue(
            "it never runs for a source that has moved on",
            exo.contains("if (url != currentUrl || isLiveChannel) return@Runnable") &&
                exo.contains("!ContainerChapters.isManifestUrl(url)")
        )
        assertTrue(
            "and the larger budget is a real ceiling, still bounded",
            container.contains("internal const val RETRY_BUDGET_MS = 12_000L")
        )
    }

    @Test
    fun `a ranged request that is not the requested slice is refused`() {
        assertTrue(
            "a 200 that ignored the Range is dropped, never parsed as the slice",
            container.contains("if (response.code == 200 && from > 0L)")
        )
        assertTrue(
            "a 206 for a different range is a host error",
            container.contains("rangeStartsAt(response.header(\"Content-Range\"), from)")
        )
        assertTrue(
            "and the HTTP code rides into the trace",
            container.contains("lastHttpCode = response.code")
        )
    }

    // ── F4: cache only walked answers ─────────────────────────────

    @Test
    fun `only a container that was actually walked may answer no chapters`() {
        assertTrue(
            "the cache stores a real Marks answer and nothing else",
            reader.contains("if (loaded is ChapterLoad.Marks) cache.put(url, loaded.marks)")
        )
        assertTrue(
            "cannot-say outcomes are mapped to Unusable, which is never stored",
            container.contains("else -> ChapterLoad.Unusable")
        )
        assertFalse(
            "the false-empty path the report named is gone",
            reader.contains("ID_CLUSTER -> return ChapterScan.Marks(chapters.orEmpty())")
        )
    }

    // ── F5: diagnostics ───────────────────────────────────────────

    @Test
    fun `the chapter outcome reaches the paste, host only`() {
        assertTrue(
            "one trace note per read outcome",
            container.contains("PlaybackSessionTrace.note(\"CHAPTERS: ") ||
                container.contains("private fun note(line: String) {\n        PlaybackSessionTrace.note(\"CHAPTERS: ")
        )
        assertTrue(
            "with marks, network and unusable all named",
            container.contains("note(\"marks=") &&
                container.contains("note(\n                    \"network host=") &&
                container.contains("note(\n                    \"unusable host=")
        )
        assertTrue(
            "and MPV notes a partial read against libmpv's own count",
            mpv.contains("PlaybackSessionTrace.note(\n                \"CHAPTERS: mpv marks=")
        )
        assertFalse(
            "no URL or query string in the note",
            container.substringAfter("private fun note(line: String)").substringBefore("}").contains("url)")
        )
    }

    // ── F6: MPV partial reads ─────────────────────────────────────

    @Test
    fun `MPV keeps re-syncing until its marks match libmpv's count`() {
        assertTrue(
            "the track-list callback re-runs on an incomplete list, not only an empty one",
            mpv.contains("if (chapterMarks.size < nativeChapterCount || chapterMarks.isEmpty()) syncChapters()")
        )
        assertTrue(
            "and the progress tick completes a list that lands without a track-list change",
            mpv.contains("if (chapterMarks.size < nativeChapterCount && chapterResyncs < CHAPTER_RESYNCS)")
        )
        assertTrue(
            "bounded, so a file whose reads never land stops asking",
            mpv.contains("private const val CHAPTER_RESYNCS = 10") &&
                mpv.contains("chapterResyncs = 0")
        )
    }

    // ── F7: strip parity ──────────────────────────────────────────

    @Test
    fun `the strip has one visibility rule, fed by whichever engine has marks`() {
        assertTrue(
            "Exo shows the row on its own marks",
            exo.contains("val visible = chapterMarks.isNotEmpty()")
        )
        assertTrue(
            "and re-offers the ticks on the progress tick once the duration is known",
            exo.contains("if (chapterMarks.isNotEmpty() && controlsVisible) {") &&
                exo.contains("chrome?.setChapters(chapterMarks, chapterDuration)")
        )
        assertTrue(
            "PREV/NEXT go through the shared mark rules",
            exo.contains("prevChapterMark(position, chapterMarks)") &&
                exo.contains("nextChapterMark(position, chapterMarks)")
        )
        assertTrue(
            "and the bar paints any list of marks, with no engine check in it",
            seekBar.contains("fun setChapters(") &&
                !seekBar.contains("isMpv") &&
                !seekBar.contains("engine ==")
        )
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("could not find src/main/java from ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val READER = "com/kennyb1201/kbstream/ui/player/ChapterReader.kt"
        const val CONTAINER = "com/kennyb1201/kbstream/ui/player/ContainerChapters.kt"
        const val EXO = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val SEEK_BAR = "com/kennyb1201/kbstream/ui/player/ChapterSeekBar.kt"
    }
}
