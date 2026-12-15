package com.pattacare.patient.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** The reading endpoints (backend step B5). Every call carries the patient's token. */
interface ReadingsApi {
    @GET("v1/readings")
    suspend fun readings(@Query("days") days: Int): Response<ReadingsResponse>

    /** The limits, usual ranges and message, for checking a reading without internet. */
    @GET("v1/readings/rules")
    suspend fun rules(): Response<ReadingRulesResponse>

    /** Sending the same reading again is safe: the backend keeps one record per `client_id`. */
    @POST("v1/readings")
    suspend fun save(@Body body: SaveReadingsRequest): Response<SaveReadingsResponse>

    @DELETE("v1/readings/{id}")
    suspend fun delete(@Path("id") id: String): Response<Unit>
}

@Serializable
data class ReadingsResponse(val readings: List<ReadingResponse>)

@Serializable
data class ReadingResponse(
    val id: String,
    /** blood_pressure, oxygen, pulse or weight. */
    val type: String,
    /** By name: systolic and diastolic, spo2, bpm or kg. */
    val values: Map<String, Double>,
    /** ISO 8601 with an offset. */
    @SerialName("measured_at") val measuredAt: String,
    /** manual, health_connect or clinic. */
    val source: String,
    @SerialName("out_of_range") val outOfRange: Boolean = false,
    @SerialName("delete_until") val deleteUntil: String? = null,
    /** For a pulse taken with another reading: that reading's ID. */
    @SerialName("measured_with") val measuredWith: String? = null,
)

@Serializable
data class ReadingRulesResponse(
    val measures: Map<String, MeasureResponse>,
    @SerialName("out_of_range_message") val outOfRangeMessage: String,
    @SerialName("manual_max_age_days") val manualMaxAgeDays: Int,
)

@Serializable
data class MeasureResponse(
    val lowest: Double,
    val highest: Double,
    @SerialName("usual_low") val usualLow: Double? = null,
    @SerialName("usual_high") val usualHigh: Double? = null,
)

@Serializable
data class SaveReadingsRequest(val readings: List<NewReadingRequest>)

@Serializable
data class NewReadingRequest(
    @SerialName("client_id") val clientId: String,
    val type: String,
    @SerialName("measured_at") val measuredAt: String,
    val source: String,
    val systolic: Double? = null,
    val diastolic: Double? = null,
    val spo2: Double? = null,
    val bpm: Double? = null,
    val kg: Double? = null,
    /** Taken with a blood pressure or oxygen reading. */
    val pulse: Double? = null,
)

@Serializable
data class SaveReadingsResponse(val results: List<SaveReadingResult>)

@Serializable
data class SaveReadingResult(
    @SerialName("client_id") val clientId: String,
    /** saved, already_saved or refused. */
    val status: String,
    val reading: ReadingResponse? = null,
    /** Why it was refused, or the out-of-range message. */
    val message: String? = null,
)
