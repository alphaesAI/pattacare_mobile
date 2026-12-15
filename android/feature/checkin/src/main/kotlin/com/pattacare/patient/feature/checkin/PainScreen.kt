package com.pattacare.patient.feature.checkin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun PainScreen(question: CheckInStep.PainScale, state: CheckInUiState, actions: CheckInActions) {
    val level = (state.answers[question.id] as? CheckInAnswer.Pain)?.level
    StepFrame(state, question.label, actions, hint = stringResource(R.string.checkin_pain_hint)) {
        PainDial(level) { actions.onAnswer(CheckInAnswer.Pain(it)) }
        Text(
            level?.let { painWord(it) } ?: stringResource(R.string.checkin_pain_choose),
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun painWord(level: Int): String = stringResource(
    when (level) {
        0 -> R.string.checkin_pain_none
        in 1..3 -> R.string.checkin_pain_mild
        in 4..6 -> R.string.checkin_pain_moderate
        in 7..9 -> R.string.checkin_pain_severe
        else -> R.string.checkin_pain_worst
    },
)

private val Pale = Color(0xFFFDE3D6)

/** From pale to strong red. */
private fun painColour(strength: Float): Color = lerp(Pale, DrawingRed, (strength / 10f).coerceIn(0f, 1f))

// The design's own measures: a circle of 137 around the middle of a 330 square.
private const val SQUARE = 330f
private const val MIDDLE = SQUARE / 2
private const val RADIUS = 137f
private const val START_DEGREES = 150f
private const val STEP_DEGREES = 24f
private const val DIAL_HEIGHT = 262f

/** The numbers 0 to 10 in a circle around a face that looks like the chosen number feels. */
@Composable
internal fun PainDial(level: Int?, onLevel: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.TopCenter) {
        val unit = minOf(maxWidth / SQUARE, 1.2.dp)
        Box(Modifier.size(unit * SQUARE, unit * DIAL_HEIGHT).selectableGroup()) {
            Canvas(Modifier.fillMaxSize()) {
                scale(size.width / SQUARE, Offset.Zero) { ringAndFace(level) }
            }
            for (number in 0..CheckInStep.MAX_PAIN) {
                val angle = Math.toRadians((START_DEGREES + STEP_DEGREES * number).toDouble())
                val selected = number == level
                val touch = 52.dp
                val word = stringResource(R.string.checkin_pain_number, number, painWord(number))
                Box(
                    Modifier
                        .zIndex(if (selected) 1f else 0f)
                        .offset(
                            unit * (MIDDLE + RADIUS * cos(angle).toFloat()) - touch / 2,
                            unit * (MIDDLE + RADIUS * sin(angle).toFloat()) - touch / 2,
                        ).size(touch),
                    Alignment.Center,
                ) {
                    Surface(
                        selected = selected,
                        onClick = { onLevel(number) },
                        modifier =
                        Modifier.size(if (selected) touch + 4.dp else 46.dp).semantics {
                            role = Role.RadioButton
                            contentDescription = word
                        },
                        shape = CircleShape,
                        color = if (level != null &&
                            number <= level
                        ) {
                            painColour(maxOf(number * 0.75f, 0.6f))
                        } else {
                            Color.White
                        },
                        contentColor = DrawingInk,
                        border = if (selected) {
                            BorderStroke(
                                3.dp,
                                MaterialTheme.colorScheme.onSurface,
                            )
                        } else {
                            BorderStroke(1.5.dp, Color(0xFFB9CCD1))
                        },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            // In dp, so large text still fits in the circle; the word below grows.
                            val text = with(LocalDensity.current) { (if (selected) 21.dp else 18.dp).toSp() }
                            Text(
                                "$number",
                                Modifier.clearAndSetSemantics {},
                                fontSize = text,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.ringAndFace(level: Int?) {
    val corner = Offset(MIDDLE - RADIUS, MIDDLE - RADIUS)
    val ring = Size(RADIUS * 2, RADIUS * 2)
    val line = Stroke(14f, cap = StrokeCap.Round)
    drawArc(Color(0xFFD5E1E4), START_DEGREES, STEP_DEGREES * 10, false, corner, ring, style = line)
    if (level != null && level > 0) {
        drawArc(painColour(level.toFloat()), START_DEGREES, STEP_DEGREES * level, false, corner, ring, style = line)
    }
    drawCircle(if (level == null) Color(0xFFE6F1F3) else painColour(level * 0.8f), 84f, Offset(MIDDLE, MIDDLE))

    val pen = Stroke(7f, cap = StrokeCap.Round)
    val feeling = level ?: 5
    val mouth = Path()
    mouth.moveTo(130f, 190f)
    mouth.quadraticTo(MIDDLE, 190f + 22f - feeling * 4.4f, 200f, 190f)
    drawPath(mouth, DrawingInk, style = pen)
    val brow =
        when {
            level == null || level < 4 -> null
            level < 7 -> listOf(Offset(124f, 142f) to Offset(144f, 135f), Offset(206f, 142f) to Offset(186f, 135f))
            else -> listOf(Offset(122f, 146f) to Offset(144f, 134f), Offset(208f, 146f) to Offset(186f, 134f))
        }
    brow?.forEach { (from, to) -> drawLine(DrawingInk, from, to, 7f, StrokeCap.Round) }
    for (x in listOf(138f, 192f)) {
        if (level != null && level >= 9) {
            drawLine(DrawingInk, Offset(x - 11f, 156f), Offset(x + 11f, 156f), 7f, StrokeCap.Round)
        } else {
            drawCircle(DrawingInk, 7f, Offset(x, 156f))
        }
    }
}
