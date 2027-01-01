package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.settings.SettingsKidsLock
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch F (split toggles, credits cap, expiry, kids lock, panel, snap, chapters). */
class IntroSkipBatchFContractTest {

    private val mpv = source("ui/player/MpvPlayerActivity.kt")
    private val native = source("ui/player/NativePlayerActivity.kt")
    private val external = source("ui/player/ExternalPlayerActivity.kt")
    private val rules = source("ui/player/AutoSkipRules.kt")
    private val prefs = source("data/settings/AppPreferences.kt")
    private val sync = source("data/sync/SyncPrefsPayload.kt")
    private val backup = source("data/backup/BackupDocument.kt")
    private val widening = source("ui/player/IntroDbWideningRules.kt")
    private val kidsGate = source("ui/player/PlayerKidsGate.kt")
    private val kidsLock = source("ui/settings/SettingsKidsLock.kt")
    private val chrome = source("ui/player/PlayerChrome.kt")
    private val reader = source("ui/player/ChapterReader.kt")
    private val container = source("ui/player/ContainerChapters.kt")
    private val panel = source("ui/player/PlayerPanelSection.kt")
    private val mpvSettings = source("ui/player/MpvSettingsSection.kt")
    private val tvSettings = source("ui/settings/SettingsScreen.kt")
    private val mobileSettings = source("ui/mobile/SettingsScreenMobile.kt")
    private val search = source("ui/settings/SettingsSearch.kt")
    private val playerLayout = resource("layout/activity_player.xml")
    private val mpvLayout = resource("layout/activity_mpv_player.xml")

    private val kid = ProfileManager.Profile(id = "kid", name = "Kid", kidsMaxAge = 7)
    private val adult = ProfileManager.Profile(id = "adult", name = "Adult")
    private val guest = ProfileManager.Profile(
        id = "guest",
        name = "Guest",
        guest = true,
        kidsMaxAge = 7
    )

    @Test
    fun `F1 split toggles own keys, migrate from bundled values and keep search anchors`() {
        assertTrue(rules.contains("val skipRecaps: Boolean = skipIntros"))
        assertTrue(rules.contains("val skipOutros: Boolean = skipCredits"))
        assertTrue(rules.contains("IntroDbMarkerType.Intro -> settings.skipIntros"))
        assertTrue(rules.contains("IntroDbMarkerType.Recap -> settings.skipRecaps"))
        assertTrue(rules.contains("IntroDbMarkerType.Credits -> settings.skipCredits"))
        assertTrue(rules.contains("IntroDbMarkerType.Outro -> settings.skipOutros"))
        assertTrue(prefs.contains("private const val KEY_AUTO_SKIP_RECAP = \"auto_skip_recap\""))
        assertTrue(prefs.contains("private const val KEY_AUTO_SKIP_OUTRO = \"auto_skip_outro\""))
        assertTrue(prefs.contains("fun getAutoSkipRecap(context: Context): Boolean"))
        assertTrue(prefs.contains("fun getAutoSkipOutro(context: Context): Boolean"))
        assertTrue(prefs.contains("val migrated = getAutoSkipIntro(context)"))
        assertTrue(prefs.contains("val migrated = getAutoSkipCredits(context)"))
        assertTrue(sync.contains("\"auto_skip_recap\""))
        assertTrue(sync.contains("\"auto_skip_outro\""))
        assertTrue(backup.contains("\"auto_skip_recap\""))
        assertTrue(backup.contains("\"auto_skip_outro\""))
        listOf(tvSettings, mobileSettings).forEach { settings ->
            assertTrue(settings.contains("R.string.settings_auto_skip_recaps"))
            assertTrue(settings.contains("R.string.settings_auto_skip_outros"))
            assertTrue(settings.contains("R.string.settings_skip_recap_segments_automatically"))
            assertTrue(settings.contains("R.string.settings_skip_outro_segments_automatically"))
            assertTrue(settings.contains("playback.skip-recaps"))
            assertTrue(settings.contains("playback.skip-outros"))
        }
        assertTrue(search.contains("\"playback.skip-recaps\""))
        assertTrue(search.contains("\"playback.skip-outros\""))
        // The split settings matrix keeps every type independent.
        assertEquals(
            AutoSkipRules.Settings(skipIntros = true, skipCredits = false),
            AutoSkipRules.Settings(skipIntros = true, skipCredits = false)
        )
        val introOnly = AutoSkipRules.Settings(skipIntros = true, skipCredits = false)
        assertTrue(AutoSkipRules.autoSkipsType(IntroDbMarkerType.Intro, introOnly))
        assertTrue(AutoSkipRules.autoSkipsType(IntroDbMarkerType.Recap, introOnly))
        assertFalse(AutoSkipRules.autoSkipsType(IntroDbMarkerType.Credits, introOnly))
        assertFalse(AutoSkipRules.autoSkipsType(IntroDbMarkerType.Outro, introOnly))
        val split = AutoSkipRules.Settings(
            skipIntros = false,
            skipCredits = false,
            skipRecaps = true,
            skipOutros = true
        )
        assertFalse(AutoSkipRules.autoSkipsType(IntroDbMarkerType.Intro, split))
        assertTrue(AutoSkipRules.autoSkipsType(IntroDbMarkerType.Recap, split))
        assertFalse(AutoSkipRules.autoSkipsType(IntroDbMarkerType.Credits, split))
        assertTrue(AutoSkipRules.autoSkipsType(IntroDbMarkerType.Outro, split))
        listOf(mpv, native, external).forEach { engine ->
            assertTrue(engine.contains("skipRecaps ="))
            assertTrue(engine.contains("skipOutros ="))
        }
    }

