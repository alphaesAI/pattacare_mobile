package com.pattacare.patient.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.designsystem.component.StatusTag
import com.pattacare.patient.core.designsystem.theme.LocalExtraColors
import com.pattacare.patient.core.model.LatestReading
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.ReadingValues
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.latest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
private val LONG_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

val ReadingType.icon: Int
    get() =
        when (this) {
            ReadingType.BLOOD_PRESSURE -> PattacareIcons.HeartPulse
            ReadingType.OXYGEN -> PattacareIcons.Drop
            ReadingType.PULSE -> PattacareIcons.Pulse
            ReadingType.WEIGHT -> PattacareIcons.Scale
        }

val ReadingType.label: Int
    get() =
        when (this) {
            ReadingType.BLOOD_PRESSURE -> R.string.ui_blood_pressure
            ReadingType.OXYGEN -> R.string.ui_oxygen
            ReadingType.PULSE -> R.string.ui_pulse
            ReadingType.WEIGHT -> R.string.ui_weight
        }

val ReadingType.unit: Int
    get() =
        when (this) {
            ReadingType.BLOOD_PRESSURE -> R.string.ui_unit_mmhg
            ReadingType.OXYGEN -> R.string.ui_unit_percent
            ReadingType.PULSE -> R.string.ui_unit_beats
            ReadingType.WEIGHT -> R.string.ui_unit_kg
        }

/** "97", or "70.5": one decimal only when there is one. */
fun number(value: Double): String {
    val tenths = (value * 10).roundToLong()
    return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}

/** "128/82" for blood pressure, otherwise one number. */
fun ReadingValues.text(): String = listOfNotNull(main, bottom).joinToString("/") { number(it) }

fun timeText(at: Instant, zone: ZoneId): String = TIME.format(at.atZone(zone))

fun longDay(day: LocalDate): String = LONG_DAY.format(day)

/** "Today, 08:15", "Yesterday, 08:15", or only "13 December" unless [always] needs the time. */
@Composable
fun whenText(at: Instant, now: Instant, zone: ZoneId, always: Boolean = false): String {
    val day = at.atZone(zone).toLocalDate()
    val today = now.atZone(zone).toLocalDate()
    return when {
        day == today -> stringResource(R.string.ui_today_at, timeText(at, zone))
        day == today.minusDays(1) -> stringResource(R.string.ui_yesterday_at, timeText(at, zone))
        always -> stringResource(R.string.ui_day_at, DAY.format(day), timeText(at, zone))
        else -> DAY.format(day)
    }
}

/** The width two cards need next to each other, at the normal text size. */
private val TWO_CARDS = 240.dp

/** The width two cards need with their normal margins and number size. */
private val TWO_LARGE_CARDS = 290.dp

/**
 * Two cards in a row, or one when the number would not fit: a blood pressure must never break into
 * "165/9" and "5". [color] must differ from what the cards stand on.
 */
@Composable
fun LatestCards(
    latest: Map<ReadingType, LatestReading?>,
    now: Instant,
    zone: ZoneId,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) = BoxWithConstraints {
    val room = maxWidth / LocalDensity.current.fontScale
    val columns = if (room < TWO_CARDS) 1 else 2
    val small = columns == 2 && room < TWO_LARGE_CARDS
    val card = Modifier.background(color, RoundedCornerShape(16.dp)).padding(if (small) 10.dp else 14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        latest.entries.chunked(columns).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (type, reading) ->
                    LatestCard(type, reading, now, zone, small, Modifier.weight(1f).fillMaxHeight().then(card))
                }
            }
        }
    }
}

@Composable
private fun LatestCard(
    type: ReadingType,
    latest: LatestReading?,
    now: Instant,
    zone: ZoneId,
    small: Boolean,
    modifier: Modifier,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier
            // A screen reader reads the whole card in one go.
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(type.icon, size = 28)
            Text(stringResource(type.label), style = MaterialTheme.typography.titleSmall)
        }
        if (latest == null) {
            Text(
                stringResource(R.string.ui_no_reading),
                style = MaterialTheme.typography.bodyMedium,
                color = quiet,
            )
            return@Column
        }
        // In a narrow card the unit goes below the number, and never breaks into letters.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                latest.values.text(),
                style = with(MaterialTheme.typography) { if (small) headlineSmall else headlineMedium },
                fontWeight = FontWeight.Bold,
                softWrap = false,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                stringResource(type.unit),
                style = MaterialTheme.typography.bodyMedium,
                color = quiet,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Text(
            whenText(latest.reading.measuredAt, now, zone),
            style = MaterialTheme.typography.bodyMedium,
            color = quiet,
        )
        if (latest.reading.sending == Sending.WAITING) WaitingTag()
    }
}

@Composable
fun WaitingTag(modifier: Modifier = Modifier) {
    val extra = LocalExtraColors.current
    StatusTag(
        stringResource(R.string.ui_status_waiting),
        extra.infoContainer,
        extra.info,
        modifier,
        PattacareIcons.Cloud,
    )
}
