package com.lanbox.fileshare.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val InkDeep = Color(0xFF070A1E)
val GlassText = Color(0xFFF6F9FF)
val TextSecondary = Color(0xB3FFFFFF)
val AccentCyan = Color(0xFF6FE3FF)
val AccentViolet = Color(0xFF9B8BFF)
val AccentMint = Color(0xFF5BE0C4)
val WarnRed = Color(0xFFFF7A8A)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AccentCyan,
            onPrimary = Color(0xFF07132B),
            secondary = AccentViolet,
            background = InkDeep,
            onBackground = GlassText,
            surface = Color(0x1AFFFFFF),
            onSurface = GlassText
        ),
        content = content
    )
}
