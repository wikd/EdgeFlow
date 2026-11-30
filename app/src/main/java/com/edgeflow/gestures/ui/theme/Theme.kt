package com.edgeflow.gestures.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AmoledBlack = Color(0xFF000000)
val CardSlate = Color(0xFF12161E)
val PillSlate = Color(0xFF1A202C)
val BorderSlate = Color(0xFF283142)
val ElectricBlue = Color(0xFF56C2FF)
val ElectricBlueContainer = Color(0xFF12344D)
val MutedText = Color(0xFF94A3B8)
val ActiveGreen = Color(0xFF4ADE80)

private val AmoledColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = Color(0xFF002438),
    primaryContainer = ElectricBlueContainer,
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Color(0xFF7DD3FC),
    background = AmoledBlack,
    onBackground = Color.White,
    surface = AmoledBlack,
    onSurface = Color.White,
    surfaceVariant = CardSlate,
    onSurfaceVariant = MutedText,
    outline = BorderSlate,
    errorContainer = Color(0xFF3B1518),
    onErrorContainer = Color(0xFFFCA5A5)
)

@Composable
fun EdgeFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AmoledColorScheme,
        content = content
    )
}
