package com.pattacare.patient.core.network

import okhttp3.Headers.Companion.headersOf
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Response

class ApiErrorTest {
    private fun response(code: Int, body: String, retryAfter: String? = null): Response<Unit> {
        val raw =
            okhttp3.Response
                .Builder()
                .code(code)
                .message("x")
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .request(
                    okhttp3.Request
                        .Builder()
                        .url("http://localhost/")
                        .build(),
                ).headers(if (retryAfter != null) headersOf("Retry-After", retryAfter) else headersOf())
                .build()
        return Response.error(body.toResponseBody("application/json".toMediaType()), raw)
    }

    @Test
    fun `reads the code, message and wait time`() {
        val error =
            response(429, """{"error":{"code":"account_locked","message":"Wait."}}""", retryAfter = "840").apiError()

        assertEquals(ApiError(429, "account_locked", "Wait.", 840), error)
    }

    @Test
    fun `a body that is not the usual shape gives empty fields`() {
        val error = response(502, "<html>Bad gateway</html>").apiError()

        assertEquals(502, error.status)
        assertNull(error.code)
        assertNull(error.message)
        assertNull(error.retryAfterSeconds)
    }

    @Test
    fun `tokens are never printed`() {
        val text = TokenResponse("secret-access", "secret-refresh", 3600).toString()

        assertEquals(false, "secret" in text)
    }
}