    @Test
    fun `F2 credits cap is past ten minutes while other kinds keep the sanity cap`() {
        assertTrue(rules.contains("const val MAX_CREDITS_SEGMENT_MS = 30 * 60 * 1000L"))
        assertTrue(rules.contains("const val MAX_SEGMENT_MS = 10 * 60 * 1000L"))
        val duration = 120 * 60 * 1000L
        val longCredits = IntroDbStamp(
            60 * 60 * 1000L,
            75 * 60 * 1000L,
            IntroDbMarkerType.Credits
        )
        val longIntro = IntroDbStamp(
            5_000L,
            5_000L + 12 * 60 * 1000L,
            IntroDbMarkerType.Intro
        )
        assertTrue(AutoSkipRules.isSkippableSegment(longCredits, duration))
        assertFalse(AutoSkipRules.isSkippableSegment(longIntro, duration))
        val overCap = IntroDbStamp(
            60 * 60 * 1000L,
            95 * 60 * 1000L,
            IntroDbMarkerType.Credits
        )
        assertFalse(AutoSkipRules.isSkippableSegment(overCap, duration))
    }

    @Test
    fun `F3 suppressions expire at ninety days with legacy rows kept and per-item undo`() {
        assertTrue(widening.contains("const val INTRO_DB_SUPPRESSION_TTL_MS = 90L * 24L * 60L * 60L * 1000L"))
        val now = 2_000_000_000_000L
        val legacy = IntroDbSuppression("tt0903747", 1, 2, IntroDbMarkerType.Intro, IntroDbSource.AniSkip)
        val legacyRaw = "tt0903747|1|2|Intro|AniSkip"
        val decodedLegacy = IntroDbSuppression.decode(legacyRaw)
        assertEquals(legacy, decodedLegacy)
        assertEquals(0L, decodedLegacy?.hiddenAtMs)
        assertFalse(decodedLegacy!!.isExpired(now))

        val fresh = IntroDbSuppression(
            "tt0903747", 1, 2, IntroDbMarkerType.Credits, IntroDbSource.TheIntroDb, now - 1_000L
        )
        assertEquals(fresh, IntroDbSuppression.decode(fresh.encode()))
        assertTrue(fresh.encode().split('|').size == 6)
        assertFalse(fresh.isExpired(now))
        assertTrue(fresh.isExpired(now + INTRO_DB_SUPPRESSION_TTL_MS_FOR_TEST))
        val expired = fresh.copy(hiddenAtMs = now - INTRO_DB_SUPPRESSION_TTL_MS_FOR_TEST)
        assertTrue(expired.isExpired(now))
        val stamps = listOf(
            IntroDbStamp(0L, 30_000L, IntroDbMarkerType.Credits, source = IntroDbSource.TheIntroDb)
        )
        assertTrue(
            "an expired suppression no longer hides the stamp",
            filterSuppressedIntroDbStamps(stamps, setOf(expired), "tt0903747", 1, 2, now).size == 1
        )
        assertTrue(
            "a live suppression still hides it",
            filterSuppressedIntroDbStamps(stamps, setOf(fresh), "tt0903747", 1, 2, now).isEmpty()
        )
        assertTrue(prefs.contains("it.isExpired(now)"))
        assertTrue(prefs.contains("internal fun removeHiddenSkipSegment("))
        assertTrue(prefs.contains("getHiddenSkipSegments(context) - suppression"))
        assertTrue(tvSettings.contains("R.string.settings_restore_hidden_skip_segment"))
        assertTrue(tvSettings.contains("AppPreferences.removeHiddenSkipSegment(context, item)"))
        assertTrue(tvSettings.contains("searchKey = \"playback.hidden-skip-segments\""))
        assertTrue(mobileSettings.contains("AppPreferences.removeHiddenSkipSegment(context, item)"))
        assertTrue(mobileSettings.contains("searchKey = \"playback.hidden-skip-segments\""))
        assertTrue(tvSettings.contains("AppPreferences.clearHiddenSkipSegments(context)"))
        assertTrue(mobileSettings.contains("AppPreferences.clearHiddenSkipSegments(context)"))
        val restore = stringValue("values/strings.xml", "settings_restore_segments_hidden_with_wrong_timing")
        assertTrue(restore.contains("90 days"))
        assertTrue(restore.contains("Restore segments hidden with Wrong timing"))
    }

