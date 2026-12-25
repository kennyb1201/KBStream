package com.kennyb1201.kbstream.data.sync

import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.random.Random

/**
 * Pure rules for Google / email-OTP / TV-pairing sign-in (spec 2026-12-16).
 *
 * Kept apart from the network and Compose layers so the security-shaped parts
 * (nonce hashing, the post-auth keyring gate, pairing codes and TTL, the
 * blank-config switch, the diagnostics words) are plain JVM tests.
 */
internal object SyncAuthRules {

    enum class Method(val word: String) {
        EMAIL("email"),
        GOOGLE("google"),
        OTP("otp"),
        PAIRING("pairing")
    }

    enum class Link(val word: String) {
        NONE("none"),
        AUTO("auto"),
        MANUAL("manual")
    }

    /** What the shared post-auth funnel must ask this device to do. */
    enum class GateDecision {
        /** Ring already unlocked for this account: no prompt. */
        DONE,

        /** A `sync_keys` row exists and this device is locked: ask to unlock. */
        PROMPT_UNLOCK,

        /** No `sync_keys` row: ask to create the sync password first. */
        PROMPT_CREATE,

        /** Key row could not be read: stay locked, do not create a row. */
        KEEP_LOCKED
    }

    /** Google / pairing feature switches. Blank or false means the UI is inert. */
    fun googleConfigured(webClientId: String?): Boolean = !webClientId.isNullOrBlank()

    fun tvPairingConfigured(
        webClientId: String?,
        pairingFlag: Boolean,
        supabaseConfigured: Boolean
    ): Boolean = googleConfigured(webClientId) && pairingFlag && supabaseConfigured

    fun emailOtpConfigured(supabaseConfigured: Boolean): Boolean = supabaseConfigured

    /** The single decision used after Google, OTP, or pairing auth succeeds. */
    fun gateDecision(hasKeyRow: Boolean?, ringUnlocked: Boolean): GateDecision {
        if (ringUnlocked) return GateDecision.DONE
        return when (hasKeyRow) {
            null -> GateDecision.KEEP_LOCKED
            true -> GateDecision.PROMPT_UNLOCK
            false -> GateDecision.PROMPT_CREATE
        }
    }

    data class IdentitySummary(
        val hasEmailIdentity: Boolean,
        val googleEmail: String?,
        val hasGoogle: Boolean,
        val hasPassword: Boolean
    )

    fun identitySummary(
        providers: List<String>,
        googleEmail: String?,
        passwordKnownLocally: Boolean = false
    ): IdentitySummary {
        val normalised = providers.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val hasEmail = normalised.contains("email")
        val hasGoogle = normalised.contains("google")
        return IdentitySummary(
            hasEmailIdentity = hasEmail,
            googleEmail = googleEmail?.takeIf { it.isNotBlank() },
            hasGoogle = hasGoogle,
            hasPassword = hasEmail || passwordKnownLocally
        )
    }

    fun linkWord(method: Method, summary: IdentitySummary, manualLink: Boolean): Link =
        when {
            manualLink && summary.hasGoogle && summary.hasPassword -> Link.MANUAL
            method == Method.GOOGLE && summary.hasGoogle && summary.hasEmailIdentity -> Link.AUTO
            else -> Link.NONE
        }

    /**
     * A one-time notice heuristic: an external sign-in landed on a brand-new
     * account while this device previously belonged to a different account.
     * Never used to delete, merge, or block anything.
     */
    fun shouldNoticeEmptyAccount(
        method: Method,
        createdAtMs: Long?,
        nowMs: Long,
        previousAccountId: String?,
        currentAccountId: String?,
        hasKeyRow: Boolean,
        freshWindowMs: Long = 10L * 60L * 1000L
    ): Boolean {
        if (method != Method.GOOGLE) return false
        if (createdAtMs == null || createdAtMs <= 0L) return false
        if (nowMs - createdAtMs > freshWindowMs) return false
        if (previousAccountId.isNullOrBlank() || currentAccountId.isNullOrBlank()) return false
        if (previousAccountId == currentAccountId) return false
        return !hasKeyRow
    }

    data class NoncePair(val raw: String, val hashedHex: String)

    /** Fresh nonce: raw goes to Supabase, SHA-256 hex goes to Google. */
    fun newNonce(random: Random = SecureRandomAdapter): NoncePair {
        val bytes = ByteArray(32)
        repeat(bytes.size) { bytes[it] = random.nextInt(256).toByte() }
        val raw = bytes.toHex()
        return NoncePair(raw = raw, hashedHex = sha256Hex(raw))
    }

    fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .toHex()

