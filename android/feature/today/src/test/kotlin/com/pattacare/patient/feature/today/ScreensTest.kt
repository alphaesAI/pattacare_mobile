package com.pattacare.patient.feature.today

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.today
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.SkipReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

fun uiState(
    time: String = "08:05",
    medicines: MedicinesSnapshot = snapshot(AMOXICILLIN, PARACETAMOL),
    checkIn: CheckInToday? = ready(),
    readings: ReadingsSnapshot = READINGS,
) = TodayUiState(medicines.today(at(time)), readings, checkIn, "Asha", at(time))

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private var state by mutableStateOf(uiState())
    private val actions =
        TodayActions(
            onTaken = { done += "taken $it" },
            onSkip = { done += "skip $it" },
            onConfirmSkip = { id, reason -> done += "skipped $id $reason" },
            onMedicines = { done += "medicines" },
            onCheckIn = { done += "check-in" },
            onAddReading = { done += "reading" },
        )

    private fun show(shown: TodayUiState) {
        state = shown
        compose.setContent { PattacareTheme { TodayContent(state, KOLKATA, actions, SnackbarHostState()) } }
    }

    private fun see(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun gone(text: String) = compose.onAllNodesWithText(text, substring = true).assertCountEquals(0)

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()

    @Test
    fun `the morning shows the dose, the check-in and the readings`() {
        show(uiState())

        see("Good morning, Asha")
        see("Tuesday, 15 December")
        see("It is day 6 after your surgery.")
        see("2 things to do now.")
        see("Now · 08:00")
        tap("Taken")
        compose.mainClock.advanceTimeBy(1_000)
        tap("Skip")
        tap("Start check‑in")
        see("165/95")
        tap("Add a reading")
        see("If you feel very unwell, do not wait. Call the hospital.")

        val dose = state.medicines!!.doses.first().id
        assertEquals(listOf("taken $dose", "skip $dose", "check-in", "reading"), done)
    }

    @Test
    fun `an unusual reading is not judged here`() {
        show(uiState())

        gone("usual range")
    }

    /** Checked with real letters: the test's own letters are all equally wide. */
    private fun numbersStayWhole() {
        show(uiState())

        for (text in listOf("165/95", "mmHg", "70.5", "kg", "Skip", "Taken")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(text, 1, layout.lineCount)
            val letters = layout.getLineRight(0) - layout.getLineLeft(0)
            assertTrue("$text: $letters in ${layout.size.width}", letters <= layout.size.width + 1)
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `on a small phone numbers and buttons stay whole`() = numbersStayWhole()

    @Test
    @Config(qualifiers = "w320dp-h640dp", fontScale = 1.3f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `on the smallest phone with larger text numbers and buttons stay whole`() = numbersStayWhole()

    @Test
    fun `a fast second tap never answers the next medicine`() {
        val second = medicine("mr-3", "Pantoprazole 40 mg", "08:00")
        val two = snapshot(AMOXICILLIN, second)
        show(uiState(medicines = two))
        see("1 more medicine at 08:00")
        val (first, next) = state.medicines!!.doses.map { it.id }
        compose.mainClock.autoAdvance = false

        compose.onNodeWithText("Taken").performClick()
        // Again before the first answer is saved: it must not be sent twice.
        compose.onNodeWithText("Taken").performClick()
        assertEquals(listOf("taken $first"), done)
        state = uiState(medicines = two.copy(answers = mapOf(taken(AMOXICILLIN, "08:00"))))
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Pantoprazole 40 mg").assertExists()
        compose.onNodeWithText("Taken").performClick()
        assertEquals(listOf("taken $first"), done)

        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("Taken").performClick()
        assertEquals(listOf("taken $first", "taken $next"), done)
    }

    @Test
    fun `a missed dose can still be recorded`() {
        show(uiState(time = "10:00"))

        see("Not answered · 08:00")
        see("You can still record it today.")
        see("Taken")
        tap("Next dose at 13:00")
        assertEquals(listOf("medicines"), done)
    }

    @Test
    fun `when all is done nothing asks for an answer`() {
        val answered = snapshot(AMOXICILLIN, PARACETAMOL, answers = mapOf(taken(AMOXICILLIN, "08:00")))
        show(uiState("08:30", answered, CheckInToday.Done(6)))

        see("All done for now.")
        see("Next dose · 13:00")
        see("Your care team has your answers.")
        gone("Skip")
        gone("check‑in takes")
        gone("Start check‑in")
    }

    @Test
    fun `a started check-in shows how far it is`() {
        show(uiState(checkIn = ready(answered = 2)))
        see("2 answers saved")
        tap("Continue check‑in")

        state = uiState(checkIn = ready(answered = 3))
        see("Answered, but not sent yet")
        assertEquals(listOf("check-in"), done)
    }

    @Test
    fun `a check-in that cannot be started says why`() {
        show(uiState(checkIn = null))
        for ((today, text) in listOf(
            CheckInToday.None(null) to "No check‑in today",
            CheckInToday.CannotShow(null) to "Please call the hospital",
            CheckInToday.NoInternet to "Needs internet to start",
            CheckInToday.ServiceProblem(null) to "Not available right now",
        )) {
            state = uiState(checkIn = today)
            see(text)
            gone("Start check‑in")
        }
    }

    @Test
    fun `a new patient sees what will come`() {
        show(uiState(medicines = snapshot(), checkIn = CheckInToday.None(null), readings = READINGS.copy(emptyList())))

        see("Nothing to do now.")
        see("No medicines yet")
        see("No readings yet")
        see("Add a reading")
    }

    @Test
    fun `nothing is called empty before it was loaded`() {
        val empty = ReadingsSnapshot()
        show(uiState(medicines = snapshot(refreshedAt = null), readings = empty).copy(offline = true))

        see("No internet")
        compose.onAllNodesWithText("Not loaded yet").assertCountEquals(2)
        gone("No medicines yet")
        gone("No readings yet")
    }

    @Test
    fun `skipping asks for the reason`() {
        val dose = state.medicines!!.doses.first().id
        show(uiState().copy(skipping = dose))

        compose.onNodeWithText("Skip Amoxicillin 500 mg?").assertIsDisplayed()
        compose.onNodeWithText("Felt unwell").performClick()
        compose.onNodeWithText("Skip this dose").performClick()
        assertEquals(listOf("skipped $dose ${SkipReason.UNWELL}"), done)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp", fontScale = 1.6f)
    fun `very large text stays complete and the buttons stay big`() {
        show(uiState(time = "10:00"))

        for (text in listOf("Taken", "Skip", "Start check‑in", "Add a reading")) {
            compose.onNode(hasText(text) and hasClickAction()).performScrollTo().assertHeightIsAtLeast(56.dp)
        }
        see("70.5")
        see("If you feel very unwell, do not wait. Call the hospital.")
    }
}
