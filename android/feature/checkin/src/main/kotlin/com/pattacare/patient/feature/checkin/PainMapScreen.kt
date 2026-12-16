package com.pattacare.patient.feature.checkin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.model.AnswerChoice
import com.pattacare.patient.core.model.BodyPlaces
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep

private enum class MapView { BELLY, FRONT, BACK, LIST }

private val CODES = listSaver<List<String>, String>({ it }, { it })

/**
 * Where it hurts: first the belly, then the whole body from the front and the back, or the same
 * places as a list. The places are kept when the patient goes on, like a typed number.
 */
@Composable
internal fun PainMapScreen(question: CheckInStep.PainMap, state: CheckInUiState, actions: CheckInActions) {
    val saved = state.answers[question.id]
    var view by rememberSaveable { mutableStateOf(MapView.BELLY) }
    var places by rememberSaveable(saved, stateSaver = CODES) {
        mutableStateOf((saved as? CheckInAnswer.Places)?.codes.orEmpty())
    }
    var notSure by rememberSaveable(saved) { mutableStateOf(saved == CheckInAnswer.NotSure) }
    val toggle = { code: String ->
        notSure = false
        places = if (code in places) places - code else places + code
    }
    val back = {
        view = if (view == MapView.LIST) MapView.FRONT else MapView.BELLY
    }
    if (view != MapView.BELLY) BackHandler(onBack = back)
    StepFrame(
        state,
        if (view == MapView.FRONT || view == MapView.BACK) {
            stringResource(R.string.checkin_map_where_else)
        } else {
            question.label
        },
        if (view == MapView.BELLY) actions else actions.copy(onBack = back),
        hint = stringResource(if (view == MapView.LIST) R.string.checkin_map_choose else R.string.checkin_map_tap),
        centered = false,
        needed = stringResource(R.string.checkin_map_needed),
        onNext = {
            actions.onNext(if (notSure) CheckInAnswer.NotSure else CheckInAnswer.Places(places))
        },
        below = {
            if (view == MapView.FRONT || view == MapView.BACK) {
                QuietButton(stringResource(R.string.checkin_map_list), { view = MapView.LIST })
            }
        },
    ) {
        val byCode = question.places.associateBy { it.code }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (view) {
                MapView.BELLY -> {
                    Sides(mirrored = false)
                    Belly(byCode, places, toggle)
                    Chosen(question.places.filter { it.code in places }, toggle)
                    AnswerButton(
                        false,
                        { view = MapView.FRONT },
                        Modifier.fillMaxWidth().semantics { role = Role.Button },
                    ) {
                        Text(
                            stringResource(R.string.checkin_map_somewhere_else),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    AnswerButton(
                        notSure,
                        {
                            notSure = true
                            places = emptyList()
                        },
                        Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(R.string.checkin_not_sure),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }

                MapView.FRONT, MapView.BACK -> {
                    val fromBack = view == MapView.BACK
                    Turn(fromBack) { view = if (it) MapView.BACK else MapView.FRONT }
                    Sides(mirrored = fromBack)
                    Body(fromBack, byCode, places, toggle) { view = MapView.BELLY }
                    // The belly says by itself how many places were chosen there.
                    Chosen(question.places.filter { it.code in places && it.code !in BodyPlaces.BELLY }, toggle)
                }

                MapView.LIST -> {
                    Group(R.string.checkin_map_belly, BodyPlaces.BELLY, byCode, places, toggle)
                    Group(R.string.checkin_map_front, BodyPlaces.FRONT_AND_SIDES, byCode, places, toggle)
                    Group(R.string.checkin_map_back, BodyPlaces.BACK, byCode, places, toggle)
                }
            }
        }
    }
}

/** Left and right are the patient's own: from behind, they change sides on the picture. */
@Composable
private fun Sides(mirrored: Boolean) {
    val right = stringResource(R.string.checkin_map_your_right)
    val left = stringResource(R.string.checkin_map_your_left)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        for (text in if (mirrored) listOf(left, right) else listOf(right, left)) {
            Text(
                text,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A tick, never only a colour, shows that a place is chosen. */
@Composable
private fun Place(label: String, chosen: Boolean, onTap: () -> Unit, modifier: Modifier, corner: Dp) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(corner)
    Surface(
        modifier
            .clip(shape)
            .toggleable(chosen, role = Role.Checkbox, onValueChange = { onTap() })
            .semantics { contentDescription = label },
        shape = shape,
        color = if (chosen) colors.primary else colors.surface,
        contentColor = colors.onPrimary,
        border = BorderStroke(2.dp, if (chosen) colors.primary else colors.outline),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (chosen) Icon(painterResource(PattacareIcons.CheckCircle), null, Modifier.size(28.dp))
        }
    }
}

/** A picture in the design's own measures, as large as fits. */
@Composable
private fun Picture(width: Float, height: Float, content: @Composable BoxScope.(Dp) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.TopCenter) {
        val unit = minOf(maxWidth / width, 1.2.dp)
        Box(Modifier.size(unit * width, unit * height)) { content(unit) }
    }
}

private fun Modifier.at(unit: Dp, x: Float, y: Float, width: Float, height: Float) =
    offset(unit * x, unit * y).size(unit * width, unit * height)

private val BELLY_SHAPE =
    PathParser()
        .parsePathString(
            "M62 4 Q110 20 158 4 Q178 8 182 34 L172 88 Q170 120 178 170 H42 Q50 120 48 88 L38 34 Q42 8 62 4Z",
        ).toPath()
private const val BELLY_SCALE = 340f / 220f

@Composable
private fun Belly(places: Map<String, AnswerChoice>, chosen: List<String>, onTap: (String) -> Unit) {
    val skin = MaterialTheme.colorScheme.primaryContainer
    val line = MaterialTheme.colorScheme.outline
    Picture(340f, 266f) { unit ->
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width / 340f * BELLY_SCALE, Offset.Zero) {
                drawPath(BELLY_SHAPE, skin)
                drawPath(BELLY_SHAPE, line, style = Stroke(1.6f))
            }
        }
        BodyPlaces.BELLY.forEachIndexed { index, code ->
            Place(
                places.getValue(code).label,
                code in chosen,
                { onTap(code) },
                Modifier.at(unit, 82f + index % 3 * 61f, 68f + index / 3 * 86f, 54f, 78f),
                12.dp,
            )
        }
    }
}

