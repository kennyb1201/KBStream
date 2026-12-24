package com.kennyb1201.kbstream.ui.player

/**
 * Batch B: one classification table for every live/catch-up/VOD branch.
 *
 * Catch-up recordings from the guide carry a VOD identity even though their
 * parent route is a channel, so they get scrub/resume/chapters/AFR/engine
 * choice. Raw `parentType == "channel"` checks must go through this table.
 */
internal enum class PlayerContentKind {
    LIVE,
    CATCH_UP,
    VOD
}

internal object PlaybackContentKind {
    const val EXTRA_CATCH_UP = "catch_up"

    fun classify(parentType: String?, catchUp: Boolean = false): PlayerContentKind = when {
        catchUp -> PlayerContentKind.CATCH_UP
        parentType.equals("channel", ignoreCase = true) -> PlayerContentKind.LIVE
        else -> PlayerContentKind.VOD
    }

    fun isLive(parentType: String?, catchUp: Boolean = false): Boolean =
        classify(parentType, catchUp) == PlayerContentKind.LIVE

    fun isVod(parentType: String?, catchUp: Boolean = false): Boolean =
        classify(parentType, catchUp) != PlayerContentKind.LIVE
}
