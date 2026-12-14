package com.pattacare.patient.feature.medicines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.MedicinesToday
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.data.medicines.today
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.reminders.ReminderSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** What reminders still need from the patient. */
enum class ReminderPrompt {
    /** First time: the teal "Turn on medicine reminders" card. */
    ASK,

    /** Notifications are off after asking: the red "Reminders are off" banner. */
    OFF,

    /** Notifications are on but exact times are not: the "Reminders on time" page, once. */
    EXACT,
    NONE,
}

data class MedicinesUiState(
    /** Null until the saved list was read. */
    val today: MedicinesToday? = null,
    val now: Instant = Instant.EPOCH,
    val refreshing: Boolean = false,
    /** The last refresh failed: show the saved list with a notice. */
    val offline: Boolean = false,
    val serviceProblem: Boolean = false,
    val prompt: ReminderPrompt = ReminderPrompt.NONE,
    /** The dose whose "Skip" sheet is open. */
    val skipping: String? = null,
)

/** One-time messages, shown in the bar at the bottom of the screen. */
sealed interface MedicinesMessage {
    data class Answered(val doseId: String, val answer: DoseAnswer, val savedOnPhone: Boolean) : MedicinesMessage

    data class Refused(val text: String) : MedicinesMessage

    data object Undone : MedicinesMessage

    data object UndoNeedsInternet : MedicinesMessage
}

@HiltViewModel
class MedicinesViewModel
@Inject
constructor(
    private val repository: MedicineRepository,
    private val settings: ReminderSettings,
    private val clock: Clock,
) : ViewModel() {
    private val local = MutableStateFlow(MedicinesUiState())
    private val messageChannel = Channel<MedicinesMessage>(Channel.BUFFERED)
    val messages: Flow<MedicinesMessage> = messageChannel.receiveAsFlow()

    /** Statuses change with time (coming up, due, missed), so the screen is redrawn every 30 seconds. */
    private val ticks =
        flow {
            while (true) {
                emit(clock.instant())
                delay(TICK_MILLIS)
            }
        }

    val state: StateFlow<MedicinesUiState> =
        combine(repository.snapshot, ticks, local) { snapshot, now, ui ->
            ui.copy(today = snapshot.today(now), now = now)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), MedicinesUiState())

    init {
        checkReminders()
        refresh()
    }

    fun refresh() {
        if (local.value.refreshing) return
        local.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            val result = repository.refresh()
            local.update {
                it.copy(
                    refreshing = false,
                    offline = result == RefreshResult.NO_INTERNET,
                    serviceProblem = result == RefreshResult.SERVICE_PROBLEM,
                )
            }
        }
    }

    /** Called when the screen comes back, for example from the phone's settings. */
    fun checkReminders() {
        val prompt =
            when {
                !settings.canNotify() -> if (settings.askedForReminders()) ReminderPrompt.OFF else ReminderPrompt.ASK
                !settings.canRemindOnTime() && !settings.askedForExactTimes() -> ReminderPrompt.EXACT
                else -> ReminderPrompt.NONE
            }
        local.update { it.copy(prompt = prompt) }
        viewModelScope.launch { settings.update() }
    }

    /** "Turn on reminders" was answered, either way. */
    fun remindersAnswered() {
        settings.markAskedForReminders()
        checkReminders()
    }

    fun exactTimesAnswered() {
        settings.markAskedForExactTimes()
        checkReminders()
    }

    fun taken(doseId: String) = answer(doseId, DoseAnswer.TAKEN, null)

    fun askSkip(doseId: String) = local.update { it.copy(skipping = doseId) }

    fun cancelSkip() = local.update { it.copy(skipping = null) }

    fun skip(doseId: String, reason: SkipReason?) {
        local.update { it.copy(skipping = null) }
        answer(doseId, DoseAnswer.SKIPPED, reason)
    }

    private fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?) {
        viewModelScope.launch {
            val message =
                when (val result = repository.answer(doseId, answer, reason)) {
                    AnswerResult.Sent -> MedicinesMessage.Answered(doseId, answer, savedOnPhone = false)
                    AnswerResult.SavedOnPhone -> MedicinesMessage.Answered(doseId, answer, savedOnPhone = true)
                    is AnswerResult.Refused -> MedicinesMessage.Refused(result.message)
                }
            messageChannel.send(message)
        }
    }

    fun undo(doseId: String) {
        viewModelScope.launch {
            val message =
                when (val result = repository.undo(doseId)) {
                    UndoResult.Done -> MedicinesMessage.Undone
                    UndoResult.NoInternet -> MedicinesMessage.UndoNeedsInternet
                    is UndoResult.NotAllowed -> MedicinesMessage.Refused(result.message)
                }
            messageChannel.send(message)
        }
    }

    private companion object {
        const val TICK_MILLIS = 30_000L
        const val STOP_AFTER_MILLIS = 5_000L
    }
}
