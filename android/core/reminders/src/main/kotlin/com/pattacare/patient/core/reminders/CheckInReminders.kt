package com.pattacare.patient.core.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.medicines.DEFAULT_ZONE
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.reminders.CheckInReminderPlanner.Handled
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** The patient's choice in Profile. */
data class CheckInReminder(val on: Boolean = true, val time: LocalTime = CheckInReminderPlanner.DEFAULT_TIME)

/** What the screens need to know and do about the check-in reminder. */
interface CheckInReminderSettings {
    val choice: StateFlow<CheckInReminder>

    fun canNotify(): Boolean

    suspend fun setOn(on: Boolean)

    suspend fun setTime(time: LocalTime)

    /** "Remind you tomorrow?" was answered once (either way), so it is not asked again. */
    fun asked(): Boolean

    fun markAsked()
}

/**
 * The daily check-in reminder. The phone's alarm rings at the chosen time, and again at 18:00.
 * Only then the app asks the backend whether a check-in is waiting, and reminds or stays quiet.
 *
 * Runs only between [follow] and [stopAll], so nobody is reminded while signed out.
 */
@Singleton
class CheckInReminders
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val checkIns: CheckInRepository,
    private val medicines: MedicineRepository,
    private val reminders: Reminders,
    private val clock: Clock,
) : CheckInReminderSettings {
    private val lock = Mutex()
    private val notifications = NotificationManagerCompat.from(context)

    /** Removed at sign-out: the next patient on this phone starts with the usual reminder. */
    private val prefs = context.getSharedPreferences("checkin_reminder", Context.MODE_PRIVATE)

    /** Not about the patient, so it stays after sign-out: the question is not asked twice. */
    private val questions = context.getSharedPreferences("reminder_questions", Context.MODE_PRIVATE)

    private val _choice = MutableStateFlow(prefs.choice())
    override val choice: StateFlow<CheckInReminder> = _choice.asStateFlow()

    /** Since when reminders are on, or null while signed out. */
    private val since: Instant?
        get() = if (SINCE in prefs) Instant.ofEpochMilli(prefs.getLong(SINCE, 0)) else null

    /** Runs until sign-out: sets the alarm, and follows the check-in on this phone. */
    suspend fun follow() {
        if (since == null) startFromNow()
        update()
        checkIns.onPhone.collect { today ->
            if (today is CheckInToday.Ready || today is CheckInToday.Done) rememberCheckIn()
            if (today is CheckInToday.Done) notifications.cancel(ID)
        }
    }

    /** Shows the reminder if its time has come, and sets the next alarm. */
    suspend fun update() = lock.withLock {
        val from = since
        if (from == null || !choice.value.on) {
            quiet()
            return@withLock
        }
        val zone = zone()
        val now = clock.instant()
        val slots = CheckInReminderPlanner.slots(choice.value.time, zone, now)
        val handled = handled()
        // Before asking the backend: whatever happens there, the next reminder is planned.
        setAlarm(CheckInReminderPlanner.next(slots, now, handled))
        // Signed out at this very moment.
        if (since == null) {
            quiet()
            return@withLock
        }
        val due = CheckInReminderPlanner.due(slots, now, from, handled) ?: return@withLock

        val today = if (canNotify()) withTimeoutOrNull(PATIENCE) { checkIns.today() } else null
        // Signed out or turned off meanwhile.
        if (since == null || !choice.value.on) return@withLock
        if (today is CheckInToday.Ready || today is CheckInToday.Done) rememberCheckIn()
        val kind = CheckInReminderPlanner.kind(today, due, lastCheckIn())
        if (kind == null) {
            notifications.cancel(ID)
        } else if (canNotify()) {
            show(kind, due, zone)
        }
        prefs.edit { putLong(HANDLED_DAY, due.day.toEpochDay()).putBoolean(HANDLED_SECOND, due.second) }
    }

    /** Sign-out: no alarm, no reminder on screen, nothing remembered. */
    fun stopAll() {
        prefs.edit { clear() }
        _choice.value = CheckInReminder()
        quiet()
    }

    override fun canNotify(): Boolean = reminders.canNotify() &&
        notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    override suspend fun setOn(on: Boolean) = change(choice.value.copy(on = on))

    override suspend fun setTime(time: LocalTime) = change(choice.value.copy(time = time))

    override fun asked() = questions.getBoolean(ASKED, false)

    override fun markAsked() = questions.edit { putBoolean(ASKED, true) }

    private suspend fun change(new: CheckInReminder) {
        if (since == null) return
        _choice.value = new
        prefs.edit { putBoolean(ON, new.on).putInt(TIME, new.time.toSecondOfDay()) }
        startFromNow()
        update()
    }

    /** A time that is already over today brings no reminder now, while the patient is in the app. */
    private fun startFromNow() = prefs.edit { putLong(SINCE, clock.millis()) }

    private suspend fun zone(): ZoneId = medicines.snapshot.first().zone ?: DEFAULT_ZONE

    private suspend fun rememberCheckIn() {
        val today = clock.instant().atZone(zone()).toLocalDate()
        if (since != null) prefs.edit { putLong(LAST, today.toEpochDay()) }
    }

    private fun lastCheckIn(): LocalDate? = if (LAST in prefs) LocalDate.ofEpochDay(prefs.getLong(LAST, 0)) else null

    private fun handled(): Handled? = if (HANDLED_DAY in prefs) {
        Handled(LocalDate.ofEpochDay(prefs.getLong(HANDLED_DAY, 0)), prefs.getBoolean(HANDLED_SECOND, false))
    } else {
        null
    }

    private fun quiet() {
        setAlarm(null)
        notifications.cancel(ID)
    }

    private fun setAlarm(at: Instant?) =
        context.setReminderAlarm(CheckInAlarmReceiver::class.java, at?.toEpochMilli(), reminders.canRemindOnTime())

    private fun show(kind: CheckInReminderKind, slot: CheckInSlot, zone: ZoneId) {
        val channel =
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.reminders_checkin_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.reminders_checkin_channel_description)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            }
        notifications.createNotificationChannel(channel)
        val (title, text, button) =
            when (kind) {
                CheckInReminderKind.READY ->
                    Triple(
                        R.string.reminders_checkin_ready_title,
                        R.string.reminders_checkin_ready_text,
                        R.string.reminders_checkin_start,
                    )

                CheckInReminderKind.WAITING ->
                    Triple(
                        R.string.reminders_checkin_waiting_title,
                        R.string.reminders_checkin_waiting_text,
                        R.string.reminders_checkin_start,
                    )

                CheckInReminderKind.CONTINUE ->
                    Triple(
                        R.string.reminders_checkin_continue_title,
                        R.string.reminders_checkin_continue_text,
                        R.string.reminders_checkin_continue,
                    )

                CheckInReminderKind.UNSURE ->
                    Triple(
                        R.string.reminders_checkin_unsure_title,
                        R.string.reminders_checkin_unsure_text,
                        R.string.reminders_checkin_open,
                    )
            }
        // What a locked phone shows: nothing about health.
        val locked =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(PattacareIcons.CheckCircle)
                .setContentTitle(context.getString(R.string.reminders_checkin_public_title))
                .setContentText(context.getString(R.string.reminders_checkin_public_text))
                .build()
        val words = context.getString(text)
        val open = context.openAppIntent(ID, Reminders.OPEN_CHECK_IN)
        val midnight = slot.day.plusDays(1).atStartOfDay(zone).toInstant()
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(PattacareIcons.CheckCircle)
                .setContentTitle(context.getString(title))
                .setContentText(words)
                .setStyle(NotificationCompat.BigTextStyle().bigText(words))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(locked)
                .setAutoCancel(true)
                // Tomorrow it would speak about the wrong day.
                .setTimeoutAfter(Duration.between(clock.instant(), midnight).toMillis())
                .setContentIntent(open)
                .addAction(0, context.getString(button), open)
                .build()
        try {
            notifications.notify(ID, notification)
        } catch (_: SecurityException) {
            // Notifications were turned off at this very moment; Profile says so.
        }
    }

    companion object {
        const val CHANNEL = "checkin_reminders"

        /** Negative, so it is never the ID of a medicine reminder. */
        const val ID = -1

        /** Android gives an alarm about 10 seconds; the rest is for showing the reminder. */
        private val PATIENCE = Duration.ofSeconds(6).toMillis()

        private const val ON = "on"
        private const val TIME = "time"
        private const val SINCE = "since"
        private const val HANDLED_DAY = "handled_day"
        private const val HANDLED_SECOND = "handled_second"
        private const val LAST = "last_checkin"
        private const val ASKED = "asked_checkin"

        private fun SharedPreferences.choice(): CheckInReminder {
            val usual = CheckInReminder()
            val time = getInt(TIME, usual.time.toSecondOfDay())
            return CheckInReminder(getBoolean(ON, usual.on), LocalTime.ofSecondOfDay(time.toLong()))
        }
    }
}
