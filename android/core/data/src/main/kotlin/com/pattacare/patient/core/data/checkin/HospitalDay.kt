package com.pattacare.patient.core.data.checkin

import com.pattacare.patient.core.data.medicines.DEFAULT_ZONE
import com.pattacare.patient.core.data.medicines.MedicineRepository
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** A check-in belongs to one day, and ends at the hospital's midnight. */
class HospitalDay
@Inject
constructor(private val medicines: MedicineRepository, private val clock: Clock) {
    private suspend fun zone(): ZoneId = medicines.snapshot.first().zone ?: DEFAULT_ZONE

    suspend fun today(): LocalDate = clock.instant().atZone(zone()).toLocalDate()

    suspend fun untilMidnight(): Duration {
        val midnight = today().plusDays(1).atStartOfDay(zone()).toInstant()
        return Duration.between(clock.instant(), midnight)
    }
}
