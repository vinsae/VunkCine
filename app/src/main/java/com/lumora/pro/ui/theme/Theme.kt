package com.lumora.pro.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object Lumora {
    val Background = Color(0xFF101114)
    val Surface = Color(0xFF1A1C20)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFF9A9DA5)
    val Record = Color(0xFFE5484D)
}

private val Colors = darkColorScheme(
    primary = Lumora.TextPrimary,
    onPrimary = Lumora.Background,
    secondaryContainer = Color(0xFF2E3138),
    onSecondaryContainer = Lumora.TextPrimary,
    background = Lumora.Background,
    onBackground = Lumora.TextPrimary,
    surface = Lumora.Surface,
    onSurface = Lumora.TextPrimary,
    surfaceContainerLow = Lumora.Surface,
    onSurfaceVariant = Lumora.TextSecondary,
    error = Lumora.Record,
)

private val Corners = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

@Composable
fun LumoraTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, shapes = Corners, content = content)
}
