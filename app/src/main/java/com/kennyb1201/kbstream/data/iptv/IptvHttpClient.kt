package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.network.BaseHttpClient
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParserException

object IptvHttpClient {

    /** The status a guide server answers when the stored validators still hold. */
    private const val HTTP_NOT_MODIFIED = 304

    /** Manual redirect cap, matching the add-on manifest fetcher's bound. */
    private const val MAX_REDIRECT_HOPS = 10

    /**
     * Xumo JSON pages are materialized whole, so this is their actual memory
     * denominator: a single page cap, not a guide/playlist total-byte ceiling.
     */
    private const val MAX_XUMO_PAGE_BYTES = 32 * 1024 * 1024

    /**
     * The longest a single call may take — connect, download, and the parse
     * that consumes the body.
     *
     * The parse is why this is minutes and not seconds: an XMLTV body is read
     * by the importer AS IT STREAMS, so the call stays open through the
     * download and every batch insert that follows it. The field device's
     * "multi-minute download plus a few hundred thousand inserts" is a healthy
     * import, and a cap sized for a download alone would cut it off mid-import.
     *
     * It is not zero, which is what it used to be. `callTimeout(0)` means no
     * bound at all, and the read window below does not supply one: that fails a
     * read that STALLS, so a server trickling a byte every couple of minutes
     * resets it forever while the import never finishes and the socket is never
     * given up. Twenty minutes is twice the window the background refresh works
     * inside ([com.kennyb1201.kbstream.work.WorkPolicies.GUIDE_SOURCE_BUDGET_MS],
     * which is what actually bounds a source within a refresh pass), so no
     * healthy import is ever cut, while a source that will never finish lets go
     * of its connection within the same session.
     */
    const val CALL_TIMEOUT_MS = 20L * 60L * 1000L

    /**
     * What one guide fetch did.
     *
     * [NotModified] is a first-class outcome rather than an error: the server
     * is saying the file it holds is the one the caller already imported, which
     * is the whole point of sending validators. Guides routinely run to a few
     * hundred megabytes decompressed; they are streamed and staged rather than
     * materialized, and validators avoid re-downloading/re-parsing them
     * unchanged.
     */
    sealed interface PlaylistFetch<out T> {
        /** The body was streamed through the caller's block. */
        data class Streamed<T>(
            val value: T,
            val etag: String?,
            val lastModified: String?,
            val finalUrl: String
        ) : PlaylistFetch<T>

        /** The server answered 304: the cached lineup is still current. */
        data object NotModified : PlaylistFetch<Nothing>
    }

    sealed interface XmltvFetch<out T> {
        /** The body was streamed through the caller's block. [etag] and
         *  [lastModified] are the validators to store for next time. */
        data class Streamed<T>(
            val value: T,
            val etag: String?,
            val lastModified: String?
        ) : XmltvFetch<T>

        /** The server answered 304: nothing to download. */
        data object NotModified : XmltvFetch<Nothing>
    }

    /**
     * The request headers that make a fetch conditional.
     *
     * Pure and separate so the mapping is pinned by a test: a stored validator
     * that never reaches the request is a silent return to full downloads, and
     * that is invisible without one.
     */
    internal fun cacheRequestHeaders(
        validators: GuideCacheValidators?
    ): List<Pair<String, String>> {
        if (validators == null) return emptyList()
        val headers = ArrayList<Pair<String, String>>(2)
        validators.etag?.takeIf(String::isNotBlank)?.let {
            headers += "If-None-Match" to it
        }
        validators.lastModified?.takeIf(String::isNotBlank)?.let {
            headers += "If-Modified-Since" to it
        }
        return headers
    }

    /**
     * Derived from the process-wide base client. The HTTP/1.1-only probe, the
     * long read window and the VLC user agent are all still this client's own
     * - only the connection pool and dispatcher are shared, and the pool is
     * keyed by host, so an HTTP/2 connection another feature opened is never
     * handed to this HTTP/1.1-only client.
     */
    @Volatile
    private var sharedStreamClient: OkHttpClient? = null

