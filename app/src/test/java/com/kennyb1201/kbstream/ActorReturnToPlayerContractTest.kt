package com.kennyb1201.kbstream

import com.kennyb1201.kbstream.ui.detail.StreamsTarget
import com.kennyb1201.kbstream.ui.navigation.ActorReturnRegistry
import com.kennyb1201.kbstream.ui.navigation.ActorRoute
import com.kennyb1201.kbstream.ui.navigation.NavRoutes
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Backing out of the actor page the player overlay opened returns to that
 * playback - paused over its own controls - instead of to the screen the
 * playback was launched from.
 *
 * The failure this pins: the overlay's cast tap hands the person id back to
 * MainActivity together with the playhead it saved, and MainActivity answers
 * that with `Screen.Actor(returnTo = <the player>, fromActorReturn = true)`, so
 * Back has a destination that reopens the session where it left off. But every
 * back destination goes through [stableBackDestination], whose whole job is to
 * strip players and pickers out of the chain - so the actor page's own player
 * was collapsed to that player's own returnTo, and Back bailed out to the
 * detail screen instead. The player half of the feature (the paused resume)
 * was never reached at all.
 *
 * The other half is pinned too, because it is what the user is owed once the
 * destination is right: MainActivity launches that player with
 * `from_actor_return = true`, and the ExoPlayer engine comes up PAUSED with the
 * controls overlay rather than silently auto-playing (`playWhenReady =
 * !fromActorReturn`, and the STATE_READY arm that shows the overlay once).
 *
 * What is deliberately NOT changed is pinned as well: every other player still
 * collapses out of the chain, and the saver still refuses to persist a player,
 * so a process death on the actor page cannot relaunch a stale URL.
 */
class ActorReturnToPlayerContractTest {

    private val main: String by lazy { source(MAIN).replace(Regex("\\s+"), " ") }
    private val native: String by lazy { source(NATIVE).replace(Regex("\\s+"), " ") }
    private val mpv: String by lazy { source(MPV).replace(Regex("\\s+"), " ") }
    private val navState: String by lazy { source(NAV_STATE).replace(Regex("\\s+"), " ") }

    /** The playback a cast tap in the player overlay leaves behind. */
    private fun session(fromActorReturn: Boolean = true) = Screen.Player(
        url = "http://example.test/movie.mkv",
        parentId = "movie-550",
        parentType = "movie",
        season = null,
        episode = null,
        episodeStreamId = null,
        itemName = "Fight Club",
        itemPoster = null,
        startPositionMs = 32_000L,
        fromActorReturn = fromActorReturn,
        returnTo = Screen.Detail("movie", "550")
    )

    private fun actorPage(player: Screen) = Screen.Actor(personId = 287, returnTo = player)

    /**
     * What MainActivity's `is Screen.Actor ->` branch actually computes: the
     * actor page's own `returnTo`, run through the shared rule. The rule is
     * handed the player, never the actor page, so it is what decides whether
     * the player survives as a destination.
     */
    private fun backFromActorPage(page: Screen.Actor) = stableBackDestination(page.returnTo)

    // ── the destination ────────────────────────────────────────────────────

    @Test
    fun `back from the actor page lands on the player it was opened from`() {
        val session = session()

        assertEquals(
            "the actor page's own player is the destination, not the screen under it",
            session,
            backFromActorPage(actorPage(session))
        )
    }

    @Test
    fun `the reopened player keeps the playhead the cast tap saved`() {
        val back = backFromActorPage(actorPage(session())) as Screen.Player

        assertEquals(
            "the position is what the reopened player seeks to",
            32_000L,
            back.startPositionMs
        )
        assertTrue(
            "and the flag that makes it come up paused is still set",
            back.fromActorReturn
        )
    }

    @Test
    fun `a player the actor page did not open still collapses out of the chain`() {
        assertEquals(
            "an ordinary player is never a back destination: it still resolves to its own returnTo",
            Screen.Detail("movie", "550"),
            backFromActorPage(actorPage(session(fromActorReturn = false)))
        )
    }

    @Test
    fun `the rest of the back rules are untouched`() {
        assertEquals(
            "a picker is still stripped the same way it always was",
            Screen.Home,
            stableBackDestination(
                Screen.Streams(
                    target = StreamsTarget(
                        contentType = "movie",
                        streamId = "tt0137523",
                        title = "Fight Club",
                        displayName = "Fight Club",
                        season = null,
                        episode = null,
                        resumePositionMs = 0L
                    ),
                    parentId = "movie-550",
                    parentType = "movie",
                    itemPoster = null,
                    returnTo = Screen.Home
                )
            )
        )
        assertEquals(
            "and a one-shot play target is still consumed before a detail page can show again",
            null,
            (
                stableBackDestination(
                    Screen.Detail(
                        type = "movie",
                        id = "550",
                        pendingTarget = StreamsTarget(
                            contentType = "movie",
                            streamId = "tt0137523",
                            title = "Fight Club",
                            displayName = "Fight Club",
                            season = null,
                            episode = null,
                            resumePositionMs = 0L
                        )
                    )
                ) as Screen.Detail
                ).pendingTarget
        )
    }

