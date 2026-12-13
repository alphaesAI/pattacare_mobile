package com.pattacare.patient

import androidx.lifecycle.ViewModel
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.SessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Decides what the app shows: the sign-in screens or the app itself. */
@HiltViewModel
class RootViewModel
@Inject
constructor(session: SessionRepository) : ViewModel() {
    val session: StateFlow<SessionState> = session.state
}
