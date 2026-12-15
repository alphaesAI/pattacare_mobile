package com.pattacare.patient.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.medicines.MedicinesToday
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.ui.Hero
import com.pattacare.patient.core.ui.SkipSheet
import com.pattacare.patient.core.ui.greeting
import com.pattacare.patient.core.ui.longDay
import java.time.ZoneId

/** What the patient can do on the Today tab. */
internal data class TodayActions(
    val onRefresh: () -> Unit = {},
    val onTaken: (String) -> Unit = {},
    val onSkip: (String) -> Unit = {},
    val onConfirmSkip: (String, SkipReason?) -> Unit = { _, _ -> },
    val onCancelSkip: () -> Unit = {},
    val onMedicines: () -> Unit = {},
    val onCheckIn: () -> Unit = {},
    val onAddReading: () -> Unit = {},
)

/** Before the first day and after a long time, "day 400" helps nobody. The same as in the check-in. */
private val SURGERY_DAYS = 1..90

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayContent(
    state: TodayUiState,
    zone: ZoneId,
    actions: TodayActions,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val medicines = state.medicines
    val readings = state.readings
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        if (medicines == null || readings == null) {
            val loading = stringResource(R.string.today_loading)
            Box(Modifier.fillMaxSize().semantics { contentDescription = loading }, Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Surface
        }
        Box {
            PullToRefreshBox(state.refreshing, actions.onRefresh, Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Top(state, zone)
                    Column(
                        // The space at the end keeps the last line above the bar with "Undo".
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(STEP_GAP),
                    ) {
                        Notices(state)
                        Road(state, medicines, readings, zone, actions)
                        Text(
                            stringResource(R.string.today_unwell),
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))
        }
    }
    val skipping = state.skipping?.let { id -> medicines?.doses?.firstOrNull { it.id == id } }
    if (skipping != null) {
        SkipSheet(
            skipping.id,
            skipping.medicine.name,
            onConfirm = { actions.onConfirmSkip(skipping.id, it) },
            onCancel = actions.onCancelSkip,
        )
    }
}

@Composable
private fun Top(state: TodayUiState, zone: ZoneId) {
    val here = state.now.atZone(zone)
    Hero(
        greeting(here.toLocalTime(), state.firstName),
        state.surgeryDay?.takeIf { it in SURGERY_DAYS }?.let { stringResource(R.string.today_surgery_day, it) },
        beside = longDay(here.toLocalDate()),
        strong =
        when (val line = headline(state.medicines, state.checkIn)) {
            is Headline.ToDo -> pluralStringResource(R.plurals.today_to_do, line.count, line.count)
            Headline.DoneForNow -> stringResource(R.string.today_done_now)
            Headline.DoneForToday -> stringResource(R.string.today_done_today)
            Headline.Nothing -> stringResource(R.string.today_nothing)
            null -> null
        },
    )
}

@Composable
private fun Notices(state: TodayUiState) {
    when {
        state.offline ->
            Notice(
                stringResource(R.string.today_offline_title),
                stringResource(R.string.today_offline_body),
                PattacareIcons.WifiOff,
                NoticeTone.Info,
            )

        state.serviceProblem ->
            Notice(
                stringResource(R.string.today_service_title),
                stringResource(R.string.today_service_body),
                PattacareIcons.Alert,
                NoticeTone.Problem,
            )

        // While it is being sent straight away, a notice would only flash.
        state.waiting && !state.refreshing ->
            Notice(
                stringResource(R.string.today_waiting_title),
                stringResource(R.string.today_waiting_body),
                PattacareIcons.Cloud,
                NoticeTone.Info,
            )
    }
}

/** The day as a road with three stops. */
@Composable
private fun Road(
    state: TodayUiState,
    medicines: MedicinesToday,
    readings: ReadingsSnapshot,
    zone: ZoneId,
    actions: TodayActions,
) {
    val card = medicines.card()
    Stop(
        when {
            card is MedicineCard.Answer -> StopKind.NOW
            card is MedicineCard.AllAnswered || (card is MedicineCard.Next && card.answered) -> StopKind.DONE
            else -> StopKind.PLAIN
        },
    ) { MedicineStop(card, medicines.zone, state.refreshing, actions) }
    Stop(
        when (state.checkIn) {
            is CheckInToday.Ready -> StopKind.NOW
            is CheckInToday.Done -> StopKind.DONE
            else -> StopKind.PLAIN
        },
    ) { CheckInStop(state.checkIn, actions.onCheckIn) }
    Stop(StopKind.PLAIN, last = true) { ReadingsStop(readings, state, zone, actions.onAddReading) }
}
