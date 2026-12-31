package com.kennyb1201.kbstream.data.reporting

import android.content.Context
import android.os.Debug
import android.util.Log
import java.util.concurrent.atomic.AtomicLong

/**
 * Playback heap breakdown for the diagnostics paste and allocation profiling.
 *
 * The field capture shows young GCs and an allocation rate about twice the
 * stream bitrate while playback holds a 30 s sample buffer. Before removing
 * copies we need to see the live numbers: Java allocator use, the decoded
 * bitmap cache, GC delta since the session began, the configured sample-buffer
 * bytes, how many fetch lanes/OkHttp stacks the session built, and whether the
 * Dolby Vision pending-buffer copy or RPU conversion allocation actually ran.
 *
 * State is numbers only (no Context retained); reading the image cache takes the
 * application context at report time.
 */
internal object PlaybackHeapTrace {

    private const val TAG = "PLAYER_PERF"

    private data class Session(
        val startedAtMs: Long,
        val startJavaBytes: Long,
        val startGcCount: Long?,
        val startImageBytes: Long,
        val bufferBudgetBytes: Long,
        val laneCount: Int,
        val okHttpClients: Int,
        var startDvPendingCopies: Long,
        var startDvPendingBytes: Long,
        var startDvRpuAllocations: Long,
        var startDvRpuBytes: Long
    )

    private val lock = Any()

    @Volatile
    private var session: Session? = null

    @Volatile
    private var lastSession: Session? = null

    @Volatile
    private var lastEndJavaBytes: Long = 0L

    @Volatile
    private var lastEndGcCount: Long? = null

    @Volatile
    private var lastEndImageBytes: Long = 0L

    private val dvPendingCopies = AtomicLong(0L)
    private val dvPendingBytes = AtomicLong(0L)
    private val dvRpuAllocations = AtomicLong(0L)
    private val dvRpuBytes = AtomicLong(0L)

    fun begin(
        context: Context,
        bufferBudgetBytes: Long,
        laneCount: Int = 1,
        okHttpClients: Int = 0
    ) {
        val app = context.applicationContext
        val javaUsed = javaUsedBytes()
        val gc = gcCount()
        val image = imageCacheBytes(app)
        synchronized(lock) {
            session = Session(
                startedAtMs = System.currentTimeMillis(),
                startJavaBytes = javaUsed,
                startGcCount = gc,
                startImageBytes = image,
                bufferBudgetBytes = bufferBudgetBytes,
                laneCount = laneCount.coerceAtLeast(1),
                okHttpClients = okHttpClients.coerceAtLeast(0),
                startDvPendingCopies = dvPendingCopies.get(),
                startDvPendingBytes = dvPendingBytes.get(),
                startDvRpuAllocations = dvRpuAllocations.get(),
                startDvRpuBytes = dvRpuBytes.get()
            )
        }
    }

    /** Ends the current playback session and keeps its breakdown for the paste. */
    fun end(context: Context) {
        val current = synchronized(lock) {
            val active = session ?: return
            session = null
            lastSession = active
            active
        }
        lastEndJavaBytes = javaUsedBytes()
        lastEndGcCount = gcCount()
        lastEndImageBytes = imageCacheBytes(context.applicationContext)
        line(context)?.let { runCatching { Log.i(TAG, it) } }
        if (current.bufferBudgetBytes < 0L) return
    }

    /** Profiling hook: the DV extractor had to grow/copy its pending buffer. */
    fun noteDvPendingCopy(allocatedBytes: Int, copiedBytes: Int) {
        if (allocatedBytes > 0) dvPendingBytes.addAndGet(allocatedBytes.toLong())
        if (copiedBytes > 0) dvPendingBytes.addAndGet(copiedBytes.toLong())
        dvPendingCopies.incrementAndGet()
    }

    /** Profiling hook: the libdovi RPU conversion path allocated its arrays. */
    fun noteDvRpuAllocation(bytes: Int) {
        if (bytes > 0) dvRpuBytes.addAndGet(bytes.toLong())
        dvRpuAllocations.incrementAndGet()
    }

    /**
     * One diagnostics line with the current (or last finished) playback heap
     * breakdown. Null until a playback session has recorded its budget.
     */
    fun line(context: Context): String? {
        val active = session
        val s = active ?: lastSession ?: return null
        val javaNow = if (active != null) javaUsedBytes() else lastEndJavaBytes
        val gcNow = if (active != null) gcCount() else lastEndGcCount
        val imageNow = if (active != null) {
            imageCacheBytes(context.applicationContext)
        } else {
            lastEndImageBytes
        }
        val maxBytes = Runtime.getRuntime().maxMemory()
        val allocDeltaMb = (javaNow - s.startJavaBytes) / 1_048_576L
        val gcDelta = if (gcNow != null && s.startGcCount != null) {
            gcNow - s.startGcCount
        } else {
            null
        }
        val pendingCopies = dvPendingCopies.get() - s.startDvPendingCopies
        val pendingBytes = dvPendingBytes.get() - s.startDvPendingBytes
        val rpuAllocations = dvRpuAllocations.get() - s.startDvRpuAllocations
        val rpuBytes = dvRpuBytes.get() - s.startDvRpuBytes
        return buildString {
            append("playback heap: allocator=java:")
            append(javaNow / 1_048_576L).append("/").append(maxBytes / 1_048_576L).append("MB")
            append(" allocDelta=").append(signedMb(allocDeltaMb))
            append(" image=").append(imageNow / 1_048_576L).append("MB")
            append(" gcDelta=").append(gcDelta?.toString() ?: "?")
            append(" buffer=").append(s.bufferBudgetBytes / 1_048_576L).append("MB")
            append(" lanes=").append(s.laneCount)
            append(" okhttpClients=").append(s.okHttpClients)
            append(" dvPendingCopy=").append(pendingCopies).append("/").append(pendingBytes).append("B")
            append(" dvRpuAlloc=").append(rpuAllocations).append("/").append(rpuBytes).append("B")
        }
    }

    private fun signedMb(value: Long): String =
        if (value >= 0L) "+${value}MB" else "${value}MB"

    private fun javaUsedBytes(): Long {
        val runtime = Runtime.getRuntime()
        return (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
    }

    private fun gcCount(): Long? = runCatching {
        Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull()
    }.getOrNull()

    private fun imageCacheBytes(context: Context): Long = runCatching {
        coil3.SingletonImageLoader.get(context).memoryCache?.size ?: 0L
    }.getOrDefault(0L)
}