    /**
     * Batch H4: the client shared by guide previews so their connection pool
     * (and manual redirect guard) survives a channel switch instead of
     * building a fresh socket for every preview.
     */
    fun streamClient(): OkHttpClient =
        sharedStreamClient ?: synchronized(this) {
            sharedStreamClient ?: create().also { sharedStreamClient = it }
        }

    fun create(): OkHttpClient {
        return BaseHttpClient.derived {
            protocols(listOf(Protocol.HTTP_1_1))
            connectTimeout(20, TimeUnit.SECONDS)
            readTimeout(180, TimeUnit.SECONDS)
            writeTimeout(180, TimeUnit.SECONDS)
            callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            retryOnConnectionFailure(true)
            // Batch D1: redirects are followed here so https->http can be
            // refused before a single request goes over cleartext.
            followRedirects(false)
            followSslRedirects(false)
            addInterceptor { chain ->
                val incoming = chain.request()
                val builder = incoming.newBuilder()
                // H4: channel/playlist headers win; only fill the VLC
                // baseline when the request did not name that header.
                if (incoming.header("User-Agent").isNullOrBlank()) {
                    builder.header("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
                }
                if (incoming.header("Accept").isNullOrBlank()) {
                    builder.header("Accept", "*/*")
                }
                if (incoming.header("Accept-Language").isNullOrBlank()) {
                    builder.header("Accept-Language", "en-US,en;q=0.9")
                }
                var request = builder.build()
                var hops = 0
                var response = chain.proceed(request)
                while (response.code in 300..399) {
                    val location = response.header("Location")
                    if (location.isNullOrBlank()) break
                    val target = request.url.resolve(location)
                        ?: run {
                            response.close()
                            throw java.io.IOException("IPTV redirect without a valid target")
                        }
                    if (IptvUrlPolicy.isDowngrade(request.url.toString(), target.toString())) {
                        response.close()
                        throw IptvDowngradeRedirectException(target.toString())
                    }
                    response.close()
                    hops++
                    if (hops > MAX_REDIRECT_HOPS) {
                        throw java.io.IOException("too many IPTV redirects")
                    }
                    request = redirectRequest(request, target)
                    response = chain.proceed(request)
                }
                response
            }
        }
    }

    /**
     * Batch H4: the next hop of a manual redirect.
     *
     * Same-origin hops keep every header (including validators). A cross-origin
     * hop keeps only the transport baseline, so a playlist's Cookie, token or
     * Referer can never ride a redirect to a different host.
     */
    internal fun redirectRequest(request: Request, target: okhttp3.HttpUrl): Request {
        val fromUrl = request.url.toString()
        val toUrl = target.toString()
        if (IptvHeaderRules.sameOrigin(fromUrl, toUrl)) {
            return request.newBuilder().url(target).build()
        }
        val kept = IptvHeaderRules.headersAfterRedirect(
            fromUrl,
            toUrl,
            request.headers.map { header -> header.first to header.second }
        )
        val builder = request.newBuilder().url(target)
        request.headers.names().forEach { name -> builder.removeHeader(name) }
        kept.forEach { (name, value) -> builder.header(name, value) }
        return builder.build()
    }

    /**
     * Bounded in-memory text fetch for Xumo JSON pages. Only pages that are
     * materialized whole use this path; playlists stream line by line through
     * [streamPlaylistWithRetry].
     */
    suspend fun fetchTextWithRetry(
    client: OkHttpClient,
    url: String,
    maxAttempts: Int = 4,
    initialDelayMs: Long = 1_000,
    maxDelayMs: Long = 8_000
): String = withContext(Dispatchers.IO) {
    retryWithBackoff(maxAttempts, initialDelayMs, maxDelayMs) {
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            // A Xumo page served as raw gzip still needs magic-byte sniffing.
            val raw = response.body?.let { body ->
                body.byteStream().use { readCapped(it, MAX_XUMO_PAGE_BYTES) }
            } ?: ByteArray(0)
            val decoded = if (raw.size >= 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()) {
                runCatching {
                    GZIPInputStream(ByteArrayInputStream(raw), 64 * 1024).use {
                        readCapped(it, MAX_XUMO_PAGE_BYTES)
                    }
                }.getOrElse { t ->
                    if (t is PermanentHttpException) throw t
                    raw
                }
            } else {
                raw
            }
            val bodyText = decoded.toString(Charsets.UTF_8)
            if (!response.isSuccessful) {
                throw httpStatusError(response.code, response.message)
            }
            if (bodyText.isBlank()) {
                error("Empty response body")
            }
            bodyText
        }
    }
}

/**
 * Streams a playlist body (plain or raw gzip) line by line. There is no total
 * decompressed-byte ceiling: the parser bounds each line/field, and stored
 * channels/storage/time bound the playlist. [onBytesRead] reports raw/decompressed
 * bytes consumed for diagnostics without URLs or body text.
 */
internal suspend fun <T> streamPlaylistWithRetry(
    client: OkHttpClient,
    url: String,
    maxAttempts: Int = 4,
    initialDelayMs: Long = 1_000,
    maxDelayMs: Long = 8_000,
    onBytesRead: (Long) -> Unit = {},
    block: suspend (InputStream) -> T
): T = withContext(Dispatchers.IO) {
    retryWithBackoff(maxAttempts, initialDelayMs, maxDelayMs) {
        val request = Request.Builder().url(url).get().build()
        val call = client.newCall(request)
        withCancellableCall(call) {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw httpStatusError(response.code, response.message)
                }
                val body = response.body ?: error("Empty response body")
                val buffered = BufferedInputStream(body.byteStream(), 64 * 1024)
                buffered.mark(2)
                val first = buffered.read()
                val second = buffered.read()
                buffered.reset()
                val isGzip = first == 0x1f && second == 0x8b
                val decoded: InputStream = if (isGzip) {
                    GZIPInputStream(buffered, 64 * 1024)
                } else {
                    buffered
                }
                val counted = ByteCountingInputStream(decoded)
                try {
                    counted.use { input -> block(input) }
                } finally {
                    onBytesRead(counted.totalBytes)
                }
            }
        }
    }
}

