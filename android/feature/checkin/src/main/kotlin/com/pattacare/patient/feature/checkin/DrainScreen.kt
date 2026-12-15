package com.pattacare.patient.feature.checkin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep

/** The colour of the fluid, as pictures of a drain bag with the colour's name below. */
@Composable
internal fun DrainScreen(question: CheckInStep.Choices, state: CheckInUiState, actions: CheckInActions) {
    StepFrame(state, question.label, actions, hint = stringResource(R.string.checkin_drain_hint)) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (pair in question.choices.chunked(2)) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (choice in pair) {
                        val answer = CheckInAnswer.Choice(choice.code)
                        AnswerButton(
                            state.answers[question.id] == answer,
                            { actions.onAnswer(answer) },
                            Modifier.weight(1f).fillMaxHeight(),
                            corner = 24.dp,
                        ) {
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                DrainBag(choice.code)
                                Text(
                                    choice.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
            NotSureButton(state, question, actions)
        }
    }
}
