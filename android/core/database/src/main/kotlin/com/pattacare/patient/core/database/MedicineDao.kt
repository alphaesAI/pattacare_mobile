package com.pattacare.patient.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MedicineDao {
    @Query("SELECT * FROM medicines ORDER BY position")
    fun medicines(): Flow<List<MedicineEntity>>

    @Query("SELECT * FROM medicines ORDER BY position")
    suspend fun medicinesNow(): List<MedicineEntity>

    @Query("SELECT * FROM schedule_info WHERE id = 0")
    fun info(): Flow<ScheduleInfoEntity?>

    @Query("SELECT * FROM schedule_info WHERE id = 0")
    suspend fun infoNow(): ScheduleInfoEntity?

    @Query("SELECT * FROM answers")
    fun answers(): Flow<List<AnswerEntity>>

    @Query("SELECT * FROM answers")
    suspend fun answersNow(): List<AnswerEntity>

    @Query("SELECT * FROM pending_answers")
    fun pending(): Flow<List<PendingAnswerEntity>>

    @Query("SELECT * FROM pending_answers WHERE state = 'WAITING' ORDER BY answered_at_ms")
    suspend fun waiting(): List<PendingAnswerEntity>

    @Query("SELECT * FROM pending_answers WHERE dose_id = :doseId")
    suspend fun pendingFor(doseId: String): PendingAnswerEntity?

    /** Replaces the whole list in one step, so the screen never sees half of it. */
    @Transaction
    suspend fun replaceMedicines(medicines: List<MedicineEntity>, info: ScheduleInfoEntity) {
        clearMedicines()
        insertMedicines(medicines)
        saveInfo(info)
    }

    /** Today's answers from the backend replace the ones saved for those doses. */
    @Transaction
    suspend fun replaceAnswers(doseIds: List<String>, answers: List<AnswerEntity>) {
        deleteAnswers(doseIds)
        upsertAnswers(answers)
    }

    @Upsert
    suspend fun upsertAnswers(answers: List<AnswerEntity>)

    @Query("DELETE FROM answers WHERE dose_id IN (:doseIds)")
    suspend fun deleteAnswers(doseIds: List<String>)

    /** Answers older than a few days are no longer shown, so they are not kept. */
    @Query("DELETE FROM answers WHERE answered_at_ms < :beforeMs")
    suspend fun deleteAnswersBefore(beforeMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePending(answer: PendingAnswerEntity)

    @Query("DELETE FROM pending_answers WHERE dose_id = :doseId")
    suspend fun deletePending(doseId: String)

    /** Answers that are too old for the backend, sent or not. */
    @Query("DELETE FROM pending_answers WHERE answered_at_ms < :beforeMs")
    suspend fun deletePendingBefore(beforeMs: Long)

    @Query("DELETE FROM medicines")
    suspend fun clearMedicines()

    @Insert
    suspend fun insertMedicines(medicines: List<MedicineEntity>)

    @Upsert
    suspend fun saveInfo(info: ScheduleInfoEntity)

    @Query("DELETE FROM schedule_info")
    suspend fun clearInfo()

    @Query("DELETE FROM answers")
    suspend fun clearAnswers()

    @Query("DELETE FROM pending_answers")
    suspend fun clearPending()

    /** Sign-out: nothing about the patient stays on the phone. */
    @Transaction
    suspend fun clearAll() {
        clearMedicines()
        clearInfo()
        clearAnswers()
        clearPending()
    }

    /** The sign-in ended by itself: only answers the backend does not have stay, if not too old. */
    @Transaction
    suspend fun clearExceptPending(since: Long) {
        clearMedicines()
        clearInfo()
        clearAnswers()
        deletePendingBefore(since)
    }
}
