package com.pattacare.patient.feature.checkin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.SecondaryButton
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("H:mm")

/** Asks once whether the phone should remind, and then says what happens. */
@Composable
internal fun ReminderCard(state: CheckInUiState, onAnswer: (Boolean) -> Unit) {
    val time = TIME.format(state.reminderTime)
    when (state.reminder) {
        ReminderQuestion.NONE -> Unit

        ReminderQuestion.ASK -> Question(time, onAnswer)

        ReminderQuestion.ON ->
            Result(stringResource(R.string.checkin_remind_on), stringResource(R.string.checkin_remind_on_body, time))

        ReminderQuestion.OFF ->
            Result(
                stringResource(R.string.checkin_remind_off),
                stringResource(R.string.checkin_remind_off_body),
                PattacareIcons.BellOff,
            )

        ReminderQuestion.BLOCKED ->
            Result(
                stringResource(R.string.checkin_remind_blocked),
                stringResource(R.string.checkin_remind_off_body),
                PattacareIcons.BellOff,
            )
    }
}

@Composable
private fun Result(title: String, body: String, icon: Int = PattacareIcons.Bell) =
    Notice(title, body, icon, NoticeTone.Info, Modifier.semantics { liveRegion = LiveRegionMode.Polite })

@Composable
private fun Question(time: String, onAnswer: (Boolean) -> Unit) = Surface(
    Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(
                painterResource(PattacareIcons.Bell),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.checkin_remind_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.checkin_remind_body, time),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Below each other: side by side, "Yes, remind me" breaks on a small phone.
        PrimaryButton(stringResource(R.string.checkin_remind_yes), { onAnswer(true) })
        SecondaryButton(stringResource(R.string.checkin_remind_no), { onAnswer(false) })
    }
}
