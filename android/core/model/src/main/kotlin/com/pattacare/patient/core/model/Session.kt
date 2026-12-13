package com.pattacare.patient.core.model

/** Whether a patient is signed in on this phone. */
sealed interface SessionState {
    /** Reading the saved sign-in from the phone, at app start. */
    data object Loading : SessionState

    data class SignedOut(
        /** True when the app signed the patient out because the session ended. */
        val expired: Boolean = false,
    ) : SessionState

    data object SignedIn : SessionState
}

/** Why a sign-in or setup did not work. The screens turn these into words. */
sealed interface SignInProblem {
    /** Hospital number, code or password not correct. Never says which one. */
    data object WrongDetails : SignInProblem

    /** Too many wrong passwords; signing in is paused. */
    data class Locked(val seconds: Long) : SignInProblem

    /** Too many attempts from this phone in a short time. */
    data object TooManyAttempts : SignInProblem

    /** The password cannot be used. [message] says why, from the backend. */
    data class PasswordNotAllowed(val message: String) : SignInProblem

    data object NoInternet : SignInProblem

    /** The service is down or answered something unexpected. */
    data object ServiceProblem : SignInProblem
}

/** The result of a sign-in or setup. */
sealed interface SignInResult {
    data class Success(val patient: Patient) : SignInResult

    data class Failure(val problem: SignInProblem) : SignInResult
}
