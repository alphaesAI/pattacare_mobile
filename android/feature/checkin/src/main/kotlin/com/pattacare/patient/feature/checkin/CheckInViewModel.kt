package com.pattacare.patient.feature.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.SendCheckInResult
import com.pattacare.patient.core.data.medicines.DEFAULT_ZONE
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.today
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.model.Dose
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.reminders.CheckInReminder
import com.pattacare.patient.core.reminders.CheckInReminderSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/** What the Check-in tab is showing. */
sealed interface CheckInPage {
    data object Home : CheckInPage

    /** One question, or the medicine checklist. [change]: opened from the list of answers. */
    data class Step(val index: Int, val change: Boolean = false) : CheckInPage

    data object Review : CheckInPage

    /** [message] is the backend's own. */
    data class Received(val message: String) : CheckInPage
}

/** A tap on the medicine checklist, saved when the patient goes on. */
enum class DoseChoice { TAKEN, SKIPPED, NO_STOCK }

/** "Remind you tomorrow?" after the first check-in that was sent. */
enum class ReminderQuestion {
    /** Not asked: notifications are already on, or it was answered before. */
    NONE,
    ASK,
    ON,
    OFF,

    /** The patient said yes, but the phone does not allow it. */
    BLOCKED,
}

data class CheckInUiState(
    /** Null while today's check-in is being fetched. */
    val today: CheckInToday? = null,
    val page: CheckInPage = CheckInPage.Home,
    /** The screens of today's check-in. Without the medicine checklist when no dose is due. */
    val steps: List<CheckInStep> = emptyList(),
    val answers: Map<String, CheckInAnswer> = emptyMap(),
    val doses: List<Dose> = emptyList(),
    val doseChoices: Map<String, DoseChoice> = emptyMap(),
    val firstName: String? = null,
    val time: LocalTime = LocalTime.NOON,
    val zone: ZoneId = DEFAULT_ZONE,
    val sending: Boolean = false,
    /** The last try to send did not work. */
    val notSent: Boolean = false,
    /** "Next" was pressed without an answer. */
    val answerNeeded: Boolean = false,
    val questionsChanged: Boolean = false,
    /** The hospital had an earlier version of these answers. */
    val alreadyReceived: Boolean = false,
    val reminder: ReminderQuestion = ReminderQuestion.NONE,
    val reminderTime: LocalTime = CheckInReminder().time,
) {
    val step: CheckInStep? get() = (page as? CheckInPage.Step)?.let { steps.getOrNull(it.index) }

    val surgeryDay: Int?
        get() =
            when (today) {
                is CheckInToday.Ready -> today.checkIn.surgeryDay
                is CheckInToday.Done -> today.surgeryDay
                else -> null
            }
}

