package com.kennyb1201.kbstream.data.addon

/**
 * Addons Batch H5: process-level refresh failure classes for the diagnostics
 * line. Counts and class names only — never manifest URLs or add-on names.
 */
object AddonRefreshDiagnostics {

    private val counts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun record(className: String) {
        counts.merge(className, 1, Int::plus)
    }

    fun recordFailure(error: Throwable) {
        record(
            when (error) {
                is java.net.SocketTimeoutException -> "timeout"
                else -> "down"
            }
        )
    }

    fun line(): String {
        val timeout = counts["timeout"] ?: 0
        val down = counts["down"] ?: 0
        val invalid = counts["invalid"] ?: 0
        return "refreshFailures timeout=$timeout down=$down invalid=$invalid"
    }

    fun clear() = counts.clear()
}
