package com.pattacare.patient.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Text must be readable: WCAG 2.1 asks for a contrast of at least 4.5 to 1 for normal text.
 * Every text colour is checked against the colour it is drawn on, in light and dark.
 */
class ContrastTest {
    private fun channel(value: Float): Double = if (value <=
        0.03928f
    ) {
        value / 12.92
    } else {
        ((value + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun contrast(a: Color, b: Color): Double {
        val (la, lb) = luminance(a) to luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun pairs(scheme: ColorScheme) = mapOf(
        "onPrimary/primary" to (scheme.onPrimary to scheme.primary),
        "onPrimaryContainer/primaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
        "onSecondary/secondary" to (scheme.onSecondary to scheme.secondary),
        "onError/error" to (scheme.onError to scheme.error),
        "onErrorContainer/errorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
        "onBackground/background" to (scheme.onBackground to scheme.background),
        "onSurface/surface" to (scheme.onSurface to scheme.surface),
        "onSurfaceVariant/surface" to (scheme.onSurfaceVariant to scheme.surface),
        "inverseOnSurface/inverseSurface" to (scheme.inverseOnSurface to scheme.inverseSurface),
        "inversePrimary/inverseSurface" to (scheme.inversePrimary to scheme.inverseSurface),
    )

    @Test
    fun `light colours are readable`() = check(LightColors)

    @Test
    fun `dark colours are readable`() = check(DarkColors)

    private fun check(scheme: ColorScheme) {
        for ((name, colours) in pairs(scheme)) {
            val ratio = contrast(colours.first, colours.second)
            assertTrue("$name contrast is $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun `status colours are readable`() {
        for (extra in listOf(LightExtra, DarkExtra)) {
            assertTrue(contrast(extra.success, extra.successContainer) >= 4.5)
            assertTrue(contrast(extra.warning, extra.warningContainer) >= 4.5)
            assertTrue(contrast(extra.info, extra.infoContainer) >= 4.5)
        }
    }

    @Test
    fun `the brand teal is readable on white`() {
        assertTrue(contrast(PattacareTeal, Paper) >= 4.5)
    }
}
