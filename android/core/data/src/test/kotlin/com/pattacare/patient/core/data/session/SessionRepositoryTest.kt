package com.pattacare.patient.core.data.session

import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SignInProblem
import com.pattacare.patient.core.model.SignInResult
import com.pattacare.patient.core.network.HealthResponse
import com.pattacare.patient.core.network.MeResponse
import com.pattacare.patient.core.network.NetworkConfig
import com.pattacare.patient.core.network.PattacareApi
import com.pattacare.patient.core.network.di.NetworkModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.util.concurrent.TimeUnit

class SessionRepositoryTest {
    private val server = MockWebServer()
    private val store = MemoryStore()
    private val phoneData = FakePhoneData()
    private val clock = TestClock()

    private val api =
        object : PattacareApi {
            override suspend fun health() = Response.success(HealthResponse("ok", "0.1.0"))

            override suspend fun me() = MeResponse("p1", "Test Patient", "TEST-0001")
        }

    private fun tokens(access: String = "access-1", refresh: String = "refresh-1", expires: Long = 3600) = MockResponse
        .Builder()
        .body("""{"access_token":"$access","refresh_token":"$refresh","token_type":"Bearer","expires_in":$expires}""")
        .build()

    private fun error(code: Int, errorCode: String, retryAfter: String? = null): MockResponse {
        val builder = MockResponse.Builder().code(code).body("""{"error":{"code":"$errorCode","message":"m"}}""")
        if (retryAfter != null) builder.addHeader("Retry-After", retryAfter)
        return builder.build()
    }

    private fun TestScope.repository(): DefaultSessionRepository {
        val authApi = NetworkModule.authApi(NetworkConfig(server.url("/").toString()), NetworkModule.okHttpClient())
        // Not the test's background scope: its work would not run in advanceUntilIdle.
        val appScope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val repo = DefaultSessionRepository(authApi, { api }, store, { phoneData }, clock, appScope)
        advanceUntilIdle()
        return repo
    }

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    @Test
    fun `starts signed out when nothing is saved, signed in when a sign-in is saved`() = runTest {
        assertEquals(SessionState.SignedOut(), repository().state.value)
        store.refresh = "saved"
        assertEquals(SessionState.SignedIn, repository().state.value)
    }

