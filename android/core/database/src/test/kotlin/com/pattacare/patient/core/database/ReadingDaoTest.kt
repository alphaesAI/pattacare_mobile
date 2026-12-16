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
class ReadingDaoTest {
    private val db =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PattacareDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val dao = db.readingDao()

    @After
    fun close() = db.close()

    private fun reading(id: String) = ReadingEntity(id, "WEIGHT", 70.0, null, null, 1, "MANUAL", false, null)

    private fun pending(id: String, state: String = "WAITING", at: Long = 1) =
        PendingReadingEntity(id, "WEIGHT", 70.0, null, null, 1, at, false, state, null)

    @Test
    fun `waiting readings are sent oldest first, refused ones never`() = runTest {
        dao.savePending(pending("c2", at = 2))
        dao.savePending(pending("c1", at = 1))
        dao.savePending(pending("c0", state = "REFUSED", at = 0))

        assertEquals("c1", dao.nextWaiting()?.clientId)
        dao.markSaved("c1", reading("r1"))
        assertEquals("c2", dao.nextWaiting()?.clientId)
        assertEquals(listOf("r1"), dao.readings().first().map { it.id })
    }

    @Test
    fun `a new list replaces the old one and keeps what is waiting`() = runTest {
        dao.savePending(pending("c1"))
        dao.replaceReadings(listOf(reading("a"), reading("b")), ReadingRefreshEntity(0, 1))
        dao.replaceReadings(listOf(reading("b")), ReadingRefreshEntity(0, 2))

        assertEquals(listOf("b"), dao.readings().first().map { it.id })
        assertEquals(2L, dao.refreshed().first()?.refreshedAtMs)
        assertEquals("c1", dao.nextWaiting()?.clientId)
    }

    @Test
    fun `sign-out leaves nothing behind`() = runTest {
        dao.replaceReadings(listOf(reading("a")), ReadingRefreshEntity(0, 1))
        dao.replaceRules(
            listOf(ReadingLimitEntity("WEIGHT", 2.0, 300.0, null, null)),
            ReadingRulesEntity(0, "M.", 7),
        )
        dao.savePending(pending("c1"))

        dao.clearAll()

        assertTrue(dao.readings().first().isEmpty())
        assertTrue(dao.pending().first().isEmpty())
        assertTrue(dao.limits().first().isEmpty())
        assertNull(dao.rules().first())
        assertNull(dao.refreshed().first())
    }

    @Test
    fun `when the sign-in ends, only readings not sent yet and not too old stay`() = runTest {
        dao.replaceReadings(listOf(reading("a")), ReadingRefreshEntity(0, 1))
        dao.replaceRules(emptyList(), ReadingRulesEntity(0, "M.", 7))
        dao.savePending(pending("old").copy(savedAtMs = 4))
        dao.savePending(pending("new").copy(savedAtMs = 5))

        dao.clearExceptPending(since = 5)

        assertEquals(listOf("new"), dao.pending().first().map { it.clientId })
        assertTrue(dao.readings().first().isEmpty())
        assertNull(dao.rules().first())
        assertNull(dao.refreshed().first())
    }
}
