package com.kennyb1201.kbstream.ui.components

/**
 * Files one resolved landscape-art pair into [memo], evicting the OLDEST entry
 * at the cap (spec 2026-11-30, screensaver rotation F4).
 *
 * The memo used to be wiped whole at 512 keys, and it is shared by every
 * landscape card in the app and by the Browse-shaped screensavers' warm pass.
 * So ordinary browsing could empty the warmed set mid-evening and the next show
 * drew only whatever it managed to re-resolve during the idle wait - the
 * rotation's set collapsing under it. One entry leaves per insert now, keeping
 * the map AT the cap and the recently warmed titles in place.
 *
 * Insertion order, not access order: the writers are a grid of cards composing
 * one screenful at a time and the screensaver's own pass, so "oldest" is
 * "resolved longest ago", which is the entry worth dropping. Re-inserting a key
 * makes it the newest rather than leaving it in its old position; the resolve
 * path only computes a pair when it was missing, so this is mostly defensive.
 *
 * [maxKeys] <= 0 disables the write: a caller must not silently drop a pair.
 */
internal fun putLandscapeArtMemo(
    memo: MutableMap<String, Pair<String?, String?>>,
    key: String,
    art: Pair<String?, String?>,
    maxKeys: Int
) {
    if (maxKeys <= 0) return
    memo.remove(key)
    while (memo.size >= maxKeys && memo.isNotEmpty()) {
        val oldest = memo.keys.firstOrNull() ?: break
        memo.remove(oldest)
    }
    memo[key] = art
}