    @Test
    fun `F4 skipping rows are inside the kids PIN lock and Guest stays untouched`() {
        val skipKeys = listOf(
            PlayerKidsGateRules.KEY_SKIP_INTROS,
            PlayerKidsGateRules.KEY_SKIP_RECAPS,
            PlayerKidsGateRules.KEY_SKIP_CREDITS,
            PlayerKidsGateRules.KEY_SKIP_OUTROS,
            PlayerKidsGateRules.KEY_HIDDEN_SKIP_SEGMENTS,
            PlayerKidsGateRules.KEY_SKIP_SEGMENTS
        )
        skipKeys.forEach { key ->
            assertTrue(PlayerKidsGateRules.GATED_WRITES.contains(key))
            assertTrue(PlayerKidsGateRules.SKIPPING_ROW_KEYS.contains(key))
            assertTrue(SettingsKidsLock.SKIPPING_ROW_KEYS.contains(key))
            assertTrue(PlayerKidsGateRules.requiresPin(kid, key))
            assertTrue(SettingsKidsLock.requiresPin(kid, key))
            assertFalse(PlayerKidsGateRules.requiresPin(adult, key))
            assertFalse(SettingsKidsLock.requiresPin(adult, key))
            assertFalse(PlayerKidsGateRules.requiresPin(guest, key))
            assertFalse(SettingsKidsLock.requiresPin(guest, key))
            assertFalse(PlayerKidsGateRules.requiresPin(null, key))
        }
        assertEquals(
            PlayerKidsGateRules.KEY_SKIP_RECAPS,
            PlayerKidsGateRules.skipKeyFor(IntroDbMarkerType.Recap)
        )
        assertEquals(
            PlayerKidsGateRules.KEY_SKIP_OUTROS,
            PlayerKidsGateRules.skipKeyFor(IntroDbMarkerType.Outro)
        )
        assertTrue(kidsGate.contains("internal val SKIPPING_ROW_KEYS: Set<String>"))
        assertTrue(kidsLock.contains("if (key in SKIPPING_ROW_KEYS) return true"))
        // Every skipping row in Settings uses a locked key and goes through the gate.
        assertTrue(tvSettings.contains("searchKey = \"playback.skip-recaps\""))
        assertTrue(mobileSettings.contains("searchKey = \"playback.skip-recaps\""))
        assertTrue(tvSettings.contains("LocalSettingsKidsGate.current"))
        assertTrue(mobileSettings.contains("LocalSettingsKidsGate.current"))
    }

