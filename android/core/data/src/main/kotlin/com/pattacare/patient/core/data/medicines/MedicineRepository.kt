package com.pattacare.patient.core.data.medicines

import com.pattacare.patient.core.database.AnswerEntity
import com.pattacare.patient.core.database.MedicineDao
import com.pattacare.patient.core.database.MedicineEntity
import com.pattacare.patient.core.database.PendingAnswerEntity
import com.pattacare.patient.core.database.ScheduleInfoEntity
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Medicine
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.network.AnswerRequest
import com.pattacare.patient.core.network.DoseResponse
import com.pattacare.patient.core.network.MedicineResponse
import com.pattacare.patient.core.network.MedicinesApi
import com.pattacare.patient.core.network.UnreadableReplyException
import com.pattacare.patient.core.network.apiError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Everything saved on the phone about the patient's medicines. */
data class MedicinesSnapshot(
    /** Null until the list was fetched once. */
    val zone: ZoneId?,
    val refreshedAt: Instant?,
    val medicines: List<Medicine>,
    /** Recorded by the backend, by dose ID. */
    val answers: Map<String, RecordedAnswer>,
    /** Given on this phone, not yet confirmed by the backend, by dose ID. */
    val pending: Map<String, PendingAnswer>,
)

data class PendingAnswer(val answer: RecordedAnswer, val sending: Sending, val problem: String?)

enum class RefreshResult { DONE, NO_INTERNET, SERVICE_PROBLEM }

sealed interface AnswerResult {
    data object Sent : AnswerResult

    /** No internet: kept on the phone and sent later. */
    data object SavedOnPhone : AnswerResult

    data class Refused(val message: String) : AnswerResult
}

sealed interface UndoResult {
    data object Done : UndoResult

    data object NoInternet : UndoResult

    data class NotAllowed(val message: String) : UndoResult
}

interface MedicineRepository {
    val snapshot: Flow<MedicinesSnapshot>

    /** Fetches the medicine list and today's answers, and saves them on the phone. */
    suspend fun refresh(): RefreshResult

    /** Saves the answer on the phone first, then tries to send it straight away. */
    suspend fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?): AnswerResult

    /** Only saves the answer on the phone, for several doses at once; [sendWaiting] sends them. */
    suspend fun saveOnPhone(doseId: String, answer: DoseAnswer, reason: SkipReason?)

    suspend fun undo(doseId: String): UndoResult

    /** Sends answers saved without internet. False when it should be tried again later. */
    suspend fun sendWaiting(): Boolean

    /**
     * For sign-out: nothing about the patient stays on the phone. With [keepUnsent], what the
     * hospital does not have yet stays, as long as it can still be sent.
     */
    suspend fun clear(keepUnsent: Boolean = false)
}

