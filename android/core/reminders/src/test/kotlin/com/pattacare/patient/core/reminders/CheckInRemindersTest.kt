package com.pattacare.patient.core.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.SavedCheckIn
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInForm
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import java.time.LocalDate
import java.time.LocalTime

/** The clock starts on Tuesday 15 December 2026 at 09:00 in Kolkata. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CheckInRemindersTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val clock = TestClock(at("09:00"))
    private val medicines = FakeMedicineRepository(snapshot(), clock)
    private val checkIns = FakeCheckInRepository()
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifications = shadowOf(manager)
    private var reminders = create()

    /** A new one is the same as the app started again. */
    private fun create() = CheckInReminders(context, checkIns, medicines, Reminders(context, medicines, clock), clock)

    private fun at(time: String, day: Int = 15): Instant = Instant.parse("2026-12-${day}T$time:00+05:30")

    private fun ready(vararg answers: Pair<String, CheckInAnswer>) = CheckInToday.Ready(
        SavedCheckIn(LocalDate.of(2026, 12, 15), CheckInForm("c1", emptyList()), answers.toMap(), 6),
    )

    private fun title(): String? =
        notifications.allNotifications.singleOrNull()?.extras?.getString(Notification.EXTRA_TITLE)

    private fun nextAlarm(): Instant? = alarms.peekNextScheduledAlarm()?.let { Instant.ofEpochMilli(it.triggerAtTime) }

    private suspend fun ring(time: String, day: Int = 15) {
        clock.now = at(time, day)
        reminders.update()
    }

    private fun TestScope.signIn() =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { reminders.follow() }

    @Before
    fun allow() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        // The app's start screen, which is in another module.
        val start = ComponentName(context, "Start")
        val launcher = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        shadowOf(context.packageManager).run {
            addActivityIfNotPresent(start)
            addIntentFilterForActivity(start, launcher)
        }
    }

    @Test
    fun `reminds at 10, again at 18, and then tomorrow`() = runTest {
        checkIns.atHospital = ready()
        signIn()
        assertEquals(at("10:00"), nextAlarm())
        assertEquals(0, checkIns.asked)

        ring("10:00")
        assertEquals("Your check‑in for today is ready", title())
        assertEquals(at("18:00"), nextAlarm())

        ring("18:00")
        assertEquals("Your check‑in is still waiting", title())
        assertEquals(at("10:00", 16), nextAlarm())
    }

    @Test
    fun `a locked phone shows nothing about health, and the reminder ends at midnight`() = runTest {
        checkIns.atHospital = ready()
        signIn()
        ring("10:00")

        val shown = notifications.allNotifications.single()
        assertEquals(Notification.VISIBILITY_PRIVATE, shown.visibility)
        assertEquals("You have a reminder", shown.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Unlock to see it", shown.publicVersion.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(14 * 3_600_000L, shown.timeoutAfter)
        assertEquals("Start check‑in", shown.actions.single().title.toString())
        val opens = shadowOf(shown.contentIntent).savedIntent
        assertEquals(Reminders.OPEN_CHECK_IN, opens.getStringExtra(Reminders.EXTRA_OPEN))
    }

    @Test
    fun `answers that were not sent are named`() = runTest {
        checkIns.atHospital = ready("PAIN" to CheckInAnswer.Pain(4))
        signIn()
        ring("18:00")

        assertEquals("Your check‑in is not sent yet", title())
    }

    @Test
    fun `no reminder when it is done, not planned, or not in the app`() = runTest {
        signIn()
        val quiet = listOf(CheckInToday.Done(6), CheckInToday.None(null), CheckInToday.CannotShow(null))
        quiet.forEachIndexed { index, today ->
            checkIns.atHospital = today
            ring("10:00", 15 + index)
            assertEquals("$today", null, title())
        }
        assertEquals(quiet.size, checkIns.asked)
    }

    @Test
    fun `without internet it reminds only when there was a check-in the day before`() = runTest {
        signIn()
        ring("10:00")
        assertNull(title())

        checkIns.onPhone.value = CheckInToday.Done(6)
        ring("10:00", 16)
        assertEquals("Time for your daily check‑in", title())
        manager.cancelAll()

        ring("10:00", 17)
        assertNull(title())
    }

    @Test
    fun `a very slow answer counts as no internet`() = runTest {
        signIn()
        checkIns.onPhone.value = CheckInToday.Done(5)
        checkIns.slow = true
        ring("10:00", 16)

        assertEquals("Time for your daily check‑in", title())
        assertTrue("${testScheduler.currentTime}", testScheduler.currentTime <= 6_000)
    }

    @Test
    fun `shown once, also when the app starts again`() = runTest {
        checkIns.atHospital = ready()
        signIn()
        ring("10:00")
        manager.cancelAll()

        reminders.update()
        reminders = create()
        ring("11:00")

        assertNull(title())
        assertEquals(1, checkIns.asked)
        assertEquals(at("18:00"), nextAlarm())
    }

    @Test
    fun `a phone that was off reminds late, but not at night`() = runTest {
        checkIns.atHospital = ready()
        signIn()
        ring("13:30")
        assertEquals("Your check‑in for today is ready", title())
        manager.cancelAll()

        ring("22:00")
        assertNull(title())
        assertEquals(1, checkIns.asked)
    }

    @Test
    fun `sending the check-in removes the reminder`() = runTest {
        checkIns.atHospital = ready()
        signIn()
        ring("10:00")
        checkIns.onPhone.value = CheckInToday.Done(6)

        assertNull(title())
    }

    @Test
    fun `signing in, turning on or changing the time brings no reminder for a time that is over`() = runTest {
        checkIns.atHospital = ready()
        clock.now = at("11:00")
        signIn()
        assertNull(title())

        reminders.setTime(LocalTime.of(8, 0))
        assertNull(title())
        reminders.setOn(false)
        assertNull(nextAlarm())
        clock.now = at("19:00")
        reminders.setOn(true)
        assertNull(title())
        assertEquals(at("08:00", 16), nextAlarm())
        assertEquals(0, checkIns.asked)
    }

    @Test
    fun `turned off means no alarm, no reminder and no question to the backend`() = runTest {
        checkIns.atHospital = ready()
        signIn()
        ring("10:00")
        reminders.setOn(false)

        assertNull(title())
        assertNull(nextAlarm())
        ring("18:00")
        assertNull(title())
        assertEquals(1, checkIns.asked)
    }

    @Test
    fun `the choice is kept when the app starts again, and removed at sign-out`() = runTest {
        signIn()
        reminders.setTime(LocalTime.of(8, 0))
        assertEquals(CheckInReminder(true, LocalTime.of(8, 0)), create().choice.value)

        reminders.stopAll()
        assertEquals(CheckInReminder(), reminders.choice.value)
        assertEquals(CheckInReminder(), create().choice.value)
        assertNull(nextAlarm())
        // For example after a restart of the phone, while signed out.
        ring("10:00", 16)
        assertNull(nextAlarm())
        assertEquals(0, checkIns.asked)
    }

    @Test
    fun `without permission nothing is shown, and the backend is not asked`() = runTest {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        checkIns.atHospital = ready()
        signIn()
        ring("10:00")

        assertFalse(reminders.canNotify())
        assertNull(title())
        assertEquals(0, checkIns.asked)
        assertEquals(at("18:00"), nextAlarm())
    }

    @Test
    fun `turning off only this kind of notification counts as blocked`() = runTest {
        checkIns.atHospital = ready()
        signIn()
        ring("10:00")
        manager.getNotificationChannel(CheckInReminders.CHANNEL).importance = NotificationManager.IMPORTANCE_NONE

        assertFalse(reminders.canNotify())
    }

    @Test
    fun `the question is asked once, also after sign-out`() {
        assertFalse(reminders.asked())
        reminders.markAsked()
        reminders.stopAll()

        assertTrue(create().asked())
    }
}
