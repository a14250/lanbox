package com.lanbox.fileshare.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * 液态玻璃设计系统 —— 调色板。
 *
 * 跟随系统深浅色自动切换：由 AppTheme 在每次重组后把系统状态写进 PaletteState，
 * 下面的颜色 getter 直接读，所以旧代码里 `color = GlassText` 这种写法不用改也能跟着主题变。
 */
object PaletteState {
    var dark by mutableStateOf(true)
}

val isDarkGlass: Boolean get() = PaletteState.dark

val InkDeep: Color get() = if (isDarkGlass) Color(0xFF05081A) else Color(0xFFE8F0FA)
val GlassText: Color get() = if (isDarkGlass) Color(0xFFF4F8FF) else Color(0xFF0A1A2E)
val TextSecondary: Color get() = if (isDarkGlass) Color(0xB3FFFFFF) else Color(0x99102036)
val AccentCyan: Color get() = if (isDarkGlass) Color(0xFF6FE3FF) else Color(0xFF0B7DB8)
val AccentViolet: Color get() = if (isDarkGlass) Color(0xFF9B8BFF) else Color(0xFF5A5FE6)
val AccentMint: Color get() = if (isDarkGlass) Color(0xFF5BE0C4) else Color(0xFF0B957C)
val WarnRed: Color get() = if (isDarkGlass) Color(0xFFFF7A8A) else Color(0xFFC63A4B)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    SideEffect { PaletteState.dark = dark }
    MaterialTheme(
        colorScheme = if (dark) darkColorScheme(
            primary = Color(0xFF6FE3FF),
            onPrimary = Color(0xFF04101F),
            secondary = Color(0xFF9B8BFF),
            background = Color(0xFF05081A),
            onBackground = Color(0xFFF4F8FF),
            surface = Color(0x14FFFFFF),
            onSurface = Color(0xFFF4F8FF)
        ) else lightColorScheme(
            primary = Color(0xFF0B7DB8),
            onPrimary = Color.White,
            secondary = Color(0xFF5A5FE6),
            background = Color(0xFFE8F0FA),
            onBackground = Color(0xFF0A1A2E),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF0A1A2E)
        ),
        content = content
    )
}