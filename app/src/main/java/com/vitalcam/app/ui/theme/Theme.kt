package com.vitalcam.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val VitalCamLightColors = lightColorScheme(
    primary = Color(0xFF006B66),
    onPrimary = Color.White,
    secondary = Color(0xFF486A72),
    tertiary = Color(0xFF6750A4),
    background = Color(0xFFF4F8F8),
    surface = Color(0xFFFFFFFF),
)

private val VitalCamDarkColors = darkColorScheme(
    primary = Color(0xFF75D8CF),
    onPrimary = Color(0xFF003733),
    secondary = Color(0xFFB1D0D5),
    tertiary = Color(0xFFD0BCFF),
    background = Color(0xFF101A1B),
    surface = Color(0xFF101A1B),
)

@Composable
fun VitalCamTheme(content: @Composable () -> Unit) {
    val colorScheme = if (isSystemInDarkTheme()) VitalCamDarkColors else VitalCamLightColors
    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}