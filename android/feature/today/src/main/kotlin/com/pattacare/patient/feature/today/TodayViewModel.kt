package com.pattacare.patient.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.medicines.AnswerResult
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.medicines.MedicinesToday
import com.pattacare.patient.core.data.medicines.RefreshResult
import com.pattacare.patient.core.data.medicines.UndoResult
import com.pattacare.patient.core.data.medicines.today
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.SkipReason
import com.pattacare.patient.core.ui.DoseMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject

data class TodayUiState(
    /** Null until what is saved on the phone was read. */
    val medicines: MedicinesToday? = null,
    val readings: ReadingsSnapshot? = null,
    /** Null while it is being fetched. */
    val checkIn: CheckInToday? = null,
    val firstName: String? = null,
    val now: Instant = Instant.EPOCH,
    val refreshing: Boolean = false,
    /** The last refresh failed: show what is saved, with a notice. */
    val offline: Boolean = false,
    val serviceProblem: Boolean = false,
    /** The dose whose "Skip" sheet is open. */
    val skipping: String? = null,
) {
    val waiting: Boolean
        get() = (medicines?.waiting ?: 0) > 0 || readings?.readings.orEmpty().any { it.sending == Sending.WAITING }

    val surgeryDay: Int?
        get() =
            when (checkIn) {
                is CheckInToday.Ready -> checkIn.checkIn.surgeryDay
                is CheckInToday.Done -> checkIn.surgeryDay
                else -> null
            }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TodayViewModel
@Inject
constructor(
    private val medicines: MedicineRepository,
    private val readings: ReadingRepository,
    private val checkIns: CheckInRepository,
    private val session: SessionRepository,
    private val clock: Clock,
) : ViewModel() {
    private val local = MutableStateFlow(TodayUiState())

    /** What the backend last said about the check-in, and on which day. */
    private val fetched = MutableStateFlow<Pair<LocalDate, CheckInToday>?>(null)
    private val messageChannel = Channel<DoseMessage>(Channel.BUFFERED)
    val messages: Flow<DoseMessage> = messageChannel.receiveAsFlow()

    /** A dose becomes due and midnight passes while the app is open, so the page is worked out again. */
    private val medicinesNow: Flow<Pair<Instant, MedicinesToday>> =
        combine(
            medicines.snapshot,
            flow {
                while (true) {
                    emit(Unit)
                    delay(TICK_MILLIS)
                }
            },
        ) { snapshot, _ -> clock.instant().let { it to snapshot.today(it) } }

    /**
     * What is on the phone comes first: it changes at once when the patient answers or sends in the
     * Check-in tab. It belongs to one day, so it is read again on a new day.
     */
    private val checkIn: Flow<CheckInToday?> =
        medicinesNow.map { (_, today) -> today.day }.distinctUntilChanged().flatMapLatest { day ->
            if (fetched.value?.first != day) refresh()
            combine(checkIns.onPhone, fetched) { onPhone, last -> onPhone ?: last?.takeIf { it.first == day }?.second }
        }

    val state: StateFlow<TodayUiState> =
        combine(local, medicinesNow, readings.snapshot, checkIn, session.patient) {
                ui,
                (now, medicines),
                readings,
                checkIn,
                patient,
            ->
            ui.copy(
                medicines = medicines,
                readings = readings,
                checkIn = checkIn,
                firstName = patient?.firstName?.takeIf { it.isNotBlank() },
                now = now,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), TodayUiState())

    /** Called when the tab is opened, when the app comes back, and when the patient pulls down. */
    fun refresh() {
        if (local.value.refreshing) return
        local.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            launch { if (session.patient.value == null) session.refreshPatient() }
            val checkIn = async { fetchCheckIn() }
            val results = listOf(async { medicines.refresh() }, async { readings.refresh() }).map { it.await() }
            checkIn.await()
            local.update {
                it.copy(
                    refreshing = false,
                    offline = RefreshResult.NO_INTERNET in results,
                    serviceProblem = RefreshResult.SERVICE_PROBLEM in results,
                )
            }
        }
    }

    private suspend fun fetchCheckIn() {
        val result = checkIns.today()
        fetched.value = medicines.snapshot.map { it.today(clock.instant()).day }.first() to result
    }

    fun taken(doseId: String) = answer(doseId, DoseAnswer.TAKEN, null)

    fun askSkip(doseId: String) = local.update { it.copy(skipping = doseId) }

    fun cancelSkip() = local.update { it.copy(skipping = null) }

    fun skip(doseId: String, reason: SkipReason?) {
        cancelSkip()
        answer(doseId, DoseAnswer.SKIPPED, reason)
    }

    private fun answer(doseId: String, answer: DoseAnswer, reason: SkipReason?) {
        viewModelScope.launch {
            val result = medicines.answer(doseId, answer, reason)
            if (result == AnswerResult.Sent) local.update { it.copy(offline = false) }
            messageChannel.send(
                when (result) {
                    AnswerResult.Sent -> DoseMessage.Answered(doseId, answer, savedOnPhone = false)
                    AnswerResult.SavedOnPhone -> DoseMessage.Answered(doseId, answer, savedOnPhone = true)
                    is AnswerResult.Refused -> DoseMessage.Refused(result.message)
                },
            )
        }
    }

    fun undo(doseId: String) {
        viewModelScope.launch {
            messageChannel.send(
                when (val result = medicines.undo(doseId)) {
                    UndoResult.Done -> DoseMessage.Undone
                    UndoResult.NoInternet -> DoseMessage.UndoNeedsInternet
                    is UndoResult.NotAllowed -> DoseMessage.Refused(result.message)
                },
            )
        }
    }

    private companion object {
        const val TICK_MILLIS = 30_000L
        const val STOP_AFTER_MILLIS = 5_000L
    }
}
