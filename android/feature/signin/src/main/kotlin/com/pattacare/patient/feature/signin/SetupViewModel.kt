package com.pattacare.patient.feature.signin

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.SignInProblem
import com.pattacare.patient.core.model.SignInResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SetupUiState(
    val step: Int = 1,
    val working: Boolean = false,
    val problem: SignInProblem? = null,
    val failures: Int = 0,
    /** Set when setup worked: the "You're all set" screen shows. */
    val done: Patient? = null,
) {
    companion object {
        const val STEPS = 2

        fun detailsComplete(number: CharSequence, code: CharSequence): Boolean =
            InputRules.hospitalNumberLooksRight(number.toString()) && InputRules.codeComplete(code.toString())

        fun passwordOk(password: CharSequence): Boolean = InputRules.passwordLongEnough(password.toString())
    }
}

@HiltViewModel
class SetupViewModel
@Inject
constructor(private val session: SessionRepository) : ViewModel() {
    /** What the patient types. Kept here, so it survives screen rotation. */
    val number = TextFieldState()
    val code = TextFieldState()
    val password = TextFieldState()

    private val _state = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    private fun detailsComplete() = SetupUiState.detailsComplete(number.text, code.text)

    /** "Paste code": finds the code in a copied message. */
    fun pasteCode(text: String) = code.setTextAndPlaceCursorAtEnd(InputRules.codeFromPasted(text))

    fun next() {
        if (detailsComplete()) _state.update { it.copy(step = 2, problem = null) }
    }

    /** Back from step 2 goes to step 1. Returns false when there is no earlier step. */
    fun back(): Boolean {
        if (_state.value.step == 1) return false
        _state.update { it.copy(step = 1, problem = null) }
        return true
    }

    fun finish() {
        if (!detailsComplete() || !SetupUiState.passwordOk(password.text) || _state.value.working) return
        _state.update { it.copy(working = true, problem = null) }
        viewModelScope.launch {
            when (
                val result = session.activate(
                    number.text.toString(),
                    code.text.toString(),
                    password.text.toString(),
                )
            ) {
                is SignInResult.Success -> {
                    password.clearText()
                    _state.update { it.copy(working = false, done = result.patient) }
                }

                is SignInResult.Failure ->
                    _state.update {
                        it.copy(
                            working = false,
                            problem = result.problem,
                            failures = it.failures + 1,
                            // A wrong number or code is fixed on step 1, where they were typed.
                            step = if (result.problem == SignInProblem.WrongDetails) 1 else it.step,
                        )
                    }
            }
        }
    }

    fun openApp() = session.enterApp()
}
