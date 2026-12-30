package com.kennyb1201.kbstream.ui.player

import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.player.AudioLanguageGuard
import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import okhttp3.Request

/**
 * The content's frame rate, read from the stream's OWN bytes before playback.
 *
 * Why this exists: the whole frame-rate-matching chain starts at
 * [FrameRateMatcher.onContentFrameRate], and nobody calls it when the player
 * itself does not know the rate. Addon streams frequently carry no fps at all —
 * ExoPlayer's `Format.frameRate` is `NO_VALUE` and mpv's `videoFrameRate` is
 * never reported — so the matcher logs "no usable frame rate was reported" and
 * the panel never switches, even on a box whose HDMI output demonstrably
 * supports 24p. The declared rate is in the container's own header, and a few
 * megabytes of the head is enough to read it.
 *
 * Deliberate limits, all chosen to fail quiet:
 *  - Only http(s) file URLs. A live/playlist URL is the caller's "don't bother"
 *    (a live TV playlist is 60 fps anyway, and its bytes never end). Obvious
 *    manifests are refused here as well.
 *  - The platform [MediaExtractor] reads `KEY_FRAME_RATE` off the head chunk
 *    first. Matroska WEB-DLs usually do not declare a rate there at all, and
 *    the cadence is in the sample timestamps the head already carries, so the
 *    declared path is followed by a bounded timestamp estimate
 *    ([MAX_TIMESTAMP_SAMPLES] samples, inside the existing [budgetMs] timeout):
 *    a truncated head that stalls while being walked degrades to null exactly
 *    like every other failure, rather than hanging anything.
 *  - The whole probe gets [budgetMs]; any failure, timeout, or unparseable head
 *    returns null, which every caller treats as "the probe said nothing" — so
 *    today's code paths run byte for byte.
 *  - Results go through [FrameRateMatch.normalise], so probe junk (0, NaN,
 *    absurd) is refused exactly like player-reported junk.
 *
 * The cache is in memory for the life of the process. No disk: the probe is
 * cheap, and addon URLs are signed and expiring, so a disk entry would mostly
 * be a stale row nobody can ever hit.
 */
internal object FrameRateProbe {

    /**
     * One head's reading: the rate its own video track declares (or its sample
     * timestamps imply), plus two facts about that same track read in the same
     * pass — its declared height and whether it is Dolby Vision.
     *
     * The height and the DV flag exist for the launch-time routing rule in
     * `PlayerEngine` (a 24 fps title at 1080p and below may open in MPV). They
     * come from the track format the rate came from, never from the release
     * name: a release tag is not a fact about the file (see StreamRanker).
     * Both are null/false when the track does not declare them, which the rule
     * treats as "cannot say" and fails closed.
     */
    internal data class Reading(
        val fps: Double?,
        val height: Int?,
        val isDolbyVision: Boolean,
        /** Every audio track's KEY_LANGUAGE, in track order. */
        val audioLanguages: List<String> = emptyList(),
        /** Whether the audio track list could be read completely. */
        val audioParseState: AudioParseState = AudioParseState.CANNOT_SAY
    )

    private const val TAG = "PLAYER_AFR"

    /**
     * The most of the head this probe will fetch. A container declares its video
     * track's rate in the first few kilobytes; 4 MB is generous headroom for a
     * box that served a slow start, and for the timestamp fallback, which needs
     * a couple of seconds of samples to see a cadence.
     *
     * It is a CEILING, not the request: see [FIRST_STAGE_BYTES].
     */
    private const val HEAD_BYTES = 4_194_304L

    /**
     * The slice fetched first, before anything else is asked for.
     *
     * The probe used to ranged-GET all 4 MB in one request while the player was
     * still filling its start gate - competing with the video fill for the bytes
     * the viewer was waiting on, and paying for them on every launch. Most
     * containers answer from much less: MP4 and Matroska put the track header in
     * the first few kilobytes, so the declared rate is readable from a slice.
     *
     * A head that carries no rate in this slice (the timestamp fallback needs
     * samples to walk) is extended by one more ranged request for the rest of
     * [HEAD_BYTES] - the difference, not the whole head again - and re-parsed. A
     * source that answers in this slice never pays for the rest.
     */
    private const val FIRST_STAGE_BYTES = 524_288L

