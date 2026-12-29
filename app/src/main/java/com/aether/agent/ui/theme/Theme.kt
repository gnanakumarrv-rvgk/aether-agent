package com.aether.agent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF090D16)
val SlateSurface = Color(0xFF111827)
val SlateSurfaceVariant = Color(0xFF1E293B)
val CyanPrimary = Color(0xFF38BDF8)
val VioletSecondary = Color(0xFFA78BFA)
val EmeraldSuccess = Color(0xFF10B981)
val AmberWarning = Color(0xFFF59E0B)
val CrimsonDanger = Color(0xFFEF4444)
val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)

private val AetherDarkColorScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = Color(0xFF04131E),
    secondary = VioletSecondary,
    onSecondary = Color(0xFF160B2E),
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    error = CrimsonDanger,
    onError = Color.White
)

@Composable
fun AetherAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AetherDarkColorScheme,
        content = content
    )
}
