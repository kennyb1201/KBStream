package com.kennyb1201.kbstream.ui.player

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The full-width OSD's only background: a soft vertical dark scrim that keeps
 * a plateau across the full width behind the text and fades to fully
 * transparent at the top and bottom edges. A linear gradient is used because
 * the OSD is wide and short (spec 2026-12-16 F2); a radial gradient stretched
 * into that aspect left the outer text under-faded. The shader is built when
 * the bounds change, never per frame, and drawing is one rect with no
 * allocations.
 */
internal class LiveOsdScrimDrawable : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        isDither = true
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val height = bounds.height().coerceAtLeast(1).toFloat()
        // Bottom-up: a short transparent lead-in keeps the bottom edge from
        // reading as a rectangle, the plateau covers the text across the full
        // width, and the top fades to zero so the video shows through.
        val colors = intArrayOf(
            0x00000000,
            0xB3000000.toInt(),
            0x99000000.toInt(),
            0x00000000
        )
        val stops = floatArrayOf(0f, 0.10f, 0.62f, 1f)
        paint.shader = LinearGradient(
            0f,
            bounds.bottom.toFloat(),
            0f,
            bounds.top.toFloat(),
            colors,
            stops,
            Shader.TileMode.CLAMP
        )
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val rect = bounds
        if (rect.isEmpty) return
        canvas.drawRect(rect, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
