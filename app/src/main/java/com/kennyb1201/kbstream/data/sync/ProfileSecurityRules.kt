package com.kennyb1201.kbstream.data.sync

import android.os.SystemClock
import java.net.IDN
import java.util.Base64
import java.util.Locale

/**
 * Pure/cross-cutting rules for the Profiles batches. Keeping these here means
 * the profile manager, both pickers, both editors and the lock veil all ask the
 * same questions instead of each carrying a copy.
 */
internal object ProfileLimits {
    /** Hard cap enforced in ProfileManager so a sync race cannot exceed it. */
    const val MAX_PROFILES = 20

    /** Longest stored/displayed profile name. */
    const val MAX_NAME_LENGTH = 40

    fun normalizeName(raw: String, fallback: String = "Profile"): String =
        raw.trim().take(MAX_NAME_LENGTH).ifBlank { fallback }

    /**
     * Duplicate names rule: names are refused at the editor, and the manager
     * still makes an incoming duplicate distinguishable so sync cannot merge
     * two same-looking tiles. Returns [wanted] when free, otherwise a stable
     * " (2)" style suffix bounded to the length limit.
     */
    fun uniqueName(
        wanted: String,
        existing: List<ProfileManager.Profile>,
        ignoreId: String? = null
    ): String {
        val base = normalizeName(wanted)
        val taken = existing
            .filter { it.id != ignoreId }
            .map { it.name.trim().lowercase() }
            .toSet()
        if (base.lowercase() !in taken) return base
        var n = 2
        while (true) {
            val suffix = " ($n)"
            val candidate = base.take((MAX_NAME_LENGTH - suffix.length).coerceAtLeast(1)) + suffix
            if (candidate.lowercase() !in taken) return candidate
            n++
        }
    }
}

/** Weak-PIN floor (Batch B6). Existing weak pins still verify; only new ones refuse. */
internal object PinRules {
    /**
     * True for a PIN that offers no meaningful choice: all four digits equal,
     * or a straight run (+1 or -1 each step, wrapping or not).
     */
    fun isWeak(pin: String): Boolean {
        if (pin.length != 4 || pin.any { !it.isDigit() }) return false
        val d = pin.map { it - '0' }
        if (d.all { it == d.first() }) return true
        val ascending = d.zipWithNext().all { (a, b) -> b == (a + 1) % 10 }
        val descending = d.zipWithNext().all { (a, b) -> b == (a + 9) % 10 }
        return ascending || descending
    }

    /**
     * B6: with an existing PIN, leaving the new PIN blank is no longer a
     * silent clear. True when the form is trying to remove the lock without
     * using the explicit remove action.
     */
    fun blankNewWouldStripLock(
        hasExistingPin: Boolean,
        newPin: String,
        confirmPin: String,
        currentPin: String
    ): Boolean = hasExistingPin && newPin.isBlank() && confirmPin.isBlank() && currentPin.isNotBlank()
}

/**
 * Escalating delay after repeated wrong PINs, shared by every prompt in the
 * process. Three free attempts, then growing waits (5s, 10s, 20s, capped at
 * 60s). There is no hard lock: once the wait expires the next attempt - right
 * or wrong - is accepted again, and a correct one clears the count.
 */
internal class PinDelayThrottle(
    private val freeAttempts: Int = 3,
    private val baseDelayMs: Long = 5_000L,
    private val maxDelayMs: Long = 60_000L
) {
    private var failures = 0
    private var blockedUntilMs = 0L
    private var lastDelayMs = 0L

    fun remainingMs(nowMs: Long): Long =
        (blockedUntilMs - nowMs).coerceAtLeast(0L)

    fun registerFailure(nowMs: Long): Long {
        failures++
        if (failures <= freeAttempts) {
            lastDelayMs = 0L
            blockedUntilMs = 0L
            return 0L
        }
        val steps = (failures - freeAttempts - 1).coerceAtMost(8)
        val delay = (baseDelayMs shl steps).coerceAtMost(maxDelayMs)
        lastDelayMs = delay
        blockedUntilMs = nowMs + delay
        return delay
    }

    fun registerSuccess() {
        failures = 0
        blockedUntilMs = 0L
        lastDelayMs = 0L
    }

    fun reset() = registerSuccess()

    fun failureCount(): Int = failures
    fun lastDelayMs(): Long = lastDelayMs
}

