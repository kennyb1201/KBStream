package com.kennyb1201.kbstream.ui.components

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import com.kennyb1201.kbstream.data.reporting.AvatarRenderDiagnostics
import com.kennyb1201.kbstream.data.sync.AvatarRules
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * Priority of one decode in the shared [DecoderArbiter].
 *
 * The order is the release order: the hero draw first, then the cards the
 * viewer can see, then rail tile warms, then everything that only fills a cache.
 */
internal enum class DecodePriority(val rank: Int) {
    HERO(0),
    VISIBLE(1),
    RAIL(2),
    PREFETCH(3)
}

/** Coroutine tag that tells the Coil interceptor which producer asked. */
internal class DecoderLane(
    val producer: String,
    val priority: DecodePriority
) : AbstractCoroutineContextElement(DecoderLane) {
    companion object Key : CoroutineContext.Key<DecoderLane>
}

/**
 * The one shared decode budget for every image producer in the process.
 *
 * Before this, Coil's global `bitmapFactoryMaxParallelism` was a ceiling on
 * BitmapFactory calls but every producer kept its own semaphore (ArtWarm four,
 * hero prefetch two, episode stills two, rail warms, ...). Their sum was always
 * above the two slots the box actually has, so a hero draw could queue behind a
 * rail warm that started a moment earlier. Coil's request `Priority` is not
 * available through the public API (the old hero lane was deleted with
 * c7a480928 for exactly that reason), so the queue lives here, in front of
 * Coil's engine through [DecoderArbiterInterceptor].
 *
 * Shape:
 *  - [TOTAL_SLOTS] slots total, with [HERO_RESERVED_SLOTS] reserved for hero
 *    work: non-hero requests may hold [LOWER_SLOTS], so the hero always has a
 *    slot even while a card decode is in flight;
 *  - a hero request that finds both slots busy with lower work preempts the
 *    lowest-priority one and its job is cancelled;
 *  - [beginStep] cancels lower work (rail tile / episode / logo / detail
 *    prefetch) at each walk step so a step does not share the decoder with a
 *    warm that started before it;
 *  - a slot is released only in the request's `finally`, i.e. when the decode
 *    actually stopped (returned, failed or unwound from cancellation), never at
 *    the moment cancellation is requested.
 */
