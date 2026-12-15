package com.pattacare.patient.feature.signin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton

@Composable
internal fun ForgotPasswordScreen(hospitalPhone: String?, onBack: () -> Unit, onHaveCode: () -> Unit) {
    val context = LocalContext.current
    FormPage(
        onBack = onBack,
        title = stringResource(R.string.signin_forgot_password),
        bottom = {
            if (!hospitalPhone.isNullOrBlank()) {
                PrimaryButton(stringResource(R.string.signin_call_hospital), {
                    context.dial(hospitalPhone)
                }, icon = PattacareIcons.Phone)
            }
            QuietButton(stringResource(R.string.signin_have_new_code), onHaveCode)
        },
    ) {
        FormCard {
            NumberedStep(1, stringResource(R.string.signin_forgot_step_1))
            NumberedStep(2, stringResource(R.string.signin_forgot_step_2))
            NumberedStep(3, stringResource(R.string.signin_forgot_step_3))
        }
        Text(
            stringResource(R.string.signin_forgot_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NumberedStep(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(40.dp),
        ) {
            Text(
                number.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.wrapContentSize(Alignment.Center),
            )
        }
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}
