package com.kennyb1201.kbstream.ui.home

import kotlin.math.roundToInt

/**
 * Trakt's next-episode concurrency scales with the account size
 * (spec 2026-12-17, F2.2): clamp(rows / 40, 4, 12), rounded to the nearest
 * slot so a 478-show account runs at 12. The TMDB lane remains the downstream
 * ceiling.
 */
internal fun traktUpNextConcurrency(rowCount: Int): Int =
    (rowCount / 40.0).roundToInt().coerceIn(4, 12)
