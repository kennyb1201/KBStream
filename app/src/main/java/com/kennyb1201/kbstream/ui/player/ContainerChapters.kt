package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.kennyb1201.kbstream.data.download.DownloadRecord
import com.kennyb1201.kbstream.data.download.DownloadsManager
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.player.SourcePickKey
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request

/**
 * The fetch half of the container-level chapter reader (spec 2026-11-29, "Exo
 * chapter marks"): a bounded ranged read of the stream's own bytes, handed to
 * [ChapterReader]'s parsers.
 *
 * This is deliberately the same shape as [FrameRateProbe], because it is the
 * same problem — read a container's header off a signed, ranged-CDN URL without
 * competing with playback:
 *
 *  - **http(s) files only.** Manifests are refused ([isReadable] is the probe's
 *    own rule): HLS and DASH keep their chapters in the playlist and the
 *    segments, which is a different project, and a live playlist never ends.
 *  - **A slice first.** 512 KB, extended to 4 MB only when the parse says the
 *    bytes ran out mid-element. A Matroska file declares its chapters in the
 *    first few kilobytes; a source that answers in the first slice never pays
 *    for the rest.
 *  - **A MP4's `moov` may be at the TAIL.** Non-faststart files put it there, so
 *    when the head cannot find it the last 1 MB is read and the box located in
 *    it; a `moov` bigger than that window is fetched by its exact range. Never a
 *    whole-file download — a 200 that ignores `Range` is copied up to a cap and
 *    parsed as it arrives, then dropped.
 *  - **One budget for the whole call** ([budgetMs], 6 s), reaching the HTTP
 *    requests themselves, so a stalled host resolves inside it instead of
 *    hanging anything.
 *  - **Host-only logging.** Addon and debrid links are signed; their query
 *    string is a credential, and a field log is a thing users paste in public.
 *
 * The result is cached per URL in memory ([ChapterReader.cache]); a null result
 * is not, and is recorded as NETWORK or UNUSABLE so the log can say which.
 */
internal object ContainerChapters {

    private const val TAG = "PLAYER_CHAPTERS"

    /**
     * The slice fetched first. A Matroska file's chapters are in its metadata,
     * written before the media; an MP4's `moov` is there too on a faststart mux.
     */
    private const val FIRST_STAGE_BYTES = 524_288L

    /** The ceiling the first slice may be extended to, once. */
    private const val HEAD_BYTES = 4_194_304L

    /** How much of a non-faststart file's tail is read to find its `moov`. */
    private const val TAIL_BYTES = 1_048_576L

    /**
     * The most this reader will ever hold for one source, including the body of
     * a `200` that ignored the range. Past this the read is abandoned rather
     * than downloading a film to find its chapters.
     */
    private const val MAX_BODY_BYTES = 8_388_608L

    /** F7: manifests and chapter JSON are small; cap them tightly. */
    private const val MAX_MANIFEST_BYTES = 1_048_576L

    /** How long the whole read (warm-up + head + parse) may take. */
    @Volatile
    internal var budgetMs: Long = 6_000L

    /**
     * The budget for the one timed retry (spec 2026-12-08, F3).
     *
     * The first read runs while playback is starting, so it is sized for a warm
     * host; the retry runs once playback is established, on a host that has
     * already proved it can be slow - the same cold/warm pair the AFR probe's
     * retry uses. Deliberately still a bounded read, never a whole file.
     */
    internal const val RETRY_BUDGET_MS = 12_000L

    /** The most a chapter TRACK's title samples may add up to (F2). */
    private const val TITLE_WINDOW_CAP = 262_144L

    /** One window big enough for a SeekHead / Info / Chapters element header. */
    private const val INDEX_WINDOW_BYTES = 65_536L

    /** The largest Chapters element this reader will fetch whole (F1). */
    private const val MAX_CHAPTERS_ELEMENT = 2_097_152L

    /** The HTTP status of the last refused ranged request, for the trace (F5). */
    @Volatile
    private var lastHttpCode: Int = 0

    /** Process-lifetime results, keyed by URL — see [ChapterCache]. */
    internal val cache = ChapterCache()

