package com.kennyb1201.kbstream.data.tvdb

import com.kennyb1201.kbstream.data.settings.MAX_API_KEY_LENGTH
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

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

/**
 * Failure classes for a TVDB login (spec 2026-12-15, F1).
 *
 * Each class comes from the actual exception or result, never a guess. They go
 * into the `tvdb key=... http=... err=...` diagnostics line and Settings status,
 * and carry no key, PIN, token, URL query or response body.
 */
internal const val TVDB_ERR_NONE = "none"
internal const val TVDB_ERR_DNS = "dns"
internal const val TVDB_ERR_TLS = "tls"
internal const val TVDB_ERR_TIMEOUT_CONNECT = "timeout-connect"
internal const val TVDB_ERR_TIMEOUT_READ = "timeout-read"
internal const val TVDB_ERR_TIMEOUT = "timeout"
internal const val TVDB_ERR_REFUSED = "refused"
internal const val TVDB_ERR_RESET = "reset"
internal const val TVDB_ERR_NO_TOKEN = "no-token"
internal const val TVDB_ERR_INVALID_CREDENTIAL = "other:InvalidCredential"
internal const val TVDB_ERR_OTHER_PREFIX = "other:"

/**
 * One TVDB credential made safe for request construction (spec 2026-12-16).
 *
 * A saved key/PIN is trimmed, and any interior whitespace, line break or control
 * character refuses the value instead of letting it reach the request. Returns
 * empty for a blank value and null for a refused one. No value is logged.
 */
internal fun tvdbRequestCredential(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty()) return ""
    if (value.length > MAX_API_KEY_LENGTH) return null
    if (value.any { it.isWhitespace() || it.isISOControl() }) return null
    if (value.any { it.code > 0x7E }) return null
    return value
}

/** Printable ASCII header value, matching OkHttp's header rule, with a fallback. */
internal fun tvdbHeaderSafe(raw: String, fallback: String): String {
    val cleaned = raw.filter { it in '\u0020'..'\u007e' }.trim()
    return cleaned.ifEmpty { fallback }
}

/** Whether a bearer token can be sent in a header without quoting or control risk. */
internal fun tvdbTokenShapeOk(token: String): Boolean {
    if (token.isEmpty() || token.length > 4096) return false
    return token.all { c ->
        c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' ||
            c == '.' || c == '-' || c == '_' || c == '~' || c == '+' || c == '/' || c == '='
    }
}

/** A trimmed token only when it has a safe header shape. */
internal fun tvdbSafeToken(raw: String?): String? {
    val token = raw?.trim().orEmpty()
    return token.takeIf { tvdbTokenShapeOk(it) }
}

/** The top app stack frame as `Class.method`; no values, no synthetic lambda frame. */
internal fun tvdbThrowingFrame(error: Throwable): String {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 5) {
        val appFrames = current.stackTrace.filter {
            it.className.startsWith("com.kennyb1201.kbstream.") &&
                '$' !in it.className.substringAfterLast('.')
        }
        appFrames.firstOrNull { !it.methodName.startsWith("access$") }
            ?.let { frame ->
                val owner = frame.className.substringAfterLast('.').substringBefore('$')
                return "$owner.${frame.methodName}"
            }
        current = current.cause
        depth++
    }
    return ""
}

/**
 * Sanitized exception text for diagnostics (spec 2026-12-16).
 *
 * Known credential values become only their shape, URLs lose query/userinfo,
 * bearer/JWT/key-value patterns are redacted, quoted and bracketed fragments are
 * removed, controls collapse to spaces, and the result is capped. It can never
 * carry a key, PIN, token, URL query or response body.
 */
