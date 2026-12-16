package com.pattacare.patient.feature.checkin

import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.PhotoSharing
import com.pattacare.patient.core.data.checkin.SavedCheckIn
import com.pattacare.patient.core.data.checkin.SendCheckInResult
import com.pattacare.patient.core.data.checkin.SendPhotoResult
import com.pattacare.patient.core.data.checkin.WoundPhotos
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.AnswerChoice
import com.pattacare.patient.core.model.AnswerUnit
import com.pattacare.patient.core.model.AskWhen
import com.pattacare.patient.core.model.BodyPlaces
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInForm
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Medicine
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.reminders.CheckInReminder
import com.pattacare.patient.core.reminders.CheckInReminderSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

/** 13:05 on Tuesday 15 December 2026 in Kolkata. */
val NOW: Instant = Instant.parse("2026-12-15T13:05:00+05:30")

val CELSIUS = AnswerUnit("Cel", "°C", BigDecimal(30), BigDecimal(45), 1)
val FAHRENHEIT = AnswerUnit("[degF]", "°F", BigDecimal(86), BigDecimal(113), 1)

val PAIN = CheckInStep.PainScale("PAIN", "What is your pain level from 0 to 10?", "Pain", true)
val FEVER = CheckInStep.YesNo("FEVER", "Do you have a fever or feel feverish?", "Fever", true)
val CHILLS = CheckInStep.YesNo("CHILLS", "Do you have chills?", "Chills", true)
val DRAIN =
    CheckInStep.Choices(
        "DRAIN",
        "What colour is the fluid in your drain?",
        "Drain fluid",
        false,
        listOf(
            AnswerChoice("serous", "Clear"),
            AnswerChoice("serosanguinous", "Pink"),
            AnswerChoice("cloudy_brown", "Cloudy or brown"),
            AnswerChoice("bilious", "Green"),
        ),
        drain = true,
    )
val TEMPERATURE =
    CheckInStep.Measurement(
        "TEMPERATURE",
        "What is your temperature today?",
        "Temperature",
        false,
        listOf(CELSIUS, FAHRENHEIT),
    )
val PULSE =
    CheckInStep.Measurement(
        "PULSE",
        "What is your resting pulse?",
        "Pulse",
        false,
        listOf(AnswerUnit("/min", "beats per minute", BigDecimal(20), BigDecimal(250), 0)),
    )
val WORDS = CheckInStep.ShortText("WORDS", "Anything else you want to tell us?", "Anything else", false, 300)

val PLACES =
    CheckInStep.PainMap(
        "PLACES",
        "Where does it hurt?",
        "Where it hurts",
        true,
        AskWhen.PainAbove("PAIN", 0),
        BodyPlaces.ALL.map { AnswerChoice(it, "Place $it") },
    )
val WOUND = CheckInStep.YesNo("WOUND", "Is your wound red or open?", "Wound problem", true)
val PHOTO =
    CheckInStep.WoundPhoto(
        "PHOTO",
        "Please take a clear photo of your wound",
        "Wound photo",
        false,
        AskWhen.Answered("WOUND", true),
    )

/** With the two questions that depend on an answer. */
val PICTURE_STEPS = listOf(PAIN, PLACES, FEVER, WOUND, PHOTO)

val STEPS = listOf(PAIN, FEVER, CHILLS, DRAIN, TEMPERATURE, PULSE, WORDS, CheckInStep.Medicines)

fun checkIn(steps: List<CheckInStep> = STEPS, answers: Map<String, CheckInAnswer> = emptyMap(), surgeryDay: Int? = 6) =
    SavedCheckIn(LocalDate.of(2026, 12, 15), CheckInForm("c1", steps), answers, surgeryDay)

class FakeRepository : CheckInRepository {
    override val unsent = MutableStateFlow(false)
    override val onPhone = MutableStateFlow<CheckInToday?>(null)
    var today: CheckInToday = CheckInToday.Ready(checkIn())
    var result: SendCheckInResult = SendCheckInResult.Received("Your answers reached your care team.")
    var midnightPassed = false
    val answers = mutableListOf<Pair<String, CheckInAnswer>>()
    var loads = 0

