package com.kennyb1201.kbstream.data.notifications

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.SupabaseSync
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import org.json.JSONObject

/**
 * Shows the viewer explicitly asked to be reminded about, per profile.
 *
 * The new-episode check already follows the shows a profile *watches* — that
 * set is inferred from continue-watching and the watched-status cache, so it
 * only covers something already in progress. This is the other half: a show the
 * viewer flags by hand ("Remind me when it airs") before they have started it,
 * so an upcoming premiere can be announced on the day it airs even though no
 * episode is in progress.
 *
 * Batch F: the armed set is profile-addressed (a background round can read and
 * write a profile other than the active one), follows the account with
 * per-show timestamps and removal tombstones so a disarm stays disarmed on the
 * other devices, and reports [hasAny] across every profile on the device.
 */
internal class AirReminderStore(
    context: Context,
    private val profileId: String? = null
) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        if (profileId.isNullOrBlank()) {
            Prefs.file(appContext, ProfileStorage.prefsName(appContext, PREFS_NAME))
        } else {
            Prefs.file(appContext, ProfileStorage.prefsName(profileId, PREFS_NAME))
        }

    /** Every show this profile has flagged, as stored ids. */
    fun flagged(): Set<String> =
        prefs.getStringSet(KEY_FLAGGED, emptySet()).orEmpty().toSet()

    /**
     * Round 2 C2: membership without copying the stored StringSet. The old
     * `showId in flagged()` copied the whole set on every card composition.
     */
    fun isFlagged(showId: String): Boolean =
        prefs.getStringSet(KEY_FLAGGED, emptySet())?.contains(showId) == true

    /** Sets the flag to [flagged]; returns nothing — read [isFlagged] back. */
    fun setFlagged(showId: String, flagged: Boolean) {
        if (showId.isBlank()) return
        val now = System.currentTimeMillis()
        val updated = flagged().toMutableSet()
        if (flagged) updated.add(showId) else updated.remove(showId)
        val armed = armedStamps().toMutableMap()
        val removed = removedStamps().toMutableMap()
        if (flagged) {
            armed[showId] = now
            removed.remove(showId)
        } else {
            armed.remove(showId)
            removed[showId] = now
        }
        prefs.edit()
            .putStringSet(KEY_FLAGGED, updated)
            .putString(KEY_ARMED_STAMPS, encodeStamps(armed))
            .putString(KEY_REMOVED_STAMPS, encodeStamps(removed))
            .apply()
        publishToAccount()
    }

    /** Flips the flag and returns the new state, so a menu can label itself. */
    fun toggle(showId: String): Boolean {
        val nowFlagged = !isFlagged(showId)
        setFlagged(showId, nowFlagged)
        return nowFlagged
    }

    private fun armedStamps(): Map<String, Long> = decodeStamps(
        prefs.getString(KEY_ARMED_STAMPS, null)
    )

    private fun removedStamps(): Map<String, Long> = decodeStamps(
        prefs.getString(KEY_REMOVED_STAMPS, null)
    )

    /**
     * Queues this profile's armed set and tombstones for the account so the
     * other devices follow without waiting for the next full sync.
     */
    private fun publishToAccount() {
        val ownerId = profileId ?: ProfileManager.resolveActiveId(appContext)
        runCatching {
            SupabaseSync.enqueuePrefs(
                appContext,
                PrefsPayloadBuilder.KEY_AIR_REMINDERS,
                PrefsPayloadBuilder.buildAirReminders(appContext, profileId),
                ownerId
            )
        }.onFailure {
            Log.w(TAG, "could not queue air reminders for sync: ${it.message}")
        }
    }

    companion object {
        private const val TAG = "AIR_REMINDERS"

        /** Shared with [NewEpisodeStore]; one notifications store per profile. */
        private const val PREFS_NAME = "kbstream_notifications"
        private const val KEY_FLAGGED = "air_reminders"
        private const val KEY_ARMED_STAMPS = "air_reminder_armed_at"
        private const val KEY_REMOVED_STAMPS = "air_reminder_removed_at"

        /**
         * True when ANY profile on this device has at least one show flagged.
         * The scheduled round walks every profile, so switching to a profile
         * with nothing armed must not cancel another profile's reminders.
         */
        fun hasAny(context: Context): Boolean {
            val ids = runCatching { ProfileManager.profileIds(context) }
                .getOrDefault(emptyList())
            if (ids.isEmpty()) return AirReminderStore(context).flagged().isNotEmpty()
            return ids.any { id -> AirReminderStore(context, id).flagged().isNotEmpty() }
        }

        /**
         * The profile's armed set and removal tombstones, or null when this
         * profile has never armed or disarmed a reminder. Null tells the bulk
         * push to skip the row instead of publishing an empty set.
         */
        fun encodedForSync(context: Context, profileId: String? = null): String? {
            val store =
                if (profileId.isNullOrBlank()) AirReminderStore(context)
                else AirReminderStore(context, profileId)
            val flagged = store.flagged()
            val removed = store.removedStamps()
            if (flagged.isEmpty() && removed.isEmpty()) return null
            val armedStamps = store.armedStamps()
            val armed = JSONObject()
            flagged.sorted().forEach { id ->
                armed.put(id, armedStamps[id] ?: 0L)
            }
            val tombstones = JSONObject()
            removed.toSortedMap().forEach { (id, at) -> tombstones.put(id, at) }
            return JSONObject()
                .put("armed", armed)
                .put("removed", tombstones)
                .toString()
        }

        /**
         * Merges an account copy into a profile's local set. Every show is
         * resolved by its newest arm/disarm timestamp (a removal wins a tie),
         * so a stale arm cannot undo a newer disarm and a disarm propagates as
         * a tombstone that stays disarmed. Returns how many flags changed.
         */
        fun mergeFromSync(
            context: Context,
            encoded: String,
            profileId: String? = null
        ): Int {
            if (encoded.isBlank()) return 0
            val incoming = runCatching { JSONObject(encoded) }.getOrNull() ?: return 0
            val store =
                if (profileId.isNullOrBlank()) AirReminderStore(context)
                else AirReminderStore(context, profileId)
            val flagged = store.flagged().toMutableSet()
            val localArmed = store.armedStamps().toMutableMap()
            val localRemoved = store.removedStamps().toMutableMap()
            val incomingArmed = readStamps(incoming.optJSONObject("armed"))
            val incomingRemoved = readStamps(incoming.optJSONObject("removed"))

            var changes = 0
            val ids = (localArmed.keys + localRemoved.keys +
                incomingArmed.keys + incomingRemoved.keys).toSet()
            ids.forEach { id ->
                val localArmAt = localArmed[id] ?: if (id in flagged) 0L else null
                val localRemAt = localRemoved[id]
                val remoteArmAt = incomingArmed[id]
                val remoteRemAt = incomingRemoved[id]
                val bestArm = listOfNotNull(localArmAt, remoteArmAt).maxOrNull()
                val bestRem = listOfNotNull(localRemAt, remoteRemAt).maxOrNull()
                val shouldArm = bestArm != null && (bestRem == null || bestArm > bestRem)
                val shouldRemove = bestRem != null && !shouldArm

                if (remoteArmAt != null && (localArmAt == null || remoteArmAt > localArmAt)) {
                    localArmed[id] = remoteArmAt
                }
                if (remoteRemAt != null && (localRemAt == null || remoteRemAt > localRemAt)) {
                    localRemoved[id] = remoteRemAt
                }
                if (shouldArm && flagged.add(id)) changes++
                if (shouldRemove && flagged.remove(id)) changes++
            }

            if (changes > 0 || localArmed.isNotEmpty() || localRemoved.isNotEmpty()) {
                store.prefs.edit()
                    .putStringSet(KEY_FLAGGED, flagged)
                    .putString(KEY_ARMED_STAMPS, encodeStamps(localArmed))
                    .putString(KEY_REMOVED_STAMPS, encodeStamps(localRemoved))
                    .apply()
            }
            return changes
        }

        private fun encodeStamps(stamps: Map<String, Long>): String {
            val obj = JSONObject()
            stamps.toSortedMap().forEach { (id, at) -> obj.put(id, at) }
            return obj.toString()
        }

        private fun readStamps(obj: JSONObject?): Map<String, Long> {
            if (obj == null) return emptyMap()
            val out = mutableMapOf<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                out[key] = obj.optLong(key, 0L)
            }
            return out
        }

        private fun decodeStamps(raw: String?): Map<String, Long> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching { readStamps(JSONObject(raw)) }.getOrDefault(emptyMap())
        }
    }
}
