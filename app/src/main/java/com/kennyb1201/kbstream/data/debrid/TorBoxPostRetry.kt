package com.kennyb1201.kbstream.data.debrid

import kotlinx.coroutines.delay
import okhttp3.Response

/** A POST attempt was refused because the captured identity changed or kids became active. */
internal class TorBoxPostRefused(val code: String) : Exception(code)

/**
 * One retry loop for POSTs. The identity guard runs immediately before EVERY
 * attempt (including the first) and again before sleeping after a 429, so a
 * profile/key/kids switch during an in-flight request or Retry-After wait can
 * never send a second POST under the new identity.
 */
internal object TorBoxPostRetry {

    suspend fun await(
        maxAttempts: Int = TorBoxBackoff.ATTEMPTS,
        interactive: Boolean,
        guard: () -> String?,
        send: suspend () -> Response,
        pause: suspend (Long) -> Unit = { delay(it) }
    ): Response {
        var attempt = 0
        val cap = maxAttempts.coerceAtLeast(1)
        while (true) {
            guard()?.let { throw TorBoxPostRefused(it) }
            val response = send()
            if (response.code != 429 || attempt >= cap - 1) return response
            val maxRetryAfter = if (interactive) {
                TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
            } else {
                TorBoxBackoff.MAX_RETRY_AFTER_MS
            }
            val retryAfter = TorBoxBackoff.retryAfterMs(
                response.header("Retry-After"),
                maxRetryAfterMs = maxRetryAfter
            )
            response.close()
            attempt++
            guard()?.let { throw TorBoxPostRefused(it) }
            pause(
                if (interactive) {
                    TorBoxBackoff.delayMs(attempt, retryAfter, maxRetryAfter)
                } else {
                    TorBoxBackoff.delayMs(attempt, retryAfter)
                }
            )
        }
    }
}
