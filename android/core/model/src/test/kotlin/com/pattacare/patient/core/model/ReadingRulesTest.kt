package com.pattacare.patient.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ReadingRulesTest {
    private val rules =
        ReadingRules(
            mapOf(
                Measure.SYSTOLIC to MeasureLimits(50.0, 260.0, 90.0, 139.0),
                Measure.DIASTOLIC to MeasureLimits(30.0, 160.0, 60.0, 89.0),
                Measure.OXYGEN to MeasureLimits(50.0, 100.0, 95.0, null),
                Measure.PULSE to MeasureLimits(30.0, 220.0, 60.0, 100.0),
                Measure.WEIGHT to MeasureLimits(2.0, 300.0, null, null),
            ),
            "Message.",
            Duration.ofDays(7),
        )

    private fun bp(top: Double?, bottom: Double?, pulse: Double? = null) = ReadingRules.mistakes(
        rules,
        ReadingType.BLOOD_PRESSURE,
        mapOf(Measure.SYSTOLIC to top, Measure.DIASTOLIC to bottom, Measure.PULSE to pulse),
    )

    private fun unusual(type: ReadingType, main: Double, bottom: Double? = null, pulse: Double? = null) =
        rules.isOutOfRange(type, ReadingValues(main, bottom, pulse))

    @Test
    fun `the edges of the usual range are usual`() {
        assertFalse(unusual(ReadingType.BLOOD_PRESSURE, 139.0, 89.0, 100.0))
        assertFalse(unusual(ReadingType.BLOOD_PRESSURE, 90.0, 60.0, 60.0))
        assertFalse(unusual(ReadingType.OXYGEN, 95.0))
    }

    @Test
    fun `any number outside the usual range counts, also the pulse`() {
        assertTrue(unusual(ReadingType.BLOOD_PRESSURE, 140.0, 80.0))
        assertTrue(unusual(ReadingType.BLOOD_PRESSURE, 120.0, 90.0))
        assertTrue(unusual(ReadingType.BLOOD_PRESSURE, 120.0, 80.0, 130.0))
        assertTrue(unusual(ReadingType.OXYGEN, 94.0))
        assertTrue(unusual(ReadingType.PULSE, 59.0))
    }

    @Test
    fun `weight is never marked`() {
        assertFalse(unusual(ReadingType.WEIGHT, 200.0))
    }

    @Test
    fun `an impossible number is a mistake, the limits themselves are not`() {
        val found = ReadingRules.mistakes(rules, ReadingType.OXYGEN, mapOf(Measure.OXYGEN to 970.0))

        assertEquals(mapOf(Measure.OXYGEN to ReadingMistake.OutsideLimits(50.0, 100.0)), found)
        assertTrue(ReadingRules.mistakes(rules, ReadingType.OXYGEN, mapOf(Measure.OXYGEN to 100.0)).isEmpty())
    }

    @Test
    fun `the pulse may be left out with blood pressure, but not on its own`() {
        assertTrue(bp(120.0, 80.0).isEmpty())
        assertEquals(setOf(Measure.DIASTOLIC), bp(120.0, null).keys)
        assertEquals(
            mapOf(Measure.PULSE to ReadingMistake.Missing),
            ReadingRules.mistakes(rules, ReadingType.PULSE, emptyMap()),
        )
    }

    @Test
    fun `the top number must be higher, also without saved rules`() {
        assertEquals(mapOf(Measure.DIASTOLIC to ReadingMistake.TopNotHigher), bp(80.0, 80.0))
        val found =
            ReadingRules.mistakes(
                null,
                ReadingType.BLOOD_PRESSURE,
                mapOf(Measure.SYSTOLIC to 80.0, Measure.DIASTOLIC to 120.0),
            )
        assertEquals(mapOf(Measure.DIASTOLIC to ReadingMistake.TopNotHigher), found)
    }

    private val at = Instant.parse("2026-12-15T08:00:00Z")

    private fun reading(
        type: ReadingType,
        main: Double,
        minutes: Long,
        pulse: Double? = null,
        sending: Sending? = null,
    ) = Reading(
        "$type-$minutes",
        type,
        ReadingValues(main, pulse = pulse),
        at.plusSeconds(minutes * 60),
        ReadingSource.MANUAL,
        false,
        null,
        sending,
    )

    @Test
    fun `the latest pulse may come from a blood pressure reading`() {
        val readings =
            listOf(reading(ReadingType.PULSE, 70.0, 0), reading(ReadingType.BLOOD_PRESSURE, 120.0, 5, pulse = 80.0))

        assertEquals(80.0, readings.latest(ReadingType.PULSE)!!.values.main, 0.0)
        assertNull(readings.latest(ReadingType.WEIGHT))
    }

    @Test
    fun `a refused reading is never shown as the latest`() {
        val readings =
            listOf(
                reading(ReadingType.WEIGHT, 70.0, 0),
                reading(ReadingType.WEIGHT, 71.0, 5, sending = Sending.REFUSED),
            )

        assertEquals(70.0, readings.latest(ReadingType.WEIGHT)!!.values.main, 0.0)
    }

    @Test
    fun `delete ends with the backend's time, but works any time for a reading only on this phone`() {
        val saved = reading(ReadingType.WEIGHT, 70.0, 0).copy(deleteUntil = at)

        assertTrue(saved.canDelete(at))
        assertFalse(saved.canDelete(at.plusSeconds(1)))
        assertFalse(saved.copy(deleteUntil = null).canDelete(at))
        assertTrue(saved.copy(deleteUntil = null, sending = Sending.WAITING).canDelete(at.plusSeconds(9999)))
    }
}
