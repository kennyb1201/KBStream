package com.kennyb1201.kbstream.data.settings

/**
 * The longest text an API-key / PIN field accepts on save (follow-up 4,
 * 2026-12-15).
 *
 * Every real credential this app takes is one short token: MDBList is a few
 * digits, OMDb and OpenSubtitles keys are tens of characters, TVDB's key is a
 * 36-character UUID and its PIN a handful of digits. 256 is far beyond any of
 * them and far below a diagnostics paste.
 */
public const val MAX_API_KEY_LENGTH: Int = 256

/**
 * Why an API-key / PIN value is refused on save, or null when it may be saved.
 *
 * Field report (2026-12-15, 0.9.929 TV): a full diagnostics paste landed in the
 * TVDB key field and was saved. A key is one token, so interior whitespace (a
 * space, tab or line break) means a paste of prose or a report, and anything
 * past [MAX_API_KEY_LENGTH] is far beyond a real key. Blank is accepted: that
 * is how a field clears itself.
 *
 * Pure, so the rule is exercised in a JVM test; the screens show the returned
 * words and keep the previous value.
 */
public fun apiKeyValueRejection(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    if (value.any { it.isWhitespace() || it.isISOControl() }) {
        return "Refused — a key has no spaces or line breaks. The earlier value is kept."
    }
    if (value.length > MAX_API_KEY_LENGTH) {
        return "Refused — that text is too long to be a key. The earlier value is kept."
    }
    return null
}
