package com.kennyb1201.kbstream.data.simkl

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * The daily budget's counting point (spec 2026-12-01, F1.2).
 *
 * Registered on the Simkl client OUTSIDE [SimklRateLimitInterceptor] and
 * immediately after [SimklQueryInterceptor]: a refusal must never reach the
 * rate limiter (nothing to classify, nothing to retry), and a burst retry
 * inside the limiter re-proceeds INWARD, so it does not pass this interceptor
 * again. That is one uncounted request per burst 429 - bounded and named here so
 * a paste diff (`simkl=` vs the budget line) does not read as a leak.
 *
 * Counting happens AFTER `chain.proceed` returns, the MDBList LS-P2-19 rule: a
 * request that threw before reaching Simkl (DNS, connect timeout) must not burn
 * budget. The same undercount applies to the auth interceptor's one replay after
 * a refresh (it sits inside this one), for the same reason: one token refresh is
 * cheaper than a double-charged retry.
 *
 * The GATE lives at the leg call sites, where the leg and its expected cost are
 * known (`SimklDailyBudget.tryAcquire`). This interceptor is the backstop for a
 * leg that forgets to ask: it classifies by path, checks, and refuses with the
 * synthetic 429 from [SimklBudgetBlock]. Ordering matters: the SDK-level
 * interceptor is outside the limiter, so the refusal is never retried.
 */
internal class SimklBudgetInterceptor(
    private val budget: () -> SimklDailyBudget = { SimklDailyBudget }
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val leg = SimklBudgetLeg.forPath(request.url.encodedPath, request.method)

        // Auth calls are counted but never refused: a user mid-connect must not
        // be blocked by the budget (F1.2).
        if (leg != SimklBudgetLeg.AUTH &&
            !budget().tryAcquire(leg, expectedRequests = 1, essential = leg.essential)
        ) {
            return refusal(request)
        }

        val response = chain.proceed(request)
        // Only a request that actually left the app is charged.
        budget().charge(1, leg)
        // And only a response that actually said something updates the ledger
        // (2026-12-06): Simkl publishes the account's daily allowance and what
        // is left of it on every V2 response, which is a better number than any
        // this app could count - it covers every app the account is connected
        // to, and it is reset by the server's own midnight rather than this
        // app's UTC one. A response without the headers changes nothing.
        budget().observeServerQuota(
            limit = response.header(HEADER_LIMIT)?.toIntOrNull(),
            remaining = response.header(HEADER_REMAINING)?.toIntOrNull()
        )
        return response
    }

    private companion object {
        /** The account's daily allowance, e.g. 500 on Simkl Free. */
        const val HEADER_LIMIT = "X-RateLimit-Limit"

        /** Requests left today, across every app on this account. */
        const val HEADER_REMAINING = "X-RateLimit-Remaining"
    }

    private fun refusal(request: okhttp3.Request): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(SIMKL_LOCAL_BUDGET_CODE)
            .message(SIMKL_LOCAL_BUDGET_MESSAGE)
            .body(
                "{\"error\":\"$SIMKL_LOCAL_BUDGET_ERROR\"}"
                    .toResponseBody("application/json".toMediaType())
            )
            .build()
}
