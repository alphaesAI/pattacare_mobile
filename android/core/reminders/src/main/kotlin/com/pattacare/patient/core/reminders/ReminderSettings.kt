package com.pattacare.patient.core.reminders

import android.content.Context
import androidx.core.content.edit
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/** What the Medicines screen needs to know and do about reminders. */
interface ReminderSettings {
    fun canNotify(): Boolean

    fun canRemindOnTime(): Boolean

    /** The patient answered "Turn on reminders" once (either way), so the card is not shown again. */
    fun askedForReminders(): Boolean

    fun markAskedForReminders()

    fun askedForExactTimes(): Boolean

    fun markAskedForExactTimes()

    /** After a permission changed: shows due reminders and sets the alarm again. */
    suspend fun update()
}

@Singleton
class DefaultReminderSettings
@Inject
constructor(
    @ApplicationContext context: Context,
    private val reminders: Reminders,
) : ReminderSettings {
    // Not about the patient, so it stays after sign-out: the questions are not asked twice.
    private val prefs = context.getSharedPreferences("reminder_questions", Context.MODE_PRIVATE)

    override fun canNotify() = reminders.canNotify()

    override fun canRemindOnTime() = reminders.canRemindOnTime()

    override fun askedForReminders() = prefs.getBoolean(ASKED_REMINDERS, false)

    override fun markAskedForReminders() = prefs.edit { putBoolean(ASKED_REMINDERS, true) }

    override fun askedForExactTimes() = prefs.getBoolean(ASKED_EXACT, false)

    override fun markAskedForExactTimes() = prefs.edit { putBoolean(ASKED_EXACT, true) }

    override suspend fun update() = reminders.update()

    private companion object {
        const val ASKED_REMINDERS = "asked_reminders"
        const val ASKED_EXACT = "asked_exact"
    }
}

@Module
@InstallIn(SingletonComponent::class)
interface ReminderModule {
    @Binds
    fun reminderSettings(settings: DefaultReminderSettings): ReminderSettings

    @Binds
    fun checkInReminderSettings(reminders: CheckInReminders): CheckInReminderSettings
}
