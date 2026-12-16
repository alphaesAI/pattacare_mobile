package com.pattacare.patient.core.database

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [
        MedicineEntity::class,
        ScheduleInfoEntity::class,
        AnswerEntity::class,
        PendingAnswerEntity::class,
        ReadingEntity::class,
        PendingReadingEntity::class,
        ReadingLimitEntity::class,
        ReadingRulesEntity::class,
        ReadingRefreshEntity::class,
        CheckInEntity::class,
    ],
    version = 4,
    // Version 2 only adds the reading tables, version 3 the check-in table and version 4 one column
    // in it, so Room writes the migrations from the saved layouts.
    autoMigrations =
    [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
    exportSchema = true,
)
abstract class PattacareDatabase : RoomDatabase() {
    abstract fun medicineDao(): MedicineDao

    abstract fun readingDao(): ReadingDao

    abstract fun checkInDao(): CheckInDao
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    /**
     * In the app's private storage, which only this app can read, on a phone whose storage is
     * encrypted (every phone from Android 10, and almost all from 9). App backups are off.
     */
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): PattacareDatabase =
        Room.databaseBuilder(context, PattacareDatabase::class.java, "pattacare.db").build()

    @Provides
    fun medicineDao(database: PattacareDatabase): MedicineDao = database.medicineDao()

    @Provides
    fun readingDao(database: PattacareDatabase): ReadingDao = database.readingDao()

    @Provides
    fun checkInDao(database: PattacareDatabase): CheckInDao = database.checkInDao()
}
