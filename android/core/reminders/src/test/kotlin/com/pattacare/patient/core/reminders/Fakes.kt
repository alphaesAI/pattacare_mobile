package com.pattacare.patient.core.reminders

import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Medicine
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SkipReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

fun medicine(id: String, name: String, vararg times: String, reminders: Boolean = true) =
    Medicine(id, name, "1 capsule", null, false, times.map(LocalTime::parse), reminders, null, null)

fun snapshot(vararg medicines: Medicine) = MedicinesSnapshot(KOLKATA, null, medicines.toList(), emptyMap(), emptyMap())

/** A clock the test moves forward. */
class TestClock(var now: Instant) : Clock() {
    override fun instant(): Instant = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId?): Clock = this
}

class FakeMedicineRepository(initial: MedicinesSnapshot, private val clock: Clock) : MedicineRepository {
    override val snapshot = MutableStateFlow(initial)
    val answered = mutableListOf<Pair<String, DoseAnswer>>()
    var cleared = false

    override suspend fun refresh() = RefreshResult.DONE

    override suspend fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?): AnswerResult {
        answered += doseId to answer
        snapshot.update {
            it.copy(
                pending =
                it.pending +
                    (doseId to PendingAnswer(RecordedAnswer(answer, clock.instant(), reason), Sending.WAITING, null)),
            )
        }
        return AnswerResult.SavedOnPhone
    }

    override suspend fun undo(doseId: String) = UndoResult.Done

    override suspend fun sendWaiting() = true

    override suspend fun clear() {
        cleared = true
        snapshot.value = MedicinesSnapshot(null, null, emptyList(), emptyMap(), emptyMap())
    }
}
