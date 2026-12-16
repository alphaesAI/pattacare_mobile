package com.pattacare.patient.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CheckInDaoTest {
    private val db =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PattacareDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val dao = db.checkInDao()

    @After
    fun close() = db.close()

    @Test
    fun `there is one check-in, and sign-out removes it`() = runTest {
        val first = CheckInEntity(0, 1, "c1", "s1", "{}", "{}", null, false)
        dao.save(first)
        val second = first.copy(checkInId = "c2", surgeryDay = 6)
        dao.save(second)
        assertEquals(second, dao.saved().first())

        // Only a check-in whose answers were received has a photo that waits.
        dao.photoNoLongerWaits()
        assertEquals(second, dao.saved().first())
        dao.save(second.copy(done = true, photoWaiting = true))
        dao.photoNoLongerWaits()
        assertEquals(second.copy(done = true, submissionId = ""), dao.saved().first())

        dao.clear()
        assertNull(dao.saved().first())
    }
}
