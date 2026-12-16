package com.pattacare.patient.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingDao {
    @Query("SELECT * FROM readings")
    fun readings(): Flow<List<ReadingEntity>>

    @Query("SELECT * FROM pending_readings")
    fun pending(): Flow<List<PendingReadingEntity>>

    @Query("SELECT * FROM reading_limits")
    fun limits(): Flow<List<ReadingLimitEntity>>

    @Query("SELECT * FROM reading_rules WHERE id = 0")
    fun rules(): Flow<ReadingRulesEntity?>

    @Query("SELECT * FROM reading_refresh WHERE id = 0")
    fun refreshed(): Flow<ReadingRefreshEntity?>

    @Query("SELECT * FROM pending_readings WHERE state = 'WAITING' ORDER BY saved_at_ms LIMIT 1")
    suspend fun nextWaiting(): PendingReadingEntity?

    @Query("SELECT * FROM pending_readings WHERE client_id = :clientId")
    suspend fun pendingFor(clientId: String): PendingReadingEntity?

    /** Replaces the whole list in one step, so the screen never sees half of it. */
    @Transaction
    suspend fun replaceReadings(readings: List<ReadingEntity>, refresh: ReadingRefreshEntity) {
        clearReadings()
        upsertReadings(readings)
        saveRefresh(refresh)
    }

    @Transaction
    suspend fun replaceRules(limits: List<ReadingLimitEntity>, rules: ReadingRulesEntity) {
        clearLimits()
        insertLimits(limits)
        saveRules(rules)
    }

    /** The backend saved it: from "waiting" to "saved" in one step, so it is never shown twice. */
    @Transaction
    suspend fun markSaved(clientId: String, reading: ReadingEntity?) {
        deletePending(clientId)
        if (reading != null) upsertReadings(listOf(reading))
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePending(reading: PendingReadingEntity)

    @Query("DELETE FROM pending_readings WHERE client_id = :clientId")
    suspend fun deletePending(clientId: String)

    @Query("DELETE FROM readings WHERE id = :id")
    suspend fun deleteReading(id: String)

    @Upsert
    suspend fun upsertReadings(readings: List<ReadingEntity>)

    @Upsert
    suspend fun saveRefresh(refresh: ReadingRefreshEntity)

    @Insert
    suspend fun insertLimits(limits: List<ReadingLimitEntity>)

    @Upsert
    suspend fun saveRules(rules: ReadingRulesEntity)

    @Query("DELETE FROM readings")
    suspend fun clearReadings()

    @Query("DELETE FROM pending_readings")
    suspend fun clearPending()

    @Query("DELETE FROM pending_readings WHERE saved_at_ms < :beforeMs")
    suspend fun deletePendingBefore(beforeMs: Long)

    @Query("DELETE FROM reading_limits")
    suspend fun clearLimits()

    @Query("DELETE FROM reading_rules")
    suspend fun clearRules()

    @Query("DELETE FROM reading_refresh")
    suspend fun clearRefresh()

    /** Sign-out: nothing about the patient stays on the phone. */
    @Transaction
    suspend fun clearAll() {
        clearReadings()
        clearPending()
        clearLimits()
        clearRules()
        clearRefresh()
    }

    /** The sign-in ended by itself: only readings the backend does not have stay, if not too old. */
    @Transaction
    suspend fun clearExceptPending(since: Long) {
        clearReadings()
        clearLimits()
        clearRules()
        clearRefresh()
        deletePendingBefore(since)
    }
}
