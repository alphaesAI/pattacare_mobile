package com.pattacare.patient.core.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.session.ApplicationScope
import com.pattacare.patient.core.model.DoseAnswer
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ReminderEntryPoint {
    fun reminders(): Reminders

    fun checkInReminders(): CheckInReminders

    fun repository(): MedicineRepository

    fun work(): BackgroundWork

    @ApplicationScope
    fun scope(): CoroutineScope
}

private fun Context.entryPoint() =
    EntryPointAccessors.fromApplication(applicationContext, ReminderEntryPoint::class.java)

/** Runs [block] in the background while Android keeps the receiver alive. */
private fun BroadcastReceiver.inBackground(context: Context, block: suspend (ReminderEntryPoint) -> Unit) {
    val result = goAsync()
    val entryPoint = context.entryPoint()
    entryPoint.scope().launch {
        try {
            block(entryPoint)
        } finally {
            result.finish()
        }
    }
}

/** The alarm rang: show the reminders due and set the next alarm. */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = inBackground(context) { it.reminders().update() }
}

/** The alarm of the check-in reminder rang. */
class CheckInAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = inBackground(context) { it.checkInReminders().update() }
}

/** Taken or Skip on a reminder. Saved on the phone first, so it works without internet. */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Reminders.ACTION_ANSWER) return
        val doseId = intent.getStringExtra(Reminders.EXTRA_DOSE) ?: return
        val answer =
            intent.getStringExtra(Reminders.EXTRA_ANSWER)?.let { runCatching { DoseAnswer.valueOf(it) }.getOrNull() }
                ?: return
        inBackground(context) {
            it.reminders().cancelReminder(doseId)
            // Skipping from a reminder gives no reason; the patient can add one in the app.
            it.repository().answer(doseId, answer, null)
            it.work().sendAnswersSoon()
            it.reminders().update()
        }
    }
}

/** After a restart, an app update, a time or time-zone change, or a permission change. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Only the system events this receiver is for, whatever else might arrive.
        if (intent.action !in EVENTS) return
        inBackground(context) {
            it.reminders().update()
            it.checkInReminders().update()
        }
    }

    private companion object {
        val EVENTS =
            setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                // AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED, from Android 12.
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            )
    }
}
