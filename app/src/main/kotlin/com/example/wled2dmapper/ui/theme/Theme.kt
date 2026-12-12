package com.example.wled2dmapper.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WledDarkColorScheme = darkColorScheme(
    primary = SkyAccent,
    onPrimary = Color(0xFF04131E),
    primaryContainer = Color(0xFF0C3654),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = EmeraldOk,
    onSecondary = Color(0xFF032210),
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = Color(0xFFBBF7D0),
    tertiary = VioletAccent,
    onTertiary = Color(0xFF1E1038),
    background = SlateBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = SlateBorder,
    outlineVariant = Color(0xFF1F2A40),
    error = RoseDanger,
    onError = Color.White,
    errorContainer = RoseContainer,
    onErrorContainer = Color(0xFFFECDD3),
)

@Composable
fun WLED2DMapperTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = WledDarkColorScheme,
        typography = Typography,
        content = content,
    )
}
