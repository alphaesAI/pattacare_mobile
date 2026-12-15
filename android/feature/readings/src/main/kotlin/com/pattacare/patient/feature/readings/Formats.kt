package com.pattacare.patient.feature.readings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)

/** "Sun 13": short, so a week of days fits on three lines. */
private val SHORT_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)
private val LONG_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

internal val ReadingType.icon: Int
    get() =
        when (this) {
            ReadingType.BLOOD_PRESSURE -> PattacareIcons.HeartPulse
            ReadingType.OXYGEN -> PattacareIcons.Drop
            ReadingType.PULSE -> PattacareIcons.Pulse
            ReadingType.WEIGHT -> PattacareIcons.Scale
        }

internal val ReadingType.label: Int
    get() =
        when (this) {
            ReadingType.BLOOD_PRESSURE -> R.string.readings_blood_pressure
            ReadingType.OXYGEN -> R.string.readings_oxygen
            ReadingType.PULSE -> R.string.readings_pulse
            ReadingType.WEIGHT -> R.string.readings_weight
        }

internal val ReadingType.unit: Int
    get() =
        when (this) {
            ReadingType.BLOOD_PRESSURE -> R.string.readings_unit_mmhg
            ReadingType.OXYGEN -> R.string.readings_unit_percent
            ReadingType.PULSE -> R.string.readings_unit_beats
            ReadingType.WEIGHT -> R.string.readings_unit_kg
        }

/** "97", or "70.5": one decimal only when there is one. */
internal fun number(value: Double): String {
    val tenths = (value * 10).roundToLong()
    return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}

/** "128/82" for blood pressure, otherwise one number. */
internal fun ReadingValues.text(): String = listOfNotNull(main, bottom).joinToString("/") { number(it) }

@Composable
internal fun valueWithUnit(type: ReadingType, values: ReadingValues): String = if (type == ReadingType.OXYGEN) {
    stringResource(R.string.readings_with_percent, values.text())
} else {
    stringResource(R.string.readings_with_unit, values.text(), stringResource(type.unit))
}

internal fun timeText(at: Instant, zone: ZoneId): String = TIME.format(at.atZone(zone))

internal fun longDay(day: LocalDate): String = LONG_DAY.format(day)

/** "Today, 08:15", "Yesterday, 08:15", or only "13 December" unless [always] needs the time. */
@Composable
internal fun whenText(at: Instant, now: Instant, zone: ZoneId, always: Boolean = false): String {
    val day = at.atZone(zone).toLocalDate()
    val today = now.atZone(zone).toLocalDate()
    return when {
        day == today -> stringResource(R.string.readings_today_at, timeText(at, zone))
        day == today.minusDays(1) -> stringResource(R.string.readings_yesterday_at, timeText(at, zone))
        always -> stringResource(R.string.readings_day_at, DAY.format(day), timeText(at, zone))
        else -> DAY.format(day)
    }
}

@Composable
internal fun dayText(day: LocalDate, today: LocalDate, short: Boolean = false): String = when (day) {
    today -> stringResource(R.string.readings_today)
    today.minusDays(1) -> stringResource(R.string.readings_yesterday)
    else -> if (short) SHORT_DAY.format(day) else longDay(day)
}
