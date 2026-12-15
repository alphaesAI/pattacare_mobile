package com.pattacare.patient.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

/** The daily check-in endpoints (backend step B6). Every call carries the patient's token. */
interface CheckInApi {
    @GET("v1/checkin/today")
    suspend fun today(): Response<CheckInTodayResponse>

    /** Sending the same check-in again is safe: the hospital saves one per `submission_id`. */
    @POST("v1/checkin")
    suspend fun send(@Body body: SendCheckInRequest): Response<CheckInReceivedResponse>
}

@Serializable
data class CheckInTodayResponse(
    /** ready, done, none or unavailable. */
    val state: String,
    val message: String? = null,
    @SerialName("checkin_id") val checkInId: String? = null,
    /** One A2UI 1.0 createSurface message, when ready. */
    val a2ui: JsonObject? = null,
    @SerialName("surgery_day") val surgeryDay: Int? = null,
)

@Serializable
data class SendCheckInRequest(
    @SerialName("checkin_id") val checkInId: String,
    @SerialName("submission_id") val submissionId: String,
    /** By question ID. */
    val answers: JsonObject,
)

@Serializable
data class CheckInReceivedResponse(val status: String, val message: String)
