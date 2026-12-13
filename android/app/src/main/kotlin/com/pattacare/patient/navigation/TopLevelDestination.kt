package com.pattacare.patient.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.ui.graphics.vector.ImageVector
import com.pattacare.patient.R
import kotlinx.serialization.Serializable

@Serializable data object TodayRoute

@Serializable data object MedicinesRoute

@Serializable data object ReadingsRoute

@Serializable data object CheckInRoute

@Serializable data object ProfileRoute

/** The five tabs of the bottom bar, in order. */
enum class TopLevelDestination(val route: Any, @param:StringRes val label: Int, val icon: ImageVector) {
    TODAY(TodayRoute, R.string.tab_today, Icons.Filled.Home),
    MEDICINES(MedicinesRoute, R.string.tab_medicines, Icons.Filled.DateRange),
    READINGS(ReadingsRoute, R.string.tab_readings, Icons.Filled.Favorite),
    CHECK_IN(CheckInRoute, R.string.tab_checkin, Icons.Filled.CheckCircle),
    PROFILE(ProfileRoute, R.string.tab_profile, Icons.Filled.AccountCircle),
}
