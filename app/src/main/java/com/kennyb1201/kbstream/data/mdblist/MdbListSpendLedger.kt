package com.kennyb1201.kbstream.data.mdblist

/**
 * The household's MDBList spend, per DEVICE (F1 of the 2026-12-13 tracker spec).
 *
 * The 14:34 paste on 0.9.897 is the argument:
 *
 * ```
 * mdblist: budget=468/1000 own=465 shared=455
 * ```
 *
 * Two devices had each spent about 465 of the same 1,000-request key, so the
 * allowance was nearly gone - and the gate believed 468. The published figure
 * was ONE number per profile, and `ensureBudget` took `maxOf(own, sibling)` from
 * it, so a second device's spend could never be added to the first's: two
 * devices spending 465 each read as 465, and the next call earned a real 429
 * that the local ceiling was supposed to prevent.
 *
 * So each device publishes its OWN count for its own device id, and the
 * effective spend is the sum: `own + every other device's own`. MAX is still
 * used - per device, because one device's count only grows inside a UTC day -
 * never across devices.
 *
 * The record is one string per profile, `device|day|count` separated by commas,
 * so it survives a pull unchanged and cannot carry a key, a token or a title.
 * Pure, so every rule below is a unit test rather than an argument about what
 * the strings in a paste mean.
 */
internal object MdbListSpendLedger {

    /** One device's own spend on one UTC day. */
    internal data class Entry(val device: String, val day: String, val count: Int)

    /**
     * The entries in [raw], malformed ones dropped.
     *
     * A malformed entry is dropped, not repaired: a count that cannot be read is
     * not zero, and inventing a device would make the sum wrong in the direction
     * that earns a 429.
     */
    fun parse(raw: String?): List<Entry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',')
            .mapNotNull { part ->
                val fields = part.split('|')
                if (fields.size != 3) return@mapNotNull null
                val device = fields[0].trim()
                val day = fields[1].trim()
                val count = fields[2].trim().toIntOrNull() ?: return@mapNotNull null
                if (device.isEmpty() || day.isEmpty() || count < 0) return@mapNotNull null
                Entry(device = device, day = day, count = count)
            }
    }

    /**
     * [raw] with [device]'s [count] recorded for [day], MAX per device.
     *
     * Entries from another day are DROPPED, not carried: the allowance resets at
     * UTC midnight, so yesterday's spend is not evidence about today's.
     */
    fun merge(raw: String?, device: String, day: String, count: Int): String {
        if (device.isBlank() || day.isBlank()) return raw.orEmpty()
        return mergeAll(raw, listOf(Entry(device, day, count.coerceAtLeast(0))), day)
    }

    /** [raw] with [incoming] merged in, MAX per device, for [today] only. */
    fun mergeAll(raw: String?, incoming: List<Entry>, today: String): String {
        if (today.isBlank()) return raw.orEmpty()
        val merged = LinkedHashMap<String, Entry>()
        (parse(raw) + incoming).forEach { entry ->
            if (entry.day != today) return@forEach
            // A device that has spent nothing is not evidence about the
            // allowance, and a zero row would only be carried around forever.
            if (entry.count <= 0) return@forEach
            val known = merged[entry.device]
            merged[entry.device] =
                if (known == null || entry.count > known.count) entry else known
        }
        return format(merged.values)
    }

    /**
     * What the OTHER devices spent on [day]: the sum the gate adds to this
     * device's own count.
     *
     * [ownDevice] is excluded by id, not subtracted as a number: this device's
     * own row comes back in every pull, and counting it would double its spend.
     */
    fun siblingsTotal(raw: String?, day: String, ownDevice: String): Int =
        parse(raw)
            .asSequence()
            .filter { entry -> entry.day == day && entry.device != ownDevice }
            .sumOf { entry -> entry.count }

    /** The entries as the one string a blob carries. Sorted, so a diff is stable. */
    fun format(entries: Collection<Entry>): String =
        entries
            .filter { entry -> entry.device.isNotBlank() && entry.day.isNotBlank() }
            .sortedBy { entry -> entry.device }
            .joinToString(",") { entry -> "${entry.device}|${entry.day}|${entry.count}" }
}