/**
 * Batch H1: a conditional playlist fetch.
 *
 * Sends the stored ETag / Last-Modified (If-None-Match / If-Modified-Since) so
 * an unchanged playlist costs a 304 with no body. A 200 streams through the
 * same line-by-line parser as [streamPlaylistWithRetry] and returns the
 * response validators plus the final URL after redirects; the repository
 * stores them so signed stream URLs can be healed by the next background
 * refresh without the viewer opening the Guide.
 */
internal suspend fun <T> streamPlaylistConditionalWithRetry(
    client: OkHttpClient,
    url: String,
    validators: GuideCacheValidators? = null,
    maxAttempts: Int = 4,
    initialDelayMs: Long = 1_000,
    maxDelayMs: Long = 8_000,
    onBytesRead: (Long) -> Unit = {},
    block: suspend (InputStream) -> T
): IptvHttpClient.PlaylistFetch<T> = withContext(Dispatchers.IO) {
    retryWithBackoff(maxAttempts, initialDelayMs, maxDelayMs) {
        val request = Request.Builder().url(url).get().apply {
            IptvHttpClient.cacheRequestHeaders(validators).forEach { (name, value) ->
                header(name, value)
            }
        }.build()
        val call = client.newCall(request)
        withCancellableCall(call) {
            call.execute().use { response ->
                if (response.code == 304) {
                    return@use IptvHttpClient.PlaylistFetch.NotModified
                }
                if (!response.isSuccessful) {
                    throw httpStatusError(response.code, response.message)
                }
                val body = response.body ?: error("Empty response body")
                val buffered = BufferedInputStream(body.byteStream(), 64 * 1024)
                buffered.mark(2)
                val first = buffered.read()
                val second = buffered.read()
                buffered.reset()
                val isGzip = first == 0x1f && second == 0x8b
                val decoded: InputStream = if (isGzip) {
                    GZIPInputStream(buffered, 64 * 1024)
                } else {
                    buffered
                }
                val counted = ByteCountingInputStream(decoded)
                val value = try {
                    counted.use { input -> block(input) }
                } finally {
                    onBytesRead(counted.totalBytes)
                }
                IptvHttpClient.PlaylistFetch.Streamed(
                    value = value,
                    etag = response.header("ETag"),
                    lastModified = response.header("Last-Modified"),
                    finalUrl = response.request.url.toString()
                )
            }
        }
    }
}

