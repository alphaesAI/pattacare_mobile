package com.pattacare.patient.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

/** The medicine endpoints (backend step B4). Every call carries the patient's token. */
interface MedicinesApi {
    @GET("v1/medicines")
    suspend fun medicines(): Response<MedicinesResponse>

    @GET("v1/medicines/today")
    suspend fun today(): Response<TodayResponse>

    /** Sending the same answer again is safe: the backend keeps one record per dose. */
    @POST("v1/medicines/doses")
    suspend fun answer(@Body body: AnswerRequest): Response<DoseResponse>

    @DELETE("v1/medicines/doses/{doseId}/answer")
    suspend fun undo(@Path("doseId") doseId: String): Response<DoseResponse>
}

@Serializable
data class MedicinesResponse(val timezone: String, val medicines: List<MedicineResponse>)

@Serializable
data class MedicineResponse(
    val id: String,
    val name: String,
    val dose: String? = null,
    val instructions: String? = null,
    @SerialName("as_needed") val asNeeded: Boolean = false,
    /** HH:MM in the hospital's time zone. */
    val times: List<String> = emptyList(),
    val reminders: Boolean = false,
    /** ISO 8601 with an offset. */
    val starts: String? = null,
    val ends: String? = null,
)

@Serializable
data class TodayResponse(val date: String, val timezone: String, val doses: List<DoseResponse>)

@Serializable
data class DoseResponse(
    @SerialName("dose_id") val doseId: String,
    @SerialName("medicine_id") val medicineId: String,
    val time: String,
    /** upcoming, due, taken, taken_late, skipped or missed. */
    val status: String,
    @SerialName("answered_at") val answeredAt: String? = null,
    @SerialName("skip_reason") val skipReason: String? = null,
)

@Serializable
data class AnswerRequest(
    @SerialName("dose_id") val doseId: String,
    /** taken or skipped. */
    val answer: String,
    @SerialName("skip_reason") val skipReason: String? = null,
    /** When the patient answered, ISO 8601: the answer may be sent later. */
    @SerialName("answered_at") val answeredAt: String? = null,
)
