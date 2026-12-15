package com.pattacare.patient.feature.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

// The drawings of the approved design, with the same colours as in the check-in.
private val DrawingInk = Color(0xFF12303A)
private val DrawingRed = Color(0xFFD9453F)
private const val SQUARE = 62f
private val PICTURE = 62.dp

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

private val WHITE_HALF = path("M31 20h12a11 11 0 0 1 0 22H31z")
private val RED_HALF = path("M31 20H19a11 11 0 0 0 0 22h12z")

@Composable
internal fun CapsulePicture() {
    val circle = MaterialTheme.colorScheme.primaryContainer
    Canvas(Modifier.size(PICTURE)) {
        drawCircle(circle)
        scale(size.width / SQUARE, Offset.Zero) {
            rotate(-42f, Offset(SQUARE / 2, SQUARE / 2)) {
                drawPath(WHITE_HALF, Color.White)
                drawPath(WHITE_HALF, DrawingInk, style = Stroke(2.5f))
                drawPath(RED_HALF, DrawingRed)
                drawPath(RED_HALF, DrawingInk, style = Stroke(2.5f))
                drawLine(Color.White, Offset(18f, 26f), Offset(25f, 26f), 3f, StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun FacePicture() {
    Canvas(Modifier.size(PICTURE)) {
        drawCircle(Color(0xFFF9D3C8))
        scale(size.width / SQUARE, Offset.Zero) {
            drawCircle(DrawingInk, 3f, Offset(22f, 26f))
            drawCircle(DrawingInk, 3f, Offset(40f, 26f))
            drawLine(DrawingInk, Offset(20f, 40f), Offset(42f, 40f), 3.5f, StrokeCap.Round)
        }
    }
}

@Composable
internal fun IconPicture(icon: Int) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(PICTURE).background(colors.primaryContainer, CircleShape), Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, tint = colors.primary, modifier = Modifier.size(32.dp))
    }
}
