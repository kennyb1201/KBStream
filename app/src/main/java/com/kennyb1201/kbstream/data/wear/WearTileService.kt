package com.kennyb1201.kbstream.data.wear

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.kennyb1201.kbstream.data.widget.CwWidgetStore

/**
 * Wear Tile provider (fifth sweep remainders, Batch Wear).
 *
 * The phone already writes the active profile's Continue Watching snapshot in
 * [CwWidgetStore]. This service reads that same snapshot and projects it
 * through [WearCompanionRules] so the watch never gets a second sync protocol
 * or another profile's rows. Profile switch changes the active store file and
 * the next tile render follows it; signed out / no CW is a neutral empty tile.
 */
class WearTileService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching { currentTileState() }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    internal fun currentTileState(): WearCompanionState {
        val snapshot = CwWidgetStore.read(applicationContext)
        return WearCompanionRules.fromRows(
            profileId = snapshot.profileId,
            activeProfileId = snapshot.profileId,
            rows = snapshot.rows
        )
    }
}
