package com.pattacare.patient.core.data.medicines

import com.pattacare.patient.core.database.AnswerEntity
import com.pattacare.patient.core.database.MedicineDao
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.DoseStatus
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.network.DoseResponse
import com.pattacare.patient.core.network.MedicineResponse
import com.pattacare.patient.core.network.MedicinesResponse
import com.pattacare.patient.core.network.TodayResponse
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class MedicineRepositoryTest {
    // 13:05 in Kolkata on 13 December 2026.
    private val now = Instant.parse("2026-12-13T07:35:00Z")
    private val api = FakeMedicinesApi()
    private val dao = MemoryMedicineDao()
    private val repository = DefaultMedicineRepository(api, dao, Clock.fixed(now, ZoneOffset.UTC))

    private fun repositoryAt(time: String) =
        DefaultMedicineRepository(api, dao, Clock.fixed(Instant.parse(time), ZoneOffset.UTC))

    /** Amoxicillin at 08:00, 13:00 and 20:00 Kolkata time. */
    private val noonDose = "mr-1_202612130730"

    private fun prescribe() {
        api.medicines =
            MedicinesResponse(
                "Asia/Kolkata",
                listOf(
                    MedicineResponse(
                        "mr-1",
                        "Amoxicillin 500 mg",
                        "1 capsule",
                        times = listOf("08:00", "13:00", "20:00"),
                        reminders = true,
                    ),
                    MedicineResponse("mr-2", "Ondansetron 4 mg", asNeeded = true),
                ),
            )
        api.today =
            TodayResponse(
                "2026-12-13",
                "Asia/Kolkata",
                listOf(
                    DoseResponse(
                        "mr-1_202612130230",
                        "mr-1",
                        "2026-12-13T08:00:00+05:30",
                        "taken",
                        "2026-12-13T08:10:00+05:30",
                    ),
                    DoseResponse(noonDose, "mr-1", "2026-12-13T13:00:00+05:30", "due"),
                    DoseResponse("mr-1_202612131430", "mr-1", "2026-12-13T20:00:00+05:30", "upcoming"),
                ),
            )
    }

    private suspend fun today() = repository.snapshot.first().today(now)

    @Test
    fun `refresh saves the list and today's answers, and works out the statuses`() = runTest {
        prescribe()

        assertEquals(RefreshResult.DONE, repository.refresh())

        val today = today()
        assertEquals(listOf(DoseStatus.TAKEN, DoseStatus.DUE, DoseStatus.UPCOMING), today.doses.map { it.status })
        assertEquals(listOf("mr-1_202612130230", noonDose, "mr-1_202612131430"), today.doses.map { it.id })
        assertEquals(2, today.medicines.size)
        assertTrue(today.doses[1].canAnswer)
    }

    @Test
    fun `without internet the saved list is still shown`() = runTest {
        prescribe()
        repository.refresh()
        api.offline = true

        assertEquals(RefreshResult.NO_INTERNET, repository.refresh())
        assertEquals(3, today().doses.size)
    }

    @Test
    fun `an answer is sent straight away when online`() = runTest {
        prescribe()
        repository.refresh()

        val result = repository.answer(noonDose, DoseAnswer.TAKEN, null)

        assertEquals(AnswerResult.Sent, result)
        assertEquals("taken", api.sent.single().answer)
        val dose = today().doses[1]
        assertEquals(DoseStatus.TAKEN, dose.status)
        assertNull(dose.sending)
    }

    @Test
    fun `without internet the answer is kept on the phone and sent later`() = runTest {
        prescribe()
        repository.refresh()
        api.offline = true

        assertEquals(AnswerResult.SavedOnPhone, repository.answer(noonDose, DoseAnswer.SKIPPED, SkipReason.UNWELL))
        val waiting = today().doses[1]
        assertEquals(DoseStatus.SKIPPED, waiting.status)
        assertEquals(Sending.WAITING, waiting.sending)
        assertFalse(repository.sendWaiting())

        api.offline = false
        assertTrue(repository.sendWaiting())

        assertEquals("unwell", api.sent.single().skipReason)
        assertNull(today().doses[1].sending)
        assertEquals(0, today().waiting)
    }

    @Test
    fun `a busy or broken service keeps the answer for later`() = runTest {
        prescribe()
        repository.refresh()
        api.answerError = 503 to "medplum_unavailable"

        assertEquals(AnswerResult.SavedOnPhone, repository.answer(noonDose, DoseAnswer.TAKEN, null))
        assertEquals(Sending.WAITING, today().doses[1].sending)
    }

    @Test
    fun `a refused answer shows the reason and the dose can be answered again`() = runTest {
        prescribe()
        repository.refresh()
        api.answerError = 422 to "too_early"

        val result = repository.answer(noonDose, DoseAnswer.TAKEN, null)

        assertEquals(AnswerResult.Refused("Message for too_early."), result)
        val dose = today().doses[1]
        assertEquals(Sending.REFUSED, dose.sending)
        assertEquals(DoseStatus.DUE, dose.status)
        assertTrue(dose.canAnswer)
        // Refused answers are not sent again on their own.
        api.answerError = null
        assertTrue(repository.sendWaiting())
        assertTrue(api.sent.isEmpty())
    }

    @Test
    fun `an answer recorded already from elsewhere is replaced by the backend's`() = runTest {
        prescribe()
        repository.refresh()
        api.answerError = 409 to "already_answered"
        api.today =
            api.today.copy(
                doses = api.today.doses.map {
                    if (it.doseId ==
                        noonDose
                    ) {
                        it.copy(status = "skipped", answeredAt = "2026-12-13T13:01:00+05:30")
                    } else {
                        it
                    }
                },
            )

        val result = repository.answer(noonDose, DoseAnswer.TAKEN, null)

        assertTrue(result is AnswerResult.Refused)
        val dose = today().doses[1]
        assertEquals(DoseStatus.SKIPPED, dose.status)
        assertNull(dose.sending)
    }

    @Test
    fun `undo of an answer not sent yet needs no internet`() = runTest {
        prescribe()
        repository.refresh()
        api.offline = true
        repository.answer(noonDose, DoseAnswer.TAKEN, null)

        assertEquals(UndoResult.Done, repository.undo(noonDose))
        assertEquals(DoseStatus.DUE, today().doses[1].status)
        assertTrue(api.undone.isEmpty())
    }

    @Test
    fun `undo of a sent answer asks the backend`() = runTest {
        prescribe()
        repository.refresh()
        repository.answer(noonDose, DoseAnswer.TAKEN, null)

        assertEquals(UndoResult.Done, repository.undo(noonDose))
        assertEquals(listOf(noonDose), api.undone)
        assertEquals(DoseStatus.DUE, today().doses[1].status)

        repository.answer(noonDose, DoseAnswer.TAKEN, null)
        api.offline = true
        assertEquals(UndoResult.NoInternet, repository.undo(noonDose))
        api.offline = false
        api.undoError = 409 to "undo_not_allowed"
        assertEquals(UndoResult.NotAllowed("Message for undo_not_allowed."), repository.undo(noonDose))
    }

    @Test
    fun `a medicine with an unreadable time is left out, not shown wrongly`() = runTest {
        api.medicines =
            MedicinesResponse(
                "Asia/Kolkata",
                listOf(
                    MedicineResponse("bad", "Broken", times = listOf("25:99")),
                    MedicineResponse("ok", "Fine", times = listOf("20:00")),
                ),
            )

        repository.refresh()

        assertEquals(listOf("Fine"), today().medicines.map { it.name })
    }

    @Test
    fun `clear leaves nothing behind`() = runTest {
        prescribe()
        repository.refresh()
        api.offline = true
        repository.answer(noonDose, DoseAnswer.TAKEN, null)

        repository.clear()

        val snapshot = repository.snapshot.first()
        assertTrue(snapshot.medicines.isEmpty() && snapshot.answers.isEmpty() && snapshot.pending.isEmpty())
        assertNull(snapshot.zone)
    }

    @Test
    fun `answers from the check-in are only saved on the phone, and sent together`() = runTest {
        prescribe()
        repository.refresh()

        repository.saveOnPhone(noonDose, DoseAnswer.SKIPPED, SkipReason.RAN_OUT)
        assertTrue(api.sent.isEmpty())
        assertEquals(DoseStatus.SKIPPED, today().doses[1].status)

        assertTrue(repository.sendWaiting())
        assertEquals("ran_out", api.sent.single().skipReason)
    }

    @Test
    fun `an answer sent later says when it was given`() = runTest {
        api.offline = true
        repository.answer(noonDose, DoseAnswer.TAKEN, null)
        api.offline = false

        assertTrue(repositoryAt("2026-12-13T20:00:00Z").sendWaiting())

        assertEquals("2026-12-13T07:35:00Z", api.sent.single().answeredAt)
    }

    @Test
    fun `when the sign-in ends, only answers not sent yet stay, for three days`() = runTest {
        prescribe()
        repository.refresh()
        api.offline = true
        repository.answer(noonDose, DoseAnswer.TAKEN, null)

        repositoryAt("2026-12-16T07:35:00Z").clear(keepUnsent = true)
        val kept = repository.snapshot.first()
        assertEquals(setOf(noonDose), kept.pending.keys)
        assertTrue(kept.medicines.isEmpty() && kept.answers.isEmpty())
        assertNull(kept.zone)

        repositoryAt("2026-12-16T07:35:01Z").clear(keepUnsent = true)
        assertTrue(repository.snapshot.first().pending.isEmpty())
    }

    @Test
    fun `an old answer the backend refused does not stay for ever`() = runTest {
        prescribe()
        api.answerError = 422 to "answer_too_old"
        repository.answer(noonDose, DoseAnswer.TAKEN, null)

        repositoryAt("2026-12-16T07:35:00Z").refresh()
        assertEquals(1, dao.pendingState.value.size)
        repositoryAt("2026-12-16T08:00:00Z").refresh()
        assertTrue(dao.pendingState.value.isEmpty())
    }

    @Test
    fun `after sign-out nothing more is sent, and a late reply is not saved`() = runTest {
        api.offline = true
        repository.answer(noonDose, DoseAnswer.TAKEN, null)
        repository.answer("mr-1_202612131430", DoseAnswer.TAKEN, null)
        api.offline = false
        api.whileAnswering = { repository.clear() }

        assertFalse(repository.sendWaiting())

        assertEquals(1, api.sent.size)
        assertTrue(dao.answersState.value.isEmpty() && dao.pendingState.value.isEmpty())
    }

    @Test
    fun `a list that arrives after sign-out is not saved`() = runTest {
        prescribe()
        api.whileListing = { repository.clear() }

        repository.refresh()

        assertTrue(dao.medicinesState.value.isEmpty() && dao.answersState.value.isEmpty())
    }

    @Test
    fun `a sign-out between two answers stops the sending`() = runTest {
        api.offline = true
        repository.answer(noonDose, DoseAnswer.TAKEN, null)
        repository.answer("mr-1_202612131430", DoseAnswer.TAKEN, null)
        api.offline = false
        lateinit var signingOut: MedicineRepository
        val closing =
            object : MedicineDao by dao {
                override suspend fun upsertAnswers(answers: List<AnswerEntity>) {
                    dao.upsertAnswers(answers)
                    signingOut.clear()
                }
            }
        signingOut = DefaultMedicineRepository(api, closing, Clock.fixed(now, ZoneOffset.UTC))

        assertFalse(signingOut.sendWaiting())

        assertEquals(1, api.sent.size)
    }
}
