package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Subtitle Batch B contract: gates and races (B1-B6), both in-app engines.
 *
 * The activity wiring has no JVM harness, so this pins the shape and ordering:
 * a blank language never searches, per-title memory drives all three fetch
 * paths, auto-fetch re-checks viewer intent before attaching, addon discovery
 * precedes OpenSubtitles, kids/live hide the SEARCH/OPEN doors, and MPV's
 * trailer panel matches Exo's.
 */
class SubtitleBatchBContractTest {

    private val native by lazy { read(NATIVE) }
    private val mpv by lazy { read(MPV) }
    private val external by lazy { read(EXTERNAL) }
    private val addon by lazy { read(ADDON) }
    private val tvSettings by lazy { read(SETTINGS) }
    private val phoneSettings by lazy { read(MOBILE_SETTINGS) }
    private val mpvSection by lazy { read(MPV_SECTION) }

    @Test
    fun `B1 exo auto-fetch refuses a blank preferred language before latching or searching`() {
        val auto = body(native, "private fun maybeAutoFetchSubtitle() {")
        val guard = auto.indexOf("if (lang.isBlank()) return")
        assertTrue("Exo auto-fetch must gate on a blank language", guard >= 0)
        assertTrue(
            "the blank gate must precede the once-per-session latch",
            guard < auto.indexOf("autoSubtitleFetchTried = true")
        )
        assertTrue(
            "and precede the network search",
            guard < auto.indexOf("SubtitleSearchHelper.search(")
        )
        val mpvAuto = body(mpv, "private fun maybeAutoFetchSubtitle() {")
        assertTrue("MPV keeps its blank-language gate", mpvAuto.contains("if (lang.isBlank()) return"))
        assertTrue(
            "the external handoff keeps its blank-language gate",
            external.contains("if (preferred.isBlank()) return HandoffSubtitle.None(\"no-preference\")")
        )
    }

    @Test
    fun `B2 all three fetch paths read per-title remembered language before global`() {
        listOf(
            "native manual" to body(native, "private fun startOnlineSubtitleSearch() {"),
            "native prefetch" to body(
                native,
                "private fun prefetchNextEpisodeSubtitle(nextSeason: Int, nextEpisode: Int) {"
            ),
            "native auto" to body(native, "private fun maybeAutoFetchSubtitle() {"),
            "mpv manual" to body(mpv, "private fun startOnlineSubtitleSearch() {"),
            "mpv prefetch" to body(
                mpv,
                "private fun prefetchNextEpisodeSubtitle(nextSeason: Int, nextEpisode: Int) {"
            ),
            "mpv auto" to body(mpv, "private fun maybeAutoFetchSubtitle() {")
        ).forEach { (route, source) ->
            val remembered = source.indexOf("PlayerTitlePrefs.get(this, titleKey)?.subtitleLang")
            val global = source.indexOf("AppPreferences.getPreferredSubtitleLanguage(this)")
            assertTrue("$route must read the per-title remembered subtitle language", remembered >= 0)
            assertTrue("$route must fall back to the global preference", global > remembered)
        }
        val externalPreferred = body(external, "private fun preferredSubtitleLanguage(): String =")
        val remembered = externalPreferred.indexOf("PlayerTitlePrefs.get(")
        val global = externalPreferred.indexOf("AppPreferences.getPreferredSubtitleLanguage(this)")
        assertTrue("the external handoff reads title memory first", remembered in 0 until global)
    }

