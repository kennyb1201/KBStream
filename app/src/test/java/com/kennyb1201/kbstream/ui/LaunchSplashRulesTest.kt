package com.kennyb1201.kbstream.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the launch splash is allowed to be on screen.
 *
 * The rule is the whole point of the splash being "quick": readiness is the
 * normal exit, and every row below is a beat a viewer would otherwise sit
 * through — a picker that has no profiles yet, rails that have not landed —
 * plus the deliberate cold-open brand floor and the failsafe for a load that
 * never finishes. The floor is the only timer exception and applies only to
 * the initial cold arm with animation enabled.
 *
 * The stale-rail rows are the profile-switch half. A pick re-arms the splash
 * while the PREVIOUS profile's rails are still on screen and nothing is loading
 * yet, so "not loading + rails present" is exactly the shape the rule used to
 * read as ready — and the latch disarmed on that first frame, before the switch
 * propagated. Rails built for another profile are not content.
 */
class LaunchSplashRulesTest {

    /**
     * One row of the table: the six inputs, and whether the splash is still
     * covering the screen.
     */
    private data class Row(
        val target: LaunchSplashTarget,
        val profilesEmitted: Boolean,
        val homeLoading: Boolean,
        val railsPresent: Boolean,
        val elapsedMs: Long,
        val expected: Boolean,
        val why: String,
        val railsStale: Boolean = false,
    )

    private val table = listOf(
        // --- Launch -> Who's Watching ---------------------------------------
        Row(
            target = LaunchSplashTarget.PROFILE_PICKER,
            profilesEmitted = false,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = 0,
            expected = true,
            why = "the picker has nothing to show until the profile list emits"
        ),
        Row(
            target = LaunchSplashTarget.PROFILE_PICKER,
            profilesEmitted = true,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = 0,
            expected = false,
            why = "the list emitted, so this beat is over - Home's state is irrelevant here"
        ),
        Row(
            target = LaunchSplashTarget.PROFILE_PICKER,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = false,
            elapsedMs = 120,
            expected = false,
            why = "still dismissed: Home loading must not hold the picker's splash"
        ),

        // --- Launch -> Home (no profiles) / Profile select -> Home ----------
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = false,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = 0,
            expected = true,
            why = "the exact case the splash exists for: the skeleton stack's window"
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = 0,
            expected = true,
            why = "the same beat after a profile pick, when the list has long emitted"
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = false,
            homeLoading = true,
            railsPresent = true,
            elapsedMs = 0,
            expected = false,
            why = "rails are on screen, so the viewer has something to look at already"
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = false,
            homeLoading = false,
            railsPresent = false,
            elapsedMs = 0,
            expected = false,
            why = "the load ended with no rails: the empty / error / retry card is the content"
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = false,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = 0,
            expected = false,
            why = "settled with rails: nothing left to cover"
        ),

