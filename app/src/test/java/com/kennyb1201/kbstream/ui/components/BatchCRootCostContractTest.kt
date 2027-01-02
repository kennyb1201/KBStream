package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C: per-card costs, root-scope isolation, cache windows, prefs warm. */
class BatchCRootCostContractTest {

    @Test
    fun `cards read the hoisted menu label bundle, not a default-argument getString`() {
        val card = read("ui/components/KBCard.kt")
        assertTrue(
            "KBCard takes a nullable label and reads the host bundle",
            card.contains("semanticsMoreActionsLabel: String? = null") &&
                card.contains("posterMoreActionsLabel()")
        )
        assertFalse("KBCard must not evaluate PosterMenuText per execution", card.contains("PosterMenuText.moreActions()"))

        val touch = read("ui/components/touch/TouchCard.kt")
        assertTrue(
            "TouchCard reads the same hoisted bundle",
            touch.contains("semanticsMoreActionsLabel: String? = null") &&
                touch.contains("posterMoreActionsLabel()")
        )
        assertFalse("TouchCard must not evaluate PosterMenuText per execution", touch.contains("PosterMenuText.moreActions()"))

        val env = read("ui/components/PosterTileEnv.kt")
        assertTrue(
            "PosterTileHost provides the one label bundle and eye toggle",
            env.contains("internal val LocalPosterMenuLabels") &&
                env.contains("LocalPosterMenuLabels provides menuLabels") &&
                env.contains("LocalPosterTileEyeBadgeEnabled provides eyeBadgeEnabled")
        )

        val model = read("ui/components/PosterMenuModel.kt")
        assertTrue("bundle carries moreActions", model.contains("val moreActions: String = \"More actions\""))

        val semantics = read("ui/components/PosterCardMenuSemantics.kt")
        assertTrue(
            "both card menu paths read the hoisted bundle",
            semantics.contains("val labels = LocalPosterMenuLabels.current") &&
                !semantics.contains("val labels = rememberPosterMenuLabelBundle()")
        )
    }

    @Test
    fun `reminder membership does not copy the StringSet and the card path uses host state`() {
        val store = read("data/notifications/AirReminderStore.kt")
        assertTrue(
            "isFlagged reads membership directly",
            store.contains("prefs.getStringSet(KEY_FLAGGED, emptySet())?.contains(showId) == true")
        )
        assertFalse("no full-set copy on the membership check", store.contains("showId in flagged()"))

        val host = read("ui/components/PosterMenuHost.kt")
        assertTrue(
            "host caches the flagged snapshot per store revision",
            host.contains("fun isReminderFlagged(context: android.content.Context, showId: String): Boolean") &&
                host.contains("reminderFlagsRevision != current")
        )

        val semantics = read("ui/components/PosterCardMenuSemantics.kt")
        assertTrue(
            "card semantics asks the host, not a per-card store read",
            semantics.contains("host.isReminderFlagged(context, reminderShowId)") &&
                !semantics.contains("AirReminderStore(context).isFlagged(reminderShowId)")
        )
    }

    @Test
    fun `eye badge pref is read off the card path via the host value`() {
        listOf(
            "ui/components/PosterCard.kt",
            "ui/components/LandscapeCard.kt",
            "ui/components/touch/TouchPosterCard.kt",
            "ui/components/touch/TouchLandscapeCard.kt"
        ).forEach { path ->
            val card = read(path)
            val hostFallback = card.contains("remember(syncedRevision, hostEyeBadge) {") &&
                card.contains("hostEyeBadge ?: AppPreferences.getPosterPartialWatchBadge(context)")
            val lazyFallback = card.contains("hostEyeBadge ?: remember(syncedRevision) {") &&
                card.contains("AppPreferences.getPosterPartialWatchBadge(context)")
            assertTrue(
                "$path reads the host eye toggle and only falls back under remember(syncedRevision)",
                card.contains("LocalPosterTileEyeBadgeEnabled.current") &&
                    (hostFallback || lazyFallback)
            )
        }
        val env = read("ui/components/PosterTileEnv.kt")
        assertTrue(
            "PosterTileHost computes the eye toggle once",
            env.contains("val eyeBadgeEnabled = remember(revision, context) {") &&
                env.contains("AppPreferences.getPosterPartialWatchBadge(context)")
        )
    }

