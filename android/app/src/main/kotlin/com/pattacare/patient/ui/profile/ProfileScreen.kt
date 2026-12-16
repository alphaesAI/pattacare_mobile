package com.pattacare.patient.ui.profile

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.BuildConfig
import com.pattacare.patient.R
import com.pattacare.patient.core.data.checkin.PhotoSharing
import com.pattacare.patient.core.designsystem.PattacareLogo
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.designsystem.component.SecondaryButton
import com.pattacare.patient.core.designsystem.theme.LocalExtraColors
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.ServerStatus
import com.pattacare.patient.core.reminders.CheckInReminder

@Composable
fun ProfileScreen(viewModel: ProfileViewModel = hiltViewModel()) {
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val patient by viewModel.patient.collectAsStateWithLifecycle()
    val unsent by viewModel.unsent.collectAsStateWithLifecycle()
    val reminder by viewModel.reminder.collectAsStateWithLifecycle()
    val photoSharing by viewModel.photoSharing.collectAsStateWithLifecycle()
    val blocked by viewModel.remindersBlocked.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.checkReminders() }
    ProfileContent(
        reminder = reminder,
        remindersBlocked = blocked,
        reminderActions =
        ReminderActions(
            onSwitch = viewModel::setReminder,
            onTime = viewModel::setReminderTime,
            onPhoneSettings = context::openNotificationSettings,
        ),
        patient = patient,
        connection = connection,
        unsent = unsent,
        onRetry = viewModel::check,
        onSignOut = viewModel::signOut,
        photoSharing = photoSharing,
        onPhotoSharing = viewModel::setPhotoSharing,
    )
}

private fun Context.openNotificationSettings() = startActivity(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

@Composable
fun ProfileContent(
    patient: Patient?,
    connection: ConnectionState,
    onRetry: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    unsent: Boolean = false,
    reminder: CheckInReminder = CheckInReminder(),
    remindersBlocked: Boolean = false,
    reminderActions: ReminderActions = ReminderActions(),
    photoSharing: PhotoSharing = PhotoSharing(),
    onPhotoSharing: (Boolean) -> Unit = {},
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PattacareLogo(Modifier.size(36.dp))
            Text(
                text = stringResource(R.string.tab_profile),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
        }
        if (patient != null) PatientCard(patient)
        CheckInReminderCard(reminder, remindersBlocked, reminderActions)
        // Only after the patient was asked: the check-in explains it first.
        photoSharing.agreedAt?.let { PhotoSharingCard(it, photoSharing.on, onPhotoSharing) }
        FormCard {
            InfoRow(stringResource(R.string.profile_app_version_label), BuildConfig.VERSION_NAME)
            ConnectionRow(connection, onRetry)
        }
        Spacer(Modifier.weight(1f, fill = false))
        SecondaryButton(
            text = stringResource(R.string.sign_out),
            onClick = { confirming = true },
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (confirming) {
        SignOutDialog(
            unsent = unsent,
            onConfirm = {
                confirming = false
                onSignOut()
            },
            onDismiss = { confirming = false },
        )
    }
}

@Composable
private fun PatientCard(patient: Patient) {
    FormCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(56.dp),
            ) {
                Text(
                    patient.firstName.take(1).uppercase(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Column {
                Text(patient.name, style = MaterialTheme.typography.titleLarge)
                patient.hospitalNumber?.let {
                    Text(
                        stringResource(R.string.profile_hospital_number, it),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ConnectionRow(connection: ConnectionState, onRetry: () -> Unit) {
    val offline = connection == ConnectionState.Known(ServerStatus.Offline)
    val (text, color) =
        when (connection) {
            ConnectionState.Checking -> stringResource(R.string.profile_server_checking) to
                MaterialTheme.colorScheme.onSurfaceVariant

            is ConnectionState.Known ->
                when (val status = connection.status) {
                    is ServerStatus.Online -> stringResource(R.string.profile_server_online, status.version) to
                        LocalExtraColors.current.success

                    ServerStatus.Offline -> stringResource(R.string.profile_server_offline) to
                        MaterialTheme.colorScheme.error
                }
        }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.profile_connection_label), style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (connection is ConnectionState.Known) {
                    Icon(
                        painterResource(if (offline) PattacareIcons.Alert else PattacareIcons.CheckCircle),
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text,
                    style = MaterialTheme.typography.titleSmall,
                    color = color,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (offline) QuietButton(stringResource(R.string.profile_server_retry), onRetry)
    }
}

@Composable
private fun SignOutDialog(unsent: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sign_out_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (unsent) {
                    Notice(
                        stringResource(R.string.sign_out_unsent_title),
                        stringResource(R.string.sign_out_unsent_body),
                        PattacareIcons.Alert,
                        NoticeTone.Warning,
                    )
                }
                Text(stringResource(R.string.sign_out_body), style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = {
            PrimaryButton(
                text = stringResource(R.string.sign_out),
                onClick = onConfirm,
                containerColor = MaterialTheme.colorScheme.error,
            )
        },
        dismissButton = {
            QuietButton(stringResource(R.string.stay_signed_in), onDismiss, modifier = Modifier.fillMaxWidth())
        },
    )
}