    @Test
    fun `B3 auto-fetch completion re-checks viewer intent before attaching or remembering`() {
        val nativeAuto = body(native, "private fun maybeAutoFetchSubtitle() {")
        assertTrue(nativeAuto.contains("val launchSubtitleChoice = subtitleChoiceSerial"))
        val nativeGuards = Regex(
            "autoFetchIntentStillWanted\\(launchSubtitleChoice, lang\\)"
        ).findAll(nativeAuto).map { it.range.first }.toList()
        val nativeAttaches = Regex("attachExternalSubtitle\\(")
            .findAll(nativeAuto).map { it.range.first }.toList()
        assertEquals("native checks both the prefetch and search paths", 2, nativeGuards.size)
        assertEquals("native has two auto attach paths", 2, nativeAttaches.size)
        assertTrue(
            "native re-checks before the prefetch attach",
            nativeGuards[0] in 0 until nativeAttaches[0]
        )
        assertTrue(
            "native re-checks before the search attach",
            nativeGuards[1] in 0 until nativeAttaches[1]
        )

        val mpvAuto = body(mpv, "private fun maybeAutoFetchSubtitle() {")
        assertTrue(mpvAuto.contains("val launchSubtitleChoice = subtitleChoiceSerial"))
        val mpvGuards = Regex(
            "autoFetchIntentStillWanted\\(launchSubtitleChoice, lang\\)"
        ).findAll(mpvAuto).map { it.range.first }.toList()
        val mpvApplies = Regex("applyDownloadedSubtitle\\(")
            .findAll(mpvAuto).map { it.range.first }.toList()
        assertEquals("mpv checks both the prefetch and search paths", 2, mpvGuards.size)
        assertEquals("mpv has two auto apply paths", 2, mpvApplies.size)
        assertTrue(
            "mpv re-checks before the prefetch apply",
            mpvGuards[0] in 0 until mpvApplies[0]
        )
        assertTrue(
            "mpv re-checks before the search apply",
            mpvGuards[1] in 0 until mpvApplies[1]
        )

        val nativeHelper = body(native, "private fun autoFetchIntentStillWanted(")
        val mpvHelper = body(mpv, "private fun autoFetchIntentStillWanted(")
        listOf("native" to nativeHelper, "mpv" to mpvHelper).forEach { (name, helper) ->
            listOf("subtitleChoiceSerial", "subtitlesOff", "externalSubtitleUri", "return false")
                .forEach { pin ->
                    assertTrue("$name intent guard must check $pin", helper.contains(pin))
                }
            assertTrue("$name intent guard must ignore a matching addon track", helper.contains("addonSubtitle"))
        }
        assertTrue("native OFF and manual picks advance the serial", native.contains("subtitleChoiceSerial++"))
        assertTrue("mpv OFF and manual picks advance the serial", mpv.contains("subtitleChoiceSerial++"))
    }

    @Test
    fun `B4 addon discovery resolves before OpenSubtitles quota is spent`() {
        val nativeAuto = body(native, "private fun maybeAutoFetchSubtitle() {")
        val nativeWait = nativeAuto.indexOf("awaitDiscovery()")
        assertTrue("native waits for addon discovery", nativeWait >= 0)
        assertTrue(nativeAuto.contains("AddonSubtitleSource.DISCOVERY_WAIT_BOUND_MS"))
        assertTrue(
            "native discovery wait precedes prefetch and search",
            nativeWait < nativeAuto.indexOf("SubtitlePrefetch.get(") &&
                nativeWait < nativeAuto.indexOf("SubtitleSearchHelper.search(")
        )
        val nativeRank = nativeAuto.indexOf("rankAddonOffers(addonOffers, lang)")
        assertTrue(
            "native matching addon offer returns before the search",
            nativeRank in 0 until nativeAuto.indexOf("SubtitleSearchHelper.search(")
        )
        assertTrue(
            "native controller exposes discovery completion",
            addon.contains("suspend fun awaitDiscovery()") &&
                addon.contains("const val DISCOVERY_WAIT_BOUND_MS = 15_000L")
        )

        val mpvAuto = body(mpv, "private fun maybeAutoFetchSubtitle() {")
        val mpvWait = mpvAuto.indexOf("withTimeoutOrNull(AddonSubtitleSource.DISCOVERY_WAIT_BOUND_MS)")
        assertTrue("mpv bounds the addon wait with the stated bound", mpvWait >= 0)
        assertTrue(mpvAuto.contains("addonSubtitleFetchJob?.join()"))
        val mpvAttach = mpvAuto.indexOf("attachBestAddonOffer(lang, launchSubtitleChoice)")
        assertTrue("mpv tries addon offers before prefetch", mpvAttach in 0 until mpvAuto.indexOf("SubtitlePrefetch.get("))
        assertTrue("mpv tries addon offers before search", mpvAttach < mpvAuto.indexOf("SubtitleSearchHelper.search("))
        assertTrue(
            "mpv addon attach path uses ranked matching offers",
            mpv.contains("AutoSubtitleRules.rankAddonOffers(addonSubtitleOffers, lang)")
        )
    }

