package com.pattacare.patient.feature.medicines

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.data.medicines.today
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Medicine
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SkipReason
import org.junit.Assert.assertEquals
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

    private val amoxicillin = medicine("mr-1", "Amoxicillin 500 mg", "08:00", "13:00", "20:00")
    private val now = Instant.parse("2026-12-13T13:05:00+05:30")
    private val morning = "mr-1_202612130230"
    private val noon = "mr-1_202612130730"

    private fun snapshot(
        vararg medicines: Medicine = arrayOf(amoxicillin),
        answers: Map<String, RecordedAnswer> = emptyMap(),
        pending: Map<String, PendingAnswer> = emptyMap(),
    ) = MedicinesSnapshot(KOLKATA, now, medicines.toList(), answers, pending)

    private fun show(
        snapshot: MedicinesSnapshot,
        state: MedicinesUiState = MedicinesUiState(),
        actions: MedicinesActions = MedicinesActions(),
    ) = compose.setContent {
        PattacareTheme {
            MedicinesScreen(state.copy(today = snapshot.today(now), now = now), actions, SnackbarHostState())
        }
    }

    private fun taken(minutesAfter8: Long) = RecordedAnswer(
        DoseAnswer.TAKEN,
        Instant.parse("2026-12-13T08:00:00+05:30").plusSeconds(minutesAfter8 * 60),
        null,
    )

    @Test
    fun `the due dose has Taken and Skip, and Taken sends that dose`() {
        var tapped: String? = null
        show(snapshot(answers = mapOf(morning to taken(10))), actions = MedicinesActions(onTaken = { tapped = it }))

        compose.onNodeWithText("Due now").assertIsDisplayed()
        compose.onNodeWithText("✓ Taken 08:10").assertIsDisplayed()
        compose.onNode(hasText("Taken") and hasClickAction()).performClick()

        assertEquals(noon, tapped)
        compose.onNodeWithText("1 of 3").assertIsDisplayed()
        compose.onNodeWithText("next dose: due now").assertIsDisplayed()
    }

    @Test
    fun `groups are shown by time of day`() {
        show(snapshot())

        compose.onNodeWithText("MORNING").assertIsDisplayed()
        compose.onNodeWithText("AFTERNOON").assertIsDisplayed()
        compose.onNodeWithText("NIGHT").assertExists()
    }

    @Test
    fun `late, skipped with a reason, and missed are shown in words`() {
        show(
            snapshot(
                answers =
                mapOf(
                    morning to taken(100),
                    noon to RecordedAnswer(DoseAnswer.SKIPPED, now, SkipReason.UNWELL),
                ),
            ),
        )

        compose.onNodeWithText("✓ Taken late 09:40").assertIsDisplayed()
        compose.onNodeWithText("Skipped · Felt unwell").assertIsDisplayed()
    }

    @Test
    fun `a missed dose can still be recorded today`() {
        show(snapshot())

        compose.onNodeWithText("Missed").assertIsDisplayed()
        compose.onNodeWithText("Not answered within an hour. You can still record it today.").assertIsDisplayed()
    }

    @Test
    fun `an answer saved without internet says it will be sent, and can be undone`() {
        var undone: String? = null
        val pending = mapOf(noon to PendingAnswer(RecordedAnswer(DoseAnswer.TAKEN, now, null), Sending.WAITING, null))
        show(snapshot(pending = pending), actions = MedicinesActions(onUndo = { undone = it }))

        compose.onNodeWithText("Saved, will be sent").assertIsDisplayed()
        compose.onNodeWithText("No internet").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        assertEquals(noon, undone)
    }

    @Test
    fun `a refused answer shows why, and the dose can be answered again`() {
        val pending = mapOf(
            noon to
                PendingAnswer(
                    RecordedAnswer(DoseAnswer.TAKEN, now, null),
                    Sending.REFUSED,
                    "This dose is not in today's schedule.",
                ),
        )
        show(snapshot(pending = pending))

        compose.onNodeWithText("Not saved").assertIsDisplayed()
        compose.onNodeWithText("This dose is not in today's schedule.").assertIsDisplayed()
        compose.onNodeWithText("Due now").assertDoesNotExist()
    }

    @Test
    fun `skip asks for an optional reason`() {
        var skipped: Pair<String, SkipReason?>? = null
        show(
            snapshot(),
            state = MedicinesUiState(skipping = noon),
            actions = MedicinesActions(onConfirmSkip = { id, reason -> skipped = id to reason }),
        )

        compose.onNodeWithText("Skip Amoxicillin 500 mg?").assertIsDisplayed()
        compose.onNodeWithText("Ran out").performClick()
        compose.onNodeWithText("Skip this dose").performClick()

        assertEquals(noon to SkipReason.RAN_OUT, skipped)
    }

    @Test
    fun `the first time, reminders are asked for with a reason`() {
        var asked = false
        show(
            snapshot(),
            state = MedicinesUiState(prompt = ReminderPrompt.ASK),
            actions = MedicinesActions(onTurnOnReminders = {
                asked =
                    true
            }),
        )

        compose.onNodeWithText("Turn on medicine reminders").assertIsDisplayed()
        compose.onNodeWithText("Turn on reminders").performClick()
        assertEquals(true, asked)
    }

    @Test
    fun `when reminders are off a banner says so, with a way to turn them on`() {
        var opened = false
        show(
            snapshot(),
            state = MedicinesUiState(prompt = ReminderPrompt.OFF),
            actions = MedicinesActions(onOpenNotificationSettings = {
                opened =
                    true
            }),
        )

        compose.onNodeWithText("Reminders are off").assertIsDisplayed()
        compose.onNodeWithText("Turn on").performClick()
        assertEquals(true, opened)
    }

    @Test
    fun `with no medicines the screen says the care team adds them`() {
        show(snapshot(*emptyArray()))

        compose.onNodeWithText("No medicines yet").assertIsDisplayed()
    }

    @Test
    fun `all medicines shows times, end dates and when-needed medicines`() {
        val ends = Instant.parse("2026-12-18T23:59:00+05:30")
        compose.setContent {
            PattacareTheme {
                AllMedicinesScreen(
                    listOf(amoxicillin.copy(ends = ends), medicine("mr-2", "Ondansetron 4 mg", asNeeded = true)),
                    KOLKATA,
                    onBack = {},
                )
            }
        }

        compose.onNodeWithText("08:00 · 13:00 · 20:00").assertIsDisplayed()
        compose.onNodeWithText("Until 18 Dec").assertIsDisplayed()
        compose.onNodeWithText("When needed").assertIsDisplayed()
        compose.onAllNodesWithText("No reminders").assertCountEquals(1)
    }

    @Test
    fun `the exact-times page explains the setting, and Not now says what it means`() {
        compose.setContent { PattacareTheme { ExactTimesScreen(onOpenSetting = {}, onNotNow = {}) } }

        compose.onNodeWithText("Reminders on time").assertIsDisplayed()
        compose.onNodeWithText("Not now (reminders may be up to 10 minutes late)").assertIsDisplayed()
    }
}
