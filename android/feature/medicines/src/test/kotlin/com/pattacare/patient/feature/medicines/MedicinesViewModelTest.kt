package com.pattacare.patient.feature.medicines

import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.ui.DoseMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class MedicinesViewModelTest {
    private val repository = FakeRepository()
    private val settings = FakeSettings()
    private val clock = Clock.fixed(Instant.parse("2026-12-13T13:05:00+05:30"), ZoneOffset.UTC)
    private val dose = "mr-1_202612130730"

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    /** A view model whose state is watched, as the screen does. */
    private fun TestScope.viewModel(): MedicinesViewModel {
        val vm = MedicinesViewModel(repository, settings, clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    @Test
    fun `reminders are asked for first, then shown as off after a no`() = runTest {
        val vm = viewModel()
        assertEquals(ReminderPrompt.ASK, vm.state.value.prompt)

        vm.remindersAnswered()

        assertEquals(ReminderPrompt.OFF, vm.state.value.prompt)
    }

    @Test
    fun `with notifications on, exact times are asked for once`() = runTest {
        settings.notify = true
        val vm = viewModel()
        assertEquals(ReminderPrompt.EXACT, vm.state.value.prompt)

        vm.exactTimesAnswered()

        assertEquals(ReminderPrompt.NONE, vm.state.value.prompt)
    }

    @Test
    fun `nothing is asked when everything is allowed`() = runTest {
        settings.notify = true
        settings.onTime = true

        assertEquals(ReminderPrompt.NONE, viewModel().state.value.prompt)
    }

    @Test
    fun `today's doses are worked out from what is saved`() = runTest {
        val vm = viewModel()

        val today = vm.state.value.today!!
        assertEquals(listOf(dose), today.doses.map { it.id })
    }

    @Test
    fun `taken is sent and confirmed with Undo`() = runTest {
        val vm = viewModel()

        vm.taken(dose)

        assertEquals(Triple(dose, DoseAnswer.TAKEN, null), repository.answers.single())
        assertEquals(DoseMessage.Answered(dose, DoseAnswer.TAKEN, savedOnPhone = false), vm.messages.first())
    }

    @Test
    fun `without internet the message says it was saved on the phone`() = runTest {
        repository.answerResult = AnswerResult.SavedOnPhone
        val vm = viewModel()

        vm.taken(dose)

        assertEquals(DoseMessage.Answered(dose, DoseAnswer.TAKEN, savedOnPhone = true), vm.messages.first())
    }

    @Test
    fun `skip opens the sheet, and the chosen reason is sent`() = runTest {
        val vm = viewModel()

        vm.askSkip(dose)
        assertEquals(dose, vm.state.value.skipping)
        vm.skip(dose, SkipReason.RAN_OUT)

        assertNull(vm.state.value.skipping)
        assertEquals(Triple(dose, DoseAnswer.SKIPPED, SkipReason.RAN_OUT), repository.answers.single())
    }

    @Test
    fun `a refused answer shows the backend's message`() = runTest {
        repository.answerResult = AnswerResult.Refused("This dose can be recorded from 11:00.")
        val vm = viewModel()

        vm.taken(dose)

        assertEquals(DoseMessage.Refused("This dose can be recorded from 11:00."), vm.messages.first())
    }

    @Test
    fun `undo says when it needs internet`() = runTest {
        repository.undoResult = UndoResult.NoInternet
        val vm = viewModel()

        vm.undo(dose)

        assertEquals(DoseMessage.UndoNeedsInternet, vm.messages.first())
    }

    @Test
    fun `a failed refresh keeps the saved list and shows why`() = runTest {
        repository.refreshResult = RefreshResult.NO_INTERNET
        val vm = viewModel()

        assertTrue(vm.state.value.offline)
        vm.refresh()
        assertTrue(vm.state.value.offline)
    }
}