@HiltViewModel
class CheckInViewModel
@Inject
constructor(
    private val repository: CheckInRepository,
    private val medicines: MedicineRepository,
    private val session: SessionRepository,
    private val clock: Clock,
    private val reminders: CheckInReminderSettings,
) : ViewModel() {
    private val local = MutableStateFlow(CheckInUiState(time = now()))

    val state: StateFlow<CheckInUiState> =
        combine(local, medicines.snapshot, session.patient) { ui, snapshot, patient ->
            val today = snapshot.today(clock.instant())
            ui.copy(
                doses = today.doses.filter(::asked),
                zone = today.zone,
                firstName = patient?.firstName?.takeIf { it.isNotBlank() },
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, local.value)

    private fun now(): LocalTime = clock.instant().atZone(ZoneId.systemDefault()).toLocalTime()

    /** Called when the tab is opened and when the app comes back, so a new day is noticed. */
    fun refresh() {
        val ui = local.value
        if (ui.page != CheckInPage.Home || ui.sending) return
        // For the greeting. Tried again each time, in case there was no internet before.
        viewModelScope.launch { if (session.patient.value == null) session.refreshPatient() }
        viewModelScope.launch { load() }
    }

    fun tryAgain() {
        local.update { it.copy(today = null) }
        refresh()
    }

    private suspend fun load() {
        // The checklist needs today's medicines, also when the Medicines tab was never opened. They
        // get a little more time than the questions, but never hold up the check-in.
        val fetching = viewModelScope.launch { medicines.refresh() }
        val today = repository.today()
        if (today is CheckInToday.Ready) withTimeoutOrNull(MEDICINES_PATIENCE_MS) { fetching.join() }
        // The patient went on meanwhile: the questions on the screen stay.
        local.update { if (it.page == CheckInPage.Home) it.shows(today) else it }
    }

    private fun CheckInUiState.shows(today: CheckInToday): CheckInUiState {
        val checkIn = (today as? CheckInToday.Ready)?.checkIn
        return copy(
            today = today,
            time = now(),
            steps = checkIn?.form?.steps.orEmpty(),
            answers = checkIn?.answers.orEmpty(),
            alreadyReceived = alreadyReceived && today is CheckInToday.Done,
        )
    }

    /** Starts, or goes on with the first question that has no answer yet. */
    fun start() = start(state.value.doses.isNotEmpty())

    /**
     * Opened with "Start" on the Today tab: the first open question comes straight away. When this
     * tab does not have the questions yet, they are fetched first.
     */
    fun startNow() {
        val ui = local.value
        if (ui.page != CheckInPage.Home || ui.sending) return
        viewModelScope.launch {
            if (ui.today !is CheckInToday.Ready) {
                local.update { it.copy(today = null) }
                load()
            }
            // Read here: [state] may not have today's doses yet.
            val anyDose = medicines.snapshot.first().today(clock.instant()).doses.any(::asked)
            if (local.value.page == CheckInPage.Home && local.value.today is CheckInToday.Ready) start(anyDose)
        }
    }

    /** Only doses whose time has come: nobody is asked about tonight's tablet at noon. */
    private fun asked(dose: Dose) = dose.answer != null || !dose.at.isAfter(clock.instant())

    private fun start(anyDose: Boolean) {
        local.update { ui ->
            val steps = ui.steps.filter { it != CheckInStep.Medicines || anyDose }
            ui.copy(steps = steps).goTo(firstOpen(steps, ui.answers))
        }
    }

    private fun firstOpen(steps: List<CheckInStep>, answers: Map<String, CheckInAnswer>): CheckInPage {
        val index = steps.indexOfFirst { it is CheckInStep.Question && it.id !in answers }
        return if (index >= 0) CheckInPage.Step(index) else CheckInPage.Review
    }

    private fun CheckInUiState.goTo(page: CheckInPage) =
        copy(page = page, answerNeeded = false, notSent = false, questionsChanged = false)

    /** Keeps the answer on the phone straight away. */
    fun answer(answer: CheckInAnswer) {
        viewModelScope.launch { keep(answer) }
    }

    private suspend fun keep(answer: CheckInAnswer): Boolean {
        val question = local.value.step as? CheckInStep.Question ?: return false
        local.update { it.copy(answers = it.answers + (question.id to answer), answerNeeded = false) }
        if (repository.answer(question, answer) != null) return true
        startAgain()
        return false
    }

    /** Midnight passed while answering, or the check-in is gone: back to the start of the tab. */
    private suspend fun startAgain() {
        local.update { it.goTo(CheckInPage.Home).copy(today = null, doseChoices = emptyMap()) }
        load()
    }

    /** [typed]: the number or words on the screen, which are kept only now. */
    fun next(typed: CheckInAnswer? = null) {
        viewModelScope.launch {
            val ui = local.value
            val page = ui.page as? CheckInPage.Step ?: return@launch
            val step = ui.step
            if (step is CheckInStep.Question) {
                val fits = typed == null || step.accepts(typed)
                if (fits && typed != null && !keep(typed)) return@launch
                if (!fits || step.id !in local.value.answers) {
                    local.update { it.copy(answerNeeded = true) }
                    return@launch
                }
            } else {
                saveDoses()
            }
            local.update { now ->
                val last = page.index == now.steps.lastIndex
                now.goTo(if (page.change || last) CheckInPage.Review else CheckInPage.Step(page.index + 1))
            }
        }
    }

    fun back() {
        if (local.value.sending) return
        local.update { ui ->
            when (val page = ui.page) {
                is CheckInPage.Step ->
                    ui.goTo(
                        when {
                            page.change -> CheckInPage.Review
                            page.index > 0 -> CheckInPage.Step(page.index - 1)
                            else -> CheckInPage.Home
                        },
                    )

                CheckInPage.Review -> ui.goTo(CheckInPage.Step(ui.steps.lastIndex))

                else -> ui.goTo(CheckInPage.Home)
            }
        }
        // Back at the start: "Continue" goes on with the answers so far.
        refresh()
    }

    fun change(index: Int) = local.update { it.goTo(CheckInPage.Step(index, change = true)) }

    fun chooseDose(doseId: String, choice: DoseChoice) =
        local.update { it.copy(doseChoices = it.doseChoices + (doseId to choice)) }

    /**
     * Saved on the phone as medicine answers, like in the Medicines tab. It happens here and not
     * when the check-in is sent, so a dose marked as taken gives no reminder any more.
     */
    private suspend fun saveDoses() {
        val doses = state.value.doses
        for ((id, choice) in local.value.doseChoices) {
            val dose = doses.firstOrNull { it.id == id } ?: continue
            if (!dose.open || choice == dose.choice) continue
            val taken = choice == DoseChoice.TAKEN
            medicines.saveOnPhone(
                id,
                if (taken) DoseAnswer.TAKEN else DoseAnswer.SKIPPED,
                SkipReason.RAN_OUT.takeIf { choice == DoseChoice.NO_STOCK },
            )
        }
        local.update { it.copy(doseChoices = emptyMap()) }
        viewModelScope.launch { medicines.sendWaiting() }
    }

    fun send() {
        if (local.value.sending) return
        local.update { it.copy(sending = true, notSent = false) }
        viewModelScope.launch {
            val result = repository.send()
            local.update { it.copy(sending = false) }
            when (result) {
                is SendCheckInResult.Received -> {
                    val ask = reminders.choice.value.on && !reminders.canNotify() && !reminders.asked()
                    local.update {
                        it.goTo(CheckInPage.Received(result.message)).copy(
                            today = CheckInToday.Done(it.surgeryDay),
                            reminder = if (ask) ReminderQuestion.ASK else ReminderQuestion.NONE,
                            reminderTime = reminders.choice.value.time,
                        )
                    }
                }

                SendCheckInResult.AlreadyReceived ->
                    local.update {
                        it.goTo(CheckInPage.Home)
                            .copy(today = CheckInToday.Done(it.surgeryDay), alreadyReceived = true)
                    }

                SendCheckInResult.NotSent -> local.update { it.copy(notSent = true) }

                SendCheckInResult.QuestionsChanged -> loadChangedQuestions()

                SendCheckInResult.NoLongerToday -> startAgain()
            }
        }
    }

    /** Answers that still fit are kept; the patient goes on with the first new question. */
    private suspend fun loadChangedQuestions() {
        startAgain()
        if (local.value.today is CheckInToday.Ready) {
            start()
            local.update { it.copy(questionsChanged = true) }
        }
    }

    /** The answer to "Remind you tomorrow?". With yes, the phone was asked for its permission before. */
    fun remind(yes: Boolean) {
        reminders.markAsked()
        local.update {
            it.copy(
                reminder =
                when {
                    !yes -> ReminderQuestion.OFF
                    reminders.canNotify() -> ReminderQuestion.ON
                    else -> ReminderQuestion.BLOCKED
                },
            )
        }
        viewModelScope.launch { reminders.setOn(yes) }
    }

    fun finish() {
        local.update { it.goTo(CheckInPage.Home) }
        refresh()
    }
}

private const val MEDICINES_PATIENCE_MS = 3_000L

/** The answer already given for this dose. */
internal val Dose.choice: DoseChoice?
    get() =
        when (answer?.answer) {
            DoseAnswer.TAKEN -> DoseChoice.TAKEN

            DoseAnswer.SKIPPED ->
                if (answer?.skipReason == SkipReason.RAN_OUT) DoseChoice.NO_STOCK else DoseChoice.SKIPPED

            null -> null
        }

/** Not recorded by the backend yet, so the checklist may still change it. */
internal val Dose.open: Boolean get() = answer == null || sending == Sending.WAITING
