package com.kennyb1201.kbstream.data.debrid

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The terminal outcome of one delete, kept so a dismissed dialog can report it. */
internal data class TorBoxDeleteOutcome(
    val id: Long,
    val item: TorBoxItem,
    val result: TorBoxWriteResult
)

/**
 * D5/D6: process-scoped delete scheduler.
 *
 * - A whole-item delete waits [UNDO_WINDOW_MS] before any account write; undo
 *   cancels the timer so the item never left the account.
 * - The coroutine lives in a process scope, not the dialog composition, so a
 *   dismissed dialog still resolves the delete and records its outcome.
 * - A second schedule for the same item key while pending/in-flight is a no-op
 *   (one account write), and account writes serialize through [writeMutex].
 */
internal object TorBoxDeleteTracker {

    /** How long the whole-item undo window stays open before commit. */
    const val UNDO_WINDOW_MS = 4_000L

    private class Pending(val item: TorBoxItem) {
        @Volatile var job: Job? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val nextId = AtomicLong(1L)
    private val pendingByKey = ConcurrentHashMap<String, Pending>()

    private val _pending = MutableStateFlow<List<TorBoxItem>>(emptyList())
    val pending: StateFlow<List<TorBoxItem>> = _pending.asStateFlow()

    private val _inFlight = MutableStateFlow<Set<String>>(emptySet())
    val inFlight: StateFlow<Set<String>> = _inFlight.asStateFlow()

    private val _outcomes = MutableStateFlow<List<TorBoxDeleteOutcome>>(emptyList())
    val outcomes: StateFlow<List<TorBoxDeleteOutcome>> = _outcomes.asStateFlow()

    private fun publishPending() {
        _pending.value = pendingByKey.values.map { it.item }
    }

    /** True while [key] has a pending undo window or an account write running. */
    fun isBusy(key: String): Boolean =
        pendingByKey.containsKey(key) || _inFlight.value.contains(key)

    /**
     * Queues [item] for a delayed commit. Returns false when the same item is
     * already pending/in-flight, so a double press issues one account write.
     */
    fun schedule(item: TorBoxItem, deleteCall: suspend () -> TorBoxWriteResult): Boolean {
        val key = item.key
        if (isBusy(key)) return false
        val entry = Pending(item)
        if (pendingByKey.putIfAbsent(key, entry) != null) return false
        publishPending()
        entry.job = scope.launch {
            try {
                delay(UNDO_WINDOW_MS)
            } catch (_: CancellationException) {
                return@launch
            }
            if (pendingByKey[key] !== entry) return@launch
            // Mark in-flight before removing pending so isBusy never has a
            // gap where a second press could queue a duplicate write.
            _inFlight.update { it + key }
            if (!pendingByKey.remove(key, entry)) {
                _inFlight.update { it - key }
                return@launch
            }
            publishPending()
            try {
                val result = writeMutex.withLock { deleteCall() }
                record(item, result)
            } catch (cancel: CancellationException) {
                record(item, TorBoxWriteResult.Unknown)
                throw cancel
            } catch (_: Throwable) {
                record(item, TorBoxWriteResult.Unknown)
            } finally {
                _inFlight.update { it - key }
            }
        }
        return true
    }

    /**
     * Cancels a pending commit inside the undo window. Returns false when the
     * window already closed (the write may be running or done).
     */
    fun undo(key: String): Boolean {
        val entry = pendingByKey.remove(key) ?: return false
        entry.job?.cancel()
        publishPending()
        return true
    }

    private fun record(item: TorBoxItem, result: TorBoxWriteResult) {
        val outcome = TorBoxDeleteOutcome(
            id = nextId.getAndIncrement(),
            item = item,
            result = result
        )
        _outcomes.update { (it + outcome).takeLast(MAX_OUTCOMES) }
    }

    /** Marks outcomes as painted so a later reopen does not report them twice. */
    fun acknowledge(ids: Set<Long>) {
        if (ids.isEmpty()) return
        _outcomes.update { list -> list.filterNot { it.id in ids } }
    }

    /** Clears in-memory queues and outcomes (tests). */
    fun reset() {
        pendingByKey.values.forEach { it.job?.cancel() }
        pendingByKey.clear()
        publishPending()
        _inFlight.value = emptySet()
        _outcomes.value = emptyList()
    }

    private const val MAX_OUTCOMES = 32
}
