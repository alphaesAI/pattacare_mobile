package com.pattacare.patient.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** One prescription from `GET /v1/medicines`. Times are "HH:MM" joined by commas. */
@Entity(tableName = "medicines")
data class MedicineEntity(
    @PrimaryKey val id: String,
    val name: String,
    val dose: String?,
    val instructions: String?,
    @ColumnInfo(name = "as_needed") val asNeeded: Boolean,
    val times: String,
    val reminders: Boolean,
    @ColumnInfo(name = "starts_ms") val startsMs: Long?,
    @ColumnInfo(name = "ends_ms") val endsMs: Long?,
    /** The backend's order, kept for the "All my medicines" list. */
    val position: Int,
)

/** One row only: the hospital's time zone and when the list was last fetched. */
@Entity(tableName = "schedule_info")
data class ScheduleInfoEntity(
    @PrimaryKey val id: Int = 0,
    val zone: String,
    @ColumnInfo(name = "refreshed_at_ms") val refreshedAtMs: Long,
)

/** An answer the backend has recorded. `answer` is TAKEN or SKIPPED. */
@Entity(tableName = "answers")
data class AnswerEntity(
    @PrimaryKey @ColumnInfo(name = "dose_id") val doseId: String,
    val answer: String,
    @ColumnInfo(name = "answered_at_ms") val answeredAtMs: Long,
    @ColumnInfo(name = "skip_reason") val skipReason: String?,
)

/**
 * An answer given on this phone and not yet confirmed by the backend. `state` is WAITING (to be
 * sent) or REFUSED (the backend said no; `problem` holds its plain message).
 */
@Entity(tableName = "pending_answers")
data class PendingAnswerEntity(
    @PrimaryKey @ColumnInfo(name = "dose_id") val doseId: String,
    val answer: String,
    @ColumnInfo(name = "skip_reason") val skipReason: String?,
    @ColumnInfo(name = "answered_at_ms") val answeredAtMs: Long,
    val state: String,
    val problem: String?,
)
