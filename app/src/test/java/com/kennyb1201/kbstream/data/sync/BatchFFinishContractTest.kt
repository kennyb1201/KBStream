package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch F (fifth sweep, finish partials): server-scoped profile pulls and the
 * honest socket gate.
 *
 * The fixture tests pin the two rules the server filter is built from against
 * the old client-side filter over the same rows, so a scoped query can never
 * return another profile's rows or drop the active profile's.
 */
class BatchFFinishContractTest {

    @Test
    fun `scoped profile pull matches the old client filter byte for byte`() {
        val keys = listOf(
            "p:profileA:movie::1",
            "p:profileA:episode::1",
            "p:profileB:movie::1",
            "p:profileB:episode::2",
            "p:gone:movie::9",
            "movie::legacy",
            "episode::legacy"
        )
        for (pid in listOf("profileA", "profileB", null)) {
            val oldClient = keys.filter { SyncKeys.matchesProfile(it, pid) }
            val scoped = keys.filter { SyncPullScopes.forProfile(pid).matches(it) }
            assertEquals(
                "scoped pull must equal old client-filtered pull for pid=$pid",
                oldClient,
                scoped
            )
        }
        assertEquals(
            "a sibling profile's rows are not fetched for the active profile",
            listOf("p:profileA:movie::1", "p:profileA:episode::1"),
            keys.filter { SyncPullScopes.forProfile("profileA").matches(it) }
        )
        assertEquals(
            "legacy null profile still reads only unscoped rows",
            listOf("movie::legacy", "episode::legacy"),
            keys.filter { SyncPullScopes.forProfile(null).matches(it) }
        )
    }

    @Test
    fun `scoped prefs pull matches the old client filter byte for byte`() {
        val secretKeys = setOf(
            PrefsPayloadBuilder.KEY_TRAKT_AUTH,
            PrefsPayloadBuilder.KEY_API_KEYS,
            PrefsPayloadBuilder.KEY_PROFILES
        )
        val keys = listOf(
            PrefsPayloadBuilder.KEY_PROFILES,
            "p:profileA:${PrefsPayloadBuilder.KEY_DISPLAY_PREFS}",
            "p:profileA:${PrefsPayloadBuilder.KEY_TRAKT_AUTH}",
            "p:profileA:${PrefsPayloadBuilder.KEY_HOME_ORDER}",
            "p:profileB:${PrefsPayloadBuilder.KEY_DISPLAY_PREFS}",
            "p:profileB:${PrefsPayloadBuilder.KEY_TRAKT_AUTH}",
            "p:profileB:${PrefsPayloadBuilder.KEY_API_KEYS}",
            "p:gone:${PrefsPayloadBuilder.KEY_TRAKT_AUTH}",
            "p:stranger:${PrefsPayloadBuilder.KEY_TRAKT_AUTH}",
            "${PrefsPayloadBuilder.KEY_DISPLAY_PREFS}",
            PrefsPayloadBuilder.KEY_TRAKT_AUTH
        )
        val known = listOf("profileA", "profileB")
        val deleted = listOf("gone")
        for (pid in listOf("profileA", "profileB", null)) {
            val oldClient = keys.filter { key ->
                SyncPullScopes.prefsClientKeeps(key, pid, known, deleted, secretKeys)
            }
            val scope = SyncPullScopes.forPrefs(pid, known, deleted, secretKeys)
            val scoped = keys.filter { scope.matches(it) }
            assertEquals(
                "scoped prefs pull must equal old client-filtered pull for pid=$pid",
                oldClient,
                scoped
            )
        }
        val aScope = SyncPullScopes.forPrefs("profileA", known, deleted, secretKeys)
        assertFalse(
            "a sibling's plain settings must not be downloaded",
            aScope.matches("p:profileB:${PrefsPayloadBuilder.KEY_DISPLAY_PREFS}")
        )
        assertTrue(
            "a sibling's secret is still fetched for its own profile",
            aScope.matches("p:profileB:${PrefsPayloadBuilder.KEY_TRAKT_AUTH}")
        )
        assertFalse(
            "a deleted profile's secret is not fetched",
            aScope.matches("p:gone:${PrefsPayloadBuilder.KEY_TRAKT_AUTH}")
        )
    }

    @Test
    fun `signed-out cold start opens no socket`() {
        assertFalse(SyncRealtimeGate.connectOnStart(signedIn = false, hasSavedRefreshToken = false))
        assertTrue(SyncRealtimeGate.connectOnStart(signedIn = true, hasSavedRefreshToken = false))
        assertTrue(
            "saved token about to restore must still connect before auth events",
            SyncRealtimeGate.connectOnStart(signedIn = false, hasSavedRefreshToken = true)
        )
    }

    @Test
    fun `background pauses realtime only for a signed-in session`() {
        assertTrue(SyncRealtimeGate.pauseForBackground(signedIn = true, foreground = false))
        assertFalse(SyncRealtimeGate.pauseForBackground(signedIn = true, foreground = true))
        assertFalse(SyncRealtimeGate.pauseForBackground(signedIn = false, foreground = false))
    }

