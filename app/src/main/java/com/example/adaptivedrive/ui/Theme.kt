package com.example.adaptivedrive.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

/**
 * Teenage Engineering-inspired look: flat solid fills, thin outlines, no gradients or shadows, one
 * bold accent color per module. Dark "hardware panel" base (readable at night in a car) with a cream
 * ink color standing in for TE's usual off-white body, so text/labels keep that warm, high-contrast
 * instrument-panel feel instead of a cold pure white.
 */
val DefaultAccentPrimary = Color(0xFF4FD1C5)
val DefaultAccentSecondary = Color(0xFFF6AD55)

val PanelBlack = Color(0xFF121214)
val ModuleSurface = Color(0xFF1C1C20)
val ModuleSurfaceRaised = Color(0xFF232328)
val Cream = Color(0xFFF2EFE6)
val OutlineDim = Color(0xFFFFFFFF).copy(alpha = 0.12f)
val OutlineBright = Color(0xFFFFFFFF).copy(alpha = 0.28f)

/** Text/icon color placed on top of a solid accent fill - near-black reads cleanly on every accent. */
val OnAccent = Color(0xFF14140F)

val MonoFont = FontFamily.Monospace

/** Corner radius used everywhere: modules, buttons, chips - one consistent system, TE-flat not glossy. */
const val ModuleRadiusDp = 10

@Composable
fun AdaptiveDriveTheme(
    accentPrimary: Color = DefaultAccentPrimary,
    accentSecondary: Color = DefaultAccentSecondary,
    content: @Composable () -> Unit
) {
    val primary by animateColorAsState(accentPrimary, tween(400), label = "accentPrimary")
    val secondary by animateColorAsState(accentSecondary, tween(400), label = "accentSecondary")
    val scheme = darkColorScheme(
        primary = primary,
        onPrimary = OnAccent,
        secondary = secondary,
        onSecondary = OnAccent,
        background = PanelBlack,
        surface = ModuleSurface,
        surfaceVariant = ModuleSurfaceRaised,
        onBackground = Cream,
        onSurface = Cream
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
