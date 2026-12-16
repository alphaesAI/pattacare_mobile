package com.pattacare.patient.core.data.session

import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.WoundPhotos
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.model.Sending
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/** Everything about the patient that is kept on this phone. */
interface PhoneData {
    /** True while readings, medicine or check-in answers are only on this phone. */
    val unsent: Flow<Boolean>

    /** Signed out, or another patient signs in: nothing stays. */
    suspend fun clear()

    /**
     * The sign-in ended by itself: only what the hospital does not have yet stays, until the same
     * patient signs in again or it is too old to be sent.
     */
    suspend fun keepOnlyUnsent()
}

@Singleton
class DefaultPhoneData
@Inject
constructor(
    private val medicines: MedicineRepository,
    private val readings: ReadingRepository,
    private val checkIn: CheckInRepository,
    private val photos: WoundPhotos,
) : PhoneData {
    override val unsent: Flow<Boolean> =
        combine(medicines.snapshot, readings.snapshot, checkIn.unsent) { answers, saved, checkInUnsent ->
            checkInUnsent ||
                answers.pending.values.any { it.sending == Sending.WAITING } ||
                saved.readings.any { it.sending == Sending.WAITING }
        }.distinctUntilChanged()

    override suspend fun clear() = clear(keepUnsent = false)

    override suspend fun keepOnlyUnsent() = clear(keepUnsent = true)

    private suspend fun clear(keepUnsent: Boolean) {
        // First, while the hospital's time zone is still known: a check-in belongs to one day.
        checkIn.clear(keepUnsent)
        // What the patient agreed to belongs to them, so it stays only for their own next sign-in.
        if (!keepUnsent) photos.forget()
        medicines.clear(keepUnsent)
        readings.clear(keepUnsent)
    }
}
