package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Profile-switch Home stale/slow fix (Batches A-D). */
class HomeProfileSwitchFixTest {

    private val home: String by lazy { source("ui/home/HomeViewModel.kt") }
    private val arrivals: String by lazy { source("ui/home/ContinueWatchingArrivals.kt") }
    private val tmdb: String by lazy { source("data/tmdb/TmdbRepository.kt") }
    private val tv: String by lazy { source("ui/home/HomeScreen.kt") }
    private val phone: String by lazy { source("ui/mobile/HomeScreenMobile.kt") }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source missing: $relative")
    }

    @Test
    fun `pure switch rules split the paste and bound retry delays`() {
        assertTrue(UPCOMING_RETRY_DELAYS_MS.size in 1..4)
        assertTrue(UPCOMING_RETRY_DELAYS_MS.toList().zipWithNext().all { (a, b) -> b >= a })
        assertTrue(UPCOMING_TTL_REFRESH_MS > 0L)
        assertEquals(
            "homeSwitch profile=adult clearAt=12ms seedMs=34ms observerBlocked=5ms cwPassQueue=1 firstCorrect=cw=3",
            profileSwitchDiagLine("adult", 12, 34, 5, 1, mapOf("cw" to 3L))
        )
        assertTrue(
            "upcoming snapshot is profile + ceiling scoped",
            SnapshotScope.keyOf("p1", upcomingSnapshotKind(7)) !=
                SnapshotScope.keyOf("p1", upcomingSnapshotKind(13))
        )
    }

    @Test
    fun `caught-up fingerprint only changes when the caught-up rows change`() {
        val a =
            UpNextItem(
                id = "tmdb:1",
                title = "A",
                poster = null,
                badge = UpNextBadge.NEXT_UP,
                parentId = "tmdb:1",
                season = 2,
                episode = 3,
                airDateIso = "2027-01-10"
            )
        val b = a.copy(episode = 4)
        assertEquals(upcomingCaughtUpFingerprint(listOf(a)), upcomingCaughtUpFingerprint(listOf(a)))
        assertTrue(upcomingCaughtUpFingerprint(listOf(a)) != upcomingCaughtUpFingerprint(listOf(b)))
    }

    @Test
    fun `batch A atomic clear turn is before flush seed and rebuilds`() {
        val switch = home.substringAfter("private fun observeProfileSwitches()", "")
        val clear = switch.indexOf("beginProfileSwitchTurn(profile?.id)")
        val flush = switch.indexOf("flushJsonCacheWrites()", clear)
        val seed = switch.indexOf("profileSwitchSeedJob = viewModelScope.launch", flush)
        val rebuild = switch.indexOf("rebuildRailsForActiveProfile()", seed)
        assertTrue(clear >= 0 && flush > clear && seed > flush && rebuild > seed)
        assertFalse("A2: no walk yield before switch clear", home.contains("rails-profile-reset"))
        assertFalse("A2: CW seed arrives before walk gate", arrivals.contains("yieldToWalk(\"cw-publish\""))
        val turn = home.substringAfter("private fun beginProfileSwitchTurn(", "")
            .substringBefore("private fun clearWatchedStateCachesImmediate")
        assertTrue(turn.contains("cwPassJob?.cancel()"))
        assertTrue(turn.contains("profileSwitchSeedJob?.cancel()"))
        assertTrue(turn.contains("_rails.value = emptyList()"))
        assertTrue(turn.contains("_upNext.value = emptyList()"))
    }

    @Test
    fun `batch A3 outgoing CW pass is profile-keyed and cancelled by the switch`() {
        val pass = home.substringAfter("private fun observeUpNext()", "")
            .substringBefore("private suspend fun dropSupersededResumeRows(")
        assertTrue(pass.contains(".map { profile -> profile?.id }"))
        assertTrue(pass.contains(".flatMapLatest { passProfileId ->"))
        assertTrue(pass.contains(".conflate()"))
        assertTrue(pass.contains("cwPassJob = passJob"))
        assertFalse("CW pass must not gate on the uncapped walk", pass.contains("walkQuiet.awaitQuiet()"))
    }

    @Test
    fun `batch B Upcoming is decoupled, progressive and retried`() {
        val upcoming = home.substringAfter("private fun observeUpcomingSchedule()", "")
            .substringBefore("private fun upcomingBuildLine(")
        assertFalse(upcoming.contains("combine(_upNext"))
        assertTrue(upcoming.contains("upcomingTrigger"))
        assertTrue(upcoming.contains("collectLatest"))
        assertTrue(upcoming.contains("publishCompletedLegs"))
        assertTrue(upcoming.contains("noteLegFailure"))
        assertTrue(upcoming.contains("scheduleUpcomingRetry()"))
        assertTrue(upcoming.contains("scheduleUpcomingTtl()"))
        assertTrue(home.contains("private fun maybeTriggerUpcomingFromCw("))
        assertTrue(upcoming.contains("!anyLegFailed"))
        assertTrue(home.contains("upcomingSnapshotKind("))
        assertTrue(tv.contains("BuiltinUpcomingPlaceholder"))
        assertTrue(tv.contains("viewModel.retryUpcoming()"))
        assertTrue(phone.contains("viewModel.retryUpcoming()"))
        assertTrue(phone.contains("home_upcoming_loading"))
        assertTrue(phone.contains("home_upcoming_failed"))
        assertTrue(phone.contains("home_upcoming_empty"))
    }

    @Test
    fun `batch C kids are batched with a process-wide cert memo and catalogs paint first`() {
        val kids = home.substringAfter("private suspend fun kidsFilterUpNext(", "")
            .substringBefore("fun markAsWatched(")
        assertTrue(kids.contains("kidsFilterMetas(uniqueMetas.values.toList())"))
        assertFalse(kids.contains("kidsFilterMetas(\n                listOf("))
        assertTrue(tmdb.contains("kidsCertMemo"))
        assertTrue(tmdb.contains("kidsCertMemoTtlHit(cacheKey)"))
        val catalog = home.substringAfter("private suspend fun loadCatalogRail(", "")
            .substringBefore("private suspend fun filterCatalogRowBehind(")
        assertFalse(catalog.contains("val ceilingSet ="))
        assertTrue(catalog.contains("val verdictJob = viewModelScope.launch"))
        assertTrue(home.contains("buildTopPicks(onProgressive = {"))
    }

    @Test
    fun `batch D diagnostics carry switch split cancel count and leg reasons`() {
        assertTrue(home.contains("upcoming leg failed leg=\$leg earlyReason=\$reason"))
        assertTrue(home.contains("upcoming cancel count=\$upcomingCancelCount"))
        assertTrue(home.contains("clearAtMs = profileSwitchStartedAtMs"))
        assertTrue(home.contains("observerBlockedMs = profileSwitchObserverBlockedMs"))
        assertTrue(home.contains("cwPassQueue = cwPassQueueDepth"))
        assertTrue(home.contains("noteSwitchFirstCorrect(\"cw\")"))
        assertTrue(home.contains("noteSwitchFirstCorrect(\"upcoming\")"))
        assertTrue(home.contains("noteSwitchFirstCorrect(\"topPicks\")"))
        assertTrue(home.contains("noteSwitchFirstCorrect(\"rails\")"))
    }
}
