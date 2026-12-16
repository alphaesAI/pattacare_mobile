package com.pattacare.patient.feature.checkin

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.core.model.CheckInAnswer

/** Everything the screens can ask for. */
data class CheckInActions(
    val onStart: () -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onAnswer: (CheckInAnswer) -> Unit = {},
    val onNext: (CheckInAnswer?) -> Unit = {},
    val onBack: () -> Unit = {},
    val onDose: (String, DoseChoice) -> Unit = { _, _ -> },
    val onChange: (Int) -> Unit = {},
    val onSend: () -> Unit = {},
    val onFinish: () -> Unit = {},
    val onRemind: (Boolean) -> Unit = {},
)

/**
 * The Check-in tab. [onFullScreen] hides the bottom bar while the patient answers, so a tap on the
 * bar cannot end the check-in half way. [startNow]: opened with "Start" on the Today tab
 * or with a reminder.
 */
@Composable
fun CheckInEntry(
    onFullScreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    startNow: Boolean = false,
    onStarted: () -> Unit = {},
    viewModel: CheckInViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    LaunchedEffect(startNow) {
        if (startNow) {
            viewModel.startNow()
            onStarted()
        }
    }
    val home = state.page == CheckInPage.Home
    val setFullScreen by rememberUpdatedState(onFullScreen)
    LaunchedEffect(home) { setFullScreen(!home) }
    DisposableEffect(Unit) { onDispose { setFullScreen(false) } }

    val askPhone =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.remind(yes = true) }

    CheckInContent(
        state,
        CheckInActions(
            onStart = viewModel::start,
            onTryAgain = viewModel::tryAgain,
            onAnswer = viewModel::answer,
            onNext = viewModel::next,
            onBack = viewModel::back,
            onDose = viewModel::chooseDose,
            onChange = viewModel::change,
            onSend = viewModel::send,
            onFinish = viewModel::finish,
            onRemind = { yes ->
                if (yes && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    askPhone.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.remind(yes)
                }
            },
        ),
        modifier,
    )
}
