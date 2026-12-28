package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The overlay badge fix's wiring (spec 2026-12-11, overlay badges, F1-F3).
 *
 * The rules and the helper are unit tested; what is left is where they are
 * called. Both engines must use the SAME catch-up at every site that adopts a
 * source, the one-row resolve must run through the engine's session off Main,
 * and the played-link replay must stop stripping chips.
 */
class OverlayBadgeWiringContractTest {

    private val native: String by lazy { read("ui/player/NativePlayerActivity.kt") }
    private val mpv: String by lazy { read("ui/player/MpvPlayerActivity.kt") }
    private val chrome: String by lazy { read("ui/player/PlayerChrome.kt") }
    private val engine: String by lazy { read("data/badges/StreamBadges.kt") }
    private val helper: String by lazy { read("ui/player/PlayerBadgeCatchUp.kt") }
    private val played: String by lazy { read("data/player/PlayedLinkCache.kt") }

    private fun flat(src: String): String = src.replace(Regex("\\s+"), " ")

    private fun occurrences(src: String, needle: String): Int =
        Regex(Regex.escape(needle)).findAll(src).count()

    @Test
    fun `both engines share one catch-up at every source adoption`() {
        listOf("Exo" to native, "MPV" to mpv).forEach { (engineName, src) ->
            assertEquals(
                "$engineName must kick the catch-up at its launch, switch and adopt sites",
                3,
                occurrences(src, "overlayBadges.sourceChanged(")
            )
            assertTrue(
                "$engineName must use the shared helper, not its own copy",
                src.contains("PlayerBadgeCatchUp(")
            )
            assertTrue(
                "$engineName must resolve through the engine's one-row entry point",
                src.contains("StreamBadgeEngine.badgesFor(applicationContext, stream)")
            )
            assertTrue(
                "$engineName must repaint after the result lands",
                src.contains("currentBadges = resolved")
            )
        }
        assertTrue(
            "the MPV overlay repaints its badge row through the chrome",
            mpv.contains("chrome?.refreshBadges()")
        )
        assertTrue(
            "and the Exo overlay through its own render path",
            native.contains("renderSourceBadges()")
        )
    }

    @Test
    fun `the one-row resolve reuses the session pack and stays off Main`() {
        val badgesFor = flat(engine).substringAfter("suspend fun badgesFor(context: Context, stream: Stream)")
            .substringBefore("// The match itself")
        assertTrue(
            "the compile cache and matcher are the fetch's own: $badgesFor",
            badgesFor.contains("session(context)") &&
                badgesFor.contains("badgeSession.apply(listOf(stream))")
        )
        assertTrue(
            "and the hop is inside the entry point",
            badgesFor.contains("withContext(Dispatchers.Default)")
        )
        assertTrue(
            "no pack means the incoming list is returned untouched",
            badgesFor.contains("if (badgeSession.filterCount() == 0) return@withContext stream.badges")
        )
        assertTrue(
            "the Cached chip is re-attached after the pack replaces the list",
            badgesFor.contains("OverlayBadgeRules.mergeWithCached(pack, stream.badges)")
        )
    }

    @Test
    fun `the catch-up never blocks playback and never clears a row`() {
        assertTrue(
            "the work is fire and forget",
            helper.contains("scope.launch {")
        )
        assertTrue(
            "a superseded result is dropped by url and generation",
            helper.contains("OverlayBadgeRules.stillCurrent(ticket, generation, url, currentUrl())")
        )
        assertTrue(
            "an incoming pack-badged row skips the resolve",
            helper.contains("if (OverlayBadgeRules.hasPackBadges(stream.badges))")
        )
        assertTrue(
            "an empty answer leaves the row alone",
            helper.contains("if (resolved.isNullOrEmpty())") &&
                !helper.contains("apply(emptyList())")
        )
        assertTrue(
            "the trace line is the one a paste reads",
            helper.contains("overlay.badges resolved=") &&
                helper.contains("ms=") &&
                helper.contains("keptCached=")
        )
    }

    @Test
    fun `the overlay repaint touches the badge row alone`() {
        val refresh = flat(chrome).substringAfter("fun refreshBadges()")
            .substringBefore("/**")
        assertTrue(
            "no logo request and no focus change ride a badge repaint: $refresh",
            refresh.contains("PickerAdapter.bindBadgeRow(it, host.chromeTitleInfo().badges)")
        )
        assertFalse(
            "refreshTitle re-issues the logo, so the badge-only path must not call it",
            refresh.contains("refreshTitle")
        )
    }

    @Test
    fun `a played-link replay keeps the chips it stored`() {
        assertTrue(
            "the cache stores the row's badges",
            flat(played).contains("val badges: List<CachedBadge> = emptyList()")
        )
        assertTrue(
            "and rebuilds them on a replay",
            flat(played).contains("badges = badges.map { badge -> StreamBadge(")
        )
        assertFalse(
            "the replay no longer rebuilds a row with an empty badge list",
            flat(played).contains(
                "headers = headers.takeIf { it.isNotEmpty() }, badges = emptyList()"
            )
        )
    }

    @Test
    fun `the release name reaches the overlay on the row it is handed`() {
        // Spec 2026-12-14, F2/F3. An Instant row's pack chips are matched from
        // the row's TEXT, and once the link is a CDN address the release name is
        // the only text it has. Three places dropped it: the resolve cleared the
        // filename, the launch payload never carried it, and the player's parse
        // never read it - so the overlay resolved an add-on label and nothing
        // else, and the row kept its lone Cached chip.
        val resolve = read("data/debrid/TorBoxResolve.kt")
        assertTrue(
            "the resolve must keep the server's filename hint",
            !flat(resolve).contains("behaviorHints = stream.behaviorHints?.copy(filename = null)")
        )
        assertTrue(
            "and it must say why",
            resolve.contains("The filename is kept too (spec 2026-12-14, F3)")
        )
        val launch = read("MainActivity.kt")
        val extras = read("ui/player/PlayerSourceExtras.kt")
        assertTrue(
            "the launch payload must carry it",
            flat(launch).contains("sourcesJsonForLaunch(") &&
                flat(extras).contains(
                    "stream.behaviorHints?.filename ?.takeIf { it.isNotBlank() } ?.let { put(\"filename\", it) }"
                )
        )
        assertTrue(
            "and the shared player parse must read it back",
            flat(read("ui/player/PlayerSourceExtras.kt"))
                .contains("filename = optString(\"filename\", \"\").ifBlank { null }")
        )
        // Item 5 of the audit: the Exo engine used to hold a second, hand-rolled
        // copy of this parse - the copy a new payload field gets missed in. It
        // now reads the payload through the one parser, so the field above is
        // the only place it is read and the two engines cannot disagree.
        assertTrue(
            "the Exo engine must read the shared parser, not its own copy",
            flat(native).contains(
                "val parsedSources = parseSourcesJson( intent.playerPayload(this, \"sources_json\"), " +
                    "intent.playerPayload(this, \"source_addons\") )"
            )
        )
        assertFalse(
            "and it must not rebuild rows from the payload by hand",
            flat(native).contains("val arr = JSONArray(sourcesJson)")
        )
        assertTrue(
            "the catch-up must not bail on a row with no link",
            !flat(helper).contains("val url = stream.url?.takeIf { it.isNotBlank() } ?: return")
        )
        assertTrue(
            "the matcher must read the ranker's own evidence list",
            flat(read("data/badges/BadgeSession.kt"))
                .contains("val candidates = BadgeCandidateText.of(stream)")
        )
    }

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$path")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $path")
    }
}
