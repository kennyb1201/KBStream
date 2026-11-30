package com.kennyb1201.kbstream.data.kb

/**
 * What one folder source did when the loader asked it (spec 2026-11-30, audit L4).
 *
 * [KBContentLoader.loadFolderRails] degrades a failing source to no rail by
 * design, so the rails alone cannot tell a fully-offline folder from one whose
 * sources legitimately answered nothing. This is that distinction, kept per
 * source rather than collapsed into "no rail".
 */
internal enum class KBSourceOutcome {
    /** The source answered - with rows, or with an empty list it is entitled to. */
    LOADED,

    /** The source threw; it contributed no rail and no answer. */
    FAILED
}

/**
 * Whether EVERY source of a folder failed.
 *
 * True only when there was at least one source and all of them failed: a folder
 * with no sources is not a failure, and a source that answered an empty list is
 * an empty answer, not an outage - a TMDB list that legitimately contains
 * nothing must keep the "Nothing to show" copy rather than claim a load error.
 *
 * Partial failure is deliberately not a failure here: one source down while
 * others answered is a folder that loaded, with fewer rails (spec 2026-11-30,
 * audit L4).
 */
internal fun allKbSourcesFailed(outcomes: List<KBSourceOutcome>): Boolean =
    outcomes.isNotEmpty() && outcomes.all { it == KBSourceOutcome.FAILED }
