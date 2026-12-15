package com.pattacare.patient.core.network

import com.pattacare.patient.core.network.di.NetworkModule
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PattacareApiTest {
    private val server = MockWebServer()
    private lateinit var api: PattacareApi

    @Before
    fun setUp() {
        server.start()
        api = NetworkModule.pattacareApi(NetworkConfig(server.url("/").toString()), NetworkModule.okHttpClient())
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `reads the health answer and ignores fields it does not know`() = runTest {
        server.enqueue(MockResponse.Builder().body("""{"status":"ok","version":"0.1.0","extra":1}""").build())

        val health = api.health().body()

        assertEquals(HealthResponse("ok", "0.1.0"), health)
        assertEquals("/health", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a reply that cannot be read is a failed call, and its text is not in the error`() = runTest {
        for (reply in listOf(
            "<html>secret</html>",
            """{"patient_id":"secret"}""",
            """{"name":"secret",""",
            "null",
            "",
        )) {
            server.enqueue(MockResponse.Builder().body(reply).build())

            val error = runCatching { api.me() }.exceptionOrNull()

            assertTrue("for <$reply>: $error", error is UnreadableReplyException)
            assertFalse(reply, "secret" in error!!.stackTraceToString())
        }
    }
}
