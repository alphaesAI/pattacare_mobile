package com.pattacare.patient.feature.checkin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The drawings of the approved design. They keep their colours in dark mode, because the colour
// means something (pain, the fluid in the drain), and words always say the same.
internal val DrawingInk = Color(0xFF12303A)
internal val DrawingRed = Color(0xFFD9453F)
private val DrawingGrey = Color(0xFF8AA5AD)
private val DrawingGlass = Color(0xFFF7FAFB)

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

/** A tick or a cross in a circle, for Yes and No. */
@Composable
internal fun Mark(yes: Boolean, selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    val (fill, line) = if (selected) colors.primary to colors.onPrimary else colors.surface to colors.primary
    Canvas(Modifier.size(48.dp)) {
        scale(size.width / 52f, Offset.Zero) {
            drawCircle(fill, 23f, Offset(26f, 26f))
            drawCircle(colors.primary, 23f, Offset(26f, 26f), style = Stroke(3.5f))
            drawPath(
                if (yes) TICK else CROSS,
                line,
                style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

private val TICK = path("M15 27l8 8 15-17")
private val CROSS = path("M18 18l16 16M34 18L18 34")

private val DRAIN_COLOURS =
    mapOf(
        "serous" to Color(0xFFF6E7A8),
        "serosanguinous" to Color(0xFFF19A9A),
        "cloudy_brown" to Color(0xFFA07A4C),
        "bilious" to Color(0xFF6B8E3D),
    )

/** Null for a colour this app has no picture for; its name is shown alone. */
internal fun drainColour(code: String): Color? = DRAIN_COLOURS[code]

@Composable
internal fun DrainBag(code: String) {
    val colour = drainColour(code) ?: return
    Canvas(Modifier.height(120.dp).aspectRatio(100f / 130f)) {
        scale(size.width / 100f, Offset.Zero) {
            drawPath(path("M50 0v22"), DrawingGrey, style = Stroke(6f))
            val bag = path("M26 22h48q12 0 12 13v70q0 20-20 20H34q-20 0-20-20V35q0-13 12-13z")
            drawPath(bag, DrawingGlass)
            drawPath(bag, DrawingGrey, style = Stroke(3f))
            drawPath(path("M16 64q17-9 34 0t34 0v41q0 18-18 18H34q-18 0-18-18z"), colour)
            if (code == "cloudy_brown") {
                for ((x, y, r) in listOf(
                    Triple(36f, 88f, 4f),
                    Triple(60f, 80f, 3f),
                    Triple(54f, 104f, 5f),
                    Triple(72f, 98f, 3f),
                )) {
                    drawCircle(Color(0xFF7A5A34), r, Offset(x, y))
                }
            }
            drawPath(path("M74 46h10M74 62h10M74 78h10M74 94h10"), DrawingGrey, style = Stroke(2f))
        }
    }
}

/** [level] from 0 (35 °C) to 1 (41 °C). Null: nothing chosen yet. */
@Composable
internal fun Thermometer(level: Float?, height: Dp = 230.dp) {
    Canvas(Modifier.height(height).aspectRatio(92f / 250f)) {
        scale(size.width / 92f, Offset.Zero) {
            val glass = path("M24 34a20 20 0 0 1 40 0v150a34 34 0 1 1-40 0z")
            drawPath(glass, Color.White)
            drawPath(glass, DrawingGrey, style = Stroke(3f))
            drawCircle(DrawingRed, 25f, Offset(44f, 212f))
            if (level != null) {
                val rise = level.coerceIn(0f, 1f) * 152f
                drawRoundRect(DrawingRed, Offset(36f, 192f - rise), Size(16f, rise + 12f), CornerRadius(8f))
            }
            for (mark in 1..6) {
                val y = 192f - mark * 25.3f
                drawLine(DrawingGrey, Offset(68f, y), Offset(if (mark == 3) 88f else 79f, y), 2f)
            }
        }
    }
}

@Composable
internal fun Heart() {
    Canvas(Modifier.height(124.dp).aspectRatio(150f / 142f)) {
        scale(size.width / 150f, Offset.Zero) {
            val heart = path("M75 134C20 96 6 70 6 48A34 34 0 0 1 75 34 34 34 0 0 1 144 48c0 22-14 48-69 86z")
            drawPath(heart, Color(0xFFF0ACA1))
            drawPath(heart, DrawingRed, style = Stroke(4f))
            drawPath(
                path("M22 74h28l10-22 16 44 12-30 7 8h33"),
                DrawingInk,
                style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
