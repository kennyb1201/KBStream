package com.kennyb1201.kbstream.data.iptv

/**
 * How the guide's entry read is split so the first screenful can paint before
 * the rest is asked for (spec 2026-12-09, F1: "interactive first paint with
 * viewport rows, remainder behind").
 *
 * The reported problem: one entry read every requested channel and published
 * only when the LAST of them answered, so the first rows sat behind the slowest
 * channel's query and resolve. The 18:02 paste on the main profile is that
 * number - `guide.entry=7.7s` with `query=3.5s` and `grid=2.6s` - while the
 * channels above the fold had their programs in hand seconds earlier. The entry
 * budget the spec asks for is well under a second to interactive, and a row
 * cannot be interactive before it has programs.
 *
 * The split is deliberately a PREFIX, not a sample: the grid asks for the rows
 * it draws in drawing order, so the first [HEAD_CHANNELS] of a request are the
 * rows the viewer is looking at. Both halves keep the order they came in, and
 * together they are exactly the input - no channel is dropped, none is read
 * twice, and a request that is already short enough is a single chunk.
 *
 * Eight is about one screenful of rows on a television at the guide's row
 * height, and it keeps the head read's own fixed costs (the match table, one
 * window query) small enough that it answers fast. It is a constant rather than
 * a computed number because the request itself carries no viewport size, and a
 * bigger head would put the paint back behind a slow channel.
 */
internal object GuideEntryFirstPaint {

    /** How many of an entry request's channels are read and published first. */
    const val HEAD_CHANNELS = 8

    /**
     * Splits [channelIds] into the head to publish first and the rest behind it.
     *
     * [head] is clamped: zero or negative still reads (and publishes) at least
     * one channel, because a head that publishes nothing would leave the entry
     * waiting on the tail exactly as before, and more than the list simply means
     * one chunk. An empty request is empty on both sides.
     */
    fun split(
        channelIds: List<String>,
        head: Int = HEAD_CHANNELS
    ): Pair<List<String>, List<String>> {
        if (channelIds.isEmpty()) return emptyList<String>() to emptyList()
        val size = head.coerceIn(1, channelIds.size)
        return channelIds.take(size) to channelIds.drop(size)
    }
}
