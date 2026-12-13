package com.pattacare.patient.core.model

/** Whether the Pattacare service answered, and which version it runs. */
sealed interface ServerStatus {
    data class Online(val version: String) : ServerStatus

    data object Offline : ServerStatus
}
