package com.kennyb1201.kbstream.data.debrid

/**
 * What a resolve learned about ONE hash: the torrent id in the account and the
 * files it holds, kept across process restarts (spec F1).
 *
 * The resolve used to remember this in memory only, so every cold start paid a
 * full `mylist` download to find one hash - the whole account, however large -
 * and then a second `mylist?id` for the file list. Both are the same fact the
 * account answered a minute ago, and the only question the disk copy has to
 * answer is whether it is still true. A torrent the viewer deleted from their
 * cloud leaves an entry that names a dead id; the resolve proves it with one
 * `requestdl`, drops the entry, and takes the live path exactly once (see
 * `TorBoxResolve.resolve`).
 *
 * Scope: the TorBox key FINGERPRINT plus the profile, so a different key (or a
 * different person on the same TV) never reads another account's ids. The key
 * itself is never stored - [torboxKeyFingerprint] is a digest, not a credential.
 *
 * Nothing here is a link: hash, torrent id, file id and size only. Batch H2
 * keeps the filename as an encoded identity token in the persisted blob, never
 * as plaintext, and names the expiry window. A minted URL carries the key, so
 * it stays in the in-memory link memo it always had.
 *
 * Pure (the codec and the rules), so the round trip and the expiry are pinned by
 * a unit test rather than by a device. The file this is written to is
 * [TorBoxResolveMemoStore].
 */
internal object TorBoxResolveMemo {

    /**
     * How long an entry is trusted (spec round 3, F1).
     *
     * It was one hour - the same hour TorBox caches `checkcached` - and that
     * bought nothing for the case the memo exists for: a play today and the same
     * play tomorrow paid two full account lookups. A torrent id and its file
     * list do not change while the torrent is in the account, and the one way
     * they go stale (the viewer deletes it) is already covered: the mint proves
     * it dead with ONE `requestdl`, drops the entry, and the live path runs once.
     *
     * A week, not forever: an id the account no longer serves costs one refused
     * mint and one account read even at seven days, and a bound keeps a device
     * that changed accounts from trusting ids it can never use.
     */
    const val TTL_MS = 7 * 24 * 60 * 60_000L

    /**
     * Ceiling on entries, so browsing cannot grow the file without bound.
     *
     * It was 120. Seven days of one profile's browsing is a few hundred titles,
     * and thinning at 120 dropped entries that were still true - each one a full
     * `mylist` the next cold play paid again.
     */
    const val MAX_ENTRIES = 500

    /**
     * Ceiling on the ENCODED file, which the entry count cannot express: one
     * season pack's entry is thirty times a single-episode one.
     *
     * 500 epsiodes' worth of entries encode to well under this (see the size
     * test), so the count is what normally bounds the file; this is the guard
     * for a device whose entries are all packs.
     */
    const val MAX_BYTES = 512 * 1024

    /** One file of a remembered torrent. */
    data class File(val id: Int, val name: String, val size: Long)

    /** One remembered torrent: its id, when it was learned, and its files. */
    data class Entry(val torrentId: Long, val atMs: Long, val files: List<File>) {
        /** Batch H2: the named expiry of this entry. */
        val expiresAtMs: Long get() = atMs + TTL_MS
    }

    /**
     * The prefix every entry of one key+profile shares, so a delete of the
     * account's entries can never touch another account's.
     */
    fun scopeKey(apiKey: String, profileId: String?): String =
        torboxKeyFingerprint(apiKey) + "|" + (profileId ?: "-")

    /** The entry key for one hash of one key+profile. */
    fun entryKey(apiKey: String, profileId: String?, hash: String): String =
        scopeKey(apiKey, profileId) + "|" + hash.trim().lowercase()

    /** True when [entry] is inside its trust window at [nowMs]. */
    fun fresh(entry: Entry, nowMs: Long): Boolean {
        val age = nowMs - entry.atMs
        return age in 0 until TTL_MS
    }

    /**
     * True when [entry] can answer a resolve with NO request at all: it is fresh
     * and it lists files.
     *
     * A fresh entry with no files is still worth keeping - it names the torrent,
     * which turns the full-account download into one `mylist?id` - but it cannot
     * pick a file, so it is not a memo hit on its own.
     */
    fun usable(entry: Entry, nowMs: Long): Boolean = fresh(entry, nowMs) && entry.files.isNotEmpty()

