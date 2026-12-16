package com.pattacare.patient.core.network

import kotlinx.serialization.Serializable
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** The wound photo, sent on its own after the answers were received. */
interface PhotoApi {
    /** [agreedAt]: when the patient agreed to share photos. Sending again saves one photo. */
    @PUT("v1/checkin/{submission_id}/photo")
    suspend fun send(
        @Path("submission_id") submissionId: String,
        @Query("agreed_at") agreedAt: String,
        @Body jpeg: RequestBody,
    ): Response<PhotoReceivedResponse>
}

@Serializable
data class PhotoReceivedResponse(val status: String)
