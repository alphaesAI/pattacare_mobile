package com.pattacare.patient.core.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.Reading
import com.pattacare.patient.core.model.ReadingSource
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SignInResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Instant
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ReminderCoordinatorTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val clock = TestClock(Instant.parse("2026-12-13T12:00:00+05:30"))
    private val repository = FakeMedicineRepository(snapshot(medicine("mr-1", "Amoxicillin 500 mg", "13:00")), clock)
    private val readings = FakeReadingRepository()
    private val checkIn = FakeCheckInRepository()
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))

    private class FakeSession(initial: SessionState) : SessionRepository {
        override val state = MutableStateFlow(initial)
        override val patient = MutableStateFlow<Patient?>(null)

        override suspend fun signIn(hospitalNumber: String, password: String) =
            SignInResult.Failure(com.pattacare.patient.core.model.SignInProblem.ServiceProblem)

        override suspend fun activate(hospitalNumber: String, code: String, password: String) =
            signIn(hospitalNumber, password)

        override fun enterApp() = Unit

        override fun signOut() {
            state.value = SessionState.SignedOut()
        }

        override suspend fun rememberedHospitalNumber(): String? = null

        override suspend fun forgetHospitalNumber() = Unit

        override suspend fun refreshPatient() = Unit
    }

    private val waitingReading =
        Reading(
            "c1",
            ReadingType.WEIGHT,
            ReadingValues(70.0),
            clock.now,
            ReadingSource.MANUAL,
            outOfRange = false,
            deleteUntil = null,
            sending = Sending.WAITING,
        )

    private fun sendingReadings() =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork("send_readings").get().map { it.state }

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun `signed in sets the reminders, and sign-out removes everything`() = runTest {
        val session = FakeSession(SessionState.Loading)
        val reminders = Reminders(context, repository, clock)
        val checkInReminders = CheckInReminders(context, checkIn, repository, reminders, clock)
        val coordinator =
            ReminderCoordinator(
                session,
                repository,
                readings,
                checkIn,
                reminders,
                checkInReminders,
                BackgroundWork(context),
                backgroundScope.plus(UnconfinedTestDispatcher(testScheduler)),
            )
        coordinator.start()

        // While the app is still reading the saved sign-in, nothing is cleared.
        assertFalse(repository.cleared)
        assertFalse(readings.cleared)
        assertFalse(checkIn.cleared)

        session.state.value = SessionState.SignedIn
        assertNotNull(alarms.peekNextScheduledAlarm())
        // The next dose, and the next check-in reminder.
        assertEquals(2, alarms.scheduledAlarms.size)
        checkInReminders.setTime(LocalTime.of(8, 0))

        assertTrue(sendingReadings().isEmpty())
        readings.snapshot.value = ReadingsSnapshot(listOf(waitingReading))
        assertEquals(listOf(WorkInfo.State.ENQUEUED), sendingReadings())

        session.signOut()
        assertEquals(listOf(WorkInfo.State.CANCELLED), sendingReadings())
        assertTrue(readings.cleared)
        assertTrue(checkIn.cleared)
        assertTrue(repository.cleared)
        assertNull(alarms.peekNextScheduledAlarm())
        // The next patient on this phone starts with the usual time.
        assertEquals(CheckInReminder(), checkInReminders.choice.value)
    }
}
