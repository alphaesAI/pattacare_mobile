package com.pattacare.patient.feature.checkin

import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.SendCheckInResult
import com.pattacare.patient.core.data.checkin.SendPhotoResult
import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.reminders.CheckInReminder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class CheckInViewModelTest {
    private val repository = FakeRepository()
    private val medicines = FakeMedicines()
    private val session = FakeSession()
    private val reminders = FakeReminders()
    private val photos = FakeWoundPhotos()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun viewModel() =
        CheckInViewModel(repository, medicines, session, Clock.fixed(NOW, ZoneOffset.UTC), reminders, photos).also {
            it.refresh()
        }

    private val CheckInViewModel.now get() = state.value

    private fun CheckInViewModel.answerAndNext(answer: CheckInAnswer) {
        answer(answer)
        next()
    }

    private val all =
        listOf(
            CheckInAnswer.Pain(4),
            CheckInAnswer.YesNo(false),
            CheckInAnswer.NotSure,
            CheckInAnswer.Choice("bilious"),
            CheckInAnswer.Amount(BigDecimal("37.2"), "Cel"),
            CheckInAnswer.Amount(BigDecimal("72"), "/min"),
            CheckInAnswer.Words(""),
        )

    /** Every question answered, on the list of answers. */
    private fun atReview(): CheckInViewModel {
        val vm = viewModel()
        vm.start()
        all.forEach { vm.answerAndNext(it) }
        vm.next()
        assertEquals(CheckInPage.Review, vm.now.page)
        return vm
    }

    @Test
    fun `goes through all questions to the list of answers`() = runTest {
        val vm = atReview()

        assertEquals("Asha", vm.now.firstName)
        assertEquals(all, STEPS.filterIsInstance<CheckInStep.Question>().map { vm.now.answers[it.id] })
        assertEquals(all, repository.answers.map { it.second })
    }

    @Test
    fun `Start on the Today tab opens the first question, also before this tab was opened`() = runTest {
        val vm = CheckInViewModel(repository, medicines, session, Clock.fixed(NOW, ZoneOffset.UTC), reminders, photos)
        vm.startNow()

        assertEquals(CheckInPage.Step(0), vm.now.page)
        assertTrue(CheckInStep.Medicines in vm.now.steps)
    }

    @Test
    fun `Continue on the Today tab goes on where the patient stopped`() = runTest {
        val vm = viewModel()
        vm.start()
        vm.answerAndNext(CheckInAnswer.Pain(4))
        vm.back()
        vm.back()
        assertEquals(CheckInPage.Home, vm.now.page)
        vm.startNow()

        assertEquals(CheckInPage.Step(1), vm.now.page)
    }

    @Test
    fun `Start on the Today tab stays at the beginning when there is no check-in any more`() = runTest {
        repository.today = CheckInToday.NoInternet
        val vm = viewModel()
        vm.startNow()

        assertEquals(CheckInPage.Home, vm.now.page)
        assertEquals(CheckInToday.NoInternet, vm.now.today)
    }

    @Test
    fun `asks about the reminder once, only when the phone does not allow it yet`() = runTest {
        reminders.notify = true
        atReview().run {
            send()
            assertEquals(ReminderQuestion.NONE, now.reminder)
        }

        reminders.notify = false
        reminders.choice.value = CheckInReminder(on = false)
        atReview().run {
            send()
            assertEquals(ReminderQuestion.NONE, now.reminder)
        }

        reminders.choice.value = CheckInReminder()
        atReview().run {
            send()
            assertEquals(ReminderQuestion.ASK, now.reminder)
            remind(yes = false)
            assertEquals(ReminderQuestion.OFF, now.reminder)
        }
        assertFalse(reminders.choice.value.on)

        reminders.choice.value = CheckInReminder()
        atReview().run {
            send()
            assertEquals(ReminderQuestion.NONE, now.reminder)
        }
    }

    @Test
    fun `yes turns the reminder on, or says that the phone does not allow it`() = runTest {
        val vm = atReview()
        vm.send()
        vm.remind(yes = true)
        assertEquals(ReminderQuestion.BLOCKED, vm.now.reminder)

        reminders.notify = true
        vm.remind(yes = true)
        assertEquals(ReminderQuestion.ON, vm.now.reminder)
        assertTrue(reminders.choice.value.on)
    }

    @Test
    fun `no question is passed without an answer`() = runTest {
        val vm = viewModel()
        vm.start()
        vm.next()

        assertEquals(CheckInPage.Step(0), vm.now.page)
        assertTrue(vm.now.answerNeeded)
        vm.answer(CheckInAnswer.Pain(0))
        assertFalse(vm.now.answerNeeded)
        // An answer of another question is never saved here.
        vm.next(CheckInAnswer.NotSure)
        assertEquals(CheckInPage.Step(0), vm.now.page)
        vm.next()
        assertEquals(CheckInPage.Step(1), vm.now.page)
    }

    @Test
    fun `continues with the first question without an answer`() = runTest {
        repository.today =
            CheckInToday.Ready(checkIn(answers = mapOf("PAIN" to all[0], "FEVER" to all[1], "DRAIN" to all[3])))
        val vm = viewModel()
        vm.start()

        assertEquals(CheckInPage.Step(2), vm.now.page)
        vm.back()
        assertEquals(CheckInPage.Step(1), vm.now.page)
    }

    @Test
    fun `changing one answer goes back to the list`() = runTest {
        val vm = atReview()
        vm.change(0)
        vm.answer(CheckInAnswer.Pain(8))
        vm.next()

        assertEquals(CheckInPage.Review, vm.now.page)
        assertEquals(CheckInAnswer.Pain(8), vm.now.answers["PAIN"])
        vm.back()
        assertEquals(CheckInPage.Step(STEPS.lastIndex), vm.now.page)
    }

    @Test
    fun `only doses whose time has come are asked, and saved when going on`() = runTest {
        val vm = atReview()
        // 08:00 and 13:00, not 20:00.
        assertEquals(2, vm.now.doses.size)
        assertTrue(medicines.saved.isEmpty())
        val (morning, noon) = vm.now.doses.map { it.id }

        vm.change(STEPS.lastIndex)
        vm.chooseDose(morning, DoseChoice.SKIPPED)
        vm.chooseDose(morning, DoseChoice.TAKEN)
        vm.chooseDose(noon, DoseChoice.NO_STOCK)
        assertTrue(medicines.saved.isEmpty())
        vm.next()

        assertEquals(
            listOf(Triple(morning, DoseAnswer.TAKEN, null), Triple(noon, DoseAnswer.SKIPPED, SkipReason.RAN_OUT)),
            medicines.saved,
        )
        assertEquals(listOf(DoseChoice.TAKEN, DoseChoice.NO_STOCK), vm.now.doses.map { it.choice })
        // Nothing changed: nothing is saved again.
        vm.change(STEPS.lastIndex)
        vm.chooseDose(morning, DoseChoice.TAKEN)
        vm.next()
        assertEquals(2, medicines.saved.size)
    }

    @Test
    fun `a dose the hospital already has is not changed here`() = runTest {
        val vm = atReview()
        val morning = vm.now.doses.first().id
        medicines.saveOnPhone(morning, DoseAnswer.TAKEN, null)
        medicines.snapshot.update {
            it.copy(
                answers = it.pending.mapValues { (_, p: PendingAnswer) -> p.answer },
                pending = emptyMap(),
            )
        }
        assertFalse(vm.now.doses.first().open)
        vm.change(STEPS.lastIndex)
        vm.chooseDose(morning, DoseChoice.SKIPPED)
        vm.next()

        assertEquals(1, medicines.saved.size)
    }

    @Test
    fun `the medicines are fetched with the questions`() = runTest {
        medicines.atHospital = medicines.snapshot.value.medicines
        medicines.snapshot.update { it.copy(medicines = emptyList()) }
        val vm = viewModel()
        vm.start()

        assertEquals(STEPS, vm.now.steps)
    }

    @Test
    fun `slow medicines do not hold up the check-in`() = runTest(UnconfinedTestDispatcher()) {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        medicines.slow = true
        val vm = viewModel()
        assertNull(vm.now.today)
        advanceTimeBy(3_001)

        assertTrue(vm.now.today is CheckInToday.Ready)
    }

    @Test
    fun `without medicines today there is no checklist`() = runTest {
        medicines.snapshot.update { it.copy(medicines = emptyList()) }
        val vm = viewModel()
        vm.start()

        assertEquals(STEPS.size - 1, vm.now.steps.size)
        all.forEach { vm.answerAndNext(it) }
        assertEquals(CheckInPage.Review, vm.now.page)
    }

    @Test
    fun `received is shown with the message of the hospital`() = runTest {
        val vm = atReview()
        vm.send()

        assertEquals(CheckInPage.Received("Your answers reached your care team."), vm.now.page)
        repository.today = CheckInToday.Done(6)
        vm.finish()
        assertEquals(CheckInPage.Home, vm.now.page)
        assertEquals(CheckInToday.Done(6), vm.now.today)
    }

    @Test
    fun `not sent stays on the list and can be tried again`() = runTest {
        repository.result = SendCheckInResult.NotSent
        val vm = atReview()
        vm.send()
        assertEquals(CheckInPage.Review, vm.now.page)
        assertTrue(vm.now.notSent)
        assertFalse(vm.now.sending)

        repository.result = SendCheckInResult.AlreadyReceived
        repository.today = CheckInToday.Done(6)
        vm.send()
        assertEquals(CheckInPage.Home, vm.now.page)
        assertTrue(vm.now.alreadyReceived)
        vm.refresh()
        assertTrue(vm.now.alreadyReceived)
    }

    @Test
    fun `changed questions go on at the first new one`() = runTest {
        val vm = atReview()
        repository.result = SendCheckInResult.QuestionsChanged
        repository.today = CheckInToday.Ready(checkIn(answers = mapOf("PAIN" to CheckInAnswer.Pain(4))))
        vm.send()

        assertEquals(CheckInPage.Step(1), vm.now.page)
        assertTrue(vm.now.questionsChanged)
    }

    @Test
    fun `after midnight the tab starts again`() = runTest {
        val vm = viewModel()
        vm.start()
        repository.midnightPassed = true
        vm.answerAndNext(CheckInAnswer.Pain(4))

        assertEquals(CheckInPage.Home, vm.now.page)
        assertTrue(vm.now.answers.isEmpty())
        assertEquals(2, repository.loads)

        val late = atReviewAfter { repository.midnightPassed = false }
        repository.result = SendCheckInResult.NoLongerToday
        repository.today = CheckInToday.Ready(checkIn())
        late.send()
        assertEquals(CheckInPage.Home, late.now.page)
    }

    private fun atReviewAfter(before: () -> Unit): CheckInViewModel {
        before()
        return atReview()
    }

    @Test
    fun `the name is fetched again when there was no internet`() = runTest {
        session.offline = true
        val vm = viewModel()
        assertNull(vm.now.firstName)
        session.offline = false
        vm.refresh()
        assertEquals("Asha", vm.now.firstName)
    }

    @Test
    fun `coming back to the app never interrupts the questions`() = runTest {
        val vm = viewModel()
        vm.start()
        vm.refresh()
        assertEquals(1, repository.loads)
        assertEquals(CheckInPage.Step(0), vm.now.page)
    }

    @Test
    fun `a number keeps its meaning when the unit changes`() {
        assertEquals(BigDecimal("99.0"), switched("37.2", CELSIUS, FAHRENHEIT))
        assertEquals(BigDecimal("37.2"), switched("99", FAHRENHEIT, CELSIUS))
        // Typed before noticing the unit: 99 was always meant as °F.
        assertNull(switched("99", CELSIUS, FAHRENHEIT))
        assertNull(switched("", CELSIUS, FAHRENHEIT))
    }

    @Test
    fun `typed numbers are cleaned`() {
        assertEquals("37.2", AmountInput(1).clean("37,25"))
        assertEquals("72", AmountInput(0).clean("72.5"))
        assertEquals("37", AmountInput(1).clean("३७"))
    }

    // ------------------------------------------------------------ the places and the photo

    private val jpeg = byteArrayOf(1, 2, 3)

    /** On the photo's screen: pain without places, and a wound problem. */
    private fun atPhoto(): CheckInViewModel {
        repository.today = CheckInToday.Ready(checkIn(PICTURE_STEPS))
        val vm = viewModel()
        vm.start()
        listOf(CheckInAnswer.Pain(0), CheckInAnswer.YesNo(false), CheckInAnswer.YesNo(true)).forEach {
            vm.answerAndNext(it)
        }
        assertEquals(PHOTO, vm.now.step)
        return vm
    }

    private fun CheckInViewModel.takePhoto(photo: ByteArray = jpeg) {
        openCamera(allowed = true)
        photoTaken(photo)
    }

    /** The answers were received, and the photo is on its way. */
    private fun sendWithPhoto(): CheckInViewModel {
        val vm = atPhoto()
        vm.takePhoto()
        vm.usePhoto()
        assertEquals(CheckInPage.Review, vm.now.page)
        repository.onPhone.value = CheckInToday.Done(6, photoWaiting = true)
        vm.send()
        return vm
    }

    @Test
    fun `the places are asked only with pain, and the photo only with a wound problem`() = runTest {
        repository.today = CheckInToday.Ready(checkIn(PICTURE_STEPS))
        val vm = viewModel()
        vm.start()
        vm.answerAndNext(CheckInAnswer.Pain(4))
        assertEquals(PLACES, vm.now.step)
        vm.next(CheckInAnswer.Places(emptyList()))
        assertTrue(vm.now.answerNeeded)
        vm.next(CheckInAnswer.Places(listOf("head")))
        vm.answerAndNext(CheckInAnswer.YesNo(false))
        vm.answerAndNext(CheckInAnswer.NotSure)

        assertEquals(CheckInPage.Review, vm.now.page)
        assertEquals(listOf(PAIN, PLACES, FEVER, WOUND), vm.now.steps)
    }

    @Test
    fun `a changed answer asks the question that belongs to it, and nothing else`() = runTest {
        val vm = atPhoto()
        vm.skipPhoto()
        vm.change(0)
        vm.answerAndNext(CheckInAnswer.Pain(7))
        assertEquals(CheckInPage.Step(1, change = true), vm.now.page)
        assertEquals(PLACES, vm.now.step)
        vm.next(CheckInAnswer.NotSure)
        assertEquals(CheckInPage.Review, vm.now.page)

        vm.change(0)
        vm.answerAndNext(CheckInAnswer.Pain(0))
        assertEquals(CheckInPage.Review, vm.now.page)
        assertFalse(PLACES in vm.now.steps)
    }

    @Test
    fun `when the patient turned photos off, the check-in does not ask`() = runTest {
        photos.sharing.update { it.copy(on = false) }
        repository.today = CheckInToday.Ready(checkIn(PICTURE_STEPS))
        val vm = viewModel()
        vm.start()
        vm.answerAndNext(CheckInAnswer.Pain(0))
        vm.answerAndNext(CheckInAnswer.YesNo(false))
        vm.answerAndNext(CheckInAnswer.YesNo(true))
        assertEquals(CheckInPage.Review, vm.now.page)
    }

    @Test
    fun `a photo is kept only after Use this photo`() = runTest {
        val vm = atPhoto()
        vm.takePhoto()
        assertEquals(PhotoStage.CHECK, vm.now.photoStage)
        assertNull(photos.saved)

        vm.usePhoto()
        assertTrue(jpeg === photos.saved)
        assertEquals(CheckInAnswer.Photo(taken = true), vm.now.answers["PHOTO"])
        assertEquals(CheckInPage.Review, vm.now.page)

        // Another try that is not wanted: the one from before stays.
        vm.change(vm.now.steps.indexOf(PHOTO))
        assertEquals(PhotoStage.CHECK, vm.now.photoStage)
        vm.takePhoto(byteArrayOf(9))
        vm.back()
        assertEquals(PhotoStage.CHECK, vm.now.photoStage)
        assertTrue(vm.now.photo!!.jpeg === jpeg)
        vm.back()
        assertEquals(CheckInPage.Review, vm.now.page)
        assertTrue(photos.saved === jpeg)
    }

    @Test
    fun `back goes through the photo's own screens first`() = runTest {
        val vm = atPhoto()
        vm.openCamera(allowed = true)
        vm.back()
        assertEquals(PHOTO, vm.now.step)
        assertEquals(PhotoStage.ASK, vm.now.photoStage)
        // The camera finished after it was closed.
        vm.photoTaken(jpeg)
        assertEquals(PhotoStage.ASK, vm.now.photoStage)
        assertNull(vm.now.photo)

        vm.takePhoto()
        vm.back()
        assertEquals(PhotoStage.ASK, vm.now.photoStage)
        assertNull(vm.now.photo)
        vm.back()
        assertEquals(WOUND, vm.now.step)
    }

    @Test
    fun `the photo can always be skipped`() = runTest {
        val vm = atPhoto()
        vm.takePhoto()
        vm.usePhoto()
        vm.change(vm.now.steps.indexOf(PHOTO))
        vm.skipPhoto()

        assertNull(photos.saved)
        assertNull(vm.now.photo)
        assertEquals(CheckInAnswer.Photo(taken = false), vm.now.answers["PHOTO"])
        assertEquals(CheckInPage.Review, vm.now.page)
    }

    @Test
    fun `without permission, and when the camera or the phone's memory fails`() = runTest {
        val vm = atPhoto()
        vm.openCamera(allowed = false)
        assertEquals(PhotoStage.NOT_ALLOWED, vm.now.photoStage)
        vm.cameraAllowed()
        assertEquals(PhotoStage.ASK, vm.now.photoStage)

        vm.openCamera(allowed = true)
        vm.cameraAllowed()
        assertEquals(PhotoStage.CAMERA, vm.now.photoStage)
        vm.photoTaken(null)
        assertEquals(PhotoStage.FAILED, vm.now.photoStage)

        photos.full = true
        vm.takePhoto()
        vm.usePhoto()
        assertEquals(PhotoStage.FAILED, vm.now.photoStage)
        assertFalse("PHOTO" in vm.now.answers)
    }

    @Test
    fun `the photo goes after the answers`() = runTest {
        photos.gate = CompletableDeferred()
        val vm = sendWithPhoto()

        assertEquals(CheckInPage.SendingPhoto("Your answers reached your care team."), vm.now.page)
        assertEquals(0.5f, vm.now.photoProgress)
        photos.gate!!.complete(Unit)
        assertEquals(CheckInPage.Received("Your answers reached your care team.", photo = true), vm.now.page)
        assertEquals(CheckInToday.Done(6), vm.now.today)
        assertEquals(ReminderQuestion.ASK, vm.now.reminder)
    }

    @Test
    fun `without a photo nothing more is sent`() = runTest {
        val vm = atPhoto()
        vm.skipPhoto()
        repository.onPhone.value = CheckInToday.Done(6)
        vm.send()
        assertEquals(CheckInPage.Received("Your answers reached your care team."), vm.now.page)
        assertEquals(0, photos.sends)
    }

    @Test
    fun `a photo that did not go can be sent again, or left out`() = runTest {
        photos.result = SendPhotoResult.NotSent
        val vm = sendWithPhoto()
        assertEquals(CheckInPage.PhotoNotSent("Your answers reached your care team."), vm.now.page)
        assertEquals(CheckInToday.Done(6, photoWaiting = true), vm.now.today)
        vm.sendPhoto()
        assertEquals(2, photos.sends)

        vm.goOnWithoutPhoto()
        assertNull(photos.saved)
        assertEquals(CheckInPage.Received("Your answers reached your care team."), vm.now.page)
        assertEquals(CheckInToday.Done(6), vm.now.today)
    }

    @Test
    fun `sending the photo can be stopped`() = runTest {
        photos.gate = CompletableDeferred()
        val vm = sendWithPhoto()
        vm.stopSendingPhoto()
        assertTrue(vm.now.page is CheckInPage.PhotoNotSent)
        // It does not come back when the stopped call would have ended.
        photos.gate!!.complete(Unit)
        assertTrue(vm.now.page is CheckInPage.PhotoNotSent)
        vm.sendPhoto()
        assertTrue(vm.now.page is CheckInPage.Received)
    }

    @Test
    fun `a photo that can never be used says why`() = runTest {
        photos.result = SendPhotoResult.Refused("The photo is too large.")
        val vm = sendWithPhoto()
        assertEquals("The photo is too large.", (vm.now.page as CheckInPage.PhotoNotSent).refused)
        assertEquals(CheckInToday.Done(6), vm.now.today)
    }

    @Test
    fun `a photo that still waits can be sent from the start of the tab`() = runTest {
        repository.today = CheckInToday.Done(6, photoWaiting = true)
        photos.saved = jpeg
        photos.result = SendPhotoResult.NotSent
        val vm = viewModel()
        vm.sendPhoto()
        assertEquals(CheckInPage.PhotoNotSent(null), vm.now.page)
        vm.goOnWithoutPhoto()
        assertEquals(CheckInPage.Home, vm.now.page)

        // After midnight there is nothing to send, and today's check-in is loaded.
        photos.result = SendPhotoResult.Gone
        repository.today = CheckInToday.Ready(checkIn())
        vm.sendPhoto()
        assertEquals(CheckInPage.Home, vm.now.page)
        assertTrue(vm.now.today is CheckInToday.Ready)
    }
}
