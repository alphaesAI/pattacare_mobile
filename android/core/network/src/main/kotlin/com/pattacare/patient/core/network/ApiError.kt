package com.pattacare.patient.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.Response

/** The backend's error body: `{"error": {"code": "...", "message": "..."}}`. */
@Serializable
private data class ErrorBody(val error: ErrorDetail)

@Serializable
private data class ErrorDetail(val code: String, val message: String)

data class ApiError(
    val status: Int,
    val code: String?,
    val message: String?,
    /** From the `Retry-After` header, when the backend asks the app to wait. */
    val retryAfterSeconds: Long?,
)

private val errorJson = Json { ignoreUnknownKeys = true }

/** Reads the error from a failed response. A body that is not the usual shape gives null fields. */
fun Response<*>.apiError(): ApiError {
    val body = runCatching { errorBody()?.string() }.getOrNull()
    val detail = body?.let { runCatching { errorJson.decodeFromString<ErrorBody>(it).error }.getOrNull() }
    return ApiError(
        status = code(),
        code = detail?.code,
        message = detail?.message,
        retryAfterSeconds = headers()["Retry-After"]?.toLongOrNull(),
    )
}
