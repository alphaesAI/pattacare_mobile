package com.pattacare.patient.feature.checkin

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.model.Dose
import java.time.format.DateTimeFormatter

@Composable
internal fun MedicinesScreen(state: CheckInUiState, actions: CheckInActions) {
    StepFrame(state, stringResource(R.string.checkin_medicines_title), actions, centered = false) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (dose in state.doses) {
                DoseCard(dose, state, actions)
            }
            Text(
                stringResource(R.string.checkin_medicines_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DoseCard(dose: Dose, state: CheckInUiState, actions: CheckInActions) {
    val colors = MaterialTheme.colorScheme
    val clock = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm a"
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.5.dp, colors.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(dose.medicine.name, style = MaterialTheme.typography.titleMedium)
                    dose.medicine.dose?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
                Text(
                    DateTimeFormatter.ofPattern(clock).format(dose.at.atZone(state.zone)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            if (dose.open) {
                val chosen = state.doseChoices[dose.id] ?: dose.choice
                // Three beside each other, or below each other when the text is large.
                if (LocalDensity.current.fontScale > LARGE_TEXT) {
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DoseChoice.entries.forEach {
                            ChoiceButton(it, it == chosen, dose, actions, Modifier.fillMaxWidth())
                        }
                    }
                } else {
                    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DoseChoice.entries.forEach {
                            ChoiceButton(it, it == chosen, dose, actions, Modifier.weight(1f))
                        }
                    }
                }
            } else {
                Text(choiceText(dose.choice!!), style = MaterialTheme.typography.titleMedium, color = colors.primary)
                Text(
                    stringResource(R.string.checkin_medicine_recorded),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

private const val LARGE_TEXT = 1.3f

@Composable
private fun ChoiceButton(
    choice: DoseChoice,
    selected: Boolean,
    dose: Dose,
    actions: CheckInActions,
    modifier: Modifier,
) = AnswerButton(selected, {
    actions.onDose(dose.id, choice)
}, modifier, minHeight = 52.dp, corner = 14.dp, side = 4.dp) {
    Text(
        choiceText(choice),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun choiceText(choice: DoseChoice) = stringResource(
    when (choice) {
        DoseChoice.TAKEN -> R.string.checkin_taken
        DoseChoice.SKIPPED -> R.string.checkin_skipped
        DoseChoice.NO_STOCK -> R.string.checkin_no_stock
    },
)

@Composable
internal fun ReviewScreen(state: CheckInUiState, actions: CheckInActions) {
    Column(Modifier.fillMaxSize()) {
        TopRow(state.steps.size, state.steps.size, actions.onBack, enabled = !state.sending)
        FillingScroll(Modifier.weight(1f), Arrangement.Top) {
            Column(Modifier.padding(horizontal = 22.dp, vertical = 4.dp)) {
                if (state.notSent) {
                    NotSentNotice()
                    Box(Modifier.size(16.dp))
                }
                StepTitle(stringResource(R.string.checkin_review_title))
                Text(
                    stringResource(R.string.checkin_review_hint),
                    Modifier.padding(top = 6.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.steps.forEachIndexed { index, step ->
                    AnswerRow(step, state, enabled = !state.sending) { actions.onChange(index) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
        BottomButtons {
            PrimaryButton(
                stringResource(if (state.notSent) R.string.checkin_try_again else R.string.checkin_send),
                actions.onSend,
                loading = state.sending,
                loadingText = stringResource(R.string.checkin_sending),
            )
        }
    }
}

@Composable
private fun AnswerRow(step: CheckInStep, state: CheckInUiState, enabled: Boolean, onChange: () -> Unit) {
    val question = step as? CheckInStep.Question
    val change = stringResource(R.string.checkin_change)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled, onClickLabel = change, role = Role.Button, onClick = onChange)
            .defaultMinSize(minHeight = 56.dp)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            question?.shortLabel ?: stringResource(R.string.checkin_medicines),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val answer = question?.let { state.answers[it.id] }
            (answer as? CheckInAnswer.Choice)?.takeIf { (step as? CheckInStep.Choices)?.drain == true }
                ?.let { drainColour(it.code) }
                ?.let { Box(Modifier.size(16.dp).background(it, CircleShape)) }
            if (answer == CheckInAnswer.Photo(taken = true)) {
                state.photo?.let { PhotoPicture(it, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)), null) }
            }
            Text(
                if (question == null) dosesText(state.doses) else answerText(question, answer),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun answerText(question: CheckInStep.Question, answer: CheckInAnswer?): String = when (answer) {
    null -> stringResource(R.string.checkin_not_answered)

    CheckInAnswer.NotSure -> stringResource(R.string.checkin_not_sure)

    is CheckInAnswer.Pain -> stringResource(R.string.checkin_pain_value, answer.level)

    is CheckInAnswer.YesNo -> stringResource(if (answer.yes) R.string.checkin_yes else R.string.checkin_no)

    is CheckInAnswer.Choice ->
        (question as CheckInStep.Choices).choices.first { it.code == answer.code }.label

    is CheckInAnswer.Amount ->
        stringResource(
            R.string.checkin_amount,
            answer.value.toPlainString(),
            (question as CheckInStep.Measurement).units.first { it.code == answer.unit }.label,
        )

    is CheckInAnswer.Places ->
        (question as CheckInStep.PainMap).places.filter { it.code in answer.codes }.joinToString(", ") { it.label }

    is CheckInAnswer.Photo ->
        stringResource(if (answer.taken) R.string.checkin_photo_one else R.string.checkin_photo_none)

    is CheckInAnswer.Words -> answer.text.ifBlank { stringResource(R.string.checkin_nothing_added) }
}

@Composable
private fun dosesText(doses: List<Dose>): String {
    val taken = doses.count { it.choice == DoseChoice.TAKEN }
    val open = doses.count { it.choice == null }
    val skipped = doses.size - taken - open
    return listOfNotNull(
        stringResource(R.string.checkin_medicines_taken, taken).takeIf { taken > 0 },
        stringResource(R.string.checkin_medicines_skipped, skipped).takeIf { skipped > 0 },
        stringResource(R.string.checkin_medicines_open, open).takeIf { open > 0 },
    ).joinToString(", ")
}
