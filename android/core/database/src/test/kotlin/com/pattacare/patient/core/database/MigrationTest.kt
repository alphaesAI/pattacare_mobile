package com.pattacare.patient.core.database

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * A phone with an earlier version of the app keeps its medicines and unsent answers after the
 * update. The old database is made from its saved layout (`schemas/.../1.json` and so on), and Room itself
 * checks the new layout when it opens the file.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun create(version: Int, name: String, more: (SQLiteDatabase) -> Unit = {}) {
        val layout = File("schemas/com.pattacare.patient.core.database.PattacareDatabase/$version.json").readText()
        val database = JSONObject(layout).getJSONObject("database")
        val file = context.getDatabasePath(name).also { it.parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = database.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
            }
            val setup = database.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL("INSERT INTO pending_answers VALUES ('d1', 'TAKEN', NULL, 5, 'WAITING', NULL)")
            more(db)
            db.version = version
        }
    }

    @Test
    fun `version 1 becomes the newest and keeps the unsent answers`() = update(from = 1)

    @Test
    fun `version 2 becomes the newest and keeps the unsent answers`() = update(from = 2)

    @Test
    fun `version 3 becomes the newest and keeps today's check-in`() = runTest {
        create(3, "checkin-3.db") {
            it.execSQL("INSERT INTO checkin VALUES (0, 20803, 'c1', 's1', '{}', '{\"PAIN\":4}', 6, 0)")
        }
        val db =
            Room.databaseBuilder(
                context,
                PattacareDatabase::class.java,
                "checkin-3.db",
            ).allowMainThreadQueries().build()

        assertEquals(
            CheckInEntity(0, 20803, "c1", "s1", "{}", """{"PAIN":4}""", 6, false, photoWaiting = false),
            db.checkInDao().saved().first(),
        )
        db.close()
    }

    private fun update(from: Int) = runTest {
        create(from, "migration-$from.db")
        val db =
            Room
                .databaseBuilder(context, PattacareDatabase::class.java, "migration-$from.db")
                .allowMainThreadQueries()
                .build()

        assertEquals(listOf("d1"), db.medicineDao().waiting().map { it.doseId })
        assertTrue(db.readingDao().readings().first().isEmpty())
        assertNull(db.checkInDao().saved().first())
        assertEquals(4, db.openHelper.readableDatabase.version)
        db.close()
    }
}
