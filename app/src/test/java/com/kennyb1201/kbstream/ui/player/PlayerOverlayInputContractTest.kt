package com.kennyb1201.kbstream.ui.player

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The overlay's two input paths, driven rather than string-matched
 * (spec 2026-11-30, Fix A and Fix B).
 *
 * Fix A: the Exo engine's actor chips drew but did nothing, because the band's
 * tap listener was attached only for a host that implemented an optional cast
 * interface - and the Exo engine did not. Nothing about the tile looked wrong, so
 * only a test that rebuilds the band the way the first-frame repaint does and
 * then PRESSES a tile would have caught it. That is the first test here.
 *
 * Fix B: the chapter strip's buttons were focusable and tappable in XML, but the
 * D-pad graph never pointed at them and nothing re-attached their taps when the
 * row appeared. The second test drives the chrome's own entry point and reads the
 * links back off the views.
 *
 * Both go through [PlayerChrome]'s public surface exactly as the activities do,
 * so a future regression in the wiring fails here instead of on a television.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = PlayerOverlayInputContractTest.NoopApplication::class)
class PlayerOverlayInputContractTest {

    /** The real Application starts work nothing here needs. */
    class NoopApplication : Application()

    /**
     * `View.hasOnClickListener()` is @hide: present at runtime, absent from the
     * SDK stub these tests compile against, so ask for it reflectively.
     */
    private fun View.hasOnClickListener(): Boolean =
        javaClass.getMethod("hasOnClickListener").invoke(this) as Boolean

    private val context
        get() = ApplicationProvider.getApplicationContext<Application>()

    private val cast = listOf(
        PlayerCastMember(id = 1, name = "Ada", character = "The Mechanic", profilePath = null),
        PlayerCastMember(id = 2, name = "Grace", character = null, profilePath = null)
    )

    // ── Fix A ────────────────────────────────────────────────────────────

    @Test
    fun `a cast tile still reaches the host after the first-frame repaint`() {
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val host = RecordingHost(cast)
        val chrome = PlayerChrome(layer, host)

        // Setup, then the first-frame repaint: the exact sequence that wiped the
        // Exo engine's listener-less band in the field.
        chrome.refreshTitle(LogoRepaint.SETUP)
        chrome.refreshTitle(LogoRepaint.FIRST_FRAME)
        // ...and a source switch re-binds it once more.
        chrome.refreshTitle(LogoRepaint.SWITCH)

        val row = layer.findViewById<LinearLayout>(R.id.chrome_cast_row)
        assertEquals("the repaints still paint one tile per member", cast.size, row.childCount)
        val tiles = (0 until row.childCount).map { row.getChildAt(it) }
        tiles.forEachIndexed { index, tile ->
            assertTrue(
                "tile $index must carry a tap listener after every repaint - a band that " +
                    "draws without one is the Fix A bug",
                tile.hasOnClickListener()
            )
            tile.performClick()
        }
        assertEquals(
            "and the taps reach the host, in band order",
            listOf("Ada", "Grace"),
            host.pressed.map { it.name }
        )
    }

    @Test
    fun `the setup paint binds the band without re-issuing the logo`() {
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val host = RecordingHost(cast)
        val chrome = PlayerChrome(layer, host)

        // What the Exo engine's setup paint calls, instead of a refreshTitle()
        // that would cancel the logo load already on its way.
        chrome.refreshCastBand()

        val row = layer.findViewById<LinearLayout>(R.id.chrome_cast_row)
        assertEquals(
            "the band is populated from setup, not only after the first frame",
            cast.size,
            row.childCount
        )
        assertTrue(
            "and its tiles are pressable from that first paint",
            (0 until row.childCount).all { row.getChildAt(it).hasOnClickListener() }
        )
    }

    // ── Fix B ────────────────────────────────────────────────────────────

    @Test
    fun `the chapter strip joins the D-pad graph while it is visible`() {
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val chrome = PlayerChrome(layer, RecordingHost(emptyList()))

        val slot = layer.findViewById<LinearLayout>(R.id.chrome_extra_seek)
        val strip = LayoutInflater.from(context)
            .inflate(R.layout.player_chapter_row, slot, false)
        slot.addView(strip)
        slot.visibility = View.VISIBLE

        val seek = layer.findViewById<View>(R.id.chrome_seekbar)
        val prev = strip.findViewById<View>(R.id.chapter_prev)
        val next = strip.findViewById<View>(R.id.chapter_next)

        // The XML's own default, which the strip must leave when it is gone.
        assertEquals(
            "DOWN from the seek bar goes to play/pause while no strip is up",
            R.id.chrome_btn_play_pause,
            seek.nextFocusDownId
        )

        chrome.setChapterStripVisible(true)

        assertEquals(
            "DOWN from the seek bar must land on PREV - this is the D-pad orphan",
            R.id.chapter_prev,
            seek.nextFocusDownId
        )
        assertEquals("UP from PREV returns to the seek bar", R.id.chrome_seekbar, prev.nextFocusUpId)
        assertEquals("UP from NEXT returns to the seek bar", R.id.chrome_seekbar, next.nextFocusUpId)
        assertEquals(
            "DOWN from either button lands on play/pause, not nowhere",
            R.id.chrome_btn_play_pause,
            prev.nextFocusDownId
        )
        assertEquals(
            R.id.chrome_btn_play_pause,
            next.nextFocusDownId
        )

        chrome.setChapterStripVisible(false)

        assertEquals(
            "and the seek bar points back at play/pause when the strip goes",
            R.id.chrome_btn_play_pause,
            seek.nextFocusDownId
        )
    }

