package com.pattacare.patient.feature.checkin

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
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
    val photo: PhotoActions = PhotoActions(),
)

/** For the photo of the wound. */
data class PhotoActions(
    val onAgree: () -> Unit = {},
    val onTake: () -> Unit = {},
    /** Null: the camera did not work. */
    val onTaken: (ByteArray?) -> Unit = {},
    val onUse: () -> Unit = {},
    val onSkip: () -> Unit = {},
    val onPhoneSettings: () -> Unit = {},
    val onSend: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onGoOnWithout: () -> Unit = {},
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
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        if (context.mayUseCamera()) viewModel.cameraAllowed()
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

    val askCamera =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), viewModel::openCamera)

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
            photo =
            PhotoActions(
                onAgree = viewModel::agreeToPhotos,
                onTake = {
                    if (context.mayUseCamera()) {
                        viewModel.openCamera(allowed = true)
                    } else {
                        askCamera.launch(Manifest.permission.CAMERA)
                    }
                },
                onTaken = viewModel::photoTaken,
                onUse = viewModel::usePhoto,
                onSkip = viewModel::skipPhoto,
                onPhoneSettings = context::openAppSettings,
                onSend = viewModel::sendPhoto,
                onStop = viewModel::stopSendingPhoto,
                onGoOnWithout = viewModel::goOnWithoutPhoto,
            ),
        ),
        modifier,
    )
}

private fun Context.mayUseCamera() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun Context.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)
