package com.pattacare.patient.core.data

import com.pattacare.patient.core.data.checkin.CheckInRepositoryTest
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.DefaultCheckInRepository
import com.pattacare.patient.core.data.checkin.HospitalDay
import com.pattacare.patient.core.data.checkin.MemoryPhotoFile
import com.pattacare.patient.core.data.checkin.SendCheckInResult
import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.DefaultMedicineRepository
import com.pattacare.patient.core.data.medicines.MemoryMedicineDao
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.data.readings.DefaultReadingRepository
import com.pattacare.patient.core.data.readings.MemoryReadingDao
import com.pattacare.patient.core.data.readings.SaveResult
import com.pattacare.patient.core.data.session.DefaultSessionRepository
import com.pattacare.patient.core.data.session.FakePhoneData
import com.pattacare.patient.core.data.session.MemoryStore
import com.pattacare.patient.core.data.session.TestClock
import com.pattacare.patient.core.database.AnswerEntity
import com.pattacare.patient.core.database.CheckInEntity
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.ServerStatus
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.model.SignInProblem
import com.pattacare.patient.core.model.SignInResult
import com.pattacare.patient.core.network.NetworkConfig
import com.pattacare.patient.core.network.di.NetworkModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The backend says "200 OK" with a body the app cannot read. Uses the real network code, because
 * that is where such a reply fails. Real time, not the test clock: the calls are real.
 */
class UnreadableRepliesTest {
    private val server = MockWebServer()
    private val clock = TestClock()

    /** The replies by path; every other path gets [other]. */
    private val replies = mutableMapOf<String, String>()
    private var other = "{}"
    private val asked = mutableListOf<String>()

    private val config by lazy { NetworkConfig(server.url("/").toString()) }
    private val client = NetworkModule.okHttpClient()

    private val medicineDao = MemoryMedicineDao()
    private val medicines by lazy {
        DefaultMedicineRepository(NetworkModule.medicinesApi(config, client), medicineDao, clock)
    }
    private val readings by lazy {
        DefaultReadingRepository(NetworkModule.readingsApi(config, client), MemoryReadingDao(), clock)
    }
    private val checkInDao = CheckInRepositoryTest.MemoryDao()
    private val checkIns by lazy {
        DefaultCheckInRepository(
            NetworkModule.checkInApi(config, client),
            checkInDao,
            MemoryPhotoFile(),
            HospitalDay(medicines, clock),
        )
    }
    private val store = MemoryStore()

