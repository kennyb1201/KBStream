package com.kennyb1201.kbstream.data.watched

import java.io.File

/**
 * The last good watched-episode set a tracker leg gave for one title, kept on
 * disk so a leg that cannot answer still ticks (spec 2026-12-02).
 *
 * The field report: a TV whose cards were bare while the poster's eye stayed
 * lit, on the same account where the phone ticked them. The two marks come from
 * different pipelines - the eye from the persisted show-level row, the ticks
 * from live per-show leg reads - and BingeCat's leg, which carries that
 * viewer's own marks, answered `no-answer` on the TV (a 429 park over a walked
 * timeline that had nothing cached for the active profile). The merge then had
 * only Simkl to draw from, so a show whose history lives in BingeCat rendered
 * with no ticks at all.
 *
 * This is the episode-level twin of the eye's own cache, and it exists for the
 * same reason: "the account watched this episode" is a fact that outlives the
 * read that discovered it by days, while a leg that is parked for an hour
 * cannot restate it. Only an ANSWERED read writes here, and the answer is kept
 * per title so a second title's rows can never stand in for this one.
 *
 * Deliberately plain text, one title per line, `id<TAB>fetchedAtMs<TAB>s:e,s:e`:
 * it is read on every Detail load, must never fail that load, and needs no
 * parser dependency to test. A corrupt or half-written file reads as empty,
 * which is the same answer as "never cached".
 */
internal class WatchedTickFallback(
    private val dir: File,
    /** The profile the rows belong to; null is the legacy no-profiles install. */
    private val profileId: String?
) {

    private val file: File
        get() = File(dir, "bingecat_ticks_${profileId ?: "global"}.txt")

    /**
     * The last good set for [titleId], or null when this profile never read
     * one, it is older than [WatchedTickFallbackRules.TTL_MS], or the file
     * cannot be read. Null is the caller's "no fallback", never an empty set:
     * a title genuinely watched nowhere must not be indistinguishable from one
     * whose cache is missing.
     */
    fun load(titleId: String, nowMs: Long = System.currentTimeMillis()): Set<Pair<Int, Int>>? {
        val entry = runCatching { read() }.getOrNull()?.get(titleId) ?: return null
        if (!WatchedTickFallbackRules.isFresh(entry.atMs, nowMs)) return null
        return entry.keys
    }

    /** Records an ANSWERED read. Best-effort: a cache write never fails a load. */
    fun save(
        titleId: String,
        keys: Set<Pair<Int, Int>>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        runCatching {
            val entries = read() + (titleId to WatchedTickFallbackRules.Entry(nowMs, keys))
            val kept = WatchedTickFallbackRules.prune(entries, nowMs)
            if (!dir.isDirectory && !dir.mkdirs()) return
            // Written beside the file and renamed onto it: a load racing this
            // write sees the old file or the new one, never a truncated line.
            val temp = File(dir, file.name + ".tmp")
            temp.writeText(WatchedTickFallbackRules.encode(kept))
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText())
                temp.delete()
            }
        }
    }

    private fun read(): Map<String, WatchedTickFallbackRules.Entry> {
        val text = if (file.isFile) file.readText() else return emptyMap()
        return WatchedTickFallbackRules.decode(text)
    }
}

/**
 * The format and the two limits, pure so they are testable without a file.
 *
 * The TTL is generous on purpose: it is not a freshness guarantee, it is the
 * point past which a cached set could disagree with a history the viewer has
 * since changed elsewhere. The cap keeps the file small on a device with
 * thousands of titles - the oldest entries are the ones a viewer is least
 * likely to open next.
 */
internal object WatchedTickFallbackRules {

    /** Titles kept per profile. */
    const val MAX_TITLES = 300

    /** How long a cached set may stand in for a parked leg. */
    const val TTL_MS = 14L * 24 * 60 * 60 * 1000

    data class Entry(val atMs: Long, val keys: Set<Pair<Int, Int>>)

    fun isFresh(atMs: Long, nowMs: Long): Boolean =
        atMs > 0L && nowMs >= atMs && nowMs - atMs <= TTL_MS

    /** `id<TAB>atMs<TAB>s:e,s:e`, one title per line, empty set as a bare field. */
    fun encode(entries: Map<String, Entry>): String =
        entries.entries
            .sortedByDescending { it.value.atMs }
            .joinToString("\n") { (id, entry) ->
                val keys = entry.keys
                    .sortedWith(compareBy({ it.first }, { it.second }))
                    .joinToString(",") { (season, episode) -> "$season:$episode" }
                "$id\t${entry.atMs}\t$keys"
            }

    fun decode(text: String): Map<String, Entry> =
        text.lineSequence()
            .mapNotNull { line -> parse(line) }
            .toMap()

    /**
     * Drops the entries past the TTL, then the oldest beyond [MAX_TITLES], so
     * the file cannot grow without bound on a device that watches everything.
     */
    fun prune(entries: Map<String, Entry>, nowMs: Long): Map<String, Entry> =
        entries.entries
            .filter { isFresh(it.value.atMs, nowMs) }
            .sortedByDescending { it.value.atMs }
            .take(MAX_TITLES)
            .associate { it.key to it.value }

    private fun parse(line: String): Pair<String, Entry>? {
        // A title id is a `tt…`/`tmdb:…` token; anything with a tab or a newline
        // is a damaged line, and a damaged line must never be mistaken for a set.
        val parts = line.split('\t')
        if (parts.size != 3) return null
        val id = parts[0].trim()
        if (id.isEmpty() || id.any { it.isWhitespace() }) return null
        val atMs = parts[1].trim().toLongOrNull() ?: return null
        val keys = parts[2].split(',').mapNotNull { pair ->
            val halves = pair.split(':')
            if (halves.size != 2) return@mapNotNull null
            val season = halves[0].trim().toIntOrNull() ?: return@mapNotNull null
            val episode = halves[1].trim().toIntOrNull() ?: return@mapNotNull null
            season to episode
        }.toSet()
        return id to Entry(atMs, keys)
    }
}
