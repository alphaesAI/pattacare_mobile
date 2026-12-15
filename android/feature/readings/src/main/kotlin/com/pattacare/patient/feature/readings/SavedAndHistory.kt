package com.pattacare.patient.feature.readings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.designsystem.component.SecondaryButton
import com.pattacare.patient.core.designsystem.component.StatusTag
import com.pattacare.patient.core.designsystem.theme.LocalExtraColors
import com.pattacare.patient.core.model.Reading
import com.pattacare.patient.core.model.ReadingSource
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.ui.WaitingTag
import com.pattacare.patient.core.ui.icon
import com.pattacare.patient.core.ui.label
import com.pattacare.patient.core.ui.number
import com.pattacare.patient.core.ui.text
import com.pattacare.patient.core.ui.timeText
import com.pattacare.patient.core.ui.unit
import com.pattacare.patient.core.ui.whenText
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun SavedScreen(page: ReadingsPage.Saved, now: Instant, zone: ZoneId, actions: ReadingsActions) {
    val extra = LocalExtraColors.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(top = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                IconBadge(
                    PattacareIcons.CheckCircle,
                    size = 72,
                    background = extra.successContainer,
                    tint = extra.success,
                )
                Text(
                    stringResource(R.string.readings_saved_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier =
                    Modifier.semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }
            FormCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    IconBadge(page.type.icon)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(page.type.label) + " · " +
                                whenText(page.measuredAt, now, zone, always = true),
                            style = MaterialTheme.typography.bodyMedium,
                            color = quiet,
                        )
                        Text(
                            valueWithUnit(page.type, page.values),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        page.values.pulse?.let {
                            Text(
                                stringResource(R.string.readings_with_pulse, number(it)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = quiet,
                            )
                        }
                        if (page.onPhone) WaitingTag(Modifier.padding(top = 4.dp))
                    }
                }
            }
            page.outOfRangeMessage?.let { message ->
                // The first sentence stands out; the rest says what to do.
                val end = message.indexOf(". ")
                val (title, body) =
                    if (end < 0) message to "" else message.take(end + 1) to message.drop(end + 2)
                Notice(title, body, PattacareIcons.Alert, NoticeTone.Warning)
            }
            Text(
                stringResource(R.string.readings_saved_wrong),
                style = MaterialTheme.typography.bodyMedium,
                color = quiet,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrimaryButton(stringResource(R.string.readings_done), actions.onDone)
            SecondaryButton(stringResource(R.string.readings_add_another), actions.onAdd)
        }
    }
}

@Composable
internal fun HistoryScreen(state: ReadingsUiState, zone: ZoneId, actions: ReadingsActions) {
    val today = state.now.atZone(zone).toLocalDate()
    val days = state.snapshot?.readings.orEmpty().groupBy { it.measuredAt.atZone(zone).toLocalDate() }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PageTitle(stringResource(R.string.readings_all_readings), actions.onBack) }
        for ((day, readings) in days) {
            item(key = "day-$day") {
                Text(
                    dayText(day, today).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading() },
                )
            }
            items(readings, key = { it.id }) { reading ->
                ReadingRow(reading, zone, reading.canDelete(state.now)) { deleting = reading.id }
            }
        }
        item {
            Text(
                if (days.isEmpty()) {
                    stringResource(R.string.readings_empty_title)
                } else {
                    pluralStringResource(R.plurals.readings_last_days, ReadingRepository.DAYS, ReadingRepository.DAYS)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
    val chosen = state.snapshot?.readings.orEmpty().firstOrNull { it.id == deleting }
    if (chosen != null) {
        DeleteDialog(
            chosen,
            onDelete = {
                deleting = null
                actions.onDelete(chosen.id)
            },
            onKeep = { deleting = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingRow(reading: Reading, zone: ZoneId, canDelete: Boolean, onDelete: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBadge(reading.type.icon, size = 40)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Text(
                    stringResource(reading.type.label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = quiet,
                    modifier = Modifier.weight(1f),
                )
                Text(timeText(reading.measuredAt, zone), style = MaterialTheme.typography.titleSmall)
            }
            Text(
                valueWithUnit(reading.type, reading.values),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            reading.values.pulse?.let {
                Text(
                    stringResource(R.string.readings_with_pulse, number(it)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = quiet,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { Tags(reading) }
            reading.sendProblem?.takeIf { reading.sending == Sending.REFUSED }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            if (canDelete) {
                TextButton(onDelete, Modifier.offset(x = (-12).dp)) {
                    Text(
                        stringResource(R.string.readings_delete),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun Tags(reading: Reading) {
    val colors = MaterialTheme.colorScheme
    val extra = LocalExtraColors.current
    when (reading.sending) {
        Sending.WAITING -> WaitingTag()

        Sending.REFUSED ->
            StatusTag(stringResource(R.string.readings_status_refused), colors.errorContainer, colors.onErrorContainer)

        null -> Unit
    }
    if (reading.source == ReadingSource.CLINIC) {
        StatusTag(
            stringResource(R.string.readings_status_hospital),
            colors.surfaceContainerHighest,
            colors.onSurfaceVariant,
        )
    }
    if (reading.outOfRange) {
        StatusTag(stringResource(R.string.readings_status_out), extra.warningContainer, extra.warning)
    }
}

@Composable
private fun DeleteDialog(reading: Reading, onDelete: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = {
            Text(stringResource(R.string.readings_delete_title), style = MaterialTheme.typography.headlineSmall)
        },
        text = {
            Text(
                stringResource(reading.type.label) + ": " + valueWithUnit(reading.type, reading.values),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        confirmButton = {
            PrimaryButton(
                stringResource(R.string.readings_delete),
                onDelete,
                containerColor = MaterialTheme.colorScheme.error,
            )
        },
        dismissButton = { QuietButton(stringResource(R.string.readings_keep), onKeep, Modifier.fillMaxWidth()) },
    )
}
