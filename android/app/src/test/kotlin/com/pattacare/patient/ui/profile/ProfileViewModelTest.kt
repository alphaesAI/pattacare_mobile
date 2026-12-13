package com.pattacare.patient.ui.profile

import com.pattacare.patient.core.data.ServerRepository
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.ServerStatus
import com.pattacare.patient.core.model.SessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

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

    private val session = FakeSession()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `shows checking, then the answer`() = runTest(dispatcher) {
        val viewModel = ProfileViewModel(FakeServer(ServerStatus.Online("0.1.0")), session)

        assertEquals(ConnectionState.Checking, viewModel.connection.value)
        advanceUntilIdle()
        assertEquals(ConnectionState.Known(ServerStatus.Online("0.1.0")), viewModel.connection.value)
    }

    @Test
    fun `try again checks once more`() = runTest(dispatcher) {
        val server = FakeServer(ServerStatus.Offline)
        val viewModel = ProfileViewModel(server, session)
        advanceUntilIdle()
        server.answer = ServerStatus.Online("0.1.0")

        viewModel.check()
        advanceUntilIdle()

        assertEquals(2, server.calls)
        assertEquals(ConnectionState.Known(ServerStatus.Online("0.1.0")), viewModel.connection.value)
    }

    @Test
    fun `opening the profile loads the patient, and sign out reaches the session`() = runTest(dispatcher) {
        val viewModel = ProfileViewModel(FakeServer(ServerStatus.Online("0.1.0")), session)
        advanceUntilIdle()

        assertEquals("Test Patient", viewModel.patient.value?.name)
        viewModel.signOut()
        assertEquals(true, session.signedOut)
    }
}
