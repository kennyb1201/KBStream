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
internal class LiveStreamConnectionGate(
    /**
     * Provider `max_connections` for one stream host. Default is one: the
     * same account/provider may not be opened twice by prefetch + tune. The
     * gate enforces this budget for PREFETCH leases and always reserves an
     * exclusive slot for PREVIEW/TUNE.
     */
    private val maxConnectionsPerHost: Int = 1,
    /** Optional provider-declared cap per stream host; null falls back to default. */
    private val providerMaxConnections: (String) -> Int? = { null },
) {

    private val declaredProviderLimits = java.util.concurrent.ConcurrentHashMap<String, Int>()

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
    private val active = HashMap<String, MutableList<Active>>()
    private val tokens = AtomicLong(0L)

    /** Provider connection cap for [url]'s host, clamped to at least one. */
    fun maxConnectionsFor(url: String): Int {
        val host = hostKey(url)
        val declared = host?.let { declaredProviderLimits[it] }
            ?: runCatching { providerMaxConnections(url) }.getOrNull()
        return (declared ?: maxConnectionsPerHost).coerceAtLeast(1)
    }

    /** Records the provider's own max_connections for [url]'s host. */
    fun registerProviderMaxConnections(url: String, maxConnections: Int) {
        val host = hostKey(url) ?: return
        declaredProviderLimits[host] = maxConnections.coerceAtLeast(1)
    }

    fun activeConnectionCount(url: String): Int = hostKey(url)?.let { host ->
        synchronized(lock) { active[host]?.size ?: 0 }
    } ?: 0

    fun tryClaimPrefetch(url: String): Lease? {
        val host = hostKey(url) ?: return null
        val limit = maxConnectionsFor(url)
        synchronized(lock) {
            val current = active[host].orEmpty()
            // Prefetch uses only a REAL free slot under the provider's
            // max_connections cap; preview/tune are not a blanket veto when
            // the provider allows another connection.
            if (current.size >= limit) return null
            return newLeaseLocked(host, Role.PREFETCH)
        }
    }

    /** Preview/tune always win: they supersede a live prefetch on the same host. */
    fun claimExclusive(url: String, role: Role): Lease? {
        if (role == Role.PREFETCH) return tryClaimPrefetch(url)
        val host = hostKey(url) ?: return null
        synchronized(lock) {
            when (role) {
                // A tune replaces everything on the host: preview and prefetch
                // sockets are superseded by the playing stream.
                Role.TUNE -> active.remove(host)
                // A preview supersedes prefetch/preview, never an active tune.
                Role.PREVIEW -> {
                    if (active[host]?.any { it.role == Role.TUNE } == true) return null
                    active[host]?.removeAll {
                        it.role == Role.PREFETCH || it.role == Role.PREVIEW
                    }
                }
                else -> Unit
            }
            val limit = maxConnectionsFor(url)
            if (role != Role.TUNE && (active[host]?.size ?: 0) >= limit) return null
            return newLeaseLocked(host, role)
        }
    }

    private fun newLeaseLocked(host: String, role: Role): Lease {
        val token = tokens.incrementAndGet()
        active.getOrPut(host) { ArrayList(1) }.add(Active(role, token))
        return Lease(this, host, role, token)
    }

    internal fun release(lease: Lease) {
        synchronized(lock) {
            val list = active[lease.host] ?: return
            list.removeAll { it.role == lease.role && it.token == lease.token }
            if (list.isEmpty()) active.remove(lease.host)
        }
    }

    fun activeRole(url: String): Role? = hostKey(url)?.let { host ->
        synchronized(lock) {
            active[host].orEmpty().maxByOrNull { rolePriority(it.role) }?.role
        }
    }

    private fun rolePriority(role: Role): Int = when (role) {
        Role.TUNE -> 3
        Role.PREVIEW -> 2
        Role.PREFETCH -> 1
    }

    fun shouldSkipPrefetch(url: String): Boolean {
        val host = hostKey(url) ?: return false
        val limit = maxConnectionsFor(url)
        synchronized(lock) {
            return active[host].orEmpty().size >= limit
        }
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

/**
 * C2/B2: production wiring for provider-declared `max_connections`. Registers
 * the playlist-level cap and any per-channel override for each stream host.
 */
internal fun IptvPlaylist.registerProviderLimits(
    gate: LiveStreamConnectionGate = LiveStreamConnectionGate.shared
) {
    channels.forEach { channel ->
        val limit = channel.maxConnections ?: maxConnections ?: return@forEach
        gate.registerProviderMaxConnections(channel.streamUrl, limit)
    }
}
