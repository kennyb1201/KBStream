package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A trailer plays no subtitles, and the player names it (2026-12-07).
 *
 * Two field reports, one launch shape: the fullscreen trailer sometimes showed
 * subtitles - usually the wrong ones - and its title read "Trailer" for every
 * video a title has.
 *
 * The subtitles were not a picker accident. The player had no trailer concept at
 * all in the subtitle stack: the READY pass armed an embedded caption from the
 * global mode/language, the bridge re-armed one on every later READY, and when
 * the file carried nothing the auto-fetch asked OpenSubtitles for a title called
 * "Trailer" - some other film's subtitles, attached to a two-minute clip. So the
 * contract is a SET of gates, pinned here because there is no player in CI:
 *
 *  1. one trailer fact, read from the extra and never guessed from the name or
 *     a blank parent;
 *  2. text disabled before it can arm, and nothing (bridge, fetch, prefetch,
 *     sidecar, addon, picker, search, attach, ASS claim) able to re-arm it;
 *  3. no subtitle control in either engine, and none in the panel;
 *  4. the inline hero player text-disabled on every mount;
 *  5. MPV honors the same rule after an engine switch;
 *  6. the display name is carried into `item_name` with no parent id.
 *
 * Read out of the source, the way the app's other contracts are.
 */
class TrailerSubtitlePolicyContractTest {

    private val exo = flat(EXO)
    private val mpv = flat(MPV)
    private val bridge = flat(BRIDGE)
    private val chrome = flat(CHROME)
    private val panel = flat(PANEL)
    private val home = flat(HOME)
    private val launch = flat(LAUNCH)
    private val menu = flat(MENU)

    // ── F1: one fact ──────────────────────────────────────────────

    @Test
    fun `the trailer fact is read from the extra, not from the name or a blank parent`() {
        assertTrue(
            "the Exo session derives it once, from the trailer video id",
            exo.contains("isTrailerSession = trailerVideoId != null")
        )
        assertTrue(
            "and MPV reads the same extra the handoff forwards",
            mpv.contains("isTrailerSession = intent .getStringExtra(TrailerPlayerLauncher.EXTRA_TRAILER_VIDEO_ID)")
        )
        assertFalse(
            "never from the name: the player now names the trailer after its title",
            exo.contains("itemName == \"Trailer\"") || mpv.contains("itemName == \"Trailer\"")
        )
        assertFalse(
            "and never from a blank parent, which a theme video shares",
            exo.contains("isTrailerSession = parentId.isBlank()")
        )
    }

    // ── F2: the text track cannot be armed ────────────────────────

    @Test
    fun `a trailer disables the text track ahead of the mode and the language`() {
        assertTrue(
            "the trailer branch comes first, and latches the decision",
            exo.contains("if (isTrailerSession) {") &&
                exo.contains("Log.i(\"PLAYER_LANG\", \"Trailer: text track disabled\")")
        )
        assertTrue(
            "the player is BUILT with text disabled, before any track list exists",
            exo.contains("if (isTrailerSession) { trackSelectionParameters = trackSelectionParameters .buildUpon() .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)")
        )
        val trailerBranch = exo.indexOf("Trailer: text track disabled")
        val liveBranch = exo.indexOf("Live channel: text track disabled at start")
        assertTrue(
            "and the branch sits BEFORE the live one, so no later branch can undo it",
            trailerBranch >= 0 && liveBranch > trailerBranch
        )
    }

