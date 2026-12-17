package com.kennyb1201.kbstream.data.memory

/**
 * Coil's parallel bitmap-decode ceiling by device class (spec 2026-12-16, F11c).
 *
 * Four was an unconditional cap: right for a mid/high-memory phone or box,
 * but on a 1.6 GB Fire Stick four decodes compete with the main thread during
 * a rail fill. Low-RAM boxes get two; unknown RAM keeps four (never guess a
 * device into a slower decode budget on a missing reading).
 */
internal object ImageDecodeParallelism {

    const val NORMAL = 4
    const val LOW_RAM = 2
    const val LOW_RAM_MAX_BYTES = 2L * 1024 * 1024 * 1024

    fun forTotalRam(totalRamBytes: Long): Int =
        if (totalRamBytes in 1..LOW_RAM_MAX_BYTES) LOW_RAM else NORMAL
}
