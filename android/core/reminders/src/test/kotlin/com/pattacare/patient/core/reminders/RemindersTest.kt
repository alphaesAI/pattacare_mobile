package com.pattacare.patient.core.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.model.DoseAnswer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RemindersTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val clock = TestClock(Instant.parse("2026-12-13T12:00:00+05:30"))
    private val repository =
        FakeMedicineRepository(snapshot(medicine("mr-1", "Amoxicillin 500 mg", "13:00", "20:00")), clock)
    private val reminders = Reminders(context, repository, clock)
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))

    @Before
    fun allow() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private fun nextAlarm(): Long? = alarms.peekNextScheduledAlarm()?.triggerAtTime

    @Test
    fun `an exact alarm is set for the next dose`() = runTest {
        reminders.update()

        assertEquals(Instant.parse("2026-12-13T13:00:00+05:30").toEpochMilli(), nextAlarm())
        assertTrue(alarms.peekNextScheduledAlarm()!!.allowWhileIdle)
        assertTrue(notifications.allNotifications.isEmpty())
    }

    @Test
    fun `without the exact-alarm permission a 10-minute window is used`() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        reminders.update()

        val alarm = alarms.peekNextScheduledAlarm()!!
        assertEquals(Instant.parse("2026-12-13T13:00:00+05:30").toEpochMilli(), alarm.triggerAtTime)
        assertEquals(10 * 60 * 1000L, alarm.windowLengthMs)
    }

    @Test
    fun `at the dose time the reminder shows, with Taken and Skip, and hides the name when locked`() = runTest {
        clock.now = Instant.parse("2026-12-13T13:00:00+05:30")

        reminders.update()

        val shown = notifications.allNotifications.single()
        assertEquals("Time for Amoxicillin 500 mg", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(listOf("Taken", "Skip"), shown.actions.map { it.title.toString() })
        assertEquals(Notification.VISIBILITY_PRIVATE, shown.visibility)
        assertEquals("Time for your medicine", shown.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Instant.parse("2026-12-13T13:30:00+05:30").toEpochMilli(), nextAlarm())
    }

    @Test
    fun `a reminder is shown once, even when reminders are updated again`() = runTest {
        clock.now = Instant.parse("2026-12-13T13:00:00+05:30")
        reminders.update()
        context.getSystemService(NotificationManager::class.java).cancelAll()

        reminders.update()

        assertTrue(notifications.allNotifications.isEmpty())
    }

    @Test
    fun `the second reminder replaces the first when the dose is still not answered`() = runTest {
        clock.now = Instant.parse("2026-12-13T13:00:00+05:30")
        reminders.update()
        clock.now = Instant.parse("2026-12-13T13:30:00+05:30")

        reminders.update()

        val shown = notifications.allNotifications.single()
        assertEquals("Reminder: Amoxicillin 500 mg", shown.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun `answering removes the reminder and no second one comes`() = runTest {
        clock.now = Instant.parse("2026-12-13T13:00:00+05:30")
        reminders.update()

        repository.answer("mr-1_202612130730", DoseAnswer.TAKEN, null)
        reminders.update()

        assertTrue(notifications.allNotifications.isEmpty())
        assertEquals(Instant.parse("2026-12-13T20:00:00+05:30").toEpochMilli(), nextAlarm())
    }

    @Test
    fun `no notification without permission, but the alarm is still kept`() = runTest {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        clock.now = Instant.parse("2026-12-13T13:00:00+05:30")

        reminders.update()

        assertFalse(reminders.canNotify())
        assertTrue(notifications.allNotifications.isEmpty())
        assertEquals(Instant.parse("2026-12-13T13:30:00+05:30").toEpochMilli(), nextAlarm())
    }

    @Test
    fun `stopping removes the alarm and every reminder`() = runTest {
        clock.now = Instant.parse("2026-12-13T13:00:00+05:30")
        reminders.update()

        reminders.stopAll()

        assertNull(alarms.peekNextScheduledAlarm())
        assertTrue(notifications.allNotifications.isEmpty())
    }
}