    @Test
    fun `nothing can put a subtitle back on a trailer`() {
        assertTrue(
            "the auto-fetch is unreachable, ahead of reading any preference",
            exo.contains("if (isTrailerSession) return") &&
                exo.contains("if (isLiveChannel || isTrailerSession) return")
        )
        assertTrue(
            "the sidecar restore is skipped on a trailer",
            Regex(
                "if \\(!isLiveChannel && !isTrailerSession[^\\n]*\\) \\{\\s*" +
                    "PlayerTrackMemory\\.rememberedSubtitle"
            ).containsMatchIn(exo)
        )
        assertTrue(
            "the addon bind is skipped too",
            Regex(
                "if \\(!isLiveChannel && !isTrailerSession\\) \\{\\s*" +
                    "addonSubtitleController\\.bind\\("
            ).containsMatchIn(exo)
        )
        listOf(
            "private fun attachExternalSubtitle(" to "attach",
            "private fun startOnlineSubtitleSearch(" to "online search",
            "private fun downloadOnlineSubtitle(" to "online download",
            "private fun launchExternalSubtitlePicker(" to "file picker",
            "private fun applyChosenSubtitleLanguage(" to "panel language",
            "private fun showPicker(" to "picker"
        ).forEach { (declaration, label) ->
            val at = exo.indexOf(declaration)
            assertTrue("Exo $label must exist", at >= 0)
            val body = exo.substring(at, minOf(at + 2_000, exo.length))
            assertTrue(
                "the trailer guard must come first in the $label entry point",
                body.contains("isTrailerSession) return")
            )
        }
        val claim = exo.indexOf("private fun assOverlayClaimsSelection()")
        assertTrue("the ASS overlay's claim check must exist", claim >= 0)
        assertTrue(
            "and the ASS overlay claims no track on a trailer",
            exo.substring(claim, minOf(claim + 400, exo.length))
                .contains("if (isTrailerSession) return false")
        )
    }

    // ── F2, bridge half ───────────────────────────────────────────

    @Test
    fun `the bridge hard-disables text and arms none of its remembered passes`() {
        assertTrue(
            "loadFor takes the trailer fact",
            bridge.contains("isTrailer: Boolean = false")
        )
        assertTrue(
            "the ready pass disables text and returns before the mode, the language and the memory",
            bridge.contains("if (trailer) { applyLanguage(player, C.TRACK_TYPE_TEXT, \"\") return }")
        )
        assertTrue(
            "a remembered subtitle pick is never re-applied",
            bridge.contains("private fun applyRememberedSubtitleTrack(player: Player?): Boolean { if (player == null) return false")
        )
        assertTrue(
            "and the fall-through arms nothing",
            bridge.contains("if (live) return if (trailer) return")
        )
        assertTrue(
            "the Exo session passes it",
            exo.contains("isTrailer = isTrailerSession")
        )
    }

    // ── F3: no control ────────────────────────────────────────────

    @Test
    fun `the subtitle control leaves the bar in both engines, and the panel row with it`() {
        assertTrue(
            "the chrome can hide it, the way it hides Episodes",
            chrome.contains("fun setSubtitlesAvailable(available: Boolean)") &&
                chrome.contains("val button = subtitleButton ?: return")
        )
        assertTrue("the Exo session hides it", exo.contains("chrome?.setSubtitlesAvailable(false)"))
        assertTrue("and MPV hides it", mpv.contains("if (isTrailerSession) chrome?.setSubtitlesAvailable(false)"))
        assertTrue(
            "the settings panel's subtitle row is not built for a trailer",
            panel.contains(
                "if (!PlayerTrackBridge.isTrailerSession) { " +
                    "column.addView(label(context.getString(R.string.player_subtitles), topMarginDp = 10))"
            )
        )
    }

    // ── F4: inline ────────────────────────────────────────────────

    @Test
    fun `the pooled inline trailer player starts text-disabled on every mount`() {
        assertTrue(
            "the pooled player is told, per mount, not once at build",
            home.contains("exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters .buildUpon() .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)")
        )
        assertTrue(
            "and the view's cue surface is hidden with it",
            home.contains("subtitleView?.visibility = android.view.View.GONE")
        )
    }

    // ── F5: MPV ───────────────────────────────────────────────────

