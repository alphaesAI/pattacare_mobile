package com.pattacare.patient.feature.medicines

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.designsystem.component.SecondaryButton
import com.pattacare.patient.core.designsystem.component.StatusTag
import com.pattacare.patient.core.designsystem.theme.LocalExtraColors
import com.pattacare.patient.core.model.Dose
import com.pattacare.patient.core.model.DoseStatus
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SkipReason
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** One dose: the medicine, its time, its status, and Taken / Skip when it can be answered. */
@Composable
internal fun DoseCard(
    dose: Dose,
    zone: ZoneId,
    onTaken: () -> Unit,
    onSkip: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val due = dose.status == DoseStatus.DUE && dose.canAnswer
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = if (due) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                IconBadge(PattacareIcons.Pill)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(dose.medicine.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    val detail = listOfNotNull(dose.medicine.dose, dose.medicine.instructions).joinToString(" · ")
                    if (detail.isNotEmpty()) {
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusChip(dose, zone, Modifier.padding(top = 6.dp))
                }
                Text(
                    TIME.format(dose.at.atZone(zone)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp, top = 2.dp),
                )
            }
            if (dose.sending == Sending.REFUSED && dose.sendProblem != null) {
                Text(
                    dose.sendProblem!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (dose.status == DoseStatus.MISSED && dose.canAnswer) {
                Text(
                    stringResource(R.string.medicines_missed_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (dose.canAnswer) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (due) {
                        PrimaryButton(stringResource(R.string.medicines_taken), onTaken, Modifier.weight(1f))
                    } else {
                        SecondaryButton(stringResource(R.string.medicines_taken), onTaken, Modifier.weight(1f))
                    }
                    SecondaryButton(stringResource(R.string.medicines_skip), onSkip, Modifier.weight(1f))
                }
            } else if (dose.canUndo) {
                QuietButton(stringResource(R.string.medicines_undo), onUndo)
            }
        }
    }
}

private data class ChipColors(val background: Color, val text: Color)

@Composable
private fun StatusChip(dose: Dose, zone: ZoneId, modifier: Modifier = Modifier) {
    val extra = LocalExtraColors.current
    val answeredAt = dose.answer?.answeredAt?.atZone(zone)?.let(TIME::format).orEmpty()
    val (text, colors) =
        when {
            dose.sending == Sending.WAITING ->
                stringResource(R.string.medicines_status_waiting) to
                    ChipColors(extra.infoContainer, extra.info)

            dose.sending == Sending.REFUSED ->
                stringResource(R.string.medicines_status_refused) to
                    ChipColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)

            else ->
                when (dose.status) {
                    DoseStatus.UPCOMING ->
                        stringResource(R.string.medicines_status_upcoming) to
                            ChipColors(
                                MaterialTheme.colorScheme.surfaceContainerHighest,
                                MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                    DoseStatus.DUE -> stringResource(R.string.medicines_status_due) to
                        ChipColors(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)

                    DoseStatus.TAKEN -> "✓ " + stringResource(R.string.medicines_status_taken, answeredAt) to
                        ChipColors(extra.successContainer, extra.success)

                    DoseStatus.TAKEN_LATE -> "✓ " + stringResource(R.string.medicines_status_taken_late, answeredAt) to
                        ChipColors(extra.successContainer, extra.success)

                    DoseStatus.SKIPPED -> {
                        val reason = dose.answer?.skipReason?.let { stringResource(it.label()) }
                        (
                            reason?.let { stringResource(R.string.medicines_status_skipped_reason, it) }
                                ?: stringResource(R.string.medicines_status_skipped)
                            ) to
                            ChipColors(extra.warningContainer, extra.warning)
                    }

                    DoseStatus.MISSED -> stringResource(R.string.medicines_status_missed) to
                        ChipColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                }
        }
    StatusTag(
        text,
        colors.background,
        colors.text,
        modifier,
        icon = if (dose.sending == Sending.WAITING) PattacareIcons.Cloud else null,
    )
}

internal fun SkipReason.label(): Int = when (this) {
    SkipReason.UNWELL -> R.string.medicines_reason_unwell
    SkipReason.FORGOT -> R.string.medicines_reason_forgot
    SkipReason.RAN_OUT -> R.string.medicines_reason_ran_out
    SkipReason.DOCTOR_STOPPED -> R.string.medicines_reason_doctor_stopped
    SkipReason.OTHER -> R.string.medicines_reason_other
}

/** "Morning", "Afternoon" or "Night" above a group of doses. */
@Composable
internal fun GroupHeading(text: String, icon: Int, modifier: Modifier = Modifier) {
    Row(modifier.semantics { heading() }, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