    private fun ByteArray.toHex(): String =
        joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    private object SecureRandomAdapter : Random() {
        private val source = SecureRandom()
        override fun nextBits(bitCount: Int): Int =
            if (bitCount <= 0) 0 else source.nextInt() ushr (32 - bitCount)
    }

    // ── Email OTP (6-digit code; magic links are deliberately not used) ──

    const val OTP_COOLDOWN_MS = 60_000L
    const val OTP_EXPIRY_MS = 60L * 60L * 1000L

    fun otpCooldownRemainingMs(requestedAtMs: Long?, nowMs: Long): Long {
        if (requestedAtMs == null || requestedAtMs <= 0L) return 0L
        return (requestedAtMs + OTP_COOLDOWN_MS - nowMs).coerceAtLeast(0L)
    }

    fun normalizeOtpCode(raw: String?): String? {
        val code = raw?.trim()?.replace(" ", "")?.replace("-", "").orEmpty()
        if (code.length != 6 || !code.all { it.isDigit() }) return null
        return code
    }

    // ── TV pairing ───────────────────────────────────────────────────

    const val PAIR_SCHEME = "kbstream"
    const val PAIR_HOST = "pair"
    const val PAIR_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val PAIR_GROUP_LENGTH = 4
    const val PAIR_GROUPS = 2
    const val PAIR_TTL_MS = 5L * 60L * 1000L
    const val PAIR_POLL_INTERVAL_MS = 3_000L
    const val PAIR_SECRET_BYTES = 32

    fun newPairingSecret(random: Random = SecureRandomAdapter): String {
        val bytes = ByteArray(PAIR_SECRET_BYTES)
        repeat(bytes.size) { bytes[it] = random.nextInt(256).toByte() }
        return bytes.toHex()
    }

    fun pairingSecretHash(secret: String): String = sha256Hex(secret)

    fun newPairingCode(random: Random = SecureRandomAdapter): String {
        val raw = buildString(PAIR_GROUP_LENGTH * PAIR_GROUPS) {
            while (length < PAIR_GROUP_LENGTH * PAIR_GROUPS) {
                append(PAIR_ALPHABET[random.nextInt(PAIR_ALPHABET.length)])
            }
        }
        return raw.chunked(PAIR_GROUP_LENGTH).joinToString("-")
    }

    fun normalizePairingCode(raw: String?): String? {
        val text = raw
            ?.trim()
            ?.uppercase()
            ?.replace("-", "")
            ?.replace(" ", "")
            ?: return null
        if (text.length != PAIR_GROUP_LENGTH * PAIR_GROUPS) return null
        if (!text.all { it in PAIR_ALPHABET }) return null
        return text.chunked(PAIR_GROUP_LENGTH).joinToString("-")
    }

    fun pairingUri(code: String): String {
        val normalised = normalizePairingCode(code) ?: code
        return "$PAIR_SCHEME://$PAIR_HOST?code=$normalised"
    }

    fun parsePairingLink(link: String?): String? {
        val raw = link?.trim().orEmpty()
        if (!raw.startsWith("$PAIR_SCHEME://$PAIR_HOST")) return null
        val query = raw.substringBefore('#').substringAfter('?', "")
        val code = query.split('&').firstOrNull { it.startsWith("code=") }
            ?.substringAfter('=', "")
        return normalizePairingCode(code)
    }

    fun pairingExpired(createdAtMs: Long, nowMs: Long): Boolean =
        createdAtMs <= 0L || nowMs - createdAtMs >= PAIR_TTL_MS

    fun pairingRemainingMs(createdAtMs: Long, nowMs: Long): Long =
        (createdAtMs + PAIR_TTL_MS - nowMs).coerceAtLeast(0L)

    // ── Plain error copy + diagnostics words ────────────────────────

    const val PROVIDER_DISABLED_COPY =
        "Google sign-in isn't enabled for this build yet. Use email and password."
    const val GOOGLE_NO_ACCOUNT_COPY =
        "No Google account is available on this device. Use email and password."
    const val GOOGLE_PLAY_SERVICES_COPY =
        "Google Play services aren't available on this device. Use email and password."
    const val GOOGLE_FAILED_COPY =
        "Google sign-in didn't complete. Try again, or use email and password."

    fun googleSignInErrorCopy(raw: String?): String {
        val text = raw?.lowercase().orEmpty()
        return when {
            text.contains("provider is not enabled") ||
                text.contains("unsupported provider") ||
                text.contains("provider not enabled") -> PROVIDER_DISABLED_COPY
            text.contains("no credentials") ||
                text.contains("no credential") -> GOOGLE_NO_ACCOUNT_COPY
            text.contains("play services") -> GOOGLE_PLAY_SERVICES_COPY
            else -> GOOGLE_FAILED_COPY
        }
    }

