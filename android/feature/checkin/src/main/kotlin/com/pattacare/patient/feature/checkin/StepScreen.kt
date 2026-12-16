package com.pattacare.patient.feature.checkin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep

/** Draws the card the backend asked for. Each kind of card is one drawing of our own card set. */
@Composable
internal fun StepScreen(state: CheckInUiState, actions: CheckInActions) {
    when (val step = state.step) {
        is CheckInStep.PainScale -> PainScreen(step, state, actions)

        is CheckInStep.PainMap -> PainMapScreen(step, state, actions)

        is CheckInStep.WoundPhoto -> WoundPhotoScreen(step, state, actions)

        is CheckInStep.YesNo -> YesNoScreen(step, state, actions)

        is CheckInStep.Choices ->
            if (step.drain) DrainScreen(step, state, actions) else ChoicesScreen(step, state, actions)

        is CheckInStep.Measurement -> MeasurementScreen(step, state, actions)

        is CheckInStep.ShortText -> WordsScreen(step, state, actions)

        CheckInStep.Medicines -> MedicinesScreen(state, actions)

        null -> Unit
    }
}

/** The frame of every question: progress, the question, the answers, and "Next" at the bottom. */
@Composable
internal fun StepFrame(
    state: CheckInUiState,
    title: String,
    actions: CheckInActions,
    hint: String? = null,
    centered: Boolean = true,
    needed: String = stringResource(R.string.checkin_choose_first),
    onNext: () -> Unit = { actions.onNext(null) },
    nextText: String? = null,
    above: @Composable ColumnScope.() -> Unit = {},
    below: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val page = state.page as CheckInPage.Step
    Column(Modifier.fillMaxSize().imePadding()) {
        TopRow(page.index + 1, state.steps.size, actions.onBack)
        FillingScroll(Modifier.weight(1f), if (centered) Arrangement.SpaceBetween else Arrangement.Top) {
            Column(Modifier.padding(horizontal = 22.dp).padding(top = 4.dp)) {
                if (state.questionsChanged) {
                    Text(
                        stringResource(R.string.checkin_changed),
                        Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                above()
                StepTitle(title)
                if (hint != null) {
                    Text(
                        hint,
                        Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
                content = content,
            )
            // With this empty third part, the answers are in the middle of the free space.
            Spacer(Modifier)
        }
        BottomButtons {
            if (state.answerNeeded) ProblemText(needed)
            PrimaryButton(
                nextText ?: stringResource(if (page.change) R.string.checkin_save_change else R.string.checkin_next),
                onNext,
            )
            below()
        }
    }
}

@Composable
internal fun StepTitle(text: String) = Text(
    text,
    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp, lineHeight = 33.sp),
    modifier = Modifier.semantics { heading() },
)

@Composable
internal fun ProblemText(text: String) = Text(
    text,
    Modifier.fillMaxWidth().padding(bottom = 10.dp).semantics { liveRegion = LiveRegionMode.Assertive },
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.error,
)

/** Always on the screen, so nobody has to look for the next step. */
@Composable
internal fun BottomButtons(content: @Composable ColumnScope.() -> Unit) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
internal fun TopRow(step: Int, steps: Int, onBack: () -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconButton(
            onBack,
            enabled = enabled,
            colors =
            IconButtonDefaults.iconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            Icon(painterResource(PattacareIcons.Back), stringResource(R.string.checkin_back))
        }
        val progress = stringResource(R.string.checkin_progress, step, steps)
        Row(
            Modifier.weight(1f).clearAndSetSemantics { contentDescription = progress },
            horizontalArrangement = Arrangement.spacedBy(if (steps > MANY_STEPS) 2.dp else 4.dp),
        ) {
            repeat(steps) { index ->
                val color =
                    if (index < step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(Modifier.weight(1f).height(6.dp).background(color, RoundedCornerShape(3.dp)))
            }
        }
    }
}

private const val MANY_STEPS = 20

/** One answer to tap. Selected: a teal border and tint, and said by screen readers. */
@Composable
internal fun AnswerButton(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 56.dp,
    corner: Dp = 20.dp,
    side: Dp = 16.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.semantics { role = Role.RadioButton },
        shape = RoundedCornerShape(corner),
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(2.dp, if (selected) colors.primary else colors.outlineVariant),
    ) {
        Row(
            Modifier.defaultMinSize(minHeight = minHeight).padding(horizontal = side, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content,
        )
    }
}

@Composable
internal fun NotSureButton(state: CheckInUiState, question: CheckInStep.Question, actions: CheckInActions) =
    AnswerButton(
        state.answers[question.id] == CheckInAnswer.NotSure,
        { actions.onAnswer(CheckInAnswer.NotSure) },
        Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.checkin_not_sure), style = MaterialTheme.typography.titleMedium)
    }

@Composable
private fun YesNoScreen(question: CheckInStep.YesNo, state: CheckInUiState, actions: CheckInActions) {
    StepFrame(state, question.label, actions) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (yes in listOf(true, false)) {
                val answer = CheckInAnswer.YesNo(yes)
                val selected = state.answers[question.id] == answer
                AnswerButton(
                    selected,
                    { actions.onAnswer(answer) },
                    Modifier.fillMaxWidth(),
                    minHeight = 100.dp,
                    corner = 26.dp,
                ) {
                    Mark(yes, selected)
                    Text(
                        stringResource(if (yes) R.string.checkin_yes else R.string.checkin_no),
                        Modifier.weight(1f).padding(start = 18.dp),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }
            NotSureButton(state, question, actions)
        }
    }
}

@Composable
private fun ChoicesScreen(question: CheckInStep.Choices, state: CheckInUiState, actions: CheckInActions) {
    StepFrame(state, question.label, actions) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (choice in question.choices) {
                val answer = CheckInAnswer.Choice(choice.code)
                val selected = state.answers[question.id] == answer
                AnswerButton(selected, { actions.onAnswer(answer) }, Modifier.fillMaxWidth(), minHeight = 64.dp) {
                    Text(
                        choice.label,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
            NotSureButton(state, question, actions)
        }
    }
}

/** For the notice on top of the list of answers. */
@Composable
internal fun NotSentNotice() = Notice(
    stringResource(R.string.checkin_not_sent_title),
    stringResource(R.string.checkin_not_sent_body),
    PattacareIcons.Alert,
    NoticeTone.Problem,
)
