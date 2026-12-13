package com.pattacare.patient.core.network

/**
 * Gives the network layer the patient's access token. The data layer implements it, because it
 * owns the saved sign-in.
 */
interface AccessTokens {
    /** The current access token, renewing it first if needed. Null when signed out. */
    suspend fun current(): String?

    /**
     * Called when the backend refused [rejected]. Returns a new token to retry with, or null to
     * give up (the data layer then signs the patient out if the session has ended).
     */
    suspend fun renewAfterRejection(rejected: String): String?
}
