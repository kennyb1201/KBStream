package com.kennyb1201.kbstream.data.debrid

import java.net.URI

/**
 * Copy and pure rules for adding a TorBox web download (spec F2).
 *
 * TorBox web downloads fetch from supported file hosters, not arbitrary direct
 * links. The link can carry a hoster token, so it is never logged or put in
 * diagnostics; only the refusal code and hoster-match flag are recorded.
 */
internal object TorBoxWebRules {

    const val ROW_LABEL = "Add a web download"
    const val ROW_DESCRIPTION =
        "Paste a file-host link and TorBox will fetch it to your cloud."
    const val NO_KEY_DESCRIPTION = "Add a TorBox API key first."
    const val HINT = "Works with supported file hosts. TorBox checks the link when you add it."
    const val HOSTER_WARNING =
        "This host isn't on TorBox's supported list — it may be refused."
    const val SUCCESS_MESSAGE =
        "Added — TorBox is fetching it. Find it under TorBox cloud files."
    const val TIMEOUT_MESSAGE =
        "Couldn't confirm — check TorBox cloud files before adding it again."

    /** Disables Add until the field holds a syntactically valid http(s) URL. */
    fun isValidUrl(raw: String): Boolean {
        val value = raw.trim()
        if (value.isEmpty() || value.any { it.isWhitespace() }) return false
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        return !uri.host.isNullOrBlank()
    }

    /** True when the link matches one of TorBox's supported hoster patterns. */
    fun matchesHoster(patterns: List<String>, link: String): Boolean =
        patterns.any { pattern ->
            runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
                .getOrNull()
                ?.let { regex ->
                    runCatching { regex.containsMatchIn(link) }.getOrDefault(false)
                } ?: false
        }

    fun refusalMessage(code: String): String =
        "TorBox refused that link (${TorBoxManageRules.sanitizeCode(code)})."

    fun diagnosticsMatch(patterns: List<String>?, link: String): String = when {
        patterns == null -> "-"
        patterns.isEmpty() -> "0"
        matchesHoster(patterns, link) -> "1"
        else -> "0"
    }
}