    @Test
    fun `a re-raise keeps the strip's links - show does not orphan them`() {
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val chrome = PlayerChrome(layer, RecordingHost(emptyList()))
        val slot = layer.findViewById<LinearLayout>(R.id.chrome_extra_seek)
        val strip = LayoutInflater.from(context)
            .inflate(R.layout.player_chapter_row, slot, false)
        slot.addView(strip)
        slot.visibility = View.VISIBLE
        val seek = layer.findViewById<View>(R.id.chrome_seekbar)
        val prev = strip.findViewById<View>(R.id.chapter_prev)

        chrome.setChapterStripVisible(true)
        chrome.show()
        chrome.show()

        assertEquals(
            "every show() re-points the bar's own buttons; the strip's links must " +
                "survive that pass",
            R.id.chapter_prev,
            seek.nextFocusDownId
        )
        assertEquals(R.id.chrome_seekbar, prev.nextFocusUpId)
    }

    @Test
    fun `hiding the strip hands the D-pad back instead of stranding it`() {
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val chrome = PlayerChrome(layer, RecordingHost(emptyList()))
        val slot = layer.findViewById<LinearLayout>(R.id.chrome_extra_seek)
        val strip = LayoutInflater.from(context)
            .inflate(R.layout.player_chapter_row, slot, false)
        slot.addView(strip)
        slot.visibility = View.VISIBLE
        val seek = layer.findViewById<View>(R.id.chrome_seekbar)
        val prev = strip.findViewById<View>(R.id.chapter_prev)

        chrome.setChapterStripVisible(true)
        chrome.show()
        assertTrue("PREV can take the D-pad", prev.requestFocus())

        // A source switch empties the marks and hides the row under the viewer's
        // finger: a GONE view cannot keep focus, or the next press is lost.
        chrome.setChapterStripVisible(false)
        assertTrue(
            "focus lands back on the seek bar rather than on a hidden button",
            seek.isFocused
        )
    }

    @Test
    fun `the strip's focus change keeps the engine's pill listener`() {
        val layer = LayoutInflater.from(context).inflate(R.layout.player_chrome, null)
        val chrome = PlayerChrome(layer, RecordingHost(emptyList()))
        val slot = layer.findViewById<LinearLayout>(R.id.chrome_extra_seek)
        val strip = LayoutInflater.from(context)
            .inflate(R.layout.player_chapter_row, slot, false)
        slot.addView(strip)
        slot.visibility = View.VISIBLE
        val prev = strip.findViewById<View>(R.id.chapter_prev)

        // What each activity installs at inflation, for the focus accent.
        var engineListenerFired = false
        prev.setOnFocusChangeListener { _, _ -> engineListenerFired = true }

        chrome.setChapterStripVisible(true)
        prev.onFocusChangeListener?.onFocusChange(prev, true)

        assertTrue(
            "the chrome composes the hold with the engine's listener - replacing it " +
                "would silently drop the chapter pill's focus accent",
            engineListenerFired
        )
    }

    /** A host that records what the overlay hands back. */
    private class RecordingHost(
        private val cast: List<PlayerCastMember>
    ) : PlayerChromeHost {
        val pressed = mutableListOf<PlayerCastMember>()

        override fun chromeIsPlaying() = true
        override fun chromePositionMs() = 0L
        override fun chromeDurationMs() = 0L
        override fun onChromePlayPause() {}
        override fun onChromeSeekTo(positionMs: Long) {}
        override fun onChromeNext() {}
        override fun onChromeOpenSourcePicker() {}
        override fun onChromeOpenAudioPicker() {}
        override fun onChromeOpenSubtitlePicker() {}
        override fun onChromeOpenSpeedPicker() {}
        override fun onChromeOpenAspectPicker() {}
        override fun onChromeOpenSettings() {}
        override fun onChromeOpenInfo() {}
        override fun onChromeSwitchPlayer() {}
        override fun onChromeOpenExternal() {}
        override fun onChromeSkipIntro() {}
        override fun chromeTitleInfo() = ChromeTitleInfo(cast = cast)
        override fun onChromeCastPressed(member: PlayerCastMember) {
            pressed += member
        }
    }
}