@Singleton
class DefaultMedicineRepository
@Inject
constructor(
    private val api: MedicinesApi,
    private val dao: MedicineDao,
    private val clock: Clock,
) : MedicineRepository {
    /** One send at a time, so an answer is never sent twice at once. */
    private val sending = Mutex()

    /** Goes up at sign-out, so nothing is sent or saved for a patient who is gone. */
    private val signOuts = AtomicInteger()

    override val snapshot: Flow<MedicinesSnapshot> =
        combine(dao.medicines(), dao.info(), dao.answers(), dao.pending()) { medicines, info, answers, pending ->
            MedicinesSnapshot(
                zone = info?.let { runCatching { ZoneId.of(it.zone) }.getOrNull() },
                refreshedAt = info?.let { Instant.ofEpochMilli(it.refreshedAtMs) },
                medicines = medicines.map { it.toModel() },
                answers = answers.associate { it.doseId to it.toModel() },
                pending =
                pending.associate {
                    it.doseId to
                        PendingAnswer(
                            RecordedAnswer(
                                DoseAnswer.valueOf(it.answer),
                                Instant.ofEpochMilli(it.answeredAtMs),
                                it.skipReason?.let(SkipReason::valueOf),
                            ),
                            Sending.valueOf(it.state),
                            it.problem,
                        )
                },
            )
        }

    override suspend fun refresh(): RefreshResult {
        val signedIn = signOuts.get()
        val medicines: Response<com.pattacare.patient.core.network.MedicinesResponse>
        val today: Response<com.pattacare.patient.core.network.TodayResponse>
        try {
            // Answers waiting on the phone go first, so the backend's list includes them.
            sendWaiting()
            medicines = api.medicines()
            today = api.today()
        } catch (_: UnreadableReplyException) {
            return RefreshResult.SERVICE_PROBLEM
        } catch (_: IOException) {
            return RefreshResult.NO_INTERNET
        }
        val list = medicines.body()
        val day = today.body()
        if (!medicines.isSuccessful || list == null || !today.isSuccessful || day == null) {
            return RefreshResult.SERVICE_PROBLEM
        }
        val zone = runCatching { ZoneId.of(list.timezone) }.getOrNull() ?: return RefreshResult.SERVICE_PROBLEM
        // Which of the two is right is not known, and a medicine is never left out silently.
        if (list.medicines.distinctBy { it.id }.size != list.medicines.size) return RefreshResult.SERVICE_PROBLEM
        if (signOuts.get() != signedIn) return RefreshResult.DONE
        val now = clock.instant()
        dao.replaceMedicines(
            list.medicines.mapIndexedNotNull { index, medicine -> medicine.toEntity(index) },
            ScheduleInfoEntity(zone = zone.id, refreshedAtMs = now.toEpochMilli()),
        )
        dao.replaceAnswers(day.doses.map { it.doseId }, day.doses.mapNotNull { it.toAnswerEntity() })
        dao.deleteAnswersBefore((now - KEEP_ANSWERS).toEpochMilli())
        dao.deletePendingBefore((now - KEEP_ANSWERS).toEpochMilli())
        return RefreshResult.DONE
    }

    override suspend fun saveOnPhone(doseId: String, answer: DoseAnswer, reason: SkipReason?) {
        savePending(doseId, answer, reason)
    }

    private suspend fun savePending(doseId: String, answer: DoseAnswer, reason: SkipReason?): PendingAnswerEntity {
        val pending =
            PendingAnswerEntity(
                doseId = doseId,
                answer = answer.name,
                skipReason = reason?.takeIf { answer == DoseAnswer.SKIPPED }?.name,
                answeredAtMs = clock.millis(),
                state = Sending.WAITING.name,
                problem = null,
            )
        dao.savePending(pending)
        return pending
    }

    override suspend fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?): AnswerResult {
        val pending = savePending(doseId, answer, reason)
        return sending.withLock {
            when (send(pending)) {
                SendOutcome.SENT -> AnswerResult.Sent
                SendOutcome.LATER -> AnswerResult.SavedOnPhone
                SendOutcome.REFUSED -> AnswerResult.Refused(dao.pendingFor(doseId)?.problem ?: GENERIC_REFUSAL)
                SendOutcome.ALREADY -> AnswerResult.Refused(ALREADY_RECORDED)
            }
        }
    }

    override suspend fun sendWaiting(): Boolean = sending.withLock {
        val signedIn = signOuts.get()
        for (pending in dao.waiting()) {
            if (signOuts.get() != signedIn) return@withLock false
            if (send(pending) == SendOutcome.LATER) return@withLock false
        }
        true
    }

    private enum class SendOutcome { SENT, LATER, REFUSED, ALREADY }

    private suspend fun send(pending: PendingAnswerEntity): SendOutcome {
        val signedIn = signOuts.get()
        val response =
            try {
                api.answer(
                    AnswerRequest(
                        doseId = pending.doseId,
                        answer = pending.answer.lowercase(),
                        skipReason = pending.skipReason?.lowercase(),
                        answeredAt = Instant.ofEpochMilli(pending.answeredAtMs).toString(),
                    ),
                )
            } catch (_: IOException) {
                return SendOutcome.LATER
            }
        // Signed out meanwhile. An answer that is kept is sent again, which is safe.
        if (signOuts.get() != signedIn) return SendOutcome.LATER
        val body = response.body()
        if (response.isSuccessful && body != null) {
            dao.deletePending(pending.doseId)
            body.toAnswerEntity()?.let { dao.upsertAnswers(listOf(it)) }
            return SendOutcome.SENT
        }
        // A success without a body: not known to be saved. Sending it again is safe.
        if (response.isSuccessful) return SendOutcome.LATER
        val error = response.apiError()
        return when {
            // Recorded already, perhaps from another phone: the backend's answer counts.
            error.code == "already_answered" -> {
                dao.deletePending(pending.doseId)
                refreshTodayQuietly()
                SendOutcome.ALREADY
            }

            // The session or the service has a problem; the answer is kept and sent later.
            error.status in KEEP_FOR_LATER || error.status >= HTTP_SERVER -> SendOutcome.LATER

            else -> {
                dao.savePending(
                    pending.copy(
                        state = Sending.REFUSED.name,
                        problem =
                        error.message ?: GENERIC_REFUSAL,
                    ),
                )
                SendOutcome.REFUSED
            }
        }
    }

    private suspend fun refreshTodayQuietly() {
        val day =
            try {
                api.today().body()
            } catch (_: IOException) {
                null
            } ?: return
        dao.replaceAnswers(day.doses.map { it.doseId }, day.doses.mapNotNull { it.toAnswerEntity() })
    }

    override suspend fun undo(doseId: String): UndoResult {
        // Not sent yet: undoing only needs the phone.
        if (dao.pendingFor(doseId) != null) {
            dao.deletePending(doseId)
            return UndoResult.Done
        }
        val response =
            try {
                api.undo(doseId)
            } catch (_: UnreadableReplyException) {
                // It may have worked: the hospital's list tells.
                refreshTodayQuietly()
                val stillThere = dao.answersNow().any { it.doseId == doseId }
                return if (stillThere) UndoResult.NotAllowed(UNDO_PROBLEM) else UndoResult.Done
            } catch (_: IOException) {
                return UndoResult.NoInternet
            }
        if (response.isSuccessful) {
            dao.deleteAnswers(listOf(doseId))
            return UndoResult.Done
        }
        refreshTodayQuietly()
        return UndoResult.NotAllowed(response.apiError().message ?: UNDO_REFUSED)
    }

    override suspend fun clear(keepUnsent: Boolean) {
        signOuts.incrementAndGet()
        if (keepUnsent) dao.clearExceptPending((clock.instant() - KEEP_ANSWERS).toEpochMilli()) else dao.clearAll()
    }

    private companion object {
        /** Also how long the backend accepts an answer that was given without internet. */
        val KEEP_ANSWERS: Duration = Duration.ofDays(3)

        /** Signed out meanwhile (the session renews or ends), or asked to wait. */
        val KEEP_FOR_LATER = setOf(401, 429)
        const val HTTP_SERVER = 500
        const val GENERIC_REFUSAL = "This answer could not be saved."
        const val ALREADY_RECORDED = "This dose was already recorded."
        const val UNDO_PROBLEM = "This did not work. Please try again later."
        const val UNDO_REFUSED = "This answer can no longer be changed."
    }
}

