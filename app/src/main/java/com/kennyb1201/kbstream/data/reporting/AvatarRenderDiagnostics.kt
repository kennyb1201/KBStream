package com.kennyb1201.kbstream.data.reporting

/**
 * Batch H: per-session avatar decode outcomes for the diagnostics paste.
 *
 * Presence (none / url length / data length) is derived from the live profile
 * list in [Diagnostics]; this object only accumulates the decode outcomes that
 * the avatar composables observe. No URL or payload is ever recorded.
 */
internal object AvatarRenderDiagnostics {

    private val lock = Any()
    private val decode = HashMap<String, Long>()
    private var fallback: Long = 0L
    private var retry: Long = 0L
    private var avatarLane: Long = 0L

    fun kindOf(value: String?): String =
        if (value?.startsWith("data:", ignoreCase = true) == true) "data" else "url"

    fun recordSuccess(kind: String) {
        synchronized(lock) {
            decode["$kind:ok"] = (decode["$kind:ok"] ?: 0L) + 1L
        }
    }

    fun recordError(kind: String) {
        synchronized(lock) {
            decode["$kind:fail"] = (decode["$kind:fail"] ?: 0L) + 1L
            fallback += 1L
        }
    }

    fun recordRetry() {
        synchronized(lock) { retry += 1L }
    }

    fun recordAvatarLane() {
        synchronized(lock) { avatarLane += 1L }
    }

    private fun count(kind: String, outcome: String): Long =
        synchronized(lock) { decode["$kind:$outcome"] ?: 0L }

    /** One paste-safe line with decode outcomes, denominators and success rate. */
    fun line(): String {
        val urlOk = count("url", "ok")
        val urlFail = count("url", "fail")
        val dataOk = count("data", "ok")
        val dataFail = count("data", "fail")
        val (fallbackCount, retryCount, laneCount) = synchronized(lock) {
            Triple(fallback, retry, avatarLane)
        }
        val ok = urlOk + dataOk
        val fail = urlFail + dataFail
        val total = ok + fail
        val rate = if (total > 0L) "${(ok * 100L) / total}%" else "n/a"
        return "decode outcomes: url=ok:$urlOk/fail:$urlFail/total:${urlOk + urlFail} " +
            "data=ok:$dataOk/fail:$dataFail/total:${dataOk + dataFail} · " +
            "ok:$ok/fail:$fail/total:$total okRate:$rate · fallback:$fallbackCount · " +
            "retry:$retryCount · avatarLane:$laneCount"
    }

    fun resetForTest() {
        synchronized(lock) {
            decode.clear()
            fallback = 0L
            retry = 0L
            avatarLane = 0L
        }
    }
}
