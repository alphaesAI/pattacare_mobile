package com.pattacare.patient.core.model

import java.time.Duration
import java.time.Instant

enum class ReadingType { BLOOD_PRESSURE, OXYGEN, PULSE, WEIGHT }

/** One number of a reading. A blood pressure has two, and some machines add the pulse. */
enum class Measure { SYSTOLIC, DIASTOLIC, OXYGEN, PULSE, WEIGHT }

enum class ReadingSource { MANUAL, HEALTH_CONNECT, CLINIC }

/** The numbers of one reading. [bottom] is only for blood pressure. */
data class ReadingValues(val main: Double, val bottom: Double? = null, val pulse: Double? = null)

/** One reading, saved by the backend or still waiting on this phone. */
data class Reading(
    /** The backend's ID, or this phone's own ID while [sending] is not null. */
    val id: String,
    val type: ReadingType,
    val values: ReadingValues,
    val measuredAt: Instant,
    val source: ReadingSource,
    val outOfRange: Boolean,
    /** The last moment the backend lets the patient delete it. Null: never. */
    val deleteUntil: Instant?,
    val sending: Sending? = null,
    val sendProblem: String? = null,
) {
    /** A reading that is only on this phone can always be deleted. */
    fun canDelete(now: Instant): Boolean = sending != null || (deleteUntil != null && !now.isAfter(deleteUntil))
}

/** The limits of one number, from the backend. Outside [usualLow]..[usualHigh] is unusual. */
data class MeasureLimits(val lowest: Double, val highest: Double, val usualLow: Double?, val usualHigh: Double?)

/** Why a typed number cannot be right. */
sealed interface ReadingMistake {
    data object Missing : ReadingMistake

    data class OutsideLimits(val lowest: Double, val highest: Double) : ReadingMistake

    /** The bottom number of a blood pressure is not lower than the top one. */
    data object TopNotHigher : ReadingMistake
}

/**
 * The backend's rules for readings, saved on the phone so they work without internet (backend:
 * `GET /v1/readings/rules`). The numbers are never written in the app, so a change by the doctor
 * reaches every phone. The backend stays the judge: it checks every reading again.
 */
data class ReadingRules(val limits: Map<Measure, MeasureLimits>, val outOfRangeMessage: String, val maxAge: Duration) {
    fun isOutOfRange(type: ReadingType, values: ReadingValues): Boolean = values.by(type).any { (measure, value) ->
        val limit = limits[measure]
        limit != null &&
            ((limit.usualLow != null && value < limit.usualLow) || (limit.usualHigh != null && value > limit.usualHigh))
    }

    companion object {
        /** The mistakes by number. Without saved rules only missing and swapped numbers are found. */
        fun mistakes(
            rules: ReadingRules?,
            type: ReadingType,
            numbers: Map<Measure, Double?>,
        ): Map<Measure, ReadingMistake> {
            val found = mutableMapOf<Measure, ReadingMistake>()
            for (measure in type.measures) {
                val value = numbers[measure]
                val limit = rules?.limits?.get(measure)
                if (value == null) {
                    if (measure !in type.optional) found[measure] = ReadingMistake.Missing
                } else if (limit != null && (value < limit.lowest || value > limit.highest)) {
                    found[measure] = ReadingMistake.OutsideLimits(limit.lowest, limit.highest)
                }
            }
            val top = numbers[Measure.SYSTOLIC]
            val bottom = numbers[Measure.DIASTOLIC]
            if (type == ReadingType.BLOOD_PRESSURE && found.isEmpty() && top != null && bottom != null &&
                top <= bottom
            ) {
                found[Measure.DIASTOLIC] = ReadingMistake.TopNotHigher
            }
            return found
        }
    }
}

/** The numbers asked for, in the order of the form. */
val ReadingType.measures: List<Measure>
    get() =
        when (this) {
            ReadingType.BLOOD_PRESSURE -> listOf(Measure.SYSTOLIC, Measure.DIASTOLIC, Measure.PULSE)
            ReadingType.OXYGEN -> listOf(Measure.OXYGEN, Measure.PULSE)
            ReadingType.PULSE -> listOf(Measure.PULSE)
            ReadingType.WEIGHT -> listOf(Measure.WEIGHT)
        }

/** The pulse that a blood pressure machine or finger clip may also show. */
val ReadingType.optional: Set<Measure>
    get() =
        when (this) {
            ReadingType.BLOOD_PRESSURE, ReadingType.OXYGEN -> setOf(Measure.PULSE)
            ReadingType.PULSE, ReadingType.WEIGHT -> emptySet()
        }

private fun ReadingValues.by(type: ReadingType): List<Pair<Measure, Double>> = listOfNotNull(
    type.measures.first() to main,
    bottom?.let { Measure.DIASTOLIC to it },
    pulse?.let { Measure.PULSE to it },
)

/** The latest number of one kind, for the cards at the top of the Readings screen. */
data class LatestReading(val reading: Reading, val values: ReadingValues)

/**
 * The newest reading of [type]. A pulse taken with a blood pressure or oxygen reading counts as
 * a pulse too. Readings the backend refused are left out: they were not saved.
 */
fun List<Reading>.latest(type: ReadingType): LatestReading? = filter { it.sending != Sending.REFUSED }
    .mapNotNull { reading ->
        when {
            reading.type == type -> LatestReading(reading, reading.values)
            type == ReadingType.PULSE -> reading.values.pulse?.let { LatestReading(reading, ReadingValues(it)) }
            else -> null
        }
    }.maxByOrNull { it.reading.measuredAt }
