package com.pattacare.patient.core.reminders

import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.dosesOn
import com.pattacare.patient.core.model.Dose
import com.pattacare.patient.core.model.DoseRules
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** One reminder for one dose: the first at the dose time, or the gentle second one. */
data class PlannedReminder(val dose: Dose, val second: Boolean, val at: Instant) {
    /** Unique per reminder, to remember which ones were already shown. */
    val key: String get() = dose.id + if (second) ":2" else ":1"
}

/**
 * Which reminders there are, worked out from what is saved on the phone. Pure rules, no Android,
 * so they are tested with a fixed clock.
 */
object ReminderPlanner {
    /** The second reminder, only if the dose is still not answered. */
    val SECOND_AFTER: Duration = Duration.ofMinutes(30)

    /** Every reminder from yesterday to tomorrow, so midnight and time-zone changes are covered. */
    fun plan(snapshot: MedicinesSnapshot, zone: ZoneId, now: Instant): List<PlannedReminder> {
        val today = now.atZone(zone).toLocalDate()
        return (-1L..1L)
            .flatMap { snapshot.dosesOn(today.plusDays(it), zone, now) }
            .filter { it.medicine.reminders && it.answer == null }
            .flatMap { listOf(PlannedReminder(it, false, it.at), PlannedReminder(it, true, it.at + SECOND_AFTER)) }
    }

    /**
     * The reminder to show now for each dose: the latest one whose time has come, while the dose
     * is not yet missed. After an hour the dose is missed and no new reminder is shown.
     */
    fun dueNow(plan: List<PlannedReminder>, now: Instant): List<PlannedReminder> = plan
        .filter { !it.at.isAfter(now) && now.isBefore(it.dose.at + DoseRules.MISSED_AFTER) }
        .groupBy { it.dose.id }
        .map { (_, reminders) -> reminders.maxBy { it.at } }

    /** When the next alarm must ring, or null when no reminder is left. */
    fun nextAlarm(plan: List<PlannedReminder>, now: Instant): Instant? =
        plan.map { it.at }.filter { it.isAfter(now) }.minOrNull()
}