/** Process-wide PIN throttle. State survives closing/reopening a prompt. */
internal object PinAttemptThrottle {
    private val throttle = PinDelayThrottle()

    @Synchronized
    fun remainingSeconds(): Int {
        val remaining = throttle.remainingMs(SystemClock.elapsedRealtime())
        return ((remaining + 999L) / 1000L).toInt()
    }

    @Synchronized
    fun recordFailure(): Int {
        val delay = throttle.registerFailure(SystemClock.elapsedRealtime())
        return if (delay <= 0L) 0 else ((delay + 999L) / 1000L).toInt()
    }

    @Synchronized
    fun recordSuccess() = throttle.registerSuccess()

    @Synchronized
    fun reset() = throttle.reset()
}

/** Avatar input safety (Batch G2): https only, bounded data URL, valid id. */
internal object AvatarRules {
    const val MAX_AVATAR_DATA_CHARS = 300_000
    const val MAX_AVATAR_URL_CHARS = 2_048
    const val MAX_HOST_CHARS = 253

    private val SAFE_IMAGE_MIMES = setOf(
        "png", "jpeg", "jpg", "webp", "gif", "svg+xml", "avif", "bmp"
    )
    private val BASE64_BODY = Regex("[A-Za-z0-9+/=\\r\\n]+")
    private val HOST_LABEL = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val NUMERIC_HOST_LABEL = Regex("(?:0[xX][0-9a-fA-F]+|[0-9]+)")
    private val BLOCKED_HOST_SUFFIXES = listOf(
        "localhost", "local", "localdomain", "lan", "internal", "home", "intranet", "corp", "private"
    )

