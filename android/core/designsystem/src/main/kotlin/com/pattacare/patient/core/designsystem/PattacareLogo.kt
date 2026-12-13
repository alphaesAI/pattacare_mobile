package com.pattacare.patient.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

/**
 * The Pattacare logo. It is decoration next to the app name, so screen readers skip it.
 * In dark mode the teal "P" is lighter, so it stays visible on the dark background. On a white
 * badge, pass [darkVariant] = false to keep the normal logo.
 */
@Composable
fun PattacareLogo(modifier: Modifier = Modifier, darkVariant: Boolean = isSystemInDarkTheme()) {
    Image(
        painter = painterResource(if (darkVariant) R.drawable.pattacare_logo_dark else R.drawable.pattacare_logo),
        contentDescription = null,
        modifier = modifier,
    )
}