    private fun session() = DefaultSessionRepository(
        NetworkModule.authApi(config, client),
        { NetworkModule.pattacareApi(config, client) },
        store,
        { FakePhoneData() },
        clock,
        CoroutineScope(Dispatchers.Unconfined),
    )

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.url.encodedPath
                    synchronized(asked) { asked += "${request.method} $path" }
                    val body = replies[path] ?: other
                    return if (body == EMPTY) {
                        MockResponse.Builder().code(204).build()
                    } else {
                        MockResponse.Builder().body(body).build()
                    }
                }
            }
        server.start()
    }

    @After
    fun tearDown() = server.close()

    private fun forEachBadReply(test: suspend (String) -> Unit) = runBlocking {
        for (reply in BAD) {
            other = reply
            test("for the reply <$reply>")
        }
    }

    @Test
    fun `signing in and setting up say that something did not work`() = forEachBadReply { reply ->
        val repository = session()

        val problem = SignInResult.Failure(SignInProblem.ServiceProblem)
        assertEquals(reply, problem, repository.signIn("TEST-0001", "password1"))
        assertEquals(reply, problem, repository.activate("TEST-0001", "K7QM3HXP", "password1"))
        assertEquals(reply, SessionState.SignedOut(), repository.state.value)
        assertNull(reply, store.refresh)
    }

    @Test
    fun `renewing keeps the patient signed in`() = forEachBadReply { reply ->
        store.refresh = "saved"
        val repository = session()

        assertNull(reply, repository.current())
        assertEquals(reply, SessionState.SignedIn, repository.state.value)
        assertEquals(reply, "saved", store.refresh)
    }

    @Test
    fun `the patient's name stays unknown after signing in`() = runBlocking {
        replies["/v1/auth/login"] = """{"access_token":"a","refresh_token":"r","expires_in":3600}"""

        val result = session().signIn("TEST-0001", "password1")

        assertEquals("TEST-0001", (result as SignInResult.Success).patient.hospitalNumber)
    }

    @Test
    fun `the connection check says offline`() = forEachBadReply { reply ->
        val status = DefaultServerRepository(NetworkModule.pattacareApi(config, client)).status()

        assertEquals(reply, ServerStatus.Offline, status)
    }

    @Test
    fun `the saved medicines stay, and the problem is not called no internet`() = runBlocking {
        replies["/v1/medicines"] = MEDICINES
        replies["/v1/medicines/today"] = NO_DOSES
        assertEquals(RefreshResult.DONE, medicines.refresh())

        for (path in listOf("/v1/medicines", "/v1/medicines/today")) {
            for (reply in BAD) {
                val good = replies.put(path, reply)!!
                assertEquals("$path $reply", RefreshResult.SERVICE_PROBLEM, medicines.refresh())
                assertEquals("$path $reply", "Amoxicillin", medicines.snapshot.first().medicines.single().name)
                replies[path] = good
            }
        }
    }

    @Test
    fun `two medicines with the same ID are not saved`() = runBlocking {
        replies["/v1/medicines"] =
            """{"timezone":"Asia/Kolkata","medicines":[{"id":"mr-1","name":"A"},{"id":"mr-1","name":"B"}]}"""
        replies["/v1/medicines/today"] = NO_DOSES

        assertEquals(RefreshResult.SERVICE_PROBLEM, medicines.refresh())
        assertTrue(medicines.snapshot.first().medicines.isEmpty())
    }

    @Test
    fun `a medicine answer is kept and sent again later`() = forEachBadReply { reply ->
        assertEquals(reply, AnswerResult.SavedOnPhone, medicines.answer(DOSE, DoseAnswer.TAKEN, null))
        assertEquals(reply, false, medicines.sendWaiting())
        assertEquals(reply, setOf(DOSE), medicines.snapshot.first().pending.keys)

        replies["/v1/medicines/doses"] = TAKEN
        assertTrue(reply, medicines.sendWaiting())
        assertTrue(reply, medicines.snapshot.first().pending.isEmpty())
        replies.clear()
    }

    @Test
    fun `undo looks at the hospital's list to know what happened`() = runBlocking {
        val answer = AnswerEntity(DOSE, "TAKEN", clock.millis(), null)
        replies["/v1/medicines/doses/$DOSE/answer"] = "<html>"

        medicineDao.upsertAnswers(listOf(answer))
        replies["/v1/medicines/today"] = day("""{"dose_id":"$DOSE","medicine_id":"mr-1","time":"t","status":"due"}""")
        assertEquals(UndoResult.Done, medicines.undo(DOSE))
        assertTrue(medicineDao.answersNow().isEmpty())

        // Still recorded, or not known: never shown as undone.
        for (today in listOf(day(TAKEN), "<html>")) {
            medicineDao.upsertAnswers(listOf(answer))
            replies["/v1/medicines/today"] = today
            assertEquals(
                UndoResult.NotAllowed("This did not work. Please try again later."),
                medicines.undo(DOSE),
            )
            assertEquals(1, medicineDao.answersNow().size)
        }
    }

    @Test
    fun `the saved readings stay, and the problem is not called no internet`() = runBlocking {
        replies["/v1/readings"] = READINGS
        assertEquals(RefreshResult.DONE, readings.refresh())

        for (reply in BAD) {
            replies["/v1/readings"] = reply
            assertEquals(reply, RefreshResult.SERVICE_PROBLEM, readings.refresh())
            assertEquals(reply, "obs-1", readings.snapshot.first().readings.single().id)
        }
    }

    @Test
    fun `rules that cannot be read do not stop the readings`() = forEachBadReply { reply ->
        replies["/v1/readings"] = READINGS

        assertEquals(reply, RefreshResult.DONE, readings.refresh())
        assertEquals(reply, 1, readings.snapshot.first().readings.size)
    }

    @Test
    fun `a reading is kept until the backend clearly says it is saved`() = runBlocking {
        val unclear =
            BAD +
                """{"results":[]}""" +
                """{"results":[{"client_id":"c","status":"something_new"}]}"""
        for (reply in unclear) {
            replies["/v1/readings"] = reply
            val saved = readings.save(ReadingType.WEIGHT, ReadingValues(70.5), clock.instant())
            assertEquals(reply, SaveResult.Saved(null, onPhone = true), saved)
            assertEquals(reply, false, readings.sendWaiting())
        }
        assertEquals(unclear.size, readings.snapshot.first().readings.size)

        replies["/v1/readings"] = """{"results":[{"client_id":"c","status":"already_saved"}]}"""
        assertTrue(readings.sendWaiting())
    }

    @Test
    fun `the check-in says that something did not work`() = forEachBadReply { reply ->
        assertEquals(reply, CheckInToday.ServiceProblem(null), checkIns.today())
    }

    @Test
    fun `the check-in saved on the phone is still shown`() = forEachBadReply { reply ->
        checkInDao.save(checkIn(done = true))

        assertEquals(reply, CheckInToday.Done(6), checkIns.today())
    }

    @Test
    fun `a check-in is never called received`() = forEachBadReply { reply ->
        checkInDao.save(checkIn(done = false))

        assertEquals(reply, SendCheckInResult.NotSent, checkIns.send())
        assertEquals(reply, checkIn(done = false), checkInDao.row.value)
    }

    private fun checkIn(done: Boolean) = CheckInEntity(
        epochDay = clock.instant().epochSecond / SECONDS_A_DAY,
        checkInId = "c1",
        submissionId = "s1",
        surface = "{}",
        answers = """{"pain":4}""",
        surgeryDay = 6,
        done = done,
    )

    private companion object {
        /** Stands for a reply without any body (204). */
        const val EMPTY = "(no body)"
        const val SECONDS_A_DAY = 86_400L

        /** Not JSON, cut off, the wrong shape, missing parts, or nothing at all. */
        val BAD = listOf("<html>Welcome</html>", """{"status":""", "[]", "null", "{}", "", EMPTY)

        const val DOSE = "mr-1_202612130730"
        const val TAKEN =
            """{"dose_id":"$DOSE","medicine_id":"mr-1","time":"2026-12-13T13:00:00+05:30","status":"taken",""" +
                """"answered_at":"2026-12-13T13:05:00+05:30"}"""
        const val MEDICINES =
            """{"timezone":"Asia/Kolkata","medicines":[{"id":"mr-1","name":"Amoxicillin","times":["13:00"]}]}"""

        fun day(dose: String) = """{"date":"2026-12-13","timezone":"Asia/Kolkata","doses":[$dose]}"""

        val NO_DOSES = day("")
        const val READINGS =
            """{"readings":[{"id":"obs-1","type":"weight","values":{"kg":70.5},""" +
                """"measured_at":"2026-12-13T08:00:00Z","source":"manual"}]}"""
    }
}
