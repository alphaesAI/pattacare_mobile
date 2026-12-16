package com.pattacare.patient.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pattacare.patient.core.data.ServerRepository
import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.ServerStatus
import com.pattacare.patient.core.reminders.CheckInReminder
import com.pattacare.patient.core.reminders.CheckInReminderSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

sealed interface ConnectionState {
    data object Checking : ConnectionState

    data class Known(val status: ServerStatus) : ConnectionState
}

@HiltViewModel
class ProfileViewModel
@Inject
constructor(
    private val server: ServerRepository,
    private val session: SessionRepository,
    medicines: MedicineRepository,
    readings: ReadingRepository,
    checkIn: CheckInRepository,
    private val reminders: CheckInReminderSettings,
) : ViewModel() {
    private val _connection = MutableStateFlow<ConnectionState>(ConnectionState.Checking)
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    val patient: StateFlow<Patient?> = session.patient

    val reminder: StateFlow<CheckInReminder> = reminders.choice

    private val _remindersBlocked = MutableStateFlow(!reminders.canNotify())

    /** The phone does not let the app show reminders. */
    val remindersBlocked: StateFlow<Boolean> = _remindersBlocked.asStateFlow()

    /** Readings, medicine or check-in answers are only on this phone, and sign-out removes them. */
    val unsent: StateFlow<Boolean> =
        combine(medicines.snapshot, readings.snapshot, checkIn.unsent) { answers, saved, checkInUnsent ->
            checkInUnsent ||
                answers.pending.values.any { it.sending == Sending.WAITING } ||
                saved.readings.any { it.sending == Sending.WAITING }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        check()
        viewModelScope.launch { session.refreshPatient() }
    }

    fun check() {
        _connection.value = ConnectionState.Checking
        viewModelScope.launch { _connection.value = ConnectionState.Known(server.status()) }
    }

    /** Also called when the patient comes back from the phone's settings. */
    fun checkReminders() {
        _remindersBlocked.value = !reminders.canNotify()
    }

    fun setReminder(on: Boolean) {
        viewModelScope.launch { reminders.setOn(on) }
    }

    fun setReminderTime(time: LocalTime) {
        viewModelScope.launch { reminders.setTime(time) }
    }

    fun signOut() = session.signOut()
}
