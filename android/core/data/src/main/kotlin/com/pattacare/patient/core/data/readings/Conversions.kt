package com.pattacare.patient.core.data.readings

import com.pattacare.patient.core.database.PendingReadingEntity
import com.pattacare.patient.core.database.ReadingEntity
import com.pattacare.patient.core.database.ReadingLimitEntity
import com.pattacare.patient.core.database.ReadingRulesEntity
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.MeasureLimits
import com.pattacare.patient.core.model.Reading
import com.pattacare.patient.core.model.ReadingRules
import com.pattacare.patient.core.model.ReadingSource
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.network.NewReadingRequest
import com.pattacare.patient.core.network.ReadingResponse
import com.pattacare.patient.core.network.ReadingRulesResponse
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/** The backend's names for the numbers of a reading. `bpm` also covers the optional pulse. */
private val MEASURES =
    mapOf(
        "systolic" to Measure.SYSTOLIC,
        "diastolic" to Measure.DIASTOLIC,
        "spo2" to Measure.OXYGEN,
        "bpm" to Measure.PULSE,
        "kg" to Measure.WEIGHT,
    )

private fun parseMs(text: String): Long? =
    runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()

private inline fun <reified T : Enum<T>> named(name: String): T? =
    enumValues<T>().firstOrNull { it.name.equals(name, ignoreCase = true) }

/** Null for a reading this version of the app does not know: left out rather than shown wrongly. */
internal fun ReadingResponse.toEntity(pulse: Double? = null, pulseOutOfRange: Boolean = false): ReadingEntity? {
    val kind = named<ReadingType>(type) ?: return null
    val main =
        values[
            when (kind) {
                ReadingType.BLOOD_PRESSURE -> "systolic"
                ReadingType.OXYGEN -> "spo2"
                ReadingType.PULSE -> "bpm"
                ReadingType.WEIGHT -> "kg"
            },
        ] ?: return null
    val bottom = values["diastolic"]
    if (kind == ReadingType.BLOOD_PRESSURE && bottom == null) return null
    return ReadingEntity(
        id = id,
        type = kind.name,
        main = main,
        bottom = bottom,
        pulse = pulse,
        measuredAtMs = parseMs(measuredAt) ?: return null,
        source = (named<ReadingSource>(source) ?: return null).name,
        outOfRange = outOfRange || pulseOutOfRange,
        deleteUntilMs = deleteUntil?.let(::parseMs),
    )
}

/** A pulse taken with another reading becomes part of that reading's row. */
internal fun List<ReadingResponse>.toEntities(): List<ReadingEntity> {
    val ids = mapTo(mutableSetOf()) { it.id }
    val (together, alone) = partition { it.measuredWith != null && it.measuredWith in ids }
    val pulses = together.associateBy { it.measuredWith }
    return alone.mapNotNull { reading ->
        val pulse = pulses[reading.id]
        reading.toEntity(pulse?.values?.get("bpm"), pulse?.outOfRange == true)
    }
}

internal fun ReadingRulesResponse.toEntities(): Pair<List<ReadingLimitEntity>, ReadingRulesEntity> =
    measures.mapNotNull { (name, limit) ->
        MEASURES[name]?.let {
            ReadingLimitEntity(it.name, limit.lowest, limit.highest, limit.usualLow, limit.usualHigh)
        }
    } to ReadingRulesEntity(outOfRangeMessage = outOfRangeMessage, maxAgeDays = manualMaxAgeDays)

internal fun ReadingRulesEntity.toModel(limits: List<ReadingLimitEntity>) = ReadingRules(
    limits =
    limits.associate {
        Measure.valueOf(it.measure) to MeasureLimits(it.lowest, it.highest, it.usualLow, it.usualHigh)
    },
    outOfRangeMessage = outOfRangeMessage,
    maxAge = Duration.ofDays(maxAgeDays.toLong()),
)

internal fun ReadingEntity.toModel(): Reading? {
    return Reading(
        id = id,
        type = named<ReadingType>(type) ?: return null,
        values = ReadingValues(main, bottom, pulse),
        measuredAt = Instant.ofEpochMilli(measuredAtMs),
        source = named<ReadingSource>(source) ?: return null,
        outOfRange = outOfRange,
        deleteUntil = deleteUntilMs?.let(Instant::ofEpochMilli),
    )
}

internal fun PendingReadingEntity.toModel() = Reading(
    id = clientId,
    type = ReadingType.valueOf(type),
    values = ReadingValues(main, bottom, pulse),
    measuredAt = Instant.ofEpochMilli(measuredAtMs),
    source = ReadingSource.MANUAL,
    outOfRange = outOfRange,
    deleteUntil = null,
    sending = Sending.valueOf(state),
    sendProblem = problem,
)

internal fun PendingReadingEntity.toRequest(): NewReadingRequest {
    val kind = ReadingType.valueOf(type)
    return NewReadingRequest(
        clientId = clientId,
        type = type.lowercase(),
        measuredAt = Instant.ofEpochMilli(measuredAtMs).toString(),
        source = "manual",
        systolic = main.takeIf { kind == ReadingType.BLOOD_PRESSURE },
        diastolic = bottom,
        spo2 = main.takeIf { kind == ReadingType.OXYGEN },
        bpm = main.takeIf { kind == ReadingType.PULSE },
        kg = main.takeIf { kind == ReadingType.WEIGHT },
        pulse = pulse,
    )
}
