package com.carry.stock.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 固定深色主题,不跟随系统、不用动态取色(需求 5.1)
private val FlatDarkColors = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color(0xFF081120),
    secondary = TextSecondary,
    onSecondary = Bg,
    background = Bg,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceAlt,
    onSurfaceVariant = TextSecondary,
    outline = Line,
    outlineVariant = Line,
    error = AccentRed,
    onError = Color(0xFF1A0505),
    errorContainer = RedContainer,
    onErrorContainer = OnRedContainer,
)

@Composable
fun StockTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FlatDarkColors,
        typography = Typography,
        content = content
    )
}
