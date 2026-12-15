package com.kennyb1201.kbstream.data.tvdb

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The token a login attempt may use (spec 2026-12-14, F0).
 *
 * The verified defect: the 401 retry asked for a forced login, but the login
 * answered with the cached token before it called `/login`, so the retry carried
 * the same refused token and every TVDB read stayed dead until the token expired.
 * These pins hold the rule that makes the retry mint.
 */
class TvdbTokenChoiceTest {

    @Test
    fun `a forced login never uses a cached token`() {
        assertEquals(
            "the 401 retry must mint, not resend the token TVDB just refused",
            TvdbTokenStep.Mint,
            tvdbTokenStep(forceLogin = true, memory = "refused", stored = "refused")
        )
        assertEquals(
            "and it mints even when only the store holds one",
            TvdbTokenStep.Mint,
            tvdbTokenStep(forceLogin = true, memory = null, stored = "refused")
        )
        assertEquals(
            "or when nothing is cached at all",
            TvdbTokenStep.Mint,
            tvdbTokenStep(forceLogin = true, memory = null, stored = null)
        )
    }

    @Test
    fun `an ordinary login uses memory first, then the store`() {
        assertEquals(
            "the hot path is the in-memory copy",
            TvdbTokenStep.Use("memory"),
            tvdbTokenStep(forceLogin = false, memory = "memory", stored = "stored")
        )
        assertEquals(
            "the store is the durable copy across process starts",
            TvdbTokenStep.Use("stored"),
            tvdbTokenStep(forceLogin = false, memory = null, stored = "stored")
        )
    }

    @Test
    fun `an empty token is not a token`() {
        assertEquals(
            "a blank memory copy falls through to the store",
            TvdbTokenStep.Use("stored"),
            tvdbTokenStep(forceLogin = false, memory = "", stored = "stored")
        )
        assertEquals(
            "and two blanks mint",
            TvdbTokenStep.Mint,
            tvdbTokenStep(forceLogin = false, memory = "", stored = "")
        )
    }
}
