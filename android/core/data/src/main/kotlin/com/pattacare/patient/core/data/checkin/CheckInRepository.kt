package com.pattacare.patient.core.data.checkin

import com.pattacare.patient.core.database.CheckInDao
import com.pattacare.patient.core.database.CheckInEntity
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInForm
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.network.CheckInApi
import com.pattacare.patient.core.network.CheckInTodayResponse
import com.pattacare.patient.core.network.SendCheckInRequest
import com.pattacare.patient.core.network.UnreadableReplyException
import com.pattacare.patient.core.network.apiError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** The check-in saved on this phone, with the answers so far. */
data class SavedCheckIn(
    val day: LocalDate,
    val form: CheckInForm,
    val answers: Map<String, CheckInAnswer>,
    val surgeryDay: Int?,
)

/** Today's check-in, as far as the phone knows. */
sealed interface CheckInToday {
    data class Ready(val checkIn: SavedCheckIn) : CheckInToday

    /** [photoWaiting]: the answers were received, the wound photo was not. */
    data class Done(val surgeryDay: Int?, val photoWaiting: Boolean = false) : CheckInToday

    /** No check-in for this patient today. */
    data class None(val message: String?) : CheckInToday

    /** A question has no card in this app: the patient calls the hospital or uses its link. */
    data class CannotShow(val message: String?) : CheckInToday

    data object NoInternet : CheckInToday

    data class ServiceProblem(val message: String?) : CheckInToday
}

sealed interface SendCheckInResult {
    /** The hospital saved it. [message] is the backend's, and is shown as it is. */
    data class Received(val message: String) : SendCheckInResult

    /** An earlier try did reach the hospital; changes made after it did not. */
    data object AlreadyReceived : SendCheckInResult

    /** Not known to be saved. The answers stay on the phone until midnight. */
    data object NotSent : SendCheckInResult

    /** The hospital changed the questions: today's check-in must be loaded again. */
    data object QuestionsChanged : SendCheckInResult

    /** Midnight passed, or there is no check-in any more. */
    data object NoLongerToday : SendCheckInResult
}

interface CheckInRepository {
    /** True while answers or a photo are on this phone that the hospital does not have. */
    val unsent: Flow<Boolean>

    /**
     * Today's check-in as it is saved on this phone: [CheckInToday.Ready], [CheckInToday.Done], or null.
     * It belongs to one day: collect it again when a new day begins.
     */
    val onPhone: Flow<CheckInToday?>

    /** Asks the backend, and keeps the questions on the phone. Without internet: what is saved. */
    suspend fun today(): CheckInToday

    /** Keeps one answer on the phone, and returns all of them. */
    suspend fun answer(question: CheckInStep.Question, answer: CheckInAnswer): SavedCheckIn?

    suspend fun send(): SendCheckInResult

    /**
     * For sign-out: nothing about the patient stays on the phone. With [keepUnsent], what the
     * hospital does not have yet stays, as long as it can still be sent.
     */
    suspend fun clear(keepUnsent: Boolean = false)
}

