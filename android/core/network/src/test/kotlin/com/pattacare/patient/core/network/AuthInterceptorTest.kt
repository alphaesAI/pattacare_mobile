package com.pattacare.patient.core.network

import com.pattacare.patient.core.network.di.NetworkModule
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

class AuthInterceptorTest {
    private val server = MockWebServer()

    private class FakeTokens(var token: String?, val renewed: String?) : AccessTokens {
        var renewals = 0

        override suspend fun current() = token

        override suspend fun renewAfterRejection(rejected: String): String? {
            renewals++
            return renewed?.also { token = it }
        }
    }

    private fun api(tokens: AccessTokens): PattacareApi {
        val client = NetworkModule.authorisedClient(NetworkModule.okHttpClient(), tokens)
        return NetworkModule.pattacareApi(NetworkConfig(server.url("/").toString()), client)
    }

    private val me = """{"patient_id":"p1","name":"Test Patient","mrn":"TEST-0001"}"""

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    @Test
    fun `adds the patient's token to the call`() = runTest {
        server.enqueue(MockResponse.Builder().body(me).build())

        api(FakeTokens("abc", null)).me()

        assertEquals("Bearer abc", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `sends no token when signed out`() = runTest {
        server.enqueue(MockResponse.Builder().body("""{"status":"ok","version":"1"}""").build())

        api(FakeTokens(null, null)).health()

        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `after a 401 it renews once and retries with the new token`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().body(me).build())
        val tokens = FakeTokens("old", "new")

        val result = api(tokens).me()

        assertEquals("Test Patient", result.name)
        assertEquals(1, tokens.renewals)
        assertEquals("Bearer old", server.takeRequest().headers["Authorization"])
        assertEquals("Bearer new", server.takeRequest().headers["Authorization"])
    }

    @Test(expected = HttpException::class)
    fun `a second 401 is not retried again`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().body(me).build())

        api(FakeTokens("old", "new")).me()
    }

    @Test(expected = HttpException::class)
    fun `gives up when the token cannot be renewed`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).build())

        api(FakeTokens("old", null)).me()
    }
}