    @Test
    fun `F5 in-player skipping section paints honest state and never pauses`() {
        listOf(mpv, native).forEach { engine ->
            assertTrue(engine.contains("internal fun panelSkipType()"))
            assertTrue(engine.contains("internal fun setAutoSkipForKind("))
            assertTrue(engine.contains("PlayerKidsGateRules.skipKeyFor(type)"))
            assertTrue(engine.contains("IntroDbMarkerType.Recap ->"))
            assertTrue(engine.contains("IntroDbMarkerType.Outro ->"))
            val setter = engine.substringAfter("internal fun setAutoSkipForKind(")
                .substringBefore("internal fun chooseAudioOutput")
            assertFalse(setter.contains("togglePause"))
            assertFalse(setter.contains("pause()"))
            assertFalse(setter.contains("seekTo("))
        }
        listOf(panel, mpvSettings).forEach { section ->
            assertTrue(section.contains("R.string.player_section_skipping"))
            assertTrue(section.contains("R.string.player_skipping_current_kind"))
            assertTrue(section.contains("R.string.player_skipping_no_active_segment"))
            assertTrue(section.contains("R.string.player_skipping_never_auto"))
            assertTrue(section.contains("R.string.player_skipping_button_only_note"))
            assertTrue(section.contains("setAutoSkipForKind(type, enabled)"))
            assertTrue(section.contains("fun refreshSkipPanel()"))
            val canToggle = section.substringAfter("val canToggle =")
                .substringBefore("skipPills.forEach")
            assertTrue(canToggle.contains("source?.buttonOnly != true"))
            assertTrue(canToggle.contains("IntroDbMarkerType.Recap"))
            assertTrue(canToggle.contains("IntroDbMarkerType.Outro"))
        }
        val en = resource("values/strings.xml")
        assertTrue(en.contains("No active segment to auto-skip."))
        assertTrue(en.contains("This segment kind never auto-skips."))
    }

    @Test
    fun `F6 scrub snap defaults on, lands nearest mark, panel entry and remote keys exist`() {
        assertTrue(prefs.contains("fun getChapterScrubSnap(context: Context): Boolean"))
        assertTrue(prefs.contains("getBoolean(KEY_CHAPTER_SCRUB_SNAP, true)"))
        assertTrue(sync.contains("\"chapter_scrub_snap\""))
        assertTrue(backup.contains("\"chapter_scrub_snap\""))
        val marks = listOf(
            ChapterMark(10_000L, "One"),
            ChapterMark(60_000L, "Two"),
            ChapterMark(120_000L, "Three")
        )
        assertEquals(60_000L, snapToChapter(58_000L, marks))
        assertEquals(120_000L, snapToChapter(122_000L, marks))
        assertEquals(90_000L, snapToChapter(90_000L, marks))
        assertEquals(58_000L, snapToChapter(58_000L, emptyList()))
        assertEquals(58_000L, snapToChapter(58_000L, marks, windowMs = 500L))
        assertTrue(chrome.contains("AppPreferences.getChapterScrubSnap(root.context)"))
        assertTrue(chrome.contains("snapToChapter(released, chapterMarks)"))
        assertTrue(native.contains("private fun snapScrubLanding(positionMs: Long): Long"))
        assertTrue(native.contains("val landed = snapScrubLanding(scrubTargetPosMs)"))
        assertTrue(native.contains("val posMs = snapScrubLanding("))
        assertTrue(native.contains("KeyEvent.KEYCODE_MEDIA_STEP_FORWARD"))
        assertTrue(native.contains("KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD"))
        assertTrue(mpv.contains("KeyEvent.KEYCODE_MEDIA_STEP_FORWARD"))
        assertTrue(mpv.contains("KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD"))
        listOf(native, mpv).forEach { engine ->
            assertTrue(engine.contains("chapterStripEligible(chapterMarks)"))
        }
        assertTrue(chrome.contains("host.onChromeSeekTo(mark.timeMs)"))
        assertTrue(tvSettings.contains("R.string.settings_chapter_scrub_snap"))
        assertTrue(mobileSettings.contains("R.string.settings_chapter_scrub_snap_2"))
        assertTrue(search.contains("\"playback.chapter-scrub-snap\""))
    }