private class Part(val code: String, val x: Float, val y: Float, val width: Float, val height: Float, val corner: Dp)

/** [side] is what is on the left of the picture: the patient's right from the front, left from behind. */
private fun parts(side: String, other: String) = listOf(
    Part("head", 124f, 0f, 52f, 56f, 26.dp),
    Part("shoulder_$side", 44f, 62f, 54f, 48f, 20.dp),
    Part("shoulder_$other", 202f, 62f, 54f, 48f, 20.dp),
    Part("arm_$side", 44f, 114f, 48f, 108f, 22.dp),
    Part("arm_$other", 208f, 114f, 48f, 108f, 22.dp),
    Part("leg_$side", 102f, 204f, 46f, 166f, 20.dp),
    Part("leg_$other", 152f, 204f, 46f, 166f, 20.dp),
)

private val FRONT_PARTS = parts("right", "left") + Part("chest", 102f, 62f, 96f, 62f, 18.dp)
private val BACK_PARTS =
    parts("left", "right") +
        listOf(Part("back_upper", 102f, 62f, 96f, 68f, 18.dp), Part("back_lower", 102f, 134f, 96f, 66f, 18.dp))

@Composable
private fun Body(
    fromBack: Boolean,
    places: Map<String, AnswerChoice>,
    chosen: List<String>,
    onTap: (String) -> Unit,
    onBelly: () -> Unit,
) = Picture(300f, 372f) { unit ->
    for (part in if (fromBack) BACK_PARTS else FRONT_PARTS) {
        Place(
            places.getValue(part.code).label,
            part.code in chosen,
            { onTap(part.code) },
            Modifier.at(unit, part.x, part.y, part.width, part.height),
            part.corner,
        )
    }
    if (!fromBack) {
        val count = chosen.count { it in BodyPlaces.BELLY }
        val colors = MaterialTheme.colorScheme
        val opens = stringResource(R.string.checkin_map_belly_opens)
        val text =
            if (count == 0) {
                stringResource(R.string.checkin_map_belly)
            } else {
                pluralStringResource(R.plurals.checkin_map_belly_places, count, count)
            }
        Surface(
            onClick = onBelly,
            modifier =
            Modifier.at(unit, 102f, 128f, 96f, 72f).semantics { contentDescription = "$text. $opens" },
            shape = RoundedCornerShape(18.dp),
            color = colors.surface,
            contentColor = colors.onSurface,
            border = BorderStroke(2.5.dp, colors.primary),
        ) {
            Box(contentAlignment = Alignment.Center) {
                // In dp, so large text still fits in the picture; the list has the same places in large.
                Text(
                    text,
                    style = MaterialTheme.typography.titleSmall,
                    fontSize = with(LocalDensity.current) { 14.dp.toSp() },
                    lineHeight = with(LocalDensity.current) { 18.dp.toSp() },
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun Turn(fromBack: Boolean, onTurn: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.primaryContainer, RoundedCornerShape(14.dp))
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (back in listOf(false, true)) {
            val selected = back == fromBack
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (selected) colors.surface else colors.primaryContainer)
                    .selectable(selected, role = Role.RadioButton) { onTurn(back) }
                    .defaultMinSize(minHeight = 48.dp),
                Alignment.Center,
            ) {
                Text(
                    stringResource(if (back) R.string.checkin_map_turn_back else R.string.checkin_map_turn_front),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) colors.onSurface else colors.onPrimaryContainer,
                )
            }
        }
    }
}

/** The chosen places in words. A tap removes one. */
@Composable
private fun Chosen(places: List<AnswerChoice>, onRemove: (String) -> Unit) {
    if (places.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (place in places) {
            val remove = stringResource(R.string.checkin_map_remove, place.label)
            Surface(
                onClick = { onRemove(place.code) },
                modifier = Modifier.semantics { contentDescription = remove },
                shape = RoundedCornerShape(24.dp),
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                border = BorderStroke(2.dp, colors.primary),
            ) {
                Row(
                    Modifier.defaultMinSize(minHeight = 48.dp).padding(start = 16.dp, end = 12.dp),
                    Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically,
                ) {
                    Text(
                        place.label,
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Icon(painterResource(PattacareIcons.Close), null, Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun Group(
    title: Int,
    codes: List<String>,
    places: Map<String, AnswerChoice>,
    chosen: List<String>,
    onTap: (String) -> Unit,
) = Column {
    Text(
        stringResource(title),
        Modifier.padding(top = 4.dp, bottom = 2.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for (code in codes) {
        val on = code in chosen
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(on, role = Role.Checkbox, onValueChange = { onTap(code) })
                .defaultMinSize(minHeight = 54.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            Checkbox(on, onCheckedChange = null)
            Text(
                places.getValue(code).label,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
