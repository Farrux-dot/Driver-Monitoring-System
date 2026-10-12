package com.example.dms.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal object DmsColors {
    val Background = Color(0xFF071018)
    val Panel = Color(0xEE101C27)
    val PanelSoft = Color(0xE61A2835)
    val Border = Color(0xFF314454)
    val Primary = Color(0xFF42E6A4)
    val PrimaryDark = Color(0xFF087A5B)
    val TextPrimary = Color(0xFFF4F8FA)
    val TextSecondary = Color(0xFFB7C6D1)
    val Normal = Color(0xFF42E6A4)
    val Limited = Color(0xFF8BA4B5)
    val Warning = Color(0xFFFFC247)
    val Alert = Color(0xFFFF8A3D)
    val Critical = Color(0xFFFF4D5E)
}

private val DmsColorScheme = darkColorScheme(
    primary = DmsColors.Primary,
    onPrimary = Color(0xFF002116),
    secondary = Color(0xFF80CBC4),
    background = DmsColors.Background,
    onBackground = DmsColors.TextPrimary,
    surface = DmsColors.Panel,
    onSurface = DmsColors.TextPrimary,
    surfaceVariant = DmsColors.PanelSoft,
    onSurfaceVariant = DmsColors.TextSecondary,
    error = DmsColors.Critical,
    onError = Color.White,
)

@Composable
internal fun DmsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DmsColorScheme,
        content = content,
    )
}