    @Test
    fun `F7 HLS and DASH parsers read chapter manifests without crashing`() {
        val hls = """
            #EXTM3U
            #EXT-X-SESSION-DATA:DATA-ID="com.apple.hls.chapters",URI="chapters.json"
        """.trimIndent()
        assertEquals("chapters.json", hlsChapterDataUri(hls))
        assertNull(hlsChapterDataUri("#EXTM3U\n#EXT-X-VERSION:7"))
        assertEquals(
            "https://cdn.example.com/show/chapters.json",
            resolveChapterUri("https://cdn.example.com/show/master.m3u8", "chapters.json")
        )
        val hlsJson = """
            [
              {"start-time": 0, "titles": [{"language": "en", "title": "Intro"}]},
              {"start-time": 65.5, "titles": ["Part Two"]},
              {"start-time": -4, "titles": ["Bad"]}
            ]
        """.trimIndent()
        val hlsMarks = parseHlsChaptersJson(hlsJson)
        assertEquals(2, hlsMarks.size)
        assertEquals(0L, hlsMarks[0].timeMs)
        assertEquals("Intro", hlsMarks[0].title)
        assertEquals(65_500L, hlsMarks[1].timeMs)
        assertEquals("Part Two", hlsMarks[1].title)
        assertNull(decodeHlsChaptersJson("{not json"))
        assertEquals(emptyList<ChapterMark>(), parseHlsChaptersJson("{\"chapters\":[]}"))

        val dash = """
            <MPD><Period>
              <EventStream schemeIdUri="urn:mpeg:dash:schema:chapter:2022">
                <Event presentationTime="0" messageData="SW50cm8="/>
                <Event presentationTime="PT1M5.5S" title="Part Two"/>
              </EventStream>
              <EventStream schemeIdUri="urn:scte:scte35:2013:xml">
                <Event presentationTime="10" messageData="Ad"/>
              </EventStream>
            </Period></MPD>
        """.trimIndent()
        val dashMarks = parseDashChapters(dash)
        assertEquals(2, dashMarks.size)
        assertEquals(0L, dashMarks[0].timeMs)
        assertEquals("Intro", dashMarks[0].title)
        assertEquals(65_500L, dashMarks[1].timeMs)
        assertEquals("Part Two", dashMarks[1].title)
        assertTrue(parseDashChapters("<MPD></MPD>").isEmpty())
    }

