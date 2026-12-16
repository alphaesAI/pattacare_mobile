package com.pattacare.patient.core.data.session

import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SignInProblem
import com.pattacare.patient.core.model.SignInResult
import com.pattacare.patient.core.network.AccessTokens
import com.pattacare.patient.core.network.ActivateRequest
import com.pattacare.patient.core.network.AuthApi
import com.pattacare.patient.core.network.LoginRequest
import com.pattacare.patient.core.network.PattacareApi
import com.pattacare.patient.core.network.RefreshRequest
import com.pattacare.patient.core.network.TokenResponse
import com.pattacare.patient.core.network.UnreadableReplyException
import com.pattacare.patient.core.network.apiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** The single owner of the patient's sign-in on this phone. */
interface SessionRepository {
    val state: StateFlow<SessionState>

    /** The signed-in patient, once known. */
    val patient: StateFlow<Patient?>

    suspend fun signIn(hospitalNumber: String, password: String): SignInResult

    /**
     * First-time setup. On success the patient is signed in, but the app stays on the setup
     * screens until [enterApp], so the "You're all set" screen can be shown.
     */
    suspend fun activate(hospitalNumber: String, code: String, password: String): SignInResult

    fun enterApp()

    /** Signs out on this phone at once, and tells the backend when it can. */
    fun signOut()

    suspend fun rememberedHospitalNumber(): String?

    suspend fun forgetHospitalNumber()

    /** Reloads the patient's name and hospital number from the backend. */
    suspend fun refreshPatient()
}

@Singleton
class DefaultSessionRepository
@Inject
constructor(
    private val authApi: AuthApi,
    // Lazy: the main API's client needs this class for its tokens, so it is created later.
    private val api: dagger.Lazy<PattacareApi>,
    private val store: SessionStore,
    // Lazy for the same reason.
    private val phoneData: dagger.Lazy<PhoneData>,
    private val clock: Clock,
    @param:ApplicationScope private val scope: CoroutineScope,
) : SessionRepository,
    AccessTokens {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    override val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _patient = MutableStateFlow<Patient?>(null)
    override val patient: StateFlow<Patient?> = _patient.asStateFlow()

    /** Kept in memory only. */
    @Volatile private var access: String? = null

    @Volatile private var accessExpires: Instant = Instant.EPOCH

    /** Only one renewal at a time: the backend gives a new refresh token each time. */
    private val renewal = Mutex()

    init {
        scope.launch {
            _state.value =
                if (store.refreshToken() !=
                    null
                ) {
                    SessionState.SignedIn
                } else {
                    SessionState.SignedOut(expired = store.ended())
                }
        }
    }

    override suspend fun signIn(hospitalNumber: String, password: String): SignInResult =
        begin(hospitalNumber, enter = true) {
            authApi.login(LoginRequest(hospitalNumber, password))
        }

    override suspend fun activate(hospitalNumber: String, code: String, password: String): SignInResult =
        begin(hospitalNumber, enter = false) {
            authApi.activate(ActivateRequest(hospitalNumber, code, password))
        }

    override fun enterApp() {
        if (access != null) _state.value = SessionState.SignedIn
    }

    private suspend fun begin(
        hospitalNumber: String,
        enter: Boolean,
        call: suspend () -> Response<TokenResponse>,
    ): SignInResult {
        val response =
            try {
                call()
            } catch (e: CancellationException) {
                throw e
            } catch (_: UnreadableReplyException) {
                return SignInResult.Failure(SignInProblem.ServiceProblem)
            } catch (_: IOException) {
                return SignInResult.Failure(SignInProblem.NoInternet)
            }
        val tokens = response.body()
        if (!response.isSuccessful || tokens == null) return SignInResult.Failure(problem(response))

        // What an earlier patient could not send is removed before anything can be sent or shown
        // for this one. Capital and small letters count in a hospital number, as on the backend.
        if (hospitalNumber.trim() != store.hospitalNumber()?.trim()) phoneData.get().clear()
        store.saveHospitalNumber(hospitalNumber)
        renewal.withLock { keep(tokens) }
        refreshPatient()
        val patient = _patient.value ?: Patient(id = "", name = "", hospitalNumber = hospitalNumber)
        if (enter) _state.value = SessionState.SignedIn
        return SignInResult.Success(patient)
    }

    private fun problem(response: Response<*>): SignInProblem {
        val error = response.apiError()
        return when {
            error.status == HTTP_UNAUTHORIZED -> SignInProblem.WrongDetails

            error.code == "password_not_allowed" ->
                SignInProblem.PasswordNotAllowed(error.message.orEmpty())

            error.code == "account_locked" ->
                SignInProblem.Locked(error.retryAfterSeconds ?: DEFAULT_LOCK_SECONDS)

            error.status == HTTP_TOO_MANY -> SignInProblem.TooManyAttempts

            else -> SignInProblem.ServiceProblem
        }
    }

    private suspend fun keep(tokens: TokenResponse) {
        access = tokens.accessToken
        accessExpires = clock.instant().plusSeconds(tokens.expiresIn)
        store.saveRefreshToken(tokens.refreshToken)
    }

    private fun accessIsFresh(): Boolean =
        access != null && clock.instant().plusSeconds(EARLY_RENEW_SECONDS) < accessExpires

    override suspend fun current(): String? {
        if (accessIsFresh()) return access
        // Signed out and nothing in memory: no token, and no renewal attempt.
        if (_state.value is SessionState.SignedOut && access == null) return null
        return renew(rejected = null)
    }

    override suspend fun renewAfterRejection(rejected: String): String? = renew(rejected)

    private suspend fun renew(rejected: String?): String? = renewal.withLock {
        // Another call may have renewed while this one waited.
        val now = access
        if (accessIsFresh() && now != rejected) return@withLock now

        val refresh = store.refreshToken() ?: return@withLock null
        val response =
            try {
                authApi.refresh(RefreshRequest(refresh))
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // No internet, or a reply that cannot be read: keep the session; the call fails and can be tried again.
                return@withLock null
            }
        val tokens = response.body()
        when {
            response.isSuccessful && tokens != null -> {
                keep(tokens)
                tokens.accessToken
            }

            response.code() == HTTP_UNAUTHORIZED -> {
                endLocally(expired = true)
                null
            }

            else -> null
        }
    }

    override fun signOut() {
        val token = access
        scope.launch {
            renewal.withLock { endLocally(expired = false) }
            if (token != null) {
                // Best effort: the tokens are already gone from this phone either way.
                withTimeoutOrNull(LOGOUT_TIMEOUT_MS) { runCatching { authApi.logout("Bearer $token") } }
            }
        }
    }

    private suspend fun endLocally(expired: Boolean) {
        access = null
        accessExpires = Instant.EPOCH
        _patient.value = null
        store.saveRefreshToken(null, ended = expired)
        _state.value = SessionState.SignedOut(expired)
    }

    override suspend fun rememberedHospitalNumber(): String? = store.hospitalNumber()

    override suspend fun forgetHospitalNumber() = store.saveHospitalNumber(null)

    override suspend fun refreshPatient() {
        val me =
            try {
                api.get().me()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return
            }
        _patient.value = Patient(id = me.patientId, name = me.name, hospitalNumber = me.mrn)
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_TOO_MANY = 429
        const val DEFAULT_LOCK_SECONDS = 15 * 60L
        const val EARLY_RENEW_SECONDS = 30L
        const val LOGOUT_TIMEOUT_MS = 10_000L
    }
}