    fun safeRemoteUrl(url: String?): String? {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty() || clean.length > MAX_AVATAR_URL_CHARS) return null
        if (!clean.startsWith("https://", ignoreCase = true)) return null
        // Reject credentials, controls and whitespace that could smuggle a
        // second scheme into an image fetcher, and backslashes that URL parsers
        // treat as path separators (which can hide an authority).
        if (clean.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f || it == '\\' }) return null
        val rest = clean.substring(8)
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isBlank() || '@' in authority) return null
        val host: String
        val port: String?
        if (authority.startsWith('[')) {
            val close = authority.indexOf(']')
            if (close <= 1) return null
            host = authority.substring(1, close)
            val tail = authority.substring(close + 1)
            port = when {
                tail.isEmpty() -> null
                tail.startsWith(':') -> tail.substring(1)
                else -> return null
            }
            if (!isPublicIpv6(host)) return null
        } else {
            if ('[' in authority || ']' in authority) return null
            val colon = authority.lastIndexOf(':')
            if (colon >= 0 && authority.indexOf(':') != colon) return null
            host = if (colon >= 0) authority.substring(0, colon) else authority
            port = if (colon >= 0) authority.substring(colon + 1) else null
            if (!isPublicDnsHost(host)) return null
        }
        if (port != null) {
            if (port.isEmpty() || port.any { it !in '0'..'9' }) return null
            val portNumber = port.toIntOrNull() ?: return null
            if (portNumber !in 1..65535) return null
        }
        return clean
    }

    private fun isPublicDnsHost(rawHost: String): Boolean {
        if (rawHost.isBlank()) return false
        val trimmed = rawHost.trimEnd('.')
        if (trimmed.isBlank() || trimmed.length > MAX_HOST_CHARS) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        val ascii = if (lower.any { it.code > 0x7f }) {
            runCatching { IDN.toASCII(trimmed, IDN.ALLOW_UNASSIGNED) }.getOrNull() ?: return false
        } else {
            lower
        }
        if (ascii.isBlank() || ascii.length > MAX_HOST_CHARS) return false
        val labels = ascii.split('.')
        if (labels.size < 2) return false
        if (labels.any { label -> label.isEmpty() || label.length > 63 || !HOST_LABEL.matches(label) }) {
            return false
        }
        if (labels.any { it in BLOCKED_HOST_SUFFIXES }) return false
        if (labels.all { label -> NUMERIC_HOST_LABEL.matches(label) }) {
            // A host made only of numeric/hex labels is an IPv4 shorthand/dotted
            // literal, not a public DNS name: validate it as IPv4. A valid DNS
            // name may contain a numeric label (123.example.com, api.1.test),
            // which must stay accepted.
            val parts = trimmed.split('.')
            if (parts.size != 4 || parts.any { it.isEmpty() || it.any { c -> c !in '0'..'9' } }) {
                return false
            }
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            return isPublicIpv4(octets)
        }
        return true
    }

    private fun isPublicIpv4(octets: List<Int>): Boolean {
        val a = octets[0]
        val b = octets[1]
        val c = octets[2]
        if (a == 0 || a == 10 || a == 127 || a >= 224 || a == 255) return false
        if (a == 100 && b in 64..127) return false
        if (a == 169 && b == 254) return false
        if (a == 172 && b in 16..31) return false
        if (a == 192 && b == 168) return false
        if (a == 192 && b == 0 && c == 0) return false
        if (a == 198 && (b == 18 || b == 19 || b == 51)) return false
        if (a == 203 && b == 0 && c == 113) return false
        return true
    }

    private fun isPublicIpv6(rawHost: String): Boolean {
        val bytes = parseIpv6(rawHost) ?: return false
        if (bytes.size != 16) return false
        val first = bytes[0].toInt() and 0xFF
        val second = bytes[1].toInt() and 0xFF
        if (bytes.all { it == 0.toByte() }) return false // unspecified ::
        if (bytes.sliceArray(0 until 15).all { it == 0.toByte() } && bytes[15] == 1.toByte()) {
            return false // loopback ::1
        }
        if (first == 0xff) return false // multicast ff00::/8
        if (first == 0xfe && (second and 0x80) != 0) return false // link/site-local fe80::/9
        if ((first and 0xfe) == 0xfc) return false // unique local fc00::/7
        val mapped = bytes.sliceArray(0 until 10).all { it == 0.toByte() } &&
            bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
        if (mapped) {
            val ipv4 = bytes.drop(12).map { it.toInt() and 0xFF }
            return isPublicIpv4(ipv4)
        }
        // IPv4-compatible ::a.b.c.d shares the same private-address risk.
        if (bytes.sliceArray(0 until 12).all { it == 0.toByte() }) {
            val ipv4 = bytes.drop(12).map { it.toInt() and 0xFF }
            return isPublicIpv4(ipv4)
        }
        return true
    }

    /**
     * Parses an IPv6 literal without relying on InetAddress normalisation: the
     * host JVM can turn `::ffff:8.8.8.8` into an Inet4Address, which used to
     * make a public mapped avatar URL fail the IPv6 gate. Returns 16 bytes or
     * null for anything malformed.
     */
    private fun parseIpv6(rawHost: String): ByteArray? {
        if (rawHost.isBlank() || '%' in rawHost || ':' !in rawHost) return null
        if (rawHost.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' && it != ':' && it != '.' }) {
            return null
        }
        var literal = rawHost
        if ('.' in literal) {
            val lastColon = literal.lastIndexOf(':')
            if (lastColon < 0) return null
            val ipv4 = literal.substring(lastColon + 1).split('.')
            if (ipv4.size != 4) return null
            val octets = ipv4.map { part ->
                if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' }) return null
                part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
            }
            val high = (octets[0] shl 8) or octets[1]
            val low = (octets[2] shl 8) or octets[3]
            literal = literal.substring(0, lastColon + 1) +
                Integer.toHexString(high) + ":" + Integer.toHexString(low)
        }
        val doubleColon = literal.indexOf("::")
        if (doubleColon >= 0 && literal.indexOf("::", doubleColon + 2) >= 0) return null
        val groups: List<Int>
        if (doubleColon >= 0) {
            val leftText = literal.substring(0, doubleColon)
            val rightText = literal.substring(doubleColon + 2)
            val left = if (leftText.isEmpty()) emptyList() else leftText.split(':')
            val right = if (rightText.isEmpty()) emptyList() else rightText.split(':')
            val parsedLeft = left.map { parseHexGroup(it) ?: return null }
            val parsedRight = right.map { parseHexGroup(it) ?: return null }
            if (parsedLeft.size + parsedRight.size >= 8) return null
            val zeros = 8 - parsedLeft.size - parsedRight.size
            groups = parsedLeft + List(zeros) { 0 } + parsedRight
        } else {
            val parts = literal.split(':')
            if (parts.size != 8) return null
            groups = parts.map { parseHexGroup(it) ?: return null }
        }
        val out = ByteArray(16)
        groups.forEachIndexed { index, group ->
            out[index * 2] = (group ushr 8).toByte()
            out[index * 2 + 1] = group.toByte()
        }
        return out
    }

    private fun parseHexGroup(part: String): Int? {
        if (part.isEmpty() || part.length > 4) return null
        if (part.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
        return part.toIntOrNull(16)
    }

    fun safeAvatarData(data: String?): String? {
        val clean = data?.trim().orEmpty()
        if (clean.isEmpty() || clean.length > MAX_AVATAR_DATA_CHARS) return null
        val lower = clean.lowercase(Locale.ROOT)
        if (!lower.startsWith("data:image/")) return null
        val header = lower.substringBefore(',')
        if (!header.endsWith(";base64")) return null
        val mime = header.removePrefix("data:image/").substringBefore(';')
        if (mime !in SAFE_IMAGE_MIMES) return null
        val payload = clean.substringAfter(',', "")
        if (payload.isBlank() || !BASE64_BODY.matches(payload)) return null
        // SVG needs an extra content check: a valid image/svg+xml must start
        // with an <svg> root and carry no active script/external handlers.
        if (mime == "svg+xml") {
            val decoded = runCatching {
                String(Base64.getDecoder().decode(payload.filterNot { it == '\r' || it == '\n' }), Charsets.UTF_8)
                    .lowercase(Locale.ROOT)
                    .trim()
            }.getOrNull() ?: return null
            if (!decoded.contains("<svg")) return null
            if (SVG_ACTIVE.any { decoded.contains(it) }) return null
        }
        return clean
    }

    private val SVG_ACTIVE = listOf(
        "<script", "javascript:", "<foreignobject", "onload=", "onerror=",
        "onclick=", "xlink:href=\"http", "href=\"http"
    )

    fun validProfileId(id: String?): Boolean =
        !id.isNullOrBlank() && id.none { it.isWhitespace() || it.code < 0x20 }
}

/**
 * Deterministic merge helpers (Batch C2): equal stamps converge on both
 * devices, and an implausibly future stamp is clamped before comparison so a
 * bad clock cannot win forever.
 */
internal object ProfileStampRules {
    const val MAX_FUTURE_SKEW_MS = 5 * 60 * 1000L

    fun sanitize(stampMs: Long, nowMs: Long): Long =
        if (stampMs > nowMs + MAX_FUTURE_SKEW_MS) nowMs else stampMs.coerceAtLeast(0L)

    fun tieKey(profile: ProfileManager.Profile): String {
        val canonical = listOf(
            profile.id,
            profile.name,
            profile.avatarIndex.toString(),
            profile.customAvatarUrl.orEmpty(),
            profile.avatarData.orEmpty(),
            profile.kidsMaxAge?.toString().orEmpty(),
            profile.kidsHideAddons.toString(),
            profile.kidsLockLiveTv.toString(),
            profile.kidsRequirePinToExit.toString(),
            profile.kidsDailyLimitMinutes.toString(),
            profile.kidsBedtimeMinutes.toString(),
            profile.pinHash.orEmpty(),
            profile.guest.toString(),
            profile.createdAt.toString()
        ).joinToString("|")
        return canonical
    }
}
