package com.kennyb1201.kbstream.data.reporting

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * What asked the hero lane, how long it waited, and who went anyway (spec
 * 2026-12-11, F2).
 *
 * The 6898 paste says the lane exists and does too little: `missed=33` beside
 * `n=9` hero switches, and four call sites ever ask it. A bulk pass that never
 * asks cannot appear in any number, so the fix - asking from every pass, with
 * a name - is only checkable if the names are recorded. This keeps that: one
 * count and one total wait per pass, plus the passes that hit the max wait and
 * carried on, so "stood aside" and "asked and gave up" are different facts.
 *
 * Process-wide and bounded: the passes are a fixed set in this app, and a name
 * that is not a known pass is a bug in the caller, not a reason to grow a map.
 */
object HeroLaneWorkTrace {

    /** How many distinct pass names one process may report. */
    private const val MAX_PASSES = 24

    private val waits = ConcurrentHashMap<String, AtomicInteger>()
    private val waitedMs = ConcurrentHashMap<String, AtomicLong>()
    private val bypassed = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    /** A pass asked the lane and waited [ms] for it (0 = it was free). */
    fun noteWait(pass: String, ms: Long) {
        if (pass.isBlank()) return
        if (waits.size >= MAX_PASSES && !waits.containsKey(pass)) return
        waits.getOrPut(pass) { AtomicInteger() }.incrementAndGet()
        if (ms > 0L) waitedMs.getOrPut(pass) { AtomicLong() }.addAndGet(ms)
    }

    /** A pass hit its max wait while a hero was still resolving, and carried on. */
    fun noteBypass(pass: String) {
        if (pass.isBlank()) return
        if (bypassed.size >= MAX_PASSES && pass !in bypassed) return
        bypassed += pass
    }

    /** The `heroLane:` line, or null when nothing has asked this process. */
    fun line(): String? {
        if (waits.isEmpty()) return null
        val waitTotal = waits.values.sumOf { it.get() }
        val msTotal = waitedMs.values.sumOf { it.get() }
        val named = waits.entries
            .sortedByDescending { it.value.get() }
            .take(6)
            .joinToString(",") { entry ->
                val ms = waitedMs[entry.key]?.get() ?: 0L
                "${entry.key}:${entry.value.get()}/${ms}ms"
            }
        val gave = if (bypassed.isEmpty()) "[]" else bypassed.sorted().joinToString(",")
        return "heroLane waits=$waitTotal waitedMs=$msTotal bypassed=$gave asked=[$named]"
    }

    /** Test hook. */
    fun reset() {
        waits.clear()
        waitedMs.clear()
        bypassed.clear()
    }
}