    @Test
    fun `MPV forces sid=no and fetches nothing`() {
        assertTrue(
            "the open-time options carry OFF, not the global preference",
            mpv.contains("if (isTrailerSession) { SubtitleModeRules.OFF } else { AppPreferences.getSubtitleMode(this) }")
        )
        assertTrue(
            "and no slang is handed to the demuxer",
            mpv.contains("if (isTrailerSession) \"\" else effectiveSubtitleLanguage()")
        )
        assertTrue(
            "every file load clears the selection",
            mpv.contains("if (isTrailerSession) { // A trailer plays NO subtitles") &&
                mpv.contains("view.clearSubtitles()")
        )
        val fetch = mpv.indexOf("private fun maybeAutoFetchSubtitle()")
        assertTrue("MPV's auto-fetch must exist", fetch >= 0)
        assertTrue(
            "the auto-fetch is unreachable in a trailer",
            mpv.substring(fetch, minOf(fetch + 600, mpv.length))
                .contains("if (isTrailerSession) return")
        )
        assertTrue(
            "offers are never discovered, and no download is taken",
            mpv.contains("if (isTrailerSession) return") &&
                mpv.contains("private fun downloadAddonSubtitle(offer: SubtitleEntry) { if (isTrailerSession) return")
        )
    }

    // ── F6: the name ──────────────────────────────────────────────

    @Test
    fun `the composed name is what the player is given, with no parent id`() {
        assertTrue(
            "the launcher composes it from the title and TMDB's video name",
            launch.contains("putExtra(\"item_name\", displayName(titleName, videoName))") &&
                launch.contains("videoName = video?.name")
        )
        assertTrue(
            "the trailer extras are untouched",
            launch.contains("putExtra(\"parent_type\", \"movie\")")
        )
        assertFalse(
            "and naming the trailer still does NOT make it a playback session",
            launch.contains("putExtra(\"parent_id\"")
        )
        assertTrue(
            "the long-press menu takes a title, and passes it on",
            menu.contains("titleName: String?,") && menu.contains("titleName = titleName")
        )
    }

    @Test
    fun `every trailer launch site names its title`() {
        LAUNCH_SITES.forEach { relative ->
            val text = flat(relative)
            val calls = Regex("""trailerMenuAction\(""").findAll(text).count()
            if (calls == 0) return@forEach
            val titles = Regex("""titleName = """).findAll(text).count()
            assertTrue(
                "$relative calls trailerMenuAction $calls time(s) but names the title $titles time(s) - " +
                    "a caller without one falls back to the bare word \"Trailer\"",
                titles >= calls
            )
        }
        assertTrue(
            "the TV Detail header/media row names it",
            flat("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")
                .contains("titleName = tmdbDetail?.title ?: tmdbDetail?.name")
        )
        assertTrue(
            "and so does the phone's Detail media row",
            flat("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")
                .contains("titleName = tmdbDetail?.title ?: tmdbDetail?.name")
        )
    }

    private fun flat(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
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
        error("could not find src/main/java from ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val EXO = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val BRIDGE = "com/kennyb1201/kbstream/ui/player/PlayerTrackBridge.kt"
        const val CHROME = "com/kennyb1201/kbstream/ui/player/PlayerChrome.kt"
        const val PANEL = "com/kennyb1201/kbstream/ui/player/PlayerPanelSection.kt"
        const val HOME = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val LAUNCH = "com/kennyb1201/kbstream/ui/detail/DetailTrailerLaunch.kt"
        const val MENU = "com/kennyb1201/kbstream/ui/components/PosterContextMenu.kt"

        val LAUNCH_SITES = listOf(
            "com/kennyb1201/kbstream/ui/collection/CollectionScreen.kt",
            "com/kennyb1201/kbstream/ui/studio/StudioScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/BrowseSectionsMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/CatalogGridScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/CollectionScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/tag/TagScreen.kt",
            "com/kennyb1201/kbstream/ui/decade/DecadeScreen.kt",
            "com/kennyb1201/kbstream/ui/search/SearchScreen.kt",
            "com/kennyb1201/kbstream/ui/home/CatalogGridScreen.kt"
        )
    }
}
