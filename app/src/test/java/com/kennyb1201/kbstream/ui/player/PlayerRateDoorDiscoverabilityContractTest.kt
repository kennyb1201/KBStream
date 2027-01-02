package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A/B: the in-player rate door is discoverable on the first screen. */
class PlayerRateDoorDiscoverabilityContractTest {

    private val chrome = source("ui/player/PlayerChrome.kt")
    private val external = source("ui/player/ExternalPlayerActivity.kt")
    private val mpv = source("ui/player/MpvPlayerActivity.kt")
    private val native = source("ui/player/NativePlayerActivity.kt")
    private val strings = resource("values/strings.xml")

    @Test
    fun `B2 rate section paints directly under title meta before cast and other sections`() {
        val bind = chrome.substringAfter("private fun bindPanel(")
            .substringBefore("private fun renderNextEpisode(")
        val rate = bind.indexOf("A1: the rate door sits directly under the title/meta block")
        val personSlot = bind.indexOf("Batch D: focused-person slot")
        val nextEpisode = bind.indexOf("// Next episode")
        val crew = bind.indexOf("// Crew (Batch E")
        val moreFrom = bind.indexOf("// More from")
        val fullCast = bind.indexOf("// Full cast")
        val ratings = bind.indexOf("// Ratings row")
        val facts = bind.indexOf("// Series/movie facts")
        val keywords = bind.indexOf("// Keywords")
        assertTrue("rate block exists", rate >= 0)
        assertTrue("rate section is before focused-person/next/crew", rate < personSlot && rate < nextEpisode && rate < crew)
        assertTrue("rate section is before recommendations", rate < moreFrom)
        assertTrue("rate section is before full cast", rate < fullCast)
        assertTrue("rate section is before ratings, facts and keywords", rate < ratings && rate < facts && rate < keywords)
        assertTrue(
            "the original after-full-cast call site is gone",
            !bind.substringAfter("// Full cast").contains("renderPlayerRateDoor(")
        )
        val render = chrome.substringAfter("private fun renderPlayerRateDoor(")
            .substringBefore("private fun renderRatingsRow(")
        assertTrue("rate section heading is painted", render.contains("R.string.player_rate_section"))
        assertTrue("identity gate is unchanged", bind.contains(
            "!data.title.isNullOrBlank() || data.tmdbId != null || !data.imdbId.isNullOrBlank()"
        ))
    }

    @Test
    fun `A1 A2 panel entry lands on the top rate door and options keep focus and Back`() {
        val show = chrome.substringAfter("private fun showPanel(")
            .substringBefore("private fun hidePanel(")
        assertTrue("panel entry prefers the rate door over chapter auto-scroll", show.contains(
            "if (chapterEntry != null && rateEntry != null)"
        ))
        assertTrue("rate entry focuses the door at scroll top", show.contains(
            "scroller.scrollTo(0, 0)\n            rateEntry.requestFocus()"
        ))
        assertTrue("chapter entry remains for panels without rate identity", show.contains("chapterEntry.requestFocus()"))

        val render = chrome.substringAfter("private fun renderPlayerRateDoor(")
            .substringBefore("private fun renderRatingsRow(")
        assertTrue("saved rating label stays on the door", render.contains("R.string.player_rate_saved"))
        assertTrue("saved label refreshes after a rating", render.contains("refreshDoor()"))
        assertTrue("chips expand in place inside the panel", render.contains("options.visibility = View.VISIBLE") &&
            render.contains("options.visibility = View.GONE"))
        assertTrue("expand enters the first chip", render.contains("first.requestFocus()"))
        assertTrue("close returns focus to the door", render.contains("if (returnFocus) door.requestFocus()"))
        assertTrue("D-pad links exist in all directions", listOf(
            "nextFocusUpId", "nextFocusDownId", "nextFocusLeftId", "nextFocusRightId"
        ).all { render.contains(it) })
        assertTrue("grid edges stay inside options", render.contains("KEYCODE_DPAD_LEFT") &&
            render.contains("KEYCODE_DPAD_RIGHT"))
        assertTrue("Back on options closes options", render.contains("KeyEvent.KEYCODE_BACK ->"))
        var touchTargets = 0
        var cursor = render.indexOf("ensurePhoneTouchTarget(this)")
        while (cursor >= 0) {
            touchTargets += 1
            cursor = render.indexOf("ensurePhoneTouchTarget(this)", cursor + 1)
        }
        assertTrue("keeps phone 48dp touch targets on door, chips and remove", touchTargets >= 3)

        val focusChain = chrome.substringAfter("panelInteractive.forEach { row ->")
            .substringBefore("// Batch A2.2: retint")
        assertTrue("Back on the door closes expanded options before the panel",
            focusChain.contains("row === rateDoorView") &&
                focusChain.contains("rateDoorBackWhenExpanded?.invoke() == true")
        )
        assertTrue("collapsed door Back still hides the panel", focusChain.contains("hidePanel(returnFocus = true)"))
    }

    @Test
    fun `A3 kids note spoiler-free label identity gate and no pause are preserved`() {
        val render = chrome.substringAfter("private fun renderPlayerRateDoor(")
            .substringBefore("private fun renderRatingsRow(")
        assertTrue("kids local-only note remains", render.contains("R.string.rating_dialog_kids_local_only"))
        assertTrue("spoiler-free label uses the title label", render.contains(
            "if (isEpisode && !spoilerFree) R.string.player_rate_episode\n                else R.string.player_rate_title"
        ))
        assertFalse("rating interactions never pause playback", render.contains("onChromePlayPause("))
        assertFalse("rating write stays local, no network endpoint", render.contains("api."))
        assertFalse("title rating dialog is not introduced", render.contains("TitleRatingDialog"))
        assertTrue("rate strings exist", listOf(
            "player_rate_section", "player_rate_title", "player_rate_episode", "player_rate_saved"
        ).all { strings.contains("name=\"$it\"") })
    }

    @Test
    fun `B1 both in-app engines share the order and External names its exclusion`() {
        assertTrue("Exo engine builds PlayerChrome", native.contains("PlayerChrome("))
        assertTrue("MPV engine builds PlayerChrome", mpv.contains("PlayerChrome("))
        assertFalse(
            "External hands playback out and builds no PlayerChrome",
            Regex("(?<![A-Za-z0-9_])PlayerChrome\\(").containsMatchIn(external)
        )
        assertTrue("External names the rate-door exclusion", external.contains(
            "The in-player rate door is excluded by name"
        ))
        val render = chrome.substringAfter("private fun renderPlayerRateDoor(")
            .substringBefore("private fun renderRatingsRow(")
        assertTrue("long title/localized door text truncates in two lines", render.contains("maxLines = 2") &&
            render.contains("TextUtils.TruncateAt.END"))
        assertTrue("door rows fill panel width without overflow", render.contains(
            "val doorLp = LinearLayout.LayoutParams(\n            LinearLayout.LayoutParams.MATCH_PARENT"
        ))
        assertTrue("panel extension height budget is unchanged", chrome.contains("panelDp(198)"))
        assertTrue("panel open height budget is unchanged", chrome.contains("rootHeight - panelDp(32)"))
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
