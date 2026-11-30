package com.kennyb1201.kbstream.data.settings

/**
 * The screensaver's resolved clean-backdrop cache, as pure encoding rules
 * (spec 2026-11-30, screensaver rotation F3).
 *
 * A map of `"<id>:<type>" -> backdrop URL`, per profile, written whenever the
 * idle wait resolves a title's clean (textless-first) backdrop. Same story as
 * the genre cache, one line of artwork later: the map used to live only in
 * memory, so a television that had been off for weeks started every screensaver
 * with nothing resolved, the idle wait could only warm thirty titles per
 * evening, and the first show of each cold process was always the same handful.
 * A backdrop resolved once is now known on every later launch.
 *
 * The FORMAT is the genre cache's by design - one `key<TAB>value` record per
 * title, tab/newline escaped, same cap shape, same oldest-evicted `put`. The two
 * stores differ only in what the value is (a resolved-art URL here, the joined
 * genre line there) and in what reads them (the arm-time memo seed here, the
 * corner label there), so a second codec would be two parsers for one shape.
 */
internal const val SCREENSAVER_BACKDROP_CACHE_LIMIT = SCREENSAVER_GENRE_CACHE_LIMIT

/** Every backdrop URL this profile has resolved, keyed `"<id>:<type>"`. */
internal fun decodeScreensaverBackdrops(raw: String?): Map<String, String> =
    decodeScreensaverGenres(raw)

/** The on-disk text for [backdrops], in insertion order. */
internal fun encodeScreensaverBackdrops(backdrops: Map<String, String>): String =
    encodeScreensaverGenres(backdrops)

/**
 * [backdrops] with one title's URL written, bounded by [limit].
 *
 * Same rule as [putScreensaverGenre]: re-inserting a key makes it the newest, and
 * a blank key or URL is not an answer and is ignored - a title whose artwork did
 * not resolve must not be recorded as resolved.
 */
internal fun putScreensaverBackdrop(
    backdrops: Map<String, String>,
    key: String,
    url: String,
    limit: Int = SCREENSAVER_BACKDROP_CACHE_LIMIT
): Map<String, String> = putScreensaverGenre(backdrops, key, url, limit)
