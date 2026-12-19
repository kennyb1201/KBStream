package com.kennyb1201.kbstream.ui.components

import android.text.BidiFormatter

/**
 * Batch O1 RTL helper: wraps mixed-direction titles with Unicode directional
 * isolates only when the text contains an RTL character. Plain English returns
 * the exact same String (no extra marks, byte-identical).
 */
fun bidiSafeText(text: String): String {
    val hasRtl = text.any { ch ->
        ch in '\u0590'..'\u08FF' || ch in '\uFB1D'..'\uFDFF' || ch in '\uFE70'..'\uFEFF'
    }
    if (!hasRtl) return text
    return BidiFormatter.getInstance().unicodeWrap(text)
}
