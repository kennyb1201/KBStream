package com.kennyb1201.kbstream.data.network

import com.kennyb1201.kbstream.data.reporting.PlaybackSessionTrace
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Copies one thing from the streams list to the socket playback will need: the
 * DNS answer, the TCP path and the TLS handshake (spec 2026-12-08, F2).
 *
 * The rule this exists under is non-negotiable and is what the implementation
 * below is shaped around: **DNS + TCP + TLS, then stop.** No HTTP request, no
 * API call, no debrid resolve, nothing that spends quota or counts against a
 * rate limit. A warmer that announced itself with a request would be a warmer
 * that costs the viewer something, and the whole point is that it costs
 * nothing: [handshake] writes no application bytes, and the local test in
 * `ConnectionWarmerTest` proves it against a server that counts what it reads.
 *
 * What that buys, precisely - worth being honest about, because it is less than
 * "a pooled connection handed to the player":
 *
 *  - the DNS answer is in the platform cache, so OkHttp's own connect starts
 *    with a resolver hit instead of a lookup;
 *  - the TCP round trips and the TLS handshake with that host have already
 *    happened once, so the path is warm and any TLS session the platform
 *    caches for this app's default SSL context can be resumed;
 *  - it is NOT a socket donated to OkHttp's connection pool. OkHttp pools a
 *    connection only after a completed exchange returns it, and there is no
 *    public way to hand it a socket that never sent a request - and sending one
 *    is exactly what this must not do. So the player still opens its own socket;
 *    it just stops paying for the cold first contact.
 *
 * Bounded by construction: at most [MAX_HOSTS] hosts, one socket each, three at
 * a time, every step under [TIMEOUT_MS]. Failure is silent and free - a warm
 * that cannot connect returns and playback proceeds exactly as it would have.
 *
 * Callers are the streams list itself (via `StreamsScreen`), from a
 * `LaunchedEffect` keyed on the list: leaving the screen cancels the effect, and
 * [warm] is interruptible, so no warm outlives the screen it belongs to.
 */
internal object ConnectionWarmer {

    /** How many hosts one pass may warm. A handful: the section is a list. */
    internal const val MAX_HOSTS = 6

    /** Per-connection ceiling, connect and handshake each. */
    internal const val TIMEOUT_MS = 4_000

    /** Concurrent socks, so six hosts do not open six handshakes at once. */
    private const val PARALLELISM = 3

    /** A host to warm: what to connect to and whether it speaks TLS. */
    internal data class WarmTarget(val host: String, val port: Int, val tls: Boolean)

    /**
     * One SSL context for every warm, so a TLS session the platform caches is
     * cached for the same context the next warm (and any later derived client)
     * uses rather than for a throwaway.
     */
    private val sslContext: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply { init(null, null, null) }
    }

    /**
     * The hosts to warm for a title, addon hosts first and then the CDN/debrid
     * hosts of the stream URLs already known for it.
     *
     * Pure on purpose (the tests drive it directly): scheme decides the port and
     * TLS, a host collapses to one connection, and anything that is not an
     * http(s) URL with a host - a magnet, a `local:` path, a file - is not a
     * warm candidate. Loopback and `.local` names are skipped: there is no
     * first-contact cost to pay on the box's own network, and the app should not
     * open sockets to it for no reason.
     */
    internal fun targets(
        addonUrls: List<String>,
        streamUrls: List<String>,
        max: Int = MAX_HOSTS
    ): List<WarmTarget> {
        if (max <= 0) return emptyList()
        val out = LinkedHashMap<String, WarmTarget>()
        for (raw in addonUrls + streamUrls) {
            if (out.size >= max) break
            val target = targetOf(raw) ?: continue
            // One connection per HOST, not per host:port: a host that appears
            // over https and http is one warm, and the first appearance (the
            // scheme the streams list would really open) decides which.
            if (target.host !in out) out[target.host] = target
        }
        return out.values.toList()
    }

    private fun targetOf(raw: String): WarmTarget? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase() ?: return null
        if (host.isBlank()) return null
        if (host == "localhost" || host == "::1" || host == "[::1]" ||
            host.startsWith("127.") || host.endsWith(".local")
        ) {
            return null
        }
        val port = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
        return WarmTarget(host, port, scheme == "https")
    }

    /** [targets] and [warm] in one call, for a screen that has stream URLs. */
    internal suspend fun warmFor(
        addonUrls: List<String>,
        streamUrls: List<String>,
        note: (String) -> Unit = PlaybackSessionTrace::note
    ): Int = warm(targets(addonUrls, streamUrls), note = note)

    /**
     * Warms [targets], one socket each, three at a time. Returns how many
     * handshakes completed; a failed host is noted and otherwise ignored.
     *
     * Interruptible: cancelling the caller (leaving the screen) stops the
     * remaining socks, so nothing here outlives the screen that asked for it.
     */
    internal suspend fun warm(
        targets: List<WarmTarget>,
        timeoutMs: Int = TIMEOUT_MS,
        note: (String) -> Unit = PlaybackSessionTrace::note
    ): Int = coroutineScope {
        val permits = Semaphore(PARALLELISM)
        // Counted atomically: the warms run on the IO pool.
        val warmed = java.util.concurrent.atomic.AtomicInteger(0)
        targets.map { target ->
            launch(Dispatchers.IO) {
                permits.withPermit {
                    val startedAt = System.nanoTime()
                    val ok = runCatching {
                        runInterruptible { handshake(target, timeoutMs) }
                    }.isSuccess
                    val ms = (System.nanoTime() - startedAt) / 1_000_000
                    // One line per warm, host and outcome only: no path, no
                    // query, no token - the paste has to stay safe to share.
                    note("WARM ${target.host} ${if (ok) "ok" else "failed"} ${ms}ms")
                    if (ok) warmed.incrementAndGet()
                }
            }
        }.forEach { it.join() }
        warmed.get()
    }

    /**
     * Connect and finish the TLS handshake, then close. Writes no application
     * bytes: the TLS handshake is the protocol's own, and for plain http this is
     * a connect and a close.
     */
    private fun handshake(target: WarmTarget, timeoutMs: Int) {
        if (!target.tls) {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(target.host, target.port), timeoutMs)
            }
            return
        }
        val socket = sslContext.socketFactory.createSocket() as SSLSocket
        try {
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(target.host, target.port), timeoutMs)
            if (!isIpLiteral(target.host)) {
                // SNI is the name the real connection would send anyway; without
                // it a shared CDN edge cannot pick the certificate and the warm
                // would not be the same handshake playback pays for.
                socket.sslParameters = socket.sslParameters.apply {
                    serverNames = listOf(SNIHostName(target.host))
                }
            }
            socket.startHandshake()
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun isIpLiteral(host: String): Boolean =
        host.contains(':') || host.all { it.isDigit() || it == '.' }
}
