package com.kennyb1201.kbstream.data.sync

import android.os.SystemClock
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

    fun safeRemoteUrl(url: String?): String? {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty() || clean.length > MAX_AVATAR_URL_CHARS) return null
        val lower = clean.lowercase(Locale.ROOT)
        if (!lower.startsWith("https://")) return null
        // Reject credentials, controls and whitespace that could smuggle a
        // second scheme into an image fetcher.
        if (clean.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }) return null
        val rest = clean.substringAfter("https://")
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isBlank() || '@' in authority || '[' in authority) return null
        val colon = authority.lastIndexOf(':')
        val host = (if (colon >= 0) authority.substring(0, colon) else authority)
            .lowercase(Locale.ROOT)
            .trimEnd('.')
        if (colon >= 0) {
            val port = authority.substring(colon + 1)
            val portNumber = port.toIntOrNull() ?: return null
            if (portNumber !in 1..65535) return null
        }
        if (host.isBlank() || host.length > MAX_HOST_CHARS) return null
        if (host.split('.').any { label -> !HOST_LABEL.matches(label) }) return null
        return clean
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
