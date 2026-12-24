package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.PlayerPanelCast
import com.kennyb1201.kbstream.data.player.PlayerPanelData
import com.kennyb1201.kbstream.data.player.canonicalPanelCrewJob
import com.kennyb1201.kbstream.data.player.isWriterFamilyJob
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source and pure-rule named checks for the Player spec batches that have no
 * separate test file: A, B contracts, D, E3, G2 and G5 copy.
 */
class PlayerSpecBatchesAuditContractTest {

    private val projectRoot: File by lazy {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/AndroidManifest.xml")
                if (candidate.isFile) return@lazy candidate.parentFile.parentFile.parentFile
            }
            dir = dir.parentFile
        }
        error("project root not found above ${System.getProperty("user.dir")}")
    }

    private val playerDir = "src/main/java/com/kennyb1201/kbstream/ui/player"

    private fun source(relative: String): String {
        val file = File(projectRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun player(name: String): String = source("$playerDir/$name")

    private fun between(text: String, start: String, end: String): String {
        val first = text.indexOf(start)
        assertTrue("start marker missing: $start", first >= 0)
        val second = text.indexOf(end, first + start.length)
        assertTrue("end marker missing: $end", second >= 0)
        return text.substring(first, second)
    }

    @Test
    fun `A1 hidden panel chapters update in place and bind only on summon`() {
        val chrome = player("PlayerChrome.kt")
        val setChapters = between(chrome, "fun setChapters(", "// ── wiring")
        assertFalse("the 1Hz tick must not rebuild the panel", setChapters.contains("bindPanel("))
        assertTrue("chapter state is marked dirty for the next summon", setChapters.contains("panelChaptersDirty = true"))
        assertTrue(
            "the panel binds chapter state before its first visible paint",
            chrome.contains("if (panelRefreshDeferred || panelChaptersDirty)")
        )
    }

    @Test
    fun `A2 picker watched legs are profile and tracker scoped with failed legs retried`() {
        val episodes = player("PlayerEpisodes.kt")
        listOf(
            "private data class WatchedLegsKey(",
            "val profileId: String",
            "val parentId: String",
            "val traktAccount: String?",
            "val simklAccount: String?",
            "!cached.legs.failed",
            "WATCHED_LEGS_TTL_MS",
            "legsByParent.remove(key)"
        ).forEach { marker ->
            assertTrue("picker cache must carry: $marker", episodes.contains(marker))
        }
    }

    @Test
    fun `A3 panel person cache is scoped by profile kids ceiling and language`() {
        val loader = source("src/main/java/com/kennyb1201/kbstream/data/player/PlayerPanelPersonLoader.kt")
        listOf(
            "data class PlayerPanelPersonScope(",
            "val profileId: String",
            "val kidsMaxAge: Int?",
            "val language: String",
            "Key(personId, scope.profileId, scope.kidsMaxAge, scope.language)",
            "PlayerPanelPersonStore.scope(context)"
        ).forEach { marker ->
            assertTrue("person card cache must carry: $marker", loader.contains(marker))
        }
    }

    @Test
    fun `A4 kids and spoiler-free gates hide reviews bonus and unreached episode text`() {
        val chrome = player("PlayerChrome.kt")
        assertTrue(
            "kids review rows are empty at source and at paint",
            chrome.contains("val reviewRows = if (kidsProfile)") &&
                chrome.contains("if (!kidsProfile && data.videos.isNotEmpty())")
        )
        assertTrue(
            "panel Next Episode masks name and overview under spoiler-free",
            chrome.contains("val spoilerFree = host.chromeSpoilerFree()") &&
                chrome.contains("if (!spoilerFree) {")
        )
        val picker = player("PlayerEpisodePicker.kt")
        assertTrue(
            "episode picker rows mask name, still and synopsis",
            picker.contains("SpoilerFree.hidesIdentity(") &&
                picker.contains("thumbnail = if (hider) null else episode.thumbnail") &&
                picker.contains("description = if (hider) SpoilerFree.HIDDEN_SYNOPSIS else episode.overview")
        )
        assertTrue(
            "both internal engines feed spoiler-free into the picker",
            player("NativePlayerActivity.kt").contains("spoilerFree = AppPreferences.getSpoilerFree(this)") &&
                player("MpvPlayerActivity.kt").contains("spoilerFree = AppPreferences.getSpoilerFree(this)")
        )
    }

    @Test
    fun `A5 sleep timer exits with the session on all three engines and is profile guarded`() {
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt", "ExternalPlayerActivity.kt").forEach { name ->
            val activity = player(name)
            assertTrue("$name clears another profile's timer on start", activity.contains("SleepTimer.clearIfProfileChanged("))
            val destroy = activity.substringAfter("override fun onDestroy()", "").take(5000)
            assertTrue("$name disarms the timer on exit", destroy.contains("SleepTimer.cancel()"))
        }
    }

    @Test
    fun `A6 periodic saves run on both engines without CW refreshes`() {
        val native = player("NativePlayerActivity.kt")
        val mpv = player("MpvPlayerActivity.kt")
        assertTrue(
            "Native saves periodically through the existing off-main writer",
            native.contains("PERIODIC_SAVE_INTERVAL_MS") &&
                native.contains("saveProgress(reason = \"periodic\")")
        )
        assertTrue(
            "MPV saves on the same cadence with the same reason",
            mpv.contains("PERIODIC_SAVE_INTERVAL_MS") &&
                mpv.contains("reason = \"periodic\"")
        )
        listOf("NativePlayerActivity.kt" to native, "MpvPlayerActivity.kt" to mpv).forEach { (name, src) ->
            val announced = between(src, "private fun isAnnouncedSave(reason: String): Boolean =", "private fun traceSaveBailed")
            assertFalse("$name must not announce CG refresh per periodic save", announced.contains("periodic"))
        }
    }

    @Test
    fun `A7 decoder refusal uses its own ladder and no-video re-arms and resets`() {
        val mpv = player("MpvPlayerActivity.kt")
        val decoder = between(
            mpv,
            "if (PlaybackRecoveryRules.isMpvDecoderFailure(message)) {",
            "return@playbackError"
        )
        assertFalse("decoder refusal must not retire the cached link", decoder.contains("invalidateCachedLinkBeforeFirstFrame("))
        assertFalse("decoder refusal must not demote the add-on", decoder.contains("SourceAddonMemory.rememberFailed("))
        assertFalse("decoder refusal must not spend open budget", decoder.contains("openFailureSourcesTried +="))
        val noVideo = between(mpv, "private val noVideoCheck: Runnable = Runnable {", "private fun hideSkipPrompt()")
        assertTrue(
            "slow or paused starts re-arm instead of a one-shot verdict",
            noVideo.contains("if (!progressed) {") &&
                noVideo.contains("handler.postDelayed(noVideoCheck, PlaybackRecoveryRules.MPV_NO_VIDEO_GRACE_MS)")
        )
        assertTrue(
            "a rendered frame resets the no-video budget",
            noVideo.contains("if (hasVideo || firstFrameRendered) {") &&
                noVideo.contains("noVideoSourcesTried = 0")
        )
    }

    @Test
    fun `A8 BYW identity keys cards, meta, logo and hide slots by mediaType plus id`() {
        val byw = player("BecauseYouWatched.kt")
        listOf(
            "private data class BywKey(val id: Int, val mediaType: String)",
            "private fun BywPick.key(): BywKey = BywKey(tmdbId, type.trim().lowercase",
            "private val cards = mutableMapOf<BywKey, CardRefs>()",
            "private val metaCache = mutableMapOf<BywKey, PickMeta>()",
            "private val logoCache = mutableMapOf<BywKey, String>()"
        ).forEach { marker ->
            assertTrue("BYW collision safety needs: $marker", byw.contains(marker))
        }
        assertFalse(
            "no bare tmdbId remains as a BYW cache/hide key",
            byw.contains("cards[pick.tmdbId]") || byw.contains("cards[pick.tmdbId] =")
        )
    }

    @Test
    fun `A9 writing family canonicalizes to Writer while Director stays exact`() {
        listOf("Screenplay", "Story", "Teleplay", "Story by", "Screenplay by", "Written by", "ScreenStory")
            .forEach { job ->
                assertTrue("$job is a writer-family job", isWriterFamilyJob(job))
                assertEquals("$job canonicalizes to Writer", "Writer", canonicalPanelCrewJob(job))
            }
        assertEquals("Director", canonicalPanelCrewJob("Director"))
        assertEquals("Assistant Director", canonicalPanelCrewJob("Assistant Director"))
        val moreFrom = source("src/main/java/com/kennyb1201/kbstream/data/player/PlayerPanelMoreFrom.kt")
        assertTrue(
            "more-from selects people by canonical crew jobs",
            moreFrom.contains("member.jobs.mapNotNull { canonicalPanelCrewJob(it) }")
        )
    }

    @Test
    fun `A10 panel fill rebuilds the cast band guests-first without touching a warm band`() {
        val full = PlayerPanelData(
            fullCast = listOf(
                PlayerPanelCast(id = 1, name = "Regular", character = "Lead"),
                PlayerPanelCast(id = 2, name = "Guest", character = "Visitor", isGuest = true)
            )
        )
        val existing = listOf(PlayerCastMember(id = 1, name = "Regular", character = "Lead", profilePath = null))
        val rebuilt = panelBandCast(full, existing)
        assertEquals("guest leads the band", "Guest", rebuilt.first().name)
        assertTrue("guest carries its label flag", rebuilt.first().isGuest)
        val warm = panelBandCast(PlayerPanelData(), existing)
        assertEquals("no panel cast leaves the warm band untouched", existing, warm)
        val chrome = player("PlayerChrome.kt")
        assertTrue(
            "cold-fill refreshes the band only when no panel is open",
            chrome.contains("fun notifyCastDataUpdated()") &&
                chrome.contains("if (panelShown) {\n            castRefreshDeferred = true")
        )
    }

    @Test
    fun `B catch-up sessions are VOD on all engines and keep live chrome off recordings`() {
        assertTrue(PlaybackContentKind.isVod("channel", catchUp = true))
        assertFalse(PlaybackContentKind.isLive("channel", catchUp = true))
        assertTrue(PlaybackContentKind.isLive("channel", catchUp = false))
        listOf("NativePlayerActivity.kt", "ExternalPlayerActivity.kt").forEach { name ->
            val activity = player(name)
            assertTrue(
                "$name classifies the session through the shared table",
                activity.contains("PlaybackContentKind.EXTRA_CATCH_UP") &&
                    activity.contains("PlaybackContentKind.isLive(parentType, catchUpSession)")
            )
        }
        val mpv = player("MpvPlayerActivity.kt")
        assertTrue(
            "MPV classifies through the shared table",
            mpv.contains("catchUpSession = intent.getBooleanExtra(PlaybackContentKind.EXTRA_CATCH_UP, false)") &&
                mpv.contains("PlaybackContentKind.isLive(parentType, catchUpSession)")
        )
        val external = player("ExternalPlayerActivity.kt")
        assertTrue(
            "external progress is VOD-only and never writes live-channel state",
            external.contains("if (!concluded && !isLiveChannel && positionMs > 0L)")
        )
    }

    @Test
    fun `D panel filters follow only-show language hidden titles and profile language`() {
        val data = source("src/main/java/com/kennyb1201/kbstream/data/player/PlayerPanelData.kt")
        assertTrue(
            "recommendations and collection filter only-show, hidden titles and unreleased",
            data.contains("HiddenTitles.hides(hiddenTitleKeys, type, name") &&
                data.contains("HiddenTitles.hides(hiddenTitleKeys, \"movie\", name") &&
                data.contains("filter { onlyShowLanguage.isNullOrBlank() || it.originalLanguage.equals(onlyShowLanguage, ignoreCase = true) }")
        )
        assertTrue(
            "stills order from the profile language, not the device default",
            data.contains("val lang = profileLanguage.trim().lowercase(Locale.US)")
        )
        val moreFrom = source("src/main/java/com/kennyb1201/kbstream/data/player/PlayerPanelMoreFrom.kt")
        assertTrue(
            "more-from applies only-show and hidden titles",
            moreFrom.contains("if (!onlyShowLanguage.isNullOrBlank() && !credit.originalLanguage.equals(onlyShowLanguage, ignoreCase = true)) continue") &&
                moreFrom.contains("HiddenTitles.hides(")
        )
        val native = player("NativePlayerActivity.kt")
        val mpv = player("MpvPlayerActivity.kt")
        listOf(native, mpv).forEach { src ->
            assertTrue(
                "launch/cold fill carries Hide Unreleased, profile language and only-show",
                src.contains("hideUnreleased = AppPreferences.getHomeRailHideUpcoming") &&
                    src.contains("profileLanguage = ") &&
                    src.contains("onlyShowLanguage = ")
            )
            assertTrue(
                "cold fill resolves hidden titles",
                src.contains("hiddenTitleKeys = com.kennyb1201.kbstream.data.library.HiddenTitles.keys")
            )
        }
        val main = source("src/main/java/com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(
            "launch panel JSON passes Hide Unreleased and profile language",
            main.contains("hideUnreleased = com.kennyb1201.kbstream.data.settings.AppPreferences") &&
                main.contains(".getHomeRailHideUpcoming(context)") &&
                main.contains("profileLanguage = com.kennyb1201.kbstream.data.settings.AppLanguage") &&
                main.contains(".metadataLanguageTag(context)")
        )
        assertFalse(
            "the dead episodes-left slot is removed whole",
            listOf(data, native, mpv, player("PlayerChrome.kt")).any {
                it.contains("episodesLeft") || it.contains("episodes_left")
            }
        )
    }

    @Test
    fun `E3 hidden chrome receives no chapter repaint from the 1Hz tick`() {
        val native = player("NativePlayerActivity.kt")
        assertTrue(
            "Native gates chapter tick paint behind visible controls",
            native.contains("if (chapterMarks.isNotEmpty() && controlsVisible) {")
        )
        val mpv = player("MpvPlayerActivity.kt")
        val progress = between(mpv, "private fun onProgress(position: Long, duration: Long)", "private fun ")
        assertTrue(
            "MPV wraps its progress repaint in the visible-chrome gate",
            progress.contains("if (chrome?.isVisible == true) {")
        )
    }

    @Test
    fun `G2 phone touch targets reach 48dp while TV geometry stays untouched`() {
        val chrome = player("PlayerChrome.kt")
        assertTrue(
            "one phone-only helper raises compact controls to 48dp",
            chrome.contains("internal fun ensurePhoneTouchTarget(view: TextView") &&
                chrome.contains("if (FormFactor.isTv) return") &&
                chrome.contains("if (view.minimumHeight < px) view.minimumHeight = px")
        )
        assertTrue(
            "chapter and bonus rows use the phone helper",
            chrome.contains("ensurePhoneTouchTarget(this)")
        )
        assertTrue(
            "BYW pills and thumbs reach 48dp on phone only",
            player("BecauseYouWatched.kt").contains("ensurePhoneTouchTarget(this)") &&
                player("BecauseYouWatched.kt").contains("val phone = !com.kennyb1201.kbstream.FormFactor.isTv")
        )
        assertTrue(
            "settings pills and steppers reach 48dp on phone",
            player("PillPanelUi.kt").contains("ensurePhoneTouchTarget(this)")
        )
        assertTrue(
            "Next Up, error and settings controls on both engines are raised",
            player("NativePlayerActivity.kt").contains("btnNextPlay, btnNextDismiss, btnRetry, btnChangeSource, btnSwitchPlayer") &&
                player("MpvPlayerActivity.kt").contains("errorRetryButton?.let { ensurePhoneTouchTarget(it) }") &&
                player("MpvPlayerActivity.kt").contains("btnNextPlay?.let { ensurePhoneTouchTarget(it) }") &&
                player("ExternalPlayerActivity.kt").contains("listOfNotNull(errorRetry, errorSwitch, btnNextPlay, btnNextDismiss)")
        )
        assertTrue(
            "picker rows raise their phone height in code, not in TV XML",
            player("PickerAdapter.kt").contains("FormFactor.isTv") &&
                player("PickerAdapter.kt").contains("holder.itemView.minimumHeight = (48f * context.resources.displayMetrics.density")
        )
        assertTrue(
            "season chips and chapter buttons use the phone-only helper",
            player("SeasonStripAdapter.kt").contains("ensurePhoneTouchTarget(it)") &&
                player("PlayerChrome.kt").contains("chapterPrev() as? TextView, chapterNext() as? TextView")
        )
        val xml = source("src/main/res/layout/picker_item.xml") + source("src/main/res/layout/picker_season_chip.xml") +
            source("src/main/res/layout/player_chapter_row.xml")
        assertFalse("TV picker/chapter geometry must stay untouched", xml.contains("android:minHeight=\"48dp\""))
    }

    @Test
    fun `G5 external copy names every session extra that drops and the sleep timer is session scoped`() {
        val strings = source("src/main/res/values/strings.xml")
        assertTrue(
            "external copy states audio, speed and one-time intro/credits check",
            strings.contains("player_external_audio_note") &&
                strings.contains("audio track and playback speed") &&
                strings.contains("Intro and credits are checked once before hand-off")
        )
        assertTrue(
            "scheme-only hand-off states the fetched subtitle drops",
            strings.contains("player_external_scheme_note") &&
                strings.contains("This player cannot receive the fetched subtitle")
        )
        assertTrue(
            "sleep timer description is session scoped",
            strings.contains("<string name=\"player_sleep_timer_desc\">For this playback session only.")
        )
    }
}