    /**
     * How many sample timestamps the fallback estimate walks. A dozen samples
     * are enough to see a cadence and 48 cost nothing on a head that is already
     * in memory.
     */
    private const val MAX_TIMESTAMP_SAMPLES = 48

    /** Manifests and playlists are not files to parse. */
    private val NON_FILE_SUFFIXES = listOf(".m3u8", ".m3u", ".mpd", ".ism")

    /**
     * How many probed URLs either map keeps.
     *
     * Both used to be unbounded `ConcurrentHashMap`s living for the whole
     * process (audit AFR C12). A television sticks around for days and every
     * distinct addon/debrid URL probed added an entry - and since signed URLs
     * rotate, the cache rarely hit and mostly accumulated. Small on purpose: the
     * entries that matter are the few sources of the title being watched, and
     * this is a cache, not a record.
     */
    private const val MAX_TRACKED_URLS = 32

    private val cacheLock = Any()

    /**
     * URL → [Reading], most-recently-used last, bounded by [MAX_TRACKED_URLS].
     *
     * An LRU rather than the plain map it was: a hit is still a hit, but the
     * oldest entry is dropped once the cap is reached, so a long-lived process
     * cannot grow this without limit.
     *
     * It holds the WHOLE reading, not just the rate, for one field reason: the
     * launch probe reads a title's head to decide the engine, and the player's
     * own AFR probe asks for the same URL seconds later. Storing the rate alone
     * would answer that second caller but lose the height/DV facts the launch
     * had already paid for.
     */
    private val cache = object : LinkedHashMap<String, Reading>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Reading>?): Boolean =
            size > MAX_TRACKED_URLS
    }

    /**
     * URL → why its last probe came back null, for the one-shot retry decision
     * (see [consumeNetworkFailure]). Consumed rather than read by production:
     * the call sites ask once per URL and are answered false from then on.
     * Bounded for the same reason as [cache] - and because evicting a failure
     * only means that URL may be probed again later, which is what the retry was
     * for in the first place.
     */
    private val failures = object : LinkedHashMap<String, ProbeFailure>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, ProbeFailure>?
        ): Boolean = size > MAX_TRACKED_URLS
    }

    /** Reads the cached reading for [url], or null. */
    private fun cachedReading(url: String): Reading? = synchronized(cacheLock) { cache[url] }

    /** Replaces the cached reading for [url]. */
    private fun cacheReading(url: String, reading: Reading) =
        synchronized(cacheLock) { cache[url] = reading }

    private fun recordFailure(url: String, kind: ProbeFailure) =
        synchronized(cacheLock) { failures[url] = kind }

    private fun clearFailure(url: String) =
        synchronized(cacheLock) { failures.remove(url) }

    private fun takeFailure(url: String): ProbeFailure? =
        synchronized(cacheLock) { failures.remove(url) }

    private fun peekFailure(url: String): ProbeFailure? =
        synchronized(cacheLock) { failures[url] }

    /**
     * How long the whole probe (warm-up + head + parse) may take. Settable so a
     * test can drive the timeout path without waiting the production budget.
     */
    @Volatile
    internal var budgetMs: Long = 6_000L

    /**
     * Reads one head into a [Reading]. Extracted as a seam because
     * [MediaExtractor] is an Android native API a JVM unit test cannot drive;
     * production never overrides it.
     */
    @Volatile
    internal var trackReader: (File) -> Reading? = { extractTrack(it) }

    private val client by lazy {
        BaseHttpClient.derived {
            connectTimeout(3, TimeUnit.SECONDS)
            readTimeout(4, TimeUnit.SECONDS)
        }
    }

    /**
     * Runs one call with a whole-call deadline of [timeoutMs]. [okhttp3.Call.timeout]
     * bounds the blocking body read too, which is what makes a stalled server
     * resolve inside the budget instead of hanging on a socket read.
     */
    private fun executeWithTimeout(request: Request, timeoutMs: Long) = client.newCall(request).also {
        it.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
    }.execute()

    /**
     * Whether [url] is a file the probe can read a rate out of. http(s) only,
     * with the obvious manifest extensions refused: a live playlist's bytes
     * never end and carry no rate, so asking is pure waste.
     */
    fun isProbeable(url: String): Boolean {
        val clean = url.substringBefore('#').substringBefore('?').lowercase()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false
        return NON_FILE_SUFFIXES.none { clean.endsWith(it) }
    }

    /**
     * The content's fps, or null when the probe cannot say. Never throws;
     * [headers] are the stream's own request headers, forwarded because debrid
     * and signed URLs need them.
     */
    suspend fun probe(url: String, headers: Map<String, String>): Double? =
        probe(url, headers, cacheDir = null)

    /**
     * As [probe], writing the transient head file into [cacheDir] when the
     * caller has one. A null or unusable [cacheDir] falls back to the process
     * temp directory; a probe that cannot write a temp file simply returns null.
     *
     * [budgetMs] is the whole-call deadline, defaulting to the process budget so
     * every existing caller is untouched. The one caller that passes a larger
     * one is the retry, whose whole point is that a slow host's cold start did
     * not fit the first budget; the deadline reaches the HTTP requests
     * themselves ([downloadAndRead]), not just the coroutine around them.
     */
    suspend fun probe(
        url: String,
        headers: Map<String, String>,
        cacheDir: File?,
        budgetMs: Long = FrameRateProbe.budgetMs
    ): Double? = read(url, headers, cacheDir, budgetMs)?.fps

    /**
     * The full reading for [url], or null when the probe cannot say — the same
     * call [probe] makes, keeping the height and DV facts it used to discard.
     *
     * Every refusal below is a null, exactly as [probe] documents: a caller that
     * needs fps alone keeps using [probe], and the launch-time engine rule reads
     * this so one head fetch answers both questions.
     */
    suspend fun read(
        url: String,
        headers: Map<String, String>,
        cacheDir: File? = null,
        budgetMs: Long = FrameRateProbe.budgetMs
    ): Reading? {
        // Every null return names itself. The probe says nothing on at least
        // five different paths, so without these the field log cannot tell
        // "the probe never ran" from "it ran and found nothing" - which is
        // exactly the ambiguity a field report of a missing AFR switch leaves.
        if (!isProbeable(url)) {
            Log.i(TAG, "probe skipped: URL not probeable (host=${hostOf(url)})")
            PlaybackSessionTrace.note(
                AudioLanguageGuard.probeCannotSayTrace("manifest", hostOf(url))
            )
            return null
        }
        // A cache hit used to return silently, which is why a field capture
        // showed a rate offered to the panel with no `probed ...` line before
        // it and read as if the probe had never run. Host only: the URL may be
        // a signed debrid link.
        cachedReading(url)?.let { cached ->
            Log.i(TAG, "probe cache hit: ${cached.fps} fps (host=${hostOf(url)})")
            return cached
        }
        val reading = withTimeoutOrNull(budgetMs) {
            runCatchingCancellable { downloadAndRead(url, headers, cacheDir, budgetMs) }
                .onFailure { Log.w(TAG, "frame-rate probe failed", it) }
                .getOrNull()
        }
        if (reading == null) {
            // The bytes never arrived: timeout, refused, connection died. The
            // one failure a retry can fix, so it is the one recorded.
            recordFailure(url, ProbeFailure.NETWORK)
            Log.w(TAG, "probe: no reading (timeout or download failed, host=${hostOf(url)})")
            PlaybackSessionTrace.note(
                AudioLanguageGuard.probeCannotSayTrace("no-tracks", hostOf(url))
            )
            return null
        }
        val measured = reading.fps
        if (measured == null) {
            // Audio-only readings still cache even when there is no frame rate:
            // the wrong-language hint needs the audio languages, not fps. A head
            // with no parseable audio metadata stays cannot-say.
            if (reading.audioParseState == AudioParseState.PARSED &&
                reading.audioLanguages.isNotEmpty()
            ) {
                clearFailure(url)
                cacheReading(url, reading)
                Log.i(
                    TAG,
                    "probe: audio-only reading [${reading.audioLanguages.joinToString(",")}] " +
                        "(host=${hostOf(url)})"
                )
                return reading
            }
            // The head ARRIVED and carried no rate at all: no declared key, and
            // no cadence in its timestamps either. Its own line, because "there
            // was no reading to refuse" and "a reading that describes no
            // content" are different field stories - and the retry turns on
            // exactly the difference between this and the bytes never arriving
            // (re-downloading the same head returns the same nothing, so this
            // must NOT set off the retry).
            recordFailure(url, ProbeFailure.UNUSABLE)
            Log.w(TAG, "probe: head arrived but carries no usable rate (host=${hostOf(url)})")
            PlaybackSessionTrace.note(
                AudioLanguageGuard.probeCannotSayTrace(
                    if (reading.audioParseState == AudioParseState.CANNOT_SAY) "no-lang-key"
                    else "no-tracks",
                    hostOf(url)
                )
            )
            return null
        }
        val fps = FrameRateMatch.normalise(measured)
        if (fps == null) {
            // A numeric reading that describes no content (0, NaN, absurd). The
            // head arrived, so a second download would return the same number:
            // no retry here either.
            recordFailure(url, ProbeFailure.UNUSABLE)
            Log.w(TAG, "probe: reading $measured fps unusable (host=${hostOf(url)})")
            return null
        }
        clearFailure(url)
        val complete = reading.copy(fps = fps)
        cacheReading(url, complete)
        Log.i(TAG, "probed $fps fps from the stream head")
        return complete
    }

    /**
     * Whether this URL's last probe failed on the NETWORK - the host was slow or
     * unreachable rather than the head being unreadable - consuming the record
     * so the answer can be true at most once per URL per process, which is what
     * keeps the retry from becoming a loop.
     *
     * False when the last probe said [ProbeFailure.UNUSABLE] (the same head
     * would be downloaded for the same answer), when it succeeded (the record is
     * cleared by a success), and when the URL was never probed at all - a live
     * channel's URL, say, or a probe that had not finished yet.
     */
    internal fun consumeNetworkFailure(url: String): Boolean =
        takeFailure(url) == ProbeFailure.NETWORK

    /**
     * The recorded failure kind for [url] without consuming it, or null when
     * nothing was recorded. Test seam: production only ever asks
     * [consumeNetworkFailure], but the rule that an unreadable head must not
     * arm the retry is a distinction a test has to be able to see.
     */
    internal fun failureKind(url: String): ProbeFailure? = peekFailure(url)

    /**
     * The host of [url] for the log lines, or "?" when it will not parse.
     *
     * Never the URL itself: addon and debrid links are signed, so their query
     * string is a credential, and a field log is a thing users paste in public.
     */
    private fun hostOf(url: String): String =
        runCatching { Request.Builder().url(url).build().url.host }.getOrNull() ?: "?"

    private suspend fun downloadAndRead(
        url: String,
        headers: Map<String, String>,
        cacheDir: File?,
        budgetMs: Long
    ): Reading? = withContext(Dispatchers.IO) {
        val dir = cacheDir?.takeIf { it.isDirectory }
            ?: File(System.getProperty("java.io.tmpdir") ?: ".")
        // Warm the origin with a single byte first: some CDNs need the warmed
        // connection (or the first byte) before a ranged head is served. Given
        // a short slice of the budget so a stalled warm-up cannot eat it all.
        runCatching {
            executeWithTimeout(request(url, headers, from = 0L, to = 0L), budgetMs / 3)
                .close()
        }
        val temp = File.createTempFile("afrprobe", ".head", dir)
        val deadlineAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMs)
        try {
            // Stage one: the slice a container declares its cadence in.
            val first = fetchHead(
                url = url,
                headers = headers,
                into = temp,
                from = 0L,
                to = FIRST_STAGE_BYTES - 1,
                budgetMs = budgetMs,
                append = false
            ) ?: return@withContext null
            if (temp.length() == 0L) {
                Log.w(TAG, "probe head: empty body")
                return@withContext null
            }
            var audioFallback: Reading? = null
            trackReader(temp)?.let { firstReading ->
                if (firstReading.fps != null) {
                    Log.i(TAG, "probe: rate read from the first ${FIRST_STAGE_BYTES / 1024} KB")
                    return@withContext firstReading
                }
                if (firstReading.audioParseState == AudioParseState.PARSED &&
                    firstReading.audioLanguages.isNotEmpty()
                ) {
                    audioFallback = firstReading
                }
            }
            // No rate in the slice. Either those bytes are all there is (the
            // origin ignored the range), or this head needs the rest of the
            // timestamp samples - fetched as the remaining range, not again.
            if (first == HeadSlice.FULL_BODY || HEAD_BYTES <= FIRST_STAGE_BYTES) {
                return@withContext audioFallback
                    ?: Reading(fps = null, height = null, isDolbyVision = false)
            }
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineAt - System.nanoTime())
            if (remainingMs <= 0L) {
                return@withContext audioFallback
                    ?: Reading(fps = null, height = null, isDolbyVision = false)
            }
            fetchHead(
                url = url,
                headers = headers,
                into = temp,
                from = FIRST_STAGE_BYTES,
                to = HEAD_BYTES - 1,
                budgetMs = remainingMs,
                append = true
            ) ?: return@withContext null
            // The bytes arrived; a head this reader cannot parse is an UNUSABLE
            // reading, not a download that never completed. Keeping the two
            // apart is what stops this from arming the retry.
            trackReader(temp)?.let { secondReading ->
                if (secondReading.fps != null ||
                    (secondReading.audioParseState == AudioParseState.PARSED &&
                        secondReading.audioLanguages.isNotEmpty())
                ) {
                    return@withContext secondReading
                }
            }
            audioFallback ?: Reading(fps = null, height = null, isDolbyVision = false)
        } finally {
            runCatching { temp.delete() }
        }
    }

    /** Whether a fetched slice was the requested range or the whole entity. */
    private enum class HeadSlice { PARTIAL, FULL_BODY }

    /**
     * Fetches bytes [from]..[to] of [url] into [into], appending when asked.
     *
     * Null when the bytes did not arrive (HTTP error, timeout, connection) -
     * the same answer the old single-request head gave, so the caller still
     * records a NETWORK failure and the retry path is unchanged. A successful
     * response is [HeadSlice.PARTIAL] for a 206 and [HeadSlice.FULL_BODY] for a
     * 200, which is an origin that ignored the range: those bytes are the whole
     * entity and asking for more would duplicate them.
     */
    private suspend fun fetchHead(
        url: String,
        headers: Map<String, String>,
        into: File,
        from: Long,
        to: Long,
        budgetMs: Long,
        append: Boolean
    ): HeadSlice? =
        if (budgetMs <= 0L) {
            null
        } else {
            executeWithTimeout(request(url, headers, from = from, to = to), budgetMs)
                .use { response ->
                    if (response.code != 206 && !response.isSuccessful) {
                        Log.w(TAG, "probe head request: HTTP ${response.code}")
                        null
                    } else {
                        // FileOutputStream, not File.outputStream(): only the
                        // constructor takes the append flag the second-stage
                        // range needs.
                        response.body.byteStream().use { input ->
                            FileOutputStream(into, append).use { output ->
                                input.copyTo(output)
                            }
                        }
                        if (response.code == 206) HeadSlice.PARTIAL else HeadSlice.FULL_BODY
                    }
                }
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
     * The video track's reading on the downloaded head, or null when the head
     * has no parsable video track. The extractor is released on every path, and
     * the whole read is wrapped so a malformed head is a "cannot say", not a
     * crash.
     *
     * The height and the Dolby Vision flag are taken from the same [MediaFormat]
     * the rate is read from, so a launch that needs all three pays for one pass.
     */
    private fun extractTrack(file: File): Reading? = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTracks = 0
            val audioLanguages = ArrayList<String>()
            var videoIndex = -1
            var videoMime = ""
            var videoHeight: Int? = null
            var videoDv = false
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTracks++
                    runCatching { format.getString(MediaFormat.KEY_LANGUAGE) }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { audioLanguages += it }
                    continue
                }
                if (mime.startsWith("video/")) {
                    // Batch D1: DV can be declared by any video track, by mime
                    // or by a DV codec string on a video/hevc track.
                    if (isDolbyVisionTrack(mime, readCodecs(format))) videoDv = true
                    if (videoIndex < 0) {
                        videoIndex = i
                        videoMime = mime
                        videoHeight = readHeight(format)
                    }
                }
            }
            val parseState = when {
                audioTracks == 0 -> AudioParseState.NO_AUDIO
                audioLanguages.size == audioTracks -> AudioParseState.PARSED
                else -> AudioParseState.CANNOT_SAY
            }
            if (videoIndex < 0) {
                Log.i(TAG, "probe: head has no video track")
                if (audioTracks > 0) {
                    return@runCatching Reading(null, null, false, audioLanguages, parseState)
                }
                return@runCatching null
            }
            val format = extractor.getTrackFormat(videoIndex)
            val i = videoIndex
            val mime = videoMime
            val fps = readFrameRate(format)?.let { it } ?: run {
                Log.i(
                    TAG,
                    "probe: video track has no frame-rate key (mime=$mime); estimating from timestamps"
                )
                estimateFps(extractor, i, mime)
            }
            Reading(fps, videoHeight, videoDv, audioLanguages, parseState)
        } finally {
            runCatching { extractor.release() }
        }
    }.getOrNull()

    /**
     * The video track's declared height, or null when it declares none (or
     * declares something that is not a picture size).
     *
     * Deliberately not defaulted to 0 or "unknown": the 24 fps rule compares it
     * against 1080, and an absent height must fail the rule rather than read as
     * a tiny one.
     */
    private fun readHeight(format: MediaFormat): Int? {
        if (!format.containsKey(MediaFormat.KEY_HEIGHT)) return null
        return runCatching { format.getInteger(MediaFormat.KEY_HEIGHT) }
            .getOrNull()
            ?.takeIf { it > 0 }
    }

    private fun readCodecs(format: MediaFormat): String? =
        runCatching { format.getString(MediaFormat.KEY_CODECS_STRING) }.getOrNull()

    /**
     * Batch D1: true when a video track declares Dolby Vision by mime or by
     * codec string (dvhe/dvh1/dvav/dva1), so a DV-as-video/hevc track is read
     * too. Detection only; the 24 fps no-DV rule stays unchanged.
     */
    internal fun isDolbyVisionTrack(mime: String?, codecs: String?): Boolean {
        if (mime != null && mime.equals(DOLBY_VISION_MIME, ignoreCase = true)) return true
        val c = codecs?.trim().orEmpty()
        if (c.isEmpty()) return false
        return DV_CODEC_PREFIX.containsMatchIn(c) ||
            c.contains("dolby-vision", ignoreCase = true) ||
            c.contains("dolby vision", ignoreCase = true)
    }

    /**
     * The cadence of a track whose header declares no rate, from the timestamps
     * of the head's own samples.
     *
     * Null when the count, the deltas, or their consistency say nothing usable -
     * which is exactly what a build without this fallback returns for every such
     * stream, so a stream it cannot read stays on the existing behavior rather
     * than guessing.
     */
    private fun estimateFps(extractor: MediaExtractor, trackIndex: Int, mime: String): Double? {
        val stamps = sampleVideoTimestamps(extractor, trackIndex)
        val fps = estimateFpsFromTimestamps(stamps)
        if (fps != null) {
            Log.i(TAG, "probe: estimated $fps fps from ${stamps.size} sample timestamps (mime=$mime)")
        } else {
            Log.i(TAG, "probe: timestamp cadence unusable (${stamps.size} samples, mime=$mime)")
        }
        return fps
    }

    /**
     * The first [MAX_TIMESTAMP_SAMPLES] presentation timestamps of [trackIndex],
     * in decode order.
     *
     * Bounded on purpose: this walks the head the probe already downloaded, so
     * the sample budget is what keeps a truncated or mis-timed file from turning
     * a cheap read into an open-ended one. It stops at the first absent sample
     * and at end-of-stream; a throw is caught by the [extractTrack] wrapper, which
     * is why nothing here needs its own guard.
     */
    private fun sampleVideoTimestamps(extractor: MediaExtractor, trackIndex: Int): List<Long> {
        extractor.selectTrack(trackIndex)
        val stamps = ArrayList<Long>(MAX_TIMESTAMP_SAMPLES)
        repeat(MAX_TIMESTAMP_SAMPLES) {
            val t = extractor.sampleTime
            if (t < 0) return stamps
            stamps.add(t)
            if (!extractor.advance()) return stamps
        }
        return stamps
    }

    /**
     * The mime a Dolby Vision layer declares. mpv has no DV path and the app's
     * DV passthrough lives in ExoPlayer's extractors, which is why a DV title is
     * never routed anywhere by picture size alone.
     */
    private const val DOLBY_VISION_MIME = "video/dolby-vision"
    private val DV_CODEC_PREFIX = Regex("(?i)(^|[,\\s])(dvhe|dvh1|dvav|dva1)(\\.|$)")

    /**
     * `KEY_FRAME_RATE` is documented as an integer, but some extractors hand it
     * back as a float, so both are tried before giving up.
     */
    private fun readFrameRate(format: MediaFormat): Double? {
        if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) return null
        runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }
            .getOrNull()
            ?.let { return it.toDouble() }
        return runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }
            .getOrNull()
    }
}

