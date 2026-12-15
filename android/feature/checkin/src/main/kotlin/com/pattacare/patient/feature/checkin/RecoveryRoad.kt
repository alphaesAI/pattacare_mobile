package com.pattacare.patient.feature.checkin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.theme.Paper
import com.pattacare.patient.core.designsystem.theme.PattacareRed
import com.pattacare.patient.core.designsystem.theme.PattacareTeal

/** Before the first day there is no road, and after a long time "day 400" helps nobody. */
internal fun hasRoad(day: Int?): Boolean = day != null && day in 1..LAST_ROAD_DAY

private const val LAST_ROAD_DAY = 90

/**
 * Where the days sit on the road, how much of the road lies before each, and the side its label
 * goes to so that it does not touch the road: -1 left, 0 straight below, 1 right. From the design.
 */
private val STOPS =
    listOf(
        Triple(Offset(26f, 168f), 0.011f, 0),
        Triple(Offset(71f, 144f), 0.156f, 1),
        Triple(Offset(117f, 112f), 0.319f, 0),
        Triple(Offset(166f, 122f), 0.461f, -1),
        Triple(Offset(212f, 140f), 0.599f, 0),
        Triple(Offset(256f, 110f), 0.752f, 1),
    )
private const val WIDTH = 340f
private const val TOP = 36f
private const val HEIGHT = 176f

/** The road of recovery: the days so far, with today on it. It shows days, not how well it goes. */
@Composable
internal fun RecoveryRoad(day: Int, done: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.checkin_road_description, day)
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelLarge.copy(color = colors.onSurface)
    val today = measurer.measure(stringResource(R.string.checkin_road_today), label.copy(fontWeight = FontWeight.Bold))
    // Today is the last stop, or an earlier one in the first days.
    val here = minOf(day, STOPS.size) - 1
    val numbers = (0 until here).map { measurer.measure("${day - here + it}", label) }
    val ahead = colors.outlineVariant
    val road = remember { roadPath() }

    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description }) {
        Text(
            stringResource(R.string.checkin_road_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Canvas(Modifier.fillMaxWidth().aspectRatio(WIDTH / HEIGHT)) {
            val unit = size.width / WIDTH

            fun at(index: Int) = STOPS[index].first.let { Offset(it.x * unit, (it.y - TOP) * unit) }
            scale(unit, Offset.Zero) {
                val stroke = Stroke(ROAD_WIDTH, cap = StrokeCap.Round)
                drawPath(road, ahead, style = stroke)
                val walked = Path()
                val measure = PathMeasure().apply { setPath(road, false) }
                measure.getSegment(0f, measure.length * STOPS[here].second, walked, true)
                drawPath(walked, PattacareTeal, style = stroke)
            }
            numbers.forEachIndexed { index, text ->
                drawCircle(Paper, 4.dp.toPx(), at(index))
                under(text, at(index), ROAD_WIDTH * unit, STOPS[index].third)
            }
            drawCircle(if (done) PattacareTeal else PattacareRed, 18.dp.toPx(), at(here))
            drawCircle(Paper, 13.dp.toPx(), at(here))
            if (done) {
                val tick = Path()
                val step = 5.dp.toPx()
                tick.moveTo(at(here).x - step * 1.2f, at(here).y)
                tick.relativeLineTo(step, step)
                tick.relativeLineTo(step * 1.6f, -step * 1.9f)
                drawPath(tick, PattacareTeal, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            }
            val beside = at(here) + Offset(24.dp.toPx(), 0f)
            val fits = beside.x + today.size.width <= size.width
            // Beside the last stop; under an earlier one, where the road goes on to the right.
            if (here == STOPS.lastIndex && fits) {
                drawText(today, topLeft = beside - Offset(0f, today.size.height / 2f - 6.dp.toPx()))
            } else {
                under(today, at(here), 36.dp.toPx(), STOPS[here].third)
            }
        }
    }
}

private const val ROAD_WIDTH = 20f

private fun DrawScope.under(text: TextLayoutResult, center: Offset, gap: Float, side: Int) {
    val middle = center.x + side * (text.size.width / 2f + 4.dp.toPx())
    val left = (middle - text.size.width / 2f).coerceIn(0f, maxOf(0f, size.width - text.size.width))
    drawText(text, topLeft = Offset(left, center.y + gap / 2f + 2.dp.toPx()))
}

private fun roadPath() = Path().apply {
    moveTo(22f, 168f - TOP)
    cubicTo(80f, 168f - TOP, 70f, 108f - TOP, 128f, 112f - TOP)
    cubicTo(186f, 116f - TOP, 190f, 160f - TOP, 236f, 130f - TOP)
    cubicTo(282f, 100f - TOP, 250f, 60f - TOP, 318f, 56f - TOP)
}
