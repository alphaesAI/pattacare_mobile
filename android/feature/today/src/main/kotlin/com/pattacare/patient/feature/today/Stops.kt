package com.pattacare.patient.feature.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.readings.ReadingsSnapshot
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.SecondaryButton
import com.pattacare.patient.core.designsystem.theme.PattacareRed
import com.pattacare.patient.core.model.Dose
import com.pattacare.patient.core.model.DoseStatus
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.Sending
import com.pattacare.patient.core.model.latest
import com.pattacare.patient.core.ui.LatestCards
import com.pattacare.patient.core.ui.largeText
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val STEP_GAP = 16.dp
private val STOP_SIZE = 38.dp
private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal enum class StopKind { NOW, DONE, PLAIN }

/** One stop on the road. The ring and the tick only repeat what the words on the card say. */
@Composable
internal fun Stop(kind: StopKind, last: Boolean = false, card: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val road = if (kind == StopKind.DONE) colors.primary else colors.outlineVariant
    Row(
        Modifier.drawBehind {
            if (last) return@drawBehind
            val middle = STOP_SIZE.toPx() / 2
            val end = size.height + STEP_GAP.toPx() + middle
            drawLine(road, Offset(middle, middle), Offset(middle, end), 14.dp.toPx())
        },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Canvas(Modifier.size(STOP_SIZE)) {
            val (ring, radius) = if (kind == StopKind.PLAIN) colors.primary to 8.dp else colors.primary to 16.dp
            drawCircle(colors.surface, radius.toPx())
            drawCircle(
                if (kind == StopKind.NOW) PattacareRed else ring,
                radius.toPx(),
                style = Stroke(5.dp.toPx()),
            )
            if (kind == StopKind.DONE) {
                val tick =
                    Path().apply {
                        moveTo(12.dp.toPx(), 19.5.dp.toPx())
                        relativeLineTo(5.dp.toPx(), 5.dp.toPx())
                        relativeLineTo(9.dp.toPx(), -10.dp.toPx())
                    }
                val line = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawPath(tick, colors.primary, style = line)
            }
        }
        Surface(
            Modifier.weight(1f),
            shape = RoundedCornerShape(24.dp),
            color = colors.surface,
            border = BorderStroke(2.dp, if (kind == StopKind.NOW) colors.primary else colors.outlineVariant),
            content = card,
        )
    }
}

@Composable
private fun CardColumn(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)