/**
 * Why one probe of a URL came back null, recorded so a call site can tell the
 * one failure a retry can fix from the one it cannot.
 *
 * [NETWORK]: the download itself failed — a timeout, a refused request, a
 * connection that died mid-copy. The host was slow or unreachable, and a host
 * that was merely slow at a cold start is exactly what a single retry a few
 * seconds later, with more time, can still answer (field, 2026-10-16: the 6 s
 * budget lost to a host serving its first bytes ~3 s after the probe gave up).
 *
 * [UNUSABLE]: the head arrived and carried no rate this probe could read. A
 * second download of the same head returns the same nothing, so this kind must
 * never arm the retry.
 */
internal enum class AudioParseState { PARSED, NO_AUDIO, CANNOT_SAY }

internal enum class ProbeFailure { NETWORK, UNUSABLE }

/**
 * The frame rate implied by a run of sample presentation timestamps, or null
 * when that run cannot say.
 *
 * Why the timestamps: a Matroska WEB-DL typically declares no rate in its track
 * headers at all, so `KEY_FRAME_RATE` is absent and the probe used to give up —
 * while the container's own cadence sat in the sample times of the head it had
 * already downloaded (field, 2026-10-11: the probe returned null on a stream
 * the decoder later measured at 23.976).
 *
 * Why SORTED: [MediaExtractor] walks samples in decode order, so a B-frame file
 * hands back timestamps far out of presentation order and consecutive deltas
 * are jitter. Sorting recovers presentation order, and because only deltas are
 * used, an edit list's offset (a first sample at a non-zero time) drops out.
 *
 * The two-thirds agreement gate is what keeps this from inventing a rate:
 * variable-frame-rate content and corrupt timestamp runs disagree with their
 * own median, and return null — the same answer every such stream gets today.
 * Range and standard-rate snapping are not repeated here: the caller puts this
 * through [FrameRateMatch.normalise] like any player-reported rate.
 *
 * Pure and internal so the rule is unit-tested (the extractor that feeds it is
 * an Android native API a JVM test cannot drive).
 */
internal fun estimateFpsFromTimestamps(timestamps: List<Long>): Double? {
    // A cadence needs a dozen samples to be worth a claim.
    if (timestamps.size < 12) return null
    val sorted = timestamps.sorted()
    val deltas = sorted.zipWithNext { a, b -> b - a }.filter { it > 0 }
    if (deltas.size < 11) return null
    val median = deltas.sorted()[deltas.size / 2].toDouble()
    // Variable-frame-rate or garbage: most deltas must agree with the median.
    val consistent = deltas.count { abs(it - median) / median <= 0.05 }
    if (consistent * 3 < deltas.size * 2) return null
    return 1_000_000.0 / median
}