@Singleton
class DefaultCheckInRepository
@Inject
constructor(
    private val api: CheckInApi,
    private val dao: CheckInDao,
    private val photo: PhotoFile,
    private val day: HospitalDay,
) : CheckInRepository {
    /** One change at a time, so an answer is never lost to another one. */
    private val changes = Mutex()

    /** Counts sign-outs: an answer from the backend that arrives after one is thrown away. */
    private val signOuts = AtomicInteger()

    override val unsent: Flow<Boolean> =
        dao.saved().map {
            it != null && it.epochDay == day.today().toEpochDay() &&
                (it.photoWaiting || (!it.done && it.answers != NO_ANSWERS))
        }

    override val onPhone: Flow<CheckInToday?> =
        dao.saved().map { it?.takeIf { saved -> saved.epochDay == day.today().toEpochDay() }?.toToday() }

    private suspend fun saved(): CheckInEntity? {
        val saved = dao.saved().first() ?: return null
        if (saved.epochDay == day.today().toEpochDay()) return saved
        forget()
        return null
    }

    private suspend fun forget() {
        dao.clear()
        photo.delete()
    }

    override suspend fun today(): CheckInToday {
        val signedIn = signOuts.get()
        // Not inside the lock: saving an answer never waits for the internet.
        var unreadable = false
        val response =
            try {
                withTimeoutOrNull(PATIENCE_MS) { api.today() }
            } catch (_: UnreadableReplyException) {
                unreadable = true
                null
            } catch (_: IOException) {
                null
            }
        return changes.withLock {
            when {
                signOuts.get() != signedIn -> CheckInToday.NoInternet
                unreadable -> savedToday() ?: CheckInToday.ServiceProblem(null)
                response == null -> savedToday() ?: CheckInToday.NoInternet
                else -> read(response)
            }
        }
    }

    private suspend fun read(response: Response<CheckInTodayResponse>): CheckInToday {
        val body = response.body()
        if (!response.isSuccessful || body == null) {
            return savedToday() ?: CheckInToday.ServiceProblem(response.apiError().message)
        }
        return when (body.state) {
            "ready" -> ready(body)

            "done" -> {
                // The reply to the answers may have been lost: then the photo still has to go.
                CheckInToday.Done(body.surgeryDay, markDone(body.surgeryDay))
            }

            "none" -> {
                forget()
                CheckInToday.None(body.message)
            }

            "unavailable" -> {
                forget()
                CheckInToday.CannotShow(body.message)
            }

            // A state this app does not know yet.
            else -> CheckInToday.ServiceProblem(null)
        }
    }

    private suspend fun savedToday(): CheckInToday? = saved()?.toToday()

    private suspend fun CheckInEntity.toToday(): CheckInToday? =
        if (done) CheckInToday.Done(surgeryDay, photoWaiting) else toModel()?.let(CheckInToday::Ready)

    private suspend fun ready(body: CheckInTodayResponse): CheckInToday {
        val id = body.checkInId
        val form = id?.let { body.a2ui?.let { message -> CheckInSurface.read(message, id) } }
        if (id == null || form == null) return CheckInToday.CannotShow(null)
        val before = saved()?.takeIf { !it.done }
        val kept = before?.let { earlier ->
            // After a change of questions, answers that still fit stay.
            val answers = json(earlier.answers)
            JsonObject(
                form.questions
                    .mapNotNull { q -> answers[q.id]?.let { a -> CheckInSurface.answer(q, a)?.let { q.id to a } } }
                    .toMap(),
            ).toString()
        }
        val entity =
            CheckInEntity(
                epochDay = day.today().toEpochDay(),
                checkInId = id,
                submissionId = before?.takeIf { it.checkInId == id }?.submissionId ?: UUID.randomUUID().toString(),
                surface = body.a2ui.toString(),
                answers = kept ?: NO_ANSWERS,
                surgeryDay = body.surgeryDay,
                done = false,
            )
        dao.save(entity)
        return CheckInToday.Ready(entity.toModel()!!)
    }

    /** The answers leave the phone. Returns whether a photo still has to be sent. */
    private suspend fun markDone(surgeryDay: Int?): Boolean {
        val before = saved()
        val waits = before != null && (before.photoWaiting || (!before.done && before.photoTaken()))
        if (!waits) photo.delete()
        dao.save(
            CheckInEntity(
                epochDay = day.today().toEpochDay(),
                checkInId = "",
                submissionId = if (waits) before.submissionId else "",
                surface = NO_ANSWERS,
                answers = NO_ANSWERS,
                surgeryDay = surgeryDay,
                done = true,
                photoWaiting = waits,
            ),
        )
        return waits
    }

    /** True when the photo belongs to the answers as they are now. */
    private suspend fun CheckInEntity.photoTaken(): Boolean {
        val checkIn = toModel() ?: return false
        return checkIn.form.questions.any {
            it is CheckInStep.WoundPhoto && it.asked(checkIn.answers) &&
                checkIn.answers[it.id] == CheckInAnswer.Photo(taken = true)
        }
    }

    /**
     * The answers as they are sent: only to questions that are asked. A photo that is not on the
     * phone any more, or that the patient does not want to share, is said to be skipped.
     */
    private suspend fun CheckInEntity.toSend(): JsonObject {
        val saved = json(answers)
        val checkIn = toModel() ?: return saved
        val sent =
            checkIn.form.questions.filter { it.asked(checkIn.answers) }.mapNotNull { question ->
                val answer = checkIn.answers[question.id]
                when {
                    answer != null -> question.id to saved.getValue(question.id)

                    question is CheckInStep.WoundPhoto ->
                        question.id to CheckInSurface.write(CheckInAnswer.Photo(taken = false))

                    else -> null
                }
            }
        return JsonObject(sent.toMap())
    }

    override suspend fun answer(question: CheckInStep.Question, answer: CheckInAnswer): SavedCheckIn? =
        changes.withLock {
            require(question.accepts(answer)) { "The answer does not fit the question" }
            val saved = saved()?.takeIf { !it.done } ?: return@withLock null
            val answers = JsonObject(json(saved.answers) + (question.id to CheckInSurface.write(answer)))
            val changed = saved.copy(answers = answers.toString())
            dao.save(changed)
            changed.toModel()
        }

    override suspend fun send(): SendCheckInResult = changes.withLock {
        val signedIn = signOuts.get()
        // Yesterday's answers are never sent as today's.
        val saved = saved()?.takeIf { !it.done } ?: return@withLock SendCheckInResult.NoLongerToday
        val response =
            try {
                api.send(SendCheckInRequest(saved.checkInId, saved.submissionId, saved.toSend()))
            } catch (_: IOException) {
                return@withLock SendCheckInResult.NotSent
            }
        if (signOuts.get() != signedIn) return@withLock SendCheckInResult.NotSent
        val body = response.body()
        if (response.isSuccessful && body?.status == "received") {
            markDone(saved.surgeryDay)
            return@withLock SendCheckInResult.Received(body.message)
        }
        when (response.apiError().code) {
            // This submission ID was saved before, with the answers of an earlier try.
            "already_used" -> {
                markDone(saved.surgeryDay)
                SendCheckInResult.AlreadyReceived
            }

            "questions_changed" -> SendCheckInResult.QuestionsChanged

            "no_checkin" -> {
                forget()
                SendCheckInResult.NoLongerToday
            }

            else -> SendCheckInResult.NotSent
        }
    }

    override suspend fun clear(keepUnsent: Boolean) {
        signOuts.incrementAndGet()
        // A check-in belongs to one day: yesterday's is not kept.
        if (!keepUnsent || !unsent.first()) forget()
    }

    private suspend fun CheckInEntity.toModel(): SavedCheckIn? {
        val form = CheckInSurface.read(json(surface), checkInId) ?: return null
        val saved = json(answers)
        val havePhoto = form.questions.any { it is CheckInStep.WoundPhoto } && photo.exists()
        return SavedCheckIn(
            day = LocalDate.ofEpochDay(epochDay),
            form = form,
            answers =
            form.questions
                .mapNotNull { q -> saved[q.id]?.let { CheckInSurface.answer(q, it) }?.let { q.id to it } }
                // A photo that is gone has to be taken again.
                .filter { (_, answer) -> answer != CheckInAnswer.Photo(taken = true) || havePhoto }
                .toMap(),
            surgeryDay = surgeryDay,
        )
    }

    private companion object {
        const val NO_ANSWERS = "{}"

        /** With a bad connection, the patient goes on with what is on the phone after this time. */
        const val PATIENCE_MS = 8_000L

        fun json(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject
    }
}
