package com.pattacare.patient.feature.medicines

import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Medicine
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.reminders.ReminderSettings
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalTime
import java.time.ZoneId

val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

fun medicine(id: String, name: String, vararg times: String, asNeeded: Boolean = false) =
    Medicine(id, name, "1 capsule", null, asNeeded, times.map(LocalTime::parse), times.isNotEmpty(), null, null)

class FakeRepository : MedicineRepository {
    override val snapshot =
        MutableStateFlow(
            MedicinesSnapshot(
                KOLKATA,
                null,
                listOf(medicine("mr-1", "Amoxicillin 500 mg", "13:00")),
                emptyMap(),
                emptyMap(),
            ),
        )
    var refreshResult = RefreshResult.DONE
    var answerResult: AnswerResult = AnswerResult.Sent
    var undoResult: UndoResult = UndoResult.Done
    val answers = mutableListOf<Triple<String, DoseAnswer, SkipReason?>>()

    override suspend fun refresh() = refreshResult

    override suspend fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?): AnswerResult {
        answers += Triple(doseId, answer, reason)
        return answerResult
    }

    override suspend fun saveOnPhone(doseId: String, answer: DoseAnswer, reason: SkipReason?) = error("not used")

    override suspend fun undo(doseId: String) = undoResult

    override suspend fun sendWaiting() = true

    override suspend fun clear(keepUnsent: Boolean) = Unit
}

class FakeSettings(var notify: Boolean = false, var onTime: Boolean = false) : ReminderSettings {
    var asked = false
    var askedExact = false

    override fun canNotify() = notify

    override fun canRemindOnTime() = onTime

    override fun askedForReminders() = asked

    override fun markAskedForReminders() {
        asked = true
    }

    override fun askedForExactTimes() = askedExact

    override fun markAskedForExactTimes() {
        askedExact = true
    }

    override suspend fun update() = Unit
}
