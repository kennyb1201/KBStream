package com.kennyb1201.kbstream.ui.player

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.load
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember

private fun guestPhotoUrl(path: String?): String? {
    val clean = path?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return when {
        clean.startsWith("http://") || clean.startsWith("https://") -> clean
        clean.startsWith("/") -> "https://image.tmdb.org/t/p/w185$clean"
        else -> "https://image.tmdb.org/t/p/w185/$clean"
    }
}

/**
 * Binds the Up Next card's guest strip from the next episode's stored payload.
 * Non-interactive: the strip never takes focus, never clicks, and the card's
 * countdown / PLAY NEXT row is untouched. An episode without guests (or a cold
 * launch with no season in hand) leaves the strip GONE.
 */
internal fun bindNextUpGuests(container: LinearLayout?, guests: List<TmdbCastMember>) {
    container ?: return
    container.removeAllViews()
    if (guests.isEmpty()) {
        container.visibility = View.GONE
        container.contentDescription = null
        return
    }
    val ctx = container.context
    val density = ctx.resources.displayMetrics.density
    fun dp(value: Int): Int = (value * density).toInt()
    val shown = guests.take(4)
    shown.forEach { guest ->
        val cell = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            isClickable = false
            setPadding(0, 0, dp(10), 0)
        }
        val image = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ctx.getDrawable(R.drawable.circle_avatar_bg)
            clipToOutline = true
            contentDescription = null
            isFocusable = false
            val url = guestPhotoUrl(guest.profilePath)
            if (url == null) {
                setImageResource(R.drawable.ic_cast_placeholder)
            } else {
                runCatching { load(url) }
                    .onFailure { setImageResource(R.drawable.ic_cast_placeholder) }
            }
        }
        val name = TextView(ctx).apply {
            text = guest.name
            textSize = 10f
            setTextColor(ctx.getColor(R.color.kb_text_hi))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = dp(96)
            isFocusable = false
            isClickable = false
            setPadding(dp(5), 0, 0, 0)
        }
        cell.addView(image)
        cell.addView(name)
        container.addView(cell)
    }
    container.visibility = View.VISIBLE
    container.contentDescription = ctx.getString(
        R.string.panel_next_guests,
        shown.joinToString(", ") { it.name }
    )
}
