package com.pattacare.patient.core.reminders

import com.pattacare.patient.core.data.checkin.WoundPhotos
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.session.ApplicationScope
import com.pattacare.patient.core.data.session.PhoneData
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
    private val phoneData: PhoneData,
    private val photos: WoundPhotos,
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
                    if (state is SessionState.SignedIn) whileSignedIn() else stop(state)
                }
        }
    }

    /** Runs until sign-out: every change on the phone updates the reminders. */
    private suspend fun whileSignedIn() = coroutineScope {
        work.stopRemovingOldUnsent()
        work.refreshDaily()
        work.deleteOldPhotosDaily(photos.untilMidnight())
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

    /**
     * Sign-out: nothing about the patient stays on the phone. When the sign-in ended by itself,
     * the patient did not choose that, so what is not sent yet stays for their next sign-in.
     */
    private suspend fun stop(state: SessionState) {
        work.stopAll()
        checkInReminders.stopAll()
        if (state is SessionState.SignedOut && state.expired) {
            phoneData.keepOnlyUnsent()
            work.removeOldUnsentDaily()
        } else {
            phoneData.clear()
        }
        // After the medicines are gone: an update in between would set the alarm again.
        reminders.stopAll()
    }
}
