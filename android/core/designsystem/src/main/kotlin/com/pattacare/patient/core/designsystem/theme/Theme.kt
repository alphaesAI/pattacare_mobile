package com.pattacare.patient.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/**
 * Pattacare's colours in light and dark. Dynamic (wallpaper) colours are not used, so the app
 * always looks like Pattacare and warnings are always red.
 */
val LightColors: ColorScheme =
    lightColorScheme(
        primary = PattacareTeal,
        onPrimary = Paper,
        primaryContainer = TealLight,
        onPrimaryContainer = PattacareInk,
        secondary = PattacareBlue,
        onSecondary = Paper,
        secondaryContainer = BlueLight,
        onSecondaryContainer = PattacareInk,
        error = RedDeep,
        onError = Paper,
        errorContainer = RedLight,
        onErrorContainer = PattacareInk,
        background = Mist,
        onBackground = PattacareInk,
        surface = Paper,
        onSurface = PattacareInk,
        onSurfaceVariant = Slate,
    )

val DarkColors: ColorScheme =
    darkColorScheme(
        primary = TealDark,
        onPrimary = PattacareInk,
        primaryContainer = PattacareTeal,
        onPrimaryContainer = Paper,
        secondary = BlueDark,
        onSecondary = PattacareInk,
        error = RedDark,
        onError = PattacareInk,
        errorContainer = RedDeep,
        onErrorContainer = Paper,
        background = Night,
        onBackground = Cloud,
        surface = NightSurface,
        onSurface = Cloud,
        onSurfaceVariant = Cloud,
    )

@Composable
fun PattacareTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = PattacareTypography,
        content = content,
    )
}
