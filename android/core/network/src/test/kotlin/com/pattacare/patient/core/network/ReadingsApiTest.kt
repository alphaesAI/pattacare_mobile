package com.pattacare.patient.core.network

import com.pattacare.patient.core.network.di.NetworkModule
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ReadingsApiTest {
    private val server = MockWebServer()
    private lateinit var api: ReadingsApi

    @Before
    fun setUp() {
        server.start()
        api = NetworkModule.readingsApi(NetworkConfig(server.url("/").toString()), NetworkModule.okHttpClient())
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `a reading is sent with only the numbers it has`() = runTest {
        server.enqueue(MockResponse.Builder().body("""{"results":[{"client_id":"c","status":"saved"}]}""").build())

        val request = NewReadingRequest("c", "weight", "2026-12-15T08:00:00Z", "manual", kg = 70.5)
        val result = api.save(SaveReadingsRequest(listOf(request))).body()!!.results.single()

        assertEquals("saved", result.status)
        assertEquals(
            """{"readings":[{"client_id":"c","type":"weight","measured_at":"2026-12-15T08:00:00Z",""" +
                """"source":"manual","kg":70.5}]}""",
            server.takeRequest().body!!.utf8(),
        )
    }

    @Test
    fun `reads the rules, with no usual range for weight`() = runTest {
        server.enqueue(
            MockResponse.Builder().body(
                """{"measures":{"kg":{"lowest":2,"highest":300,"usual_low":null,"usual_high":null,"decimals":1}},
                "out_of_range_message":"M.","manual_max_age_days":7}""",
            ).build(),
        )

        val rules = api.rules().body()!!

        assertEquals(MeasureResponse(2.0, 300.0), rules.measures["kg"])
        assertEquals(7, rules.manualMaxAgeDays)
        assertEquals("/v1/readings/rules", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `an empty answer to a delete is a success`() = runTest {
        server.enqueue(MockResponse.Builder().code(204).build())

        assertTrue(api.delete("obs-1").isSuccessful)
        assertEquals("/v1/readings/obs-1", server.takeRequest().url.encodedPath)
    }
}
