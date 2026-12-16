package com.pattacare.patient.core.reminders

import com.pattacare.patient.core.data.checkin.CheckInToday
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** One of the day's two check-in reminders. Shown from [at], but never after [until]. */
data class CheckInSlot(val day: LocalDate, val second: Boolean, val at: Instant, val until: Instant)

/** What a check-in reminder says. */
enum class CheckInReminderKind {
    READY,

    /** The second one of the day. */
    WAITING,

    /** Answers are on the phone, but not sent. */
    CONTINUE,

    /** Not known if there is a check-in today, but there was one yesterday. */
    UNSURE,
}

/** When to remind about the check-in, and what to say. Pure rules, no Android, like [ReminderPlanner]. */
object CheckInReminderPlanner {
    /** The patient chooses one of these for the first reminder. All are well before [SECOND]. */
    val TIMES: List<LocalTime> = (7..15).map { LocalTime.of(it, 0) }
    val DEFAULT_TIME: LocalTime = LocalTime.of(10, 0)
    val SECOND: LocalTime = LocalTime.of(18, 0)

    /** A phone that was off all evening does not remind at night. */
    private val QUIET: LocalTime = LocalTime.of(22, 0)

    /** The reminders of today and tomorrow, in order. */
    fun slots(first: LocalTime, zone: ZoneId, now: Instant): List<CheckInSlot> {
        val today = now.atZone(zone).toLocalDate()
        return listOf(today, today.plusDays(1)).flatMap { day ->
            fun at(time: LocalTime) = day.atTime(time).atZone(zone).toInstant()
            listOf(
                CheckInSlot(day, false, at(first), at(SECOND)),
                CheckInSlot(day, true, at(SECOND), at(QUIET)),
            )
        }
    }

    /**
     * The reminder to show now. [since]: when reminders were turned on or changed; one whose time
     * was before that is not shown late. [handled]: the last one that was dealt with.
     */
    fun due(slots: List<CheckInSlot>, now: Instant, since: Instant, handled: Handled?): CheckInSlot? =
        slots.lastOrNull {
            !it.at.isAfter(now) && now.isBefore(it.until) && !it.at.isBefore(since) && !it.isCovered(handled)
        }

    /** When the next alarm must ring. */
    fun next(slots: List<CheckInSlot>, now: Instant, handled: Handled?): Instant? =
        slots.firstOrNull { it.at.isAfter(now) && !it.isCovered(handled) }?.at

    data class Handled(val day: LocalDate, val second: Boolean)

    private fun CheckInSlot.isCovered(handled: Handled?) =
        handled != null && handled.day == day && (handled.second || !second)

    /**
     * What to say, or null for no reminder. [today] is null when it could not be found out in
     * time. [lastCheckIn]: the last day the hospital had a check-in for this patient.
     */
    fun kind(today: CheckInToday?, slot: CheckInSlot, lastCheckIn: LocalDate?): CheckInReminderKind? = when (today) {
        is CheckInToday.Ready ->
            when {
                today.checkIn.answers.isNotEmpty() -> CheckInReminderKind.CONTINUE
                slot.second -> CheckInReminderKind.WAITING
                else -> CheckInReminderKind.READY
            }

        is CheckInToday.Done, is CheckInToday.None, is CheckInToday.CannotShow -> null

        null, CheckInToday.NoInternet, is CheckInToday.ServiceProblem ->
            CheckInReminderKind.UNSURE.takeIf { lastCheckIn == slot.day || lastCheckIn == slot.day.minusDays(1) }
    }
}
