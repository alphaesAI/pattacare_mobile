package com.pattacare.patient.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The phone's own font, which also shows Tamil and other Indian scripts. Sizes are in sp, so
 * they grow with the patient's text-size setting. Body text is a little larger than Material's
 * default (17 instead of 16 sp), for older eyes.
 */
private val Base = Typography()

val PattacareTypography =
    Base.copy(
        headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
        titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
        bodyLarge = Base.bodyLarge.copy(fontSize = 17.sp, lineHeight = 25.sp),
        bodyMedium = Base.bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp),
    )
