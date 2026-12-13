package com.pattacare.patient.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.BuildConfig
import com.pattacare.patient.R
import com.pattacare.patient.core.designsystem.PattacareLogo
import com.pattacare.patient.core.model.ServerStatus

@Composable
fun ProfileScreen(viewModel: ProfileViewModel = hiltViewModel()) {
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    ProfileContent(connection = connection, onRetry = viewModel::check)
}

@Composable
fun ProfileContent(connection: ConnectionState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PattacareLogo(Modifier.size(40.dp))
            Text(
                text = stringResource(R.string.tab_profile),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
        }
        Text(
            stringResource(R.string.profile_app_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodyLarge,
        )
        val message =
            when (connection) {
                ConnectionState.Checking -> stringResource(R.string.profile_server_checking)

                is ConnectionState.Known ->
                    when (val status = connection.status) {
                        is ServerStatus.Online -> stringResource(R.string.profile_server_online, status.version)
                        ServerStatus.Offline -> stringResource(R.string.profile_server_offline)
                    }
            }
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color =
            if (connection == ConnectionState.Known(ServerStatus.Offline)) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (connection == ConnectionState.Known(ServerStatus.Offline)) {
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.profile_server_retry)) }
        }
    }
}
