package com.pattacare.patient.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

/** The Pattacare logo. It is decoration next to the app name, so screen readers skip it. */
@Composable
fun PattacareLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.pattacare_logo),
        contentDescription = null,
        modifier = modifier,
    )
}