// ------------------------------------------------------------------ conversions

private fun parseInstant(text: String?): Instant? = text?.let {
    runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull()
}

/** A medicine whose times cannot be read is skipped rather than shown with wrong times. */
private fun MedicineResponse.toEntity(position: Int): MedicineEntity? {
    val parsed = times.map { runCatching { LocalTime.parse(it) }.getOrNull() ?: return null }
    return MedicineEntity(
        id = id,
        name = name,
        dose = dose,
        instructions = instructions,
        asNeeded = asNeeded,
        times = parsed.joinToString(",") { it.toString() },
        reminders = reminders,
        startsMs = parseInstant(starts)?.toEpochMilli(),
        endsMs = parseInstant(ends)?.toEpochMilli(),
        position = position,
    )
}

private fun DoseResponse.toAnswerEntity(): AnswerEntity? {
    val answer =
        when (status) {
            "taken", "taken_late" -> DoseAnswer.TAKEN
            "skipped" -> DoseAnswer.SKIPPED
            else -> return null
        }
    val at = parseInstant(answeredAt) ?: return null
    val reason = skipReason?.let { code -> SkipReason.entries.firstOrNull { it.name.equals(code, ignoreCase = true) } }
    return AnswerEntity(doseId, answer.name, at.toEpochMilli(), reason?.name)
}

private fun MedicineEntity.toModel() = Medicine(
    id = id,
    name = name,
    dose = dose,
    instructions = instructions,
    asNeeded = asNeeded,
    times = times.split(',').filter { it.isNotBlank() }.map(LocalTime::parse),
    reminders = reminders,
    starts = startsMs?.let(Instant::ofEpochMilli),
    ends = endsMs?.let(Instant::ofEpochMilli),
)

private fun AnswerEntity.toModel() = RecordedAnswer(
    DoseAnswer.valueOf(answer),
    Instant.ofEpochMilli(answeredAtMs),
    skipReason?.let(SkipReason::valueOf),
)
