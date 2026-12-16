package com.pattacare.patient.feature.today

import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.SavedCheckIn
import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInForm
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.DoseRules
import com.pattacare.patient.core.model.Medicine
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.Reading
import com.pattacare.patient.core.model.ReadingSource
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SkipReason
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

fun at(time: String, day: String = "2026-12-15"): Instant = Instant.parse("${day}T$time:00+05:30")

class TestClock(var now: Instant) : Clock() {
    override fun instant() = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId?): Clock = this
}

fun medicine(id: String, name: String, vararg times: String) =
    Medicine(id, name, "1 capsule", null, times.isEmpty(), times.map(LocalTime::parse), true, null, null)

val AMOXICILLIN = medicine("mr-1", "Amoxicillin 500 mg", "08:00", "20:00")
val PARACETAMOL = medicine("mr-2", "Paracetamol 650 mg", "13:00")

fun taken(medicine: Medicine, time: String) =
    DoseRules.doseId(medicine.id, at(time)) to RecordedAnswer(DoseAnswer.TAKEN, at(time), null)

fun snapshot(
    vararg medicines: Medicine,
    answers: Map<String, RecordedAnswer> = emptyMap(),
    pending: Map<String, PendingAnswer> = emptyMap(),
    refreshedAt: Instant? = at("07:00"),
) = MedicinesSnapshot(KOLKATA, refreshedAt, medicines.toList(), answers, pending)

private fun question(id: String) = CheckInStep.YesNo(id, "$id?", id, true)

fun ready(answered: Int = 0, surgeryDay: Int? = 6) = CheckInToday.Ready(
    SavedCheckIn(
        LocalDate.of(2026, 12, 15),
        CheckInForm("c1", listOf(question("a"), question("b"), question("c"), CheckInStep.Medicines)),
        listOf("a", "b", "c").take(answered).associateWith { CheckInAnswer.YesNo(false) },
        surgeryDay,
    ),
)

fun reading(type: ReadingType, main: Double, bottom: Double? = null, sending: Sending? = null) =
    Reading("$type", type, ReadingValues(main, bottom), at("07:10"), ReadingSource.MANUAL, true, null, sending)

val READINGS =
    ReadingsSnapshot(
        listOf(reading(ReadingType.BLOOD_PRESSURE, 165.0, 95.0), reading(ReadingType.WEIGHT, 70.5)),
        null,
        at("07:00"),
    )

class FakeMedicines : MedicineRepository {
    override val snapshot = MutableStateFlow(snapshot(AMOXICILLIN, PARACETAMOL))
    var refreshResult = RefreshResult.DONE
    var answerResult: AnswerResult = AnswerResult.Sent
    var undoResult: UndoResult = UndoResult.Done
    var refreshes = 0
    val answers = mutableListOf<Triple<String, DoseAnswer, SkipReason?>>()

    override suspend fun refresh(): RefreshResult {
        refreshes++
        return refreshResult
    }

    override suspend fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?): AnswerResult {
        answers += Triple(doseId, answer, reason)
        snapshot.update { it.copy(answers = it.answers + (doseId to RecordedAnswer(answer, at("08:10"), reason))) }
        return answerResult
    }

    override suspend fun saveOnPhone(doseId: String, answer: DoseAnswer, reason: SkipReason?) = error("not used")

    override suspend fun undo(doseId: String) = undoResult

    override suspend fun sendWaiting() = true

    override suspend fun clear(keepUnsent: Boolean) = Unit
}

class FakeReadings : ReadingRepository {
    override val snapshot = MutableStateFlow(READINGS)
    var refreshResult = RefreshResult.DONE

    override suspend fun refresh() = refreshResult

    override suspend fun save(type: ReadingType, values: ReadingValues, measuredAt: Instant) = error("not used")

    override suspend fun delete(id: String) = error("not used")

    override suspend fun sendWaiting() = true

    override suspend fun clear(keepUnsent: Boolean) = Unit
}

class FakeCheckIns : CheckInRepository {
    override val unsent = MutableStateFlow(false)
    override val onPhone = MutableStateFlow<CheckInToday?>(null)
    var today: CheckInToday = ready()
    var loads = 0
    var slow = false

    override suspend fun today(): CheckInToday {
        loads++
        if (slow) awaitCancellation()
        // Like the real one: questions and "done" are saved on the phone, the rest is not.
        onPhone.value = today.takeIf { it is CheckInToday.Ready || it is CheckInToday.Done }
        return today
    }

    override suspend fun answer(question: CheckInStep.Question, answer: CheckInAnswer) = error("not used")

    override suspend fun send() = error("not used")

    override suspend fun clear(keepUnsent: Boolean) = Unit
}

class FakeSession : SessionRepository {
    override val state = MutableStateFlow<SessionState>(SessionState.SignedIn)
    override val patient = MutableStateFlow<Patient?>(null)

    override suspend fun signIn(hospitalNumber: String, password: String) = error("not used")

    override suspend fun activate(hospitalNumber: String, code: String, password: String) = error("not used")

    override fun enterApp() = Unit

    override fun signOut() = Unit

    override suspend fun rememberedHospitalNumber(): String? = null

    override suspend fun forgetHospitalNumber() = Unit

    override suspend fun refreshPatient() {
        patient.value = Patient("p1", "Asha Test", "TEST-0001")
    }
}
