package com.cray.childcare.shared.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF5B4FE8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E2FF),
    secondary = Color(0xFFFF7043),
    onSecondary = Color.White,
    tertiary = Color(0xFF00A896),
    background = Color(0xFFF7F8FC),
    surface = Color.White,
    error = Color(0xFFD32F2F)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBDB6FF),
    onPrimary = Color(0xFF1F166E),
    secondary = Color(0xFFFFAB91),
    tertiary = Color(0xFF4DD0E1),
    background = Color(0xFF12131A),
    surface = Color(0xFF1B1D27)
)

@Composable
fun CRayTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
