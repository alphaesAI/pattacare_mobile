package com.pattacare.patient.feature.signin

import com.pattacare.patient.core.data.session.PhoneData
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SignInResult
import kotlinx.coroutines.flow.MutableStateFlow

/** Answers sign-in calls with whatever the test sets in [next]. */
class FakeSession(var remembered: String? = null) : SessionRepository {
    override val state = MutableStateFlow<SessionState>(SessionState.SignedOut())
    override val patient = MutableStateFlow<Patient?>(null)

    var next: SignInResult = SignInResult.Success(Patient("p1", "Test Patient", "TEST-0001"))
    val calls = mutableListOf<List<String>>()
    var entered = false

    override suspend fun signIn(hospitalNumber: String, password: String): SignInResult {
        calls += listOf("signIn", hospitalNumber, password)
        return next
    }

    override suspend fun activate(hospitalNumber: String, code: String, password: String): SignInResult {
        calls += listOf("activate", hospitalNumber, code, password)
        return next
    }

    override fun enterApp() {
        entered = true
    }

    override fun signOut() = Unit

    override suspend fun rememberedHospitalNumber() = remembered

    override suspend fun forgetHospitalNumber() {
        remembered = null
    }

    override suspend fun refreshPatient() = Unit
}

class FakePhoneData : PhoneData {
    override val unsent = MutableStateFlow(false)

    override suspend fun clear() = Unit

    override suspend fun keepOnlyUnsent() = Unit
}
