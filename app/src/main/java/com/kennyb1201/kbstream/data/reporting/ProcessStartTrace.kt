package com.kennyb1201.kbstream.data.reporting

import android.content.Context
import kotlinx.coroutines.CompletableDeferred

/**
 * Batch A (fifth sweep, spec 2026-12-18): process-start truth and the
 * first-foreground latch.
 *
 * One line in diagnostics names why this process started, how many network
 * calls it made in that reason, which startup warms ran and whether remote or
 * realtime work was started. Worker wakes are persisted per day so overnight
 * pastes can size periodic work before it is tuned.
 */
object ProcessStartTrace {

    private const val PREFS = "procstart_wakes"
    private const val KEY_DAY = "day"
    private const val KEY_WAKES = "wakes"

    private val lock = Any()
    @Volatile private var reason: String = "application"
    @Volatile private var explicitReason = false
    private var networkCalls = 0
    private val warms = LinkedHashSet<String>()
    private var realtime = false
    private var remote = false
    private var foreground = false
    private val foregroundLatch = CompletableDeferred<Unit>()
    private var wakeDay = -1L
    private val wakeCounts = LinkedHashMap<String, Int>()

    /** First explicit entry-point reason wins; application remains fallback. */
    fun markReason(value: String) {
        val text = value.trim().ifEmpty { return }
        if (explicitReason) return
        synchronized(lock) {
            if (!explicitReason) {
                reason = text
                explicitReason = true
            }
        }
    }

    fun markForeground() {
        synchronized(lock) {
            if (foreground) return
            foreground = true
        }
        foregroundLatch.complete(Unit)
    }

    suspend fun awaitFirstForeground() {
        if (foreground) return
        foregroundLatch.await()
    }

    fun noteNetworkCall() {
        synchronized(lock) { networkCalls++ }
    }

    fun noteWarm(name: String) {
        synchronized(lock) { warms += name }
    }

    fun noteRealtime() {
        synchronized(lock) { realtime = true }
    }

    fun noteRemote() {
        synchronized(lock) { remote = true }
    }

    fun noteWorkerWake(context: Context, name: String) {
        val today = System.currentTimeMillis() / 86_400_000L
        val app = context.applicationContext
        synchronized(lock) {
            if (wakeDay != today) {
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val storedDay = prefs.getLong(KEY_DAY, 0L)
                wakeCounts.clear()
                wakeDay = today
                if (storedDay == today) {
                    prefs.getString(KEY_WAKES, "").orEmpty().split(';').forEach { entry ->
                        val key = entry.substringBefore('=', "")
                        val count = entry.substringAfter('=', "").toIntOrNull() ?: 0
                        if (key.isNotBlank() && count > 0) wakeCounts[key] = count
                    }
                }
            }
            wakeCounts[name] = (wakeCounts[name] ?: 0) + 1
            val encoded = wakeCounts.entries.joinToString(";") { "${it.key}=${it.value}" }
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_DAY, today)
                .putString(KEY_WAKES, encoded)
                .apply()
        }
    }

    fun line(context: Context): String {
        val app = context.applicationContext
        synchronized(lock) {
            val today = System.currentTimeMillis() / 86_400_000L
            val wakes = if (wakeDay == today && wakeCounts.isNotEmpty()) {
                wakeCounts.entries.joinToString(",") { "${it.key}=${it.value}" }
            } else {
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (prefs.getLong(KEY_DAY, 0L) == today) {
                    prefs.getString(KEY_WAKES, "").orEmpty().ifBlank { "none" }
                } else {
                    "none"
                }
            }
            return "procstart: reason=$reason net=$networkCalls " +
                "warms=${warms.ifEmpty { setOf("none") }.joinToString(",")} " +
                "realtime=${if (realtime) "y" else "n"} remote=${if (remote) "y" else "n"} " +
                "workerWakes=$wakes"
        }
    }

    /** Test hook. */
    fun resetForTest() {
        synchronized(lock) {
            reason = "application"
            explicitReason = false
            networkCalls = 0
            warms.clear()
            realtime = false
            remote = false
            wakeDay = -1L
            wakeCounts.clear()
        }
    }
}
