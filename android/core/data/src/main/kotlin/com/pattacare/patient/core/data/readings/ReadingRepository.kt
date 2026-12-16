package com.pattacare.patient.core.data.readings

import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.database.PendingReadingEntity
import com.pattacare.patient.core.database.ReadingDao
import com.pattacare.patient.core.database.ReadingRefreshEntity
import com.pattacare.patient.core.model.Reading
import com.pattacare.patient.core.model.ReadingRules
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.network.ReadingsApi
import com.pattacare.patient.core.network.SaveReadingResult
import com.pattacare.patient.core.network.SaveReadingsRequest
import com.pattacare.patient.core.network.UnreadableReplyException
import com.pattacare.patient.core.network.apiError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Everything saved on the phone about the patient's readings. */
data class ReadingsSnapshot(
    /** Newest first: saved by the backend, and typed on this phone but not sent yet. */
    val readings: List<Reading> = emptyList(),
    /** Null until they were fetched once. */
    val rules: ReadingRules? = null,
    /** Null until the list was fetched once. */
    val refreshedAt: Instant? = null,
)

sealed interface SaveResult {
    /** [onPhone]: no internet, so it is kept on the phone and sent later. */
    data class Saved(val outOfRangeMessage: String?, val onPhone: Boolean) : SaveResult

    /** Not saved anywhere, so the patient can correct it. */
    data class Refused(val message: String) : SaveResult
}

sealed interface DeleteResult {
    data object Done : DeleteResult

    data object NoInternet : DeleteResult

    data class NotAllowed(val message: String) : DeleteResult
}

interface ReadingRepository {
    val snapshot: Flow<ReadingsSnapshot>

    /** Fetches the rules and the readings of the last [DAYS] days, and saves them on the phone. */
    suspend fun refresh(): RefreshResult

    /** Saves the reading on the phone first, then tries to send it straight away. */
    suspend fun save(type: ReadingType, values: ReadingValues, measuredAt: Instant): SaveResult

    suspend fun delete(id: String): DeleteResult

    /** Sends readings saved without internet. False when it should be tried again later. */
    suspend fun sendWaiting(): Boolean

    /**
     * For sign-out: nothing about the patient stays on the phone. With [keepUnsent], what the
     * hospital does not have yet stays, as long as it can still be sent.
     */
    suspend fun clear(keepUnsent: Boolean = false)

    companion object {
        const val DAYS = 90
    }
}

