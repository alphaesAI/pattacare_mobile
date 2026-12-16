package com.pattacare.patient.ui.profile

import com.pattacare.patient.core.data.ServerRepository
import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.PhotoSharing
import com.pattacare.patient.core.data.checkin.SendPhotoResult
import com.pattacare.patient.core.data.checkin.WoundPhotos
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.data.session.DefaultPhoneData
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.Reading
import com.pattacare.patient.core.model.ReadingSource
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.ServerStatus
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.reminders.CheckInReminder
import com.pattacare.patient.core.reminders.CheckInReminderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private class FakeServer(var answer: ServerStatus) : ServerRepository {
        var calls = 0

        override suspend fun status(): ServerStatus {
            calls++
            return answer
        }
    }

    private class FakeSession : SessionRepository {
        override val state = MutableStateFlow<SessionState>(SessionState.SignedIn)
        override val patient = MutableStateFlow<Patient?>(null)
        var signedOut = false
        var refreshed = 0

        override suspend fun signIn(hospitalNumber: String, password: String) = error("not used")

        override suspend fun activate(hospitalNumber: String, code: String, password: String) = error("not used")

        override fun enterApp() = Unit

        override fun signOut() {
            signedOut = true
        }

        override suspend fun rememberedHospitalNumber(): String? = null

        override suspend fun forgetHospitalNumber() = Unit

        override suspend fun refreshPatient() {
            refreshed++
            patient.value = Patient("p1", "Test Patient", "TEST-0001")
        }
    }

    private class FakeMedicines : MedicineRepository {
        override val snapshot = MutableStateFlow(MedicinesSnapshot(null, null, emptyList(), emptyMap(), emptyMap()))

        override suspend fun refresh() = error("not used")

        override suspend fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?) = error("not used")

        override suspend fun saveOnPhone(doseId: String, answer: DoseAnswer, reason: SkipReason?) = error("not used")

        override suspend fun undo(doseId: String) = error("not used")

        override suspend fun sendWaiting() = error("not used")

        override suspend fun clear(keepUnsent: Boolean) = Unit
    }

    private class FakeReadings : ReadingRepository {
        override val snapshot = MutableStateFlow(ReadingsSnapshot())

        override suspend fun refresh() = error("not used")

        override suspend fun save(type: ReadingType, values: ReadingValues, measuredAt: Instant) = error("not used")

        override suspend fun delete(id: String) = error("not used")

        override suspend fun sendWaiting() = error("not used")

        override suspend fun clear(keepUnsent: Boolean) = Unit
    }

    private class FakeCheckInRepository : CheckInRepository {
        override val unsent = MutableStateFlow(false)
        override val onPhone = MutableStateFlow<CheckInToday?>(null)

        override suspend fun today() = error("not used")

        override suspend fun answer(question: CheckInStep.Question, answer: CheckInAnswer) = error("not used")

        override suspend fun send() = error("not used")

        override suspend fun clear(keepUnsent: Boolean) = Unit
    }

    /** The wound photo and the patient's choice, in memory. */
    private class FakeWoundPhotos(agreedAt: Instant? = null) : WoundPhotos {
        override val sharing = MutableStateFlow(PhotoSharing(agreedAt))
        var saved: ByteArray? = null
        var oldDeleted = 0
        var forgotten = false

        override suspend fun agree() = sharing.update { PhotoSharing(Instant.EPOCH) }

        override suspend fun setSharing(on: Boolean) = sharing.update { it.copy(on = on) }

        override suspend fun photo() = saved

        override suspend fun keep(jpeg: ByteArray) {
            saved = jpeg
        }

        override suspend fun delete() {
            saved = null
        }

        override suspend fun send(onProgress: (Float) -> Unit): SendPhotoResult = error("not used")

        override suspend fun deleteOld() {
            oldDeleted++
        }

        override suspend fun untilMidnight(): Duration = Duration.ofHours(3)

        override suspend fun forget() {
            forgotten = true
        }
    }

    /** The reminder settings in memory. [notify]: the phone allows notifications. */
    private class FakeReminders(var notify: Boolean = false) : CheckInReminderSettings {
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

    private val session = FakeSession()
    private val reminders = FakeReminders()
    private val checkIn = FakeCheckInRepository()
    private val medicines = FakeMedicines()
    private val readings = FakeReadings()
    private val photos = FakeWoundPhotos(Instant.parse("2026-12-16T04:30:00Z"))

    private fun answer(sending: Sending) =
        PendingAnswer(RecordedAnswer(DoseAnswer.TAKEN, Instant.EPOCH, null), sending, null)

    private fun reading(sending: Sending?) = Reading(
        "r1",
        ReadingType.WEIGHT,
        ReadingValues(70.0),
        Instant.EPOCH,
        ReadingSource.MANUAL,
        outOfRange = false,
        deleteUntil = null,
        sending = sending,
    )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `shows checking, then the answer`() = runTest(dispatcher) {
        val viewModel =
            ProfileViewModel(
                FakeServer(ServerStatus.Online("0.1.0")),
                session,
                DefaultPhoneData(medicines, readings, checkIn, photos),
                reminders,
                photos,
            )

        assertEquals(ConnectionState.Checking, viewModel.connection.value)
        advanceUntilIdle()
        assertEquals(ConnectionState.Known(ServerStatus.Online("0.1.0")), viewModel.connection.value)
    }

    @Test
    fun `the reminder can be changed, and the phone's setting is looked at again`() = runTest(dispatcher) {
        val viewModel =
            ProfileViewModel(
                FakeServer(ServerStatus.Offline),
                session,
                DefaultPhoneData(medicines, readings, checkIn, photos),
                reminders,
                photos,
            )
        assertEquals(true, viewModel.remindersBlocked.value)

        reminders.notify = true
        viewModel.checkReminders()
        viewModel.setReminderTime(LocalTime.of(8, 0))
        viewModel.setReminder(false)
        advanceUntilIdle()

        assertEquals(false, viewModel.remindersBlocked.value)
        assertEquals(CheckInReminder(on = false, time = LocalTime.of(8, 0)), viewModel.reminder.value)
    }

    @Test
    fun `sharing wound photos can be turned off`() = runTest(dispatcher) {
        val viewModel =
            ProfileViewModel(
                FakeServer(ServerStatus.Offline),
                session,
                DefaultPhoneData(medicines, readings, checkIn, photos),
                reminders,
                photos,
            )
        advanceUntilIdle()
        assertEquals(true, viewModel.photoSharing.value.agreed)

        viewModel.setPhotoSharing(false)
        advanceUntilIdle()

        assertEquals(false, viewModel.photoSharing.value.agreed)
    }

    @Test
    fun `try again checks once more`() = runTest(dispatcher) {
        val server = FakeServer(ServerStatus.Offline)
        val viewModel =
            ProfileViewModel(server, session, DefaultPhoneData(medicines, readings, checkIn, photos), reminders, photos)
        advanceUntilIdle()
        server.answer = ServerStatus.Online("0.1.0")

        viewModel.check()
        advanceUntilIdle()

        assertEquals(2, server.calls)
        assertEquals(ConnectionState.Known(ServerStatus.Online("0.1.0")), viewModel.connection.value)
    }

    @Test
    fun `opening the profile loads the patient, and sign out reaches the session`() = runTest(dispatcher) {
        val viewModel =
            ProfileViewModel(
                FakeServer(ServerStatus.Online("0.1.0")),
                session,
                DefaultPhoneData(medicines, readings, checkIn, photos),
                reminders,
                photos,
            )
        advanceUntilIdle()

        assertEquals("Test Patient", viewModel.patient.value?.name)
        viewModel.signOut()
        assertEquals(true, session.signedOut)
    }

    @Test
    fun `only a waiting answer, reading or check-in counts as not sent`() = runTest(dispatcher) {
        val viewModel =
            ProfileViewModel(
                FakeServer(ServerStatus.Offline),
                session,
                DefaultPhoneData(medicines, readings, checkIn, photos),
                reminders,
                photos,
            )
        advanceUntilIdle()
        assertEquals(false, viewModel.unsent.value)

        // Saved, or refused by the backend: signing out loses nothing that could still be sent.
        readings.snapshot.value = ReadingsSnapshot(listOf(reading(null), reading(Sending.REFUSED)))
        medicines.snapshot.update { it.copy(pending = mapOf("d1" to answer(Sending.REFUSED))) }
        advanceUntilIdle()
        assertEquals(false, viewModel.unsent.value)

        readings.snapshot.value = ReadingsSnapshot(listOf(reading(Sending.WAITING)))
        advanceUntilIdle()
        assertEquals(true, viewModel.unsent.value)

        readings.snapshot.value = ReadingsSnapshot()
        medicines.snapshot.update { it.copy(pending = mapOf("d1" to answer(Sending.WAITING))) }
        advanceUntilIdle()
        assertEquals(true, viewModel.unsent.value)

        medicines.snapshot.update { it.copy(pending = emptyMap()) }
        advanceUntilIdle()
        assertEquals(false, viewModel.unsent.value)
        checkIn.unsent.value = true
        advanceUntilIdle()
        assertEquals(true, viewModel.unsent.value)
    }
}
