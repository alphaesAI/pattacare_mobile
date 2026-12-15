package com.pattacare.patient.feature.medicines

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.model.Dose
import com.pattacare.patient.core.model.DoseStatus
import com.pattacare.patient.core.model.SkipReason
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the patient can do on the Medicines screen. */
internal data class MedicinesActions(
    val onRefresh: () -> Unit = {},
    val onTaken: (String) -> Unit = {},
    val onSkip: (String) -> Unit = {},
    val onConfirmSkip: (String, SkipReason?) -> Unit = { _, _ -> },
    val onCancelSkip: () -> Unit = {},
    val onUndo: (String) -> Unit = {},
    val onTurnOnReminders: () -> Unit = {},
    val onNotNow: () -> Unit = {},
    val onOpenNotificationSettings: () -> Unit = {},
    val onShowAll: () -> Unit = {},
)

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private const val AFTERNOON_FROM = 12
private const val NIGHT_FROM = 17

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MedicinesScreen(
    state: MedicinesUiState,
    actions: MedicinesActions,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val today = state.today
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            today == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))

            else ->
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = actions.onRefresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        item {
                            Column {
                                Text(
                                    stringResource(R.string.medicines_title),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() },
                                )
                                Text(
                                    DAY.format(today.day),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        item { Prompts(state, actions) }
                        if (today.medicines.isEmpty()) {
                            item { Empty() }
                        } else {
                            if (today.doses.isNotEmpty()) item { Summary(today.doses, today.zone) }
                            val groups = today.doses.groupBy { groupOf(it, today.zone) }
                            for ((group, doses) in groups) {
                                item(key = "g$group") {
                                    GroupHeading(stringResource(group.label), group.icon, Modifier.padding(top = 4.dp))
                                }
                                items(doses, key = { it.id }) { dose ->
                                    DoseCard(
                                        dose,
                                        today.zone,
                                        onTaken = { actions.onTaken(dose.id) },
                                        onSkip = { actions.onSkip(dose.id) },
                                        onUndo = { actions.onUndo(dose.id) },
                                    )
                                }
                            }
                            item {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    QuietButton(stringResource(R.string.medicines_all_medicines), actions.onShowAll)
                                }
                            }
                        }
                    }
                }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
    val skipping = state.skipping?.let { id -> today?.doses?.firstOrNull { it.id == id } }
    if (skipping != null) SkipSheet(skipping, actions)
}

@Composable
private fun Prompts(state: MedicinesUiState, actions: MedicinesActions) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (state.prompt) {
            ReminderPrompt.ASK ->
                FormCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(PattacareIcons.Bell)
                        Spacer(Modifier.padding(6.dp))
                        Text(
                            stringResource(R.string.medicines_ask_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        stringResource(R.string.medicines_ask_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PrimaryButton(
                        stringResource(R.string.medicines_ask_yes),
                        actions.onTurnOnReminders,
                        Modifier.fillMaxWidth(),
                    )
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        QuietButton(stringResource(R.string.medicines_not_now), actions.onNotNow)
                    }
                }

            ReminderPrompt.OFF ->
                Column {
                    Notice(
                        stringResource(R.string.medicines_off_title),
                        stringResource(R.string.medicines_off_body),
                        PattacareIcons.BellOff,
                        NoticeTone.Problem,
                    )
                    QuietButton(stringResource(R.string.medicines_turn_on), actions.onOpenNotificationSettings)
                }

            else -> Unit
        }
        if (state.offline || (state.today?.waiting ?: 0) > 0) {
            Notice(
                stringResource(R.string.medicines_offline_title),
                stringResource(R.string.medicines_offline_body),
                PattacareIcons.WifiOff,
                NoticeTone.Info,
            )
        } else if (state.serviceProblem) {
            Notice(
                stringResource(R.string.medicines_service_title),
                stringResource(R.string.medicines_service_body),
                PattacareIcons.Alert,
                NoticeTone.Problem,
            )
        }
    }
}

@Composable
private fun Summary(doses: List<Dose>, zone: java.time.ZoneId) {
    val taken = doses.count { it.status == DoseStatus.TAKEN || it.status == DoseStatus.TAKEN_LATE }
    val next = doses.firstOrNull {
        it.answer == null &&
            (it.status == DoseStatus.UPCOMING || it.status == DoseStatus.DUE)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SummaryTile(
            stringResource(R.string.medicines_taken_count, taken, doses.size),
            stringResource(R.string.medicines_taken_today),
            Modifier.weight(1f),
        )
        SummaryTile(
            next?.let { TIME.format(it.at.atZone(zone)) } ?: "✓",
            stringResource(
                when {
                    next == null -> R.string.medicines_none_left
                    next.status == DoseStatus.DUE -> R.string.medicines_next_dose_due
                    else -> R.string.medicines_next_dose
                },
            ),
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun SummaryTile(big: String, small: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(big, style = MaterialTheme.typography.headlineSmall)
        Text(small, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private enum class Group(val label: Int, val icon: Int) {
    MORNING(R.string.medicines_morning, PattacareIcons.Sun),
    AFTERNOON(R.string.medicines_afternoon, PattacareIcons.Sun),
    NIGHT(R.string.medicines_night, PattacareIcons.Moon),
}

private fun groupOf(dose: Dose, zone: java.time.ZoneId): Group {
    val hour = dose.at.atZone(zone).hour
    return when {
        hour < AFTERNOON_FROM -> Group.MORNING
        hour < NIGHT_FROM -> Group.AFTERNOON
        else -> Group.NIGHT
    }
}

@Composable
private fun Empty() {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(PattacareIcons.Pill, size = 96)
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.medicines_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics {
                heading()
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.medicines_empty_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SkipSheet(dose: Dose, actions: MedicinesActions) {
    var reason by rememberSaveable(dose.id) { mutableStateOf<SkipReason?>(null) }
    ModalBottomSheet(
        onDismissRequest = actions.onCancelSkip,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.medicines_skip_title, dose.medicine.name),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.medicines_skip_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkipReason.entries.forEach { option ->
                    val selected = reason == option
                    val colors = MaterialTheme.colorScheme
                    val background = if (selected) colors.primaryContainer else colors.surfaceContainerLow
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                background,
                                RoundedCornerShape(14.dp),
                            ).selectable(selected = selected, role = Role.RadioButton) {
                                reason =
                                    if (selected) null else option
                            }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Text(
                            stringResource(option.label()),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 12.dp),
                        )
                    }
                }
            }
            PrimaryButton(stringResource(R.string.medicines_skip_confirm), {
                actions.onConfirmSkip(dose.id, reason)
            }, Modifier.fillMaxWidth())
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                QuietButton(stringResource(R.string.medicines_cancel), actions.onCancelSkip)
            }
        }
    }
}

/** The bar at the bottom for "Marked as taken · Undo" and other short messages. */
@Composable
internal fun rememberSnackbar() = remember { SnackbarHostState() }
