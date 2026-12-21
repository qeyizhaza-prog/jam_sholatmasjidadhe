package com.masjiddigital.admin.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val EmeraldPrimary = Color(0xFF157A3C)
val EmeraldDark = Color(0xFF0E5A2B)
val GoldAccent = Color(0xFFE5A000)
val NavyHeader = Color(0xFF162133)
val CrimsonAlert = Color(0xFFC81E2B)
val SurfaceSoft = Color(0xFFF4F7FB)

private val MasjidColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color.White,
    secondary = GoldAccent,
    onSecondary = Color(0xFF1F2937),
    tertiary = Color(0xFF0B74E5),
    background = SurfaceSoft,
    surface = Color.White,
    error = CrimsonAlert
)

@Composable
fun MasjidAdminTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MasjidColorScheme,
        content = content
    )
}
