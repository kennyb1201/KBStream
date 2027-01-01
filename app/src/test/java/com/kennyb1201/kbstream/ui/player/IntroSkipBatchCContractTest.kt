package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C (chapters correctness) contract pins. */
class IntroSkipBatchCContractTest {

    private val reader = source("ui/player/ChapterReader.kt")
    private val container = source("ui/player/ContainerChapters.kt")
    private val mpv = source("ui/player/MpvPlayerActivity.kt")
    private val native = source("ui/player/NativePlayerActivity.kt")
    private val chrome = source("ui/player/PlayerChrome.kt")
    private val chromeXml = resource("layout/player_chrome.xml")
    private val chapterRowXml = resource("layout/player_chapter_row.xml")

    @Test
    fun `C1 MPV normalises raw chapters and reads libmpv off the UI thread`() {
        assertTrue(mpv.contains("private val chapterReadExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()"))
        assertTrue(mpv.contains("chapterReadExecutor.execute {"))
        assertTrue(mpv.contains("applySyncedChapters(rawMarks, rawCount)"))
        assertTrue(mpv.contains("normaliseChapters(rawMarks, durationMs)"))
        assertTrue(reader.contains("internal fun normaliseChapters("))
        assertTrue(mpv.contains("if (generation == chapterSyncGeneration)"))
    }

    @Test
    fun `C2 parsers bound recursion, sizes and counts without throwing`() {
        assertTrue(reader.contains("MAX_CHAPTER_RECURSION_DEPTH = 16"))
        assertTrue(reader.contains("if (depth > MAX_CHAPTER_RECURSION_DEPTH) throw MalformedHead()"))
        assertTrue(reader.contains("safeAdd("))
        assertTrue(reader.contains("safeMul("))
        assertTrue(reader.contains("private fun readU32("))
        assertTrue(reader.contains("MAX_CHAPTER_COUNT = 500"))
        assertTrue(reader.contains("MAX_CHAPTER_TITLE_CHARS = 256"))
        assertFalse(reader.contains("firstDisplay ?: display"))
    }

    @Test
    fun `C3 beyond-duration single-chapter and cache revalidation rules hold`() {
        assertTrue(reader.contains("if (durationMs > 0L && mark.timeMs >= durationMs) continue"))
        assertTrue(reader.contains("internal fun chapterStripEligible(marks: List<ChapterMark>): Boolean = marks.size >= 2"))
        assertTrue(reader.contains("chapterReadCached("))
        assertTrue(container.contains("val key = cacheIdentity(url)"))
        assertTrue(container.contains("internal fun cacheIdentity(url: String): String = SourcePickKey.addressOf(url) ?: url"))
        assertTrue(mpv.contains("val stripReady = chapterStripEligible(chapterMarks)"))
        assertTrue(native.contains("val stripReady = chapterStripEligible(chapterMarks)"))
    }

    @Test
    fun `C4 language, hidden flags and title gates are wired`() {
        assertTrue(reader.contains("ID_CHAP_LANGUAGE"))
        assertTrue(reader.contains("ID_CHAPTER_FLAG_HIDDEN"))
        assertTrue(reader.contains("ID_CHAPTER_FLAG_ENABLED"))
        assertTrue(reader.contains("internal fun displayChapterTitle("))
        assertTrue(mpv.contains("displayChapterTitle("))
        assertTrue(native.contains("displayChapterTitle("))
        assertTrue(chrome.contains("displayChapterTitle("))
        assertTrue(chrome.contains("chapterEntry.requestFocus()"))
        assertTrue(mpv.contains("chapterStepDescription("))
        assertTrue(native.contains("chapterStepDescription("))
    }

    @Test
    fun `C5 focus chain follows painted order and marks the current row non-colour-only`() {
        assertTrue(chrome.contains("textView.isSelected = selected"))
        assertTrue(chrome.contains("playPauseButton?.nextFocusUpId = R.id.chapter_next"))
        assertTrue(chrome.contains("applyChapterFocusLinks()"))
        assertTrue(chrome.contains("panelChapterRows += row to mark.timeMs"))
    }

    @Test
    fun `C6 labels refresh after seek pause and source switch`() {
        assertTrue(mpv.contains("refreshChapterTitle(positionMs)"))
        assertTrue(mpv.contains("refreshChapterTitle(target.timeMs)"))
        assertTrue(native.contains("refreshChapterTitle(exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L)"))
        assertTrue(mpv.contains("applySyncedChapters(emptyList(), 0)"))
        assertTrue(native.contains("chapterMarks = emptyList()\n        applyChapterStrip()"))
        assertTrue(chapterRowXml.contains("android:id=\"@+id/chapter_now\""))
    }

    @Test
    fun `C7 availability limits and identity cache are honest`() {
        // F7 supersedes the old local-download refusal with a local-bytes leg;
        // a missing download record is still an honest refusal.
        assertTrue(
            native.contains(
                "ContainerChapters.readDownloaded(this@NativePlayerActivity, localRecord, duration, retryBudgetMs)"
            )
        )
        assertTrue(native.contains("unsupported reason=local-missing host=download"))
        assertTrue(native.contains("CHAPTERS: unsupported reason=\$reason host="))
        assertTrue(container.contains("internal fun unsupportedReason(url: String): String?"))
        assertTrue(container.contains("internal fun isManifestUrl(url: String): Boolean"))
        assertTrue(container.contains("SourcePickKey.addressOf(url)"))
        assertTrue(container.contains("suspend fun readDownloaded("))
        assertTrue(container.contains("DownloadsManager.playbackCacheKey(record)"))
        assertTrue(container.contains("DownloadsManager.playbackDataSourceFactory(context.applicationContext, record)"))
        assertTrue(container.contains("unsupported reason=local-adaptive host=download"))
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val root = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (root.isDirectory) {
                    val file = File(root, relative)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun resource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val file = File(dir, "${prefix}src/main/res/$relative")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("resource missing: $relative")
    }
}