    override suspend fun today(): CheckInToday {
        loads++
        return today
    }

    override suspend fun answer(question: CheckInStep.Question, answer: CheckInAnswer): SavedCheckIn? {
        require(question.accepts(answer))
        if (midnightPassed) return null
        answers += question.id to answer
        return checkIn(answers = answers.toMap()).also { today = CheckInToday.Ready(it) }
    }

    override suspend fun send() = result

    override suspend fun clear(keepUnsent: Boolean) = Unit
}

/** The wound photo and the patient's choice, in memory. */
class FakeWoundPhotos : WoundPhotos {
    override val sharing = MutableStateFlow(PhotoSharing(NOW))
    var saved: ByteArray? = null
    var full = false
    var result: SendPhotoResult = SendPhotoResult.Received
    var gate: CompletableDeferred<Unit>? = null
    var sends = 0

    override suspend fun agree() = sharing.update { PhotoSharing(NOW) }

    override suspend fun setSharing(on: Boolean) = sharing.update { it.copy(on = on) }

    override suspend fun photo() = saved

    override suspend fun keep(jpeg: ByteArray) {
        if (full) throw IOException("no space left")
        saved = jpeg
    }

    override suspend fun delete() {
        saved = null
    }

    override suspend fun send(onProgress: (Float) -> Unit): SendPhotoResult {
        sends++
        onProgress(0.5f)
        gate?.await()
        return result
    }

    override suspend fun deleteOld() = error("not used")

    override suspend fun untilMidnight() = error("not used")

    override suspend fun forget() = error("not used")
}

class FakeMedicines : MedicineRepository {
    override val snapshot =
        MutableStateFlow(
            MedicinesSnapshot(
                KOLKATA,
                null,
                listOf(
                    Medicine(
                        "mr-1",
                        "Amoxicillin 500 mg",
                        "1 capsule",
                        null,
                        false,
                        listOf("08:00", "13:00", "20:00").map(LocalTime::parse),
                        true,
                        null,
                        null,
                    ),
                ),
                emptyMap(),
                emptyMap(),
            ),
        )
    val saved = mutableListOf<Triple<String, DoseAnswer, SkipReason?>>()
    var sends = 0

    override suspend fun saveOnPhone(doseId: String, answer: DoseAnswer, reason: SkipReason?) {
        saved += Triple(doseId, answer, reason)
        val pending = PendingAnswer(RecordedAnswer(answer, NOW, reason), Sending.WAITING, null)
        snapshot.update { it.copy(pending = it.pending + (doseId to pending)) }
    }

    override suspend fun sendWaiting(): Boolean {
        sends++
        return true
    }

    /** What the hospital has prescribed meanwhile. */
    var atHospital: List<Medicine>? = null
    var slow = false

    override suspend fun refresh(): RefreshResult {
        if (slow) awaitCancellation()
        atHospital?.let { new -> snapshot.update { it.copy(medicines = new) } }
        return RefreshResult.DONE
    }

    override suspend fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?) = error("not used")

    override suspend fun undo(doseId: String) = error("not used")

    override suspend fun clear(keepUnsent: Boolean) = Unit
}

/** The reminder settings in memory. [notify]: the phone allows notifications. */
class FakeReminders(var notify: Boolean = false) : CheckInReminderSettings {
    override val choice = MutableStateFlow(CheckInReminder())
    private var asked = false

    override fun canNotify() = notify

    override suspend fun setOn(on: Boolean) = choice.update { it.copy(on = on) }

    override suspend fun setTime(time: LocalTime) = choice.update { it.copy(time = time) }

    override fun asked() = asked

    override fun markAsked() {
        asked = true
    }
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

    var offline = false

    override suspend fun refreshPatient() {
        if (!offline) patient.value = Patient("p1", "Asha Test", "TEST-0001")
    }
}
