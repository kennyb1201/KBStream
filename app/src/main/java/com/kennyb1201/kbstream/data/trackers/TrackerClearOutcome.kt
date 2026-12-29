package com.kennyb1201.kbstream.data.trackers

/** Batch D2: one tracker leg's truthful answer for a +trackers clear. */
data class TrackerClearLegResult(
    val leg: TrackerRemoveLeg,
    val outcome: TrackerRemoveOutcome,
    val detail: String? = null
)
