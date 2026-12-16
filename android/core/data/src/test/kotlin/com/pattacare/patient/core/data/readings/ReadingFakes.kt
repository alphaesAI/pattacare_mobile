package com.pattacare.patient.core.data.readings

import com.pattacare.patient.core.database.PendingReadingEntity
import com.pattacare.patient.core.database.ReadingDao
import com.pattacare.patient.core.database.ReadingEntity
import com.pattacare.patient.core.database.ReadingLimitEntity
import com.pattacare.patient.core.database.ReadingRefreshEntity
import com.pattacare.patient.core.database.ReadingRulesEntity
import com.pattacare.patient.core.network.MeasureResponse
import com.pattacare.patient.core.network.NewReadingRequest
import com.pattacare.patient.core.network.ReadingResponse
import com.pattacare.patient.core.network.ReadingRulesResponse
import com.pattacare.patient.core.network.ReadingsApi
import com.pattacare.patient.core.network.ReadingsResponse
import com.pattacare.patient.core.network.SaveReadingResult
import com.pattacare.patient.core.network.SaveReadingsRequest
import com.pattacare.patient.core.network.SaveReadingsResponse
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.io.IOException

/** The database in memory, with the same behaviour as the Room queries. */
class MemoryReadingDao : ReadingDao {
    private val readings = MutableStateFlow<Map<String, ReadingEntity>>(emptyMap())
    private val pending = MutableStateFlow<Map<String, PendingReadingEntity>>(emptyMap())
    private val limits = MutableStateFlow<List<ReadingLimitEntity>>(emptyList())
    private val rules = MutableStateFlow<ReadingRulesEntity?>(null)
    private val refresh = MutableStateFlow<ReadingRefreshEntity?>(null)

    override fun readings(): Flow<List<ReadingEntity>> = readings.map { it.values.toList() }

    override fun pending(): Flow<List<PendingReadingEntity>> = pending.map { it.values.toList() }

    override fun limits(): Flow<List<ReadingLimitEntity>> = limits

    override fun rules(): Flow<ReadingRulesEntity?> = rules

    override fun refreshed(): Flow<ReadingRefreshEntity?> = refresh

    override suspend fun nextWaiting() =
        pending.value.values.filter { it.state == "WAITING" }.minByOrNull { it.savedAtMs }

    override suspend fun pendingFor(clientId: String) = pending.value[clientId]

    override suspend fun savePending(reading: PendingReadingEntity) =
        pending.update { it + (reading.clientId to reading) }

    override suspend fun deletePending(clientId: String) = pending.update { it - clientId }

    override suspend fun deletePendingBefore(beforeMs: Long) =
        pending.update { map -> map.filterValues { it.savedAtMs >= beforeMs } }

    override suspend fun deleteReading(id: String) = readings.update { it - id }

    override suspend fun upsertReadings(readings: List<ReadingEntity>) =
        this.readings.update { it + readings.associateBy { r -> r.id } }

    override suspend fun saveRefresh(refresh: ReadingRefreshEntity) {
        this.refresh.value = refresh
    }

    override suspend fun insertLimits(limits: List<ReadingLimitEntity>) = this.limits.update { it + limits }

    override suspend fun saveRules(rules: ReadingRulesEntity) {
        this.rules.value = rules
    }

    override suspend fun clearReadings() {
        readings.value = emptyMap()
    }

    override suspend fun clearPending() {
        pending.value = emptyMap()
    }

    override suspend fun clearLimits() {
        limits.value = emptyList()
    }

    override suspend fun clearRules() {
        rules.value = null
    }

    override suspend fun clearRefresh() {
        refresh.value = null
    }
}

/** A backend that saves by `client_id`, or fails like a phone without signal. */
class FakeReadingsApi : ReadingsApi {
    var offline = false

    /** The call never comes back, as on a very bad connection. */
    var hangs = false
    var readings = emptyList<ReadingResponse>()
    var saveError: Pair<Int, String>? = null
    var refusal: String? = null
    var deleteError: Pair<Int, String>? = null

    /** Runs while a list is being fetched, after the backend made it. */
    var whileListing: suspend () -> Unit = {}

    /** Runs while a reading is being sent, after the backend saved it. */
    var whileSaving: suspend () -> Unit = {}
    val sent = mutableListOf<NewReadingRequest>()
    val deleted = mutableListOf<String>()
    var listed = 0

    override suspend fun readings(days: Int): Response<ReadingsResponse> {
        if (offline) throw IOException("no signal")
        listed++
        val answer = ReadingsResponse(readings)
        whileListing()
        return Response.success(answer)
    }

    override suspend fun rules(): Response<ReadingRulesResponse> {
        if (offline) throw IOException("no signal")
        return Response.success(
            ReadingRulesResponse(
                mapOf(
                    "systolic" to MeasureResponse(50.0, 260.0, 90.0, 139.0),
                    "diastolic" to MeasureResponse(30.0, 160.0, 60.0, 89.0),
                    "bpm" to MeasureResponse(30.0, 220.0, 60.0, 100.0),
                    "something_new" to MeasureResponse(1.0, 2.0),
                ),
                MESSAGE,
                7,
            ),
        )
    }

    override suspend fun save(body: SaveReadingsRequest): Response<SaveReadingsResponse> {
        if (offline) throw IOException("no signal")
        if (hangs) awaitCancellation()
        saveError?.let { (status, code) -> return error(status, code) }
        val reading = body.readings.single()
        refusal?.let {
            return Response.success(
                SaveReadingsResponse(listOf(SaveReadingResult(reading.clientId, "refused", null, it))),
            )
        }
        val again = sent.any { it.clientId == reading.clientId }
        if (!again) sent += reading
        val saved =
            ReadingResponse(
                id = "obs-${sent.indexOfFirst { it.clientId == reading.clientId }}",
                type = reading.type,
                values =
                listOfNotNull(
                    reading.systolic?.let { "systolic" to it },
                    reading.diastolic?.let { "diastolic" to it },
                    reading.kg?.let { "kg" to it },
                ).toMap(),
                measuredAt = reading.measuredAt,
                source = "manual",
                outOfRange = (reading.systolic ?: 0.0) > 139,
                deleteUntil = "2026-12-15T08:10:00Z",
            )
        readings = readings.filter { it.id != saved.id } + saved
        whileSaving()
        val message = MESSAGE.takeIf { saved.outOfRange || (reading.pulse ?: 0.0) > 100 }
        return Response.success(
            SaveReadingsResponse(
                listOf(SaveReadingResult(reading.clientId, if (again) "already_saved" else "saved", saved, message)),
            ),
        )
    }

    override suspend fun delete(id: String): Response<Unit> {
        if (offline) throw IOException("no signal")
        deleteError?.let { (status, code) -> return error(status, code) }
        deleted += id
        readings = readings.filter { it.id != id }
        return Response.success(204, Unit)
    }

    private fun <T> error(status: Int, code: String): Response<T> = Response.error(
        status,
        """{"error":{"code":"$code","message":"Message for $code."}}""".toResponseBody(
            "application/json".toMediaType(),
        ),
    )

    companion object {
        const val MESSAGE = "This is outside the usual range. If you feel unwell, call the hospital."
    }
}
