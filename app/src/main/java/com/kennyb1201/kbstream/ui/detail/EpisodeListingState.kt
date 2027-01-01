package com.kennyb1201.kbstream.ui.detail

/**
 * Typed answer state for the Detail page's season listing.
 *
 * An episode list can be empty for several different reasons: the TMDB
 * read-park, the negative-cache window, a fetched season with zero usable
 * named rows, a synthetic detail whose videos do not name the season, or the
 * TMDB detail id arriving null. The delivery gate must be able to tell those
 * apart, and a paste's gate line names the shape, so an empty list is never a
 * silent no-state return (CW empty-listing fix, Batch A2/B1).
 */
enum class EpisodeListingState(val traceName: String) {
    REQUESTED("requested"),
    ANSWERED("answered"),
    READ_PARKED("read-parked"),
    NEGATIVE_CACHE("negative-cache"),
    ZERO_NAMED("zero-named"),
    SYNTHETIC_EMPTY("synthetic-empty"),
    MISSING_TMDB_DETAIL("missing-tmdb-detail"),
    FAILED("failed")
}