internal class DecoderArbiter(
    private val totalSlots: Int = DEFAULT_DECODE_SLOTS,
    private val reservedHeroSlots: Int = DEFAULT_HERO_RESERVED_SLOTS,
    avatarSlots: Int = DEFAULT_AVATAR_SLOTS
) {

    private val avatarSlots: Int = avatarSlots.coerceAtLeast(1)

    private class Lease(
        val producer: String,
        val priority: DecodePriority,
        val job: Job?,
        val seq: Long,
        val cancelledByArbiter: AtomicBoolean = AtomicBoolean(false)
    )

    private class Waiter(
        val priority: DecodePriority,
        val seq: Long,
        val gate: CompletableDeferred<Unit> = CompletableDeferred()
    )

    private class AvatarWaiter(
        val gate: CompletableDeferred<Unit> = CompletableDeferred()
    )

    private val lock = Any()
    private val active = ArrayList<Lease>()
    private val waiters = ArrayList<Waiter>()
    private val avatarWaiters = ArrayList<AvatarWaiter>()
    private val heroUrls = ConcurrentHashMap.newKeySet<String>()
    private val avatarUrls = ConcurrentHashMap<String, Long>()
    private var seq = 0L
    private var heroRequests = 0L
    private var queuedTotal = 0L
    private var maxQueueDepth = 0
    private var preemptions = 0L
    private var stepCancels = 0L
    private var avatarActive = 0
    private var avatarRequests = 0L
    private var avatarQueuedTotal = 0L
    private var maxAvatarQueueDepth = 0

    private val lowerSlots: Int get() = (totalSlots - reservedHeroSlots).coerceAtLeast(1)

    /** Tags a direct `ImageLoader.execute` call so the interceptor sees its producer. */
    suspend fun <T> tagged(
        producer: String,
        priority: DecodePriority,
        block: suspend () -> T
    ): T = withContext(DecoderLane(producer, priority)) { block() }

    /** Notes the URLs a hero draw will ask Coil for, so their decodes take the hero lane. */
    fun noteHeroUrls(urls: List<String>) {
        urls.forEach { url ->
            if (url.isNotBlank()) heroUrls.add(url)
            if (heroUrls.size > MAX_HERO_URL_MEMORY) {
                val it = heroUrls.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
        }
    }

    /** True when this URL belongs to the hero the viewer is on. */
    fun isHeroUrl(url: String): Boolean = url.isNotBlank() && heroUrls.contains(url)

    /**
     * Notes a VALID avatar URL/data URI with a registration timestamp so stale
     * entries expire. Arbitrary URLs are ignored: only a bounded data URI or a
     * sanitiser-approved https host may take the avatar lane.
     */
    fun noteAvatarUrl(url: String?, nowMs: Long = System.currentTimeMillis()) {
        if (url.isNullOrBlank()) return
        if (!isAvatarDataUri(url) && AvatarRules.safeRemoteUrl(url) == null) return
        pruneAvatarUrls(nowMs)
        avatarUrls[url] = nowMs
        while (avatarUrls.size > MAX_AVATAR_URL_MEMORY) {
            val oldest = avatarUrls.entries.minByOrNull { it.value } ?: break
            avatarUrls.remove(oldest.key, oldest.value)
        }
    }

    private fun pruneAvatarUrls(nowMs: Long) {
        val cutoff = nowMs - AVATAR_URL_REGISTRATION_TTL_MS
        val iterator = avatarUrls.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value < cutoff) iterator.remove()
        }
    }

    /** Avatar/data-URI work uses the bounded avatar lane, never the hero/card lanes. */
    fun isAvatarUrl(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isAvatarDataUri(url)) return true
        if (url.isBlank()) return false
        val registeredAt = avatarUrls[url] ?: return false
        if (nowMs - registeredAt > AVATAR_URL_REGISTRATION_TTL_MS) {
            avatarUrls.remove(url, registeredAt)
            return false
        }
        return AvatarRules.safeRemoteUrl(url) != null
    }

    /**
     * Runs [block] in the dedicated bounded avatar lane. It never consumes a
     * shared hero/card slot and can never be preempted by a walk step, but its
     * own concurrency is capped so a wall of avatars cannot decode at once.
     */
    suspend fun <T> withAvatarSlot(block: suspend () -> T): T {
        synchronized(lock) { avatarRequests += 1 }
        acquireAvatarSlot()
        try {
            return block()
        } finally {
            releaseAvatarSlot()
        }
    }

    private suspend fun acquireAvatarSlot() {
        var queuedCounted = false
        while (true) {
            var waiter: AvatarWaiter? = null
            synchronized(lock) {
                if (avatarActive < avatarSlots) {
                    avatarActive += 1
                    return
                }
                // Count one requested decode once even if it is woken and
                // requeued before taking a slot.
                if (!queuedCounted) {
                    avatarQueuedTotal += 1
                    queuedCounted = true
                }
                waiter = AvatarWaiter()
                avatarWaiters.add(waiter)
                if (avatarWaiters.size > maxAvatarQueueDepth) {
                    maxAvatarQueueDepth = avatarWaiters.size
                }
            }
            val pending = waiter ?: continue
            try {
                pending.gate.await()
            } catch (cancelled: CancellationException) {
                wakeNextAvatarAfterCancel(pending)
                throw cancelled
            } finally {
                synchronized(lock) { avatarWaiters.remove(pending) }
            }
        }
    }

    /**
     * Releases one avatar slot and wakes only the oldest waiter (FIFO).
     * Waking every waiter lets a wall of cancelled or requeued avatars stampede
     * the next slot and breaks the arrival order the lane was given.
     */
    private fun releaseAvatarSlot() {
        val wake: AvatarWaiter? = synchronized(lock) {
            avatarActive = (avatarActive - 1).coerceAtLeast(0)
            if (avatarActive < avatarSlots) avatarWaiters.removeFirstOrNull() else null
        }
        wake?.gate?.complete(Unit)
    }

    private fun wakeNextAvatarAfterCancel(pending: AvatarWaiter) {
        val wake: AvatarWaiter? = synchronized(lock) {
            avatarWaiters.remove(pending)
            if (avatarActive < avatarSlots) avatarWaiters.removeFirstOrNull() else null
        }
        wake?.gate?.complete(Unit)
    }

    /**
     * Runs [block] holding one shared decoder slot.
     *
     * A slot is held for the whole Coil request and released in `finally` only
     * after [block] has returned or unwound, which is the point the decode has
     * actually stopped.
     */
    suspend fun <T> withSlot(
        producer: String,
        priority: DecodePriority,
        block: suspend () -> T
    ): T {
        val job = currentCoroutineContext()[Job]
        val lease = acquire(producer, priority, job)
        try {
            return block()
        } finally {
            release(lease)
        }
    }

    private suspend fun acquire(producer: String, priority: DecodePriority, job: Job?): Lease {
        var queuedCounted = false
        while (true) {
            var waiter: Waiter? = null
            var victims: List<Lease> = emptyList()
            synchronized(lock) {
                if (canAcquireLocked(priority)) {
                    val lease = Lease(producer, priority, job, seq++)
                    active.add(lease)
                    if (priority == DecodePriority.HERO) heroRequests += 1
                    return lease
                }
                if (priority == DecodePriority.HERO) {
                    victims = preemptionVictimsLocked()
                    if (victims.isNotEmpty()) {
                        preemptions += victims.size
                        victims.forEach { it.cancelledByArbiter.set(true) }
                    } else {
                        if (!queuedCounted) {
                            queuedTotal += 1
                            queuedCounted = true
                        }
                        waiter = enqueueWaiterLocked(priority)
                    }
                } else {
                    if (!queuedCounted) {
                        queuedTotal += 1
                        queuedCounted = true
                    }
                    waiter = enqueueWaiterLocked(priority)
                }
            }
            if (victims.isNotEmpty()) {
                victims.forEach { lease ->
                    lease.job?.cancel(CancellationException("preempted by hero decode"))
                }
                // Loop: the victim's slot is freed only when its finally runs.
                continue
            }
            val pending = waiter ?: continue
            try {
                pending.gate.await()
            } catch (cancelled: CancellationException) {
                synchronized(lock) {
                    waiters.remove(pending)
                }
                throw cancelled
            } finally {
                synchronized(lock) {
                    waiters.remove(pending)
                }
            }
        }
    }

    private fun canAcquireLocked(priority: DecodePriority): Boolean {
        if (active.size >= totalSlots) return false
        if (priority == DecodePriority.HERO) return true
        val lowerActive = active.count { it.priority != DecodePriority.HERO }
        return lowerActive < lowerSlots
    }

    private fun preemptionVictimsLocked(): List<Lease> {
        if (active.isEmpty()) return emptyList()
        val lower =
            active
                .filter {
                    it.priority != DecodePriority.HERO && !it.cancelledByArbiter.get()
                }
                .sortedByDescending { it.priority.rank }
        if (lower.isEmpty()) return emptyList()
        // One victim frees one slot for the hero. The victim leaves `active`
        // only in release(), after cancellation has actually stopped it.
        return listOf(lower.first())
    }

    private fun enqueueWaiterLocked(priority: DecodePriority): Waiter {
        val waiter = Waiter(priority, seq++)
        waiters.add(waiter)
        if (waiters.size > maxQueueDepth) maxQueueDepth = waiters.size
        return waiter
    }

    private fun release(lease: Lease) {
        val wake: List<Waiter> =
            synchronized(lock) {
                active.remove(lease)
                waiters.toList().also { waiters.clear() }
            }
        // Wake every waiter: each re-checks the budget for its own priority.
        wake.forEach { it.gate.complete(Unit) }
    }

    /**
     * Cancels lower-priority decodes (rail tile, episode still, logo, detail
     * prefetch) at a walk step. The slot is not handed to anyone here; it frees
     * when the cancelled decode's `finally` runs.
     */
    fun beginStep(pass: String) {
        val victims: List<Lease> =
            synchronized(lock) {
                val list =
                    active.filter { lease ->
                        lease.priority.rank >= DecodePriority.RAIL.rank &&
                            !lease.cancelledByArbiter.get()
                    }
                if (list.isNotEmpty()) stepCancels += list.size
                list.forEach { it.cancelledByArbiter.set(true) }
                list
            }
        victims.forEach { lease ->
            lease.job?.cancel(CancellationException("walk step: $pass"))
        }
    }

    /** Test hook: holds a slot as hero work for the current coroutine. */
    suspend fun <T> heroSlot(block: suspend () -> T): T =
        withSlot("hero-test", DecodePriority.HERO, block)

    fun activeCountForTest(): Int = synchronized(lock) { active.size }

    fun waitingCountForTest(): Int = synchronized(lock) { waiters.size }

    fun avatarActiveForTest(): Int = synchronized(lock) { avatarActive }

    fun avatarWaitingForTest(): Int = synchronized(lock) { avatarWaiters.size }

    fun preemptionsForTest(): Long = synchronized(lock) { preemptions }

    fun stepCancelsForTest(): Long = synchronized(lock) { stepCancels }

    fun resetForTest() {
        synchronized(lock) {
            active.clear()
            waiters.forEach { it.gate.cancel() }
            waiters.clear()
            heroUrls.clear()
            avatarUrls.clear()
            avatarWaiters.forEach { it.gate.cancel() }
            avatarWaiters.clear()
            seq = 0L
            heroRequests = 0L
            queuedTotal = 0L
            maxQueueDepth = 0
            preemptions = 0L
            stepCancels = 0L
            avatarActive = 0
            avatarRequests = 0L
            avatarQueuedTotal = 0L
            maxAvatarQueueDepth = 0
        }
    }

    fun line(): String =
        synchronized(lock) {
            "decoderArbiter: slots=$totalSlots totalSlots=${totalSlots + avatarSlots} " +
                "reservedHero=$reservedHeroSlots " +
                "lowerSlots=$lowerSlots active=${active.size} waiting=${waiters.size} " +
                "queue=$queuedTotal queueMax=$maxQueueDepth heroRequests=$heroRequests " +
                "preemptions=$preemptions stepCancels=$stepCancels " +
                "avatarSlots=$avatarSlots avatarActive=$avatarActive " +
                "avatarQueue=$avatarQueuedTotal avatarQueueMax=$maxAvatarQueueDepth " +
                "avatarRequests=$avatarRequests"
        }
}

