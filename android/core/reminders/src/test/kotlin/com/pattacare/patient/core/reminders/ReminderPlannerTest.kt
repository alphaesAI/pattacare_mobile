package com.pattacare.patient.core.reminders

import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ReminderPlannerTest {
    private val amoxicillin = medicine("mr-1", "Amoxicillin 500 mg", "08:00", "13:00", "20:00")

    // Times in Kolkata on 13 December 2026, as instants.
    private fun at(time: String): Instant = Instant.parse("2026-12-13T$time:00+05:30")

    private fun plan(now: Instant, vararg pending: Pair<String, DoseAnswer>) = ReminderPlanner.plan(
        snapshot(amoxicillin).copy(
            pending = pending.associate { (id, a) ->
                id to
                    PendingAnswer(RecordedAnswer(a, now, null), Sending.WAITING, null)
            },
        ),
        KOLKATA,
        now,
    )

    @Test
    fun `the next alarm is the next dose time, then the second reminder 30 minutes later`() {
        assertEquals(at("13:00"), ReminderPlanner.nextAlarm(plan(at("12:00")), at("12:00")))
        assertEquals(at("13:30"), ReminderPlanner.nextAlarm(plan(at("13:00")), at("13:00")))
    }

    @Test
    fun `at the dose time the first reminder is due, and at 30 minutes the second replaces it`() {
        val first = ReminderPlanner.dueNow(plan(at("13:00")), at("13:00")).single()
        val second = ReminderPlanner.dueNow(plan(at("13:31")), at("13:31")).single()

        assertEquals("mr-1_202612130730:1", first.key)
        assertEquals("mr-1_202612130730:2", second.key)
    }

    @Test
    fun `no reminder once the dose is missed, an hour after its time`() {
        assertTrue(ReminderPlanner.dueNow(plan(at("14:00")), at("14:00")).isEmpty())
    }

    @Test
    fun `an answered dose gets no reminder, including an answer still waiting to be sent`() {
        val now = at("12:59")
        val plan = plan(now, "mr-1_202612130730" to DoseAnswer.TAKEN)

        assertEquals(at("20:00"), ReminderPlanner.nextAlarm(plan, now))
    }

    @Test
    fun `medicines without reminders are never planned`() {
        val plan = ReminderPlanner.plan(
            snapshot(medicine("m", "Ondansetron", "13:00", reminders = false)),
            KOLKATA,
            at("12:00"),
        )

        assertTrue(plan.isEmpty())
        assertNull(ReminderPlanner.nextAlarm(plan, at("12:00")))
    }

    @Test
    fun `after the last dose of the day the next alarm is tomorrow morning`() {
        assertEquals(
            Instant.parse("2026-12-14T08:00:00+05:30"),
            ReminderPlanner.nextAlarm(plan(at("21:00")), at("21:00")),
        )
    }
}
