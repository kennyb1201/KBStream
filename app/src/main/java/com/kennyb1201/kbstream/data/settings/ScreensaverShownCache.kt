package com.kennyb1201.kbstream.data.settings

/**
 * The screensaver rotation's shown-set, as pure encoding rules.
 *
 * A list of `"<id>:<type>"` keys, oldest first, per profile. The overlay's arm
 * time records the titles a show drew here, and the next arm time reads them
 * back to draw a different set (see `screensaverRotation`). It lives on disk for
 * the same reason the genre cache does: an in-memory set resets on every cold
 * start, and a Fire Stick / TCL that is force-stopped or rebooted between
 * sessions would begin each evening by replaying the same thirty titles - the
 * cold-start half of the rotation bug.
 *
 * The FORMAT is the genre cache's, deliberately: the same tab-separated
 * `key<TAB>value` records, the same escaping, the same cap shape and the same
 * `put` semantics (re-insert is newest, oldest leaves at the cap). Only the
 * value differs - a fixed marker rather than a label - because a shown-set has
 * no second column; encoding it as a one-column file would have meant a second
 * parser for a store whose keys are spelled exactly like the genre cache's.
 */
internal const val SCREENSAVER_SHOWN_CACHE_LIMIT = 400

/**
 * The marker column. Never read as a value: decoding takes the keys and drops
 * it. It exists so the genre codec's "a record needs both columns" rule holds.
 */
private const val SCREENSAVER_SHOWN_MARK = "shown"

/** The stored keys, oldest first. */
internal fun decodeScreensaverShown(raw: String?): LinkedHashSet<String> =
    LinkedHashSet(decodeScreensaverGenres(raw).keys)

/** The on-disk text for [shown], in the order given (oldest first). */
internal fun encodeScreensaverShown(shown: Collection<String>): String =
    encodeScreensaverGenres(
        LinkedHashMap<String, String>(shown.size).apply {
            shown.forEach { key ->
                val clean = key.trim()
                if (clean.isNotEmpty()) put(clean, SCREENSAVER_SHOWN_MARK)
            }
        }
    )

/**
 * [shown] with one key moved to the newest position, bounded by [limit].
 *
 * Re-inserting an already-shown key is not a no-op: it is the title being drawn
 * again after a cycle, and "newest" is what keeps the cap evicting the titles
 * that have gone longest without being drawn. Blank keys are dropped.
 */
internal fun putScreensaverShown(
    shown: Collection<String>,
    key: String,
    limit: Int = SCREENSAVER_SHOWN_CACHE_LIMIT
): LinkedHashSet<String> {
    val clean = key.trim()
    if (clean.isEmpty()) return LinkedHashSet(shown)
    val out = LinkedHashSet<String>(shown.size + 1)
    shown.forEach { stored -> if (stored != clean) out += stored }
    out += clean
    while (out.size > limit && out.isNotEmpty()) {
        out.remove(out.first())
    }
    return out
}
