package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The resume-authority toggle reaches every half it needs.
 *
 * A setting that only changes the settings row is the classic silent no-op in
 * this app, so the contract reads the sources: the pref must be synced, the
 * rail must apply it while merging, the chosen tracker must be read, and both
 * settings surfaces must offer it.
 *
 * D1's other half is the Trakt playback read itself - without it "Trakt" would
 * be a chip that can never win anything.
 */
class ResumeAuthorityWiringContractTest {

    private val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
    private val payloads = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
    private val traktApi = source("com/kennyb1201/kbstream/data/trakt/TraktApiService.kt")
    private val traktRepo = source("com/kennyb1201/kbstream/data/trakt/TraktRepository.kt")
    private val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    private val arrivals = source("com/kennyb1201/kbstream/ui/home/ContinueWatchingArrivals.kt")
    private val ranking = source("com/kennyb1201/kbstream/ui/home/UpNextRanking.kt")
    private val rules = source("com/kennyb1201/kbstream/ui/home/ResumeAuthorityRules.kt")
    private val tvSettings = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
    private val mobileSettings = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")

    @Test
    fun `the authority is a synced display pref`() {
        assertTrue(
            "it lives with the other viewing prefs",
            prefs.contains("private const val KEY_RESUME_AUTHORITY = \"resume_authority\"") &&
                prefs.contains("fun getResumeAuthority(context: Context): ResumeAuthority") &&
                prefs.contains("fun setResumeAuthority(context: Context, authority: ResumeAuthority)")
        )
        val setter = prefs.substringAfter("fun setResumeAuthority(")
            .substringBefore("// ── Hero trailer autoplay")
        assertTrue(
            "the setter has to publish the display blob, or every device keeps " +
                "its own answer: $setter",
            setter.contains("syncDisplayPrefsBlob(context)")
        )
        assertTrue(
            "and re-merge the rail now, since nothing else rebuilds it on a toggle",
            setter.contains("ContinueWatchingRefreshBus") &&
                setter.contains("requestRefresh()")
        )
        assertTrue(
            "and the key is in the synced set, or every device disagrees about " +
                "what continue watching means",
            payloads.contains("\"resume_authority\"")
        )
    }

    @Test
    fun `every source has a stable storage value`() {
        listOf(
            "LOCAL(\"local\"",
            "SIMKL(\"simkl\"",
            "MDBLIST(\"mdblist\"",
            "TRAKT(\"trakt\""
        ).forEach { entry ->
            assertTrue("ResumeAuthority must spell $entry", source(
                "com/kennyb1201/kbstream/data/settings/ResumeAuthority.kt"
            ).contains(entry))
        }
    }

    @Test
    fun `the rail applies the authority to the merge`() {
        assertTrue(
            "the ranking takes the authority instead of always picking by score",
            ranking.contains("authority: ResumeAuthority = ResumeAuthority.DEFAULT") &&
                ranking.contains("resumeAuthorityWinner(")
        )
        assertTrue(
            "and only an actual resume point may represent its source",
            rules.contains("candidate.hasResumePoint()") &&
                rules.contains("badge == UpNextBadge.CONTINUE_WATCHING") &&
                rules.contains("preferred.ifEmpty { candidates }")
        )
        // The tracker feeds publish one at a time now (ContinueWatchingArrivals),
        // so their merges live in that publisher rather than in Home. Home still
        // reads the pref once per pass and hands it to the publisher, and every
        // merge that can contain tracker cards must carry it - a publisher that
        // rebuilt the rail on the default authority would silently undo the
        // toggle for the whole enriched rail.
        val merges = Regex("dedupeAndSortUpNext\\(").findAll(arrivals).count()
        assertTrue(
            "Home reads the pref for the pass and passes it into every merge that " +
                "can contain tracker cards",
            home.contains("AppPreferences.getResumeAuthority(getApplication())") &&
                home.contains("ContinueWatchingArrivals(") &&
                home.contains("resumeAuthority = resumeAuthority,") &&
                arrivals.contains("private val resumeAuthority: ResumeAuthority") &&
                merges >= 2 &&
                Regex("dedupeAndSortUpNext\\([^)]*resumeAuthority\\s*\\)")
                    .findAll(arrivals).count() == merges &&
                Regex("dedupeAndSortUpNext\\(").findAll(home).count() >= 1
        )
    }

    @Test
    fun `Trakt playback is read for every configured account, and mapped as a resume`() {
        assertTrue(
            "Trakt's own resume endpoints",
            traktApi.contains("@GET(\"sync/playback/movies\")") &&
                traktApi.contains("@GET(\"sync/playback/episodes\")")
        )
        assertTrue(
            "a failure answers an empty list, never an exception that could empty " +
                "the rail",
            traktRepo.contains("suspend fun playbackSessions(): List<TraktPlaybackSession>") &&
                traktRepo.contains("runCatchingCancellable {")
        )
        assertTrue(
            "the percentage is clamped, and season/episode are carried for shows",
            traktRepo.contains("progressPercent = progress.coerceIn(0.0, 100.0)") &&
                traktRepo.contains("season = if (isMovie) null else episode?.season")
        )
        assertTrue(
            "Home reads the paused sessions for every configured account: the " +
                "authority is a winner-picker, and gating the read on it left a " +
                "Trakt-only show with no card at all under the default LOCAL",
            home.contains("loadTraktUpNextItems(passProfileId)") &&
                home.contains("resumeSource = ResumeSource.TRAKT") &&
                !home.contains("if (resumeAuthority == ResumeAuthority.TRAKT)")
        )
    }

    @Test
    fun `a Trakt card can be removed from Continue Watching`() {
        assertTrue(
            "the paused session has to go too, or the card resurfaces on the " +
                "next merge",
            traktApi.contains("@DELETE(\"sync/playback/{id}\")") &&
                traktRepo.contains("suspend fun removePlaybackSession(id: Long): Boolean") &&
                home.contains("traktRepository.removePlaybackSession(sessionId)")
        )
    }

    @Test
    fun `both settings surfaces offer the toggle in the Trackers section`() {
        // It moved out of a "Continue Watching" section of its own into
        // Trackers (2026-10-20): the picker is the tie-break BETWEEN the
        // trackers, so it belongs beside them, and its old section is gone
        // rather than left behind as an orphaned header.
        val tvTrackers = tvSettings.indexOf("SettingsSectionHeader(stringResource(R.string.settings_section_trackers))")
        val tvRow = tvSettings.indexOf("ResumeAuthorityRow(")
        assertTrue(
            "TV: the Trackers section holds the row",
            tvTrackers >= 0 && tvRow > tvTrackers &&
                tvSettings.contains("AppPreferences.setResumeAuthority(context, authority)")
        )
        assertFalse(
            "TV: no orphaned Continue Watching section header",
            tvSettings.contains("SettingsSectionHeader(\"Continue Watching\")")
        )

        val mobileTrackers = mobileSettings.indexOf("SettingsSectionMobile(stringResource(R.string.settings_section_trackers))")
        val mobileRow = mobileSettings.indexOf("ResumeAuthorityMobile(")
        assertTrue(
            "phone: the same section and choice",
            mobileTrackers >= 0 && mobileRow > mobileTrackers &&
                mobileSettings.contains("AppPreferences.setResumeAuthority(context, authority)")
        )
        assertFalse(
            "phone: and no orphaned Continue Watching header either",
            mobileSettings.contains("SettingsSectionMobile(\"Continue Watching\")")
        )
    }

    private fun source(path: String): String {
        val file = File(findMainSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainSourceRoot(): File {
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
}
