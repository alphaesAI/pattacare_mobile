package com.pattacare.patient.core.database

import android.content.Context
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
    entities = [MedicineEntity::class, ScheduleInfoEntity::class, AnswerEntity::class, PendingAnswerEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class PattacareDatabase : RoomDatabase() {
    abstract fun medicineDao(): MedicineDao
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
}
