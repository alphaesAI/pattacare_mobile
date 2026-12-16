package com.pattacare.patient.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pattacare.patient.R
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.designsystem.component.SecondaryButton
import com.pattacare.patient.core.reminders.CheckInReminder
import com.pattacare.patient.core.reminders.CheckInReminderPlanner
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("H:mm")

/** What the card can ask for. */
data class ReminderActions(
    val onSwitch: (Boolean) -> Unit = {},
    val onTime: (LocalTime) -> Unit = {},
    val onPhoneSettings: () -> Unit = {},
)

/** The daily check-in reminder: on or off, and its time. [blocked]: the phone shows no notifications. */
@Composable
internal fun CheckInReminderCard(reminder: CheckInReminder, blocked: Boolean, actions: ReminderActions) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    FormCard {
        Row(
            // The whole row switches, so the patient does not have to hit the small switch.
            Modifier.fillMaxWidth().toggleable(reminder.on, role = Role.Switch, onValueChange = actions.onSwitch),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.checkin_reminder_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                MutedText(
                    stringResource(if (reminder.on) R.string.checkin_reminder_on else R.string.checkin_reminder_off),
                )
            }
            Switch(reminder.on, onCheckedChange = null)
        }
        when {
            !reminder.on -> Unit

            blocked -> {
                Notice(
                    stringResource(R.string.checkin_reminder_blocked_title),
                    stringResource(R.string.checkin_reminder_blocked_body),
                    PattacareIcons.BellOff,
                    NoticeTone.Problem,
                )
                PrimaryButton(stringResource(R.string.checkin_reminder_settings), actions.onPhoneSettings)
            }

            else -> {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painterResource(PattacareIcons.Clock),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        MutedText(stringResource(R.string.checkin_reminder_time))
                        Text(TIME.format(reminder.time), style = MaterialTheme.typography.titleLarge)
                    }
                    QuietButton(stringResource(R.string.checkin_reminder_change), { choosing = true })
                }
                MutedText(secondReminder())
            }
        }
    }
    if (choosing) {
        TimeSheet(
            reminder.time,
            onSave = {
                choosing = false
                actions.onTime(it)
            },
            onCancel = { choosing = false },
        )
    }
}

@Composable
private fun secondReminder() =
    stringResource(R.string.checkin_reminder_second, TIME.format(CheckInReminderPlanner.SECOND))

@Composable
private fun MutedText(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeSheet(time: LocalTime, onSave: (LocalTime) -> Unit, onCancel: () -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(time) }
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.checkin_reminder_when),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            MutedText(secondReminder())
            BoxWithConstraints {
                // Very large text: fewer columns, so "10:00" never breaks.
                val columns = if (maxWidth / LocalDensity.current.fontScale < THREE_TIMES) 2 else 3
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CheckInReminderPlanner.TIMES.chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { TimeButton(it, it == chosen, Modifier.weight(1f)) { chosen = it } }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            PrimaryButton(stringResource(R.string.checkin_reminder_save), { onSave(chosen) })
            SecondaryButton(stringResource(R.string.checkin_reminder_cancel), onCancel)
        }
    }
}

@Composable
private fun TimeButton(time: LocalTime, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) colors.primaryContainer else colors.surface,
        border = BorderStroke(2.dp, if (selected) colors.primary else colors.outlineVariant),
    ) {
        Box(Modifier.heightIn(min = 56.dp), Alignment.Center) {
            Text(
                TIME.format(time),
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) colors.primary else colors.onSurface,
                softWrap = false,
            )
        }
    }
}

private val THREE_TIMES = 240.dp
