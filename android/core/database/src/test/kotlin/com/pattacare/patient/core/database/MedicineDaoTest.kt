package com.pattacare.patient.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MedicineDaoTest {
    private val db =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PattacareDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val dao = db.medicineDao()

    @After
    fun close() = db.close()

    private fun medicine(id: String, position: Int) =
        MedicineEntity(id, "Medicine $id", null, null, false, "08:00", true, null, null, position)

    private fun pending(doseId: String, state: String = "WAITING", at: Long = 1) =
        PendingAnswerEntity(doseId, "TAKEN", null, at, state, null)

    @Test
    fun `a new list replaces the old one and keeps the backend's order`() = runTest {
        dao.replaceMedicines(
            listOf(medicine("a", 0), medicine("b", 1)),
            ScheduleInfoEntity(zone = "Asia/Kolkata", refreshedAtMs = 1),
        )
        dao.replaceMedicines(
            listOf(medicine("c", 1), medicine("b", 0)),
            ScheduleInfoEntity(zone = "Asia/Kolkata", refreshedAtMs = 2),
        )

        assertEquals(listOf("b", "c"), dao.medicines().first().map { it.id })
        assertEquals(2L, dao.infoNow()?.refreshedAtMs)
    }

    @Test
    fun `only waiting answers are sent, oldest first`() = runTest {
        dao.savePending(pending("d2", at = 2))
        dao.savePending(pending("d1", at = 1))
        dao.savePending(pending("d3", state = "REFUSED"))

        assertEquals(listOf("d1", "d2"), dao.waiting().map { it.doseId })
    }

    @Test
    fun `answers from the backend replace those for the same doses only`() = runTest {
        dao.upsertAnswers(listOf(AnswerEntity("d1", "TAKEN", 1, null), AnswerEntity("old", "SKIPPED", 1, "forgot")))

        dao.replaceAnswers(listOf("d1", "d2"), listOf(AnswerEntity("d2", "TAKEN", 2, null)))

        assertEquals(setOf("old", "d2"), dao.answersNow().map { it.doseId }.toSet())
    }

    @Test
    fun `sign-out leaves nothing behind`() = runTest {
        dao.replaceMedicines(listOf(medicine("a", 0)), ScheduleInfoEntity(zone = "Asia/Kolkata", refreshedAtMs = 1))
        dao.upsertAnswers(listOf(AnswerEntity("d1", "TAKEN", 1, null)))
        dao.savePending(pending("d2"))

        dao.clearAll()

        assertTrue(dao.medicinesNow().isEmpty())
        assertNull(dao.infoNow())
        assertTrue(dao.answersNow().isEmpty())
        assertTrue(dao.waiting().isEmpty())
    }

    @Test
    fun `when the sign-in ends, only answers not sent yet and not too old stay`() = runTest {
        dao.replaceMedicines(listOf(medicine("a", 0)), ScheduleInfoEntity(zone = "Asia/Kolkata", refreshedAtMs = 1))
        dao.upsertAnswers(listOf(AnswerEntity("d1", "TAKEN", 9, null)))
        dao.savePending(pending("old", at = 4))
        dao.savePending(pending("new", at = 5))

        dao.clearExceptPending(since = 5)

        assertEquals(listOf("new"), dao.pending().first().map { it.doseId })
        assertTrue(dao.medicinesNow().isEmpty() && dao.answersNow().isEmpty())
        assertNull(dao.infoNow())
    }
}
