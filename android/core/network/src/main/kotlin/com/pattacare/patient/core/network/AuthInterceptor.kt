package com.pattacare.patient.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

private const val AUTHORIZATION = "Authorization"
private const val BEARER = "Bearer "

/** Adds the patient's access token to every call of the main API. */
class AuthInterceptor(private val tokens: AccessTokens) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // OkHttp runs interceptors on its own background threads, so waiting here is safe.
        val token = runBlocking { tokens.current() }
        val request = chain.request()
        return chain.proceed(if (token == null) request else request.withToken(token))
    }
}

/**
 * When the backend answers 401, renews the token once and retries. A second 401 for the same
 * call is not retried again.
 */
class TokenAuthenticator(private val tokens: AccessTokens) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.priorResponse != null) return null
        val rejected = response.request.header(AUTHORIZATION)?.removePrefix(BEARER) ?: return null
        val fresh = runBlocking { tokens.renewAfterRejection(rejected) } ?: return null
        return response.request.withToken(fresh)
    }
}

private fun Request.withToken(token: String): Request = newBuilder()
    .header(AUTHORIZATION, BEARER + token)
    .build()
