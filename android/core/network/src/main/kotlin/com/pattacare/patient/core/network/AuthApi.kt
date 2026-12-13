package com.pattacare.patient.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

/**
 * The backend's sign-in endpoints. These calls do not carry the patient's token automatically,
 * so they use their own client without the token handling (see `NetworkModule`).
 */
interface AuthApi {
    @POST("v1/auth/activate")
    suspend fun activate(@Body body: ActivateRequest): Response<TokenResponse>

    @POST("v1/auth/login")
    suspend fun login(@Body body: LoginRequest): Response<TokenResponse>

    @POST("v1/auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): Response<TokenResponse>

    @POST("v1/auth/logout")
    suspend fun logout(@Header("Authorization") authorization: String): Response<Unit>
}

@Serializable
data class ActivateRequest(val mrn: String, val code: String, val password: String)

@Serializable
data class LoginRequest(val mrn: String, val password: String)

@Serializable
data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Long,
) {
    // Never print tokens, not even in a crash report.
    override fun toString(): String = "TokenResponse(expiresIn=$expiresIn)"
}

@Serializable
data class MeResponse(@SerialName("patient_id") val patientId: String, val name: String, val mrn: String? = null)
