package com.pattacare.patient.core.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.pattacare.patient.core.data.medicines.DEFAULT_ZONE
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.model.DoseAnswer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sets the phone's alarm for the next reminder, and shows the reminders whose time has come.
 *
 * Only one alarm is set at a time: when it rings, the reminders due are shown and the next alarm
 * is set. This keeps working through answers given elsewhere, new prescriptions, restarts and
 * time changes, because every call works everything out again from what is saved on the phone.
 */
@Singleton
class Reminders
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val repository: MedicineRepository,
    private val clock: Clock,
) {
    private val lock = Mutex()
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = NotificationManagerCompat.from(context)
    private val shown = context.getSharedPreferences(SHOWN_FILE, Context.MODE_PRIVATE)

    /** Shows due reminders, removes ones no longer needed, and sets the next alarm. */
    suspend fun update() = lock.withLock {
        val snapshot = repository.snapshot.first()
        val zone = snapshot.zone ?: DEFAULT_ZONE
        val now = clock.instant()
        val plan = ReminderPlanner.plan(snapshot, zone, now)

        // Answered (here or elsewhere) or no longer planned: the notification goes away.
        val stillOpen = plan.map { it.dose.id }.toSet()
        val shownKeys = shown.getStringSet(SHOWN_KEYS, emptySet()).orEmpty()
        shownKeys.map { it.substringBeforeLast(':') }.toSet().filterNot { it in stillOpen }.forEach {
            notifications.cancel(notificationId(it))
        }

        val due = ReminderPlanner.dueNow(plan, now).filterNot { it.key in shownKeys }
        if (canNotify()) due.forEach { show(it, zone) }

        // Remember what was shown, only for reminders still planned, so the list stays small.
        val planned = plan.map { it.key }.toSet()
        val keep = (shownKeys + due.map { it.key }).filter { it in planned }.toSet()
        shown.edit { putStringSet(SHOWN_KEYS, keep) }

        setAlarm(ReminderPlanner.nextAlarm(plan, now)?.toEpochMilli())
    }

    /** Sign-out: no alarm, no reminder on screen, nothing remembered. */
    fun stopAll() {
        setAlarm(null)
        notifications.cancelAll()
        shown.edit { clear() }
    }

    fun canNotify(): Boolean = notifications.areNotificationsEnabled() &&
        (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            )

    /** Exact alarms need the patient's permission from Android 12 (off by default from 14). */
    fun canRemindOnTime(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    fun cancelReminder(doseId: String) = notifications.cancel(notificationId(doseId))

    private fun setAlarm(atMillis: Long?) {
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ReminderAlarmReceiver::class.java),
            IMMUTABLE,
        )
        alarms.cancel(intent)
        if (atMillis == null) return
        if (canRemindOnTime()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, intent)
        } else {
            // Android allows a window of at least 10 minutes without the permission.
            alarms.setWindow(AlarmManager.RTC_WAKEUP, atMillis, WINDOW.toMillis(), intent)
        }
    }

    private fun show(reminder: PlannedReminder, zone: java.time.ZoneId) {
        ensureChannel()
        val dose = reminder.dose
        val id = notificationId(dose.id)
        val time = TIME.format(dose.at.atZone(zone))
        val name = dose.medicine.name
        val title = context.getString(
            if (reminder.second) R.string.reminders_reminder_second_title else R.string.reminders_reminder_title,
            name,
        )
        val text =
            if (reminder.second) {
                context.getString(R.string.reminders_reminder_second_text)
            } else {
                context.getString(R.string.reminders_reminder_text, dose.medicine.dose ?: name, time)
            }
        // What a locked phone shows: no medicine name.
        val locked =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(PattacareIcons.Pill)
                .setContentTitle(context.getString(R.string.reminders_reminder_public_title))
                .setContentText(context.getString(R.string.reminders_reminder_public_text))
                .build()
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(PattacareIcons.Pill)
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(locked)
                .setWhen(reminder.at.toEpochMilli())
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(openApp(id))
                .addAction(
                    0,
                    context.getString(R.string.reminders_action_taken),
                    answerIntent(dose.id, DoseAnswer.TAKEN, id),
                )
                .addAction(
                    0,
                    context.getString(R.string.reminders_action_skip),
                    answerIntent(dose.id, DoseAnswer.SKIPPED, id),
                )
                .build()
        try {
            notifications.notify(id, notification)
        } catch (_: SecurityException) {
            // Notifications were turned off at this very moment; the screen shows a banner.
        }
    }

    private fun openApp(requestCode: Int): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.putExtra(
            EXTRA_OPEN,
            OPEN_MEDICINES,
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            requestCode,
            launch,
            IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun answerIntent(doseId: String, answer: DoseAnswer, notificationId: Int): PendingIntent {
        val intent =
            Intent(context, ReminderActionReceiver::class.java)
                .setAction(ACTION_ANSWER)
                .putExtra(EXTRA_DOSE, doseId)
                .putExtra(EXTRA_ANSWER, answer.name)
        // Different request codes, so Taken and Skip do not replace each other.
        val requestCode = notificationId * 2 + answer.ordinal
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun ensureChannel() {
        val channel =
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.reminders_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.reminders_channel_description)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL = "medicine_reminders"
        const val ACTION_ANSWER = "com.pattacare.patient.reminders.ANSWER"
        const val EXTRA_DOSE = "dose_id"
        const val EXTRA_ANSWER = "answer"

        /** Put on the app's start intent when a reminder is tapped. */
        const val EXTRA_OPEN = "open"
        const val OPEN_MEDICINES = "medicines"

        private const val SHOWN_FILE = "reminders_shown"
        private const val SHOWN_KEYS = "keys"
        private const val IMMUTABLE = PendingIntent.FLAG_IMMUTABLE
        private val WINDOW: Duration = Duration.ofMinutes(10)
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** One notification per dose: the second reminder replaces the first. */
        fun notificationId(doseId: String): Int = doseId.hashCode() and Int.MAX_VALUE shr 1
    }
}
