package com.pattacare.patient.ui.profile

import com.pattacare.patient.core.data.ServerRepository
import com.pattacare.patient.core.model.ServerStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `shows checking, then the answer`() = runTest(dispatcher) {
        val viewModel = ProfileViewModel(FakeServer(ServerStatus.Online("0.1.0")))

        assertEquals(ConnectionState.Checking, viewModel.connection.value)
        advanceUntilIdle()
        assertEquals(ConnectionState.Known(ServerStatus.Online("0.1.0")), viewModel.connection.value)
    }

    @Test
    fun `try again checks once more`() = runTest(dispatcher) {
        val server = FakeServer(ServerStatus.Offline)
        val viewModel = ProfileViewModel(server)
        advanceUntilIdle()
        server.answer = ServerStatus.Online("0.1.0")

        viewModel.check()
        advanceUntilIdle()

        assertEquals(2, server.calls)
        assertEquals(ConnectionState.Known(ServerStatus.Online("0.1.0")), viewModel.connection.value)
    }
}
