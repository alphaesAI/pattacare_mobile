package com.pattacare.patient.core.network

import kotlinx.serialization.Serializable
import retrofit2.http.GET

/** The Pattacare mobile backend's API. Endpoints are added step by step. */
interface PattacareApi {
    @GET("health")
    suspend fun health(): HealthResponse
}

@Serializable
data class HealthResponse(val status: String, val version: String)
