package com.pattacare.patient.feature.medicines

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.core.model.DoseAnswer

/** The Medicines tab. */
@Composable
fun MedicinesEntry(modifier: Modifier = Modifier, viewModel: MedicinesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbar = rememberSnackbar()
    var showAll by rememberSaveable { mutableStateOf(false) }

    // Coming back from the phone's settings: check the permissions again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.checkReminders() }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            when (message) {
                is MedicinesMessage.Answered -> {
                    val text =
                        when {
                            message.savedOnPhone -> resources.getString(R.string.medicines_saved_on_phone)
                            message.answer == DoseAnswer.TAKEN -> resources.getString(R.string.medicines_marked_taken)
                            else -> resources.getString(R.string.medicines_marked_skipped)
                        }
                    val result = snackbar.showSnackbar(
                        text,
                        resources.getString(R.string.medicines_undo),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.undo(message.doseId)
                }

                is MedicinesMessage.Refused -> snackbar.showSnackbar(message.text, duration = SnackbarDuration.Long)

                MedicinesMessage.Undone -> snackbar.showSnackbar(resources.getString(R.string.medicines_undone))

                MedicinesMessage.UndoNeedsInternet -> snackbar.showSnackbar(
                    resources.getString(R.string.medicines_undo_needs_internet),
                )
            }
        }
    }

    val askNotifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.remindersAnswered() }

    fun openNotificationSettings() {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    when {
        state.prompt == ReminderPrompt.EXACT ->
            ExactTimesScreen(
                onOpenSetting = {
                    viewModel.exactTimesAnswered()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                "package:${context.packageName}".toUri(),
                            )
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
                onNotNow = viewModel::exactTimesAnswered,
                modifier = modifier,
            )

        showAll && state.today != null -> {
            BackHandler { showAll = false }
            AllMedicinesScreen(state.today!!.medicines, state.today!!.zone, onBack = {
                showAll = false
            }, modifier = modifier)
        }

        else ->
            MedicinesScreen(
                state = state,
                snackbar = snackbar,
                modifier = modifier,
                actions =
                MedicinesActions(
                    onRefresh = viewModel::refresh,
                    onTaken = viewModel::taken,
                    onSkip = viewModel::askSkip,
                    onConfirmSkip = viewModel::skip,
                    onCancelSkip = viewModel::cancelSkip,
                    onUndo = viewModel::undo,
                    onTurnOnReminders = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.remindersAnswered()
                            openNotificationSettings()
                        }
                    },
                    onNotNow = viewModel::remindersAnswered,
                    onOpenNotificationSettings = ::openNotificationSettings,
                    onShowAll = { showAll = true },
                ),
            )
    }
}