@Singleton
class DefaultReadingRepository
@Inject
constructor(
    private val api: ReadingsApi,
    private val dao: ReadingDao,
    private val clock: Clock,
) : ReadingRepository {
    /** One send or delete at a time, so a reading is never deleted while it is being sent. */
    private val sending = Mutex()

    /** Goes up when a reading is sent or deleted, so a list fetched before that is not used. */
    private val changes = AtomicInteger()

    /** Goes up at sign-out, so an answer that arrives afterwards is not saved on the phone. */
    private val signOuts = AtomicInteger()

    override val snapshot: Flow<ReadingsSnapshot> =
        combine(dao.readings(), dao.pending(), dao.limits(), dao.rules(), dao.refreshed()) {
                saved,
                pending,
                limits,
                rules,
                refreshed,
            ->
            ReadingsSnapshot(
                readings =
                (saved.mapNotNull { it.toModel() } + pending.map { it.toModel() })
                    .sortedByDescending { it.measuredAt },
                rules = rules?.toModel(limits),
                refreshedAt = refreshed?.let { Instant.ofEpochMilli(it.refreshedAtMs) },
            )
        }

    override suspend fun refresh(): RefreshResult {
        val signedIn = signOuts.get()
        try {
            val rules = fetchRules()
            if (rules != null && signOuts.get() == signedIn) dao.replaceRules(rules.first, rules.second)
            // Readings waiting on the phone go first, so the backend's list includes them.
            sendWaiting()
            repeat(FETCH_TRIES) {
                val before = changes.get()
                val response = api.readings(ReadingRepository.DAYS)
                val body = response.body()
                if (!response.isSuccessful || body == null) return RefreshResult.SERVICE_PROBLEM
                val done =
                    sending.withLock {
                        if (signOuts.get() != signedIn) return RefreshResult.DONE
                        // A reading was sent or deleted meanwhile: this list is already old.
                        if (changes.get() != before) return@withLock false
                        dao.replaceReadings(body.readings.toEntities(), ReadingRefreshEntity(0, clock.millis()))
                        true
                    }
                if (done) return RefreshResult.DONE
            }
            return RefreshResult.DONE
        } catch (_: UnreadableReplyException) {
            return RefreshResult.SERVICE_PROBLEM
        } catch (_: IOException) {
            return RefreshResult.NO_INTERNET
        }
    }

    /** Null when the backend has a problem with them: the saved rules stay, and the readings go on. */
    private suspend fun fetchRules() = try {
        api.rules().body()?.toEntities()
    } catch (_: UnreadableReplyException) {
        null
    }

    override suspend fun save(type: ReadingType, values: ReadingValues, measuredAt: Instant): SaveResult {
        val rules = snapshot.first().rules
        val unusual = rules?.isOutOfRange(type, values) == true
        val message = rules?.outOfRangeMessage?.takeIf { unusual }
        val pending =
            PendingReadingEntity(
                clientId = UUID.randomUUID().toString(),
                type = type.name,
                main = values.main,
                bottom = values.bottom,
                pulse = values.pulse,
                measuredAtMs = measuredAt.toEpochMilli(),
                savedAtMs = clock.millis(),
                outOfRange = unusual,
                state = Sending.WAITING.name,
                problem = null,
            )
        dao.savePending(pending)
        // On a very slow connection the patient does not wait: it is on the phone and sent later.
        val outcome =
            withTimeoutOrNull(PATIENCE_MS) {
                sending.withLock {
                    val now = dao.pendingFor(pending.clientId)
                    when {
                        // The background sender was faster.
                        now == null -> SendOutcome.Sent(null)

                        now.state == Sending.REFUSED.name -> SendOutcome.Refused(now.problem ?: GENERIC_REFUSAL)

                        else -> send(now)
                    }
                }
            } ?: SendOutcome.Later
        return when (outcome) {
            is SendOutcome.Sent -> SaveResult.Saved(outcome.message ?: message, onPhone = false)

            SendOutcome.Later -> SaveResult.Saved(message, onPhone = true)

            is SendOutcome.Refused -> {
                dao.deletePending(pending.clientId)
                SaveResult.Refused(outcome.message)
            }
        }
    }

    override suspend fun sendWaiting(): Boolean {
        while (true) {
            val done =
                sending.withLock {
                    val next = dao.nextWaiting() ?: return true
                    send(next) != SendOutcome.Later
                }
            if (!done) return false
        }
    }

    private sealed interface SendOutcome {
        data class Sent(val message: String?) : SendOutcome

        data object Later : SendOutcome

        data class Refused(val message: String) : SendOutcome
    }

    private suspend fun send(pending: PendingReadingEntity): SendOutcome {
        val signedIn = signOuts.get()
        val response =
            try {
                api.save(SaveReadingsRequest(listOf(pending.toRequest())))
            } catch (_: IOException) {
                return SendOutcome.Later
            }
        if (signOuts.get() != signedIn) return SendOutcome.Later
        val result = response.body()?.results?.firstOrNull()
        if (response.isSuccessful) {
            return when (result?.status) {
                "saved", "already_saved" -> saved(pending, result)

                "refused" -> refuse(pending, result.message)

                // No clear answer: kept on the phone. Sending it again is safe.
                else -> SendOutcome.Later
            }
        }
        val error = response.apiError()
        // The session or the service has a problem: the reading is kept and sent later.
        if (error.status in KEEP_FOR_LATER || error.status >= HTTP_SERVER) return SendOutcome.Later
        return refuse(pending, error.message)
    }

    private suspend fun saved(pending: PendingReadingEntity, result: SaveReadingResult): SendOutcome {
        changes.incrementAndGet()
        val entity = result.reading?.toEntity(pulse = pending.pulse, pulseOutOfRange = result.message != null)
        dao.markSaved(pending.clientId, entity)
        return SendOutcome.Sent(result.message)
    }

    private suspend fun refuse(pending: PendingReadingEntity, message: String?): SendOutcome {
        val problem = message ?: GENERIC_REFUSAL
        dao.savePending(pending.copy(state = Sending.REFUSED.name, problem = problem))
        return SendOutcome.Refused(problem)
    }

    override suspend fun delete(id: String): DeleteResult = sending.withLock {
        // Not sent yet, or refused: it is only on the phone.
        if (dao.pendingFor(id) != null) {
            dao.deletePending(id)
            return DeleteResult.Done
        }
        val response =
            try {
                api.delete(id)
            } catch (_: IOException) {
                return DeleteResult.NoInternet
            }
        // Not found: it was already deleted, perhaps from another phone.
        if (response.isSuccessful || response.code() == HTTP_NOT_FOUND) {
            changes.incrementAndGet()
            dao.deleteReading(id)
            return DeleteResult.Done
        }
        return DeleteResult.NotAllowed(response.apiError().message ?: DELETE_REFUSED)
    }

    override suspend fun clear(keepUnsent: Boolean) {
        signOuts.incrementAndGet()
        if (keepUnsent) dao.clearExceptPending((clock.instant() - KEEP_UNSENT).toEpochMilli()) else dao.clearAll()
    }

    private companion object {
        /** The backend refuses typed readings that are older. */
        val KEEP_UNSENT: Duration = Duration.ofDays(7)

        /** Signed out meanwhile (the session renews or ends), or asked to wait. */
        val KEEP_FOR_LATER = setOf(401, 408, 429)
        const val HTTP_NOT_FOUND = 404
        const val HTTP_SERVER = 500
        const val FETCH_TRIES = 2
        val PATIENCE_MS = Duration.ofSeconds(8).toMillis()
        const val GENERIC_REFUSAL = "This reading could not be saved."
        const val DELETE_REFUSED = "This reading could not be deleted. Try again later."
    }
}
