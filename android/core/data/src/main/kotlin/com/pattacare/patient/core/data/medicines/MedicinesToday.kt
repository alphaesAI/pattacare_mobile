package com.pattacare.patient.core.data.medicines

import com.pattacare.patient.core.model.Dose
import com.pattacare.patient.core.model.DoseRules
import com.pattacare.patient.core.model.Medicine
import com.pattacare.patient.core.model.Sending
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the Medicines screen shows. Worked out on the phone, so it also works without internet. */
data class MedicinesToday(
    val day: LocalDate,
    val zone: ZoneId,
    val doses: List<Dose>,
    val medicines: List<Medicine>,
    val refreshedAt: Instant?,
    /** Answers saved on the phone and not sent yet. */
    val waiting: Int,
)

/** The hospital's zone until the backend has said which it is. */
val DEFAULT_ZONE: ZoneId = ZoneId.of("Asia/Kolkata")

fun MedicinesSnapshot.today(now: Instant): MedicinesToday {
    val zone = zone ?: DEFAULT_ZONE
    val day = now.atZone(zone).toLocalDate()
    return MedicinesToday(
        day = day,
        zone = zone,
        doses = dosesOn(day, zone, now),
        medicines = medicines,
        refreshedAt = refreshedAt,
        waiting = pending.values.count { it.sending == Sending.WAITING },
    )
}

/** Every dose on one day, with its answer and status. An answer given on the phone comes first. */
fun MedicinesSnapshot.dosesOn(day: LocalDate, zone: ZoneId, now: Instant): List<Dose> =
    DoseRules.dosesOn(medicines, day, zone).map { (medicine, at) ->
        val id = DoseRules.doseId(medicine.id, at)
        val pending = pending[id]
        // A refused answer is shown with its reason, and the dose can be answered again.
        val answer = if (pending?.sending == Sending.WAITING) pending.answer else answers[id]
        Dose(
            id = id,
            medicine = medicine,
            at = at,
            status = DoseRules.status(at, answer, now),
            answer = answer,
            canAnswer = DoseRules.canAnswer(at, answer, now),
            // Not sent yet: it can be taken back on the phone at any time.
            canUndo = pending?.sending == Sending.WAITING || DoseRules.canUndo(answer, now),
            sending = pending?.sending,
            sendProblem = pending?.problem,
        )
    }
