package com.pattacare.patient.navigation

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pattacare.patient.R
import com.pattacare.patient.feature.checkin.CheckInEntry
import com.pattacare.patient.feature.medicines.MedicinesEntry
import com.pattacare.patient.feature.readings.ReadingsEntry
import com.pattacare.patient.ui.common.ComingSoonScreen
import com.pattacare.patient.ui.profile.ProfileScreen

/** The app's frame: the five screens and the bottom bar that moves between them. */
@Composable
fun PattacareApp(
    profile: @Composable () -> Unit = { ProfileScreen() },
    medicines: @Composable () -> Unit = { MedicinesEntry() },
    readings: @Composable (onFullScreen: (Boolean) -> Unit) -> Unit = { ReadingsEntry(it) },
    checkIn: @Composable (onFullScreen: (Boolean) -> Unit) -> Unit = { CheckInEntry(it) },
    openMedicines: Boolean = false,
    onOpened: () -> Unit = {},
) {
    val navController = rememberNavController()
    LaunchedEffect(openMedicines) {
        if (openMedicines) {
            navController.navigate(MedicinesRoute) { launchSingleTop = true }
            onOpened()
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val current = backStackEntry?.destination
    var fullScreen by remember { mutableStateOf(false) }

    Scaffold(
        bottomBar = {
            if (!fullScreen) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { destination ->
                        val selected = current?.hierarchy?.any { it.hasRoute(destination.route::class) } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(destination.icon, contentDescription = null) },
                            label = { Text(stringResource(destination.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = TodayRoute,
            // Consumed, so a form above the keyboard does not add the system bars twice.
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable<TodayRoute> { ComingSoonScreen(R.string.tab_today, R.string.today_coming) }
            composable<MedicinesRoute> { medicines() }
            composable<ReadingsRoute> { readings { fullScreen = it } }
            composable<CheckInRoute> { checkIn { fullScreen = it } }
            composable<ProfileRoute> { profile() }
        }
    }
}

/** The frame with empty tabs, for screen tests. */
@Composable
internal fun BottomBarOnly() = PattacareApp(profile = {}, medicines = {}, readings = {}, checkIn = {})
