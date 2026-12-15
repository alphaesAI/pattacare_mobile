package com.pattacare.patient.feature.readings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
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
import com.pattacare.patient.core.designsystem.component.StatusTag
import com.pattacare.patient.core.designsystem.theme.LocalExtraColors
import com.pattacare.patient.core.model.LatestReading
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.latest
import java.time.Instant
import java.time.ZoneId

/** What the patient can do on the Readings tab. */
internal data class ReadingsActions(
    val onRefresh: () -> Unit = {},
    val onAdd: () -> Unit = {},
    val onCancelAdd: () -> Unit = {},
    val onType: (ReadingType) -> Unit = {},
    val onShowAll: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onDone: () -> Unit = {},
    val onEdited: (Measure) -> Unit = {},
    val onTime: (Instant) -> Unit = {},
    val onSave: (Map<Measure, String>) -> Unit = {},
    val onDelete: (String) -> Unit = {},
)

@Composable
internal fun ReadingsContent(
    state: ReadingsUiState,
    zone: ZoneId,
    actions: ReadingsActions,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            when (val page = state.page) {
                ReadingsPage.Home -> HomeScreen(state, zone, actions)
                is ReadingsPage.Form -> FormScreen(page, state.snapshot?.rules, state.now, zone, actions)
                is ReadingsPage.Saved -> SavedScreen(page, state.now, zone, actions)
                ReadingsPage.History -> HistoryScreen(state, zone, actions)
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(12.dp))
        }
    }
    if (state.choosing) ChooseSheet(actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(state: ReadingsUiState, zone: ZoneId, actions: ReadingsActions) {
    val snapshot = state.snapshot
    // Nothing to show yet: the saved readings are being read, or fetched for the first time.
    if (snapshot == null || (snapshot.readings.isEmpty() && snapshot.refreshedAt == null && state.refreshing)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    Column(Modifier.fillMaxSize()) {
        PullToRefreshBox(state.refreshing, actions.onRefresh, Modifier.weight(1f)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column {
                    Text(
                        stringResource(R.string.readings_title),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        longDay(state.now.atZone(zone).toLocalDate()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Notices(state)
                if (snapshot.readings.isNotEmpty()) {
                    LatestCards(
                        ReadingType.entries.associateWith { snapshot.readings.latest(it) },
                        state.now,
                        zone,
                    )
                    AllReadingsRow(actions.onShowAll)
                } else if (snapshot.refreshedAt != null) {
                    Empty()
                }
                Text(
                    stringResource(R.string.readings_nobody_alerted),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        PrimaryButton(
            stringResource(R.string.readings_add),
            actions.onAdd,
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            icon = PattacareIcons.Plus,
        )
    }
}

@Composable
private fun Notices(state: ReadingsUiState) {
    if (state.refused) {
        Notice(
            stringResource(R.string.readings_refused_title),
            stringResource(R.string.readings_refused_body),
            PattacareIcons.Alert,
            NoticeTone.Problem,
        )
    }
    when {
        state.offline ->
            Notice(
                stringResource(R.string.readings_offline_title),
                stringResource(R.string.readings_offline_body),
                PattacareIcons.WifiOff,
                NoticeTone.Info,
            )

        state.waiting ->
            Notice(
                stringResource(R.string.readings_waiting_title),
                stringResource(R.string.readings_waiting_body),
                PattacareIcons.Cloud,
                NoticeTone.Info,
            )

        state.serviceProblem ->
            Notice(
                stringResource(R.string.readings_service_title),
                stringResource(R.string.readings_service_body),
                PattacareIcons.Alert,
                NoticeTone.Problem,
            )
    }
}

/** Two cards in a row, or one when the patient uses very large text. */
@Composable
private fun LatestCards(latest: Map<ReadingType, LatestReading?>, now: Instant, zone: ZoneId) {
    val columns = if (largeText()) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        latest.entries.chunked(columns).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (type, reading) ->
                    LatestCard(type, reading, now, zone, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun LatestCard(type: ReadingType, latest: LatestReading?, now: Instant, zone: ZoneId, modifier: Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
            // A screen reader reads the whole card in one go.
            .semantics(mergeDescendants = true) {}
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(type.icon, size = 28)
            Text(stringResource(type.label), style = MaterialTheme.typography.titleSmall)
        }
        if (latest == null) {
            Text(
                stringResource(R.string.readings_no_reading),
                style = MaterialTheme.typography.bodyMedium,
                color = quiet,
            )
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                latest.values.text(),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                stringResource(type.unit),
                style = MaterialTheme.typography.bodyMedium,
                color = quiet,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Text(
            whenText(latest.reading.measuredAt, now, zone),
            style = MaterialTheme.typography.bodyMedium,
            color = quiet,
        )
        if (latest.reading.sending == Sending.WAITING) WaitingTag()
    }
}

@Composable
internal fun WaitingTag(modifier: Modifier = Modifier) {
    val extra = LocalExtraColors.current
    StatusTag(
        stringResource(R.string.readings_status_waiting),
        extra.infoContainer,
        extra.info,
        modifier,
        PattacareIcons.Cloud,
    )
}

@Composable
private fun AllReadingsRow(onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(PattacareIcons.List),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Text(
            stringResource(R.string.readings_all_readings),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        NextArrow()
    }
}

@Composable
private fun NextArrow() = Icon(
    painterResource(PattacareIcons.Next),
    contentDescription = null,
    tint = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.size(20.dp),
)

@Composable
private fun Empty() {
    FormCard {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(PattacareIcons.HeartPulse, size = 64)
            Text(
                stringResource(R.string.readings_empty_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.readings_empty_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChooseSheet(actions: ReadingsActions) {
    ModalBottomSheet(
        onDismissRequest = actions.onCancelAdd,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.readings_choose_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            ReadingType.entries.forEach { type -> ChooseRow(type) { actions.onType(type) } }
            QuietButton(stringResource(R.string.readings_cancel), actions.onCancelAdd, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ChooseRow(type: ReadingType, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val detail =
        when (type) {
            ReadingType.BLOOD_PRESSURE -> R.string.readings_choose_bp
            ReadingType.OXYGEN -> R.string.readings_choose_oxygen
            ReadingType.PULSE -> R.string.readings_choose_pulse
            ReadingType.WEIGHT -> R.string.readings_choose_weight
        }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconBadge(type.icon)
        Column(Modifier.weight(1f)) {
            Text(stringResource(type.label), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        NextArrow()
    }
}

private const val LARGE_TEXT = 1.3f

/** Two things side by side no longer fit, so they go below each other. */
@Composable
internal fun largeText(): Boolean = LocalDensity.current.fontScale > LARGE_TEXT
