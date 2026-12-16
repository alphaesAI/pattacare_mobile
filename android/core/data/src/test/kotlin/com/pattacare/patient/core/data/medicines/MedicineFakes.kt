package com.pattacare.patient.core.data.medicines

import com.pattacare.patient.core.database.AnswerEntity
import com.pattacare.patient.core.database.MedicineDao
import com.pattacare.patient.core.database.MedicineEntity
import com.pattacare.patient.core.database.PendingAnswerEntity
import com.pattacare.patient.core.database.ScheduleInfoEntity
import com.pattacare.patient.core.network.AnswerRequest
import com.pattacare.patient.core.network.DoseResponse
import com.pattacare.patient.core.network.MedicinesApi
import com.pattacare.patient.core.network.MedicinesResponse
import com.pattacare.patient.core.network.TodayResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.io.IOException

/** The database in memory, with the same behaviour as the Room queries. */
class MemoryMedicineDao : MedicineDao {
    val medicinesState = MutableStateFlow<List<MedicineEntity>>(emptyList())
    val infoState = MutableStateFlow<ScheduleInfoEntity?>(null)
    val answersState = MutableStateFlow<Map<String, AnswerEntity>>(emptyMap())
    val pendingState = MutableStateFlow<Map<String, PendingAnswerEntity>>(emptyMap())

    override fun medicines(): Flow<List<MedicineEntity>> = medicinesState.map { list -> list.sortedBy { it.position } }

    override suspend fun medicinesNow() = medicinesState.value.sortedBy { it.position }

    override fun info(): Flow<ScheduleInfoEntity?> = infoState

    override suspend fun infoNow() = infoState.value

    override fun answers(): Flow<List<AnswerEntity>> = answersState.map { it.values.toList() }

    override suspend fun answersNow() = answersState.value.values.toList()

    override fun pending(): Flow<List<PendingAnswerEntity>> = pendingState.map { it.values.toList() }

    override suspend fun waiting() = pendingState.value.values
        .filter { it.state == "WAITING" }
        .sortedBy { it.answeredAtMs }

    override suspend fun pendingFor(doseId: String) = pendingState.value[doseId]

    override suspend fun upsertAnswers(answers: List<AnswerEntity>) = answersState.update {
        it +
            answers.associateBy { a -> a.doseId }
    }

    override suspend fun deleteAnswers(doseIds: List<String>) = answersState.update { it - doseIds.toSet() }

    override suspend fun deleteAnswersBefore(beforeMs: Long) = answersState.update { map ->
        map.filterValues {
            it.answeredAtMs >=
                beforeMs
        }
    }

    override suspend fun savePending(answer: PendingAnswerEntity) = pendingState.update {
        it + (answer.doseId to answer)
    }

    override suspend fun deletePending(doseId: String) = pendingState.update { it - doseId }

    override suspend fun deletePendingBefore(beforeMs: Long) = pendingState.update { map ->
        map.filterValues { it.answeredAtMs >= beforeMs }
    }

    override suspend fun clearMedicines() {
        medicinesState.value = emptyList()
    }

    override suspend fun insertMedicines(medicines: List<MedicineEntity>) = medicinesState.update { it + medicines }

    override suspend fun saveInfo(info: ScheduleInfoEntity) {
        infoState.value = info
    }

    override suspend fun clearInfo() {
        infoState.value = null
    }

    override suspend fun clearAnswers() {
        answersState.value = emptyMap()
    }

    override suspend fun clearPending() {
        pendingState.value = emptyMap()
    }
}

/** A backend that answers from simple rules, or fails like a phone without signal. */
class FakeMedicinesApi : MedicinesApi {
    var offline = false
    var medicines = MedicinesResponse("Asia/Kolkata", emptyList())
    var today = TodayResponse("2026-12-13", "Asia/Kolkata", emptyList())

    /** Error replies for the answer call: status and code. Null means it is recorded. */
    var answerError: Pair<Int, String>? = null
    var undoError: Pair<Int, String>? = null
    val sent = mutableListOf<AnswerRequest>()
    val undone = mutableListOf<String>()

    /** What happens on the phone while the backend answers. */
    var whileAnswering: suspend () -> Unit = {}
    var whileListing: suspend () -> Unit = {}

    private fun <T> check(): Unit = if (offline) throw IOException("no signal") else Unit

    override suspend fun medicines(): Response<MedicinesResponse> {
        check<Unit>()
        return Response.success(medicines)
    }

    override suspend fun today(): Response<TodayResponse> {
        check<Unit>()
        whileListing()
        return Response.success(today)
    }

    override suspend fun answer(body: AnswerRequest): Response<DoseResponse> {
        check<Unit>()
        answerError?.let { (status, code) -> return error(status, code) }
        sent += body
        whileAnswering()
        return Response.success(
            DoseResponse(
                doseId = body.doseId,
                medicineId = body.doseId.substringBefore('_'),
                time = "2026-12-13T13:00:00+05:30",
                status = if (body.answer == "taken") "taken" else "skipped",
                answeredAt = "2026-12-13T13:05:00+05:30",
                skipReason = body.skipReason,
            ),
        )
    }

    override suspend fun undo(doseId: String): Response<DoseResponse> {
        check<Unit>()
        undoError?.let { (status, code) -> return error(status, code) }
        undone += doseId
        return Response.success(DoseResponse(doseId, doseId.substringBefore('_'), "2026-12-13T13:00:00+05:30", "due"))
    }

    private fun <T> error(status: Int, code: String): Response<T> = Response.error(
        status,
        """{"error":{"code":"$code","message":"Message for $code."}}""".toResponseBody(
            "application/json".toMediaType(),
        ),
    )
}
