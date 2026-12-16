package com.pattacare.patient.core.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.data.session.DefaultPhoneData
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
import java.time.Duration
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
    private val photos = FakeWoundPhotos()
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
                DefaultPhoneData(repository, readings, checkIn, photos),
                photos,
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
        // The next patient is asked again whether they want to share photos.
        assertTrue(photos.forgotten)
        assertNull(alarms.peekNextScheduledAlarm())
        // The next patient on this phone starts with the usual time.
        assertEquals(CheckInReminder(), checkInReminders.choice.value)
    }

    private fun removingOld() =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork("remove_old_unsent").get().map { it.state }

    @Test
    fun `when the sign-in ends by itself, what is not sent stays until the next sign-in`() = runTest {
        val session = FakeSession(SessionState.SignedIn)
        val reminders = Reminders(context, repository, clock)
        ReminderCoordinator(
            session,
            repository,
            readings,
            DefaultPhoneData(repository, readings, checkIn, photos),
            photos,
            reminders,
            CheckInReminders(context, checkIn, repository, reminders, clock),
            BackgroundWork(context),
            backgroundScope.plus(UnconfinedTestDispatcher(testScheduler)),
        ).start()
        assertNotNull(alarms.peekNextScheduledAlarm())

        // A background refresh is just updating the reminders.
        repository.beforeClearing = { reminders.update() }

        session.state.value = SessionState.SignedOut(expired = true)

        assertTrue(repository.keptUnsent && readings.keptUnsent && checkIn.keptUnsent)
        assertFalse(repository.cleared || readings.cleared || checkIn.cleared)
        // The reminders show the names of medicines: they stop.
        assertNull(alarms.peekNextScheduledAlarm())
        assertEquals(listOf(WorkInfo.State.ENQUEUED), removingOld())
        // It is the same patient's agreement, and their photo still goes at midnight.
        assertFalse(photos.forgotten)
        val cleanUp = WorkManager.getInstance(context).getWorkInfosForUniqueWork("delete_old_photos").get().single()
        assertEquals(WorkInfo.State.ENQUEUED, cleanUp.state)
        assertEquals(Duration.ofMinutes(181).toMillis(), cleanUp.initialDelayMillis)

        session.state.value = SessionState.SignedIn
        assertEquals(listOf(WorkInfo.State.CANCELLED), removingOld())
    }

    @Test
    fun `an old photo is deleted at night, also when the app is closed`() = runTest {
        val factory =
            object : WorkerFactory() {
                override fun createWorker(appContext: Context, name: String, params: WorkerParameters) =
                    DeleteOldPhotoWorker(appContext, params, photos)
            }
        TestListenableWorkerBuilder<DeleteOldPhotoWorker>(context).setWorkerFactory(factory).build().doWork()

        assertEquals(1, photos.oldDeleted)
    }

    @Test
    fun `old unsent things are only removed while signed out`() = runTest {
        val session = FakeSession(SessionState.SignedIn)
        val factory =
            object : WorkerFactory() {
                override fun createWorker(appContext: Context, name: String, params: WorkerParameters) =
                    RemoveOldUnsentWorker(
                        appContext,
                        params,
                        session,
                        DefaultPhoneData(repository, readings, checkIn, photos),
                    )
            }
        val worker = TestListenableWorkerBuilder<RemoveOldUnsentWorker>(context).setWorkerFactory(factory).build()

        worker.doWork()
        assertFalse(readings.keptUnsent)

        session.state.value = SessionState.SignedOut(expired = true)
        worker.doWork()
        assertTrue(readings.keptUnsent)
        assertFalse(readings.cleared)
    }
}