internal class ByteCountingInputStream(
    private val delegate: InputStream
) : InputStream() {
    private var total = 0L
    val totalBytes: Long get() = total

    override fun read(): Int =
        delegate.read().also { value -> if (value >= 0) total++ }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate.read(buffer, offset, length).also { read -> if (read > 0) total += read }

    override fun available(): Int = delegate.available()

    override fun close() = delegate.close()
}

/**
     * Streams [url]'s body through [block], which also receives the RESPONSE's
     * validators.
     *
     * The validators are handed to the block rather than only returned beside
     * it because a resumed guide import has to decide BEFORE it parses whether
     * the staged rows came from the file this response carries: a provider that
     * regenerated its guide keeps the URL and changes its `ETag`, and skipping
     * into a document that no longer lines up would stage the wrong rows.
     */
    internal suspend fun <T> streamXmltvWithRetry(
    client: OkHttpClient,
    url: String,
    validators: GuideCacheValidators? = null,
    maxAttempts: Int = 4,
    initialDelayMs: Long = 1_000,
    maxDelayMs: Long = 8_000,
    block: suspend (InputStream, GuideCacheValidators) -> T
): XmltvFetch<T> = withContext(Dispatchers.IO) {
    retryWithBackoff(maxAttempts, initialDelayMs, maxDelayMs) {
        val request = Request.Builder().url(url).get().apply {
            cacheRequestHeaders(validators).forEach { (name, value) -> header(name, value) }
        }.build()
        val call = client.newCall(request)
        withCancellableCall(call) {
            call.execute().use { response ->
                // Before anything reads a body: a 304 has none, and treating it
                // as one would fail on the empty stream rather than skipping
                // the import.
                if (response.code == HTTP_NOT_MODIFIED) {
                    return@use XmltvFetch.NotModified
                }
                val body = response.body ?: error("Empty response body")
                if (!response.isSuccessful) {
                    throw httpStatusError(response.code, response.message)
                }

                val buffered = BufferedInputStream(body.byteStream(), 64 * 1024)
                buffered.mark(2)
                val magic1 = buffered.read()
                val magic2 = buffered.read()
                buffered.reset()
                val isGzipByMagic = magic1 == 0x1f && magic2 == 0x8b
                // MAGIC BYTES DECIDE, not the URL or the headers. ORing the
                // three together let a plain-XML body at a "*.gz" URL (or one
                // whose Content-Type merely says gzip) be wrapped in
                // GZIPInputStream, throw, be retried four times and fail an
                // import the importer's own magic-only sniff would have parsed
                // happily. OkHttp has already decoded anything it negotiated
                // (that is why a decompressed body has no magic), so a magic
                // hit here is the remaining case: a raw gzip file.
                val isGzip = isGzipByMagic

                val stream: InputStream =
                    if (isGzip) {
                        GZIPInputStream(buffered, 64 * 1024)
                    } else {
                        buffered
                    }

                val responseValidators = GuideCacheValidators(
                    etag = response.header("ETag"),
                    lastModified = response.header("Last-Modified")
                )
                // No total decompressed-byte ceiling here: guides are streamed
                // and staged; the importer bounds fields/rows/storage/time.
                val value = stream.use { input -> block(input, responseValidators) }
                XmltvFetch.Streamed(
                    value = value,
                    etag = responseValidators.etag,
                    lastModified = responseValidators.lastModified
                )
            }
        }
    }
}

    /**
     * Runs [block] with [call] open, and closes the connection the moment this
     * coroutine is cancelled.
     *
     * A blocking socket read is not interrupted by coroutine cancellation. A
     * cancelled guide fetch therefore kept its connection - and
     * [XmltvImporter]'s import mutex, which it holds for the whole parse -
     * until the read window gave up, so the retry that follows a stall would
     * have queued behind the attempt it was meant to replace. `Call.cancel()`
     * closes the socket under the blocked read, which is what makes the abort
     * real rather than nominal.
     *
     * The guard is a child coroutine parked on [awaitCancellation], so its
     * `finally` runs when the parent is cancelled, not when the work finishes.
     */
    private suspend fun <T> withCancellableCall(
        call: Call,
        block: suspend () -> T
    ): T = coroutineScope {
        val guard = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            block()
        } finally {
            guard.cancel()
        }
    }

    private fun httpStatusError(code: Int, message: String): Throwable {
        val safe = "HTTP $code ${message.orEmpty()}".trim()
        return if (code in 400..499 && code != 408 && code != 429) {
            PermanentHttpException(safe)
        } else {
            IllegalStateException(safe)
        }
    }

    internal class PermanentHttpException(message: String) : Exception(message)

    /**
     * Whether [error] is a deterministic guide failure that the same bytes will
     * reproduce: storage below reserve / disk full, a malformed XML body, a
     * corrupt gzip document, or a permanent HTTP status. Re-downloading the
     * whole guide for any of these only repeats the same failure.
     */
    internal fun isPermanentGuideFailure(error: Throwable): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
                        if (current is PermanentHttpException ||
                current is IptvDowngradeRedirectException ||
                current is GuideStorageException ||
                current is GuideImportLimitException ||
                current is XumoPartialWalkException ||
                current is XmlPullParserException ||
                current is java.util.zip.ZipException
            ) {
                return true
            }
            // Batch B2: database errors (SQLITE_FULL / constraint / closed
            // handle) are deterministic for the same attempt; retrying only
            // repeats the failure. Match by class/message so the pure-JVM
            // classification needs no Android type in this function.
            val name = current::class.java.simpleName
            val message = current.message.orEmpty()
            if (
                name.contains("SQLite") ||
                message.contains("SQLITE_", ignoreCase = true) ||
                message.contains("database is locked", ignoreCase = true) ||
                message.contains("database or disk is full", ignoreCase = true)
            ) {
                return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    private fun readCapped(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw PermanentHttpException("Xumo page too large")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private suspend fun <T> retryWithBackoff(
        maxAttempts: Int,
        initialDelayMs: Long,
        maxDelayMs: Long,
        block: suspend () -> T
    ): T {
        var currentDelay = initialDelayMs
        var lastError: Throwable? = null

        repeat(maxAttempts) { attempt ->
            try {
                return block()
            } catch (t: Throwable) {
                // Cancellation is not a failure to retry: the caller (or the
                // worker's own timeout) has already given up on this import,
                // and retrying would both swallow the cancellation and hold
                // the coroutine for another backoff window. Rethrow it so the
                // cancel propagates like any other suspend call.
                if (t is CancellationException) throw t
                // I4/C1: permanent HTTP errors and deterministic guide
                // failures must not burn whole-download retries.
                if (isPermanentGuideFailure(t)) throw t
                lastError = t
                val isLastAttempt = attempt == maxAttempts - 1
                if (isLastAttempt) throw t
                delay(currentDelay)
                currentDelay = (currentDelay * 2).coerceAtMost(maxDelayMs)
            }
        }

        throw lastError ?: IllegalStateException("Retry failed without exception")
    }
}
