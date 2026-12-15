package com.pattacare.patient.feature.readings

import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.readings.DeleteResult
import com.pattacare.patient.core.data.readings.SaveResult
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.ReadingMistake
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ReadingsViewModelTest {
    private val repository = FakeRepository()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    /** A view model whose state is watched, as the screen does. */
    private fun TestScope.viewModel(): ReadingsViewModel {
        val vm = ReadingsViewModel(repository, Clock.fixed(NOW, ZoneOffset.UTC))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    private fun ReadingsViewModel.form() = state.value.page as ReadingsPage.Form

    private val bp = mapOf(Measure.SYSTOLIC to "165", Measure.DIASTOLIC to "95", Measure.PULSE to "")

    @Test
    fun `a reading without a chosen time was measured now`() = runTest {
        repository.saveResult = SaveResult.Saved(MESSAGE, onPhone = false)
        val vm = viewModel()
        vm.choose()
        vm.open(ReadingType.BLOOD_PRESSURE)

        vm.save(bp)

        val values = ReadingValues(165.0, 95.0)
        assertEquals(Triple(ReadingType.BLOOD_PRESSURE, values, NOW), repository.saved.single())
        assertEquals(
            ReadingsPage.Saved(ReadingType.BLOOD_PRESSURE, values, NOW, MESSAGE, false),
            vm.state.value.page,
        )
    }

    @Test
    fun `a chosen time is used`() = runTest {
        val vm = viewModel()
        vm.open(ReadingType.PULSE)
        vm.changeTime(NOW.minusSeconds(3600))

        vm.save(mapOf(Measure.PULSE to "72"))

        assertEquals(Triple(ReadingType.PULSE, ReadingValues(72.0), NOW.minusSeconds(3600)), repository.saved.single())
    }

    @Test
    fun `a typing mistake is not saved, and its message goes away while correcting`() = runTest {
        val vm = viewModel()
        vm.open(ReadingType.OXYGEN)

        vm.save(mapOf(Measure.OXYGEN to "970"))

        assertTrue(repository.saved.isEmpty())
        assertEquals(mapOf(Measure.OXYGEN to ReadingMistake.OutsideLimits(50.0, 100.0)), vm.form().mistakes)
        assertFalse(vm.form().saving)
        vm.edited(Measure.OXYGEN)
        assertTrue(vm.form().mistakes.isEmpty())
    }

    @Test
    fun `a refused reading stays in the form with the reason`() = runTest {
        repository.saveResult = SaveResult.Refused("Too old.")
        val vm = viewModel()
        vm.open(ReadingType.WEIGHT)

        vm.save(mapOf(Measure.WEIGHT to "70.5"))

        assertEquals("Too old.", vm.form().refused)
        assertFalse(vm.form().saving)
    }

    @Test
    fun `back goes from a form to the choice, and from the list to the start`() = runTest {
        val vm = viewModel()
        vm.open(ReadingType.WEIGHT)
        vm.back()
        assertEquals(ReadingsPage.Home, vm.state.value.page)
        assertTrue(vm.state.value.choosing)

        vm.cancelChoose()
        vm.showHistory()
        vm.back()
        assertEquals(ReadingsPage.Home, vm.state.value.page)
        assertFalse(vm.state.value.choosing)
    }

    @Test
    fun `no internet is shown until the waiting readings were sent`() = runTest {
        repository.refreshResult = RefreshResult.NO_INTERNET
        val waiting = DESIGN.first().copy(sending = Sending.WAITING)
        repository.snapshot.update { it.copy(readings = listOf(waiting)) }
        val vm = viewModel()
        assertTrue(vm.state.value.offline && vm.state.value.waiting)

        repository.snapshot.update { it.copy(readings = DESIGN) }

        assertFalse(vm.state.value.offline || vm.state.value.waiting)
    }

    @Test
    fun `deleting says what happened`() = runTest {
        val vm = viewModel()
        vm.delete("bp2")
        assertEquals(ReadingsMessage.Deleted, vm.messages.first())

        repository.deleteResult = DeleteResult.NoInternet
        vm.delete("bp2")
        assertEquals(ReadingsMessage.DeleteNeedsInternet, vm.messages.first())

        repository.deleteResult = DeleteResult.NotAllowed("Too late.")
        vm.delete("bp2")
        assertEquals(ReadingsMessage.Refused("Too late."), vm.messages.first())
    }
}
