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
 * Nothing here is a link: hash, torrent id, file id, name and size only. A
 * minted URL carries the key, so it stays in the in-memory link memo it always
 * had.
 *
 * Pure (the codec and the rules), so the round trip and the expiry are pinned by
 * a unit test rather than by a device. The file this is written to is
 * [TorBoxResolveMemoStore].
 */
internal object TorBoxResolveMemo {

    /**
     * How long an entry is trusted: the same hour the in-memory id memo used,
     * and the same hour TorBox caches `checkcached`. Longer would trust an id
     * the viewer may have deleted; shorter would re-pay the lookup for nothing.
     */
    const val TTL_MS = 60 * 60_000L

    /** Ceiling on the file, so browsing cannot grow it without bound. */
    const val MAX_ENTRIES = 120

    /** One file of a remembered torrent. */
    data class File(val id: Int, val name: String, val size: Long)

    /** One remembered torrent: its id, when it was learned, and its files. */
    data class Entry(val torrentId: Long, val atMs: Long, val files: List<File>)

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
        if (next.size <= MAX_ENTRIES) return next
        // Oldest out first: a resolve that keeps missing re-adds its own entry,
        // so the entries that survive are the ones being used.
        val drop = next.size - MAX_ENTRIES
        next.entries.sortedBy { it.value.atMs }.take(drop).forEach { next.remove(it.key) }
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
                        escape(file.name)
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
                File(fileId, unescape(parts[2]), size)
            }
            out[key] = Entry(id, at, files)
        }
        return out
    }

    /** A file name can contain any of the separators, so they are escaped. */
    private fun escape(name: String): String {
        val builder = StringBuilder(name.length)
        name.forEach { character ->
            when (character) {
                '\\' -> builder.append("\\\\")
                FIELD -> builder.append("\\f")
                FILE -> builder.append("\\d")
                PART -> builder.append("\\p")
                LINE -> builder.append("\\n")
                else -> builder.append(character)
            }
        }
        return builder.toString()
    }

    private fun unescape(text: String): String {
        val builder = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val character = text[index]
            if (character != '\\' || index == text.length - 1) {
                builder.append(character)
                index++
                continue
            }
            when (val next = text[index + 1]) {
                '\\' -> builder.append('\\')
                'f' -> builder.append(FIELD)
                'd' -> builder.append(FILE)
                'p' -> builder.append(PART)
                'n' -> builder.append(LINE)
                else -> builder.append(next)
            }
            index += 2
        }
        return builder.toString()
    }
}
