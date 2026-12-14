package com.pattacare.patient

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.pattacare.patient.core.reminders.ReminderCoordinator
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class PattacareApplication :
    Application(),
    Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var reminders: ReminderCoordinator

    /** WorkManager is started here, with Hilt, instead of by its own start-up code (see the manifest). */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // Reminders run while signed in and stop at sign-out, even when no screen is open.
        reminders.start()
    }
}
