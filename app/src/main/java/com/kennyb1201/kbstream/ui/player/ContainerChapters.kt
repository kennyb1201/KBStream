package com.kennyb1201.kbstream.ui.player

import android.util.Log
import androidx.media3.common.MimeTypes
import com.kennyb1201.kbstream.data.network.BaseHttpClient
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

    /** How long the whole read (warm-up + head + parse) may take. */
    @Volatile
    internal var budgetMs: Long = 6_000L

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
        durationMs: Long = 0L
    ): List<ChapterMark>? {
        if (!isReadable(url)) {
            Log.i(TAG, "read skipped: URL not a file (host=${hostOf(url)})")
            return null
        }
        cache.get(url)?.let { cached ->
            Log.i(TAG, "cache hit: ${cached.size} chapter mark(s) (host=${hostOf(url)})")
            return cached
        }
        // The cache write is [chapterReadCached]'s: it stores a real answer and
        // never a failure, which is the rule the whole retry story rests on.
        val loaded = chapterReadCached(url, cache) {
            withTimeoutOrNull(budgetMs) {
                runCatchingCancellable { downloadAndRead(url, headers, cacheDir, budgetMs, durationMs) }
                    .onFailure { Log.w(TAG, "chapter read failed", it) }
                    .getOrNull()
            } ?: ChapterLoad.Network
        }
        return when (loaded) {
            ChapterLoad.Network -> {
                record(url, ChapterFailure.NETWORK)
                Log.w(TAG, "read: bytes never arrived (host=${hostOf(url)})")
                null
            }
            ChapterLoad.Unusable -> {
                record(url, ChapterFailure.UNUSABLE)
                Log.w(TAG, "read: head arrived, carries no usable chapters (host=${hostOf(url)})")
                null
            }
            is ChapterLoad.Marks -> {
                clearFailure(url)
                Log.i(
                    TAG,
                    "read: ${loaded.marks.size} chapter mark(s) from the container " +
                        "(host=${hostOf(url)})"
                )
                loaded.marks
            }
        }
    }

    /** The recorded failure kind for [url], without consuming it. Test seam. */
    internal fun failureKind(url: String): ChapterFailure? = synchronized(failures) { failures[url] }

    private fun record(url: String, kind: ChapterFailure) {
        synchronized(failures) { failures[url] = kind }
    }

    private fun clearFailure(url: String) {
        synchronized(failures) { failures.remove(url) }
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
        budgetMs: Long,
        durationMs: Long
    ): ChapterLoad = withContext(Dispatchers.IO) {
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
            if (kind == ContainerKind.MP4 || (kind == ContainerKind.UNKNOWN && looksLikeMp4(bytes))) {
                if (scan !is ChapterScan.Marks) {
                    scan = moovFromTail(url, headers, first, temp, deadlineAt) ?: scan
                }
            }
            when (scan) {
                is ChapterScan.Marks -> ChapterLoad.Marks(
                    normaliseChapters(scan.marks, durationMs)
                )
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
    ): ChapterScan? {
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
                return parseMp4MoovBox(tailBytes.copyOfRange(offset, offset + boxSize.toInt()))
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
                return parseMp4MoovBox(box.readBytes())
            } finally {
                runCatching { box.delete() }
            }
        } finally {
            runCatching { tail.delete() }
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
                    if (response.code != 206 && !response.isSuccessful) {
                        Log.w(TAG, "chapter head request: HTTP ${response.code}")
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