    @Test
    fun `B5 kids and live hide SEARCH and OPEN, and kids keys are view-only`() {
        val nativePicker = body(native, "private fun showPicker(mode: PickerMode) {")
        val mpvPicker = body(mpv, "private fun showPicker(mode: PickerMode) {")
        listOf("native" to nativePicker, "mpv" to mpvPicker).forEach { (name, picker) ->
            assertTrue("$name picker checks the kids profile", picker.contains("activeKidsMaxAge() != null"))
            assertTrue("$name picker hides both doors behind one gate", picker.contains("allowOnlineOrFile"))
            assertTrue(
                "$name OPEN row is conditional",
                picker.contains("val openFileItem = if (allowOnlineOrFile) PickerItem(")
            )
            assertTrue(
                "$name SEARCH row is conditional",
                picker.contains("if (allowOnlineOrFile &&")
            )
            assertTrue(
                "$name OPEN row is behind the gate",
                picker.indexOf("allowOnlineOrFile") < picker.indexOf("search_open_subtitle_file")
            )
            assertTrue(
                "$name SEARCH row is behind the gate",
                picker.indexOf("allowOnlineOrFile") < picker.indexOf("search_search_subtitles_online")
            )
        }
        assertTrue(
            "native hides the doors on live",
            native.contains("if (isLiveChannel || activeKidsMaxAge() != null) return")
        )
        assertTrue(
            "mpv hides the doors on live",
            mpv.contains("if (isLiveContent || activeKidsMaxAge() != null) return")
        )

        assertTrue(
            "TV OpenSubtitles field is view-only on kids",
            tvSettings.contains("readOnly = kidsKeysHidden") &&
                tvSettings.contains("if (kidsKeysHidden) return@paste") &&
                tvSettings.contains("onClear = if (kidsKeysHidden) null else")
        )
        assertTrue(
            "phone OpenSubtitles field is passed the kids read-only flag",
            phoneSettings.contains("readOnly = keysHidden") &&
                phoneSettings.contains("if (readOnly) return")
        )
    }

    @Test
    fun `B6 MPV trailer panel hides subtitle pills and refuses any press`() {
        assertTrue(
            "MPV panel wraps the subtitle language row in the trailer gate",
            mpvSection.contains("if (!activity.isTrailerSession) {") &&
                mpvSection.contains("R.string.player_subtitles")
        )
        val choose = body(mpv, "internal fun chooseSubtitleLanguage(code: String) {")
        val guard = choose.indexOf("if (isTrailerSession) return")
        assertTrue("MPV subtitle language pick refuses a trailer", guard >= 0)
        assertTrue("the trailer guard precedes every state write", guard < choose.indexOf("subtitleLanguage = code"))
        assertTrue(
            "Exo panel keeps its existing trailer gate",
            read(EXO_SECTION).contains("if (!PlayerTrackBridge.isTrailerSession)")
        )
    }

    private fun body(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing signature: $signature", start >= 0)
        val rest = source.substring(start + signature.length)
        val end = Regex("\\n {4}\\S").find(rest)?.range?.first ?: rest.length
        return rest.substring(0, end)
    }

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private companion object {
        const val NATIVE = "ui/player/NativePlayerActivity.kt"
        const val MPV = "ui/player/MpvPlayerActivity.kt"
        const val EXTERNAL = "ui/player/ExternalPlayerActivity.kt"
        const val ADDON = "ui/player/AddonSubtitles.kt"
        const val SETTINGS = "ui/settings/SettingsScreen.kt"
        const val MOBILE_SETTINGS = "ui/mobile/SettingsScreenMobile.kt"
        const val MPV_SECTION = "ui/player/MpvSettingsSection.kt"
        const val EXO_SECTION = "ui/player/PlayerPanelSection.kt"
    }
}
