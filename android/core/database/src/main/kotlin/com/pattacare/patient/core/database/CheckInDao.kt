package com.pattacare.patient.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CheckInDao {
    @Query("SELECT * FROM checkin WHERE id = 0")
    fun saved(): Flow<CheckInEntity?>

    @Upsert
    suspend fun save(checkIn: CheckInEntity)

    /** The photo was sent, or the patient goes on without it. */
    @Query("UPDATE checkin SET photo_waiting = 0, submission_id = '' WHERE done = 1")
    suspend fun photoNoLongerWaits()

    /** Sign-out, or a new day: yesterday's answers are never sent as today's. */
    @Query("DELETE FROM checkin")
    suspend fun clear()
}
