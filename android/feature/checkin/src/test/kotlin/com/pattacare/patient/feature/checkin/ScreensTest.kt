package com.pattacare.patient.feature.checkin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.medicines.today
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.LocalTime

val ANSWERS =
    mapOf(
        "PAIN" to CheckInAnswer.Pain(4),
        "FEVER" to CheckInAnswer.YesNo(false),
        "CHILLS" to CheckInAnswer.NotSure,
        "DRAIN" to CheckInAnswer.Choice("bilious"),
        "TEMPERATURE" to CheckInAnswer.Amount(BigDecimal("37.2"), "Cel"),
        "PULSE" to CheckInAnswer.Amount(BigDecimal("72"), "/min"),
        "WORDS" to CheckInAnswer.Words(""),
    )

fun uiState(page: CheckInPage, answers: Map<String, CheckInAnswer> = ANSWERS, day: Int? = 6) = CheckInUiState(
    today = CheckInToday.Ready(checkIn(answers = answers, surgeryDay = day)),
    page = page,
    allSteps = STEPS,
    answers = answers,
    doses = FakeMedicines().snapshot.value.today(NOW).doses.take(2),
    firstName = "Asha",
    time = LocalTime.of(8, 0),
    zone = KOLKATA,
)

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val answered = mutableListOf<CheckInAnswer>()
    private val nexts = mutableListOf<CheckInAnswer?>()

    private fun show(state: CheckInUiState, actions: CheckInActions = CheckInActions()) = compose.setContent {
        PattacareTheme {
            CheckInContent(state, actions.copy(onAnswer = { answered += it }, onNext = { nexts += it }))
        }
    }

    private fun step(step: CheckInStep, answers: Map<String, CheckInAnswer> = emptyMap()) =
        show(uiState(CheckInPage.Step(STEPS.indexOf(step)), answers))

    private fun gone(text: String) = compose.onAllNodesWithText(text, substring = true).assertCountEquals(0)

    @Test
    fun `after sending, the patient can ask for a reminder`() {
        val answers = mutableListOf<Boolean>()
        show(
            uiState(CheckInPage.Received("Received.")).copy(reminder = ReminderQuestion.ASK),
            CheckInActions(onRemind = { answers += it }),
        )

        compose.onNodeWithText("Once a day at 10:00. You can change it in Profile.").assertIsDisplayed()
        compose.onNodeWithText("Yes, remind me").performClick()
        compose.onNodeWithText("No").performClick()
        assertEquals(listOf(true, false), answers)
    }

    @Test
    fun `after the answer it says what happens, and without a question nothing is shown`() {
        var state by mutableStateOf(uiState(CheckInPage.Received("Received.")))
        compose.setContent { PattacareTheme { CheckInContent(state, CheckInActions()) } }

        gone("remind")
        state = state.copy(reminder = ReminderQuestion.ON)
        compose.onNodeWithText("Reminder is on").assertIsDisplayed()
        state = state.copy(reminder = ReminderQuestion.OFF)
        compose.onNodeWithText("No reminder").assertIsDisplayed()
        state = state.copy(reminder = ReminderQuestion.BLOCKED)
        compose.onNodeWithText("Your phone does not allow reminders").assertIsDisplayed()
    }

    @Test
    fun `the start greets, shows the day and says not to wait`() {
        show(uiState(CheckInPage.Home, emptyMap()))

        compose.onNodeWithText("Good morning, Asha").assertIsDisplayed()
        compose.onNodeWithText("It is day 6 after your surgery.", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Today is day 6 after your surgery").assertIsDisplayed()
        compose.onNodeWithText("If you feel very unwell, do not wait", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Start check‑in").assertIsDisplayed()
    }

    @Test
    fun `an unknown surgery day is not guessed`() {
        show(uiState(CheckInPage.Home, day = null).copy(firstName = null, time = LocalTime.of(19, 0)))

        compose.onNodeWithText("Good evening").assertIsDisplayed()
        gone("after your surgery")
        compose.onNodeWithText("How are you today?").assertIsDisplayed()
        compose.onNodeWithText("Continue check‑in").assertIsDisplayed()
    }

    @Test
    fun `what cannot be shown sends the patient to the hospital`() {
        show(CheckInUiState(today = CheckInToday.CannotShow(null)))

        compose.onNodeWithText("Please call the hospital", substring = true).assertIsDisplayed()
        gone("Start")
    }

    @Test
    fun `no internet can be tried again`() {
        var tries = 0
        show(CheckInUiState(today = CheckInToday.NoInternet), CheckInActions(onTryAgain = { tries++ }))

        compose.onNodeWithText("No internet").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, tries)
    }

    @Test
    fun `pain is chosen by number and said in words`() {
        step(PAIN, mapOf("PAIN" to CheckInAnswer.Pain(8)))

        compose.onNodeWithText("Severe pain").assertIsDisplayed()
        compose.onNodeWithContentDescription("8, Severe pain").assertIsSelected()
        compose.onNodeWithContentDescription("0, No pain").performClick()
        compose.onNodeWithContentDescription("10, Worst pain").performClick()
        assertEquals(listOf(CheckInAnswer.Pain(0), CheckInAnswer.Pain(10)), answered)
        gone("not sure")
    }

    @Test
    fun `nothing is chosen before the patient chooses`() {
        step(PAIN)
        compose.onNodeWithText("Choose a number").assertIsDisplayed()
    }

    @Test
    fun `yes, no and not sure`() {
        step(FEVER)

        for (text in listOf("Yes", "No", "I'm not sure")) compose.onNodeWithText(text).performClick()
        assertEquals(
            listOf(CheckInAnswer.YesNo(true), CheckInAnswer.YesNo(false), CheckInAnswer.NotSure),
            answered,
        )
    }

    @Test
    fun `a fast second tap on the old question does nothing`() {
        var page by mutableStateOf(uiState(CheckInPage.Step(STEPS.indexOf(PAIN)), emptyMap()))
        compose.setContent {
            PattacareTheme { CheckInContent(page, CheckInActions(onAnswer = { answered += it })) }
        }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            page = uiState(CheckInPage.Step(STEPS.indexOf(FEVER)), emptyMap())
            Snapshot.sendApplyNotifications()
        }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }

        // The old question is still on the screen while it fades out.
        compose.onNodeWithContentDescription("8, Severe pain").performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(answered.isEmpty())
        compose.onNodeWithText("Yes").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(CheckInAnswer.YesNo(true)), answered)
    }

    @Test
    fun `the drain colours have names`() {
        step(DRAIN)
        compose.onNodeWithText("Green").performScrollTo().performClick()
        assertEquals(listOf(CheckInAnswer.Choice("bilious")), answered)
        for (text in listOf("Clear", "Pink", "Cloudy or brown")) compose.onNodeWithText(text).assertExists()
    }

    @Test
    fun `a temperature can be typed or stepped, and is sent in its unit`() {
        step(TEMPERATURE)

        // Nothing is filled in by us, so nothing can be sent by mistake.
        compose.onNodeWithText("Next").performClick()
        assertEquals(listOf(null), nexts)
        compose.onNodeWithContentDescription("Higher").performClick()
        compose.onNodeWithContentDescription("Higher").performClick()
        compose.onNodeWithText("Next").performClick()
        assertEquals(CheckInAnswer.Amount(BigDecimal("37.1"), "Cel"), nexts.last())

        compose.onNode(hasSetTextAction()).performTextReplacement("101,2")
        compose.onNodeWithText("°F").performClick()
        compose.onNodeWithText("Next").performClick()
        assertEquals(CheckInAnswer.Amount(BigDecimal("101.2"), "[degF]"), nexts.last())
    }

    @Test
    fun `a typing mistake is pointed out and not sent`() {
        step(TEMPERATURE)
        compose.onNode(hasSetTextAction()).performTextReplacement("372")
        compose.onNodeWithText("Next").performClick()

        compose.onNodeWithText("Please check the number.", substring = true).performScrollTo().assertIsDisplayed()
        assertTrue(nexts.isEmpty())
        // The buttons do not turn the mistake into the highest number that is allowed.
        compose.onNodeWithContentDescription("Higher").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).assertTextContains("37.0")
        compose.onNodeWithText("I don't have a thermometer").performClick()
        assertEquals(listOf(CheckInAnswer.NotSure), nexts)
    }

    @Test
    fun `own words are optional`() {
        step(WORDS)
        compose.onNodeWithText("Next").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement(" The plaster itches. ")
        compose.onNodeWithText("Next").performClick()
        assertEquals(listOf(CheckInAnswer.Words(""), CheckInAnswer.Words("The plaster itches.")), nexts)
    }

    @Test
    fun `each dose has three answers`() {
        val doses = mutableListOf<DoseChoice>()
        show(
            uiState(CheckInPage.Step(STEPS.lastIndex)).let { it.copy(doses = it.doses.take(1)) },
            CheckInActions(onDose = { _, choice -> doses += choice }),
        )
        for (text in listOf("Taken", "Skipped", "No stock")) compose.onNodeWithText(text).performClick()
        assertEquals(DoseChoice.entries, doses)
    }

    @Test
    fun `the list shows every answer and opens the one that is tapped`() {
        var changed = -1
        show(uiState(CheckInPage.Review), CheckInActions(onChange = { changed = it }))

        for (text in listOf("4 of 10", "No", "I'm not sure", "Green", "37.2 °C", "Nothing added", "Not answered: 2")) {
            compose.onNodeWithText(text).assertExists()
        }
        compose.onNodeWithText("Drain fluid").performClick()
        assertEquals(STEPS.indexOf(DRAIN), changed)
        gone("Sending did not work")
    }

    @Test
    fun `when sending fails, nothing is promised`() {
        show(uiState(CheckInPage.Review).copy(notSent = true))

        compose.onNodeWithText("The hospital may not have received", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsDisplayed()
    }

    @Test
    fun `received shows the hospital's message`() {
        show(uiState(CheckInPage.Received("Your answers reached your care team.")))

        compose.onNodeWithText("Thank you, Asha").assertIsDisplayed()
        compose.onNodeWithText("Your answers reached your care team.").assertIsDisplayed()
        compose.onNodeWithText("If you feel very unwell, call the hospital.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp", fontScale = 1.6f)
    fun `with large text on a small phone everything can still be reached`() {
        var page by mutableStateOf(uiState(CheckInPage.Home, emptyMap()))
        compose.setContent { PattacareTheme { CheckInContent(page, CheckInActions()) } }

        // As high as it wants to be, not squeezed into what is left of the screen.
        compose.onNodeWithText("Start check\u2011in").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        page = uiState(CheckInPage.Step(STEPS.indexOf(DRAIN)))
        compose.onNodeWithText("Cloudy or brown").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("I'm not sure").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        page = uiState(CheckInPage.Step(STEPS.lastIndex))
        compose.onAllNodesWithText("No stock")[1].performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        page = uiState(CheckInPage.Review)
        compose.onNodeWithText("Medicines").performScrollTo().assertIsDisplayed()
    }
}
