package com.kennyb1201.kbstream.data.notifications

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch F — air reminders (cross-profile + sync).
 *
 * Source-pinned because the worker path needs Android; the pure rules test
 * covers the recency window directly.
 */
class CalendarUpcomingBatchFContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `armed shows are profile addressed and hasAny walks every profile`() {
        val store = source(STORE)
        assertTrue(store.contains("profileId: String? = null"))
        assertTrue(store.contains("ProfileStorage.prefsName(profileId, PREFS_NAME)"))
        assertTrue(store.contains("ProfileManager.profileIds(context)"))
        assertTrue(store.contains("AirReminderStore(context, id).flagged()"))
    }

    @Test
    fun `store syncs armed set with removal tombstones`() {
        val store = source(STORE)
        assertTrue(store.contains("KEY_REMOVED_STAMPS"))
        assertTrue(store.contains("fun encodedForSync(context: Context, profileId: String? = null)"))
        assertTrue(store.contains("fun mergeFromSync("))
        assertTrue(store.contains("bestArm > bestRem"))
        assertTrue(store.contains("PrefsPayloadBuilder.KEY_AIR_REMINDERS"))
        assertTrue(store.contains("SupabaseSync.enqueuePrefs("))
    }

    @Test
    fun `checker covers every profile with captured identity and no 30 show cap`() {
        val checker = source(CHECKER)
        assertTrue(checker.contains("ProfileManager.profileIds(appContext)"))
        assertTrue(checker.contains("for (profileId in profiles)"))
        assertTrue(checker.contains("NewEpisodeStore(appContext, profileId)"))
        assertTrue(checker.contains("profileName = owner?.name"))
        assertTrue(checker.contains("ceiling = owner?.kidsMaxAge"))
        assertFalse("the serial 30-show cap must be gone", checker.contains("MAX_SHOWS_PER_RUN"))
        assertFalse("round rotation must not hide armed shows", checker.contains("roundWindow("))
    }

    @Test
    fun `worker and profile switch re-arm from every profile`() {
        val worker = source(WORKER)
        assertTrue(worker.contains("AirReminderStore.hasAny(context)"))
        assertTrue(worker.contains("getNewEpisodeNotificationsForProfile"))
        val manager = source(PROFILE_MANAGER)
        assertTrue(
            "switching profiles must re-arm without restart or menu visit",
            manager.contains("NewEpisodeWorker\n                .syncScheduleForPrefs(context)")
        )
    }

    @Test
    fun `notification names the owning profile and keeps profile specific ids`() {
        val center = source(NOTIFICATION_CENTER)
        assertTrue(center.contains("profileId: String? = null"))
        assertTrue(center.contains("profileName: String? = null"))
        assertTrue(center.contains("\"\$it · \$showTitle\""))
        assertTrue(center.contains("\"\$it|\$showId\""))
    }

    @Test
    fun `sync payload registers air reminders and re-arms on arrival`() {
        val payload = source(PAYLOAD)
        assertTrue(payload.contains("const val KEY_AIR_REMINDERS = \"air_reminders\""))
        assertTrue(payload.contains("KEY_AIR_REMINDERS to buildAirReminders(context)"))
        assertTrue(payload.contains("PrefsPayloadBuilder.KEY_AIR_REMINDERS ->"))
        assertTrue(payload.contains("AirReminderStore\n            .mergeFromSync(context, entries, profileId)"))
        assertTrue(payload.contains("NewEpisodeWorker.syncScheduleForPrefs(context)"))
        val sync = source(SUPABASE_SYNC)
        assertTrue(sync.contains("key == PrefsPayloadBuilder.KEY_AIR_REMINDERS"))
        val registry = source(SECRET_REGISTRY)
        assertTrue(registry.contains("PrefsPayloadBuilder.KEY_AIR_REMINDERS"))
    }

    @Test
    fun `recency window refuses stale reminders and accepts fresh ones`() {
        val now = 1_700_000_000_000L
        assertTrue(NewEpisodeRules.shouldNotify("S1E1", "S1E2", now - 1_000L, now))
        assertTrue(
            NewEpisodeRules.shouldNotify(
                "S1E1",
                "S1E2",
                now - NewEpisodeRules.RECENCY_WINDOW_MS,
                now
            )
        )
        assertFalse(
            NewEpisodeRules.shouldNotify(
                "S1E1",
                "S1E2",
                now - NewEpisodeRules.RECENCY_WINDOW_MS - 1L,
                now
            )
        )
    }

    private companion object {
        const val STORE = "com/kennyb1201/kbstream/data/notifications/AirReminderStore.kt"
        const val CHECKER = "com/kennyb1201/kbstream/data/notifications/NewEpisodeChecker.kt"
        const val WORKER = "com/kennyb1201/kbstream/work/NewEpisodeWorker.kt"
        const val PROFILE_MANAGER = "com/kennyb1201/kbstream/data/sync/ProfileManager.kt"
        const val NOTIFICATION_CENTER =
            "com/kennyb1201/kbstream/data/notifications/NotificationCenter.kt"
        const val PAYLOAD = "com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"
        const val SUPABASE_SYNC = "com/kennyb1201/kbstream/data/sync/SupabaseSync.kt"
        const val SECRET_REGISTRY =
            "com/kennyb1201/kbstream/data/sync/secret/SyncSecretRegistry.kt"
    }
}
