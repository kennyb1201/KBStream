package com.kennyb1201.kbstream.data.iptv

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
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
 * tune supersede a prefetch lease without the latter's completion being able to
 * clear the newer one. Best-effort coalescing, never a correctness gate: an
 * explicit tune always proceeds.
 */
internal fun liveStreamHostKey(url: String): String? {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return null
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    val host = uri.host?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
    val port = if (uri.port > 0) uri.port else -1
    return if (port > 0) "$host:$port" else host
}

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
    /** B3: persisted provider cap for a host, or null when never recorded. */
    private val persistedProviderMax: (String) -> Int? = { null },
    /** B3: persist a provider cap for a host (best effort). */
    private val persistProviderMax: (String, Int) -> Unit = { _, _ -> }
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

    private data class Active(
        val role: Role,
        val token: Long,
        var onSuperseded: (() -> Unit)? = null,
        var superseded: Boolean = false
    )

    private val lock = Any()
    private val active = HashMap<String, MutableList<Active>>()
    private val tokens = AtomicLong(0L)

    /** Provider connection cap for [url]'s host, clamped to at least one. */
    fun maxConnectionsFor(url: String): Int {
        val host = hostKey(url)
        val declared = host?.let { key ->
            declaredProviderLimits[key] ?: runCatching { persistedProviderMax(key) }.getOrNull()
                ?.coerceAtLeast(1)
        } ?: runCatching { providerMaxConnections(url) }.getOrNull()
        return (declared ?: maxConnectionsPerHost).coerceAtLeast(1)
    }

    /** Drops one host's in-memory cap so a fresh registration can replace it. */
    fun evictProviderMaxConnections(url: String) {
        val host = hostKey(url) ?: return
        synchronized(lock) { declaredProviderLimits.remove(host) }
    }

    /**
     * Records the provider's own max_connections for [url]'s host.
     *
     * B3: a host shared by several channels/playlists keeps the MINIMUM cap
     * any of them declares, so a later looser registration cannot open a
     * second socket past a stricter provider limit.
     */
    fun registerProviderMaxConnections(url: String, maxConnections: Int) {
        val host = hostKey(url) ?: return
        val cap = maxConnections.coerceAtLeast(1)
        synchronized(lock) {
            val existing = declaredProviderLimits[host]
            val effective = if (existing != null && existing > 0) minOf(existing, cap) else cap
            declaredProviderLimits[host] = effective
            runCatching { persistProviderMax(host, effective) }
        }
    }

    /**
     * B3/B5: seed the gate from caps persisted by an earlier process. A host
     * already declared in this process keeps the stricter minimum, so restoring
     * an older looser cap cannot widen a sibling playlist's active limit.
     */
    fun restoreProviderMaxConnections(caps: Map<String, Int>) {
        if (caps.isEmpty()) return
        synchronized(lock) {
            caps.forEach { (host, cap) ->
                val restored = cap.coerceAtLeast(1)
                val existing = declaredProviderLimits[host]
                declaredProviderLimits[host] =
                    if (existing != null && existing > 0) minOf(existing, restored) else restored
            }
        }
    }

    private fun activeLocked(host: String): List<Active> =
        active[host].orEmpty().filter { !it.superseded }

    fun activeConnectionCount(url: String): Int = hostKey(url)?.let { host ->
        synchronized(lock) { activeLocked(host).size }
    } ?: 0

    /** True while [lease] is still the live, non-superseded lease it claimed. */
    fun isLeaseActive(lease: Lease): Boolean = synchronized(lock) {
        active[lease.host]?.any {
            it.token == lease.token && it.role == lease.role && !it.superseded
        } == true
    }

    /**
     * Attaches the cancel callback after a lease is claimed. If the lease was
     * already superseded in the gap, the callback runs immediately so the
     * caller can still cancel the transport it is about to build/start.
     */
    fun armSupersede(lease: Lease, onSuperseded: () -> Unit) {
        var callNow = false
        synchronized(lock) {
            val entry = active[lease.host]?.firstOrNull {
                it.token == lease.token && it.role == lease.role
            }
            if (entry == null || entry.superseded) {
                callNow = true
            } else {
                entry.onSuperseded = onSuperseded
            }
        }
        if (callNow) runCatching { onSuperseded() }
    }

    /**
     * Claims a PREFETCH slot only when a real provider slot is free.
     * [onSuperseded] is invoked (outside the lock) if a preview/tune supersedes
     * this lease while it is live, so its transport can be cancelled instead of
     * holding a socket the gate no longer counts.
     */
    fun tryClaimPrefetch(
        url: String,
        onSuperseded: (() -> Unit)? = null
    ): Lease? {
        val host = hostKey(url) ?: return null
        val limit = maxConnectionsFor(url)
        synchronized(lock) {
            val current = activeLocked(host)
            // Prefetch uses only a REAL free slot under the provider's
            // max_connections cap; preview/tune are not a blanket veto when
            // the provider allows another connection.
            if (current.size >= limit) return null
            return newLeaseLocked(host, Role.PREFETCH, onSuperseded)
        }
    }

    /** Preview/tune always win: they supersede a live prefetch on the same host. */
    fun claimExclusive(
        url: String,
        role: Role,
        onSuperseded: (() -> Unit)? = null
    ): Lease? {
        if (role == Role.PREFETCH) return tryClaimPrefetch(url, onSuperseded)
        val host = hostKey(url) ?: return null
        val supersededCallbacks = ArrayList<() -> Unit>()
        val lease: Lease = synchronized(lock) {
            val current = activeLocked(host)
            when (role) {
                // A tune replaces everything on the host: preview and prefetch
                // sockets are superseded by the playing stream.
                Role.TUNE -> {
                    current.forEach { entry ->
                        entry.superseded = true
                        entry.onSuperseded?.let(supersededCallbacks::add)
                    }
                }
                // A preview supersedes prefetch/preview, never an active tune.
                Role.PREVIEW -> {
                    if (current.any { it.role == Role.TUNE }) return null
                    current.forEach { entry ->
                        if (entry.role == Role.PREFETCH || entry.role == Role.PREVIEW) {
                            entry.superseded = true
                            entry.onSuperseded?.let(supersededCallbacks::add)
                        }
                    }
                }
                else -> Unit
            }
            val limit = maxConnectionsFor(url)
            if (role != Role.TUNE && activeLocked(host).size >= limit) return null
            pruneSupersededLocked(host)
            newLeaseLocked(host, role, onSuperseded)
        }
        // Nondestructive supersede: old leases stay in the list (marked
        // superseded) so their own release only removes themselves, never the
        // newer lease. Cancel their transports outside the lock.
        supersededCallbacks.forEach { runCatching { it() } }
        return lease
    }

    private fun pruneSupersededLocked(host: String) {
        val list = active[host] ?: return
        val superseded = list.filter { it.superseded }
        // Keep a small tombstone tail so a late release still finds its own
        // lease; drop the oldest only past a sane bound.
        if (superseded.size > MAX_SUPERSEDED_TOMBSTONES) {
            val drop = superseded.size - MAX_SUPERSEDED_TOMBSTONES
            var remaining = drop
            list.removeAll { entry ->
                if (entry.superseded && remaining > 0) {
                    remaining--
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun newLeaseLocked(
        host: String,
        role: Role,
        onSuperseded: (() -> Unit)? = null
    ): Lease {
        val token = tokens.incrementAndGet()
        active.getOrPut(host) { ArrayList(1) }
            .add(Active(role, token, onSuperseded))
        return Lease(this, host, role, token)
    }

    internal fun release(lease: Lease) {
        synchronized(lock) {
            val list = active[lease.host] ?: return
            list.removeAll { it.token == lease.token && it.role == lease.role }
            if (list.isEmpty()) active.remove(lease.host)
        }
    }

    fun activeRole(url: String): Role? = hostKey(url)?.let { host ->
        synchronized(lock) {
            activeLocked(host).maxByOrNull { rolePriority(it.role) }?.role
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
            return activeLocked(host).size >= limit
        }
    }

    /** Host key for a stream URL; null for a URL with no parseable host. */
    fun hostKey(url: String): String? = liveStreamHostKey(url)

    companion object {
        private const val MAX_SUPERSEDED_TOMBSTONES = 64

        val shared = LiveStreamConnectionGate(
            persistedProviderMax = LiveStreamCapStore::read,
            persistProviderMax = LiveStreamCapStore::save
        )
    }
}

/**
 * B3: durable provider `max_connections` per stream host.
 *
 * A 304 refresh or a cold process never reparses the M3U body, so an in-memory
 * registration alone lost the cap and fell back to one connection. Caps are
 * stored with a last-seen stamp, pruned when stale, and bounded so a user who
 * pastes many playlists cannot grow the file without limit.
 */
internal object LiveStreamCapStore {
    private const val PREFS_NAME = "live_stream_caps"
    private const val KEY_PREFIX = "cap_"
    private const val MAX_HOSTS = 128
    private const val STALE_AFTER_MS = 7L * 24L * 60L * 60L * 1000L

    @Volatile
    private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
        runCatching { prune(appContext ?: return) }
    }

    private fun prefs(context: Context) = Prefs.file(context, PREFS_NAME)

    fun read(host: String): Int? {
        val context = appContext ?: return null
        val now = System.currentTimeMillis()
        val raw = runCatching {
            prefs(context).getString(KEY_PREFIX + host, null)
        }.getOrNull() ?: return null
        val parts = raw.split('|')
        val cap = parts.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(1) ?: return null
        val seenAt = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        if (now - seenAt > STALE_AFTER_MS) {
            runCatching {
                prefs(context).edit().remove(KEY_PREFIX + host).apply()
            }
            return null
        }
        return cap
    }

    fun save(host: String, cap: Int) {
        val context = appContext ?: return
        runCatching {
            val store = prefs(context)
            val now = System.currentTimeMillis()
            store.edit()
                .putString(KEY_PREFIX + host, "${cap.coerceAtLeast(1)}|$now")
                .apply()
            prune(context, store, now)
        }
    }

    /** Current non-stale caps, for restoring the shared gate after 304/cold start. */
    fun snapshot(): Map<String, Int> {
        val context = appContext ?: return emptyMap()
        return runCatching {
            val now = System.currentTimeMillis()
            val store = prefs(context)
            val out = HashMap<String, Int>()
            store.all.forEach { (key, value) ->
                if (!key.startsWith(KEY_PREFIX) || value !is String) return@forEach
                val parts = value.split('|')
                val cap = parts.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(1) ?: return@forEach
                val seenAt = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                if (now - seenAt <= STALE_AFTER_MS) {
                    out[key.removePrefix(KEY_PREFIX)] = cap
                }
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun restoreInto(gate: LiveStreamConnectionGate = LiveStreamConnectionGate.shared) {
        gate.restoreProviderMaxConnections(snapshot())
    }

    private fun prune(context: Context) {
        val store = prefs(context)
        prune(context, store, System.currentTimeMillis())
    }

    private fun prune(context: Context, prefs: android.content.SharedPreferences, now: Long) {
        val entries = prefs.all.mapNotNull { (key, value) ->
            if (!key.startsWith(KEY_PREFIX) || value !is String) return@mapNotNull null
            val parts = value.split('|')
            val seenAt = parts.getOrNull(1)?.toLongOrNull() ?: 0L
            Triple(key, seenAt, parts.getOrNull(0)?.toIntOrNull())
        }
        val editor = prefs.edit()
        var changed = false
        entries.forEach { (key, seenAt, cap) ->
            if (seenAt <= 0L || cap == null || cap < 1 || now - seenAt > STALE_AFTER_MS) {
                editor.remove(key)
                changed = true
            }
        }
        if (entries.size > MAX_HOSTS) {
            val live = entries.filter { it.second > 0L && it.third != null }
                .sortedBy { it.second }
            val excess = entries.size - MAX_HOSTS
            live.take(excess.coerceAtLeast(0)).forEach { (key, _, _) ->
                editor.remove(key)
                changed = true
            }
        }
        if (changed) editor.apply()
    }

    fun clearForTest(context: Context? = appContext) {
        val ctx = context ?: return
        runCatching {
            prefs(ctx).edit().clear().commit()
        }
        appContext = null
    }
}

/**
 * B6: a posted prepare may only run for the exact lease captured when the
 * player was built. A newer tune supersedes that captured lease, even though
 * the activity's live lease variable has already moved on.
 */
internal fun tunePrepareAllowedForCapturedLease(
    capturedLease: LiveStreamConnectionGate.Lease?,
    gate: LiveStreamConnectionGate = LiveStreamConnectionGate.shared
): Boolean = capturedLease == null || gate.isLeaseActive(capturedLease)

internal fun LiveStreamConnectionGate.claimPreview(
    url: String,
    onSuperseded: (() -> Unit)? = null
) = claimExclusive(url, LiveStreamConnectionGate.Role.PREVIEW, onSuperseded)

internal fun LiveStreamConnectionGate.claimTune(
    url: String,
    onSuperseded: (() -> Unit)? = null
) = claimExclusive(url, LiveStreamConnectionGate.Role.TUNE, onSuperseded)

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

/**
 * B3 production overload: also attaches durable cap storage and restores caps
 * recorded by an earlier process before registering this parsed lineup.
 */
internal fun IptvPlaylist.registerProviderLimits(
    context: Context,
    gate: LiveStreamConnectionGate = LiveStreamConnectionGate.shared
) {
    LiveStreamCapStore.attach(context)
    // Fresh parsed limits are authoritative: evict the in-memory value per
    // host before registering so a provider cap that rose can replace an old
    // lower cap, while multiple channels in this playlist still take the min.
    channels.forEach { channel ->
        if ((channel.maxConnections ?: maxConnections) != null) {
            gate.evictProviderMaxConnections(channel.streamUrl)
        }
    }
    registerProviderLimits(gate)
    LiveStreamCapStore.restoreInto(gate)
}
