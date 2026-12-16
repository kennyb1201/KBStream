package com.kennyb1201.kbstream.ui.player

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The compact OSD's only background: a soft elliptical dark scrim that fades
 * to fully transparent at every edge. The shader is built when the bounds
 * change, never per frame, and drawing is one rect with no allocations.
 */
internal class LiveOsdScrimDrawable : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val width = bounds.width().coerceAtLeast(1).toFloat()
        val height = bounds.height().coerceAtLeast(1).toFloat()
        val colors = intArrayOf(
            0x99000000.toInt(),
            0x55000000,
            0x00000000
        )
        val stops = floatArrayOf(0f, 0.55f, 1f)
        val shader = RadialGradient(
            0f,
            0f,
            1f,
            colors,
            stops,
            Shader.TileMode.CLAMP
        )
        val matrix = Matrix()
        matrix.setScale(width / 2f, height / 2f)
        matrix.postTranslate(bounds.left + width / 2f, bounds.top + height / 2f)
        shader.setLocalMatrix(matrix)
        paint.shader = shader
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
