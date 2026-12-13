package com.pattacare.patient.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight

/**
 * The phone's own font, which also shows Tamil and other Indian scripts. Sizes are in sp, so
 * they grow with the patient's text-size setting.
 */
private val Base = Typography()

val PattacareTypography =
    Base.copy(
        headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
