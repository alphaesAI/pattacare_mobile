package com.pattacare.patient.core.data.checkin

import com.pattacare.patient.core.data.medicines.DefaultMedicineRepository
import com.pattacare.patient.core.data.medicines.FakeMedicinesApi
import com.pattacare.patient.core.data.medicines.MemoryMedicineDao
import com.pattacare.patient.core.database.CheckInDao
import com.pattacare.patient.core.database.CheckInEntity
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.network.CheckInApi
import com.pattacare.patient.core.network.CheckInReceivedResponse
import com.pattacare.patient.core.network.CheckInTodayResponse
import com.pattacare.patient.core.network.SendCheckInRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class CheckInRepositoryTest {
    class MemoryDao : CheckInDao {
        val row = MutableStateFlow<CheckInEntity?>(null)

        override fun saved() = row

        override suspend fun save(checkIn: CheckInEntity) {
            row.value = checkIn
        }

        override suspend fun clear() {
            row.value = null
        }

        override suspend fun photoNoLongerWaits() {
            row.value = row.value?.let { if (it.done) it.copy(photoWaiting = false, submissionId = "") else it }
        }
    }

    private class FakeApi : CheckInApi {
        var offline = false
        var slow = false
        var gate: CompletableDeferred<Unit>? = null
        var today = ready("c1")
        var todayError: Int? = null
        var sendError: Pair<Int, String>? = null

        /** The hospital saves it, but the answer gets lost on the way. */
        var replyLost = false
        val sent = mutableListOf<SendCheckInRequest>()

        override suspend fun today(): Response<CheckInTodayResponse> {
            gate?.await()
            if (slow) awaitCancellation()
            if (offline) throw IOException("no signal")
            todayError?.let { return error(it, "service_unavailable") }
            return Response.success(today)
        }

        override suspend fun send(body: SendCheckInRequest): Response<CheckInReceivedResponse> {
            if (offline) throw IOException("no signal")
            sendError?.let { (status, code) -> return error(status, code) }
            sent += body
            if (replyLost) throw IOException("lost")
            return Response.success(CheckInReceivedResponse("received", "Your answers reached your care team."))
        }

        private fun <T> error(status: Int, code: String): Response<T> = Response.error(
            status,
            """{"error":{"code":"$code","message":"Message."}}""".toResponseBody("application/json".toMediaType()),
        )
    }

    /** 23:30 on 15 December 2026 in Kolkata. */
    private class TestClock(var now: Instant = Instant.parse("2026-12-15T18:00:00Z")) : Clock() {
        override fun instant() = now

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId?): Clock = this
    }

    private val api = FakeApi()
    private val dao = MemoryDao()
    private val photo = MemoryPhotoFile()
    private val clock = TestClock()

    /** A new one is the same as the app started again: only the database stays. */
    private fun repository() = DefaultCheckInRepository(
        api,
        dao,
        photo,
        HospitalDay(DefaultMedicineRepository(FakeMedicinesApi(), MemoryMedicineDao(), clock), clock),
    )

    private val repository = repository()

    private suspend fun CheckInRepository.load() = (today() as CheckInToday.Ready).checkIn

    /** Loads today's check-in and answers the pain question. */
    private suspend fun answered(level: Int = 4): SavedCheckIn {
        val pain = repository.load().form.questions.first()
        return repository.answer(pain, CheckInAnswer.Pain(level))!!
    }

    private fun nextDay() {
        clock.now = clock.now.plusSeconds(3600)
    }

    @Test
    fun `answers stay on the phone when the app is closed, also without internet`() = runTest {
        answered()
        api.offline = true

        val checkIn = repository().load()

        assertEquals(mapOf("PAIN_LEVEL" to CheckInAnswer.Pain(4)), checkIn.answers)
        assertEquals(6, checkIn.surgeryDay)
        assertTrue(repository.unsent.first())
    }

    @Test
    fun `the Today tab follows the check-in on the phone, for one day`() = runTest {
        assertEquals(null, repository.onPhone.first())
        val checkIn = answered()
        assertEquals(CheckInToday.Ready(checkIn), repository.onPhone.first())

        repository.send()
        assertEquals(CheckInToday.Done(6), repository.onPhone.first())
        nextDay()
        assertEquals(null, repository.onPhone.first())
    }

    @Test
    fun `a bad connection does not keep the patient waiting`() = runTest {
        answered()
        api.slow = true

        assertEquals(1, repository.load().answers.size)
        repository.clear()
        assertEquals(CheckInToday.NoInternet, repository.today())
    }

    @Test
    fun `saving an answer never waits for the internet`() = runTest {
        val pain = repository.load().form.questions.first()
        api.gate = CompletableDeferred()
        val loading = async { repository.today() }
        runCurrent()

        repository.answer(pain, CheckInAnswer.Pain(7))
        assertFalse(loading.isCompleted)
        api.gate!!.complete(Unit)

        // And the new list of questions does not remove it.
        assertEquals(CheckInAnswer.Pain(7), (loading.await() as CheckInToday.Ready).checkIn.answers["PAIN_LEVEL"])
    }

    @Test
    fun `received removes the answers from the phone and keeps that it is done`() = runTest {
        answered()

        assertEquals(
            SendCheckInResult.Received("Your answers reached your care team."),
            repository.send(),
        )

        assertEquals("c1", api.sent.single().checkInId)
        assertEquals("""{"PAIN_LEVEL":4}""", api.sent.single().answers.toString())
        assertEquals("{}", dao.row.value?.answers)
        assertEquals("{}", dao.row.value?.surface)
        assertFalse(repository.unsent.first())
        api.offline = true
        assertEquals(CheckInToday.Done(6), repository.today())
    }

    @Test
    fun `not sent keeps the answers, and the next try is the same submission`() = runTest {
        answered()
        val id = dao.row.value!!.submissionId
        for (problem in listOf(503 to "not_saved", 502 to "service_error", 422 to "answers_missing")) {
            api.sendError = problem
            assertEquals(SendCheckInResult.NotSent, repository.send())
        }
        api.sendError = null
        api.offline = true
        assertEquals(SendCheckInResult.NotSent, repository.send())
        assertTrue(repository.unsent.first())
        api.offline = false
        api.replyLost = true
        assertEquals(SendCheckInResult.NotSent, repository.send())
        api.replyLost = false

        assertTrue(repository.send() is SendCheckInResult.Received)
        assertEquals(listOf(id, id), api.sent.map { it.submissionId })
    }

    @Test
    fun `after a lost reply, opening the app again does not make a second check-in`() = runTest {
        answered()
        api.replyLost = true
        repository.send()
        api.replyLost = false

        repository.load()
        repository.send()

        assertEquals(1, api.sent.map { it.submissionId }.distinct().size)
    }

    @Test
    fun `answers changed after a lost reply are said to be not sent`() = runTest {
        answered()
        api.sendError = 409 to "already_used"

        assertEquals(SendCheckInResult.AlreadyReceived, repository.send())
        assertTrue(dao.row.value!!.done)
    }

    @Test
    fun `yesterday's answers are never sent as today's`() = runTest {
        answered()
        nextDay()

        assertFalse(repository.unsent.first())
        assertEquals(SendCheckInResult.NoLongerToday, repository.send())
        assertTrue(api.sent.isEmpty())
        assertNull(dao.row.value)
        assertTrue(repository.load().answers.isEmpty())
    }

    @Test
    fun `an answer given after midnight is not saved for yesterday`() = runTest {
        val pain = answered().form.questions.first()
        nextDay()

        assertNull(repository.answer(pain, CheckInAnswer.Pain(1)))
        assertNull(dao.row.value)
    }

    @Test
    fun `changed questions keep the answers that still fit, as a new submission`() = runTest {
        val form = answered().form
        repository.answer(form.questions[1], CheckInAnswer.YesNo(true))
        repository.answer(form.questions[2], CheckInAnswer.YesNo(true))
        val before = dao.row.value!!
        api.sendError = 409 to "questions_changed"
        assertEquals(SendCheckInResult.QuestionsChanged, repository.send())

        // The second question is now a number from 0 to 10, and the third is another question.
        val card =
            EXAMPLE
                .replaceFirst("\"component\": \"YesNo\"", "\"component\": \"PainScale\"")
                .replace("FEVER", "CHILLS")
        api.today = ready("c2", card)
        val checkIn = repository.load()

        assertEquals(mapOf("PAIN_LEVEL" to CheckInAnswer.Pain(4)), checkIn.answers)
        assertEquals("c2", dao.row.value?.checkInId)
        assertNotEquals(before.submissionId, dao.row.value?.submissionId)
    }

    @Test
    fun `the states of the backend`() = runTest {
        api.today = CheckInTodayResponse("done", surgeryDay = 6)
        assertEquals(CheckInToday.Done(6), repository.today())
        api.today = CheckInTodayResponse("none", "There is no check-in today.")
        assertEquals(CheckInToday.None("There is no check-in today."), repository.today())
        api.today = CheckInTodayResponse("unavailable", "Call us.")
        assertEquals(CheckInToday.CannotShow("Call us."), repository.today())
        api.today = ready("c1", EXAMPLE.replace("PainScale", "BodyMap"))
        assertEquals(CheckInToday.CannotShow(null), repository.today())
        api.todayError = 503
        assertEquals(CheckInToday.ServiceProblem("Message."), repository.today())
        assertNull(dao.row.value)
    }

    @Test
    fun `an answer that arrives after sign-out is thrown away`() = runTest {
        api.gate = CompletableDeferred()
        val loading = async { repository.today() }
        runCurrent()
        repository.clear()
        api.gate!!.complete(Unit)

        assertEquals(CheckInToday.NoInternet, loading.await())
        assertNull(dao.row.value)
    }

    /** Answers about pain and the wound, with a photo. */
    private suspend fun withPhoto(): SavedCheckIn {
        val questions = repository.load().form.questions.associateBy { it.id }
        repository.answer(questions.getValue("PAIN_LEVEL"), CheckInAnswer.Pain(0))
        repository.answer(questions.getValue("PAIN_LOCATION"), CheckInAnswer.Places(listOf("head")))
        repository.answer(questions.getValue("WOUND_ISSUES"), CheckInAnswer.YesNo(true))
        photo.save(byteArrayOf(1))
        return repository.answer(questions.getValue("WOUND_PHOTO"), CheckInAnswer.Photo(taken = true))!!
    }

    private suspend fun wound(yes: Boolean) =
        repository.answer(repository.load().form.questions.first { it.id == "WOUND_ISSUES" }, CheckInAnswer.YesNo(yes))

    @Test
    fun `after the answers were received, the photo waits with the same submission`() = runTest {
        withPhoto()
        val id = dao.row.value!!.submissionId

        repository.send()

        // "No pain": the places from before are not sent.
        assertEquals(
            """{"PAIN_LEVEL":0,"WOUND_ISSUES":true,"WOUND_PHOTO":"photo"}""",
            api.sent.single().answers.toString(),
        )
        assertEquals(CheckInToday.Done(6, photoWaiting = true), repository.onPhone.first())
        assertEquals(id, dao.row.value?.submissionId)
        assertEquals("{}", dao.row.value?.answers)
        assertTrue(repository.unsent.first())
        // The backend says "done" when the app is opened again; the photo still waits.
        api.today = CheckInTodayResponse("done", surgeryDay = 6)
        assertEquals(CheckInToday.Done(6, photoWaiting = true), repository.today())
        assertEquals(id, dao.row.value?.submissionId)
        assertTrue(photo.exists())
    }

    @Test
    fun `a photo is not forgotten when the reply to the answers was lost`() = runTest {
        withPhoto()
        val id = dao.row.value!!.submissionId
        api.replyLost = true
        repository.send()
        api.today = CheckInTodayResponse("done", surgeryDay = 6)

        assertEquals(CheckInToday.Done(6, photoWaiting = true), repository.today())
        assertEquals(id, dao.row.value?.submissionId)
    }

    @Test
    fun `without a wound problem, a photo taken before is deleted and not sent`() = runTest {
        withPhoto()
        wound(yes = false)

        repository.send()

        assertEquals("""{"PAIN_LEVEL":0,"WOUND_ISSUES":false}""", api.sent.single().answers.toString())
        assertEquals(CheckInToday.Done(6), repository.onPhone.first())
        assertEquals("", dao.row.value?.submissionId)
        assertFalse(photo.exists())
    }

    @Test
    fun `a photo that is gone is asked again, and said to be skipped when sent without`() = runTest {
        withPhoto()
        photo.delete()

        assertFalse("WOUND_PHOTO" in repository.load().answers)
        repository.send()

        assertEquals("\"skipped\"", api.sent.single().answers["WOUND_PHOTO"].toString())
        assertEquals(CheckInToday.Done(6), repository.onPhone.first())
    }

    @Test
    fun `the photo leaves the phone with the check-in`() = runTest {
        withPhoto()
        repository.clear(keepUnsent = true)
        assertTrue(photo.exists())
        repository.clear()
        assertFalse(photo.exists())

        withPhoto()
        repository.send()
        // Only the photo waits: that is something unsent, too.
        repository.clear(keepUnsent = true)
        assertTrue(photo.exists())
        nextDay()
        assertEquals(null, repository.onPhone.first())
        assertFalse(repository.unsent.first())
        repository.load()
        assertFalse(photo.exists())

        withPhoto()
        api.today = CheckInTodayResponse("none")
        repository.today()
        assertFalse(photo.exists())
    }

    private companion object {
        fun ready(id: String, surface: String = EXAMPLE) =
            CheckInTodayResponse("ready", checkInId = id, a2ui = json(surface), surgeryDay = 6)
    }

    @Test
    fun `when the sign-in ends, answers not sent yet stay until midnight`() = runTest {
        answered()
        repository.clear(keepUnsent = true)
        assertTrue(repository.unsent.first())
        assertEquals(mapOf("PAIN_LEVEL" to CheckInAnswer.Pain(4)), repository().load().answers)

        nextDay()
        repository.clear(keepUnsent = true)
        assertNull(dao.row.value)
    }

    @Test
    fun `when the sign-in ends, a check-in without answers or already sent does not stay`() = runTest {
        repository.load()
        repository.clear(keepUnsent = true)
        assertNull(dao.row.value)

        answered()
        repository.send()
        repository.clear(keepUnsent = true)
        assertNull(dao.row.value)
    }
}
