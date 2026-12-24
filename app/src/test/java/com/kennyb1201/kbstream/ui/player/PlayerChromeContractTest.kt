package com.kennyb1201.kbstream.ui.player

import android.app.Application
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The shared overlay's contract.
 *
 * The two players used to carry their own copy of this chrome, wired twice; this
 * pins the one copy they now share: every button reaches the host method it
 * always reached, a progress tick paints the same readouts, the bar hides itself
 * on the same six-second timeout, and it comes up. The chrome is inflated from
 * [R.layout.player_chrome] under neutral `chrome_*` ids, which is what makes it
 * the same overlay on both engines.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = PlayerChromeContractTest.NoopApplication::class)
class PlayerChromeContractTest {

    /** The real Application starts work nothing here needs. */
    class NoopApplication : Application()

    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private fun inflateChrome(): View =
        LayoutInflater.from(context).inflate(R.layout.player_chrome, null)

    // ── button wiring: one callback per button ───────────────────────────

    @Test
    fun `every control button calls the host method it always called`() {
        val host = FakeHost()
        val layer = inflateChrome()
        PlayerChrome(layer, host)

        layer.findViewById<View>(R.id.chrome_btn_play_pause).performClick()
        layer.findViewById<View>(R.id.chrome_btn_next).performClick()
        layer.findViewById<View>(R.id.chrome_btn_source).performClick()
        layer.findViewById<View>(R.id.chrome_btn_audio).performClick()
        layer.findViewById<View>(R.id.chrome_btn_subtitle).performClick()
        layer.findViewById<View>(R.id.chrome_btn_speed).performClick()
        layer.findViewById<View>(R.id.chrome_btn_aspect).performClick()
        layer.findViewById<View>(R.id.chrome_btn_player_switch).performClick()
        layer.findViewById<View>(R.id.chrome_btn_player_external).performClick()
        layer.findViewById<View>(R.id.chrome_btn_info).performClick()
        layer.findViewById<View>(R.id.chrome_btn_settings).performClick()

        assertEquals(
            listOf(
                "playPause", "next", "source", "audio", "subtitle", "speed",
                "aspect", "switch", "external", "info", "settings"
            ),
            host.calls
        )
    }

    @Test
    fun `the skip prompt calls back only while the host asks for it`() {
        val host = FakeHost()
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        val skip = layer.findViewById<TextView>(R.id.chrome_skip_intro)

        chrome.setSkipIntro("SKIP INTRO")
        assertEquals(View.VISIBLE, skip.visibility)
        skip.performClick()
        assertEquals(listOf("skipIntro"), host.calls)

        chrome.setSkipIntro(null)
        assertEquals(View.GONE, skip.visibility)
    }

    @Test
    fun `the skip prompt appears in place and never inherits an offset`() {
        // The plate is a rounded rect drawn to the view's own bounds, so the only
        // way a sliver of its leading corner gets shaved is the view being drawn
        // from a translated render node: the node's bounds are captured while the
        // offset is still on, and the fill's left edge falls outside them (field,
        // 2026-10-24 - a square left corner, a round right one). A fade in place
        // cannot do that, and nothing may leave an offset behind for the next
        // show to inherit.
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())
        val skip = layer.findViewById<TextView>(R.id.chrome_skip_intro)

        chrome.setSkipIntro("SKIP INTRO")
        assertEquals(
            "the prompt must be drawn exactly where it is laid out",
            0f,
            skip.translationX,
            0f
        )

