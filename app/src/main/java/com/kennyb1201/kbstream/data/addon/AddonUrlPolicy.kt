package com.kennyb1201.kbstream.data.addon

import java.net.URI

/**
 * Addons Batch G URL policy: private/LAN add-ons are legitimate, so these are
 * warn-and-allow, never a silent accept and never a hard block. A public HTTPS
 * address needs no warning.
 */
object AddonUrlPolicy {

    enum class Risk { NONE, CLEARTEXT, PRIVATE_ADDRESS, LOCALHOST, DOWNGRADE_REDIRECT, UNSUPPORTED_SCHEME }

    fun isOpenableExternal(url: String?): Boolean {
        val value = url?.trim().orEmpty()
        return value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)
    }

    fun riskOf(url: String?): Risk {
        val value = url?.trim().orEmpty()
        if (value.isEmpty()) return Risk.UNSUPPORTED_SCHEME
        val uri = runCatching { URI(value) }.getOrNull() ?: return Risk.UNSUPPORTED_SCHEME
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") return Risk.UNSUPPORTED_SCHEME
        if (scheme == "http") return Risk.CLEARTEXT
        val host = uri.host?.lowercase().orEmpty()
        if (host == "localhost" || host == "127.0.0.1" || host == "::1") return Risk.LOCALHOST
        if (isPrivateHost(host)) return Risk.PRIVATE_ADDRESS
        return Risk.NONE
    }

    fun requiresWarning(url: String?): Boolean = riskOf(url) != Risk.NONE

    /** True when a redirect from HTTPS to this target downgrades transport. */
    fun isDowngrade(originalUrl: String?, redirectTarget: String?): Boolean =
        originalUrl.orEmpty().trim().startsWith("https://", ignoreCase = true) &&
            redirectTarget.orEmpty().trim().startsWith("http://", ignoreCase = true)

    private fun isPrivateHost(host: String): Boolean {
        if (host.isBlank()) return false
        if (host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("169.254.")) {
            return true
        }
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size == 4 && parts[0] == 172 && parts[1] in 16..31) return true
        if (host.contains(':') && (host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80"))) {
            return true
        }
        return host.endsWith(".local", ignoreCase = true)
    }
}