    @Test
    fun `the sync source wires server scope and the socket gate`() {
        val sync = read("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        assertFalse(
            "the old comment claiming every pull reads ALL profiles must be gone",
            sync.contains("ALL profiles")
        )
        val scopedLegs = listOf(
            "clearWatchStateForProfile" to "TABLE_HISTORY",
            "clearWatchStateForProfile" to "TABLE_WATCHED",
            "clearPrefsForProfile" to "TABLE_PREFS",
            "pullHistory" to "TABLE_HISTORY",
            "pullWatched" to "TABLE_WATCHED",
            "pullOverrides" to "TABLE_OVERRIDES",
            "pushOverrides" to "TABLE_OVERRIDES",
            "cloudHistoryTombstones" to "TABLE_HISTORY",
            "cloudMarkerTimestamps" to "TABLE_WATCHED"
        )
        scopedLegs.forEach { (leg, table) ->
            val start = sync.indexOf("suspend fun $leg(")
            assertTrue("$leg missing", start >= 0)
            val next = sync.indexOf("\n    private suspend fun ", start + 1)
            val body = if (next > start) sync.substring(start, next) else sync.substring(start)
            assertTrue(
                "$leg ($table) must pass its profile scope to pullRows",
                body.contains(table) && body.contains("SyncPullScopes.forProfile(pid)")
            )
        }
        assertTrue(
            "prefs scopes to the exact profile/secret/blob set",
            sync.contains("SyncPullScopes.forPrefs(pid, known, gone, secretKeys)")
        )
        assertTrue(
            "the socket is gated on session presence",
            sync.contains("SyncRealtimeGate.connectOnStart(isSignedIn(), hasSavedRefreshToken(context))")
        )
        assertTrue(
            "background pauses the socket",
            sync.contains("pauseRealtimeForBackground()") &&
                sync.contains("c.realtime.disconnect()") &&
                sync.contains("c.realtime.removeChannel(sub.channel)")
        )
        assertTrue(
            "realtime is marked true only after a real connect/join",
            sync.contains("ProcessStartTrace.noteRealtime()")
        )
        val app = read("com/kennyb1201/kbstream/MainApplication.kt")
        assertFalse(
            "MainApplication no longer marks realtime before the gate is known",
            app.contains("ProcessStartTrace.noteRealtime()")
        )
    }

    @Test
    fun `signed-in session restore connects before the first auth event`() {
        val sync = read("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        val start = sync.indexOf("private fun startClient(context: Context) {")
        assertTrue("startClient not found", start >= 0)
        val end = sync.indexOf("\n    }\n", start)
        assertTrue("startClient end not found", end > start)
        val body = sync.substring(start, end)
        val gateAt = body.indexOf("SyncRealtimeGate.connectOnStart")
        val connectAt = body.indexOf(".connect()")
        val restoreAt = body.indexOf("restoreSession(context)")
        assertTrue("socket gate missing", gateAt >= 0)
        assertTrue("connect missing", connectAt > gateAt)
        assertTrue(
            "connect is dispatched before restoreSession can raise the first auth event",
            restoreAt > connectAt
        )
    }

    @Test
    fun `a mid-pull profile switch still abandons every pull without advancing`() {
        val sync = read("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        listOf(
            "private suspend fun pullHistory(",
            "private suspend fun pullWatched(",
            "private suspend fun pullOverrides(",
            "private suspend fun pullPrefs("
        ).forEach { marker ->
            val start = sync.indexOf(marker)
            assertTrue("$marker missing", start >= 0)
            val next = sync.indexOf("\n    private suspend fun ", start + marker.length)
            val body = if (next > start) sync.substring(start, next) else sync.substring(start)
            assertTrue(
                "$marker must bail on a profile switch without applying or advancing",
                body.contains("if (currentProfileId() != pid) return false")
            )
        }
    }

    @Test
    fun `every pullRows call is server scoped or on the account-scoped keyring allowlist`() {
        val sync = read("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        val calls = mutableListOf<String>()
        var from = 0
        while (true) {
            val start = sync.indexOf("pullRows(", from)
            if (start < 0) break
            val prefix = sync.substring(maxOf(0, start - 20), start)
            if (!prefix.contains("fun ")) {
                var depth = 0
                var i = start + "pullRows".length
                var inString = false
                while (i < sync.length) {
                    val ch = sync[i]
                    if (inString) {
                        if (ch == '\\') i++ else if (ch == '"') inString = false
                    } else if (ch == '"') {
                        inString = true
                    } else if (ch == '(') {
                        depth++
                    } else if (ch == ')') {
                        depth--
                        if (depth == 0) break
                    }
                    i++
                }
                calls += sync.substring(start, minOf(sync.length, i + 1))
            }
            from = start + 1
        }
        val unscoped = calls.filterNot { it.contains("scope =") || it.contains("SyncPullScopes.") }
        assertTrue("every scoped pull must pass scope=", calls.size >= 12)
        assertEquals(
            "only the account-scoped keyring reads may omit a profile scope",
            2,
            unscoped.size
        )
        unscoped.forEach { call ->
            assertTrue(
                "unscoped pullRows must be a keyring row read: $call",
                call.startsWith("pullRows(TABLE_KEYS, \"pref_key\")")
            )
        }
        assertTrue(
            "clear history/purge prefs/override cloud reads must carry a profile scope",
            calls.count { it.contains("SyncPullScopes.forProfile") } >= 7
        )
    }

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }
}