    @Test
    fun `F7 manifests and local downloads are wired into the chapter leg and INFO row`() {
        assertTrue(container.contains("internal fun isManifestUrl(url: String): Boolean"))
        assertTrue(container.contains("private suspend fun manifestAndRead("))
        assertTrue(container.contains("hlsChapterDataUri(manifest)"))
        assertTrue(container.contains("decodeHlsChaptersJson(json)"))
        assertTrue(container.contains("parseDashChapters(manifest)"))
        assertTrue(container.contains("suspend fun readDownloaded("))
        assertTrue(container.contains("DownloadsManager.playbackCacheKey(record)"))
        assertTrue(container.contains("DownloadsManager.playbackDataSourceFactory(context.applicationContext, record)"))
        assertTrue(container.contains("DataSpec.Builder()"))
        assertTrue(container.contains("unsupported reason=local-adaptive host=download"))
        assertTrue(container.contains("private fun readLocalRange("))
        assertTrue(container.contains("private fun readLocalContainer("))
        assertTrue(native.contains("ContainerChapters.readDownloaded(this@NativePlayerActivity, localRecord, duration, retryBudgetMs)"))
        assertTrue(native.contains("unsupported reason=local-missing host=download"))
        assertTrue(native.contains("!ContainerChapters.isManifestUrl(url)"))
        assertTrue(mpv.contains("ContainerChapters.isManifestUrl(it)"))
        assertTrue(mpv.contains("ContainerChapters.read(manifestUrl, manifestHeaders, cacheDir, durationMs)"))
        assertTrue(chrome.contains("internal fun infoChapterLine("))
        assertTrue(chrome.contains("R.string.player_chapter_1_value"))
        assertTrue(native.contains("infoChapterLine("))
        assertTrue(mpv.contains("infoChapterLine("))
        assertTrue(playerLayout.contains("android:id=\"@+id/info_chapter\""))
        assertTrue(mpvLayout.contains("android:id=\"@+id/info_chapter\""))
        assertTrue(native.contains("infoChapter = findViewById(R.id.info_chapter)"))
        assertTrue(mpv.contains("infoChapter = findViewById(R.id.info_chapter)"))
        assertNotNull(stringValueOrNull("values/strings.xml", "player_chapter_1_value"))
        assertEquals("Chapter: %1\$s", stringValue("values/strings.xml", "player_chapter_1_value"))
    }

    @Test
    fun `F7 new strings carry all five FULL locales with equal placeholders`() {
        val newKeys = listOf(
            "settings_auto_skip_recaps",
            "settings_auto_skip_recaps_2",
            "settings_skip_recap_segments_automatically",
            "settings_auto_skip_outros",
            "settings_auto_skip_outros_2",
            "settings_skip_outro_segments_automatically",
            "settings_restore_hidden_skip_segment",
            "settings_restore_hidden_skip_segment_hint",
            "player_section_skipping",
            "player_skipping_current_kind",
            "player_skipping_no_active_segment",
            "player_skipping_never_auto",
            "settings_chapter_scrub_snap",
            "settings_chapter_scrub_snap_2",
            "settings_chapter_scrub_snap_desc",
            "settings_chapter_scrub_snap_desc_2",
            "player_chapter_1_value"
        )
        val locales = listOf("values-es", "values-de", "values-ja", "values-fr")
        val placeholder = Regex("%[0-9]+\\\$[sd]")
        newKeys.forEach { key ->
            val english = stringValue("values/strings.xml", key)
            val expected = placeholder.findAll(english).map { it.value }.toSet()
            locales.forEach { locale ->
                val value = stringValue("$locale/strings.xml", key)
                assertTrue("$locale $key must not be blank", value.isNotBlank())
                assertEquals(
                    "$locale $key placeholder shape must match English",
                    expected,
                    placeholder.findAll(value).map { it.value }.toSet()
                )
            }
        }
        val counts = listOf("values", "values-es", "values-de", "values-ja", "values-fr").map { locale ->
            Regex("<string name=\"").findAll(resource("$locale/strings.xml")).count()
        }
        assertEquals("all FULL locales must keep equal string counts", 1, counts.distinct().size)
    }

    private fun stringValue(relative: String, key: String): String {
        val value = stringValueOrNull(relative, key)
        assertTrue("missing string $key in $relative", value != null)
        return value!!
    }

    private fun stringValueOrNull(relative: String, key: String): String? {
        val xml = resource(relative)
        val match = Regex("<string name=\"${Regex.escape(key)}\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .find(xml) ?: return null
        return match.groupValues[1]
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val root = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (root.isDirectory) {
                    val file = File(root, relative)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun resource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val root = File(dir, "${prefix}src/main/res")
                if (root.isDirectory) {
                    val file = File(root, relative)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("resource missing: $relative")
    }
}

private const val INTRO_DB_SUPPRESSION_TTL_MS_FOR_TEST = 90L * 24L * 60L * 60L * 1000L
