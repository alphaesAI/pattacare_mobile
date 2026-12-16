package com.pattacare.patient.feature.signin

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pattacare.patient.core.data.session.PhoneData
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.SignInProblem
import com.pattacare.patient.core.model.SignInResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

data class SignInUiState(
    /** The number saved on this phone after an earlier sign-in, shown as a card with "Change". */
    val rememberedNumber: String? = null,
    val working: Boolean = false,
    /**
     * Stays until the next try, as in the GOV.UK and NHS form patterns: a message that
     * disappears while the patient is still reading it is confusing.
     */
    val problem: SignInProblem? = null,
    /** When signing in may be tried again, as clock milliseconds. Null when not paused. */
    val pausedUntil: Long? = null,
    /** Goes up by one for each failed attempt, so the screen can vibrate once per failure. */
    val failures: Int = 0,
    /** Answers or readings from before the sign-in ended are still waiting on this phone. */
    val unsent: Boolean = false,
) {
    fun canSubmit(number: CharSequence, password: CharSequence): Boolean =
        InputRules.hospitalNumberLooksRight((rememberedNumber ?: number).toString()) && password.isNotEmpty() &&
            !working
}

@HiltViewModel
class SignInViewModel
@Inject
constructor(
    private val session: SessionRepository,
    phoneData: PhoneData,
    private val clock: Clock,
) : ViewModel() {
    /** What the patient types. Kept here, so it survives screen rotation. */
    val number = TextFieldState()
    val password = TextFieldState()

    private val _state = MutableStateFlow(SignInUiState())
    val state: StateFlow<SignInUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = session.rememberedHospitalNumber()
            _state.update { it.copy(rememberedNumber = saved) }
        }
        viewModelScope.launch {
            phoneData.unsent.collect { unsent -> _state.update { it.copy(unsent = unsent) } }
        }
    }

    /** "Change": type a different hospital number. */
    fun changeNumber() {
        number.clearText()
        _state.update { it.copy(rememberedNumber = null, problem = null) }
    }

    fun pauseEnded() = _state.update { it.copy(pausedUntil = null, problem = null) }

    fun signIn() {
        val current = _state.value
        if (!current.canSubmit(number.text, password.text)) return
        val hospitalNumber = (current.rememberedNumber ?: number.text).toString()
        _state.update { it.copy(working = true, problem = null) }
        viewModelScope.launch {
            when (val result = session.signIn(hospitalNumber, password.text.toString())) {
                is SignInResult.Success -> {
                    password.clearText()
                    _state.update { it.copy(working = false) }
                }

                is SignInResult.Failure -> fail(result.problem)
            }
        }
    }

    private fun fail(problem: SignInProblem) {
        // A wrong password is cleared, so the next try starts fresh. Nothing else is lost.
        if (problem == SignInProblem.WrongDetails) password.clearText()
        _state.update {
            it.copy(
                working = false,
                problem = problem,
                pausedUntil = (problem as? SignInProblem.Locked)?.let { lock ->
                    clock.millis() +
                        lock.seconds * MILLIS
                },
                failures = it.failures + 1,
            )
        }
    }

    private companion object {
        const val MILLIS = 1000L
    }
}
