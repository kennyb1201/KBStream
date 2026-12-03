package com.kennyb1201.kbstream.ui.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.min

/**
 * An `AppCompatImageView` that always draws its content as a circle (field,
 * 2026-12-03).
 *
 * AppCompat's subclass, not the platform one: lint's `AppCompatCustomView` rule
 * is an error in this build, because a custom view inflated from a layout must
 * take its tinting and vector support from AppCompat on API levels where the
 * platform's own does not provide them.
 *
 * The player's cast tiles asked for a circle with `clipToOutline="true"` over an
 * oval `circle_avatar_bg`, and that is the compositor's clip: the outline is
 * handed to the render node, and the framework only applies it when the window
 * is hardware-accelerated. On the Firestick the band came out square while the
 * onn and TCL boxes drew the same tile round - same APK, same layout, different
 * render path - which is exactly the shape of a clip that is silently skipped.
 *
 * So the circle is in the DRAWING rather than around it: the canvas is clipped
 * before the image is painted, in software or hardware, on any GPU. The layout's
 * `clipToOutline` and oval background stay, which keeps the placeholder and the
 * tile's own background reading the same; they are no longer what makes the
 * photo round.
 */
class CircularImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val clip = Path()

    override fun onDraw(canvas: Canvas) {
        val diameter = min(width, height).toFloat()
        if (diameter <= 0f) {
            super.onDraw(canvas)
            return
        }
        clip.reset()
        clip.addCircle(width / 2f, height / 2f, diameter / 2f, Path.Direction.CW)
        val checkpoint = canvas.save()
        canvas.clipPath(clip)
        super.onDraw(canvas)
        canvas.restoreToCount(checkpoint)
    }
}