    // ── the wiring that reads the rule ─────────────────────────────────────

    @Test
    fun `the actor page's back branch asks the rule, and nothing else decides`() {
        assertTrue(
            "the Actor destination still lands on the shared back rule, registered " +
                "where the destination is rather than in the shell's old table",
            source("com/kennyb1201/kbstream/ui/navigation/NavShell.kt")
                .replace(Regex("\\s+"), " ")
                .contains(
                    "onNavigate(NavRoutes.landingOf(entry.toRoute<ActorRoute>().returnRoute))"
                )
        )
        assertTrue(
            "and the rule itself is the single place that keeps an actor-return player",
            navState.contains(
                "is Screen.Player -> if (screen.fromActorReturn) screen " +
                    "else stableBackDestination(screen.returnTo, depth + 1)"
            )
        )
    }

    @Test
    fun `the overlay's cast tap opens the actor page with the session behind it`() {
        assertTrue(
            "the tap reaches this engine through the host's own callback (spec 2026-11-30, " +
                "F1.1) - the optional cast interface let the Exo engine draw dead chips",
            native.contains(
                "override fun onChromeCastPressed(member: PlayerCastMember) = navigateToActor(member)"
            )
        )
        assertTrue(
            "the tap carries the person and the playhead it saved",
            native.contains("putExtra(\"actor_person_id\", member.id)") &&
                native.contains("putExtra(\"actor_resume_position_ms\", currentPosition)")
        )
        assertFalse(
            "and the legacy onCreate band population is gone: the shared bindCast is the " +
                "one population path on both engines (F1.2)",
            native.contains("Populate cast row") ||
                native.contains("itemView.setOnClickListener {")
        )
        assertTrue(
            "and the actor result rebuilds the player as the destination, at that position, " +
                "flagged as an actor return",
            main.contains(
                "\"navigate_actor\" -> { val personId = data.getIntExtra(\"actor_person_id\", -1) " +
                    "val resumePos = data.getLongExtra(\"actor_resume_position_ms\", 0L) " +
                    "if (personId > 0) { screen = Screen.Actor( personId = personId, " +
                    "returnTo = current.copy( startPositionMs = resumePos, fromActorReturn = true ) )"
            )
        )
    }

    // ── what the returned-to player does ───────────────────────────────────

    @Test
    fun `the returned-to playback comes up paused, overlay and all`() {
        assertTrue(
            "the flag reaches the player activity",
            main.contains("putExtra(\"from_actor_return\", current.fromActorReturn)")
        )
        assertTrue(
            "which reads it",
            native.contains("fromActorReturn = intent.getBooleanExtra(\"from_actor_return\", false)")
        )
        assertTrue(
            "starts paused at the resume position instead of auto-playing",
            // Round 5 F2 made this the DEFAULT a rebuild may override with the
            // session's own intent, so the actor-return half is the default's
            // expression rather than the builder's literal.
            native.contains("val restorePlayWhenReady = restoredIntent ?: !fromActorReturn") &&
                native.contains("playWhenReady = restorePlayWhenReady")
        )
        // The block grew a labelled stop (round 5 F1: the census has to be able
        // to tell this intentional one from the field's), so this asserts the
        // behaviour rather than the old one-line literal.
        val actorReturnPause = native
            .substringAfter("if (fromActorReturn && !actorReturnOverlayShown) {")
            .substringBefore("Player.STATE_ENDED ->")
        assertTrue(
            "and raises the controls overlay once, the way a manual pause does",
            actorReturnPause.contains("actorReturnOverlayShown = true") &&
                actorReturnPause.contains("exoPlayer?.playWhenReady = false") &&
                actorReturnPause.contains("notePlayWhenReadyFalse(\"actor-return\")") &&
                actorReturnPause.contains("showControls()")
        )
    }

    // ── the route layer ────────────────────────────────────────────────────
    //
    // The in-memory half above was always right; what destroyed it was the
    // write into the navigation graph. `NavRoutes.of` encoded the Actor's
    // returnTo through `encodeScreen`, whose Player branch is `Unit`, so the
    // route said `{"type":"player"}` and both Back paths decoded that as Home.
    // These pin the round trip now that the player rides a live token.

