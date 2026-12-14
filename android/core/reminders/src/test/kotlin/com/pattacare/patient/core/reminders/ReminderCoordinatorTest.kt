package com.pattacare.patient.core.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SignInResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ReminderCoordinatorTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val clock = TestClock(Instant.parse("2026-12-13T12:00:00+05:30"))
    private val repository = FakeMedicineRepository(snapshot(medicine("mr-1", "Amoxicillin 500 mg", "13:00")), clock)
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

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun `signed in sets the reminders, and sign-out removes everything`() = runTest {
        val session = FakeSession(SessionState.Loading)
        val coordinator =
            ReminderCoordinator(
                session,
                repository,
                Reminders(context, repository, clock),
                BackgroundWork(context),
                backgroundScope.plus(UnconfinedTestDispatcher(testScheduler)),
            )
        coordinator.start()

        // While the app is still reading the saved sign-in, nothing is cleared.
        assertFalse(repository.cleared)

        session.state.value = SessionState.SignedIn
        assertNotNull(alarms.peekNextScheduledAlarm())

        session.signOut()
        assertTrue(repository.cleared)
        assertNull(alarms.peekNextScheduledAlarm())
    }
}
