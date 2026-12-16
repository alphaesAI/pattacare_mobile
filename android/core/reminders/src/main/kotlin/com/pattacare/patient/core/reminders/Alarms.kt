package com.pattacare.patient.core.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.Duration

/** Android allows a window of at least 10 minutes without the permission for exact alarms. */
private val WINDOW: Duration = Duration.ofMinutes(10)

/** Sets the one alarm of [receiver], or removes it when [atMillis] is null. */
internal fun Context.setReminderAlarm(receiver: Class<out BroadcastReceiver>, atMillis: Long?, exact: Boolean) {
    val alarms = getSystemService(AlarmManager::class.java)
    val intent = PendingIntent.getBroadcast(this, 0, Intent(this, receiver), PendingIntent.FLAG_IMMUTABLE)
    alarms.cancel(intent)
    when {
        atMillis == null -> Unit
        exact -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, intent)
        else -> alarms.setWindow(AlarmManager.RTC_WAKEUP, atMillis, WINDOW.toMillis(), intent)
    }
}

/** Opens the app at [open], one of the `OPEN_` values of [Reminders]. */
internal fun Context.openAppIntent(requestCode: Int, open: String): PendingIntent? {
    val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
    launch.putExtra(Reminders.EXTRA_OPEN, open)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    return PendingIntent.getActivity(
        this,
        requestCode,
        launch,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
