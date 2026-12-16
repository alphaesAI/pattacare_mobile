package com.pattacare.patient.feature.signin

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.SignInProblem
import com.pattacare.patient.core.model.SignInResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelsTest {
    private val phoneData = FakePhoneData()
    private val clock = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `sign in uses the remembered number and only needs the password`() = runTest {
        val session = FakeSession(remembered = "TEST-0001")
        val vm = SignInViewModel(session, phoneData, clock)

        assertEquals("TEST-0001", vm.state.value.rememberedNumber)
        assertFalse(vm.state.value.canSubmit(vm.number.text, vm.password.text))
        vm.password.setTextAndPlaceCursorAtEnd("password1")
        vm.signIn()

        assertEquals(listOf("signIn", "TEST-0001", "password1"), session.calls.single())
    }

    @Test
    fun `a wrong password clears the password, keeps the number and counts a failure`() = runTest {
        val session = FakeSession().apply { next = SignInResult.Failure(SignInProblem.WrongDetails) }
        val vm = SignInViewModel(session, phoneData, clock)
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.password.setTextAndPlaceCursorAtEnd("wrong one")

        vm.signIn()

        with(vm.state.value) {
            assertEquals(SignInProblem.WrongDetails, problem)
            assertEquals("", vm.password.text.toString())
            assertEquals("TEST-0001", vm.number.text.toString())
            assertEquals(1, failures)
            assertFalse(working)
        }
    }

    @Test
    fun `no internet keeps what was typed`() = runTest {
        val session = FakeSession().apply { next = SignInResult.Failure(SignInProblem.NoInternet) }
        val vm = SignInViewModel(session, phoneData, clock)
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.password.setTextAndPlaceCursorAtEnd("password1")

        vm.signIn()

        assertEquals("password1", vm.password.text.toString())
    }

    @Test
    fun `a lock pauses signing in until the given time`() = runTest {
        val session = FakeSession().apply { next = SignInResult.Failure(SignInProblem.Locked(840)) }
        val vm = SignInViewModel(session, phoneData, clock)
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.password.setTextAndPlaceCursorAtEnd("password1")

        vm.signIn()
        assertEquals(clock.millis() + 840_000, vm.state.value.pausedUntil)

        vm.pauseEnded()
        assertNull(vm.state.value.pausedUntil)
    }

    @Test
    fun `a problem stays until the next try`() = runTest {
        val session = FakeSession().apply { next = SignInResult.Failure(SignInProblem.NoInternet) }
        val vm = SignInViewModel(session, phoneData, clock)
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.password.setTextAndPlaceCursorAtEnd("x")
        vm.signIn()

        vm.password.setTextAndPlaceCursorAtEnd("y")
        assertEquals(SignInProblem.NoInternet, vm.state.value.problem)

        session.next = SignInResult.Success(Patient("p1", "Test Patient", null))
        vm.signIn()
        assertNull(vm.state.value.problem)
    }

    @Test
    fun `paste finds the code in a copied message`() {
        val vm = SetupViewModel(FakeSession())

        vm.pasteCode("Your Pattacare code is k7qm-3hxp.")

        assertEquals("K7QM3HXP", vm.code.text.toString())
    }

    @Test
    fun `setup moves to step 2 only when the number and the full code are there`() {
        val vm = SetupViewModel(FakeSession())
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.code.setTextAndPlaceCursorAtEnd("K7QM3HX")
        vm.next()
        assertEquals(1, vm.state.value.step)

        vm.code.setTextAndPlaceCursorAtEnd("K7QM3HXP")
        vm.next()
        assertEquals(2, vm.state.value.step)
        assertEquals("K7QM3HXP", vm.code.text.toString())
    }

    @Test
    fun `setup sends the cleaned details and shows the done screen`() = runTest {
        val session = FakeSession()
        val vm = SetupViewModel(session)
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.code.setTextAndPlaceCursorAtEnd("K7QM3HXP")
        vm.next()
        vm.password.setTextAndPlaceCursorAtEnd("sunrise26")

        vm.finish()

        assertEquals(listOf("activate", "TEST-0001", "K7QM3HXP", "sunrise26"), session.calls.single())
        assertEquals("Test", vm.state.value.done?.firstName)
        assertEquals("", vm.password.text.toString())
        assertFalse(session.entered)
        vm.openApp()
        assertTrue(session.entered)
    }

    @Test
    fun `a wrong number or code goes back to step 1`() = runTest {
        val session = FakeSession().apply { next = SignInResult.Failure(SignInProblem.WrongDetails) }
        val vm = SetupViewModel(session)
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.code.setTextAndPlaceCursorAtEnd("K7QM3HXP")
        vm.next()
        vm.password.setTextAndPlaceCursorAtEnd("sunrise26")

        vm.finish()

        assertEquals(1, vm.state.value.step)
        assertEquals(SignInProblem.WrongDetails, vm.state.value.problem)
    }

    @Test
    fun `a refused password stays on step 2 with the reason`() = runTest {
        val session = FakeSession().apply {
            next =
                SignInResult.Failure(SignInProblem.PasswordNotAllowed("Too common."))
        }
        val vm = SetupViewModel(session)
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.code.setTextAndPlaceCursorAtEnd("K7QM3HXP")
        vm.next()
        vm.password.setTextAndPlaceCursorAtEnd("password")

        vm.finish()

        assertEquals(2, vm.state.value.step)
        assertEquals(SignInProblem.PasswordNotAllowed("Too common."), vm.state.value.problem)
    }

    @Test
    fun `a short password is not sent`() = runTest {
        val session = FakeSession()
        val vm = SetupViewModel(session)
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.code.setTextAndPlaceCursorAtEnd("K7QM3HXP")
        vm.next()
        vm.password.setTextAndPlaceCursorAtEnd("short")

        vm.finish()

        assertTrue(session.calls.isEmpty())
    }

    @Test
    fun `back from step 2 goes to step 1, and from step 1 leaves`() {
        val vm = SetupViewModel(FakeSession())
        vm.number.setTextAndPlaceCursorAtEnd("TEST-0001")
        vm.code.setTextAndPlaceCursorAtEnd("K7QM3HXP")
        vm.next()

        assertTrue(vm.back())
        assertEquals(1, vm.state.value.step)
        assertFalse(vm.back())
    }

    @Test
    fun `the first name is used in the greeting`() {
        assertEquals("Asha", Patient("p", "Asha Kumar", null).firstName)
        assertEquals("Asha", Patient("p", "  Asha ", null).firstName)
    }

    @Test
    fun `sign in knows when something is still waiting on the phone`() = runTest {
        val vm = SignInViewModel(FakeSession(), phoneData, clock)
        assertFalse(vm.state.value.unsent)

        phoneData.unsent.value = true

        assertTrue(vm.state.value.unsent)
    }
}
