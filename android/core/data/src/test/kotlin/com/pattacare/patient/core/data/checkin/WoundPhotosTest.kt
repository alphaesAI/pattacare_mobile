package com.pattacare.patient.core.data.checkin

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.pattacare.patient.core.data.medicines.DefaultMedicineRepository
import com.pattacare.patient.core.data.medicines.FakeMedicinesApi
import com.pattacare.patient.core.data.medicines.MemoryMedicineDao
import com.pattacare.patient.core.data.session.TestClock
import com.pattacare.patient.core.database.CheckInEntity
import com.pattacare.patient.core.network.NetworkConfig
import com.pattacare.patient.core.network.di.NetworkModule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Uses the real network code: the photo is the only call that is not JSON. */
class WoundPhotosTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()

    /** 15:30 in Kolkata. */
    private val clock = TestClock(Instant.parse("2026-12-16T10:00:00.250Z"))
    private val dao = CheckInRepositoryTest.MemoryDao()
    private val file = MemoryPhotoFile()
    private val store = MemoryPhotoSharing()
    private val day = HospitalDay(DefaultMedicineRepository(FakeMedicinesApi(), MemoryMedicineDao(), clock), clock)
    private val photos by lazy {
        val api = NetworkModule.photoApi(NetworkConfig(server.url("/").toString()), NetworkModule.okHttpClient())
        DefaultWoundPhotos(api, dao, file, store, day, clock)
    }
    private val jpeg = ByteArray(100_000) { it.toByte() }

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun error(code: Int, name: String) = reply(code, """{"error":{"code":"$name","message":"Message."}}""")

    private suspend fun waiting() {
        photos.agree()
        photos.keep(jpeg)
        val today = LocalDate.of(2026, 12, 16).toEpochDay()
        dao.save(CheckInEntity(0, today, "", "submission-1", "{}", "{}", 6, done = true, photoWaiting = true))
    }

    private val stillWaiting get() = dao.row.value!!.photoWaiting && file.jpeg != null

    @Test
    fun `the photo goes with its check-in and the day the patient agreed`() = runBlocking {
        waiting()
        reply(200, """{"status":"received"}""")
        val progress = mutableListOf<Float>()

        assertEquals(SendPhotoResult.Received, photos.send { progress += it })

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/v1/checkin/submission-1/photo", request.url.encodedPath)
        assertEquals("2026-12-16T10:00:00Z", request.url.queryParameter("agreed_at"))
        assertEquals("image/jpeg", request.headers["Content-Type"])
        assertArrayEquals(jpeg, request.body!!.toByteArray())
        assertEquals(progress.sorted(), progress)
        assertEquals(1f, progress.last())
        assertTrue(progress.size > 3)
        assertFalse(dao.row.value!!.photoWaiting)
        assertNull(file.jpeg)
    }

    @Test
    fun `a photo that did not arrive stays and can be sent again`() = runBlocking {
        waiting()
        error(503, "service_unavailable")
        error(502, "service_error")
        error(401, "session_expired")
        error(422, "not_agreed")
        reply(200, "<html>Wi-Fi sign-in</html>")
        reply(200, "{}")
        repeat(6) {
            assertEquals("try $it", SendPhotoResult.NotSent, photos.send())
            assertTrue(stillWaiting)
        }
        reply(200, """{"status":"received"}""")
        assertEquals(SendPhotoResult.Received, photos.send())
        val sent = List(7) { server.takeRequest().url.encodedPath }
        assertEquals(1, sent.distinct().size)

        waiting()
        server.close()
        assertEquals(SendPhotoResult.NotSent, photos.send())
        assertTrue(stillWaiting)
    }

    @Test
    fun `a photo the backend can never use is deleted`() = runBlocking {
        for ((code, name) in listOf(422 to "invalid_photo", 413 to "photo_too_large", 429 to "too_many_photos")) {
            waiting()
            error(code, name)
            assertEquals(SendPhotoResult.Refused("Message."), photos.send())
            assertFalse(stillWaiting)
        }
    }

    @Test
    fun `nothing is sent after midnight, without agreement, or without a photo`() = runBlocking {
        waiting()
        clock.now += Duration.ofHours(9)
        assertEquals(SendPhotoResult.Gone, photos.send())
        assertNull(file.jpeg)

        waiting()
        photos.setSharing(false)
        assertNull(file.jpeg)
        assertFalse(dao.row.value!!.photoWaiting)
        assertEquals(SendPhotoResult.Gone, photos.send())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `turning sharing off keeps when the patient agreed, and turning it on agrees again`() = runTest {
        photos.agree()
        val first = clock.now
        photos.setSharing(false)
        assertEquals(PhotoSharing(first, on = false), photos.sharing.first())
        assertFalse(photos.sharing.first().agreed)

        clock.now += Duration.ofDays(2)
        photos.setSharing(true)
        assertEquals(PhotoSharing(clock.now, on = true), photos.sharing.first())

        photos.keep(jpeg)
        photos.forget()
        assertEquals(PhotoSharing(), photos.sharing.first())
        assertNull(file.jpeg)
    }

    @Test
    fun `at night only a photo of an earlier day is deleted`() = runTest {
        assertEquals(Duration.ofHours(8).plusMinutes(30).minusMillis(250), photos.untilMidnight())
        waiting()
        photos.deleteOld()
        assertNotNull(file.jpeg)

        clock.now += Duration.ofHours(9)
        photos.deleteOld()
        assertNull(file.jpeg)

        // A photo without a check-in belongs to nothing.
        waiting()
        dao.clear()
        photos.deleteOld()
        assertNull(file.jpeg)
    }

    @Test
    fun `the choice is still there when the app starts again`() = runTest {
        val data = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("test.preferences_pb")
        }
        val saved = DataStorePhotoSharing(data)
        assertEquals(PhotoSharing(), saved.sharing.first())

        val off = PhotoSharing(Instant.parse("2026-12-16T10:00:00Z"), on = false)
        saved.save(off)
        assertEquals(off, DataStorePhotoSharing(data).sharing.first())
        saved.save(PhotoSharing())
        assertEquals(PhotoSharing(), saved.sharing.first())
    }
}
