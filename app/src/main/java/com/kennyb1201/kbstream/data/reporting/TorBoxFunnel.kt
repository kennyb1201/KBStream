package com.kennyb1201.kbstream.data.reporting

import java.util.concurrent.atomic.AtomicLong

/**
 * The Instant funnel, counted (spec F4, F7).
 *
 * The chip is a per-row fact, and a paste could not answer the question behind
 * "Instant never works for me": was the list thin (few hash rows to look at),
 * was the check thin (the key answered about a handful), or was the account
 * thin (nothing was cached)? The per-fetch lines say the last two; this counts
 * the whole way through, so a Comet list with four hash rows reads as four
 * rows, not as a broken key.
 *
 * Counts are for the process, oldest first, and never include a hash, an id or
 * a key - only numbers. [line] answers null until something has been counted,
 * so a report with no TorBox traffic stays silent.
 */
internal object TorBoxFunnel {

    private val rows = AtomicLong()
    private val distinct = AtomicLong()
    private val checked = AtomicLong()
    private val cached = AtomicLong()
    private val resolved = AtomicLong()
    private val played = AtomicLong()

    /** Source rows that carried an infohash. */
    fun seenRows(count: Int) {
        if (count > 0) rows.addAndGet(count.toLong())
    }

    /** Hashes after normalization and de-duplication. */
    fun seenDistinct(count: Int) {
        if (count > 0) distinct.addAndGet(count.toLong())
    }

    /** Hashes a `checkcached` batch actually asked about. */
    fun checked(count: Int) {
        if (count > 0) checked.addAndGet(count.toLong())
    }

    /** Hashes TorBox answered "cached" for. */
    fun cached(count: Int) {
        if (count > 0) cached.addAndGet(count.toLong())
    }

    /** A row a resolve got a torrent (and a file) for. */
    fun resolved() {
        resolved.incrementAndGet()
    }

    /** A row a resolve handed the player a link for. */
    fun played() {
        played.incrementAndGet()
    }

    /** `rows=… distinct=… checked=… cached=… resolved=… played=…`, or null. */
    fun line(): String? {
        val seenRows = rows.get()
        if (seenRows == 0L) return null
        return "rows=$seenRows distinct=${distinct.get()} checked=${checked.get()} " +
            "cached=${cached.get()} resolved=${resolved.get()} played=${played.get()}"
    }

    /** Clears every counter (tests). */
    fun reset() {
        rows.set(0)
        distinct.set(0)
        checked.set(0)
        cached.set(0)
        resolved.set(0)
        played.set(0)
    }
}
