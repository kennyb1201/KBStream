package com.kennyb1201.kbstream.ui.navigation

import android.content.Context
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import androidx.navigation.testing.TestNavHostController
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import com.kennyb1201.kbstream.Screen
import com.kennyb1201.kbstream.decodeScreen
import com.kennyb1201.kbstream.encodeScreen
import com.kennyb1201.kbstream.stableBackDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A drill-down opened from a Detail comes back to that Detail (spec 2026-11-30,
 * production-chip Back, F0).
 *
 * The report: on a Detail page, tapping a production-company chip and pressing
 * Back landed on Home instead of the title. The actor and genre chips on the
 * SAME page share that returnTo, and so does every other drill-down a Detail
 * opens (decade, collection, catalog grid, KB folder, year in review, the Trakt
 * connect page, More Like This).
 *
 * This test deliberately goes through the link no source pin could exercise:
 * `NavRoutes.of(screen)` -> a REAL `NavController` navigating the REAL
 * type-safe route string -> `entry.toRoute<StudioRoute>()` -> `screenOfEntry` /
 * `landingOf`. Calling `encodeScreen`/`decodeScreen` directly would have been
 * easier and would have proven nothing new: the codec round-trips in
 * isolation, and the suspicion was navigation-compose's route serialization.
 *
 * F0's answer: the route was innocent. `encodeScreen` writes the screen KIND
 * under `"type"` and the Detail branch wrote the MEDIA type under the same key,
 * overwriting `{"type":"detail"}` with `{"type":"movie"}`. `decodeScreen`
 * switches on that key, so its `"detail"` arm was unreachable and every
 * returned-to Detail decoded to Home - which is exactly what Back landed on.
 * The fixture below is the realistic payload the field title would have
 * carried: TMDB art URLs and an overview with `?`, `&`, quotes and unicode.
 * (V5 still names the title the tester used; this pin is data-independent.)
 *
 * The Detail's media type now rides under `"mediaType"`, so both Back paths -
 * the destination's `landingOf(returnRoute)` and the arm's
 * `stableBackDestination(current.returnTo)` - read the same Detail the chip was
 * pressed on, and the route's own durable fallback (process death) carries it
 * too, with no transient slot involved.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DrillDownReturnToRouteContractTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /**
     * The Detail the chips sit on, as TMDB hands it over. The overview is
     * deliberately hostile: a question mark, an ampersand, double quotes,
     * an em dash, a percent sign and non-Latin text. A bare Detail would pass
     * vacuously.
     */
    private fun detail() = Screen.Detail(
        type = "movie",
        id = "550",
        itemPoster = "https://image.tmdb.org/t/p/w500/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg",
        itemBackdrop = "https://image.tmdb.org/t/p/original/hZkgoQYus5vegHoetLkCJzb17zJ.jpg",
        itemClearLogo = "https://image.tmdb.org/t/p/original/7pC0G0q3m2K9tXk0rG3Y3cJ0yXa.png",
        itemOverview = "A ticking-time-bomb insomniac & soap salesman \"meet\" — " +
            "who's to say? 100% chaos, ½ of it in 東京.",
        returnTo = Screen.Home
    )

    /**
     * A controller over the real type-safe graph: the four destinations these
     * tests need, registered with the same `composable<T>` builder the shell
     * uses, so the route pattern, its argument parsing and `toRoute` are the
     * library's own. No NavHost is composed - this test only needs the route
     * string the controller builds and parses, not a screen.
     */
    private fun controller(): TestNavHostController =
        TestNavHostController(context).apply {
            navigatorProvider.addNavigator(ComposeNavigator())
            setGraph(
                navigatorProvider.navigation(startDestination = HomeRoute) {
                    composable<HomeRoute> { }
                    composable<StudioRoute> { }
                    composable<ActorRoute> { }
                    composable<TagRoute> { }
                    composable<CatalogGridRoute> { }
                },
                null
            )
        }

    /** Navigates the real route and hands back the entry the shell would render. */
    private fun navigateTo(page: Screen): NavBackStackEntry {
        val route = NavRoutes.of(page)
        assertTrue("${page::class.simpleName} has no route: the seam cannot reach it", route != null)
        val controller = controller()
        controller.navigate(route!!)
        return requireNotNull(controller.currentBackStackEntry) {
            "the navigation left no current entry"
        }
    }

    // ── the three drill-downs a Detail opens ───────────────────────────────

    @Test
    fun `a studio page opened from a Detail comes back to that Detail`() {
        val detail = detail()
        val studio = Screen.Studio(
            id = 420,
            name = "Marvel Studios",
            isNetwork = false,
            networkOrCompanyId = 420,
            returnTo = detail
        )

        val entry = navigateTo(studio)
        val route = entry.toRoute<StudioRoute>()

        // This is the process-death path as well as remote Back: returnRoute
        // is the whole durable carriage, and no in-memory slot takes part in
        // this assertion - so the Detail survives with nothing but the route.
        assertEquals(
            "remote Back decodes the route's returnRoute to the Detail the chip was pressed on",
            detail,
            NavRoutes.landingOf(route.returnRoute)
        )
        assertEquals(
            "the header arrow's returnTo is that same Detail",
            detail,
            stableBackDestination((NavRoutes.screenOfEntry(entry) as Screen.Studio).returnTo)
        )
        assertEquals(
            "screenOf(of(x)) is x: the NavRoutes promise, exercised for a drill-down",
            studio,
            NavRoutes.screenOfEntry(entry)
        )
    }

    @Test
    fun `an actor page opened from a Detail comes back to that Detail`() {
        val detail = detail()
        val actor = Screen.Actor(personId = 287, returnTo = detail)

        val entry = navigateTo(actor)
        val route = entry.toRoute<ActorRoute>()

        assertEquals(
            "the actor chip's Back is the Detail, not Home",
            detail,
            NavRoutes.landingOf(route.returnRoute)
        )
        assertEquals(
            "and the page it renders carries the same Detail",
            actor,
            NavRoutes.screenOfEntry(entry)
        )
    }

    @Test
    fun `a tag page opened from a Detail comes back to that Detail`() {
        val detail = detail()
        val tag = Screen.Tag(id = 28, name = "Action", isKeyword = false, returnTo = detail)

        val entry = navigateTo(tag)
        val route = entry.toRoute<TagRoute>()

        assertEquals(
            "the genre chip's Back is the Detail, not Home",
            detail,
            NavRoutes.landingOf(route.returnRoute)
        )
        assertEquals(
            "and the page it renders carries the same Detail",
            tag,
            NavRoutes.screenOfEntry(entry)
        )
    }

    // ── the F0 finding, pinned where it is cheap to read ───────────────────

    @Test
    fun `the Detail's media type cannot overwrite the screen kind`() {
        val saved = encodeScreen(detail())

        assertEquals(
            "the codec's kind key names the screen: a returned-to Detail has to decode as a Detail",
            "detail",
            saved.optString("type")
        )
        assertEquals(
            "the media type rides under its own key",
            "movie",
            saved.optString("mediaType")
        )
        assertEquals(
            "so the saved screen is the Detail it was encoded from, art and overview included",
            detail(),
            decodeScreen(saved)
        )

        // The same collision existed on a catalog grid, whose rail type is also
        // called `type`; it is the same fix and the same kind of assertion.
        val grid = encodeScreen(
            Screen.CatalogGrid(
                title = "Action",
                addonName = "Addon",
                catalogId = "action",
                type = "movie"
            )
        )
        assertEquals("catalogGrid", grid.optString("type"))
        assertEquals("movie", grid.optString("mediaType"))
    }

    @Test
    fun `a pinned list grid carries its pin through the route and the saved state`() {
        val grid = Screen.CatalogGrid(
            title = "Weekend Movies",
            addonName = "",
            pinSource = "TRAKT_LIST",
            pinId = "weekend",
            returnTo = Screen.Home
        )

        val entry = navigateTo(grid)
        assertEquals(
            "the type-safe route keeps the pin identity",
            grid,
            NavRoutes.screenOfEntry(entry)
        )

        val saved = encodeScreen(grid)
        assertEquals("TRAKT_LIST", saved.optString("pinSource"))
        assertEquals("weekend", saved.optString("pinId"))
        assertEquals(
            "a restore reopens the same pinned list, not the catalog fallback",
            grid,
            decodeScreen(saved)
        )
    }
}
