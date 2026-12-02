package com.calendaralarm.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.calendaralarm.data.calendar.CalendarContentObserver
import com.calendaralarm.ui.rules.RulesScreen
import com.calendaralarm.ui.rules.RulesViewModel
import com.calendaralarm.ui.settings.SettingsScreen
import com.calendaralarm.ui.settings.SettingsViewModel
import com.calendaralarm.ui.theme.AppIcons
import com.calendaralarm.ui.theme.CalendarAlarmTheme
import com.calendaralarm.ui.upcoming.UpcomingScreen
import com.calendaralarm.ui.upcoming.UpcomingViewModel
import com.calendaralarm.worker.CalendarSyncScheduler
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel

private enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    UPCOMING("upcoming", "Alarms", AppIcons.Alarm),
    RULES("rules", "Rules", AppIcons.Rule),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings),
}

class MainActivity : ComponentActivity() {

    private val contentObserver: CalendarContentObserver by inject()
    private val syncScheduler: CalendarSyncScheduler by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            CalendarAlarmTheme {
                CalendarAlarmRoot(
                    onCalendarPermissionGranted = {
                        contentObserver.registerIfPermitted()
                        syncScheduler.ensureBackgroundMonitoring()
                        syncScheduler.enqueueImmediateSync()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        contentObserver.registerIfPermitted()
        syncScheduler.enqueueImmediateSync()
    }
}

@Composable
private fun CalendarAlarmRoot(
    onCalendarPermissionGranted: () -> Unit,
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val upcomingViewModel: UpcomingViewModel = koinViewModel()
    val rulesViewModel: RulesViewModel = koinViewModel()
    val settingsViewModel: SettingsViewModel = koinViewModel()

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onCalendarPermissionGranted()
            upcomingViewModel.refreshPermissionsAndSync()
            rulesViewModel.loadPreviewEvents()
            settingsViewModel.refreshCalendars()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        settingsViewModel.refreshCalendars()
    }

    val requestCalendarPermission = {
        calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
    }
    val requestNotificationPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val openExactAlarmSettings = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                TopDestination.entries.forEach { destination ->
                    val selected = currentRoute == destination.route
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopDestination.UPCOMING.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopDestination.UPCOMING.route) {
                UpcomingScreen(
                    viewModel = upcomingViewModel,
                    onRequestCalendarPermission = requestCalendarPermission,
                    onNavigateToRules = {
                        navController.navigate(TopDestination.RULES.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenExactAlarmSettings = openExactAlarmSettings,
                )
            }
            composable(TopDestination.RULES.route) {
                RulesScreen(viewModel = rulesViewModel)
            }
            composable(TopDestination.SETTINGS.route) {
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onRequestCalendarPermission = requestCalendarPermission,
                    onRequestNotificationPermission = requestNotificationPermission,
                )
            }
        }
    }
}
