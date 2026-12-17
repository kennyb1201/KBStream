package com.kennyb1201.kbstream.data.update

/**
 * What a launch should do about the post-update "KBStream updated" popup.
 *
 * Pure, so every branch of the table is a test rather than a reading of a
 * composable. The comparison is against the running versionCode, which catches
 * updates by any route (in-app updater, Play, sideload) rather than only the
 * in-app handoff that writes the pending-install marker.
 */
internal object PostUpdatePopupRules {

    /** The decision word is also the diagnostics paste's `decision=` value. */
    enum class Decision(val diagnosticWord: String) {
        SHOW("show"),
        SEED("seed"),
        NONE("none"),
        DOWNGRADE("downgrade")
    }

    /**
     * Rules, in order:
     *
     *  1. A pending popup for the running build still needs its answer (a crash
     *     or an unanswered request from an earlier launch).
     *  2. A fresh install (no last-seen value and install time == update time)
     *     seeds silently.
     *  3. A first build carrying this feature seeds silently unless the
     *     in-app pending-install marker proves the build just landed.
     *  4. Otherwise, a newer running code than last-seen shows the popup.
     *  5. The same code is quiet; a lower code is a downgrade and follows down.
     */
    fun decide(
        lastSeen: Long,
        pendingPopup: Long,
        current: Long,
        firstInstallTime: Long,
        lastUpdateTime: Long,
        pendingInstallCode: Long
    ): Decision = when {
        current <= 0L -> Decision.NONE
        pendingPopup > 0L && pendingPopup == current -> Decision.SHOW
        lastSeen == 0L && firstInstallTime == lastUpdateTime -> Decision.SEED
        lastSeen == 0L && pendingInstallCode == current -> Decision.SHOW
        lastSeen == 0L -> Decision.SEED
        current > lastSeen -> Decision.SHOW
        current == lastSeen -> Decision.NONE
        else -> Decision.DOWNGRADE
    }
}
