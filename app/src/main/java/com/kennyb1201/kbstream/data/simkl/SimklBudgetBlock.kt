package com.kennyb1201.kbstream.data.simkl

/**
 * A budget refusal, told apart from a real 429 (spec 2026-12-01, the daily
 * budget, F3).
 *
 * When the day's envelope is spent the interceptor refuses the request locally
 * and answers with its own 429 - no Simkl quota is burned, but the caller sees
 * a 429-shaped failure. Two things must not happen because of that shape:
 *
 *  - the read legs must not call [SimklRepository.parkReads] (the budget
 *    already holds the leg until the reset; a park on top would be redundant and
 *    would mislabel a local refusal as the server's), and
 *  - the write legs must not call `noteSimklPlaybackRateLimit` (which would
 *    start a park and, worse, read as evidence of a server limit).
 *
 * The match is on the exact message, not the status code: a real Simkl 429 - a
 * daily or burst class - is genuinely the server's and keeps the old behaviour.
 * Same rule as `MdbListBudgetBlock`, so the two ends can never drift apart.
 *
 * The body error is deliberately NOT one of `rate_limit` /
 * `user_limit_exceeded` / `app_limit_exceeded`: `SimklAuthV2Rules.rateLimit`
 * classifies unknown bodies as a burst, and the classifier must be unable to
 * learn a daily quota from this refusal.
 */

/** The status line the budget interceptor stamps on a request it refuses. */
internal const val SIMKL_LOCAL_BUDGET_MESSAGE = "KBStream local Simkl budget"

/** The status code that carries [SIMKL_LOCAL_BUDGET_MESSAGE]. */
internal const val SIMKL_LOCAL_BUDGET_CODE = 429

/** The body error a refusal carries, distinct from every server error class. */
internal const val SIMKL_LOCAL_BUDGET_ERROR = "budget_exceeded"

/** True only for the interceptor's synthetic 429. */
internal fun isLocalBudgetRefusal(code: Int, message: String?): Boolean =
    code == SIMKL_LOCAL_BUDGET_CODE && message == SIMKL_LOCAL_BUDGET_MESSAGE

/**
 * True when a 429 body is the local refusal rather than the server's own error
 * text - the half of the match that survives a caller dropping the status line.
 */
internal fun isLocalBudgetErrorBody(body: String?): Boolean =
    body?.contains("\"$SIMKL_LOCAL_BUDGET_ERROR\"") == true
