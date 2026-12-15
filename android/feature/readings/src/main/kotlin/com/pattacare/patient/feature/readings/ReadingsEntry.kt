package com.pattacare.patient.feature.readings

import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZoneId

/**
 * The Readings tab. [onFullScreen] hides the bottom bar while the patient types a reading or looks
 * at the list, so a tap on the bar cannot lose a half-typed reading. [addNow]:
 * opened with "Add a reading" on the Today tab.
 */
@Composable
fun ReadingsEntry(
    onFullScreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    addNow: Boolean = false,
    onAdding: () -> Unit = {},
    viewModel: ReadingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(addNow) {
        if (addNow) {
            viewModel.choose()
            onAdding()
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbar.showSnackbar(
                when (message) {
                    ReadingsMessage.Deleted -> resources.getString(R.string.readings_deleted)
                    ReadingsMessage.DeleteNeedsInternet -> resources.getString(R.string.readings_delete_needs_internet)
                    is ReadingsMessage.Refused -> message.text
                },
            )
        }
    }

    val home = state.page == ReadingsPage.Home
    val setFullScreen by rememberUpdatedState(onFullScreen)
    LaunchedEffect(home) { setFullScreen(!home) }
    DisposableEffect(Unit) { onDispose { setFullScreen(false) } }
    BackHandler(enabled = !home, onBack = viewModel::back)

    ReadingsContent(
        state = state,
        // The patient's own time, also when travelling.
        zone = ZoneId.systemDefault(),
        snackbar = snackbar,
        modifier = modifier,
        actions =
        ReadingsActions(
            onRefresh = viewModel::refresh,
            onAdd = viewModel::choose,
            onCancelAdd = viewModel::cancelChoose,
            onType = viewModel::open,
            onShowAll = viewModel::showHistory,
            onBack = viewModel::back,
            onDone = viewModel::home,
            onEdited = viewModel::edited,
            onTime = viewModel::changeTime,
            onSave = viewModel::save,
            onDelete = viewModel::delete,
        ),
    )
}
