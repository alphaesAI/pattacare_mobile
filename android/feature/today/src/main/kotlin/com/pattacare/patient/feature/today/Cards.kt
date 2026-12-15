package com.pattacare.patient.feature.today

import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.medicines.MedicinesToday
import com.pattacare.patient.core.model.Dose
import com.pattacare.patient.core.model.DoseRules
import com.pattacare.patient.core.model.DoseStatus
import java.time.LocalTime

/** What the medicine card shows. */
sealed interface MedicineCard {
    /**
     * A dose whose time has come and that has no answer. [others] are the other doses like it, and
     * [sameTime] says that all of them are for the same time.
     */
    data class Answer(val dose: Dose, val others: Int, val sameTime: Boolean, val next: LocalTime?) : MedicineCard

    /** Nothing to answer now. [answered]: at least one dose of today was answered. */
    data class Next(val dose: Dose, val others: Int, val answered: Boolean) : MedicineCard

    data class AllAnswered(val tomorrow: LocalTime?) : MedicineCard

    /** There are medicines, but none has a time today. */
    data class NoDoses(val tomorrow: LocalTime?) : MedicineCard

    data object NoMedicines : MedicineCard

    /** The list was never fetched. "No medicines" would be wrong. */
    data object NotLoaded : MedicineCard
}

internal fun MedicinesToday.card(): MedicineCard {
    if (medicines.isEmpty()) return if (refreshedAt == null) MedicineCard.NotLoaded else MedicineCard.NoMedicines
    val open = toAnswer()
    val coming = doses.filter { it.status == DoseStatus.UPCOMING }
    val next = coming.firstOrNull()
    // The dose due now comes first, then the latest one that was not answered.
    val first = open.firstOrNull { it.status == DoseStatus.DUE } ?: open.lastOrNull()?.let { last ->
        open.first { it.at == last.at }
    }
    return when {
        first != null ->
            MedicineCard.Answer(
                first,
                open.size - 1,
                open.all {
                    it.at == first.at
                },
                next?.at?.atZone(zone)?.toLocalTime(),
            )

        next != null -> MedicineCard.Next(next, coming.count { it.at == next.at } - 1, doses.any { it.answer != null })

        doses.isNotEmpty() -> MedicineCard.AllAnswered(tomorrow())

        else -> MedicineCard.NoDoses(tomorrow())
    }
}

/** Doses whose time has come and that can still be answered today. */
internal fun MedicinesToday.toAnswer(): List<Dose> =
    doses.filter { it.canAnswer && (it.status == DoseStatus.DUE || it.status == DoseStatus.MISSED) }

private fun MedicinesToday.tomorrow(): LocalTime? =
    DoseRules.dosesOn(medicines, day.plusDays(1), zone).firstOrNull()?.second?.atZone(zone)?.toLocalTime()

/** The line that matters most, under the greeting. */
sealed interface Headline {
    data class ToDo(val count: Int) : Headline

    data object DoneForNow : Headline

    data object DoneForToday : Headline

    data object Nothing : Headline
}

/** Null when the phone does not know enough: it never says "all done" by guessing. */
internal fun headline(medicines: MedicinesToday?, checkIn: CheckInToday?): Headline? {
    val card = medicines?.card()
    val count = (medicines?.toAnswer()?.size ?: 0) + (if (checkIn is CheckInToday.Ready) 1 else 0)
    val checkInDone = checkIn is CheckInToday.Done
    return when {
        count > 0 -> Headline.ToDo(count)
        card == null || card == MedicineCard.NotLoaded -> null
        !checkInDone && checkIn !is CheckInToday.None -> null
        card is MedicineCard.Next -> if (card.answered || checkInDone) Headline.DoneForNow else Headline.Nothing
        card is MedicineCard.AllAnswered || checkInDone -> Headline.DoneForToday
        else -> Headline.Nothing
    }
}
