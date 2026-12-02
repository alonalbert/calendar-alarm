package com.calendaralarm.ui

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_CALENDAR
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.S
import android.os.Build.VERSION_CODES.TIRAMISU
import android.os.Bundle
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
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
import com.calendaralarm.ui.theme.AppIcons.Alarm
import com.calendaralarm.ui.theme.AppIcons.Rule
import com.calendaralarm.ui.theme.CalendarAlarmTheme
import com.calendaralarm.ui.upcoming.UpcomingScreen
import com.calendaralarm.ui.upcoming.UpcomingViewModel
import com.calendaralarm.worker.CalendarSyncScheduler
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel
import androidx.core.net.toUri

private enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    UPCOMING("upcoming", "Alarms", Alarm),
    RULES("rules", "Rules", Rule),
    SETTINGS("settings", "Settings", Rounded.Settings),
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
    val activity = context as? Activity
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val upcomingViewModel: UpcomingViewModel = koinViewModel()
    val rulesViewModel: RulesViewModel = koinViewModel()
    val settingsViewModel: SettingsViewModel = koinViewModel()

    var permissionRefreshTick by remember { mutableIntStateOf(0) }

    val openNotificationSettings = {
        val intent = Intent(ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(EXTRA_APP_PACKAGE, context.packageName)
        }
        context.startActivity(intent)
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = RequestPermission(),
    ) { granted ->
        permissionRefreshTick++
        if (granted) {
            onCalendarPermissionGranted()
            upcomingViewModel.refreshPermissionsAndSync()
            rulesViewModel.loadPreviewEvents()
            settingsViewModel.refreshCalendars()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = RequestPermission(),
    ) { granted ->
        permissionRefreshTick++
        if (granted) {
            upcomingViewModel.refreshPermissionsAndSync()
            settingsViewModel.refreshCalendars()
        } else {
            upcomingViewModel.refreshPermissions()
            if (SDK_INT >= TIRAMISU &&
                activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    POST_NOTIFICATIONS,
                )
            ) {
                openNotificationSettings()
            }
        }
    }

    val requestCalendarPermission = {
        calendarPermissionLauncher.launch(READ_CALENDAR)
    }
    val requestNotificationPermission = {
        if (SDK_INT >= TIRAMISU) {
            val runtimeGranted = ContextCompat.checkSelfPermission(
                context,
                POST_NOTIFICATIONS,
            ) == PERMISSION_GRANTED
            if (runtimeGranted) {
                // Runtime permission is granted, so notifications must be turned off in system settings.
                openNotificationSettings()
            } else {
                notificationPermissionLauncher.launch(POST_NOTIFICATIONS)
            }
        } else {
            openNotificationSettings()
        }
    }
    val openExactAlarmSettings = {
        if (SDK_INT >= S) {
            val intent = Intent(ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = "package:${context.packageName}".toUri()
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
                    onRequestNotificationPermission = requestNotificationPermission,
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
                    permissionRefreshTick = permissionRefreshTick,
                    onRequestCalendarPermission = requestCalendarPermission,
                    onRequestNotificationPermission = requestNotificationPermission,
                )
            }
        }
    }
}
