package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.domain.streamengine.StreamDedup

/**
 * SourcePicker Batch D3: under the cached-only filter a row survives only when
 * TorBox proved it cached. A hash-less row (a dead direct link, an unresolved
 * CDN URL) is not proven-cached and is filtered out. A malformed hash is not a
 * proof either.
 *
 * When the answer carries file-level proof, the requested file must be in the
 * pack; an unproven/demoted row is dropped too. Fail-open behaviour when
 * nothing at all is proven lives in the publish path (named state, never an
 * empty list).
 */
internal object TorBoxCachedOnly {

    private const val MIN_HASH_LENGTH = 32

    /** The hash this row's infohash normalizes to, or null when unlookable. */
    fun lookupHash(raw: String?): String? {
        val trimmed = raw?.trim()?.lowercase()?.takeIf { it.length >= MIN_HASH_LENGTH }
            ?: return null
        val normalized = StreamDedup.normalizeHash(trimmed) ?: return null
        return normalized.takeIf { value ->
            value.length == 40 && value.all { it in '0'..'9' || it in 'a'..'f' }
        }
    }

    private fun matchesHash(hash: String, cachedHashes: Set<String>): Boolean {
        if (hash in cachedHashes) return true
        return cachedHashes.any { raw ->
            val normalized = StreamDedup.normalizeHash(raw) ?: raw.trim().lowercase()
            normalized == hash || raw.trim().lowercase() == hash
        }
    }

    fun keeps(stream: Stream, cachedHashes: Set<String>): Boolean =
        keeps(stream, cachedHashes, emptyMap(), emptySet())

    /**
     * Whether [stream] is proven cached under the answered [cachedHashes] and
     * optional file-level [filesByHash].
     *
     * Batch D1: a hash whose batch failed is *unjudged*, never "uncached".
     * Under a partial answer those rows survive cached-only so a failed batch
     * cannot hide a playable cached source.
     */
    fun keeps(
        stream: Stream,
        cachedHashes: Set<String>,
        filesByHash: Map<String, List<TorBoxCachedFile>>,
        unjudgedHashes: Set<String> = emptySet()
    ): Boolean {
        val hash = lookupHash(stream.infoHash) ?: return false
        if (TorBoxCachedBadges.isDemoted(stream)) return false
        val normalizedCached = cachedHashes.mapTo(mutableSetOf()) { it.trim().lowercase() }
        val normalizedUnjudged = unjudgedHashes.mapTo(mutableSetOf()) {
            StreamDedup.normalizeHash(it) ?: it.trim().lowercase()
        }
        val judgedCached = matchesHash(hash, normalizedCached)
        val unjudged = matchesHash(hash, normalizedUnjudged)
        if (!judgedCached && !unjudged) return false
        if (unjudged) return true
        val files = filesByHash.entries.firstOrNull { (raw, _) ->
            val normalized = StreamDedup.normalizeHash(raw) ?: raw.trim().lowercase()
            normalized == hash
        }?.value
        if (files != null && !TorBoxCachedBadges.filePresent(stream, files)) return false
        return true
    }

    fun rows(streams: List<Stream>, cachedHashes: Set<String>): List<Stream> =
        streams.filter { keeps(it, cachedHashes) }

    fun rows(
        streams: List<Stream>,
        cachedHashes: Set<String>,
        filesByHash: Map<String, List<TorBoxCachedFile>>
    ): List<Stream> = streams.filter { keeps(it, cachedHashes, filesByHash) }
}
