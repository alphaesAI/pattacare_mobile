package com.pattacare.patient.core.reminders

import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.session.ApplicationScope
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts reminders and background sending when the patient is signed in, and stops everything
 * when they sign out.
 * Started once, when the app starts.
 */
@Singleton
class ReminderCoordinator
@Inject
constructor(
    private val session: SessionRepository,
    private val repository: MedicineRepository,
    private val readings: ReadingRepository,
    private val checkIn: CheckInRepository,
    private val reminders: Reminders,
    private val checkInReminders: CheckInReminders,
    private val work: BackgroundWork,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch {
            session.state
                .filter { it !is SessionState.Loading }
                .distinctUntilChanged { old, new ->
                    (old is SessionState.SignedIn) == (new is SessionState.SignedIn)
                }
                .collectLatest { state ->
                    if (state is SessionState.SignedIn) whileSignedIn() else stop()
                }
        }
    }

    /** Runs until sign-out: every change on the phone updates the reminders. */
    private suspend fun whileSignedIn() = coroutineScope {
        work.refreshDaily()
        launch {
            readings.snapshot.collectLatest { snapshot ->
                if (snapshot.readings.any { it.sending == Sending.WAITING }) work.sendReadingsSoon()
            }
        }
        launch { checkInReminders.follow() }
        repository.snapshot.collectLatest { snapshot ->
            if (snapshot.pending.values.any { it.sending == Sending.WAITING }) work.sendAnswersSoon()
            reminders.update()
        }
    }

    /** Sign-out, or the session ended: nothing about the patient stays on the phone. */
    private suspend fun stop() {
        work.stopAll()
        reminders.stopAll()
        checkInReminders.stopAll()
        repository.clear()
        readings.clear()
        checkIn.clear()
    }
}
