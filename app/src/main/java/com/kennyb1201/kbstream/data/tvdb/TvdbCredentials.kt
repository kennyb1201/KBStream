package com.kennyb1201.kbstream.data.tvdb

import java.security.MessageDigest

/**
 * Which key a TVDB request uses (spec 2026-12-14, F1).
 *
 * [USER] is any login that carries something the viewer typed - their own key,
 * or a subscriber PIN for the app's key. [BUILTIN] is the app's project key with
 * no PIN, which is what a build with nothing saved uses and what a rejected
 * user credential falls back to.
 */
public enum class TvdbKeyLeg { USER, BUILTIN }

/**
 * The credential pair one TVDB login carries.
 *
 * One value rather than two getters, so the probe, the login and the settings
 * row all describe the SAME pair - the bug this replaces was a login that read
 * the key and the PIN separately and could therefore be tested against a
 * different pair from the one it would use.
 */
public data class TvdbCredentials(
    val apiKey: String,
    val pin: String,
    val leg: TvdbKeyLeg
) {
    /**
     * A digest of this pair, for remembering a probe's verdict.
     *
     * The verdict is about ONE credential pair, and a pair is a secret: storing
     * it under its digest means a replaced key reads as unverified with no copy
     * of either value kept beside the result.
     */
    val fingerprint: String get() = tvdbCredentialsFingerprint(apiKey, pin)

    /** True when anything here was typed by the viewer. */
    val isUser: Boolean get() = leg == TvdbKeyLeg.USER
}

/**
 * True when TVDB's answer to `POST /login` is a refusal of the credentials:
 * 400 (the key type needs a PIN, or a bad request), 401 and 403 (key refused).
 *
 * Transport failures (0), 429 and 5xx are the service or the network talking,
 * not the credentials: they take no verdict and trigger no fallback.
 */
internal fun tvdbLoginRejectedCode(code: Int): Boolean =
    code == 400 || code == 401 || code == 403

/** What one probe of a credential pair answered (spec 2026-12-14, F1). */
public enum class TvdbProbeResult {
    /** TVDB accepted the pair and returned a token. */
    WORKING,

    /** TVDB refused the pair (401/403). */
    REJECTED,

    /** The service could not be asked; the pair is unproven, not refused. */
    UNREACHABLE
}

/** The remembered verdict for one credential pair (spec 2026-12-14, F1). */
public enum class TvdbVerifyStatus {
    /** A probe logged in with this pair. */
    WORKING,

    /** A probe was refused by TVDB for this pair. */
    REJECTED,

    /** No probe has answered for this pair (never probed, or replaced since). */
    UNCHECKED
}

/**
 * The app key's own verdict, shown under the TVDB key row (F0/F1 follow-up 2).
 *
 * The user-key row only has something to say once the viewer typed something,
 * so a build that shipped without a key and a build whose key TVDB refuses
 * looked the same: no status at all. This is the built-in leg's answer, and it
 * is shown whether or not a user key is saved.
 */
public enum class TvdbAppKeyState {
    /** TVDB accepted the app's key with no PIN. */
    WORKING,

    /** TVDB refused the app's key with no PIN. */
    REJECTED,

    /** The build carries no app key; only a user key can reach TVDB. */
    NOT_CONFIGURED,

    /** A probe is in flight. */
    CHECKING,

    /** No probe has answered yet. */
    UNCHECKED
}

/**
 * The app-key state for the words shown.
 *
 * A blank app key is a BUILD fact and wins over any stored verdict: there is
 * nothing to probe, so the state is [TvdbAppKeyState.NOT_CONFIGURED] whatever
 * an older build's probe left behind.
 */
public fun tvdbAppKeyState(
    appKey: String,
    status: TvdbVerifyStatus,
    checking: Boolean
): TvdbAppKeyState = when {
    appKey.isBlank() -> TvdbAppKeyState.NOT_CONFIGURED
    checking -> TvdbAppKeyState.CHECKING
    status == TvdbVerifyStatus.WORKING -> TvdbAppKeyState.WORKING
    status == TvdbVerifyStatus.REJECTED -> TvdbAppKeyState.REJECTED
    else -> TvdbAppKeyState.UNCHECKED
}

/** The line under the TVDB key row. Names the verdict, never a value. */
public fun tvdbAppKeyLine(state: TvdbAppKeyState): String = when (state) {
    TvdbAppKeyState.WORKING -> "App key: Working"
    TvdbAppKeyState.REJECTED -> "App key: Rejected — TVDB refused the app's key."
    TvdbAppKeyState.NOT_CONFIGURED ->
        "App key: Not configured — this build has no key; enter your own."
    TvdbAppKeyState.CHECKING -> "App key: Checking…"
    TvdbAppKeyState.UNCHECKED -> "App key: Not checked yet."
}

/**
 * The digest that keys a remembered TVDB verification.
 *
 * Both halves are trimmed and joined with a newline that neither can contain in
 * practice; the same shape as [com.kennyb1201.kbstream.data.debrid.torboxKeyFingerprint],
 * and never logged or shown.
 */
internal fun tvdbCredentialsFingerprint(apiKey: String, pin: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest("${apiKey.trim()}\n${pin.trim()}".toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
