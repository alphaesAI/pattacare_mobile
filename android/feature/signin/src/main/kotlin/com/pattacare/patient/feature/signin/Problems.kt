package com.pattacare.patient.feature.signin

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.model.SignInProblem

/** Problems about the whole attempt, shown as a message box at the top of the form. */
@Composable
internal fun ProblemNotice(problem: SignInProblem?) {
    val (title, body, icon) =
        when (problem) {
            SignInProblem.NoInternet ->
                Triple(R.string.signin_no_internet_title, R.string.signin_no_internet_body, PattacareIcons.WifiOff)

            SignInProblem.TooManyAttempts ->
                Triple(R.string.signin_too_many_title, R.string.signin_too_many_body, PattacareIcons.Alert)

            SignInProblem.ServiceProblem ->
                Triple(R.string.signin_service_title, R.string.signin_service_body, PattacareIcons.Alert)

            else -> return
        }
    Notice(stringResource(title), stringResource(body), icon, NoticeTone.Problem)
}

/** True for the problems that should make the phone vibrate and keep the patient on the form. */
internal fun SignInProblem.isFormProblem(): Boolean = this !is SignInProblem.Locked