internal fun tvdbSanitizedFailureMessage(
    error: Throwable,
    secrets: List<String> = emptyList()
): String {
    var text = error.message.orEmpty()
    if (text.isBlank()) {
        var cause = error.cause
        var depth = 0
        while (cause != null && depth < 5) {
            if (!cause.message.isNullOrBlank()) {
                text = cause.message.orEmpty()
                break
            }
            cause = cause.cause
            depth++
        }
    }
    if (text.isBlank()) return ""
    text = Regex("""(?is)<[^>]+>.*?</[^>]+>""").replace(text, "<redacted>")
    text = Regex("""<[^>]*>""").replace(text, "<redacted>")
    secrets
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sortedByDescending { it.length }
        .forEach { secret ->
            if (text.contains(secret)) {
                text = text.replace(secret, tvdbSecretShape(secret))
            }
        }
    text = Regex("""(?i)\bhttps?://[^\s"'<>]+""").replace(text) { match ->
        val raw = match.value
        val noUser = Regex("""(?<=://)[^/@\s]+@""").replace(raw, "<redacted>@")
        noUser.substringBefore('?').substringBefore('#')
    }
    text = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""").replace(text, "Bearer <redacted>")
    text = Regex("""\beyJ[A-Za-z0-9_-]*\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]*\b""")
        .replace(text, "<redacted>")
    text = Regex(
        """(?i)\b(apikey|api_key|pin|token|authorization|password|secret)\b\s*[=:]\s*[^\s,;]+"""
    ).replace(text, "<redacted>")
    text = Regex("\"[^\"]*\"").replace(text, "\"<redacted>\"")
    text = text.map { if (it.isISOControl()) ' ' else it }
        .joinToString("")
        .replace(Regex("""\s+"""), " ")
        .trim()
    return if (text.length > 160) text.take(160).trimEnd() + "…" else text
}

private fun tvdbSecretShape(secret: String): String {
    val shape = when {
        secret.all { it.isDigit() } -> "digits"
        secret.all { it.isLetterOrDigit() } -> "alnum"
        secret.all { it in '\u0020'..'\u007e' } -> "ascii"
        else -> "other"
    }
    return "[redacted:len=${secret.length}:class=$shape]"
}

/**
 * Names one transport failure from the exception that reached us.
 *
 * A timeout is split by phase when the exception names it; otherwise it stays
 * plain `timeout`. Anything unrecognised is `other:<simple-name>` - never a
 * message, because a message can carry a URL or a response fragment.
 */
internal fun tvdbFailureClass(error: Throwable): String {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 5) {
        classifyTvdbFailure(current)?.let { return it }
        current = current.cause
        depth++
    }
    val simple = error.javaClass.simpleName.takeIf { it.isNotBlank() } ?: "Throwable"
    return "$TVDB_ERR_OTHER_PREFIX$simple"
}

private fun classifyTvdbFailure(error: Throwable): String? {
    if (error is UnknownHostException) return TVDB_ERR_DNS
    if (error is SSLException || error is CertificateException) return TVDB_ERR_TLS
    if (error is SocketTimeoutException) {
        val message = error.message.orEmpty().lowercase()
        return when {
            message.contains("connect") -> TVDB_ERR_TIMEOUT_CONNECT
            message.contains("read") -> TVDB_ERR_TIMEOUT_READ
            else -> TVDB_ERR_TIMEOUT
        }
    }
    if (error is ConnectException) return TVDB_ERR_REFUSED
    if (error is EOFException) return TVDB_ERR_RESET
    if (error is SocketException) {
        val message = error.message.orEmpty().lowercase()
        if (isResetMessage(message)) return TVDB_ERR_RESET
    }
    if (error is IOException) {
        if (isResetMessage(error.message.orEmpty().lowercase())) return TVDB_ERR_RESET
    }
    return null
}

private fun isResetMessage(message: String): Boolean =
    message.contains("reset") ||
        message.contains("unexpected end of stream") ||
        message.contains("eof") ||
        message.contains("broken pipe") ||
        message.contains("closed") ||
        message.contains("shutdown") ||
        message.contains("aborted")

/** What one probe of a credential pair answered (spec 2026-12-14, F1). */
public enum class TvdbProbeResult {
    /** TVDB accepted the pair and returned a token. */
    WORKING,

    /** TVDB refused the pair (401/403). */
    REJECTED,

    /** The service could not be asked; the pair is unproven, not refused. */
    UNREACHABLE
}

/**
 * A probe's verdict plus, when unreachable, the failure class (spec 2026-12-15,
 * F3). Settings shows `TVDB unreachable (<class>)` from this, distinct from
 * Rejected so a network-path problem never looks like a key refusal.
 */
public data class TvdbProbeOutcome(
    val result: TvdbProbeResult,
    val errorClass: String? = null
)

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
public sealed class TvdbAppKeyState {
    /** TVDB accepted the app's key with no PIN. */
    public object WORKING : TvdbAppKeyState()

    /** TVDB refused the app's key with no PIN. */
    public object REJECTED : TvdbAppKeyState()

    /** The build carries no app key; only a user key can reach TVDB. */
    public object NOT_CONFIGURED : TvdbAppKeyState()

    /** A probe is in flight. */
    public object CHECKING : TvdbAppKeyState()

    /** No probe has answered yet. */
    public object UNCHECKED : TvdbAppKeyState()

    /** A transport failure was named; the key is not refused (F3). */
    public data class UNREACHABLE(val errorClass: String) : TvdbAppKeyState()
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
    checking: Boolean,
    unreachableClass: String? = null
): TvdbAppKeyState = when {
    appKey.isBlank() -> TvdbAppKeyState.NOT_CONFIGURED
    checking -> TvdbAppKeyState.CHECKING
    status == TvdbVerifyStatus.WORKING -> TvdbAppKeyState.WORKING
    status == TvdbVerifyStatus.REJECTED -> TvdbAppKeyState.REJECTED
    unreachableClass != null -> TvdbAppKeyState.UNREACHABLE(
        unreachableClass.trim().ifEmpty { "unknown" }
    )
    else -> TvdbAppKeyState.UNCHECKED
}

/** Words for a transport failure; distinct from a key refusal. */
public fun tvdbUnreachableLine(errorClass: String?): String =
    "TVDB unreachable (${errorClass?.trim()?.ifEmpty { "unknown" } ?: "unknown"})"

/** The line under the TVDB key row. Names the verdict, never a value. */
public fun tvdbAppKeyLine(state: TvdbAppKeyState): String = when (state) {
    TvdbAppKeyState.WORKING -> "App key: Working"
    TvdbAppKeyState.REJECTED -> "App key: Rejected — TVDB refused the app's key."
    TvdbAppKeyState.NOT_CONFIGURED ->
        "App key: Not configured — this build has no key; enter your own."
    TvdbAppKeyState.CHECKING -> "App key: Checking…"
    TvdbAppKeyState.UNCHECKED -> "App key: Not checked yet."
    is TvdbAppKeyState.UNREACHABLE ->
        "App key: ${tvdbUnreachableLine(state.errorClass)}"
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