    /**
     * URL → why its last read came back null, so the log can tell a host that
     * never answered from a head that answered nothing.
     */
    private val failures = object : LinkedHashMap<String, ChapterFailure>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, ChapterFailure>?
        ): Boolean = size > 32
    }

    private val client by lazy {
        BaseHttpClient.derived {
            connectTimeout(3, TimeUnit.SECONDS)
            readTimeout(4, TimeUnit.SECONDS)
        }
    }

    /**
     * Whether [url] is a file whose chapters this reader can read. http(s) only,
     * with the manifest extensions refused — the AFR probe's own rule, reused
     * rather than restated so the two can never disagree about what a file is.
     */
    fun isReadable(url: String): Boolean = FrameRateProbe.isProbeable(url)

    /** F7: HLS/DASH manifest URLs now have a chapter leg of their own. */
    internal fun isManifestUrl(url: String): Boolean {
        val clean = url.substringBefore('#').substringBefore('?').lowercase()
        return clean.endsWith(".m3u8") || clean.endsWith(".mpd")
    }

    /**
     * Why a source cannot be read here: local files are read through
     * [readDownloaded] from the download cache, and HLS/DASH through their
     * manifests. This only names URLs with no supported leg.
     */
    internal fun unsupportedReason(url: String): String? {
        val clean = url.substringBefore('#').substringBefore('?').lowercase()
        return when {
            clean.startsWith("http://") || clean.startsWith("https://") ->
                if (FrameRateProbe.isProbeable(url) || isManifestUrl(url)) null else "unsupported"
            else -> "local"
        }
    }

    /**
     * Cache identity for a source: the stable scheme://host/path, never the
     * rotating signed query (C7). A re-signed URL then reads the same entry
     * instead of downloading 512KB-4MB of head again on every play.
     */
    internal fun cacheIdentity(url: String): String = SourcePickKey.addressOf(url) ?: url

    /**
     * The file's chapter marks, an empty list when the file has none, or null
     * when this reader cannot say. Never throws, never blocks playback: the
     * caller runs it on its own coroutine after the first frame.
     *
     * [durationMs] is the player's duration when it is already known — marks
     * past it are dropped before anything is cached (the bar drops them anyway,
     * but the cache must not keep junk).
     */
    suspend fun read(
        url: String,
        headers: Map<String, String>,
        cacheDir: File?,
        durationMs: Long = 0L,
        /** Overrides [budgetMs]: the retry asks for the larger one (F3). */
        budgetOverrideMs: Long? = null
    ): List<ChapterMark>? {
        val budget = budgetOverrideMs ?: budgetMs
        val manifest = isManifestUrl(url)
        if (!isReadable(url) && !manifest) {
            val reason = unsupportedReason(url) ?: "hls/dash"
            Log.i(TAG, "read skipped: unsupported source ($reason, host=${hostOf(url)})")
            note("unsupported reason=$reason host=${hostOf(url)}")
            return null
        }
        val key = cacheIdentity(url)
        cache.get(key, durationMs)?.let { cached ->
            Log.i(TAG, "cache hit: ${cached.size} chapter mark(s) (host=${hostOf(url)})")
            return cached
        }
        // The cache write is [chapterReadCached]'s: it stores a real answer and
        // never a failure, which is the rule the whole retry story rests on.
        val loaded = chapterReadCached(key, cache, load = {
            withTimeoutOrNull(budget) {
                runCatchingCancellable {
                    if (manifest) {
                        manifestAndRead(url, headers, budget)
                    } else {
                        downloadAndRead(url, headers, cacheDir, budget)
                    }
                }.onFailure { Log.w(TAG, "chapter read failed", it) }.getOrNull()
            } ?: ChapterLoad.Network
        }, durationMs = durationMs)
        return when (loaded) {
            ChapterLoad.Network -> {
                record(url, ChapterFailure.NETWORK)
                Log.w(TAG, "read: bytes never arrived (host=${hostOf(url)})")
                // The paste-visible twin of the line above (spec 2026-12-08,
                // F5). Host only: a signed URL's query string is a credential.
                note(
                    "network host=${hostOf(url)}" +
                        (if (lastHttpCode != 0) " http=$lastHttpCode" else "")
                )
                null
            }
            ChapterLoad.Unusable -> {
                record(url, ChapterFailure.UNUSABLE)
                Log.w(TAG, "read: head arrived, carries no usable chapters (host=${hostOf(url)})")
                note(
                    "unusable host=${hostOf(url)}" +
                        (if (lastHttpCode != 0) " http=$lastHttpCode" else "")
                )
                null
            }
            is ChapterLoad.Marks -> {
                clearFailure(url)
                Log.i(
                    TAG,
                    "read: ${loaded.marks.size} chapter mark(s) from the container " +
                        "(host=${hostOf(url)})"
                )
                note("marks=${loaded.marks.size} host=${hostOf(url)}")
                loaded.marks
            }
        }
    }

    /** One chapter-read outcome, into the session trace COPY DIAGNOSTICS shows. */
    private fun note(line: String) {
        PlaybackSessionTrace.note("CHAPTERS: $line")
    }

    /** The recorded failure kind for [url], without consuming it. Test seam. */
    internal fun failureKind(url: String): ChapterFailure? = synchronized(failures) { failures[url] }

    private fun record(url: String, kind: ChapterFailure) {
        synchronized(failures) { failures[url] = kind }
    }

    private fun clearFailure(url: String) {
        synchronized(failures) { failures.remove(url) }
    }

    // ── F7: HLS/DASH manifest chapter leg ────────────────────────────────

    private suspend fun manifestAndRead(
        url: String,
        headers: Map<String, String>,
        budgetMs: Long
    ): ChapterLoad = withContext(Dispatchers.IO) {
        val clean = url.substringBefore('#').substringBefore('?').lowercase()
        val deadlineAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMs)
        val manifest = fetchManifestText(url, headers, budgetMs) ?: return@withContext ChapterLoad.Network
        val trimmed = manifest.trimStart()
        val isHls = clean.endsWith(".m3u8") || trimmed.startsWith("#EXTM3U")
        val isDash = clean.endsWith(".mpd") || manifest.contains("<MPD", ignoreCase = true)
        when {
            isHls -> {
                val relative = hlsChapterDataUri(manifest)
                    ?: return@withContext ChapterLoad.Marks(emptyList())
                val remaining = TimeUnit.NANOSECONDS.toMillis(deadlineAt - System.nanoTime())
                if (remaining <= 0L) return@withContext ChapterLoad.Network
                val chapterUrl = resolveChapterUri(url, relative)
                val json = fetchManifestText(chapterUrl, headers, remaining)
                    ?: return@withContext ChapterLoad.Network
                val marks = decodeHlsChaptersJson(json) ?: return@withContext ChapterLoad.Unusable
                note("manifest=hls marks=${marks.size} host=${hostOf(url)}")
                ChapterLoad.Marks(marks)
            }
            isDash -> {
                val marks = parseDashChapters(manifest)
                note("manifest=dash marks=${marks.size} host=${hostOf(url)}")
                ChapterLoad.Marks(marks)
            }
            else -> ChapterLoad.Unusable
        }
    }

    private suspend fun fetchManifestText(
        url: String,
        headers: Map<String, String>,
        budgetMs: Long
    ): String? = withContext(Dispatchers.IO) {
        if (budgetMs <= 0L) return@withContext null
        val builder = Request.Builder().url(url).get().header("Accept", "*/*")
        headers.forEach { (name, value) -> builder.header(name, value) }
        val response = runCatching { executeWithTimeout(builder.build(), budgetMs) }.getOrNull()
            ?: return@withContext null
        response.use { resp ->
            lastHttpCode = resp.code
            if (!resp.isSuccessful) return@withContext null
            val input = resp.body?.byteStream() ?: return@withContext ""
            input.use { readBoundedText(it) }
        }
    }

    private fun readBoundedText(input: InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (total < MAX_MANIFEST_BYTES) {
            val read = try {
                input.read(buffer)
            } catch (_: Exception) {
                break
            }
            if (read <= 0) break
            val keep = minOf(read.toLong(), MAX_MANIFEST_BYTES - total).toInt()
            out.write(buffer, 0, keep)
            total += keep
        }
        return out.toString(Charsets.UTF_8.name())
    }

    // ── F7: downloaded files read from local cache bytes only ────────────

    suspend fun readDownloaded(
        context: Context,
        record: DownloadRecord,
        durationMs: Long = 0L,
        budgetOverrideMs: Long? = null
    ): List<ChapterMark>? {
        val cacheKey = "download:${record.id}"
        cache.get(cacheKey, durationMs)?.let { cached ->
            Log.i(TAG, "cache hit: ${cached.size} chapter mark(s) (local download)")
            return cached
        }
        if (DownloadsManager.playbackCacheKey(record) == null) {
            Log.i(TAG, "read skipped: adaptive local download")
            note("unsupported reason=local-adaptive host=download")
            return null
        }
        val factory = DownloadsManager.playbackDataSourceFactory(context.applicationContext, record)
        if (factory == null) {
            Log.w(TAG, "read failed: local download cache unavailable")
            note("unusable host=download")
            return null
        }
        val budget = budgetOverrideMs ?: budgetMs
        val marks = withTimeoutOrNull(budget) {
            withContext(Dispatchers.IO) {
                runCatchingCancellable { readLocalContainer(factory, record, durationMs) }
                    .onFailure { Log.w(TAG, "local chapter read failed", it) }
                    .getOrNull()
            }
        }
        if (marks == null) {
            Log.w(TAG, "local chapter read failed")
            note("unusable local host=download")
            return null
        }
        cache.put(cacheKey, marks)
        note("local marks=${marks.size} host=download")
        return normaliseChapters(marks, durationMs)
    }

    private fun readLocalContainer(
        factory: DataSource.Factory,
        record: DownloadRecord,
        durationMs: Long
    ): List<ChapterMark>? {
        val total = record.totalBytes.takeIf { it > 0L }
        val headLen = minOf(FIRST_STAGE_BYTES, total ?: FIRST_STAGE_BYTES)
        var head = readLocalRange(factory, record, 0L, headLen) ?: return null
        val kind = containerKind(record.sourceUrl, head)
        var scan: ChapterScan = when (kind) {
            ContainerKind.MATROSKA -> scanMatroska(head)
            ContainerKind.MP4 -> scanMp4(head)
            ContainerKind.UNKNOWN -> ChapterScan.Unreadable
        }
        if (scan is ChapterScan.Truncated && kind != ContainerKind.MP4 && HEAD_BYTES > head.size) {
            readLocalRange(factory, record, 0L, HEAD_BYTES)?.let { extended ->
                if (extended.size > head.size) {
                    head = extended
                    scan = scanMatroska(head)
                }
            }
        }
        val hint = scan as? ChapterScan.Elsewhere
        if (hint != null) {
            var chaptersAt = hint.chaptersAt
            var infoAt = hint.infoAt
            var scale = hint.timestampScale
            hint.seekHeadAt?.let { hopAt ->
                readLocalRange(factory, record, hopAt, INDEX_WINDOW_BYTES)?.let { parseSeekHeadAt(it, 0) }?.let { hop ->
                    chaptersAt = chaptersAt ?: hop.chaptersAt?.let { hint.segmentDataStart + it }
                    infoAt = infoAt ?: hop.infoAt?.let { hint.segmentDataStart + it }
                }
            }
            infoAt?.let { at ->
                readLocalRange(factory, record, at, INDEX_WINDOW_BYTES)
                    ?.let { parseInfoTimestampScaleAt(it, 0) }
                    ?.takeIf { it > 0L }
                    ?.let { scale = it }
            }
            scan = if (chaptersAt == null) {
                ChapterScan.Marks(emptyList())
            } else {
                val header = readLocalRange(factory, record, chaptersAt, INDEX_WINDOW_BYTES)
                val declared = header?.let { ebmlElementPayloadSize(it, 0) }
                if (header == null || declared == null || declared > MAX_CHAPTERS_ELEMENT) {
                    ChapterScan.Unreadable
                } else {
                    val exact = if (declared > header.size - 2) {
                        readLocalRange(factory, record, chaptersAt, declared + 32L)
                    } else {
                        header
                    }
                    exact?.let { parseChaptersElementAt(it, 0, scale) }
                        ?.let { ChapterScan.Marks(it) }
                        ?: ChapterScan.Unreadable
                }
            }
        }
        var moovBytes: ByteArray? = if (scan is ChapterScan.Marks) head else null
        val looksMp4 = kind == ContainerKind.MP4 ||
            (kind == ContainerKind.UNKNOWN && looksLikeMp4(head))
        if (looksMp4 && scan !is ChapterScan.Marks && total != null) {
            val windowStart = (total - TAIL_BYTES).coerceAtLeast(0L)
            val tail = readLocalRange(factory, record, windowStart, total - windowStart)
            val span = tail?.let { findMoovInTail(it, windowStart, total) }
            if (span != null) {
                val boxSize = span.endExclusive - span.start
                val box = if (span.start >= windowStart && boxSize <= tail.size.toLong()) {
                    val off = (span.start - windowStart).toInt()
                    tail.copyOfRange(off, off + boxSize.toInt())
                } else {
                    readLocalRange(factory, record, span.start, boxSize)
                }
                if (box != null) {
                    scan = parseMp4MoovBox(box)
                    moovBytes = box
                }
            }
        }
        val marksScan = scan as? ChapterScan.Marks
        if (marksScan != null && moovBytes != null) {
            val samples = parseMp4ChapterSamples(moovBytes)
            if (!samples.isNullOrEmpty()) {
                mp4ChapterTitleWindow(samples, TITLE_WINDOW_CAP)?.let { window ->
                    readLocalRange(factory, record, window.first, window.second - window.first + 1L)
                        ?.let { titleBytes ->
                            scan = ChapterScan.Marks(mp4ChapterMarks(samples, titleBytes, window.first))
                        }
                }
            }
        }
        return (scan as? ChapterScan.Marks)?.marks?.let { normaliseChapters(it, durationMs) }
    }

    private fun readLocalRange(
        factory: DataSource.Factory,
        record: DownloadRecord,
        from: Long,
        length: Long
    ): ByteArray? {
        if (length <= 0L) return null
        val capped = minOf(length, MAX_BODY_BYTES)
        val dataSource = runCatching { factory.createDataSource() }.getOrNull() ?: return null
        val spec = DataSpec.Builder()
            .setUri(Uri.parse(record.sourceUrl))
            .setPosition(from.coerceAtLeast(0L))
            .setLength(capped)
            .apply {
                DownloadsManager.playbackCacheKey(record)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { setKey(it) }
            }
            .build()
        return try {
            dataSource.open(spec)
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var remaining = capped
            while (remaining > 0L) {
                val want = minOf(buffer.size.toLong(), remaining).toInt()
                val read = try {
                    dataSource.read(buffer, 0, want)
                } catch (_: Exception) {
                    -1
                }
                if (read <= 0) break
                out.write(buffer, 0, read)
                remaining -= read
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { dataSource.close() }
        }
    }

    /**
     * The host of [url] for the log lines, or "?" when it will not parse. Never
     * the URL itself: its query string is a credential.
     */
    private fun hostOf(url: String): String =
        runCatching { Request.Builder().url(url).build().url.host }.getOrNull() ?: "?"

    private suspend fun downloadAndRead(
        url: String,
        headers: Map<String, String>,
        cacheDir: File?,
        budgetMs: Long
    ): ChapterLoad = withContext(Dispatchers.IO) {
        lastHttpCode = 0
        val dir = cacheDir?.takeIf { it.isDirectory }
            ?: File(System.getProperty("java.io.tmpdir") ?: ".")
        // Warm the origin with a single byte: some CDNs need the connection (or
        // the first byte) before they serve a ranged head. Given a short slice
        // of the budget so a stalled warm-up cannot eat it all.
        runCatching {
            executeWithTimeout(request(url, headers, from = 0L, to = 0L), budgetMs / 3).close()
        }
        val temp = File.createTempFile("chapters", ".head", dir)
        val deadlineAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMs)
        try {
            val first = fetch(
                url = url,
                headers = headers,
                into = temp,
                from = 0L,
                to = FIRST_STAGE_BYTES - 1,
                budgetMs = budgetMs,
                append = false
            ) ?: return@withContext ChapterLoad.Network
            if (temp.length() == 0L) {
                Log.w(TAG, "read: empty body")
                return@withContext ChapterLoad.Unusable
            }
            var bytes = temp.readBytes()
            val kind = containerKind(url, bytes)
            var scan = when (kind) {
                ContainerKind.MATROSKA -> scanMatroska(bytes)
                ContainerKind.MP4 -> scanMp4(bytes)
                ContainerKind.UNKNOWN -> ChapterScan.Unreadable
            }
            // Matroska (or an unknown head that is one): the chapters are in the
            // metadata, so bytes are the only thing missing - extend once.
            if (scan is ChapterScan.Truncated && kind != ContainerKind.MP4 &&
                first.kind == ResponseKind.PARTIAL && HEAD_BYTES > FIRST_STAGE_BYTES
            ) {
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineAt - System.nanoTime())
                if (remainingMs > 0L && fetch(
                        url = url,
                        headers = headers,
                        into = temp,
                        from = FIRST_STAGE_BYTES,
                        to = HEAD_BYTES - 1,
                        budgetMs = remainingMs,
                        append = true
                    ) != null
                ) {
                    bytes = temp.readBytes()
                    scan = scanMatroska(bytes)
                }
            }
            // MP4: a head that could not find its `moov` means the box is at the
            // tail. Read the tail and, when the box is bigger than the window,
            // exactly the box.
            var moovBytes: ByteArray? = if (scan is ChapterScan.Marks) bytes else null
            if (kind == ContainerKind.MP4 || (kind == ContainerKind.UNKNOWN && looksLikeMp4(bytes))) {
                if (scan !is ChapterScan.Marks) {
                    val fromTail = moovFromTail(url, headers, first, temp, deadlineAt)
                    if (fromTail != null) {
                        scan = fromTail.scan
                        moovBytes = fromTail.moovBytes
                    }
                }
            }
            // Matroska: the head's SeekHead named where the chapters are, so
            // read exactly that element (spec 2026-12-08, F1). A file with
            // chapters after its clusters used to answer "no chapters" here.
            val hint = scan as? ChapterScan.Elsewhere
            if (hint != null) {
                scan = chaptersThroughIndex(url, headers, hint, temp, deadlineAt)
            }
            // MP4: the chapter TRACK's times are in the moov; its titles are
            // the track's own samples, read in one bounded range (F2).
            val marksScan = scan as? ChapterScan.Marks
            val moov = moovBytes
            if (marksScan != null && moov != null) {
                scan = withMp4Titles(marksScan, moov, url, headers, temp, deadlineAt)
            }
            when (scan) {
                is ChapterScan.Marks ->{
                    note("bytes=${temp.length()} container=${kind.name.lowercase()}")
                    // Raw marks are cached; the duration filter runs on read.
                    ChapterLoad.Marks(scan.marks)
                }
                else -> ChapterLoad.Unusable
            }
        } finally {
            runCatching { temp.delete() }
        }
    }

    /**
     * The `moov` hunt for a file whose chapters are not in the head: read the
     * tail, locate the box, and parse it — from the window when it fits, from its
     * own range when it does not.
     *
     * Null when the file's size was never disclosed (no tail to ask for) or the
     * box is not in the tail either.
     */
    private suspend fun moovFromTail(
        url: String,
        headers: Map<String, String>,
        first: Slice,
        head: File,
        deadlineAt: Long
    ): MoovScan? {
        val fileSize = first.totalBytes?.takeIf { it > 0L } ?: return null
        val windowStart = (fileSize - TAIL_BYTES).coerceAtLeast(0L)
        val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineAt - System.nanoTime())
        if (remainingMs <= 0L) return null
        val tail = File.createTempFile("chapters", ".tail", head.parentFile ?: return null)
        try {
            fetch(
                url = url,
                headers = headers,
                into = tail,
                from = windowStart,
                to = fileSize - 1L,
                budgetMs = remainingMs,
                append = false
            ) ?: return null
            val tailBytes = tail.readBytes()
            val span = findMoovInTail(tailBytes, windowStart, fileSize) ?: return null
            val boxSize = span.endExclusive - span.start
            if (span.start >= windowStart && boxSize <= tailBytes.size.toLong()) {
                val offset = (span.start - windowStart).toInt()
                val box = tailBytes.copyOfRange(offset, offset + boxSize.toInt())
                return MoovScan(parseMp4MoovBox(box), box)
            }
            // The box is bigger than the window: fetch exactly it.
            val exactMs = TimeUnit.NANOSECONDS.toMillis(deadlineAt - System.nanoTime())
            if (exactMs <= 0L) return null
            val box = File.createTempFile("chapters", ".moov", head.parentFile ?: return null)
            try {
                fetch(
                    url = url,
                    headers = headers,
                    into = box,
                    from = span.start,
                    to = span.endExclusive - 1L,
                    budgetMs = exactMs,
                    append = false
                ) ?: return null
                val read = box.readBytes()
                return MoovScan(parseMp4MoovBox(read), read)
            } finally {
                runCatching { box.delete() }
            }
        } finally {
            runCatching { tail.delete() }
        }
    }

    /** What the tail hunt found: the scan, and the `moov` box's own bytes. */
    private class MoovScan(val scan: ChapterScan, val moovBytes: ByteArray?)

    /**
     * Answers a Matroska head's [ChapterScan.Elsewhere]: read the indexed
     * Chapters element (one busy/hop SeekHead is followed first), with the
     * file's own TimestampScale from its indexed Info.
     *
     * Any failure here is Unusable - cannot-say - and so is never cached (F4).
     */
    private suspend fun chaptersThroughIndex(
        url: String,
        headers: Map<String, String>,
        hint: ChapterScan.Elsewhere,
        head: File,
        deadlineAt: Long
    ): ChapterScan {
        var chaptersAt = hint.chaptersAt
        var infoAt = hint.infoAt
        var scale = hint.timestampScale
        // One hop: a first SeekHead may point at a second one, which is legal
        // when the head's own index table is full. Never an unbounded chain.
        val hopAt = hint.seekHeadAt
        if (chaptersAt == null && hopAt != null) {
            val hopBytes = fetchWindow(url, headers, head, hopAt, INDEX_WINDOW_BYTES, deadlineAt)
                ?: return ChapterScan.Unreadable
            val hop = parseSeekHeadAt(hopBytes, 0) ?: return ChapterScan.Unreadable
            chaptersAt = hop.chaptersAt?.let { hint.segmentDataStart + it }
            infoAt = infoAt ?: hop.infoAt?.let { hint.segmentDataStart + it }
        }
        if (infoAt != null) {
            fetchWindow(url, headers, head, infoAt, INDEX_WINDOW_BYTES, deadlineAt)
                ?.let { infoBytes -> parseInfoTimestampScaleAt(infoBytes, 0) }
                ?.takeIf { it > 0L }
                ?.let { scale = it }
        }
        val at = chaptersAt ?: return ChapterScan.Marks(emptyList())
        val header = fetchWindow(url, headers, head, at, INDEX_WINDOW_BYTES, deadlineAt)
            ?: return ChapterScan.Unreadable
        val declared = ebmlElementPayloadSize(header, 0) ?: return ChapterScan.Unreadable
        if (declared > MAX_CHAPTERS_ELEMENT) {
            // A Chapters element this big is not a chapter list worth the bytes.
            return ChapterScan.Unreadable
        }
        val marks = if (declared > header.size - 2) {
            val exact = fetchWindow(
                url = url,
                headers = headers,
                head = head,
                from = at,
                length = declared + 32L,
                deadlineAt = deadlineAt
            ) ?: return ChapterScan.Unreadable
            parseChaptersElementAt(exact, 0, scale)
        } else {
            parseChaptersElementAt(header, 0, scale)
        }
        return marks?.let { ChapterScan.Marks(it) } ?: ChapterScan.Unreadable
    }

    /**
     * The MP4 chapter track's titles, read in one bounded range (F2).
     *
     * A title read that fails, or a track whose samples are too spread out to
     * be worth one range, leaves the marks untitled - never absent.
     */
    private suspend fun withMp4Titles(
        scan: ChapterScan.Marks,
        moovBytes: ByteArray,
        url: String,
        headers: Map<String, String>,
        head: File,
        deadlineAt: Long
    ): ChapterScan {
        val samples = parseMp4ChapterSamples(moovBytes) ?: return scan
        if (samples.isEmpty()) return scan
        val window = mp4ChapterTitleWindow(samples, TITLE_WINDOW_CAP) ?: return scan
        val titleBytes = fetchWindow(
            url = url,
            headers = headers,
            head = head,
            from = window.first,
            length = window.second - window.first + 1L,
            deadlineAt = deadlineAt
        )
        return ChapterScan.Marks(
            mp4ChapterMarks(samples, titleBytes, window.first)
        )
    }

    /**
     * One bounded read of [length] bytes at [from], or null when they did not
     * arrive inside the deadline.
     *
     * Every fetch here is ranged and capped; there is no path that downloads a
     * film to find its chapters.
     */
    private suspend fun fetchWindow(
        url: String,
        headers: Map<String, String>,
        head: File,
        from: Long,
        length: Long,
        deadlineAt: Long
    ): ByteArray? {
        if (length <= 0L || length > MAX_BODY_BYTES) return null
        val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineAt - System.nanoTime())
        if (remainingMs <= 0L) return null
        val file = File.createTempFile("chapters", ".window", head.parentFile ?: return null)
        return try {
            fetch(
                url = url,
                headers = headers,
                into = file,
                from = from,
                to = from + length - 1L,
                budgetMs = remainingMs,
                append = false
            )
            file.takeIf { it.length() > 0L }?.readBytes()
        } finally {
            runCatching { file.delete() }
        }
    }

    /** Which container the bytes are, from the URL first and the magic second. */
    private fun containerKind(url: String, bytes: ByteArray): ContainerKind = when {
        looksLikeMatroska(bytes) -> ContainerKind.MATROSKA
        looksLikeMp4(bytes) -> ContainerKind.MP4
        resolveMimeType(url) == MimeTypes.VIDEO_MATROSKA -> ContainerKind.MATROSKA
        resolveMimeType(url) == MimeTypes.VIDEO_MP4 -> ContainerKind.MP4
        else -> ContainerKind.UNKNOWN
    }

    private enum class ContainerKind { MATROSKA, MP4, UNKNOWN }

    /** Whether a fetched slice was the requested range or the whole entity. */
    private enum class ResponseKind { PARTIAL, FULL }

    /** One response: what kind it was, and how big the file is when it said so. */
    private data class Slice(val kind: ResponseKind, val totalBytes: Long?)

    /**
     * Fetches bytes [from]..[to] of [url] into [into], appending when asked.
     *
     * Null when the bytes did not arrive (HTTP error, timeout, connection) — the
     * NETWORK failure. A body is copied up to [MAX_BODY_BYTES] and no further:
     * an origin that ignored the range is answering with the whole entity, and
     * the reader parses what it received rather than downloading a film.
     */
    private suspend fun fetch(
        url: String,
        headers: Map<String, String>,
        into: File,
        from: Long,
        to: Long,
        budgetMs: Long,
        append: Boolean
    ): Slice? =
        if (budgetMs <= 0L) {
            null
        } else {
            executeWithTimeout(request(url, headers, from = from, to = to), budgetMs)
                .use { response ->
                    lastHttpCode = response.code
                    if (response.code == 200 && from > 0L) {
                        // The host IGNORED the Range and is sending the whole
                        // entity where a slice was asked for. Parsing it as the
                        // requested bytes would read a wrong offset as a head
                        // (spec 2026-12-08, F3), so it is dropped.
                        Log.w(TAG, "chapter range ignored: HTTP 200 for bytes=$from-")
                        null
                    } else if (response.code != 206 && !response.isSuccessful) {
                        Log.w(TAG, "chapter head request: HTTP ${response.code}")
                        null
                    } else if (
                        response.code == 206 &&
                        !rangeStartsAt(response.header("Content-Range"), from)
                    ) {
                        // A 206 for a DIFFERENT slice is a host error, not this
                        // file's head: never parsed as if it were (F3).
                        Log.w(TAG, "chapter range mismatch for bytes=$from-")
                        null
                    } else {
                        var written = 0L
                        response.body.byteStream().use { input ->
                            FileOutputStream(into, append).use { output ->
                                written = copyBounded(input, output)
                            }
                        }
                        val partial = response.code == 206
                        val total = when {
                            partial -> totalFromContentRange(response.header("Content-Range"))
                            else -> response.header("Content-Length")?.toLongOrNull()
                                ?.takeIf { it > 0L }
                        }
                        if (written <= 0L) null else Slice(
                            kind = if (partial) ResponseKind.PARTIAL else ResponseKind.FULL,
                            totalBytes = total
                        )
                    }
                }
        }

    /** Copies at most [MAX_BODY_BYTES]; answers how many bytes it wrote. */
    private fun copyBounded(input: InputStream, output: FileOutputStream): Long {
        val buffer = ByteArray(64 * 1024)
        var written = 0L
        while (written < MAX_BODY_BYTES) {
            val read = input.read(buffer)
            if (read <= 0) break
            val room = (MAX_BODY_BYTES - written).coerceAtMost(read.toLong()).toInt()
            output.write(buffer, 0, room)
            written += room
            if (room < read) break
        }
        return written
    }

    /**
     * Whether a `Content-Range` header starts at [from].
     *
     * A header that is absent (some CDNs omit it) or unparseable is accepted:
     * there is nothing to check it against, and the byte cap is the remaining
     * guard.
     */
    private fun rangeStartsAt(header: String?, from: Long): Boolean {
        if (header.isNullOrBlank()) return true
        val start = header.substringAfter("bytes", "")
            .trim()
            .substringBefore('-')
            .trim()
            .toLongOrNull()
            ?: return true
        return start == from
    }

    /**
     * The file's own size from a `Content-Range: bytes 0-524287/1234567890`
     * header, or null when the header does not carry one (a `*` total).
     */
    private fun totalFromContentRange(header: String?): Long? {
        val total = header?.substringAfterLast('/', "")?.trim().orEmpty()
        return total.toLongOrNull()?.takeIf { it > 0L }
    }

    private fun request(
        url: String,
        headers: Map<String, String>,
        from: Long,
        to: Long
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Range", "bytes=$from-$to")
            .header("Accept", "*/*")
        headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) builder.header(key, value)
        }
        return builder.get().build()
    }

    /**
     * Runs one call with a whole-call deadline of [timeoutMs].
     * [okhttp3.Call.timeout] bounds the blocking body read too, which is what
     * makes a stalled server resolve inside the budget.
     */
    private fun executeWithTimeout(request: Request, timeoutMs: Long) =
        client.newCall(request).also {
            it.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        }.execute()
}
