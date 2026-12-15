package com.pattacare.patient.feature.signin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.designsystem.theme.LocalExtraColors
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.SignInProblem
import kotlinx.coroutines.launch

@Composable
internal fun SetupEntry(onLeave: () -> Unit, viewModel: SetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val done = state.done
    if (done != null) {
        // Setup worked: back must not return to the form.
        BackHandler(onBack = viewModel::openApp)
        SetupDoneScreen(done, onOpen = viewModel::openApp)
        return
    }
    SecureWindow()
    val goBack = { if (!viewModel.back()) onLeave() }
    BackHandler(onBack = goBack)
    SetupScreen(
        state = state,
        onBack = goBack,
        number = viewModel.number,
        code = viewModel.code,
        password = viewModel.password,
        onPaste = viewModel::pasteCode,
        onNext = viewModel::next,
        onFinish = viewModel::finish,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SetupScreen(
    state: SetupUiState,
    onBack: () -> Unit,
    number: TextFieldState,
    code: TextFieldState,
    password: TextFieldState,
    onPaste: (String) -> Unit,
    onNext: () -> Unit,
    onFinish: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state.failures) {
        if (state.failures > 0) haptics.performHapticFeedback(HapticFeedbackType.Reject)
    }
    val keyboard = LocalSoftwareKeyboardController.current
    var showWhere by rememberSaveable { mutableStateOf(false) }

    FormPage(
        onBack = onBack,
        title = stringResource(R.string.signin_setup_title),
        bottom = {
            if (state.step == 1) {
                PrimaryButton(
                    stringResource(R.string.signin_next),
                    onNext,
                    enabled = SetupUiState.detailsComplete(number.text, code.text),
                )
                SafetyNote(stringResource(R.string.signin_screenshots_off))
            } else {
                PrimaryButton(
                    text = stringResource(R.string.signin_finish_setup),
                    onClick = {
                        keyboard?.hide()
                        onFinish()
                    },
                    enabled = SetupUiState.passwordOk(password.text),
                    loading = state.working,
                    loadingText = stringResource(R.string.signin_setting_up),
                )
                SafetyNote(stringResource(R.string.signin_password_not_kept))
            }
        },
    ) {
        Text(
            stringResource(R.string.signin_step_of, state.step, SetupUiState.STEPS),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        LinearProgressIndicator(
            progress = { state.step / SetupUiState.STEPS.toFloat() },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        ProblemNotice(state.problem)
        if (state.step == 1) {
            DetailsStep(state, number, code, onPaste, onNext, onWhere = { showWhere = true })
        } else {
            PasswordStep(state, password, onFinish)
        }
    }
    if (showWhere) {
        ModalBottomSheet(onDismissRequest = {
            showWhere = false
        }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            WhereToFind(onDone = { showWhere = false })
        }
    }
}

@Composable
private fun DetailsStep(
    state: SetupUiState,
    number: TextFieldState,
    code: TextFieldState,
    onPaste: (String) -> Unit,
    onNext: () -> Unit,
    onWhere: () -> Unit,
) {
    val codeFocus = remember { FocusRequester() }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val wrong = state.problem == SignInProblem.WrongDetails

    PageHeading(stringResource(R.string.signin_setup_details_title))
    FormCard {
        HospitalNumberField(
            state = number,
            onNext = { codeFocus.requestFocus() },
            modifier = Modifier.fillMaxWidth(),
            error = if (wrong) stringResource(R.string.signin_wrong_code) else null,
        )
        QuietButton(stringResource(R.string.signin_where_to_find), onWhere, modifier = Modifier.padding(top = 0.dp))
        CodeField(
            state = code,
            onNext = onNext,
            modifier = Modifier.focusRequester(codeFocus),
            error = if (wrong) "" else null,
        )
        OutlinedButton(
            onClick = {
                scope.launch {
                    val text =
                        clipboard
                            .getClipEntry()
                            ?.clipData
                            ?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)
                            ?.text
                    if (text != null) onPaste(text.toString())
                }
            },
            shape = RoundedCornerShape(10.dp),
        ) {
            Icon(painterResource(PattacareIcons.Paste), contentDescription = null, modifier = Modifier.size(18.dp))
            Text("  " + stringResource(R.string.signin_paste_code), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun PasswordStep(state: SetupUiState, password: TextFieldState, onFinish: () -> Unit) {
    var visible by rememberSaveable { mutableStateOf(true) }
    val notAllowed = state.problem as? SignInProblem.PasswordNotAllowed

    PageHeading(stringResource(R.string.signin_setup_password_title))
    Text(
        stringResource(R.string.signin_setup_password_body),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FormCard {
        PasswordField(
            state = password,
            visible = visible,
            onToggleVisible = { visible = !visible },
            onDone = onFinish,
            modifier = Modifier.fillMaxWidth(),
            label = stringResource(R.string.signin_new_password),
            isNew = true,
            error =
            notAllowed?.let {
                it.message.ifBlank { null } ?: stringResource(R.string.signin_password_not_allowed)
            },
        )
        PasswordRule(met = SetupUiState.passwordOk(password.text))
    }
}

/** A live tick that turns green when the password is long enough. */
@Composable
private fun PasswordRule(met: Boolean) {
    val success = LocalExtraColors.current.success
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            painterResource(PattacareIcons.CheckCircle),
            contentDescription = null,
            tint = if (met) success else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            stringResource(R.string.signin_password_rule),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (met) FontWeight.SemiBold else FontWeight.Normal,
            color = if (met) success else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WhereToFind(onDone: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 22.dp).padding(bottom = 16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PageHeading(stringResource(R.string.signin_find_title))
        Text(
            stringResource(R.string.signin_find_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // A drawn example of discharge papers, with the number highlighted. Made-up details only.
        Surface(
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val small = MaterialTheme.typography.bodySmall
                Text(stringResource(R.string.signin_find_example_heading), style = small, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.signin_find_example_name), style = small)
                Text(
                    buildAnnotatedString {
                        append(stringResource(R.string.signin_find_example_number_label) + " ")
                        withStyle(
                            SpanStyle(
                                background = Color(0xFFFFE9A8),
                                color = Color(0xFF14202B),
                                fontWeight = FontWeight.Bold,
                            ),
                        ) {
                            append(" " + stringResource(R.string.signin_find_example_number) + " ")
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(stringResource(R.string.signin_find_example_date), style = small)
            }
        }
        Text(
            stringResource(R.string.signin_find_cant),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrimaryButton(stringResource(R.string.signin_got_it), onDone)
    }
}

@Composable
internal fun SetupDoneScreen(patient: Patient, onOpen: () -> Unit) {
    val extra = LocalExtraColors.current
    FormPage(
        onBack = null,
        bottom = { PrimaryButton(stringResource(R.string.signin_open_app), onOpen) },
    ) {
        Spacer(Modifier.height(48.dp))
        IconBadge(
            PattacareIcons.CheckCircle,
            size = 120,
            background = extra.successContainer,
            tint = extra.success,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        val name = patient.firstName
        Text(
            if (name.isBlank()) {
                stringResource(
                    R.string.signin_done_title_no_name,
                )
            } else {
                stringResource(R.string.signin_done_title, name)
            },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.signin_done_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