/** The picture, and the words next to it. With very large text the words need the whole width. */
@Composable
private fun Head(
    over: String,
    title: String,
    below: String? = null,
    overColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    picture: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (picture != null && !largeText()) picture()
        Column(Modifier.weight(1f)) {
            Text(over, style = MaterialTheme.typography.titleSmall, color = overColor)
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (below != null) {
                Text(
                    below,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun MedicineStop(card: MedicineCard, zone: ZoneId, loading: Boolean, actions: TodayActions) {
    val medicines = stringResource(R.string.today_medicines)
    CardColumn {
        when (card) {
            is MedicineCard.Answer -> AnswerDose(card, zone, actions)

            is MedicineCard.Next -> {
                val time = card.dose.time(zone)
                Head(
                    stringResource(R.string.today_dose_next, time),
                    card.dose.medicine.name,
                    card.dose.detail(),
                ) { CapsulePicture() }
                if (card.others > 0) {
                    More(
                        pluralStringResource(R.plurals.today_more_same_time, card.others, card.others, time),
                        actions.onMedicines,
                    )
                }
            }

            is MedicineCard.AllAnswered ->
                Head(medicines, stringResource(R.string.today_all_answered), tomorrow(card.tomorrow)) {
                    CapsulePicture()
                }

            is MedicineCard.NoDoses ->
                Head(medicines, stringResource(R.string.today_no_doses), tomorrow(card.tomorrow)) { CapsulePicture() }

            MedicineCard.NoMedicines ->
                Head(
                    medicines,
                    stringResource(R.string.today_no_medicines),
                    stringResource(R.string.today_no_medicines_body),
                ) { CapsulePicture() }

            MedicineCard.NotLoaded -> NotLoaded(medicines, loading) { CapsulePicture() }
        }
    }
}

@Composable
private fun NotLoaded(over: String, loading: Boolean, picture: (@Composable () -> Unit)? = null) = if (loading) {
    Head(over, stringResource(R.string.today_wait), picture = picture)
} else {
    Head(over, stringResource(R.string.today_not_loaded), stringResource(R.string.today_pull), picture = picture)
}

@Composable
private fun tomorrow(time: LocalTime?): String? = time?.let { stringResource(R.string.today_tomorrow, TIME.format(it)) }

private fun Dose.time(zone: ZoneId): String = TIME.format(at.atZone(zone))

private fun Dose.detail(): String? =
    listOfNotNull(medicine.dose, medicine.instructions).joinToString(" · ").ifEmpty { null }

@Composable
private fun AnswerDose(card: MedicineCard.Answer, zone: ZoneId, actions: TodayActions) {
    val dose = card.dose
    val time = dose.time(zone)
    val notSaved = dose.sending == Sending.REFUSED
    val missed = dose.status == DoseStatus.MISSED
    Head(
        stringResource(
            when {
                notSaved -> R.string.today_dose_not_saved
                missed -> R.string.today_dose_missed
                else -> R.string.today_dose_now
            },
            time,
        ),
        dose.medicine.name,
        dose.detail(),
        if (notSaved || missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    ) { CapsulePicture() }
    val problem = dose.sendProblem
    when {
        notSaved && problem != null ->
            Text(problem, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)

        missed ->
            Text(
                stringResource(R.string.today_still_record),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
    DoseButtons(dose.id, actions)
    when {
        card.others > 0 && card.sameTime ->
            More(
                pluralStringResource(R.plurals.today_more_same_time, card.others, card.others, time),
                actions.onMedicines,
            )

        card.others > 0 ->
            More(pluralStringResource(R.plurals.today_more_doses, card.others, card.others), actions.onMedicines)

        missed && card.next != null ->
            More(stringResource(R.string.today_next_at, TIME.format(card.next)), actions.onMedicines)
    }
}

private const val NEW_DOSE_MILLIS = 700L

/**
 * After an answer, the next medicine takes the same place on the screen. A fast second tap must
 * never answer it, and must not send the first answer twice, so after each tap and each change the
 * buttons wait a moment before they work.
 */
@Composable
private fun DoseButtons(doseId: String, actions: TodayActions) {
    // The dose the buttons work for. Null right after a tap.
    var ready by remember { mutableStateOf<String?>(doseId) }
    LaunchedEffect(doseId, ready) {
        if (ready != doseId) {
            delay(NEW_DOSE_MILLIS)
            ready = doseId
        }
    }
    val current by rememberUpdatedState(doseId)

    fun once(action: (String) -> Unit) {
        if (ready != current) return
        ready = null
        action(current)
    }
    val taken = { once(actions.onTaken) }
    val skip = { once(actions.onSkip) }
    BoxWithConstraints {
        if (maxWidth / LocalDensity.current.fontScale < TWO_BUTTONS) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(stringResource(R.string.today_taken), taken)
                SecondaryButton(stringResource(R.string.today_skip), skip)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(stringResource(R.string.today_taken), taken, Modifier.weight(TAKEN_WEIGHT))
                SecondaryButton(stringResource(R.string.today_skip), skip, Modifier.weight(1f))
            }
        }
    }
}

/** The width "Taken" and "Skip" need next to each other, at the normal text size. */
private val TWO_BUTTONS = 230.dp
private const val TAKEN_WEIGHT = 1.4f

/** A row that opens the Medicines tab. */
@Composable
private fun More(text: String, onClick: () -> Unit) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                painterResource(PattacareIcons.Next),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun CheckInStop(today: CheckInToday?, onOpen: () -> Unit) {
    val over = stringResource(R.string.today_checkin)
    CardColumn {
        when (today) {
            null -> Head(over, stringResource(R.string.today_wait)) { FacePicture() }

            is CheckInToday.Ready -> {
                val answered = today.checkIn.answers.size
                val all = today.checkIn.form.questions.size
                if (answered == 0) {
                    Head(
                        over,
                        stringResource(R.string.today_checkin_new),
                        stringResource(R.string.today_checkin_takes),
                    ) { FacePicture() }
                    PrimaryButton(stringResource(R.string.today_checkin_begin), onOpen)
                } else {
                    Head(
                        over,
                        stringResource(R.string.today_checkin_started),
                        if (answered < all) {
                            // Without a total: the check-in also counts the medicine list as a question.
                            pluralStringResource(R.plurals.today_checkin_count, answered, answered)
                        } else {
                            stringResource(R.string.today_checkin_not_sent)
                        },
                    ) { FacePicture() }
                    PrimaryButton(stringResource(R.string.today_checkin_continue), onOpen)
                }
            }

            is CheckInToday.Done ->
                Head(
                    over,
                    stringResource(R.string.today_checkin_done),
                    stringResource(R.string.today_checkin_done_body),
                ) { IconPicture(PattacareIcons.CheckCircle) }

            is CheckInToday.None ->
                Head(over, stringResource(R.string.today_checkin_none)) { IconPicture(PattacareIcons.Checklist) }

            is CheckInToday.CannotShow ->
                Head(
                    over,
                    stringResource(R.string.today_checkin_call),
                    stringResource(R.string.today_checkin_call_body),
                ) { IconPicture(PattacareIcons.Phone) }

            CheckInToday.NoInternet ->
                Head(over, stringResource(R.string.today_checkin_internet)) { FacePicture() }

            is CheckInToday.ServiceProblem ->
                Head(
                    over,
                    stringResource(R.string.today_checkin_problem),
                    stringResource(R.string.today_pull),
                ) { FacePicture() }
        }
    }
}

/** The numbers only, without a judgement: the usual ranges are not confirmed by a doctor yet. */
@Composable
internal fun ReadingsStop(snapshot: ReadingsSnapshot, state: TodayUiState, zone: ZoneId, onAdd: () -> Unit) {
    val title = stringResource(R.string.today_readings)
    val latest = ReadingType.entries.associateWith { snapshot.readings.latest(it) }
    CardColumn {
        when {
            latest.values.any { it != null } -> {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                LatestCards(latest, state.now, zone, MaterialTheme.colorScheme.background)
            }

            snapshot.refreshedAt == null -> NotLoaded(title, state.refreshing)

            else ->
                Head(
                    title,
                    stringResource(R.string.today_no_readings),
                    stringResource(R.string.today_no_readings_body),
                )
        }
        SecondaryButton(stringResource(R.string.today_add_reading), onAdd, icon = PattacareIcons.Plus)
    }
}
