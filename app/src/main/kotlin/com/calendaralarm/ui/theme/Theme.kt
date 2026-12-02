package com.calendaralarm.ui.theme

import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.S
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = ClockBluePrimary,
    onPrimary = ClockBlueOnPrimary,
    primaryContainer = ClockBlueContainer,
    onPrimaryContainer = ClockBlueOnContainer,
    secondary = ClockTealSecondary,
    onSecondary = ClockTealOnSecondary,
    secondaryContainer = ClockTealContainer,
    onSecondaryContainer = ClockTealOnContainer,
    tertiary = ClockAmberTertiary,
    onTertiary = ClockAmberOnTertiary,
    background = ClockDarkBackground,
    surface = ClockDarkSurface,
    surfaceContainer = ClockDarkSurfaceContainer,
    surfaceContainerHigh = ClockDarkSurfaceContainerHigh,
    onSurface = ClockDarkOnSurface,
    onSurfaceVariant = ClockDarkOnSurfaceVariant,
    outline = ClockDarkOutline,
)

private val LightColorScheme = lightColorScheme(
    primary = ClockLightPrimary,
    onPrimary = ClockLightOnPrimary,
    primaryContainer = ClockLightPrimaryContainer,
    onPrimaryContainer = ClockLightOnPrimaryContainer,
    background = ClockLightBackground,
    surface = ClockLightSurface,
    surfaceContainer = ClockLightSurfaceContainer,
)

@Composable
fun CalendarAlarmTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    forceDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val useDark = forceDark || darkTheme
    val colorScheme = when {
        dynamicColor && SDK_INT >= S -> {
            val context = LocalContext.current
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = CalendarAlarmTypography,
        content = content,
    )
}
