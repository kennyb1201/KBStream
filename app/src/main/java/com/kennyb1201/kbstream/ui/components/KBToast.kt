package com.kennyb1201.kbstream.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPlateSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi

/**
 * The one transient pill message for classic-View screens (player Activities
 * and non-composable helpers that have no Compose host). Same surface language
 * as KBFeedbackHost: 24dp capsule, raised 0.95 fill, neutral hairline and the
 * app's label colour. Existing callers keep their copy and duration.
 */
fun showPillToast(
    context: Context,
    text: String,
    long: Boolean = false,
    alpha: Float = 1f
) {
    val density = context.resources.displayMetrics.density
    fun dp(value: Int): Int = (value * density).toInt()
    val viewAlpha = alpha.coerceIn(0f, 1f)
    val toastView = TextView(context).apply {
        this.text = text
        this.alpha = viewAlpha
        setTextColor(KBTextHi.toArgb())
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        runCatching { typeface = ResourcesCompat.getFont(context, R.font.inter_medium) }
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(12), dp(20), dp(12))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(KBPlateSurface.toArgb())
            cornerRadius = 24f * density
            setStroke((1f * density).toInt().coerceAtLeast(1), KBHairline.toArgb())
        }
    }
    Toast(context.applicationContext).apply {
        duration = if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        view = toastView
        setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, dp(64))
    }.show()
}
