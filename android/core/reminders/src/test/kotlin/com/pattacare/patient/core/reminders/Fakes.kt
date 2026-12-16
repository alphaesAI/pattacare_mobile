package com.pattacare.patient.core.reminders

import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.PhotoSharing
import com.pattacare.patient.core.data.checkin.SendPhotoResult
import com.pattacare.patient.core.data.checkin.WoundPhotos
import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.MedicinesSnapshot
import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.data.readings.DeleteResult
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.data.readings.SaveResult
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Medicine
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SkipReason
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.Duration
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
    var keptUnsent = false

    /** What else happens on the phone just before the medicines are removed. */
    var beforeClearing: suspend () -> Unit = {}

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

    override suspend fun saveOnPhone(doseId: String, answer: DoseAnswer, reason: SkipReason?) = error("not used")

    override suspend fun undo(doseId: String) = UndoResult.Done

    override suspend fun sendWaiting() = true

    override suspend fun clear(keepUnsent: Boolean) {
        beforeClearing()
        if (keepUnsent) keptUnsent = true else cleared = true
        snapshot.value = MedicinesSnapshot(null, null, emptyList(), emptyMap(), emptyMap())
    }
}

class FakeReadingRepository : ReadingRepository {
    override val snapshot = MutableStateFlow(ReadingsSnapshot())
    var cleared = false
    var keptUnsent = false

    override suspend fun refresh() = RefreshResult.DONE

    override suspend fun save(type: ReadingType, values: ReadingValues, measuredAt: Instant) =
        SaveResult.Saved(null, onPhone = true)

    override suspend fun delete(id: String) = DeleteResult.Done

    override suspend fun sendWaiting() = true

    override suspend fun clear(keepUnsent: Boolean) {
        if (keepUnsent) keptUnsent = true else cleared = true
    }
}

class FakeCheckInRepository : CheckInRepository {
    override val unsent = MutableStateFlow(false)
    override val onPhone = MutableStateFlow<CheckInToday?>(null)
    var cleared = false
    var keptUnsent = false

    /** What the backend says, and how often it was asked. */
    var atHospital: CheckInToday = CheckInToday.NoInternet
    var asked = 0
    var slow = false

    override suspend fun today(): CheckInToday {
        asked++
        if (slow) awaitCancellation()
        return atHospital
    }

    override suspend fun answer(question: CheckInStep.Question, answer: CheckInAnswer) = error("not used")

    override suspend fun send() = error("not used")

    override suspend fun clear(keepUnsent: Boolean) {
        if (keepUnsent) keptUnsent = true else cleared = true
    }
}

/** The wound photo and the patient's choice, in memory. */
class FakeWoundPhotos(agreedAt: Instant? = null) : WoundPhotos {
    override val sharing = MutableStateFlow(PhotoSharing(agreedAt))
    var saved: ByteArray? = null
    var oldDeleted = 0
    var forgotten = false

    override suspend fun agree() = sharing.update { PhotoSharing(Instant.EPOCH) }

    override suspend fun setSharing(on: Boolean) = sharing.update { it.copy(on = on) }

    override suspend fun photo() = saved

    override suspend fun keep(jpeg: ByteArray) {
        saved = jpeg
    }

    override suspend fun delete() {
        saved = null
    }

    override suspend fun send(onProgress: (Float) -> Unit): SendPhotoResult = error("not used")

    override suspend fun deleteOld() {
        oldDeleted++
    }

    override suspend fun untilMidnight(): Duration = Duration.ofHours(3)

    override suspend fun forget() {
        forgotten = true
    }
}
