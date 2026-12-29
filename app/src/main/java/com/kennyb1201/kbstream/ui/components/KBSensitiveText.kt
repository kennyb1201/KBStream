package com.kennyb1201.kbstream.ui.components

/**
 * Batch F4: a name or link shown in a dialog may carry a token. Paint it masked
 * by default; the full value is still available to the viewer (long press in the
 * dialog, or TalkBack through the full-name description).
 *
 * This is display-only. No request, log or stored value is changed here.
 */
internal fun maskCredentialText(raw: String): String {
    if (raw.isBlank()) return raw
    var text = raw

    // Query parameters that name a credential, in a URL or a bare query string.
    val parameter = Regex(
        "(?i)((?:token|api[_-]?key|key|secret|password|pass|auth|signature|sig)=)([^&\\s]+)"
    )
    text = parameter.replace(text) { match -> match.groupValues[1] + "••••" }

    // URL userinfo and the whole query/fragment: either can carry a token.
    val schemeAt = text.indexOf("://")
    if (schemeAt >= 0) {
        val authorityStart = schemeAt + 3
        val authorityEnd = text.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
            .let { if (it < 0) text.length else it }
        val authority = text.substring(authorityStart, authorityEnd)
        val at = authority.lastIndexOf('@')
        if (at >= 0) {
            text = text.substring(0, authorityStart) +
                "••••" +
                authority.substring(at) +
                text.substring(authorityEnd)
        }
        val queryAt = text.indexOf('?', schemeAt)
        val fragmentAt = text.indexOf('#', schemeAt)
        val cut = listOf(queryAt, fragmentAt).filter { it >= 0 }.minOrNull()
        if (cut != null) {
            val marker = if (cut == queryAt) '?' else '#'
            text = text.substring(0, cut) + marker + "••••"
        }
    }

    // A long opaque token with no key= around it.
    val opaque = Regex("[A-Za-z0-9_-]{24,}")
    text = opaque.replace(text) { match ->
        if (match.value.any { it.isDigit() }) "••••" else match.value
    }
    return text
}
