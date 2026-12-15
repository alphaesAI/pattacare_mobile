package com.pattacare.patient.feature.today

import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.medicines.PendingAnswer
import com.pattacare.patient.core.data.medicines.today
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.DoseRules
import com.pattacare.patient.core.model.RecordedAnswer
import com.pattacare.patient.core.model.Sending
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class CardsTest {
    private val both = snapshot(AMOXICILLIN, PARACETAMOL)
    private val none = CheckInToday.None(null)
    private val done = CheckInToday.Done(6)

    private fun answer(card: MedicineCard) = card as MedicineCard.Answer

    @Test
    fun `before the first dose, the next one is shown without asking for an answer`() {
        // From 06:00 the 08:00 dose could be recorded, but nothing has to be done yet.
        val card = both.today(at("07:00")).card() as MedicineCard.Next

        assertEquals("Amoxicillin 500 mg", card.dose.medicine.name)
        assertEquals(false, card.answered)
        assertEquals(Headline.Nothing, headline(both.today(at("07:00")), none))
    }

    @Test
    fun `a dose is asked for from its time until it is answered`() {
        val card = answer(both.today(at("08:00")).card())

        assertEquals(at("08:00"), card.dose.at)
        assertEquals(0, card.others)
        assertEquals(LocalTime.of(13, 0), card.next)
        assertEquals(Headline.ToDo(1), headline(both.today(at("08:00")), none))
        assertEquals(Headline.ToDo(2), headline(both.today(at("08:00")), ready()))

        val after = both.copy(answers = mapOf(taken(AMOXICILLIN, "08:00"))).today(at("08:10"))
        assertEquals("Paracetamol 650 mg", (after.card() as MedicineCard.Next).dose.medicine.name)
        assertEquals(Headline.DoneForNow, headline(after, done))
    }

    @Test
    fun `a dose due now comes before one that was missed`() {
        val card = answer(both.today(at("13:05")).card())

        assertEquals("Paracetamol 650 mg", card.dose.medicine.name)
        assertEquals(1, card.others)
        assertEquals(false, card.sameTime)
    }

    @Test
    fun `of two doses due now, the earlier one comes first`() {
        val close = snapshot(AMOXICILLIN, medicine("mr-3", "Pantoprazole 40 mg", "08:30"))
        val card = answer(close.today(at("08:40")).card())

        assertEquals("Amoxicillin 500 mg", card.dose.medicine.name)
        assertEquals(false, card.sameTime)
    }

    @Test
    fun `without a dose due now, the latest missed one is asked for`() {
        val card = answer(both.today(at("19:00")).card())

        assertEquals("Paracetamol 650 mg", card.dose.medicine.name)
        assertEquals(1, card.others)
    }

    @Test
    fun `medicines at the same time are counted`() {
        val two = snapshot(AMOXICILLIN, medicine("mr-3", "Pantoprazole 40 mg", "08:00"))
        val card = answer(two.today(at("08:05")).card())

        assertEquals("Amoxicillin 500 mg", card.dose.medicine.name)
        assertEquals(1, card.others)
        assertEquals(true, card.sameTime)
        assertEquals(Headline.ToDo(2), headline(two.today(at("08:05")), none))
    }

    @Test
    fun `the last answer of the day gives tomorrow's first dose`() {
        val answers = mapOf(taken(AMOXICILLIN, "08:00"), taken(PARACETAMOL, "13:00"), taken(AMOXICILLIN, "20:00"))
        val evening = both.copy(answers = answers).today(at("20:10"))

        assertEquals(MedicineCard.AllAnswered(LocalTime.of(8, 0)), evening.card())
        assertEquals(Headline.DoneForToday, headline(evening, done))
        assertEquals(Headline.ToDo(1), headline(evening, ready()))
    }

    @Test
    fun `an answer the backend refused must be given again`() {
        val id = DoseRules.doseId("mr-1", at("08:00"))
        val refused = PendingAnswer(RecordedAnswer(DoseAnswer.TAKEN, at("08:01"), null), Sending.REFUSED, "Why.")
        val card = answer(both.copy(pending = mapOf(id to refused)).today(at("08:05")).card())

        assertEquals("Why.", card.dose.sendProblem)
    }

    @Test
    fun `no medicines is only said when the list was fetched`() {
        val never = snapshot(refreshedAt = null).today(at("08:00"))

        assertEquals(MedicineCard.NotLoaded, never.card())
        assertNull(headline(never, done))
        assertEquals(MedicineCard.NoMedicines, snapshot().today(at("08:00")).card())
        assertEquals(Headline.Nothing, headline(snapshot().today(at("08:00")), none))
        assertEquals(Headline.DoneForToday, headline(snapshot().today(at("08:00")), done))
    }

    @Test
    fun `medicines without a time today are not called answered`() {
        val whenNeeded = snapshot(medicine("mr-9", "Ibuprofen 400 mg")).today(at("08:00"))

        assertEquals(MedicineCard.NoDoses(null), whenNeeded.card())
        assertEquals(Headline.Nothing, headline(whenNeeded, none))
    }

    @Test
    fun `it is never called done while the check-in is not known`() {
        val answered = both.copy(answers = mapOf(taken(AMOXICILLIN, "08:00"))).today(at("08:10"))

        for (unknown in listOf(
            null,
            CheckInToday.NoInternet,
            CheckInToday.ServiceProblem(null),
            CheckInToday.CannotShow(null),
        )) {
            assertNull(headline(answered, unknown))
        }
    }
}
