package com.pattacare.patient.feature.today

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.core.ui.show
import kotlinx.coroutines.flow.collectLatest
import java.time.ZoneId

/** The Today tab. The other tabs are opened by the app's frame. */
@Composable
fun TodayEntry(
    onMedicines: () -> Unit,
    onCheckIn: () -> Unit,
    onAddReading: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    // The newest answer takes the bar, so its "Undo" is never hidden behind an earlier one.
    LaunchedEffect(viewModel) {
        viewModel.messages.collectLatest { snackbar.show(it, resources, viewModel::undo) }
    }
    TodayContent(
        state = state,
        // The patient's own time, also when travelling.
        zone = ZoneId.systemDefault(),
        snackbar = snackbar,
        modifier = modifier,
        actions =
        TodayActions(
            onRefresh = viewModel::refresh,
            onTaken = viewModel::taken,
            onSkip = viewModel::askSkip,
            onConfirmSkip = viewModel::skip,
            onCancelSkip = viewModel::cancelSkip,
            onMedicines = onMedicines,
            onCheckIn = onCheckIn,
            onAddReading = onAddReading,
        ),
    )
}