    @Test
    fun `signing in saves the sign-in, remembers the number and loads the patient`() = runTest {
        server.enqueue(tokens())
        val repo = repository()

        val result = repo.signIn("TEST-0001", "a good password")

        assertEquals("Test Patient", (result as SignInResult.Success).patient.name)
        assertEquals(SessionState.SignedIn, repo.state.value)
        assertEquals("refresh-1", store.refresh)
        assertEquals("TEST-0001", store.number)
        assertEquals("/v1/auth/login", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `the backend's answers become the right problems`() = runTest {
        val repo = repository()
        val cases =
            listOf(
                error(401, "wrong_details") to SignInProblem.WrongDetails,
                error(429, "account_locked", retryAfter = "840") to SignInProblem.Locked(840),
                error(429, "too_many_requests") to SignInProblem.TooManyAttempts,
                error(503, "service_unavailable") to SignInProblem.ServiceProblem,
            )
        for ((answer, problem) in cases) {
            server.enqueue(answer)
            assertEquals(SignInResult.Failure(problem), repo.signIn("TEST-0001", "password1"))
        }
        assertEquals(SessionState.SignedOut(), repo.state.value)
        assertNull(store.refresh)
    }

    @Test
    fun `no connection is reported as no internet`() = runTest {
        val repo = repository()
        server.close()

        assertEquals(SignInResult.Failure(SignInProblem.NoInternet), repo.signIn("TEST-0001", "password1"))
    }

    @Test
    fun `setup signs in but stays on the setup screens until the patient opens the app`() = runTest {
        server.enqueue(tokens())
        val repo = repository()

        val result = repo.activate("TEST-0001", "K7QM3HXP", "a good password")

        assertTrue(result is SignInResult.Success)
        assertEquals(SessionState.SignedOut(), repo.state.value)
        repo.enterApp()
        assertEquals(SessionState.SignedIn, repo.state.value)
    }

    @Test
    fun `a fresh token is used without asking the backend`() = runTest {
        server.enqueue(tokens())
        val repo = repository()
        repo.signIn("TEST-0001", "password1")

        assertEquals("access-1", repo.current())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `an old token is renewed only once, even when many calls need it at the same time`() = runTest {
        server.enqueue(tokens(expires = 60))
        server.enqueue(tokens(access = "access-2", refresh = "refresh-2"))
        val repo = repository()
        repo.signIn("TEST-0001", "password1")
        clock.now = clock.now.plusSeconds(120)

        val results = List(5) { async { repo.current() } }.awaitAll()

        assertEquals(List(5) { "access-2" }, results)
        assertEquals(2, server.requestCount)
        assertEquals("refresh-2", store.refresh)
    }

    @Test
    fun `when the backend refuses the renewal, the patient is signed out and told why`() = runTest {
        store.refresh = "old"
        server.enqueue(error(401, "session_expired"))
        val repo = repository()

        assertNull(repo.current())
        assertEquals(SessionState.SignedOut(expired = true), repo.state.value)
        assertNull(store.refresh)
        // Also after the app was closed, so the unsent answers are not removed then.
        assertEquals(SessionState.SignedOut(expired = true), repository().state.value)
    }

    @Test
    fun `without internet the renewal fails but the patient stays signed in`() = runTest {
        store.refresh = "old"
        val repo = repository()
        server.close()

        assertNull(repo.current())
        assertEquals(SessionState.SignedIn, repo.state.value)
        assertEquals("old", store.refresh)
    }

    @Test
    fun `signing out removes the sign-in at once and tells the backend`() = runTest {
        server.enqueue(tokens())
        server.enqueue(MockResponse.Builder().code(204).build())
        val repo = repository()
        repo.signIn("TEST-0001", "password1")
        server.takeRequest()

        repo.signOut()
        // Only the queued steps; advancing the clock would end the 10-second sign-out wait.
        runCurrent()

        assertEquals(SessionState.SignedOut(), repo.state.value)
        assertNull(store.refresh)
        assertNull(repo.patient.value)
        val logout = server.takeRequest(5, TimeUnit.SECONDS)
        assertEquals("/v1/auth/logout", logout?.url?.encodedPath)
        assertEquals("Bearer access-1", logout?.headers?.get("Authorization"))
        // The number stays, so "Welcome back" can show it.
        assertEquals("TEST-0001", store.number)
    }

    @Test
    fun `signing out works without internet`() = runTest {
        server.enqueue(tokens())
        val repo = repository()
        repo.signIn("TEST-0001", "password1")
        server.close()

        repo.signOut()
        advanceUntilIdle()

        assertEquals(SessionState.SignedOut(), repo.state.value)
        assertNull(store.refresh)
    }

    @Test
    fun `after signing out the app does not say that the sign-in ended`() = runTest {
        server.enqueue(tokens())
        server.enqueue(MockResponse.Builder().code(204).build())
        val repo = repository()
        repo.signIn("TEST-0001", "password1")

        repo.signOut()
        runCurrent()

        assertEquals(SessionState.SignedOut(expired = false), repository().state.value)
    }

    @Test
    fun `the same patient keeps what is waiting on the phone`() = runTest {
        store.number = "TEST-0001"
        server.enqueue(tokens())

        repository().signIn(" TEST-0001 ", "password1")

        assertEquals(0, phoneData.cleared)
    }

    @Test
    fun `another patient's data is gone before the new sign-in can be used`() = runTest {
        store.number = "TEST-0001"
        store.ended = true
        server.enqueue(tokens())
        val repo = repository()
        phoneData.whileClearing = {
            assertNull(store.refresh)
            assertEquals("TEST-0001", store.number)
            assertEquals(SessionState.SignedOut(expired = true), repo.state.value)
        }

        repo.signIn("TEST-0002", "password1")

        assertEquals(1, phoneData.cleared)
        assertEquals("TEST-0002", store.number)
        assertEquals("refresh-1", store.refresh)
        assertEquals(false, store.ended)
    }

    @Test
    fun `a number that differs only in capital letters is another patient`() = runTest {
        store.number = "TEST-0001"
        server.enqueue(tokens())

        repository().signIn("test-0001", "password1")

        assertEquals(1, phoneData.cleared)
    }

    @Test
    fun `first-time setup of another patient removes it too, a wrong password does not`() = runTest {
        store.number = "TEST-0001"
        val repo = repository()
        server.enqueue(error(401, "wrong_details"))
        repo.signIn("TEST-0002", "password1")
        assertEquals(0, phoneData.cleared)

        server.enqueue(tokens())
        repo.activate("TEST-0002", "K7QM3HXP", "a good password")
        assertEquals(1, phoneData.cleared)
    }
}
