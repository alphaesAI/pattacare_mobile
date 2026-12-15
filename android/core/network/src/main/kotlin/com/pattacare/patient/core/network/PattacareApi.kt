package com.pattacare.patient.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.GET

/** The Pattacare mobile backend's API. Endpoints are added step by step. */
interface PattacareApi {
    @GET("health")
    suspend fun health(): Response<HealthResponse>

    /** Who is signed in. Needs the patient's token, which the client adds. */
    @GET("v1/me")
    suspend fun me(): MeResponse
}

@Serializable
data class HealthResponse(val status: String, val version: String)
