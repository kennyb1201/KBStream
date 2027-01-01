package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KBStream CW profile isolation (2026-12-29 field report).
 *
 * Completeness within a profile, isolation across profiles. These pins hold the
 * wiring that keeps tracker legs, arrivals, seed/snapshot writes and connect
 * grants bound to the profile that started them, even after a switch.
 */
class CwProfileIsolationContractTest {

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun count(haystack: String, needle: String): Int {
        var index = haystack.indexOf(needle)
        var found = 0
        while (index >= 0) {
            found++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return found
    }

    private val vm by lazy {
        source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    }
    private val arrivals by lazy {
        source("com/kennyb1201/kbstream/ui/home/ContinueWatchingArrivals.kt")
    }
    private val diagnostics by lazy {
        source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
    }

    // ── Batch A1: every leg and loader resolves the pass profile ────────────

    @Test
    fun `tracker legs and all four loaders take the pass profile and bind it`() {
        assertTrue(
            vm.contains(
                "private suspend fun runTrackerUpNextLegs(\n" +
                    "        arrivals: ContinueWatchingArrivals,\n" +
                    "        passProfileId: String?,\n" +
                    "        requestVersion: Long\n" +
                    "    )"
            )
        )
        assertTrue(
            "the pass hands its own profile and request version to the tracker legs",
            vm.contains("runTrackerUpNextLegs(arrivals, passProfileId, requestVersion)")
        )
        assertTrue(
            "the legs are bound to the pass profile",
            vm.contains("ProfileBinding.withProfile(passProfileId)")
        )
        listOf(
            "loadSimklUpNextItems(",
            "loadMdbListUpNextItems(",
            "loadMdbListNextEpisodeUpNextItems(",
            "loadTraktUpNextItems(",
            "loadTraktNextEpisodeUpNextItems(",
            "loadBingeCatUpNextItems(",
            "loadAnimeUpNextItems(",
            "loadKitsuNextUpItems("
        ).forEach { head ->
            val at = vm.indexOf("private suspend fun $head")
            assertTrue("loader missing: $head", at >= 0)
            val header = vm.substring(at, (at + 260).coerceAtMost(vm.length))
            assertTrue("$head must take passProfileId", header.contains("passProfileId"))
        }
        listOf(
            "private suspend fun loadSimklUpNextItems(\n        passProfileId: String?,",
            "private suspend fun loadMdbListUpNextItems(\n        passProfileId: String?",
            "private suspend fun loadMdbListNextEpisodeUpNextItems(\n        passProfileId: String?",
            "private suspend fun loadTraktUpNextItems(\n        passProfileId: String?",
            "private suspend fun loadTraktNextEpisodeUpNextItems(\n        passProfileId: String?",
            "private suspend fun loadBingeCatUpNextItems(\n        passProfileId: String?",
            "private suspend fun loadAnimeUpNextItems(\n        passProfileId: String?"
        ).forEach { declaration ->
            assertTrue("missing pass-bound loader: $declaration", vm.contains(declaration))
        }
        assertTrue(
            "loaders wrap their gates, token reads and network work in the binding",
            vm.contains("ProfileBinding.withProfile(passProfileId) {")
        )
        assertTrue(vm.contains("fun passStillCurrent(): Boolean ="))
        assertTrue(
            "the two-half legs recheck against the pass profile before their second half",
            count(vm, "if (!passStillCurrent()) return@withProfile") >= 4
        )
    }

    @Test
    fun `two-part legs recheck the bound pass profile before the next-episode half`() {
        val start = vm.indexOf("private suspend fun runTrackerUpNextLegs(")
        val end = vm.indexOf("private suspend fun loadSimklUpNextItems(", start)
        assertTrue("runTrackerUpNextLegs missing", start >= 0 && end > start)
        val legs = vm.substring(start, end)
        assertTrue(
            "the currentness check compares the request version AND the live profile",
            vm.contains("requestVersion == upNextRequestVersion && activeCwProfileId() == passProfileId")
        )
        assertTrue(legs.contains("if (paused == null) return@withProfile"))
        assertTrue(legs.contains("if (!passStillCurrent()) return@withProfile"))
    }

    // ── Batch A2: arrivals reject foreign legs and count diagnostics ────────

    @Test
    fun `arrival merge rejects mismatched legs and stale passes with named diagnostics`() {
        assertTrue(arrivals.contains("private val passProfileId: String? = null"))
        assertTrue(arrivals.contains("private val currentPassProfileId: () -> String? = { passProfileId }"))
        assertTrue(arrivals.contains("private val isPassCurrent: () -> Boolean = { true }"))
        assertTrue(arrivals.contains("if (legProfileId != passProfileId) return \"leg-profile-mismatch\""))
        assertTrue(arrivals.contains("if (!isPassCurrent()) return \"stale-pass\""))
        assertTrue(arrivals.contains("if (currentPassProfileId() != passProfileId) return \"pass-profile-inactive\""))
        assertTrue(arrivals.contains("fun rejectedArrivals(): Int = rejectedArrivalCount"))
        assertTrue(arrivals.contains("fun rejectedArrivalsLine(): String ="))
        assertTrue(arrivals.contains("cwFeedRejected feed="))
        assertTrue(arrivals.contains("leg=\${legProfileId ?: \"legacy\"}"))
        assertTrue(arrivals.contains("pass=\${passProfileId ?: \"legacy\"}"))
        assertTrue(arrivals.contains("active=\${currentPassProfileId() ?: \"legacy\"}"))
        assertTrue(arrivals.contains("rejected=\$rejectedArrivalCount"))
        assertTrue(
            "rejection happens before the slot mutation and again before the seed write",
            count(arrivals, "rejectionReason(legProfileId)?.let") >= 5
        )
        assertTrue(
            "Home hands the arrivals its pass profile, live profile and request gate",
            vm.contains("passProfileId = passProfileId,") &&
                vm.contains("currentPassProfileId = { activeCwProfileId() },") &&
                vm.contains("isPassCurrent = { requestVersion == upNextRequestVersion }")
        )
        assertTrue(
            "rejected arrivals reach the paste through the CW compose trace",
            vm.contains("trace = { line ->") &&
                vm.contains("arrivals.rejectedArrivalsLine()") &&
                vm.contains("CwComposeTrace.note(") &&
                diagnostics.contains("CwComposeTrace.lines().forEach")
        )
    }

    // ── Batch A3: seed and snapshot writes recheck at write time ────────────

    @Test
    fun `seed writes verify the active profile, owner and latest request at write time`() {
        val start = vm.indexOf("saveFeed = { feed, cards ->")
        val end = vm.indexOf("nowMs = {", start)
        assertTrue("saveFeed hook missing", start >= 0 && end > start)
        val saveFeed = vm.substring(start, end)
        assertTrue(saveFeed.contains("activeCwProfileId() == passProfileId"))
        assertTrue(saveFeed.contains("upNextTrackerProfileId == passProfileId"))
        assertTrue(saveFeed.contains("isLatestUpNextRequest(requestVersion)"))
        assertTrue(saveFeed.contains("TrackerUpNextSeed.save("))
        assertTrue(saveFeed.contains("seedProfile"))
    }

    @Test
    fun `settled and own-write snapshot saves verify profile ownership before disk`() {
        val persist = vm.substring(
            vm.indexOf("private suspend fun persistCwCardSnapshot("),
            vm.indexOf("private fun persistCurrentCwCardSnapshot(")
        )
        assertTrue(persist.contains("if (activeCwProfileId() != pid) return"))
        assertTrue(persist.contains("if (upNextTrackerProfileId != pid) return"))
        assertTrue(persist.contains("cwSnapshotWriteMutex.withLock"))
        assertTrue(persist.contains("if (activeCwProfileId() != pid) return@withLock"))
        assertTrue(persist.contains("if (upNextTrackerProfileId != pid) return@withLock"))
        val settled = vm.substring(
            vm.indexOf("passProfileId == activeCwProfileId() &&"),
            vm.indexOf("persistCwCardSnapshot(passProfileId, _upNext.value)") + 60
        )
        assertTrue(settled.contains("isLatestUpNextRequest(requestVersion)"))
        assertTrue(settled.contains("persistCwCardSnapshot(passProfileId, _upNext.value)"))
    }

    // ── Batch A4: switch cancels/retires in-flight tracker legs ─────────────

    @Test
    fun `a profile switch cancels the outgoing tracker legs after invalidating the pass`() {
        val switch = vm.substring(
            vm.indexOf("private fun beginProfileSwitchTurn("),
            vm.indexOf("private fun onKidsCeilingChanged(")
        )
        val invalidateAt = switch.indexOf("invalidateUpNextRequestsNow()")
        val cancelAt = switch.indexOf("trackerLegsJob?.cancel()")
        assertTrue(invalidateAt >= 0)
        assertTrue("legs must be cancelled on switch", cancelAt > invalidateAt)
        assertTrue(switch.contains("trackerLegsJob = null"))
    }

    // ── Batch B1: connect flows pin the starting profile ────────────────────

    @Test
    fun `device-code flows pin the starting profile for Trakt, Simkl and BingeCat`() {
        val traktRepo = source("com/kennyb1201/kbstream/data/trakt/TraktRepository.kt")
        val traktVm = source("com/kennyb1201/kbstream/ui/trakt/TraktViewModel.kt")
        assertTrue(traktRepo.contains("profileId: String? = flowProfileId()"))
        assertTrue(count(traktRepo, "ProfileBinding.withProfile(profileId)") >= 2)
        assertTrue(traktVm.contains("val flowProfileId = ProfileStorage.activeProfileId(appContext)"))
        assertTrue(traktVm.contains("deviceFlowProfileId = flowProfileId"))
        assertTrue(traktVm.contains("profileId = profileId"))

        val simklRepo = source("com/kennyb1201/kbstream/data/simkl/SimklRepository.kt")
        val simklVm = source("com/kennyb1201/kbstream/ui/simkl/SimklViewModel.kt")
        assertTrue(simklRepo.contains("internal suspend fun startDeviceAuthorization("))
        assertTrue(simklRepo.contains("internal suspend fun pollDeviceAuthorization("))
        assertTrue(simklRepo.contains("profileId: String? = flowProfileId()"))
        assertTrue(count(simklRepo, "ProfileBinding.withProfile(profileId)") >= 2)
        assertTrue(simklVm.contains("deviceFlowProfileId = flowProfileId"))
        assertTrue(simklVm.contains("profileId = flowProfileId"))
        assertTrue(simklVm.contains("onAuthorized(flowProfileId)"))

        val bingeRepo = source("com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt")
        val bingeVm = source("com/kennyb1201/kbstream/ui/bingecat/BingeCatViewModel.kt")
        assertTrue(bingeRepo.contains("profileId: String? = flowProfileId()"))
        assertTrue(bingeRepo.contains("): BingeCatPollResult = ProfileBinding.withProfile(profileId) {"))
        assertTrue(bingeRepo.contains("fun schedulePendingFavoritesFlush()"))
        assertTrue(bingeVm.contains("deviceFlowProfileId = flowProfileId"))
        assertTrue(bingeVm.contains("startPolling(code, flowProfileId)"))
        assertTrue(bingeVm.contains("profileId = profileId"))
    }

    @Test
    fun `OAuth and password connect flows pin the starting profile for AniList, Kitsu and MAL`() {
        val anilist = source("com/kennyb1201/kbstream/data/anime/AniListAuth.kt")
        assertTrue(anilist.contains("OAuthFlowPin.save(context, FLOW_KEY, profileId)"))
        assertTrue(anilist.contains("ProfileBinding.runWithProfile(profileId)"))
        assertTrue(anilist.contains("ProfileBinding.withProfile(profileId)"))
        assertTrue(anilist.contains("OAuthFlowPin.clear(context, FLOW_KEY)"))

        val mal = source("com/kennyb1201/kbstream/data/mal/MalAuth.kt")
        assertTrue(mal.contains("OAuthFlowPin.save(context, FLOW_KEY, profileId)"))
        assertTrue(mal.contains("ProfileBinding.runWithProfile(profileId)"))
        assertTrue(mal.contains("ProfileBinding.withProfile(profileId)"))
        assertTrue(mal.contains("OAuthFlowPin.clear(context, FLOW_KEY)"))

        val kitsu = source("com/kennyb1201/kbstream/data/kitsu/KitsuAuth.kt")
        assertTrue(kitsu.contains("val profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage"))
        assertTrue(kitsu.contains(".withProfile(profileId) { connectPinned(context, user, password) }"))

        val pin = source("com/kennyb1201/kbstream/data/sync/OAuthFlowPin.kt")
        assertTrue(pin.contains("data class Pinned(val profileId: String?)"))
        assertTrue(pin.contains("putBoolean(\"\${flow}_bound\", true)"))
        assertTrue(pin.contains("fun clear(context: Context, flow: String)"))
    }

    // ── Batch B2: snapshot capture is atomic against the sidecar ────────────

    @Test
    fun `snapshot capture reads live profile, rail and sidecar together and refuses mismatch`() {
        val capture = vm.substring(
            vm.indexOf("private fun captureCwSnapshot("),
            vm.indexOf("private suspend fun persistCwSnapshotCapture(")
        )
        assertTrue(capture.contains("val active = activeCwProfileId() ?: return null"))
        assertTrue(capture.contains("val pid = profileId ?: active"))
        assertTrue(capture.contains("if (pid != active) return null"))
        assertTrue(capture.contains("val items = _upNext.value"))
        assertTrue(capture.contains("val railProfile = upNextTrackerProfileId"))
        assertTrue(capture.contains("if (railProfile != pid) return null"))
        assertTrue(capture.contains("CwSnapshotCapture(pid, items, railProfile)"))
        assertTrue(vm.contains("private data class CwSnapshotCapture("))
        assertTrue(vm.contains("private fun persistCurrentCwCardSnapshot(profileId: String? = null)"))
        val persist = vm.substring(
            vm.indexOf("private suspend fun persistCwSnapshotCapture("),
            vm.indexOf("/** Write-through of the settled CW card list")
        )
        assertTrue(persist.contains("if (activeCwProfileId() != capture.profileId) return@withLock"))
        assertTrue(persist.contains("if (upNextTrackerProfileId != capture.profileId) return@withLock"))
    }

    // ── Batch B3: Simkl blob token fingerprint + atomic owner check ─────────

    @Test
    fun `Simkl blobs carry a token fingerprint and serialize owner check with upsert`() {
        val reads = source("com/kennyb1201/kbstream/data/simkl/SimklReads.kt")
        val simklRepo = source("com/kennyb1201/kbstream/data/simkl/SimklRepository.kt")
        assertTrue(reads.contains("private const val BLOB_PREFIX = \"simkl-blob-1|\""))
        assertTrue(reads.contains("fun encodeTokenBlob(accessToken: String, payloadJson: String): String"))
        assertTrue(reads.contains("fun decodeTokenBlob(accessToken: String, stored: String): String?"))
        assertTrue(
            "the fingerprint is the token discriminator, not the token itself",
            reads.contains("BLOB_PREFIX + discriminator(accessToken) + \"|\" + payloadJson")
        )
        assertTrue(reads.contains("if (storedFingerprint != discriminator(accessToken)) return null"))

        val persist = simklRepo.substring(
            simklRepo.indexOf("private suspend fun persistProfileBlobIfCurrent("),
            simklRepo.indexOf("private fun tokenScopedDiskKey(")
        )
        assertTrue(persist.contains("continueWatchingBlobMutex.withLock"))
        assertTrue(persist.contains("mayPublishContinueWatchingFetch("))
        assertTrue(persist.contains("val encoded = SimklCacheKeys.encodeTokenBlob(accessToken, payloadJson)"))
        assertTrue(persist.contains("tmdbJsonCacheDao?.upsert("))
        assertTrue(persist.contains("tmdbJsonCacheDao?.deleteByKeys(listOf(key))"))
        assertTrue(count(simklRepo, "SimklCacheKeys.decodeTokenBlob(accessToken, diskCached.json)") >= 2)
        assertFalse(
            "the CW and tallies blobs are no longer written raw",
            persist.contains("json = payloadJson")
        )
        assertEquals(
            "both the CW feed and the completed tallies persist through the helper",
            2,
            count(simklRepo, "persistProfileBlobIfCurrent(") - 1
        )
    }
}
