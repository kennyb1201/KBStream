package com.kennyb1201.kbstream.data.wear

import android.content.Context
import com.kennyb1201.kbstream.data.widget.CwWidgetRow
import com.kennyb1201.kbstream.data.widget.CwWidgetStore

/**
 * Wear companion transports (Batch Wear) on the existing [WearCompanionState]
 * payload. No second sync protocol and no new account: the watch receives the
 * same active-profile slice the phone widget and media service already read.
 *
 * The class names keep the Wearable API vocabulary (`DataClient` for the tile
 * snapshot, `MessageClient` for the open-title request) while staying plain
 * Android code so the phone/TV build has no Wear module dependency.
 */
class WearDataClient(private val context: Context) {

    fun snapshot(activeProfileId: String? = null): WearCompanionState {
        val state = CwWidgetStore.read(context, activeProfileId)
        return WearCompanionRules.fromRows(state.profileId, activeProfileId ?: state.profileId, state.rows)
    }

    internal fun publish(profileId: String?, activeProfileId: String?, rows: List<CwWidgetRow>): WearCompanionState =
        WearCompanionRules.fromRows(profileId, activeProfileId, rows)
}

class WearMessageClient(private val context: Context) {

    /** The watch asked to open this title on the phone; return its active-profile row. */
    fun openTitle(parentId: String, parentType: String, activeProfileId: String? = null): WearCompanionRow? {
        val state = WearDataClient(context).snapshot(activeProfileId)
        return state.rows.firstOrNull { it.parentId == parentId && it.parentType == parentType }
    }
}
