package com.pattacare.patient.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class DoseRulesTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 13)

    private fun medicine(
        id: String,
        name: String,
        vararg times: String,
        starts: Instant? = null,
        ends: Instant? = null,
    ) = Medicine(id, name, "1 tablet", null, false, times.map(LocalTime::parse), times.isNotEmpty(), starts, ends)

    @Test
    fun `dose IDs match the backend's, using UTC`() {
        // 08:00 in Kolkata is 02:30 UTC; the backend's own example is mr-1_202612130230.
        val at = day.atTime(8, 0).atZone(kolkata).toInstant()

        assertEquals("mr-1_202612130230", DoseRules.doseId("mr-1", at))
    }

    @Test
    fun `doses are in time order, then by name`() {
        val doses =
            DoseRules.dosesOn(
                listOf(medicine("b", "Paracetamol", "20:00", "08:00"), medicine("a", "Amoxicillin", "08:00")),
                day,
                kolkata,
            )

        assertEquals(listOf("Amoxicillin", "Paracetamol", "Paracetamol"), doses.map { it.first.name })
        assertEquals(LocalTime.of(20, 0), doses.last().second.atZone(kolkata).toLocalTime())
    }

    @Test
    fun `start and end limits are kept, and the end is inclusive`() {
        val eight = day.atTime(8, 0).atZone(kolkata).toInstant()
        val medicines = listOf(medicine("m", "Amoxicillin", "08:00", "20:00", starts = eight, ends = eight))

        assertEquals(listOf(eight), DoseRules.dosesOn(medicines, day, kolkata).map { it.second })
        assertTrue(DoseRules.dosesOn(medicines, day.plusDays(1), kolkata).isEmpty())
    }

    @Test
    fun `when-needed medicines have no doses`() {
        assertTrue(DoseRules.dosesOn(listOf(medicine("m", "Ondansetron")), day, kolkata).isEmpty())
    }

    @Test
    fun `status follows the time - coming up, due for an hour, then missed`() {
        val at = Instant.parse("2026-12-13T07:30:00Z")

        assertEquals(DoseStatus.UPCOMING, DoseRules.status(at, null, at.minusSeconds(1)))
        assertEquals(DoseStatus.DUE, DoseRules.status(at, null, at))
        assertEquals(DoseStatus.DUE, DoseRules.status(at, null, at.plusSeconds(59 * 60 + 59)))
        assertEquals(DoseStatus.MISSED, DoseRules.status(at, null, at.plusSeconds(60 * 60)))
    }

    @Test
    fun `taken more than an hour after the time is taken late`() {
        val at = Instant.parse("2026-12-13T07:30:00Z")
        fun taken(minutes: Long) = RecordedAnswer(DoseAnswer.TAKEN, at.plusSeconds(minutes * 60), null)

        assertEquals(DoseStatus.TAKEN, DoseRules.status(at, taken(60), at))
        assertEquals(DoseStatus.TAKEN_LATE, DoseRules.status(at, taken(61), at))
        assertEquals(
            DoseStatus.SKIPPED,
            DoseRules.status(at, RecordedAnswer(DoseAnswer.SKIPPED, at, SkipReason.UNWELL), at),
        )
    }

    @Test
    fun `answering opens two hours early, and undo lasts ten minutes`() {
        val at = Instant.parse("2026-12-13T07:30:00Z")
        val answer = RecordedAnswer(DoseAnswer.TAKEN, at, null)

        assertFalse(DoseRules.canAnswer(at, null, at.minusSeconds(120 * 60 + 1)))
        assertTrue(DoseRules.canAnswer(at, null, at.minusSeconds(120 * 60)))
        assertFalse(DoseRules.canAnswer(at, answer, at))
        assertTrue(DoseRules.canUndo(answer, at.plusSeconds(600)))
        assertFalse(DoseRules.canUndo(answer, at.plusSeconds(601)))
    }
}
