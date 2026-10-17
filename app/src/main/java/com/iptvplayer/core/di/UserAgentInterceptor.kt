package com.iptvplayer.core.di

import com.iptvplayer.core.data.remote.UserAgentHolder
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject

/**
 * Stamps every request with the configured User-Agent. Several providers reject
 * the default OkHttp agent, and the same client is used for playback, so this is
 * the single place where the header is applied.
 */
class UserAgentInterceptor @Inject constructor(
    private val holder: UserAgentHolder,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("User-Agent") != null) return chain.proceed(request)
        return chain.proceed(
            request.newBuilder().header("User-Agent", holder.effective()).build(),
        )
    }
}