    @Test
    fun `the actor page's player survives the route codec intact`() {
        val page = actorPage(session())

        val route = NavRoutes.of(page)
        assertTrue(
            "the actor page is still a destination, and its returnTo rides as a token",
            route is ActorRoute
        )
        assertEquals(
            "the route rebuilds the page with the session exactly as it was: URL, playhead, " +
                "the actor-return flag and the player's own returnTo",
            page,
            NavRoutes.screenOf(route as ActorRoute)
        )
    }

    @Test
    fun `remote Back decodes the actor route's return to the player, not Home`() {
        val route = NavRoutes.of(actorPage(session())) as ActorRoute

        assertEquals(
            "landingOf runs the shared back rule over the live session, which keeps it",
            session(),
            NavRoutes.landingOf(route.returnRoute)
        )
    }

    @Test
    fun `a stale token lands on Home instead of relaunching anything`() {
        val route = NavRoutes.of(actorPage(session())) as ActorRoute

        // Process death: the registry dies with the process, and the saved
        // route only carries the token.
        ActorReturnRegistry.clear()

        assertEquals(
            "the page renders Home when its token resolves to nothing",
            Screen.Actor(personId = 287, returnTo = Screen.Home),
            NavRoutes.screenOf(route)
        )
        assertEquals(
            "and Back lands on Home, the exact fallback the saver has always had",
            Screen.Home,
            NavRoutes.landingOf(route.returnRoute)
        )
    }

    @Test
    fun `an ordinary player's return is still not encodable`() {
        val route = NavRoutes.of(actorPage(session(fromActorReturn = false))) as ActorRoute

        assertEquals(
            "only a fromActorReturn player rides the live registry; every other player still " +
                "decodes to Home so a route can never relaunch a stream",
            Screen.Actor(personId = 287, returnTo = Screen.Home),
            NavRoutes.screenOf(route)
        )
    }

    @Test
    fun `launching the returned-to player consumes its registry entry`() {
        assertTrue(
            "the seam's player arm takes the actor page's live return when that session is " +
                "launched - reading it is not consuming it, so the launch is the one event " +
                "that ends the hand-off (mirrors detailArrival)",
            source("com/kennyb1201/kbstream/ui/navigation/NavSeam.kt")
                .replace(Regex("\\s+"), " ")
                .contains("ActorReturnRegistry.consume(value)")
        )
    }

    // ── the MPV half of the paused return (spec 2026-11-30, F3) ─────────────

    @Test
    fun `the returned-to MPV session comes up paused over its overlay`() {
        assertTrue(
            "the same flag MainActivity sends reaches the MPV engine",
            main.contains("putExtra(\"from_actor_return\", current.fromActorReturn)")
        )
        assertTrue(
            "which reads it, exactly as the Exo engine does",
            mpv.contains("fromActorReturn = intent.getBooleanExtra(\"from_actor_return\", false)")
        )
        // Order rather than adjacency since spec 2026-12-14 (F3): the source's
        // open clock is armed between the pause and the load, and the rule this
        // pins has never been the two calls touching - it is that the pause is
        // set before mpv opens the file, because mpv auto-plays on loadfile.
        val pauseAt = mpv.indexOf("if (fromActorReturn) view.setPaused(true)")
        val loadAt = mpv.indexOf("loadMpv(", pauseAt)
        assertTrue(
            "and pauses the surface before the session's first load - mpv auto-plays on " +
                "loadfile, so a pause set after it would let the file start",
            pauseAt >= 0 && loadAt > pauseAt
        )
        val actorReturnArm = mpv
            .substringAfter("if (fromActorReturn && !actorReturnOverlayShown) {")
            .substringBefore("// The splash follows")
        assertTrue(
            "and raises the controls once per session, the way a manual pause does",
            actorReturnArm.contains("actorReturnOverlayShown = true") &&
                actorReturnArm.contains("surface?.setPaused(true)") &&
                actorReturnArm.contains("showControls()")
        )
    }

    @Test
    fun `an actor return never asks the watch history where to start`() {
        assertTrue(
            "the position the cast tap saved is authoritative, including 0 - the history " +
                "read would otherwise resume somewhere the viewer was not",
            mpv.contains("!fromActorReturn && PlaybackResume.mayResumeFromHistory(")
        )
    }

    // ── what is not persisted ──────────────────────────────────────────────
    @Test
    fun `a restored actor page still refuses to relaunch the saved player`() {
        val saved = encodeScreen(actorPage(session()))

        assertFalse(
            "the URL is never written, so a restore cannot relaunch a stream that may be dead",
            saved.getJSONObject("returnTo").has("url")
        )
        assertEquals(
            "and the restored actor page falls back to Home as it always did",
            Screen.Actor(personId = 287, returnTo = Screen.Home),
            decodeScreen(saved)
        )
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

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

    private companion object {
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
        const val NAV_STATE = "com/kennyb1201/kbstream/NavStateSerialization.kt"
        const val NATIVE = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
    }
}
