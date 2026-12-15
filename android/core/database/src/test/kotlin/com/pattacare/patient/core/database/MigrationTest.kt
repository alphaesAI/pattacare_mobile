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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * A phone with the first version of the app keeps its medicines and unsent answers after the
 * update. The old database is made from its saved layout (`schemas/.../1.json`), and Room itself
 * checks the new layout when it opens the file.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun createVersion1(name: String) {
        val layout = File("schemas/com.pattacare.patient.core.database.PattacareDatabase/1.json").readText()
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
            db.version = 1
        }
    }

    @Test
    fun `version 1 becomes version 2 and keeps the unsent answers`() = runTest {
        createVersion1("migration-test.db")
        val db =
            Room
                .databaseBuilder(context, PattacareDatabase::class.java, "migration-test.db")
                .allowMainThreadQueries()
                .build()

        assertEquals(listOf("d1"), db.medicineDao().waiting().map { it.doseId })
        assertTrue(db.readingDao().readings().first().isEmpty())
        assertEquals(2, db.openHelper.readableDatabase.version)
        db.close()
    }
}
