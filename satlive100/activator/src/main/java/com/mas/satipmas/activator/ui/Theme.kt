package com.mas.satipmas.activator.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0B1020)
val CardBg = Color(0xFF141A2E)
val CardBg2 = Color(0xFF1C2440)
val Amber = Color(0xFFFFB74D)
val AmberDeep = Color(0xFFFF9800)
val OnAmber = Color(0xFF241500)
val Mint = Color(0xFF4ADE80)
val Rose = Color(0xFFFF6B6B)
val OnBg = Color(0xFFE8ECF6)
val Muted = Color(0xFF9AA6C4)
val Line = Color(0xFF2A3352)
val CodeBg = Color(0xFF070A14)

private val scheme = darkColorScheme(
    primary = Amber,
    onPrimary = OnAmber,
    primaryContainer = Color(0xFF3A2A00),
    onPrimaryContainer = Amber,
    secondary = Mint,
    onSecondary = Color(0xFF00220E),
    secondaryContainer = Color(0xFF3A2A00),
    onSecondaryContainer = Amber,
    background = Bg,
    onBackground = OnBg,
    surface = CardBg,
    onSurface = OnBg,
    surfaceVariant = CardBg2,
    onSurfaceVariant = Muted,
    outline = Line,
    error = Rose,
    onError = Color(0xFF2A0000)
)

@Composable
fun ActivatorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
