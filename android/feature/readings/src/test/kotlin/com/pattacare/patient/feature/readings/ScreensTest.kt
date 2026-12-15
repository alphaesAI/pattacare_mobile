package com.pattacare.patient.feature.readings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.Reading
import com.pattacare.patient.core.model.ReadingMistake
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.ui.number
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        page: ReadingsPage = ReadingsPage.Home,
        readings: List<Reading> = DESIGN,
        state: ReadingsUiState = ReadingsUiState(),
        refreshedAt: Instant? = NOW,
        actions: ReadingsActions = ReadingsActions(),
    ) = compose.setContent {
        PattacareTheme {
            ReadingsContent(
                state.copy(snapshot = ReadingsSnapshot(readings, RULES, refreshedAt), now = NOW, page = page),
                KOLKATA,
                actions,
                SnackbarHostState(),
            )
        }
    }

    private fun gone(text: String) = compose.onAllNodesWithText(text).assertCountEquals(0)

    @Test
    fun `the start shows the latest of each kind and says that nobody is alerted`() {
        show()

        compose.onNodeWithText("Tuesday, 15 December").assertIsDisplayed()
        compose.onNodeWithText("165/95", substring = true).assertIsDisplayed()
        compose.onNodeWithText("78", substring = true).assertIsDisplayed()
        compose.onNodeWithText("70.5", substring = true).assertIsDisplayed()
        compose.onNodeWithText("13 December", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Nobody is alerted when you save a reading.", substring = true).assertIsDisplayed()
        gone("No internet")
    }

    @Test
    fun `waiting readings are marked, and no internet is explained`() {
        val waiting = DESIGN.first().copy(sending = Sending.WAITING)
        show(readings = listOf(waiting), state = ReadingsUiState(offline = true))

        compose.onNodeWithText("No internet").assertIsDisplayed()
        // The blood pressure, and the pulse taken with it.
        compose.onAllNodesWithText("Saved, will be sent", substring = true).assertCountEquals(2)
    }

    @Test
    fun `a refused reading is pointed out, and not shown as the latest`() {
        show(readings = listOf(DESIGN.first().copy(sending = Sending.REFUSED, sendProblem = "Too old.")))

        compose.onNodeWithText("A reading was not saved").assertIsDisplayed()
        gone("165/95")
    }

    @Test
    fun `no readings yet is said only after the list was fetched`() {
        show(readings = emptyList())
        compose.onNodeWithText("No readings yet").assertIsDisplayed()
        compose.onNodeWithText("Add a reading").assertIsDisplayed()
        gone("All my readings")
    }

    @Test
    fun `before the first fetch nothing is claimed`() {
        show(readings = emptyList(), refreshedAt = null, state = ReadingsUiState(offline = true))

        gone("No readings yet")
        compose.onNodeWithText("No internet").assertIsDisplayed()
        compose.onNodeWithText("Add a reading").assertIsDisplayed()
    }

    @Test
    fun `the sheet offers the four kinds`() {
        var chosen: ReadingType? = null
        show(state = ReadingsUiState(choosing = true), actions = ReadingsActions(onType = { chosen = it }))

        compose.onNodeWithText("What did you measure?").assertIsDisplayed()
        compose.onNodeWithText("From a finger clip", substring = true).performClick()

        assertEquals(ReadingType.OXYGEN, chosen)
    }

    @Test
    fun `the typed numbers are sent, without letters`() {
        var sent: Map<Measure, String>? = null
        show(
            ReadingsPage.Form(ReadingType.BLOOD_PRESSURE),
            actions = ReadingsActions(onSave = { sent = it }),
        )

        compose.onNode(hasText("Top number") and hasSetTextAction()).performTextInput("165")
        compose.onNode(hasText("Bottom number") and hasSetTextAction()).performTextInput("9a5")
        compose.onNodeWithText("The machine may call them SYS and DIA.").assertIsDisplayed()
        compose.onNodeWithText("Save reading").performClick()

        assertEquals(mapOf(Measure.SYSTOLIC to "165", Measure.DIASTOLIC to "95", Measure.PULSE to ""), sent)
    }

    @Test
    fun `a mistake is explained in words`() {
        show(
            ReadingsPage.Form(
                ReadingType.OXYGEN,
                mistakes = mapOf(Measure.OXYGEN to ReadingMistake.OutsideLimits(50.0, 100.0)),
            ),
        )

        compose
            .onNodeWithText("Oxygen must be between 50 and 100. Check the number and type it again.")
            .assertIsDisplayed()
    }

    @Test
    fun `a time that has not come yet cannot be chosen`() {
        var time: Instant? = null
        show(ReadingsPage.Form(ReadingType.PULSE), actions = ReadingsActions(onTime = { time = it }))
        compose.onNodeWithText("Today, 18:40").assertIsDisplayed()
        compose.onNodeWithText("Change").performClick()

        compose.onNode(hasText("18") and hasSetTextAction()).performTextReplacement("19")
        compose.onNodeWithText("This time has not come yet. Choose an earlier time.").assertExists()
        compose.onNodeWithText("Use this time").assertIsNotEnabled()

        compose.onNodeWithText("Yesterday").performClick()
        compose.onNodeWithText("Use this time").performClick()
        assertEquals(Instant.parse("2026-12-14T19:40:00+05:30"), time)
    }

    @Test
    fun `saved shows the calm message only for an unusual reading`() {
        val values = ReadingValues(165.0, 95.0, 78.0)
        show(ReadingsPage.Saved(ReadingType.BLOOD_PRESSURE, values, NOW, MESSAGE, onPhone = false))

        compose.onNodeWithText("Reading saved").assertIsDisplayed()
        compose.onNodeWithText("165/95 mmHg").assertIsDisplayed()
        compose.onNodeWithText("This is outside the usual range.").assertIsDisplayed()
        compose.onNodeWithText("If you feel unwell, call the hospital.").assertIsDisplayed()
        gone("Saved, will be sent")
    }

    @Test
    fun `a usual reading saved without internet says that it will be sent`() {
        show(ReadingsPage.Saved(ReadingType.WEIGHT, ReadingValues(70.5), NOW, null, onPhone = true))

        compose.onNodeWithText("70.5 kg").assertIsDisplayed()
        compose.onNodeWithText("Saved, will be sent").assertIsDisplayed()
        gone("This is outside the usual range.")
    }

    @Test
    fun `the list is by day, with the hospital's readings marked and delete only where allowed`() {
        var deleted: String? = null
        show(ReadingsPage.History, actions = ReadingsActions(onDelete = { deleted = it }))

        compose.onNodeWithText("TODAY").assertIsDisplayed()
        compose.onNodeWithText("SUNDAY, 13 DECEMBER").assertExists()
        compose.onNodeWithText("Outside usual range").assertIsDisplayed()
        compose.onNodeWithText("Hospital").assertExists()
        compose.onNodeWithText("97%").assertIsDisplayed()

        // One reading can be deleted, and only after asking.
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Blood pressure: 165/95 mmHg").assertIsDisplayed()
        assertNull(deleted)
        compose.onAllNodesWithText("Delete")[1].performClick()
        assertEquals("bp2", deleted)
    }

    @Test
    fun `numbers keep only what the machine can show`() {
        assertEquals("165", NumberInput(decimal = false).clean("1 6x5.9"))
        assertEquals("970", NumberInput(decimal = false).clean("9700"))
        assertEquals("70.5", NumberInput(decimal = true).clean("70,55"))
        assertEquals("70.", NumberInput(decimal = true).clean("70."))
        // Tamil digits.
        assertEquals("120", NumberInput(decimal = false).clean("௧௨௦"))
    }

    @Test
    fun `numbers are written without a useless decimal`() {
        assertEquals(listOf("70", "70.5", "97"), listOf(70.0, 70.5, 97.04).map(::number))
    }
}
