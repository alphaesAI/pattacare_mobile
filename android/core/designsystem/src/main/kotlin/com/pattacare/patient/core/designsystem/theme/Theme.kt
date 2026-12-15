package com.pattacare.patient.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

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
        // Neutral, slightly cool greys for cards, bars, dialogs and sheets. Without these,
        // Material fills them with its own default lavender tints.
        surfaceContainerLowest = Paper,
        surfaceContainerLow = Color(0xFFF7F9FA),
        surfaceContainer = Color(0xFFEEF2F4),
        surfaceContainerHigh = Color(0xFFFFFFFF),
        surfaceContainerHighest = Color(0xFFE2E8EB),
        outline = Color(0xFF7A8892),
        outlineVariant = Color(0xFFC5CED4),
        // The dark message bar at the bottom ("Marked as taken · Undo"). Without these,
        // Material draws its action in lavender.
        inverseSurface = PattacareInk,
        inverseOnSurface = Cloud,
        inversePrimary = TealDark,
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
        surfaceContainerLowest = Night,
        surfaceContainerLow = Color(0xFF121C24),
        surfaceContainer = NightSurface,
        surfaceContainerHigh = Color(0xFF1C2A35),
        surfaceContainerHighest = Color(0xFF26353F),
        secondaryContainer = Color(0xFF1D3A6B),
        onSecondaryContainer = Cloud,
        outline = Color(0xFF8A99A3),
        outlineVariant = Color(0xFF3A4A56),
        inverseSurface = Cloud,
        inverseOnSurface = PattacareInk,
        inversePrimary = PattacareTeal,
    )

/** Colours Material 3 has no slot for. */
data class ExtraColors(
    val success: androidx.compose.ui.graphics.Color,
    val successContainer: androidx.compose.ui.graphics.Color,
    /** Something to notice, but not a mistake: amber. */
    val warning: androidx.compose.ui.graphics.Color,
    val warningContainer: androidx.compose.ui.graphics.Color,
    /** Waiting to be sent: blue. */
    val info: androidx.compose.ui.graphics.Color,
    val infoContainer: androidx.compose.ui.graphics.Color,
)

internal val LightExtra =
    ExtraColors(
        success = Success,
        successContainer = SuccessLight,
        warning = Color(0xFF8A5300),
        warningContainer = Color(0xFFFFF0D6),
        info = Color(0xFF2457A6),
        infoContainer = Color(0xFFE4ECFB),
    )
internal val DarkExtra =
    ExtraColors(
        success = SuccessDark,
        successContainer = SuccessDeep,
        warning = Color(0xFFF2C46D),
        warningContainer = Color(0xFF3D2E12),
        info = Color(0xFFC9DAFF),
        infoContainer = Color(0xFF1D3A6B),
    )

val LocalExtraColors = androidx.compose.runtime.staticCompositionLocalOf { LightExtra }

@Composable
fun PattacareTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalExtraColors provides if (darkTheme) DarkExtra else LightExtra,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = PattacareTypography,
            content = content,
        )
    }
}