    fun authLine(method: Method, ring: String, link: Link): String =
        "auth method=${method.word} ring=$ring link=${link.word}"

    // ── Onboarding / rest-first auth rules (spec 2026-12-22) ──────────

    /** How long any auth request may run before the UI must stop saying busy. */
    const val AUTH_TIMEOUT_MS = 20_000L

    /** Outcomes for a failed session restore. Only a definitive rejection clears the token. */
    enum class RestoreFailure {
        /** The grant is invalid/revoked: clear the saved refresh token. */
        CLEAR_TOKEN,

        /** Unknown, offline, 429 or 5xx: keep the token and retry later. */
        KEEP_TOKEN
    }

    private val DEFINITIVE_REFRESH_MARKERS = listOf(
        "invalid_grant",
        "invalid refresh token",
        "refresh token not found",
        "refresh_token_not_found",
        "refresh token revoked",
        "refresh_token_revoked",
        "invalid_refresh_token",
        "already used",
        "already_used",
        "session_not_found"
    )

    /**
     * Classifies a failed refreshSession by HTTP status (when known) and text.
     *
     * A 429, 5xx, timeout or reworded server message is NOT proof the refresh
     * token is dead, so it keeps the token. Only an auth-status response that
     * explicitly names an invalid/revoked/reused grant clears it.
     */
    fun classifyRestoreFailure(statusCode: Int?, message: String?): RestoreFailure {
        if (statusCode == null || statusCode !in listOf(400, 401, 403)) {
            return RestoreFailure.KEEP_TOKEN
        }
        val text = message.orEmpty().lowercase()
        return if (DEFINITIVE_REFRESH_MARKERS.any { text.contains(it) }) {
            RestoreFailure.CLEAR_TOKEN
        } else {
            RestoreFailure.KEEP_TOKEN
        }
    }

    /** Signed-in strip states, wired to existing copy by the onboarding UI. */
    enum class SignedInStripState {
        SYNCING,
        SYNCED,
        FAILED,
        RING_LOCKED
    }

    fun signedInStripState(
        syncing: Boolean,
        failed: Boolean,
        ringLocked: Boolean
    ): SignedInStripState = when {
        ringLocked -> SignedInStripState.RING_LOCKED
        syncing -> SignedInStripState.SYNCING
        failed -> SignedInStripState.FAILED
        else -> SignedInStripState.SYNCED
    }

    /** Curated user-visible auth error classes. Raw server text stays diagnostics only. */
    enum class AuthErrorKind {
        INVALID_CREDENTIALS,
        EMAIL_NOT_CONFIRMED,
        RATE_LIMITED,
        NETWORK,
        CODE_INVALID,
        TIMEOUT,
        PASSWORD_SHORT,
        GENERIC
    }

    fun classifyAuthError(statusCode: Int?, message: String?): AuthErrorKind {
        val text = message.orEmpty().lowercase()
        return when {
            text.contains("timed out") || text.contains("timeout") || statusCode == 408 ->
                AuthErrorKind.TIMEOUT
            text.contains("email not confirmed") || text.contains("email_not_confirmed") ->
                AuthErrorKind.EMAIL_NOT_CONFIRMED
            text.contains("rate limit") || text.contains("too many") || statusCode == 429 ->
                AuthErrorKind.RATE_LIMITED
            text.contains("invalid login credentials") ||
                text.contains("invalid_credentials") ||
                text.contains("invalid_grant") ||
                text.contains("invalid password") ||
                statusCode == 400 || statusCode == 401 ->
                AuthErrorKind.INVALID_CREDENTIALS
            text.contains("otp") || text.contains("token has expired") ||
                text.contains("invalid token") || text.contains("verification code") ->
                AuthErrorKind.CODE_INVALID
            text.contains("unable to resolve") || text.contains("failed to connect") ||
                text.contains("connection") || text.contains("network") ||
                text.contains("timeout") || text.contains("offline") ->
                AuthErrorKind.NETWORK
            text.contains("password should be") || text.contains("password is too short") ->
                AuthErrorKind.PASSWORD_SHORT
            else -> AuthErrorKind.GENERIC
        }
    }

    /** Full email is not displayed on TV; keep the domain and first character. */
    fun maskEmail(email: String): String {
        val clean = email.trim()
        if (clean.isEmpty()) return ""
        val at = clean.indexOf('@')
        if (at <= 0) return "•".repeat(clean.length.coerceAtMost(4))
        val local = clean.substring(0, at)
        val domain = clean.substring(at)
        val first = local.firstOrNull()?.toString().orEmpty()
        return first + "•••" + domain
    }
}
