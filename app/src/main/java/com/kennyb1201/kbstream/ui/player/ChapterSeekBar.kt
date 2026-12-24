package com.kennyb1201.kbstream.ui.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.widget.SeekBar
import com.kennyb1201.kbstream.R

/** One chapter marker: where it starts, and its name when the file has one. */
data class ChapterMark(val timeMs: Long, val title: String?)

/**
 * The chapter tick geometry, kept in a top-level object with no Android types
 * so the position rule can be unit tested directly on the JVM (a View subclass
 * cannot be instantiated there).
 */
internal object ChapterTicks {

    /**
     * The x a mark is drawn at, or null when it should not be drawn.
     *
     * A mark before the start is clamped to the track's left; a mark past the
     * duration is dropped (null), as is every mark when the duration is
     * unknown. In an RTL layout the track mirrors, so the mark does too (G8).
     */
    fun tickX(
        timeMs: Long,
        durationMs: Long,
        trackLeft: Float,
        trackRight: Float,
        rtl: Boolean = false
    ): Float? {
        if (durationMs <= 0L) return null
        val clamped = timeMs.coerceAtLeast(0L)
        if (clamped > durationMs) return null
        val fraction = clamped.toDouble() / durationMs.toDouble()
        val offset = (trackRight - trackLeft) * fraction.toFloat()
        return if (rtl) trackRight - offset else trackLeft + offset
    }
}

/**
 * A [SeekBar] that paints a tick for each chapter marker on top of the normal
 * track.
 *
 * Paint only, by design: it never changes the bar's value or its seek
 * behaviour, so a bar with no chapters is pixel-identical to a stock SeekBar
 * and nothing downstream has to know chapters exist. The ticks are drawn after
 * `super.onDraw`, at the mark's fraction of the track, in the theme's secondary
 * colour at 40% alpha.
 *
 * The one piece of geometry worth pinning is [tickX], kept as a pure function
 * so a JVM test can assert "a mark at 50% of the duration draws at 50% of the
 * track width" without an Android harness.
 */
// A platform SeekBar, deliberately. The player chrome is a plain-Framework
// layout on Fire OS and Android TV, with no appcompat theme to inherit, and this
// view only paints ticks over the track (see the class doc). Lint's
// AppCompatCustomView asks for androidx.appcompat.widget.AppCompatSeekBar
// because appcompat is now a TRANSITIVE dependency of play-services-cast 23.0.0
// (it was not at 21.5.0); switching the class would drag the appcompat theme and
// its inflation path onto a TV player that has never used either. Suppressed at
// the one view this fires on, not project-wide, so the check still guards every
// other custom view.
@SuppressLint("AppCompatCustomView")
class ChapterSeekBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.seekBarStyle
) : SeekBar(context, attrs, defStyleAttr) {

    private var marks: List<ChapterMark> = emptyList()
    private var durationMs: Long = 0L

    /**
     * The markers currently drawn, as last handed to [setChapters]. Read-only,
     * and the seam the shared chrome's contract test asks through - the ticks
     * themselves are paint-only, so there is nothing else to observe.
     */
    internal val chapterMarks: List<ChapterMark> get() = marks

    /** The duration the markers are positioned against, as last set. */
    internal val chapterDurationMs: Long get() = durationMs

    private val density = resources.displayMetrics.density

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // The theme's secondary colour, at 40% so a tick reads as a marker on
        // the track rather than as a second progress bar.
        val secondary = context.getColor(R.color.kb_text_lo)
        color = (secondary and 0x00FFFFFF) or (TICK_ALPHA shl 24)
        strokeWidth = TICK_WIDTH_DP * density
    }

    /**
     * Replaces the drawn markers. An empty list (the default) draws exactly
     * like a stock SeekBar; [durationMs] must be positive for any tick to show.
     */
    fun setChapters(marks: List<ChapterMark>, durationMs: Long) {
        this.marks = marks
        this.durationMs = durationMs
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (durationMs <= 0L || marks.isEmpty()) return
        val left = paddingLeft.toFloat()
        val right = (width - paddingRight).toFloat()
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        marks.forEach { mark ->
            val x = ChapterTicks.tickX(mark.timeMs, durationMs, left, right, rtl)
                ?: return@forEach
            canvas.drawLine(x, 0f, x, height.toFloat(), tickPaint)
        }
    }

    private companion object {
        /** 2dp wide, full track height. */
        const val TICK_WIDTH_DP = 2f

        /** 40% alpha. */
        const val TICK_ALPHA = 0x66
    }
}
