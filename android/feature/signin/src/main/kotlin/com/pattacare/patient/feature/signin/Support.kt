package com.pattacare.patient.feature.signin

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.pattacare.patient.core.designsystem.component.PattacareIcons

/**
 * Blocks screenshots and screen recording while this screen is shown, and hides it in the
 * recent-apps view. Used on every screen where a patient types sign-in details.
 */
@Composable
internal fun SecureWindow() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Opens the phone's dialler with the number filled in. The patient still presses call. */
internal fun Context.dial(phone: String) {
    try {
        startActivity(Intent(Intent.ACTION_DIAL, "tel:$phone".toUri()))
    } catch (_: ActivityNotFoundException) {
        // A tablet without a phone app: nothing to open.
    }
}

/** "Need help? Call the hospital". Hidden until the hospital's number is configured. */
@Composable
internal fun HelpRow(hospitalPhone: String?, modifier: Modifier = Modifier) {
    if (hospitalPhone.isNullOrBlank()) return
    val context = LocalContext.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.signin_need_help),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { context.dial(hospitalPhone) }) {
            Icon(painterResource(PattacareIcons.Phone), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(" " + stringResource(R.string.signin_call_hospital), style = MaterialTheme.typography.titleSmall)
        }
    }
}
