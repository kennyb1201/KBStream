package com.kennyb1201.kbstream.data.tmdb

import java.io.IOException
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.Request

/**
 * The one place a TMDB request becomes a real call, and the one place a 429
 * becomes a park (F1, spec 2026-11-30).
 *
 * **Detection** is the interceptor: it sees every TMDB response - the Retrofit
 * service AND the hero's raw `/images` call - because both use
 * [TmdbHttpClient], and it carries the `Retry-After` header the park needs. The
 * spec asked for a `noteTmdbRateLimit(error)` helper at each
 * `runCatchingCancellable` site instead, on the premise that an interceptor
 * would miss the hero path; at this tip that premise does not hold
 * (`TmdbHeroArtworkRepository` fetches through `TmdbHttpClient.get()`), and a
 * helper at ~80 discard sites would still leave the raw path uncovered while
 * being much easier to miss. One interceptor covers both, by construction.
 *
 * **Gating** is [tmdbCallFactory]. It is not an interceptor, deliberately: the
 * call meter is installed FIRST on the base client (`BaseHttpClient`), so an
 * interceptor that answered a parked request would still be counted as a call -
 * and F3.2 asks that repeated builds during a park add ZERO to `calls: tmdb=`.
 * A factory that throws before `newCall` means no OkHttp call is ever built, so
 * nothing is counted and nothing is spent. Every repository read already treats
 * a thrown request as its ordinary failure (`null` / `Transient` / an empty
 * list), which is exactly the fail-soft shape F1.2 requires.
 *
 * The same factory records the leg (F0) for requests that DO get made.
 */
internal fun tmdbRateLimitInterceptor(): Interceptor = Interceptor { chain ->
    val response = chain.proceed(chain.request())
    noteTmdbResponse(response.code, response.header("Retry-After"))
    response
}

/** The message a parked read fails with; never shown to the viewer. */
internal const val TMDB_PARKED_MESSAGE = "tmdb-read-park"

/**
 * The parked read's failure, as an ordinary IO error.
 *
 * It is an `IOException` and not a 429 response on purpose: a synthetic 429
 * would be seen by [tmdbRateLimitInterceptor] and re-park the bucket on every
 * gated read, ratcheting the deadline forward for as long as the app asked.
 * This is "we could not ask", which is what every caller's failure path already
 * means.
 */
internal fun tmdbParkedFailure(): IOException = IOException(TMDB_PARKED_MESSAGE)

/**
 * Builds a real TMDB call, or refuses while the read bucket is parked.
 *
 * Used by the Retrofit service (`TmdbRepository.api`) and by the hero's raw
 * request, so "every TMDB read consults the guard" is structural rather than a
 * rule each call site has to remember.
 */
internal val tmdbCallFactory: Call.Factory = object : Call.Factory {
    override fun newCall(request: Request): Call {
        if (tmdbReadParked()) throw tmdbParkedFailure()
        TmdbLegMeter.recordRequest(request.url.encodedPath)
        return TmdbHttpClient.get().newCall(request)
    }
}
