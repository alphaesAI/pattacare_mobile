package com.pattacare.patient.feature.readings

import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.readings.DeleteResult
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.data.readings.SaveResult
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.MeasureLimits
import com.pattacare.patient.core.model.Reading
import com.pattacare.patient.core.model.ReadingRules
import com.pattacare.patient.core.model.ReadingSource
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

/** 18:40 on Tuesday 15 December 2026 in Kolkata. */
val NOW: Instant = Instant.parse("2026-12-15T18:40:00+05:30")
const val MESSAGE = "This is outside the usual range. If you feel unwell, call the hospital."

val RULES =
    ReadingRules(
        mapOf(
            Measure.SYSTOLIC to MeasureLimits(50.0, 260.0, 90.0, 139.0),
            Measure.DIASTOLIC to MeasureLimits(30.0, 160.0, 60.0, 89.0),
            Measure.OXYGEN to MeasureLimits(50.0, 100.0, 95.0, null),
            Measure.PULSE to MeasureLimits(30.0, 220.0, 60.0, 100.0),
            Measure.WEIGHT to MeasureLimits(2.0, 300.0, null, null),
        ),
        MESSAGE,
        Duration.ofDays(7),
    )

fun reading(
    id: String,
    type: ReadingType,
    at: String,
    main: Double,
    bottom: Double? = null,
    pulse: Double? = null,
    source: ReadingSource = ReadingSource.MANUAL,
    outOfRange: Boolean = false,
    deleteUntil: Instant? = null,
    sending: Sending? = null,
    problem: String? = null,
) = Reading(
    id,
    type,
    ReadingValues(main, bottom, pulse),
    Instant.parse("$at+05:30"),
    source,
    outOfRange,
    deleteUntil,
    sending,
    problem,
)

/** The readings of the approved design. */
val DESIGN =
    listOf(
        reading(
            "bp2",
            ReadingType.BLOOD_PRESSURE,
            "2026-12-15T18:40:00",
            165.0,
            95.0,
            78.0,
            outOfRange = true,
            deleteUntil = NOW.plusSeconds(600),
        ),
        reading("ox1", ReadingType.OXYGEN, "2026-12-15T08:20:00", 97.0),
        reading("bp1", ReadingType.BLOOD_PRESSURE, "2026-12-15T08:15:00", 128.0, 82.0, 76.0),
        reading("pl1", ReadingType.PULSE, "2026-12-13T11:30:00", 84.0, source = ReadingSource.CLINIC),
        reading("wt1", ReadingType.WEIGHT, "2026-12-13T07:50:00", 70.5),
    )

class FakeRepository : ReadingRepository {
    override val snapshot = MutableStateFlow(ReadingsSnapshot(DESIGN, RULES, NOW))
    var refreshResult = RefreshResult.DONE
    var saveResult: SaveResult = SaveResult.Saved(null, onPhone = false)
    var deleteResult: DeleteResult = DeleteResult.Done
    val saved = mutableListOf<Triple<ReadingType, ReadingValues, Instant>>()

    override suspend fun refresh() = refreshResult

    override suspend fun save(type: ReadingType, values: ReadingValues, measuredAt: Instant): SaveResult {
        saved += Triple(type, values, measuredAt)
        return saveResult
    }

    override suspend fun delete(id: String) = deleteResult

    override suspend fun sendWaiting() = true

    override suspend fun clear(keepUnsent: Boolean) = Unit
}
