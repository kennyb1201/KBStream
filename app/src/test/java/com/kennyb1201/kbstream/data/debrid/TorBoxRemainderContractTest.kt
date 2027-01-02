package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C3 remainder: create-unknown recheck is bounded and fail-closed, owned warm
 * stays separate from create-warm, and a mid-resolve profile switch cannot
 * re-file the memo/link under the incoming profile.
 */
class TorBoxRemainderContractTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun squash(text: String): String = text.replace(Regex("\\s+"), " ")

    @Test
    fun `create unknown recheck hydrates once under a bounded ceiling and stays unknown on miss`() {
        val client = squash(source("com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt"))
        val resolve = squash(source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"))
        assertTrue(
            "Unknown create rechecks with the captured profile/key",
            client.contains("result is TorBoxWriteResult.Unknown") &&
                client.contains("TorBoxResolve.hydrateExistingTorrent( context, expectedHash, identity.profileId, apiKey )") &&
                client.contains("existingName = found.displayName()") &&
                client.contains("TorBoxWriteResult.Unknown")
        )
        assertTrue(
            "a recheck miss never becomes Ok or ALREADY_PRESENT",
            client.contains("if (found != null) {") &&
                client.contains("} else { TorBoxWriteResult.Unknown }")
        )
        assertTrue(
            "hydrate has a hard timeout around the bounded account walk",
            resolve.contains("withTimeoutOrNull(HYDRATE_BUDGET_MS)") &&
                resolve.contains("LOOKUP_MAX_PAGES") &&
                resolve.contains("LOOKUP_BUDGET_MS") &&
                resolve.contains("page < LOOKUP_MAX_PAGES")
        )
        assertTrue(
            "web unknown rechecks under identity and stays fail-closed",
            client.contains("suspend fun recheckWebPresence(") &&
                client.contains("identity != null && (!identity.matchesKey(context) || !identity.matchesProfile(context))")
        )
        val magnet = squash(source("com/kennyb1201/kbstream/ui/settings/TorBoxAddMagnetDialog.kt"))
        assertTrue(
            "the add dialog rechecks with the captured identity",
            magnet.contains("TorBoxClient.recheckTorrentPresence( context, hash, identity )") &&
                magnet.contains("TorBoxClient.recheckTorrentPresence(context, fileHash, identity)")
        )
    }

    @Test
    fun `resolve pins profile and key across network and memo writes`() {
        val resolve = squash(source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"))
        assertTrue(
            "prepare captures profile and key before the cloud/hash work",
            resolve.contains("val resolveProfile = ProfileStorage.activeProfileId(context)") &&
                resolve.contains("val resolveApiKey = AppPreferences.getTorboxApiKey(context)")
        )
        assertTrue(
            "the flight and remembered-link lookup use the captured values",
            resolve.contains("flightKey(context, hash, stream.fileIdx, request, resolveProfile, resolveApiKey)") &&
                resolve.contains("rememberedLink( context, hash, stream.fileIdx, request, resolveProfile, resolveApiKey )") &&
                resolve.contains("resolveHash( context, stream, hash, request, premint, approvedCreate, resolveProfile, resolveApiKey )")
        )
        assertTrue(
            "memo/link writers take profileId and apiKey",
            resolve.contains("private fun memoEntry( context: Context, apiKey: String, hash: String, profileId: String?") &&
                resolve.contains("private fun rememberTorrent( context: Context, apiKey: String, hash: String, torrent: Torrent, profileId: String?") &&
                resolve.contains("private fun rememberLink( context: Context, hash: String, fileIdx: Int?, url: String, premint: Boolean") &&
                resolve.contains("profileId = profileId, apiKey = apiKey") &&
                resolve.contains("torrent, profileId)")
        )
        val client = squash(source("com/kennyb1201/kbstream/data/debrid/TorBoxClient.kt"))
        assertTrue(
            "post-create hydration is pinned to the create identity and key",
            client.contains("TorBoxResolve.rememberCreatedTorrent( context, expectedHash, hydrateId, identity.profileId, apiKey )") &&
                client.contains("TorBoxResolve.hydrateExistingTorrent( context, expectedHash, identity.profileId, apiKey )")
        )
    }

    @Test
    fun `owned warm stays read-only while create-warm needs the setting`() {
        val resolve = squash(source("com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"))
        val preparer = squash(source("com/kennyb1201/kbstream/data/debrid/TorBoxPreparer.kt"))
        assertTrue(
            "owned warm is a distinct read-only predicate",
            resolve.contains("internal fun canWarm(context: Context, stream: Stream): Boolean") &&
                resolve.contains("internal fun isOwned(context: Context, stream: Stream): Boolean") &&
                resolve.contains("if (AppPreferences.getTorboxResolveCreate(context)) return true return isOwned(context, stream)")
        )
        assertFalse(
            "preparer no longer refuses every warm when the create setting is off",
            preparer.contains("getTorboxResolveCreate(context) ) return 0") ||
                preparer.contains("getTorboxResolveCreate(context) ) return null")
        )
        assertTrue(
            "preparers filter through canWarm",
            preparer.contains(".filter { TorBoxResolve.canWarm(context, it) }") &&
                preparer.contains(".firstOrNull { TorBoxResolve.canWarm(context, it) }")
        )
        assertTrue(
            "prepareInBackground and premint use canWarm",
            resolve.contains("suspend fun premint(") &&
                resolve.contains("if (isKidsProfile(context)) return null if (!canWarm(context, stream)) return null") &&
                resolve.contains("suspend fun prepareInBackground( context: Context, stream: Stream, request: TorBoxRequest? ): Stream? { if (!canWarm(context, stream)) return null")
        )
    }

    @Test
    fun `unknown create in the add-offer screens rechecks and stays closed on null`() {
        listOf(
            "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt"
        ).forEach { path ->
            val screen = squash(source(path))
            assertTrue(
                "$path handles Unknown explicitly",
                screen.contains("TorBoxWriteResult.Unknown -> {") &&
                    screen.contains("TorBoxClient.recheckTorrentPresence( context, offer.stream.infoHash.orEmpty(), identity ) != null") &&
                    screen.contains("write.code == \"ALREADY_PRESENT\"")
            )
        }
    }

    @Test
    fun `unconfirmed torrent rows have a safe display name fallback`() {
        val torrent = TorBoxResolve.Torrent(
            id = 9L,
            files = listOf(TorBoxResolve.TorrentFile(1, "Episode.mkv", 42L))
        )
        assertEquals("Episode.mkv", torrent.displayName())
    }
}
