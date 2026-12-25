package com.kennyb1201.kbstream.data.trackers

/**
 * Account fencing for durable tracker queues (Trackers A2/A3).
 *
 * A queued write names the account that produced it. A replay only runs while
 * that same account is connected; a disconnect drops its entries and reports a
 * count, never a title or id.
 */
object TrackerQueueAccountRules {

    const val DROP_LINE = "queue_dropped"

    fun fenceAllows(entryAccountKey: String, currentAccountKey: String): Boolean =
        entryAccountKey.isBlank() || entryAccountKey == currentAccountKey

    /** Drops entries owned by [droppedAccountKey]; returns the kept list and count. */
    fun <T> dropAccount(
        entries: List<T>,
        droppedAccountKey: String,
        owner: (T) -> String
    ): Pair<List<T>, Int> {
        if (droppedAccountKey.isBlank()) return entries to 0
        val kept = entries.filterNot { owner(it) == droppedAccountKey }
        return kept to (entries.size - kept.size)
    }

    /** Diagnostics text: counts and state only, never titles or ids. */
    fun diagnostics(tracker: String, dropped: Int): String =
        "$tracker $DROP_LINE=$dropped"
}
