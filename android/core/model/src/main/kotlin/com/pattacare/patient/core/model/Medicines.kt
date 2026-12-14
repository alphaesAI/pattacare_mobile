package com.pattacare.patient.core.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One prescription, as the backend lists it. */
data class Medicine(
    val id: String,
    val name: String,
    val dose: String?,
    val instructions: String?,
    val asNeeded: Boolean,
    /** Dose times each day, in the hospital's time zone. Empty for "when needed" medicines. */
    val times: List<LocalTime>,
    val reminders: Boolean,
    val starts: Instant?,
    /** Inclusive. */
    val ends: Instant?,
) {
    fun activeAt(at: Instant): Boolean = (starts == null || !at.isBefore(starts)) && (ends == null || !at.isAfter(ends))
}

enum class DoseAnswer { TAKEN, SKIPPED }

enum class SkipReason { UNWELL, FORGOT, RAN_OUT, DOCTOR_STOPPED, OTHER }

enum class DoseStatus { UPCOMING, DUE, TAKEN, TAKEN_LATE, SKIPPED, MISSED }

/** A recorded answer for one dose. */
data class RecordedAnswer(val answer: DoseAnswer, val answeredAt: Instant, val skipReason: SkipReason?)

/** Where an answer given on this phone is. */
enum class Sending {
    /** Saved on the phone; sent when there is internet. */
    WAITING,

    /** The backend refused it; [Dose.sendProblem] says why. */
    REFUSED,
}

/** One dose of one medicine on one day. */
data class Dose(
    val id: String,
    val medicine: Medicine,
    val at: Instant,
    val status: DoseStatus,
    val answer: RecordedAnswer?,
    val canAnswer: Boolean,
    val canUndo: Boolean,
    val sending: Sending? = null,
    val sendProblem: String? = null,
)

/**
 * The backend's medicine rules, copied exactly so the phone gives the same answer without
 * internet (backend: `medicines/schedule.py` and `medicines/service.py`, step B4). The backend
 * stays the judge: it checks every answer again.
 */
object DoseRules {
    /** A dose can be recorded from this long before its time. */
    val EARLY: Duration = Duration.ofMinutes(120)

    /** With no answer this long after its time, a dose is missed. Taken later counts as late. */
    val MISSED_AFTER: Duration = Duration.ofMinutes(60)

    /** An answer can be undone for this long, for a wrong tap. */
    val UNDO: Duration = Duration.ofMinutes(10)

    private val ID_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(ZoneOffset.UTC)

    /** The prescription ID plus the dose time in UTC, e.g. `mr-1_202612130230`. */
    fun doseId(medicineId: String, at: Instant): String = "${medicineId}_${ID_TIME.format(at)}"

    /** Every scheduled dose time on one day, in time order, as the backend orders them. */
    fun dosesOn(medicines: List<Medicine>, day: LocalDate, zone: ZoneId): List<Pair<Medicine, Instant>> = medicines
        .flatMap { medicine -> medicine.times.map { medicine to day.atTime(it).atZone(zone).toInstant() } }
        .filter { (medicine, at) -> medicine.activeAt(at) }
        .sortedWith(compareBy<Pair<Medicine, Instant>>({ it.second }, { it.first.name.lowercase() }, { it.first.id }))

    fun status(at: Instant, answer: RecordedAnswer?, now: Instant): DoseStatus = when {
        answer?.answer == DoseAnswer.TAKEN ->
            if (answer.answeredAt.isAfter(at + MISSED_AFTER)) DoseStatus.TAKEN_LATE else DoseStatus.TAKEN

        answer?.answer == DoseAnswer.SKIPPED -> DoseStatus.SKIPPED

        now.isBefore(at) -> DoseStatus.UPCOMING

        now.isBefore(at + MISSED_AFTER) -> DoseStatus.DUE

        else -> DoseStatus.MISSED
    }

    fun canAnswer(at: Instant, answer: RecordedAnswer?, now: Instant): Boolean =
        answer == null && !now.isBefore(at - EARLY)

    fun canUndo(answer: RecordedAnswer?, now: Instant): Boolean =
        answer != null && !now.isAfter(answer.answeredAt + UNDO)
}
