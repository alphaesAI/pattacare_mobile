package com.pattacare.patient.feature.today

import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.DoseRules
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.ui.DoseMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    private val medicines = FakeMedicines()
    private val readings = FakeReadings()
    private val checkIns = FakeCheckIns()
    private val clock = TestClock(at("08:05"))
    private val dose = DoseRules.doseId("mr-1", at("08:00"))

    @After
    fun reset() = Dispatchers.resetMain()

    private fun test(body: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher()) {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        body()
    }

    /** With its state on a screen, as in the app. */
    private fun TestScope.viewModel(): TodayViewModel {
        val vm = TodayViewModel(medicines, readings, checkIns, FakeSession(), clock)
        backgroundScope.launch { vm.state.collect {} }
        vm.refresh()
        return vm
    }

    private val TodayViewModel.now get() = state.value

    @Test
    fun `opening the tab brings everything together`() = test {
        val vm = viewModel()

        assertEquals("Asha", vm.now.firstName)
        assertEquals(3, vm.now.medicines?.doses?.size)
        assertEquals(2, vm.now.readings?.readings?.size)
        assertEquals(ready(), vm.now.checkIn)
        assertEquals(6, vm.now.surgeryDay)
        assertFalse(vm.now.refreshing)
    }

    @Test
    fun `taken and skipped are saved, with a message that can be undone`() = test {
        val vm = viewModel()
        vm.taken(dose)
        assertEquals(DoseMessage.Answered(dose, DoseAnswer.TAKEN, savedOnPhone = false), vm.messages.first())

        medicines.answerResult = AnswerResult.SavedOnPhone
        vm.askSkip(dose)
        assertEquals(dose, vm.now.skipping)
        vm.skip(dose, SkipReason.UNWELL)
        assertNull(vm.now.skipping)
        assertEquals(DoseMessage.Answered(dose, DoseAnswer.SKIPPED, savedOnPhone = true), vm.messages.first())

        assertEquals(
            listOf(Triple(dose, DoseAnswer.TAKEN, null), Triple(dose, DoseAnswer.SKIPPED, SkipReason.UNWELL)),
            medicines.answers,
        )
    }

    @Test
    fun `undo and refusals say what happened`() = test {
        val vm = viewModel()
        vm.undo(dose)
        assertEquals(DoseMessage.Undone, vm.messages.first())
        medicines.undoResult = UndoResult.NoInternet
        vm.undo(dose)
        assertEquals(DoseMessage.UndoNeedsInternet, vm.messages.first())
        medicines.answerResult = AnswerResult.Refused("Why.")
        vm.taken(dose)
        assertEquals(DoseMessage.Refused("Why."), vm.messages.first())
    }

    @Test
    fun `without internet it says so, until an answer gets through`() = test {
        medicines.refreshResult = RefreshResult.NO_INTERNET
        checkIns.today = CheckInToday.NoInternet
        val vm = viewModel()

        assertTrue(vm.now.offline)
        assertEquals(CheckInToday.NoInternet, vm.now.checkIn)
        vm.taken(dose)
        assertFalse(vm.now.offline)
    }

    @Test
    fun `a problem with the readings alone is shown too`() = test {
        readings.refreshResult = RefreshResult.SERVICE_PROBLEM

        assertTrue(viewModel().now.serviceProblem)
    }

    @Test
    fun `what happens in the Check-in tab is seen at once`() = test {
        val vm = viewModel()
        val loads = checkIns.loads
        checkIns.onPhone.value = ready(answered = 2)
        assertEquals(ready(answered = 2), vm.now.checkIn)

        checkIns.onPhone.value = CheckInToday.Done(6)
        assertEquals(CheckInToday.Done(6), vm.now.checkIn)
        assertEquals(loads, checkIns.loads)
    }

    @Test
    fun `a dose becomes due while the app is open`() = test {
        clock.now = at("07:59")
        val vm = viewModel()
        assertTrue(vm.now.medicines!!.card() is MedicineCard.Next)

        clock.now = at("08:00")
        advanceTimeBy(30_001)

        assertTrue(vm.now.medicines!!.card() is MedicineCard.Answer)
    }

    @Test
    fun `after midnight yesterday's check-in is gone and the new day is fetched`() = test {
        clock.now = at("23:59")
        checkIns.today = CheckInToday.None(null)
        val vm = viewModel()
        assertEquals(CheckInToday.None(null), vm.now.checkIn)

        val loads = checkIns.loads
        checkIns.today = ready()
        clock.now = at("00:00", "2026-12-16")
        advanceTimeBy(30_001)

        assertEquals(loads + 1, checkIns.loads)
        assertEquals(ready(), vm.now.checkIn)
    }

    @Test
    fun `yesterday's answer is not shown while the new day is being fetched`() = test {
        clock.now = at("23:59")
        checkIns.today = CheckInToday.None(null)
        val vm = viewModel()

        checkIns.slow = true
        clock.now = at("00:00", "2026-12-16")
        advanceTimeBy(30_001)

        assertNull(vm.now.checkIn)
    }
}
