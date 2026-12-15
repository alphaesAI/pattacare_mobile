package com.pattacare.patient.feature.readings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.readings.DeleteResult
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.data.readings.SaveResult
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.ReadingMistake
import com.pattacare.patient.core.model.ReadingRules
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.measures
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** What the Readings tab is showing. */
sealed interface ReadingsPage {
    data object Home : ReadingsPage

    data class Form(
        val type: ReadingType,
        /** Null: measured now. */
        val measuredAt: Instant? = null,
        val mistakes: Map<Measure, ReadingMistake> = emptyMap(),
        val saving: Boolean = false,
        /** Why the backend refused it, in its own words. */
        val refused: String? = null,
    ) : ReadingsPage

    data class Saved(
        val type: ReadingType,
        val values: ReadingValues,
        val measuredAt: Instant,
        /** The backend's calm message, when a number is outside the usual range. */
        val outOfRangeMessage: String?,
        val onPhone: Boolean,
    ) : ReadingsPage

    data object History : ReadingsPage
}

data class ReadingsUiState(
    /** Null until the saved readings were read. */
    val snapshot: ReadingsSnapshot? = null,
    val now: Instant = Instant.EPOCH,
    val refreshing: Boolean = false,
    /** The last refresh failed: show what is saved, with a notice. */
    val offline: Boolean = false,
    val serviceProblem: Boolean = false,
    val page: ReadingsPage = ReadingsPage.Home,
    /** The "What did you measure?" sheet is open. */
    val choosing: Boolean = false,
) {
    val waiting: Boolean get() = snapshot?.readings.orEmpty().any { it.sending == Sending.WAITING }
    val refused: Boolean get() = snapshot?.readings.orEmpty().any { it.sending == Sending.REFUSED }
}

/** One-time messages, shown in the bar at the bottom of the screen. */
sealed interface ReadingsMessage {
    data object Deleted : ReadingsMessage

    data object DeleteNeedsInternet : ReadingsMessage

    data class Refused(val text: String) : ReadingsMessage
}

@HiltViewModel
class ReadingsViewModel
@Inject
constructor(private val repository: ReadingRepository, private val clock: Clock) :
    ViewModel() {
    private val local = MutableStateFlow(ReadingsUiState())
    private val messageChannel = Channel<ReadingsMessage>(Channel.BUFFERED)
    val messages: Flow<ReadingsMessage> = messageChannel.receiveAsFlow()

    /** "Delete" goes away after ten minutes, and "Today" ends at midnight, so the screen is redrawn. */
    private val ticks =
        flow {
            while (true) {
                emit(clock.instant())
                delay(TICK_MILLIS)
            }
        }

    val state: StateFlow<ReadingsUiState> =
        combine(repository.snapshot, ticks, local) { snapshot, now, ui ->
            ui.copy(snapshot = snapshot, now = now)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), ReadingsUiState())

    init {
        refresh()
        viewModelScope.launch {
            // Everything waiting was sent in the background: the phone is online again.
            repository.snapshot
                .map { snapshot -> snapshot.readings.any { it.sending == Sending.WAITING } }
                .distinctUntilChanged()
                .collect { waiting -> if (!waiting) local.update { it.copy(offline = false) } }
        }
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

    fun choose() = local.update { it.copy(page = ReadingsPage.Home, choosing = true) }

    fun cancelChoose() = local.update { it.copy(choosing = false) }

    fun open(type: ReadingType) = local.update { it.copy(page = ReadingsPage.Form(type), choosing = false) }

    fun showHistory() = local.update { it.copy(page = ReadingsPage.History) }

    /** From a form back to the choice, from everything else back to the start of the tab. */
    fun back() {
        if (local.value.page is ReadingsPage.Form) choose() else home()
    }

    fun home() = local.update { it.copy(page = ReadingsPage.Home, choosing = false) }

    private fun updateForm(change: (ReadingsPage.Form) -> ReadingsPage) = local.update {
        val form = it.page as? ReadingsPage.Form ?: return@update it
        it.copy(page = change(form))
    }

    fun changeTime(at: Instant) = updateForm { it.copy(measuredAt = at, refused = null) }

    /** The patient is correcting the number, so its message goes away. */
    fun edited(measure: Measure) = updateForm { it.copy(mistakes = it.mistakes - measure, refused = null) }

    fun save(typed: Map<Measure, String>) {
        val form = local.value.page as? ReadingsPage.Form ?: return
        if (form.saving) return
        updateForm { it.copy(saving = true, refused = null) }
        viewModelScope.launch {
            val numbers = form.type.measures.associateWith { typed[it]?.toDoubleOrNull() }
            val mistakes = ReadingRules.mistakes(state.value.snapshot?.rules, form.type, numbers)
            if (mistakes.isNotEmpty()) {
                updateForm { it.copy(saving = false, mistakes = mistakes) }
                return@launch
            }
            val values =
                ReadingValues(
                    main = numbers.getValue(form.type.measures.first())!!,
                    bottom = numbers[Measure.DIASTOLIC],
                    pulse = numbers[Measure.PULSE].takeIf { form.type != ReadingType.PULSE },
                )
            val measuredAt = form.measuredAt ?: clock.instant()
            when (val result = repository.save(form.type, values, measuredAt)) {
                is SaveResult.Saved ->
                    updateForm {
                        ReadingsPage.Saved(form.type, values, measuredAt, result.outOfRangeMessage, result.onPhone)
                    }

                is SaveResult.Refused -> updateForm { it.copy(saving = false, refused = result.message) }
            }
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            val message =
                when (val result = repository.delete(id)) {
                    DeleteResult.Done -> ReadingsMessage.Deleted
                    DeleteResult.NoInternet -> ReadingsMessage.DeleteNeedsInternet
                    is DeleteResult.NotAllowed -> ReadingsMessage.Refused(result.message)
                }
            messageChannel.send(message)
        }
    }

    private companion object {
        const val TICK_MILLIS = 30_000L
        const val STOP_AFTER_MILLIS = 5_000L
    }
}
