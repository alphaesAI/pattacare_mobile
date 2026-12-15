package com.pattacare.patient.feature.readings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.ui.longDay
import com.pattacare.patient.core.ui.text
import com.pattacare.patient.core.ui.unit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/** "Sun 13": short, so a week of days fits on three lines. */
private val SHORT_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)

@Composable
internal fun valueWithUnit(type: ReadingType, values: ReadingValues): String = if (type == ReadingType.OXYGEN) {
    stringResource(R.string.readings_with_percent, values.text())
} else {
    stringResource(R.string.readings_with_unit, values.text(), stringResource(type.unit))
}

@Composable
internal fun dayText(day: LocalDate, today: LocalDate, short: Boolean = false): String = when (day) {
    today -> stringResource(R.string.readings_today)
    today.minusDays(1) -> stringResource(R.string.readings_yesterday)
    else -> if (short) SHORT_DAY.format(day) else longDay(day)
}
