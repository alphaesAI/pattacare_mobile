package com.pattacare.patient.core.reminders

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pattacare.patient.core.data.checkin.WoundPhotos
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.session.PhoneData
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.SessionState
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

/** Work that must happen even when the app is closed. WorkManager waits for internet. */
@Singleton
class BackgroundWork
@Inject
constructor(@ApplicationContext private val context: Context) {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Sends answers saved without internet, as soon as there is internet. */
    fun sendAnswersSoon() {
        val request =
            OneTimeWorkRequestBuilder<SendAnswersWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(SEND, ExistingWorkPolicy.KEEP, request)
    }

    /** Sends readings saved without internet, as soon as there is internet. */
    fun sendReadingsSoon() {
        val request =
            OneTimeWorkRequestBuilder<SendReadingsWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(SEND_READINGS, ExistingWorkPolicy.KEEP, request)
    }

    /** Fetches the medicine list once a day, so new prescriptions get reminders. */
    fun refreshDaily() {
        val request = PeriodicWorkRequestBuilder<RefreshMedicinesWorker>(
            Duration.ofHours(24),
        ).setConstraints(online).build()
        WorkManager.getInstance(
            context,
        ).enqueueUniquePeriodicWork(REFRESH, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Signed out with things not sent yet: they do not stay longer than they can be sent. */
    fun removeOldUnsentDaily() {
        val request = PeriodicWorkRequestBuilder<RemoveOldUnsentWorker>(Duration.ofHours(24)).build()
        WorkManager.getInstance(
            context,
        ).enqueueUniquePeriodicWork(REMOVE_OLD, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun stopRemovingOldUnsent() {
        WorkManager.getInstance(context).cancelUniqueWork(REMOVE_OLD)
    }

    /**
     * A wound photo stays on the phone at most until the hospital's midnight, also when the app is
     * not opened again. Not stopped at sign-out, because a photo may then still be waiting.
     */
    fun deleteOldPhotosDaily(untilMidnight: Duration) {
        val request =
            PeriodicWorkRequestBuilder<DeleteOldPhotoWorker>(Duration.ofHours(24))
                .setInitialDelay(untilMidnight.plusMinutes(1))
                .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(OLD_PHOTOS, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
    }

    fun stopAll() {
        WorkManager.getInstance(context).run {
            cancelUniqueWork(SEND)
            cancelUniqueWork(SEND_READINGS)
            cancelUniqueWork(REFRESH)
            cancelUniqueWork(REMOVE_OLD)
        }
    }

    private companion object {
        const val SEND = "send_medicine_answers"
        const val SEND_READINGS = "send_readings"
        const val REFRESH = "refresh_medicines"
        const val REMOVE_OLD = "remove_old_unsent"
        const val OLD_PHOTOS = "delete_old_photos"
    }
}

@HiltWorker
class SendAnswersWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: MedicineRepository,
    private val reminders: Reminders,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val allSent = repository.sendWaiting()
        reminders.update()
        return if (allSent) Result.success() else Result.retry()
    }
}

@HiltWorker
class SendReadingsWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: ReadingRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (repository.sendWaiting()) Result.success() else Result.retry()
}

@HiltWorker
class RefreshMedicinesWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: MedicineRepository,
    private val reminders: Reminders,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val result = repository.refresh()
        reminders.update()
        return if (result == RefreshResult.DONE) Result.success() else Result.retry()
    }
}

@HiltWorker
class RemoveOldUnsentWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val session: SessionRepository,
    private val phoneData: PhoneData,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val state = session.state.first { it !is SessionState.Loading }
        if (state is SessionState.SignedOut) phoneData.keepOnlyUnsent()
        return Result.success()
    }
}

@HiltWorker
class DeleteOldPhotoWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val photos: WoundPhotos,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        photos.deleteOld()
        return Result.success()
    }
}
