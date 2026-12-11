package com.kennyb1201.kbstream.data.sync

import android.content.Context
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * The stamp a bulk-pushed blob carries, and whether this device has anything to
 * say about it at all (release blocker spec 2026-12-11, F2).
 *
 * Three blobs used to be built with `updatedAt = System.currentTimeMillis()` and
 * pushed on EVERY bulk push (sign-in, Sync now, full resync) with no gate:
 * My List/dismissals/badge pack. A fresh device therefore published an EMPTY
 * library over the account's, resurrected dismissals a sibling had made, and
 * adopted any badge pack that differed. Two rules fix it, and both are pure so
 * they can be tested on the JVM:
 *
 *  - **The stamp is the last LOCAL edit**, never build time. A blob nobody
 *    touched on this device therefore never looks newer than the sibling's.
 *  - **A blob is published only if it was edited here**, so a device that never
 *    made a list or thumbed a dismissal publishes nothing for it.
 *
 * A blob this device ADOPTED from the account is not an edit: it is recorded
 * separately ([StampState.adoptedMs]) so an older copy cannot overwrite it and
 * so adoption alone never turns into a publish.
 */
/**
 * Where each bulk-pushed blob's [StampState] lives on this device.
 *
 * The stamp rides in the SAME store as the blob it describes, under a
 * `*_local_edit_at` / `*_adopted_at` pair, so it is profile-scoped by the store
 * name exactly as the blob is - no new file, no second scoping rule.
 */
internal object SyncEditStamps {

    const val LIBRARY = "library"
    const val LIBRARY_LISTS = "library_lists"
    const val DISMISSALS = "dismissals"
    const val BADGE_PACK = "badge_pack"

    private const val STORE_LIBRARY = "kbstream_library"
    private const val STORE_DISMISSALS = "continue_watching_dismissals"
    private const val STORE_BADGES = "kbstream_stream_badges"

    private fun storeName(blob: String): String = when (blob) {
        LIBRARY, LIBRARY_LISTS -> STORE_LIBRARY
        DISMISSALS -> STORE_DISMISSALS
        BADGE_PACK -> STORE_BADGES
        else -> STORE_LIBRARY
    }

    private fun editKey(blob: String): String = "sync_edit_${blob}_at"
    private fun adoptedKey(blob: String): String = "sync_adopted_${blob}_at"

    private fun prefs(context: Context, blob: String) =
        Prefs.file(
            context,
            ProfileStorage.prefsName(context, storeName(blob))
        )

    /** The blob's stamp state for the ACTIVE profile. */
    fun state(context: Context, blob: String): StampState {
        val prefs = prefs(context, blob)
        return StampState(
            editMs = prefs.getLong(editKey(blob), 0L),
            adoptedMs = prefs.getLong(adoptedKey(blob), 0L)
        )
    }

    /** Records a local edit of [blob] at [nowMs] (default: now). */
    fun markEdited(context: Context, blob: String, nowMs: Long = System.currentTimeMillis()) {
        val prefs = prefs(context, blob)
        val current = StampState(
            editMs = prefs.getLong(editKey(blob), 0L),
            adoptedMs = prefs.getLong(adoptedKey(blob), 0L)
        )
        prefs.edit()
            .putLong(editKey(blob), SyncEditStampRules.afterEdit(current, nowMs).editMs)
            .apply()
    }

    /** True when this device has an edit of [blob] to publish. */
    fun shouldPublish(context: Context, blob: String): Boolean =
        SyncEditStampRules.shouldPublish(state(context, blob))

    /** The `updatedAt` the published [blob] must carry. */
    fun publishStamp(context: Context, blob: String): Long =
        SyncEditStampRules.stampFor(state(context, blob))

    /** Whether an incoming [incomingMs] may replace the local [blob]. */
    fun shouldAdopt(context: Context, blob: String, incomingMs: Long?): Boolean =
        SyncEditStampRules.shouldAdopt(state(context, blob), incomingMs)

    /** Records that this device adopted [blob] stamped [incomingMs]. */
    fun markAdopted(context: Context, blob: String, incomingMs: Long?) {
        if (incomingMs == null || incomingMs <= 0L) return
        val prefs = prefs(context, blob)
        val current = StampState(
            editMs = prefs.getLong(editKey(blob), 0L),
            adoptedMs = prefs.getLong(adoptedKey(blob), 0L)
        )
        prefs.edit()
            .putLong(
                adoptedKey(blob),
                SyncEditStampRules.afterAdopt(current, incomingMs).adoptedMs
            )
            .apply()
    }

    /**
     * Drops every stamp for the ACTIVE profile. Called by the sign-out purge and
     * the full-resync reset: the stamps describe rows that are going away, and a
     * surviving "edited" marker would make the next account publish this one's
     * silence as an edit.
     */
    fun clear(context: Context) {
        listOf(LIBRARY, LIBRARY_LISTS, DISMISSALS, BADGE_PACK).forEach { blob ->
            val prefs = prefs(context, blob)
            prefs.edit()
                .remove(editKey(blob))
                .remove(adoptedKey(blob))
                .apply()
        }
    }
}