/** Coil interceptor that puts every image request behind [decoderArbiter]. */
internal class DecoderArbiterInterceptor(
    private val arbiter: DecoderArbiter = decoderArbiter
) : Interceptor {

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val lane = currentCoroutineContext()[DecoderLane]
        val data = chain.request.data
        val url = if (data is String) data else data?.toString().orEmpty()
        // Batch G: avatars (bounded data-URI or unexpired registered URLs) use
        // their own BOUNDED lane. They never consume shared hero/card slots and
        // are never preempted by a walk step, but cannot decode unboundedly.
        if (arbiter.isAvatarUrl(url)) {
            AvatarRenderDiagnostics.recordAvatarLane()
            return arbiter.withAvatarSlot { chain.proceed() }
        }
        val hero = arbiter.isHeroUrl(url)
        val producer =
            lane?.producer
                ?: if (hero) "hero" else "card"
        val priority =
            lane?.priority
                ?: if (hero) DecodePriority.HERO else DecodePriority.VISIBLE
        return arbiter.withSlot(producer, priority) { chain.proceed() }
    }
}

/** Two decode slots: one visible/background slot plus one held for the hero. */
internal const val DEFAULT_DECODE_SLOTS = 2

/** The slot that non-hero work may never take. */
internal const val DEFAULT_HERO_RESERVED_SLOTS = 1

/** Bound on remembered hero URLs so the set cannot grow for the session. */
internal const val MAX_HERO_URL_MEMORY = 64

/** Bound on remembered avatar URLs. */
internal const val MAX_AVATAR_URL_MEMORY = 32

/** Avatar URL registrations expire so stale URLs return to the shared lanes. */
internal const val AVATAR_URL_REGISTRATION_TTL_MS = 5L * 60L * 1000L

/** Bounded concurrency of the dedicated avatar lane. */
internal const val DEFAULT_AVATAR_SLOTS = 1

/** True for a bounded data:image/... avatar payload. Oversized URIs are not exempt. */
internal fun isAvatarDataUri(url: String): Boolean =
    url.startsWith("data:image/", ignoreCase = true) &&
        url.length <= AvatarRules.MAX_AVATAR_DATA_CHARS

/** The process-wide shared decode arbiter. */
internal val decoderArbiter = DecoderArbiter()

/** Convenience tag for direct decode call sites. */
internal suspend fun <T> decodeAs(
    producer: String,
    priority: DecodePriority,
    block: suspend () -> T
): T = decoderArbiter.tagged(producer, priority, block)

