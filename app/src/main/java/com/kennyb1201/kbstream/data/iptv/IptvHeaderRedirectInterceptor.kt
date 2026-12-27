package com.kennyb1201.kbstream.data.iptv

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Batch H4: manual redirect loop for the playback/prefetch OkHttp client.
 *
 * OkHttp's own redirect follower copies every original header to the new
 * request, so a playlist's Cookie or token would ride a redirect to another
 * host. This interceptor follows redirects here and uses
 * [IptvHttpClient.redirectRequest] to keep only the transport baseline headers
 * on a cross-origin hop.
 */
internal class IptvHeaderRedirectInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var response = chain.proceed(request)
        var hops = 0
        while (response.code in 300..399) {
            val location = response.header("Location") ?: break
            val target = request.url.resolve(location) ?: break
            response.close()
            hops++
            if (hops > MAX_HOPS) throw IOException("too many IPTV redirects")
            request = IptvHttpClient.redirectRequest(request, target)
            response = chain.proceed(request)
        }
        return response
    }

    private companion object {
        const val MAX_HOPS = 10
    }
}
