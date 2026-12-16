package com.pattacare.patient.core.data.checkin

import com.pattacare.patient.core.database.CheckInDao
import com.pattacare.patient.core.network.PhotoApi
import com.pattacare.patient.core.network.apiError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SendPhotoResult {
    data object Received : SendPhotoResult

    /** Trying again may help. The photo stays on the phone until midnight. */
    data object NotSent : SendPhotoResult

    /** Trying again never helps; the photo is deleted. [message] is the backend's own. */
    data class Refused(val message: String?) : SendPhotoResult

    /** There is nothing to send any more: midnight passed, or the patient signed out. */
    data object Gone : SendPhotoResult
}

/** The wound photo of today's check-in, and whether the patient wants to share one at all. */
interface WoundPhotos {
    val sharing: Flow<PhotoSharing>

    suspend fun agree()

    /** From Profile. Off also deletes a photo that was not sent yet. */
    suspend fun setSharing(on: Boolean)

    suspend fun photo(): ByteArray?

    /** Keeps the photo on this phone until it is sent, or until the hospital's midnight. */
    suspend fun keep(jpeg: ByteArray)

    /** The patient skips the photo, or goes on without it. */
    suspend fun delete()

    /** Sends the photo of a check-in whose answers were received. [onProgress]: from 0 to 1. */
    suspend fun send(onProgress: (Float) -> Unit = {}): SendPhotoResult

    /** For the clean-up after midnight. */
    suspend fun deleteOld()

    suspend fun untilMidnight(): Duration

    /** Sign-out: the next patient on this phone is asked again. */
    suspend fun forget()
}

@Singleton
class DefaultWoundPhotos
@Inject
constructor(
    private val api: PhotoApi,
    private val dao: CheckInDao,
    private val file: PhotoFile,
    private val store: PhotoSharingStore,
    private val day: HospitalDay,
    private val clock: Clock,
) : WoundPhotos {
    /** One change at a time. Never held while sending. */
    private val changes = Mutex()

    override val sharing: Flow<PhotoSharing> = store.sharing

    override suspend fun agree() = store.save(PhotoSharing(clock.instant(), on = true))

    override suspend fun setSharing(on: Boolean) {
        if (on) {
            agree()
        } else {
            store.save(store.sharing.first().copy(on = false))
            delete()
        }
    }

    override suspend fun photo(): ByteArray? = file.read()

    override suspend fun keep(jpeg: ByteArray) = changes.withLock { file.save(jpeg) }

    override suspend fun delete() = changes.withLock {
        file.delete()
        dao.photoNoLongerWaits()
    }

    override suspend fun send(onProgress: (Float) -> Unit): SendPhotoResult {
        val waiting = dao.saved().first()?.takeIf { it.photoWaiting && it.epochDay == day.today().toEpochDay() }
        val photo = file.read()
        val agreedAt = store.sharing.first().takeIf { it.agreed }?.agreedAt
        if (waiting == null || photo == null || agreedAt == null) {
            delete()
            return SendPhotoResult.Gone
        }
        val response =
            try {
                api.send(
                    waiting.submissionId,
                    agreedAt.truncatedTo(ChronoUnit.SECONDS).toString(),
                    PhotoBody(photo, onProgress),
                )
            } catch (_: IOException) {
                return SendPhotoResult.NotSent
            }
        // Signed out, or deleted, while it was on its way.
        if (dao.saved().first()?.submissionId != waiting.submissionId) return SendPhotoResult.Gone
        if (response.isSuccessful && response.body()?.status == "received") {
            delete()
            return SendPhotoResult.Received
        }
        val error = response.apiError()
        return if (response.code() in FOR_GOOD && error.code in REFUSALS) {
            delete()
            SendPhotoResult.Refused(error.message)
        } else {
            SendPhotoResult.NotSent
        }
    }

    override suspend fun deleteOld() = changes.withLock {
        val saved = dao.saved().first()
        if (saved == null || saved.epochDay != day.today().toEpochDay()) file.delete()
    }

    override suspend fun untilMidnight(): Duration = day.untilMidnight()

    override suspend fun forget() = changes.withLock {
        file.delete()
        store.save(PhotoSharing())
    }

    private companion object {
        val FOR_GOOD = 400..499
        val REFUSALS = setOf("invalid_photo", "photo_too_large", "too_many_photos")
    }
}

/** Tells how much was sent. It can be sent again when the sign-in had to be renewed meanwhile. */
private class PhotoBody(private val jpeg: ByteArray, private val onProgress: (Float) -> Unit) : RequestBody() {
    override fun contentType() = "image/jpeg".toMediaType()

    override fun contentLength() = jpeg.size.toLong()

    override fun writeTo(sink: BufferedSink) {
        var sent = 0
        while (sent < jpeg.size) {
            val part = minOf(PART, jpeg.size - sent)
            sink.write(jpeg, sent, part)
            // Really on its way, not only in the phone's memory.
            sink.flush()
            sent += part
            onProgress(sent.toFloat() / jpeg.size)
        }
    }

    private companion object {
        const val PART = 16 * 1024
    }
}
