package com.kennyb1201.kbstream.ui.home

/**
 * Profile-switch Home rules kept pure so the atomic switch turn, Upcoming
 * progressive states and retry schedule can be tested without Android.
 */
internal enum class UpcomingRailStatus(val traceName: String) {
    IDLE("idle"),
    LOADING("loading"),
    READY("ready"),
    EMPTY("empty"),
    FAILED("failed")
}

/** A stable fingerprint of the caught-up CW rows that can feed Upcoming. */
internal fun upcomingCaughtUpFingerprint(items: List<UpNextItem>): String =
    items.joinToString("|") { item ->
        "${item.parentId ?: item.id}:${item.season ?: -1}:${item.episode ?: -1}:" +
            "${item.airDateIso.orEmpty()}:${item.episodesRemaining ?: -1}"
    }

/** Upcoming seed key is profile + kids ceiling scoped. */
internal fun upcomingSnapshotKind(ceiling: Int?): String =
    "${SnapshotScope.UPCOMING}:ceiling=${ceiling ?: 0}"

/** Bounded retry delays for a failed/blocked Upcoming build. */
internal val UPCOMING_RETRY_DELAYS_MS = longArrayOf(5_000L, 15_000L, 45_000L)

/** TTL re-ask after a completed Upcoming build. */
internal const val UPCOMING_TTL_REFRESH_MS = 60_000L

/** D1 split paste line for a profile switch turn. */
internal fun profileSwitchDiagLine(
    profileId: String?,
    clearAtMs: Long,
    seedMs: Long,
    observerBlockedMs: Long,
    cwPassQueue: Int,
    perRail: Map<String, Long>
): String {
    val rails = perRail.entries.joinToString(",") { (rail, ms) -> "$rail=$ms" }
    return "homeSwitch profile=${profileId ?: "legacy"} " +
        "clearAt=${clearAtMs}ms seedMs=${seedMs}ms " +
        "observerBlocked=${observerBlockedMs}ms cwPassQueue=$cwPassQueue " +
        "firstCorrect=$rails"
}
