package com.kennyb1201.kbstream.data.debrid

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * One run per key at a time, shared by every caller that asks for that key
 * while it is running.
 *
 * This is the join between F1's pre-mint and the walk: the pre-mint starts a
 * resolve during the collection grace, and the walk that follows asks for the
 * same row a second later. Without a single flight the second ask would spend a
 * second `requestdl` (and a second link), which is exactly what the spec
 * forbids - one resolve per hash per press.
 *
 * A flight that its owner ABANDONED (the owner was cancelled) is not a result:
 * a joiner checks its own cancellation and then takes over the key, because a
 * pre-mint cancelled by a Back press on another screen must not look like a
 * failed source to a walk that is still running.
 *
 * The value is a `Result`, not a nullable answer, so "the resolve answered
 * nothing" and "the resolve was cancelled" cannot read the same.
 */
internal class TorBoxSingleFlight<T> {

    /** The answer, and whether another caller's run produced it. */
    data class Joined<T>(val value: T, val joined: Boolean)

    private val flights = ConcurrentHashMap<String, CompletableDeferred<Result<T>>>()

    /** Forgets in-flight entries; used when the account key changes. */
    fun clear() {
        flights.clear()
    }

    /**
     * Runs [block] for [key], or awaits the run already in flight for it.
     *
     * [joined] is true only for a caller that did not run [block] itself, which
     * is what lets the resolver report `premint=hit` without a second flag.
     */
    suspend fun run(key: String, block: suspend () -> T): Joined<T> {
        while (true) {
            val existing = flights[key]
            if (existing != null) {
                val result = existing.await()
                // A cancelled owner is an abandoned run, not an answer: if this
                // caller is still alive, it claims the key and runs the block.
                if (result.exceptionOrNull() is CancellationException) {
                    currentCoroutineContext().ensureActive()
                    // Drop the entry here too: the owner's own `finally` may not
                    // have run yet, and a joiner that saw it again would spin.
                    flights.remove(key, existing)
                    continue
                }
                return Joined(result.getOrThrow(), joined = true)
            }
            val mine = CompletableDeferred<Result<T>>()
            if (flights.putIfAbsent(key, mine) != null) continue
            return try {
                val value = block()
                mine.complete(Result.success(value))
                Joined(value, joined = false)
            } catch (cancellation: CancellationException) {
                mine.complete(Result.failure(cancellation))
                throw cancellation
            } catch (error: Throwable) {
                mine.complete(Result.failure(error))
                throw error
            } finally {
                flights.remove(key, mine)
            }
        }
    }
}