    @Test
    fun `Home Detail and Search hold watched state unread at root`() {
        val home = read("ui/home/HomeScreen.kt")
        assertTrue(
            "Home root holds State objects and stable watched lambdas",
            home.contains("val watchedKeysState = viewModel.watchedKeys.collectAsStateWithLifecycle()") &&
                home.contains("val partialWatchedKeysState = viewModel.partialWatchedKeys.collectAsStateWithLifecycle()") &&
                home.contains("val isWatched: (MetaPreview) -> Boolean =") &&
                home.contains("onWatched = onWatched")
        )
        assertFalse(
            "Home root no longer delegates watchedKeys",
            home.contains("val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()")
        )
        assertTrue(
            "Home's hide-watched filter is a derived state over the unread State",
            home.contains("val rails by remember(railsAfterHiddenTitles, hideWatchedOnRails, watchedKeysState) {") &&
                home.contains("derivedStateOf {")
        )

        val detail = read("ui/detail/DetailScreen.kt")
        assertTrue(
            "Detail root holds the marker State objects unread",
            detail.contains("val watchedKeysState = viewModel.watchedKeys.collectAsStateWithLifecycle()") &&
                detail.contains("val resolvedPosterIdsState = viewModel.resolvedPosterIds.collectAsStateWithLifecycle()") &&
                detail.contains("val completedEpisodeIdsState = viewModel.completedEpisodeIds.collectAsStateWithLifecycle()")
        )
        assertFalse(
            "Detail root no longer delegates watchedKeys",
            detail.contains("val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()")
        )

        val search = read("ui/search/SearchScreen.kt")
        assertTrue(
            "Search root holds merged marker State objects and filters derived",
            search.contains("val watchedKeysState = viewModel.watchedKeys.collectAsStateWithLifecycle()") &&
                search.contains("val resolvedIdsState = viewModel.resolvedIds.collectAsStateWithLifecycle()") &&
                search.contains("val results by remember(resultsRaw, resolvedIdsState, hiddenTitleKeys) {") &&
                search.contains("AddonRailTitle(")
        )
        assertFalse(
            "Search root no longer delegates watchedKeys",
            search.contains("val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()")
        )
        assertFalse(
            "Search root no longer collects the screensaver inputs",
            search.contains("val screensaverRails by screensaverHomeViewModel.rails.collectAsStateWithLifecycle()")
        )
        assertTrue(
            "the add-on rail title owns the synced-pref read in its own scope",
            search.contains("private fun AddonRailTitle(") &&
                search.contains("PrefsPayloadApplier.revision.collectAsStateWithLifecycle()") &&
                search.contains("remember(syncedRevision) {")
        )
    }

    @Test
    fun `sync revision is deferred while a walk is active`() {
        val env = read("ui/components/PosterTileEnv.kt")
        assertTrue(
            "tile revision waits for motion to settle",
            env.contains("while (UiFrameTrace.inWalkWindow() || walkQuiet.isQuiet()) {") &&
                env.contains("revision = next")
        )
    }

    @Test
    fun `Browse Search Actor and Sports carry cache windows and walk arming`() {
        val window = read("ui/components/IdleListCacheWindow.kt")
        assertTrue(
            "rail rows get the shrunk window and Sports gets a seeded idle grid",
            window.contains("object RailRowCacheWindow") &&
                window.contains("calculateAheadWindow(viewport: Int): Int = viewport / 4") &&
                window.contains("fun rememberRailRowListState(") &&
                window.contains("fun rememberSeededIdleLazyGridState(")
        )
        val rail = read("ui/components/RailCardLanding.kt")
        assertTrue("RailRow defaults to the shrunk row window", rail.contains("rememberRailRowListState()"))

        listOf(
            "ui/browse/BrowseRailSeeAll.kt" to "browse",
            "ui/search/SearchScreen.kt" to "search",
            "ui/actor/ActorScreen.kt" to "actor",
            "ui/sports/SportsHubScreen.kt" to "sports"
        ).forEach { (path, label) ->
            val src = read(path)
            assertTrue(
                "$path meters its scroll and D-pad walk with $label",
                src.contains("TrackScrollFrames(label = \"$label\"") &&
                    src.contains("TrackFocusSteps(label = \"$label\"")
            )
            assertFalse(
                "$path must not create a raw list state",
                Regex("rememberLazyListState\\(").containsMatchIn(src)
            )
            assertFalse(
                "$path must not create a raw grid state",
                Regex("rememberLazyGridState\\(").containsMatchIn(src)
            )
        }
        assertTrue(
            "the browse grid takes the idle window",
            read("ui/browse/BrowseRailSeeAll.kt").contains("rememberIdleLazyGridState()")
        )
        assertTrue(
            "the picker grid takes the idle window",
            read("ui/search/PickerScreen.kt").contains("rememberIdleLazyGridState()")
        )
    }

    @Test
    fun `prefs first touch never blocks the composition thread`() {
        val prefs = read("data/settings/prefs/DataStorePrefs.kt")
        assertTrue(
            "main-thread first touch decodes through the bounded warm dispatcher instead of runBlocking",
            prefs.contains("private fun onCompositionThread(): Boolean") &&
                prefs.contains("if (onCompositionThread()) {") &&
                prefs.contains("Prefs.enqueueWarm(this)")
        )
        val app = read("MainApplication.kt")
        assertTrue("startup warms every existing prefs store off main", app.contains("Prefs.warmAll(this)"))
        val profile = read("data/sync/ProfileManager.kt")
        assertTrue(
            "profile switch warms the newly active profile prefs",
            profile.contains("AppPreferences.warm(context)")
        )
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
