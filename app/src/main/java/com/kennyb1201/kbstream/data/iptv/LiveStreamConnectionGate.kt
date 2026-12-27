package com.kennyb1201.kbstream.data.iptv

import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Batch H4: one in-flight connection per provider host.
 *
 * A provider with `max_connections=1` sees three requests for the same channel
 * when the guide preview, the focus prefetcher and the tune all open their own
 * socket at once. The preview and tune take an exclusive lease on the stream's
 * host; the prefetcher refuses to start while any lease is live, and preview /
 * tune replace a prefetch lease without the latter's completion being able to
 * clear the newer one. Best-effort coalescing, never a correctness gate: an
 * explicit tune always proceeds.
 */
internal class LiveStreamConnectionGate {

    enum class Role { PREFETCH, PREVIEW, TUNE }

    data class Lease internal constructor(
        val gate: LiveStreamConnectionGate,
        val host: String,
        val role: Role,
        val token: Long
    ) {
        fun release() = gate.release(this)
    }

    private data class Active(val role: Role, val token: Long)

    private val lock = Any()
    private val active = HashMap<String, Active>()
    private val tokens = AtomicLong(0L)

    fun tryClaimPrefetch(url: String): Lease? {
        val host = hostKey(url) ?: return null
        synchronized(lock) {
            if (active.containsKey(host)) return null
            return newLeaseLocked(host, Role.PREFETCH)
        }
    }

    /** Preview/tune always win: they supersede a live prefetch on the same host. */
    fun claimExclusive(url: String, role: Role): Lease? {
        if (role == Role.PREFETCH) return tryClaimPrefetch(url)
        val host = hostKey(url) ?: return null
        synchronized(lock) {
            return newLeaseLocked(host, role)
        }
    }

    private fun newLeaseLocked(host: String, role: Role): Lease {
        val token = tokens.incrementAndGet()
        active[host] = Active(role, token)
        return Lease(this, host, role, token)
    }

    internal fun release(lease: Lease) {
        synchronized(lock) {
            val current = active[lease.host]
            if (current != null && current.token == lease.token) {
                active.remove(lease.host)
            }
        }
    }

    fun activeRole(url: String): Role? = hostKey(url)?.let { host ->
        synchronized(lock) { active[host]?.role }
    }

    fun shouldSkipPrefetch(url: String): Boolean {
        val role = activeRole(url) ?: return false
        return role == Role.PREVIEW || role == Role.TUNE
    }

    /** Host key for a stream URL; null for a URL with no parseable host. */
    fun hostKey(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
        val port = if (uri.port > 0) uri.port else -1
        return if (port > 0) "$host:$port" else host
    }

    companion object {
        val shared = LiveStreamConnectionGate()
    }
}

internal fun LiveStreamConnectionGate.claimPreview(url: String) =
    claimExclusive(url, LiveStreamConnectionGate.Role.PREVIEW)

internal fun LiveStreamConnectionGate.claimTune(url: String) =
    claimExclusive(url, LiveStreamConnectionGate.Role.TUNE)
