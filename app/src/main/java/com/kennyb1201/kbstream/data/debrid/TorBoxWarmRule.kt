package com.kennyb1201.kbstream.data.debrid

/**
 * When a cached-answer warm may spend its one request (spec round 3, F2).
 *
 * The warm is the batched `checkCached` that fills the process memo before a
 * play, so each row's own check afterwards is a memo hit ([TorBoxResolve
 * .prefetchCached]). It used to run on every landing and at every walk start,
 * which asked the account the same question about the same hashes twice: a
 * picker that lands, is left open, and is then pressed paid one batch for the
 * list and another at the press.
 *
 * The answer to "do I need to ask" needs no knowledge of titles, episodes or
 * screens - only of which hashes this process already has an answer for, and
 * how old that answer is. A hash with no answer, or one older than
 * [TorBoxClient.CACHE_TTL_MS], is a reason to ask. Every hash answered means
 * TorBox would answer the same hour from its own cache, so the request buys
 * nothing.
 *
 * Pure, so the rule is a unit test rather than a reading of the client.
 */
internal object TorBoxWarmRule {

    /**
     * @param learnedAtMs hash -> when this process learned its answer
     * @param hashes the landing's hashes, already normalized
     * @param nowMs the clock the answers are judged at
     * @param ttlMs how long an answer is trusted (TorBox's own hour)
     */
    fun answersAll(
        learnedAtMs: Map<String, Long>,
        hashes: List<String>,
        nowMs: Long,
        ttlMs: Long
    ): Boolean {
        if (hashes.isEmpty()) return false
        return hashes.all { hash ->
            val learnedAt = learnedAtMs[hash] ?: return@all false
            // A stamp in the future is not evidence: it is a wrong clock, and
            // asking again is cheap next to trusting it.
            nowMs - learnedAt in 0 until ttlMs
        }
    }
}
