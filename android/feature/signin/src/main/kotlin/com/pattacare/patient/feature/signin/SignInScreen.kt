package com.pattacare.patient.feature.signin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.designsystem.component.SecondaryButton
import com.pattacare.patient.core.model.SignInProblem
import kotlinx.coroutines.delay

@Composable
internal fun SignInEntry(
    expired: Boolean,
    hospitalPhone: String?,
    onBack: (() -> Unit)?,
    onForgot: () -> Unit,
    viewModel: SignInViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SecureWindow()
    SignInScreen(
        state = state,
        expired = expired,
        hospitalPhone = hospitalPhone,
        now = { System.currentTimeMillis() },
        onBack = onBack,
        number = viewModel.number,
        password = viewModel.password,
        onChangeNumber = viewModel::changeNumber,
        onSignIn = viewModel::signIn,
        onForgot = onForgot,
        onPauseEnded = viewModel::pauseEnded,
    )
}

@Composable
internal fun SignInScreen(
    state: SignInUiState,
    expired: Boolean,
    hospitalPhone: String?,
    now: () -> Long,
    onBack: (() -> Unit)?,
    number: TextFieldState,
    password: TextFieldState,
    onChangeNumber: () -> Unit,
    onSignIn: () -> Unit,
    onForgot: () -> Unit,
    onPauseEnded: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state.failures) {
        if (state.failures > 0) haptics.performHapticFeedback(HapticFeedbackType.Reject)
    }
    if (state.pausedUntil != null) {
        PausedScreen(state.pausedUntil, now, hospitalPhone, onBack, onForgot, onPauseEnded)
        return
    }

    val keyboard = LocalSoftwareKeyboardController.current
    val passwordFocus = remember { FocusRequester() }
    var visible by rememberSaveable { mutableStateOf(false) }
    val submit = {
        keyboard?.hide()
        onSignIn()
    }

    FormPage(
        onBack = onBack,
        bottom = {
            val retry = state.problem == SignInProblem.NoInternet || state.problem == SignInProblem.ServiceProblem
            PrimaryButton(
                text = stringResource(if (retry) R.string.signin_try_again else R.string.signin_sign_in),
                onClick = submit,
                enabled = state.canSubmit(number.text, password.text),
                loading = state.working,
                loadingText = stringResource(R.string.signin_signing_in),
            )
            HelpRow(hospitalPhone)
        },
    ) {
        PageHeading(stringResource(R.string.signin_welcome_back))
        if (expired && state.problem == null) {
            Notice(
                stringResource(R.string.signin_expired_title),
                stringResource(if (state.unsent) R.string.signin_expired_unsent else R.string.signin_expired_body),
                PattacareIcons.Shield,
                NoticeTone.Info,
            )
        }
        ProblemNotice(state.problem)
        if (state.rememberedNumber != null) {
            RememberedNumber(state.rememberedNumber, onChangeNumber)
        }
        FormCard {
            if (state.rememberedNumber == null) {
                HospitalNumberField(
                    state = number,
                    onNext = { passwordFocus.requestFocus() },
                )
            }
            PasswordField(
                state = password,
                visible = visible,
                onToggleVisible = { visible = !visible },
                onDone = submit,
                modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus),
                error = if (state.problem ==
                    SignInProblem.WrongDetails
                ) {
                    stringResource(R.string.signin_wrong_password)
                } else {
                    null
                },
            )
            QuietButton(stringResource(R.string.signin_forgot_password), onForgot)
        }
        SafetyNote(stringResource(R.string.signin_screenshots_off))
    }
}

@Composable
private fun RememberedNumber(number: String, onChange: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(PattacareIcons.IdCard, size = 44)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    stringResource(R.string.signin_hospital_number),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(number, style = MaterialTheme.typography.titleMedium)
            }
            QuietButton(stringResource(R.string.signin_change), onChange)
        }
    }
}

@Composable
private fun PausedScreen(
    pausedUntil: Long,
    now: () -> Long,
    hospitalPhone: String?,
    onBack: (() -> Unit)?,
    onForgot: () -> Unit,
    onEnded: () -> Unit,
) {
    var left by remember { mutableLongStateOf(((pausedUntil - now()) / 1000).coerceAtLeast(0)) }
    LaunchedEffect(pausedUntil) {
        while (true) {
            left = ((pausedUntil - now()) / 1000).coerceAtLeast(0)
            if (left == 0L) {
                onEnded()
                break
            }
            delay(1000)
        }
    }
    val minutes = (left / 60).toInt()
    val seconds = (left % 60).toInt()
    val spoken =
        stringResource(
            R.string.signin_paused_time_spoken,
            pluralStringResource(R.plurals.signin_minutes, minutes, minutes),
            pluralStringResource(R.plurals.signin_seconds, seconds, seconds),
        )

    FormPage(
        onBack = onBack,
        bottom = {
            SecondaryButton(stringResource(R.string.signin_forgot_password), onForgot)
            HelpRow(hospitalPhone)
        },
    ) {
        Spacer(Modifier.height(24.dp))
        IconBadge(
            PattacareIcons.Lock,
            size = 96,
            background = MaterialTheme.colorScheme.errorContainer,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            stringResource(R.string.signin_paused_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.signin_paused_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "%d:%02d".format(minutes, seconds),
            fontSize = 44.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            // Read as words, not as "14 colon 32".
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = spoken },
        )
    }
}
