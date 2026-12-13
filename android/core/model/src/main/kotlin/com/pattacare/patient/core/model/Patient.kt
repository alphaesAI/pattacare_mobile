package com.pattacare.patient.core.model

/** The signed-in patient, as the backend's `/v1/me` describes them. */
data class Patient(val id: String, val name: String, val hospitalNumber: String?) {
    /** The first name, for greetings such as "You're all set, Asha". */
    val firstName: String get() = name.trim().substringBefore(' ').ifEmpty { name }
}