        // --- Profile switch: rails that belong to the profile being left ------
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = 0,
            expected = true,
            why = "the reported bug: a pick has re-armed the splash and the OLD " +
                "profile's rails are still composed, so nothing is loading yet - " +
                "but those rows are not this viewer's content",
            railsStale = true
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = false,
            elapsedMs = 0,
            expected = true,
            why = "the switch's clear landed before the new build started: still " +
                "stale, still covered",
            railsStale = true
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = true,
            railsPresent = true,
            elapsedMs = 0,
            expected = true,
            why = "mid-switch with the old rails still painted and the new load " +
                "running: covered by both halves of the condition",
            railsStale = true
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = 0,
            expected = true,
            why = "the same profile's rails landing: loading with nothing on " +
                "screen, exactly as on a cold launch",
            railsStale = false
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = 0,
            expected = false,
            why = "the new profile's rails have landed, so the ids match again " +
                "and there is nothing left to cover",
            railsStale = false
        ),
        Row(
            target = LaunchSplashTarget.PROFILE_PICKER,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = 0,
            expected = false,
            why = "stale rails are a Home input only: Who's Watching is dismissed " +
                "by its own list and must not be held by Home state",
            railsStale = true
        ),

        // --- The failsafe ---------------------------------------------------
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = false,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = LAUNCH_SPLASH_HOME_CAP_MS - 1,
            expected = true,
            why = "a genuinely slow load keeps the cover right up to the 3.4s cap"
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = false,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = LAUNCH_SPLASH_HOME_CAP_MS,
            expected = false,
            why = "a STUCK load must never trap the viewer: dismiss at the HOME cap"
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = false,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = 20_000,
            expected = false,
            why = "and it stays dismissed however long the load hangs"
        ),
        Row(
            target = LaunchSplashTarget.PROFILE_PICKER,
            profilesEmitted = false,
            homeLoading = false,
            railsPresent = false,
            elapsedMs = LAUNCH_SPLASH_TIMEOUT_MS,
            expected = false,
            why = "the failsafe outranks EVERY target, including the profile list"
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = LAUNCH_SPLASH_HOME_CAP_MS - 1,
            expected = true,
            why = "a switch that is genuinely slow keeps the cover right up to " +
                "the cap, however stale its rails are",
            railsStale = true
        ),
        Row(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = LAUNCH_SPLASH_HOME_CAP_MS,
            expected = false,
            why = "and stale rails do NOT outrank the cap: an airplane-mode " +
                "switch hands the viewer the retry UI at the cap",
            railsStale = true
        ),
    )

    @Test
    fun `the dismissal table`() {
        table.forEachIndexed { index, row ->
            assertEquals(
                "row $index (${row.why}): target=${row.target} " +
                    "profilesEmitted=${row.profilesEmitted} " +
                    "homeLoading=${row.homeLoading} railsPresent=${row.railsPresent} " +
                    "railsStale=${row.railsStale} elapsedMs=${row.elapsedMs}",
                row.expected,
                launchSplashVisible(
                    target = row.target,
                    profilesEmitted = row.profilesEmitted,
                    homeLoading = row.homeLoading,
                    railsPresent = row.railsPresent,
                    elapsedMs = row.elapsedMs,
                    railsStale = row.railsStale
                )
            )
        }
    }

    /**
     * The bounds are part of the promise (HOME caps at 3.4s, the picker keeps
     * its 8s failsafe, publish-quiet is 350ms), so a change to one is a change
     * to behavior and should have to touch this line.
     */
    @Test
    fun `the documented caps and quiet window`() {
        assertEquals(3_400L, LAUNCH_SPLASH_HOME_CAP_MS)
        assertEquals(8_000L, LAUNCH_SPLASH_TIMEOUT_MS)
        assertEquals(350L, LAUNCH_SPLASH_PUBLISH_QUIET_MS)
        assertEquals(2_650L, LAUNCH_SPLASH_COLD_FLOOR_MS)
        assertEquals(1_350L, LAUNCH_SPLASH_WARM_FLOOR_MS)
    }

    @Test
    fun `the HOME cap is 3_4s while the picker keeps 8s`() {
        val homeCap = launchSplashDecision(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = false,
            homeLoading = true,
            railsPresent = false,
            elapsedMs = LAUNCH_SPLASH_HOME_CAP_MS
        )
        assertFalse(homeCap.visible)
        assertEquals(LaunchSplashDismissReason.CAP, homeCap.dismissReason)
        assertTrue(
            "the picker is not shortened by the HOME cap",
            launchSplashVisible(
                target = LaunchSplashTarget.PROFILE_PICKER,
                profilesEmitted = false,
                homeLoading = false,
                railsPresent = false,
                elapsedMs = LAUNCH_SPLASH_HOME_CAP_MS
            )
        )
    }

    @Test
    fun `the cold floor holds a ready beat for 2650ms then releases it`() {
        fun visibleAt(elapsedMs: Long, readyBeforeFloor: Boolean = true) = launchSplashVisible(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = elapsedMs,
            coldFloor = true,
            readyBeforeFloor = readyBeforeFloor
        )
        assertTrue("holds at 300ms while animation is still running", visibleAt(300))
        assertTrue(
            "holds through the reveal and settled hold before the floor",
            visibleAt(SplashTimeline.COLD_REVEAL_MS)
        )
        assertTrue(
            "holds just before the floor deadline",
            visibleAt(LAUNCH_SPLASH_COLD_FLOOR_MS - 1)
        )
        assertFalse("releases at the floor deadline", visibleAt(LAUNCH_SPLASH_COLD_FLOOR_MS))
        assertEquals(
            "a dismiss at the floor edge reports floor when readiness was already true",
            LaunchSplashDismissReason.FLOOR,
            launchSplashDecision(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = LAUNCH_SPLASH_COLD_FLOOR_MS,
                coldFloor = true,
                readyBeforeFloor = true
            ).dismissReason
        )
        assertEquals(
            "readiness arriving after the floor is a ready dismissal",
            LaunchSplashDismissReason.READY,
            launchSplashDecision(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = LAUNCH_SPLASH_COLD_FLOOR_MS + 50,
                coldFloor = true,
                readyBeforeFloor = false
            ).dismissReason
        )
    }

    @Test
    fun `the warm launcher floor holds for 1350ms then releases or skips`() {
        fun warmVisible(elapsedMs: Long, ready: Boolean = true) = launchSplashVisible(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = !ready,
            railsPresent = ready,
            elapsedMs = elapsedMs,
            mode = LaunchSplashMode.ANIMATED_WARM
        )
        assertTrue("warm holds a ready screen to the greeting floor", warmVisible(300))
        assertTrue(
            "warm holds through the compressed reveal before the floor",
            warmVisible(SplashTimeline.WARM_REVEAL_MS)
        )
        assertTrue(
            "warm holds just before the floor deadline",
            warmVisible(LAUNCH_SPLASH_WARM_FLOOR_MS - 1)
        )
        assertFalse("warm releases at its floor", warmVisible(LAUNCH_SPLASH_WARM_FLOOR_MS))
        assertEquals(
            "a warm dismissal at the floor edge reports floor",
            LaunchSplashDismissReason.FLOOR,
            launchSplashDecision(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = LAUNCH_SPLASH_WARM_FLOOR_MS,
                mode = LaunchSplashMode.ANIMATED_WARM,
                readyBeforeFloor = true
            ).dismissReason
        )
        assertEquals(
            "the warm skip ends the beat even when the screen is not ready",
            LaunchSplashDismissReason.SKIP,
            launchSplashDecision(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = true,
                railsPresent = false,
                elapsedMs = 100,
                mode = LaunchSplashMode.ANIMATED_WARM,
                skipPressed = true
            ).dismissReason
        )
        assertFalse(
            "under reduced motion the warm mode gets no floor",
            launchSplashVisible(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = 0,
                mode = LaunchSplashMode.ANIMATED_WARM,
                reducedMotion = true
            )
        )
        assertEquals("warm has its own diagnostics wire name", "warm", LaunchSplashMode.ANIMATED_WARM.wire)
    }

    @Test
    fun `only a plain launcher intent into a resident process is warm-eligible`() {
        assertTrue(
            "MAIN + LAUNCHER with no data and no extras is the plain launcher tap",
            isPlainLauncherIntent(
                action = "android.intent.action.MAIN",
                categories = setOf("android.intent.category.LAUNCHER"),
                hasData = false,
                hasExtras = false
            )
        )
        assertTrue(
            "LEANBACK_LAUNCHER is the TV launcher tap",
            isPlainLauncherIntent(
                action = "android.intent.action.MAIN",
                categories = setOf("android.intent.category.LEANBACK_LAUNCHER"),
                hasData = false,
                hasExtras = false
            )
        )
        assertFalse(
            "a data URI is a deep link, not a plain tap",
            isPlainLauncherIntent(
                action = "android.intent.action.MAIN",
                categories = setOf("android.intent.category.LAUNCHER"),
                hasData = true,
                hasExtras = false
            )
        )
        assertFalse(
            "an extra can be a routing hint and must not arm the cover",
            isPlainLauncherIntent(
                action = "android.intent.action.MAIN",
                categories = setOf("android.intent.category.LAUNCHER"),
                hasData = false,
                hasExtras = true
            )
        )
        assertFalse(
            "another action is not a launcher tap",
            isPlainLauncherIntent(
                action = "android.intent.action.VIEW",
                categories = setOf("android.intent.category.LAUNCHER"),
                hasData = false,
                hasExtras = false
            )
        )
        assertFalse(
            "a MAIN intent with no launcher category is not a launcher tap",
            isPlainLauncherIntent(
                action = "android.intent.action.MAIN",
                categories = emptySet(),
                hasData = false,
                hasExtras = false
            )
        )
        assertTrue(
            "warm needs a plain intent, resident process and motion on",
            launchSplashWarmEligible(
                plainLauncherIntent = true,
                residentProcess = true,
                reducedMotion = false
            )
        )
        assertFalse(
            "a non-launcher intent never arms warm",
            launchSplashWarmEligible(
                plainLauncherIntent = false,
                residentProcess = true,
                reducedMotion = false
            )
        )
        assertFalse(
            "a cold process never arms warm",
            launchSplashWarmEligible(
                plainLauncherIntent = true,
                residentProcess = false,
                reducedMotion = false
            )
        )
        assertFalse(
            "reduced motion never arms warm",
            launchSplashWarmEligible(
                plainLauncherIntent = true,
                residentProcess = true,
                reducedMotion = true
            )
        )
    }


    @Test
    fun `the cold floor never applies to profile, restore or reduced-motion arms`() {
        assertFalse(
            "a profile/warm/restore arm passes coldFloor=false and releases on readiness",
            launchSplashVisible(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = 300,
                coldFloor = false
            )
        )
        assertFalse(
            "reduced motion gets a static lockup with no added wait",
            launchSplashVisible(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = 300,
                coldFloor = true,
                reducedMotion = true
            )
        )
    }

    @Test
    fun `skip releases the cold floor immediately and reports skip`() {
        val decision = launchSplashDecision(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = 300,
            coldFloor = true,
            skipPressed = true
        )
        assertFalse("one skip press ends the cold floor early", decision.visible)
        assertEquals(LaunchSplashDismissReason.SKIP, decision.dismissReason)
        assertTrue(
            "skipping the floor does not reveal a content beat that is not ready",
            launchSplashVisible(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = true,
                railsPresent = false,
                elapsedMs = 300,
                coldFloor = true,
                skipPressed = true
            )
        )
    }

    @Test
    fun `the HOME cap outranks the cold floor`() {
        val decision = launchSplashDecision(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = LAUNCH_SPLASH_HOME_CAP_MS,
            coldFloor = true,
            readyBeforeFloor = true
        )
        assertFalse(decision.visible)
        assertEquals(LaunchSplashDismissReason.CAP, decision.dismissReason)
    }

    @Test
    fun `the settle readiness matrix for the profile cover`() {
        fun homeVisible(
            railsForActive: Boolean = true,
            loadFinished: Boolean = false,
            heroLegSettled: Boolean = true,
            publishQuiet: Boolean = true,
            railsStale: Boolean = false,
            elapsedMs: Long = 500,
            mode: LaunchSplashMode = LaunchSplashMode.STATIC_PROFILE,
            skipPressed: Boolean = false,
        ) = launchSplashDecision(
            target = LaunchSplashTarget.HOME,
            profilesEmitted = true,
            homeLoading = false,
            railsPresent = true,
            elapsedMs = elapsedMs,
            railsStale = railsStale,
            railsForActiveProfile = railsForActive,
            loadFinished = loadFinished,
            heroLegSettled = heroLegSettled,
            publishQuiet = publishQuiet,
            mode = mode,
            skipPressed = skipPressed
        )

        assertTrue("stale rails hold", homeVisible(railsStale = true).visible)
        assertTrue(
            "active rails + hero unsettled + quiet holds",
            homeVisible(heroLegSettled = false).visible
        )
        assertTrue(
            "hero settled + quiet pending holds",
            homeVisible(publishQuiet = false).visible
        )
        val ready = homeVisible()
        assertFalse("all three legs dismiss", ready.visible)
        assertEquals(LaunchSplashDismissReason.READY, ready.dismissReason)
        val loadFinished = homeVisible(
            railsForActive = false,
            loadFinished = true,
            heroLegSettled = true
        )
        assertFalse("load-finished dismisses without a settled hero", loadFinished.visible)
        assertEquals(LaunchSplashDismissReason.READY, loadFinished.dismissReason)
        val capped = homeVisible(
            heroLegSettled = false,
            publishQuiet = false,
            elapsedMs = LAUNCH_SPLASH_HOME_CAP_MS
        )
        assertFalse("the cap dismisses at 3.4s regardless", capped.visible)
        assertEquals(LaunchSplashDismissReason.CAP, capped.dismissReason)
        val skipped = homeVisible(
            railsForActive = false,
            loadFinished = false,
            heroLegSettled = false,
            publishQuiet = false,
            skipPressed = true,
            elapsedMs = 0
        )
        assertFalse("skip dismisses the profile cover immediately", skipped.visible)
        assertEquals(LaunchSplashDismissReason.SKIP, skipped.dismissReason)
    }

    @Test
    fun `same-profile current-rails re-pick never arms the cover`() {
        assertFalse(
            "re-choosing the active profile with current rails is not an entry",
            launchSplashShouldArmProfileCover(
                pickedProfileId = "p1",
                activeProfileBeforePickId = "p1",
                railsProfileId = "p1",
                railsPresent = true
            )
        )
        assertTrue(
            "a different profile always arms",
            launchSplashShouldArmProfileCover(
                pickedProfileId = "p2",
                activeProfileBeforePickId = "p1",
                railsProfileId = "p1",
                railsPresent = true
            )
        )
        assertTrue(
            "same profile with absent rails (cold-launch pick) arms",
            launchSplashShouldArmProfileCover(
                pickedProfileId = "p1",
                activeProfileBeforePickId = "p1",
                railsProfileId = "p1",
                railsPresent = false
            )
        )
        assertTrue(
            "same profile with stale rails arms",
            launchSplashShouldArmProfileCover(
                pickedProfileId = "p1",
                activeProfileBeforePickId = "p1",
                railsProfileId = "p0",
                railsPresent = true
            )
        )
    }

    @Test
    fun `a previous profile hero key does not satisfy the hero leg`() {
        assertFalse(
            "the key belongs to the build for the previous profile",
            launchSplashHeroSettled(
                heroSettledKey = "show:1",
                railsProfileId = "old",
                activeProfileId = "new"
            )
        )
        assertTrue(
            "the current profile's settled key counts",
            launchSplashHeroSettled(
                heroSettledKey = "show:1",
                railsProfileId = "new",
                activeProfileId = "new"
            )
        )
        assertTrue(
            "legacy null profile scope counts as current",
            launchSplashHeroSettled(
                heroSettledKey = "show:1",
                railsProfileId = null,
                activeProfileId = "new"
            )
        )
    }

    @Test
    fun `the hero leg names settle load-finished and not-applicable`() {
        assertEquals(
            LaunchSplashHeroLeg.NOT_APPLICABLE,
            launchSplashHeroLeg(
                heroApplicable = false,
                heroSettled = false,
                loadFinished = false
            )
        )
        assertEquals(
            LaunchSplashHeroLeg.SETTLED,
            launchSplashHeroLeg(
                heroApplicable = true,
                heroSettled = true,
                loadFinished = false
            )
        )
        assertEquals(
            LaunchSplashHeroLeg.LOAD_FINISHED,
            launchSplashHeroLeg(
                heroApplicable = true,
                heroSettled = false,
                loadFinished = true
            )
        )
        assertEquals(
            LaunchSplashHeroLeg.PENDING,
            launchSplashHeroLeg(
                heroApplicable = true,
                heroSettled = false,
                loadFinished = false
            )
        )
    }

    /**
     * The one shape the table can never hit: no target is ready, yet the
     * splash is gone. That is only correct when the deadline has passed, so a
     * stuck load can never be covered forever.
     */
    @Test
    fun `nothing unready survives the deadline`() {
        LaunchSplashTarget.entries.forEach { target ->
            assertFalse(
                "$target must not hold the screen past the deadline",
                launchSplashVisible(
                    target = target,
                    profilesEmitted = false,
                    homeLoading = true,
                    railsPresent = false,
                    elapsedMs = LAUNCH_SPLASH_TIMEOUT_MS
                )
            )
        }
    }

    /**
     * The profile-switch bug stated on its own, so a regression fails here with
     * the report's own shape rather than only as a table row: the first frame
     * after a pick has the OLD profile's rails on screen and nothing loading.
     */
    @Test
    fun `rails from the previous profile keep the splash up`() {
        assertTrue(
            "a pick must not hand the viewer the profile they just left",
            launchSplashVisible(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = 0,
                railsStale = true
            )
        )
        assertFalse(
            "and once the new profile's rails are up it hands over immediately",
            launchSplashVisible(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = 0,
                railsStale = false
            )
        )
    }

    /**
     * And the inverse guard: under the deadline, the picker's beat ends ONLY on
     * the profile list emitting, so a Home that is loading or empty can never
     * hold Who's Watching - and a Home that is settled can never be hidden.
     */
    @Test
    fun `each target is dismissed by its own condition, not the other's`() {
        assertTrue(
            launchSplashVisible(
                target = LaunchSplashTarget.PROFILE_PICKER,
                profilesEmitted = false,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = 0
            )
        )
        assertFalse(
            launchSplashVisible(
                target = LaunchSplashTarget.HOME,
                profilesEmitted = true,
                homeLoading = false,
                railsPresent = true,
                elapsedMs = 0
            )
        )
    }
}
