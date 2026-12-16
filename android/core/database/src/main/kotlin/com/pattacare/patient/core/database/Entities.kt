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

/**
 * A reading the backend has saved. `type` and `source` are the names of the app's enums. A pulse
 * taken with a blood pressure or oxygen reading is kept in that reading's row.
 */
@Entity(tableName = "readings")
data class ReadingEntity(
    @PrimaryKey val id: String,
    val type: String,
    val main: Double,
    val bottom: Double?,
    val pulse: Double?,
    @ColumnInfo(name = "measured_at_ms") val measuredAtMs: Long,
    val source: String,
    @ColumnInfo(name = "out_of_range") val outOfRange: Boolean,
    @ColumnInfo(name = "delete_until_ms") val deleteUntilMs: Long?,
)

/**
 * A reading typed on this phone and not yet saved by the backend. `state` is WAITING (to be sent)
 * or REFUSED (the backend said no; `problem` holds its plain message). The ID is sent along, so
 * sending twice saves once.
 */
@Entity(tableName = "pending_readings")
data class PendingReadingEntity(
    @PrimaryKey @ColumnInfo(name = "client_id") val clientId: String,
    val type: String,
    val main: Double,
    val bottom: Double?,
    val pulse: Double?,
    @ColumnInfo(name = "measured_at_ms") val measuredAtMs: Long,
    @ColumnInfo(name = "saved_at_ms") val savedAtMs: Long,
    @ColumnInfo(name = "out_of_range") val outOfRange: Boolean,
    val state: String,
    val problem: String?,
)

/** The backend's limits and usual range for one number. `measure` is the name of the app's enum. */
@Entity(tableName = "reading_limits")
data class ReadingLimitEntity(
    @PrimaryKey val measure: String,
    val lowest: Double,
    val highest: Double,
    @ColumnInfo(name = "usual_low") val usualLow: Double?,
    @ColumnInfo(name = "usual_high") val usualHigh: Double?,
)

/** One row only: the rest of the backend's reading rules. */
@Entity(tableName = "reading_rules")
data class ReadingRulesEntity(
    @PrimaryKey val id: Int = 0,
    @ColumnInfo(name = "out_of_range_message") val outOfRangeMessage: String,
    @ColumnInfo(name = "max_age_days") val maxAgeDays: Int,
)

/** One row only: when the readings were last fetched. No row: never. */
@Entity(tableName = "reading_refresh")
data class ReadingRefreshEntity(
    @PrimaryKey val id: Int = 0,
    @ColumnInfo(name = "refreshed_at_ms") val refreshedAtMs: Long,
)

/**
 * One row only: the check-in of one day. While the patient answers, it holds the questions (the
 * backend's A2UI message) and the answers so far, so nothing is lost when the app is closed or
 * sending fails. Once the hospital has it, only `done` stays and the answers are removed.
 */
@Entity(tableName = "checkin")
data class CheckInEntity(
    @PrimaryKey val id: Int = 0,
    /** The day it is for, in the hospital's time zone (days since 1970). */
    @ColumnInfo(name = "epoch_day") val epochDay: Long,
    @ColumnInfo(name = "checkin_id") val checkInId: String,
    /** Made once on this phone, so sending twice saves once. */
    @ColumnInfo(name = "submission_id") val submissionId: String,
    val surface: String,
    /** A JSON object by question ID, exactly as it is sent. */
    val answers: String,
    @ColumnInfo(name = "surgery_day") val surgeryDay: Int?,
    val done: Boolean,
    /** The answers were received, and the wound photo of [submissionId] still has to be sent. */
    @ColumnInfo(name = "photo_waiting", defaultValue = "0") val photoWaiting: Boolean = false,
)
