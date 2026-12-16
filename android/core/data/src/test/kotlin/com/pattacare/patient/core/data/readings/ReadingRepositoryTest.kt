package com.pattacare.patient.core.data.readings

import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.readings.FakeReadingsApi.Companion.MESSAGE
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.ReadingSource
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.network.ReadingResponse
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class ReadingRepositoryTest {
    private val now = Instant.parse("2026-12-15T08:00:00Z")
    private val api = FakeReadingsApi()
    private val dao = MemoryReadingDao()
    private val repository = repositoryAt(now)

    private fun repositoryAt(time: Instant) = DefaultReadingRepository(api, dao, Clock.fixed(time, ZoneOffset.UTC))

    private suspend fun readings() = repository.snapshot.first().readings

    private suspend fun saveBp(top: Double = 120.0, pulse: Double? = null) =
        repository.save(ReadingType.BLOOD_PRESSURE, ReadingValues(top, 80.0, pulse), now)

    private suspend fun saveWeight() = repository.save(ReadingType.WEIGHT, ReadingValues(70.5), now)

    @Test
    fun `a reading is sent straight away when online, with its pulse in the same row`() = runTest {
        assertEquals(SaveResult.Saved(null, onPhone = false), saveBp(pulse = 72.0))

        val sent = api.sent.single()
        assertEquals(120.0, sent.systolic)
        assertEquals(72.0, sent.pulse)
        assertNull(sent.kg)
        val saved = readings().single()
        assertEquals(ReadingValues(120.0, 80.0, 72.0), saved.values)
        assertNull(saved.sending)
        assertTrue(saved.canDelete(now.plusSeconds(600)))
        assertFalse(saved.canDelete(now.plusSeconds(601)))
    }

    @Test
    fun `without internet it is kept, marked with the saved rules, and sent once later`() = runTest {
        repository.refresh()
        api.offline = true

        assertEquals(SaveResult.Saved(MESSAGE, onPhone = true), saveBp(top = 182.0))
        val waiting = readings().single()
        assertEquals(Sending.WAITING, waiting.sending)
        assertTrue(waiting.outOfRange)
        assertFalse(repository.sendWaiting())

        api.offline = false
        assertTrue(repository.sendWaiting())
        assertTrue(repository.sendWaiting())
        assertEquals(1, api.sent.size)
        assertNull(readings().single().sending)
        assertTrue(readings().single().outOfRange)
    }

    @Test
    fun `without internet and without saved rules it is still kept`() = runTest {
        api.offline = true

        assertEquals(SaveResult.Saved(null, onPhone = true), saveBp(top = 182.0))
        api.offline = false
        repository.sendWaiting()
        assertTrue(readings().single().outOfRange)
    }

    @Test
    fun `an answer lost on the way does not save the reading twice`() = runTest {
        api.whileSaving = { throw java.io.IOException("connection lost") }
        assertEquals(SaveResult.Saved(null, onPhone = true), saveWeight())

        api.whileSaving = {}
        assertTrue(repository.sendWaiting())

        assertEquals(1, api.sent.size)
        assertEquals(1, readings().size)
    }

    @Test
    fun `on a very slow connection the patient does not wait`() = runTest {
        api.hangs = true

        assertEquals(SaveResult.Saved(null, onPhone = true), saveWeight())
        assertEquals(8_000, testScheduler.currentTime)
        assertEquals(Sending.WAITING, readings().single().sending)
    }

    @Test
    fun `a busy service keeps the reading for later`() = runTest {
        for (status in listOf(401, 429, 503)) {
            api.saveError = status to "busy"
            assertEquals(SaveResult.Saved(null, onPhone = true), saveWeight())
        }
        assertTrue(readings().all { it.sending == Sending.WAITING })
    }

    @Test
    fun `a reading refused straight away is not kept, so it can be corrected`() = runTest {
        api.refusal = "Too old."

        assertEquals(SaveResult.Refused("Too old."), saveWeight())
        assertTrue(readings().isEmpty())
    }

    @Test
    fun `a reading refused later stays visible with the reason, and does not block the next`() = runTest {
        api.offline = true
        saveWeight()
        api.offline = false
        api.refusal = "Too old."
        assertTrue(repository.sendWaiting())

        val refused = readings().single()
        assertEquals(Sending.REFUSED, refused.sending)
        assertEquals("Too old.", refused.sendProblem)

        api.refusal = null
        assertTrue(repository.sendWaiting())
        assertTrue(api.sent.isEmpty())
        assertEquals(DeleteResult.Done, repository.delete(refused.id))
        assertTrue(readings().isEmpty())
    }

    @Test
    fun `refresh joins a pulse with the reading it was taken with`() = runTest {
        fun pulse(id: String, with: String?, unusual: Boolean = false) = ReadingResponse(
            id,
            "pulse",
            mapOf("bpm" to 76.0),
            "2026-12-15T07:00:00Z",
            "manual",
            unusual,
            measuredWith = with,
        )
        api.readings =
            listOf(
                pulse("p1", "bp1", unusual = true),
                pulse("p2", null),
                // Its blood pressure is not in the list: it stays a reading of its own.
                pulse("p3", "gone"),
                ReadingResponse(
                    "bp1",
                    "blood_pressure",
                    mapOf("systolic" to 128.0, "diastolic" to 82.0),
                    "2026-12-15T07:00:00Z",
                    "clinic",
                ),
            )

        assertEquals(RefreshResult.DONE, repository.refresh())

        val found = readings().associateBy { it.id }
        assertEquals(setOf("bp1", "p2", "p3"), found.keys)
        assertEquals(76.0, found["bp1"]!!.values.pulse)
        assertTrue(found["bp1"]!!.outOfRange)
        assertEquals(ReadingSource.CLINIC, found["bp1"]!!.source)
    }

    @Test
    fun `a reading this version does not know, or cannot read, is left out`() = runTest {
        api.readings =
            listOf(
                ReadingResponse("a", "temperature", mapOf("c" to 37.0), "2026-12-15T07:00:00Z", "manual"),
                ReadingResponse("b", "weight", mapOf("kg" to 70.0), "yesterday", "manual"),
                ReadingResponse("c", "blood_pressure", mapOf("systolic" to 120.0), "2026-12-15T07:00:00Z", "manual"),
            )

        repository.refresh()

        assertTrue(readings().isEmpty())
        assertNotNull(repository.snapshot.first().refreshedAt)
    }

    @Test
    fun `the rules are saved, and unknown ones are ignored`() = runTest {
        repository.refresh()

        val rules = repository.snapshot.first().rules!!
        assertEquals(setOf(Measure.SYSTOLIC, Measure.DIASTOLIC, Measure.PULSE), rules.limits.keys)
        assertEquals(7, rules.maxAge.toDays())
    }

    @Test
    fun `a list fetched before a reading was sent does not remove that reading`() = runTest {
        api.whileListing = {
            api.whileListing = {}
            saveWeight()
        }

        assertEquals(RefreshResult.DONE, repository.refresh())

        assertEquals(2, api.listed)
        assertEquals(1, readings().size)
    }

    @Test
    fun `without internet the saved list stays`() = runTest {
        saveWeight()
        api.offline = true

        assertEquals(RefreshResult.NO_INTERNET, repository.refresh())
        assertEquals(1, readings().size)
    }

    @Test
    fun `delete asks the backend, and needs internet`() = runTest {
        saveWeight()
        val id = readings().single().id
        api.offline = true
        assertEquals(DeleteResult.NoInternet, repository.delete(id))
        assertEquals(1, readings().size)

        api.offline = false
        api.deleteError = 409 to "delete_not_allowed"
        assertEquals(DeleteResult.NotAllowed("Message for delete_not_allowed."), repository.delete(id))
        assertEquals(1, readings().size)

        api.deleteError = null
        assertEquals(DeleteResult.Done, repository.delete(id))
        assertEquals(listOf(id), api.deleted)
        assertTrue(readings().isEmpty())
    }

    @Test
    fun `a reading deleted elsewhere goes away here too`() = runTest {
        saveWeight()
        api.deleteError = 404 to "reading_not_found"

        assertEquals(DeleteResult.Done, repository.delete(readings().single().id))
        assertTrue(readings().isEmpty())
    }

    @Test
    fun `deleting a reading not sent yet needs no internet and never sends it`() = runTest {
        api.offline = true
        saveWeight()

        assertEquals(DeleteResult.Done, repository.delete(readings().single().id))
        api.offline = false
        repository.sendWaiting()
        assertTrue(api.sent.isEmpty())
    }

    @Test
    fun `sign-out leaves nothing behind, also when an answer arrives afterwards`() = runTest {
        repository.refresh()
        api.whileSaving = { repository.clear() }
        saveWeight()
        api.whileListing = { repository.clear() }
        repository.refresh()

        val snapshot = repository.snapshot.first()
        assertTrue(snapshot.readings.isEmpty())
        assertNull(snapshot.rules)
        assertNull(snapshot.refreshedAt)
    }

    @Test
    fun `when the sign-in ends, only readings not sent yet stay, for seven days`() = runTest {
        repository.refresh()
        saveBp()
        api.offline = true
        saveWeight()

        repositoryAt(now.plus(Duration.ofDays(7))).clear(keepUnsent = true)
        val kept = repository.snapshot.first()
        assertEquals(listOf(ReadingType.WEIGHT), kept.readings.map { it.type })
        assertNull(kept.rules)
        assertNull(kept.refreshedAt)

        repositoryAt(now.plus(Duration.ofDays(7)).plusSeconds(1)).clear(keepUnsent = true)
        assertTrue(readings().isEmpty())
    }
}
