package com.kennyb1201.kbstream.data.tvdb

/**
 * What a login attempt may do with the token it already has (spec 2026-12-14, F0).
 *
 * The defect this exists to prevent: the 401 retry asked for a forced login, but
 * the login answered with the cached token before it ever called `/login`, so the
 * retry carried the SAME refused token and every TVDB read stayed dead until the
 * token expired - silently, with no line in a paste. A forced login must never be
 * answered by a cache.
 */
internal sealed interface TvdbTokenStep {
    /** The token in hand is usable: send it. */
    data class Use(val token: String) : TvdbTokenStep

    /** No usable token: mint a fresh one, and drop the stored copy first. */
    data object Mint : TvdbTokenStep
}

/**
 * [TvdbTokenStep] for one attempt.
 *
 * [forceLogin] wins over both caches: it is the 401 retry and the credential
 * change, the two cases where the token in hand is exactly the one that must not
 * be used again. Otherwise the in-memory copy answers first (the hot path), then
 * the encrypted store (the durable copy across process starts).
 */
internal fun tvdbTokenStep(
    forceLogin: Boolean,
    memory: String?,
    stored: String?
): TvdbTokenStep = when {
    forceLogin -> TvdbTokenStep.Mint
    !memory.isNullOrEmpty() && tvdbTokenShapeOk(memory) -> TvdbTokenStep.Use(memory)
    !stored.isNullOrEmpty() && tvdbTokenShapeOk(stored) -> TvdbTokenStep.Use(stored)
    else -> TvdbTokenStep.Mint
}
