package com.kennyb1201.kbstream.ui.home

/**
 * The on-disk shape of the last local next-up walk's cards (spec 2026-12-02).
 *
 * The field report: a cold Home on the TV published 12 cards at ~1.3s and then
 * nothing until `cwload … walk=+12646ms` landed 45 more. The walk is honest
 * work - one TMDB resolution per finished show, 92 of them at five permits -
 * and it is recomputed from scratch on every cold start because the cards it
 * produces live only in memory. The rail's own slot already carries them from
 * build to build inside one process (`nextupSlot seeded=…/replaced=…`); nothing
 * carried them across the process death that a cold start IS.
 *
 * So the walk's answer is written here after it lands, and read back at the next
 * launch: the cards are painted immediately and the walk still runs, replacing
 * them when it answers. Same discipline as [HomeCatalogSnapshot] and
 * [HomePinnedSnapshot] - paint what is known, refine in place - and the same
 * hand-rolled codec, because `org.json` is a stub outside an Android runtime and
 * a JVM test has to be able to round-trip this.
 *
 * Deliberately format-only: rows of column strings in, rows out. The mapping to
 * [UpNextItem] lives in [LocalNextUpSnapshot], so the risky part - escaping,
 * bounds, the staleness window - is testable without Android.
 */
internal object LocalNextUpSnapshotFormat {

    /**
     * Cards kept. The rail has never carried more than ~64 in the field, and a
     * blob of 60 cards is tens of KB in one preferences string; past that a
     * stale tail is worth less than the launch time it costs to decode.
     */
    const val MAX_CARDS = 60

    /**
     * How long a written set may answer a launch.
     *
     * A week is the point past which a "next episode" card could name an episode
     * the viewer has since watched on another device, and the walk that would
     * correct it is the thing this cache exists to stop waiting on. Inside the
     * window the walk always runs and replaces it, so this is only the floor for
     * a launch whose walk cannot answer at all.
     */
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1_000L

    /** Columns one card row carries (see `columnsOf` in [LocalNextUpSnapshot]). */
    const val COLUMNS = 39

    private const val HEADER = "N"
    private const val CARD = "C"
    private const val NONE = "~"

    /**
     * [rows] as one blob, stamped with [savedAtMs]. Empty when there is nothing
     * to write, which is the caller's signal to remove the stored key rather
     * than store an empty card list.
     */
    fun encode(
        rows: List<List<String>>,
        savedAtMs: Long,
        maxCards: Int = MAX_CARDS
    ): String {
        if (rows.isEmpty() || maxCards <= 0) return ""
        val out = StringBuilder()
        out.append(HEADER).append('\t').append(savedAtMs).append('\n')
        rows.take(maxCards).forEach { row ->
            out.append(CARD)
            repeat(COLUMNS) { index ->
                out.append('\t').append(escape(row.getOrNull(index)))
            }
            out.append('\n')
        }
        return out.toString()
    }

    /**
     * The rows [encode] wrote, or empty for anything unreadable, stale, or
     * written by another build's shape.
     *
     * A blob from an older build decodes: a short row is padded with blanks, so
     * adding a column later cannot invalidate every stored set. A row with no
     * columns at all is damage, not an older shape, and is dropped.
     */
    fun decode(
        blob: String?,
        nowMs: Long,
        maxAgeMs: Long = MAX_AGE_MS
    ): List<List<String>> {
        if (blob.isNullOrBlank()) return emptyList()
        val lines = blob.lineSequence().filter { it.isNotBlank() }.toList()
        val header = lines.firstOrNull()?.split('\t') ?: return emptyList()
        if (header.firstOrNull() != HEADER) return emptyList()
        val savedAtMs = header.getOrNull(1)?.trim()?.toLongOrNull() ?: return emptyList()
        // A clock that moved backwards is as untrustworthy as a stale set.
        if (savedAtMs <= 0L || nowMs < savedAtMs || nowMs - savedAtMs > maxAgeMs) {
            return emptyList()
        }
        return lines.drop(1).mapNotNull { line ->
            val parts = line.split('\t')
            // A card needs at least its id, i.e. one column beside the tag. A
            // line with only the tag is damage, not an older shape.
            if (parts.firstOrNull() != CARD || parts.size < 3) return@mapNotNull null
            List(COLUMNS) { index -> unescape(parts.getOrNull(index + 1)) }
        }
    }

    /** Tab, newline and backslash are the separators; the tilde needs one rule. */
    fun escape(value: String?): String {
        if (value == null || value.isBlank()) return NONE
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
        // A title that IS the no-value marker would otherwise decode as blank.
        return if (escaped == NONE) "\\$NONE" else escaped
    }

    fun unescape(raw: String?): String {
        if (raw == null || raw == NONE) return ""
        val out = StringBuilder(raw.length)
        var index = 0
        while (index < raw.length) {
            val char = raw[index]
            if (char == '\\' && index + 1 < raw.length) {
                when (raw[index + 1]) {
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    '\\' -> out.append('\\')
                    else -> out.append(raw[index + 1])
                }
                index += 2
            } else {
                out.append(char)
                index += 1
            }
        }
        return out.toString()
    }
}

/**
 * Which stored snapshot a surface reads (2026-12-11, F4 of the 6880 report).
 *
 * The codec above is one shape of card list, and two rails now need one: the
 * Continue Watching advance slot (the original, `nextup`) and the Upcoming
 * rail's local caught-up cards. A second copy of the whole store would be a
 * second format to keep in step; a second KEY is one string.
 *
 * The default kind keeps the original key byte for byte (`profile:<id>`), so a
 * snapshot written by 0.9.777 still answers the first launch after the update.
 * Every other kind is namespaced ahead of it, which is why a profile can hold
 * both without one overwriting the other.
 */
internal object SnapshotScope {

    /** The Continue Watching advance slot's cards (the original store). */
    const val NEXT_UP = "nextup"

    /** The Upcoming rail's local caught-up cards. */
    const val UPCOMING = "upcoming"

    /** The preferences key that holds [kind]'s snapshot for [profileId]. */
    fun keyOf(profileId: String, kind: String): String =
        if (kind == NEXT_UP) "profile:$profileId" else "$kind:profile:$profileId"
}
