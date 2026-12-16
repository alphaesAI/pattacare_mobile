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
import com.pattacare.patient.feature.checkin.CheckInEntry
import com.pattacare.patient.feature.medicines.MedicinesEntry
import com.pattacare.patient.feature.readings.ReadingsEntry
import com.pattacare.patient.feature.today.TodayEntry
import com.pattacare.patient.ui.profile.ProfileScreen

/** How a tab works with the app's frame. */
class TabFrame(
    /** Hides the bottom bar. */
    val onFullScreen: (Boolean) -> Unit,
    /** The tab was opened with a button on the Today tab or a reminder, and goes straight to that action. */
    val startNow: Boolean,
    val onStarted: () -> Unit,
)

/** The reminder that was tapped. */
enum class ReminderTap { MEDICINES, CHECK_IN }

/** What a button on the Today tab, or a reminder, asks another tab to do. */
private enum class Shortcut { CHECK_IN, ADD_READING }

/** The app's frame: the five screens and the bottom bar that moves between them. */
@Composable
fun PattacareApp(
    today: @Composable (onMedicines: () -> Unit, onCheckIn: () -> Unit, onAddReading: () -> Unit) -> Unit =
        { medicines, checkIn, reading -> TodayEntry(medicines, checkIn, reading) },
    profile: @Composable () -> Unit = { ProfileScreen() },
    medicines: @Composable () -> Unit = { MedicinesEntry() },
    readings: @Composable (TabFrame) -> Unit =
        { ReadingsEntry(it.onFullScreen, addNow = it.startNow, onAdding = it.onStarted) },
    checkIn: @Composable (TabFrame) -> Unit =
        { CheckInEntry(it.onFullScreen, startNow = it.startNow, onStarted = it.onStarted) },
    reminderTap: ReminderTap? = null,
    onOpened: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val current = backStackEntry?.destination
    var fullScreen by remember { mutableStateOf(false) }
    var shortcut by remember { mutableStateOf<Shortcut?>(null) }

    fun open(route: Any) = navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    fun openCheckIn() {
        shortcut = Shortcut.CHECK_IN
        open(CheckInRoute)
    }

    LaunchedEffect(reminderTap) {
        when (reminderTap) {
            ReminderTap.MEDICINES -> navController.navigate(MedicinesRoute) { launchSingleTop = true }
            ReminderTap.CHECK_IN -> openCheckIn()
            null -> return@LaunchedEffect
        }
        onOpened()
    }

    fun frame(mine: Shortcut) = TabFrame({ fullScreen = it }, shortcut == mine) { shortcut = null }

    Scaffold(
        bottomBar = {
            if (!fullScreen) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { destination ->
                        val selected = current?.hierarchy?.any { it.hasRoute(destination.route::class) } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { open(destination.route) },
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
            composable<TodayRoute> {
                today(
                    { open(MedicinesRoute) },
                    ::openCheckIn,
                    {
                        shortcut = Shortcut.ADD_READING
                        open(ReadingsRoute)
                    },
                )
            }
            composable<MedicinesRoute> { medicines() }
            composable<ReadingsRoute> { readings(frame(Shortcut.ADD_READING)) }
            composable<CheckInRoute> { checkIn(frame(Shortcut.CHECK_IN)) }
            composable<ProfileRoute> { profile() }
        }
    }
}

/** The frame with empty tabs, for screen tests. */
@Composable
internal fun BottomBarOnly() = PattacareApp(today = { _, _, _ ->
}, profile = {}, medicines = {}, readings = {}, checkIn = {})