        skip.translationX = 42f
        chrome.setSkipIntro(null)
        assertEquals(
            "and hiding it clears any offset, so the next prompt starts in place",
            0f,
            skip.translationX,
            0f
        )
    }

    // ── progress ─────────────────────────────────────────────────────────

    @Test
    fun `refreshProgress renders the position and the duration`() {
        val host = FakeHost().apply {
            positionMs = 90_000L
            durationMs = 3_600_000L
            playing = true
        }
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)

        chrome.refreshProgress()

        assertEquals("01:30", layer.findViewById<TextView>(R.id.chrome_position).text.toString())
        assertEquals("1:00:00", layer.findViewById<TextView>(R.id.chrome_duration).text.toString())
        assertEquals(
            "TalkBack hears the position out of the duration (F2)",
            "Seek bar: 01:30 / 1:00:00",
            layer.findViewById<View>(R.id.chrome_seekbar).contentDescription.toString()
        )
    }

    @Test
    fun `an unknown duration stays the unknown glyph, not 00_00`() {
        val host = FakeHost().apply { durationMs = 0L }
        val layer = inflateChrome()
        PlayerChrome(layer, host).refreshProgress()

        assertEquals("--:--", layer.findViewById<TextView>(R.id.chrome_duration).text.toString())
    }

    // ── auto-hide ────────────────────────────────────────────────────────

    @Test
    fun `the bar hides itself after the existing timeout`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())

        chrome.show()
        assertEquals(View.VISIBLE, layer.findViewById<View>(R.id.chrome_root).visibility)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PlayerChrome.AUTO_HIDE_MS + 100))
        assertEquals(
            "the overlay must drop again after six seconds without input",
            View.GONE,
            layer.findViewById<View>(R.id.chrome_root).visibility
        )
    }

    @Test
    fun `the timeout is the six seconds both activities used`() {
        assertEquals(6_000L, PlayerChrome.AUTO_HIDE_MS)
    }

    // ── teardown (spec 2026-11-30, audit P3) ─────────────────────────────

    @Test
    fun `release stops the countdown a held-up bar would otherwise repost forever`() {
        // A panel holds the bar up: the host answers no, so every firing reposts
        // itself (U-F1) - that repost is a Handler post that holds the chrome,
        // its host and the activity behind it.
        val host = FakeHost().apply { mayAutoHide = false }
        val chrome = PlayerChrome(inflateChrome(), host)
        val looper = shadowOf(Looper.getMainLooper())

        chrome.show()
        looper.idleFor(Duration.ofMillis(PlayerChrome.AUTO_HIDE_MS + 100))
        assertEquals("the first beat asks the host whether it may hide", 1, host.autoHideAsks)
        looper.idleFor(Duration.ofMillis(2 * PlayerChrome.AUTO_HIDE_MS + 100))
        assertEquals(
            "a held-up bar keeps its countdown alive - the U-F1 repost",
            3,
            host.autoHideAsks
        )
        assertTrue("and the bar is still up, as it must be while a panel owns it", chrome.isVisible)

        chrome.release()
        looper.idleFor(Duration.ofSeconds(60))
        assertEquals(
            "after release nothing runs again - the pending post is the chain that " +
                "pinned the destroyed activity (P3)",
            3,
            host.autoHideAsks
        )
    }

    @Test
    fun `release is idempotent and safe before the first show`() {
        val host = FakeHost()
        val chrome = PlayerChrome(inflateChrome(), host)

        // Unposted runnable: a no-op, not a crash, and the chrome is still usable.
        chrome.release()
        chrome.release()

        chrome.show()
        shadowOf(Looper.getMainLooper())
            .idleFor(Duration.ofMillis(PlayerChrome.AUTO_HIDE_MS + 100))
        assertTrue(
            "a chrome released before its first show still arms and hides normally",
            !chrome.isVisible
        )
    }

    // ── skip prompt focus (spec 2026-11-30, audit P4) ────────────────────

    @Test
    fun `the skip prompt takes the D-pad only while it is up`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())

        assertTrue(
            "a hidden prompt must not take focus - it is GONE, so the press " +
                "would be handed to nothing",
            !chrome.focusSkipIntro()
        )

        chrome.setSkipIntro("SKIP INTRO")
        assertTrue("a visible prompt takes it", chrome.focusSkipIntro())
        assertTrue(
            "and the focus is really on the prompt, not merely requested",
            layer.findViewById<View>(R.id.chrome_skip_intro).isFocused
        )
    }

    @Test
    fun `the bar's UP follows the host, and the prompt's DOWN comes back to the bar`() {
        // An engine that names the prompt while it is up (the MPV answer, P4):
        // every control button's UP is re-pointed the moment the prompt appears,
        // not only on the next bar raise.
        val host = FakeHost().apply { focusUpTarget = R.id.chrome_skip_intro }
        val layer = inflateChrome()
        PlayerChrome(layer, host).setSkipIntro("SKIP INTRO")

        assertEquals(
            "UP from the bar must land on the prompt while it is up",
            R.id.chrome_skip_intro,
            layer.findViewById<View>(R.id.chrome_btn_play_pause).nextFocusUpId
        )
        assertEquals(
            "UP from the scrub bar lands there too - it is not one of the " +
                "labelled buttons, so the chrome must name the target for it",
            R.id.chrome_skip_intro,
            layer.findViewById<View>(R.id.chrome_seekbar).nextFocusUpId
        )
        assertEquals(
            "and DOWN from the prompt must come back to the bar, not to " +
                "whatever the focus search happens to find",
            R.id.chrome_btn_play_pause,
            layer.findViewById<View>(R.id.chrome_skip_intro).nextFocusDownId
        )
    }

    @Test
    fun `MPV parks on the prompt and names it as the bar's UP target`() {
        val mpv = source(MPV)
        assertTrue(
            "MPV must take the chrome's skip park, not its play/pause default",
            mpv.contains(
                "override fun chromeFocusPrimary(): Boolean = chrome?.focusSkipIntro() == true"
            )
        )
        val upTarget = mpv.substringAfter("override fun chromeFocusUpTargetId(): Int =", "")
            .substringBefore("companion object")
        assertTrue(
            "and UP while the prompt is up must name it, or the chrome aims the " +
                "press at the scrub bar and the prompt is unreachable in one press",
            upTarget.contains("chrome?.isSkipIntroVisible == true") &&
                upTarget.contains("R.id.chrome_skip_intro") &&
                upTarget.contains("R.id.chrome_seekbar")
        )
        assertTrue(
            "the button stays the chrome's: MPV must not add Exo's own skip field",
            !mpv.contains("findViewById(R.id.chrome_skip_intro)")
        )
    }

    @Test
    fun `both engines tear the chrome down, and Exo cancels it on stop`() {
        val exo = source(EXO)
        val mpv = source(MPV)
        val exoStop = exo.substringAfter("override fun onStop()")
            .substringBefore("override fun onDestroy()")
        val exoDestroy = exo.substringAfter("override fun onDestroy()")
        val mpvDestroy = mpv.substringAfter("override fun onDestroy()")

        assertTrue(
            "Exo's stopped session must cancel the countdown - the MPV line it " +
                "never had, or a backgrounded panel-open session wakes every six " +
                "seconds for nothing (P3)",
            exoStop.contains("chrome?.cancelAutoHide()")
        )
        assertTrue(
            "Exo's destroyed session must release the chrome's own timer (P3)",
            exoDestroy.contains("chrome?.release()")
        )
        assertTrue(
            "and MPV gets the same teardown, so a future policy override cannot " +
                "re-open the hole by forgetting onStop (P3)",
            mpvDestroy.contains("chrome?.release()")
        )
    }

    // ── labels (spec 2026-11-17) ────────────────────────────────────────

    @Test
    fun `every icon-only button carries its label as the platform tooltip`() {
        val layer = inflateChrome()
        PlayerChrome(layer, FakeHost())

        labelIds.forEach { id ->
            val button = layer.findViewById<View>(id)
            val name = context.resources.getResourceName(id)
            assertTrue("$name has a label", !button.contentDescription.isNullOrBlank())
            assertEquals(
                "$name: the tooltip is the same string TalkBack reads (F7)",
                button.contentDescription.toString(),
                button.tooltipText.toString()
            )
        }
    }

    @Test
    fun `play pause names the action it will perform`() {
        val host = FakeHost().apply { playing = true }
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)
        val button = layer.findViewById<View>(R.id.chrome_btn_play_pause)

        assertEquals("Pause", button.contentDescription.toString())
        assertEquals("Pause", button.tooltipText.toString())

        host.playing = false
        chrome.refreshProgress()
        assertEquals("Play", button.contentDescription.toString())
        assertEquals("Play", button.tooltipText.toString())
    }

    @Test
    fun `the focus label shows the focused button and clears on hide`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host = FakeHost())
        chrome.show()
        val label = layer.findViewById<TextView>(R.id.chrome_focus_label)
        val source = layer.findViewById<View>(R.id.chrome_btn_source)
        val info = layer.findViewById<View>(R.id.chrome_btn_info)

        assertTrue("source takes focus", source.requestFocus())
        assertEquals("Change source", label.text.toString())

        // A blur from the control being LEFT must not wipe the one just focused:
        // the old view's loss and the new view's gain are one dispatch.
        assertTrue("info takes focus", info.requestFocus())
        assertEquals("Stream info", label.text.toString())

        chrome.hide()
        assertEquals("the bar taking itself down takes the label", "", label.text.toString())
    }

    @Test
    fun `a label appearing never moves the bar`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())
        chrome.show()
        val width = 1280
        val height = 720
        layoutAt(layer, width, height)
        val button = layer.findViewById<View>(R.id.chrome_btn_source)
        val before = button.left

        // The label view took the spacer's own slot, so filling it in cannot
        // change the row's arithmetic (F3/S5).
        assertTrue(layer.findViewById<View>(R.id.chrome_btn_info).requestFocus())
        assertEquals("Stream info", layer.findViewById<TextView>(R.id.chrome_focus_label).text.toString())
        layoutAt(layer, width, height)

        assertEquals("no button moved when the label appeared", before, button.left)
    }

    // ── chapters ─────────────────────────────────────────────────────────

    @Test
    fun `chapter marks render when set and clear when empty`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())
        val bar = layer.findViewById<ChapterSeekBar>(R.id.chrome_seekbar)

        val marks = listOf(
            ChapterMark(0L, "Cold open"),
            ChapterMark(600_000L, "Part two")
        )
        chrome.setChapters(marks, 3_600_000L)
        assertEquals(marks, bar.chapterMarks)
        assertEquals(3_600_000L, bar.chapterDurationMs)

        chrome.setChapters(emptyList(), 0L)
        assertTrue(
            "with no marks the bar draws exactly like the stock SeekBar it replaces",
            bar.chapterMarks.isEmpty()
        )
    }

    // ── the shared layout ────────────────────────────────────────────────

    @Test
    fun `the shared layout carries the whole overlay under neutral ids`() {
        val layer = inflateChrome()
        val ids = listOf(
            R.id.chrome_root, R.id.chrome_clock, R.id.chrome_ends_at,
            R.id.chrome_clear_logo, R.id.chrome_item_name,
            R.id.chrome_episode_label, R.id.chrome_episode_title, R.id.chrome_overview,
            R.id.chrome_badge_row, R.id.chrome_cast_section, R.id.chrome_cast_row,
            R.id.chrome_seekbar_row, R.id.chrome_seekbar, R.id.chrome_position,
            R.id.chrome_duration,
            R.id.chrome_btn_play_pause, R.id.chrome_btn_next, R.id.chrome_btn_source,
            R.id.chrome_btn_audio, R.id.chrome_btn_subtitle, R.id.chrome_btn_speed,
            R.id.chrome_btn_aspect, R.id.chrome_btn_player_switch,
            R.id.chrome_btn_player_external, R.id.chrome_btn_info, R.id.chrome_btn_settings,
            R.id.chrome_focus_label, R.id.chrome_skip_intro
        )
        ids.forEach { id ->
            assertTrue(
                "the shared overlay must declare " +
                    context.resources.getResourceName(id),
                layer.findViewById<View>(id) != null
            )
        }
    }

    @Test
    fun `the shared chrome is themed by the shared walk`() {
        AppPreferences.setAmoledBlack(context, true)
        val layer = inflateChrome()

        retintPlayerChrome(layer, context)

        val button = layer.findViewById<ImageView>(R.id.chrome_btn_play_pause)
        val selector = button.background as StateListDrawable
        selector.setState(intArrayOf())
        val plate = selector.current as GradientDrawable
        assertEquals(
            "the one shared overlay must follow the AMOLED toggle exactly as the " +
                "activity roots did",
            0xFF06080B.toInt(),
            plate.color?.defaultColor
        )
    }

    // ── the scrub row on a session with nothing to scrub ─────────────────

    @Test
    fun `a session with no timeline has no scrub row at all`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())
        val row = layer.findViewById<View>(R.id.chrome_seekbar_row)

        chrome.setSeekAvailable(false)
        assertEquals(View.GONE, row.visibility)

        // And showing the bar does not bring it back: a live channel's overlay
        // rises and falls on every press, and an unconditional fade-in would
        // put the dead control back up on the first one.
        chrome.show()
        assertEquals(View.GONE, row.visibility)
    }

    @Test
    fun `a session with a timeline keeps the scrub row`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())

        chrome.setSeekAvailable(false)
        chrome.setSeekAvailable(true)

        assertEquals(
            View.VISIBLE,
            layer.findViewById<View>(R.id.chrome_seekbar_row).visibility
        )
    }

    @Test
    fun `no control aims UP at the hidden row`() {
        val host = FakeHost().apply { focusUpTarget = R.id.chrome_btn_speed }
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, host)

        chrome.setSeekAvailable(false)

        val buttons = listOf(
            R.id.chrome_btn_play_pause, R.id.chrome_btn_next, R.id.chrome_btn_source,
            R.id.chrome_btn_episodes, R.id.chrome_btn_audio, R.id.chrome_btn_subtitle,
            R.id.chrome_btn_speed, R.id.chrome_btn_aspect, R.id.chrome_btn_player_switch,
            R.id.chrome_btn_player_external, R.id.chrome_btn_info, R.id.chrome_btn_settings
        )
        buttons.forEach { id ->
            val button = layer.findViewById<View>(id)
            assertEquals(
                "focus must never be aimed at the GONE bar from " +
                    context.resources.getResourceName(id),
                R.id.chrome_btn_speed,
                button.nextFocusUpId
            )
        }
    }

    @Test
    fun `a session with a timeline aims UP at its scrub bar`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())

        chrome.setSeekAvailable(true)

        assertEquals(
            R.id.chrome_seekbar,
            layer.findViewById<View>(R.id.chrome_btn_play_pause).nextFocusUpId
        )
    }

    @Test
    fun `the hidden row is not one of the controls that holds the bar open`() {
        val layer = inflateChrome()
        val chrome = PlayerChrome(layer, FakeHost())
        chrome.setSeekAvailable(false)

        // Focused controls restart the auto-hide; the bar is inside the hidden
        // row, so it can never be the thing keeping the overlay up on live.
        chrome.show()
        shadowOf(Looper.getMainLooper()).idle()

        val bar = layer.findViewById<View>(R.id.chrome_seekbar)
        assertTrue("a hidden bar cannot hold focus", !bar.isFocused)
    }

    // ── test double ──────────────────────────────────────────────────────

    /**
     * A host that records which callbacks fired, and reports a controllable
     * playhead. It is the rename the activities implement: nothing here is
     * overlay logic.
     */
    /** The twelve labelled buttons, in bar order (F1). */
    private val labelIds = listOf(
        R.id.chrome_btn_play_pause, R.id.chrome_btn_next, R.id.chrome_btn_source,
        R.id.chrome_btn_episodes, R.id.chrome_btn_audio, R.id.chrome_btn_subtitle,
        R.id.chrome_btn_speed, R.id.chrome_btn_aspect, R.id.chrome_btn_player_switch,
        R.id.chrome_btn_player_external, R.id.chrome_btn_info, R.id.chrome_btn_settings
    )

    /** A real measure/layout pass, so "nothing moved" is a layout fact. */
    private fun layoutAt(view: View, width: Int, height: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, width, height)
    }

    /** Read-only pin on the player sources, for the teardown wiring. */
    private fun source(relative: String): String {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = java.io.File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = java.io.File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        error("src/main/java not found above ${System.getProperty("user.dir")}")
    }

    private class FakeHost : PlayerChromeHost {
        val calls = mutableListOf<String>()
        var playing = false
        var positionMs = 0L
        var durationMs = 0L

        /** What the host answers [chromeMayAutoHide] with, and how often it was asked. */
        var mayAutoHide = true
        var autoHideAsks = 0

        /** Where the host says UP goes; the layout's own answer by default. */
        var focusUpTarget = R.id.chrome_seekbar

        override fun chromeMayAutoHide(): Boolean {
            autoHideAsks++
            return mayAutoHide
        }

        override fun chromeIsPlaying() = playing
        override fun chromePositionMs() = positionMs
        override fun chromeDurationMs() = durationMs
        override fun onChromePlayPause() { calls += "playPause" }
        override fun onChromeSeekTo(positionMs: Long) { calls += "seekTo" }
        override fun onChromeNext() { calls += "next" }
        override fun onChromeOpenSourcePicker() { calls += "source" }
        override fun onChromeOpenAudioPicker() { calls += "audio" }
        override fun onChromeOpenSubtitlePicker() { calls += "subtitle" }
        override fun onChromeOpenSpeedPicker() { calls += "speed" }
        override fun onChromeOpenAspectPicker() { calls += "aspect" }
        override fun onChromeOpenSettings() { calls += "settings" }
        override fun onChromeOpenInfo() { calls += "info" }
        override fun onChromeSwitchPlayer() { calls += "switch" }
        override fun onChromeOpenExternal() { calls += "external" }
        override fun onChromeSkipIntro() { calls += "skipIntro" }
        override fun chromeTitleInfo() = ChromeTitleInfo()
        override fun chromeFocusUpTargetId() = focusUpTarget

        /** The cast tap the host owes every tile the band draws (F1.4). */
        override fun onChromeCastPressed(member: PlayerCastMember) {
            calls += "cast:${member.name}"
        }
    }

    private companion object {
        const val PLAYER = "com/kennyb1201/kbstream/ui/player"
        const val EXO = "$PLAYER/NativePlayerActivity.kt"
        const val MPV = "$PLAYER/MpvPlayerActivity.kt"
    }
}