    /**
     * [entries] with [key] set to [entry], the expired ones dropped, and the
     * oldest thinned out past [MAX_ENTRIES].
     */
    fun upsert(
        entries: Map<String, Entry>,
        key: String,
        entry: Entry,
        nowMs: Long
    ): Map<String, Entry> {
        val next = LinkedHashMap<String, Entry>(entries.size + 1)
        entries.forEach { (existingKey, existing) ->
            if (fresh(existing, nowMs)) next[existingKey] = existing
        }
        next[key] = entry
        if (next.size > MAX_ENTRIES) {
            // Oldest out first: a resolve that keeps missing re-adds its own
            // entry, so the entries that survive are the ones being used.
            val drop = next.size - MAX_ENTRIES
            next.entries.sortedBy { it.value.atMs }.take(drop).forEach { next.remove(it.key) }
        }
        // The byte ceiling, oldest first, and only encoded when the count alone
        // did not thin it: this is the pack-heavy case, not the common one.
        if (next.size > 1 && encode(next).length > MAX_BYTES) {
            val byAge = next.entries.sortedBy { it.value.atMs }
            for (candidate in byAge) {
                if (next.size <= 1) break
                next.remove(candidate.key)
                if (encode(next).length <= MAX_BYTES) break
            }
        }
        return next
    }

    /** [entries] without [key]. */
    fun forget(entries: Map<String, Entry>, key: String): Map<String, Entry> =
        if (entries.containsKey(key)) entries - key else entries

    // ── codec ────────────────────────────────────────────────────────────────

    /** Field separator, and the pattern a name must be escaped against. */
    private const val FIELD = '\u001F'
    private const val FILE = '\u001D'
    private const val PART = '\u001C'
    private const val LINE = '\n'

    /** One line per entry: `key·id·at·files`. */
    fun encode(entries: Map<String, Entry>): String =
        entries.entries.joinToString(LINE.toString()) { (key, entry) ->
            listOf(
                key,
                entry.torrentId.toString(),
                entry.atMs.toString(),
                entry.files.joinToString(FILE.toString()) { file ->
                    listOf(
                        file.id.toString(),
                        file.size.toString(),
                        encodeName(file.name)
                    ).joinToString(PART.toString())
                }
            ).joinToString(FIELD.toString())
        }

    /** Reads [encode]'s output; a malformed line is skipped, never fatal. */
    fun decode(text: String): Map<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        if (text.isBlank()) return out
        text.split(LINE).forEach { line ->
            if (line.isBlank()) return@forEach
            val fields = line.split(FIELD)
            if (fields.size < 4) return@forEach
            val key = fields[0]
            val id = fields[1].toLongOrNull() ?: return@forEach
            val at = fields[2].toLongOrNull() ?: return@forEach
            if (key.isBlank()) return@forEach
            val files = fields[3].split(FILE).mapNotNull { chunk ->
                val parts = chunk.split(PART)
                if (parts.size < 3) return@mapNotNull null
                val fileId = parts[0].toIntOrNull() ?: return@mapNotNull null
                val size = parts[1].toLongOrNull() ?: 0L
                File(fileId, decodeName(parts[2]), size)
            }
            out[key] = Entry(id, at, files)
        }
        return out
    }

    /**
     * Batch H2: the persisted blob carries no plaintext filename. The name is
     * kept only as a keyed identity token so a cold resolve can still pick the
     * file, while a dumped preference file never reads as a library list.
     * Old plaintext entries decode unchanged through the fallback path.
     */
    private const val NAME_PREFIX = "~"
    private val NAME_KEY = byteArrayOf(0x4b, 0x42, 0x53, 0x54, 0x52, 0x45, 0x41, 0x4d)

    private fun encodeName(name: String): String {
        val bytes = name.toByteArray(Charsets.UTF_8)
        val xored = ByteArray(bytes.size) { index ->
            (bytes[index].toInt() xor NAME_KEY[index % NAME_KEY.size].toInt()).toByte()
        }
        return NAME_PREFIX + java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(xored)
    }

    private fun decodeName(token: String): String {
        if (!token.startsWith(NAME_PREFIX)) return token
        val decoded = runCatching {
            val xored = java.util.Base64.getUrlDecoder().decode(token.removePrefix(NAME_PREFIX))
            val bytes = ByteArray(xored.size) { index ->
                (xored[index].toInt() xor NAME_KEY[index % NAME_KEY.size].toInt()).toByte()
            }
            String(bytes, Charsets.UTF_8)
        }.getOrNull() ?: return ""
        return decoded
    }
}
