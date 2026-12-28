package com.claridad.notes.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object ClaridadColors {
    val Canvas = Color(0xFF0B0D10)
    val Surface = Color(0xFF12161B)
    val SurfaceElevated = Color(0xFF171C22)
    val Line = Color(0xFF232A33)
    val Ink = Color(0xFFF1F5F9)
    val InkSecondary = Color(0xFFB8C2D1)
    val InkMuted = Color(0xFF8B97A8)
    val Accent = Color(0xFF6366F1)
    val AccentSoft = Color(0xFF1E213D)
    val Ok = Color(0xFF10B981)
    val Warn = Color(0xFFF59E0B)
    val Danger = Color(0xFFEF4444)
}

private val DarkPalette = darkColorScheme(
    primary = ClaridadColors.Accent,
    onPrimary = Color.White,
    background = ClaridadColors.Canvas,
    onBackground = ClaridadColors.Ink,
    surface = ClaridadColors.Surface,
    onSurface = ClaridadColors.Ink,
    surfaceVariant = ClaridadColors.SurfaceElevated,
    onSurfaceVariant = ClaridadColors.InkMuted,
    outline = ClaridadColors.Line,
    error = ClaridadColors.Danger
)

@Composable
fun ClaridadTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}
